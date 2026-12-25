"""Static alignment review. Distances in metres. Uses build.py output before Kotlin refinement."""

import csv, json
from pathlib import Path
import numpy as np
from scipy.signal import find_peaks
from scipy.spatial import cKDTree

raw = Path("data/raw/munnar")
out = Path("docs/reports/munnar")
out.mkdir(exist_ok=True, parents=True)
p = np.load(raw / "profile.npz")
s, m, real, xyz, source, z = [p[k] for k in ("s", "m", "real", "xyz", "source", "z")]
xy = xyz[:, ::2]
heading = np.unwrap(np.arctan2(*np.gradient(xy, axis=0).T))
curvature = np.gradient(heading, m)
grade = np.gradient(xyz[:, 1], m)

waydata = {}
for name in ["out", "back"]:
    d = json.loads((raw / (name + ".json")).read_text())
    waydata[name] = dict(ways=d["ways"], restrictions=d["restrictions"])
    seq = []
    for i, w in enumerate(d["edges"]):
        if not seq or seq[-1][0] != w:
            seq.append([w, d["path"][i][0], None])
        seq[-1][2] = d["path"][i + 1][0]
    waydata[name]["orderedWayFromTo"] = seq
(out / "ways.json").write_text(
    json.dumps(waydata, ensure_ascii=False, indent=1), encoding="utf8"
)
d = json.loads((raw / "out.json").read_text())
with (out / "profile.csv").open("w", newline="") as stream:
    writer = csv.writer(stream)
    writer.writerow(
        [
            "node",
            "lon",
            "lat",
            "real_m",
            "game_m",
            "source_dsm_m",
            "x",
            "y",
            "z",
            "grade_pct",
            "way",
        ]
    )
    for i, (node, x, y) in enumerate(d["path"]):
        j = np.searchsorted(real, s[i]).clip(0, len(m) - 1)
        writer.writerow(
            [
                node,
                x,
                y,
                round(s[i], 1),
                round(m[j], 1),
                round(z[j], 1),
                *xyz[j].round(2),
                round(grade[j] * 100, 2),
                d["edges"][min(i, len(s) - 2)],
            ]
        )
# Approximate lane-centred sweep at 15 km/h. Use game effective wheelbase, collision spine,
# and a separate full-length body rectangle. This is a geometric screen, not a drive test.
tree = cKDTree(xy)
tangent = np.stack([np.sin(heading), np.cos(heading)], axis=1)
right = np.stack([tangent[:, 1], -tangent[:, 0]], axis=1)


def clear(direction):
    centre = xy - direction * right * 2.4
    limits = []
    for longitudinal in (-4.2, 0.0, 4.2):
        pts = centre + tangent * longitudinal
        limits.append(4.8 - tree.query(pts)[0] - 1.24)
    for longitudinal in (-6.0, 6.0):
        for lateral in (-1.24, 1.24):
            pts = centre + tangent * longitudinal + right * lateral
            limits.append(4.8 - tree.query(pts)[0])
    return np.min(limits, axis=0)


forward, reverse = clear(1), clear(-1)
with (out / "bends.csv").open("w", newline="") as stream:
    writer = csv.writer(stream)
    writer.writerow(
        [
            "way",
            "source_m",
            "game_m",
            "approach_m",
            "exit_m",
            "outward_turn",
            "radius_m",
            "heading_change_deg",
            "grade_pct",
            "steer_deg_at_15kmh",
            "forward_edge_clearance_m",
            "reverse_edge_clearance_m",
        ]
    )
    for i in find_peaks(abs(curvature), distance=15, height=1 / 65)[0]:
        if i < int(p["ik"]):
            continue
        a = b = i
        while a > 0 and curvature[a - 1] * np.sign(curvature[i]) > 0.004:
            a -= 1
        while b < len(m) - 1 and curvature[b + 1] * np.sign(curvature[i]) > 0.004:
            b += 1
        turn = np.degrees(heading[b] - heading[a])
        w = d["edges"][np.searchsorted(s, real[i]) - 1]
        writer.writerow(
            [
                w,
                round(real[i], 1),
                round(m[i], 1),
                round(m[a], 1),
                round(m[b], 1),
                "right" if turn > 0 else "left",
                round(1 / abs(curvature[i]), 2),
                round(turn, 1),
                round(grade[i] * 100, 2),
                round(np.degrees(np.arctan(5.15 * abs(curvature[i]))), 1),
                round(forward[a : b + 1].min(), 2),
                round(reverse[a : b + 1].min(), 2),
            ]
        )
print(
    "source DSM",
    z.min(),
    z.max(),
    "NH85 screen margins",
    forward[int(p["ik"]) : -5].min(),
    reverse[int(p["ik"]) : -5].min(),
)
print("departure chainage", m[int(p["ia"])], "Kothamangalam", m[int(p["ik"])])
# Geographic review plots use centreline geometry only. No basemap or screenshot pixels.
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import Polygon,Rectangle

fig, axes = plt.subplots(3,1,figsize=(13,9),layout="constrained",gridspec_kw={"height_ratios":[2,1,1]})
sx=(source-source[0])/1000
gx=(xy-xy[0])/1000
ax=axes[0]
ax.plot(*sx.T,lw=1.4,color="#455569",label="OSM in UTM 43N")
ax.plot(*(gx*(sx[-1,0]/gx[-1,0])).T,lw=1.3,color="#08825a",label="Game alignment scaled to the same eastward span")
ax.set_aspect("equal",adjustable="datalim")
ax.set_ylabel("North (km)")
ax.set_xlabel("East from Chalakudy (km)")
ax.set_title("Angamaly–Munnar   /   corridor fit from the Chalakudy seam",loc="left",fontweight="bold")
ax.legend(frameon=False,loc="lower left")
for km,name in [(11.819,"Angamaly"),(45.043,"Nellikuzhi"),(68.8,"Periyar"),(79.462,"Cheeyappara"),(97.439,"Adimali"),(126.808,"Munnar")]:
    pt=sx[abs(s-km*1000).argmin()]
    ax.scatter(*pt,color="#152739",s=14)
    ax.annotate(name,pt,xytext=(0,9),textcoords="offset points",ha="center",fontsize=8)
axes[1].plot(real/1000,z,label="GLO-30 surface (m)",color="#455569",lw=.9)
axes[1].plot(real/1000,xyz[:,1],label="Engineered road (game m)",color="#08825a",lw=1.5)
axes[1].legend(frameon=False)
axes[1].set_xlabel("Source distance from seam (km)")
axes[1].set_ylabel("Height (m)")
axes[2].plot(m/1000,grade*100,color="#b45309",lw=1)
axes[2].set_ylabel("Grade (%)")
axes[2].set_xlabel("Game distance from seam (km)")
for ax in axes:
    ax.spines[['top','right']].set_visible(False)
    ax.grid(color="#c9d4da",alpha=.45)
fig.savefig(out/'alignment.png',dpi=140)
fig,axes=plt.subplots(1,2,figsize=(13,6),layout='constrained')
manifest=json.loads(Path('app/src/main/assets/terminals.json').read_text(encoding='utf8'))
roads=json.loads(Path('app/src/main/assets/thrissur_osm_roads.json').read_text(encoding='utf8'))['ghatRoads']
for t,ax in zip(manifest['terminals'][-2:],axes):
    ax.set_aspect('equal')
    ax.set_title(t['englishName']+'   /   game layout',fontweight='bold')
    ax.add_patch(Polygon([(q['x'],q['z']) for q in t['plotPolygon']],fc='#e4eae5',ec='#285b54'))
    for bay in t['bays']:
        x,y=bay['cx'],bay['cz']
        ax.add_patch(Rectangle((x-2.1,y-7),4.2,14,angle=-np.degrees(bay['headingRad']),rotation_point='center',fc='#9cc5b4',ec='white'))
        ax.text(x,y,str(bay['bayNumber']),ha='center',va='center',fontsize=8)
    for key in ['entry','exit']:
        r=next(r for r in roads if r['id']==t[key+'RoadId'])
        q=np.array(r['xyz'])[:,::2]
        ax.plot(*q.T,lw=12,color='#bed1df')
        ax.annotate('',xy=q[-1],xytext=q[0],arrowprops=dict(arrowstyle='->',lw=2,color='#274c62'))
        ax.annotate(key,xy=q[6],xytext=(6,9),textcoords='offset points')
    ax.ticklabel_format(style='plain',useOffset=False)
    ax.set_xlabel('World X (m)')
    ax.set_ylabel('World Z (m)')
    ax.spines[['top','right']].set_visible(False)
fig.suptitle("Terminal circulation    /    inferred gates and ten game bays per stand")
fig.savefig(out/'stands.png',dpi=130)
