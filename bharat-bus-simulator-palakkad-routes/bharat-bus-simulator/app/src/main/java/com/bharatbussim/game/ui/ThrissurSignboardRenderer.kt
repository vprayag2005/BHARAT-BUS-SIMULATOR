package com.bharatbussim.game.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.ui.theme.PremiumFonts
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Metadata and lazy high-resolution bitmap generator attached to any 3D signboard or terminal
 * gantry banner [QuadFace3D] so it can be globally depth-sorted alongside all buildings/trees
 * and rendered with exact perspective projective mapping (`Matrix.setPolyToPoly`).
 */
internal class SignboardQuadSpec(
    val cacheKey: String,
    val bmpWidth: Int,
    val bmpHeight: Int,
    val isDoubleSided: Boolean = true,
    val backplateColor: Color = Color(0xFF94A3B8),
    val backplateBorderColor: Color = Color(0xFF475569),
    val renderBackBitmap: (() -> Bitmap)? = null,
    val renderBitmap: () -> Bitmap
)

internal object SignboardTextureCache {
    private val cache = HashMap<String, Bitmap>(160)

    fun getOrCreate(spec: SignboardQuadSpec, isBackFace: Boolean = false): Bitmap {
        if (isBackFace && spec.renderBackBitmap != null) {
            val backKey = "${spec.cacheKey}_BACK"
            cache[backKey]?.let { return it }
            val bmp = spec.renderBackBitmap.invoke()
            cache[backKey] = bmp
            return bmp
        }
        cache[spec.cacheKey]?.let { return it }
        val bmp = spec.renderBitmap()
        cache[spec.cacheKey] = bmp
        return bmp
    }

    fun clear() {
        cache.clear()
    }
}

// Reusable scratch buffers for zero-allocation 60fps projective signboard rendering
private val signSrcPts = FloatArray(8)
private val signDstPts = FloatArray(8)
private val signTriSrc = FloatArray(6)
private val signTriDst = FloatArray(6)
private val signMatrix = Matrix()
private val signBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
    isDither = true
}
private val signClipNativePath = AndroidPath()
private val signTriClipNativePath = AndroidPath()

private data class SignClipVertex(
    val cx: Float,
    val cy: Float,
    val cz: Float,
    val u: Float,
    val v: Float
)

private val signRawVerts = Array(4) { SignClipVertex(0f, 0f, 0f, 0f, 0f) }
private val signClippedVerts = ArrayList<SignClipVertex>(8)

/**
 * Renders a 3D signboard quad using true perspective homography (`Matrix.setPolyToPoly`) when all
 * 4 corners are in front of `nearZ`, or Sutherland-Hodgman near-plane UV-clipped triangle warping
 * when partially behind the camera plane.
 */
internal fun DrawScope.drawProjectiveSignboardQuad(
    rig: CameraRig,
    path: Path,
    vBL: Vec3,
    vBR: Vec3,
    vTR: Vec3,
    vTL: Vec3,
    spec: SignboardQuadSpec
) {
    var c0 = rig.toCamSpace(vBL)
    var c1 = rig.toCamSpace(vBR)
    var c2 = rig.toCamSpace(vTR)
    var c3 = rig.toCamSpace(vTL)

    val nearZ = rig.nearZ
    if (c0.cz < nearZ && c1.cz < nearZ && c2.cz < nearZ && c3.cz < nearZ) {
        return
    }

    val e1x = c1.cx - c0.cx
    val e1y = c1.cy - c0.cy
    val e1z = c1.cz - c0.cz
    val e2x = c3.cx - c0.cx
    val e2y = c3.cy - c0.cy
    val e2z = c3.cz - c0.cz
    val nx = e1y * e2z - e1z * e2y
    val ny = e1z * e2x - e1x * e2z
    val nz = e1x * e2y - e1y * e2x
    val det = c0.cx * nx + c0.cy * ny + c0.cz * nz

    val isBack = det < 0f
    if (isBack) {
        if (!spec.isDoubleSided) {
            if (rig.buildClippedQuadPath(path, vBL, vBR, vTR, vTL)) {
                drawPath(path, spec.backplateColor)
                drawPath(path, spec.backplateBorderColor, style = Stroke(width = 1.6f))
            }
            return
        }
        val tmp0 = c0; c0 = c1; c1 = tmp0
        val tmp3 = c3; c3 = c2; c2 = tmp3
    }

    val bmpW = spec.bmpWidth.toFloat()
    val bmpH = spec.bmpHeight.toFloat()

    if (c0.cz >= nearZ && c1.cz >= nearZ && c2.cz >= nearZ && c3.cz >= nearZ) {
        val inv0 = rig.fovScale / c0.cz
        val sx0 = rig.screenCenterX + c0.cx * inv0
        val sy0 = rig.screenCenterY - c0.cy * inv0

        val inv1 = rig.fovScale / c1.cz
        val sx1 = rig.screenCenterX + c1.cx * inv1
        val sy1 = rig.screenCenterY - c1.cy * inv1

        val inv2 = rig.fovScale / c2.cz
        val sx2 = rig.screenCenterX + c2.cx * inv2
        val sy2 = rig.screenCenterY - c2.cy * inv2

        val inv3 = rig.fovScale / c3.cz
        val sx3 = rig.screenCenterX + c3.cx * inv3
        val sy3 = rig.screenCenterY - c3.cy * inv3

        val minX = min(min(sx0, sx1), min(sx2, sx3))
        val maxX = max(max(sx0, sx1), max(sx2, sx3))
        val minY = min(min(sy0, sy1), min(sy2, sy3))
        val maxY = max(max(sy0, sy1), max(sy2, sy3))
        if (maxX < -250f || minX > rig.screenW + 250f || maxY < -250f || minY > rig.screenH + 250f) {
            return
        }

        val edgeTop = hypot(sx2 - sx3, sy2 - sy3)
        val edgeBot = hypot(sx1 - sx0, sy1 - sy0)
        val edgeLeft = hypot(sx3 - sx0, sy3 - sy0)
        val edgeRight = hypot(sx2 - sx1, sy2 - sy1)
        if (max(edgeTop, edgeBot) < 6f || max(edgeLeft, edgeRight) < 4f) {
            return
        }

        signSrcPts[0] = 0f;   signSrcPts[1] = bmpH
        signSrcPts[2] = bmpW; signSrcPts[3] = bmpH
        signSrcPts[4] = bmpW; signSrcPts[5] = 0f
        signSrcPts[6] = 0f;   signSrcPts[7] = 0f

        signDstPts[0] = sx0; signDstPts[1] = sy0
        signDstPts[2] = sx1; signDstPts[3] = sy1
        signDstPts[4] = sx2; signDstPts[5] = sy2
        signDstPts[6] = sx3; signDstPts[7] = sy3

        if (signMatrix.setPolyToPoly(signSrcPts, 0, signDstPts, 0, 4)) {
            val bmp = SignboardTextureCache.getOrCreate(spec, isBackFace = isBack)
            val nativeCanvas = drawContext.canvas.nativeCanvas
            nativeCanvas.save()
            nativeCanvas.concat(signMatrix)
            nativeCanvas.drawBitmap(bmp, 0f, 0f, signBitmapPaint)
            nativeCanvas.restore()
            return
        }
    }

    signRawVerts[0] = SignClipVertex(c0.cx, c0.cy, c0.cz, 0f, bmpH)
    signRawVerts[1] = SignClipVertex(c1.cx, c1.cy, c1.cz, bmpW, bmpH)
    signRawVerts[2] = SignClipVertex(c2.cx, c2.cy, c2.cz, bmpW, 0f)
    signRawVerts[3] = SignClipVertex(c3.cx, c3.cy, c3.cz, 0f, 0f)

    signClippedVerts.clear()
    for (i in 0 until 4) {
        val curr = signRawVerts[i]
        val prev = signRawVerts[(i + 3) and 3]
        val currIn = curr.cz >= nearZ
        val prevIn = prev.cz >= nearZ
        if (currIn != prevIn) {
            val t = (nearZ - prev.cz) / (curr.cz - prev.cz)
            signClippedVerts.add(
                SignClipVertex(
                    cx = prev.cx + (curr.cx - prev.cx) * t,
                    cy = prev.cy + (curr.cy - prev.cy) * t,
                    cz = nearZ,
                    u = prev.u + (curr.u - prev.u) * t,
                    v = prev.v + (curr.v - prev.v) * t
                )
            )
        }
        if (currIn) {
            signClippedVerts.add(curr)
        }
    }
    if (signClippedVerts.size < 3) return

    signClipNativePath.reset()
    val sxClip = FloatArray(signClippedVerts.size)
    val syClip = FloatArray(signClippedVerts.size)
    var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
    var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
    for (i in 0 until signClippedVerts.size) {
        val v = signClippedVerts[i]
        val invZ = rig.fovScale / v.cz
        val sx = rig.screenCenterX + v.cx * invZ
        val sy = rig.screenCenterY - v.cy * invZ
        sxClip[i] = sx
        syClip[i] = sy
        if (sx < minX) minX = sx; if (sx > maxX) maxX = sx
        if (sy < minY) minY = sy; if (sy > maxY) maxY = sy
        if (i == 0) signClipNativePath.moveTo(sx, sy) else signClipNativePath.lineTo(sx, sy)
    }
    signClipNativePath.close()

    if (maxX < -250f || minX > rig.screenW + 250f || maxY < -250f || minY > rig.screenH + 250f) {
        return
    }

    val bmp = SignboardTextureCache.getOrCreate(spec, isBackFace = isBack)
    val nativeCanvas = drawContext.canvas.nativeCanvas
    nativeCanvas.save()
    nativeCanvas.clipPath(signClipNativePath)
    val v0c = signClippedVerts[0]
    for (k in 1 until signClippedVerts.size - 1) {
        val v1c = signClippedVerts[k]
        val v2c = signClippedVerts[k + 1]
        signTriSrc[0] = v0c.u; signTriSrc[1] = v0c.v
        signTriSrc[2] = v1c.u; signTriSrc[3] = v1c.v
        signTriSrc[4] = v2c.u; signTriSrc[5] = v2c.v

        signTriDst[0] = sxClip[0]; signTriDst[1] = syClip[0]
        signTriDst[2] = sxClip[k]; signTriDst[3] = syClip[k]
        signTriDst[4] = sxClip[k + 1]; signTriDst[5] = syClip[k + 1]

        if (signMatrix.setPolyToPoly(signTriSrc, 0, signTriDst, 0, 3)) {
            signTriClipNativePath.reset()
            signTriClipNativePath.moveTo(sxClip[0], syClip[0])
            signTriClipNativePath.lineTo(sxClip[k], syClip[k])
            signTriClipNativePath.lineTo(sxClip[k + 1], syClip[k + 1])
            signTriClipNativePath.close()

            nativeCanvas.save()
            nativeCanvas.clipPath(signTriClipNativePath)
            nativeCanvas.concat(signMatrix)
            nativeCanvas.drawBitmap(bmp, 0f, 0f, signBitmapPaint)
            nativeCanvas.restore()
        }
    }
    nativeCanvas.restore()
}

// ============================================================================
// BAKED HIGH-RESOLUTION SIGNBOARD, CLOCK DIAL & BANNER TEXTURE FACTORIES
// ============================================================================

private fun createSignTitlePaint(colorInt: Int = android.graphics.Color.WHITE): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorInt
        typeface = PremiumFonts.displayTypefaceFor("", bold = true)
        letterSpacing = 0.03f
        textAlign = Paint.Align.CENTER
    }

private fun createSignSubPaint(colorInt: Int = android.graphics.Color.WHITE): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorInt
        typeface = PremiumFonts.uiTypefaceFor("", bold = true)
        letterSpacing = 0.02f
        textAlign = Paint.Align.CENTER
    }

private fun createSignMonoPaint(colorInt: Int = android.graphics.Color.WHITE): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorInt
        typeface = PremiumFonts.monoTypeface(bold = true)
        letterSpacing = 0.02f
        textAlign = Paint.Align.CENTER
    }

private fun drawFittedText(
    canvas: Canvas,
    text: String,
    x: Float,
    y: Float,
    maxWidth: Float,
    baseTextSize: Float,
    paint: Paint
) {
    if (text.isBlank()) return
    val savedTypeface = paint.typeface
    if (PremiumFonts.containsMalayalam(text)) {
        paint.typeface = PremiumFonts.displayTypefaceFor(text, bold = true)
    }
    paint.textSize = baseTextSize
    val measured = paint.measureText(text)
    if (measured > maxWidth && measured > 1f) {
        paint.textSize = (baseTextSize * (maxWidth / measured)).coerceAtLeast(10f)
    }
    canvas.drawText(text, x, y, paint)
    paint.typeface = savedTypeface
}

/**
 * Creates a classic analog Clock Tower dial with black Roman numerals (XII, III, VI, IX),
 * brass rim, and clock hands for the 12-meter Sakthan Stand Clock Tower and TCR Station Clock Tower.
 */
internal fun createClockDialSignSpec(
    cacheKey: String,
    wallBgColorInt: Int = 0xFF991B1B.toInt()
): SignboardQuadSpec = SignboardQuadSpec(
    cacheKey = cacheKey,
    bmpWidth = 256,
    bmpHeight = 256,
    isDoubleSided = true
) {
    val sz = 256
    val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = sz * 0.5f
    val cy = sz * 0.5f
    val r = sz * 0.42f

    canvas.drawColor(wallBgColorInt)

    val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFAF8F5.toInt()
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, r, facePaint)

    val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFD97706.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 10f
    }
    canvas.drawCircle(cx, cy, r, rimPaint)

    val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF111827.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    for (h in 0 until 12) {
        val ang = Math.toRadians((h * 30).toDouble()).toFloat()
        val r0 = if (h % 3 == 0) r * 0.78f else r * 0.85f
        val r1 = r * 0.93f
        canvas.drawLine(
            cx + sin(ang) * r0,
            cy - cos(ang) * r0,
            cx + sin(ang) * r1,
            cy - cos(ang) * r1,
            tickPaint
        )
    }

    val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF0F172A.toInt()
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        textSize = 26f
    }
    canvas.drawText("XII", cx, cy - r * 0.52f, numPaint)
    canvas.drawText("VI", cx, cy + r * 0.68f, numPaint)
    canvas.drawText("IX", cx - r * 0.58f, cy + 9f, numPaint)
    canvas.drawText("III", cx + r * 0.58f, cy + 9f, numPaint)

    // Hour & Minute Hands (10:10)
    val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF0F172A.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 7f
    }
    canvas.drawLine(cx, cy, cx - r * 0.38f, cy - r * 0.24f, handPaint)
    handPaint.strokeWidth = 5f
    canvas.drawLine(cx, cy, cx + r * 0.48f, cy - r * 0.32f, handPaint)
    facePaint.color = 0xFFB45309.toInt()
    canvas.drawCircle(cx, cy, 7f, facePaint)
    bmp
}

private fun drawVectorHighwayArrow(
    canvas: Canvas,
    cx: Float,
    cy: Float,
    dir: String,
    length: Float,
    strokeW: Float,
    paintFill: Paint
) {
    canvas.save()
    canvas.translate(cx, cy)
    when (dir) {
        "LEFT" -> canvas.rotate(-90f)
        "RIGHT" -> canvas.rotate(90f)
    }
    val halfL = length * 0.5f
    val headLen = length * 0.42f
    val headHalfW = strokeW * 2.15f
    val halfShaft = strokeW * 0.45f

    val arrowPath = AndroidPath().apply {
        moveTo(0f, -halfL)
        lineTo(headHalfW, -halfL + headLen)
        lineTo(halfShaft, -halfL + headLen)
        lineTo(halfShaft, halfL)
        lineTo(-halfShaft, halfL)
        lineTo(-halfShaft, -halfL + headLen)
        lineTo(-headHalfW, -halfL + headLen)
        close()
    }
    canvas.drawPath(arrowPath, paintFill)
    canvas.restore()
}



internal fun createBannerSignSpec(
    cacheKey: String,
    bgColorInt: Int,
    borderColorInt: Int,
    titleText: String,
    subText: String = "",
    titleColorInt: Int = android.graphics.Color.WHITE,
    subColorInt: Int = android.graphics.Color.WHITE,
    isDoubleSided: Boolean = true,
    bmpWidth: Int = 576,
    bmpHeight: Int = 144
): SignboardQuadSpec = SignboardQuadSpec(
    cacheKey = cacheKey,
    bmpWidth = bmpWidth,
    bmpHeight = bmpHeight,
    isDoubleSided = isDoubleSided
) {
    val bmp = Bitmap.createBitmap(bmpWidth, bmpHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val w = bmpWidth.toFloat()
    val h = bmpHeight.toFloat()

    canvas.drawColor(bgColorInt)

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = borderColorInt
        style = Paint.Style.STROKE
        strokeWidth = 7f
    }
    val pad = 7f
    canvas.drawRoundRect(RectF(pad, pad, w - pad, h - pad), 12f, 12f, borderPaint)

    val titlePaint = createSignTitlePaint(titleColorInt).apply {
        textAlign = Paint.Align.CENTER
    }
    val subPaint = createSignSubPaint(subColorInt).apply {
        textAlign = Paint.Align.CENTER
    }

    val safeW = w - 44f
    if (subText.isBlank()) {
        val baseSz = h * 0.44f
        drawFittedText(
            canvas = canvas,
            text = titleText,
            x = w * 0.5f,
            y = h * 0.5f + baseSz * 0.34f,
            maxWidth = safeW,
            baseTextSize = baseSz,
            paint = titlePaint
        )
    } else {
        drawFittedText(
            canvas = canvas,
            text = titleText,
            x = w * 0.5f,
            y = h * 0.42f,
            maxWidth = safeW,
            baseTextSize = h * 0.34f,
            paint = titlePaint
        )
        drawFittedText(
            canvas = canvas,
            text = subText,
            x = w * 0.5f,
            y = h * 0.78f,
            maxWidth = safeW,
            baseTextSize = h * 0.24f,
            paint = subPaint
        )
    }
    bmp
}

/**
 * Creates a high-visibility authentic Indian Railways trilingual station board
 * (available in Mustard-Yellow monument style or Southern Railway Royal-Blue & Gold fascia style)
 * with double borders, Indian Railways emblem roundels on left/right, bold Malayalam/English/Hindi
 * station title, and station code / platform subtitle banner.
 */
internal fun createIndianRailwaysStationSignSpec(
    cacheKey: String,
    bgColorInt: Int,
    borderColorInt: Int,
    accentBandColorInt: Int,
    malTitle: String,
    engTitle: String,
    subTitle: String,
    titleColorInt: Int,
    subColorInt: Int,
    isDoubleSided: Boolean = true,
    bmpWidth: Int = 960,
    bmpHeight: Int = 240,
    badgeLabel: String = "IR",
    badgeBgColorInt: Int = 0xFFB91C1C.toInt()
): SignboardQuadSpec = SignboardQuadSpec(
    cacheKey = cacheKey,
    bmpWidth = bmpWidth,
    bmpHeight = bmpHeight,
    isDoubleSided = isDoubleSided,
    backplateColor = Color(0xFF1E293B),
    backplateBorderColor = Color(borderColorInt)
) {
    val bmp = Bitmap.createBitmap(bmpWidth, bmpHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val w = bmpWidth.toFloat()
    val h = bmpHeight.toFloat()

    canvas.drawColor(bgColorInt)

    // Bottom accent ribbon band for subtitle / Southern Railway / Station Code
    val bandTop = h * 0.72f
    val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentBandColorInt
        style = Paint.Style.FILL
    }
    canvas.drawRect(8f, bandTop, w - 8f, h - 8f, bandPaint)

    // Outer & inner crisp borders
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = borderColorInt
        style = Paint.Style.STROKE
        strokeWidth = 8f
    }
    canvas.drawRoundRect(RectF(8f, 8f, w - 8f, h - 8f), 14f, 14f, borderPaint)
    borderPaint.strokeWidth = 3.5f
    canvas.drawLine(12f, bandTop, w - 12f, bandTop, borderPaint)

    // Left & Right Emblem Roundels
    val emblemR = h * 0.21f
    val emblemCy = bandTop * 0.52f
    val emblemFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    val emblemStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = borderColorInt
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    val badgeTextPaint = createSignTitlePaint(android.graphics.Color.WHITE).apply {
        textSize = if (badgeLabel.length >= 3) emblemR * 0.52f else emblemR * 0.68f
    }
    for (emblemCx in floatArrayOf(18f + emblemR + 12f, w - 18f - emblemR - 12f)) {
        emblemFill.color = badgeBgColorInt
        canvas.drawCircle(emblemCx, emblemCy, emblemR, emblemFill)
        canvas.drawCircle(emblemCx, emblemCy, emblemR, emblemStroke)
        canvas.drawCircle(emblemCx, emblemCy, emblemR * 0.74f, emblemStroke)
        canvas.drawText(badgeLabel, emblemCx, emblemCy + emblemR * 0.23f, badgeTextPaint)
    }

    val safeTextW = w - (emblemR * 4.6f) - 72f
    val malPaint = createSignTitlePaint(titleColorInt)
    val engPaint = createSignTitlePaint(titleColorInt).apply {
        letterSpacing = 0.05f
    }
    val subPaint = createSignSubPaint(subColorInt).apply {
        letterSpacing = 0.04f
    }

    drawFittedText(
        canvas = canvas,
        text = malTitle,
        x = w * 0.5f,
        y = h * 0.31f,
        maxWidth = safeTextW,
        baseTextSize = h * 0.24f,
        paint = malPaint
    )
    drawFittedText(
        canvas = canvas,
        text = engTitle,
        x = w * 0.5f,
        y = h * 0.62f,
        maxWidth = safeTextW,
        baseTextSize = h * 0.24f,
        paint = engPaint
    )
    drawFittedText(
        canvas = canvas,
        text = subTitle,
        x = w * 0.5f,
        y = h * 0.90f,
        maxWidth = w - 48f,
        baseTextSize = h * 0.165f,
        paint = subPaint
    )
    bmp
}

