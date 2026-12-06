const MIN_TEXT_SCORE: i32 = 6;
const ARCHIVE_SCORE: i32 = 7;
const CONTEXT_WEIGHT: i32 = 1;
const CONTEXT_DISTANCE: usize = 176;
const GENERAL_OFFER_WEIGHT: i32 = 2;
const OFFER_WEIGHT: i32 = 4;
const TERMS_WEIGHT: i32 = 2;

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Part {
    Offer,
    Action,
    Deadline,
    Terms,
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Rule {
    Other,
    Discount,
    ConditionalReward,
    QualifyingPurchase,
    RecurringServiceOffer,
    ActivationInstructions,
    CashbackOffer,
    SurveyInvitation,
    ProductAnnouncement,
    FreeDelivery,
    PurchaseIncentive,
    Campaign,
}

pub struct Cue {
    pub start: usize,
    pub end: usize,
    pub reason: i32,
    pub rule: Rule,
    pub part: Part,
    pub weight: i32,
    pub link_pointer: bool,
}

impl Cue {
    fn near(&self, other: &Self) -> bool {
        let distance = self
            .start
            .saturating_sub(other.end)
            .max(other.start.saturating_sub(self.end));
        (1..=CONTEXT_DISTANCE).contains(&distance)
    }
}

pub enum Evidence {
    Scored {
        offer: i32,
        supporting: Vec<i32>,
        link: bool,
        campaign: bool,
    },
    Discount {
        discount: i32,
        corroborating: i32,
        link: bool,
    },
}

pub fn score(
    offers: &[Cue],
    supporting: &[Cue],
    link_positions: &[usize],
    has_unsubscribe: bool,
) -> Option<Evidence> {
    for offer in offers {
        let linked = corroboration(offer, supporting);
        let text_score = offer.weight + score_of(&linked);
        if text_score < MIN_TEXT_SCORE {
            continue;
        }

        let mut ordered: Vec<_> = linked.iter().copied().chain([offer]).collect();
        ordered.sort_by_key(|cue| cue.start);
        let link = nearby_link(&ordered, link_positions);
        if (offer.rule == Rule::SurveyInvitation && !link)
            || (offer.rule == Rule::ProductAnnouncement && !link && !has_unsubscribe)
        {
            continue;
        }
        let parts: Vec<_> = ordered.iter().map(|cue| cue.part).collect();
        let campaign = campaign_fingerprint(&parts) && (link || has_unsubscribe || linked.len() > 1);
        let score = text_score + if campaign || link { CONTEXT_WEIGHT } else { 0 };
        if score >= ARCHIVE_SCORE {
            return Some(Evidence::Scored {
                offer: offer.reason,
                supporting: linked.iter().map(|cue| cue.reason).collect(),
                link,
                campaign,
            });
        }
    }

    for discount in offers
        .iter()
        .filter(|cue| cue.rule == Rule::Discount && cue.weight == OFFER_WEIGHT)
    {
        for bonus in offers {
            if !discount.near(bonus)
                || !matches!(bonus.rule, Rule::FreeDelivery | Rule::PurchaseIncentive | Rule::Campaign)
            {
                continue;
            }
            let link = nearby_link(&[discount, bonus], link_positions);
            if link || has_unsubscribe {
                return Some(Evidence::Discount {
                    discount: discount.reason,
                    corroborating: bonus.reason,
                    link,
                });
            }
        }
    }
    None
}

pub fn adaptive_offer(offers: &[Cue], supporting: &[Cue]) -> Option<i32> {
    offers
        .iter()
        .find(|offer| {
            offer.weight == OFFER_WEIGHT
                && corroboration(offer, supporting)
                    .iter()
                    .any(|cue| cue.weight >= TERMS_WEIGHT && !cue.link_pointer)
        })
        .map(|cue| cue.reason)
}

fn corroboration<'a>(offer: &Cue, supporting: &'a [Cue]) -> Vec<&'a Cue> {
    let required = match offer.rule {
        Rule::ConditionalReward => Some(Rule::QualifyingPurchase),
        Rule::RecurringServiceOffer => Some(Rule::ActivationInstructions),
        _ => None,
    };
    let general = offer.weight == GENERAL_OFFER_WEIGHT;
    let available: Vec<_> = supporting
        .iter()
        .filter(|cue| offer.reason != cue.reason && offer.near(cue))
        .collect();
    let actions: Vec<_> = available
        .iter()
        .copied()
        .filter(|cue| {
            cue.part == Part::Action
                && required.is_none_or(|rule| cue.rule == rule)
                && (!general || cue.rule != Rule::QualifyingPurchase)
        })
        .collect();
    let action = actions
        .iter()
        .copied()
        .rev()
        .max_by_key(|cue| cue.weight);
    if action.is_none() && (required.is_some() || general || offer.rule == Rule::CashbackOffer) {
        return Vec::new();
    }
    let mut best = compatible_with(&available, action);
    if offer.weight + score_of(&best) >= ARCHIVE_SCORE {
        return best;
    }
    for candidate in actions {
        if action.is_some_and(|first| std::ptr::eq(first, candidate)) {
            continue;
        }
        let alternate = compatible_with(&available, Some(candidate));
        if score_of(&alternate) > score_of(&best) {
            best = alternate;
        }
    }
    best
}

fn compatible_with<'a>(available: &[&'a Cue], action: Option<&'a Cue>) -> Vec<&'a Cue> {
    let deadline = available.iter().copied().find(|cue| {
        cue.part == Part::Deadline && action.is_none_or(|candidate| cue.near(candidate))
    });
    let terms = available.iter().copied().find(|cue| {
        cue.part == Part::Terms
            && action.is_none_or(|candidate| cue.near(candidate))
            && deadline.is_none_or(|candidate| cue.near(candidate))
    });
    [action, deadline, terms].into_iter().flatten().collect()
}

fn score_of(cues: &[&Cue]) -> i32 {
    cues.iter().map(|cue| cue.weight).sum()
}

fn nearby_link(cues: &[&Cue], link_positions: &[usize]) -> bool {
    let Some(start) = cues.iter().map(|cue| cue.start).min() else {
        return false;
    };
    let Some(end) = cues.iter().map(|cue| cue.end).max() else {
        return false;
    };
    let start = start.saturating_sub(CONTEXT_DISTANCE);
    let end = end.saturating_add(CONTEXT_DISTANCE);
    link_positions
        .get(link_positions.partition_point(|&position| position < start))
        .is_some_and(|&position| position <= end)
}

fn campaign_fingerprint(parts: &[Part]) -> bool {
    use Part::{Action, Deadline, Offer, Terms};
    matches!(
        parts,
        [Offer, Action]
            | [Action, Offer]
            | [Offer, Deadline]
            | [Deadline, Offer]
            | [Offer, Terms]
            | [Terms, Offer]
            | [Offer, Deadline, Action]
            | [Deadline, Offer, Action]
            | [Offer, Action, Deadline]
            | [Action, Offer, Deadline]
            | [Offer, Terms, Action]
            | [Terms, Offer, Action]
            | [Offer, Terms, Deadline]
    )
}
