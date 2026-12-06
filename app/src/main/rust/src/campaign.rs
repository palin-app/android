use std::ops::Range;

const MATCH_LIMIT: usize = 24;
const CONTEXT_DISTANCE: usize = 176;
const ARCHIVE_SCORE: u8 = 7;
const LINK: u16 = 0xfffc;

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Route {
    None,
    Purchase,
    Web,
}

#[derive(Clone, Copy)]
pub struct Cue {
    pub pattern: usize,
    pub weight: u8,
}

#[derive(Clone, Copy)]
pub enum Fact {
    BalanceGrowthOffer,
    SignInReward,
    Unsubscribe,
    CampaignDomain,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Match {
    pub reason: u8,
    pub support: u8,
    pub explicit: bool,
}

pub trait Context {
    type Error;
    fn find(&mut self, pattern: usize, text: &[u16], limit: usize) -> Result<Vec<Range<usize>>, Self::Error>;
    fn fact(&mut self, fact: Fact) -> Result<bool, Self::Error>;
}

pub struct Evidence<'a, C> {
    context: &'a mut C,
    text: &'a [u16],
    has_link: bool,
    dial: usize,
    has_dial: Option<bool>,
}

impl<'a, C: Context> Evidence<'a, C> {
    pub fn new(context: &'a mut C, text: &'a [u16], has_link: bool, dial: usize) -> Self {
        Self { context, text, has_link, dial, has_dial: None }
    }

    pub fn fact(&mut self, fact: Fact) -> Result<bool, C::Error> {
        self.context.fact(fact)
    }

    pub fn contains(&mut self, pattern: usize) -> Result<bool, C::Error> {
        self.context.find(pattern, self.text, 1).map(|found| !found.is_empty())
    }

    pub fn matches(&mut self, anchor: Cue, action: Cue, terms: Option<Cue>, route: Route) -> Result<bool, C::Error> {
        if anchor.weight + action.weight + terms.map_or(0, |cue| cue.weight) < ARCHIVE_SCORE {
            return Ok(false);
        }
        if route != Route::None && !self.has_link {
            if route != Route::Purchase {
                return Ok(false);
            }
            let has_dial = match self.has_dial {
                Some(has_dial) => has_dial,
                None => {
                    let has_dial = self.contains(self.dial)?;
                    self.has_dial = Some(has_dial);
                    has_dial
                }
            };
            if !has_dial {
                return Ok(false);
            }
        }

        for matched in self.context.find(anchor.pattern, self.text, MATCH_LIMIT)? {
            let start = matched.start.saturating_sub(CONTEXT_DISTANCE);
            let end = self.text.len().min(matched.end.saturating_add(CONTEXT_DISTANCE));
            let window = &self.text[start..end];
            let subject = matched.start - start..matched.end - start;
            if !self.has_route(window, route)? {
                continue;
            }
            let mut matching_terms = None;
            for cta in self.context.find(action.pattern, window, MATCH_LIMIT)? {
                if !disjoint(&cta, &subject) {
                    continue;
                }
                let Some(terms) = terms else {
                    return Ok(true);
                };
                if matching_terms.is_none() {
                    matching_terms = Some(self.context.find(terms.pattern, window, MATCH_LIMIT)?);
                }
                if matching_terms.as_ref().is_some_and(|spans| {
                    spans.iter().any(|span| disjoint(span, &subject) && disjoint(span, &cta))
                }) {
                    return Ok(true);
                }
            }
        }
        Ok(false)
    }

    fn has_route(&mut self, window: &[u16], route: Route) -> Result<bool, C::Error> {
        if route == Route::None
            || (route == Route::Purchase && !self.context.find(self.dial, window, 1)?.is_empty())
        {
            return Ok(true);
        }
        Ok(window.contains(&LINK) && self.context.fact(Fact::CampaignDomain)?)
    }
}

fn disjoint(left: &Range<usize>, right: &Range<usize>) -> bool {
    left.end <= right.start || right.end <= left.start
}
