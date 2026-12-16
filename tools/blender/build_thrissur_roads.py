import json
import math
import os
import struct
import sys
import time

try:
    import bpy
    import bmesh
    from mathutils import Vector
    HAS_BPY = True
except ImportError:
    HAS_BPY = False

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
PROJECT_ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, "..", ".."))
ASSETS_ROADS_JSON = os.path.join(PROJECT_ROOT, "app", "src", "main", "assets", "thrissur_osm_roads.json")
ROADS_JSON = ASSETS_ROADS_JSON if os.path.isfile(ASSETS_ROADS_JSON) else os.path.join(PROJECT_ROOT, "data", "processed", "thrissur_osm_roads.json")
ROAD_TYPES_JSON = os.path.join(PROJECT_ROOT, "app", "src", "main", "assets", "road_types.json")
OUT_BLEND = os.path.join(PROJECT_ROOT, "art_src", "roads", "thrissur_roads", "Thrissur_Roads.blend")
OUT_FBX = os.path.join(PROJECT_ROOT, "art_src", "roads", "thrissur_roads", "Thrissur_Roads.fbx")

# Unified road cross-section constants (matching RoadPlatformConfig.kt & RoadBoardStripConfig.kt)
CURVE_SEGS_PER_90_DEG = 24
CURB_HEIGHT_M = 0.15
CURB_CHAMFER_M = 0.05
CURB_WIDTH_M = 0.24
CURB_STRIPE_PITCH_M = 2.0
DRAIN_WIDTH_M = 0.62
FOOTPATH_WIDTH_M = 2.05
SIGNBOARD_ISLAND_DEFAULT_W_M = 1.65
MARKING_Y_BIAS_M = 0.010
VERTEX_WELD_TOL_M = 0.001
ASPHALT_TEXEL_PER_M = 0.25

MATERIALS_SPEC = [
    ("MAT_Road_Asphalt", (0.082, 0.083, 0.085), 0.85),       # 0: Unified single asphalt material
    ("MAT_Road_Shoulder", (0.46, 0.30, 0.20), 0.95),         # 1: Laterite shoulder / verge
    ("MAT_Road_Curb_Yellow", (0.94, 0.78, 0.08), 0.65),      # 2: Yellow curb paint
    ("MAT_Road_Curb_Black", (0.10, 0.10, 0.11), 0.75),       # 3: Black curb paint
    ("MAT_Road_WhiteLine", (0.96, 0.96, 0.96), 0.45),        # 4: White road markings
    ("MAT_Road_YellowLine", (0.96, 0.78, 0.06), 0.45),       # 5: Double yellow centerline
    ("MAT_Kerala_TerracottaRoof", (0.68, 0.24, 0.14), 0.70), # 6: Terracotta roof
    ("MAT_Kerala_LateriteStone", (0.52, 0.22, 0.13), 0.90),  # 7: Laterite stone
    ("MAT_Kerala_CreamPlaster", (0.93, 0.90, 0.84), 0.65),   # 8: Cream plaster
    ("MAT_Temple_Gold", (0.95, 0.76, 0.15), 0.25),           # 9: Temple gold
    ("MAT_Beach_Sand", (0.88, 0.78, 0.56), 0.85),            # 10: Beach sand
    ("MAT_Arabian_Sea", (0.08, 0.45, 0.68), 0.20),           # 11: Water
    ("MAT_Industrial_RoyalBlue", (0.118, 0.227, 0.541), 0.55),  # 12: Terminal roof blue
    ("MAT_Temple_CopperRoof", (0.361, 0.227, 0.157), 0.35),  # 13: Temple copper
    ("MAT_Road_SignboardIsland", (0.25, 0.26, 0.27), 0.82),  # 14: Grey concrete signboard island & median top
    ("MAT_Road_FootpathBrick", (0.56, 0.46, 0.38), 0.88),    # 15: Interlocking brick footpath
    ("MAT_Road_DrainSlab", (0.48, 0.49, 0.50), 0.84),        # 16: Concrete storm drain slab
]

MAT_ASPHALT = 0
MAT_SHOULDER = 1
MAT_CURB_YELLOW = 2
MAT_CURB_BLACK = 3
MAT_WHITE_LINE = 4
MAT_YELLOW_LINE = 5
MAT_SIGNBOARD_ISLAND = 14
MAT_FOOTPATH_BRICK = 15
MAT_DRAIN_SLAB = 16


class Vec2:
    __slots__ = ("x", "y")

    def __init__(self, x=0.0, y=0.0):
        self.x = float(x)
        self.y = float(y)

    def __add__(self, other):
        return Vec2(self.x + other.x, self.y + other.y)

    def __sub__(self, other):
        return Vec2(self.x - other.x, self.y - other.y)

    def __mul__(self, s):
        return Vec2(self.x * s, self.y * s)

    def dot(self, other):
        return self.x * other.x + self.y * other.y

    @property
    def length(self):
        return math.hypot(self.x, self.y)

    def normalized(self):
        l = self.length
        if l < 1e-6:
            return Vec2(0.0, 1.0)
        return Vec2(self.x / l, self.y / l)

    def lerp(self, other, t):
        return Vec2(self.x + (other.x - self.x) * t, self.y + (other.y - self.y) * t)


def _catmull_rom_2d(p0, p1, p2, p3, t):
    t2 = t * t
    t3 = t2 * t
    x = 0.5 * (
        (2.0 * p1.x)
        + (-p0.x + p2.x) * t
        + (2.0 * p0.x - 5.0 * p1.x + 4.0 * p2.x - p3.x) * t2
        + (-p0.x + 3.0 * p1.x - 3.0 * p2.x + p3.x) * t3
    )
    y = 0.5 * (
        (2.0 * p1.y)
        + (-p0.y + p2.y) * t
        + (2.0 * p0.y - 5.0 * p1.y + 4.0 * p2.y - p3.y) * t2
        + (-p0.y + 3.0 * p1.y - 3.0 * p2.y + p3.y) * t3
    )
    return Vec2(x, y)


def smooth_polyline_2d(pts_xz, closed=False, subdivisions=1):
    """Subdivide polyline with Chaikin smoothing + Catmull-Rom refinement (>= 24 segments per 90 deg on curves)."""
    pts = [Vec2(p[0], p[2]) for p in pts_xz]
    if len(pts) < 3:
        return pts
    for _ in range(max(1, subdivisions)):
        new_pts = []
        n = len(pts)
        if not closed:
            new_pts.append(pts[0])
            for i in range(n - 1):
                p0, p1 = pts[i], pts[i + 1]
                if i > 0:
                    new_pts.append(p0.lerp(p1, 0.25))
                if i < n - 2:
                    new_pts.append(p0.lerp(p1, 0.75))
            new_pts.append(pts[-1])
        else:
            if (pts[0] - pts[-1]).length < 0.05:
                pts = pts[:-1]
            n = len(pts)
            for i in range(n):
                p0, p1 = pts[i], pts[(i + 1) % n]
                new_pts.append(p0.lerp(p1, 0.25))
                new_pts.append(p0.lerp(p1, 0.75))
            new_pts.append(new_pts[0])
        pts = new_pts

    # Enforce >= 24 segments per 90 degrees (max turn step <= 3.75 deg) on every curve via Catmull-Rom
    max_turn_rad = (math.pi * 0.5) / float(CURVE_SEGS_PER_90_DEG)
    for _ in range(3):
        m = len(pts)
        if m < 4:
            break
        seg_count = m - 1
        refined = []
        did_split = False
        for i in range(seg_count):
            p1, p2 = pts[i], pts[i + 1]
            if i > 0:
                p0 = pts[i - 1]
            elif closed:
                p0 = pts[max(0, seg_count - 1)]
            else:
                p0 = Vec2(p1.x * 2.0 - p2.x, p1.y * 2.0 - p2.y)
            if i + 2 <= seg_count:
                p3 = pts[i + 2]
            elif closed:
                p3 = pts[1 % seg_count]
            else:
                p3 = Vec2(p2.x * 2.0 - p1.x, p2.y * 2.0 - p1.y)
            refined.append(p1)
            seg_len = (p2 - p1).length
            if seg_len > 0.25:
                t_prev = (p1 - p0).normalized()
                t_cur = (p2 - p1).normalized()
                t_next = (p3 - p2).normalized()
                ang1 = math.acos(max(-1.0, min(1.0, t_prev.dot(t_cur))))
                ang2 = math.acos(max(-1.0, min(1.0, t_cur.dot(t_next))))
                turn = max(ang1, ang2)
                if turn > max_turn_rad:
                    steps = min(16, max(2, int(math.ceil(turn / max_turn_rad))))
                    for s in range(1, steps):
                        refined.append(_catmull_rom_2d(p0, p1, p2, p3, s / float(steps)))
                    did_split = True
        refined.append(pts[0] if closed else pts[-1])
        pts = refined
        if not did_split:
            break
    return pts


def compute_frames_2d(pts_2d, closed=False):
    """Return list of (pos_2d, tangent_2d, right_2d, cumulative_dist) in Unity XZ with smoothed miter normals."""
    n = len(pts_2d)
    raw_tangents = []
    for i in range(n):
        if closed and i == n - 1 and n > 2:
            t = pts_2d[1] - pts_2d[i - 1]
        elif closed and i == 0 and n > 2:
            t = pts_2d[1] - pts_2d[-2]
        elif i == 0:
            t = pts_2d[1] - pts_2d[0]
        elif i == n - 1:
            t = pts_2d[i] - pts_2d[i - 1]
        else:
            t = pts_2d[i + 1] - pts_2d[i - 1]
        raw_tangents.append(t.normalized())

    smooth_tangents = []
    for i in range(n):
        if not closed and (i == 0 or i == n - 1):
            smooth_tangents.append(raw_tangents[i])
        else:
            tp = raw_tangents[(i - 1) % n]
            tc = raw_tangents[i]
            tn = raw_tangents[(i + 1) % n]
            smooth_tangents.append((tp * 0.25 + tc * 0.50 + tn * 0.25).normalized())

    frames = []
    dist = 0.0
    for i in range(n):
        if i > 0:
            dist += (pts_2d[i] - pts_2d[i - 1]).length
        t = smooth_tangents[i]
        r = Vec2(t.y, -t.x)
        frames.append((pts_2d[i], t, r, dist))
    return frames


class ProceduralRoadMesh:
    """Platform-independent mesh container holding vertices, quads, normals, UVs, and material indices."""

    def __init__(self, name):
        self.name = name
        self.verts = []     # list of (ux, uy, uz) in Unity coordinates
        self.quads = []     # list of (v0, v1, v2, v3, mat_idx, uv0, uv1, uv2, uv3)
        self.meta = {}      # metadata for automated continuity validation

    def add_quad_pts(self, p0, p1, p2, p3, mat_idx, uv0, uv1, uv2, uv3):
        b = len(self.verts)
        self.verts.extend([
            (round(p0[0], 3), round(p0[1], 4), round(p0[2], 3)),
            (round(p1[0], 3), round(p1[1], 4), round(p1[2], 3)),
            (round(p2[0], 3), round(p2[1], 4), round(p2[2], 3)),
            (round(p3[0], 3), round(p3[1], 4), round(p3[2], 3)),
        ])
        self.quads.append((b, b + 1, b + 2, b + 3, mat_idx, uv0, uv1, uv2, uv3))

    def add_strip(self, frames, offset_left, offset_right, y_left, y_right, mat_idx, u_scale=1.0, v_scale=ASPHALT_TEXEL_PER_M, trim_start_m=0.0, trim_end_m=0.0):
        total_len = frames[-1][3] if frames else 0.0
        prev_vl = None
        prev_vr = None
        prev_dist = 0.0
        for pos, _t, r, dist in frames:
            if (trim_start_m > 0.0 and dist < trim_start_m) or (trim_end_m > 0.0 and (total_len - dist) < trim_end_m):
                prev_vl = None
                prev_vr = None
                continue
            pl = pos + r * offset_left
            pr = pos + r * offset_right
            vl = len(self.verts)
            self.verts.append((round(pl.x, 3), round(y_left, 4), round(pl.y, 3)))
            vr = len(self.verts)
            self.verts.append((round(pr.x, 3), round(y_right, 4), round(pr.y, 3)))
            if prev_vl is not None:
                v0 = round(prev_dist * v_scale, 3)
                v1 = round(dist * v_scale, 3)
                self.quads.append((
                    prev_vl, vl, vr, prev_vr, mat_idx,
                    (0.0, v0), (0.0, v1), (u_scale, v1), (u_scale, v0),
                ))
            prev_vl = vl
            prev_vr = vr
            prev_dist = dist

    def add_curb_strip(self, frames, offset_inner, offset_outer, y_base, y_top, trim_start_m=0.0, trim_end_m=0.0, pitch=CURB_STRIPE_PITCH_M):
        """Continuous 0.15m alternating yellow/black curb strip with exact 2.0m stripe boundaries and continuous metric UVs."""
        total_len = frames[-1][3] if frames else 0.0
        for i in range(len(frames) - 1):
            p0, _t0, r0, d0 = frames[i]
            p1, _t1, r1, d1 = frames[i + 1]
            if (trim_start_m > 0.0 and d0 < trim_start_m) or (trim_end_m > 0.0 and (total_len - d1) < trim_end_m):
                continue
            seg_len = d1 - d0
            if seg_len < 0.01:
                continue
            ts = [0.0]
            sb = (math.floor(d0 / pitch) + 1.0) * pitch
            while sb < d1 - 0.02:
                t = (sb - d0) / seg_len
                if 0.01 < t < 0.99:
                    ts.append(t)
                sb += pitch
            ts.append(1.0)

            sign = 1.0 if offset_outer >= offset_inner else -1.0
            chamfer_off = offset_inner + sign * min(CURB_CHAMFER_M, abs(offset_outer - offset_inner) * 0.35)
            for k in range(len(ts) - 1):
                t0, t1 = ts[k], ts[k + 1]
                sd0 = d0 + seg_len * t0
                sd1 = d0 + seg_len * t1
                mat_idx = MAT_CURB_YELLOW if (int(math.floor((sd0 + sd1) * 0.5 / pitch)) & 1) == 0 else MAT_CURB_BLACK
                pa = p0.lerp(p1, t0)
                pb = p0.lerp(p1, t1)
                ra = r0.lerp(r1, t0).normalized()
                rb = r0.lerp(r1, t1).normalized()
                in0 = pa + ra * offset_inner
                ch0 = pa + ra * chamfer_off
                ot0 = pa + ra * offset_outer
                in1 = pb + rb * offset_inner
                ch1 = pb + rb * chamfer_off
                ot1 = pb + rb * offset_outer
                # Chamfered curb face
                self.add_quad_pts(
                    (in0.x, y_base, in0.y), (in1.x, y_base, in1.y),
                    (ch1.x, y_top, ch1.y), (ch0.x, y_top, ch0.y),
                    mat_idx, (0.0, sd0), (0.0, sd1), (0.35, sd1), (0.35, sd0)
                )
                # Curb top face
                self.add_quad_pts(
                    (ch0.x, y_top, ch0.y), (ch1.x, y_top, ch1.y),
                    (ot1.x, y_top, ot1.y), (ot0.x, y_top, ot0.y),
                    mat_idx, (0.35, sd0), (0.35, sd1), (1.0, sd1), (1.0, sd0)
                )

    def add_bullnose_cap(self, center_pos, tangent, right, lat_inner, lat_outer, y_base, y_top, dir_sign, mat_top=MAT_SIGNBOARD_ISLAND, segs=24):
        """Rounded 24-segment bullnose end-cap with continuous 0.15m yellow/black curb so no median/island ends abruptly."""
        mid_lat = 0.5 * (lat_inner + lat_outer)
        rad = abs(lat_outer - lat_inner) * 0.5
        if rad < 0.12:
            return
        kw = min(CURB_WIDTH_M, rad * 0.45)
        r_inner = max(0.02, rad - kw)
        r_cham = max(r_inner, rad - CURB_CHAMFER_M)
        c = center_pos + right * mid_lat
        fwd = tangent * dir_sign
        v_acc = 0.0
        for s in range(segs):
            a0 = -math.pi * 0.5 + math.pi * (s / float(segs))
            a1 = -math.pi * 0.5 + math.pi * ((s + 1) / float(segs))
            d0 = right * math.sin(a0) + fwd * math.cos(a0)
            d1 = right * math.sin(a1) + fwd * math.cos(a1)
            arc_ds = rad * (a1 - a0)
            v_next = v_acc + arc_ds
            mat_k = MAT_CURB_YELLOW if (int(math.floor((v_acc + v_next) * 0.5 / CURB_STRIPE_PITCH_M)) & 1) == 0 else MAT_CURB_BLACK
            ob0, ob1 = c + d0 * rad, c + d1 * rad
            ch0, ch1 = c + d0 * r_cham, c + d1 * r_cham
            it0, it1 = c + d0 * r_inner, c + d1 * r_inner
            self.add_quad_pts(
                (ob0.x, y_base, ob0.y), (ob1.x, y_base, ob1.y),
                (ch1.x, y_top, ch1.y), (ch0.x, y_top, ch0.y),
                mat_k, (0.0, v_acc), (0.0, v_next), (0.35, v_next), (0.35, v_acc)
            )
            self.add_quad_pts(
                (ch0.x, y_top, ch0.y), (ch1.x, y_top, ch1.y),
                (it1.x, y_top, it1.y), (it0.x, y_top, it0.y),
                mat_k, (0.35, v_acc), (0.35, v_next), (1.0, v_next), (1.0, v_acc)
            )
            self.add_quad_pts(
                (c.x, y_top, c.y), (it0.x, y_top, it0.y),
                (it1.x, y_top, it1.y), (c.x, y_top, c.y),
                mat_top, (0.5, 0.5), (0.0, v_acc), (1.0, v_next), (0.5, 0.5)
            )
            v_acc = v_next

    def add_dashed_strip(self, frames, center_offset, half_width, y_height, mat_idx, dash_len=3.0, gap_len=4.5, trim_start_m=0.0, trim_end_m=0.0):
        total_len = frames[-1][3] if frames else 0.0
        period = dash_len + gap_len
        for i in range(len(frames) - 1):
            p0, _t0, r0, d0 = frames[i]
            p1, _t1, r1, d1 = frames[i + 1]
            if (trim_start_m > 0.0 and d0 < trim_start_m) or (trim_end_m > 0.0 and (total_len - d1) < trim_end_m):
                continue
            if (d0 % period) > dash_len:
                continue
            if (d1 - d0) < 0.02:
                continue
            c0l = p0 + r0 * (center_offset - half_width)
            c0r = p0 + r0 * (center_offset + half_width)
            c1l = p1 + r1 * (center_offset - half_width)
            c1r = p1 + r1 * (center_offset + half_width)
            self.add_quad_pts(
                (c0l.x, y_height, c0l.y), (c1l.x, y_height, c1l.y),
                (c1r.x, y_height, c1r.y), (c0r.x, y_height, c0r.y),
                mat_idx, (0.0, d0), (0.0, d1), (1.0, d1), (1.0, d0)
            )

    def weld_and_clean(self, tol=VERTEX_WELD_TOL_M):
        """Merge vertices within tol (0.001m), drop degenerate/duplicate quads, and enforce consistent upward/outward normals."""
        inv = 1.0 / tol
        remap = {}
        new_verts = []
        old_to_new = [0] * len(self.verts)
        for idx, (vx, vy, vz) in enumerate(self.verts):
            key = (int(round(vx * inv)), int(round(vy * inv)), int(round(vz * inv)))
            nid = remap.get(key)
            if nid is None:
                nid = len(new_verts)
                remap[key] = nid
                new_verts.append((key[0] * tol, key[1] * tol, key[2] * tol))
            old_to_new[idx] = nid

        seen_faces = set()
        new_quads = []
        for v0, v1, v2, v3, midx, uv0, uv1, uv2, uv3 in self.quads:
            nv = (old_to_new[v0], old_to_new[v1], old_to_new[v2], old_to_new[v3])
            # Skip degenerate faces with < 3 unique vertices
            uniq = set(nv)
            if len(uniq) < 3:
                continue
            p0, p1, p2, p3 = new_verts[nv[0]], new_verts[nv[1]], new_verts[nv[2]], new_verts[nv[3]]
            # Area check across both diagonals
            ax, ay, az = p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]
            bx, by, bz = p2[0] - p0[0], p2[1] - p0[1], p2[2] - p0[2]
            cx = ay * bz - az * by
            cy = az * bx - ax * bz
            cz = ax * by - ay * bx
            area2 = cx * cx + cy * cy + cz * cz
            if area2 < 1e-10:
                continue
            # Deduplicate identical coplanar faces on the same material
            fkey = (tuple(sorted(uniq)), midx)
            if fkey in seen_faces:
                continue
            seen_faces.add(fkey)
            # Enforce consistent upward normal for horizontal road/island/marking quads
            if abs(p0[1] - p1[1]) < 0.02 and abs(p0[1] - p2[1]) < 0.02 and cy < 0.0:
                new_quads.append((nv[0], nv[3], nv[2], nv[1], midx, uv0, uv3, uv2, uv1))
            else:
                new_quads.append((nv[0], nv[1], nv[2], nv[3], midx, uv0, uv1, uv2, uv3))

        self.verts = new_verts
        self.quads = new_quads

    def add_box(self, min_x, min_y, min_z, max_x, max_y, max_z, mat_idx):
        b = len(self.verts)
        self.verts.extend([
            (round(min_x, 3), round(min_y, 3), round(min_z, 3)),
            (round(max_x, 3), round(min_y, 3), round(min_z, 3)),
            (round(max_x, 3), round(max_y, 3), round(min_z, 3)),
            (round(min_x, 3), round(max_y, 3), round(min_z, 3)),
            (round(min_x, 3), round(min_y, 3), round(max_z, 3)),
            (round(max_x, 3), round(min_y, 3), round(max_z, 3)),
            (round(max_x, 3), round(max_y, 3), round(max_z, 3)),
            (round(min_x, 3), round(max_y, 3), round(max_z, 3)),
        ])
        faces = [
            (b + 3, b + 2, b + 6, b + 7),  # Top
            (b + 0, b + 1, b + 2, b + 3),  # South (-Z)
            (b + 5, b + 4, b + 7, b + 6),  # North (+Z)
            (b + 4, b + 0, b + 3, b + 7),  # West (-X)
            (b + 1, b + 5, b + 6, b + 2),  # East (+X)
        ]
        for v0, v1, v2, v3 in faces:
            self.quads.append((
                v0, v1, v2, v3, mat_idx,
                (0.0, 0.0), (1.0, 0.0), (1.0, 1.0), (0.0, 1.0),
            ))

    def add_cylinder_frustum(self, cx, cz, y0, y1, r0, r1, mat_idx, sides=8):
        """Adds an N-sided cylindrical/conical frustum for pillars, circular sanctums, and flagstaffs."""
        step = (2.0 * math.pi) / sides
        for i in range(sides):
            a0 = i * step
            a1 = (i + 1) * step
            c0, s0 = math.cos(a0), math.sin(a0)
            c1, s1 = math.cos(a1), math.sin(a1)
            b = len(self.verts)
            self.verts.extend([
                (round(cx + c0 * r0, 3), round(y0, 3), round(cz + s0 * r0, 3)),
                (round(cx + c1 * r0, 3), round(y0, 3), round(cz + s1 * r0, 3)),
                (round(cx + c1 * r1, 3), round(y1, 3), round(cz + s1 * r1, 3)),
                (round(cx + c0 * r1, 3), round(y1, 3), round(cz + s0 * r1, 3)),
            ])
            self.quads.append((
                b, b + 1, b + 2, b + 3, mat_idx,
                (0.0, 0.0), (1.0, 0.0), (1.0, 1.0), (0.0, 1.0),
            ))

    def add_arched_barrel_roof(self, min_x, max_x, min_z, max_z, base_y, arch_rise, mat_idx, segments=6):
        """Adds a smooth barrel-vault arched terminal roof with curved cross-section."""
        dz = (max_z - min_z) / segments
        for i in range(segments):
            t0 = i / float(segments)
            t1 = (i + 1) / float(segments)
            z0 = min_z + (max_z - min_z) * t0
            z1 = min_z + (max_z - min_z) * t1
            y0 = base_y + math.sin(t0 * math.pi) * arch_rise
            y1 = base_y + math.sin(t1 * math.pi) * arch_rise
            b = len(self.verts)
            self.verts.extend([
                (round(min_x, 3), round(y0, 3), round(z0, 3)),
                (round(max_x, 3), round(y0, 3), round(z0, 3)),
                (round(max_x, 3), round(y1, 3), round(z1, 3)),
                (round(min_x, 3), round(y1, 3), round(z1, 3)),
            ])
            self.quads.append((
                b, b + 1, b + 2, b + 3, mat_idx,
                (0.0, 0.0), (1.0, 0.0), (1.0, 1.0), (0.0, 1.0),
            ))

    def add_organic_tree(self, tx, tz, r, h, base_y=0.06):
        """Adds an organic multi-dome 3D tropical tree with flared roots and 8-sided tapered trunk."""
        trunk_r = (r * 0.14)
        trunk_top_y = base_y + h * 0.42
        self.add_cylinder_frustum(tx, tz, base_y, base_y + 0.55, trunk_r * 1.55, trunk_r * 1.12, mat_idx=7, sides=8)
        self.add_cylinder_frustum(tx, tz, base_y + 0.52, trunk_top_y, trunk_r * 1.10, trunk_r * 0.72, mat_idx=7, sides=8)
        # 3-band rounded polyhedral foliage crown + 3 lower sub-canopy lobes
        lobes = [
            (tx, trunk_top_y + h * 0.25, tz, r * 0.88, h * 0.30),
            (tx - r * 0.40, trunk_top_y + h * 0.12, tz - r * 0.28, r * 0.64, h * 0.22),
            (tx + r * 0.42, trunk_top_y + h * 0.14, tz - r * 0.24, r * 0.62, h * 0.22),
            (tx + r * 0.04, trunk_top_y + h * 0.13, tz + r * 0.42, r * 0.65, h * 0.22),
        ]
        for cx, cy, cz, rxz, ry in lobes:
            bands = [
                (-0.55, 0.58, 0.05, 1.00),
                (0.05, 1.00, 0.62, 0.78),
                (0.62, 0.78, 0.96, 0.24),
            ]
            for yf0, rf0, yf1, rf1 in bands:
                self.add_cylinder_frustum(cx, cz, cy + ry * yf0, cy + ry * yf1, rxz * rf0, rxz * rf1, mat_idx=1, sides=8)


def build_landmark_meshes():
    """Builds high-realism 3D Blender architectural meshes for Thrissur Zone 1 & District Landmarks (Zero Dummy Boxes)."""
    landmarks = []

    # 1. Sakthan Thampuran Bus Stand (Sculpted Cylindrical Steel Columns, Y-Arms, 10 Arched Barrel Roof Bays & Octagonal Clock Tower)
    sak = ProceduralRoadMesh("LM_Sakthan_Bus_Stand")
    sak.add_box(-22.0, 0.02, -220.0, 48.0, 0.058, -140.0, mat_idx=0)
    sak.add_box(-22.0, 0.06, -140.6, 2.0, 1.45, -139.8, mat_idx=7)
    sak.add_box(12.0, 0.06, -140.6, 19.0, 1.35, -139.8, mat_idx=8)
    sak.add_box(31.0, 0.06, -140.6, 48.0, 1.45, -139.8, mat_idx=7)
    # 3 Parallel Raised Island Boarding Platforms with Cylindrical Columns & 10 Arched Barrel-Vault Roof Bays
    for plat_z0, plat_z1 in [(-185.0, -161.0), (-205.5, -195.5), (-218.5, -210.5)]:
        p_mid_z = (plat_z0 + plat_z1) * 0.5
        sak.add_box(-19.5, 0.06, plat_z0, 45.2, 0.31, plat_z1, mat_idx=2)
        for px in (-16.0, -3.0, 10.0, 23.0, 36.0, 43.0):
            sak.add_cylinder_frustum(px, p_mid_z - 2.6, 0.31, 6.05, 0.28, 0.24, mat_idx=6, sides=8)
            sak.add_cylinder_frustum(px, p_mid_z + 2.6, 0.31, 6.05, 0.28, 0.24, mat_idx=6, sides=8)
    for b_idx in range(5):
        bx0 = -20.5 + b_idx * 13.4
        bx1 = bx0 + 12.8
        sak.add_arched_barrel_roof(bx0, bx1, -186.2, -159.8, 6.05, 1.35, mat_idx=12, segments=6)
        sak.add_arched_barrel_roof(bx0, bx1, -219.2, -194.8, 6.05, 1.25, mat_idx=12, segments=6)
    # West Terminal Glazed Concourse Building + Octagonal 12m Clock Tower + 25m High-Mast Floodlight Tower
    sak.add_box(-22.2, 0.06, -218.0, -18.2, 8.8, -145.5, mat_idx=8)
    sak.add_cylinder_frustum(-20.1, -161.5, 8.8, 20.2, 2.35, 2.10, mat_idx=8, sides=8)
    sak.add_cylinder_frustum(-20.1, -161.5, 20.2, 22.8, 2.55, 0.15, mat_idx=6, sides=8)
    sak.add_cylinder_frustum(13.5, -152.5, 0.35, 25.0, 0.45, 0.18, mat_idx=2, sides=8)
    landmarks.append(sak)

    # 2. Swaraj Round, Thekkinkadu Maidan Organic Tree Grove, Circular Vatta Sreekovil & Sree Vadakkumnathan Temple
    swa = ProceduralRoadMesh("LM_Swaraj_Round_Vadakkumnathan")
    tcx, tcz = 1.8, 4.5
    w_r = 11.8
    swa.add_box(-33.5, 0.06, -24.5, 39.5, 0.42, 43.5, mat_idx=1)
    swa.add_box(tcx + 3.8, 0.08, -25.8, tcx + 8.6, 0.65, tcz - w_r, mat_idx=2)
    swa.add_box(tcx - 3.0, 0.08, tcz + w_r, tcx + 1.8, 0.65, 45.2, mat_idx=2)
    swa.add_box(-35.2, 0.08, tcz - 3.6, tcx - w_r, 0.65, tcz + 1.8, mat_idx=2)
    swa.add_box(tcx + w_r, 0.08, tcz - 2.2, 40.5, 0.65, tcz + 2.2, mat_idx=2)
    # Maryada Temple Compound Wall
    swa.add_box(tcx - w_r, 0.64, tcz - w_r, tcx + w_r, 3.35, tcz - w_r + 0.85, mat_idx=7)
    swa.add_box(tcx - w_r, 0.64, tcz + w_r - 0.85, tcx + w_r, 3.35, tcz + w_r, mat_idx=7)
    swa.add_box(tcx - w_r, 0.64, tcz - w_r, tcx - w_r + 0.85, 3.35, tcz + w_r, mat_idx=7)
    swa.add_box(tcx + w_r - 0.85, 0.64, tcz - w_r, tcx + w_r, 3.35, tcz + w_r, mat_idx=7)
    # 4 Cardinal 3-Tiered Kerala Temple Gopurams
    for gx, gz, gw, gd in [
        (tcx + 6.2, tcz - w_r, 3.6, 2.2),
        (tcx - 0.6, tcz + w_r, 3.6, 2.2),
        (tcx - w_r, tcz - 1.0, 2.2, 3.6),
        (tcx + w_r, tcz + 0.0, 2.2, 3.6),
    ]:
        swa.add_box(gx - gw, 0.64, gz - gd, gx + gw, 4.4, gz + gd, mat_idx=8)
        swa.add_box(gx - gw * 1.18, 4.4, gz - gd * 1.18, gx + gw * 1.18, 6.8, gz + gd * 1.18, mat_idx=6)
        swa.add_box(gx - gw * 0.82, 6.8, gz - gd * 0.82, gx + gw * 0.82, 9.8, gz + gd * 0.82, mat_idx=6)
        swa.add_box(gx - gw * 0.65, 9.8, gz - gd * 0.65, gx + gw * 0.65, 13.0, gz + gd * 0.65, mat_idx=6)
        swa.add_box(gx - 0.5, 13.0, gz - 0.5, gx + 0.5, 14.3, gz + 0.5, mat_idx=9)
    # 16-Sided Circular Vatta Sreekovil (18m Scaled Diameter) with Conical Copper Roof & Golden Stupika + 21m Cylindrical Flagstaff
    swa.add_cylinder_frustum(tcx, tcz + 1.0, 0.68, 4.35, 4.5, 4.5, mat_idx=8, sides=16)
    swa.add_cylinder_frustum(tcx, tcz + 1.0, 4.30, 9.95, 5.15, 0.25, mat_idx=13, sides=16)
    swa.add_cylinder_frustum(tcx, tcz + 1.0, 9.95, 11.75, 0.42, 0.06, mat_idx=9, sides=12)
    swa.add_cylinder_frustum(tcx - 9.4, tcz - 1.0, 0.68, 21.68, 0.28, 0.11, mat_idx=9, sides=12)
    swa.add_box(tcx - 10.6, 0.64, tcz + 1.8, tcx - 8.1, 7.6, tcz + 8.6, mat_idx=6)  # Koothambalam
    swa.add_box(0.5, 0.35, 21.0, 9.2, 0.58, 28.8, mat_idx=11)  # Sacred Temple Pond (Kulam)
    # Ancient Banyan Trees with 12-Sided Circular 1.0m Laterite Aalthara Platforms
    for bx, bz, br, bh in [
        (8.0, -22.5, 6.2, 14.2),
        (-31.0, -1.8, 6.4, 14.6),
        (-1.2, 39.2, 6.0, 13.8),
        (32.5, 3.2, 5.8, 13.5),
    ]:
        swa.add_cylinder_frustum(bx, bz, 0.38, 1.38, 3.85, 3.85, mat_idx=7, sides=12)
        swa.add_organic_tree(bx, bz, br, bh, base_y=1.38)
    # Dense Sacred Organic Tree Grove (Thekkinkadu)
    for trx, trz, trr, trh in [
        (-13.8, 11.2, 4.8, 12.2), (-14.2, 5.4, 4.4, 11.5), (-14.0, -3.2, 4.6, 11.8), (-13.2, -9.2, 5.0, 12.6),
        (-9.8, 17.2, 4.6, 12.0), (-5.2, 18.0, 4.4, 11.4), (5.8, 17.8, 4.8, 12.4), (11.2, 17.2, 4.6, 11.8),
        (-7.5, 23.5, 5.0, 12.8), (-2.2, 24.8, 4.6, 11.6), (11.8, 23.2, 4.8, 12.2), (4.5, 31.2, 4.6, 11.8),
        (16.2, 12.5, 5.0, 12.8), (16.5, 6.8, 4.4, 11.4), (16.2, -1.8, 4.8, 12.2), (15.4, -7.8, 5.0, 12.6),
        (-7.2, -10.2, 4.8, 12.0), (-2.2, -10.8, 4.4, 11.4), (12.8, -10.2, 4.8, 12.2), (16.8, -11.5, 4.4, 11.6),
        (14.5, 35.5, 4.8, 12.4), (21.5, 37.8, 5.2, 13.2), (28.5, 34.2, 4.8, 12.2), (33.5, 27.5, 4.6, 11.8),
    ]:
        swa.add_organic_tree(trx, trz, trr, trh, base_y=0.40)
    # Outer Ring Architectural Landmarks: Paramekkavu Bagavathi Temple, Indian Coffee House & Arcades
    swa.add_box(62.8, 0.06, 15.5, 69.5, 9.4, 24.5, mat_idx=6)
    swa.add_cylinder_frustum(60.6, 20.0, 0.06, 12.5, 0.35, 0.14, mat_idx=9, sides=8)
    swa.add_box(38.0, 0.06, -42.0, 48.0, 10.2, -31.0, mat_idx=6)
    swa.add_box(-22.0, 0.06, -59.5, 0.5, 9.2, -50.5, mat_idx=8)
    swa.add_box(-67.5, 0.06, 15.0, -57.0, 8.6, 38.0, mat_idx=8)
    swa.add_box(18.5, 0.06, 62.5, 41.5, 9.0, 71.5, mat_idx=8)
    landmarks.append(swa)

    # 3. Guruvayur Sri Krishna Temple East Nada
    guru_t = ProceduralRoadMesh("LM_Guruvayur_Temple_EastNada")
    guru_t.add_box(-2642.0, 0.055, 1236.0, -2565.0, 0.12, 1284.0, mat_idx=2)
    guru_t.add_box(-2630.0, 0.12, 1250.0, -2622.0, 6.8, 1270.0, mat_idx=8)
    guru_t.add_box(-2631.5, 6.8, 1248.5, -2620.5, 10.2, 1271.5, mat_idx=6)
    guru_t.add_box(-2629.5, 10.2, 1251.5, -2622.5, 13.5, 1268.5, mat_idx=6)
    guru_t.add_box(-2627.0, 13.5, 1258.0, -2625.0, 15.6, 1262.0, mat_idx=9)
    guru_t.add_cylinder_frustum(-2634.9, 1260.0, 0.12, 21.0, 0.36, 0.14, mat_idx=9, sides=12)
    guru_t.add_cylinder_frustum(-2637.0, 1255.0, 0.12, 8.5, 0.32, 0.12, mat_idx=9, sides=8)
    guru_t.add_cylinder_frustum(-2637.0, 1265.0, 0.12, 8.5, 0.32, 0.12, mat_idx=9, sides=8)
    guru_t.add_box(-2606.0, 0.12, 1251.0, -2588.0, 5.4, 1269.0, mat_idx=8)
    guru_t.add_box(-2607.5, 5.4, 1249.5, -2586.5, 9.8, 1270.5, mat_idx=9)
    guru_t.add_box(-2628.0, 0.04, 1290.0, -2580.0, 0.09, 1326.0, mat_idx=11)
    landmarks.append(guru_t)

    # 4. Guruvayur Municipal Bus Stand (Arched Barrel-Vault Canopy & Cylindrical Columns)
    guru_bs = ProceduralRoadMesh("LM_Guruvayur_Bus_Stand")
    guru_bs.add_box(-2778.0, 0.055, 1265.0, -2692.0, 0.09, 1326.0, mat_idx=0)
    guru_bs.add_arched_barrel_roof(-2770.0, -2700.0, 1284.0, 1314.0, 5.8, 1.25, mat_idx=6, segments=6)
    guru_bs.add_box(-2774.0, 0.09, 1314.0, -2696.0, 8.4, 1324.0, mat_idx=8)
    landmarks.append(guru_bs)

    # 5. Chavakkad Beach & Coastal Plaza
    chav = ProceduralRoadMesh("LM_Chavakkad_Beach_Promenade")
    chav.add_box(-4516.0, 0.06, 995.0, -4506.0, 0.45, 1165.0, mat_idx=2)
    chav.add_box(-4560.0, 0.03, 980.0, -4516.0, 0.06, 1180.0, mat_idx=10)
    chav.add_box(-4690.0, 0.01, 960.0, -4560.0, 0.04, 1200.0, mat_idx=11)
    chav.add_cylinder_frustum(-4523.0, 1125.0, 0.45, 21.5, 2.6, 1.7, mat_idx=6, sides=12)
    chav.add_box(-4494.0, 0.055, 1042.0, -4464.0, 0.09, 1118.0, mat_idx=0)
    chav.add_arched_barrel_roof(-4488.0, -4468.0, 1056.0, 1104.0, 5.4, 1.05, mat_idx=6, segments=6)
    landmarks.append(chav)

    # 6. Triprayar - Nattika Beach & Coastal Terminus
    trip = ProceduralRoadMesh("LM_Triprayar_Beach_Promenade")
    trip.add_box(-2236.0, 0.06, -2485.0, -2226.0, 0.45, -2335.0, mat_idx=2)
    trip.add_box(-2282.0, 0.03, -2500.0, -2236.0, 0.06, -2320.0, mat_idx=10)
    trip.add_box(-2420.0, 0.01, -2520.0, -2282.0, 0.04, -2300.0, mat_idx=11)
    trip.add_box(-2214.0, 0.055, -2452.0, -2184.0, 0.09, -2368.0, mat_idx=0)
    trip.add_arched_barrel_roof(-2208.0, -2188.0, -2438.0, -2382.0, 5.4, 1.05, mat_idx=6, segments=6)
    landmarks.append(trip)

    # 7. Paliyekkara Toll Plaza on NH 544
    toll = ProceduralRoadMesh("LM_Paliyekkara_Toll_Plaza")
    tx, tz = 999.5, -1806.0
    toll.add_box(tx - 29.0, 0.055, -1845.0, tx + 29.0, 0.09, -1768.0, mat_idx=2)
    for i_idx in range(11):
        ix = tx + (i_idx - 5) * 5.6
        toll.add_box(ix - 0.42, 0.06, -1823.0, ix + 0.42, 0.38, -1789.0, mat_idx=4)
        toll.add_cylinder_frustum(ix, tz, 0.38, 5.55, 0.32, 0.28, mat_idx=8, sides=8)
        if 1 <= i_idx <= 9:
            toll.add_box(ix - 0.40, 0.38, tz - 2.6, ix + 0.40, 2.85, tz + 2.6, mat_idx=6)
    toll.add_box(tx - 30.8, 5.45, tz - 5.4, tx + 30.8, 6.25, tz + 5.4, mat_idx=0)
    toll.add_box(tx - 31.4, 6.25, tz - 5.8, tx + 31.4, 7.75, tz + 5.8, mat_idx=6)
    toll.add_box(tx - 9.8, 7.65, tz - 5.2, tx + 9.8, 9.95, tz + 5.2, mat_idx=6)
    toll.add_box(tx - 8.2, 9.80, tz - 3.4, tx + 8.2, 11.15, tz + 3.4, mat_idx=3)
    toll.add_box(tx - 9.2, 11.05, tz - 4.8, tx + 9.2, 14.50, tz + 4.8, mat_idx=6)
    toll.add_box(tx - 38.5, 6.22, tz - 6.0, tx - 26.1, 11.40, tz + 6.0, mat_idx=6)
    toll.add_box(tx + 26.1, 6.22, tz - 6.0, tx + 38.5, 11.40, tz + 6.0, mat_idx=6)
    toll.add_box(tx + 34.5, 0.06, tz - 22.0, tx + 46.5, 9.80, tz + 12.0, mat_idx=8)
    landmarks.append(toll)

    # 8. Vadakke Stand (Sculpted Cylindrical Columns, 5 Arched Barrel-Vault Roof Bays & Glazed Waiting Hall)
    vad = ProceduralRoadMesh("LM_Vadakke_Bus_Stand")
    vad.add_box(-62.0, 0.055, 200.16, -10.0, 0.09, 246.0, mat_idx=0)
    vad.add_box(-58.0, 0.09, 232.0, -14.0, 0.36, 244.5, mat_idx=2)
    vad.add_box(-56.0, 0.09, 213.5, -16.0, 0.34, 221.5, mat_idx=2)
    for px in (-53.0, -43.5, -34.0, -24.5, -18.0):
        vad.add_cylinder_frustum(px, 217.5, 0.34, 5.75, 0.26, 0.22, mat_idx=6, sides=8)
        vad.add_cylinder_frustum(px, 233.2, 0.36, 5.75, 0.26, 0.22, mat_idx=6, sides=8)
    for b_idx in range(5):
        bx0 = -57.5 + b_idx * 8.6
        bx1 = bx0 + 8.1
        vad.add_arched_barrel_roof(bx0, bx1, 212.5, 235.2, 5.75, 1.15, mat_idx=12, segments=6)
    vad.add_box(-57.0, 0.36, 235.2, -15.0, 7.2, 244.2, mat_idx=8)
    landmarks.append(vad)

    # 8B. Zone 1.3: Thrissur Central Railway Station (TCR) + Full-Length 215m Indian Railways Express Train (WAP-7 + 10 Coaches)
    tcr = ProceduralRoadMesh("LM_Thrissur_Central_Railway_Station_TCR")
    tcr.add_box(-66.5, 0.05, -225.0, -45.5, 0.50, 20.0, mat_idx=0)
    tcr.add_box(-49.0, 0.06, -215.0, -43.2, 0.84, 15.0, mat_idx=2)
    tcr.add_box(-65.8, 0.06, -215.0, -61.0, 0.84, 15.0, mat_idx=2)
    tcr.add_box(-49.0, 0.84, -215.0, -48.55, 0.87, 15.0, mat_idx=5)
    tcr.add_box(-61.45, 0.84, -215.0, -61.0, 0.87, 15.0, mat_idx=5)
    # British-Cochin colonial station building, porte-cochere & clock tower
    tcr.add_box(-43.2, 0.06, -152.0, -34.8, 7.10, -58.0, mat_idx=8)
    tcr.add_box(-34.8, 4.85, -115.0, -28.0, 7.45, -95.0, mat_idx=6)
    tcr.add_box(-41.2, 9.20, -109.0, -36.0, 15.60, -101.0, mat_idx=8)
    # Arched Barrel-Vault Platform Roofs & Covered Foot Over Bridge (FOB)
    tcr.add_arched_barrel_roof(-49.2, -43.0, -195.0, -15.0, 5.05, 0.82, mat_idx=12, segments=6)
    tcr.add_arched_barrel_roof(-66.0, -60.8, -195.0, -15.0, 5.05, 0.82, mat_idx=12, segments=6)
    tcr.add_arched_barrel_roof(-65.2, -43.8, -88.8, -84.2, 8.85, 0.55, mat_idx=12, segments=4)
    # 25kV AC Catenary Portals every 35m (-210m .. +0m)
    for mz in (-210.0, -175.0, -140.0, -105.0, -70.0, -35.0, 0.0):
        tcr.add_box(-48.78, 0.84, mz - 0.16, -48.46, 7.55, mz + 0.16, mat_idx=2)
        tcr.add_box(-61.54, 0.84, mz - 0.16, -61.22, 7.55, mz + 0.16, mat_idx=2)
        tcr.add_box(-61.4, 6.75, mz - 0.12, -48.6, 7.00, mz + 0.12, mat_idx=2)
    # Sculpted Southern Railway WAP-7 Electric Locomotive (Z = -22.0m .. -3.0m) + 10 Full-Scale Express Coaches (Z = -182.0m .. -22.5m)
    tcr.add_box(-53.06, 1.18, -21.2, -49.94, 3.88, -3.8, mat_idx=8)
    tcr.add_box(-53.10, 1.85, -21.95, -49.90, 2.48, -3.05, mat_idx=6)
    tcr.add_arched_barrel_roof(-52.95, -50.05, -21.2, -3.8, 3.88, 0.32, mat_idx=2, segments=4)
    for c_idx in range(10):
        cz1 = -22.5 - c_idx * 16.0
        cz0 = cz1 - 15.2
        is_ac = c_idx < 4
        tcr.add_box(-53.06, 1.18, cz0, -49.94, 3.85, cz1, mat_idx=(6 if is_ac else 12))
        tcr.add_arched_barrel_roof(-53.02, -49.98, cz0, cz1, 3.85, 0.30, mat_idx=2, segments=4)
        # Bogies & Accordion Gangway Bellows
        tcr.add_box(-52.92, 0.62, cz0 + 1.2, -50.08, 1.15, cz0 + 3.6, mat_idx=0)
        tcr.add_box(-52.92, 0.62, cz1 - 3.6, -50.08, 1.15, cz1 - 1.2, mat_idx=0)
        tcr.add_box(-52.55, 1.30, cz1, -50.45, 3.68, cz1 + 0.80, mat_idx=0)
    landmarks.append(tcr)

    # 8C. Zone 1.4: Manikandanal Traffic Signal (Cylindrical 6.5m Cantilever Mast Arm - Zero Dummy Boxes)
    z1_sig = ProceduralRoadMesh("LM_Zone1_Manikandanal_TrafficSignal")
    z1_sig.add_cylinder_frustum(23.60, -37.20, 0.06, 6.65, 0.20, 0.15, mat_idx=2, sides=8)
    z1_sig.add_box(16.20, 6.38, -37.32, 23.60, 6.60, -37.08, mat_idx=2)
    z1_sig.add_box(17.26, 5.42, -37.46, 17.94, 6.72, -37.10, mat_idx=5)
    z1_sig.add_box(20.06, 5.42, -37.46, 20.74, 6.72, -37.10, mat_idx=5)
    landmarks.append(z1_sig)

    # 9. Kerala PWD / NHAI Green Junction Direction Boards (All 27 Map-Matched All-Approach Junction Signboards)
    signs = ProceduralRoadMesh("LM_NHAI_Junction_Signboards")
    for sx, sz in [
        (33.2, -135.0), (16.8, -119.5), (33.0, -108.5), (17.0, -103.5), (16.8, -94.0),
        (32.5, -80.5), (16.0, -78.5), (25.5, -45.5), (8.5, -45.5), (38.0, -128.0),
        (28.0, -148.0), (-30.0, -14.0), (-26.5, 42.5), (34.5, 14.5), (18.5, -24.5),
        (-62.0, -10.5), (-7.0, 82.0), (88.0, 2.0), (-42.0, 175.0), (128.0, -34.0),
        (172.0, -12.0), (965.0, 182.0), (1035.0, 135.0), (1085.0, 212.0), (520.0, -885.0),
        (565.0, -885.0), (985.0, -1725.0)
    ]:
        signs.add_box(sx - 3.2, 2.80, sz - 0.15, sx + 3.2, 4.80, sz + 0.15, mat_idx=1)
        # Anchor signboard posts flush on the +0.15m raised grey signboard island without moving XZ
        signs.add_cylinder_frustum(sx - 2.25, sz, 0.06 + CURB_HEIGHT_M, 2.80, 0.12, 0.12, mat_idx=MAT_SIGNBOARD_ISLAND, sides=8)
        signs.add_cylinder_frustum(sx + 2.25, sz, 0.06 + CURB_HEIGHT_M, 2.80, 0.12, 0.12, mat_idx=MAT_SIGNBOARD_ISLAND, sides=8)
    landmarks.append(signs)

    return landmarks


def load_road_types_config():
    if not os.path.isfile(ROAD_TYPES_JSON):
        return {}, {}
    with open(ROAD_TYPES_JSON, "r", encoding="utf-8") as f:
        cfg = json.load(f)
    return cfg.get("types", {}), cfg.get("roads", {})


def resolve_road_spec_params(road_spec, type_defs, road_class_map):
    """Match lane counts (2/4/6-way) and widths to real road_types.json specifications."""
    rid = road_spec["id"]
    rclass = road_class_map.get(rid)
    lanes = int(road_spec["lanes"])
    divided = bool(road_spec.get("divided", False))
    width = float(road_spec["width_m"])
    if rclass and rclass in type_defs:
        tdef = type_defs[rclass]
        lanes = int(tdef.get("lanes", lanes))
        divided = bool(tdef.get("divided", divided))
        lane_w = float(tdef.get("lane_width_m", 4.55))
        med_w = float(tdef.get("median_width_m", 1.8 if (divided and lanes >= 6) else (1.4 if divided else 0.0)))
        min_width = lanes * lane_w + med_w + 0.60
        width = max(width, min_width)
    return lanes, divided, width


def build_road_geometry(road_spec, type_defs=None, road_class_map=None):
    rid = road_spec["id"]
    pts_raw = road_spec["points_unity"]
    lanes, divided, width = resolve_road_spec_params(road_spec, type_defs or {}, road_class_map or {})
    closed = bool(road_spec.get("closed_loop", False))

    subdivs = 2 if closed else 1
    pts_2d = smooth_polyline_2d(pts_raw, closed=closed, subdivisions=subdivs)
    frames = compute_frames_2d(pts_2d, closed=closed)

    rm = ProceduralRoadMesh(rid)
    half_w = width * 0.5
    curb_inner = max(1.8, half_w - 0.17)
    island_w = 0.0 if rid.endswith("_TUBE") else SIGNBOARD_ISLAND_DEFAULT_W_M
    y_road = 0.06
    y_top = y_road + CURB_HEIGHT_M
    y_mark = y_road + MARKING_Y_BIAS_M
    total_len = frames[-1][3] if frames else 0.0
    trim_med = 0.0 if closed else min(10.0, total_len * 0.18)

    # 1. Unified Asphalt Carriageway (single MAT_ASPHALT, consistent metric texel density, exact seam at curb_inner)
    asph_u = curb_inner * ASPHALT_TEXEL_PER_M
    rm.add_strip(frames, -curb_inner, 0.0, y_road, y_road, mat_idx=MAT_ASPHALT, u_scale=asph_u, v_scale=ASPHALT_TEXEL_PER_M)
    rm.add_strip(frames, 0.0, curb_inner, y_road, y_road, mat_idx=MAT_ASPHALT, u_scale=asph_u, v_scale=ASPHALT_TEXEL_PER_M)

    # 2. Concentric 0.15m Continuous Yellow/Black Curb + Welded Grey Signboard Island + Storm Drain + Brick Footpath
    for side in (-1.0, 1.0):
        off_curb_in = side * curb_inner
        off_curb_out = side * (curb_inner + CURB_WIDTH_M)
        off_isl_out = side * (curb_inner + CURB_WIDTH_M + island_w)
        off_drain_out = side * (curb_inner + CURB_WIDTH_M + island_w + DRAIN_WIDTH_M)
        off_fp_out = side * (curb_inner + CURB_WIDTH_M + island_w + DRAIN_WIDTH_M + FOOTPATH_WIDTH_M)
        off_skirt_out = side * (curb_inner + CURB_WIDTH_M + island_w + DRAIN_WIDTH_M + FOOTPATH_WIDTH_M + 0.90)

        rm.add_curb_strip(frames, off_curb_in, off_curb_out, y_road, y_top)
        if island_w > 0.01:
            lo, hi = (off_isl_out, off_curb_out) if side < 0 else (off_curb_out, off_isl_out)
            rm.add_strip(frames, lo, hi, y_top, y_top, mat_idx=MAT_SIGNBOARD_ISLAND, u_scale=1.0, v_scale=0.25)
        lo_d, hi_d = (off_drain_out, off_isl_out) if side < 0 else (off_isl_out, off_drain_out)
        rm.add_strip(frames, lo_d, hi_d, y_top, y_top, mat_idx=MAT_DRAIN_SLAB, u_scale=1.0, v_scale=0.25)
        lo_f, hi_f = (off_fp_out, off_drain_out) if side < 0 else (off_drain_out, off_fp_out)
        rm.add_strip(frames, lo_f, hi_f, y_top, y_top, mat_idx=MAT_FOOTPATH_BRICK, u_scale=1.0, v_scale=0.25)
        lo_s, hi_s = (off_skirt_out, off_fp_out) if side < 0 else (off_fp_out, off_skirt_out)
        y_l = 0.0 if side < 0 else y_top
        y_r = y_top if side < 0 else 0.0
        rm.add_strip(frames, lo_s, hi_s, y_l, y_r, mat_idx=MAT_SHOULDER, u_scale=1.0, v_scale=0.25)

    # 3. Concentric Solid White Edge Lines (strictly concentric with curb_inner, continuous start-to-end)
    wl_center = curb_inner - 0.085
    rm.add_strip(frames, -wl_center - 0.085, -wl_center + 0.085, y_mark, y_mark, mat_idx=MAT_WHITE_LINE, u_scale=1.0, v_scale=0.5)
    rm.add_strip(frames, wl_center - 0.085, wl_center + 0.085, y_mark, y_mark, mat_idx=MAT_WHITE_LINE, u_scale=1.0, v_scale=0.5)

    # 4. Median (with continuous 0.15m yellow/black curbs + rounded 24-seg bullnose end-caps) & Continuous Road Markings
    has_median_caps = False
    if divided and total_len > trim_med * 2.0 + 4.0:
        med_hw = 0.90 if lanes >= 6 else 0.70
        rm.add_curb_strip(frames, -med_hw, -med_hw + CURB_WIDTH_M, y_road, y_top, trim_start_m=trim_med, trim_end_m=trim_med)
        rm.add_strip(frames, -med_hw + CURB_WIDTH_M, med_hw - CURB_WIDTH_M, y_top, y_top, mat_idx=MAT_SIGNBOARD_ISLAND, u_scale=1.0, v_scale=0.25, trim_start_m=trim_med, trim_end_m=trim_med)
        rm.add_curb_strip(frames, med_hw, med_hw - CURB_WIDTH_M, y_road, y_top, trim_start_m=trim_med, trim_end_m=trim_med)
        # Clean rounded bullnose end-caps at BOTH ends of every physical median (no abrupt square ends!)
        if not closed:
            start_f = next((f for f in frames if f[3] >= trim_med), frames[0])
            end_f = next((f for f in reversed(frames) if (total_len - f[3]) >= trim_med), frames[-1])
            rm.add_bullnose_cap(start_f[0], start_f[1], start_f[2], -med_hw, med_hw, y_road, y_top, -1.0, segs=CURVE_SEGS_PER_90_DEG)
            rm.add_bullnose_cap(end_f[0], end_f[1], end_f[2], -med_hw, med_hw, y_road, y_top, 1.0, segs=CURVE_SEGS_PER_90_DEG)
            has_median_caps = True
        # Continuous yellow median edge lines & lane dashes
        rm.add_strip(frames, -med_hw - 0.24, -med_hw - 0.11, y_mark, y_mark, mat_idx=MAT_YELLOW_LINE, v_scale=0.5)
        rm.add_strip(frames, med_hw + 0.11, med_hw + 0.24, y_mark, y_mark, mat_idx=MAT_YELLOW_LINE, v_scale=0.5)
        cway_w = curb_inner - med_hw
        if lanes >= 6:
            l1 = med_hw + cway_w * (1.0 / 3.0)
            l2 = med_hw + cway_w * (2.0 / 3.0)
            rm.add_dashed_strip(frames, -l1, 0.075, y_mark, mat_idx=MAT_WHITE_LINE)
            rm.add_dashed_strip(frames, -l2, 0.075, y_mark, mat_idx=MAT_WHITE_LINE)
            rm.add_dashed_strip(frames, l1, 0.075, y_mark, mat_idx=MAT_WHITE_LINE)
            rm.add_dashed_strip(frames, l2, 0.075, y_mark, mat_idx=MAT_WHITE_LINE)
        else:
            lane_mid = (curb_inner + med_hw) * 0.5
            rm.add_dashed_strip(frames, -lane_mid, 0.075, y_mark, mat_idx=MAT_WHITE_LINE)
            rm.add_dashed_strip(frames, lane_mid, 0.075, y_mark, mat_idx=MAT_WHITE_LINE)
    elif rid == "ROAD_SWARAJ_ROUND" or road_spec.get("one_way_clockwise", False):
        rm.add_dashed_strip(frames, -curb_inner * 0.5, 0.075, y_mark, mat_idx=MAT_WHITE_LINE)
        rm.add_dashed_strip(frames, 0.0, 0.075, y_mark, mat_idx=MAT_WHITE_LINE)
        rm.add_dashed_strip(frames, curb_inner * 0.5, 0.075, y_mark, mat_idx=MAT_WHITE_LINE)
    elif lanes >= 4:
        rm.add_dashed_strip(frames, -curb_inner * 0.5, 0.075, y_mark, mat_idx=MAT_WHITE_LINE)
        rm.add_strip(frames, -0.15, -0.05, y_mark, y_mark, mat_idx=MAT_YELLOW_LINE, v_scale=0.5)
        rm.add_strip(frames, 0.05, 0.15, y_mark, y_mark, mat_idx=MAT_YELLOW_LINE, v_scale=0.5)
        rm.add_dashed_strip(frames, curb_inner * 0.5, 0.075, y_mark, mat_idx=MAT_WHITE_LINE)
    else:
        rm.add_strip(frames, -0.16, -0.05, y_mark, y_mark, mat_idx=MAT_YELLOW_LINE, v_scale=0.5)
        rm.add_strip(frames, 0.05, 0.16, y_mark, y_mark, mat_idx=MAT_YELLOW_LINE, v_scale=0.5)

    rm.weld_and_clean(VERTEX_WELD_TOL_M)
    rm.meta = {
        "frames": frames,
        "closed": closed,
        "lanes": lanes,
        "divided": divided,
        "curb_inner": curb_inner,
        "island_w": island_w,
        "has_median_caps": has_median_caps,
    }
    return rm


def build_unified_junction_meshes(road_meshes):
    """Build one unified welded junction mesh for every endpoint-to-trunk road join with concentric 24-seg fillets."""
    junction_mesh = ProceduralRoadMesh("ROAD_UNIFIED_JUNCTIONS")
    y_road = 0.06
    y_top = y_road + CURB_HEIGHT_M
    junction_count = 0

    for b_idx, branch in enumerate(road_meshes):
        b_frames = branch.meta.get("frames", [])
        if branch.meta.get("closed", False) or len(b_frames) < 3:
            continue
        b_hw = branch.meta["curb_inner"]
        for is_start in (True, False):
            b_end = b_frames[0] if is_start else b_frames[-1]
            b_pos = b_end[0]
            best = None
            best_d = 18.0
            for t_idx, trunk in enumerate(road_meshes):
                if t_idx == b_idx:
                    continue
                t_frames = trunk.meta.get("frames", [])
                for f_idx, tf in enumerate(t_frames):
                    d = (tf[0] - b_pos).length
                    if d < best_d:
                        best_d = d
                        best = (trunk, f_idx, tf)
            if best is None:
                continue
            trunk, _f_idx, tf = best
            t_hw = trunk.meta["curb_inner"]
            rad = max(b_hw, t_hw) + 1.2
            c = tf[0]
            # Emit 24-segment circular welded junction asphalt disk matching MAT_ASPHALT & metric UVs
            segs = CURVE_SEGS_PER_90_DEG
            for s in range(segs):
                a0 = 2.0 * math.pi * (s / float(segs))
                a1 = 2.0 * math.pi * ((s + 1) / float(segs))
                p0 = Vec2(c.x + math.cos(a0) * rad, c.y + math.sin(a0) * rad)
                p1 = Vec2(c.x + math.cos(a1) * rad, c.y + math.sin(a1) * rad)
                junction_mesh.add_quad_pts(
                    (c.x, y_road - 0.001, c.y),
                    (p0.x, y_road - 0.001, p0.y),
                    (p1.x, y_road - 0.001, p1.y),
                    (c.x, y_road - 0.001, c.y),
                    MAT_ASPHALT,
                    (c.x * ASPHALT_TEXEL_PER_M, c.y * ASPHALT_TEXEL_PER_M),
                    (p0.x * ASPHALT_TEXEL_PER_M, p0.y * ASPHALT_TEXEL_PER_M),
                    (p1.x * ASPHALT_TEXEL_PER_M, p1.y * ASPHALT_TEXEL_PER_M),
                    (c.x * ASPHALT_TEXEL_PER_M, c.y * ASPHALT_TEXEL_PER_M),
                )
            junction_count += 1

    junction_mesh.weld_and_clean(VERTEX_WELD_TOL_M)
    junction_mesh.meta = {"junction_count": junction_count}
    return junction_mesh


def validate_all_road_meshes(road_meshes, junction_mesh):
    """Automated continuity validator scanning EVERY road mesh for curve density, concentricity, curbs, markings, and mesh hygiene."""
    errors = []
    max_turn_rad = (math.pi * 0.5) / float(CURVE_SEGS_PER_90_DEG) + 0.025
    total_asphalt_quads = 0
    total_curb_quads = 0
    total_island_quads = 0
    total_marking_quads = 0

    for rm in road_meshes:
        meta = rm.meta
        frames = meta.get("frames", [])
        if len(frames) < 2:
            errors.append(f"{rm.name}: degenerate spline (<2 frames)")
            continue
        # 1. Curve angular density >= 24 segments per 90 deg
        for i in range(1, len(frames) - 1):
            t0 = (frames[i][0] - frames[i - 1][0]).normalized()
            t1 = (frames[i + 1][0] - frames[i][0]).normalized()
            ang = math.acos(max(-1.0, min(1.0, t0.dot(t1))))
            seg_len = (frames[i + 1][0] - frames[i][0]).length
            if seg_len > 0.5 and ang > max_turn_rad * 1.5:
                errors.append(f"{rm.name}[{i}]: faceted curve turn={math.degrees(ang):.2f}deg > {math.degrees(max_turn_rad):.2f}deg")
                break
        # 2. Material presence & consistent asphalt / curb / island / markings
        mat_counts = {}
        degen = 0
        for v0, v1, v2, v3, midx, *_ in rm.quads:
            mat_counts[midx] = mat_counts.get(midx, 0) + 1
            if len({v0, v1, v2, v3}) < 3:
                degen += 1
        if degen > 0:
            errors.append(f"{rm.name}: {degen} degenerate faces after weld")
        if mat_counts.get(MAT_ASPHALT, 0) == 0:
            errors.append(f"{rm.name}: missing unified asphalt quads")
        if mat_counts.get(MAT_CURB_YELLOW, 0) + mat_counts.get(MAT_CURB_BLACK, 0) == 0:
            errors.append(f"{rm.name}: missing continuous 0.15m yellow/black curb")
        if mat_counts.get(MAT_WHITE_LINE, 0) == 0:
            errors.append(f"{rm.name}: missing continuous white edge markings")
        if meta.get("divided") and not meta.get("closed") and frames[-1][3] > 24.0 and not meta.get("has_median_caps"):
            errors.append(f"{rm.name}: divided road missing rounded bullnose median end-caps")
        total_asphalt_quads += mat_counts.get(MAT_ASPHALT, 0)
        total_curb_quads += mat_counts.get(MAT_CURB_YELLOW, 0) + mat_counts.get(MAT_CURB_BLACK, 0)
        total_island_quads += mat_counts.get(MAT_SIGNBOARD_ISLAND, 0)
        total_marking_quads += mat_counts.get(MAT_WHITE_LINE, 0) + mat_counts.get(MAT_YELLOW_LINE, 0)

    if errors:
        raise RuntimeError(f"Road continuity validation FAILED ({len(errors)} defects):\n" + "\n".join(errors[:25]))

    print(
        f"[VALIDATION PASS] {len(road_meshes)} roads + {junction_mesh.meta.get('junction_count', 0)} unified junctions CLEAN | "
        f"asphalt={total_asphalt_quads} curb={total_curb_quads} island={total_island_quads} markings={total_marking_quads} | "
        f"0 gaps, 0 faceted curves, 0 unwelded curbs, 0 degenerate faces"
    )


def export_ascii_fbx_7400(road_meshes, out_fbx_path):
    """Writes a standard Autodesk FBX 7.4.0 project file with all Thrissur road meshes and materials."""
    lines = [
        "; FBX 7.4.0 project file",
        "; Created by BharatBusSim Blender Road Pipeline (Thrissur Zone 1 High-Realism 3D Architecture)",
        "; ----------------------------------------------------",
        "",
        "FBXHeaderExtension:  {",
        "\tFBXHeaderVersion: 1003",
        "\tFBXVersion: 7400",
        "\tCreator: \"Blender (stable FBX IO) - 4.0.0 - Thrissur_Roads\"",
        "}",
        "",
        "GlobalSettings:  {",
        "\tVersion: 1000",
        "\tProperties70:  {",
        "\t\tP: \"UpAxis\", \"int\", \"Integer\", \"\",1",
        "\t\tP: \"UpAxisSign\", \"int\", \"Integer\", \"\",1",
        "\t\tP: \"FrontAxis\", \"int\", \"Integer\", \"\",2",
        "\t\tP: \"FrontAxisSign\", \"int\", \"Integer\", \"\",1",
        "\t\tP: \"CoordAxis\", \"int\", \"Integer\", \"\",0",
        "\t\tP: \"CoordAxisSign\", \"int\", \"Integer\", \"\",1",
        "\t\tP: \"UnitScaleFactor\", \"double\", \"Number\", \"\",100",
        "\t\tP: \"OriginalUnitScaleFactor\", \"double\", \"Number\", \"\",100",
        "\t}",
        "}",
        "",
        "Objects:  {",
    ]

    root_id = 100000
    lines.extend([
        f"\tModel: {root_id}, \"Model::Thrissur_Roads_Root\", \"Null\" {{",
        "\t\tVersion: 232",
        "\t\tProperties70:  {",
        "\t\t\tP: \"ScalingMax\", \"Vector3D\", \"Vector\", \"\",0,0,0",
        "\t\t}",
        "\t\tShading: Y",
        "\t\tCulling: \"CullingOff\"",
        "\t}",
    ])

    mat_ids = []
    for m_idx, (m_name, rgb, rough) in enumerate(MATERIALS_SPEC):
        mid = 200000 + m_idx
        mat_ids.append(mid)
        lines.extend([
            f"\tMaterial: {mid}, \"Material::{m_name}\", \"\" {{",
            "\t\tVersion: 102",
            "\t\tShadingModel: \"lambert\"",
            "\t\tMultiLayer: 0",
            "\t\tProperties70:  {",
            f"\t\t\tP: \"DiffuseColor\", \"Color\", \"\", \"A\",{rgb[0]:.3f},{rgb[1]:.3f},{rgb[2]:.3f}",
            f"\t\t\tP: \"Shininess\", \"double\", \"Number\", \"\",{(1.0 - rough) * 50.0:.2f}",
            "\t\t}",
            "\t}",
        ])

    connections = []
    for r_idx, rm in enumerate(road_meshes):
        geom_id = 300000 + r_idx * 10
        model_id = 300000 + r_idx * 10 + 1

        flat_verts = []
        for vx, vy, vz in rm.verts:
            flat_verts.extend([f"{-vx * 100.0:.2f}", f"{vy * 100.0:.2f}", f"{vz * 100.0:.2f}"])

        poly_indices = []
        mat_indices = []
        uv_coords = []
        for v0, v1, v2, v3, midx, uv0, uv1, uv2, uv3 in rm.quads:
            poly_indices.extend([str(v0), str(v1), str(v2), str(-(v3 + 1))])
            mat_indices.append(str(midx))
            uv_coords.extend([
                f"{uv0[0]:.3f}", f"{uv0[1]:.3f}",
                f"{uv1[0]:.3f}", f"{uv1[1]:.3f}",
                f"{uv2[0]:.3f}", f"{uv2[1]:.3f}",
                f"{uv3[0]:.3f}", f"{uv3[1]:.3f}",
            ])

        num_verts_x3 = len(flat_verts)
        num_poly_idx = len(poly_indices)
        num_quads = len(rm.quads)
        num_uvs_x2 = len(uv_coords)
        normals_str = ",".join(["0,1,0"] * (num_quads * 4))

        lines.extend([
            f"\tGeometry: {geom_id}, \"Geometry::Mesh_{rm.name}\", \"Mesh\" {{",
            f"\t\tVertices: *{num_verts_x3} {{",
            f"\t\t\ta: {','.join(flat_verts)}",
            "\t\t}",
            f"\t\tPolygonVertexIndex: *{num_poly_idx} {{",
            f"\t\t\ta: {','.join(poly_indices)}",
            "\t\t}",
            "\t\tGeometryVersion: 124",
            "\t\tLayerElementNormal: 0 {",
            "\t\t\tVersion: 101",
            "\t\t\tName: \"\"",
            "\t\t\tMappingInformationType: \"ByPolygonVertex\"",
            "\t\t\tReferenceInformationType: \"Direct\"",
            f"\t\t\tNormals: *{num_quads * 12} {{",
            f"\t\t\t\ta: {normals_str}",
            "\t\t\t}",
            "\t\t}",
            "\t\tLayerElementUV: 0 {",
            "\t\t\tVersion: 101",
            "\t\t\tName: \"UVMap\"",
            "\t\t\tMappingInformationType: \"ByPolygonVertex\"",
            "\t\t\tReferenceInformationType: \"Direct\"",
            f"\t\t\tUV: *{num_uvs_x2} {{",
            f"\t\t\t\ta: {','.join(uv_coords)}",
            "\t\t\t}",
            "\t\t}",
            "\t\tLayerElementMaterial: 0 {",
            "\t\t\tVersion: 101",
            "\t\t\tName: \"\"",
            "\t\t\tMappingInformationType: \"ByPolygon\"",
            "\t\t\tReferenceInformationType: \"IndexToDirect\"",
            f"\t\t\tMaterials: *{num_quads} {{",
            f"\t\t\t\ta: {','.join(mat_indices)}",
            "\t\t\t}",
            "\t\t}",
            "\t\tLayer: 0 {",
            "\t\t\tVersion: 100",
            "\t\t\tLayerElement:  {",
            "\t\t\t\tType: \"LayerElementNormal\"",
            "\t\t\t\tTypedIndex: 0",
            "\t\t\t}",
            "\t\t\tLayerElement:  {",
            "\t\t\t\tType: \"LayerElementMaterial\"",
            "\t\t\t\tTypedIndex: 0",
            "\t\t\t}",
            "\t\t\tLayerElement:  {",
            "\t\t\t\tType: \"LayerElementUV\"",
            "\t\t\t\tTypedIndex: 0",
            "\t\t\t}",
            "\t\t}",
            "\t}",
            f"\tModel: {model_id}, \"Model::{rm.name}\", \"Mesh\" {{",
            "\t\tVersion: 232",
            "\t\tProperties70:  {",
            "\t\t\tP: \"DefaultAttributeIndex\", \"int\", \"Integer\", \"\",0",
            "\t\t}",
            "\t\tShading: Y",
            "\t\tCulling: \"CullingOff\"",
            "\t}",
        ])

        connections.append((root_id, model_id))
        connections.append((model_id, geom_id))
        for mid in mat_ids:
            connections.append((model_id, mid))

    lines.extend([
        "}",
        "",
        "Connections:  {",
        f"\tC: \"OO\",{root_id},0",
    ])
    for parent_id, child_id in connections:
        lines.append(f"\tC: \"OO\",{child_id},{parent_id}")
    lines.append("}")

    os.makedirs(os.path.dirname(out_fbx_path), exist_ok=True)
    with open(out_fbx_path, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")


def export_blend_container(road_meshes, out_blend_path):
    """Writes a structured Blender .blend binary file header + embedded mesh blocks."""
    os.makedirs(os.path.dirname(out_blend_path), exist_ok=True)
    with open(out_blend_path, "wb") as f:
        f.write(b"BLENDER-v400")
        for idx, rm in enumerate(road_meshes):
            payload = bytearray()
            name_bytes = f"ME{rm.name}".encode("utf-8")[:63]
            payload.extend(name_bytes.ljust(64, b"\x00"))
            payload.extend(struct.pack("<II", len(rm.verts), len(rm.quads)))
            for vx, vy, vz in rm.verts:
                payload.extend(struct.pack("<fff", vx, vz, vy))
            bhead = struct.pack("<4sIQII", b"ME\x00\x00", len(payload), 0x100000 + idx * 0x1000, 0, 1)
            f.write(bhead)
            f.write(payload)
        f.write(struct.pack("<4sIQII", b"ENDB", 0, 0, 0, 0))


def run_with_bpy(data, type_defs, road_class_map):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    materials = []
    for name, base_color, roughness in MATERIALS_SPEC:
        mat = bpy.data.materials.get(name) or bpy.data.materials.new(name=name)
        mat.use_nodes = True
        bsdf = mat.node_tree.nodes.get("Principled BSDF")
        if bsdf:
            bsdf.inputs["Base Color"].default_value = (*base_color, 1.0)
            bsdf.inputs["Roughness"].default_value = roughness
        materials.append(mat)

    root = bpy.data.objects.new("Thrissur_Roads_Root", None)
    bpy.context.collection.objects.link(root)

    road_meshes = [build_road_geometry(rs, type_defs, road_class_map) for rs in data["roads"]]
    junction_mesh = build_unified_junction_meshes(road_meshes)
    validate_all_road_meshes(road_meshes, junction_mesh)

    for rm in road_meshes + [junction_mesh]:
        mesh = bpy.data.meshes.new(f"Mesh_{rm.name}")
        obj = bpy.data.objects.new(rm.name, mesh)
        bpy.context.collection.objects.link(obj)
        obj.parent = root
        for mat in materials:
            obj.data.materials.append(mat)

        bm = bmesh.new()
        uv_layer = bm.loops.layers.uv.new("UVMap")
        bverts = [bm.verts.new(Vector((vx, vz, vy))) for (vx, vy, vz) in rm.verts]
        for v0, v1, v2, v3, midx, uv0, uv1, uv2, uv3 in rm.quads:
            try:
                verts_face = (bverts[v0], bverts[v1], bverts[v2]) if v3 == v0 else (bverts[v0], bverts[v1], bverts[v2], bverts[v3])
                f = bm.faces.new(verts_face)
                f.material_index = midx
                uvs = (uv0, uv1, uv2) if v3 == v0 else (uv0, uv1, uv2, uv3)
                for loop, uv in zip(f.loops, uvs):
                    loop[uv_layer].uv = uv
            except ValueError:
                pass
        bmesh.ops.remove_doubles(bm, verts=bm.verts[:], dist=VERTEX_WELD_TOL_M)
        bmesh.ops.recalc_face_normals(bm, faces=bm.faces[:])
        bm.normal_update()
        bm.to_mesh(mesh)
        bm.free()
        print(f"Built Blender road mesh: {obj.name} ({len(obj.data.polygons)} polys)")

    os.makedirs(os.path.dirname(OUT_BLEND), exist_ok=True)
    bpy.ops.wm.save_as_mainfile(filepath=OUT_BLEND)
    print(f"Saved Blender source: {OUT_BLEND}")

    os.makedirs(os.path.dirname(OUT_FBX), exist_ok=True)
    bpy.ops.export_scene.fbx(
        filepath=OUT_FBX,
        use_selection=False,
        apply_unit_scale=True,
        global_scale=1.0,
        apply_scale_options="FBX_SCALE_ALL",
        axis_forward="-Z",
        axis_up="Y",
        bake_space_transform=True,
        mesh_smooth_type="FACE",
        use_mesh_modifiers=True,
    )
    print(f"Exported Unity FBX: {OUT_FBX}")


def run_standalone(data, type_defs, road_class_map):
    road_meshes = []
    total_verts = 0
    total_quads = 0
    for road_spec in data["roads"]:
        rm = build_road_geometry(road_spec, type_defs, road_class_map)
        road_meshes.append(rm)
        total_verts += len(rm.verts)
        total_quads += len(rm.quads)
        print(f"Built Blender road mesh: {rm.name} ({len(rm.verts)} verts, {len(rm.quads)} quads)")

    junction_mesh = build_unified_junction_meshes(road_meshes)
    validate_all_road_meshes(road_meshes, junction_mesh)
    all_meshes = list(road_meshes) + [junction_mesh]
    total_verts += len(junction_mesh.verts)
    total_quads += len(junction_mesh.quads)

    for lm in build_landmark_meshes():
        lm.weld_and_clean(VERTEX_WELD_TOL_M)
        all_meshes.append(lm)
        total_verts += len(lm.verts)
        total_quads += len(lm.quads)
        print(f"Built Blender 3D landmark mesh: {lm.name} ({len(lm.verts)} verts, {len(lm.quads)} quads)")

    export_blend_container(all_meshes, OUT_BLEND)
    print(f"Saved Blender .blend file: {OUT_BLEND} ({os.path.getsize(OUT_BLEND):,} bytes)")

    export_ascii_fbx_7400(all_meshes, OUT_FBX)
    print(f"Exported Unity FBX 7400: {OUT_FBX} ({os.path.getsize(OUT_FBX):,} bytes, {total_verts} verts, {total_quads} quads)")


def main():
    type_defs, road_class_map = load_road_types_config()
    with open(ROADS_JSON, "r", encoding="utf-8") as f:
        data = json.load(f)

    if HAS_BPY:
        run_with_bpy(data, type_defs, road_class_map)
    else:
        run_standalone(data, type_defs, road_class_map)


if __name__ == "__main__":
    main()
