"""Resolve service spine and audit the independently routed reverse journey."""

import json, math
from pathlib import Path
import networkx as nx

raw = Path("data/raw/munnar")
points = {}
ways = {}
restrictions = []
graph = nx.DiGraph()
cost = dict(trunk=1, primary=1.03, secondary=1.1, tertiary=1.35, unclassified=2.5)
for line in (raw / "clip.jsonl").open(encoding="utf8"):
    k, i, t, p = json.loads(line)
    if k == "r":
        restrictions.append((i, t, p))
    if k != "w":
        continue
    kind = t.get("highway", "").removesuffix("_link")
    if t.get("ref") == "SH44":
        continue
    if kind not in cost or any(
        t.get(a) in ("no", "private")
        for a in ("access", "vehicle", "motor_vehicle", "bus")
    ):
        continue
    if kind == "unclassified" and not (
        76.36 < p[0][1] < 76.55 and 10.10 < p[0][2] < 10.24
    ):
        continue
    ways[i] = t
    one = t.get("oneway", "yes" if t.get("junction") == "roundabout" else "no")
    for n, x, y in p:
        points[n] = (x, y)
    for (a, x, y), (b, u, v) in zip(p, p[1:]):
        w = math.hypot((x - u) * 109600, (y - v) * 110600) * cost[kind]
        if one != "-1":
            graph.add_edge(a, b, weight=w, way=i)
        if one not in ("yes", "true", "1"):
            graph.add_edge(b, a, weight=w, way=i)


def nearest(x, y):
    return min(points, key=lambda i: (points[i][0] - x) ** 2 + (points[i][1] - y) ** 2)


anchors = [
    (76.3406752, 10.2872339),
    (76.38655, 10.19585),
    (76.5049011, 10.1813834),
    (76.59279, 10.07659),
    (76.7742, 10.05394),
    (76.82987, 10.05412),
    (76.83954, 10.04657),
    (76.95546, 10.01443),
    (77.06008, 10.08631),
]


def route(nodes):
    result = [nodes[0]]
    for a, b in zip(nodes, nodes[1:]):
        result.extend(nx.shortest_path(graph, a, b, weight="weight")[1:])
    return result


if __name__ == "__main__":
    ids = [nearest(*p) for p in anchors]
    print([(n, points[n]) for n in ids])
    for label, nodes in [("out", ids), ("back", ids[:0:-1] + [2453277234])]:
        path = route(nodes)
        edges = [graph[a][b]["way"] for a, b in zip(path, path[1:])]
        selected = set(edges)
        print(label, len(path))
        last = None
        for a, w in zip(path, edges):
            t = ways[w]
            name = t.get("ref"), t.get("name")
            if name != last or t.get("bridge"):
                print(w, points[a], name, t.get("bridge", ""))
            last = name
        (raw / (label + ".json")).write_text(
            json.dumps(
                dict(
                    path=[(n, *points[n]) for n in path],
                    edges=edges,
                    ways={w: ways[w] for w in sorted(selected)},
                    restrictions=[
                        r
                        for r in restrictions
                        if any(m[1] in selected for m in r[2] if m[2] == "w")
                    ],
                )
            )
        )
