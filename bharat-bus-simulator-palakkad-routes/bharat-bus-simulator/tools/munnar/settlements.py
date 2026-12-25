"""Compose scenic streets from the existing Kerala kits along the compressed road alignment."""

import json
import math
import numpy as np
from scipy.spatial import cKDTree
from scipy.interpolate import LinearNDInterpolator
from geo import assets


def build_sites(xy, y, real, chain, mesh, h, water, quad):
    terrain = LinearNDInterpolator(mesh, h)
    road = cKDTree(xy)
    taken = []
    buildings = []
    rng = np.random.default_rng(50219)
    # Conservative half widths/depths including eaves, steps and the verandah.
    special = {
        "mall": (16, 11),
        "cinema_theatre": (11, 14),
        "food_court": (12, 9),
        "lookout": (9, 7),
        "tea_house": (10, 8),
    }
    homes = [
        "homestead_v0",
        "homestead_v1",
        "homestead_v2",
        "homestead_v3",
        "gulf_house_v0",
        "gulf_house_v1",
    ]
    shops = [
        "shop_bakery_2f",
        "shop_spices_2f",
        "shop_pharmacy_2f",
        "shop_arcade_3f",
        "shop_textiles_4f",
        "shop_hotel_3f",
        "shop_teashop_2f",
        "shop_old_grocery_1f",
        "shop_gulf_arcade_3f",
        "shop_supermarket_3f",
        "shop_old_tea_1f",
        "shop_books_3f",
    ]
    gates = np.concatenate(
        [
            np.array(r["xyz"])[:, ::2]
            for r in json.loads(
                (assets / "thrissur_osm_roads.json").read_text(encoding="utf8")
            )["ghatRoads"]
            if "TERMINAL" in r["id"]
        ]
    )
    access = cKDTree(gates)
    bounds = [
        t["apronBounds"]
        for t in json.loads((assets / "terminals.json").read_text(encoding="utf8"))[
            "terminals"
        ][-2:]
    ]

    def place(model, center, outward, district):
        hw, hd = special.get(model, (8, 9))
        across = np.array([outward[1], -outward[0]])
        # Separating axes of the oriented plots. Keep service alleys between shops.
        for other, axis, normal, w, d in taken:
            delta = other - center
            if delta @ delta > 2100:
                continue
            if all(
                abs(delta @ a)
                < hw * abs(across @ a)
                + hd * abs(outward @ a)
                + w * abs(axis @ a)
                + d * abs(normal @ a)
                + 1.2
                for a in (across, outward, axis, normal)
            ):
                return False
        sample = np.array(
            [
                center + u * hw * across + v * hd * outward
                for u in (-1, -0.5, 0, 0.5, 1)
                for v in (-1, -0.5, 0, 0.5, 1)
            ]
        )
        for b in bounds:
            if np.any(
                (sample[:, 0] > b["minX"] - 6)
                & (sample[:, 0] < b["maxX"] + 6)
                & (sample[:, 1] > b["minZ"] - 6)
                & (sample[:, 1] < b["maxZ"] + 6)
            ):
                return False
        dist, idx = road.query(sample)
        if (dist < np.where(real[idx] < 12300, 28, 13)).any() or access.query(sample)[
            0
        ].min() < 12:
            return False
        ids = mesh.find_simplex(sample)
        if water[mesh.simplices[ids[ids >= 0]]].any():
            return False
        heights = np.maximum(-0.12, np.nan_to_num(terrain(sample), nan=-0.12))
        if np.ptp(heights) > 1.6:
            return False
        base = heights.max() + 0.035
        if abs(base - y[idx[12]]) > 1.8:
            return False
        yaw = math.atan2(-outward[0], outward[1])
        buildings.append((district, "bldg_" + model, *center, base, yaw))
        taken.append((center, across, outward, hw, hd))
        # Level stone footing intersecting the sampled slope along the entire plot.
        top = [np.array([x, base, z]) for x, z in sample[[0, 4, 24, 20]]]
        quad(*top, 0x796F5B)
        for a, b in zip(top, top[1:] + top[:1]):
            step = [0, base - heights.min() + 0.7, 0]
            quad(a, b, b - step, a - step, 0x564A3A)
        return True

    def beside(i, side, model, district):
        tangent = xy[i + 2] - xy[i - 2]
        normal = side * np.array([tangent[1], -tangent[0]]) / np.linalg.norm(tangent)
        offset = (32 if real[i] < 12300 else 15) + special.get(model, (8, 9))[1]
        return place(model, xy[i] + normal * offset, normal, district)

    # Anchor the primary town facades opposite the bus gates, facing the carriageway.
    for name, origin, normal in [
        ("angamaly", [3593.83, -7412.19], [-1.0, 0.0]),
        ("munnar", xy[-1] + [74, 0], [0.0, -1.0]),
    ]:
        along = np.array([normal[1], -normal[0]])
        offset = 34 if name == "angamaly" else 18
        for shift, model in [(-33, "mall"), (0, "food_court"), (31, "cinema_theatre")]:
            hd = special[model][1]
            if not place(
                model,
                origin + shift * along + np.array(normal) * (offset + hd),
                np.array(normal),
                name,
            ):
                raise ValueError(f"No valid {model} plot in {name}")
    for name, lo, hi in [
        ("angamaly", 1690, 3000),
        ("munnar", chain[-1] - 710, chain[-1] - 4),
        ("kothamangalam", 9550, 10040),
        ("adimali", 26900, 27320),
    ]:
        for s in np.arange(lo, hi, 19):
            for side in (-1, 1):
                beside(np.searchsorted(chain, s), side, rng.choice(shops), name)
    # The stands also need street frontage behind the concourse and on the flanks.
    for district, b in zip(("angamaly", "munnar"), bounds):
        mid = np.array([(b["minX"] + b["maxX"]) / 2, (b["minZ"] + b["maxZ"]) / 2])
        for normal in (
            np.array([1.0, 0.0]),
            np.array([0.0, 1.0]),
            np.array([-1.0, 0.0]),
            np.array([0.0, -1.0]),
        ):
            side = np.array([normal[1], -normal[0]])
            width = np.array([b["maxX"] - b["minX"], b["maxZ"] - b["minZ"]])
            for j in range(-2, 3):
                place(
                    rng.choice(shops),
                    mid + normal * (abs(normal) @ width / 2 + 19) + side * j * 19,
                    normal,
                    district,
                )
    for target, model in [
        (110000, "lookout"),
        (120000, "tea_house"),
        (125000, "lookout"),
    ]:
        candidates = np.argsort(abs(real - target))[:800]
        if not any(
            beside(i, side, model, "visitor") for i in candidates for side in (1, -1)
        ):
            raise ValueError(f"No valid {model} site near {target}")
    for s in np.arange(3050, chain[-1] - 730, 66):
        i = np.searchsorted(chain, s)
        if 65000 < real[i] < 94500 or any(
            abs(real[i] - k) < 420 for k in (26920, 68710, 97440)
        ):
            continue
        if real[i] > 101000 and rng.random() < 0.62:
            continue
        model = rng.choice(homes if rng.random() < 0.82 else shops)
        beside(i, rng.choice([-1, 1]), model, "village")
    with (assets / "ghat_sites.csv").open("w", encoding="utf8", newline="") as out:
        for area, model, x, z, base, yaw in buildings:
            out.write(f"{area},{model},{x:.3f},{z:.3f},{base:.3f},{yaw:.7f}\n")
    return taken
