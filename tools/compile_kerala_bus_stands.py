#!/usr/bin/env python3
"""
Build the entry-relative KBS1 meshes (`app/src/main/assets/kerala_bus_stands.bin`),
the two 1024 px terminal atlases (`term_architecture_atlas.png`, `term_ground_atlas.png`),
and updated `app/src/main/assets/terminals.json` for all 7 Thrissur District Bus Terminals.

Pure Python 3 stdlib + ImageMagick (`convert`) implementation.
Enforces:
  - Strict 80m x 50m maximum compact site dimensions on all 7 stands
  - Strict Two-Zone Tile System (Zone A dark charcoal 1.0m x 1.0m heavy-duty concrete pavers;
    Zone B warm cream-beige 1.2m x 0.6m polished granite/porcelain + running-bond beige footpaths)
  - 70m two-storey airport-grade glass curtain-wall terminal building with stone/composite cladding,
    cantilevered fascia with hidden LED strip, double-height glass portal, concourse interior,
    first-floor offices & glass balcony, rooftop AC behind louvred screen, and 3D backlit bilingual letters
  - 70m x 22m x 5.55m continuous modern steel canopy with slender columns every 6m, base plates,
    bolts, cladding sleeves, yellow-black bollards, exposed trusses, standing-seam roof, skylight strips,
    warm recessed linear LEDs, hanging bay boards (1-10), amber LED destination displays, cable trays,
    sprinkler pipes, speakers, CCTV domes, and ceiling fans
  - 10 bays (4m x 14m) with wheel stoppers, stainless linear slot drain grating, painted bay numbers,
    directional arrows, STOP & BUS ONLY markings, hatched gate zones, and 100% collision-free clearance
  - Rich passenger & driver environment: 3-4 seat brushed stainless benches, glass route displays,
    stainless dual recycling bins, drinking water stations, fire hose cabinets, indoor pots,
    wall clocks, ticket booths, and 26 low-poly stylised passengers & staff per stand
  - Unique identity, layout (Straight, L-shaped, Curved Arc), roof profile, and architectural motif
    per stand
"""

import json
import math
import os
import random
import struct
import subprocess
import zlib
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets"
FONTS = ROOT / "app/src/main/res/font"

# BuildingAtlasLayers indices (from KeralaBuildingAtlasBaker.kt)
L_ZONE_A_APRON = 79       # term_apron_concrete_1k.png (Zone A 1m x 1m dark charcoal pavers)
L_ZONE_A_BAY = 80         # term_bay_concrete_1k.png   (Zone A 1m x 1m dark charcoal pavers + tyre wear)
L_ZONE_B_FOOTPATH = 81    # term_wall_cream_1k.png     (Zone B running-bond beige footpath pavers)
L_STONE_CLAD = 82         # term_wall_ochre_1k.png     (Honed limestone/travertine stone cladding + bolts)
L_ACM_CLAD = 83           # term_wall_green_1k.png     (Brushed metallic ACM composite cladding)
L_CURTAIN_GLASS = 84      # term_wall_bluegrey_1k.png  (2-storey reflective glass curtain wall + mullions)
L_STANDING_ROOF = 85      # term_corrugated_roof_1k.png(Standing-seam architectural metal roof)
L_STRUCT_STEEL = 86       # term_painted_steel_1k.png  (Dark powder-coated structural steel)
L_ZONE_B_GRANITE = 87     # term_platform_paver_1k.png (Zone B 1.2m x 0.6m cream-beige polished granite)
L_CONCOURSE_GLASS = 88    # term_shop_shutter_open_1k.png (Frameless glass concourse retail/counter)
L_LOUVRE_SCREEN = 89      # term_shop_shutter_closed_1k.png (Architectural horizontal louvre screen)
L_STAINLESS_DRAIN = 90    # term_drain_slab_1k.png     (Brushed stainless linear slot drain grating)
L_ROAD_PAINT = 91         # term_road_paint_1k.png     (Crisp white thermoplastic paint)
L_STENCILS = 92           # term_bay_ground_numbers_1k.png (4x4 stencil atlas on Zone A charcoal)
ARCH = 93                 # term_architecture_atlas.png
GROUND = 94               # term_ground_atlas.png

CUTOUT, GLOSS, EMIT, ROUGH = 1, 2, 4, 8
PITCH, BAY, PLAT_EDGE, DECK, REAR = 4.2, 14.0, 14.75, 20.6, 25.0
GATE_PILLAR_X = 5.75
GATE_OPENING_HALF = 5.95
SOFFIT = 5.55
ROAD_Y = 0.06


@dataclass(frozen=True)
class Design:
    prefix: str
    yaw: float
    left: float
    right: float
    depth: float
    layout: str
    roof: str
    palette: tuple
    shops: tuple
    gate: str
    mirror: bool = False
    shift: float = 0.0


# Compact district stands (up to 82.5m x 50m with >= 10.46m clear gates)
DESIGNS = (
    Design("triprayar", -math.pi / 2, -6.5, 76.0, 49.0, "straight", "flat_dark",
           ("2C353D", "C87D3B", "1E252B", "E6DFD3"),
           ("Ticket", "Enquiry", "Tea", "Snacks", "Pharmacy"), "arch", shift=1.25),
    Design("chavakkad", 0.0, -15.5, 63.5, 49.0, "L", "barrel_coastal",
           ("D8E2E6", "1F6E7A", "2B5B6C", "EBF0F2"),
           ("Ticket", "Enquiry", "Tea", "Snacks", "Bookstall"), "coastal"),
    Design("chalakudy", -math.pi / 2, -6.5, 76.0, 49.0, "arc", "sawtooth_green",
           ("D2DCD6", "2D6A4F", "234F3B", "E8EFEA"),
           ("Ticket", "Enquiry", "Tea", "Bookstall", "Pharmacy"), "green", shift=1.25),
    Design("guruvayur", 0.0, -76.0, 6.5, 49.0, "straight", "flat_tile_edge",
           ("E8DEC8", "B8863B", "5C3D1E", "F2ECE1"),
           ("Ticket", "Enquiry", "Flowers & Pooja", "Tea", "Snacks"), "carved", shift=-1.25),
    Design("sakthan", math.pi, -36.0, 44.0, 50.0, "straight", "flat_white",
           ("2B3D52", "5C768D", "1C2836", "EAEFF2"),
           ("Ticket", "Enquiry", "Tea", "Bookstall", "Pharmacy", "Recharge"), "kerala", shift=4.0),
    Design("vadakke", 0.0, -63.5, 15.5, 49.0, "L", "sawtooth_brick",
           ("7C3F38", "C9A97E", "4A2521", "EFE7DC"),
           ("Ticket", "Enquiry", "Tea", "Snacks", "Flowers"), "gopuram", mirror=True),
    Design("shoranur", -math.pi / 2, -71.0, 9.0, 49.0, "arc", "barrel_rail",
           ("DCE0E4", "9E3B33", "2A323B", "ECEFF2"),
           ("Ticket", "Enquiry", "Tea", "Bookstall", "Pharmacy"), "rail"),
    Design("angamaly", -math.pi / 2, -6.5, 76.0, 49.0, "straight", "sawtooth_copper",
           ("E8DEC8", "C9A97E", "4A2521", "EFE7DC"),
           ("Ticket", "Enquiry", "Tea", "Bookstall", "Pharmacy"), "arch", shift=1.25),
    Design("munnar", 0.0, -6.5, 76.0, 49.0, "arc", "estate_gable",
           ("D2DCD6", "2D6A4F", "1E252B", "E8EFEA"),
           ("Ticket", "Enquiry", "Tea", "Snacks", "Bookstall"), "green", shift=1.25),
    Design("ottapalam", 0.0, -6.5, 76.0, 49.0, "straight", "flat_terracotta",
           ("E9DFD1", "A84A28", "3B231A", "F4EFE6"),
           ("Ticket", "Enquiry", "Tea", "Snacks", "Bookstall"), "kerala", shift=1.25),
    Design("thiruvilwamala", -math.pi / 2, -6.5, 76.0, 49.0, "arc", "temple_gable",
           ("EFE7D4", "B67A2E", "3C3124", "F6F1E5"),
           ("Ticket", "Enquiry", "Flowers & Pooja", "Tea", "Snacks"), "carved", shift=1.25),
    Design("palakkad", 0.0, -6.5, 76.0, 49.0, "straight", "barrel_civic",
           ("DDE5EA", "1F5E78", "1B2D3E", "EEF3F6"),
           ("Ticket", "Enquiry", "Tea", "Bookstall", "Pharmacy", "Recharge"), "arch", shift=1.25),
)

SHOP_TITLES = (
    "Tea", "Snacks", "Bookstall", "Pharmacy", "Ticket", "Enquiry",
    "Recharge", "Flowers", "Flowers & Pooja", "Fish Snacks", "Toilets",
    "Drinking Water", "ENTRY", "EXIT", "Arrivals / Departures", "Railway Link"
)

WHITE, STEEL, GLASS, ROOF, TILE, SHUTTER, WOOD, LED, BLACK, GOLD = range(28, 38)
LEAF, LEAF_LIGHT, LEAF_DARK, CONCRETE, WATER, OCHRE, CRATE, RED = range(38, 46)
SOIL, HEDGE, CREAM, BRICK, GRILLE, CLOCK = range(46, 52)
LEAF_INNER, LEAF_OLIVE, LEAF_GOLD, GULMOHAR_FLOWERS, PALM_BARK, BLOSSOMS, TREE_BARK = range(52, 59)

ASPHALT, ASPHALT_SHADOW, TRACKS, PAVER, PAVER_COOL, TACTILE, PAINT, SAFETY, KERB, GRASS, WALK = range(11)
TURF = (GRASS, 11, 12, 13)
TURF_EDGE, DAMP_SOIL, LITTER_SOIL = 14, 30, 31
PLANTER_HEIGHT = 0.22

TREE_SPECIES = {
    "coconut": (7.4, 0.24, 2.65, 1.0),
    "mango": (6.4, 0.34, 2.4, 2.55),
    "rain tree": (6.7, 0.38, 3.2, 1.68),
    "jackfruit": (7.3, 0.28, 1.78, 2.66),
    "banyan": (7.0, 0.45, 3.25, 2.15),
    "neem": (6.2, 0.27, 2.12, 2.18),
    "gulmohar": (5.9, 0.32, 2.92, 1.52),
}
STAND_TREES = {
    "triprayar": ("banyan", "neem", "coconut", "mango", "gulmohar", "jackfruit"),
    "chavakkad": ("coconut", "rain tree", "coconut", "neem", "coconut"),
    "chalakudy": ("rain tree", "neem", "jackfruit", "gulmohar", "mango"),
    "guruvayur": ("banyan", "mango", "neem", "coconut", "jackfruit"),
    "sakthan": ("gulmohar", "rain tree", "neem", "mango", "jackfruit"),
    "vadakke": ("mango", "neem", "banyan", "gulmohar", "jackfruit"),
    "shoranur": ("rain tree", "jackfruit", "neem", "gulmohar", "banyan"),
    "ottapalam": ("rain tree", "mango", "coconut", "neem", "jackfruit"),
    "thiruvilwamala": ("banyan", "mango", "coconut", "neem", "gulmohar"),
    "palakkad": ("rain tree", "neem", "gulmohar", "jackfruit", "coconut"),
}
FOLIAGE_SPECIES = ("rain tree", "mango", "jackfruit", "banyan", "neem", "gulmohar", "coconut")


def rgb(hex_str: str) -> tuple:
    return tuple(bytes.fromhex(hex_str))


def write_png_rgb(path: Path, width: int, height: int, rgb_bytes: bytearray):
    path.parent.mkdir(parents=True, exist_ok=True)
    stride = width * 3
    raw_rows = bytearray((stride + 1) * height)
    pos = 0
    src = 0
    for _ in range(height):
        raw_rows[pos] = 0
        raw_rows[pos + 1:pos + 1 + stride] = rgb_bytes[src:src + stride]
        pos += stride + 1
        src += stride

    def chunk(tag: bytes, data: bytes) -> bytes:
        crc = zlib.crc32(tag)
        crc = zlib.crc32(data, crc) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    idat = zlib.compress(bytes(raw_rows), level=6)
    with path.open("wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n")
        f.write(chunk(b"IHDR", ihdr))
        f.write(chunk(b"IDAT", idat))
        f.write(chunk(b"IEND", b""))


class PixelAtlas:
    def __init__(self, fill=(36, 49, 58)):
        self.w = 1024
        self.h = 1024
        self.buf = bytearray(bytes(fill) * (1024 * 1024))

    def set_px(self, x: int, y: int, col: tuple):
        if 0 <= x < 1024 and 0 <= y < 1024:
            idx = (y * 1024 + x) * 3
            self.buf[idx] = max(0, min(255, int(col[0])))
            self.buf[idx + 1] = max(0, min(255, int(col[1])))
            self.buf[idx + 2] = max(0, min(255, int(col[2])))

    def get_px(self, x: int, y: int) -> tuple:
        idx = (y * 1024 + x) * 3
        return self.buf[idx], self.buf[idx + 1], self.buf[idx + 2]

    def rect(self, x0: int, y0: int, x1: int, y1: int, col: tuple):
        x0, x1 = max(0, min(1024, int(x0))), max(0, min(1024, int(x1)))
        y0, y1 = max(0, min(1024, int(y0))), max(0, min(1024, int(y1)))
        if x1 <= x0 or y1 <= y0:
            return
        r, g, b = max(0, min(255, int(col[0]))), max(0, min(255, int(col[1]))), max(0, min(255, int(col[2])))
        span = bytes((r, g, b)) * (x1 - x0)
        slen = len(span)
        for y in range(y0, y1):
            i0 = (y * 1024 + x0) * 3
            self.buf[i0:i0 + slen] = span

    def noise_rect(self, rect_xy: tuple, col: tuple, seed: int, spread: int = 3):
        x0, y0, x1, y1 = rect_xy
        rng = random.Random(seed)
        r0, g0, b0 = col
        for y in range(y0, y1):
            i_row = y * 1024 * 3
            for x in range(x0, x1):
                d = int(rng.gauss(0, spread) + 1.5 * math.sin(x * 0.18 + y * 0.12))
                idx = i_row + x * 3
                self.buf[idx] = max(0, min(255, r0 + d))
                self.buf[idx + 1] = max(0, min(255, g0 + d))
                self.buf[idx + 2] = max(0, min(255, b0 + d))

    def line(self, x0: float, y0: float, x1: float, y1: float, col: tuple, width: int = 1):
        steps = int(max(1, math.hypot(x1 - x0, y1 - y0) * 1.5))
        hw = max(0, width // 2)
        for s in range(steps + 1):
            t = s / steps
            px, py = int(round(x0 + (x1 - x0) * t)), int(round(y0 + (y1 - y0) * t))
            if hw == 0:
                self.set_px(px, py, col)
            else:
                self.rect(px - hw, py - hw, px + hw + 1, py + hw + 1, col)

    def circle(self, cx: float, cy: float, r: float, col: tuple):
        icx, icy, ir = int(round(cx)), int(round(cy)), int(max(1, round(r)))
        r2 = ir * ir
        for y in range(icy - ir, icy + ir + 1):
            dy = y - icy
            dx = int(math.isqrt(max(0, r2 - dy * dy)))
            self.rect(icx - dx, y, icx + dx + 1, y + 1, col)

    def polygon(self, pts: list, col: tuple):
        ys = [int(round(p[1])) for p in pts]
        y_min, y_max = max(0, min(ys)), min(1023, max(ys))
        n = len(pts)
        for y in range(y_min, y_max + 1):
            xs = []
            for i in range(n):
                x1, y1 = pts[i]
                x2, y2 = pts[(i + 1) % n]
                if (y1 <= y < y2) or (y2 <= y < y1):
                    xs.append(x1 + (y - y1) * (x2 - x1) / (y2 - y1))
            xs.sort()
            for k in range(0, len(xs) - 1, 2):
                self.rect(int(round(xs[k])), y, int(round(xs[k + 1])) + 1, y + 1, col)


def title_rect(index):
    if index >= 9:
        y = 512 + (index - 9) * 84
        return 0, y, 448, y + 84
    if index >= 7:
        y = 768 + (index - 7) * 112
        return 0, y, 448, y + 84
    return 0, index * 58, 448, index * 58 + 58


def destination_rect(index, number):
    if index >= 9:
        x = 448 + ((number - 1) % 5) * 115
        y = 512 + (index - 9) * 84 + ((number - 1) // 5) * 40
        return x, y, x + 115, y + 40
    if index >= 7:
        x = 448 + ((number - 1) % 5) * 115
        y = 768 + (index - 7) * 112 + ((number - 1) // 5) * 40
        return x, y, x + 115, y + 40
    col, row = (number - 1) % 5, index * 2 + (number - 1) // 5
    return 448 + 115 * col, 24 * row, 448 + 115 * (col + 1), 24 * (row + 1)


def facility_rect(index):
    col, row = index % 4, index // 4
    return 112 * col, 408 + 38 * row, 112 * (col + 1), 408 + 38 * (row + 1)


def arrival_rect(index):
    return 448 + 192 * (index % 3), 338 + 72 * (index // 3), 640 + 192 * (index % 3), 410 + 72 * (index // 3)


def tile_rect(index, layer):
    start, size, columns = (576, 64, 16) if layer == ARCH else (0, 128, 8)
    x, y = index % columns * size, start + index // columns * size
    return x, y, x + size, y + size


def foliage_rect(slot):
    return slot * 128, 852, (slot + 1) * 128, 980


def uv(rect, pad=2):
    a, b, c, d = rect
    return (a + pad) / 1024, (b + pad) / 1024, (c - pad) / 1024, (d - pad) / 1024


def material(index, layer=ARCH, flags=0):
    return layer, flags, uv(tile_rect(index, layer))


def board(rect, flags=0):
    if rect[1] >= 512 and rect[3] - rect[1] in (40, 84):
        return GROUND, flags, uv(rect)
    return ARCH, flags, uv(rect)


def pbr_mat(layer, u0=0.0, v0=0.0, u1=1.0, v1=1.0, flags=0):
    """Full 1024x1024 dedicated PBR texture layer (79..92) with custom UV tiling."""
    return layer, flags, (u0, v0, u1, v1)


def stencil_mat(cell_idx: int, flags=0):
    """Samples one 256x256 cell from Layer 92 (term_bay_ground_numbers_1k.png 4x4 grid)."""
    col, row = cell_idx % 4, cell_idx // 4
    pad = 0.004
    return L_STENCILS, flags, (col * 0.25 + pad, row * 0.25 + pad, (col + 1) * 0.25 - pad, (row + 1) * 0.25 - pad)


def make_foliage_tiles(atlas: PixelAtlas):
    """Generates procedural alpha-cutout foliage cards (coverage in blue channel = 255)."""
    palettes = ((49, 86), (53, 81), (40, 69), (58, 87), (63, 94), (50, 84), (65, 93))
    for slot, (red, green) in enumerate(palettes):
        x0, y0, x1, y1 = foliage_rect(slot)
        atlas.rect(x0, y0, x1, y1, (red, green, 0))
        rng = random.Random(724 + slot)

        def leaf(base, tip, width, shade):
            ax, ay = x0 + base[0], y0 + base[1]
            bx, by = x0 + tip[0], y0 + tip[1]
            dx, dy = bx - ax, by - ay
            length = max(1.0, math.hypot(dx, dy))
            nx, ny = -dy / length * width, dx / length * width
            color = (red + shade, green + shade, 255)
            outline = [
                (ax, ay),
                (ax + 0.28 * dx + 0.77 * nx, ay + 0.28 * dy + 0.77 * ny),
                (ax + 0.55 * dx + nx, ay + 0.55 * dy + ny),
                (ax + 0.78 * dx + 0.50 * nx, ay + 0.78 * dy + 0.50 * ny),
                (bx, by),
                (ax + 0.76 * dx - 0.55 * nx, ay + 0.76 * dy - 0.55 * ny),
                (ax + 0.47 * dx - nx, ay + 0.47 * dy - ny),
                (ax + 0.22 * dx - 0.73 * nx, ay + 0.22 * dy - 0.73 * ny),
            ]
            atlas.polygon(outline, color)
            atlas.polygon(outline[:5], (red + shade + 7, green + shade + 10, 255))
            atlas.line(ax + dx * 0.10, ay + dy * 0.10, ax + dx * 0.92, ay + dy * 0.92,
                       (red + shade + 18, green + shade + 20, 255), 1)

        if slot == 6:
            atlas.line(x0 + 2, y0 + 64, x0 + 126, y0 + 64, (86, 103, 255), 3)
            for side in (-1, 1):
                for j in range(6):
                    lx = 4 + j * 19
                    leaf((lx, 64), (min(125, lx + 21), 64 + side * rng.randint(43, 60)),
                         rng.uniform(4, 6), rng.randrange(-11, 20))
        else:
            fine = slot in (0, 4, 5)
            atlas.line(x0 + 60, y0 + 117, x0 + 64, y0 + 82, (79, 100, 255), 2)
            atlas.line(x0 + 64, y0 + 82, x0 + 62, y0 + 47, (79, 100, 255), 2)
            atlas.line(x0 + 62, y0 + 47, x0 + 68, y0 + 12, (79, 100, 255), 2)
            for side in (-1, 1):
                for j in range(4):
                    ly = 99 - j * 23
                    end_x = 64 + side * rng.uniform(28, 41)
                    end_y = ly - rng.uniform(7, 20)
                    atlas.line(x0 + 63, y0 + ly, x0 + end_x, y0 + end_y, (73, 95, 255), 2)
                    for k in range(5 if fine else 3):
                        s = 0.29 + k * (0.15 if fine else 0.23)
                        px, py = 63 + (end_x - 63) * s, ly + (end_y - ly) * s
                        direction = -1 if k % 2 == 0 else 1
                        leaf((px, py), (px + side * rng.uniform(8, 17), py + direction * rng.uniform(9, 19)),
                             rng.uniform(3.4, 6.5) if fine else rng.uniform(5.2, 9.1), rng.randrange(-12, 23))
            leaf((63, 31), (68, 4), 5 if fine else 9, 16)
    # Slot 7: Sleek architectural vertical grille/railing cutout
    x0, y0, x1, y1 = foliage_rect(7)
    atlas.rect(x0, y0, x1, y1, (48, 56, 0))
    for x in (16, 48, 80, 112):
        atlas.rect(x0 + x - 2, y0, x0 + x + 2, y1, (48, 56, 255))


def make_atlases(specs):
    arch = PixelAtlas((36, 49, 58))
    im_cmds = ["-gravity", "NorthWest"]

    def im_centered_box(w: int, h: int, x0: int, y0: int, text: str, pt: int, fg_hex: str, shadow_hex: str = "#070B10"):
        return [
            "(", "-size", f"{w}x{h}", "xc:none",
            "-gravity", "Center",
            "-fill", shadow_hex, "-pointsize", str(pt), "-annotate", "+2+2", text,
            "-fill", fg_hex, "-pointsize", str(pt), "-annotate", "+0+0", text,
            ")",
            "-gravity", "NorthWest", "-geometry", f"+{x0}+{y0}", "-composite"
        ]

    for index, (spec, design) in enumerate(zip(specs, DESIGNS)):
        for offset, color in enumerate(design.palette):
            slot = index * 4 + offset
            rect = tile_rect(slot, ARCH)
            arch.noise_rect(rect, rgb(color), slot, 2)
        rect = title_rect(index)
        x0, y0, x1, y1 = rect
        # Deep luxury architectural dark slate/bronze backing with brushed gold trim rails
        base_rgb = rgb(design.palette[2])
        dark_bg = (max(14, base_rgb[0] // 2), max(18, base_rgb[1] // 2), max(24, base_rgb[2] // 2))
        arch.noise_rect(rect, dark_bg, 900 + index, 2)
        # Top & bottom brushed champagne-gold metallic accent bars + inner frame
        arch.rect(x0 + 6, y0 + 3, x1 - 6, y0 + 5, (238, 198, 124))
        arch.rect(x0 + 6, y1 - 6, x1 - 6, y1 - 3, (238, 198, 124))
        arch.rect(x0 + 6, y0 + 5, x0 + 8, y1 - 6, (186, 152, 92))
        arch.rect(x1 - 8, y0 + 5, x1 - 6, y1 - 6, (186, 152, 92))
        title_text = spec["englishName"].upper()
        title_pt = 26 if len(title_text) > 24 else (29 if len(title_text) > 19 else 32)
        im_cmds += im_centered_box(x1 - x0, y1 - y0 - 2, x0, y0, title_text, title_pt, "#FFF7E8", "#05080C")

        for bay in spec["bays"]:
            number = bay["bayNumber"]
            a, b, c, d = destination_rect(index, number)
            arch.rect(a, b, c - 1, d - 1, (16, 20, 26))
            arch.rect(a + 2, b + 2, a + 25, d - 3, (224, 154, 36))
            dest = bay["destinations"][0].upper()[:11]
            im_cmds += [
                "+gravity",
                "-fill", "#10141A", "-pointsize", "14",
                "-draw", f"text {a + (9 if number < 10 else 5)},{b + 17} '{number}'",
                "-fill", "#FFD26A", "-pointsize", "13",
                "-draw", f"text {a + 29},{b + 17} '{dest}'"
            ]
        a, b, c, d = arrival_rect(index)
        arch.rect(a, b, c - 1, d - 1, (16, 24, 30))
        arch.rect(a + 2, b + 2, c - 2, b + 20, (32, 52, 68))
        im_cmds += [
            "+gravity",
            "-fill", "#FFF4E0", "-pointsize", "13",
            "-draw", f"text {a + 14},{b + 16} 'LIVE DEPARTURES - BAYS 1-10'"
        ]
        for i, bay in enumerate(spec["bays"][:3]):
            row_txt = f"{i + 1:02d}  {bay['destinations'][0].upper()[:10]:10s}  {'BOARDING' if i == 0 else 'ON TIME'}"
            im_cmds += [
                "+gravity",
                "-fill", "#FFB84D" if i > 0 else "#7EFF9E", "-pointsize", "12",
                "-draw", f"text {a + 10},{b + 34 + i * 16} '{row_txt}'"
            ]

    fac_bgs = ("1F303D", "2A3B4C", "203E4A", "1D4A3F", "1A334A", "1A334A",
               "243F4D", "3B2E40", "4A3525", "224247", "1C394A", "184857",
               "0D7A3E", "C82518", "172533", "7A5414")
    for index, title in enumerate(SHOP_TITLES):
        a, b, c, d = facility_rect(index)
        arch.rect(a, b, c - 1, d - 1, rgb(fac_bgs[index % len(fac_bgs)]))
        if index in (12, 13):
            # Crisp white architectural border frame on ENTRY (emerald) & EXIT (crimson) signs
            arch.rect(a + 3, b + 3, c - 4, b + 5, (250, 252, 250))
            arch.rect(a + 3, d - 6, c - 4, d - 4, (250, 252, 250))
            arch.rect(a + 3, b + 3, a + 5, d - 4, (250, 252, 250))
            arch.rect(c - 6, b + 3, c - 4, d - 4, (250, 252, 250))
        else:
            arch.rect(a + 3, d - 5, c - 4, d - 3, (238, 198, 120))
        pt = 23 if index in (12, 13) else (10 if len(title) > 16 else (13 if len(title) > 12 else 16))
        fg = "#FFFFFF" if index in (12, 13) else "#FFF6E6"
        im_cmds += im_centered_box(c - a - 1, d - b - 2, a, b, title.upper(), pt, fg, "#080C10")

    colors = (
        "F4F1EA", "384650", "5A7A8C", "9AA6AC", "8E4C3E", "586064", "7A563E",
        "FFF5D6", "1C2228", "C8A452", "3E643A", "5E7E46", "2E4A30", "B6B4A8",
        "589E9A", "C28C44", "B4926C", "C8382E", "685848", "46663E", "E2D8C0",
        "7A4E42", "686E68", "EFEAD6", "283E28", "688642", "80984C",
        "466436", "766E5C", "467042", "665A50"
    )
    for index, color in enumerate(colors, WHITE):
        rect = tile_rect(index, ARCH)
        arch.noise_rect(rect, rgb(color), index, 2)
        x, y, _, _ = rect
        if index == GLASS:
            arch.polygon([(x, y + 33), (x + 61, y + 2), (x + 63, y + 20), (x, y + 50)], (118, 152, 168))
        elif index == CLOCK:
            arch.circle(x + 32, y + 32, 28, (38, 44, 52))
            arch.circle(x + 32, y + 32, 24, (242, 238, 228))
            arch.line(x + 32, y + 32, x + 32, y + 14, (28, 34, 40), 3)
            arch.line(x + 32, y + 32, x + 46, y + 32, (28, 34, 40), 2)

    make_foliage_tiles(arch)
    arch_path = ASSETS / "terminal_pbr/term_architecture_atlas.png"
    write_png_rgb(arch_path, 1024, 1024, arch.buf)
    subprocess.run(
        ["convert", str(arch_path), "-font", str(FONTS / "oswald.ttf"), "-stroke", "none"] + im_cmds + [str(arch_path)],
        check=True
    )
    print(f"Wrote {arch_path}")

    # -----------------------------------------------------------------------
    # Ground Atlas (Layer 94): Strictly calibrated to the Two-Zone Tile System!
    #   Slots 0..2 (ASPHALT, ASPHALT_SHADOW, TRACKS): Zone A dark charcoal pavers
    #   Slots 3, 4, 10 (PAVER, PAVER_COOL, WALK): Zone B warm cream-beige granite & pavers
    #   Slots 5, 7 (TACTILE, SAFETY): Crisp yellow tactile & platform safety edge
    #   Slot 6 (PAINT): Crisp white thermoplastic marking paint
    #   Slot 8 (KERB): Clean architectural stone platform kerb
    # -----------------------------------------------------------------------
    ground = PixelAtlas((58, 62, 66))
    g_colors = (
        "3A3E42", "34383C", "303438", "96694F", "857866", "E2BA32", "F2F3EE",
        "EBB821", "8A8478", "4E6E3E", "96694F"
    )
    for i, color in enumerate(g_colors):
        ground.noise_rect(tile_rect(i, GROUND), rgb(color), 110 + i, 3)

    for slot in (*TURF, TURF_EDGE, DAMP_SOIL, LITTER_SOIL):
        rect = tile_rect(slot, GROUND)
        col = (68, 56, 44) if slot in (DAMP_SOIL, LITTER_SOIL) else (62, 92, 46)
        ground.noise_rect(rect, col, 670 + slot, 5)

    # Canonical interlocking terracotta & warm-grey pavers on PAVER, PAVER_COOL, WALK
    paver_rng = random.Random(4209)
    for i in (PAVER, PAVER_COOL, WALK):
        x, y, _, _ = tile_rect(i, GROUND)
        rh, cw = 16, 32
        for r in range(8):
            ry0 = y + r * rh
            off = 16 if (r % 2 == 1) else 0
            for c_idx in range(-1, 5):
                bx0 = max(x, x + c_idx * cw + off)
                bx1 = min(x + 128, x + (c_idx + 1) * cw + off)
                if bx1 <= bx0:
                    continue
                col = (150, 105, 79) if paver_rng.random() >= 0.48 else (133, 120, 102)
                ground.rect(bx0, ry0, bx1, ry0 + rh, col)
                if bx0 > x:
                    ground.rect(bx0, ry0, min(bx1, bx0 + 2), ry0 + rh, (61, 56, 51))
            ground.rect(x, ry0, x + 128, ry0 + 2, (61, 56, 51))

    # Ribbed tactile blisters on TACTILE
    x, y, _, _ = tile_rect(TACTILE, GROUND)
    for rx in range(12, 120, 20):
        ground.rect(x + rx, y + 6, x + rx + 8, y + 122, (248, 218, 86))
        ground.rect(x + rx + 8, y + 6, x + rx + 11, y + 122, (168, 134, 24))

    g_cmds = []
    for number in range(1, 11):
        rect = tile_rect(15 + number, GROUND)
        ground.noise_rect(rect, rgb("363A3E"), 160 + number, 2)
        x0, y0, _, _ = rect
        g_cmds += [
            "-fill", "#F2F3EE", "-pointsize", "74",
            "-draw", f"text {x0 + (44 if number < 10 else 24)},{y0 + 92} '{number}'"
        ]
    for i, sign in enumerate((1, -1, 0)):
        rect = tile_rect(27 + i, GROUND)
        x, y, _, _ = rect
        ground.noise_rect(rect, rgb("3A3E42"), 180 + i, 2)
        pts = [(50, 105), (50, 50), (35, 50), (64, 17), (93, 50), (78, 50), (78, 105)]
        angle = sign * math.pi / 2
        rot_pts = [
            (x + 64 + (a - 64) * math.cos(angle) - (b - 64) * math.sin(angle),
             y + 64 + (a - 64) * math.sin(angle) + (b - 64) * math.cos(angle))
            for a, b in pts
        ]
        ground.polygon(rot_pts, (240, 242, 236))

    ground_path = ASSETS / "terminal_pbr/term_ground_atlas.png"
    write_png_rgb(ground_path, 1024, 1024, ground.buf)
    subprocess.run(
        ["convert", str(ground_path), "-font", str(FONTS / "oswald.ttf"), "-stroke", "none"] + g_cmds + [str(ground_path)],
        check=True
    )
    print(f"Wrote {ground_path}")


def point(x, z, y=0.0):
    return x, y, z


def rotate(x, z, yaw):
    return x * math.cos(yaw) - z * math.sin(yaw), x * math.sin(yaw) + z * math.cos(yaw)


def frame(cx, cz, yaw=0.0):
    def apply(x, z, y=0.0):
        dx, dz = rotate(x, z, yaw)
        return cx + dx, y, cz + dz
    return apply


class Mesh:
    def __init__(self, name):
        self.name = name
        self.vertices = []
        self.indices = []

    def quad(self, pts, mat, ao=1.0, kind="face", normals=None):
        a, b, c, _ = pts
        ab = [b[i] - a[i] for i in range(3)]
        ac = [c[i] - a[i] for i in range(3)]
        normal = tuple(
            ac[(i + 1) % 3] * ab[(i + 2) % 3] - ac[(i + 2) % 3] * ab[(i + 1) % 3]
            for i in range(3)
        )
        length = math.sqrt(sum(n * n for n in normal))
        if length < 1e-7:
            return
        normal = tuple(n / length for n in normal)
        layer, flags, (u, v, U, V) = mat
        uv_coords = ((u, V), (U, V), (U, v), (u, v)) if kind == "face" else ((u, v), (U, v), (U, V), (u, V))
        colors = (ao,) * 4 if isinstance(ao, (int, float)) else ao
        start = len(self.vertices)
        triangle = c == pts[3]
        surface = pts[:3] if triangle else pts
        self.vertices.extend(
            (*p, *n, *tex, float((layer << 4) | flags), shade)
            for p, tex, shade, n in zip(surface, uv_coords, colors, normals or (normal,) * 4)
        )
        self.indices.extend(start + i for i in ((0, 1, 2) if triangle else (0, 1, 2, 0, 2, 3)))

    def plane(self, x0, z0, x1, z1, y, mat, ao=1.0, pose=None):
        coords = ((x0, z0), (x1, z0), (x1, z1), (x0, z1))
        self.quad([point(x, z, y) if pose is None else pose(x, z, y) for x, z in coords], mat, ao, "top")

    def box(self, x0, y0, z0, x1, y1, z1, mat, ao=0.9, pose=None, bottom=False):
        corners = ((x0, z0), (x1, z0), (x1, z1), (x0, z1))
        transform = point if pose is None else pose
        lo, hi = ([transform(x, z, y) for x, z in corners] for y in (y0, y1))
        for i in range(4):
            j = (i + 1) % 4
            self.quad((lo[i], lo[j], hi[j], hi[i]), mat, (ao, ao, 1.0, 1.0))
        self.quad(hi, mat, kind="top")
        if bottom:
            self.quad(hi if y0 == y1 else lo[::-1], mat, ao, "top")

    def panel(self, x, z, y, width, height, mat, pose=None):
        transform = point if pose is None else pose
        self.quad(
            (transform(x - width / 2, z, y), transform(x + width / 2, z, y),
             transform(x + width / 2, z, y + height), transform(x - width / 2, z, y + height)),
            mat
        )

    def tube(self, a, b, radius, end_radius, mat, sides=6, ao=0.9):
        axis = tuple(b[i] - a[i] for i in range(3))
        length = math.sqrt(sum(v * v for v in axis))
        if length < 0.001:
            return
        n = tuple(v / length for v in axis)
        basis = (1, 0, 0) if abs(n[0]) < 0.8 else (0, 0, 1)
        dot = sum(n[i] * basis[i] for i in range(3))
        u = tuple(basis[i] - dot * n[i] for i in range(3))
        length = math.sqrt(sum(v * v for v in u))
        u = tuple(v / length for v in u)
        v = tuple(n[(i + 1) % 3] * u[(i + 2) % 3] - n[(i + 2) % 3] * u[(i + 1) % 3] for i in range(3))
        for j in range(sides):
            ends = []
            for p, r, step in ((a, radius, j), (a, radius, j + 1), (b, end_radius, j + 1), (b, end_radius, j)):
                t = math.tau * step / sides
                ends.append(tuple(p[i] + r * (u[i] * math.cos(t) + v[i] * math.sin(t)) for i in range(3)))
            self.quad(ends[::-1], mat, (1.0, 1.0, ao, ao))

    def write(self, stream):
        name = self.name.encode()
        stream.write(struct.pack("<H", len(name)))
        stream.write(name)
        hx = max((abs(p[0]) for p in self.vertices), default=0.01)
        hz = max((abs(p[2]) for p in self.vertices), default=0.01)
        hy = max((p[1] for p in self.vertices), default=0.01)
        assert len(self.vertices) <= 65535, f"{self.name}: {len(self.vertices)} vertices > 65535"
        stream.write(struct.pack("<fffII", max(hx, 0.01), max(hz, 0.01), max(hy, 0.01),
                                 len(self.vertices), len(self.indices)))
        for p in self.vertices:
            stream.write(struct.pack("<10f", *p))
        stream.write(struct.pack(f"<{len(self.indices)}H", *self.indices))
        stream.write(struct.pack("<II", 0, 0))


class Wing:
    def __init__(self, count, pose, arc=False):
        self.count, self.pose, self.arc = count, pose, arc

    def shape(self, u, v, y=0.0):
        if not self.arc:
            return self.pose(u, v, y)
        radius = 62.0
        t = u / radius
        return self.pose((radius + v) * math.sin(t), (radius + v) * math.cos(t) - radius, y)

    def at(self, u):
        x, _, z = self.shape(u, 0)
        xx, _, zz = self.shape(u + 0.01, 0)
        return frame(x, z, math.atan2(zz - z, xx - x))

    def bounds(self, i):
        return (i - self.count / 2) * PITCH, (i + 1 - self.count / 2) * PITCH


def make_wings(design: Design):
    center = (design.left + design.right) / 2 + design.shift
    front = design.depth - REAR - 1.8  # ~22.2m circulation lane + 25.0m terminal depth
    if design.layout != "L":
        return [Wing(10, frame(center, front), design.layout == "arc")], None
    if design.mirror:
        corner = center - 12.5
        return [
            Wing(6, frame(corner + 3 * PITCH, front)),
            Wing(4, frame(corner, front - 2 * PITCH, math.pi / 2))
        ], (corner, front, -1)
    corner = center + 12.5
    return [
        Wing(6, frame(corner - 3 * PITCH, front)),
        Wing(4, frame(corner, front - 2 * PITCH, -math.pi / 2))
    ], (corner, front, 1)


PARTS = ("apron", "platform", "shops", "compound_wall", "canopy", "signs", "trees", "props", "building")


class Terminal:
    def __init__(self, index, spec, design: Design):
        self.index, self.spec, self.design = index, spec, design
        self.meshes = {part: Mesh(f"term_{design.prefix}_{part}_v2") for part in PARTS}
        self.boxes = []
        self.ceilings = []
        self.platform_polygons = []
        self.wings, self.corner = make_wings(design)
        palette = {7: (12,21,22,23), 8: (8,9,2,11), 9: (20,1,22,23), 10: (12,13,14,15), 11: (4,5,18,7)}.get(index, range(index*4,index*4+4))
        self.wall, self.accent, self.fascia, self.lining = map(material, palette)
        self.steel = pbr_mat(L_STRUCT_STEEL, 0, 0, 1, 1, GLOSS)
        self.white = material(WHITE)
        self.led = material(LED, flags=EMIT)
        self.entry = spec["entryPoint"]
        exit_point = spec["exitPoint"]
        ex, ez = rotate(exit_point["x"] - self.entry["x"], exit_point["z"] - self.entry["z"], -design.yaw)
        if design.layout == "L":
            # Place exit gate directly on the 52m-wide open circulation courtyard, 10.5m clear of wing[1]
            self.exit_x = -26.0 if design.mirror else 26.0
            self.exit_z = 0.0
        else:
            # Clamp exit_x safely inside the compact <= 80m width while preserving >= 20m gate separation
            self.exit_x = round(max(design.left + 7.0, min(design.right - 7.0, ex)), 3)
            self.exit_z = design.depth if ez > 10 else 0.0

    def world(self, x, z):
        dx, dz = rotate(x, z, self.design.yaw)
        return {"x": round(self.entry["x"] + dx, 4), "z": round(self.entry["z"] + dz, 4)}

    def collide(self, name, x0, z0, x1, z1, pose=point, material_id=0):
        x, _, z = pose((x0 + x1) / 2, (z0 + z1) / 2)
        xx, _, zz = pose((x0 + x1) / 2 + 1.0, (z0 + z1) / 2)
        self.boxes.append((
            name, x, z, abs(x1 - x0) / 2, abs(z1 - z0) / 2,
            math.atan2(zz - z, xx - x), material_id
        ))

    def band(self, mesh, wing, a, b, v0, v1, y, mat, ao=1.0):
        mesh.plane(a, v0, b, v1, y, mat, ao, wing.shape)

    def volume_footprint(self, wing, a, b, near, far):
        return [
            (x, z) for x, _, z in (
                wing.shape(u, v) for u, v in ((a, near), (b, near), (b, far), (a, far))
            )
        ]

    def roof_profile(self):
        """Modern steel-and-glass canopy roof profile with standing-seam panels & skylight strips."""
        style = self.design.roof
        roof_mat = pbr_mat(L_STANDING_ROOF, 0, 0, 2, 2, GLOSS)
        skylight_mat = material(GLASS, flags=GLOSS)
        if style.startswith("barrel"):
            return [
                (-1.2 + i * (REAR + 1.6) / 12,
                 5.95 + 1.15 * math.sin(math.pi * i / 12),
                 skylight_mat if i in (4, 8) else roof_mat)
                for i in range(13)
            ]
        if style.startswith("sawtooth"):
            return [
                (-1.2, 5.95, roof_mat), (5.5, 7.05, skylight_mat),
                (5.85, 5.95, roof_mat), (12.0, 7.00, skylight_mat),
                (12.35, 5.95, roof_mat), (18.2, 6.95, skylight_mat),
                (18.55, 5.95, roof_mat), (REAR + 0.4, 6.20, roof_mat)
            ]
        if style in ("estate_gable", "temple_gable"):
            peak = 8.45 if style == "temple_gable" else 8.92
            return [(-1.3, 5.92, material(TILE)), (0.4, 6.28, roof_mat),
                    (11.5, peak, roof_mat), (12.5, peak, skylight_mat),
                    (REAR+0.6, 6.1, roof_mat)]
        if style == "flat_terracotta":
            return [(-1.3, 5.95, material(TILE)), (1.5, 6.55, roof_mat),
                    (7.0, 6.50, skylight_mat), (9.5, 6.50, roof_mat),
                    (15.5, 6.45, skylight_mat), (REAR + 0.4, 6.32, material(TILE))]
        if style == "flat_tile_edge":
            return [
                (-1.3, 5.92, material(TILE)), (1.2, 6.62, roof_mat),
                (6.5, 6.45, skylight_mat), (8.5, 6.45, roof_mat),
                (15.0, 6.45, skylight_mat), (REAR + 0.4, 6.40, roof_mat)
            ]
        return [
            (-1.2, 6.08, self.fascia),
            (5.5, 6.22, roof_mat),
            (8.0, 6.26, skylight_mat),
            (14.5, 6.28, roof_mat),
            (17.0, 6.30, skylight_mat),
            (REAR + 0.4, 6.32, roof_mat)
        ]

    def build_wing(self, wing: Wing, bay_number: int, first: bool) -> int:
        platform, roof, ground, signs, shell, props = (
            self.meshes[p] for p in ("platform", "canopy", "apron", "signs", "building", "props")
        )
        profile = self.roof_profile()

        # Materials enforcing the strict Two-Zone Tile System
        zone_a_bay_mat = pbr_mat(L_ZONE_A_BAY, 0.0, 0.0, 1.0, 3.5, ROUGH)
        zone_b_granite_mat = pbr_mat(L_ZONE_B_GRANITE, 0.0, 0.0, 1.0, 1.5, GLOSS)
        tactile_mat = stencil_mat(14)
        border_granite_mat = stencil_mat(15, GLOSS)
        drain_mat = pbr_mat(L_STAINLESS_DRAIN, 0.0, 0.0, 1.0, 1.0, GLOSS)
        paint_mat = pbr_mat(L_ROAD_PAINT, 0.0, 0.0, 1.0, 1.0)
        curtain_glass_mat = pbr_mat(L_CURTAIN_GLASS, 0.0, 0.0, 1.0, 1.0, GLOSS)
        stone_clad_mat = pbr_mat(L_STONE_CLAD, 0.0, 0.0, 1.0, 1.0)
        acm_clad_mat = pbr_mat(L_ACM_CLAD, 0.0, 0.0, 1.0, 1.0, GLOSS)
        louvre_mat = pbr_mat(L_LOUVRE_SCREEN, 0.0, 0.0, 1.0, 1.0)

        for i in range(wing.count):
            a, b = wing.bounds(i)
            m = (a + b) * 0.5
            stand_pose = wing.at(m)
            deck_width = math.dist(wing.shape(a, PLAT_EDGE), wing.shape(b, PLAT_EDGE))

            # Canopy & Platform footprints
            self.ceilings.append(self.volume_footprint(wing, a, b, profile[0][0], profile[-1][0]))
            self.platform_polygons.append(self.volume_footprint(wing, a, b, PLAT_EDGE, DECK))

            # -----------------------------------------------------------------
            # ZONE A: Bus Bay Floor (0 .. PLAT_EDGE = 14.75m, bay stop line at BAY = 14.0m)
            # Dark charcoal 1.0m x 1.0m pavers + tyre wear, white bay lines,
            # painted bay numbers (1-10), stainless slot drain at front,
            # leaving a 0.75m clearance buffer before the raised platform kerb
            # -----------------------------------------------------------------
            self.band(ground, wing, a, b, 0.0, PLAT_EDGE, 0.005, zone_a_bay_mat, 0.94)
            # Continuous stainless-steel linear slot drain along bay fronts (v = -0.35 .. 0.05)
            self.band(ground, wing, a, b, -0.35, 0.05, 0.008, drain_mat, 0.96)
            # Crisp white bay divider lines
            edges = [a] if i < wing.count - 1 else [a, b]
            for edge in edges:
                self.band(ground, wing, edge - 0.06, edge + 0.06, 0.10, BAY - 0.15, 0.014, paint_mat, 0.98)
            # Dashed white bay entry threshold line
            self.band(ground, wing, a + 0.35, b - 0.35, 0.08, 0.22, 0.014, paint_mat, 0.98)
            # Painted bay number (1-10) on Zone A charcoal tile
            _, flags, (u, v, U, V) = stencil_mat(bay_number - 1)
            ground.plane(-0.85, 1.15, 0.85, 2.85, 0.016, (L_STENCILS, flags, (u, V, U, v)), 0.96, stand_pose)

            # -----------------------------------------------------------------
            # ZONE B: Canonical Platform & Concourse (PLAT_EDGE = 14.75m .. REAR = 25.0m)
            # Matches RoadPlatformConfig: 0.24m 2.0m-Y/B chamfered kerb (y=0.15m),
            # 0.62m recessed concrete drain (y=0.125m), interlocking pavers at +0.16m
            # -----------------------------------------------------------------
            sub = 4 if wing.arc else 2
            for s_idx in range(sub):
                u0 = a + (b - a) * s_idx / sub
                u1 = a + (b - a) * (s_idx + 1) / sub
                stripe_idx = int(math.floor(((u0 + wing.count * PITCH * 0.5) / 2.0) + 1e-4))
                kerb_mat = material(SAFETY, GROUND) if (stripe_idx % 2 == 0) else material(BLACK)
                # Front kerb vertical riser (0.0 .. 0.10m) & chamfer slope (0.10 .. 0.15m)
                platform.quad(
                    (wing.shape(u0, PLAT_EDGE, 0.0), wing.shape(u1, PLAT_EDGE, 0.0),
                     wing.shape(u1, PLAT_EDGE, 0.10), wing.shape(u0, PLAT_EDGE, 0.10)),
                    kerb_mat, 0.88
                )
                platform.quad(
                    (wing.shape(u0, PLAT_EDGE, 0.10), wing.shape(u1, PLAT_EDGE, 0.10),
                     wing.shape(u1, PLAT_EDGE + 0.05, 0.15), wing.shape(u0, PLAT_EDGE + 0.05, 0.15)),
                    kerb_mat, 0.95
                )
                # Kerb top face (y = 0.15m) & step down into drain trough
                self.band(platform, wing, u0, u1, PLAT_EDGE + 0.05, PLAT_EDGE + 0.24, 0.15, kerb_mat, 0.96)
                platform.quad(
                    (wing.shape(u1, PLAT_EDGE + 0.24, 0.125), wing.shape(u0, PLAT_EDGE + 0.24, 0.125),
                     wing.shape(u0, PLAT_EDGE + 0.24, 0.15), wing.shape(u1, PLAT_EDGE + 0.24, 0.15)),
                    kerb_mat, 0.85
                )
                # Concrete drain trough (0.62m wide @ +0.125m) & step riser to pavers
                self.band(platform, wing, u0, u1, PLAT_EDGE + 0.24, PLAT_EDGE + 0.86, 0.125, drain_mat, 0.92)
                platform.quad(
                    (wing.shape(u0, PLAT_EDGE + 0.86, 0.125), wing.shape(u1, PLAT_EDGE + 0.86, 0.125),
                     wing.shape(u1, PLAT_EDGE + 0.86, 0.16), wing.shape(u0, PLAT_EDGE + 0.86, 0.16)),
                    stone_clad_mat, 0.86
                )
                # Tactile guide strip + staggered interlocking pavers at +0.16m
                self.band(platform, wing, u0, u1, PLAT_EDGE + 0.86, PLAT_EDGE + 1.36, 0.16, tactile_mat, 0.95)
                self.band(platform, wing, u0, u1, PLAT_EDGE + 1.36, DECK - 0.35, 0.16, zone_b_granite_mat, 0.94)
                self.band(platform, wing, u0, u1, DECK - 0.35, DECK + 0.15, 0.16, border_granite_mat, 0.94)
                self.band(platform, wing, u0, u1, DECK + 0.15, REAR - 0.30, 0.16, zone_b_granite_mat, 0.94)

            # Close exposed outer platform end skirts cleanly at wing extremities
            if i == 0:
                platform.quad(
                    (wing.shape(a, REAR - 0.30, 0.0), wing.shape(a, PLAT_EDGE, 0.0),
                     wing.shape(a, PLAT_EDGE, 0.16), wing.shape(a, REAR - 0.30, 0.16)),
                    stone_clad_mat, 0.86
                )
            if i == wing.count - 1:
                platform.quad(
                    (wing.shape(b, PLAT_EDGE, 0.0), wing.shape(b, REAR - 0.30, 0.0),
                     wing.shape(b, REAR - 0.30, 0.16), wing.shape(b, PLAT_EDGE, 0.16)),
                    stone_clad_mat, 0.86
                )

            # Metal expansion strip every ~6m across platform
            if i % 2 == 1:
                self.band(platform, wing, a - 0.03, a + 0.03, PLAT_EDGE + 0.86, REAR - 0.30, 0.163, self.steel, 0.92)

            self.collide("platform_deck", -deck_width / 2, PLAT_EDGE + 0.18, deck_width / 2, DECK, stand_pose, 1)

            # -----------------------------------------------------------------
            # CONTINUOUS MODERN STEEL CANOPY (5.55m high, covers full 14m bus + platform)
            # Exposed trusses, standing-seam roof, skylight strips, warm recessed linear LEDs,
            # slender columns with base plates, bolts, cladding sleeves & yellow-black bollards,
            # hanging bay boards (1-10) + amber LED destination boards, cable trays,
            # sprinkler pipes, ceiling fans, speakers, and CCTV domes
            # -----------------------------------------------------------------
            for j, ((v0, y0, mat), (v1, y1, _)) in enumerate(zip(profile, profile[1:])):
                roof.quad(
                    (wing.shape(a, v0, y0), wing.shape(b, v0, y0),
                     wing.shape(b, v1, y1), wing.shape(a, v1, y1)),
                    mat, 0.96, "top"
                )
                soffit_mat = acm_clad_mat if j % 2 else self.white
                roof.quad(
                    (wing.shape(b, v0, SOFFIT), wing.shape(a, v0, SOFFIT),
                     wing.shape(a, v1, SOFFIT), wing.shape(b, v1, SOFFIT)),
                    soffit_mat, 0.84, "top"
                )
                for u, end in ((a, i == 0), (b, i == wing.count - 1)):
                    if end:
                        edge = [
                            wing.shape(u, v0, SOFFIT), wing.shape(u, v0, y0),
                            wing.shape(u, v1, y1), wing.shape(u, v1, SOFFIT)
                        ]
                        roof.quad(edge if i == 0 else edge[::-1], acm_clad_mat)

            for end, (v, top, _) in enumerate((profile[0], profile[-1])):
                face = [
                    wing.shape(a, v, SOFFIT - 0.12), wing.shape(b, v, SOFFIT - 0.12),
                    wing.shape(b, v, top), wing.shape(a, v, top)
                ]
                roof.quad(face if end == 0 else face[::-1], self.fascia)

            # Slim cantilevered roof fascia with hidden continuous warm LED strip underneath
            front_v = profile[0][0]
            roof.box(-2.08, SOFFIT - 0.14, front_v - 0.06, 2.08, SOFFIT + 0.04, front_v + 0.08,
                     acm_clad_mat, pose=stand_pose, bottom=True)
            roof.box(-2.00, SOFFIT - 0.16, front_v - 0.02, 2.00, SOFFIT - 0.13, front_v + 0.04,
                     self.led, pose=stand_pose, bottom=True)

            # Recessed linear warm-white LED strips on canopy underside + soft light pools
            for v in (2.2, 8.0, 13.5, 17.2):
                roof.box(-1.65, SOFFIT - 0.06, v, 1.65, SOFFIT - 0.02, v + 0.14,
                         self.led, pose=stand_pose, bottom=True)

            # Overhead cable tray & red fire-sprinkler main pipe along canopy soffit
            roof.box(-2.08, SOFFIT - 0.18, BAY + 1.8, 2.08, SOFFIT - 0.12, BAY + 2.05,
                     self.steel, pose=stand_pose, bottom=True)
            roof.box(-2.08, SOFFIT - 0.14, BAY + 0.85, 2.08, SOFFIT - 0.10, BAY + 0.91,
                     material(RED), pose=stand_pose, bottom=True)

            # Slender steel columns every ~6m (on platform, clear of bus bay) with base plate & sleeve
            if i % 2 == 0:
                for v in (PLAT_EDGE + 1.15, DECK + 0.15):
                    # Base plate
                    roof.box(-0.28, 0.16, v - 0.28, 0.28, 0.20, v + 0.28, self.steel, 0.72, stand_pose)
                    # Bottom stainless cladding sleeve
                    roof.box(-0.21, 0.20, v - 0.21, 0.21, 1.15, v + 0.21, acm_clad_mat, 0.88, stand_pose)
                    # Slender structural steel column shaft
                    roof.box(-0.15, 1.15, v - 0.15, 0.15, SOFFIT, v + 0.15, self.steel, 0.82, stand_pose)
                    self.collide("steel_column", -0.18, v - 0.18, 0.18, v + 0.18, stand_pose, 2)
                # Exposed steel truss beam spanning front cantilever to rear building
                roof.box(-0.12, SOFFIT - 0.34, front_v + 0.4, 0.12, SOFFIT, REAR - 0.2,
                         self.steel, pose=stand_pose, bottom=True)
                # Concealed rainwater downpipe along rear column
                roof.box(0.16, 0.16, DECK + 0.10, 0.23, SOFFIT, DECK + 0.17, self.steel, 0.78, stand_pose)

            # Hanging illuminated bay number board (1-10) + dark-panel amber LED destination display
            for dx in (-1.15, 1.15):
                signs.box(dx - 0.025, 4.92, -0.26, dx + 0.025, SOFFIT, -0.21, self.steel, pose=stand_pose)
            signs.box(-1.82, 4.68, -0.32, 1.82, 5.10, -0.22, material(BLACK), pose=stand_pose, bottom=True)
            signs.panel(0.0, -0.325, 4.70, 3.58, 0.37, board(destination_rect(self.index, bay_number), EMIT), stand_pose)

            # -----------------------------------------------------------------
            # TWO-STOREY MODERN TERMINAL BUILDING (Ground Floor + First Floor = 8.4m high)
            # Full-height glass curtain wall with thin black aluminum mullions,
            # stone & composite cladding bands, first-floor offices & glass balcony,
            # cantilevered upper roof with hidden LED strip, rooftop AC units behind louvre screen
            # -----------------------------------------------------------------
            # Rear structural stone-clad core wall (Ground + First Floor: y = 0.16 .. 8.20m)
            shell.box(-deck_width / 2, 0.16, REAR - 0.38, deck_width / 2, 8.20, REAR, stone_clad_mat, 0.88, stand_pose)
            # First-floor intermediate floor slab & glass balcony with brushed stainless railing (visible through glass)
            shell.box(-deck_width / 2, 4.10, DECK + 0.15, deck_width / 2, 4.32, REAR - 0.35, stone_clad_mat, 0.85, stand_pose)
            shell.box(-deck_width / 2, 4.32, DECK + 0.55, deck_width / 2, 5.25, DECK + 0.61, material(GLASS, flags=GLOSS), 0.92, stand_pose)
            shell.box(-deck_width / 2, 5.25, DECK + 0.52, deck_width / 2, 5.31, DECK + 0.64, acm_clad_mat, 0.96, stand_pose)

            # Front two-storey glass curtain wall along concourse line (z = DECK)
            # Leave bay 4 & 5 open as double-height entrance portal into concourse
            is_portal = first and i in (4, 5)
            if not is_portal:
                shell.box(-deck_width / 2, 0.16, DECK - 0.08, deck_width / 2, 3.85, DECK + 0.06,
                          curtain_glass_mat, 0.95, stand_pose)
            else:
                # Double-height glass portal doors with brushed steel handles & anti-slip entrance mat
                ground.plane(-1.45, DECK - 0.65, 1.45, DECK + 0.65, 0.166, material(BLACK), 0.85, stand_pose)
                for door_x in (-0.75, 0.75):
                    shell.box(door_x - 0.68, 0.16, DECK - 0.05, door_x + 0.68, 3.20, DECK + 0.05,
                              material(GLASS, flags=GLOSS), 0.96, stand_pose)
                    # Brushed steel vertical pull handles & door push plates
                    shell.box(door_x - 0.52, 1.10, DECK - 0.09, door_x - 0.47, 1.85, DECK + 0.09,
                              acm_clad_mat, 0.98, stand_pose)
                # Glowing green emergency EXIT box sign above portal doors
                signs.box(-0.45, 3.28, DECK - 0.14, 0.45, 3.52, DECK - 0.06,
                          board(facility_rect(13), EMIT), pose=stand_pose)

            # First-floor curtain wall glazing + thin black aluminum mullions + stone/ACM cladding bands
            shell.box(-deck_width / 2, 3.85, DECK - 0.16, deck_width / 2, 4.32, DECK + 0.12,
                      acm_clad_mat, 0.92, stand_pose)
            shell.box(-deck_width / 2, 4.32, DECK - 0.10, deck_width / 2, 7.85, DECK + 0.06,
                      curtain_glass_mat, 0.96, stand_pose)
            for mullion in (-2.04, -0.68, 0.68, 2.04):
                shell.box(mullion - 0.035, 0.16, DECK - 0.14, mullion + 0.035, 7.90, DECK + 0.08,
                          material(BLACK), 0.85, stand_pose)

            # Top cantilevered building roof fascia (y = 7.85 .. 8.42m) + hidden LED cove strip underneath
            shell.box(-deck_width / 2 - 0.05, 7.85, DECK - 0.75, deck_width / 2 + 0.05, 8.42, REAR + 0.25,
                      acm_clad_mat, 0.94, stand_pose, bottom=True)
            shell.box(-deck_width / 2 + 0.15, 7.81, DECK - 0.62, deck_width / 2 - 0.15, 7.85, DECK - 0.48,
                      self.led, 1.0, stand_pose, bottom=True)

            # Rooftop AC chiller units behind architectural louvred screen on alternate bays
            if i in (1, 3, 6, 8):
                shell.box(-1.65, 8.42, DECK + 1.10, 1.65, 9.45, REAR - 0.85, louvre_mat, 0.88, stand_pose)
                shell.box(-1.25, 8.42, DECK + 1.45, -0.15, 9.25, REAR - 1.20, acm_clad_mat, 0.84, stand_pose)
                shell.box(0.15, 8.42, DECK + 1.45, 1.25, 9.25, REAR - 1.20, acm_clad_mat, 0.84, stand_pose)

            self.collide("rear_wall", -deck_width / 2, REAR - 0.38, deck_width / 2, REAR + 0.02, stand_pose, 0)

            # Update bay coordinates & heading in terminals.json (12m bus centered at v=7.95m -> 0.80m gap to platform kerb at 14.75m)
            cx, _, cz = wing.shape(m, 7.95)
            fx, _, fz = wing.shape(m, 0.0)
            dx, dz = rotate(fx - cx, fz - cz, self.design.yaw)
            entry = self.spec["bays"][bay_number - 1]
            entry.update(
                zone="PLATFORM_MAIN" if first else "PLATFORM_RETURN",
                cx=self.world(cx, cz)["x"],
                cz=self.world(cx, cz)["z"],
                headingRad=round(math.atan2(dx, dz), 6)
            )
            bay_number += 1

        # Large 3D brushed-steel / backlit stand name on top fascia with soft glow strip behind
        pose = wing.at(0.0)
        if first:
            title_width = 16.5 if self.design.prefix == "sakthan" else 14.6
            # Entrance portal cantilevered glass canopy & flanking stone planters
            roof.box(-4.4, 3.65, DECK - 2.35, 4.4, 3.84, DECK - 0.05, acm_clad_mat, 0.94, pose, bottom=True)
            roof.box(-4.2, 3.62, DECK - 2.15, 4.2, 3.65, DECK - 1.95, self.led, 1.0, pose, bottom=True)
            # Eye-level backlit stand name fascia sign directly above the entrance portal canopy
            signs.box(-4.35, 3.84, DECK - 2.38, 4.35, 4.58, DECK - 2.12, self.fascia, pose=pose, bottom=True)
            signs.panel(0.0, DECK - 2.40, 3.88, 8.50, 0.66, board(title_rect(self.index), EMIT), pose)
            # Inlaid stand logo medallion on Zone B floor at entrance portal
            ground.plane(-1.35, DECK - 2.35, 1.35, DECK - 0.85, 0.165, border_granite_mat, 0.96, pose)
        else:
            title_width = 11.8

        # Top fascia 3D backlit stand name board + soft LED halo strip behind (on both main and L-wing)
        signs.box(-title_width / 2 - 0.25, 8.38, DECK - 0.82,
                  title_width / 2 + 0.25, 10.18, DECK - 0.52,
                  self.fascia, pose=pose, bottom=True)
        signs.box(-title_width / 2 - 0.32, 8.32, DECK - 0.54,
                  title_width / 2 + 0.32, 10.24, DECK - 0.48,
                  self.led, pose=pose, bottom=True)
        signs.panel(0.0, DECK - 0.84, 8.44, title_width, 1.68,
                    board(title_rect(self.index), EMIT), pose)
        # Also mount a canopy-front stand name board at the front edge of the main canopy (z = -1.25m, y = 5.95..6.85m)
        if first:
            canopy_title_w = 13.5
            signs.box(-canopy_title_w / 2 - 0.20, 5.92, -1.32,
                      canopy_title_w / 2 + 0.20, 7.12, -1.08,
                      self.fascia, pose=pose, bottom=True)
            signs.panel(0.0, -1.34, 5.98, canopy_title_w, 1.08,
                        board(title_rect(self.index), EMIT), pose)
        return bay_number

    def build_corner(self):
        if self.corner is None:
            return
        x, z, sign = self.corner
        wall, roof, deck = (self.meshes[key] for key in ("building", "canopy", "platform"))
        x1, x2 = sorted((x, x + sign * (REAR + 0.25)))
        roof.box(x1, SOFFIT, z, x2, 6.32, z + REAR + 0.25, pbr_mat(L_ACM_CLAD, 0, 0, 1, 1, GLOSS), 0.86, bottom=True)
        self.ceilings.append([(x1, z), (x2, z), (x2, z + REAR + 0.25), (x1, z + REAR + 0.25)])
        granite = pbr_mat(L_ZONE_B_GRANITE, 0, 0, 2, 2, GLOSS)
        for a, b, near, far in (
            (x, x + sign * REAR, z + PLAT_EDGE, z + REAR),
            (x + sign * PLAT_EDGE, x + sign * DECK, z, z + PLAT_EDGE)
        ):
            inner, outer = sorted((a, b))
            deck.box(inner, 0.0, near, outer, 0.16, far, granite, 0.88)
            self.collide("platform_corner", inner, near, outer, far, material_id=1)
            self.platform_polygons.append([(inner, near), (outer, near), (outer, far), (inner, far)])
        back_x = x + sign * (REAR - 0.28)
        stone = pbr_mat(L_STONE_CLAD, 0, 0, 2, 2)
        wall.box(back_x - 0.18, 0.16, z, back_x + 0.18, 8.20, z + REAR, stone)
        self.collide("corner_wall", back_x - 0.18, z, back_x + 0.18, z + REAR)
        wall.box(x1, 0.16, z + REAR - 0.35, x2, 8.20, z + REAR, stone)
        self.collide("corner_wall", x1, z + REAR - 0.35, x2, z + REAR)

    def add_passenger(self, mesh: Mesh, pose, lx: float, lz: float, base_y: float, seed: int, seated: bool = False):
        """Low-poly stylised passenger/staff figure in modern Kerala attire with phone/bag."""
        rng = random.Random(seed)
        shirt = material(rng.choice((WHITE, WATER, OCHRE, RED, GOLD, CREAM, LEAF_LIGHT)))
        trouser = material(rng.choice((BLACK, STEEL, WOOD, WHITE)))
        skin = material(OCHRE)
        hair = material(BLACK)
        if seated:
            mesh.box(lx - 0.16, base_y + 0.05, lz - 0.14, lx + 0.16, base_y + 0.44, lz + 0.18, trouser, 0.85, pose)
            mesh.box(lx - 0.17, base_y + 0.44, lz - 0.12, lx + 0.17, base_y + 0.92, lz + 0.12, shirt, 0.92, pose)
            mesh.box(lx - 0.10, base_y + 0.92, lz - 0.10, lx + 0.10, base_y + 1.14, lz + 0.10, skin, 0.95, pose)
            mesh.box(lx - 0.105, base_y + 1.06, lz - 0.105, lx + 0.105, base_y + 1.16, lz + 0.105, hair, 0.90, pose)
        else:
            mesh.box(lx - 0.14, base_y, lz - 0.11, lx - 0.02, base_y + 0.72, lz + 0.11, trouser, 0.82, pose)
            mesh.box(lx + 0.02, base_y, lz - 0.11, lx + 0.14, base_y + 0.72, lz + 0.11, trouser, 0.82, pose)
            mesh.box(lx - 0.18, base_y + 0.72, lz - 0.12, lx + 0.18, base_y + 1.36, lz + 0.12, shirt, 0.92, pose)
            mesh.box(lx - 0.10, base_y + 1.36, lz - 0.10, lx + 0.10, base_y + 1.58, lz + 0.10, skin, 0.95, pose)
            mesh.box(lx - 0.105, base_y + 1.50, lz - 0.105, lx + 0.105, base_y + 1.60, lz + 0.105, hair, 0.90, pose)
            # Backpack or hand luggage
            if seed % 2 == 0:
                mesh.box(lx + 0.18, base_y + 0.02, lz - 0.14, lx + 0.36, base_y + 0.48, lz + 0.14, material(BLACK), 0.85, pose)

    def build_facilities(self):
        shops, shell, signs, props = (self.meshes[p] for p in ("shops", "building", "signs", "props"))
        locations = []
        for wing in self.wings:
            locations.extend(wing.at(sum(wing.bounds(i)) / 2) for i in range(wing.count))

        storefront_mat = pbr_mat(L_CONCOURSE_GLASS, 0, 0, 1, 1, GLOSS)
        stone_mat = pbr_mat(L_STONE_CLAD, 0, 0, 1, 1)
        acm_mat = pbr_mat(L_ACM_CLAD, 0, 0, 1, 1, GLOSS)

        # Ground-floor concourse units: Ticket counters, Enquiry desk, Waiting lounge, Retail, Control room
        slots = (0, 1, 2, 6, 7, 8) if len(self.design.shops) == 6 else (0, 1, 2, 6, 7)
        for i, (slot, name) in enumerate(zip(slots, self.design.shops)):
            pose = locations[slot]
            z = DECK + 0.35
            # Stone-and-steel partition piers
            shops.box(-1.92, 0.16, z, -1.64, 3.65, REAR - 0.38, stone_mat, 0.86, pose)
            shops.box(1.64, 0.16, z, 1.92, 3.65, REAR - 0.38, stone_mat, 0.86, pose)
            # Frameless glass concourse storefront & counter (NO tin shutters!)
            shops.box(-1.64, 0.16, z + 0.08, 1.64, 3.35, z + 0.22, storefront_mat, 0.96, pose)
            # Polished stone service counter sill & backlit overhead sign box
            shops.box(-1.72, 1.04, z - 0.18, 1.72, 1.14, z + 0.32, acm_mat, 0.94, pose)
            shops.box(-1.88, 3.35, z - 0.12, 1.88, 3.78, z + 0.14, material(BLACK), 0.92, pose, True)
            signs.panel(0.0, z - 0.125, 3.38, 3.45, 0.38, board(facility_rect(SHOP_TITLES.index(name)), EMIT), pose)
            self.collide("concourse_unit", -1.88, z - 0.18, 1.88, REAR - 0.38, pose)

        # Keep props sub-mesh non-empty & hidden underground for binary loader invariants
        props.box(-0.05, -0.35, -0.05, 0.05, -0.25, 0.05, material(BLACK), 1.0)

        # Restrooms & Accessible Toilets block (Bay 9)
        pose = locations[9]
        shell.box(-1.92, 0.16, DECK, 1.92, 3.85, REAR - 0.30, stone_mat, 0.88, pose)
        for x in (-0.85, 0.85):
            shell.panel(x, DECK - 0.02, 0.18, 0.82, 2.25, acm_mat, pose)
        signs.panel(0.0, DECK - 0.03, 2.88, 2.95, 0.44, board(facility_rect(10), EMIT), pose)
        self.collide("toilet_block", -1.92, DECK, 1.92, REAR - 0.30, pose)

    def light(self, mesh: Mesh, pose, x: float, z: float):
        """Sleek modern tapered architectural LED light pole."""
        mesh.tube(pose(x, z, 0.0), pose(x, z, 6.8), 0.10, 0.055, self.steel, ao=0.75)
        mesh.tube(pose(x, z, 6.6), pose(x, z - 0.75, 6.95), 0.055, 0.045, self.steel)
        mesh.box(x - 0.18, 6.88, z - 1.15, x + 0.18, 6.98, z - 0.55, self.steel, pose=pose, bottom=True)
        mesh.box(x - 0.15, 6.86, z - 1.10, x + 0.15, 6.885, z - 0.60, self.led, pose=pose, bottom=True)

    def wall_run(self, a: float, b: float, pose):
        """Modern architectural perimeter wall: stone plinth, steel fins, and louvred upper grille."""
        wall = self.meshes["compound_wall"]
        if b - a < 0.05:
            return
        stone = pbr_mat(L_STONE_CLAD, 0.0, 0.0, max(1.0, (b - a) / 4.0), 0.5)
        acm = pbr_mat(L_ACM_CLAD, 0.0, 0.0, 1.0, 1.0, GLOSS)
        wall.box(a, -0.10, -0.18, b, 1.15, 0.18, stone, 0.85, pose)
        wall.box(a, 1.15, -0.23, b, 1.26, 0.23, acm, 0.92, pose)
        wall.box(a, 1.88, -0.15, b, 1.98, 0.15, self.steel, 0.92, pose)
        span = max(1, math.ceil((b - a) / 4.5))
        for n in range(span):
            lo, hi = a + (b - a) * n / span, a + (b - a) * (n + 1) / span
            x = (lo + hi) / 2
            wall.box(x - 0.18, 0.0, -0.22, x + 0.18, 2.02, 0.22, stone, 0.88, pose)
            wall.box(x - 0.24, 2.02, -0.26, x + 0.24, 2.12, 0.26, acm, 0.94, pose)
            face = (pose(lo, 0.0, 1.26), pose(hi, 0.0, 1.26), pose(hi, 0.0, 1.88), pose(lo, 0.0, 1.88))
            wall.quad(face, board(foliage_rect(7), CUTOUT))
        self.collide("compound_wall", a, -0.24, b, 0.24, pose, 1)

    def gate(self, x: float, z: float, enter: bool):
        """
        Modern slim architectural gate arch with stand name, glass security booth,
        boom barrier, bollards, speed bumps, illuminated ENTRY/EXIT signs, ANPR camera,
        and tidy stack of traffic cones.
        """
        wall, signs, props, apron = (self.meshes[k] for k in ("compound_wall", "signs", "props", "apron"))
        yaw = 0.0 if z == 0 else math.pi
        pose = frame(x, z, yaw)
        cap = 5.75 if enter else 5.45
        stone = pbr_mat(L_STONE_CLAD, 0, 0, 1, 2)
        acm = pbr_mat(L_ACM_CLAD, 0, 0, 1, 1, GLOSS)

        # Twin slim stone-and-steel portal columns (>=10.46m visual / 10.58m collider clear opening)
        for s in (-1, 1):
            cx = s * GATE_PILLAR_X
            wall.box(cx - 0.42, -0.12, -0.45, cx + 0.42, cap + 0.15, 0.45, stone, 0.88, pose)
            wall.box(cx - 0.52, 0.0, -0.55, cx + 0.52, 0.42, 0.55, acm, 0.90, pose)
            wall.box(cx - 0.48, cap - 0.24, -0.52, cx + 0.48, cap + 0.10, 0.52, self.accent, 0.94, pose)
            self.collide("gate_pillar", cx - 0.46, -0.50, cx + 0.46, 0.50, pose, 1)

        # Slim cantilevered steel-and-ACM arch beam with double-sided stand name & LED under-glow (recentered)
        beam_half = GATE_PILLAR_X + 0.50
        led_half = GATE_PILLAR_X - 0.55
        wall.box(-beam_half, cap - 0.08, -0.48, beam_half, cap + 0.64, 0.48, acm, 0.94, pose, True)
        wall.box(-led_half, cap - 0.11, -0.18, led_half, cap - 0.08, 0.18, self.led, 1.0, pose, True)
        title_mat = board(title_rect(self.index), EMIT)
        signs.panel(0.0, -0.50, cap + 0.01, 7.80, 0.56, title_mat, pose)
        signs.quad(
            (pose(3.90, 0.50, cap + 0.01), pose(-3.90, 0.50, cap + 0.01),
             pose(-3.90, 0.50, cap + 0.57), pose(3.90, 0.50, cap + 0.57)),
            title_mat
        )
        # Double-sided backlit ENTRY / EXIT sign housing suspended beneath the gate arch
        gate_mat = board(facility_rect(12 if enter else 13), EMIT)
        wall.box(-1.66, cap - 0.62, -0.20, 1.66, cap - 0.08, 0.20, material(BLACK), 0.92, pose, True)
        signs.panel(0.0, -0.22, cap - 0.59, 3.20, 0.48, gate_mat, pose)
        signs.quad(
            (pose(1.60, 0.22, cap - 0.59), pose(-1.60, 0.22, cap - 0.59),
             pose(-1.60, 0.22, cap - 0.11), pose(1.60, 0.22, cap - 0.11)),
            gate_mat
        )

        # Raised yellow-and-black speed bump across widened gate threshold (z = 1.8m inside gate)
        for seg in range(10):
            sx0 = -4.5 + seg * 0.90
            smat = material(SAFETY, GROUND) if seg % 2 == 0 else material(BLACK)
            apron.box(sx0, 0.0, 1.65, sx0 + 0.86, 0.045, 2.05, smat, 0.94, pose)

        # Hatched yellow safety zone + STOP / BUS ONLY markings near gate
        apron.plane(-5.0, 0.45, -3.7, 2.85, 0.014, stencil_mat(13), 0.96, pose)
        apron.plane(3.7, 0.45, 5.0, 2.85, 0.014, stencil_mat(13), 0.96, pose)
        apron.plane(-1.35, 3.10, 1.35, 5.10, 0.015, stencil_mat(11 if enter else 12), 0.96, pose)

    def perimeter(self):
        d = self.design
        front = [0.0, self.exit_x] if self.exit_z == 0 else [0.0]
        back = [self.exit_x] if self.exit_z else []
        for z, gates in ((0.0, front), (d.depth, back)):
            pose = frame(0.0, z)
            current = d.left
            for x in sorted(gates):
                self.wall_run(current, x - GATE_OPENING_HALF, pose)
                current = x + GATE_OPENING_HALF
            self.wall_run(current, d.right, pose)
        for x in (d.left, d.right):
            self.wall_run(0.0, d.depth, frame(x, 0.0, math.pi / 2))
        self.gate(0.0, 0.0, True)
        self.gate(self.exit_x, self.exit_z, False)

    def tree(self, x, z, species, root_room, rnd):
        mesh = self.meshes["trees"]
        start = len(mesh.indices)
        first_vertex = len(mesh.vertices)
        height, radius, spread, depth = TREE_SPECIES[species]
        height *= rnd.uniform(0.87, 1.13)
        radius *= rnd.uniform(0.89, 1.12)
        spread *= rnd.uniform(0.91, 1.11)
        palm = species == "coconut"
        lean = rnd.uniform(0, math.tau)
        lean_amount = rnd.uniform(0.78, 1.43) if palm else rnd.uniform(0.27, 0.73)
        trunk = material(PALM_BARK if palm else TREE_BARK, flags=ROUGH)
        levels = (0, 0.065, 0.27, 0.51, 0.75, 1.0) if palm else (0, 0.065, 0.22, 0.44, 0.63, 0.81)
        radii = (1.32, 1.13, 0.95, 0.76, 0.59, 0.44) if palm else (1.54, 1.12, 0.94, 0.71, 0.49, 0.24)
        joints = [
            (point(x + math.cos(lean) * lean_amount * t ** 1.65,
                   z + math.sin(lean) * lean_amount * t ** 1.65,
                   PLANTER_HEIGHT + (height - PLANTER_HEIGHT) * t), radius * width)
            for t, width in zip(levels, radii)
        ]
        for (a, r0), (b, r1) in zip(joints, joints[1:]):
            mesh.tube(a, b, r0, r1, trunk, 6, 0.82 if a[1] > 1 else 0.64)
        angle = rnd.uniform(0, math.tau)
        tile = board(foliage_rect(FOLIAGE_SPECIES.index(species)), CUTOUT)
        if palm:
            self.palm_fronds(mesh, joints[-1][0], spread, angle, tile, trunk, rnd)
        else:
            self.branch_canopy(mesh, joints, species, height, radius, spread, depth, angle, trunk, tile, rnd)
        for i in range(4):
            t = angle + i * math.tau / 4 + rnd.uniform(-0.25, 0.25)
            length = min(root_room, radius * rnd.uniform(1.7, 2.6))
            mesh.tube(
                point(x, z, PLANTER_HEIGHT + radius * 0.29),
                point(x + length * math.cos(t), z + length * math.sin(t), PLANTER_HEIGHT + 0.01),
                radius * 0.30, 0.018, trunk, 4, 0.69
            )
        extent = radius * 1.21
        self.collide("tree_trunk", x - extent, z - extent, x + extent, z + extent, material_id=3)
        triangles = (len(mesh.indices) - start) // 3
        assert 300 <= triangles <= 600, (self.design.prefix, species, triangles)
        cutout_vertices = sum(int(v[8]) & CUTOUT != 0 for v in mesh.vertices[first_vertex:])
        cards, remainder = divmod(cutout_vertices, 4)
        assert remainder == 0 and 40 <= cards <= 80, (self.design.prefix, species, cards)

    @staticmethod
    def branch_canopy(mesh, joints, species, height, radius, spread, depth, angle, bark, tile, rnd):
        broad = species in ("rain tree", "banyan", "gulmohar")
        branch_count = 5 if broad else 4
        for i in range(branch_count):
            t = angle + i * math.tau / branch_count + rnd.uniform(-0.22, 0.22)
            vx, vz = math.cos(t), math.sin(t)
            length = spread * rnd.uniform(0.63, 0.88)
            level = 0.99 if broad else (0.79 + 0.22 * i / (branch_count - 1))
            y = height * level + rnd.uniform(-0.31, 0.31)
            base = joints[3 + i % 2][0]
            tx, _, tz = joints[-1][0]
            mid = point(base[0] + vx * length * 0.29, base[2] + vz * length * 0.29, base[1] * 0.46 + y * 0.54)
            elbow = point(tx + vx * length * 0.66 - vz * 0.12, tz + vz * length * 0.66 + vx * 0.12, y - depth * 0.18)
            tip = point(tx + vx * length, tz + vz * length, y)
            thickness = radius * rnd.uniform(0.4, 0.63)
            mesh.tube(base, mid, thickness, thickness * 0.76, bark, 4)
            mesh.tube(mid, elbow, thickness * 0.76, thickness * 0.47, bark, 4)
            mesh.tube(elbow, tip, thickness * 0.47, 0.025, bark, 4)
            stems = [(elbow, tip, t), (mid, elbow, t)]
            for side in (-1, 1):
                fork_angle = t + side * rnd.uniform(0.52, 1.1)
                fork_length = spread * rnd.uniform(0.28, 0.40)
                fork = point(
                    elbow[0] + math.cos(fork_angle) * fork_length,
                    elbow[2] + math.sin(fork_angle) * fork_length,
                    elbow[1] + depth * rnd.uniform(-0.18, 0.26)
                )
                mesh.tube(elbow, fork, thickness * 0.28, 0.019, bark, 3)
                stems.append((elbow, fork, fork_angle))
            for si, (a, b, direction) in enumerate(stems):
                for j in range(3 if broad else 4):
                    f = rnd.uniform(0.63, 0.98) if j == 0 else rnd.uniform(0.22, 0.92)
                    origin = tuple(a[k] + (b[k] - a[k]) * f for k in range(3))
                    is_lit = si != 1 and (j == 0 or si == 0)
                    heading = direction + (j - 1.1) * 0.69 + rnd.uniform(-0.5, 0.5)
                    pitch = rnd.uniform(-0.29, 0.31) if broad else rnd.uniform(-0.32, 0.74)
                    if si == 1:
                        heading += math.pi * 0.51
                        pitch = rnd.uniform(0.11, 0.88)
                    size = spread * rnd.uniform(0.47, 0.66)
                    Terminal.leaf_card(mesh, origin, heading, pitch, size, tile, is_lit, rnd)
        leader = joints[-1][0]
        for j in range(5):
            Terminal.leaf_card(
                mesh, leader, angle + j * math.tau / 5, rnd.uniform(0.31, 0.87),
                spread * rnd.uniform(0.47, 0.68), tile, j % 2 == 0, rnd
            )

    @staticmethod
    def leaf_card(mesh, origin, heading, pitch, length, tile, is_lit, rnd):
        x, y, z = origin
        vx, vz = math.cos(heading), math.sin(heading)
        width = length * rnd.uniform(0.33, 0.57)
        roll = rnd.uniform(-0.56, 0.56)
        ux, uy, uz = -vz * math.cos(roll) * width, math.sin(roll) * width, vx * math.cos(roll) * width
        dx, dy, dz = vx * length * math.cos(pitch), length * math.sin(pitch), vz * length * math.cos(pitch)
        cx, cy, cz = x + dx, y + dy, z + dz
        a = (x - ux - dx * 0.09, y - uy - dy * 0.09, z - uz - dz * 0.09)
        b = (x + ux - dx * 0.09, y + uy - dy * 0.09, z + uz - dz * 0.09)
        c, d = (cx + ux, cy + uy, cz + uz), (cx - ux, cy - uy, cz - uz)
        base = rnd.uniform(0.54, 0.69) if is_lit else rnd.uniform(0.37, 0.52)
        tip = rnd.uniform(0.88, 1.0) if is_lit else rnd.uniform(0.67, 0.83)
        n = (vx * 0.32, 0.947, vz * 0.32)
        mesh.quad((a, b, c, d), tile, (base, base, tip, tip), normals=(n,) * 4)

    @staticmethod
    def palm_fronds(mesh, crown, spread, angle, tile, bark, rnd):
        x, y, z = crown
        count = rnd.randint(9, 10)
        for i in range(count):
            t = angle + i * math.tau / count + rnd.uniform(-0.13, 0.13)
            length = spread * rnd.uniform(0.82, 1.22)
            lift = rnd.uniform(0.42, 0.97)
            drop = rnd.uniform(0.7, 1.48)
            vx, vz = math.cos(t), math.sin(t)

            def point_on_frond(s, width=0.0):
                rise = lift * math.sin(s * math.pi) - drop * s * s
                return point(x + vx * length * s - vz * width, z + vz * length * s + vx * width, y + rise)

            elbow = point_on_frond(0.49)
            mesh.tube(crown, elbow, 0.035, 0.023, bark, 3)
            mesh.tube(elbow, point_on_frond(0.88), 0.023, 0.007, bark, 3)
            for j in range(6):
                a, b = j / 6, (j + 1) / 6
                wa = 0.035 + 0.44 * math.sin(math.pi * a ** 0.72)
                wb = 0.023 + 0.44 * math.sin(math.pi * b ** 0.72)
                shade = 0.66 + 0.28 * a
                normal = (0.19 * vx, 0.98, 0.19 * vz)
                points = (point_on_frond(a, -wa), point_on_frond(b, -wb), point_on_frond(b, wb), point_on_frond(a, wa))
                mesh.quad(points, tile, (shade, shade + 0.06, shade + 0.06, shade), normals=(normal,) * 4)

    def terrain(self):
        mesh = self.meshes["apron"]
        props = self.meshes["props"]
        d = self.design
        species = STAND_TREES[{"angamaly": "chalakudy", "munnar": "shoranur"}.get(d.prefix, d.prefix)]
        first_group = 3 if len(species) == 6 else 2

        # ---------------------------------------------------------------------
        # ZONE A: Dark Charcoal 1.0m x 1.0m Heavy-Duty Concrete Pavers across
        # the entire bus circulation & maneuvering apron (with world-scale 4m UVs!)
        # ---------------------------------------------------------------------
        nx, nz = 16, 10
        for k in range(nx):
            x0, x1 = (d.left + (d.right - d.left) * i / nx for i in (k, k + 1))
            for j in range(nz):
                z0, z1 = d.depth * j / nz, d.depth * (j + 1) / nz
                u0, v0 = (x0 - d.left) / 4.0, z0 / 4.0
                u1, v1 = (x1 - d.left) / 4.0, z1 / 4.0
                mesh.plane(
                    x0, z0, x1, z1, 0.0,
                    pbr_mat(L_ZONE_A_APRON, u0, v0, u1, v1, ROUGH),
                    0.96 + 0.01 * math.cos(k + j * 2)
                )

        # ---------------------------------------------------------------------
        # ZONE B: Canonical Perimeter Footpaths matching RoadPlatformConfig
        # Closed flush to gate pillars (+/-5.15m) with 0.24m Y/B 2.0m kerb +
        # 0.62m recessed concrete drain + 2.05m interlocking pavers at +0.16m
        # ---------------------------------------------------------------------
        drain_mat = pbr_mat(L_STAINLESS_DRAIN, 0.0, 0.0, 1.0, 1.0, GLOSS)
        stone_mat = pbr_mat(L_STONE_CLAD, 0.0, 0.0, 1.0, 1.0)
        gate_positions = sorted([0.0, self.exit_x] if self.exit_z == 0 else [0.0])
        # Continue the public pavement to the sides of the 10.6 m road throat.
        # The gate openings in the compound wall include the pillars as well.
        regional = d.prefix in ("angamaly", "munnar")
        throat = 5.30 if regional else GATE_OPENING_HALF
        min_span = 0.05 if regional else 2.5
        raw_intervals = []
        x0 = d.left + 0.35
        for x in gate_positions + [d.right + 7.0]:
            x1 = min(d.right - 0.35, x - throat)
            if x1 - x0 > min_span:
                raw_intervals.append((x0, x1))
            x0 = x + throat
        intervals = []
        for x0, x1 in raw_intervals:
            if d.layout == "L":
                if not d.mirror and x0 > 20.0:
                    x0 = max(x0, 36.8)
                elif d.mirror and x1 < -20.0:
                    x1 = min(x1, -36.8)
            if x1 - x0 > min_span:
                intervals.append((x0, x1))
        for x0, x1 in intervals:
            fp_mat = pbr_mat(L_ZONE_B_FOOTPATH, 0.0, 0.0, max(1.0, (x1 - x0) / 2.0), 1.0)
            # 2.05m interlocking terracotta/warm-grey footpath at +0.16m abutting compound wall
            mesh.plane(x0, 0.18, x1, 2.23, 0.16, fp_mat, 0.94)
            if regional:
                # Return the slab to the compound face, including the short corner bays.
                mesh.box(x0, -0.25, 0, x1, 0.16, 0.18, fp_mat, 0.94)
            # Step riser down into 0.62m drain trough (+0.125m)
            mesh.quad(
                (point(x1, 2.23, 0.125), point(x0, 2.23, 0.125),
                 point(x0, 2.23, 0.16), point(x1, 2.23, 0.16)),
                stone_mat, 0.86
            )
            mesh.plane(x0, 2.23, x1, 2.85, 0.125, drain_mat, 0.92)
            # 0.24m alternating 2.0m yellow-black chamfered kerb facing courtyard
            s_cur = x0
            s_idx = 0
            while s_cur < x1 - 0.01:
                s_next = min(x1, s_cur + 2.0)
                kmat = material(SAFETY, GROUND) if (s_idx % 2 == 0) else material(BLACK)
                mesh.quad(
                    (point(s_cur, 2.85, 0.125), point(s_next, 2.85, 0.125),
                     point(s_next, 2.85, 0.15), point(s_cur, 2.85, 0.15)),
                    kmat, 0.85
                )
                mesh.plane(s_cur, 2.85, s_next, 3.04, 0.15, kmat, 0.96)
                mesh.quad(
                    (point(s_next, 3.09, 0.10), point(s_cur, 3.09, 0.10),
                     point(s_cur, 3.04, 0.15), point(s_next, 3.04, 0.15)),
                    kmat, 0.95
                )
                mesh.quad(
                    (point(s_next, 3.09, 0.0), point(s_cur, 3.09, 0.0),
                     point(s_cur, 3.09, 0.10), point(s_next, 3.09, 0.10)),
                    kmat, 0.88
                )
                s_cur = s_next
                s_idx += 1
            # Clean end skirts at gate pillar ends
            mesh.quad(
                (point(x0, 3.09, 0.0), point(x0, 0.18, 0.0),
                 point(x0, 0.18, 0.16), point(x0, 3.09, 0.16)),
                stone_mat, 0.86
            )
            mesh.quad(
                (point(x1, 0.18, 0.0), point(x1, 3.09, 0.0),
                 point(x1, 3.09, 0.16), point(x1, 0.18, 0.16)),
                stone_mat, 0.86
            )

        # Keep trees sub-mesh non-empty & hidden underground for binary loader invariants
        self.meshes["trees"].box(-0.05, -0.35, -0.05, 0.05, -0.25, 0.05, material(BLACK), 1.0)

        # Flow direction arrows, BUS ONLY & STOP markings painted on Zone A charcoal pavers
        arrow_slot = 27 if self.exit_x > 0 else 28
        for x, z, slot, yaw in (
            (0.0, 7.2, 29, math.pi),
            (self.exit_x * 0.35, 9.8, arrow_slot, 0.0),
            (self.exit_x * 0.70, 9.8, arrow_slot, 0.0),
            (self.exit_x, self.exit_z - 6.2 if self.exit_z else 6.6, 29, math.pi if self.exit_z else 0.0),
        ):
            pose = frame(x, z, yaw)
            mesh.plane(-0.82, -1.25, 0.82, 1.25, 0.015, material(slot, GROUND), 0.96, pose)

        # Pedestrian zebra crossing & running-bond footpath link to platform ramp
        # For back-exit stands (Sakthan), place ramp on the non-exit (+side) end so exit corridor stays completely clear.
        wing = self.wings[0]
        place_positive_end = d.mirror or (self.exit_z > 0 and self.exit_x < 0)
        end, side = (wing.count / 2 * PITCH, 1) if place_positive_end else (-wing.count / 2 * PITCH, -1)
        pose = wing.at(end)
        lo, hi = sorted((side * 0.35, side * 2.55))
        paint_mat = pbr_mat(L_ROAD_PAINT, 0, 0, 1, 1)
        for i in range(14):
            z = -5.8 + i * 0.88
            mesh.plane(lo, z, hi, z + 0.42, 0.015, paint_mat, 0.98, pose)
        ramp = self.meshes["platform"]
        inner, outer = sorted((0.0, side * 2.55))
        inner_y = 0.16 if side > 0 else 0.0
        outer_y = 0.0 if side > 0 else 0.16
        ramp.quad(
            (pose(inner, PLAT_EDGE, inner_y), pose(outer, PLAT_EDGE, outer_y),
             pose(outer, PLAT_EDGE + 2.6, outer_y), pose(inner, PLAT_EDGE + 2.6, inner_y)),
            pbr_mat(L_ZONE_B_GRANITE, 0, 0, 1, 1, GLOSS), 0.94, "top"
        )

    def planter(self, x0, z0, x1, z1, tree_species=()):
        mesh, plants = self.meshes["apron"], self.meshes["trees"]
        dx, dz = x1 - x0, z1 - z0
        if dx < 0.25 or dz < 0.25:
            return
        length, width = max(dx, dz), min(dx, dz)
        along_x = dx >= dz
        rnd = random.Random(self.index * 100071 + round(x0 * 79 + z0 * 373))
        phase = rnd.uniform(0, math.tau)
        half_width = min(width * 0.38, 1.85)
        sway = min(width * 0.05, 0.35)

        def half(s):
            t = s / length
            taper = math.sin(math.pi * min(1.0, t * 5.0, (1.0 - t) * 5.0) / 2.0)
            return half_width * (0.55 + 0.45 * taper)

        def at(s, offset=0.0, y=PLANTER_HEIGHT):
            lateral = width * 0.5 + sway * math.sin(s / 5.2 + phase) + offset
            return point(x0 + s, z0 + lateral, y) if along_x else point(x1 - lateral, z0 + s, y)

        positions = []
        spacing = min(4.15, length / (len(tree_species) + 1))
        center_s = min(length * 0.65, length * 0.5 + 3.0)
        for i, species in enumerate(tree_species):
            s = center_s + (i - (len(tree_species) - 1) * 0.5) * spacing + rnd.uniform(-0.28, 0.28)
            offset = rnd.uniform(-0.30, 0.30) * half(s)
            x, _, z = at(s, offset)
            positions.append((s, offset))
            root_room = half(s) - abs(offset) - 0.06
            self.tree(x, z, species, root_room, rnd)
            for direction in (-1, 1):
                bx, _, bz = at(s + direction * rnd.uniform(0.95, 1.30), direction * half(s) * 0.35)
                self.small_shrub(plants, bx, bz, rnd.uniform(0.32, 0.48), rnd.uniform(0.32, 0.58),
                                 BLOSSOMS if i % 2 else LEAF_OLIVE, rnd)

        curb = pbr_mat(L_STONE_CLAD, 0, 0, 1, 0.3)
        edge = stencil_mat(15, GLOSS)  # Darker beige granite border band around planters
        n = max(1, math.ceil(length / 4.8))
        for k in range(n):
            a, b = length * k / n, length * (k + 1) / n
            ha, hb = half(a), half(b)
            border = min(0.28, ha * 0.40, hb * 0.40)
            da, db = ha - border, hb - border
            tile = material(rnd.choice(TURF), GROUND, ROUGH)
            mesh.quad((at(a, -da), at(b, -db), at(b, db), at(a, da)), tile, 0.95, "top")
            for side in (-1, 1):
                sa, sb = side * ha, side * hb
                ia, ib = side * da, side * db
                lip = side * min(0.14, width * 0.06)
                surface = (at(a, ia), at(b, ib), at(b, sb + lip), at(a, sa + lip))
                wall = (at(a, sa + lip, 0.0), at(b, sb + lip, 0.0), at(b, sb + lip), at(a, sa + lip))
                if side < 0:
                    surface = (surface[1], surface[0], surface[3], surface[2])
                else:
                    wall = wall[::-1]
                mesh.quad(surface, edge, (0.92, 0.94, 0.82, 0.84), "top")
                mesh.quad(wall, curb, (0.72, 0.74, 0.94, 0.95))
            for s, h, end in ((a, ha, k == 0), (b, hb, k == n - 1)):
                if end:
                    cap = (at(s, -h, 0.0), at(s, h, 0.0), at(s, h), at(s, -h))
                    mesh.quad(cap if s == b else cap[::-1], curb, 0.86)
            ax, _, az = at(a)
            bx, _, bz = at(b)
            pose = frame((ax + bx) * 0.5, (az + bz) * 0.5, math.atan2(bz - az, bx - ax))
            span = math.hypot(bx - ax, bz - az) * 0.5
            hz = max(ha, hb) + min(0.14, width * 0.06)
            self.collide("landscape_kerb", -span, -hz, span, hz, pose, 1)
            if (k + self.index) % 2 == 0 and length > 4:
                s = (a + b) * 0.5
                x, _, z = at(s, half(s) * 0.25)
                sprig = BLOSSOMS if (k + self.index) % 4 == 0 else HEDGE
                self.small_shrub(plants, x, z, 0.42, 0.52, sprig, rnd)

    @staticmethod
    def small_shrub(mesh, x, z, width, height, leaf, rnd):
        base, shoulder = [], []
        phase = rnd.uniform(0, math.tau)
        for i in range(5):
            t = phase + i * math.tau / 5
            r = width * rnd.uniform(0.75, 1.19)
            base.append(point(x + math.cos(t) * r * 0.71, z + math.sin(t) * r * 0.71, PLANTER_HEIGHT))
            shoulder.append(point(x + math.cos(t) * r, z + math.sin(t) * r,
                                  PLANTER_HEIGHT + height * rnd.uniform(0.45, 0.68)))
        top = point(x + width * 0.16, z - width * 0.12, PLANTER_HEIGHT + height * 0.83)
        for i in range(5):
            j = (i + 1) % 5
            mesh.quad((base[i], base[j], shoulder[j], shoulder[i]), material(LEAF_DARK if i % 3 == 0 else leaf), 0.84)
            mesh.quad((shoulder[i], shoulder[j], top, top), material(leaf), 0.98)

    def finish(self):
        self.terrain()
        next_bay = 1
        for i, wing in enumerate(self.wings):
            next_bay = self.build_wing(wing, next_bay, i == 0)
        assert next_bay == 11
        self.build_corner()
        self.build_facilities()
        self.perimeter()
        d = self.design
        assert d.right - d.left <= 83.0 and d.depth <= 50.0, (d.prefix, d.right - d.left, d.depth)
        assert d.left + 6.4 < self.exit_x < d.right - 6.4, (d.prefix, d.left, self.exit_x, d.right)
        assert math.hypot(self.exit_x, self.exit_z) >= 20.0, (d.prefix, self.exit_x, self.exit_z)
        self.spec["exitPoint"] = dict(self.world(self.exit_x, self.exit_z), y=ROAD_Y)
        self.spec["entryPoint"]["y"] = ROAD_Y
        self.spec["orientationYawRad"] = round(d.yaw, 6)
        self.spec["entryHeadingRad"] = round(math.atan2(-math.sin(d.yaw), math.cos(d.yaw)), 6)
        self.spec["exitHeadingRad"] = (
            self.spec["entryHeadingRad"] if self.exit_z else
            round(math.atan2(math.sin(d.yaw), -math.cos(d.yaw)), 6)
        )
        self.spec["widthM"], self.spec["depthM"] = round(d.right - d.left), round(d.depth)
        self.spec["styleId"] = d.prefix.upper() + "_" + d.layout.upper() + "_COMPACT"
        self.spec["roofType"] = d.roof.upper()
        self.spec["paletteId"] = "_".join(d.palette[:3]).upper()
        center = self.world((d.left + d.right) / 2, d.depth / 2)
        self.spec["center"], self.spec["mapPosition"] = dict(center, y=ROAD_Y), center
        poly = [self.world(x, z) for x, z in ((d.left, 0.0), (d.right, 0.0), (d.right, d.depth), (d.left, d.depth))]
        self.spec["plotPolygon"] = poly
        self.spec["apronBounds"] = {
            f"{key}{axis.upper()}": fun(p[axis] for p in poly)
            for key, fun in (("min", min), ("max", max)) for axis in ("x", "z")
        }
        triangles = sum(len(p.indices) // 3 for p in self.meshes.values())
        assert triangles < 14_000, (d.prefix, triangles)
        print(f"{d.prefix}: {triangles} triangles (site {self.spec['widthM']}m x {self.spec['depthM']}m)")

    def write_layout(self, stream):
        for value in (self.spec["id"], self.design.prefix):
            data = value.encode()
            stream.write(struct.pack("<H", len(data)))
            stream.write(data)
        stream.write(struct.pack("<III", len(self.boxes), len(self.ceilings), len(self.platform_polygons)))
        for name, x, z, hx, hz, yaw, mat in self.boxes:
            data = name.encode()
            stream.write(struct.pack("<H", len(data)))
            stream.write(data)
            stream.write(struct.pack("<5fB", x, z, hx, hz, yaw, mat))
        for quad in self.ceilings + self.platform_polygons:
            stream.write(struct.pack("<8f", *(v for pt in quad for v in pt)))


def format_manifest(manifest):
    def encoded(value):
        return json.dumps(value, ensure_ascii=False)

    entries = []
    for spec in manifest["terminals"]:
        lines = []
        for key, value in spec.items():
            if isinstance(value, list):
                items = ",\n".join("        " + encoded(item) for item in value)
                lines.append(f"      {encoded(key)}: [\n{items}\n      ]")
            else:
                lines.append(f"      {encoded(key)}: {encoded(value)}")
        entries.append("    {\n" + ",\n".join(lines) + "\n    }")
    header = [f"  {encoded(key)}: {encoded(value)}," for key, value in manifest.items() if key != "terminals"]
    return "{\n" + "\n".join(header) + '\n  "terminals": [\n' + ",\n".join(entries) + "\n  ]\n}\n"


def main():
    specs_file = ASSETS / "terminals.json"
    manifest = json.loads(specs_file.read_text(encoding="utf-8"))
    specs = manifest["terminals"]
    assert [s["id"].split("_")[0] for s in specs] == [d.prefix for d in DESIGNS]
    # Retain hand-edited source atlases. Add shaped bilingual boards in unused ground tiles.
    import subprocess
    subprocess.run(["java", "-Djava.awt.headless=true", str(ROOT / "tools/munnar/StandBoards.java"),
                    *(bay["destinations"][0].upper() for spec in specs[7:] for bay in spec["bays"])],
                   cwd=ROOT, check=True)
    terminals = [Terminal(i, spec, design) for i, (spec, design) in enumerate(zip(specs, DESIGNS))]
    light = Mesh("term_stand_street_light_v2")
    light.box(-0.05, -0.35, -0.05, 0.05, -0.25, 0.05, material(BLACK), 1.0)
    for terminal in terminals:
        elevation = terminal.spec["entryPoint"]["y"]
        terminal.finish()
        if terminal.index >= 7:
            for key in ("entryPoint", "exitPoint", "center"):
                terminal.spec[key]["y"] = elevation
    with (ASSETS / "kerala_bus_stands.bin").open("wb") as stream:
        stream.write(struct.pack("<4sII", b"KBS1", 1, len(terminals) * len(PARTS) + 1))
        light.write(stream)
        for terminal in terminals:
            for mesh in terminal.meshes.values():
                mesh.write(stream)
        stream.write(struct.pack("<4sI", b"BSL1", len(terminals)))
        for terminal in terminals:
            terminal.write_layout(stream)
    specs_file.write_text(format_manifest(manifest), encoding="utf-8")
    print("Compiled kerala_bus_stands.bin and updated terminals.json successfully.")


if __name__ == "__main__":
    main()
