"""Clip the same dated southern zone and use the same DEM as the Munnar bake."""
from geo import RAW as raw, ROOT
import hashlib, json, osmium

raw.mkdir(parents=True, exist_ok=True)
manifests = ROOT / "data/manifests/kerala"
sources = json.loads((manifests / "munnar_sources.json").read_text())
inputs = {k: v for k, v in sources.items() if k == "south.osm.pbf" or "N10_00_E076" in k}
for name, source in inputs.items():
    with (raw.parent / "munnar" / name).open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != source["sha256"]:
            raise ValueError(f"Snapshot mismatch for {name}")
(manifests / "palakkad_sources.json").write_text(json.dumps(inputs, indent=2) + "\n")

def inside(p):
    return p.valid() and 76.21 < p.lon < 76.72 and 10.55 < p.lat < 10.85


ways = set()
with (raw / "clip.jsonl").open("w", encoding="utf8") as out:

    def save(*fields):
        print(json.dumps(fields, ensure_ascii=False), file=out)

    source = osmium.FileProcessor(raw.parent / "munnar" / "south.osm.pbf").with_locations(
        "sparse_file_array"
    )
    for obj in source.with_filter(
        osmium.filter.KeyFilter(
            "highway",
            "waterway",
            "amenity",
            "railway", "natural",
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
                or "railway" in obj.tags or obj.tags.get("highway") == "bus_stop"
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
