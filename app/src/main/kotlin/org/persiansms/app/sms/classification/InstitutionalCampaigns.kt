package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.PURCHASE
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object InstitutionalCampaigns {
    private val occasion = Cue(phrase(
        """(?:هفته|روز|بزرگداشت|گرامیداشت) (?:فراجا|پلیس|نیروی انتظامی|فرماندهی (?:کل )?انتظامی|""" +
            """نظم و امنیت(?: اجتماعی)?|قانون اساسی|مرزبان(?:ی|ان)|ارتش|معلم|دانشجو|پرستار|کارگر|داوطلب|""" +
            """(?:ملی|جهانی) [\p{L}]{2,20})|نوروز|سال نو|عید(?: فطر| غدیر| قربان)?|یلدا|ماه رمضان""",
    ), 4)
    private val greeting = Cue(phrase(
        """(?:مبارک|گرامی|خجسته) باد|تبریک (?:عرض می ?کنیم|می ?گوییم|به (?:کارکنان|مرزبانان|همکاران|نیروهای))|""" +
            """(?:برای شما|برایتان) (?:ارزوی|ارزومندیم)|برای(?:تان|تون) ارزومندیم|""" +
            """(?:عرض|تقدیم) (?:تبریک|شادباش)|شادی و سلامتی ارزو می ?کنیم""",
    ), 3)
    private val personalRecipient = phrase(
        """(?:مامان|بابا|مادر|پدر|خواهر|برادر|عمو|خاله|دایی|عمه|همسر)(?:م)? (?:جان|عزیزم)|دوست خوبم|عزیز دلم""",
    )
    private val institutionalOccasion = Cue(phrase(
        """(?:هفته|روز|بزرگداشت|گرامیداشت) (?:فراجا|پلیس|نیروی انتظامی|فرماندهی (?:کل )?انتظامی|""" +
            """نظم و امنیت(?: اجتماعی)?|قانون اساسی|مقام پلیس|مرزبانی)|""" +
            """(?:فرماندهی کل انتظامی|پلیس مقتدر)""",
    ), 4)
    private val organization = Cue(phrase(
        """روابط عمومی|از طرف (?:باشگاه|موسسه|دانشگاه|شرکت|فروشگاه)|""" +
            """(?:شرکت|گروه صنعتی|دانشگاه|انجمن|موسسه|فروشگاه|کارگزاری|بانک|کلینیک|رستوران|داروخانه|""" +
            """مجتمع تجاری|نمایندگی|باشگاه مشتریان|مرکز اموزشی) [\p{L}]{2,22}""",
    ), 3)
    private val civicSlogan = Cue(phrase(
        """(?:رافت|مهر) و مهربانی|وفاق ملی|نظم و امنیت اجتماعی|اقتدار و امنیت|خدمت به مردم|همبستگی ملی|""" +
            """به همه (?:کارکنان|مرزبانان|نیروهای انتظامی)|ستون(?: های)? استوار امنیت|مشارکت مردمی|ارامش عمومی""",
    ), 3)
    private val statement = Cue(phrase(
        """بیانات (?:مهم|زنده)|سخنرانی (?:مهم|زنده)|پیام (?:رئیس ?جمهور|رهبر|نامزد انتخاباتی)|""" +
            """(?:بیانیه|مواضع) (?:سیاسی|انتخاباتی|رسمی)|(?:حضور میلیونی|همه با هم) در (?:انتخابات|راهپیمایی|تجمع)""",
    ), 4)
    private val broadcast = Cue(phrase(
        """(?:پخش(?: می ?شود)?|ببینید|بشنوید) از شبکه|از شبکه [\p{L}]{2,14}|پخش زنده|""" +
            """روی انتن|از رسانه ملی|پخش سراسری|اخبار (?:سراسری|انتخابات)""",
    ), 3)
    private val mobilization = Cue(phrase(
        """حضور میلیونی(?: و چشمگیر)? مردم|اتحاد مقدس|همه با هم در (?:راهپیمایی|تجمع)""",
    ), 4)
    private val massFrame = Cue(phrase(
        """در سراسر (?:ایران|کشور)|در (?:تمام|همه) استان(?: های)?|حضور سراسری|علیه تروریسم|مردم سراسر""",
    ), 3)
    private val publicEvent = Cue(phrase(
        """جشن (?:بزرگ|مردمی|میلاد)|به مناسبت (?:میلاد|ولادت)|مراسم (?:بزرگداشت|زیارت|عزاداری)|""" +
            """جشنواره (?:مذهبی|فرهنگی|مردمی|محلی)|مهمانی (?:بزرگ|مردمی)|فراخوان (?:عمومی|مردمی)|""" +
            """(?:جمع ?اوری نذورات|پویش کمک|اطعام|مشارکت در تهیه غذا)""",
    ), 3)
    private val attendance = Cue(phrase(
        """اعلام حضور|دعوت (?:به حضور|به شرکت|عمومی)|حضور (?:یابید|به هم رسانید)|""" +
            """منتظر حضور(?: شما|تون)?|همه دعوتید|از عموم(?: مردم)? دعوت|عدد *[0-9]{1,4} *(?:را|رو)? *""" +
            """(?:ارسال کنید|بفرستید)|مشارکت کنید|کمک کنید|به (?:پویش|جمع ما) بپیوندید""",
    ), 3)
    private val schedule = Cue(phrase(
        """ساعت *[0-9]{1,2}(?::[0-9]{2})?|[0-9]{1,2} *(?:فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|""" +
            """مهر|ابان|اذر|دی|بهمن|اسفند)|[0-9]{1,2} *(?:صبح|ظهر|عصر|شب)|""" +
            """محل(?: برگزاری)? *[:：]|زمان(?: برگزاری)? *[:：]|مکان(?: برگزاری)? *[:：]|""" +
            """در (?:مسجد|حسینیه|مصلی|سالن|میدان|نمایشگاه) [\p{L}]{2,20}|شماره کارت *[:：] *[0-9]{12,19}""",
    ), 2)
    private val event = Cue(phrase(
        """(?:جشنواره|المپیک|نمایشگاه) (?:فناوری|نواوری|استارتاپی)|اینوتکس|(?:ریسرچ|استارت ?اپ) پیچ|""" +
            """رویداد (?:سرمایه گذاری|استارتاپی|فناوری|کارافرینی)|تجاری ?سازی فناوری|""" +
            """(?:وبینار|کارگاه|همایش) (?:تخصصی|اموزشی|رایگان)|رویداد (?:اموزشی|دانش ?بنیان)""",
    ), 3)
    private val eventInvitation = Cue(phrase(
        """مخاطب (?:جشنواره|رویداد)(?: [\p{L}]{2,18}){0,3} باشید|دعوت به (?:حضور|شرکت)|ثبتنام (?:کنید|اغاز شد|برای حضور)|""" +
            """جزئیات (?:و ثبتنام|رویداد)|مشاهده (?:برنامه|جزییات)|برای (?:حضور|شرکت|ثبتنام)|""" +
            """به (?:رویداد|جشنواره) بپیوندید|بلیت(?: را)? (?:بگیرید|تهیه کنید)|""" +
            """پخش زنده|دنبال کنید|(?:ببینید|مشاهده) *[:：]""",
    ), 3)
    private val openCall = Cue(phrase(
        """فراخوان (?:ارسال|دریافت|پذیرش) (?:طرح|ایده|اثر|مقاله)|""" +
            """(?:مهلت|فرصت) ارسال (?:طرح|ایده|اثر|مقاله)|ثبتنام (?:عمومی|ازاد)|""" +
            """open call for (?:proposals|submissions)|call for (?:papers|entries)""",
    ), 2)

    private val advisoryOffice = Cue(phrase(
        """(?:معاونت|اداره|روابط عمومی)(?: [\p{L}]{1,14}){0,8} (?:دادگستری|فراجا|پلیس|شهرداری|وزارت بهداشت|قوه قضاییه)""",
    ), 3)
    private val advisorySignoff = Cue(Regex(
        """(?m)^ *(?:معاونت|اداره(?: کل)?|مرکز|روابط عمومی)[^\n.!؟؛]{0,96}""" +
            """(?:پیشگیری از وقوع جرم|دادگستری|قوه قضاییه|پلیس فتا|فراجا)[^\n.!؟؛]{0,48} *$""",
    ), 3)
    private val publicSafetyTopic = Cue(phrase(
        """کلاهبرداری|سرقت|جعل|خرید اینترنتی|امنیت معامله|ثبت رسمی (?:معاملات|املاک)|معاملات (?:اموال )?غیر ?منقول|""" +
            """چک (?:صیادی|بانکی)|اطلاعات (?:شخصی|بانکی)|نکات ایمنی|کمک به (?:پیشگیری|کاهش جرم)""",
    ), 2)
    private val generalAdvice = Cue(phrase(
        """همشهریان(?: گرامی)?|توصیه(?: های)? (?:ایمنی|امنیتی|عمومی)|برای (?:پیشگیری|جلوگیری|اطمینان|کسب اطلاعات)|""" +
            """از طریق (?:سامانه|سایت|نشانی) رسمی|پیش از (?:خرید|فروش|امضای|انجام)|اطلاعات بیشتر|""" +
            """خودداری کنید|دقت کنید|اطمینان (?:حاصل کنید|یابید)|تایید کنید|تنظیم (?:سند|قرارداد)""",
    ), 2)
    private val advisorySubject = Cue(phrase(
        """پیشگیری از (?:سرقت|وقوع جرم)|پیش از (?:هرگونه )?(?:انجام )?خدمت زیبایی|""" +
            """مجوز (?:مرکز|کلینیک)|صلاحیت پزشک""",
    ), 2)
    private val advisoryInstruction = Cue(phrase(
        """اطمینان حاصل (?:کنید|کرده)|پارک کنید|قفل شدن (?:کامل )?(?:درها|درب ?ها)|مطمیین شوید|""" +
            """سامانه صدور پروانه|در محل(?: های)? روشن""",
    ), 2)
    private val judiciarySubject = Cue(phrase(
        """ارجاع(?: ضابطه ?مند)? پرونده|پرونده(?: های)? کارشناسی|ارجاع پرونده به کارشناس(?:ان)?|""" +
            """(?:تودیع|تامین)(?: و تامین)?(?: هوشمند| برخط)? وثیقه|وثایق و کفالت|فرایند(?:های)? قضایی|""" +
            """نظام قضایی|خدمت(?: های)? قضایی|ثبت رسمی (?:معاملات|املاک)|معاملات (?:اموال )?غیر ?منقول""",
    ), 3)
    private val publicImplementation = Cue(phrase(
        """هوشمند ?سازی|هوشمند|تامین برخط|به صورت برخط|وضعیت برخط|هوش مصنوعی|""" +
            """اجرای (?:این |طرح )?قانون|اجرای طرح ملی|با (?:استفاده|بهره ?گیری) از ظرفیت|""" +
            """توسعه (?:سامانه|سرویس|زیرساخت)|اموزش (?:همگانی|عمومی)|رسیدگی (?:غیرحضوری|الکترونیکی)|""" +
            """دادرسی (?:الکترونیکی|برخط)|اطلاع رسانی (?:عمومی|همگانی)""",
    ), 2)
    private val publicBenefit = Cue(phrase(
        """ارتقای شفافیت|تقویت اعتماد عمومی|کاهش (?:نیاز به )?مراجعات|تسهیل (?:فرایند(?:های)? قضایی|دادرسی|دسترسی)|""" +
            """تسریع در فرایند ازادی|حذف مداخلات سلیقه ?ای|معیارهای عادلانه|شفافیت مالکیت|صیانت از حقوق|""" +
            """افزایش امنیت معاملات|دسترسی (?:اسان|سریع) ?تر مردم|کاهش زمینه(?: های)? (?:جعل|کلاهبرداری)|""" +
            """افزایش (?:اگاهی|شفافیت|دقت)|کاهش (?:هزینه|اختلاف|خطا)|ارتقای (?:کیفیت|سرعت)|""" +
            """پیشگیری از (?:بروز|وقوع) (?:اختلاف|جرم|تخلف)""",
    ), 2)
    private val publicPortal = Cue(phrase(
        """سامانه (?:رسمی|ملی) (?:کالا ?برگ|یارانه|خدمت(?: دولتی)?|پیگیری درخواست)|درگاه یکپارچه خدمت""",
    ), 3)
    private val publicMenu = Cue(phrase(
        """ثبت اعتراض (?:حذف|یا)|درخواست افزایش|مانده اعتبار(?=[،, ]{1,5}سابقه خرید)|سابقه خرید|اطلاعیه(?: های)? جدید""",
    ), 2)
    private val portalInvitation = Cue(phrase(
        """پیگیری کنید|در لینک زیر|در (?:برنامه|اپلیکیشن) (?:پیگیری|مشاهده) کنید|برای پیگیری مراجعه کنید""",
    ), 2)
    private val devotionalSubject = Cue(phrase(
        """شهادت (?:حضرت|امام)|حرم (?:حضرت|امام)|شهید گمنام|صحن مجازی حرم|""" +
            """ختم (?:مشترک )?قران|نذورات مردمی|نذورات (?:ایام )?اربعین|زندگی با ایه(?: ?ها)?|ایام اربعین""",
    ), 4)
    private val devotionalProgram = Cue(phrase(
        """مراسم(?: عزاداری)?|عزاداری|وداع با|ویژه برنامه|مداحی|زیارت|صحن مجازی|پویش ملی|""" +
            """جمع ?اوری نذورات|انتخاب سهم|مهمان [\p{L}]{2,18}|دعوتید به|در کانال""",
    ), 2)
    private val devotionalAccess = Cue(phrase(
        """با ارسال عدد *[0-9]{1,4} *به *[0-9]{4,8}|مراجعه به کانال|مشاهده برنامه|در کانال|""" +
            """اطلاعات بیشتر|از طریق لینک زیر اقدام (?:کنید|فرمایید|نمایید)|جایزه(?: های)? نفیس""",
    ), 3)
    private val devotionalVenue = Cue(phrase(
        """(?:میدان|مسجد|مصلی|حسینیه) [\p{L}]{2,22}""",
    ), 2)
    private val religiousText = Cue(phrase("""ایه(?: های)? (?:قران|وحی)|ایات (?:قران|وحی)|قران کریم|تلاوت قران"""), 3)
    private val publicDraw = Cue(phrase("""پویش ملی|پویش سراسری|مسابقه مردمی"""), 2)
    private val offeredPrize = Cue(phrase("""جایزه(?: های)? نفیس|کمک هزینه (?:حج|عمره|زیارت)|قرعهکشی جوایز"""), 2)
    private val commemoration = Cue(phrase(
        """تدفین|تشییع(?: پیکر)?|مراسم (?:گرامیداشت|بزرگداشت|سالگرد)|چهلمین روز|یادبود شهدا""",
    ), 3)
    private val publicSponsor = Cue(phrase(
        """رهبر(?: ?معظم)? انقلاب|از طرف (?:ستاد|بنیاد|سازمان)|از سوی (?:ستاد|بنیاد|سازمان)|""" +
            """شهید(?:ان)? (?:ایران|گمنام|وطن)|فراخوان عمومی|حضور مردم""",
    ), 2)
    private val publicMemorial = Cue(phrase(
        """(?:شهدای|شهیدان|شهید) [\p{L}]{2,18}|(?:سراسری|ملی|مردمی|نیروهای مسلح|همه دعوتید)|""" +
            """میدان اصلی|نماز جمعه|(?:ستاد|شورای) برگزاری|از عموم(?: مردم)?""",
    ), 2)
    private val devotionalPractice = Cue(phrase(
        """نماز شب اول قبر|نماز وحشت|صدق(?:ه|ات) و نماز|اعمال (?:شب|روز|مستحبی)|اداب (?:تدفین|زیارت)""",
    ), 2)
    private val devotionalGuide = Cue(phrase(
        """برای کسب اطلاعات|نحوه انجام اعمال|از طریق نشانی زیر اقدام|جزئیات (?:برنامه|مراسم)""",
    ), 2)
    private val publicDonation = Cue(phrase(
        """واریز نذورات|جمع ?اوری نذورات|پویش قربانی|هر قربانی|اهدای کمک مردمی|نذر مردم|نذورات مردمی""",
    ), 4)
    private val donationAction = Cue(phrase(
        """با امکان پرداخت|پرداخت هر (?:مبلغ|مقدار)|در لینک زیر|برای (?:مشارکت|اهدای نذورات)|""" +
            """واریز نذورات(?= +در)|تعداد (?:را|رو) .{0,30}ارسال کنید""",
    ), 3)
    private val audienceSubmission = Cue(phrase(
        """(?:خاطرات|سوژه(?: های)?|داستان|تجربه) [^.!؟؛;\n]{0,62} (?:بفرستید|ارسال کنید)|""" +
            """برای ما (?:بفرستید|ارسال کنید)|ارسال (?:داستان|خاطرات|سوژه)""",
    ), 3)
    private val televisedProgram = Cue(phrase(
        """شبکه (?:یک|دو|سه|چهار|پنج|مستند|سیما)|سریال|برنامه تلویزیونی|صدا و سیما""",
    ), 2)
    private val replayProgram = Cue(phrase("""تماشا(?:ی)?|مشاهده قسمت|برنامه پخش|ساعت *[0-9]{1,2}:[0-9]{2}"""), 2)
    private val publicCampaign = Cue(phrase(
        """پویش|فراخوان عمومی|همدلی (?=مردم|سراسری)|بازسازی مدارس|ختم دسته ?جمعی|زیارت جمعی""",
    ), 3)
    private val communityPurpose = Cue(phrase(
        """همدلی|کار (?:خیر|داوطلبانه)|بازسازی مدارس|مدارس اسیب ?دیده|کمک به (?:نیازمندان|اسیب دیدگان)|""" +
            """ختم (?:قران|دعا|ذکر)|ذکر|دعای جمعی|حمایت (?:مردمی|جمعی)|از داوطلبان|حمایت از کودکان""",
    ), 2)
    private val participationRoute = Cue(phrase(
        """(?:مشارکت|ثبتنام|کمک|عضویت در پویش) *(?=[:：]|از طریق)|برای (?:مشارکت|حضور|شرکت)|""" +
            """(?:کانال|ادرس) پویش|برای ما (?:بفرستید|ارسال کنید)|(?:با|از طریق) شمارهگیری|""" +
            """مصرف امتیاز باشگاه|امکان پرداخت نقدی""",
    ), 2)
    private val publicContribution = Cue(phrase(
        """اهدای امتیاز|اهدای کمک|(?:بخشیدن|مصرف|استفاده از) امتیاز(?:ات)?(?: باشگاه)?|""" +
            """امتیاز(?:ات)? (?:باشگاه|خود)(?:تان)?|مشارکت نقدی""",
    ), 2)
    private val givingAppeal = Cue(phrase(
        """(?m:^ *مشارکت در (?:پویش|طرح))|در (?:پویش|طرح) [^.!؟؛;\n]{1,32} مشارکت(?= (?:کنید|نمایید))|""" +
            """برای کمک به|طرح (?:خیریه|همیاری|مردمی|حمایت)|اهدای (?:کمک|نذورات)""",
    ), 3)
    private val campaignEntry = Cue(phrase(
        """مشارکت (?:کنید|نمایید|فرمایید)|(?:به|برای) (?:بخش|صفحه|کانال) (?:باشگاه|طرح|پویش)|""" +
            """مراجعه (?:کنید|نمایید|فرمایید|به)|برای (?:ثبتنام|مشارکت|اهدا)|ارسال (?:کد|عدد) *[0-9]{1,5}""",
    ), 2)
    private val awarenessTopic = Cue(phrase(
        """(?:نکات|توصیه) (?:حقوقی|پیشگیرانه|عمومی)|(?:اطلاع|اگاهی) از (?:قانون|حقوق شهروندی|حقوق مصرف کننده)|""" +
            """اموزش (?:حقوقی|همگانی)|مصرف (?:بهینه|مسوولانه)|(?:طرح|پویش) صرفه ?جویی""",
    ), 3)
    private val awarenessMaterial = Cue(phrase(
        """(?:دنبال|مشاهده) کنید|دریافت (?:راهنما|محتوای اموزشی)|(?:کانال|بستر) (?:اطلاع رسانی|اموزشی)|""" +
            """راهنمای (?:مردمی|عمومی|شهروندان)|توصیه به (?:همشهریان|شهروندان|مصرف کنندگان)""",
    ), 2)
    private val economicAwareness = Cue(phrase(
        """امنیت اقتصادی (?:کشور|جامعه|بازار|شهروندان)|پلیس امنیت اقتصادی|ستاد مبارزه با قاچاق""",
    ), 3)
    private val economicAppeal = Cue(phrase(
        """احتکار|قاچاق (?:کالا|ارز)|گران ?فروشی|تخلفات اقتصادی|اخلال در بازار|""" +
            """همکاری (?:مردمی|شهروندان|شما)|مشارکت مردمی|(?:اخبار و اطلاعات|اطلاعات و اخبار)""",
    ), 2)
    private val economicTipLine = Cue(phrase(
        """(?:شماره(?: تلفن| تماس)?|سامانه (?:تلفنی|پیامکی)) *[:：]? *[0-9]{3,8}|""" +
            """از طریق (?:شماره|سامانه)|(?:تماس|ارتباط) با (?:پلیس|سامانه)|اطلاع (?:بدهید|دهید)""",
    ), 2)

    fun match(evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(advisoryInstruction, advisoryOffice, advisorySubject) ||
            evidence.matches(generalAdvice, publicSafetyTopic, advisorySignoff) ||
            evidence.matches(publicImplementation, judiciarySubject, publicBenefit) ||
            evidence.matches(awarenessTopic, awarenessMaterial, advisorySignoff) ||
            evidence.matches(awarenessTopic, awarenessMaterial, organization, WEB) ||
            evidence.matches(economicAwareness, economicAppeal, economicTipLine) ||
            evidence.matches(publicPortal, publicMenu, portalInvitation, WEB) ->
            ContextualPromotions.Match(ClassificationReason.TOPIC_BROADCAST, ClassificationReason.BRAND_OUTREACH)
        !personalRecipient.containsMatchIn(evidence.text) && evidence.matches(devotionalSubject, devotionalProgram, devotionalVenue) ||
            evidence.matches(devotionalSubject, devotionalAccess, route = WEB) ||
            evidence.matches(religiousText, publicDraw, offeredPrize, WEB) ||
            evidence.matches(commemoration, publicSponsor, devotionalVenue) ||
            !personalRecipient.containsMatchIn(evidence.text) &&
                evidence.matches(commemoration, publicMemorial, schedule) ||
            evidence.matches(devotionalPractice, commemoration, devotionalGuide, WEB) ||
            evidence.matches(publicDonation, donationAction, route = WEB) ||
            evidence.matches(publicCampaign, communityPurpose, participationRoute, PURCHASE) ||
            evidence.matches(givingAppeal, campaignEntry, publicContribution, PURCHASE) ||
            evidence.matches(publicCampaign, participationRoute, publicSponsor, PURCHASE) ||
            evidence.matches(audienceSubmission, televisedProgram, replayProgram, WEB) ->
            ContextualPromotions.Match(ClassificationReason.TOPIC_BROADCAST, ClassificationReason.EVENT_INVITATION)
        evidence.matches(occasion, greeting, organization) ||
            (!personalRecipient.containsMatchIn(evidence.text) &&
                (evidence.matches(institutionalOccasion, greeting) || evidence.matches(institutionalOccasion, civicSlogan))) ->
            ContextualPromotions.Match(ClassificationReason.TOPIC_BROADCAST, ClassificationReason.BRAND_OUTREACH)
        evidence.matches(statement, broadcast, schedule) || evidence.matches(mobilization, massFrame) ||
            evidence.matches(publicEvent, attendance, schedule) ||
            evidence.matches(publicEvent, attendance, organization, WEB) ->
            ContextualPromotions.Match(ClassificationReason.TOPIC_BROADCAST, ClassificationReason.EVENT_INVITATION)
        evidence.matches(event, eventInvitation, schedule) || evidence.matches(event, eventInvitation, organization, WEB) ||
            evidence.matches(event, eventInvitation, openCall) ->
            ContextualPromotions.Match(ClassificationReason.EVENT_INVITATION, ClassificationReason.BRAND_OUTREACH)
        else -> null
    }
}
