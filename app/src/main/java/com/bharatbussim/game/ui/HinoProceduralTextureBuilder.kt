package com.bharatbussim.game.ui

import android.graphics.Bitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Synthesizes crisp 1024x512 fallback PBR textures matching `compile_hino_rm2_android_mesh.py`
 * and `HINO_BUS_FS` when `hino_rm2_albedo_ao.png` or `hino_rm2_detail_nrm_rma.png` cannot be decoded.
 *
 * UV Layout:
 *  - Left strip `u in [0.008, 0.092]`: 5 dedicated detail tiles:
 *      Tile 1 (`v in 0.02..0.18`): Projector headlamp crystal optics
 *      Tile 2 (`v in 0.22..0.38`): Ruby LED taillight matrix bars
 *      Tile 3 (`v in 0.42..0.58`): Faceted amber / reverse prism lens
 *      Tile 4 (`v in 0.62..0.78`): Grooved tire tread & sidewall grain
 *      Tile 5 (`v in 0.82..0.98`): Perforated rooftop AC fan grille
 *  - Body panel strip `u in [0.12, 0.98]`, `v in [0.02, 0.98]`:
 *      Direct (z, y) coachwork projection featuring the Pearl White / Royal Blue /
 *      Burgundy / Gold Yellow / Crimson Red Hino RM2 wrap-around livery, luggage bay
 *      shutlines, stamped engine cooling louvers, and wheel-arch AO.
 */
internal object HinoProceduralTextureBuilder {
    internal const val TEX_W = 1024
    internal const val TEX_H = 512

    fun buildProceduralBusAlbedoBitmap(): Bitmap =
        Bitmap.createBitmap(buildTexturePixels(wantAlbedo = true), TEX_W, TEX_H, Bitmap.Config.ARGB_8888)

    fun buildProceduralBusDetailBitmap(): Bitmap =
        Bitmap.createBitmap(buildTexturePixels(wantAlbedo = false), TEX_W, TEX_H, Bitmap.Config.ARGB_8888)

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun packRgba(r: Float, g: Float, b: Float, a: Float): Int {
        val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val ai = (a.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    private fun groove(dist: Float, halfW: Float, strength: Float): Float {
        val k = dist / halfW
        return exp((-k * k).toDouble()).toFloat() * strength
    }

    internal fun buildTexturePixels(wantAlbedo: Boolean): IntArray {
        val pixels = IntArray(TEX_W * TEX_H)
        val piF = PI.toFloat()

        val pearlR = 0.955f; val pearlG = 0.968f; val pearlB = 0.988f
        val blueR = 0.055f; val blueG = 0.318f; val blueB = 0.635f
        val burgR = 0.568f; val burgG = 0.095f; val burgB = 0.098f
        val goldR = 0.905f; val goldG = 0.705f; val goldB = 0.075f
        val crimR = 0.735f; val crimG = 0.095f; val crimB = 0.090f

        for (py in 0 until TEX_H) {
            val v = (py + 0.5f) / TEX_H
            val yWorld = 0.35f + ((0.98f - v) / 0.96f) * 3.10f

            for (px in 0 until TEX_W) {
                val u = (px + 0.5f) / TEX_W

                if (u in 0.008f..0.094f) {
                    val uu = ((u - 0.008f) / 0.086f).coerceIn(0f, 1f)
                    val pixel = when {
                        v in 0.015f..0.185f -> {
                            val vv = ((v - 0.015f) / 0.17f).coerceIn(0f, 1f)
                            val dx = uu * 2f - 1f
                            val dy = vv * 2f - 1f
                            val r = hypot(dx, dy)
                            val flutes = 0.5f + 0.5f * sin(uu * piF * 24f)
                            val ring = 0.5f + 0.5f * cos(r * piF * 10f)
                            val c = (0.76f + 0.24f * ring) * (0.90f + 0.10f * flutes)
                            if (wantAlbedo) {
                                packRgba(c * 0.96f, c * 0.98f, c, 1f)
                            } else {
                                val bu = 0.5f + 0.26f * cos(uu * piF * 24f)
                                val bv = 0.5f + 0.20f * sin(r * piF * 10f) * (dy / r.coerceAtLeast(0.05f))
                                packRgba(bu, bv, 0.08f, 0.85f + 0.15f * flutes)
                            }
                        }
                        v in 0.215f..0.385f -> {
                            val vv = ((v - 0.215f) / 0.17f).coerceIn(0f, 1f)
                            val bars = 0.5f + 0.5f * sin(vv * piF * 14f)
                            val cells = 0.5f + 0.5f * cos(uu * piF * 20f)
                            val led = (0.55f + 0.45f * bars * (0.65f + 0.35f * cells)).coerceIn(0f, 1f)
                            if (wantAlbedo) {
                                packRgba(led * 0.94f, led * 0.09f, led * 0.11f, 1f)
                            } else {
                                packRgba(
                                    0.5f + 0.22f * sin(uu * piF * 20f),
                                    0.5f + 0.26f * cos(vv * piF * 14f),
                                    0.10f,
                                    0.78f + 0.22f * led
                                )
                            }
                        }
                        v in 0.415f..0.585f -> {
                            val vv = ((v - 0.415f) / 0.17f).coerceIn(0f, 1f)
                            val prism = 0.5f + 0.5f * sin(uu * piF * 18f) * cos(vv * piF * 18f)
                            val c = 0.78f + 0.22f * prism
                            if (wantAlbedo) {
                                packRgba(c, c, c, 1f)
                            } else {
                                packRgba(
                                    0.5f + 0.24f * cos(uu * piF * 18f),
                                    0.5f + 0.24f * sin(vv * piF * 18f),
                                    0.12f,
                                    0.85f + 0.15f * prism
                                )
                            }
                        }
                        v in 0.615f..0.785f -> {
                            val vv = ((v - 0.615f) / 0.17f).coerceIn(0f, 1f)
                            val tread = 0.5f + 0.5f * sin(vv * piF * 32f + abs(uu - 0.5f) * 8f)
                            val grain = 0.94f + 0.06f * sin(uu * 97f) * cos(vv * 83f)
                            val shade = (0.78f + 0.22f * tread) * grain
                            if (wantAlbedo) {
                                packRgba(shade * 0.13f, shade * 0.135f, shade * 0.15f, 1f)
                            } else {
                                packRgba(
                                    0.5f + 0.15f * sin(uu * 40f),
                                    0.5f + 0.28f * cos(vv * piF * 32f),
                                    0.86f,
                                    0.68f + 0.32f * tread
                                )
                            }
                        }
                        v in 0.815f..0.985f -> {
                            val vv = ((v - 0.815f) / 0.17f).coerceIn(0f, 1f)
                            val gx = 0.5f + 0.5f * cos(uu * piF * 24f)
                            val gy = 0.5f + 0.5f * cos(vv * piF * 24f)
                            val hole = gx * gy > 0.36f
                            val s = if (hole) 0.12f else 0.34f
                            if (wantAlbedo) {
                                packRgba(s, s * 1.02f, s * 1.06f, 1f)
                            } else {
                                packRgba(
                                    0.5f + 0.24f * sin(uu * piF * 24f),
                                    0.5f + 0.24f * sin(vv * piF * 24f),
                                    0.62f,
                                    if (hole) 0.45f else 0.95f
                                )
                            }
                        }
                        else -> if (wantAlbedo) packRgba(pearlR, pearlG, pearlB, 1f) else packRgba(0.5f, 0.5f, 0.14f, 1f)
                    }
                    pixels[py * TEX_W + px] = pixel
                    continue
                }

                // Main coachwork (z, y) wrap-around livery
                if (u < 0.11f) {
                    pixels[py * TEX_W + px] = if (wantAlbedo) {
                        packRgba(pearlR, pearlG, pearlB, 1f)
                    } else {
                        packRgba(0.5f, 0.5f, 0.14f, 1f)
                    }
                    continue
                }

                val zWorld = -6.25f + ((u - 0.12f) / 0.86f) * 12.10f
                val t1 = ((zWorld + 6.20f) / (3.85f + 6.20f)).coerceIn(0f, 1f)
                val t2 = ((zWorld - 3.85f) / (4.38f - 3.85f)).coerceIn(0f, 1f)

                val yRed: Float
                val yGold: Float
                val yBurg: Float
                val yBlue: Float
                if (zWorld <= 3.85f) {
                    yRed = 1.38f + (1.20f - 1.38f) * t1
                    yGold = 1.49f + (1.28f - 1.49f) * t1
                    yBurg = 1.65f + (1.39f - 1.65f) * t1
                    yBlue = 1.94f + (1.56f - 1.94f) * t1
                } else {
                    yRed = 1.20f + (0.72f - 1.20f) * t2
                    yGold = 1.28f + (0.80f - 1.28f) * t2
                    yBurg = 1.39f + (0.89f - 1.39f) * t2
                    yBlue = 1.56f + (0.98f - 1.56f) * t2
                }

                val bw = 0.008f
                val tRed = smoothstep(yRed - bw, yRed + bw, yWorld)
                val tGold = smoothstep(yGold - bw, yGold + bw, yWorld)
                val tBurg = smoothstep(yBurg - bw, yBurg + bw, yWorld)
                val tBlue = smoothstep(yBlue - bw, yBlue + bw, yWorld)

                var r = crimR + (goldR - crimR) * tRed
                var g = crimG + (goldG - crimG) * tRed
                var b = crimB + (goldB - crimB) * tRed

                r += (burgR - r) * tGold; g += (burgG - g) * tGold; b += (burgB - b) * tGold
                r += (blueR - r) * tBurg; g += (blueG - g) * tBurg; b += (blueB - b) * tBurg
                r += (pearlR - r) * tBlue; g += (pearlG - g) * tBlue; b += (pearlB - b) * tBlue

                var ao = 1f
                var rough = 0.14f
                var bumpU = 0f
                var bumpV = 0f

                // Luggage bay vertical & horizontal seams
                if (zWorld in -2.18f..2.13f && yWorld in 0.50f..1.38f) {
                    val seams = floatArrayOf(2.11f, 0.96f, -0.20f, -1.25f, -2.16f)
                    for (sz in seams) {
                        val dz = zWorld - sz
                        val gSeam = groove(dz, 0.012f, 0.52f)
                        ao *= (1f - gSeam)
                        if (gSeam > 0.15f) rough = maxOf(rough, 0.62f)
                        bumpU += (-dz * 0.25f) * gSeam
                    }
                    val gTop = groove(yWorld - 1.34f, 0.012f, 0.50f)
                    val gBot = groove(yWorld - 0.54f, 0.012f, 0.44f)
                    ao *= (1f - maxOf(gTop, gBot))
                    bumpV += (-(yWorld - 1.34f) * 0.2f) * gTop
                }

                // Rear service bay seams & cooling louvers
                if (zWorld in -6.06f..-3.60f && yWorld in 0.50f..1.44f) {
                    val seams = floatArrayOf(-3.62f, -4.35f, -5.00f, -6.04f)
                    for (sz in seams) {
                        val gSeam = groove(zWorld - sz, 0.012f, 0.50f)
                        ao *= (1f - gSeam)
                        if (gSeam > 0.15f) rough = maxOf(rough, 0.62f)
                    }
                    if (zWorld in -5.88f..-5.14f && yWorld in 0.68f..1.24f) {
                        val slatPhase = ((yWorld - 0.68f) / 0.048f) % 1f
                        val slatDark = smoothstep(0.18f, 0.30f, slatPhase) * (1f - smoothstep(0.68f, 0.80f, slatPhase))
                        ao *= (1f - 0.60f * slatDark)
                        if (slatDark > 0.3f) rough = 0.76f
                        bumpV += sin(slatPhase * 2f * piF) * 0.38f
                    }
                }

                // Side window mullions subtle body panel seams
                if (yWorld in 1.34f..2.06f) {
                    val mullions = floatArrayOf(-4.50f, -3.02f, -1.70f, -0.38f, 0.94f, 2.04f)
                    for (mz in mullions) {
                        ao *= (1f - groove(zWorld - mz, 0.008f, 0.24f))
                    }
                }

                // Wheel-arch lip AO around front (3.00) and rear (-2.80) axles
                for (zAx in floatArrayOf(3.00f, -2.80f)) {
                    val rArch = hypot(zWorld - zAx, yWorld - 0.52f)
                    if (rArch in 0.53f..0.68f) {
                        val lipT = groove(rArch - 0.59f, 0.030f, 0.44f)
                        ao *= (1f - lipT)
                        if (lipT > 0.2f) rough = maxOf(rough, 0.60f)
                    }
                }

                // Subtle lower skirt gradient
                if (yWorld < 0.65f) {
                    val skirtAo = 0.82f + 0.18f * ((yWorld - 0.38f) / 0.27f).coerceIn(0f, 1f)
                    ao *= skirtAo
                }

                pixels[py * TEX_W + px] = if (wantAlbedo) {
                    packRgba(r * ao, g * ao, b * ao, 1f)
                } else {
                    packRgba(
                        (0.5f + bumpU * 0.45f).coerceIn(0f, 1f),
                        (0.5f + bumpV * 0.45f).coerceIn(0f, 1f),
                        rough.coerceIn(0.06f, 0.96f),
                        ao.coerceIn(0.20f, 1f)
                    )
                }
            }
        }

        return pixels
    }
}
