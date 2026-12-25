package com.bharatbussim.game.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.bharatbussim.game.R
import com.bharatbussim.game.model.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Authentic Wadakkanchery Town (SH 22, Thrissur District, Kerala) 3D Roadside Streetscape Renderer.
 *
 * Renders continuous rows of closely packed, mismatched 2- to 3-storey Kerala concrete commercial
 * buildings along BOTH East and West sides of SH 22 (Z = 1852..2026m), textured directly from
 * high-resolution candid architectural photographs (`wadakkancherry_shops_east` &
 * `wadakkancherry_shops_west`) combined with true 3D volumetric concrete bodies, monsoon mold
 * stains, rooftop Sintex water tanks, rusted corrugated awnings, broken footpath slabs, and open
 * roadside storm-drain covers.
 *
 * Road Design Rule Guarantee:
 * - SH 22 carriageway (X = 86.4..97.6) and shoulders (X = 84.0..100.0) remain 100% clear.
 * - All footpath slabs, open drains, awnings, bus shelter, and buildings sit strictly outside the
 *   road & shoulder boundaries (`X <= 83.9` West, `X >= 100.1` East).
 * - Preserves full clearance around Kerala road signs (`L_WADAKKANCHERY_ROB_SB` at Z=1858 East,
 *   `L_WADAKKANCHERY_TOWN_NB` at Z=1872 West, `L_WADAKKANCHERY_TOWN_SB` at Z=1968 East),
 *   the Southern Railway corridor (`X >= 155` East), and the SH 22 Fuel Station (`Z = 2110` West).
 */
internal object WadakkancheryTown3DRenderer {

    private const val ROAD_CENTER_X = 92.0f

    // Authentic weathered Kerala small-town concrete & monsoon palette
    private val ConcreteAgedCream = Color(0xFFD5CEBE)
    private val ConcreteAgedGrey = Color(0xFFB3AFA5)
    private val ConcreteMoldDark = Color(0xFF56554C)
    private val ConcreteParapetStain = Color(0xFF6B6A5F)
    private val ConcreteOchreFaded = Color(0xFFC19A63)
    private val ConcreteBlueFaded = Color(0xFF8FA7B8)
    private val LateriteBrickWall = Color(0xFF8B4732)
    private val LateriteBrickDark = Color(0xFF6B3222)
    private val RoofSlabWeathered = Color(0xFF7A7770)
    private val RoofTarStained = Color(0xFF4F4E49)
    private val RustedTinAwning = Color(0xFF6E4332)
    private val RustedTinAwningDark = Color(0xFF4C2E22)
    private val RustedSteelPost = Color(0xFF453B36)
    private val WaterTankBlack = Color(0xFF1E2226)
    private val WaterTankCap = Color(0xFF2F353B)
    private val FootpathSlabLight = Color(0xFFA6A093)
    private val FootpathSlabMid = Color(0xFF8E887C)
    private val FootpathSlabBroken = Color(0xFF7A7469)
    private val DrainTrenchDark = Color(0xFF282622)
    private val DrainGrateIron = Color(0xFF4B443E)
    private val ShelterRoofTerracotta = Color(0xFFA9442A)
    private val ShelterPlaster = Color(0xFFDDD3C0)
    private val ShelterBenchWood = Color(0xFF6F482A)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cachedEastSourceBmp: Bitmap? = null

    @Volatile
    private var cachedWestSourceBmp: Bitmap? = null

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    private fun sh22CenterXAt(z: Float): Float {
        if (z <= 1930f) return ROAD_CENTER_X
        val t = ((z - 1930f) / 70f).coerceIn(0f, 1f)
        return ROAD_CENTER_X + t * 0.5f
    }

    private fun loadSourcePhoto(isEastPhoto: Boolean): Bitmap? {
        val existing = if (isEastPhoto) cachedEastSourceBmp else cachedWestSourceBmp
        if (existing != null && !existing.isRecycled) return existing
        val ctx = appContext ?: return null
        return synchronized(this) {
            val recheck = if (isEastPhoto) cachedEastSourceBmp else cachedWestSourceBmp
            if (recheck != null && !recheck.isRecycled) return recheck
            val resId = if (isEastPhoto) {
                R.drawable.wadakkancherry_shops_east_1795341250916
            } else {
                R.drawable.wadakkancherry_shops_west_1795341250269
            }
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            val decoded = try {
                BitmapFactory.decodeResource(ctx.resources, resId, opts)
            } catch (_: Throwable) {
                null
            }
            if (isEastPhoto) {
                cachedEastSourceBmp = decoded
            } else {
                cachedWestSourceBmp = decoded
            }
            decoded
        }
    }

    /**
     * Crops a sharp architectural shopfront section from the candid Wadakkancherry photograph so
     * each 3D building displays its own true-to-life storefronts, peeling paint, monsoon mold stains,
     * rusted shutters, and hand-painted Malayalam/English signboards without sky or road overlap.
     */
    private fun createFacadeCropSpec(
        cacheKey: String,
        isEastPhoto: Boolean,
        u0: Float,
        u1: Float,
        v0: Float,
        v1: Float,
        outW: Int,
        outH: Int,
        fallbackColorInt: Int
    ): SignboardQuadSpec = SignboardQuadSpec(
        cacheKey = cacheKey,
        bmpWidth = outW,
        bmpHeight = outH,
        isDoubleSided = false,
        renderBitmap = {
            val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val src = loadSourcePhoto(isEastPhoto)
            if (src != null && !src.isRecycled) {
                val sx0 = (u0 * src.width).toInt().coerceIn(0, src.width - 2)
                val sx1 = (u1 * src.width).toInt().coerceIn(sx0 + 1, src.width)
                val sy0 = (v0 * src.height).toInt().coerceIn(0, src.height - 2)
                val sy1 = (v1 * src.height).toInt().coerceIn(sy0 + 1, src.height)
                val srcRect = Rect(sx0, sy0, sx1, sy1)
                val dstRect = Rect(0, 0, outW, outH)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    isDither = true
                }
                canvas.drawBitmap(src, srcRect, dstRect, paint)
            } else {
                canvas.drawColor(fallbackColorInt)
            }
            out
        }
    )

    // Predefined cropped facade specs from the two candid Wadakkancherry photographs
    // East photo (8 authentic shopfronts grouped into mismatched architectural blocks):
    private val facadeTextilesJewellery by lazy {
        createFacadeCropSpec(
            cacheKey = "WADAK_FACADE_TEXTILES_JEWELLERY_V1",
            isEastPhoto = true,
            u0 = 0.004f, u1 = 0.285f, v0 = 0.008f, v1 = 0.692f,
            outW = 768, outH = 768,
            fallbackColorInt = 0xFFC5BFB2.toInt()
        )
    }
    private val facadeGaneshBakery by lazy {
        createFacadeCropSpec(
            cacheKey = "WADAK_FACADE_GANESH_BAKERY_V1",
            isEastPhoto = true,
            u0 = 0.285f, u1 = 0.398f, v0 = 0.052f, v1 = 0.692f,
            outW = 384, outH = 768,
            fallbackColorInt = 0xFF8B4732.toInt()
        )
    }
    private val facadeMobileCare by lazy {
        createFacadeCropSpec(
            cacheKey = "WADAK_FACADE_MOBILE_CARE_V1",
            isEastPhoto = true,
            u0 = 0.398f, u1 = 0.484f, v0 = 0.228f, v1 = 0.692f,
            outW = 320, outH = 512,
            fallbackColorInt = 0xFFB0ACA2.toInt()
        )
    }
    private val facadeMedicalFruits by lazy {
        createFacadeCropSpec(
            cacheKey = "WADAK_FACADE_MEDICAL_FRUITS_V1",
            isEastPhoto = true,
            u0 = 0.484f, u1 = 0.700f, v0 = 0.246f, v1 = 0.692f,
            outW = 768, outH = 512,
            fallbackColorInt = 0xFFCEC7B8.toInt()
        )
    }
    private val facadeKalaChayakada by lazy {
        createFacadeCropSpec(
            cacheKey = "WADAK_FACADE_KALA_CHAYAKADA_V1",
            isEastPhoto = true,
            u0 = 0.700f, u1 = 0.838f, v0 = 0.246f, v1 = 0.692f,
            outW = 512, outH = 512,
            fallbackColorInt = 0xFF858176.toInt()
        )
    }
    private val facadeHotelCanteen by lazy {
        createFacadeCropSpec(
            cacheKey = "WADAK_FACADE_HOTEL_CANTEEN_V1",
            isEastPhoto = true,
            u0 = 0.838f, u1 = 0.996f, v0 = 0.145f, v1 = 0.692f,
            outW = 512, outH = 640,
            fallbackColorInt = 0xFFB8B4AA.toInt()
        )
    }

    // West photo (7 authentic shopfronts grouped into mismatched ochre/blue/cream/grey blocks):
    private val facadeHardwareProvision by lazy {
        createFacadeCropSpec(
            cacheKey = "WADAK_FACADE_HARDWARE_PROVISION_V1",
            isEastPhoto = false,
            u0 = 0.044f, u1 = 0.330f, v0 = 0.125f, v1 = 0.802f,
            outW = 768, outH = 768,
            fallbackColorInt = 0xFFC19A63.toInt()
        )
    }
    private val facadeIndianOpticals by lazy {
        createFacadeCropSpec(
            cacheKey = "WADAK_FACADE_INDIAN_OPTICALS_V1",
            isEastPhoto = false,
            u0 = 0.330f, u1 = 0.448f, v0 = 0.165f, v1 = 0.802f,
            outW = 384, outH = 768,
            fallbackColorInt = 0xFF8FA7B8.toInt()
        )
    }
    private val facadeBakeryBookstall by lazy {
        createFacadeCropSpec(
            cacheKey = "WADAK_FACADE_BAKERY_BOOKSTALL_V1",
            isEastPhoto = false,
            u0 = 0.448f, u1 = 0.688f, v0 = 0.185f, v1 = 0.802f,
            outW = 768, outH = 640,
            fallbackColorInt = 0xFFD5CEBE.toInt()
        )
    }
    private val facadeStudioChayakada by lazy {
        createFacadeCropSpec(
            cacheKey = "WADAK_FACADE_STUDIO_CHAYAKADA_V1",
            isEastPhoto = false,
            u0 = 0.688f, u1 = 0.954f, v0 = 0.365f, v1 = 0.802f,
            outW = 768, outH = 512,
            fallbackColorInt = 0xFF9C978D.toInt()
        )
    }

    private data class ShopBuildingSpec(
        val isEastSide: Boolean,
        val zStart: Float,
        val zEnd: Float,
        val heightM: Float,
        val depthM: Float,
        val setbackJitterM: Float,
        val wallColor: Color,
        val parapetColor: Color,
        val roofColor: Color,
        val facadeSpec: SignboardQuadSpec,
        val hasAwning: Boolean,
        val awningHeightM: Float = 3.55f,
        val waterTankCount: Int = 1,
        val hasTerraceShed: Boolean = false
    )

    private val wadakkancheryShopBuildings: List<ShopBuildingSpec> by lazy {
        listOf(
            // =========================================================================
            // EAST SIDE BLOCK 1 (Z = 1872..1958, strictly clear of L_WADAKKANCHERY_ROB_SB
            // at Z=1858 and L_WADAKKANCHERY_TOWN_SB at Z=1968, and 36m clear of rail)
            // =========================================================================
            ShopBuildingSpec(
                isEastSide = true,
                zStart = 1872.0f, zEnd = 1891.5f,
                heightM = 10.6f, depthM = 13.8f, setbackJitterM = 0.0f,
                wallColor = ConcreteAgedGrey, parapetColor = ConcreteMoldDark, roofColor = RoofSlabWeathered,
                facadeSpec = facadeTextilesJewellery,
                hasAwning = false, waterTankCount = 1, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = true,
                zStart = 1891.5f, zEnd = 1900.8f,
                heightM = 9.8f, depthM = 12.2f, setbackJitterM = 0.35f,
                wallColor = LateriteBrickWall, parapetColor = LateriteBrickDark, roofColor = RoofTarStained,
                facadeSpec = facadeGaneshBakery,
                hasAwning = true, awningHeightM = 3.45f, waterTankCount = 1, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = true,
                zStart = 1900.8f, zEnd = 1908.2f,
                heightM = 7.4f, depthM = 11.4f, setbackJitterM = 0.15f,
                wallColor = ConcreteAgedCream, parapetColor = ConcreteParapetStain, roofColor = RoofSlabWeathered,
                facadeSpec = facadeMobileCare,
                hasAwning = false, waterTankCount = 1, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = true,
                zStart = 1908.2f, zEnd = 1926.8f,
                heightM = 7.3f, depthM = 12.8f, setbackJitterM = -0.10f,
                wallColor = ConcreteAgedCream, parapetColor = ConcreteMoldDark, roofColor = RoofSlabWeathered,
                facadeSpec = facadeMedicalFruits,
                hasAwning = true, awningHeightM = 5.95f, waterTankCount = 2, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = true,
                zStart = 1926.8f, zEnd = 1939.2f,
                heightM = 7.2f, depthM = 11.8f, setbackJitterM = 0.25f,
                wallColor = ConcreteAgedGrey, parapetColor = ConcreteMoldDark, roofColor = RoofTarStained,
                facadeSpec = facadeKalaChayakada,
                hasAwning = true, awningHeightM = 3.55f, waterTankCount = 1, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = true,
                zStart = 1939.2f, zEnd = 1957.0f,
                heightM = 8.8f, depthM = 13.4f, setbackJitterM = -0.15f,
                wallColor = ConcreteAgedGrey, parapetColor = ConcreteParapetStain, roofColor = RoofSlabWeathered,
                facadeSpec = facadeHotelCanteen,
                hasAwning = false, waterTankCount = 1, hasTerraceShed = true
            ),

            // =========================================================================
            // EAST SIDE BLOCK 2 (North of town cross-lane & L_WADAKKANCHERY_TOWN_SB, Z = 1978..2024)
            // =========================================================================
            ShopBuildingSpec(
                isEastSide = true,
                zStart = 1978.0f, zEnd = 1998.0f,
                heightM = 9.6f, depthM = 12.6f, setbackJitterM = 0.10f,
                wallColor = ConcreteOchreFaded, parapetColor = ConcreteMoldDark, roofColor = RoofTarStained,
                facadeSpec = facadeHardwareProvision,
                hasAwning = true, awningHeightM = 3.50f, waterTankCount = 1, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = true,
                zStart = 1998.0f, zEnd = 2007.6f,
                heightM = 9.2f, depthM = 11.5f, setbackJitterM = 0.40f,
                wallColor = ConcreteBlueFaded, parapetColor = ConcreteParapetStain, roofColor = RoofSlabWeathered,
                facadeSpec = facadeIndianOpticals,
                hasAwning = false, waterTankCount = 1, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = true,
                zStart = 2007.6f, zEnd = 2024.0f,
                heightM = 8.9f, depthM = 12.4f, setbackJitterM = 0.05f,
                wallColor = ConcreteAgedCream, parapetColor = ConcreteMoldDark, roofColor = RoofSlabWeathered,
                facadeSpec = facadeBakeryBookstall,
                hasAwning = true, awningHeightM = 5.45f, waterTankCount = 1, hasTerraceShed = false
            ),

            // =========================================================================
            // WEST SIDE CONTINUOUS SHOP ROW (Z = 1882..1998, strictly clear of
            // L_WADAKKANCHERY_TOWN_NB at Z=1872 and 112m clear of Fuel Station at Z=2110)
            // =========================================================================
            ShopBuildingSpec(
                isEastSide = false,
                zStart = 1882.0f, zEnd = 1903.0f,
                heightM = 9.9f, depthM = 13.5f, setbackJitterM = 0.0f,
                wallColor = ConcreteOchreFaded, parapetColor = ConcreteMoldDark, roofColor = RoofTarStained,
                facadeSpec = facadeHardwareProvision,
                hasAwning = true, awningHeightM = 3.50f, waterTankCount = 1, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = false,
                zStart = 1903.0f, zEnd = 1912.6f,
                heightM = 9.4f, depthM = 11.8f, setbackJitterM = 0.35f,
                wallColor = ConcreteBlueFaded, parapetColor = ConcreteParapetStain, roofColor = RoofSlabWeathered,
                facadeSpec = facadeIndianOpticals,
                hasAwning = false, waterTankCount = 1, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = false,
                zStart = 1912.6f, zEnd = 1931.0f,
                heightM = 9.1f, depthM = 12.6f, setbackJitterM = -0.10f,
                wallColor = ConcreteAgedCream, parapetColor = ConcreteMoldDark, roofColor = RoofSlabWeathered,
                facadeSpec = facadeBakeryBookstall,
                hasAwning = true, awningHeightM = 5.50f, waterTankCount = 1, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = false,
                zStart = 1931.0f, zEnd = 1949.5f,
                heightM = 7.0f, depthM = 11.2f, setbackJitterM = 0.30f,
                wallColor = ConcreteAgedGrey, parapetColor = ConcreteMoldDark, roofColor = RoofTarStained,
                facadeSpec = facadeStudioChayakada,
                hasAwning = true, awningHeightM = 3.40f, waterTankCount = 1, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = false,
                zStart = 1949.5f, zEnd = 1969.0f,
                heightM = 10.4f, depthM = 13.6f, setbackJitterM = -0.05f,
                wallColor = ConcreteAgedGrey, parapetColor = ConcreteParapetStain, roofColor = RoofSlabWeathered,
                facadeSpec = facadeTextilesJewellery,
                hasAwning = false, waterTankCount = 2, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = false,
                zStart = 1969.0f, zEnd = 1984.0f,
                heightM = 7.3f, depthM = 12.0f, setbackJitterM = 0.25f,
                wallColor = ConcreteAgedCream, parapetColor = ConcreteMoldDark, roofColor = RoofTarStained,
                facadeSpec = facadeMedicalFruits,
                hasAwning = true, awningHeightM = 5.85f, waterTankCount = 1, hasTerraceShed = false
            ),
            ShopBuildingSpec(
                isEastSide = false,
                zStart = 1984.0f, zEnd = 1998.5f,
                heightM = 8.6f, depthM = 12.8f, setbackJitterM = 0.0f,
                wallColor = ConcreteAgedGrey, parapetColor = ConcreteParapetStain, roofColor = RoofSlabWeathered,
                facadeSpec = facadeHotelCanteen,
                hasAwning = false, waterTankCount = 1, hasTerraceShed = true
            )
        )
    }

    /**
     * Draws the weathered roadside town concrete verge aprons and dark recessed storm-drain strips
     * strictly OUTSIDE SH 22's carriageway and shoulders (`X >= 100.1` East, `X <= 83.9` West).
     */
    internal fun DrawScope.drawWadakkancheryTownGround(
        rig: CameraRig,
        path: Path,
        camEye: Vec3
    ) {
        if (rig.recorder == null && hypot(camEye.x - ROAD_CENTER_X, camEye.z - 1935f) > 520f) return

        // East weathered concrete verge & setback apron (Z = 1868..2028)
        drawRoadsideApronStrip(rig, path, isEast = true, z0 = 1868f, z1 = 1962f)
        drawRoadsideApronStrip(rig, path, isEast = true, z0 = 1974f, z1 = 2028f)

        // West weathered concrete verge & setback apron (Z = 1850..2002)
        drawRoadsideApronStrip(rig, path, isEast = false, z0 = 1850f, z1 = 1866f)
        drawRoadsideApronStrip(rig, path, isEast = false, z0 = 1878f, z1 = 2002f)
    }

    private fun DrawScope.drawRoadsideApronStrip(
        rig: CameraRig,
        path: Path,
        isEast: Boolean,
        z0: Float,
        z1: Float
    ) {
        val c0 = sh22CenterXAt(z0)
        val c1 = sh22CenterXAt(z1)
        val sign = if (isEast) 1f else -1f
        val innerOff = 8.15f * sign
        val outerOff = 27.5f * sign

        // Worn earth/concrete commercial setback ground pad
        val p0 = Vec3(c0 + innerOff, 0.052f, z0)
        val p1 = Vec3(c0 + outerOff, 0.052f, z0)
        val p2 = Vec3(c1 + outerOff, 0.052f, z1)
        val p3 = Vec3(c1 + innerOff, 0.052f, z1)
        if (rig.buildClippedQuadPath(path, p0, p1, p2, p3)) {
            drawPath(path, Color(0xFF7B7468))
        }

        // Open roadside storm-drain channel strip strictly outside shoulder (8.15m..8.95m from road center)
        val drainInner = 8.15f * sign
        val drainOuter = 8.95f * sign
        val d0 = Vec3(c0 + drainInner, 0.058f, z0)
        val d1 = Vec3(c0 + drainOuter, 0.058f, z0)
        val d2 = Vec3(c1 + drainOuter, 0.058f, z1)
        val d3 = Vec3(c1 + drainInner, 0.058f, z1)
        if (rig.buildClippedQuadPath(path, d0, d1, d2, d3)) {
            drawPath(path, DrainTrenchDark)
        }
    }

    private val cachedTownFaces: List<QuadFace3D> by lazy {
        val faces = ArrayList<QuadFace3D>(2200)

        fun addBox(
            minX: Float, minY: Float, minZ: Float,
            maxX: Float, maxY: Float, maxZ: Float,
            topCol: Color,
            sideCol: Color = topCol,
            frontBackCol: Color = sideCol,
            bottomCol: Color? = null
        ) {
            faces.add(QuadFace3D(Vec3(minX, maxY, minZ), Vec3(minX, maxY, maxZ), Vec3(maxX, maxY, maxZ), Vec3(maxX, maxY, minZ), topCol, null, 0f, 0f, 0f, 1f, 0f))
            if (bottomCol != null) {
                faces.add(QuadFace3D(Vec3(minX, minY, maxZ), Vec3(minX, minY, minZ), Vec3(maxX, minY, minZ), Vec3(maxX, minY, maxZ), bottomCol, null, 0.08f, 0f, 0f, -1f, 0f))
            }
            faces.add(QuadFace3D(Vec3(minX, minY, minZ), Vec3(maxX, minY, minZ), Vec3(maxX, maxY, minZ), Vec3(minX, maxY, minZ), frontBackCol, null, 0f, 0f, 0f, 0f, -1f))
            faces.add(QuadFace3D(Vec3(maxX, minY, maxZ), Vec3(minX, minY, maxZ), Vec3(minX, maxY, maxZ), Vec3(maxX, maxY, maxZ), frontBackCol, null, 0f, 0f, 0f, 0f, 1f))
            faces.add(QuadFace3D(Vec3(minX, minY, maxZ), Vec3(minX, minY, minZ), Vec3(minX, maxY, minZ), Vec3(minX, maxY, maxZ), sideCol, null, 0f, 0f, -1f, 0f, 0f))
            faces.add(QuadFace3D(Vec3(maxX, minY, minZ), Vec3(maxX, minY, maxZ), Vec3(maxX, maxY, maxZ), Vec3(maxX, maxY, minZ), sideCol, null, 0f, 0f, 1f, 0f, 0f))
        }

        fun addWaterTank(cx: Float, baseY: Float, cz: Float, radius: Float = 0.62f, height: Float = 1.38f) {
            // Raised concrete tank plinth
            addBox(
                cx - radius - 0.10f, baseY, cz - radius - 0.10f,
                cx + radius + 0.10f, baseY + 0.24f, cz + radius + 0.10f,
                ConcreteMoldDark, ConcreteParapetStain, ConcreteParapetStain
            )
            // 8-sided black ribbed Sintex rooftop water tank
            val sides = 8
            val y0 = baseY + 0.24f
            val y1 = y0 + height
            for (s in 0 until sides) {
                val a0 = (s.toFloat() / sides) * (2f * PI.toFloat())
                val a1 = ((s + 1).toFloat() / sides) * (2f * PI.toFloat())
                val x0 = cx + cos(a0) * radius
                val z0 = cz + sin(a0) * radius
                val x1 = cx + cos(a1) * radius
                val z1 = cz + sin(a1) * radius
                val nx = cos((a0 + a1) * 0.5f)
                val nz = sin((a0 + a1) * 0.5f)
                val col = if ((s and 1) == 0) WaterTankBlack else WaterTankCap
                faces.add(
                    QuadFace3D(
                        Vec3(x0, y0, z0), Vec3(x1, y0, z1),
                        Vec3(x1, y1, z1), Vec3(x0, y1, z0),
                        col, null, 0f, 0f, nx, 0f, nz
                    )
                )
            }
            // Tank top lid & neck cap
            addBox(cx - radius * 0.78f, y1, cz - radius * 0.78f, cx + radius * 0.78f, y1 + 0.08f, cz + radius * 0.78f, WaterTankCap)
            addBox(cx - 0.24f, y1 + 0.08f, cz - 0.24f, cx + 0.24f, y1 + 0.20f, cz + 0.24f, WaterTankBlack)
        }

        // 1. Build all closely packed, mismatched 2- to 3-storey Wadakkanchery Town commercial buildings
        for ((idx, b) in wadakkancheryShopBuildings.withIndex()) {
            val midZ = (b.zStart + b.zEnd) * 0.5f
            val roadCx = sh22CenterXAt(midZ)
            val baseFaceDist = 12.25f + b.setbackJitterM
            val frontX: Float
            val backX: Float
            if (b.isEastSide) {
                frontX = roadCx + baseFaceDist
                backX = frontX + b.depthM
            } else {
                frontX = roadCx - baseFaceDist
                backX = frontX - b.depthM
            }
            val minX = min(frontX, backX)
            val maxX = max(frontX, backX)
            val baseY = 0.06f
            val topY = baseY + b.heightM

            // Solid 3D concrete structural volume (weathered sides, rear, and stained roof)
            addBox(
                minX, baseY, b.zStart,
                maxX, topY, b.zEnd,
                topCol = b.roofColor,
                sideCol = b.wallColor,
                frontBackCol = b.wallColor
            )

            // Monsoon-stained rooftop parapet wall (3 sides + front coping ledge)
            val paraH = 0.78f
            val paraT = 0.28f
            // Rear & side parapets
            if (b.isEastSide) {
                addBox(maxX - paraT, topY, b.zStart, maxX, topY + paraH, b.zEnd, b.parapetColor)
                addBox(frontX, topY, b.zStart, frontX + paraT, topY + paraH * 0.65f, b.zEnd, b.parapetColor)
            } else {
                addBox(minX, topY, b.zStart, minX + paraT, topY + paraH, b.zEnd, b.parapetColor)
                addBox(frontX - paraT, topY, b.zStart, frontX, topY + paraH * 0.65f, b.zEnd, b.parapetColor)
            }
            addBox(minX, topY, b.zStart, maxX, topY + paraH, b.zStart + paraT, b.parapetColor)
            addBox(minX, topY, b.zEnd - paraT, maxX, topY + paraH, b.zEnd, b.parapetColor)

            // Photorealistic cropped Wadakkancherry storefront facade quad mounted 0.07m proud of front wall
            val signQuadX = if (b.isEastSide) frontX - 0.07f else frontX + 0.07f
            val v0: Vec3
            val v1: Vec3
            val v2: Vec3
            val v3: Vec3
            val fnx: Float
            if (b.isEastSide) {
                // Facing West (-X) toward SH 22: viewer's left is +Z (zEnd), viewer's right is -Z (zStart)
                v0 = Vec3(signQuadX, baseY + 0.04f, b.zEnd - 0.04f)
                v1 = Vec3(signQuadX, baseY + 0.04f, b.zStart + 0.04f)
                v2 = Vec3(signQuadX, topY - 0.04f, b.zStart + 0.04f)
                v3 = Vec3(signQuadX, topY - 0.04f, b.zEnd - 0.04f)
                fnx = -1f
            } else {
                // Facing East (+X) toward SH 22: viewer's left is -Z (zStart), viewer's right is +Z (zEnd)
                v0 = Vec3(signQuadX, baseY + 0.04f, b.zStart + 0.04f)
                v1 = Vec3(signQuadX, baseY + 0.04f, b.zEnd - 0.04f)
                v2 = Vec3(signQuadX, topY - 0.04f, b.zEnd - 0.04f)
                v3 = Vec3(signQuadX, topY - 0.04f, b.zStart + 0.04f)
                fnx = 1f
            }
            faces.add(
                QuadFace3D(
                    v0 = v0,
                    v1 = v1,
                    v2 = v2,
                    v3 = v3,
                    baseColor = b.wallColor,
                    signboard = b.facadeSpec,
                    biasDist = -0.05f,
                    nx = fnx,
                    ny = 0f,
                    nz = 0f
                )
            )

            // Optional rusted corrugated metal shop awning / sunshade projecting 1.25m over footpath
            // (stays >= 10.9m from road center, i.e., >= 5.3m clear of SH 22 asphalt!)
            if (b.hasAwning) {
                val proj = 1.25f
                val ayTop = baseY + b.awningHeightM
                val ayDrop = ayTop - 0.42f
                val outerX = if (b.isEastSide) frontX - proj else frontX + proj
                val zA = b.zStart + 0.25f
                val zB = b.zEnd - 0.25f
                if (b.isEastSide) {
                    faces.add(
                        QuadFace3D(
                            Vec3(frontX, ayTop, zA), Vec3(frontX, ayTop, zB),
                            Vec3(outerX, ayDrop, zB), Vec3(outerX, ayDrop, zA),
                            RustedTinAwning, null, 0f, 0f, -0.32f, 0.94f, 0f
                        )
                    )
                    faces.add(
                        QuadFace3D(
                            Vec3(outerX, ayDrop, zA), Vec3(outerX, ayDrop, zB),
                            Vec3(frontX, ayTop, zB), Vec3(frontX, ayTop, zA),
                            RustedTinAwningDark, null, 0f, 0f, 0.32f, -0.94f, 0f
                        )
                    )
                } else {
                    faces.add(
                        QuadFace3D(
                            Vec3(outerX, ayDrop, zA), Vec3(outerX, ayDrop, zB),
                            Vec3(frontX, ayTop, zB), Vec3(frontX, ayTop, zA),
                            RustedTinAwning, null, 0f, 0f, 0.32f, 0.94f, 0f
                        )
                    )
                    faces.add(
                        QuadFace3D(
                            Vec3(frontX, ayTop, zA), Vec3(frontX, ayTop, zB),
                            Vec3(outerX, ayDrop, zB), Vec3(outerX, ayDrop, zA),
                            RustedTinAwningDark, null, 0f, 0f, -0.32f, -0.94f, 0f
                        )
                    )
                }
            }

            // Rooftop Sintex black water tanks visible against the Kerala sky
            val tankOffsetX = if (b.isEastSide) frontX + 3.2f else frontX - 3.2f
            if (b.waterTankCount >= 1) {
                val tz1 = b.zStart + (b.zEnd - b.zStart) * (if ((idx and 1) == 0) 0.32f else 0.64f)
                addWaterTank(tankOffsetX, topY, tz1, radius = 0.64f, height = 1.42f)
            }
            if (b.waterTankCount >= 2) {
                val tz2 = b.zStart + (b.zEnd - b.zStart) * 0.74f
                addWaterTank(
                    if (b.isEastSide) frontX + 5.0f else frontX - 5.0f,
                    topY, tz2, radius = 0.56f, height = 1.24f
                )
            }

            // Optional corrugated-sheet rooftop terrace shed (iconic Kerala 2-storey commercial roof!)
            if (b.hasTerraceShed) {
                val shedMinX = if (b.isEastSide) frontX + 1.2f else frontX - b.depthM + 1.4f
                val shedMaxX = if (b.isEastSide) frontX + b.depthM - 1.4f else frontX - 1.2f
                val sz0 = b.zStart + 1.2f
                val sz1 = b.zEnd - 1.2f
                val shedH = 2.55f
                for (px in floatArrayOf(shedMinX + 0.3f, shedMaxX - 0.3f)) {
                    for (pz in floatArrayOf(sz0 + 0.3f, (sz0 + sz1) * 0.5f, sz1 - 0.3f)) {
                        addBox(px - 0.08f, topY, pz - 0.08f, px + 0.08f, topY + shedH, pz + 0.08f, RustedSteelPost)
                    }
                }
                addBox(
                    shedMinX - 0.35f, topY + shedH, sz0 - 0.35f,
                    shedMaxX + 0.35f, topY + shedH + 0.14f, sz1 + 0.35f,
                    RustedTinAwning, RustedTinAwningDark, RustedTinAwningDark, RustedTinAwningDark
                )
            }
        }

        // 2. Broken, uneven concrete footpath slabs & spaced open storm-drain slab covers
        //    Strictly outside the road shoulder (X = 100.15..103.85 East, X = 80.15..83.85 West)
        fun addFootpathAndDrainRun(isEast: Boolean, zStart: Float, zEnd: Float) {
            val sign = if (isEast) 1f else -1f
            var z = zStart
            var slabIdx = 0
            while (z < zEnd - 1.6f) {
                val slabLen = 2.1f + ((slabIdx * 37) % 5) * 0.22f
                val nextZ = min(z + slabLen, zEnd)
                val cx = sh22CenterXAt((z + nextZ) * 0.5f)
                val gap = 0.14f

                // Main weathered footpath concrete slab (slightly uneven heights & tones for realism)
                val fpInner = cx + sign * 9.05f
                val fpOuter = cx + sign * 11.85f
                val hJitter = ((slabIdx * 19) % 4) * 0.016f
                val slabCol = when (slabIdx % 3) {
                    0 -> FootpathSlabLight
                    1 -> FootpathSlabMid
                    else -> FootpathSlabBroken
                }
                addBox(
                    min(fpInner, fpOuter), 0.05f, z + gap * 0.5f,
                    max(fpInner, fpOuter), 0.18f + hJitter, nextZ - gap * 0.5f,
                    slabCol, FootpathSlabBroken, FootpathSlabBroken
                )

                // Alternating concrete drain cover slabs & open iron drain grates (leaving occasional open slots!)
                val dInner = cx + sign * 8.18f
                val dOuter = cx + sign * 8.98f
                if (slabIdx % 5 != 2) {
                    val isIronGrate = (slabIdx % 5 == 4)
                    val coverCol = if (isIronGrate) DrainGrateIron else FootpathSlabBroken
                    addBox(
                        min(dInner, dOuter), 0.06f, z + 0.12f,
                        max(dInner, dOuter), if (isIronGrate) 0.13f else 0.16f, nextZ - 0.12f,
                        coverCol, DrainTrenchDark, DrainTrenchDark
                    )
                }

                z = nextZ
                slabIdx++
            }
        }

        // East footpath runs (clear of ROB SB sign at Z=1858 and Town SB sign at Z=1968)
        addFootpathAndDrainRun(isEast = true, zStart = 1871.0f, zEnd = 1958.0f)
        addFootpathAndDrainRun(isEast = true, zStart = 1977.0f, zEnd = 2024.0f)
        // West footpath run (clear of Town NB sign at Z=1872)
        addFootpathAndDrainRun(isEast = false, zStart = 1881.5f, zEnd = 1998.5f)

        // 3. Classic Weathered Kerala Concrete Bus Waiting Shelter (West side, Z = 1852..1864,
        //    strictly outside SH 22 shoulder at X = 77.6..81.8, clear of ROB & Town NB sign at Z=1872)
        val sMinX = ROAD_CENTER_X - 14.4f
        val sMaxX = ROAD_CENTER_X - 10.2f
        val sZ0 = 1852.0f
        val sZ1 = 1864.0f
        addBox(sMinX, 0.06f, sZ0, sMaxX, 0.24f, sZ1, FootpathSlabLight)
        addBox(sMinX, 0.24f, sZ0 + 0.3f, sMinX + 0.45f, 3.05f, sZ1 - 0.3f, ShelterPlaster, ConcreteParapetStain, ShelterPlaster)
        addBox(sMinX, 0.24f, sZ0 + 0.3f, sMinX + 2.2f, 2.95f, sZ0 + 0.65f, ShelterPlaster)
        addBox(sMinX, 0.24f, sZ1 - 0.65f, sMinX + 2.2f, 2.95f, sZ1 - 0.3f, ShelterPlaster)
        for (pz in floatArrayOf(sZ0 + 0.8f, (sZ0 + sZ1) * 0.5f, sZ1 - 0.8f)) {
            addBox(sMaxX - 0.36f, 0.24f, pz - 0.12f, sMaxX - 0.12f, 3.15f, pz + 0.12f, RustedSteelPost)
        }
        addBox(sMinX - 0.4f, 3.05f, sZ0 - 0.4f, sMaxX + 0.35f, 3.45f, sZ1 + 0.4f, ShelterRoofTerracotta, RustedTinAwningDark, ShelterRoofTerracotta, ConcreteMoldDark)
        addBox(sMinX + 0.55f, 0.24f, sZ0 + 1.8f, sMinX + 1.45f, 0.72f, sZ1 - 1.8f, ShelterBenchWood)

        faces
    }

    internal fun collectWadakkancheryTownFacesNearCamera(
        camEye: Vec3,
        outFaces: MutableList<QuadFace3D>
    ) {
        if (hypot(camEye.x - ROAD_CENTER_X, camEye.z - 1935f) > 540f) return
        outFaces.addAll(cachedTownFaces)
    }

    internal fun collectAllWadakkancheryTownStaticFaces(outFaces: MutableList<QuadFace3D>) {
        outFaces.addAll(cachedTownFaces)
    }
}
