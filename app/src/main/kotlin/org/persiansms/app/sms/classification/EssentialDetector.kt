package org.persiansms.app.sms.classification

internal object EssentialDetector {
    data class Evidence(val reason: ClassificationReason, val signal: ProtectionSignal, val confirmed: Boolean)

    fun transactionNotice(message: ClassificationText): ClassificationReason? = with(EssentialRules) {
        when {
            invoiceAmount.containsMatchIn(message.lines) && invoicePayment.containsMatchIn(message.textWithLinks) ->
                ClassificationReason.BILLING_UPDATE
            supportIncident.containsMatchIn(message.lines) && supportCompensation.containsMatchIn(message.lines) ->
                ClassificationReason.SUPPORT_UPDATE
            purchaseThanks.containsMatchIn(message.lines) && personalizedReferral.containsMatchIn(message.lines) &&
                assignedCode.containsMatchIn(message.lines) -> ClassificationReason.ORDER_UPDATE
            else -> null
        }
    }

    fun detect(message: ClassificationText): Evidence? {
        transactionNotice(message)?.let { return Evidence(it, ProtectionSignal.SERVICE, true) }
        val clauses = message.clauses
        if (hasBankingFields(clauses)) {
            return Evidence(ClassificationReason.FINANCIAL_TRANSACTION, ProtectionSignal.FINANCIAL, true)
        }
        if (EssentialRules.publicFraud.containsMatchIn(message.lines) && EssentialRules.fraudPrevention.containsMatchIn(message.lines)) {
            return Evidence(ClassificationReason.ACCOUNT_SECURITY_EVENT, ProtectionSignal.SECURITY, true)
        }
        var uncertain: Evidence? = null
        for (rule in EssentialRules.notices) {
            if (clauses.any { clause ->
                if (rule.signal == ProtectionSignal.PERSONAL) {
                    rule.confirmed.findAll(clause).any { it.value != "کجایی" || !CompactCampaigns.isWebinarPitch(message) } &&
                        !(BroadcastCampaigns.numberedTitle.containsMatchIn(clause) && message.isRingbackCatalog)
                } else {
                    rule.confirmed.findAll(clause).any {
                        isActual(clause, it) &&
                            !(rule.reason == ClassificationReason.HOSTING_UPDATE && isCampaignRenewal(clause, it)) &&
                            !(rule.reason == ClassificationReason.BILLING_UPDATE &&
                                CompactCampaigns.isBillTeaser(message, it.value))
                    }
                }
            }) {
                return Evidence(rule.reason, rule.signal, true)
            }
            val cue = rule.uncertain
            if (uncertain == null && cue != null && clauses.any { clause ->
                cue.findAll(clause).any {
                    isActual(clause, it) &&
                        !(rule.reason == ClassificationReason.FINANCIAL_TRANSACTION && isFundingInvitation(clause, it))
                }
            }) {
                uncertain = Evidence(rule.reason, rule.signal, false)
            }
        }
        if (uncertain == null && clauses.any { clause ->
            EssentialRules.pendingTransfer.findAll(clause).any { transfer ->
                val start = (transfer.range.first - CONDITION_DISTANCE).coerceAtLeast(0)
                val context = clause.substring(start, transfer.range.last + 1)
                !EssentialRules.conditions.containsMatchIn(context)
            }
        }) {
            return Evidence(ClassificationReason.FINANCIAL_TRANSACTION, ProtectionSignal.FINANCIAL, false)
        }
        return uncertain
    }

    private fun hasBankingFields(clauses: List<String>): Boolean = with(EssentialRules) {
        val balance = clauses.any { bankingBalance.containsMatchIn(it) }
        val account = clauses.any { bankingAccount.containsMatchIn(it) }
        val amount = clauses.any { bankingAmount.containsMatchIn(it) || signedAmount.matches(it) }
        (balance && (amount || account)) ||
            (amount && account && clauses.any(bankingReference::containsMatchIn))
    }

    private fun isActual(clause: String, evidence: MatchResult): Boolean {
        val start = (evidence.range.first - CONDITION_DISTANCE).coerceAtLeast(0)
        val before = clause.substring(start, evidence.range.first).substringAfterLast('،').substringAfterLast(',')
        return !EssentialRules.conditions.containsMatchIn(before + evidence.value)
    }

    private fun isCampaignRenewal(clause: String, evidence: MatchResult): Boolean = with(EssentialRules) {
        val start = (evidence.range.first - CONDITION_DISTANCE).coerceAtLeast(0)
        val before = clause.substring(start, evidence.range.first)
        hostingRenewal.containsMatchIn(evidence.value) && !personalHosting.containsMatchIn(evidence.value) &&
            campaignSubject.containsMatchIn(before)
    }

    private fun isFundingInvitation(clause: String, evidence: MatchResult): Boolean =
        balanceCue.matches(evidence.value) &&
            fundingInvitation.containsMatchIn(clause.drop(evidence.range.last + 1).take(CONDITION_DISTANCE))

    private const val CONDITION_DISTANCE = 72
    private val balanceCue = Regex("""(?:مانده|موجودی) (?:حساب|کارت)(?: شما)?""")
    private val fundingInvitation = Regex(
        """^[^0-9.!؟؛;]{0,62} (?:را|رو) (?:افزایش (?:بده(?:ید)?|دهید)|شارژ کن(?:ید)?)""",
    )
}
