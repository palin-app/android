package org.persiansms.app.sms.classification

import org.persiansms.app.text.PersianSearch

internal object AuthenticationDetector {
    private val transferHeading = ClassificationRules.phrase("""انتقال(?: وجه)? به|کارت به کارت به""")
    private val transferPassword = Regex("""(?m)^ *رمز *[:=：] *([0-9]{4,8}) *$""")
    private val transferCodeRequest = ClassificationRules.phrase(
        """(?:برای|جهت) (?:تایید )?(?:انتقال وجه|انتقال مبلغ|تراکنش بانکی)[ ،,:]{1,6}(?:این )?کد *[:=：]? *[0-9]{4,8}""",
    )
    private val transferDestination = Regex(
        """(?m)^ *(?:شماره )?(?:شبای?|کارت|حساب) مقصد *[:=：] *(?:ir *)?[0-9][0-9 -]{7,30} *$""",
    )
    private val transferValidity = Regex(
        """(?m)^ *(?:مدت (?:زمان )?اعتبار|مهلت تایید|زمان اعتبار) (?:کد|تراکنش|درخواست) *[:=：] *[0-9]{1,3} *(?:ثانیه|دقیقه) *$""",
    )
    private val paymentPasswordDescription = ClassificationRules.phrase(
        """(?:بدون(?: نیاز به)?(?: وارد ?کردن)?|دسترسی(?: (?:اسان|امن|مستقیم))? به) رمز (?:دوم(?: پویا)?|پویا)""",
    )
    private val authenticationProduct = ClassificationRules.phrase(
        """(?:سرویس|پنل|سامانه|راهکار|خدمات|خط) (?:پیامکی )?(?:ارسال|تولید) (?:کد|رمز) (?:یک ?بار ?مصرف|تایید)|""" +
            """(?:ارسال|تولید) (?:خودکار )?(?:کد|رمز) (?:یک ?بار ?مصرف|تایید)""" +
            """(?: (?:پیامکی|ورود))?(?: (?:برای|به) (?:کاربران|مشتریان|کسب و کار))?""",
    )
    private val voucherUse = ClassificationRules.phrase(
        """(?:برای|جهت) (?:(?:استفاده از|دریافت|اعمال) )?(?:تخفیف|هدیه|پیشنهاد|اعتبار خرید)|""" +
            """(?:را|رو) (?:هنگام|موقع|زمان) خرید (?:وارد|استفاده) کنید|""" +
            """(?:کد|رمز)(?: زیر| بالا| زیر را| بالا را)? (?:در|برای|هنگام) (?:خرید|سفارش|سبد خرید)|""" +
            """(?:کد|رمز) (?:را|رو) (?:موقع|هنگام|زمان) خرید (?:وارد|استفاده)""",
    )

    fun codeForCopy(body: String): String? {
        val code = detectedCode(body) ?: return null
        return originalCode(body, code)?.value ?: code
    }

    fun codeRangeForCopy(body: String): IntRange? {
        if (body.length > ClassificationText.MAX_LENGTH || !ClassificationRules.originalDigits.containsMatchIn(body)) return null
        val code = detectedCode(body) ?: return null
        return originalCode(body, code)?.range
    }

    private fun detectedCode(body: String): String? =
        if (body.length > ClassificationText.MAX_LENGTH) null else detect(ClassificationText(body))?.code

    private fun originalCode(body: String, code: String): MatchResult? =
        ClassificationRules.originalDigits.findAll(body)
            .firstOrNull { PersianSearch.normalize(it.value) == code }

    fun detect(message: ClassificationText): Match? {
        val rules = ClassificationRules
        if (rules.code.matches(message.lines.trim())) {
            return Match(ClassificationReason.STANDALONE_NUMBER)
        }

        val text = message.lines
        if (transferHeading.containsMatchIn(text) &&
            text.lineSequence().any { EssentialRules.receiptAmount.matches(it.trim()) } &&
            text.lineSequence().any { EssentialRules.receiptTime.matches(it.trim()) }
        ) {
            val passwords = transferPassword.findAll(text).take(2).toList()
            if (passwords.isNotEmpty()) {
                return passwords.singleOrNull()?.let { Match(ClassificationReason.AUTHENTICATION_CONTEXT, it.groupValues[1]) }
                    ?: unresolved(true)
            }
        }
        val explicitLabels = rules.explicitAuthentication.findAll(text).filterNot {
            rules.activationCode.matches(it.value) && rules.dialingInstructions.matchAt(text, it.range.last + 1) != null
        }.toList()
        val rawGenericLabels = (rules.genericAuthentication.findAll(text) + rules.codeLabel.findAll(text)).toList()
        val transferRequest by lazy(LazyThreadSafetyMode.NONE) {
            transferCodeRequest.containsMatchIn(text) && transferDestination.containsMatchIn(text) &&
                transferValidity.containsMatchIn(text) && text.lineSequence().any { EssentialRules.receiptAmount.matches(it.trim()) }
        }
        val unclear = explicitLabels.isNotEmpty() || message.hasRetrieverHash || transferRequest
        if (!unclear && rawGenericLabels.isEmpty()) return null
        val numbers = rules.code.findAll(text).take(MAX_CODE_CANDIDATES + 1).toList()
        if (numbers.size > MAX_CODE_CANDIDATES) return unresolved(unclear)
        fun unresolvedContext(): Match? {
            if (!unclear) return null
            if (explicitLabels.isEmpty() || message.hasRetrieverPrefix || message.hasRetrieverHash || transferRequest) {
                return unresolved(true)
            }
            val descriptions = paymentPasswordDescription.findAll(text).map(MatchResult::range).toList()
            val descriptiveOnly = explicitLabels.all { label ->
                descriptions.any { it.first <= label.range.first && label.range.last <= it.last } &&
                    numbers.none { linked(text, label, it) || nearExplicitLabel(text, label, it) }
            }
            if (descriptiveOnly && message.hasPaymentFeatureOffer) return null
            val productDescriptions = authenticationProduct.findAll(text).map(MatchResult::range).toList()
            val commercialDescription = explicitLabels.all { label ->
                productDescriptions.any { label.range.first >= it.first && label.range.last <= it.last }
            }
            if (commercialDescription && message.advertisesAuthentication) return null
            if (message.messageIntent.sellsAuthentication()) return null
            if (message.hasPublicFraudAdvisory) return null
            return unresolved(true)
        }
        if (numbers.isEmpty()) return unresolvedContext()
        val foreignLabels = rules.otherCodeLabel.findAll(text).toList()
        val excluded = rules.unrelatedNumberFormats.flatMap { it.findAll(text).toList() }
        val candidates = numbers.filterNot { number ->
            excluded.any { it.overlaps(number) } ||
                hasNumericUnit(text, number) ||
                foreignLabels.any { label ->
                    if (followsLabel(text, label, number)) {
                        true
                    } else {
                        val gap = gapBetween(text, number, label)
                        gap != null && gap.none { it in "\n.!?؟؛;" } && rules.backwardCodeLink.matches(gap) &&
                            numbers.none { followsLabel(text, label, it) } &&
                            (gap.any(Char::isLetter) || explicitLabels.none { followsLabel(text, it, number) })
                    }
                }
        }
        if (candidates.isEmpty()) return unresolvedContext()

        val explicitCodes = candidates.filter { number ->
            explicitLabels.any { label -> linked(text, label, number) || nearExplicitLabel(text, label, number) }
        }
        if (explicitCodes.isNotEmpty()) return resolve(explicitCodes, ClassificationReason.AUTHENTICATION_CONTEXT)

        val genericLabels = rawGenericLabels.filter { label -> foreignLabels.none { it.overlaps(label) } }
        val genericCodes = candidates.filter { number ->
            genericLabels.any { linked(text, it, number) } && !hasCommercialPurpose(text, number) &&
                !isLinkedVoucher(message, text, number) &&
                !CompactCampaigns.isPurchaseVoucher(message, number)
        }
        if (genericCodes.isNotEmpty()) return resolve(genericCodes, ClassificationReason.AUTHENTICATION_CONTEXT, generic = true)

        if (message.hasRetrieverHash) {
            val retrieverCodes = candidates.filter { number ->
                !hasCommercialPurpose(text, number) && (isCodeLine(text, number) ||
                    (message.hasRetrieverPrefix && candidates.size == 1 && text.hasHashAfter(number)))
            }
            if (retrieverCodes.isNotEmpty()) return resolve(retrieverCodes, ClassificationReason.SMS_RETRIEVER_FORMAT)
        }
        return unresolvedContext()
    }

    private fun unresolved(unclear: Boolean): Match? =
        if (unclear) Match(ClassificationReason.AMBIGUOUS_AUTHENTICATION_CODE) else null

    private fun linked(text: String, label: MatchResult, number: MatchResult): Boolean =
        followsLabel(text, label, number) ||
            gapBetween(text, number, label)?.let(ClassificationRules.backwardCodeLink::matches) == true

    private fun followsLabel(text: String, label: MatchResult, number: MatchResult): Boolean =
        gapBetween(text, label, number)?.let(ClassificationRules.forwardCodeLink::matches) == true

    private fun nearExplicitLabel(text: String, label: MatchResult, number: MatchResult): Boolean {
        val gap = gapBetween(text, label, number) ?: return false
        return (gap.trimEnd().endsWith(':') || ('\n' in gap && isCodeLine(text, number))) &&
            gap.count { it == '\n' } <= 1 && gap.none(Char::isDigit) &&
            gap.none { it in ".!?؟؛;" } && !ClassificationRules.otherCodeLabel.containsMatchIn(gap)
    }

    private fun gapBetween(text: String, left: MatchResult, right: MatchResult): String? {
        val start = left.range.last + 1
        return if (right.range.first - start in 0..MAX_CODE_GAP) text.substring(start, right.range.first) else null
    }

    private fun hasNumericUnit(text: String, number: MatchResult): Boolean {
        val rules = ClassificationRules
        val start = maxOf(lineStart(text, number), number.range.first - MAX_CODE_GAP)
        val end = minOf(lineEnd(text, number), number.range.last + MAX_CODE_GAP + 1)
        val before = text.substring(start, number.range.first).trimEnd()
        val after = text.substring(number.range.last + 1, end).trimStart()
        return rules.amountPrefix.containsMatchIn(before) ||
            rules.amountSuffix.matchAt(after, 0) != null || rules.numericUnit.matchAt(after, 0) != null
    }

    private fun hasCommercialPurpose(text: String, number: MatchResult): Boolean {
        val start = maxOf(lineStart(text, number), number.range.first - MAX_CODE_GAP)
        val end = minOf(lineEnd(text, number), number.range.last + MAX_CODE_GAP + 1)
        return ClassificationRules.commercialCodePurpose.containsMatchIn(text.substring(start, end))
    }

    private fun isLinkedVoucher(message: ClassificationText, text: String, number: MatchResult): Boolean {
        val start = (number.range.first - MAX_OFFER_CODE_GAP).coerceAtLeast(0)
        val end = (number.range.last + MAX_OFFER_CODE_GAP + 1).coerceAtMost(text.length)
        return voucherUse.containsMatchIn(text.substring(start, end)) &&
            (message.linguisticOffer != null || message.framedPromotion?.reason == ClassificationReason.DISCOUNT)
    }

    private fun isCodeLine(text: String, number: MatchResult): Boolean =
        text.substring(lineStart(text, number), lineEnd(text, number)).trim() == number.value

    private fun lineStart(text: String, number: MatchResult): Int =
        text.lastIndexOf('\n', number.range.first - 1) + 1

    private fun lineEnd(text: String, number: MatchResult): Int =
        text.indexOf('\n', number.range.last + 1).takeIf { it >= 0 } ?: text.length

    private fun String.hasHashAfter(number: MatchResult): Boolean =
        substring(number.range.last + 1).let { tail ->
            '\n' in tail && ClassificationRules.appHash.matches(tail.trimEnd().substringAfterLast('\n').trim())
        }

    private fun resolve(codes: List<MatchResult>, reason: ClassificationReason, generic: Boolean = false): Match =
        codes.map(MatchResult::value).distinct().singleOrNull()?.let { Match(reason, it, generic = generic) }
            ?: Match(ClassificationReason.AMBIGUOUS_AUTHENTICATION_CODE, credentialPresent = true)

    internal class Match(
        val reason: ClassificationReason,
        val code: String? = null,
        val credentialPresent: Boolean = code != null,
        val generic: Boolean = false,
    )

    private const val MAX_CODE_GAP = 48
    private const val MAX_OFFER_CODE_GAP = 110
    private const val MAX_CODE_CANDIDATES = 32
}

internal fun MatchResult.overlaps(other: MatchResult): Boolean =
    range.first <= other.range.last && other.range.first <= range.last
