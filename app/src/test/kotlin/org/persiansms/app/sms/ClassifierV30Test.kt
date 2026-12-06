package org.persiansms.app.sms

import org.junit.Test
import org.persiansms.app.sms.classification.AuthenticationDetector
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.ClassificationReason
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.ProtectionSignal

class ClassifierV30Test {
    @Test
    fun datedAndPostedEventsTakePrecedenceOverAnAd() {
        val cases = listOf(
            ClassificationReason.FINANCIAL_TRANSACTION to
                "خرید از حساب نمونه\n۴۵**-**-۳۱\nمبلغ: ۲۵۰٬۰۰۰ ریال\nزمان: ۱۴۰۵/۰۹/۱۲ ۱۳:۳۰:۱۰\nمانده: ۸۵۰٬۰۰۰ ریال",
            ClassificationReason.FINANCIAL_TRANSACTION to
                "پرداخت بانکی برای فعالسازی ۷ روزه ۶ گیگابایت بسته ترکیبی اینترنت با موفقیت انجام شد. " +
                "هزینه بسته: ۱۶۰ هزار ریال. شماره پیگیری بانکی: ۴۱۷۵۲۹. شناسه پرداخت: ۸۶۴۳۲۱",
            ClassificationReason.FINANCIAL_TRANSACTION to
                "مبلغ ۲۰ هزار تومان اعتبار بابت خرید ۲۵۰ هزار تومانی به حساب اعتباری فروشگاه شما شارژ شد. " +
                "مانده اعتبار حساب اعتباری فروشگاه: مبلغ ۶۰ هزار تومان",
            ClassificationReason.INSTALLMENT_UPDATE to
                "موعد تسویه بسته اعتباری رسیده است. تا پایان امروز بدهی خود را پرداخت کنید",
            ClassificationReason.BILLING_UPDATE to
                "صورت‌حساب دوره دی\nکارکرد دوره: ۳۰۰٬۰۰۰ ریال\nمالیات: ۹٬۰۰۰ ریال",
            ClassificationReason.ACCOUNT_STATUS to
                "آوای انتظار فعلی شما کد ۴۸۱۹۲ تا ۱۴۰۵/۰۹/۱۲ به‌صورت خودکار تمدید می‌شود و ۸٬۰۰۰ ریال از اعتبار کسر خواهد شد",
            ClassificationReason.ACCOUNT_STATUS to
                "آهنگ پیشواز ۵۲۷۳۴ شما برای یک ماه تمدید شد و ۸٬۰۰۰ تومان از اعتبار کسر شد. اعتبار تا ۱۴۰۵/۱۰/۱۷",
            ClassificationReason.ACCOUNT_STATUS to
                "سرویس آوای انتظار با کد ۵۲۷۳۴ تا ۱۴۰۵/۰۹/۱۲ تمدید و مبلغ ۸٬۰۰۰ ریال از اعتبارتان کسر خواهدگردید",
            ClassificationReason.MOBILE_SERVICE to
                "مهلت استفاده از بسته اینترنت ۱۰ گیگابایتی شما در ساعت ۱۴:۳۰ تاریخ ۱۴۰۵/۰۹/۱۲ به پایان خواهد رسید",
            ClassificationReason.MOBILE_SERVICE to
                "بسته ترکیبی ۴ گیگ اینترنت و ۲۰ دقیقه مکالمه یک روزه برای شما فعال شد",
            ClassificationReason.MOBILE_SERVICE to
                "سقف مصرف اینترنت با تعرفه آزاد شما به اتمام رسید",
            ClassificationReason.MOBILE_SERVICE to
                "شماره خط: ۰۹۰۰۰۰۰۰۰۰۰\nمصرف اینترنت شما با تعرفه آزاد محاسبه می‌شود",
            ClassificationReason.INSURANCE_UPDATE to
                "فقط ۳ روز تا پایان اعتبار بیمه شخص ثالث‌تان باقی است",
            ClassificationReason.ORDER_UPDATE to
                "بابت تاخیر در ارسال سفارشتان پوزش می‌خواهیم. اعتبار خرید برای جبران تاخیر",
            ClassificationReason.MOBILE_SERVICE to
                "شما در تاریخ ۱۴۰۵/۰۹/۱۲ ساعت ۱۳:۳۰ تعداد ۲ تماس از شماره ۰۹۰۰۰۰۰۰۰۰۰ داشته‌اید",
            ClassificationReason.ACCOUNT_SECURITY_EVENT to
                "تلاش مشکوک برای ورود به حساب شناسایی شد. در صورت عدم تشخیص این ورود، پشتیبانی را مطلع کنید",
        )
        val ad = "با خرید بسته اینترنت تخفیف‌دار ۳۰ درصد صرفه‌جویی کنید. کد فعال‌سازی *۱۲۰*۷#"
        cases.forEachIndexed { index, (reason, body) ->
            val decision = OfflineMessageClassifier.classify("$body\n\n$ad", "")
            check(reason in decision.reasons && decision.protection.isNotEmpty() && !decision.archive && !decision.archiveFromSavedContact) {
                "Protected v30 fixture ${index + 1}: $decision"
            }
        }
    }

    @Test
    fun corroboratedAcquisitionAndRewardOffersArchive() {
        val cases = listOf(
            "با تبدیل سیمکارت اعتباری به دائمی تا یک ماه اینترنت هدیه بگیرید. *۱۲۰*۷#",
            "برای تبدیل سیم‌کارت اعتباری خود به دائمی، با طرح قرعه‌کشی ماهانه شانس برنده شدن دارید. *۱۲۰*۷#",
            "بسته تخفیف‌دار مکالمه ویژه امروز. کد پیشنهادی *۱۲۰*۷#",
            "تخفیف بسته‌ی مکالمه مخصوص شما. برای خرید کد دستوری *۱۲۰*۷#",
            "بسته مکالمه ۷ روزه، قیمت: ۴۹ت. بسته اینترنت ۲ گیگ، فقط ۳۹ت. شماره‌گیری *۱۲۰*۷#",
            "بدون پرداخت هزینه آنی، اینترنت و شارژ بگیر؛ بسته‌ات رو انتخاب کن",
            "تخفیف بسته اینترنت فعال شد؛ برای خرید بسته اینترنت با تخفیف ۳۰ درصد شماره‌گیری کنید *۱۲۰*۷#",
            "با اولین ورود به حساب در قرعه‌کشی شرکت کنید و جایزه بگیرید",
            "با دانلود برنامه شانس برنده شدن دارید. https://example.invalid",
            "به ازای هر تماس، ۵ دقیقه مکالمه رایگان بگیرید",
            "با معرفی هر دوست، ۴۰ هزار تومان اعتبار خرید بگیرید",
            "با خرید بسته در گردونه شانس شرکت کنید و جایزه بگیرید",
            "گوشی موبایل به صورت قسطی. جهت اطلاعات بیشتر تماس بگیرید",
            "اشتراک یک‌ساله با تخفیف ۳۰ درصد. همین حالا عضو شوید",
        )
        val failures = cases.mapIndexedNotNull { index, body ->
            val decision = OfflineMessageClassifier.classify(body, "9000")
            if (decision.archive) null else "Promotion v30 fixture ${index + 1}: $decision"
        }
        check(failures.isEmpty()) { failures.joinToString("\n") }
        check(!OfflineMessageClassifier.classify(cases.first(), "fixture").archiveFromSavedContact)
    }

    @Test
    fun futureOrUnverifiedStatementsDoNotBecomePostedEvents() {
        val statements = listOf(
            "برای فعال‌سازی بسته اینترنت همین حالا پرداخت کنید. شماره پیگیری را پس از پرداخت دریافت می‌کنید.",
            "اعتبار هدیه به حساب اعتباری شما واریز شد. برای استفاده از این اعتبار ابتدا درخواست اعتبار ثبت کنید.",
            "اینترنت شما با تعرفه آزاد محاسبه می‌شود. برای اطلاع از نرخ شماره‌گیری کنید.",
            "تا پایان مهلت فعال‌سازی بسته هدیه سه ساعت مانده است. برای دریافت بسته خرید کنید.",
            "برای فعال‌سازی آهنگ پیشواز جدید، کد آهنگ دلخواه را ارسال کنید.",
        )
        statements.forEachIndexed { index, body ->
            val decision = OfflineMessageClassifier.classify(body, "")
            check(ProtectionSignal.FINANCIAL !in decision.protection && ProtectionSignal.SERVICE !in decision.protection) {
                "Unverified v30 fixture ${index + 1}: $decision"
            }
        }
        val update = OfflineMessageClassifier.classify("نسخه برنامه به‌روز شد. برای مشاهده تغییرات برنامه را باز کنید.", "")
        check(!update.archive)
        val personal = OfflineMessageClassifier.classify("خاله جان، فردا تماس بگیر که با هم حساب کنیم.", "")
        check(!personal.archive)
    }

    @Test
    fun trailingNulDoesNotHideVerificationEvidence() {
        val body = "<#> ۵۱۹۳۷۶\nA7w4abD9Z2x"
        val corrupted = "$body\u0000 \u0000\r\n"
        val plain = OfflineMessageClassifier.classify(body, "")
        val transport = OfflineMessageClassifier.classify(corrupted, "")
        check(plain.classification == Classification.AUTHENTICATION && transport == plain && !transport.archive)
        check(AuthenticationDetector.codeForCopy(corrupted) == "۵۱۹۳۷۶")
    }
}
