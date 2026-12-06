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
        if (TopicBroadcasts.isEmergency(message.lines)) {
            return Evidence(ClassificationReason.PUBLIC_SERVICE, ProtectionSignal.SERVICE, true)
        }
        val clauses = message.clauses
        if (hasStructuredReceipt(message.lines) || hasBankingFields(clauses) || hasPostedWalletCredit(message)) {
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
                            !(rule.signal == ProtectionSignal.FINANCIAL && conditionalCredit(message, clause, it)) &&
                            !(rule.reason == ClassificationReason.MOBILE_SERVICE &&
                                OperatorCampaigns.isUndatedGiftActivation(clause, it) && message.hasGiftCampaign &&
                                !EssentialRules.mobileUsage.containsMatchIn(message.lines)) &&
                            !(rule.reason == ClassificationReason.HOSTING_UPDATE && isCampaignRenewal(clause, it)) &&
                            !(rule.reason == ClassificationReason.ACCOUNT_STATUS && isPromotionalRenewal(message, it)) &&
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
                        !(rule.reason == ClassificationReason.FINANCIAL_TRANSACTION &&
                            isFundingInvitation(message, clause, it))
                }
            }) {
                uncertain = Evidence(rule.reason, rule.signal, false)
            }
        }
        if (hasMobileFields(message)) {
            return Evidence(ClassificationReason.MOBILE_SERVICE, ProtectionSignal.SERVICE, true)
        }
        if (TopicBroadcasts.isStandaloneGreeting(clauses)) {
            return Evidence(ClassificationReason.PERSONAL_CONVERSATION, ProtectionSignal.PERSONAL, true)
        }
        if (uncertain == null && clauses.any { clause ->
            EssentialRules.pendingTransfer.findAll(clause).any { transfer ->
                val start = (transfer.range.first - CONDITION_DISTANCE).coerceAtLeast(0)
                val context = clause.substring(start, transfer.range.last + 1)
                val after = clause.substring(transfer.range.last + 1).take(CONDITION_DISTANCE)
                !EssentialRules.conditions.containsMatchIn(context) &&
                    !(followingCondition.containsMatchIn(after) &&
                        message.financialCampaign?.reason == ClassificationReason.CASHBACK_OFFER) &&
                    !(TradingOutreach.isTokenCredit(transfer.value) && message.hasConditionalTradingCredit)
            }
        }) {
            return Evidence(ClassificationReason.FINANCIAL_TRANSACTION, ProtectionSignal.FINANCIAL, false)
        }
        return uncertain
    }

    private fun hasMobileFields(message: ClassificationText): Boolean = with(EssentialRules) {
        val text = message.lines
        if (message.hasDatedCallNotice && hasCompletedDatedCall(text)) return true
        if (completedNetworkSelection.containsMatchIn(text)) return true
        if ("بسته" !in text && "اینترنت" !in text && "سیم" !in text) return false
        message.clauses.any { clause ->
            mobileState.findAll(clause).any { isActual(clause, it) } ||
                datedMobileActivation.findAll(clause).any { isActual(clause, it) } ||
                personalizedMobileExpiry.findAll(clause).any { isActual(clause, it) }
        } ||
            ((mobileExpiryField.containsMatchIn(text) || mobileRenewalStatus.containsMatchIn(text)) &&
                mobileUsage.containsMatchIn(text)) ||
            (mobileUsageWindow.containsMatchIn(text) && mobileUsageRate.containsMatchIn(text)) ||
            (mobileActivation.containsMatchIn(text) && mobileBalanceQuery.containsMatchIn(text))
    }

    private fun hasCompletedDatedCall(text: String): Boolean = with(EssentialRules) {
        val completed = completedCallNotice.findAll(text).take(PromotionRules.MATCH_LIMIT).toList()
        completed.isNotEmpty() && datedCallNotice.findAll(text).take(PromotionRules.MATCH_LIMIT).any { dated ->
            completed.any(dated::overlaps)
        }
    }

    private fun hasBankingFields(clauses: List<String>): Boolean = with(EssentialRules) {
        val balance = clauses.any { bankingBalance.containsMatchIn(it) }
        val account = clauses.any { bankingAccount.containsMatchIn(it) }
        val amount = clauses.any { bankingAmount.containsMatchIn(it) || signedAmount.matches(it) }
        (balance && (amount || account)) ||
            (amount && account && clauses.any(bankingReference::containsMatchIn))
    }

    private enum class ReceiptField { AMOUNT, BALANCE, ACCOUNT, DATE, TIME, REFERENCE }

    private fun hasStructuredReceipt(text: String): Boolean = with(EssentialRules) {
        if ('\n' !in text) return false
        var remaining = 0
        val fields = mutableSetOf<ReceiptField>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (receiptHeading.matches(line)) {
                remaining = 8
                fields.clear()
            } else if (remaining > 0) {
                remaining--
                val field = when {
                    receiptAmount.matches(line) -> ReceiptField.AMOUNT
                    receiptBalance.matches(line) -> ReceiptField.BALANCE
                    receiptAccount.matches(line) -> ReceiptField.ACCOUNT
                    receiptDate.matches(line) -> ReceiptField.DATE
                    receiptTime.matches(line) -> ReceiptField.TIME
                    receiptReference.matches(line) -> ReceiptField.REFERENCE
                    else -> null
                }
                if (field == null) {
                    remaining = 0
                } else {
                    fields += field
                    val identity = ReceiptField.ACCOUNT in fields
                    val recorded = ReceiptField.DATE in fields || ReceiptField.REFERENCE in fields
                    if (ReceiptField.AMOUNT in fields && (identity || recorded) &&
                        (ReceiptField.BALANCE in fields || (identity && recorded))
                    ) return true
                }
            }
        }
        false
    }

    private fun hasPostedWalletCredit(message: ClassificationText): Boolean = with(EssentialRules) {
        val clauses = message.clauses
        if (!walletContext.containsMatchIn(message.lines)) return false
        clauses.indices.any { index ->
            val clause = clauses[index]
            completedWalletCredit.findAll(clause).take(PromotionRules.MATCH_LIMIT).any credit@{ event ->
                val before = clause.substring(0, event.range.first).takeLast(CONDITION_DISTANCE)
                val after = clause.substring(event.range.last + 1).take(CONDITION_DISTANCE)
                if (!isActual(clause, event) || conditionalRewardLead.containsMatchIn(before) ||
                    conditionalRewardTail.containsMatchIn(after)
                ) return@credit false
                val balance = clauses.getOrNull(index + 1)?.takeIf(walletBalance::matches)
                val walletEvent = walletContext.containsMatchIn(event.value)
                val walletRecord = balance != null && walletContext.containsMatchIn(balance)
                if (balance == null && conditionalCredit(message, clause, event)) return@credit false
                walletRecord || (walletEvent && (balance != null || postedWalletAmount.containsMatchIn(event.value) ||
                    directWalletPosting.matches(event.value)))
            }
        }
    }

    private fun isActual(clause: String, evidence: MatchResult): Boolean {
        val start = (evidence.range.first - CONDITION_DISTANCE).coerceAtLeast(0)
        val before = clause.substring(start, evidence.range.first).substringAfterLast('،').substringAfterLast(',')
        val after = clause.substring(evidence.range.last + 1).take(CONDITION_DISTANCE)
        return !EssentialRules.conditions.containsMatchIn(before + evidence.value) && !followingCondition.containsMatchIn(after)
    }

    private fun conditionalCredit(message: ClassificationText, clause: String, evidence: MatchResult): Boolean {
        val after = clause.substring(evidence.range.last + 1).take(CONDITION_DISTANCE)
        val before = clause.substring((evidence.range.first - CONDITION_DISTANCE).coerceAtLeast(0), evidence.range.first)
        val locallyQualified = conditionalRewardTail.containsMatchIn(after) || conditionalRewardLead.containsMatchIn(before)
        if (locallyQualified && creditSubject.containsMatchIn(evidence.value) && !message.hasBankingReference &&
            message.financialCampaign?.reason == ClassificationReason.CASHBACK_OFFER
        ) return true
        return TradingOutreach.isTokenCredit(evidence.value) && message.hasConditionalTradingCredit &&
            TradingOutreach.isClaimedCredit(message.campaignText, clause)
    }

    private fun isCampaignRenewal(clause: String, evidence: MatchResult): Boolean = with(EssentialRules) {
        val start = (evidence.range.first - CONDITION_DISTANCE).coerceAtLeast(0)
        val before = clause.substring(start, evidence.range.first)
        hostingRenewal.containsMatchIn(evidence.value) && !personalHosting.containsMatchIn(evidence.value) &&
            campaignSubject.containsMatchIn(before)
    }

    private fun isFundingInvitation(message: ClassificationText, clause: String, evidence: MatchResult): Boolean {
        if (!balanceCue.matches(evidence.value)) return false
        val after = clause.substring(evidence.range.last + 1).take(CONDITION_DISTANCE)
        if (fundingInvitation.containsMatchIn(after)) return true
        if (numericBalance.containsMatchIn(after)) return false
        val before = clause.substring((evidence.range.first - CONDITION_DISTANCE).coerceAtLeast(0), evidence.range.first)
        if (transferInvitationLead.containsMatchIn(before) && message.hasBalanceTransferReward) return true
        return hypotheticalBalance.containsMatchIn(after) ||
            (promotionalBalance.containsMatchIn(after) &&
            message.financialCampaign?.reason == ClassificationReason.CASHBACK_OFFER) ||
            (balanceConversion.containsMatchIn(after) && !message.hasBankingReference &&
                message.hasBalanceGrowthOffer)
    }

    private fun isPromotionalRenewal(message: ClassificationText, evidence: MatchResult): Boolean =
        genericRenewal.matches(evidence.value) && !renewalStatusAnchor.containsMatchIn(message.lines) &&
            message.hasRenewalOffer

    private const val CONDITION_DISTANCE = 72
    private val followingCondition = Regex(
        """^ +(?:تنها |فقط )?(?:در صورت(?:ی که)?|به شرط(?: اینکه)?|در ازای|به ازای|به محض|با انجام|پس از) """ +
            """(?:هر |اولین )?(?:خرید|ثبت ?نام|عضویت|تمدید|فعال ?سازی|پرداخت)(?![\p{L}\p{N}])""",
    )
    private val creditSubject = ClassificationRules.phrase("""پاداش|اعتبار|هدیه|کیف(?: ?پول)?""")
    private val conditionalRewardTail = Regex(
        """^ *[،,:]? *(?:فقط|تنها|مشروط به) *(?:(?:با|پس از|در صورت) +)?(?:انجام )?""" +
            """(?:اولین|نخستین|هر) (?:خرید|پرداخت|تراکنش)(?![\p{L}\p{N}])""",
    )
    private val conditionalRewardLead = Regex(
        """(?:^|[،,]) *(?:در صورت|به شرط|با|پس از|به ازای) """ +
            """(?:انجام )?(?:(?:اولین|نخستین|هر) (?:خرید|پرداخت|تراکنش|معامله)|ثبت ?نام|فعال ?سازی حساب) *[،,] *$""",
    )
    private val balanceCue = Regex("""(?:مانده|موجودی) (?:حساب|کارت)(?: شما)?""")
    private val numericBalance = Regex("""^ *(?:[:=،] *)?[+\-−]?[0-9]""")
    private val promotionalBalance = Regex(
        """^ *[،,:-]? *(?:فقط تا|تنها تا|با اولین خرید|با هر خرید|مشروط به|پس از فعال ?سازی|(?:را|رو) فعال کن)""",
    )
    private val fundingInvitation = Regex(
        """^[^0-9.!؟؛;]{0,62} (?:را|رو) (?:افزایش (?:بده(?:ید)?|دهید)|شارژ کن(?:ید)?)""",
    )
    private val transferInvitationLead = Regex("""(?:^|[ ،,])با انتقال (?:مبلغی از |بخشی از )?$""")
    private val balanceConversion = Regex(
        """^ *[،,:-]? *(?:می ?تواند|می ?تونه|می ?شود|میشه|(?:را|رو) تبدیل (?:کنید|کن))""" +
            """(?=$|[ ،,])""",
    )
    private val hypotheticalBalance = Regex(
        """^ *[،,:-]? *(?:می ?تواند|می ?تونه) (?:تا )?(?:[2-9]|دو|سه|چند) ?برابر (?:شود|بشود|بشه)""",
    )
    private val genericRenewal = Regex(
        """یاداوری تمدید (?:سرویس|اشتراک|عضویت) (?:شما|تان)|""" +
            """(?:اشتراک|عضویت)(?:ت|تون|تان| شما)? (?:داره|دارد) تموم می ?ش(?:ه|ود)|""" +
            """(?:اشتراک|عضویت)(?:ت|تون|تان| شما)? رو به اتمام(?: است|ه)?""",
    )
    private val renewalStatusAnchor = ClassificationRules.phrase(
        """(?:تاریخ|زمان) (?:پایان|انقضا|اتمام|تمدید)|(?:[0-9]{1,3}|یک|دو|سه) روز باقی ?م(?:انده|ونده)|""" +
            """[0-9]{1,4}[/.-][0-9]{1,2}[/.-][0-9]{1,4}|(?:شماره|شناسه) (?:اشتراک|سفارش|پرداخت)|""" +
            """تمدید خودکار|(?:معتبر|قابل استفاده) تا|(?:تمدید|فعال|لغو) (?:شد|گردید|شده است)""",
    )
}
