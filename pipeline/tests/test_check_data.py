"""check_data.py: an ordinary week goes through, a damaged file never does."""
import copy
import json
import os
import random
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
import check_data as c  # noqa: E402

KINDS = [("FIXED", 5_600), ("RED_LIGHT", 1_200), ("WORKZONE", 1_000), ("DISCRIMINANT", 550), ("SECTION_END", 250), ("LEVEL_CROSSING", 70)]


def france():
    """A pack the size of the real one: radars all over, thicker around Paris."""
    rnd = random.Random(1)
    radars = []
    for kind, n in KINDS:
        for k in range(n):
            paris = rnd.random() < 0.07
            lat = rnd.uniform(48.2, 48.99) if paris else rnd.uniform(43, 50)
            lon = rnd.uniform(2.01, 2.99) if paris else rnd.uniform(-1, 7)
            r = {"id": f"{kind}-{k}", "lat": lat, "lon": lon, "type": kind, "src": "gouv"}
            if kind not in ("RED_LIGHT", "LEVEL_CROSSING"):
                r["limit"] = rnd.choice((50, 70, 80, 90, 110))
            if k % 2:
                r["dir"] = rnd.uniform(0, 360)
            radars.append(r)
    return {"radars": radars, "zones": [{"id": str(k), "pts": [48, 2, 48.01, 2]} for k in range(450)]}


FRANCE = france()
TILES = {f"roads_{i}_{j}.json.gz": 1_000_000 for i in range(80, 104) for j in range(-6, 18)}
MANIFEST = {"tiles": TILES, "counts": {"segments": 6_500_000, "limited": 3_200_000, "hazards": 13_000, "junctions": 4_000_000,
                                       "tunnels": 9_000, "patrols": 240_000}, "mean_kmh": 41.0}


class Files(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)
        self.manifest = self.file("manifest.json", MANIFEST)

    def file(self, name, doc):
        path = os.path.join(self.dir.name, name)
        with open(path, "w", encoding="utf-8") as f:
            json.dump(doc, f)
        return path

    def reasons(self, verdicts):
        return [r for v in verdicts for r in v.reasons]


class Radars(Files):
    def check(self, change, previous=FRANCE):
        doc = copy.deepcopy(FRANCE)
        doc["radars"] = change(doc["radars"]) or doc["radars"]
        old = self.file("old.json", previous) if previous else os.path.join(self.dir.name, "absent.json")
        return self.reasons(c.check_radars(old, self.file("new.json", doc), self.manifest))

    def test_an_ordinary_week_goes_through(self):
        def week(radars):
            for r in radars[::60]:
                r["lat"] += 0.0004  # moved by 45 m
            for r in radars[::150]:
                r["limit"] = 30
            for r in radars[1::300]:
                if "dir" in r:
                    r["dir"] = (r["dir"] + 180) % 360
            for k, r in enumerate(radars[::40]):
                r["id"] = f"autre-{k}"
            return radars[: -20] + [{"id": "nouveau", "lat": 45, "lon": 3, "type": "FIXED", "src": "osm"}]
        self.assertEqual(self.check(week), [])

    def test_bad_positions_limits_and_duplicate_ids_stop_publication(self):
        def damaged(radars):
            radars[0]["lat"] = float("nan")
            radars[1]["lon"] = 250
            radars[2]["id"] = radars[3]["id"]
            radars[4]["limit"] = 500
            radars[5]["axis"] = -1
        self.assertTrue(any("5 radars avec identifiant" in r for r in self.check(damaged)))

    def test_a_camera_the_apps_would_skip_or_load_twice_is_refused(self):
        def damaged(radars):
            radars[0]["type"] = "FIXXED"
            del radars[1]["type"]
        self.assertTrue(any("2 radars avec identifiant" in r for r in self.check(damaged)))
        abroad = {"radars": [FRANCE["radars"][0]]}
        verdicts = c.check_radars(None, self.file("home.json", FRANCE), self.manifest,
                                  abroad=self.file("abroad.json", abroad))
        self.assertTrue(any("identifiant en double" in r for r in verdicts[1].reasons))

    def test_damaged_control_routes_are_not_counted_as_coverage(self):
        doc = copy.deepcopy(FRANCE)
        doc["zones"][0]["pts"] = [47, 2, 4, 3]
        doc["zones"][1]["pts"] = [47, 2, 47.1]
        doc["zones"][2]["id"] = doc["zones"][3]["id"]
        doc["zones"][4]["pts"] = [47, 2, 47, 2]
        verdicts = c.check_radars(self.file("old.json", FRANCE), self.file("new.json", doc), self.manifest)
        self.assertTrue(any("4 itinéraires" in r for r in self.reasons(verdicts)))

    def test_paired_ends_may_cross_the_border_but_must_exist(self):
        home, abroad = copy.deepcopy(FRANCE), {"radars": []}
        start = {"id": "s", "lat": 43, "lon": 1, "type": "SECTION_START", "len": 1_000, "end": "e"}
        home["radars"].append(start)
        abroad["radars"].append({"id": "e", "lat": 42.99, "lon": 1, "type": "SECTION_END"})

        def issues():
            verdicts = c.check_radars(self.file("old.json", FRANCE), self.file("home.json", home), self.manifest,
                                      abroad=self.file("abroad.json", abroad))
            return [r for r in self.reasons(verdicts) if "fin de tronçon" in r]
        self.assertEqual(issues(), [])
        start["end"] = "missing"
        self.assertTrue(issues())

    def test_a_region_lost_is_refused(self):
        inside = lambda r: 48.12 < r["lat"] < 49.24 and 1.45 < r["lon"] < 3.56
        reasons = self.check(lambda rs: [r for r in rs if not inside(r)])
        self.assertTrue(any("latitude 48 à 49, longitude 2 à 3" in r for r in reasons), reasons)

    def test_every_direction_turned_round_is_refused(self):
        def turn(radars):
            for r in radars:
                if "dir" in r:
                    r["dir"] = (r["dir"] + 180) % 360
        self.assertTrue(any("retournés" in r for r in self.check(turn)))

    def test_every_limit_changed_is_refused(self):
        def raised(radars):
            for r in radars:
                if "limit" in r:
                    r["limit"] += 10
        self.assertTrue(any("limites changées" in r for r in self.check(raised)))

    def test_directions_or_limits_lost_are_refused(self):
        for key, word in (("dir", "sens connu"), ("limit", "limites de vitesse")):
            def drop(radars):
                for r in radars:
                    r.pop(key, None)
            self.assertTrue(any(word in r for r in self.check(drop)), key)

    def test_a_kind_lost_is_refused_even_a_small_one(self):
        self.assertTrue(any("LEVEL_CROSSING" in r for r in self.check(lambda rs: [r for r in rs if r["type"] != "LEVEL_CROSSING"])))

        def retyped(radars):
            for r in radars:
                if r["type"] == "RED_LIGHT":
                    r["type"] = "FIXED"
        self.assertTrue(any("RED_LIGHT" in r for r in self.check(retyped)))

    def test_radars_put_elsewhere_are_refused(self):
        def moved(radars):
            for r in radars:
                r["lat"] += 0.02
        self.assertTrue(any("sans" in r or "perdus" in r for r in self.check(moved)))

    def test_without_a_previous_file_the_floors_still_hold(self):
        self.assertEqual(self.check(lambda rs: rs, previous=None), [])
        self.assertTrue(any("jamais moins" in r for r in self.check(lambda rs: rs[::2], previous=None)))

    def test_small_losses_adding_up_end_on_a_floor(self):
        pack, weeks = copy.deepcopy(FRANCE), 0
        while weeks < 20:
            before = self.file("old.json", pack)
            pack["radars"] = [r for k, r in enumerate(pack["radars"]) if k % 20]
            if self.reasons(c.check_radars(before, self.file("new.json", pack), self.manifest)):
                break
            weeks += 1
        self.assertLess(weeks, 4)


class Osm(Files):
    def doc(self, share=1.0):
        rnd = random.Random(2)
        items = [{"id": k, "pos": [rnd.uniform(43, 50), rnd.uniform(-1, 7)], "dir": 10, "sure": k % 5 < 3, "limit": 50} for k in range(4_000)]
        return {"items": items[: int(len(items) * share)], "sections": [{}] * 40, "places": [[]] * 39_000}

    def test_the_cameras_of_osm(self):
        old = self.file("old.json", self.doc())
        self.assertEqual(self.reasons(c.check_osm(old, self.file("new.json", self.doc(0.98)))), [])
        self.assertTrue(self.reasons(c.check_osm(old, self.file("new.json", self.doc(0.85)))))
        # 18/12/2026: the extract without its towns, and no direction read from the official texts.
        self.assertTrue(self.reasons(c.check_osm(old, self.file("new.json", {**self.doc(), "places": [[]] * 69}))))


class Tiles(Files):
    def check(self, new, old=MANIFEST):
        return self.reasons(c.check_tiles(self.file("old.json", old), self.file("new.json", new)))

    def test_an_ordinary_week_goes_through(self):
        self.assertEqual(self.check({**MANIFEST, "tiles": {n: s + 9_000 for n, s in TILES.items()}}), [])

    def test_the_first_manifest_with_counts_goes_through(self):
        self.assertEqual(self.check(MANIFEST, old={"tiles": TILES}), [])

    def test_a_tile_lost_or_emptied_is_refused(self):
        fewer = dict(TILES)
        del fewer["roads_97_4.json.gz"]
        self.assertTrue(self.check({**MANIFEST, "tiles": fewer}))
        self.assertTrue(self.check({**MANIFEST, "tiles": {**TILES, "roads_97_4.json.gz": 90_000}}))

    def test_what_the_tiles_hold_may_not_vanish(self):
        for key in ("segments", "limited", "junctions", "hazards", "tunnels"):
            counts = {**MANIFEST["counts"], key: MANIFEST["counts"][key] // 2}
            self.assertTrue(self.check({**MANIFEST, "counts": counts}), key)
        # The radar cars' files are not always there: tiles go without.
        self.assertEqual(self.check({**MANIFEST, "counts": {**MANIFEST["counts"], "patrols": 0}}), [])

    def test_limits_all_shifted_are_refused(self):
        self.assertTrue(self.check({**MANIFEST, "mean_kmh": 51.0}))


if __name__ == "__main__":
    unittest.main()
