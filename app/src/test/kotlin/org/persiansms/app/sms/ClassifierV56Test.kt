package org.persiansms.app.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.persiansms.app.data.sms.AdaptiveRuleSummary
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.sms.classification.AuthenticationDetector
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.ClassificationReason
import org.persiansms.app.sms.classification.OfflineMessageClassifier

class ClassifierV56Test {
    @Test
    fun routesIndependentCommercialEvidenceAcrossLines() {
        val cases = listOf(
            ClassificationReason.COMPARATIVE_OFFER to
                "کجایی؟\nدیگه برای هر بازدید پول اضافه نده\nمی‌تونی همین نتیجه رو با دستگاه خانگی بگیری\nعدد٧ رو بفرست",
            ClassificationReason.PACKAGE_OFFER to
                "بسته اینترنت ۳ گیگ\nهزینه ۲۹۸۰۰ تومان\nبرای خرید و فعال‌سازی *۱۲۰*۷#",
            ClassificationReason.REGISTRATION_OFFER to
                "کارگاه تحلیل داده\nظرفیت محدود\nبرای ثبت نام و دریافت برنامه دوره اقدام کنید",
            ClassificationReason.PRODUCT_ANNOUNCEMENT to
                "نسخهٔ جدید اپلیکیشن\nدانلود برای موبایل\nhttps://example.invalid/mobile",
            ClassificationReason.SURVEY_INVITATION to
                "نظرسنجی سراسری درباره امکانات سامانه\nدیدگاه خود را ثبت کنید. https://example.invalid/survey",
            ClassificationReason.PUBLIC_ADVISORY to
                "هشدار: پیامک از شماره شخصی دریافت می‌شود. از ورود اطلاعات بانکی خودداری کنید.",
        )
        cases.forEachIndexed { index, (reason, body) ->
            val decision = classify(body)
            assertTrue("Fixture ${index + 1}: $decision", decision.archive && reason in decision.reasons)
        }
    }

    @Test
    fun distinguishesAuthAndServiceEventsFromLookalikeOffers() {
        val publicOffer = "سرویس ارسال رمز یکبارمصرف برای کسب و کارها را نصب کنید و تخفیف بگیرید. https://example.invalid/sms"
        assertTrue(classify(publicOffer).archive)
        assertNull(AuthenticationDetector.codeForCopy(publicOffer))
        val code = "رمز یکبارمصرف ورود: ۳۸۵۴۱۲\nاگر درخواست نکردید پیام را نادیده بگیرید"
        assertEquals(Classification.AUTHENTICATION, classify(code).classification)
        assertEquals("۳۸۵۴۱۲", AuthenticationDetector.codeForCopy(code))
        val voucher = "برای خرید پوشاک با ۳۰ درصد تخفیف از کد تخفیف ۳۸۵۴۱۲ استفاده کنید. https://example.invalid/order"
        assertTrue(classify(voucher).archive)
        assertNull(AuthenticationDetector.codeForCopy(voucher))

        val ad = "با خرید بسته اینترنت، تخفیف ویژه بگیرید. https://example.invalid/offers"
        val cases = listOf(
            ClassificationReason.ACCOUNT_STATUS to
                "کاربر گرامی\nسه ماهه شما فعال شد.\nلینک دانلود اپلیکیشن https://example.invalid/app",
            ClassificationReason.MOBILE_SERVICE to
                "مشترک گرامی، با تشکر از خرید شما. مبلغ ۲۵۰٬۰۰۰ ریال به اعتبار حساب اصلی شما اضافه شد.",
            ClassificationReason.FINANCIAL_TRANSACTION to
                "مشترک: ۰۹۰۰۰۰۰۰۰۰۰\nمبلغ ۳۲۰۰۰۰ ریال به حساب اعتباری شما واریز شد.\nبرای استفاده، برنامه را نصب کنید.",
            ClassificationReason.BILLING_UPDATE to
                "درخواست پرداخت امن برای شما ثبت شد.\nشناسه پرداخت: R92013\nمزیت خرید با پرداخت امن",
            ClassificationReason.ACCOUNT_STATUS to
                "آهنگ پیشواز با شناسه ۹۴۱۲۷\nبه صورت خودکار در تاریخ ۱۴۰۵/۰۳/۱۹ تمدید گردید.\nمبلغ ۷۵۰۰ ریال از شارژتان کسر گردید.",
            ClassificationReason.ACCOUNT_STATUS to
                "به‌روزرسانی کد ۴۸۱۹ از سرویس پیشواز. تا ۱۴۰۵/۰۳/۱۹ آن را به طور خودکار تمدید میکنیم و مبلغ ۸۰۰۰ ریال از حسابتان کسر خواهدگردید.",
            ClassificationReason.BILLING_UPDATE to
                "مبلغ قابل پرداخت ۴۶۰۰۰۰ ریال\nشناسه قبض ۹۲۳۱۳۱\nشناسه پرداخت ۷۲۹۶۱۵",
            ClassificationReason.SUPPORT_UPDATE to
                "باتوجه به درخواست اعزام کارشناس توسط شما در تاریخ ۱۴۰۵/۰۳/۱۹ لطفا در نظرسنجی شرکت کنید.",
            ClassificationReason.ORDER_UPDATE to
                "شماره سفارش: ۸۶۱۰۶\nسفارش شما هنوز پرداخت نشده.\nبرای پرداخت از پنل استفاده کنید.",
            ClassificationReason.ACCOUNT_SECURITY_EVENT to
                "ورود مشکوک به حساب شما شناسایی شد. هرگز اطلاعات بانکی خود را در اختیار دیگران قرار ندهید.",
        )
        cases.forEachIndexed { index, (reason, notice) ->
            val decision = classify("$notice\n$ad")
            assertTrue("Fixture ${index + 1}: $decision", reason in decision.reasons && decision.protection.isNotEmpty())
            assertFalse(decision.archive)
        }
    }

    @Test
    fun keepsAmbiguousTextAndIncompleteMessagesVisible() {
        for (text in listOf(
            "سلام برای امروز گفتی فایل نهایی را برام بفرست.",
            "https://example.invalid/anything\nلغو ۱۱",
            "آگهی استخدام را دیشب دیدم. نظرت چیست؟",
            "هشدار فوری: منطقه را فورا تخلیه کنید.",
            "",
        )) assertFalse(classify(text).archive)
        assertTrue(ClassificationReason.INSUFFICIENT_EVIDENCE in classify("").reasons)
    }

    @Test
    fun exactFeedbackHasNoGeneralizedKeysAndRetainsMeaningfulDifferences() {
        val body = "راهنمای مرور امکانات تازه روی صفحه اصلی\nhttps://example.invalid/page-۲۳"
        val analysis = OfflineMessageClassifier.analyze(body, "")
        val template = checkNotNull(analysis.template("test-salt"))
        assertEquals(Classification.UNKNOWN, analysis.decision.classification)
        assertEquals(ClassificationReason.EXACT_FEEDBACK, template.reason)
        assertEquals(template.exactKey, template.key)
        assertNull(template.contextKey)
        assertNull(template.intentKey)
        assertEquals(template.key, OfflineMessageClassifier.analyze(body.replace("۲۳", "23"), "").template("test-salt")?.key)
        assertNotEquals(template.key, OfflineMessageClassifier.analyze(body.replace("۲۳", "24"), "").template("test-salt")?.key)
        assertNotEquals(template.key, analysis.template("another-salt")?.key)
        assertNotNull(OfflineMessageClassifier.classifyHistory(body, "test-salt")?.pattern)
        assertNull(OfflineMessageClassifier.analyze("رمز ورود شما: ۳۸۵۴۱۲", "").template("test-salt"))
        assertNull(OfflineMessageClassifier.analyze("سلام خوبی؟", "").template("test-salt"))
    }

    @Test
    fun positiveFeedbackCanMoveUnknownButNegativeAndProtectionWin() {
        val unknown = classify("راهنمای مرور امکانات تازه روی صفحه اصلی")
        val posted = classify("ثبت نوبت شما با موفقیت انجام شد. ساعت ۱۳:۴۰")
        val promotion = classify("برای سفارش محصولات با ۲۰ درصد تخفیف خرید کنید. https://example.invalid/")
        val positive = AdaptiveRuleSummary("exact:hash", "EXACT_FEEDBACK", true, 1, 0, null, null)
        val negative = positive.copy(positive = 0, negative = 1)
        assertEquals(ArchivedMessage.LEARNED, adaptiveArchiveOrigin(unknown, listOf(positive)))
        assertNull(adaptiveArchiveOrigin(unknown, listOf(positive, negative)))
        assertNull(adaptiveArchiveOrigin(unknown, listOf(positive.copy(enabled = false))))
        assertTrue(posted.protection.isNotEmpty())
        assertNull(adaptiveArchiveOrigin(posted, listOf(positive)))
        assertTrue(promotion.archive)
        assertNull(adaptiveArchiveOrigin(promotion, listOf(negative)))
    }

    private fun classify(body: String) = OfflineMessageClassifier.classify(body, "")
}
