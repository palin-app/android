import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import numpy as np

from dataset import json_file
from full_lite_cv import MODEL, Corpus, Recipe, cross_validate, grouped_folds, refit, row_weights
from phase3_data import file_hash
from run_full_approved_lite import portable_scores
from train_lite_v2_continuation import Trial


class FullApprovedLiteTests(unittest.TestCase):
    def fixture(self):
        labels = np.tile([0, 1], 40)
        text = ["invoice received transaction confirmed" if not label else "buy annual sale discount today"
                for label in labels]
        text[1] = text[0]
        exact = np.arange(len(labels))
        exact[1] = exact[0]
        mismatch = exact == exact[0]
        corpus = Corpus({"v2-continuation": text}, labels, np.repeat(np.arange(40), 2), exact,
                        mismatch, np.zeros(len(labels), dtype=bool))
        recipe = Recipe("fixture_boundary", Trial("fixture", features=None, char=(3, 5), min_df=1),
                        "char_wb", 8., .5, .45, .35, .6, 3., 1.5)
        return corpus, recipe

    def test_stratified_groups_keep_whole_families_and_cover_the_dataset(self):
        corpus, _ = self.fixture()
        folds = grouped_folds(corpus.labels, corpus.families, 5, 42, attempts=3)
        seen = np.zeros(len(corpus.labels), dtype=int)
        for train, heldout in folds:
            self.assertEqual(set(corpus.labels[heldout]), {0, 1})
            self.assertFalse(np.intersect1d(corpus.families[train], corpus.families[heldout]).size)
            seen[heldout] += 1
        self.assertTrue(np.all(seen == 1))

    def test_conflicting_records_keep_positive_weight_and_original_labels(self):
        corpus, recipe = self.fixture()
        weights = row_weights(corpus, np.arange(len(corpus.labels)), recipe)
        self.assertTrue(np.all(weights > 0.))
        self.assertTrue(np.all(weights[:2] < weights[2:4]))
        self.assertEqual(corpus.labels[:2].tolist(), [0, 1])

    def test_nested_report_freezes_before_refit_and_portable_boundary_scores_match(self):
        corpus, recipe = self.fixture()
        with tempfile.TemporaryDirectory() as work, patch("full_lite_cv.recipes", return_value=((recipe,),)):
            out = Path(work)
            frozen, selected, oof, _, fold_ids = cross_validate(corpus, out)
            frozen_hash = file_hash(out / "cross-validation-frozen.json")
            config, p = refit(corpus, out, frozen, selected, oof, portable_scores)
            report = json_file(out / "full-refit.json")
            self.assertEqual(fold_ids[0], fold_ids[1])
            self.assertEqual(len(fold_ids), len(corpus.labels))
            self.assertEqual(len(set(fold_ids)), 5)
            self.assertEqual(report["fitted_rows"]["ham"], 40)
            self.assertEqual(report["fitted_rows"]["spam"], 40)
            self.assertEqual(report["outer_report_sha256_frozen_before_refit"], frozen_hash)
            self.assertEqual(file_hash(out / "cross-validation-frozen.json"), frozen_hash)
            self.assertEqual(file_hash(out / MODEL), report["model_sha256"])
            self.assertEqual(config["parts"][1]["analyzer"], "char_wb")
            self.assertTrue(np.isfinite(p).all())
            self.assertAlmostEqual(p[0], p[1])


if __name__ == "__main__":
    unittest.main()
