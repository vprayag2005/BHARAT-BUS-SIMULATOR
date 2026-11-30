#!/usr/bin/env python3
"""
Generates 14 full-resolution 1024x1024 airport-grade PBR textures into
app/src/main/assets/terminal_pbr/ for mipmapped ETC2 upload in GLES 3.0.
Pure Python 3 stdlib + system ImageMagick (`convert`) implementation.

Strict Two-Zone Tile System + Modern Glass/Steel/Stone Architectural Materials:
  Layer 79  term_apron_concrete_1k.png       Zone A: Dark charcoal 1.0m x 1.0m heavy-duty concrete pavers (4x4 = 4m tile)
  Layer 80  term_bay_concrete_1k.png         Zone A: Identical charcoal 1.0m x 1.0m pavers + subtle tyre wear & clean oil spots
  Layer 81  term_wall_cream_1k.png           Zone B Exterior: Warm beige running-bond interlocking footpath pavers
  Layer 82  term_wall_ochre_1k.png           Honed warm limestone / travertine architectural stone cladding + joints & bolts
  Layer 83  term_wall_green_1k.png           Brushed metallic ACM composite cladding panels + shadow joints & corner pins
  Layer 84  term_wall_bluegrey_1k.png        Double-height reflective glass curtain wall + slim black mullions + lit concourse depth
  Layer 85  term_corrugated_roof_1k.png      Modern architectural standing-seam aluminum/zinc roof deck
  Layer 86  term_painted_steel_1k.png        Powder-coated dark structural steel & brushed stainless steel
  Layer 87  term_platform_paver_1k.png       Zone B Interior/Platform: Warm cream-beige 1.2m x 0.6m polished granite/porcelain tiles
  Layer 88  term_shop_shutter_open_1k.png    Frameless glass concourse retail / ticket counter / lounge frontage
  Layer 89  term_shop_shutter_closed_1k.png  Architectural powder-coated horizontal louvre screen (rooftop AC & utility screen)
  Layer 90  term_drain_slab_1k.png           Brushed stainless-steel linear slot drain grating
  Layer 91  term_road_paint_1k.png           Crisp airport-grade thermoplastic white line marking paint
  Layer 92  term_bay_ground_numbers_1k.png   4x4 Zone A stencil atlas (Bay 1-10, Arrow, BUS ONLY, STOP, Hatch, Tactile, Border)
"""

import math
import os
import random
import struct
import subprocess
import zlib

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
OUT_DIR = os.path.join(REPO_ROOT, "app", "src", "main", "assets", "terminal_pbr")
FONTS_DIR = os.path.join(REPO_ROOT, "app", "src", "main", "res", "font")
SIZE = 1024


def write_png_rgb(path: str, width: int, height: int, rgb_bytes: bytearray):
    """Encodes a raw RGB bytearray (width * height * 3) as a valid PNG using stdlib zlib."""
    os.makedirs(os.path.dirname(path), exist_ok=True)
    stride = width * 3
    raw_rows = bytearray((stride + 1) * height)
    pos = 0
    src = 0
    for _ in range(height):
        raw_rows[pos] = 0  # Filter type 0 (None)
        raw_rows[pos + 1:pos + 1 + stride] = rgb_bytes[src:src + stride]
        pos += stride + 1
        src += stride

    def chunk(tag: bytes, data: bytes) -> bytes:
        crc = zlib.crc32(tag)
        crc = zlib.crc32(data, crc) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    idat = zlib.compress(bytes(raw_rows), level=6)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n")
        f.write(chunk(b"IHDR", ihdr))
        f.write(chunk(b"IDAT", idat))
        f.write(chunk(b"IEND", b""))
    print(f"Wrote {path}")


class CanvasRGB:
    """Fast 1024x1024 RGB canvas in pure Python with noise, rectangle, line, and circle helpers."""
    def __init__(self, width: int = SIZE, height: int = SIZE, fill=(58, 62, 66)):
        self.w = width
        self.h = height
        row = bytes(fill) * width
        self.buf = bytearray(row * height)

    def copy(self) -> "CanvasRGB":
        c = CanvasRGB.__new__(CanvasRGB)
        c.w = self.w
        c.h = self.h
        c.buf = bytearray(self.buf)
        return c

    def add_tileable_noise(self, seed: int, amplitude: int = 8):
        """Applies fast tileable multi-scale procedural grain + macro variation across 1024x1024."""
        rng = random.Random(seed)
        # Precompute 1D LUTs for x and y macro + micro waves
        wx = [int(round(amplitude * (0.48 * math.sin(x * math.tau / 128.0 + 0.7) +
                                     0.32 * math.cos(x * math.tau / 32.0 + 1.9) +
                                     0.20 * math.sin(x * math.tau / 8.0)))) for x in range(self.w)]
        wy = [int(round(amplitude * (0.48 * math.cos(y * math.tau / 128.0 + 1.3) +
                                     0.32 * math.sin(y * math.tau / 32.0 + 0.4) +
                                     0.20 * math.cos(y * math.tau / 8.0)))) for y in range(self.h)]
        fine = [rng.randint(-max(1, amplitude // 2), max(1, amplitude // 2)) for _ in range(4096)]
        clamp = [max(0, min(255, i - 128)) for i in range(512)]
        buf = self.buf
        w = self.w
        for y in range(self.h):
            dy = wy[y]
            row_off = y * w * 3
            f_off = (y * 73) & 4095
            for x in range(w):
                d = ((wx[x] + dy) >> 1) + fine[(f_off + x) & 4095] + 128
                idx = row_off + x * 3
                buf[idx] = clamp[buf[idx] + d]
                buf[idx + 1] = clamp[buf[idx + 1] + d]
                buf[idx + 2] = clamp[buf[idx + 2] + d]

    def rect(self, x0: int, y0: int, x1: int, y1: int, rgb: tuple, alpha: float = 1.0):
        x0 = max(0, min(self.w, x0))
        x1 = max(0, min(self.w, x1))
        y0 = max(0, min(self.h, y0))
        y1 = max(0, min(self.h, y1))
        if x1 <= x0 or y1 <= y0:
            return
        w = self.w
        buf = self.buf
        r, g, b = rgb
        if alpha >= 0.999:
            span = bytes((r, g, b)) * (x1 - x0)
            span_len = len(span)
            for y in range(y0, y1):
                i0 = (y * w + x0) * 3
                buf[i0:i0 + span_len] = span
        else:
            ia = int(alpha * 256)
            oma = 256 - ia
            rr, gg, bb = r * ia, g * ia, b * ia
            for y in range(y0, y1):
                i0 = (y * w + x0) * 3
                for x in range(x1 - x0):
                    idx = i0 + x * 3
                    buf[idx] = (buf[idx] * oma + rr) >> 8
                    buf[idx + 1] = (buf[idx + 1] * oma + gg) >> 8
                    buf[idx + 2] = (buf[idx + 2] * oma + bb) >> 8

    def adjust_rect(self, x0: int, y0: int, x1: int, y1: int, dr: int, dg: int, db: int):
        x0 = max(0, min(self.w, x0))
        x1 = max(0, min(self.w, x1))
        y0 = max(0, min(self.h, y0))
        y1 = max(0, min(self.h, y1))
        if x1 <= x0 or y1 <= y0:
            return
        clamp = [max(0, min(255, i - 128)) for i in range(512)]
        dr += 128
        dg += 128
        db += 128
        w = self.w
        buf = self.buf
        for y in range(y0, y1):
            i0 = (y * w + x0) * 3
            for x in range(x1 - x0):
                idx = i0 + x * 3
                buf[idx] = clamp[buf[idx] + dr]
                buf[idx + 1] = clamp[buf[idx + 1] + dg]
                buf[idx + 2] = clamp[buf[idx + 2] + db]

    def circle(self, cx: int, cy: int, rad: int, rgb: tuple, alpha: float = 1.0):
        r2 = rad * rad
        for y in range(max(0, cy - rad), min(self.h, cy + rad + 1)):
            dy = y - cy
            dx = int(math.isqrt(max(0, r2 - dy * dy)))
            self.rect(cx - dx, y, cx + dx + 1, y + 1, rgb, alpha)

    def save(self, filename: str):
        write_png_rgb(os.path.join(OUT_DIR, filename), self.w, self.h, self.buf)


# ---------------------------------------------------------------------------
# ZONE A: Dark Charcoal Grey Large-Format Heavy-Duty Concrete Pavers (1.0m x 1.0m)
# ---------------------------------------------------------------------------
ZONE_A_RGB = (58, 62, 66)


def make_zone_a_pavers(seed: int = 101, with_joints: bool = True) -> CanvasRGB:
    c = CanvasRGB(SIZE, SIZE, ZONE_A_RGB)
    c.add_tileable_noise(seed, amplitude=6)
    rng = random.Random(seed + 77)
    cell = SIZE // 4  # 256px = 1.0m x 1.0m paver
    for r in range(4):
        for col in range(4):
            x0, y0 = col * cell, r * cell
            d = rng.randint(-5, 5)
            c.adjust_rect(x0, y0, x0 + cell, y0 + cell, d, d, d)
    if with_joints:
        # Thin 5mm dark mortar joints (2px groove + 1px micro-chamfer edge highlight)
        for k in range(4):
            p = k * cell
            c.rect(p, 0, p + 2, SIZE, (24, 26, 28), 0.88)
            c.rect(0, p, SIZE, p + 2, (24, 26, 28), 0.88)
            c.rect(p + 2, 0, p + 4, SIZE, (76, 80, 85), 0.35)
            c.rect(0, p + 2, SIZE, p + 4, (76, 80, 85), 0.35)
    return c


def bake_zone_a_apron() -> CanvasRGB:
    c = make_zone_a_pavers(101, with_joints=True)
    c.save("term_apron_concrete_1k.png")
    return c


def bake_zone_a_bay(apron: CanvasRGB):
    c = apron.copy()
    # Dual bus tyre tracks centered at U=0.26 (266px) and U=0.74 (758px), light & clean
    for cx in (266, 758):
        for w, a in ((56, 0.04), (40, 0.05), (24, 0.06), (12, 0.05)):
            c.rect(cx - w, 36, cx + w, SIZE - 36, (20, 22, 24), a)
    # Subtle small clean oil spots
    for r, a in ((34, 0.07), (24, 0.09), (14, 0.11)):
        c.circle(516, 286, r, (18, 20, 22), a)
    for r, a in ((22, 0.06), (14, 0.08)):
        c.circle(482, 692, r, (18, 20, 22), a)
    c.save("term_bay_concrete_1k.png")


# ---------------------------------------------------------------------------
# ZONE B: Warm Cream-Beige Polished Granite / Porcelain (1.2m x 0.6m)
#         + Exterior Beige Interlocking Footpath Pavers (Running Bond)
# ---------------------------------------------------------------------------
def bake_zone_b_platform_granite():
    c = CanvasRGB(SIZE, SIZE, (228, 216, 195))
    c.add_tileable_noise(601, amplitude=7)
    rng = random.Random(619)
    # Subtle natural stone diagonal veining ribbons
    for y in range(0, SIZE, 2):
        v = int(5.0 * math.sin(y * math.tau / 256.0))
        x_vein = (y * 2 + v * 6) % SIZE
        c.rect(x_vein, y, min(SIZE, x_vein + 22), y + 2, (196, 182, 158), 0.25)
        x_vein2 = (y + 380 + v * 4) % SIZE
        c.rect(x_vein2, y, min(SIZE, x_vein2 + 16), y + 2, (202, 188, 164), 0.22)

    cw, ch = SIZE // 4, SIZE // 8  # 256 x 128 (1.2m x 0.6m polished granite slabs)
    for r in range(8):
        for col in range(4):
            x0, y0 = col * cw, r * ch
            d = rng.randint(-6, 6)
            c.adjust_rect(x0, y0, x0 + cw, y0 + ch, d, int(d * 0.95), int(d * 0.88))
            # Soft reflection highlight under canopy lights
            c.rect(x0 + 4, y0 + 3, x0 + cw - 4, y0 + 6, (246, 238, 224), 0.42)
    # Thin dark-brown precision grout lines (2px)
    for r in range(8):
        c.rect(0, r * ch, SIZE, r * ch + 2, (108, 92, 74), 0.92)
    for col in range(4):
        c.rect(col * cw, 0, col * cw + 2, SIZE, (108, 92, 74), 0.92)
    c.save("term_platform_paver_1k.png")


def bake_zone_b_footpath_pavers():
    c = CanvasRGB(SIZE, SIZE, (210, 197, 176))
    c.add_tileable_noise(701, amplitude=7)
    rng = random.Random(727)
    rows, cols = 16, 8
    rh, cw = SIZE // rows, SIZE // cols
    for r in range(rows):
        y0, y1 = r * rh, (r + 1) * rh
        off = (cw // 2) if (r % 2 == 1) else 0
        for col in range(-1, cols + 1):
            x0 = max(0, col * cw + off)
            x1 = min(SIZE, (col + 1) * cw + off)
            if x1 <= x0:
                continue
            d = rng.randint(-8, 8)
            c.adjust_rect(x0, y0, x1, y1, d, int(d * 0.95), int(d * 0.88))
            if x0 > 0:
                c.rect(x0, y0, x0 + 2, y1, (116, 102, 84), 0.88)
        c.rect(0, y0, SIZE, y0 + 2, (116, 102, 84), 0.88)
        c.rect(0, y0 + 2, SIZE, y0 + 4, (234, 224, 206), 0.40)
    c.save("term_wall_cream_1k.png")


# ---------------------------------------------------------------------------
# MODERN ARCHITECTURAL CLADDING: Stone, Composite ACM, Curtain Wall, Roof, Steel
# ---------------------------------------------------------------------------
def bake_stone_cladding():
    c = CanvasRGB(SIZE, SIZE, (216, 207, 192))
    c.add_tileable_noise(801, amplitude=8)
    rng = random.Random(829)
    pw, ph = SIZE // 2, SIZE // 4
    for r in range(4):
        for col in range(2):
            x0, y0 = col * pw, r * ph
            x1, y1 = x0 + pw, y0 + ph
            d = rng.randint(-6, 6)
            c.adjust_rect(x0, y0, x1, y1, d, d, d)
            c.rect(x0, y0, x1, y0 + 4, (92, 86, 78))
            c.rect(x0, y0, x0 + 4, y1, (96, 90, 82))
            c.rect(x0 + 5, y0 + 5, x1 - 2, y0 + 7, (238, 230, 218), 0.75)
            for bx in (x0 + 26, x1 - 26):
                for by in (y0 + 24, y1 - 24):
                    c.circle(bx, by, 5, (74, 76, 80))
                    c.circle(bx, by, 3, (148, 152, 158))
                    c.circle(bx - 1, by - 1, 1, (220, 224, 228))
    c.save("term_wall_ochre_1k.png")


def bake_composite_acm_cladding():
    c = CanvasRGB(SIZE, SIZE, (176, 181, 187))
    c.add_tileable_noise(851, amplitude=5)
    pw, ph = SIZE // 2, SIZE // 4
    for r in range(4):
        y0, y1 = r * ph, (r + 1) * ph
        c.rect(0, y0, SIZE, y0 + 5, (44, 48, 54))
        c.rect(0, y0 + 5, SIZE, y0 + 8, (216, 220, 226), 0.85)
        for col in range(2):
            x0, x1 = col * pw, (col + 1) * pw
            c.rect(x0, y0, x0 + 5, y1, (48, 52, 58))
            for bx in (x0 + 18, x1 - 18):
                for by in (y0 + 18, y1 - 18):
                    c.circle(bx, by, 3, (88, 94, 100))
    c.save("term_wall_green_1k.png")


def bake_glass_curtain_wall():
    c = CanvasRGB(SIZE, SIZE, (58, 82, 102))
    for y in range(SIZE):
        t = y / float(SIZE)
        r = int(52 + (1.0 - t * 0.6) * 38)
        g = int(76 + (1.0 - t * 0.6) * 48)
        b = int(96 + (1.0 - t * 0.6) * 58)
        gf = math.exp(-((t - 0.72) / 0.15) ** 2)
        ff = math.exp(-((t - 0.26) / 0.12) ** 2)
        r = min(255, int(r + gf * 62 + ff * 46))
        g = min(255, int(g + gf * 48 + ff * 38))
        b = min(255, int(b + gf * 24 + ff * 20))
        c.rect(0, y, SIZE, y + 1, (r, g, b))

    # Interior warm ceiling light strips seen through glass on both floors
    for ly in (110, 145, 590, 625):
        for lx in range(36, SIZE - 36, 128):
            c.rect(lx, ly, lx + 84, ly + 8, (255, 240, 205), 0.60)

    # First-floor stainless glass balcony handrail silhouette behind glass (y = 355..445)
    c.rect(0, 355, SIZE, 366, (196, 204, 212), 0.70)
    c.rect(0, 366, SIZE, 442, (120, 152, 174), 0.25)
    for bx in range(64, SIZE, 128):
        c.rect(bx - 4, 356, bx + 4, 445, (150, 158, 166), 0.70)

    # Diagonal sky/canopy reflection bands
    for y in range(0, SIZE, 2):
        s1 = 220 - (y * 180) // SIZE
        c.rect(s1, y, s1 + 115, y + 2, (218, 236, 248), 0.16)
        s2 = 610 - (y * 210) // SIZE
        c.rect(s2, y, s2 + 95, y + 2, (224, 240, 250), 0.14)

    # Inter-floor dark architectural aluminum spandrel band (between ground & first floor: y = 450..548)
    c.rect(0, 450, SIZE, 548, (32, 37, 43))
    c.rect(0, 450, SIZE, 458, (74, 82, 92))
    c.rect(0, 540, SIZE, 548, (64, 72, 82))
    c.rect(0, 548, SIZE, 554, (255, 236, 198), 0.88)

    # Thin matte-black aluminum curtain-wall mullions & transoms
    for mx in (0, 256, 512, 768, SIZE - 12):
        c.rect(mx, 0, mx + 12, SIZE, (22, 25, 29))
        c.rect(mx + 2, 0, mx + 4, SIZE, (68, 74, 82))
    for my in (0, 195, 444, 546, 790, SIZE - 14):
        c.rect(0, my, SIZE, my + 10, (24, 28, 32))
        c.rect(0, my + 2, SIZE, my + 4, (70, 76, 84))

    # Tiny glass safety manifestation dots along eye level on ground floor (y = 825)
    for dx in range(28, SIZE - 20, 22):
        c.circle(dx, 825, 3, (225, 232, 238), 0.72)
        c.circle(dx, 845, 3, (225, 232, 238), 0.58)

    c.save("term_wall_bluegrey_1k.png")


def bake_standing_seam_roof():
    c = CanvasRGB(SIZE, SIZE, (178, 182, 186))
    c.add_tileable_noise(401, amplitude=6)
    step = SIZE // 8
    for k in range(8):
        p = k * step
        c.rect(p, 0, p + 4, SIZE, (82, 86, 92), 0.92)
        c.rect(p + 5, 0, p + 9, SIZE, (220, 224, 230), 0.90)
        c.rect(p + 9, 0, p + 12, SIZE, (132, 136, 142), 0.82)
        mid = p + step // 2
        c.rect(mid - 2, 0, mid, SIZE, (156, 160, 166), 0.65)
        c.rect(mid, 0, mid + 2, SIZE, (196, 200, 206), 0.65)
    c.save("term_corrugated_roof_1k.png")


def bake_structural_steel():
    c = CanvasRGB(SIZE, SIZE, (62, 68, 74))
    c.add_tileable_noise(503, amplitude=5)
    for y in (0, 256, 512, 768):
        c.rect(0, y, SIZE, y + 3, (34, 38, 42), 0.92)
        c.rect(0, y + 3, SIZE, y + 5, (86, 92, 100), 0.80)
    c.save("term_painted_steel_1k.png")


def bake_modern_concourse_storefront():
    c = CanvasRGB(SIZE, SIZE, (34, 38, 44))
    c.rect(28, 28, SIZE - 28, SIZE - 28, (216, 200, 174))
    for sx in range(36, SIZE - 36, 22):
        c.rect(sx, 28, sx + 12, 620, (164, 128, 88), 0.82)
        c.rect(sx + 12, 28, sx + 15, 620, (104, 78, 52), 0.86)

    c.rect(42, 42, SIZE - 42, 74, (255, 244, 216))
    c.rect(42, 74, SIZE - 42, 118, (255, 236, 198), 0.40)

    for bx in (100, 395, 690):
        c.rect(bx - 3, 152, bx + 238, 318, (186, 192, 198))
        c.rect(bx, 155, bx + 235, 315, (22, 28, 34))
        c.rect(bx + 14, 175, bx + 220, 196, (255, 205, 110), 0.90)
        for ry in (212, 236, 260, 284):
            c.rect(bx + 16, ry, bx + 165, ry + 10, (230, 236, 242), 0.80)
            c.rect(bx + 184, ry, bx + 218, ry + 10, (255, 198, 108), 0.88)

    c.rect(52, 610, SIZE - 52, 646, (238, 232, 222))
    c.rect(52, 646, SIZE - 52, SIZE - 28, (64, 70, 76))
    for fx in range(64, SIZE - 64, 28):
        c.rect(fx, 654, fx + 12, SIZE - 36, (82, 88, 96))
    c.rect(52, 646, SIZE - 52, 653, (255, 226, 170), 0.88)
    for mx in (210, 512, 810):
        c.rect(mx - 42, 535, mx + 42, 594, (26, 30, 36))
        c.rect(mx - 36, 541, mx + 36, 588, (92, 164, 212), 0.88)
        c.rect(mx - 8, 594, mx + 8, 610, (170, 176, 182))

    c.rect(0, 0, SIZE, 28, (26, 30, 35))
    c.rect(0, SIZE - 28, SIZE, SIZE, (26, 30, 35))
    c.rect(0, 0, 28, SIZE, (26, 30, 35))
    c.rect(SIZE - 28, 0, SIZE, SIZE, (26, 30, 35))
    c.rect(SIZE // 2 - 6, 28, SIZE // 2 + 6, SIZE - 28, (28, 32, 38))
    c.rect(SIZE // 2 + 34, 490, SIZE // 2 + 46, 650, (208, 214, 220))
    for dx in range(44, SIZE - 44, 20):
        c.rect(dx, 560, dx + 10, 566, (235, 240, 244), 0.65)
    c.save("term_shop_shutter_open_1k.png")


def bake_architectural_louvre_screen():
    c = CanvasRGB(SIZE, SIZE, (54, 58, 64))
    pitch = SIZE // 32
    for r in range(32):
        y0 = r * pitch
        c.rect(0, y0, SIZE, y0 + pitch // 2, (78, 84, 90))
        c.rect(0, y0 + pitch // 2, SIZE, y0 + pitch, (32, 36, 40))
        c.rect(0, y0 + 2, SIZE, y0 + 4, (104, 110, 118))
    for mx in (0, 256, 512, 768):
        c.rect(mx, 0, mx + 12, SIZE, (28, 32, 36))
    c.save("term_shop_shutter_closed_1k.png")


def bake_stainless_drain_grating():
    c = CanvasRGB(SIZE, SIZE, (182, 186, 190))
    c.add_tileable_noise(907, amplitude=4)
    c.rect(0, 0, SIZE, 38, (122, 128, 134))
    c.rect(0, SIZE - 38, SIZE, SIZE, (122, 128, 134))
    for sx in range(20, SIZE - 20, 64):
        for sy in (72, 260, 448, 636, 824):
            c.rect(sx - 2, sy - 2, sx + 40, sy + 134, (146, 152, 158))
            c.rect(sx, sy, sx + 38, sy + 132, (24, 27, 30))
    for cx in (0, 512):
        c.rect(cx, 0, cx + 6, SIZE, (56, 60, 66))
        for by in (190, 834):
            c.circle(cx + 26, by, 11, (220, 224, 228))
            c.circle(cx + 26, by, 8, (96, 102, 108))
    c.save("term_drain_slab_1k.png")


def bake_road_paint_and_stencils():
    paint = CanvasRGB(SIZE, SIZE, (242, 242, 238))
    paint.add_tileable_noise(919, amplitude=4)
    paint.save("term_road_paint_1k.png")

    # Base 4x4 Zone A charcoal paver background
    atlas = make_zone_a_pavers(101, with_joints=False)
    cell = 256
    # Cell 14 (col=2, row=3): Yellow ribbed tactile guide strip (directional ribs!)
    x0, y0 = 2 * cell, 3 * cell
    atlas.rect(x0, y0, x0 + cell, y0 + cell, (224, 186, 48))
    for rx in range(x0 + 14, x0 + cell, 32):
        atlas.rect(rx, y0 + 6, rx + 12, y0 + cell - 6, (248, 218, 92))
        atlas.rect(rx + 12, y0 + 6, rx + 17, y0 + cell - 6, (164, 132, 28))
    atlas.rect(x0, y0 + 126, x0 + cell, y0 + 130, (158, 126, 26))

    # Cell 15 (col=3, row=3): Darker beige granite border band + brushed metal expansion strip
    x0, y0 = 3 * cell, 3 * cell
    atlas.rect(x0, y0, x0 + cell, y0 + cell, (182, 166, 140))
    for gy in range(y0 + 64, y0 + cell, 64):
        atlas.rect(x0, gy, x0 + cell, gy + 3, (116, 102, 82))
    atlas.rect(x0 + 114, y0, x0 + 142, y0 + cell, (188, 194, 200))
    atlas.rect(x0 + 124, y0, x0 + 132, y0 + cell, (64, 68, 72))

    out_path = os.path.join(OUT_DIR, "term_bay_ground_numbers_1k.png")
    atlas.save("term_bay_ground_numbers_1k.png")

    # Use system ImageMagick `convert` to stamp crisp Oswald typography & vector markings onto cells 0..13
    oswald = os.path.join(FONTS_DIR, "oswald.ttf")
    cmd = ["convert", out_path, "-font", oswald, "-fill", "#F2F3F0", "-stroke", "none"]
    # Cells 0..9: Bay numbers 1..10 with framed white bay boxes
    for idx in range(10):
        col, row = idx % 4, idx // 4
        x0, y0 = col * cell, row * cell
        cx, cy = x0 + cell // 2, y0 + cell // 2
        cmd += [
            "-fill", "none", "-stroke", "#E8EBE8", "-strokewidth", "7",
            "-draw", f"roundrectangle {x0+22},{y0+22} {x0+cell-22},{y0+cell-22} 20,20",
            "-fill", "#F2F3F0", "-stroke", "none", "-pointsize", "145",
            "-draw", f"text {cx - (38 if idx < 9 else 72)},{cy + 52} '{idx + 1}'"
        ]
    # Cell 10 (col=2, row=2): Directional arrow
    x0, y0 = 2 * cell, 2 * cell
    cx = x0 + cell // 2
    cmd += [
        "-fill", "#F2F3F0", "-stroke", "none",
        "-draw", f"polygon {cx},{y0+24} {cx+68},{y0+114} {cx+26},{y0+114} {cx+26},{y0+232} {cx-26},{y0+232} {cx-26},{y0+114} {cx-68},{y0+114}"
    ]
    # Cell 11 (col=3, row=2): "BUS ONLY"
    x0, y0 = 3 * cell, 2 * cell
    cmd += [
        "-pointsize", "64",
        "-draw", f"text {x0+74},{y0+104} 'BUS'",
        "-draw", f"text {x0+58},{y0+192} 'ONLY'"
    ]
    # Cell 12 (col=0, row=3): "STOP" + stop line bar
    x0, y0 = 0, 3 * cell
    cmd += [
        "-draw", f"rectangle {x0+16},{y0+24} {x0+cell-16},{y0+50}",
        "-pointsize", "92",
        "-draw", f"text {x0+34},{y0+185} 'STOP'"
    ]
    # Cell 13 (col=1, row=3): Hatched yellow safety zone near gate
    x0, y0 = 1 * cell, 3 * cell
    cmd += [
        "-fill", "none", "-stroke", "#EEC63E", "-strokewidth", "10",
        "-draw", f"rectangle {x0+10},{y0+10} {x0+cell-10},{y0+cell-10}",
        "-strokewidth", "14",
        "-draw", f"line {x0+14},{y0+74} {x0+74},{y0+14}",
        "-draw", f"line {x0+14},{y0+144} {x0+144},{y0+14}",
        "-draw", f"line {x0+14},{y0+214} {x0+214},{y0+14}",
        "-draw", f"line {x0+54},{y0+242} {x0+242},{y0+54}",
        "-draw", f"line {x0+124},{y0+242} {x0+242},{y0+124}",
        "-draw", f"line {x0+194},{y0+242} {x0+242},{y0+194}",
    ]
    cmd.append(out_path)
    subprocess.run(cmd, check=True)
    print(f"Stamped vector typography into {out_path}")


def main():
    os.makedirs(OUT_DIR, exist_ok=True)
    apron = bake_zone_a_apron()
    bake_zone_a_bay(apron)
    bake_zone_b_footpath_pavers()
    bake_stone_cladding()
    bake_composite_acm_cladding()
    bake_glass_curtain_wall()
    bake_standing_seam_roof()
    bake_structural_steel()
    bake_zone_b_platform_granite()
    bake_modern_concourse_storefront()
    bake_architectural_louvre_screen()
    bake_stainless_drain_grating()
    bake_road_paint_and_stencils()
    print("Done baking all 14 airport-grade 1K terminal PBR textures.")


if __name__ == "__main__":
    main()
