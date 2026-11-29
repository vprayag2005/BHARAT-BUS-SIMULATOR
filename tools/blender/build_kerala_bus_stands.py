#!/usr/bin/env python3
"""
Blender 5.2 Generator & Compiler for all 7 Clean, Realistic Kerala Bus Stands (Bharat Bus Simulator).

Generates all 7 distinct 10-bay Kerala bus stands into app/src/main/assets/kerala_bus_stands.bin
(Magic "KBS1", 10-float PBR vertices & 16-bit indices) and renders Cycles verification screenshots
for visual critique.

Strictly ONLY 6 allowed stand elements:
  1. 10 empty bus bays (white bay lines, ground numbers 1..10, passenger kerb, covered platform + roof)
  2. Separate entry & exit gates (3.5-4m lanes), kerbed divider island, one-way ground arrows
  3. Stand name support structure (overhead entry gantry & platform fascia; textured boards by Kotlin)
  4. 4 to 6 small shops in one single row behind platform (rolling shutters, awnings, counters, no people)
  5. Full 4-sided 2m plastered compound wall with plinth, coping, pilasters & folded steel gate leaves
  6. Concrete apron with expansion joints, tyre tracks, oil stains, perimeter drain slabs & street lights

Zero people, parked buses, autos, scooters, trees inside plot, benches, statues, or clutter.
"""

import argparse
import math
import os
import struct
import sys

try:
    import bpy
    import bmesh
    from mathutils import Vector
except ImportError:
    print("Run with Blender: blender.exe -b --python tools/blender/build_kerala_bus_stands.py")
    sys.exit(1)

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, "..", ".."))
OUT_BIN = os.path.join(REPO_ROOT, "app", "src", "main", "assets", "kerala_bus_stands.bin")
TEX_DIR = os.path.join(REPO_ROOT, "app", "src", "main", "assets", "terminal_pbr")
SHOTS_DIR = os.path.join(REPO_ROOT, "artifacts", "stand_shots")

# BuildingAtlasLayers indices (must match KeralaBuildingAtlasBaker.kt)
LAYER_APRON_CONCRETE = 79
LAYER_BAY_CONCRETE = 80
LAYER_WALL_CREAM = 81
LAYER_WALL_OCHRE = 82
LAYER_WALL_GREEN = 83
LAYER_WALL_BLUEGREY = 84
LAYER_CORRUGATED_ROOF = 85
LAYER_PAINTED_STEEL = 86
LAYER_PLATFORM_PAVER = 87
LAYER_SHOP_OPEN = 88
LAYER_SHOP_CLOSED = 89
LAYER_DRAIN_SLAB = 90
LAYER_ROAD_PAINT = 91
LAYER_BAY_NUMBERS = 92

LAYER_WOOD_TIMBER = 42
LAYER_FRUIT_PRODUCE = 26
LAYER_TEA_GOODS = 27
LAYER_LAMP_EMISSIVE = 58

FLAG_OPAQUE = 0
FLAG_GLOSSY = 2
FLAG_EMISSIVE = 4
FLAG_ROUGH = 8

LAYER_TEX_FILES = {
    LAYER_APRON_CONCRETE: "term_apron_concrete_1k.png",
    LAYER_BAY_CONCRETE: "term_bay_concrete_1k.png",
    LAYER_WALL_CREAM: "term_wall_cream_1k.png",
    LAYER_WALL_OCHRE: "term_wall_ochre_1k.png",
    LAYER_WALL_GREEN: "term_wall_green_1k.png",
    LAYER_WALL_BLUEGREY: "term_wall_bluegrey_1k.png",
    LAYER_CORRUGATED_ROOF: "term_corrugated_roof_1k.png",
    LAYER_PAINTED_STEEL: "term_painted_steel_1k.png",
    LAYER_PLATFORM_PAVER: "term_platform_paver_1k.png",
    LAYER_SHOP_OPEN: "term_shop_shutter_open_1k.png",
    LAYER_SHOP_CLOSED: "term_shop_shutter_closed_1k.png",
    LAYER_DRAIN_SLAB: "term_drain_slab_1k.png",
    LAYER_ROAD_PAINT: "term_road_paint_1k.png",
    LAYER_BAY_NUMBERS: "term_bay_ground_numbers_1k.png",
}


def pack_mat(layer: int, flags: int) -> float:
    return float((layer << 4) | (flags & 15))


def pack_ao_wind(ao: float, wind: float = 0.0) -> float:
    clamped_ao = max(0.22, min(1.0, ao))
    w_int = int(max(0.0, min(1.0, wind)) * 100.0 + 0.5)
    return float(w_int * 2) + clamped_ao


def pack_ao_tint(ao: float, rgb=(1.0, 1.0, 1.0)) -> float:
    clamped_ao = max(0.22, min(1.0, ao))
    r, g, b = rgb
    if abs(r - 1.0) < 0.02 and abs(g - 1.0) < 0.02 and abs(b - 1.0) < 0.02:
        return clamped_ao
    qr = max(0, min(15, int(((r - 0.72) / 0.44) * 15.0 + 0.5)))
    qg = max(0, min(15, int(((g - 0.72) / 0.44) * 15.0 + 0.5)))
    qb = max(0, min(15, int(((b - 0.72) / 0.44) * 15.0 + 0.5)))
    code = ((qr << 8) | (qg << 4) | qb) + 1
    return float(code * 2) + clamped_ao


def rot_xz(x: float, z: float, yaw_rad: float):
    c = math.cos(yaw_rad)
    s = math.sin(yaw_rad)
    return (x * c - z * s, x * s + z * c)


class StandMeshPart:
    """Collects 10-float Android geometry & Blender preview quads, supporting exact Y-axis rotation."""

    def __init__(self, model_id: str):
        self.model_id = model_id
        self.verts = []
        self.indices = []
        self.preview_quads = []
        self.min_x = 1e9; self.max_x = -1e9
        self.min_y = 1e9; self.max_y = -1e9
        self.min_z = 1e9; self.max_z = -1e9

    def add_vertex(self, px, py, pz, nx, ny, nz, u, v, layer, flags=FLAG_OPAQUE, ao=1.0, tint=(1.0, 1.0, 1.0)):
        nlen = math.sqrt(nx * nx + ny * ny + nz * nz)
        if nlen < 1e-5:
            nx, ny, nz = 0.0, 1.0, 0.0
        else:
            nx, ny, nz = nx / nlen, ny / nlen, nz / nlen
        pmat = pack_mat(layer, flags)
        pao = pack_ao_tint(ao, tint) if (abs(tint[0] - 1.0) > 0.02 or abs(tint[1] - 1.0) > 0.02 or abs(tint[2] - 1.0) > 0.02) else pack_ao_wind(ao, 0.0)
        idx = len(self.verts)
        self.verts.append((float(px), float(py), float(pz), float(nx), float(ny), float(nz), float(u), float(v), pmat, pao))
        self.min_x = min(self.min_x, px); self.max_x = max(self.max_x, px)
        self.min_y = min(self.min_y, py); self.max_y = max(self.max_y, py)
        self.min_z = min(self.min_z, pz); self.max_z = max(self.max_z, pz)
        return idx

    def add_quad(self, p0, p1, p2, p3, uvs, normal, layer, flags=FLAG_OPAQUE, aos=(1.0, 1.0, 1.0, 1.0), tint=(1.0, 1.0, 1.0)):
        nx, ny, nz = normal
        i0 = self.add_vertex(p0[0], p0[1], p0[2], nx, ny, nz, uvs[0][0], uvs[0][1], layer, flags, aos[0], tint)
        i1 = self.add_vertex(p1[0], p1[1], p1[2], nx, ny, nz, uvs[1][0], uvs[1][1], layer, flags, aos[1], tint)
        i2 = self.add_vertex(p2[0], p2[1], p2[2], nx, ny, nz, uvs[2][0], uvs[2][1], layer, flags, aos[2], tint)
        i3 = self.add_vertex(p3[0], p3[1], p3[2], nx, ny, nz, uvs[3][0], uvs[3][1], layer, flags, aos[3], tint)
        self.indices.extend((i0, i1, i2, i0, i2, i3))
        self.preview_quads.append(([p0, p1, p2, p3], uvs, layer, tint))

    def add_auto_quad(self, p0, p1, p2, p3, uvs, layer, flags=FLAG_OPAQUE, aos=(1.0, 1.0, 1.0, 1.0), tint=(1.0, 1.0, 1.0)):
        ax, ay, az = p2[0] - p0[0], p2[1] - p0[1], p2[2] - p0[2]
        bx, by, bz = p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]
        nx = ay * bz - az * by
        ny = az * bx - ax * bz
        nz = ax * by - ay * bx
        self.add_quad(p0, p1, p2, p3, uvs, (nx, ny, nz), layer, flags, aos, tint)

    def add_box(
        self,
        x0, y0, z0, x1, y1, z1,
        mat_front, mat_back=None, mat_left=None, mat_right=None, mat_top=None, mat_bottom=None,
        flags=FLAG_OPAQUE,
        uv_front=(1.0, 1.0), uv_side=(1.0, 1.0), uv_top=(1.0, 1.0),
        ao_bot=0.76, ao_top=1.0,
        tint=(1.0, 1.0, 1.0),
        skip_bottom=True,
    ):
        mnx, mxx = min(x0, x1), max(x0, x1)
        mny, mxy = min(y0, y1), max(y0, y1)
        mnz, mxz = min(z0, z1), max(z0, z1)
        mb = mat_front if mat_back is None else mat_back
        ml = mat_front if mat_left is None else mat_left
        mr = mat_front if mat_right is None else mat_right
        mt = mat_front if mat_top is None else mat_top
        mbot = mt if mat_bottom is None else mat_bottom
        uf, vf = uv_front; us, vs = uv_side; ut, vt = uv_top

        self.add_quad((mnx, mny, mnz), (mxx, mny, mnz), (mxx, mxy, mnz), (mnx, mxy, mnz),
                      ((0, vf), (uf, vf), (uf, 0), (0, 0)), (0, 0, -1), mat_front, flags, (ao_bot, ao_bot, ao_top, ao_top), tint)
        self.add_quad((mxx, mny, mxz), (mnx, mny, mxz), (mnx, mxy, mxz), (mxx, mxy, mxz),
                      ((0, vf), (uf, vf), (uf, 0), (0, 0)), (0, 0, 1), mb, flags, (ao_bot, ao_bot, ao_top, ao_top), tint)
        self.add_quad((mnx, mny, mxz), (mnx, mny, mnz), (mnx, mxy, mnz), (mnx, mxy, mxz),
                      ((0, vs), (us, vs), (us, 0), (0, 0)), (-1, 0, 0), ml, flags, (ao_bot, ao_bot, ao_top, ao_top), tint)
        self.add_quad((mxx, mny, mnz), (mxx, mny, mxz), (mxx, mxy, mxz), (mxx, mxy, mnz),
                      ((0, vs), (us, vs), (us, 0), (0, 0)), (1, 0, 0), mr, flags, (ao_bot, ao_bot, ao_top, ao_top), tint)
        self.add_quad((mnx, mxy, mnz), (mxx, mxy, mnz), (mxx, mxy, mxz), (mnx, mxy, mxz),
                      ((0, 0), (ut, 0), (ut, vt), (0, vt)), (0, 1, 0), mt, flags, (ao_top, ao_top, ao_top, ao_top), tint)
        if not skip_bottom:
            self.add_quad((mnx, mny, mxz), (mxx, mny, mxz), (mxx, mny, mnz), (mnx, mny, mnz),
                          ((0, 0), (ut, 0), (ut, vt), (0, vt)), (0, -1, 0), mbot, flags, (ao_bot, ao_bot, ao_bot, ao_bot), tint)

    def add_rotated_box_xz(self, cx, y0, cz, hx, y1, hz, yaw_rad, layer, flags=FLAG_OPAQUE, uv_scale=(1.0, 1.0), ao_bot=0.78, ao_top=1.0, tint=(1.0, 1.0, 1.0)):
        c = math.cos(yaw_rad); s = math.sin(yaw_rad)
        def rot(lx, lz):
            return (cx + lx * c - lz * s, cz + lx * s + lz * c)
        p00 = rot(-hx, -hz); p10 = rot(hx, -hz); p11 = rot(hx, hz); p01 = rot(-hx, hz)
        us, vs = uv_scale
        self.add_auto_quad((p00[0], y0, p00[1]), (p10[0], y0, p10[1]), (p10[0], y1, p10[1]), (p00[0], y1, p00[1]),
                           ((0, vs), (us, vs), (us, 0), (0, 0)), layer, flags, (ao_bot, ao_bot, ao_top, ao_top), tint)
        self.add_auto_quad((p11[0], y0, p11[1]), (p01[0], y0, p01[1]), (p01[0], y1, p01[1]), (p11[0], y1, p11[1]),
                           ((0, vs), (us, vs), (us, 0), (0, 0)), layer, flags, (ao_bot, ao_bot, ao_top, ao_top), tint)
        self.add_auto_quad((p01[0], y0, p01[1]), (p00[0], y0, p00[1]), (p00[0], y1, p00[1]), (p01[0], y1, p01[1]),
                           ((0, vs), (us, vs), (us, 0), (0, 0)), layer, flags, (ao_bot, ao_bot, ao_top, ao_top), tint)
        self.add_auto_quad((p10[0], y0, p10[1]), (p11[0], y0, p11[1]), (p11[0], y1, p11[1]), (p10[0], y1, p10[1]),
                           ((0, vs), (us, vs), (us, 0), (0, 0)), layer, flags, (ao_bot, ao_bot, ao_top, ao_top), tint)
        self.add_auto_quad((p00[0], y1, p00[1]), (p10[0], y1, p10[1]), (p11[0], y1, p11[1]), (p01[0], y1, p01[1]),
                           ((0, 0), (us, 0), (us, vs), (0, vs)), layer, flags, (ao_top, ao_top, ao_top, ao_top), tint)

    def add_ground_quad_xz(self, cx, y, cz, hx, hz, u0, v0, u1, v1, layer, yaw_rad=0.0, ao=0.96, tint=(1.0, 1.0, 1.0)):
        c = math.cos(yaw_rad); s = math.sin(yaw_rad)
        def pt(lx, lz):
            return (cx + lx * c - lz * s, y, cz + lx * s + lz * c)
        self.add_quad(
            pt(-hx, -hz), pt(hx, -hz), pt(hx, hz), pt(-hx, hz),
            ((u0, v1), (u1, v1), (u1, v0), (u0, v0)),
            (0.0, 1.0, 0.0), layer, FLAG_ROUGH, (ao, ao, ao, ao), tint
        )

    def add_beam(self, p0, p1, radius, layer, flags=FLAG_GLOSSY, tint=(1.0, 1.0, 1.0)):
        dx = p1[0] - p0[0]; dy = p1[1] - p0[1]; dz = p1[2] - p0[2]
        length = math.sqrt(dx * dx + dy * dy + dz * dz)
        if length < 1e-4:
            return
        tx, ty, tz = dx / length, dy / length, dz / length
        up = (0.0, 1.0, 0.0) if abs(ty) < 0.92 else (1.0, 0.0, 0.0)
        ux = up[1] * tz - up[2] * ty; uy = up[2] * tx - up[0] * tz; uz = up[0] * ty - up[1] * tx
        ul = math.sqrt(ux * ux + uy * uy + uz * uz) or 1.0
        ux, uy, uz = ux / ul * radius, uy / ul * radius, uz / ul * radius
        vx = ty * uz - tz * uy; vy = tz * ux - tx * uz; vz = tx * uy - ty * ux
        a0 = (p0[0] - ux - vx, p0[1] - uy - vy, p0[2] - uz - vz)
        a1 = (p0[0] + ux - vx, p0[1] + uy - vy, p0[2] + uz - vz)
        a2 = (p0[0] + ux + vx, p0[1] + uy + vy, p0[2] + uz + vz)
        a3 = (p0[0] - ux + vx, p0[1] - uy + vy, p0[2] - uz + vz)
        b0 = (p1[0] - ux - vx, p1[1] - uy - vy, p1[2] - uz - vz)
        b1 = (p1[0] + ux - vx, p1[1] + uy - vy, p1[2] + uz - vz)
        b2 = (p1[0] + ux + vx, p1[1] + uy + vy, p1[2] + uz + vz)
        b3 = (p1[0] - ux + vx, p1[1] - uy + vy, p1[2] - uz + vz)
        uv = ((0, 0), (1, 0), (1, max(1.0, length)), (0, max(1.0, length)))
        self.add_auto_quad(a0, a1, b1, b0, uv, layer, flags, (0.85, 0.85, 0.85, 0.85), tint)
        self.add_auto_quad(a1, a2, b2, b1, uv, layer, flags, (0.85, 0.85, 0.85, 0.85), tint)
        self.add_auto_quad(a2, a3, b3, b2, uv, layer, flags, (0.85, 0.85, 0.85, 0.85), tint)
        self.add_auto_quad(a3, a0, b0, b3, uv, layer, flags, (0.85, 0.85, 0.85, 0.85), tint)

    def transform_xz(self, yaw_rad: float):
        """Rotates all vertices, normals & preview quads cleanly around local Y axis."""
        if abs(yaw_rad) < 1e-5:
            return
        c = math.cos(yaw_rad); s = math.sin(yaw_rad)
        self.min_x = 1e9; self.max_x = -1e9
        self.min_y = 1e9; self.max_y = -1e9
        self.min_z = 1e9; self.max_z = -1e9
        new_verts = []
        for (px, py, pz, nx, ny, nz, u, v, pmat, pao) in self.verts:
            rpx = px * c - pz * s; rpz = px * s + pz * c
            rnx = nx * c - nz * s; rnz = nx * s + nz * c
            new_verts.append((rpx, py, rpz, rnx, ny, rnz, u, v, pmat, pao))
            self.min_x = min(self.min_x, rpx); self.max_x = max(self.max_x, rpx)
            self.min_y = min(self.min_y, py); self.max_y = max(self.max_y, py)
            self.min_z = min(self.min_z, rpz); self.max_z = max(self.max_z, rpz)
        self.verts = new_verts
        new_quads = []
        for pts, uvs, layer, tint in self.preview_quads:
            rpts = [(p[0] * c - p[2] * s, p[1], p[0] * s + p[2] * c) for p in pts]
            new_quads.append((rpts, uvs, layer, tint))
        self.preview_quads = new_quads

    def extents(self):
        if not self.verts:
            return 1.0, 1.0, 1.0
        hx = max(abs(self.min_x), abs(self.max_x), 0.5)
        hz = max(abs(self.min_z), abs(self.max_z), 0.5)
        hy = max(0.5, self.max_y - min(0.0, self.min_y))
        return hx, hz, hy


def bay_number_uv_rect(bay_num: int):
    idx = bay_num - 1
    col = idx % 4
    row = idx // 4
    pad = 0.012
    return col * 0.25 + pad, row * 0.25 + pad, (col + 1) * 0.25 - pad, (row + 1) * 0.25 - pad


def arrow_uv_rect():
    # Arrow sprite occupies column 2 (x = 0.515..0.735), bottom half (y = 0.620..0.985) of term_bay_ground_numbers_1k.png
    return 0.515, 0.620, 0.735, 0.985


def add_wall_run(part: StandMeshPart, p0_xz, p1_xz, wall_h, wall_layer, pilaster_spacing=5.5, thick=0.28):
    x0, z0 = p0_xz; x1, z1 = p1_xz
    dx = x1 - x0; dz = z1 - z0
    length = math.hypot(dx, dz)
    if length < 0.4:
        return
    yaw = math.atan2(dz, dx)
    cx = (x0 + x1) * 0.5; cz = (z0 + z1) * 0.5
    part.add_rotated_box_xz(cx, -0.22, cz, length * 0.5, 0.28, thick * 0.62, yaw, LAYER_APRON_CONCRETE, FLAG_ROUGH, (max(1.0, length / 4.0), 0.5), 0.72, 0.88)
    part.add_rotated_box_xz(cx, 0.0, cz, length * 0.5, wall_h, thick * 0.5, yaw, wall_layer, FLAG_ROUGH, (max(1.0, length / 4.5), 1.0), 0.74, 0.98)
    part.add_rotated_box_xz(cx, wall_h, cz, length * 0.5 + 0.04, wall_h + 0.14, thick * 0.68, yaw, LAYER_APRON_CONCRETE, FLAG_ROUGH, (max(1.0, length / 3.0), 0.4), 0.85, 1.0)
    n_pil = max(1, int(round(length / pilaster_spacing)))
    for i in range(n_pil + 1):
        t = i / float(n_pil)
        px = x0 + dx * t; pz = z0 + dz * t
        part.add_rotated_box_xz(px, -0.22, pz, 0.24, wall_h + 0.24, thick * 0.82, yaw, wall_layer, FLAG_ROUGH, (0.5, 1.0), 0.72, 1.0)
        part.add_rotated_box_xz(px, wall_h + 0.24, pz, 0.28, wall_h + 0.34, thick * 0.95, yaw, LAYER_APRON_CONCRETE, FLAG_ROUGH, (0.5, 0.4), 0.88, 1.0)


def add_gate_pillars_and_leaves(part: StandMeshPart, cx, cz, gate_half_w, yaw_rad, wall_layer, steel_tint=(0.78, 0.81, 0.85), add_overhead_frame=False):
    c = math.cos(yaw_rad); s = math.sin(yaw_rad)
    def world_pt(lx, lz):
        return (cx + lx * c - lz * s, cz + lx * s + lz * c)
    pillar_off = gate_half_w + 0.48
    for sx in (-1.0, 1.0):
        px, pz = world_pt(sx * pillar_off, 0.0)
        part.add_rotated_box_xz(px, -0.22, pz, 0.52, 0.36, 0.52, yaw_rad, LAYER_APRON_CONCRETE, FLAG_ROUGH, (0.6, 0.4), 0.74, 0.90)
        part.add_rotated_box_xz(px, 0.0, pz, 0.44, 2.75, 0.44, yaw_rad, wall_layer, FLAG_ROUGH, (0.8, 1.0), 0.78, 0.98)
        part.add_rotated_box_xz(px, 2.75, pz, 0.54, 2.95, 0.54, yaw_rad, LAYER_APRON_CONCRETE, FLAG_ROUGH, (0.6, 0.3), 0.90, 1.0)

        leaf_len = min(2.05, gate_half_w * 0.92)
        hinge_x, hinge_z = world_pt(sx * (gate_half_w + 0.02), 0.35)
        leaf_yaw = yaw_rad + (math.pi * 0.47 if sx < 0 else -math.pi * 0.47)
        lcx = hinge_x + math.cos(yaw_rad + math.pi * 0.5) * (leaf_len * 0.5) * 0.96
        lcz = hinge_z + math.sin(yaw_rad + math.pi * 0.5) * (leaf_len * 0.5) * 0.96
        part.add_rotated_box_xz(lcx, 0.32, lcz, leaf_len * 0.5, 0.42, 0.04, leaf_yaw, LAYER_PAINTED_STEEL, FLAG_GLOSSY, (1.0, 0.2), 0.82, 0.92, steel_tint)
        part.add_rotated_box_xz(lcx, 1.05, lcz, leaf_len * 0.5, 1.13, 0.04, leaf_yaw, LAYER_PAINTED_STEEL, FLAG_GLOSSY, (1.0, 0.2), 0.84, 0.94, steel_tint)
        part.add_rotated_box_xz(lcx, 1.78, lcz, leaf_len * 0.5, 1.88, 0.04, leaf_yaw, LAYER_PAINTED_STEEL, FLAG_GLOSSY, (1.0, 0.2), 0.86, 0.98, steel_tint)
        for pk in range(5):
            t = (pk / 4.0) - 0.5
            pk_x = lcx + math.cos(leaf_yaw) * (t * leaf_len * 0.90)
            pk_z = lcz + math.sin(leaf_yaw) * (t * leaf_len * 0.90)
            part.add_rotated_box_xz(pk_x, 0.25, pk_z, 0.03, 1.95, 0.03, leaf_yaw, LAYER_PAINTED_STEEL, FLAG_GLOSSY, (0.2, 1.0), 0.80, 0.96, steel_tint)

    if add_overhead_frame:
        for sx in (-1.0, 1.0):
            gx, gz = world_pt(sx * (gate_half_w + 1.05), 0.0)
            part.add_rotated_box_xz(gx, -0.22, gz, 0.16, 5.45, 0.16, yaw_rad, LAYER_PAINTED_STEEL, FLAG_GLOSSY, (0.3, 2.5), 0.78, 0.98, steel_tint)
        span_hw = gate_half_w + 1.25
        bx, bz = world_pt(0.0, 0.0)
        part.add_rotated_box_xz(bx, 5.05, bz, span_hw, 5.42, 0.18, yaw_rad, LAYER_PAINTED_STEEL, FLAG_GLOSSY, (4.0, 0.4), 0.88, 1.0, steel_tint)


def add_perimeter_wall_rect(part: StandMeshPart, min_x, max_x, min_z, max_z, gates, wall_layer, steel_tint):
    """
    Builds a 4-sided 2m Kerala compound wall rectangle around (min_x..max_x, min_z..max_z)
    with clean openings at every gate dict: {'side': 'N'|'S'|'E'|'W', 'pos': float, 'overhead': bool}.
    """
    gate_hw = 2.05
    clearance = gate_hw + 0.92  # stop flush outside gate pillars

    def build_edge(side, p0, p1, fixed_val, increasing=True):
        edge_gates = sorted([g for g in gates if g['side'] == side], key=lambda g: g['pos'])
        cur = p0
        for g in edge_gates:
            gp = g['pos']
            g_start = gp - clearance
            g_end = gp + clearance
            if g_start > cur + 0.4:
                a = (cur, fixed_val) if side in ('N', 'S') else (fixed_val, cur)
                b = (g_start, fixed_val) if side in ('N', 'S') else (fixed_val, g_start)
                add_wall_run(part, a, b, 2.0, wall_layer, pilaster_spacing=5.4)
            yaw = {'N': math.pi, 'S': 0.0, 'E': -math.pi * 0.5, 'W': math.pi * 0.5}[side]
            gx, gz = (gp, fixed_val) if side in ('N', 'S') else (fixed_val, gp)
            add_gate_pillars_and_leaves(part, gx, gz, gate_hw, yaw, wall_layer, steel_tint, g.get('overhead', False))
            cur = g_end
        if p1 > cur + 0.4:
            a = (cur, fixed_val) if side in ('N', 'S') else (fixed_val, cur)
            b = (p1, fixed_val) if side in ('N', 'S') else (fixed_val, p1)
            add_wall_run(part, a, b, 2.0, wall_layer, pilaster_spacing=5.4)

    build_edge('N', min_x, max_x, max_z)
    build_edge('S', min_x, max_x, min_z)
    build_edge('W', min_z, max_z, min_x)
    build_edge('E', min_z, max_z, max_x)


def build_platform_canonical(model_id: str, roof_style: str, roof_tint, steel_tint, trim_tint, bay_pitch=4.0, bay_sawtooth_yaw=0.0):
    """
    Builds a canonical 10-bay covered platform along local X (-22..+22), facing +Z (front apron side),
    with distinct steel-and-sheet roof architecture per stand.
    """
    plat = StandMeshPart(model_id)
    half_len = max(21.5, bay_pitch * 5.0 + 1.8)
    # Concrete platform slab & paver deck (y = -0.20..0.24, z = -3.0..+3.0)
    plat.add_box(-half_len, -0.20, -3.0, half_len, 0.20, 3.0, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH, uv_front=(14.0, 0.3), uv_side=(2.0, 0.3), uv_top=(14.0, 2.0), ao_bot=0.72, ao_top=0.92)
    plat.add_box(-half_len + 0.1, 0.20, -2.92, half_len - 0.1, 0.24, 2.92, LAYER_PLATFORM_PAVER, flags=FLAG_ROUGH, uv_front=(14.0, 0.1), uv_side=(2.0, 0.1), uv_top=(14.0, 2.0), ao_bot=0.88, ao_top=0.98)

    col_xs = [(-4.5 * bay_pitch) - bay_pitch * 0.5 + i * bay_pitch for i in range(11)]
    r_w = half_len + 0.5

    if roof_style == "cantilever_sweep":
        # Vadakke style: single row of heavy rear stanchions + swept steel cantilever arms (clear bay apron)
        for cx_l in col_xs:
            plat.add_box(cx_l - 0.22, 0.24, 1.35, cx_l + 0.22, 0.62, 1.85, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH, ao_bot=0.78, ao_top=0.92)
            plat.add_box(cx_l - 0.14, 0.62, 1.42, cx_l + 0.14, 4.55, 1.78, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, uv_front=(0.3, 2.0), uv_side=(0.3, 2.0), ao_bot=0.78, ao_top=0.96, tint=steel_tint)
            plat.add_beam((cx_l, 4.50, -3.2), (cx_l, 5.45, 5.4), 0.085, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
            plat.add_beam((cx_l, 3.65, 1.6), (cx_l, 5.05, 4.1), 0.06, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
        for pz, py in [(-3.0, 4.56), (1.4, 5.06), (5.2, 5.48)]:
            plat.add_box(-r_w + 0.3, py - 0.05, pz - 0.05, r_w - 0.3, py + 0.05, pz + 0.05, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, uv_front=(12.0, 0.2), uv_top=(12.0, 0.2), tint=steel_tint)
        plat.add_auto_quad((-r_w, 4.52, -3.5), (r_w, 4.52, -3.5), (r_w, 5.56, 5.7), (-r_w, 5.56, 5.7), ((0, 0), (14, 0), (14, 3), (0, 3)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (0.94, 0.94, 1.0, 1.0), roof_tint)
        plat.add_auto_quad((r_w, 4.46, -3.5), (-r_w, 4.46, -3.5), (-r_w, 5.50, 5.7), (r_w, 5.50, 5.7), ((0, 0), (14, 0), (14, 3), (0, 3)), LAYER_CORRUGATED_ROOF, FLAG_OPAQUE, (0.72, 0.72, 0.76, 0.76), steel_tint)
        plat.add_box(-r_w - 0.05, 5.40, 5.62, r_w + 0.05, 5.65, 5.78, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, uv_front=(12.0, 0.2), tint=trim_tint)

    elif roof_style == "arched_vault":
        # Chavakkad style: smooth curved coastal corrugated arch canopy
        for cx_l in col_xs:
            for zc in (-2.3, 2.3):
                plat.add_box(cx_l - 0.16, 0.24, zc - 0.16, cx_l + 0.16, 0.56, zc + 0.16, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH)
                plat.add_box(cx_l - 0.10, 0.56, zc - 0.10, cx_l + 0.10, 4.50, zc + 0.10, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=steel_tint)
            plat.add_beam((cx_l, 4.50, -3.4), (cx_l, 4.50, 5.2), 0.07, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
        segs = 6; z_min, z_max = -3.6, 5.4; eave_y, crown_y = 4.52, 6.22
        pts_arc = []
        for si in range(segs + 1):
            t = si / float(segs)
            z_a = z_min + (z_max - z_min) * t
            y_a = eave_y + (crown_y - eave_y) * math.sin(t * math.pi)
            pts_arc.append((z_a, y_a))
        for si in range(segs):
            za0, ya0 = pts_arc[si]; za1, ya1 = pts_arc[si + 1]
            plat.add_auto_quad((-r_w, ya0, za0), (r_w, ya0, za0), (r_w, ya1, za1), (-r_w, ya1, za1), ((0, 0), (14, 0), (14, 0.6), (0, 0.6)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (0.94, 0.94, 0.98, 0.98), roof_tint)
            plat.add_auto_quad((r_w, ya0 - 0.06, za0), (-r_w, ya0 - 0.06, za0), (-r_w, ya1 - 0.06, za1), (r_w, ya1 - 0.06, za1), ((0, 0), (14, 0), (14, 0.6), (0, 0.6)), LAYER_CORRUGATED_ROOF, FLAG_OPAQUE, (0.72, 0.72, 0.76, 0.76), steel_tint)
        plat.add_box(-r_w - 0.05, eave_y - 0.10, z_max - 0.06, r_w + 0.05, eave_y + 0.08, z_max + 0.08, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=trim_tint)

    elif roof_style == "clerestory_portal":
        # Chalakudy style: portal truss with raised center clerestory ridge monitor
        for cx_l in col_xs:
            for zc in (-2.3, 2.2):
                plat.add_box(cx_l - 0.16, 0.24, zc - 0.16, cx_l + 0.16, 0.56, zc + 0.16, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH)
                plat.add_box(cx_l - 0.10, 0.56, zc - 0.10, cx_l + 0.10, 4.45, zc + 0.10, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=steel_tint)
            plat.add_beam((cx_l, 4.45, -3.5), (cx_l, 4.45, 5.4), 0.075, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
            plat.add_beam((cx_l, 4.45, -0.4), (cx_l, 5.75, -0.4), 0.055, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
            plat.add_beam((cx_l, 4.45, 2.2), (cx_l, 5.75, 2.2), 0.055, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
        # Main low wings
        plat.add_auto_quad((-r_w, 4.46, -3.6), (r_w, 4.46, -3.6), (r_w, 5.10, -0.4), (-r_w, 5.10, -0.4), ((0, 0), (14, 0), (14, 1.5), (0, 1.5)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (0.94, 0.94, 0.98, 0.98), roof_tint)
        plat.add_auto_quad((-r_w, 5.10, 2.2), (r_w, 5.10, 2.2), (r_w, 4.46, 5.6), (-r_w, 4.46, 5.6), ((0, 0), (14, 0), (14, 1.5), (0, 1.5)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (0.98, 0.98, 0.94, 0.94), roof_tint)
        # Raised monitor cap
        plat.add_auto_quad((-r_w, 5.68, -0.8), (r_w, 5.68, -0.8), (r_w, 6.08, 0.9), (-r_w, 6.08, 0.9), ((0, 0), (14, 0), (14, 1), (0, 1)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (0.96, 0.96, 1.0, 1.0), roof_tint)
        plat.add_auto_quad((-r_w, 6.08, 0.9), (r_w, 6.08, 0.9), (r_w, 5.68, 2.6), (-r_w, 5.68, 2.6), ((0, 0), (14, 0), (14, 1), (0, 1)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (1.0, 1.0, 0.96, 0.96), roof_tint)
        plat.add_box(-r_w - 0.05, 4.38, 5.52, r_w + 0.05, 4.54, 5.66, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=trim_tint)

    elif roof_style == "butterfly_v":
        # Shoranur style: Southern Railway butterfly V-canopy with center valley beam & railway trim
        for cx_l in col_xs:
            plat.add_box(cx_l - 0.18, 0.24, -0.25, cx_l + 0.18, 0.62, 0.25, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH)
            plat.add_box(cx_l - 0.12, 0.62, -0.15, cx_l + 0.12, 4.45, 0.15, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=steel_tint)
            plat.add_beam((cx_l, 4.45, 0.0), (cx_l, 5.45, -3.5), 0.07, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
            plat.add_beam((cx_l, 4.45, 0.0), (cx_l, 5.50, 5.4), 0.07, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
        plat.add_auto_quad((-r_w, 5.50, -3.6), (r_w, 5.50, -3.6), (r_w, 4.50, 0.0), (-r_w, 4.50, 0.0), ((0, 0), (14, 0), (14, 2), (0, 2)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (0.98, 0.98, 0.90, 0.90), roof_tint)
        plat.add_auto_quad((-r_w, 4.50, 0.0), (r_w, 4.50, 0.0), (r_w, 5.55, 5.5), (-r_w, 5.55, 5.5), ((0, 0), (14, 0), (14, 2), (0, 2)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (0.90, 0.90, 0.98, 0.98), roof_tint)
        plat.add_auto_quad((r_w, 4.44, 0.0), (-r_w, 4.44, 0.0), (-r_w, 5.49, 5.5), (r_w, 5.49, 5.5), ((0, 0), (14, 0), (14, 2), (0, 2)), LAYER_CORRUGATED_ROOF, FLAG_OPAQUE, (0.72, 0.72, 0.76, 0.76), steel_tint)
        plat.add_box(-r_w - 0.05, 5.36, 5.42, r_w + 0.05, 5.62, 5.58, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=trim_tint)

    elif roof_style == "monoslope_shed":
        # Triprayar style: crisp Kerala mono-slope front-high / rear-low shed roof
        for cx_l in col_xs:
            for zc in (-2.3, 2.2):
                plat.add_box(cx_l - 0.16, 0.24, zc - 0.16, cx_l + 0.16, 0.54, zc + 0.16, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH)
                h_col = 4.25 if zc < 0 else 4.95
                plat.add_box(cx_l - 0.10, 0.54, zc - 0.10, cx_l + 0.10, h_col, zc + 0.10, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=steel_tint)
            plat.add_beam((cx_l, 4.18, -3.5), (cx_l, 5.25, 5.4), 0.075, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
        plat.add_auto_quad((-r_w, 4.22, -3.6), (r_w, 4.22, -3.6), (r_w, 5.32, 5.5), (-r_w, 5.32, 5.5), ((0, 0), (14, 0), (14, 3), (0, 3)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (0.94, 0.94, 1.0, 1.0), roof_tint)
        plat.add_auto_quad((r_w, 4.16, -3.6), (-r_w, 4.16, -3.6), (-r_w, 5.26, 5.5), (r_w, 5.26, 5.5), ((0, 0), (14, 0), (14, 3), (0, 3)), LAYER_CORRUGATED_ROOF, FLAG_OPAQUE, (0.72, 0.72, 0.76, 0.76), steel_tint)
        plat.add_box(-r_w - 0.05, 5.16, 5.42, r_w + 0.05, 5.38, 5.58, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=trim_tint)

    else:
        # Guruvayur / Sakthan pitched truss / Kerala gable style
        ridge_y = 6.05 if roof_style == "pitched_gable" else 5.54
        for cx_l in col_xs:
            for zc in (-2.4, 2.2):
                plat.add_box(cx_l - 0.16, 0.24, zc - 0.16, cx_l + 0.16, 0.56, zc + 0.16, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH, ao_bot=0.78, ao_top=0.90)
                plat.add_box(cx_l - 0.10, 0.56, zc - 0.10, cx_l + 0.10, 4.42, zc + 0.10, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, uv_front=(0.3, 2.0), uv_side=(0.3, 2.0), ao_bot=0.78, ao_top=0.96, tint=steel_tint)
            plat.add_beam((cx_l, 4.42, -3.4), (cx_l, 4.42, 5.4), 0.075, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
            plat.add_beam((cx_l, 4.42, -3.4), (cx_l, ridge_y, 0.8), 0.075, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
            plat.add_beam((cx_l, ridge_y, 0.8), (cx_l, 4.45, 5.4), 0.075, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
            plat.add_beam((cx_l, 4.42, 0.8), (cx_l, ridge_y, 0.8), 0.055, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
            plat.add_beam((cx_l, 4.42, -1.2), (cx_l, 0.5 * (4.42 + ridge_y), 0.8), 0.045, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
            plat.add_beam((cx_l, 4.42, 3.0), (cx_l, 0.5 * (4.42 + ridge_y), 0.8), 0.045, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
        for pz, py in [(-3.2, 4.48), (-1.4, 0.5 * (4.42 + ridge_y)), (0.8, ridge_y + 0.03), (3.1, 0.5 * (4.45 + ridge_y)), (5.2, 4.50)]:
            plat.add_box(-r_w + 0.4, py - 0.05, pz - 0.05, r_w - 0.4, py + 0.05, pz + 0.05, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, uv_front=(12.0, 0.2), uv_top=(12.0, 0.2), ao_bot=0.86, ao_top=0.96, tint=steel_tint)
        plat.add_auto_quad((-r_w, 4.44, -3.6), (r_w, 4.44, -3.6), (r_w, ridge_y + 0.05, 0.8), (-r_w, ridge_y + 0.05, 0.8), ((0, 0), (14, 0), (14, 2), (0, 2)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (0.94, 0.94, 1.0, 1.0), roof_tint)
        plat.add_auto_quad((r_w, 4.38, -3.6), (-r_w, 4.38, -3.6), (-r_w, ridge_y - 0.01, 0.8), (r_w, ridge_y - 0.01, 0.8), ((0, 0), (14, 0), (14, 2), (0, 2)), LAYER_CORRUGATED_ROOF, FLAG_OPAQUE, (0.72, 0.72, 0.76, 0.76), steel_tint)
        plat.add_auto_quad((-r_w, ridge_y + 0.05, 0.8), (r_w, ridge_y + 0.05, 0.8), (r_w, 4.48, 5.6), (-r_w, 4.48, 5.6), ((0, 0), (14, 0), (14, 2), (0, 2)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (1.0, 1.0, 0.94, 0.94), roof_tint)
        plat.add_auto_quad((r_w, ridge_y - 0.01, 0.8), (-r_w, ridge_y - 0.01, 0.8), (-r_w, 4.42, 5.6), (r_w, 4.42, 5.6), ((0, 0), (14, 0), (14, 2), (0, 2)), LAYER_CORRUGATED_ROOF, FLAG_OPAQUE, (0.76, 0.76, 0.72, 0.72), steel_tint)
        plat.add_box(-r_w - 0.05, 4.36, 5.52, r_w + 0.05, 4.54, 5.66, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=trim_tint)
        plat.add_box(-r_w - 0.05, 4.32, -3.66, r_w + 0.05, 4.50, -3.52, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=trim_tint)
        plat.add_box(-r_w - 0.05, ridge_y, 0.65, r_w + 0.05, ridge_y + 0.14, 0.95, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=roof_tint)

    # 10 Bay Pole Sign Posts along front edge of platform (z_local = 2.65)
    for b in range(10):
        bx_bay = -4.5 * bay_pitch + b * bay_pitch
        px_l = bx_bay - 1.72
        plat.add_box(px_l - 0.045, 0.24, 2.60, px_l + 0.045, 3.16, 2.70, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=steel_tint)
        plat.add_box(px_l - 0.03, 2.82, 2.70, px_l + 0.03, 2.88, 2.95, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=steel_tint)

    return plat


def build_shops_canonical(model_id: str, shop_count: int, wall_layer: int, roof_tint, steel_tint):
    """Builds 1 clean single-storey row of 4..6 Kerala shops behind the platform, facing +Z."""
    shops = StandMeshPart(model_id)
    shop_w = 7.2
    half_w = (shop_count * shop_w) * 0.5 + 0.25
    shops.add_box(-half_w - 0.2, -0.20, -2.55, half_w + 0.2, 0.24, 2.55, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH, uv_front=(10.0, 0.3), uv_side=(2.0, 0.3), uv_top=(10.0, 2.0), ao_bot=0.74, ao_top=0.92)
    shops.add_box(-half_w, 0.24, -2.50, half_w, 3.60, -2.18, wall_layer, flags=FLAG_ROUGH, uv_front=(9.0, 1.0), uv_top=(9.0, 0.3), ao_bot=0.74, ao_top=0.98)
    for sx_end in (-half_w, half_w - 0.32):
        shops.add_box(sx_end, 0.24, -2.20, sx_end + 0.32, 3.60, 2.40, wall_layer, flags=FLAG_ROUGH, uv_front=(0.3, 1.0), uv_side=(1.5, 1.0), ao_bot=0.74, ao_top=0.98)

    start_x = -0.5 * (shop_count - 1) * shop_w
    for s_idx in range(shop_count):
        bx = start_x + s_idx * shop_w
        if s_idx > 0:
            px_div = bx - shop_w * 0.5
            shops.add_box(px_div - 0.14, 0.24, -2.20, px_div + 0.14, 3.60, 2.42, wall_layer, flags=FLAG_ROUGH, uv_front=(0.2, 1.0), uv_side=(1.5, 1.0), ao_bot=0.74, ao_top=0.98)
        front_layer = LAYER_SHOP_OPEN if s_idx != shop_count - 1 else LAYER_SHOP_CLOSED
        bw = shop_w * 0.5 - 0.18
        shops.add_box(bx - bw, 0.24, -2.18, bx + bw, 3.25, 2.35,
                      mat_front=wall_layer, mat_back=front_layer, mat_left=wall_layer, mat_right=wall_layer, mat_top=LAYER_APRON_CONCRETE,
                      flags=FLAG_ROUGH, uv_front=(2.0, 1.0), uv_side=(1.5, 1.0), uv_top=(2.0, 1.5), ao_bot=0.74, ao_top=0.96)
        shops.add_box(bx - bw - 0.10, 3.25, 2.25, bx + bw + 0.10, 3.98, 2.52, wall_layer, flags=FLAG_ROUGH, uv_front=(2.0, 0.35), uv_side=(0.2, 0.35), ao_bot=0.85, ao_top=0.98)
        shops.add_auto_quad((bx - bw, 3.14, 2.45), (bx + bw, 3.14, 2.45), (bx + bw, 2.74, 3.95), (bx - bw, 2.74, 3.95), ((0, 0), (2.5, 0), (2.5, 1.0), (0, 1.0)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (0.94, 0.94, 0.90, 0.90), roof_tint)
        shops.add_auto_quad((bx + bw, 3.09, 2.45), (bx - bw, 3.09, 2.45), (bx - bw, 2.69, 3.95), (bx + bw, 2.69, 3.95), ((0, 0), (2.5, 0), (2.5, 1.0), (0, 1.0)), LAYER_CORRUGATED_ROOF, FLAG_OPAQUE, (0.72, 0.72, 0.70, 0.70), steel_tint)
        for br_x in (bx - bw + 0.3, bx + bw - 0.3):
            shops.add_beam((br_x, 2.45, 2.45), (br_x, 2.74, 3.85), 0.035, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)

        if s_idx < shop_count - 1:
            shops.add_box(bx - 1.85, 0.24, 2.38, bx + 1.85, 0.88, 2.82, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH, uv_front=(1.6, 0.4), ao_bot=0.76, ao_top=0.94)
            shops.add_box(bx - 1.91, 0.88, 2.36, bx + 1.91, 0.94, 2.88, LAYER_WOOD_TIMBER, flags=FLAG_ROUGH, uv_front=(1.6, 0.1), ao_bot=0.82, ao_top=0.96)
            kind = s_idx % 4
            if kind == 0:  # Tea shop boiler & snack jars
                shops.add_box(bx - 1.32, 0.94, 2.48, bx - 0.96, 1.40, 2.80, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=(0.86, 0.88, 0.90))
                for jx in (-0.30, 0.05, 0.40, 0.75):
                    shops.add_box(bx + jx - 0.09, 0.94, 2.54, bx + jx + 0.09, 1.18, 2.72, LAYER_TEA_GOODS, flags=FLAG_GLOSSY)
            elif kind == 1:  # Glass bakery display frame
                shops.add_box(bx - 0.92, 0.94, 2.46, bx + 0.92, 0.99, 2.80, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=steel_tint)
                shops.add_box(bx - 0.92, 1.38, 2.46, bx + 0.92, 1.43, 2.80, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=steel_tint)
                for cx_f in (-0.89, 0.0, 0.89):
                    shops.add_box(bx + cx_f - 0.025, 0.94, 2.46, bx + cx_f + 0.025, 1.43, 2.80, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=steel_tint)
                shops.add_box(bx - 0.85, 1.00, 2.50, bx + 0.85, 1.36, 2.76, LAYER_SHOP_OPEN, flags=FLAG_GLOSSY)
            elif kind == 2:  # Newspapers / books table
                shops.add_box(bx - 1.1, 0.24, 2.84, bx + 1.1, 0.72, 3.12, LAYER_WOOD_TIMBER, flags=FLAG_ROUGH)
                shops.add_box(bx - 0.82, 0.72, 2.88, bx + 0.82, 0.84, 3.08, LAYER_SHOP_OPEN, flags=FLAG_ROUGH)
            else:  # Fruit stall wooden crate tray
                shops.add_box(bx - 1.40, 0.24, 2.84, bx + 1.40, 0.74, 3.28, LAYER_WOOD_TIMBER, flags=FLAG_ROUGH)
                shops.add_box(bx - 1.28, 0.74, 2.88, bx + 1.28, 0.95, 3.22, LAYER_FRUIT_PRODUCE, flags=FLAG_ROUGH)

    shops.add_auto_quad((-half_w - 0.4, 4.18, -2.85), (half_w + 0.4, 4.18, -2.85), (half_w + 0.4, 3.96, 2.75), (-half_w - 0.4, 3.96, 2.75), ((0, 0), (12, 0), (12, 2), (0, 2)), LAYER_CORRUGATED_ROOF, FLAG_GLOSSY, (0.95, 0.95, 0.95, 0.95), roof_tint)
    shops.add_box(-half_w - 0.2, 3.60, -2.60, half_w + 0.2, 3.98, 2.55, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH, uv_front=(10.0, 0.2), uv_top=(10.0, 2.0))
    return shops


def build_street_light_model():
    light = StandMeshPart("term_stand_street_light_v2")
    steel_tint = (0.78, 0.81, 0.85)
    light.add_box(-0.14, -0.22, -0.14, 0.14, 0.45, 0.14, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH)
    light.add_box(-0.075, 0.45, -0.075, 0.075, 7.20, 0.075, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, uv_front=(0.2, 3.5), uv_side=(0.2, 3.5), tint=steel_tint)
    light.add_beam((0.0, 7.12, 0.0), (0.0, 7.42, 1.35), 0.055, LAYER_PAINTED_STEEL, FLAG_GLOSSY, steel_tint)
    light.add_box(-0.18, 7.36, 1.05, 0.18, 7.48, 1.62, LAYER_PAINTED_STEEL, flags=FLAG_GLOSSY, tint=steel_tint)
    light.add_box(-0.14, 7.32, 1.10, 0.14, 7.37, 1.56, LAYER_LAMP_EMISSIVE, flags=FLAG_EMISSIVE)
    return light


# =========================================================================
# Authoritative Configurations for ALL 7 Stands
# =========================================================================
STAND_CONFIGS = [
    {
        "key": "sakthan",
        "prefix": "term_sakthan",
        "center": (1.0, -175.0),
        "plot": (-42.0, 44.0, -214.0, -136.0),  # minX, maxX, minZ, maxZ
        "wall_layer": LAYER_WALL_CREAM,
        "roof_style": "cantilever_truss",
        "roof_tint": (0.76, 0.82, 0.90),
        "steel_tint": (0.78, 0.81, 0.85),
        "trim_tint": (0.78, 0.81, 0.85),
        "stand_yaw": 0.0,
        "bay_center": (-1.75, -181.5),
        "bay_pitch": 4.0,
        "bay_sawtooth": 0.0,
        "plat_world": (-1.75, -191.2),
        "shops_world": (-1.5, -196.7),
        "shop_count": 5,
        "gates": [
            {"side": "N", "pos": 7.0, "overhead": True},
            {"side": "S", "pos": 26.5, "overhead": False},
        ],
        "islands": [
            (20.6, 22.4, -211.0, -174.0),
            (12.6, 14.6, -154.0, -138.0),
        ],
        "arrows": [
            (7.0, -148.0, math.pi),
            (-8.0, -156.0, math.pi * 0.5),
            (6.0, -165.0, -math.pi * 0.5),
            (26.5, -180.0, math.pi),
            (26.5, -200.0, math.pi),
        ],
        "lights": [(-38.0, -138.0, 0.0), (-4.0, -138.0, 0.0), (36.0, -138.0, 0.0), (40.5, -176.0, -math.pi * 0.5), (38.0, -211.5, math.pi), (-38.0, -211.5, math.pi)],
        "roads": [((7.0, -108.0), (7.0, -138.0), 2.0), ((26.5, -212.0), (26.5, -225.0), 2.0), ((26.5, -222.0), (55.5, -216.0), 5.5), ((55.5, -220.0), (55.5, -115.0), 6.0), ((-45.0, -121.0), (25.0, -121.0), 5.2)],
    },
    {
        "key": "vadakke",
        "prefix": "term_vadakke",
        "center": (-36.0, 244.0),
        "plot": (-84.0, 12.0, 200.0, 288.0),
        "wall_layer": LAYER_WALL_OCHRE,
        "roof_style": "cantilever_sweep",
        "roof_tint": (0.72, 0.62, 0.56),
        "steel_tint": (0.76, 0.78, 0.80),
        "trim_tint": (0.86, 0.72, 0.56),
        "stand_yaw": math.pi,
        "bay_center": (-38.0, 233.5),
        "bay_pitch": 4.0,
        "bay_sawtooth": 0.24,
        "plat_world": (-38.0, 246.5),
        "shops_world": (-38.0, 253.5),
        "shop_count": 5,
        "gates": [
            {"side": "S", "pos": -21.5, "overhead": True},
            {"side": "S", "pos": -47.5, "overhead": False},
        ],
        "islands": [
            (-35.5, -33.5, 202.0, 217.5),
            (-15.5, -13.5, 202.0, 215.0),
        ],
        "arrows": [
            (-21.5, 210.0, 0.0),
            (-28.0, 219.0, math.pi * 0.5),
            (-47.5, 218.0, math.pi),
            (-47.5, 209.0, math.pi),
        ],
        "lights": [(-80.0, 203.5, 0.0), (-58.0, 203.5, 0.0), (6.0, 203.5, 0.0), (8.5, 244.0, -math.pi * 0.5), (6.0, 284.5, math.pi), (-80.0, 284.5, math.pi)],
        "roads": [((-21.5, 184.0), (-21.5, 206.0), 2.15), ((-47.5, 206.0), (-47.5, 184.0), 2.15), ((-65.0, 180.0), (15.0, 180.0), 5.2)],
    },
    {
        "key": "guruvayur",
        "prefix": "term_guruvayur",
        "center": (-2731.0, 1324.0),
        "plot": (-2796.0, -2666.0, 1278.0, 1370.0),
        "wall_layer": LAYER_WALL_CREAM,
        "roof_style": "pitched_gable",
        "roof_tint": (0.76, 0.58, 0.46),
        "steel_tint": (0.76, 0.74, 0.70),
        "trim_tint": (0.88, 0.74, 0.52),
        "stand_yaw": math.pi,
        "bay_center": (-2731.0, 1325.5),
        "bay_pitch": 4.0,
        "bay_sawtooth": 0.0,
        "plat_world": (-2731.0, 1338.5),
        "shops_world": (-2731.0, 1344.2),
        "shop_count": 6,
        "gates": [
            {"side": "S", "pos": -2688.0, "overhead": True},
            {"side": "S", "pos": -2776.0, "overhead": False},
        ],
        "islands": [
            (-2733.0, -2731.0, 1280.0, 1296.0),
            (-2695.0, -2693.0, 1280.0, 1296.0),
        ],
        "arrows": [
            (-2688.0, 1290.0, 0.0),
            (-2710.0, 1306.0, math.pi * 0.5),
            (-2776.0, 1304.0, math.pi),
            (-2776.0, 1288.0, math.pi),
        ],
        "lights": [(-2792.0, 1281.5, 0.0), (-2725.0, 1281.5, 0.0), (-2670.0, 1281.5, 0.0), (-2670.0, 1366.5, math.pi), (-2731.0, 1366.5, math.pi), (-2792.0, 1366.5, math.pi)],
        "roads": [((-2688.0, 1256.0), (-2688.0, 1284.0), 2.15), ((-2776.0, 1284.0), (-2776.0, 1256.0), 2.15), ((-2805.0, 1258.0), (-2660.0, 1258.0), 5.0)],
    },
    {
        "key": "chalakudy",
        "prefix": "term_chalakudy",
        "center": (2675.0, -5331.0),
        "plot": (2620.0, 2730.0, -5390.0, -5272.0),
        "wall_layer": LAYER_WALL_GREEN,
        "roof_style": "clerestory_portal",
        "roof_tint": (0.85, 0.88, 0.86),
        "steel_tint": (0.80, 0.82, 0.82),
        "trim_tint": (0.72, 0.80, 0.74),
        "stand_yaw": math.pi * 0.5,  # faces West (-X) -> bays along Z (-5313 .. -5349)
        "bay_center": (2673.5, -5331.0),
        "bay_pitch": 4.0,
        "bay_sawtooth": 0.0,
        "plat_world": (2686.5, -5331.0),
        "shops_world": (2692.2, -5331.0),
        "shop_count": 5,
        "gates": [
            {"side": "W", "pos": -5294.0, "overhead": True},
            {"side": "W", "pos": -5368.0, "overhead": False},
        ],
        "islands": [
            (2623.0, 2644.0, -5332.0, -5330.0),
            (2623.0, 2639.0, -5301.0, -5299.0),
        ],
        "arrows": [
            (2632.0, -5294.0, -math.pi * 0.5),
            (2652.0, -5310.0, math.pi),
            (2644.0, -5368.0, math.pi * 0.5),
            (2628.0, -5368.0, math.pi * 0.5),
        ],
        "lights": [(2624.0, -5276.0, 0.0), (2726.0, -5276.0, 0.0), (2726.0, -5331.0, -math.pi * 0.5), (2726.0, -5386.0, math.pi), (2624.0, -5386.0, math.pi), (2624.0, -5331.0, math.pi * 0.5)],
        "roads": [((2596.0, -5294.0), (2626.0, -5294.0), 2.15), ((2626.0, -5368.0), (2596.0, -5368.0), 2.15), ((2596.0, -5395.0), (2596.0, -5270.0), 7.5)],
    },
    {
        "key": "chavakkad",
        "prefix": "term_chavakkad",
        "center": (-4301.0, 940.0),
        "plot": (-4362.0, -4240.0, 898.0, 982.0),
        "wall_layer": LAYER_WALL_BLUEGREY,
        "roof_style": "arched_vault",
        "roof_tint": (0.80, 0.86, 0.90),
        "steel_tint": (0.82, 0.84, 0.86),
        "trim_tint": (0.72, 0.82, 0.92),
        "stand_yaw": math.pi,
        "bay_center": (-4301.0, 941.5),
        "bay_pitch": 4.0,
        "bay_sawtooth": 0.0,
        "plat_world": (-4301.0, 954.5),
        "shops_world": (-4301.0, 960.2),
        "shop_count": 4,
        "gates": [
            {"side": "S", "pos": -4340.0, "overhead": True},
            {"side": "S", "pos": -4262.9, "overhead": False},
        ],
        "islands": [
            (-4302.5, -4300.5, 900.0, 916.0),
            (-4333.5, -4331.5, 900.0, 915.0),
        ],
        "arrows": [
            (-4340.0, 910.0, 0.0),
            (-4322.0, 922.0, -math.pi * 0.5),
            (-4262.9, 918.0, math.pi),
            (-4262.9, 907.0, math.pi),
        ],
        "lights": [(-4358.0, 902.0, 0.0), (-4301.0, 902.0, 0.0), (-4244.0, 902.0, 0.0), (-4244.0, 978.0, math.pi), (-4301.0, 978.0, math.pi), (-4358.0, 978.0, math.pi)],
        "roads": [((-4340.0, 875.0), (-4340.0, 904.0), 2.15), ((-4262.9, 904.0), (-4262.9, 875.0), 2.15), ((-4370.0, 872.0), (-4230.0, 872.0), 7.0)],
    },
    {
        "key": "triprayar",
        "prefix": "term_triprayar",
        "center": (-2144.0, -2461.0),
        "plot": (-2194.0, -2094.0, -2514.0, -2408.0),
        "wall_layer": LAYER_WALL_CREAM,
        "roof_style": "monoslope_shed",
        "roof_tint": (0.78, 0.62, 0.54),
        "steel_tint": (0.76, 0.74, 0.72),
        "trim_tint": (0.82, 0.66, 0.54),
        "stand_yaw": math.pi * 0.5,
        "bay_center": (-2144.5, -2461.0),
        "bay_pitch": 4.0,
        "bay_sawtooth": 0.22,
        "plat_world": (-2131.5, -2461.0),
        "shops_world": (-2125.8, -2461.0),
        "shop_count": 4,
        "gates": [
            {"side": "W", "pos": -2424.0, "overhead": True},
            {"side": "W", "pos": -2498.0, "overhead": False},
        ],
        "islands": [
            (-2191.0, -2172.0, -2462.0, -2460.0),
            (-2191.0, -2176.0, -2431.0, -2429.0),
        ],
        "arrows": [
            (-2182.0, -2424.0, -math.pi * 0.5),
            (-2162.0, -2442.0, math.pi),
            (-2170.0, -2498.0, math.pi * 0.5),
            (-2184.0, -2498.0, math.pi * 0.5),
        ],
        "lights": [(-2190.0, -2412.0, 0.0), (-2098.0, -2412.0, 0.0), (-2098.0, -2461.0, -math.pi * 0.5), (-2098.0, -2510.0, math.pi), (-2190.0, -2510.0, math.pi), (-2190.0, -2461.0, math.pi * 0.5)],
        "roads": [((-2216.0, -2424.0), (-2188.0, -2424.0), 2.15), ((-2188.0, -2498.0), (-2216.0, -2498.0), 2.15), ((-2220.0, -2520.0), (-2220.0, -2400.0), 7.5)],
    },
    {
        "key": "shoranur",
        "prefix": "term_shoranur",
        "center": (173.0, 3075.0),
        "plot": (120.0, 226.0, 3018.0, 3132.0),
        "wall_layer": LAYER_WALL_BLUEGREY,
        "roof_style": "butterfly_v",
        "roof_tint": (0.72, 0.76, 0.80),
        "steel_tint": (0.78, 0.80, 0.84),
        "trim_tint": (0.88, 0.80, 0.54),
        "stand_yaw": math.pi * 0.5,
        "bay_center": (169.5, 3075.0),
        "bay_pitch": 4.0,
        "bay_sawtooth": 0.0,
        "plat_world": (182.5, 3075.0),
        "shops_world": (188.2, 3075.0),
        "shop_count": 5,
        "gates": [
            {"side": "W", "pos": 3044.0, "overhead": True},
            {"side": "W", "pos": 3106.0, "overhead": False},
        ],
        "islands": [
            (123.0, 144.0, 3074.0, 3076.0),
            (123.0, 139.0, 3050.5, 3052.5),
        ],
        "arrows": [
            (132.0, 3044.0, -math.pi * 0.5),
            (152.0, 3060.0, math.pi),
            (144.0, 3106.0, math.pi * 0.5),
            (129.0, 3106.0, math.pi * 0.5),
        ],
        "lights": [(124.0, 3128.0, 0.0), (222.0, 3128.0, 0.0), (222.0, 3075.0, -math.pi * 0.5), (222.0, 3022.0, math.pi), (124.0, 3022.0, math.pi), (124.0, 3075.0, math.pi * 0.5)],
        "roads": [((100.0, 3044.0), (126.0, 3044.0), 2.15), ((126.0, 3106.0), (100.0, 3106.0), 2.15), ((100.0, 3010.0), (100.0, 3140.0), 6.0)],
    },
]


def build_stand_models(cfg):
    p = cfg["prefix"]
    ox, oz = cfg["center"]
    mnx, mxx, mnz, mxz = cfg["plot"]
    l_mnx, l_mxx = mnx - ox, mxx - ox
    l_mnz, l_mxz = mnz - oz, mxz - oz

    # 1. Concrete Apron + 10 Bays + White Lines + Ground Numbers + Arrows + Islands + Perimeter Drains
    apron = StandMeshPart(f"{p}_apron_v2")
    apron.add_box(l_mnx, -0.22, l_mnz, l_mxx, -0.010, l_mxz, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH, uv_top=((mxx - mnx) / 8.0, (mxz - mnz) / 8.0), ao_bot=0.84, ao_top=0.96)

    stand_yaw = cfg["stand_yaw"]
    saw_yaw = cfg["bay_sawtooth"]
    pitch = cfg["bay_pitch"]
    bcx, bcz = cfg["bay_center"]
    step_x, step_z = rot_xz(pitch, 0.0, stand_yaw)
    total_bay_yaw = stand_yaw + saw_yaw
    c_bay = math.cos(total_bay_yaw); s_bay = math.sin(total_bay_yaw)
    def bay_pt(bx_w, bz_w, lx, lz):
        return (bx_w - ox + lx * c_bay - lz * s_bay, bz_w - oz + lx * s_bay + lz * c_bay)

    for b in range(10):
        bay_num = b + 1
        bx_w = bcx + (-4.5 + b) * step_x
        bz_w = bcz + (-4.5 + b) * step_z
        cx_l = bx_w - ox; cz_l = bz_w - oz
        apron.add_ground_quad_xz(cx_l, -0.005, cz_l, 1.80, 6.50, 0.0, 0.0, 1.0, 1.0, LAYER_BAY_CONCRETE, yaw_rad=total_bay_yaw, ao=0.96)
        lpx, lpz = bay_pt(bx_w, bz_w, -1.84, 0.0)
        rpx, rpz = bay_pt(bx_w, bz_w, 1.84, 0.0)
        bpx, bpz = bay_pt(bx_w, bz_w, 0.0, -6.45)
        apron.add_ground_quad_xz(lpx, 0.001, lpz, 0.07, 6.50, 0.0, 0.0, 0.2, 4.0, LAYER_ROAD_PAINT, yaw_rad=total_bay_yaw, ao=0.98)
        apron.add_ground_quad_xz(rpx, 0.001, rpz, 0.07, 6.50, 0.0, 0.0, 0.2, 4.0, LAYER_ROAD_PAINT, yaw_rad=total_bay_yaw, ao=0.98)
        apron.add_ground_quad_xz(bpx, 0.001, bpz, 1.84, 0.07, 0.0, 0.0, 1.0, 0.2, LAYER_ROAD_PAINT, yaw_rad=total_bay_yaw, ao=0.98)

        # Ground-painted bay number readable approaching bay from apron aisle
        npx, npz = bay_pt(bx_w, bz_w, 0.0, 4.30)
        u0, v0, u1, v1 = bay_number_uv_rect(bay_num)
        apron.add_ground_quad_xz(npx, 0.0005, npz, 1.05, 1.35, u0, v0, u1, v1, LAYER_BAY_NUMBERS, yaw_rad=total_bay_yaw + math.pi, ao=0.96)

        # Passenger-side low concrete kerb
        kpx, kpz = bay_pt(bx_w, bz_w, -1.83, -1.85)
        apron.add_rotated_box_xz(kpx, -0.02, kpz, 0.17, 0.14, 4.65, total_bay_yaw, LAYER_APRON_CONCRETE, FLAG_ROUGH, (0.3, 2.5), 0.78, 0.96)
    # Far edge kerb after Bay 10
    b10_w_x = bcx + 4.5 * step_x; b10_w_z = bcz + 4.5 * step_z
    rkx, rkz = bay_pt(b10_w_x, b10_w_z, 1.83, -1.85)
    apron.add_rotated_box_xz(rkx, -0.02, rkz, 0.17, 0.14, 4.65, total_bay_yaw, LAYER_APRON_CONCRETE, FLAG_ROUGH, (0.3, 2.5), 0.78, 0.96)

    # Arrows & Divider Islands
    au0, av0, au1, av1 = arrow_uv_rect()
    for ax_w, az_w, a_yaw in cfg["arrows"]:
        apron.add_ground_quad_xz(ax_w - ox, -0.002, az_w - oz, 1.25, 1.75, au0, av0, au1, av1, LAYER_BAY_NUMBERS, yaw_rad=a_yaw, ao=0.96)
    for imnx, imxx, imnz, imxz in cfg["islands"]:
        apron.add_box(imnx - ox, -0.02, imnz - oz, imxx - ox, 0.20, imxz - oz, LAYER_APRON_CONCRETE, flags=FLAG_ROUGH, uv_front=(0.8, 0.2), uv_side=(6.0, 0.2), uv_top=(0.8, 6.0), ao_bot=0.76, ao_top=0.96)

    # Perimeter drain slab covers along non-gate sides only (clear of entry/exit vehicle gates)
    gate_sides = {g["side"] for g in cfg["gates"]}
    if "N" not in gate_sides:
        apron.add_ground_quad_xz(0.0, -0.0035, l_mxz - 1.8, (l_mxx - l_mnx) * 0.44, 0.48, 0.0, 0.0, 14.0, 1.0, LAYER_DRAIN_SLAB, ao=0.94)
    if "S" not in gate_sides:
        apron.add_ground_quad_xz(0.0, -0.0035, l_mnz + 1.8, (l_mxx - l_mnx) * 0.44, 0.48, 0.0, 0.0, 14.0, 1.0, LAYER_DRAIN_SLAB, ao=0.94)
    if "E" not in gate_sides:
        apron.add_ground_quad_xz(l_mxx - 1.8, -0.0035, 0.0, 0.48, (l_mxz - l_mnz) * 0.44, 0.0, 0.0, 1.0, 14.0, LAYER_DRAIN_SLAB, ao=0.94)
    if "W" not in gate_sides:
        apron.add_ground_quad_xz(l_mnx + 1.8, -0.0035, 0.0, 0.48, (l_mxz - l_mnz) * 0.44, 0.0, 0.0, 1.0, 14.0, LAYER_DRAIN_SLAB, ao=0.94)

    # 2. Platform & Roof
    plat = build_platform_canonical(f"{p}_platform_v2", cfg["roof_style"], cfg["roof_tint"], cfg["steel_tint"], cfg["trim_tint"], bay_pitch=pitch, bay_sawtooth_yaw=saw_yaw)
    plat.transform_xz(stand_yaw)

    # 3. Shop Row
    shops = build_shops_canonical(f"{p}_shops_v2", cfg["shop_count"], cfg["wall_layer"], cfg["roof_tint"], cfg["steel_tint"])
    shops.transform_xz(stand_yaw)

    # 4. 4-Sided Boundary Compound Wall + Entry & Exit Gates
    wall = StandMeshPart(f"{p}_compound_wall_v2")
    local_gates = [{"side": g["side"], "pos": g["pos"] - (ox if g["side"] in ("N", "S") else oz), "overhead": g["overhead"]} for g in cfg["gates"]]
    add_perimeter_wall_rect(wall, l_mnx, l_mxx, l_mnz, l_mxz, local_gates, cfg["wall_layer"], cfg["steel_tint"])

    return [apron, plat, shops, wall]


def build_all_models():
    models = []
    for cfg in STAND_CONFIGS:
        models.extend(build_stand_models(cfg))
    models.append(build_street_light_model())
    return models


def write_kbs1_bin(models, out_path):
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    buf = bytearray()
    buf.extend(b"KBS1")
    buf.extend(struct.pack("<II", 1, len(models)))
    total_verts = 0; total_tris = 0
    for m in models:
        hx, hz, hy = m.extents()
        id_bytes = m.model_id.encode("utf-8")
        buf.extend(struct.pack("<H", len(id_bytes)))
        buf.extend(id_bytes)
        buf.extend(struct.pack("<fff", hx, hz, hy))
        v_cnt = len(m.verts); i_cnt = len(m.indices)
        assert v_cnt < 65535, f"{m.model_id} exceeds 16-bit vertex limit ({v_cnt})"
        buf.extend(struct.pack("<II", v_cnt, i_cnt))
        for v in m.verts:
            buf.extend(struct.pack("<10f", *v))
        buf.extend(struct.pack(f"<{i_cnt}H", *m.indices))
        buf.extend(struct.pack("<II", 0, 0))
        total_verts += v_cnt; total_tris += i_cnt // 3
    with open(out_path, "wb") as f:
        f.write(buf)
    print(f"Wrote {out_path}: {len(models)} models, {total_verts:,} verts, {total_tris:,} tris, {len(buf):,} bytes")


def build_blender_preview_scene(models, cfg):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    try:
        scene.render.engine = 'CYCLES'
        scene.cycles.device = 'CPU'
        scene.cycles.samples = 12
        scene.cycles.use_adaptive_sampling = True
        scene.cycles.use_denoising = True
        scene.cycles.max_bounces = 2
        scene.cycles.diffuse_bounces = 1
        scene.cycles.glossy_bounces = 1
    except Exception:
        scene.render.engine = 'BLENDER_WORKBENCH'
    scene.render.resolution_x = 1280
    scene.render.resolution_y = 720
    try:
        scene.view_settings.view_transform = 'Standard'
    except Exception:
        pass

    world = bpy.data.worlds.new("KeralaSky")
    scene.world = world
    world.use_nodes = True
    bg = world.node_tree.nodes.get("Background")
    if bg:
        bg.inputs[0].default_value = (0.58, 0.70, 0.82, 1.0)
        bg.inputs[1].default_value = 1.0

    sun_data = bpy.data.lights.new("Sun", type='SUN')
    sun_data.energy = 3.2; sun_data.angle = math.radians(3.5)
    sun_obj = bpy.data.objects.new("Sun", sun_data)
    scene.collection.objects.link(sun_obj)
    sun_obj.rotation_euler = (math.radians(48), math.radians(15), math.radians(38))

    mat_cache = {}; img_cache = {}
    def get_mat(layer, tint):
        key = (layer, round(tint[0], 2), round(tint[1], 2), round(tint[2], 2))
        if key in mat_cache:
            return mat_cache[key]
        mat = bpy.data.materials.new(f"Mat_{layer}_{len(mat_cache)}")
        mat.use_nodes = True
        nodes = mat.node_tree.nodes; links = mat.node_tree.links
        bsdf = nodes.get("Principled BSDF")
        tex_name = LAYER_TEX_FILES.get(layer)
        if tex_name:
            tex_path = os.path.join(TEX_DIR, tex_name)
            if tex_path not in img_cache and os.path.exists(tex_path):
                img_cache[tex_path] = bpy.data.images.load(tex_path)
            img = img_cache.get(tex_path)
            if img and bsdf:
                tex_node = nodes.new("ShaderNodeTexImage"); tex_node.image = img
                mix = nodes.new("ShaderNodeMix"); mix.data_type = 'RGBA'; mix.blend_type = 'MULTIPLY'
                mix.inputs["Factor"].default_value = 1.0
                mix.inputs[7].default_value = (tint[0], tint[1], tint[2], 1.0)
                links.new(tex_node.outputs["Color"], mix.inputs[6])
                links.new(mix.outputs[2], bsdf.inputs["Base Color"])
                bsdf.inputs["Roughness"].default_value = 0.45 if layer in (LAYER_CORRUGATED_ROOF, LAYER_PAINTED_STEEL) else 0.86
        else:
            fallback = {LAYER_WOOD_TIMBER: (0.34, 0.22, 0.12, 1.0), LAYER_FRUIT_PRODUCE: (0.48, 0.46, 0.16, 1.0), LAYER_TEA_GOODS: (0.38, 0.32, 0.24, 1.0), LAYER_LAMP_EMISSIVE: (1.0, 0.92, 0.72, 1.0)}.get(layer, (0.5, 0.5, 0.5, 1.0))
            if bsdf:
                bsdf.inputs["Base Color"].default_value = fallback
        mat_cache[key] = mat
        return mat

    p = cfg["prefix"]
    ox, oz = cfg["center"]
    placements = [
        (f"{p}_apron_v2", (ox, 0.06, oz, 0.0)),
        (f"{p}_platform_v2", (cfg["plat_world"][0], 0.06, cfg["plat_world"][1], 0.0)),
        (f"{p}_shops_v2", (cfg["shops_world"][0], 0.06, cfg["shops_world"][1], 0.0)),
        (f"{p}_compound_wall_v2", (ox, 0.06, oz, 0.0)),
    ] + [("term_stand_street_light_v2", (lx, 0.06, lz, ly)) for (lx, lz, ly) in cfg["lights"]]

    model_by_id = {m.model_id: m for m in models}
    mesh_cache = {}
    for m_id, (wx, wy, wz, yaw) in placements:
        part = model_by_id.get(m_id)
        if not part:
            continue
        if m_id not in mesh_cache:
            mesh = bpy.data.meshes.new(f"Mesh_{m_id}")
            bm = bmesh.new(); uv_layer = bm.loops.layers.uv.new("UVMap")
            mats_used = []; mat_idx_map = {}
            for pts, uvs, layer, tint in part.preview_quads:
                mat = get_mat(layer, tint)
                if mat.name not in mat_idx_map:
                    mat_idx_map[mat.name] = len(mats_used); mats_used.append(mat)
                mi = mat_idx_map[mat.name]
                b_verts = [bm.verts.new((pt[0], pt[2], pt[1])) for pt in pts]
                try:
                    face = bm.faces.new(b_verts); face.material_index = mi
                    for loop, (u, v) in zip(face.loops, uvs):
                        loop[uv_layer].uv = (u, 1.0 - v)
                except ValueError:
                    pass
            bm.normal_update(); bm.to_mesh(mesh); bm.free()
            for mat in mats_used:
                mesh.materials.append(mat)
            mesh_cache[m_id] = mesh
        obj = bpy.data.objects.new(f"Inst_{m_id}_{len(scene.collection.objects)}", mesh_cache[m_id])
        obj.location = (wx, wz, wy); obj.rotation_euler = (0.0, 0.0, yaw)
        scene.collection.objects.link(obj)

    bpy.ops.mesh.primitive_plane_add(size=400.0, location=(ox, oz, -0.05))
    gnd = bpy.context.active_object
    gmat = bpy.data.materials.new("GroundOutside"); gmat.use_nodes = True
    gmat.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.16, 0.17, 0.16, 1.0)
    gmat.node_tree.nodes["Principled BSDF"].inputs["Roughness"].default_value = 0.95
    gnd.data.materials.append(gmat)

    for idx, (p0, p1, hw) in enumerate(cfg["roads"]):
        dx = p1[0] - p0[0]; dz = p1[1] - p0[1]; l = math.hypot(dx, dz)
        mx = (p0[0] + p1[0]) * 0.5; mz = (p0[1] + p1[1]) * 0.5
        bpy.ops.mesh.primitive_plane_add(size=1.0, location=(mx, mz, 0.056 - idx * 0.001))
        ro = bpy.context.active_object; ro.scale = (l, hw * 2.0, 1.0); ro.rotation_euler = (0.0, 0.0, math.atan2(dz, dx))
        rmat = bpy.data.materials.new(f"Road_{idx}"); rmat.use_nodes = True
        rmat.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.11, 0.115, 0.12, 1.0)
        rmat.node_tree.nodes["Principled BSDF"].inputs["Roughness"].default_value = 0.88
        ro.data.materials.append(rmat)
    return scene


def render_camera_view(scene, name, eye_android, target_android, lens_mm=28.0, out_dir=None):
    cam_data = bpy.data.cameras.new(name); cam_data.lens = lens_mm; cam_data.clip_end = 800.0
    cam_obj = bpy.data.objects.new(name, cam_data)
    scene.collection.objects.link(cam_obj)
    eye_b = Vector((eye_android[0], eye_android[2], eye_android[1]))
    tgt_b = Vector((target_android[0], target_android[2], target_android[1]))
    cam_obj.location = eye_b
    cam_obj.rotation_euler = (tgt_b - eye_b).normalized().to_track_quat('-Z', 'Y').to_euler()
    scene.camera = cam_obj
    out_path = os.path.join(out_dir, f"{name}.png")
    scene.render.filepath = out_path
    bpy.ops.render.render(write_still=True)
    print(f"Rendered {out_path}")


def main():
    argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    parser = argparse.ArgumentParser()
    parser.add_argument("--render", default="others", choices=["none", "all", "others", "sakthan", "vadakke", "guruvayur", "chalakudy", "chavakkad", "triprayar", "shoranur"])
    args = parser.parse_args(argv)

    models = build_all_models()
    write_kbs1_bin(models, OUT_BIN)

    if args.render == "none":
        return

    for cfg in STAND_CONFIGS:
        key = cfg["key"]
        if args.render == "others" and key == "sakthan":
            continue
        if args.render not in ("all", "others") and args.render != key:
            continue
        shots_dir = os.path.join(SHOTS_DIR, key)
        os.makedirs(shots_dir, exist_ok=True)
        scene = build_blender_preview_scene(models, cfg)
        ox, oz = cfg["center"]
        px, pz = cfg["plat_world"]
        g0 = cfg["gates"][0]
        # Gate outside view + wide apron/bays view + oblique overhead
        if g0["side"] == "N":
            eye_g = (g0["pos"], 2.35, cfg["plot"][3] + 18.0); tgt_g = (g0["pos"], 2.5, cfg["plot"][3] - 4.0)
        elif g0["side"] == "S":
            eye_g = (g0["pos"], 2.35, cfg["plot"][2] - 18.0); tgt_g = (g0["pos"], 2.5, cfg["plot"][2] + 4.0)
        elif g0["side"] == "W":
            eye_g = (cfg["plot"][0] - 18.0, 2.35, g0["pos"]); tgt_g = (cfg["plot"][0] + 4.0, 2.5, g0["pos"])
        else:
            eye_g = (cfg["plot"][1] + 18.0, 2.35, g0["pos"]); tgt_g = (cfg["plot"][1] - 4.0, 2.5, g0["pos"])

        fwd = rot_xz(0.0, 1.0, cfg["stand_yaw"])
        bays_eye = (px + fwd[0] * 34.0 - fwd[1] * 24.0, 4.4, pz + fwd[1] * 34.0 + fwd[0] * 24.0)
        bays_tgt = (px + fwd[0] * 4.0, 1.6, pz + fwd[1] * 4.0)
        top_eye = (ox + 10.0, 92.0, oz - 74.0)
        if key not in ("sakthan", "vadakke"):
            render_camera_view(scene, "02_apron_and_10_bays", bays_eye, bays_tgt, lens_mm=24.0, out_dir=shots_dir)
            render_camera_view(scene, "05_junction_from_above", top_eye, (ox, 0.0, oz), lens_mm=24.0, out_dir=shots_dir)
        else:
            render_camera_view(scene, "01_gate_driver_view", eye_g, tgt_g, lens_mm=28.0, out_dir=shots_dir)
            render_camera_view(scene, "02_apron_and_10_bays", bays_eye, bays_tgt, lens_mm=24.0, out_dir=shots_dir)
            render_camera_view(scene, "05_junction_from_above", top_eye, (ox, 0.0, oz), lens_mm=24.0, out_dir=shots_dir)


if __name__ == "__main__":
    main()
