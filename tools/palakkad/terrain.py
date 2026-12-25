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
        "kp": prof["kp"],
    }

    # Gather all road points (corridors + terminal spurs) for clearance & depression
    roads_json = json.loads((ASSETS / "thrissur_osm_roads.json").read_text(encoding="utf8"))
    all_road_pts = []
    kp_road_pts = []
    for r in roads_json["palakkadRoads"]:
        arr = np.array(r["xyz"], dtype=np.float64)
        # Densify to 3m spacing for accurate distance checks
        d = chain(arr[:, [0, 2]])
        u = np.linspace(0.0, d[-1], max(4, int(d[-1] / 3.0) + 1))
        dense = np.stack([np.interp(u, d, arr[:, c]) for c in range(3)], axis=1)
        all_road_pts.append(dense)
        if r["id"] == "ROAD_PALAKKAD_KUTHIRAN_PALAKKAD":
            kp_road_pts.append(dense)
    all_road_pts = np.vstack(all_road_pts)
    road_xz = all_road_pts[:, [0, 2]]
    road_y = all_road_pts[:, 1]
    road_tree = cKDTree(road_xz)
    kp_tree = cKDTree(np.vstack(kp_road_pts)[:, [0, 2]]) if kp_road_pts else None

    # Junction points (keep clear of buildings & trees)
    junction_pts = np.array([
        corridors["so"][0, [0, 2]],     # Shoranur connection
        corridors["wt"][0, [0, 2]],     # Wadakkanchery connection
        corridors["kp"][0, [0, 2]],     # Kuthiran east NH 544 connection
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
    keep_grid = (d_grid <= 185.0) & (d_grid >= 10.5) & (grid_pts[:, 0] >= 108.0) & ~((grid_pts[:, 0] < 3660.0) & (grid_pts[:, 1] < 1400.0))
    terrain_pts = [grid_pts[keep_grid]]

    # Add tighter shoulder-hugging rings along every corridor so terrain tracks road grades flush
    for key, arr in corridors.items():
        xy = arr[:, [0, 2]]
        d = chain(xy)
        u = np.arange(0.0, d[-1], 12.0)
        p = np.stack([np.interp(u, d, xy[:, 0]), np.interp(u, d, xy[:, 1])], axis=1)
        tang = np.gradient(p, axis=0)
        nrm = np.linalg.norm(tang, axis=1, keepdims=True)
        tang = tang / np.maximum(nrm, 1e-6)
        right = np.stack([tang[:, 1], -tang[:, 0]], axis=1)
        offsets = (-30.0, -21.0, 21.0, 30.0) if key == "kp" else (-15.5, -8.5, 8.5, 15.5)
        for off in offsets:
            pts_off = p + off * right
            # Keep east of existing Shoranur highway and Kuthiran east portal
            pts_off = pts_off[(pts_off[:, 0] >= 108.0) & ~((pts_off[:, 0] < 3660.0) & (pts_off[:, 1] < 1400.0))]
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
    # Road-adjacent blend: hug footpath/island skirt flush (road_y - 0.14m) outside non-bridge roads
    is_bridge_near = (near_y - h) > 3.0
    w_road = np.clip(1.0 - (d_road - 11.5) / 22.0, 0.0, 1.0)
    w_road = w_road * w_road * (3.0 - 2.0 * w_road)
    w_road = np.where(is_bridge_near, 0.0, w_road)
    h = (1.0 - w_road) * h + w_road * (near_y - 0.14)
    # Grade street frontage and forecourts out to the back of the shop plots.
    # Leave the major OSM bridge spans open to the river below.
    decks = []
    for (key, arr), seg in zip(corridors.items(), routes_data["segments"].values()):
        ll = np.array(seg["path"])[:, 1:]
        raw = to_game_xz(ll, shor_utm)
        for i, j, _, _ in seg["bridges"]:
            if np.linalg.norm(raw[i]-raw[j]) > 5.:
                decks.extend(np.linspace(raw[i], raw[j], 14))
    d_deck, _ = cKDTree(decks).query(mesh_xz)
    pad = np.clip((58. - d_road) / 22., 0., 1.) * np.clip((d_deck-18.)/16., 0., 1.)
    h += pad * (near_y - .16 - h)
    # Flatten the block opposite Palakkad stand, where roof returns in the
    # surface model otherwise form a steep ridge through the shops.
    town = corridors["pt"][-1]
    block = np.maximum(abs(mesh_xz[:,0] - (town[0]-83.)) - 87.,
                       abs(mesh_xz[:,1] - town[2]) - 68.)
    urban = np.clip(1. - block / 35., 0., 1.)
    h += urban * (town[1] - .30 - h)
    # Strict guard: never let terrain poke above road surface within carriageway+shoulders
    min_road_guard = np.where((kp_tree.query(mesh_xz)[0] < 24.0) if kp_tree is not None else False, 24.0, 13.0)
    h = np.where((d_road < min_road_guard) & (~is_bridge_near), np.minimum(h, near_y - 0.18), h)

    # Sculpt Bharathapuzha / Gayathripuzha / Kalpathipuzha river beds & sandbars
    d_riv, _ = river_tree.query(mesh_xz)
    is_water = d_riv < 18.0
    is_sand = (d_riv >= 18.0) & (d_riv < 32.0)
    # Depress river water smoothly below local bank level
    riv_dep = np.clip(1.0 - d_riv / 34.0, 0.0, 1.0)
    riv_dep = riv_dep * riv_dep * (3.0 - 2.0 * riv_dep)
    h = h - 3.6 * riv_dep
    # Keep water and trees above the renderer's lowland base plane.
    h = np.maximum(-0.055, h)
    h = np.where(is_water, np.minimum(h, 0.12), h)

    # Smoothly taper outer terrain skirt vertices down to the lowland plane (-0.14m)
    # so hillside edges blend invisibly into the world horizon with zero floating overhang.
    skirt = np.clip((d_road - 92.0) / 88.0, 0.0, 1.0)
    skirt = skirt * skirt * (3.0 - 2.0 * skirt)
    h = (1.0 - skirt) * h + skirt * (-0.14)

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
    # Constrain the interpolated triangles under the road and both paved verges.
    # The mesh is coarser than the centreline. Vertex clearance alone misses crests.
    for r in roads_json["palakkadRoads"]:
        arr = np.array(r["xyz"])
        xy = arr[:, [0, 2]]
        m = chain(xy)
        u = np.linspace(0., m[-1], int(m[-1])+1)
        center = np.column_stack([np.interp(u, m, v) for v in xy.T])
        normal = np.gradient(center, axis=0)[:, ::-1] * [1., -1.]
        normal /= np.maximum(1e-6, np.linalg.norm(normal, axis=1, keepdims=True))
        span = 26 if r["id"] == "ROAD_PALAKKAD_KUTHIRAN_PALAKKAD" else 14
        q = (center[:, None, :] + normal[:, None, :] * np.arange(-span, span+1)[None,:,None]).reshape(-1,2)
        k = tri.find_simplex(q)
        valid = k >= 0
        limit = np.repeat(np.interp(u, m, arr[:,1]) - .30, 2*span+1)[valid]
        k = k[valid]
        weights = np.einsum("ijk,ik->ij", tri.transform[k,:2], q[valid]-tri.transform[k,2])
        weights = np.column_stack([weights, 1 - weights.sum(axis=1)])
        corners = simplices[k]
        excess = (h[corners] * weights).sum(axis=1) - limit
        correction = np.zeros_like(h)
        np.maximum.at(correction, corners, excess[:,None])
        h -= correction
    verts_3d = np.stack([mesh_xz[:, 0], h, mesh_xz[:, 1]], axis=1)
    print(f"Terrain triangles: {len(faces)}")

    # Build extra faces: concrete bridge girders, soffits & piers wherever road is >= 2.8m above local ground
    interp_h = LinearNDInterpolator(tri, h)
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

        # Find contiguous elevated bridge spans (elev > 2.6m), stopping cleanly BEFORE any T-junction
        # or crossing road so concrete parapets/girders NEVER cut across a junction carriageway!
        d_j_br, _ = junc_tree.query(xy)
        other_pts = [arr2[:, [0, 2]] for k2, arr2 in corridors.items() if k2 != key]
        other_tree = cKDTree(np.vstack(other_pts)) if other_pts else None
        d_other_br = other_tree.query(xy)[0] if other_tree is not None else np.full(len(xy), 999.0)
        d_riv_br, _ = river_tree.query(xy)
        in_br = (elev > 2.6) & (d_j_br > 34.0) & (d_other_br > 22.0) & (d_riv_br < 65.0)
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
                    q = [np.interp(st, m, line) for line in (xy + half * right).T]
                    return np.array([q[0], np.interp(st, m, ry) - below, q[1]])

                hw_edge = 23.4 if key == "kp" else 12.2
                # Bridge fascia girders, soffit, outer parapet walls & top cap rails
                for st in np.arange(s0, s1, 8.0):
                    st2 = min(s1, st + 8.0)
                    for side in (-1.0, 1.0):
                        hw = hw_edge * side
                        hw_in = (hw_edge - 0.42) * side
                        # Concrete girder fascia below deck
                        add_quad(sec(st, hw, 0.04), sec(st2, hw, 0.04), sec(st2, hw, 1.05), sec(st, hw, 1.05), 0x78756C)
                        # Outer concrete parapet wall (above deck, clear of carriageway & grey island)
                        add_quad(sec(st, hw, -0.96), sec(st2, hw, -0.96), sec(st2, hw, 0.04), sec(st, hw, 0.04), 0x8C897F)
                        # Inner parapet face
                        add_quad(sec(st2, hw_in, -0.96), sec(st, hw_in, -0.96), sec(st, hw_in, 0.04), sec(st2, hw_in, 0.04), 0x828078)
                        # Parapet coping cap rail
                        add_quad(sec(st, hw_in, -0.98), sec(st, hw, -0.98), sec(st2, hw, -0.98), sec(st2, hw_in, -0.98), 0x67655E)
                    add_quad(sec(st, -hw_edge, 1.05), sec(st, hw_edge, 1.05), sec(st2, hw_edge, 1.05), sec(st2, -hw_edge, 1.05), 0x4C4A43)
                # Flared concrete end abutments seating the bridge solidly into both banks
                for ab_s in (s0, s1):
                    for side in (-1.0, 1.0):
                        a0 = max(s0 - 3.5, ab_s - 2.0)
                        a1 = min(s1 + 3.5, ab_s + 2.0)
                        hw = (hw_edge + 0.35) * side
                        add_quad(sec(a0, hw, 0.04), sec(a1, hw, 0.04), sec(a1, hw, 9.0), sec(a0, hw, 9.0), 0x6F6C63)
                # Concrete pier caps & twin columns every 22m
                for st in np.arange(s0 + 11.0, s1 - 5.0, 22.0):
                    cap_hw = hw_edge - 1.2
                    for w_pier, top, bot in [(cap_hw, 1.02, 1.72)]:
                        edges = [(st - 1.15, -w_pier), (st + 1.15, -w_pier), (st + 1.15, w_pier), (st - 1.15, w_pier)]
                        for u0, u1 in zip(edges, edges[1:] + edges[:1]):
                            add_quad(sec(*u0, top), sec(*u1, top), sec(*u1, bot), sec(*u0, bot), 0x76736A)
                    col_offs = (-9.0, 0.0, 9.0) if key == "kp" else (-4.5, 4.5)
                    for coff in col_offs:
                        edges = [(st - 0.85, coff - 0.9), (st + 0.85, coff - 0.9), (st + 0.85, coff + 0.9), (st - 0.85, coff + 0.9)]
                        for u0, u1 in zip(edges, edges[1:] + edges[:1]):
                            add_quad(sec(*u0, 1.70), sec(*u1, 1.70), sec(*u1, 10.5), sec(*u0, 10.5), 0x6E6A60)
            idx = j

    # Smooth continuous ribbon river mesh (replaces jagged Delaunay water triangles!)
    bridge_pts = np.vstack([
        arr[:, [0, 2]] for arr in corridors.values()
    ])
    for rw in rivers_raw:
        if rw.get("waterway") != "river":
            continue
        ll = np.array(rw["coords"], dtype=np.float64)
        if len(ll) < 2:
            continue
        gz = to_game_xz(ll, shor_utm)
        d_len = chain(gz)
        if d_len[-1] < 12.0:
            continue
        u = np.linspace(0.0, d_len[-1], max(3, int(d_len[-1] / 10.0) + 1))
        rp = np.stack([np.interp(u, d_len, gz[:, 0]), np.interp(u, d_len, gz[:, 1])], axis=1)
        dr, ir = road_tree.query(rp)
        keep = (dr <= 210.0) & (rp[:, 0] >= 120.0)
        k = 0
        while k < len(keep):
            if not keep[k]:
                k += 1
                continue
            k2 = k
            while k2 < len(keep) and keep[k2]:
                k2 += 1
            if k2 - k >= 3:
                seg_p = rp[k:k2]
                tang = np.gradient(seg_p, axis=0)
                tang /= np.maximum(np.linalg.norm(tang, axis=1, keepdims=True), 1e-6)
                nrm = np.stack([tang[:, 1], -tang[:, 0]], axis=1)
                near_ry = road_y[ir[k:k2]]
                # Place smooth water ribbon low in the carved river channel, always well beneath roads/bridges
                gh_r = interp_h(seg_p)
                gh_r = np.where(np.isfinite(gh_r), gh_r, 0.25)
                wy = np.clip(np.minimum(gh_r + 0.35, near_ry - 1.6), 0.04, 2.2)
                for a_i in range(len(seg_p) - 1):
                    p0, p1 = seg_p[a_i], seg_p[a_i + 1]
                    n0, n1 = nrm[a_i], nrm[a_i + 1]
                    y0, y1 = float(wy[a_i]), float(wy[a_i + 1])
                    # Center smooth water channel (26m wide)
                    add_quad(
                        np.array([p0[0] - 13.0 * n0[0], y0, p0[1] - 13.0 * n0[1]]),
                        np.array([p0[0] + 13.0 * n0[0], y0, p0[1] + 13.0 * n0[1]]),
                        np.array([p1[0] + 13.0 * n1[0], y1, p1[1] + 13.0 * n1[1]]),
                        np.array([p1[0] - 13.0 * n1[0], y1, p1[1] - 13.0 * n1[1]]),
                        0x2D5B66,
                    )
                    # Left & right subtle natural bank skirts tapering gently into grass
                    for side in (-1.0, 1.0):
                        w_in = 13.0 * side
                        w_out = 19.5 * side
                        add_quad(
                            np.array([p0[0] + w_in * n0[0], y0, p0[1] + w_in * n0[1]]),
                            np.array([p0[0] + w_out * n0[0], y0 + 0.45, p0[1] + w_out * n0[1]]),
                            np.array([p1[0] + w_out * n1[0], y1 + 0.45, p1[1] + w_out * n1[1]]),
                            np.array([p1[0] + w_in * n1[0], y1, p1[1] + w_in * n1[1]]),
                            0x646244,
                        )
            k = k2

    print(f"Bridge + river ribbon structural faces: {len(extra_faces)}")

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
        ("kondazhy", anchor_xz("kondazhy"), 160.0, "village"),
        ("lakkidi", anchor_xz("lakkidi"), 180.0, "village"),
        ("pathirippala", anchor_xz("pathirippala"), 210.0, "town"),
        ("pirayiri", anchor_xz("pirayiri"), 220.0, "town"),
        ("vadakkenchery", anchor_xz("vadakkenchery"), 240.0, "town"),
        ("alathur", anchor_xz("alathur"), 280.0, "town"),
        ("kuzhalmannam", anchor_xz("kuzhalmannam"), 220.0, "town"),
        ("kannadi", anchor_xz("kannadi"), 200.0, "village"),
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
        # Include the grey board strip, drain, platform, skirt and bend widening.
        if dr.min() < 14.6:
            return False
        # Extra clearance for the 33.5m 6-lane divided NH 544 carriageway + shoulders
        if kp_tree is not None and kp_tree.query(sample)[0].min() < 27.5:
            return False
        # Ground height check
        gh = interp_h(sample)
        if not np.all(np.isfinite(gh)):
            return False
        if np.ptp(gh) > 1.35:
            return False
        # Don't place beside high bridge decks
        base_y = float(np.percentile(gh, 15))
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
        c_pt = np.array([pkd_cx + dx_l, pkd_cz - 104.0], dtype=np.float64)
        try_place(model, c_pt, np.array([0.0, -1.0]), "palakkad")

    # Shops turn the corners at both public forecourts. Face their entrances
    # into the access streets, keeping the aperture and apron clear.
    for stand in palakkad_stands:
        if stand["town"] == "Thiruvilwamala":
            continue
        for side, gate in [(-1., "entryPoint"), (1., "exitPoint")]:
            q = stand[gate]
            for offset in (24., 44.):
                center = np.array([q["x"] + side * offset, q["z"] - 19.])
                try_place(urban_shops[int(offset/10)],center,np.array([side,0.]),stand["town"].lower())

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

            extra = 12.5 if key == "kp" else 0.0
            if tier == "city":
                step = 20.0
                for side in (-1.0, 1.0):
                    outward = rt * side
                    model = urban_shops[int(rng.integers(0, len(urban_shops)))]
                    try_place(model, pt + outward * (25.0 + extra), outward, dist_name)
            elif tier == "town":
                step = 21.5
                for side in (-1.0, 1.0):
                    if rng.random() < 0.94:
                        outward = rt * side
                        model = shops[int(rng.integers(0, len(shops)))]
                        try_place(model, pt + outward * (25.5 + extra), outward, dist_name)
            elif tier == "village":
                step = 38.0
                for side in (-1.0, 1.0):
                    if rng.random() < 0.65:
                        outward = rt * side
                        pool = shops if rng.random() < 0.45 else homes
                        model = pool[int(rng.integers(0, len(pool)))]
                        try_place(model, pt + outward * (26.0 + extra), outward, dist_name)
            else:
                # Rural Kerala corridor: occasional homestead / roadside tea shop with open palm & paddy views
                step = 62.0
                if rng.random() < 0.64:
                    side = -1.0 if rng.random() < 0.5 else 1.0
                    outward = rt * side
                    model = homes[int(rng.integers(0, len(homes)))] if rng.random() < 0.8 else "shop_old_tea_1f"
                    try_place(model, pt + outward * (29.0 + extra), outward, "palakkad_rural")
            s_pos += step

    print(f"Placed {len(sites_rows)} Palakkad buildings across towns & villages")
    bldg_centers = np.array([[r[2], r[3]] for r in sites_rows], dtype=np.float64) if sites_rows else np.zeros((1, 2))
    bldg_tree = cKDTree(bldg_centers)

    # 3. Plant Kerala corridor trees (strictly clear of roads, junctions, rivers, bus stands, and buildings)
    trees = []
    # Sample candidate tree positions along corridor shoulders (14m..135m from road)
    n_cand = 28500
    cand_x = rng.uniform(max(130.0, min_x + 20.0), max_x - 20.0, size=n_cand)
    cand_z = rng.uniform(min_z + 20.0, max_z - 20.0, size=n_cand)
    cand = np.stack([cand_x, cand_z], axis=1)
    d_r, _ = road_tree.query(cand)
    d_kp = kp_tree.query(cand)[0] if kp_tree is not None else np.full(len(cand), 999.0)
    d_j, _ = junc_tree.query(cand)
    d_riv, _ = river_tree.query(cand)
    d_b, _ = bldg_tree.query(cand)
    ok = (d_r >= 21.0) & (d_kp >= 30.0) & (d_r <= 145.0) & (d_j >= 22.0) & (d_riv >= 22.0) & (d_b >= 19.5)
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
        if any(np.linalg.norm(pt - tree_grid[c]) < 8.5
               for i in (-1, 0, 1) for j in (-1, 0, 1)
               if (c := (cell[0]+i,cell[1]+j)) in tree_grid):
            continue
        tree_grid[cell] = pt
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
            if np.mean(h[f]) < 4.5:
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
