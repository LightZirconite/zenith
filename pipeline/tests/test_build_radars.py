"""Merge rules of build_radars.py: which way each radar measures, and what may not be lost."""
import os
import sys
import unittest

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
    # places: only so that directions() runs; "said" is given directly.
    return {r["id"]: r for r in b.merge(officials, cameras, list(sections), places={"X": []})}


class Directions(unittest.TestCase):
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


class Sources(unittest.TestCase):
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
