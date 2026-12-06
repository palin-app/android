import hashlib
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

import numpy as np

from dataset import CONFIRMED_SPAM_FILE, Message, group, identity, reviewed_spam, sanitize
from evaluation import threshold
from phase3_data import families, read_checkpoint, sanitize_v3


class DataTests(unittest.TestCase):
    def test_only_allowlisted_reviewed_incoming_spam_is_loaded(self):
        certain = {"sms_id": 1, "sms_type": 1, "body": "آزمون", "review_status": "recommended_spam"}
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            for name in ("checkpoint", "non-spam", "retained", "review-required", "rechecked", "mixed"):
                (folder / f"PersianSMS-manual-review-part-14-{name}.json").write_text(
                    json.dumps({"messages": [certain]}), encoding="utf-8"
                )
            source = folder / "source.zip"
            source.write_bytes(b"synthetic snapshot for provenance")
            cumulative = CONFIRMED_SPAM_FILE.replace(".json", " (27).json")
            (folder / cumulative).write_text(json.dumps({"source_file": source.name,
                "source_sha256": hashlib.sha256(source.read_bytes()).hexdigest(),
                "selection": "recommended_spam", "selection_scope": "stages_01_to_14", "messages": [
                certain, dict(certain, sms_id=2, review_status="not_recommended_spam"),
                dict(certain, sms_id=3, sms_type=2), dict(certain, sms_id="4"),
            ]}), encoding="utf-8")
            self.assertEqual(list(reviewed_spam(folder)), [(cumulative, [certain], 3)])
            source.write_bytes(b"different snapshot")
            self.assertEqual(list(reviewed_spam(folder)), [])

    def test_checkpoint_requires_complete_matched_source_and_verified_selections(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            source = folder / "source.zip"
            ham = {"sms_id": 1, "sms_type": 1, "message_at": 10, "address": "synthetic", "body": "رسید نمونه"}
            spam = dict(ham, sms_id=2, body="فروش نمونه")
            snapshot = {1: ham, 2: spam}
            with zipfile.ZipFile(source, "w") as archive:
                archive.writestr("snapshot.json", json.dumps({"messages": [ham, spam]}))
            provenance = {"source_file": source.name, "source_sha256": hashlib.sha256(source.read_bytes()).hexdigest()}
            checkpoint, positive, negative = [folder / name for name in ("checkpoint.json", "positive.json", "negative.json")]
            checkpoint.write_text(json.dumps({**provenance, "reviewed_received": 2, "recommended_spam_count": 1,
                "not_recommended_spam_count": 1, "reviewed": [
                    {"sms_id": 1, "review_index": 1, "review_status": "not_recommended_spam"},
                    {"sms_id": 2, "review_index": 2, "review_status": "recommended_spam"},
                ]}), encoding="utf-8")
            for path, row, status in ((positive, spam, "recommended_spam"), (negative, ham, "not_recommended_spam")):
                path.write_text(json.dumps({**provenance, "selection": status, "message_count": 1,
                    "messages": [dict(row, review_status=status, stage_14_user_policy_applied=True)]}), encoding="utf-8")
            _, approved_spam, retained, manifest = read_checkpoint(checkpoint, positive, negative, snapshot)
            self.assertEqual((approved_spam, retained, manifest["verified_record_identities"]), ({2}, {1}, 2))
            with self.assertRaisesRegex(ValueError, "identity"):
                read_checkpoint(checkpoint, positive, negative, {1: dict(ham, body="تغییر"), 2: spam})
            source.write_bytes(b"tampered snapshot")
            with self.assertRaisesRegex(ValueError, "checksum"):
                read_checkpoint(checkpoint, positive, negative, snapshot)

    def test_v3_masks_attached_identifiers_and_multiple_name_forms(self):
        raw = "سلام هلیا نمونه جان\nمتعلق به باربد آزمون پور، کدکاربری۱۲۳۴۵۶۷ شناسه ZX88212\nدکتر بهاره نمونه"
        clean = sanitize_v3(raw)
        for private in ("هلیا", "باربد", "آزمون پور", "بهاره", "1234567", "ZX88212"):
            self.assertNotIn(private, clean)
        self.assertIn("کدکاربری NUMBER", clean)
        self.assertIn("PERSON_NAME", clean)

    def test_family_union_connected_by_newly_masked_identifiers(self):
        raw = ["ثبت نمونه کدکاربری۱۲۳۴۵۶", "ثبت نمونه کدکاربری۴۵۶۷۸۹", "متن کاملا متفاوت"]
        messages = [Message(x, sanitize_v3(x)) for x in raw]
        families(messages)
        self.assertEqual(messages[0].family, messages[1].family)
        self.assertNotEqual(messages[0].family, messages[2].family)

    def test_same_message_identity_across_device_and_historical_exports(self):
        historical = {"sms_type": 1, "message_at": "2026-01-01T00:00:00.001+00:00", "body": "آزمون"}
        live = dict(historical, message_at=1767225600001)
        self.assertEqual(identity(historical), identity(live))
        self.assertNotEqual(identity(historical), identity(dict(live, body="آزمون دیگر")))

    def test_strict_threshold_does_not_split_identical_scores(self):
        scores = np.array([0.98, 0.92, 0.92, 0.1])
        labels = np.array([1, 0, 1, 0])
        guards = np.array([False, False, False, False])
        self.assertEqual(threshold(scores, labels, guards, 0.001), 0.98)
        guards[1] = True
        self.assertEqual(threshold(scores, labels, guards, 0.001), 0.92)

    def test_masking_retains_meaning_and_zwnj(self):
        value = sanitize("می‌خریم، قیمت ۱۲۳۰۰ تومان. رمز ورود ۴۳۲۳۳۸\nhttps://example.invalid/a8")
        for word in ("می‌خریم", "AMOUNT", "رمز ورود NUMBER", "URL"):
            self.assertIn(word, value)
        for secret in ("432338", "12300", "example.invalid"):
            self.assertNotIn(secret, value)
        self.assertIn("PRIVATE_CODE", sanitize("کد ورود: ۵۳۷۸۱۱"))

    def test_group_variants_by_template_before_split(self):
        cases = [
            "سفارش روز را با تخفیف بخرید ۳۵۰۰۰ تومان https://example.invalid/first",
            "سفارش روز را با تخفیف بخرید ۴۲۰۰۰ تومان https://example.invalid/second",
            "برای تماس کاری فردا وقت دارید؟",
        ]
        rows = [Message(text, sanitize(text)) for text in cases]
        group(rows)
        self.assertEqual(rows[0].family, rows[1].family)
        self.assertNotEqual(rows[0].family, rows[2].family)

    def test_banking_and_identity_strings_are_masked(self):
        value = sanitize("نام بیمار: شخص نمونه\nکد ملی: ۱۲۳۴۵۶۷۸۹۰\nشماره ۰۹۱۲۰۰۰۰۰۰۰\n4111-1111-1111-1111")
        self.assertNotIn("شخص نمونه", value)
        self.assertNotIn("1234567890", value)
        self.assertIn("PRIVATE_FIELD", value)
        self.assertIn("CARD_NUMBER", value)


if __name__ == "__main__":
    unittest.main()
