"""Sample the rendered GHT1 ground under the final baked BBSK road frames."""

import struct
from pathlib import Path

import numpy as np
from matplotlib.tri import LinearTriInterpolator, Triangulation

assets = Path("app/src/main/assets")
with (assets / "ghat_relief.bin").open("rb") as stream:
    header, trees, count = struct.unpack("<4sII", stream.read(12))
    assert header == b"GHT1"
    stream.seek(12 * trees, 1)
    triangles = np.fromfile(stream, dtype=[("v", "<f4", (3, 3)), ("col", "<i4")])
    assert len(triangles) == count

# Exclude the separate raised tea hedges, rock ledges and cascade sheets.
ground = np.isin(triangles["col"], [0x496C60, 0x657442, 0x445535, 0x585944])
vertices, ids = np.unique(triangles["v"][ground].reshape(-1, 3), axis=0, return_inverse=True)
mesh = Triangulation(vertices[:, 0], vertices[:, 2], ids.reshape(-1, 3))
height = LinearTriInterpolator(mesh, vertices[:, 1])


def read(stream, fmt):
    return struct.unpack(fmt, stream.read(struct.calcsize(fmt)))[0]


def string(stream):
    return stream.read(read(stream, "<H")).decode()


checked = 0
with (assets / "baked/baked_road_network.bbsk").open("rb") as stream:
    assert stream.read(4) == b"BBSK" and read(stream, "<I") == 23
    stream.seek(48)
    for _ in range(read(stream, "<I")):
        name = string(stream)
        string(stream)
        string(stream)
        stream.seek(struct.calcsize("<fiBfii"), 1)
        string(stream)
        for _ in range(read(stream, "<I")):
            string(stream)
        stream.seek(12 * read(stream, "<I"), 1)
        frames = np.fromfile(stream, dtype=[("f", "<f4", 12), ("flags", "u1"), ("clearance", "<f4")],
                             count=read(stream, "<I"))["f"].astype(float)
        if not name.startswith("ROAD_GHAT_"):
            continue
        f = np.vstack([frames, (frames[1:] + frames[:-1]) * 0.5])
        offsets = f[:, 10, None] * np.linspace(-1, 1, 11)
        points = f[:, None, :3] + f[:, None, 6:9] * offsets[:, :, None]
        # Legacy terrain is flat here. The JVM suite checks that assumption separately.
        y = height(points[:, :, 0], points[:, :, 2]).filled(-0.12)
        gap = points[:, :, 1] - np.maximum(y, -0.12)
        print(name, gap.size, "samples, minimum clearance", round(gap.min(), 3), "m")
        assert gap.min() > 0, points[np.unravel_index(gap.argmin(), gap.shape)]
        checked += 1
assert checked == 7
