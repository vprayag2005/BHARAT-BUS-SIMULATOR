"""Paint the coach in metre-space while baking the body UV atlas."""

import numpy as np
from PIL import Image, ImageDraw


def smoothstep(low, high, values):
    t = np.clip((values - low) / (high - low), 0, 1)
    return t * t * (3 - 2 * t)


def paint_coach(col, x, y, z, nx, nz, covered, gasket):
    # The lower ribbons follow continuous coach coordinates through the end caps.
    pearl = np.array([0.942, 0.949, 0.958], dtype=np.float32)
    t = np.clip((z + 6.25) / 12.1, 0, 1)
    crown = 0.12 * np.cos(t * 3 * np.pi + 0.5)
    sweep = 0.90 + 0.53 * (1 - t) ** 2 + crown
    front = (nz > 0.48) & (z > 5.38)
    rear = (nz < -0.48) & (z < -5.96)
    sweep += np.where(front, 0.11 * (1 - np.abs(x)), 0)
    sweep -= np.where(rear, 0.20 * (1 - x * x), 0)
    facet = np.clip(np.abs(nx) + np.abs(nz), 0, 1)
    wall = covered & ~gasket & (facet > 0.48) & (y < 2.22)
    col[:] = pearl

    def pigment(center, width, shade, highlight):
        falloff = np.abs(y - center)
        coverage = wall * (1 - smoothstep(width - 0.009, width + 0.009, falloff))
        gloss = np.clip((y - center + width) / (2 * width), 0, 1)
        ink = np.asarray(shade) + gloss[..., None] * np.asarray(highlight)
        col[:] += coverage[..., None] * (ink - col)

    pigment(sweep - 0.26, 0.29, [0.035, 0.096, 0.250], [0.045, 0.160, 0.240])
    pigment(sweep + 0.032, 0.115 + 0.065 * t, [0.405, 0.046, 0.075], [0.350, 0.103, 0.105])
    pigment(sweep + 0.172 + 0.065 * t, 0.022, [0.70, 0.43, 0.085], [0.23, 0.27, 0.10])
    pigment(sweep - 0.128 - 0.048 * t, 0.011, [0.72, 0.42, 0.096], [0.19, 0.25, 0.08])
    # Neutral road film and very light vertical rain tracks over lower paint.
    streak = (0.6 + 0.4 * np.sin(z * 116 + x * 39)) * (0.6 + 0.4 * np.sin(z * 29 - x * 71))
    dust = wall * (1 - smoothstep(0.37, 0.81, y)) * (0.08 + 0.048 * streak)
    col[:] += dust[..., None] * (np.array([0.41, 0.37, 0.32]) - col)
    col[gasket] = [0.075, 0.088, 0.108]

    def apply(horizontal, domain, bounds, image):
        left, right, bottom, top = bounds
        mask = domain & (horizontal >= left) & (horizontal <= right) & (y >= bottom) & (y <= top)
        pixels = np.asarray(image, dtype=np.float32) / 255
        u = np.clip((horizontal[mask] - left) / (right - left) * (image.width - 1), 0, image.width - 1)
        v = np.clip((top - y[mask]) / (top - bottom) * (image.height - 1), 0, image.height - 1)
        ix = np.round(u).astype(np.int32)
        iy = np.round(v).astype(np.int32)
        col[mask] = pixels[iy, ix, :3]

    # Every plate texel is opaque and includes the stamped frame.
    plate = Image.new("RGB", (550, 112), (233, 181, 60))
    draw = ImageDraw.Draw(plate)
    draw.rounded_rectangle((4, 4, 545, 107), radius=11, outline=(32, 29, 22), width=5)
    for bolt in (23, 527):
        draw.ellipse((bolt - 4, 52, bolt + 4, 60), fill=(101, 92, 69))
    apply(-x, covered & front, (-0.28, 0.28, 0.627, 0.741), plate)
    apply(x, covered & rear, (-0.28, 0.28, 0.568, 0.682), plate)

    tape = covered & rear & (np.abs(x) > 0.35) & (np.abs(x) < 0.90) & (y > 0.583) & (y < 0.644)
    bands = (np.abs(x) + 0.8 * y) % 0.11
    col[tape & (bands < 0.054)] = [0.86, 0.065, 0.095]
    col[tape & (bands >= 0.054)] = [0.94, 0.76, 0.29]
