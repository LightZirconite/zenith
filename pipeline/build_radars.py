#!/usr/bin/env python3
"""Builds radars.json by merging every radar source we have.

- Ministère de l'Intérieur list (data.gouv.fr, Licence Ouverte): authoritative position, type, limit.
- Sécurité routière map (radars.securite-routiere.gouv.fr, the official map's own feed): radars newer
  than the data.gouv list, section lengths, and the "itinéraires de contrôle" where a movable radar
  rotates between cabins (published as zones).
- OSM speed cameras and enforcement relations (ODbL): direction, sections, extra radars; and the
  towns of France, to read the official "from A to B" of each radar (see directions()).
- Our Lufop database (pipeline/harvest_lufop.py): mobile / roadwork radars and ones missing above.
- Servei Català de Trànsit and Bruxelles Mobilité: fixed cameras from the weekly road inventories.

Usage:
  build_radars.py osm <france.osm.pbf> <osm_radars.json> [places.osm.pbf]   weekly, from the OSM extract (+ towns)
  build_radars.py merge <osm_radars.json> <lufop.json|-> <radars.json> [official.json] [--france manifest.json --abroad radars_abroad.json]
      [--osm-abroad osm_abroad.json]   the same "osm" step run on the neighbouring countries' extracts (data.yml, monthly)
      [--sources road_sources.json.gz]   additional public inventories, fetched by road_sources.py
Then check_data.py, before anything is published.

With --france (the road tiles of the data release, from the France extract), radars.json keeps France
and its border (a radar in a French road tile or the next one) and the rest of the harvest (Lufop
abroad, for holidays) goes to radars_abroad.json, which the apps fetch only when driving abroad.

Which way a radar measures: "dir" is the traffic's heading when it is sure (an OSM enforcement
relation, or a camera's look confirmed or turned round by the official "from A to B"), "toward" the
rough heading of that official text alone, "axis" the line an OSM camera looks along when nothing
says which way the traffic goes (OSM maps where the camera looks: a camera that flashes faces looks
against the traffic). A turret radar (and its urban version) can measure both ways of its road
whatever the official text names: it never gets "dir" nor "toward", only the "axis" of its camera.

official.json caches the last good copy of both official sources: when one is down, the merge uses
its cached copy instead of losing it (the file is rewritten with whatever was fetched fresh). A source
that answers a list much smaller than its copy (format change, wrong file) counts as down.

Every mode appends a short report to $GITHUB_STEP_SUMMARY when it is set (CI job summary).
"""
import csv
import io
import json
import math
import os
import sys
import time
import unicodedata
import urllib.request
import re
from collections import Counter
from datetime import datetime, timezone
from zoneinfo import ZoneInfo

OFFICIAL_DATASET = "https://www.data.gouv.fr/api/1/datasets/liste-des-radars-fixes-en-france/"
SR_LIST = "https://radars.securite-routiere.gouv.fr/radars/all?_format=json"
SR_DETAIL = "https://radars.securite-routiere.gouv.fr/radars/{}?_format=json"
USER_AGENT = "Zenith/0.1 (https://github.com/LightZirconite/zenith)"
OFFICIAL_TYPES = {
    "ETF": "FIXED", "ETT": "FIXED", "ETU": "FIXED", "ETD": "DISCRIMINANT",
    "ETFR": "RED_LIGHT", "ETPN": "LEVEL_CROSSING", "ETVM": "SECTION_END",
}
# Turret radars (ETT) and their urban version (ETU) measure approaching and receding traffic, on both
# sides of the road where it allows it; the official text still names one way. In doubt, both ways
# alert (the author's rule): see directions().
BOTH_WAYS_CODES = ("ETT", "ETU")
SR_TYPES = {
    "fixes": "FIXED", "urbain": "FIXED", "discriminants": "DISCRIMINANT", "feux": "RED_LIGHT",
    "niveaux": "LEVEL_CROSSING", "troncons": "SECTION_END",
}
SR_PAUSE_S = 0.3  # between two detail requests: stay gentle (all discriminants once a month)
SR_DETAIL_MAX_AGE_S = 30 * 86400
SR_DETAIL_FAILURES = 5  # failed detail requests in a row: the map is down, the cache serves the rest
# Every other radar's detail holds its "from A to B": read little by little (a few minutes a pass,
# the whole map in two days), then again twice a year (a direction does not change).
SR_TEXT_PER_RUN = 300
SR_TEXT_MAX_AGE_S = 180 * 86400
# A fresh official list smaller than this share of its last good copy is a broken answer (format
# change, wrong file), not news: the cached copy is kept.
MIN_FRESH = 0.8
ZONE_TOLERANCE_M = 12  # zone polylines simplified to this, well under the in-app matching distance
MERGE_M = 80
# Same camera from two sources (positions differ more across sources): absorbed into the first one.
TWIN_M = 150
# Some SCT kilometre posts are shifted along the road (up to ~215 m on a matching limit).
SCT_TWIN_M = 250
CAMERA_INVENTORIES = ("sct", "bxl")
# A speed camera this close to a section camera is the section camera itself (OSM tags both).
SECTION_CAMERA_M = 30
# Cameras of two kinds (speed against red light or level crossing) on the same spot are one cabin,
# whatever official radar of their own kind stands further.
SPOT_M = 30
NON_SPEED = ("RED_LIGHT", "LEVEL_CROSSING")
# What a radar measures, from the start of a rule's name in its official detail, when it measures
# no speed.
CROSSING_RULES = (("Franchissement de feu", "RED_LIGHT"), ("Franchissement de voie", "LEVEL_CROSSING"))
# The official "from A to B" against a camera's direction: within the first, the same way; beyond
# the second, the camera looks at the faces (turned round); between, it looks across the road and
# says nothing of the traffic.
SAME_WAY_DEG = 60
OTHER_WAY_DEG = 120
# Two cameras of one spot whose directions differ by more than this measure two roads, or two ways.
OTHER_CAMERA_DEG = 60
# A town this close gives no heading (the radar may be past its centre); a village this far, or a
# town further than France is long, is a namesake.
PLACE_MIN_M = 2_000
VILLAGE_MAX_M = 100_000
PLACE_MAX_M = 900_000
PLACE_RANKS = {"city": 0, "town": 1, "village": 2}
CARDINALS = {"NORD": 0, "NORD EST": 45, "EST": 90, "SUD EST": 135, "SUD": 180, "SUD OUEST": 225, "OUEST": 270, "NORD OUEST": 315}
COMPASS = ("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
# FIXED and DISCRIMINANT name the same cabins differently across sources.
FAMILY = {"DISCRIMINANT": "FIXED"}
ROAD_CHORD_MAX_DEG = 75  # a section's road at a camera, against the straight line between its cameras
# An official section length (rounded to 100 m) is kept over the straight line between the OSM
# cameras up to this ratio; beyond, the matched end camera is probably another section's.
SECTION_LEN_MAX_RATIO = 1.5
PARIS = ZoneInfo("Europe/Paris")


def fetch(url, data=None, timeout=900, attempts=3):
    """GET (or POST) with a few retries: a transient error must not cost a source."""
    req = urllib.request.Request(url, data=data, headers={"User-Agent": USER_AGENT})
    for attempt in range(attempts):
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.read()
        except Exception:  # noqa: BLE001 - retried, then raised
            if attempt == attempts - 1:
                raise
            time.sleep(5 * (attempt + 1))


def distance(a, b):
    lat1, lon1, lat2, lon2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((lat2 - lat1) / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin((lon2 - lon1) / 2) ** 2
    return 2 * 6371008.8 * math.asin(math.sqrt(h))


def bearing(a, b):
    lat1, lat2 = math.radians(a[0]), math.radians(b[0])
    dlon = math.radians(b[1] - a[1])
    y = math.sin(dlon) * math.cos(lat2)
    x = math.cos(lat1) * math.sin(lat2) - math.sin(lat1) * math.cos(lat2) * math.cos(dlon)
    return round(math.degrees(math.atan2(y, x)) % 360, 1)


def speed(value):
    try:
        return int(str(value).split()[0])
    except (TypeError, ValueError, IndexError):
        return None


def limit_kmh(value):
    """A speed limit, or None when absent or absurd (typos like 1 or 320 in the sources)."""
    v = speed(value)
    return v if v is not None and 5 <= v <= 130 else None


def angle_diff(a, b):
    return abs((a - b + 180) % 360 - 180)


def place_key(text):
    """A place name as the map's texts and OSM can be compared: capitals without accents nor
    punctuation, "ST" spelled out, "ROCHE SUR YON (LA)" put back in order."""
    s = str(text).upper().replace("Œ", "OE").replace("Æ", "AE")
    s = "".join(c for c in unicodedata.normalize("NFD", s) if not unicodedata.combining(c))
    m = re.fullmatch(r"(.*?)\s*\((LA|LE|LES|L)\)\s*", s)
    if m:
        s = f"{m.group(2)} {m.group(1)}"
    s = re.sub(r"[^A-Z0-9]+", " ", re.sub(r"\(.*?\)", " ", s))
    s = re.sub(r"\bST\b", "SAINT", re.sub(r"\bSTE\b", "SAINTE", s))
    return " ".join(s.split())


def place_index(places):
    """The towns of the OSM step ([name, lat, lon, rank] rows) by place_key."""
    index = {}
    for name, lat, lon, rank in places or ():
        index.setdefault(place_key(name), []).append(((lat, lon), rank))
    return index


def locate(text, pos, index):
    """One end of a "from A to B": ("heading", degrees) for a compass point, ("place", position,
    meters away) for the nearest town of that name, None for the rest (a street, "centre ville")."""
    key = re.sub(r"^(LE|LA|L) (?=(NORD|SUD|EST|OUEST)\b)", "", place_key(text))
    if key in CARDINALS:
        return ("heading", CARDINALS[key])
    found = [(d, p) for p, rank in index.get(key, ())
             if (d := distance(pos, p)) <= (VILLAGE_MAX_M if rank >= 2 else PLACE_MAX_M)]
    if not found:
        return None
    d, p = min(found)
    return ("place", p, d)


def text_heading(text, pos, index):
    """Rough heading of the traffic a radar at pos measures, from the official map's "A vers B", or
    None: towards B, or away from A, whichever town is far enough to tell (their mean when both are;
    the line from A to B when the radar stands in both). Measured against 255 OSM cameras: within
    30° of the camera's line three times in four, within 60° nineteen times in twenty."""
    parts = re.split(r"\s+vers\s+", " " + (text or "").strip(), flags=re.I)
    if len(parts) != 2:
        return None
    origin = re.split(r"\s+sens\s+", parts[0], flags=re.I)[-1]  # "RD8N sens Aubagne vers Toulon"
    a, b = locate(origin, pos, index), locate(parts[1], pos, index)
    if b and b[0] == "heading":
        return float(b[1])
    if a and a[0] == "heading":
        return float((a[1] + 180) % 360)
    onward = bearing(pos, b[1]) if b and b[2] >= PLACE_MIN_M else None
    so_far = bearing(a[1], pos) if a and a[2] >= PLACE_MIN_M else None
    if onward is None and so_far is None:
        return bearing(a[1], b[1]) if a and b and distance(a[1], b[1]) >= PLACE_MIN_M / 2 else None
    if onward is None or so_far is None:
        return so_far if onward is None else onward
    if angle_diff(onward, so_far) > 90:
        # The radar is not between the two (a ring road, a town passed by): only a town much
        # further than the other still tells the way.
        return so_far if a[2] >= 3 * b[2] else onward if b[2] >= 3 * a[2] else None
    x = math.cos(math.radians(onward)) + math.cos(math.radians(so_far))
    y = math.sin(math.radians(onward)) + math.sin(math.radians(so_far))
    return round(math.degrees(math.atan2(y, x)) % 360, 1)


def osm_direction(value):
    """An OSM direction=* in degrees: a number or a compass point ("NE"); None for anything else."""
    v = str(value or "").strip().upper()
    if v in COMPASS:
        return COMPASS.index(v) * 22.5
    try:
        d = float(v)
    except ValueError:
        return None
    return round(d % 360, 1) if 0 <= d <= 360 else None


def official():
    meta = json.loads(fetch(OFFICIAL_DATASET))
    csvs = [r for r in meta["resources"] if r["format"].lower() == "csv"]
    latest = max(csvs, key=lambda r: r["last_modified"])
    text = fetch(latest["url"]).decode("latin-1")
    rows = list(csv.reader(io.StringIO(text), delimiter=";"))[1:]
    out = []
    for row in rows:
        if len(row) < 6:
            continue
        rid, kind, _, vma, lat, lon = (c.strip() for c in row[:6])
        try:
            pos = (float(lat), float(lon))
        except ValueError:
            continue
        radar = {"id": f"fr-{rid}", "pos": pos, "type": OFFICIAL_TYPES.get(kind, "FIXED"), "limit": limit_kmh(vma), "src": ["gouv"]}
        if kind in BOTH_WAYS_CODES:
            radar["both"] = True
        out.append(radar)
    return out, latest["url"]


def sr_detail(rid):
    """Limit (light vehicles), section length, direction ("LILLE vers PARIS") of one radar of the
    Sécurité routière map; and its kind when it measures a crossing (red light, level crossing)
    and no speed."""
    d = json.loads(fetch(SR_DETAIL.format(rid), timeout=60))
    rules = [(r.get("name") or "").strip() for r in d.get("rulesmesured") or []]
    limit = next((limit_kmh(m.group(1)) for n in rules if (m := re.fullmatch(r"Vitesse VL (\d+)", n))), None)
    kind = None if any(n.startswith("Vitesse") for n in rules) else next(
        (k for n in rules for start, k in CROSSING_RULES if n.startswith(start)), None)
    try:
        length = round(float(str(d.get("radartronconkm") or "").replace(",", ".")) * 1000)
    except ValueError:
        length = None
    return {"limit": limit, "len": length or None, "kind": kind,
            "dirtext": " ".join(str(d.get("radardirection") or "").split())}


def securite_routiere(known_ids, discriminant_ids, details):
    """Radars and control itineraries of the official map. Details (one request each) first for the
    sections, whose length the list lacks, for the discriminants, whose car limit only the map gives
    ([discriminant_ids]: the data.gouv ones), and for radars the data.gouv list does not have yet;
    then, SR_TEXT_PER_RUN a pass, for every other radar: its "from A to B", the only word on which
    way it measures. [details] caches them by id (refreshed after SR_DETAIL_MAX_AGE_S, the others
    after SR_TEXT_MAX_AGE_S) and is updated in place."""
    radars, zones = [], []
    for e in json.loads(fetch(SR_LIST, timeout=120)):
        try:
            pos = (float(e["lat"]), float(e["lng"]))
        except (KeyError, TypeError, ValueError):
            continue
        if e.get("type") == "itineraire":
            pts = [(float(p[0]), float(p[1])) for p in e.get("geoJson") or [] if isinstance(p, list) and len(p) == 2]
            if len(pts) >= 2:
                zones.append({"id": str(e["id"]), "pts": simplify(pts, ZONE_TOLERANCE_M)})
            continue
        kind = SR_TYPES.get(e.get("type"))
        if kind is None:
            continue
        radar = {"id": f"fr-{e['id']}", "pos": pos, "type": kind, "limit": None, "src": ["sr"]}
        if e["type"] == "urbain":
            radar["both"] = True
        radars.append(radar)
    read = failures = texts = 0
    now = int(time.time())
    for r in radars:
        # Without the data.gouv list at all, every radar would look new: they wait their turn below.
        first = (r["type"] in ("SECTION_END", "DISCRIMINANT") or r["id"] in discriminant_ids
                 or bool(known_ids) and r["id"] not in known_ids)
        cached = details.get(r["id"])
        due = cached is None or now - cached["at"] > (SR_DETAIL_MAX_AGE_S if first else SR_TEXT_MAX_AGE_S)
        # A detail read before its direction was kept is read again, on the same slow budget.
        slow = not first or not due
        if (due or "dirtext" not in cached) and (not slow or texts < SR_TEXT_PER_RUN) and failures < SR_DETAIL_FAILURES:
            try:
                cached = details[r["id"]] = {**sr_detail(r["id"][3:]), "at": now}
                read += 1
                texts += slow
                failures = 0
            except Exception as e:  # noqa: BLE001 - one detail missing keeps the radar, without it
                print(f"détail {r['id']} indisponible : {e}")
                failures += 1
            time.sleep(SR_PAUSE_S)
        if cached:
            r.update({k: v for k, v in cached.items() if k not in ("at", "kind") and v not in (None, "")})
            r["type"] = cached.get("kind") or r["type"]
    if failures >= SR_DETAIL_FAILURES:
        print(f"::warning::détails de la carte Sécurité routière indisponibles ({failures} échecs de suite) : copies en cache gardées")
    known = sum(1 for r in radars if "dirtext" in details.get(r["id"], {}))
    print(f"Sécurité routière : {len(radars)} radars, {len(zones)} itinéraires, {read} détails lus ({len(details)} en cache, "
          f"sens officiel connu ou cherché pour {known})")
    return radars, zones


def simplify(pts, tolerance_m):
    """Douglas-Peucker on a local plane: drops points closer than tolerance_m to the simplified line."""
    lat0 = math.radians(pts[0][0])
    xy = [(p[1] * 111_320 * math.cos(lat0), p[0] * 110_574) for p in pts]
    keep = [False] * len(pts)
    keep[0] = keep[-1] = True
    stack = [(0, len(pts) - 1)]
    while stack:
        a, b = stack.pop()
        (ax, ay), (bx, by) = xy[a], xy[b]
        dx, dy = bx - ax, by - ay
        norm = math.hypot(dx, dy)
        far, far_d = None, tolerance_m
        for k in range(a + 1, b):
            px, py = xy[k]
            d = abs(dx * (ay - py) - dy * (ax - px)) / norm if norm else math.hypot(px - ax, py - ay)
            if d > far_d:
                far, far_d = k, d
        if far is not None:
            keep[far] = True
            stack += [(a, far), (far, b)]
    return [p for p, k in zip(pts, keep) if k]


def broken(what, fresh, cached):
    """Raises when a fresh official list is much smaller than its last good copy (empty included)."""
    if cached and len(fresh) < len(cached) * MIN_FRESH:
        raise ValueError(f"{len(fresh)} {what} reçus contre {len(cached)} dans la copie, réponse jugée cassée")


def valid_point(lat, lon):
    return (type(lat) in (int, float) and type(lon) in (int, float) and
            -90 <= lat <= 90 and -180 <= lon <= 180 and (lat != 0 or lon != 0))


def valid_zone(points):
    # Each edge is indexed by bounding box in the apps. Do not retain a misplaced decimal.
    return (len(points) >= 2 and any(p != points[0] for p in points) and all(valid_point(*p) for p in points) and
            all(abs(a - c) <= 1 and abs(b - d) <= 1 for (a, b), (c, d) in zip(points, points[1:])))


def validate_official(radars, zones=()):
    """Validate both feeds before writing the last known good copy, even on a first run."""
    for rows in (radars, zones):
        ids = {row["id"] for row in rows}
        if len(ids) != len(rows) or any(not key.strip() or key in ("fr-", "fr-None", "None") for key in ids):
            raise ValueError("identifiant manquant ou en double")
    if not radars or any(not valid_point(*r["pos"]) for r in radars) or any(not valid_zone(z["pts"]) for z in zones):
        raise ValueError("liste vide ou coordonnées invalides")


def official_sources(cache_path):
    """Both official sources, fresh when reachable, else their last good copy from cache_path."""
    cache = {}
    if cache_path and os.path.exists(cache_path):
        with open(cache_path, encoding="utf-8") as file:
            cache = json.load(file)
    now = datetime.now(timezone.utc).isoformat(timespec="seconds")
    try:
        radars, url = official()
        validate_official(radars)
        broken("radars", radars, cache.get("gouv", {}).get("radars"))
        cache["gouv"] = {"fetched": now, "url": url, "radars": radars}
    except Exception as e:  # noqa: BLE001 - fall back on the cached copy below
        print(f"::warning::liste data.gouv indisponible ({e}) : copie du {cache.get('gouv', {}).get('fetched', '-')}")
    gouv = cache.get("gouv", {}).get("radars", [])
    known = {r["id"] for r in gouv}
    discriminants = {r["id"] for r in gouv if r["type"] == "DISCRIMINANT"}
    details = dict(cache.get("sr_details", {}))
    try:
        radars, zones = securite_routiere(known, discriminants, details)
        validate_official(radars, zones)
        broken("radars", radars, cache.get("sr", {}).get("radars"))
        broken("itinéraires", zones, cache.get("sr", {}).get("zones"))
        cache["sr"] = {"fetched": now, "radars": radars, "zones": zones}
        cache["sr_details"] = details
    except Exception as e:  # noqa: BLE001 - fall back on the cached copy below
        print(f"::warning::carte Sécurité routière indisponible ({e}) : copie du {cache.get('sr', {}).get('fetched', '-')}")
    if "gouv" not in cache and "sr" not in cache:
        sys.exit("::error::aucune source officielle disponible, ni en direct ni en cache")
    if cache_path:
        with open(cache_path, "w", encoding="utf-8") as f:
            json.dump(cache, f, separators=(",", ":"), ensure_ascii=False)
    gouv = cache.get("gouv", {"radars": [], "url": None})
    sr = cache.get("sr", {"radars": [], "zones": []})
    tuples = lambda rs: [{**r, "pos": tuple(r["pos"]), "src": list(r["src"])} for r in rs]
    return tuples(gouv["radars"]), gouv["url"], tuples(sr["radars"]), [{**z, "pts": [tuple(p) for p in z["pts"]]} for z in sr["zones"]]


def summary(lines):
    """Prints a report and appends it to the CI job summary."""
    text = "\n".join(lines)
    print(text)
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if path:
        with open(path, "a", encoding="utf-8") as f:
            f.write(text + "\n\n")


def lufop_time(value):
    """Lufop "update" (Paris local time, "YYYY-MM-DD hh:mm:ss") as epoch seconds, or None."""
    try:
        return int(datetime.strptime(str(value), "%Y-%m-%d %H:%M:%S").replace(tzinfo=PARIS).timestamp())
    except ValueError:
        return None


def osm_elements(pbf, places_pbf=None):
    """Enforcement relations, speed cameras and member node locations from an OSM extract; and its
    towns ([name, lat, lon, rank] rows, rank as in PLACE_RANKS): the place nodes, plus each commune
    under its own name at its centre (a merged commune's name stands on no place node). The towns
    may come from their own small extract [places_pbf] (the road extract has none of them)."""
    import osmium  # only needed for this weekly step

    class Relations(osmium.SimpleHandler):
        """Pass 1: enforcement relations and the node ids they reference; communes and their centre."""

        def __init__(self):
            super().__init__()
            self.relations = []
            self.refs = set()
            self.section_ends = set()  # from / to nodes of the average speed sections
            self.communes = []  # (name, centre node id)
            self.centres = set()

        def relation(self, r):
            tags = r.tags
            if tags.get("boundary") == "administrative" and tags.get("admin_level") == "8" and "name" in tags:
                centres = sorted((m.role != "admin_centre", m.ref) for m in r.members if m.type == "n" and m.role in ("admin_centre", "label"))
                if centres:
                    self.communes.append((tags["name"], centres[0][1]))
                    self.centres.add(centres[0][1])
                return
            if tags.get("type") != "enforcement":
                return
            members = [{"type": {"n": "node", "w": "way", "r": "relation"}[m.type], "ref": m.ref, "role": m.role} for m in r.members]
            self.relations.append({"type": "relation", "id": r.id, "tags": dict((t.k, t.v) for t in tags), "members": members})
            self.refs.update(m["ref"] for m in members if m["type"] == "node")
            if "average_speed" in enforcement_kinds(tags.get("enforcement")):
                self.section_ends.update(m["ref"] for m in members if m["type"] == "node" and m["role"] in ("from", "to"))

    class Nodes(osmium.SimpleHandler):
        """Pass 2: speed camera nodes, the locations of relation members, the towns."""

        def __init__(self, refs, centres):
            super().__init__()
            self.refs = refs
            self.centres = centres
            self.nodes = []
            self.relative = set()  # cameras tagged direction=forward/backward
            self.places = []
            self.located = {}  # commune centre → (lat, lon, rank)

        def node(self, n):
            tags = n.tags
            if not len(tags) and n.id not in self.refs and n.id not in self.centres:
                return
            rank = PLACE_RANKS.get(tags.get("place"))
            if rank is not None and "name" in tags:
                self.places.append([tags["name"], round(n.location.lat, 5), round(n.location.lon, 5), rank])
            if n.id in self.centres:
                self.located[n.id] = (round(n.location.lat, 5), round(n.location.lon, 5), PLACE_RANKS["village"] if rank is None else rank)
            if tags.get("highway") == "speed_camera" or n.id in self.refs:
                self.nodes.append({"type": "node", "id": n.id, "lat": n.location.lat, "lon": n.location.lon,
                                   "tags": dict((t.k, t.v) for t in tags)})
                if tags.get("highway") == "speed_camera" and tags.get("direction") in ("forward", "backward"):
                    self.relative.add(n.id)

    class WayBearings(osmium.SimpleHandler):
        """Pass 3: bearings of the roads (way order) through each camera tagged forward/backward
        and each section end, one per way through it, in file order."""

        def __init__(self, wanted):
            super().__init__()
            self.wanted = wanted
            self.bearings = {}

        def way(self, w):
            if "highway" not in w.tags:
                return
            nodes = [(n.ref, n.location) for n in w.nodes]
            for k, (ref, _) in enumerate(nodes):
                if ref not in self.wanted:
                    continue
                a, b = nodes[max(k - 1, 0)][1], nodes[min(k + 1, len(nodes) - 1)][1]
                if a.valid() and b.valid() and (a.lat, a.lon) != (b.lat, b.lon):
                    self.bearings.setdefault(ref, []).append(bearing((a.lat, a.lon), (b.lat, b.lon)))

    sources = [pbf] + ([places_pbf] if places_pbf else [])
    rel = Relations()
    for source in sources:
        rel.apply_file(source)
    nodes = Nodes(rel.refs, rel.centres)
    for source in sources:
        nodes.apply_file(source)
    # A node in both extracts (a town that is also a road's node) is one radar, not two.
    seen = set()
    nodes.nodes = [e for e in nodes.nodes if not (e["id"] in seen or seen.add(e["id"]))]
    ways = WayBearings(nodes.relative | rel.section_ends)
    if ways.wanted:
        ways.apply_file(pbf, locations=True, idx="flex_mem")
    for e in nodes.nodes:
        found = ways.bearings.get(e["id"])
        if found and e["id"] in nodes.relative:
            e["way_bearing"] = found[0]
        if found and e["id"] in rel.section_ends:
            e["way_bearings"] = found
    # One row per name and spot (a commune and its own place node say the same), the larger rank kept.
    places = {}
    for name, lat, lon, rank in nodes.places + [[name, *nodes.located[ref]] for name, ref in rel.communes if ref in nodes.located]:
        spot = (place_key(name), round(lat, 2), round(lon, 2))
        if spot not in places or rank < places[spot][3]:
            places[spot] = [name, lat, lon, rank]
    return nodes.nodes + rel.relations, list(places.values())


def enforcement_kinds(value):
    """What an enforcement relation checks: "maxspeed;traffic_signals" is both."""
    return {k.strip() for k in str(value or "").split(";")}


def road_direction(node, chord):
    """Travel direction at a section camera: the bearing of a road through it, either way round,
    closest to the from → to chord (a curved section's chord can be 60° off the road: sec-19 on the
    A20). None without a road through the node, or when the closest one crosses the chord (over
    ROAD_CHORD_MAX_DEG: a side road joining there, not the section's)."""
    options = [(b + flip) % 360 for b in node.get("way_bearings", []) for flip in (0, 180)]
    best = min(options, key=lambda b: angle_diff(b, chord), default=None)
    return round(best, 1) if best is not None and angle_diff(best, chord) <= ROAD_CHORD_MAX_DEG else None


def osm_items(elements):
    """Cameras ({id, pos, limit, dir, type}) and average speed sections of the OSM elements. A
    camera's own direction=* is where it looks, not where the traffic goes (OSM wiki): only a
    relation's from → device says the traffic's heading, flagged "sure". A device its relations
    reach from opposite sides measures both ways: no direction."""
    nodes = {e["id"]: e for e in elements if e["type"] == "node"}
    items = {}
    for e in elements:
        if e["type"] == "node" and e.get("tags", {}).get("highway") == "speed_camera":
            t = e["tags"]
            d = osm_direction(t.get("direction"))
            # forward / backward: relative to the way the camera stands on.
            if d is None and "way_bearing" in e and t.get("direction") in ("forward", "backward"):
                d = round((e["way_bearing"] + (180 if t["direction"] == "backward" else 0)) % 360, 1)
            items[e["id"]] = {"id": e["id"], "pos": (e["lat"], e["lon"]), "limit": limit_kmh(t.get("maxspeed")), "dir": d, "type": "FIXED"}
    sections = []
    seen = {}  # device → the headings its relations give
    measured = set()  # devices a relation says measure speed
    for r in (e for e in elements if e["type"] == "relation"):
        t = r.get("tags", {})
        members = {}
        for m in r["members"]:
            if m["type"] == "node" and m["ref"] in nodes:
                members.setdefault(m["role"], {})[m["ref"]] = nodes[m["ref"]]
        roles = {role: [(n["lat"], n["lon"]) for n in group.values()] for role, group in members.items()}
        kinds = enforcement_kinds(t.get("enforcement"))
        if "average_speed" in kinds:
            if len(roles.get("from", [])) == len(roles.get("to", [])) == 1:
                start, end = roles["from"][0], roles["to"][0]
                chord = bearing(start, end)
                sections.append({"id": r["id"], "from": start, "to": end, "limit": limit_kmh(t.get("maxspeed")),
                                 "from_dir": road_direction(next(iter(members["from"].values())), chord),
                                 "to_dir": road_direction(next(iter(members["to"].values())), chord)})
            continue
        # Height, weight, distance, toll, phone, seat belt or checkpoint devices are no radars.
        if not kinds & {"maxspeed", "traffic_signals"} or "device" not in roles:
            continue
        # Count declared devices even at an extract boundary. A group's limit can be out of
        # date for every camera (A27) or cover roads with different limits (D607).
        devices = {(m["type"], m["ref"]) for m in r["members"] if m["role"] == "device"}
        grouped = len(devices) > 1
        limit = None if grouped else limit_kmh(t.get("maxspeed"))
        for ref, device in zip(members["device"], roles["device"]):
            headings = [bearing(p, device) for p in roles.get("from", []) if distance(p, device) > 5]
            if grouped or not headings:
                exits = [bearing(device, p) for p in roles.get("to", []) if distance(device, p) > 5]
                # A camera beside a shared endpoint can appear to face across the road.
                # Do not exclude traffic on this evidence when the approach and exit disagree.
                if any(angle_diff(h, e) > SAME_WAY_DEG for h in headings for e in exits):
                    headings = []
                elif not headings:
                    headings = exits
            item = items.setdefault(ref, {"id": ref, "pos": device, "limit": None, "dir": None, "type": "FIXED"})
            seen.setdefault(ref, []).extend(headings)
            item["limit"] = limit or item["limit"] or limit_kmh(nodes[ref].get("tags", {}).get("maxspeed"))
            if "maxspeed" in kinds:
                measured.add(ref)
            item["type"] = "FIXED" if ref in measured else "RED_LIGHT"
        # Some section cameras are mapped as a pair of maxspeed devices (A27). Record
        # the link only; the official inventory must independently confirm the section.
        if (kinds == {"maxspeed"} and len(devices) == len(members["device"]) == 2
                and len(roles.get("from", [])) == len(roles.get("to", [])) == 1
                and sum(m["role"] in ("from", "to") for m in r["members"]) == 2):
            def at(endpoint):
                return [ref for ref in members["device"] if distance(items[ref]["pos"], endpoint) <= TWIN_M]
            start, end = at(roles["from"][0]), at(roles["to"][0])
            if len(start) == len(end) == 1 and start != end:
                items[start[0]].setdefault("group_ends", []).append(end[0])
    for ref, headings in seen.items():
        if not headings:
            continue
        one_way = all(angle_diff(h, other) <= 90 for i, h in enumerate(headings) for other in headings[:i])
        items[ref].update({"dir": headings[0], "sure": True} if one_way else {"dir": None})
    return list(items.values()), sections


def lufop_items(path):
    """Radars from our Lufop database. Their azimuth meaning is undocumented, so no direction."""
    if path == "-" or not os.path.exists(path):
        return []
    items = []
    for rid, r in json.load(open(path))["radars"].items():
        name = (r.get("name") or "").lower()
        if "covoiturage" in name and not r.get("vitesse"):
            continue  # lane-occupancy cameras, not speed
        # Most specific first: "Radar Passage Niveau FR" is not a fixed speed camera.
        if "feu" in name:
            kind = "RED_LIGHT"
        elif "niveau" in name:
            kind = "LEVEL_CROSSING"
        elif "chantier" in name:
            kind = "WORKZONE"
        elif "mobile" in name:
            kind = "MOBILE"
        elif "tron" in name:
            kind = "SECTION_START" if "debut" in name or "début" in name else "SECTION_END"
        elif "discrimin" in name:
            kind = "DISCRIMINANT"
        else:
            kind = "FIXED"
        try:
            pos = (float(r["lat"]), float(r["lng"]))
        except (KeyError, TypeError, ValueError):
            continue
        # No limit from a radar Lufop names discriminant: the cars' or the lorries', it does not say.
        limit = limit_kmh(r.get("vitesse")) if kind not in ("RED_LIGHT", "LEVEL_CROSSING", "DISCRIMINANT") else None
        item = {"id": f"lufop-{rid}", "pos": pos, "type": kind, "limit": limit, "dir": None,
                "azimut": speed(r.get("azimut")), "flash": (r.get("flash") or "").strip() or "-"}
        if kind == "MOBILE":
            item["at"] = lufop_time(r.get("update"))  # the app ignores stale mobile reports
        items.append(item)
    # Names without digits ("Radar Fixe 90" → "Radar Fixe"): shows which kinds Lufop really holds,
    # without publishing the base itself.
    kinds = Counter(re.sub(r"\s*\d+.*$", "", r.get("name") or "?").strip() for r in json.load(open(path))["radars"].values())
    summary(["### Noms Lufop", "| nom | radars |", "|---|---|"] + [f"| {k} | {v} |" for k, v in kinds.most_common(25)])
    return items


def merge_official(gouv, sr):
    """data.gouv list + Sécurité routière map. Same id (or same type within MERGE_M) = same radar;
    the map adds its newer radars, the section lengths ("end_len", used only without a start) and
    each radar's "from A to B" ("dirtext").
    The list gives a discriminant radar its heavy-vehicle limit (fr-12016: 80 where the map says
    "Vitesse VL 110"): dropped for the map's car limit. Without it the radar keeps no limit (OSM may
    give one: its camera limit is the cars'; else the app takes the road's), never a too low one that
    says "Ralentis" for nothing.
    Both file the compact urban radars under one type, speed and red light alike: the one numbered
    like the crossing radars (FE…) and given no speed watches a red light (each of the 20 the map
    details, 12/2026: "Vitesse VL 50" under a plain number, "Franchissement de feux" under FE…;
    113 of them were announced as speed cameras)."""
    for g in gouv:
        if g["type"] == "DISCRIMINANT":
            g["limit"] = None
    for r in gouv + sr:
        if r["type"] == "FIXED" and r["id"].startswith("fr-FE") and not r.get("limit"):
            r["type"] = "RED_LIGHT"
    by_id = {r["id"]: r for r in gouv}
    on_map = {r["id"] for r in sr}
    out = list(gouv)
    for r in sr:
        # Same type nearby, or a FIXED / DISCRIMINANT pair standing on the same spot (the list's type
        # wins): the same radar under a new id. Never a radar the map itself shows under its own id
        # (fr-FE121009 was lost in fr-FE121008, 47 m away: two red-light cameras of one crossroads).
        g = by_id.get(r["id"]) or min(
            (o for o in gouv if o["id"] not in on_map
             and distance(o["pos"], r["pos"]) <= (MERGE_M if o["type"] == r["type"] else SECTION_CAMERA_M)
             and family(o["type"]) == family(r["type"])),
            key=lambda o: distance(o["pos"], r["pos"]), default=None)
        if g is None:
            g = {k: v for k, v in r.items() if k != "len"}
            out.append(g)
        else:
            g["src"].append("sr")
            g["limit"] = g["limit"] or r.get("limit")
            if r.get("both") and g["type"] == "FIXED":
                g["both"] = True
            if r.get("dirtext"):
                g["dirtext"] = r["dirtext"]
        if g["type"] == "SECTION_END" and r.get("len"):
            g["end_len"] = r["len"]
    return out


def same_device(radar, kind, d):
    """An OSM or Lufop camera of [kind], d meters from [radar], is most likely that radar: within
    MERGE_M for the same kind of camera (speed; red light or level crossing; a section's camera, which
    OSM also tags as a plain one), on the very spot for another kind."""
    mine = radar["type"]
    alike = (family(mine) == family(kind) or mine in NON_SPEED and kind in NON_SPEED
             or mine in ("SECTION_START", "SECTION_END") and kind == "FIXED")
    return d <= (MERGE_M if alike else SPOT_M)


def device_of(near, kind):
    """The radar a camera of [kind] is, among [near] ((distance, index, radar) within MERGE_M): the
    nearest one it most likely is (same_device), else the nearest one. A camera of another kind
    30 to 80 m from a lone official radar is that radar under a wrong tag (OSM maps red-light and
    level-crossing cameras as plain speed cameras), not a speed camera the official list forgot:
    kept apart, it was announced twice."""
    near = sorted(near, key=lambda t: t[:2])
    return next((r for d, _, r in near if same_device(r, kind, d)), near[0][2] if near else None)


def camera_rank(radar, item):
    """Which of the OSM cameras around an official radar gives it its direction (smallest first): one
    whose relation says which way the traffic goes, best of all as the official text does; then the
    nearest."""
    said, sure = radar.get("said"), bool(item.get("sure"))
    contradicted = sure and said is not None and angle_diff(item["dir"], said) >= OTHER_WAY_DEG
    return (not sure, contradicted, distance(radar["pos"], item["pos"]))


def other_camera(radar, item):
    """An OSM camera merged into an official radar that surely measures another way than it: the
    other camera of a road watched both ways, or of a crossroads. Dropped with the radar's own, that
    way was driven without a word (fr-12553: two cameras 25 m apart, one per carriageway). A turret
    already alerts both ways of its road; a section's cameras go with their section."""
    if not item.get("sure") or radar["type"] in ("SECTION_START", "SECTION_END"):
        return False
    apart = angle_diff(item["dir"], radar["dir"])
    if radar.get("both") and radar["type"] in ("FIXED", "DISCRIMINANT"):
        apart = min(apart, 180 - apart)
    return apart > OTHER_CAMERA_DEG


def link_grouped_sections(osm, extra, nearby):
    """Keep the upstream camera's id, but announce it as the start of the confirmed section.
    Otherwise the app also announces a virtual start calculated from the official length."""
    linked = [c for c in osm if c.get("group_ends")]
    if not linked:
        return
    cameras = {c["id"]: c for c in osm if "id" in c}
    starts = {c["id"]: c for c in extra if c["type"] == "FIXED"}
    matches = {}
    for camera in linked:
        peers = set(camera["group_ends"])
        if len(peers) != 1 or not camera["limit"]:
            continue
        start, peer = starts.get(f"osm-n{camera['id']}"), cameras.get(peers.pop())
        if not start or not peer or peer["type"] != "FIXED" or peer["limit"] != camera["limit"]:
            continue
        ends = [e for e in nearby(peer["pos"], MERGE_M) if e["type"] == "SECTION_END"]
        if len(ends) != 1:
            continue
        end = ends[0]
        length = end.get("end_len")
        heading = bearing(start["pos"], peer["pos"])
        if (end.get("has_start") or not length or length < 200 or end["limit"] != camera["limit"]
                or abs(distance(start["pos"], peer["pos"]) - length) > MERGE_M
                or end.get("said") is None or angle_diff(end["said"], heading) > SAME_WAY_DEG
                or any(c.get("dir_sure") and angle_diff(c["dir"], heading) > SAME_WAY_DEG for c in (start, end))):
            continue
        matches.setdefault(end["id"], []).append((start, end, heading))
    for pairs in matches.values():
        if len(pairs) == 1:
            start, end, heading = pairs[0]
            start.update(type="SECTION_START", end=end["id"], len=end["end_len"], dir=heading, dir_sure=True)
            end["has_start"] = True


def merge(official_radars, osm, sections, lufop=(), places=None, inventories=None):
    """Without a town index, still distinguish a camera's look from the traffic direction."""
    cell = lambda p: (round(p[0] * 100), round(p[1] * 100))  # ~1 km buckets
    grid = {}
    for o in official_radars:
        grid.setdefault(cell(o["pos"]), []).append(o)
        said = text_heading(o["dirtext"], o["pos"], places) if places and o.get("dirtext") else None
        if said is not None:
            o["said"] = said

    def nearby(p, radius):
        c = cell(p)
        for di in (-1, 0, 1):
            for dj in (-1, 0, 1):
                for o in grid.get((c[0] + di, c[1] + dj), []):
                    if distance(o["pos"], p) <= radius:
                        yield o

    def official_for(item):
        return device_of(((distance(o["pos"], item["pos"]), k, o) for k, o in enumerate(nearby(item["pos"], MERGE_M))),
                         item["type"])

    # Radars only OSM or Lufop know, bucketed like the official ones; the list index breaks
    # distance ties the way a scan of the list in order would.
    extra, extra_grid = [], {}

    def add_extra(e):
        extra_grid.setdefault(cell(e["pos"]), []).append((len(extra), e))
        extra.append(e)

    def nearest_extra(item):
        c = cell(item["pos"])
        near = ((distance(e["pos"], item["pos"]), k, e) for di in (-1, 0, 1) for dj in (-1, 0, 1)
                for k, e in extra_grid.get((c[0] + di, c[1] + dj), []))
        return device_of(((d, k, e) for d, k, e in near if d <= MERGE_M), item["type"])

    def add_camera(k, item):
        add_extra({"id": f"osm-n{item['id']}" if "id" in item else f"osm-{k}", "pos": item["pos"], "type": item["type"],
                   "limit": item["limit"], "dir": item["dir"], "dir_sure": bool(item.get("sure")), "src": ["osm"]})

    cameras = {}  # official radar id -> (it, the OSM cameras around it whose direction is mapped)
    for k, item in enumerate(osm):
        match = official_for(item)
        if match:
            if item["dir"] is not None:
                cameras.setdefault(match["id"], (match, []))[1].append((k, item))
            match["limit"] = match["limit"] or item["limit"]
            match["src"].append("osm")
        else:
            add_camera(k, item)
    apart = 0
    for match, around in cameras.values():
        _, chosen = min(around, key=lambda c: camera_rank(match, c[1]))
        match.update(dir=chosen["dir"], dir_sure=bool(chosen.get("sure")))
        for k, item in around:
            if other_camera(match, item):
                add_camera(k, item)
                apart += 1
    summary([f"Caméras OSM gardées à part d'un radar officiel qui mesure l'autre sens : {apart}"])

    # Lufop last: fills limits, confirms, and adds what the others miss (mobile, roadwork…).
    # Its undocumented "azimut" is compared with the official headings (report only, not used yet).
    azimut_diffs = []
    by_flash = {}
    for item in lufop:
        match = official_for(item)
        if match is None:
            match = nearest_extra(item)
        if match:
            match["limit"] = match["limit"] or item["limit"]
            match["src"].append("lufop")
            if match.get("said") is not None and item.get("azimut") is not None:
                diff = angle_diff(item["azimut"], match["said"])
                azimut_diffs.append(diff)
                by_flash.setdefault(item["flash"], []).append(diff)
        else:
            add_extra({k: v for k, v in item.items() if k not in ("azimut", "flash")} | {"src": ["lufop"]})
    if azimut_diffs:
        share = lambda ds, test: f"{sum(1 for d in ds if test(d)) / len(ds):.0%}"
        same, opposite = lambda d: d <= SAME_WAY_DEG, lambda d: d >= OTHER_WAY_DEG
        summary([f"### Azimut Lufop contre le sens officiel (« de A vers B ») : {len(azimut_diffs)} radars comparés, "
                 f"{share(azimut_diffs, same)} dans le sens des voitures (±{SAME_WAY_DEG}°), {share(azimut_diffs, opposite)} à l'opposé. "
                 "Seuil pour s'en servir : 95 % d'un côté.",
                 "", "Par valeur de « flash » (si l'une donne le sens à coup sûr, elle tranche) :",
                 "| flash | radars | sens des voitures | opposé |", "|---|---|---|---|"]
                + [f"| {f} | {len(d)} | {share(d, same)} | {share(d, opposite)} |" for f, d in sorted(by_flash.items(), key=lambda kv: -len(kv[1]))])
    radars = official_radars + extra
    for k, s in enumerate(sections):
        chord = round(distance(s["from"], s["to"]))
        if chord < 200:
            continue
        # The road's direction at each camera when the extract gives it (osm_radars.json from before
        # it, or a camera off every road: the straight line, as the app's 50° tolerance takes most
        # sections; no direction would put a start on both carriageways, a false section each way).
        d = bearing(s["from"], s["to"])
        d_from = d if s.get("from_dir") is None else s["from_dir"]
        d_to = d if s.get("to_dir") is None else s["to_dir"]
        # Not an official end the map sends the other way: the section of the opposite carriageway.
        ends = [e for e in nearby(s["to"], 300) if e["type"] == "SECTION_END"
                and (e.get("said") is None or angle_diff(e["said"], d_to) < OTHER_WAY_DEG)]
        limit = s["limit"] or next((e["limit"] for e in ends if e["limit"]), None)
        # The official map's road length beats the straight line, always shorter than the road.
        length = max([chord] + [e["end_len"] for e in ends if e.get("end_len") and e["end_len"] <= chord * SECTION_LEN_MAX_RATIO])
        for e in ends:
            # The section's own direction, never the one of a camera standing nearby (the facing
            # camera's sent fr-20099 the other way: the average stopped 45 m after its start).
            e.update(dir=d_to, dir_sure=True, has_start=True)
        name = f"sec-r{s['id']}" if "id" in s else f"sec-{k}"
        end_id = ends[0]["id"] if len(ends) == 1 else None if ends else f"{name}-end"
        radars.append({"id": name, "pos": s["from"], "type": "SECTION_START", "end": end_id, "limit": limit, "dir": d_from, "dir_sure": True,
                       "len": length, "src": ["osm"]})
        if not ends:
            radars.append({"id": f"{name}-end", "pos": s["to"], "type": "SECTION_END", "limit": limit, "dir": d_to, "dir_sure": True,
                           "src": ["osm"]})
    link_grouped_sections(osm, extra, nearby)
    # A section end without a known start carries the section length: the app places the start on
    # the road behind it (and can pick up a section already under way).
    for r in radars:
        if r["type"] == "SECTION_END" and r.get("end_len") and not r.get("has_start"):
            r["len"] = r["end_len"]
    radars.extend(inventory_radars(inventories or {}))
    return directions(absorb_twins(radars))


def inventory_radars(inventories):
    # No measured traffic direction in these catalogues. Fold into mapped cameras first.
    for name in CAMERA_INVENTORIES:
        for key, lat, lon, limit in inventories.get(name, {}).get("rows", []):
            yield {"id": key, "pos": (lat, lon), "type": "FIXED", "limit": limit, "src": [name]}


def directions(radars):
    """Settles which way each radar measures, in place. An OSM camera's direction is where it looks:
    along the traffic when it flashes backs, against it when it flashes faces (a third of the
    official radars, measured). The official "from A to B" ("said", rough) tells which:
    - within SAME_WAY_DEG of it, the camera's direction is the traffic's ("dir");
    - beyond OTHER_WAY_DEG, it is turned round;
    - between, the camera looks across the road and only the text stays ("toward");
    - no camera direction: the text alone ("toward");
    - no text: a relation's direction is the traffic's already; a camera's look is kept as a line
      without a way ("axis": both ways of the roads along it are alerted, never a crossing road).
    A relation the text contradicts keeps no direction at all (both ways alerted). A turret radar
    ("both", from the official list's type) measures both ways whatever the text says: the line of
    its camera at most."""
    tally = Counter()
    for r in radars:
        d, said, sure = r.get("dir"), r.get("said"), r.get("dir_sure")
        if r.get("both") and r["type"] in ("FIXED", "DISCRIMINANT"):
            # A turret: the line of its camera when one is mapped, never a single way.
            r["dir"] = None
            if d is not None:
                r["axis"] = round(d % 180, 1)
            tally["radar tourelle ou urbain : les deux sens"] += 1
            continue
        if d is None:
            if said is not None:
                r["toward"] = said
                tally["sens du texte officiel seul"] += 1
            continue
        if said is None:
            if sure:
                tally["sens d'une relation ou d'un tronçon OSM"] += 1
            else:
                r["dir"], r["axis"] = None, round(d % 180, 1)
                tally["sens inconnu : axe de la caméra seul"] += 1
            continue
        diff = angle_diff(d, said)
        if sure:
            if diff >= OTHER_WAY_DEG:
                r["dir"] = None
                tally["relation OSM contredite par le texte officiel : aucun sens"] += 1
            else:
                tally["sens d'une relation ou d'un tronçon OSM"] += 1
        elif diff <= SAME_WAY_DEG:
            tally["caméra confirmée par le texte officiel"] += 1
        elif diff >= OTHER_WAY_DEG:
            r["dir"] = round((d + 180) % 360, 1)
            tally["caméra de face, retournée par le texte officiel"] += 1
        else:
            r["dir"], r["toward"] = None, said
            tally["caméra en travers : texte officiel seul"] += 1
    unread = sum(1 for r in radars if r.get("dirtext") and r.get("said") is None)
    summary(["### Sens des radars", "| | radars |", "|---|---|"] + [f"| {k} | {v} |" for k, v in tally.most_common()]
            + [f"| texte officiel non compris (rue, lieu-dit, pays) | {unread} |"])
    return radars


def family(kind):
    return FAMILY.get(kind, kind)


def twin_of(a, b):
    """[b] (an extra source) is the same camera as [a]: same kind of camera close by, directions not
    opposed (nor apart, when both are sure); or a plain speed camera standing on a section camera."""
    d = distance(a["pos"], b["pos"])
    sections = ("SECTION_START", "SECTION_END")
    if a["type"] in sections and b["type"] == "FIXED":
        return d <= SECTION_CAMERA_M
    # Brussels also lists combined red-light/speed cameras. Preserve a known light.
    if b["src"] == ["bxl"] and a["type"] == "RED_LIGHT":
        return d <= TWIN_M
    if b["src"] == ["sct"] and family(a["type"]) == "FIXED" and a.get("limit") == b.get("limit"):
        return d <= SCT_TWIN_M
    if family(a["type"]) != family(b["type"]) or d > TWIN_M:
        return False
    # The official text sends its radar another way than this camera (a turret measures both).
    if (a.get("dir") is None and a.get("said") is not None and not a.get("both")
            and b.get("dir_sure") and angle_diff(a["said"], b["dir"]) > 90):
        return False
    if a.get("dir") is not None and b.get("dir") is not None:
        return angle_diff(a["dir"], b["dir"]) <= (OTHER_CAMERA_DEG if a.get("dir_sure") and b.get("dir_sure") else 90)
    return True


def absorb_twins(radars):
    """Folds the extras (OSM, Lufop) that duplicate a radar kept before them: one camera, one
    alert, with the trusted source's type and limit. Official radars are never removed."""
    official = lambda r: bool({"gouv", "sr"} & set(r["src"])) or r["id"].startswith("sec-")
    ordered = sorted(radars, key=lambda r: not official(r))
    cell = lambda p: (round(p[0] * 100), round(p[1] * 100))
    grid, kept, absorbed = {}, [], 0
    for r in ordered:
        c = cell(r["pos"])
        twin = None
        if not official(r):
            near = (k for di in (-1, 0, 1) for dj in (-1, 0, 1) for k in grid.get((c[0] + di, c[1] + dj), []))
            twin = min((k for k in near if twin_of(k, r)), key=lambda k: distance(k["pos"], r["pos"]), default=None)
        if twin is None:
            kept.append(r)
            grid.setdefault(c, []).append(r)
            continue
        absorbed += 1
        twin["src"] = twin["src"] + [s for s in r["src"] if s not in twin["src"]]
        if twin["type"] not in ("SECTION_START", "SECTION_END") and (
                "sct" not in r["src"] or distance(twin["pos"], r["pos"]) <= MERGE_M):
            twin["limit"] = twin.get("limit") or r.get("limit")
        if twin.get("dir") is None and r.get("dir") is not None:
            twin.update(dir=r["dir"], dir_sure=bool(r.get("dir_sure")))
    summary([f"Doublons entre sources fondus : {absorbed}"])
    return kept


def france_tiles(path):
    """(i, j) of the 0.5° French road tiles listed by the data release manifest; None when unreadable."""
    try:
        with open(path, encoding="utf-8") as f:
            names = json.load(f)["tiles"]
    except (OSError, ValueError, KeyError, TypeError):
        return None
    tiles = set()
    for name in names:
        m = re.fullmatch(r"roads_(-?\d+)_(-?\d+)\.json\.gz", name)
        if m:
            tiles.add((int(m.group(1)), int(m.group(2))))
    return tiles or None


def in_france(lat, lon, tiles):
    """In a French road tile or one of its neighbours (border roads, both sides)."""
    i, j = math.floor(lat * 2), math.floor(lon * 2)
    return any((i + di, j + dj) in tiles for di in (-1, 0, 1) for dj in (-1, 0, 1))


def flag(args, name):
    """Value of --name in args (removed from them), or None."""
    if name not in args:
        return None
    k = args.index(name)
    value = args[k + 1] if k + 1 < len(args) else None
    del args[k:k + 2]
    return value


def write_pack(radars, zones, gouv_url, out, inventories=None):
    doc = {
        "v": 1,
        "generated": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "sources": {"gouv": gouv_url, "sr": "https://radars.securite-routiere.gouv.fr",
                    "osm": "OpenStreetMap contributors (ODbL)", "lufop": "Lufop"},
        "radars": [
            {k: v for k, v in {
                "id": r["id"], "lat": round(r["pos"][0], 6), "lon": round(r["pos"][1], 6), "type": r["type"],
                "limit": r.get("limit"), "dir": r.get("dir"), "toward": r.get("toward"), "axis": r.get("axis"),
                "len": r.get("len"), "end": r.get("end"), "at": r.get("at"),
                "src": "+".join(sorted(set(r["src"]))),
            }.items() if v is not None}
            for r in radars
        ],
        # Control itineraries: flat [lat, lon, lat, lon, ...] polylines, like the road tiles.
        "zones": [
            {"id": z["id"], "kind": "ITINERARY", "pts": [round(c, 5) for p in z["pts"] for c in p]}
            for z in zones
        ],
    }
    for name in CAMERA_INVENTORIES:
        if inventories and name in inventories and any(name in r["src"] for r in radars):
            doc["sources"][name] = inventories[name]["credit"]
    with open(out, "w", encoding="utf-8") as f:
        json.dump(doc, f, separators=(",", ":"))
    by_src = Counter(r["src"] for r in doc["radars"])
    by_type = Counter(r["type"] for r in doc["radars"])
    with_dir = sum(1 for r in doc["radars"] if "dir" in r or "toward" in r)
    zone_km = sum(sum(distance(a, b) for a, b in zip(z["pts"], z["pts"][1:])) for z in zones) / 1000
    summary(
        [f"### {os.path.basename(out)} : {len(doc['radars'])} radars, {with_dir} avec sens, "
         f"{sum(1 for r in doc['radars'] if r['type'] == 'SECTION_END' and 'len' in r)} fins de tronçon sans début avec longueur, "
         f"{len(zones)} itinéraires de contrôle ({zone_km:.0f} km)", "| source | radars |", "|---|---|"]
        + [f"| {k} | {v} |" for k, v in by_src.most_common()]
        + ["", "| type | radars |", "|---|---|"]
        + [f"| {k} | {v} |" for k, v in by_type.most_common()]
    )


def main():
    args = sys.argv[1:]
    france_path = flag(args, "--france")
    abroad_out = flag(args, "--abroad")
    osm_abroad = flag(args, "--osm-abroad")
    sources_path = flag(args, "--sources")
    tiles = france_tiles(france_path) if france_path else None
    if france_path and tiles is None:
        # Without it, radars.json would take all of Europe.
        sys.exit(f"::error::{france_path} absent ou illisible : liste des tuiles de France inconnue")
    sys.argv = [sys.argv[0]] + args
    mode = sys.argv[1]
    if mode == "osm":
        elements, places = osm_elements(sys.argv[2], sys.argv[4] if len(sys.argv) > 4 else None)
        items, sections = osm_items(elements)
        with open(sys.argv[3], "w", encoding="utf-8") as f:
            json.dump({"generated": datetime.now(timezone.utc).isoformat(timespec="seconds"),
                       "items": items, "sections": sections, "places": places}, f, separators=(",", ":"), ensure_ascii=False)
        print(f"OSM : {len(items)} radars ({sum(1 for i in items if i.get('sure'))} avec le sens des voitures, "
              f"{sum(1 for i in items if i['dir'] is not None and not i.get('sure'))} avec le regard de la caméra), "
              f"{len(sections)} tronçons, {len(places)} villes et villages")
    elif mode == "merge":
        osm = json.load(open(sys.argv[2]))
        items = [{**i, "pos": tuple(i["pos"]), "limit": limit_kmh(i["limit"])} for i in osm["items"]]
        sections = [{**x, "from": tuple(x["from"]), "to": tuple(x["to"])} for x in osm["sections"]]
        if osm_abroad and os.path.exists(osm_abroad):
            # The neighbours' cameras, same step on their extracts; a border camera is in both.
            more = json.load(open(osm_abroad))
            known = {i["id"] for i in items if "id" in i}
            added = [{**i, "pos": tuple(i["pos"]), "limit": limit_kmh(i["limit"])} for i in more["items"] if i.get("id") not in known]
            known = {x["id"] for x in sections if "id" in x}
            sections += [{**x, "from": tuple(x["from"]), "to": tuple(x["to"])} for x in more["sections"] if x.get("id") not in known]
            items += added
            print(f"OSM des pays voisins ({more.get('generated', '?')}) : {len(added)} radars de plus")
        gouv, gouv_url, sr, zones = official_sources(sys.argv[5] if len(sys.argv) > 5 else None)
        from road_sources import read
        inventories = read(sources_path)
        radars = merge(merge_official(gouv, sr), items, sections, lufop_items(sys.argv[3]), place_index(osm.get("places")),
                       inventories)
        if tiles and abroad_out:
            home = [r for r in radars if in_france(r["pos"][0], r["pos"][1], tiles)]
            write_pack(home, zones, gouv_url, sys.argv[4], inventories)
            write_pack([r for r in radars if not in_france(r["pos"][0], r["pos"][1], tiles)], [], gouv_url, abroad_out, inventories)
        else:
            write_pack(radars, zones, gouv_url, sys.argv[4], inventories)
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
