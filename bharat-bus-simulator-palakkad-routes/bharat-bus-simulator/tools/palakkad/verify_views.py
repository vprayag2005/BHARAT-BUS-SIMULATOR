"""Generate source-vs-game alignment map and overhead/driver-height verification views for Palakkad."""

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
    fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(16, 7.2), dpi=150)
    fig.patch.set_facecolor("#f8f9fa")

    segs = routes_data["segments"]
    anchors = routes_data["anchors"]
    rivers = routes_data["rivers"]

    colors = {
        "SHORANUR_OTTAPALAM": ("#6b21a8", "Route 1: Shoranur–Ottapalam (SH 23)"),
        "OTTAPALAM_PIRAYIRI": ("#4c1d95", "Shared R1+R2: Ottapalam–Lakkidi–Pathirippala–Pirayiri"),
        "PALAKKAD_TOWN": ("#1e1b4b", "Shared R1+R2+R3: Palakkad Town Approach"),
        "WADAKKANCHERY_THIRUVILWAMALA": ("#0f766e", "Route 2: Wadakkanchery–Chelakkara–Thiruvilwamala"),
        "THIRUVILWAMALA_OTTAPALAM": ("#0284c7", "Route 2: Thiruvilwamala–Kuthampully–Mayannur Br–Ottapalam"),
        "THIRUVILWAMALA_PALAKKAD": ("#d97706", "Route 3: Thiruvilwamala–Kottayi–Kuthanur–Thirunellai–Palakkad"),
    }

    # Left panel: Real OSM Source (WGS84 Lon/Lat)
    for rw in rivers:
        ll = np.array(rw["coords"])
        ax1.plot(ll[:, 0], ll[:, 1], color="#60a5fa", lw=1.2, alpha=0.55)
    for key, (col, lbl) in colors.items():
        pts = np.array([[p[1], p[2]] for p in segs[key]["path"]])
        ax1.plot(pts[:, 0], pts[:, 1], color=col, lw=2.4, label=lbl)
    for name, label in [
        ("shoranur", "Shoranur"), ("ottapalam", "Ottapalam"), ("palakkad", "Palakkad"),
        ("wadakkanchery", "Wadakkanchery"), ("chelakkara", "Chelakkara"),
        ("pazhayannur", "Pazhayannur"), ("thiruvilwamala", "Thiruvilwamala"),
        ("kuthampully", "Kuthampully"), ("kottayi", "Kottayi"), ("kuthanur", "Kuthanur"),
    ]:
        _, lon, lat = anchors[name]
        ax1.scatter([lon], [lat], s=32, color="#dc2626", zorder=5)
        ax1.annotate(label, (lon, lat), xytext=(4, 4), textcoords="offset points", fontsize=8, fontweight="bold")
    ax1.set_title("Source Geography (OpenStreetMap WGS84)", fontsize=12, fontweight="bold")
    ax1.set_xlabel("Longitude (°E)")
    ax1.set_ylabel("Latitude (°N)")
    ax1.set_aspect("equal", adjustable="datalim")
    ax1.grid(True, alpha=0.25)
    draw_north_arrow(ax1)

    # Right panel: Game World Alignment (XZ metres, +X East, +Z North)
    shor_utm = np.array(PROJECT.transform(anchors["shoranur"][1], anchors["shoranur"][2]))
    for rw in rivers:
        ll = np.array(rw["coords"])
        ux, uy = PROJECT.transform(ll[:, 0], ll[:, 1])
        gx = SHORANUR_ANCHOR_XZ[0] + (ux - shor_utm[0]) * CORRIDOR_SCALE
        gz = SHORANUR_ANCHOR_XZ[1] + (uy - shor_utm[1]) * CORRIDOR_SCALE
        ax2.plot(gx, gz, color="#60a5fa", lw=1.2, alpha=0.55)

    # Plot existing SH 22 (Wadakkanchery -> Shoranur)
    ax2.plot([92.0, 94.83, 100.0, 100.0], [1850, 2240, 2630, 3375], color="#64748b", lw=3.0, ls="--", label="Existing SH 22 (Wadakkanchery–Shoranur)")

    by_id = {r["id"]: r for r in roads_json["palakkadRoads"]}
    for key, (col, lbl) in colors.items():
        pts = np.array(by_id["ROAD_PALAKKAD_" + key]["xyz"])
        ax2.plot(pts[:, 0], pts[:, 2], color=col, lw=2.4, label=lbl)

    for t in terminals:
        if t["id"] in ("shoranur_bus_stand", "ottapalam_bus_stand", "thiruvilwamala_bus_stand", "palakkad_bus_stand"):
            c = t["center"]
            ax2.scatter([c["x"]], [c["z"]], s=55, marker="s", color="#16a34a", edgecolor="black", zorder=6)
            ax2.annotate(t["town"] + " Stand", (c["x"], c["z"]), xytext=(5, 5), textcoords="offset points", fontsize=8, fontweight="bold", color="#14532d")

    ax2.set_title("Game World Alignment (+X East, +Z North, 0.20x Scale)", fontsize=12, fontweight="bold")
    ax2.set_xlabel("World X (m East)")
    ax2.set_ylabel("World Z (m North)")
    ax2.set_aspect("equal", adjustable="datalim")
    ax2.grid(True, alpha=0.25)
    draw_north_arrow(ax2)

    handles, labels = ax2.get_legend_handles_labels()
    fig.legend(handles, labels, loc="lower center", ncol=2, fontsize=8.5, frameon=True)
    plt.tight_layout(rect=[0, 0.12, 1, 1])
    out = REPORTS / "alignment_map.png"
    fig.savefig(out, dpi=150)
    plt.close(fig)
    print(f"Saved {out}")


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
    br_i = int(np.argmax(pts_to[:, 1]))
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
