#!/usr/bin/env python3
"""Weekly open data used alongside OpenStreetMap. Only the data job imports pyproj.
Usage: road_sources.py <output.json.gz> [previous.json.gz]
"""
import csv
import gzip
import io
import json
import re
import sys
import time
import urllib.request
import zipfile
from datetime import datetime, timezone
from email.utils import parsedate_to_datetime
from pathlib import Path

SCT = "https://transit.gencat.cat/web/.content/documents/seguretat_viaria/radars.txt"
BRUSSELS = ("https://data.mobility.brussels/geoserver/bm_security/wfs?outputFormat=json&request=GetFeature"
            "&service=wfs&srsName=EPSG:4326&typeName=bm_security:speedcameras&version=1.1.0")
SNCF = "https://data.sncf.com/api/explore/v2.1/catalog/datasets/liste-des-passages-a-niveau/exports/csv"
DSR = "https://www.data.gouv.fr/api/1/datasets/donnees-de-signalisation-routiere-determinant-la-vitesse-maximale-autorisee/"
SCT_CREDIT = "Generalitat de Catalunya. Departament d’Interior i Seguretat Pública. Servei Català de Trànsit"
MIN_ROWS = {"sct": 150, "bxl": 100, "crossings": 12_000, "signs": 90_000}


def download(url):
    from build_radars import USER_AGENT

    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                data = response.read(32_000_001)
                if len(data) > 32_000_000:
                    raise ValueError("fichier trop volumineux")
                return data, response.headers.get("Last-Modified")
        except OSError:
            if attempt == 2:
                raise
            time.sleep(5 * (attempt + 1))


def sct_cameras(data):
    """Fixed-width ETRS89 / UTM 31N. A range of kilometre posts is not a point camera."""
    from pyproj import Transformer
    transform = Transformer.from_crs(25831, 4326, always_xy=True).transform
    lines = data.decode("utf-8-sig").splitlines()
    if len(lines) < 3 or lines[0].strip() != "(ETRS89)" or lines[2].split() != ["Via", "PK", "Velocitat", "X", "Y"]:
        raise ValueError("format ou projection SCT inconnus")
    cameras = {}
    for line in lines[3:]:
        road, pk, speed, x, y = (line[i:i + 12].strip().replace(",", ".") for i in range(0, 60, 12))
        if not re.fullmatch(r"[a-zA-Z0-9 -]+", road) or not re.fullmatch(r"\d+(?:\.\d+)?", pk):
            continue
        try:
            east, north, limit = float(x), float(y), int(speed)
        except ValueError:
            continue
        if not (245_000 <= east <= 535_000 and 4_470_000 <= north <= 4_760_000 and 20 <= limit <= 120):
            continue
        lon, lat = transform(east, north)
        if not (40.4 <= lat <= 42.95 and 0.1 <= lon <= 3.4):
            continue
        key = f"sct-{road.lower().replace(' ', '-')}-{round(float(pk) * 1000)}"
        row = [key, round(lat, 6), round(lon, 6), limit]
        if cameras.setdefault(key, row) != row:
            raise ValueError("plusieurs positions pour un même point kilométrique")
    return sorted(cameras.values())


def brussels_cameras(data):
    """Active regional cameras, some also watching a light. No measured heading or speed limit."""
    doc = json.loads(data)
    if doc["type"] != "FeatureCollection" or doc["numberReturned"] != len(doc["features"]):
        raise ValueError("inventaire de Bruxelles incomplet")
    cameras = {}
    for feature in doc["features"]:
        props = feature["properties"]
        if props["active"] is not True:
            continue
        rid, geometry = props["rid"], feature["geometry"]
        if type(rid) is not int or rid <= 0 or rid in cameras or geometry["type"] != "Point":
            raise ValueError("identifiant ou géométrie de caméra invalide")
        # WFS GeoJSON is longitude first. Reject an axis swap or a change of projection.
        lon, lat = geometry["coordinates"][:2]
        if not (4.2 <= lon <= 4.5 and 50.7 <= lat <= 50.95):
            raise ValueError("caméra en dehors de Bruxelles")
        cameras[rid] = [f"bxl-{rid}", round(lat, 6), round(lon, 6), None]
    return sorted(cameras.values())


def point(points, lat, lon):
    try:
        lat, lon = float(lat), float(lon)
    except (ValueError, TypeError):
        return
    if 41 <= lat <= 51.2 and -5.3 <= lon <= 9.7:
        points.add((round(lat, 6), round(lon, 6)))


def crossings(data):
    points = set()
    for row in csv.DictReader(io.StringIO(data.decode("utf-8-sig")), delimiter=";"):
        # Public crossings open to motor vehicles only. No private, pedestrian or unclassified PN.
        if re.fullmatch(r"CLASSE (1[0-9]|2[01])", row["mnemo"]):
            point(points, row["y_wgs84"], row["x_wgs84"])
    return sorted(points)


def town_signs(data):
    """Only town boundaries. The points do not say which way a speed limit applies."""
    points = set()
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        if sum(f.file_size for f in archive.infolist()) > 100_000_000:
            raise ValueError("archive VMA trop volumineuse")
        for name in archive.namelist():
            if not name.lower().endswith(".csv"):
                continue
            with io.TextIOWrapper(archive.open(name), encoding="utf-8-sig") as file:
                for row in csv.DictReader(file):
                    if row["code"] in ('"EB10"=>NULL', '"EB20"=>NULL'):
                        lat, _, lon = row["coords"].partition(",")
                        point(points, lat, lon)
    return sorted(points)


def source(name):
    if name == "sct":
        data, modified = download(SCT)
        date = parsedate_to_datetime(modified).date().isoformat()
        return {"rows": sct_cameras(data), "credit": f"{SCT_CREDIT} · {date} · {SCT}"}
    if name == "bxl":
        data, _ = download(BRUSSELS)
        return {"rows": brussels_cameras(data), "credit": f"Bruxelles Mobilité (CC0) · {BRUSSELS}"}
    if name == "crossings":
        data, _ = download(SNCF)
        return {"rows": crossings(data), "credit": f"SNCF Réseau (ODbL) · {SNCF}"}
    meta = json.loads(download(DSR)[0])
    if meta["license"] != "lov2":
        raise ValueError("licence VMA modifiée")
    resource = max((r for r in meta["resources"] if r["format"] == "zip"), key=lambda r: r["last_modified"])
    url = resource["url"]
    if not url.startswith("https://static.data.gouv.fr/resources/"):
        raise ValueError("adresse VMA inconnue")
    date = resource["last_modified"][:10]
    return {"rows": town_signs(download(url)[0]), "credit": f"Ministère de l’Intérieur, DSR (Licence ouverte 2.0) · {date} · {url}"}


def read(path):
    if not path or not Path(path).exists():
        return {}
    with gzip.open(path, "rt", encoding="utf-8") as file:
        return json.load(file)


def refresh(previous):
    from build_radars import MIN_FRESH, summary

    result = {}
    for name, minimum in MIN_ROWS.items():
        cached = previous.get(name, {})
        before = len(cached.get("rows", []))
        try:
            fresh = source(name)
            count = len(fresh["rows"])
            if count < max(minimum, before * MIN_FRESH):
                raise ValueError(f"{count} points, au moins {max(minimum, round(before * MIN_FRESH))} attendus")
            result[name] = dict(fresh, fetched=datetime.now(timezone.utc).isoformat(timespec="seconds"))
        except Exception as error:  # an upstream outage or a change of format must not cost any other source
            if before >= minimum:
                result[name] = cached
            print(f"::warning::{name} indisponible ({error}), " + ("copie précédente conservée" if name in result else "sans copie"))
        if name in result:
            entry = result[name]
            summary([f"{name} · {len(entry['rows'])} points · relevé du {entry['fetched'][:10]} · {entry['credit']}"])
    return result


if __name__ == "__main__":
    sources = refresh(read(sys.argv[2] if len(sys.argv) > 2 else None))
    with gzip.open(sys.argv[1], "wt", encoding="utf-8") as output:
        json.dump(sources, output, separators=(",", ":"), ensure_ascii=False)
