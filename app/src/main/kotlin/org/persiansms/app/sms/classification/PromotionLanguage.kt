package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object PromotionLanguage {
    private val plural = listOf("ها", "های", "هایی", "هایمان", "هایتان", "هایشان")
    private val nominal = plural + listOf("ی", "ای", "ام", "ات", "اش", "مان", "تان", "شان")
    private val markedNouns = setOf(
        "تخفیف", "محصول", "کالا", "سرویس", "بسته", "فروشگاه", "سفارش", "پیشنهاد",
        "جشنواره", "کمپین", "هدیه", "جایزه", "پاداش", "قیمت", "خدمت", "مراسم", "کاروان", "دوره",
    )
    private val word = phrase("""[\p{L}\p{M}]{1,48}""")
    private val separatedSuffix = phrase(
        """(${markedNouns.joinToString("|")}) (?:${(plural + "ای").joinToString("|")})""",
    )
    private val repeatedLetter = Regex("""([\p{L}])\1""")
    private val aliases = buildMap {
        for (root in markedNouns) {
            for (ending in nominal) put(root + ending, root)
        }
        fun aliases(root: String, vararg forms: String) {
            for (form in forms) put(form, root)
        }
        aliases("تخفیف", "تخفیفات", "تخفیفاتی", "تخفیفاتمان", "discount", "discounts", "takhfif", "takhfeef")
        aliases("هدیه", "هدایا", "هدایای", "هدیهی", "هدییه", "gift", "gifts", "hadie", "hadiye", "hedie", "hedye")
        aliases("جایزه", "جوایز", "جوایزی", "جوایزش", "جوایزتان", "prize", "prizes", "jayze")
        aliases("پاداش", "reward", "rewards", "bonus", "bonuses", "padash")
        aliases("رایگان", "رایگانی", "رایگانه", "freebie", "rayegan", "raayegan", "raygaan")
        aliases("حراج", "حراجی", "حراجیه", "حراجمان", "clearance", "haraj")
        aliases("قیمت", "قیمتای", "price", "prices", "gheymat", "gheimat", "gheymate")
        aliases("ارزان", "ارزون", "ارزانتر", "ارزانترین", "ارزونتر", "ارزونترین", "ارزونه", "arzoon")
        aliases("خرید", "خریداری", "kharid", "purchase", "purchases")
        aliases("فروش", "foroosh", "forush", "forosh")
        aliases("سفارش", "sefaresh", "sefareshat", "sefareshha")
        aliases("قسطی", "اقساطی", "اقساط", "aghsati", "ghesti")
        aliases("جشنواره", "جشنوارش", "فستیوال", "jashnvareh")
        aliases("پیشنهاد", "پیشنهادات", "پیشنهادای", "offer", "offers", "pishnahad")
        aliases("مشتری", "مشتریان", "مشتریا", "مشتریها", "مشتریای", "مشتریهای")
        aliases("محصول", "محصولات", "محصولاتی", "کالاها", "کالاهای")
        aliases("خدمت", "خدمات", "خدماتی", "خدمتهای")
        aliases("نامزد", "نامزدها", "نامزدهای", "کاندیدا", "کاندیداها", "کاندیداهای")
        aliases("داوطلب", "داوطلبان", "داوطلبین", "داوطلبها", "داوطلبهای")
        aliases("اهدای", "اعطای", "تقدیم")
        aliases("ویژه", "انحصاری", "استثنایی", "بخصوص")
        aliases("کنید", "کن", "کنین", "کنیدش", "kon", "konid", "konin")
        aliases("بخرید", "بخر", "بخرین", "bekhar", "bekharid", "bekharin")
        aliases("بگیرید", "بگیر", "بگیرین", "begir", "begirid", "begirin")
        aliases("بفرستید", "بفرست", "بفرستین", "befrest", "befrestid", "befrestin")
        aliases("ببینید", "ببین", "ببینین", "bebin", "bebinid")
        aliases("بخوانید", "بخون", "بخونید", "بخونین")
        aliases("بشنوید", "بشنو", "بشنوین")
        aliases("بدهید", "بده", "بدید", "بدین")
        aliases("دهید", "دهین")
        aliases("بپیوندید", "بپیوند", "بپیوندین")
        aliases("بزنید", "بزن", "بزنین", "bezan", "bezanid")
        aliases("بیایید", "بیاین", "بیاید", "بیا", "biain", "bia")
    }
    private val emphaticWords = setOf("تخفیف", "هدیه", "جایزه", "رایگان", "ارزان", "ارزون", "حراج", "discount", "takhfif")
    private val compounds = listOf(
        phrase("""ثبت[ -]?نام(?:ی)?|sabt[ -]?nam|sign[ -]?up|register""") to "ثبتنام",
        phrase("""فعال[ -]?سازی|faal[ -]?sazi|activate""") to "فعالسازی",
        phrase("""قرعه[ -]?کشی(?:ها)?|giveaway|sweepstakes?""") to "قرعهکشی",
        phrase("""نظر[ -]?سنجی(?:ها)?|survey""") to "نظرسنجی",
        phrase("""کش[ -]?بک|cash[ -]?back|بازگشت نقدی""") to "کشبک",
        phrase("""هم[ -]?اکنون|همین حالا|همین الان|right now""") to "اکنون",
        phrase("""سبد[ -]?خرید(?:تان|ت|مان)?|shopping cart|your cart""") to "سبدخرید",
        phrase("""پیش[ -]?فروش|pre[ -]?order""") to "پیشفروش",
        phrase("""اینترنتی|ان[ -]?لاین|online""") to "انلاین",
        phrase("""نیم[ -]?بها|نصف قیمت|half[ -]?price""") to "نیمبها",
        phrase("""راه[ -]?اندازی|افتتاحیه""") to "افتتاح",
        phrase("""سیم[ -]?کارت""") to "سیمکارت",
        phrase("""وب[ -]?سایت|website""") to "وبسایت",
        phrase("""رای[ -]?گیری|رای بده(?:ید|ین)?""") to "رایگیری",
        phrase("""کمک[ -]?های مردمی|fundraiser""") to "کمک مردمی",
    )

    fun normalize(text: String): String {
        val nominalized = separatedSuffix.replace(text) { it.groupValues[1] }
        val joined = compounds.fold(nominalized) { value, (pattern, replacement) -> pattern.replace(value, replacement) }
        return word.replace(joined) { match ->
            val spelling = match.value
            aliases[spelling] ?: when {
                spelling.length >= 5 && repeatedLetter.containsMatchIn(spelling) -> expressiveForm(spelling)
                else -> spelling
            }
        }
    }

    private fun expressiveForm(word: String): String {
        val compact = buildString(word.length) {
            for (character in word) {
                if (isEmpty() || last() != character) append(character)
            }
        }
        return if (compact in emphaticWords) aliases[compact] ?: compact else word
    }
}

