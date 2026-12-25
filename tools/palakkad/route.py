"""Extract the 6 non-overlapping OSM road corridors for Palakkad Routes 1, 2, and 3 (NH 544 Kuthiran)."""

import csv
import json
import math
from pathlib import Path
import networkx as nx
import numpy as np
from geo import PROJECT, RAW, REPORTS, chain

DRIVEABLE = {
    "trunk", "trunk_link", "primary", "primary_link",
    "secondary", "secondary_link", "tertiary", "tertiary_link",
    "unclassified", "residential", "road",
}
SPEED_WEIGHT = {
    "trunk": 0.90, "trunk_link": 1.0,
    "primary": 0.95, "primary_link": 1.05,
    "secondary": 1.00, "secondary_link": 1.10,
    "tertiary": 1.15, "tertiary_link": 1.20,
    "unclassified": 1.45, "residential": 1.90, "road": 1.60,
}

def load_graph():
    nodes = {}
    ways = {}
    G = nx.Graph()
    river_ways = []
    with (RAW / "clip.jsonl").open("r", encoding="utf8") as f:
        for line in f:
            obj = json.loads(line)
            kind, oid, tags, payload = obj[0], obj[1], obj[2], obj[3]
            if kind == "n":
                nodes[oid] = (payload[0], payload[1], tags)
            elif kind == "w":
                coords = payload  # list of [node_id, lon, lat]
                if len(coords) < 2:
                    continue
                if tags.get("waterway") in ("river", "canal", "stream") or tags.get("natural") == "water":
                    river_ways.append({"id": oid, "tags": tags, "c": coords})
                hw = tags.get("highway")
                access = next((tags[key] for key in ("bus", "psv", "motor_vehicle", "motorcar", "vehicle", "access") if key in tags), "yes")
                if hw not in DRIVEABLE or access in {"private", "no", "agricultural", "forestry", "customers", "destination"}:
                    continue
                ways[oid] = {"tags": tags, "hw": hw, "bridge": tags.get("bridge") == "yes"}
                wfac = SPEED_WEIGHT.get(hw, 1.5)
                for (n1, lon1, lat1), (n2, lon2, lat2) in zip(coords, coords[1:]):
                    if n1 not in nodes:
                        nodes[n1] = (lon1, lat1, {})
                    if n2 not in nodes:
                        nodes[n2] = (lon2, lat2, {})
                    dx = (lon2 - lon1) * 111320.0 * math.cos(math.radians(0.5 * (lat1 + lat2)))
                    dy = (lat2 - lat1) * 110540.0
                    dist = math.hypot(dx, dy)
                    G.add_edge(n1, n2, dist=dist, weight=dist * wfac, way=oid, hw=hw, bridge=tags.get("bridge") == "yes")
    return G, nodes, ways, river_ways


def nearest_graph_node(G, nodes, target_lat, target_lon, allowed_hw=None):
    best_n = None
    best_d = 1e18
    for n in G.nodes():
        lon, lat, _ = nodes[n]
        if allowed_hw is not None:
            if not any(G[n][nbr]["hw"] in allowed_hw for nbr in G.neighbors(n)):
                continue
        d = ((lat - target_lat) * 110540.0) ** 2 + ((lon - target_lon) * 109350.0) ** 2
        if d < best_d:
            best_d = d
            best_n = n
    return best_n, math.sqrt(best_d)


def route_via(G, node_seq):
    full = []
    for a, b in zip(node_seq, node_seq[1:]):
        seg = nx.shortest_path(G, a, b, weight="weight")
        if full:
            full.extend(seg[1:])
        else:
            full.extend(seg)
    return full


def extract_segment(G, nodes, ways, path_nodes):
    coords = [[int(n), nodes[n][0], nodes[n][1]] for n in path_nodes]
    edges = []
    bridges = []
    total_m = 0.0
    for i, (a, b) in enumerate(zip(path_nodes, path_nodes[1:])):
        ed = G[a][b]
        edges.append(int(ed["way"]))
        if ed["bridge"]:
            bridges.append([i, i + 1, int(ed["way"]), ways[ed["way"]]["tags"].get("name", "")])
        total_m += ed["dist"]
    return {
        "path": coords,
        "edges": edges,
        "bridges": bridges,
        "distance_m": round(total_m, 2),
    }


def main():
    G, nodes, ways, river_ways = load_graph()
    print(f"Loaded OSM graph: {G.number_of_nodes()} nodes, {G.number_of_edges()} edges, {len(river_ways)} waterways")

    major = {"trunk", "primary", "secondary"}
    mid = {"trunk", "primary", "secondary", "tertiary"}

    # Key verified anchor nodes on the OSM road network
    # Shoranur (SH 23 start near Shoranur junction / bus stand)
    n_shoranur, d0 = nearest_graph_node(G, nodes, 10.7640, 76.2725, major)
    # Ottapalam town center (near Ottapalam Municipal Bus Stand)
    n_ottapalam, d1 = nearest_graph_node(G, nodes, 10.7727, 76.3770, major)
    # Ottapalam East / Mayannur Bridge junction (where Route 2 joins Route 1)
    n_ott_east, d2 = nearest_graph_node(G, nodes, 10.7740, 76.3838, major)
    # Lakkidi, Pathirippala, Mankara, Bharathapuzha Bridge (185582734), Pirayiri
    n_lakkidi = 4658625004  # SH 77 junction
    n_pathirippala, _ = nearest_graph_node(G, nodes, 10.7801, 76.4753, major)
    n_mankara_br, _ = nearest_graph_node(G, nodes, 10.7792, 76.5132, mid)
    n_pirayiri, _ = nearest_graph_node(G, nodes, 10.7739, 76.6039, mid)
    # Palakkad West junction (where Route 3 via Thirunellai joins Shoranur Road into Palakkad)
    n_pkd_west = 1917125886  # Kannadi–Mercy College Road / Shoranur Road
    # Palakkad Town Bus Stand approach (TB Road / Shoranur Road)
    n_palakkad, _ = nearest_graph_node(G, nodes, 10.7705, 76.6510, major)

    # Wadakkanchery (SH 22 -> SH 74 junction at Mullurkara / Wadakkanchery north)
    n_wadakkanchery = 245587250  # SH 22 is already playable up to the SH 74 turn
    n_chelakkara, _ = nearest_graph_node(G, nodes, 10.6943, 76.3396, major)
    n_pazhayannur, _ = nearest_graph_node(G, nodes, 10.6857, 76.4203, major)
    # Thiruvilwamala junction (SH 77 to Aanappara)
    n_tvm = 2118607534  # western branch to Aanappara on SH 77
    # Kondazhy & Mayannur Bridge
    n_kondazhy = 2118605956  # through road, no out-and-back on the weaving village spur
    n_mayannur_br, _ = nearest_graph_node(G, nodes, 10.7688, 76.3831, mid)

    # Route 3: real NH 544 from Kuthiran Tunnel east portal -> Vadakkenchery -> Alathur -> Kuzhalmannam -> Kannadi -> Palakkad
    n_kuthiran_east = 5579598599  # Eastbound portal of Kuthiran Tunnel (way 583613340)
    n_vadakkenchery_nh, _ = nearest_graph_node(G, nodes, 10.5922, 76.4841, {"trunk"})
    n_alathur_nh, _ = nearest_graph_node(G, nodes, 10.6459, 76.5436, {"trunk"})
    n_kuzhalmannam_nh, _ = nearest_graph_node(G, nodes, 10.7194, 76.5949, {"trunk"})

    # Build the 6 clean non-overlapping segments (skip side-spur Kannadi anchor so NH 544 stays straight)
    p_shor_ott = route_via(G, [n_shoranur, n_ottapalam, n_ott_east])
    p_ott_pir = route_via(G, [n_ott_east, n_lakkidi, n_pathirippala, n_mankara_br, n_pirayiri, n_pkd_west])
    p_pkd_town = route_via(G, [n_pkd_west, n_palakkad])
    p_wad_tvm = route_via(G, [n_wadakkanchery, n_chelakkara, n_pazhayannur, n_tvm])
    p_tvm_ott = route_via(G, [n_tvm, n_kondazhy, n_mayannur_br, n_ott_east])
    p_kuth_pkd = route_via(G, [n_kuthiran_east, n_vadakkenchery_nh, n_alathur_nh, n_kuzhalmannam_nh, n_pkd_west])
    # Pick nearest node ON the actual NH 544 path for the Kannadi map pin / board anchor
    n_kannadi_nh = min(p_kuth_pkd, key=lambda n: ((nodes[n][1] - 10.7324) * 110540.0) ** 2 + ((nodes[n][0] - 76.6361) * 109350.0) ** 2)

    # Trim any shared overlap tails at junctions so junction nodes are exact single-point joins
    # Check if p_tvm_ott shares tail with p_shor_ott or p_ott_pir
    def trim_tail(seg, target_set):
        for i in range(len(seg)):
            if seg[i] in target_set:
                return seg[:i + 1], seg[i]
        return seg, seg[-1]

    # Exact join node where Route 2 (Mayannur) meets Route 1
    r1_full = p_shor_ott[:-1] + p_ott_pir[:-1] + p_pkd_town
    r1_set = set(r1_full)
    p_tvm_ott, join_ott = trim_tail(p_tvm_ott, r1_set)
    idx_ott = r1_full.index(join_ott)

    # Exact join node where Route 3 (NH 544 Kuthiran) meets Route 1 at Palakkad approach
    p_kuth_pkd, join_pkd = trim_tail(p_kuth_pkd, r1_set)
    idx_pkd = r1_full.index(join_pkd)
    assert idx_ott < idx_pkd, f"Expected Ottapalam join ({idx_ott}) < Palakkad join ({idx_pkd})"

    # Re-slice Route 1 cleanly at exact join_ott and join_pkd
    p_shor_ott = r1_full[:idx_ott + 1]
    p_ott_pir = r1_full[idx_ott:idx_pkd + 1]
    p_pkd_town = r1_full[idx_pkd:]

    # Ensure Route 2 branches cleanly from Wadakkanchery->Thiruvilwamala end
    assert p_wad_tvm[-1] == p_tvm_ott[0], "TVM junction mismatch"

    segments = {
        "SHORANUR_OTTAPALAM": extract_segment(G, nodes, ways, p_shor_ott),
        "OTTAPALAM_PIRAYIRI": extract_segment(G, nodes, ways, p_ott_pir),
        "PALAKKAD_TOWN": extract_segment(G, nodes, ways, p_pkd_town),
        "WADAKKANCHERY_THIRUVILWAMALA": extract_segment(G, nodes, ways, p_wad_tvm),
        "THIRUVILWAMALA_OTTAPALAM": extract_segment(G, nodes, ways, p_tvm_ott),
        "KUTHIRAN_PALAKKAD": extract_segment(G, nodes, ways, p_kuth_pkd),
    }

    used = set()
    for k, seg in segments.items():
        ids = [p[0] for p in seg["path"]]
        assert len(set(ids)) == len(ids), f"Backtracking in {k}"
        edges = {tuple(sorted(pair)) for pair in zip(ids,ids[1:])}
        assert not used.intersection(edges), f"Duplicate edges in {k}"
        used.update(edges)
        print(f"  {k:30s}: {seg['distance_m']/1000:6.2f} km, {len(seg['path']):4d} nodes, {len(seg['bridges']):2d} bridge edges")

    # Compute total real distances for each of the 3 routes
    r1_km = (segments["SHORANUR_OTTAPALAM"]["distance_m"] + segments["OTTAPALAM_PIRAYIRI"]["distance_m"] + segments["PALAKKAD_TOWN"]["distance_m"]) / 1000.0
    r2_km = (segments["WADAKKANCHERY_THIRUVILWAMALA"]["distance_m"] + segments["THIRUVILWAMALA_OTTAPALAM"]["distance_m"] + segments["OTTAPALAM_PIRAYIRI"]["distance_m"] + segments["PALAKKAD_TOWN"]["distance_m"]) / 1000.0
    r3_km = (segments["KUTHIRAN_PALAKKAD"]["distance_m"] + segments["PALAKKAD_TOWN"]["distance_m"]) / 1000.0
    print(f"Totals -> Route 1: {r1_km:.2f} km | Route 2: {r2_km:.2f} km | Route 3 (NH 544): {r3_km:.2f} km")

    # Save Bharathapuzha + major river polylines for terrain water/sandbar sculpting
    rivers_out = []
    for rw in river_ways:
        name = rw["tags"].get("name", "")
        wt = rw["tags"].get("waterway", "")
        if wt == "river" or "bharathapuzha" in name.lower() or "nila" in name.lower() or "gayathripuzha" in name.lower() or "kalpathipuzha" in name.lower():
            rivers_out.append({
                "id": rw["id"],
                "name": name,
                "waterway": wt,
                "coords": [[c[1], c[2]] for c in rw["c"]],
            })

    out = {
        "anchors": {
            "shoranur": [n_shoranur, *nodes[n_shoranur][:2]],
            "ottapalam": [n_ottapalam, *nodes[n_ottapalam][:2]],
            "join_ott_east": [join_ott, *nodes[join_ott][:2]],
            "join_pkd_west": [join_pkd, *nodes[join_pkd][:2]],
            "palakkad": [n_palakkad, *nodes[n_palakkad][:2]],
            "wadakkanchery": [n_wadakkanchery, *nodes[n_wadakkanchery][:2]],
            "chelakkara": [n_chelakkara, *nodes[n_chelakkara][:2]],
            "pazhayannur": [n_pazhayannur, *nodes[n_pazhayannur][:2]],
            "thiruvilwamala": [n_tvm, *nodes[n_tvm][:2]],
            "kondazhy": [n_kondazhy, *nodes[n_kondazhy][:2]],
            **{key: [n, *nodes[n][:2]] for key, n in {
                "lakkidi": n_lakkidi, "pathirippala": n_pathirippala, "pirayiri": n_pirayiri,
                "mayannur_bridge": n_mayannur_br,
                "kuthiran_east": n_kuthiran_east, "vadakkenchery": n_vadakkenchery_nh,
                "alathur": n_alathur_nh, "kuzhalmannam": n_kuzhalmannam_nh, "kannadi": n_kannadi_nh,
            }.items()},
        },
        "segments": segments,
        "rivers": rivers_out,
    }
    (RAW / "routes.json").write_text(json.dumps(out), encoding="utf8")
    print(f"Saved {RAW / 'routes.json'} ({len(rivers_out)} river ways)")

    report = {}
    for road, seg in segments.items():
        report[road] = {i: ways[i]["tags"] for i in dict.fromkeys(seg["edges"])}
        seg_nodes = [i for i, _, _ in seg["path"]]
        report[road]["rail_crossings"] = [i for i in seg_nodes if "railway" in nodes[i][2]]
    (REPORTS / "ways.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf8")

    # Write ordered waypoint CSVs for Routes 1, 2, and 3
    REPORTS.mkdir(parents=True, exist_ok=True)
    route_defs = [
        ("waypoints_route1.csv", "Route 1: Shoranur -> Ottapalam -> Palakkad",
         p_shor_ott[:-1] + p_ott_pir[:-1] + p_pkd_town),
        ("waypoints_route2.csv", "Route 2: Wadakkanchery -> Chelakkara -> Thiruvilwamala -> Mayannur -> Ottapalam -> Palakkad",
         p_wad_tvm[:-1] + p_tvm_ott[:-1] + p_ott_pir[:-1] + p_pkd_town),
        ("waypoints_route3.csv", "Route 3: Kuthiran Tunnel (NH 544) -> Vadakkenchery -> Alathur -> Kuzhalmannam -> Kannadi -> Palakkad",
         p_kuth_pkd[:-1] + p_pkd_town),
    ]
    names = {n: name for name,(n,_,_) in out["anchors"].items()}
    for fname, title, pnodes in route_defs:
        pts_lonlat = np.array([[nodes[n][0], nodes[n][1]] for n in pnodes])
        ux, uy = PROJECT.transform(pts_lonlat[:, 0], pts_lonlat[:, 1])
        dists = chain(np.stack([ux, uy], axis=1))
        # Sample every ~150m plus endpoints for clean, readable waypoint CSVs
        keep = [0]
        for i in range(1, len(pnodes) - 1):
            if pnodes[i] in names or dists[i] - dists[keep[-1]] >= 150.0:
                keep.append(i)
        if keep[-1] != len(pnodes) - 1:
            keep.append(len(pnodes) - 1)
        with (REPORTS / fname).open("w", newline="", encoding="utf8") as f:
            w = csv.writer(f)
            w.writerow(["seq", "osm_node_id", "lat", "lon", "utm43n_x_m", "utm43n_y_m", "chainage_km", "anchor"])
            for seq, idx in enumerate(keep, 1):
                w.writerow([
                    seq, pnodes[idx],
                    f"{pts_lonlat[idx, 1]:.6f}", f"{pts_lonlat[idx, 0]:.6f}",
                    f"{ux[idx]:.2f}", f"{uy[idx]:.2f}",
                    f"{dists[idx]/1000.0:.3f}", names.get(pnodes[idx], ""),
                ])
        print(f"Wrote {REPORTS / fname} ({len(keep)} waypoints, {dists[-1]/1000.0:.2f} km)")


if __name__ == "__main__":
    main()
