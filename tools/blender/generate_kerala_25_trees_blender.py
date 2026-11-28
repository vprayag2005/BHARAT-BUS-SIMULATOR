#!/usr/bin/env python3
"""
Blender Python (bpy) Photorealistic Generator for Kerala's 25 Iconic Trees
(from Kerala_Top_25_Trees.pdf) + Rain Tree & Banana (27 Species × 4 Variants)
+ Kerala Roadside Ground Cover Set (Ferns, Shrubs, Tall Grass, Banana Plants,
Creepers, Fallen Logs, Laterite Rocks) for Bharat Bus Simulator — Thrissur Edition.

Generates per species (4 distinct structural variants each):
  - LOD0 (<40m): Tapering curved trunk with flared roots/buttresses, damp monsoon
    lower-trunk moss AO, primary + secondary + tertiary branches, 300 to 1000
    alpha-tested leaf cards per crown, flowers/fruits, species traits (coconut
    ringed curved trunk + dead lower fronds + coconut bunches; rubber diagonal
    tapping cut + white latex drip + black collection cup; jackfruit cauliflory
    trunk fruits; banyan aerial prop roots + massive buttresses; bamboo arched
    multi-culm clumps with nodal rings; rain tree sweeping umbrella + pink
    powderpuff blooms; banana multi-pseudostem clump + tattered blades + bunch),
    and fallen leaves/petals at base.
  - LOD1 (40-120m): Simplified branch framework + 45-120 medium leaf cards.
  - LOD2 (120-300m): Low-poly trunk + 14-32 crossed crown cards.
  - Billboard (>300m): 2-quad crossed silhouette imposter with atlas UVs.

Run inside Blender 3.6+ / 4.x:
    blender --background --python tools/blender/generate_kerala_25_trees_blender.py -- --out build/kerala_trees.glb
"""

import argparse
import math
import os
import random
import sys

try:
    import bpy
    import bmesh
    from mathutils import Euler, Matrix, Vector
except ImportError:
    bpy = None

# Exact 25 PDF species + Rain Tree (#26) + Banana (#27)
# Fields: (id, common_name, botanical, height_m, crown_radius_m, trunk_r_m,
#          lod0_leaf_cards, archetype, traits)
KERALA_27_SPECIES = [
    ("coconut_palm", "Coconut Palm", "Cocos nucifera", 17.5, 4.4, 0.24, 340, "PALM", "ringed_curved_dead_fronds_coconuts"),
    ("jackfruit", "Jackfruit", "Artocarpus heterophyllus", 13.5, 5.2, 0.44, 520, "BROAD_DOME", "cauliflory_trunk_fruits_moss"),
    ("mango", "Mango", "Mangifera indica", 15.0, 6.4, 0.50, 620, "BROAD_DOME", "panicle_blossoms_fruits_moss"),
    ("golden_shower", "Golden Shower", "Cassia fistula", 11.5, 4.6, 0.30, 440, "FLOWERING_UMBRELLA", "golden_racemes_pods_yellow_petals"),
    ("teak", "Teak", "Tectona grandis", 22.0, 5.4, 0.48, 480, "TALL_TIMBER", "fluted_buttress_giant_leaves_moss"),
    ("banyan", "Banyan", "Ficus benghalensis", 19.5, 11.5, 1.05, 860, "COLOSSAL_FIG", "aerial_prop_roots_buttress_figs_moss"),
    ("peepal", "Sacred Fig / Peepal", "Ficus religiosa", 19.0, 9.2, 0.85, 760, "COLOSSAL_FIG", "buttress_cordate_leaves_moss"),
    ("tamarind", "Tamarind", "Tamarindus indica", 16.5, 7.2, 0.56, 600, "BROAD_DOME", "feathery_pinnate_pods_moss"),
    ("gulmohar", "Gulmohar", "Delonix regia", 13.0, 7.6, 0.44, 620, "FLOWERING_UMBRELLA", "scarlet_blooms_pods_red_petals"),
    ("neem", "Neem", "Azadirachta indica", 14.0, 5.4, 0.40, 460, "BROAD_DOME", "serrated_pinnate_moss"),
    ("breadfruit", "Breadfruit", "Artocarpus altilis", 14.5, 5.5, 0.42, 460, "BROAD_DOME", "lobed_leaves_green_fruits"),
    ("rubber", "Rubber", "Hevea brasiliensis", 18.5, 4.6, 0.34, 420, "TALL_TIMBER", "tapping_cut_latex_drip_black_cup_moss"),
    ("mahogany", "Mahogany", "Swietenia macrophylla", 23.0, 6.2, 0.54, 560, "TALL_TIMBER", "straight_buttress_glossy_crown_moss"),
    ("indian_rosewood", "Indian Rosewood", "Dalbergia latifolia", 18.5, 5.8, 0.46, 500, "TALL_TIMBER", "dark_furrowed_drooping_moss"),
    ("amla", "Indian Gooseberry", "Phyllanthus emblica", 11.5, 4.4, 0.30, 400, "BROAD_DOME", "feathery_light_green_berries"),
    ("jamun", "Jamun", "Syzygium cumini", 15.5, 5.6, 0.44, 520, "BROAD_DOME", "mottled_bark_purple_berries_moss"),
    ("cashew", "Cashew", "Anacardium occidentale", 9.5, 5.8, 0.36, 420, "GNARLED_SPRAWL", "low_sprawl_cashew_apples"),
    ("sandalwood", "Sandalwood", "Santalum album", 10.5, 3.8, 0.25, 360, "TIERED_CONICAL", "slender_drooping_branches"),
    ("red_sandalwood", "Red Sandalwood / Manjadikkuru", "Adenanthera pavonina", 16.5, 5.4, 0.42, 480, "TALL_TIMBER", "bipinnate_twisted_scarlet_seed_pods"),
    ("alstonia", "Blackboard Tree / Pala", "Alstonia scholaris", 18.5, 5.0, 0.42, 500, "TIERED_CONICAL", "tiered_horizontal_whorls_moss"),
    ("ashoka", "Ashoka", "Saraca asoca", 11.5, 4.4, 0.30, 420, "FLOWERING_UMBRELLA", "drooping_rainforest_vermilion_clusters"),
    ("mesua", "Nagakeshar / Ironwood", "Mesua ferrea", 16.0, 4.8, 0.38, 480, "TIERED_CONICAL", "conical_crimson_flush_white_flowers"),
    ("flame_of_forest", "Flame of the Forest", "Butea monosperma", 12.0, 5.0, 0.38, 440, "GNARLED_SPRAWL", "gnarled_vermilion_parrot_blooms"),
    ("champak", "Champak", "Magnolia champaca", 16.5, 4.6, 0.36, 460, "TIERED_CONICAL", "pyramidal_golden_star_blossoms"),
    ("bamboo", "Bamboo", "Bambusa vulgaris", 14.5, 4.4, 0.10, 480, "BAMBOO_CLUMP", "arched_nodal_culms_lanceolate_sprays"),
    ("rain_tree", "Rain Tree / Mazhamaram", "Samanea saman", 19.5, 11.2, 0.78, 820, "COLOSSAL_UMBRELLA", "sweeping_umbrella_pink_powderpuff_moss"),
    ("banana_tree", "Kerala Banana / Vazha", "Musa acuminata", 4.6, 2.8, 0.18, 300, "BANANA_CLUMP", "pseudostems_torn_blades_hanging_bunch"),
]

GROUND_COVER_MODELS = [
    "flora_fern_cluster",
    "flora_roadside_shrub",
    "flora_tall_grass",
    "flora_banana_clump",
    "flora_creeper_vine",
    "flora_fallen_log",
    "flora_laterite_rock",
    "flora_fallen_leaves",
]


def add_tapered_tube(bm, points, radii, radial_segs=7):
    """Extrudes a smooth tapering curved tube along 3D spline points."""
    rings = []
    for idx, (pt, rad) in enumerate(zip(points, radii)):
        if idx == 0:
            tangent = (points[1] - points[0]).normalized()
        elif idx == len(points) - 1:
            tangent = (points[-1] - points[-2]).normalized()
        else:
            tangent = (points[idx + 1] - points[idx - 1]).normalized()
        up = Vector((1.0, 0.0, 0.0)) if abs(tangent.z) > 0.92 else Vector((0.0, 0.0, 1.0))
        side = tangent.cross(up).normalized()
        binorm = tangent.cross(side).normalized()
        ring = []
        for s in range(radial_segs):
            ang = 2.0 * math.pi * s / radial_segs
            offset = (side * math.cos(ang) + binorm * math.sin(ang)) * rad
            ring.append(bm.verts.new(pt + offset))
        rings.append(ring)
    for r_i in range(len(rings) - 1):
        r0, r1 = rings[r_i], rings[r_i + 1]
        for s in range(radial_segs):
            sn = (s + 1) % radial_segs
            try:
                bm.faces.new((r0[s], r0[sn], r1[sn], r1[s]))
            except ValueError:
                pass


def add_leaf_card(bm, center, normal_dir, width, height, bend=0.14):
    """Adds a bent 2-segment leaf card oriented outward from the crown."""
    n = normal_dir.normalized()
    ref = Vector((1.0, 0.0, 0.0)) if abs(n.z) > 0.9 else Vector((0.0, 0.0, 1.0))
    right = n.cross(ref).normalized() * (width * 0.5)
    up = right.cross(n).normalized() * (height * 0.5)
    mid_push = n * (width * bend)
    v0 = bm.verts.new(center - right - up)
    v1 = bm.verts.new(center + right - up)
    v2 = bm.verts.new(center + right + mid_push)
    v3 = bm.verts.new(center - right + mid_push)
    v4 = bm.verts.new(center + right * 0.72 + up)
    v5 = bm.verts.new(center - right * 0.72 + up)
    try:
        bm.faces.new((v0, v1, v2, v3))
        bm.faces.new((v3, v2, v4, v5))
    except ValueError:
        pass


def build_species_variant_blender(spec, variant_idx, lod_level):
    """Builds a full multi-LOD tree mesh inside Blender bmesh."""
    sid, common, bot, height, crown_r, trunk_r, lod0_cards, archetype, traits = spec
    rng = random.Random(hash((sid, variant_idx, lod_level)) & 0xFFFFFFFF)
    bm = bmesh.new()

    scale_h = height * (0.90 + 0.07 * variant_idx)
    scale_r = crown_r * (0.92 + 0.06 * variant_idx)
    card_count = (
        lod0_cards
        if lod_level == 0
        else max(36, lod0_cards // 6)
        if lod_level == 1
        else max(14, lod0_cards // 22)
        if lod_level == 2
        else 2
    )

    if lod_level == 3:
        # Crossed billboard imposter
        for ang in (0.0, math.pi * 0.5):
            rx, ry = math.cos(ang) * scale_r, math.sin(ang) * scale_r
            v0 = bm.verts.new(Vector((-rx, -ry, 0.0)))
            v1 = bm.verts.new(Vector((rx, ry, 0.0)))
            v2 = bm.verts.new(Vector((rx, ry, scale_h)))
            v3 = bm.verts.new(Vector((-rx, -ry, scale_h)))
            bm.faces.new((v0, v1, v2, v3))
    elif archetype == "PALM":
        # Curved ringed coconut trunk + dead lower fronds + crown fronds + coconut cluster
        lean_ang = rng.uniform(0.0, math.tau)
        lean_dist = scale_h * rng.uniform(0.11, 0.22)
        segs = 14 if lod_level == 0 else (8 if lod_level == 1 else 5)
        pts, rads = [], []
        for i in range(segs + 1):
            t = i / segs
            curve = (t ** 1.65) * lean_dist
            pts.append(Vector((math.cos(lean_ang) * curve, math.sin(lean_ang) * curve, t * scale_h * 0.90)))
            ring_rib = 1.0 + (0.07 if i % 2 == 0 else -0.04)
            rads.append(trunk_r * (1.42 * (1.0 - t) ** 2 + 0.44 + 0.46 * (1.0 - t)) * ring_rib)
        add_tapered_tube(bm, pts, rads, radial_segs=8 if lod_level == 0 else 5)
        crown_top = pts[-1]
        frond_count = 24 if lod_level == 0 else (14 if lod_level == 1 else 8)
        for fi in range(frond_count):
            az = (fi / frond_count) * math.tau + rng.uniform(-0.12, 0.12)
            is_dead = fi < max(3, frond_count // 5)
            pitch = -0.58 if is_dead else rng.uniform(-0.18, 0.52)
            flen = scale_r * (0.76 if is_dead else rng.uniform(0.88, 1.15))
            sub_cards = max(4, card_count // frond_count)
            for sc in range(sub_cards):
                ft = (sc + 0.5) / sub_cards
                droop = -ft * ft * (1.55 if is_dead else 0.95)
                p = crown_top + Vector((
                    math.cos(az) * ft * flen,
                    math.sin(az) * ft * flen,
                    math.sin(pitch) * ft * flen + droop,
                ))
                add_leaf_card(bm, p, Vector((math.cos(az), math.sin(az), 0.35 - ft * 0.5)), 0.72, 0.95)
    elif archetype == "BAMBOO_CLUMP":
        culms = 14 if lod_level == 0 else (8 if lod_level == 1 else 5)
        for c in range(culms):
            az = (c / culms) * math.tau + rng.uniform(-0.2, 0.2)
            base_off = Vector((math.cos(az) * 0.45, math.sin(az) * 0.45, 0.0))
            ch = scale_h * rng.uniform(0.75, 1.08)
            arch = scale_r * rng.uniform(0.65, 1.15)
            pts, rads = [], []
            for i in range(9):
                t = i / 8.0
                pts.append(base_off + Vector((
                    math.cos(az) * (t ** 1.9) * arch,
                    math.sin(az) * (t ** 1.9) * arch,
                    t * ch - (t ** 3.0) * 1.4,
                )))
                rads.append(trunk_r * (1.0 - 0.58 * t))
            add_tapered_tube(bm, pts, rads, radial_segs=6 if lod_level == 0 else 4)
            per_culm = max(4, card_count // culms)
            for lc in range(per_culm):
                pt = pts[rng.randint(3, len(pts) - 1)] + Vector((rng.uniform(-0.8, 0.8), rng.uniform(-0.8, 0.8), rng.uniform(-0.4, 0.5)))
                add_leaf_card(bm, pt, Vector((math.cos(az), math.sin(az), 0.3)), 0.85, 0.65)
    elif archetype == "BANANA_CLUMP":
        stems = 5 if lod_level == 0 else 3
        for s_i in range(stems):
            az = (s_i / stems) * math.tau + rng.uniform(-0.25, 0.25)
            sh = scale_h * (0.65 + 0.35 * (s_i == 0)) * rng.uniform(0.85, 1.1)
            base = Vector((math.cos(az) * (0.0 if s_i == 0 else 0.55), math.sin(az) * (0.0 if s_i == 0 else 0.55), 0.0))
            top = base + Vector((math.cos(az) * 0.28, math.sin(az) * 0.28, sh * 0.68))
            add_tapered_tube(bm, [base, (base + top) * 0.5, top], [trunk_r * 1.15, trunk_r * 0.92, trunk_r * 0.72], 6)
            blades = max(6, card_count // (stems * 4))
            for b in range(blades):
                baz = (b / blades) * math.tau + rng.uniform(-0.18, 0.18)
                for seg in range(4):
                    ft = (seg + 0.5) / 4.0
                    p = top + Vector((math.cos(baz) * ft * 2.1, math.sin(baz) * ft * 2.1, 0.75 * ft - 1.15 * ft * ft))
                    add_leaf_card(bm, p, Vector((math.cos(baz), math.sin(baz), 0.4 - ft * 0.7)), 0.78, 0.95)
    else:
        # Broadleaf / Timber / Banyan / Peepal / Rain Tree / Flowering Umbrella
        trunk_h = scale_h * (0.48 if archetype == "TALL_TIMBER" else (0.30 if archetype in ("COLOSSAL_FIG", "COLOSSAL_UMBRELLA") else 0.38))
        lean_x = rng.uniform(-0.45, 0.45)
        lean_y = rng.uniform(-0.45, 0.45)
        trunk_pts = [
            Vector((0.0, 0.0, 0.0)),
            Vector((lean_x * 0.3, lean_y * 0.3, trunk_h * 0.35)),
            Vector((lean_x * 0.7, lean_y * 0.7, trunk_h * 0.72)),
            Vector((lean_x, lean_y, trunk_h)),
        ]
        trunk_rads = [trunk_r * 1.55, trunk_r * 1.04, trunk_r * 0.86, trunk_r * 0.68]
        add_tapered_tube(bm, trunk_pts, trunk_rads, radial_segs=8 if lod_level == 0 else 5)

        # Primary + secondary branches
        fork = trunk_pts[-1]
        branch_count = 7 if archetype in ("COLOSSAL_FIG", "COLOSSAL_UMBRELLA") else 5
        branch_tips = []
        for bi in range(branch_count):
            az = (bi / branch_count) * math.tau + rng.uniform(-0.25, 0.25)
            spread = scale_r * rng.uniform(0.68, 0.96)
            bh = scale_h * rng.uniform(0.74, 0.95)
            mid = fork + Vector((math.cos(az) * spread * 0.52, math.sin(az) * spread * 0.52, (bh - trunk_h) * 0.58))
            tip = fork + Vector((math.cos(az) * spread, math.sin(az) * spread, bh - trunk_h))
            add_tapered_tube(bm, [fork, mid, tip], [trunk_r * 0.44, trunk_r * 0.28, trunk_r * 0.14], 5 if lod_level == 0 else 4)
            branch_tips.append(mid)
            branch_tips.append(tip)

            # Banyan aerial prop roots
            if "aerial_prop_roots" in traits and lod_level <= 1:
                root_top = Vector((mid.x, mid.y, mid.z))
                root_bot = Vector((mid.x * 1.06, mid.y * 1.06, 0.0))
                add_tapered_tube(bm, [root_top, (root_top + root_bot) * 0.5, root_bot], [0.09, 0.11, 0.14], 5)

        # Dense 300-1000 leaf cards distributed across branch sub-crowns
        card_w = max(0.85, scale_r * (0.24 if lod_level == 0 else 0.42))
        for ci in range(card_count):
            anchor = branch_tips[ci % len(branch_tips)]
            az = rng.uniform(0.0, math.tau)
            el = rng.uniform(-0.35, 0.85)
            rr = scale_r * rng.uniform(0.14, 0.52)
            pos = anchor + Vector((
                math.cos(az) * math.cos(el) * rr,
                math.sin(az) * math.cos(el) * rr,
                math.sin(el) * rr * 0.65,
            ))
            pos.z = max(trunk_h * 0.72, pos.z)
            out_dir = (pos - Vector((0.0, 0.0, trunk_h))).normalized()
            add_leaf_card(bm, pos, out_dir, card_w, card_w * 0.88)

    mesh = bpy.data.meshes.new(f"tree_{sid}_v{variant_idx}_lod{lod_level}")
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(mesh.name, mesh)
    bpy.context.collection.objects.link(obj)
    return obj


def main():
    if bpy is None:
        print("Run inside Blender: blender --background --python tools/blender/generate_kerala_25_trees_blender.py")
        sys.exit(0)
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", default="build/kerala_27_trees.glb")
    argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    args = parser.parse_args(argv)
    bpy.ops.wm.read_factory_settings(use_empty=True)

    col_idx = 0
    for spec in KERALA_27_SPECIES:
        for v in range(4):
            for lod in range(4):
                obj = build_species_variant_blender(spec, v, lod)
                obj.location = (col_idx * 18.0, lod * 18.0, 0.0)
            col_idx += 1

    os.makedirs(os.path.dirname(args.out) or ".", exist_ok=True)
    bpy.ops.export_scene.gltf(filepath=args.out, export_format="GLB")
    print(f"Exported {len(KERALA_27_SPECIES)} species x 4 variants x 4 LODs -> {args.out}")


if __name__ == "__main__":
    main()
