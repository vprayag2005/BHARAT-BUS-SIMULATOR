"""Compile and optionally preview the current Kerala terminal assets from Blender."""

import argparse
import json
import shutil
import struct
import subprocess
import sys
from pathlib import Path

import bpy
import numpy as np
from mathutils import Vector


ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app/src/main/assets"


def read_meshes():
    data = (ASSETS / "kerala_bus_stands.bin").read_bytes()
    count = struct.unpack_from("<I", data, 8)[0]
    offset = 12
    stands = {}
    for _ in range(count):
        size = struct.unpack_from("<H", data, offset)[0]
        offset += 2
        name = data[offset:offset + size].decode()
        offset += size
        _, _, _, vertex_count, index_count = struct.unpack_from("<fffII", data, offset)
        offset += 20
        vertices = np.frombuffer(data, dtype="<f4", count=vertex_count * 10, offset=offset).reshape(-1, 10)
        offset += vertex_count * 40
        indices = np.frombuffer(data, dtype="<u2", count=index_count, offset=offset).reshape(-1, 3)
        offset += index_count * 2
        lod_vertices, lod_indices = struct.unpack_from("<II", data, offset)
        offset += 8 + lod_vertices * 40 + lod_indices * 2
        prefix = name.split("_")[1]
        if prefix != "stand":
            stands.setdefault(prefix, []).append((name, vertices, indices))
    return stands


def preview_materials():
    materials = []
    for filename in ("term_architecture_atlas.png", "term_ground_atlas.png"):
        image = bpy.data.images.load(str(ASSETS / "terminal_pbr" / filename))
        for emissive in (False, True):
            material = bpy.data.materials.new(filename)
            material.use_nodes = True
            nodes = material.node_tree.nodes
            texture = nodes.new("ShaderNodeTexImage")
            texture.image = image
            shader = nodes.get("Principled BSDF")
            material.node_tree.links.new(texture.outputs["Color"], shader.inputs["Base Color"])
            if emissive:
                material.node_tree.links.new(texture.outputs["Color"], shader.inputs["Emission Color"])
                shader.inputs["Emission Strength"].default_value = 0.35
            materials.append(material)
    atlas = bpy.data.images.load(str(ASSETS / "terminal_pbr/term_architecture_atlas.png"))
    atlas.colorspace_settings.name = "Non-Color"
    for is_fence in (False, True):
        material = bpy.data.materials.new("Terminal grille cutout" if is_fence else "Terminal leaf cutout")
        material.use_nodes = True
        nodes, links = material.node_tree.nodes, material.node_tree.links
        texture = nodes.new("ShaderNodeTexImage")
        texture.image = atlas
        separate = nodes.new("ShaderNodeSeparateColor")
        links.new(texture.outputs["Color"], separate.inputs["Color"])
        cutoff = nodes.new("ShaderNodeMath")
        cutoff.operation = "GREATER_THAN"
        cutoff.inputs[1].default_value = 0.42
        links.new(separate.outputs["Blue"], cutoff.inputs[0])
        color = nodes.new("ShaderNodeCombineColor")
        links.new(separate.outputs["Red"], color.inputs["Red"])
        links.new(separate.outputs["Green"], color.inputs["Green"])
        blue = nodes.new("ShaderNodeMath")
        blue.operation = "MULTIPLY_ADD"
        links.new(separate.outputs["Green"], blue.inputs[0])
        blue.inputs[1].default_value = 1.12 if is_fence else 0.76
        if not is_fence:
            offset = nodes.new("ShaderNodeMath")
            offset.operation = "MULTIPLY"
            links.new(separate.outputs["Red"], offset.inputs[0])
            offset.inputs[1].default_value = -0.40
            links.new(offset.outputs[0], blue.inputs[2])
        links.new(blue.outputs[0], color.inputs["Blue"])
        # The source stores byte-valued RGB. Decode the colour separately from the binary coverage.
        to_linear = nodes.new("ShaderNodeGamma")
        to_linear.inputs["Gamma"].default_value = 2.2
        links.new(color.outputs["Color"], to_linear.inputs["Color"])
        shader = nodes.get("Principled BSDF")
        links.new(to_linear.outputs["Color"], shader.inputs["Base Color"])
        links.new(cutoff.outputs[0], shader.inputs["Alpha"])
        materials.append(material)
    return materials


def add_mesh(scene, materials, name, vertices, triangles):
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata([(x, z, y) for x, y, z in vertices[:, :3]], [], triangles.tolist())
    mesh.update()
    mesh.polygons.foreach_set("use_smooth", [True] * len(mesh.polygons))
    mesh.normals_split_custom_set_from_vertices([(x, z, y) for x, y, z in vertices[:, 3:6]])
    obj = bpy.data.objects.new(name, mesh)
    scene.collection.objects.link(obj)
    uv = mesh.uv_layers.new()
    for material in materials:
        mesh.materials.append(material)
    for polygon in mesh.polygons:
        v = vertices[polygon.vertices[0]]
        code = int(v[8])
        polygon.material_index = 4 + int(v[6] >= 0.875) if code == (93 << 4) | 1 else (
            ((code >> 4) - 93) * 2 + int((code & 4) != 0))
        for i in polygon.loop_indices:
            u, v = vertices[mesh.loops[i].vertex_index, 6:8]
            uv.data[i].uv = (u, 1 - v)
    return obj


def render_stands(selection):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 24
    scene.cycles.use_denoising = True
    scene.render.resolution_x = 1040
    scene.render.resolution_y = 660
    scene.render.resolution_percentage = 100
    scene.world = bpy.data.worlds.new("Kerala daylight")
    scene.world.use_nodes = True
    background = scene.world.node_tree.nodes["Background"]
    background.inputs[0].default_value = (.62, .73, .86, 1)
    background.inputs[1].default_value = .58
    bpy.ops.object.light_add(type="SUN")
    bpy.context.object.data.energy = 2.25
    bpy.context.object.data.angle = .29
    bpy.context.object.rotation_euler = (.45, -.55, -.45)
    bpy.ops.object.camera_add()
    camera = scene.camera = bpy.context.object
    materials = preview_materials()

    for prefix, parts in read_meshes().items():
        if selection not in ("all", "others", prefix) or selection == "others" and prefix == "sakthan":
            continue
        objects = [add_mesh(scene, materials, *part) for part in parts]
        ground = parts[0][1]
        cx = (float(ground[:, 0].min()) + float(ground[:, 0].max())) / 2
        depth = float(ground[:, 2].max())
        output = ROOT / "artifacts" / "stand_shots" / prefix
        output.mkdir(parents=True, exist_ok=True)
        for shot, location, target, lens in (
            ("overhead", (cx - 44, -56, 64), (cx, depth / 2, 0), 38),
            ("boarding", (cx - 5, 13, 2.1), (cx, depth * .73, 3.3), 26),
            ("entry", (-5, -14, 2.35), (0, 12, 4.7), 30),
        ):
            camera.location = location
            camera.rotation_euler = (Vector(target) - camera.location).to_track_quat("-Z", "Y").to_euler()
            camera.data.lens = lens
            scene.render.filepath = str(output / (shot + ".png"))
            bpy.ops.render.render(write_still=True)
        for obj in objects:
            bpy.data.objects.remove(obj, do_unlink=True)


def main():
    argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    parser = argparse.ArgumentParser()
    parser.add_argument("--python", default=shutil.which("python") or shutil.which("python3"))
    parser.add_argument("--render", default="others",
                        choices=["none", "all", "others", "sakthan", "vadakke", "guruvayur",
                                 "chalakudy", "chavakkad", "triprayar", "shoranur"])
    args = parser.parse_args(argv)
    if args.python is None:
        parser.error("Pass --python with the path to a Python installation with Pillow.")
    subprocess.run([args.python, str(ROOT / "tools/compile_kerala_bus_stands.py")], check=True, cwd=ROOT)
    if args.render != "none":
        render_stands(args.render)


if __name__ == "__main__":
    main()
