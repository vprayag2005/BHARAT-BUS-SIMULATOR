package com.bharatbussim.game.scenery

import android.opengl.GLES30
import android.opengl.Matrix
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * OpenGL ES 3.00 High-Performance Post-Processing & Shadow Pipeline (Part 3C TBDR-Optimized):
 * - **Zero FBO reallocation on renderScale changes**: HDR FBO is allocated ONCE at full viewport
 *   `(viewportW, viewportH)` and dynamic render scale (`0.85..1.00`) is applied purely via
 *   `glViewport(0, 0, activeSceneW, activeSceneH)` + `uHdrUvScale` uniform (eliminates the 8.1 ms
 *   FBO recreate stall completely!).
 * - **2-Pass Quarter-Resolution Bloom** (4-tap box extract + single 4-tap diagonal tent blur).
 * - **Quarter-Resolution (`w/4 x h/4`) Depth SSAO** (4-tap branchless kernel + 1 tent blur).
 * - **TBDR Zero-Readback**: `glClear(GL_COLOR_BUFFER_BIT)` on FBO 0 before composite +
 *   `glInvalidateFramebuffer` on transient HDR/Bloom/SSAO attachments.
 * - **Fast 5-Tap Cross FXAA-lite** + ACES Filmic Tonemap + Photorealistic Natural Kerala Grade
 *   (warm sun / cool canopy shadow, zero oversaturated neon green).
 * - 2-Cascade Shadow Maps strictly within 80 m (`26 m` + `78 m`).
 */
internal class KeralaPostProcessGlPipeline {

    companion object {
        private const val TAG = "KeralaPostFX"

        // Directional Kerala afternoon sun direction (normalized)
        val SUN_DIR = floatArrayOf(0.474f, 0.789f, 0.391f)

        // Strictly 2 cascades within 80 m for crisp texel density & minimal shadow caster load
        val CASCADE_RADII = floatArrayOf(26f, 78f, 80f)
        val CASCADE_SPLITS = floatArrayOf(24f, 76f, 80f)

        // Expose constants & shaders for automated verification
        internal const val HDR_INTERNAL_FORMAT_NAME = "GL_R11F_G11F_B10F"
        internal const val POSTFX_RES_DIVISOR = 4 // Quarter-resolution bloom & SSAO
        internal const val BLOOM_PASS_COUNT = 2   // Extract + single diagonal tent blur

        private const val FULLSCREEN_VS = """#version 300 es
layout(location = 0) in vec2 aNdc;
out vec2 vUv;
void main() {
    vUv = aNdc * 0.5 + 0.5;
    gl_Position = vec4(aNdc, 0.0, 1.0);
}
"""

        // Quarter-res depth SSAO pass (w/4 x h/4, 4 depth taps, dynamic uHdrUvScale, zero trig!)
        private const val QUARTER_RES_SSAO_FS = """#version 300 es
precision highp float;

uniform sampler2D uSceneDepth;
uniform vec2 uInvQuarterSize;
uniform vec2 uHdrUvScale;
uniform vec2 uNearFar;
uniform int uSsaoTaps;

in vec2 vUv;
out vec4 fragColor;

float linearizeDepth(float d) {
    float z = d * 2.0 - 1.0;
    float n = uNearFar.x;
    float f = uNearFar.y;
    return (2.0 * n * f) / max(f + n - z * (f - n), 0.0001);
}

void main() {
    vec2 sceneUv = vUv * uHdrUvScale;
    vec2 maxUv = uHdrUvScale - vec2(0.002);
    float rawDepth = texture(uSceneDepth, min(sceneUv, maxUv)).r;
    if (uSsaoTaps <= 0 || rawDepth >= 0.9990) {
        fragColor = vec4(1.0);
        return;
    }
    float centerDepth = linearizeDepth(rawDepth);
    if (centerDepth > 64.0) {
        fragColor = vec4(1.0);
        return;
    }

    float radiusPx = clamp(54.0 / max(centerDepth, 2.5), 1.2, 4.2);
    vec2 radiusUv = uInvQuarterSize * radiusPx * uHdrUvScale;

    vec2 px = floor(gl_FragCoord.xy);
    vec2 flip = vec2(
        (mod(px.x, 2.0) > 0.5) ? 1.0 : -1.0,
        (mod(px.y, 2.0) > 0.5) ? 1.0 : -1.0
    );

    const vec2 K0 = vec2( 0.86,  0.24);
    const vec2 K1 = vec2(-0.48,  0.82);
    const vec2 K2 = vec2(-0.78, -0.44);
    const vec2 K3 = vec2( 0.36, -0.88);

    float occ = 0.0;
    float d0 = centerDepth - linearizeDepth(texture(uSceneDepth, clamp(sceneUv + K0 * flip * radiusUv, vec2(0.002), maxUv)).r);
    float d1 = centerDepth - linearizeDepth(texture(uSceneDepth, clamp(sceneUv + K1 * flip * radiusUv, vec2(0.002), maxUv)).r);
    float d2 = centerDepth - linearizeDepth(texture(uSceneDepth, clamp(sceneUv + K2 * flip * radiusUv, vec2(0.002), maxUv)).r);
    float d3 = centerDepth - linearizeDepth(texture(uSceneDepth, clamp(sceneUv + K3 * flip * radiusUv, vec2(0.002), maxUv)).r);

    occ += step(0.10, d0) * (1.0 - smoothstep(0.85, 2.4, d0));
    occ += step(0.10, d1) * (1.0 - smoothstep(0.85, 2.4, d1));
    occ += step(0.10, d2) * (1.0 - smoothstep(0.85, 2.4, d2));
    occ += step(0.10, d3) * (1.0 - smoothstep(0.85, 2.4, d3));

    float ao = clamp(1.0 - occ * 0.095, 0.70, 1.0);
    fragColor = vec4(ao, ao, ao, 1.0);
}
"""

        // Single-pass 4-tap diagonal tent blur for quarter-res SSAO
        private const val SSAO_BLUR_FS = """#version 300 es
precision mediump float;
uniform sampler2D uAoTex;
uniform vec2 uTexelStep;
uniform vec2 uQuarterUvScale;
in vec2 vUv;
out vec4 fragColor;
void main() {
    vec2 qUv = vUv * uQuarterUvScale;
    vec2 maxUv = uQuarterUvScale - uTexelStep * 0.5;
    float c = texture(uAoTex, clamp(qUv + vec2( uTexelStep.x,  uTexelStep.y), vec2(0.0), maxUv)).r;
    c      += texture(uAoTex, clamp(qUv + vec2(-uTexelStep.x,  uTexelStep.y), vec2(0.0), maxUv)).r;
    c      += texture(uAoTex, clamp(qUv + vec2( uTexelStep.x, -uTexelStep.y), vec2(0.0), maxUv)).r;
    c      += texture(uAoTex, clamp(qUv + vec2(-uTexelStep.x, -uTexelStep.y), vec2(0.0), maxUv)).r;
    float ao = c * 0.25;
    fragColor = vec4(ao, ao, ao, 1.0);
}
"""

        // Pass 1 of 2-pass Quarter-res Bloom: 4-tap box downsample + soft threshold
        private const val BLOOM_EXTRACT_FS = """#version 300 es
precision mediump float;
uniform sampler2D uSceneColor;
uniform vec2 uInvHdrTexSize;
uniform vec2 uHdrUvScale;
in vec2 vUv;
out vec4 fragColor;
void main() {
    vec2 sceneUv = vUv * uHdrUvScale;
    vec2 maxUv = uHdrUvScale - uInvHdrTexSize * 0.5;
    vec2 d = uInvHdrTexSize * 1.25;
    vec3 c = texture(uSceneColor, clamp(sceneUv + vec2(-d.x, -d.y), vec2(0.0), maxUv)).rgb
           + texture(uSceneColor, clamp(sceneUv + vec2( d.x, -d.y), vec2(0.0), maxUv)).rgb
           + texture(uSceneColor, clamp(sceneUv + vec2(-d.x,  d.y), vec2(0.0), maxUv)).rgb
           + texture(uSceneColor, clamp(sceneUv + vec2( d.x,  d.y), vec2(0.0), maxUv)).rgb;
    c *= 0.25;
    float lum = dot(c, vec3(0.2126, 0.7152, 0.0722));
    float soft = smoothstep(0.92, 1.55, lum);
    fragColor = vec4(c * soft * 0.54, 1.0);
}
"""

        // Pass 2 of 2-pass Quarter-res Bloom: single 4-tap diagonal tent filter (replaces 2 separable passes!)
        internal const val BLOOM_TENT_BLUR_FS = """#version 300 es
precision mediump float;
uniform sampler2D uTex;
uniform vec2 uTexelStep;
uniform vec2 uQuarterUvScale;
in vec2 vUv;
out vec4 fragColor;
void main() {
    vec2 qUv = vUv * uQuarterUvScale;
    vec2 maxUv = uQuarterUvScale - uTexelStep * 0.5;
    vec2 d = uTexelStep * 1.65;
    vec3 sum = texture(uTex, clamp(qUv + vec2(-d.x, -d.y), vec2(0.0), maxUv)).rgb
             + texture(uTex, clamp(qUv + vec2( d.x, -d.y), vec2(0.0), maxUv)).rgb
             + texture(uTex, clamp(qUv + vec2(-d.x,  d.y), vec2(0.0), maxUv)).rgb
             + texture(uTex, clamp(qUv + vec2( d.x,  d.y), vec2(0.0), maxUv)).rgb;
    fragColor = vec4(sum * 0.25, 1.0);
}
"""

        // Single-resolve composite: Fast 5-tap Cross FXAA-lite + SSAO + 2-Pass Bloom + ACES + Natural Kerala Grade
        internal const val HDR_COMPOSITE_FS = """#version 300 es
precision mediump float;

uniform sampler2D uSceneColor;
uniform sampler2D uAoTex;
uniform sampler2D uBloomTex;
uniform vec2 uInvHdrTexSize;
uniform vec2 uHdrUvScale;
uniform vec2 uQuarterUvScale;
uniform float uSsaoEnabled;
uniform float uBloomEnabled;
uniform float uFxaaEnabled;
uniform float uOvercast;
uniform float uOverdrawDebug;

in vec2 vUv;
out vec4 fragColor;

float calcLuma(vec3 rgb) {
    return dot(rgb, vec3(0.299, 0.587, 0.114));
}

// Fast 5-tap cross FXAA-lite (max 5 taps total vs 11-tap path -> 55% lower fragment bandwidth!)
vec3 sampleFxaa5Tap(vec2 uv, vec2 maxUv) {
    vec3 rgbM = texture(uSceneColor, clamp(uv, vec2(0.0), maxUv)).rgb;
    if (uFxaaEnabled < 0.5) return rgbM;

    vec2 off = uInvHdrTexSize;
    vec3 rgbN = texture(uSceneColor, clamp(uv + vec2(0.0, -off.y), vec2(0.0), maxUv)).rgb;
    vec3 rgbS = texture(uSceneColor, clamp(uv + vec2(0.0,  off.y), vec2(0.0), maxUv)).rgb;
    vec3 rgbW = texture(uSceneColor, clamp(uv + vec2(-off.x, 0.0), vec2(0.0), maxUv)).rgb;
    vec3 rgbE = texture(uSceneColor, clamp(uv + vec2( off.x, 0.0), vec2(0.0), maxUv)).rgb;

    float lM = calcLuma(rgbM);
    float lN = calcLuma(rgbN);
    float lS = calcLuma(rgbS);
    float lW = calcLuma(rgbW);
    float lE = calcLuma(rgbE);

    float lMin = min(lM, min(min(lN, lS), min(lW, lE)));
    float lMax = max(lM, max(max(lN, lS), max(lW, lE)));
    float contrast = lMax - lMin;
    if (contrast < max(0.055, lMax * 0.115)) return rgbM;

    float gradH = abs((lW + lE) - 2.0 * lM);
    float gradV = abs((lN + lS) - 2.0 * lM);
    vec3 blendPair = (gradH >= gradV) ? (rgbN + rgbS) * 0.5 : (rgbW + rgbE) * 0.5;
    float edgeW = clamp((contrast / max(lMax, 0.08)) * 0.55, 0.0, 0.45);
    return mix(rgbM, blendPair, edgeW);
}

vec3 acesFilm(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

// Photorealistic warm Kerala sunlight / cool humid canopy shadow grade (ZERO neon green boost!)
vec3 keralaNaturalGrade(vec3 c, float overcast) {
    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
    vec3 warmSun = vec3(1.032, 1.010, 0.972);
    vec3 coolShadow = vec3(0.975, 1.000, 1.032);
    vec3 graded = c * mix(coolShadow, warmSun, smoothstep(0.14, 0.76, luma));

    // Gently tame overly vivid greens so tropical canopies & grass stay photographic without darkening foliage
    float greenExcess = max(graded.g - max(graded.r, graded.b), 0.0);
    graded.g -= greenExcess * 0.07;
    graded.r += greenExcess * 0.025;

    float sat = mix(1.02, 0.93, overcast);
    graded = mix(vec3(luma), graded, sat);
    graded = mix(graded, graded * graded * (3.0 - 2.0 * graded), 0.04);
    return clamp(graded, 0.0, 1.0);
}

void main() {
    vec2 sceneUv = vUv * uHdrUvScale;
    vec2 maxSceneUv = uHdrUvScale - uInvHdrTexSize * 0.5;
    vec2 qUv = vUv * uQuarterUvScale;

    if (uOverdrawDebug > 0.5) {
        float layers = texture(uSceneColor, clamp(sceneUv, vec2(0.0), maxSceneUv)).r * 8.0;
        vec3 col = mix(vec3(0.04, 0.10, 0.22), vec3(0.05, 0.65, 0.95), clamp(layers * 0.5, 0.0, 1.0));
        col = mix(col, vec3(0.18, 0.88, 0.30), smoothstep(1.8, 3.2, layers));
        col = mix(col, vec3(0.98, 0.85, 0.12), smoothstep(3.2, 5.5, layers));
        col = mix(col, vec3(0.98, 0.14, 0.12), smoothstep(5.5, 8.5, layers));
        fragColor = vec4(col, 1.0);
        return;
    }

    vec3 hdr = sampleFxaa5Tap(sceneUv, maxSceneUv);

    if (uSsaoEnabled > 0.5) {
        hdr *= texture(uAoTex, qUv).r;
    }
    if (uBloomEnabled > 0.5) {
        hdr += texture(uBloomTex, qUv).rgb * 0.22;
    }

    vec3 mapped = acesFilm(hdr * 1.09);
    mapped = keralaNaturalGrade(mapped, uOvercast);

    vec2 centered = vUv * 2.0 - 1.0;
    float vig = 1.0 - dot(centered * vec2(0.80, 0.92), centered * vec2(0.80, 0.92)) * 0.11;
    mapped *= clamp(vig, 0.82, 1.0);

    fragColor = vec4(mapped, 1.0);
}
"""
    }

    private var quadVbo = 0
    private var ssaoProg = 0
    private var ssaoBlurProg = 0
    private var bloomExtractProg = 0
    private var bloomTentProg = 0
    private var compositeProg = 0

    // Cached uniform locations (zero per-frame glGetUniformLocation calls)
    private var uSsaoDepth = -1
    private var uSsaoInvQuarter = -1
    private var uSsaoHdrUvScale = -1
    private var uSsaoNearFar = -1
    private var uSsaoTaps = -1

    private var uSbAoTex = -1
    private var uSbTexelStep = -1
    private var uSbQuarterUvScale = -1

    private var uBeSceneColor = -1
    private var uBeInvHdrTex = -1
    private var uBeHdrUvScale = -1

    private var uBtTex = -1
    private var uBtTexelStep = -1
    private var uBtQuarterUvScale = -1

    private var uCompSceneColor = -1
    private var uCompAoTex = -1
    private var uCompBloomTex = -1
    private var uCompInvHdrTex = -1
    private var uCompHdrUvScale = -1
    private var uCompQuarterUvScale = -1
    private var uCompSsaoEnabled = -1
    private var uCompBloomEnabled = -1
    private var uCompFxaaEnabled = -1
    private var uCompOvercast = -1
    private var uCompOverdrawDebug = -1

    // Full-size HDR FBO allocated ONCE per viewport size; renderScale uses dynamic viewport + uHdrUvScale!
    private var hdrFbo = 0
    private var hdrColorTex = 0
    private var hdrDepthTex = 0
    private var hdrW = 0
    private var hdrH = 0
    var activeSceneW = 0
        private set
    var activeSceneH = 0
        private set
    private var hdrReady = false
    var activeHdrFormatLabel: String = "NONE"
        private set
    var fboReallocCount: Int = 0
        private set

    // Quarter-res Bloom & SSAO FBOs (allocated ONCE per viewport size)
    private var quarterW = 0
    private var quarterH = 0
    private var activeQuarterW = 0
    private var activeQuarterH = 0
    private var bloomFboA = 0
    private var bloomTexA = 0
    private var bloomFboB = 0
    private var bloomTexB = 0
    private var ssaoFboA = 0
    private var ssaoTexA = 0
    private var ssaoFboB = 0
    private var ssaoTexB = 0

    // Cascaded Shadow Map Atlas FBO (2 cascades within 80m)
    private var shadowFbo = 0
    var shadowAtlasTexId = 0
        private set
    private var shadowAtlasSize = 0
    var activeShadowCascades = 0
        private set
    private var initializedCascadeCount = 0

    private val lastCascadeCamX = FloatArray(3) { Float.NaN }
    private val lastCascadeCamZ = FloatArray(3) { Float.NaN }
    private val lastCascadeUpdateFrame = LongArray(3) { -1000L }

    val lightMatrices = FloatArray(3 * 16)
    private val tmpView = FloatArray(16)
    private val tmpProj = FloatArray(16)
    private val tmpVp = FloatArray(16)

    // Pre-allocated scratch arrays (zero per-frame heap allocations)
    private val oneIntScratch = IntArray(1)
    private val depthAttachmentArray = intArrayOf(GLES30.GL_DEPTH_ATTACHMENT)
    private val colorAttachmentArray = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0)
    private val colorDepthAttachmentsArray = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_DEPTH_ATTACHMENT)

    var lastPostFxDrawCalls: Int = 0
        private set
    var lastPostFxTriangles: Int = 0
        private set

    private val tileOffsetX = intArrayOf(0, 1, 0)
    private val tileOffsetY = intArrayOf(0, 0, 1)

    fun resetGpuHandles() {
        quadVbo = 0
        ssaoProg = 0
        ssaoBlurProg = 0
        bloomExtractProg = 0
        bloomTentProg = 0
        compositeProg = 0
        hdrFbo = 0; hdrColorTex = 0; hdrDepthTex = 0; hdrW = 0; hdrH = 0; hdrReady = false
        activeSceneW = 0; activeSceneH = 0
        activeHdrFormatLabel = "NONE"
        fboReallocCount = 0
        quarterW = 0; quarterH = 0; activeQuarterW = 0; activeQuarterH = 0
        bloomFboA = 0; bloomTexA = 0; bloomFboB = 0; bloomTexB = 0
        ssaoFboA = 0; ssaoTexA = 0; ssaoFboB = 0; ssaoTexB = 0
        shadowFbo = 0; shadowAtlasTexId = 0; shadowAtlasSize = 0; activeShadowCascades = 0
        initializedCascadeCount = 0
        for (i in 0..2) {
            lastCascadeCamX[i] = Float.NaN
            lastCascadeCamZ[i] = Float.NaN
            lastCascadeUpdateFrame[i] = -1000L
        }
    }

    fun initGl() {
        val quadVerts = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val fb = ByteBuffer.allocateDirect(quadVerts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(quadVerts); fb.position(0)
        GLES30.glGenBuffers(1, oneIntScratch, 0)
        quadVbo = oneIntScratch[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quadVerts.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        val postProgs = GlShaderProgramCache.getOrCompileBatch(
            listOf(
                GlShaderProgramCache.ShaderSpec("post_ssao", FULLSCREEN_VS, QUARTER_RES_SSAO_FS),
                GlShaderProgramCache.ShaderSpec("post_ssao_blur", FULLSCREEN_VS, SSAO_BLUR_FS),
                GlShaderProgramCache.ShaderSpec("post_bloom_extract", FULLSCREEN_VS, BLOOM_EXTRACT_FS),
                GlShaderProgramCache.ShaderSpec("post_bloom_tent", FULLSCREEN_VS, BLOOM_TENT_BLUR_FS),
                GlShaderProgramCache.ShaderSpec("post_composite", FULLSCREEN_VS, HDR_COMPOSITE_FS)
            )
        )
        ssaoProg = postProgs[0]
        ssaoBlurProg = postProgs[1]
        bloomExtractProg = postProgs[2]
        bloomTentProg = postProgs[3]
        compositeProg = postProgs[4]

        if (ssaoProg != 0) {
            uSsaoDepth = GLES30.glGetUniformLocation(ssaoProg, "uSceneDepth")
            uSsaoInvQuarter = GLES30.glGetUniformLocation(ssaoProg, "uInvQuarterSize")
            uSsaoHdrUvScale = GLES30.glGetUniformLocation(ssaoProg, "uHdrUvScale")
            uSsaoNearFar = GLES30.glGetUniformLocation(ssaoProg, "uNearFar")
            uSsaoTaps = GLES30.glGetUniformLocation(ssaoProg, "uSsaoTaps")
        }
        if (ssaoBlurProg != 0) {
            uSbAoTex = GLES30.glGetUniformLocation(ssaoBlurProg, "uAoTex")
            uSbTexelStep = GLES30.glGetUniformLocation(ssaoBlurProg, "uTexelStep")
            uSbQuarterUvScale = GLES30.glGetUniformLocation(ssaoBlurProg, "uQuarterUvScale")
        }
        if (bloomExtractProg != 0) {
            uBeSceneColor = GLES30.glGetUniformLocation(bloomExtractProg, "uSceneColor")
            uBeInvHdrTex = GLES30.glGetUniformLocation(bloomExtractProg, "uInvHdrTexSize")
            uBeHdrUvScale = GLES30.glGetUniformLocation(bloomExtractProg, "uHdrUvScale")
        }
        if (bloomTentProg != 0) {
            uBtTex = GLES30.glGetUniformLocation(bloomTentProg, "uTex")
            uBtTexelStep = GLES30.glGetUniformLocation(bloomTentProg, "uTexelStep")
            uBtQuarterUvScale = GLES30.glGetUniformLocation(bloomTentProg, "uQuarterUvScale")
        }
        if (compositeProg != 0) {
            uCompSceneColor = GLES30.glGetUniformLocation(compositeProg, "uSceneColor")
            uCompAoTex = GLES30.glGetUniformLocation(compositeProg, "uAoTex")
            uCompBloomTex = GLES30.glGetUniformLocation(compositeProg, "uBloomTex")
            uCompInvHdrTex = GLES30.glGetUniformLocation(compositeProg, "uInvHdrTexSize")
            uCompHdrUvScale = GLES30.glGetUniformLocation(compositeProg, "uHdrUvScale")
            uCompQuarterUvScale = GLES30.glGetUniformLocation(compositeProg, "uQuarterUvScale")
            uCompSsaoEnabled = GLES30.glGetUniformLocation(compositeProg, "uSsaoEnabled")
            uCompBloomEnabled = GLES30.glGetUniformLocation(compositeProg, "uBloomEnabled")
            uCompFxaaEnabled = GLES30.glGetUniformLocation(compositeProg, "uFxaaEnabled")
            uCompOvercast = GLES30.glGetUniformLocation(compositeProg, "uOvercast")
            uCompOverdrawDebug = GLES30.glGetUniformLocation(compositeProg, "uOverdrawDebug")
        }
    }

    /**
     * Ensures HDR & Quarter-res FBOs exist at full surface dimensions `(width, height)`.
     * Changing [renderScale] NEVER reallocates FBOs — it only updates the active dynamic viewport!
     */
    fun ensureTargets(
        width: Int,
        height: Int,
        quality: GraphicsQualityPreset,
        renderScale: Float = 1.0f,
        effectiveShadowCascades: Int = quality.shadowCascades,
        forceHdrForOverdraw: Boolean = false
    ) {
        ensureShadowAtlas(quality, effectiveShadowCascades)
        if ((!quality.enableHdrPostProcess && !forceHdrForOverdraw) || compositeProg == 0) {
            hdrReady = false
            return
        }
        val fullW = width.coerceAtLeast(320)
        val fullH = height.coerceAtLeast(180)
        if (!hdrReady || hdrW != fullW || hdrH != fullH) {
            allocateHdrAndQuarterResFbos(fullW, fullH)
        }
        // Apply dynamic render scale strictly via viewport dimensions (0 FBO reallocations!)
        val clampedScale = renderScale.coerceIn(AdaptiveQualityController.MIN_RENDER_SCALE, 1.0f)
        activeSceneW = (hdrW * clampedScale).roundToInt().coerceIn(320, hdrW)
        activeSceneH = (hdrH * clampedScale).roundToInt().coerceIn(180, hdrH)
        activeQuarterW = (activeSceneW / POSTFX_RES_DIVISOR).coerceIn(64, quarterW.coerceAtLeast(64))
        activeQuarterH = (activeSceneH / POSTFX_RES_DIVISOR).coerceIn(36, quarterH.coerceAtLeast(36))
    }

    private fun ensureShadowAtlas(quality: GraphicsQualityPreset, effectiveCascades: Int) {
        val targetCascades = effectiveCascades.coerceIn(0, 2)
        val targetSize = quality.shadowAtlasSize.coerceIn(0, 2048)
        if (targetCascades <= 0 || targetSize <= 0) {
            activeShadowCascades = 0
            return
        }
        if (shadowFbo != 0 && shadowAtlasTexId != 0 && shadowAtlasSize == targetSize) {
            activeShadowCascades = targetCascades
            return
        }

        if (shadowFbo != 0) {
            oneIntScratch[0] = shadowFbo
            GLES30.glDeleteFramebuffers(1, oneIntScratch, 0)
            shadowFbo = 0
        }
        if (shadowAtlasTexId != 0) {
            oneIntScratch[0] = shadowAtlasTexId
            GLES30.glDeleteTextures(1, oneIntScratch, 0)
            shadowAtlasTexId = 0
        }

        GLES30.glGenTextures(1, oneIntScratch, 0)
        shadowAtlasTexId = oneIntScratch[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowAtlasTexId)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24,
            targetSize, targetSize, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glGenFramebuffers(1, oneIntScratch, 0)
        shadowFbo = oneIntScratch[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, shadowAtlasTexId, 0
        )
        oneIntScratch[0] = GLES30.GL_NONE
        GLES30.glDrawBuffers(1, oneIntScratch, 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)

        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        if (status == GLES30.GL_FRAMEBUFFER_COMPLETE) {
            shadowAtlasSize = targetSize
            activeShadowCascades = targetCascades
            initializedCascadeCount = 0
            for (i in 0..2) {
                lastCascadeCamX[i] = Float.NaN
                lastCascadeCamZ[i] = Float.NaN
                lastCascadeUpdateFrame[i] = -1000L
            }
            Log.i(TAG, "CSM Shadow Atlas ready: ${targetSize}x${targetSize}, $targetCascades cascades (<= 80m)")
        } else {
            Log.w(TAG, "CSM FBO incomplete (0x${Integer.toHexString(status)}); disabling shadows")
            oneIntScratch[0] = shadowFbo; GLES30.glDeleteFramebuffers(1, oneIntScratch, 0)
            oneIntScratch[0] = shadowAtlasTexId; GLES30.glDeleteTextures(1, oneIntScratch, 0)
            shadowFbo = 0; shadowAtlasTexId = 0; shadowAtlasSize = 0; activeShadowCascades = 0
        }
    }

    private fun allocateHdrAndQuarterResFbos(w: Int, h: Int) {
        releaseHdrFbos()
        fboReallocCount++
        if (createSceneFbo(w, h, useR11G11B10F = true)) {
            activeHdrFormatLabel = HDR_INTERNAL_FORMAT_NAME
        } else {
            Log.w(TAG, "GL_R11F_G11F_B10F FBO unsupported; falling back to GL_RGBA8")
            if (!createSceneFbo(w, h, useR11G11B10F = false)) {
                hdrReady = false
                activeHdrFormatLabel = "NONE"
                return
            }
            activeHdrFormatLabel = "GL_RGBA8"
        }

        val qw = (w / POSTFX_RES_DIVISOR).coerceAtLeast(64)
        val qh = (h / POSTFX_RES_DIVISOR).coerceAtLeast(36)
        quarterW = qw
        quarterH = qh
        activeQuarterW = qw
        activeQuarterH = qh

        val bA = createColorOnlyFbo(qw, qh)
        val bB = createColorOnlyFbo(qw, qh)
        bloomFboA = bA.first; bloomTexA = bA.second
        bloomFboB = bB.first; bloomTexB = bB.second

        val sA = createColorOnlyFbo(qw, qh)
        val sB = createColorOnlyFbo(qw, qh)
        ssaoFboA = sA.first; ssaoTexA = sA.second
        ssaoFboB = sB.first; ssaoTexB = sB.second

        hdrW = w
        hdrH = h
        activeSceneW = w
        activeSceneH = h
        hdrReady = true
        Log.i(TAG, "Static Scene FBO ready: ${w}x${h} ($activeHdrFormatLabel), quarter-res PostFX: ${qw}x${qh} (dynamic-viewport scaling, realloc #$fboReallocCount)")
    }

    private fun createSceneFbo(w: Int, h: Int, useR11G11B10F: Boolean): Boolean {
        while (GLES30.glGetError() != GLES30.GL_NO_ERROR) {
            // drain stale GL errors before checking FBO format support
        }
        val texIds = IntArray(2)
        GLES30.glGenTextures(2, texIds, 0)
        val cTex = texIds[0]
        val dTex = texIds[1]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, cTex)
        if (useR11G11B10F) {
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R11F_G11F_B10F,
                w, h, 0, GLES30.GL_RGB, GLES30.GL_UNSIGNED_INT_10F_11F_11F_REV, null
            )
            if (GLES30.glGetError() != GLES30.GL_NO_ERROR) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
                GLES30.glDeleteTextures(2, texIds, 0)
                return false
            }
        } else {
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
                w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )
        }
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, dTex)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24,
            w, h, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glGenFramebuffers(1, oneIntScratch, 0)
        val fbo = oneIntScratch[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, cTex, 0)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, dTex, 0)

        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        if (status == GLES30.GL_FRAMEBUFFER_COMPLETE) {
            hdrFbo = fbo
            hdrColorTex = cTex
            hdrDepthTex = dTex
            return true
        }
        oneIntScratch[0] = fbo; GLES30.glDeleteFramebuffers(1, oneIntScratch, 0)
        GLES30.glDeleteTextures(2, texIds, 0)
        return false
    }

    private fun createColorOnlyFbo(w: Int, h: Int): Pair<Int, Int> {
        GLES30.glGenTextures(1, oneIntScratch, 0)
        val texId = oneIntScratch[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glGenFramebuffers(1, oneIntScratch, 0)
        val fboId = oneIntScratch[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texId, 0)
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            Log.w(TAG, "Quarter-res ColorOnly FBO incomplete (0x${Integer.toHexString(status)})")
            oneIntScratch[0] = fboId; GLES30.glDeleteFramebuffers(1, oneIntScratch, 0)
            oneIntScratch[0] = texId; GLES30.glDeleteTextures(1, oneIntScratch, 0)
            return 0 to 0
        }
        return fboId to texId
    }

    private fun releaseHdrFbos() {
        fun delFbo(id: Int): Int { if (id != 0) { oneIntScratch[0] = id; GLES30.glDeleteFramebuffers(1, oneIntScratch, 0) }; return 0 }
        fun delTex(id: Int): Int { if (id != 0) { oneIntScratch[0] = id; GLES30.glDeleteTextures(1, oneIntScratch, 0) }; return 0 }
        hdrFbo = delFbo(hdrFbo); hdrColorTex = delTex(hdrColorTex); hdrDepthTex = delTex(hdrDepthTex)
        bloomFboA = delFbo(bloomFboA); bloomTexA = delTex(bloomTexA)
        bloomFboB = delFbo(bloomFboB); bloomTexB = delTex(bloomTexB)
        ssaoFboA = delFbo(ssaoFboA); ssaoTexA = delTex(ssaoTexA)
        ssaoFboB = delFbo(ssaoFboB); ssaoTexB = delTex(ssaoTexB)
        hdrReady = false
    }

    fun nextCascadeToUpdate(
        frameIndex: Long,
        camX: Float,
        camZ: Float,
        quality: GraphicsQualityPreset
    ): Int {
        if (activeShadowCascades <= 0 || shadowFbo == 0 || shadowAtlasSize <= 0) return -1
        if (initializedCascadeCount < activeShadowCascades) {
            val c = initializedCascadeCount++
            lastCascadeCamX[c] = camX
            lastCascadeCamZ[c] = camZ
            lastCascadeUpdateFrame[c] = frameIndex
            return c
        }

        val minMoveC0 = quality.shadowMinMoveMeters
        val dx0 = camX - lastCascadeCamX[0]
        val dz0 = camZ - lastCascadeCamZ[0]
        val moved0Sq = dx0 * dx0 + dz0 * dz0
        val age0 = frameIndex - lastCascadeUpdateFrame[0]
        if (age0 >= 3L && (moved0Sq >= minMoveC0 * minMoveC0 || age0 >= quality.shadowStaticCadenceFrames.toLong())) {
            lastCascadeCamX[0] = camX
            lastCascadeCamZ[0] = camZ
            lastCascadeUpdateFrame[0] = frameIndex
            return 0
        }

        if (activeShadowCascades >= 2) {
            val minMoveC1 = (minMoveC0 * 4.0f).coerceAtLeast(8.0f)
            val dx1 = camX - lastCascadeCamX[1]
            val dz1 = camZ - lastCascadeCamZ[1]
            val moved1Sq = dx1 * dx1 + dz1 * dz1
            val age1 = frameIndex - lastCascadeUpdateFrame[1]
            val c1Cadence = (quality.shadowStaticCadenceFrames * 3).toLong().coerceAtLeast(18L)
            if (age1 >= 8L && (moved1Sq >= minMoveC1 * minMoveC1 || age1 >= c1Cadence)) {
                lastCascadeCamX[1] = camX
                lastCascadeCamZ[1] = camZ
                lastCascadeUpdateFrame[1] = frameIndex
                return 1
            }
        }
        return -1
    }

    fun updateSingleCascadeMatrix(cascadeIdx: Int, camX: Float, camZ: Float, fwdX: Float, fwdZ: Float) {
        if (cascadeIdx < 0 || cascadeIdx >= activeShadowCascades || shadowAtlasSize <= 0) return
        val tilePx = (shadowAtlasSize / 2).toFloat()
        val fLen = sqrt(fwdX * fwdX + fwdZ * fwdZ).coerceAtLeast(1e-4f)
        val nfx = fwdX / fLen
        val nfz = fwdZ / fLen

        val sx = SUN_DIR[0]
        val sy = SUN_DIR[1]
        val sz = SUN_DIR[2]

        val radius = CASCADE_RADII[cascadeIdx]
        val forwardShift = radius * 0.56f
        val worldUnitsPerTexel = (radius * 2.0f) / tilePx
        val rawCx = camX + nfx * forwardShift
        val rawCz = camZ + nfz * forwardShift
        val cx = floor(rawCx / worldUnitsPerTexel) * worldUnitsPerTexel
        val cz = floor(rawCz / worldUnitsPerTexel) * worldUnitsPerTexel
        val cy = 2.0f

        val dist = 180f
        Matrix.setLookAtM(
            tmpView, 0,
            cx + sx * dist, cy + sy * dist, cz + sz * dist,
            cx, cy, cz,
            0f, 1f, 0f
        )
        Matrix.orthoM(tmpProj, 0, -radius, radius, -radius, radius, 8f, 360f)
        Matrix.multiplyMM(tmpVp, 0, tmpProj, 0, tmpView, 0)
        System.arraycopy(tmpVp, 0, lightMatrices, cascadeIdx * 16, 16)
    }

    fun beginShadowPassForCascade(cascadeIdx: Int): Boolean {
        if (cascadeIdx < 0 || cascadeIdx >= activeShadowCascades || shadowFbo == 0 || shadowAtlasSize <= 0) return false
        val half = shadowAtlasSize / 2
        val ox = tileOffsetX[cascadeIdx] * half
        val oy = tileOffsetY[cascadeIdx] * half
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glViewport(ox, oy, half, half)
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        GLES30.glScissor(ox, oy, half, half)
        GLES30.glColorMask(false, false, false, false)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(1.8f, 3.2f)
        return true
    }

    fun endShadowPass() {
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glColorMask(true, true, true, true)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    fun beginScenePass(viewportW: Int, viewportH: Int): Boolean {
        if (hdrReady && hdrFbo != 0) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, hdrFbo)
            GLES30.glViewport(0, 0, activeSceneW, activeSceneH)
            return true
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewportW, viewportH)
        return false
    }

    private var lastDoSsao = false
    private var lastDoBloom = false

    fun executePostProcessToScreen(
        viewportW: Int,
        viewportH: Int,
        nearZ: Float,
        farZ: Float,
        quality: GraphicsQualityPreset,
        overcastBlend: Float,
        effectiveSsaoTaps: Int = quality.ssaoTapCount,
        effectiveBloom: Boolean = quality.enableBloom,
        overdrawDebug: Boolean = false
    ) {
        executeBloomAndSsao(
            nearZ = nearZ,
            farZ = farZ,
            effectiveSsaoTaps = effectiveSsaoTaps,
            effectiveBloom = effectiveBloom,
            overdrawDebug = overdrawDebug
        )
        executeTonemapCompositeToScreen(
            viewportW = viewportW,
            viewportH = viewportH,
            quality = quality,
            overcastBlend = overcastBlend,
            overdrawDebug = overdrawDebug
        )
    }

    fun executeBloomAndSsao(
        nearZ: Float,
        farZ: Float,
        effectiveSsaoTaps: Int,
        effectiveBloom: Boolean,
        overdrawDebug: Boolean = false
    ) {
        lastPostFxDrawCalls = 0
        lastPostFxTriangles = 0
        lastDoSsao = false
        lastDoBloom = false
        if (!hdrReady || hdrFbo == 0 || compositeProg == 0) return

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)

        var draws = 0
        val invHdrTexW = 1.0f / hdrW.toFloat()
        val invHdrTexH = 1.0f / hdrH.toFloat()
        val hdrUvScaleX = activeSceneW.toFloat() / hdrW.toFloat()
        val hdrUvScaleY = activeSceneH.toFloat() / hdrH.toFloat()
        val invQTexW = 1.0f / quarterW.toFloat()
        val invQTexH = 1.0f / quarterH.toFloat()
        val qUvScaleX = activeQuarterW.toFloat() / quarterW.toFloat()
        val qUvScaleY = activeQuarterH.toFloat() / quarterH.toFloat()

        // 1. Quarter-Resolution Depth SSAO + Single 4-Tap Tent Blur
        val doSsao = !overdrawDebug && effectiveSsaoTaps > 0 && ssaoProg != 0 && ssaoBlurProg != 0 && ssaoFboA != 0 && ssaoFboB != 0
        lastDoSsao = doSsao
        if (doSsao) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, ssaoFboA)
            GLES30.glViewport(0, 0, activeQuarterW, activeQuarterH)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glUseProgram(ssaoProg)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrDepthTex)
            GLES30.glUniform1i(uSsaoDepth, 0)
            GLES30.glUniform2f(uSsaoInvQuarter, 1.0f / activeQuarterW.toFloat(), 1.0f / activeQuarterH.toFloat())
            GLES30.glUniform2f(uSsaoHdrUvScale, hdrUvScaleX, hdrUvScaleY)
            GLES30.glUniform2f(uSsaoNearFar, nearZ, farZ)
            GLES30.glUniform1i(uSsaoTaps, effectiveSsaoTaps)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            draws++

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, ssaoFboB)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glUseProgram(ssaoBlurProg)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ssaoTexA)
            GLES30.glUniform1i(uSbAoTex, 0)
            GLES30.glUniform2f(uSbTexelStep, invQTexW, invQTexH)
            GLES30.glUniform2f(uSbQuarterUvScale, qUvScaleX, qUvScaleY)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            draws++

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, ssaoFboA)
            GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, colorAttachmentArray, 0)
        }
        // Invalidate HDR depth immediately once SSAO (if enabled) has finished reading it
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, hdrFbo)
        GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, depthAttachmentArray, 0)

        // 2. 2-Pass Quarter-Resolution Bloom (Extract -> single 4-tap Diagonal Tent Blur)
        val doBloom = !overdrawDebug && effectiveBloom && bloomExtractProg != 0 && bloomTentProg != 0 && bloomFboA != 0 && bloomFboB != 0
        lastDoBloom = doBloom
        if (doBloom) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
            GLES30.glViewport(0, 0, activeQuarterW, activeQuarterH)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glUseProgram(bloomExtractProg)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrColorTex)
            GLES30.glUniform1i(uBeSceneColor, 0)
            GLES30.glUniform2f(uBeInvHdrTex, invHdrTexW, invHdrTexH)
            GLES30.glUniform2f(uBeHdrUvScale, hdrUvScaleX, hdrUvScaleY)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            draws++

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboB)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glUseProgram(bloomTentProg)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA)
            GLES30.glUniform1i(uBtTex, 0)
            GLES30.glUniform2f(uBtTexelStep, invQTexW, invQTexH)
            GLES30.glUniform2f(uBtQuarterUvScale, qUvScaleX, qUvScaleY)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            draws++

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
            GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, colorAttachmentArray, 0)
        }

        lastPostFxDrawCalls = draws
        lastPostFxTriangles = draws * 2
    }

    fun executeTonemapCompositeToScreen(
        viewportW: Int,
        viewportH: Int,
        quality: GraphicsQualityPreset,
        overcastBlend: Float,
        overdrawDebug: Boolean = false
    ) {
        if (!hdrReady || hdrFbo == 0 || compositeProg == 0) return

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)

        val invHdrTexW = 1.0f / hdrW.toFloat()
        val invHdrTexH = 1.0f / hdrH.toFloat()
        val hdrUvScaleX = activeSceneW.toFloat() / hdrW.toFloat()
        val hdrUvScaleY = activeSceneH.toFloat() / hdrH.toFloat()
        val qUvScaleX = activeQuarterW.toFloat() / quarterW.toFloat()
        val qUvScaleY = activeQuarterH.toFloat() / quarterH.toFloat()
        val doSsao = lastDoSsao
        val doBloom = lastDoBloom

        // 3. Single Final Resolve to Default Screen Framebuffer (FBO 0)
        // TBDR CRITICAL: glClear(GL_COLOR_BUFFER_BIT) prevents Mali/Adreno from loading previous backbuffer from DRAM!
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewportW, viewportH)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glUseProgram(compositeProg)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrColorTex)
        GLES30.glUniform1i(uCompSceneColor, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (doSsao) ssaoTexB else hdrColorTex)
        GLES30.glUniform1i(uCompAoTex, 1)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (doBloom) bloomTexB else hdrColorTex)
        GLES30.glUniform1i(uCompBloomTex, 2)

        GLES30.glUniform2f(uCompInvHdrTex, invHdrTexW, invHdrTexH)
        GLES30.glUniform2f(uCompHdrUvScale, hdrUvScaleX, hdrUvScaleY)
        GLES30.glUniform2f(uCompQuarterUvScale, qUvScaleX, qUvScaleY)
        GLES30.glUniform1f(uCompSsaoEnabled, if (doSsao) 1.0f else 0.0f)
        GLES30.glUniform1f(uCompBloomEnabled, if (doBloom) 1.0f else 0.0f)
        GLES30.glUniform1f(uCompFxaaEnabled, if (!overdrawDebug && quality.enableFxaa) 1.0f else 0.0f)
        GLES30.glUniform1f(uCompOvercast, overcastBlend)
        GLES30.glUniform1f(uCompOverdrawDebug, if (overdrawDebug) 1.0f else 0.0f)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // Invalidate consumed offscreen attachments so TBDR never flushes dead buffers back to RAM
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, hdrFbo)
        GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 2, colorDepthAttachmentsArray, 0)
        if (doSsao) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, ssaoFboB)
            GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, colorAttachmentArray, 0)
        }
        if (doBloom) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboB)
            GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, colorAttachmentArray, 0)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)

        lastPostFxDrawCalls += 1
        lastPostFxTriangles += 2

        // Restore GL state cleanly
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
    }

    private fun compileProgram(vsSrc: String, fsSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSrc)
        if (vs == 0 || fs == 0) return 0
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, oneIntScratch, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (oneIntScratch[0] == 0) {
            Log.e(TAG, "Link error: ${GLES30.glGetProgramInfoLog(prog)}")
            GLES30.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val sh = GLES30.glCreateShader(type)
        GLES30.glShaderSource(sh, src)
        GLES30.glCompileShader(sh)
        GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, oneIntScratch, 0)
        if (oneIntScratch[0] == 0) {
            Log.e(TAG, "Shader compile error ($type): ${GLES30.glGetShaderInfoLog(sh)}")
            GLES30.glDeleteShader(sh)
            return 0
        }
        return sh
    }
}
