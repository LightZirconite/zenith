"""Assemble the static site in build/site. No credentials, uploads or deployment."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import gzip
import hashlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tarfile
import tempfile
import time
import sys
import urllib.request

WEB = Path(__file__).resolve().parent
ROOT = WEB.parent
BUILD = WEB / "build"
sys.path.insert(0, str(ROOT / "scripts"))
from voice_caf import caf
from release_notes import APPS, sections

MAPLIBRE = "https://registry.npmjs.org/maplibre-gl/-/maplibre-gl-6.23.1.tgz"
DIGEST = "4737512e1c38a5ca48213669e895c8bf22ee18c967917900117f829d9aef08cd"
DATA = "https://github.com/LightZirconite/zenith/releases/download/data/"


def fetch(url):
    for delay in (1, 3, 5, None):
        try:
            with urllib.request.urlopen(url, timeout=90) as response:
                return response.read()
        except OSError:
            if delay is None:
                raise
            time.sleep(delay)


def maplibre(out):
    archive = BUILD / "maplibre.tgz"
    if not archive.exists():
        archive.write_bytes(fetch(MAPLIBRE))
    if hashlib.sha256(archive.read_bytes()).hexdigest() != DIGEST:
        raise ValueError("Unexpected MapLibre archive")
    out.mkdir()
    with tarfile.open(archive) as source:
        for name in ("dist/maplibre-gl.mjs", "dist/maplibre-gl-shared.mjs", "dist/maplibre-gl-worker.mjs",
                     "dist/maplibre-gl.css", "LICENSE.txt"):
            (out / Path(name).name).write_bytes(source.extractfile("package/" + name).read())


def sample(tiles):
    return [min(tiles, key=lambda k: abs(tiles[k]-200000))]


def prepare(mode):
    # Allowlist the public outputs. Never mirror an entire release or the source databases.
    BUILD.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=BUILD) as tmp:
        maplibre(Path(tmp) / "maplibre")
    root = BUILD / "data"
    root.mkdir(exist_ok=True)
    manifest = fetch(DATA + "manifest.json")
    tiles = json.loads(manifest)["tiles"]
    if not tiles or not all(re.fullmatch(r"roads_-?\d+_-?\d+\.json\.gz", key) for key in tiles):
        raise ValueError("Invalid manifest")
    for name in ("radars.json.gz", "radars_abroad.json.gz"):
        payload = fetch(DATA + name)
        if not json.loads(gzip.decompress(payload))["radars"]:
            raise ValueError(name)
        (root / name).write_bytes(payload)
    names = sorted(tiles) if mode == "all" else sample(tiles)
    def download(name):
        payload = fetch(DATA + name)
        if len(payload) != tiles[name]:
            raise ValueError(name)
        with gzip.GzipFile(fileobj=io.BytesIO(payload)) as stream:
            while stream.read(65536):
                pass
        (root / name).write_bytes(payload)

    with ThreadPoolExecutor(max_workers=4) as pool:
        list(pool.map(download, names))
    (root / "manifest.json").write_bytes(manifest)
    print("Validated", len(names), "road tiles and both radar lists")


def recent_notes():
    # Each predecessor is a possible installed Web version. Keep only the public
    # release text for the change, never raw log messages or commit authors.
    def git(*args):
        return subprocess.check_output(["git", *args], cwd=ROOT, text=True).splitlines()
    versions = git("rev-list", "--first-parent", "--max-count=51", "HEAD")
    result = []
    for after, before in zip(versions, versions[1:]):
        titles = git("log", "--no-merges", "--format=%s", before + ".." + after, "--", *APPS)
        result.append([before[:8], sections(titles) if titles else ""])
    return result


def package(site, complete):
    # Avoid carrying files from an earlier build into an upload.
    shutil.copytree(WEB / "site", site)
    js = list((BUILD / "compileSync/js/main/productionExecutable/kotlin").glob("*.mjs"))
    if not any(path.name == "zenith-web.mjs" for path in js):
        raise ValueError("Run :web:compileProductionExecutableKotlinJs first")
    for module in js:
        shutil.copyfile(module, site / ("core.mjs" if module.name == "zenith-web.mjs" else module.name))
    maplibre(site / "maplibre")
    shutil.copyfile(ROOT / "ios/Zenith/Assets.xcassets/AppIcon.appiconset/icon-1024.png", site / "icon.png")
    shutil.copyfile(ROOT / "core/src/main/resources/demo/roads_85_19.json", site / "demo.json")
    for weight in ("bold", "semibold"):
        name = f"digits_{weight}.ttf"
        shutil.copyfile(ROOT / "app/src/main/res/font" / name, site / name)
    shutil.copyfile(ROOT / "docs/licences/inter-OFL.txt", site / "inter-OFL.txt")
    shutil.copyfile(ROOT / "LICENSE", site / "LICENSE")
    # One request instead of hundreds, using the original voice clips and sound effects.
    offsets = {}
    with (site / "sounds.bin").open("wb") as track:
        for clip in sorted((ROOT / "sounds").glob("*/*")):
            if clip.suffix in (".ogg", ".wav"):
                start = track.tell()
                track.write(clip.read_bytes())
                offsets[clip.parent.name + "/" + clip.stem] = [start, track.tell()]
    # Older Safari can decode the same Opus packets in Apple's CAF container.
    with (site / "voice.caf.bin").open("wb") as track:
        for clip in sorted((ROOT / "sounds/voice").glob("*.ogg")):
            start = track.tell()
            track.write(caf(clip.read_bytes()))
            offsets["caf/" + clip.stem] = [start, track.tell()]
    (site / "sounds.json").write_text(json.dumps(offsets, separators=(",", ":")))
    revision = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    version = revision[:8]
    (site / "revision.txt").write_text(revision + "\n")
    notes = subprocess.check_output(["python3", "scripts/release_notes.py"], cwd=ROOT, text=True)
    client = os.environ.get("SPOTIFY_CLIENT_ID", "")
    if client and not re.fullmatch("[a-zA-Z0-9]{32}", client):
        raise ValueError("Invalid public Spotify client identifier")
    config = dict(version=version, notes=notes, history=recent_notes(), client=client)
    (site / "config.js").write_text("export default " + json.dumps(config) + "\n")
    files = sorted(p for p in site.rglob("*") if p.is_file() and p.name != "sw.js")
    paths = [p.relative_to(site).as_posix() for p in files]
    key = hashlib.sha256()
    for path in [*paths, "sw.js"]:
        key.update(path.encode())
        key.update((site / path).read_bytes())
    worker = (site / "sw.js").read_text()
    (site / "sw.js").write_text(worker.replace("__HASH__", key.hexdigest()).replace("__FILES__", json.dumps(paths)))
    src = BUILD / "data"
    (site / "data").mkdir()
    manifest = json.loads((src / "manifest.json").read_text())
    names = list(manifest["tiles"]) if complete else sample(manifest["tiles"])
    for name in ["manifest.json", "radars.json.gz", "radars_abroad.json.gz", *names]:
        if not re.fullmatch(r"(manifest\.json|(?:radars(?:_abroad)?|roads_-?\d+_-?\d+)\.json\.gz)", name):
            raise ValueError("Unexpected asset")
        shutil.copyfile(src / name, site / "data" / name)
    count = sum(not key.startswith("caf/") for key in offsets)
    print("Zenith Web", version, count, "sounds", len(paths), "static files,", len(names), "road tiles")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--prepare", choices=["all", "sample"])
    parser.add_argument("--complete", action="store_true")
    args = parser.parse_args()
    if args.prepare:
        prepare(args.prepare)
    else:
        with tempfile.TemporaryDirectory(dir=BUILD) as temp:
            assembled = Path(temp) / "site"
            package(assembled, args.complete)
            # Replace only the generated site, never a user directory.
            target = BUILD / "site"
            if target.exists():
                target.rename(Path(temp) / "previous")
            assembled.rename(target)
