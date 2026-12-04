"""New top-five rank scoring is independent of the historical evaluation board."""

import unittest

from rank_score import rank_score, score, summarize_ranks


class RankScoreTest(unittest.TestCase):
    def test_five_exponential_positions_and_cutoff(self):
        self.assertEqual([rank_score(i) for i in range(1, 7)],
                         [100.0, 75.0, 56.25, 42.1875, 31.640625, 0.0])
        self.assertEqual(rank_score(100), 0.0)
        self.assertEqual(rank_score(-1), 0.0)
        self.assertEqual(rank_score(None), 0.0)
        # The historical CLI still has different units and defaults.
        self.assertEqual([score(i) for i in range(1, 6)], [1, .5, .25, .125, 0])

    def test_partial_capture_is_not_a_miss(self):
        self.assertIsNone(rank_score(-1, complete=False))
        self.assertIsNone(rank_score(None, complete=False))
        result = summarize_ranks(iter([2, -1, None, 4]), complete=False)
        self.assertEqual((result["count"], result["scored"], result["unknown"]), (4, 2, 2))
        self.assertEqual(result["rank_counts"]["miss"], 0)
        self.assertEqual(result["weighted_score"], (75 + 42.1875) / 2)
        self.assertIsNone(summarize_ranks([])["weighted_score"])
        self.assertIsNone(summarize_ranks([None], complete=False)["weighted_score"])
        self.assertEqual(summarize_ranks([None, -1])["weighted_score"], 0)

    def test_distribution_is_exclusive_and_hits_are_cumulative(self):
        result = summarize_ranks([1, 1, 2, 3, 4, 5, 6, 120, -1, None])
        self.assertEqual((result["top1"], result["top3"], result["top5"]), (2, 4, 6))
        self.assertEqual(result["rank_counts"],
                         {"1": 2, "2": 1, "3": 1, "4": 1, "5": 1, "6+": 2, "miss": 2})
        self.assertEqual(result["weighted_score"], (200 + 75 + 56.25 + 42.1875 + 31.640625) / 10)

    def test_bad_rank_does_not_silently_inflate_or_lower_scores(self):
        for invalid in [True, False, 0, -2, 2.5, "3"]:
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                rank_score(invalid)


if __name__ == "__main__":
    unittest.main()
