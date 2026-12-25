"""Render matching coach asset views in Blender for geometry and UV review."""

import sys
from pathlib import Path

import bpy
import numpy as np
from mathutils import Vector

sys.path.insert(0, str(Path(__file__).resolve().parent))
from detail_hino_rm2_coach import load_mesh


VIEWS = {
    "front": ((0, 15.4, 2.65), (0, 5, 1.70), 43),
    "rear": ((0, -16.2, 2.57), (0, -5, 1.68), 45),
    "side": ((18, -0.24, 2.9), (0, -0.24, 1.68), 47),
    "front-three-quarter": ((10.0, 14.65, 4.45), (0, 0.1, 1.63), 45),
    "rear-three-quarter": ((-10.5, -15.2, 4.8), (0, -0.65, 1.44), 47),
    "roof": ((0, -0.22, 24), (0, -0.221, 1.30), 34),
    "headlight": ((-2.1, 8.25, 1.52), (-0.88, 5.55, 0.89), 71),
    "wheel": ((4.3, 4.4, 1.15), (1.08, 3.0, 0.61), 76),
    "mirror": ((-3.5, 8.5, 3.04), (-1.15, 5.5, 2.63), 94),
    "door": ((-4.15, 4.65, 2.00), (-1.22, 4.76, 1.36), 46),
    "rear-lights": ((-2.9, -8.9, 1.7), (-0.99, -6.11, 1.14), 76),
}


def world_coords(p):
    return p[0], p[2], p[1]


def aim(obj, position, focus):
    obj.location = position
    obj.rotation_euler = (Vector(focus) - obj.location).to_track_quat("-Z", "Y").to_euler()


def coach_material(kind, albedo, detail, night):
    mat = bpy.data.materials.new(f"Coach material {kind}")
    mat.use_nodes = True
    nodes, links = mat.node_tree.nodes, mat.node_tree.links
    bsdf = nodes.get("Principled BSDF")
    inputs = bsdf.inputs
    attr = nodes.new("ShaderNodeVertexColor")
    attr.layer_name = "Tint"
    links.new(attr.outputs["Color"], inputs["Base Color"])
    inputs["Roughness"].default_value = {1: 0.52, 2: 0.18, 7: 0.07, 8: 0.14, 9: 0.72, 10: 0.27}.get(kind, 0.27)
    inputs["Metallic"].default_value = 0.88 if kind in (2, 7) else 0.0
    if kind == 8:
        mix = nodes.new("ShaderNodeMixShader")
        fresnel = nodes.new("ShaderNodeFresnel")
        fresnel.inputs["IOR"].default_value = 1.46
        links.new(fresnel.outputs[0], mix.inputs[0])
        tint = nodes.new("ShaderNodeBsdfTransparent")
        transmission = nodes.new("ShaderNodeMixRGB")
        links.new(attr.outputs["Alpha"], transmission.inputs[0])
        transmission.inputs[1].default_value = (1.0, 1.0, 1.0, 1)
        transmission.inputs[2].default_value = (0.35, 0.53, 0.62, 1)
        links.new(transmission.outputs[0], tint.inputs[0])
        links.new(tint.outputs[0], mix.inputs[1])
        gloss = nodes.new("ShaderNodeBsdfGlossy")
        gloss.inputs["Color"].default_value = (0.81, 0.88, 0.92, 1)
        gloss.inputs["Roughness"].default_value = 0.035
        links.new(gloss.outputs[0], mix.inputs[2])
        links.new(mix.outputs[0], nodes.get("Material Output").inputs[0])
    if kind in (0, 3, 4, 5, 6, 11, 13):
        tex = nodes.new("ShaderNodeTexImage")
        tex.image = albedo
        links.new(tex.outputs["Color"], inputs["Base Color"])
        rough = nodes.new("ShaderNodeTexImage")
        rough.image = detail
        split = nodes.new("ShaderNodeSeparateColor")
        links.new(rough.outputs["Color"], split.inputs[0])
        links.new(split.outputs["Blue"], inputs["Roughness"])
        inputs["Coat Weight"].default_value = 0.34 if kind == 0 else 0.18
        if night and kind in (3, 4):
            links.new(tex.outputs["Color"], inputs["Emission Color"])
            inputs["Emission Strength"].default_value = 2.5 if kind == 3 else 0.5
    return mat


def build_coach(mesh_path, albedo_path, detail_path, night):
    data, groups = load_mesh(mesh_path)
    faces = np.concatenate(groups)
    faces = faces[data["tags"][faces[:, 0], 2] != 2]
    albedo = bpy.data.images.load(str(albedo_path.resolve()))
    detail = bpy.data.images.load(str(detail_path.resolve()))
    detail.colorspace_settings.name = "Non-Color"
    mesh = bpy.data.meshes.new("Hino RM2")
    mesh.from_pydata(data["pos"][:, (0, 2, 1)].tolist(), [], faces.tolist())
    mesh.update()
    coach = bpy.data.objects.new("Hino RM2", mesh)
    bpy.context.collection.objects.link(coach)
    uv_layer = mesh.uv_layers.new(name="Atlas")
    uv = data["uv"][faces.ravel()].copy()
    uv[:, 1] = 1.0 - uv[:, 1]
    uv_layer.uv.foreach_set("vector", uv.ravel())
    color = mesh.color_attributes.new(name="Tint", type="FLOAT_COLOR", domain="POINT")
    rgb = data["color"].astype(np.float32) / 255.0
    rgb[:, :3] = np.where(rgb[:, :3] <= 0.04045, rgb[:, :3] / 12.92, ((rgb[:, :3] + 0.055) / 1.055) ** 2.4)
    color.data.foreach_set("color", rgb.ravel())
    for kind in range(14):
        mesh.materials.append(coach_material(kind, albedo, detail, night))
    kind = data["tags"][faces[:, 0], 1].astype(np.int32)
    part = data["tags"][faces[:, 0], 0]
    kind[(kind == 1) & (part >= 6) & (part <= 11)] = 13
    mesh.polygons.foreach_set("material_index", kind)
    mesh.polygons.foreach_set("use_smooth", np.ones(len(faces), dtype=bool))
    mesh.normals_split_custom_set_from_vertices(data["normal"][:, (0, 2, 1)].tolist())


def main():
    mesh_path, albedo, detail, output = [Path(arg) for arg in sys.argv[sys.argv.index("--") + 1:][:4]]
    args = sys.argv[sys.argv.index("--") + 5:]
    night = "night" in args
    wet = "wet" in args
    names = [name for name in args if name in VIEWS] or list(VIEWS)
    output.mkdir(parents=True, exist_ok=True)
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    build_coach(mesh_path, albedo, detail, night)
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 10
    scene.cycles.use_denoising = True
    scene.cycles.transparent_max_bounces = 5
    scene.render.resolution_x = 848
    scene.render.resolution_y = 544
    scene.render.resolution_percentage = 100
    scene.view_settings.view_transform = "AgX"
    bpy.ops.mesh.primitive_plane_add(size=180)
    bpy.context.object.location.z = 0.004
    material = bpy.data.materials.new("Asphalt")
    material.diffuse_color = (0.052, 0.057, 0.060, 1)
    material.use_nodes = True
    asphalt = material.node_tree.nodes.get("Principled BSDF")
    asphalt.inputs["Base Color"].default_value = material.diffuse_color
    asphalt.inputs["Roughness"].default_value = 0.19 if wet else 0.84
    bpy.context.object.data.materials.append(material)
    sun = bpy.data.lights.new("Sun", "SUN")
    sun.energy = 0.20 if night else 2.25
    sun.angle = 0.12
    sun_obj = bpy.data.objects.new(sun.name, sun)
    bpy.context.collection.objects.link(sun_obj)
    aim(sun_obj, (-6, 5, 9), (0, 0, 0))
    world = bpy.data.worlds.new("Sky")
    world.use_nodes = True
    world.node_tree.nodes.get("Background").inputs["Color"].default_value = (0.56, 0.69, 0.88, 1)
    world.node_tree.nodes.get("Background").inputs["Strength"].default_value = 0.13 if night else 0.58
    scene.world = world
    camera = bpy.data.cameras.new("Inspection view")
    scene.camera = bpy.data.objects.new(camera.name, camera)
    bpy.context.collection.objects.link(scene.camera)
    for name in names:
        position, focus, lens = VIEWS[name]
        aim(scene.camera, position, focus)
        camera.lens = lens
        scene.render.filepath = str((output / f"{name}.png").resolve())
        bpy.ops.render.render(write_still=True)


if __name__ == "__main__":
    main()
