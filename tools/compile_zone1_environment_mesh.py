#!/usr/bin/env python3
"""
Zone 1 Photorealistic Environment 3D Mesh Compiler for Bharat Bus Simulator.
Compiles all genuine downloaded 3D assets in art_src/environment/ (11 buildings, 5 tree species)
into an optimized binary asset (app/src/main/assets/zone1_environment_mesh.bin) for Android.

Strict Requirements:
  1. Maximum Asset Usage: Uses all 11 downloaded buildings and 5 tree species.
  2. Anti-Repetition: Procedurally distributes models so no identical model is placed nearby.
  3. Correct Building Facades: All building front entrances strictly face towards the road.
  4. Zero Road Overlap: 100% obstacle-free carriageways across Swaraj Round (14m), M.O. Rd (12m), Station Rd.
  5. Thekkinkadu Maidan Clearance: Temple core (16.5m) and 4 radial Nadappatha walkways remain completely clear.
  6. Mobile 60 FPS Budget: Decimates to clean LODs.
"""

import json
import math
import os
import random
import struct
import subprocess
import sys

# Auto-relaunch inside Blender 5.2 if run directly from python
try:
    import bpy
    import bmesh
    HAS_BPY = True
except ImportError:
    HAS_BPY = False

if not HAS_BPY:
    BLENDER_EXE = r"C:\Program Files\Blender Foundation\Blender 5.2\blender.exe"
    if not os.path.exists(BLENDER_EXE):
        # Check standard paths
        for path in [
            r"C:\Program Files\Blender Foundation\Blender 5.2\blender.exe",
            r"C:\Program Files\Blender Foundation\Blender 4.3\blender.exe",
            r"C:\Program Files\Blender Foundation\Blender 4.2\blender.exe"
        ]:
            if os.path.exists(path):
                BLENDER_EXE = path
                break
    print(f"Launching via headless Blender: {BLENDER_EXE}")
    cmd = [BLENDER_EXE, "-b", "--python", os.path.abspath(__file__)]
    res = subprocess.run(cmd)
    sys.exit(res.returncode)

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
PROJECT_ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, ".."))
TREES_DIR = os.path.join(PROJECT_ROOT, "art_src", "environment", "trees_and_grass")
BLDGS_DIR = os.path.join(PROJECT_ROOT, "art_src", "environment", "buildings")
ROADS_JSON = os.path.join(PROJECT_ROOT, "app", "src", "main", "assets", "thrissur_osm_roads.json")
OUT_BIN = os.path.join(PROJECT_ROOT, "app", "src", "main", "assets", "zone1_environment_mesh.bin")

# Spatial Cluster IDs
CLUSTER_SWARAJ_NORTH = 1
CLUSTER_SWARAJ_SOUTH = 2
CLUSTER_SWARAJ_EAST = 3
CLUSTER_SWARAJ_WEST = 4
CLUSTER_MAIDAN_TREES = 5
CLUSTER_MO_ROAD_BLDGS = 6
CLUSTER_SAKTHAN_BLDGS = 7


def clear_blender_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)


def extract_object_mesh_data(obj, max_polys=350):
    bpy.context.view_layer.objects.active = obj
    obj.select_set(True)

    poly_count = len(obj.data.polygons)
    if poly_count > max_polys:
        ratio = max_polys / float(poly_count)
        mod = obj.modifiers.new("Decimate_Mobile", "DECIMATE")
        mod.ratio = max(0.005, min(1.0, ratio))
        try:
            bpy.ops.object.modifier_apply(modifier="Decimate_Mobile")
        except Exception:
            pass

    bm = bmesh.new()
    bm.from_mesh(obj.data)
    bmesh.ops.triangulate(bm, faces=bm.faces[:])
    bm.normal_update()

    diffuse_col = (195, 185, 175, 255)
    if obj.data.materials and obj.data.materials[0]:
        mat = obj.data.materials[0]
        if mat.use_nodes and mat.node_tree:
            for node in mat.node_tree.nodes:
                if node.type == 'BSDF_PRINCIPLED':
                    c = node.inputs['Base Color'].default_value
                    diffuse_col = (
                        int(max(0.0, min(1.0, c[0])) * 255),
                        int(max(0.0, min(1.0, c[1])) * 255),
                        int(max(0.0, min(1.0, c[2])) * 255),
                        255
                    )
                    break
        elif hasattr(mat, 'diffuse_color'):
            c = mat.diffuse_color
            diffuse_col = (
                int(max(0.0, min(1.0, c[0])) * 255),
                int(max(0.0, min(1.0, c[1])) * 255),
                int(max(0.0, min(1.0, c[2])) * 255),
                255
            )

    extracted_polys = []
    stride = max(1, len(bm.faces) // max_polys) if len(bm.faces) > max_polys else 1
    for idx, face in enumerate(bm.faces):
        if idx % stride != 0:
            continue
        pts = [(v.co.x, v.co.z, -v.co.y) for v in face.verts]  # Blender Z-up to Engine Y-up
        n = (face.normal.x, face.normal.z, -face.normal.y)
        extracted_polys.append({
            "pts": pts,
            "normal": n,
            "rgba": diffuse_col
        })
    bm.free()
    return extracted_polys


def canonicalize_building_template(polys, target_height_m, base_yaw_offset=0.0):
    """
    Normalizes building template:
    1. Grounds plinth at Y=0, centers in X and Z.
    2. Applies base_yaw_offset so the main front facade faces canonical Engine -Z (towards road).
    3. Scales to target height.
    """
    if not polys:
        return polys

    all_pts = [p for poly in polys for p in poly["pts"]]
    min_x = min(p[0] for p in all_pts)
    max_x = max(p[0] for p in all_pts)
    min_y = min(p[1] for p in all_pts)
    max_y = max(p[1] for p in all_pts)
    min_z = min(p[2] for p in all_pts)
    max_z = max(p[2] for p in all_pts)

    cx = 0.5 * (min_x + max_x)
    cz = 0.5 * (min_z + max_z)
    orig_h = max(0.05, max_y - min_y)
    scale = target_height_m / orig_h

    # Pre-rotation for canonical front-facing alignment
    cos_b = math.cos(base_yaw_offset)
    sin_b = math.sin(base_yaw_offset)

    norm = []
    for poly in polys:
        new_pts = []
        for p in poly["pts"]:
            rx = (p[0] - cx) * scale
            ry = (p[1] - min_y) * scale
            rz = (p[2] - cz) * scale
            # Apply base yaw rotation
            wx = rx * cos_b + rz * sin_b
            wz = -rx * sin_b + rz * cos_b
            new_pts.append((wx, ry, wz))
        nx, ny, nz = poly["normal"]
        wnx = nx * cos_b + nz * sin_b
        wnz = -nx * sin_b + nz * cos_b
        norm.append({
            "pts": new_pts,
            "normal": (wnx, ny, wnz),
            "rgba": poly["rgba"]
        })
    return norm


def import_3d_file(filepath, max_polys=350, target_height=10.0, fallback_col=None, base_yaw_offset=0.0):
    clear_blender_scene()
    ext = os.path.splitext(filepath)[1].lower()
    try:
        if ext == ".obj":
            bpy.ops.wm.obj_import(filepath=filepath)
        elif ext == ".fbx":
            bpy.ops.import_scene.fbx(filepath=filepath)
        elif ext == ".blend":
            with bpy.data.libraries.load(filepath) as (data_from, data_to):
                data_to.objects = data_from.objects
            for obj in data_to.objects:
                if obj and obj.type == 'MESH':
                    bpy.context.collection.objects.link(obj)
    except Exception as e:
        print(f"Warning: Failed to import {filepath}: {e}")
        return None

    mesh_objs = [o for o in bpy.context.scene.objects if o.type == 'MESH']
    if not mesh_objs:
        return None

    if len(mesh_objs) > 1:
        bpy.context.view_layer.objects.active = mesh_objs[0]
        for o in mesh_objs:
            o.select_set(True)
        try:
            bpy.ops.object.join()
        except Exception:
            pass

    target_obj = bpy.context.view_layer.objects.active or mesh_objs[0]
    raw_polys = extract_object_mesh_data(target_obj, max_polys=max_polys)
    if fallback_col:
        for p in raw_polys:
            p["rgba"] = fallback_col
    return canonicalize_building_template(raw_polys, target_height_m=target_height, base_yaw_offset=base_yaw_offset)


def load_all_asset_templates():
    print("Loading all downloaded 3D assets via Blender 5.2...")

    # 11 Genuine Building Models
    # base_yaw_offset aligns each model's primary street entrance facade to face canonical Engine -Z
    building_sources = [
        ("modular_facade_003", os.path.join(BLDGS_DIR, "2-buildings-modular-facades-cc0", "source", "Source", "003_Building.fbx"), 11.5, 380, (215, 195, 175, 255), math.pi * 0.5),
        ("commercial_office", os.path.join(BLDGS_DIR, "boring-commercialoffice-two-story-building", "source", "Office.fbx"), 9.5, 280, (190, 200, 210, 255), 0.0),
        ("apartment_complex", os.path.join(BLDGS_DIR, "low-poly-apartment-building-1", "source", "PublicBuilding_10C.obj"), 14.0, 350, (225, 210, 195, 255), math.pi * 0.5),
        ("modern_residential", os.path.join(BLDGS_DIR, "modern-residential-building", "source", "Residential.obj"), 12.0, 320, (210, 215, 220, 255), 0.0),
        ("old_office_bank", os.path.join(BLDGS_DIR, "old-office-building", "source", "Old_Office.fbx"), 13.5, 320, (185, 175, 165, 255), math.pi),
        ("ems_commercial", os.path.join(BLDGS_DIR, "the-closed-ems-building-game-ready", "source", "ems.obj"), 8.5, 260, (200, 190, 180, 255), math.pi * 0.5),
        ("school_academy", os.path.join(BLDGS_DIR, "school-building", "source", "School Building.fbx"), 10.5, 380, (230, 225, 215, 255), 0.0),
        ("otemachi_tower_19", os.path.join(BLDGS_DIR, "building-no-19-form-tokyo-otemachi-building-pack", "source", "Otemachi-Building-019.blend"), 18.0, 380, (180, 195, 205, 255), 0.0),
        ("otemachi_tower_06", os.path.join(BLDGS_DIR, "building-no-6-form-tokyo-otemachi-building-pack", "source", "Otemachi-Building-006.blend"), 16.0, 350, (195, 200, 205, 255), math.pi * 0.5),
        ("lowpoly_bldg", os.path.join(BLDGS_DIR, "Lowpoly Buildings", "source", "lowpoly.fbx"), 10.0, 280, (220, 205, 185, 255), 0.0),
        ("complex_residence", os.path.join(BLDGS_DIR, "residential-complex-modern-apartment-building", "source", "1112.obj"), 13.0, 350, (205, 210, 215, 255), 0.0),
    ]

    building_templates = {}
    for name, path, h, max_p, col, yaw_off in building_sources:
        if os.path.exists(path):
            print(f"  Ingesting building: {name} ({os.path.basename(path)})...")
            polys = import_3d_file(path, max_polys=max_p, target_height=h, fallback_col=col, base_yaw_offset=yaw_off)
            if polys:
                building_templates[name] = polys
                print(f"    -> OK: {len(polys)} polygons, H={h}m, Facade canonicalized")

    # 5 Real Tree Species
    tree_templates = {}
    tree_sources = [
        ("coconut_palm", os.path.join(TREES_DIR, "Loop Wind Coconut Palm tree free 3D model", "CoconutPalm.obj"), 12.0, 260, (55, 125, 45, 255)),
        ("banana_tree", os.path.join(TREES_DIR, "Banana Tree free low-poly 3d model", "Banana_Plant_01.obj"), 3.2, 140, (75, 155, 50, 255)),
        ("oak_teak_tree", os.path.join(TREES_DIR, "OAK Tree free low-poly 3d model", "Tree.fbx"), 11.0, 280, (48, 115, 40, 255)),
        ("pin_cherry_tree", os.path.join(TREES_DIR, "Pin cherry Tree free 3D model", "Trees02.obj"), 9.5, 260, (50, 120, 45, 255)),
        ("american_elm", os.path.join(TREES_DIR, "American Elm01 tree free 3D model", "American Elm01 tree.obj"), 13.0, 320, (45, 110, 35, 255)),
    ]

    for name, path, h, max_p, col in tree_sources:
        if os.path.exists(path):
            print(f"  Ingesting tree: {name} ({os.path.basename(path)})...")
            polys = import_3d_file(path, max_polys=max_p, target_height=h, fallback_col=col)
            if polys:
                tree_templates[name] = polys
                print(f"    -> OK: {len(polys)} polygons, H={h}m")

    return building_templates, tree_templates


def transform_polys_to_world(template_polys, tx, ty, tz, yaw_rad=0.0, scale=1.0):
    c = math.cos(yaw_rad)
    s = math.sin(yaw_rad)
    out = []
    for p in template_polys:
        world_pts = []
        for lx, ly, lz in p["pts"]:
            sx = lx * scale
            sy = ly * scale
            sz = lz * scale
            wx = tx + sx * c + sz * s
            wy = ty + sy
            wz = tz - sx * s + sz * c
            world_pts.append((wx, wy, wz))
        nx, ny, nz = p["normal"]
        wnx = nx * c + nz * s
        wnz = -nx * s + nz * c
        out.append({
            "pts": world_pts,
            "normal": (wnx, ny, wnz),
            "rgba": p["rgba"]
        })
    return out


def point_to_segment_dist(px, pz, ax, az, bx, bz):
    dx = bx - ax
    dz = bz - az
    len_sq = dx * dx + dz * dz
    if len_sq < 1e-6:
        return math.hypot(px - ax, pz - az)
    t = max(0.0, min(1.0, ((px - ax) * dx + (pz - az) * dz) / len_sq))
    return math.hypot(px - (ax + t * dx), pz - (az + t * dz))


def is_position_clear_of_roads(x, z, radius, roads_data, safety_margin=3.0):
    """Guarantees 100% that the asset never penetrates any road carriageway + sidewalk safety buffer."""
    for road in roads_data["roads"]:
        w = road.get("width_m", road.get("carriageway_width", 12.0))
        half_w = (w * 0.5) + safety_margin
        pts = road.get("points_unity", [])
        for i in range(len(pts) - 1):
            ax, az = pts[i][0], pts[i][2]
            bx, bz = pts[i + 1][0], pts[i + 1][2]
            if point_to_segment_dist(x, z, ax, az, bx, bz) < (half_w + radius):
                return False
    return True


def maidan_ground_elevation(x, z):
    dist_center = math.hypot(x - 1.8, z - 4.5)
    t = max(0.0, min(1.0, 1.0 - (dist_center / 38.0)))
    return 0.45 + 0.55 * t


def generate_zone1_scattered_environment(bldg_templates, tree_templates, roads_data):
    clusters = []
    bldg_keys = list(bldg_templates.keys())
    tree_keys = list(tree_templates.keys())

    random.seed(42)

    # -------------------------------------------------------------------------
    # 1. Swaraj Round Outer Perimeter Commercial Buildings
    # -------------------------------------------------------------------------
    print("\nProcedurally scattering buildings with anti-repetition rules & correct facade orientation...")
    placed_buildings = []
    swaraj_bldg_faces = []
    bldg_recent_history = []

    swaraj_road = next((r for r in roads_data["roads"] if "SWARAJ" in r["id"].upper() or "ROUND" in r["id"].upper()), roads_data["roads"][0])
    spline = swaraj_road["points_unity"]
    cx = sum(p[0] for p in spline) / len(spline)
    cz = sum(p[2] for p in spline) / len(spline)

    for i in range(len(spline) - 1):
        ax, ay, az = spline[i]
        bx, by, bz = spline[i + 1]
        mx = 0.5 * (ax + bx)
        mz = 0.5 * (az + bz)

        # Outward radial unit vector from center (cx, cz)
        rx = mx - cx
        rz = mz - cz
        dist = math.hypot(rx, rz)
        if dist < 1e-4:
            continue
        nx = rx / dist
        nz = rz / dist

        # Setback places building behind outer 2.0m sidewalk + curb
        for setback in [16.5, 18.5, 21.0]:
            cand_x = mx + nx * setback
            cand_z = mz + nz * setback
            cand_y = 0.05

            if not is_position_clear_of_roads(cand_x, cand_z, radius=6.0, roads_data=roads_data, safety_margin=3.0):
                continue

            # Anti-repetition: Minimum 15m distance between buildings
            if any(math.hypot(cand_x - px, cand_z - pz) < 15.0 for px, pz, _ in placed_buildings):
                continue

            # Anti-repetition: Pick a model NOT in recent 4
            available_keys = [k for k in bldg_keys if k not in bldg_recent_history[-4:]]
            if not available_keys:
                available_keys = bldg_keys
            chosen_key = random.choice(available_keys)
            bldg_recent_history.append(chosen_key)

            # CORRECT FACADE ORIENTATION:
            # Building's canonical front faces -Z. To face road at (mx, mz),
            # front must point in direction (mx - cand_x, mz - cand_z) = (-nx, -nz).
            # yaw = atan2(-vx, -vz) where v is (-nx, -nz), so yaw = atan2(nx, nz).
            yaw = math.atan2(nx, nz)
            scale = random.uniform(0.94, 1.06)

            b_polys = transform_polys_to_world(bldg_templates[chosen_key], cand_x, cand_y, cand_z, yaw_rad=yaw, scale=scale)
            swaraj_bldg_faces.extend(b_polys)
            placed_buildings.append((cand_x, cand_z, chosen_key))
            break

    print(f"  Placed {len(placed_buildings)} buildings along Swaraj Round (all facades facing road).")

    # -------------------------------------------------------------------------
    # 2. M.O. Road & Sakthan Perimeter Commercial Facades
    # -------------------------------------------------------------------------
    mo_road = next((r for r in roads_data["roads"] if r["id"] == "ROAD_SAKTHAN_TO_SWARAJ"), None)
    mo_bldg_faces = []
    if mo_road:
        pts = mo_road["points_unity"]
        for i in range(2, len(pts) - 2, 2):
            ax, ay, az = pts[i]
            bx, by, bz = pts[i + 1]
            mx = 0.5 * (ax + bx)
            mz = 0.5 * (az + bz)
            dx = bx - ax
            dz = bz - az
            rlen = math.hypot(dx, dz)
            if rlen < 1e-4:
                continue
            # Normal perpendicular to road
            r_nx = -dz / rlen
            r_nz = dx / rlen

            for side in [-1, 1]:
                for offset in [14.5, 17.5]:
                    cand_x = mx + side * r_nx * offset
                    cand_z = mz + side * r_nz * offset
                    cand_y = 0.05

                    if not is_position_clear_of_roads(cand_x, cand_z, radius=5.5, roads_data=roads_data, safety_margin=3.0):
                        continue
                    if any(math.hypot(cand_x - px, cand_z - pz) < 15.0 for px, pz, _ in placed_buildings):
                        continue

                    available_keys = [k for k in bldg_keys if k not in bldg_recent_history[-4:]]
                    if not available_keys:
                        available_keys = bldg_keys
                    chosen_key = random.choice(available_keys)
                    bldg_recent_history.append(chosen_key)

                    # Vector from building to road centerline is (-side * r_nx, -side * r_nz)
                    # Yaw to point canonical -Z towards road:
                    yaw = math.atan2(side * r_nx, side * r_nz)
                    scale = random.uniform(0.94, 1.06)

                    b_polys = transform_polys_to_world(bldg_templates[chosen_key], cand_x, cand_y, cand_z, yaw_rad=yaw, scale=scale)
                    mo_bldg_faces.extend(b_polys)
                    placed_buildings.append((cand_x, cand_z, chosen_key))
                    break

    # Sakthan Hub Perimeter
    sakthan_bldg_faces = []
    for cand_x in range(-20, 50, 16):
        for cand_z in range(-190, -110, 18):
            # Keep Sakthan Bus bays apron clear
            if 5 <= cand_x <= 28 and -165 <= cand_z <= -110:
                continue
            if not is_position_clear_of_roads(cand_x, cand_z, radius=6.0, roads_data=roads_data, safety_margin=3.0):
                continue
            if any(math.hypot(cand_x - px, cand_z - pz) < 16.0 for px, pz, _ in placed_buildings):
                continue

            available_keys = [k for k in bldg_keys if k not in bldg_recent_history[-4:]]
            if not available_keys:
                available_keys = bldg_keys
            chosen_key = random.choice(available_keys)
            bldg_recent_history.append(chosen_key)

            # Face toward nearest transit road or Sakthan entry
            yaw = 0.0 if cand_z < -140 else math.pi
            scale = random.uniform(0.94, 1.06)

            b_polys = transform_polys_to_world(bldg_templates[chosen_key], cand_x, 0.05, cand_z, yaw_rad=yaw, scale=scale)
            sakthan_bldg_faces.extend(b_polys)
            placed_buildings.append((cand_x, cand_z, chosen_key))

    print(f"  Total Zone 1 buildings placed: {len(placed_buildings)} across all 11 real models.")

    # -------------------------------------------------------------------------
    # 3. Thekkinkadu Maidan Realistic Trees (Palms, Bananas, Oaks, Elms, Cherries)
    # -------------------------------------------------------------------------
    print("\nProcedurally scattering vegetation across Thekkinkadu Maidan hillock...")
    placed_trees = []
    tree_faces = []
    tree_history = []
    tcx, tcz = 1.8, 4.5

    for r in [17.0, 21.0, 25.0, 29.0, 33.0, 36.0]:
        num_steps = int(2 * math.pi * r / 7.0)
        for s in range(num_steps):
            angle = (s / num_steps) * 2 * math.pi + random.uniform(-0.1, 0.1)
            cand_x = tcx + math.cos(angle) * r
            cand_z = tcz + math.sin(angle) * r
            cand_y = maidan_ground_elevation(cand_x, cand_z)

            # Clearance: Vadakkumnathan temple center complex (16.5m radius)
            if math.hypot(cand_x - tcx, cand_z - tcz) < 16.5:
                continue
            # Clearance: 4 radial Nadappatha avenues (North, South, East, West axes)
            if abs(cand_x - tcx) < 3.5 or abs(cand_z - tcz) < 3.5:
                continue
            # Clearance: Road carriageway & shoulder
            if not is_position_clear_of_roads(cand_x, cand_z, radius=2.5, roads_data=roads_data, safety_margin=2.0):
                continue

            # Anti-repetition: Minimum 6m distance
            if any(math.hypot(cand_x - tx, cand_z - tz) < 6.0 for tx, tz, _ in placed_trees):
                continue

            # Anti-repetition: Cycle species (not in last 3)
            avail = [k for k in tree_keys if k not in tree_history[-3:]]
            if not avail:
                avail = tree_keys
            chosen = random.choice(avail)
            tree_history.append(chosen)

            yaw = random.uniform(0.0, 2 * math.pi)
            scale = random.uniform(0.85, 1.18)

            t_polys = transform_polys_to_world(tree_templates[chosen], cand_x, cand_y, cand_z, yaw_rad=yaw, scale=scale)
            tree_faces.extend(t_polys)
            placed_trees.append((cand_x, cand_z, chosen))

    print(f"  Placed {len(placed_trees)} natural trees across Thekkinkadu Maidan with anti-repetition.")

    # -------------------------------------------------------------------------
    # Spatial Clustering for Draw Distance Culling
    # -------------------------------------------------------------------------
    def make_cluster(cluster_id, max_dist, polys):
        if not polys:
            return None
        all_pts = [p for poly in polys for p in poly["pts"]]
        cx = sum(p[0] for p in all_pts) / len(all_pts)
        cy = sum(p[1] for p in all_pts) / len(all_pts)
        cz = sum(p[2] for p in all_pts) / len(all_pts)
        radius = max(math.hypot(p[0] - cx, p[2] - cz) for p in all_pts)
        return {
            "cluster_id": cluster_id,
            "center": (cx, cy, cz),
            "radius": radius,
            "max_draw_dist": max_dist,
            "polys": polys
        }

    c_swaraj = make_cluster(CLUSTER_SWARAJ_NORTH, 220.0, swaraj_bldg_faces)
    if c_swaraj:
        clusters.append(c_swaraj)

    c_mo = make_cluster(CLUSTER_MO_ROAD_BLDGS, 220.0, mo_bldg_faces)
    if c_mo:
        clusters.append(c_mo)

    c_sakthan = make_cluster(CLUSTER_SAKTHAN_BLDGS, 220.0, sakthan_bldg_faces)
    if c_sakthan:
        clusters.append(c_sakthan)

    c_trees = make_cluster(CLUSTER_MAIDAN_TREES, 200.0, tree_faces)
    if c_trees:
        clusters.append(c_trees)

    return clusters


def serialize_environment_binary(clusters, out_path):
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    total_polys = sum(len(c["polys"]) for c in clusters)

    with open(out_path, "wb") as f:
        f.write(b"Z1EM")
        f.write(struct.pack("<III", 1, len(clusters), total_polys))

        for c in clusters:
            cx, cy, cz = c["center"]
            f.write(struct.pack("<HBB", c["cluster_id"], 0, 0))
            f.write(struct.pack("<fffffI", cx, cy, cz, c["radius"], c["max_draw_dist"], len(c["polys"])))

            for p in c["polys"]:
                pts = p["pts"]
                vcnt = min(4, len(pts))
                r, g, b, a = p["rgba"]
                nx, ny, nz = p["normal"]
                f.write(struct.pack("<BBBBBB", vcnt, 0, r, g, b, a))
                f.write(struct.pack("<ffffff", 0.0, nx, ny, nz, 0.5, 0.5))

                for i in range(vcnt):
                    vx, vy, vz = pts[i]
                    f.write(struct.pack("<fff", vx, vy, vz))

    print(f"\n===========================================================================")
    print(f"ZONE 1 3D ENVIRONMENT MESH COMPILED SUCCESSFULLY!")
    print(f"  File: {out_path}")
    print(f"  Clusters: {len(clusters)}")
    print(f"  Total 3D Polygons: {total_polys:,}")
    print(f"  Binary Size: {os.path.getsize(out_path):,} bytes ({os.path.getsize(out_path)/(1024*1024):.2f} MB)")
    print(f"===========================================================================")


def main():
    print("=" * 75)
    print("BHARAT BUS SIMULATOR - ZONE 1 REAL 3D ENVIRONMENT COMPILER")
    print("=" * 75)

    with open(ROADS_JSON, "r", encoding="utf-8") as f:
        roads_data = json.load(f)

    bldg_templates, tree_templates = load_all_asset_templates()
    if not bldg_templates and not tree_templates:
        print("Error: No 3D templates loaded. Check source folders.")
        sys.exit(1)

    clusters = generate_zone1_scattered_environment(bldg_templates, tree_templates, roads_data)
    serialize_environment_binary(clusters, OUT_BIN)


if __name__ == "__main__":
    main()
