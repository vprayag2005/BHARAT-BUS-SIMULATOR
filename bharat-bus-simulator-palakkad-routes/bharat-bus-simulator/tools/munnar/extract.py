"""Run from repository root. Download dated Geofabrik extract and GLO-30 tiles, then clip ways."""

from pathlib import Path
import hashlib, json, osmium, urllib.request

raw = Path("data/raw/munnar")
raw.mkdir(parents=True, exist_ok=True)
inputs = {
    "south.osm.pbf": "https://download.geofabrik.de/asia/india/southern-zone/southern-zone-261222.osm.pbf"
}
for lat in (9, 10):
    for lon in (76, 77):
        tile = f"Copernicus_DSM_COG_10_N{lat:02}_00_E{lon:03}_00_DEM"
        inputs[tile + ".tif"] = (
            f"https://copernicus-dem-30m.s3.amazonaws.com/{tile}/{tile}.tif"
        )
manifest = {}
for file, url in inputs.items():
    path = raw / file
    if not path.exists():
        urllib.request.urlretrieve(url, path)
    with path.open("rb") as stream:
        manifest[file] = dict(
            url=url, sha256=hashlib.file_digest(stream, "sha256").hexdigest()
        )
Path("data/manifests/kerala/munnar_sources.json").write_text(
    json.dumps(manifest, indent=2) + "\n"
)


def inside(p):
    return p.valid() and 76.34 < p.lon < 77.10 and 9.98 < p.lat < 10.31


ways = set()
with (raw / "clip.jsonl").open("w", encoding="utf8") as out:

    def save(*fields):
        print(json.dumps(fields, ensure_ascii=False), file=out)

    source = osmium.FileProcessor(raw / "south.osm.pbf").with_locations(
        "sparse_file_array"
    )
    for obj in source.with_filter(
        osmium.filter.KeyFilter(
            "highway",
            "waterway",
            "amenity",
            "tourism",
            "place",
            "restriction",
            "crop",
            "public_transport",
        )
    ):
        if obj.is_node():
            if inside(obj.location) and (
                "place" in obj.tags
                or obj.tags.get("amenity") == "bus_station"
                or obj.tags.get("waterway") == "waterfall"
                or "tourism" in obj.tags
            ):
                save("n", obj.id, dict(obj.tags), [obj.lon, obj.lat])
        elif obj.is_way():
            if not obj.nodes or not inside(obj.nodes[0].location):
                continue
            if obj.tags.get("highway") in (
                "path",
                "steps",
                "footway",
                "track",
                "cycleway",
            ):
                continue
            ways.add(obj.id)
            save(
                "w",
                obj.id,
                dict(obj.tags),
                [(p.ref, p.lon, p.lat) for p in obj.nodes if p.location.valid()],
            )
        elif any(m.ref in ways for m in obj.members if m.type == "w"):
            save(
                "r",
                obj.id,
                dict(obj.tags),
                [(m.role, m.ref, m.type) for m in obj.members],
            )
