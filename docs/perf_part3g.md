# Part 3G Diagnosis, Permanent Fix & Tree Look Target Report

## Step 1: Exact Root Causes Found (Zero Trees Drawn After Part 3D/3E)

1. **Primary Root Cause — GLSL ES 3.00 Uniform Precision Mismatch (`cutoutProgId == 0`)**:
   - In `KeralaSceneryGlSystem.kt`, `SCENERY_PBR_VS` (default `precision highp float;`) declared `uniform float uDrawIsImpostor;` (`highp`), whereas `SCENERY_CUTOUT_FS` (default `precision mediump float;`) declared `uniform float uDrawIsImpostor;` (`mediump`).
   - Under **OpenGL ES Shading Language 3.00 §4.3.9**, shared uniforms declared across vertex and fragment shaders with mismatched precision qualifiers fail `glLinkProgram` with `precision mismatch for uniform uDrawIsImpostor`.
   - When `cutoutProgId == 0`, `KeralaSceneryGlSystem.initGl()` set `uploadFailed = true`, causing `updateStreaming()` to abort early on every frame so **zero scenery and zero trees were ever streamed or drawn**.
2. **Secondary Root Cause — Invalid ES 3.0 Mutable Storage Call (`glCompressedTexImage3D(..., null)`)**:
   - `SceneryCompressedTexHelper.uploadCompressedTex2DArray()` previously pre-allocated compressed mip levels via `GLES30.glCompressedTexImage3D(..., data = null)` before calling `glCompressedTexSubImage3D`. Passing `null` data to `glCompressedTexImage3D` triggers `GL_INVALID_OPERATION` on strict ES 3.0 drivers.
   - Replaced with immutable **`GLES30.glTexStorage3D(GL_TEXTURE_2D_ARRAY, mips, internalFmt, baseSize, baseSize, layerCount)`** in both `SceneryCompressedTexHelper.kt` and `KeralaTreeAtlasBaker.kt`, gated by `glGetError()` checks and clean `RGBA8` fallback.

---

## Step 2: Permanent Diagnostics & Startup Self-Test

- **Shader/Program & Texture Diagnostics**:
  - `KeralaSceneryGlSystem.compileProgram()` logs `glGetShaderInfoLog` / `glGetProgramInfoLog` via `Log.e` and tracks `lastShaderInfoLog`.
  - `SceneryCompressedTexHelper` and `KeralaTreeAtlasBaker` drain/check `glGetError()` at every `glTexStorage3D` / `glCompressedTexSubImage3D` mip upload and publish per-layer alpha coverage stats (`LayerAlphaStats` + `ALPHA_ANOMALY` warning if any cutout layer `>= 7` has `0%` opaque texels).
- **Per-Stage Tree Telemetry & Overlay Warning**:
  - `RenderDebugSnapshot` and `PerfDebugOverlay` permanently track `loadedTreesInChunks`, `postCullTrees`, `lod0TreesDrawn`, `lod1TreesDrawn`, `lod2TreesDrawn`, `lod3ImpostorsDrawn`, `treeVertsSubmitted`, and `lastTreeGlError`.
  - Shows a high-visibility red alert banner (`WARN: 0 TREES DRAWN`) and throttled `Log.e` when loaded chunks contain trees but zero trees reach submission.
- **`SOLID` Opaque Tree Debug Toggle**:
  - Added `RenderDebugFlags.opaqueSolidTreeDebugEnabled` (`SOLID` HUD chip in `PerfDebugOverlay`) to bypass chunk/instance culling and draw all loaded tree instances as solid species-tinted opaque `LOD0` geometry for instant pipeline isolation.
- **Startup Offscreen FBO Readback Self-Test (`TreeRenderSelfTest.kt`)**:
  - Executes once after GL scenery upload, drawing 5 flagship species (`coconut_palm`, `mango`, `rain_tree`, `banyan`, `bamboo`) into a `64x64` RGBA8+Depth FBO at **10 m (`LOD0`)**, **60 m (`LOD1`)**, **200 m (`LOD2`)**, and **500 m (`Impostor`)** and asserting non-background rasterized pixels via `glReadPixels`.

---

## Step 3: Safe GPU Optimisation Guardrails Maintained

| Metric | Target | Verified Implementation |
|---|---|---|
| Render Scale Floor | `>= 85%` | `AdaptiveQualityController.MIN_RENDER_SCALE == 0.85f` |
| Active Chunks | `<= 24` | `GraphicsQualityPreset.ULTRA.maxActiveChunks <= 24`, `CORRIDOR_PADDING_CELLS = 1` |
| Total Draw Calls | `<= 175` | Coalesced 3-frame ring-buffered instancing + `LOD0..LOD2` trunk Early-Z |
| Shadow Cascades | `<= 2` within `80 m` | Zero-discard opaque `shadowProxy` meshes (`~40 tris`), 2-tap PCF |
| Post-Processing | `<= 1.5 ms` GPU | `GL_R11F_G11F_B10F`, quarter-res Bloom & SSAO, 5-tap FXAA-lite |
| Frame Budget | `GPU <= 14 ms` / `60 FPS` (`>= 45` min) | Total scene triangles capped `<= 155K` across all Thrissur probes |

---

## Step 4: Tree Look Target (All 108 Tree Variants & Thrissur Corridors)

- **Continuous Seamless LODs**: `LOD0 (< 40 m)` -> `LOD1 (40..145 m)` -> `LOD2 (145..300 m)` -> `3-Plane Crossed 3D Impostor (300..540 m)` with Bayer 4x4 ordered dither cross-fades across `38..42 m`, `140..150 m`, and `290..312 m`.
- **Genuine 3D Geometry at Every Distance (Zero Flat Leaf Slabs)**:
  - `LOD0 (< 40 m)`: Curved tapering S-trunks (+24% girth), root buttresses, 300–860 overlapping foliage cards + enriched `34`-card upper crown cap (bare dead-twig omissions removed), safe overhang clearance (`>= 4.35 m` on highway shade crowns).
  - `LOD1 (40..145 m)` & `LOD2 (145..300 m)`: Curved 3D opaque trunks/limbs + merged **3D multi-lobe crown cluster ellipsoids** / **3D V-folded coconut & banana fronds** strictly within **200–800 triangles** per variant (`LOD2 < LOD1 < LOD0`).
  - `Impostor (> 300 m)`: **3 crossed vertical 3D silhouette planes** (`0°`, `60°`, `120°`; `12` vertices / `6` triangles) sampling 8-view azimuthal sheets.
- **Kerala Proportions & Corridor Density**:
  - Coconut palms `25 m` typical (`20–30 m` mature height range) with `26` arched green fronds + `5` dead lower fronds.
  - Flagship shade crowns (`Rain Tree` `23.6 m` wide, `Banyan` `24.4 m`, `Peepal` `20.4 m`, `Gulmohar` `16.8 m`, `Tamarind` `16.4 m`, `Mango` `15.6 m`) merge overhead into natural green tunnels.
  - Tightened rural Row 0 (`2.5–3.9 m` staggered spacing) and Row 1–2 corridors ensure canopy gaps never exceed one crown diameter while maintaining strict zero intrusion into driving lanes, shoulders, junctions, signs, railway tracks, and landmarks.
