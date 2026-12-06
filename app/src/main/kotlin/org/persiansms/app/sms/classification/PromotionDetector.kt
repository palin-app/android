package org.persiansms.app.sms.classification

internal object PromotionDetector {
    data class Evidence(val archive: Boolean, val reasons: Set<ClassificationReason>)

    data class Cue(val rule: PromotionRule, val range: IntRange) {
        fun near(other: Cue): Boolean {
            val distance = maxOf(range.first - other.range.last, other.range.first - range.last)
            return distance in 1..PromotionRules.CONTEXT_DISTANCE
        }
    }

    class ScoredEvidence(text: String) {
        val offers = cues(PromotionRules.offers, text).filterNot { cue ->
            val end = cue.range.last + 1
            PromotionRules.retractedOffer.containsMatchIn(text.substring(end, (end + 40).coerceAtMost(text.length)))
        }
        val supporting by lazy(LazyThreadSafetyMode.NONE) { cues(PromotionRules.supporting, text) }
    }

    fun detect(message: ClassificationText): Evidence {
        fun archived(reasons: Set<ClassificationReason>): Evidence = Evidence(
            true,
            if (message.contextualPromotion?.explicit == true) reasons + ClassificationReason.EXPLICIT_SOLICITATION else reasons,
        )
        val text = message.marketingText
        val footer = if (message.hasUnsubscribe) setOf(ClassificationReason.UNSUBSCRIBE) else emptySet()
        if (TopicBroadcasts.matches(message)) return archived(setOf(ClassificationReason.TOPIC_BROADCAST))
        val template = CampaignTemplates.headline(text, message.hasUnsubscribe)
            ?: SeasonalCampaigns.match(message)
            ?: BroadcastCampaigns.match(message)
            ?: OutboundCampaigns.match(message)
            ?: BusinessCampaigns.match(message)
            ?: DigitalCampaigns.match(message)
            ?: CompactCampaigns.match(message)
        template?.let { reason ->
            return archived(footer + reason + ClassificationReason.CAMPAIGN_TEMPLATE)
        }
        val evidence = message.scoredPromotion
        if (evidence.offers.isNotEmpty()) {
            val score = if (NativePromotionScorer.available) {
                NativePromotionScorer.score(text, evidence, message.hasUnsubscribe)
            } else {
                scoreKotlin(text, evidence, message.hasUnsubscribe, footer)
            }
            if (score != null) return archived(score)
        }
        message.contextualPromotion?.let { match ->
            return archived(footer + match.reason + match.support + ClassificationReason.CONTEXTUAL_PROMOTION)
        }
        return Evidence(false, evidence.offers.mapTo(footer.toMutableSet()) { it.rule.reason })
    }

    private fun scoreKotlin(
        text: String,
        evidence: ScoredEvidence,
        hasUnsubscribe: Boolean,
        footer: Set<ClassificationReason>,
    ): Set<ClassificationReason>? {
        val offers = evidence.offers
        for (offer in offers) {
            val linked = corroboration(offer, evidence.supporting)
            val textScore = offer.rule.weight + linked.sumOf { it.rule.weight }
            if (textScore < PromotionRules.MIN_TEXT_SCORE) continue

            val fingerprint = (linked + offer).sortedBy { it.range.first }.map { it.rule.part }
            val link = hasNearbyLink(text, linked + offer)
            if (offer.rule.reason == ClassificationReason.SURVEY_INVITATION && !link) continue
            if (offer.rule.reason == ClassificationReason.PRODUCT_ANNOUNCEMENT && !link && !hasUnsubscribe) continue
            val campaign = CampaignTemplates.matches(fingerprint) && (link || hasUnsubscribe || linked.size > 1)
            val context = campaign || link
            val score = textScore + if (context) PromotionRules.CONTEXT_WEIGHT else 0
            if (score >= PromotionRules.ARCHIVE_SCORE) {
                return buildSet {
                    add(offer.rule.reason)
                    linked.forEach { add(it.rule.reason) }
                    addAll(footer)
                    if (link) add(ClassificationReason.LINKED_OFFER)
                    if (campaign) add(ClassificationReason.CAMPAIGN_TEMPLATE)
                }
            }
        }
        val discounts = offers.filter { it.rule.reason == ClassificationReason.DISCOUNT && it.rule.weight == PromotionPart.OFFER.weight }
        for (discount in discounts) {
            for (bonus in offers) {
                if (!discount.near(bonus) || bonus.rule.reason !in discountCorroboration) continue
                val link = hasNearbyLink(text, listOf(discount, bonus))
                if (!link && !hasUnsubscribe) continue
                val reasons = footer + discount.rule.reason + bonus.rule.reason + ClassificationReason.CAMPAIGN_TEMPLATE
                return if (link) reasons + ClassificationReason.LINKED_OFFER else reasons
            }
        }
        return null
    }

    private fun corroboration(offer: Cue, supporting: List<Cue>): List<Cue> {
        val requiredAction = when (offer.rule.reason) {
            ClassificationReason.CONDITIONAL_REWARD -> ClassificationReason.QUALIFYING_PURCHASE
            ClassificationReason.RECURRING_SERVICE_OFFER -> ClassificationReason.ACTIVATION_INSTRUCTIONS
            else -> null
        }
        val generalOffer = offer.rule.weight == PromotionRules.GENERAL_OFFER_WEIGHT
        val available = supporting.filter { it.rule.reason != offer.rule.reason && offer.near(it) }
        val actions = available.filter { cue ->
            cue.rule.part == PromotionPart.ACTION &&
                (requiredAction == null || cue.rule.reason == requiredAction) &&
                (!generalOffer || cue.rule.reason != ClassificationReason.QUALIFYING_PURCHASE)
        }
        val needsAction = requiredAction != null || generalOffer || offer.rule.reason == ClassificationReason.CASHBACK_OFFER
        val action = actions.maxByOrNull { it.rule.weight }
        if (needsAction && action == null) return emptyList()

        fun compatibleWith(candidate: Cue?): List<Cue> {
            val deadline = available.firstOrNull {
                it.rule.part == PromotionPart.DEADLINE && (candidate == null || it.near(candidate))
            }
            val terms = available.firstOrNull {
                it.rule.part == PromotionPart.TERMS && (candidate == null || it.near(candidate)) &&
                    (deadline == null || it.near(deadline))
            }
            return listOfNotNull(candidate, deadline, terms)
        }

        val preferred = compatibleWith(action)
        if (offer.rule.weight + preferred.sumOf { it.rule.weight } >= PromotionRules.ARCHIVE_SCORE) return preferred
        return actions.fold(preferred) { best, candidate ->
            if (candidate == action) best else {
                val alternate = compatibleWith(candidate)
                if (alternate.sumOf { it.rule.weight } > best.sumOf { it.rule.weight }) alternate else best
            }
        }
    }

    fun adaptiveOffer(message: ClassificationText): ClassificationReason? {
        val evidence = message.scoredPromotion
        if (evidence.offers.isEmpty()) return null
        return if (NativePromotionScorer.available) NativePromotionScorer.adaptiveOffer(evidence)
        else adaptiveOfferKotlin(evidence)
    }

    fun nativeScoringMatches(body: String): Boolean {
        require(NativePromotionScorer.available)
        if (body.length > ClassificationText.MAX_LENGTH || body.isBlank()) return true
        val message = ClassificationText(body)
        val evidence = message.scoredPromotion
        if (evidence.offers.isEmpty()) return true
        val text = message.marketingText
        val footer = if (message.hasUnsubscribe) setOf(ClassificationReason.UNSUBSCRIBE) else emptySet()
        val expected = scoreKotlin(text, evidence, message.hasUnsubscribe, footer)?.toList()
        val actual = NativePromotionScorer.score(text, evidence, message.hasUnsubscribe)?.toList()
        return expected == actual && adaptiveOfferKotlin(evidence) == NativePromotionScorer.adaptiveOffer(evidence)
    }

    private fun adaptiveOfferKotlin(evidence: ScoredEvidence): ClassificationReason? =
        evidence.offers.firstOrNull { cue ->
            cue.rule.weight == PromotionPart.OFFER.weight &&
                corroboration(cue, evidence.supporting).any {
                    it.rule.weight >= PromotionPart.TERMS.weight && it.rule.pattern != PromotionRules.linkPointer
                }
        }?.rule?.reason

    private fun hasNearbyLink(text: String, cues: List<Cue>): Boolean {
        val start = (cues.minOf { it.range.first } - PromotionRules.CONTEXT_DISTANCE).coerceAtLeast(0)
        val end = (cues.maxOf { it.range.last } + PromotionRules.CONTEXT_DISTANCE).coerceAtMost(text.lastIndex)
        return text.indexOf(ClassificationText.LINK, start) in start..end
    }

    private fun cues(rules: List<PromotionRule>, text: String): List<Cue> = buildList {
        for (rule in rules) {
            rule.pattern.findAll(text).take(PromotionRules.MATCH_LIMIT).forEach { add(Cue(rule, it.range)) }
        }
    }

    private val discountCorroboration = setOf(
        ClassificationReason.FREE_DELIVERY,
        ClassificationReason.PURCHASE_INCENTIVE,
        ClassificationReason.CAMPAIGN,
    )
}
