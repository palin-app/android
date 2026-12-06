use std::ops::Range;

const CONDITION_DISTANCE: usize = 72;
const MATCH_LIMIT: usize = 24;

#[derive(Clone, Copy, PartialEq, Eq)]
pub struct Reason(pub u8);

pub const FINANCIAL_TRANSACTION: Reason = Reason(4);
pub const ACCOUNT_SECURITY_EVENT: Reason = Reason(5);
pub const MOBILE_SERVICE: Reason = Reason(6);
pub const ORDER_UPDATE: Reason = Reason(7);
pub const BILLING_UPDATE: Reason = Reason(8);
pub const HOSTING_UPDATE: Reason = Reason(9);
pub const SUPPORT_UPDATE: Reason = Reason(10);
pub const PUBLIC_SERVICE: Reason = Reason(11);
pub const ACCOUNT_STATUS: Reason = Reason(12);

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Signal {
    Financial,
    Security,
    Service,
    Personal,
}

#[derive(Clone, Copy)]
pub struct Evidence {
    pub reason: Reason,
    pub signal: Signal,
    pub confirmed: bool,
}

#[derive(Clone, Copy)]
pub enum Rule {
    InvoiceAmount,
    InvoicePayment,
    SupportIncident,
    SupportCompensation,
    PurchaseThanks,
    PersonalizedReferral,
    AssignedCode,
    PublicFraud,
    FraudPrevention,
    NumberedTitle,
    MobileUsage,
    PendingTransfer,
    Conditions,
    FollowingCondition,
    CompletedNetworkSelection,
    MobileState,
    DatedMobileActivation,
    PersonalizedMobileExpiry,
    MobileExpiryField,
    MobileRenewalStatus,
    MobileUsageWindow,
    MobileUsageRate,
    MobileActivation,
    MobileBalanceQuery,
    CompletedCallNotice,
    DatedCallNotice,
    BankingBalance,
    BankingAccount,
    BankingAmount,
    SignedAmount,
    BankingReference,
    CreditSubject,
    ConditionalRewardTail,
    ConditionalRewardLead,
    HostingRenewal,
    PersonalHosting,
    CampaignSubject,
    BalanceCue,
    FundingInvitation,
    NumericBalance,
    TransferInvitationLead,
    PromotionalBalance,
    BalanceConversion,
    GenericRenewal,
    RenewalStatusAnchor,
    ConfirmedNotice(usize),
    UncertainNotice(usize),
}

#[derive(Clone, Copy)]
pub enum Fact {
    Emergency,
    RingbackCatalog,
    WebinarPitch,
    GiftCampaign,
    FinancialCashbackOffer,
    ConditionalTradingCredit,
    DatedCallNotice,
    SignInReward,
    BankingReference,
    BalanceTransferReward,
    BalanceGrowthOffer,
    RenewalOffer,
}

pub struct Notice {
    pub reason: Reason,
    pub signal: Signal,
    pub has_uncertain: bool,
}

pub trait Context {
    type Error;
    fn find(&mut self, rule: Rule, text: &[u16], limit: usize) -> Result<Vec<Range<usize>>, Self::Error>;
    fn whole(&mut self, rule: Rule, text: &[u16]) -> Result<bool, Self::Error>;
    fn fact(&mut self, fact: Fact) -> Result<bool, Self::Error>;
    fn is_token_credit(&mut self, value: &[u16]) -> Result<bool, Self::Error>;
    fn is_bill_teaser(&mut self, value: &[u16]) -> Result<bool, Self::Error>;
    fn is_undated_gift_activation(&mut self, clause: &[u16], evidence: &Range<usize>) -> Result<bool, Self::Error>;

    fn has(&mut self, rule: Rule, text: &[u16]) -> Result<bool, Self::Error> {
        self.find(rule, text, 1).map(|spans| !spans.is_empty())
    }
}

pub fn transaction_notice<C: Context>(
    ctx: &mut C,
    lines: &[u16],
    text_with_links: &[u16],
) -> Result<Option<Reason>, C::Error> {
    use Rule::*;
    if ctx.has(InvoiceAmount, lines)? && ctx.has(InvoicePayment, text_with_links)? {
        return Ok(Some(BILLING_UPDATE));
    }
    if ctx.has(SupportIncident, lines)? && ctx.has(SupportCompensation, lines)? {
        return Ok(Some(SUPPORT_UPDATE));
    }
    if ctx.has(PurchaseThanks, lines)? && ctx.has(PersonalizedReferral, lines)? && ctx.has(AssignedCode, lines)? {
        return Ok(Some(ORDER_UPDATE));
    }
    Ok(None)
}

pub fn detect<C: Context>(
    ctx: &mut C,
    lines: &[u16],
    text_with_links: &[u16],
    clauses: &[&[u16]],
    notices: &[Notice],
) -> Result<Option<Evidence>, C::Error> {
    use Rule::*;
    if let Some(reason) = transaction_notice(ctx, lines, text_with_links)? {
        return Ok(Some(Evidence { reason, signal: Signal::Service, confirmed: true }));
    }
    if ctx.fact(Fact::Emergency)? {
        return Ok(Some(Evidence { reason: PUBLIC_SERVICE, signal: Signal::Service, confirmed: true }));
    }
    if banking_fields(ctx, clauses)? {
        return Ok(Some(Evidence { reason: FINANCIAL_TRANSACTION, signal: Signal::Financial, confirmed: true }));
    }
    if ctx.has(PublicFraud, lines)? && ctx.has(FraudPrevention, lines)? {
        return Ok(Some(Evidence { reason: ACCOUNT_SECURITY_EVENT, signal: Signal::Security, confirmed: true }));
    }

    let mut uncertain = None;
    for (index, notice) in notices.iter().enumerate() {
        for &clause in clauses {
            if confirmed_notice(ctx, lines, clause, notice, index)? {
                return Ok(Some(Evidence { reason: notice.reason, signal: notice.signal, confirmed: true }));
            }
        }
        if uncertain.is_some() || !notice.has_uncertain {
            continue;
        }
        'clauses: for &clause in clauses {
            for span in ctx.find(UncertainNotice(index), clause, usize::MAX)? {
                if actual(ctx, clause, &span)?
                    && !(notice.reason == FINANCIAL_TRANSACTION && funding_invitation(ctx, clause, &span)?)
                {
                    uncertain = Some(Evidence { reason: notice.reason, signal: notice.signal, confirmed: false });
                    break 'clauses;
                }
            }
        }
    }

    if mobile_fields(ctx, lines, clauses)? {
        return Ok(Some(Evidence { reason: MOBILE_SERVICE, signal: Signal::Service, confirmed: true }));
    }
    if uncertain.is_none() {
        for &clause in clauses {
            for span in ctx.find(PendingTransfer, clause, usize::MAX)? {
                let context = &clause[span.start.saturating_sub(CONDITION_DISTANCE)..span.end];
                if !ctx.has(Conditions, context)?
                    && !(ctx.has(FollowingCondition, after(clause, &span))? && ctx.fact(Fact::FinancialCashbackOffer)?)
                    && !(ctx.is_token_credit(&clause[span.clone()])? && ctx.fact(Fact::ConditionalTradingCredit)?)
                {
                    return Ok(Some(Evidence { reason: FINANCIAL_TRANSACTION, signal: Signal::Financial, confirmed: false }));
                }
            }
        }
    }
    Ok(uncertain)
}

fn confirmed_notice<C: Context>(
    ctx: &mut C,
    lines: &[u16],
    clause: &[u16],
    notice: &Notice,
    index: usize,
) -> Result<bool, C::Error> {
    use Rule::*;
    for span in ctx.find(ConfirmedNotice(index), clause, usize::MAX)? {
        let value = &clause[span.clone()];
        if notice.signal == Signal::Personal {
            if !value.iter().copied().eq("کجایی".encode_utf16()) || !ctx.fact(Fact::WebinarPitch)? {
                return Ok(!(ctx.has(NumberedTitle, clause)? && ctx.fact(Fact::RingbackCatalog)?));
            }
            continue;
        }
        if !actual(ctx, clause, &span)?
            || (notice.signal == Signal::Financial && conditional_credit(ctx, clause, &span)?)
            || (notice.reason == MOBILE_SERVICE
                && ctx.is_undated_gift_activation(clause, &span)?
                && ctx.fact(Fact::GiftCampaign)?
                && !ctx.has(MobileUsage, lines)?)
            || (notice.reason == HOSTING_UPDATE
                && ctx.has(HostingRenewal, value)?
                && !ctx.has(PersonalHosting, value)?
                && ctx.has(CampaignSubject, before(clause, &span))?)
            || (notice.reason == ACCOUNT_STATUS
                && ctx.whole(GenericRenewal, value)?
                && !ctx.has(RenewalStatusAnchor, lines)?
                && ctx.fact(Fact::RenewalOffer)?)
            || (notice.reason == BILLING_UPDATE && ctx.is_bill_teaser(value)?)
        {
            continue;
        }
        return Ok(true);
    }
    Ok(false)
}

fn mobile_fields<C: Context>(ctx: &mut C, lines: &[u16], clauses: &[&[u16]]) -> Result<bool, C::Error> {
    use Rule::*;
    if ctx.fact(Fact::DatedCallNotice)? && (completed_dated_call(ctx, lines)? || ctx.fact(Fact::SignInReward)?) {
        return Ok(true);
    }
    if ctx.has(CompletedNetworkSelection, lines)? {
        return Ok(true);
    }
    if !["بسته", "اینترنت", "سیم"].iter().any(|needle| {
        let needle: Vec<_> = needle.encode_utf16().collect();
        lines.windows(needle.len()).any(|window| window == needle)
    }) {
        return Ok(false);
    }
    for &clause in clauses {
        for rule in [MobileState, DatedMobileActivation, PersonalizedMobileExpiry] {
            for span in ctx.find(rule, clause, usize::MAX)? {
                if actual(ctx, clause, &span)? {
                    return Ok(true);
                }
            }
        }
    }
    Ok(((ctx.has(MobileExpiryField, lines)? || ctx.has(MobileRenewalStatus, lines)?) && ctx.has(MobileUsage, lines)?)
        || (ctx.has(MobileUsageWindow, lines)? && ctx.has(MobileUsageRate, lines)?)
        || (ctx.has(MobileActivation, lines)? && ctx.has(MobileBalanceQuery, lines)?))
}

fn completed_dated_call<C: Context>(ctx: &mut C, text: &[u16]) -> Result<bool, C::Error> {
    let completed = ctx.find(Rule::CompletedCallNotice, text, MATCH_LIMIT)?;
    if completed.is_empty() {
        return Ok(false);
    }
    let dated = ctx.find(Rule::DatedCallNotice, text, MATCH_LIMIT)?;
    Ok(dated.iter().any(|span| completed.iter().any(|other| span.start < other.end && other.start < span.end)))
}

fn banking_fields<C: Context>(ctx: &mut C, clauses: &[&[u16]]) -> Result<bool, C::Error> {
    use Rule::*;
    let balance = has_in_any(ctx, BankingBalance, clauses)?;
    let account = has_in_any(ctx, BankingAccount, clauses)?;
    let mut amount = false;
    for &clause in clauses {
        if ctx.has(BankingAmount, clause)? || ctx.whole(SignedAmount, clause)? {
            amount = true;
            break;
        }
    }
    Ok((balance && (amount || account)) || (amount && account && has_in_any(ctx, BankingReference, clauses)?))
}

fn has_in_any<C: Context>(ctx: &mut C, rule: Rule, clauses: &[&[u16]]) -> Result<bool, C::Error> {
    for &clause in clauses {
        if ctx.has(rule, clause)? {
            return Ok(true);
        }
    }
    Ok(false)
}

fn actual<C: Context>(ctx: &mut C, clause: &[u16], evidence: &Range<usize>) -> Result<bool, C::Error> {
    let prefix = before(clause, evidence);
    let skipped = prefix.iter().rposition(|&unit| matches!(unit, 0x060c | 0x002c)).map_or(0, |index| index + 1);
    let start = evidence.start - prefix.len() + skipped;
    Ok(!ctx.has(Rule::Conditions, &clause[start..evidence.end])?
        && !ctx.has(Rule::FollowingCondition, after(clause, evidence))?)
}

fn conditional_credit<C: Context>(ctx: &mut C, clause: &[u16], evidence: &Range<usize>) -> Result<bool, C::Error> {
    use Rule::*;
    let value = &clause[evidence.clone()];
    if ctx.is_token_credit(value)? && ctx.fact(Fact::ConditionalTradingCredit)? {
        return Ok(true);
    }
    Ok((ctx.has(ConditionalRewardTail, after(clause, evidence))?
        || ctx.has(ConditionalRewardLead, before(clause, evidence))?)
        && ctx.has(CreditSubject, value)?
        && !ctx.fact(Fact::BankingReference)?
        && ctx.fact(Fact::FinancialCashbackOffer)?)
}

fn funding_invitation<C: Context>(ctx: &mut C, clause: &[u16], evidence: &Range<usize>) -> Result<bool, C::Error> {
    use Rule::*;
    if !ctx.whole(BalanceCue, &clause[evidence.clone()])? {
        return Ok(false);
    }
    let tail = after(clause, evidence);
    if ctx.has(FundingInvitation, tail)? {
        return Ok(true);
    }
    if ctx.has(NumericBalance, tail)? {
        return Ok(false);
    }
    if ctx.has(TransferInvitationLead, before(clause, evidence))? && ctx.fact(Fact::BalanceTransferReward)? {
        return Ok(true);
    }
    Ok((ctx.has(PromotionalBalance, tail)? && ctx.fact(Fact::FinancialCashbackOffer)?)
        || (ctx.has(BalanceConversion, tail)? && !ctx.fact(Fact::BankingReference)? && ctx.fact(Fact::BalanceGrowthOffer)?))
}

fn before<'a>(text: &'a [u16], span: &Range<usize>) -> &'a [u16] {
    &text[span.start.saturating_sub(CONDITION_DISTANCE)..span.start]
}

fn after<'a>(text: &'a [u16], span: &Range<usize>) -> &'a [u16] {
    &text[span.end..text.len().min(span.end.saturating_add(CONDITION_DISTANCE))]
}
