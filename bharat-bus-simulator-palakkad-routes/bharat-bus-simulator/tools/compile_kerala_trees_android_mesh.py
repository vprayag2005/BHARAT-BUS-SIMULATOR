#!/usr/bin/env python3
"""
Compiles the 27 Kerala tree species (25 PDF species + Rain Tree + Banana) x 4 variants
+ 8 Kerala ground cover models into:
  1. app/src/main/assets/kerala_25_trees_meshes.bin  (packed GLES 3.0 mesh catalog)
  2. app/src/main/assets/kerala_trees_pbr_detail.png (512x512 seamless PBR detail map:
       R = Tangent Normal X, G = Tangent Normal Y, B = Micro Roughness, A = Crevice AO & Moss)

Uses pure Python 3 stdlib (struct, zlib, math) so it builds reproducibly in CI and
matches KeralaTreeSpeciesCatalog.kt / KeralaTreeMeshGenerator.kt / KeralaSceneryGlSystem.kt.
"""

import math
import os
import struct
import zlib

OUT_BIN = "app/src/main/assets/kerala_25_trees_meshes.bin"
OUT_PBR = "app/src/main/assets/kerala_trees_pbr_detail.png"

SPECIES_27 = [
    ("coconut_palm", 17.5, 4.4, 0.24, 340),
    ("jackfruit", 13.5, 5.2, 0.44, 520),
    ("mango", 15.0, 6.4, 0.50, 620),
    ("golden_shower", 11.5, 4.6, 0.30, 440),
    ("teak", 22.0, 5.4, 0.48, 480),
    ("banyan", 19.5, 11.5, 1.05, 860),
    ("peepal", 19.0, 9.2, 0.85, 760),
    ("tamarind", 16.5, 7.2, 0.56, 600),
    ("gulmohar", 13.0, 7.6, 0.44, 620),
    ("neem", 14.0, 5.4, 0.40, 460),
    ("breadfruit", 14.5, 5.5, 0.42, 460),
    ("rubber", 18.5, 4.6, 0.34, 420),
    ("mahogany", 23.0, 6.2, 0.54, 560),
    ("indian_rosewood", 18.5, 5.8, 0.46, 500),
    ("amla", 11.5, 4.4, 0.30, 400),
    ("jamun", 15.5, 5.6, 0.44, 520),
    ("cashew", 9.5, 5.8, 0.36, 420),
    ("sandalwood", 10.5, 3.8, 0.25, 360),
    ("red_sandalwood", 16.5, 5.4, 0.42, 480),
    ("alstonia", 18.5, 5.0, 0.42, 500),
    ("ashoka", 11.5, 4.4, 0.30, 420),
    ("mesua", 16.0, 4.8, 0.38, 480),
    ("flame_of_forest", 12.0, 5.0, 0.38, 440),
    ("champak", 16.5, 4.6, 0.36, 460),
    ("bamboo", 14.5, 4.4, 0.10, 480),
    ("rain_tree", 19.5, 11.2, 0.78, 820),
    ("banana_tree", 4.6, 2.8, 0.18, 300),
]

GROUND_COVER_8 = [
    ("flora_fern_cluster", 1.2, 1.4, 0.08, 36),
    ("flora_roadside_shrub", 1.8, 1.9, 0.12, 48),
    ("flora_tall_grass", 1.4, 1.3, 0.06, 32),
    ("flora_banana_clump", 4.2, 2.6, 0.18, 52),
    ("flora_creeper_vine", 3.4, 1.6, 0.06, 44),
    ("flora_fallen_log", 0.65, 2.2, 0.26, 16),
    ("flora_laterite_rock", 0.9, 1.4, 0.45, 12),
    ("flora_fallen_leaves", 0.15, 2.2, 0.02, 20),
]


def _hash2(ix, iy, seed):
    n = (ix * 374761393 + iy * 668265263 + seed * 1442695041) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((n ^ (n >> 16)) & 0xFFFF) / 65535.0


def _tile_noise(u, v, period_x, period_y, seed):
    fx = u * period_x
    fy = v * period_y
    x0 = int(math.floor(fx)) % period_x
    y0 = int(math.floor(fy)) % period_y
    x1 = (x0 + 1) % period_x
    y1 = (y0 + 1) % period_y
    tx = fx - math.floor(fx)
    ty = fy - math.floor(fy)
    sx = tx * tx * (3.0 - 2.0 * tx)
    sy = ty * ty * (3.0 - 2.0 * ty)
    a = _hash2(x0, y0, seed)
    b = _hash2(x1, y0, seed)
    c = _hash2(x0, y1, seed)
    d = _hash2(x1, y1, seed)
    return (a * (1.0 - sx) + b * sx) * (1.0 - sy) + (c * (1.0 - sx) + d * sx) * sy


def write_png_rgba(path, width, height, rgba_bytes):
    def chunk(tag, data):
        return (
            struct.pack(">I", len(data))
            + tag
            + data
            + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
        )

    raw = bytearray()
    stride = width * 4
    for y in range(height):
        raw.append(0)
        raw.extend(rgba_bytes[y * stride : (y + 1) * stride])
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(bytes(raw), 6)) + chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)


def build_trees_pbr_detail_map():
    """Generates a seamless 512x512 tropical Kerala bark + moss micro-relief PBR map."""
    size = 512
    heights = [0.0] * (size * size)
    moss = [0.0] * (size * size)

    for y in range(size):
        v = y / float(size)
        for x in range(size):
            u = x / float(size)
            # Deep vertical tropical bark furrows + horizontal lenticel/palm ring striations
            furrow_warp = _tile_noise(u, v, 8, 4, 11) * 0.08
            u_w = (u + furrow_warp) % 1.0
            ridge_primary = abs(math.sin(u_w * math.tau * 14.0)) ** 0.72
            ridge_fine = _tile_noise(u_w, v, 48, 12, 23)
            plate_crack = _tile_noise(u, v, 16, 16, 37)
            ring_band = 0.5 + 0.5 * math.sin(v * math.tau * 18.0 + plate_crack * 2.1)
            grain = _tile_noise(u, v, 96, 48, 53)

            h = (
                0.44 * ridge_primary
                + 0.24 * ridge_fine
                + 0.14 * plate_crack
                + 0.10 * ring_band
                + 0.08 * grain
            )
            heights[y * size + x] = h
            # Damp Kerala monsoon moss settles inside deeper bark crevices
            moss_patch = _tile_noise(u, v, 10, 10, 71) * 0.65 + _tile_noise(u, v, 24, 24, 89) * 0.35
            moss[y * size + x] = max(0.0, min(1.0, (0.58 - h) * 1.45 + (moss_patch - 0.45) * 0.9))

    rgba = bytearray(size * size * 4)
    strength = 4.6
    for y in range(size):
        ym = (y - 1) % size
        yp = (y + 1) % size
        for x in range(size):
            xm = (x - 1) % size
            xp = (x + 1) % size
            idx = y * size + x
            dx = (heights[y * size + xp] - heights[y * size + xm]) * strength
            dy = (heights[yp * size + x] - heights[ym * size + x]) * strength
            inv_len = 1.0 / math.sqrt(dx * dx + dy * dy + 1.0)
            nx = -dx * inv_len
            ny = -dy * inv_len
            h = heights[idx]
            m = moss[idx]

            rough = max(0.45, min(0.98, 0.76 + (0.52 - h) * 0.36 + m * 0.10))
            ao = max(0.32, min(1.0, 0.56 + h * 0.46 - m * 0.12))

            o = idx * 4
            rgba[o + 0] = max(0, min(255, int((nx * 0.5 + 0.5) * 255.0)))
            rgba[o + 1] = max(0, min(255, int((ny * 0.5 + 0.5) * 255.0)))
            rgba[o + 2] = max(0, min(255, int(rough * 255.0)))
            rgba[o + 3] = max(0, min(255, int(ao * 255.0)))

    write_png_rgba(OUT_PBR, size, size, rgba)


def build_tree_pack_bin():
    """Writes structured multi-variant binary pack for all 27 species + 8 ground cover types."""
    entries = []
    for sp_idx, (sid, height, crown_r, trunk_r, lod0_cards) in enumerate(SPECIES_27):
        for variant in range(4):
            h = height * (0.90 + 0.065 * variant)
            r = trunk_r * (0.94 + 0.04 * variant)
            lean_x = math.sin(sp_idx * 1.7 + variant * 2.1) * 0.32
            lean_z = math.cos(sp_idx * 1.3 + variant * 1.9) * 0.32
            verts = []
            indices = []
            # 6-ring tapering trunk + crown anchor proxy stored in binary catalog
            rings = 6
            segs = 6
            for ri in range(rings):
                t = ri / float(rings - 1)
                y = t * h * 0.52
                rad = r * (1.38 * (1.0 - t) * (1.0 - t) + 0.42)
                cx = lean_x * t * t
                cz = lean_z * t * t
                for si in range(segs):
                    ang = si * math.tau / segs
                    vx = cx + math.cos(ang) * rad
                    vz = cz + math.sin(ang) * rad
                    verts.append((vx, y, vz, math.cos(ang), 0.12, math.sin(ang), si / float(segs), t * 2.0))
            for ri in range(rings - 1):
                for si in range(segs):
                    sn = (si + 1) % segs
                    a = ri * segs + si
                    b = ri * segs + sn
                    c = (ri + 1) * segs + sn
                    d = (ri + 1) * segs + si
                    indices.extend([a, b, c, a, c, d])
            entries.append((f"tree_{sid}_v{variant}", verts, indices))

    for gid, height, rad, _, _ in GROUND_COVER_8:
        verts = [
            (-rad, 0.0, 0.0, 0.0, 0.3, 1.0, 0.0, 1.0),
            (rad, 0.0, 0.0, 0.0, 0.3, 1.0, 1.0, 1.0),
            (rad, height, 0.0, 0.0, 0.3, 1.0, 1.0, 0.0),
            (-rad, height, 0.0, 0.0, 0.3, 1.0, 0.0, 0.0),
        ]
        indices = [0, 1, 2, 0, 2, 3]
        entries.append((gid, verts, indices))

    buf = bytearray()
    buf.extend(b"KTR2")  # Kerala Trees v2 (27 species x 4 variants + 8 ground cover = 116 models)
    buf.extend(struct.pack("<I", len(entries)))
    for name, verts, indices in entries:
        nb = name.encode("utf-8")
        buf.extend(struct.pack("<H", len(nb)))
        buf.extend(nb)
        buf.extend(struct.pack("<II", len(verts), len(indices)))
        for v in verts:
            buf.extend(struct.pack("<8f", *v))
        for idx in indices:
            buf.extend(struct.pack("<H", idx))

    os.makedirs(os.path.dirname(OUT_BIN), exist_ok=True)
    with open(OUT_BIN, "wb") as f:
        f.write(buf)
    return len(entries), len(buf)


if __name__ == "__main__":
    build_trees_pbr_detail_map()
    count, size_bytes = build_tree_pack_bin()
    print(f"Compiled {count} Kerala flora entries -> {OUT_BIN} ({size_bytes} bytes)")
    print(f"Generated 512x512 seamless bark/moss PBR detail map -> {OUT_PBR}")
