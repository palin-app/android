import unittest

import numpy as np

from full_lite_cv import Corpus
from lite_transfer_normalization import normalize_transfer
from practical_operating_review import reference_cost
from practical_persian_data import plan
from synthetic_lite_training import choose_threshold, practical_cost, source_weights, trial_blocks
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
        config = trial_blocks()[0][0]
        weights, totals = source_weights(corpus, np.arange(6), np.arange(6, len(y)), config, (None, None))
        self.assertTrue(np.all(weights > 0))
        for mode in totals.values():
            self.assertLessEqual(mode["synthetic_to_real_ratio"], config.synthetic_budget + 1e-12)

    def test_operating_cost_can_prefer_more_than_the_old_false_positive_budget(self):
        labels = np.r_[np.ones(100, dtype=int), np.zeros(1000, dtype=int)]
        raw = np.r_[.95, np.full(99, .75), np.full(6, .85), np.zeros(994)]
        synthetic = np.r_[np.zeros(50, dtype=bool), np.ones(50, dtype=bool),
                          np.zeros(500, dtype=bool), np.ones(500, dtype=bool)]
        guard = np.zeros(len(labels), dtype=bool)
        critical = np.zeros(len(labels), dtype=bool)
        _, balanced = choose_threshold(labels, raw, guard, synthetic, critical)
        self.assertEqual(balanced["operating"]["fp"], 6)
        self.assertEqual(balanced["operating"]["tp"], 100)
        critical[100] = True
        _, protected = choose_threshold(labels, raw, guard, synthetic, critical)
        self.assertEqual(protected["operating"]["tp"], 1)
        self.assertEqual(protected["critical_fp"], 0)
        guard[100:106] = True
        _, vetoed = choose_threshold(labels, raw, guard, synthetic, critical)
        self.assertEqual(vetoed["operating"]["fp"], 0)
        self.assertEqual(vetoed["operating"]["tp"], 100)

    def test_transfer_normalization_maps_language_without_substring_replacements(self):
        text = normalize_transfer("برای checkout خرید code و CREDIT بگیرید؛ freedom باقی می‌ماند")
        self.assertIn("پرداخت خرید کد و اعتبار", text)
        self.assertIn("freedom باقی می ماند", text)

    def test_focused_scenarios_separate_calibration_and_fresh_families(self):
        for label in (0, 1):
            names = [{s.category for s in plan(split, label)[0]}
                     for split in ("training", "development", "calibration", "fresh")]
            self.assertEqual(sum(map(len, names)), len(set.union(*names)))

    def test_reference_cost_uses_the_same_critical_penalty_as_row_level_cost(self):
        labels = np.array([1, 1, 0, 0, 0, 0])
        decisions = np.array([True, False, True, True, False, False])
        critical = np.array([False, False, True, False, True, False])
        metrics = {"fixed_with_essential_v58": {"tp": 1, "fn": 1, "fp": 2, "tn": 2},
                   "critical_ham_false_positive": 1}
        self.assertAlmostEqual(reference_cost(metrics),
                               practical_cost(labels, decisions, np.ones(6, dtype=bool), critical))


if __name__ == "__main__":
    unittest.main()
