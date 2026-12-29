"""harvest_lufop.py against a pretended Lufop that answers, stalls or refuses."""
import io
import json
import os
import sys
import tempfile
import time
import unittest
import urllib.error
from unittest import mock

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

import harvest_lufop as lufop

DAY = lufop.DAY_S


def refused(code):
    return urllib.error.HTTPError(lufop.API, code, "refused", {}, io.BytesIO())


def circles(count, age_days=8, **more):
    """[count] French circles far from each other, read [age_days] ago."""
    last = int(time.time()) - int(age_days * DAY)
    return [{"lat": 42.0 + k * 0.05, "lon": 2.0, "r": 5.0, "last": last, "fr": True, **more} for k in range(count)]


class WithBase(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.path = os.path.join(tmp.name, "lufop.json")

    def write(self, cells, calls=()):
        with open(self.path, "w", encoding="utf-8") as f:
            json.dump({"v": 1, "grid": lufop.GRID_VERSION, "cells": cells, "radars": {}, "calls": list(calls)}, f)


class Harvest(WithBase):
    def run_with(self, answers, *more):
        """Runs the harvest; [answers](k) is the k-th answer, an exception is raised. Returns the
        number of calls sent, the base written and what was printed."""
        sent = []

        def query(key, cell):
            sent.append(cell["lat"])
            answer = answers(len(sent) - 1)
            if isinstance(answer, Exception):
                raise answer
            return answer

        with mock.patch.object(lufop, "query", query), mock.patch.object(lufop.time, "sleep"), \
                mock.patch.dict(os.environ, {"LUFOP_API_KEY": "k"}), \
                mock.patch.object(sys, "argv", ["harvest_lufop.py", self.path, "150", *more]), \
                mock.patch("sys.stdout", new_callable=io.StringIO) as out:
            lufop.main()
        with open(self.path, encoding="utf-8") as f:
            return sent, json.load(f), out.getvalue()

    def test_a_slow_answer_costs_one_circle_not_the_run(self):
        self.write(circles(40))
        sent, db, _ = self.run_with(lambda k: TimeoutError("The read operation timed out") if k % 5 == 1 else [], "all")
        self.assertEqual(40, len(sent))
        self.assertEqual(40, len(set(sent)), "a slow circle is not asked again at once")
        self.assertEqual(8, sum("failed" in c for c in db["cells"]))

    def test_every_call_sent_counts_in_the_quota(self):
        now = int(time.time())
        self.write(circles(200), calls=[now - 3600] * 100)
        sent, db, _ = self.run_with(lambda k: TimeoutError() if k % 2 else [], "all")
        self.assertEqual(50, len(sent))
        self.assertEqual(150, len(db["calls"]))
        sent, _, _ = self.run_with(lambda k: [], "all")
        self.assertEqual([], sent)

    def test_a_chained_run_never_sends_more_than_its_share(self):
        self.write(circles(200))
        sent, _, _ = self.run_with(lambda k: ConnectionResetError() if k % 2 else [])
        self.assertTrue(lufop.RUN_SHARE[0] <= len(sent) <= lufop.RUN_SHARE[1], len(sent))

    def test_lufop_down_stops_the_run(self):
        self.write(circles(40))
        sent, _, out = self.run_with(lambda k: urllib.error.URLError(TimeoutError()), "all")
        self.assertEqual(lufop.MAX_SLOW, len(sent))
        self.assertIn("::warning::", out)

    def test_a_refusal_stops_the_run_at_once(self):
        for answer in (refused(403), refused(429), RuntimeError("Lufop error: quota"), ValueError("not JSON")):
            with self.subTest(answer=answer):
                self.write(circles(40))
                sent, _, out = self.run_with(lambda k: answer, "all")
                self.assertEqual(1, len(sent))
                self.assertIn("::warning::", out)

    def test_a_refusal_after_a_slow_answer_stops_too(self):
        self.write(circles(40))
        sent, _, _ = self.run_with(lambda k: [TimeoutError(), refused(403)][k], "all")
        self.assertEqual(2, len(sent))

    def test_a_server_error_is_a_slow_answer(self):
        self.write(circles(10))
        sent, _, _ = self.run_with(lambda k: refused(502) if k == 0 else [], "all")
        self.assertEqual(10, len(sent))


class FranceInTime(WithBase):
    def check(self):
        with mock.patch.object(sys, "argv", ["harvest_lufop.py", "check", self.path]), \
                mock.patch("sys.stdout", new_callable=io.StringIO):
            lufop.main()

    def test_a_week_and_a_bit_is_in_time(self):
        self.write(circles(5, age_days=8))
        self.check()

    def test_a_french_circle_left_too_long_fails_the_run(self):
        self.write(circles(5, age_days=1) + circles(2, age_days=12))
        with self.assertRaises(SystemExit) as stop:
            self.check()
        self.assertIn("::error::Lufop : 2 zones", str(stop.exception.code))

    def test_abroad_and_answers_being_confirmed_are_not_late(self):
        self.write(circles(3, age_days=40, fr=False) + circles(1, age_days=12, low=int(time.time()) - DAY))
        self.check()

    def test_the_children_of_a_split_circle_have_their_own_age(self):
        now = int(time.time())
        parent = circles(1)[0]
        self.write(lufop.split(parent, now))
        self.check()
        self.write(lufop.split(parent, now - 11 * DAY))
        with self.assertRaises(SystemExit):
            self.check()

    def test_no_base_yet(self):
        self.check()


if __name__ == "__main__":
    unittest.main()
