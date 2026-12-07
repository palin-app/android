import unittest

import numpy as np
from scipy.sparse import csr_matrix

from full_lite_cv import Recipe, pick_cutoff
from lite_generalization_experiment import family_membership, family_paired_delta, family_support, forced_budget_threshold, weighted_design
from train_lite_v2_continuation import Trial


class LiteGeneralizationTests(unittest.TestCase):
    def test_feature_occurrences_in_one_family_count_once(self):
        matrix = csr_matrix([[1, 0, 0], [5, 1, 0], [0, 1, 0], [0, 1, 2]])
        membership = family_membership(np.array([1, 1, 2, 3]))
        self.assertEqual(family_support(membership, matrix).tolist(), [1, 3, 1])

    def test_heldout_occurrences_cannot_make_a_feature_eligible(self):
        fitting = csr_matrix([[1, 1], [1, 0], [1, 0], [0, 1]])
        heldout = csr_matrix([[0, 100], [3, 100]])
        support = family_support(family_membership(np.array([1, 2, 3, 3])), fitting)
        recipe = Recipe("fixture", Trial("fixture", features=None), "char", 2., .3, .4, .3, .65)
        train, scored, families = weighted_design([(fitting, heldout, support, 1.)], 3, recipe, 3, True)
        self.assertEqual(train.shape[1], 1)
        self.assertEqual(scored.getnnz(axis=1).tolist(), [0, 1])
        self.assertEqual(families.tolist(), [3])

    def test_precision_constraint_can_discard_recall_within_the_fpr_budget(self):
        labels = np.r_[np.ones(50, dtype=int), np.zeros(2000, dtype=int)]
        scores = np.r_[np.arange(50, 0, -1), 46, 46, np.zeros(1998)]
        guard = np.zeros(len(labels), dtype=bool)
        strict, _ = pick_cutoff(labels, scores, guard)
        budget = forced_budget_threshold(labels, scores, guard)
        self.assertEqual(sum((scores >= strict) & (labels == 1)), 4)
        self.assertEqual(sum((scores >= budget) & (labels == 1)), 50)
        self.assertEqual(sum((scores >= budget) & (labels == 0)), 2)

    def test_identical_predictions_have_zero_paired_family_delta(self):
        labels = np.array([0, 1, 0, 1, 0, 1])
        groups = np.repeat(np.arange(3), 2)
        decisions = np.array([True, True, False, False, False, True])
        interval = family_paired_delta(labels, groups, decisions, decisions)
        self.assertEqual(interval["recall_delta_interval_95"], [0., 0.])
        self.assertEqual(interval["fpr_delta_interval_95"], [0., 0.])


if __name__ == "__main__":
    unittest.main()
