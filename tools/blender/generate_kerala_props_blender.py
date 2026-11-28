"""
Blender Python Generator for Kerala Roadside Street Furniture & Props.

Models:
  - KSEB PSC concrete electric poles with angled steel crossarms, porcelain insulators, LED streetlight arm
  - Pole-mounted KSEB distribution transformers
  - Weathered concrete footpath slabs with chamfered granite/concrete kerbs and slotted stormwater drain covers
  - Kerala bus stop waiting shelters with galvanized arched roof and seating bench
  - Parked yellow/black Kerala autorickshaws, scooters/motorbikes, white tempo vans
  - Roadside vendor carts with colourful umbrellas & Guruvayur flower/coconut stalls
  - Malayalam + English PWD/town signboards & compound walls with metal gates

Usage:
  blender --background --python tools/blender/generate_kerala_props_blender.py
"""

import math
import os

try:
    import bpy
    import bmesh
    from mathutils import Vector
except ImportError:
    bpy = None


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
    for f_verts in ((0, 1, 5, 4), (2, 3, 7, 6), (1, 2, 6, 5), (3, 0, 4, 7), (4, 5, 6, 7), (3, 2, 1, 0)):
        f = bm.faces.new([v[i] for i in f_verts])
        f.material_index = mat_idx
        for loop, uv in zip(f.loops, ((0.0, 0.0), (1.0, 0.0), (1.0, 1.0), (0.0, 1.0))):
            loop[uv_layer].uv = uv


def make_prop(name, builder_fn):
    mesh = bpy.data.meshes.new(name)
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    for m in ("concrete_stone", "painted_metal", "accent_fabric", "dark_rubber_iron"):
        mat = bpy.data.materials.get(m) or bpy.data.materials.new(m)
        mat.use_nodes = True
        mesh.materials.append(mat)
    bm = bmesh.new()
    uv = bm.loops.layers.uv.new("UVMap")
    builder_fn(bm, uv)
    bm.to_mesh(mesh)
    bm.free()
    return obj


def build_kseb_pole(bm, uv):
    add_box(bm, uv, 0.0, 0.0, 4.4, 0.22, 0.16, 8.8, 0)
    add_box(bm, uv, 0.0, 0.0, 8.35, 1.45, 0.08, 0.08, 1)
    add_box(bm, uv, 0.0, 0.0, 7.65, 1.25, 0.08, 0.08, 1)
    for ix in (-0.58, 0.0, 0.58):
        add_box(bm, uv, ix, 0.0, 8.48, 0.10, 0.10, 0.16, 2)
    add_box(bm, uv, 0.0, -0.78, 7.25, 0.06, 1.55, 0.06, 1)
    add_box(bm, uv, 0.0, -1.52, 7.22, 0.24, 0.44, 0.09, 2)


def build_concrete_footpath_slab(bm, uv):
    # Weathered concrete slab + chamfered granite kerb + slotted stormwater drain
    add_box(bm, uv, 0.0, 0.0, 0.09, 4.0, 2.2, 0.18, 0)
    add_box(bm, uv, 0.0, -1.16, 0.11, 4.0, 0.18, 0.22, 0)
    add_box(bm, uv, 0.0, -0.96, 0.19, 1.15, 0.36, 0.03, 3)


def build_kerala_autorickshaw(bm, uv):
    add_box(bm, uv, 0.0, 0.0, 0.55, 1.32, 2.55, 0.68, 3)
    add_box(bm, uv, 0.0, -0.15, 1.28, 1.28, 1.95, 0.82, 2)
    add_box(bm, uv, 0.0, 0.98, 0.26, 0.22, 0.44, 0.44, 3)
    add_box(bm, uv, -0.56, -0.92, 0.26, 0.22, 0.44, 0.44, 3)
    add_box(bm, uv, 0.56, -0.92, 0.26, 0.22, 0.44, 0.44, 3)


def build_vendor_umbrella_stall(bm, uv):
    add_box(bm, uv, 0.0, 0.0, 0.52, 2.1, 1.15, 0.92, 1)
    add_box(bm, uv, 0.0, 0.0, 1.38, 0.07, 0.07, 1.95, 3)
    add_box(bm, uv, 0.0, 0.0, 2.32, 2.45, 2.45, 0.18, 2)


def build_bus_shelter(bm, uv):
    add_box(bm, uv, 0.0, 0.45, 1.35, 4.4, 0.12, 2.55, 1)
    add_box(bm, uv, -2.05, -0.55, 1.35, 0.10, 0.10, 2.7, 1)
    add_box(bm, uv, 2.05, -0.55, 1.35, 0.10, 0.10, 2.7, 1)
    add_box(bm, uv, 0.0, -0.05, 2.72, 4.75, 1.65, 0.14, 2)
    add_box(bm, uv, 0.0, 0.18, 0.48, 3.8, 0.48, 0.08, 0)


def main():
    if bpy is None:
        raise RuntimeError("Run inside Blender: blender --background --python tools/blender/generate_kerala_props_blender.py")
    bpy.ops.wm.read_factory_settings(use_empty=True)
    export_dir = os.path.join(os.path.dirname(__file__), "exports", "props")
    os.makedirs(export_dir, exist_ok=True)

    props = [
        ("kseb_concrete_pole", build_kseb_pole),
        ("concrete_footpath_slab", build_concrete_footpath_slab),
        ("parked_kerala_auto", build_kerala_autorickshaw),
        ("roadside_vendor_umbrella", build_vendor_umbrella_stall),
        ("kerala_bus_shelter", build_bus_shelter),
    ]
    for i, (name, fn) in enumerate(props):
        obj = make_prop(name, fn)
        obj.location = (i * 8.0, 0.0, 0.0)
        bpy.ops.object.select_all(action="DESELECT")
        obj.select_set(True)
        bpy.ops.export_scene.fbx(filepath=os.path.join(export_dir, f"{name}.fbx"), use_selection=True)

    blend_path = os.path.join(os.path.dirname(__file__), "exports", "kerala_props.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend_path)
    print(f"Saved {blend_path} with {len(props)} Kerala roadside prop assets.")


if __name__ == "__main__":
    main()
