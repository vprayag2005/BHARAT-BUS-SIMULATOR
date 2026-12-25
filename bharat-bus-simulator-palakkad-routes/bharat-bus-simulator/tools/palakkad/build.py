"""Build the unified Palakkad 3-route road network, DEM vertical profiles, and 3 bus stands."""

import json
import math
import subprocess
import sys
import numpy as np
from scipy.ndimage import gaussian_filter1d
from geo import (
    ASSETS, CORRIDOR_SCALE, PROJECT, RAW,
    SHORANUR_ANCHOR_XZ, SHORANUR_ANCHOR_Y, WADAKKANCHERY_BRANCH_Z,
    chain, sample_dem_utm, sample_polyline,
)

WADAKKANCHERY_ANCHOR_XZ = np.array([94.833, WADAKKANCHERY_BRANCH_Z], dtype=np.float64)


def project_utm(lonlat: np.ndarray) -> np.ndarray:
    ux, uy = PROJECT.transform(lonlat[:, 0], lonlat[:, 1])
    return np.stack([ux, uy], axis=1)


def to_game_xz(utm_xy: np.ndarray, shoranur_utm: np.ndarray) -> np.ndarray:
    return SHORANUR_ANCHOR_XZ + (utm_xy - shoranur_utm) * CORRIDOR_SCALE


def smooth_segment(xz_raw: np.ndarray, step: float = 4.0, sigma_iters=(4.0, 2.5, 1.5)) -> tuple[np.ndarray, np.ndarray]:
    """Resample uniformly and smooth interior while pinning exact start/end junction vertices."""
    p0 = xz_raw[0].copy()
    p1 = xz_raw[-1].copy()
    d = chain(xz_raw)
    total = d[-1]
    n = max(12, int(round(total / step)) + 1)
    u = np.linspace(0.0, total, n)
    xy = sample_polyline(xz_raw, d, u)
    # Track fractional progress along raw chainage
    frac = np.linspace(0.0, 1.0, n)

    for sig in sigma_iters:
        xy_s = gaussian_filter1d(xy, sig, axis=0, mode="nearest")
        # Pin first 2 and last 2 points smoothly so junctions stay exact
        w = np.ones(len(xy), dtype=np.float64)
        k = min(6, len(xy) // 4)
        if k > 0:
            ramp = np.linspace(0.0, 1.0, k)
            ramp = ramp * ramp * (3.0 - 2.0 * ramp)
            w[:k] = ramp
            w[-k:] = ramp[::-1]
        xy = xy * (1.0 - w[:, None]) + xy_s * w[:, None]
        xy[0] = p0
        xy[-1] = p1
        m = chain(xy)
        u_new = np.linspace(0.0, m[-1], n)
        xy = sample_polyline(xy, m, u_new)
        frac = np.interp(u_new, m, frac)
        xy[0] = p0
        xy[-1] = p1
    return xy, frac


def straighten_pad(xy: np.ndarray, center_idx: int, half_len_m: float = 55.0, blend_m: float = 70.0) -> np.ndarray:
    """Blend a short horizontal West->East straight pad around center_idx for a north-side bus stand."""
    m = chain(xy)
    c_m = m[center_idx]
    pc = xy[center_idx].copy()
    # Target line running pure West -> East (+X) through pc
    target = np.stack([pc[0] + (m - c_m), np.full_like(m, pc[1])], axis=1)
    f = np.clip((np.abs(m - c_m) - half_len_m) / blend_m, 0.0, 1.0)
    f = (f * f * (3.0 - 2.0 * f))[:, None]
    out = f * xy + (1.0 - f) * target
    out[0] = xy[0]
    out[-1] = xy[-1]
    return out


def compute_elevation(utm_pts: np.ndarray, xy: np.ndarray, shoranur_dem: float,
                      bridge_fracs: list[tuple[float, float]], frac: np.ndarray,
                      y_start: float | None = None, y_end: float | None = None,
                      flat_windows: list[tuple[float, float]] = ()) -> np.ndarray:
    m = chain(xy)
    raw_dem = sample_dem_utm(utm_pts)
    # Gentle scaled Palakkad Gap / Bharathapuzha valley topography (0.32x vertical scale above Shoranur)
    y = SHORANUR_ANCHOR_Y + np.maximum(0.0, (raw_dem - shoranur_dem) * 0.32)
    y = gaussian_filter1d(y, 14, mode="nearest")

    # Elevate major river bridge decks smoothly above surrounding lowland/river bed
    for f0, f1 in bridge_fracs:
        s0 = np.interp(f0, frac, m)
        s1 = np.interp(f1, frac, m)
        # Ensure minimum 48m game-scale bridge deck span so bridge fascia/piers read clearly
        mid = 0.5 * (s0 + s1)
        half = max(24.0, 0.5 * (s1 - s0))
        b0, b1 = mid - half, mid + half
        deck_y = max(7.2, float(np.max(y[(m >= b0) & (m <= b1)])) + 3.5)
        ramp = deck_y - 0.052 * np.maximum(0.0, np.maximum(b0 - m, m - b1))
        y = np.maximum(y, ramp)

    y = gaussian_filter1d(y, 8, mode="nearest")

    # Flatten bus stand town pads
    for s0, s1 in flat_windows:
        mask = (m >= s0) & (m <= s1)
        if np.any(mask):
            pad_y = float(np.mean(y[mask]))
            w = np.clip((np.maximum(s0 - m, m - s1)) / 45.0, 0.0, 1.0)
            w = w * w * (3.0 - 2.0 * w)
            y = w * y + (1.0 - w) * pad_y

    # Pin exact start/end elevations smoothly over 90m ramps
    if y_start is not None:
        w = np.clip(m / 90.0, 0.0, 1.0)
        w = w * w * (3.0 - 2.0 * w)
        y = w * y + (1.0 - w) * y_start
        y[0] = y_start
    if y_end is not None:
        w = np.clip((m[-1] - m) / 90.0, 0.0, 1.0)
        w = w * w * (3.0 - 2.0 * w)
        y = w * y + (1.0 - w) * y_end
        y[-1] = y_end

    # Enforce bus-friendly max grade <= 6.2%
    for _ in range(2):
        for i in range(1, len(y)):
            dm = max(0.5, m[i] - m[i - 1])
            y[i] = np.clip(y[i], y[i - 1] - 0.062 * dm, y[i - 1] + 0.062 * dm)
        if y_end is not None:
            y[-1] = y_end
            for i in range(len(y) - 2, -1, -1):
                dm = max(0.5, m[i + 1] - m[i])
                y[i] = np.clip(y[i], y[i + 1] - 0.062 * dm, y[i + 1] + 0.062 * dm)
        if y_start is not None:
            y[0] = y_start
    return y


def decimate_xyz(xyz: np.ndarray, max_step: float = 12.0, tol: float = 0.14) -> np.ndarray:
    m = chain(xyz[:, [0, 2]])
    keep = [0]
    for j in range(1, len(xyz) - 1):
        k = keep[-1]
        if m[j] - m[k] >= max_step:
            keep.append(j)
            continue
        # Chord deviation check
        p0, p1 = xyz[k], xyz[j + 1]
        d = p1 - p0
        l2 = float(d @ d)
        if l2 > 1e-6:
            t = np.clip(((xyz[j] - p0) @ d) / l2, 0.0, 1.0)
            err = np.linalg.norm(xyz[j] - (p0 + t * d))
            if err > tol:
                keep.append(j)
    keep.append(len(xyz) - 1)
    return xyz[keep]


def group_bridges(bridges: list, n_nodes: int) -> list[tuple[float, float]]:
    if not bridges:
        return []
    spans = []
    cur_s, cur_e = bridges[0][0], bridges[0][1]
    for b in bridges[1:]:
        if b[0] <= cur_e + 6:
            cur_e = max(cur_e, b[1])
        else:
            spans.append((cur_s / max(1, n_nodes - 1), cur_e / max(1, n_nodes - 1)))
            cur_s, cur_e = b[0], b[1]
    spans.append((cur_s / max(1, n_nodes - 1), cur_e / max(1, n_nodes - 1)))
    return spans


def main():
    data = json.loads((RAW / "routes.json").read_text(encoding="utf8"))
    segs = data["segments"]
    anchors = data["anchors"]

    shor_lonlat = np.array([[anchors["shoranur"][1], anchors["shoranur"][2]]])
    shor_utm = project_utm(shor_lonlat)[0]
    shor_dem = float(sample_dem_utm(shor_utm[None, :])[0])
    print(f"Shoranur UTM: {shor_utm}, DEM: {shor_dem:.2f}m ASL")

    # Project all 6 segments into the unified UTM-43N game frame
    raw_xz = {}
    raw_utm = {}
    for key, seg in segs.items():
        lonlat = np.array([[p[1], p[2]] for p in seg["path"]], dtype=np.float64)
        utm = project_utm(lonlat)
        raw_utm[key] = utm
        raw_xz[key] = to_game_xz(utm, shor_utm)

    # 1. SHORANUR_OTTAPALAM: start tangent North (+Z) from SHORANUR_ANCHOR_XZ (100.0, 3375.0)
    xz_so = raw_xz["SHORANUR_OTTAPALAM"].copy()
    d_so = chain(xz_so)
    # Smoothly blend first 70m onto pure +Z tangent leaving Shoranur
    w0 = np.clip(d_so / 70.0, 0.0, 1.0)
    w0 = (w0 * w0 * (3.0 - 2.0 * w0))[:, None]
    north_line = np.stack([np.full_like(d_so, SHORANUR_ANCHOR_XZ[0]), SHORANUR_ANCHOR_XZ[1] + d_so], axis=1)
    xz_so = w0 * xz_so + (1.0 - w0) * north_line
    xz_so[0] = SHORANUR_ANCHOR_XZ
    xy_so, f_so = smooth_segment(xz_so, step=4.0)
    # Straighten Ottapalam town bus stand pad near Ottapalam anchor
    ott_xz = to_game_xz(project_utm(np.array([[anchors["ottapalam"][1], anchors["ottapalam"][2]]])), shor_utm)[0]
    idx_ott_stand = int(np.argmin(np.linalg.norm(xy_so - ott_xz, axis=1)))
    idx_ott_stand = int(np.clip(idx_ott_stand, 28, len(xy_so) - 35))
    xy_so = straighten_pad(xy_so, idx_ott_stand, half_len_m=52.0, blend_m=65.0)

    # 2. OTTAPALAM_PIRAYIRI: exact start = xy_so[-1]
    xz_op = raw_xz["OTTAPALAM_PIRAYIRI"].copy()
    xz_op[0] = xy_so[-1]
    xy_op, f_op = smooth_segment(xz_op, step=4.0)

    # 3. PALAKKAD_TOWN: exact start = xy_op[-1], straighten final Palakkad bus stand pad
    xz_pt = raw_xz["PALAKKAD_TOWN"].copy()
    xz_pt[0] = xy_op[-1]
    xy_pt, f_pt = smooth_segment(xz_pt, step=4.0)
    idx_pkd_stand = max(25, len(xy_pt) - 26)
    # Straighten Palakkad Town final stretch purely East (+X) all the way to the east terminus
    m_pt0 = chain(xy_pt)
    c_m = m_pt0[idx_pkd_stand]
    pc = xy_pt[idx_pkd_stand].copy()
    target_pt = np.stack([pc[0] + (m_pt0 - c_m), np.full_like(m_pt0, pc[1])], axis=1)
    f_pt_blend = np.clip((c_m - 60.0 - m_pt0) / 70.0, 0.0, 1.0)
    f_pt_blend = (f_pt_blend * f_pt_blend * (3.0 - 2.0 * f_pt_blend))[:, None]
    xy_pt = f_pt_blend * xy_pt + (1.0 - f_pt_blend) * target_pt
    xy_pt[0] = xy_op[-1]

    # 4. WADAKKANCHERY_THIRUVILWAMALA: blend western tie-in smoothly from existing SH 22 (94.833, 2240.0)
    xz_wt = raw_xz["WADAKKANCHERY_THIRUVILWAMALA"].copy()
    d_wt = chain(xz_wt)
    shift = WADAKKANCHERY_ANCHOR_XZ - xz_wt[0]
    # Decay the Wadakkanchery tie-in offset smoothly over the first 950m (well before Chelakkara!)
    decay = np.clip(1.0 - d_wt / 950.0, 0.0, 1.0)
    decay = (decay * decay * (3.0 - 2.0 * decay))[:, None]
    xz_wt = xz_wt + decay * shift[None, :]
    # Leave SH 22 cleanly to the East (+X) over first 40m for a crisp T-junction bellmouth
    w_east = np.clip(d_wt / 45.0, 0.0, 1.0)
    w_east = (w_east * w_east * (3.0 - 2.0 * w_east))[:, None]
    east_line = np.stack([WADAKKANCHERY_ANCHOR_XZ[0] + d_wt, np.full_like(d_wt, WADAKKANCHERY_ANCHOR_XZ[1])], axis=1)
    xz_wt = w_east * xz_wt + (1.0 - w_east) * east_line
    xz_wt[0] = WADAKKANCHERY_ANCHOR_XZ
    xy_wt, f_wt = smooth_segment(xz_wt, step=4.0)
    # Straighten Thiruvilwamala bus stand pad ~180m before TVM junction (so stand doesn't overlap J_TVM!)
    idx_tvm_stand = max(35, len(xy_wt) - 44)
    # Straighten Thiruvilwamala town stretch purely South->North (+Z) for an East-side (+X) bus stand
    m_wt0 = chain(xy_wt)
    c_m_wt = m_wt0[idx_tvm_stand]
    pc_wt = xy_wt[idx_tvm_stand].copy()
    target_wt = np.stack([np.full_like(m_wt0, pc_wt[0]), pc_wt[1] + (m_wt0 - c_m_wt)], axis=1)
    f_wt_b = np.clip((np.abs(m_wt0 - c_m_wt) - 56.0) / 65.0, 0.0, 1.0)
    f_wt_b = (f_wt_b * f_wt_b * (3.0 - 2.0 * f_wt_b))[:, None]
    xy_wt = f_wt_b * xy_wt + (1.0 - f_wt_b) * target_wt
    xy_wt[0] = WADAKKANCHERY_ANCHOR_XZ

    # 5. THIRUVILWAMALA_OTTAPALAM: exact start = xy_wt[-1], exact end = xy_so[-1]
    xz_to = raw_xz["THIRUVILWAMALA_OTTAPALAM"].copy()
    xz_to[0] = xy_wt[-1]
    xz_to[-1] = xy_so[-1]
    xy_to, f_to = smooth_segment(xz_to, step=4.0)

    # 6. THIRUVILWAMALA_PALAKKAD: exact start = xy_wt[-1], exact end = xy_op[-1]
    xz_tp = raw_xz["THIRUVILWAMALA_PALAKKAD"].copy()
    xz_tp[0] = xy_wt[-1]
    xz_tp[-1] = xy_op[-1]
    xy_tp, f_tp = smooth_segment(xz_tp, step=4.0)

    # Compute DEM elevations with exact junction heights and elevated river bridges
    def utm_for(key, frac):
        u_raw = raw_utm[key]
        d_raw = chain(u_raw)
        return sample_polyline(u_raw, d_raw, frac * d_raw[-1])

    m_so = chain(xy_so)
    y_so = compute_elevation(
        utm_for("SHORANUR_OTTAPALAM", f_so), xy_so, shor_dem,
        group_bridges(segs["SHORANUR_OTTAPALAM"]["bridges"], len(segs["SHORANUR_OTTAPALAM"]["path"])),
        f_so, y_start=SHORANUR_ANCHOR_Y,
        flat_windows=[(m_so[idx_ott_stand] - 55, m_so[idx_ott_stand] + 55)],
    )
    y_ott_east = float(y_so[-1])

    # Major bridges on OTTAPALAM_PIRAYIRI (Mankara Bharathapuzha bridge & Pudur Palam)
    op_br = group_bridges(segs["OTTAPALAM_PIRAYIRI"]["bridges"], len(segs["OTTAPALAM_PIRAYIRI"]["path"]))
    y_op = compute_elevation(
        utm_for("OTTAPALAM_PIRAYIRI", f_op), xy_op, shor_dem,
        op_br[:3], f_op, y_start=y_ott_east,
    )
    y_pkd_west = float(y_op[-1])

    m_pt = chain(xy_pt)
    y_pt = compute_elevation(
        utm_for("PALAKKAD_TOWN", f_pt), xy_pt, shor_dem,
        [], f_pt, y_start=y_pkd_west,
        flat_windows=[(m_pt[idx_pkd_stand] - 50, m_pt[idx_pkd_stand] + 50)],
    )

    m_wt = chain(xy_wt)
    wt_br = group_bridges(segs["WADAKKANCHERY_THIRUVILWAMALA"]["bridges"], len(segs["WADAKKANCHERY_THIRUVILWAMALA"]["path"]))
    y_wt = compute_elevation(
        utm_for("WADAKKANCHERY_THIRUVILWAMALA", f_wt), xy_wt, shor_dem,
        wt_br, f_wt, y_start=SHORANUR_ANCHOR_Y,
        flat_windows=[(m_wt[idx_tvm_stand] - 52, m_wt[idx_tvm_stand] + 52)],
    )
    y_tvm = float(y_wt[-1])

    to_br = group_bridges(segs["THIRUVILWAMALA_OTTAPALAM"]["bridges"], len(segs["THIRUVILWAMALA_OTTAPALAM"]["path"]))
    y_to = compute_elevation(
        utm_for("THIRUVILWAMALA_OTTAPALAM", f_to), xy_to, shor_dem,
        to_br, f_to, y_start=y_tvm, y_end=y_ott_east,
    )

    tp_br = group_bridges(segs["THIRUVILWAMALA_PALAKKAD"]["bridges"], len(segs["THIRUVILWAMALA_PALAKKAD"]["path"]))
    y_tp = compute_elevation(
        utm_for("THIRUVILWAMALA_PALAKKAD", f_tp), xy_tp, shor_dem,
        tp_br, f_tp, y_start=y_tvm, y_end=y_pkd_west,
    )

    def stack_xyz(xy, y):
        return np.stack([xy[:, 0], y, xy[:, 1]], axis=1)

    corridors = {
        "SHORANUR_OTTAPALAM": (stack_xyz(xy_so, y_so), "SH 23 • Shoranur – Kulappully – Ottapalam", segs["SHORANUR_OTTAPALAM"]["distance_m"]),
        "OTTAPALAM_PIRAYIRI": (stack_xyz(xy_op, y_op), "SH 52 • Ottapalam – Lakkidi – Pathirippala – Pirayiri", segs["OTTAPALAM_PIRAYIRI"]["distance_m"]),
        "PALAKKAD_TOWN": (stack_xyz(xy_pt, y_pt), "Shoranur Rd – TB Rd • Palakkad Town Approach", segs["PALAKKAD_TOWN"]["distance_m"]),
        "WADAKKANCHERY_THIRUVILWAMALA": (stack_xyz(xy_wt, y_wt), "SH 74 / SH 77 • Wadakkanchery – Chelakkara – Pazhayannur – Thiruvilwamala", segs["WADAKKANCHERY_THIRUVILWAMALA"]["distance_m"]),
        "THIRUVILWAMALA_OTTAPALAM": (stack_xyz(xy_to, y_to), "Thiruvilwamala – Kuthampully – Mayannur Bridge – Ottapalam", segs["THIRUVILWAMALA_OTTAPALAM"]["distance_m"]),
        "THIRUVILWAMALA_PALAKKAD": (stack_xyz(xy_tp, y_tp), "Thiruvilwamala – Peringottukurissi – Kottayi – Kuthanur – Thirunellai – Palakkad", segs["THIRUVILWAMALA_PALAKKAD"]["distance_m"]),
    }

    roads = []
    def add_road(rid, name, xyz, dist):
        roads.append(dict(
            id="ROAD_PALAKKAD_" + rid,
            name=name,
            distance=round(float(dist), 2),
            xyz=xyz.round(3).tolist(),
        ))

    for key, (xyz, name, dist) in corridors.items():
        dec = decimate_xyz(xyz, max_step=12.0, tol=0.14)
        add_road(key, name, dec, dist)
        m_c = chain(xyz[:, [0, 2]])
        max_grade = float(np.max(np.abs(np.diff(xyz[:, 1]) / np.maximum(0.5, np.diff(m_c)))))
        print(f"  ROAD_PALAKKAD_{key:30s}: {m_c[-1]:7.1f}m game ({dist/1000:5.2f}km real), {len(dec):4d} pts, y=[{xyz[:,1].min():.2f},{xyz[:,1].max():.2f}], maxGrade={max_grade*100:.2f}%")

    # Build the 3 new compiled bus stands on the flattened West->East town pads
    term_file = ASSETS / "terminals.json"
    term_data = json.loads(term_file.read_text(encoding="utf8"))
    new_ids = {"ottapalam_bus_stand", "thiruvilwamala_bus_stand", "palakkad_bus_stand"}
    term_data["terminals"] = [t for t in term_data["terminals"] if t["id"] not in new_ids]

    stand_specs = [
        ("Ottapalam", "ഒറ്റപ്പാലം", corridors["SHORANUR_OTTAPALAM"][0], idx_ott_stand,
         ["Palakkad", "Shoranur", "Thiruvilwamala", "Thrissur"]),
        ("Thiruvilwamala", "തിരുവില്വാമല", corridors["WADAKKANCHERY_THIRUVILWAMALA"][0], idx_tvm_stand,
         ["Palakkad", "Ottapalam", "Chelakkara", "Wadakkanchery"]),
        ("Palakkad", "പാലക്കാട്", corridors["PALAKKAD_TOWN"][0], idx_pkd_stand,
         ["Ottapalam", "Shoranur", "Thiruvilwamala", "Kottayi", "Wadakkanchery"]),
    ]

    stand_centers = []
    for town, ml, xyz_road, idx_c, dests in stand_specs:
        if town == "Thiruvilwamala":
            # South->North (+Z) road, stand on East (+X) side, yaw=-pi/2: entry north (+8), exit south (-8)
            i_ent = idx_c + 8
            i_ext = idx_c - 8
            offset = np.array([46.0, 0.0, 0.0], dtype=np.float64)
        else:
            # West->East (+X) road, stand on North (+Z) side, yaw=0: entry west (-8), exit east (+8)
            i_ent = idx_c - 8
            i_ext = idx_c + 8
            offset = np.array([0.0, 0.0, 46.0], dtype=np.float64)
        prefix = town.upper() + "_TERMINAL_"
        spec = dict(
            id=town.lower() + "_bus_stand",
            englishName=town + " Bus Stand",
            malayalamName=ml + " ബസ് സ്റ്റാൻഡ്",
            town=town,
            bays=[
                dict(bayNumber=b, zone="PLATFORM_MAIN", destinations=[dests[(b - 1) % len(dests)]])
                for b in range(1, 11)
            ],
        )
        for action, k in [("entry", i_ent), ("exit", i_ext)]:
            gate = xyz_road[k] + offset
            gate[1] = xyz_road[idx_c, 1]
            spec[action + "Point"] = dict(zip("xyz", gate.round(3).tolist()))
            spec[action + "RoadId"] = "ROAD_PALAKKAD_" + prefix + action.upper()
            spec[action + "DirectionLabel"] = town + " " + action
            p = np.linspace(xyz_road[k], gate, 14)
            p[:, 1] = xyz_road[idx_c, 1]
            add_road(
                prefix + action.upper(),
                town + " Bus Stand " + action,
                p if action == "entry" else p[::-1],
                float(np.linalg.norm(offset)),
            )
        term_data["terminals"].append(spec)
        stand_centers.append((town, xyz_road[idx_c] + offset + np.array([32.0, 0.0, 24.5])))
        print(f"  Stand {town:15s}: entry={spec['entryPoint']}, exit={spec['exitPoint']}")

    term_file.write_text(json.dumps(term_data, ensure_ascii=False, indent=2), encoding="utf8")

    # Inject palakkadRoads cleanly into thrissur_osm_roads.json without disturbing existing roads or ghatRoads
    roads_file = ASSETS / "thrissur_osm_roads.json"
    roads_json = json.loads(roads_file.read_text(encoding="utf8"))
    roads_json["palakkadRoads"] = roads
    roads_file.write_text(json.dumps(roads_json, ensure_ascii=False, separators=(",", ":")), encoding="utf8")
    print(f"Updated {roads_file} with {len(roads)} palakkadRoads (preserved {len(roads_json.get('ghatRoads', []))} ghatRoads)")

    # Save profile.npz for terrain.py and settlements.py
    np.savez(
        RAW / "profile.npz",
        shor_utm=shor_utm,
        shor_dem=np.array([shor_dem]),
        so=corridors["SHORANUR_OTTAPALAM"][0],
        op=corridors["OTTAPALAM_PIRAYIRI"][0],
        pt=corridors["PALAKKAD_TOWN"][0],
        wt=corridors["WADAKKANCHERY_THIRUVILWAMALA"][0],
        to=corridors["THIRUVILWAMALA_OTTAPALAM"][0],
        tp=corridors["THIRUVILWAMALA_PALAKKAD"][0],
        idx_ott_stand=np.array([idx_ott_stand]),
        idx_tvm_stand=np.array([idx_tvm_stand]),
        idx_pkd_stand=np.array([idx_pkd_stand]),
    )

    # Compile kerala_bus_stands.bin + term_ground_with_ghat_boards.png
    subprocess.run([sys.executable, "tools/compile_kerala_bus_stands.py"], check=True)


if __name__ == "__main__":
    main()
