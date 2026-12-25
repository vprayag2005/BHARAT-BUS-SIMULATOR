from pathlib import Path

asset = Path('app/src/main/assets/thrissur_osm_roads.json')
content = asset.read_text(encoding='utf8')
marker = ',\n  "localRoads":'
assert marker in content
asset.write_text(content.split(marker)[0].rstrip() + '\n}\n', encoding='utf8')
raw = Path('data/raw/palakkad_local')
for name in ('main.json', 'main_reverse.json', 'branch.json', 'branch_reverse.json',
             'kuthanur.json', 'kuthanur_reverse.json', 'locations.json'):
    (raw / name).unlink(missing_ok=True)
if raw.exists() and not any(raw.iterdir()):
    raw.rmdir()
