"""Generate source-vs-game alignment map and overhead verification views for Palakkad."""

import json
import struct
import numpy as np
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import Polygon as MplPoly, Rectangle
from PIL import Image
from geo import ASSETS, CORRIDOR_SCALE, PROJECT, RAW, REPORTS, SHORANUR_ANCHOR_XZ


def load_relief():
    raw_bytes = (ASSETS / "palakkad_relief.bin").read_bytes()
    magic, n_trees, n_faces = struct.unpack_from("<4sII", raw_bytes, 0)
    assert magic == b"GHT1"
    off = 12
    trees = np.frombuffer(raw_bytes, dtype="<f4", count=n_trees * 3, offset=off).reshape(n_trees, 3)
    off += n_trees * 12
    # Parse faces quickly via structured dtype
    dt = np.dtype([("v", "<f4", (3, 3)), ("col", "<u4")])
    faces = np.frombuffer(raw_bytes, dtype=dt, count=n_faces, offset=off)
    return trees, faces


def load_sites():
    sites = []
    for line in (ASSETS / "palakkad_sites.csv").read_text(encoding="utf8").splitlines():
        if not line.strip():
            continue
        d, bid, x, z, y, yaw = line.split(",")
        sites.append((d, bid, float(x), float(z), float(y), float(yaw)))
    return sites


def draw_north_arrow(ax, x=0.93, y=0.92):
    ax.annotate(
        "N", xy=(x, y), xytext=(x, y - 0.11),
        xycoords="axes fraction", textcoords="axes fraction",
        ha="center", va="center", fontsize=11, fontweight="bold", color="#1b2a38",
        arrowprops=dict(arrowstyle="-|>", lw=2.2, color="#1b2a38"),
        bbox=dict(boxstyle="round,pad=0.2", fc="white", ec="#1b2a38", alpha=0.9),
    )


def make_alignment_map(routes_data, roads_json, terminals):
    fig, rows = plt.subplots(3, 2, figsize=(15, 11.8), dpi=140, layout="constrained")
    fig.patch.set_facecolor("#f5f7f5")
    fig.suptitle("Palakkad   /   Source and playable roads", fontsize=20, weight="bold")
    source = routes_data["segments"]
    anchors = routes_data["anchors"]
    origin = np.array(PROJECT.transform(*anchors["shoranur"][1:]))
    roads = {r["id"][14:]:np.array(r["xyz"])[:,[0,2]] for r in roads_json["palakkadRoads"]}
    def projected(pts):
        return (np.stack(PROJECT.transform(*np.array(pts).T),axis=1)-origin)*CORRIDOR_SCALE+SHORANUR_ANCHOR_XZ
    paths = [projected(np.array(v["path"])[:,1:]) for v in source.values()]
    streams = [projected(w["coords"]) for w in routes_data["rivers"]]
    for i,(seq,color,names) in enumerate([
        ([0,1,2],"#612da4",["shoranur","ottapalam","lakkidi","pathirippala","pirayiri","palakkad"]),
        ([3,4,1,2],"#00786b",["wadakkanchery","chelakkara","pazhayannur","thiruvilwamala","mayannur_bridge","join_ott_east","pathirippala","palakkad"]),
        ([5,2],"#b85718",["kuthiran_east","vadakkenchery","alathur","kuzhalmannam","kannadi","palakkad"])
    ]):
        for col,ax in enumerate(rows[i]):
            for river in streams:
                ax.plot(*river.T,color="#9bc4d9",lw=1.1)
            line = np.vstack([(roads[list(source)[k]] if col else paths[k]) for k in seq])
            ax.plot(*line.T,color=color,lw=2.5)
            for n,name in enumerate(names):
                pt = projected([anchors[name][1:]])[0]
                if name=="wadakkanchery" and col: pt = line[0]
                if name=="kuthiran_east" and col: pt = line[0]
                pt=line[np.linalg.norm(line-pt,axis=1).argmin()]
                label={"join_ott_east":"Ottapalam","wadakkanchery":"SH 74 turn","kuthiran_east":"Kuthiran Tunnel","mayannur_bridge":"Mayannur"}.get(name,name.capitalize())
                offset = {"pirayiri":-15,"chelakkara":-15,"pazhayannur":-15,"lakkidi":-15,"mayannur_bridge":-15,"alathur":-15,"kannadi":-15}.get(name,7)
                ax.scatter(*pt,s=19,color=color,edgecolors="white",zorder=4)
                ax.annotate(label,pt,xytext=(0,offset),textcoords="offset points",ha="center",fontsize=8.3,weight="bold",bbox=dict(facecolor="white",edgecolor="none",alpha=.8,pad=.5))
            ax.set_aspect("equal",adjustable="datalim")
            ax.set_xlim(line[:,0].min()-630,line[:,0].max()+630)
            ax.set_ylim(line[:,1].min()-450,line[:,1].max()+450)
            ax.set_title(f"Route {i+1}    /    " + ("Game · X and Z in metres" if col else "OSM · UTM 43N at 1:5"), loc="left",color=color,weight="bold")
            ax.grid(alpha=.15)
            ax.tick_params(labelsize=7)
            draw_north_arrow(ax,.94,.93)
            for spine in ax.spines.values(): spine.set_color("#cdd6d9")
    fig.supxlabel("© OpenStreetMap contributors · ODbL     /     Reference origin at Shoranur     /     North up",fontsize=10)
    fig.savefig(REPORTS / "alignment_map.png")
    plt.close(fig)


def render_overhead_panel(ax, title, cx, cz, half_span, roads_json, trees, faces, sites, terminals):
    ax.set_facecolor("#2f4024")
    # Draw river/sandbar/bridge faces inside window
    v = faces["v"]
    cols = faces["col"]
    mid_x = v[:, :, 0].mean(axis=1)
    mid_z = v[:, :, 2].mean(axis=1)
    in_win = (np.abs(mid_x - cx) <= half_span * 1.25) & (np.abs(mid_z - cz) <= half_span * 1.25)
    for tri_v, col in zip(v[in_win], cols[in_win]):
        rgb = (((col >> 16) & 255) / 255.0, ((col >> 8) & 255) / 255.0, (col & 255) / 255.0)
        ax.add_patch(MplPoly(tri_v[:, [0, 2]], closed=True, facecolor=rgb, edgecolor="none", alpha=0.92))

    # Draw existing SH 22 if in window
    if abs(100.0 - cx) < half_span * 1.4:
        ax.plot([94.83, 100.0, 100.0], [2240, 2630, 3375], color="#374151", lw=6.0, solid_capstyle="round")
        ax.plot([94.83, 100.0, 100.0], [2240, 2630, 3375], color="#facc15", lw=0.9, ls="--")

    # Draw Palakkad roads
    for r in roads_json["palakkadRoads"]:
        pts = np.array(r["xyz"])
        if np.any((np.abs(pts[:, 0] - cx) <= half_span * 1.3) & (np.abs(pts[:, 2] - cz) <= half_span * 1.3)):
            lw = 4.2 if "_TERMINAL_" in r["id"] else 5.5
            ax.plot(pts[:, 0], pts[:, 2], color="#2d3138", lw=lw, solid_capstyle="round", zorder=4)
            ax.plot(pts[:, 0], pts[:, 2], color="#f8fafc", lw=0.7, ls="--", zorder=5)

    # Draw bus stand aprons & bays
    for t in terminals:
        b = t.get("apronBounds")
        if not b:
            continue
        if b["maxX"] >= cx - half_span and b["minX"] <= cx + half_span and b["maxZ"] >= cz - half_span and b["minZ"] <= cz + half_span:
            poly = np.array([[p["x"], p["z"]] for p in t["plotPolygon"]])
            ax.add_patch(MplPoly(poly, closed=True, facecolor="#cbd5e1", edgecolor="#0f172a", lw=1.6, zorder=6))
            for bay in t["bays"]:
                ax.scatter([bay["cx"]], [bay["cz"]], s=14, color="#2563eb", zorder=7)
            ax.text(t["center"]["x"], t["center"]["z"], t["englishName"], fontsize=7.5, fontweight="bold",
                    ha="center", va="center", color="#0f172a", bbox=dict(fc="white", alpha=0.8, pad=1.5), zorder=8)

    # Draw buildings
    for _, bid, x, z, y, yaw in sites:
        if abs(x - cx) <= half_span and abs(z - cz) <= half_span:
            col = "#b45309" if "shop" in bid else ("#7c2d12" if "mall" in bid or "cinema" in bid or "food" in bid else "#9a3412")
            ax.scatter([x], [z], s=26, marker="s", color=col, edgecolor="#fef3c7", lw=0.5, zorder=7)

    # Draw trees
    t_in = (np.abs(trees[:, 0] - cx) <= half_span) & (np.abs(trees[:, 2] - cz) <= half_span)
    if np.any(t_in):
        ax.scatter(trees[t_in, 0], trees[t_in, 2], s=10, color="#15803d", edgecolor="#052e16", lw=0.25, alpha=0.85, zorder=6)

    ax.set_xlim(cx - half_span, cx + half_span)
    ax.set_ylim(cz - half_span, cz + half_span)
    ax.set_aspect("equal")
    ax.set_title(title, fontsize=9.5, fontweight="bold")
    ax.tick_params(labelsize=7)


def make_verification_sheet(roads_json, trees, faces, sites, terminals):
    by_term = {t["id"]: t for t in terminals}
    ott = by_term["ottapalam_bus_stand"]["center"]
    tvm = by_term["thiruvilwamala_bus_stand"]["center"]
    pkd = by_term["palakkad_bus_stand"]["center"]
    # Mayannur Bridge midpoint on THIRUVILWAMALA_OTTAPALAM
    r_to = [r for r in roads_json["palakkadRoads"] if r["id"] == "ROAD_PALAKKAD_THIRUVILWAMALA_OTTAPALAM"][0]
    pts_to = np.array(r_to["xyz"])
    br_i = int(np.argmin(np.linalg.norm(pts_to[:,[0,2]]-[2576,3475], axis=1)))
    mayannur = pts_to[br_i]

    fig, axes = plt.subplots(2, 3, figsize=(16, 10.5), dpi=140)
    fig.patch.set_facecolor("#f8f9fa")

    render_overhead_panel(axes[0, 0], "1. Shoranur North Connection (SH 22 → Route 1)", 150.0, 3380.0, 170.0, roads_json, trees, faces, sites, terminals)
    render_overhead_panel(axes[0, 1], "2. Ottapalam Town & Bus Stand", ott["x"], ott["z"] - 20.0, 165.0, roads_json, trees, faces, sites, terminals)
    render_overhead_panel(axes[0, 2], "3. Thiruvilwamala Approach & Bus Stand", tvm["x"] - 10.0, tvm["z"] + 40.0, 185.0, roads_json, trees, faces, sites, terminals)
    render_overhead_panel(axes[1, 0], "4. Rural Connector & Mayannur Bridge (Bharathapuzha)", mayannur[0], mayannur[2], 190.0, roads_json, trees, faces, sites, terminals)
    render_overhead_panel(axes[1, 1], "5. Palakkad Town & District HQ Bus Stand", pkd["x"], pkd["z"] - 25.0, 165.0, roads_json, trees, faces, sites, terminals)

    # Panel 6: Bilingual Malayalam + English stand fascia boards baked into term_ground_with_ghat_boards.png
    atlas = np.array(Image.open(ASSETS / "terminal_pbr" / "term_ground_with_ghat_boards.png"))
    crop = atlas[508:768, 0:1024]
    axes[1, 2].imshow(crop)
    axes[1, 2].set_title("6. Baked Bilingual Fascia Boards (Ottapalam, Thiruvilwamala, Palakkad)", fontsize=9.2, fontweight="bold")
    axes[1, 2].axis("off")

    plt.tight_layout()
    out = REPORTS / "verification_views_contact_sheet.png"
    fig.savefig(out, dpi=140)
    plt.close(fig)
    print(f"Saved {out}")


def main():
    routes_data = json.loads((RAW / "routes.json").read_text(encoding="utf8"))
    roads_json = json.loads((ASSETS / "thrissur_osm_roads.json").read_text(encoding="utf8"))
    terminals = json.loads((ASSETS / "terminals.json").read_text(encoding="utf8"))["terminals"]
    trees, faces = load_relief()
    sites = load_sites()

    make_alignment_map(routes_data, roads_json, terminals)
    make_verification_sheet(roads_json, trees, faces, sites, terminals)


if __name__ == "__main__":
    main()
