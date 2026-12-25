"""Generate a triangulated DEM corridor with road constraints, cascade ledges and tea contours."""

import struct
import numpy as np
import json
from scipy.spatial import Delaunay, cKDTree
from geo import assets, raw, project, dem, sample
from settlements import build_sites

profile = np.load(raw / "profile.npz")
d = json.loads((raw / "out.json").read_text())
xyz, real, m, z, source, s, scale = [
    profile[key] for key in ("xyz", "real", "m", "z", "source", "s", "scale")
]
ia = int(profile["ia"])
xy = xyz[:, ::2]
y = xyz[:, 1]
rng = np.random.default_rng(54485)
grid = cKDTree(xy)
# Nested sampling without separate mesh edges. A single triangulation stitches all resolutions.
groups = [xy[::5]]
for spacing, near, far in [
    (10, 6, 32),
    (20, 32, 100),
    (46, 100, 280),
    (118, 280, 1050),
]:
    # Restrict sampling to the bounding boxes of corridor sections.
    blocks = []
    for j in range(0, len(xy), 240):
        sub = xy[j : j + 240]
        x0, z0 = np.floor((sub.min(axis=0) - far) / spacing).astype(int)
        x1, z1 = np.ceil((sub.max(axis=0) + far) / spacing).astype(int)
        blocks.append(np.mgrid[x0:x1, z0:z1].reshape(2, -1).T)
    q = np.unique(np.concatenate(blocks), axis=0) * spacing
    q = q + rng.uniform(-0.16, 0.16, q.shape) * spacing
    dist, idx = grid.query(q)
    groups.append(q[(dist >= near) & (dist < far) & (idx > ia) & (q[:, 1] < -5500)])
p = np.concatenate(groups)
dist, idx = grid.query(p)
offset = p - xy[idx]
local = sample(source, s, real[idx]) + offset / np.interp(real[idx], s, scale)[:, None]
relief = dem(local) - z[idx]
rise = np.clip((dist - 12) / 26, 0, 1)
rise = rise * rise * (3 - 2 * rise)
h = np.maximum(
    -0.08, y[idx] - 0.44 + rise * np.clip(relief * 0.36, -dist * 0.83, dist * 0.84)
)
# Smooth nearest-leg discontinuities in the projected DSM, preserving the road bench.
neighbours = cKDTree(p).query(p, k=8)[1]
for _ in range(2):
    h += rise * 0.52 * (h[neighbours].mean(axis=1) - h)
# Avoid any hillside crossing a gate, apron or the town approach.
for cx in [xy[ia], xy[-1] + [65, 40]]:
    mask = np.linalg.norm(p - cx, axis=1) < 145
    h[mask] = np.minimum(h[mask], y[grid.query(cx)[1]] - 0.23)
water = np.zeros(len(h), bool)
for way in [276953642, 549017315]:
    deck = np.where(np.array(d["edges"]) == way)[0]
    start, end = np.interp(s[[deck.min(), deck.max() + 1]], real, m)
    mid = (start + end) * 0.5
    k = np.argmin(abs(m - mid))
    tangent = xy[k + 3] - xy[k - 3]
    tangent /= np.linalg.norm(tangent)
    along = abs((p - xy[k]) @ tangent)
    channel = (along < (end - start) * 0.39) & (np.linalg.norm(p - xy[k], axis=1) < 190)
    h[channel] = max(0.16, y[k] - 6.2)
    water[channel] = True
mesh = Delaunay(p)
# Bound interpolated heights under the entire carriageway, including tight inside bends.
tangent = np.gradient(xy, axis=0)
right = tangent[:, ::-1] * [1, -1] / np.linalg.norm(tangent, axis=1)[:, None]
for lateral in (-7, -5, -3, 0, 3, 5, 7):
    query = xy + lateral * right
    ids = mesh.find_simplex(query)
    valid = ids >= 0
    faces_here = mesh.simplices[ids[valid]]
    t = mesh.transform[ids[valid]]
    uv = np.einsum("ijk,ik->ij", t[:, :2], query[valid] - t[:, 2])
    weights = np.column_stack([uv, 1 - uv.sum(axis=1)])
    excess = (h[faces_here] * weights).sum(axis=1) - y[valid] + 0.13
    high = excess > 0
    f = faces_here[high]
    np.minimum.at(h, f, h[f] - excess[high, None])
v = np.stack([p[:, 0], h, p[:, 1]], axis=1)
faces = mesh.simplices
faces = faces[
    np.max(np.linalg.norm(p[faces] - p[np.roll(faces, 1, axis=1)], axis=2), axis=1)
    < 380
]
faces = faces[(dist[faces].max(axis=1) < 70) | (dist[faces].min(axis=1) > 15)]
# Narrow- and broad-leaf planting zones are proxies, not property boundaries.
tea = (
    (real[idx] > 108000)
    & (real[idx] < 124000)
    & (dist > 18)
    & (dist < 150)
    & (np.sin(p[:, 0] / 64) + np.cos(p[:, 1] / 87) > 0.18)
)
# Jittered woodland cells are independent of mesh resolution. Root each tree
# on the exact rendered triangle, leaving the tea, river and terminal views open.
groves = []
terminal = next(
    t
    for t in json.loads((assets / "terminals.json").read_text(encoding="utf8"))[
        "terminals"
    ]
    if t["id"] == "munnar_bus_stand"
)
apron = terminal["apronBounds"]
gate_x = [terminal[key]["x"] for key in ("entryPoint", "exitPoint")]
for spacing, near, far in [(7, 11, 36), (12, 36, 82), (23, 82, 160)]:
    blocks = []
    for j in range(ia, len(xy), 140):
        sub = xy[j : j + 140]
        x0, z0 = np.floor((sub.min(axis=0) - far) / spacing).astype(int)
        x1, z1 = np.ceil((sub.max(axis=0) + far) / spacing).astype(int)
        blocks.append(np.mgrid[x0:x1, z0:z1].reshape(2, -1).T)
    q = np.unique(np.concatenate(blocks), axis=0)
    q = (q + rng.uniform(-0.33, 0.33, q.shape)) * spacing
    radius, nearest = grid.query(q)
    km = real[nearest] / 1000
    chance = np.where(km < 65, 0.21, np.where(km < 107, 0.87, 0.61))
    chance *= np.where((km > 94) & (km < 100), 0.4, 1.0)
    take = (radius > near) & (radius < far) & (km > 14)
    # The two gate lanes run south from the apron to NH 85. Keep the tree crowns
    # outside both lanes and keep the full apron and pedestrian perimeter clear.
    x, north = q.T
    yard = (x > apron["minX"] - 10) & (x < apron["maxX"] + 10)
    yard &= (north > apron["minZ"] - 12) & (north < apron["maxZ"] + 10)
    gates = np.minimum(abs(x - gate_x[0]), abs(x - gate_x[1])) < 14
    gates &= (north >= apron["minZ"] - 60) & (north <= apron["minZ"])
    take &= ~(yard | gates)
    take &= rng.random(len(q)) < chance
    q = q[take]
    ids = mesh.find_simplex(q)
    f = mesh.simplices[ids]
    keep = (ids >= 0) & ~(water[f] | tea[f]).any(axis=1)
    q, f = q[keep], f[keep]
    t = mesh.transform[ids[keep]]
    uv = np.einsum("ijk,ik->ij", t[:, :2], q - t[:, 2])
    base = (h[f] * np.column_stack([uv, 1 - uv.sum(axis=1)])).sum(axis=1)
    groves.append(np.column_stack([q[:, 0], base, q[:, 1]]))
trees = np.concatenate(groves)
extra = []


def quad(a, b, c, e, col):
    extra.extend([(a, b, c, col), (a, c, e, col)])


plots = build_sites(xy, y, real, m, mesh, h, water, quad)
roots = cKDTree(trees[:, ::2])
keep = np.ones(len(trees), dtype=bool)
for center, across, outward, hw, hd in plots:
    ids = roots.query_ball_point(center, np.hypot(hw + 6, hd + 16))
    delta = trees[ids, ::2] - center
    keep[ids] &= (abs(delta @ across) > hw + 6) | (abs(delta @ outward) > hd + 16)
# Keep both sides of the commercial blocks open from pavement through backyards.
_, road_index = grid.query(trees[:, ::2])
for start, end in [
    (1610, 3090),
    (9500, 10090),
    (26850, 27370),
    (m[-1] - 745, m[-1] + 1),
]:
    keep &= ~(
        (m[road_index] >= start)
        & (m[road_index] < end)
        & (np.linalg.norm(trees[:, ::2] - xy[road_index], axis=1) < 53)
    )
trees = trees[keep]
print("plots", len(plots))
# Stitch contour fragments before resampling so row ends taper into the field.
links = {}
points = {}
# Intersect slope triangles with horizontal planes. Gaps between fields form tracks.
for f in faces[tea[faces].all(axis=1) & (dist[faces].max(axis=1) < 49)]:
    a, b, c = v[f[np.argsort(h[f])]]
    for height in np.arange(np.ceil(a[1] / 1.15) * 1.15, c[1], 1.15):
        l = a + (c - a) * ((height - a[1]) / (c[1] - a[1]))
        u, w = (a, b) if height < b[1] else (b, c)
        r = u + (w - u) * ((height - u[1]) / max(1e-5, w[1] - u[1]))
        akey, bkey = (tuple(np.round(q, 4)) for q in (l, r))
        if akey == bkey:
            continue
        points[akey], points[bkey] = l, r
        links.setdefault(akey, set()).add(bkey)
        links.setdefault(bkey, set()).add(akey)
tea_rng = np.random.default_rng(2846)
for first in sorted(links, key=lambda k: (len(links[k]), k)):
    if not links[first]:
        continue
    path = [points[first]]
    current = first
    while links[current]:
        nxt = min(links[current])
        links[current].remove(nxt)
        links[nxt].remove(current)
        path.append(points[nxt])
        current = nxt
    path = np.array(path)
    length = np.r_[0, np.cumsum(np.linalg.norm(np.diff(path, axis=0), axis=1))]
    if length[-1] < 1.25:
        continue
    # Alternating broad crowns and pinched gaps suggest individual tea bushes.
    count = max(2, 2 * int(np.ceil(length[-1] / 2.35)))
    knots = np.linspace(0, length[-1], count + 1)
    knots[1:-1] += tea_rng.uniform(-0.12, 0.12, count - 1)
    centers = np.column_stack([np.interp(knots, length, axis) for axis in path.T])
    across = np.cross(np.gradient(centers, axis=0), [0, 1, 0])
    across /= np.maximum(np.linalg.norm(across, axis=1)[:, None], 1e-4)
    for j, (q, side) in enumerate(zip(centers, across)):
        q = q + side * tea_rng.uniform(-0.17, 0.17)
        broad = j % 2 == 1
        width = (0.84 if broad else 0.55) * tea_rng.uniform(0.84, 1.18)
        up = (0.86 if broad else 0.63) + tea_rng.uniform(-0.12, 0.12)
        if j in (0, count):
            width, up = 0.08, 0.05
        ring = [
            q + side * x * width + [0, v, 0]
            for x, v in [
                (-1, -0.36),
                (-0.78, up * 0.75),
                (0, up),
                (0.78, up * 0.75),
                (1, -0.36),
            ]
        ]
        if j:
            for k, col in enumerate([0x263D1D, 0x58752F, 0x486927, 0x263D1D]):
                quad(last[k], last[k + 1], ring[k + 1], ring[k], col)
        last = ring
# Source side of road from OSM waterfall nodes. Sculpt separate rock and water profiles.
for lon, lat, steps, width, base in [
    (76.8298745, 10.0541203, 7, 14, 14),
    (76.8395362, 10.046571, 4, 10, 35),
]:
    loc = np.array(project.transform(lon, lat))
    k = np.argmin(np.linalg.norm(source - loc, axis=1))
    i = np.argmin(abs(real - s[k]))
    along = xy[i + 3] - xy[i - 3]
    along /= np.linalg.norm(along)
    away = np.array([-along[1], along[0]])
    away *= np.sign(away @ (loc - source[k]))

    def point(x, depth, up):
        q = xy[i] + x * along + depth * away
        return np.array([q[0], y[i] + up, q[1]])

    # A weathered escarpment wraps around the channel. At bends, trim the
    # outcrop before any upper or lower leg of the road, not just this station.
    height = 35 if steps == 7 else 43
    run = 30 if steps == 7 else 18

    def rock_face(x, t):
        lip = np.sin(steps * 2 * np.pi * t + 0.26 * x + 0.75 * np.sin(0.82 * x + 4 * t))
        recess = (
            0.62 * np.sin(1.3 * x + t * 14)
            + 0.83 * np.cos(0.54 * x - t * 8)
            + 0.21 * np.sin(3 * x + 17 * t)
        )
        return base + run * t + lip * 0.83 + recess

    def patch(a, b, c, d, color):
        corners = np.array([a, b, c, d])
        if grid.query(corners[:, ::2])[0].min() >= 10:
            quad(a, b, c, d, color)

    def ridge(x, t):
        rim = np.clip(abs(x) / (width * 3.1), 0, 1)
        w = np.clip((abs(x) - width * 0.58) / (width * 1.6), 0, 1)
        depth = rock_face(x, t) + 1.5 - 5 * w + max(0, t - 1) * 44
        up = height * t if t <= 1 else height - (t - 1) * 118
        up += w * (
            6 * np.sin(x * 0.23) + 3 * np.sin(x * 0.57 + 4 * t) + 1.2 * np.cos(x * 2.5)
        )
        up -= 52 * rim**4
        return point(x, depth, up)

    for j, t in enumerate(np.r_[np.linspace(-0.22, 1, 38), 1.04, 1.12, 1.26, 1.45]):
        row = []
        for u, x in enumerate(np.linspace(-3.1 * width, 3.1 * width, 67)):
            row.append(
                ridge(x + rng.uniform(-0.48, 0.48), t + rng.uniform(-0.013, 0.013))
            )
            if u and j:
                stone = [0x4E5044, 0x48473D, 0x434537, 0x5B594E]
                if (
                    abs(x) > width * 0.67
                    and np.cos(x * 0.53 + t * 13) + np.sin(t * 22 - x * 0.28) > 0.12
                ):
                    stone = [0x394A24, 0x3C4C32, 0x313F24]
                patch(last[u - 1], last[u], row[u], row[u - 1], int(rng.choice(stone)))
        last = row

    # Winding braids fan out, merge and separate around rock ribs. A crest
    # changes phase across the face, so sheets never end on a common seam.
    for stream in range(19):
        center = rng.normal(0, width * 0.255)
        phase = rng.uniform(0, 6.28)
        size = rng.uniform(0.16, 1.04)
        for j, t in enumerate(np.linspace(-0.028, 1.01, 54)):
            swell = np.sin(phase + t * 15)
            x = center * (1.15 - 0.59 * t) + 1.78 * np.sin(t * 7) + swell * 0.46
            spread = size * (1.07 - 0.45 * t + 0.31 * np.cos(phase + 21 * t))
            depth = rock_face(x, t) + 0.24 * np.sin(phase + 9 * t) - 0.18
            up = height * t + 0.27 * swell
            left = point(x - spread, depth, up)
            stream_right = point(
                x + spread, depth + 0.24 * np.sin(j * 0.73 + phase), up + 0.17
            )
            if j:
                patch(prev_l, prev_r, stream_right, left, 0xB3CCCA)
                if (depth - prev_depth > 1.15 and rng.random() < 0.42) or j == 2:
                    patch(
                        point(x - spread * 1.4, depth - 0.8, up - 0.52),
                        point(x + spread * 0.78, depth - 1.05, up - 0.45),
                        stream_right,
                        left,
                        0xDCE9E6,
                    )
            prev_l, prev_r, prev_depth = left, stream_right, depth
    # Scattered outcrops interrupt the spray without rectangular stair risers.
    for _ in range(112):
        t = rng.uniform(-0.03, 1.01)
        x = rng.uniform(-width * 1.47, width * 1.47)
        depth = rock_face(x, t) + 0.6
        radius = rng.uniform(0.36, 1.65) * (1 if abs(x) < width * 0.5 else 1.6)
        color = int(rng.choice([0x393D36, 0x37362D, 0x525244, 0x414C32]))
        for j, lat in enumerate((-0.5, -0.27, 0.16, 0.5)):
            ring = []
            for angle in np.linspace(0, 2 * np.pi, 7)[:-1]:
                r = np.cos(lat * np.pi) * radius * rng.uniform(0.8, 1.22)
                ring.append(
                    point(
                        x + r * np.cos(angle),
                        depth + r * np.sin(angle),
                        t * height + radius * lat * 1.55,
                    )
                )
            if j:
                for col in range(6):
                    patch(last[col - 1], last[col], ring[col], ring[col - 1], color)
            last = ring

# Deck fascia, crossheads and piers follow each crossing's local tangent.
for way in (276953642, 549017315):
    span = np.flatnonzero(np.array(d["edges"]) == way)
    start, end = np.interp(s[[span.min(), span.max() + 1]], real, m)

    def section(station, half, below):
        j = np.searchsorted(m, station)
        q = xy[j] + half * right[j]
        return np.array([q[0], y[j] - below, q[1]])

    for a in np.arange(start, end, 6):
        b = min(end, a + 6)
        for side in (-1, 1):
            half = 5.78 * side
            quad(
                section(a, half, 0.08),
                section(b, half, 0.08),
                section(b, half, 0.98),
                section(a, half, 0.98),
                0x69675F,
            )
        quad(
            section(a, -5.78, 0.98),
            section(a, 5.78, 0.98),
            section(b, 5.78, 0.98),
            section(b, -5.78, 0.98),
            0x4A4941,
        )
    for a in np.arange(start + 13, end - 5, 24):
        for w, top, bottom in [(5.6, 0.95, 1.66), (3.6, 1.65, 8.5)]:
            edges = [(a - 1, -w), (a + 1, -w), (a + 1, w), (a - 1, w)]
            for u, vv in zip(edges, edges[1:] + edges[:1]):
                quad(
                    section(*u, top),
                    section(*vv, top),
                    section(*vv, bottom),
                    section(*u, bottom),
                    0x757168,
                )
with (assets / "ghat_relief.bin").open("wb") as out:
    out.write(struct.pack("<4sII", b"GHT1", len(trees), len(faces) + len(extra)))
    trees.astype("<f4").tofile(out)

    def triangle(a, b, c, col):
        out.write(struct.pack("<9fI", *a, *b, *c, col))

    for f in faces:
        col = (
            0x496C60
            if water[f].all()
            else (
                0x657442
                if tea[f].any()
                else 0x445535 if np.ptp(h[f]) < 25 else 0x585944
            )
        )
        triangle(*v[f], col)
    for face in extra:
        triangle(*face)
print(len(faces), len(extra), len(trees))
