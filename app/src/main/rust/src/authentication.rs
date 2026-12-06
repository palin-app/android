use std::ops::Range;

const MAX_GAP: usize = 48;
const MAX_CANDIDATES: usize = 32;
const LF: u16 = b'\n' as u16;

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Rule {
    Code,
    ExplicitLabel,
    GenericLabel,
    CodeLabel,
    ActivationCode,
    DialingInstructions,
    OtherLabel,
    UnrelatedNumber(usize),
    ForwardLink,
    BackwardLink,
    AmountPrefix,
    AmountSuffix,
    NumericUnit,
    CommercialPurpose,
    RetrieverHash,
    OriginalDigits,
}

pub trait Matching {
    type Error;

    fn find(
        &mut self,
        rule: Rule,
        text: &[u16],
        limit: usize,
    ) -> Result<Vec<Range<usize>>, Self::Error>;

    fn whole(&mut self, rule: Rule, text: &[u16]) -> Result<bool, Self::Error>;
    fn at(&mut self, rule: Rule, text: &[u16], start: usize) -> Result<bool, Self::Error>;
    fn is_space(&self, unit: u16) -> bool;
    fn is_letter(&self, unit: u16) -> bool;
    fn is_digit(&self, unit: u16) -> bool;

    fn contains(&mut self, rule: Rule, text: &[u16]) -> Result<bool, Self::Error> {
        self.find(rule, text, 1).map(|found| !found.is_empty())
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Reason {
    StandaloneNumber,
    Context,
    Retriever,
    Ambiguous,
}

#[derive(Debug, PartialEq, Eq)]
pub struct Authentication {
    pub reason: Reason,
    pub code: Option<Range<usize>>,
}

pub fn detect<M: Matching>(
    matcher: &mut M,
    text: &[u16],
    unrelated_rule_count: usize,
    retriever: impl FnOnce(&mut M) -> Result<(bool, bool), M::Error>,
    mut purchase_voucher: impl FnMut(&mut M, &Range<usize>) -> Result<bool, M::Error>,
) -> Result<Option<Authentication>, M::Error> {
    if matcher.whole(Rule::Code, trim(matcher, text))? {
        return Ok(Some(Authentication {
            reason: Reason::StandaloneNumber,
            code: None,
        }));
    }

    let mut explicit = Vec::new();
    for label in matcher.find(Rule::ExplicitLabel, text, usize::MAX)? {
        if matcher.whole(Rule::ActivationCode, &text[label.clone()])?
            && matcher.at(Rule::DialingInstructions, text, label.end)?
        {
            continue;
        }
        explicit.push(label);
    }
    let mut generic = matcher.find(Rule::GenericLabel, text, usize::MAX)?;
    generic.extend(matcher.find(Rule::CodeLabel, text, usize::MAX)?);
    let (has_hash, has_prefix) = retriever(matcher)?;
    let unclear = !explicit.is_empty() || has_hash;
    if !unclear && generic.is_empty() {
        return Ok(None);
    }
    let numbers = matcher.find(Rule::Code, text, MAX_CANDIDATES + 1)?;
    if numbers.is_empty() || numbers.len() > MAX_CANDIDATES {
        return Ok(unresolved(unclear || numbers.len() > MAX_CANDIDATES));
    }
    let foreign = matcher.find(Rule::OtherLabel, text, usize::MAX)?;
    let mut excluded = Vec::new();
    for rule in 0..unrelated_rule_count {
        excluded.extend(matcher.find(Rule::UnrelatedNumber(rule), text, usize::MAX)?);
    }
    let mut candidates = Vec::new();
    for number in &numbers {
        if excluded.iter().any(|span| overlaps(span, number))
            || has_numeric_unit(matcher, text, number)?
            || has_foreign_label(matcher, text, number, &numbers, &foreign, &explicit)?
        {
            continue;
        }
        candidates.push(number);
    }
    if candidates.is_empty() {
        return Ok(unresolved(unclear));
    }

    let mut codes = Vec::new();
    for &number in &candidates {
        for label in &explicit {
            if linked(matcher, text, label, number)?
                || near_explicit_label(matcher, text, label, number)?
            {
                codes.push(number);
                break;
            }
        }
    }
    if !codes.is_empty() {
        return Ok(Some(resolve(text, &codes, Reason::Context)));
    }

    generic.retain(|label| !foreign.iter().any(|span| overlaps(span, label)));
    for &number in &candidates {
        if has_link(matcher, text, &generic, number)?
            && !has_commercial_purpose(matcher, text, number)?
            && !purchase_voucher(matcher, number)?
        {
            codes.push(number);
        }
    }
    if !codes.is_empty() {
        return Ok(Some(resolve(text, &codes, Reason::Context)));
    }

    if has_hash {
        for &number in &candidates {
            if !has_commercial_purpose(matcher, text, number)?
                && (is_code_line(matcher, text, number)
                    || (has_prefix
                        && candidates.len() == 1
                        && has_hash_after(matcher, &text[number.end..])?))
            {
                codes.push(number);
            }
        }
        if !codes.is_empty() {
            return Ok(Some(resolve(text, &codes, Reason::Retriever)));
        }
    }
    Ok(unresolved(unclear))
}

fn resolve(text: &[u16], codes: &[&Range<usize>], reason: Reason) -> Authentication {
    if let Some(first) = codes.first()
        && codes.iter().all(|other| text[(**other).clone()] == text[(**first).clone()])
    {
        return Authentication { reason, code: Some((**first).clone()) };
    }
    Authentication { reason: Reason::Ambiguous, code: None }
}

fn unresolved(unclear: bool) -> Option<Authentication> {
    unclear.then_some(Authentication { reason: Reason::Ambiguous, code: None })
}

fn overlaps(left: &Range<usize>, right: &Range<usize>) -> bool {
    left.start < right.end && right.start < left.end
}

fn has_link<M: Matching>(
    matcher: &mut M,
    text: &[u16],
    labels: &[Range<usize>],
    number: &Range<usize>,
) -> Result<bool, M::Error> {
    for label in labels {
        if linked(matcher, text, label, number)? {
            return Ok(true);
        }
    }
    Ok(false)
}

fn has_foreign_label<M: Matching>(
    matcher: &mut M,
    text: &[u16],
    number: &Range<usize>,
    numbers: &[Range<usize>],
    foreign: &[Range<usize>],
    explicit: &[Range<usize>],
) -> Result<bool, M::Error> {
    'foreign: for label in foreign {
        if follows(matcher, text, label, number)? {
            return Ok(true);
        }
        let Some(gap) = gap_between(text, number, label) else {
            continue;
        };
        if gap.iter().any(|&unit| unit == LF || sentence_end(unit))
            || !matcher.whole(Rule::BackwardLink, gap)?
        {
            continue;
        }
        for other in numbers {
            if follows(matcher, text, label, other)? {
                continue 'foreign;
            }
        }
        if !gap.iter().any(|&unit| matcher.is_letter(unit)) {
            for label in explicit {
                if follows(matcher, text, label, number)? {
                    continue 'foreign;
                }
            }
        }
        return Ok(true);
    }
    Ok(false)
}

fn linked<M: Matching>(
    matcher: &mut M,
    text: &[u16],
    label: &Range<usize>,
    number: &Range<usize>,
) -> Result<bool, M::Error> {
    if follows(matcher, text, label, number)? {
        return Ok(true);
    }
    match gap_between(text, number, label) {
        Some(gap) => matcher.whole(Rule::BackwardLink, gap),
        None => Ok(false),
    }
}

fn follows<M: Matching>(
    matcher: &mut M,
    text: &[u16],
    label: &Range<usize>,
    number: &Range<usize>,
) -> Result<bool, M::Error> {
    match gap_between(text, label, number) {
        Some(gap) => matcher.whole(Rule::ForwardLink, gap),
        None => Ok(false),
    }
}

fn gap_between<'a>(text: &'a [u16], left: &Range<usize>, right: &Range<usize>) -> Option<&'a [u16]> {
    let distance = right.start.checked_sub(left.end)?;
    (distance <= MAX_GAP).then(|| &text[left.end..right.start])
}

fn near_explicit_label<M: Matching>(
    matcher: &mut M,
    text: &[u16],
    label: &Range<usize>,
    number: &Range<usize>,
) -> Result<bool, M::Error> {
    let Some(gap) = gap_between(text, label, number) else {
        return Ok(false);
    };
    if !(trim_end(matcher, gap).last() == Some(&u16::from(b':'))
        || (gap.contains(&LF) && is_code_line(matcher, text, number)))
        || gap.iter().filter(|&&unit| unit == LF).take(2).count() > 1
        || gap.iter().any(|&unit| matcher.is_digit(unit) || sentence_end(unit))
    {
        return Ok(false);
    }
    Ok(!matcher.contains(Rule::OtherLabel, gap)?)
}

fn has_numeric_unit<M: Matching>(
    matcher: &mut M,
    text: &[u16],
    number: &Range<usize>,
) -> Result<bool, M::Error> {
    let window = number_window(text, number);
    let before = trim_end(matcher, &text[window.start..number.start]);
    let after = trim_start(matcher, &text[number.end..window.end]);
    Ok(matcher.contains(Rule::AmountPrefix, before)?
        || matcher.at(Rule::AmountSuffix, after, 0)?
        || matcher.at(Rule::NumericUnit, after, 0)?)
}

fn has_commercial_purpose<M: Matching>(
    matcher: &mut M,
    text: &[u16],
    number: &Range<usize>,
) -> Result<bool, M::Error> {
    matcher.contains(Rule::CommercialPurpose, &text[number_window(text, number)])
}

fn number_window(text: &[u16], number: &Range<usize>) -> Range<usize> {
    let line = containing_line(text, number);
    line.start.max(number.start.saturating_sub(MAX_GAP))..line.end.min(number.end + MAX_GAP)
}

fn containing_line(text: &[u16], number: &Range<usize>) -> Range<usize> {
    let start = text[..number.start].iter().rposition(|&unit| unit == LF).map_or(0, |index| index + 1);
    let end = text[number.end..].iter().position(|&unit| unit == LF).map_or(text.len(), |index| number.end + index);
    start..end
}

fn is_code_line<M: Matching>(matcher: &M, text: &[u16], number: &Range<usize>) -> bool {
    trim(matcher, &text[containing_line(text, number)]) == &text[number.clone()]
}

fn has_hash_after<M: Matching>(matcher: &mut M, tail: &[u16]) -> Result<bool, M::Error> {
    if !tail.contains(&LF) {
        return Ok(false);
    }
    let trimmed = trim_end(matcher, tail);
    let start = trimmed.iter().rposition(|&unit| unit == LF).map_or(0, |index| index + 1);
    matcher.whole(Rule::RetrieverHash, trim(matcher, &trimmed[start..]))
}

fn trim<'a, M: Matching>(matcher: &M, text: &'a [u16]) -> &'a [u16] {
    trim_end(matcher, trim_start(matcher, text))
}

fn trim_start<'a, M: Matching>(matcher: &M, text: &'a [u16]) -> &'a [u16] {
    let start = text.iter().position(|&unit| !matcher.is_space(unit)).unwrap_or(text.len());
    &text[start..]
}

fn trim_end<'a, M: Matching>(matcher: &M, text: &'a [u16]) -> &'a [u16] {
    let end = text.iter().rposition(|&unit| !matcher.is_space(unit)).map_or(0, |index| index + 1);
    &text[..end]
}

fn sentence_end(unit: u16) -> bool {
    matches!(unit, 0x002e | 0x0021 | 0x003f | 0x061f | 0x061b | 0x003b)
}
