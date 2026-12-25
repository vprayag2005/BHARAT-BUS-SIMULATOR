package com.bharatbussim.game.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.bharatbussim.game.ui.theme.PremiumFonts
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Procedural high-resolution texture & bilingual signage baker for Peechi Dam (Thrissur, Kerala).
 *
 * Generates a 16-layer 256x256 tileable PBR-style material array (uploaded to OpenGL ES 3.0 as a
 * mipmapped `GL_TEXTURE_2D_ARRAY` with `GL_REPEAT` wrap — zero atlas bleeding across UVs > 1.0)
 * plus a crisp bilingual Malayalam + English signage atlas using the app's bundled fonts.
 */
internal object PeechiDamAtlasBaker {

    const val TILE_SIZE = 256
    const val LAYER_COUNT = 16

    // Layer indices matching PeechiDamEnvironmentSystem material IDs
    const val LAYER_RUBBLE_MASONRY = 0         // Aged Kerala coursed granite rubble masonry
    const val LAYER_MASONRY_DAMP_MOSS = 1      // Lower dam face & seepage zone with moss/mineral stains
    const val LAYER_SPILLWAY_CONCRETE = 2      // Weathered ogee spillway concrete with flow streaks
    const val LAYER_CREAM_PARAPET = 3          // Classic white/cream painted Peechi Dam crest parapet
    const val LAYER_SLUICE_STEEL = 4           // Dark industrial slate steel spillway gate plate
    const val LAYER_MANGALORE_TILE = 5         // Authentic Kerala terracotta Mangalore clay roof tiles
    const val LAYER_LATERITE_WALL = 6          // Reddish-ochre dressed Kerala laterite masonry base wall
    const val LAYER_KERALA_ASPHALT = 7         // Fine weathered asphalt with aggregate & subtle tyre wear
    const val LAYER_INTERLOCK_PAVER = 8        // Courtyard & promenade concrete interlock pavers
    const val LAYER_BOTANICAL_LAWN = 9         // Rich non-neon tropical Kerala garden grass
    const val LAYER_SHORELINE_SOIL = 10        // Exposed ochre-laterite reservoir bank & pebbles
    const val LAYER_GRANITE_CLIFF = 11         // Western Ghats fractured charnockite rock face
    const val LAYER_GHATS_FOREST = 12          // Deep layered emerald tropical forest hillside slope
    const val LAYER_BLACK_WHITE_KERB = 13      // Crisp alternating painted kerb blocks
    const val LAYER_PAINTED_METAL = 14         // Dark teal-slate painted iron railings & colonial posts
    const val LAYER_WET_BASIN_CONCRETE = 15    // Submerged stilling basin floor & dark baffle concrete

    // Signage atlas slots (1024 x 512, 2x2 grid of 512x256 panels)
    const val SIGN_W = 1024
    const val SIGN_H = 512

    fun createMaterialTileArray(): List<Bitmap> {
        val layers = ArrayList<Bitmap>(LAYER_COUNT)
        layers.add(bakeRubbleMasonry(mossy = false))
        layers.add(bakeRubbleMasonry(mossy = true))
        layers.add(bakeSpillwayConcrete())
        layers.add(bakeCreamParapet())
        layers.add(bakeSluiceSteel())
        layers.add(bakeMangaloreTile())
        layers.add(bakeLateriteWall())
        layers.add(bakeKeralaAsphalt())
        layers.add(bakeInterlockPaver())
        layers.add(bakeBotanicalLawn())
        layers.add(bakeShorelineSoil())
        layers.add(bakeGraniteCliff())
        layers.add(bakeGhatsForest())
        layers.add(bakeBlackWhiteKerb())
        layers.add(bakePaintedMetal())
        layers.add(bakeWetBasinConcrete())
        return layers
    }

    /**
     * Renders a crisp 1024x512 bilingual Malayalam + English signage atlas:
     *   - Top-Left (u 0..0.5, v 0..0.5): Peechi Dam Main Monument / Pavilion Header
     *   - Top-Right (u 0.5..1, v 0..0.5): Entry Gate Portal
     *   - Bottom-Left (u 0..0.5, v 0.5..1): Exit Gate Portal
     *   - Bottom-Right (u 0.5..1, v 0.5..1): Peechi-Vazhani Wildlife Check Post
     */
    fun createSignageAtlas(): Bitmap {
        val bmp = Bitmap.createBitmap(SIGN_W, SIGN_H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF0F172A.toInt())

        drawSignPanel(
            c, 0f, 0f, 512f, 256f,
            bgTop = 0xFF0C4A6E.toInt(), bgBot = 0xFF075985.toInt(),
            border = 0xFFFACC15.toInt(),
            titleMal = "പീച്ചി ഡാം",
            titleEng = "PEECHI DAM & RESERVOIR",
            subText = "ESTD. 1957 • IRRIGATION DEPT., KERALA • 4 SPILLWAY GATES",
            titleCol = 0xFFFFFFFF.toInt(),
            subCol = 0xFFFEF08A.toInt()
        )
        drawSignPanel(
            c, 512f, 0f, 512f, 256f,
            bgTop = 0xFF065F46.toInt(), bgBot = 0xFF064E3B.toInt(),
            border = 0xFFFACC15.toInt(),
            titleMal = "പീച്ചി ഡാം പ്രവേശനം",
            titleEng = "ENTRY • BUS STAND",
            subText = "DAM VIEWPOINT • BOTANICAL GARDENS • WELCOME",
            titleCol = 0xFFFFFFFF.toInt(),
            subCol = 0xFFFEF08A.toInt()
        )
        drawSignPanel(
            c, 0f, 256f, 512f, 256f,
            bgTop = 0xFF9A3412.toInt(), bgBot = 0xFF7C2D12.toInt(),
            border = 0xFFFACC15.toInt(),
            titleMal = "പീച്ചി ഡാം പുറത്തേക്ക്",
            titleEng = "EXIT • TO SH 51",
            subText = "PATTIKKAD • MANNUTHY • NH 544 • THRISSUR",
            titleCol = 0xFFFFFFFF.toInt(),
            subCol = 0xFFFEF08A.toInt()
        )
        drawSignPanel(
            c, 512f, 256f, 512f, 256f,
            bgTop = 0xFF14532D.toInt(), bgBot = 0xFF0F3E22.toInt(),
            border = 0xFFFDE047.toInt(),
            titleMal = "പീച്ചി-വാഴാനി വന്യജീവി സങ്കേതം",
            titleEng = "PEECHI CHECK POST",
            subText = "KERALA FOREST DEPT • DRIVE SLOW • NO PLASTIC • SH 51",
            titleCol = 0xFFFFFFFF.toInt(),
            subCol = 0xFFFEF08A.toInt()
        )
        return bmp
    }

    private fun drawSignPanel(
        c: Canvas,
        x: Float, y: Float, w: Float, h: Float,
        bgTop: Int, bgBot: Int, border: Int,
        titleMal: String, titleEng: String, subText: String,
        titleCol: Int, subCol: Int
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(x, y, x, y + h, bgTop, bgBot, Shader.TileMode.CLAMP)
        }
        c.drawRect(x, y, x + w, y + h, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = border
            style = Paint.Style.STROKE
            strokeWidth = 7f
        }
        c.drawRoundRect(RectF(x + 10f, y + 10f, x + w - 10f, y + h - 10f), 14f, 14f, borderPaint)

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = border
            alpha = 180
        }
        c.drawRect(x + 28f, y + h * 0.68f, x + w - 28f, y + h * 0.695f, accentPaint)

        val malPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subCol
            typeface = PremiumFonts.displayTypefaceFor(titleMal, bold = true)
            textAlign = Paint.Align.CENTER
            textSize = 40f
        }
        val engPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = titleCol
            typeface = PremiumFonts.displayTypefaceFor(titleEng, bold = true)
            textAlign = Paint.Align.CENTER
            textSize = 36f
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = titleCol
            alpha = 235
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = 18f
        }

        drawFitText(c, titleMal, x + w * 0.5f, y + 84f, w - 48f, malPaint)
        drawFitText(c, titleEng, x + w * 0.5f, y + 146f, w - 48f, engPaint)
        drawFitText(c, subText, x + w * 0.5f, y + 212f, w - 52f, subPaint)
    }

    private fun drawFitText(c: Canvas, text: String, cx: Float, y: Float, maxW: Float, p: Paint) {
        val orig = p.textSize
        val measured = p.measureText(text)
        if (measured > maxW && measured > 1f) {
            p.textSize = (orig * (maxW / measured)).coerceAtLeast(11f)
        }
        c.drawText(text, cx, y, p)
        p.textSize = orig
    }

    // =========================================================================
    // SEAMLESS TILEABLE PROCEDURAL NOISE HELPERS
    // =========================================================================
    private fun hash2(ix: Int, iy: Int, period: Int, seed: Int): Float {
        val wx = ((ix % period) + period) % period
        val wy = ((iy % period) + period) % period
        var n = wx * 374761393 + wy * 668265263 + seed * 1442695041
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return (n and 0x00FFFFFF) / 16777215.0f
    }

    private fun tileNoise(u: Float, v: Float, period: Int, seed: Int): Float {
        val x = u * period
        val y = v * period
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        val sx = fx * fx * (3f - 2f * fx)
        val sy = fy * fy * (3f - 2f * fy)
        val a = hash2(x0, y0, period, seed)
        val b = hash2(x0 + 1, y0, period, seed)
        val c = hash2(x0, y0 + 1, period, seed)
        val d = hash2(x0 + 1, y0 + 1, period, seed)
        val ab = a + (b - a) * sx
        val cd = c + (d - c) * sx
        return ab + (cd - ab) * sy
    }

    private fun tileFbm(u: Float, v: Float, basePeriod: Int, seed: Int): Float {
        var sum = 0f
        var amp = 0.5f
        var norm = 0f
        var p = basePeriod
        for (o in 0 until 4) {
            sum += tileNoise(u, v, p, seed + o * 31) * amp
            norm += amp
            amp *= 0.5f
            p *= 2
        }
        return sum / norm
    }

    private fun rgb(r: Float, g: Float, b: Float): Int {
        val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    private inline fun makeTile(gen: (u: Float, v: Float, px: Int, py: Int) -> Int): Bitmap {
        val pixels = IntArray(TILE_SIZE * TILE_SIZE)
        val inv = 1f / TILE_SIZE
        for (py in 0 until TILE_SIZE) {
            val v = py * inv
            val rowOff = py * TILE_SIZE
            for (px in 0 until TILE_SIZE) {
                pixels[rowOff + px] = gen(px * inv, v, px, py)
            }
        }
        val bmp = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)
        return bmp
    }

    // =========================================================================
    // 16 MATERIAL TILE BAKERS
    // =========================================================================
    private fun bakeRubbleMasonry(mossy: Boolean): Bitmap = makeTile { u, v, _, _ ->
        val courses = 10
        val rowF = v * courses
        val row = floor(rowF).toInt()
        val rowLocal = rowF - row
        val rowShift = hash2(row, 3, 64, 17) * 0.7f
        val cols = 5 + (row % 2)
        val colF = (u + rowShift) * cols
        val col = floor(colF).toInt()
        val colLocal = colF - col

        val stoneJitter = (tileNoise(u, v, 16, 101) - 0.5f) * 0.08f
        val mortarH = rowLocal + stoneJitter < 0.09f || rowLocal + stoneJitter > 0.91f
        val mortarV = colLocal + stoneJitter * 0.7f < 0.055f || colLocal + stoneJitter * 0.7f > 0.945f
        val fine = tileFbm(u, v, 12, 203)
        val streak = tileFbm(u, v * 0.25f, 8, 307)

        if (mortarH || mortarV) {
            val m = 0.28f + fine * 0.12f
            val gBoost = if (mossy && streak > 0.48f) (streak - 0.48f) * 0.26f else 0f
            rgb(m * 0.96f, m + gBoost, m * 0.90f)
        } else {
            val tone = hash2(col, row, 64, 53)
            val warm = hash2(col + 11, row + 7, 64, 89)
            val base = 0.34f + tone * 0.22f + (fine - 0.5f) * 0.14f
            var r = base * (0.96f + warm * 0.10f)
            var g = base * (0.95f + warm * 0.05f)
            var b = base * (0.91f - warm * 0.03f)
            // Subtle Kerala damp rain/mineral staining streaks running vertically down masonry
            val damp = (streak - 0.52f).coerceAtLeast(0f) * 0.65f
            r *= (1f - damp * 0.45f)
            g *= (1f - damp * 0.32f)
            b *= (1f - damp * 0.48f)
            if (mossy) {
                val mossMask = ((streak * 0.65f + (1f - rowLocal) * 0.25f + fine * 0.25f) - 0.62f).coerceIn(0f, 1f) * 1.4f
                r = r * (1f - mossMask * 0.45f) + 0.16f * mossMask * 0.45f
                g = g * (1f - mossMask * 0.35f) + 0.31f * mossMask * 0.35f
                b = b * (1f - mossMask * 0.52f) + 0.14f * mossMask * 0.52f
            }
            rgb(r, g, b)
        }
    }

    private fun bakeSpillwayConcrete(): Bitmap = makeTile { u, v, _, _ ->
        val grain = tileFbm(u, v, 14, 411)
        val verticalFlow = tileFbm(u * 2.0f, v * 0.35f, 8, 433)
        val panelLine = abs(((u * 2f) % 1f) - 0.5f) > 0.488f
        val base = 0.42f + (grain - 0.5f) * 0.13f - verticalFlow * 0.11f
        val dampDark = if (panelLine) 0.72f else 1.0f
        val algae = (verticalFlow - 0.54f).coerceAtLeast(0f) * 0.45f
        rgb(
            (base * 0.96f - algae * 0.08f) * dampDark,
            (base * 0.97f + algae * 0.04f) * dampDark,
            (base * 0.93f - algae * 0.10f) * dampDark
        )
    }

    private fun bakeCreamParapet(): Bitmap = makeTile { u, v, _, _ ->
        val grain = tileFbm(u, v, 12, 509)
        val drip = tileFbm(u * 2.5f, v * 0.5f, 6, 541)
        val base = 0.85f + (grain - 0.5f) * 0.09f - (drip * 0.10f * v)
        rgb(base * 1.0f, base * 0.97f, base * 0.90f)
    }

    private fun bakeSluiceSteel(): Bitmap = makeTile { u, v, _, _ ->
        val fine = tileFbm(u, v, 16, 613)
        val streak = tileFbm(u * 3f, v * 0.5f, 8, 647)
        val seamH = ((v * 6f) % 1f) < 0.06f
        val rivet = abs(((u * 12f) % 1f) - 0.5f) < 0.12f && abs(((v * 6f) % 1f) - 0.15f) < 0.09f
        var r = 0.22f + fine * 0.08f
        var g = 0.26f + fine * 0.08f
        var b = 0.30f + fine * 0.09f
        val rust = (streak - 0.62f).coerceAtLeast(0f) * 0.95f
        r += rust * 0.16f
        g += rust * 0.05f
        b -= rust * 0.04f
        if (seamH) { r *= 0.72f; g *= 0.72f; b *= 0.74f }
        if (rivet) { r += 0.08f; g += 0.08f; b += 0.08f }
        rgb(r, g, b)
    }

    private fun bakeMangaloreTile(): Bitmap = makeTile { u, v, _, _ ->
        val wave = sin(u * 14f * 2f * PI.toFloat()) * 0.5f + 0.5f
        val rowF = v * 9f
        val rowLocal = rowF - floor(rowF)
        val n = tileFbm(u, v, 10, 701)
        val overlapShade = if (rowLocal < 0.14f) 0.62f + rowLocal * 2.5f else 1.0f
        val tone = (0.76f + wave * 0.24f) * (0.88f + n * 0.24f) * overlapShade
        rgb(0.66f * tone, 0.25f * tone, 0.12f * tone)
    }

    private fun bakeLateriteWall(): Bitmap = makeTile { u, v, _, _ ->
        val rows = 8
        val rowF = v * rows
        val row = floor(rowF).toInt()
        val rowLocal = rowF - row
        val shift = (row % 2) * 0.5f
        val colF = (u + shift / 4f) * 4f
        val col = floor(colF).toInt()
        val colLocal = colF - col
        val mortar = rowLocal < 0.09f || colLocal < 0.045f
        val pock = tileFbm(u, v, 20, 757)
        if (mortar) {
            rgb(0.36f + pock * 0.08f, 0.30f + pock * 0.07f, 0.25f + pock * 0.06f)
        } else {
            val blockVar = hash2(col, row, 32, 773)
            val base = 0.78f + (blockVar - 0.5f) * 0.24f + (pock - 0.5f) * 0.26f
            rgb(0.64f * base, 0.27f * base, 0.15f * base)
        }
    }

    private fun bakeKeralaAsphalt(): Bitmap = makeTile { u, v, _, _ ->
        val agg = tileNoise(u, v, 64, 809)
        val micro = tileNoise(u, v, 128, 821)
        val macro = tileFbm(u, v, 6, 853)
        val wear = 0.94f + sin(u * 2f * PI.toFloat()) * 0.025f
        val vCol = (0.19f + (macro - 0.5f) * 0.07f + (agg - 0.5f) * 0.065f + (micro - 0.5f) * 0.035f) * wear
        // Faint warm laterite dust tint variation
        val dust = (macro - 0.58f).coerceAtLeast(0f) * 0.25f
        rgb(vCol + dust * 0.14f, vCol + dust * 0.08f, vCol + 0.008f)
    }

    private fun bakeInterlockPaver(): Bitmap = makeTile { u, v, _, _ ->
        val rows = 10
        val cols = 6
        val rowF = v * rows
        val row = floor(rowF).toInt()
        val rl = rowF - row
        val shift = (row % 2) * 0.5f
        val colF = u * cols + shift
        val col = floor(colF).toInt()
        val cl = colF - col
        val joint = rl < 0.07f || rl > 0.93f || cl < 0.05f || cl > 0.95f
        val fine = tileFbm(u, v, 16, 907)
        if (joint) {
            rgb(0.28f + fine * 0.06f, 0.27f + fine * 0.06f, 0.25f + fine * 0.06f)
        } else {
            val pick = hash2(col, row, 32, 919)
            val tint = if (pick > 0.65f) 1 else 0
            val lum = 0.54f + (fine - 0.5f) * 0.10f + (pick - 0.5f) * 0.06f
            if (tint == 1) rgb(lum * 1.06f, lum * 0.78f, lum * 0.68f)
            else rgb(lum * 0.97f, lum * 0.96f, lum * 0.93f)
        }
    }

    private fun bakeBotanicalLawn(): Bitmap = makeTile { u, v, _, _ ->
        val macro = tileFbm(u, v, 6, 1009)
        val blade = tileNoise(u, v, 48, 1021)
        val dry = (macro - 0.58f).coerceAtLeast(0f) * 0.45f
        val r = 0.16f + blade * 0.08f + macro * 0.07f + dry * 0.22f
        val g = 0.34f + blade * 0.11f + macro * 0.12f - dry * 0.05f
        val b = 0.11f + blade * 0.05f + dry * 0.04f
        rgb(r, g, b)
    }

    private fun bakeShorelineSoil(): Bitmap = makeTile { u, v, _, _ ->
        val f = tileFbm(u, v, 10, 1103)
        val peb = tileNoise(u, v, 36, 1129)
        val base = 0.75f + f * 0.35f + (peb - 0.5f) * 0.18f
        rgb(0.49f * base, 0.31f * base, 0.19f * base)
    }

    private fun bakeGraniteCliff(): Bitmap = makeTile { u, v, _, _ ->
        val crag = tileFbm(u, v, 8, 1217)
        val crack = abs(tileNoise(u, v, 16, 1231) - 0.5f)
        val darkLine = if (crack < 0.045f) 0.65f else 1.0f
        val moss = (tileFbm(u, v * 0.6f, 6, 1259) - 0.56f).coerceAtLeast(0f) * 1.1f
        val rock = (0.24f + crag * 0.20f) * darkLine
        rgb(
            rock * (1f - moss * 0.4f) + 0.15f * moss * 0.4f,
            rock * (1f - moss * 0.25f) + 0.30f * moss * 0.25f,
            rock * (1f - moss * 0.48f) + 0.13f * moss * 0.48f
        )
    }

    private fun bakeGhatsForest(): Bitmap = makeTile { u, v, _, _ ->
        val crown = tileFbm(u, v, 8, 1301)
        val leaf = tileNoise(u, v, 32, 1319)
        val deep = tileNoise(u, v, 6, 1327)
        val shade = 0.72f + crown * 0.48f + (leaf - 0.5f) * 0.24f
        val r = (0.11f + deep * 0.05f) * shade
        val g = (0.27f + deep * 0.09f) * shade
        val b = (0.10f + deep * 0.03f) * shade
        rgb(r, g, b)
    }

    private fun bakeBlackWhiteKerb(): Bitmap = makeTile { u, v, _, _ ->
        val stripe = (u * 2f).toInt() % 2 == 0
        val wear = tileFbm(u, v, 12, 1409)
        if (stripe) {
            val w = 0.84f + (wear - 0.5f) * 0.12f
            rgb(w, w * 0.99f, w * 0.95f)
        } else {
            val k = 0.14f + (wear - 0.5f) * 0.06f
            rgb(k, k, k + 0.01f)
        }
    }

    private fun bakePaintedMetal(): Bitmap = makeTile { u, v, _, _ ->
        val n = tileFbm(u, v, 10, 1511)
        val vCol = 0.20f + n * 0.08f
        rgb(vCol * 0.85f, vCol * 0.98f, vCol * 1.05f)
    }

    private fun bakeWetBasinConcrete(): Bitmap = makeTile { u, v, _, _ ->
        val n = tileFbm(u, v, 10, 1607)
        val p = tileNoise(u, v, 24, 1619)
        val base = 0.22f + n * 0.10f + (p - 0.5f) * 0.05f
        rgb(base * 0.82f, base * 1.02f, base * 0.94f)
    }
}
