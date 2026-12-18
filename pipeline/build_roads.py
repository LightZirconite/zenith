#!/usr/bin/env python3
"""Builds speed-limit road tiles from an OSM extract.

Each drivable OSM way is split at junction nodes into segments carrying their speed limit
(explicit tag, French implicit value, or inferred from the road class). Segments are written
to 0.5° tiles: roads_<i>_<j>.json.gz with i = floor(lat * 2), j = floor(lon * 2). A segment
crossing a tile edge is written to every tile it touches (same id), so tiles stand alone.

Roads with no limit at all get 50 deep inside a built-up area (the road's cell and the 8 around
it built up), and no limit elsewhere. Measured on France (13/11/2026) against the tagged roads:
guessing 50 built-up / 80 outside everywhere was right only 60 % of the time; even restricted to
communal roads far from any built-up area, 80 was wrong 4 times in 10 (villages without mapped
landuse, departmental roads back at 90), and 50 on a trunk road in town was nearly always wrong.
Built-up areas come from landuse polygons and from blocks of residential streets, on a ~110 m
grid; small isolated patches are dropped. Such roads are cut where the default changes.

Dangers of the road on the road's own nodes are written to each tile's "hazards" list as
[kind, segment id, lat, lon, direction]: kind 0 level crossing (railway=level_crossing), 1
dangerous bend (French signs A1a–A1d, hazard=curve…), 2 children (signs A13a/A13b,
hazard=children / school_zone); direction 0 both ways, 1 only travelling along the segment, 2
only against it (direction=forward/backward on the node). Signs beside the road (not one of its
nodes) are not used: which road and which way they face is unknown. Each danger is written once
per road a driver can come from (see SegmentBuilder.hazard_rows): the app announces every row.

Where such a road carries a town sign on one of its nodes (traffic_sign=city_limit, FR:EB10,
FR:EB20), a change between built-up and not found within SIGN_SNAP_M of it is moved onto the
sign: the 50 then starts and ends where the real sign stands, not on the ~110 m grid.

Each run checks that rule against the roads whose limit is tagged (two-way roads of the same
classes), by road class ("--check" prints only that, without writing tiles).

With "--patrols patrols.json.gz" (build_patrols.py: where and when the private radar cars keep
driving), the segments that run on the cars' measurement points are written to each tile's
"patrols" list as [segment id, slots]: bit b (0 to 7) of slots for the 3-hour block b of the day,
bit 8 + d for the week day d (Monday first), Paris time.

Usage: build_roads.py <extract.osm.pbf> <out_dir> [--check] [--patrols <patrols.json.gz>]
"""
import gzip
import json
import math
import os
import re
import sys
from collections import deque

import osmium
import osmium.index

TILE_PER_DEG = 2
CLASSES = [
    "motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential",
    "living_street", "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link",
]
CLASS_INDEX = {c: i for i, c in enumerate(CLASSES)}
IMPLICIT = {
    "FR:URBAN": 50, "FR:RURAL": 80, "FR:MOTORWAY": 130, "FR:MOTORROAD": 110, "FR:LIVING_STREET": 20, "FR:WALK": 6,
}
# FR:zone30, FR:zone50… (maxspeed:type, zone:traffic) and FR:30 (zone:maxspeed), in any case.
IMPLICIT_NUMBER = re.compile(r"FR:(?:zone)?(\d+)", re.IGNORECASE)
SRC_EXPLICIT, SRC_IMPLICIT, SRC_INFERRED, SRC_AREA = 0, 1, 2, 3

# Built-up areas (see module doc).
BUILTUP_LANDUSE = {"residential", "retail", "commercial"}
AREA_CLASSES = {"primary", "secondary", "tertiary", "unclassified"}
CELL_LAT, CELL_LON = 1 / 1000, 1 / 700  # ~110 m both ways across France
MIN_PATCH_CELLS = 4  # ~5 ha
STREET_CELLS = 4  # a 3 × 3 block with residential streets in this many cells is built up
URBAN_RING = 1  # cells around the road that must all be built up for 50
MIN_RUN_M = 100  # shorter in/out runs inside a way are noise along a boundary
SIGN_SNAP_M = 200  # a built-up edge this close to a town sign on the road moves onto it
URBAN_KMH = 50
ROW = 1_000_000  # cell key = row * ROW + column

# Dangers of the road (module doc); indices match core HazardKind.
HAZARD_LEVEL_CROSSING, HAZARD_CURVE, HAZARD_CHILDREN = 0, 1, 2
HAZARD_NAMES = ["passages à niveau", "virages dangereux", "enfants"]
CURVE_HAZARDS = {"curve", "curves", "dangerous_curve", "dangerous_curves", "turn", "turns", "bend", "bends", "sharp_curve"}
CHILDREN_HAZARDS = {"children", "school_zone", "school"}
CURVE_SIGN = re.compile(r"(^|[;,\s])FR:A1[a-d]\b")
CHILDREN_SIGN = re.compile(r"(^|[;,\s])FR:A13[ab]?\b")
HAZARD_MERGE_M = 30  # same danger along a way closer than this: one (two tracks of a level crossing)


CITY_SIGN = re.compile(r"(^|[;,\s])(city_limit|FR:EB10|FR:EB20)\b")


def is_town_sign(tags):
    return tags.get("traffic_sign") == "city_limit" or bool(CITY_SIGN.search(tags.get("traffic_sign", "")))


def metres(a, b):
    return math.dist((a[0] * 111_000, a[1] * 78_000), (b[0] * 111_000, b[1] * 78_000))


def snap_to_signs(flags, coords, signs):
    """Moves each change of [flags] lying within SIGN_SNAP_M (along the way) of a town sign at
    node index in [signs] onto that sign; returns the new flags."""
    if not signs:
        return flags
    out = list(flags)
    along = [0.0]
    for k in range(1, len(coords)):
        along.append(along[-1] + metres(coords[k - 1], coords[k]))
    changes = [k for k in range(1, len(out)) if out[k] != out[k - 1]]
    for f in changes:
        sign = min(signs, key=lambda c: abs(along[c] - along[f]))
        if abs(along[sign] - along[f]) > SIGN_SNAP_M or sign == f:
            continue
        if sign < f:
            out[sign:f] = [out[f]] * (f - sign)
        else:
            out[f:sign] = [out[f - 1]] * (sign - f)
    return out


def hazard_of(tags):
    """Kind of danger a node of the road carries, or None (module doc)."""
    if tags.get("railway") == "level_crossing":
        return HAZARD_LEVEL_CROSSING
    hazard = tags.get("hazard", "")
    sign = tags.get("traffic_sign", "")
    if hazard in CURVE_HAZARDS or CURVE_SIGN.search(sign):
        return HAZARD_CURVE
    if hazard in CHILDREN_HAZARDS or CHILDREN_SIGN.search(sign):
        return HAZARD_CHILDREN
    return None


def hazard_direction(tags):
    """1 along the OSM way, 2 against it, 0 both or unknown."""
    d = tags.get("direction") or tags.get("traffic_sign:direction") or ""
    return {"forward": 1, "backward": 2}.get(d, 0)


def parse_speed(value):
    """Returns (kmh, source) for a maxspeed-like value, or (None, None)."""
    if not value:
        return None, None
    value = value.strip()
    if value.upper() in IMPLICIT:
        return IMPLICIT[value.upper()], SRC_IMPLICIT
    m = IMPLICIT_NUMBER.fullmatch(value)
    src = SRC_IMPLICIT
    if not m:
        m = re.fullmatch(r"(\d+)(?: ?km/h)?", value)
        src = SRC_EXPLICIT
    # Typos (1, 3, 320…) are no limit at all rather than a wrong one.
    if m and 5 <= int(m.group(1)) <= 130:
        return int(m.group(1)), src
    return None, None


def limits(tags, highway):
    """Returns (forward, backward, source) speed limits for a way."""
    fwd, src = parse_speed(tags.get("maxspeed"))
    bwd = fwd
    f2, s2 = parse_speed(tags.get("maxspeed:forward"))
    b2, s3 = parse_speed(tags.get("maxspeed:backward"))
    if f2:
        fwd, src = f2, s2
    if b2:
        bwd, src = b2, src or s3
    if fwd is None and bwd is None:
        for key in ("maxspeed:type", "source:maxspeed", "zone:maxspeed", "zone:traffic"):
            v, _ = parse_speed(tags.get(key))
            if v:
                return v, v, SRC_IMPLICIT
        inferred = {"motorway": 130, "residential": 50, "living_street": 20}.get(highway)
        if highway == "trunk" and tags.get("oneway") == "yes":
            inferred = 110
        if inferred:
            return inferred, inferred, SRC_INFERRED
        return None, None, None
    # A limit tagged for one direction only says nothing about the other one.
    return fwd, bwd, src


def left_out(tags):
    """A drivable way written to no tile."""
    return tags.get("area") == "yes" or tags.get("access") in ("no", "private")


def oneway_of(tags, highway):
    v = tags.get("oneway")
    if v in ("yes", "true", "1"):
        return 1
    if v == "-1":
        return -1
    if v == "no":
        return 0
    return 1 if highway in ("motorway", "motorway_link") or tags.get("junction") == "roundabout" else 0


def cell_key(lat, lon):
    return math.floor(lat / CELL_LAT) * ROW + math.floor(lon / CELL_LON)


def fill(rings, cells):
    """Adds the cells whose centre lies inside [rings] (even-odd rule: inner rings are holes)."""
    edges = [(a, b) for ring in rings for a, b in zip(ring, ring[1:] + ring[:1]) if a[0] != b[0]]
    if not edges:
        return
    lats = [p[0] for ring in rings for p in ring]
    for i in range(math.floor(min(lats) / CELL_LAT), math.floor(max(lats) / CELL_LAT) + 1):
        y = (i + 0.5) * CELL_LAT
        xs = sorted(a[1] + (y - a[0]) * (b[1] - a[1]) / (b[0] - a[0]) for a, b in edges if (a[0] <= y) != (b[0] <= y))
        for x0, x1 in zip(xs[0::2], xs[1::2]):
            for j in range(math.ceil(x0 / CELL_LON - 0.5), math.floor(x1 / CELL_LON - 0.5) + 1):
                cells.add(i * ROW + j)


def street_blocks(streets, min_cells):
    """Cells whose 3 × 3 block holds residential streets in at least [min_cells] cells: a street grid."""
    out = set()
    for k in streets:
        for c in (k + di * ROW + dj for di in (-1, 0, 1) for dj in (-1, 0, 1)):
            if c in out:
                continue
            if sum((c + di * ROW + dj) in streets for di in (-1, 0, 1) for dj in (-1, 0, 1)) >= min_cells:
                out.add(c)
    return out


def drop_small_patches(cells, min_cells):
    """Removes the 4-connected groups of fewer than [min_cells] cells."""
    seen = set()
    for start in list(cells):
        if start in seen:
            continue
        group, queue = [start], deque([start])
        seen.add(start)
        while queue:
            k = queue.popleft()
            for n in (k + 1, k - 1, k + ROW, k - ROW):
                if n in cells and n not in seen:
                    seen.add(n)
                    group.append(n)
                    queue.append(n)
        if len(group) < min_cells:
            cells.difference_update(group)


def smooth(flags, coords):
    """A run shorter than MIN_RUN_M between two runs of one same other state takes that state."""
    runs, start = [], 0
    for k in range(1, len(flags) + 1):
        if k == len(flags) or flags[k] != flags[start]:
            runs.append((start, k))
            start = k
    out = list(flags)
    for a, b in runs[1:-1]:
        length = sum(math.dist((coords[k][0] * 111_000, coords[k][1] * 78_000), (coords[k + 1][0] * 111_000, coords[k + 1][1] * 78_000))
                     for k in range(max(a - 1, 0), b))
        before, after = flags[a - 1], flags[b] if b < len(flags) else None
        if length < MIN_RUN_M and before == after:
            out[a:b] = [before] * (b - a)
    return out


class Place:
    """Default limit of the place, only where it is clear (see the module doc); None elsewhere."""

    def __init__(self, cells):
        self.cells = cells

    def default(self, lat, lon):
        k = cell_key(lat, lon)
        r = URBAN_RING
        return URBAN_KMH if all(k + di * ROW + dj in self.cells for di in range(-r, r + 1) for dj in range(-r, r + 1)) else None

    def along(self, coords):
        return smooth([self.default(lat, lon) for lat, lon in coords], coords)


class LimitCheck:
    """The default of the place against tagged limits: for each two-way road of AREA_CLASSES with
    one tagged limit, the default is worked out along it as for an untagged road."""

    def __init__(self, place):
        self.place = place
        self.length = {}  # (class, guess, tagged) -> m

    def add(self, highway, limit, coords):
        guesses = self.place.along(coords)
        for k, ((a, b), (c, d)) in enumerate(zip(coords, coords[1:])):
            key = (highway, guesses[k], limit)
            self.length[key] = self.length.get(key, 0) + math.dist((a * 111_000, b * 78_000), (c * 111_000, d * 78_000))

    def report(self):
        print("Contrôle de la limite par défaut du lieu (routes à double sens dont la limite est connue) :")
        for highway in sorted({h for h, _, _ in self.length}, key=CLASSES.index):
            rows = {(g, t): v for (h, g, t), v in self.length.items() if h == highway}
            total = sum(rows.values()) or 1
            guessed = sum(v for (g, _), v in rows.items() if g is not None)
            right = sum(v for (g, t), v in rows.items() if g is not None and g == t)
            print(f"  {highway:13} {total / 1000:9,.0f} km  limite devinée {guessed / total:6.1%}  "
                  f"juste {right / (guessed or 1):6.1%}  "
                  + "  ".join(f"{g}→vrai {t} {v / (guessed or 1):5.1%}" for (g, t), v in sorted(rows.items(), key=str)
                              if g is not None and g != t and v / (guessed or 1) >= 0.01))


class JunctionCounter(osmium.SimpleHandler):
    """Pass 1: finds nodes used more than once by drivable ways, and the built-up areas."""

    def __init__(self, hazards=None):
        super().__init__()
        self.seen = osmium.index.IdSet()
        self.junction = osmium.index.IdSet()
        self.cells = set()
        # Cells crossed by residential streets: a built-up area where no landuse is mapped.
        self.streets = set()
        # Hazard node -> arms: road edges leaving it, over the ways written to the tiles.
        self.hazards = hazards or {}
        self.arms = {}

    def area(self, a):
        if a.tags.get("landuse") not in BUILTUP_LANDUSE:
            return
        try:
            rings = []
            for outer in a.outer_rings():
                rings.append([(n.lat, n.lon) for n in outer])
                rings.extend([(n.lat, n.lon) for n in inner] for inner in a.inner_rings(outer))
        except osmium.InvalidLocationError:
            return
        fill(rings, self.cells)

    def way(self, w):
        if w.tags.get("highway") not in CLASS_INDEX:
            return
        refs = [n.ref for n in w.nodes]
        if w.tags.get("highway") in ("residential", "living_street"):
            for n in w.nodes:
                if n.location.valid():
                    self.streets.add(cell_key(n.location.lat, n.location.lon))
        for k, ref in enumerate(refs):
            if ref in self.seen or (0 < k < len(refs) - 1 and refs.count(ref) > 1):
                self.junction.set(ref)
            self.seen.set(ref)
        self.junction.set(refs[0])
        self.junction.set(refs[-1])
        if self.hazards and not left_out(w.tags):
            for k, ref in enumerate(refs):
                if ref in self.hazards:
                    self.arms[ref] = self.arms.get(ref, 0) + (k > 0) + (k < len(refs) - 1)


class HazardNodes(osmium.SimpleHandler):
    """Nodes carrying a danger of the road (read through a tag filter: a fast extra pass)."""

    def __init__(self):
        super().__init__()
        self.kinds = {}
        self.town_signs = set()

    def node(self, n):
        kind = hazard_of(n.tags)
        if kind is not None:
            self.kinds[n.id] = (kind, hazard_direction(n.tags))
        if is_town_sign(n.tags):
            self.town_signs.add(n.id)


class TileWriter:
    def __init__(self, out_dir):
        self.out_dir = out_dir
        self.files = {}
        self.hazards = {}
        self.patrols = {}
        self.count = 0

    def write(self, segment, coords):
        lats = coords[0::2]
        lons = coords[1::2]
        keys = {
            (i, j)
            for i in range(math.floor(min(lats) * TILE_PER_DEG), math.floor(max(lats) * TILE_PER_DEG) + 1)
            for j in range(math.floor(min(lons) * TILE_PER_DEG), math.floor(max(lons) * TILE_PER_DEG) + 1)
        }
        self.last_keys = keys
        line = json.dumps(segment, separators=(",", ":"), ensure_ascii=False)
        for key in keys:
            f = self.files.get(key)
            if f is None:
                f = gzip.open(os.path.join(self.out_dir, f"roads_{key[0]}_{key[1]}.json.gz"), "wt", encoding="utf-8")
                f.write('{"v":1,"segments":[\n')
                self.files[key] = f
                f.first = True
            if not f.first:
                f.write(",\n")
            f.first = False
            f.write(line)
        self.count += 1

    def hazard(self, row):
        """A hazard of the segment just written, in every tile that segment went to."""
        for key in self.last_keys:
            self.hazards.setdefault(key, []).append(row)

    def patrol(self, row):
        """The radar cars' slots of the segment just written, in every tile that segment went to."""
        for key in self.last_keys:
            self.patrols.setdefault(key, []).append(row)

    def close(self):
        for key, f in self.files.items():
            f.write("\n]")
            for name, lists in (("hazards", self.hazards), ("patrols", self.patrols)):
                rows = lists.get(key)
                if rows:
                    f.write(f',"{name}":[\n' + ",\n".join(json.dumps(r, separators=(",", ":")) for r in rows) + "\n]")
            f.write("}\n")
            f.close()


class SegmentBuilder(osmium.SimpleHandler):
    """Pass 2: splits ways at junctions (and built-up edges) and writes segments to tiles."""

    def __init__(self, junction, place, writer, check=None, hazards=None, town_signs=None, arms=None, patrols=None):
        super().__init__()
        self.patrols = patrols  # build_patrols.PatrolGrid, or None
        self.patrol_segments = 0
        self.patrol_m = 0.0
        self.hazards = hazards or {}
        self.arms = arms or {}
        self.handled = set()  # hazard nodes met on a way already written
        self.town_signs = town_signs or set()
        self.snapped = 0
        self.hazard_counts = [0] * len(HAZARD_NAMES)
        self.junction = junction
        self.place = place
        self.writer = writer
        self.check = check
        self.area_segments = 0

    def hazard_rows(self, nodes, reversed_way):
        """Node index -> (kind, direction) of the hazards this way writes.

        The app announces every row, so one danger must not give two rows on the road a driver
        follows. Along the way, a hazard of the same kind and direction within HAZARD_MERGE_M of the
        previous one (two tracks of a level crossing, signs repeated) is the same danger: only the
        first a driver meets is written (way order, against it for a hazard facing backward). A node
        with at most two arms is a plain continuation of a road split there: whoever comes, the path
        runs through the way that already holds it, so it is written once; with three arms or more
        (a junction), each road a driver can come from gets its own row.
        """
        if not any(ref in self.hazards for ref, _ in nodes):
            return {}
        found, along, seen = [], 0.0, set()
        for k, (ref, loc) in enumerate(nodes):
            if k:
                along += metres((nodes[k - 1][1].lat, nodes[k - 1][1].lon), (loc.lat, loc.lon))
            hazard = self.hazards.get(ref)
            if hazard is None or ref in seen:  # a closed way ends on its first node
                continue
            seen.add(ref)
            kind, direction = hazard
            if reversed_way and direction:
                direction = 3 - direction
            found.append((k, along, ref, kind, direction))
        rows = {}
        for group in ([f for f in found if f[4] != 2], [f for f in reversed(found) if f[4] == 2]):
            previous = {}
            for k, at, ref, kind, direction in group:
                before = previous.get((kind, direction))
                previous[(kind, direction)] = at
                if before is not None and abs(at - before) <= HAZARD_MERGE_M:
                    continue
                if ref in self.handled and self.arms.get(ref, 0) <= 2:
                    continue
                rows[k] = (kind, direction)
        self.handled.update(f[2] for f in found)
        return rows

    def way(self, w):
        highway = w.tags.get("highway")
        if highway not in CLASS_INDEX:
            return
        tags = {t.k: t.v for t in w.tags}
        if left_out(tags):
            return
        nodes = [(n.ref, n.location) for n in w.nodes if n.location.valid()]
        if len(nodes) < 2:
            return
        fwd, bwd, src = limits(tags, highway)
        oneway = oneway_of(tags, highway)
        if self.check is not None and src == SRC_EXPLICIT and fwd == bwd and oneway == 0 and highway in AREA_CLASSES:
            self.check.add(highway, fwd, [(loc.lat, loc.lon) for _, loc in nodes])
        if self.writer is None:
            return
        reversed_way = oneway == -1
        if reversed_way:
            nodes.reverse()
            fwd, bwd = bwd, fwd
            oneway = 1
        name = tags.get("ref") or tags.get("name")
        # No limit at all: default of the place where it is clear (Place), else none.
        flags = None
        if fwd is None and bwd is None and highway in AREA_CLASSES:
            coords_all = [(loc.lat, loc.lon) for _, loc in nodes]
            flags = self.place.along(coords_all)
            signs = [k for k, (ref, _) in enumerate(nodes) if ref in self.town_signs]
            snapped = snap_to_signs(flags, coords_all, signs)
            self.snapped += snapped != flags
            flags = snapped
        hazard_rows = self.hazard_rows(nodes, reversed_way)
        start = 0
        piece = 0
        for k in range(1, len(nodes)):
            edge = flags is not None and flags[k] != flags[k - 1]
            if k == len(nodes) - 1 or nodes[k][0] in self.junction or edge:
                part = nodes[start:k + 1]
                coords = []
                for _, loc in part:
                    coords += [round(loc.lat, 6), round(loc.lon, 6)]
                seg_fwd, seg_bwd, seg_src = fwd, bwd, src
                if flags is not None:
                    seg_fwd = seg_bwd = flags[start]
                    seg_src = SRC_AREA if seg_fwd else None
                    self.area_segments += seg_fwd is not None
                seg_id = w.id * 1000 + piece
                self.writer.write(
                    [seg_id, part[0][0], part[-1][0], oneway, seg_fwd, seg_bwd, seg_src, CLASS_INDEX[highway], name, coords],
                    coords,
                )
                slots = self.patrols.mask_of(coords) if self.patrols else 0
                if slots:
                    self.writer.patrol([seg_id, slots])
                    self.patrol_segments += 1
                    self.patrol_m += sum(
                        metres(coords[i:i + 2], coords[i + 2:i + 4]) for i in range(0, len(coords) - 2, 2)
                    )
                # A hazard node shared by two pieces goes to the first one only (the last node of
                # a piece is the first of the next, except at the end of the way).
                for n in range(start, k + 1 if k == len(nodes) - 1 else k):
                    if n not in hazard_rows:
                        continue
                    kind, direction = hazard_rows[n]
                    loc = nodes[n][1]
                    self.writer.hazard([kind, seg_id, round(loc.lat, 6), round(loc.lon, 6), direction])
                    self.hazard_counts[kind] += 1
                start = k
                piece += 1


def main():
    pbf, out_dir = sys.argv[1], sys.argv[2]
    only_check = "--check" in sys.argv[3:]
    patrols = None
    if "--patrols" in sys.argv[3:] and not only_check:
        from build_patrols import PatrolGrid
        try:
            patrols = PatrolGrid(sys.argv[sys.argv.index("--patrols") + 1])
            print(f"voitures radar : {len(patrols.cells)} cellules régulières, {len(patrols.fine)} points de mesure")
        except (OSError, ValueError, KeyError) as e:  # never at the cost of the week's tiles
            print(f"::warning::Voitures radar : fichier illisible ({e}), tuiles écrites sans leurs routes.")
    # Hazard nodes first: pass 1 counts the roads leaving each of them.
    hazards = HazardNodes()
    if not only_check:
        hazards.apply_file(pbf, filters=[osmium.filter.KeyFilter("railway", "hazard", "traffic_sign")])
    counter = JunctionCounter(hazards.kinds)
    counter.apply_file(pbf, locations=True, idx="flex_mem")
    cells = counter.cells | street_blocks(counter.streets, STREET_CELLS)
    del counter.streets
    raw = len(cells)
    drop_small_patches(cells, MIN_PATCH_CELLS)
    print(f"zones bâties : {len(cells)} cellules de ~110 m ({raw - len(cells)} isolées retirées)")
    place = Place(cells)
    check = LimitCheck(place)
    writer = None
    if not only_check:
        os.makedirs(out_dir, exist_ok=True)
        writer = TileWriter(out_dir)
    builder = SegmentBuilder(counter.junction, place, writer, check, hazards.kinds, hazards.town_signs, counter.arms, patrols)
    builder.apply_file(pbf, locations=True, idx="flex_mem")
    if writer:
        writer.close()
        print(f"{writer.count} segments ({builder.area_segments} avec la limite par défaut du lieu), {len(writer.files)} tiles")
        print("dangers sur les routes : " + ", ".join(f"{n} {name}" for n, name in zip(builder.hazard_counts, HAZARD_NAMES))
              + f" ({len(hazards.kinds)} nœuds balisés dans l'extrait)")
        print(f"panneaux d'agglomération : {len(hazards.town_signs)} dans l'extrait, {builder.snapped} routes calées dessus")
        if patrols:
            print(f"routes des voitures radar : {builder.patrol_segments} segments, {builder.patrol_m / 1000:.0f} km")
    check.report()


if __name__ == "__main__":
    main()
