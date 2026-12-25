package com.bharatbussim.game.scenery

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLUtils
import android.util.Log
import com.bharatbussim.game.model.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Photorealistic Kerala Atmosphere, 3D Textured Splat-Map Terrain, Baked Sky/Ground Ambient Cubemap,
 * and PBR Asphalt Road Material Shader for OpenGL ES 3.00.
 *
 * - Completely replaces flat blue sky, hard horizon line, and flat tan/brown ground.
 * - Upgrades existing `roadVbo` visual shading to full PBR weathered Kerala asphalt (aggregate grain,
 *   tar patches, hairline cracks, tyre-wear ruts, oil stains, faded lane paint wear, edge dust,
 *   cubemap reflection, and Cascaded Shadow Map reception) WITHOUT modifying a single road vertex,
 *   lane, OSM coordinate, or collider!
 */
internal class KeralaEnvironmentGlSystem(private val lamps: CoachLights = CoachLights()) {
    var hillMist = 0f


    companion object {
        private const val TAG = "KeralaEnvGL"
        private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE
        const val FILE_TERRAIN_SPLAT_ETC2 = "baked_terrain_splat_etc2.bbstex"

        fun terrainSplatInputHash(context: Context?): ByteArray =
            FastAssetReader.computeAssetInputsHash(
                context = context,
                assetPaths = listOf("kerala_terrain_splat_atlas.png"),
                extraSalts = listOf("BBS_TERRAIN_SPLAT_ETC2_V1")
            )

        // ==================== 1. PROCEDURAL ATMOSPHERIC SKY DOME + CLOUDS + WESTERN GHATS ====================
        private const val ATMOSPHERIC_SKY_VS = """#version 300 es
layout(location = 0) in vec2 aNdc;
out vec2 vNdc;
void main() {
    vNdc = aNdc;
    gl_Position = vec4(aNdc, 0.9999, 1.0);
}
"""

        private const val ATMOSPHERIC_SKY_FS = """#version 300 es
precision mediump float;

uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uCamFwd;
uniform vec2 uInvProjScale;
uniform vec3 uSunDir;
uniform float uTimeSec;
uniform float uOvercast;
uniform sampler2D uNoiseTex;

in vec2 vNdc;
out vec4 fragColor;

void main() {
    vec3 ray = normalize(
        uCamFwd +
        uCamRight * (vNdc.x * uInvProjScale.x) +
        uCamUp * (vNdc.y * uInvProjScale.y)
    );

    vec3 sunDir = normalize(uSunDir);
    float elev = clamp(ray.y, -0.25, 1.0);
    float sunCos = max(dot(ray, sunDir), 0.0);

    vec3 zenithCol = mix(vec3(0.12, 0.38, 0.76), vec3(0.36, 0.43, 0.48), uOvercast);
    vec3 midSkyCol = mix(vec3(0.36, 0.64, 0.89), vec3(0.54, 0.60, 0.64), uOvercast);
    vec3 horizonCol = mix(vec3(0.76, 0.85, 0.89), vec3(0.72, 0.76, 0.79), uOvercast);

    float tSky = pow(clamp(elev, 0.0, 1.0), 0.50);
    vec3 sky = mix(horizonCol, midSkyCol, smoothstep(0.0, 0.34, tSky));
    sky = mix(sky, zenithCol, smoothstep(0.24, 1.0, tSky));

    // Warm tropical solar aureole & HDR sun disc
    float mieWide = pow(sunCos, 4.0) * 0.20 + pow(sunCos, 16.0) * 0.24;
    float mieTight = pow(sunCos, 64.0) * 0.62;
    float sunDisc = smoothstep(0.9988, 0.9996, sunCos) * 2.4;
    sky += vec3(1.02, 0.92, 0.74) * (mieWide + mieTight + sunDisc) * (1.0 - smoothstep(0.0, .85, uOvercast));

    // Lean 4-tap drifting Kerala monsoon cumulus + wispy cirrus (75% fewer texture taps!)
    if (ray.y > 0.015) {
        vec2 cloudUv = ray.xz / (ray.y + 0.14);
        vec2 driftLow = vec2(uTimeSec * 0.0072, uTimeSec * 0.0028);
        vec2 driftHigh = vec2(-uTimeSec * 0.0032, uTimeSec * 0.0046);

        vec4 nA = texture(uNoiseTex, cloudUv * 0.055 + driftLow);
        vec4 nB = texture(uNoiseTex, cloudUv * 0.145 + driftLow * 1.4 + vec2(0.37, 0.61));
        vec4 nSun = texture(uNoiseTex, cloudUv * 0.055 + driftLow + sunDir.xz * 0.045);
        vec4 nHi = texture(uNoiseTex, cloudUv * 0.24 + driftHigh);

        float cLow = nA.r * 0.62 + nB.g * 0.38;
        float cSun = nSun.r * 0.62 + nB.b * 0.38;
        float coverage = mix(0.50, 0.33, uOvercast);
        float cumulus = smoothstep(coverage, coverage + 0.22, cLow);
        float cirrus = smoothstep(0.62, 0.86, nHi.g) * 0.34;

        float directionalLit = clamp((cLow - cSun) * 2.5 + 0.58, 0.0, 1.0);
        float silverLining = pow(sunCos, 8.0) * (1.0 - cumulus * 0.55) * 0.48 * (1.0 - uOvercast);
        vec3 cloudBase = mix(vec3(0.56, 0.62, 0.70), vec3(0.52, 0.56, 0.61), uOvercast);
        vec3 cloudTop = mix(vec3(1.06, 1.02, 0.96), vec3(0.76, 0.79, 0.82), uOvercast);
        vec3 cloudCol = mix(cloudBase, cloudTop, directionalLit) + vec3(1.0, 0.94, 0.80) * silverLining;

        float horizonFade = smoothstep(0.015, 0.16, ray.y);
        float totalAlpha = clamp(cumulus * 0.86 + cirrus, 0.0, 0.94) * horizonFade;
        sky = mix(sky, cloudCol, totalAlpha);
    }

    // 3-Layer Misty Western Ghats + Sunlit Distant Kerala Treeline & Coconut Canopy Silhouette
    float az = atan(ray.z, ray.x);
    float ghatsWeight = smoothstep(-0.40, 0.90, cos(az - 0.38));
    float ridgePeak = 0.022 + (0.028 + 0.044 * ghatsWeight) * (0.50 + 0.28 * sin(az * 4.0 + 0.9) + 0.22 * sin(az * 11.0 - 0.5));
    float ridgeMid  = 0.014 + (0.015 + 0.020 * ghatsWeight) * (0.50 + 0.30 * sin(az * 8.0 - 1.1) + 0.20 * cos(az * 19.0 + 0.8));
    // Organic distant tropical forest canopy & tall coconut-palm crown skyline wrapping 360 deg along the horizon
    float treeNoise = texture(uNoiseTex, vec2(az * 1.45, 0.37)).g * 0.65 + texture(uNoiseTex, vec2(az * 4.8, 0.71)).r * 0.35;
    float palmSpire = smoothstep(0.66, 0.90, sin(az * 53.0 + 0.4) * cos(az * 29.0 - 1.2) * 0.5 + 0.5) * 0.011;
    float treeLineH = 0.011 + treeNoise * 0.016 + palmSpire;

    float peakMask = (1.0 - smoothstep(ridgePeak - 0.0042, ridgePeak, ray.y)) * step(-0.04, ray.y);
    float midMask  = (1.0 - smoothstep(ridgeMid - 0.0032, ridgeMid, ray.y)) * step(-0.04, ray.y);
    float treeMask = (1.0 - smoothstep(treeLineH - 0.0022, treeLineH, ray.y)) * step(-0.04, ray.y);

    vec3 ghatsCol = mix(vec3(0.46, 0.60, 0.68), horizonCol, 0.52);
    vec3 midHillCol = mix(vec3(0.28, 0.44, 0.34), horizonCol, 0.36);
    float canopySun = clamp(0.48 + 0.52 * (sin(az * 23.0) * 0.35 + treeNoise * 0.65), 0.0, 1.0);
    vec3 distantForestCol = mix(vec3(0.20, 0.36, 0.19), vec3(0.34, 0.52, 0.26), canopySun);
    distantForestCol = mix(distantForestCol, horizonCol, 0.34 + uOvercast * 0.14);

    sky = mix(sky, ghatsCol, peakMask);
    sky = mix(sky, midHillCol, midMask);
    sky = mix(sky, distantForestCol, treeMask);

    float hazeBand = exp(-abs(ray.y - 0.004) * 17.0) * 0.42;
    sky = mix(sky, horizonCol, clamp(hazeBand, 0.0, 0.56));

    float belowMask = 1.0 - smoothstep(-0.08, 0.0, ray.y);
    sky = mix(sky, vec3(0.24, 0.38, 0.20), belowMask * step(ray.y, 0.0));

    sky = mix(sky, horizonCol, uOvercast * (1.0 - smoothstep(.02,.34,ray.y)) * .72);
    fragColor = vec4(sky, 1.0);
}
"""

        // ==================== 2. TEXTURED 3D SPLAT-MAP KERALA TERRAIN SHADER ====================
        private const val TERRAIN_SPLAT_VS = """#version 300 es
precision highp float;

layout(location = 0) in vec2 aLocalXZ;

uniform vec2 uGridOriginXZ;
uniform float uExtentScale;
uniform vec3 uCamEye;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uCamFwd;
uniform vec4 uProjParams;

out vec3 vWorldPos;
out float vDist;
out float vHillSlope;

float distToSeg2D(vec2 p, vec2 a, vec2 b) {
    vec2 ab = b - a;
    float abLenSq = dot(ab, ab);
    float t = abLenSq > 1e-6 ? clamp(dot(p - a, ab) / abLenSq, 0.0, 1.0) : 0.0;
    return length(p - (a + ab * t));
}

float minDistToRoadCorridorSpine(vec2 wp) {
    float d = length(wp) - 275.0;
    d = min(d, distToSeg2D(wp, vec2(64.6, -6.0), vec2(453.2, -94.3)));
    d = min(d, distToSeg2D(wp, vec2(453.2, -94.3), vec2(839.6, 37.9)));
    d = min(d, distToSeg2D(wp, vec2(839.6, 37.9), vec2(1050.3, 198.3)));
    d = min(d, distToSeg2D(wp, vec2(1050.3, 198.3), vec2(950.1, -567.5)));
    d = min(d, distToSeg2D(wp, vec2(950.1, -567.5), vec2(701.4, -639.6)));
    d = min(d, distToSeg2D(wp, vec2(701.4, -639.6), vec2(538.3, -866.6)));
    d = min(d, distToSeg2D(wp, vec2(538.3, -866.6), vec2(586.2, -998.9)));
    d = min(d, distToSeg2D(wp, vec2(586.2, -998.9), vec2(937.7, -1225.7)));
    d = min(d, distToSeg2D(wp, vec2(937.7, -1225.7), vec2(999.5, -1890.0)));
    d = min(d, distToSeg2D(wp, vec2(52.5, -216.0), vec2(23.6, -527.4)));
    d = min(d, distToSeg2D(wp, vec2(23.6, -527.4), vec2(251.8, -634.4)));
    d = min(d, distToSeg2D(wp, vec2(251.8, -634.4), vec2(248.9, -857.4)));
    d = min(d, distToSeg2D(wp, vec2(248.9, -857.4), vec2(543.5, -927.0)));
    d = min(d, distToSeg2D(wp, vec2(1050.3, 198.3), vec2(2318.9, 701.8)));
    d = min(d, distToSeg2D(wp, vec2(2318.9, 701.8), vec2(2398.8, 484.9)));
    d = min(d, distToSeg2D(wp, vec2(2398.8, 484.9), vec2(3016.9, 24.0)));
    d = min(d, distToSeg2D(wp, vec2(3016.9, 24.0), vec2(3398.6, 125.0)));
    d = min(d, distToSeg2D(wp, vec2(-266.1, -58.9), vec2(-818.3, -142.1)));
    d = min(d, distToSeg2D(wp, vec2(-818.3, -142.1), vec2(-1006.3, -78.3)));
    d = min(d, distToSeg2D(wp, vec2(-1006.3, -78.3), vec2(-1127.4, 151.7)));
    d = min(d, distToSeg2D(wp, vec2(-1127.4, 151.7), vec2(-1787.2, 101.0)));
    d = min(d, distToSeg2D(wp, vec2(-1787.2, 101.0), vec2(-1933.9, -149.9)));
    d = min(d, distToSeg2D(wp, vec2(-1933.9, -149.9), vec2(-2120.0, -158.6)));
    d = min(d, distToSeg2D(wp, vec2(-2120.0, -158.6), vec2(-2434.5, 643.0)));
    d = min(d, distToSeg2D(wp, vec2(-2434.5, 643.0), vec2(-2610.3, 698.8)));
    d = min(d, distToSeg2D(wp, vec2(-2610.3, 698.8), vec2(-2757.6, 1061.1)));
    d = min(d, distToSeg2D(wp, vec2(-2757.6, 1061.1), vec2(-2640.0, 1252.0)));
    d = min(d, distToSeg2D(wp, vec2(-2640.0, 1252.0), vec2(-2825.0, 1252.0)));
    d = min(d, distToSeg2D(wp, vec2(-2825.0, 1252.0), vec2(-2926.1, 1081.4)));
    d = min(d, distToSeg2D(wp, vec2(-2926.1, 1081.4), vec2(-3173.8, 1067.2)));
    d = min(d, distToSeg2D(wp, vec2(-3173.8, 1067.2), vec2(-3420.8, 1653.2)));
    d = min(d, distToSeg2D(wp, vec2(-3420.8, 1653.2), vec2(-3788.7, 1518.9)));
    d = min(d, distToSeg2D(wp, vec2(-3788.7, 1518.9), vec2(-3990.9, 1608.6)));
    d = min(d, distToSeg2D(wp, vec2(-3990.9, 1608.6), vec2(-4173.1, 1270.4)));
    d = min(d, distToSeg2D(wp, vec2(-4173.1, 1270.4), vec2(-4488.0, 1152.0)));
    d = min(d, distToSeg2D(wp, vec2(-4488.0, 1152.0), vec2(-4500.0, 1020.0)));
    d = min(d, distToSeg2D(wp, vec2(-4500.0, 1020.0), vec2(-4385.0, 970.0)));
    d = min(d, distToSeg2D(wp, vec2(-4385.0, 970.0), vec2(-4086.5, 1054.2)));
    d = min(d, distToSeg2D(wp, vec2(-4086.5, 1054.2), vec2(-3707.3, 401.1)));
    d = min(d, distToSeg2D(wp, vec2(-3707.3, 401.1), vec2(-3638.9, 62.8)));
    d = min(d, distToSeg2D(wp, vec2(-3638.9, 62.8), vec2(-3249.3, -663.1)));
    d = min(d, distToSeg2D(wp, vec2(-3249.3, -663.1), vec2(-2937.3, -1182.0)));
    d = min(d, distToSeg2D(wp, vec2(-2937.3, -1182.0), vec2(-2798.0, -1217.5)));
    d = min(d, distToSeg2D(wp, vec2(-2798.0, -1217.5), vec2(-2354.2, -2239.4)));
    d = min(d, distToSeg2D(wp, vec2(-2354.2, -2239.4), vec2(-2220.0, -2350.0)));
    d = min(d, distToSeg2D(wp, vec2(-2220.0, -2350.0), vec2(-2220.0, -2470.0)));
    d = min(d, distToSeg2D(wp, vec2(-2802.2, -1220.5), vec2(-2502.2, -1151.9)));
    d = min(d, distToSeg2D(wp, vec2(-2502.2, -1151.9), vec2(-2435.0, -945.0)));
    d = min(d, distToSeg2D(wp, vec2(-2435.0, -945.0), vec2(-2334.1, -905.9)));
    d = min(d, distToSeg2D(wp, vec2(-2334.1, -905.9), vec2(-2471.0, -616.2)));
    d = min(d, distToSeg2D(wp, vec2(-2471.0, -616.2), vec2(-2116.1, -394.6)));
    d = min(d, distToSeg2D(wp, vec2(-2116.1, -394.6), vec2(-2064.0, -182.3)));
    d = min(d, distToSeg2D(wp, vec2(-12.0, 162.0), vec2(87.0, 1340.0)));
    d = min(d, distToSeg2D(wp, vec2(87.0, 1340.0), vec2(100.0, 3375.0)));
    d = min(d, distToSeg2D(wp, vec2(999.5, -1890.0), vec2(1075.0, -2002.0)));
    d = min(d, distToSeg2D(wp, vec2(1075.0, -2002.0), vec2(1366.0, -2100.0)));
    d = min(d, distToSeg2D(wp, vec2(1366.0, -2100.0), vec2(1395.0, -2465.0)));
    d = min(d, distToSeg2D(wp, vec2(1395.0, -2465.0), vec2(2016.0, -3437.0)));
    d = min(d, distToSeg2D(wp, vec2(2016.0, -3437.0), vec2(2355.0, -4120.0)));
    d = min(d, distToSeg2D(wp, vec2(2355.0, -4120.0), vec2(2588.0, -4765.0)));
    d = min(d, distToSeg2D(wp, vec2(2588.0, -4765.0), vec2(2596.0, -5398.0)));
    d = min(d, distToSeg2D(wp, vec2(-266.1, -58.9), vec2(-560.0, 480.0)));
    d = min(d, distToSeg2D(wp, vec2(-560.0, 480.0), vec2(-610.0, 795.0)));
    d = min(d, distToSeg2D(wp, vec2(-610.0, 795.0), vec2(-2666.0, 1196.0)));
    d = min(d, distToSeg2D(wp, vec2(-2220.0, -2470.0), vec2(-2198.0, -2865.0)));
    d = min(d, distToSeg2D(wp, vec2(-2198.0, -2865.0), vec2(-1545.0, -3655.0)));
    d = min(d, distToSeg2D(wp, vec2(-1545.0, -3655.0), vec2(-1520.0, -4455.0)));
    d = min(d, distToSeg2D(wp, vec2(1050.3, 198.3), vec2(1078.0, 565.0)));
    d = min(d, distToSeg2D(wp, vec2(1078.0, 565.0), vec2(1265.0, 830.0)));
    d = min(d, distToSeg2D(wp, vec2(1265.0, 830.0), vec2(1610.0, 1055.0)));
    d = min(d, distToSeg2D(wp, vec2(1610.0, 1055.0), vec2(1950.0, 1140.0)));
    d = min(d, distToSeg2D(wp, vec2(-4500.0, 1020.0), vec2(-4350.0, 855.0)));
    d = min(d, distToSeg2D(wp, vec2(-4350.0, 855.0), vec2(-3920.0, 605.0)));
    d = min(d, distToSeg2D(wp, vec2(-3920.0, 605.0), vec2(-3664.0, 415.0)));
    d = min(d, distToSeg2D(wp, vec2(1950.0, 1140.0), vec2(3325.0, 1140.0)));
    d = min(d, distToSeg2D(wp, vec2(3325.0, 1140.0), vec2(3660.0, 1140.0)));
    return max(0.0, d);
}

// Deterministic world-space Kerala elevation matching KeralaGroundHeightSampler.sampleTerrainY identically
float computeKeralaTerrainY(vec2 wp) {
    // Match KeralaGroundHeightSampler. Fade before the weld, including coarse grid cells.
    float south = smoothstep(1750.0, 2250.0, wp.x) * (1.0 - smoothstep(-5100.0, -4650.0, wp.y));
    float nh544East = smoothstep(3580.0, 3760.0, wp.x) * smoothstep(320.0, 520.0, wp.y);
    float palakkad = max(smoothstep(100.0, 205.0, wp.x) * smoothstep(1260.0, 1450.0, wp.y), nh544East);
    float legacy = 1.0 - max(south, palakkad);
    if (legacy == 0.0) return -0.12;
    float distFromCenter = length(wp);
    float eastHillMask = smoothstep(1850.0, 3100.0, wp.x) * smoothstep(150.0, 1250.0, wp.y);
    float northMidland = smoothstep(850.0, 2200.0, wp.y) * smoothstep(260.0, 700.0, abs(wp.x - 100.0));
    float farOuterRing = smoothstep(1300.0, 2500.0, abs(wp.x)) + smoothstep(1500.0, 3100.0, abs(wp.y));
    float koleFlat = (1.0 - smoothstep(-1100.0, -850.0, wp.x)) * smoothstep(-2150.0, -1850.0, wp.x)
                   * (1.0 - smoothstep(650.0, 950.0, wp.y)) * smoothstep(-650.0, -350.0, wp.y);
    float peechiFlat = smoothstep(3270.0, 3360.0, wp.x) * (1.0 - smoothstep(3515.0, 3605.0, wp.x))
                     * smoothstep(-130.0, -40.0, wp.y) * (1.0 - smoothstep(295.0, 385.0, wp.y));
    float safeMask = clamp(max(max(eastHillMask, northMidland * 0.45), farOuterRing * 0.28), 0.0, 1.0)
                   * (1.0 - koleFlat) * (1.0 - peechiFlat);
    float corridorClear = smoothstep(115.0, 260.0, minDistToRoadCorridorSpine(wp));
    float mound = (sin(wp.x * 0.0040 + 0.4) * cos(wp.y * 0.0036 - 0.2) * 0.5 + 0.5) * 20.0
                + (sin(wp.x * 0.0115 + wp.y * 0.0088) * 0.5 + 0.5) * 7.5
                + (cos(wp.x * 0.023 - wp.y * 0.019) * 0.5 + 0.5) * 2.4;
    float baseY = -0.12 + legacy * mound * safeMask * corridorClear * smoothstep(220.0, 480.0, distFromCenter);
    // Gently submerge procedural terrain beneath Arabian Sea (Chavakkad & Triprayar coasts) so horizon stays pure ocean!
    float chavSea = (1.0 - smoothstep(-4578.0, -4548.0, wp.x))
                  * smoothstep(-240.0, -140.0, wp.y) * (1.0 - smoothstep(2340.0, 2440.0, wp.y));
    float tripSea = (1.0 - smoothstep(-2302.0, -2272.0, wp.x))
                  * smoothstep(-3640.0, -3540.0, wp.y) * (1.0 - smoothstep(-2315.0, -2285.0, wp.y));
    float seaDrop = clamp(max(chavSea, tripSea), 0.0, 1.0);
    return mix(baseY, -1.5, seaDrop);
}

void main() {
    vec2 wp = uGridOriginXZ + aLocalXZ * uExtentScale;
    float wy = computeKeralaTerrainY(wp);
    float wyDx = computeKeralaTerrainY(wp + vec2(12.0, 0.0));
    float wyDz = computeKeralaTerrainY(wp + vec2(0.0, 12.0));
    vHillSlope = clamp(length(vec2(wyDx - wy, wyDz - wy)) * 0.09, 0.0, 1.0);

    vec3 worldPos = vec3(wp.x, wy, wp.y);
    vWorldPos = worldPos;

    vec3 rel = worldPos - uCamEye;
    float cx = dot(rel, uCamRight);
    float cy = dot(rel, uCamUp);
    float cz = dot(rel, uCamFwd);
    vDist = length(rel);

    gl_Position = vec4(
        cx * uProjParams.x,
        cy * uProjParams.y,
        cz * uProjParams.z + uProjParams.w,
        cz
    );
}
"""

        // Part 3C Photorealistic Branchless Kerala Ground Shader:
        // Strictly 1 macro sample + 2 detail samples, ZERO per-pixel if-branches!
        // Natural non-neon muted tropical grass, dry straw grass, iron-rich red laterite soil,
        // fallen leaf litter, damp dark moss, small pebbles, dappled woodland shade & humid haze.
        internal const val TERRAIN_SPLAT_FS = """#version 300 es
precision mediump float;

uniform sampler2D uSplatAtlas;
uniform samplerCube uEnvCube;
uniform sampler2D uShadowAtlas;
uniform highp mat4 uShadowMats[3];
uniform int uActiveCascades;
uniform highp vec3 uCamEye;
uniform vec3 uSunDir;
uniform float uOvercast;
uniform float uFogFar;
${CoachLights.MIST}
${CoachLights.BEAM}

in highp vec3 vWorldPos;
in highp float vDist;
in float vHillSlope;

out vec4 fragColor;

float sampleCsmShadow2Cascade(highp vec3 wp, highp float viewDist) {
    float activeMask = step(0.5, float(uActiveCascades)) * (1.0 - smoothstep(72.0, 80.0, viewDist));
    float useC1 = step(24.0, viewDist) * step(1.5, float(uActiveCascades));

    highp vec4 lp0 = uShadowMats[0] * vec4(wp + vec3(0.0, 0.14, 0.0), 1.0);
    highp vec4 lp1 = uShadowMats[1] * vec4(wp + vec3(0.0, 0.14, 0.0), 1.0);
    highp vec4 lp = mix(lp0, lp1, useC1);

    highp vec3 proj = lp.xyz / max(lp.w, 0.0001) * 0.5 + 0.5;
    float inBounds = step(0.01, proj.x) * step(proj.x, 0.99)
                   * step(0.01, proj.y) * step(proj.y, 0.99)
                   * step(proj.z, 0.998);

    vec2 tileOff = vec2(useC1 * 0.5, 0.0);
    vec2 baseUv = tileOff + proj.xy * 0.5;
    float bias = mix(0.0016, 0.0030, useC1);
    float texel = 1.0 / 1536.0;

    float s0 = step(proj.z - bias, texture(uShadowAtlas, baseUv).r);
    float s1 = step(proj.z - bias, texture(uShadowAtlas, baseUv + vec2(texel, texel)).r);
    float lit = (s0 + s1) * 0.5;
    return mix(1.0, mix(0.40, 1.0, lit), activeMask * inBounds);
}

void main() {
    highp vec2 p = vWorldPos.xz;
    const mat2 rot19 = mat2(0.9455, -0.3256, 0.3256, 0.9455);
    const mat2 rot37 = mat2(0.7986, -0.6018, 0.6018, 0.7986);

    // Strictly 1 macro sample + 2 domain-warped non-collinear rotated detail samples (0 axis-aligned stripes!)
    vec4 macroS = texture(uSplatAtlas, p * vec2(0.00221, 0.00217) + vec2(0.11, 0.29));
    vec4 detMed = texture(uSplatAtlas, rot19 * (p * 0.045) + macroS.rg * 0.34);
    vec4 detFine = texture(uSplatAtlas, rot37 * (p * 0.56) + detMed.ba * 0.27);

    // Branchless multi-scale procedural grass tussock & blade micro-relief (zero extra texture taps)
    highp vec2 pA = rot19 * p;
    highp vec2 pB = rot37 * p;
    float tuftNoise = 0.5 + 0.5 * (sin(pA.x * 2.15 + detFine.r * 3.4) * cos(pA.y * 2.05 + detFine.g * 3.1));
    float bladeWaveA = sin(pB.x * 11.4 + pA.y * 2.3 + detFine.r * 5.2);
    float bladeWaveB = cos(pA.y * 10.7 - pB.x * 2.7 + detFine.g * 4.8);
    float bladeWaveC = sin(pA.x * 17.8 - pB.y * 16.4 + detFine.b * 4.1);
    float bladeTex = clamp(0.50 + bladeWaveA * bladeWaveB * 0.32 + bladeWaveC * 0.18, 0.0, 1.0);
    float closeFade = 1.0 - smoothstep(14.0, 130.0, float(vDist));
    float nearBladeFade = 1.0 - smoothstep(10.0, 72.0, float(vDist));

    // Authentic Kerala meadow & forest-floor grass palette (deep root hollows, wild olive blades, warm straw tips)
    vec3 grassRoot  = vec3(0.056, 0.106, 0.036);
    vec3 grassShade = vec3(0.088, 0.156, 0.052);
    vec3 grassMid   = vec3(0.145, 0.218, 0.074);
    vec3 grassSun   = vec3(0.212, 0.264, 0.096);
    vec3 grassDry   = vec3(0.325, 0.285, 0.138);
    float turfPattern = clamp(detMed.g * 0.44 + detFine.g * 0.32 + tuftNoise * 0.24, 0.0, 1.0);
    vec3 grassCol = mix(grassShade, grassMid, turfPattern);
    grassCol = mix(grassRoot, grassCol, mix(0.45, 1.0, clamp(bladeTex * 0.65 + tuftNoise * 0.35, 0.0, 1.0)));
    grassCol = mix(grassCol, grassSun, smoothstep(0.42, 0.84, macroS.g * 0.48 + detFine.r * 0.28 + bladeTex * 0.24) * 0.56);
    grassCol = mix(grassCol, grassDry, smoothstep(0.54, 0.88, macroS.r * 0.44 + detMed.b * 0.34 + (1.0 - tuftNoise) * 0.22) * 0.58);

    vec3 leafLitter = mix(vec3(0.18, 0.125, 0.064), vec3(0.33, 0.22, 0.115), detFine.r * 0.58 + detMed.r * 0.42);
    vec3 lateriteSoil = mix(vec3(0.32, 0.148, 0.082), vec3(0.46, 0.222, 0.120), detFine.b * 0.64 + detMed.b * 0.36);
    vec3 dampMossEarth = mix(vec3(0.075, 0.105, 0.048), vec3(0.132, 0.168, 0.074), detFine.g);
    vec3 smallStones = vec3(0.36, 0.33, 0.28);

    float soilMask   = smoothstep(0.42, 0.72, macroS.r * 0.52 + detMed.r * 0.40 + (1.0 - tuftNoise) * 0.12 + vHillSlope * 0.62);
    float litterMask = smoothstep(0.34, 0.68, detMed.b * 0.48 + detFine.r * 0.52) * (1.0 - soilMask * 0.42);
    float mossMask   = smoothstep(0.48, 0.80, macroS.a * 0.52 + detMed.a * 0.48);
    float stoneMask  = smoothstep(0.74, 0.89, detFine.b * 0.68 + detMed.r * 0.32);

    vec3 albedo = mix(grassCol, leafLitter, litterMask * 0.66);
    albedo = mix(albedo, lateriteSoil, soilMask * 0.84);
    albedo = mix(albedo, dampMossEarth, mossMask * 0.58);
    albedo = mix(albedo, smallStones, stoneMask * 0.50 * (0.4 + 0.6 * soilMask));

    // Macro organic biome drift + close-up grass-tuft crevice AO & sunlit blade flecks (branchless)
    albedo *= mix(vec3(0.80, 0.86, 0.76), vec3(1.08, 1.00, 0.86), macroS.b);
    float tuftCrevice = clamp(detFine.b * 0.42 + tuftNoise * 0.30 + bladeTex * 0.28, 0.0, 1.0);
    albedo *= mix(1.0, mix(0.58, 1.22, tuftCrevice), closeFade * 0.90);

    // Branchless Kole Wetland paddy tinting (organic warped bunds, natural olive-emerald stalks, zero stripes)
    float koleWest = (1.0 - smoothstep(-1250.0, -820.0, p.x)) * smoothstep(-2850.0, -2100.0, p.x)
                   * (1.0 - smoothstep(700.0, 1400.0, abs(p.y - 120.0)));
    vec2 plotCell = fract((rot19 * p) * 0.017 + (macroS.rg - 0.5) * 0.36 + (detMed.ba - 0.5) * 0.08);
    float bundMask = max(
        max(smoothstep(0.92, 0.97, plotCell.x), 1.0 - smoothstep(0.03, 0.08, plotCell.x)),
        max(smoothstep(0.92, 0.97, plotCell.y), 1.0 - smoothstep(0.03, 0.08, plotCell.y))
    );
    vec3 paddyCol = mix(vec3(0.155, 0.275, 0.082) * (0.80 + 0.40 * clamp(detFine.b * 0.6 + bladeTex * 0.4, 0.0, 1.0)), dampMossEarth, bundMask);
    albedo = mix(albedo, paddyCol, koleWest * 0.84);

    // Crisp grass-tuft & blade normal relief + warm sun / cool humid sky bounce + 2-tap <=80m shadow
    float gradX = (detFine.r - 0.5) * 0.74 + (bladeTex - 0.5) * 0.58 * nearBladeFade;
    float gradZ = (detFine.g - 0.5) * 0.74 + (tuftNoise - 0.5) * 0.54 * nearBladeFade;
    vec3 N = normalize(vec3(gradX * closeFade, 1.0, gradZ * closeFade));
    vec3 L = normalize(uSunDir);
    float ndl = max(dot(N, L), 0.0);
    float shadow = sampleCsmShadow2Cascade(vWorldPos, vDist);
    // Dappled woodland tree-canopy shade breaks up flat sunlit grass sheets
    float dappleShade = mix(0.68, 1.08, smoothstep(0.24, 0.80, detMed.a * 0.65 + macroS.a * 0.35));

    vec3 skyAmb = mix(vec3(0.31, 0.39, 0.47), vec3(0.38, 0.41, 0.44), uOvercast);
    vec3 gndAmb = vec3(0.13, 0.15, 0.09);
    vec3 envAmbient = mix(gndAmb, skyAmb, N.y * 0.5 + 0.5);
    vec3 sunCol = mix(vec3(1.12, 1.03, 0.88), vec3(0.60, 0.63, 0.66), uOvercast);

    vec3 lit = albedo * (envAmbient + sunCol * ndl * shadow * dappleShade);

    // Blend distant open ground (> 240 m) into rich Kerala canopy-carpet texture before misty horizon haze
    float farCanopyBlend = smoothstep(240.0, 560.0, float(vDist));
    vec3 farCanopyCarpet = mix(vec3(0.13, 0.25, 0.10), vec3(0.23, 0.37, 0.15), macroS.g * 0.58 + detMed.g * 0.42);
    lit = mix(lit, farCanopyCarpet, farCanopyBlend * 0.55);

    vec3 horizonCol = mix(vec3(0.74, 0.83, 0.88), vec3(0.71, 0.75, 0.79), uOvercast);
    float fogT = clamp((float(vDist) - 125.0) / max(uFogFar - 125.0, 300.0), 0.0, 1.0);
    float fog = 1.0 - exp(-fogT * fogT * 2.45);
    float cloud = cloudOpacity(float(vDist));
    lit *= 1.0 - .19*uHillMist;
    lit += lightSurface(vWorldPos, N, albedo, 1.0);
    horizonCol = mix(horizonCol, vec3(.715,.76,.785), uHillMist);
    fragColor = vec4(mix(lit, horizonCol, max(clamp(fog, 0.0, 0.94), cloud)), 1.0);
}
"""

        // ==================== 3. 12-FLOAT PBR ROAD, KERB, DRAIN, FOOTPATH & MARKING SHADER ====================
        private const val ROAD_PBR_VS = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aRoadUv;
layout(location = 3) in vec3 aColor;
layout(location = 4) in float aMatBias;

uniform vec3 uCamEye;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uCamFwd;
uniform vec4 uProjParams;

out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vRoadUv;
out vec3 vColor;
flat out float vMatId;
out float vDist;

void main() {
    float matId = floor((aMatBias + 4.0) / 16.0);
    float biasM = aMatBias - matId * 16.0;

    vec3 rel = aPos - uCamEye;
    float cx = dot(rel, uCamRight);
    float cy = dot(rel, uCamUp);
    float cz = dot(rel, uCamFwd);
    gl_Position = vec4(
        cx * uProjParams.x,
        cy * uProjParams.y,
        (cz + biasM) * uProjParams.z + uProjParams.w,
        cz
    );
    vWorldPos = aPos;
    vNormal = aNormal;
    vRoadUv = aRoadUv;
    vColor = aColor;
    vMatId = matId;
    vDist = length(rel);
}
"""

        private const val ROAD_PBR_FS = """#version 300 es
precision mediump float;

uniform sampler2D uSplatAtlas;
uniform samplerCube uEnvCube;
uniform sampler2D uShadowAtlas;
uniform sampler2D uAsphaltTex;
uniform highp mat4 uShadowMats[3];
uniform int uActiveCascades;
uniform highp vec3 uCamEye;
uniform vec3 uSunDir;
uniform float uOvercast;
uniform float uFogFar;
${CoachLights.MIST}
${CoachLights.BEAM}
uniform float uWetSheen;
uniform highp float uFlowTime;

in highp vec3 vWorldPos;
in vec3 vNormal;
in highp vec2 vRoadUv;
in vec3 vColor;
flat in float vMatId;
in highp float vDist;

out vec4 fragColor;

float sampleRoadCsmShadow(highp vec3 wp, highp float viewDist) {
    if (uActiveCascades <= 0 || viewDist > 80.0) return 1.0;
    int cIdx = (viewDist > 24.0 && uActiveCascades >= 2) ? 1 : 0;

    highp vec4 lp = uShadowMats[cIdx] * vec4(wp + vec3(0.0, 0.12, 0.0), 1.0);
    highp vec3 proj = lp.xyz / max(lp.w, 0.0001) * 0.5 + 0.5;
    if (proj.x < 0.01 || proj.x > 0.99 || proj.y < 0.01 || proj.y > 0.99 || proj.z > 0.998) return 1.0;

    vec2 tileOff = (cIdx == 0) ? vec2(0.0, 0.0) : vec2(0.5, 0.0);
    vec2 baseUv = tileOff + proj.xy * 0.5;
    float bias = (cIdx == 0) ? 0.0015 : 0.0028;
    float texel = 1.0 / 1536.0;

    float lit = (proj.z - bias <= texture(uShadowAtlas, baseUv).r) ? 1.0 : 0.0;
    lit += (proj.z - bias <= texture(uShadowAtlas, baseUv + vec2(texel, texel)).r) ? 1.0 : 0.0;
    return mix(0.40, 1.0, lit * 0.5);
}

void main() {
    int matId = int(vMatId + 0.5);
    highp vec2 wp = vWorldPos.xz;
    vec4 nMacro = texture(uSplatAtlas, wp * 0.026);
    vec4 nFine = texture(uSplatAtlas, wp * 0.42 + vec2(0.13, 0.57));
    vec4 nMicro = texture(uSplatAtlas, wp * 2.40);

    float detailFade = 1.0 - smoothstep(22.0, 150.0, float(vDist));
    vec3 albedo = vColor;
    float roughness = 0.80;
    float wetFactor = 0.0;
    float specScale = 0.14;
    vec3 bump = vec3(0.0);

    float asphaltMask = 0.0;
    if (matId == 0 || matId == 11) {
        // MAT_ASPHALT: Clean matte-satin black asphalt using seamlessly tileable mipmapped mineral texture.
        // Dual non-commensurate world scales (one rotated 37 deg) prevent any repeating checker/grid artifact.
        asphaltMask = 1.0;
        highp vec2 uvA = wp * 0.24;
        highp vec2 uvB = vec2(wp.x * 0.068 - wp.y * 0.051, wp.x * 0.051 + wp.y * 0.068);
        vec3 texA = texture(uAsphaltTex, uvA).rgb;
        vec3 texB = texture(uAsphaltTex, uvB).rgb;

        float fineGrain = (texA.r - 0.5) * 0.14 * detailFade;
        float microAggregate = (texA.g - 0.5) * 0.10 * detailFade;
        float macroTone = (texB.b - 0.5) * 0.08;

        // Subtle world-space mineral variation for uniform seamless asphalt across all roads & junctions
        float microWear = (texB.r - 0.5) * 0.05;

        // Clean neutral deep black asphalt (~#161719) with zero blue cast, zero seams, and uniform texel density
        vec3 baseBlack = vec3(0.082, 0.083, 0.085);
        albedo = baseBlack * (1.0 + fineGrain + microAggregate + macroTone + microWear);
        wetFactor = 0.0;
        roughness = 0.88;
        specScale = 0.06;
        bump = vec3(
            (texA.r - 0.5) * 0.06,
            0.0,
            (texA.g - 0.5) * 0.06
        );
        if (matId == 0 && wp.y < -5398.0 && wp.x > 2500.0) {
            float across = abs(vRoadUv.x);
            float shoulder = smoothstep(0.78, 1.0, across + 0.07 * (nFine.r - 0.5));
            float polish = 1.0 - smoothstep(0.055, 0.18, abs(abs(across - 0.5) - 0.21));
            float grain = 0.84 + 0.27 * texA.g + 0.18 * (texB.r - 0.5);
            albedo = mix(vec3(0.142,0.148,0.149), vec3(0.098,0.103,0.105), polish * 0.67) * grain;
            albedo = mix(albedo, vec3(0.28,0.205,0.139), shoulder * nMacro.r * 0.63);
            roughness = 0.89 - polish * 0.16;
            bump *= 2.2;
        }
        if (matId == 11) {
            // Blend from roadway black asphalt into a clean concrete terminal apron inside the gate.
            asphaltMask = 0.0;
            float intoApron = smoothstep(0.08, 1.0, vRoadUv.y);
            float blockX = abs(fract(wp.x * 1.0) - 0.5);
            float blockZ = abs(fract(wp.y * 1.0) - 0.5);
            float joint = smoothstep(0.46, 0.5, max(blockX, blockZ));
            vec3 apronPavers = vec3(0.24, 0.25, 0.26) * (0.90 + texA.r * 0.14 - joint * 0.12);
            albedo = mix(albedo, apronPavers, intoApron);
            bump *= 1.0 - intoApron;
        }
    } else if (matId == 1) {
        // MAT_PAINT: Crisp anti-aliased thermoplastic white/yellow lane, edge & double-yellow lines
        asphaltMask = 1.0;
        float uEdge = min(float(vRoadUv.x), 1.0 - float(vRoadUv.x));
        float fw = max(fwidth(float(vRoadUv.x)), 0.002);
        float edgeAA = smoothstep(0.0, fw * 1.25, uEdge);
        vec3 texA = texture(uAsphaltTex, wp * 0.24).rgb;
        float microGrain = (texA.r - 0.5) * 0.04 * detailFade;
        vec3 paintCol = vColor * (0.98 + microGrain);
        vec3 edgeBlack = vec3(0.082, 0.083, 0.085);
        albedo = mix(edgeBlack, paintCol, edgeAA);
        roughness = 0.72;
        specScale = 0.08;
    } else if (matId == 2) {
        // MAT_KERB: Weathered Kerala granite or black/yellow painted highway kerb blocks with joints & chipping
        float joint = 1.0 - smoothstep(0.0, 0.042, abs(fract(float(vRoadUv.y) * 0.95) - 0.5));
        float baseGrime = (1.0 - smoothstep(0.0, 0.38, float(vRoadUv.x))) * 0.36;
        float paintChip = smoothstep(0.62, 0.88, nFine.r * 0.55 + nMicro.b * 0.45) * detailFade;
        albedo = vColor * (0.90 + (nFine.b - 0.5) * 0.20 * detailFade);
        albedo = mix(albedo, vec3(0.42, 0.41, 0.39), paintChip * 0.26);
        albedo = mix(albedo, vec3(0.32, 0.26, 0.20), baseGrime);
        albedo *= (1.0 - joint * 0.40 * detailFade);
        roughness = 0.86;
    } else if (matId == 6) {
        // MAT_MEDIAN: Organic planter soil/grass/dry patches OR precast NJ concrete barriers OR galvanized W-beam steel
        float isGalvMetal = step(0.62, vColor.r) * step(vColor.r * 0.96, vColor.b);
        float isOrganicGreen = step(vColor.r * 0.94, vColor.g) * step(vColor.b * 1.14, vColor.g);
        float isWarmSoil = step(vColor.b * 1.18, vColor.r) * (1.0 - step(0.70, vColor.g));
        float isPlanter = clamp(isOrganicGreen + isWarmSoil, 0.0, 1.0);

        // 1. Planter top: mixed lush Bermuda grass, warm Kerala red-brown soil & dry straw patches
        float soilPatch = smoothstep(0.48, 0.78, nMacro.r * 0.58 + nFine.r * 0.42);
        float dryStraw = smoothstep(0.58, 0.84, nMacro.b * 0.50 + nFine.b * 0.50);
        vec3 lushGrass = vColor * (0.88 + (nFine.g - 0.5) * 0.28 * detailFade);
        vec3 soilCol = vec3(0.28, 0.17, 0.105) * (0.86 + (nMicro.r - 0.5) * 0.24);
        vec3 dryCol = vec3(0.44, 0.38, 0.21) * (0.90 + (nFine.b - 0.5) * 0.18);
        vec3 planterAlbedo = mix(lushGrass, soilCol, soilPatch * 0.62);
        planterAlbedo = mix(planterAlbedo, dryCol, dryStraw * 0.34);

        // 2. Precast NJ concrete barrier & gutters: 4m panel seams, weathered streak grime, concrete aggregate
        float panelJoint = 1.0 - smoothstep(0.0, 0.032, abs(fract(float(vRoadUv.y) * 0.25) - 0.5));
        float toeGrime = (1.0 - smoothstep(0.0, 0.32, float(vRoadUv.x))) * 0.36;
        float concreteVar = 0.92 + (nFine.b - 0.5) * 0.18 + (nMicro.r - 0.5) * 0.10;
        vec3 njAlbedo = vColor * concreteVar * (1.0 - panelJoint * 0.42 * detailFade);
        njAlbedo = mix(njAlbedo, vec3(0.24, 0.21, 0.18), toeGrime);

        // 3. Galvanized W-beam crash barrier: metallic zinc sparkle & longitudinal corrugation shading
        float wRib = sin(clamp(float(vRoadUv.x), 0.0, 1.0) * 9.42477) * 0.12;
        vec3 metalAlbedo = vColor * (0.90 + wRib + (nMicro.b - 0.5) * 0.14 * detailFade);

        albedo = mix(mix(njAlbedo, metalAlbedo, isGalvMetal), planterAlbedo, isPlanter);
        roughness = mix(mix(0.78, 0.34, isGalvMetal), 0.92, isPlanter);
        specScale = mix(mix(0.14, 0.58, isGalvMetal), 0.06, isPlanter);
        bump = mix(
            vec3((nFine.r - 0.5) * 0.18, 0.0, (nMicro.g - 0.5) * 0.16),
            vec3((nFine.r - 0.5) * 0.32, 0.0, (nMicro.r - 0.5) * 0.32),
            isPlanter
        );
    } else if (matId == 3) {
        // MAT_FOOTPATH: Realistic Kerala interlocking concrete block pavers (staggered terracotta & warm grey blocks)
        highp vec2 fpUv = vec2(float(vRoadUv.x) * 4.5, float(vRoadUv.y) * 3.8);
        float rowIdx = floor(fpUv.y);
        highp vec2 stUv = vec2(fpUv.x + mod(rowIdx, 2.0) * 0.5, fpUv.y);
        vec2 cellId = floor(stUv);
        vec2 cellF = fract(stUv);
        float edgeBevel = min(min(cellF.x, 1.0 - cellF.x), min(cellF.y, 1.0 - cellF.y));
        float paverJoint = 1.0 - smoothstep(0.03, 0.11, edgeBevel);
        float blockHash = fract(sin(dot(cellId, vec2(12.9898, 78.233))) * 43758.5453);
        vec3 blockTint = mix(vec3(0.84, 0.78, 0.72), vec3(0.96, 0.68, 0.56), step(0.48, blockHash));
        blockTint *= (0.90 + 0.18 * fract(blockHash * 7.3));
        float dustGrit = (nFine.b - 0.5) * 0.16 + (nMicro.r - 0.5) * 0.12;
        albedo = vColor * blockTint * (0.96 + dustGrit * detailFade);
        albedo = mix(albedo, vec3(0.24, 0.22, 0.20), paverJoint * 0.52 * detailFade);
        roughness = 0.84;
        bump = vec3(
            ((nFine.r - 0.5) * 0.16 - paverJoint * 0.12),
            0.0,
            ((nFine.g - 0.5) * 0.16 - paverJoint * 0.12)
        );
    } else if (matId == 10) {
        highp vec2 studs = vec2(vRoadUv.x * 6.0, vRoadUv.y * 10.0);
        vec2 cell = fract(studs) - 0.5;
        float radius = length(cell);
        float coverage = 1.0 - smoothstep(0.23, 0.34 + fwidth(radius), radius);
        albedo = vec3(0.64, 0.47, 0.17) * (0.9 + 0.14 * nFine.b + 0.08 * coverage);
        roughness = 0.85;
        bump = 0.2 * coverage * vec3(-cell.x, 0.0, -cell.y);
    } else if (matId == 4) {
        // MAT_DRAIN_SLAB: Realistic Kerala stormwater drain trough & concrete/laterite slab covers with moss & silt
        float u = clamp(float(vRoadUv.x), 0.0, 1.0);
        float slabJoint = 1.0 - smoothstep(0.0, 0.048, abs(fract(float(vRoadUv.y) * 0.78) - 0.5));
        float slotCycle = fract(float(vRoadUv.y) * 0.28);
        float inletSlot = smoothstep(0.42, 0.44, slotCycle) * (1.0 - smoothstep(0.54, 0.56, slotCycle))
                        * smoothstep(0.18, 0.26, u) * (1.0 - smoothstep(0.74, 0.82, u));
        // Darkened damp trough center & mossy silt edges
        float troughDepth = sin(u * 3.14159);
        float mossEdge = smoothstep(0.62, 0.92, nFine.g) * (1.0 - troughDepth * 0.65);
        albedo = vColor * (0.84 + (nFine.b - 0.5) * 0.22 * detailFade);
        albedo *= mix(1.0, 0.66, troughDepth * 0.55);
        albedo = mix(albedo, vec3(0.17, 0.25, 0.11), mossEdge * 0.52);
        albedo *= (1.0 - slabJoint * 0.44 * detailFade);
        albedo = mix(albedo, vec3(0.04, 0.04, 0.05), inletSlot * 0.90);
        roughness = mix(0.84, 0.48, troughDepth * uWetSheen);
        bump = vec3((nFine.r - 0.5) * 0.22, 0.0, (nMicro.g - 0.5) * 0.18);
    } else if (matId == 5) {
        // MAT_LATERITE_SHOULDER: Realistic Kerala red-laterite & mud shoulder with dust, small stones, ruts & grass edge
        float u = clamp(float(vRoadUv.x), 0.0, 1.0);
        // Subtle dusty compacted red-ochre earth near the kerb -> damp mud -> rocky laterite -> irregular grass tufts
        vec3 dustyLaterite = vec3(0.46, 0.27, 0.16);
        vec3 deepLaterite  = vec3(0.32, 0.16, 0.095);
        vec3 dampMud       = vec3(0.20, 0.145, 0.105);
        vec3 smallStones   = vec3(0.48, 0.43, 0.36);
        vec3 vergeGrass    = mix(vec3(0.14, 0.28, 0.08), vec3(0.26, 0.38, 0.12), nFine.g);

        float stoneSpecks = smoothstep(0.66, 0.84, nMicro.r * 0.62 + nFine.b * 0.38);
        float fineDust    = (1.0 - smoothstep(0.0, 0.45, u)) * (0.45 + 0.55 * nFine.r);
        float mudPatch    = smoothstep(0.50, 0.82, nMacro.a * 0.58 + nFine.a * 0.42);
        float wheelRut    = exp(-pow((u - 0.26) * 5.2, 2.0)) * 0.32;
        float grassEdge   = smoothstep(0.48, 0.96, u + (nFine.g - 0.5) * 0.28) * smoothstep(0.30, 0.72, nMacro.g * 0.50 + nFine.g * 0.50);

        albedo = mix(deepLaterite, dustyLaterite, clamp(nMacro.r * 0.55 + nFine.b * 0.45 + fineDust * 0.35, 0.0, 1.0));
        albedo *= (0.86 + (nMicro.b - 0.5) * 0.26 * detailFade);
        albedo = mix(albedo, dampMud, clamp(mudPatch * 0.65 + wheelRut, 0.0, 0.82));
        albedo = mix(albedo, smallStones, stoneSpecks * 0.58 * detailFade);
        albedo = mix(albedo, vergeGrass, grassEdge * 0.86);
        roughness = mix(0.94, 0.58, mudPatch * 0.65);
        bump = vec3(
            ((nFine.r - 0.5) * 0.34 + (nMicro.r - 0.5) * 0.26),
            0.0,
            ((nFine.g - 0.5) * 0.34 + (nMicro.g - 0.5) * 0.26)
        );
    } else if (matId == 7) {
        float wear = smoothstep(0.58, 0.88, nFine.r * nMicro.b) * 0.35;
        albedo = mix(vColor, vec3(0.18, 0.19, 0.20), wear);
        roughness = 0.68;
    } else if (matId == 13 || matId == 14) {
        // Warp different scales independently to break up repeating ground tiles.
        highp vec2 hill = mat2(0.8,0.6,-0.6,0.8) * wp;
        vec3 patchNoise = texture(uAsphaltTex, hill * 0.0032).rgb;
        vec3 fern = texture(uAsphaltTex, hill * 0.032 + patchNoise.rg * 0.035).rgb;
        float cover = clamp(0.47 + (patchNoise.b-0.5)*1.15 + (fern.r-0.5)*0.68,0.0,1.0);
        float fleck = nFine.g * 0.58 + nMicro.r * 0.42;
        float cliff = smoothstep(0.11,0.38,1.0-vNormal.y + (fern.b-0.5)*0.14);
        vec3 undergrowth = mix(vec3(0.046,0.101,0.063),vec3(0.168,0.249,0.089),cover);
        vec3 outcrop = mix(vec3(0.116,0.103,0.079),vec3(0.32,0.277,0.217),fern.g);
        albedo = mix(undergrowth,outcrop,cliff);
        if (matId == 14) {
            // Terraces follow the same contour interval as the close-up hedges.
            highp float row = vWorldPos.y / 1.15 + (fern.r - 0.5) * 0.39 + (patchNoise.g-0.5)*0.28;
            float crest = abs(fract(row + 0.5) - 0.5);
            float leaf = 1.0 - smoothstep(0.08,0.48,crest);
            leaf = mix(leaf,0.68,smoothstep(0.17,0.48,fwidth(row)));
            vec3 tips = mix(vec3(0.061,0.143,0.053),vec3(0.182,0.284,0.079),cover);
            albedo = mix(vec3(0.058,0.098,0.043),tips,leaf);
        }
        albedo *= 0.83 + 0.32 * fern.b + (fleck - 0.5) * detailFade * 0.34;
        bump = vec3(nFine.r-0.5,0.0,nFine.g-0.5) * 0.33;
        roughness = 0.95;
    } else if (matId == 15) {
        // Staggered rough stone courses, with damp joints and a lighter coping.
        highp float along = abs(vNormal.x) > abs(vNormal.z) ? wp.y : wp.x;
        highp float course = vWorldPos.y * 3.6 + (nFine.g-0.5)*0.08;
        highp vec2 block = vec2(along * 1.63 + mod(floor(course),2.0)*0.5,course);
        vec2 edge = abs(fract(block)-0.5);
        float joint = smoothstep(0.415,0.493,max(edge.x,edge.y));
        float shade = texture(uSplatAtlas, floor(block)*0.043).r;
        vec3 rock = mix(vec3(0.13,0.13,0.118),vec3(0.32,0.286,0.239),shade);
        rock = mix(rock,vec3(0.088,0.116,0.047),smoothstep(0.55,0.76,nMacro.g*0.6+nFine.b*0.4));
        albedo = mix(rock,vec3(0.39,0.38,0.32),step(0.88,vNormal.y));
        albedo *= (0.79+nMicro.g*0.38)*(1.0-joint*0.48*detailFade);
        roughness = 0.91;
    } else if (matId == 16) {
        albedo = mix(vec3(0.114,0.098,0.079),vec3(0.323,0.264,0.185),nFine.b);
        albedo *= 0.69 + 0.58*nMicro.g;
        roughness = 0.94;
    } else if (matId == 17) {
        // Counter-moving ripples break up the reflection of the cloud deck.
        highp vec2 river = mat2(.8,.6,-.6,.8)*wp;
        vec2 a = texture(uAsphaltTex,river*vec2(.052,.17)+uFlowTime*vec2(.014,.024)).rg;
        vec2 b = texture(uAsphaltTex,river*vec2(.12,.065)-uFlowTime*vec2(.019,.007)).gr;
        vec2 ripple = (a+b-1.0)*.32;
        bump = vec3(ripple.x,0.0,ripple.y);
        albedo = mix(vec3(.022,.086,.082),vec3(.105,.216,.174),a.r*.55+b.g*.45);
        roughness = .23;
        specScale = .24;
        wetFactor = .85;
    } else if (matId == 18 || matId == 19) {
        // Cross-stream axes and crest levels of the two baked escarpments.
        bool west = wp.x < 15200.0;
        highp vec2 across = west ? vec2(.893,-.450) : vec2(-.821,-.571);
        highp vec2 local = wp - (west ? vec2(14920.,-10406.) : vec2(15440.,-10776.));
        highp float drop = max(.0,(west ? 163.3 : 192.0) - vWorldPos.y);
        // Inverse travel time for a stream accelerating down a rough slope.
        // Constant texture phase moves down the face, stretching as it falls.
        highp float travel = (sqrt(6.25 + 7.2*drop) - 2.5) / 3.6;
        highp float phase = travel - uFlowTime;
        highp float crossFlow = dot(local,across);
        float eddy = texture(uAsphaltTex,vec2(crossFlow*.09,drop*.055-uFlowTime*.065)).b - .5;
        crossFlow += eddy*.48;
        float surge = texture(uAsphaltTex,vec2(crossFlow*.10,phase*.42)).b;
        float ribbons = texture(uAsphaltTex,vec2(crossFlow*.18,phase*.086)).r;
        float beads = texture(uAsphaltTex,vec2(crossFlow*.17,phase*.096+travel*.024)).g;
        float air = smoothstep(.24,.74,.45*surge+.39*ribbons+.16*beads);
        float impact = smoothstep(.27,.76,beads*.42+surge*.58);
        float pool = smoothstep((west ? 30.0 : 38.0)+eddy*3.0,west ? 35.0 : 43.0,drop);
        float froth = matId == 19 ? .53+.46*impact : mix(air,.54+.46*impact,pool);
        albedo = mix(vec3(.135,.264,.285),vec3(.94,.985,.99),froth);
        albedo += (beads-.5)*.22;
        bump = vec3(ribbons-.5,.0,beads-.5)*.24;
        roughness = .56;
        specScale = .08;
    } else if (matId == 12) {
        // Project vertically on escarpments and piers to avoid stretching the ground UVs.
        highp vec2 stoneUv = abs(vNormal.x) > abs(vNormal.z) ? vWorldPos.zy : vWorldPos.xy;
        vec3 rock = texture(uAsphaltTex, stoneUv*.17).rgb;
        float wall = 1.0 - smoothstep(.28,.78,abs(vNormal.y));
        albedo = vColor * mix(0.55 + nMacro.g*.36 + nFine.r*.43, .52 + rock.r*.87, wall);
        bump = vec3(rock.g-.5,rock.r-.5,rock.b-.5)*wall*.40;
        if (vColor.g > vColor.r * 1.14 && vColor.b < 0.3) {
            vec3 shoots = texture(uAsphaltTex, wp*.21 + vWorldPos.y*.14).rgb;
            float tuft = smoothstep(.29,.71,shoots.r*.54 + shoots.g*.46);
            albedo = mix(vec3(.041,.099,.039),vec3(.172,.277,.067),tuft) *
                     (0.63 + 0.37*abs(vNormal.y)) * (0.79 + 0.36*nMacro.g);
            bump = vec3(shoots.r-.5,0.0,shoots.g-.5)*.64;
        }
        roughness = 0.87;
    } else if (matId == 8) {
        float jx = 1.0 - smoothstep(0.0, 0.018, abs(fract(wp.x * 0.22) - 0.5));
        float jz = 1.0 - smoothstep(0.0, 0.018, abs(fract(wp.y * 0.22) - 0.5));
        albedo = vColor * (0.93 + (nFine.b - 0.5) * 0.14) * (1.0 - max(jx, jz) * 0.32 * detailFade);
        roughness = 0.76;
    } else {
        // MAT_PLAZA: Lush planted traffic-island & Maidan grass lawns OR granite/paver plaza
        float isGrassLawn = smoothstep(0.01, 0.10, vColor.g - max(vColor.r * 0.82, vColor.b));
        float isLateriteEarth = smoothstep(0.04, 0.16, vColor.r - vColor.b) * (1.0 - isGrassLawn);
        vec3 grassBase = mix(vec3(0.16, 0.34, 0.10), vec3(0.28, 0.46, 0.15), clamp(nMacro.g * 0.55 + nFine.g * 0.45, 0.0, 1.0));
        float cloverPatch = smoothstep(0.54, 0.82, nFine.r * 0.50 + nMicro.g * 0.50);
        vec3 grassCol = mix(grassBase, vec3(0.22, 0.39, 0.12), cloverPatch * 0.45) * (0.88 + (nMicro.b - 0.5) * 0.24 * detailFade);
        vec3 earthCol = mix(grassBase, vColor * (0.88 + (nFine.b - 0.5) * 0.20), 0.35);
        float stoneJx = 1.0 - smoothstep(0.0, 0.035, abs(fract(wp.x * 0.55) - 0.5));
        float stoneJz = 1.0 - smoothstep(0.0, 0.035, abs(fract(wp.y * 0.55) - 0.5));
        vec3 stoneCol = vColor * (0.90 + (nFine.b - 0.5) * 0.18 * detailFade) * (1.0 - max(stoneJx, stoneJz) * 0.28 * detailFade);
        albedo = mix(mix(stoneCol, earthCol, isLateriteEarth), grassCol, isGrassLawn);
        roughness = mix(0.82, 0.92, max(isLateriteEarth, isGrassLawn));
        bump = vec3((nFine.r - 0.5) * 0.22, 0.0, (nFine.g - 0.5) * 0.22);
    }

    vec3 N = normalize(vNormal + bump * detailFade);
    vec3 V = normalize(vec3(uCamEye - vWorldPos));
    vec3 L = normalize(uSunDir);
    vec3 H = normalize(L + V);

    float ndl = max(dot(N, L), 0.0);
    float shadow = sampleRoadCsmShadow(vWorldPos, vDist);
    vec3 skyAmbient = mix(vec3(0.22, 0.23, 0.22), vec3(0.42, 0.48, 0.54), N.y * 0.5 + 0.5);
    vec3 neutralAmbient = mix(vec3(0.24, 0.24, 0.24), vec3(0.44, 0.44, 0.44), N.y * 0.5 + 0.5);
    vec3 envAmbient = mix(skyAmbient, neutralAmbient, asphaltMask) * (1.0 - uOvercast * 0.10);
    vec3 sunCol = mix(vec3(1.16, 1.09, 0.98), vec3(0.66, 0.68, 0.70), uOvercast);

    float omv = 1.0 - max(dot(N, V), 0.0);
    float omv2 = omv * omv;
    float fresnel = omv2 * omv2;
    float specPower = mix(16.0, 64.0, 1.0 - roughness);
    float sunSpec = pow(max(dot(N, H), 0.0), specPower) * mix(0.04, specScale, 1.0 - roughness) * shadow;
    vec3 envRefl = texture(uEnvCube, reflect(-V, N)).rgb;
    float reflStrength = (1.0 - asphaltMask) * clamp((1.0 - roughness) * fresnel * 0.34 + wetFactor * (0.10 + 0.32 * fresnel), 0.0, 0.42);

    vec3 lit = albedo * (envAmbient + sunCol * ndl * shadow) + sunCol * sunSpec;
    // Cloudy skylight softens cast shadows and water highlights without emission.
    vec3 diffuseSky = albedo * vec3(.68,.73,.76) * (.86 + .14*N.y);
    lit = mix(lit, diffuseSky, uHillMist * .66);
    envRefl = mix(envRefl, vec3(.56,.64,.68), uHillMist);
    lit = mix(lit, envRefl * 0.85, reflStrength);

    vec3 horizonCol = mix(vec3(0.76, 0.85, 0.89), vec3(0.72, 0.76, 0.79), uOvercast);
    float fogT = clamp((float(vDist) - 110.0) / max(uFogFar - 110.0, 280.0), 0.0, 1.0);
    float fog = 1.0 - exp(-fogT * fogT * 2.85);
    float cloud = cloudOpacity(float(vDist));
    // Aerated water scatters skylight in all directions. Hard per-triangle
    // lighting here made each rock ledge look like a separate shelf of water.
    if (matId == 18 || matId == 19) {
        lit = mix(lit, albedo * vec3(.88,.936,.96) * (.9+.1*shadow), .90);
    }
    lit *= 1.0 - .19*uHillMist;
    lit += lightSurface(vWorldPos, N, albedo, matId == 1 ? 1.52 : 1.0);
    horizonCol = mix(horizonCol, vec3(.715,.76,.785), uHillMist);
    fragColor = vec4(mix(lit, horizonCol, max(clamp(fog, 0.0, 0.95), cloud)), 1.0);
}
"""
    }

    private var skyProg = 0
    private var terrainProg = 0
    private var roadPbrProg = 0

    private var skyQuadVbo = 0
    private var terrainVbo = 0
    private var terrainIbo = 0
    private var terrainIndexCount = 0

    var splatAtlasTexId = 0
        private set
    var envCubemapTexId = 0
        private set
    var asphaltTexId = 0
        private set

    // Sky uniforms
    private var uSkyCamRight = -1
    private var uSkyCamUp = -1
    private var uSkyCamFwd = -1
    private var uSkyInvProj = -1
    private var uSkySunDir = -1
    private var uSkyTime = -1
    private var uSkyOvercast = -1
    private var uSkyNoiseTex = -1

    // Terrain uniforms
    private var uTerOrigin = -1
    private var uTerExtent = -1
    private var uTerCamEye = -1
    private var uTerCamRight = -1
    private var uTerCamUp = -1
    private var uTerCamFwd = -1
    private var uTerProj = -1
    private var uTerSplat = -1
    private var uTerCube = -1
    private var uTerShadow = -1
    private var uTerShadowMats = -1
    private var uTerCascades = -1
    private var uTerSunDir = -1
    private var uTerOvercast = -1
    private var uTerBeam = -1
    private var uTerHillMist = -1
    private var uTerFogFar = -1

    // Road PBR uniforms
    private var uRoadCamEye = -1
    private var uRoadCamRight = -1
    private var uRoadCamUp = -1
    private var uRoadCamFwd = -1
    private var uRoadProj = -1
    private var uRoadSplat = -1
    private var uRoadCube = -1
    private var uRoadShadow = -1
    private var uRoadAsphalt = -1
    private var uRoadShadowMats = -1
    private var uRoadCascades = -1
    private var uRoadSunDir = -1
    private var uRoadOvercast = -1
    private var uRoadBeam = -1
    private var uRoadHillMist = -1
    var flowTime = 0f
    private var uFlowTime = -1
    private var uRoadFogFar = -1
    private var uRoadWetSheen = -1

    fun resetGpuHandles() {
        skyProg = 0; terrainProg = 0; roadPbrProg = 0
        skyQuadVbo = 0; terrainVbo = 0; terrainIbo = 0; terrainIndexCount = 0
        splatAtlasTexId = 0; envCubemapTexId = 0; asphaltTexId = 0
    }

    fun initGl(
        context: Context,
        maxAnisotropy: Float,
        prebakedSplat: SceneryCompressedTexHelper.PrebakedCompressedTexArray? = null
    ) {
        val progs = GlShaderProgramCache.getOrCompileBatch(
            listOf(
                GlShaderProgramCache.ShaderSpec("env_sky", ATMOSPHERIC_SKY_VS, ATMOSPHERIC_SKY_FS),
                GlShaderProgramCache.ShaderSpec("env_terrain", TERRAIN_SPLAT_VS, TERRAIN_SPLAT_FS),
                GlShaderProgramCache.ShaderSpec("env_road_pbr", ROAD_PBR_VS, ROAD_PBR_FS)
            )
        )
        skyProg = progs[0]
        terrainProg = progs[1]
        roadPbrProg = progs[2]

        cacheUniforms()
        uploadSkyQuad()
        buildRadiallyGradedTerrainGrid()
        splatAtlasTexId = loadSplatAtlasTexture(context, maxAnisotropy, prebakedSplat)
        asphaltTexId = bakeCleanAsphaltTexture(maxAnisotropy)
        envCubemapTexId = bakeTropicalAmbientCubemap()
    }

    private fun cacheUniforms() {
        if (skyProg != 0) {
            uSkyCamRight = GLES30.glGetUniformLocation(skyProg, "uCamRight")
            uSkyCamUp = GLES30.glGetUniformLocation(skyProg, "uCamUp")
            uSkyCamFwd = GLES30.glGetUniformLocation(skyProg, "uCamFwd")
            uSkyInvProj = GLES30.glGetUniformLocation(skyProg, "uInvProjScale")
            uSkySunDir = GLES30.glGetUniformLocation(skyProg, "uSunDir")
            uSkyTime = GLES30.glGetUniformLocation(skyProg, "uTimeSec")
            uSkyOvercast = GLES30.glGetUniformLocation(skyProg, "uOvercast")
            uSkyNoiseTex = GLES30.glGetUniformLocation(skyProg, "uNoiseTex")
        }
        if (terrainProg != 0) {
            uTerOrigin = GLES30.glGetUniformLocation(terrainProg, "uGridOriginXZ")
            uTerExtent = GLES30.glGetUniformLocation(terrainProg, "uExtentScale")
            uTerCamEye = GLES30.glGetUniformLocation(terrainProg, "uCamEye")
            uTerCamRight = GLES30.glGetUniformLocation(terrainProg, "uCamRight")
            uTerCamUp = GLES30.glGetUniformLocation(terrainProg, "uCamUp")
            uTerCamFwd = GLES30.glGetUniformLocation(terrainProg, "uCamFwd")
            uTerProj = GLES30.glGetUniformLocation(terrainProg, "uProjParams")
            uTerSplat = GLES30.glGetUniformLocation(terrainProg, "uSplatAtlas")
            uTerCube = GLES30.glGetUniformLocation(terrainProg, "uEnvCube")
            uTerShadow = GLES30.glGetUniformLocation(terrainProg, "uShadowAtlas")
            uTerShadowMats = GLES30.glGetUniformLocation(terrainProg, "uShadowMats")
            uTerCascades = GLES30.glGetUniformLocation(terrainProg, "uActiveCascades")
            uTerSunDir = GLES30.glGetUniformLocation(terrainProg, "uSunDir")
            uTerOvercast = GLES30.glGetUniformLocation(terrainProg, "uOvercast")
            uTerBeam = GLES30.glGetUniformLocation(terrainProg, "uBeam[0]")
            uTerHillMist = GLES30.glGetUniformLocation(terrainProg, "uHillMist")
            uTerFogFar = GLES30.glGetUniformLocation(terrainProg, "uFogFar")
        }
        if (roadPbrProg != 0) {
            uRoadCamEye = GLES30.glGetUniformLocation(roadPbrProg, "uCamEye")
            uRoadCamRight = GLES30.glGetUniformLocation(roadPbrProg, "uCamRight")
            uRoadCamUp = GLES30.glGetUniformLocation(roadPbrProg, "uCamUp")
            uRoadCamFwd = GLES30.glGetUniformLocation(roadPbrProg, "uCamFwd")
            uRoadProj = GLES30.glGetUniformLocation(roadPbrProg, "uProjParams")
            uRoadSplat = GLES30.glGetUniformLocation(roadPbrProg, "uSplatAtlas")
            uRoadCube = GLES30.glGetUniformLocation(roadPbrProg, "uEnvCube")
            uRoadShadow = GLES30.glGetUniformLocation(roadPbrProg, "uShadowAtlas")
            uRoadAsphalt = GLES30.glGetUniformLocation(roadPbrProg, "uAsphaltTex")
            uRoadShadowMats = GLES30.glGetUniformLocation(roadPbrProg, "uShadowMats")
            uRoadCascades = GLES30.glGetUniformLocation(roadPbrProg, "uActiveCascades")
            uRoadSunDir = GLES30.glGetUniformLocation(roadPbrProg, "uSunDir")
            uRoadOvercast = GLES30.glGetUniformLocation(roadPbrProg, "uOvercast")
            uRoadBeam = GLES30.glGetUniformLocation(roadPbrProg, "uBeam[0]")
            uRoadHillMist = GLES30.glGetUniformLocation(roadPbrProg, "uHillMist")
            uFlowTime = GLES30.glGetUniformLocation(roadPbrProg, "uFlowTime")
            uRoadFogFar = GLES30.glGetUniformLocation(roadPbrProg, "uFogFar")
            uRoadWetSheen = GLES30.glGetUniformLocation(roadPbrProg, "uWetSheen")
        }
    }

    private fun uploadSkyQuad() {
        val verts = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val fb = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(verts); fb.position(0)
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        skyQuadVbo = ids[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, skyQuadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, verts.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    /**
     * Builds a 64x64 radially non-linear terrain mesh spanning [-1, +1] in XZ (scaled to terrainExtentM at draw time)
     * with dense vertex resolution near the camera/roads and wide coverage out to 2.0 km horizon!
     */
    private fun buildRadiallyGradedTerrainGrid() {
        val n = 64
        val verts = FloatArray((n + 1) * (n + 1) * 2)
        var vi = 0
        for (iz in 0..n) {
            val tz = (iz.toFloat() / n.toFloat()) * 2.0f - 1.0f
            val gz = if (tz >= 0f) tz.pow(1.85f) else -(-tz).pow(1.85f)
            for (ix in 0..n) {
                val tx = (ix.toFloat() / n.toFloat()) * 2.0f - 1.0f
                val gx = if (tx >= 0f) tx.pow(1.85f) else -(-tx).pow(1.85f)
                verts[vi++] = gx
                verts[vi++] = gz
            }
        }
        val indices = ShortArray(n * n * 6)
        var ii = 0
        for (iz in 0 until n) {
            for (ix in 0 until n) {
                val a = (iz * (n + 1) + ix).toShort()
                val b = (a + 1).toShort()
                val c = (a + (n + 1)).toShort()
                val d = (c + 1).toShort()
                indices[ii++] = a; indices[ii++] = c; indices[ii++] = b
                indices[ii++] = b; indices[ii++] = c; indices[ii++] = d
            }
        }
        terrainIndexCount = indices.size

        val ids = IntArray(2)
        GLES30.glGenBuffers(2, ids, 0)
        terrainVbo = ids[0]
        terrainIbo = ids[1]

        val fb = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(verts); fb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, terrainVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, verts.size * 4, fb, GLES30.GL_STATIC_DRAW)

        val sb = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        sb.put(indices); sb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, terrainIbo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, sb, GLES30.GL_STATIC_DRAW)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun loadSplatAtlasTexture(
        context: Context,
        maxAnisotropy: Float,
        prebakedSplat: SceneryCompressedTexHelper.PrebakedCompressedTexArray? = null
    ): Int {
        val readyEtc2 = prebakedSplat ?: if (StartupBinaryCache.isEnabled) {
            SceneryCompressedTexHelper.loadCachedTexArray(
                context = context,
                fileName = FILE_TERRAIN_SPLAT_ETC2,
                expectedInputHash = terrainSplatInputHash(context)
            )
        } else null
        if (readyEtc2 != null) {
            val compTexId = SceneryCompressedTexHelper.uploadPrebakedCompressedTex2D(
                prebaked = readyEtc2,
                maxAnisotropy = maxAnisotropy.coerceAtMost(4.0f),
                wrapMode = GLES30.GL_REPEAT
            )
            if (compTexId != 0) return compTexId
        }

        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)

        var uploaded = false
        try {
            context.assets.open("kerala_terrain_splat_atlas.png").use { stream ->
                val bmp = BitmapFactory.decodeStream(stream)
                if (bmp != null && bmp.width >= 512 && bmp.height >= 512) {
                    GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
                    bmp.recycle()
                    uploaded = true
                } else {
                    bmp?.recycle()
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Synthesizing crisp 1024x1024 organic splat detail atlas: ${t.message}")
        }

        if (!uploaded) {
            // Part 3C: Crisp tileable 1024x1024 multi-octave procedural RGBA detail texture
            // R = soil/biome FBM, G = grass/leaf fiber grain, B = crushed stone aggregate/gravel, A = moisture/litter
            val sz = 1024
            val buf = bakeProceduralSplatAtlasRgba(sz)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, sz, sz, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        }

        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        if (maxAnisotropy > 1.0f) {
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, maxAnisotropy.coerceAtMost(4.0f))
        }
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return texId
    }

    private fun tileHash(ix: Int, iy: Int, period: Int, seed: Int): Float {
        val x = ((ix % period) + period) % period
        val y = ((iy % period) + period) % period
        var h = x * 374761393 + y * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 65535.0f
    }

    private fun tileValueNoise(u: Float, v: Float, period: Int, seed: Int): Float {
        val fx = u * period
        val fy = v * period
        val ix = floor(fx).toInt()
        val iy = floor(fy).toInt()
        val tx = fx - ix
        val ty = fy - iy
        val sx = tx * tx * (3f - 2f * tx)
        val sy = ty * ty * (3f - 2f * ty)
        val n00 = tileHash(ix, iy, period, seed)
        val n10 = tileHash(ix + 1, iy, period, seed)
        val n01 = tileHash(ix, iy + 1, period, seed)
        val n11 = tileHash(ix + 1, iy + 1, period, seed)
        val nx0 = n00 + (n10 - n00) * sx
        val nx1 = n01 + (n11 - n01) * sx
        return nx0 + (nx1 - nx0) * sy
    }

    private fun bakeProceduralSplatAtlasRgba(sz: Int): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(sz * sz * 4).order(ByteOrder.nativeOrder())
        val inv = 1.0f / sz.toFloat()
        for (y in 0 until sz) {
            val v = y * inv
            for (x in 0 until sz) {
                val u = x * inv
                val r = (tileValueNoise(u, v, 8, 11) * 0.50f +
                    tileValueNoise(u, v, 24, 23) * 0.32f +
                    tileValueNoise(u, v, 64, 37) * 0.18f)
                val g = (tileValueNoise(u, v, 16, 47) * 0.42f +
                    tileValueNoise(u, v, 48, 59) * 0.34f +
                    tileValueNoise(u, v, 128, 71) * 0.24f)
                // High-frequency crisp gravel / stone aggregate grain for asphalt & laterite shoulders
                val b = (tileValueNoise(u, v, 32, 83) * 0.30f +
                    tileValueNoise(u, v, 96, 97) * 0.35f +
                    tileValueNoise(u, v, 256, 113) * 0.35f)
                val a = (tileValueNoise(u, v, 6, 131) * 0.55f +
                    tileValueNoise(u, v, 18, 149) * 0.30f +
                    tileValueNoise(u, v, 54, 167) * 0.15f)
                buf.put((r.coerceIn(0f, 1f) * 255f).toInt().toByte())
                buf.put((g.coerceIn(0f, 1f) * 255f).toInt().toByte())
                buf.put((b.coerceIn(0f, 1f) * 255f).toInt().toByte())
                buf.put((a.coerceIn(0f, 1f) * 255f).toInt().toByte())
            }
        }
        buf.flip()
        return buf
    }

    /**
     * Bakes a clean, seamlessly tileable 512x512 mineral-asphalt texture with full mipmaps and
     * anisotropic filtering so black roads never show checkerboard noise or blue shimmering.
     */
    private fun bakeCleanAsphaltTexture(maxAnisotropy: Float): Int {
        val sz = 512
        val buf = ByteBuffer.allocateDirect(sz * sz * 4).order(ByteOrder.nativeOrder())
        val inv = 1.0f / sz.toFloat()
        for (y in 0 until sz) {
            val v = y * inv
            for (x in 0 until sz) {
                val u = x * inv
                // R: fine compacted mineral grain (seamless periodic noise)
                val fine = (tileValueNoise(u, v, 32, 311) * 0.45f +
                    tileValueNoise(u, v, 96, 353) * 0.35f +
                    tileValueNoise(u, v, 192, 401) * 0.20f)
                // G: high-frequency micro stone aggregate speckles
                val micro = (tileValueNoise(u, v, 64, 467) * 0.42f +
                    tileValueNoise(u, v, 160, 521) * 0.36f +
                    tileHash(x, y, sz, 599) * 0.22f)
                // B: broad gentle bitumen tonal variation (zero grid/checker artifacts)
                val macro = (tileValueNoise(u, v, 6, 641) * 0.60f +
                    tileValueNoise(u, v, 14, 709) * 0.40f)
                buf.put((fine.coerceIn(0f, 1f) * 255f).toInt().toByte())
                buf.put((micro.coerceIn(0f, 1f) * 255f).toInt().toByte())
                buf.put((macro.coerceIn(0f, 1f) * 255f).toInt().toByte())
                buf.put(255.toByte())
            }
        }
        buf.flip()

        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, sz, sz, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        if (maxAnisotropy > 1.0f) {
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, maxAnisotropy.coerceAtMost(8.0f))
        }
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return texId
    }

    /**
     * Bakes a physically plausible 6-face Kerala tropical daylight ambient sky/ground cubemap (`GL_TEXTURE_CUBE_MAP`)
     * used for IBL ambient lighting and Fresnel specular reflections on asphalt, water, glass, and glossy leaves.
     */
    private fun bakeTropicalAmbientCubemap(): Int {
        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, texId)

        val size = 32
        val buf = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder())
        val sx = KeralaPostProcessGlPipeline.SUN_DIR[0]
        val sy = KeralaPostProcessGlPipeline.SUN_DIR[1]
        val sz = KeralaPostProcessGlPipeline.SUN_DIR[2]

        for (face in 0 until 6) {
            buf.clear()
            for (y in 0 until size) {
                val v = 1.0f - 2.0f * (y + 0.5f) / size
                for (x in 0 until size) {
                    val u = 2.0f * (x + 0.5f) / size - 1.0f
                    var dx: Float; var dy: Float; var dz: Float
                    when (face) {
                        0 -> { dx = 1f; dy = v; dz = -u }   // +X
                        1 -> { dx = -1f; dy = v; dz = u }   // -X
                        2 -> { dx = u; dy = 1f; dz = -v }   // +Y
                        3 -> { dx = u; dy = -1f; dz = v }   // -Y
                        4 -> { dx = u; dy = v; dz = 1f }    // +Z
                        else -> { dx = -u; dy = v; dz = -1f } // -Z
                    }
                    val invL = 1.0f / sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
                    dx *= invL; dy *= invL; dz *= invL

                    val sunDot = max(0f, dx * sx + dy * sy + dz * sz)
                    var r: Float; var g: Float; var b: Float
                    if (dy >= 0f) {
                        val t = dy.pow(0.55f)
                        r = 0.76f + (0.20f - 0.76f) * t
                        g = 0.84f + (0.48f - 0.84f) * t
                        b = 0.88f + (0.80f - 0.88f) * t
                        val sunGlow = sunDot.pow(12f) * 0.45f
                        r += sunGlow * 1.0f; g += sunGlow * 0.92f; b += sunGlow * 0.72f
                    } else {
                        // Warm Kerala red-laterite & lush foliage ground bounce
                        val t = (-dy).coerceIn(0f, 1f)
                        r = 0.56f + (0.28f - 0.56f) * t
                        g = 0.62f + (0.31f - 0.62f) * t
                        b = 0.60f + (0.20f - 0.60f) * t
                    }
                    buf.put((r.coerceIn(0f, 1f) * 255f).toInt().toByte())
                    buf.put((g.coerceIn(0f, 1f) * 255f).toInt().toByte())
                    buf.put((b.coerceIn(0f, 1f) * 255f).toInt().toByte())
                    buf.put(255.toByte())
                }
            }
            buf.flip()
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X + face,
                0, GLES30.GL_RGBA8, size, size, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf
            )
        }
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, 0)
        return texId
    }

    fun drawAtmosphericSkyDome(
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        simTimeSec: Float,
        overcastBlend: Float
    ) {
        if (skyProg == 0 || skyQuadVbo == 0) return
        // Draw sky AFTER opaque terrain, roads, buildings & trunks: DepthTest LEQUAL + DepthMask false rejects all occluded sky pixels via Early-Z!
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        GLES30.glUseProgram(skyProg)
        GLES30.glUniform3f(uSkyCamRight, right.x, right.y, right.z)
        GLES30.glUniform3f(uSkyCamUp, up.x, up.y, up.z)
        GLES30.glUniform3f(uSkyCamFwd, fwd.x, fwd.y, fwd.z)
        GLES30.glUniform2f(uSkyInvProj, 1.0f / projScaleX.coerceAtLeast(0.001f), 1.0f / projScaleY.coerceAtLeast(0.001f))
        val s = KeralaPostProcessGlPipeline.SUN_DIR
        GLES30.glUniform3f(uSkySunDir, s[0], s[1], s[2])
        GLES30.glUniform1f(uSkyTime, simTimeSec)
        GLES30.glUniform1f(uSkyOvercast, overcastBlend)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, splatAtlasTexId)
        GLES30.glUniform1i(uSkyNoiseTex, 0)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, skyQuadVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    fun drawTexturedTerrain(
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float,
        quality: GraphicsQualityPreset,
        postFx: KeralaPostProcessGlPipeline,
        overcastBlend: Float
    ) {
        if (terrainProg == 0 || terrainVbo == 0 || terrainIbo == 0) return

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        GLES30.glUseProgram(terrainProg)
        // Snap grid origin to 16m world increments to completely prevent vertex swimming
        val snapX = floor(camEye.x / 16.0f) * 16.0f
        val snapZ = floor(camEye.z / 16.0f) * 16.0f
        GLES30.glUniform2f(uTerOrigin, snapX, snapZ)
        GLES30.glUniform1f(uTerExtent, quality.terrainExtentM)
        GLES30.glUniform3f(uTerCamEye, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform3f(uTerCamRight, right.x, right.y, right.z)
        GLES30.glUniform3f(uTerCamUp, up.x, up.y, up.z)
        GLES30.glUniform3f(uTerCamFwd, fwd.x, fwd.y, fwd.z)
        GLES30.glUniform4f(uTerProj, projScaleX, projScaleY, depthA, depthB)

        val s = KeralaPostProcessGlPipeline.SUN_DIR
        GLES30.glUniform3f(uTerSunDir, s[0], s[1], s[2])
        GLES30.glUniform1f(uTerOvercast, overcastBlend)
        lamps.bind(uTerBeam)
        GLES30.glUniform1f(uTerHillMist, hillMist)
        GLES30.glUniform1f(uTerFogFar, quality.farClipM * 0.92f)
        GLES30.glUniform1i(uTerCascades, postFx.activeShadowCascades)
        if (postFx.activeShadowCascades > 0 && uTerShadowMats >= 0) {
            GLES30.glUniformMatrix4fv(uTerShadowMats, 3, false, postFx.lightMatrices, 0)
        }

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, splatAtlasTexId)
        GLES30.glUniform1i(uTerSplat, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, envCubemapTexId)
        GLES30.glUniform1i(uTerCube, 1)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (postFx.shadowAtlasTexId != 0) postFx.shadowAtlasTexId else splatAtlasTexId)
        GLES30.glUniform1i(uTerShadow, 2)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, terrainVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, terrainIbo)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, terrainIndexCount, GLES30.GL_UNSIGNED_SHORT, 0)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    /**
     * Binds the PBR Asphalt Road Shader for rendering the existing unmodified `roadVbo` chunks.
     * Caller draws `roadChunks` identically as before — zero road mesh or coordinate modifications.
     */
    fun bindRoadPbrProgram(
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float,
        quality: GraphicsQualityPreset,
        postFx: KeralaPostProcessGlPipeline,
        overcastBlend: Float
    ): Boolean {
        if (roadPbrProg == 0) return false
        GLES30.glUseProgram(roadPbrProg)
        GLES30.glUniform3f(uRoadCamEye, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform3f(uRoadCamRight, right.x, right.y, right.z)
        GLES30.glUniform3f(uRoadCamUp, up.x, up.y, up.z)
        GLES30.glUniform3f(uRoadCamFwd, fwd.x, fwd.y, fwd.z)
        GLES30.glUniform4f(uRoadProj, projScaleX, projScaleY, depthA, depthB)

        val s = KeralaPostProcessGlPipeline.SUN_DIR
        GLES30.glUniform3f(uRoadSunDir, s[0], s[1], s[2])
        GLES30.glUniform1f(uRoadOvercast, overcastBlend)
        lamps.bind(uRoadBeam)
        GLES30.glUniform1f(uRoadHillMist, hillMist)
        GLES30.glUniform1f(uFlowTime, flowTime)
        GLES30.glUniform1f(uRoadFogFar, quality.farClipM * 0.92f)
        val wetAmount = if (quality.enableWetAsphaltSheen) (0.35f + overcastBlend * 0.65f).coerceIn(0f, 1f) else 0.0f
        GLES30.glUniform1f(uRoadWetSheen, wetAmount)
        GLES30.glUniform1i(uRoadCascades, postFx.activeShadowCascades)
        if (postFx.activeShadowCascades > 0 && uRoadShadowMats >= 0) {
            GLES30.glUniformMatrix4fv(uRoadShadowMats, 3, false, postFx.lightMatrices, 0)
        }

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, splatAtlasTexId)
        GLES30.glUniform1i(uRoadSplat, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, envCubemapTexId)
        GLES30.glUniform1i(uRoadCube, 1)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (postFx.shadowAtlasTexId != 0) postFx.shadowAtlasTexId else splatAtlasTexId)
        GLES30.glUniform1i(uRoadShadow, 2)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (asphaltTexId != 0) asphaltTexId else splatAtlasTexId)
        GLES30.glUniform1i(uRoadAsphalt, 3)
        return true
    }

    fun unbindRoadPbrTextures() {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun compileProgram(vsSrc: String, fsSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSrc)
        if (vs == 0 || fs == 0) return 0
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (status[0] == 0) {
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
        val status = IntArray(1)
        GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader error ($type): ${GLES30.glGetShaderInfoLog(sh)}")
            GLES30.glDeleteShader(sh)
            return 0
        }
        return sh
    }
}
