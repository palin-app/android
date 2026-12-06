import unittest

from dataset import Message, group, sanitize


class DataTests(unittest.TestCase):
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
