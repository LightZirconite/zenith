"""Conservative association of the official road points with the OSM ways of the tiles.
Pass 1 sees all competing roads. Pass 2 needs only the matching node or road edge.
"""
import math
from collections import defaultdict

SIGN_M = 12
CROSSING_M = 8
RAIL_M = 15
KNOWN_M = 40  # leave room for two tracks and for a sign beside the road
GRID = 500  # cells of roughly 150 by 220 metres in mainland France


def cells(a, b, margin=0):
    """Cells of a bounding box, padded in metres (rounded out even in northern France)."""
    lat, lon = margin / 110_000, margin / 69_000
    for i in range(math.floor((min(a[0], b[0]) - lat) * GRID), math.floor((max(a[0], b[0]) + lat) * GRID) + 1):
        for j in range(math.floor((min(a[1], b[1]) - lon) * GRID), math.floor((max(a[1], b[1]) + lon) * GRID) + 1):
            yield i, j


def metres(a, b):
    return math.hypot((b[0] - a[0]) * 111_000, (b[1] - a[1]) * 111_000 * math.cos(math.radians(a[0])))


def distance_to_edge(p, a, b):
    scale = math.cos(math.radians(p[0]))
    x, y = (b[1] - a[1]) * scale, b[0] - a[0]
    px, py = (p[1] - a[1]) * scale, p[0] - a[0]
    t = min(1, max(0, (px * x + py * y) / (x * x + y * y))) if x or y else 0
    return 111_000 * math.hypot(px - t * x, py - t * y)


def intersection(a, b, c, d):
    x, y = b[0] - a[0], b[1] - a[1]
    u, v = d[0] - c[0], d[1] - c[1]
    det = x * v - y * u
    if not det:
        return None
    t = ((c[0] - a[0]) * v - (c[1] - a[1]) * u) / det
    s = ((c[0] - a[0]) * y - (c[1] - a[1]) * x) / det
    if 0 <= t <= 1 and 0 <= s <= 1:
        return round(a[0] + t * x, 6), round(a[1] + t * y, 6)
    return None


class RoadPoints:
    def __init__(self, sources, mapped):
        # Discard known crossings and duplicate SNCF locations before matching.
        occupied = defaultdict(list)
        for pos in mapped:
            occupied[next(cells(pos, pos))].append(pos)
        self.grid = defaultdict(list)
        self.rails = defaultdict(set)
        self.roads = {}
        for crossing, name in [(True, "crossings"), (False, "signs")]:
            for lat, lon in sources.get(name, {}).get("rows", []):
                pos = (lat, lon)
                if crossing:
                    if any(metres(pos, p) <= KNOWN_M for k in cells(pos, pos, KNOWN_M) for p in occupied.get(k, ())):
                        continue
                    occupied[next(cells(pos, pos))].append(pos)
                for k in cells(pos, pos, RAIL_M):
                    self.grid[k].append((pos, crossing))

    def way(self, way_id, coords, rail=False, eligible=True):
        """Keep a point only when one road is close enough, including competition from
        ineligible roads. A bridge, tunnel or ramp can veto a match but never create one."""
        for index, (a, b) in enumerate(zip(coords, coords[1:])):
            for key in cells(a, b):
                for site in self.grid.get(key, ()):
                    p, crossing = site
                    if rail and not crossing:
                        continue
                    distance = distance_to_edge(p, a, b)
                    if rail:
                        if distance <= RAIL_M:
                            self.rails[p].add((a, b))
                        continue
                    if distance > (CROSSING_M if crossing else SIGN_M):
                        continue
                    if site not in self.roads:
                        self.roads[site] = (way_id, {})
                    road = self.roads[site]
                    if not eligible or road is None or road[0] != way_id:
                        self.roads[site] = None
                        continue
                    # Several short edges of one street are common at protected crossings.
                    # The nearest edge to the inventory point need not be the one on the rails.
                    road[1][index] = distance, a, b

    def matches(self):
        signs, crossings = defaultdict(set), defaultdict(list)
        for (p, crossing), match in self.roads.items():
            if match is None:
                continue
            way, edges = match
            if crossing:
                # Two tracks can cross the same road. Keep just the nearest actual intersection.
                nearest = None
                for edge, (_, a, b) in edges.items():
                    for c, d in self.rails.get(p, ()):
                        at = intersection(a, b, c, d)
                        if at is not None:
                            candidate = metres(p, at), edge, at
                            if nearest is None or candidate < nearest:
                                nearest = candidate
                if nearest and nearest[0] <= RAIL_M:
                    crossings[way].append(nearest[1:])
            elif max(edges) - min(edges) + 1 == len(edges):
                # One continuous stretch, even if densely drawn. A way that loops
                # back to the sign later is ambiguous.
                edge = min(edges, key=lambda i: edges[i][0])
                _, a, b = edges[edge]
                da, db = metres(p, a), metres(p, b)
                if min(da, db) <= SIGN_M:
                    signs[way].add(edge + (db < da))
        return signs, crossings
