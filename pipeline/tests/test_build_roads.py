"""build_roads.py on a small hand-written extract: what the apps read in a tile."""
import gzip
import json
import os
import subprocess
import sys
import tempfile
import unittest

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
    def test_only_a_physical_toll_booth_on_the_driven_way_lowers_music(self):
        with tempfile.TemporaryDirectory() as tmp:
            osm = os.path.join(tmp, "tolls.osm")
            with open(osm, "w", encoding="utf-8") as file:
                file.write("""<osm version="0.6">
                    <node id="1" version="1" lat="45.10" lon="5.10"/>
                    <node id="2" version="1" lat="45.11" lon="5.10">
                      <tag k="barrier" v="toll_booth"/><tag k="direction" v="forward"/>
                    </node>
                    <node id="3" version="1" lat="45.12" lon="5.10"><tag k="highway" v="toll_gantry"/></node>
                    <node id="4" version="1" lat="45.13" lon="5.10"><tag k="barrier" v="gate"/></node>
                    <node id="5" version="1" lat="45.11" lon="5.11"><tag k="barrier" v="toll_booth"/></node>
                    <way id="10" version="1"><nd ref="1"/><nd ref="2"/><nd ref="3"/><nd ref="4"/>
                      <tag k="highway" v="motorway"/><tag k="oneway" v="-1"/><tag k="toll" v="yes"/>
                    </way></osm>""")
            tiles = os.path.join(tmp, "tiles")
            subprocess.run([sys.executable, "-B", SCRIPT, osm, tiles], check=True, capture_output=True)
            with gzip.open(os.path.join(tiles, "roads_90_10.json.gz"), "rt", encoding="utf-8") as file:
                self.assertEqual(json.load(file).get("hazards"), [[3, 10_000, 45.11, 5.1, 2]])

    def test_inventory_crossing_goes_on_the_right_piece_in_both_way_orders(self):
        for oneway, segment in (("yes", 10_001), ("-1", 10_000)):
            with self.subTest(oneway=oneway), tempfile.TemporaryDirectory() as tmp:
                osm = os.path.join(tmp, "x.osm")
                nodes = NODES[:3] + [(4, 45.11, 5.101), (5, 45.114, 5.09), (6, 45.114, 5.11)]
                with open(osm, "w", encoding="utf-8") as file:
                    file.write('<osm version="0.6">\n')
                    file.writelines(f'<node id="{i}" version="1" lat="{lat}" lon="{lon}"/>\n' for i, lat, lon in nodes)
                    file.write(f'''<way id="10" version="1"><nd ref="1"/><nd ref="2"/><nd ref="3"/>
                        <tag k="highway" v="primary"/><tag k="oneway" v="{oneway}"/></way>
                        <way id="11" version="1"><nd ref="2"/><nd ref="4"/><tag k="highway" v="secondary"/></way>
                        <way id="12" version="1"><nd ref="5"/><nd ref="6"/><tag k="railway" v="rail"/></way></osm>''')
                sources = os.path.join(tmp, "sources.json.gz")
                with gzip.open(sources, "wt", encoding="utf-8") as file:
                    json.dump({"crossings": {"rows": [[45.11402, 5.10001]], "credit": "SNCF Réseau"}}, file)
                tiles, manifest = os.path.join(tmp, "tiles"), os.path.join(tmp, "manifest.json")
                subprocess.run([sys.executable, "-B", SCRIPT, osm, tiles, "--sources", sources, "--manifest", manifest],
                               check=True, capture_output=True)
                with gzip.open(os.path.join(tiles, "roads_90_10.json.gz"), "rt", encoding="utf-8") as file:
                    self.assertEqual(json.load(file)["hazards"], [[0, segment, 45.114, 5.1, 0]])
                with open(manifest, encoding="utf-8") as file:
                    self.assertEqual(json.load(file)["sources"], {"crossings": "SNCF Réseau"})

    def test_map_shortcuts(self):
        sys.path.insert(0, os.path.dirname(SCRIPT))
        try:
            from build_roads import straight_for_map, TileWriter
        finally:
            sys.path.pop(0)
        line = [45.49, 5.1, 45.50, 5.10001, 45.51, 5.1]
        bend = [45.49, 5.1, 45.50, 5.1001, 45.51, 5.1]
        self.assertTrue(straight_for_map(line))
        self.assertFalse(straight_for_map(bend))
        self.assertFalse(straight_for_map(line[:4]))
        self.assertFalse(straight_for_map([45, 5, 45, 5.1, 45, 5]))
        self.assertFalse(straight_for_map([45, 5, 45, 5.2, 45, 5.1, 45, 5.3]))
        # A tile can have a different segment order from its neighbour.
        with tempfile.TemporaryDirectory() as tmp:
            writer = TileWriter(tmp)
            for i, coords in enumerate([line[:2] + [45.495, 5.1], line, bend]):
                writer.write([i, i, i + 1, 0, None, None, None, 6, None, coords], coords)
            writer.close()
            for tile, digits in [(90, "010"), (91, "10")]:
                with gzip.open(os.path.join(tmp, f"roads_{tile}_10.json.gz"), "rt", encoding="utf-8") as f:
                    pack = json.load(f)
                self.assertEqual(pack["mapStraight"], digits)
                self.assertEqual([row[9] for row in pack["segments"][-2:]], [line, bend])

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
            tiles, manifest = os.path.join(tmp, "tiles"), os.path.join(tmp, "manifest.json")
            run = subprocess.run([sys.executable, "-B", SCRIPT, osm, tiles, "--manifest", manifest], capture_output=True, text=True)
            self.assertEqual(run.returncode, 0, run.stderr)
            packs = {}
            for name in os.listdir(tiles):
                with gzip.open(os.path.join(tiles, name), "rt", encoding="utf-8") as f:
                    packs[name] = json.load(f)
            with open(manifest, encoding="utf-8") as f:
                doc = json.load(f)
            self.assertEqual(doc["tiles"], {n: os.path.getsize(os.path.join(tiles, n)) for n in packs})
        # Way 14 crosses into the next tile: written, and in its tunnels, in both.
        self.assertEqual({n: p.get("tunnels") for n, p in packs.items()},
                         {"roads_90_10.json.gz": [11_000, 14_000], "roads_91_10.json.gz": [14_000]})
        self.assertEqual({k: doc["counts"][k] for k in ("segments", "limited", "tunnels")}, {"segments": 5, "limited": 3, "tunnels": 2})
        self.assertEqual((doc["schema"], doc["mean_kmh"]), (3, 83.3))


if __name__ == "__main__":
    unittest.main()
