package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object TopicBroadcasts {
    private const val eventHonorific = """(?: [\p{L}]{2,18}){0,3}"""
    private const val programGap = """[^.!؟؛;\n]{0,54}?"""
    private val religious = phrase(
        """غدیر(?: خم)?|اربعین(?:ی|ی ?ها)?|عاشورا(?:ی حسینی)?|تاسوعا|محرم|نیمه شعبان|""" +
            """مبعث(?: پیامبر)?|میلاد (?:نبی|پیامبر|امام)|ولادت (?:امام|حضرت)|رحلت (?:پیامبر|امام)|""" +
            """دعای (?:توسل|کمیل|ندبه|عرفه|جوشن کبیر)|زیارت (?:عاشورا|اربعین)|هی[ای](?:ت|ات)(?: ?های)? مذهبی|""" +
            """حرم مطهر|حرم (?:امام|علی بن موسی الرضا)|امام (?:خمینی|راحل|شهید)|قران(?:ی)?|موکب(?: ?ها(?:ی)?)?""",
    )
    private val religiousProgram = phrase(
        """مراسم|جشن(?: بزرگ)?|عید(?: سعید)?|سوگواری|عزاداری|محفل|هیئت|راهپیمایی|پیاده ?روی|""" +
            """مهم(?:ا|و)نی(?: ?های)?|برگزاری|در حال برگزاری|گرامی ?داشت|بزرگداشت|سالگرد|تلاوت|قرایت|توسل|""" +
            """حافظ جز|اطعام|اعلام حضور|اعزام کاروان|برپایی|ثواب|التماس دعا|مراسم تشییع|موکب|میزبانی|مهمان""",
    )
    private val religiousGreeting = phrase(
        """(?:عید(?: سعید)? (?:غدیر(?: خم)?|قربان|فطر)|نیمه شعبان|میلاد (?:امام|پیامبر|نبی)$eventHonorific)""" +
            """(?: بر شما)? (?:مبارک|خجسته)(?: باد)?|""" +
            """(?:اربعین(?: حسینی)?|تاسوعا|عاشورا|رحلت (?:امام|پیامبر)$eventHonorific)$eventHonorific (?:را )?تسلیت""",
    )
    private val election = phrase(
        """انتخابات|انتخاباتی|رای ?گیری|رای دادن|رای بده(?:ید)?|رای به|داوطلبان انتخابات|ستاد انتخابات""",
    )
    private val electionContext = phrase(
        """نامزد(?: ?ها(?:ی)?)?|داوطلب(?:ان)?|رای|مشارکت|حضور|ستاد|شعبه اخذ رای|ثبت ?نام|تبلیغات|""" +
            """شورای(?: ?های)? اسلامی|مجلس|ریاست جمهوری|تعرفه رای|حماسه حضور""",
    )
    private val politicalVoice = phrase(
        """رهبر(?: معظم| شهید)? انقلاب|مقام معظم رهبری|رییس جمهور|رئیس جمهور|وزارت کشور|دولت جمهوری اسلامی""",
    )
    private val politicalContext = phrase(
        """جمهوری اسلامی|انقلاب اسلامی|تجدید بیعت|بیعت|ملت ایران|سیاست خارجی|مقاوم ?سازی اقتصادی|""" +
            """ستاد انتخاباتی|حمایت از دولت|بسته اقتصادی|سخنرانی|پیام راهبردی|محکوم کن(?:ید)?""",
    )
    private val armedTopic = phrase(
        """جنگ(?: تحمیلی)?|میدان نبرد|دشمن(?: متجاوز)?|نیروهای مسلح|وزارت (?:اطلاعات|دفاع)|حفاظت اطلاعات|""" +
            """جبهه مقاومت|تجاوز نظامی|حمله (?:نظامی|موشکی)|سلاح(?: ?های)? (?:گرم|سرد)|اسلحه|مناطق عملیاتی|""" +
            """رزمایش(?: نظامی)?|شهید ایران|تشییع (?:شهدا|پیکر(?: ?های)?(?: مطهر)?)|""" +
            """(?:امریکا|ایالات متحده|اسراییل|اسرائیل|اسراییلی|صهیونیستی)""",
    )
    private val armedContext = phrase(
        """نیروهای مسلح|حمله به (?:بیمارستان|مدرسه|کشور)|دفاع از (?:کشور|میهن|وطن)|دشمن(?:ان)?|""" +
            """قرارگاه|رزمندگان|شهدا|سربازان|بسیج|مقاومت|شهادت|شهدای|حمله|پویش|ارتش|سپاه|یادمان|""" +
            """رزمایش|ستاد خبری|موشک|بمباران|جبهه|پیام راهبردی|مراسم تشییع|دفاع مقدس|بدرقه|مسیر اصلی|خرید و فروش (?:سلاح|اسلحه)""",
    )
    private val campaign = phrase("""جان ?فدا(?:ی|یان)?|راهیان ?نور|اردوی راهیان|راهیان پیشرفت""")
    private val campaignContext = phrase(
        """ایران|دفاع|اردو(?:ی)?|ثبت ?نام|پویش|برادران|خواهران|داوطلب(?:ان)?|مشارکت|نیروهای مسلح|میلیونی|برگشت""",
    )
    private val emergency = phrase(
        """(?:هشدار فوری|اخطار فوری|وضعیت اضطراری)[^.!؟؛;\n]{0,80}(?:تخلیه (?:کنید|فوری)|پناه بگیرید)|""" +
            """(?:منطقه|ساختمان|محل) (?:را|رو) (?:فورا|هم ?اکنون) تخلیه کنید|از منطقه حادثه فاصله بگیرید|""" +
            """(?:هشدار|اخطار) (?:سیل|سیلاب|زلزله|رانش زمین|نشت گاز)[^.!؟؛;\n]{0,80}(?:تخلیه|از تردد خودداری|پناه بگیرید)|""" +
            """(?:emergency alert|evacuation order)[^.!?;\n]{0,72}(?:evacuate|shelter in place)""",
    )
    private val publicSubject = phrase(
        """راهپیمایی (?:روز قدس|[0-9]{1,2} بهمن)|روز (?:جهانی )?قدس|دهه (?:فجر|کرامت|محرم|ولایت)|""" +
            """فاطمیه|شب(?: ?های)? قدر|لیالی قدر|عید(?: سعید)? (?:فطر|قربان)|تعزیه|روضه ?خوانی|زیارت کربلا|""" +
            """اعزام زایر|کاروان زیارتی|عتبات(?: مقدسه)?|سامانه سماح|مسجد جمکران|مهدویت|""" +
            """جشن ظهور|حفظ قران|محفل قرانی|جهاد تبیین|دفاع مقدس|هفته بسیج|یادواره شهدا|شهدای خدمت|""" +
            """پایگاه بسیج|ستاد خبری حفاظت اطلاعات|سپاه پاسداران|مقاومت اسلامی|سفیران مقاومت|""" +
            """گرامیداشت شهدا|شهدای گمنام|حفاظت اطلاعات|شورای نگهبان|مجلس خبرگان رهبری|""" +
            """ستاد انتخاباتی|نامزد انتخاباتی|کاندیدا(?: ?های)?|تبلیغات انتخاباتی|اخذ رای|""" +
            """ولایت فقیه|امام خامنه ای|امام خمینی|شورای هماهنگی تبلیغات اسلامی|سازمان تبلیغات اسلامی""",
    )
    private val publicFrame = phrase(
        """دعوت (?:عمومی|به حضور|به شرکت)|فراخوان(?: عمومی| مردمی)?|با حضور پرشور|شرکت در مراسم|""" +
            """(?:جهت|برای) (?:مشارکت|حضور|شرکت|اعزام)|اعلام حضور|ثبت ?نام|عضو کانال|""" +
            """(?:برگزاری|برپایی) (?:مراسم|مراسمی|مراسم های|گردهمایی|یادواره|جشن|مجلس|نشست|راهپیمایی|محفل)|""" +
            """(?:پخش زنده|از شبکه|مسیر اصلی|زمان حرکت)|(?:برگزار|پخش|اعزام) (?:می ?شود|می ?گردد|خواهد شد)|""" +
            """(?:اسامی|لیست|فهرست) (?:نامزدها|نامزد ?های|کاندیدا ?ها|داوطلبان|شعب(?:ه)? اخذ رای)|""" +
            """شعبه اخذ رای|تبلیغات (?:رسمی|مردمی)|تجدید بیعت|ستاد خبری|موارد مشکوک را گزارش""",
    )
    private val publicDistribution = phrase(
        """روابط عمومی|اطلاعیه (?:عمومی|رسمی)|از سوی (?:ستاد|سازمان|کمیته|شورای)|""" +
            """از عموم(?: مردم)? دعوت|حضور (?:یابید|به هم رسانید)|همه دعوتید|فراخوان (?:عمومی|مردمی)|""" +
            """محل برگزاری|زمان برگزاری|پخش زنده|پخش سراسری|از شبکه [\p{L}]{2,18}|""" +
            """در سراسر (?:ایران|کشور)|حضور سراسری|خطاب به عموم""",
    )
    private val devotionalMedia = phrase(
        """محتوا(?:ی| های)? ویژه (?:اربعین|محرم|غدیر)|(?:عزاداری|هی[ای](?:ت|ات)(?: ?ها(?:ی)?)?)$programGap (?:در|از)\s{1,4}روبیکا""",
    )
    private val devotionalAccess = phrase("""دسترسی به محتوا|قابلیت(?: ?های)? رایگان|کسب اطلاعات بیشتر|پخش زنده""")

    fun isEmergency(text: String): Boolean = emergency.containsMatchIn(text)

    fun isStandaloneGreeting(clauses: List<String>): Boolean = clauses.singleOrNull()?.let(religiousGreeting::matches) == true

    fun matches(message: ClassificationText): Boolean {
        val text = message.marketingText
        if (isEmergency(text)) return false
        return hasPublicContext(text, campaign, campaignContext) ||
            hasPublicContext(text, religious, religiousProgram) ||
            hasPublicContext(text, religiousGreeting) ||
            hasPublicContext(text, election, electionContext) ||
            hasPublicContext(text, politicalVoice, politicalContext) ||
            hasPublicContext(text, armedTopic, armedContext) ||
            (ClassificationText.LINK in text && devotionalMedia.containsMatchIn(text) && devotionalAccess.containsMatchIn(text)) ||
            vocabularyBroadcast(message)
    }

    private fun hasPublicContext(text: String, topic: Regex, context: Regex? = null): Boolean {
        val subject = topic.find(text) ?: return false
        val frame = publicDistribution.findAll(text).take(PromotionRules.MATCH_LIMIT)
            .firstOrNull { !it.overlaps(subject) } ?: return false
        return context == null || context.findAll(text).take(PromotionRules.MATCH_LIMIT).any {
            !it.overlaps(subject) && !it.overlaps(frame)
        }
    }

    private fun vocabularyBroadcast(message: ClassificationText): Boolean {
        val text = message.marketingText
        val subject = publicSubject.find(text) ?: religious.find(text) ?: election.find(text)
            ?: politicalVoice.find(text) ?: armedTopic.find(text) ?: campaign.find(text) ?: return false
        val frame = publicFrame.findAll(text).firstOrNull { !it.overlaps(subject) } ?: return false
        return ContextualVocabulary.publicTopics.hasMatchOutside(message.contextTokens, subject.range, frame.range)
    }
}
