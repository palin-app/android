package org.persiansms.app.sms.classification

internal class MessageIntent(text: String) {
    private enum class Role {
        MARKET, PRICE, BENEFIT, PROMPT, BUY, INFO, REPLY, LAUNCH, COURSE, JOB, MEDIA, ACCESS,
        PRODUCT, FEEDBACK, PARTICIPATE, PUBLIC, RISK, CAUTION, HEALTH, LAW, REWARD, FINANCE,
        TELCO, CONDITIONAL, NEGATED, EVENT, LINK, QUANTITY, MONEY, COUPON, AUTH_PRODUCT,
        HOSTING, REFERRAL, UPGRADE, UPGRADE_ACTION, TOPIC_GUIDE, JOB_ENTRY, REDEMPTION, VIEW,
    }

    private data class Cue(val role: Role, val start: Int, val end: Int, val clause: Int)
    private data class Frame(
        val reason: ClassificationReason,
        val roles: List<Set<Role>>,
        val support: ClassificationReason = ClassificationReason.BRAND_OUTREACH,
        val public: Boolean = false,
    )

    private val byRole = Array(Role.entries.size) { ArrayList<Cue>(4) }
    private val events = HashSet<Int>()
    private val hypothetical = HashSet<Int>()

    init {
        val tokens = ContextualPhraseIndex.tokenize(text)
        var clause = 0
        val clauses = IntArray(tokens.size)
        for ((i, token) in tokens.withIndex()) {
            clauses[i] = clause
            if (token.value in boundaries) clause++
        }
        for ((i, token) in tokens.withIndex()) {
            when {
                token.value == ClassificationText.LINK.toString() -> add(Role.LINK, i, i, clauses[i])
                token.value == "کد" && tokens.getOrNull(i - 1)?.value == "با" &&
                    tokens.getOrNull(i + 1)?.value?.let { it.length in 3..8 && it.all(Char::isDigit) } == true ->
                    add(Role.COUPON, i, i + 1, clauses[i])
                token.value.all(Char::isDigit) -> {
                    if (tokens.getOrNull(i + 1)?.value in monetaryUnits) add(Role.MONEY, i, i + 1, clauses[i])
                    else add(Role.QUANTITY, i, i, clauses[i])
                }
            }
            val candidates = vocabulary[stem(token.value)] ?: continue
            for ((role, words) in candidates) {
                val last = i + words.lastIndex
                if (last < tokens.size && clauses[i] == clauses[last] &&
                    words.indices.all { stem(tokens[i + it].value) == words[it] }
                ) add(role, i, last, clauses[i])
            }
        }
        byRole[Role.CONDITIONAL.ordinal].mapTo(hypothetical, Cue::clause)
        byRole[Role.NEGATED.ordinal].mapTo(hypothetical, Cue::clause)
        byRole[Role.EVENT.ordinal].asSequence().filterNot { it.clause in hypothetical }.mapTo(events, Cue::clause)
    }

    fun promotion(): ContextualPromotions.Match? {
        for (frame in frames) {
            if (frame.roles.any { roles -> roles.none { byRole[it.ordinal].isNotEmpty() } }) continue
            if (matches(frame.roles, frame.public)) return ContextualPromotions.Match(frame.reason, frame.support)
        }
        return null
    }

    fun sellsAuthentication(): Boolean = matches(authenticationSale, public = false)

    fun sellsHosting(): Boolean = matches(hostingSale, public = false)

    fun advertisesReferral(): Boolean = matches(referralSale, public = true)

    private fun matches(roles: List<Set<Role>>, public: Boolean): Boolean {
        val chosen = arrayOfNulls<Cue>(roles.size)
        fun find(index: Int, first: Int, last: Int): Boolean {
            if (index == roles.size) return true
            for (role in roles[index]) for (cue in byRole[role.ordinal]) {
                if (!public && cue.clause in events && cue.role in acquisition) continue
                if (index > 0) {
                    val anchor = checkNotNull(chosen[0])
                    if (kotlin.math.abs(cue.clause - anchor.clause) > MAX_CLAUSES ||
                        maxOf(last, cue.end) - minOf(first, cue.start) > MAX_WORDS ||
                        (0 until index).any { k -> chosen[k]!!.let { it.start <= cue.end && cue.start <= it.end } }
                    ) continue
                }
                chosen[index] = cue
                if (find(index + 1, if (index == 0) cue.start else minOf(first, cue.start), maxOf(last, cue.end))) return true
            }
            return false
        }
        return find(0, 0, 0)
    }

    private fun add(role: Role, start: Int, end: Int, clause: Int) {
        val list = byRole[role.ordinal]
        if (list.size < MAX_CUES) list.add(Cue(role, start, end, clause))
    }

    companion object {
        private const val MAX_WORDS = 72
        private const val MAX_CLAUSES = 7
        private const val MAX_CUES = 12
        private val boundaries = setOf("\n", ".", "!", "؟", "?", "؛", ";")
        private val monetaryUnits = setOf("ریال", "تومان", "تومن", "هزار", "میلیون", "درصد")
        private val acquisition = setOf(Role.BUY, Role.PROMPT, Role.REPLY, Role.ACCESS, Role.PARTICIPATE)
        private fun stem(word: String): String = when (word) {
            "تومن" -> "تومان"
            "نظرتان", "نظرتون", "نظرت" -> "نظر"
            "تجربهتان", "تجربهتون", "تجربهت" -> "تجربه"
            "هموطنان", "شهروندان", "همشهریان" -> word.dropLast(2)
            "کلاهبرداران" -> "کلاهبردار"
            "مسیولیت", "مسوولیت" -> "مسئولیت"
            "بخونید", "بخون" -> "بخوانید"
            "فیلمها", "فیلمهای" -> "فیلم"
            "رو" -> "را"
            else -> word
        }

        private val vocabulary = buildMap<String, List<Pair<Role, List<String>>>> {
            fun add(role: Role, phrases: String) {
                for (phrase in phrases.split('|')) {
                    val words = phrase.split(' ').map(::stem)
                    val first = words.first()
                    put(first, get(first).orEmpty() + (role to words))
                }
            }
            add(Role.MARKET, "فروش|محصول|کالا|فروشگاه|سفارش|عرضه|پیشفروش|تولیدی|نمایندگی|تجهیزات|خدمات|خدمت|سرویس|تجاری|بازرگانی|عمده|پوشاک|کفش|لوازم|روتین|کلینیک|مطب|کلاس|اشتراک|اقامتگاه|پرواز|هتل|تعمیر|کسب و کار|طراحی سایت|خیاطی")
            add(Role.PRICE, "قیمت|تعرفه|هزینه کمتر|کمترین هزینه|مبلغ خرید|ارزان|پول اضافی|صرفه جویی|نیمبها|به صرفه")
            add(Role.BENEFIT, "رایگان|تخفیف|حراج|پیشنهاد ویژه|کارمزد صفر|هدیه|کشبک|نتیجه بهتر|تضمینی|بدون هزینه|بدون اجرت|قسطی|قیمت مناسب|بدون ضامن|بدون وثیقه|ظرفیت محدود|فقط امروز|فرصت محدود|ماندگار|قطعی|صرفه جویی|خرید اول|انتخاب بهتر|لوازم تازه|کمتر")
            add(Role.PROMPT, "پیام بدهید|پیام دهید|تماس بگیرید|تماس حاصل فرمایید|کلیک کنید|معرفی کنید|امتحان کنید|درخواست کنید|اقدام کنید|ثبت کنید|مشاهده کنید|انتخاب کنید|بگیرید|وارد شوید|در را بزنید|هماهنگ کنید|ثبت سفارش|اطلاعات بیشتر")
            add(Role.BUY, "بخرید|خرید کنید|سفارش بدهید|سفارش دهید|ثبت سفارش|سفارش کنید|برای خرید|برای سفارش|خرید بلیت|رزرو کنید|برای رزرو|رزرو انلاین|ثبتنام کنید|عضو شوید|فعال کنید|تمدید کنید|تهیه کنید|درخواست دهید|ثبت درخواست")
            add(Role.INFO, "برای قیمت|برای اطلاعات|برای مشاوره|برای توضیحات|اطلاعات بیشتر|توضیحات بیشتر|استعلام قیمت|لیست قیمت|برای هماهنگی|قیمت و سفارش|جزییات|جزئیات")
            add(Role.REPLY, "ارسال عدد|عدد|بفرستید|پیامک کنید|ارسال کنید|پیام بدهید|ارسال|تماس|مشاوره")
            add(Role.LAUNCH, "افتتاح|رونمایی|رسید|اغاز شد|شروع شد|عرضه شد|موجود شد|همین امروز|نسخه جدید|طرح جدید|امکان جدید|منتشر شد|اکران|پرطرفدارترین")
            add(Role.COURSE, "اموزش|دوره|مدرک|کنکور|کارگاه|وبینار|کلاس|مدرسه|سمینار|پذیرش|دانشجو|مهارت|جمع بندی|تدریس|سرفصل")
            add(Role.JOB, "استخدام|فرصت شغلی|فرصت کاری|فرصت همکاری|جذب نیرو|اگهی کار|فراخوان|فرصت کار|پروژه|رزومه|حقوق|کاراموز|کار")
            add(Role.MEDIA, "فیلم|سریال|مستند|قسمت|پخش|اکران|مجله|خبر|اخبار|خبرنامه|ویژه برنامه|کنسرت|کلیپ|داستان|تازه ها")
            add(Role.VIEW, "تماشا|تماشا کنید|ببینید|بخوانید|بشنوید|مطالعه کنید|مشاهده فیلم|مشاهده مستند|مشاهده قسمت|مشاهده اخبار")
            add(Role.ACCESS, "مشاهده|برای مشاهده|تماشا|تماشا کنید|ببینید|بخوانید|بشنوید|دانلود|نصب|بگیرید|دریافت کنید|از طریق لینک|لینک زیر|در دسترس|ورود به|دسترسی|بپیوندید|سر بزنید|قابل دریافت")
            add(Role.PRODUCT, "اپلیکیشن|افزونه|وبسایت|سایت|نسخه وب|پنل|سامانه|برنامه|پلتفرم|اندروید|ایفون|وب اپلیکیشن|سرور|هاست|نرم افزار")
            add(Role.FEEDBACK, "نظر|دیدگاه|تجربه|ارزیابی|نظرسنجی|پرسشنامه|بازخورد|رضایت")
            add(Role.PARTICIPATE, "شرکت کنید|بگویید|بگید|بفرمایید|به اشتراک|در میان|به اطلاع|اطلاع دهید|ثبت کنید|پاسخ دهید|ثبت تجربه|اعلام کنید|امتیاز دهید|شرکت در|همراه شوید|رای بدهید|گزارش دهید")
            add(Role.PUBLIC, "هموطن|همشهری|شهروند|هشدار|اطلاعیه|توصیه|به اطلاع عموم|پلیس|فتا|دادگستری|قوه قضاییه|وزارت|روابط عمومی|مرکز بهداشت|جامعه|عمومی|اطلاع رسانی")
            add(Role.RISK, "جعلی|مشکوک|فیشینگ|کلاهبردار|کلاهبرداری|سرقت|بدافزار|تماس ناشناس|شماره شخصی|شماره ناشناس|رمز بانکی|درخواست وجه|هویت نامشخص|اطلاعات بانکی|تقلبی")
            add(Role.CAUTION, "مراقب|خودداری|نکنید|ندهید|نزنید|نخورید|احتیاط|معتبر|رسمی|هرگز|پیشگیری|جلوگیری|بررسی کنید|استفاده کنید|گزارش دهید|هوشیار|سرقت|تا حد امکان")
            add(Role.HEALTH, "سلامت|بهداشت|سلامتی|پزشکی|بیماری|علایم|کودکان|ایمنی|تلفن همراه|امواج|سوزش|درمان|بیمارستان")
            add(Role.LAW, "قانون|جرم|مجازات|ممنوع|تخلف|مسئولیت|قانونی|مقررات|تبصره|کیفری|حقوقی|جریمه|ابلاغ|اسناد رسمی|معاملات|محکوم")
            add(Role.REWARD, "هدیه|امتیاز|جایزه|پاداش|باشگاه مشتری|دعوت|قرعهکشی|تولد|زادروز|وفاداری|اعتبار هدیه")
            add(Role.FINANCE, "اعتبار|وام|تسهیلات|اقساط|قسطی|صندوق|سرمایه گذاری|طلا|بورس|سود|سرمایه|ارز دیجیتال|معامله|بازده|اعتبار خرید")
            add(Role.TELCO, "بسته|اینترنت|رومینگ|سیمکارت|شارژ|شبکه|مکالمه|گیگ|گیگابایت|فیبر|نسل جدید")
            add(Role.COUPON, "کوپن|ووچر|کد تخفیف|کد هدیه|رمز هدیه")
            add(Role.REDEMPTION, "حداقل خرید|خرید اول|برای سفارش|برای خرید|روی سبدخرید|در سبدخرید|پرداخت کنید|در درگاه خرید")
            add(Role.AUTH_PRODUCT, "کد تایید|احراز هویت|رمز یکبارمصرف|رمز یک بار مصرف|کد یکبارمصرف|رمز ورود")
            add(Role.HOSTING, "سرور|هاست|میزبانی|فضای ابری|دامنه")
            add(Role.REFERRAL, "دعوت|معرفی|معرفی دوست|دعوت دوستان|زیرمجموعه|ارجاع")
            add(Role.UPGRADE, "شبکه جدید|نسل جدید|نسل سوم|نسل چهارم|نسل پنجم|قبل از سفر|پیش از سفر|خروج از کشور|برای استفاده")
            add(Role.UPGRADE_ACTION, "ارتقا دهید|ارتقا بدهید|ارتقا کنید|تعویض کنید|تبدیل کنید|فعالسازی رومینگ|فعال بودن")
            add(Role.TOPIC_GUIDE, "اموزش|نکات|توصیه|مقررات|راهنما|هشدار|حقوقی|بهداشتی|پیش از|برای حفظ")
            add(Role.JOB_ENTRY, "بدون سابقه|کاراموزی|ارسال رزومه|برای ارسال|شرایط همکاری|استخدام|فرصت کاری|فرصت کار|فرصت همکاری|متقاضی|فرصت شغلی")
            add(Role.CONDITIONAL, "در صورت|اگر|به شرط|با اولین|به ازای|به شرطی|پس از خرید|با هر خرید|با ثبتنام")
            add(Role.NEGATED, "نشد|نشده|نیست|ناموفق|نخواهد شد|منتفی شد|لغو شد")
            add(Role.EVENT, "فعال شد|تمدید شد|واریز شد|اضافه شد|شارژ شد|تایید شد|پرداخت شد|کسر شد|ثبت شد|ثبت گردید|دریافت شد|تحویل شد|موفق بود")
        }

        private fun frame(reason: ClassificationReason, vararg roles: Set<Role>, public: Boolean = false) =
            Frame(reason, roles.toList(), public = public)

        private val authenticationSale = listOf(setOf(Role.AUTH_PRODUCT), setOf(Role.REPLY, Role.BUY, Role.PROMPT), setOf(Role.INFO, Role.MARKET, Role.BENEFIT))
        private val hostingSale = listOf(setOf(Role.HOSTING), setOf(Role.MARKET), setOf(Role.PRICE, Role.BENEFIT), setOf(Role.INFO, Role.BUY))
        private val referralSale = listOf(setOf(Role.REFERRAL), setOf(Role.REWARD), setOf(Role.CONDITIONAL, Role.MONEY, Role.BENEFIT), setOf(Role.LINK, Role.PARTICIPATE, Role.BUY))

        private val frames = listOf(
            frame(ClassificationReason.PUBLIC_ADVISORY, setOf(Role.PUBLIC), setOf(Role.RISK), setOf(Role.CAUTION), public = true),
            frame(ClassificationReason.PUBLIC_ADVISORY, setOf(Role.PUBLIC), setOf(Role.LAW), setOf(Role.CAUTION, Role.LAW), public = true),
            frame(ClassificationReason.PUBLIC_ADVISORY, setOf(Role.PUBLIC), setOf(Role.HEALTH), setOf(Role.CAUTION), public = true),
            frame(ClassificationReason.PUBLIC_ADVISORY, setOf(Role.TOPIC_GUIDE), setOf(Role.HEALTH, Role.LAW), setOf(Role.CAUTION, Role.LAW), public = true),
            frame(ClassificationReason.SURVEY_INVITATION, setOf(Role.FEEDBACK), setOf(Role.PARTICIPATE), setOf(Role.LINK)),
            frame(ClassificationReason.MEDIA_PROMOTION, setOf(Role.MEDIA), setOf(Role.VIEW), setOf(Role.LINK)),
            frame(ClassificationReason.PRODUCT_ANNOUNCEMENT, setOf(Role.PRODUCT), setOf(Role.ACCESS), setOf(Role.LAUNCH), setOf(Role.LINK)),
            frame(ClassificationReason.REGISTRATION_OFFER, setOf(Role.COURSE, Role.JOB), setOf(Role.BUY, Role.INFO, Role.PROMPT), setOf(Role.BENEFIT, Role.LAUNCH, Role.LINK)),
            frame(ClassificationReason.REGISTRATION_OFFER, setOf(Role.COURSE, Role.JOB), setOf(Role.REPLY), setOf(Role.QUANTITY), setOf(Role.BENEFIT, Role.INFO)),
            frame(ClassificationReason.REGISTRATION_OFFER, setOf(Role.JOB), setOf(Role.JOB_ENTRY), setOf(Role.REPLY, Role.BUY, Role.INFO)),
            frame(ClassificationReason.LOYALTY_REWARD, setOf(Role.REWARD), setOf(Role.ACCESS, Role.PARTICIPATE), setOf(Role.TELCO, Role.BENEFIT), setOf(Role.QUANTITY, Role.LINK)),
            frame(ClassificationReason.LOYALTY_REWARD, setOf(Role.REWARD), setOf(Role.TELCO, Role.BENEFIT), setOf(Role.ACCESS, Role.PARTICIPATE), setOf(Role.PRODUCT)),
            frame(ClassificationReason.PACKAGE_OFFER, setOf(Role.TELCO), setOf(Role.UPGRADE), setOf(Role.UPGRADE_ACTION)),
            frame(ClassificationReason.DISCOUNT, setOf(Role.COUPON), setOf(Role.MONEY), setOf(Role.BENEFIT), setOf(Role.REDEMPTION)),
            Frame(ClassificationReason.SERVICE_SOLICITATION, authenticationSale),
            Frame(ClassificationReason.SERVICE_SOLICITATION, hostingSale),
            Frame(ClassificationReason.LOYALTY_REWARD, referralSale, public = true),
            frame(ClassificationReason.FINANCING_OFFER, setOf(Role.FINANCE), setOf(Role.BENEFIT), setOf(Role.BUY, Role.INFO)),
            frame(ClassificationReason.COMMERCIAL_LISTING, setOf(Role.MARKET), setOf(Role.PRICE, Role.BENEFIT, Role.MONEY), setOf(Role.BUY, Role.INFO, Role.PROMPT)),
            frame(ClassificationReason.COMMERCIAL_LISTING, setOf(Role.MARKET), setOf(Role.BUY), setOf(Role.LINK), setOf(Role.LAUNCH, Role.MARKET)),
            frame(ClassificationReason.COMMERCIAL_LISTING, setOf(Role.PRICE), setOf(Role.INFO), setOf(Role.BUY, Role.PROMPT, Role.REPLY)),
        )
    }
}
