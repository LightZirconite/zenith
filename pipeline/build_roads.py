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
hazard=children / school_zone), 3 physical toll booth (music only, no spoken warning);
direction 0 both ways, 1 only travelling along the segment, 2
only against it (direction=forward/backward on the node). Signs beside the road (not one of its
nodes) are not used: which road and which way they face is unknown. Each danger is written once
per road a driver can come from (see SegmentBuilder.hazard_rows).

For the driving-test practice, each tile also has a "junctions" list: what a driver arriving at a
junction by a road meets there, as [segment id, kind, end]: end 1 at the segment's last point for a
driver travelling along it, 2 at its first point for one travelling against it. Kinds: 0 stop, 1
give way, 2 traffic lights, 3 roundabout entry, 4 priority to the right, 5 junction with nothing
mapped (see junction_kind). Controls are the stop, give-way and traffic-signal nodes of that road
within CONTROL_M before the junction, or on the junction itself.

Each tile's "tunnels" list gives the ids of its segments under a tunnel, a gallery or a cover
(is_tunnel), where the phone loses the GPS: the app then follows the road to the end of the tunnel
instead of giving up after a minute.

The optional "mapStraight" string has one digit per segment in tile order. A 1 lets the Essential
map draw just the two ends. All points stay in the tile for road matching, hazards and alerts.

Where a road without a limit carries a town sign on one of its nodes (traffic_sign=city_limit, FR:EB10,
FR:EB20), a change between built-up and not found within SIGN_SNAP_M of it is moved onto the
sign: the 50 then starts and ends where the real sign stands, not on the ~110 m grid.

Each run checks that rule against the roads whose limit is tagged (two-way roads of the same
classes), by road class ("--check" prints only that, without writing tiles).

With "--patrols patrols.json.gz" (build_patrols.py: where and when the private radar cars keep
driving), the segments that run on the cars' measurement points are written to each tile's
"patrols" list as [segment id, slots]: bit b (0 to 7) of slots for the 3-hour block b of the day,
bit 8 + d for the week day d (Monday first), Paris time.

With "--manifest manifest.json", also writes the list of the tiles the apps read (write_manifest),
with what the tiles hold in all: check_data.py compares it with the published one.

With "--sources road_sources.json.gz", match official town signs to untagged built-up
boundaries and add missing public crossings only where road and railway intersect at grade.

Usage: build_roads.py <extract.osm.pbf> <out_dir> [--check] [--patrols <patrols.json.gz>] [--manifest <manifest.json>] [--sources <file>]
"""
import gzip
import json
import math
import os
import re
import sys
from collections import Counter, deque
from datetime import datetime, timezone

import osmium
import osmium.index

TILE_PER_DEG = 2
# Content version of the tiles. The apps from before the tunnels list drop their cached tiles once
# when it rises; the later ones only look at the sizes.
# 2 = limits from built-up areas (src 3), 3 = junctions for the driving-test practice.
SCHEMA = 3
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
HAZARD_LEVEL_CROSSING, HAZARD_CURVE, HAZARD_CHILDREN, HAZARD_TOLL = 0, 1, 2, 3
HAZARD_NAMES = ["passages à niveau", "virages dangereux", "enfants", "péages"]
CURVE_HAZARDS = {"curve", "curves", "dangerous_curve", "dangerous_curves", "turn", "turns", "bend", "bends", "sharp_curve"}
CHILDREN_HAZARDS = {"children", "school_zone", "school"}
CURVE_SIGN = re.compile(r"(^|[;,\s])FR:A1[a-d]\b")
CHILDREN_SIGN = re.compile(r"(^|[;,\s])FR:A13[ab]?\b")
HAZARD_MERGE_M = 30  # same danger along a way closer than this: one (two tracks of a level crossing)

# Junctions for the driving-test practice (module doc); indices match core JunctionKind.
JUNCTION_STOP, JUNCTION_GIVE_WAY, JUNCTION_SIGNALS, JUNCTION_ROUNDABOUT, JUNCTION_PRIORITY_RIGHT, JUNCTION_PLAIN = range(6)
JUNCTION_NAMES = ["stops", "cédez-le-passage", "feux", "entrées de giratoire", "priorités à droite", "carrefours sans panneau connu"]
# Control of an arm (packed on 2 bits): none, or the sign a driver arriving by it meets.
CONTROL_NONE, CONTROL_STOP, CONTROL_GIVE_WAY, CONTROL_SIGNALS = range(4)
CONTROL_KIND = {CONTROL_STOP: JUNCTION_STOP, CONTROL_GIVE_WAY: JUNCTION_GIVE_WAY, CONTROL_SIGNALS: JUNCTION_SIGNALS}
CONTROL_M = 40  # a stop line stands a few metres before the junction; the sign node a bit further
ARM_BEARING_M = 20  # the direction of an arm, from the junction to its point this far along
RIGHT_MIN_DEG, RIGHT_MAX_DEG = 20, 160  # an arm this far clockwise from the heading comes from the right
# Importance of a road: links count as their road. Secondary and above with nothing mapped: a
# priority road (its side roads' signs are simply not mapped), never "priority to the right".
RANK = {
    "motorway": 0, "motorway_link": 0, "trunk": 1, "trunk_link": 1, "primary": 2, "primary_link": 2,
    "secondary": 3, "secondary_link": 3, "tertiary": 4, "tertiary_link": 4,
    "unclassified": 5, "residential": 5, "living_street": 6,
}
MAJOR_RANK = 3
PRIORITY_ROAD = {"designated", "yes_unposted"}
# One arm of a junction packed in an int (JunctionArm): low bits first.
ARM_FIELDS = [("bearing", 9), ("rank", 3), ("enter", 1), ("roundabout", 1), ("priority", 1), ("control", 2),
              ("end", 2), ("segment", 44), ("tile_i", 10), ("tile_j", 10), ("span_i", 4), ("span_j", 4)]
ARM_BITS = sum(b for _, b in ARM_FIELDS) + 1  # + a leading 1, so an arm is never 0
TILE_OFFSET = 512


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
    # A priced road or an overhead free-flow gantry has no booth to stop at.
    if tags.get("barrier") == "toll_booth":
        return HAZARD_TOLL
    hazard = tags.get("hazard", "")
    sign = tags.get("traffic_sign", "")
    if hazard in CURVE_HAZARDS or CURVE_SIGN.search(sign):
        return HAZARD_CURVE
    if hazard in CHILDREN_HAZARDS or CHILDREN_SIGN.search(sign):
        return HAZARD_CHILDREN
    return None


def hazard_direction(tags):
    """1 along the OSM way, 2 against it, 0 both or unknown."""
    d = tags.get("direction") or tags.get("traffic_sign:direction") or tags.get("traffic_signals:direction") or ""
    return {"forward": 1, "backward": 2}.get(d, 0)


def control_of(tags):
    """The control a node of the road puts on a junction: (CONTROL_*, all ways), or None.

    Traffic lights of a pedestrian crossing alone or blinking ones are not a junction's lights.
    "all ways": a stop for every road (stop=all), or a mini-roundabout (CONTROL_NONE, all ways).
    """
    highway = tags.get("highway")
    if highway == "stop":
        return CONTROL_STOP, tags.get("stop") == "all"
    if highway == "give_way":
        return CONTROL_GIVE_WAY, False
    if highway == "traffic_signals" and tags.get("traffic_signals") not in ("blinker", "crossing", "crossing_only"):
        return CONTROL_SIGNALS, True
    if highway == "mini_roundabout":
        return CONTROL_NONE, True
    return None


def pack_arm(**fields):
    value, shift = 0, 0
    for name, bits in ARM_FIELDS:
        v = fields[name]
        assert 0 <= v < 1 << bits, (name, v)
        value |= v << shift
        shift += bits
    return value | 1 << shift


class JunctionArm:
    """One road leaving a junction, as SegmentBuilder saw it (unpacked from ARM_FIELDS)."""

    __slots__ = [name for name, _ in ARM_FIELDS]

    def __init__(self, packed):
        for name, bits in ARM_FIELDS:
            setattr(self, name, packed & ((1 << bits) - 1))
            packed >>= bits

    def tiles(self):
        i0, j0 = self.tile_i - TILE_OFFSET, self.tile_j - TILE_OFFSET
        return [(i, j) for i in range(i0, i0 + self.span_i + 1) for j in range(j0, j0 + self.span_j + 1)]


def unpack_arms(value):
    arms = []
    mask = (1 << ARM_BITS) - 1
    while value:
        arms.append(JunctionArm(value & mask))
        value >>= ARM_BITS
    return arms


def junction_kind(own, others, node_control):
    """What a driver arriving by arm [own] meets at a junction whose other arms are [others]
    (JUNCTION_* or None: nothing to give way to).

    [node_control]: (CONTROL_*, all ways) of the junction node itself, or None. In order: a
    mini-roundabout, lights, a roundabout entry, a stop or a give-way on the road. Otherwise, if
    another road has a stop or a give-way, this one has priority. A road mapped as priority, or a
    secondary or bigger road, has priority too (its side roads' signs are just not mapped). A
    smaller road coming onto a bigger one with nothing mapped is a plain junction: a sign may be
    missing. Between roads of the same importance with nothing mapped, the French default rule
    holds: priority to the right, said only when a road of that importance can come from the
    right. A sign on the junction node itself is for the smaller roads (all, if all are alike:
    unknown, a plain junction).
    """
    if not own.enter:
        return None
    node_kind, node_all = node_control or (None, False)
    if node_kind == CONTROL_NONE and node_all:
        return JUNCTION_ROUNDABOUT
    if node_kind == CONTROL_SIGNALS or own.control == CONTROL_SIGNALS:
        return JUNCTION_SIGNALS
    if any(a.roundabout for a in others):
        return None if own.roundabout else JUNCTION_ROUNDABOUT
    if own.control in (CONTROL_STOP, CONTROL_GIVE_WAY):
        return CONTROL_KIND[own.control]
    top = min(a.rank for a in others)
    if node_kind in (CONTROL_STOP, CONTROL_GIVE_WAY):
        if node_all or own.rank > min(top, own.rank):
            return CONTROL_KIND[node_kind]
        if own.rank == top and all(a.rank == top for a in others):
            return JUNCTION_PLAIN
        return None  # the sign is for the smaller roads
    if any(a.control in (CONTROL_STOP, CONTROL_GIVE_WAY) for a in others):
        return None
    if any(a.control == CONTROL_SIGNALS for a in others):
        return JUNCTION_PLAIN
    if own.priority or own.rank <= MAJOR_RANK:
        return None
    if top < own.rank:
        return JUNCTION_PLAIN
    heading = (own.bearing + 180) % 360
    for a in others:
        rel = (a.bearing - heading + 540) % 360 - 180
        if a.enter and a.rank == own.rank and RIGHT_MIN_DEG <= rel <= RIGHT_MAX_DEG:
            return JUNCTION_PRIORITY_RIGHT
    return None


def bearing_deg(a, b):
    """Initial bearing from a to b (lat, lon), 0 to 359."""
    la1, la2 = math.radians(a[0]), math.radians(b[0])
    dl = math.radians(b[1] - a[1])
    y = math.sin(dl) * math.cos(la2)
    x = math.cos(la1) * math.sin(la2) - math.sin(la1) * math.cos(la2) * math.cos(dl)
    return int(round(math.degrees(math.atan2(y, x)))) % 360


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


def is_tunnel(tags):
    """The sky is hidden for the whole way. A passage under a building is too short to matter."""
    return tags.get("tunnel", "no") not in ("no", "building_passage", "culvert") or tags.get("covered") == "yes"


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

    def __init__(self, hazards=None, points=None):
        super().__init__()
        self.seen = osmium.index.IdSet()
        self.junction = osmium.index.IdSet()
        self.cells = set()
        # Cells crossed by residential streets: a built-up area where no landuse is mapped.
        self.streets = set()
        # Hazard node -> arms: road edges leaving it, over the ways written to the tiles.
        self.hazards = hazards or {}
        self.arms = {}
        self.points = points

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
        highway = w.tags.get("highway")
        rail = self.points is not None and w.tags.get("railway") == "rail"
        if highway not in CLASS_INDEX and not rail:
            return
        if self.points is not None:
            at_grade = not is_tunnel(w.tags) and w.tags.get("bridge", "no") == "no" and w.tags.get("layer", "0") == "0"
            if not rail or at_grade:
                eligible = highway in AREA_CLASSES or highway in ("residential", "living_street")
                if eligible and any(w.tags.get(key) in ("no", "private") for key in ("motorcar", "motor_vehicle", "vehicle")):
                    eligible = False
                coords = [(n.location.lat, n.location.lon) for n in w.nodes if n.location.valid()]
                self.points.way(w.id, coords, rail, eligible and at_grade and not left_out(w.tags))
            if highway not in CLASS_INDEX:
                return
        refs = [n.ref for n in w.nodes]
        if highway in ("residential", "living_street"):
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
    """Nodes carrying a danger of the road, a town sign or a junction's control (read through a
    tag filter: a fast extra pass)."""

    def __init__(self):
        super().__init__()
        self.kinds = {}
        self.crossings = []
        self.town_signs = set()
        self.controls = {}  # node -> (CONTROL_*, all ways, direction)

    def node(self, n):
        kind = hazard_of(n.tags)
        if kind is not None:
            self.kinds[n.id] = (kind, hazard_direction(n.tags))
            if kind == HAZARD_LEVEL_CROSSING and n.location.valid():
                self.crossings.append((n.location.lat, n.location.lon))
        if is_town_sign(n.tags):
            self.town_signs.add(n.id)
        control = control_of(n.tags)
        if control is not None:
            self.controls[n.id] = (*control, hazard_direction(n.tags))


def straight_for_map(coords):
    """Keep the original line unless its vertices run forward within 1.5 m of the chord."""
    if len(coords) <= 4:
        return False
    lat, lon = coords[:2]
    scale = math.cos(math.radians(lat))
    dx, dy = (coords[-1] - lon) * scale, coords[-2] - lat
    length2 = dx * dx + dy * dy
    if length2 == 0:
        return False
    max_cross2 = (1.5 / 111_195) ** 2 * length2
    previous = 0.0
    for i in range(2, len(coords) - 2, 2):
        x, y = (coords[i + 1] - lon) * scale, coords[i] - lat
        along = x * dx + y * dy
        if not previous <= along <= length2 or (x * dy - y * dx) ** 2 > max_cross2:
            return False
        previous = along
    return True


class TileWriter:
    def __init__(self, out_dir):
        self.out_dir = out_dir
        self.files = {}
        self.hazards = {}
        self.patrols = {}
        self.junctions = {}
        self.tunnels = {}
        self.map_straight = {}
        self.counts = Counter()
        self.kmh = 0  # sum of the known limits, for their average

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
        straight = ord("1") if straight_for_map(coords) else ord("0")
        for key in keys:
            f = self.files.get(key)
            if f is None:
                f = gzip.open(os.path.join(self.out_dir, f"roads_{key[0]}_{key[1]}.json.gz"), "wt", encoding="utf-8")
                f.write('{"v":1,"segments":[\n')
                self.files[key] = f
                self.map_straight[key] = bytearray()
                f.first = True
            self.map_straight[key].append(straight)
            if not f.first:
                f.write(",\n")
            f.first = False
            f.write(line)
        self.counts["segments"] += 1
        limit = segment[4] or segment[5]
        if limit and segment[6] in (SRC_EXPLICIT, SRC_IMPLICIT):
            self.counts["limited"] += 1
            self.kmh += limit
        return keys

    def hazard(self, row):
        """A hazard of the segment just written, in every tile that segment went to."""
        self.counts["hazards"] += 1
        for key in self.last_keys:
            self.hazards.setdefault(key, []).append(row)

    def patrol(self, row):
        """The radar cars' slots of the segment just written, in every tile that segment went to."""
        self.counts["patrols"] += 1
        for key in self.last_keys:
            self.patrols.setdefault(key, []).append(row)

    def tunnel(self, seg_id):
        """The segment just written runs in a tunnel, in every tile it went to."""
        self.counts["tunnels"] += 1
        for key in self.last_keys:
            self.tunnels.setdefault(key, []).append(seg_id)

    def junction(self, keys, row):
        """A junction row of a segment written earlier, in the tiles [keys] that segment went to."""
        self.counts["junctions"] += 1
        for key in keys:
            self.junctions.setdefault(key, []).append(row)

    def close(self):
        for key, f in self.files.items():
            f.write("\n]")
            flags = self.map_straight.pop(key)
            if b"1" in flags:
                f.write(',"mapStraight":"' + flags.decode("ascii") + '"')
            for name, lists in (("hazards", self.hazards), ("patrols", self.patrols), ("junctions", self.junctions),
                                ("tunnels", self.tunnels)):
                rows = lists.get(key)
                if rows:
                    f.write(f',"{name}":[\n' + ",\n".join(json.dumps(r, separators=(",", ":")) for r in rows) + "\n]")
            f.write("}\n")
            f.close()

    def write_manifest(self, path, credits=None):
        """The tiles and their sizes (how the apps see that one was rebuilt), once closed."""
        names = sorted(f"roads_{i}_{j}.json.gz" for i, j in self.files)
        manifest = {
            "v": 1, "schema": SCHEMA, "generated": datetime.now(timezone.utc).isoformat(timespec="seconds"),
            "tiles": {name: os.path.getsize(os.path.join(self.out_dir, name)) for name in names},
            "counts": dict(self.counts), "mean_kmh": round(self.kmh / max(self.counts["limited"], 1), 1),
        }
        if credits:
            manifest["sources"] = credits
        with open(path, "w", encoding="utf-8") as f:
            json.dump(manifest, f, separators=(",", ":"))


class SegmentBuilder(osmium.SimpleHandler):
    """Pass 2: splits ways at junctions (and built-up edges) and writes segments to tiles."""

    def __init__(self, junction, place, writer, check=None, hazards=None, town_signs=None, arms=None, patrols=None,
                 controls=None, signs_by_way=None, crossings_by_way=None):
        super().__init__()
        self.controls = controls or {}
        # Junction node -> its arms, packed one after the other (pack_arm): written by write_junctions.
        self.junction_arms = {}
        self.junction_counts = [0] * len(JUNCTION_NAMES)
        self.patrols = patrols  # build_patrols.PatrolGrid, or None
        self.patrol_m = 0.0
        self.hazards = hazards or {}
        self.arms = arms or {}
        self.handled = set()  # hazard nodes met on a way already written
        self.town_signs = town_signs or set()
        self.signs_by_way = signs_by_way or {}
        self.crossings_by_way = crossings_by_way or {}
        self.extra_signs = self.extra_crossings = 0
        self.snapped = 0
        self.hazard_counts = [0] * len(HAZARD_NAMES)
        self.junction = junction
        self.place = place
        self.writer = writer
        self.check = check
        self.area_segments = 0
        self.tunnel_m = 0.0

    def hazard_rows(self, nodes, reversed_way):
        """Node index -> (kind, direction) of the hazards this way writes.

        One danger must not give two rows on the road a driver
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

    def add_arm(self, nodes, along, at, side, oneway, reversed_way, seg_id, keys, way_arm):
        """Records the road leaving junction nodes[at] towards nodes[at + side] (nodes in travel
        order of a one-way road): its direction, importance, whether a driver can arrive by it and
        the control such a driver meets (control_on_arm)."""
        n = len(nodes)
        here = (nodes[at][1].lat, nodes[at][1].lon)
        m = at + side
        while 0 < m < n - 1 and abs(along[m] - along[at]) < ARM_BEARING_M and nodes[m][0] not in self.junction:
            m += side
        far = (nodes[m][1].lat, nodes[m][1].lon)
        # Arriving by this arm means travelling against `side` along the way (a one-way road is
        # oriented in its travel order): by the arm behind the junction (side -1), along it.
        enter = oneway == 0 or side == -1
        i0, j0 = min(i for i, _ in keys), min(j for _, j in keys)
        arm = pack_arm(
            bearing=bearing_deg(here, far), enter=int(enter), control=self.control_on_arm(nodes, along, at, side, reversed_way),
            end=1 if side == -1 else 2, segment=seg_id, tile_i=i0 + TILE_OFFSET, tile_j=j0 + TILE_OFFSET,
            span_i=min(max(i for i, _ in keys) - i0, 15), span_j=min(max(j for _, j in keys) - j0, 15), **way_arm,
        )
        ref = nodes[at][0]
        self.junction_arms[ref] = (self.junction_arms.get(ref, 0) << ARM_BITS) | arm

    def control_on_arm(self, nodes, along, at, side, reversed_way):
        """The control a driver arriving at junction nodes[at] by the arm on `side` meets: the
        first stop, give-way or lights node of that arm within CONTROL_M facing them. A node
        without direction is for the nearest junction along the road."""
        n = len(nodes)
        travel = 1 if side == -1 else 2  # arriving: along the way (1) or against it (2)
        m = at + side
        while 0 <= m < n and abs(along[m] - along[at]) <= CONTROL_M and nodes[m][0] not in self.junction:
            control = self.controls.get(nodes[m][0])
            if control is not None and control[0] != CONTROL_NONE:
                kind, _, direction = control
                if reversed_way and direction:
                    direction = 3 - direction
                if direction == travel or (direction == 0 and self.nearest_junction(nodes, along, m, side) == at):
                    return kind
            m += side
        return CONTROL_NONE

    def nearest_junction(self, nodes, along, m, side):
        """Index of the junction nearest to nodes[m] along the way: the one before it (going
        back against `side`), or the next one, whichever is closer."""
        back = m - side
        while nodes[back][0] not in self.junction:
            back -= side
        ahead = m + side
        while 0 < ahead < len(nodes) - 1 and nodes[ahead][0] not in self.junction:
            ahead += side
        if not 0 <= ahead < len(nodes):
            return back
        return back if abs(along[back] - along[m]) <= abs(along[ahead] - along[m]) else ahead

    def write_junctions(self):
        """Decides, for every road arriving at a junction of three roads or more, what the driver
        meets there (junction_kind), and writes it to the tiles of that road's segment."""
        for ref, packed in self.junction_arms.items():
            arms = unpack_arms(packed)
            if len(arms) < 3:
                continue
            control = self.controls.get(ref)
            node_control = control[:2] if control else None
            for i, own in enumerate(arms):
                kind = junction_kind(own, arms[:i] + arms[i + 1:], node_control)
                if kind is None:
                    continue
                self.writer.junction(own.tiles(), [own.segment, kind, own.end])
                self.junction_counts[kind] += 1
        self.junction_arms = {}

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
            mapped = bool(signs)
            if not mapped and w.id in self.signs_by_way:
                signs = sorted(len(nodes) - 1 - k if reversed_way else k for k in self.signs_by_way[w.id])
            snapped = snap_to_signs(flags, coords_all, signs)
            self.snapped += snapped != flags
            self.extra_signs += not mapped and snapped != flags
            flags = snapped
        hazard_rows = self.hazard_rows(nodes, reversed_way)
        crossings = self.crossings_by_way.get(w.id, ())
        along = [0.0]
        for k in range(1, len(nodes)):
            along.append(along[-1] + metres((nodes[k - 1][1].lat, nodes[k - 1][1].lon), (nodes[k][1].lat, nodes[k][1].lon)))
        way_arm = {
            "rank": RANK[highway], "roundabout": int(tags.get("junction") in ("roundabout", "circular")),
            "priority": int(tags.get("priority_road") in PRIORITY_ROAD),
        }
        tunnel = is_tunnel(tags)
        if tunnel:
            self.tunnel_m += along[-1]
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
                keys = self.writer.write(
                    [seg_id, part[0][0], part[-1][0], oneway, seg_fwd, seg_bwd, seg_src, CLASS_INDEX[highway], name, coords],
                    coords,
                )
                # The two ends of the piece, as arms of their junctions: leaving the start forward,
                # leaving the end backward.
                for at, side in ((start, 1), (k, -1)):
                    if nodes[at][0] in self.junction:
                        self.add_arm(nodes, along, at, side, oneway, reversed_way, seg_id, keys, way_arm)
                if tunnel:
                    self.writer.tunnel(seg_id)
                slots = self.patrols.mask_of(coords) if self.patrols else 0
                if slots:
                    self.writer.patrol([seg_id, slots])
                    self.patrol_m += sum(
                        metres(coords[i:i + 2], coords[i + 2:i + 4]) for i in range(0, len(coords) - 2, 2)
                    )
                # A hazard node shared by two pieces goes to the first one only (the last node of
                # a piece is the first of the next, except at the end of the way).
                for edge, (lat, lon) in crossings:
                    if start <= (len(nodes) - 2 - edge if reversed_way else edge) < k:
                        self.writer.hazard([HAZARD_LEVEL_CROSSING, seg_id, lat, lon, 0])
                        self.hazard_counts[HAZARD_LEVEL_CROSSING] += 1
                        self.extra_crossings += 1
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
            print(f"voitures radar : {len(patrols.cells)} cellules fréquentes, {len(patrols.fine)} points de mesure")
        except (OSError, ValueError, KeyError) as e:  # never at the cost of the week's tiles
            print(f"::warning::Voitures radar : fichier illisible ({e}), tuiles écrites sans leurs routes.")
    # Hazard nodes first: pass 1 counts the roads leaving each of them.
    hazards = HazardNodes()
    if not only_check:
        hazards.apply_file(pbf, filters=[osmium.filter.KeyFilter("railway", "hazard", "traffic_sign", "highway", "barrier")])
    points, credits = None, {}
    if "--sources" in sys.argv[3:] and not only_check:
        from road_points import RoadPoints
        from road_sources import read
        sources = read(sys.argv[sys.argv.index("--sources") + 1])
        credits = {k: v["credit"] for k, v in sources.items() if k in ("signs", "crossings")}
        if credits:
            points = RoadPoints(sources, hazards.crossings)
        del sources
    counter = JunctionCounter(hazards.kinds, points)
    counter.apply_file(pbf, locations=True, idx="flex_mem")
    signs, crossings = points.matches() if points else ({}, {})
    counter.points = points = None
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
    builder = SegmentBuilder(counter.junction, place, writer, check, hazards.kinds, hazards.town_signs, counter.arms, patrols,
                             hazards.controls, signs, crossings)
    builder.apply_file(pbf, locations=True, idx="flex_mem")
    if writer:
        builder.write_junctions()
        writer.close()
        if "--manifest" in sys.argv[3:]:
            writer.write_manifest(sys.argv[sys.argv.index("--manifest") + 1], credits)
        print(f"{writer.counts['segments']} segments ({builder.area_segments} avec la limite par défaut du lieu), {len(writer.files)} tiles")
        print("dangers sur les routes : " + ", ".join(f"{n} {name}" for n, name in zip(builder.hazard_counts, HAZARD_NAMES))
              + f" ({len(hazards.kinds)} nœuds balisés dans l'extrait)")
        print(f"panneaux d'agglomération : {len(hazards.town_signs)} dans l'extrait, {builder.snapped} routes calées dessus")
        if credits:
            print(f"compléments : routes calées sur les panneaux DSR {builder.extra_signs}, passages à niveau SNCF ajoutés {builder.extra_crossings}")
        print("carrefours (entraînement au permis), par route d'arrivée : "
              + ", ".join(f"{n} {name}" for n, name in zip(builder.junction_counts, JUNCTION_NAMES))
              + f" ({len(hazards.controls)} stops, cédez-le-passage et feux dans l'extrait)")
        print(f"tunnels et galeries : {writer.counts['tunnels']} segments, {builder.tunnel_m / 1000:.0f} km")
        if patrols:
            print(f"routes des voitures radar : {writer.counts['patrols']} segments, {builder.patrol_m / 1000:.0f} km")
    check.report()


if __name__ == "__main__":
    main()
