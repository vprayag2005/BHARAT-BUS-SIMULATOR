"""Shared double precision conversions and surface samples."""

from pathlib import Path
import numpy as np
from pyproj import Transformer
from scipy.ndimage import map_coordinates
import rasterio

raw = Path("data/raw/munnar")
assets = Path("app/src/main/assets")
project = Transformer.from_crs(4326, 32643, always_xy=True)
unproject = Transformer.from_crs(32643, 4326, always_xy=True)


def dem(xy):
    x, y = unproject.transform(*xy.T)
    h = np.full(len(x), np.nan)
    for file in sorted(raw.glob("*.tif")):
        with rasterio.open(file) as src:
            b = src.bounds
            mask = (x >= b.left) & (x < b.right) & (y >= b.bottom) & (y < b.top)
            if not mask.any():
                continue
            col, row = (~src.transform) * (x[mask], y[mask])
            h[mask] = map_coordinates(
                src.read(1), [row - 0.5, col - 0.5], order=1, mode="nearest"
            )
    assert np.isfinite(h).all()
    return h


def sample(p, dist, target):
    return np.stack([np.interp(target, dist, c) for c in p.T], axis=1)
