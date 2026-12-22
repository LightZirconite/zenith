#!/usr/bin/env python3
"""Roads the private radar cars keep driving, and when, from the official open data.

The Interior Ministry publishes every speed measured by the privately driven radar cars
("voitures radars à conduite externalisée", data.gouv.fr, Licence Ouverte), each with its place
and its time. Nobody publishes where the cars are today; but their routes and hours are set by the
prefects and repeat, so the places they measured at, again and again, say where and when one is
likely. This script reads the files of the last two years in the dataset (hundreds of megabytes
each, streamed; two, so that a year only begun still gives 365 days), looks at the last 365 days
of data, and keeps:

- "cells": the ~1 km cells where a car is likely enough at some hours of the week, each with those
  hours and week days: bit b (0 to 7) for the 3-hour block b of the day, bit 8 + d for the week day
  d (Monday first), Paris time. A week day counts when the cars come at least `day_share` times as
  often as on an even week; a block, when a car came through in at least `chance` of the blocks of
  those days. How often is what counts, not when: "seen now and then in the afternoon" is true of
  nearly every main road and tells the driver nothing;
- "points": the ~15 m cells of those where a car measured, for the geometry (which road, not the
  one beside), in at least `point_months` different months: a street taken once is left out.

build_roads.py then marks the road segments that run through those points (PatrolGrid.mask_of)
and writes them to the tiles' "patrols" list; the app says "Voiture radar possible" on them at
those hours (core PatrolWatch).

The files' layout is not documented where this was written: the columns are found from their
content (a date and time, a position as "lat lon" in one field or as two numbers), whatever the
separator, the order and the header. A file where fewer than 90 % of the rows read is refused.

The result is kept on the data release with the list of files it came from: the files are read
again only when the dataset (or a rule below) changes.

Usage:
  build_patrols.py fetch <patrols.json.gz> [--previous <patrols.json.gz of the release>]
  build_patrols.py local <patrols.json.gz> <file.csv> [...]
"""
import csv
import datetime
import gzip
import io
import json
import math
import re
import sys
import time
import urllib.request

DATASET = "https://www.data.gouv.fr/api/1/datasets/619f8727e07d975a56664c61/"
USER_AGENT = "Zenith (+https://github.com/LightZirconite/zenith)"

# Changing a rule makes the next run read the files again.
RULES = {
    "v": 2,
    "years": 2,  # the last years of files read
    "chance": 0.10,  # a car came through the ~1 km cell in this share of the 3-hour blocks said
    "day_share": 0.8,  # a week day counts from this many times its even share (1/7) of the days
    "even_days": 30,  # evenly spread days added to a cell's own: a few days make no habit
    "point_months": 2,  # different months a ~15 m point was measured in
}
WINDOW = 365  # days of data looked at, back from the last one
MONTH = 31  # days of the "months" of the points

FINE_LAT = 1.35e-4  # ~15 m
FINE_LON = 1.95e-4  # ~15 m at 46° N
MED_LAT = 0.01  # ~1.1 km
MED_LON = 0.015
LON0 = 20.0  # added to longitudes so that columns stay positive
SHIFT = 1 << 20  # cell key = row * SHIFT + column
BOX = (41.0, 51.6, -5.6, 9.9)  # mainland France; a rare GPS error lands outside
DAY0 = datetime.date(2020, 1, 1).toordinal()  # a Wednesday: weekday = (day + 2) % 7
SAMPLE_M = 20  # a segment is sampled this often
COVER = 0.6  # share of a segment's samples that must be on the cars' points

DT_ISO = re.compile(r"^\s*(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):\d{2}")
DT_FR = re.compile(r"^\s*(\d{2})/(\d{2})/(\d{4})[T ](\d{2}):\d{2}")
D_ISO = re.compile(r"^\s*\d{4}-\d{2}-\d{2}\s*$")
D_FR = re.compile(r"^\s*\d{2}/\d{2}/\d{4}\s*$")
T_ONLY = re.compile(r"^\s*\d{2}:\d{2}(:\d{2}(\.\d+)?)?\s*$")
ZONE = re.compile(r"(Z|[+-]\d{2}:?\d{2})\s*$")
PAIR = re.compile(r"^\s*(?:POINT\s*\(\s*)?(-?\d+\.\d+)[\s,;]+(-?\d+\.\d+)\s*\)?\s*$", re.IGNORECASE)
NUMBER = re.compile(r"^\s*-?\d+[.,]\d{3,}\s*$")  # a coordinate, not a speed: decimals


def fine_key(lat, lon):
    return int(lat / FINE_LAT) * SHIFT + int((lon + LON0) / FINE_LON)


def med_key(lat, lon):
    return int(lat / MED_LAT) * SHIFT + int((lon + LON0) / MED_LON)


def paris_offset_h(utc):
    """Hours Paris adds to UTC: 2 from the last Sunday of March to that of October, 01:00 UTC."""
    def last_sunday(month):
        d = datetime.datetime(utc.year, month, 31, 1)
        return d - datetime.timedelta(days=(d.weekday() + 1) % 7)
    return 2 if last_sunday(3) <= utc < last_sunday(10) else 1


def in_france(lat, lon):
    return BOX[0] <= lat <= BOX[1] and BOX[2] <= lon <= BOX[3]


def is_header(row):
    """A first row of names: no date, no time, no coordinate in it."""
    return not any(p.match(field) for field in row for p in (DT_ISO, DT_FR, D_ISO, D_FR, NUMBER, PAIR))


class Layout:
    """Where the time and the position are in a file's rows, found from a sample of them."""

    def __init__(self, rows, header):
        width = max(len(r) for r in rows)
        need = 0.9 * len(rows)

        def share(col, test):
            return sum(1 for r in rows if col < len(r) and test(r[col]))

        def named(col, *words):
            return header is not None and col < len(header) and any(w in header[col].lower() for w in words)

        cols = range(width)
        self.when = self.day = self.time = None
        for pattern in (DT_ISO, DT_FR):
            found = [c for c in cols if share(c, pattern.match) >= need]
            if found:
                self.when, self.pattern = found[0], pattern
                break
        if self.when is None:
            for pattern, full in ((D_ISO, DT_ISO), (D_FR, DT_FR)):
                days = [c for c in cols if share(c, pattern.match) >= need]
                times = [c for c in cols if share(c, T_ONLY.match) >= need]
                if days and times:
                    self.day, self.time, self.pattern = days[0], times[0], full
                    break
        if self.when is None and self.day is None:
            raise ValueError("aucune colonne de date et d'heure reconnue")
        last = max(c for c in (self.when, self.day, self.time) if c is not None)
        zones = [ZONE.search(self.text(r)) for r in rows if last < len(r)]
        self.zoned = sum(1 for z in zones if z) >= need
        self.utc = self.zoned and all(z is None or z.group(1) == "Z" for z in zones)

        def pair_of(value):
            m = PAIR.match(value)
            if not m:
                return None
            a, b = float(m.group(1)), float(m.group(2))
            return (a, b) if in_france(a, b) else (b, a) if in_france(b, a) else None

        self.pair = self.lat = self.lon = None
        pairs = [c for c in cols if share(c, pair_of) >= need]
        if pairs:
            self.pair = pairs[0]
            first = [PAIR.match(r[self.pair]) for r in rows if self.pair < len(r)]
            lat_first = sum(1 for m in first if m and in_france(float(m.group(1)), float(m.group(2))))
            self.lat_first = lat_first >= len(rows) / 2
        else:
            def coordinate(lo, hi):
                def test(value):
                    return bool(NUMBER.match(value)) and lo <= float(value.replace(",", ".")) <= hi
                return test
            lats = [c for c in cols if share(c, coordinate(BOX[0], BOX[1])) >= need]
            lons = [c for c in cols if share(c, coordinate(BOX[2], BOX[3])) >= need]
            # Named columns first; else the only ones that fit.
            lats.sort(key=lambda c: not named(c, "lat", "y_"))
            lons.sort(key=lambda c: not named(c, "lon", "lng", "x_"))
            lons = [c for c in lons if not lats or c != lats[0]]
            if not lats or not lons:
                raise ValueError("aucune position reconnue (ni « lat lon », ni deux colonnes)")
            self.lat, self.lon = lats[0], lons[0]
        self.comma = any("," in r[c] for r in rows for c in (self.lat, self.lon) if c is not None and c < len(r))
        self.slots = {}

    def text(self, row):
        return row[self.when] if self.when is not None else row[self.day].strip() + "T" + row[self.time].strip()

    def describe(self):
        when = f"colonne {self.when}" if self.when is not None else f"colonnes {self.day} + {self.time}"
        zone = "UTC" if self.utc else "avec décalage" if self.zoned else "sans fuseau : lue comme l'heure de Paris"
        where = (f"colonne {self.pair} (« {'lat lon' if self.lat_first else 'lon lat'} »)" if self.pair is not None
                 else f"colonnes {self.lat} (lat) et {self.lon} (lon)")
        return f"date et heure : {when} ({zone}) ; position : {where}"

    def slot(self, row):
        """(day since DAY0, 3-hour block) in Paris time; one parse per hour of the files."""
        text = self.text(row)
        key = text[:13] + text[-6:] if self.zoned and not self.utc else text[:13]
        hit = self.slots.get(key)
        if hit is None:
            m = self.pattern.match(text)
            if not m:
                raise ValueError(text)
            a, b, c, hour = (int(g) for g in m.groups())
            year, month, day = (a, b, c) if self.pattern is DT_ISO else (c, b, a)
            local = datetime.datetime(year, month, day, hour)  # raises on a date that does not exist
            if self.zoned:
                zone = ZONE.search(text).group(1)
                if zone != "Z":
                    digits = zone[1:].replace(":", "")
                    minutes = (int(digits[:2]) * 60 + int(digits[2:])) * (-1 if zone[0] == "-" else 1)
                    local -= datetime.timedelta(minutes=minutes)
                local += datetime.timedelta(hours=paris_offset_h(local))
            day = local.date().toordinal() - DAY0
            if not 0 <= day < 4096:
                raise ValueError(text)
            hit = self.slots[key] = (day, local.hour // 3)
        return hit

    def position(self, row):
        if self.pair is not None:
            value = row[self.pair]
            try:
                a, b = value.split()
                a, b = float(a), float(b)
            except ValueError:
                m = PAIR.match(value)
                if not m:
                    raise ValueError(value) from None
                a, b = float(m.group(1)), float(m.group(2))
            return (a, b) if self.lat_first else (b, a)
        lat, lon = row[self.lat], row[self.lon]
        if self.comma:
            lat, lon = lat.replace(",", "."), lon.replace(",", ".")
        return float(lat), float(lon)


def sniff_separator(lines):
    """The separator that cuts the first lines into the same number of fields, the most of them."""
    best = (0, ",")
    for sep in (";", ",", "\t", "|"):
        counts = [len(next(csv.reader([line], delimiter=sep))) for line in lines]
        if counts and min(counts) == max(counts) and counts[0] > best[0]:
            best = (counts[0], sep)
    return best[1]


def slots_of(week, blocks):
    """
    Slots of a cell driven on [week] days (Monday first) and in [blocks] (days seen in each 3-hour
    block), over WINDOW days; 0 when a car is likely there at no hour.
    """
    even = RULES["even_days"] / 7
    total = sum(week) + RULES["even_days"]
    shares = [(count + even) / total * 7 for count in week]  # 1: as often as on an even week
    kept = [d for d, share in enumerate(shares) if share >= RULES["day_share"]]
    if not kept:
        return 0
    lift = sum(shares[d] for d in kept) / len(kept)
    hours = sum(1 << b for b, count in enumerate(blocks) if count / WINDOW * lift >= RULES["chance"])
    return hours | sum(1 << 8 + d for d in kept) if hours else 0


class Collector:
    """Adds up the files: the cars' points, and the days and hours each ~1 km cell was driven."""

    def __init__(self):
        self.fine = {}  # ~15 m cell -> its months, bit (day // MONTH)
        self.days = set()  # med * 4096 + day
        self.blocks = set()  # (med * 4096 + day) * 8 + block
        self.rows = 0
        self.kept = 0

    def add(self, lines, name):
        """[lines]: the file's text lines. Raises when the file does not read."""
        lines = iter(lines)
        head = []
        for line in lines:
            if line.strip():
                head.append(line)
            if len(head) >= 400:
                break
        if len(head) < 2:
            raise ValueError(f"{name} : fichier vide")
        sep = sniff_separator(head[:20])
        sample = list(csv.reader(head, delimiter=sep))
        header = sample[0] if is_header(sample[0]) else None
        layout = Layout(sample[1:] if header else sample, header)
        print(f"{name} : séparateur {sep!r}, {'en-tête ' + repr(header) if header else 'sans en-tête'} ; {layout.describe()}")

        def rest():
            yield from head
            yield from lines

        rows = bad = outside = 0
        first = last = None
        fine, days, blocks = self.fine, self.days, self.blocks
        reader = csv.reader(rest(), delimiter=sep)
        if header is not None:
            next(reader)
        for row in reader:
            rows += 1
            try:
                day, block = layout.slot(row)
                lat, lon = layout.position(row)
            except (ValueError, IndexError):
                bad += 1
                continue
            if not (BOX[0] <= lat <= BOX[1] and BOX[2] <= lon <= BOX[3]):
                outside += 1
                continue
            if first is None or day < first:
                first = day
            if last is None or day > last:
                last = day
            point = int(lat / FINE_LAT) * SHIFT + int((lon + LON0) / FINE_LON)
            fine[point] = fine.get(point, 0) | 1 << day // MONTH
            key = (int(lat / MED_LAT) * SHIFT + int((lon + LON0) / MED_LON)) * 4096 + day
            days.add(key)
            blocks.add(key * 8 + block)
        if rows == 0 or bad > 0.1 * rows:
            raise ValueError(f"{name} : {bad} lignes illisibles sur {rows}")

        def date(day):
            return datetime.date.fromordinal(DAY0 + day).isoformat() if day is not None else "-"

        print(f"{name} : {rows} mesures du {date(first)} au {date(last)}, {bad} illisibles, {outside} hors de France")
        self.rows += rows
        self.kept += rows - bad - outside

    def result(self):
        if not self.days:
            raise ValueError("aucune mesure lue")
        since = max(key & 4095 for key in self.days) - WINDOW  # the days after it count
        weeks = {}  # cell -> its days by week day
        for key in self.days:
            day = key & 4095
            if day > since:
                weeks.setdefault(key >> 12, [0] * 7)[(day + 2) % 7] += 1
        per_block = {}
        for key in self.blocks:
            if key >> 3 & 4095 > since:
                per_block.setdefault(key >> 15, [0] * 8)[key & 7] += 1
        cells = {}
        histogram = [0] * 6  # cells by days driven: < 6, < 12, < 24, < 52, < 104, more
        for med, week in weeks.items():
            histogram[sum(sum(week) >= t for t in (6, 12, 24, 52, 104))] += 1
            mask = slots_of(week, per_block[med])
            if mask:
                cells[med] = mask
        first_month = (since + 1) // MONTH
        rows = {}
        for key, months in self.fine.items():
            if (months >> first_month).bit_count() < RULES["point_months"]:
                continue
            row, col = divmod(key, SHIFT)
            if med_key((row + 0.5) * FINE_LAT, (col + 0.5) * FINE_LON - LON0) in cells:
                rows.setdefault(row, []).append(col)
        points = []
        for row in sorted(rows):
            cols = sorted(rows[row])
            points.append([row, cols[0]] + [b - a for a, b in zip(cols, cols[1:])])
        kept = sum(len(c) for c in rows.values())
        print(f"{self.rows} mesures lues, {self.kept} gardées ; {len(weeks)} cellules de ~1 km parcourues "
              f"en {WINDOW} jours, {len(cells)} fréquentes ; {len(self.fine)} points de ~15 m, {kept} gardés")
        print("cellules par nombre de jours parcourus : " + ", ".join(
            f"{label} : {n}" for label, n in zip(("moins de 6", "6 à 11", "12 à 23", "24 à 51", "52 à 103", "104 et plus"), histogram)))
        hours = [sum(1 for m in cells.values() if m >> b & 1) for b in range(8)]
        week = [sum(1 for m in cells.values() if m >> (8 + d) & 1) for d in range(7)]
        print("cellules fréquentes par tranche de 3 h (0 h, 3 h… 21 h) : " + " ".join(map(str, hours)))
        print("cellules fréquentes par jour (lundi… dimanche) : " + " ".join(map(str, week)))
        return {
            "stats": {"rows": self.rows, "kept": self.kept, "cells": len(cells), "points": kept},
            "grid": {"fine": [FINE_LAT, FINE_LON], "medium": [MED_LAT, MED_LON], "lon0": LON0, "shift": SHIFT},
            "cells": sorted(cells.items()),
            "points": points,
        }


class PatrolGrid:
    """The published result, for build_roads.py: which segments the cars drive, and when."""

    def __init__(self, path):
        with gzip.open(path, "rt", encoding="utf-8") as f:
            data = json.load(f)
        grid = data["grid"]
        if grid != {"fine": [FINE_LAT, FINE_LON], "medium": [MED_LAT, MED_LON], "lon0": LON0, "shift": SHIFT}:
            raise ValueError("grille d'une autre version")
        self.cells = {int(k): int(m) for k, m in data["cells"]}
        self.fine = set()
        for row in data["points"]:
            col = 0
            base = row[0] * SHIFT
            for step in row[1:]:
                col += step
                self.fine.add(base + col)
        # The cells and the ring around them: a segment elsewhere is not looked at.
        self.near = set()
        for key in self.cells:
            for dr in (-SHIFT, 0, SHIFT):
                for dc in (-1, 0, 1):
                    self.near.add(key + dr + dc)

    def covered(self, lat, lon):
        key = fine_key(lat, lon)
        fine = self.fine
        return (key in fine or key - 1 in fine or key + 1 in fine
                or key - SHIFT in fine or key + SHIFT in fine
                or key - SHIFT - 1 in fine or key - SHIFT + 1 in fine
                or key + SHIFT - 1 in fine or key + SHIFT + 1 in fine)

    def mask_of(self, coords):
        """Slots of the segment [lat, lon, ...]: 0 unless most of it runs on the cars' points."""
        n = len(coords) // 2
        near = self.near
        if not any(med_key(coords[2 * i], coords[2 * i + 1]) in near for i in range(0, n, max(1, n // 8))) \
                and med_key(coords[-2], coords[-1]) not in near:
            return 0
        hit = total = mask = 0
        k = math.cos(math.radians(coords[0])) * 111_320
        for i in range(n - 1):
            lat1, lon1, lat2, lon2 = coords[2 * i:2 * i + 4]
            length = math.hypot((lat2 - lat1) * 111_320, (lon2 - lon1) * k)
            steps = max(1, math.ceil(length / SAMPLE_M))
            for s in range(steps):
                t = (s + 0.5) / steps
                lat, lon = lat1 + (lat2 - lat1) * t, lon1 + (lon2 - lon1) * t
                total += 1
                if self.covered(lat, lon):
                    hit += 1
                    mask |= self.cells.get(med_key(lat, lon), 0)
        return mask if total and hit >= COVER * total and mask & 0xFF and mask >> 8 else 0


def get(url, timeout=120):
    return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": USER_AGENT}), timeout=timeout)


def sources():
    """The dataset's CSV files of its last years: [{url, name, size, modified}]."""
    with get(DATASET) as r:
        meta = json.load(r)
    files = []
    for res in meta.get("resources", []):
        if (res.get("format") or "").lower() != "csv" or not res.get("url"):
            continue
        name = res["url"].rsplit("/", 1)[-1]
        years = [int(y) for y in re.findall(r"(?<!\d)(20\d{2})(?!\d)", name + " " + (res.get("title") or ""))]
        files.append({"url": res["url"], "name": name, "size": res.get("filesize"),
                      "modified": res.get("last_modified"), "year": max(years) if years else None})
    if not files:
        raise ValueError("aucun fichier CSV dans le jeu de données")
    dated = [f["year"] for f in files if f["year"]]
    if dated:
        newest = max(dated)
        files = [f for f in files if f["year"] and f["year"] > newest - RULES["years"]]
    for f in files:
        del f["year"]
    return sorted(files, key=lambda f: f["url"])


def read_url(collector, source, attempts=3):
    for attempt in range(attempts):
        try:
            with get(source["url"], timeout=300) as r:
                collector.add(io.TextIOWrapper(r, encoding="utf-8-sig", errors="replace", newline=""), source["name"])
            return
        except ValueError:
            raise
        except Exception as e:  # noqa: BLE001 - a download cut short: the same rows again change nothing
            if attempt == attempts - 1:
                raise
            print(f"{source['name']} : {e} ; nouvel essai")
            time.sleep(60 * (attempt + 1))


def write(path, result, source):
    result = {
        "v": 1,
        "generated": datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
        "rules": RULES,
        "source": source,
        **result,
    }
    with gzip.open(path, "wt", encoding="utf-8") as f:
        json.dump(result, f, separators=(",", ":"))


def main():
    args = sys.argv[1:]
    if len(args) >= 3 and args[0] == "local":
        collector = Collector()
        for path in args[2:]:
            with open(path, encoding="utf-8-sig", errors="replace", newline="") as f:
                collector.add(f, path.rsplit("/", 1)[-1])
        write(args[1], collector.result(), [{"name": p.rsplit("/", 1)[-1]} for p in args[2:]])
    elif len(args) >= 2 and args[0] == "fetch":
        previous = args[args.index("--previous") + 1] if "--previous" in args else None
        source = sources()
        if previous:
            try:
                with gzip.open(previous, "rt", encoding="utf-8") as f:
                    old = json.load(f)
                if old.get("source") == source and old.get("rules") == RULES:
                    print(f"Jeu de données inchangé ({len(source)} fichiers) : résultat du {old.get('generated')} gardé.")
                    with open(previous, "rb") as src, open(args[1], "wb") as dst:
                        dst.write(src.read())
                    return
            except (OSError, ValueError) as e:
                print(f"Résultat précédent illisible ({e}) : tout est relu.")
        collector = Collector()
        for s in source:
            read_url(collector, s)
        write(args[1], collector.result(), source)
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
