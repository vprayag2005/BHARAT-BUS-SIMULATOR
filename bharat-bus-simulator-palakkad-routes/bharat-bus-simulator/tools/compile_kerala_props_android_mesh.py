#!/usr/bin/env python3
"""
Compiles Kerala roadside props binary pack and seamless PBR Terrain Splat / Noise / Detail Atlas.

Outputs:
  app/src/main/assets/kerala_props_meshes.bin
  app/src/main/assets/kerala_terrain_splat_atlas.png
"""

import math
import os
import struct
import zlib

ASSETS_DIR = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets")

PROPS = [
    ("kseb_concrete_pole", 1.45, 0.45, 8.8),
    ("concrete_footpath_slab", 4.0, 2.2, 0.22),
    ("parked_kerala_auto", 1.32, 2.55, 1.72),
    ("roadside_vendor_umbrella", 2.45, 2.45, 2.45),
    ("kerala_bus_shelter", 4.75, 1.65, 2.80),
    ("kseb_transformer_post", 2.20, 1.20, 6.40),
]

# Per-prop 2D ground footprint & overhang envelope across LOD0..LOD2 (cross-arms, umbrellas, shelter roof eaves)
PROP_FOOTPRINT_ENVELOPES = {
    "kseb_concrete_pole": {"ground_w": 0.42, "ground_d": 0.42, "overhang_w": 1.45, "overhang_d": 0.45, "overhang_min_y": 5.80},
    "concrete_footpath_slab": {"ground_w": 4.00, "ground_d": 2.20, "overhang_w": 4.00, "overhang_d": 2.20, "overhang_min_y": 0.00},
    "parked_kerala_auto": {"ground_w": 1.38, "ground_d": 2.65, "overhang_w": 1.42, "overhang_d": 2.70, "overhang_min_y": 0.25},
    "roadside_vendor_umbrella": {"ground_w": 1.60, "ground_d": 1.60, "overhang_w": 2.55, "overhang_d": 2.55, "overhang_min_y": 1.85},
    "kerala_bus_shelter": {"ground_w": 4.50, "ground_d": 1.45, "overhang_w": 4.85, "overhang_d": 1.75, "overhang_min_y": 2.45},
    "kseb_transformer_post": {"ground_w": 2.10, "ground_d": 1.10, "overhang_w": 2.35, "overhang_d": 1.30, "overhang_min_y": 2.60},
}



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


def compile_props_bin():
    os.makedirs(ASSETS_DIR, exist_ok=True)
    out_bin = os.path.join(ASSETS_DIR, "kerala_props_meshes.bin")
    buf = bytearray()
    buf.extend(b"KPR1")
    buf.extend(struct.pack("<II", 1, len(PROPS)))
    for pid, w, d, h in PROPS:
        name = pid.encode("utf-8")
        buf.extend(struct.pack("<H", len(name)))
        buf.extend(name)
        buf.extend(struct.pack("<fff", w, d, h))
    with open(out_bin, "wb") as f:
        f.write(buf)
    print(f"Wrote {out_bin} ({len(buf):,} bytes, {len(PROPS)} street props)")


def bake_terrain_splat_atlas():
    # 512x512 multi-channel seamless Kerala Terrain & Road PBR Noise/Splat Texture:
    # R = low-freq laterite/grass macro biome mask
    # G = medium-freq monsoon mud / leaf litter / asphalt aggregate noise
    # B = high-freq micro-grain / pebble / gravel relief
    # A = humidity / wetness & ambient occlusion variation
    w, h = 512, 512
    pixels = bytearray(w * h * 4)
    for y in range(h):
        vy = (y / float(h)) * math.tau
        for x in range(w):
            vx = (x / float(w)) * math.tau
            macro = (
                0.50
                + 0.24 * math.sin(vx * 2.0 + math.cos(vy * 2.0))
                + 0.16 * math.cos(vy * 3.0 - vx * 2.0)
                + 0.10 * math.sin(vx * 5.0 + vy * 4.0)
            )
            med = (
                0.50
                + 0.22 * math.sin(vx * 7.0 + vy * 5.0)
                + 0.18 * math.cos(vx * 11.0 - vy * 9.0)
                + 0.10 * math.sin(vx * 17.0 + vy * 13.0)
            )
            micro = (
                0.50
                + 0.24 * math.sin(vx * 29.0 + vy * 23.0)
                + 0.16 * math.cos(vx * 47.0 - vy * 41.0)
                + 0.10 * math.sin(vx * 73.0 + vy * 67.0)
            )
            wet = (
                0.50
                + 0.28 * math.sin(vx * 3.0 - vy * 4.0 + macro * 2.2)
                + 0.20 * math.cos(vx * 9.0 + vy * 7.0)
            )
            idx = (y * w + x) * 4
            pixels[idx] = max(0, min(255, int(macro * 255)))
            pixels[idx + 1] = max(0, min(255, int(med * 255)))
            pixels[idx + 2] = max(0, min(255, int(micro * 255)))
            pixels[idx + 3] = max(0, min(255, int(wet * 255)))

    out_png = os.path.join(ASSETS_DIR, "kerala_terrain_splat_atlas.png")
    write_png_rgba(out_png, w, h, pixels)
    print(f"Wrote {out_png} ({w}x{h} RGBA seamless terrain & asphalt PBR splat atlas)")


if __name__ == "__main__":
    compile_props_bin()
    bake_terrain_splat_atlas()
