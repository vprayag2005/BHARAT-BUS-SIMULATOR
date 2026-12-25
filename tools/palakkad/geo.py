"""Shared geographic projection and DEM sampling helpers for the Palakkad corridor."""

from pathlib import Path
import numpy as np
import rasterio
from pyproj import Transformer

ROOT = Path(__file__).resolve().parents[2]
RAW = ROOT / "data" / "raw" / "palakkad"
ASSETS = ROOT / "app" / "src" / "main" / "assets"
REPORTS = ROOT / "docs" / "reports" / "palakkad"

# EPSG:4326 (WGS84 lon/lat) -> EPSG:32643 (UTM Zone 43N, metres: +X East, +Y North)
PROJECT = Transformer.from_crs("EPSG:4326", "EPSG:32643", always_xy=True)
INVERSE = Transformer.from_crs("EPSG:32643", "EPSG:4326", always_xy=True)

# Existing Thrissur-Shoranur reference anchors in game world (+X East, +Z North)
SHORANUR_ANCHOR_XZ = np.array([100.0, 3375.0], dtype=np.float64)
SHORANUR_ANCHOR_Y = 0.06
WADAKKANCHERY_BRANCH_Z = 2240.0  # Clear of ROB (1520..1840) and Fuel Station (2110)

CORRIDOR_SCALE = 0.20


def chain(pts: np.ndarray) -> np.ndarray:
    if len(pts) <= 1:
        return np.zeros(len(pts), dtype=np.float64)
    return np.r_[0.0, np.cumsum(np.linalg.norm(np.diff(pts, axis=0), axis=1))]


def sample_polyline(pts: np.ndarray, dists: np.ndarray, target_dists: np.ndarray) -> np.ndarray:
    cols = [np.interp(target_dists, dists, pts[:, c]) for c in range(pts.shape[1])]
    return np.stack(cols, axis=1)


def sample_dem_utm(utm_xy: np.ndarray) -> np.ndarray:
    """Sample Copernicus 30m DEM (metres ASL) at EPSG:32643 coordinates."""
    lon, lat = INVERSE.transform(utm_xy[:, 0], utm_xy[:, 1])
    dem_path = RAW.parent / "munnar" / "Copernicus_DSM_COG_10_N10_00_E076_00_DEM.tif"
    with rasterio.open(dem_path) as src:
        vals = np.array([v[0] for v in src.sample(zip(lon, lat))], dtype=np.float64)
    # Replace any nodata with nearest valid value
    bad = ~np.isfinite(vals) | (vals < -100.0)
    if np.any(bad):
        good_idx = np.flatnonzero(~bad)
        vals[bad] = np.interp(np.flatnonzero(bad), good_idx, vals[good_idx])
    return vals
