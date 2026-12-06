package org.persiansms.app.sms

import org.junit.Test
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.ClassificationReason
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.ProtectionSignal

class ClassifierV29Test {
    @Test
    fun recordsRetainPriorityOverAttachedOffers() {
        val offer = "همین حالا با ۳۰ درصد تخفیف خرید کنید. https://example.invalid"
        val cases = listOf(
            Triple(
                "خرید از حساب\nمبلغ: ۲۵۰٬۰۰۰ ریال\nمانده: ۸٬۰۰۰٬۰۰۰ ریال\nتاریخ: ۱۴۰۵/۰۹/۱۲\nساعت: ۱۴:۳۰",
                ClassificationReason.FINANCIAL_TRANSACTION, ProtectionSignal.FINANCIAL,
            ),
            Triple(
                "برداشت وجه\n۱۲۳۴-****-۷۸۹۰\nمبلغ: −۲۵۰٬۰۰۰٫۵۰ ریال\nشماره پیگیری: ABC-1245",
                ClassificationReason.FINANCIAL_TRANSACTION, ProtectionSignal.FINANCIAL,
            ),
            Triple(
                "مبلغ ۲۰۰ هزار تومان به کیف پول دیجیتال شما واریز شد. موجودی فعلی: ۳۰۰ هزار تومان",
                ClassificationReason.FINANCIAL_TRANSACTION, ProtectionSignal.FINANCIAL,
            ),
            Triple(
                "اعتبار شما افزایش یافت. مانده قابل استفاده کیف پول الکترونیکی‌تون: ٣٠٠ هزار تومان",
                ClassificationReason.FINANCIAL_TRANSACTION, ProtectionSignal.FINANCIAL,
            ),
            Triple("قسط تسهیلات شما در تاریخ ۲۰ آذر سررسید می‌شود", ClassificationReason.INSTALLMENT_UPDATE, ProtectionSignal.FINANCIAL),
            Triple("بابت بدهی قبلی خود تا ۲۰ آذر اقدام به پرداخت کنید", ClassificationReason.INSTALLMENT_UPDATE, ProtectionSignal.FINANCIAL),
            Triple(
                "شما در تاریخ ۱۴۰۵/۰۹/۱۲ ساعت ۱۳:۳۰ تعداد ۲ تماس از شماره ۰۹۰۰۰۰۰۰۰۰۰ داشته‌اید. " +
                    "با نصب برنامه از اینترنت هدیه بهره‌مند شوید",
                ClassificationReason.MOBILE_SERVICE, ProtectionSignal.SERVICE,
            ),
            Triple(
                "شما در تاریخ ۱۴۰۵/۰۹/۱۲ ساعت ۱۳:۳۰ دو پیام و ۲ تماس ازدست‌رفته از شماره ۰۹۰۰۰۰۰۰۰۰۰ دریافت کرده‌اید",
                ClassificationReason.MOBILE_SERVICE, ProtectionSignal.SERVICE,
            ),
            Triple(
                "بسته اینترنت ۱.۵ گیگابایتی شما در تاریخ ۱۴۰۵/۰۹/۱۲ ساعت ۲۳:۵۹ به پایان می‌رسد",
                ClassificationReason.MOBILE_SERVICE, ProtectionSignal.SERVICE,
            ),
            Triple(
                "بسته ۱٫۵ گیگابایتی شما در تاریخ ۱۴۰۵/۰۹/۱۲ به اتمام می‌رسد",
                ClassificationReason.MOBILE_SERVICE, ProtectionSignal.SERVICE,
            ),
            Triple("سیم‌کارت اعتباری شما به دائمی تبدیل شد", ClassificationReason.MOBILE_SERVICE, ProtectionSignal.SERVICE),
            Triple("اعتبار بیمه شما در تاریخ ۱۴۰۵/۰۹/۲۰ پایان می‌یابد", ClassificationReason.INSURANCE_UPDATE, ProtectionSignal.SERVICE),
            Triple("تمدید خودکار اشتراک فعلی شما غیرفعال شد", ClassificationReason.ACCOUNT_STATUS, ProtectionSignal.SERVICE),
            Triple("رزرو هتل شما برای ۱۴۰۵/۰۹/۲۰ تایید شد", ClassificationReason.ORDER_UPDATE, ProtectionSignal.SERVICE),
            Triple("ورود مشکوک به حساب شناسایی شد", ClassificationReason.ACCOUNT_SECURITY_EVENT, ProtectionSignal.SECURITY),
            Triple("کد ورود شما ۴۸۲۶۹۱", ClassificationReason.AUTHENTICATION_CONTEXT, ProtectionSignal.AUTHENTICATION),
        )
        cases.forEachIndexed { index, (body, reason, signal) ->
            val decision = OfflineMessageClassifier.classify("$body\n\n$offer", "")
            check(reason in decision.reasons && signal in decision.protection && !decision.archive) {
                "Protected fixture ${index + 1}: $decision"
            }
            if (signal == ProtectionSignal.FINANCIAL) check(decision.classification == Classification.FINANCIAL)
        }
    }

    @Test
    fun commercialLookalikesRequireIndependentOfferAndAction() {
        val promotions = listOf(
            "با اولین خرید، ۲۰۰ هزار تومان به کیف پول شما اضافه می‌شود. خرید کنید.",
            "برای دریافت ۲۰۰ هزار تومان اعتبار هدیه، درخواست خود را ثبت کنید.",
            "گوشی موبایل با اقساط ۱۲ ماهه و بدون پیش‌پرداخت؛ همین حالا خرید کنید.",
            "برای دریافت وام فوری بدون ضامن ثبت‌نام کنید.",
            "بسته ۱٫۵ گیگابایتی ویژه با تخفیف ۳۰ درصد، همین حالا فعال کنید.",
            "تبدیل سیم‌کارت اعتباری به دائمی با اینترنت هدیه. برای فعال‌سازی، عدد ۵ را ارسال کنید.",
            "بسته اینترنت ۱٫۵ گیگابایت ۷ روزه ۴۹ت. کد فعال‌سازی *۱۲۰*۷#",
            "برنامه را نصب کن، وارد حساب شو و جایزه بگیر.",
            "با ثبت‌نام و فعال‌سازی حساب، اینترنت هدیه دریافت کنید.",
            "دوستت را دعوت کن و اعتبار خرید بگیر.",
            "دوباره خرید کن و هدیه مخصوص بازگشت بگیر.",
            "بیمه خودرو با ۳۰ درصد تخفیف؛ همین حالا خرید کنید.",
            "اشتراک ماهانه با قیمت ویژه؛ برای فعال‌سازی اقدام کنید.",
            "هزینه اشتراک ماهانه: ۷۹ هزار تومان. همین حالا عضو شوید.",
            "تور مسافرتی با تخفیف ۲۵ درصد، همین حالا رزرو کنید.",
            "رزرو ناتمام هتل؛ رزروتان را تکمیل کنید و از کد تخفیف استفاده کنید.",
            "سبد خریدت هنوز آماده است. با کد تخفیف خرید را تکمیل کنید.",
            "دعوت عمومی به مراسم غدیر. پخش زنده از شبکه محلی ساعت ۱۸.",
        )
        val unrouted = promotions.mapIndexedNotNull { index, body ->
            val decision = OfflineMessageClassifier.classify(body, "fixture")
            if (decision.archive) null else "Promotion fixture ${index + 1}: $decision"
        }
        check(unrouted.isEmpty()) { unrouted.joinToString("\n") }
    }

    @Test
    fun weakCuesAndPersonalGreetingsStayVisible() {
        val cases = listOf(
            "مبلغ خرید فقط ۲۵۰ هزار تومان، همین حالا سفارش دهید",
            "با خرید امروز ۲۰۰ هزار تومان اعتبار بگیرید",
            "با افزایش موجودی حساب خود در قرعه‌کشی شرکت کنید",
            "مانده حساب شما می‌تواند چند برابر شود؛ ثبت‌نام کنید",
            "۲۰۰ هزار تومان اعتبار ویژه برای شما",
            "با ما تماس بگیرید و جایزه دریافت کنید",
            "عید غدیر مبارک",
            "عاشورا را تسلیت می‌گویم",
            "من برای مراسم محرم ساعت ۷ می‌رسم.",
            "سفارش ناتمام شما تا ۲۰ آذر قابل پرداخت است.",
        )
        cases.forEachIndexed { index, body ->
            val decision = OfflineMessageClassifier.classify(body, "")
            check(ProtectionSignal.FINANCIAL !in decision.protection) { "Weak finance fixture ${index + 1}: $decision" }
            if (index >= 4) check(!decision.archive) { "Inbox fixture ${index + 1}: $decision" }
        }
        val broadcast = OfflineMessageClassifier.classify("دعوت عمومی به مراسم غدیر. پخش زنده از شبکه محلی ساعت ۱۸.", "")
        check(broadcast.archive && !broadcast.archiveFromSavedContact)
        val greeting = OfflineMessageClassifier.analyze("عید غدیر مبارک", "")
        check(greeting.template("fixture") == null)
    }
}
