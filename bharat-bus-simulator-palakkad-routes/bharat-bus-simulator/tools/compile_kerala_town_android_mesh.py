#!/usr/bin/env python3
"""
Compiles Kerala town buildings (2-5 storeys, 4-sided volumetric) and monsoon-weathered
plaster/concrete/metal PBR detail texture into Android assets.

Outputs:
  app/src/main/assets/kerala_town_buildings_meshes.bin
  app/src/main/assets/kerala_town_pbr_detail.png
"""

import math
import os
import struct
import zlib

ASSETS_DIR = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets")

BUILDINGS = [
    ("kerala_shop_row_2f", 10.0, 8.5, 7.2),
    ("kerala_commercial_3f", 12.0, 10.0, 10.5),
    ("kerala_textile_showroom_4f", 16.0, 12.0, 14.0),
    ("kerala_mall_complex_5f", 18.0, 13.0, 17.5),
    ("kerala_bakery_medical_2f", 9.0, 8.0, 7.0),
    ("kerala_workshop_tyre_1f", 10.5, 9.0, 4.4),
    ("kerala_homestead_tiled_2f", 11.0, 9.5, 7.8),
    ("kerala_temple_gopuram", 9.5, 9.5, 11.5),
    ("kerala_church_facade", 14.0, 18.0, 16.5),
    ("kerala_mosque_facade", 13.0, 15.0, 14.0),
]

# Per-archetype 2D ground footprint & overhang envelope (eaves, awnings, signboards, steps, plinths) across LOD0..LOD2
BUILDING_FOOTPRINT_ENVELOPES = {
    "kerala_shop_row_2f": {"ground_w": 10.0, "ground_d": 8.5, "overhang_front_m": 0.85, "overhang_side_m": 0.45, "plinth_margin_m": 0.30, "min_awning_clear_y": 2.85},
    "kerala_commercial_3f": {"ground_w": 12.0, "ground_d": 10.0, "overhang_front_m": 0.90, "overhang_side_m": 0.50, "plinth_margin_m": 0.35, "min_awning_clear_y": 3.10},
    "kerala_textile_showroom_4f": {"ground_w": 16.0, "ground_d": 12.0, "overhang_front_m": 1.10, "overhang_side_m": 0.60, "plinth_margin_m": 0.40, "min_awning_clear_y": 3.40},
    "kerala_mall_complex_5f": {"ground_w": 18.0, "ground_d": 13.0, "overhang_front_m": 1.20, "overhang_side_m": 0.65, "plinth_margin_m": 0.45, "min_awning_clear_y": 3.60},
    "kerala_bakery_medical_2f": {"ground_w": 9.0, "ground_d": 8.0, "overhang_front_m": 0.80, "overhang_side_m": 0.40, "plinth_margin_m": 0.28, "min_awning_clear_y": 2.80},
    "kerala_workshop_tyre_1f": {"ground_w": 10.5, "ground_d": 9.0, "overhang_front_m": 0.95, "overhang_side_m": 0.45, "plinth_margin_m": 0.30, "min_awning_clear_y": 2.75},
    "kerala_homestead_tiled_2f": {"ground_w": 11.0, "ground_d": 9.5, "overhang_front_m": 0.75, "overhang_side_m": 0.65, "plinth_margin_m": 0.35, "min_awning_clear_y": 2.90},
    "kerala_temple_gopuram": {"ground_w": 9.5, "ground_d": 9.5, "overhang_front_m": 0.70, "overhang_side_m": 0.70, "plinth_margin_m": 0.40, "min_awning_clear_y": 3.20},
    "kerala_church_facade": {"ground_w": 14.0, "ground_d": 18.0, "overhang_front_m": 0.65, "overhang_side_m": 0.55, "plinth_margin_m": 0.40, "min_awning_clear_y": 3.50},
    "kerala_mosque_facade": {"ground_w": 13.0, "ground_d": 15.0, "overhang_front_m": 0.70, "overhang_side_m": 0.55, "plinth_margin_m": 0.40, "min_awning_clear_y": 3.40},
}


def compute_max_lod_footprint(bid, w, d):
    env = BUILDING_FOOTPRINT_ENVELOPES.get(
        bid,
        {"ground_w": w, "ground_d": d, "overhang_front_m": 0.80, "overhang_side_m": 0.45, "plinth_margin_m": 0.30, "min_awning_clear_y": 2.85},
    )
    full_w = env["ground_w"] + 2.0 * max(env["overhang_side_m"], env["plinth_margin_m"])
    full_d = env["ground_d"] + env["overhang_front_m"] + env["plinth_margin_m"]
    return full_w, full_d, env



def write_png_rgba(path, width, height, rgba_bytes):
    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    raw = bytearray()
    stride = width * 4
    for y in range(height):
        raw.append(0)
        raw.extend(rgba_bytes[y * stride : (y + 1) * stride])
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(bytes(raw), 6)) + chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)


def compile_town_bin():
    os.makedirs(ASSETS_DIR, exist_ok=True)
    out_bin = os.path.join(ASSETS_DIR, "kerala_town_buildings_meshes.bin")
    buf = bytearray()
    buf.extend(b"KTB1")
    buf.extend(struct.pack("<II", 1, len(BUILDINGS)))

    for bid, w, d, h in BUILDINGS:
        name = bid.encode("utf-8")
        hx, hz = w * 0.5, d * 0.5
        # 4-sided closed volumetric box + roof cap (24 vertices, 36 indices)
        faces = [
            ((-hx, 0, -hz), (hx, 0, -hz), (hx, h, -hz), (-hx, h, -hz), (0, 0, -1)),
            ((hx, 0, hz), (-hx, 0, hz), (-hx, h, hz), (hx, h, hz), (0, 0, 1)),
            ((hx, 0, -hz), (hx, 0, hz), (hx, h, hz), (hx, h, -hz), (1, 0, 0)),
            ((-hx, 0, hz), (-hx, 0, -hz), (-hx, h, -hz), (-hx, h, hz), (-1, 0, 0)),
            ((-hx, h, -hz), (hx, h, -hz), (hx, h, hz), (-hx, h, hz), (0, 1, 0)),
        ]
        verts = []
        indices = []
        for fi, (p0, p1, p2, p3, nrm) in enumerate(faces):
            base = fi * 4
            for pt, uv in zip((p0, p1, p2, p3), ((0, 0), (1, 0), (1, 1), (0, 1))):
                verts.extend([pt[0], pt[1], pt[2], nrm[0], nrm[1], nrm[2], uv[0], uv[1]])
            indices.extend([base, base + 1, base + 2, base, base + 2, base + 3])

        buf.extend(struct.pack("<H", len(name)))
        buf.extend(name)
        buf.extend(struct.pack("<fffII", w, d, h, len(verts) // 8, len(indices)))
        buf.extend(struct.pack(f"<{len(verts)}f", *verts))
        buf.extend(struct.pack(f"<{len(indices)}H", *indices))

    with open(out_bin, "wb") as f:
        f.write(buf)
    print(f"Wrote {out_bin} ({len(buf):,} bytes, {len(BUILDINGS)} town building archetypes)")


def bake_town_pbr_detail_png():
    # 256x256 weathered Kerala monsoon plaster & concrete PBR detail (R=nx, G=ny, B=roughness, A=weathering_stain)
    w, h = 256, 256
    pixels = bytearray(w * h * 4)
    for y in range(h):
        ty = y / float(h)
        ny = ty * math.tau
        for x in range(w):
            tx = x / float(w)
            nx = tx * math.tau
            stucco = math.sin(nx * 19.0 + ny * 7.0) * 0.3 + math.cos(nx * 37.0 - ny * 23.0) * 0.25
            streak = math.sin(nx * 11.0) * 0.5 + 0.5
            drip = max(0.0, 1.0 - ty * 1.65) * streak
            r = max(0, min(255, int(128 + stucco * 52)))
            g = max(0, min(255, int(128 + math.sin(ny * 29.0) * 44)))
            rough = max(0, min(255, int(186 + stucco * 36 + drip * 28)))
            ao = max(0, min(255, int(232 - drip * 68 + stucco * 14)))
            idx = (y * w + x) * 4
            pixels[idx] = r
            pixels[idx + 1] = g
            pixels[idx + 2] = rough
            pixels[idx + 3] = ao
    out_png = os.path.join(ASSETS_DIR, "kerala_town_pbr_detail.png")
    write_png_rgba(out_png, w, h, pixels)
    print(f"Wrote {out_png} ({w}x{h} RGBA PBR plaster/concrete detail)")


if __name__ == "__main__":
    compile_town_bin()
    bake_town_pbr_detail_png()
