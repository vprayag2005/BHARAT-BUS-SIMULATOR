#!/usr/bin/env python3
"""Build the entry-relative KBS1 meshes and the two 1024 px terminal atlases."""

import json
import math
import random
import struct
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets"
FONTS = ROOT / "app/src/main/res/font"
ARCH, GROUND = 93, 94
CUTOUT, GLOSS, EMIT, ROUGH = 1, 2, 4, 8
PITCH, BAY, DECK, REAR = 4.2, 14.0, 20.6, 24.8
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
    shift: float = 0


DESIGNS = (
    Design("triprayar", -math.pi / 2, -8, 82, 60, "straight", "flat_dark",
           ("42494c", "bd682f", "32383c", "d6d1c6"),
           ("Tea", "Snacks", "Recharge", "Ticket", "Enquiry"), "arch"),
    Design("chavakkad", 0, -7, 85, 60, "L", "barrel_coastal",
           ("d4dddd", "307678", "447677", "e2e8df"),
           ("Tea", "Fish Snacks", "Recharge", "Ticket", "Enquiry"), "coastal"),
    Design("chalakudy", -math.pi / 2, -8, 82, 60, "arc", "sawtooth_green",
           ("c8cecb", "4e755c", "b6c2ba", "e4e8e0"),
           ("Tea", "Bookstall", "Pharmacy", "Ticket", "Enquiry"), "green"),
    Design("guruvayur", 0, -95, 7, 60, "straight", "flat_tile_edge",
           ("e0d1ad", "ad8b55", "d5bd8d", "e8deca"),
           ("Flowers & Pooja", "Tea", "Snacks", "Ticket", "Enquiry"), "carved"),
    Design("sakthan", math.pi, -37, 49, 74, "straight", "flat_white",
           ("344960", "738493", "e3e6e3", "d7dedc"),
           ("Tea", "Bookstall", "Pharmacy", "Ticket", "Enquiry", "Recharge"), "kerala", shift=6),
    Design("vadakke", 0, -53, 34, 60, "L", "sawtooth_brick",
           ("744743", "d5bb93", "dcc8a7", "e8dece"),
           ("Tea", "Snacks", "Flowers", "Ticket", "Enquiry"), "gopuram", mirror=True),
    Design("shoranur", -math.pi / 2, -74, 16, 60, "arc", "barrel_rail",
           ("e2dfd6", "a74541", "a5a8a1", "e5e6de"),
           ("Tea", "Bookstall", "Ticket", "Enquiry", "Pharmacy"), "rail"),
)

SHOP_TITLES = ("Tea", "Snacks", "Bookstall", "Pharmacy", "Ticket", "Enquiry",
               "Recharge", "Flowers", "Flowers & Pooja", "Fish Snacks", "Toilets",
               "Drinking Water", "ENTRY", "EXIT", "Arrivals / Departures", "Railway Link")


def rgb(value):
    return tuple(bytes.fromhex(value))


@lru_cache(maxsize=None)
def font(size, family="oswald"):
    return ImageFont.truetype(FONTS / (family + ".ttf"), size)


def label(draw, rect, value, color, size, family="oswald"):
    x0, y0, x1, y1 = rect
    while draw.textlength(value, font=font(size, family)) > x1 - x0 - 8 and size > 6:
        size -= 1
    draw.text(((x0 + x1) // 2, (y0 + y1) // 2), value, fill=color,
              font=font(size, family), anchor="mm")


def title_rect(index):
    return 0, index * 58, 448, index * 58 + 58


def destination_rect(index, number):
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


def uv(rect, pad=2):
    a, b, c, d = rect
    return (a + pad) / 1024, (b + pad) / 1024, (c - pad) / 1024, (d - pad) / 1024


def material(index, layer=ARCH, flags=0):
    return layer, flags, uv(tile_rect(index, layer))


def board(rect, flags=0):
    return ARCH, flags, uv(rect)


WHITE, STEEL, GLASS, ROOF, TILE, SHUTTER, WOOD, LED, BLACK, GOLD = range(28, 38)
LEAF, LEAF_LIGHT, LEAF_DARK, CONCRETE, WATER, OCHRE, CRATE, RED = range(38, 46)
SOIL, HEDGE, CREAM, BRICK, GRILLE, CLOCK = range(46, 52)
LEAF_INNER, LEAF_OLIVE, LEAF_GOLD, GULMOHAR_FLOWERS, PALM_BARK, BLOSSOMS, TREE_BARK = range(52, 59)
ASPHALT, ASPHALT_SHADOW, TRACKS, PAVER, PAVER_COOL, TACTILE, PAINT, SAFETY, KERB, GRASS, WALK = range(11)
TURF = (GRASS, 11, 12, 13)
TURF_EDGE, DAMP_SOIL, LITTER_SOIL = 14, 30, 31
PLANTER_HEIGHT = .165

# Height, trunk radius, crown spread and crown depth, in metres.
TREE_SPECIES = {
    "coconut": (7.4, .24, 2.65, 1.0),
    "mango": (6.4, .34, 2.4, 2.55),
    "rain tree": (6.7, .38, 3.2, 1.68),
    "jackfruit": (7.3, .28, 1.78, 2.66),
    "banyan": (7.0, .45, 3.25, 2.15),
    "neem": (6.2, .27, 2.12, 2.18),
    "gulmohar": (5.9, .32, 2.92, 1.52),
}
STAND_TREES = {
    "triprayar": ("banyan", "neem", "coconut", "mango", "gulmohar", "jackfruit"),
    "chavakkad": ("coconut", "rain tree", "coconut", "neem", "coconut"),
    "chalakudy": ("rain tree", "neem", "jackfruit", "gulmohar", "mango"),
    "guruvayur": ("banyan", "mango", "neem", "coconut", "jackfruit"),
    "sakthan": ("gulmohar", "rain tree", "neem", "mango", "jackfruit"),
    "vadakke": ("mango", "neem", "banyan", "gulmohar", "jackfruit"),
    "shoranur": ("rain tree", "jackfruit", "neem", "gulmohar", "banyan"),
}
FOLIAGE_SPECIES = ("rain tree", "mango", "jackfruit", "banyan", "neem", "gulmohar", "coconut")


def foliage_rect(slot):
    return slot * 128, 852, (slot + 1) * 128, 980


def make_foliage_tiles(atlas):
    # RGB ETC2 is shared with architecture. Store binary coverage in blue and retain hue in red/green.
    palettes = ((49, 86), (53, 81), (40, 69), (58, 87), (63, 94), (50, 84), (65, 93))
    for slot, (red, green) in enumerate(palettes):
        tile = Image.new("RGB", (128, 128), (red, green, 0))
        draw = ImageDraw.Draw(tile)
        rng = random.Random(724 + slot)

        def leaf(base, tip, width, shade):
            ax, ay = base
            bx, by = tip
            dx, dy = bx - ax, by - ay
            length = max(1, math.hypot(dx, dy))
            nx, ny = -dy / length * width, dx / length * width
            color = (red + shade, green + shade, 255)
            outline = [(ax, ay), (ax + .28 * dx + .77 * nx, ay + .28 * dy + .77 * ny),
                       (ax + .55 * dx + nx, ay + .55 * dy + ny),
                       (ax + .78 * dx + .50 * nx, ay + .78 * dy + .50 * ny), (bx, by),
                       (ax + .76 * dx - .55 * nx, ay + .76 * dy - .55 * ny),
                       (ax + .47 * dx - nx, ay + .47 * dy - ny),
                       (ax + .22 * dx - .73 * nx, ay + .22 * dy - .73 * ny)]
            draw.polygon(outline, fill=color)
            draw.polygon((outline[0], outline[1], outline[2], outline[3], outline[4]),
                         fill=(red + shade + 7, green + shade + 10, 255))
            vein = (red + shade + 18, green + shade + 20, 255)
            draw.line((ax + dx * .10, ay + dy * .10, ax + dx * .92, ay + dy * .92), fill=vein)
            if width > 4:
                for location in (.34, .54):
                    x, y = ax + dx * location, ay + dy * location
                    for side in (-1, 1):
                        draw.line((x, y, x + dx * .11 + nx * .57 * side, y + dy * .11 + ny * .57 * side),
                                  fill=(red + shade + 12, green + shade + 15, 255))

        if slot == 6:
            draw.line((2, 64, 126, 64), fill=(86, 103, 255), width=4)
            for side in (-1, 1):
                for j in range(6):
                    x = 4 + j * 19
                    leaf((x, 64), (min(125, x + 21), 64 + side * rng.randint(43, 60)),
                         rng.uniform(4, 6), rng.randrange(-11, 20))
        else:
            fine = slot in (0, 4, 5)
            spine = [(60, 117), (64, 82), (62, 47), (68, 12)]
            draw.line(spine, fill=(79, 100, 255), width=2)
            for side in (-1, 1):
                for j in range(4):
                    y = 99 - j * 23
                    end_x = 64 + side * rng.uniform(28, 41)
                    end_y = y - rng.uniform(7, 20)
                    draw.line((63, y, end_x, end_y), fill=(73, 95, 255), width=2)
                    for k in range(5 if fine else 3):
                        s = .29 + k * (.15 if fine else .23)
                        px, py = 63 + (end_x - 63) * s, y + (end_y - y) * s
                        direction = -1 if k % 2 == 0 else 1
                        leaf((px, py), (px + side * rng.uniform(8, 17), py + direction * rng.uniform(9, 19)),
                             rng.uniform(3.4, 6.5) if fine else rng.uniform(5.2, 9.1), rng.randrange(-12, 23))
            leaf((63, 31), (68, 4), 5 if fine else 9, 16)
            if slot == 5:
                for _ in range(15):
                    x, y = rng.randrange(15, 112), rng.randrange(12, 97)
                    if tile.getpixel((x, y))[2]:
                        draw.ellipse((x - 2, y - 2, x + 2, y + 1), fill=(142, 103, 255))
        atlas.paste(tile, foliage_rect(slot)[:2])
    fence = Image.new("RGB", (128, 128), (62, 80, 0))
    draw = ImageDraw.Draw(fence)
    for x in (16, 48, 80, 112):
        draw.rectangle((x - 1, 0, x, 127), fill=(62, 80, 255))
    atlas.paste(fence, foliage_rect(7)[:2])


def noise_tile(atlas, rect, color, seed, spread=5):
    x0, y0, x1, y1 = rect
    rng = random.Random(seed)
    width, height = x1 - x0, y1 - y0
    pixels = []
    for y in range(height):
        for x in range(width):
            grain = rng.gauss(0, spread) + 1.5 * math.sin(x * 0.18 + y * 0.12)
            pixels.append(tuple(max(0, min(255, round(c + grain))) for c in color))
    swatch = Image.new("RGB", (width, height))
    swatch.putdata(pixels)
    atlas.paste(swatch, (x0, y0))


def turf_tile(atlas, slot, seed):
    rng = random.Random(seed)
    x0, y0, _, _ = tile_rect(slot, GROUND)
    tile = Image.new("RGB", (128, 128))
    # Interpolated coarse fields give wet depressions, sunlit growth and sparse dry patches.
    fields = []
    for size in (5, 12, 32):
        field = Image.new("L", (size, size))
        field.putdata([rng.randrange(256) for _ in range(size * size)])
        fields.append(field.resize(tile.size, Image.Resampling.BICUBIC).load())
    px = tile.load()
    for y in range(128):
        for x in range(128):
            coarse, patch, fine = (field[x, y] for field in fields)
            value = (coarse * .55 + patch * .32 + fine * .13) / 255
            value = max(0, min(1, value + {11: -.09, 12: .06, 13: .14}.get(slot, 0)))
            dark, green, gold = (28, 53, 30), (55, 83, 38), (112, 108, 55)
            lo, hi, fraction = (dark, green, value / .64) if value < .64 else (green, gold, (value - .64) / .36)
            edge = 75 + 19 * math.sin(x * .11 + seed) + 12 * math.sin(x * .25)
            is_soil = slot in (DAMP_SOIL, LITTER_SOIL) or (slot == TURF_EDGE and y > edge + (fine - 128) * .15)
            grain = rng.gauss(0, 3.1)
            if slot == TURF_EDGE and y >= 109:
                color = (139, 137, 125) if y > 112 else (111, 108, 96)
            elif is_soil:
                color = (47 + value * 12, 39 + value * 9, 29 + value * 6)
            else:
                color = tuple(a + (b - a) * fraction for a, b in zip(lo, hi))
            px[x, y] = tuple(round(c + grain) for c in color)
    draw = ImageDraw.Draw(tile)
    for _ in range(700):
        x, y = rng.randrange(126), rng.randrange(124)
        r, g, b = px[x, y]
        if g > r + 6:
            shade = rng.choice((-10, 8, 13))
            draw.line((x, y + 2, x + rng.randint(-1, 2), y), fill=(r + shade, g + shade, b + shade))
        elif slot == LITTER_SOIL and rng.random() < .18:
            dx, dy = rng.choice((-4, 3, 4)), rng.choice((-3, -2, 3))
            draw.polygon(((x, y), (x + dx, y + dy), (x + dx, y + dy + 2), (x + 2, y + 2)),
                         fill=rng.choice(((121, 87, 44), (92, 73, 38), (76, 79, 40), (137, 105, 53))))
    atlas.paste(tile, (x0, y0))


def make_atlases(specs):
    architecture = Image.new("RGB", (1024, 1024), "#24313a")
    draw = ImageDraw.Draw(architecture)
    for index, (spec, design) in enumerate(zip(specs, DESIGNS)):
        for offset, color in enumerate(design.palette):
            slot = index * 4 + offset
            rect = tile_rect(slot, ARCH)
            noise_tile(architecture, rect, rgb(color), slot, 2)
            if design.prefix == "vadakke" and offset == 0:
                x, y, _, _ = rect
                for row in range(8):
                    draw.line((x, y + row * 8, x + 63, y + row * 8), fill="#a18472")
                    for col in range(4):
                        px = x + col * 16 + (row % 2) * 8
                        draw.line((px, y + row * 8, px, y + row * 8 + 7), fill="#a18472")
        rect = title_rect(index)
        x0, y0, x1, y1 = rect
        title_bg = "#" + design.palette[2]
        light_bg = sum(rgb(design.palette[2])) > 360
        title_fg = "#5b452b" if design.prefix == "guruvayur" else ("#23313d" if light_bg else "#fff0d8")
        draw.rectangle((x0, y0, x1 - 1, y1 - 1), fill=title_bg)
        label(draw, (x0, y0 + 2, x1, y0 + 31), spec["englishName"].upper(), title_fg, 29)
        draw.line((12, y1 - 4, x1 - 12, y1 - 4), fill="#efcca1", width=2)
        for bay in spec["bays"]:
            number = bay["bayNumber"]
            a, b, c, d = destination_rect(index, number)
            draw.rectangle((a, b, c - 1, d - 1), fill="#191d20")
            label(draw, (a + 26, b, c, d), bay["destinations"][0].upper(), "#ffc66c", 15)
            draw.rounded_rectangle((a + 4, b + 3, a + 24, d - 4), radius=3, fill="#324958")
            label(draw, (a + 1, b, a + 27, d), str(number), "#fff0d9", 15)
        a, b, c, d = arrival_rect(index)
        draw.rectangle((a, b, c - 1, d - 1), fill="#141e24")
        label(draw, (a, b + 2, c, b + 18), "ARRIVALS / DEPARTURES", "#f3e7d6", 15)
        for i, bay in enumerate(spec["bays"][:3]):
            label(draw, (a, b + 19 + i * 15, c, b + 34 + i * 15),
                  f"{i + 1:02d}   {bay['destinations'][0].upper()}   {'BOARDING' if i == 0 else 'SCHEDULED'}",
                  "#f3ad5e", 13, "jetbrains_mono")
    for index, title in enumerate(SHOP_TITLES):
        a, b, c, d = facility_rect(index)
        colors = ("#445b57", "#76563f", "#466477", "#326253", "#334855", "#334855",
                  "#395b66", "#715767", "#74563f", "#386368")
        draw.rectangle((a, b, c - 1, d - 1), fill=colors[index % len(colors)])
        label(draw, (a, b, c, d), title.upper(), "#f7efdb", 19)
    colors = ("f0ede0", "3e5058", "56737b", "a9b6b7", "9e5646", "69716e", "6f5040",
              "fff1c8", "242c31", "b79a53", "456941", "63814a", "344f36", "aead9e",
              "68a6a1", "bd8a46", "b08e68", "b95143", "6d5e4d", "4b6943", "dcd2b8",
              "7b5145", "6c716b", "ebe5ce", "293f2a", "6b8943", "81994d",
              "486638", "79715e", "487144", "695d52")
    for index, color in enumerate(colors, WHITE):
        rect = tile_rect(index, ARCH)
        noise_tile(architecture, rect, rgb(color), index, 2)
        x, y, _, _ = rect
        if index in (SHUTTER, TILE, ROOF, GRILLE):
            step = 8 if index != GRILLE else 4
            for p in range(step, 64, step):
                if index == ROOF:
                    draw.line((x + p, y, x + p, y + 63), fill="#879696")
                else:
                    draw.line((x, y + p, x + 63, y + p),
                              fill={SHUTTER: "#565e5c", TILE: "#764035", GRILLE: "#404747"}[index])
        if index == GLASS:
            draw.polygon([(x, y + 33), (x + 61, y + 2), (x + 63, y + 20), (x, y + 50)], fill="#718e94")
        if index in (LEAF, LEAF_LIGHT, LEAF_DARK, HEDGE, WOOD, LEAF_INNER, LEAF_OLIVE,
                     LEAF_GOLD, GULMOHAR_FLOWERS, PALM_BARK, BLOSSOMS):
            rng = random.Random(index)
            base = rgb(color)
            for _ in range(240):
                a, b = rng.randint(2, 61), rng.randint(2, 61)
                delta = rng.choice((-21, -11, 6, 14, 24))
                tint = tuple(max(0, min(255, c + delta)) for c in base)
                if index in (WOOD, PALM_BARK):
                    draw.line((x + a, y + b, x + min(63, a + rng.randint(-2, 1)),
                               y + min(63, b + rng.randint(4, 18))), fill=tint)
                else:
                    draw.ellipse((x + a - 1, y + b - 1, x + a + 2, y + b + 1), fill=tint)
                    if index in (GULMOHAR_FLOWERS, BLOSSOMS) and rng.random() < .09:
                        flower = "#bd643f" if index == GULMOHAR_FLOWERS else rng.choice(("#cf9d9c", "#dfc29f"))
                        draw.ellipse((x + a - 1, y + b - 2, x + a + 2, y + b + 2), fill=flower)
            if index == PALM_BARK:
                for y0 in range(5, 62, 7):
                    ring = [(x + n, y + y0 + round(math.sin(n * .15) * .7)) for n in range(64)]
                    draw.line(ring, fill="#4e473c")
                    draw.line([(a, b + 1) for a, b in ring], fill="#96907c")
        if index == CLOCK:
            draw.ellipse((x + 3, y + 3, x + 60, y + 60), fill="#ddd8c6", outline="#2d343b", width=3)
            for h in range(12):
                t = math.tau * h / 12
                draw.line((x + 32 + 21 * math.sin(t), y + 32 - 21 * math.cos(t),
                           x + 32 + 26 * math.sin(t), y + 32 - 26 * math.cos(t)), fill="#303b42", width=2)
            draw.line((x + 21, y + 19, x + 32, y + 32, x + 48, y + 25), fill="#303b42", width=3)
        if index == TREE_BARK:
            rng = random.Random(282)
            for n in range(26):
                start = rng.randint(2, 60)
                line = [(x + max(0, min(63, start + int(2 * math.sin(t * .16 + n)))),
                         y + t) for t in range(rng.randint(0, 16), 64, 4)]
                draw.line(line, fill=rng.choice(("#433c35", "#51473d", "#58514a")), width=1)
                draw.line([(min(x + 63, a + 1), b) for a, b in line], fill="#82766b")
            for _ in range(47):
                a, b = rng.randint(5, 57), rng.randint(6, 58)
                draw.ellipse((x + a - 2, y + b - 2, x + a + 2, y + b + 3),
                             fill=rng.choice(("#63644b", "#5b6449", "#74745a")))
    make_foliage_tiles(architecture)
    architecture.save(ASSETS / "terminal_pbr/term_architecture_atlas.png", optimize=True)

    ground = Image.new("RGB", (1024, 1024), "#44484a")
    draw = ImageDraw.Draw(ground)
    colors = ("434849", "363d3e", "3b4142", "baad97", "a9b3ad", "c3a963", "d9ddd1",
              "eabf53", "333637", "657950", "a69e8e")
    for i, color in enumerate(colors):
        noise_tile(ground, tile_rect(i, GROUND), rgb(color), 110 + i, 5 if i <= TRACKS else 3)
    for slot in (*TURF, TURF_EDGE, DAMP_SOIL, LITTER_SOIL):
        turf_tile(ground, slot, 670 + slot)
    for i in (PAVER, PAVER_COOL, WALK):
        x, y, _, _ = tile_rect(i, GROUND)
        rng = random.Random(i)
        for r in range(8):
            offset = (r % 2) * 16
            for c in range(-1, 4):
                left, right = max(0, c * 32 + offset), min(127, (c + 1) * 32 + offset - 1)
                if left > right:
                    continue
                color = rgb(colors[i])
                delta = rng.randint(-13, 11)
                draw.rectangle((x + left, y + r * 16, x + right, y + r * 16 + 15),
                               fill=tuple(v + delta for v in color))
                draw.line((x + left, y + r * 16, x + right, y + r * 16), fill="#898477")
                if left > 0:
                    draw.line((x + left, y + r * 16, x + left, y + r * 16 + 15), fill="#938c7f")
    x, y, _, _ = tile_rect(TACTILE, GROUND)
    for a in range(8, 128, 16):
        for b in range(8, 128, 16):
            draw.ellipse((x + a - 3, y + b - 3, x + a + 3, y + b + 3), fill="#9c8344")
            draw.ellipse((x + a - 3, y + b - 4, x + a + 2, y + b + 1), fill="#e2c579")
    for number in range(1, 11):
        rect = tile_rect(15 + number, GROUND)
        noise_tile(ground, rect, rgb(colors[ASPHALT_SHADOW]), 160 + number, 3)
        label(draw, rect, str(number), "#e0e2d6", 86)
    for i, sign in enumerate((1, -1, 0)):
        x, y, _, _ = tile_rect(27 + i, GROUND)
        noise_tile(ground, tile_rect(27 + i, GROUND), rgb(colors[ASPHALT]), 180 + i, 3)
        points = [(50, 105), (50, 50), (35, 50), (64, 17), (93, 50), (78, 50), (78, 105)]
        angle = sign * math.pi / 2
        draw.polygon([(x + 64 + (a - 64) * math.cos(angle) - (b - 64) * math.sin(angle),
                       y + 64 + (a - 64) * math.sin(angle) + (b - 64) * math.cos(angle)) for a, b in points],
                     fill="#d9ddd1")
    ground.save(ASSETS / "terminal_pbr/term_ground_atlas.png", optimize=True)


def point(x, z, y=0):
    return x, y, z


def rotate(x, z, yaw):
    return x * math.cos(yaw) - z * math.sin(yaw), x * math.sin(yaw) + z * math.cos(yaw)


class Mesh:
    def __init__(self, name):
        self.name = name
        self.vertices = []
        self.indices = []

    def quad(self, pts, mat, ao=1.0, kind="face", normals=None):
        a, b, c, _ = pts
        ab = [b[i] - a[i] for i in range(3)]
        ac = [c[i] - a[i] for i in range(3)]
        normal = tuple(ac[(i + 1) % 3] * ab[(i + 2) % 3] - ac[(i + 2) % 3] * ab[(i + 1) % 3]
                       for i in range(3))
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
        self.vertices.extend((*p, *n, *tex, float((layer << 4) | flags), shade)
                             for p, tex, shade, n in zip(surface, uv_coords, colors, normals or (normal,) * 4))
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
            self.quad((lo[i], lo[j], hi[j], hi[i]), mat, (ao, ao, 1, 1))
        self.quad(hi, mat, kind="top")
        if bottom:
            self.quad(hi if y0 == y1 else lo[::-1], mat, ao, "top")

    def panel(self, x, z, y, width, height, mat, pose=None):
        transform = point if pose is None else pose
        self.quad((transform(x - width / 2, z, y), transform(x + width / 2, z, y),
                   transform(x + width / 2, z, y + height), transform(x - width / 2, z, y + height)),
                  mat)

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
            self.quad(ends[::-1], mat, (1, 1, ao, ao))

    def write(self, stream):
        name = self.name.encode()
        stream.write(struct.pack("<H", len(name)))
        stream.write(name)
        hx = max(abs(p[0]) for p in self.vertices)
        hz = max(abs(p[2]) for p in self.vertices)
        hy = max(p[1] for p in self.vertices)
        assert len(self.vertices) <= 65535, self.name
        stream.write(struct.pack("<fffII", max(hx, .01), max(hz, .01), max(hy, .01),
                                 len(self.vertices), len(self.indices)))
        for p in self.vertices:
            stream.write(struct.pack("<10f", *p))
        stream.write(struct.pack(f"<{len(self.indices)}H", *self.indices))
        stream.write(struct.pack("<II", 0, 0))


def frame(cx, cz, yaw=0):
    def apply(x, z, y=0):
        dx, dz = rotate(x, z, yaw)
        return cx + dx, y, cz + dz
    return apply


class Wing:
    def __init__(self, count, pose, arc=False):
        self.count, self.pose, self.arc = count, pose, arc

    def shape(self, u, v, y=0):
        if not self.arc:
            return self.pose(u, v, y)
        radius = 59
        t = u / radius
        return self.pose((radius + v) * math.sin(t), (radius + v) * math.cos(t) - radius, y)

    def at(self, u):
        x, _, z = self.shape(u, 0)
        xx, _, zz = self.shape(u + .01, 0)
        return frame(x, z, math.atan2(zz - z, xx - x))

    def bounds(self, i):
        return (i - self.count / 2) * PITCH, (i + 1 - self.count / 2) * PITCH


def make_wings(design):
    center = (design.left + design.right) / 2 + design.shift
    front = design.depth - REAR - 2.4
    if design.layout != "L":
        return [Wing(10, frame(center, front), design.layout == "arc")], None
    if design.mirror:
        corner = center - 3
        return [Wing(6, frame(corner + 3 * PITCH, front)),
                Wing(4, frame(corner, front - 2 * PITCH, math.pi / 2))], (corner, front, -1)
    corner = center + 3
    return [Wing(6, frame(corner - 3 * PITCH, front)),
            Wing(4, frame(corner, front - 2 * PITCH, -math.pi / 2))], (corner, front, 1)


PARTS = ("apron", "platform", "shops", "compound_wall", "canopy", "signs", "trees", "props", "building")


class Terminal:
    def __init__(self, index, spec, design):
        self.index, self.spec, self.design = index, spec, design
        self.meshes = {part: Mesh(f"term_{design.prefix}_{part}_v2") for part in PARTS}
        self.boxes = []
        self.ceilings = []
        self.platform_polygons = []
        self.wings, self.corner = make_wings(design)
        self.wall, self.accent, self.fascia, self.lining = [material(index * 4 + i) for i in range(4)]
        self.steel, self.white, self.led = material(STEEL, flags=GLOSS), material(WHITE), material(LED, flags=EMIT)
        self.entry = spec["entryPoint"]
        exit_point = spec["exitPoint"]
        self.exit_x, self.exit_z = rotate(exit_point["x"] - self.entry["x"],
                                          exit_point["z"] - self.entry["z"], -design.yaw)
        self.exit_x = round(self.exit_x, 3)
        self.exit_z = design.depth if self.exit_z > 10 else 0

    def world(self, x, z):
        dx, dz = rotate(x, z, self.design.yaw)
        return {"x": round(self.entry["x"] + dx, 4), "z": round(self.entry["z"] + dz, 4)}

    def collide(self, name, x0, z0, x1, z1, pose=point, material_id=0):
        x, _, z = pose((x0 + x1) / 2, (z0 + z1) / 2)
        xx, _, zz = pose((x0 + x1) / 2 + 1, (z0 + z1) / 2)
        self.boxes.append((name, x, z, abs(x1 - x0) / 2, abs(z1 - z0) / 2,
                           math.atan2(zz - z, xx - x), material_id))

    def band(self, mesh, wing, a, b, v0, v1, y, mat, ao=1):
        mesh.plane(a, v0, b, v1, y, mat, ao, wing.shape)

    def volume_footprint(self, wing, a, b, near, far):
        return [(x, z) for x, _, z in (wing.shape(u, v) for u, v in
                ((a, near), (b, near), (b, far), (a, far)))]

    def roof_profile(self):
        style = self.design.roof
        if style.startswith("barrel"):
            return [(-.4 + i * (REAR + .7) / 12, 6.12 + 1.22 * math.sin(math.pi * i / 12),
                     material(ROOF)) for i in range(13)]
        if style.startswith("sawtooth"):
            return [(-.4, 6.15, material(ROOF)), (6, 7.35, material(GLASS, flags=GLOSS)),
                    (6.32, 6.13, material(ROOF)), (12, 7.25, material(GLASS, flags=GLOSS)),
                    (12.32, 6.12, material(ROOF)), (18, 7.24, material(GLASS, flags=GLOSS)),
                    (18.32, 6.12, material(ROOF)), (REAR + .3, 6.3, material(ROOF))]
        if style == "flat_tile_edge":
            return [(-.65, 6.12, material(TILE)), (1.35, 6.79, material(TILE)),
                    (2.35, 6.23, self.fascia), (REAR + .3, 6.32, self.fascia)]
        return [(-.4, 6.28, self.fascia), (REAR + .3, 6.38, material(ROOF))]

    def build_wing(self, wing, bay_number, first):
        platform, roof, ground, signs, shell, props = (
            self.meshes[p] for p in ("platform", "canopy", "apron", "signs", "building", "props"))
        profile = self.roof_profile()
        for i in range(wing.count):
            a, b = wing.bounds(i)
            m = (a + b) * .5
            stand_pose = wing.at(m)
            self.ceilings.append(self.volume_footprint(wing, a, b, profile[0][0], profile[-1][0]))
            self.platform_polygons.append(self.volume_footprint(wing, a, b, BAY, DECK))
            paver = PAVER_COOL if (i + self.index) % 4 == 2 else PAVER
            for v0, v1, mat in ((BAY, BAY + .15, SAFETY), (BAY + .15, BAY + .60, TACTILE),
                                 (BAY + .60, BAY + 3.7, paver), (BAY + 3.7, DECK, PAVER_COOL)):
                self.band(platform, wing, a, b, v0, v1, .4, material(mat, GROUND, GLOSS if mat == paver else 0), .86)
            platform.quad((wing.shape(a, BAY, 0), wing.shape(b, BAY, 0),
                           wing.shape(b, BAY, .4), wing.shape(a, BAY, .4)), material(KERB, GROUND), .84)
            platform.quad((wing.shape(a, BAY - .015, .24), wing.shape(b, BAY - .015, .24),
                           wing.shape(b, BAY - .015, .4), wing.shape(a, BAY - .015, .4)),
                          material(SAFETY, GROUND), .92)
            # The curved deck edges and OBBs follow the same bay cross sections.
            deck_width = math.dist(wing.shape(a, BAY), wing.shape(b, BAY))
            self.collide("platform_deck", -deck_width / 2, BAY + .14, deck_width / 2, DECK,
                         stand_pose, 1)
            self.band(ground, wing, a, b, 0, BAY, .004, material(ASPHALT_SHADOW, GROUND, ROUGH), .87)
            for track in (-.94, .94):
                self.band(ground, wing, m + track - .19, m + track + .19, 2.2, 12.6,
                          .008, material(TRACKS, GROUND, ROUGH), .84)
            edges = [a] if i < wing.count - 1 else [a, b]
            for edge in edges:
                self.band(ground, wing, edge - .06, edge + .06, 0, BAY - .05, .015,
                          material(PAINT, GROUND), .96)
            self.band(ground, wing, a, b, 0, .12, .015, material(PAINT, GROUND), .96)
            layer, flags, (u, v, U, V) = material(15 + bay_number, GROUND)
            ground.plane(-.67, .72, .67, 2.06, .017, (layer, flags, (u, V, U, v)), .9, stand_pose)
            for j, ((v0, y0, mat), (v1, y1, _)) in enumerate(zip(profile, profile[1:])):
                roof.quad((wing.shape(a, v0, y0), wing.shape(b, v0, y0),
                           wing.shape(b, v1, y1), wing.shape(a, v1, y1)), mat, .96, "top")
                soffit = self.lining if j % 2 else self.white
                roof.quad((wing.shape(b, v0, SOFFIT), wing.shape(a, v0, SOFFIT),
                           wing.shape(a, v1, SOFFIT), wing.shape(b, v1, SOFFIT)), soffit, .72, "top")
                for u, end in ((a, i == 0), (b, i == wing.count - 1)):
                    if end:
                        edge = [wing.shape(u, v0, SOFFIT), wing.shape(u, v0, y0),
                                wing.shape(u, v1, y1), wing.shape(u, v1, SOFFIT)]
                        roof.quad(edge if i == 0 else edge[::-1], self.fascia)
            for end, (v, top, _) in enumerate((profile[0], profile[-1])):
                face = [wing.shape(a, v, SOFFIT), wing.shape(b, v, SOFFIT),
                        wing.shape(b, v, top), wing.shape(a, v, top)]
                roof.quad(face if end == 0 else face[::-1], self.fascia)
            front = profile[0][0]
            roof.box(-2.05, SOFFIT - .05, front - .03, 2.05, SOFFIT + .015, front + .06,
                     self.accent, pose=stand_pose)
            for v in (1.7, 13.4, 17.0):
                roof.box(-1.45, SOFFIT - .08, v, 1.45, SOFFIT - .045, v + .09,
                         self.led, pose=stand_pose, bottom=True)
            # Front cantilever leaves the full bay and entry aisle clear.
            if i % 2 == 0:
                for v in (BAY + .27, DECK + .25):
                    roof.box(-.16, .4, v - .16, .16, SOFFIT, v + .16, self.steel, .56, stand_pose)
                    roof.box(-.23, .4, v - .23, .23, .55, v + .23, self.fascia, .56, stand_pose)
                    self.collide("steel_column", -.17, v - .17, .17, v + .17, stand_pose, 2)
                roof.box(-.13, SOFFIT - .25, front + .6, .13, SOFFIT, DECK + 1,
                         self.steel, pose=stand_pose, bottom=True)
            for dx in (-1.04, 1.04):
                signs.box(dx - .021, 4.98, -.25, dx + .021, SOFFIT, -.215, self.steel, pose=stand_pose)
            signs.box(-1.79, 4.73, -.30, 1.79, 5.10, -.22, material(BLACK), pose=stand_pose, bottom=True)
            signs.panel(0, -.304, 4.74, 3.55, .35, board(destination_rect(self.index, bay_number), EMIT), stand_pose)
            # Secondary horizontal accent and concrete end wall breaks.
            shell.box(-deck_width / 2, .4, REAR - .35, deck_width / 2, 4.0, REAR, self.wall, .77, stand_pose)
            shell.box(-deck_width / 2, 3.94, REAR - .39, deck_width / 2, 4.16, REAR + .05, self.accent, pose=stand_pose)
            shell.box(-2.03, 3.15, DECK - .12, 2.03, 3.39, DECK + .28, self.accent, pose=stand_pose)
            shell.box(-1.95, 3.39, DECK - .12, 1.95, 4.04, DECK + .02,
                      material(GLASS, flags=GLOSS), pose=stand_pose)
            for mullion in (-1.96, 0, 1.96):
                shell.box(mullion - .028, 3.38, DECK - .165, mullion + .028, 4.05, DECK - .09,
                          self.steel, pose=stand_pose)
            self.collide("rear_wall", -deck_width / 2, REAR - .36, deck_width / 2, REAR + .01,
                         stand_pose, 0)
            if bay_number % 2 == 0:
                self.light(props, stand_pose, 0, DECK - .8)
            cx, _, cz = wing.shape(m, BAY / 2)
            fx, _, fz = wing.shape(m, 0)
            dx, dz = rotate(fx - cx, fz - cz, self.design.yaw)
            entry = self.spec["bays"][bay_number - 1]
            entry.update(zone="PLATFORM_MAIN" if first else "PLATFORM_RETURN",
                         cx=self.world(cx, cz)["x"], cz=self.world(cx, cz)["z"],
                         headingRad=round(math.atan2(dx, dz), 6))
            bay_number += 1
        if first:
            title_width = 13.8 if self.design.prefix == "sakthan" else 11.6
            pose = wing.at(0)
            signs.box(-title_width / 2 - .12, 5.63, profile[0][0] - .20,
                      title_width / 2 + .12, 7.17, profile[0][0] - .02,
                      self.fascia, pose=pose, bottom=True)
            signs.panel(0, profile[0][0] - .205, 5.66, title_width, 1.48,
                        board(title_rect(self.index)), pose)
            signs.box(-title_width * .46, 5.659, profile[0][0] - .208,
                      title_width * .46, 5.697, profile[0][0] - .201, self.led, pose=pose, bottom=True)
        return bay_number

    def build_corner(self):
        if self.corner is None:
            return
        x, z, sign = self.corner
        wall, roof, deck = (self.meshes[key] for key in ("building", "canopy", "platform"))
        x1, x2 = sorted((x, x + sign * (REAR + .25)))
        roof.box(x1, SOFFIT, z, x2, 6.24, z + REAR + .25, self.fascia, .76, bottom=True)
        self.ceilings.append([(x1, z), (x2, z), (x2, z + REAR + .25), (x1, z + REAR + .25)])
        # Two landings bridge the boarding platforms around the return.
        for a, b, near, far in ((x, x + sign * REAR, z + BAY, z + REAR),
                                (x + sign * BAY, x + sign * DECK, z, z + BAY)):
            inner, outer = sorted((a, b))
            deck.box(inner, 0, near, outer, .4, far, material(PAVER, GROUND), .72)
            self.collide("platform_corner", inner, near, outer, far, material_id=1)
            self.platform_polygons.append([(inner, near), (outer, near), (outer, far), (inner, far)])
        back_x = x + sign * (REAR - .27)
        wall.box(back_x - .15, .4, z, back_x + .15, 4.05, z + REAR, self.wall)
        self.collide("corner_wall", back_x - .15, z, back_x + .15, z + REAR)
        wall.box(x1, .4, z + REAR - .34, x2, 4.05, z + REAR, self.wall)
        self.collide("corner_wall", x1, z + REAR - .34, x2, z + REAR)

    def build_facilities(self):
        shops, shell, signs, props = (self.meshes[p] for p in ("shops", "building", "signs", "props"))
        locations = []
        for wing in self.wings:
            locations.extend(wing.at(sum(wing.bounds(i)) / 2) for i in range(wing.count))
        # Break the rear frontage between retail, an open waiting concourse and public facilities.
        slots = (0, 1, 2, 5, 6, 8) if len(self.design.shops) == 6 else (0, 1, 2, 5, 6)
        for i, (slot, name) in enumerate(zip(slots, self.design.shops)):
            pose = locations[slot]
            z = DECK + .18
            shops.box(-1.88, .4, z, -1.59, 3.16, REAR - .38, self.wall, .72, pose)
            shops.box(1.59, .4, z, 1.88, 3.16, REAR - .38, self.wall, .72, pose)
            shops.box(-1.6, 1.87, z + .07, 1.6, 2.86, z + .13, material(SHUTTER), .87, pose)
            shops.box(-1.6, .4, z + .10, 1.6, 1.02, z + .72, self.wall, .75, pose)
            shops.box(-1.7, 1.02, z - .21, 1.7, 1.12, z + .72,
                      material(WOOD if i % 2 == 0 else CONCRETE), .85, pose)
            shops.box(-1.94, 2.85, z - 1.1, 1.94, 3.02, z + .04, self.accent, .9, pose, True)
            signs.panel(0, z - .055, 3.03, 3.25, .44, board(facility_rect(SHOP_TITLES.index(name))), pose)
            for j in range(6):
                x = -1.35 + j * .47
                top = 1.24 + .11 * ((j * 3 + i) % 4)
                goods = (GOLD, WATER, RED, CRATE, OCHRE, LEAF_LIGHT)[(j + i) % 6]
                shops.box(x, 1.12, z - .03, x + .22, top, z + .22, material(goods), .93, pose)
            self.collide("shop", -1.86, z - .22, 1.86, REAR - .38, pose)
        for i in range(5):
            pose = locations[3 if i < 3 else 4]
            v = BAY + 1.20 + (i if i < 3 else i - 3) * 1.33
            props.box(-1.47, .83, v, 1.47, .91, v + .49, self.steel, pose=pose, bottom=True)
            for k in range(3):
                props.box(-1.47, 1.02 + k * .11, v + .45, 1.47, 1.085 + k * .11, v + .50,
                          self.steel, pose=pose)
            for x in (-1.14, 1.14):
                props.box(x - .04, .4, v + .07, x + .04, .86, v + .48, self.steel, .65, pose)
        for slot in (1, 4, 8):
            pose = locations[slot]
            props.box(1.29, .40, 17.92, 1.71, 1.12, 18.34, material(KERB, GROUND), .8, pose)
            props.box(1.26, 1.12, 17.89, 1.74, 1.17, 18.37, self.accent, pose=pose)
        pose = locations[9]
        shell.box(-1.92, .4, DECK, 1.92, 3.5, REAR - .28, self.wall, .76, pose)
        for x in (-.85, .85):
            shell.panel(x, DECK - .016, .45, .78, 2.14, material(SHUTTER), pose)
        signs.panel(0, DECK - .025, 2.74, 2.9, .45, board(facility_rect(10)), pose)
        self.collide("toilet_block", -1.92, DECK, 1.92, REAR - .28, pose)
        pose = locations[7]
        props.box(-.54, .4, DECK - .14, .54, 1.32, DECK + .46, material(GLASS), .78, pose)
        props.box(-.58, 1.32, DECK - .25, .58, 1.41, DECK + .48, self.steel, pose=pose)
        props.box(-.04, 1.41, DECK - .22, .04, 1.60, DECK - .09, self.steel, pose=pose)
        signs.panel(0, DECK - .27, 1.69, 1.6, .34, board(facility_rect(11)), pose)
        pose = locations[4]
        props.box(-.16, .4, 18.66, .16, 4.13, 18.98, self.steel, .66, pose)
        signs.box(-1.36, 2.92, 18.51, 1.36, 4.0, 18.70, material(BLACK), pose=pose)
        signs.panel(0, 18.505, 2.96, 2.66, 1.00, board(arrival_rect(self.index), EMIT), pose)
        if self.design.prefix == "shoranur":
            pose = locations[9]
            props.box(.80, .4, 16.1, 1.06, 4.4, 16.36, self.steel, pose=pose)
            signs.panel(.93, 16.05, 3.47, 1.3, 1.3, material(CLOCK), pose)
            signs.panel(.93, 16.02, 2.86, 1.95, .32, board(facility_rect(15)), pose)

    def light(self, mesh, pose, x, z):
        mesh.tube(pose(x, z, .4), pose(x, z, 7.0), .09, .052, self.steel, ao=.65)
        mesh.tube(pose(x, z, 6.75), pose(x, z - .66, 7.06), .055, .047, self.steel)
        mesh.box(x - .15, 6.99, z - 1.04, x + .15, 7.09, z - .56, self.steel, pose=pose, bottom=True)
        mesh.box(x - .129, 6.974, z - 1.01, x + .129, 6.997, z - .59, self.led, pose=pose, bottom=True)

    def wall_run(self, a, b, pose):
        wall = self.meshes["compound_wall"]
        if b - a < .01:
            return
        wall.box(a, -.12, -.19, b, 1.42, .19, self.wall, .67, pose)
        wall.box(a, 1.42, -.24, b, 1.55, .24, self.fascia, pose=pose)
        wall.box(a, 1.82, -.14, b, 1.91, .14, self.accent, pose=pose)
        span = max(1, math.ceil((b - a) / 4.75))
        for n in range(span):
            lo, hi = a + (b - a) * n / span, a + (b - a) * (n + 1) / span
            x = (lo + hi) / 2
            wall.box(x - .20, 0, -.24, x + .20, 1.9, .24, self.wall, .7, pose)
            wall.box(x - .26, 1.9, -.29, x + .26, 2.03, .29, self.fascia, pose=pose)
            face = (pose(lo, 0, 1.55), pose(hi, 0, 1.55), pose(hi, 0, 1.83), pose(lo, 0, 1.83))
            wall.quad(face, board(foliage_rect(7), CUTOUT))
        self.collide("compound_wall", a, -.25, b, .25, pose, 1)

    def gate(self, x, z, enter):
        wall, signs, props = (self.meshes[key] for key in ("compound_wall", "signs", "props"))
        yaw = 0 if z == 0 else math.pi
        pose = frame(x, z, yaw)
        style = self.design.gate
        cap = 5.7 if enter else 5.32
        for s in (-1, 1):
            cx = s * 4.9
            wall.box(cx - .44, -.14, -.47, cx + .44, cap + .12, .47, self.wall, .72, pose)
            wall.box(cx - .57, 0, -.57, cx + .57, .34, .57, self.fascia, .7, pose)
            wall.box(cx - .58, cap - .26, -.57, cx + .58, cap + .04, .57, self.accent, pose=pose)
            if style in ("carved", "gopuram"):
                for y in (.38, .62, 1.04, 3.95, 4.18, 4.75):
                    wall.box(cx - .49, y, -.52, cx + .49, y + .11, .52, self.fascia, pose=pose)
            self.collide("gate_pillar", cx - .48, -.53, cx + .48, .53, pose, 1)
        if style == "arch" and enter:
            for j in range(12):
                a, b = -4.74 + j * .79, -4.74 + (j + 1) * .79
                ya, yb = cap + 1.05 * math.sqrt(max(0, 1 - (a / 4.75) ** 2)), cap + 1.05 * math.sqrt(max(0, 1 - (b / 4.75) ** 2))
                for side in (-.40, .40):
                    face = [pose(a, side, ya), pose(b, side, yb), pose(b, side, yb + .48), pose(a, side, ya + .48)]
                    wall.quad(face if side < 0 else face[::-1], self.accent)
                wall.quad((pose(a, -.40, ya + .48), pose(b, -.40, yb + .48),
                           pose(b, .40, yb + .48), pose(a, .40, ya + .48)), self.fascia)
        else:
            wall.box(-5.3, cap - .05, -.46, 5.3, cap + .48, .46, self.fascia, .81, pose, True)
        if enter and style in ("kerala", "carved", "gopuram"):
            levels = 3 if style == "gopuram" else 1
            for level in range(levels):
                width, depth = 5.7 - level * 1.22, 1.14 - level * .18
                y = cap + .48 + level * .47
                for side in (-1, 1):
                    p0, p1 = -width, width
                    face = (pose(p0, side * depth, y), pose(p1, side * depth, y),
                            pose(p1 - .46, 0, y + .62), pose(p0 + .46, 0, y + .62))
                    wall.quad(face if side < 0 else face[::-1], material(TILE), .95, "top")
                    for xv in (-width, width):
                        wall.quad((pose(xv, -depth, y), pose(xv, depth, y),
                                   pose(xv * .90, 0, y + .62), pose(xv * .90, 0, y + .62)), self.accent)
        gate_y = cap + (.77 if style == "arch" and enter else .045)
        signs.panel(0, -.52, gate_y, 2.75, .38, board(facility_rect(12 if enter else 13)), pose)
        # The parked-open boom climbs vertically at the verge, clear of the lane.
        boom_x = -3.92
        props.box(boom_x - .19, 0, 1.15, boom_x + .19, 1.06, 1.58, self.accent, .7, pose)
        for j in range(10):
            props.box(boom_x - .055, .94 + j * .31, 1.30, boom_x + .05,
                      .94 + (j + 1) * .31, 1.38, material(RED) if j % 2 else self.white, pose=pose)
        self.collide("boom_pedestal", boom_x - .20, 1.14, boom_x + .20, 1.60, pose, 2)
        if enter:
            # Booth behind the gate pillar, tucked against the wall.
            bx = 6.07 if self.design.right >= 7 else -6.07
            props.box(bx - .86, 0, .48, bx + .86, 2.53, 2.45, self.wall, .67, pose)
            props.box(bx - 1, 2.53, .33, bx + 1, 2.72, 2.60, self.fascia, pose=pose)
            props.panel(bx, .467, 1.13, 1.32, .91, material(GLASS, flags=GLOSS), pose)
            self.collide("entry_booth", bx - .86, .48, bx + .86, 2.45, pose)

    def perimeter(self):
        d = self.design
        front = [0, self.exit_x] if self.exit_z == 0 else [0]
        back = [self.exit_x] if self.exit_z else []
        for z, gates in ((0, front), (d.depth, back)):
            pose = frame(0, z)
            current = d.left
            for x in sorted(gates):
                self.wall_run(current, x - 5.1, pose)
                current = x + 5.1
            self.wall_run(current, d.right, pose)
        for x in (d.left, d.right):
            self.wall_run(0, d.depth, frame(x, 0, math.pi / 2))
        self.gate(0, 0, True)
        self.gate(self.exit_x, self.exit_z, False)

    def tree(self, x, z, species, root_room, rnd):
        mesh = self.meshes["trees"]
        start = len(mesh.indices)
        first_vertex = len(mesh.vertices)
        height, radius, spread, depth = TREE_SPECIES[species]
        height *= rnd.uniform(.87, 1.13)
        radius *= rnd.uniform(.89, 1.12)
        spread *= rnd.uniform(.91, 1.11)
        palm = species == "coconut"
        lean = rnd.uniform(0, math.tau)
        lean_amount = rnd.uniform(.78, 1.43) if palm else rnd.uniform(.27, .73)
        trunk = material(PALM_BARK if palm else TREE_BARK, flags=ROUGH)
        levels = (0, .065, .27, .51, .75, 1) if palm else (0, .065, .22, .44, .63, .81)
        radii = (1.32, 1.13, .95, .76, .59, .44) if palm else (1.54, 1.12, .94, .71, .49, .24)
        joints = [(point(x + math.cos(lean) * lean_amount * t ** 1.65,
                         z + math.sin(lean) * lean_amount * t ** 1.65,
                         PLANTER_HEIGHT + (height - PLANTER_HEIGHT) * t), radius * width)
                  for t, width in zip(levels, radii)]
        for (a, r0), (b, r1) in zip(joints, joints[1:]):
            mesh.tube(a, b, r0, r1, trunk, 6, .82 if a[1] > 1 else .64)
        angle = rnd.uniform(0, math.tau)
        tile = board(foliage_rect(FOLIAGE_SPECIES.index(species)), CUTOUT)
        if palm:
            self.palm_fronds(mesh, joints[-1][0], spread, angle, tile, trunk, rnd)
        else:
            self.branch_canopy(mesh, joints, species, height, radius, spread, depth, angle, trunk, tile, rnd)
        for i in range(4):
            t = angle + i * math.tau / 4 + rnd.uniform(-.25, .25)
            length = min(root_room, radius * rnd.uniform(1.7, 2.6))
            mesh.tube(point(x, z, PLANTER_HEIGHT + radius * .29),
                      point(x + length * math.cos(t), z + length * math.sin(t), PLANTER_HEIGHT + .01),
                      radius * .30, .018, trunk, 4, .69)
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
        # Attach every card to a scaffold limb or twig, with a separate upper leader for the rounded species.
        for i in range(branch_count):
            t = angle + i * math.tau / branch_count + rnd.uniform(-.22, .22)
            vx, vz = math.cos(t), math.sin(t)
            length = spread * rnd.uniform(.63, .88)
            level = .99 if broad else (.79 + .22 * i / (branch_count - 1))
            y = height * level + rnd.uniform(-.31, .31)
            base = joints[3 + i % 2][0]
            tx, _, tz = joints[-1][0]
            mid = point(base[0] + vx * length * .29, base[2] + vz * length * .29,
                        base[1] * .46 + y * .54)
            elbow = point(tx + vx * length * .66 - vz * .12, tz + vz * length * .66 + vx * .12, y - depth * .18)
            tip = point(tx + vx * length, tz + vz * length, y)
            thickness = radius * rnd.uniform(.4, .63)
            mesh.tube(base, mid, thickness, thickness * .76, bark, 4)
            mesh.tube(mid, elbow, thickness * .76, thickness * .47, bark, 4)
            mesh.tube(elbow, tip, thickness * .47, .025, bark, 4)
            stems = [(elbow, tip, t), (mid, elbow, t)]
            for side in (-1, 1):
                fork_angle = t + side * rnd.uniform(.52, 1.1)
                fork_length = spread * rnd.uniform(.28, .40)
                fork = point(elbow[0] + math.cos(fork_angle) * fork_length,
                             elbow[2] + math.sin(fork_angle) * fork_length,
                             elbow[1] + depth * rnd.uniform(-.18, .26))
                mesh.tube(elbow, fork, thickness * .28, .019, bark, 3)
                stems.append((elbow, fork, fork_angle))
            for si, (a, b, direction) in enumerate(stems):
                for j in range(3 if broad else 4):
                    f = rnd.uniform(.63, .98) if j == 0 else rnd.uniform(.22, .92)
                    origin = tuple(a[k] + (b[k] - a[k]) * f for k in range(3))
                    is_lit = si != 1 and (j == 0 or si == 0)
                    heading = direction + (j - 1.1) * .69 + rnd.uniform(-.5, .5)
                    pitch = rnd.uniform(-.29, .31) if broad else rnd.uniform(-.32, .74)
                    if si == 1:
                        heading += math.pi * .51
                        pitch = rnd.uniform(.11, .88)
                    size = spread * rnd.uniform(.47, .66)
                    Terminal.leaf_card(mesh, origin, heading, pitch, size, tile, is_lit, rnd)
        leader = joints[-1][0]
        for j in range(5):
            Terminal.leaf_card(mesh, leader, angle + j * math.tau / 5, rnd.uniform(.31, .87),
                               spread * rnd.uniform(.47, .68), tile, j % 2 == 0, rnd)

    @staticmethod
    def leaf_card(mesh, origin, heading, pitch, length, tile, is_lit, rnd):
        x, y, z = origin
        vx, vz = math.cos(heading), math.sin(heading)
        width = length * rnd.uniform(.33, .57)
        roll = rnd.uniform(-.56, .56)
        ux, uy, uz = -vz * math.cos(roll) * width, math.sin(roll) * width, vx * math.cos(roll) * width
        dx, dy, dz = vx * length * math.cos(pitch), length * math.sin(pitch), vz * length * math.cos(pitch)
        cx, cy, cz = x + dx, y + dy, z + dz
        # The painted stem begins slightly inside the rectangle, over the branch.
        a = (x - ux - dx * .09, y - uy - dy * .09, z - uz - dz * .09)
        b = (x + ux - dx * .09, y + uy - dy * .09, z + uz - dz * .09)
        c, d = (cx + ux, cy + uy, cz + uz), (cx - ux, cy - uy, cz - uz)
        base = rnd.uniform(.54, .69) if is_lit else rnd.uniform(.37, .52)
        tip = rnd.uniform(.88, 1) if is_lit else rnd.uniform(.67, .83)
        n = (vx * .32, .947, vz * .32)
        mesh.quad((a, b, c, d), tile, (base, base, tip, tip), normals=(n,) * 4)

    @staticmethod
    def palm_fronds(mesh, crown, spread, angle, tile, bark, rnd):
        x, y, z = crown
        count = rnd.randint(9, 10)
        for i in range(count):
            t = angle + i * math.tau / count + rnd.uniform(-.13, .13)
            length = spread * rnd.uniform(.82, 1.22)
            lift = rnd.uniform(.42, .97)
            drop = rnd.uniform(.7, 1.48)
            vx, vz = math.cos(t), math.sin(t)

            def point_on_frond(s, width=0):
                rise = lift * math.sin(s * math.pi) - drop * s * s
                return point(x + vx * length * s - vz * width,
                             z + vz * length * s + vx * width, y + rise)

            elbow = point_on_frond(.49)
            mesh.tube(crown, elbow, .035, .023, bark, 3)
            mesh.tube(elbow, point_on_frond(.88), .023, .007, bark, 3)

            for j in range(6):
                a, b = j / 6, (j + 1) / 6
                wa = .035 + .44 * math.sin(math.pi * a ** .72)
                wb = .023 + .44 * math.sin(math.pi * b ** .72)
                shade = .66 + .28 * a
                normal = (.19 * vx, .98, .19 * vz)
                points = (point_on_frond(a, -wa), point_on_frond(b, -wb),
                          point_on_frond(b, wb), point_on_frond(a, wa))
                mesh.quad(points, tile, (shade, shade + .06, shade + .06, shade), normals=(normal,) * 4)

    def terrain(self):
        mesh = self.meshes["apron"]
        d = self.design
        species = STAND_TREES[d.prefix]
        first_group = 3 if len(species) == 6 else 2
        for k in range(15):
            x0, x1 = (d.left + (d.right - d.left) * i / 15 for i in (k, k + 1))
            for j in range(9):
                z0, z1 = d.depth * j / 9, d.depth * (j + 1) / 9
                mesh.plane(x0, z0, x1, z1, 0, material(ASPHALT, GROUND, ROUGH),
                           .975 + .007 * math.cos(k + j * 2))
        # Keep the gate mouths and the full bus maneuvering aisle unobstructed.
        gate_positions = sorted([0, self.exit_x] if self.exit_z == 0 else [0])
        intervals = []
        x0 = d.left + .35
        for x in gate_positions + [d.right + 7]:
            x1 = min(d.right - .35, x - 6.5)
            if x1 - x0 > 3.0:
                intervals.append((x0, x1))
            x0 = x + 6.5
        tree_interval = max(intervals, key=lambda ab: ab[1] - ab[0])
        for x0, x1 in intervals:
            self.planter(x0, .31, x1, 3.67 if d.gate != "green" else 4.6,
                         tree_species=species[:first_group] if (x0, x1) == tree_interval else ())
            clear = (x0, x1)
            for gate in gate_positions:
                clear = (max(clear[0], gate + 16), clear[1]) if gate < x0 else (
                    (clear[0], min(clear[1], gate - 16)) if gate > x1 else clear)
            if clear[1] - clear[0] > 8:
                a, b = clear
                self.planter(a, 4.7, b, 13.6)
        self.planter(d.left + .37, 5.8, d.left + 2.75, d.depth - 3.1,
                     tree_species=species[first_group:] if d.mirror else ())
        self.planter(d.right - 2.75, 5.8, d.right - .37, d.depth - 3.1,
                     tree_species=species[first_group:] if not d.mirror else ())
        if self.exit_z:
            self.planter(d.left + .37, d.depth - 3.0, self.exit_x - 6.3, d.depth - .45)
            self.planter(self.exit_x + 6.3, d.depth - 3.0, d.right - .37, d.depth - .45)
        else:
            self.planter(d.left + .37, d.depth - 2.05, d.right - .37, d.depth - .44)
        canopy_x = [wing.shape(u, v)[0] for wing in self.wings
                    for u in (wing.bounds(0)[0], wing.bounds(wing.count - 1)[1])
                    for v in (-.7, REAR + .3)]
        left_edge, right_edge = min(canopy_x) - 4, max(canopy_x) + 4
        if self.exit_z:
            if self.exit_x < left_edge + 7:
                left_edge = min(left_edge, self.exit_x - 7)
            if self.exit_x > right_edge - 7:
                right_edge = max(right_edge, self.exit_x + 7)
        for a, b in ((d.left + 2.75, left_edge), (right_edge, d.right - 2.75)):
            if b - a > 4:
                self.planter(a, d.depth - 18, b, d.depth - 3.2)
        arrow = 27 if self.exit_x > 0 else 28
        for x, z, slot, yaw in ((0, 7.5, 29, math.pi), (self.exit_x * .5, 11.6, arrow, 0),
                                (self.exit_x, self.exit_z - 6.0 if self.exit_z else 6.6, 29,
                                 math.pi if self.exit_z else 0)):
            mat = material(slot, GROUND)
            pose = frame(x, z, yaw)
            mesh.plane(-.74, -1.2, .74, 1.2, .014, mat, .96, pose)
        # A zebra connects a perimeter pedestrian path to the open end of the platform.
        wing = self.wings[0]
        end, side = (wing.count / 2 * PITCH, 1) if d.mirror else (-wing.count / 2 * PITCH, -1)
        pose = wing.at(end)
        lo, hi = sorted((side * .35, side * 2.7))
        for i in range(28):
            z = -11.7 + i * .94
            mesh.plane(lo, z, hi, z + .40, .015, material(PAINT, GROUND), .96, pose)
        ramp = self.meshes["platform"]
        inner, outer = sorted((0, side * 2.65))
        inner_y = .4 if side > 0 else 0
        outer_y = 0 if side > 0 else .4
        ramp.quad((pose(inner, BAY, inner_y), pose(outer, BAY, outer_y),
                   pose(outer, BAY + 2.6, outer_y), pose(inner, BAY + 2.6, inner_y)),
                  material(PAVER, GROUND), .93, "top")
        self.crossing_link(mesh, pose, (lo + hi) / 2)

    def crossing_link(self, mesh, pose, x):
        start_x, _, start_z = pose(x, -11.9)
        end_x = 3.6 if start_x >= 0 else -3.6
        start = min(start_x, end_x)
        end = max(start_x, end_x)
        if end - start > .1:
            count = max(1, math.ceil((end - start) / 3))
            for i in range(count):
                a, b = (start + (end - start) * j / count for j in (i, i + 1))
                mesh.plane(a, start_z - .65, b, start_z + .65, .009, material(WALK, GROUND))
        for i in range(max(1, math.ceil(start_z / 2))):
            mesh.plane(end_x - .64, i * 2, end_x + .64, min(start_z, i * 2 + 2),
                       .008, material(WALK, GROUND))

    def planter(self, x0, z0, x1, z1, tree_species=()):
        mesh, plants = self.meshes["apron"], self.meshes["trees"]
        dx, dz = x1 - x0, z1 - z0
        if dx < .15 or dz < .15:
            return
        length, width = max(dx, dz), min(dx, dz)
        # Keep all curves and kerbs inside the former planter footprint.
        along_x = dx >= dz
        rnd = random.Random(self.index * 100071 + round(x0 * 79 + z0 * 373))
        phase = rnd.uniform(0, math.tau)
        half_width = min(width * .365, 2.08)
        sway = min(width * .075, .61)

        def half(s):
            t = s / length
            taper = math.sin(math.pi * min(1, t * 5, (1 - t) * 5) / 2)
            return half_width * (.49 + .51 * taper) * (.92 + .08 * math.sin(t * 11 + phase))

        def at(s, offset=0, y=PLANTER_HEIGHT):
            lateral = width * .5 + sway * math.sin(s / 4.9 + phase) + offset
            return point(x0 + s, z0 + lateral, y) if along_x else point(x1 - lateral, z0 + s, y)

        positions = []
        spacing = min(4.15, length / (len(tree_species) + 1))
        center_s = min(length * .68, length * .5 + 3.6)
        for i, species in enumerate(tree_species):
            s = center_s + (i - (len(tree_species) - 1) * .5) * spacing + rnd.uniform(-.32, .32)
            offset = rnd.uniform(-.35, .35) * half(s)
            x, _, z = at(s, offset)
            positions.append((s, offset))
            root_room = half(s) - abs(offset) - .06
            self.tree(x, z, species, root_room, rnd)
            # A ragged patch of damp soil with litter under each trunk and buttress root.
            patch = []
            r = min(root_room * .8, rnd.uniform(.59, .86))
            for j in range(7):
                t = math.tau * j / 7
                radial = r * rnd.uniform(.72, 1.22)
                patch.append(at(s + math.cos(t) * radial, offset + math.sin(t) * radial, PLANTER_HEIGHT + .004))
            for a, b in zip(patch, patch[1:] + patch[:1]):
                c = at(s, offset, PLANTER_HEIGHT + .004)
                mesh.quad((c, a, b, b), material(LITTER_SOIL, GROUND, ROUGH), (.55, .86, .87, .86), "top")
            for direction in (-1, 1):
                bx, _, bz = at(s + direction * rnd.uniform(.96, 1.31), direction * half(s) * .35)
                self.small_shrub(plants, bx, bz, rnd.uniform(.31, .49), rnd.uniform(.30, .60),
                                 BLOSSOMS if i % 2 else LEAF_OLIVE, rnd)
            for j in range(2):
                self.grass_tuft(plants, at(s + rnd.uniform(-1.4, 1.4), half(s) * rnd.choice((-.69, .69))), rnd)

        def shade(s, offset):
            return 1 - max((.27 * math.exp(-((s - ts) ** 2 + 1.2 * (offset - to) ** 2) / 3.4)
                            for ts, to in positions), default=0)

        curb = material(CONCRETE, flags=ROUGH)
        edge = material(TURF_EDGE, GROUND, ROUGH)
        n = max(1, math.ceil(length / 4.85))
        for k in range(n):
            a, b = length * k / n, length * (k + 1) / n
            ha, hb = half(a), half(b)
            border = min(.30, ha * .42, hb * .42)
            da, db = ha - border, hb - border
            tile = material(rnd.choice(TURF), GROUND, ROUGH)
            # Vertex AO attenuates gradually beneath nearby trees and between patches.
            if any(a - 4 <= s <= b + 4 for s, _ in positions):
                mesh.quad((at(a, -da), at(b, -db), at(b, 0), at(a, 0)), tile,
                          (shade(a, -da), shade(b, -db), shade(b, 0), shade(a, 0)), "top")
                mesh.quad((at(a, 0), at(b, 0), at(b, db), at(a, da)), tile,
                          (shade(a, 0), shade(b, 0), shade(b, db), shade(a, da)), "top")
            else:
                mesh.quad((at(a, -da), at(b, -db), at(b, db), at(a, da)), tile, .95, "top")
            for side in (-1, 1):
                sa, sb = side * ha, side * hb
                ia, ib = side * da, side * db
                lip = side * min(.13, width * .06)
                surface = (at(a, ia), at(b, ib), at(b, sb + lip), at(a, sa + lip))
                wall = (at(a, sa + lip, 0), at(b, sb + lip, 0), at(b, sb + lip), at(a, sa + lip))
                if side < 0:
                    surface = (surface[1], surface[0], surface[3], surface[2])
                else:
                    wall = wall[::-1]
                mesh.quad(surface, edge, (.9, .92, .75, .76), "top")
                mesh.quad(wall, curb, (.66, .68, .91, .92))
            for s, h, end in ((a, ha, k == 0), (b, hb, k == n - 1)):
                if end:
                    cap = (at(s, -h, 0), at(s, h, 0), at(s, h), at(s, -h))
                    mesh.quad(cap if s == b else cap[::-1], curb, .82)
            ax, _, az = at(a)
            bx, _, bz = at(b)
            pose = frame((ax + bx) * .5, (az + bz) * .5, math.atan2(bz - az, bx - ax))
            span = math.hypot(bx - ax, bz - az) * .5
            hz = max(ha, hb) + min(.13, width * .06)
            self.collide("landscape_kerb", -span, -hz, span, hz, pose, 1)
            if (k + self.index) % 3 == 0 and length > 4:
                s = (a + b) * .5
                x, _, z = at(s, half(s) * .27)
                # Two overlapping shrubs read as a low trimmed hedge where the strip is wide enough.
                sprig = BLOSSOMS if (k + self.index) % 4 == 0 else HEDGE
                for offset in (-.34, .28) if width >= 2.8 else (0,):
                    self.small_shrub(plants, x + (offset if along_x else 0), z + (0 if along_x else offset),
                                     .43, .53, sprig, rnd)
            if k % 2 == 0:
                s = (a + b) * .5 + rnd.uniform(-.2, .2) * (b - a)
                self.grass_tuft(plants, at(s, -.59 * half(s)), rnd)

    @staticmethod
    def small_shrub(mesh, x, z, width, height, leaf, rnd):
        base, shoulder = [], []
        phase = rnd.uniform(0, math.tau)
        for i in range(5):
            t = phase + i * math.tau / 5
            r = width * rnd.uniform(.75, 1.19)
            base.append(point(x + math.cos(t) * r * .71, z + math.sin(t) * r * .71, PLANTER_HEIGHT))
            shoulder.append(point(x + math.cos(t) * r, z + math.sin(t) * r,
                                  PLANTER_HEIGHT + height * rnd.uniform(.45, .68)))
        top = point(x + width * .16, z - width * .12, PLANTER_HEIGHT + height * .83)
        for i in range(5):
            j = (i + 1) % 5
            mesh.quad((base[i], base[j], shoulder[j], shoulder[i]), material(LEAF_DARK if i % 3 == 0 else leaf), .84)
            mesh.quad((shoulder[i], shoulder[j], top, top), material(leaf), .98)

    @staticmethod
    def grass_tuft(mesh, origin, rnd):
        x, y, z = origin
        for i in range(4):
            t = i * 2.4 + rnd.uniform(-.22, .22)
            a, b = math.cos(t), math.sin(t)
            h = rnd.uniform(.15, .38)
            start = point(x + .04 * a, z + .04 * b, y)
            side = point(x + .055 * a - .028 * b, z + .055 * b + .028 * a, y)
            tip = point(x + .15 * a, z + .15 * b, y + h)
            blade = (start, side, tip, tip)
            mesh.quad(blade, material(LEAF_GOLD if i == 0 else LEAF_OLIVE), (.68, .73, .96, .96))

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
        assert d.left + 5.7 < self.exit_x < d.right - 5.7
        assert math.hypot(self.exit_x, self.exit_z) >= 15
        self.spec["exitPoint"] = dict(self.world(self.exit_x, self.exit_z), y=ROAD_Y)
        self.spec["entryPoint"]["y"] = ROAD_Y
        self.spec["orientationYawRad"] = round(d.yaw, 6)
        self.spec["entryHeadingRad"] = round(math.atan2(-math.sin(d.yaw), math.cos(d.yaw)), 6)
        self.spec["exitHeadingRad"] = (self.spec["entryHeadingRad"] if self.exit_z else
                                       round(math.atan2(math.sin(d.yaw), -math.cos(d.yaw)), 6))
        self.spec["widthM"], self.spec["depthM"] = d.right - d.left, d.depth
        self.spec["styleId"] = d.prefix.upper() + "_" + d.layout.upper() + "_COMPACT"
        self.spec["roofType"] = d.roof.upper()
        self.spec["paletteId"] = "_".join(d.palette[:3]).upper()
        center = self.world((d.left + d.right) / 2, d.depth / 2)
        self.spec["center"], self.spec["mapPosition"] = dict(center, y=ROAD_Y), center
        poly = [self.world(x, z) for x, z in ((d.left, 0), (d.right, 0), (d.right, d.depth), (d.left, d.depth))]
        self.spec["plotPolygon"] = poly
        self.spec["apronBounds"] = {f"{key}{axis.upper()}": fun(p[axis] for p in poly)
                                   for key, fun in (("min", min), ("max", max)) for axis in ("x", "z")}
        triangles = sum(len(p.indices) // 3 for p in self.meshes.values())
        assert triangles < 10_000, (d.prefix, triangles)
        print(f"{d.prefix}: {triangles} triangles")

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
            stream.write(struct.pack("<8f", *(v for point in quad for v in point)))


def main():
    specs_file = ASSETS / "terminals.json"
    manifest = json.loads(specs_file.read_text(encoding="utf-8"))
    specs = manifest["terminals"]
    assert [s["id"].split("_")[0] for s in specs] == [d.prefix for d in DESIGNS]
    make_atlases(specs)
    terminals = [Terminal(i, spec, design) for i, (spec, design) in enumerate(zip(specs, DESIGNS))]
    light = Mesh("term_stand_street_light_v2")
    terminals[0].light(light, point, 0, 0)
    for terminal in terminals:
        terminal.finish()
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


if __name__ == "__main__":
    main()
