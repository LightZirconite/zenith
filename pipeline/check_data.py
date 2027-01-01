#!/usr/bin/env python3
"""Last look at the data before it is published: every phone fetches it by itself, and a radar
missing or facing the wrong way is a flash. Refuses (exit 1, one "::error::" line per reason) what
no ordinary week explains; what is online then simply stays.

Usage:
  check_data.py radars <previous radars.json> <radars.json> --france <manifest.json>
      [--abroad <radars_abroad.json> --previous-abroad <previous.json>]
  check_data.py osm <previous.json> <osm_radars.json | osm_abroad.json> [--abroad]
  check_data.py tiles <previous manifest.json> <manifest.json>

Two kinds of tests, because a comparison alone is blind twice over: to a previous file that went
missing, and to small losses adding up week after week.
- Against the previous file, radar by radar (counterparts): what vanished in all, of one kind, in
  one area (a region or a country lost is 5 % of the total: invisible in it), and among the radars
  still there, how many turned round or changed limit.
- Against floors (FLOORS), about three quarters of what was online on 22/12/2026.
"""
import json
import math
import os
import sys
from collections import Counter

from build_radars import OFFICIAL_TYPES, angle_diff, distance, family, flag, france_tiles, in_france, summary, valid_point, valid_zone

# Shares lost beyond which a file is refused.
MAX_LOSS = 0.10
MAX_KIND_LOSS = 0.20
MAX_SMALL_KIND_LOSS = 0.40
MAX_AREA_LOSS = 0.35
MAX_CHANGED = 0.05  # radars turned round, limits changed: a handful a week
MAX_SENSE_LOSS = 0.20  # radars whose direction is no longer known at all
BIG_KIND = 200
SMALL_KIND = 30
AREA_MIN = 40  # radars in an area of 1° by 1° (about 110 by 80 km) for its losses to mean something
CHANGED_MIN = 20
MAX_MEAN_SHIFT = 3  # km/h, average limit of the roads that have one
# The same camera, whatever its id has become (as TWIN_M in build_radars.py).
SAME_M = 150
MOBILE_TYPES = {"MOBILE", "MOBILE_VEHICLE", "POLICE"}
RADAR_TYPES = set(OFFICIAL_TYPES.values()) | MOBILE_TYPES | {"WORKZONE", "SECTION_START"}

FLOORS = {
    "france": {"radars": 8_000, "FIXED": 5_000, "RED_LIGHT": 900, "DISCRIMINANT": 400, "SECTION_END": 180,
               "LEVEL_CROSSING": 50, "itinéraires de contrôle": 350},
    "abroad": {"radars": 22_000, "FIXED": 18_000, "RED_LIGHT": 2_800},
    "osm": {"caméras": 3_000, "caméras au sens sûr": 1_700, "tronçons": 25, "villes": 30_000},
    "osm_abroad": {"caméras": 14_000, "caméras au sens sûr": 6_000, "tronçons": 450},
    "tiles": {"tuiles": 300, "segments": 5_000_000, "segments à limite connue": 2_000_000},
}
# The manifest's "counts" (TileWriter in build_roads.py), as the report names them.
TILE_COUNTS = {"segments": "segments", "limited": "segments à limite connue", "hazards": "dangers", "junctions": "carrefours",
               "tunnels": "segments en tunnel", "patrols": "segments des voitures radar"}


class Verdict:
    """Reasons to refuse one file, all of them: the log must tell the whole story at once."""

    def __init__(self, name):
        self.name = name
        self.reasons = []

    def loss(self, what, before, lost, limit):
        if before and lost > before * limit:
            self.reasons.append(f"{what} : {lost} perdus sur {before} (plus de {limit:.0%})")

    def changed(self, what, common, changed):
        if changed >= CHANGED_MIN and changed > common * MAX_CHANGED:
            self.reasons.append(f"{what} : {changed} sur {common} (plus de {MAX_CHANGED:.0%})")

    def floors(self, which, counts):
        for what, least in FLOORS[which].items():
            if counts.get(what, 0) < least:
                self.reasons.append(f"{what} : {counts.get(what, 0)}, jamais moins de {least} attendus")


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def load_previous(path):
    """What is online now, or None (said out loud: the floors alone then judge)."""
    if path and os.path.exists(path):
        return load(path)
    print(f"::warning::Pas de version précédente ({path}) : seuls les nombres minimaux sont contrôlés.")
    return None


def missing(old, new):
    """The items of [old] with nothing left in their place in [new]: items are (id, position, kind).
    By id first, then any of the same kind within SAME_M (an id changes with its source)."""
    cell = lambda p: (round(p[0] * 100), round(p[1] * 100))  # ~1 km buckets
    by_id, grid = {}, {}
    for item in new:
        by_id[item[0]] = item
        grid.setdefault(cell(item[1]), []).append(item)

    def found(item):
        rid, pos, kind = item
        same = by_id.get(rid)
        if same and same[2] == kind and distance(same[1], pos) <= SAME_M:
            return True
        i, j = cell(pos)
        return any(o[2] == kind and distance(o[1], pos) <= SAME_M
                   for di in (-1, 0, 1) for dj in (-1, 0, 1) for o in grid.get((i + di, j + dj), []))

    return [item for item in old if not found(item)]


def compare(verdict, old, new):
    """Losses in all, by kind and by area; returns the total for the report."""
    lost = missing(old, new)
    verdict.loss("radars", len(old), len(lost), MAX_LOSS)
    gone = Counter(kind for _, _, kind in lost)
    for kind, n in Counter(kind for _, _, kind in old).items():
        if kind is not None and n >= SMALL_KIND:
            verdict.loss(f"radars {kind}", n, gone[kind], MAX_KIND_LOSS if n >= BIG_KIND else MAX_SMALL_KIND_LOSS)
    area = lambda p: (math.floor(p[0]), math.floor(p[1]))
    gone = Counter(area(pos) for _, pos, _ in lost)
    for (i, j), n in sorted(Counter(area(pos) for _, pos, _ in old).items()):
        if n >= AREA_MIN:
            verdict.loss(f"zone de latitude {i} à {i + 1}, longitude {j} à {j + 1}", n, gone[(i, j)], MAX_AREA_LOSS)
    return len(lost)


def check_pack(verdict, which, previous, current, ids, ends, keep):
    """One published pack of radars against the previous one."""
    invalid = 0
    for r in current["radars"]:
        if not isinstance(r, dict):
            invalid += 1
            continue
        rid = r.get("id")
        if (not isinstance(rid, str) or not rid.strip() or rid in ids or
                not isinstance(r.get("type"), str) or r["type"] not in RADAR_TYPES or
                not valid_point(r.get("lat"), r.get("lon")) or
                sum(k in r for k in ("dir", "toward", "axis")) > 1 or
                any(key in r and not (type(r[key]) in (int, float) and 0 <= r[key] <= maximum)
                    for key, maximum in (("dir", 360), ("toward", 360), ("axis", 180))) or
                ("len" in r and not (type(r["len"]) in (int, float) and math.isfinite(r["len"]) and r["len"] > 0)) or
                ("limit" in r and not (type(r["limit"]) is int and 5 <= r["limit"] <= 130))):
            invalid += 1
        else:
            ids.add(rid)
        if "end" in r and (r.get("type") != "SECTION_START" or not isinstance(r["end"], str) or r["end"] not in ends):
            verdict.reasons.append(f"{rid} : fin de tronçon absente ou invalide")
    if invalid:
        verdict.reasons.append(f"{invalid} radars avec identifiant en double ou données invalides")
        return [f"{invalid} radars invalides"]
    zone_ids = set()
    for zone in current.get("zones", []):
        if not isinstance(zone, dict):
            invalid += 1
            continue
        zid, pts = zone.get("id"), zone.get("pts")
        if (not isinstance(zid, str) or not zid.strip() or zid in zone_ids or not isinstance(pts, list) or
                len(pts) % 2 or not valid_zone(list(zip(pts[::2], pts[1::2])))):
            invalid += 1
        else:
            zone_ids.add(zid)
    if invalid:
        verdict.reasons.append(f"{invalid} itinéraires de contrôle en double ou invalides")
    # Reports of mobile radars come and go by nature.
    listed = lambda doc: [r for r in doc["radars"] if r["type"] not in MOBILE_TYPES and keep(r)]
    items = lambda rs: [(r["id"], (r["lat"], r["lon"]), family(r["type"])) for r in rs]
    new, zones = listed(current), len(current.get("zones", []))
    counts = Counter(r["type"] for r in new)
    verdict.floors(which, {**counts, "radars": len(new), "itinéraires de contrôle": zones})
    if previous is None:
        return [f"{len(new)} radars, sans version précédente"]
    old, old_zones = listed(previous), len(previous.get("zones", []))
    lost = compare(verdict, items(old), items(new))
    verdict.loss("itinéraires de contrôle", old_zones, old_zones - zones, MAX_KIND_LOSS)

    now = {r["id"]: r for r in new}
    pairs = [(r, now[r["id"]]) for r in old if r["id"] in now]
    facing = [(a["dir"], b["dir"]) for a, b in pairs if "dir" in a and "dir" in b]
    turned = sum(1 for a, b in facing if angle_diff(a, b) > 90)
    verdict.changed("radars retournés", len(facing), turned)
    sensed = lambda r: any(k in r for k in ("dir", "toward", "axis"))
    before = sum(1 for a, _ in pairs if sensed(a))
    verdict.loss("radars au sens connu", before, sum(1 for a, b in pairs if sensed(a) and not sensed(b)), MAX_SENSE_LOSS)
    limited = [(a["limit"], b.get("limit")) for a, b in pairs if "limit" in a]
    changed = sum(1 for a, b in limited if b is not None and a != b)
    verdict.changed("limites changées", len(limited), changed)
    verdict.loss("limites de vitesse", len(limited), sum(1 for _, b in limited if b is None), MAX_LOSS)
    return [f"{len(old)} → {len(new)} radars, {lost} sans remplaçant",
            f"{turned} retournés sur {len(facing)}, {changed} limites changées sur {len(limited)}",
            f"{old_zones} → {zones} itinéraires de contrôle"]


def check_radars(previous, current, manifest, previous_abroad=None, abroad=None):
    tiles = france_tiles(manifest)
    if tiles is None:
        sys.exit(f"::error::{manifest} absent ou illisible : liste des tuiles de France inconnue")
    # The previous pack may still hold radars now published apart.
    home = lambda r: in_france(r["lat"], r["lon"], tiles)
    packs = [("france", current, previous, load(current), home)]
    if abroad:
        packs.append(("abroad", abroad, previous_abroad, load(abroad), lambda r: True))
    # A border may split a pair of cameras between the two files.
    ends = {r["id"] for _, _, _, doc, _ in packs for r in doc["radars"]
            if isinstance(r, dict) and r.get("type") == "SECTION_END" and isinstance(r.get("id"), str)}
    ids, verdicts = set(), []
    for which, path, old, doc, keep in packs:
        verdict = Verdict(os.path.basename(path))
        report(verdict, check_pack(verdict, which, load_previous(old), doc, ids, ends, keep))
        verdicts.append(verdict)
    return verdicts


def check_osm(previous, current, abroad=False):
    """The cameras read from OSM (step "osm" of build_radars.py), in France or next door."""
    verdict = Verdict(os.path.basename(current))
    count = lambda doc: {"caméras": len(doc["items"]), "caméras au sens sûr": sum(1 for i in doc["items"] if i.get("sure")),
                         "tronçons": len(doc["sections"]), "villes": len(doc.get("places") or [])}
    new, old = load(current), load_previous(previous)
    counts = count(new)
    verdict.floors("osm_abroad" if abroad else "osm", counts)
    lines = [", ".join(f"{n} {what}" for what, n in counts.items())]
    if old:
        items = lambda doc: [(i.get("id"), tuple(i["pos"]), None) for i in doc["items"]]
        lost = compare(verdict, items(old), items(new))
        before = count(old)
        for what in FLOORS["osm_abroad" if abroad else "osm"]:
            if what != "caméras":
                verdict.loss(what, before[what], before[what] - counts[what], MAX_KIND_LOSS)
        lines.append(f"{lost} caméras sans remplaçante sur {before['caméras']}")
    report(verdict, lines)
    return [verdict]


def check_tiles(previous, current):
    """The road tiles, by their manifest (write_manifest in build_roads.py)."""
    verdict = Verdict("tuiles de routes")
    new, old = load(current), load_previous(previous)
    named = lambda doc: {label: doc["counts"][key] for key, label in TILE_COUNTS.items() if key in doc.get("counts", {})}
    tiles, counts = new["tiles"], named(new)
    verdict.floors("tiles", {**counts, "tuiles": len(tiles)})
    lines = [f"{len(tiles)} tuiles, {sum(tiles.values()) // 1_000_000} Mo, " + ", ".join(f"{n} {what}" for what, n in counts.items()),
             f"limite moyenne : {new['mean_kmh']} km/h"]
    if old:
        # Small ones hold a border road or two: they come and go.
        for name, size in old["tiles"].items():
            if size >= 20_000 and tiles.get(name, 0) < size * (1 - MAX_AREA_LOSS):
                verdict.reasons.append(f"{name} : {size} → {tiles.get(name, 0)} octets")
        total = sum(old["tiles"].values())
        verdict.loss("octets", total, total - sum(tiles.values()), MAX_LOSS)
        for what, n in named(old).items():
            # The radar cars have their own fallback: without their files, tiles go without them.
            if what != TILE_COUNTS["patrols"]:
                verdict.loss(what, n, n - counts.get(what, 0), MAX_LOSS if what in FLOORS["tiles"] else MAX_KIND_LOSS)
        if abs(new["mean_kmh"] - old.get("mean_kmh", new["mean_kmh"])) > MAX_MEAN_SHIFT:
            verdict.reasons.append(f"limite moyenne des routes : {old['mean_kmh']} → {new['mean_kmh']} km/h")
    report(verdict, lines)
    return [verdict]


def report(verdict, lines):
    summary([f"### Contrôle de {verdict.name} : " + ("refusé" if verdict.reasons else "accepté")] + [f"- {line}" for line in lines]
            + [f"- **{r}**" for r in verdict.reasons])


def main():
    args = sys.argv[1:]
    manifest, abroad, previous_abroad = flag(args, "--france"), None, None
    if args[:1] == ["radars"]:
        abroad, previous_abroad = flag(args, "--abroad"), flag(args, "--previous-abroad")
        verdicts = check_radars(args[1], args[2], manifest, previous_abroad, abroad)
    elif args[:1] == ["osm"]:
        verdicts = check_osm(args[1], args[2], abroad="--abroad" in args)
    elif args[:1] == ["tiles"]:
        verdicts = check_tiles(args[1], args[2])
    else:
        sys.exit(__doc__)
    refused = [f"::error::{v.name}, publication refusée : {r}" for v in verdicts for r in v.reasons]
    if refused:
        print("\n".join(refused))
        sys.exit(1)


if __name__ == "__main__":
    main()
