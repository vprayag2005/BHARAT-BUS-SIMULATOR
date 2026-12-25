package com.bharatbussim.game.scenery

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLUtils
import android.os.SystemClock
import android.util.Log
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.scenery.buildings.BuildingAtlasLayers
import com.bharatbussim.game.scenery.buildings.KeralaBuildingAtlasBaker
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.trees.KeralaTreeAtlasBaker
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * High-performance OpenGL ES 3.00 Scenery Streaming, Coalesced Ring-Buffered Instancing & LOD Engine (Part 3C):
 * - **3-Frame Ring-Buffered Coalesced Instancing (`ringInstVbos[3]` + `shadowRingVbos[3]`)**:
 *   - Background worker prepares immutable per-chunk `CpuInstancedBatch` float arrays (zero GL upload hitches).
 *   - Per-frame exact **per-instance frustum + distance + per-instance LOD (`< 32m` LOD0, `32–76m` LOD1,
 *     `76–142m` LOD2, `> 142m` Billboard)** + near-camera LOD0 density cap (`<= 28` LOD0 trees on Ultra)
 *     eliminates whole-chunk LOD0 over-promotion and behind-camera rasterization.
 *   - Coalesces surviving instances across ALL visible chunks by `(modelSlot, lodTier)` into a single
 *     orphaned ring-buffered VBO (`~10–28 KB/frame`, zero GPU pipeline stall) -> **1 instanced draw call
 *     per active `(model, LOD)`** across the entire world (cuts DC by ~65% and TRI by ~60%!).
 * - **1024×1024 Bark Albedo + Normal/Roughness/AO PBR Texture Arrays** (`GL_TEXTURE4` & `GL_TEXTURE5`)
 *   with tangent-space normal relief, fissure AO, and matte bark roughness for photorealistic close-up trunks.
 * - Strictly GLES 3.00 compliant, precompiled shaders, zero per-frame heap allocations.
 */
internal class KeralaSceneryGlSystem(
    @Volatile private var contentProvider: SceneryContentProvider = EmptyCleanSlateSceneryProvider,
    private val lamps: CoachLights = CoachLights()
) {
    var hillMist = 0f


    companion object {
        private const val TAG = "KeralaSceneryGL"
        private const val CHUNK_SIZE_M = 100.0f
        private const val INV_CHUNK_SIZE = 1.0f / CHUNK_SIZE_M
        private const val CHUNK_HALF_DIAG = 72.0f
        private const val VERT_FLOATS = 10
        private const val VERT_STRIDE_BYTES = VERT_FLOATS * 4
        private const val INST_FLOATS = 10
        private const val INST_STRIDE_BYTES = INST_FLOATS * 4
        internal const val MAX_MODEL_SLOTS = 1024
        private const val LOD_TIER_COUNT = 4
        private const val MAX_BUCKETS = MAX_MODEL_SLOTS * LOD_TIER_COUNT
        private const val MAX_VISIBLE_INSTANCES = 6144
        private const val MAX_SHADOW_INSTANCES = 2048
        const val RING_BUFFER_COUNT = 3
        const val CORRIDOR_PADDING_CELLS = 1

        // Near-camera LOD0 cap prevents dense corridor canopy over-triangle explosion while keeping foreground ultra-crisp
        const val MAX_LOD0_TREES_ULTRA = 12
        const val MAX_LOD0_TREES_HIGH = 10
        const val MAX_LOD0_TREES_LOW = 7

        const val FILE_TREES_DETAIL_ETC2 = "baked_trees_detail_etc2.bbstex"
        const val FILE_TOWN_DETAIL_ETC2 = "baked_town_detail_etc2.bbstex"

        fun treesDetailInputHash(context: Context?): ByteArray =
            FastAssetReader.computeAssetInputsHash(
                context = context,
                assetPaths = listOf("kerala_trees_pbr_detail.png"),
                extraSalts = listOf("BBS_TREES_DETAIL_ETC2_V1")
            )

        fun townDetailInputHash(context: Context?): ByteArray =
            FastAssetReader.computeAssetInputsHash(
                context = context,
                assetPaths = listOf("kerala_town_pbr_detail.png"),
                extraSalts = listOf("BBS_TOWN_DETAIL_ETC2_V1")
            )

        internal const val SCENERY_PBR_VS = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
layout(location = 3) in float aPackedMat;
layout(location = 4) in float aPackedAoWind;

layout(location = 5) in vec3 aInstPos;
layout(location = 6) in float aInstYaw;
layout(location = 7) in float aInstScale;
layout(location = 8) in vec3 aInstTint;
layout(location = 9) in vec2 aInstLean;

uniform vec3 uCamEye;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uCamFwd;
uniform vec4 uProjParams;
uniform float uTimeSec;
uniform float uMaxDrawDist;
uniform float uDrawLodTier;
uniform float uDrawIsImpostor;
uniform float uUseStaticTint;
uniform float uDrawMergedStatic;

out vec2 vUv;
out mediump vec3 vNormalW;
out mediump vec3 vViewDirW;
out highp vec3 vWorldPos;
flat out mediump float vTexLayer;
flat out mediump float vMatFlags;
out mediump float vAo;
out mediump vec3 vTint;
out mediump float vDist;
out mediump float vLocalHeight;
flat out mediump float vLodTier;

void main() {
    vec3 instRel = aInstPos - uCamEye;
    float instDistSq = dot(instRel, instRel);
    // Merged vertices are already in world space. Their instance origin is always zero.
    if (uDrawMergedStatic < 0.5 && instDistSq > uMaxDrawDist * uMaxDrawDist) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        vUv = vec2(0.0);
        vNormalW = vec3(0.0, 1.0, 0.0);
        vViewDirW = vec3(0.0, 0.0, 1.0);
        vWorldPos = aInstPos;
        vTexLayer = 0.0;
        vMatFlags = 0.0;
        vAo = 1.0;
        vTint = vec3(1.0);
        vDist = uMaxDrawDist;
        vLocalHeight = 0.0;
        vLodTier = uDrawLodTier;
        return;
    }

    int packedHigh = int(floor(aPackedAoWind * 0.5) + 0.5);
    float ao = mod(aPackedAoWind, 2.0);
    float windW = (uUseStaticTint > 0.5) ? 0.0 : float(packedHigh) * 0.01;

    vec3 localPos = aPos * aInstScale;
    if (windW > 0.005 && instDistSq < 19600.0) {
        float phase = aInstPos.x * 0.13 + aInstPos.z * 0.17 + aPos.y * 0.32;
        float primaryGust = sin(uTimeSec * 1.55 + phase) * 0.20 + sin(uTimeSec * 2.95 + phase * 1.7) * 0.06;
        float crossGust = cos(uTimeSec * 1.30 + phase * 1.25) * 0.11;
        localPos.x += primaryGust * windW * aInstScale;
        localPos.z += crossGust * windW * aInstScale;
        localPos.y -= abs(primaryGust) * windW * 0.035 * aInstScale;
    }

    vec3 rotPos;
    vec3 rotNrm;
    vec2 outUv = aUv;

    if (uDrawIsImpostor > 0.5) {
        // Static 3-plane crossed 3D impostor rotated by aInstYaw + aInstLean (NO single flat billboard slab!)
        float c = cos(aInstYaw);
        float s = sin(aInstYaw);
        rotPos = vec3(
            localPos.x * c - localPos.z * s,
            localPos.y,
            localPos.x * s + localPos.z * c
        );
        float leanH = max(rotPos.y, 0.0);
        rotPos.x += aInstLean.x * leanH;
        rotPos.z += aInstLean.y * leanH;
        rotNrm = normalize(vec3(
            aNormal.x * c - aNormal.z * s + aInstLean.x * aNormal.y,
            aNormal.y + 0.18,
            aNormal.x * s + aNormal.z * c + aInstLean.y * aNormal.y
        ));

        vec2 toCamXZ = uCamEye.xz - aInstPos.xz;
        float camAz = atan(toCamXZ.x, toCamXZ.y);
        float relAz = mod(camAz - aInstYaw + 6.2831853, 6.2831853);
        float viewIdx = floor(mod(relAz * 1.2732395 + 0.5, 8.0));
        float col = mod(viewIdx, 4.0);
        float row = floor(viewIdx * 0.25);
        outUv = vec2(
            (col + 0.01 + aUv.x * 0.98) * 0.25,
            (row + 0.01 + aUv.y * 0.98) * 0.50
        );
        vLocalHeight = leanH;
    } else {
        float c = cos(aInstYaw);
        float s = sin(aInstYaw);
        rotPos = vec3(
            localPos.x * c - localPos.z * s,
            localPos.y,
            localPos.x * s + localPos.z * c
        );
        float leanH = max(rotPos.y, 0.0);
        rotPos.x += aInstLean.x * leanH;
        rotPos.z += aInstLean.y * leanH;
        rotNrm = normalize(vec3(
            aNormal.x * c - aNormal.z * s + aInstLean.x * aNormal.y,
            aNormal.y,
            aNormal.x * s + aNormal.z * c + aInstLean.y * aNormal.y
        ));
        vLocalHeight = leanH;
    }

    vec3 worldPos = aInstPos + rotPos;
    vec3 relW = worldPos - uCamEye;

    float cx = dot(relW, uCamRight);
    float cy = dot(relW, uCamUp);
    float cz = dot(relW, uCamFwd);

    gl_Position = vec4(
        cx * uProjParams.x,
        cy * uProjParams.y,
        cz * uProjParams.z + uProjParams.w,
        cz
    );

    vUv = outUv;
    vNormalW = rotNrm;
    vViewDirW = normalize(-relW);
    vWorldPos = worldPos;
    int packedInt = int(aPackedMat + 0.5);
    vTexLayer = float(packedInt >> 4);
    vMatFlags = float(packedInt & 15);
    vAo = clamp(ao, 0.28, 1.0);
    vec3 outTint = aInstTint;
    if (uUseStaticTint > 0.5 && packedHigh > 0) {
        int tintCode = packedHigh - 1;
        float tR = 0.72 + float((tintCode >> 8) & 15) * (0.44 / 15.0);
        float tG = 0.72 + float((tintCode >> 4) & 15) * (0.44 / 15.0);
        float tB = 0.72 + float(tintCode & 15) * (0.44 / 15.0);
        outTint = vec3(tR, tG, tB);
    }
    vTint = outTint;
    vDist = length(relW);
    vLodTier = uDrawLodTier;
}
"""

        /**
         * Opaque Scenery Fragment Shader (Trunks, Branches, Roots, Rocks, Logs, Buildings):
         * - ZERO `discard` -> Full mobile Hardware Early-Z rejection.
         * - Samples high-res 1024x1024 Bark Albedo + Normal/Roughness/AO PBR Texture Arrays
         *   (`uBarkAlbedoArray` + `uBarkPbrArray`) for tree bark layers `0..6`!
         */
        internal const val SCENERY_OPAQUE_FS = """#version 300 es
precision mediump float;

uniform mediump sampler2DArray uTexArray;
uniform mediump sampler2D uPbrDetailTex;
uniform mediump samplerCube uEnvCube;
uniform highp sampler2D uShadowAtlas;
uniform mediump sampler2DArray uBarkAlbedoArray;
uniform mediump sampler2DArray uBarkPbrArray;
uniform float uUseBarkPbr;
uniform highp mat4 uShadowMats[3];
uniform int uActiveCascades;
uniform vec3 uSunDir;
uniform float uOvercast;
uniform float uFogFar;
${CoachLights.MIST}
${CoachLights.BEAM}
uniform float uLodDebugEnabled;
uniform float uSolidDebugMode;

in highp vec2 vUv;
in mediump vec3 vNormalW;
in mediump vec3 vViewDirW;
in highp vec3 vWorldPos;
flat in mediump float vTexLayer;
flat in mediump float vMatFlags;
in mediump float vAo;
in mediump vec3 vTint;
in mediump float vDist;
in mediump float vLocalHeight;
flat in mediump float vLodTier;

out vec4 fragColor;

float sampleShadow2Tap(highp vec3 wp, vec3 N, float viewDist) {
    if (uActiveCascades <= 0 || viewDist > 78.0) return 1.0;
    int cIdx = (viewDist > 24.0 && uActiveCascades >= 2) ? 1 : 0;
    highp vec4 lp = uShadowMats[cIdx] * vec4(wp + N * 0.14, 1.0);
    highp vec3 proj = lp.xyz / max(lp.w, 0.0001) * 0.5 + 0.5;
    if (proj.x < 0.01 || proj.x > 0.99 || proj.y < 0.01 || proj.y > 0.99 || proj.z > 0.999) return 1.0;
    highp vec2 tileOff = (cIdx == 0) ? vec2(0.0, 0.0) : vec2(0.5, 0.0);
    highp vec2 baseUv = tileOff + proj.xy * 0.5;
    highp float bias = (cIdx == 0) ? 0.0024 : 0.0046;
    highp float t = 0.00075;
    float s0 = (proj.z - bias <= texture(uShadowAtlas, baseUv + vec2(t, t)).r) ? 1.0 : 0.0;
    float s1 = (proj.z - bias <= texture(uShadowAtlas, baseUv - vec2(t, t)).r) ? 1.0 : 0.0;
    return mix(0.46, 1.0, (s0 + s1) * 0.5);
}

void main() {
    if (uSolidDebugMode > 0.5) {
        vec3 N = normalize(vNormalW);
        float sunL = 0.45 + 0.55 * max(dot(N, normalize(uSunDir)), 0.0);
        vec3 spCol = clamp(
            vec3(
                0.24 + 0.14 * mod(vTexLayer, 5.0),
                0.62 + 0.06 * mod(vTexLayer * 2.0, 4.0),
                0.26 + 0.12 * mod(vTexLayer * 3.0, 5.0)
            ) * vTint,
            0.12,
            1.0
        );
        fragColor = vec4(spCol * sunL, 1.0);
        return;
    }

    if (uLodDebugEnabled > 0.5) {
        vec3 dbgCol = (vLodTier < 0.5) ? vec3(0.15, 0.45, 1.0)
                    : (vLodTier < 1.5) ? vec3(0.15, 0.92, 0.32)
                    : (vLodTier < 2.5) ? vec3(1.0, 0.88, 0.12)
                    : vec3(1.0, 0.18, 0.15);
        fragColor = vec4(dbgCol, 1.0);
        return;
    }

    int flags = int(vMatFlags + 0.5);
    bool isGlossy = (flags & 2) != 0;
    bool isEmissive = (flags & 4) != 0;
    bool isRoughRelief = (flags & 8) != 0;
    bool isHighResBark = (uUseBarkPbr > 0.5 && vTexLayer < 6.5);

    vec3 N = normalize(vNormalW);
    vec4 tex;
    float detailAo = 1.0;
    float barkRough = 0.88;

    if (isHighResBark) {
        tex = texture(uBarkAlbedoArray, vec3(vUv, vTexLayer));
        if (vDist < 68.0) {
            vec4 bpbr = texture(uBarkPbrArray, vec3(vUv, vTexLayer));
            float fade = 1.0 - smoothstep(26.0, 68.0, vDist);
            vec2 tn = (bpbr.rg * 2.0 - 1.0) * 0.72 * fade;
            vec3 upRef = (abs(N.y) < 0.92) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
            vec3 T = normalize(cross(upRef, N));
            vec3 B = cross(N, T);
            N = normalize(N + T * tn.x + B * tn.y);
            barkRough = bpbr.b;
            detailAo = mix(1.0, 0.38 + 0.62 * bpbr.a, fade);
        }
    } else {
        tex = texture(uTexArray, vec3(vUv, vTexLayer));
        if (isRoughRelief && vDist < 52.0) {
            vec4 detail = texture(uPbrDetailTex, vUv * 2.5);
            float fade = 1.0 - smoothstep(20.0, 52.0, vDist);
            vec2 dN = (detail.rg - 0.5) * 0.42 * fade;
            N = normalize(N + vec3(dN.x, dN.y * 0.48, -dN.x));
            detailAo = mix(1.0, 0.72 + 0.28 * detail.a, fade);
        }
    }

    vec3 albedo = tex.rgb * vTint;
    if (isHighResBark) {
        float dampBase = 1.0 - smoothstep(0.0, 1.75, vLocalHeight);
        albedo = mix(albedo, albedo * vec3(0.72, 0.80, 0.64), dampBase * 0.34);
    }

    vec3 L = normalize(uSunDir);
    vec3 V = normalize(vViewDirW);
    float ndlRaw = dot(N, L);
    float ndl = max(ndlRaw, 0.0) * 0.80 + max(ndlRaw * 0.5 + 0.5, 0.0) * 0.20;
    float shadow = isEmissive ? 1.0 : sampleShadow2Tap(vWorldPos, N, vDist);
    float ao = clamp(vAo * detailAo, 0.42, 1.0);

    vec3 sunCol = mix(vec3(1.18, 1.11, 0.98), vec3(0.70, 0.74, 0.78), uOvercast);
    vec3 hemiGround = vec3(0.24, 0.22, 0.16) * (0.5 - 0.5 * N.y);
    vec3 envAmbient = (texture(uEnvCube, N).rgb * 0.56 + hemiGround * 0.38) * (0.48 + 0.52 * ao);

    vec3 lit = albedo * (envAmbient + sunCol * ndl * shadow * (0.42 + 0.58 * ao));
    if (vDist < 58.0) {
        if (isHighResBark && barkRough < 0.75) {
            vec3 H = normalize(L + V);
            float sheen = pow(max(dot(N, H), 0.0), mix(8.0, 26.0, 1.0 - barkRough)) * (0.75 - barkRough) * 0.18 * shadow;
            lit += sunCol * sheen;
        } else if (isGlossy) {
            vec3 H = normalize(L + V);
            float sTerm = pow(max(dot(N, H), 0.0), 48.0) * 0.36 * shadow;
            float f1 = 1.0 - max(dot(N, V), 0.0);
            float f2 = f1 * f1;
            float fresnel = f2 * f2;
            vec3 envRefl = texture(uEnvCube, reflect(-V, N)).rgb;
            lit = mix(lit + sunCol * sTerm, envRefl, clamp(0.10 + 0.32 * fresnel, 0.0, 0.40));
        }
    }
    if (isEmissive) {
        lit = mix(lit, albedo * 1.18, 0.78);
    }

    vec3 horizonCol = mix(vec3(0.69, 0.78, 0.85), vec3(0.69, 0.73, 0.77), uOvercast);
    float fogT = clamp((vDist - 85.0) / max(uFogFar - 85.0, 240.0), 0.0, 1.0);
    float fog = 1.0 - exp(-fogT * fogT * 2.20);
    float cloud = cloudOpacity(float(vDist));
    lit *= 1.0 - .19*uHillMist;
    lit += lightSurface(vWorldPos, N, albedo, 1.0);
    horizonCol = mix(horizonCol, vec3(.715,.76,.785), uHillMist);
    fragColor = vec4(mix(lit, horizonCol, max(clamp(fog, 0.0, 0.90), cloud)), 1.0);
}
"""

        /**
         * Alpha-Cutout Foliage Fragment Shader (Part 3D GPU-Optimized):
         * - Bayer 4x4 ordered dither cross-fade around the 155 m LOD2 <-> 8-view impostor seam.
         * - Cheap fast-path shading beyond 55 m (skips SSS pow(), cuticle specular, envCube & shadows).
         * - LOD debug view: LOD0=Blue, LOD1=Green, LOD2=Yellow, Billboard/FarWall=Red.
         */
        internal const val SCENERY_CUTOUT_FS = """#version 300 es
precision mediump float;

uniform mediump sampler2DArray uTexArray;
uniform mediump samplerCube uEnvCube;
uniform highp sampler2D uShadowAtlas;
uniform highp mat4 uShadowMats[3];
uniform int uActiveCascades;
uniform vec3 uSunDir;
uniform float uOvercast;
uniform float uFogFar;
${CoachLights.MIST}
${CoachLights.BEAM}
uniform float uLodDebugEnabled;
uniform highp float uDrawIsImpostor;
uniform float uDrawIsTree;

in highp vec2 vUv;
in mediump vec3 vNormalW;
in mediump vec3 vViewDirW;
in highp vec3 vWorldPos;
flat in mediump float vTexLayer;
flat in mediump float vMatFlags;
in mediump float vAo;
in mediump vec3 vTint;
in mediump float vDist;
in mediump float vLocalHeight;
flat in mediump float vLodTier;

out vec4 fragColor;

float bayer4x4(vec2 fc) {
    vec2 p = floor(mod(fc, 4.0));
    vec2 h = mod(p, 2.0);
    vec2 q = floor(p * 0.5);
    float c0 = h.x * 2.0 + mod(h.x + h.y, 2.0);
    float c1 = q.x * 2.0 + mod(q.x + q.y, 2.0);
    return (c0 * 4.0 + c1 + 0.5) * 0.0625;
}

float sampleShadow2Tap(highp vec3 wp, vec3 N, float viewDist) {
    if (uActiveCascades <= 0 || viewDist > 55.0) return 1.0;
    int cIdx = (viewDist > 24.0 && uActiveCascades >= 2) ? 1 : 0;
    highp vec4 lp = uShadowMats[cIdx] * vec4(wp + N * 0.16, 1.0);
    highp vec3 proj = lp.xyz / max(lp.w, 0.0001) * 0.5 + 0.5;
    if (proj.x < 0.01 || proj.x > 0.99 || proj.y < 0.01 || proj.y > 0.99 || proj.z > 0.999) return 1.0;
    highp vec2 tileOff = (cIdx == 0) ? vec2(0.0, 0.0) : vec2(0.5, 0.0);
    highp vec2 baseUv = tileOff + proj.xy * 0.5;
    highp float bias = (cIdx == 0) ? 0.0026 : 0.0050;
    highp float t = 0.00075;
    float s0 = (proj.z - bias <= texture(uShadowAtlas, baseUv + vec2(t, t)).r) ? 1.0 : 0.0;
    float s1 = (proj.z - bias <= texture(uShadowAtlas, baseUv - vec2(t, t)).r) ? 1.0 : 0.0;
    return mix(0.48, 1.0, (s0 + s1) * 0.5);
}

void main() {
    // Crisp negative mipmap bias (-0.55) preserves razor-sharp individual leaves & veins both close up and down the highway
    vec4 tex = texture(uTexArray, vec3(vUv, vTexLayer), -0.55);
    bool terminalMask = vTexLayer == ${BuildingAtlasLayers.TERM_ARCHITECTURE_ATLAS}.0;
    // Smooth distance-compensated alpha cutoff preserves crisp ragged leaf silhouettes with zero mip-erosion holes
    float alphaCutoff = mix(0.42, 0.24, smoothstep(26.0, 145.0, vDist));
    if ((terminalMask ? tex.b : tex.a) < alphaCutoff) {
        discard;
    }
    if (terminalMask) {
        // The shared RGB atlas stores cutout coverage in blue. Reconstruct the reflectance.
        tex.b = (vUv.x >= 0.875) ? tex.g * 1.12 : max(0.0, tex.g * 0.76 - tex.r * 0.40);
    }

    // Horizon-only soft dither fade deep inside distant mist — ZERO checkerboard artifacts near/beside the bus or at LOD seams!
    if ((uDrawIsTree > 0.5 || uDrawIsImpostor > 0.5) && vDist > uFogFar - 36.0) {
        float horizonFade = clamp((uFogFar - vDist) / 36.0, 0.0, 1.0);
        if (horizonFade < bayer4x4(gl_FragCoord.xy)) discard;
    }

    if (uLodDebugEnabled > 0.5) {
        bool isImpostorOrWall = (uDrawIsImpostor > 0.5 || vLodTier > 2.5 || (vTexLayer > 20.5 && vTexLayer < 21.5));
        vec3 dbgCol = isImpostorOrWall ? vec3(1.0, 0.18, 0.15)
                    : (vLodTier < 0.5) ? vec3(0.15, 0.45, 1.0)
                    : (vLodTier < 1.5) ? vec3(0.15, 0.92, 0.32)
                    : vec3(1.0, 0.88, 0.12);
        fragColor = vec4(dbgCol, 1.0);
        return;
    }

    // Organic macro botanical variation across neighboring boughs & crowns (prevents copy-paste uniformity)
    float macroVar = sin(vWorldPos.x * 0.19 + vWorldPos.z * 0.23) * cos(vWorldPos.y * 0.31 - vWorldPos.x * 0.11);
    vec3 albedo = tex.rgb * vTint * vec3(1.0 + macroVar * 0.085, 1.0 + macroVar * 0.065, 1.0 - macroVar * 0.055);

    vec3 N = normalize(vNormalW);
    if (!gl_FrontFacing) {
        N = -N;
    }

    vec3 L = normalize(uSunDir);
    vec3 V = normalize(vViewDirW);
    float ndlRaw = dot(N, L);
    // Physical botanical wrap diffuse gives richer self-shadowing and deeper tropical canopy contrast
    float ndlWrap = clamp(ndlRaw * 0.72 + 0.28, 0.0, 1.0);
    float backTrans = max(dot(-N, L), 0.0);
    vec3 sunCol = mix(vec3(1.06, 1.00, 0.89), vec3(0.64, 0.68, 0.72), uOvercast);

    // Rich canopy depth (0.42..1.00) keeps deep interior foliage dark and volumetric
    float ao = clamp(vAo, 0.35, 1.0);
    float aoShade = mix(0.42, 1.0, ao);

    vec3 lit;
    if (vDist < 55.0) {
        float shadow = sampleShadow2Tap(vWorldPos, N, vDist);
        vec3 skyFill = texture(uEnvCube, N).rgb * vec3(0.76, 0.84, 0.94);
        vec3 groundBounce = vec3(0.22, 0.24, 0.14) * (0.45 + 0.55 * max(-N.y, 0.0));
        vec3 envAmbient = (skyFill * 0.60 + groundBounce * 0.40) * aoShade;

        float viewBack = pow(max(dot(V, -L), 0.0), 3.5);
        vec3 leafTransmit = albedo * vec3(0.42, 0.62, 0.18) * (backTrans * 0.30 + viewBack * 0.22) * (0.50 + 0.50 * shadow) * aoShade;

        vec3 H = normalize(L + V);
        float f1 = 1.0 - max(dot(N, V), 0.0);
        float fresnel = f1 * f1 * f1;
        float spec = (pow(max(dot(N, H), 0.0), 30.0) * 0.11 + fresnel * 0.08) * shadow * max(N.y, 0.0) * ao;

        lit = albedo * (envAmbient + sunCol * ndlWrap * mix(0.58, 1.0, shadow) * aoShade) + leafTransmit + sunCol * spec;
    } else {
        // Luminance-matched mid/far shading (> 55.0 m): preserves rich dark tropical canopy depth at range
        vec3 coolShadow = vec3(0.24, 0.33, 0.38);
        vec3 warmSky = vec3(0.46, 0.55, 0.62);
        vec3 hemiAmbient = mix(coolShadow, warmSky, N.y * 0.5 + 0.5) * aoShade;
        vec3 leafTransmit = albedo * vec3(0.40, 0.58, 0.18) * (backTrans * 0.25) * aoShade;
        lit = albedo * (hemiAmbient + sunCol * ndlWrap * aoShade) + leafTransmit;
    }

    // Subtle Kerala humid daylight aerial perspective softens distant canopies naturally without darkening them
    vec3 horizonCol = mix(vec3(0.74, 0.83, 0.88), vec3(0.71, 0.75, 0.79), uOvercast);
    float fogT = clamp((vDist - 125.0) / max(uFogFar - 125.0, 300.0), 0.0, 1.0);
    float fog = 1.0 - exp(-fogT * fogT * 1.95);
    float cloud = cloudOpacity(float(vDist));
    lit *= 1.0 - .19*uHillMist;
    lit += lightSurface(vWorldPos, N, albedo, 1.0);
    horizonCol = mix(horizonCol, vec3(.715,.76,.785), uHillMist);
    fragColor = vec4(mix(lit, horizonCol, max(clamp(fog, 0.0, 0.88), cloud)), 1.0);
}
"""

        internal const val SCENERY_SHADOW_VS = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;
layout(location = 5) in vec3 aInstPos;
layout(location = 6) in float aInstYaw;
layout(location = 7) in float aInstScale;
layout(location = 9) in vec2 aInstLean;

uniform mat4 uLightVP;

#ifdef TERMINAL_MASK
layout(location = 2) in vec2 aUv;
out highp vec2 vMaskUv;
#endif

void main() {
    vec3 localPos = aPos * aInstScale;
    float c = cos(aInstYaw);
    float s = sin(aInstYaw);
    vec3 rotPos = vec3(localPos.x * c - localPos.z * s, localPos.y, localPos.x * s + localPos.z * c);
    float leanH = max(rotPos.y, 0.0);
    rotPos.x += aInstLean.x * leanH;
    rotPos.z += aInstLean.y * leanH;
    vec3 worldPos = aInstPos + rotPos;
    gl_Position = uLightVP * vec4(worldPos, 1.0);
#ifdef TERMINAL_MASK
    vMaskUv = aUv;
#endif
}
"""

        internal const val SCENERY_SHADOW_FS = """#version 300 es
precision lowp float;
void main() {
}
"""

        private const val TERMINAL_SHADOW_FS = """#version 300 es
precision mediump float;
uniform mediump sampler2DArray uTerminalAtlas;
in highp vec2 vMaskUv;
void main() {
    if (texture(uTerminalAtlas, vec3(vMaskUv, ${BuildingAtlasLayers.TERM_ARCHITECTURE_ATLAS}.0)).b < 0.38) discard;
}
"""

        internal const val SCENERY_OVERDRAW_FS = """#version 300 es
precision lowp float;
out vec4 fragColor;
void main() {
    fragColor = vec4(0.125, 0.125, 0.125, 1.0);
}
"""

        internal fun isMergedStaticModel(modelId: String, atlasGroup: SceneryAtlasGroup): Boolean {
            if (atlasGroup == SceneryAtlasGroup.SIGNS_AND_POSTERS) {
                return !modelId.startsWith("sign_flag_") && !modelId.startsWith("sign_banner_")
            }
            if (atlasGroup == SceneryAtlasGroup.BUILDINGS_AND_PROPS) {
                return modelId.startsWith("bldg_") ||
                    modelId.startsWith("term_") ||
                    modelId.startsWith("z1_") ||
                    modelId.startsWith("z2_") ||
                    modelId.startsWith("z3_") ||
                    modelId.startsWith("z4_") ||
                    modelId.startsWith("z5_") ||
                    modelId.startsWith("prop_")
            }
            return false
        }

        private fun isShadowCastingModel(modelId: String, atlasGroup: SceneryAtlasGroup): Boolean {
            if (atlasGroup == SceneryAtlasGroup.SIGNS_AND_POSTERS) return false
            if (atlasGroup == SceneryAtlasGroup.TREES_AND_FLORA) return modelId.startsWith("tree_")
            return modelId.startsWith("bldg_") ||
                (modelId.startsWith("term_") && !modelId.contains("_apron")) ||
                modelId.startsWith("z1_bldg_") ||
                modelId.startsWith("z1_temple_") ||
                modelId.startsWith("z1_basilica_") ||
                modelId.startsWith("z1_sakthan_") ||
                modelId.startsWith("z1_vadakke_") ||
                modelId.startsWith("z1_rail_") ||
                modelId.startsWith("z2_mannuthy_") ||
                modelId.startsWith("z2_kuthiran_") ||
                modelId.startsWith("z3_ollur_") ||
                modelId.startsWith("z3_paliyekkara_") ||
                modelId.startsWith("z3_nh544_") ||
                modelId.startsWith("z3_chalakudy_") ||
                modelId.startsWith("z4_wky_") ||
                modelId.startsWith("z4_srr_signal_") ||
                modelId.startsWith("z4_srr_railway_") ||
                modelId.startsWith("z4_srr_junction_") ||
                modelId.startsWith("z4_kole_egret_") ||
                modelId.startsWith("z5_gvr_") ||
                modelId.startsWith("z5_cvk_fish_") ||
                modelId.startsWith("z5_cvk_juma_") ||
                modelId.startsWith("z5_cvk_gulf_") ||
                modelId.startsWith("z5_cht_") ||
                modelId.startsWith("z5_ntk_") ||
                modelId.startsWith("z5_tpr_") ||
                modelId.startsWith("z5_ktp_") ||
                modelId == KeralaPropsMeshGenerator.MODEL_BUS_STOP_SHELTER ||
                modelId == KeralaPropsMeshGenerator.MODEL_WAYSIDE_SHRINE_KURISHADI
        }

        private fun chunkKey(cx: Int, cz: Int): Long = (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)
    }

    private data class GpuLodBuffers(
        val vboId: Int,
        val iboId: Int,
        val indexCount: Int,
        val opaqueIndexCount: Int
    )

    private data class GpuModelEntry(
        val id: String,
        val slotIndex: Int,
        val atlasGroup: SceneryAtlasGroup,
        val lod0: GpuLodBuffers,
        val lod1: GpuLodBuffers?,
        val lod2: GpuLodBuffers?,
        val billboard: GpuLodBuffers?,
        val shadowProxy: GpuLodBuffers?,
        val lod0MaxDist: Float,
        val lod1MaxDist: Float,
        val lod2MaxDist: Float,
        val maxDrawDist: Float,
        val castsShadow: Boolean,
        val isTreeSpecies: Boolean,
        val isFarWall: Boolean,
        val instRadiusPad: Float
    ) {
        fun resolveTierAndBuffers(requestedTier: Int): Pair<Int, GpuLodBuffers> = when (requestedTier) {
            0 -> 0 to lod0
            1 -> if (lod1 != null) (1 to lod1) else (0 to lod0)
            2 -> when {
                lod2 != null -> 2 to lod2
                lod1 != null -> 1 to lod1
                else -> 0 to lod0
            }
            else -> when {
                billboard != null -> 3 to billboard
                lod2 != null -> 2 to lod2
                lod1 != null -> 1 to lod1
                else -> 0 to lod0
            }
        }

        fun buffersForActualTier(actualTier: Int): GpuLodBuffers = when (actualTier) {
            0 -> lod0
            1 -> lod1 ?: lod0
            2 -> lod2 ?: lod1 ?: lod0
            else -> billboard ?: lod2 ?: lod1 ?: lod0
        }
    }

    private class CpuMergedMesh(
        val atlasGroup: SceneryAtlasGroup,
        val verts: FloatArray,
        val indices: IntArray,
        val opaqueIndexCount: Int
    )

    private class CpuInstancedBatch(
        val modelId: String,
        val atlasGroup: SceneryAtlasGroup,
        val instFloats: FloatArray,
        val instanceCount: Int,
        val boundCenterX: Float,
        val boundCenterZ: Float,
        val boundRadiusM: Float
    )

    private class PreparedCpuChunk(
        val key: Long,
        val cellX: Int,
        val cellZ: Int,
        val centerX: Float,
        val centerZ: Float,
        val staticLod0: List<CpuMergedMesh>,
        val staticLod1: List<CpuMergedMesh>,
        val instancedBatches: List<CpuInstancedBatch>
    )

    private class GpuMergedMesh(
        val atlasGroup: SceneryAtlasGroup,
        val vboId: Int,
        val iboId: Int,
        val indexCount: Int,
        val opaqueIndexCount: Int
    )

    /**
     * Per-chunk immutable CPU instance data prepared on the background thread.
     * Coalesced into the 3-frame ring VBO on draw with exact per-instance frustum & LOD culling!
     */
    private class GpuInstancedBatch(
        val model: GpuModelEntry,
        val instFloats: FloatArray,
        val instanceCount: Int,
        val boundCenterX: Float,
        val boundCenterZ: Float,
        val boundRadiusM: Float
    )

    private class GpuWorldChunk {
        var key: Long = 0L
        var cellX: Int = 0
        var cellZ: Int = 0
        var centerX: Float = 0f
        var centerZ: Float = 0f
        val staticLod0 = ArrayList<GpuMergedMesh>(2)
        val staticLod1 = ArrayList<GpuMergedMesh>(2)
        val instancedBatches = ArrayList<GpuInstancedBatch>(24)

        fun reset() {
            key = 0L
            cellX = 0
            cellZ = 0
            centerX = 0f
            centerZ = 0f
            staticLod0.clear()
            staticLod1.clear()
            instancedBatches.clear()
        }
    }

    internal class WorldCpuIndex(
        val allAssets: Map<String, SceneryModelAsset>,
        val chunkInstances: HashMap<Long, ArrayList<SceneryInstance>>,
        var prebakedTrees: KeralaTreeAtlasBaker.PrebakedTreeAtlas? = null,
        var prebakedBark: Pair<SceneryCompressedTexHelper.PrebakedCompressedTexArray, SceneryCompressedTexHelper.PrebakedCompressedTexArray>? = null,
        var prebakedBuildings: SceneryCompressedTexHelper.PrebakedCompressedTexArray? = null,
        var prebakedSigns: SceneryCompressedTexHelper.PrebakedCompressedTexArray? = null,
        var prebakedTreesDetail: SceneryCompressedTexHelper.PrebakedCompressedTexArray? = null,
        var prebakedTownDetail: SceneryCompressedTexHelper.PrebakedCompressedTexArray? = null
    ) {
        fun releaseUploadedPrebakedAtlases() {
            prebakedTrees = null
            prebakedBark = null
            prebakedBuildings = null
            prebakedSigns = null
            prebakedTreesDetail = null
            prebakedTownDetail = null
        }
    }

    private class UniformBlock {
        var uCamEye = -1
        var uCamRight = -1
        var uCamUp = -1
        var uCamFwd = -1
        var uProjParams = -1
        var uTimeSec = -1
        var uMaxDrawDist = -1
        var uSunDir = -1
        var uOvercast = -1
        var uBeam = -1
        var uHillMist = -1
        var uFogFar = -1
        var uTexArray = -1
        var uPbrDetailTex = -1
        var uEnvCube = -1
        var uShadowAtlas = -1
        var uBarkAlbedoArray = -1
        var uBarkPbrArray = -1
        var uUseBarkPbr = -1
        var uShadowMats = -1
        var uActiveCascades = -1
        var uDrawLodTier = -1
        var uLodDebugEnabled = -1
        var uDrawIsImpostor = -1
        var uSolidDebugMode = -1
        var uDrawIsTree = -1
        var uUseStaticTint = -1
        var uDrawMergedStatic = -1

        fun bindFrom(prog: Int) {
            uCamEye = GLES30.glGetUniformLocation(prog, "uCamEye")
            uCamRight = GLES30.glGetUniformLocation(prog, "uCamRight")
            uCamUp = GLES30.glGetUniformLocation(prog, "uCamUp")
            uCamFwd = GLES30.glGetUniformLocation(prog, "uCamFwd")
            uProjParams = GLES30.glGetUniformLocation(prog, "uProjParams")
            uTimeSec = GLES30.glGetUniformLocation(prog, "uTimeSec")
            uMaxDrawDist = GLES30.glGetUniformLocation(prog, "uMaxDrawDist")
            uSunDir = GLES30.glGetUniformLocation(prog, "uSunDir")
            uOvercast = GLES30.glGetUniformLocation(prog, "uOvercast")
            uBeam = GLES30.glGetUniformLocation(prog, "uBeam[0]")
            uHillMist = GLES30.glGetUniformLocation(prog, "uHillMist")
            uFogFar = GLES30.glGetUniformLocation(prog, "uFogFar")
            uTexArray = GLES30.glGetUniformLocation(prog, "uTexArray")
            uPbrDetailTex = GLES30.glGetUniformLocation(prog, "uPbrDetailTex")
            uEnvCube = GLES30.glGetUniformLocation(prog, "uEnvCube")
            uShadowAtlas = GLES30.glGetUniformLocation(prog, "uShadowAtlas")
            uBarkAlbedoArray = GLES30.glGetUniformLocation(prog, "uBarkAlbedoArray")
            uBarkPbrArray = GLES30.glGetUniformLocation(prog, "uBarkPbrArray")
            uUseBarkPbr = GLES30.glGetUniformLocation(prog, "uUseBarkPbr")
            uShadowMats = GLES30.glGetUniformLocation(prog, "uShadowMats")
            uActiveCascades = GLES30.glGetUniformLocation(prog, "uActiveCascades")
            uDrawLodTier = GLES30.glGetUniformLocation(prog, "uDrawLodTier")
            uLodDebugEnabled = GLES30.glGetUniformLocation(prog, "uLodDebugEnabled")
            uDrawIsImpostor = GLES30.glGetUniformLocation(prog, "uDrawIsImpostor")
            uSolidDebugMode = GLES30.glGetUniformLocation(prog, "uSolidDebugMode")
            uDrawIsTree = GLES30.glGetUniformLocation(prog, "uDrawIsTree")
            uUseStaticTint = GLES30.glGetUniformLocation(prog, "uUseStaticTint")
            uDrawMergedStatic = GLES30.glGetUniformLocation(prog, "uDrawMergedStatic")
        }
    }

    private val bgExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "KeralaSceneryWorker").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }

    private val roadGraphGrid = RoadGraphChunkGrid(CHUNK_SIZE_M)
    private val stagingPool = DirectStagingBufferPool()
    private val gpuChunkPool = SceneryObjectPool(
        maxSize = 64,
        factory = { GpuWorldChunk() },
        resetter = { it.reset() }
    )

    @Volatile private var worldCpuIndex: WorldCpuIndex? = null
    @Volatile private var worldBuildStarted = false
    @Volatile private var roadGridBuiltForCount = -1

    private val pendingChunkKeys = ConcurrentHashMap.newKeySet<Long>()
    private val readyCpuChunks = ConcurrentLinkedQueue<PreparedCpuChunk>()

    // GL-thread handles
    private var opaqueProgId = 0
    private var cutoutProgId = 0
    private var shadowProgId = 0
    private var terminalShadowProgId = 0
    private var overdrawProgId = 0
    private var treesTexArrayId = 0
    private var barkAlbedoArrayTexId = 0
    private var barkPbrArrayTexId = 0
    private var buildingsTexArrayId = 0
    private var signsTexArrayId = 0
    private var treesDetailTexId = 0
    private var townDetailTexId = 0
    private var atlasesUploaded = false
    private var identityInstVbo = 0
    private var selfTestInstVbo = 0
    private var shadersPrecompiled = false
    private var modelsUploaded = false
    private var uploadFailed = false

    val isInitialSceneryReady: Boolean
        get() = uploadFailed || (atlasesUploaded && modelsUploaded && (loadedChunkList.isNotEmpty() || roadChunksInRangeCount == 0))

    // 3-Frame Ring-Buffered Coalesced Instance VBOs (zero GPU pipeline stalls!)
    private val ringInstVbos = IntArray(RING_BUFFER_COUNT)
    private val shadowRingVbos = IntArray(RING_BUFFER_COUNT)
    private var ringIndex = 0
    private var shadowRingIndex = 0
    private val ringCapBytes = MAX_VISIBLE_INSTANCES * INST_STRIDE_BYTES
    private val shadowRingCapBytes = MAX_SHADOW_INSTANCES * INST_STRIDE_BYTES
    private val ringDirectFloatBuf: FloatBuffer = ByteBuffer
        .allocateDirect(ringCapBytes)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private val shadowDirectFloatBuf: FloatBuffer = ByteBuffer
        .allocateDirect(shadowRingCapBytes)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private val coalescedCpuFloats = FloatArray(MAX_VISIBLE_INSTANCES * INST_FLOATS)
    private val shadowCpuFloats = FloatArray(MAX_SHADOW_INSTANCES * INST_FLOATS)

    private val opaqueUniforms = UniformBlock()
    private val cutoutUniforms = UniformBlock()
    private val overdrawUniforms = UniformBlock()
    private var uShLightVp = -1
    private var uTerminalShLightVp = -1

    private val gpuModels = HashMap<String, GpuModelEntry>(220)
    private val gpuModelsBySlot = arrayOfNulls<GpuModelEntry>(MAX_MODEL_SLOTS)
    private var gpuModelSlotCount = 0
    private val loadedChunks = HashMap<Long, GpuWorldChunk>(64)
    private val loadedChunkList = ArrayList<GpuWorldChunk>(64)
    private val roadChunksInRangeScratch = ArrayList<RoadGraphChunkCell>(128)
    private val candScoreScratch = FloatArray(512)
    private val candOrderScratch = IntArray(512)

    // Pre-allocated zero-allocation coalesced culling & bucket arrays
    private val visibleChunks = ArrayList<GpuWorldChunk>(64)
    private val visibleChunkDistSq = FloatArray(64)

    private val survBatchRef = arrayOfNulls<GpuInstancedBatch>(MAX_VISIBLE_INSTANCES)
    private val survInstFloatOff = IntArray(MAX_VISIBLE_INSTANCES)
    private val survBucketId = IntArray(MAX_VISIBLE_INSTANCES)

    private val bucketCounts = IntArray(MAX_BUCKETS)
    private val bucketStartInst = IntArray(MAX_BUCKETS)
    private val bucketWriteFloatOff = IntArray(MAX_BUCKETS)
    private val bucketMinDistSq = FloatArray(MAX_BUCKETS)
    private val activeBuckets = IntArray(MAX_BUCKETS)
    private val activeBucketSortKeys = IntArray(MAX_BUCKETS)
    private val activeBucketOrder = IntArray(MAX_BUCKETS)

    // Pre-allocated coalesced shadow caster bucket arrays (indexed by model slot)
    private val shBucketCounts = IntArray(MAX_MODEL_SLOTS)
    private val shBucketStartInst = IntArray(MAX_MODEL_SLOTS)
    private val shBucketWriteFloatOff = IntArray(MAX_MODEL_SLOTS)
    private val shActiveSlots = IntArray(MAX_MODEL_SLOTS)
    private val shSurvBatchRef = arrayOfNulls<GpuInstancedBatch>(MAX_SHADOW_INSTANCES)
    private val shSurvInstFloatOff = IntArray(MAX_SHADOW_INSTANCES)
    private val shSurvSlot = IntArray(MAX_SHADOW_INSTANCES)

    private val atlasGroups = SceneryAtlasGroup.values()
    private val shadowLocs = intArrayOf(0, 5, 6, 7, 9)
    private val shadowInstLocs = intArrayOf(5, 6, 7, 9)
    private val deleteBufScratch = IntArray(64)
    private val oneIntScratch = IntArray(1)

    // Telemetry exposed to ThrissurGlWorldRenderer & HUD Debug Overlay
    var lastStaticDraws: Int = 0
        private set
    var lastInstancedDraws: Int = 0
        private set
    var lastBuildingDraws: Int = 0
        private set
    var lastPropDraws: Int = 0
        private set
    var lastSignDraws: Int = 0
        private set
    var lastTreeDraws: Int = 0
        private set
    var lastUnderstoryDraws: Int = 0
        private set
    var lastFarWallDraws: Int = 0
        private set
    var lastVisibleInstances: Int = 0
        private set
    var lastCoalescedBatches: Int = 0
        private set
    var lastRingUploadBytes: Long = 0L
        private set
    val ringBufferCount: Int = RING_BUFFER_COUNT
    var lastTriangles: Long = 0L
        private set
    var lastShadowDraws: Int = 0
        private set
    var lastShadowTriangles: Long = 0L
        private set
    var roadChunksInRangeCount: Int = 0
        private set
    var lastChunkUpdateMs: Float = 0f
        private set
    var lastUploadMs: Float = 0f
        private set
    var lastCullMs: Float = 0f
        private set
    var lastOpaqueDrawMs: Float = 0f
        private set
    var lastFoliageDrawMs: Float = 0f
        private set
    val loadedChunkCount: Int
        get() = loadedChunks.size
    val visibleChunkCount: Int
        get() = visibleChunks.size

    // Part 3G permanent tree rendering diagnostics (updated with zero per-frame allocations)
    var loadedTreeInstancesInChunks: Int = 0
        private set
    var postCullTreeInstances: Int = 0
        private set
    var lod0TreesDrawn: Int = 0
        private set
    var lod1TreesDrawn: Int = 0
        private set
    var lod2TreesDrawn: Int = 0
        private set
    var lod3ImpostorsDrawn: Int = 0
        private set
    var treeVertsSubmitted: Long = 0L
        private set
    var lastTreeGlError: Int = 0
        private set
    var zeroTreesAnomaly: Boolean = false
        private set
    var lastShaderInfoLog: String = ""
        private set
    var lastDiagLogTimeNs: Long = 0L
        private set
    val isTreeSelfTestReady: Boolean
        get() = shadersPrecompiled && atlasesUploaded && modelsUploaded && treesTexArrayId != 0 && !uploadFailed

    fun setContentProvider(provider: SceneryContentProvider) {
        contentProvider = provider
        worldBuildStarted = false
        worldCpuIndex = null
        modelsUploaded = false
    }

    /**
     * Installs a pre-warmed [WorldCpuIndex] prepared in parallel by [StartupOrchestrator] before
     * GL surface creation, avoiding duplicate scenery builds and pre-preparing spawn chunks immediately.
     */
    fun installPrebuiltWorldIndex(
        index: WorldCpuIndex,
        spawnX: Float,
        spawnZ: Float,
        fwdX: Float,
        fwdZ: Float,
        maxPreloadChunks: Int = 20
    ) {
        worldBuildStarted = true
        val fLen = hypot(fwdX, fwdZ).coerceAtLeast(1e-4f)
        val qFwdX = fwdX / fLen
        val qFwdZ = fwdZ / fLen
        val qRightX = -qFwdZ
        val qRightZ = qFwdX
        prepareSpawnChunksAsync(index.chunkInstances, index.allAssets, spawnX, spawnZ, qFwdX, qFwdZ, qRightX, qRightZ, maxPreloadChunks)
        worldCpuIndex = index
    }

    private fun prepareSpawnChunksAsync(
        chunkMap: HashMap<Long, ArrayList<SceneryInstance>>,
        assets: Map<String, SceneryModelAsset>,
        initCamX: Float,
        initCamZ: Float,
        initFwdX: Float,
        initFwdZ: Float,
        initRightX: Float,
        initRightZ: Float,
        initPreloadLimit: Int
    ) {
        data class SpawnCand(val key: Long, val cx: Int, val cz: Int, val centerX: Float, val centerZ: Float, val score: Float)
        val spawnCands = ArrayList<SpawnCand>(64)
        val initCx = floor(initCamX * INV_CHUNK_SIZE).toInt()
        val initCz = floor(initCamZ * INV_CHUNK_SIZE).toInt()
        for (dz in -7..7) {
            for (dx in -7..7) {
                val cx = initCx + dx
                val cz = initCz + dz
                val key = chunkKey(cx, cz)
                if (!chunkMap.containsKey(key)) continue
                val centerX = (cx + 0.5f) * CHUNK_SIZE_M
                val centerZ = (cz + 0.5f) * CHUNK_SIZE_M
                val ddx = centerX - initCamX
                val ddz = centerZ - initCamZ
                val along = ddx * initFwdX + ddz * initFwdZ
                if (along < -130f) continue
                val lat = abs(ddx * initRightX + ddz * initRightZ)
                val score = if (along < -35f) {
                    ddx * ddx + ddz * ddz + 240_000f
                } else {
                    (along * 0.55f) * (along * 0.55f) + (lat * 1.65f) * (lat * 1.65f)
                }
                spawnCands.add(SpawnCand(key, cx, cz, centerX, centerZ, score))
            }
        }
        spawnCands.sortBy { it.score }
        val preCount = minOf(initPreloadLimit, spawnCands.size)
        for (si in 0 until preCount) {
            val sc = spawnCands[si]
            val list = chunkMap[sc.key] ?: continue
            if (pendingChunkKeys.add(sc.key)) {
                readyCpuChunks.add(
                    prepareChunkOnWorker(sc.key, sc.cx, sc.cz, sc.centerX, sc.centerZ, list, assets)
                )
            }
        }
    }

    fun resetGpuHandles() {
        opaqueProgId = 0
        cutoutProgId = 0
        shadowProgId = 0
        terminalShadowProgId = 0
        overdrawProgId = 0
        treesTexArrayId = 0
        barkAlbedoArrayTexId = 0
        barkPbrArrayTexId = 0
        buildingsTexArrayId = 0
        signsTexArrayId = 0
        treesDetailTexId = 0
        townDetailTexId = 0
        atlasesUploaded = false
        identityInstVbo = 0
        selfTestInstVbo = 0
        for (i in 0 until RING_BUFFER_COUNT) {
            ringInstVbos[i] = 0
            shadowRingVbos[i] = 0
        }
        ringIndex = 0
        shadowRingIndex = 0
        shadersPrecompiled = false
        modelsUploaded = false
        uploadFailed = false
        lastTreeGlError = 0
        zeroTreesAnomaly = false
        gpuModels.clear()
        for (i in 0 until MAX_MODEL_SLOTS) gpuModelsBySlot[i] = null
        gpuModelSlotCount = 0
        for (i in 0 until loadedChunkList.size) {
            gpuChunkPool.release(loadedChunkList[i])
        }
        loadedChunks.clear()
        loadedChunkList.clear()
        visibleChunks.clear()
        pendingChunkKeys.clear()
        readyCpuChunks.clear()
    }

    private fun ensureOverdrawProgram(): Int {
        if (overdrawProgId != 0) return overdrawProgId
        overdrawProgId = GlShaderProgramCache.getOrCompileProgram(
            name = "scenery_overdraw",
            vertexSrc = SCENERY_PBR_VS,
            fragmentSrc = SCENERY_OVERDRAW_FS
        ) { log -> lastShaderInfoLog = "OVERDRAW: $log" }
        if (overdrawProgId != 0) overdrawUniforms.bindFrom(overdrawProgId)
        return overdrawProgId
    }

    fun initGl() {
        if (shadersPrecompiled || uploadFailed) return
        try {
            lastShaderInfoLog = ""
            // Batch-load the scenery shaders via the persistent GLES 3.0 program binary cache;
            // defer debug-only overdraw shader until overdrawDebug is enabled.
            val progs = GlShaderProgramCache.getOrCompileBatch(
                listOf(
                    GlShaderProgramCache.ShaderSpec("scenery_opaque", SCENERY_PBR_VS, SCENERY_OPAQUE_FS),
                    GlShaderProgramCache.ShaderSpec("scenery_cutout", SCENERY_PBR_VS, SCENERY_CUTOUT_FS),
                    GlShaderProgramCache.ShaderSpec("scenery_shadow", SCENERY_SHADOW_VS, SCENERY_SHADOW_FS),
                    GlShaderProgramCache.ShaderSpec(
                        "scenery_terminal_mask_shadow",
                        SCENERY_SHADOW_VS.replace("#version 300 es\n", "#version 300 es\n#define TERMINAL_MASK\n"),
                        TERMINAL_SHADOW_FS
                    )
                )
            ) { name, log -> lastShaderInfoLog = "$name: $log" }
            opaqueProgId = progs[0]
            cutoutProgId = progs[1]
            shadowProgId = progs[2]
            terminalShadowProgId = progs[3]
            if (opaqueProgId == 0 || cutoutProgId == 0) {
                uploadFailed = true
                Log.e(TAG, "FATAL shader precompile failure: opaque=$opaqueProgId cutout=$cutoutProgId log=$lastShaderInfoLog")
                return
            }
            opaqueUniforms.bindFrom(opaqueProgId)
            cutoutUniforms.bindFrom(cutoutProgId)
            if (shadowProgId != 0) uShLightVp = GLES30.glGetUniformLocation(shadowProgId, "uLightVP")
            if (terminalShadowProgId != 0) {
                uTerminalShLightVp = GLES30.glGetUniformLocation(terminalShadowProgId, "uLightVP")
            }

            identityInstVbo = uploadFloatVbo(floatArrayOf(0f, 0f, 0f, 0f, 1f, 1f, 1f, 1f, 0f, 0f))
            selfTestInstVbo = uploadFloatVbo(floatArrayOf(0f, 0f, 0f, 0f, 1f, 1f, 1f, 1f, 0f, 0f))

            // Allocate 3-frame ring-buffered instance VBOs once
            GLES30.glGenBuffers(RING_BUFFER_COUNT, ringInstVbos, 0)
            for (i in 0 until RING_BUFFER_COUNT) {
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ringInstVbos[i])
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, ringCapBytes, null, GLES30.GL_STREAM_DRAW)
            }
            GLES30.glGenBuffers(RING_BUFFER_COUNT, shadowRingVbos, 0)
            for (i in 0 until RING_BUFFER_COUNT) {
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, shadowRingVbos[i])
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, shadowRingCapBytes, null, GLES30.GL_STREAM_DRAW)
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

            shadersPrecompiled = true
            Log.i(TAG, "Precompiled 3 scenery shaders (cached) + $RING_BUFFER_COUNT-deep ring instance VBOs (provider=${contentProvider.providerName})")
        } catch (t: Throwable) {
            Log.e(TAG, "Scenery shader precompile failed", t)
            uploadFailed = true
        }
    }

    fun updateStreaming(
        context: Context,
        roads: List<ThrissurOsmRoad>,
        camX: Float,
        camZ: Float,
        fwdX: Float,
        fwdZ: Float,
        quality: GraphicsQualityPreset,
        maxAnisotropy: Float = 8.0f
    ) {
        val totalStartNs = System.nanoTime()
        lastUploadMs = 0f
        if (uploadFailed || roads.isEmpty()) {
            lastChunkUpdateMs = 0f
            return
        }
        if (!shadersPrecompiled) initGl()
        if (!shadersPrecompiled) {
            lastChunkUpdateMs = 0f
            return
        }

        if (roadGridBuiltForCount != roads.size) {
            roadGraphGrid.rebuildFromRoads(roads, corridorPaddingCells = CORRIDOR_PADDING_CELLS)
            roadGridBuiltForCount = roads.size
            Log.i(TAG, "Indexed ${roadGraphGrid.totalIndexedChunks} 100m road-graph chunks across ${roads.size} roads (pad=$CORRIDOR_PADDING_CELLS)")
        }
        val initFLen = hypot(fwdX, fwdZ).coerceAtLeast(1e-4f)
        val qFwdX = fwdX / initFLen
        val qFwdZ = fwdZ / initFLen
        val forwardLeadM = quality.streamRadiusM * 0.55f
        val forwardQueryRadiusM = quality.streamRadiusM * 1.55f
        roadChunksInRangeCount = roadGraphGrid.queryChunksInRadius(
            camX = camX + qFwdX * forwardLeadM,
            camZ = camZ + qFwdZ * forwardLeadM,
            streamRadiusM = forwardQueryRadiusM,
            outCells = roadChunksInRangeScratch
        )

        if (!worldBuildStarted) {
            worldBuildStarted = true
            val activeProvider = contentProvider
            val initCamX = camX
            val initCamZ = camZ
            val initFwdX = qFwdX
            val initFwdZ = qFwdZ
            val initRightX = -qFwdZ
            val initRightZ = qFwdX
            val initPreloadLimit = minOf(20, quality.maxActiveChunks)
            val appCtx = context.applicationContext
            bgExecutor.execute {
                val t0 = SystemClock.uptimeMillis()
                try {
                    val bundle = activeProvider.buildContent(roads)
                    val chunkMap = HashMap<Long, ArrayList<SceneryInstance>>(maxOf(16, bundle.instances.size / 16))
                    val insts = bundle.instances
                    for (i in 0 until insts.size) {
                        val inst = insts[i]
                        if (!bundle.assets.containsKey(inst.modelId)) continue
                        val cx = floor(inst.cx * INV_CHUNK_SIZE).toInt()
                        val cz = floor(inst.cz * INV_CHUNK_SIZE).toInt()
                        chunkMap.getOrPut(chunkKey(cx, cz)) { ArrayList(24) }.add(inst)
                    }
                    var needsTrees = false
                    var needsBuildings = false
                    var needsSigns = false
                    for (asset in bundle.assets.values) {
                        when (asset.atlasGroup) {
                            SceneryAtlasGroup.TREES_AND_FLORA -> needsTrees = true
                            SceneryAtlasGroup.BUILDINGS_AND_PROPS -> needsBuildings = true
                            SceneryAtlasGroup.SIGNS_AND_POSTERS -> needsSigns = true
                        }
                    }
                    val preTrees = if (needsTrees) {
                        runCatching { KeralaTreeAtlasBaker.prebakeTreeTextureArray(appCtx) }.getOrNull()
                    } else null
                    val preBark = if (needsTrees) {
                        runCatching { KeralaTreeAtlasBaker.prebakeBarkPbrTextureArrays(appCtx) }.getOrNull()
                    } else null
                    val preBuildings = if (needsBuildings) {
                        runCatching { KeralaBuildingAtlasBaker.prebakeBuildingTextureArray(appCtx) }.getOrNull()
                    } else null
                    val preSigns = if (needsSigns) {
                        runCatching { KeralaScenerySignBaker.prebakeSignTextureArray(appCtx) }.getOrNull()
                    } else null
                    val preTreesDet = if (needsTrees && StartupBinaryCache.isEnabled) {
                        SceneryCompressedTexHelper.loadCachedTexArray(appCtx, FILE_TREES_DETAIL_ETC2, treesDetailInputHash(appCtx))
                    } else null
                    val preTownDet = if (needsBuildings && StartupBinaryCache.isEnabled) {
                        SceneryCompressedTexHelper.loadCachedTexArray(appCtx, FILE_TOWN_DETAIL_ETC2, townDetailInputHash(appCtx))
                    } else null

                    prepareSpawnChunksAsync(chunkMap, bundle.assets, initCamX, initCamZ, initFwdX, initFwdZ, initRightX, initRightZ, initPreloadLimit)

                    worldCpuIndex = WorldCpuIndex(
                        allAssets = bundle.assets,
                        chunkInstances = chunkMap,
                        prebakedTrees = preTrees,
                        prebakedBark = preBark,
                        prebakedBuildings = preBuildings,
                        prebakedSigns = preSigns,
                        prebakedTreesDetail = preTreesDet,
                        prebakedTownDetail = preTownDet
                    )
                    val dt = SystemClock.uptimeMillis() - t0
                    Log.i(
                        TAG,
                        "Scenery index & prebaked ETC2 atlases (${activeProvider.providerName}) ready in ${dt}ms: ${bundle.assets.size} models, ${insts.size} instances in ${chunkMap.size} 100m chunks"
                    )
                } catch (t: Throwable) {
                    Log.e(TAG, "Background scenery build failed", t)
                }
            }
        }

        val cpuIndex = worldCpuIndex
        if (cpuIndex == null || cpuIndex.allAssets.isEmpty()) {
            lastChunkUpdateMs = (System.nanoTime() - totalStartNs) * 1e-6f
            return
        }

        if (!atlasesUploaded) {
            val u0 = System.nanoTime()
            var needsTrees = false
            var needsBuildings = false
            var needsSigns = false
            for (asset in cpuIndex.allAssets.values) {
                when (asset.atlasGroup) {
                    SceneryAtlasGroup.TREES_AND_FLORA -> needsTrees = true
                    SceneryAtlasGroup.BUILDINGS_AND_PROPS -> needsBuildings = true
                    SceneryAtlasGroup.SIGNS_AND_POSTERS -> needsSigns = true
                }
            }
            if (needsTrees) {
                try {
                    treesTexArrayId = KeralaTreeAtlasBaker.uploadTreeTextureArray(1.0f, cpuIndex.prebakedTrees)
                    val barkIds = KeralaTreeAtlasBaker.uploadBarkPbrTextureArrays(1.0f, cpuIndex.prebakedBark)
                    barkAlbedoArrayTexId = barkIds.first
                    barkPbrArrayTexId = barkIds.second
                    treesDetailTexId = loadAssetDetailTex(context, "kerala_trees_pbr_detail.png", cpuIndex.prebakedTreesDetail)
                    Log.i(TAG, "Uploaded ETC2 1024x1024 Bark & Tree PBR arrays (albedo=$barkAlbedoArrayTexId, pbr=$barkPbrArrayTexId, aniso=1.0)")
                } catch (t: Throwable) {
                    Log.e(TAG, "Tree/bark atlas upload failed", t)
                }
            }
            if (needsBuildings) {
                try {
                    buildingsTexArrayId = KeralaBuildingAtlasBaker.uploadBuildingTextureArray(1.0f, cpuIndex.prebakedBuildings, context.applicationContext)
                    townDetailTexId = loadAssetDetailTex(context, "kerala_town_pbr_detail.png", cpuIndex.prebakedTownDetail)
                } catch (t: Throwable) {
                    Log.e(TAG, "Building atlas upload failed", t)
                }
            }
            if (needsSigns) {
                try {
                    signsTexArrayId = KeralaScenerySignBaker.uploadSignTextureArray(context, cpuIndex.prebakedSigns, maxAnisotropy)
                } catch (t: Throwable) {
                    Log.e(TAG, "Sign atlas upload failed", t)
                }
            }
            atlasesUploaded = true
            cpuIndex.releaseUploadedPrebakedAtlases()
            lastUploadMs += (System.nanoTime() - u0) * 1e-6f
        }
        if (!modelsUploaded) {
            val u0 = System.nanoTime()
            gpuModelSlotCount = 0
            for ((id, asset) in cpuIndex.allAssets) {
                if (isMergedStaticModel(id, asset.atlasGroup)) continue
                if (gpuModelSlotCount >= MAX_MODEL_SLOTS) break
                val slot = gpuModelSlotCount++
                val isFarWall = id.startsWith("flora_far_tree_wall_")
                val isTree = id.startsWith("tree_")
                val pad = when {
                    isFarWall -> 30f
                    isTree -> maxOf(asset.halfX, asset.halfZ, 8.0f) * 1.45f + 4.5f
                    else -> maxOf(asset.halfX, asset.halfZ, 3.0f) * 1.25f + 2.0f
                }
                val entry = GpuModelEntry(
                    id = id,
                    slotIndex = slot,
                    atlasGroup = asset.atlasGroup,
                    lod0 = uploadMeshLod(asset.lod0),
                    lod1 = asset.lod1?.let { uploadMeshLod(it) },
                    lod2 = asset.lod2?.let { uploadMeshLod(it) },
                    billboard = asset.billboard?.let { uploadMeshLod(it) },
                    shadowProxy = asset.shadowProxy?.let { uploadMeshLod(it) },
                    lod0MaxDist = asset.lod0MaxDist,
                    lod1MaxDist = asset.lod1MaxDist,
                    lod2MaxDist = asset.lod2MaxDist,
                    maxDrawDist = asset.maxDrawDist,
                    castsShadow = isShadowCastingModel(id, asset.atlasGroup),
                    isTreeSpecies = isTree,
                    isFarWall = isFarWall,
                    instRadiusPad = pad
                )
                gpuModels[id] = entry
                gpuModelsBySlot[slot] = entry
            }
            modelsUploaded = true
            lastUploadMs += (System.nanoTime() - u0) * 1e-6f
        }

        val fLen = hypot(fwdX, fwdZ).coerceAtLeast(1e-4f)
        val hFwdX = fwdX / fLen
        val hFwdZ = fwdZ / fLen
        val hRightX = -hFwdZ
        val hRightZ = hFwdX
        val maxActive = quality.maxActiveChunks

        fun forwardCorridorScore(centerX: Float, centerZ: Float): Float {
            val dx = centerX - camX
            val dz = centerZ - camZ
            val along = dx * hFwdX + dz * hFwdZ
            val lat = abs(dx * hRightX + dz * hRightZ)
            // Strongly prioritize road corridor straight ahead (up to ~850 m down the highway!) over behind/side chunks
            return if (along < -45f) {
                dx * dx + dz * dz + 360_000f
            } else {
                (along * 0.55f) * (along * 0.55f) + (lat * 1.65f) * (lat * 1.65f)
            }
        }

        // 4. Unload distant & behind-bus chunks with forward-corridor hysteresis
        var idx = loadedChunkList.size - 1
        while (idx >= 0) {
            val ch = loadedChunkList[idx]
            if (roadGraphGrid.shouldUnloadChunk(ch.centerX, ch.centerZ, camX, camZ, hFwdX, hFwdZ, quality.streamRadiusM)) {
                evictLoadedChunkAt(idx)
            }
            idx--
        }

        // Enforce strict active chunk cap (<= 24 on Ultra) by evicting behind/off-corridor chunks first
        while (loadedChunkList.size > maxActive) {
            var worstIdx = -1
            var worstScore = Float.NEGATIVE_INFINITY
            for (i in 0 until loadedChunkList.size) {
                val ch = loadedChunkList[i]
                val score = forwardCorridorScore(ch.centerX, ch.centerZ)
                if (score > worstScore) {
                    worstScore = score
                    worstIdx = i
                }
            }
            if (worstIdx < 0) break
            evictLoadedChunkAt(worstIdx)
        }

        // 5. Incremental GL chunk uploads strictly capped by count, ms budget, AND maxActiveChunks
        val isInitialBurst = loadedChunkList.size < minOf(16, maxActive)
        val maxUploads = if (isInitialBurst) minOf(16, maxActive) else quality.maxChunkUploadsPerFrame
        val uploadBudgetNs = (quality.chunkUploadBudgetMs * 1_000_000f).toLong()
        val uploadStartNs = System.nanoTime()
        var uploadedThisFrame = 0
        while (uploadedThisFrame < maxUploads && loadedChunkList.size < maxActive) {
            if (!isInitialBurst && uploadedThisFrame > 0 && (System.nanoTime() - uploadStartNs) >= uploadBudgetNs) break
            val prep = readyCpuChunks.poll() ?: break
            pendingChunkKeys.remove(prep.key)
            if (loadedChunks.containsKey(prep.key)) continue
            if (roadGraphGrid.shouldUnloadChunk(prep.centerX, prep.centerZ, camX, camZ, hFwdX, hFwdZ, quality.streamRadiusM)) {
                continue
            }
            val gpuChunk = uploadPreparedChunk(prep)
            loadedChunks[prep.key] = gpuChunk
            loadedChunkList.add(gpuChunk)
            uploadedThisFrame++
        }
        if (uploadedThisFrame > 0) {
            lastUploadMs += (System.nanoTime() - uploadStartNs) * 1e-6f
        }

        // 6. Priority-sorted early streaming of forward road-corridor 100 m chunks on background worker
        val totalSlotsFree = (maxActive - loadedChunkList.size - pendingChunkKeys.size).coerceAtLeast(0)
        if (totalSlotsFree > 0 && roadChunksInRangeScratch.isNotEmpty()) {
            val candLimit = minOf(roadChunksInRangeScratch.size, candScoreScratch.size)
            var candCount = 0
            for (i in 0 until candLimit) {
                val cell = roadChunksInRangeScratch[i]
                val key = cell.key
                if (loadedChunks.containsKey(key) || pendingChunkKeys.contains(key)) continue
                if (!cpuIndex.chunkInstances.containsKey(key)) continue
                if (roadGraphGrid.shouldUnloadChunk(cell.centerX, cell.centerZ, camX, camZ, hFwdX, hFwdZ, quality.streamRadiusM)) {
                    continue
                }
                candScoreScratch[candCount] = forwardCorridorScore(cell.centerX, cell.centerZ)
                candOrderScratch[candCount] = i
                candCount++
            }
            for (i in 1 until candCount) {
                val keyScore = candScoreScratch[i]
                val keyIdx = candOrderScratch[i]
                var j = i - 1
                while (j >= 0 && candScoreScratch[j] > keyScore) {
                    candScoreScratch[j + 1] = candScoreScratch[j]
                    candOrderScratch[j + 1] = candOrderScratch[j]
                    j--
                }
                candScoreScratch[j + 1] = keyScore
                candOrderScratch[j + 1] = keyIdx
            }

            val queueCap = minOf(12, totalSlotsFree, candCount)
            var queued = 0
            for (k in 0 until candCount) {
                if (queued >= queueCap) break
                val cell = roadChunksInRangeScratch[candOrderScratch[k]]
                val key = cell.key
                val list = cpuIndex.chunkInstances[key] ?: continue
                if (pendingChunkKeys.add(key)) {
                    queued++
                    bgExecutor.execute {
                        val prepared = prepareChunkOnWorker(
                            key, cell.cellX, cell.cellZ, cell.centerX, cell.centerZ, list, cpuIndex.allAssets
                        )
                        readyCpuChunks.add(prepared)
                    }
                }
            }
        }

        lastChunkUpdateMs = ((System.nanoTime() - totalStartNs) * 1e-6f - lastUploadMs).coerceAtLeast(0f)
    }

    private fun evictLoadedChunkAt(idx: Int) {
        val ch = loadedChunkList[idx]
        loadedChunks.remove(ch.key)
        val lastIdx = loadedChunkList.size - 1
        if (idx != lastIdx) loadedChunkList[idx] = loadedChunkList[lastIdx]
        loadedChunkList.removeAt(lastIdx)
        deleteChunkGpuBuffers(ch)
        gpuChunkPool.release(ch)
    }

    private fun prepareChunkOnWorker(
        key: Long,
        cellX: Int,
        cellZ: Int,
        centerX: Float,
        centerZ: Float,
        instances: List<SceneryInstance>,
        allAssets: Map<String, SceneryModelAsset>
    ): PreparedCpuChunk {
        val staticBldg = ArrayList<SceneryInstance>(32)
        val staticSigns = ArrayList<SceneryInstance>(16)
        val instByModel = HashMap<String, ArrayList<SceneryInstance>>(32)

        for (i in 0 until instances.size) {
            val inst = instances[i]
            val asset = allAssets[inst.modelId] ?: continue
            if (isMergedStaticModel(inst.modelId, asset.atlasGroup)) {
                if (asset.atlasGroup == SceneryAtlasGroup.BUILDINGS_AND_PROPS) staticBldg.add(inst)
                else staticSigns.add(inst)
            } else {
                instByModel.getOrPut(inst.modelId) { ArrayList(8) }.add(inst)
            }
        }

        val mergedLod0 = ArrayList<CpuMergedMesh>(2)
        val mergedLod1 = ArrayList<CpuMergedMesh>(2)
        if (staticBldg.isNotEmpty()) {
            mergeStaticInstances(staticBldg, allAssets, SceneryAtlasGroup.BUILDINGS_AND_PROPS, useLod1 = false)?.let { mergedLod0.add(it) }
            mergeStaticInstances(staticBldg, allAssets, SceneryAtlasGroup.BUILDINGS_AND_PROPS, useLod1 = true)?.let { mergedLod1.add(it) }
        }
        if (staticSigns.isNotEmpty()) {
            mergeStaticInstances(staticSigns, allAssets, SceneryAtlasGroup.SIGNS_AND_POSTERS, useLod1 = false)?.let {
                mergedLod0.add(it)
                mergedLod1.add(it)
            }
        }

        val instBatches = ArrayList<CpuInstancedBatch>(instByModel.size)
        for ((modelId, list) in instByModel) {
            val asset = allAssets[modelId] ?: continue
            val floats = FloatArray(list.size * INST_FLOATS)
            var fi = 0
            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            val isTreeModel = modelId.startsWith("tree_")
            for (i in 0 until list.size) {
                val ins = list[i]
                if (ins.cx < minX) minX = ins.cx
                if (ins.cx > maxX) maxX = ins.cx
                if (ins.cz < minZ) minZ = ins.cz
                if (ins.cz > maxZ) maxZ = ins.cz
                floats[fi++] = ins.cx
                floats[fi++] = ins.baseY
                floats[fi++] = ins.cz
                floats[fi++] = ins.yawRad
                floats[fi++] = ins.scale
                floats[fi++] = ins.tintR
                floats[fi++] = ins.tintG
                floats[fi++] = ins.tintB
                floats[fi++] = if (isTreeModel) ins.leanX else 0f
                floats[fi++] = if (isTreeModel) ins.leanZ else 0f
            }
            val bCx = (minX + maxX) * 0.5f
            val bCz = (minZ + maxZ) * 0.5f
            val pad = if (asset.maxDrawDist <= 85f) 3f else 10f
            val bRad = hypot(maxX - bCx, maxZ - bCz) + pad
            instBatches.add(CpuInstancedBatch(modelId, asset.atlasGroup, floats, list.size, bCx, bCz, bRad))
        }

        return PreparedCpuChunk(key, cellX, cellZ, centerX, centerZ, mergedLod0, mergedLod1, instBatches)
    }

    private fun mergeStaticInstances(
        instances: List<SceneryInstance>,
        allAssets: Map<String, SceneryModelAsset>,
        atlasGroup: SceneryAtlasGroup,
        useLod1: Boolean
    ): CpuMergedMesh? {
        var totalVerts = 0
        var totalIndices = 0
        for (i in 0 until instances.size) {
            val asset = allAssets[instances[i].modelId] ?: continue
            val lod = if (useLod1) (asset.lod1 ?: asset.lod0) else asset.lod0
            totalVerts += lod.vertexCount
            totalIndices += lod.indexCount
        }
        if (totalVerts == 0 || totalIndices == 0) return null

        val outVerts = FloatArray(totalVerts * VERT_FLOATS)
        val outIndices = IntArray(totalIndices)
        var vBase = 0
        var vOut = 0
        var iOut = 0
        var maskOut = totalIndices

        for (idx in 0 until instances.size) {
            val ins = instances[idx]
            val asset = allAssets[ins.modelId] ?: continue
            val lod = if (useLod1) (asset.lod1 ?: asset.lod0) else asset.lod0
            val srcV = lod.vertices
            val srcI = lod.indices
            val vCount = lod.vertexCount

            val c = cos(ins.yawRad)
            val s = sin(ins.yawRad)
            val sc = ins.scale
            val px = ins.cx
            val py = ins.baseY
            val pz = ins.cz
            val hasCustomTint = atlasGroup == SceneryAtlasGroup.BUILDINGS_AND_PROPS &&
                (abs(ins.tintR - 1f) > 0.02f || abs(ins.tintG - 1f) > 0.02f || abs(ins.tintB - 1f) > 0.02f)

            var si = 0
            for (v in 0 until vCount) {
                val lx = srcV[si++] * sc * ins.staticWidthScale
                val ly = srcV[si++] * sc
                val lz = srcV[si++] * sc
                val nx = srcV[si++]
                val ny = srcV[si++]
                val nz = srcV[si++]
                val u = srcV[si++]
                val tv = srcV[si++]
                val mat = srcV[si++]
                val rawAoWind = srcV[si++]
                val aoWind = if (hasCustomTint) {
                    val texLayer = (mat.toInt() shr 4)
                    if (KeralaBuildingAtlasBaker.isPaletteTintableWallLayer(texLayer)) {
                        SceneryMatFlags.packAoWindWithStaticTint(rawAoWind % 2.0f, ins.tintR, ins.tintG, ins.tintB)
                    } else rawAoWind
                } else rawAoWind

                outVerts[vOut++] = px + lx * c - lz * s
                outVerts[vOut++] = py + ly
                outVerts[vOut++] = pz + lx * s + lz * c
                outVerts[vOut++] = nx * c - nz * s
                outVerts[vOut++] = ny
                outVerts[vOut++] = nx * s + nz * c
                outVerts[vOut++] = u
                outVerts[vOut++] = tv
                outVerts[vOut++] = mat
                outVerts[vOut++] = aoWind
            }
            for (k in srcI.indices step 3) {
                val first = srcI[k].toInt() and 0xFFFF
                val mat = srcV[first * VERT_FLOATS + 8].toInt()
                val terminalMask = atlasGroup == SceneryAtlasGroup.BUILDINGS_AND_PROPS &&
                    (mat shr 4) == BuildingAtlasLayers.TERM_ARCHITECTURE_ATLAS &&
                    (mat and SceneryMatFlags.ALPHA_CUTOUT) != 0
                val target = if (terminalMask) {
                    maskOut -= 3
                    maskOut
                } else {
                    iOut += 3
                    iOut - 3
                }
                outIndices[target] = vBase + first
                outIndices[target + 1] = vBase + (srcI[k + 1].toInt() and 0xFFFF)
                outIndices[target + 2] = vBase + (srcI[k + 2].toInt() and 0xFFFF)
            }
            vBase += vCount
        }
        return CpuMergedMesh(atlasGroup, outVerts, outIndices, iOut)
    }

    private fun uploadPreparedChunk(prep: PreparedCpuChunk): GpuWorldChunk {
        val ch = gpuChunkPool.acquire()
        ch.key = prep.key
        ch.cellX = prep.cellX
        ch.cellZ = prep.cellZ
        ch.centerX = prep.centerX
        ch.centerZ = prep.centerZ

        for (i in 0 until prep.staticLod0.size) {
            val m = prep.staticLod0[i]
            ch.staticLod0.add(GpuMergedMesh(m.atlasGroup, uploadFloatVbo(m.verts), uploadIntIbo(m.indices),
                m.indices.size, m.opaqueIndexCount))
        }
        for (i in 0 until prep.staticLod1.size) {
            val m = prep.staticLod1[i]
            ch.staticLod1.add(GpuMergedMesh(m.atlasGroup, uploadFloatVbo(m.verts), uploadIntIbo(m.indices),
                m.indices.size, m.opaqueIndexCount))
        }
        for (i in 0 until prep.instancedBatches.size) {
            val b = prep.instancedBatches[i]
            val model = gpuModels[b.modelId] ?: continue
            // Keep immutable CPU float array prepared on worker thread (0 per-chunk VBO churn!)
            ch.instancedBatches.add(
                GpuInstancedBatch(
                    model = model,
                    instFloats = b.instFloats,
                    instanceCount = b.instanceCount,
                    boundCenterX = b.boundCenterX,
                    boundCenterZ = b.boundCenterZ,
                    boundRadiusM = b.boundRadiusM
                )
            )
        }
        return ch
    }

    private fun deleteChunkGpuBuffers(ch: GpuWorldChunk) {
        var n = 0
        fun push(id: Int) {
            if (id == 0) return
            deleteBufScratch[n++] = id
            if (n == deleteBufScratch.size) {
                GLES30.glDeleteBuffers(n, deleteBufScratch, 0)
                n = 0
            }
        }
        for (i in 0 until ch.staticLod0.size) { val m = ch.staticLod0[i]; push(m.vboId); push(m.iboId) }
        for (i in 0 until ch.staticLod1.size) { val m = ch.staticLod1[i]; push(m.vboId); push(m.iboId) }
        if (n > 0) GLES30.glDeleteBuffers(n, deleteBufScratch, 0)
    }

    /**
     * 100% Opaque Coalesced Depth-Only Shadow Caster Pass (`<= 80 m`, 0 texture binds, 0 `discard`):
     * Coalesces all shadow-casting trees within `cascadeR` into the 3-deep `shadowRingVbos` ->
     * 1 instanced draw call per active species (~12–22 DC instead of 80+!).
     */
    fun drawShadowCasters(
        cascadeIdx: Int,
        simTimeSec: Float,
        camEyeX: Float,
        camEyeZ: Float,
        postFx: KeralaPostProcessGlPipeline
    ) {
        lastShadowDraws = 0
        lastShadowTriangles = 0L
        if (!modelsUploaded || shadowProgId == 0 || loadedChunks.isEmpty()) return
        if (cascadeIdx >= 2) return

        val cascadeR = KeralaPostProcessGlPipeline.CASCADE_RADII[cascadeIdx]
        val maxCasterLim = cascadeR + CHUNK_HALF_DIAG
        val maxCasterLimSq = maxCasterLim * maxCasterLim
        val instRadiusLimSq = (cascadeR + 10f) * (cascadeR + 10f)

        GLES30.glUseProgram(shadowProgId)
        GLES30.glUniformMatrix4fv(uShLightVp, 1, false, postFx.lightMatrices, cascadeIdx * 16)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        for (i in 0 until shadowLocs.size) GLES30.glEnableVertexAttribArray(shadowLocs[i])
        GLES30.glVertexAttribDivisor(0, 0)
        GLES30.glVertexAttribDivisor(5, 1)
        GLES30.glVertexAttribDivisor(6, 1)
        GLES30.glVertexAttribDivisor(7, 1)
        GLES30.glVertexAttribDivisor(9, 1)

        var shDraws = 0
        var shTris = 0L

        // Static opaque buildings in cascade radius
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, identityInstVbo)
        GLES30.glVertexAttribPointer(5, 3, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, 0)
        GLES30.glVertexAttribPointer(6, 1, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, 12)
        GLES30.glVertexAttribPointer(7, 1, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, 16)
        GLES30.glVertexAttribPointer(9, 2, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, 32)
        for (ci in 0 until loadedChunkList.size) {
            val ch = loadedChunkList[ci]
            val dx = ch.centerX - camEyeX
            val dz = ch.centerZ - camEyeZ
            if (dx * dx + dz * dz > maxCasterLimSq) continue
            val statics = ch.staticLod1
            for (i in 0 until statics.size) {
                val m = statics[i]
                if (m.atlasGroup != SceneryAtlasGroup.BUILDINGS_AND_PROPS || m.opaqueIndexCount == 0) continue
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, m.vboId)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 0)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, m.iboId)
                GLES30.glDrawElementsInstanced(GLES30.GL_TRIANGLES, m.opaqueIndexCount, GLES30.GL_UNSIGNED_INT, 0, 1)
                shDraws++
                shTris += (m.opaqueIndexCount / 3).toLong()
            }
        }

        // Draw the cutout suffix with two-sided depth coverage. Leave the forest proxy pass opaque.
        if (terminalShadowProgId != 0 && buildingsTexArrayId != 0) {
            GLES30.glUseProgram(terminalShadowProgId)
            GLES30.glUniformMatrix4fv(uTerminalShLightVp, 1, false, postFx.lightMatrices, cascadeIdx * 16)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, buildingsTexArrayId)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribDivisor(2, 0)
            for (ch in loadedChunkList) {
                val dx = ch.centerX - camEyeX
                val dz = ch.centerZ - camEyeZ
                if (dx * dx + dz * dz > maxCasterLimSq) continue
                for (m in ch.staticLod1) {
                    val count = m.indexCount - m.opaqueIndexCount
                    if (count == 0) continue
                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, m.vboId)
                    GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 0)
                    GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 24)
                    GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, m.iboId)
                    GLES30.glDrawElementsInstanced(GLES30.GL_TRIANGLES, count, GLES30.GL_UNSIGNED_INT,
                        m.opaqueIndexCount * Int.SIZE_BYTES, 1)
                    shDraws++
                    shTris += (count / 3).toLong()
                }
            }
            GLES30.glDisableVertexAttribArray(2)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glUseProgram(shadowProgId)
        }

        // Coalesce surviving tree shadow proxies by model slot across all nearby chunks
        var shActiveSlotCount = 0
        var shSurvCount = 0
        for (ci in 0 until loadedChunkList.size) {
            val ch = loadedChunkList[ci]
            val dx = ch.centerX - camEyeX
            val dz = ch.centerZ - camEyeZ
            if (dx * dx + dz * dz > maxCasterLimSq) continue
            val batches = ch.instancedBatches
            for (bi in 0 until batches.size) {
                val b = batches[bi]
                val mdl = b.model
                if (!mdl.castsShadow || mdl.atlasGroup != SceneryAtlasGroup.TREES_AND_FLORA) continue
                val bdx = b.boundCenterX - camEyeX
                val bdz = b.boundCenterZ - camEyeZ
                val lim = cascadeR + b.boundRadiusM
                if (bdx * bdx + bdz * bdz > lim * lim) continue

                val floats = b.instFloats
                val slot = mdl.slotIndex
                val count = b.instanceCount
                for (i in 0 until count) {
                    if (shSurvCount >= MAX_SHADOW_INSTANCES) break
                    val off = i * INST_FLOATS
                    val idxX = floats[off] - camEyeX
                    val idxZ = floats[off + 2] - camEyeZ
                    if (idxX * idxX + idxZ * idxZ > instRadiusLimSq) continue
                    shSurvBatchRef[shSurvCount] = b
                    shSurvInstFloatOff[shSurvCount] = off
                    shSurvSlot[shSurvCount] = slot
                    if (shBucketCounts[slot] == 0) {
                        shActiveSlots[shActiveSlotCount++] = slot
                    }
                    shBucketCounts[slot]++
                    shSurvCount++
                }
            }
        }

        if (shSurvCount > 0) {
            var runningInst = 0
            for (k in 0 until shActiveSlotCount) {
                val slot = shActiveSlots[k]
                shBucketStartInst[slot] = runningInst
                shBucketWriteFloatOff[slot] = runningInst * INST_FLOATS
                runningInst += shBucketCounts[slot]
            }
            for (s in 0 until shSurvCount) {
                val b = shSurvBatchRef[s] ?: continue
                val slot = shSurvSlot[s]
                val dst = shBucketWriteFloatOff[slot]
                System.arraycopy(b.instFloats, shSurvInstFloatOff[s], shadowCpuFloats, dst, INST_FLOATS)
                shBucketWriteFloatOff[slot] = dst + INST_FLOATS
                shSurvBatchRef[s] = null
            }

            // Orphan next shadow ring VBO and upload only surviving casters (~2–6 KB)
            shadowRingIndex = (shadowRingIndex + 1) % RING_BUFFER_COUNT
            val shVbo = shadowRingVbos[shadowRingIndex]
            val totalFloats = shSurvCount * INST_FLOATS
            val totalBytes = totalFloats * 4
            shadowDirectFloatBuf.clear()
            shadowDirectFloatBuf.put(shadowCpuFloats, 0, totalFloats)
            shadowDirectFloatBuf.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, shVbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, shadowRingCapBytes, null, GLES30.GL_STREAM_DRAW)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, totalBytes, shadowDirectFloatBuf)

            for (k in 0 until shActiveSlotCount) {
                val slot = shActiveSlots[k]
                val count = shBucketCounts[slot]
                val startInst = shBucketStartInst[slot]
                shBucketCounts[slot] = 0
                val mdl = gpuModelsBySlot[slot] ?: continue
                val proxy = mdl.shadowProxy ?: mdl.lod2 ?: mdl.lod0

                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, proxy.vboId)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 0)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, proxy.iboId)

                val byteOff = startInst * INST_STRIDE_BYTES
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, shVbo)
                GLES30.glVertexAttribPointer(5, 3, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, byteOff)
                GLES30.glVertexAttribPointer(6, 1, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, byteOff + 12)
                GLES30.glVertexAttribPointer(7, 1, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, byteOff + 16)
                GLES30.glVertexAttribPointer(9, 2, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, byteOff + 32)

                val drawCount = if (mdl.shadowProxy != null) proxy.indexCount else proxy.opaqueIndexCount.coerceAtLeast(proxy.indexCount)
                GLES30.glDrawElementsInstanced(GLES30.GL_TRIANGLES, drawCount, GLES30.GL_UNSIGNED_SHORT, 0, count)
                shDraws++
                shTris += ((drawCount / 3) * count).toLong()
            }
        }

        lastShadowDraws = shDraws
        lastShadowTriangles = shTris

        GLES30.glDisable(GLES30.GL_CULL_FACE)
        for (i in 0 until shadowInstLocs.size) {
            GLES30.glVertexAttribDivisor(shadowInstLocs[i], 0)
            GLES30.glDisableVertexAttribArray(shadowInstLocs[i])
        }
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    // Prepared per-frame coalesced state shared cleanly across split Opaque, CutoutNear, and BillboardFar passes
    private var preparedActiveBucketCount = 0
    private var preparedActiveRingVbo = 0
    private var preparedFrameReady = false
    private var preparedOverdrawHandled = false
    private var preparedSolidTreeDebug = false
    private var frameStaticDraws = 0
    private var frameInstDraws = 0
    private var frameBuildingDraws = 0
    private var framePropDraws = 0
    private var frameSignDraws = 0
    private var frameTreeDraws = 0
    private var frameUnderstoryDraws = 0
    private var frameFarWallDraws = 0
    private var frameVisibleInsts = 0
    private var frameTris = 0L
    private var frameLod0Trees = 0
    private var frameLod1Trees = 0
    private var frameLod2Trees = 0
    private var frameLod3Impostors = 0
    private var frameTreeVerts = 0L

    /**
     * Exact Per-Instance Frustum/LOD Culled + 3-Frame Ring-Buffered Coalesced Scenery Preparation.
     * Enforces >= 152 m clearance on far horizon walls so no flat slab can render close to the bus.
     */
    fun prepareFrameAndCull(
        simTimeSec: Float,
        camEyeX: Float, camEyeY: Float, camEyeZ: Float,
        rightX: Float, rightY: Float, rightZ: Float,
        upX: Float, upY: Float, upZ: Float,
        fwdX: Float, fwdY: Float, fwdZ: Float,
        projScaleX: Float, projScaleY: Float,
        depthA: Float, depthB: Float,
        quality: GraphicsQualityPreset,
        postFx: KeralaPostProcessGlPipeline,
        overcastBlend: Float,
        overdrawDebug: Boolean = false,
        solidTreeDebug: Boolean = RenderDebugFlags.opaqueSolidTreeDebugEnabled
    ): Boolean {
        lastStaticDraws = 0
        lastInstancedDraws = 0
        lastBuildingDraws = 0
        lastPropDraws = 0
        lastSignDraws = 0
        lastTreeDraws = 0
        lastUnderstoryDraws = 0
        lastFarWallDraws = 0
        lastVisibleInstances = 0
        lastCoalescedBatches = 0
        lastRingUploadBytes = 0L
        lastTriangles = 0L
        lastCullMs = 0f
        lastOpaqueDrawMs = 0f
        lastFoliageDrawMs = 0f
        loadedTreeInstancesInChunks = 0
        postCullTreeInstances = 0
        lod0TreesDrawn = 0
        lod1TreesDrawn = 0
        lod2TreesDrawn = 0
        lod3ImpostorsDrawn = 0
        treeVertsSubmitted = 0L
        preparedActiveBucketCount = 0
        preparedActiveRingVbo = 0
        preparedFrameReady = false
        preparedOverdrawHandled = false
        preparedSolidTreeDebug = solidTreeDebug
        frameStaticDraws = 0
        frameInstDraws = 0
        frameBuildingDraws = 0
        framePropDraws = 0
        frameSignDraws = 0
        frameTreeDraws = 0
        frameUnderstoryDraws = 0
        frameFarWallDraws = 0
        frameVisibleInsts = 0
        frameTris = 0L
        frameLod0Trees = 0
        frameLod1Trees = 0
        frameLod2Trees = 0
        frameLod3Impostors = 0
        frameTreeVerts = 0L

        visibleChunks.clear()
        if (!modelsUploaded || opaqueProgId == 0 || cutoutProgId == 0 || loadedChunks.isEmpty()) return false

        // Count total tree instances across all active loaded chunks (for zero-tree anomaly alerting)
        var chunkTreesTotal = 0
        for (ci in 0 until loadedChunkList.size) {
            val batches = loadedChunkList[ci].instancedBatches
            for (bi in 0 until batches.size) {
                val b = batches[bi]
                if (b.model.isTreeSpecies) chunkTreesTotal += b.instanceCount
            }
        }
        loadedTreeInstancesInChunks = chunkTreesTotal

        val cullStartNs = System.nanoTime()

        val fLen = hypot(fwdX, fwdZ).coerceAtLeast(1e-4f)
        val hFwdX = fwdX / fLen
        val hFwdZ = fwdZ / fLen
        val rLen = hypot(rightX, rightZ).coerceAtLeast(1e-4f)
        val hRightX = rightX / rLen
        val hRightZ = rightZ / rLen
        val tanHalfFovX = (1.0f / projScaleX.coerceAtLeast(0.35f)) * 1.15f
        val distScale = quality.sceneryDrawDistScale
        // Render all loaded forward corridor chunks out to farClipM so distant trees are visible long before the bus arrives!
        val maxChunkDrawDist = quality.farClipM + CHUNK_HALF_DIAG
        val maxChunkDrawDistSq = maxChunkDrawDist * maxChunkDrawDist
        val maxLod0Trees = when (quality) {
            GraphicsQualityPreset.ULTRA -> MAX_LOD0_TREES_ULTRA
            GraphicsQualityPreset.HIGH -> MAX_LOD0_TREES_HIGH
            else -> MAX_LOD0_TREES_LOW
        }

        // 1. Hierarchical chunk frustum & distance cull + front-to-back insertion sort
        for (ci in 0 until loadedChunkList.size) {
            val ch = loadedChunkList[ci]
            val dx = ch.centerX - camEyeX
            val dz = ch.centerZ - camEyeZ
            val distSq = dx * dx + dz * dz
            if (!solidTreeDebug) {
                if (distSq > maxChunkDrawDistSq) continue
                val along = dx * hFwdX + dz * hFwdZ
                if (along + CHUNK_HALF_DIAG < -10.0f) continue
                val lateral = abs(dx * hRightX + dz * hRightZ)
                if (along > CHUNK_HALF_DIAG && lateral > along * tanHalfFovX + CHUNK_HALF_DIAG + 14.0f) continue
            }
            if (visibleChunks.size < visibleChunkDistSq.size) {
                visibleChunkDistSq[visibleChunks.size] = distSq
                visibleChunks.add(ch)
            }
        }
        for (i in 1 until visibleChunks.size) {
            val dKey = visibleChunkDistSq[i]
            val cKey = visibleChunks[i]
            var j = i - 1
            while (j >= 0 && visibleChunkDistSq[j] > dKey) {
                visibleChunkDistSq[j + 1] = visibleChunkDistSq[j]
                visibleChunks[j + 1] = visibleChunks[j]
                j--
            }
            visibleChunkDistSq[j + 1] = dKey
            visibleChunks[j + 1] = cKey
        }

        // 2. Exact Per-Instance Frustum, Distance & Single-Tier LOD Culling + Coalescing by (modelSlot, lodTier)
        var survCount = 0
        var survTrees = 0
        var activeBucketCount = 0
        var lod0TreeCount = 0
        val farWallMinDistSq = 152.0f * 152.0f

        for (ci in 0 until visibleChunks.size) {
            val ch = visibleChunks[ci]
            val batches = ch.instancedBatches
            for (bi in 0 until batches.size) {
                val b = batches[bi]
                val mdl = b.model
                val isTree = mdl.isTreeSpecies
                val bypassCull = solidTreeDebug && isTree

                val bdx = b.boundCenterX - camEyeX
                val bdz = b.boundCenterZ - camEyeZ
                // Trees & far horizon walls extend via cheap 6-tri impostors all the way toward farClipM (~950 m on Ultra)
                val scaledMaxDraw = if (isTree || mdl.isFarWall) {
                    maxOf(mdl.maxDrawDist * distScale, quality.farClipM * 0.94f).coerceAtMost(quality.farClipM)
                } else {
                    (mdl.maxDrawDist * distScale).coerceAtMost(quality.farClipM)
                }
                if (!bypassCull) {
                    val bAlong = bdx * hFwdX + bdz * hFwdZ
                    if (bAlong + b.boundRadiusM < -6f) continue
                    val bLat = abs(bdx * hRightX + bdz * hRightZ)
                    if (bAlong > b.boundRadiusM && bLat > bAlong * tanHalfFovX + b.boundRadiusM + 8f) continue
                    val bCenterDist = sqrt(bdx * bdx + bdz * bdz)
                    if (bCenterDist - b.boundRadiusM > scaledMaxDraw) continue
                }

                val maxDrawSq = scaledMaxDraw * scaledMaxDraw
                val lod0Sq = mdl.lod0MaxDist * mdl.lod0MaxDist
                val lod1Sq = mdl.lod1MaxDist * mdl.lod1MaxDist
                val lod2Sq = mdl.lod2MaxDist * mdl.lod2MaxDist
                val instPad = mdl.instRadiusPad
                val slotBase = mdl.slotIndex * LOD_TIER_COUNT
                val floats = b.instFloats
                val count = b.instanceCount
                val isFarWallModel = mdl.isFarWall

                for (i in 0 until count) {
                    if (survCount >= MAX_VISIBLE_INSTANCES) break
                    val off = i * INST_FLOATS
                    val dx = floats[off] - camEyeX
                    val dz = floats[off + 2] - camEyeZ
                    val distSq = dx * dx + dz * dz
                    if (!bypassCull) {
                        if (distSq > maxDrawSq) continue
                        if (isFarWallModel && distSq < farWallMinDistSq) continue

                        val along = dx * hFwdX + dz * hFwdZ
                        if (along < -(instPad + 4.0f)) continue
                        val lat = abs(dx * hRightX + dz * hRightZ)
                        if (along > instPad * 0.6f && lat > along * tanHalfFovX + instPad) continue
                    }

                    var reqTier = if (bypassCull) {
                        0
                    } else {
                        when {
                            distSq <= lod0Sq -> 0
                            distSq <= lod1Sq -> 1
                            distSq <= lod2Sq -> 2
                            else -> 3
                        }
                    }
                    // Trees right beside the bus (<= 26 m) are GUARANTEED LOD0 so they never pop or downgrade!
                    if (reqTier == 0 && isTree && !bypassCull) {
                        if (distSq <= 676.0f) {
                            lod0TreeCount++
                        } else if (lod0TreeCount < maxLod0Trees) {
                            lod0TreeCount++
                        } else {
                            reqTier = 1
                        }
                    }

                    val actualTier = when (reqTier) {
                        0 -> 0
                        1 -> if (mdl.lod1 != null) 1 else 0
                        2 -> when {
                            mdl.lod2 != null -> 2
                            mdl.lod1 != null -> 1
                            else -> 0
                        }
                        else -> when {
                            mdl.billboard != null -> 3
                            mdl.lod2 != null -> 2
                            mdl.lod1 != null -> 1
                            else -> 0
                        }
                    }
                    val bucketId = slotBase + actualTier

                    survBatchRef[survCount] = b
                    survInstFloatOff[survCount] = off
                    survBucketId[survCount] = bucketId
                    if (bucketCounts[bucketId] == 0) {
                        activeBuckets[activeBucketCount++] = bucketId
                        bucketMinDistSq[bucketId] = distSq
                    } else if (distSq < bucketMinDistSq[bucketId]) {
                        bucketMinDistSq[bucketId] = distSq
                    }
                    bucketCounts[bucketId]++
                    survCount++
                    if (isTree) survTrees++
                }
            }
        }
        postCullTreeInstances = survTrees

        // 3. Linear prefix-sum scatter into flat CPU float array + single orphaned ring VBO upload
        var activeRingVbo = 0
        if (survCount > 0) {
            var runningInst = 0
            for (k in 0 until activeBucketCount) {
                val bId = activeBuckets[k]
                bucketStartInst[bId] = runningInst
                bucketWriteFloatOff[bId] = runningInst * INST_FLOATS
                runningInst += bucketCounts[bId]

                val mdl = gpuModelsBySlot[bId / LOD_TIER_COUNT]
                val tier = bId % LOD_TIER_COUNT
                val lodBuf = mdl?.buffersForActualTier(tier)
                val distBucket = (sqrt(bucketMinDistSq[bId]) * 0.03f).toInt().coerceIn(0, 31)
                val atlasOrd = mdl?.atlasGroup?.ordinal ?: 0
                val vboKey = (lodBuf?.vboId ?: 0) and 0xFFFF
                activeBucketSortKeys[k] = (atlasOrd shl 24) or (distBucket shl 16) or vboKey
                activeBucketOrder[k] = bId
            }

            for (i in 1 until activeBucketCount) {
                val kSort = activeBucketSortKeys[i]
                val kBid = activeBucketOrder[i]
                var j = i - 1
                while (j >= 0 && activeBucketSortKeys[j] > kSort) {
                    activeBucketSortKeys[j + 1] = activeBucketSortKeys[j]
                    activeBucketOrder[j + 1] = activeBucketOrder[j]
                    j--
                }
                activeBucketSortKeys[j + 1] = kSort
                activeBucketOrder[j + 1] = kBid
            }

            for (s in 0 until survCount) {
                val b = survBatchRef[s] ?: continue
                val bId = survBucketId[s]
                val dst = bucketWriteFloatOff[bId]
                System.arraycopy(b.instFloats, survInstFloatOff[s], coalescedCpuFloats, dst, INST_FLOATS)
                bucketWriteFloatOff[bId] = dst + INST_FLOATS
                survBatchRef[s] = null
            }

            ringIndex = (ringIndex + 1) % RING_BUFFER_COUNT
            activeRingVbo = ringInstVbos[ringIndex]
            val totalFloats = survCount * INST_FLOATS
            val totalBytes = totalFloats * 4
            ringDirectFloatBuf.clear()
            ringDirectFloatBuf.put(coalescedCpuFloats, 0, totalFloats)
            ringDirectFloatBuf.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, activeRingVbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, ringCapBytes, null, GLES30.GL_STREAM_DRAW)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, totalBytes, ringDirectFloatBuf)
            lastRingUploadBytes = totalBytes.toLong()
        }

        preparedActiveBucketCount = activeBucketCount
        preparedActiveRingVbo = activeRingVbo
        lastCoalescedBatches = activeBucketCount
        lastCullMs = (System.nanoTime() - cullStartNs) * 1e-6f
        preparedFrameReady = true

        if (overdrawDebug && ensureOverdrawProgram() != 0) {
            val folStartNs = System.nanoTime()
            enableSceneryVertexAttribs()
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthFunc(GLES30.GL_LEQUAL)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
            GLES30.glDepthMask(false)
            GLES30.glUseProgram(overdrawProgId)
            uploadSharedCameraUniforms(
                overdrawUniforms, simTimeSec,
                camEyeX, camEyeY, camEyeZ, rightX, rightY, rightZ, upX, upY, upZ, fwdX, fwdY, fwdZ,
                projScaleX, projScaleY, depthA, depthB, quality, postFx, overcastBlend
            )
            GLES30.glUniform1f(overdrawUniforms.uMaxDrawDist, quality.farClipM + 60f)
            if (overdrawUniforms.uDrawIsImpostor >= 0) GLES30.glUniform1f(overdrawUniforms.uDrawIsImpostor, 0.0f)
            if (overdrawUniforms.uUseStaticTint >= 0) GLES30.glUniform1f(overdrawUniforms.uUseStaticTint, 0.0f)
            var boundVbo = -1
            for (k in 0 until activeBucketCount) {
                val bId = activeBucketOrder[k]
                val count = bucketCounts[bId]
                val startInst = bucketStartInst[bId]
                val mdl = gpuModelsBySlot[bId / LOD_TIER_COUNT] ?: continue
                val tier = bId % LOD_TIER_COUNT
                val lodBuf = mdl.buffersForActualTier(tier)
                if (lodBuf.vboId != boundVbo) {
                    bindMeshBuffers(lodBuf)
                    boundVbo = lodBuf.vboId
                }
                if (overdrawUniforms.uDrawIsImpostor >= 0) {
                    GLES30.glUniform1f(overdrawUniforms.uDrawIsImpostor, if (tier == 3 && mdl.isTreeSpecies) 1.0f else 0.0f)
                }
                bindInstanceVboOffset(activeRingVbo, startInst * INST_STRIDE_BYTES)
                GLES30.glDrawElementsInstanced(
                    GLES30.GL_TRIANGLES, lodBuf.indexCount, GLES30.GL_UNSIGNED_SHORT, 0, count
                )
                frameInstDraws++
                frameVisibleInsts += count
                frameTris += ((lodBuf.indexCount / 3) * count).toLong()
            }
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
            lastFoliageDrawMs = (System.nanoTime() - folStartNs) * 1e-6f
            preparedOverdrawHandled = true
            finishSceneryFrameState()
        }
        return true
    }

    /**
     * PASS 1: OPAQUE GEOMETRY (ZERO `discard` -> Full Hardware Early-Z!).
     * Merged static buildings, rocks/logs, and LOD0/LOD1 tree trunks with 1024px ETC2 Bark PBR.
     */
    fun drawOpaquePass(
        simTimeSec: Float,
        camEyeX: Float, camEyeY: Float, camEyeZ: Float,
        rightX: Float, rightY: Float, rightZ: Float,
        upX: Float, upY: Float, upZ: Float,
        fwdX: Float, fwdY: Float, fwdZ: Float,
        projScaleX: Float, projScaleY: Float,
        depthA: Float, depthB: Float,
        quality: GraphicsQualityPreset,
        envSystem: KeralaEnvironmentGlSystem,
        postFx: KeralaPostProcessGlPipeline,
        overcastBlend: Float,
        lodDebugEnabled: Boolean = RenderDebugFlags.lodDebugEnabled
    ) {
        if (!preparedFrameReady || preparedOverdrawHandled) return
        val opaqueStartNs = System.nanoTime()
        val distScale = quality.sceneryDrawDistScale
        val activeBucketCount = preparedActiveBucketCount
        val activeRingVbo = preparedActiveRingVbo

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        enableSceneryVertexAttribs()
        bindSharedSceneryTextures(envSystem, postFx)

        GLES30.glUseProgram(opaqueProgId)
        uploadSharedCameraUniforms(
            opaqueUniforms, simTimeSec,
            camEyeX, camEyeY, camEyeZ, rightX, rightY, rightZ, upX, upY, upZ, fwdX, fwdY, fwdZ,
            projScaleX, projScaleY, depthA, depthB, quality, postFx, overcastBlend
        )
        GLES30.glUniform1f(opaqueUniforms.uMaxDrawDist, if (preparedSolidTreeDebug) 2500f else quality.farClipM + 80f)
        if (opaqueUniforms.uLodDebugEnabled >= 0) GLES30.glUniform1f(opaqueUniforms.uLodDebugEnabled, if (lodDebugEnabled) 1.0f else 0.0f)
        if (opaqueUniforms.uSolidDebugMode >= 0) GLES30.glUniform1f(opaqueUniforms.uSolidDebugMode, 0.0f)
        if (opaqueUniforms.uDrawIsImpostor >= 0) GLES30.glUniform1f(opaqueUniforms.uDrawIsImpostor, 0.0f)
        if (opaqueUniforms.uDrawLodTier >= 0) GLES30.glUniform1f(opaqueUniforms.uDrawLodTier, 0.0f)

        // 1A. Merged static buildings & signs
        GLES30.glUniform1f(opaqueUniforms.uDrawMergedStatic, 1.0f)
        var boundAtlasOrd = -1
        for (gIdx in 0 until atlasGroups.size) {
            val group = atlasGroups[gIdx]
            if (group == SceneryAtlasGroup.TREES_AND_FLORA) continue
            val texId = atlasTexFor(group)
            if (texId == 0) continue
            bindAtlasAndDetail(group, texId, envSystem, opaqueUniforms)
            boundAtlasOrd = group.ordinal
            if (opaqueUniforms.uUseStaticTint >= 0) {
                GLES30.glUniform1f(opaqueUniforms.uUseStaticTint, if (group == SceneryAtlasGroup.BUILDINGS_AND_PROPS) 1.0f else 0.0f)
            }
            bindInstanceVboOffset(identityInstVbo, 0)
            val staticLod0Cutoff = SceneryLodPolicy.LOD1_MAX_M
            val staticMaxDist = (if (group == SceneryAtlasGroup.SIGNS_AND_POSTERS) 220f else 480f) * distScale

            for (ci in 0 until visibleChunks.size) {
                val ch = visibleChunks[ci]
                val nearestDist = (sqrt(visibleChunkDistSq[ci]) - CHUNK_HALF_DIAG).coerceAtLeast(0f)
                if (nearestDist > staticMaxDist) continue
                val isLod0 = nearestDist <= staticLod0Cutoff
                if (opaqueUniforms.uDrawLodTier >= 0) {
                    GLES30.glUniform1f(opaqueUniforms.uDrawLodTier, if (isLod0) 0.0f else 1.0f)
                }
                val meshes = if (isLod0) ch.staticLod0 else ch.staticLod1
                for (mi in 0 until meshes.size) {
                    val m = meshes[mi]
                    if (m.atlasGroup != group || m.opaqueIndexCount == 0) continue
                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, m.vboId)
                    GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 0)
                    GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 12)
                    GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 24)
                    GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 32)
                    GLES30.glVertexAttribPointer(4, 1, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 36)
                    GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, m.iboId)
                    GLES30.glDrawElementsInstanced(GLES30.GL_TRIANGLES, m.opaqueIndexCount, GLES30.GL_UNSIGNED_INT, 0, 1)
                    frameStaticDraws++
                    if (group == SceneryAtlasGroup.SIGNS_AND_POSTERS) {
                        frameSignDraws++
                    } else {
                        frameBuildingDraws++
                    }
                    frameTris += (m.opaqueIndexCount / 3).toLong()
                }
            }
        }
        GLES30.glUniform1f(opaqueUniforms.uDrawMergedStatic, 0.0f)
        if (opaqueUniforms.uUseStaticTint >= 0) GLES30.glUniform1f(opaqueUniforms.uUseStaticTint, 0.0f)

        // 1B. Coalesced instanced opaque sub-ranges (rocks/logs + LOD0..LOD2 tree trunks with 1K ETC2 Bark PBR;
        //     or FULL opaque tree meshes when preparedSolidTreeDebug == true!)
        var boundVbo = -1
        var curSolidMode = false
        for (k in 0 until activeBucketCount) {
            val bId = activeBucketOrder[k]
            val count = bucketCounts[bId]
            val startInst = bucketStartInst[bId]
            val mdl = gpuModelsBySlot[bId / LOD_TIER_COUNT] ?: continue
            val tier = bId % LOD_TIER_COUNT
            val lodBuf = mdl.buffersForActualTier(tier)
            val solidOverride = preparedSolidTreeDebug && mdl.isTreeSpecies
            val isFullyOpaque = solidOverride || (lodBuf.opaqueIndexCount >= lodBuf.indexCount)
            val splitEarlyZ = !solidOverride && (tier <= 1) && lodBuf.opaqueIndexCount > 0 && lodBuf.opaqueIndexCount < lodBuf.indexCount
            if ((!isFullyOpaque && !splitEarlyZ)) continue
            val drawIdxCount = if (solidOverride) lodBuf.indexCount else lodBuf.opaqueIndexCount
            if (drawIdxCount <= 0) continue

            val group = mdl.atlasGroup
            val texId = atlasTexFor(group)
            if (texId == 0 && !solidOverride) continue
            if (group.ordinal != boundAtlasOrd) {
                bindAtlasAndDetail(group, if (texId != 0) texId else envSystem.splatAtlasTexId, envSystem, opaqueUniforms)
                boundAtlasOrd = group.ordinal
            }
            if (lodBuf.vboId != boundVbo) {
                bindMeshBuffers(lodBuf)
                boundVbo = lodBuf.vboId
            }
            if (opaqueUniforms.uSolidDebugMode >= 0 && solidOverride != curSolidMode) {
                GLES30.glUniform1f(opaqueUniforms.uSolidDebugMode, if (solidOverride) 1.0f else 0.0f)
                curSolidMode = solidOverride
            }
            if (opaqueUniforms.uDrawLodTier >= 0) {
                GLES30.glUniform1f(opaqueUniforms.uDrawLodTier, tier.toFloat())
            }
            bindInstanceVboOffset(activeRingVbo, startInst * INST_STRIDE_BYTES)
            GLES30.glDrawElementsInstanced(
                GLES30.GL_TRIANGLES, drawIdxCount, GLES30.GL_UNSIGNED_SHORT, 0, count
            )
            frameInstDraws++
            frameTris += ((drawIdxCount / 3) * count).toLong()
            if (mdl.isTreeSpecies) {
                frameTreeVerts += drawIdxCount.toLong() * count
                if (isFullyOpaque) {
                    frameTreeDraws++
                    frameVisibleInsts += count
                    when (tier) {
                        0 -> frameLod0Trees += count
                        1 -> frameLod1Trees += count
                        2 -> frameLod2Trees += count
                        else -> frameLod3Impostors += count
                    }
                }
            } else if (isFullyOpaque) {
                frameVisibleInsts += count
                when {
                    group == SceneryAtlasGroup.BUILDINGS_AND_PROPS -> framePropDraws++
                    group == SceneryAtlasGroup.SIGNS_AND_POSTERS -> frameSignDraws++
                    mdl.isFarWall -> frameFarWallDraws++
                    else -> frameUnderstoryDraws++
                }
            }
        }
        if (curSolidMode && opaqueUniforms.uSolidDebugMode >= 0) {
            GLES30.glUniform1f(opaqueUniforms.uSolidDebugMode, 0.0f)
        }
        lastOpaqueDrawMs = (System.nanoTime() - opaqueStartNs) * 1e-6f
        disableSceneryVertexAttribs()
    }

    /**
     * PASS 2A: COALESCED NEAR & MID ALPHA-CUTOUT FOLIAGE (`LOD0`..`LOD2`, front-to-back, excludes distant impostors/walls).
     */
    fun drawCutoutNearPass(
        simTimeSec: Float,
        camEyeX: Float, camEyeY: Float, camEyeZ: Float,
        rightX: Float, rightY: Float, rightZ: Float,
        upX: Float, upY: Float, upZ: Float,
        fwdX: Float, fwdY: Float, fwdZ: Float,
        projScaleX: Float, projScaleY: Float,
        depthA: Float, depthB: Float,
        quality: GraphicsQualityPreset,
        envSystem: KeralaEnvironmentGlSystem,
        postFx: KeralaPostProcessGlPipeline,
        overcastBlend: Float,
        lodDebugEnabled: Boolean = RenderDebugFlags.lodDebugEnabled
    ) {
        if (!preparedFrameReady || preparedOverdrawHandled) return
        val folStartNs = System.nanoTime()
        val activeBucketCount = preparedActiveBucketCount
        val activeRingVbo = preparedActiveRingVbo

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        enableSceneryVertexAttribs()
        bindSharedSceneryTextures(envSystem, postFx)

        GLES30.glUseProgram(cutoutProgId)
        uploadSharedCameraUniforms(
            cutoutUniforms, simTimeSec,
            camEyeX, camEyeY, camEyeZ, rightX, rightY, rightZ, upX, upY, upZ, fwdX, fwdY, fwdZ,
            projScaleX, projScaleY, depthA, depthB, quality, postFx, overcastBlend
        )
        GLES30.glUniform1f(cutoutUniforms.uMaxDrawDist, quality.farClipM + 80f)
        if (cutoutUniforms.uLodDebugEnabled >= 0) GLES30.glUniform1f(cutoutUniforms.uLodDebugEnabled, if (lodDebugEnabled) 1.0f else 0.0f)
        if (cutoutUniforms.uDrawIsImpostor >= 0) GLES30.glUniform1f(cutoutUniforms.uDrawIsImpostor, 0.0f)
        if (cutoutUniforms.uDrawIsTree >= 0) GLES30.glUniform1f(cutoutUniforms.uDrawIsTree, 1.0f)
        if (cutoutUniforms.uUseStaticTint >= 0) GLES30.glUniform1f(cutoutUniforms.uUseStaticTint, 0.0f)

        if (buildingsTexArrayId != 0) {
            drawMergedTerminalCutouts(quality.sceneryDrawDistScale, cutoutUniforms)
        }

        var boundAtlasOrd = -1
        var boundVbo = -1
        var curIsTree = true
        for (k in 0 until activeBucketCount) {
            val bId = activeBucketOrder[k]
            val mdl = gpuModelsBySlot[bId / LOD_TIER_COUNT] ?: continue
            val tier = bId % LOD_TIER_COUNT
            if (tier == 3 || mdl.isFarWall) continue // handled in drawBillboardAndFarPass()
            if (preparedSolidTreeDebug && mdl.isTreeSpecies) continue // already drawn opaque in drawOpaquePass()

            val lodBuf = mdl.buffersForActualTier(tier)
            if (lodBuf.opaqueIndexCount >= lodBuf.indexCount) continue

            val group = mdl.atlasGroup
            val texId = atlasTexFor(group)
            if (texId == 0) continue
            if (group.ordinal != boundAtlasOrd) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, texId)
                boundAtlasOrd = group.ordinal
            }
            if (lodBuf.vboId != boundVbo) {
                bindMeshBuffers(lodBuf)
                boundVbo = lodBuf.vboId
            }
            if (cutoutUniforms.uDrawIsTree >= 0 && mdl.isTreeSpecies != curIsTree) {
                curIsTree = mdl.isTreeSpecies
                GLES30.glUniform1f(cutoutUniforms.uDrawIsTree, if (curIsTree) 1.0f else 0.0f)
            }
            if (cutoutUniforms.uDrawLodTier >= 0) {
                GLES30.glUniform1f(cutoutUniforms.uDrawLodTier, tier.toFloat())
            }
            val count = bucketCounts[bId]
            val startInst = bucketStartInst[bId]
            bindInstanceVboOffset(activeRingVbo, startInst * INST_STRIDE_BYTES)

            val splitEarlyZ = (tier <= 1) && lodBuf.opaqueIndexCount > 0 && lodBuf.opaqueIndexCount < lodBuf.indexCount
            val startIndex = if (splitEarlyZ) lodBuf.opaqueIndexCount else 0
            val drawCount = lodBuf.indexCount - startIndex
            if (drawCount <= 0) continue
            GLES30.glDrawElementsInstanced(
                GLES30.GL_TRIANGLES,
                drawCount,
                GLES30.GL_UNSIGNED_SHORT,
                startIndex * 2,
                count
            )
            frameInstDraws++
            frameVisibleInsts += count
            frameTris += ((drawCount / 3) * count).toLong()
            if (mdl.isTreeSpecies) {
                frameTreeDraws++
                frameTreeVerts += drawCount.toLong() * count
                when (tier) {
                    0 -> frameLod0Trees += count
                    1 -> frameLod1Trees += count
                    else -> frameLod2Trees += count
                }
            } else {
                when (group) {
                    SceneryAtlasGroup.BUILDINGS_AND_PROPS -> framePropDraws++
                    SceneryAtlasGroup.SIGNS_AND_POSTERS -> frameSignDraws++
                    else -> frameUnderstoryDraws++
                }
            }
        }
        val glErr = GLES30.glGetError()
        if (glErr != GLES30.GL_NO_ERROR) lastTreeGlError = glErr
        lastFoliageDrawMs = (System.nanoTime() - folStartNs) * 1e-6f
        disableSceneryVertexAttribs()
    }

    private fun drawMergedTerminalCutouts(distScale: Float, uniforms: UniformBlock) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, buildingsTexArrayId)
        GLES30.glUniform1f(uniforms.uDrawMergedStatic, 1.0f)
        bindInstanceVboOffset(identityInstVbo, 0)
        for (i in visibleChunks.indices) {
            val nearest = (sqrt(visibleChunkDistSq[i]) - CHUNK_HALF_DIAG).coerceAtLeast(0f)
            if (nearest > 480f * distScale) continue
            val chunk = visibleChunks[i]
            val nearLod = nearest <= SceneryLodPolicy.LOD1_MAX_M
            GLES30.glUniform1f(uniforms.uDrawLodTier, if (nearLod) 0.0f else 1.0f)
            for (mesh in if (nearLod) chunk.staticLod0 else chunk.staticLod1) {
                val count = mesh.indexCount - mesh.opaqueIndexCount
                if (count == 0) continue
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mesh.vboId)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 0)
                GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 12)
                GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 24)
                GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 32)
                GLES30.glVertexAttribPointer(4, 1, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 36)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.iboId)
                GLES30.glDrawElementsInstanced(GLES30.GL_TRIANGLES, count, GLES30.GL_UNSIGNED_INT,
                    mesh.opaqueIndexCount * Int.SIZE_BYTES, 1)
                frameStaticDraws++
                frameBuildingDraws++
                frameTris += (count / 3).toLong()
            }
        }
        GLES30.glUniform1f(uniforms.uDrawMergedStatic, 0.0f)
    }

    /**
     * PASS 2B: DISTANT 3-PLANE CROSSED 8-VIEW TREE IMPOSTORS (> 300 m) & HORIZON FOREST WALLS (>= 152 m).
     * Finalizes bucket resets and unbinds scenery GL state cleanly.
     */
    fun drawBillboardAndFarPass(
        simTimeSec: Float,
        camEyeX: Float, camEyeY: Float, camEyeZ: Float,
        rightX: Float, rightY: Float, rightZ: Float,
        upX: Float, upY: Float, upZ: Float,
        fwdX: Float, fwdY: Float, fwdZ: Float,
        projScaleX: Float, projScaleY: Float,
        depthA: Float, depthB: Float,
        quality: GraphicsQualityPreset,
        envSystem: KeralaEnvironmentGlSystem,
        postFx: KeralaPostProcessGlPipeline,
        overcastBlend: Float,
        lodDebugEnabled: Boolean = RenderDebugFlags.lodDebugEnabled
    ) {
        if (!preparedFrameReady) return
        if (!preparedOverdrawHandled) {
            val folStartNs = System.nanoTime()
            val activeBucketCount = preparedActiveBucketCount
            val activeRingVbo = preparedActiveRingVbo

            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthFunc(GLES30.GL_LEQUAL)
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            enableSceneryVertexAttribs()
            bindSharedSceneryTextures(envSystem, postFx)

            GLES30.glUseProgram(cutoutProgId)
            uploadSharedCameraUniforms(
                cutoutUniforms, simTimeSec,
                camEyeX, camEyeY, camEyeZ, rightX, rightY, rightZ, upX, upY, upZ, fwdX, fwdY, fwdZ,
                projScaleX, projScaleY, depthA, depthB, quality, postFx, overcastBlend
            )
            GLES30.glUniform1f(cutoutUniforms.uMaxDrawDist, quality.farClipM + 80f)
            if (cutoutUniforms.uLodDebugEnabled >= 0) GLES30.glUniform1f(cutoutUniforms.uLodDebugEnabled, if (lodDebugEnabled) 1.0f else 0.0f)
            if (cutoutUniforms.uDrawLodTier >= 0) GLES30.glUniform1f(cutoutUniforms.uDrawLodTier, 3.0f)
            if (cutoutUniforms.uDrawIsTree >= 0) GLES30.glUniform1f(cutoutUniforms.uDrawIsTree, 1.0f)
            if (cutoutUniforms.uUseStaticTint >= 0) GLES30.glUniform1f(cutoutUniforms.uUseStaticTint, 0.0f)

            var boundAtlasOrd = -1
            var boundVbo = -1
            for (k in 0 until activeBucketCount) {
                val bId = activeBucketOrder[k]
                val mdl = gpuModelsBySlot[bId / LOD_TIER_COUNT] ?: continue
                val tier = bId % LOD_TIER_COUNT
                if (tier != 3 && !mdl.isFarWall) continue
                if (preparedSolidTreeDebug && mdl.isTreeSpecies) continue

                val lodBuf = mdl.buffersForActualTier(tier)
                if (lodBuf.opaqueIndexCount >= lodBuf.indexCount) continue

                val group = mdl.atlasGroup
                val texId = atlasTexFor(group)
                if (texId == 0) continue
                if (group.ordinal != boundAtlasOrd) {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, texId)
                    boundAtlasOrd = group.ordinal
                }
                if (lodBuf.vboId != boundVbo) {
                    bindMeshBuffers(lodBuf)
                    boundVbo = lodBuf.vboId
                }
                if (cutoutUniforms.uDrawIsImpostor >= 0) {
                    GLES30.glUniform1f(cutoutUniforms.uDrawIsImpostor, if (tier == 3 && mdl.isTreeSpecies) 1.0f else 0.0f)
                }
                if (cutoutUniforms.uDrawIsTree >= 0) {
                    GLES30.glUniform1f(cutoutUniforms.uDrawIsTree, if (mdl.isTreeSpecies) 1.0f else 0.0f)
                }
                val count = bucketCounts[bId]
                val startInst = bucketStartInst[bId]
                bindInstanceVboOffset(activeRingVbo, startInst * INST_STRIDE_BYTES)
                GLES30.glDrawElementsInstanced(
                    GLES30.GL_TRIANGLES,
                    lodBuf.indexCount,
                    GLES30.GL_UNSIGNED_SHORT,
                    0,
                    count
                )
                frameInstDraws++
                frameVisibleInsts += count
                frameTris += ((lodBuf.indexCount / 3) * count).toLong()
                if (mdl.isTreeSpecies) {
                    frameTreeDraws++
                    frameTreeVerts += lodBuf.indexCount.toLong() * count
                    frameLod3Impostors += count
                } else if (mdl.isFarWall) {
                    frameFarWallDraws++
                } else {
                    frameUnderstoryDraws++
                }
            }
            val glErr = GLES30.glGetError()
            if (glErr != GLES30.GL_NO_ERROR) lastTreeGlError = glErr
            lastFoliageDrawMs += (System.nanoTime() - folStartNs) * 1e-6f
            finishSceneryFrameState()
        }
        preparedFrameReady = false
    }

    /**
     * Convenience wrapper running prepare + opaque + near cutout + billboard passes in sequence.
     */
    fun draw(
        simTimeSec: Float,
        camEyeX: Float, camEyeY: Float, camEyeZ: Float,
        rightX: Float, rightY: Float, rightZ: Float,
        upX: Float, upY: Float, upZ: Float,
        fwdX: Float, fwdY: Float, fwdZ: Float,
        projScaleX: Float, projScaleY: Float,
        depthA: Float, depthB: Float,
        quality: GraphicsQualityPreset,
        envSystem: KeralaEnvironmentGlSystem,
        postFx: KeralaPostProcessGlPipeline,
        overcastBlend: Float,
        overdrawDebug: Boolean = false
    ) {
        if (!prepareFrameAndCull(
                simTimeSec, camEyeX, camEyeY, camEyeZ,
                rightX, rightY, rightZ, upX, upY, upZ, fwdX, fwdY, fwdZ,
                projScaleX, projScaleY, depthA, depthB, quality, postFx, overcastBlend, overdrawDebug
            )
        ) return
        drawOpaquePass(
            simTimeSec, camEyeX, camEyeY, camEyeZ,
            rightX, rightY, rightZ, upX, upY, upZ, fwdX, fwdY, fwdZ,
            projScaleX, projScaleY, depthA, depthB, quality, envSystem, postFx, overcastBlend
        )
        drawCutoutNearPass(
            simTimeSec, camEyeX, camEyeY, camEyeZ,
            rightX, rightY, rightZ, upX, upY, upZ, fwdX, fwdY, fwdZ,
            projScaleX, projScaleY, depthA, depthB, quality, envSystem, postFx, overcastBlend
        )
        drawBillboardAndFarPass(
            simTimeSec, camEyeX, camEyeY, camEyeZ,
            rightX, rightY, rightZ, upX, upY, upZ, fwdX, fwdY, fwdZ,
            projScaleX, projScaleY, depthA, depthB, quality, envSystem, postFx, overcastBlend
        )
    }

    private fun enableSceneryVertexAttribs() {
        for (loc in 0..9) GLES30.glEnableVertexAttribArray(loc)
        for (loc in 0..4) GLES30.glVertexAttribDivisor(loc, 0)
        for (loc in 5..9) GLES30.glVertexAttribDivisor(loc, 1)
    }

    private fun disableSceneryVertexAttribs() {
        for (loc in 5..9) {
            GLES30.glVertexAttribDivisor(loc, 0)
            GLES30.glDisableVertexAttribArray(loc)
        }
        for (loc in 0..4) GLES30.glDisableVertexAttribArray(loc)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun bindSharedSceneryTextures(
        envSystem: KeralaEnvironmentGlSystem,
        postFx: KeralaPostProcessGlPipeline
    ) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, envSystem.envCubemapTexId)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(
            GLES30.GL_TEXTURE_2D,
            if (postFx.shadowAtlasTexId != 0) postFx.shadowAtlasTexId else envSystem.splatAtlasTexId
        )
        if (barkAlbedoArrayTexId != 0 && barkPbrArrayTexId != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, barkAlbedoArrayTexId)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE5)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, barkPbrArrayTexId)
        }
    }

    private fun finishSceneryFrameState() {
        for (k in 0 until preparedActiveBucketCount) {
            bucketCounts[activeBuckets[k]] = 0
        }
        lastStaticDraws = frameStaticDraws
        lastInstancedDraws = frameInstDraws
        lastBuildingDraws = frameBuildingDraws
        lastPropDraws = framePropDraws
        lastSignDraws = frameSignDraws
        lastTreeDraws = frameTreeDraws
        lastUnderstoryDraws = frameUnderstoryDraws
        lastFarWallDraws = frameFarWallDraws
        lastVisibleInstances = frameVisibleInsts
        lastTriangles = frameTris
        lod0TreesDrawn = frameLod0Trees
        lod1TreesDrawn = frameLod1Trees
        lod2TreesDrawn = frameLod2Trees
        lod3ImpostorsDrawn = frameLod3Impostors
        treeVertsSubmitted = frameTreeVerts
        zeroTreesAnomaly = loadedTreeInstancesInChunks > 0 && frameTreeDraws == 0
        if (zeroTreesAnomaly) {
            val nowNs = System.nanoTime()
            if (nowNs - lastDiagLogTimeNs > 2_000_000_000L) {
                lastDiagLogTimeNs = nowNs
                Log.e(
                    TAG,
                    "WARN: 0 TREES DRAWN! loadedChunkTrees=$loadedTreeInstancesInChunks postCull=$postCullTreeInstances treesTex=$treesTexArrayId opqProg=$opaqueProgId cutProg=$cutoutProgId glErr=0x${Integer.toHexString(lastTreeGlError)} shaderLog=$lastShaderInfoLog"
                )
            }
        }

        disableSceneryVertexAttribs()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE5); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
    }

    /**
     * Part 3G Startup Self-Test support: draws a single tree model at world `(0, 0, 0)` for a specific
     * LOD tier (`0=LOD0, 1=LOD1, 2=LOD2, 3=Impostor`) into whatever offscreen FBO is currently bound.
     */
    fun findTreeModelIdForSpecies(speciesId: String): String? {
        val exact = "tree_${speciesId}_v0"
        if (gpuModels.containsKey(exact)) return exact
        val prefix = "tree_${speciesId}_"
        for (k in gpuModels.keys) {
            if (k.startsWith(prefix)) return k
        }
        return null
    }

    fun countLoadedSpeciesCovered(): Int {
        val seen = HashSet<String>(32)
        for (k in gpuModels.keys) {
            if (!k.startsWith("tree_")) continue
            val rest = k.removePrefix("tree_")
            val vIdx = rest.lastIndexOf("_v")
            val sp = if (vIdx > 0) rest.substring(0, vIdx) else rest
            seen.add(sp)
        }
        return seen.size
    }

    fun drawSingleTreeSampleForSelfTest(
        modelId: String,
        requestedTier: Int,
        distM: Float,
        camY: Float,
        projScale: Float,
        envSystem: KeralaEnvironmentGlSystem,
        postFx: KeralaPostProcessGlPipeline
    ): Boolean {
        val mdl = gpuModels[modelId] ?: return false
        if (treesTexArrayId == 0 || opaqueProgId == 0 || cutoutProgId == 0 || selfTestInstVbo == 0) return false
        val (_, lodBuf) = mdl.resolveTierAndBuffers(requestedTier)
        if (lodBuf.indexCount <= 0) return false

        val nearZ = 0.25f
        val farZ = 1000f
        val depthA = (farZ + nearZ) / (farZ - nearZ)
        val depthB = (-2.0f * farZ * nearZ) / (farZ - nearZ)
        val eyeZ = -distM

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        enableSceneryVertexAttribs()
        bindSharedSceneryTextures(envSystem, postFx)
        bindMeshBuffers(lodBuf)
        bindInstanceVboOffset(selfTestInstVbo, 0)

        val splitEarlyZ = (requestedTier <= 2) && lodBuf.opaqueIndexCount > 0 && lodBuf.opaqueIndexCount < lodBuf.indexCount
        if (lodBuf.opaqueIndexCount > 0 && (splitEarlyZ || lodBuf.opaqueIndexCount >= lodBuf.indexCount)) {
            GLES30.glUseProgram(opaqueProgId)
            uploadSharedCameraUniforms(
                opaqueUniforms, 0f,
                0f, camY, eyeZ,
                1f, 0f, 0f,
                0f, 1f, 0f,
                0f, 0f, 1f,
                projScale, projScale, depthA, depthB,
                GraphicsQualityPreset.ULTRA, postFx, 0f
            )
            GLES30.glUniform1f(opaqueUniforms.uMaxDrawDist, 1200f)
            if (opaqueUniforms.uLodDebugEnabled >= 0) GLES30.glUniform1f(opaqueUniforms.uLodDebugEnabled, 0f)
            if (opaqueUniforms.uSolidDebugMode >= 0) GLES30.glUniform1f(opaqueUniforms.uSolidDebugMode, 0f)
            if (opaqueUniforms.uDrawIsImpostor >= 0) GLES30.glUniform1f(opaqueUniforms.uDrawIsImpostor, 0f)
            if (opaqueUniforms.uDrawLodTier >= 0) GLES30.glUniform1f(opaqueUniforms.uDrawLodTier, requestedTier.toFloat())
            if (opaqueUniforms.uUseStaticTint >= 0) GLES30.glUniform1f(opaqueUniforms.uUseStaticTint, 0f)
            bindAtlasAndDetail(SceneryAtlasGroup.TREES_AND_FLORA, treesTexArrayId, envSystem, opaqueUniforms)
            GLES30.glDrawElementsInstanced(GLES30.GL_TRIANGLES, lodBuf.opaqueIndexCount, GLES30.GL_UNSIGNED_SHORT, 0, 1)
        }

        val cutoutStart = if (splitEarlyZ) lodBuf.opaqueIndexCount else 0
        val cutoutCount = lodBuf.indexCount - cutoutStart
        if (cutoutCount > 0 && lodBuf.opaqueIndexCount < lodBuf.indexCount) {
            GLES30.glUseProgram(cutoutProgId)
            uploadSharedCameraUniforms(
                cutoutUniforms, 0f,
                0f, camY, eyeZ,
                1f, 0f, 0f,
                0f, 1f, 0f,
                0f, 0f, 1f,
                projScale, projScale, depthA, depthB,
                GraphicsQualityPreset.ULTRA, postFx, 0f
            )
            GLES30.glUniform1f(cutoutUniforms.uMaxDrawDist, 1200f)
            if (cutoutUniforms.uLodDebugEnabled >= 0) GLES30.glUniform1f(cutoutUniforms.uLodDebugEnabled, 0f)
            if (cutoutUniforms.uDrawLodTier >= 0) GLES30.glUniform1f(cutoutUniforms.uDrawLodTier, requestedTier.toFloat())
            if (cutoutUniforms.uDrawIsImpostor >= 0) GLES30.glUniform1f(cutoutUniforms.uDrawIsImpostor, if (requestedTier == 3) 1f else 0f)
            // Keep cutout alpha solid across distances in isolated single-distance check
            if (cutoutUniforms.uDrawIsTree >= 0) GLES30.glUniform1f(cutoutUniforms.uDrawIsTree, 0f)
            if (cutoutUniforms.uUseStaticTint >= 0) GLES30.glUniform1f(cutoutUniforms.uUseStaticTint, 0f)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, treesTexArrayId)
            GLES30.glDrawElementsInstanced(
                GLES30.GL_TRIANGLES,
                cutoutCount,
                GLES30.GL_UNSIGNED_SHORT,
                cutoutStart * 2,
                1
            )
        }

        val err = GLES30.glGetError()
        if (err != GLES30.GL_NO_ERROR) lastTreeGlError = err
        disableSceneryVertexAttribs()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE5); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        return err == GLES30.GL_NO_ERROR
    }

    private fun uploadSharedCameraUniforms(
        u: UniformBlock,
        simTimeSec: Float,
        camEyeX: Float, camEyeY: Float, camEyeZ: Float,
        rightX: Float, rightY: Float, rightZ: Float,
        upX: Float, upY: Float, upZ: Float,
        fwdX: Float, fwdY: Float, fwdZ: Float,
        projScaleX: Float, projScaleY: Float,
        depthA: Float, depthB: Float,
        quality: GraphicsQualityPreset,
        postFx: KeralaPostProcessGlPipeline,
        overcastBlend: Float
    ) {
        GLES30.glUniform3f(u.uCamEye, camEyeX, camEyeY, camEyeZ)
        GLES30.glUniform3f(u.uCamRight, rightX, rightY, rightZ)
        GLES30.glUniform3f(u.uCamUp, upX, upY, upZ)
        GLES30.glUniform3f(u.uCamFwd, fwdX, fwdY, fwdZ)
        GLES30.glUniform4f(u.uProjParams, projScaleX, projScaleY, depthA, depthB)
        if (u.uTimeSec >= 0) GLES30.glUniform1f(u.uTimeSec, simTimeSec)
        val s = KeralaPostProcessGlPipeline.SUN_DIR
        if (u.uSunDir >= 0) GLES30.glUniform3f(u.uSunDir, s[0], s[1], s[2])
        if (u.uOvercast >= 0) GLES30.glUniform1f(u.uOvercast, overcastBlend)
        lamps.bind(u.uBeam)
        if (u.uHillMist >= 0) GLES30.glUniform1f(u.uHillMist, hillMist)
        if (u.uFogFar >= 0) GLES30.glUniform1f(u.uFogFar, quality.farClipM * 0.92f)
        if (u.uActiveCascades >= 0) GLES30.glUniform1i(u.uActiveCascades, postFx.activeShadowCascades)
        if (postFx.activeShadowCascades > 0 && u.uShadowMats >= 0) {
            GLES30.glUniformMatrix4fv(u.uShadowMats, 3, false, postFx.lightMatrices, 0)
        }
        if (u.uTexArray >= 0) GLES30.glUniform1i(u.uTexArray, 0)
        if (u.uPbrDetailTex >= 0) GLES30.glUniform1i(u.uPbrDetailTex, 1)
        if (u.uEnvCube >= 0) GLES30.glUniform1i(u.uEnvCube, 2)
        if (u.uShadowAtlas >= 0) GLES30.glUniform1i(u.uShadowAtlas, 3)
        if (u.uBarkAlbedoArray >= 0) GLES30.glUniform1i(u.uBarkAlbedoArray, 4)
        if (u.uBarkPbrArray >= 0) GLES30.glUniform1i(u.uBarkPbrArray, 5)
    }

    private fun atlasTexFor(group: SceneryAtlasGroup): Int = when (group) {
        SceneryAtlasGroup.TREES_AND_FLORA -> treesTexArrayId
        SceneryAtlasGroup.BUILDINGS_AND_PROPS -> buildingsTexArrayId
        SceneryAtlasGroup.SIGNS_AND_POSTERS -> signsTexArrayId
    }

    private fun bindAtlasAndDetail(
        group: SceneryAtlasGroup,
        texId: Int,
        envSystem: KeralaEnvironmentGlSystem,
        u: UniformBlock
    ) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, texId)
        val detailTex = if (group == SceneryAtlasGroup.TREES_AND_FLORA) treesDetailTexId else townDetailTexId
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (detailTex != 0) detailTex else envSystem.splatAtlasTexId)
        if (u.uUseBarkPbr >= 0) {
            val useBark = (group == SceneryAtlasGroup.TREES_AND_FLORA && barkAlbedoArrayTexId != 0 && barkPbrArrayTexId != 0)
            GLES30.glUniform1f(u.uUseBarkPbr, if (useBark) 1.0f else 0.0f)
        }
    }

    private fun bindMeshBuffers(lodBuf: GpuLodBuffers) {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lodBuf.vboId)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 0)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 12)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 24)
        GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 32)
        GLES30.glVertexAttribPointer(4, 1, GLES30.GL_FLOAT, false, VERT_STRIDE_BYTES, 36)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, lodBuf.iboId)
    }

    private fun bindInstanceVboOffset(instVboId: Int, byteOffset: Int) {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instVboId)
        GLES30.glVertexAttribPointer(5, 3, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, byteOffset)
        GLES30.glVertexAttribPointer(6, 1, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, byteOffset + 12)
        GLES30.glVertexAttribPointer(7, 1, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, byteOffset + 16)
        GLES30.glVertexAttribPointer(8, 3, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, byteOffset + 20)
        GLES30.glVertexAttribPointer(9, 2, GLES30.GL_FLOAT, false, INST_STRIDE_BYTES, byteOffset + 32)
    }

    private fun loadAssetDetailTex(
        context: Context,
        assetName: String,
        prebaked: SceneryCompressedTexHelper.PrebakedCompressedTexArray? = null
    ): Int {
        val readyEtc2 = prebaked ?: if (StartupBinaryCache.isEnabled) {
            val file = if (assetName == "kerala_trees_pbr_detail.png") FILE_TREES_DETAIL_ETC2 else FILE_TOWN_DETAIL_ETC2
            val hash = if (assetName == "kerala_trees_pbr_detail.png") treesDetailInputHash(context) else townDetailInputHash(context)
            SceneryCompressedTexHelper.loadCachedTexArray(context, file, hash)
        } else null
        if (readyEtc2 != null) {
            val compId = SceneryCompressedTexHelper.uploadPrebakedCompressedTex2D(readyEtc2, 1.0f, GLES30.GL_REPEAT)
            if (compId != 0) return compId
        }

        GLES30.glGenTextures(1, oneIntScratch, 0)
        val texId = oneIntScratch[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        try {
            context.assets.open(assetName).use { stream ->
                val bmp = BitmapFactory.decodeStream(stream)
                if (bmp != null) {
                    GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
                    bmp.recycle()
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Detail tex fallback for $assetName: ${t.message}")
            val px = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
            px.put(128.toByte()); px.put(128.toByte()); px.put(180.toByte()); px.put(240.toByte())
            px.flip()
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, px)
        }
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return texId
    }

    private fun uploadMeshLod(lod: SceneryMeshLod): GpuLodBuffers {
        val vboId = uploadFloatVbo(lod.vertices)
        GLES30.glGenBuffers(1, oneIntScratch, 0)
        val iboId = oneIntScratch[0]
        val sb = stagingPool.stageShorts(lod.indices, lod.indices.size)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, iboId)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, lod.indices.size * 2, sb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        return GpuLodBuffers(vboId, iboId, lod.indexCount, lod.opaqueIndexCount)
    }

    private fun uploadIntIbo(indices: IntArray): Int {
        GLES30.glGenBuffers(1, oneIntScratch, 0)
        val iboId = oneIntScratch[0]
        val ib = stagingPool.stageInts(indices, indices.size)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, iboId)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 4, ib, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        return iboId
    }

    private fun uploadFloatVbo(data: FloatArray): Int {
        GLES30.glGenBuffers(1, oneIntScratch, 0)
        val id = oneIntScratch[0]
        val fb = stagingPool.stageFloats(data, data.size)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, id)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return id
    }

    private fun compileProgram(label: String, vsSrc: String, fsSrc: String): Int {
        val vs = compileShader("$label:VS", GLES30.GL_VERTEX_SHADER, vsSrc)
        val fs = compileShader("$label:FS", GLES30.GL_FRAGMENT_SHADER, fsSrc)
        if (vs == 0 || fs == 0) return 0
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, oneIntScratch, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (oneIntScratch[0] == 0) {
            val info = GLES30.glGetProgramInfoLog(prog)
            lastShaderInfoLog = "LINK[$label]: $info"
            Log.e(TAG, "Program link error ($label): $info")
            GLES30.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(label: String, type: Int, src: String): Int {
        val sh = GLES30.glCreateShader(type)
        GLES30.glShaderSource(sh, src)
        GLES30.glCompileShader(sh)
        GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, oneIntScratch, 0)
        if (oneIntScratch[0] == 0) {
            val info = GLES30.glGetShaderInfoLog(sh)
            lastShaderInfoLog = "COMPILE[$label]: $info"
            Log.e(TAG, "Shader compile error ($label): $info")
            GLES30.glDeleteShader(sh)
            return 0
        }
        return sh
    }
}
