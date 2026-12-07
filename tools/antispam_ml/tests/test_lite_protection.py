import json
import unittest
from pathlib import Path

from lite_protection_replay import GuardDecision
from synthetic_persian_data import signature
from verify_lite_protection import contrast_assertions, transitions


class LiteProtectionAuditTests(unittest.TestCase):
    def test_authored_families_use_distinct_bodies_and_consistent_labels(self):
        path = Path(__file__).resolve().parents[1] / "lite_protection_cases.json"
        rows = json.loads(path.read_bytes())
        self.assertEqual(len({signature(r["body"]) for r in rows}), len(rows))
        self.assertTrue(all(not r["critical"] or r["label"] == 0 for r in rows))
        families = {r["family_id"] for r in rows}
        self.assertTrue(all(len({r["label"] for r in rows if r["family_id"] == group}) == 1 for group in families))

    def test_baseline_guard_combines_dedicated_and_full_and_flags_ham_loss(self):
        values = [GuardDecision(True, False, False, "CAMPAIGN_NEGATED_ACCOUNT", "ACCOUNT_STATUS", False),
                  GuardDecision(False, True, True, "UNCHANGED", "ACCOUNT_SECURITY_EVENT", False)]
        rows = [{"id": "test1", "family_id": "test", "expected": "KEEP_BASELINE"},
                {"id": "test2", "family_id": "test", "expected": "KEEP_BASELINE"}]
        result = contrast_assertions(rows, values)
        self.assertEqual(result["passed"], 1)
        self.assertEqual(result["issues"][0]["id"], "test1")

    def test_protection_removal_is_distinct_from_a_new_positive_route(self):
        rows = [{"id": "test", "category": "offer", "label": 1}]
        decision = GuardDecision(True, False, False, "CAMPAIGN_GENERIC_ORDER", "ORDER_UPDATE", False)
        result = transitions(rows, [decision], [False])
        self.assertFalse(result[0]["above_model_threshold"])
        self.assertEqual(result[0]["v58_evidence"], "ORDER_UPDATE")


if __name__ == "__main__":
    unittest.main()
