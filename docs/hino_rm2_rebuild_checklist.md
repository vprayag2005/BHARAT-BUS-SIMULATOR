# Hino RM2 exterior rebuild

- [x] Establish the editable source baseline and record the reference mesh bounds and animation bindings.
- [x] Detail the coach shell, front, sides, rear, roof, and underbody.
- [x] Integrate exterior wipers, wheel hardware, cabin upholstery and curtains, and optical details.
- [x] Bake and integrate the livery, material atlases, glass, and reflection lighting.
- [x] Compile the hero mesh and traffic LODs and wire the comparison flag.
- [x] Compare matching Blender views and correct visible issues.
- [ ] Capture matching Android views and verify the drive, traffic render, suspension, lighting, and timings.

## Review

The previous packaged HRM4 file contained UTF-8 replacement bytes and failed the indexed loader. The baseline sheet uses a clean recompilation of the original coach source and its original atlases for a like-for-like asset comparison. The runtime flag selects the original procedural coach that the game used when the asset failed.

The final atlas omits all bus lettering and numbers, including the registration plates, livery, and tyre sidewalls. The windscreen insert and its trim have been removed. The front, side, and rear glass use lighter tint, with reflections strongest at grazing angles. The original cockpit HUD remains part of the game interface. The revised roof view frames the full outline. These views were rendered in Blender and show asset geometry and materials. The Blender wet asphalt and night lighting are local to the review scene.

- [Matching daylight and detail views](hino_rm2_daylight_review.jpg)
- [Day, night, wet and dry views](hino_rm2_conditions_review.jpg)

## Asset verification

| Asset | Triangles |
| --- | ---: |
| Source baseline | 199,703 |
| LOD0 | 226,185 |
| LOD1 | 49,456 |
| LOD2 | 15,046 |

The source and LOD0 minimum and maximum coordinates are identical. The model retains the original wheel and steering pivots and the existing door flags. The renderer uses the existing cubemap and shadow atlas. Both shader programs linked in a desktop OpenGL ES 3.0 context. All 12 levels of each 2048 × 2048 ETC2 atlas uploaded in that context. The traffic glass uses opaque reflection shading at the reduced-detail distances.

The debug APK assembled and contains the same seven coach assets as the final bake. The Hino mesh validation and procedural fallback test suites passed.

The previous build was visible on an Android handset. The handset disconnected before the revised glass could be installed and tested. Matching Android camera captures, functional driving and lighting verification, startup time, and live render-scale verification remain open.

The optical parts use the game's headlight, brake, reverse and indicator signals to drive emissive lenses. The scope of this change is the bus model and its renderer. The game would need a separate world-lighting change for headlight beams projected onto the road.

| Android location | FPS | CPU ms | GPU ms | Draw calls | Frame triangles |
| --- | --- | --- | --- | --- | --- |
| Sakthan Thampuran stand, Bay 1 | Unmeasured | Unmeasured | Unmeasured | Unmeasured | Unmeasured |
| Swaraj Round | Unmeasured | Unmeasured | Unmeasured | Unmeasured | Unmeasured |

## Rebuild

```powershell
python tools/compile_hino_rm2_android_mesh.py --output-dir build/hino_rm2_base
blender -b --python-exit-code 1 --python tools/blender/detail_hino_rm2_coach.py -- build/hino_rm2_base app/src/main/assets
gradle :app:compileDebugKotlin
java --class-path "$kotlinClasses;$kotlinStdlib;$androidSdkJar" tools/BakeHinoAtlases.java app/src/main/assets
gradle :app:assembleDebug
```

The Java command uses the debug Kotlin class directory, the installed Kotlin standard library JAR, and the compile SDK's `android.jar`. Use `gradle :app:assembleDebug -PlegacyBusExterior=true` for the procedural coach and previous traffic models.
