import unittest

from key_latency_report import check_smoke


def sample(at, length, total=40_000):
    return dict(at=at, len=length, total=total, layout="t9", trigger="up", dropped=0)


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
