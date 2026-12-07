import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;
import org.persiansms.app.sms.classification.AuthenticationDetector;
import org.persiansms.app.sms.classification.Classification;
import org.persiansms.app.sms.classification.ClassificationReason;
import org.persiansms.app.sms.classification.ClassificationText;
import org.persiansms.app.sms.classification.EssentialDetector;
import org.persiansms.app.sms.classification.EssentialRules;
import org.persiansms.app.sms.classification.OfflineMessageClassifier;
import org.persiansms.app.sms.classification.PromotionDetector;
import org.persiansms.app.sms.classification.ProtectionSignal;

class PalinProtectionReference {
    private static final Pattern NEGATED = phrase("(?:نشد(?:ه(?: است)?)?|نگردید)$");
    private static final Pattern CASE_REFERENCE = phrase(
        "(?:شماره|کد|شناسه) (?:سفارش|پیگیری|رهگیری|تراکنش|پرداخت|پرونده|حساب|مشترک|خط)"
        + " *[:=：]? *[0-9][0-9 -]{2,24}|(?:سفارش|سرویس|اشتراک|عضویت|حساب|بسته)"
        + "(?: (?:قبلی|فعلی|جاری|موجود|فعال|ثبت شده))?(?: (?:شما|تان|تون)|تان|تون)(?![\\p{L}])"
        + "|(?:سفارش|اشتراک|سرویس|بسته) (?:قبلی|فعلی|جاری|موجود|ثبت شده)(?![\\p{L}])"
    );
    private static final Pattern PROSPECT_SERVICE = phrase(
        "(?<![\\p{L}])(?:(?:الان|هنوز|فعلا|تا الان|در حال حاضر) )?(?:(?:هیچ|هر|یک) )?(?:سرویس|اشتراک|عضویت|حساب)(?:ی| ها(?:ی)?ی?)? "
        + "[^.!؟؛;\\n]{0,62}?(?:فعال|تمدید|تایید|ثبت) (?:نشد(?:ه(?: است)?)?|نگردید)$"
    );
    private static final Pattern ADVERTISED_PLAN = phrase(
        "(?:این|همین|ان) (?:پیشنهاد|طرح|کمپین|جشنواره|امتیاز)|(?:پیشنهاد|طرح) (?:فروش|خرید|تخفیف|تشویقی)"
    );
    private static final Pattern GENERIC_ORDER = phrase(
        "(?:روی|برای|ویژه|مختص|مخصوص|شامل|اعمال (?:بر|به)) (?:تمام |همه |هر )?"
        + "(?:سفارش|رزرو)(?: ها(?:ی)?|ها(?:ی)?) [^.!؟؛;\\n]{0,30}?"
        + "(?:ثبت|تایید|ارسال|پرداخت|تکمیل) (?:نشد(?:ه(?: است)?)?|نگردید)(?![\\p{L}])"
    );
    private static final Pattern BENEFIT = phrase(
        "تخفیف|کوپن|حراج|هدیه|رایگان|پیشنهاد (?:ویژه|فروش|خرید|فعال ?سازی|تمدید)|"
        + "(?:نرخ|قیمت)(?: [\\p{L}]{1,18}){0,3} (?:کمتر|ویژه|پایینتر)|"
        + "(?:کم کردن|کاهش|کسر) (?:نرخ|قیمت|مبلغ)|(?:با|همراه) کد(?: خرید)? (?:کمتر|ارزان)|"
        + "ارزان(?:تر| میشه)|discount|coupon|voucher|offer|promo"
    );
    private static final Pattern ACQUISITION = phrase(
        "خرید|بخر(?:ید|ی)?|سفارش|رزرو|تمدید|فعالسازی|فعال ?سازی|پیشنهاد فروش|(?:دریافت|گرفتن) (?:کوپن|کد تخفیف)"
        + "|کد (?:را|رو) (?:پیش از|قبل از|هنگام) پرداخت وارد کن(?:ید)?"
        + "|(?:تخفیف|کوپن)(?: [\\p{L}]{1,18}){0,3} (?:را|رو) (?:بگیر(?:ید)?|فعال کن(?:ید)?)"
        + "|checkout|purchase|order now"
    );
    private static final Pattern PRIVATE_PLACE = phrase(
        "(?:خونه|خانه|منزل)(?: ی)? (?:ما|من|ماست|مون|مامان|بابا)(?![\\p{L}])"
        + "|(?:خونه|خانه|منزل)(?: مون|مون| م)(?![\\p{L}])"
    );
    private static final Pattern PERSONAL_MEETING = phrase(
        "میای|می ای|می ?یای|می ?خوای بیای|میایید|بیای|بیا|می ?ام|می ?رس(?:ی|ید)|تشریف می ?ارید|خبر بده|به من بگو"
    );
    private static final Pattern CASE_FOLLOWUP = phrase(
        "(?:رسیدگی|پیگیری|پاسخ|نتیجه|بررسی|انجام|تکمیل|بسته شدن)(?: به| برای| پس از)? "
        + "(?:همان |این )?(?:درخواست|تیکت|پرونده|دستور کار|سفارش)(?: (?:شماره|کد|شناسه|شما|تان)){0,2}"
        + " *[:=：]? *[0-9]{4,24}(?![0-9])"
    );
    private static final Pattern DATED_CASE = phrase(
        "(?:در|مورخ|تاریخ|روز) *(?:تاریخ *)?[0-9]{1,4}[/.-][0-9]{1,2}(?:[/.-][0-9]{1,4})?(?![0-9])"
    );
    private static final Pattern FEEDBACK = phrase(
        "بازخورد|نظر ?سنجی|رضایت ?سنجی|(?:ثبت|درج|ارسال) (?:نظر|دیدگاه|امتیاز)|"
        + "نظر (?:خود|شما|تان)|ارزیابی (?:کیفیت|خدمات)"
    );
    private static final Pattern INCENTIVE = phrase(
        "(?:جایزه|پاداش|تخفیف|کوپن|قرعه ?کشی|خرید|بخرید|برنده|رایگان|ثبت ?نام|عضویت)"
    );

    record Result(boolean baselineDedicated, boolean baselineFull, boolean proposed, String action,
                  String observed, boolean runtimeError) {}

    private static Pattern phrase(String expression) {
        return Pattern.compile(expression, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static boolean contains(Pattern pattern, String text) {
        return pattern.matcher(text).find();
    }

    private static Result unchanged(boolean dedicated, boolean full, String reason) {
        return new Result(dedicated, full, dedicated || full, "UNCHANGED", reason, false);
    }

    static Result evaluate(String body) {
        try {
            var decision = OfflineMessageClassifier.INSTANCE.classify(body, "");
            if (body.isBlank() || body.length() > 16384) {
                return unchanged(false, false, "EMPTY_OR_BOUNDED");
            }
            var message = new ClassificationText(body);
            var auth = AuthenticationDetector.INSTANCE.detect(message);
            var notice = auth == null ? EssentialDetector.INSTANCE.detect(message) : null;
            boolean dedicated = auth != null && auth.getCode() != null
                || notice != null && notice.getConfirmed() && notice.getSignal() != ProtectionSignal.PERSONAL;
            boolean full = decision.getClassification() == Classification.AUTHENTICATION
                || decision.getProtection().contains(ProtectionSignal.SECURITY)
                || (!decision.getProtection().isEmpty() && EssentialDetector.INSTANCE.isRestorableNotice(message));
            String observed = auth != null ? auth.getReason().name()
                : notice != null ? notice.getReason().name() : "INSUFFICIENT_EVIDENCE";

            if (full || auth != null) {
                return unchanged(dedicated, full, observed);
            }
            if (dedicated) {
                var reason = notice.getReason();
                if (reason == ClassificationReason.ACCOUNT_STATUS || reason == ClassificationReason.ORDER_UPDATE) {
                    var retained = withoutWeakCampaignClauses(message, reason);
                    if (retained != null) {
                        var residual = new ClassificationText(String.join("\n", retained));
                        boolean residualEssential = EssentialDetector.INSTANCE.detect(residual) != null
                            || EssentialDetector.INSTANCE.isRestorableNotice(residual)
                            || AuthenticationDetector.INSTANCE.detect(residual) != null;
                        if (!residualEssential) {
                            String explanation = reason == ClassificationReason.ACCOUNT_STATUS
                                ? "CAMPAIGN_NEGATED_ACCOUNT" : "CAMPAIGN_GENERIC_ORDER";
                            return new Result(true, false, false, explanation, observed, false);
                        }
                    }
                }
                return unchanged(dedicated, full, observed);
            }

            String lines = message.getLines();
            if ((notice == null || notice.getSignal() == ProtectionSignal.PERSONAL)
                    && !message.getHasLink() && contains(PRIVATE_PLACE, lines) && contains(PERSONAL_MEETING, lines)
                    && !contains(BENEFIT, lines) && !PromotionDetector.INSTANCE.detect(message).getArchive()) {
                return new Result(false, false, true, "PERSONAL_VISIT", observed, false);
            }
            if (contains(CASE_FOLLOWUP, lines) && contains(DATED_CASE, lines) && contains(FEEDBACK, lines)
                    && !contains(INCENTIVE, lines)) {
                return new Result(false, false, true, "REFERENCED_SERVICE_FEEDBACK", observed, false);
            }
            return unchanged(dedicated, full, observed);
        } catch (RuntimeException | StackOverflowError e) {
            return new Result(true, true, true, "FAIL_OPEN", "UNAVAILABLE", true);
        }
    }

    private static List<String> withoutWeakCampaignClauses(ClassificationText message, ClassificationReason reason) {
        if (contains(CASE_REFERENCE, message.getLines())) {
            return null;
        }
        var retained = new ArrayList<String>();
        boolean found = false;
        for (String clause : message.getClauses()) {
            boolean weakContext = reason == ClassificationReason.ACCOUNT_STATUS
                ? contains(PROSPECT_SERVICE, clause) && contains(ADVERTISED_PLAN, clause)
                : contains(GENERIC_ORDER, clause);
            if (weakContext && isOnlyNegatedGenericEvidence(clause, reason)) {
                found = true;
            } else {
                retained.add(clause);
            }
        }
        String remainder = String.join("\n", retained);
        return found && contains(BENEFIT, remainder) && contains(ACQUISITION, remainder)
            ? retained : null;
    }

    private static boolean isOnlyNegatedGenericEvidence(String clause, ClassificationReason reason) {
        boolean matched = false;
        for (var rule : EssentialRules.INSTANCE.getNotices()) {
            if (rule.getSignal() == ProtectionSignal.PERSONAL) {
                continue;
            }
            var matches = rule.getConfirmed().findAll(clause, 0).iterator();
            while (matches.hasNext()) {
                if (rule.getReason() != reason || !contains(NEGATED, matches.next().getValue())) {
                    return false;
                }
                matched = true;
            }
        }
        return matched;
    }

    public static void main(String[] args) throws Exception {
        if (OfflineMessageClassifier.class.getField("VERSION").getInt(null) != 58) {
            throw new IllegalStateException("Expected V58");
        }
        var decode = Base64.getDecoder();
        var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.US_ASCII));
        for (String line; (line = input.readLine()) != null;) {
            var body = new String(decode.decode(line), StandardCharsets.UTF_8);
            var result = evaluate(body);
            System.out.printf("%s %s %s %s %s %s%n", result.baselineDedicated(), result.baselineFull(),
                result.proposed(), result.action(), result.observed(), result.runtimeError());
        }
    }
}
