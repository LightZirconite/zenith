"""Open inventories: formats, independent fallback, and association with the right road."""
import io
import json
import os
import sys
import unittest
import zipfile
from unittest.mock import patch

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
import build_radars as b
import road_sources as s
from road_points import RoadPoints


class Inventories(unittest.TestCase):
    def test_sct_fixed_width_projection_ranges_and_corrupt_coordinates(self):
        def row(pk, x, y):
            return f"{'A-2':12}{pk:12}{'120':12}{x:12}{y:12}\n"
        text = "(ETRS89)\n\nVia PK Velocitat X Y\n"
        text += row("445,35", "288075,4643", "4601625,063") * 2
        text += row("1,8 -3,0", "288075,4643", "4601625,063")
        text += row("99", "42552972", "457695385")
        # A Y field may run right up to the preceding X, with no separating whitespace.
        text += row("477,4", "315966,21470", "4611784,9372")
        cameras = s.sct_cameras(text.encode())
        self.assertEqual(len(cameras), 2)
        self.assertEqual(cameras[0], ["sct-a-2-445350", 41.538229, 0.459457, 120])
        with self.assertRaises(ValueError):
            s.sct_cameras(text.replace("ETRS89", "ED50").encode())

    def test_sct_keeps_road_direction_and_limits_without_announcing_a_second_camera(self):
        camera = {"id": 42, "type": "FIXED", "pos": (42.1, 2.3), "limit": 80, "dir": 80, "sure": True}
        rows = [["sct-1", 42.1, 2.3001, 90], ["sct-2", 42.1, 2.3024, 80], ["sct-3", 42.1, 2.5, 120]]
        out = b.merge([], [camera], [], inventories={"sct": {"rows": rows}})
        self.assertEqual([r["id"] for r in out], ["osm-n42", "sct-3"])
        self.assertEqual((out[0]["dir"], out[0]["limit"], out[0]["src"]), (80, 80, ["osm", "sct"]))
        self.assertIsNone(out[1].get("dir"))

    def test_brussels_active_cameras_only_preserving_known_lights(self):
        def feature(rid, lon, active=True):
            return {"properties": {"rid": rid, "active": active},
                    "geometry": {"type": "Point", "coordinates": [lon, 50.85]}}

        def rows(*features):
            return s.brussels_cameras(json.dumps({"type": "FeatureCollection", "numberReturned": len(features),
                                                  "features": features}).encode())

        data = rows(feature(1, 4.30), feature(2, 4.31, False), feature(3, 4.32), feature(4, 4.3201))
        self.assertEqual(len(data), 3)
        self.assertEqual(data[0], ["bxl-1", 50.85, 4.30, None])
        known = {"id": 123, "type": "RED_LIGHT", "pos": (50.85, 4.30001), "limit": None, "dir": 80, "sure": True}
        out = b.merge([], [known], [], inventories={"bxl": {"rows": data}})
        self.assertEqual([(r["id"], r["type"]) for r in out], [("osm-n123", "RED_LIGHT"), ("bxl-3", "FIXED")])
        self.assertIn("bxl", out[0]["src"])
        self.assertIsNone(out[1].get("dir"))
        self.assertIsNone(out[1]["limit"])
        with self.assertRaises(ValueError):
            rows(feature(1, 4.30), feature(1, 4.32))
        with self.assertRaises(ValueError):
            rows(feature(1, 50.85))

    def test_only_public_road_crossings(self):
        data = "mnemo;y_wgs84;x_wgs84\n" + "".join(f"CLASSE {c};48.{c};2\n" for c in ("00", "17", "21", "31", "41"))
        data += "CLASSE 10;NaN;2\nCLASSE 10;1;2\n"
        self.assertEqual(s.crossings(data.encode("utf-8-sig")), [(48.17, 2), (48.21, 2)])

    def test_town_signs_only_no_speed_limit_from_a_point_alone(self):
        data = io.BytesIO()
        with zipfile.ZipFile(data, "w") as archive:
            for region in ("a", "b"):
                archive.writestr(region + ".csv", 'code,coords\n"""EB10""=>NULL","47.1,2.1"\n"""B14""=>""30""","47.2,2"\n'
                                 '"""EB20""=>NULL","47.3,2"\n"""EB10""=>NULL","47.5,NaN"\n')
        self.assertEqual(s.town_signs(data.getvalue()), [(47.1, 2.1), (47.3, 2)])

    def test_partial_response_and_network_failure_keep_only_the_affected_copies(self):
        old = {name: {"rows": [1] * 10, "credit": name, "fetched": "2026-01-01"} for name in s.MIN_ROWS}
        with patch.object(s, "MIN_ROWS", dict.fromkeys(old, 3)), patch.object(s, "source", side_effect=[
            OSError("timeout"), {"rows": [1] * 7}, {"rows": [1] * 7}, {"rows": [2] * 8, "credit": "DSR"},
        ]):
            result = s.refresh(old)
        self.assertEqual(result["crossings"], old["crossings"])
        self.assertEqual(result["bxl"], old["bxl"])
        self.assertEqual(result["sct"], old["sct"])
        self.assertEqual(result["signs"]["rows"], [2] * 8)


class Matches(unittest.TestCase):
    road = [(48.999, 2), (49, 2), (49.001, 2)]
    rail = [(49.0002, 1.999), (49.0002, 2.001)]
    inventory = {"crossings": {"rows": [(49.00021, 2.00001), (49.00024, 2)]}, "signs": {"rows": [(49, 2.00006)]}}

    def test_project_to_road_and_merge_tracks(self):
        points = RoadPoints(self.inventory, [])
        points.way(1, self.road)
        points.way(2, self.rail, rail=True)
        self.assertEqual(points.matches(), ({1: {1}}, {1: [(1, (49.0002, 2))]}))

    def test_short_edges_of_one_road_are_not_parallel_roads(self):
        points = RoadPoints(self.inventory, [])
        points.way(1, [(49, 2), (49.00016, 2), (49.00019, 2), (49.000205, 2), (49.00024, 2), (49.001, 2)])
        points.way(2, self.rail, rail=True)
        # The inventory coordinate projects on edge 3. The rails cross the preceding edge.
        self.assertEqual(points.matches()[1], {1: [(2, (49.0002, 2))]})

    def test_sign_on_a_continuous_street_but_not_next_to_two_arms_of_a_loop(self):
        points = RoadPoints(self.inventory, [])
        points.way(1, [(48.999, 2), (48.99996, 2), (49, 2), (49.00005, 2), (49.001, 2)])
        self.assertEqual(points.matches()[0], {1: {2}})
        loop = RoadPoints(self.inventory, [])
        loop.way(1, self.road + [(49.001, 2.0001), (49, 2.0001), (48.999, 2.0001)])
        self.assertEqual(loop.matches()[0], {})

    def test_no_parallel_road_bridge_or_duplicate(self):
        points = RoadPoints(self.inventory, [])
        points.way(1, self.road)
        points.way(2, self.rail, rail=True)
        points.way(3, [(x, y + 0.00005) for x, y in self.road])
        self.assertEqual(points.matches(), ({}, {}))
        points = RoadPoints(self.inventory, [])
        points.way(1, self.road, eligible=False)
        points.way(2, self.rail, rail=True)
        self.assertEqual(points.matches(), ({}, {}))
        points = RoadPoints(self.inventory, [(49.00023, 2)])
        points.way(1, self.road)
        points.way(2, self.rail, rail=True)
        self.assertEqual(points.matches()[1], {})

    def test_requires_an_actual_intersection_and_a_close_vertex_for_the_sign(self):
        points = RoadPoints(self.inventory, [])
        points.way(1, self.road[::2])
        points.way(2, [(49.0002, 1.999), (49.0002, 1.99998)], rail=True)
        self.assertEqual(points.matches(), ({}, {}))
