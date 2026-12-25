package com.bharatbussim.game.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import androidx.core.content.res.ResourcesCompat
import com.bharatbussim.game.R
import com.bharatbussim.game.scenery.GlShaderProgramCache
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.scenery.CoachLights
import com.bharatbussim.game.model.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Mobile-friendly OpenGL ES 3.0 renderer for the global data-driven DirectionBoardSystem.
 *
 * Rendering architecture:
 * 1. **Instanced Steel Pillars & Mounting Beams (`glDrawElementsInstanced`)**:
 *    One low-poly 8-sided cylindrical galvanized pillar + square anchor plinth mesh renders
 *    every visible board's 2 pillars across Type A, Type B, and Type C in 1 instanced draw call.
 * 2. **Single-Sided Board Cabinets (Batched Blank Brushed Metal Back + Edges)**:
 *    Renders the blank galvanized metal back plate and aluminum frame edges of every visible board
 *    in 1 batched draw call (zero text on the back face).
 * 3. **Crisp High-Res Shared Front Face Textures**:
 *    Deduplicated by `textureKey` so identical boards share 1 GPU texture with mipmaps
 *    (`GL_LINEAR_MIPMAP_LINEAR`) and hardware anisotropic filtering. Uses bundled Malayalam
 *    (`R.font.noto_sans_malayalam`) + bold English (`R.font.plus_jakarta_sans`) fonts, rounded
 *    white borders, crisp arrows, and subtle retro-reflective sheen on the highway green.
 *    Strict single-sided backface culling ensures text is ONLY visible to oncoming traffic.
 */
internal class DirectionBoardGlRenderer(private val lamps: CoachLights = CoachLights()) {
    var hillMist = 0f

    companion object {
        private const val DRAW_DIST_M = 460f
        private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE
        private const val MAX_VISIBLE_BOARDS = 256
        private const val MAX_PILLAR_INSTANCES = MAX_VISIBLE_BOARDS * 8 // 2 pillars + 4 rear brackets + gantry beams

        // Highway green (#007B55) matching authentic Kerala NH/PWD boards & reference images
        private const val HIGHWAY_GREEN_HEX = 0xFF007B55.toInt()
        private const val HIGHWAY_GREEN_DARK_HEX = 0xFF006948.toInt()

        private const val PILLAR_SIDES = 8

        // ---- Shader 1: Instanced Galvanized Steel Pillars & Plinths ----
        private const val PILLAR_INSTANCED_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in float aTint;
            // Per-instance transform:
            // aInstBase = (worldX, worldBaseY, worldZ, radiusM)
            // aInstAxis = (dirX, dirY, dirZ, lengthM)
            // aInstColor = (r, g, b, baseScale)
            layout(location = 3) in vec4 aInstBase;
            layout(location = 4) in vec4 aInstAxis;
            layout(location = 5) in vec4 aInstColor;

            uniform vec3 uCamEye;
            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamFwd;
            uniform float uProjScaleX;
            uniform float uProjScaleY;
            uniform float uDepthA;
            uniform float uDepthB;

            out vec3 vNormal;
            out vec3 vColor;
            out vec3 vWorldPos;
            out float vCamDist;

            void main() {
                vec3 axis = aInstAxis.xyz;
                float len = aInstAxis.w;
                float rad = aInstBase.w;
                vec3 refUp = abs(axis.y) < 0.92 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
                vec3 uBasis = normalize(cross(refUp, axis));
                vec3 vBasis = cross(axis, uBasis);

                float localRad = rad * (aTint < 0.5 ? aInstColor.w : 1.0);
                vec3 worldPos = aInstBase.xyz
                    + uBasis * (aPos.x * localRad)
                    + vBasis * (aPos.z * localRad)
                    + axis * (aPos.y * len);

                vec3 worldN = normalize(
                    uBasis * aNormal.x
                    + vBasis * aNormal.z
                    + axis * aNormal.y
                );

                vec3 rel = worldPos - uCamEye;
                float cx = dot(rel, uCamRight);
                float cy = dot(rel, uCamUp);
                float cz = dot(rel, uCamFwd);

                vNormal = worldN;
                vColor = aInstColor.rgb * mix(0.66, 1.0, aTint);
                vWorldPos = worldPos;
                vCamDist = max(cz, 0.0);

                gl_Position = vec4(
                    cx * uProjScaleX,
                    cy * uProjScaleY,
                    uDepthA * cz + uDepthB,
                    cz
                );
            }
        """

        private const val PILLAR_INSTANCED_FS = """#version 300 es
            precision mediump float;
            in vec3 vNormal;
            in vec3 vColor;
            in highp vec3 vWorldPos;
            in float vCamDist;

            uniform highp vec3 uCamEye;
            uniform float uOvercast;
            ${CoachLights.MIST}

            out vec4 fragColor;

            void main() {
                vec3 N = normalize(vNormal);
                vec3 L = normalize(vec3(0.42, 0.84, 0.34));
                vec3 V = normalize(uCamEye - vWorldPos);
                vec3 H = normalize(L + V);

                float ndl = max(dot(N, L), 0.0);
                float hemi = N.y * 0.5 + 0.5;
                vec3 amb = mix(vec3(0.24, 0.27, 0.25), vec3(0.46, 0.52, 0.58), hemi);
                float spec = pow(max(dot(N, H), 0.0), 36.0) * 0.42 * (1.0 - uOvercast * 0.55);

                vec3 col = vColor * (amb + ndl * 0.72 * (1.0 - uOvercast * 0.30)) + vec3(spec);

                float fogF = clamp((vCamDist - 120.0) / 360.0, 0.0, 0.78);
                vec3 fogCol = mix(vec3(0.58, 0.72, 0.84), vec3(0.48, 0.55, 0.59), uOvercast);
                fogF = max(fogF, cloudOpacity(vCamDist));
                col = mix(col, mix(fogCol, vec3(.715,.76,.785),uHillMist), fogF);

                fragColor = vec4(col, 1.0);
            }
        """

        // ---- Shader 2: Blank Galvanized Metal Back & Cabinet Edges ----
        private const val METAL_BACK_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in vec3 aColor;

            uniform vec3 uCamEye;
            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamFwd;
            uniform float uProjScaleX;
            uniform float uProjScaleY;
            uniform float uDepthA;
            uniform float uDepthB;

            out vec3 vNormal;
            out vec3 vColor;
            out vec3 vWorldPos;
            out float vCamDist;

            void main() {
                vec3 rel = aPos - uCamEye;
                float cx = dot(rel, uCamRight);
                float cy = dot(rel, uCamUp);
                float cz = dot(rel, uCamFwd);

                vNormal = aNormal;
                vColor = aColor;
                vWorldPos = aPos;
                vCamDist = max(cz, 0.0);

                gl_Position = vec4(
                    cx * uProjScaleX,
                    cy * uProjScaleY,
                    uDepthA * cz + uDepthB,
                    cz
                );
            }
        """

        private const val METAL_BACK_FS = """#version 300 es
            precision mediump float;
            in vec3 vNormal;
            in vec3 vColor;
            in highp vec3 vWorldPos;
            in float vCamDist;

            uniform highp vec3 uCamEye;
            uniform float uOvercast;
            ${CoachLights.MIST}

            out vec4 fragColor;

            void main() {
                vec3 N = normalize(vNormal);
                vec3 L = normalize(vec3(0.42, 0.84, 0.34));
                vec3 V = normalize(uCamEye - vWorldPos);
                vec3 H = normalize(L + V);

                // Subtle brushed galvanized grain on the blank metal back
                float grain = sin(vWorldPos.y * 42.0) * 0.02 + sin((vWorldPos.x + vWorldPos.z) * 18.0) * 0.015;
                float ndl = max(dot(N, L), 0.0);
                float hemi = N.y * 0.5 + 0.5;
                vec3 amb = mix(vec3(0.28, 0.30, 0.31), vec3(0.50, 0.55, 0.60), hemi);
                float spec = pow(max(dot(N, H), 0.0), 28.0) * 0.38 * (1.0 - uOvercast * 0.5);

                vec3 col = (vColor + vec3(grain)) * (amb + ndl * 0.68 * (1.0 - uOvercast * 0.25)) + vec3(spec);

                float fogF = clamp((vCamDist - 120.0) / 360.0, 0.0, 0.78);
                vec3 fogCol = mix(vec3(0.58, 0.72, 0.84), vec3(0.48, 0.55, 0.59), uOvercast);
                fogF = max(fogF, cloudOpacity(vCamDist));
                col = mix(col, mix(fogCol, vec3(.715,.76,.785),uHillMist), fogF);

                fragColor = vec4(col, 1.0);
            }
        """

        // ---- Shader 3: Single-Sided Front Face with Reflective Highway Green Sheen ----
        private const val BOARD_FRONT_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec2 aUv;
            layout(location = 2) in vec3 aNormal;

            uniform vec3 uCamEye;
            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamFwd;
            uniform float uProjScaleX;
            uniform float uProjScaleY;
            uniform float uDepthA;
            uniform float uDepthB;

            out vec2 vUv;
            out vec3 vNormal;
            out vec3 vWorldPos;
            out float vCamDist;

            void main() {
                vec3 rel = aPos - uCamEye;
                float cx = dot(rel, uCamRight);
                float cy = dot(rel, uCamUp);
                float cz = dot(rel, uCamFwd);

                vUv = aUv;
                vNormal = aNormal;
                vWorldPos = aPos;
                vCamDist = max(cz, 0.0);

                gl_Position = vec4(
                    cx * uProjScaleX,
                    cy * uProjScaleY,
                    uDepthA * cz + uDepthB,
                    cz
                );
            }
        """

        private const val BOARD_FRONT_FS = """#version 300 es
            precision mediump float;
            in vec2 vUv;
            in vec3 vNormal;
            in highp vec3 vWorldPos;
            in float vCamDist;

            uniform sampler2D uBoardTex;
            uniform highp vec3 uCamEye;
            uniform float uOvercast;
            ${CoachLights.MIST}
            ${CoachLights.BEAM}

            out vec4 fragColor;

            void main() {
                vec4 tex = texture(uBoardTex, vUv);
                vec3 N = normalize(vNormal);
                vec3 L = normalize(vec3(0.42, 0.84, 0.34));
                vec3 V = normalize(uCamEye - vWorldPos);
                vec3 H = normalize(L + V);

                // Differentiate crisp white text/border from reflective highway green sheeting
                float minRgb = min(tex.r, min(tex.g, tex.b));
                float whiteMask = smoothstep(0.52, 0.82, minRgb);

                // Retro-reflective highway board stays bright & readable even when backlit
                float ndl = max(dot(N, L), 0.0);
                float retroHeadlight = pow(max(dot(N, V), 0.0), 3.0)
                    * (.08 + headlamp(vWorldPos) * (.45 + .65 * whiteMask));
                float lit = 0.68 + ndl * 0.36 * (1.0 - uOvercast * 0.22) + retroHeadlight;

                // Subtle specular sheen + Fresnel glaze on the reflective green vinyl sheeting
                float spec = pow(max(dot(N, H), 0.0), 26.0) * 0.24 * (1.0 - uOvercast * 0.45);
                float fresnel = pow(1.0 - max(dot(N, V), 0.0), 3.0) * 0.10;
                vec3 greenSheen = vec3(0.18, 0.42, 0.32) * (spec + fresnel) * (1.0 - whiteMask);
                vec3 whiteSheen = vec3(0.10) * spec * whiteMask;

                vec3 col = tex.rgb * lit + greenSheen + whiteSheen;

                // Keep text readable at mid-range by delaying haze slightly
                float fogF = clamp((vCamDist - 150.0) / 360.0, 0.0, 0.72);
                vec3 fogCol = mix(vec3(0.58, 0.72, 0.84), vec3(0.48, 0.55, 0.59), uOvercast);
                fogF = max(fogF, cloudOpacity(vCamDist));
                col = mix(col, mix(fogCol, vec3(.715,.76,.785),uHillMist), fogF);

                fragColor = vec4(col, 1.0);
            }
        """
    }

    // ---- GPU Programs & Uniform Locations ----
    private var pillarProg = 0
    private var metalBackProg = 0
    private var frontProg = 0

    private var pCamEye = -1; private var pCamRight = -1; private var pCamUp = -1; private var pCamFwd = -1
    private var pProjX = -1; private var pProjY = -1; private var pDepthA = -1; private var pDepthB = -1
    private var pHillMist = -1
    private var pOvercast = -1

    private var mCamEye = -1; private var mCamRight = -1; private var mCamUp = -1; private var mCamFwd = -1
    private var mProjX = -1; private var mProjY = -1; private var mDepthA = -1; private var mDepthB = -1
    private var mHillMist = -1
    private var mOvercast = -1

    private var fCamEye = -1; private var fCamRight = -1; private var fCamUp = -1; private var fCamFwd = -1
    private var fProjX = -1; private var fProjY = -1; private var fDepthA = -1; private var fDepthB = -1
    private var fBeam = -1
    private var fHillMist = -1
    private var fOvercast = -1; private var fTex = -1

    // ---- Shared Mesh & Streaming VBOs ----
    private var pillarMeshVbo = 0
    private var pillarMeshIbo = 0
    private var pillarIndexCount = 0
    private var pillarInstanceVbo = 0
    private var metalBackVbo = 0
    private var frontQuadVbo = 0

    private var maxAnisotropy = 1f
    private var glInitialized = false

    // ---- Board Data & Shared Texture Registry ----
    private var boards: List<DirectionBoardSpec> = emptyList()
    private var builtForRoadCount = -1
    private val textureMap = HashMap<String, Int>(64)
    private var malayalamTypeface: Typeface = Typeface.DEFAULT_BOLD
    private var englishTypeface: Typeface = Typeface.DEFAULT_BOLD
    private var appContext: Context? = null

    // ---- Zero-Allocation Per-Frame Scratch Buffers ----
    private val visibleBoards = ArrayList<DirectionBoardSpec>(MAX_VISIBLE_BOARDS)
    private val visibleFrontByTex = LinkedHashMap<Int, ArrayList<DirectionBoardSpec>>(64)
    private val batchPool = ArrayList<ArrayList<DirectionBoardSpec>>(64)

    // 12 floats per pillar instance (vec4 base, vec4 axis, vec4 color)
    private val pillarInstFloats = FloatArray(MAX_PILLAR_INSTANCES * 12)
    private val pillarInstBuf: FloatBuffer = ByteBuffer.allocateDirect(pillarInstFloats.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    // 30 vertices (10 triangles) per board backing cabinet (back + 4 cabinet edges), 9 floats/vert
    private val metalBackFloats = FloatArray(MAX_VISIBLE_BOARDS * 30 * 9)
    private val metalBackBuf: FloatBuffer = ByteBuffer.allocateDirect(metalBackFloats.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    // 6 vertices (2 triangles) per board front quad, 8 floats/vert (pos3, uv2, norm3)
    private val frontQuadFloats = FloatArray(MAX_VISIBLE_BOARDS * 6 * 8)
    private val frontQuadBuf: FloatBuffer = ByteBuffer.allocateDirect(frontQuadFloats.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    var lastDrawCalls = 0
        private set
    var lastTriangles = 0
        private set

    fun resetGpuHandles() {
        pillarProg = 0
        metalBackProg = 0
        frontProg = 0
        pillarMeshVbo = 0
        pillarMeshIbo = 0
        pillarIndexCount = 0
        pillarInstanceVbo = 0
        metalBackVbo = 0
        frontQuadVbo = 0
        textureMap.clear()
        glInitialized = false
    }

    fun initGl(maxSupportedAnisotropy: Float) {
        maxAnisotropy = maxSupportedAnisotropy.coerceAtLeast(1f)
        val progs = GlShaderProgramCache.getOrCompileBatch(
            listOf(
                GlShaderProgramCache.ShaderSpec("dir_board_pillar_inst", PILLAR_INSTANCED_VS, PILLAR_INSTANCED_FS),
                GlShaderProgramCache.ShaderSpec("dir_board_metal_back", METAL_BACK_VS, METAL_BACK_FS),
                GlShaderProgramCache.ShaderSpec("dir_board_front_face", BOARD_FRONT_VS, BOARD_FRONT_FS)
            )
        )
        pillarProg = progs[0]
        metalBackProg = progs[1]
        frontProg = progs[2]

        pCamEye = GLES30.glGetUniformLocation(pillarProg, "uCamEye")
        pCamRight = GLES30.glGetUniformLocation(pillarProg, "uCamRight")
        pCamUp = GLES30.glGetUniformLocation(pillarProg, "uCamUp")
        pCamFwd = GLES30.glGetUniformLocation(pillarProg, "uCamFwd")
        pProjX = GLES30.glGetUniformLocation(pillarProg, "uProjScaleX")
        pProjY = GLES30.glGetUniformLocation(pillarProg, "uProjScaleY")
        pDepthA = GLES30.glGetUniformLocation(pillarProg, "uDepthA")
        pDepthB = GLES30.glGetUniformLocation(pillarProg, "uDepthB")
        pHillMist = GLES30.glGetUniformLocation(pillarProg, "uHillMist")
        pOvercast = GLES30.glGetUniformLocation(pillarProg, "uOvercast")

        mCamEye = GLES30.glGetUniformLocation(metalBackProg, "uCamEye")
        mCamRight = GLES30.glGetUniformLocation(metalBackProg, "uCamRight")
        mCamUp = GLES30.glGetUniformLocation(metalBackProg, "uCamUp")
        mCamFwd = GLES30.glGetUniformLocation(metalBackProg, "uCamFwd")
        mProjX = GLES30.glGetUniformLocation(metalBackProg, "uProjScaleX")
        mProjY = GLES30.glGetUniformLocation(metalBackProg, "uProjScaleY")
        mDepthA = GLES30.glGetUniformLocation(metalBackProg, "uDepthA")
        mDepthB = GLES30.glGetUniformLocation(metalBackProg, "uDepthB")
        mHillMist = GLES30.glGetUniformLocation(metalBackProg, "uHillMist")
        mOvercast = GLES30.glGetUniformLocation(metalBackProg, "uOvercast")

        fCamEye = GLES30.glGetUniformLocation(frontProg, "uCamEye")
        fCamRight = GLES30.glGetUniformLocation(frontProg, "uCamRight")
        fCamUp = GLES30.glGetUniformLocation(frontProg, "uCamUp")
        fCamFwd = GLES30.glGetUniformLocation(frontProg, "uCamFwd")
        fProjX = GLES30.glGetUniformLocation(frontProg, "uProjScaleX")
        fProjY = GLES30.glGetUniformLocation(frontProg, "uProjScaleY")
        fDepthA = GLES30.glGetUniformLocation(frontProg, "uDepthA")
        fDepthB = GLES30.glGetUniformLocation(frontProg, "uDepthB")
        fBeam = GLES30.glGetUniformLocation(frontProg, "uBeam[0]")
        fHillMist = GLES30.glGetUniformLocation(frontProg, "uHillMist")
        fOvercast = GLES30.glGetUniformLocation(frontProg, "uOvercast")
        fTex = GLES30.glGetUniformLocation(frontProg, "uBoardTex")

        buildSharedPillarUnitMesh()

        val vbos = IntArray(3)
        GLES30.glGenBuffers(3, vbos, 0)
        pillarInstanceVbo = vbos[0]
        metalBackVbo = vbos[1]
        frontQuadVbo = vbos[2]

        glInitialized = pillarProg != 0 && metalBackProg != 0 && frontProg != 0 && pillarMeshVbo != 0
    }

    fun ensureBuilt(context: Context, roads: List<ThrissurOsmRoad>) {
        if (appContext == null) {
            appContext = context.applicationContext
            malayalamTypeface = ResourcesCompat.getFont(context, R.font.noto_sans_malayalam) ?: Typeface.DEFAULT_BOLD
            val jakarta = ResourcesCompat.getFont(context, R.font.plus_jakarta_sans)
            englishTypeface = if (jakarta != null) Typeface.create(jakarta, Typeface.BOLD) else Typeface.DEFAULT_BOLD
        }
        if (builtForRoadCount == roads.size && boards.isNotEmpty()) return
        boards = DirectionBoardSystem.buildAllBoards(roads)
        builtForRoadCount = roads.size
    }

    fun draw(
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float,
        overcastBlend: Float
    ) {
        lastDrawCalls = 0
        lastTriangles = 0
        if (!glInitialized || boards.isEmpty()) return

        visibleBoards.clear()
        val maxDistSq = DRAW_DIST_M * DRAW_DIST_M
        for (i in 0 until boards.size) {
            val b = boards[i]
            val dx = b.centerX - camEye.x
            val dy = b.centerY - camEye.y
            val dz = b.centerZ - camEye.z
            val dSq = dx * dx + dz * dz
            if (dSq > maxDistSq) continue
            val cz = dx * fwd.x + dy * fwd.y + dz * fwd.z
            val margin = b.widthM * 0.65f + 2.0f
            if (cz < -margin) continue
            val cx = dx * right.x + dy * right.y + dz * right.z
            // Generous frustum half-width culling
            if (cz > 4f && kotlin.math.abs(cx) > cz * 1.45f + margin) continue
            visibleBoards.add(b)
            if (visibleBoards.size >= MAX_VISIBLE_BOARDS) break
        }
        if (visibleBoards.isEmpty()) return

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDisable(GLES30.GL_BLEND)

        // 1. Instanced Draw: ALL 2 pillars per board + structural mounting crossbars
        drawInstancedPillars(camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB, overcastBlend)

        // 2. Single Batched Draw: Blank galvanized metal backing panels & aluminum cabinet edges
        drawMetalBackingCabinets(camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB, overcastBlend)

        // 3. Shared-Texture Single-Sided Front Faces (oncoming traffic ONLY)
        drawSingleSidedFrontFaces(camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB, overcastBlend)

        // Clean GL state restore
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    // =========================================================================
    // PASS 1: Instanced Pillars & Crossbars
    // =========================================================================
    private fun drawInstancedPillars(
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float,
        overcastBlend: Float
    ) {
        var instCount = 0
        var off = 0

        fun pushInstance(
            bx: Float, by: Float, bz: Float, radius: Float,
            ax: Float, ay: Float, az: Float, length: Float,
            r: Float, g: Float, b: Float, baseScale: Float
        ) {
            if (instCount >= MAX_PILLAR_INSTANCES) return
            pillarInstFloats[off++] = bx
            pillarInstFloats[off++] = by
            pillarInstFloats[off++] = bz
            pillarInstFloats[off++] = radius
            pillarInstFloats[off++] = ax
            pillarInstFloats[off++] = ay
            pillarInstFloats[off++] = az
            pillarInstFloats[off++] = length
            pillarInstFloats[off++] = r
            pillarInstFloats[off++] = g
            pillarInstFloats[off++] = b
            pillarInstFloats[off++] = baseScale
            instCount++
        }

        for (i in 0 until visibleBoards.size) {
            val b = visibleBoards[i]
            if (!b.emitPillars) continue

            // Socket the uprights below the sloping shoulder behind the parapet.
            val footY = if (b.roadId == "ROAD_GHAT_NH85" || b.roadId.startsWith("ROAD_PALAKKAD_")) b.groundY - 1.6f else b.groundY
            // Galvanized matte grey metal tone
            val pr = 0.64f
            val pg = 0.67f
            val pb = 0.70f

            if (b.type == DirectionBoardType.TYPE_B_GANTRY) {
                // Gantry pillars stand cleanly at the exact clear-strip centerline BEHIND both back-to-back cabinets
                val topY = b.centerY + b.heightM * 0.40f
                val pillarHeight = (topY - footY).coerceAtLeast(3.5f)
                val baseScale = (b.pillarBaseHalfWidthM / b.pillarRadiusM).coerceIn(1.5f, 2.2f)
                val p1x = b.pillar1X
                val p1z = b.pillar1Z
                val p2x = b.pillar2X
                val p2z = b.pillar2Z

                pushInstance(p1x, footY, p1z, b.pillarRadiusM, 0f, 1f, 0f, pillarHeight, pr, pg, pb, baseScale)
                pushInstance(p2x, footY, p2z, b.pillarRadiusM, 0f, 1f, 0f, pillarHeight, pr, pg, pb, baseScale)

                // Top & bottom horizontal steel gantry truss rails tucked cleanly behind the boards
                val dx = p2x - p1x
                val dz = p2z - p1z
                val span = hypot(dx, dz).coerceAtLeast(0.5f)
                val nx = dx / span
                val nz = dz / span
                pushInstance(
                    p1x, b.centerY - b.heightM * 0.30f, p1z, 0.10f,
                    nx, 0f, nz, span,
                    0.58f, 0.61f, 0.64f, 1.0f
                )
                pushInstance(
                    p1x, b.centerY + b.heightM * 0.30f, p1z, 0.10f,
                    nx, 0f, nz, span,
                    0.58f, 0.61f, 0.64f, 1.0f
                )
            } else {
                // Roadside Type A & C: mount slim vertical pillars STRICTLY BEHIND the blank metal back plate
                // so zero pillar ever crosses, overlaps, or peeks through the front sign face!
                val rearGapM = 0.045f
                val backShift = -(b.depthM + b.pillarRadiusM + rearGapM)
                val topY = b.centerY + b.heightM * 0.36f
                val pillarHeight = (topY - footY).coerceAtLeast(1.2f)
                val baseScale = (b.pillarBaseHalfWidthM / b.pillarRadiusM).coerceIn(1.8f, 2.8f)

                val p1x = b.pillar1X + b.faceNormalX * backShift
                val p1z = b.pillar1Z + b.faceNormalZ * backShift
                val p2x = b.pillar2X + b.faceNormalX * backShift
                val p2z = b.pillar2Z + b.faceNormalZ * backShift

                // Perfectly vertical grey metal pillars with compact ground base plate
                pushInstance(p1x, footY, p1z, b.pillarRadiusM, 0f, 1f, 0f, pillarHeight, pr, pg, pb, baseScale)
                pushInstance(p2x, footY, p2z, b.pillarRadiusM, 0f, 1f, 0f, pillarHeight, pr, pg, pb, baseScale)

                // Clean rear mounting brackets connecting each rear pillar forward to the metal back plate (-depthM)
                val bracketLen = b.pillarRadiusM + rearGapM + 0.01f
                val bRadius = 0.026f
                val lowerBrY = b.centerY - b.heightM * 0.24f
                val upperBrY = b.centerY + b.heightM * 0.24f
                pushInstance(p1x, lowerBrY, p1z, bRadius, b.faceNormalX, 0f, b.faceNormalZ, bracketLen, 0.54f, 0.57f, 0.60f, 1.0f)
                pushInstance(p1x, upperBrY, p1z, bRadius, b.faceNormalX, 0f, b.faceNormalZ, bracketLen, 0.54f, 0.57f, 0.60f, 1.0f)
                pushInstance(p2x, lowerBrY, p2z, bRadius, b.faceNormalX, 0f, b.faceNormalZ, bracketLen, 0.54f, 0.57f, 0.60f, 1.0f)
                pushInstance(p2x, upperBrY, p2z, bRadius, b.faceNormalX, 0f, b.faceNormalZ, bracketLen, 0.54f, 0.57f, 0.60f, 1.0f)
            }
        }
        if (instCount == 0) return

        pillarInstBuf.clear()
        pillarInstBuf.put(pillarInstFloats, 0, off)
        pillarInstBuf.flip()

        GLES30.glUseProgram(pillarProg)
        GLES30.glUniform3f(pCamEye, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform3f(pCamRight, right.x, right.y, right.z)
        GLES30.glUniform3f(pCamUp, up.x, up.y, up.z)
        GLES30.glUniform3f(pCamFwd, fwd.x, fwd.y, fwd.z)
        GLES30.glUniform1f(pProjX, projScaleX)
        GLES30.glUniform1f(pProjY, projScaleY)
        GLES30.glUniform1f(pDepthA, depthA)
        GLES30.glUniform1f(pDepthB, depthB)
        GLES30.glUniform1f(pHillMist, hillMist)
        GLES30.glUniform1f(pOvercast, overcastBlend)

        GLES30.glDisable(GLES30.GL_CULL_FACE)

        // Static cylinder + plinth geometry
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, pillarMeshVbo)
        val meshStride = 7 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, meshStride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, meshStride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, meshStride, 6 * 4)

        // Per-instance buffer
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, pillarInstanceVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, off * 4, pillarInstBuf, GLES30.GL_STREAM_DRAW)
        val instStride = 12 * 4
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, instStride, 0)
        GLES30.glVertexAttribDivisor(3, 1)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, instStride, 4 * 4)
        GLES30.glVertexAttribDivisor(4, 1)
        GLES30.glEnableVertexAttribArray(5)
        GLES30.glVertexAttribPointer(5, 4, GLES30.GL_FLOAT, false, instStride, 8 * 4)
        GLES30.glVertexAttribDivisor(5, 1)

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, pillarMeshIbo)
        GLES30.glDrawElementsInstanced(
            GLES30.GL_TRIANGLES,
            pillarIndexCount,
            GLES30.GL_UNSIGNED_SHORT,
            0,
            instCount
        )

        // Reset divisors immediately so no other renderer pass is affected
        GLES30.glVertexAttribDivisor(3, 0)
        GLES30.glVertexAttribDivisor(4, 0)
        GLES30.glVertexAttribDivisor(5, 0)
        for (loc in 0..5) GLES30.glDisableVertexAttribArray(loc)

        lastDrawCalls += 1
        lastTriangles += (pillarIndexCount / 3) * instCount
    }

    // =========================================================================
    // PASS 2: Blank Galvanized Metal Back Face & Extruded Aluminum Frame
    // =========================================================================
    private fun drawMetalBackingCabinets(
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float,
        overcastBlend: Float
    ) {
        var off = 0

        fun emitVert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, r: Float, g: Float, b: Float) {
            metalBackFloats[off++] = x
            metalBackFloats[off++] = y
            metalBackFloats[off++] = z
            metalBackFloats[off++] = nx
            metalBackFloats[off++] = ny
            metalBackFloats[off++] = nz
            metalBackFloats[off++] = r
            metalBackFloats[off++] = g
            metalBackFloats[off++] = b
        }

        fun emitQuad(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float
        ) {
            emitVert(x0, y0, z0, nx, ny, nz, r, g, b)
            emitVert(x1, y1, z1, nx, ny, nz, r, g, b)
            emitVert(x2, y2, z2, nx, ny, nz, r, g, b)
            emitVert(x0, y0, z0, nx, ny, nz, r, g, b)
            emitVert(x2, y2, z2, nx, ny, nz, r, g, b)
            emitVert(x3, y3, z3, nx, ny, nz, r, g, b)
        }

        for (i in 0 until visibleBoards.size) {
            val b = visibleBoards[i]
            val hw = b.widthM * 0.5f
            val hh = b.heightM * 0.5f
            val rx = b.boardRightX * hw
            val rz = b.boardRightZ * hw
            val bx = -b.faceNormalX * b.depthM
            val bz = -b.faceNormalZ * b.depthM

            val fblX = b.centerX - rx; val fblY = b.centerY - hh; val fblZ = b.centerZ - rz
            val fbrX = b.centerX + rx; val fbrY = b.centerY - hh; val fbrZ = b.centerZ + rz
            val ftrX = b.centerX + rx; val ftrY = b.centerY + hh; val ftrZ = b.centerZ + rz
            val ftlX = b.centerX - rx; val ftlY = b.centerY + hh; val ftlZ = b.centerZ - rz

            val bblX = fblX + bx; val bblZ = fblZ + bz
            val bbrX = fbrX + bx; val bbrZ = fbrZ + bz
            val btrX = ftrX + bx; val btrZ = ftrZ + bz
            val btlX = ftlX + bx; val btlZ = ftlZ + bz

            // Back plate: blank matte brushed aluminum/galvanized sheet (strictly no text)
            emitQuad(
                bbrX, fbrY, bbrZ,
                bblX, fblY, bblZ,
                btlX, ftlY, btlZ,
                btrX, ftrY, btrZ,
                -b.faceNormalX, 0f, -b.faceNormalZ,
                0.70f, 0.72f, 0.74f
            )
            // Top rim
            emitQuad(
                ftlX, ftlY, ftlZ,
                ftrX, ftrY, ftrZ,
                btrX, ftrY, btrZ,
                btlX, ftlY, btlZ,
                0f, 1f, 0f,
                0.76f, 0.78f, 0.80f
            )
            // Bottom rim
            emitQuad(
                bblX, fblY, bblZ,
                bbrX, fbrY, bbrZ,
                fbrX, fbrY, fbrZ,
                fblX, fblY, fblZ,
                0f, -1f, 0f,
                0.56f, 0.58f, 0.60f
            )
            // Left rim
            emitQuad(
                bblX, fblY, bblZ,
                fblX, fblY, fblZ,
                ftlX, ftlY, ftlZ,
                btlX, ftlY, btlZ,
                -b.boardRightX, 0f, -b.boardRightZ,
                0.68f, 0.70f, 0.72f
            )
            // Right rim
            emitQuad(
                fbrX, fbrY, fbrZ,
                bbrX, fbrY, bbrZ,
                btrX, ftrY, btrZ,
                ftrX, ftrY, ftrZ,
                b.boardRightX, 0f, b.boardRightZ,
                0.68f, 0.70f, 0.72f
            )
        }
        val vertCount = off / 9
        if (vertCount == 0) return

        metalBackBuf.clear()
        metalBackBuf.put(metalBackFloats, 0, off)
        metalBackBuf.flip()

        GLES30.glUseProgram(metalBackProg)
        GLES30.glUniform3f(mCamEye, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform3f(mCamRight, right.x, right.y, right.z)
        GLES30.glUniform3f(mCamUp, up.x, up.y, up.z)
        GLES30.glUniform3f(mCamFwd, fwd.x, fwd.y, fwd.z)
        GLES30.glUniform1f(mProjX, projScaleX)
        GLES30.glUniform1f(mProjY, projScaleY)
        GLES30.glUniform1f(mDepthA, depthA)
        GLES30.glUniform1f(mDepthB, depthB)
        GLES30.glUniform1f(mHillMist, hillMist)
        GLES30.glUniform1f(mOvercast, overcastBlend)

        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, metalBackVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, off * 4, metalBackBuf, GLES30.GL_STREAM_DRAW)

        val stride = 9 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, stride, 6 * 4)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertCount)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)

        lastDrawCalls += 1
        lastTriangles += vertCount / 3
    }

    // =========================================================================
    // PASS 3: Single-Sided Front Faces Grouped by Shared Texture
    // =========================================================================
    private fun drawSingleSidedFrontFaces(
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float,
        overcastBlend: Float
    ) {
        // Recycle batch lists without allocating
        for (list in visibleFrontByTex.values) {
            list.clear()
            batchPool.add(list)
        }
        visibleFrontByTex.clear()

        for (i in 0 until visibleBoards.size) {
            val b = visibleBoards[i]
            // Strict single-sided check: only render text face when camera is on the front side
            val toCamX = camEye.x - b.centerX
            val toCamZ = camEye.z - b.centerZ
            if (toCamX * b.faceNormalX + toCamZ * b.faceNormalZ <= -0.05f) continue

            val texId = getOrCreateSharedTexture(b)
            if (texId == 0) continue

            val batch = visibleFrontByTex.getOrPut(texId) {
                if (batchPool.isNotEmpty()) batchPool.removeAt(batchPool.size - 1) else ArrayList(4)
            }
            batch.add(b)
        }
        if (visibleFrontByTex.isEmpty()) return

        GLES30.glUseProgram(frontProg)
        GLES30.glUniform3f(fCamEye, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform3f(fCamRight, right.x, right.y, right.z)
        GLES30.glUniform3f(fCamUp, up.x, up.y, up.z)
        GLES30.glUniform3f(fCamFwd, fwd.x, fwd.y, fwd.z)
        GLES30.glUniform1f(fProjX, projScaleX)
        GLES30.glUniform1f(fProjY, projScaleY)
        GLES30.glUniform1f(fDepthA, depthA)
        GLES30.glUniform1f(fDepthB, depthB)
        lamps.bind(fBeam)
        GLES30.glUniform1f(fHillMist, hillMist)
        GLES30.glUniform1f(fOvercast, overcastBlend)
        GLES30.glUniform1i(fTex, 0)

        // Hardware backface culling reinforces single-sided text face
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glFrontFace(GLES30.GL_CCW)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, frontQuadVbo)

        // Pack all visible front quads in one buffer upload, then draw per shared texture range
        var floatOff = 0
        val drawTexIds = IntArray(visibleFrontByTex.size)
        val drawFirstVerts = IntArray(visibleFrontByTex.size)
        val drawVertCounts = IntArray(visibleFrontByTex.size)
        var groupIdx = 0

        for ((texId, list) in visibleFrontByTex) {
            val firstVert = floatOff / 8
            for (j in 0 until list.size) {
                val b = list[j]
                val hw = b.widthM * 0.5f
                val hh = b.heightM * 0.5f
                val rx = b.boardRightX * hw
                val rz = b.boardRightZ * hw
                // Offset front face 0.008m forward of cabinet rim to prevent any Z-fighting
                val epsX = b.faceNormalX * 0.008f
                val epsZ = b.faceNormalZ * 0.008f

                val blX = b.centerX - rx + epsX; val blY = b.centerY - hh; val blZ = b.centerZ - rz + epsZ
                val brX = b.centerX + rx + epsX; val brY = b.centerY - hh; val brZ = b.centerZ + rz + epsZ
                val trX = b.centerX + rx + epsX; val trY = b.centerY + hh; val trZ = b.centerZ + rz + epsZ
                val tlX = b.centerX - rx + epsX; val tlY = b.centerY + hh; val tlZ = b.centerZ - rz + epsZ
                val nx = b.faceNormalX; val nz = b.faceNormalZ

                // CCW winding from oncoming driver's view: (BL, BR, TR) and (BL, TR, TL)
                // Bitmap top-left = (u=0, v=0) -> TL; bottom-right = (u=1, v=1) -> BR
                floatOff = writeFrontVert(floatOff, blX, blY, blZ, 0f, 1f, nx, 0f, nz)
                floatOff = writeFrontVert(floatOff, brX, brY, brZ, 1f, 1f, nx, 0f, nz)
                floatOff = writeFrontVert(floatOff, trX, trY, trZ, 1f, 0f, nx, 0f, nz)

                floatOff = writeFrontVert(floatOff, blX, blY, blZ, 0f, 1f, nx, 0f, nz)
                floatOff = writeFrontVert(floatOff, trX, trY, trZ, 1f, 0f, nx, 0f, nz)
                floatOff = writeFrontVert(floatOff, tlX, tlY, tlZ, 0f, 0f, nx, 0f, nz)
            }
            val vertCount = (floatOff / 8) - firstVert
            drawTexIds[groupIdx] = texId
            drawFirstVerts[groupIdx] = firstVert
            drawVertCounts[groupIdx] = vertCount
            groupIdx++
        }

        if (floatOff == 0) return

        frontQuadBuf.clear()
        frontQuadBuf.put(frontQuadFloats, 0, floatOff)
        frontQuadBuf.flip()
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, floatOff * 4, frontQuadBuf, GLES30.GL_STREAM_DRAW)

        val stride = 8 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, stride, 5 * 4)

        for (g in 0 until groupIdx) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, drawTexIds[g])
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, drawFirstVerts[g], drawVertCounts[g])
            lastDrawCalls += 1
            lastTriangles += drawVertCounts[g] / 3
        }

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
    }

    private fun writeFrontVert(
        off: Int,
        x: Float, y: Float, z: Float,
        u: Float, v: Float,
        nx: Float, ny: Float, nz: Float
    ): Int {
        var o = off
        frontQuadFloats[o++] = x
        frontQuadFloats[o++] = y
        frontQuadFloats[o++] = z
        frontQuadFloats[o++] = u
        frontQuadFloats[o++] = v
        frontQuadFloats[o++] = nx
        frontQuadFloats[o++] = ny
        frontQuadFloats[o++] = nz
        return o
    }

    // =========================================================================
    // Shared Low-Poly Pillar Mesh Builder (8-sided shaft + square base plinth)
    // =========================================================================
    private fun buildSharedPillarUnitMesh() {
        val verts = ArrayList<Float>(120 * 7)
        val indices = ArrayList<Short>(180)

        fun addVert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, tint: Float): Short {
            val idx = (verts.size / 7).toShort()
            verts.add(x); verts.add(y); verts.add(z)
            verts.add(nx); verts.add(ny); verts.add(nz)
            verts.add(tint)
            return idx
        }

        // 1. Cylindrical galvanized steel shaft: y in [0.0, 1.0], radius = 1.0, tint = 1.0
        val shaftBaseStart = (verts.size / 7)
        for (i in 0 until PILLAR_SIDES) {
            val a = (2.0 * PI * i / PILLAR_SIDES).toFloat()
            val cx = cos(a)
            val cz = sin(a)
            addVert(cx, 0f, cz, cx, 0f, cz, 1.0f)
            addVert(cx, 1f, cz, cx, 0f, cz, 1.0f)
        }
        for (i in 0 until PILLAR_SIDES) {
            val next = (i + 1) % PILLAR_SIDES
            val b0 = (shaftBaseStart + i * 2).toShort()
            val t0 = (shaftBaseStart + i * 2 + 1).toShort()
            val b1 = (shaftBaseStart + next * 2).toShort()
            val t1 = (shaftBaseStart + next * 2 + 1).toShort()
            indices.add(b0); indices.add(b1); indices.add(t1)
            indices.add(b0); indices.add(t1); indices.add(t0)
        }

        // Top cap
        val topCenter = addVert(0f, 1f, 0f, 0f, 1f, 0f, 1.0f)
        for (i in 0 until PILLAR_SIDES) {
            val next = (i + 1) % PILLAR_SIDES
            val t0 = (shaftBaseStart + i * 2 + 1).toShort()
            val t1 = (shaftBaseStart + next * 2 + 1).toShort()
            indices.add(topCenter); indices.add(t0); indices.add(t1)
        }

        // 2. Square concrete/steel anchor plinth at base: y in [0.0, 0.06], radius scaled by baseScale, tint = 0.0
        val pyTop = 0.06f
        val corners = arrayOf(
            floatArrayOf(-1f, -1f),
            floatArrayOf(1f, -1f),
            floatArrayOf(1f, 1f),
            floatArrayOf(-1f, 1f)
        )
        val normals = arrayOf(
            floatArrayOf(0f, -1f),
            floatArrayOf(1f, 0f),
            floatArrayOf(0f, 1f),
            floatArrayOf(-1f, 0f)
        )
        for (s in 0 until 4) {
            val c0 = corners[s]
            val c1 = corners[(s + 1) % 4]
            val n = normals[s]
            val v0 = addVert(c0[0], 0f, c0[1], n[0], 0f, n[1], 0.0f)
            val v1 = addVert(c1[0], 0f, c1[1], n[0], 0f, n[1], 0.0f)
            val v2 = addVert(c1[0], pyTop, c1[1], n[0], 0f, n[1], 0.0f)
            val v3 = addVert(c0[0], pyTop, c0[1], n[0], 0f, n[1], 0.0f)
            indices.add(v0); indices.add(v1); indices.add(v2)
            indices.add(v0); indices.add(v2); indices.add(v3)
        }
        // Plinth top face
        val pt0 = addVert(-1f, pyTop, -1f, 0f, 1f, 0f, 0.0f)
        val pt1 = addVert(1f, pyTop, -1f, 0f, 1f, 0f, 0.0f)
        val pt2 = addVert(1f, pyTop, 1f, 0f, 1f, 0f, 0.0f)
        val pt3 = addVert(-1f, pyTop, 1f, 0f, 1f, 0f, 0.0f)
        indices.add(pt0); indices.add(pt1); indices.add(pt2)
        indices.add(pt0); indices.add(pt2); indices.add(pt3)

        val vBuf = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (f in verts) vBuf.put(f)
        vBuf.flip()

        val iBuf: ShortBuffer = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        for (s in indices) iBuf.put(s)
        iBuf.flip()
        pillarIndexCount = indices.size

        val ids = IntArray(2)
        GLES30.glGenBuffers(2, ids, 0)
        pillarMeshVbo = ids[0]
        pillarMeshIbo = ids[1]

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, pillarMeshVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, verts.size * 4, vBuf, GLES30.GL_STATIC_DRAW)

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, pillarMeshIbo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, iBuf, GLES30.GL_STATIC_DRAW)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    // =========================================================================
    // High-Res Shared Texture Baking (Malayalam First, English Below, Zero km)
    // =========================================================================
    private fun getOrCreateSharedTexture(spec: DirectionBoardSpec): Int {
        textureMap[spec.textureKey]?.let { return it }

        val bmp = when (spec.type) {
            DirectionBoardType.TYPE_A_ROADSIDE -> bakeTypeABitmap(spec)
            DirectionBoardType.TYPE_B_GANTRY -> bakeTypeBBitmap(spec)
            DirectionBoardType.TYPE_C_NAME -> bakeTypeCBitmap(spec)
        }

        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        if (texId == 0) {
            bmp.recycle()
            return 0
        }

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        if (maxAnisotropy > 1f) {
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, min(maxAnisotropy, 16f))
        }
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        bmp.recycle()
        textureMap[spec.textureKey] = texId
        return texId
    }

    /**
     * Type A (Reference Image 1):
     * Highway green with crisp rounded white border & white horizontal row dividers.
     * Each row: Malayalam name (top-left), English name (bottom-left), bold white arrow (right).
     * Strictly ZERO km or distance numbers.
     */
    private fun bakeTypeABitmap(spec: DirectionBoardSpec): Bitmap {
        val w = 1280
        val h = 960
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        drawHighwayGreenBaseWithRoundedBorder(c, w, h, borderInset = 22f, borderWidth = 18f, cornerRadius = 42f)

        val rows = spec.rows
        val innerLeft = 58f
        val innerRight = w - 58f
        val innerTop = 44f
        val innerBottom = h - 44f
        val rowCount = rows.size.coerceIn(1, 3)
        val rowH = (innerBottom - innerTop) / rowCount

        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = 14f
            style = Paint.Style.STROKE
        }
        val mlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(malayalamTypeface, Typeface.BOLD)
            isSubpixelText = true
            textAlign = Paint.Align.LEFT
        }
        val enPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = englishTypeface
            isSubpixelText = true
            textAlign = Paint.Align.LEFT
        }
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        val arrowZoneW = 236f
        val maxTextW = (innerRight - innerLeft) - arrowZoneW - 32f
        val arrowCenterX = innerRight - arrowZoneW * 0.48f

        for (i in 0 until rowCount) {
            val row = rows[i]
            val y0 = innerTop + i * rowH
            val y1 = y0 + rowH

            if (i > 0) {
                c.drawLine(30f, y0, w - 30f, y0, divPaint)
            }

            // Fit crisp Malayalam (first) and English (below) cleanly inside row without clipping
            val baseMlSize = if (rowCount <= 2) 98f else 82f
            val baseEnSize = if (rowCount <= 2) 108f else 90f
            mlPaint.textSize = fitTextSize(mlPaint, row.place.malayalam, baseMlSize, 46f, maxTextW)
            enPaint.textSize = fitTextSize(enPaint, row.place.english, baseEnSize, 52f, maxTextW)

            val mlBaseline = y0 + rowH * 0.42f
            val enBaseline = y0 + rowH * 0.80f
            c.drawText(row.place.malayalam, innerLeft + 12f, mlBaseline, mlPaint)
            c.drawText(row.place.english, innerLeft + 12f, enBaseline, enPaint)

            val arrowCy = (y0 + y1) * 0.5f
            val arrowSize = (rowH * 0.50f).coerceIn(90f, 160f)
            drawCrispHighwayArrow(c, arrowCenterX, arrowCy, arrowSize, row.arrow, arrowPaint)
        }

        return bmp
    }

    /**
     * Type B (Reference Image 2):
     * Full-width highway overhead gantry.
     * Top centered header: "NATIONAL HIGHWAY".
     * Sections separated by crisp vertical white dividers.
     * Each section: bold white UP arrow on left + Malayalam (top) + English (below).
     * Strictly ZERO km/distance numbers, ZERO Hindi.
     */
    private fun bakeTypeBBitmap(spec: DirectionBoardSpec): Bitmap {
        val w = 2048
        val h = 512
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        drawHighwayGreenBaseWithRoundedBorder(c, w, h, borderInset = 18f, borderWidth = 12f, cornerRadius = 30f)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = englishTypeface
            textSize = 54f
            letterSpacing = 0.14f
            textAlign = Paint.Align.CENTER
            isSubpixelText = true
        }
        val headerText = spec.headerText.ifEmpty { DirectionBoardSystem.GANTRY_HEADER_TEXT }
        c.drawText(headerText, w * 0.5f, 84f, headerPaint)

        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = 9f
            style = Paint.Style.STROKE
        }
        c.drawLine(38f, 108f, w - 38f, 108f, divPaint)

        val sections = spec.rows
        val count = sections.size.coerceIn(1, 4)
        val innerLeft = 36f
        val innerRight = w - 36f
        val colW = (innerRight - innerLeft) / count
        val secTop = 126f
        val secBottom = h - 34f
        val secMidY = (secTop + secBottom) * 0.5f

        val mlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(malayalamTypeface, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
            isSubpixelText = true
        }
        val enPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = englishTypeface
            textAlign = Paint.Align.LEFT
            isSubpixelText = true
        }
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        for (i in 0 until count) {
            val sec = sections[i]
            val x0 = innerLeft + i * colW
            if (i > 0) {
                c.drawLine(x0, secTop - 4f, x0, secBottom + 4f, divPaint)
            }

            val arrowCx = x0 + 68f
            drawCrispHighwayArrow(c, arrowCx, secMidY, 152f, sec.arrow, arrowPaint)

            val textLeft = x0 + 130f
            val maxTextW = (colW - 150f).coerceAtLeast(130f)
            val engUpper = sec.place.english.uppercase()

            mlPaint.textSize = fitTextSize(mlPaint, sec.place.malayalam, if (count == 1) 125f else 70f, 36f, maxTextW)
            enPaint.textSize = fitTextSize(enPaint, engUpper, if (count == 1) 106f else 62f, 34f, maxTextW)

            c.drawText(sec.place.malayalam, textLeft, secTop + (secBottom - secTop) * 0.40f, mlPaint)
            c.drawText(engUpper, textLeft, secTop + (secBottom - secTop) * 0.78f, enPaint)
        }

        return bmp
    }

    /**
     * Type C (Reference Image 3):
     * Small green place-name board with crisp rounded white border.
     * Centered Malayalam place name on top, English place name below.
     * Strictly ZERO km or distance numbers.
     */
    private fun bakeTypeCBitmap(spec: DirectionBoardSpec): Bitmap {
        val w = 1024
        val h = 512
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        drawHighwayGreenBaseWithRoundedBorder(c, w, h, borderInset = 22f, borderWidth = 16f, cornerRadius = 34f)

        val place = requireNotNull(spec.placeName)
        val maxTextW = w - 120f

        val mlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(malayalamTypeface, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            isSubpixelText = true
        }
        val enPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = englishTypeface
            textAlign = Paint.Align.CENTER
            isSubpixelText = true
        }

        mlPaint.textSize = fitTextSize(mlPaint, place.malayalam, 96f, 46f, maxTextW)
        enPaint.textSize = fitTextSize(enPaint, place.english, 104f, 52f, maxTextW)

        c.drawText(place.malayalam, w * 0.5f, h * 0.42f, mlPaint)
        c.drawText(place.english, w * 0.5f, h * 0.76f, enPaint)

        return bmp
    }

    private fun drawHighwayGreenBaseWithRoundedBorder(
        c: Canvas,
        w: Int,
        h: Int,
        borderInset: Float,
        borderWidth: Float,
        cornerRadius: Float
    ) {
        // Crisp white outer bevel + rounded highway-green plate + crisp inner rounded white border
        c.drawColor(Color.WHITE)

        val outerRect = RectF(4f, 4f, w - 4f, h - 4f)
        val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = HIGHWAY_GREEN_HEX
            style = Paint.Style.FILL
        }
        c.drawRoundRect(outerRect, cornerRadius, cornerRadius, greenPaint)

        // Subtle subtle inner shade gradient band for premium depth
        val subtleTrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = HIGHWAY_GREEN_DARK_HEX
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        c.drawRoundRect(
            RectF(borderInset + borderWidth, borderInset + borderWidth, w - borderInset - borderWidth, h - borderInset - borderWidth),
            (cornerRadius - 8f).coerceAtLeast(8f),
            (cornerRadius - 8f).coerceAtLeast(8f),
            subtleTrimPaint
        )

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = borderWidth
        }
        val borderRect = RectF(borderInset, borderInset, w - borderInset, h - borderInset)
        c.drawRoundRect(borderRect, (cornerRadius - 6f).coerceAtLeast(10f), (cornerRadius - 6f).coerceAtLeast(10f), borderPaint)
    }

    private fun fitTextSize(
        paint: Paint,
        text: String,
        preferredPx: Float,
        minPx: Float,
        maxWidthPx: Float
    ): Float {
        paint.textSize = preferredPx
        val measured = paint.measureText(text)
        if (measured <= maxWidthPx || measured <= 1f) return preferredPx
        return max(minPx, preferredPx * (maxWidthPx / measured))
    }

    /**
     * Draws a crisp, authentic Indian IRC/NHAI highway chevron arrow (LEFT, RIGHT, or STRAIGHT/UP).
     */
    private fun drawCrispHighwayArrow(
        c: Canvas,
        cx: Float,
        cy: Float,
        size: Float,
        dir: DirectionArrow,
        paint: Paint
    ) {
        c.save()
        c.translate(cx, cy)
        when (dir) {
            DirectionArrow.STRAIGHT -> { /* points UP (-Y) by default */ }
            DirectionArrow.LEFT -> c.rotate(-90f)
            DirectionArrow.RIGHT -> c.rotate(90f)
        }
        val halfLen = size * 0.48f
        val headW = size * 0.34f
        val headBaseY = -halfLen + size * 0.38f
        val shaftHalfW = size * 0.135f

        val path = Path().apply {
            moveTo(0f, -halfLen)                      // Tip
            lineTo(headW, headBaseY)                  // Right wing
            lineTo(shaftHalfW, headBaseY)             // Inner right shoulder
            lineTo(shaftHalfW, halfLen)               // Shaft bottom-right
            lineTo(-shaftHalfW, halfLen)              // Shaft bottom-left
            lineTo(-shaftHalfW, headBaseY)            // Inner left shoulder
            lineTo(-headW, headBaseY)                 // Left wing
            close()
        }
        c.drawPath(path, paint)
        c.restore()
    }
}
