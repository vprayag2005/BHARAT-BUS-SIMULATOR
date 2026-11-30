"""Fit coach trim to the compiled Hino shell and export the unchanged HRM4 layout.

blender -b -t 8 --python tools/blender/detail_hino_rm2_coach.py -- BUILD_DIR ASSET_DIR
Run compile_hino_rm2_android_mesh.py --output-dir BUILD_DIR first.
"""

import itertools
import math
import struct
import sys
from pathlib import Path

import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree


MESH_NAME = "hino_rm2_real_mesh.bin"
HEADER = struct.Struct("<4s4I")
VERTEX = np.dtype([
    ("pos", "<f4", 3), ("normal", "<f4", 3), ("uv", "<f4", 2),
    ("color", "u1", 4), ("tags", "u1", 4), ("bias", "<f4"),
])
DARK = (24, 29, 36)
STEEL = (124, 135, 146)
BRIGHT = (202, 211, 222)
OYSTER = (219, 222, 224)
HEAD_UV = (0.02, 0.08, 0.034, 0.168)
TAIL_UV = (0.02, 0.08, 0.235, 0.365)
AMBER_UV = (0.02, 0.08, 0.435, 0.565)


def load_mesh(path):
    data = path.read_bytes()
    magic, vertex_count, opaque, double, glass = HEADER.unpack_from(data)
    if magic != b"HRM4" or len(data) != HEADER.size + vertex_count * VERTEX.itemsize + 4 * (opaque + double + glass):
        raise ValueError(f"Invalid HRM4 mesh: {path}")
    vertices = np.frombuffer(data, VERTEX, vertex_count, HEADER.size)
    indices = np.frombuffer(data, "<u4", offset=HEADER.size + vertex_count * VERTEX.itemsize)
    groups = np.split(indices.reshape(-1, 3), (opaque // 3, (opaque + double) // 3))
    return vertices, groups


def save_mesh(path, vertices, groups):
    if not np.isfinite(vertices["pos"]).all() or any(
        len(group) and group.max() >= len(vertices) for group in groups
    ):
        raise ValueError(f"Invalid generated data for {path}")
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("wb") as out:
        out.write(HEADER.pack(b"HRM4", len(vertices), *(group.size for group in groups)))
        out.write(vertices.tobytes())
        for group in groups:
            out.write(np.asarray(group, dtype="<u4").tobytes())
    print(f"{path.name}: {sum(len(group) for group in groups):,} triangles", flush=True)


class Coach:
    def __init__(self, vertices, groups):
        self.base = vertices
        self.groups = groups
        self.points = []
        self.tris = []
        opaque = groups[0]
        skin = vertices["tags"][opaque[:, 0], 1] == 0
        self.shell = BVHTree.FromPolygons(vertices["pos"], opaque[skin].tolist(), all_triangles=True)
        self.glass = BVHTree.FromPolygons(vertices["pos"], groups[2].tolist(), all_triangles=True)

    def fit(self, axis, sign, u, v, lift=0.0, glass=False):
        point = [0.0, 0.0, 0.0]
        point[axis] = sign * 8
        a, b = ((2, 1), (0, 2), (0, 1))[axis]
        point[a], point[b] = u, v
        ray = [0.0, 0.0, 0.0]
        ray[axis] = -sign
        hull = self.glass if glass else self.shell
        location = hull.ray_cast(Vector(point), Vector(ray))[0]
        if location is not None:
            location[axis] += sign * lift
        return location

    def surface(self, points, normals, faces, material, color, part=0, door=0, uv=None):
        offset = len(self.base) + len(self.points)
        texture = uv if uv is not None else [(0.5, 0.5)] * len(points)
        for p, n, st in zip(points, normals, texture, strict=True):
            self.points.append((p, n, st, (*color, 255), (part, material, door, 0), 0.0))
        for a, b, c in faces:
            p, q, r = (Vector(points[i]) for i in (a, b, c))
            if (r - p).cross(q - p).dot(Vector(normals[a]) + Vector(normals[b]) + Vector(normals[c])) < 0:
                b, c = c, b
            self.tris.append((offset + a, offset + b, offset + c))

    def strip(self, axis, sign, bounds, lift, material, color, *, part=0, door=0,
              glass=False, uv=None, width_steps=12, height_steps=2):
        u0, u1, v0, v1 = bounds
        points, texture = [], []
        for j, i in itertools.product(range(height_steps + 1), range(width_steps + 1)):
            s, t = i / width_steps, j / height_steps
            p = self.fit(axis, sign, u0 + (u1 - u0) * s, v0 + (v1 - v0) * t, lift, glass)
            if p is None:
                return
            points.append(p)
            if uv:
                a, b, c, d = uv
                texture.append((a + (b - a) * s, d + (c - d) * t))
        faces = []
        for j, i in itertools.product(range(height_steps), range(width_steps)):
            a = j * (width_steps + 1) + i
            b = a + width_steps + 1
            faces.extend(((a, a + 1, b), (a + 1, b + 1, b)))
        normal = [0, 0, 0]
        normal[axis] = sign
        self.surface(points, [normal] * len(points), faces, material, color, part, door, texture or None)

    def tube(self, path, radius, material, color, *, part=0, door=0, sides=8, uv=None):
        path = list(map(Vector, path))
        points, normals, faces, texture = [], [], [], []
        for j, p in enumerate(path):
            tangent = (path[min(len(path) - 1, j + 1)] - path[max(0, j - 1)]).normalized()
            ref = Vector((0, 1, 0)) if abs(tangent.y) < 0.9 else Vector((0, 0, 1))
            u = tangent.cross(ref).normalized()
            v = tangent.cross(u)
            for i in range(sides):
                a = i * math.tau / sides
                n = math.cos(a) * u + math.sin(a) * v
                points.append(p + radius * n)
                normals.append(n)
                if uv:
                    texture.append((uv[0], uv[2]))
        for j, i in itertools.product(range(len(path) - 1), range(sides)):
            a = j * sides + i
            b = j * sides + (i + 1) % sides
            faces.extend(((a, b, a + sides), (b, b + sides, a + sides)))
        self.surface(points, normals, faces, material, color, part, door, texture or None)
        for center, start, normal in ((path[0], 0, (path[0] - path[1]).normalized()),
                                      (path[-1], len(points) - sides, (path[-1] - path[-2]).normalized())):
            ring = points[start:start + sides]
            cap = [(0, 1 + i, 1 + (i + 1) % sides) for i in range(sides)]
            cap_uv = [(uv[0], uv[2])] * (sides + 1) if uv else None
            self.surface([center, *ring], [normal] * (sides + 1), cap, material, color, part, door, cap_uv)

    def fitted_trim(self, axis, sign, positions, lift, radius, material, color, **kwargs):
        path = [self.fit(axis, sign, u, v, lift, kwargs.get("glass", False)) for u, v in positions]
        if all(p is not None for p in path):
            self.tube(path, radius, material, color, part=kwargs.get("part", 0), door=kwargs.get("door", 0))

    def ellipsoid(self, center, radii, material, color, *, part=0, rings=10, segments=24, uv=None):
        points, normals, faces, texture = [], [], [], []
        for j in range(rings + 1):
            theta = math.pi * j / rings
            for i in range(segments):
                phi = math.tau * i / segments
                d = Vector((math.sin(theta) * math.cos(phi), math.cos(theta), math.sin(theta) * math.sin(phi)))
                points.append(tuple(center[k] + d[k] * radii[k] for k in range(3)))
                normals.append(Vector(tuple(d[k] / radii[k] for k in range(3))).normalized())
                if uv is not None:
                    a, b, c, e = uv
                    texture.append((a + (b - a) * (0.5 + 0.5 * d.x), c + (e - c) * (0.5 - 0.5 * d.y)))
        for j, i in itertools.product(range(rings), range(segments)):
            a = j * segments + i
            b = j * segments + (i + 1) % segments
            if j > 0:
                faces.append((a, a + segments, b))
            if j < rings - 1:
                faces.append((b, a + segments, b + segments))
        self.surface(points, normals, faces, material, color, part, uv=texture or None)

    def front(self):
        for y in (0.449, 0.486, 0.523, 0.560):
            self.fitted_trim(2, 1, [(x, y) for x in np.linspace(-0.48, 0.48, 23)],
                             0.009, 0.008, 2, STEEL)
        for s in (-1, 1):
            x = s * 0.88
            base = self.fit(2, 1, x, 0.861)
            if base is not None:
                z = min(base.z + 0.034, 5.751)
                self.ellipsoid((x, 0.861, z), (0.101, 0.080, 0.036), 1, DARK)
                self.ellipsoid((x, 0.861, z + 0.021), (0.077, 0.060, 0.025), 2, BRIGHT)
                self.ellipsoid((x, 0.861, z + 0.038), (0.053, 0.046, 0.023), 3, OYSTER, part=1, uv=HEAD_UV)
            base = self.fit(2, 1, s * 0.815, 0.550)
            if base is not None:
                self.ellipsoid(base + Vector((0, 0, 0.012)), (0.079, 0.052, 0.032), 1, DARK)
                self.ellipsoid(base + Vector((0, 0, 0.031)), (0.045, 0.032, 0.019), 3, BRIGHT, part=1, uv=HEAD_UV)
            a, b = sorted((s * 0.68, s * 0.99))
            self.strip(2, 1, (a, b, 0.997, 1.014), 0.014, 3, BRIGHT, part=1, uv=HEAD_UV)

    def rear(self):
        for y in np.linspace(1.157, 1.525, 10):
            self.fitted_trim(2, -1, [(x, y) for x in np.linspace(-0.54, 0.54, 23)],
                             0.009, 0.009, 1, (46, 49, 54))
        for y in np.linspace(2.21, 3.02, 12):
            self.fitted_trim(2, -1, [(x, y) for x in np.linspace(-0.82, 0.82, 23)],
                             0.002, 0.0008, 1, (124, 91, 64), glass=True)
        self.fitted_trim(2, -1, [(0.12, 2.14), (-0.31, 2.23), (-0.61, 2.27)],
                         0.012, 0.010, 1, DARK, glass=True)
        self.fitted_trim(2, -1, [(-0.19, 2.234), (-0.44, 2.262), (-0.73, 2.302)],
                         0.016, 0.008, 1, DARK, glass=True)
        for y in (0.761, 0.836, 0.91):
            for s in (-1, 1):
                a, b = sorted((s * 0.94, s * 1.08))
                self.strip(2, -1, (a, b, y, y + 0.024), 0.022, 4, BRIGHT, part=2, uv=TAIL_UV)
        for side in (0.63, 0.83):
            self.fitted_trim(2, -1, [(side, y) for y in np.linspace(0.80, 1.64, 17)],
                             0.046, 0.011, 2, STEEL)
        for y in np.linspace(0.86, 1.57, 6):
            self.fitted_trim(2, -1, [(x, y) for x in np.linspace(0.63, 0.83, 5)],
                             0.046, 0.009, 2, STEEL)

    def sides_and_roof(self):
        for s in (-1, 1):
            for z in (-4.86, -1.74, 0.48, 3.69):
                self.strip(0, s, (z - 0.074, z + 0.074, 0.563, 0.596), 0.009, 6, OYSTER,
                           part=0, uv=AMBER_UV, width_steps=3)
            for z in (-1.93, -0.93, 0.13, 1.26):
                self.fitted_trim(0, s, [(z - 0.039, 0.568), (z + 0.039, 0.568)], 0.008, 0.010, 2, STEEL)
            for z in (0.93, -0.39, -1.71, -3.03):
                self.fitted_trim(0, s, [(q, 2.54) for q in np.linspace(z - 0.36, z + 0.51, 13)],
                                 0.004, 0.004, 1, DARK, glass=True)
            for z in (3.0, -2.8):
                arc = [(z + 0.591 * math.cos(a), 0.52 + 0.591 * math.sin(a))
                       for a in np.linspace(0.28, math.pi - 0.28, 28)]
                self.fitted_trim(0, s, arc, 0.004, 0.014, 1, DARK)
            self.tube([(s * 0.92, 0.38, z) for z in (-5.65, -4.90, 2.40, 3.76)],
                      0.047, 1, (38, 42, 44), sides=10)
        self.fitted_trim(0, -1, [(4.77, 1.29), (4.82, 1.29), (4.88, 1.29)],
                         0.015, 0.013, 2, BRIGHT, door=1)
        for z in (-4.35, 4.40):
            rim = [(0.32 * math.cos(a), z + 0.29 * math.sin(a)) for a in np.linspace(0, math.tau, 41)]
            self.fitted_trim(1, 1, rim, 0.010, 0.009, 1, (64, 67, 71))
            hit = self.fit(1, 1, 0, z)
            if hit is not None:
                self.ellipsoid((0, hit.y - 0.009, z), (0.32, 0.045, 0.29), 10, OYSTER)
        self.ellipsoid((0.56, 0.412, -0.58), (0.29, 0.18, 0.86), 1, (54, 56, 57))
        for z in (0.44, 0.78):
            self.tube([(-0.69, 0.36, z), (-0.30, 0.36, z)], 0.090, 2, STEEL, sides=16)
        self.tube([(0, 0.30, -4.75), (0, 0.45, -2.91)], 0.052, 2, STEEL, sides=14)
        for s in (-1, 1):
            self.tube([(s * 0.75, 0.36, -3.47), (s * 0.73, 0.27, -2.81), (s * 0.75, 0.36, -2.14)],
                      0.025, 1, DARK, sides=8)
            for z in (-3.404, 2.391):
                front = [(s * 0.84, 0.58, z), (s * 1.23, 0.58, z),
                         (s * 1.22, 0.18, z - 0.023), (s * 0.87, 0.18, z - 0.023)]
                for direction in (-1, 1):
                    face = [(x, y, az + direction * 0.003) for x, y, az in front]
                    self.surface(face, [(0, 0, direction)] * 4, [(0, 1, 2), (0, 2, 3)], 1, DARK)

    def entry_steps(self):
        for x, y in ((-1.17, 0.48), (-0.98, 0.66), (-0.79, 0.84), (-0.60, 1.02)):
            left, right = 4.48, 5.08
            tread = [(x, y, left), (x + 0.19, y, left), (x + 0.19, y, right), (x, y, right)]
            riser = [(x, y - 0.18, left), (x, y, left), (x, y, right), (x, y - 0.18, right)]
            self.surface(tread, [(0, 1, 0)] * 4, [(0, 1, 2), (0, 2, 3)], 1, (36, 39, 42))
            self.surface(riser, [(-1, 0, 0)] * 4, [(0, 1, 2), (0, 2, 3)], 1, DARK)
            self.tube([(x + 0.012, y + 0.006, left), (x + 0.012, y + 0.006, right)],
                      0.007, 2, STEEL, sides=6)

    def wheels(self):
        for part, s, z in ((6, -1, 3), (7, 1, 3), (8, -1, -2.8), (10, 1, -2.8)):
            attrs = self.base["tags"]
            positions = self.base["pos"]
            rim = positions[(attrs[:, 0] == part) & (attrs[:, 1] == 2)]
            plane = s * np.max(s * rim[:, 0])
            for a in np.linspace(0, math.tau, 10, endpoint=False):
                y, az = 0.52 + 0.131 * math.sin(a), z + 0.131 * math.cos(a)
                self.tube([(plane - s * 0.014, y, az), (plane + s * 0.008, y, az)],
                          0.014, 2, BRIGHT, part=part, sides=6)
            self.tube([(plane - s * 0.015, 0.327, z + 0.086), (plane + s * 0.011, 0.346, z + 0.086)],
                      0.006, 2, STEEL, part=part, sides=8)

    def curtains(self):
        for side, z in ((-1, -4.1), (-1, 0.31), (1, -2.85), (1, 2.31)):
            points, texture, faces = [], [], []
            for j, i in itertools.product(range(13), range(25)):
                v, u = j / 12, i / 24
                y = 2.16 + v * 0.80
                pleat = math.cos(u * math.tau * 6)
                width = 0.29 - 0.08 * math.sin(math.pi * v)
                points.append((side * (1.102 + 0.019 * pleat), y, z + width * u))
                texture.append((u, v))
            for j, i in itertools.product(range(12), range(24)):
                a = j * 25 + i
                faces.extend(((a, a + 1, a + 25), (a + 1, a + 26, a + 25)))
            normals = [(side, 0, 0)] * len(points)
            self.surface(points, normals, faces, 9, (112, 72, 67), part=16, uv=texture)

    def build(self):
        self.front()
        self.rear()
        self.sides_and_roof()
        self.wheels()
        self.curtains()
        self.entry_steps()
        extra = np.array(self.points, dtype=VERTEX)
        # Keep every new detail inside the original coach extent.
        np.clip(extra["pos"], self.base["pos"].min(axis=0), self.base["pos"].max(axis=0), out=extra["pos"])
        verts = np.concatenate((self.base, extra))
        solid = np.concatenate((self.groups[0], np.asarray(self.tris, dtype="<u4")))
        return verts, (solid, self.groups[1], self.groups[2])


def main():
    args = sys.argv[sys.argv.index("--") + 1:]
    staged, output = map(Path, args[:2])
    vertices, groups = load_mesh(staged / MESH_NAME)
    vertices, groups = Coach(vertices, groups).build()
    save_mesh(output / MESH_NAME, vertices, groups)
    for name in ("hino_rm2_albedo_ao.png", "hino_rm2_detail_nrm_rma.png"):
        if (staged / name).resolve() != (output / name).resolve():
            (output / name).write_bytes((staged / name).read_bytes())
    if "--hero-only" not in args:
        for level, target in ((1, 50_000), (2, 15_000)):
            lod_vertices, lod_groups = decimate_coach(vertices, groups, target)
            save_mesh(output / f"hino_rm2_lod{level}.bin", lod_vertices, lod_groups)


def decimate_coach(vertices, groups, target):
    """Cluster connected model-space detail at a scale appropriate to the traffic LOD."""
    # Preserve separate animated parts, paint, glass, door leaves and optical faces.
    # Keep the source UV at each representative to avoid averaging across atlas islands.
    def cluster(cell):
        result = []
        expanded = np.empty_like(vertices)
        vertex_count = 0
        for group in groups:
            tags = vertices["tags"][group[:, 0], :3]
            reduced = []
            for part, material, door in np.unique(tags, axis=0):
                if door == 2 or part == 16:
                    continue
                faces = group[np.all(tags == (part, material, door), axis=1)]
                source, compact = np.unique(faces, return_inverse=True)
                original = vertices[source]
                if len(faces) <= 64:
                    merged, remap = original, compact
                else:
                    scale = cell * (0.84 if material in (0, 8) else 1.10)
                    coords = np.floor(original["pos"] / scale + 0.5).astype(np.int32)
                    # Keep opposing surfaces separate, including deep lamp reflectors and tyre sidewalls.
                    normals = original["normal"]
                    main_axis = np.argmax(np.abs(normals), axis=1)
                    direction = np.take_along_axis(normals, main_axis[:, None], axis=1)[:, 0] >= 0
                    normal_group = main_axis * 2 + direction
                    keys = np.column_stack((coords, normal_group))
                    _, inverse, counts = np.unique(
                        keys, axis=0, return_inverse=True, return_counts=True,
                    )
                    pos = original["pos"]
                    centroid = np.column_stack([
                        np.bincount(inverse, weights=pos[:, axis]) / counts for axis in range(3)
                    ])
                    distance = np.sum((pos - centroid[inverse]) ** 2, axis=1)
                    order = np.lexsort((distance, inverse))
                    representatives = order[np.cumsum(counts) - counts]
                    merged, remap = original[representatives], inverse[compact]
                remap = remap.reshape(-1, 3)
                a, b, c = remap.T
                remap = remap[(a != b) & (a != c) & (b != c)]
                _, first = np.unique(np.sort(remap, axis=1), axis=0, return_index=True)
                remap = remap[np.sort(first)]
                used, index = np.unique(remap, return_inverse=True)
                expanded[vertex_count:vertex_count + len(used)] = merged[used]
                reduced.append(index.reshape(-1, 3) + vertex_count)
                vertex_count += len(used)
            result.append(np.concatenate(reduced) if reduced else np.empty((0, 3), dtype="<u4"))
        return expanded[:vertex_count].copy(), tuple(result)

    low, high = 0.003, 0.35
    closest = None
    for _ in range(11):
        cell = (low + high) * 0.5
        result = cluster(cell)
        count = sum(map(len, result[1]))
        error = abs(count - target)
        if closest is None or error < closest[0]:
            closest = error, result
        if count > target:
            low = cell
        else:
            high = cell
        if error <= target * 0.015:
            break
    return closest[1]


if __name__ == "__main__":
    main()
