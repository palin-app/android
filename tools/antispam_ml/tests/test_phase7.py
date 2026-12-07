import tempfile
import unittest
from pathlib import Path

import numpy as np
from sklearn.linear_model import LogisticRegression

from dataset import digest, json_file, sanitize
from phase3_data import file_hash
from phase7_dataset import TEST, cohorts
from phase7_review import MANIFEST_NAME, anonymize_body, checkpoint, read_rows, write_json, write_rows
from train_lite_v2_continuation import Trial, block_design
from train_phase7 import final_score, lock_model, portable_config, report_metrics


def previous(row):
    return {"message_id": row["message_id"], "family_id": row["family_id"], "prior_label": None,
            "prior_label_source": None, "prior_critical_service": False, "prior_conflict": False,
            "reciprocal_thread": False, "prior_category": None}


class Phase7Tests(unittest.TestCase):
    def test_masking_retains_price_service_context_and_original(self):
        source = ("حساب:۱۲۳۴۵\nکد تایید آزمایشی شما: ۱۲۳۴۵۶\nIMEI: 123451234512345\n"
                  "G-654321 is your verification code. برای تمدید ۳۰۰ تومان پرداخت شد.")
        shown = anonymize_body(source)
        self.assertIn("برای تمدید ۳۰۰ تومان پرداخت شد", shown)
        for value in ("۱۲۳۴۵", "۱۲۳۴۵۶", "123451234512345", "654321"):
            self.assertNotIn(value, shown)
            self.assertIn(value, source)

    def test_checkpoint_retains_original_rejects_reordering_and_resumes(self):
        with tempfile.TemporaryDirectory() as name:
            folder = Path(name)
            batch, metadata, submission = (folder / name for name in ("batch.jsonl", "prior.jsonl", "submit.tmp"))
            bodies = ["وضعیت پرونده مشخص نیست", "قیمت جشنواره"]
            inputs = [{"message_id": index, "family_id": str(index), "body": body, "body_sha256": digest(body),
                       "sender": "fixture", "batch_id": 1} for index, body in enumerate(bodies, 1)]
            write_rows(batch, inputs)
            write_rows(metadata, map(previous, inputs))
            write_json(folder / MANIFEST_NAME, {"batches": [{"file": batch.name, "count": 2, "batch_id": 1,
                       "sha256": file_hash(batch)}], "prior_decisions": {"file": metadata.name, "sha256": file_hash(metadata)},
                       "received": 2, "inputs": {}, "historical_coverage": {}})
            blank = {"label": None, "category": "unclear", "subcategory": "file_status", "confidence": .60,
                     "reason": "وضعیت پرونده بدون نتیجه قطعی است.", "needs_second_review": True, "critical_service": False}
            item1 = {**inputs[0], **blank}
            item2 = {**inputs[1], **blank, "label": "spam", "category": "promotion", "confidence": .99,
                     "reason": "قیمت جشنواره برای فروش معرفی شده است.", "needs_second_review": False}
            self.assertEqual(checkpoint(folder)["individually_reviewed"], 0)
            write_rows(submission, [item2])
            with self.assertRaisesRegex(ValueError, "in order"):
                checkpoint(folder, submission)
            write_rows(submission, [item1])
            for _ in range(2):
                self.assertEqual(checkpoint(folder, submission)["individually_reviewed"], 1)
            write_rows(submission, [item2])
            state = checkpoint(folder, submission)
            self.assertEqual(state["second_review_pending"], 1)
            self.assertEqual(state["remaining"], 0)
            write_rows(submission, [{**item1, "label": "ham", "confidence": .98,
                                    "reason": "درباره وضعیت یک پرونده موجود اطلاع می‌دهد."}])
            complete = checkpoint(folder, submission, review_pass=2)
            self.assertEqual((complete["ham"], complete["spam"], complete["second_review_completed"]), (1, 1, 1))
            reviewed = list(read_rows(folder / "phase7-all-reviewed-messages.jsonl"))
            self.assertEqual([row["body"] for row in reviewed], bodies)
            self.assertFalse(reviewed[0]["human_verified"])

    def test_frozen_independent_family_representative_and_purity(self):
        rows = [{"message_id": i, "family_id": family, "body": body, "body_sha256": digest(body), "label": "ham",
                 "review_status": "content_reviewed", "category": "service"} for i, family, body in (
                     (1, "test", "اعلام مرسوله تحویل شده"), (2, "test", "فرایند تحویل همین مرسوله"), (3, "train", "اعلام بدهی اقساط"))]
        prior = {row["message_id"]: previous(row) for row in rows}
        partitions = {"test": {"role": TEST, "frozen_test_message_id": 1}, "train": {"role": "train"}}
        result, exclusions = cohorts(rows, prior, partitions)
        self.assertEqual([row["message_id"] for row in result[TEST]], [1])
        self.assertEqual(exclusions[0]["reason"], "nonrepresentative_reserved_family_member")
        rows[2]["body"] = rows[0]["body"]
        with self.assertRaisesRegex(ValueError, "cross frozen splits"):
            cohorts(rows, prior, partitions)

    def test_training_locks_portable_export_before_any_test(self):
        rows = [{"body": text, "family_id": f"{stage}-{i}", "label": label, "critical_service": False,
                 "split": stage, "confidence": .95, "training_tier": "CODEX_SEMANTIC_REVIEW",
                 "agrees_with_silver_evidence": i == 0} for stage in ("train", "validation", "calibration")
                for i, (text, label) in enumerate((("رسید پرداخت قسط ثبت شد", "ham"), ("قسط پرداخت شد و رسید ثبت شد", "ham"),
                ("جشنواره فروش و تخفیف ویژه خرید", "spam"), ("تخفیف ویژه فروش برای خرید جشنواره", "spam")))]
        recipe = Trial("fixture", normalizer="v2", min_df=1, features=None)
        texts = [sanitize(row["body"]) for row in rows[:4]]
        matrix, _, blocks = block_design(texts, texts, recipe)
        baseline = portable_config(LogisticRegression().fit(matrix, [0, 0, 1, 1]), recipe, blocks,
                                   {"method": "platt", "slope": 1., "offset": 0.}, .5, "fixture")
        with tempfile.TemporaryDirectory() as name:
            folder = Path(name)
            candidate = lock_model(folder, rows, [(False, False, False)] * len(rows),
                                   {"Lite V2 Recalibrated": baseline}, "fixture")
            lock = json_file(folder / "phase7-model-lock.json")
            self.assertTrue(lock["candidate_locked_before_final_test"])
            self.assertTrue(lock["serialized_decisions_equal"])
            write_json(folder / "phase7-data-leakage-report.json", {"candidate_model_scored": False})
            labelled = [{**row, "split": TEST, "message_id": i, "sender": "fixture", "category": "fixture",
                         "subcategory": "fixture", "reason": "نمونه آزمایشی", "label_source": "CODEX_SEMANTIC_REVIEW"}
                        for i, row in enumerate(rows[:4], 1)]
            report = final_score(labelled, [(False, False, False, "fixture")] * 4, {"Lite V2 Phase 7": candidate}, folder,
                                 json_file(folder / "phase7-calibration-report.json"))
            self.assertEqual(report["Lite V2 Phase 7"]["with_v58_guard"][TEST]["n"], 4)
            self.assertTrue(json_file(folder / "phase7-data-leakage-report.json")["candidate_model_scored"])

    def test_zero_errors_in_small_test_do_not_establish_low_fpr(self):
        labels = np.array([0] * 100 + [1])
        report = report_metrics(labels, labels.astype(bool), labels.astype(float), range(len(labels)), repeats=20)
        self.assertEqual(report["fp"], 0)
        self.assertGreater(report["ham_fpr_one_sided_exact_95_upper"], .001)
