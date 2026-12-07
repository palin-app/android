import dataclasses
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

import numpy as np

from approved_data import APPROVED, HISTORICAL, INDEPENDENT, approved_rows, split_rows
from dataset import Message, digest
from evaluation import save
from phase3_data import file_hash
from run_approved_lite import NEW, compare
from train_approved_lite import Recipe, family_weights, summarize
from train_lite_v2_continuation import Trial


class ApprovedLiteTests(unittest.TestCase):
    def test_conflicting_identical_bodies_retain_both_approved_labels(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            source = root / "example.zip"
            identity = {"sms_type": 1, "body": "same text", "message_at": 1, "thread_id": 1, "address": "test"}
            rows = [dict(identity, sms_id=i) for i in (1, 2)]
            with zipfile.ZipFile(source, "w") as archive:
                archive.writestr("messages.json", '{"messages": []}')
                payload = root / "rows.json"
                save(payload, {"messages": rows})
                archive.write(payload, "rows.json")
            provenance = {"source_file": source.name, "source_sha256": file_hash(source)}
            checkpoint = root / "checkpoint.json"
            statuses = [{"review_index": i, "sms_id": i, "review_status": "checkpoint"} for i in (1, 2)]
            save(checkpoint, {**provenance, "reviewed": statuses})
            paths = [root / "ham.json", root / "spam.json"]
            for label, (path, row) in enumerate(zip(paths, rows, strict=True)):
                labelled = {**row, "label": label, "review_index": row["sms_id"], "review_status": "approved",
                            "original_review_status": "checkpoint", "body_sha256": digest(row["body"])}
                save(path, {**provenance, "label": label, "message_count": 1, "messages": [labelled]})
            with patch("approved_data.SOURCES", ((0, 1), (1, 1))):
                approved, _, audit = approved_rows(paths, checkpoint, root)
            self.assertEqual([r["label"] for r in approved.values()], [0, 1])
            self.assertEqual(audit["mixed_label_exact_body_rows"], {"ham": 1, "spam": 1})
            self.assertEqual(audit["approved_rows_dropped"], 0)

    def test_exposed_family_cannot_enter_independent_test_even_via_a_near_duplicate(self):
        roles = {"old": HISTORICAL, "future": INDEPENDENT, "clean": INDEPENDENT, "dev": "train"}
        memberships = {i: {"family_id": "dev"} for i in range(5, 65)}
        memberships.update({1: {"family_id": "old"}, 2: {"family_id": "future"},
                            3: {"family_id": "clean"}, 4: {"family_id": "future"}})
        families = {i: i for i in memberships}
        families[2] = 1
        labels = {i: (i % 2, APPROVED) for i in memberships}
        split, representatives, audit = split_rows(labels, families, {"future": 2, "clean": 3},
                                                    memberships, roles, {4}, set())
        self.assertEqual(split[1], "test")
        self.assertEqual(split[2], "test")
        self.assertNotEqual(split[4], "independent")
        self.assertEqual(representatives, {3})
        self.assertEqual(audit["cross_split_family_overlap"], 0)

    def test_class_and_family_weights_keep_every_row_and_reduce_large_family_dominance(self):
        labels = np.array([0, 0, 0, 0, 1])
        families = np.array([1, 1, 1, 2, 3])
        tiers = np.full(5, APPROVED)
        recipe = Recipe(Trial("fixture"), 2., 1., .5, .5)
        weights = family_weights(labels, families, tiers, recipe)
        self.assertTrue(np.all(weights > 0))
        self.assertLess(weights[0], weights[3])
        self.assertAlmostEqual(sum(weights[labels == 0]), sum(weights[labels == 1]))
        match = family_weights(labels, families, tiers, dataclasses.replace(recipe, family_power=0.))
        self.assertEqual(match[0], match[3])

    def test_operating_point_respects_tied_scores_and_guard_veto(self):
        labels = np.r_[np.ones(100, dtype=int), np.zeros(2000, dtype=int)]
        raw = np.r_[np.arange(100, dtype=float), np.full(2000, -1.)]
        raw[100] = 98
        raw[101] = 98
        guards = np.zeros(len(labels), dtype=bool)
        guards[100] = True
        point, _ = summarize(labels, raw, guards)
        self.assertEqual((point["tp"], point["fp"]), (100, 1))
        self.assertLessEqual(point["fpr"], .001)
        self.assertGreaterEqual(point["precision"], .99)

    def test_independent_ham_only_cohort_reports_fpr_without_recall(self):
        samples = [
            (1, Message("", "", 0, tier=APPROVED, split="validation")),
            (2, Message("", "", 1, tier=APPROVED, split="validation")),
            (3, Message("", "", 0, tier=APPROVED, split="independent")),
        ]
        cfg = {"normalizer": "v2", "spam_threshold": .5, "calibration": {"slope": 1., "offset": 0.}}
        guard = np.zeros(3, dtype=bool)
        raw, scores = np.array([-1., 1., -1.]), np.array([.2, .8, .2])
        with patch("run_approved_lite.PortableScorer") as scorer:
            scorer.return_value.score.return_value = (raw[:1], scores[:1])
            results, _, _, _ = compare(samples, {NEW: cfg}, {NEW: (raw, scores)}, guard, guard,
                                        {3}, set(), [{"body": "", "expected": "keep"}], guard[:1])
        independent = results[NEW]["cohorts"]["independent_representatives"]
        self.assertAlmostEqual(independent["brier"], .04)
        self.assertEqual(independent["fixed_guarded"]["fpr"], 0.)
        self.assertIsNone(independent["fixed_guarded"]["recall"])
        self.assertAlmostEqual(independent["fpr_one_sided_95_upper"], .95)


if __name__ == "__main__":
    unittest.main()
