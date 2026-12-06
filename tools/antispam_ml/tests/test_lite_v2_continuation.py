import unittest

import numpy as np

from lite_v2_review import sanitize_v2_continuation, semantic_review
from train_lite_v2_continuation import Trial, anchored_fit, block_design, portable_evaluate


class ContinuationTests(unittest.TestCase):
    def test_registration_text_survives_and_salutation_names_are_masked(self):
        self.assertEqual(sanitize_v2_continuation("ثبت نام باز است"),"ثبت نام باز است")
        value = sanitize_v2_continuation("سلام هلیا نمونه، برای پیام شما متشکرم\nنام بیمار: آوا آزمایشی\nکدکاربری۱۲۳۴۵۶۷")
        for secret in ("هلیا","آوا","آزمایشی","1234567"):
            self.assertNotIn(secret,value)
        self.assertIn("سلام PERSON_NAME",value)
        self.assertIn("کدکاربری NUMBER",value)

    def screen(self,text):
        return semantic_review({"body":text,"address":"synthetic","thread_id":1},set())

    def test_financial_actions_do_not_qualify_as_completed_events(self):
        actual = "واریز: ۵۰۰۰۰ ریال\nمانده: ۸۰۰۰۰ ریال\nتاریخ ۱۴۰۵/۰۸/۱۲\nشماره حساب ۰۰۱۲۳۴۵۶۷۸"
        proposal = "پیشنهاد ویژه وام! همین حالا برای ثبت درخواست مبلغ ۵۰۰۰۰ ریال را به شماره حساب ۰۰۱۲۳۴۵۶۷۸ واریز کنید."
        self.assertEqual(self.screen(actual)[:2],(0,"posted_finance"))
        self.assertEqual(self.screen(proposal)[0],1)
        self.assertIsNone(self.screen("شماره حساب ۰۰۱۲۳۴۵۶۷۸ واریز مبلغ ۵۰۰۰۰ ریال")[0])

    def test_real_service_receipt_remains_ham_with_an_appended_offer(self):
        body = "سفارش شما ثبت شد. شماره پیگیری: ۱۲۳۴۵۶۷\nتخفیف بسته اینترنت را همین حالا بگیر!"
        self.assertEqual(self.screen(body)[:2],(0,"completed_service"))

    def test_voucher_and_authentication_have_distinct_roles(self):
        self.assertEqual(self.screen("کد ورود: ۵۴۳۲۱۰. محرمانه است. به اشتراک نگذارید.")[0],0)
        self.assertEqual(self.screen("کد تخفیف ۵۴۳۲۱۰ برای خرید اشتراک. همین حالا بخر!\nلغو ۱۱")[0],1)

    def test_exported_tfidf_matches_training_for_both_feature_encodings(self):
        values = ["ثبت نام باز است", "تخفیف ویژه خرید", "اختصاص اعتبار خرید"]
        for hashed in (False,True):
            for norm,sublinear in (("l2",True),("l1",False)):
                settings = Trial("fixture",min_df=1,hashed=hashed,norm=norm,sublinear=sublinear)
                expected,_,parts = block_design(values,values,settings)
                w = np.arange(expected.shape[1],dtype=float)/23
                config = {"representation":"hashing" if hashed else "vocabulary","parts":parts,
                          "sublinear_tf":sublinear,"norm":norm,"weights":w.tolist(),"intercept":.6,
                          "calibration":{"method":"platt","slope":1.,"offset":0.}}
                logits,_ = portable_evaluate(config,values)
                np.testing.assert_allclose(logits,expected@w+.6)

    def test_strong_anchor_retains_more_of_frozen_weights(self):
        from scipy.sparse import csr_matrix

        matrix = csr_matrix([[1.,0.],[1.,0.],[0.,1.],[0.,1.]])
        starting = {"weights":[-.5,.5],"intercept":.05}
        labels = np.array([1,1,0,0])
        tight = anchored_fit(matrix,labels,[1.]*4,starting,.25)
        loose = anchored_fit(matrix,labels,[1.]*4,starting,4.)
        self.assertLess(np.linalg.norm(tight.coef_[0]-starting["weights"]),
                        np.linalg.norm(loose.coef_[0]-starting["weights"]))
        self.assertEqual(starting,{"weights":[-.5,.5],"intercept":.05})
