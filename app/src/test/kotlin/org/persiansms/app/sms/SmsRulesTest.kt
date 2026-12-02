package org.persiansms.app.sms

import org.junit.Test
import org.persiansms.app.sms.classification.AuthenticationDetector
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.text.PersianSearch

class SmsRulesTest {
    @Test(timeout = 2_000)
    fun oversizedTextDoesNotTriggerSensitiveActions() {
        val text = "ن".repeat(MAX_OUTGOING_SMS_LENGTH + 1)
        check(text.length > ClassificationText.MAX_LENGTH)
        check(!OfflineMessageClassifier.classify(text, "fixture").archive)
        check(AuthenticationDetector.codeForCopy(text) == null)
        check(analyzeUnsubscribe(text, "1000").let { !it.confirmation && it.instructions.isEmpty() })
    }

    @Test
    fun campaignRegressions() {
        val affected = listOf(
            "حراج ویژه کیف؛ فقط ۱۹۹ هزار تومان",
            "ارز دیجیتال رایگان با اولین معامله! ثبت نام کنید و پاداش بگیرید: https://example.invalid",
            "فروشویژهکفشباتخفیف۴۰درصد؛سفارشدردهید https://example.invalid",
            "پیشنهاد ویژه بسته اینترنت ۱۰ گیگ فقط ۴۹ هزار تومان. همین حالا فعال کنید.",
            "عرض خاص: خصم ٤٠٪ على طلبك الأول. اشتر الآن: https://example.invalid",
            "بر اساس محصولاتی که قبلاً مشاهده کردید این گزینه را به شما پیشنهاد می‌کنیم. برای مشاهده و خرید کلیک کنید: https://example.invalid",
        )
        for ((index, message) in affected.withIndex()) {
            require(OfflineMessageClassifier.classify(message, "").archive) { "Fixture ${index + 1}" }
        }
        check(!OfflineMessageClassifier.classify("بسته اینترنت شما با موفقیت فعال شد و تا ۱۴۰۵/۰۹/۱۲ اعتبار دارد.", "").archive)
        check(!OfflineMessageClassifier.classify("سفارش شما ثبت شد. مبلغ: ۱۹۹ هزار تومان.", "").archive)
        check(!OfflineMessageClassifier.classify("خصم ٤٠٪", "").archive)
    }

    @Test
    fun historyTailKeepsCheckpoint() {
        check(historyPageEnd(128, 2519) == 128L)
        check(historyPageEnd(null, 2519) == 2519L)
        check(runCatching { verifyHistoryTail(hasMore = true) }.isFailure)
        verifyHistoryTail(hasMore = false)
    }

    @Test
    fun essentialMessagesAndSearch() {
        val otp = OfflineMessageClassifier.classify(otpBody, "")
        check(otp.classification == Classification.AUTHENTICATION && !otp.archive)
        val receipt = OfflineMessageClassifier.classify(
            "واریز: ۵۰۰٬۰۰۰ ریال\nمانده: ۸٬۰۰۰٬۰۰۰ ریال\nخرید ویژه با ۳۰ درصد تخفیف: https://example.invalid",
            "",
        )
        check(receipt.classification == Classification.FINANCIAL && !receipt.archive)
        check(PersianSearch("ميروم 42").matches("می‌روم ۴۲"))
        check(AuthenticationDetector.codeForCopy(otpBody) == "۴۸۲۶۹۱")
        check(AuthenticationDetector.codeForCopy("۱۲۳۴۵۶") == null)
    }

    @Test
    fun protectedMessagesStayInInbox() {
        val protected = listOf(
            "مرسوله آزمایشی شما تحویل شد. رهگیری: ۱۲۳۴۵. برای جزئیات https://example.invalid",
            "رزرو آزمایشی شما برای ۱۴۰۵/۰۹/۱۲ ساعت ۱۰ تایید شد.",
            "تماس بی پاسخ از ۰۲۱۰۰۰۰۰۰۰۰ در تاریخ ۱۴۰۵/۰۹/۱۲ ساعت ۱۲:۳۰",
            "https://example.invalid",
            "لغو ۱۱",
            "سلام، فردا ساعت چند می‌رسی؟",
        )
        protected.forEachIndexed { index, text ->
            check(!OfflineMessageClassifier.classify(text, "1000").archive) { "Protected fixture ${index + 1}" }
        }
    }

    @Test
    fun adaptiveFingerprintsAreSaltedAndProtectAuthentication() {
        val offer = "پیشنهاد ویژه خرید کفش ورزشی و پوشاک زمستانی با تخفیف ۴۰ درصد. همین حالا سفارش دهید https://example.invalid"
        val analysis = OfflineMessageClassifier.analyze(offer, "1000")
        check(analysis.decision.archive)
        val first = checkNotNull(analysis.template("fixture-one"))
        check(first == analysis.template("fixture-one"))
        check(first.key != analysis.template("fixture-two")?.key)
        check(first.key.matches(Regex("[0-9a-f]{64}")))
        check(OfflineMessageClassifier.analyze(otpBody, "1000").template("fixture-one") == null)
    }

    @Test
    fun roleAndSimIdentityGateSending() {
        val granted = SmsAccess(roleReady = true, held = true, read = true, send = true, receive = true)
        check(granted.canSend && granted.missingSmsPermissions().isEmpty())
        check(listOf(
            granted.copy(roleReady = false), granted.copy(held = false), granted.copy(read = false),
            granted.copy(send = false), granted.copy(receive = false),
        ).none(SmsAccess::canSend))
        val first = SmsSim(1, 0, "A", 10)
        val second = SmsSim(2, 1, "B", 11)
        check(listOf(first, second).verifiedSubscriptions() == mapOf(1 to first, 2 to second))
        check(listOf(first, first.copy(slot = 1), second).verifiedSubscriptions() == mapOf(2 to second))
    }

    @Test
    fun unsubscribeFixtures() {
        val sender = "10001234"
        val texts = listOf(
            "لغو11", "لغو ۱۱", "لَغْو‌ ١١", "لغو: ۱ ۱", "لغو １１",
            "برای لغو عدد ۱۱ را بفرستید", "عدد ۱۱ را برای لغو بفرستید",
            "unsubscribe: reply 11", "reply 11 to unsubscribe", "لإلغاء الاشتراك أرسل ١١",
        )
        for ((i, body) in texts.withIndex()) {
            check(unsubscribeInstructions(body, sender).any { it.command == "11" && it.eligibility == UnsubscribeEligibility.Bulk }) {
                "Positive fixture ${i + 1}"
            }
        }
        for ((i, body) in listOf("کد تایید ۱۱", "شماره لغو: ۱۱", "لغو ۱۱۰", "لغو ۱۱.۵", "لغو ۱۱ تومان", "لغو off", "لغو https://example.invalid", "به این پیامک پاسخ ندهید. لغو ۱۱").withIndex()) {
            check(unsubscribeInstructions(body, sender).none { it.eligibility != UnsubscribeEligibility.Review }) { "Negative fixture ${i + 1}" }
        }
        check(unsubscribeInstructions("برای لغو ۱۱ را به شماره ۳۰۰۰۱۲۳۴ ارسال کنید", sender).any { it.eligibility == UnsubscribeEligibility.Individual }) { "Explicit destination" }
        check(unsubscribeAddress("000000") == null)
        check(unsubscribeRecipient("+989120000000") == unsubscribeRecipient("09120000000"))
        check(confirmsUnsubscribe("اشتراک شما لغو شد"))
        check(!confirmsUnsubscribe("برای لغو عضویت ۱۱ ارسال کنید"))
    }

    private val otpBody = "کد ورود آزمایشی شما: ۴۸۲۶۹۱. این کد را با کسی به اشتراک نگذارید."
}
