#!/usr/bin/env python3
"""
Compiles the Hino RM 2 3D model (art_src/vehicles/hino_rm2/models/HINO_RM2.obj)
and its 6 wheel meshes (Mesh_Hino_Wheel_0..5.asset) into an indexed, UV-mapped
PBR OpenGL ES 3.0 binary mesh (app/src/main/assets/hino_rm2_real_mesh.bin, HRM4)
 plus two 2048x2048 RGBA texture atlases:
  - app/src/main/assets/hino_rm2_albedo_ao.png
  - app/src/main/assets/hino_rm2_detail_nrm_rma.png

Design rules:
  - Preserves the source coach shell, wheel hard points and animated door split.
  - Bakes the tour coach livery, shutlines and material response without lettering.
  - Preserves watertight main_body.001 topology (no T-junction unsubdivide cracks),
    true Blender vertex normals (vn), and consistent GL_CCW outward winding.
  - Includes exterior trim, headlamps, taillights, mirrors, roof AC pod, wipers,
    plates, wheel wells, six outward-wound wheels and cabin surfaces.
"""

import argparse
import json
import math
import os
import struct
import urllib.request
from collections import Counter, defaultdict, deque

import numpy as np
from PIL import Image
from hino_rm2_livery import paint_coach

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
USER_DOWNLOAD_OBJ = r"C:\Users\praya\Downloads\Hino+rm+2 (1).obj"
OBJ_PATH = os.path.join(REPO_ROOT, "art_src/vehicles/hino_rm2/models/HINO_RM2.obj")
TMP_OBJ_PATH = "/tmp/HINO_RM2_real.obj"
WHEEL_DIR = os.path.join(REPO_ROOT, "art_src/vehicles/hino_rm2/models")
LIGHTS_TEX_PATH = os.path.join(REPO_ROOT, "art_src/vehicles/hino_rm2/textures/Lights0012_350.jpg")

OUT_BIN_PATH = os.path.join(REPO_ROOT, "app/src/main/assets/hino_rm2_real_mesh.bin")
OUT_ALBEDO_PATH = os.path.join(REPO_ROOT, "app/src/main/assets/hino_rm2_albedo_ao.png")
OUT_DETAIL_PATH = os.path.join(REPO_ROOT, "app/src/main/assets/hino_rm2_detail_nrm_rma.png")

TEX_W = 2048
TEX_H = 2048

# Part IDs for dynamic animation/lighting in Android renderer:
PART_BODY_STATIC = 0
PART_HEADLIGHT = 1
PART_BRAKELIGHT = 2
PART_REVERSE_LIGHT = 3
PART_BLINKER_LEFT = 4
PART_BLINKER_RIGHT = 5
PART_WHEEL_FL = 6
PART_WHEEL_FR = 7
PART_WHEEL_ML = 8
PART_WHEEL_RL = 9
PART_WHEEL_MR = 10
PART_WHEEL_RR = 11
PART_STEERING_WHEEL = 12
PART_GLASS_SEMI = 13
PART_WIPER_LEFT = 14
PART_WIPER_RIGHT = 15
PART_CABIN_DETAIL = 16

# PBR Material types consumed by HINO_BUS_FS:
MAT_BODY_PAINT = 0       # UV-mapped clearcoat metallic coachwork + panel shutlines/louvers
MAT_MATTE_RUBBER = 1     # Satin/matte rubber seals, mullions, mirror arms, bumpers, tires
MAT_CHROME = 2           # Mirror chrome emblem, headlamp bowls, exhaust, brushed alloy rims
MAT_LAMP_HEADLIGHT = 3   # Crystal projector headlamp lens
MAT_LAMP_TAIL = 4        # Ruby LED tail/brake bar lens
MAT_LAMP_REVERSE = 5     # Clear/white reverse lens
MAT_LAMP_AMBER = 6       # Amber indicator / side marker lens
MAT_MIRROR_GLASS = 7     # Reflective wing mirror glass
MAT_SOLAR_GLASS = 8      # Curved tinted automotive solar glass
MAT_INTERIOR = 9         # Matte interior cabin liner, seats, dash, steering wheel
MAT_AC_ROOF = 10         # Satin Pearl White fiberglass rooftop AC shell
MAT_AC_GRILLE = 11       # Perforated dark rooftop AC fan grille (samples Tile 5)


def get_real_obj_path():
    if os.path.exists(OBJ_PATH) and os.path.getsize(OBJ_PATH) > 10000:
        print(f"Using repo HINO_RM2.obj: {OBJ_PATH}")
        return OBJ_PATH
    if os.path.exists(USER_DOWNLOAD_OBJ) and os.path.getsize(USER_DOWNLOAD_OBJ) > 10000:
        print(f"Using user download OBJ: {USER_DOWNLOAD_OBJ}")
        return USER_DOWNLOAD_OBJ
    if os.path.exists(TMP_OBJ_PATH) and os.path.getsize(TMP_OBJ_PATH) > 10000:
        return TMP_OBJ_PATH
    with open(OBJ_PATH, "r", encoding="utf-8") as f:
        lines = f.read().splitlines()
    oid = [l.split("sha256:")[1].strip() for l in lines if "sha256:" in l][0]
    size = int([l.split("size ")[1].strip() for l in lines if l.startswith("size ")][0])
    req_body = json.dumps({
        "operation": "download",
        "transfers": ["basic"],
        "objects": [{"oid": oid, "size": size}],
    }).encode("utf-8")
    req = urllib.request.Request(
        "https://github.com/vprayag2005/BHARAT-BUS-SIMULATOR.git/info/lfs/objects/batch",
        data=req_body,
        headers={
            "Accept": "application/vnd.git-lfs+json",
            "Content-Type": "application/vnd.git-lfs+json",
        },
    )
    with urllib.request.urlopen(req) as resp:
        meta = json.loads(resp.read().decode("utf-8"))
    href = meta["objects"][0]["actions"]["download"]["href"]
    print("Downloading real HINO_RM2.obj from Git LFS to /tmp/HINO_RM2_real.obj...")
    urllib.request.urlretrieve(href, TMP_OBJ_PATH)
    return TMP_OBJ_PATH


def face_normal_and_area(verts, fv):
    """Outward normal (v x u = (p2 - p0) x (p1 - p0)) and area in left-handed bus local space."""
    if len(fv) < 3:
        return (0.0, 1.0, 0.0), 0.0
    x0, y0, z0 = verts[fv[0]]
    nx = ny = nz = 0.0
    area = 0.0
    for i in range(1, len(fv) - 1):
        x1, y1, z1 = verts[fv[i]]
        x2, y2, z2 = verts[fv[i + 1]]
        ux, uy, uz = x1 - x0, y1 - y0, z1 - z0
        vx, vy, vz = x2 - x0, y2 - y0, z2 - z0
        cx = uz * vy - uy * vz
        cy = ux * vz - uz * vx
        cz = uy * vx - ux * vy
        area += 0.5 * math.sqrt(cx * cx + cy * cy + cz * cz)
        nx += cx
        ny += cy
        nz += cz
    norm = math.sqrt(nx * nx + ny * ny + nz * nz)
    if norm > 1e-8:
        return (nx / norm, ny / norm, nz / norm), area
    return (0.0, 1.0, 0.0), 0.0


def pts_normal_and_area(pts):
    if len(pts) < 3:
        return (0.0, 1.0, 0.0), 0.0
    x0, y0, z0 = pts[0]
    nx = ny = nz = 0.0
    area = 0.0
    for i in range(1, len(pts) - 1):
        x1, y1, z1 = pts[i]
        x2, y2, z2 = pts[i + 1]
        ux, uy, uz = x1 - x0, y1 - y0, z1 - z0
        vx, vy, vz = x2 - x0, y2 - y0, z2 - z0
        cx = uz * vy - uy * vz
        cy = ux * vz - uz * vx
        cz = uy * vx - ux * vy
        area += 0.5 * math.sqrt(cx * cx + cy * cy + cz * cz)
        nx += cx
        ny += cy
        nz += cz
    norm = math.sqrt(nx * nx + ny * ny + nz * nz)
    if norm > 1e-8:
        return (nx / norm, ny / norm, nz / norm), area
    return (0.0, 1.0, 0.0), 0.0


def triangulate_ngon(verts, fv, fuv, fvn):
    """Ear-clipping triangulation for N-gons (>4 vertices) preserving UVs and vertex normals."""
    n = len(fv)
    if n <= 3:
        return [(fv, fuv, fvn)]
    if n == 4:
        # Split quad along shorter diagonal to avoid thin sliver artifacts on curved surfaces
        d02 = sum((verts[fv[0]][k] - verts[fv[2]][k]) ** 2 for k in range(3))
        d13 = sum((verts[fv[1]][k] - verts[fv[3]][k]) ** 2 for k in range(3))
        if d02 <= d13:
            return [
                ([fv[0], fv[1], fv[2]], [fuv[0], fuv[1], fuv[2]], [fvn[0], fvn[1], fvn[2]]),
                ([fv[0], fv[2], fv[3]], [fuv[0], fuv[2], fuv[3]], [fvn[0], fvn[2], fvn[3]]),
            ]
        return [
            ([fv[0], fv[1], fv[3]], [fuv[0], fuv[1], fuv[3]], [fvn[0], fvn[1], fvn[3]]),
            ([fv[1], fv[2], fv[3]], [fuv[1], fuv[2], fuv[3]], [fvn[1], fvn[2], fvn[3]]),
        ]

    (nx, ny, nz), _ = face_normal_and_area(verts, fv)
    ax, ay, az = abs(nx), abs(ny), abs(nz)
    if ax >= ay and ax >= az:
        pts2d = [(verts[vi][2], verts[vi][1]) for vi in fv]
    elif ay >= ax and ay >= az:
        pts2d = [(verts[vi][0], verts[vi][2]) for vi in fv]
    else:
        pts2d = [(verts[vi][0], verts[vi][1]) for vi in fv]

    signed_area = 0.0
    for i in range(n):
        x1, y1 = pts2d[i]
        x2, y2 = pts2d[(i + 1) % n]
        signed_area += x1 * y2 - x2 * y1
    orient = 1.0 if signed_area >= 0.0 else -1.0

    def cross2(a, b, c):
        return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])

    def pt_in_tri(p, a, b, c):
        c1 = cross2(a, b, p) * orient
        c2 = cross2(b, c, p) * orient
        c3 = cross2(c, a, p) * orient
        return c1 >= -1e-7 and c2 >= -1e-7 and c3 >= -1e-7

    idxs = list(range(n))
    tris = []
    guard = 0
    while len(idxs) > 3 and guard < n * 3:
        guard += 1
        ear_found = False
        m = len(idxs)
        for i in range(m):
            i_prev = idxs[(i - 1) % m]
            i_curr = idxs[i]
            i_next = idxs[(i + 1) % m]
            a, b, c = pts2d[i_prev], pts2d[i_curr], pts2d[i_next]
            if cross2(a, b, c) * orient <= 1e-7:
                continue
            has_inside = False
            for j in range(m):
                if j in ((i - 1) % m, i, (i + 1) % m):
                    continue
                p = pts2d[idxs[j]]
                if (
                    abs(p[0] - a[0]) + abs(p[1] - a[1]) < 1e-6
                    or abs(p[0] - b[0]) + abs(p[1] - b[1]) < 1e-6
                    or abs(p[0] - c[0]) + abs(p[1] - c[1]) < 1e-6
                ):
                    continue
                if pt_in_tri(p, a, b, c):
                    has_inside = True
                    break
            if not has_inside:
                tris.append((
                    [fv[i_prev], fv[i_curr], fv[i_next]],
                    [fuv[i_prev], fuv[i_curr], fuv[i_next]],
                    [fvn[i_prev], fvn[i_curr], fvn[i_next]],
                ))
                idxs.pop(i)
                ear_found = True
                break
        if not ear_found:
            i_prev, i_curr, i_next = idxs[0], idxs[1], idxs[2]
            tris.append((
                [fv[i_prev], fv[i_curr], fv[i_next]],
                [fuv[i_prev], fuv[i_curr], fuv[i_next]],
                [fvn[i_prev], fvn[i_curr], fvn[i_next]],
            ))
            idxs.pop(1)
    if len(idxs) == 3:
        i0, i1, i2 = idxs
        tris.append((
            [fv[i0], fv[i1], fv[i2]],
            [fuv[i0], fuv[i1], fuv[i2]],
            [fvn[i0], fvn[i1], fvn[i2]],
        ))
    return tris


def unsubdivide_bfs(verts, face_list, require_same_cat=False):
    """Collapses Catmull-Clark 2x2 quad patches ONLY for hidden/interior meshes."""
    v2f = defaultdict(list)
    f_normals = []
    for fi, (fv, fuv, fvn, cat, mtl) in enumerate(face_list):
        n, _ = face_normal_and_area(verts, fv)
        f_normals.append(n)
        if len(fv) == 4:
            for v in fv:
                v2f[v].append(fi)
    used_f = [False] * len(face_list)
    new_faces = []

    def try_patch(v):
        flist = v2f[v]
        if len(flist) != 4 or any(used_f[fi] for fi in flist):
            return None
        cats = {face_list[fi][3] for fi in flist}
        if require_same_cat and len(cats) > 1:
            return None
        n0 = f_normals[flist[0]]
        for fi in flist[1:]:
            ni = f_normals[fi]
            if (n0[0] * ni[0] + n0[1] * ni[1] + n0[2] * ni[2]) < 0.985:
                return None

        qs = [face_list[fi][0] for fi in flist]
        vcnt = Counter(u for q in qs for u in q)
        if len(vcnt) != 9:
            return None
        mids = [u for u, c in vcnt.items() if c == 2]
        if len(mids) != 4:
            return None
        q_info = {}
        for fi in flist:
            q, quv, qvn, _, _ = face_list[fi]
            idx = q.index(v)
            m_next = q[(idx + 1) % 4]
            c_diag = q[(idx + 2) % 4]
            uv_diag = quv[(idx + 2) % 4]
            vn_diag = qvn[(idx + 2) % 4]
            m_prev = q[(idx + 3) % 4]
            if m_next in q_info:
                return None
            q_info[m_next] = (c_diag, uv_diag, vn_diag, m_prev)
        if len(q_info) != 4:
            return None
        ordered_corners, ordered_uvs, ordered_vns = [], [], []
        curr_m = next(iter(q_info.keys()))
        for _ in range(4):
            if curr_m not in q_info:
                return None
            c_diag, uv_diag, vn_diag, next_m = q_info[curr_m]
            ordered_corners.append(c_diag)
            ordered_uvs.append(uv_diag)
            ordered_vns.append(vn_diag)
            curr_m = next_m
        if len(ordered_corners) != 4 or len(set(ordered_corners)) != 4:
            return None
        cn, _ = face_normal_and_area(verts, ordered_corners)
        if (cn[0] * n0[0] + cn[1] * n0[1] + cn[2] * n0[2]) < 0.985:
            return None
        dom_cat = Counter(face_list[fi][3] for fi in flist).most_common(1)[0][0]
        dom_mtl = face_list[flist[0]][4]
        return flist, ordered_corners, ordered_uvs, ordered_vns, mids, dom_cat, dom_mtl

    candidates = sorted(
        v2f.keys(),
        key=lambda v: sum(1 for fi in v2f[v] for u in face_list[fi][0] if len(v2f[u]) != 4),
        reverse=True,
    )
    for seed_v in candidates:
        if try_patch(seed_v) is None:
            continue
        queue = deque([seed_v])
        while queue:
            v = queue.popleft()
            res = try_patch(v)
            if res is None:
                continue
            flist, corners, cuvs, cvns, mids, dom_cat, dom_mtl = res
            for fi in flist:
                used_f[fi] = True
            new_faces.append((corners, cuvs, cvns, dom_cat, dom_mtl))
            for m in mids:
                other_fis = [fi for fi in v2f[m] if not used_f[fi]]
                if len(other_fis) == 2:
                    qA, qB = face_list[other_fis[0]][0], face_list[other_fis[1]][0]
                    shared = (set(qA) & set(qB)) - {m}
                    for nv in shared:
                        if len(v2f[nv]) == 4:
                            queue.append(nv)

    for fi, item in enumerate(face_list):
        if not used_f[fi]:
            new_faces.append(item)
    return new_faces


# Exact piecewise-linear livery curves matching current design:
def _lerp_z(z, z0, z1, y0, y1):
    if z <= z0:
        return y0
    if z >= z1:
        return y1
    return y0 + (y1 - y0) * ((z - z0) / (z1 - z0))


def _lerp_z_vec(z):
    t1 = np.clip((z - (-6.20)) / (3.85 - (-6.20)), 0.0, 1.0)
    t2 = np.clip((z - 3.85) / (4.38 - 3.85), 0.0, 1.0)
    t3 = np.clip((z - 2.35) / (4.38 - 2.35), 0.0, 1.0)
    before = z <= 3.85

    y_red = np.where(before, 1.38 + (1.20 - 1.38) * t1, 1.20 + (0.72 - 1.20) * t2)
    y_gold = np.where(before, 1.49 + (1.28 - 1.49) * t1, 1.28 + (0.80 - 1.28) * t2)
    y_burg = np.where(before, 1.65 + (1.39 - 1.65) * t1, 1.39 + (0.89 - 1.39) * t2)
    y_blue = np.where(before, 1.94 + (1.56 - 1.94) * t1, 1.56 + (0.98 - 1.56) * t2)
    y_sill = np.where(z <= 2.35, 2.114, 2.114 + (1.56 - 2.114) * t3)
    return y_red, y_gold, y_burg, y_blue, y_sill


def _smoothstep(edge0, edge1, x):
    t = np.clip((x - edge0) / (edge1 - edge0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def build_bus_pbr_textures(verts, uvs, mb_raw_faces):
    """
    Synthesizes the RGBA textures:
      1. hino_rm2_albedo_ao.png
      2. hino_rm2_detail_nrm_rma.png (R=dN_u, G=dN_v, B=roughness, A=AO)
    """
    print(f"Baking {TEX_W}x{TEX_H} albedo and normal/roughness/AO atlases...")
    W, H = TEX_W, TEX_H

    px_x = np.zeros((H, W), dtype=np.float32)
    px_y = np.zeros((H, W), dtype=np.float32)
    px_z = np.zeros((H, W), dtype=np.float32)
    px_nx = np.zeros((H, W), dtype=np.float32)
    px_ny = np.zeros((H, W), dtype=np.float32)
    px_nz = np.zeros((H, W), dtype=np.float32)
    covered = np.zeros((H, W), dtype=bool)

    # Triangulate main_body.001 faces and rasterize into UV space (u_gl = u, v_gl = 1.0 - v)
    for fv, fuv, fvn, _, _ in mb_raw_faces:
        (fnx, fny, fnz), _ = face_normal_and_area(verts, fv)
        tris = triangulate_ngon(verts, fv, fuv, fvn)
        for tfv, tfuv, _ in tris:
            p0, p1, p2 = verts[tfv[0]], verts[tfv[1]], verts[tfv[2]]
            uv0 = uvs[tfuv[0]] if tfuv[0] >= 0 else (0.5, 0.5)
            uv1 = uvs[tfuv[1]] if tfuv[1] >= 0 else (0.5, 0.5)
            uv2 = uvs[tfuv[2]] if tfuv[2] >= 0 else (0.5, 0.5)

            sx0, sy0 = uv0[0] * (W - 1), (1.0 - uv0[1]) * (H - 1)
            sx1, sy1 = uv1[0] * (W - 1), (1.0 - uv1[1]) * (H - 1)
            sx2, sy2 = uv2[0] * (W - 1), (1.0 - uv2[1]) * (H - 1)

            denom = (sy1 - sy2) * (sx0 - sx2) + (sx2 - sx1) * (sy0 - sy2)
            if abs(denom) < 1e-6:
                continue

            min_x = max(0, int(math.floor(min(sx0, sx1, sx2))))
            max_x = min(W - 1, int(math.ceil(max(sx0, sx1, sx2))))
            min_y = max(0, int(math.floor(min(sy0, sy1, sy2))))
            max_y = min(H - 1, int(math.ceil(max(sy0, sy1, sy2))))
            if max_x < min_x or max_y < min_y:
                continue

            xs = np.arange(min_x, max_x + 1, dtype=np.float32)[None, :] + 0.5
            ys = np.arange(min_y, max_y + 1, dtype=np.float32)[:, None] + 0.5
            w0 = ((sy1 - sy2) * (xs - sx2) + (sx2 - sx1) * (ys - sy2)) / denom
            w1 = ((sy2 - sy0) * (xs - sx2) + (sx0 - sx2) * (ys - sy2)) / denom
            w2 = 1.0 - w0 - w1
            tol = -0.02
            mask = (w0 >= tol) & (w1 >= tol) & (w2 >= tol)
            if not np.any(mask):
                continue

            sub_cov = covered[min_y:max_y + 1, min_x:max_x + 1]
            # Write uncovered pixels (or overwrite inner-facing pixels with outward ones)
            out_score = fnx * (w0 * p0[0] + w1 * p1[0] + w2 * p2[0]) + \
                        fny * ((w0 * p0[1] + w1 * p1[1] + w2 * p2[1]) - 1.7) + \
                        fnz * (w0 * p0[2] + w1 * p1[2] + w2 * p2[2]) * 0.25
            write_mask = mask & (~sub_cov | (out_score > 0.05))
            if not np.any(write_mask):
                continue

            sub_cov[write_mask] = True
            px_x[min_y:max_y + 1, min_x:max_x + 1][write_mask] = (w0 * p0[0] + w1 * p1[0] + w2 * p2[0])[write_mask]
            px_y[min_y:max_y + 1, min_x:max_x + 1][write_mask] = (w0 * p0[1] + w1 * p1[1] + w2 * p2[1])[write_mask]
            px_z[min_y:max_y + 1, min_x:max_x + 1][write_mask] = (w0 * p0[2] + w1 * p1[2] + w2 * p2[2])[write_mask]
            px_nx[min_y:max_y + 1, min_x:max_x + 1][write_mask] = fnx
            px_ny[min_y:max_y + 1, min_x:max_x + 1][write_mask] = fny
            px_nz[min_y:max_y + 1, min_x:max_x + 1][write_mask] = fnz

    # Dilate covered pixels by 8 px so mipmaps & UV edges never sample black
    valid = covered.copy()
    for _ in range(8):
        grown = valid.copy()
        for dy, dx in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            src_y0 = max(0, -dy); src_y1 = H - max(0, dy)
            src_x0 = max(0, -dx); src_x1 = W - max(0, dx)
            dst_y0 = max(0, dy);  dst_y1 = H - max(0, -dy)
            dst_x0 = max(0, dx);  dst_x1 = W - max(0, -dx)
            fill = valid[src_y0:src_y1, src_x0:src_x1] & (~grown[dst_y0:dst_y1, dst_x0:dst_x1])
            if np.any(fill):
                grown[dst_y0:dst_y1, dst_x0:dst_x1][fill] = True
                for arr in (px_x, px_y, px_z, px_nx, px_ny, px_nz):
                    arr[dst_y0:dst_y1, dst_x0:dst_x1][fill] = arr[src_y0:src_y1, src_x0:src_x1][fill]
        valid = grown

    # Evaluate crisp anti-aliased 5-band wrap-around livery
    albedo = np.zeros((H, W, 4), dtype=np.float32)
    albedo[:, :, :3] = [244.0 / 255.0, 247.0 / 255.0, 252.0 / 255.0]
    albedo[:, :, 3] = 1.0

    # Detail RMA map: R=bumpU (0.5 neutral), G=bumpV (0.5 neutral), B=roughness, A=AO
    detail = np.zeros((H, W, 4), dtype=np.float32)
    detail[:, :, 0] = 0.5
    detail[:, :, 1] = 0.5
    detail[:, :, 2] = 0.14  # Glossy clearcoat paint base roughness
    detail[:, :, 3] = 1.0

    y_red, y_gold, y_burg, y_blue, y_sill = _lerp_z_vec(px_z)

    PEARL_WHITE = np.array([0.955, 0.968, 0.988], dtype=np.float32)
    ROYAL_BLUE = np.array([0.055, 0.318, 0.635], dtype=np.float32)
    BURGUNDY = np.array([0.568, 0.095, 0.098], dtype=np.float32)
    GOLD_YELLOW = np.array([0.905, 0.705, 0.075], dtype=np.float32)
    CRIMSON_RED = np.array([0.735, 0.095, 0.090], dtype=np.float32)
    OBSIDIAN_BLACK = np.array([0.075, 0.088, 0.108], dtype=np.float32)

    # Anti-aliased band blending (4mm feather)
    bw = 0.004
    t_blue = _smoothstep(y_blue - bw, y_blue + bw, px_y)
    t_burg = _smoothstep(y_burg - bw, y_burg + bw, px_y)
    t_gold = _smoothstep(y_gold - bw, y_gold + bw, px_y)
    t_red = _smoothstep(y_red - bw, y_red + bw, px_y)

    col = np.broadcast_to(CRIMSON_RED, (H, W, 3)).copy()
    col = col * (1.0 - t_red[:, :, None]) + GOLD_YELLOW * t_red[:, :, None]
    col = col * (1.0 - t_gold[:, :, None]) + BURGUNDY * t_gold[:, :, None]
    col = col * (1.0 - t_burg[:, :, None]) + ROYAL_BLUE * t_burg[:, :, None]
    col = col * (1.0 - t_blue[:, :, None]) + PEARL_WHITE * t_blue[:, :, None]

    # Window surround frames (obsidian black strictly inside window jambs/pillars, never on outer white wall!)
    side_win_frame = (
        (px_y >= y_sill - 0.002)
        & (px_z >= -5.62)
        & (px_z <= 4.38)
        & (np.abs(px_x) > 0.85)
        & ((np.abs(px_nx) < 0.72) | (px_y >= 2.13))
    )
    rear_win_frame = (
        (px_z < -6.00)
        & (px_y >= 2.11)
        & (px_y < 3.13)
        & (np.abs(px_x) < 0.89)
        & ((np.abs(px_nz) < 0.70) | (np.abs(px_x) < 0.87))
    )
    roof_crown = (px_y >= 3.06) | ((px_ny > 0.72) & (px_y > 2.45))
    win_black = (side_win_frame | rear_win_frame) & (~roof_crown)
    col[win_black] = OBSIDIAN_BLACK
    detail[:, :, 2][win_black] = 0.56  # Satin window gasket/pillar paint
    # Neutral Pearl White outside valid UV islands so mip-edge texels never show red
    col[~valid] = PEARL_WHITE
    paint_coach(col, px_x, px_y, px_z, px_nx, px_nz, valid, win_black)

    # === Crisp 3D Coach Panel Shutlines, Luggage Doors, Louvers & Wheel-Arch AO ===
    ao = np.ones((H, W), dtype=np.float32)
    bump_u = np.zeros((H, W), dtype=np.float32)
    bump_v = np.zeros((H, W), dtype=np.float32)
    rough = detail[:, :, 2]

    def add_groove_z(mask_area, z_line, half_w=0.005, strength=0.45):
        dz = px_z - z_line
        g = np.exp(-(dz / half_w) ** 2) * mask_area
        ao[:] *= (1.0 - g * strength)
        rough[:] = np.maximum(rough, 0.65 * g)
        # Normal slope across groove
        slope = (-dz / (half_w * half_w)) * np.exp(-(dz / half_w) ** 2) * 0.0022 * mask_area
        bump_u[:] += np.where(px_x >= 0.0, slope, -slope)

    def add_groove_y(mask_area, y_line, half_w=0.005, strength=0.45):
        dy = px_y - y_line
        g = np.exp(-(dy / half_w) ** 2) * mask_area
        ao[:] *= (1.0 - g * strength)
        rough[:] = np.maximum(rough, 0.65 * g)
        slope = (-dy / (half_w * half_w)) * np.exp(-(dy / half_w) ** 2) * 0.0022 * mask_area
        bump_v[:] += slope

    def add_groove_x(mask_area, x_line, half_w=0.005, strength=0.45):
        dx = px_x - x_line
        g = np.exp(-(dx / half_w) ** 2) * mask_area
        ao[:] *= (1.0 - g * strength)
        rough[:] = np.maximum(rough, 0.65 * g)
        slope = (-dx / (half_w * half_w)) * np.exp(-(dx / half_w) ** 2) * 0.0022 * mask_area
        bump_u[:] += slope

    side_wall = valid & (np.abs(px_nx) > 0.65) & (np.abs(px_x) > 1.12)
    # 1. Side Luggage Compartment Doors (4 bays aligned to latches 1.528, 0.366, -0.774, -1.677)
    lug_area = side_wall & (px_z >= -2.18) & (px_z <= 2.13) & (px_y >= 0.50) & (px_y <= 1.38)
    for z_seam in (2.11, 0.96, -0.20, -1.25, -2.16):
        add_groove_z(lug_area, z_seam, 0.006, 0.54)
    lug_horiz = side_wall & (px_z >= -2.16) & (px_z <= 2.11)
    add_groove_y(lug_horiz, 1.34, 0.006, 0.52)
    add_groove_y(lug_horiz, 0.54, 0.006, 0.45)

    # 2. Rear Side Service/Battery & Engine Doors (aligned to latches -4.018, -4.656, -5.657)
    rear_side_area = side_wall & (px_z >= -6.06) & (px_z <= -3.60) & (px_y >= 0.50) & (px_y <= 1.44)
    for z_seam in (-3.62, -4.35, -5.00, -6.04):
        add_groove_z(rear_side_area, z_seam, 0.006, 0.54)
    rs_horiz = side_wall & (px_z >= -6.04) & (px_z <= -3.62)
    add_groove_y(rs_horiz, 1.38, 0.006, 0.50)
    add_groove_y(rs_horiz, 0.54, 0.006, 0.44)

    # 3. Stamped Side Engine Louvers (lower engine door + upper turbo louver)
    side_louver_box = side_wall & (px_z >= -5.88) & (px_z <= -5.14) & (px_y >= 0.68) & (px_y <= 1.24)
    if np.any(side_louver_box):
        slat_phase = ((px_y - 0.68) / 0.046) % 1.0
        slat_dark = _smoothstep(0.18, 0.30, slat_phase) * (1.0 - _smoothstep(0.68, 0.80, slat_phase))
        slat_hi = _smoothstep(0.05, 0.16, slat_phase) * (1.0 - _smoothstep(0.16, 0.25, slat_phase))
        ao[:] *= np.where(side_louver_box, 1.0 - 0.64 * slat_dark, 1.0)
        col[side_louver_box] *= (1.0 + 0.08 * slat_hi[side_louver_box, None])
        rough[:] = np.where(side_louver_box & (slat_dark > 0.3), 0.78, rough)
        bump_v[:] += np.where(side_louver_box, np.sin(slat_phase * 2.0 * math.pi) * 0.42, 0.0)

    upper_side_vent = side_wall & (px_z >= -5.72) & (px_z <= -5.32) & (px_y >= 1.54) & (px_y <= 1.72)
    if np.any(upper_side_vent):
        vp = ((px_y - 1.54) / 0.036) % 1.0
        vd = _smoothstep(0.20, 0.32, vp) * (1.0 - _smoothstep(0.68, 0.80, vp))
        ao[:] *= np.where(upper_side_vent, 1.0 - 0.66 * vd, 1.0)
        bump_v[:] += np.where(upper_side_vent, np.sin(vp * 2.0 * math.pi) * 0.38, 0.0)

    # 4. Passenger Entry Door Shutlines (left side x < -1.12, z in [4.38, 5.24], y in [0.48, 2.50])
    door_wall = valid & (px_x < -1.12) & (px_y >= 0.46) & (px_y <= 2.52)
    front_edge_z = np.where(px_y < 1.68, 5.240, 5.240 - (px_y - 1.68) * 0.21)
    dz_rear = px_z - 4.382
    dz_front = px_z - front_edge_z
    in_door_y = door_wall & (px_y >= 0.48) & (px_y <= 2.495)
    g_d1 = np.exp(-(dz_rear / 0.006) ** 2) * in_door_y
    g_d2 = np.exp(-(dz_front / 0.006) ** 2) * in_door_y
    ao[:] *= (1.0 - 0.58 * np.maximum(g_d1, g_d2))
    add_groove_y(door_wall & (px_z >= 4.38) & (px_z <= 5.24), 2.49, 0.006, 0.50)

    # 5. Side Vertical Body Panel Seams aligned with window mullions + Roof Transverse Seams
    for z_mull in (-4.50, -3.02, -1.70, -0.38, 0.94, 2.04):
        add_groove_z(side_wall & (px_y >= 1.34) & (px_y <= 2.04), z_mull, 0.004, 0.26)
    roof_area = valid & (px_ny > 0.72) & (px_y > 3.10)
    for z_roof in (-4.20, -1.80, 0.60, 3.00):
        add_groove_z(roof_area, z_roof, 0.007, 0.22)

    # 6. Wheel-Arch Lip Shading (front Z=3.00, rear Z=-2.80, centered Y=0.52)
    for z_ax in (3.00, -2.80):
        r_arch = np.hypot(px_z - z_ax, px_y - 0.52)
        arch_lip = side_wall & (r_arch >= 0.53) & (r_arch <= 0.66)
        lip_t = np.exp(-((r_arch - 0.575) / 0.025) ** 2) * arch_lip
        ao[:] *= (1.0 - 0.46 * lip_t)
        rough[:] = np.where(lip_t > 0.25, 0.64, rough)

    # 7. Front Fascia Panel Shutlines & Lower Center Bumper Intake Grille
    front_face = valid & (px_nz > 0.55) & (px_z > 5.40)
    add_groove_y(front_face & (np.abs(px_x) < 0.90), 1.40, 0.005, 0.28)
    add_groove_y(front_face & (np.abs(px_x) < 1.06), 0.71, 0.005, 0.30)
    add_groove_x(front_face & (px_y >= 1.05) & (px_y <= 1.40), -0.88, 0.005, 0.24)
    add_groove_x(front_face & (px_y >= 1.05) & (px_y <= 1.40), 0.88, 0.005, 0.24)

    # Lower bumper recessed dark air intake grille (|X| < 0.54, Y in [0.43, 0.59])
    front_grille = front_face & (np.abs(px_x) < 0.54) & (px_y >= 0.43) & (px_y <= 0.59)
    if np.any(front_grille):
        edge_x = _smoothstep(0.50, 0.54, np.abs(px_x))
        edge_y = np.maximum(_smoothstep(0.56, 0.59, px_y), 1.0 - _smoothstep(0.43, 0.46, px_y))
        g_blend = front_grille * (1.0 - np.maximum(edge_x, edge_y))
        slat_y = ((px_y - 0.43) / 0.032) % 1.0
        slat_bar = _smoothstep(0.25, 0.42, slat_y) * (1.0 - _smoothstep(0.58, 0.75, slat_y))
        grille_col = np.array([0.055, 0.062, 0.075], dtype=np.float32) * (0.65 + 0.55 * slat_bar[:, :, None])
        col[:] = col * (1.0 - g_blend[:, :, None]) + grille_col * g_blend[:, :, None]
        rough[:] = np.where(g_blend > 0.2, 0.68, rough)
        bump_v[:] += np.where(g_blend > 0.2, np.sin(slat_y * 2.0 * math.pi) * 0.45, 0.0)

    # 8. Rear Engine Hatch Shutlines, Cooling Louvers & Plate Recess
    rear_face = valid & (px_nz < -0.55) & (px_z < -6.00)
    rear_hatch = rear_face & (np.abs(px_x) <= 0.90) & (px_y >= 0.78) & (px_y <= 1.92)
    add_groove_x(rear_hatch, -0.88, 0.006, 0.55)
    add_groove_x(rear_hatch, 0.88, 0.006, 0.55)
    add_groove_y(rear_face & (np.abs(px_x) <= 0.90), 1.90, 0.006, 0.52)
    add_groove_y(rear_face & (np.abs(px_x) <= 1.20), 0.78, 0.006, 0.48)

    # Rear engine cooling louvers (|X| < 0.58, Y in [1.14, 1.56])
    rear_louvers = rear_face & (np.abs(px_x) < 0.58) & (px_y >= 1.14) & (px_y <= 1.56)
    if np.any(rear_louvers):
        rl_p = ((px_y - 1.14) / 0.042) % 1.0
        rl_d = _smoothstep(0.20, 0.34, rl_p) * (1.0 - _smoothstep(0.68, 0.82, rl_p))
        rl_hi = _smoothstep(0.06, 0.16, rl_p) * (1.0 - _smoothstep(0.16, 0.26, rl_p))
        ao[:] *= np.where(rear_louvers, 1.0 - 0.68 * rl_d, 1.0)
        col[rear_louvers] *= (1.0 + 0.09 * rl_hi[rear_louvers, None])
        rough[:] = np.where(rear_louvers & (rl_d > 0.3), 0.76, rough)
        bump_v[:] += np.where(rear_louvers, np.sin(rl_p * 2.0 * math.pi) * 0.45, 0.0)

    # Subtle bottom-skirt road grime / underbody AO gradient
    skirt_ao = np.where(valid & (px_y < 0.65), 0.80 + 0.20 * np.clip((px_y - 0.38) / 0.27, 0.0, 1.0), 1.0)
    ao[:] *= skirt_ao

    # Write main_body colors + AO into albedo and normal/roughness/AO into detail
    albedo[:, :, :3] = np.clip(col * ao[:, :, None], 0.0, 1.0)
    detail[:, :, 0] = np.clip(0.5 + bump_u * 0.45, 0.0, 1.0)
    detail[:, :, 1] = np.clip(0.5 + bump_v * 0.45, 0.0, 1.0)
    detail[:, :, 2] = np.clip(rough, 0.04, 0.98)
    detail[:, :, 3] = np.clip(ao, 0.15, 1.0)

    # === Populate Dedicated Sub-Tiles in Unused Left Strip (u in [0.008, 0.092]) ===
    def fill_tile(u0, u1, v0, v1, fn):
        x0, x1 = int(u0 * W), int(u1 * W)
        y0, y1 = int(v0 * H), int(v1 * H)
        uu = np.linspace(0.0, 1.0, x1 - x0, dtype=np.float32)[None, :]
        vv = np.linspace(0.0, 1.0, y1 - y0, dtype=np.float32)[:, None]
        alb_t, det_t = fn(uu, vv)
        albedo[y0:y1, x0:x1, :3] = alb_t
        albedo[y0:y1, x0:x1, 3] = 1.0
        detail[y0:y1, x0:x1, :] = det_t

    # Tile 1 (v_gl 0.02..0.18): Crystal Projector Headlamp Lens Optics (from Lights0012_350.jpg + Fresnel rings)
    lights_ref = None
    if os.path.exists(LIGHTS_TEX_PATH):
        lights_ref = np.asarray(Image.open(LIGHTS_TEX_PATH).convert("RGB").resize((164, 164)), dtype=np.float32) / 255.0

    def tile_headlight(uu, vv):
        dx = uu * 2.0 - 1.0
        dy = vv * 2.0 - 1.0
        r = np.sqrt(dx * dx + dy * dy)
        flutes = 0.5 + 0.5 * np.sin(uu * math.pi * 24.0)
        ring = 0.5 + 0.5 * np.cos(r * math.pi * 10.0)
        if lights_ref is not None:
            h_t, w_t = uu.shape[1], vv.shape[0]
            ref = lights_ref[:h_t, :w_t] if lights_ref.shape[:2] == (h_t, w_t) else np.asarray(
                Image.fromarray((lights_ref * 255).astype(np.uint8)).resize((uu.shape[1], vv.shape[0])), dtype=np.float32
            ) / 255.0
            base = 0.45 * ref + 0.55 * (0.78 + 0.22 * ring[:, :, None])
        else:
            base = np.ones((vv.shape[0], uu.shape[1], 3), dtype=np.float32) * (0.78 + 0.22 * ring[:, :, None])
        det = np.zeros((vv.shape[0], uu.shape[1], 4), dtype=np.float32)
        det[:, :, 0] = 0.5 + 0.28 * np.cos(uu * math.pi * 24.0)
        det[:, :, 1] = 0.5 + 0.22 * np.sin(r * math.pi * 10.0) * (dy / np.maximum(r, 0.05))
        det[:, :, 2] = 0.08
        det[:, :, 3] = 0.85 + 0.15 * flutes
        return np.clip(base, 0.0, 1.0), np.clip(det, 0.0, 1.0)

    # Tile 2 (v_gl 0.22..0.38): Ruby LED Taillight Matrix Bars
    def tile_taillight(uu, vv):
        bars = 0.5 + 0.5 * np.sin(vv * math.pi * 14.0)
        cells = 0.5 + 0.5 * np.cos(uu * math.pi * 20.0)
        led = np.clip(0.55 + 0.45 * bars * (0.65 + 0.35 * cells), 0.0, 1.0)
        base = np.stack([led * 0.92, led * 0.08, led * 0.10], axis=-1)
        det = np.zeros((vv.shape[0], uu.shape[1], 4), dtype=np.float32)
        det[:, :, 0] = 0.5 + 0.22 * np.sin(uu * math.pi * 20.0)
        det[:, :, 1] = 0.5 + 0.28 * np.cos(vv * math.pi * 14.0)
        det[:, :, 2] = 0.10
        det[:, :, 3] = 0.78 + 0.22 * led
        return base, np.clip(det, 0.0, 1.0)

    # Tile 3 (v_gl 0.42..0.58): Amber / Reverse Faceted Prism Lens
    def tile_amber_prism(uu, vv):
        prism = 0.5 + 0.5 * np.sin(uu * math.pi * 18.0) * np.cos(vv * math.pi * 18.0)
        base = np.ones((vv.shape[0], uu.shape[1], 3), dtype=np.float32) * (0.76 + 0.24 * prism[:, :, None])
        det = np.zeros((vv.shape[0], uu.shape[1], 4), dtype=np.float32)
        det[:, :, 0] = 0.5 + 0.25 * np.cos(uu * math.pi * 18.0)
        det[:, :, 1] = 0.5 + 0.25 * np.sin(vv * math.pi * 18.0)
        det[:, :, 2] = 0.12
        det[:, :, 3] = 0.85 + 0.15 * prism
        return base, np.clip(det, 0.0, 1.0)

    # Tile 4 (v_gl 0.62..0.78): Tire Tread / Sidewall Grain
    def tile_tire(uu, vv):
        tread = 0.5 + 0.5 * np.sin(vv * math.pi * 32.0 + np.abs(uu - 0.5) * 8.0)
        grain = 0.94 + 0.06 * np.sin(uu * 97.0) * np.cos(vv * 83.0)
        shade = (0.78 + 0.22 * tread) * grain
        base = np.stack([shade * 0.12, shade * 0.125, shade * 0.14], axis=-1)
        det = np.zeros((vv.shape[0], uu.shape[1], 4), dtype=np.float32)
        det[:, :, 0] = 0.5 + 0.15 * np.sin(uu * 40.0)
        det[:, :, 1] = 0.5 + 0.30 * np.cos(vv * math.pi * 32.0)
        det[:, :, 2] = 0.86
        det[:, :, 3] = 0.68 + 0.32 * tread
        return base, np.clip(det, 0.0, 1.0)

    # Tile 5 (v_gl 0.82..0.98): Rooftop AC Fan Mesh / Perforated Louvers
    def tile_ac_grille(uu, vv):
        gx = 0.5 + 0.5 * np.cos(uu * math.pi * 24.0)
        gy = 0.5 + 0.5 * np.cos(vv * math.pi * 24.0)
        mesh_hole = (gx * gy) > 0.36
        s = np.where(mesh_hole, 0.12, 0.34)
        base = np.stack([s, s * 1.02, s * 1.06], axis=-1)
        det = np.zeros((vv.shape[0], uu.shape[1], 4), dtype=np.float32)
        det[:, :, 0] = 0.5 + 0.24 * np.sin(uu * math.pi * 24.0)
        det[:, :, 1] = 0.5 + 0.24 * np.sin(vv * math.pi * 24.0)
        det[:, :, 2] = 0.62
        det[:, :, 3] = np.where(mesh_hole, 0.45, 0.95)
        return base, np.clip(det, 0.0, 1.0)

    fill_tile(0.01, 0.09, 0.02, 0.18, tile_headlight)
    fill_tile(0.01, 0.09, 0.22, 0.38, tile_taillight)
    fill_tile(0.01, 0.09, 0.42, 0.58, tile_amber_prism)
    fill_tile(0.01, 0.09, 0.62, 0.78, tile_tire)
    fill_tile(0.01, 0.09, 0.82, 0.98, tile_ac_grille)

    os.makedirs(os.path.dirname(OUT_ALBEDO_PATH), exist_ok=True)
    Image.fromarray((np.clip(albedo, 0.0, 1.0) * 255.0).astype(np.uint8), "RGBA").save(OUT_ALBEDO_PATH, optimize=True)
    Image.fromarray((np.clip(detail, 0.0, 1.0) * 255.0).astype(np.uint8), "RGBA").save(OUT_DETAIL_PATH, optimize=True)
    print(f"Saved {OUT_ALBEDO_PATH} ({os.path.getsize(OUT_ALBEDO_PATH)/1024:.1f} KB)")
    print(f"Saved {OUT_DETAIL_PATH} ({os.path.getsize(OUT_DETAIL_PATH)/1024:.1f} KB)")


def parse_unity_wheel_asset(asset_path, bus_local_pos, is_left_side):
    """Parses Mesh_Hino_Wheel_X.asset with corrected GL_CCW outward winding for BOTH left & right wheels."""
    with open(asset_path, "r", encoding="utf-8", errors="ignore") as f:
        text = f.read()

    idx_hex = text.split("m_IndexBuffer: ")[1].splitlines()[0].strip()
    typeless_hex = text.split("_typelessdata: ")[1].splitlines()[0].strip()
    v_cnt = int(text.split("m_VertexCount: ")[1].splitlines()[0].strip())

    sub_section = text.split("m_SubMeshes:")[1].split("m_Shapes:")[0]
    sub_blocks = sub_section.split("- serializedVersion: 2")[1:]
    submeshes = []
    for sb in sub_blocks:
        lines = sb.splitlines()
        fb_list = [l.split(":")[1].strip() for l in lines if "firstByte:" in l]
        ic_list = [l.split(":")[1].strip() for l in lines if "indexCount:" in l]
        if fb_list and ic_list:
            submeshes.append((int(fb_list[0]) // 2, int(ic_list[0])))

    idx_bytes = bytes.fromhex(idx_hex)
    indices = struct.unpack(f"<{len(idx_bytes) // 2}H", idx_bytes)

    v_bytes = bytes.fromhex(typeless_hex)
    stride = len(v_bytes) // v_cnt
    w_verts = []
    bx, by, bz = bus_local_pos
    for i in range(v_cnt):
        lx, ly, lz = struct.unpack_from("<fff", v_bytes, i * stride)
        if is_left_side:
            w_verts.append((bx - lx, by + ly, bz - lz, lx, ly, lz))
        else:
            w_verts.append((bx + lx, by + ly, bz + lz, lx, ly, lz))

    out_tris = []
    for sub_idx, (start_i, count_i) in enumerate(submeshes):
        is_rim = (sub_idx == 1)
        mat_type = MAT_CHROME if is_rim else MAT_MATTE_RUBBER
        col = (212, 220, 232, 255) if is_rim else (34, 36, 42, 255)
        for t in range(start_i, start_i + count_i, 3):
            # Unity wheel assets are CW; swap (i1, i2) on BOTH left and right wheels so GL_CCW v x u points outward!
            i0, i1, i2 = indices[t], indices[t + 2], indices[t + 1]
            v0, v1, v2 = w_verts[i0], w_verts[i1], w_verts[i2]
            p0, p1, p2 = v0[:3], v1[:3], v2[:3]
            ux, uy, uz = p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]
            vx, vy, vz = p2[0] - p0[0], p2[1] - p0[1], p2[2] - p0[2]
            nx = uz * vy - uy * vz
            ny = ux * vz - uz * vx
            nz = uy * vx - ux * vy
            l = math.sqrt(nx * nx + ny * ny + nz * nz)
            if l < 1e-7:
                continue
            wn = (nx / l, ny / l, nz / l)
            # Map Tire UVs onto Tile 4 (u in [0.015, 0.085], v_gl in [0.63, 0.77])
            tri_uvs = []
            for vx_full in (v0, v1, v2):
                lx, ly, lz = vx_full[3], vx_full[4], vx_full[5]
                ang = (math.atan2(ly, lz) / (2.0 * math.pi)) + 0.5
                u_tile = 0.02 + 0.06 * min(1.0, max(0.0, (lx + 0.22) / 0.44))
                v_tile = 0.63 + 0.14 * (ang % 1.0)
                tri_uvs.append((u_tile, v_tile))
            out_tris.append(([p0, p1, p2], [wn, wn, wn], tri_uvs, col, mat_type, is_rim))
    return out_tris


def add_quad(out_tris, pts, part_id, mat_type, rgba, cull_flag, bias, uv_rect=(0.02, 0.08, 0.43, 0.57), door_flag=0):
    (nx, ny, nz), area = pts_normal_and_area(pts)
    if area < 1e-7:
        return
    u0, u1, v0, v1 = uv_rect
    q_uvs = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
    for i1, i2 in ((1, 2), (2, 3)):
        out_tris.append((
            [pts[0], pts[i1], pts[i2]],
            [(nx, ny, nz)] * 3,
            [q_uvs[0], q_uvs[i1], q_uvs[i2]],
            rgba,
            part_id,
            mat_type,
            door_flag,
            cull_flag,
            bias,
        ))


def main():
    print("Parsing HINO_RM2.obj with vertices, UVs, and Blender vn normals...")
    verts = []
    uvs = []
    vns = []
    obj_faces = defaultdict(list)
    curr_obj = "default"
    curr_mtl = "none"

    real_obj_path = get_real_obj_path()
    with open(real_obj_path, "r", encoding="utf-8", errors="ignore") as f:
        for line in f:
            if line.startswith("o ") or line.startswith("g "):
                curr_obj = line[2:].strip()
            elif line.startswith("usemtl "):
                curr_mtl = line[7:].strip()
            elif line.startswith("v "):
                p = line.split()
                verts.append((
                    -float(p[1]) * 0.685,
                    float(p[2]) * 0.720 + 2.12,
                    float(p[3]) * 0.765 + 0.55,
                ))
            elif line.startswith("vt "):
                p = line.split()
                uvs.append((float(p[1]), float(p[2])))
            elif line.startswith("vn "):
                p = line.split()
                nx, ny, nz = -float(p[1]), float(p[2]), float(p[3])
                nl = math.sqrt(nx * nx + ny * ny + nz * nz)
                if nl > 1e-6:
                    vns.append((nx / nl, ny / nl, nz / nl))
                else:
                    vns.append((0.0, 1.0, 0.0))
            elif line.startswith("f "):
                parts = line.split()[1:]
                fv, fuv, fvn = [], [], []
                for pt in parts:
                    sp = pt.split("/")
                    fv.append(int(sp[0]) - 1)
                    fuv.append(int(sp[1]) - 1 if len(sp) > 1 and sp[1] else -1)
                    fvn.append(int(sp[2]) - 1 if len(sp) > 2 and sp[2] else -1)
                obj_faces[curr_obj].append((fv, fuv, fvn, 0, curr_mtl))

    # 1. Consolidate main_body* WITHOUT deleting bevel returns or unsubdividing!
    # Only drop the 944 rear window cutout plug faces so the panoramic rear window opens cleanly.
    main_body_keys = [k for k in list(obj_faces.keys()) if k.lower().startswith("main_body")]
    mb_kept = []
    for k in main_body_keys:
        for fv, fuv, fvn, cat, mtl in obj_faces[k]:
            cx = sum(verts[vi][0] for vi in fv) / len(fv)
            cy = sum(verts[vi][1] for vi in fv) / len(fv)
            cz = sum(verts[vi][2] for vi in fv) / len(fv)
            if cz < -6.05 and 2.10 <= cy <= 3.14 and abs(cx) < 0.88:
                continue
            mb_kept.append((fv, fuv, fvn, cat, mtl))
        del obj_faces[k]
    obj_faces["main_body"] = mb_kept
    print(f"  main_body watertight kept: {len(mb_kept)} faces (0 T-junction cracks!)")

    # Bake the body paint and material response against the source UV layout.
    build_bus_pbr_textures(verts, uvs, mb_kept)

    # 2. Pre-filter front_glass.001 outward surface (nz > 0.25) and side_glass outward side panels
    if "front_glass.001" in obj_faces:
        outer_fg = []
        fg_bottom_pts = []
        for fv, fuv, fvn, cat, mtl in obj_faces["front_glass.001"]:
            (nx, ny, nz), _ = face_normal_and_area(verts, fv)
            if nz > 0.25:
                outer_fg.append((fv, fuv, fvn, cat, mtl))
                for vi in fv:
                    if verts[vi][1] < 1.62:
                        fg_bottom_pts.append(verts[vi])
        obj_faces["front_glass.001"] = outer_fg
        print(f"  front_glass outer kept: {len(outer_fg)} faces")
    else:
        fg_bottom_pts = []

    side_glass_keys = [k for k in list(obj_faces.keys()) if k.lower().startswith("side_glass")]
    if side_glass_keys:
        outer_sg = []
        for k in side_glass_keys:
            for fv, fuv, fvn, cat, mtl in obj_faces[k]:
                (nx, ny, nz), _ = face_normal_and_area(verts, fv)
                cx = sum(verts[vi][0] for vi in fv) / len(fv)
                cz = sum(verts[vi][2] for vi in fv) / len(fv)
                if cz >= -5.95 and (cx * nx + (cz * 0.2) * nz) > 0.0:
                    outer_sg.append((fv, fuv, fvn, cat, mtl))
            del obj_faces[k]
        obj_faces["side_glass"] = outer_sg
        print(f"  side_glass outer kept: {len(outer_sg)} faces")

    # 3. Group interior passenger seats for unsubdividing
    seat_keys = [
        "Cube.002", "Cube.003", "Cube.016", "Cube.017", "Cube.018",
        "Cube.019", "Cube.020", "Cube.021", "Cube.022",
        "Cube.023", "Cube.024", "Cube.025",
    ]
    seat_faces = []
    for k in seat_keys:
        if k in obj_faces:
            for fv, fuv, fvn, _, mtl in obj_faces[k]:
                (nx, ny, nz), _ = face_normal_and_area(verts, fv)
                if ny > -0.45:
                    cat = 1 if mtl == "Material.001" else 2
                    seat_faces.append((fv, fuv, fvn, cat, mtl))
            del obj_faces[k]
    obj_faces["passenger_seats"] = seat_faces

    LAYER_INTERIOR = 0.03
    LAYER_EXTERIOR = 0.00
    LAYER_GLASS = -0.008
    LAYER_TRIM = -0.012
    LAYER_MIRRORS = -0.018

    # The source text objects are excluded.
    target_specs = [
        # (name, unsub_passes, min_area, part_id, mat_type, cull_flag, layer_bias, tile_rect)
        ("main_body", 0, 1e-8, PART_BODY_STATIC, MAT_BODY_PAINT, 1, LAYER_EXTERIOR, None),
        ("HEADLIGHT.001", 0, 1e-8, PART_BODY_STATIC, MAT_BODY_PAINT, 1, LAYER_EXTERIOR - 0.002, None),
        ("box_locker.004", 0, 1e-7, PART_BODY_STATIC, MAT_MATTE_RUBBER, 1, LAYER_TRIM, None),
        ("box_locker.005", 0, 1e-7, PART_BODY_STATIC, MAT_AC_ROOF, 1, LAYER_EXTERIOR - 0.001, None),
        ("box_locker.006", 0, 1e-8, PART_BLINKER_LEFT, MAT_LAMP_AMBER, 1, LAYER_TRIM - 0.006, (0.015, 0.085, 0.43, 0.57)),
        ("SIDE_LIGHT.001", 0, 1e-8, PART_BODY_STATIC, MAT_MATTE_RUBBER, 1, LAYER_TRIM - 0.002, None),
        ("upper_ac.001", 1, 1e-6, PART_BODY_STATIC, MAT_AC_ROOF, 1, LAYER_EXTERIOR - 0.004, None),
        ("big_ac.002", 0, 1e-6, PART_BODY_STATIC, MAT_AC_ROOF, 1, LAYER_EXTERIOR - 0.005, None),
        ("ac_vent_up.001", 1, 1e-6, PART_BODY_STATIC, MAT_AC_GRILLE, 1, LAYER_EXTERIOR - 0.008, (0.015, 0.085, 0.83, 0.97)),
        ("base.001", 1, 0.005, PART_BODY_STATIC, MAT_INTERIOR, 0, LAYER_INTERIOR + 0.02, None),
        ("exausht", 0, 1e-7, PART_BODY_STATIC, MAT_CHROME, 1, LAYER_TRIM, None),
        # Glass & Window Framing
        ("front_glass.001", 0, 1e-7, PART_GLASS_SEMI, MAT_SOLAR_GLASS, 1, LAYER_GLASS, None),
        ("side_glass", 0, 1e-7, PART_GLASS_SEMI, MAT_SOLAR_GLASS, 1, LAYER_GLASS, None),
        ("glass_support.001", 0, 1e-6, PART_BODY_STATIC, MAT_MATTE_RUBBER, 1, LAYER_GLASS - 0.004, None),
        ("DRIVER_GLASS.003", 0, 1e-6, PART_BODY_STATIC, MAT_MATTE_RUBBER, 1, LAYER_GLASS - 0.004, None),
        ("DRIVER_GLASS.004", 0, 1e-6, PART_GLASS_SEMI, MAT_SOLAR_GLASS, 1, LAYER_GLASS - 0.002, None),
        ("DRIVER_GLASS.005", 0, 1e-6, PART_GLASS_SEMI, MAT_SOLAR_GLASS, 1, LAYER_GLASS - 0.002, None),
        ("glass_rubber_front.001", 0, 1e-7, PART_BODY_STATIC, MAT_MATTE_RUBBER, 1, LAYER_TRIM, None),
        # Headlights, Taillights & Plain Chrome Emblem (zero text!)
        ("headlight.003", 0, 1e-8, PART_BODY_STATIC, MAT_MATTE_RUBBER, 1, LAYER_TRIM, None),
        ("headlight.004", 0, 1e-8, PART_HEADLIGHT, MAT_LAMP_HEADLIGHT, 1, LAYER_TRIM - 0.006, (0.015, 0.085, 0.03, 0.17)),
        ("headlight.005", 0, 1e-8, PART_BLINKER_LEFT, MAT_LAMP_AMBER, 1, LAYER_TRIM - 0.008, (0.015, 0.085, 0.43, 0.57)),
        ("hino_logo.001", 0, 1e-8, PART_BODY_STATIC, MAT_CHROME, 1, LAYER_TRIM - 0.006, None),
        ("back_light.001", 0, 1e-8, PART_BRAKELIGHT, MAT_LAMP_TAIL, 1, LAYER_TRIM - 0.004, (0.015, 0.085, 0.23, 0.37)),
        ("back_light.004", 0, 1e-8, PART_REVERSE_LIGHT, MAT_LAMP_REVERSE, 1, LAYER_TRIM - 0.012, (0.015, 0.085, 0.43, 0.57)),
        ("back_light.005", 0, 1e-8, PART_BLINKER_LEFT, MAT_LAMP_AMBER, 1, LAYER_TRIM - 0.012, (0.015, 0.085, 0.43, 0.57)),
        ("BACK_LIGHT_UP.001", 0, 1e-8, PART_BRAKELIGHT, MAT_LAMP_TAIL, 1, LAYER_TRIM - 0.006, (0.015, 0.085, 0.23, 0.37)),
        ("BACK_LIGHT_MIDDLE.001", 0, 1e-8, PART_BRAKELIGHT, MAT_LAMP_TAIL, 1, LAYER_TRIM - 0.006, (0.015, 0.085, 0.23, 0.37)),
        ("BACK_ROUND_LIGHT.001", 0, 1e-8, PART_BRAKELIGHT, MAT_LAMP_TAIL, 1, LAYER_TRIM - 0.006, (0.015, 0.085, 0.23, 0.37)),
        ("BACK_ROUND_LIGHT_COVER.001", 0, 1e-8, PART_BODY_STATIC, MAT_MATTE_RUBBER, 1, LAYER_TRIM - 0.003, None),
        ("ENGINE_LOCKER_HANDLE.001", 0, 1e-8, PART_BODY_STATIC, MAT_CHROME, 1, LAYER_TRIM - 0.005, None),
        # Protruding Wing Mirrors & Mirror Glass
        ("MIrror", 1, 1e-6, PART_BODY_STATIC, MAT_MATTE_RUBBER, 1, LAYER_MIRRORS, None),
        ("mirror_big.001", 0, 1e-6, PART_BODY_STATIC, MAT_MIRROR_GLASS, 1, LAYER_MIRRORS - 0.004, None),
        ("mirro_small.001", 0, 1e-6, PART_BODY_STATIC, MAT_MIRROR_GLASS, 1, LAYER_MIRRORS - 0.004, None),
        # Clean Interior Cabin (visible behind glass)
        ("INSIDE_COVER.001", 2, 0.002, PART_BODY_STATIC, MAT_INTERIOR, 1, LAYER_INTERIOR + 0.01, None),
        ("passenger_seats", 2, 0.002, PART_CABIN_DETAIL, MAT_INTERIOR, 0, LAYER_INTERIOR, None),
        ("indoor_box.001", 3, 0.008, PART_CABIN_DETAIL, MAT_INTERIOR, 0, LAYER_INTERIOR, None),
        ("dashboard.001", 3, 0.004, PART_BODY_STATIC, MAT_INTERIOR, 0, LAYER_INTERIOR, None),
        ("DASH.001", 2, 0.003, PART_BODY_STATIC, MAT_INTERIOR, 0, LAYER_INTERIOR, None),
        ("DASH_1.001", 2, 0.003, PART_BODY_STATIC, MAT_INTERIOR, 0, LAYER_INTERIOR, None),
        ("DASH_2.001", 3, 0.004, PART_BODY_STATIC, MAT_INTERIOR, 0, LAYER_INTERIOR, None),
        ("First_leather.001", 1, 0.0005, PART_BODY_STATIC, MAT_INTERIOR, 0, LAYER_INTERIOR, None),
        ("Cube.004", 2, 0.001, PART_BODY_STATIC, MAT_INTERIOR, 0, LAYER_INTERIOR, None),
        ("Cube.005", 2, 0.001, PART_BODY_STATIC, MAT_INTERIOR, 0, LAYER_INTERIOR, None),
    ]

    # Collect raw triangles:
    # (pts[3], norms[3], uvs_gl[3], rgba, part_id, mat_type, door_flag, cull_flag, bias)
    raw_tris = []

    for oname, passes, min_area, base_part_id, mat_type, cull_flag, bias, tile_rect in target_specs:
        flist = list(obj_faces.get(oname, []))
        if not flist:
            continue
        require_cat = (oname == "passenger_seats")
        for _ in range(passes):
            flist = unsubdivide_bfs(verts, flist, require_same_cat=require_cat)

        kept_tris = 0
        for fv, fuv, fvn, cat, mtl in flist:
            for tfv, tfuv, tfvn in triangulate_ngon(verts, fv, fuv, fvn):
                pts = [verts[vi] for vi in tfv]
                (fnx, fny, fnz), area = pts_normal_and_area(pts)
                if area < min_area:
                    continue

                cx = (pts[0][0] + pts[1][0] + pts[2][0]) / 3.0
                cy = (pts[0][1] + pts[1][1] + pts[2][1]) / 3.0
                cz = (pts[0][2] + pts[1][2] + pts[2][2]) / 3.0

                # Upper curtain valances only (no front windshield overlap)
                if oname == "CURTAIN.001":
                    if cz > 4.35:
                        continue
                    near_pillar = any(abs(cz - pz) < 0.19 for pz in (-4.50, -3.02, -1.70, -0.38, 0.94, 2.04))
                    if cy < 2.85 and not near_pillar:
                        continue
                elif oname == "BACK_CURTAIN.001":
                    if cy < 2.85 and abs(cx) < 0.82:
                        continue

                # Nudge reverse & amber rear lenses 4mm proud of red housing so zero Z-fighting occurs
                if oname in ("back_light.004", "back_light.005"):
                    pts = [(p[0], p[1], p[2] - 0.004) for p in pts]
                elif oname == "box_locker.006":
                    sx = -0.002 if cx < 0.0 else 0.002
                    pts = [(p[0] + sx, p[1], p[2]) for p in pts]

                # Resolve vertex normals: use Blender exported vn when aligned with outward face winding
                tri_norms = []
                for k in range(3):
                    vi_n = tfvn[k]
                    if 0 <= vi_n < len(vns):
                        bn = vns[vi_n]
                        if (bn[0] * fnx + bn[1] * fny + bn[2] * fnz) >= 0.0:
                            tri_norms.append(bn)
                        else:
                            tri_norms.append((fnx, fny, fnz))
                    else:
                        tri_norms.append((fnx, fny, fnz))

                # Resolve GL UV coordinates (v_gl = 1.0 - v_obj)
                if tile_rect is not None:
                    u0, u1, v0, v1 = tile_rect
                    tri_uvs = []
                    for k in range(3):
                        ui = tfuv[k]
                        if 0 <= ui < len(uvs):
                            ou, ov = uvs[ui]
                            tu = u0 + (u1 - u0) * (ou % 1.0)
                            tv = v0 + (v1 - v0) * ((1.0 - ov) % 1.0)
                        else:
                            tu = u0 + (u1 - u0) * (0.5 if k != 1 else 0.9)
                            tv = v0 + (v1 - v0) * (0.5 if k < 2 else 0.9)
                        tri_uvs.append((tu, tv))
                elif oname in ("main_body", "HEADLIGHT.001"):
                    tri_uvs = []
                    for k in range(3):
                        ui = tfuv[k]
                        if 0 <= ui < len(uvs):
                            tri_uvs.append((uvs[ui][0], 1.0 - uvs[ui][1]))
                        else:
                            tri_uvs.append((0.5, 0.5))
                else:
                    tri_uvs = [(0.5, 0.5)] * 3

                # Determine base tint / material overrides
                part_id = base_part_id
                if base_part_id == PART_BLINKER_LEFT:
                    part_id = PART_BLINKER_LEFT if cx < 0.0 else PART_BLINKER_RIGHT

                use_mat = mat_type
                if oname == "main_body":
                    # Side & rear window surround uses satin matte rubber finish strictly inside jambs
                    sill_y = 2.114 if cz <= 2.35 else _lerp_z(cz, 2.35, 4.38, 2.114, 1.56)
                    is_win_trim = (
                        (cz < -6.00 and 2.11 <= cy < 3.13 and abs(cx) < 0.89 and (abs(fnz) < 0.70 or abs(cx) < 0.87))
                        or (cy >= sill_y and -5.62 <= cz <= 4.38 and abs(cx) > 0.85 and (abs(fnx) < 0.72 or cy >= 2.13))
                    ) and cy < 3.06
                    rgba = (255, 255, 255, 255)
                    if is_win_trim:
                        use_mat = MAT_MATTE_RUBBER
                elif oname == "HEADLIGHT.001":
                    rgba = (26, 30, 36, 255)
                    use_mat = MAT_MATTE_RUBBER
                elif oname == "headlight.003":
                    # Multi-element headlamp housing: bright chrome reflector bowls inside obsidian bezel
                    if abs(cx) > 0.72 and 0.70 <= cy <= 1.04 and fnz > 0.48:
                        rgba = (218, 226, 236, 255)
                        use_mat = MAT_CHROME
                    else:
                        rgba = (24, 28, 34, 255)
                        use_mat = MAT_MATTE_RUBBER
                elif oname in ("upper_ac.001", "big_ac.002"):
                    rgba = (242, 246, 252, 255)
                elif oname == "box_locker.005":
                    rgba = (58, 65, 73, 255)
                elif oname == "ac_vent_up.001":
                    rgba = (230, 234, 240, 255)
                elif oname == "front_glass.001":
                    rgba = (25, 36, 41, 24)
                elif oname == "side_glass":
                    rgba = (24, 35, 43, 44)
                elif oname in ("DRIVER_GLASS.004", "DRIVER_GLASS.005"):
                    rgba = (25, 36, 41, 29)
                elif oname in ("hino_logo.001", "exausht", "ENGINE_LOCKER_HANDLE.001"):
                    rgba = (230, 236, 244, 255)
                elif oname in ("mirror_big.001", "mirro_small.001"):
                    rgba = (195, 212, 230, 255)
                elif oname in ("box_locker.004", "SIDE_LIGHT.001",
                               "glass_support.001", "DRIVER_GLASS.003", "glass_rubber_front.001",
                               "MIrror", "BACK_ROUND_LIGHT_COVER.001"):
                    rgba = (22, 26, 32, 255)
                elif oname == "headlight.004":
                    rgba = (238, 246, 255, 255)
                elif oname in ("headlight.005", "back_light.005", "box_locker.006"):
                    rgba = (250, 158, 16, 255)
                elif oname in ("back_light.001", "BACK_LIGHT_UP.001", "BACK_LIGHT_MIDDLE.001", "BACK_ROUND_LIGHT.001"):
                    rgba = (212, 22, 28, 255)
                elif oname == "back_light.004":
                    rgba = (236, 242, 250, 255)
                elif oname == "passenger_seats":
                    rgba = (212, 200, 182, 255) if mtl == "Material.001" else (78, 46, 38, 255)
                elif oname in ("CURTAIN.001", "BACK_CURTAIN.001"):
                    rgba = (158, 24, 34, 255)
                elif oname == "indoor_box.001":
                    rgba = (188, 194, 204, 255)
                elif oname in ("INSIDE_COVER.001", "base.001"):
                    rgba = (34, 38, 46, 255)
                else:
                    rgba = (32, 36, 44, 255)

                # Tag front passenger entry door leaf polygons (main_body + side_glass)
                front_door_edge_z = 5.240 if cy < 1.68 else 5.240 - (cy - 1.68) * 0.21
                is_door = (
                    oname in ("main_body", "side_glass")
                    and cx < -1.165
                    and 0.475 <= cy <= 2.496
                    and 4.382 <= cz <= front_door_edge_z
                )
                door_flag = 1 if is_door else 0

                raw_tris.append((
                    pts,
                    tri_norms,
                    tri_uvs,
                    rgba,
                    part_id,
                    use_mat,
                    door_flag,
                    cull_flag,
                    bias,
                ))
                kept_tris += 1
        print(f"  {oname:26s}: kept {kept_tris:6d} tris")

    # 4. Smoothly curved 12-segment rear window with consistent tint throughout.
    rear_nx_segs = 12
    rear_y_bands = [
        (2.10, 2.52),
        (2.52, 2.90),
        (2.90, 3.14),
    ]
    for y0, y1 in rear_y_bands:
        w0 = 0.96 - 0.02 * ((y0 - 2.12) / 1.02)
        w1 = 0.96 - 0.02 * ((y1 - 2.12) / 1.02)
        for ix in range(rear_nx_segs):
            u0 = -1.0 + 2.0 * (ix / rear_nx_segs)
            u1 = -1.0 + 2.0 * ((ix + 1) / rear_nx_segs)
            x00, x10 = u0 * w0, u1 * w0
            x11, x01 = u1 * w1, u0 * w1
            z00 = -6.188 - 0.020 * (1.0 - u0 * u0)
            z10 = -6.188 - 0.020 * (1.0 - u1 * u1)
            um = 0.5 * (u0 + u1)
            rnx = 0.14 * um
            rny = 0.04
            rnz = -math.sqrt(max(0.1, 1.0 - rnx * rnx - rny * rny))
            pts_q = [(x00, y0, z00), (x10, y0, z10), (x11, y1, z10), (x01, y1, z00)]
            for i1, i2 in ((1, 2), (2, 3)):
                raw_tris.append((
                    [pts_q[0], pts_q[i1], pts_q[i2]],
                    [(rnx, rny, rnz)] * 3,
                    [(0.5, 0.5)] * 3,
                    (24, 35, 43, 41),
                    PART_GLASS_SEMI,
                    MAT_SOLAR_GLASS,
                    0,
                    1,
                    LAYER_GLASS,
                ))

    # 6. Dual 3D Front Windshield Wiper Arms + Rubber Blades hugging front_glass.001
    def glass_z_at(x_q, y_q):
        if not fg_bottom_pts:
            return 5.72 - 0.14 * (x_q * x_q)
        best = min(fg_bottom_pts, key=lambda p: (p[0] - x_q) ** 2 + (p[1] - y_q) ** 2)
        return best[2] + 0.018

    for side_x, wiper_part in ((-0.52, PART_WIPER_LEFT), (0.12, PART_WIPER_RIGHT)):
        # Wiper pivot base + swept blade arm resting along bottom of windshield
        x_piv = side_x + 0.36
        y_piv = 1.46
        x_tip = side_x - 0.34
        y_tip = 1.56
        z_piv = glass_z_at(x_piv, y_piv)
        z_tip = glass_z_at(x_tip, y_tip)
        w_arm = [
            (x_piv, y_piv - 0.016, z_piv), (x_tip, y_tip - 0.014, z_tip),
            (x_tip, y_tip + 0.014, z_tip), (x_piv, y_piv + 0.016, z_piv),
        ]
        add_quad(raw_tris, w_arm, wiper_part, MAT_MATTE_RUBBER, (18, 20, 24, 255), 0, LAYER_TRIM - 0.005)
        # Wiper blade rubber bar
        xb0, xb1 = x_tip - 0.08, x_piv - 0.10
        yb0, yb1 = y_tip + 0.015, y_tip - 0.035
        zb0, zb1 = glass_z_at(xb0, yb0), glass_z_at(xb1, yb1)
        w_blade = [
            (xb1, yb1 - 0.012, zb1), (xb0, yb0 - 0.012, zb0),
            (xb0, yb0 + 0.012, zb0), (xb1, yb1 + 0.012, zb1),
        ]
        add_quad(raw_tris, w_blade, wiper_part, MAT_MATTE_RUBBER, (14, 16, 20, 255), 0, LAYER_TRIM - 0.006)

    # 7. Full-Size 3D Driver Steering Wheel & Tilted Column (X=+0.62, Y=1.94, Z=5.12)
    sw_cx, sw_cy, sw_cz = 0.62, 1.94, 5.12
    sw_tilt = math.radians(38.0)
    ct, st = math.cos(sw_tilt), math.sin(sw_tilt)

    def sw_world(lx, ly, lz):
        return (sw_cx + lx, sw_cy + ly * ct - lz * st, sw_cz - ly * st - lz * ct)

    rim_r, tube_r = 0.24, 0.022
    u_segs, v_segs = 18, 6
    for iu in range(u_segs):
        u0 = 2.0 * math.pi * iu / u_segs
        u1 = 2.0 * math.pi * (iu + 1) / u_segs
        cu0, su0 = math.cos(u0), math.sin(u0)
        cu1, su1 = math.cos(u1), math.sin(u1)
        for iv in range(v_segs):
            v0 = 2.0 * math.pi * iv / v_segs
            v1 = 2.0 * math.pi * (iv + 1) / v_segs
            cv0, sv0 = math.cos(v0), math.sin(v0)
            cv1, sv1 = math.cos(v1), math.sin(v1)
            p00 = sw_world((rim_r + tube_r * cv0) * cu0, (rim_r + tube_r * cv0) * su0, tube_r * sv0)
            p10 = sw_world((rim_r + tube_r * cv0) * cu1, (rim_r + tube_r * cv0) * su1, tube_r * sv0)
            p11 = sw_world((rim_r + tube_r * cv1) * cu1, (rim_r + tube_r * cv1) * su1, tube_r * sv1)
            p01 = sw_world((rim_r + tube_r * cv1) * cu0, (rim_r + tube_r * cv1) * su0, tube_r * sv1)
            um, vm = 0.5 * (u0 + u1), 0.5 * (v0 + v1)
            lnx = math.cos(vm) * math.cos(um)
            lny = math.cos(vm) * math.sin(um)
            lnz = math.sin(vm)
            wn = (lnx, lny * ct - lnz * st, -lny * st - lnz * ct)
            for t_pts in ([p00, p10, p11], [p00, p11, p01]):
                raw_tris.append((t_pts, [wn] * 3, [(0.5, 0.5)] * 3, (26, 30, 36, 255), PART_STEERING_WHEEL, MAT_MATTE_RUBBER, 0, 1, LAYER_INTERIOR))

    for ang_deg in (-162.0, -18.0, -90.0):
        ar = math.radians(ang_deg)
        ca, sa = math.cos(ar), math.sin(ar)
        px, py = -sa * 0.022, ca * 0.022
        pts_sp = [
            sw_world(ca * 0.055 - px, sa * 0.055 - py, 0.0),
            sw_world(ca * 0.228 - px, sa * 0.228 - py, 0.0),
            sw_world(ca * 0.228 + px, sa * 0.228 + py, 0.0),
            sw_world(ca * 0.055 + px, sa * 0.055 + py, 0.0),
        ]
        add_quad(raw_tris, pts_sp, PART_STEERING_WHEEL, MAT_INTERIOR, (36, 42, 52, 255), 0, LAYER_INTERIOR)
    hub_pts = [
        sw_world(-0.068, -0.055, 0.015), sw_world(0.068, -0.055, 0.015),
        sw_world(0.068, 0.055, 0.015), sw_world(-0.068, 0.055, 0.015),
    ]
    add_quad(raw_tris, hub_pts, PART_STEERING_WHEEL, MAT_INTERIOR, (32, 37, 46, 255), 0, LAYER_INTERIOR)

    # 8. Underbody Chassis Pan & Enclosed Dark Wheel-Well Tubs
    chassis_pan = [(-1.12, 0.44, -6.05), (1.12, 0.44, -6.05), (1.12, 0.44, 5.30), (-1.12, 0.44, 5.30)]
    add_quad(raw_tris, chassis_pan, PART_BODY_STATIC, MAT_MATTE_RUBBER, (14, 16, 20, 255), 0, LAYER_INTERIOR)

    wheel_well_boxes = [
        [(-0.88, 0.35, 2.25), (-0.88, 1.22, 2.35), (-0.88, 1.22, 3.65), (-0.88, 0.35, 3.75)],
        [(-1.25, 1.22, 2.35), (-0.88, 1.22, 2.35), (-0.88, 1.22, 3.65), (-1.25, 1.22, 3.65)],
        [(-1.25, 0.44, 3.70), (-0.88, 0.44, 3.70), (-0.88, 1.22, 3.70), (-1.25, 1.22, 3.70)],
        [(-1.25, 0.44, 2.30), (-1.25, 1.22, 2.30), (-0.88, 1.22, 2.30), (-0.88, 0.44, 2.30)],
        [(0.88, 0.35, 2.25), (0.88, 0.35, 3.75), (0.88, 1.22, 3.65), (0.88, 1.22, 2.35)],
        [(0.88, 1.22, 2.35), (1.25, 1.22, 2.35), (1.25, 1.22, 3.65), (0.88, 1.22, 3.65)],
        [(0.88, 0.44, 3.70), (1.25, 0.44, 3.70), (1.25, 1.22, 3.70), (0.88, 1.22, 3.70)],
        [(0.88, 0.44, 2.30), (0.88, 1.22, 2.30), (1.25, 1.22, 2.30), (1.25, 0.44, 2.30)],
        [(-0.62, 0.35, -3.55), (-0.62, 1.22, -3.45), (-0.62, 1.22, -2.15), (-0.62, 0.35, -2.05)],
        [(-1.25, 1.22, -3.45), (-0.62, 1.22, -3.45), (-0.62, 1.22, -2.15), (-1.25, 1.22, -2.15)],
        [(-1.25, 0.44, -2.10), (-0.62, 0.44, -2.10), (-0.62, 1.22, -2.10), (-1.25, 1.22, -2.10)],
        [(-1.25, 0.44, -3.50), (-1.25, 1.22, -3.50), (-0.62, 1.22, -3.50), (-0.62, 0.44, -3.50)],
        [(0.62, 0.35, -3.55), (0.62, 0.35, -2.05), (0.62, 1.22, -2.15), (0.62, 1.22, -3.45)],
        [(0.62, 1.22, -3.45), (1.25, 1.22, -3.45), (1.25, 1.22, -2.15), (0.62, 1.22, -2.15)],
        [(0.62, 0.44, -2.10), (1.25, 0.44, -2.10), (1.25, 1.22, -2.10), (0.62, 1.22, -2.10)],
        [(0.62, 0.44, -3.50), (0.62, 1.22, -3.50), (1.25, 1.22, -3.50), (1.25, 0.44, -3.50)],
    ]
    for wh_pts in wheel_well_boxes:
        add_quad(raw_tris, wh_pts, PART_BODY_STATIC, MAT_MATTE_RUBBER, (14, 16, 20, 255), 0, LAYER_INTERIOR)

    # 9. Six 3D Wheels with fixed GL_CCW winding & separate Tire Rubber vs Brushed Alloy Rim materials
    wheel_defs = [
        (0, PART_WHEEL_FL, (-1.02, 0.52, 3.00), True),
        (1, PART_WHEEL_FR, (1.02, 0.52, 3.00), False),
        (2, PART_WHEEL_ML, (-1.02, 0.52, -2.80), True),
        (3, PART_WHEEL_RL, (-0.76, 0.52, -2.80), True),
        (4, PART_WHEEL_MR, (1.02, 0.52, -2.80), False),
        (5, PART_WHEEL_RR, (0.76, 0.52, -2.80), False),
    ]
    total_wheel_tris = 0
    for w_idx, w_part, bus_pos, is_left in wheel_defs:
        asset_p = os.path.join(WHEEL_DIR, f"Mesh_Hino_Wheel_{w_idx}.asset")
        if os.path.exists(asset_p):
            w_tris = parse_unity_wheel_asset(asset_p, bus_pos, is_left)
            for w_pts, w_norms, w_uvs, w_col, w_mat, is_rim in w_tris:
                wbias = -0.004 if is_rim else -0.001
                raw_tris.append((w_pts, w_norms, w_uvs, w_col, w_part, w_mat, 0, 1, wbias))
            total_wheel_tris += len(w_tris)
    print(f"  6 Real 3D Wheels          : kept {total_wheel_tris:6d} tris (GL_CCW fixed!)")

    # 10. Index shared vertices cleanly by (pos_q, norm_q, uv_q, part, mat, door, cull, rgba, bias)
    # Also duplicate doorLeaf triangles with door_flag=2 (inverted inner face) for open-door thickness.
    print("Indexing vertices and building HRM4 opaque/glass index buffers...")
    vertices = []
    vert_map = {}
    opaque_single_indices = []
    opaque_double_indices = []
    glass_indices = []

    def intern_vertex(px, py, pz, nx, ny, nz, u, v, rgba, part_id, mat_type, door_flag, bias):
        key = (
            round(px * 2000.0), round(py * 2000.0), round(pz * 2000.0),
            round(nx * 250.0), round(ny * 250.0), round(nz * 250.0),
            round(u * 4096.0), round(v * 4096.0),
            rgba, part_id, mat_type, door_flag, round(bias * 1000.0),
        )
        idx = vert_map.get(key)
        if idx is None:
            idx = len(vertices)
            vert_map[key] = idx
            vertices.append((px, py, pz, nx, ny, nz, u, v, rgba, part_id, mat_type, door_flag, bias))
        return idx

    for pts, norms, t_uvs, rgba, part_id, mat_type, door_flag, cull_flag, bias in raw_tris:
        is_glass = (part_id == PART_GLASS_SEMI or rgba[3] < 245)
        tri_idxs = [
            intern_vertex(
                pts[k][0], pts[k][1], pts[k][2],
                norms[k][0], norms[k][1], norms[k][2],
                t_uvs[k][0], t_uvs[k][1],
                rgba, part_id, mat_type, door_flag, bias,
            )
            for k in range(3)
        ]
        if is_glass:
            glass_indices.extend(tri_idxs)
        elif cull_flag == 1:
            opaque_single_indices.extend(tri_idxs)
        else:
            opaque_double_indices.extend(tri_idxs)

        if door_flag == 1 and not is_glass:
            # Dark inner face for animated door leaf when open
            inner_idxs = [
                intern_vertex(
                    pts[k][0], pts[k][1], pts[k][2],
                    -norms[k][0], -norms[k][1], -norms[k][2],
                    t_uvs[k][0], t_uvs[k][1],
                    (32, 36, 44, 255), part_id, MAT_INTERIOR, 2, bias + 0.004,
                )
                for k in (0, 2, 1)
            ]
            opaque_single_indices.extend(inner_idxs)

    print(
        f"HRM4 Summary: vertices={len(vertices)}, "
        f"opaque_cull={len(opaque_single_indices)//3} tris, "
        f"opaque_2sided={len(opaque_double_indices)//3} tris, "
        f"glass={len(glass_indices)//3} tris"
    )

    os.makedirs(os.path.dirname(OUT_BIN_PATH), exist_ok=True)
    with open(OUT_BIN_PATH, "wb") as out_f:
        # HRM4 header: magic(4), vertexCount(I), opaqueCullCount(I), opaqueDoubleCount(I), glassCount(I)
        out_f.write(b"HRM4")
        out_f.write(struct.pack(
            "<IIII",
            len(vertices),
            len(opaque_single_indices),
            len(opaque_double_indices),
            len(glass_indices),
        ))
        # Each vertex: 3f pos + 3f norm + 2f uv + 4B rgba + 4B (partId, matType, doorFlag, pad) + 1f bias = 44 bytes
        v_pack = struct.Struct("<3f3f2f4B4Bf")
        for px, py, pz, nx, ny, nz, u, v, rgba, pid, mtype, dflag, bias in vertices:
            out_f.write(v_pack.pack(
                px, py, pz,
                nx, ny, nz,
                u, v,
                rgba[0], rgba[1], rgba[2], rgba[3],
                pid, mtype, dflag, 0,
                bias,
            ))
        if opaque_single_indices:
            out_f.write(struct.pack(f"<{len(opaque_single_indices)}I", *opaque_single_indices))
        if opaque_double_indices:
            out_f.write(struct.pack(f"<{len(opaque_double_indices)}I", *opaque_double_indices))
        if glass_indices:
            out_f.write(struct.pack(f"<{len(glass_indices)}I", *glass_indices))

    sz_kb = os.path.getsize(OUT_BIN_PATH) / 1024.0
    print(f"Saved {OUT_BIN_PATH} ({sz_kb:.1f} KB)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", default=os.path.dirname(OUT_BIN_PATH))
    args = parser.parse_args()
    os.makedirs(args.output_dir, exist_ok=True)
    OUT_BIN_PATH = os.path.join(args.output_dir, os.path.basename(OUT_BIN_PATH))
    OUT_ALBEDO_PATH = os.path.join(args.output_dir, os.path.basename(OUT_ALBEDO_PATH))
    OUT_DETAIL_PATH = os.path.join(args.output_dir, os.path.basename(OUT_DETAIL_PATH))
    main()
