"""Generate palakkad_relief.bin (GHT1 DEM terrain, rivers, bridges, trees) and palakkad_sites.csv (towns & villages)."""

import json
import math
import struct
import numpy as np
from scipy.spatial import Delaunay, cKDTree
from scipy.interpolate import LinearNDInterpolator
from geo import (
    ASSETS, CORRIDOR_SCALE, PROJECT, RAW,
    SHORANUR_ANCHOR_XZ, SHORANUR_ANCHOR_Y,
    chain, sample_dem_utm,
)


def to_game_xz(lonlat: np.ndarray, shor_utm: np.ndarray) -> np.ndarray:
    ux, uy = PROJECT.transform(lonlat[:, 0], lonlat[:, 1])
    utm = np.stack([ux, uy], axis=1)
    return SHORANUR_ANCHOR_XZ + (utm - shor_utm) * CORRIDOR_SCALE


def to_utm(game_xz: np.ndarray, shor_utm: np.ndarray) -> np.ndarray:
    return shor_utm + (game_xz - SHORANUR_ANCHOR_XZ) / CORRIDOR_SCALE


def main():
    prof = np.load(RAW / "profile.npz")
    shor_utm = prof["shor_utm"]
    shor_dem = float(prof["shor_dem"][0])
    routes_data = json.loads((RAW / "routes.json").read_text(encoding="utf8"))
    anchors = routes_data["anchors"]
    rivers_raw = routes_data["rivers"]

    corridors = {
        "so": prof["so"],
        "op": prof["op"],
        "pt": prof["pt"],
        "wt": prof["wt"],
        "to": prof["to"],
        "tp": prof["tp"],
    }

    # Gather all road points (corridors + terminal spurs) for clearance & depression
    roads_json = json.loads((ASSETS / "thrissur_osm_roads.json").read_text(encoding="utf8"))
    all_road_pts = []
    for r in roads_json["palakkadRoads"]:
        arr = np.array(r["xyz"], dtype=np.float64)
        # Densify to 3m spacing for accurate distance checks
        d = chain(arr[:, [0, 2]])
        u = np.linspace(0.0, d[-1], max(4, int(d[-1] / 3.0) + 1))
        dense = np.stack([np.interp(u, d, arr[:, c]) for c in range(3)], axis=1)
        all_road_pts.append(dense)
    all_road_pts = np.vstack(all_road_pts)
    road_xz = all_road_pts[:, [0, 2]]
    road_y = all_road_pts[:, 1]
    road_tree = cKDTree(road_xz)

    # Junction points (keep clear of buildings & trees)
    junction_pts = np.array([
        corridors["so"][0, [0, 2]],     # Shoranur connection
        corridors["wt"][0, [0, 2]],     # Wadakkanchery connection
        corridors["so"][-1, [0, 2]],    # Ottapalam East / Mayannur Jn
        corridors["wt"][-1, [0, 2]],    # Thiruvilwamala Jn
        corridors["op"][-1, [0, 2]],    # Palakkad West Jn
        corridors["pt"][-1, [0, 2]],    # Palakkad Town end
    ], dtype=np.float64)
    junc_tree = cKDTree(junction_pts)

    # New Palakkad bus stand apron bounds
    terms = json.loads((ASSETS / "terminals.json").read_text(encoding="utf8"))["terminals"]
    palakkad_stands = [t for t in terms if t["id"] in ("ottapalam_bus_stand", "thiruvilwamala_bus_stand", "palakkad_bus_stand")]
    stand_bounds = [(t["apronBounds"], t["entryPoint"]["y"]) for t in palakkad_stands]

    # Project river polylines into game XZ for Bharathapuzha / Gayathripuzha / Kalpathipuzha sculpting
    river_pts_list = []
    for rw in rivers_raw:
        ll = np.array(rw["coords"], dtype=np.float64)
        if len(ll) < 2:
            continue
        gz = to_game_xz(ll, shor_utm)
        d = chain(gz)
        if d[-1] < 2.0:
            continue
        u = np.linspace(0.0, d[-1], max(3, int(d[-1] / 8.0) + 1))
        river_pts_list.append(np.stack([np.interp(u, d, gz[:, 0]), np.interp(u, d, gz[:, 1])], axis=1))
    river_pts = np.vstack(river_pts_list) if river_pts_list else np.zeros((1, 2))
    river_tree = cKDTree(river_pts)
    print(f"River sample points: {len(river_pts)}")

    # 1. Build corridor terrain sample grid (fast, clean Delaunay within 175m of Palakkad roads)
    # Use a uniform 28m grid filtered to points within 185m of any Palakkad road + closer 12m road-shoulder samples
    min_x, max_x = road_xz[:, 0].min() - 190.0, road_xz[:, 0].max() + 190.0
    min_z, max_z = road_xz[:, 1].min() - 190.0, road_xz[:, 1].max() + 190.0

    gx = np.arange(min_x, max_x + 1.0, 28.0)
    gz = np.arange(min_z, max_z + 1.0, 28.0)
    XX, ZZ = np.meshgrid(gx, gz)
    grid_pts = np.stack([XX.ravel(), ZZ.ravel()], axis=1)
    d_grid, _ = road_tree.query(grid_pts)
    # Keep grid points within 185m of Palakkad roads and clear of existing Thrissur-Shoranur road west of X=115
    keep_grid = (d_grid <= 185.0) & (d_grid >= 10.5) & (grid_pts[:, 0] >= 108.0)
    terrain_pts = [grid_pts[keep_grid]]

    # Add shoulder-hugging rings along every corridor at +/- 9.5m and +/- 24m (step 18m)
    for key, arr in corridors.items():
        xy = arr[:, [0, 2]]
        d = chain(xy)
        u = np.arange(0.0, d[-1], 18.0)
        p = np.stack([np.interp(u, d, xy[:, 0]), np.interp(u, d, xy[:, 1])], axis=1)
        tang = np.gradient(p, axis=0)
        nrm = np.linalg.norm(tang, axis=1, keepdims=True)
        tang = tang / np.maximum(nrm, 1e-6)
        right = np.stack([tang[:, 1], -tang[:, 0]], axis=1)
        for off in (-24.0, -9.5, 9.5, 24.0):
            pts_off = p + off * right
            # Keep east of existing Shoranur highway
            pts_off = pts_off[pts_off[:, 0] >= 108.0]
            if len(pts_off):
                terrain_pts.append(pts_off)

    mesh_xz = np.vstack(terrain_pts)
    # Deduplicate points closer than 5.5m using rounding hash
    keys = np.round(mesh_xz / 5.5).astype(np.int64)
    _, uniq_idx = np.unique(keys, axis=0, return_index=True)
    mesh_xz = mesh_xz[np.sort(uniq_idx)]
    print(f"Terrain mesh vertices: {len(mesh_xz)}")

    # Compute DEM elevation for every terrain vertex
    utm_mesh = to_utm(mesh_xz, shor_utm)
    dem_mesh = sample_dem_utm(utm_mesh)
    h = SHORANUR_ANCHOR_Y + np.maximum(0.0, (dem_mesh - shor_dem) * 0.32)

    # Blend terrain height smoothly toward road elevation near roads, keeping terrain safely below road surface
    d_road, idx_road = road_tree.query(mesh_xz)
    near_y = road_y[idx_road]
    # Road-adjacent blend: within 14m, hug road_y - 0.28m (unless road is an elevated bridge > dem + 3.0m)
    is_bridge_near = (near_y - h) > 3.2
    w_road = np.clip(1.0 - (d_road - 8.0) / 28.0, 0.0, 1.0)
    w_road = w_road * w_road * (3.0 - 2.0 * w_road)
    w_road = np.where(is_bridge_near, 0.0, w_road)
    h = (1.0 - w_road) * h + w_road * (near_y - 0.24)
    # Strict guard: never let terrain poke above road surface within 13m of any non-bridge road
    h = np.where((d_road < 13.0) & (~is_bridge_near), np.minimum(h, near_y - 0.18), h)

    # Sculpt Bharathapuzha / Gayathripuzha / Kalpathipuzha river beds & sandbars
    d_riv, _ = river_tree.query(mesh_xz)
    is_water = d_riv < 18.0
    is_sand = (d_riv >= 18.0) & (d_riv < 32.0)
    # Depress river water smoothly below local bank level
    riv_dep = np.clip(1.0 - d_riv / 34.0, 0.0, 1.0)
    riv_dep = riv_dep * riv_dep * (3.0 - 2.0 * riv_dep)
    h = h - 3.6 * riv_dep

    # Flatten bus stand apron pads slightly below stand Y
    for b, sy in stand_bounds:
        in_pad = (
            (mesh_xz[:, 0] >= b["minX"] - 18.0) & (mesh_xz[:, 0] <= b["maxX"] + 18.0) &
            (mesh_xz[:, 1] >= b["minZ"] - 18.0) & (mesh_xz[:, 1] <= b["maxZ"] + 18.0)
        )
        h = np.where(in_pad, sy - 0.14, h)
        is_water = np.where(in_pad, False, is_water)
        is_sand = np.where(in_pad, False, is_sand)

    # Triangulate and filter overly long triangles (> 85m)
    tri = Delaunay(mesh_xz)
    simplices = tri.simplices
    p0 = mesh_xz[simplices[:, 0]]
    p1 = mesh_xz[simplices[:, 1]]
    p2 = mesh_xz[simplices[:, 2]]
    e0 = np.linalg.norm(p1 - p0, axis=1)
    e1 = np.linalg.norm(p2 - p1, axis=1)
    e2 = np.linalg.norm(p0 - p2, axis=1)
    max_edge = np.maximum(e0, np.maximum(e1, e2))
    # Also drop triangles whose centroid is > 185m from any road
    cent = (p0 + p1 + p2) / 3.0
    d_cent, _ = road_tree.query(cent)
    keep_tri = (max_edge <= 85.0) & (d_cent <= 185.0)
    faces = simplices[keep_tri]
    verts_3d = np.stack([mesh_xz[:, 0], h, mesh_xz[:, 1]], axis=1)
    print(f"Terrain triangles: {len(faces)}")

    # Build extra faces: concrete bridge girders, soffits & piers wherever road is >= 2.8m above local ground
    interp_h = LinearNDInterpolator(mesh_xz, h)
    extra_faces = []

    def add_quad(a, b, c, d, col):
        extra_faces.append((a, b, c, col))
        extra_faces.append((a, c, d, col))

    for key, arr in corridors.items():
        xy = arr[:, [0, 2]]
        ry = arr[:, 1]
        m = chain(xy)
        gh = interp_h(xy)
        gh = np.where(np.isfinite(gh), gh, SHORANUR_ANCHOR_Y)
        elev = ry - gh
        tang = np.gradient(xy, axis=0)
        tang /= np.maximum(np.linalg.norm(tang, axis=1, keepdims=True), 1e-6)
        right = np.stack([tang[:, 1], -tang[:, 0]], axis=1)

        # Find contiguous elevated bridge spans (elev > 2.6m)
        in_br = elev > 2.6
        idx = 0
        while idx < len(in_br):
            if not in_br[idx]:
                idx += 1
                continue
            j = idx
            while j < len(in_br) and in_br[j]:
                j += 1
            if m[j - 1] - m[idx] >= 20.0:
                s0, s1 = m[idx], m[j - 1]

                def sec(st, half, below):
                    k = int(np.clip(np.searchsorted(m, st), 0, len(m) - 1))
                    q = xy[k] + half * right[k]
                    return np.array([q[0], ry[k] - below, q[1]], dtype=np.float64)

                # Bridge fascia girders & soffit
                for st in np.arange(s0, s1, 8.0):
                    st2 = min(s1, st + 8.0)
                    for side in (-1.0, 1.0):
                        hw = 5.65 * side
                        add_quad(sec(st, hw, 0.08), sec(st2, hw, 0.08), sec(st2, hw, 0.95), sec(st, hw, 0.95), 0x69675F)
                    add_quad(sec(st, -5.65, 0.95), sec(st, 5.65, 0.95), sec(st2, 5.65, 0.95), sec(st2, -5.65, 0.95), 0x4A4941)
                # Bridge piers every 22m
                for st in np.arange(s0 + 11.0, s1 - 5.0, 22.0):
                    for w_pier, top, bot in [(5.2, 0.92, 1.60), (3.2, 1.58, 9.5)]:
                        edges = [(st - 1.0, -w_pier), (st + 1.0, -w_pier), (st + 1.0, w_pier), (st - 1.0, w_pier)]
                        for u0, u1 in zip(edges, edges[1:] + edges[:1]):
                            add_quad(sec(*u0, top), sec(*u1, top), sec(*u1, bot), sec(*u0, bot), 0x757168)
            idx = j

    print(f"Bridge structural faces: {len(extra_faces)}")

    # 2. Generate Palakkad towns & rural villages (palakkad_sites.csv)
    rng = np.random.default_rng(76543)
    special = {
        "mall": (16.0, 11.0),
        "cinema_theatre": (11.0, 14.0),
        "food_court": (12.0, 9.0),
    }
    shops = [
        "shop_bakery_2f", "shop_spices_2f", "shop_pharmacy_2f", "shop_arcade_3f",
        "shop_textiles_4f", "shop_hotel_3f", "shop_teashop_2f", "shop_old_grocery_1f",
        "shop_gulf_arcade_3f", "shop_supermarket_3f", "shop_old_tea_1f", "shop_books_3f",
    ]
    urban_shops = [
        "shop_arcade_3f", "shop_textiles_4f", "shop_hotel_3f", "shop_gulf_arcade_3f",
        "shop_supermarket_3f", "shop_pharmacy_2f", "shop_bakery_2f", "shop_books_3f",
    ]
    homes = [
        "homestead_v0", "homestead_v1", "homestead_v2", "homestead_v3",
        "gulf_house_v0", "gulf_house_v1",
    ]

    # Town anchor centers in game XZ with radius (m) and density tier
    def anchor_xz(name):
        a = anchors[name]
        return to_game_xz(np.array([[a[1], a[2]]]), shor_utm)[0]

    town_zones = [
        ("palakkad", anchor_xz("palakkad"), 420.0, "city"),
        ("ottapalam", anchor_xz("ottapalam"), 340.0, "town"),
        ("thiruvilwamala", anchor_xz("thiruvilwamala"), 280.0, "town"),
        ("chelakkara", anchor_xz("chelakkara"), 250.0, "town"),
        ("pazhayannur", anchor_xz("pazhayannur"), 180.0, "village"),
        ("kuthampully", anchor_xz("kuthampully"), 160.0, "village"),
        ("kottayi", anchor_xz("kottayi"), 180.0, "village"),
        ("kuthanur", anchor_xz("kuthanur"), 160.0, "village"),
    ]

    taken = []
    sites_rows = []

    def in_stand_bounds(pts_2d, margin=6.5):
        for b, _ in stand_bounds:
            if np.any(
                (pts_2d[:, 0] >= b["minX"] - margin) & (pts_2d[:, 0] <= b["maxX"] + margin) &
                (pts_2d[:, 1] >= b["minZ"] - margin) & (pts_2d[:, 1] <= b["maxZ"] + margin)
            ):
                return True
        return False

    def try_place(model, center, outward, district):
        hw, hd = special.get(model, (7.8, 8.8))
        across = np.array([outward[1], -outward[0]])
        # Keep east of existing Shoranur highway
        if center[0] < 135.0:
            return False
        # Check junction clearance
        dj, _ = junc_tree.query(center)
        if dj < 26.0:
            return False
        # Check river clearance
        driv, _ = river_tree.query(center)
        if driv < 32.0:
            return False
        # Check footprint corners against roads & bus stands
        sample = np.array([
            center + u * hw * across + v * hd * outward
            for u in (-1.0, 0.0, 1.0)
            for v in (-1.0, 0.0, 1.0)
        ])
        if in_stand_bounds(sample, margin=7.0):
            return False
        dr, idx_r = road_tree.query(sample)
        if dr.min() < 7.8:
            return False
        # Ground height check
        gh = interp_h(sample)
        if not np.all(np.isfinite(gh)):
            return False
        if np.ptp(gh) > 2.4:
            return False
        # Don't place beside high bridge decks
        base_y = float(np.median(gh))
        if abs(base_y - float(road_y[idx_r[4]])) > 2.4:
            return False
        # Separating axis OBB overlap check against already placed buildings
        for other, axis, normal, w, d in taken:
            delta = other - center
            if delta @ delta > 2400.0:
                continue
            if all(
                abs(delta @ a) < hw * abs(across @ a) + hd * abs(outward @ a) + w * abs(axis @ a) + d * abs(normal @ a) + 1.6
                for a in (across, outward, axis, normal)
            ):
                return False
        taken.append((center.copy(), across, outward, hw, hd))
        # Building faces toward the road (-outward)
        face = -outward
        yaw = math.atan2(face[0], -face[1])
        sites_rows.append((district, "bldg_" + model, center[0], center[1], base_y - 0.12, yaw))
        return True

    # Place Palakkad landmark commercial cluster (mall, food_court, cinema_theatre) near Palakkad stand
    pkd_stand = [t for t in palakkad_stands if t["id"] == "palakkad_bus_stand"][0]
    pkd_cx = pkd_stand["center"]["x"]
    pkd_cz = pkd_stand["center"]["z"]
    for dx_l, model in [(-42.0, "mall"), (0.0, "food_court"), (42.0, "cinema_theatre")]:
        c_pt = np.array([pkd_cx + dx_l, pkd_cz - 88.0], dtype=np.float64)
        try_place(model, c_pt, np.array([0.0, -1.0]), "palakkad")

    # Walk all 6 corridors and populate towns & rural villages
    for key, arr in corridors.items():
        xy = arr[:, [0, 2]]
        d = chain(xy)
        tang = np.gradient(xy, axis=0)
        tang /= np.maximum(np.linalg.norm(tang, axis=1, keepdims=True), 1e-6)
        right = np.stack([tang[:, 1], -tang[:, 0]], axis=1)

        s_pos = 45.0
        while s_pos < d[-1] - 45.0:
            idx = int(np.clip(np.searchsorted(d, s_pos), 0, len(xy) - 1))
            pt = xy[idx]
            rt = right[idx]

            # Determine settlement tier
            tier = "rural"
            dist_name = "rural"
            for zname, zc, zrad, ztier in town_zones:
                if np.linalg.norm(pt - zc) <= zrad:
                    tier = ztier
                    dist_name = zname
                    break

            if tier == "city":
                step = 20.0
                for side in (-1.0, 1.0):
                    outward = rt * side
                    model = urban_shops[int(rng.integers(0, len(urban_shops)))]
                    try_place(model, pt + outward * 18.5, outward, dist_name)
            elif tier == "town":
                step = 25.0
                for side in (-1.0, 1.0):
                    if rng.random() < 0.85:
                        outward = rt * side
                        model = shops[int(rng.integers(0, len(shops)))]
                        try_place(model, pt + outward * 19.0, outward, dist_name)
            elif tier == "village":
                step = 38.0
                for side in (-1.0, 1.0):
                    if rng.random() < 0.65:
                        outward = rt * side
                        pool = shops if rng.random() < 0.45 else homes
                        model = pool[int(rng.integers(0, len(pool)))]
                        try_place(model, pt + outward * 21.0, outward, dist_name)
            else:
                # Rural Kerala corridor: occasional homestead / roadside tea shop with open palm & paddy views
                step = 78.0
                if rng.random() < 0.50:
                    side = -1.0 if rng.random() < 0.5 else 1.0
                    outward = rt * side
                    model = homes[int(rng.integers(0, len(homes)))] if rng.random() < 0.8 else "shop_old_tea_1f"
                    try_place(model, pt + outward * 23.0, outward, "palakkad_rural")
            s_pos += step

    print(f"Placed {len(sites_rows)} Palakkad buildings across towns & villages")
    bldg_centers = np.array([[r[2], r[3]] for r in sites_rows], dtype=np.float64) if sites_rows else np.zeros((1, 2))
    bldg_tree = cKDTree(bldg_centers)

    # 3. Plant Kerala corridor trees (strictly clear of roads, junctions, rivers, bus stands, and buildings)
    trees = []
    # Sample candidate tree positions along corridor shoulders (14m..135m from road)
    n_cand = 16000
    cand_x = rng.uniform(max(130.0, min_x + 20.0), max_x - 20.0, size=n_cand)
    cand_z = rng.uniform(min_z + 20.0, max_z - 20.0, size=n_cand)
    cand = np.stack([cand_x, cand_z], axis=1)
    d_r, _ = road_tree.query(cand)
    d_j, _ = junc_tree.query(cand)
    d_riv, _ = river_tree.query(cand)
    d_b, _ = bldg_tree.query(cand)
    ok = (d_r >= 13.5) & (d_r <= 145.0) & (d_j >= 22.0) & (d_riv >= 22.0) & (d_b >= 13.5)
    cand = cand[ok]
    # Filter bus stand aprons
    if len(cand):
        stand_mask = np.zeros(len(cand), dtype=bool)
        for b, _ in stand_bounds:
            stand_mask |= (
                (cand[:, 0] >= b["minX"] - 8.0) & (cand[:, 0] <= b["maxX"] + 8.0) &
                (cand[:, 1] >= b["minZ"] - 8.0) & (cand[:, 1] <= b["maxZ"] + 8.0)
            )
        cand = cand[~stand_mask]
    # Sample ground height & thin to >= 9.5m spacing so trees look lush without clumping
    ch = interp_h(cand)
    valid_h = np.isfinite(ch)
    cand = cand[valid_h]
    ch = ch[valid_h]
    tree_grid = {}
    for pt, ty in zip(cand, ch):
        cell = (int(pt[0] // 10), int(pt[1] // 10))
        if cell in tree_grid:
            continue
        tree_grid[cell] = True
        trees.append((pt[0], ty, pt[1]))
        if len(trees) >= 4800:
            break
    trees_arr = np.array(trees, dtype=np.float32)
    print(f"Planted {len(trees_arr)} Palakkad corridor trees")

    # Write palakkad_relief.bin (GHT1 format)
    out_bin = ASSETS / "palakkad_relief.bin"
    with out_bin.open("wb") as out:
        out.write(struct.pack("<4sII", b"GHT1", len(trees_arr), len(faces) + len(extra_faces)))
        trees_arr.astype("<f4").tofile(out)
        for f in faces:
            if is_water[f].all():
                col = 0x496C60
            elif is_sand[f].any():
                col = 0xC8B28E
            elif np.mean(h[f]) < 4.5:
                col = 0x657442  # Lush Palakkad paddy / coconut lowland
            elif np.ptp(h[f]) < 12.0:
                col = 0x445535
            else:
                col = 0x585944
            a, b, c = verts_3d[f[0]], verts_3d[f[1]], verts_3d[f[2]]
            out.write(struct.pack("<9fI", *a, *b, *c, col))
        for a, b, c, col in extra_faces:
            out.write(struct.pack("<9fI", *a, *b, *c, col))
    print(f"Wrote {out_bin} ({out_bin.stat().st_size / 1024:.1f} KiB)")

    # Write palakkad_sites.csv
    out_csv = ASSETS / "palakkad_sites.csv"
    with out_csv.open("w", encoding="utf8") as f:
        for dist, bid, x, z, y, yaw in sites_rows:
            f.write(f"{dist},{bid},{x:.3f},{z:.3f},{y:.3f},{yaw:.7f}\n")
    print(f"Wrote {out_csv} ({len(sites_rows)} rows)")


if __name__ == "__main__":
    main()
