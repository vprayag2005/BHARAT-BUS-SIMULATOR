#!/usr/bin/env python3
"""
Generates 1024x1024 realistic weathered Kerala bus-stand PBR albedo textures
into app/src/main/assets/terminal_pbr/ for mipmapped ETC2 upload in GLES 3.0.

Materials:
  - Concrete apron with expansion joints, aggregate grain, dust & subtle dampness
  - Bay concrete slab with dual bus tyre tracks & subtle oil drip stain
  - 4 weathered Kerala compound-wall plasters (cream, ochre, pale green, blue-grey)
    with exposed grey plinth, monsoon dampness/algae, hairline cracks & coping stone
  - Weathered corrugated metal roof sheets & painted/rusted structural steel
  - Platform paver/concrete deck with yellow tactile safety strip
  - Realistic shopfronts (open rolling shutter + interior shelves, closed shutter)
  - Stormwater drain cover slabs, concrete kerb, worn road-paint white,
    and seamless concrete-backed bay number ground stencils (1..10).
"""

import os
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
OUT_DIR = os.path.join(REPO_ROOT, "app", "src", "main", "assets", "terminal_pbr")
SIZE = 1024


def fbm_noise(seed: int, size: int = SIZE, octaves=(4, 8, 16, 32, 64, 128), weights=(0.35, 0.25, 0.18, 0.12, 0.06, 0.04)) -> np.ndarray:
    """Tileable multi-octave value noise in [0, 1] using bilinear upsampling."""
    rng = np.random.default_rng(seed)
    acc = np.zeros((size, size), dtype=np.float32)
    w_sum = 0.0
    for grid_n, w in zip(octaves, weights):
        grid = rng.random((grid_n, grid_n), dtype=np.float32)
        img = Image.fromarray((grid * 255.0).astype(np.uint8), mode="L")
        up = np.asarray(img.resize((size, size), resample=Image.Resampling.BICUBIC), dtype=np.float32) / 255.0
        acc += up * w
        w_sum += w
    acc /= max(w_sum, 1e-6)
    return np.clip(acc, 0.0, 1.0)


def fine_grain(seed: int, size: int = SIZE, amp: float = 0.06) -> np.ndarray:
    rng = np.random.default_rng(seed)
    return (rng.standard_normal((size, size)).astype(np.float32) * amp)


def save_rgb(arr: np.ndarray, filename: str):
    os.makedirs(OUT_DIR, exist_ok=True)
    clamped = np.clip(arr, 0.0, 255.0).astype(np.uint8)
    path = os.path.join(OUT_DIR, filename)
    Image.fromarray(clamped, mode="RGB").save(path, format="PNG", optimize=True)
    print(f"Wrote {path}")


def make_concrete_base(seed: int, with_joints: bool = True) -> np.ndarray:
    n_macro = fbm_noise(seed, octaves=(4, 8, 16), weights=(0.5, 0.3, 0.2))
    n_mid = fbm_noise(seed + 11, octaves=(24, 48, 96), weights=(0.45, 0.35, 0.20))
    grain = fine_grain(seed + 23, amp=9.5)

    # Desaturated warm-grey Kerala concrete (#86847D .. #706F69)
    base = np.zeros((SIZE, SIZE, 3), dtype=np.float32)
    base[..., 0] = 126.0 + (n_macro - 0.5) * 26.0 + (n_mid - 0.5) * 18.0 + grain
    base[..., 1] = 124.0 + (n_macro - 0.5) * 25.0 + (n_mid - 0.5) * 17.0 + grain
    base[..., 2] = 117.0 + (n_macro - 0.5) * 23.0 + (n_mid - 0.5) * 16.0 + grain

    if with_joints:
        # Subtle weathered expansion joint grid (2x2 slabs per tile)
        joint_mask = np.zeros((SIZE, SIZE), dtype=np.float32)
        for pos in (0, 1, 2, 511, 512, 513):
            joint_mask[pos, :] = 1.0
            joint_mask[:, pos] = 1.0
        joint_blur = np.asarray(
            Image.fromarray((joint_mask * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(radius=3.5)),
            dtype=np.float32,
        ) / 255.0
        base *= (1.0 - joint_blur[..., None] * 0.42)
        base[joint_mask > 0.5] *= 0.52
    return base


def bake_apron_concrete():
    base = make_concrete_base(101)
    # Faint random tyre scuff & water puddle stain
    stain = fbm_noise(199, octaves=(4, 8, 16), weights=(0.6, 0.25, 0.15))
    damp = np.clip((stain - 0.62) * 2.2, 0.0, 0.35)
    base *= (1.0 - damp[..., None] * 0.45)
    save_rgb(base, "term_apron_concrete_1k.png")
    return base


def bake_bay_concrete(apron_base: np.ndarray):
    arr = apron_base.copy()
    xs = np.linspace(0.0, 1.0, SIZE, dtype=np.float32)[None, :]
    ys = np.linspace(0.0, 1.0, SIZE, dtype=np.float32)[:, None]

    # Dual bus tyre wear tracks along U = 0.26 and U = 0.74
    streak_n = fbm_noise(207, octaves=(8, 16, 48), weights=(0.4, 0.35, 0.25))
    t_left = np.exp(-((xs - 0.27) / 0.055) ** 2)
    t_right = np.exp(-((xs - 0.73) / 0.055) ** 2)
    fade_ends = np.clip(np.sin(ys * np.pi) * 1.35, 0.0, 1.0)
    tyre = (t_left + t_right) * fade_ends * (0.45 + 0.55 * streak_n)
    arr *= (1.0 - tyre[..., None] * 0.30)

    # Realistic dark engine-oil drip patch near rear-center (V = 0.22..0.44)
    oil_n = fbm_noise(313, octaves=(6, 12, 32), weights=(0.5, 0.3, 0.2))
    oil_r = ((xs - 0.51) / 0.11) ** 2 + ((ys - 0.32) / 0.14) ** 2
    oil = np.exp(-oil_r * (1.2 + oil_n * 1.4)) * 0.62
    oil2_r = ((xs - 0.46) / 0.06) ** 2 + ((ys - 0.58) / 0.08) ** 2
    oil += np.exp(-oil2_r * (1.4 + oil_n)) * 0.38
    arr[..., 0] *= (1.0 - oil * 0.68)
    arr[..., 1] *= (1.0 - oil * 0.70)
    arr[..., 2] *= (1.0 - oil * 0.74)
    save_rgb(arr, "term_bay_concrete_1k.png")


def bake_compound_wall(rgb_base, seed: int, filename: str):
    """
    Vertical wall texture (V=0 top -> V=1 bottom):
      - Top 0..10%: Concrete coping stone + under-coping shadow
      - Mid 10..84%: Faded Kerala sand-plaster with monsoon rainwater streaks & hairline cracks
      - Bottom 16%: Exposed cement plinth + road dust splash + tropical damp algae
    """
    n1 = fbm_noise(seed, octaves=(4, 8, 24, 64), weights=(0.35, 0.28, 0.22, 0.15))
    n2 = fbm_noise(seed + 17, octaves=(12, 32, 96), weights=(0.4, 0.35, 0.25))
    grain = fine_grain(seed + 31, amp=7.5)

    ys = np.linspace(0.0, 1.0, SIZE, dtype=np.float32)[:, None]
    xs = np.linspace(0.0, 1.0, SIZE, dtype=np.float32)[None, :]

    arr = np.zeros((SIZE, SIZE, 3), dtype=np.float32)
    for c in range(3):
        arr[..., c] = rgb_base[c] + (n1 - 0.5) * 24.0 + (n2 - 0.5) * 16.0 + grain

    # Organic clustered monsoon rainwater streaks dripping from coping (y = 0.09 downward)
    rng = np.random.default_rng(seed + 55)
    streak_map = np.zeros((SIZE, SIZE), dtype=np.float32)
    for _ in range(42):
        cx = rng.uniform(0.0, 1.0)
        w = rng.uniform(0.005, 0.022)
        len_v = rng.uniform(0.10, 0.56)
        strength = rng.uniform(0.05, 0.19)
        horiz = np.exp(-((xs - cx) / w) ** 2)
        vert = np.clip(1.0 - np.maximum(0.0, ys - 0.09) / len_v, 0.0, 1.0) * (ys >= 0.085)
        streak_map += horiz * vert * strength
    streak_map = np.clip(streak_map * (0.45 + 0.75 * n2), 0.0, 0.34)
    arr[..., 0] *= (1.0 - streak_map * 0.52)
    arr[..., 1] *= (1.0 - streak_map * 0.44)
    arr[..., 2] *= (1.0 - streak_map * 0.58)

    # Bottom exposed concrete plinth (y > 0.84) + dust/moss splash (y > 0.72)
    dust_zone = np.clip((ys - 0.72) / 0.14, 0.0, 1.0) * (0.45 + 0.55 * n2)
    arr[..., 0] = arr[..., 0] * (1.0 - dust_zone * 0.28) + 96.0 * (dust_zone * 0.28)
    arr[..., 1] = arr[..., 1] * (1.0 - dust_zone * 0.25) + 94.0 * (dust_zone * 0.25)
    arr[..., 2] = arr[..., 2] * (1.0 - dust_zone * 0.30) + 84.0 * (dust_zone * 0.30)

    plinth = np.clip((ys - 0.835) / 0.015, 0.0, 1.0)
    plinth_col = np.zeros_like(arr)
    plinth_col[..., 0] = 104.0 + (n2 - 0.5) * 20.0 + grain
    plinth_col[..., 1] = 103.0 + (n2 - 0.5) * 19.0 + grain
    plinth_col[..., 2] = 97.0 + (n2 - 0.5) * 18.0 + grain
    # Subtle dark algae/dampness right at ground base (y > 0.94)
    damp_base = np.clip((ys - 0.92) / 0.08, 0.0, 1.0) * (0.5 + 0.5 * n1)
    plinth_col[..., 0] *= (1.0 - damp_base * 0.32)
    plinth_col[..., 1] *= (1.0 - damp_base * 0.26)
    plinth_col[..., 2] *= (1.0 - damp_base * 0.36)
    arr = arr * (1.0 - plinth[..., None]) + plinth_col * plinth[..., None]

    # Top concrete coping band (y < 0.085) + shadow lip (0.085..0.115)
    coping = np.clip((0.09 - ys) / 0.012, 0.0, 1.0)
    coping_col = np.zeros_like(arr)
    coping_col[..., 0] = 128.0 + (n2 - 0.5) * 18.0 + grain
    coping_col[..., 1] = 126.0 + (n2 - 0.5) * 18.0 + grain
    coping_col[..., 2] = 120.0 + (n2 - 0.5) * 16.0 + grain
    arr = arr * (1.0 - coping[..., None]) + coping_col * coping[..., None]
    lip_shadow = np.exp(-((ys - 0.098) / 0.014) ** 2) * 0.38
    arr *= (1.0 - lip_shadow[..., None])

    # Subtle weathered plaster peeling / exposed mortar flecks (no artificial zigzag lines)
    peel = np.clip((n2 - 0.77) * 5.0, 0.0, 1.0) * (ys > 0.14) * (ys < 0.82)
    arr[..., 0] = arr[..., 0] * (1.0 - peel * 0.42) + 114.0 * (peel * 0.42)
    arr[..., 1] = arr[..., 1] * (1.0 - peel * 0.42) + 110.0 * (peel * 0.42)
    arr[..., 2] = arr[..., 2] * (1.0 - peel * 0.42) + 102.0 * (peel * 0.42)
    save_rgb(arr, filename)


def bake_corrugated_roof():
    xs = np.linspace(0.0, 1.0, SIZE, dtype=np.float32)[None, :]
    ys = np.linspace(0.0, 1.0, SIZE, dtype=np.float32)[:, None]
    n_wear = fbm_noise(401, octaves=(6, 16, 48), weights=(0.45, 0.35, 0.20))
    grain = fine_grain(409, amp=5.0)

    # 24 crisp trapezoidal/sinusoidal ribs across U
    phase = xs * 24.0 * 2.0 * np.pi
    rib_shade = np.sin(phase) * 0.16 + np.cos(phase) * 0.06
    # Light neutral-silver-grey base so stand tint colors it cleanly (blue-grey, oxide terracotta, zinc, forest green)
    arr = np.zeros((SIZE, SIZE, 3), dtype=np.float32)
    base_val = 192.0 + rib_shade * 115.0 + (n_wear - 0.5) * 28.0 + grain
    arr[..., 0] = base_val
    arr[..., 1] = base_val + 2.0
    arr[..., 2] = base_val + 5.0

    # Horizontal purlin lap seams at V = 0.33 and V = 0.67 with rust patina
    for seam_v in (0.33, 0.67):
        seam = np.exp(-((ys - seam_v) / 0.006) ** 2)
        rust = np.exp(-((ys - seam_v) / 0.022) ** 2) * np.clip((n_wear - 0.35) * 1.8, 0.0, 1.0)
        arr *= (1.0 - seam[..., None] * 0.36)
        arr[..., 0] = arr[..., 0] * (1.0 - rust * 0.45) + 128.0 * (rust * 0.45)
        arr[..., 1] = arr[..., 1] * (1.0 - rust * 0.55) + 74.0 * (rust * 0.55)
        arr[..., 2] = arr[..., 2] * (1.0 - rust * 0.62) + 46.0 * (rust * 0.62)
    save_rgb(arr, "term_corrugated_roof_1k.png")


def bake_painted_steel():
    n1 = fbm_noise(503, octaves=(8, 24, 64), weights=(0.45, 0.35, 0.20))
    grain = fine_grain(509, amp=6.0)
    ys = np.linspace(0.0, 1.0, SIZE, dtype=np.float32)[:, None]

    # Muted galvanized/painted steel (#788086) with subtle rust & base dust
    arr = np.zeros((SIZE, SIZE, 3), dtype=np.float32)
    arr[..., 0] = 118.0 + (n1 - 0.5) * 22.0 + grain
    arr[..., 1] = 124.0 + (n1 - 0.5) * 20.0 + grain
    arr[..., 2] = 129.0 + (n1 - 0.5) * 20.0 + grain

    rust = np.clip((n1 - 0.68) * 3.0, 0.0, 0.55)
    arr[..., 0] = arr[..., 0] * (1.0 - rust) + 122.0 * rust
    arr[..., 1] = arr[..., 1] * (1.0 - rust) + 76.0 * rust
    arr[..., 2] = arr[..., 2] * (1.0 - rust) + 52.0 * rust

    dust = np.clip((ys - 0.80) / 0.20, 0.0, 1.0) * 0.28
    arr[..., 0] = arr[..., 0] * (1.0 - dust) + 115.0 * dust
    arr[..., 1] = arr[..., 1] * (1.0 - dust) + 106.0 * dust
    arr[..., 2] = arr[..., 2] * (1.0 - dust) + 92.0 * dust
    save_rgb(arr, "term_painted_steel_1k.png")


def bake_platform_paver():
    n1 = fbm_noise(601, octaves=(6, 16, 48), weights=(0.45, 0.35, 0.20))
    grain = fine_grain(613, amp=8.0)
    # 4x4 concrete paver grid
    arr = np.zeros((SIZE, SIZE, 3), dtype=np.float32)
    arr[..., 0] = 148.0 + (n1 - 0.5) * 26.0 + grain
    arr[..., 1] = 145.0 + (n1 - 0.5) * 25.0 + grain
    arr[..., 2] = 138.0 + (n1 - 0.5) * 23.0 + grain
    step = SIZE // 4
    for k in range(0, SIZE, step):
        arr[k:k+3, :, :] *= 0.62
        arr[:, k:k+3, :] *= 0.62
    save_rgb(arr, "term_platform_paver_1k.png")


def bake_shop_shutters():
    xs = np.linspace(0.0, 1.0, SIZE, dtype=np.float32)[None, :]
    ys = np.linspace(0.0, 1.0, SIZE, dtype=np.float32)[:, None]
    n_wear = fbm_noise(701, octaves=(8, 24, 64), weights=(0.45, 0.35, 0.20))
    grain = fine_grain(709, amp=6.5)

    # Closed ribbed rolling shutter
    slats = np.sin(ys * 38.0 * 2.0 * np.pi) * 0.14
    closed = np.zeros((SIZE, SIZE, 3), dtype=np.float32)
    base_v = 136.0 + slats * 95.0 + (n_wear - 0.5) * 26.0 + grain
    closed[..., 0] = base_v + 4.0
    closed[..., 1] = base_v + 5.0
    closed[..., 2] = base_v + 8.0
    # Side guide channels & bottom T-bar
    side_rail = (xs[0] < 0.045) | (xs[0] > 0.955)
    closed[:, side_rail, :] *= 0.68
    closed[ys[:, 0] > 0.94, :, :] *= 0.62
    # Dust & slight rust at bottom
    dust = np.clip((ys - 0.76) / 0.24, 0.0, 1.0) * 0.32
    closed[..., 0] = closed[..., 0] * (1.0 - dust) + 122.0 * dust
    closed[..., 1] = closed[..., 1] * (1.0 - dust) + 110.0 * dust
    closed[..., 2] = closed[..., 2] * (1.0 - dust) + 92.0 * dust
    save_rgb(closed, "term_shop_shutter_closed_1k.png")

    # Open shop interior + rolled-up shutter coil at top (photorealistic shadowed interior depth)
    open_arr = np.zeros((SIZE, SIZE, 3), dtype=np.float32)
    # Soft ambient occlusion vignette: brighter warm tungsten wash near middle, deep shadow at top/corners
    ao_y = np.exp(-((ys - 0.50) / 0.34) ** 2)
    ao_x = np.exp(-((xs - 0.50) / 0.44) ** 2)
    interior_light = 22.0 + 30.0 * ao_y * ao_x
    open_arr[..., 0] = interior_light * 1.12 + (n_wear - 0.5) * 12.0 + grain * 0.6
    open_arr[..., 1] = interior_light * 1.00 + (n_wear - 0.5) * 11.0 + grain * 0.6
    open_arr[..., 2] = interior_light * 0.85 + (n_wear - 0.5) * 10.0 + grain * 0.6
    img = Image.fromarray(np.clip(open_arr, 0, 255).astype(np.uint8))
    draw = ImageDraw.Draw(img, "RGBA")
    # Weathered plaster side jambs + dark shutter guide channels
    draw.rectangle([0, 0, 62, SIZE], fill=(176, 168, 150, 255))
    draw.rectangle([SIZE - 62, 0, SIZE, SIZE], fill=(176, 168, 150, 255))
    draw.rectangle([58, 165, 76, SIZE], fill=(82, 86, 90, 255))
    draw.rectangle([SIZE - 76, 165, SIZE - 58, SIZE], fill=(82, 86, 90, 255))
    # Rolled shutter coil + bottom lock bar at top
    draw.rectangle([50, 0, SIZE - 50, 165], fill=(116, 122, 128, 255))
    for y in range(14, 154, 14):
        shade = 82 if (y // 14) % 2 == 0 else 138
        draw.line([(56, y), (SIZE - 56, y)], fill=(shade, shade + 4, shade + 8, 220), width=5)
    draw.rectangle([52, 156, SIZE - 52, 174], fill=(64, 68, 72, 255))
    # Shadowed wooden back racks with irregular muted goods (glass jars, tins, packets)
    rng_s = np.random.default_rng(771)
    for sy in (315, 455, 595):
        draw.rectangle([105, sy, SIZE - 105, sy + 14], fill=(72, 54, 40, 240))
        x_cur = 122
        while x_cur < SIZE - 165:
            iw = int(rng_s.integers(26, 54))
            ih = int(rng_s.integers(36, 76))
            tone = int(rng_s.integers(68, 126))
            tint = rng_s.choice([(tone + 18, tone + 6, tone - 12), (tone - 6, tone + 8, tone + 4), (tone + 26, tone + 22, tone + 14)])
            draw.rectangle([x_cur, sy - ih, x_cur + iw, sy], fill=(int(tint[0]), int(tint[1]), int(tint[2]), 210))
            if iw > 32:
                draw.rectangle([x_cur + 4, sy - ih + 3, x_cur + iw - 4, sy - ih + 10], fill=(165, 162, 152, 180))
            x_cur += iw + int(rng_s.integers(8, 24))
    # Lower tiled shop counter front with grout lines & floor-base grime
    draw.rectangle([62, 745, SIZE - 62, SIZE], fill=(138, 134, 126, 255))
    for tx in range(62, SIZE - 62, 112):
        draw.line([(tx, 768), (tx, SIZE)], fill=(96, 94, 88, 180), width=3)
    for ty in (768, 864, 960):
        draw.line([(62, ty), (SIZE - 62, ty)], fill=(96, 94, 88, 180), width=3)
    draw.rectangle([62, 742, SIZE - 62, 768], fill=(166, 160, 148, 255))
    draw.rectangle([62, 976, SIZE - 62, SIZE], fill=(82, 78, 70, 140))
    img.save(os.path.join(OUT_DIR, "term_shop_shutter_open_1k.png"), format="PNG", optimize=True)
    print(f"Wrote {os.path.join(OUT_DIR, 'term_shop_shutter_open_1k.png')}")


def bake_drain_and_paint(apron_base: np.ndarray):
    # Precast stormwater drain cover slabs (4 slabs across, slotted drain holes)
    arr = apron_base.copy() * 0.90
    img = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8))
    draw = ImageDraw.Draw(img, "RGBA")
    for s in range(4):
        x0 = s * 256
        draw.rectangle([x0, 0, x0 + 6, SIZE], fill=(42, 42, 40, 230))
        draw.rectangle([x0 + 250, 0, x0 + 256, SIZE], fill=(42, 42, 40, 230))
        # Twin vertical drainage slots per precast slab
        for sx in (x0 + 68, x0 + 158):
            draw.rounded_rectangle([sx, 180, sx + 30, 460], radius=8, fill=(24, 26, 24, 245))
            draw.rounded_rectangle([sx, 564, sx + 30, 844], radius=8, fill=(24, 26, 24, 245))
    img.save(os.path.join(OUT_DIR, "term_drain_slab_1k.png"), format="PNG", optimize=True)
    print(f"Wrote {os.path.join(OUT_DIR, 'term_drain_slab_1k.png')}")

    # Worn off-white thermoplastic road paint
    n = fbm_noise(811, octaves=(12, 32, 96), weights=(0.45, 0.35, 0.20))
    g = fine_grain(823, amp=7.0)
    paint = np.zeros((SIZE, SIZE, 3), dtype=np.float32)
    paint[..., 0] = 228.0 + (n - 0.5) * 26.0 + g
    paint[..., 1] = 225.0 + (n - 0.5) * 25.0 + g
    paint[..., 2] = 214.0 + (n - 0.5) * 24.0 + g
    # Concrete aggregate chipping through paint
    chip = np.clip((n - 0.67) * 3.5, 0.0, 0.65)
    paint = paint * (1.0 - chip[..., None]) + apron_base * chip[..., None]
    save_rgb(paint, "term_road_paint_1k.png")

    # Ground Bay Numbers 1..10 + Arrow in a 4x3 grid on seamless joint-free concrete slab!
    # Cell size: 256 x 341
    concrete_clean = make_concrete_base(101, with_joints=False)
    atlas_img = Image.fromarray(np.clip(concrete_clean, 0, 255).astype(np.uint8))
    adraw = ImageDraw.Draw(atlas_img, "RGBA")
    try:
        font = ImageFont.truetype("C:/Windows/Fonts/arialbd.ttf", 190)
    except Exception:
        font = ImageFont.load_default()

    labels = ["1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "ARROW", ""]
    cw = 256
    ch = 341
    for idx, lbl in enumerate(labels):
        col = idx % 4
        row = idx // 4
        cx = col * cw + cw // 2
        cy = row * ch + ch // 2
        if lbl == "ARROW":
            pts = [
                (cx, row * ch + 44),
                (cx + 68, row * ch + 138),
                (cx + 26, row * ch + 138),
                (cx + 26, row * ch + 296),
                (cx - 26, row * ch + 296),
                (cx - 26, row * ch + 138),
                (cx - 68, row * ch + 138),
            ]
            adraw.polygon(pts, fill=(228, 224, 212, 235))
        elif lbl:
            bbox = adraw.textbbox((0, 0), lbl, font=font)
            tw = bbox[2] - bbox[0]
            th = bbox[3] - bbox[1]
            adraw.text((cx - tw // 2 - bbox[0], cy - th // 2 - bbox[1]), lbl, font=font, fill=(228, 224, 212, 235))

    # Subtle concrete wear speckles over the painted numbers so they look genuinely painted on concrete
    arr_atlas = np.asarray(atlas_img, dtype=np.float32)
    wear = np.clip((n - 0.66) * 2.8, 0.0, 0.45)
    arr_atlas = arr_atlas * (1.0 - wear[..., None]) + concrete_clean * wear[..., None]
    save_rgb(arr_atlas, "term_bay_ground_numbers_1k.png")


def main():
    os.makedirs(OUT_DIR, exist_ok=True)
    apron = bake_apron_concrete()
    bake_bay_concrete(apron)
    bake_compound_wall((206.0, 198.0, 179.0), 301, "term_wall_cream_1k.png")
    bake_compound_wall((191.0, 166.0, 124.0), 302, "term_wall_ochre_1k.png")
    bake_compound_wall((154.0, 166.0, 150.0), 303, "term_wall_green_1k.png")
    bake_compound_wall((144.0, 156.0, 164.0), 304, "term_wall_bluegrey_1k.png")
    bake_corrugated_roof()
    bake_painted_steel()
    bake_platform_paver()
    bake_shop_shutters()
    bake_drain_and_paint(apron)
    print("Done baking all 1K terminal PBR textures.")


if __name__ == "__main__":
    main()
