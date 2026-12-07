import unittest

import numpy as np

from full_lite_cv import Corpus
from synthetic_lite_training import choose_threshold, source_weights, trial_blocks
from synthetic_persian_data import ExclusionIndex, FRESH_HAM, FRESH_SPAM, TRAIN_HAM, TRAIN_SPAM, parse_scenarios, signature


class SyntheticLiteTests(unittest.TestCase):
    def test_authored_fresh_families_use_different_scenarios_from_training(self):
        for train, fresh in ((TRAIN_HAM, FRESH_HAM), (TRAIN_SPAM, FRESH_SPAM)):
            self.assertFalse({x.category for x in parse_scenarios(train)} &
                             {x.category for x in parse_scenarios(fresh)})

    def test_near_duplicate_excludes_rephrased_legacy_template(self):
        index = ExclusionIndex()
        index.add(signature("پذیرش جلسه گفتگو برای حضور فردا در سالن مرکزی انجام خواهد شد"))
        self.assertIsNone(index.collision(signature("شماره قبض برق واحد قبلی روی برگه بود")))
        self.assertEqual(index.collision(signature("پذیرش جلسه گفتگو برای حضور فردا در سالن مرکزی انجام خواهد شد.")),
                         "normalized_duplicate")
        changed = signature("پذیرش جلسه گفتگو برای حضور فردا در سالن مرکزی انجام خواهد شد حضوری")
        self.assertEqual(index.collision(changed), "near_duplicate")

    def test_source_weight_budget_enforces_real_priority_in_each_class(self):
        y = np.tile([0, 1], 12)
        groups = np.arange(len(y))
        corpus = Corpus({}, y, groups, groups, np.zeros(len(y), dtype=bool), np.zeros(len(y), dtype=bool))
        config = trial_blocks()[0][2]
        weights, totals = source_weights(corpus, np.arange(6), np.arange(6, len(y)), config, (None, None))
        self.assertTrue(np.all(weights > 0))
        for mode in totals.values():
            self.assertLessEqual(mode["synthetic_to_real_ratio"], config.synthetic_budget + 1e-12)

    def test_threshold_uses_separate_source_false_positive_budgets(self):
        y = np.r_[np.ones(8, dtype=int), np.zeros(2000, dtype=int)]
        synthetic = np.r_[np.zeros(4, dtype=bool), np.ones(4, dtype=bool),
                          np.zeros(1000, dtype=bool), np.ones(1000, dtype=bool)]
        raw = np.r_[.9, .8, .7, .6, .9, .8, .7, .6, .75, .65, np.zeros(998), .75, .65, np.zeros(998)]
        mask = np.zeros(len(y), dtype=bool)
        cutoff, detail = choose_threshold(y, raw, mask, synthetic)
        decision = raw >= cutoff
        self.assertEqual(detail["allowed_fp"], [1, 1])
        self.assertFalse(detail["fallback"])
        self.assertEqual(sum(decision & (y == 0) & synthetic), 1)
        self.assertEqual(sum(decision & (y == 0) & ~synthetic), 1)
        self.assertEqual(sum(decision & (y == 1)), 6)


if __name__ == "__main__":
    unittest.main()
