package org.persiansms.app.sms.classification

internal object PromotionDetector {
    data class Evidence(val archive: Boolean, val reasons: Set<ClassificationReason>)

    private data class Cue(val rule: PromotionRule, val range: IntRange) {
        fun near(other: Cue): Boolean {
            val distance = maxOf(range.first - other.range.last, other.range.first - range.last)
            return distance in 1..PromotionRules.CONTEXT_DISTANCE
        }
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
        val offers = cues(PromotionRules.offers, text).filterNot { cue ->
            val end = cue.range.last + 1
            PromotionRules.retractedOffer.containsMatchIn(text.substring(end, (end + 40).coerceAtMost(text.length)))
        }
        val supporting = if (offers.isEmpty()) emptyList() else cues(PromotionRules.supporting, text)
        for (offer in offers) {
            val linked = corroboration(offer, supporting)
            val textScore = offer.rule.weight + linked.sumOf { it.rule.weight }
            if (textScore < PromotionRules.MIN_TEXT_SCORE) continue

            val fingerprint = (linked + offer).sortedBy { it.range.first }.map { it.rule.part }
            val link = hasNearbyLink(text, linked + offer)
            if (offer.rule.reason == ClassificationReason.SURVEY_INVITATION && !link) continue
            if (offer.rule.reason == ClassificationReason.PRODUCT_ANNOUNCEMENT && !link && !message.hasUnsubscribe) continue
            val campaign = CampaignTemplates.matches(fingerprint) && (link || message.hasUnsubscribe || linked.size > 1)
            val context = campaign || link
            val score = textScore + if (context) PromotionRules.CONTEXT_WEIGHT else 0
            if (score >= PromotionRules.ARCHIVE_SCORE) {
                return archived(
                    buildSet {
                        add(offer.rule.reason)
                        linked.forEach { add(it.rule.reason) }
                        addAll(footer)
                        if (link) add(ClassificationReason.LINKED_OFFER)
                        if (campaign) add(ClassificationReason.CAMPAIGN_TEMPLATE)
                    },
                )
            }
        }
        val discounts = offers.filter { it.rule.reason == ClassificationReason.DISCOUNT && it.rule.weight == PromotionPart.OFFER.weight }
        for (discount in discounts) {
            for (bonus in offers) {
                if (!discount.near(bonus) || bonus.rule.reason !in discountCorroboration) continue
                val link = hasNearbyLink(text, listOf(discount, bonus))
                if (!link && !message.hasUnsubscribe) continue
                val reasons = footer + discount.rule.reason + bonus.rule.reason + ClassificationReason.CAMPAIGN_TEMPLATE
                return archived(if (link) reasons + ClassificationReason.LINKED_OFFER else reasons)
            }
        }
        message.contextualPromotion?.let { match ->
            return archived(footer + match.reason + match.support + ClassificationReason.CONTEXTUAL_PROMOTION)
        }
        return Evidence(false, offers.mapTo(footer.toMutableSet()) { it.rule.reason })
    }

    private fun corroboration(offer: Cue, supporting: List<Cue>): List<Cue> {
        val requiredAction = when (offer.rule.reason) {
            ClassificationReason.CONDITIONAL_REWARD -> ClassificationReason.QUALIFYING_PURCHASE
            ClassificationReason.RECURRING_SERVICE_OFFER -> ClassificationReason.ACTIVATION_INSTRUCTIONS
            else -> null
        }
        val generalOffer = offer.rule.weight == PromotionRules.GENERAL_OFFER_WEIGHT
        val available = supporting.filter { it.rule.reason != offer.rule.reason && offer.near(it) }
        val action = available.filter { cue ->
            cue.rule.part == PromotionPart.ACTION &&
                (requiredAction == null || cue.rule.reason == requiredAction) &&
                (!generalOffer || cue.rule.reason != ClassificationReason.QUALIFYING_PURCHASE)
        }.maxByOrNull { it.rule.weight }
        val needsAction = requiredAction != null || generalOffer || offer.rule.reason == ClassificationReason.CASHBACK_OFFER
        if (needsAction && action == null) return emptyList()

        val deadline = available.firstOrNull { it.rule.part == PromotionPart.DEADLINE && (action == null || it.near(action)) }
        val terms = available.firstOrNull {
            it.rule.part == PromotionPart.TERMS && (action == null || it.near(action)) && (deadline == null || it.near(deadline))
        }
        return listOfNotNull(action, deadline, terms)
    }

    fun adaptiveOffer(text: String): ClassificationReason? {
        val offers = cues(PromotionRules.offers, text)
            .filter { it.rule.weight == PromotionPart.OFFER.weight }
        if (offers.isEmpty()) return null
        val supporting = cues(PromotionRules.supporting, text)
        return offers.firstOrNull { cue ->
            val end = cue.range.last + 1
            !PromotionRules.retractedOffer.containsMatchIn(text.substring(end, (end + 40).coerceAtMost(text.length))) &&
                corroboration(cue, supporting).any {
                    it.rule.weight >= PromotionPart.TERMS.weight && it.rule.pattern != PromotionRules.linkPointer
                }
        }?.rule?.reason
    }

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
