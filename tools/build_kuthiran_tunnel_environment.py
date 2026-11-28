#!/usr/bin/env python3
"""
Procedural Low-Poly 3D Environment Builder & Exporter for the
Kuthiran Twin Tunnel Entrance & Drivable Tunnel Interior
(NH 544, Thrissur-Palakkad, Kerala, India).

Matches the aerial daytime overcast monsoon-season reference specification:
  - 1 unit = 1 meter, Y-up, applied identity transforms, pivot at (0, 0, 0)
    road center between the two portals at ground level.
  - Under 12k render triangles total (~7-8k exterior, ~3-4k interior), excluding vehicles.

Generates:
  1. Two 1024x1024 stylized monsoon-Kerala RGBA PNG texture atlases:
       - art_src/environment/kuthiran_twin_tunnel/Kuthiran_Exterior_Atlas_1024.png
       - art_src/environment/kuthiran_twin_tunnel/Kuthiran_Interior_Atlas_1024.png
       - app/src/main/assets/kuthiran_exterior_atlas.png
       - app/src/main/assets/kuthiran_interior_atlas.png
  2. Standards-compliant ASCII FBX 7.4 (meters, Y-up, applied transforms, 2 materials,
     7 separate render meshes: portals, rock_and_hill, road, island, building, trees,
     tunnel_interior + 4 collision meshes: UCX_road, UCX_walkways, UCX_tunnel_walls,
     UCX_portals; none on trees; baked vertex AO):
       - art_src/environment/kuthiran_twin_tunnel/Kuthiran_Twin_Tunnel_Entrance.fbx
  3. Three separate unbaked low-poly vehicle placeholder FBX models:
       - art_src/environment/kuthiran_twin_tunnel/Placeholder_Bus.fbx
       - art_src/environment/kuthiran_twin_tunnel/Placeholder_Truck.fbx
       - art_src/environment/kuthiran_twin_tunnel/Placeholder_Car.fbx
  4. High-precision Android OpenGL ES 3.0 binary mesh (KTN2 format):
       - app/src/main/assets/kuthiran_tunnel_entrance_meshes.bin
"""

import math
import os
import struct
import zlib

# =============================================================================
# OUTPUT PATHS
# =============================================================================
ART_DIR = "art_src/environment/kuthiran_twin_tunnel"
FBX_PATH = os.path.join(ART_DIR, "Kuthiran_Twin_Tunnel_Entrance.fbx")
ART_EXT_ATLAS_PATH = os.path.join(ART_DIR, "Kuthiran_Exterior_Atlas_1024.png")
ART_INT_ATLAS_PATH = os.path.join(ART_DIR, "Kuthiran_Interior_Atlas_1024.png")

ANDROID_EXT_ATLAS_PATH = "app/src/main/assets/kuthiran_exterior_atlas.png"
ANDROID_INT_ATLAS_PATH = "app/src/main/assets/kuthiran_interior_atlas.png"
ANDROID_BIN_PATH = "app/src/main/assets/kuthiran_tunnel_entrance_meshes.bin"

# =============================================================================
# CANONICAL METRIC SCENE CONSTANTS (1 unit = 1 meter, Y-up)
# =============================================================================
PORTAL_HALF_SEP = 22.0        # Left portal X=-22m, Right portal X=+22m (44m apart)
PORTAL_WIDTH = 19.0           # 19m wide terracotta brick facade (large against hill)
PORTAL_WALL_H = 11.1          # Facade brick wall up to eaves
PORTAL_ROOF_PEAK_Y = 13.0     # Total 13m tall including pitched roof cap
PORTAL_PROUD_Z = 0.90         # Facade proud of rock face (0.5-1.0m)

ARCH_HALF_W = 7.0             # 14m wide rounded arch opening (12m road + 2x1.0m walkways)
ARCH_SPRING_Y = 3.2           # Vertical sidewall up to springline
ARCH_CROWN_Y = 9.0            # 9m high rounded arch opening

TUBE_LENGTH = 200.0           # 200m straight drivable interior tube (Z = 0 .. -200m)
ROAD_HALF_W = 6.0             # 12m wide 3-lane carriageway (3 x 4.0m lanes)
WALKWAY_W = 1.0               # 1.0m continuous raised walkway each side
WALKWAY_H = 0.80              # 0.8m raised walkway height
ROAD_Y = 0.08                 # Road deck elevation

ROAD_Z_STRAIGHT_END = 24.0
ROAD_Z_MAX = 136.0


# =============================================================================
# DETERMINISTIC HASH & NOISE HELPERS
# =============================================================================
def hash2(ix, iy, seed=0):
    n = (ix * 374761393 + iy * 668265263 + seed * 1442695041) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((n ^ (n >> 16)) & 0xFFFFFF) / 16777216.0


def smoothstep(t):
    t = max(0.0, min(1.0, t))
    return t * t * (3.0 - 2.0 * t)


def vnoise2(x, y, seed=0):
    ix = int(math.floor(x))
    iy = int(math.floor(y))
    fx = smoothstep(x - ix)
    fy = smoothstep(y - iy)
    a = hash2(ix, iy, seed)
    b = hash2(ix + 1, iy, seed)
    c = hash2(ix, iy + 1, seed)
    d = hash2(ix + 1, iy + 1, seed)
    return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy


def fbm2(x, y, octaves=3, seed=0):
    val = 0.0
    amp = 0.5
    freq = 1.0
    norm = 0.0
    for o in range(octaves):
        val += amp * vnoise2(x * freq, y * freq, seed + o * 31)
        norm += amp
        amp *= 0.5
        freq *= 2.03
    return val / norm


def clamp(v, lo, hi):
    return lo if v < lo else (hi if v > hi else v)


def lerp(a, b, t):
    return a + (b - a) * t


def mix_rgb(c0, c1, t):
    t = clamp(t, 0.0, 1.0)
    return (
        c0[0] + (c1[0] - c0[0]) * t,
        c0[1] + (c1[1] - c0[1]) * t,
        c0[2] + (c1[2] - c0[2]) * t,
    )


# =============================================================================
# PNG WRITER & CANVAS HELPERS (PURE PYTHON)
# =============================================================================
def write_png_rgba(path, width, height, pixels):
    raw_rows = bytearray()
    for y in range(height):
        raw_rows.append(0)
        raw_rows.extend(pixels[y * width * 4 : (y + 1) * width * 4])

    def png_chunk(ctype, data):
        chunk = ctype + data
        return struct.pack(">I", len(data)) + chunk + struct.pack(">I", zlib.crc32(chunk) & 0xFFFFFFFF)

    sig = b"\x89PNG\r\n\x1a\n"
    ihdr = png_chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
    idat = png_chunk(b"IDAT", zlib.compress(bytes(raw_rows), 6))
    iend = png_chunk(b"IEND", b"")

    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(sig + ihdr + idat + iend)


def fill_tile(buf, atlas_w, col, row, tile_fn):
    ts = 256
    ox = col * ts
    oy = row * ts
    for ty in range(ts):
        v = ty / 255.0
        row_base = ((oy + ty) * atlas_w + ox) * 4
        for tx in range(ts):
            u = tx / 255.0
            r, g, b = tile_fn(tx, ty, u, v)
            idx = row_base + tx * 4
            buf[idx] = int(clamp(r, 0.0, 255.0))
            buf[idx + 1] = int(clamp(g, 0.0, 255.0))
            buf[idx + 2] = int(clamp(b, 0.0, 255.0))
            buf[idx + 3] = 255


def draw_rect_px(buf, atlas_w, x0, y0, x1, y1, rgb):
    r, g, b = int(rgb[0]), int(rgb[1]), int(rgb[2])
    for y in range(max(0, y0), min(1024, y1)):
        base = y * atlas_w * 4
        for x in range(max(0, x0), min(1024, x1)):
            idx = base + x * 4
            buf[idx] = r
            buf[idx + 1] = g
            buf[idx + 2] = b
            buf[idx + 3] = 255


# Tiny 5x7 crisp bitmap font for tunnel signage ("50m", "100m", "150m", "200m", "SOS", "EXIT")
FONT_5X7 = {
    "0": ["01110", "10001", "10011", "10101", "11001", "10001", "01110"],
    "1": ["00100", "01100", "00100", "00100", "00100", "00100", "01110"],
    "2": ["01110", "10001", "00001", "00110", "01000", "10000", "11111"],
    "5": ["11111", "10000", "11110", "00001", "00001", "10001", "01110"],
    "E": ["11111", "10000", "11110", "10000", "10000", "10000", "11111"],
    "I": ["01110", "00100", "00100", "00100", "00100", "00100", "01110"],
    "M": ["10001", "11011", "10101", "10001", "10001", "10001", "10001"],
    "O": ["01110", "10001", "10001", "10001", "10001", "10001", "01110"],
    "S": ["01111", "10000", "01110", "00001", "00001", "10001", "01110"],
    "T": ["11111", "00100", "00100", "00100", "00100", "00100", "00100"],
    "X": ["10001", "10001", "01010", "00100", "01010", "10001", "10001"],
    "m": ["00000", "00000", "11010", "10101", "10101", "10001", "10001"],
}


def draw_text_px(buf, atlas_w, x0, y0, text, scale, rgb):
    cx = x0
    for ch in text:
        glyph = FONT_5X7.get(ch)
        if glyph:
            for gy, row_str in enumerate(glyph):
                for gx, bit in enumerate(row_str):
                    if bit == "1":
                        draw_rect_px(
                            buf,
                            atlas_w,
                            cx + gx * scale,
                            y0 + gy * scale,
                            cx + (gx + 1) * scale,
                            y0 + (gy + 1) * scale,
                            rgb,
                        )
        cx += 6 * scale


# =============================================================================
# PART 1: EXTERIOR 1024x1024 TEXTURE ATLAS
# =============================================================================
def generate_exterior_atlas():
    W = 1024
    buf = bytearray(W * W * 4)

    # (0,0) Terracotta red brick with mortar lines, color variation & dark top rain streaks
    def tile_brick(tx, ty, u, v):
        rows = 18
        cols = 8
        rf = v * rows
        ri = int(rf)
        fy = rf - ri
        shift = 0.5 if (ri & 1) else 0.0
        cf = u * cols + shift
        ci = int(cf)
        fx = cf - ci
        is_mortar = (fy < 0.13) or (fx < 0.065) or (fx > 0.935)
        n_fine = vnoise2(u * 28.0, v * 28.0, 11)
        if is_mortar:
            base = (146 + (n_fine - 0.5) * 16, 134 + (n_fine - 0.5) * 14, 122 + (n_fine - 0.5) * 12)
        else:
            bh = hash2(ci, ri, 101)
            bh2 = hash2(ci * 3 + 7, ri * 5 + 2, 202)
            base = (
                156 + (bh - 0.5) * 28 + (n_fine - 0.5) * 14,
                74 + (bh2 - 0.5) * 18 + (n_fine - 0.5) * 10,
                55 + (bh - 0.5) * 14 + (n_fine - 0.5) * 8,
            )
            if fy < 0.22:
                base = mix_rgb(base, (92, 42, 34), 0.28)
        # Dark monsoon rain & soot weathering streaks below roof cap (top edge v near 0)
        streak_n = fbm2(u * 16.0, v * 3.5, 3, 77)
        top_fade = clamp(1.0 - v * 2.1, 0.0, 1.0)
        streak = clamp((streak_n - 0.36) * 2.0, 0.0, 1.0) * top_fade
        base = mix_rgb(base, (58, 34, 28), streak * 0.65)
        # Subtle damp moss dark stain near bottom
        bot_damp = clamp((v - 0.78) / 0.22, 0.0, 1.0) * (0.4 + 0.6 * vnoise2(u * 12.0, v * 8.0, 93))
        base = mix_rgb(base, (66, 56, 46), bot_damp * 0.45)
        return base

    # (1,0) Terracotta roof cap (top half) + Light arch trim band (bottom-left) + Gable emblem (bottom-right)
    def tile_portal_trim_and_roof(tx, ty, u, v):
        if v < 0.5:
            # Pitched terracotta roof cap (same red family, subtle corrugated rib shading)
            rib = 0.5 + 0.5 * math.sin(u * 38.0)
            n = fbm2(u * 18.0, v * 16.0, 3, 14)
            col = (158 + rib * 12 + (n - 0.5) * 16, 75 + rib * 6 + (n - 0.5) * 10, 56 + rib * 5 + (n - 0.5) * 8)
            if v > 0.44:
                col = mix_rgb(col, (92, 42, 32), (v - 0.44) / 0.06 * 0.55)
            return col
        elif u < 0.5:
            # Thin lighter cream/stone trim band around arch edge
            n = fbm2(u * 20.0, v * 20.0, 2, 19)
            col = (212 + (n - 0.5) * 14, 204 + (n - 0.5) * 14, 190 + (n - 0.5) * 12)
            # Subtle stone joints
            if abs(((v - 0.5) * 14.0) % 1.0) < 0.05:
                col = mix_rgb(col, (148, 140, 130), 0.45)
            return col
        else:
            # Central triangular gable emblem on terracotta background
            lu = (u - 0.5) * 2.0  # 0..1
            lv = (v - 0.5) * 2.0  # 0..1 (0=top, 1=bottom)
            dx = abs(lu - 0.5)
            # Outer terracotta
            col = (146, 68, 52)
            # Triangle border from apex (0.5, 0.14) to base (0.14..0.86, 0.86)
            if 0.12 <= lv <= 0.88:
                half_w = (lv - 0.12) * 0.50
                if dx <= half_w:
                    col = (168, 82, 62)
                    # Crisp light cream triangular border
                    if (half_w - dx) < 0.075 or lv > 0.80:
                        col = (224, 218, 206)
                    # Inner geometric diamond emblem
                    elif abs(lu - 0.5) + abs(lv - 0.58) < 0.13:
                        col = (216, 208, 192)
            return col

    # (2,0) Irregular non-tiling fractured granite rock A (organic ridged strata, mineral patches, NO cobblestone/grid!)
    def tile_rock_irregular(tx, ty, u, v):
        # Multi-scale domain-warped fbm & ridged fracture creases (zero repeating grid lines!)
        q1 = fbm2(u * 3.1 + 1.4, v * 2.7 + 0.8, 3, 305)
        q2 = fbm2(u * 2.9 + 5.2, v * 3.3 + 4.1, 3, 309)
        wu = u * 5.2 + (q1 - 0.5) * 2.3
        wv = v * 4.4 + (q2 - 0.5) * 2.1

        # Ridged multifractal rock ledges & irregular non-repeating fractures
        r1 = 1.0 - abs(fbm2(wu * 0.85, wv * 1.15, 3, 315) * 2.0 - 1.0)
        r2 = 1.0 - abs(fbm2(wu * 1.9 + 3.7, wv * 1.4 - 2.1, 2, 321) * 2.0 - 1.0)
        # Sharp dark irregular fissures only where ridged folds pinch tightly
        fissure = clamp((r1 - 0.84) * 6.5, 0.0, 1.0) * 0.75 + clamp((r2 - 0.88) * 7.5, 0.0, 1.0) * 0.55
        fissure = clamp(fissure, 0.0, 1.0)

        # Broad organic rock face tonal variation (dark basalt -> mid granite -> weathered light slate)
        macro = fbm2(u * 3.4 + q1 * 0.6, v * 3.0 + q2 * 0.6, 3, 327)
        strata = fbm2(u * 2.2 + q1 * 1.1, v * 8.5 + q2 * 0.9, 3, 333)
        grain = fbm2(u * 22.0, v * 22.0, 2, 339)

        dark_slate = (52, 55, 58)
        mid_granite = (84, 86, 88)
        pale_ledge = (116, 114, 108)
        col = mix_rgb(dark_slate, mid_granite, clamp(macro * 1.35, 0.0, 1.0))
        col = mix_rgb(col, pale_ledge, clamp((strata - 0.56) * 2.4, 0.0, 1.0) * 0.62)

        # Warm weathered mineral / iron-oxide patches
        iron = clamp((fbm2(u * 4.8 + 2.3, v * 4.2 + 6.1, 3, 347) - 0.58) * 2.8, 0.0, 1.0)
        col = mix_rgb(col, (104, 88, 72), iron * 0.45)

        # Vertical wet monsoon runoff darkening
        runoff = clamp((fbm2(u * 10.5, v * 2.0, 3, 353) - 0.54) * 2.4, 0.0, 1.0)
        col = mix_rgb(col, (38, 42, 44), runoff * 0.52)

        # Fine mineral grit & deep irregular cracks
        col = (col[0] + (grain - 0.5) * 18.0, col[1] + (grain - 0.5) * 18.0, col[2] + (grain - 0.5) * 17.0)
        col = mix_rgb(col, (24, 26, 29), fissure * 0.78)
        return col

    # (3,0) Irregular mossy dark grey rock with vertical green vegetation & moss streaks
    def tile_rock_mossy(tx, ty, u, v):
        col = tile_rock_irregular(tx, ty, u * 0.92 + 0.41, v * 0.92 + 0.17)
        # Vertical dripping monsoon moss streaks + clinging grass patches
        drip = fbm2(u * 11.0, v * 2.2, 3, 401)
        clump = fbm2(u * 5.8, v * 5.8, 3, 407)
        moss_mask = clamp((drip * 0.62 + clump * 0.58 - 0.50) * 3.0, 0.0, 1.0)
        moss_col = mix_rgb((44, 74, 34), (78, 106, 44), fbm2(u * 14.0, v * 14.0, 2, 411))
        col = mix_rgb(col, moss_col, moss_mask * 0.86)
        return col

    # (0,1) Darker shaded basalt rock (between portals & overhangs)
    def tile_rock_shaded(tx, ty, u, v):
        col = tile_rock_irregular(tx, ty, u * 0.88 + 0.73, v * 0.88 + 0.59)
        col = (col[0] * 0.72, col[1] * 0.74, col[2] * 0.77)
        # Subtle damp moss veins
        m = clamp((fbm2(u * 8.5, v * 3.2, 3, 431) - 0.58) * 3.0, 0.0, 1.0)
        return mix_rgb(col, (40, 62, 32), m * 0.65)

    # (1,1) Damp soil & moss transition along rock base and road edges
    def tile_damp_soil_moss(tx, ty, u, v):
        n1 = fbm2(u * 10.0, v * 10.0, 3, 451)
        n2 = fbm2(u * 24.0, v * 24.0, 2, 457)
        soil = mix_rgb((56, 48, 38), (86, 68, 48), n1)
        moss = mix_rgb((44, 72, 34), (66, 92, 42), n2)
        m_mix = clamp((fbm2(u * 6.0, v * 6.0, 3, 463) - 0.38) * 2.2, 0.0, 1.0)
        col = mix_rgb(soil, moss, m_mix * 0.75)
        pebble = 1.0 if vnoise2(u * 42.0, v * 42.0, 469) > 0.78 else 0.0
        return mix_rgb(col, (92, 90, 84), pebble * 0.35)

    # (2,1) Deeper monsoon green grass with organic patch variation
    def tile_monsoon_grass(tx, ty, u, v):
        macro = fbm2(u * 5.0, v * 5.0, 3, 501)
        blade = fbm2(u * 28.0, v * 24.0, 2, 509)
        dark_g = (44, 78, 34)
        mid_g = (68, 108, 46)
        lush_g = (92, 128, 54)
        col = mix_rgb(dark_g, mid_g, clamp(macro * 1.4, 0.0, 1.0))
        col = mix_rgb(col, lush_g, clamp((macro - 0.55) * 2.2, 0.0, 1.0) * 0.75)
        col = (
            col[0] + (blade - 0.5) * 18,
            col[1] + (blade - 0.5) * 22,
            col[2] + (blade - 0.5) * 12,
        )
        # Small dark soil/clover patches so it never looks like a flat lawn
        patch = clamp((fbm2(u * 9.0, v * 9.0, 2, 515) - 0.68) * 3.5, 0.0, 1.0)
        return mix_rgb(col, (52, 66, 36), patch * 0.48)

    # (3,1) Rough reddish-orange Kerala laterite cut bank (color variation, rough strata, scrub flecks)
    def tile_laterite_bank(tx, ty, u, v):
        warp = fbm2(u * 4.5, v * 4.5, 3, 551)
        strata = fbm2(u * 5.0 + warp * 0.8, v * 12.0, 3, 557)
        grit = fbm2(u * 26.0, v * 26.0, 2, 563)
        deep_red = (132, 60, 36)
        mid_lat = (168, 86, 48)
        ochre = (176, 114, 62)
        damp_brn = (92, 52, 34)
        col = mix_rgb(deep_red, mid_lat, clamp(strata * 1.3, 0.0, 1.0))
        col = mix_rgb(col, ochre, clamp((warp - 0.54) * 2.5, 0.0, 1.0) * 0.65)
        # Vertical rain rills / erosion gullies
        rill = clamp((fbm2(u * 14.0, v * 2.5, 3, 571) - 0.56) * 2.6, 0.0, 1.0)
        col = mix_rgb(col, damp_brn, rill * 0.58)
        # Rough porous laterite texture + tiny scrub tufts
        col = (col[0] + (grit - 0.5) * 24, col[1] + (grit - 0.5) * 18, col[2] + (grit - 0.5) * 14)
        scrub = clamp((fbm2(u * 8.0, v * 8.0, 2, 577) - 0.72) * 4.0, 0.0, 1.0)
        return mix_rgb(col, (56, 82, 38), scrub * 0.65)

    # (0,2) 3-lane dark grey weathered asphalt (solid white edge lines + TWO dashed white lane dividers)
    def tile_asphalt_3lane(tx, ty, u, v):
        grain = fbm2(u * 36.0, v * 36.0, 2, 601)
        wear_n = fbm2(u * 10.0, v * 6.0, 2, 607)
        # Subtle twin wheel-track darkening in each of the 3 lanes (centers at u = 1/6, 3/6, 5/6)
        lane_phase = abs(((u * 3.0) % 1.0) - 0.5)
        wheel_track = math.exp(-((lane_phase - 0.22) / 0.09) ** 2)
        base = 64.0 + (grain - 0.5) * 14.0 + (wear_n - 0.5) * 8.0 - wheel_track * 8.0
        col = (base * 0.98, base * 1.0, base * 1.04)
        # Solid white edge lines at u near 0.035 and 0.965
        if (0.020 <= u <= 0.044) or (0.956 <= u <= 0.980):
            col = mix_rgb(col, (226, 228, 224), 0.90)
        # Two white dashed lane dividers at u = 1/3 and 2/3
        dash_on = (v % 0.25) < 0.125
        if dash_on and (abs(u - 0.3333) < 0.011 or abs(u - 0.6667) < 0.011):
            col = mix_rgb(col, (222, 224, 220), 0.88)
        return col

    # (1,2) Left half: gravel shoulder; Right half: paved concrete footpath around control building
    def tile_gravel_and_footpath(tx, ty, u, v):
        if u < 0.5:
            lu = u * 2.0
            g1 = fbm2(lu * 24.0, v * 24.0, 3, 641)
            g2 = vnoise2(lu * 54.0, v * 54.0, 643)
            col = mix_rgb((88, 84, 76), (132, 124, 112), g1)
            if g2 > 0.72:
                col = mix_rgb(col, (152, 148, 138), 0.45)
            # Subtle soil tint near outer shoulder edge
            return mix_rgb(col, (96, 82, 66), clamp((0.25 - lu) * 3.0, 0.0, 0.45))
        else:
            lu = (u - 0.5) * 2.0
            n = fbm2(lu * 14.0, v * 14.0, 3, 651)
            col = (158 + (n - 0.5) * 18, 156 + (n - 0.5) * 16, 150 + (n - 0.5) * 16)
            # Concrete paving slab joints
            jx = (lu * 4.0) % 1.0
            jy = (v * 4.0) % 1.0
            if jx < 0.04 or jy < 0.04:
                col = mix_rgb(col, (94, 92, 86), 0.65)
            return col

    # (2,2) Alternating white-painted & plain grey concrete kerbs (top half) + galvanized guardrail (bottom half)
    def tile_kerbs_and_guardrail(tx, ty, u, v):
        n = fbm2(u * 20.0, v * 20.0, 2, 671)
        if v < 0.55:
            seg = int(u * 6.0)
            if (seg & 1) == 0:
                col = (218 + (n - 0.5) * 12, 220 + (n - 0.5) * 12, 216 + (n - 0.5) * 12)
            else:
                col = (128 + (n - 0.5) * 14, 130 + (n - 0.5) * 14, 128 + (n - 0.5) * 14)
            # Dark kerb joint & lower road splash
            if ((u * 6.0) % 1.0) < 0.045:
                col = mix_rgb(col, (72, 74, 74), 0.65)
            if v > 0.42:
                col = mix_rgb(col, (76, 74, 68), (v - 0.42) / 0.13 * 0.45)
            return col
        else:
            # Galvanized steel W-beam guardrail + dark bolt line
            lv = (v - 0.55) / 0.45
            rib = 0.5 + 0.5 * math.sin(lv * math.pi * 3.0)
            base = 152 + rib * 28 + (n - 0.5) * 14
            return (base * 0.96, base * 0.99, base * 1.02)

    # (3,2) Control building atlas tile (4 sub-quadrants)
    def tile_building_parts(tx, ty, u, v):
        n = fbm2(u * 22.0, v * 22.0, 2, 701)
        if v < 0.5 and u < 0.5:
            # Top-left: bright blue corrugated metal roof
            rib = 0.5 + 0.5 * math.sin(u * 76.0)
            return (54 + rib * 28 + (n - 0.5) * 10, 124 + rib * 34 + (n - 0.5) * 10, 174 + rib * 32 + (n - 0.5) * 10)
        elif v < 0.5 and u >= 0.5:
            # Top-right: red-orange plastered building wall with monsoon dampness
            damp = clamp((v - 0.34) / 0.16, 0.0, 1.0)
            col = (182 + (n - 0.5) * 16, 92 + (n - 0.5) * 14, 64 + (n - 0.5) * 12)
            return mix_rgb(col, (118, 66, 50), damp * 0.45)
        elif v >= 0.5 and u < 0.5:
            # Bottom-left: small white canopy & concrete trim
            rib = 0.5 + 0.5 * math.sin(u * 50.0)
            return (212 + rib * 12 + (n - 0.5) * 8, 214 + rib * 12 + (n - 0.5) * 8, 210 + rib * 10 + (n - 0.5) * 8)
        else:
            # Bottom-right: dark recessed window/door shutter with frame
            lu = (u - 0.5) * 2.0
            lv = (v - 0.5) * 2.0
            if lu < 0.10 or lu > 0.90 or lv < 0.10 or lv > 0.90:
                return (206, 204, 198)
            if abs(lu - 0.5) < 0.04 or abs(lv - 0.5) < 0.04:
                return (148, 152, 156)
            return (46 + (n - 0.5) * 10, 58 + (n - 0.5) * 10, 68 + (n - 0.5) * 10)

    # Row 3: 5 Monsoon foliage greens (dense overlapping leafy texture, never smooth plastic)
    def make_foliage_tile(c_dark, c_mid, c_hi, seed):
        def fn(tx, ty, u, v):
            n1 = fbm2(u * 9.0, v * 9.0, 3, seed)
            n2 = fbm2(u * 26.0, v * 26.0, 2, seed + 17)
            leaf_dot = vnoise2(u * 44.0, v * 44.0, seed + 37)
            col = mix_rgb(c_dark, c_mid, clamp(n1 * 1.35, 0.0, 1.0))
            col = mix_rgb(col, c_hi, clamp((n2 - 0.45) * 2.2, 0.0, 1.0) * 0.65)
            if leaf_dot < 0.24:
                col = mix_rgb(col, c_dark, 0.55)
            return col
        return fn

    def tile_foliage_olive_and_yellow(tx, ty, u, v):
        if u < 0.5:
            return make_foliage_tile((54, 78, 30), (86, 114, 44), (114, 138, 56), 831)(tx, ty, u * 2.0, v)
        else:
            return make_foliage_tile((76, 104, 36), (118, 146, 52), (148, 168, 66), 841)(tx, ty, (u - 0.5) * 2.0, v)

    fill_tile(buf, W, 0, 0, tile_brick)
    fill_tile(buf, W, 1, 0, tile_portal_trim_and_roof)
    fill_tile(buf, W, 2, 0, tile_rock_irregular)
    fill_tile(buf, W, 3, 0, tile_rock_mossy)

    fill_tile(buf, W, 0, 1, tile_rock_shaded)
    fill_tile(buf, W, 1, 1, tile_damp_soil_moss)
    fill_tile(buf, W, 2, 1, tile_monsoon_grass)
    fill_tile(buf, W, 3, 1, tile_laterite_bank)

    fill_tile(buf, W, 0, 2, tile_asphalt_3lane)
    fill_tile(buf, W, 1, 2, tile_gravel_and_footpath)
    fill_tile(buf, W, 2, 2, tile_kerbs_and_guardrail)
    fill_tile(buf, W, 3, 2, tile_building_parts)

    fill_tile(buf, W, 0, 3, make_foliage_tile((20, 44, 22), (34, 66, 30), (50, 86, 38), 801))  # 1: Dark shadow green
    fill_tile(buf, W, 1, 3, make_foliage_tile((28, 60, 28), (48, 88, 38), (68, 110, 48), 811)) # 2: Deep rainforest green
    fill_tile(buf, W, 2, 3, make_foliage_tile((42, 78, 34), (68, 112, 46), (92, 136, 56), 821)) # 3: Mid monsoon green
    fill_tile(buf, W, 3, 3, tile_foliage_olive_and_yellow)                                     # 4 & 5: Olive & Yellow-green

    return buf


# =============================================================================
# PART 2: INTERIOR 1024x1024 TEXTURE ATLAS
# =============================================================================
def generate_interior_atlas():
    W = 1024
    buf = bytearray(W * W * 4)

    # (0,0) Pale grey-white concrete tunnel lining (formwork seams, slight grime & moisture stains)
    def tile_concrete_lining(tx, ty, u, v):
        n1 = fbm2(u * 8.0, v * 8.0, 3, 901)
        n2 = fbm2(u * 24.0, v * 24.0, 2, 907)
        base = 172.0 + (n1 - 0.5) * 20.0 + (n2 - 0.5) * 10.0
        col = (base * 0.99, base * 1.0, base * 0.98)
        # Subtle concrete formwork panel joints
        if abs((u * 4.0) % 1.0) < 0.018 or abs((v * 3.0) % 1.0) < 0.018:
            col = mix_rgb(col, (118, 120, 118), 0.55)
        # Subtle exhaust grime & vertical moisture drip stains
        drip = clamp((fbm2(u * 14.0, v * 3.0, 3, 913) - 0.56) * 2.5, 0.0, 1.0)
        col = mix_rgb(col, (112, 112, 108), drip * 0.42)
        return col

    # (1,0) Lower 2m dark-grey tiled wall band with grime & road-spray stains
    def tile_lower_dado(tx, ty, u, v):
        cols, rows = 8, 10
        fx = (u * cols) % 1.0
        fy = (v * rows) % 1.0
        ci, ri = int(u * cols), int(v * rows)
        th = hash2(ci, ri, 921)
        n = fbm2(u * 18.0, v * 18.0, 2, 925)
        is_grout = fx < 0.055 or fy < 0.065
        if is_grout:
            col = (68, 70, 72)
        else:
            b = 102.0 + (th - 0.5) * 14.0 + (n - 0.5) * 10.0
            col = (b * 0.97, b * 0.99, b * 1.02)
        # Darker splash grime near bottom (v -> 1)
        splash = clamp((v - 0.58) / 0.42, 0.0, 1.0) * (0.45 + 0.55 * fbm2(u * 10.0, v * 8.0, 2, 929))
        col = mix_rgb(col, (58, 56, 52), splash * 0.55)
        # Top cap molding strip at v < 0.05
        if v < 0.055:
            col = (84, 86, 88)
        return col

    # (2,0) Tunnel 3-lane dark wet-sheen asphalt + white markings + soft warm overhead light pools
    def tile_tunnel_asphalt(tx, ty, u, v):
        grain = fbm2(u * 34.0, v * 34.0, 2, 941)
        damp = fbm2(u * 7.0, v * 5.0, 2, 947)
        base = 52.0 + (grain - 0.5) * 12.0 + (damp - 0.5) * 8.0
        col = (base * 0.96, base * 0.99, base * 1.05)
        # Soft warm-white light pools cast down from ceiling & wall LED strips onto road
        pool_v = 0.5 + 0.5 * math.cos(v * math.pi * 2.0)
        pool_center = math.exp(-((u - 0.5) / 0.24) ** 2) * 0.22
        pool_sides = (math.exp(-((u - 0.14) / 0.14) ** 2) + math.exp(-((u - 0.86) / 0.14) ** 2)) * 0.18
        light_pool = (pool_center + pool_sides) * (0.55 + 0.45 * pool_v)
        col = (col[0] + light_pool * 62.0, col[1] + light_pool * 56.0, col[2] + light_pool * 44.0)
        # Solid white edge lines
        if (0.022 <= u <= 0.044) or (0.956 <= u <= 0.978):
            col = mix_rgb(col, (226, 228, 224), 0.92)
        # Two crisp white dashed lane dividers (3 lanes)
        dash_on = (v % 0.5) < 0.24
        if dash_on and (abs(u - 0.3333) < 0.011 or abs(u - 0.6667) < 0.011):
            col = mix_rgb(col, (224, 226, 220), 0.90)
        return col

    # (3,0) Side walkway concrete deck (top half) + yellow-white painted kerb edge (bottom half)
    def tile_walkway_and_kerb(tx, ty, u, v):
        n = fbm2(u * 20.0, v * 20.0, 2, 961)
        if v < 0.50:
            col = (138 + (n - 0.5) * 14, 138 + (n - 0.5) * 14, 136 + (n - 0.5) * 14)
            if ((u * 4.0) % 1.0) < 0.03:
                col = mix_rgb(col, (84, 84, 82), 0.65)
            return col
        else:
            # Yellow-white painted walkway kerb face
            seg = int(u * 6.0)
            if (seg & 1) == 0:
                col = (224 + (n - 0.5) * 10, 192 + (n - 0.5) * 10, 62 + (n - 0.5) * 10)
            else:
                col = (224 + (n - 0.5) * 10, 224 + (n - 0.5) * 10, 218 + (n - 0.5) * 10)
            if v > 0.88:
                col = mix_rgb(col, (64, 62, 58), 0.55)
            return col

    # (0,1) Continuous warm-white LED strip with housing edge
    def tile_led_strip(tx, ty, u, v):
        dist_mid = abs(v - 0.5) * 2.0
        if dist_mid < 0.55:
            return (255, 244, 218)
        elif dist_mid < 0.78:
            t = (dist_mid - 0.55) / 0.23
            return mix_rgb((255, 240, 206), (175, 165, 146), t)
        else:
            return (86, 88, 92)

    # (1,1) Ceiling jet fan metal shroud (top half) & dark fan intake grille (bottom half)
    def tile_jet_fan(tx, ty, u, v):
        n = fbm2(u * 26.0, v * 12.0, 2, 981)
        if v < 0.50:
            # Brushed grey galvanized cylinder with seam rings
            base = 128.0 + (n - 0.5) * 14.0
            if v < 0.08 or v > 0.42:
                base -= 22.0
            return (base * 0.96, base * 0.99, base * 1.03)
        else:
            # Dark intake/exhaust fan grille
            du = (u - 0.5) * 2.0
            dv = ((v - 0.5) * 2.0 - 0.5) * 2.0
            rad = math.hypot(du, dv)
            if rad > 0.85:
                return (96, 100, 106)
            ang = math.atan2(dv, du)
            blade = 1.0 if math.sin(ang * 7.0) > 0.35 and rad > 0.22 else 0.0
            if rad < 0.22:
                return (74, 78, 84)
            return (54, 58, 64) if blade > 0.5 else (24, 26, 30)

    # (2,1) Cross-passage heavy steel fire door
    def tile_cross_door(tx, ty, u, v):
        n = fbm2(u * 18.0, v * 18.0, 2, 991)
        # Concrete recess border
        if u < 0.12 or u > 0.88 or v < 0.08:
            return (92 + (n - 0.5) * 12, 94 + (n - 0.5) * 12, 92 + (n - 0.5) * 12)
        # Heavy painted fire-door frame
        if u < 0.18 or u > 0.82 or v < 0.13:
            return (152, 62, 48)
        # Brushed grey-green industrial steel door leaf
        col = (118 + (n - 0.5) * 10, 126 + (n - 0.5) * 10, 124 + (n - 0.5) * 10)
        # Small upper wired-glass inspection slit
        if 0.42 < u < 0.58 and 0.22 < v < 0.40:
            col = (52, 64, 68)
        # Horizontal panic push-bar
        if 0.24 < u < 0.76 and 0.54 < v < 0.59:
            col = (212, 194, 72)
        return col

    # (3,1) Overhead 3-lane green-arrow lane-status gantry signal
    def tile_lane_signal(tx, ty, u, v):
        col = (28, 32, 36)
        if v < 0.08 or v > 0.92 or u < 0.02 or u > 0.98:
            return (72, 76, 82)
        # 3 lane modules centered at u = 1/6, 3/6, 5/6
        for cx in (0.167, 0.500, 0.833):
            dx = (u - cx) / 0.12
            dy = (v - 0.50) / 0.38
            if abs(dx) < 1.0 and abs(dy) < 1.0:
                col = (18, 24, 22)
                # Downward glowing green arrow
                in_stem = abs(dx) < 0.22 and (-0.72 <= dy <= 0.18)
                in_head = (0.05 <= dy <= 0.78) and (abs(dx) <= (0.78 - dy) * 0.95)
                if in_stem or in_head:
                    col = (64, 242, 118)
        return col

    # (0,2) Green Emergency Exit sign
    def tile_exit_sign(tx, ty, u, v):
        if u < 0.05 or u > 0.95 or v < 0.08 or v > 0.92:
            return (220, 226, 222)
        return (24, 152, 76)

    # (1,2) Red Fire Extinguisher / Hydrant cabinet
    def tile_fire_box(tx, ty, u, v):
        if u < 0.06 or u > 0.94 or v < 0.06 or v > 0.94:
            return (92, 26, 24)
        col = (196, 44, 38)
        # White inner extinguisher silhouette panel
        if 0.22 < u < 0.78 and 0.18 < v < 0.82:
            col = (224, 222, 218)
            # Red cylinder silhouette
            if 0.40 < u < 0.60 and 0.34 < v < 0.76:
                col = (196, 44, 38)
            if 0.44 < u < 0.64 and 0.24 < v < 0.34:
                col = (52, 54, 58)
        return col

    # (2,2) Small SOS Emergency Phone niche
    def tile_sos_niche(tx, ty, u, v):
        if u < 0.08 or u > 0.92 or v < 0.06 or v > 0.94:
            return (76, 78, 82)
        if v < 0.38:
            return (222, 118, 28)  # Amber-orange SOS top header
        # Recessed niche interior with handset box
        col = (44, 48, 54)
        if 0.26 < u < 0.74 and 0.46 < v < 0.86:
            col = (210, 114, 30)
            if 0.38 < u < 0.62 and 0.56 < v < 0.78:
                col = (232, 232, 228)
        return col

    # (3,2) Blue-white tunnel chainage reference markers (4 quadrants: 50m, 100m, 150m, 200m)
    def tile_chainage_markers(tx, ty, u, v):
        lu = (u * 2.0) % 1.0
        lv = (v * 2.0) % 1.0
        if lu < 0.06 or lu > 0.94 or lv < 0.08 or lv > 0.92:
            return (232, 236, 240)
        return (34, 92, 168)

    # (0,3) Cat-eye road reflectors (left = warm white/amber lane stud, right = red/white edge stud)
    def tile_cateye(tx, ty, u, v):
        if u < 0.5:
            lu = u * 2.0
            d = math.hypot((lu - 0.5) * 2.0, (v - 0.5) * 2.0)
            if d < 0.45:
                return (255, 242, 198)
            return (96, 98, 102)
        else:
            lu = (u - 0.5) * 2.0
            d = math.hypot((lu - 0.5) * 2.0, (v - 0.5) * 2.0)
            if d < 0.45:
                return (248, 92, 74)
            return (96, 98, 102)

    # (1,3) Cross-passage overhead green sign
    def tile_cross_sign(tx, ty, u, v):
        if u < 0.05 or u > 0.95 or v < 0.10 or v > 0.90:
            return (226, 234, 228)
        return (28, 168, 86)

    # (2,3) Dark atmospheric tunnel far-end fade
    def tile_far_dark(tx, ty, u, v):
        # Smooth near-black interior depth gradient
        g = 12.0 + (1.0 - v) * 10.0
        return (g * 0.92, g * 0.96, g * 1.05)

    # (3,3) Cable tray / dark metal hardware
    def tile_hardware(tx, ty, u, v):
        n = fbm2(u * 20.0, v * 20.0, 2, 997)
        b = 76.0 + (n - 0.5) * 14.0
        return (b * 0.96, b * 0.98, b * 1.02)

    fill_tile(buf, W, 0, 0, tile_concrete_lining)
    fill_tile(buf, W, 1, 0, tile_lower_dado)
    fill_tile(buf, W, 2, 0, tile_tunnel_asphalt)
    fill_tile(buf, W, 3, 0, tile_walkway_and_kerb)

    fill_tile(buf, W, 0, 1, tile_led_strip)
    fill_tile(buf, W, 1, 1, tile_jet_fan)
    fill_tile(buf, W, 2, 1, tile_cross_door)
    fill_tile(buf, W, 3, 1, tile_lane_signal)

    fill_tile(buf, W, 0, 2, tile_exit_sign)
    fill_tile(buf, W, 1, 2, tile_fire_box)
    fill_tile(buf, W, 2, 2, tile_sos_niche)
    fill_tile(buf, W, 3, 2, tile_chainage_markers)

    fill_tile(buf, W, 0, 3, tile_cateye)
    fill_tile(buf, W, 1, 3, tile_cross_sign)
    fill_tile(buf, W, 2, 3, tile_far_dark)
    fill_tile(buf, W, 3, 3, tile_hardware)

    # Crisp pixel-art text & icons stamped onto interior signage tiles
    # Exit sign at (0, 2) -> px (0..255, 512..767)
    draw_text_px(buf, W, 40, 598, "EXIT", 7, (242, 248, 244))
    # Running arrow bar below EXIT
    draw_rect_px(buf, W, 52, 668, 204, 684, (242, 248, 244))
    # SOS text at (2, 2) -> px (512..767, 512..767)
    draw_text_px(buf, W, 566, 548, "SOS", 7, (248, 248, 244))
    # Chainage markers at (3, 2) -> px (768..1023, 512..767) in 4 quadrants (128x128 each)
    draw_text_px(buf, W, 796, 558, "50m", 4, (244, 246, 250))
    draw_text_px(buf, W, 912, 558, "100m", 3, (244, 246, 250))
    draw_text_px(buf, W, 784, 686, "150m", 3, (244, 246, 250))
    draw_text_px(buf, W, 912, 686, "200m", 3, (244, 246, 250))
    # Cross-passage overhead sign at (1, 3) -> px (256..511, 768..1023)
    draw_text_px(buf, W, 296, 862, "EXIT", 7, (244, 250, 246))

    return buf


# =============================================================================
# UV ATLAS HELPER (OpenGL/FBX bottom-left origin: v=1 top of PNG, v=0 bottom)
# =============================================================================
def tile_uv(col, row, u, v, pad=0.005):
    u0 = col * 0.25 + pad
    u1 = (col + 1) * 0.25 - pad
    # PNG row 0 is at top -> OpenGL v in [0.75, 1.0]
    v_top = 1.0 - row * 0.25 - pad
    v_bot = 1.0 - (row + 1) * 0.25 + pad
    uu = u0 + clamp(u, 0.0, 1.0) * (u1 - u0)
    vv = v_top + clamp(v, 0.0, 1.0) * (v_bot - v_top)
    return (uu, vv)


# =============================================================================
# MESH BUILDER CLASS
# =============================================================================
class MeshPart:
    def __init__(self, name, atlas_id=0, is_collider=False):
        self.name = name
        self.atlas_id = atlas_id  # 0 = exterior atlas, 1 = interior atlas
        self.is_collider = is_collider
        self.verts = []   # (x, y, z, nx, ny, nz, u, v, ao, emissive_wet)
        self.tris = []    # (i0, i1, i2)

    @staticmethod
    def _norm(p0, p1, p2):
        ax, ay, az = p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]
        bx, by, bz = p2[0] - p0[0], p2[1] - p0[1], p2[2] - p0[2]
        nx = ay * bz - az * by
        ny = az * bx - ax * bz
        nz = ax * by - ay * bx
        l = math.sqrt(nx * nx + ny * ny + nz * nz)
        if l < 1e-7:
            return (0.0, 1.0, 0.0)
        return (nx / l, ny / l, nz / l)

    def add_tri(self, p0, p1, p2, uv0, uv1, uv2, ao=(1.0, 1.0, 1.0), emissive=0.0, normal=None):
        n = normal if normal is not None else self._norm(p0, p1, p2)
        base = len(self.verts)
        self.verts.append((p0[0], p0[1], p0[2], n[0], n[1], n[2], uv0[0], uv0[1], ao[0], emissive))
        self.verts.append((p1[0], p1[1], p1[2], n[0], n[1], n[2], uv1[0], uv1[1], ao[1], emissive))
        self.verts.append((p2[0], p2[1], p2[2], n[0], n[1], n[2], uv2[0], uv2[1], ao[2], emissive))
        self.tris.append((base, base + 1, base + 2))

    def add_quad(self, p0, p1, p2, p3, uv0, uv1, uv2, uv3, ao=(1.0, 1.0, 1.0, 1.0), emissive=0.0, normal=None):
        n = normal if normal is not None else self._norm(p0, p1, p2)
        base = len(self.verts)
        self.verts.append((p0[0], p0[1], p0[2], n[0], n[1], n[2], uv0[0], uv0[1], ao[0], emissive))
        self.verts.append((p1[0], p1[1], p1[2], n[0], n[1], n[2], uv1[0], uv1[1], ao[1], emissive))
        self.verts.append((p2[0], p2[1], p2[2], n[0], n[1], n[2], uv2[0], uv2[1], ao[2], emissive))
        self.verts.append((p3[0], p3[1], p3[2], n[0], n[1], n[2], uv3[0], uv3[1], ao[3], emissive))
        self.tris.append((base, base + 1, base + 2))
        self.tris.append((base, base + 2, base + 3))

    def add_box(self, x0, y0, z0, x1, y1, z1, tile_col, tile_row, u0=0.0, v0=0.0, u1=1.0, v1=1.0,
                ao_bot=0.82, ao_top=1.0, emissive=0.0, skip_bottom=False, skip_top=False):
        t00 = tile_uv(tile_col, tile_row, u0, v1)
        t10 = tile_uv(tile_col, tile_row, u1, v1)
        t11 = tile_uv(tile_col, tile_row, u1, v0)
        t01 = tile_uv(tile_col, tile_row, u0, v0)
        # Front (+Z)
        self.add_quad((x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1),
                      t00, t10, t11, t01, (ao_bot, ao_bot, ao_top, ao_top), emissive)
        # Back (-Z)
        self.add_quad((x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0),
                      t00, t10, t11, t01, (ao_bot, ao_bot, ao_top, ao_top), emissive)
        # Left (-X)
        self.add_quad((x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0),
                      t00, t10, t11, t01, (ao_bot, ao_bot, ao_top, ao_top), emissive)
        # Right (+X)
        self.add_quad((x1, y0, z1), (x1, y0, z0), (x1, y1, z0), (x1, y1, z1),
                      t00, t10, t11, t01, (ao_bot, ao_bot, ao_top, ao_top), emissive)
        if not skip_top:
            self.add_quad((x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0),
                          t00, t10, t11, t01, (ao_top, ao_top, ao_top, ao_top), emissive)
        if not skip_bottom:
            self.add_quad((x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1),
                          t00, t10, t11, t01, (ao_bot, ao_bot, ao_bot, ao_bot), emissive)


# =============================================================================
# ROAD CENTERLINE MATH (MATCHED 1:1 WITH KOTLIN)
# =============================================================================
def carriageway_center_x(side, z):
    """side = -1 for Left portal carriageway, +1 for Right portal carriageway."""
    if z <= ROAD_Z_STRAIGHT_END:
        return side * PORTAL_HALF_SEP
    t = clamp((z - ROAD_Z_STRAIGHT_END) / (ROAD_Z_MAX - ROAD_Z_STRAIGHT_END), 0.0, 1.0)
    s = t * t * (3.0 - 2.0 * t)
    flare = PORTAL_HALF_SEP + 5.5 * s
    valley_curve = 3.2 * math.sin(s * math.pi * 0.85) * (0.35 + 0.65 * s)
    return side * flare + valley_curve


def carriageway_tangent_2d(side, z):
    eps = 0.5
    x0 = carriageway_center_x(side, max(0.0, z - eps))
    x1 = carriageway_center_x(side, min(ROAD_Z_MAX, z + eps))
    dz = min(ROAD_Z_MAX, z + eps) - max(0.0, z - eps)
    dx = x1 - x0
    l = math.hypot(dx, dz) or 1.0
    return (dx / l, dz / l)


def arch_profile_pt(cx, frac, half_w=ARCH_HALF_W, spring_y=ARCH_SPRING_Y, crown_y=ARCH_CROWN_Y):
    """frac in 0..1 goes from left springline (-half_w, spring_y) over crown (0, crown_y) to right springline."""
    ang = math.pi * (1.0 - frac)
    x = cx + math.cos(ang) * half_w
    y = spring_y + math.sin(ang) * (crown_y - spring_y)
    return (x, y)


# =============================================================================
# 1. PORTALS MESH (19m x 13m TERRACOTTA BRICK FACADES, 14m x 9m ROUNDED ARCHES)
# =============================================================================
def build_portals_mesh(col_portals):
    mesh = MeshPart("portals", atlas_id=0)
    arch_segs = 12
    front_z = PORTAL_PROUD_Z
    back_z = -1.1
    half_fac = PORTAL_WIDTH * 0.5  # 9.5m -> 19m wide

    for side in (-1.0, 1.0):
        cx = side * PORTAL_HALF_SEP
        x_l = cx - half_fac
        x_r = cx + half_fac
        x_in_l = cx - ARCH_HALF_W
        x_in_r = cx + ARCH_HALF_W

        # A. Left & Right Brick Piers (from Y=0 up to ARCH_SPRING_Y=3.2m)
        for px0, px1, ao_in in ((x_l, x_in_l, 0.78), (x_in_r, x_r, 0.78)):
            # Front brick face
            mesh.add_quad(
                (px0, 0.0, front_z), (px1, 0.0, front_z), (px1, ARCH_SPRING_Y, front_z), (px0, ARCH_SPRING_Y, front_z),
                tile_uv(0, 0, 0.0, 1.0), tile_uv(0, 0, 0.35, 1.0),
                tile_uv(0, 0, 0.35, 0.65), tile_uv(0, 0, 0.0, 0.65),
                (0.74, 0.74, 0.92, 0.92),
            )
            # Outer side cheek returning into rock face
            out_x = px0 if px0 == x_l else px1
            if px0 == x_l:
                mesh.add_quad(
                    (out_x, 0.0, back_z), (out_x, 0.0, front_z), (out_x, PORTAL_WALL_H, front_z), (out_x, PORTAL_WALL_H, back_z),
                    tile_uv(0, 0, 0.0, 1.0), tile_uv(0, 0, 0.25, 1.0),
                    tile_uv(0, 0, 0.25, 0.0), tile_uv(0, 0, 0.0, 0.0),
                    (0.62, 0.78, 0.72, 0.84),
                )
            else:
                mesh.add_quad(
                    (out_x, 0.0, front_z), (out_x, 0.0, back_z), (out_x, PORTAL_WALL_H, back_z), (out_x, PORTAL_WALL_H, front_z),
                    tile_uv(0, 0, 0.0, 1.0), tile_uv(0, 0, 0.25, 1.0),
                    tile_uv(0, 0, 0.25, 0.0), tile_uv(0, 0, 0.0, 0.0),
                    (0.78, 0.62, 0.84, 0.72),
                )

        # B. Spandrel Brick Wall above Rounded Arch (from arch curve up to PORTAL_WALL_H=11.1m)
        arch_pts = [arch_profile_pt(cx, i / arch_segs) for i in range(arch_segs + 1)]
        for i in range(arch_segs):
            ax0, ay0 = arch_pts[i]
            ax1, ay1 = arch_pts[i + 1]
            # Project top edge smoothly across x_l .. x_r
            tx0 = x_l if i == 0 else lerp(x_l, x_r, i / arch_segs)
            tx1 = x_r if i == arch_segs - 1 else lerp(x_l, x_r, (i + 1) / arch_segs)
            u0 = (ax0 - x_l) / PORTAL_WIDTH
            u1 = (ax1 - x_l) / PORTAL_WIDTH
            ut0 = (tx0 - x_l) / PORTAL_WIDTH
            ut1 = (tx1 - x_l) / PORTAL_WIDTH
            va0 = 1.0 - ay0 / PORTAL_WALL_H
            va1 = 1.0 - ay1 / PORTAL_WALL_H
            # Dark baked AO directly under the roof cap eaves (0.62 at top)
            mesh.add_quad(
                (ax0, ay0, front_z), (ax1, ay1, front_z),
                (tx1, PORTAL_WALL_H, front_z), (tx0, PORTAL_WALL_H, front_z),
                tile_uv(0, 0, u0, va0), tile_uv(0, 0, u1, va1),
                tile_uv(0, 0, ut1, 0.0), tile_uv(0, 0, ut0, 0.0),
                (0.92, 0.92, 0.64, 0.64),
            )

        # Side brick shoulders connecting springline to top outer corners
        mesh.add_tri(
            (x_l, ARCH_SPRING_Y, front_z), (x_in_l, ARCH_SPRING_Y, front_z), (x_l, PORTAL_WALL_H, front_z),
            tile_uv(0, 0, 0.0, 0.71), tile_uv(0, 0, 0.14, 0.71), tile_uv(0, 0, 0.0, 0.0),
            (0.88, 0.90, 0.64),
        )
        mesh.add_tri(
            (x_in_r, ARCH_SPRING_Y, front_z), (x_r, ARCH_SPRING_Y, front_z), (x_r, PORTAL_WALL_H, front_z),
            tile_uv(0, 0, 0.86, 0.71), tile_uv(0, 0, 1.0, 0.71), tile_uv(0, 0, 1.0, 0.0),
            (0.90, 0.88, 0.64),
        )

        # C. Thin Lighter Trim Band around the Arch Edge (0.44m wide, stepped +0.08m proud)
        trim_z = front_z + 0.08
        trim_w = 0.44
        # Vertical trim legs from ground to springline
        for tx0, tx1 in ((x_in_l - trim_w, x_in_l), (x_in_r, x_in_r + trim_w)):
            mesh.add_quad(
                (tx0, 0.0, trim_z), (tx1, 0.0, trim_z), (tx1, ARCH_SPRING_Y, trim_z), (tx0, ARCH_SPRING_Y, trim_z),
                tile_uv(1, 0, 0.04, 0.96), tile_uv(1, 0, 0.46, 0.96),
                tile_uv(1, 0, 0.46, 0.54), tile_uv(1, 0, 0.04, 0.54),
                (0.84, 0.84, 0.96, 0.96),
            )
        # Curved arch trim band + dark inner arch return bevel connecting cleanly to Z=0 tunnel interior
        outer_arch = [arch_profile_pt(cx, i / arch_segs, ARCH_HALF_W + trim_w, ARCH_SPRING_Y, ARCH_CROWN_Y + trim_w)
                      for i in range(arch_segs + 1)]
        for i in range(arch_segs):
            ix0, iy0 = arch_pts[i]
            ix1, iy1 = arch_pts[i + 1]
            ox0, oy0 = outer_arch[i]
            ox1, oy1 = outer_arch[i + 1]
            mesh.add_quad(
                (ix0, iy0, trim_z), (ix1, iy1, trim_z), (ox1, oy1, trim_z), (ox0, oy0, trim_z),
                tile_uv(1, 0, 0.05, 0.54), tile_uv(1, 0, 0.45, 0.54),
                tile_uv(1, 0, 0.45, 0.95), tile_uv(1, 0, 0.05, 0.95),
                (0.96, 0.96, 0.90, 0.90),
            )
            # Inner arch return collar (from trim_z back to Z = 0.0 where tunnel_interior begins)
            mesh.add_quad(
                (ix0, iy0, 0.0), (ix1, iy1, 0.0), (ix1, iy1, trim_z), (ix0, iy0, trim_z),
                tile_uv(0, 1, 0.1, 0.1), tile_uv(0, 1, 0.9, 0.1),
                tile_uv(0, 1, 0.9, 0.9), tile_uv(0, 1, 0.1, 0.9),
                (0.45, 0.45, 0.72, 0.72),
            )
        # Inner vertical jambs from ground to springline returning to Z=0
        mesh.add_quad(
            (x_in_l, 0.0, 0.0), (x_in_l, 0.0, trim_z), (x_in_l, ARCH_SPRING_Y, trim_z), (x_in_l, ARCH_SPRING_Y, 0.0),
            tile_uv(0, 1, 0.1, 0.9), tile_uv(0, 1, 0.9, 0.9),
            tile_uv(0, 1, 0.9, 0.1), tile_uv(0, 1, 0.1, 0.1),
            (0.46, 0.70, 0.72, 0.48),
        )
        mesh.add_quad(
            (x_in_r, 0.0, trim_z), (x_in_r, 0.0, 0.0), (x_in_r, ARCH_SPRING_Y, 0.0), (x_in_r, ARCH_SPRING_Y, trim_z),
            tile_uv(0, 1, 0.1, 0.9), tile_uv(0, 1, 0.9, 0.9),
            tile_uv(0, 1, 0.9, 0.1), tile_uv(0, 1, 0.1, 0.1),
            (0.70, 0.46, 0.48, 0.72),
        )

        # D. Small Pitched Terracotta Roof Cap (Y = 11.1 .. 13.0m) + Eave Soffit + Central Triangular Gable Emblem
        cap_xl = x_l - 0.65
        cap_xr = x_r + 0.65
        cap_zf = front_z + 0.75
        cap_zb = back_z - 0.5
        ridge_z = front_z - 0.55
        eave_y = PORTAL_WALL_H
        peak_y = PORTAL_ROOF_PEAK_Y

        # Light fascia cornice strip under roof cap
        mesh.add_box(
            cap_xl, eave_y - 0.22, front_z - 0.05,
            cap_xr, eave_y + 0.08, cap_zf,
            1, 0, u0=0.05, v0=0.55, u1=0.45, v1=0.92,
            ao_bot=0.62, ao_top=0.88, skip_top=True,
        )
        # Front pitched terracotta roof slope
        mesh.add_quad(
            (cap_xl, eave_y + 0.08, cap_zf), (cap_xr, eave_y + 0.08, cap_zf),
            (cap_xr - 0.45, peak_y, ridge_z), (cap_xl + 0.45, peak_y, ridge_z),
            tile_uv(1, 0, 0.02, 0.46), tile_uv(1, 0, 0.98, 0.46),
            tile_uv(1, 0, 0.94, 0.04), tile_uv(1, 0, 0.06, 0.04),
            (0.92, 0.92, 1.0, 1.0),
        )
        # Rear roof slope into cliff
        mesh.add_quad(
            (cap_xr - 0.45, peak_y, ridge_z), (cap_xr, eave_y + 0.08, cap_zb),
            (cap_xl, eave_y + 0.08, cap_zb), (cap_xl + 0.45, peak_y, ridge_z),
            tile_uv(1, 0, 0.04, 0.04), tile_uv(1, 0, 0.04, 0.46),
            tile_uv(1, 0, 0.96, 0.46), tile_uv(1, 0, 0.96, 0.04),
            (0.88, 0.72, 0.72, 0.88),
        )
        # Left & right roof gable end triangles
        mesh.add_tri(
            (cap_xl, eave_y + 0.08, cap_zb), (cap_xl, eave_y + 0.08, cap_zf), (cap_xl + 0.45, peak_y, ridge_z),
            tile_uv(1, 0, 0.04, 0.46), tile_uv(1, 0, 0.46, 0.46), tile_uv(1, 0, 0.25, 0.06),
            (0.78, 0.88, 0.96),
        )
        mesh.add_tri(
            (cap_xr, eave_y + 0.08, cap_zf), (cap_xr, eave_y + 0.08, cap_zb), (cap_xr - 0.45, peak_y, ridge_z),
            tile_uv(1, 0, 0.04, 0.46), tile_uv(1, 0, 0.46, 0.46), tile_uv(1, 0, 0.25, 0.06),
            (0.88, 0.78, 0.96),
        )

        # Central Triangular Gable Emblem (proud on center of roof cap)
        g_hw = 2.4
        g_zf = cap_zf + 0.14
        g_zb = ridge_z + 0.10
        g_y0 = eave_y + 0.08
        g_y1 = peak_y + 0.35
        # Front triangle with emblem UV
        mesh.add_tri(
            (cx - g_hw, g_y0, g_zf), (cx + g_hw, g_y0, g_zf), (cx, g_y1, g_zf - 0.35),
            tile_uv(1, 0, 0.54, 0.96), tile_uv(1, 0, 0.96, 0.96), tile_uv(1, 0, 0.75, 0.54),
            (0.95, 0.95, 1.0),
        )
        # Left & right pitched gable cheek planes
        mesh.add_quad(
            (cx - g_hw, g_y0, g_zf), (cx, g_y1, g_zf - 0.35),
            (cx, g_y1 - 0.15, g_zb), (cx - g_hw, g_y0, g_zb),
            tile_uv(1, 0, 0.06, 0.44), tile_uv(1, 0, 0.44, 0.06),
            tile_uv(1, 0, 0.44, 0.06), tile_uv(1, 0, 0.06, 0.44),
            (0.88, 0.98, 0.92, 0.80),
        )
        mesh.add_quad(
            (cx, g_y1, g_zf - 0.35), (cx + g_hw, g_y0, g_zf),
            (cx + g_hw, g_y0, g_zb), (cx, g_y1 - 0.15, g_zb),
            tile_uv(1, 0, 0.44, 0.06), tile_uv(1, 0, 0.06, 0.44),
            tile_uv(1, 0, 0.06, 0.44), tile_uv(1, 0, 0.44, 0.06),
            (0.98, 0.88, 0.80, 0.92),
        )

        # Colliders for Portal Piers & Lintel (leaving 14m x 9m arch 100% open!)
        col_portals.add_box(x_l, 0.0, -1.5, x_in_l, PORTAL_ROOF_PEAK_Y, front_z, 0, 0)
        col_portals.add_box(x_in_r, 0.0, -1.5, x_r, PORTAL_ROOF_PEAK_Y, front_z, 0, 0)
        col_portals.add_box(x_in_l, ARCH_CROWN_Y, -1.5, x_in_r, PORTAL_ROOF_PEAK_Y, front_z, 0, 0)

    # Central shaded rock mass collider between portals
    col_portals.add_box(-PORTAL_HALF_SEP + ARCH_HALF_W, 0.0, -4.0,
                        PORTAL_HALF_SEP - ARCH_HALF_W, 24.0, 2.5, 0, 0)
    return mesh


# =============================================================================
# 2. TUNNEL INTERIOR MESH (200m DRIVABLE 3-LANE TUBES, SECOND 1024 ATLAS!)
# =============================================================================
def build_tunnel_interior_mesh(col_walkways, col_walls, include_fbx_endcap=True):
    """
    Builds both 200m drivable 3-lane tunnel tubes with:
      - Pale grey-white concrete arch vault + lower 2m dark grey tiled dado
      - Continuous raised 0.8m side walkways with yellow-white painted kerbs
      - 12m wide 3-lane wet-sheen asphalt with dashed/solid lines & cat-eye reflectors
      - Two continuous upper-wall warm-white LED strips + ceiling crown LED strip
      - 5 ceiling-mounted grey cylindrical jet fans per tube
      - Wall stations every 45m: green exit sign, red fire box, SOS phone niche, blue-white chainage markers
      - Midpoint (Z=-100m) cross-passage steel fire door & green overhead sign
      - Entrance overhead 3-lane green-arrow lane-status gantry
      - Daylight-to-tunnel transition (first 15m brighter, far end subtle dark fade)
    """
    mesh = MeshPart("tunnel_interior", atlas_id=1)

    # Z slices along the 200m tube (finer near entrance for smooth daylight transition & far end fade)
    z_stops = [0.0, -6.0, -14.0, -28.0, -48.0, -68.0, -88.0, -108.0, -128.0, -148.0, -168.0, -184.0, -200.0]
    arch_segs = 8
    dado_top_y = 2.15

    def z_light_mod(z_val):
        """Daylight bleed in first 14m, even tunnel illumination, subtle dark fade at far end (180..200m)."""
        d = -z_val
        if d < 14.0:
            # Slightly brighter near portal mouth
            return lerp(1.16, 1.0, smoothstep(d / 14.0))
        elif d > 176.0:
            return lerp(1.0, 0.34, smoothstep((d - 176.0) / 24.0))
        return 1.0

    for side in (-1.0, 1.0):
        cx = side * PORTAL_HALF_SEP
        x_w_l = cx - ARCH_HALF_W       # -7.0m inner wall
        x_w_r = cx + ARCH_HALF_W       # +7.0m inner wall
        x_r_l = cx - ROAD_HALF_W       # -6.0m road edge / walkway kerb
        x_r_r = cx + ROAD_HALF_W       # +6.0m road edge / walkway kerb

        # Precompute arch curve points from dado_top_y to ARCH_CROWN_Y (9.0m)
        # Lower vertical wall goes WALKWAY_H (0.8) -> dado_top_y (2.15) -> ARCH_SPRING_Y (3.2) -> arch
        vault_pts = []
        vault_pts.append((x_w_l, ARCH_SPRING_Y))
        for k in range(1, arch_segs):
            vault_pts.append(arch_profile_pt(cx, k / arch_segs, ARCH_HALF_W, ARCH_SPRING_Y, ARCH_CROWN_Y))
        vault_pts.append((x_w_r, ARCH_SPRING_Y))

        for s_idx in range(len(z_stops) - 1):
            z0 = z_stops[s_idx]
            z1 = z_stops[s_idx + 1]
            lm0 = z_light_mod(z0)
            lm1 = z_light_mod(z1)
            seg_len = abs(z1 - z0)
            v_rep = clamp(seg_len / 18.0, 0.25, 1.0)

            # A. 3-Lane Dark Wet-Sheen Tunnel Asphalt (12m wide, emissive flag = -0.5 encodes wet sheen!)
            # Using emissive = -0.35 as a clean sentinel for "wet-sheen specular road" in Android shader,
            # while FBX reads normal UV + AO! (Wait: keep emissive >= 0 for simplicity and tag road via UV/normal!)
            mesh.add_quad(
                (x_r_l, ROAD_Y, z0), (x_r_r, ROAD_Y, z0),
                (x_r_r, ROAD_Y, z1), (x_r_l, ROAD_Y, z1),
                tile_uv(2, 0, 0.0, 0.0), tile_uv(2, 0, 1.0, 0.0),
                tile_uv(2, 0, 1.0, v_rep), tile_uv(2, 0, 0.0, v_rep),
                (0.76 * lm0, 0.76 * lm0, 0.76 * lm1, 0.76 * lm1),
                emissive=-0.5,  # negative value tells GLSL shader to apply wet-sheen specular!
                normal=(0.0, 1.0, 0.0),
            )

            # B. Continuous Raised 0.8m Side Walkways on BOTH sides + Yellow-White Kerb Face
            # Left walkway kerb face (facing +X)
            mesh.add_quad(
                (x_r_l, ROAD_Y, z1), (x_r_l, ROAD_Y, z0),
                (x_r_l, WALKWAY_H, z0), (x_r_l, WALKWAY_H, z1),
                tile_uv(3, 0, 0.0, 0.96), tile_uv(3, 0, v_rep, 0.96),
                tile_uv(3, 0, v_rep, 0.54), tile_uv(3, 0, 0.0, 0.54),
                (0.66 * lm1, 0.66 * lm0, 0.92 * lm0, 0.92 * lm1),
                normal=(1.0, 0.0, 0.0),
            )
            # Left walkway top deck
            mesh.add_quad(
                (x_w_l, WALKWAY_H, z0), (x_r_l, WALKWAY_H, z0),
                (x_r_l, WALKWAY_H, z1), (x_w_l, WALKWAY_H, z1),
                tile_uv(3, 0, 0.0, 0.04), tile_uv(3, 0, 0.96, 0.04),
                tile_uv(3, 0, 0.96, 0.46), tile_uv(3, 0, 0.0, 0.46),
                (0.62 * lm0, 0.90 * lm0, 0.90 * lm1, 0.62 * lm1),
                normal=(0.0, 1.0, 0.0),
            )
            # Right walkway kerb face (facing -X)
            mesh.add_quad(
                (x_r_r, ROAD_Y, z0), (x_r_r, ROAD_Y, z1),
                (x_r_r, WALKWAY_H, z1), (x_r_r, WALKWAY_H, z0),
                tile_uv(3, 0, 0.0, 0.96), tile_uv(3, 0, v_rep, 0.96),
                tile_uv(3, 0, v_rep, 0.54), tile_uv(3, 0, 0.0, 0.54),
                (0.66 * lm0, 0.66 * lm1, 0.92 * lm1, 0.92 * lm0),
                normal=(-1.0, 0.0, 0.0),
            )
            # Right walkway top deck
            mesh.add_quad(
                (x_r_r, WALKWAY_H, z0), (x_w_r, WALKWAY_H, z0),
                (x_w_r, WALKWAY_H, z1), (x_r_r, WALKWAY_H, z1),
                tile_uv(3, 0, 0.0, 0.04), tile_uv(3, 0, 0.96, 0.04),
                tile_uv(3, 0, 0.96, 0.46), tile_uv(3, 0, 0.0, 0.46),
                (0.90 * lm0, 0.62 * lm0, 0.62 * lm1, 0.90 * lm1),
                normal=(0.0, 1.0, 0.0),
            )

            # C. Lower Dark-Grey Tiled Dado Band (WALKWAY_H=0.8m -> dado_top_y=2.15m)
            # Left dado wall (facing +X)
            mesh.add_quad(
                (x_w_l, WALKWAY_H, z1), (x_w_l, WALKWAY_H, z0),
                (x_w_l, dado_top_y, z0), (x_w_l, dado_top_y, z1),
                tile_uv(1, 0, 0.0, 0.98), tile_uv(1, 0, v_rep, 0.98),
                tile_uv(1, 0, v_rep, 0.02), tile_uv(1, 0, 0.0, 0.02),
                (0.60 * lm1, 0.60 * lm0, 0.86 * lm0, 0.86 * lm1),
                normal=(1.0, 0.0, 0.0),
            )
            # Right dado wall (facing -X)
            mesh.add_quad(
                (x_w_r, WALKWAY_H, z0), (x_w_r, WALKWAY_H, z1),
                (x_w_r, dado_top_y, z1), (x_w_r, dado_top_y, z0),
                tile_uv(1, 0, 0.0, 0.98), tile_uv(1, 0, v_rep, 0.98),
                tile_uv(1, 0, v_rep, 0.02), tile_uv(1, 0, 0.0, 0.02),
                (0.60 * lm0, 0.60 * lm1, 0.86 * lm1, 0.86 * lm0),
                normal=(-1.0, 0.0, 0.0),
            )

            # D. Pale Grey-White Concrete Upper Sidewalls (dado_top_y=2.15 -> ARCH_SPRING_Y=3.2m)
            mesh.add_quad(
                (x_w_l, dado_top_y, z1), (x_w_l, dado_top_y, z0),
                (x_w_l, ARCH_SPRING_Y, z0), (x_w_l, ARCH_SPRING_Y, z1),
                tile_uv(0, 0, 0.0, 0.96), tile_uv(0, 0, v_rep, 0.96),
                tile_uv(0, 0, v_rep, 0.62), tile_uv(0, 0, 0.0, 0.62),
                (0.84 * lm1, 0.84 * lm0, 0.88 * lm0, 0.88 * lm1),
                normal=(1.0, 0.0, 0.0),
            )
            mesh.add_quad(
                (x_w_r, dado_top_y, z0), (x_w_r, dado_top_y, z1),
                (x_w_r, ARCH_SPRING_Y, z1), (x_w_r, ARCH_SPRING_Y, z0),
                tile_uv(0, 0, 0.0, 0.96), tile_uv(0, 0, v_rep, 0.96),
                tile_uv(0, 0, v_rep, 0.62), tile_uv(0, 0, 0.0, 0.62),
                (0.84 * lm0, 0.84 * lm1, 0.88 * lm1, 0.88 * lm0),
                normal=(-1.0, 0.0, 0.0),
            )

            # E. Gently Arched Pale Grey-White Concrete Vault Ceiling (8 segments across arch)
            for k in range(arch_segs):
                ax0, ay0 = vault_pts[k]
                ax1, ay1 = vault_pts[k + 1]
                # Inward normal toward tube center (cx, 3.2)
                mx, my = (ax0 + ax1) * 0.5, (ay0 + ay1) * 0.5
                nx, ny = cx - mx, ARCH_SPRING_Y - my
                nl = math.hypot(nx, ny) or 1.0
                vn = (nx / nl, ny / nl, 0.0)
                # Subtle baked AO at haunch corners & crown seam
                ao_k0 = 0.80 if (k == 0 or k == arch_segs) else 0.90
                ao_k1 = 0.80 if (k + 1 == arch_segs) else 0.90
                va0 = k / arch_segs
                va1 = (k + 1) / arch_segs
                mesh.add_quad(
                    (ax0, ay0, z1), (ax0, ay0, z0),
                    (ax1, ay1, z0), (ax1, ay1, z1),
                    tile_uv(0, 0, 0.0, va0), tile_uv(0, 0, v_rep, va0),
                    tile_uv(0, 0, v_rep, va1), tile_uv(0, 0, 0.0, va1),
                    (ao_k0 * lm1, ao_k0 * lm0, ao_k1 * lm0, ao_k1 * lm1),
                    normal=vn,
                )

            # F. Three Continuous Warm-White LED Emissive Strips (left upper wall, right upper wall, ceiling crown)
            # Left upper wall LED strip at arch frac ~ 0.17
            lx, ly = arch_profile_pt(cx, 0.17, ARCH_HALF_W - 0.14, ARCH_SPRING_Y, ARCH_CROWN_Y - 0.14)
            mesh.add_quad(
                (lx, ly - 0.14, z1), (lx, ly - 0.14, z0),
                (lx + 0.12, ly + 0.14, z0), (lx + 0.12, ly + 0.14, z1),
                tile_uv(0, 1, 0.04, 0.95), tile_uv(0, 1, 0.96, 0.95),
                tile_uv(0, 1, 0.96, 0.05), tile_uv(0, 1, 0.04, 0.05),
                (1.0 * lm1, 1.0 * lm0, 1.0 * lm0, 1.0 * lm1),
                emissive=0.95,
                normal=(0.8, -0.6, 0.0),
            )
            # Right upper wall LED strip at arch frac ~ 0.83
            rx, ry = arch_profile_pt(cx, 0.83, ARCH_HALF_W - 0.14, ARCH_SPRING_Y, ARCH_CROWN_Y - 0.14)
            mesh.add_quad(
                (rx - 0.12, ry + 0.14, z1), (rx - 0.12, ry + 0.14, z0),
                (rx, ry - 0.14, z0), (rx, ry - 0.14, z1),
                tile_uv(0, 1, 0.04, 0.95), tile_uv(0, 1, 0.96, 0.95),
                tile_uv(0, 1, 0.96, 0.05), tile_uv(0, 1, 0.04, 0.05),
                (1.0 * lm1, 1.0 * lm0, 1.0 * lm0, 1.0 * lm1),
                emissive=0.95,
                normal=(-0.8, -0.6, 0.0),
            )
            # Ceiling crown continuous warm-white LED strip
            cy_led = ARCH_CROWN_Y - 0.16
            mesh.add_quad(
                (cx - 0.24, cy_led, z0), (cx + 0.24, cy_led, z0),
                (cx + 0.24, cy_led, z1), (cx - 0.24, cy_led, z1),
                tile_uv(0, 1, 0.04, 0.05), tile_uv(0, 1, 0.04, 0.95),
                tile_uv(0, 1, 0.96, 0.95), tile_uv(0, 1, 0.96, 0.05),
                (1.0 * lm0, 1.0 * lm0, 1.0 * lm1, 1.0 * lm1),
                emissive=0.95,
                normal=(0.0, -1.0, 0.0),
            )

        # G. Ceiling-Mounted Jet Fans (5 evenly spaced grey cylinders per tube)
        for fan_z in (-22.0, -62.0, -102.0, -142.0, -182.0):
            fan_y = ARCH_CROWN_Y - 1.15  # 7.85m center -> 7.25m clearance (plenty for buses!)
            fan_r = 0.52
            fan_hl = 1.55
            lm = z_light_mod(fan_z)
            # Twin fans side-by-side or single large axial jet fan per bay — 1 crisp octagonal fan/station keeps tris lean
            fan_cx = cx + (-1.4 if (int(abs(fan_z)) % 80 == 22) else 1.4)
            segs = 8
            for k in range(segs):
                a0 = 2.0 * math.pi * k / segs
                a1 = 2.0 * math.pi * (k + 1) / segs
                fx0, fy0 = fan_cx + math.cos(a0) * fan_r, fan_y + math.sin(a0) * fan_r
                fx1, fy1 = fan_cx + math.cos(a1) * fan_r, fan_y + math.sin(a1) * fan_r
                mesh.add_quad(
                    (fx0, fy0, fan_z + fan_hl), (fx1, fy1, fan_z + fan_hl),
                    (fx1, fy1, fan_z - fan_hl), (fx0, fy0, fan_z - fan_hl),
                    tile_uv(1, 1, k / segs, 0.04), tile_uv(1, 1, (k + 1) / segs, 0.04),
                    tile_uv(1, 1, (k + 1) / segs, 0.46), tile_uv(1, 1, k / segs, 0.46),
                    (0.84 * lm, 0.84 * lm, 0.84 * lm, 0.84 * lm),
                )
            # Front & back intake/exhaust grille quads
            mesh.add_quad(
                (fan_cx - fan_r, fan_y - fan_r, fan_z + fan_hl), (fan_cx + fan_r, fan_y - fan_r, fan_z + fan_hl),
                (fan_cx + fan_r, fan_y + fan_r, fan_z + fan_hl), (fan_cx - fan_r, fan_y + fan_r, fan_z + fan_hl),
                tile_uv(1, 1, 0.06, 0.94), tile_uv(1, 1, 0.94, 0.94),
                tile_uv(1, 1, 0.94, 0.54), tile_uv(1, 1, 0.06, 0.54),
                (0.70 * lm, 0.70 * lm, 0.70 * lm, 0.70 * lm),
            )
            # Mounting strut to ceiling vault
            mesh.add_quad(
                (fan_cx - 0.18, fan_y + fan_r * 0.85, fan_z + 0.6), (fan_cx + 0.18, fan_y + fan_r * 0.85, fan_z + 0.6),
                (fan_cx + 0.18, ARCH_CROWN_Y - 0.15, fan_z + 0.6), (fan_cx - 0.18, ARCH_CROWN_Y - 0.15, fan_z + 0.6),
                tile_uv(3, 3, 0.1, 0.9), tile_uv(3, 3, 0.9, 0.9),
                tile_uv(3, 3, 0.9, 0.1), tile_uv(3, 3, 0.1, 0.1),
                (0.68 * lm, 0.68 * lm, 0.62 * lm, 0.62 * lm),
            )

        # H. Wall Safety Stations every 45m (Z = -35, -80, -125, -170m) on outer wall
        #    Green emergency exit sign + Red fire extinguisher box + SOS phone niche + Blue-white chainage marker
        out_wall_x = x_w_l if side < 0 else x_w_r
        in_dir = 1.0 if side < 0 else -1.0
        wx = out_wall_x + in_dir * 0.09
        wnorm = (in_dir, 0.0, 0.0)
        chainage_quads = [(0.02, 0.02, 0.48, 0.48), (0.52, 0.02, 0.98, 0.48),
                          (0.02, 0.52, 0.48, 0.98), (0.52, 0.52, 0.98, 0.98)]

        def add_wall_plaque(z_center, hw, y0, y1, col, row, u0=0.04, v0=0.04, u1=0.96, v1=0.96, em=0.0, ao=0.95):
            za = z_center - hw * in_dir
            zb = z_center + hw * in_dir
            mesh.add_quad(
                (wx, y0, za), (wx, y0, zb), (wx, y1, zb), (wx, y1, za),
                tile_uv(col, row, u0, v1), tile_uv(col, row, u1, v1),
                tile_uv(col, row, u1, v0), tile_uv(col, row, u0, v0),
                (ao, ao, ao, ao), emissive=em, normal=wnorm,
            )

        for idx, sz in enumerate((-35.0, -80.0, -125.0, -170.0)):
            lm = z_light_mod(sz)
            # 1. Green Emergency Exit sign (emissive)
            add_wall_plaque(sz, 0.55, 2.75, 3.25, 0, 2, em=0.88, ao=lm)
            # 2. Red Fire Extinguisher box (slightly proud box)
            add_wall_plaque(sz - 1.35, 0.38, 1.30, 2.30, 1, 2, em=0.08, ao=0.90 * lm)
            # 3. Small SOS Emergency Phone niche
            add_wall_plaque(sz + 1.35, 0.36, 1.30, 2.35, 2, 2, em=0.22, ao=0.90 * lm)
            # 4. Blue-White tunnel reference chainage marker (50m, 100m, 150m, 200m)
            cu0, cv0, cu1, cv1 = chainage_quads[idx]
            add_wall_plaque(sz + 2.85, 0.42, 2.45, 3.05, 3, 2, cu0, cv0, cu1, cv1, em=0.18, ao=0.94 * lm)

        # I. Cross-Passage Fire Door to Neighboring Tube at Midpoint (Z = -100m, inner wall!)
        inner_wall_x = x_w_r if side < 0 else x_w_l
        inner_in_dir = -1.0 if side < 0 else 1.0
        ix = inner_wall_x + inner_in_dir * 0.08
        inorm = (inner_in_dir, 0.0, 0.0)
        dz_a = -100.0 - 1.25 * inner_in_dir
        dz_b = -100.0 + 1.25 * inner_in_dir
        # Steel cross-passage fire door
        mesh.add_quad(
            (ix, WALKWAY_H, dz_a), (ix, WALKWAY_H, dz_b),
            (ix, WALKWAY_H + 2.75, dz_b), (ix, WALKWAY_H + 2.75, dz_a),
            tile_uv(2, 1, 0.04, 0.96), tile_uv(2, 1, 0.96, 0.96),
            tile_uv(2, 1, 0.96, 0.04), tile_uv(2, 1, 0.04, 0.04),
            (0.74, 0.74, 0.88, 0.88), normal=inorm,
        )
        # Illuminated Green Cross-Passage Sign directly above the door
        sz_a = -100.0 - 0.85 * inner_in_dir
        sz_b = -100.0 + 0.85 * inner_in_dir
        mesh.add_quad(
            (ix, WALKWAY_H + 2.95, sz_a), (ix, WALKWAY_H + 2.95, sz_b),
            (ix, WALKWAY_H + 3.55, sz_b), (ix, WALKWAY_H + 3.55, sz_a),
            tile_uv(1, 3, 0.04, 0.96), tile_uv(1, 3, 0.96, 0.96),
            tile_uv(1, 3, 0.96, 0.04), tile_uv(1, 3, 0.04, 0.04),
            (1.0, 1.0, 1.0, 1.0), emissive=0.90, normal=inorm,
        )

        # J. Overhead 3-Lane Green-Arrow Lane-Status Signal at Entrance (Z = -3.2m)
        sig_z = -3.2
        sig_y0, sig_y1 = 6.15, 7.05
        # Dark slim gantry bar spanning the 3 lanes
        mesh.add_quad(
            (cx - 5.2, sig_y0, sig_z), (cx + 5.2, sig_y0, sig_z),
            (cx + 5.2, sig_y1, sig_z), (cx - 5.2, sig_y1, sig_z),
            tile_uv(3, 1, 0.02, 0.96), tile_uv(3, 1, 0.98, 0.96),
            tile_uv(3, 1, 0.98, 0.04), tile_uv(3, 1, 0.02, 0.04),
            (1.0, 1.0, 1.0, 1.0), emissive=0.92, normal=(0.0, 0.0, 1.0),
        )
        # Back face of gantry
        mesh.add_quad(
            (cx + 5.2, sig_y0, sig_z - 0.24), (cx - 5.2, sig_y0, sig_z - 0.24),
            (cx - 5.2, sig_y1, sig_z - 0.24), (cx + 5.2, sig_y1, sig_z - 0.24),
            tile_uv(3, 3, 0.1, 0.9), tile_uv(3, 3, 0.9, 0.9),
            tile_uv(3, 3, 0.9, 0.1), tile_uv(3, 3, 0.1, 0.1),
            (0.75, 0.75, 0.75, 0.75), normal=(0.0, 0.0, -1.0),
        )

        # K. Cat-Eye Road Reflectors every 18m along lane dividers & road edges
        for cz in range(-10, -196, -18):
            lm = z_light_mod(float(cz))
            for ox, is_edge in ((-5.75, True), (-2.0, False), (2.0, False), (5.75, True)):
                px = cx + ox
                u0, u1 = (0.54, 0.96) if is_edge else (0.04, 0.46)
                mesh.add_quad(
                    (px - 0.11, ROAD_Y + 0.035, cz + 0.12), (px + 0.11, ROAD_Y + 0.035, cz + 0.12),
                    (px + 0.11, ROAD_Y + 0.035, cz - 0.12), (px - 0.11, ROAD_Y + 0.035, cz - 0.12),
                    tile_uv(0, 3, u0, 0.92), tile_uv(0, 3, u1, 0.92),
                    tile_uv(0, 3, u1, 0.08), tile_uv(0, 3, u0, 0.08),
                    (lm, lm, lm, lm), emissive=0.88, normal=(0.0, 1.0, 0.0),
                )

        # L. Far-End Atmospheric Dark Back-Baffle (ONLY in FBX so zero sky/daylight shows through arch!)
        if include_fbx_endcap:
            z_end = -TUBE_LENGTH
            mesh.add_quad(
                (x_w_l, 0.0, z_end), (x_w_r, 0.0, z_end),
                (x_w_r, ARCH_CROWN_Y, z_end), (x_w_l, ARCH_CROWN_Y, z_end),
                tile_uv(2, 3, 0.05, 0.95), tile_uv(2, 3, 0.95, 0.95),
                tile_uv(2, 3, 0.95, 0.05), tile_uv(2, 3, 0.05, 0.05),
                (0.15, 0.15, 0.15, 0.15), normal=(0.0, 0.0, 1.0),
            )

        # Collision Meshes: Walkways & Tunnel Walls (separate colliders, none on trees!)
        if col_walkways is not None:
            col_walkways.add_box(x_w_l, 0.0, -TUBE_LENGTH, x_r_l, WALKWAY_H, 0.0, 0, 0)
            col_walkways.add_box(x_r_r, 0.0, -TUBE_LENGTH, x_w_r, WALKWAY_H, 0.0, 0, 0)
        if col_walls is not None:
            col_walls.add_box(x_w_l - 0.8, 0.0, -TUBE_LENGTH, x_w_l, ARCH_CROWN_Y, 0.0, 0, 0)
            col_walls.add_box(x_w_r, 0.0, -TUBE_LENGTH, x_w_r + 0.8, ARCH_CROWN_Y, 0.0, 0, 0)

    return mesh


# =============================================================================
# 3. ROADS MESH (3 LANES AT PORTALS & APPROACH, KERBS, GRAVEL, ROUGH LATERITE BANK)
# =============================================================================
def build_road_mesh(col_road):
    mesh = MeshPart("road", atlas_id=0)
    z_steps = [0.0, 8.0, 16.0, 24.0, 36.0, 48.0, 62.0, 76.0, 92.0, 108.0, 122.0, 136.0]
    kerb_w = 0.55
    kerb_h = 0.24

    for side in (-1.0, 1.0):
        for i in range(len(z_steps) - 1):
            z0, z1 = z_steps[i], z_steps[i + 1]
            cx0 = carriageway_center_x(side, z0)
            cx1 = carriageway_center_x(side, z1)
            seg_len = z1 - z0
            v_rep = clamp(seg_len / 14.0, 0.35, 1.0)

            # 3-lane weathered dark grey asphalt (full 12m width both at portals and in approach!)
            xl0, xr0 = cx0 - ROAD_HALF_W, cx0 + ROAD_HALF_W
            xl1, xr1 = cx1 - ROAD_HALF_W, cx1 + ROAD_HALF_W
            mesh.add_quad(
                (xl0, ROAD_Y, z0), (xr0, ROAD_Y, z0),
                (xr1, ROAD_Y, z1), (xl1, ROAD_Y, z1),
                tile_uv(0, 2, 0.0, 0.0), tile_uv(0, 2, 1.0, 0.0),
                tile_uv(0, 2, 1.0, v_rep), tile_uv(0, 2, 0.0, v_rep),
                (0.92, 0.92, 0.96, 0.96),
                normal=(0.0, 1.0, 0.0),
            )

            # Alternating White & Grey Concrete Kerbs along BOTH edges of each carriageway
            for edge_sign in (-1.0, 1.0):
                e0 = cx0 + edge_sign * ROAD_HALF_W
                e1 = cx1 + edge_sign * ROAD_HALF_W
                o0 = e0 + edge_sign * kerb_w
                o1 = e1 + edge_sign * kerb_w
                # Road-facing kerb riser with subtle AO at asphalt junction
                if edge_sign < 0:
                    mesh.add_quad(
                        (e0, ROAD_Y, z0), (e1, ROAD_Y, z1),
                        (e1, ROAD_Y + kerb_h, z1), (e0, ROAD_Y + kerb_h, z0),
                        tile_uv(2, 2, 0.0, 0.52), tile_uv(2, 2, 1.0, 0.52),
                        tile_uv(2, 2, 1.0, 0.04), tile_uv(2, 2, 0.0, 0.04),
                        (0.68, 0.68, 0.94, 0.94),
                    )
                    mesh.add_quad(
                        (o0, ROAD_Y + kerb_h, z0), (e0, ROAD_Y + kerb_h, z0),
                        (e1, ROAD_Y + kerb_h, z1), (o1, ROAD_Y + kerb_h, z1),
                        tile_uv(2, 2, 0.0, 0.04), tile_uv(2, 2, 0.0, 0.46),
                        tile_uv(2, 2, 1.0, 0.46), tile_uv(2, 2, 1.0, 0.04),
                        (0.86, 0.94, 0.94, 0.86),
                    )
                else:
                    mesh.add_quad(
                        (e1, ROAD_Y, z1), (e0, ROAD_Y, z0),
                        (e0, ROAD_Y + kerb_h, z0), (e1, ROAD_Y + kerb_h, z1),
                        tile_uv(2, 2, 0.0, 0.52), tile_uv(2, 2, 1.0, 0.52),
                        tile_uv(2, 2, 1.0, 0.04), tile_uv(2, 2, 0.0, 0.04),
                        (0.68, 0.68, 0.94, 0.94),
                    )
                    mesh.add_quad(
                        (e0, ROAD_Y + kerb_h, z0), (o0, ROAD_Y + kerb_h, z0),
                        (o1, ROAD_Y + kerb_h, z1), (e1, ROAD_Y + kerb_h, z1),
                        tile_uv(2, 2, 0.0, 0.04), tile_uv(2, 2, 0.0, 0.46),
                        tile_uv(2, 2, 1.0, 0.46), tile_uv(2, 2, 1.0, 0.04),
                        (0.94, 0.86, 0.86, 0.94),
                    )

            # Left Outer Gravel Shoulder Strip (along left edge of Left carriageway)
            if side < 0:
                g_in0 = xl0 - kerb_w
                g_in1 = xl1 - kerb_w
                g_out0 = g_in0 - 2.8
                g_out1 = g_in1 - 2.8
                mesh.add_quad(
                    (g_out0, 0.04, z0), (g_in0, ROAD_Y + 0.04, z0),
                    (g_in1, ROAD_Y + 0.04, z1), (g_out1, 0.04, z1),
                    tile_uv(1, 2, 0.02, 0.0), tile_uv(1, 2, 0.48, 0.0),
                    tile_uv(1, 2, 0.48, v_rep), tile_uv(1, 2, 0.02, v_rep),
                    (0.76, 0.84, 0.84, 0.76),
                )
                # Damp moss/soil skirt blending gravel into left hill base
                mesh.add_quad(
                    (g_out0 - 3.6, 0.55, z0), (g_out0, 0.04, z0),
                    (g_out1, 0.04, z1), (g_out1 - 3.6, 0.55, z1),
                    tile_uv(1, 1, 0.05, 0.05), tile_uv(1, 1, 0.95, 0.05),
                    tile_uv(1, 1, 0.95, 0.95), tile_uv(1, 1, 0.05, 0.95),
                    (0.74, 0.78, 0.78, 0.74),
                )

            # Right Outer Rough Reddish-Orange Laterite Cut Bank (sloped, craggy face with color/height variation!)
            if side > 0 and z0 >= 4.0:
                b0_x = xr0 + kerb_w
                b1_x = xr1 + kerb_w
                # 3-tier irregular rough cut slope (base damp soil -> rough jagged laterite face -> mossy top brow)
                def laterite_pt(bx, z_val, tier):
                    h1 = fbm2(z_val * 0.055, tier * 2.1, 3, 711)
                    h2 = hash2(int(z_val), tier, 719)
                    if tier == 0:
                        return (bx, ROAD_Y + 0.10, z_val)
                    elif tier == 1:
                        dx = 2.4 + h1 * 1.8
                        dy = 1.8 + h1 * 2.4 + (h2 - 0.5) * 0.85
                        return (bx + dx, dy, z_val)
                    elif tier == 2:
                        dx = 5.6 + h1 * 3.2
                        dy = 4.2 + h1 * 3.6 + (h2 - 0.5) * 1.1
                        return (bx + dx, dy, z_val)
                    else:
                        dx = 10.8 + h1 * 4.2
                        dy = 5.8 + h1 * 3.8 + (h2 - 0.5) * 0.9
                        return (bx + dx, dy, z_val)

                p00, p10 = laterite_pt(b0_x, z0, 0), laterite_pt(b1_x, z1, 0)
                p01, p11 = laterite_pt(b0_x, z0, 1), laterite_pt(b1_x, z1, 1)
                p02, p12 = laterite_pt(b0_x, z0, 2), laterite_pt(b1_x, z1, 2)
                p03, p13 = laterite_pt(b0_x, z0, 3), laterite_pt(b1_x, z1, 3)

                # Lower damp soil-laterite toe
                mesh.add_quad(
                    p00, p01, p11, p10,
                    tile_uv(3, 1, 0.05, 0.95), tile_uv(3, 1, 0.05, 0.50),
                    tile_uv(3, 1, 0.95, 0.50), tile_uv(3, 1, 0.95, 0.95),
                    (0.70, 0.86, 0.86, 0.70),
                )
                # Steep rough laterite cut face
                mesh.add_quad(
                    p01, p02, p12, p11,
                    tile_uv(3, 1, 0.08, 0.55), tile_uv(3, 1, 0.08, 0.05),
                    tile_uv(3, 1, 0.92, 0.05), tile_uv(3, 1, 0.92, 0.55),
                    (0.84, 0.96, 0.96, 0.84),
                )
                # Top mossy/grassy upper rim blending into forested ridge
                mesh.add_quad(
                    p02, p03, p13, p12,
                    tile_uv(2, 1, 0.05, 0.95), tile_uv(2, 1, 0.05, 0.05),
                    tile_uv(2, 1, 0.95, 0.05), tile_uv(2, 1, 0.95, 0.95),
                    (0.84, 0.90, 0.90, 0.84),
                )

            # Short Guardrail along outer curve on Right carriageway (Z = 36..92m)
            if side > 0 and 36.0 <= z0 < 92.0:
                rx0 = xr0 + kerb_w + 0.18
                rx1 = xr1 + kerb_w + 0.18
                mesh.add_quad(
                    (rx0, 0.56, z0), (rx1, 0.56, z1),
                    (rx1, 0.92, z1), (rx0, 0.92, z0),
                    tile_uv(2, 2, 0.04, 0.96), tile_uv(2, 2, 0.96, 0.96),
                    tile_uv(2, 2, 0.96, 0.58), tile_uv(2, 2, 0.04, 0.58),
                    (0.84, 0.84, 0.96, 0.96),
                )

        # Simplified collision box deck along road + tunnel floor
        col_road.add_box(side * PORTAL_HALF_SEP - ROAD_HALF_W, 0.0, -TUBE_LENGTH,
                         side * PORTAL_HALF_SEP + ROAD_HALF_W, ROAD_Y, ROAD_Z_STRAIGHT_END, 0, 0)
        for i in range(3, len(z_steps) - 1, 2):
            za, zb = z_steps[i], z_steps[min(i + 2, len(z_steps) - 1)]
            ca = carriageway_center_x(side, (za + zb) * 0.5)
            col_road.add_box(ca - ROAD_HALF_W - 1.5, 0.0, za, ca + ROAD_HALF_W + 1.5, ROAD_Y, zb, 0, 0)

    return mesh


# =============================================================================
# 4. TAPERED GRASS ISLAND MESH (DEEPER MONSOON GREEN, SHRUBS, TALL GRASS, CURVED GUARDRAIL)
# =============================================================================
def build_island_mesh():
    mesh = MeshPart("island", atlas_id=0)
    z_steps = [2.0, 10.0, 18.0, 26.0, 38.0, 52.0, 68.0, 86.0, 104.0, 120.0, 136.0]
    kerb_off = ROAD_HALF_W + 0.55

    # Tapered deeper monsoon green grass surface (crowned gently, bordered by damp soil/moss at portal end)
    for i in range(len(z_steps) - 1):
        z0, z1 = z_steps[i], z_steps[i + 1]
        lx0 = carriageway_center_x(-1.0, z0) + kerb_off
        rx0 = carriageway_center_x(+1.0, z0) - kerb_off
        lx1 = carriageway_center_x(-1.0, z1) + kerb_off
        rx1 = carriageway_center_x(+1.0, z1) - kerb_off
        mx0, mx1 = (lx0 + rx0) * 0.5, (lx1 + rx1) * 0.5

        y_edge = ROAD_Y + 0.24
        y_mid0 = y_edge + 0.42 + 0.22 * smoothstep((z0 - 16.0) / 80.0)
        y_mid1 = y_edge + 0.42 + 0.22 * smoothstep((z1 - 16.0) / 80.0)

        # Damp soil/moss transition directly near rock face (Z=2..10m), monsoon grass further down
        tc, tr = (1, 1) if z0 < 10.0 else (2, 1)
        mesh.add_quad(
            (lx0, y_edge, z0), (mx0, y_mid0, z0),
            (mx1, y_mid1, z1), (lx1, y_edge, z1),
            tile_uv(tc, tr, 0.04, 0.04), tile_uv(tc, tr, 0.52, 0.04),
            tile_uv(tc, tr, 0.52, 0.96), tile_uv(tc, tr, 0.04, 0.96),
            (0.76, 0.96, 0.96, 0.76),
        )
        mesh.add_quad(
            (mx0, y_mid0, z0), (rx0, y_edge, z0),
            (rx1, y_edge, z1), (mx1, y_mid1, z1),
            tile_uv(tc, tr, 0.48, 0.04), tile_uv(tc, tr, 0.96, 0.04),
            tile_uv(tc, tr, 0.96, 0.96), tile_uv(tc, tr, 0.48, 0.96),
            (0.96, 0.76, 0.76, 0.96),
        )

    # Short Guardrail / Parapet segment along the curved island edges (Z = 24..72m)
    for gz0, gz1 in ((24.0, 38.0), (38.0, 52.0), (52.0, 68.0)):
        for s_edge in (-1.0, 1.0):
            if s_edge < 0:
                x0 = carriageway_center_x(-1.0, gz0) + kerb_off + 0.35
                x1 = carriageway_center_x(-1.0, gz1) + kerb_off + 0.35
            else:
                x0 = carriageway_center_x(+1.0, gz0) - kerb_off - 0.35
                x1 = carriageway_center_x(+1.0, gz1) - kerb_off - 0.35
            mesh.add_quad(
                (x0, 0.58, gz0), (x1, 0.58, gz1),
                (x1, 0.96, gz1), (x0, 0.96, gz0),
                tile_uv(2, 2, 0.04, 0.96), tile_uv(2, 2, 0.96, 0.96),
                tile_uv(2, 2, 0.96, 0.58), tile_uv(2, 2, 0.04, 0.58),
                (0.84, 0.84, 0.96, 0.96),
            )
            # Support posts
            mesh.add_box(x0 - 0.07, 0.25, gz0 - 0.07, x0 + 0.07, 0.96, gz0 + 0.07, 2, 2,
                         u0=0.1, v0=0.6, u1=0.3, v1=0.9, skip_bottom=True)

    # Low Monsoon Shrubs & Tall Grass Clumps scattered naturally on the island (clear of control building!)
    def add_shrub_clump(sx, sy, sz, rad, h, col_idx, seed):
        tc, tr, u_off = [(0, 3, 0.0), (1, 3, 0.0), (2, 3, 0.0), (3, 3, 0.0), (3, 3, 0.5)][col_idx]
        u_span = 0.45 if tc == 3 else 0.92
        segs = 5
        apex = (sx + (hash2(seed, 1, 7) - 0.5) * rad * 0.35, sy + h, sz + (hash2(seed, 2, 7) - 0.5) * rad * 0.35)
        ring = []
        for k in range(segs):
            ang = 2.0 * math.pi * k / segs + hash2(seed, k, 9) * 0.4
            rr = rad * (0.72 + 0.42 * hash2(seed, k, 13))
            ring.append((sx + math.cos(ang) * rr, sy + h * 0.28, sz + math.sin(ang) * rr))
        for k in range(segs):
            p0, p1 = ring[k], ring[(k + 1) % segs]
            mesh.add_tri(
                p0, p1, apex,
                tile_uv(tc, tr, u_off + 0.04, 0.94),
                tile_uv(tc, tr, u_off + u_span, 0.94),
                tile_uv(tc, tr, u_off + u_span * 0.5, 0.06),
                (0.74, 0.74, 0.98),
            )

    shrub_coords = [
        (-8.2, 22.0, 1.35, 1.15, 1), (8.4, 24.5, 1.25, 1.05, 2),
        (-5.5, 31.0, 1.55, 1.30, 0), (4.8, 35.0, 1.40, 1.15, 3),
        (-1.2, 44.0, 1.85, 1.55, 1), (7.2, 49.0, 1.30, 1.05, 4),
        (-8.8, 56.0, 1.50, 1.25, 2), (2.4, 62.0, 1.75, 1.45, 0),
        (-4.6, 74.0, 1.65, 1.35, 3), (9.0, 78.0, 1.45, 1.20, 1),
        (0.8, 92.0, 1.90, 1.60, 2), (-9.4, 98.0, 1.55, 1.25, 4),
        (6.4, 110.0, 1.80, 1.45, 1), (-3.2, 118.0, 1.60, 1.30, 0),
    ]
    for idx, (sx, sz, rad, h, ci) in enumerate(shrub_coords):
        add_shrub_clump(sx, 0.55, sz, rad, h, ci, 300 + idx)

    # Tall grass tufts (crossed low-poly blades, opaque)
    for idx in range(18):
        gz = 18.0 + idx * 6.2
        lx = carriageway_center_x(-1.0, gz) + kerb_off + 1.5
        rx = carriageway_center_x(+1.0, gz) - kerb_off - 1.5
        gx = lerp(lx, rx, hash2(idx, 5, 404))
        # Avoid control building pad (Z = 6..19, X = -5.5..+7.5)
        if gz < 20.0 and -6.0 < gx < 8.0:
            continue
        th = 0.65 + 0.45 * hash2(idx, 9, 404)
        tw = 0.42
        mesh.add_tri(
            (gx - tw, 0.55, gz), (gx + tw, 0.55, gz), (gx, 0.55 + th, gz + 0.12),
            tile_uv(3, 3, 0.54, 0.94), tile_uv(3, 3, 0.96, 0.94), tile_uv(3, 3, 0.75, 0.08),
            (0.72, 0.72, 0.96),
        )
        mesh.add_tri(
            (gx, 0.55, gz - tw), (gx, 0.55, gz + tw), (gx + 0.10, 0.55 + th, gz),
            tile_uv(2, 3, 0.06, 0.94), tile_uv(2, 3, 0.94, 0.94), tile_uv(2, 3, 0.50, 0.08),
            (0.72, 0.72, 0.96),
        )

    return mesh


# =============================================================================
# 5. CONTROL BUILDING MESH (BLUE CORRUGATED ROOF, RED-ORANGE WALLS, WHITE CANOPY, PAVED FOOTPATH)
# =============================================================================
def build_building_mesh():
    mesh = MeshPart("building", atlas_id=0)
    # Centered near portals on the island forecourt (strictly >10m clear of both 12m carriageways!)
    # X = -3.8 .. +3.8 (7.6m wide), Z = 7.2 .. 13.0 (5.8m deep)
    bx0, bx1 = -3.8, 3.8
    bz0, bz1 = 7.2, 13.0
    base_y = 0.55
    wall_h = 3.55
    eave_y = base_y + wall_h
    ridge_y = eave_y + 1.35

    # A. Paved Concrete Patch & Footpath around the Base
    mesh.add_box(
        bx0 - 1.6, 0.30, bz0 - 1.2,
        bx1 + 3.8, base_y + 0.02, bz1 + 2.2,
        1, 2, u0=0.52, v0=0.04, u1=0.98, v1=0.96,
        ao_bot=0.72, ao_top=0.94, skip_bottom=True,
    )
    # Narrow paved footpath strip leading forward toward island nose
    mesh.add_box(
        -1.1, 0.36, bz1 + 2.2,
        1.1, base_y + 0.01, bz1 + 6.8,
        1, 2, u0=0.54, v0=0.04, u1=0.96, v1=0.96,
        ao_bot=0.74, ao_top=0.92, skip_bottom=True,
    )

    # B. Red-Orange Plastered Main Walls
    mesh.add_box(
        bx0, base_y, bz0, bx1, eave_y, bz1,
        3, 2, u0=0.53, v0=0.04, u1=0.97, v1=0.47,
        ao_bot=0.72, ao_top=0.88, skip_bottom=True, skip_top=True,
    )

    # Front & side shuttered windows + entry door
    for wx in (-2.0, 1.6):
        mesh.add_quad(
            (wx - 0.65, base_y + 1.15, bz1 + 0.05), (wx + 0.65, base_y + 1.15, bz1 + 0.05),
            (wx + 0.65, base_y + 2.35, bz1 + 0.05), (wx - 0.65, base_y + 2.35, bz1 + 0.05),
            tile_uv(3, 2, 0.54, 0.96), tile_uv(3, 2, 0.96, 0.96),
            tile_uv(3, 2, 0.96, 0.54), tile_uv(3, 2, 0.54, 0.54),
            (0.86, 0.86, 0.92, 0.92),
        )
    # Entry door
    mesh.add_quad(
        (-0.55, base_y + 0.05, bz1 + 0.05), (0.55, base_y + 0.05, bz1 + 0.05),
        (0.55, base_y + 2.30, bz1 + 0.05), (-0.55, base_y + 2.30, bz1 + 0.05),
        tile_uv(3, 2, 0.54, 0.96), tile_uv(3, 2, 0.96, 0.96),
        tile_uv(3, 2, 0.96, 0.54), tile_uv(3, 2, 0.54, 0.54),
        (0.76, 0.76, 0.90, 0.90),
    )

    # C. Bright Blue Corrugated Pitched Roof (overhanging eaves)
    rx0, rx1 = bx0 - 0.55, bx1 + 0.55
    rz0, rz1 = bz0 - 0.55, bz1 + 0.55
    rmz = (rz0 + rz1) * 0.5
    # Front roof slope
    mesh.add_quad(
        (rx0, eave_y - 0.05, rz1), (rx1, eave_y - 0.05, rz1),
        (rx1, ridge_y, rmz), (rx0, ridge_y, rmz),
        tile_uv(3, 2, 0.03, 0.47), tile_uv(3, 2, 0.47, 0.47),
        tile_uv(3, 2, 0.47, 0.03), tile_uv(3, 2, 0.03, 0.03),
        (0.92, 0.92, 1.0, 1.0),
    )
    # Rear roof slope
    mesh.add_quad(
        (rx1, eave_y - 0.05, rz0), (rx0, eave_y - 0.05, rz0),
        (rx0, ridge_y, rmz), (rx1, ridge_y, rmz),
        tile_uv(3, 2, 0.03, 0.47), tile_uv(3, 2, 0.47, 0.47),
        tile_uv(3, 2, 0.47, 0.03), tile_uv(3, 2, 0.03, 0.03),
        (0.86, 0.86, 0.98, 0.98),
    )
    # Gable triangles
    mesh.add_tri(
        (bx0, eave_y, bz0), (bx0, eave_y, bz1), (bx0, ridge_y - 0.05, rmz),
        tile_uv(3, 2, 0.54, 0.46), tile_uv(3, 2, 0.96, 0.46), tile_uv(3, 2, 0.75, 0.06),
        (0.84, 0.84, 0.92),
    )
    mesh.add_tri(
        (bx1, eave_y, bz1), (bx1, eave_y, bz0), (bx1, ridge_y - 0.05, rmz),
        tile_uv(3, 2, 0.54, 0.46), tile_uv(3, 2, 0.96, 0.46), tile_uv(3, 2, 0.75, 0.06),
        (0.84, 0.84, 0.92),
    )

    # D. Small Attached White Canopy on East (+X) Side with Support Posts
    cx0, cx1 = bx1, bx1 + 2.85
    cz0, cz1 = bz0 + 0.4, bz1 - 0.4
    can_y0 = base_y + 2.55
    can_y1 = base_y + 2.95
    mesh.add_quad(
        (cx0, can_y1, cz1), (cx1, can_y0, cz1),
        (cx1, can_y0, cz0), (cx0, can_y1, cz0),
        tile_uv(3, 2, 0.04, 0.96), tile_uv(3, 2, 0.46, 0.96),
        tile_uv(3, 2, 0.46, 0.54), tile_uv(3, 2, 0.04, 0.54),
        (0.98, 0.94, 0.94, 0.98),
    )
    # Underside of white canopy
    mesh.add_quad(
        (cx0, can_y1 - 0.08, cz0), (cx1, can_y0 - 0.08, cz0),
        (cx1, can_y0 - 0.08, cz1), (cx0, can_y1 - 0.08, cz1),
        tile_uv(3, 2, 0.04, 0.96), tile_uv(3, 2, 0.46, 0.96),
        tile_uv(3, 2, 0.46, 0.54), tile_uv(3, 2, 0.04, 0.54),
        (0.76, 0.78, 0.78, 0.76),
    )
    for pz in (cz0 + 0.18, cz1 - 0.18):
        mesh.add_box(cx1 - 0.18, base_y, pz - 0.09, cx1 - 0.02, can_y0, pz + 0.09,
                     3, 2, u0=0.08, v0=0.60, u1=0.40, v1=0.90, skip_bottom=True)

    return mesh


# =============================================================================
# 6. STEEP JAGGED ROCK CLIFF & RAGGED FORESTED RIDGE (`rock_and_hill` mesh)
# =============================================================================
def hill_surface_height(x, z):
    """
    Analytical ragged Western Ghats cliff & hill surface (returns height Y >= 0).
    - Steep near-vertical cliff rises 25-35m above the 13m portals (Y = 38..48m) right behind Z=0.
    - Ragged asymmetric craggy ridge line above the cliff (NO smooth rounded domes, NO terraced stripes!).
    - Flanking steep rocky valley walls stay strictly outside both curved 3-lane roads.
    """
    # Ragged multi-frequency ridge line crest height across X
    ridge_jag = (
        6.8 * math.sin(x * 0.075 + 0.6)
        + 4.5 * math.cos(x * 0.165 - 1.1)
        + 3.2 * math.sin(x * 0.31 + 2.3)
        + (fbm2(x * 0.055, z * 0.045, 3, 211) - 0.5) * 14.0
    )

    if z <= 0.0:
        # Behind portal line: steep cliff rises sharply from ~38m at cliff brow to ragged 52-62m ridge!
        back = -z
        # Main hill height over tunnels
        base_crest = 43.0 + clamp(back / 28.0, 0.0, 1.0) * 14.0 + ridge_jag
        # Taper gently only far outside ±58m
        side_fall = clamp(1.0 - max(0.0, abs(x) - 56.0) / 38.0, 0.25, 1.0)
        return max(18.0, base_crest * side_fall)
    else:
        # Valley side slopes flanking the approach roads (strictly outside driving lanes!)
        # Distance outside outer carriageway edges
        lx_road_outer = carriageway_center_x(-1.0, z) - ROAD_HALF_W - 4.2
        rx_road_outer = carriageway_center_x(+1.0, z) + ROAD_HALF_W + 9.5
        if x < lx_road_outer:
            d = lx_road_outer - x
            # Steep forested rock valley wall on left
            steep = (d ** 0.88) * 1.15
            fade_z = clamp(1.0 - z / 155.0, 0.22, 1.0)
            crag = (fbm2(x * 0.08, z * 0.07, 3, 223) - 0.45) * 6.5
            return max(0.3, (steep * fade_z + crag) * clamp(d / 4.5, 0.0, 1.0))
        elif x > rx_road_outer:
            d = x - rx_road_outer
            # Steep forested slope rising above the rough laterite cut bank on right
            steep = 5.2 + (d ** 0.86) * 1.08
            fade_z = clamp(1.0 - z / 160.0, 0.26, 1.0)
            crag = (fbm2(x * 0.08, z * 0.07, 3, 229) - 0.45) * 6.2
            return max(0.5, steep * fade_z + crag)
        return 0.0


def build_rock_and_hill_mesh():
    mesh = MeshPart("rock_and_hill", atlas_id=0)
    tree_anchors = []  # (x, y, z, shade_bias, scale_mult)

    def add_jagged_cliff_grid(x_vals, y_vals, z_base_fn, tile_picker_fn, ao_fn, seed_base):
        """Builds a fractured angular rock cliff face with overhangs, cracks, and ledges."""
        nx = len(x_vals)
        ny = len(y_vals)
        pts = [[None] * nx for _ in range(ny)]
        for iy in range(ny):
            for ix in range(nx):
                xv = x_vals[ix]
                yv = y_vals[iy] if callable(y_vals[iy]) else y_vals[iy]
                if callable(yv):
                    yv = yv(xv)
                zv = z_base_fn(xv, yv, ix, iy)
                # Sharp fractured angular rock displacement (NO smooth curves)
                if 0 < ix < nx - 1 and 0 < iy < ny - 1:
                    jx = (hash2(ix, iy, seed_base) - 0.5) * 1.35
                    jy = (hash2(ix, iy, seed_base + 7) - 0.5) * 1.15
                    jz = (hash2(ix, iy, seed_base + 19) - 0.5) * 2.65
                    # Occasional protruding ledge / overhang
                    if hash2(ix, iy, seed_base + 31) > 0.74:
                        jz += 1.65
                    xv += jx
                    yv = max(0.0, yv + jy)
                    zv += jz
                pts[iy][ix] = (xv, yv, zv)

        for iy in range(ny - 1):
            for ix in range(nx - 1):
                p00 = pts[iy][ix]
                p10 = pts[iy][ix + 1]
                p11 = pts[iy + 1][ix + 1]
                p01 = pts[iy + 1][ix]
                tc, tr = tile_picker_fn(ix, iy, p00, p11)
                # Irregular varied UV cropping per facet so rock NEVER tiles like cobblestone!
                h_u = hash2(ix, iy, seed_base + 51) * 0.35
                h_v = hash2(ix, iy, seed_base + 61) * 0.35
                rot = (ix + iy) & 1
                if rot == 0:
                    uv00 = tile_uv(tc, tr, h_u, 0.96 - h_v)
                    uv10 = tile_uv(tc, tr, h_u + 0.60, 0.96 - h_v)
                    uv11 = tile_uv(tc, tr, h_u + 0.60, 0.36 - h_v)
                    uv01 = tile_uv(tc, tr, h_u, 0.36 - h_v)
                else:
                    uv00 = tile_uv(tc, tr, h_u + 0.58, 0.94 - h_v)
                    uv10 = tile_uv(tc, tr, h_u + 0.04, 0.88 - h_v)
                    uv11 = tile_uv(tc, tr, h_u + 0.08, 0.32 - h_v)
                    uv01 = tile_uv(tc, tr, h_u + 0.62, 0.38 - h_v)

                a00 = ao_fn(p00, ix, iy)
                a10 = ao_fn(p10, ix + 1, iy)
                a11 = ao_fn(p11, ix + 1, iy + 1)
                a01 = ao_fn(p01, ix, iy + 1)
                # Split diagonally alternating to enhance jagged angular rock facets
                if ((ix + iy) & 1) == 0:
                    mesh.add_tri(p00, p10, p11, uv00, uv10, uv11, (a00, a10, a11))
                    mesh.add_tri(p00, p11, p01, uv00, uv11, uv01, (a00, a11, a01))
                else:
                    mesh.add_tri(p00, p10, p01, uv00, uv10, uv01, (a00, a10, a01))
                    mesh.add_tri(p10, p11, p01, uv10, uv11, uv01, (a10, a11, a01))

    # A. Central Darker Shaded Jagged Rock Cliff Connecting the Two Portals (X = -13.0 .. +13.0, Y = 0 .. 38m)
    #    Directly connects the portals with shaded overhangs, moss streaks & crevices!
    cx_vals = [-13.0, -9.8, -6.5, -3.2, 0.0, 3.2, 6.5, 9.8, 13.0]
    cy_vals = [0.0, 2.2, 5.5, 9.5, 13.5, 18.5, 24.5, 31.0, 38.5]

    def central_z(x, y, ix, iy):
        # Slightly proud central rock spur jutting forward between portals (+2.2m at base, near-vertical cliff!)
        spur = 2.6 * math.cos((x / 13.0) * math.pi * 0.5)
        slope_back = -0.14 * y
        return spur + slope_back

    def central_tile(ix, iy, p00, p11):
        if iy == 0:
            return (1, 1)  # Damp soil/moss cliff base
        if iy >= 6 and hash2(ix, iy, 1201) > 0.35:
            return (3, 0)  # Mossy cliff top ledges
        if hash2(ix, iy, 1207) > 0.55:
            return (3, 0)  # Green moss streaks on shaded rock
        return (0, 1)      # Darker shaded basalt rock between portals!

    def central_ao(p, ix, iy):
        # Strong baked AO near ground base & portal edges (crevices)
        edge_d = min(abs(p[0] + 13.0), abs(p[0] - 13.0))
        edge_ao = lerp(0.56, 0.86, clamp(edge_d / 3.5, 0.0, 1.0))
        base_ao = lerp(0.54, 0.88, clamp(p[1] / 6.0, 0.0, 1.0))
        crev = 0.84 + 0.16 * hash2(ix, iy, 1213)
        return clamp(min(edge_ao, base_ao) * crev, 0.44, 0.92)

    add_jagged_cliff_grid(cx_vals, cy_vals, central_z, central_tile, central_ao, 1200)

    # B. Steep Near-Vertical Upper Cliff Directly Above Both Portals (X = -74 .. +74, Y = 12.6 .. 43m+)
    #    Rises 25-35m ABOVE the 13m portals!
    ux_vals = [-74.0, -64.0, -54.0, -44.0, -34.0, -28.0, -22.0, -16.0, -12.5,
               -6.0, 0.0, 6.0, 12.5, 16.0, 22.0, 28.0, 34.0, 44.0, 54.0, 64.0, 74.0]
    u_fracs = [0.0, 0.18, 0.36, 0.56, 0.78, 1.0]
    # Build upper cliff above portal brow (from Y=12.2m to cliff brow Y=38..48m)
    nx = len(ux_vals)
    ny = len(u_fracs)
    upts = [[None] * nx for _ in range(ny)]
    for iy, f in enumerate(u_fracs):
        for ix, xv in enumerate(ux_vals):
            # Bottom starts cleanly behind portal roof caps (12.2m above portals, tapering down outside portals)
            if abs(xv) <= 32.0:
                y_bot = 12.0
            else:
                y_bot = lerp(12.0, 0.0, clamp((abs(xv) - 32.0) / 14.0, 0.0, 1.0))
            # Top of steep near-vertical cliff (25-35m above the 13m portals -> Y=38..48m!)
            brow_jag = 4.2 * math.sin(xv * 0.11) + 3.0 * math.cos(xv * 0.23 + 0.7) + (hash2(ix, 9, 1301) - 0.5) * 4.5
            side_tap = clamp(1.0 - max(0.0, abs(xv) - 48.0) / 42.0, 0.42, 1.0)
            y_top = max(18.0, (42.0 + brow_jag) * side_tap)
            yv = lerp(y_bot, y_top, f)
            # Near-vertical cliff angling gently back into mountain (-0.22 * height) + jagged overhangs
            zv = -0.8 - (yv - y_bot) * 0.24
            if abs(xv) > 32.0:
                # Wrap slightly forward around the portal flanks to hug the valley entrance
                zv += clamp((abs(xv) - 32.0) / 22.0, 0.0, 1.0) * 8.5 * (1.0 - f * 0.55)
            if 0 < ix < nx - 1 and 0 < iy < ny - 1:
                zv += (hash2(ix, iy, 1317) - 0.5) * 3.4
                yv += (hash2(ix, iy, 1321) - 0.5) * 1.4
                if hash2(ix, iy, 1327) > 0.72:
                    zv += 2.1  # Sharp protruding rock ledge/overhang
            upts[iy][ix] = (xv, yv, zv)

    for iy in range(ny - 1):
        for ix in range(nx - 1):
            p00, p10 = upts[iy][ix], upts[iy][ix + 1]
            p11, p01 = upts[iy + 1][ix + 1], upts[iy + 1][ix]
            # Pick varied irregular rock & mossy rock tiles (never flat single-color!)
            h = hash2(ix, iy, 1333)
            if iy == ny - 2 and h > 0.25:
                tc, tr = (3, 0)  # Heavy moss/vegetation clinging near cliff top
            elif h > 0.52:
                tc, tr = (3, 0)  # Moss streaks on rock face
            elif abs(p00[0]) < 14.0 and iy < 3:
                tc, tr = (0, 1)  # Shaded rock between portals
            else:
                tc, tr = (2, 0)  # Fractured jagged granite rock

            hu = hash2(ix, iy, 1341) * 0.35
            hv = hash2(ix, iy, 1347) * 0.35
            uv00 = tile_uv(tc, tr, hu, 0.95 - hv)
            uv10 = tile_uv(tc, tr, hu + 0.60, 0.95 - hv)
            uv11 = tile_uv(tc, tr, hu + 0.60, 0.35 - hv)
            uv01 = tile_uv(tc, tr, hu, 0.35 - hv)

            a0 = 0.66 if iy == 0 else (0.78 + 0.16 * hash2(ix, iy, 1351))
            a1 = 0.78 + 0.18 * hash2(ix, iy + 1, 1351)
            mesh.add_tri(p00, p10, p11, uv00, uv10, uv11, (a0, a0, a1))
            mesh.add_tri(p00, p11, p01, uv00, uv11, uv01, (a0, a1, a1))

            # Record rock-ledge shrub/tree anchor points on upper ledges
            if iy >= ny - 2 and hash2(ix, iy, 1361) > 0.25:
                mx = (p01[0] + p11[0]) * 0.5
                my = (p01[1] + p11[1]) * 0.5 - 0.6
                mz = (p01[2] + p11[2]) * 0.5
                tree_anchors.append((mx, my, mz, 0, 1.0))

    # C. Outer Lower Rock Flanks Right Next to Left & Right Portals (X = -74..-31m and +31..+74m, Y = 0..13m)
    for side in (-1.0, 1.0):
        fx = [side * d for d in (31.0, 35.5, 41.5, 48.5, 57.0, 66.0, 74.0)]
        if side < 0:
            fx = list(reversed(fx))
        fy = [0.0, 3.5, 7.5, 12.2]
        def flank_z(x, y, ix, iy):
            out_d = max(0.0, abs(x) - 31.0)
            return -0.5 + clamp(out_d / 22.0, 0.0, 1.0) * 8.5 - y * 0.14
        def flank_tile(ix, iy, p00, p11):
            if iy == 0:
                return (1, 1)  # Damp soil/moss cliff base
            return (3, 0) if hash2(ix, iy, 1411) > 0.45 else (2, 0)
        def flank_ao(p, ix, iy):
            return clamp(lerp(0.58, 0.90, clamp(p[1] / 5.0, 0.0, 1.0)), 0.52, 0.92)
        add_jagged_cliff_grid(fx, fy, flank_z, flank_tile, flank_ao, 1400 if side < 0 else 1450)

    # D. Steep Forested Upper Slope & Ragged Uneven Ridge Line behind the Cliff (Z = brow .. -52m)
    rz_fracs = [0.0, 0.30, 0.62, 1.0]
    rpts = [[None] * nx for _ in range(len(rz_fracs))]
    for iz, rf in enumerate(rz_fracs):
        for ix, xv in enumerate(ux_vals):
            bx, by, bz = upts[ny - 1][ix]
            if iz == 0:
                rpts[iz][ix] = (bx, by, bz)
            else:
                zv = bz - rf * 44.0
                # Ragged uneven crest rising steeply to asymmetric Western Ghats peaks (NO rounded dome!)
                peak_jag = (
                    8.5 * math.sin(xv * 0.068 + 0.5)
                    + 5.4 * math.cos(xv * 0.145 - 0.8)
                    + 3.6 * math.sin(xv * 0.29 + 1.7)
                    + (hash2(ix, iz, 1501) - 0.5) * 6.0
                )
                side_tap = clamp(1.0 - max(0.0, abs(xv) - 46.0) / 44.0, 0.38, 1.0)
                if iz == 1:
                    yv = by + (8.5 + peak_jag * 0.45) * side_tap
                elif iz == 2:
                    yv = by + (15.5 + peak_jag * 0.85) * side_tap
                else:
                    # Drop behind ragged skyline ridge so silhouette stays crisp & jagged
                    yv = max(16.0, by + (6.0 + peak_jag * 0.45) * side_tap)
                rpts[iz][ix] = (xv, yv, zv)

    for iz in range(len(rz_fracs) - 1):
        for ix in range(nx - 1):
            p00, p10 = rpts[iz][ix], rpts[iz][ix + 1]
            p11, p01 = rpts[iz + 1][ix + 1], rpts[iz + 1][ix]
            tc, tr = (2, 1) if hash2(ix, iz, 1521) > 0.25 else (3, 0)
            mesh.add_quad(
                p00, p10, p11, p01,
                tile_uv(tc, tr, 0.05, 0.95), tile_uv(tc, tr, 0.95, 0.95),
                tile_uv(tc, tr, 0.95, 0.05), tile_uv(tc, tr, 0.05, 0.05),
                (0.84, 0.84, 0.94, 0.94),
            )
            # Dense forest canopy anchors all across the steep upper slope & ragged ridge
            if iz < 2:
                for sub in range(2):
                    tx = lerp(p00[0], p11[0], 0.25 + 0.5 * hash2(ix * 3 + sub, iz, 1531))
                    tz = lerp(p00[2], p11[2], 0.25 + 0.5 * hash2(ix * 3 + sub, iz, 1537))
                    ty = lerp(p00[1], p11[1], 0.5) - 0.5
                    # Higher emergent scale near ridge crest!
                    em_mult = 1.45 if (iz == 1 and hash2(ix, sub, 1543) > 0.58) else 1.05
                    tree_anchors.append((tx, ty, tz, 2 if iz == 1 else 1, em_mult))

    # E. Steep Flanking Forested Valley Slopes (Left & Right of the approach roads, Z = 4 .. 122m)
    #    Strictly clear of all 3-lane driving lanes, gravel shoulder & laterite cut bank!
    vz_vals = [4.0, 18.0, 34.0, 52.0, 72.0, 94.0, 118.0]
    for side in (-1.0, 1.0):
        tiers = [0.0, 8.0, 20.0, 36.0]
        vpts = [[None] * len(tiers) for _ in range(len(vz_vals))]
        for iz, zv in enumerate(vz_vals):
            edge_x = carriageway_center_x(side, zv) + side * (ROAD_HALF_W + (6.2 if side < 0 else 10.5))
            for it, td in enumerate(tiers):
                xv = edge_x + side * td
                if it == 0:
                    yv = 0.55 if side < 0 else (5.6 + 1.5 * hash2(iz, it, 1601))
                else:
                    fade = clamp(1.0 - zv / 145.0, 0.28, 1.0)
                    jag = (fbm2(xv * 0.07, zv * 0.06, 3, 1611) - 0.42) * 7.5
                    yv = max(1.0, (4.0 if side > 0 else 0.5) + td * 0.72 * fade + jag)
                vpts[iz][it] = (xv, yv, zv)

        for iz in range(len(vz_vals) - 1):
            for it in range(len(tiers) - 1):
                p00, p01 = vpts[iz][it], vpts[iz][it + 1]
                p11, p10 = vpts[iz + 1][it + 1], vpts[iz + 1][it]
                # Rock outcrops near portals, deeper monsoon grass/moss along valley slope
                if iz <= 1 and it == 0 and side < 0:
                    tc, tr = (3, 0)
                elif it == 0 and side < 0:
                    tc, tr = (1, 1)
                else:
                    tc, tr = (2, 1)
                if side < 0:
                    mesh.add_quad(
                        p01, p00, p10, p11,
                        tile_uv(tc, tr, 0.05, 0.05), tile_uv(tc, tr, 0.95, 0.05),
                        tile_uv(tc, tr, 0.95, 0.95), tile_uv(tc, tr, 0.05, 0.95),
                        (0.88, 0.74, 0.74, 0.88),
                    )
                else:
                    mesh.add_quad(
                        p00, p01, p11, p10,
                        tile_uv(tc, tr, 0.05, 0.05), tile_uv(tc, tr, 0.95, 0.05),
                        tile_uv(tc, tr, 0.95, 0.95), tile_uv(tc, tr, 0.05, 0.95),
                        (0.76, 0.88, 0.88, 0.76),
                    )
                # Populate dense forested valley slopes with trees (strictly outside roads!)
                if it >= 1 or (side > 0 and it == 0 and iz >= 1):
                    tx = (p00[0] + p11[0]) * 0.5
                    ty = (p00[1] + p11[1]) * 0.5 - 0.5
                    tz = (p00[2] + p11[2]) * 0.5
                    tree_anchors.append((tx, ty, tz, 1 if it == 1 else 2, 1.15 if it == 2 else 0.95))

    return mesh, tree_anchors


# =============================================================================
# 7. DENSE OVERLAPPING MULTI-CLUMP MONSOON FOREST (`trees` mesh — ZERO COLLISION!)
# =============================================================================
def build_trees_mesh(tree_anchors):
    """
    Dense Western Ghats forest built from many overlapping irregular low-poly foliage clumps:
      - NOT single round blobs (each cluster has 2-3 asymmetric overlapping faceted crowns)
      - Strong height variation with tall emergent trees rising above canopy
      - NO isolated bare trunks
      - 5 greens from dark shadow green (near cliff base & crevices) to yellow-green crown tips
    """
    mesh = MeshPart("trees", atlas_id=0)

    def pick_shade_uv(shade_idx):
        # 0: dark shadow green, 1: deep rainforest, 2: mid monsoon, 3: olive-moss, 4: bright yellow-green
        if shade_idx == 0:
            return (0, 3, 0.04, 0.96)
        elif shade_idx == 1:
            return (1, 3, 0.04, 0.96)
        elif shade_idx == 2:
            return (2, 3, 0.04, 0.96)
        elif shade_idx == 3:
            return (3, 3, 0.03, 0.47)
        else:
            return (3, 3, 0.53, 0.97)

    def add_faceted_canopy_lobe(cx, cy, cz, rx, ry, rz, shade_idx, seed, ao_base=0.62):
        """Irregular jagged 5-sided low-poly foliage crown (10 tris per lobe, organic silhouette)."""
        tc, tr, u0, u1 = pick_shade_uv(shade_idx)
        segs = 5
        top_pt = (
            cx + (hash2(seed, 1, 91) - 0.5) * rx * 0.45,
            cy + ry,
            cz + (hash2(seed, 2, 91) - 0.5) * rz * 0.45,
        )
        bot_pt = (cx, cy - ry * 0.25, cz)
        ring = []
        for k in range(segs):
            ang = 2.0 * math.pi * k / segs + hash2(seed, k, 97) * 0.48
            ir = 0.72 + 0.52 * hash2(seed, k, 103)
            iy = (hash2(seed, k, 109) - 0.5) * ry * 0.35
            ring.append((cx + math.cos(ang) * rx * ir, cy + ry * 0.28 + iy, cz + math.sin(ang) * rz * ir))

        for k in range(segs):
            p0 = ring[k]
            p1 = ring[(k + 1) % segs]
            # Upper sunlit crown facet
            mesh.add_tri(
                p0, p1, top_pt,
                tile_uv(tc, tr, u0, 0.94),
                tile_uv(tc, tr, u1, 0.94),
                tile_uv(tc, tr, (u0 + u1) * 0.5, 0.06),
                (ao_base + 0.14, ao_base + 0.14, 1.0),
            )
            # Lower shadowed underside facet (gives deep canopy volume, hides any gaps)
            mesh.add_tri(
                p1, p0, bot_pt,
                tile_uv(tc, tr, u1, 0.94),
                tile_uv(tc, tr, u0, 0.94),
                tile_uv(tc, tr, (u0 + u1) * 0.5, 0.55),
                (ao_base + 0.08, ao_base + 0.08, ao_base * 0.78),
            )

    # Sort & cap/enrich anchors for ~4,000 tris of dense multi-clump canopy
    for idx, (ax, ay, az, shade_bias, scale_mult) in enumerate(tree_anchors):
        seed = 2000 + idx * 17
        h_size = hash2(idx, 3, 2101)
        is_emergent = (scale_mult > 1.25) or (h_size > 0.76 and ay > 26.0)

        base_r = (3.4 + h_size * 2.4) * scale_mult
        base_h = (4.8 + hash2(idx, 7, 2101) * 3.8) * scale_mult

        # Darker shadow greens near cliff base & lower crevices; brighter olive/yellow-green on upper crowns
        if ay < 14.0 or shade_bias == 0:
            s_main = 0 if hash2(idx, 11, 2101) < 0.55 else 1
            s_top = 1 if hash2(idx, 13, 2101) < 0.6 else 2
        elif is_emergent:
            s_main = 2 if hash2(idx, 11, 2101) < 0.5 else 3
            s_top = 4 if hash2(idx, 13, 2101) > 0.42 else 3
        else:
            s_main = 1 if hash2(idx, 11, 2101) < 0.55 else 2
            s_top = 2 if hash2(idx, 13, 2101) < 0.5 else 3

        # 1. Primary lower-mid irregular overlapping clump (no bare trunk!)
        add_faceted_canopy_lobe(ax, ay, az, base_r, base_h, base_r * 0.92, s_main, seed, ao_base=0.58)

        # 2. Secondary offset shoulder clump (breaks any spherical symmetry!)
        ang2 = hash2(idx, 19, 2101) * math.pi * 2.0
        off2 = base_r * 0.52
        add_faceted_canopy_lobe(
            ax + math.cos(ang2) * off2,
            ay + base_h * 0.24,
            az + math.sin(ang2) * off2,
            base_r * 0.78,
            base_h * 0.82,
            base_r * 0.74,
            s_top,
            seed + 5,
            ao_base=0.66,
        )

        # 3. Tall emergent crown rising dramatically above the surrounding canopy!
        if is_emergent:
            add_faceted_canopy_lobe(
                ax + (hash2(idx, 23, 2101) - 0.5) * 1.8,
                ay + base_h * 0.72,
                az + (hash2(idx, 29, 2101) - 0.5) * 1.8,
                base_r * 0.68,
                base_h * 0.92,
                base_r * 0.64,
                4 if hash2(idx, 31, 2101) > 0.35 else 3,
                seed + 11,
                ao_base=0.76,
            )

    # Extra dark shadow-green cliff-base & portal-crevice clinging foliage clumps
    clinging_pts = [
        (-11.5, 13.5, 0.2, 2.4, 2.2), (11.5, 13.5, 0.2, 2.4, 2.2),
        (0.0, 16.0, 1.2, 3.2, 2.8), (-6.0, 21.5, -0.5, 2.8, 2.6), (6.0, 22.0, -0.5, 2.8, 2.6),
        (-33.5, 12.0, 1.5, 3.4, 3.2), (33.5, 12.0, 1.5, 3.4, 3.2),
        (-42.0, 16.5, 4.0, 3.8, 3.8), (42.0, 16.5, 4.0, 3.8, 3.8),
        (-22.0, 13.4, -1.2, 3.0, 2.6), (22.0, 13.4, -1.2, 3.0, 2.6),
    ]
    for idx, (cx, cy, cz, rr, hh) in enumerate(clinging_pts):
        add_faceted_canopy_lobe(cx, cy, cz, rr, hh, rr * 0.85, 0 if (idx & 1) == 0 else 1, 5000 + idx * 7, ao_base=0.52)

    return mesh


# =============================================================================
# 8. SEPARATE PLACEHOLDER VEHICLE MODELS (NOT BAKED INTO ENVIRONMENT)
# =============================================================================
def build_placeholder_vehicle(kind):
    mesh = MeshPart(f"placeholder_{kind}", atlas_id=0)
    if kind == "bus":
        # 12m x 2.55m x 3.6m low-poly Kerala intercity bus
        mesh.add_box(-1.28, 0.55, -6.0, 1.28, 3.55, 6.0, 3, 2, 0.04, 0.54, 0.46, 0.96, 0.80, 1.0)
        mesh.add_box(-1.30, 1.95, -5.6, 1.30, 2.95, 5.7, 3, 2, 0.56, 0.56, 0.94, 0.94, 0.85, 0.95)
        for wz in (-3.8, 3.6):
            for wx in (-1.22, 1.22):
                mesh.add_box(wx - 0.16, 0.0, wz - 0.50, wx + 0.16, 1.0, wz + 0.50, 0, 2, 0.1, 0.1, 0.3, 0.3)
    elif kind == "truck":
        # 7.8m x 2.4m x 3.3m Indian highway cargo truck
        mesh.add_box(-1.18, 0.70, 1.4, 1.18, 2.85, 3.9, 3, 2, 0.54, 0.05, 0.95, 0.45, 0.80, 1.0)
        mesh.add_box(-1.22, 0.95, -3.9, 1.22, 3.30, 1.25, 3, 2, 0.05, 0.05, 0.45, 0.45, 0.78, 0.98)
        for wz in (-2.4, 2.5):
            for wx in (-1.14, 1.14):
                mesh.add_box(wx - 0.16, 0.0, wz - 0.46, wx + 0.16, 0.92, wz + 0.46, 0, 2, 0.1, 0.1, 0.3, 0.3)
    else:
        # 4.3m x 1.78m x 1.50m passenger car
        mesh.add_box(-0.88, 0.32, -2.15, 0.88, 0.95, 2.15, 3, 2, 0.05, 0.55, 0.45, 0.95, 0.80, 1.0)
        mesh.add_box(-0.76, 0.95, -1.10, 0.76, 1.48, 0.85, 3, 2, 0.56, 0.56, 0.94, 0.94, 0.85, 1.0)
        for wz in (-1.30, 1.30):
            for wx in (-0.82, 0.82):
                mesh.add_box(wx - 0.12, 0.0, wz - 0.32, wx + 0.12, 0.64, wz + 0.32, 0, 2, 0.1, 0.1, 0.3, 0.3)
    return mesh


# =============================================================================
# 9. STANDARDS-COMPLIANT ASCII FBX 7.4 EXPORTER (METERS, Y-UP, 2 MATERIALS)
# =============================================================================
def export_fbx(path, meshes, mat_specs):
    """
    mat_specs: list of (mat_name, tex_filename)
    Each MeshPart references mat_specs[mesh.atlas_id].
    """
    lines = []
    w = lines.append

    w("; FBX 7.4.0 project file")
    w("; Kuthiran Twin Tunnel Entrance & Interior (NH 544, Thrissur-Palakkad, Kerala)")
    w("; Units: Meters (UnitScaleFactor = 100), Y-up, Applied Identity Transforms, Pivot (0,0,0)")
    w("FBXHeaderExtension:  {")
    w("    FBXHeaderVersion: 1003")
    w("    FBXVersion: 7400")
    w('    Creator: "Kuthiran3DBuilder 2.0"')
    w("}")
    w("GlobalSettings:  {")
    w("    Version: 1000")
    w("    Properties70:  {")
    w('        P: "UpAxis", "int", "Integer", "",1')
    w('        P: "UpAxisSign", "int", "Integer", "",1')
    w('        P: "FrontAxis", "int", "Integer", "",2')
    w('        P: "FrontAxisSign", "int", "Integer", "",1')
    w('        P: "CoordAxis", "int", "Integer", "",0')
    w('        P: "CoordAxisSign", "int", "Integer", "",1')
    w('        P: "UnitScaleFactor", "double", "Number", "",100')
    w('        P: "OriginalUnitScaleFactor", "double", "Number", "",100')
    w("    }")
    w("}")
    w("Objects:  {")

    next_id = 100000
    def alloc_id():
        nonlocal next_id
        next_id += 1
        return next_id

    conns = []
    mat_ids = []
    for mat_name, tex_file in mat_specs:
        mid = alloc_id()
        tid = alloc_id()
        vid = alloc_id()
        mat_ids.append(mid)
        w(f'    Material: {mid}, "Material::{mat_name}", "" {{')
        w("        Version: 102")
        w('        ShadingModel: "lambert"')
        w("        MultiLayer: 0")
        w("        Properties70:  {")
        w('            P: "DiffuseColor", "Color", "", "A",1,1,1')
        w('            P: "AmbientColor", "Color", "", "A",0.25,0.28,0.30')
        w("        }")
        w("    }")
        w(f'    Video: {vid}, "Video::{tex_file}", "Clip" {{')
        w('        Type: "Clip"')
        w(f'        FileName: "{tex_file}"')
        w(f'        RelativeFilename: "{tex_file}"')
        w("    }")
        w(f'    Texture: {tid}, "Texture::{tex_file}", "" {{')
        w('        Type: "TextureVideoClip"')
        w("        Version: 202")
        w(f'        TextureName: "Texture::{tex_file}"')
        w(f'        FileName: "{tex_file}"')
        w(f'        RelativeFilename: "{tex_file}"')
        w('        ModelUVTranslation: 0,0')
        w('        ModelUVScaling: 1,1')
        w("    }")
        conns.append(f'    C: "OO",{vid},{tid}')
        conns.append(f'    C: "OP",{tid},{mid},"DiffuseColor"')

    for m in meshes:
        if not m.tris:
            continue
        gid = alloc_id()
        mod_id = alloc_id()

        v_coords = []
        v_norms = []
        v_uvs = []
        v_cols = []
        for vx, vy, vz, nx, ny, nz, u, v, ao, em in m.verts:
            v_coords.append(f"{vx:.4f},{vy:.4f},{vz:.4f}")
            v_norms.append(f"{nx:.4f},{ny:.4f},{nz:.4f}")
            v_uvs.append(f"{u:.5f},{v:.5f}")
            c_ao = clamp(ao, 0.08, 1.0)
            v_cols.append(f"{c_ao:.4f},{c_ao:.4f},{c_ao:.4f},1.0")

        p_idx = []
        for i0, i1, i2 in m.tris:
            p_idx.append(f"{i0},{i1},{-i2 - 1}")

        w(f'    Geometry: {gid}, "Geometry::{m.name}", "Mesh" {{')
        w(f"        Vertices: *{len(m.verts) * 3} {{")
        w("            a: " + ",".join(v_coords))
        w("        }")
        w(f"        PolygonVertexIndex: *{len(m.tris) * 3} {{")
        w("            a: " + ",".join(p_idx))
        w("        }")
        w("        LayerElementNormal: 0 {")
        w("            Version: 101")
        w('            Name: ""')
        w('            MappingInformationType: "ByVertice"')
        w('            ReferenceInformationType: "Direct"')
        w(f"            Normals: *{len(m.verts) * 3} {{")
        w("                a: " + ",".join(v_norms))
        w("            }")
        w("        }")
        w("        LayerElementUV: 0 {")
        w("            Version: 101")
        w('            Name: "UVMap"')
        w('            MappingInformationType: "ByVertice"')
        w('            ReferenceInformationType: "Direct"')
        w(f"            UV: *{len(m.verts) * 2} {{")
        w("                a: " + ",".join(v_uvs))
        w("            }")
        w("        }")
        w("        LayerElementColor: 0 {")
        w("            Version: 101")
        w('            Name: "BakedAO"')
        w('            MappingInformationType: "ByVertice"')
        w('            ReferenceInformationType: "Direct"')
        w(f"            Colors: *{len(m.verts) * 4} {{")
        w("                a: " + ",".join(v_cols))
        w("            }")
        w("        }")
        w("        LayerElementMaterial: 0 {")
        w("            Version: 101")
        w('            Name: ""')
        w('            MappingInformationType: "AllSame"')
        w('            ReferenceInformationType: "IndexToDirect"')
        w("            Materials: *1 {")
        w("                a: 0")
        w("            }")
        w("        }")
        w("        Layer: 0 {")
        w("            Version: 100")
        w('            LayerElement:  { Type: "LayerElementNormal" TypedIndex: 0 }')
        w('            LayerElement:  { Type: "LayerElementUV" TypedIndex: 0 }')
        w('            LayerElement:  { Type: "LayerElementColor" TypedIndex: 0 }')
        w('            LayerElement:  { Type: "LayerElementMaterial" TypedIndex: 0 }')
        w("        }")
        w("    }")

        w(f'    Model: {mod_id}, "Model::{m.name}", "Mesh" {{')
        w("        Version: 232")
        w("        Properties70:  {")
        w('            P: "Lcl Translation", "Lcl Translation", "", "A",0,0,0')
        w('            P: "Lcl Rotation", "Lcl Rotation", "", "A",0,0,0')
        w('            P: "Lcl Scaling", "Lcl Scaling", "", "A",1,1,1')
        w("        }")
        w("        Shading: T")
        w('        Culling: "CullingOff"')
        w("    }")

        conns.append(f'    C: "OO",{gid},{mod_id}')
        conns.append(f'    C: "OO",{mod_id},0')
        if not m.is_collider and m.atlas_id < len(mat_ids):
            conns.append(f'    C: "OO",{mat_ids[m.atlas_id]},{mod_id}')

    w("}")
    w("Connections:  {")
    for c in conns:
        w(c)
    w("}")

    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")


# =============================================================================
# 10. ANDROID KTN2 BINARY EXPORTER (WITH ATLAS_ID PER MESH PART!)
# =============================================================================
def export_ktn2_binary(path, meshes):
    """
    Format KTN2 (little-endian):
      - 4 bytes magic: b'KTN2'
      - uint32 part_count
      For each part:
        - uint16 name_len + utf8 name
        - uint8 atlas_id (0 = exterior, 1 = interior)
        - uint32 vert_count
        - uint32 tri_count
        - vert_count * 10 float32: px,py,pz, nx,ny,nz, u,v, ao,emissive_or_wet
        - tri_count * 3 uint16 indices
    """
    out = bytearray()
    out.extend(b"KTN2")
    out.extend(struct.pack("<I", len(meshes)))
    for m in meshes:
        nb = m.name.encode("utf-8")
        out.extend(struct.pack("<H", len(nb)))
        out.extend(nb)
        out.extend(struct.pack("<BII", m.atlas_id, len(m.verts), len(m.tris)))
        for v in m.verts:
            out.extend(struct.pack("<10f", *v))
        for i0, i1, i2 in m.tris:
            out.extend(struct.pack("<3H", i0, i1, i2))

    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(out)


# =============================================================================
# MAIN PIPELINE
# =============================================================================
def main():
    os.makedirs(ART_DIR, exist_ok=True)

    print("1/5 Generating 1024x1024 Exterior Texture Atlas...")
    ext_buf = generate_exterior_atlas()
    write_png_rgba(ART_EXT_ATLAS_PATH, 1024, 1024, ext_buf)
    write_png_rgba(ANDROID_EXT_ATLAS_PATH, 1024, 1024, ext_buf)

    print("2/5 Generating 1024x1024 Interior Texture Atlas...")
    int_buf = generate_interior_atlas()
    write_png_rgba(ART_INT_ATLAS_PATH, 1024, 1024, int_buf)
    write_png_rgba(ANDROID_INT_ATLAS_PATH, 1024, 1024, int_buf)

    print("3/5 Building 7 Separate Environment Meshes + 4 Collision Meshes...")
    col_road = MeshPart("UCX_road", atlas_id=0, is_collider=True)
    col_walkways = MeshPart("UCX_walkways", atlas_id=1, is_collider=True)
    col_walls = MeshPart("UCX_tunnel_walls", atlas_id=1, is_collider=True)
    col_portals = MeshPart("UCX_portals", atlas_id=0, is_collider=True)

    m_portals = build_portals_mesh(col_portals)
    m_rock_hill, tree_anchors = build_rock_and_hill_mesh()
    m_road = build_road_mesh(col_road)
    m_island = build_island_mesh()
    m_building = build_building_mesh()
    m_trees = build_trees_mesh(tree_anchors)

    # FBX version includes far-end atmospheric dark baffle so zero sky shows through arches
    m_interior_fbx = build_tunnel_interior_mesh(col_walkways, col_walls, include_fbx_endcap=True)
    # Android version stays 100% open end-to-end for seamless 955m drive-through tiling!
    m_interior_android = build_tunnel_interior_mesh(None, None, include_fbx_endcap=False)

    ext_meshes = [m_portals, m_rock_hill, m_road, m_island, m_building, m_trees]
    fbx_render = ext_meshes + [m_interior_fbx]
    android_render = ext_meshes + [m_interior_android]
    colliders = [col_road, col_walkways, col_walls, col_portals]

    ext_tris = sum(len(m.tris) for m in ext_meshes)
    int_tris = len(m_interior_fbx.tris)
    total_tris = ext_tris + int_tris

    print("\n=== MESH & TRIANGLE BUDGET SUMMARY ===")
    for m in fbx_render:
        xs = [v[0] for v in m.verts]
        ys = [v[1] for v in m.verts]
        zs = [v[2] for v in m.verts]
        atlas_lbl = "EXT" if m.atlas_id == 0 else "INT"
        print(f"  {m.name:16s} [{atlas_lbl}] : {len(m.tris):5d} tris, {len(m.verts):5d} verts | "
              f"X=[{min(xs):6.1f},{max(xs):6.1f}] Y=[{min(ys):5.1f},{max(ys):5.1f}] Z=[{min(zs):6.1f},{max(zs):6.1f}]")
    print(f"  -----------------------------------------------------------")
    print(f"  EXTERIOR TOTAL  : {ext_tris:5d} tris (target ~8,000)")
    print(f"  INTERIOR TOTAL  : {int_tris:5d} tris (target ~4,000)")
    print(f"  ENV RENDER TOTAL: {total_tris:5d} tris (limit < 12,000)")
    for c in colliders:
        print(f"  COLLIDER {c.name:18s}: {len(c.tris):4d} tris")
    assert total_tris < 12000, f"Exceeded 12k triangle budget: {total_tris}"
    for m in android_render:
        assert len(m.verts) < 65535, f"Mesh {m.name} exceeded uint16 vertex limit: {len(m.verts)}"

    print("\n4/5 Exporting FBX (main environment + 3 separate vehicle placeholders)...")
    export_fbx(
        FBX_PATH,
        fbx_render + colliders,
        [
            ("Mat_Kuthiran_Exterior", "Kuthiran_Exterior_Atlas_1024.png"),
            ("Mat_Kuthiran_Interior", "Kuthiran_Interior_Atlas_1024.png"),
        ],
    )
    for veh_kind, fname in (("bus", "Placeholder_Bus.fbx"),
                            ("truck", "Placeholder_Truck.fbx"),
                            ("car", "Placeholder_Car.fbx")):
        vm = build_placeholder_vehicle(veh_kind)
        export_fbx(
            os.path.join(ART_DIR, fname),
            [vm],
            [("Mat_Kuthiran_Exterior", "Kuthiran_Exterior_Atlas_1024.png")],
        )
        print(f"  Exported separate {fname}: {len(vm.tris)} tris")

    print("\n5/5 Exporting Android OpenGL ES 3.0 KTN2 binary...")
    export_ktn2_binary(ANDROID_BIN_PATH, android_render)
    print(f"  Wrote {FBX_PATH} ({os.path.getsize(FBX_PATH)/1024:.1f} KB)")
    print(f"  Wrote {ANDROID_BIN_PATH} ({os.path.getsize(ANDROID_BIN_PATH)/1024:.1f} KB)")
    print("DONE!")


if __name__ == "__main__":
    main()
