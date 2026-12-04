import unittest

from unittest.mock import mock_open, patch

from key_latency_report import check_smoke, parse, summarize


def sample(at, length, total=40_000):
    return dict(at=at, len=length, total=total, layout="t9", trigger="up", dropped=0)


class KeyLatencyAttributionTest(unittest.TestCase):
    def test_releases_are_separate_from_early_settlement_and_unknown_callbacks(self):
        log = """CyIMELatency: layout=t9 len=1 at=100 downAt=40 trigger=early total=50000 downTotal=110000 submitTotal=47000
CyIMELatency: layout=t9 len=2 at=100 downAt=70 trigger=up total=30000 downTotal=60000 submitTotal=29000
CyIMELatency: layout=t9 len=3 at=0 downAt=0 trigger=unknown total=-1 downTotal=-1 submitTotal=20000
"""
        with patch("builtins.open", mock_open(read_data=log)):
            self.assertEqual([r["total"] for r in parse("unused")], [50000, 30000])
            rows = parse("unused", include_unknown=True)
        stats = summarize(rows)["t9/short"]
        self.assertEqual(stats["triggers"], {"early": 1, "up": 1, "unknown": 1})
        self.assertEqual(stats["releaseTotal"], {"n": 1, "p50": 30, "p95": 30})
        self.assertEqual(stats["downTotal"], {"n": 2, "p50": 60, "p95": 110})
        self.assertEqual(stats["submitTotal"]["p50"], 29)
        self.assertEqual(check_smoke(rows, ["123"], 1, "t9", 200)[0], 2)

    def test_old_capture_does_not_invent_down_times(self):
        with patch("builtins.open", mock_open(read_data="CyIMELatency: layout=t9 len=1 at=15 trigger=up total=42000")):
            rows = parse("unused")
        self.assertNotIn("downAt", rows[0])
        self.assertEqual(summarize(rows), {"t9/short": {"n": 1, "total": {"p50": 42, "p95": 42}}})


class KeyLatencySmokeTest(unittest.TestCase):
    def check(self, rows):
        return check_smoke(rows, ["63", "2"], 1, "t9", 200)[0]

    def test_one_slow_frame_fails_even_when_other_keys_are_fast(self):
        self.assertEqual(self.check([sample(1, 1), sample(2, 2, 200_000), sample(3, 1)]), 0)
        self.assertEqual(self.check([sample(1, 1), sample(2, 2, 200_001), sample(3, 1)]), 1)

    def test_missing_key_or_failed_word_reset_invalidates_capture(self):
        self.assertEqual(self.check([sample(1, 1), sample(2, 2)]), 2)
        self.assertEqual(self.check([sample(1, 1), sample(2, 2), sample(3, 3)]), 2)

    def test_repeated_event_or_wrong_layout_cannot_substitute_for_expected_key(self):
        self.assertEqual(self.check([sample(1, 1), sample(1, 2), sample(3, 1)]), 2)
        self.assertEqual(self.check([sample(1, 1), sample(2, 2), dict(sample(3, 1), layout="qwerty")]), 2)

    def test_actual_cadence_excludes_the_pause_between_words_and_rejects_drift(self):
        rows = [sample(10, 1), sample(60, 2), sample(560, 1), sample(610, 2)]
        self.assertEqual(check_smoke(rows, ["63", "64"], 1, "t9", 200, 50)[0], 0)
        rows[1]["at"] += 2
        rows[3]["at"] += 2
        self.assertEqual(check_smoke(rows, ["63", "64"], 1, "t9", 200, 50)[0], 2)

    def test_a_late_key_and_a_catch_up_burst_do_not_average_out(self):
        rows = [sample(at, length) for length, at in enumerate([10, 60, 140, 160, 210], 1)]
        code, message = check_smoke(rows, ["23456"], 1, "t9", 200, 50)
        self.assertEqual(code, 2)
        self.assertIn("2/4 intervals", message)
