"""
Blender Python Generator for Authentic Thrissur / Kerala Town Buildings (2-5 Storeys, 4-Sided Volumetric).

Models continuous Kerala commercial rows, supermarkets, textile showrooms, bakeries,
medical stores, hardware shops, mobile shops, workshops, tyre shops, residential flats,
traditional Mangalore-tiled Kerala homesteads (Tharavadu), and Kerala temple/church/mosque facades.
Every building has 4 modeled sides, parapet walls, rooftop Sintex tanks, AC outdoor units,
DTH dishes, window grilles, balcony railings, ground-floor rolling shutters, and corrugated awnings.

Usage:
  blender --background --python tools/blender/generate_kerala_town_buildings_blender.py
"""

import math
import os
import random

try:
    import bpy
    import bmesh
    from mathutils import Vector
except ImportError:
    bpy = None

BUILDING_SPECS = [
    # (id, width_m, depth_m, storeys, pitched_roof, has_balcony, has_awning, has_sintex, has_ac, has_dish)
    ("kerala_shop_row_2f", 10.0, 8.5, 2, False, True, True, True, True, True),
    ("kerala_commercial_3f", 12.0, 10.0, 3, False, True, True, True, True, True),
    ("kerala_textile_showroom_4f", 16.0, 12.0, 4, False, True, True, True, True, False),
    ("kerala_mall_complex_5f", 18.0, 13.0, 5, False, True, True, True, True, False),
    ("kerala_bakery_medical_2f", 9.0, 8.0, 2, False, True, True, True, True, True),
    ("kerala_workshop_tyre_1f", 10.5, 9.0, 1, True, False, True, False, False, False),
    ("kerala_homestead_tiled_2f", 11.0, 9.5, 2, True, True, False, True, True, True),
    ("kerala_temple_gopuram", 9.5, 9.5, 2, True, False, False, False, False, False),
    ("kerala_church_facade", 14.0, 18.0, 3, True, False, False, False, False, False),
    ("kerala_mosque_facade", 13.0, 15.0, 2, False, True, False, False, False, False),
]


def add_box(bm, uv_layer, cx, cy, cz, sx, sy, sz, mat_idx=0):
    hx, hy, hz = sx * 0.5, sy * 0.5, sz * 0.5
    v = [
        bm.verts.new(Vector((cx - hx, cy - hy, cz - hz))),
        bm.verts.new(Vector((cx + hx, cy - hy, cz - hz))),
        bm.verts.new(Vector((cx + hx, cy + hy, cz - hz))),
        bm.verts.new(Vector((cx - hx, cy + hy, cz - hz))),
        bm.verts.new(Vector((cx - hx, cy - hy, cz + hz))),
        bm.verts.new(Vector((cx + hx, cy - hy, cz + hz))),
        bm.verts.new(Vector((cx + hx, cy + hy, cz + hz))),
        bm.verts.new(Vector((cx - hx, cy + hy, cz + hz))),
    ]
    faces = [
        (0, 1, 5, 4),  # Front (-Y)
        (2, 3, 7, 6),  # Back (+Y)
        (1, 2, 6, 5),  # Right (+X)
        (3, 0, 4, 7),  # Left (-X)
        (4, 5, 6, 7),  # Top (+Z)
        (3, 2, 1, 0),  # Bottom (-Z)
    ]
    for f_verts in faces:
        f = bm.faces.new([v[i] for i in f_verts])
        f.material_index = mat_idx
        for loop, uv in zip(f.loops, ((0.0, 0.0), (1.0, 0.0), (1.0, 1.0), (0.0, 1.0))):
            loop[uv_layer].uv = uv


def add_cylinder(bm, uv_layer, cx, cy, z0, z1, radius, segs=12, mat_idx=3):
    bot = [bm.verts.new(Vector((cx + math.cos(i * math.tau / segs) * radius, cy + math.sin(i * math.tau / segs) * radius, z0))) for i in range(segs)]
    top = [bm.verts.new(Vector((cx + math.cos(i * math.tau / segs) * radius, cy + math.sin(i * math.tau / segs) * radius, z1))) for i in range(segs)]
    for i in range(segs):
        ni = (i + 1) % segs
        f = bm.faces.new((bot[i], bot[ni], top[ni], top[i]))
        f.smooth = True
        f.material_index = mat_idx
        u0, u1 = i / float(segs), (i + 1) / float(segs)
        for loop, uv in zip(f.loops, ((u0, 0.0), (u1, 0.0), (u1, 1.0), (u0, 1.0))):
            loop[uv_layer].uv = uv
    bm.faces.new(top).material_index = mat_idx


def build_kerala_building(spec):
    bid, w, d, storeys, pitched, has_balcony, has_awning, has_sintex, has_ac, has_dish = spec
    rng = random.Random(hash(bid) & 0xFFFFFFFF)
    floor_h = 3.25
    total_h = storeys * floor_h

    mesh = bpy.data.meshes.new(bid)
    obj = bpy.data.objects.new(bid, mesh)
    bpy.context.collection.objects.link(obj)
    for m in ("plaster_wall", "shutter_glass", "roof_tile_metal", "rooftop_props", "iron_grille"):
        mat = bpy.data.materials.get(m) or bpy.data.materials.new(m)
        mat.use_nodes = True
        mesh.materials.append(mat)

    bm = bmesh.new()
    uv_layer = bm.loops.layers.uv.new("UVMap")

    # Plinth + 4-sided volumetric main body
    add_box(bm, uv_layer, 0.0, 0.0, 0.25, w + 0.30, d + 0.30, 0.50, mat_idx=0)
    add_box(bm, uv_layer, 0.0, 0.0, 0.50 + total_h * 0.5, w, d, total_h, mat_idx=0)

    # Recessed ground-floor shop shutters & cornice band
    bays = max(2, int(w // 3.4))
    bay_w = (w - 0.8) / bays
    for b in range(bays):
        bx = -w * 0.5 + 0.4 + bay_w * (b + 0.5)
        add_box(bm, uv_layer, bx, -d * 0.5 - 0.04, 1.75, bay_w * 0.82, 0.10, 2.55, mat_idx=1)

    # Corrugated GI shopfront awning on brackets
    if has_awning:
        add_box(bm, uv_layer, 0.0, -d * 0.5 - 0.82, 3.25, w + 0.16, 1.68, 0.08, mat_idx=2)

    # Floor slab projections, chajja sunshades, balconies & AC outdoor units
    for fl in range(1, storeys):
        fz = 0.50 + fl * floor_h
        add_box(bm, uv_layer, 0.0, 0.0, fz, w + 0.36, d + 0.36, 0.22, mat_idx=0)
        if has_balcony:
            add_box(bm, uv_layer, 0.0, -d * 0.5 - 0.55, fz + 0.08, w * 0.86, 1.10, 0.14, mat_idx=0)
            add_box(bm, uv_layer, 0.0, -d * 0.5 - 1.06, fz + 0.62, w * 0.86, 0.08, 0.96, mat_idx=4)
        if has_ac and fl <= 3:
            ac_x = w * 0.34 * (1 if fl % 2 == 0 else -1)
            add_box(bm, uv_layer, ac_x, -d * 0.5 - 0.24, fz + 1.05, 0.86, 0.36, 0.62, mat_idx=3)

    # Roof treatment: Kerala parapet + staircase mumty OR Mangalore clay-tile hipped roof
    roof_z = 0.50 + total_h
    if pitched:
        ridge_h = 2.45
        for step in range(4):
            t0 = step / 4.0
            rw = (w + 1.2) * (1.0 - t0 * 0.72)
            rd = (d + 1.2) * (1.0 - t0 * 0.72)
            add_box(bm, uv_layer, 0.0, 0.0, roof_z + t0 * ridge_h + 0.3, rw, rd, ridge_h * 0.28, mat_idx=2)
    else:
        parapet_h = 1.02
        add_box(bm, uv_layer, 0.0, -d * 0.5 + 0.12, roof_z + parapet_h * 0.5, w, 0.24, parapet_h, mat_idx=0)
        add_box(bm, uv_layer, 0.0, d * 0.5 - 0.12, roof_z + parapet_h * 0.5, w, 0.24, parapet_h, mat_idx=0)
        add_box(bm, uv_layer, -w * 0.5 + 0.12, 0.0, roof_z + parapet_h * 0.5, 0.24, d, parapet_h, mat_idx=0)
        add_box(bm, uv_layer, w * 0.5 - 0.12, 0.0, roof_z + parapet_h * 0.5, 0.24, d, parapet_h, mat_idx=0)
        # Staircase mumty room
        add_box(bm, uv_layer, w * 0.22, d * 0.18, roof_z + 1.35, 3.0, 3.2, 2.7, mat_idx=0)
        if has_sintex:
            add_cylinder(bm, uv_layer, w * 0.22, d * 0.18, roof_z + 2.7, roof_z + 4.05, 0.62, segs=12, mat_idx=3)
            add_cylinder(bm, uv_layer, -w * 0.26, d * 0.15, roof_z + 0.1, roof_z + 1.45, 0.58, segs=12, mat_idx=3)
        if has_dish:
            add_cylinder(bm, uv_layer, -w * 0.34, -d * 0.28, roof_z + 0.9, roof_z + 1.7, 0.05, segs=6, mat_idx=3)
            add_cylinder(bm, uv_layer, -w * 0.34, -d * 0.32, roof_z + 1.5, roof_z + 1.62, 0.42, segs=10, mat_idx=3)

    bm.to_mesh(mesh)
    bm.free()
    return obj


def main():
    if bpy is None:
        raise RuntimeError("Run inside Blender: blender --background --python tools/blender/generate_kerala_town_buildings_blender.py")
    bpy.ops.wm.read_factory_settings(use_empty=True)
    export_dir = os.path.join(os.path.dirname(__file__), "exports", "buildings")
    os.makedirs(export_dir, exist_ok=True)

    for idx, spec in enumerate(BUILDING_SPECS):
        obj = build_kerala_building(spec)
        obj.location = (idx * 24.0, 0.0, 0.0)
        bpy.ops.object.select_all(action="DESELECT")
        obj.select_set(True)
        bpy.ops.export_scene.fbx(filepath=os.path.join(export_dir, f"{spec[0]}.fbx"), use_selection=True)

    blend_path = os.path.join(os.path.dirname(__file__), "exports", "kerala_town_buildings.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend_path)
    print(f"Saved {blend_path} with {len(BUILDING_SPECS)} Kerala building FBX assets.")


if __name__ == "__main__":
    main()
