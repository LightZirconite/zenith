"""build_roads.py on a small hand-written extract: what the apps read in a tile."""
import gzip
import json
import os
import subprocess
import sys
import tempfile
import unittest
import zlib

SCRIPT = os.path.join(os.path.dirname(__file__), "..", "build_roads.py")
try:
    import osmium  # noqa: F401
except ImportError:
    osmium = None

NODES = [(1, 45.10, 5.10), (2, 45.11, 5.10), (3, 45.12, 5.10), (4, 45.13, 5.10), (5, 45.12, 5.12), (6, 45.60, 5.10)]
WAYS = [
    (10, [1, 2], {"highway": "trunk", "maxspeed": "90"}),
    (11, [2, 3], {"highway": "trunk", "maxspeed": "70", "tunnel": "yes"}),
    (12, [3, 4], {"highway": "trunk", "maxspeed": "90", "tunnel": "no"}),
    (13, [3, 5], {"highway": "residential", "tunnel": "building_passage"}),
    (14, [4, 6], {"highway": "secondary", "covered": "yes"}),
]


@unittest.skipIf(osmium is None, "pyosmium absent")
class Tiles(unittest.TestCase):
    def build(self, osm, tmp, name):
        """Tiles built in <tmp>/<name>: their folder and their manifest."""
        tiles, manifest = os.path.join(tmp, name), os.path.join(tmp, f"{name}.json")
        run = subprocess.run([sys.executable, "-B", SCRIPT, osm, tiles, "--manifest", manifest], capture_output=True, text=True)
        self.assertEqual(run.returncode, 0, run.stderr)
        with open(manifest, encoding="utf-8") as f:
            return tiles, json.load(f)

    def test_tunnels_and_manifest(self):
        with tempfile.TemporaryDirectory() as tmp:
            osm = os.path.join(tmp, "x.osm")
            with open(osm, "w", encoding="utf-8") as f:
                f.write('<osm version="0.6">\n')
                f.writelines(f'<node id="{i}" version="1" lat="{lat}" lon="{lon}"/>\n' for i, lat, lon in NODES)
                for i, refs, tags in WAYS:
                    f.write(f'<way id="{i}" version="1">' + "".join(f'<nd ref="{r}"/>' for r in refs)
                            + "".join(f'<tag k="{k}" v="{v}"/>' for k, v in tags.items()) + "</way>\n")
                f.write("</osm>\n")
            tiles, doc = self.build(osm, tmp, "tiles")
            texts = {}
            for name in os.listdir(tiles):
                with gzip.open(os.path.join(tiles, name), "rb") as f:
                    texts[name] = f.read()
            packs = {n: json.loads(t) for n, t in texts.items()}
            self.assertEqual(doc["tiles"], {n: os.path.getsize(os.path.join(tiles, n)) for n in packs})
            self.assertEqual(doc["crc32"], {n: zlib.crc32(t) for n, t in texts.items()})
            # The same map built again, later: nothing for the phones to download.
            _, again = self.build(osm, tmp, "again")
            self.assertEqual((again["tiles"], again["crc32"]), (doc["tiles"], doc["crc32"]))
        # Way 14 crosses into the next tile: written, and in its tunnels, in both.
        self.assertEqual({n: p.get("tunnels") for n, p in packs.items()},
                         {"roads_90_10.json.gz": [11_000, 14_000], "roads_91_10.json.gz": [14_000]})
        self.assertEqual({k: doc["counts"][k] for k in ("segments", "limited", "tunnels")}, {"segments": 5, "limited": 3, "tunnels": 2})
        self.assertEqual((doc["schema"], doc["mean_kmh"]), (3, 83.3))


if __name__ == "__main__":
    unittest.main()
