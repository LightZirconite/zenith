import datetime
import gzip
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

import build_patrols as bp

FIRST = datetime.date(2024, 1, 1)  # a Monday
LAT, LON = 47.505, 2.5075  # the middle of a ~1 km cell
STEP = 0.00025  # ~28 m along the road, less than the grid's reach


def road(lat=LAT, points=30):
    return [(lat, LON - 0.004 + i * STEP) for i in range(points)]


def coords(points):
    return [round(c, 6) for p in points for c in p]


def measures(days, hour, points):
    return [f"{FIRST + datetime.timedelta(days=d)} {hour:02d}:15;{lat} {lon};82;80" for d in days for lat, lon in points]


def collect(*lots):
    """The files' result; one far measure on the year's last day, so that every test has 365 days."""
    c = bp.Collector()
    lines = ["date;position;mesure;limite"] + [line for lot in lots for line in lot] + measures([364], 3, [(50.0, 3.0)])
    c.add([line + "\n" for line in lines], "essai.csv")
    return c.result()


def grid(result):
    with tempfile.TemporaryDirectory() as folder:
        path = os.path.join(folder, "patrols.json.gz")
        bp.write(path, result, [])
        return bp.PatrolGrid(path)


def hours(mask):
    return [b for b in range(8) if mask >> b & 1]


def days(mask):
    return [d for d in range(7) if mask >> 8 + d & 1]


class Slots(unittest.TestCase):
    def test_how_often_the_cars_come_is_what_counts(self):
        # The same habits, every day in the afternoon: often enough or not.
        self.assertEqual(hours(bp.slots_of([6] * 7, [0, 0, 0, 0, 0, 42, 0, 0])), [5])
        self.assertEqual(bp.slots_of([5] * 7, [0, 0, 0, 0, 0, 35, 0, 0]), 0)

    def test_a_day_without_cars_makes_the_others_likelier(self):
        week = [7, 7, 7, 7, 7, 0, 0]  # 35 days, none at the week-end
        mask = bp.slots_of(week, [0, 0, 0, 35, 10, 0, 0, 0])
        self.assertEqual((hours(mask), days(mask)), ([3], [0, 1, 2, 3, 4]))

    def test_every_other_monday_is_a_habit_of_mondays(self):
        mask = bp.slots_of([26, 0, 0, 0, 0, 0, 0], [0, 0, 0, 0, 0, 26, 0, 0])
        self.assertEqual((hours(mask), days(mask)), ([5], [0]))

    def test_a_few_days_make_no_habit(self):
        self.assertEqual(bp.slots_of([4, 0, 0, 0, 0, 0, 0], [0, 0, 0, 4, 0, 0, 0, 0]), 0)
        self.assertEqual(bp.slots_of([0] * 7, [0] * 8), 0)


class Roads(unittest.TestCase):
    def test_a_road_driven_often_is_marked_at_its_hours(self):
        weekdays = [d for d in range(364) if d % 7 < 5 and d % 3 == 0]
        mask = grid(collect(measures(weekdays, 16, road()))).mask_of(coords(road()))
        self.assertEqual((hours(mask), days(mask)), ([5], [0, 1, 2, 3, 4]))

    def test_a_road_driven_twice_a_month_on_any_day_is_not(self):
        result = collect(measures(range(0, 364, 15), 16, road()))
        self.assertEqual((result["cells"], result["points"]), ([], []))

    def test_only_the_last_year_counts(self):
        old = measures([d for d in range(-365, 0) if d % 2], 16, road())
        self.assertEqual(collect(old)["cells"], [])

    def test_a_street_taken_once_beside_a_road_driven_often_is_not_marked(self):
        side = road(LAT + 0.002)  # ~220 m north, same cell
        often = measures(range(0, 364, 4), 16, road())
        once = grid(collect(often, measures([100], 16, side)))
        self.assertGreater(once.mask_of(coords(road())), 0)
        self.assertEqual(once.mask_of(coords(side)), 0)
        self.assertGreater(grid(collect(often, measures([100, 200], 16, side))).mask_of(coords(side)), 0)

    def test_the_rules_go_with_the_result(self):
        # A rule changed makes the next run read the files again.
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "patrols.json.gz")
            bp.write(path, collect(measures(range(0, 364, 4), 16, road())), [{"name": "essai.csv"}])
            with gzip.open(path, "rt", encoding="utf-8") as f:
                self.assertEqual(bp.json.load(f)["rules"], bp.RULES)


if __name__ == "__main__":
    unittest.main()
