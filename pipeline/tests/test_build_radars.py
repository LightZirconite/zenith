"""Merge rules of build_radars.py: which way each radar measures, and what may not be lost."""
import json
import os
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
import build_radars as b  # noqa: E402

HERE = (45.0, 5.0)


def north(metres, east=0.0):
    return (HERE[0] + metres / 111_195, HERE[1] + east / 78_626)


def official(rid="fr-1", kind="FIXED", pos=HERE, limit=80, **more):
    return {"id": rid, "pos": pos, "type": kind, "limit": limit, "src": ["gouv"], **more}


def camera(rid, pos, direction, sure=True, kind="FIXED", limit=80):
    return {"id": rid, "pos": pos, "type": kind, "limit": limit, "dir": direction, "sure": sure}


def merged(officials, cameras, sections=()):
    return {r["id"]: r for r in b.merge(officials, cameras, list(sections), places={"X": []})}


class Directions(unittest.TestCase):
    def test_group_limit_cannot_replace_the_limits_of_its_cameras(self):
        nodes = [{"type": "node", "id": i, "lat": lat, "lon": lon,
                  "tags": {"highway": "speed_camera", "maxspeed": speed}}
                 for i, ((lat, lon), speed) in enumerate([(HERE, "110"), (north(200), "80")])]
        group = {"type": "relation", "id": 5, "tags": {"enforcement": "maxspeed", "maxspeed": "130"},
                 "members": [{"type": "node", "ref": i, "role": "device"} for i in (0, 1)]}
        cameras, _ = b.osm_items(nodes + [group])
        self.assertEqual({r["id"]: r["limit"] for r in cameras}, {0: 110, 1: 80})

    def test_group_with_an_unavailable_device_does_not_invent_a_limit(self):
        node = {"type": "node", "id": 1, "lat": HERE[0], "lon": HERE[1]}
        group = {"type": "relation", "id": 5, "tags": {"enforcement": "maxspeed", "maxspeed": "90"},
                 "members": [{"type": "node", "ref": i, "role": "device"} for i in (1, 2)]}
        cameras, _ = b.osm_items([node, group])
        self.assertEqual([r["limit"] for r in cameras], [None])
        node["tags"] = {"maxspeed": "80"}
        cameras, _ = b.osm_items([node, group])
        self.assertEqual([r["limit"] for r in cameras], [80])

    def test_a_single_device_relation_still_supplies_its_limit_in_either_order(self):
        node = {"type": "node", "id": 1, "lat": HERE[0], "lon": HERE[1]}
        device = {"type": "node", "ref": 1, "role": "device"}
        group = {"type": "relation", "id": 5, "tags": {"enforcement": "maxspeed", "maxspeed": "90"},
                 "members": [device, dict(device, ref=2)]}
        single = {"type": "relation", "id": 6, "tags": {"enforcement": "maxspeed", "maxspeed": "80"},
                  "members": [device, device]}
        for relations in ([group, single], [single, group]):
            cameras, _ = b.osm_items([node] + relations)
            self.assertEqual([r["limit"] for r in cameras], [80])

    def test_group_does_not_aim_a_camera_across_the_road_by_its_nearest_endpoint(self):
        # A27: the first device sits just behind and off to the side of the common start.
        nodes = [{"type": "node", "id": i, "lat": lat, "lon": lon} for i, (lat, lon) in
                 enumerate([HERE, north(5000), north(-6, 6), north(4950)])]
        group = {"type": "relation", "id": 5, "tags": {"enforcement": "maxspeed"},
                 "members": [{"type": "node", "ref": i, "role": role}
                             for i, role in enumerate(["from", "to", "device", "device"])]}
        cameras, _ = b.osm_items(nodes + [group])
        self.assertEqual([(r["id"], r["dir"], bool(r.get("sure"))) for r in cameras],
                         [(2, None, False), (3, 0, True)])

    def test_multiple_devices_and_opposite_approaches_in_the_same_relation(self):
        nodes = [{"type": "node", "id": i, "lat": lat, "lon": lon} for i, (lat, lon) in
                 enumerate([north(-150), north(150), HERE, north(0, 100)])]
        relation = {"type": "relation", "id": 5, "tags": {"enforcement": "traffic_signals"},
                    "members": [{"type": "node", "ref": i, "role": role}
                                for i, role in enumerate(["from", "from", "device", "device"])]}
        cameras, sections = b.osm_items(nodes + [relation])
        self.assertEqual([(r["id"], r["type"], r["dir"]) for r in cameras], [(2, "RED_LIGHT", None), (3, "RED_LIGHT", None)])
        self.assertEqual(sections, [])

    def test_without_towns_a_camera_look_is_still_only_an_axis(self):
        r, = b.merge([], [camera(12, HERE, 200, sure=False)], [])
        self.assertEqual((r["dir"], r["axis"]), (None, 20))

    def test_two_cameras_facing_two_ways_are_two_radars(self):
        # fr-12553: one camera per carriageway, one official radar.
        out = merged([official()], [camera(1, north(5), 317.6), camera(2, north(-20), 136.6)])
        self.assertEqual(set(out), {"fr-1", "osm-n2"})
        self.assertEqual((out["fr-1"]["dir"], out["osm-n2"]["dir"]), (317.6, 136.6))

    def test_the_arms_of_a_crossroads_keep_their_red_light(self):
        out = merged([official(kind="RED_LIGHT", limit=None)],
                     [camera(1, north(5), 10, kind="RED_LIGHT"), camera(2, north(0, 30), 100, kind="RED_LIGHT")])
        self.assertEqual({r["dir"] for r in out.values()}, {10, 100})

    def test_a_camera_mapped_twice_the_same_way_is_one_radar(self):
        out = merged([official()], [camera(1, north(5), 317.6), camera(2, north(30), 300)])
        self.assertEqual((set(out), out["fr-1"]["dir"]), ({"fr-1"}, 317.6))

    def test_a_sure_direction_beats_a_nearer_look(self):
        out = merged([official()], [camera(1, north(1), 90, sure=False), camera(2, north(30), 180)])
        self.assertEqual((set(out), out["fr-1"]["dir"]), ({"fr-1"}, 180))

    def test_a_look_never_makes_a_second_radar(self):
        # A camera that flashes faces looks against the traffic: opposite looks prove nothing.
        out = merged([official()], [camera(1, north(1), 0, sure=False), camera(2, north(30), 180, sure=False)])
        self.assertEqual(set(out), {"fr-1"})
        self.assertNotIn("toward", out["fr-1"])
        self.assertEqual((out["fr-1"]["dir"], out["fr-1"]["axis"]), (None, 0))

    def test_the_camera_the_official_text_agrees_with_is_the_radars(self):
        out = merged([official(said=135)], [camera(1, north(1), 317), camera(2, north(25), 137)])
        self.assertEqual((out["fr-1"]["dir"], out["osm-n1"]["dir"]), (137, 317))

    def test_a_relation_against_the_text_leaves_both_ways(self):
        out = merged([official(said=135)], [camera(1, north(1), 317)])
        self.assertEqual((set(out), out["fr-1"]["dir"]), ({"fr-1"}, None))

    def test_a_turret_measures_both_ways_of_its_road_not_another_road(self):
        turret = dict(both=True, said=0)
        out = merged([official(**turret)], [camera(1, north(1), 0), camera(2, north(30), 180)])
        self.assertEqual((set(out), out["fr-1"]["dir"], out["fr-1"]["axis"]), ({"fr-1"}, None, 0))
        out = merged([official(**turret)], [camera(1, north(1), 0), camera(2, north(30), 90)])
        self.assertEqual(set(out), {"fr-1", "osm-n2"})

    def test_each_official_radar_gets_its_own_camera(self):
        # Two official radars 100 m apart, one per way; both cameras stand nearer to the first.
        out = merged([official(said=0), official("fr-2", pos=north(100), said=180)],
                     [camera(1, north(5), 2), camera(2, north(30), 182)])
        self.assertEqual({i: r["dir"] for i, r in out.items()}, {"fr-1": 2, "fr-2": 182})

    def test_a_camera_the_text_contradicts_is_not_folded_into_that_radar(self):
        out = merged([official(said=0)], [camera(1, north(120), 180)])
        self.assertEqual(set(out), {"fr-1", "osm-n1"})
        self.assertEqual(out["fr-1"]["toward"], 0)

    def test_a_section_keeps_its_own_cameras(self):
        end = official("fr-9", "SECTION_END", north(3_000))
        out = merged([end], [camera(1, north(3_000), 180)], [{"id": 7, "from": HERE, "to": north(3_000), "limit": 90}])
        self.assertEqual({r["type"] for r in out.values()}, {"SECTION_START", "SECTION_END"})
        self.assertEqual(out["sec-r7"]["end"], "fr-9")

    def test_section_references_its_generated_end(self):
        out = merged([], [], [{"id": 7, "from": HERE, "to": north(3_000), "limit": 90}])
        self.assertEqual(out["sec-r7"]["end"], "sec-r7-end")


class GroupedSections(unittest.TestCase):
    @staticmethod
    def cameras():
        # A pair of speed cameras beside the endpoints, with no average_speed tag.
        nodes = [{"type": "node", "id": i, "lat": lat, "lon": lon, "tags": {"maxspeed": "110"}}
                 for i, (lat, lon) in enumerate([north(10), north(5_260), HERE, north(5_200)])]
        group = {"type": "relation", "id": 7, "tags": {"enforcement": "maxspeed", "maxspeed": "130"},
                 "members": [{"type": "node", "ref": i, "role": role}
                             for i, role in enumerate(["from", "to", "device", "device"])]}
        cameras, sections = b.osm_items(nodes + [group])
        assert not sections
        return json.loads(json.dumps(cameras))

    @staticmethod
    def end(**overrides):
        fields = dict(kind="SECTION_END", pos=north(5_180), limit=110, end_len=5_200, said=15)
        return official(**(fields | overrides))

    def test_confirmed_group_starts_the_official_section_only_once(self):
        for cams in (self.cameras(), self.cameras()[::-1]):
            out = merged([self.end()], cams)
            self.assertEqual(set(out), {"osm-n2", "fr-1"})
            start = out["osm-n2"]
            self.assertEqual((start["type"], start["limit"], start.get("len"), start.get("end"), start["dir"]),
                             ("SECTION_START", 110, 5_200, "fr-1", 0))
            self.assertNotIn("len", out["fr-1"])  # no second start calculated by the app

    def test_a_camera_pair_alone_or_conflicting_official_data_cannot_start_a_section(self):
        for overrides in (None, {"end_len": 4_000}, {"said": 180}, {"said": None}, {"limit": 90},
                          {"kind": "FIXED"}, {"pos": north(5_500)}):
            with self.subTest(fields=overrides):
                out = merged([] if overrides is None else [self.end(**overrides)], self.cameras())
                self.assertEqual(out["osm-n2"]["type"], "FIXED")
                self.assertNotIn("end", out["osm-n2"])

    def test_conflicting_endpoints_and_directions_do_not_create_a_section(self):
        for other in ({"dir": 180, "sure": True}, {"group_ends": [3, 4]}, {"limit": 90}):
            with self.subTest(other=other):
                cams = self.cameras()
                cams[0].update(other)
                out = merged([self.end()], cams)
                self.assertEqual(out["osm-n2"]["type"], "FIXED")
                self.assertEqual(out["fr-1"]["len"], 5_200)

    def test_multiple_candidates_for_the_same_end_keep_the_virtual_start(self):
        cams = self.cameras()
        cams.append(dict(cams[0], id=4, pos=north(25)))
        out = merged([self.end()], cams)
        self.assertNotIn("SECTION_START", {r["type"] for r in out.values()})
        self.assertEqual(out["fr-1"]["len"], 5_200)

    def test_an_explicit_section_wins_over_a_pair_of_cameras(self):
        section = {"id": 9, "from": HERE, "to": north(5_200), "limit": 110}
        out = merged([self.end()], self.cameras(), [section])
        self.assertEqual(set(out), {"sec-r9", "fr-1"})
        self.assertEqual(out["sec-r9"]["end"], "fr-1")


class Sources(unittest.TestCase):
    def test_bad_positions_and_duplicates_cannot_poison_either_official_cache(self):
        zone = {"id": "z", "pts": [HERE, north(500)]}
        good = {"gouv": {"radars": [official(), official("fr-2")], "url": "old"},
                "sr": {"radars": [official()], "zones": [zone]}}
        for broken in ([official(pos=(float("nan"), 2)), official("fr-2")], [official(), official()]):
            with tempfile.TemporaryDirectory() as folder:
                path = os.path.join(folder, "old.json")
                with open(path, "w", encoding="utf-8") as file:
                    json.dump(good, file)
                with patch.object(b, "official", return_value=(broken, "new")), patch.object(
                    b, "securite_routiere", return_value=([official()], [{"id": "z", "pts": [HERE, (0, 0)]}])
                ):
                    gouv, url, _, zones = b.official_sources(path)
                self.assertEqual((url, gouv, zones), ("old", good["gouv"]["radars"], [zone]))
                with open(path, encoding="utf-8") as file:
                    self.assertEqual(json.load(file)["gouv"]["url"], "old")

    def test_urban_speed_camera_on_the_map_alone_keeps_both_directions(self):
        data = [{"id": 321, "type": "urbain", "lat": 45, "lng": 5}]
        with patch.object(b, "fetch", return_value=json.dumps(data)), patch.object(b, "sr_detail", return_value={"limit": 50}), \
                patch.object(b.time, "sleep"):
            sr, _ = b.securite_routiere(set(), set(), {})
        for gouv in ([], [official("fr-321", limit=50)]):
            radar = b.merge_official(gouv, sr)[0]
            self.assertTrue(radar.get("both"))
            self.assertIsNone(b.directions([dict(radar, said=90)])[0].get("toward"))

    def test_official_radars_are_never_folded(self):
        out = merged([official(), official("fr-2", pos=north(40))], [])
        self.assertEqual(set(out), {"fr-1", "fr-2"})

    def test_a_copy_from_another_source_is_folded(self):
        out = merged([official(limit=None)], [camera(1, north(120), 90, sure=False, limit=80)])
        self.assertEqual((set(out), out["fr-1"]["limit"]), ({"fr-1"}, 80))

    def test_urban_radars_numbered_like_red_lights_are_red_lights(self):
        out = b.merge_official([official("fr-FE1", limit=None), official("fr-2", pos=north(500))], [])
        self.assertEqual([r["type"] for r in out], ["RED_LIGHT", "FIXED"])

    def test_a_list_much_smaller_than_its_copy_counts_as_down(self):
        with self.assertRaises(ValueError):
            b.broken("radars", [0] * 79, [0] * 100)
        b.broken("radars", [0] * 80, [0] * 100)


if __name__ == "__main__":
    unittest.main()
