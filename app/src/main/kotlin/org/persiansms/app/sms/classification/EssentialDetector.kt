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

    fun isRestorableNotice(message: ClassificationText): Boolean =
        transactionNotice(message) != null || StructuredServiceNotices.detect(message) != null ||
            AccountNotices.detect(message) != null ||
            hasConfirmedFinancialNotice(message, message.clauses) || hasMobileFields(message) ||
            hasRingtoneStatus(message.clauses) || EssentialRules.transactionAlertDestination.containsMatchIn(message.lines)

    fun detect(message: ClassificationText): Evidence? {
        transactionNotice(message)?.let { return Evidence(it, ProtectionSignal.SERVICE, true) }
        StructuredServiceNotices.detect(message)?.let { return Evidence(it, ProtectionSignal.SERVICE, true) }
        AccountNotices.detect(message)?.let {
            val signal = when (it) {
                ClassificationReason.FINANCIAL_TRANSACTION, ClassificationReason.INSTALLMENT_UPDATE -> ProtectionSignal.FINANCIAL
                else -> ProtectionSignal.SERVICE
            }
            return Evidence(it, signal, true)
        }
        if (TopicBroadcasts.isEmergency(message.lines)) {
            return Evidence(ClassificationReason.PUBLIC_SERVICE, ProtectionSignal.SERVICE, true)
        }
        val clauses = message.clauses
        if (hasConfirmedFinancialNotice(message, clauses)) {
            return Evidence(ClassificationReason.FINANCIAL_TRANSACTION, ProtectionSignal.FINANCIAL, true)
        }
        if (EssentialRules.transactionAlertDestination.containsMatchIn(message.lines)) {
            return Evidence(ClassificationReason.ACCOUNT_SECURITY_EVENT, ProtectionSignal.SECURITY, true)
        }
        if (EssentialRules.publicFraud.containsMatchIn(message.lines) &&
            EssentialRules.fraudPrevention.containsMatchIn(message.lines) && !message.hasPublicFraudAdvisory
        ) {
            return Evidence(ClassificationReason.ACCOUNT_SECURITY_EVENT, ProtectionSignal.SECURITY, true)
        }
        if (("بدهی" in message.lines || "قسط" in message.lines) && hasExistingDebt(clauses)) {
            return Evidence(ClassificationReason.INSTALLMENT_UPDATE, ProtectionSignal.FINANCIAL, true)
        }
        if (("قبض" in message.lines || "صورت حساب" in message.lines || "صورتحساب" in message.lines) &&
            hasItemizedBill(clauses)
        ) return Evidence(ClassificationReason.BILLING_UPDATE, ProtectionSignal.SERVICE, true)
        if (("پیشواز" in message.lines || "انتظار" in message.lines) && hasRingtoneStatus(clauses)) {
            return Evidence(ClassificationReason.ACCOUNT_STATUS, ProtectionSignal.SERVICE, true)
        }
        var uncertain: Evidence? = null
        for (rule in EssentialRules.notices) {
            if (clauses.withIndex().any { (index, clause) ->
                if (rule.signal == ProtectionSignal.PERSONAL) {
                    rule.confirmed.findAll(clause).any {
                        (it.value != "کجایی" || !CompactCampaigns.isWebinarPitch(message)) &&
                            !(salesGreeting.matches(it.value) && hasSolicitation(message)) &&
                            !ServiceMarketing.isSalesRhetoric(message, clause, it.value)
                    } &&
                        !message.isRingbackCatalog &&
                        !(rhetoricalPersonal.containsMatchIn(clause) &&
                            (message.linguisticOffer?.reason == ClassificationReason.MEDIA_PROMOTION ||
                                message.linguisticOffer?.reason == ClassificationReason.REGISTRATION_OFFER ||
                                message.framedPromotion?.reason in personalPitchReasons))
                } else {
                    rule.confirmed.findAll(clause).any {
                        isActual(clause, it) &&
                            !(rule.signal == ProtectionSignal.FINANCIAL &&
                                (conditionalCredit(message, clause, it) ||
                                    conditionalAccountCredit(clause, it, clauses.getOrNull(index + 1)) ||
                                    isAdvertisedTransfer(message, it.value))) &&
                            !(rule.reason == ClassificationReason.MOBILE_SERVICE &&
                                OperatorCampaigns.isSalesOnlyStatus(clause, it) && message.hasDirectOperatorOffer) &&
                            !(rule.reason == ClassificationReason.MOBILE_SERVICE &&
                                OperatorCampaigns.isUndatedGiftActivation(clause, it) && message.hasGiftCampaign &&
                                !EssentialRules.mobileUsage.containsMatchIn(message.lines)) &&
                            !(rule.reason == ClassificationReason.HOSTING_UPDATE && isCampaignRenewal(message, clause, it)) &&
                            !(rule.reason == ClassificationReason.ACCOUNT_STATUS && isPromotionalRenewal(message, it)) &&
                            !(rule.reason == ClassificationReason.PUBLIC_SERVICE && advisoryCaseCue.containsMatchIn(it.value) &&
                                message.hasPublicAdvisory && !caseReference.containsMatchIn(message.lines)) &&
                            !(rule.signal == ProtectionSignal.SECURITY && generalSecurityAdvice.containsMatchIn(it.value) &&
                                message.hasPublicFraudAdvisory) &&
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
                            (isFundingInvitation(message, clause, it) || isAdvertisedTransfer(message, it.value) ||
                                (EssentialRules.walletBalance.matches(clause) && message.hasExpiringPurchaseCredit)))
                }
            }) {
                uncertain = Evidence(rule.reason, rule.signal, false)
            }
        }
        if (hasMobileFields(message)) {
            return Evidence(ClassificationReason.MOBILE_SERVICE, ProtectionSignal.SERVICE, true)
        }
        if (TopicBroadcasts.isStandaloneGreeting(clauses) && !hasSolicitation(message)) {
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
                    !(TradingOutreach.isTokenCredit(transfer.value) && message.hasConditionalTradingCredit) &&
                    !isAdvertisedTransfer(message, transfer.value)
            }
        }) {
            return Evidence(ClassificationReason.FINANCIAL_TRANSACTION, ProtectionSignal.FINANCIAL, false)
        }
        return uncertain
    }

    private fun hasConfirmedFinancialNotice(message: ClassificationText, clauses: List<String>): Boolean =
        hasStructuredReceipt(message.lines) || hasBankingFields(clauses) ||
            clauses.any { clause -> EssentialRules.signedBankAgreement.findAll(clause).any { isActual(clause, it) } } ||
            hasCompletedBankPayment(clauses) || hasCompletedPaymentRecord(message.lines) || hasPostedWalletCredit(message)

    private fun hasCompletedPaymentRecord(text: String): Boolean = with(EssentialRules) {
        if (!completedBankPaymentLine.containsMatchIn(text) && !recordedTransactionCost.containsMatchIn(text)) return false
        val lines = text.lines()
        lines.withIndex().any { (index, line) ->
            val paid = completedBankPaymentLine.findAll(line).any { isActual(line, it) }
            val purchased = recordedTransactionCost.findAll(line).any { isActual(line, it) } &&
                lines.subList((index - 2).coerceAtLeast(0), index).any(purchaseAcknowledgment::containsMatchIn)
            if (!paid && !purchased) return@any false
            val fields = lines.subList(index, (index + 5).coerceAtMost(lines.size))
            fields.any(numericBankPaymentReference::containsMatchIn) && fields.any(postedWalletAmount::containsMatchIn) &&
                (paid || fields.any(paymentId::containsMatchIn))
        }
    }

    private fun hasMobileFields(message: ClassificationText): Boolean = with(EssentialRules) {
        val text = message.lines
        if (message.hasDatedCallNotice && hasCompletedDatedCall(text)) return true
        if (completedNetworkSelection.containsMatchIn(text)) return true
        if ("بسته" !in text && "اینترنت" !in text && "دیتا" !in text && "سیم" !in text) return false
        if (numberedSubscriber.containsMatchIn(text) &&
            message.clauses.any { clause -> presentMobileTariff.findAll(clause).any { isActual(clause, it) } }
        ) return true
        message.clauses.withIndex().any { (index, clause) ->
            mobileState.findAll(clause).any { isActual(clause, it) } ||
                mobileGiftDelivery.findAll(clause).any { isActual(clause, it) } ||
                recordedMobileDeadline.findAll(clause).any { isActual(clause, it) } ||
                reservedMobileBundle.findAll(clause).any { isActual(clause, it) } ||
                appliedMobilePackage.findAll(clause).any { isActual(clause, it) } &&
                    message.clauses.subList((index - 1).coerceAtLeast(0), (index + 2).coerceAtMost(message.clauses.size))
                        .any(recordedMobileAllowance::containsMatchIn) ||
                datedMobileActivation.findAll(clause).any { isActual(clause, it) } ||
                personalizedMobileExpiry.findAll(clause).any { isActual(clause, it) } ||
                scheduledPackageExpiry.findAll(clause).any { isActual(clause, it) } ||
                (timedPackageDeadline.containsMatchIn(clause) && datedPackageDeadline.containsMatchIn(clause) &&
                    packageUsageDeadline.findAll(clause).any { isActual(clause, it) }) ||
                hasRecordedPackageAvailability(message.clauses, index, clause) ||
                quantifiedPackageActivation.findAll(clause).any { isActual(clause, it) } ||
                exhaustedTariffLimit.findAll(clause).any { isActual(clause, it) } ||
                (currentMobileTariff.containsMatchIn(clause) &&
                    (tariffAccountDetail.containsMatchIn(clause) ||
                        (message.clauses.getOrNull(index - 1)?.let(tariffAccountDetail::containsMatchIn) == true)))
        } ||
            ((mobileExpiryField.containsMatchIn(text) || mobileRenewalStatus.containsMatchIn(text)) &&
                mobileUsage.containsMatchIn(text)) ||
            (mobileUsageWindow.containsMatchIn(text) && mobileUsageRate.containsMatchIn(text)) ||
            (mobileActivation.containsMatchIn(text) && mobileBalanceQuery.containsMatchIn(text))
    }

    private fun hasCompletedBankPayment(clauses: List<String>): Boolean = with(EssentialRules) {
        clauses.withIndex().any { (index, clause) ->
            if ("پرداخت" !in clause && "تراکنش" !in clause) return@any false
            val nearby = clauses.subList((index - 1).coerceAtLeast(0), (index + 5).coerceAtMost(clauses.size))
            val completed = completedBankPayment.findAll(clause).any { isActual(clause, it) } ||
                (completedServicePayment.findAll(clause).any { isActual(clause, it) } &&
                    nearby.any(postedWalletAmount::containsMatchIn))
            completed && nearby.withIndex().any { (field, line) ->
                numericBankPaymentReference.containsMatchIn(line) ||
                    (bankPaymentReferenceLabel.matches(line) &&
                        nearby.getOrNull(field + 1)?.let(bankPaymentReferenceValue::matches) == true)
            }
        }
    }

    private fun hasRecordedPackageAvailability(clauses: List<String>, index: Int, clause: String): Boolean =
        with(EssentialRules) {
            if ("بسته" !in clause && "اینترنت" !in clause) return false
            val recorded = packageAvailability.findAll(clause).any {
                isActual(clause, it) && !OperatorCampaigns.isSalesOnlyStatus(clause, it)
            } || recordedPackageActivation.findAll(clause).any {
                isActual(clause, it) && !OperatorCampaigns.isSalesOnlyStatus(clause, it)
            }
            recorded && (packageValidityDate.containsMatchIn(clause) || packageUsageTimeField.containsMatchIn(clause) ||
                clauses.getOrNull(index + 1)?.let(packageUsageTimeField::containsMatchIn) == true ||
                clauses.getOrNull(index + 2)?.let(packageUsageTimeField::containsMatchIn) == true)
        }

    private fun hasExistingDebt(clauses: List<String>): Boolean = with(EssentialRules) {
        clauses.withIndex().any { (index, clause) ->
            accountDebt.findAll(clause).any { isActual(clause, it) } &&
                clauses.subList((index - 1).coerceAtLeast(0), (index + 2).coerceAtMost(clauses.size))
                    .any(dueObligation::containsMatchIn)
        }
    }

    private fun hasItemizedBill(clauses: List<String>): Boolean = with(EssentialRules) {
        clauses.withIndex().any { (index, clause) ->
            billingHeader.containsMatchIn(clause) &&
                clauses.subList(index, (index + 8).coerceAtMost(clauses.size)).asSequence()
                    .mapNotNull { billingField.matchEntire(it)?.groupValues?.get(1) }
                    .distinct().take(2).count() == 2
        }
    }

    private fun hasRingtoneStatus(clauses: List<String>): Boolean = with(EssentialRules) {
        clauses.withIndex().any { (index, clause) ->
            if (renewedRingtoneDebit.findAll(clause).any { isActual(clause, it) }) return@any true
            val identity = clauses.subList((index - 2).coerceAtLeast(0), index + 1)
            if (identity.none(ringtoneIdentity::containsMatchIn)) return@any false
            val event = ringtoneEvent.findAll(clause).any { isActual(clause, it) } ||
                ringtoneRenewalCharge.findAll(clause).any { isActual(clause, it) }
            val following = clauses.getOrNull(index + 1)
            (event && (ringtoneTerm.containsMatchIn(clause) || following?.let(ringtoneTerm::containsMatchIn) == true)) ||
                (scheduledRingtoneRenewal.findAll(clause).any { isActual(clause, it) } &&
                    (renewalDebit.findAll(clause).any { isActual(clause, it) } ||
                        following?.let { line -> renewalDebit.findAll(line).any { isActual(line, it) } } == true))
        }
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
        var compactAccountRecord = false
        val fields = mutableSetOf<ReceiptField>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            val heading = receiptHeading.matches(line)
            if (heading || (remaining == 0 && line.length <= 72 && receiptAccountHeading.containsMatchIn(line))) {
                remaining = 8
                compactAccountRecord = !heading
                fields.clear()
            } else if (remaining > 0) {
                remaining--
                val field = when {
                    receiptAmount.matches(line) || compactAccountRecord && fields.isEmpty() &&
                        compactReceiptAmount.matches(line) -> ReceiptField.AMOUNT
                    receiptBalance.matches(line) -> ReceiptField.BALANCE
                    receiptAccount.matches(line) ||
                        (fields.isEmpty() && receiptAccountNumber.matches(line)) ||
                        (compactAccountRecord && compactMaskedAccount.matches(line)) ||
                        (maskedReceiptAccount.matches(line) && line.count(Char::isDigit) >= 2 &&
                            line.count { it in "*x×•#" } >= 2) -> ReceiptField.ACCOUNT
                    receiptDate.matches(line) || compactReceiptDate.matches(line) -> ReceiptField.DATE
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
                        (ReceiptField.BALANCE in fields || (identity && recorded)) &&
                        (!compactAccountRecord || identity && recorded && ReceiptField.BALANCE in fields)
                    ) return true
                }
            }
        }
        false
    }

    private fun hasPostedWalletCredit(message: ClassificationText): Boolean = with(EssentialRules) {
        val clauses = message.clauses
        if (("حساب اعتباری" in message.lines || "اعتبار حساب" in message.lines) &&
            hasRecordedSubscriberCredit(clauses)
        ) return true
        if ("کیف" !in message.lines && "حساب اعتباری" !in message.lines && "حساب کاربری" !in message.lines) return false
        clauses.indices.any { index ->
            val clause = clauses[index]
            val afterClause = clauses.getOrNull(index + 1)
            if (afterClause?.let(currentCreditBalance::matches) == true && postedWalletAmount.containsMatchIn(clause) &&
                postedAccountCredit.findAll(clause).any {
                    isActual(clause, it) && !conditionalAccountCredit(clause, it, afterClause)
                }
            ) return@any true
            completedWalletCredit.findAll(clause).take(PromotionRules.MATCH_LIMIT).any credit@{ event ->
                val before = clause.substring(0, event.range.first).takeLast(CONDITION_DISTANCE)
                val after = clause.substring(event.range.last + 1).take(CONDITION_DISTANCE)
                if (!isActual(clause, event) || conditionalRewardLead.containsMatchIn(before) ||
                    conditionalRewardTail.containsMatchIn(after) || conditionalAccountCredit(clause, event, afterClause)
                ) return@credit false
                val balance = afterClause?.takeIf(walletBalance::matches)
                val walletEvent = walletContext.containsMatchIn(event.value)
                val walletRecord = balance != null && walletContext.containsMatchIn(balance)
                if (balance == null && conditionalCredit(message, clause, event)) return@credit false
                walletRecord || (walletEvent && (balance != null || postedWalletAmount.containsMatchIn(event.value) ||
                    directWalletPosting.matches(event.value)))
            }
        }
    }

    private fun hasRecordedSubscriberCredit(clauses: List<String>): Boolean = with(EssentialRules) {
        clauses.indices.any { index ->
            val clause = clauses[index]
            val subscriber = numberedSubscriber.find(clause) ?: return@any false
            val posting = clause.substring(subscriber.range.last + 1).trimStart(' ', '،', ',', ':', '：')
            if (posting.isNotEmpty()) return@any subscriberCreditWithAmount.matches(posting)
            val before = clauses.getOrNull(index - 1).orEmpty()
            val after = clauses.getOrNull(index + 1).orEmpty()
            subscriberCreditWithAmount.matches(after) || subscriberCreditWithAmount.matches(before) ||
                (purchaseThanks.containsMatchIn(after) &&
                    clauses.getOrNull(index + 2)?.let(subscriberCreditWithAmount::matches) == true) ||
                (subscriberCreditAmount.matches(before) && subscriberCreditPosting.matches(after)) ||
                (subscriberCreditPosting.matches(after) &&
                    clauses.getOrNull(index + 2)?.let(subscriberCreditAmount::matches) == true)
        }
    }

    private fun conditionalAccountCredit(clause: String, evidence: MatchResult, following: String?): Boolean {
        val nearby = clause.substring(
            (evidence.range.first - CONDITION_DISTANCE).coerceAtLeast(0),
            (evidence.range.last + 1 + CONDITION_DISTANCE).coerceAtMost(clause.length),
        )
        if (!creditSubject.containsMatchIn(nearby)) return false
        return EssentialRules.unclaimedCredit.containsMatchIn(nearby) ||
            following?.let(EssentialRules.linkedUnclaimedCredit::containsMatchIn) == true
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

    private fun isCampaignRenewal(message: ClassificationText, clause: String, evidence: MatchResult): Boolean = with(EssentialRules) {
        val start = (evidence.range.first - CONDITION_DISTANCE).coerceAtLeast(0)
        val before = clause.substring(start, evidence.range.first)
        !personalHosting.containsMatchIn(evidence.value) &&
            (hostingRenewal.containsMatchIn(evidence.value) && campaignSubject.containsMatchIn(before) ||
                newHostingAvailability.containsMatchIn(evidence.value) &&
                    (message.hasHostingSale || message.messageIntent.sellsHosting()))
    }

    private fun isAdvertisedTransfer(message: ClassificationText, value: String): Boolean =
        weakCreditClaim.containsMatchIn(value) && !message.hasBankingReference &&
            (message.hasReferralPitch || message.messageIntent.advertisesReferral()) &&
            !EssentialRules.walletBalance.containsMatchIn(message.lines)

    private fun hasSolicitation(message: ClassificationText): Boolean =
        message.hasComparativeOffer || message.linguisticOffer?.let {
            it.explicit || it.reason in personalPitchReasons
        } == true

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
    private val salesGreeting = Regex("""(?:سلام|خوبی|چطوری|حالت چطوره|کجایی)""")
    private val personalPitchReasons = setOf(
        ClassificationReason.REGISTRATION_OFFER, ClassificationReason.MEDIA_PROMOTION,
        ClassificationReason.SERVICE_SOLICITATION, ClassificationReason.COMPARATIVE_OFFER,
    )
    private val rhetoricalPersonal = ClassificationRules.phrase(
        """(?:رسیدی|کجایی|بیا|بهت|برات|بگیری|بفرست)""",
    )
    private val generalSecurityAdvice = ClassificationRules.phrase("""(?:برای|جهت) حفظ امنیت|دسترسی غیر ?مجاز به حساب""")
    private val newHostingAvailability = ClassificationRules.phrase("""(?:فعال|ارایه|معرفی) (?:شد|گردید|شده)""")
    private val weakCreditClaim = ClassificationRules.phrase(
        """(?:به حساب|موجودی حساب|مانده حساب|واریز|واریزی|اعتبار دعوت|پاداش)""",
    )
    private val advisoryCaseCue = ClassificationRules.phrase("""پرونده قضایی|اظهارنامه(?: مالیاتی)?|دادخواست""")
    private val caseReference = ClassificationRules.phrase(
        """(?:شماره|کد|شناسه) (?:ابلاغیه|دادخواست|پرونده|پیگیری) *[:=：]? *[0-9]{5,24}|پرونده (?:شما|تان)""",
    )
    private val followingCondition = Regex(
        """^ +(?:تنها |فقط )?(?:در صورت(?:ی که)?|به شرط(?: اینکه)?|در ازای|به ازای|به محض|با انجام|پس از) """ +
            """(?:هر |اولین )?(?:خرید|ثبت ?نام|عضویت|تمدید|فعال ?سازی|پرداخت)(?![\p{L}\p{N}])""",
    )
    private val creditSubject = ClassificationRules.phrase("""پاداش|اعتبار|هدیه|کیف(?: ?پول)?|حساب اعتباری""")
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
