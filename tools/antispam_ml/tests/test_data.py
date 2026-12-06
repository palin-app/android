import json
import tempfile
import unittest
from pathlib import Path

import numpy as np

from dataset import CONFIRMED_SPAM_FILE, Message, group, identity, reviewed_spam, sanitize
from evaluation import threshold


class DataTests(unittest.TestCase):
    def test_only_allowlisted_reviewed_incoming_spam_is_loaded(self):
        certain = {"sms_id": 1, "sms_type": 1, "body": "آزمون", "review_status": "recommended_spam"}
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            for name in ("checkpoint", "non-spam", "retained", "review-required", "rechecked", "mixed"):
                (folder / f"PersianSMS-manual-review-part-14-{name}.json").write_text(
                    json.dumps({"messages": [certain]}), encoding="utf-8"
                )
            (folder / CONFIRMED_SPAM_FILE).write_text(json.dumps({"messages": [
                certain, dict(certain, sms_id=2, review_status="not_recommended_spam"),
                dict(certain, sms_id=3, sms_type=2), dict(certain, sms_id="4"),
            ]}), encoding="utf-8")
            self.assertEqual(list(reviewed_spam(folder)), [(CONFIRMED_SPAM_FILE, [certain], 3)])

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
