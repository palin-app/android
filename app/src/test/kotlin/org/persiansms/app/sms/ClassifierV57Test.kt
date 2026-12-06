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

class ClassifierV57Test {
    @Test
    fun operationalEvidenceWinsOverAppLinksAndOffers() {
        val ad = "با خرید بسته اینترنت هدیه بگیرید. https://example.invalid/offer"
        val notices = listOf(
            ClassificationReason.INSTALLMENT_UPDATE to
                "اخرین مهلت تسویه بدون جریمه\nمبلغ اقساط شما ۲٬۷۴۰٬۰۰۰ ریال است.\nپرداخت بدهی از طریق پنل",
            ClassificationReason.MOBILE_SERVICE to
                "اعتبار حساب اصلی و اینترنت شما در حال اتمام است. برای جلوگیری از قطع سرویس، حساب را شارژ کنید.",
            ClassificationReason.ACCOUNT_STATUS to
                "برای تداوم استفاده از خدمات، لازم است اپلیکیشن را به‌روزرسانی کنید. نسخه قبلی هفته بعد غیرفعال خواهد شد.",
            ClassificationReason.MOBILE_SERVICE to
                "مشترک گرامی ۰۹۰۰۰۰۰۰۰۰۰\nبسته ۲.۵ گیگابایت به قیمت ۷۲۴۰۰ ریال تا تاریخ ۱۴۰۶.۰۲.۰۶ ۱۷:۴۰ فعال شد.",
            ClassificationReason.FINANCIAL_TRANSACTION to
                "واریز مبلغ ۴۳۰۰۰۰ ریال\nمشترک گرامی ۰۹۰۰۰۰۰۰۰۰۰\nحساب اعتباری خرید شما شارژ شد.",
            ClassificationReason.MOBILE_SERVICE to
                "بسته مکالمه اصلی شما از حساب اعتباری به حساب دائمی انتقال داده شد.",
            ClassificationReason.MOBILE_SERVICE to
                "سیم‌کارت اعتباری شما با موفقیت دائمی شده است. می‌توانید سقف مصرف خود را افزایش دهید.",
            ClassificationReason.ACCOUNT_STATUS to
                "پنل پیامک شما در آستانه انقضا قرار دارد. از لینک زیر می‌توانید تمدید کنید.",
            ClassificationReason.INSURANCE_UPDATE to
                "هشدار: بیمه اتومبیل با پلاک ۳۱ ب ۰۱۲ ایران ۲۱ منقضی شده است. قسطی تمدید کنید.",
            ClassificationReason.ACCOUNT_STATUS to
                "آخرین مراجعه شما ۱۴۰۶/۰۲/۰۶\nشارژ شما ۵۹۰۰۰ ریال\nشما می‌توانید اعتبار بیشتری تهیه کنید.",
            ClassificationReason.INSTALLMENT_UPDATE to
                "۶ روز تا پایان بخشودگی جرایم دیرکرد باقی مانده است. بیمه خود را قسطی تمدید کنید.",
            ClassificationReason.ACCOUNT_STATUS to
                "عضویت شما در سرویس آهنگ پیشواز با موفقیت انجام شد.\nپیشنهادها: کد آهنگ مورد علاقه را بفرستید.",
            ClassificationReason.BILLING_UPDATE to
                "شما برای آگهی میز تحریر دست دوم درخواست پرداخت امن داشته‌اید. با پرداخت امن از خریدتان مطمئن شوید.",
        )
        notices.forEachIndexed { index, (reason, body) ->
            val decision = classify("$body\n$ad")
            assertTrue("Service scenario ${index + 1}: $decision", reason in decision.reasons)
            assertTrue(decision.protection.isNotEmpty())
            assertFalse(decision.archive)
        }
    }

    @Test
    fun separatesFutureOffersFromRecordedStates() {
        val offers = listOf(
            "با ثبت‌نام امروز بسته اینترنت یک‌ماهه فعال خواهد شد. با شماره‌گیری *۱۲۳*۴# تخفیف بگیرید.",
            "فرصت محدود برای دریافت وام بدون ضامن. درخواست اعتبار را اینجا ثبت کنید https://example.invalid/loan",
            "بیمه خودرو را بدون پیش‌پرداخت و با شرایط قسطی بخرید. برای خرید https://example.invalid/policy",
            "فروش سرور مجازی دوباره فعال شد. تحویل فوری و تعرفه ویژه تا جمعه.",
            "نسخه جدید اپلیکیشن با امکانات تازه به بازار آمد. دانلود برای اندروید https://example.invalid/app",
            "کسب‌وکارها می‌توانند با سرویس ارسال رمز یکبارمصرف هزینه کمتری بدهند. برای مشاوره تماس بگیرید: ۰۹۰۰۰۰۰۰۰۰۰",
            "سلام کجایی؟\nکارگاه تدوین ویدیو از صفر، ظرفیت محدود. برای ثبت نام عدد ۶ را بفرستین.",
            "به ازای دعوت دوستان پاداش بگیرید. شروع دعوت و دریافت جایزه https://example.invalid/friend",
        )
        offers.forEachIndexed { index, body ->
            val decision = classify(body)
            assertTrue("Solicitation scenario ${index + 1}: $decision", decision.archive)
        }
        assertNull(AuthenticationDetector.codeForCopy("برای تخفیف، کد: ۲۹۸۴۱ را هنگام خرید وارد کنید. برای سفارش پوشاک https://example.invalid/"))
        assertEquals("۲۹۸۴۱", AuthenticationDetector.codeForCopy("کد ورود شما: ۲۹۸۴۱\nآن را به کسی ندهید."))
        assertFalse(classify("این بسته هنوز فعال نشده و تأییدش برای زمان دیگری است.").archive)
        assertFalse(classify("https://example.invalid/link\nلغو ۱۱").archive)
    }

    @Test
    fun distinguishesPublicWarningsFromPersonalSecurityAndEmergencyAlerts() {
        val broadcasts = listOf(
            "هموطنان گرامی، در صورت دریافت پیام از شماره ناشناس با درخواست وجه، ابتدا از مسیر رسمی بررسی کنید.",
            "شهروندان عزیز، باز کردن لینک جعلی در پیام ابلاغیه ممکن است به سرقت از حساب منجر شود.",
            "دادگستری شهرستان\nمعاملات خودرو با اسناد جعلی جرم است و موجب تعقیب کیفری خواهد شد.",
            "وزارت اطلاعات\nتخلفات را گزارش دهید. ارسال گزارش از طریق سامانه رسمی یا شماره تماس ۱۲۳۴.",
        )
        broadcasts.forEachIndexed { index, body ->
            val decision = classify(body)
            assertTrue("Public advisory scenario ${index + 1}: $decision", decision.archive)
            assertFalse(decision.archiveFromSavedContact)
        }

        assertEquals(Classification.ACCOUNT_SECURITY, classify(
            "ورود غیرمجاز به حساب شما شناسایی شد. اگر این ورود را نمی‌شناسید، از سایت رسمی رمز را تغییر دهید.",
        ).classification)
        assertFalse(classify("اخطار فوری نشت گاز. ساختمان را فورا تخلیه کنید.").archive)
        assertFalse(classify("کجایی؟ بعد جلسه بهم زنگ بزن، میام پیشت.").archive)
    }

    private fun classify(body: String) = OfflineMessageClassifier.classify(body, "")
}
