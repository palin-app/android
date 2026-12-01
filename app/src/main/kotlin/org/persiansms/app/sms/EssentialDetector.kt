package org.persiansms.app.sms

internal object EssentialDetector {
    data class Evidence(val reason: ClassificationReason, val signal: ProtectionSignal, val confirmed: Boolean)

    fun detect(message: ClassificationText): Evidence? {
        val clauses = message.clauses
        if (hasBankingFields(clauses)) {
            return Evidence(ClassificationReason.FINANCIAL_TRANSACTION, ProtectionSignal.FINANCIAL, true)
        }
        if (EssentialRules.invoiceAmount.containsMatchIn(message.lines) &&
            EssentialRules.invoicePayment.containsMatchIn(message.textWithLinks)
        ) {
            return Evidence(ClassificationReason.BILLING_UPDATE, ProtectionSignal.SERVICE, true)
        }
        if (EssentialRules.supportIncident.containsMatchIn(message.lines) &&
            EssentialRules.supportCompensation.containsMatchIn(message.lines)
        ) {
            return Evidence(ClassificationReason.SUPPORT_UPDATE, ProtectionSignal.SERVICE, true)
        }
        var uncertain: Evidence? = null
        for (rule in EssentialRules.notices) {
            if (clauses.any { clause ->
                rule.confirmed.findAll(clause).any { rule.signal == ProtectionSignal.PERSONAL || isActual(clause, it) }
            }) {
                return Evidence(rule.reason, rule.signal, true)
            }
            val cue = rule.uncertain
            if (uncertain == null && cue != null && clauses.any { clause -> cue.findAll(clause).any { isActual(clause, it) } }) {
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

    private const val CONDITION_DISTANCE = 72
}
