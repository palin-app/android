package org.persiansms.app.sms.classification

import org.persiansms.app.text.PersianSearch

internal class ClassificationText(body: String) {
    private val matchingBody = if ('\u0000' in body) body.trimEnd { it == '\u0000' || it.isWhitespace() } else body
    private val normalized = splitLinkPrefix.replace(
        matchingBody.replace('\u2028', '\n').replace('\u2029', '\n').lineSequence().joinToString("\n", transform = ::normalizeLine),
    ) {
        it.groupValues[1]
    }
    private val withLinkSlots = replaceLinks(normalized)
    fun exactMatchText(): String = normalized
    val textWithLinks = UnsubscribeRules.strip(withLinkSlots)
    val hasUnsubscribe = withLinkSlots != textWithLinks
    val hasLink = LINK in textWithLinks
    val lines = textWithLinks.replace(LINK, ' ')
    val hasDatedCallNotice by lazy(LazyThreadSafetyMode.NONE) {
        "تماس" in lines && EssentialRules.datedCallNotice.containsMatchIn(lines)
    }
    val hasBankingReference by lazy(LazyThreadSafetyMode.NONE) { EssentialRules.bankingReference.containsMatchIn(lines) }
    val clauses by lazy(LazyThreadSafetyMode.NONE) {
        separators.split(lines).mapNotNull { it.trim().takeIf(String::isNotEmpty) }
    }
    val marketingText by lazy(LazyThreadSafetyMode.NONE) {
        val compact = repeatedPunctuation.replace(textWithLinks) { it.groupValues[1] }
        val spaced = commercialTokenBoundaries.replace(compact, " ")
        splitKeywords.replace(spaced) { match -> match.value.filter(Char::isLetter) }
    }
    val promotionText by lazy(LazyThreadSafetyMode.NONE) { PromotionLanguage.normalize(marketingText) }
    val campaignText by lazy(LazyThreadSafetyMode.NONE) { CampaignText.normalize(promotionText) }
    val campaignDomains by lazy(LazyThreadSafetyMode.NONE) {
        if (!hasLink) emptySet() else {
            normalized.lineSequence().filterNot { UnsubscribeRules.isFooter(replaceLinks(it)) }
                .flatMap { url.findAll(it) }
                .mapNotNull { found -> urlHost.find(found.value.trimEnd('.', '،', '؛'))?.groupValues?.get(1) }
                .take(12).toSet()
        }
    }
    private val campaignEvidence by lazy(LazyThreadSafetyMode.NONE) { CampaignEvidence(this) }
    val hasComparativeOffer by lazy(LazyThreadSafetyMode.NONE) { SolicitationEvidence.comparisonOffer(campaignEvidence) }
    val advertisesAuthentication by lazy(LazyThreadSafetyMode.NONE) { SolicitationEvidence.advertisesAuthentication(campaignEvidence) }
    val hasReferralPitch by lazy(LazyThreadSafetyMode.NONE) { SolicitationEvidence.referralPitch(campaignEvidence) }
    val hasHostingSale by lazy(LazyThreadSafetyMode.NONE) { SolicitationEvidence.hostingSale(campaignEvidence) }
    val linguisticOffer by lazy(LazyThreadSafetyMode.NONE) { SolicitationEvidence.match(campaignEvidence) }
    val messageIntent by lazy(LazyThreadSafetyMode.NONE) { MessageIntent(campaignText) }
    val framedPromotion by lazy(LazyThreadSafetyMode.NONE) { messageIntent.promotion() }
    val hasPublicFraudAdvisory by lazy(LazyThreadSafetyMode.NONE) {
        InstitutionalCampaigns.hasPublicFraudAdvisory(campaignEvidence)
    }
    val hasPublicAdvisory by lazy(LazyThreadSafetyMode.NONE) {
        hasPublicFraudAdvisory || InstitutionalCampaigns.advisory(campaignEvidence)
    }
    val hasPaymentFeatureOffer by lazy(LazyThreadSafetyMode.NONE) {
        hasLink && "رمز" in lines && FinancialCampaigns.hasPaymentFeatureOffer(campaignEvidence)
    }
    val financialCampaign by lazy(LazyThreadSafetyMode.NONE) { FinancialCampaigns.match(this, campaignEvidence) }
    val storefrontCampaign by lazy(LazyThreadSafetyMode.NONE) { StorefrontCampaigns.match(this, campaignEvidence) }
    val serviceCampaign by lazy(LazyThreadSafetyMode.NONE) { ServiceMarketing.match(this, campaignEvidence) }
    val hasConditionalTradingCredit by lazy(LazyThreadSafetyMode.NONE) {
        hasLink && !hasBankingReference &&
            TradingOutreach.hasConditionalCredit(campaignEvidence)
    }
    val hasBalanceTransferReward by lazy(LazyThreadSafetyMode.NONE) {
        hasLink && !hasBankingReference &&
            TradingOutreach.hasBalanceTransferReward(campaignEvidence)
    }
    val hasGiftCampaign by lazy(LazyThreadSafetyMode.NONE) {
        "هدیه" in lines && OperatorCampaigns.hasGiftCampaign(campaignEvidence)
    }
    val hasDirectOperatorOffer by lazy(LazyThreadSafetyMode.NONE) {
        OperatorCampaigns.hasDirectOffer(campaignEvidence, EssentialRules.currentMobileTariff.containsMatchIn(lines))
    }
    val hasBalanceGrowthOffer by lazy(LazyThreadSafetyMode.NONE) {
        hasLink && FinancialCampaigns.hasBalanceGrowthOffer(campaignEvidence)
    }
    val hasExpiringPurchaseCredit by lazy(LazyThreadSafetyMode.NONE) {
        FinancialCampaigns.hasExpiringPurchaseCredit(this, campaignEvidence)
    }
    val hasSignInReward by lazy(LazyThreadSafetyMode.NONE) { AcquisitionCampaigns.hasSignInReward(campaignEvidence) }
    val hasRenewalOffer by lazy(LazyThreadSafetyMode.NONE) {
        DigitalDiscoveryCampaigns.hasRenewalOffer(campaignEvidence)
    }
    val expandedCampaign by lazy(LazyThreadSafetyMode.NONE) {
        financialCampaign ?: RetailAndOutreachCampaigns.match(this, campaignEvidence)
            ?: MarketLifecycleCampaigns.match(campaignEvidence)
            ?: AcquisitionCampaigns.match(this, campaignEvidence)
            ?: storefrontCampaign
            ?: ListingCampaigns.match(this, campaignEvidence)
            ?: TravelCampaigns.match(this, campaignEvidence)
            ?: when {
                hasRenewalOffer -> ContextualPromotions.Match(
                    ClassificationReason.SUBSCRIPTION_OFFER, ClassificationReason.PURCHASE_INCENTIVE,
                )
                else -> DigitalDiscoveryCampaigns.match(this, campaignEvidence)
            }
            ?: (if (hasDatedCallNotice) null else LifecycleOffers.match(campaignEvidence))
            ?: structuredCampaign()
            ?: linguisticOffer
    }

    private fun structuredCampaign(): ContextualPromotions.Match? = when {
        hasConditionalTradingCredit -> ContextualPromotions.Match(
            ClassificationReason.CASHBACK_OFFER, ClassificationReason.QUALIFYING_PURCHASE,
        )
        hasBalanceTransferReward -> ContextualPromotions.Match(
            ClassificationReason.SWEEPSTAKES, ClassificationReason.CONDITIONAL_REWARD,
        )
        else -> TradingOutreach.match(campaignEvidence)
            ?: InstitutionalCampaigns.match(this, campaignEvidence)
            ?: OfferMechanics.match(campaignEvidence)
            ?: serviceCampaign
            ?: TradeAndTrainingCampaigns.match(campaignEvidence)
            ?: OperatorCampaigns.match(this, campaignEvidence)
    }
    val contextualPromotion by lazy(LazyThreadSafetyMode.NONE) { ContextualPromotions.match(this) }
    val scoredPromotion by lazy(LazyThreadSafetyMode.NONE) { PromotionDetector.ScoredEvidence(marketingText) }
    val promotionEvidence by lazy(LazyThreadSafetyMode.NONE) { PromotionDetector.detect(this) }
    val transactionNotice by lazy(LazyThreadSafetyMode.NONE) { EssentialDetector.transactionNotice(this) }
    val structuredServiceNotice by lazy(LazyThreadSafetyMode.NONE) { StructuredServiceNotices.detect(this) }
    val accountNotice by lazy(LazyThreadSafetyMode.NONE) { AccountNotices.detect(this) }
    val confirmedFinancialNotice by lazy(LazyThreadSafetyMode.NONE) { EssentialDetector.hasConfirmedFinancialNotice(this) }
    val mobileFields by lazy(LazyThreadSafetyMode.NONE) { EssentialDetector.hasMobileFields(this) }
    val contextTokens by lazy(LazyThreadSafetyMode.NONE) { ContextualPhraseIndex.tokenize(marketingText) }
    val isRingbackCatalog by lazy(LazyThreadSafetyMode.NONE) { BroadcastCampaigns.isRingbackCatalog(marketingText) }
    val hasRetrieverPrefix = normalized.trimStart().startsWith("<#>")
    val hasRetrieverHash by lazy(LazyThreadSafetyMode.NONE) {
        val hash = lastNonFooterLine(matchingBody)
        hash != null && ClassificationRules.appHash.matches(hash) && hash.any(Char::isLetter) &&
            (hasRetrieverPrefix || hash.any { it.isDigit() || it == '+' || it == '/' } ||
                (hash.count(Char::isUpperCase) >= 2 && hash.any(Char::isLowerCase)))
    }

    companion object {
        const val MAX_LENGTH = 16_384
        const val LINK = '\ufffc'

        private val invisibles = Regex("""[\p{Cf}\u034f\ufe00-\ufe0f&&[^\u200c]]""")
        private val splitLinkPrefix = Regex(
            """(?<![\p{L}\p{N}@])(https?://|www\.) *\n *(?=[a-z0-9][a-z0-9-]{0,62}\.[a-z])""",
        )
        private val url = Regex(
            """(?<![\p{L}\p{N}@])(?:(?:https?://|www\.)[^\s<>؟؛،!]+|""" +
                """(?:[a-z0-9][a-z0-9-]{0,62}\.){1,6}(?:[a-z]{2,24}|ایران)(?![\p{L}\p{N}])(?:[/:?#][^\s<>؟؛،!]*)?)""",
        )
        private val urlHost = Regex(
            """^(?:https?://)?((?:[a-z0-9][a-z0-9-]{0,62}\.){1,6}(?:[a-z]{2,24}|ایران))(?=[/:?#]|$)""",
        )
        private val optOutLinkFooter = Regex(
            """(?m)^ *(?:لغو *[:：]? *)?(?:https?://)?(?:www\.)?11l\.eu/[a-z0-9][a-z0-9/_-]{0,62}[ .!،؛-]{0,6}(?=\s*\z)""",
        )
        private val separators = Regex("""[\n!?؟؛;…]+|\.{2,}|(?<![0-9])\.|\.(?![0-9])""")
        private val repeatedPunctuation = Regex("""([.!?؟،؛*_•])\1+""")
        private val lineBreaks = charArrayOf('\r', '\n', '\u2028', '\u2029')
        private val commercialTokenBoundaries = Regex(
            """(?<=[a-z0-9])(?=[\p{L}&&\p{sc=Arabic}])|(?<=[\p{L}&&\p{sc=Arabic}])(?=[a-z0-9])""",
        )
        private val splitKeywords = ClassificationRules.phrase(
            listOf("تخفیف", "جشنواره", "حراج", "هدیه", "رایگان", "اقساطی", "قسطی", "جایزه", "کمپین", "takhfif", "discount")
                .joinToString("|") { word ->
                    word.toList().joinToString("""[ \p{P}*•]{0,2}""") { Regex.escape(it.toString()) }
                },
        )

        fun normalizeLine(line: String): String =
            PersianSearch.normalize(invisibles.replace(line.replace('\u200b', ' '), ""))
                .replace('آ', 'ا').replace('أ', 'ا').replace('إ', 'ا').replace('ٱ', 'ا')
                .replace('ۀ', 'ه').replace('ة', 'ه').replace('ئ', 'ی')

        private fun replaceLinks(text: String): String =
            url.replace(optOutLinkFooter.replace(text, "لغو"), " $LINK ")

        private fun lastNonFooterLine(body: String): String? {
            var end = body.length
            while (end > 0) {
                val separator = body.lastIndexOfAny(lineBreaks, startIndex = end - 1)
                val line = body.substring(separator + 1, end).trim()
                if (line.isNotEmpty() && !UnsubscribeRules.isFooter(replaceLinks(normalizeLine(line)))) return line
                end = separator
                if (end > 0 && body[end] == '\n' && body[end - 1] == '\r') end--
            }
            return null
        }
    }
}

private object UnsubscribeRules {
    private const val GAP = """[\s:=\-–—،؛./|_(){}\[\]*#ـ]{0,8}"""
    private const val CANCEL = """لغو(?: +(?:ارسال|دریافت|عضویت|اشتراک|پیامک(?: ها)?|تبلیغات)){0,4}"""
    private const val SEND = """(?:با )?(?:ارسال|فرستادن|پیامک کردن)(?: +عدد)?"""
    private const val LINK = ClassificationText.LINK
    private val linkedFooter = Regex(
        """(?m)^[ \t*•\-]{0,6}(?:$CANCEL|انصراف|unsubscribe|opt[ -]?out)[ :=\-]{0,8}""" +
            """(?:\n *)?$LINK[ \t.!،؛\-]{0,8}(?=\s*\z)""",
    )
    private val eleven = ClassificationRules.phrase(
        """(?:برای )?$CANCEL$GAP(?:(?:$SEND|عدد)$GAP)?11(?: +را (?:ارسال کنید|بفرستید))?(?: *به *[:=]? *[0-9]{3,18})?|""" +
            """11$GAP""" + """لغو|(?:ارسال عدد|ارسال|عدد)$GAP(?:11)(?: +را (?:ارسال کنید|بفرستید))?(?: +برای (?:لغو|انصراف))?|""" +
            """(?:unsubscribe|opt[ -]?out|stop)(?: code)?$GAP(?:by (?:sending|texting) )?11|""" +
            """(?:send|text|reply(?: with)?) +11 +to +(?:unsubscribe|opt[ -]?out|stop)""",
    )
    private val instructions = ClassificationRules.phrase(
        """(?:برای )?عدم دریافت (?:این )?پیامک(?: ها)?|""" +
            """برای (?:لغو(?: (?:دریافت|ارسال|عضویت|اشتراک|پیامک)){0,3}|انصراف)[^.!؟;\n]{0,32}""" +
            """(?:ارسال|بفرستید|پیامک کنید)[^.!؟;\n]{0,16}(?:[0-9]{1,6}|stop)|""" +
            """(?:reply|text|send) +(?>stop|unsubscribe) +to +(?:unsubscribe|opt[ -]?out|stop)""",
    )
    private val standAlone = Regex(
        """(?m)^[ \t*#\[(-]{0,6}(?:$CANCEL|انصراف|unsubscribe|opt[ -]?out)""" +
            """(?:[ :=–—\-._،|]{0,6}[0-9]{1,6})?[ \t*#\])!.،؛|\-]{0,8}$""",
    )

    fun strip(text: String): String = replace(
        instructions,
        replace(eleven, replace(standAlone, replace(linkedFooter, text))),
    )

    fun isFooter(line: String): Boolean = line.isNotBlank() && strip(line).isBlank()

    private fun replace(pattern: Regex, text: String): String =
        pattern.replace(text) { match -> if ('\n' in match.value) "\n" else " " }
}
