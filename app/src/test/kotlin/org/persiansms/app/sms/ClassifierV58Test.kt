package org.persiansms.app.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.persiansms.app.sms.classification.AuthenticationDetector
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.ClassificationReason
import org.persiansms.app.sms.classification.OfflineMessageClassifier

class ClassifierV58Test {
    @Test
    fun combinesIndependentLanguageRolesAcrossClauses() {
        val cases = listOf(
            "قیمت مناسب برای تجهیزات کارگاهی. برای هماهنگی پیام بده.",
            "درباره تجربه خود نظر بدهید. از طریق فرم پاسخ دهید https://example.invalid/survey",
            "اخبار تازه کشاورزی را بخوانید https://example.invalid/news",
            "فرصت همکاری در مرکز آموزش مهارتی. بدون سابقه. برای ارسال رزومه با ما تماس بگیرید.",
            "محصول تازه عرضه شد. برای سفارش تماس بگیرید. این هفته تخفیف ویژه.",
        )
        cases.forEachIndexed { index, text ->
            assertTrue("Solicitation ${index + 1}", classify(text).archive)
        }
        assertFalse(classify("این خبر را برای جلسه فردا نوشتم و برات میفرستم.").archive)
        assertFalse(classify("قیمت؟").archive)
        assertFalse(classify("https://example.invalid \n لغو ۱۱").archive)
    }

    @Test
    fun protectsACompletedAllowanceAndClassifiesTheOfferVersion() {
        val posted = classify(
            "یک یادآوری: ۴ گیگابایت اینترنت هدیه به سیمکارت شما تعلق گرفت. " +
                "برای خرید بسته جدید تخفیف بگیرید. https://example.invalid/bundle",
        )
        assertFalse(posted.archive)
        assertTrue(ClassificationReason.MOBILE_SERVICE in posted.reasons)
        assertTrue(classify(
            "به ازای خرید امروز ۴ گیگ اینترنت هدیه بگیرید. برای فعالسازی به برنامه مراجعه کنید. https://example.invalid/bundle",
        ).archive)
    }

    @Test
    fun separatesCommercialVerificationFromBoundCredentials() {
        val pitch = "برای مشتری کد تایید ارسال کنید. برای مشاوره عدد ۷ را بفرستید."
        assertTrue(classify(pitch).archive)
        assertNull(AuthenticationDetector.codeForCopy(pitch))
        val actual = "رمز یکبارمصرف ورود: ۵۳۰۳۷۲. این رمز را به کسی ندهید."
        assertEquals(Classification.AUTHENTICATION, classify(actual).classification)
        assertEquals("۵۳۰۳۷۲", AuthenticationDetector.codeForCopy(actual))
    }

    private fun classify(text: String) = OfflineMessageClassifier.classify(text, "")
}
