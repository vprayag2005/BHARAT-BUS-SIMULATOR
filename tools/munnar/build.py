"""Build the local service spine, terrain controls and standard stand inputs from the reviewed clip."""

import json, subprocess, sys
import numpy as np
from scipy.ndimage import gaussian_filter1d
from geo import project, sample, dem, raw, assets

d = json.loads((raw / "out.json").read_text())
nodes, lon, lat = np.array(d["path"]).T
source = np.stack(project.transform(lon, lat), axis=1)


def chain(p):
    return np.r_[0, np.cumsum(np.linalg.norm(np.diff(p, axis=0), axis=1))]


s = chain(source)


def at(n):
    return s[np.where(nodes == n)[0][0]]


ang = at(3683931761)
ner = at(1668644805)
kot = s[
    next(i for i, w in enumerate(d["edges"]) if d["ways"][str(w)].get("ref") == "NH85")
]
# Variable local scale. Lengthen bridge decks and town approaches, retain the ghat bend sequence.
scale = np.interp(s, [0, ang, ner - 1800, ner, s[-1]], [0.20, 0.20, 0.20, 0.43, 0.43])
# Source chainage windows flagged by the first curvature audit (metres from seam).
for apex in [
    66516,
    70013,
    74646,
    77254,
    86656,
    93726,
    95603,
    100835,
    115070,
    117433,
    117682,
]:
    scale = np.maximum(scale, np.interp(abs(s - apex), [0, 130, 245], [1.0, 1.0, 0.20]))
for w in [549017315, 276953642]:
    idx = np.where(np.array(d["edges"]) == w)[0]
    scale[(s >= s[idx.min()] - 45) & (s <= s[idx.max() + 1] + 45)] = 1
plan = np.vstack(
    ([2596.0, -5398.0], np.diff(source, axis=0) * scale[:-1, None])
).cumsum(axis=0)
length = chain(plan)
u = np.arange(0, length[-1], 2.0)
real = np.interp(u, length, s)
xy = sample(plan, length, u)


def blend(center, hard, soft, target):
    f = np.clip((np.abs(u - center) - hard) / soft, 0, 1)
    f = (f * f * (3 - 2 * f))[:, None]
    xy[:] = f * xy + (1 - f) * target


a = np.interp(ang, s, length)
# Standard interchange throat and hill-town street are adaptations, not surveyed gates.
blend(0, 45, 170, np.stack([2596 + 0 * u, -5398 - u], axis=1))
pa = xy[np.argmin(abs(u - a))].copy()
blend(a, 65, 130, pa + np.stack([0 * u, a - u], axis=1))
pm = xy[-1].copy()
blend(u[-1], 135, 170, pm + np.stack([u[-1] - u, 0 * u], axis=1))
xy = gaussian_filter1d(xy, 9, axis=0, mode="nearest")
xy[:20, 1] = -5398 - u[:20]
# Smooth at uniform playable spacing so a tight source apex cannot fold the inner shoulder.
for _ in range(5):
    m = chain(xy)
    real = np.interp(np.linspace(0, m[-1], len(m)), m, real)
    xy = sample(xy, m, np.linspace(0, m[-1], len(m)))
    xy[1:-1] = gaussian_filter1d(xy, 3.5, axis=0)[1:-1]
xy = sample(xy, chain(xy), np.linspace(0, chain(xy)[-1], len(u)))
m = chain(xy)
real = np.interp(m, np.linspace(0, m[-1], len(m)), real)
# Preserve the west-facing return near source km 70.09. Spread its two legs for
# bus off-tracking and blend a tangent semicircle into the original approaches.
apex = np.argmin(abs(real - 70090.64))
v = m - m[apex]
theta = np.clip(v / 19, -np.pi / 2, np.pi / 2)
turn = xy[apex] + np.stack(
    [
        19 * (1 - np.cos(theta)) + np.maximum(abs(v) - 19 * np.pi / 2, 0),
        19 * np.sin(theta),
    ],
    axis=1,
)
fade = np.clip((abs(v) - 31) / 85, 0, 1)
fade = (fade * fade * (3 - 2 * fade))[:, None]
xy = xy * fade + turn * (1 - fade)
# Give the existing return bends longer arcs and approaches without moving the
# town anchors. Apply the same radial map to both legs, including nearby bends.
for station, gain, spread in [
    (115132, 0.92, 116),
    (117428, 0.79, 104),
    (123996, 0.88, 138),
]:
    radial = xy - xy[np.argmin(abs(real - station))]
    weight = np.exp(-np.sum(radial**2, axis=1) / (2 * spread**2))
    xy += radial * (gain * weight[:, None])
# Restore the uniform frame spacing used by the elevation and swept-path audits.
stretched = chain(xy)
uniform = np.linspace(0, stretched[-1], round(stretched[-1] / np.mean(np.diff(m))) + 1)
xy = sample(xy, stretched, uniform)
real = np.interp(uniform, stretched, real)
# Blend out the compression on the neighbouring reverse curve.
soft = np.maximum.reduce([np.exp(-(((real - k) / 165) ** 2)) for k in (117060, 117700)])
xy += soft[:, None] * (gaussian_filter1d(xy, 6, axis=0) - xy)
m = chain(xy)
xy[:10, 0] = 2596.0
real[-1] = s[-1]
z = dem(sample(source, s, real))
y = gaussian_filter1d(z, 33)
y = np.maximum(0, (y - y[0]) * 0.31) * np.clip((real - ang - 500) / 3000, 0, 1)
y[-115:] = np.mean(y[-115:])
for j in range(1, len(y)):
    y[j] = np.clip(
        y[j], y[j - 1] - 0.084 * (m[j] - m[j - 1]), y[j - 1] + 0.084 * (m[j] - m[j - 1])
    )
# Keep each river deck above the surrounding lowland plane. Ease into a level
# span before fitting the final grade, leaving the surveyed plan view untouched.
for way in (276953642, 549017315):
    deck = np.flatnonzero(np.array(d["edges"]) == way)
    start, end = np.interp(s[[deck.min(), deck.max() + 1]], real, m)
    level = max(7.5, np.max(y[(m >= start) & (m <= end)]))
    y = np.maximum(y, level - 0.055 * np.maximum(0, np.maximum(start - m, m - end)))
y = gaussian_filter1d(y, 12) + 0.06
y[-85:] = y[-85]
xyz = np.stack([xy[:, 0], y, xy[:, 1]], axis=1)
roads = []


def add(id, name, p, dist):
    roads.append(
        dict(
            id="ROAD_GHAT_" + id,
            name=name,
            distance=round(float(dist), 2),
            xyz=p.round(3).tolist(),
        )
    )


ia = np.argmin(abs(real - ang))
ik = np.argmin(abs(real - kot))
# SH 1 leaves its short divided junction stub at the first tagged two-way way.
two_way = next(
    i
    for i, w in enumerate(d["edges"])
    if s[i] > ang
    and d["ways"][str(w)].get("ref") == "SH1"
    and d["ways"][str(w)].get("oneway") == "no"
)
cut = np.argmin(abs(real - s[two_way]))
for start, end, id, name in [
    (0, cut, "NH544", "NH 544 • Chalakudy – Angamaly"),
    (cut, ik, "CONNECTOR", "Angamaly – Malayattoor – Kothamangalam"),
    (ik, len(m) - 1, "NH85", "NH 85 • Neriamangalam – Adimali – Munnar"),
]:
    indices = [start]
    for j in range(start + 1, end):
        k = indices[-1]
        if (
            m[j] - m[k] > 10
            or np.linalg.norm(xy[j] - xy[k] - (j - k) * (xy[k + 1] - xy[k])) > 0.16
        ):
            indices.append(j)
    add(id, name, xyz[indices + [end]], real[end] - real[start])
file = assets / "terminals.json"
term = json.loads(file.read_text(encoding="utf8"))
term["terminals"] = [
    t
    for t in term["terminals"]
    if t["id"] not in ("angamaly_bus_stand", "munnar_bus_stand")
]
for town, ml, i, j, offset, destination in [
    ("Angamaly", "അങ്കമാലി", ia - 17, ia + 17, np.array([56.0, 0.0, 0.0]), "Munnar"),
    (
        "Munnar",
        "മൂന്നാർ",
        len(m) - 26,
        len(m) - 60,
        np.array([0.0, 0.0, 46.0]),
        "Angamaly",
    ),
]:
    prefix = town.upper() + "_TERMINAL_"
    spec = dict(
        id=town.lower() + "_bus_stand",
        englishName=town + " Bus Stand",
        malayalamName=ml + " ബസ് സ്റ്റാൻഡ്",
        town=town,
        bays=[
            dict(bayNumber=b, zone="PLATFORM_MAIN", destinations=[destination])
            for b in range(1, 11)
        ],
    )
    for action, k in [("entry", i), ("exit", j)]:
        gate = xyz[k] + offset
        spec[action + "Point"] = dict(zip("xyz", gate.round(3).tolist()))
        spec[action + "RoadId"] = "ROAD_GHAT_" + prefix + action.upper()
        spec[action + "DirectionLabel"] = town + " " + action
        p = np.linspace(xyz[k], gate, 14)
        add(
            prefix + action.upper(),
            town + " Bus Stand " + action,
            p if action == "entry" else p[::-1],
            np.linalg.norm(offset),
        )
    term["terminals"].insert(7 if town == "Angamaly" else 8, spec)
file.write_text(json.dumps(term, ensure_ascii=False, indent=2), encoding="utf8")
file = assets / "thrissur_osm_roads.json"
palakkad = json.loads(file.read_text(encoding="utf8")).get("palakkadRoads")
base = file.read_text(encoding="utf8").split(',\n  "ghatRoads":')[0].rstrip()
if base.endswith("}"):
    base = base[:-1].rstrip()
file.write_text(
    base
    + ',\n  "ghatRoads": '
    + json.dumps(roads, ensure_ascii=False, separators=(",", ":"))
    + (',\n  "palakkadRoads": ' + json.dumps(palakkad, ensure_ascii=False, separators=(",", ":")) if palakkad else "")
    + "\n}\n",
    encoding="utf8",
)
np.savez(
    raw / "profile.npz",
    xyz=xyz,
    real=real,
    m=m,
    z=z,
    source=source,
    s=s,
    scale=scale,
    ia=ia,
    ik=ik,
)
print(
    "length",
    s[-1],
    m[-1],
    "height",
    y.min(),
    y.max(),
    "grade",
    np.max(abs(np.diff(y) / np.diff(m))),
    [len(r["xyz"]) for r in roads],
)
print("sites", xyz[ia], xyz[-1], "min z clearance", xy[:, 1].max())
radius = 1 / np.maximum(
    abs(np.gradient(np.unwrap(np.arctan2(*np.gradient(xy, axis=0).T)), m)), 1e-10
)
print("minimum radius", radius.min(), real[radius.argmin()])
subprocess.run([sys.executable, "tools/compile_kerala_bus_stands.py"], check=True)
