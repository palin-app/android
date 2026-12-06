import hashlib
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

from dataset import Message, digest
from phase5_data import CONTENT_REVIEW, load_content_review
from train_phase5 import training_profile


class ContentReviewTests(unittest.TestCase):
    def test_digest_identity_and_uncertain_provenance(self):
        bodies = ["رسید آزمایشی", "خرید آزمایشی", "پیام آزمایشی نامطمئن"]
        records = {i:Message(body,body) for i,body in enumerate(bodies,1)}
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder)
            source = path/"source.zip"
            review = path/"review.json"
            archive = [{"sms_id":i,"sms_type":1,"message_at":100+i,"body":m.original} for i,m in records.items()]
            with zipfile.ZipFile(source,"w") as z:
                z.writestr("snapshot.json",json.dumps({"messages":archive}))
            rows = [{**item,"review_index":i,"body_sha256":digest(item["body"]),"label":label,
                     "classification":name,"category":"fixture","label_source":"chatgpt_individual_content_review",
                     "human_verified":False,"review_status":"needs_context" if label is None else "content_reviewed"}
                    for i,(item,label,name) in enumerate(zip(archive,(0,1,None),("ham","spam","uncertain"),strict=True),1)]
            document = {"schema_version":1,"source_export":source.name,"source_sha256":hashlib.sha256(source.read_bytes()).hexdigest(),
                        "message_count":3,"counts":{"ham":1,"spam":1,"uncertain":1},"messages":rows}

            def write():
                review.write_text(json.dumps(document),encoding="utf-8")

            write()
            labels,provenance = load_content_review(review,path,records)
            self.assertEqual([labels[i][0] for i in records],[0,1,None])
            self.assertEqual(provenance["label_source"],CONTENT_REVIEW)
            self.assertFalse(provenance["human_verified"])
            rows[0]["body_sha256"] = "0"*64
            write()
            with self.assertRaisesRegex(ValueError,"identity mismatch"):
                load_content_review(review,path,records)
            rows[0]["body_sha256"] = digest(rows[0]["body"])
            rows[0]["human_verified"] = True
            write()
            with self.assertRaisesRegex(ValueError,"label provenance"):
                load_content_review(review,path,records)

    def test_content_weights_do_not_admit_test_families_or_uncertain_rows(self):
        messages = [Message("", "", tier=tier,split=stage) for tier,stage in (
            ("GOLD","train"),(CONTENT_REVIEW,"train"),(CONTENT_REVIEW,"independent_content_test"),("SILVER","train"))]
        self.assertEqual(training_profile(messages,False,0.,0.).tolist(),[1.,0.,0.,0.])
        self.assertEqual(training_profile(messages,True,.65,.16).tolist(),[1.,.65,0.,.16])
