use crate::authentication::{Matching, Rule};
use crate::authentication_patterns::PATTERNS;
use jni::JNIEnv;
use jni::errors::{Error, Result};
use jni::objects::{GlobalRef, JObject, JValue};
use std::ops::Range;
use std::sync::OnceLock;

static AUTHENTICATION_PATTERNS: OnceLock<Vec<GlobalRef>> = OnceLock::new();

pub struct AndroidPatterns<'env, 'local> {
    env: &'env mut JNIEnv<'local>,
    character_classes: &'env [u8; 65536],
    patterns: &'static [GlobalRef],
}

impl<'env, 'local> AndroidPatterns<'env, 'local> {
    pub fn new(env: &'env mut JNIEnv<'local>, character_classes: &'env [u8; 65536]) -> Result<Self> {
        let patterns = match AUTHENTICATION_PATTERNS.get() {
            Some(existing) => existing,
            None => {
                let patterns = env.with_local_frame(4, |env| {
                    PATTERNS
                        .iter()
                        .map(|&(expression, flags)| {
                            let expression = env.auto_local(env.new_string(expression)?);
                            let pattern = env.call_static_method(
                                "java/util/regex/Pattern",
                                "compile",
                                "(Ljava/lang/String;I)Ljava/util/regex/Pattern;",
                                &[JValue::Object(expression.as_ref()), JValue::Int(flags)],
                            )?.l()?;
                            env.new_global_ref(env.auto_local(pattern).as_ref())
                        })
                        .collect::<Result<Vec<_>>>()
                })?;
                AUTHENTICATION_PATTERNS.get_or_init(|| patterns)
            }
        };
        Ok(Self { env, character_classes, patterns })
    }

    pub fn callback(&mut self, input: &JObject<'_>, name: &str, signature: &str, args: &[JValue<'_, '_>]) -> Result<i32> {
        self.env.call_method(input, name, signature, args)?.i()
    }

    fn with_matcher<T>(
        &mut self,
        rule: Rule,
        text: &[u16],
        work: impl FnOnce(&mut JNIEnv<'_>, &JObject<'_>) -> Result<T>,
    ) -> Result<T> {
        let pattern = self.patterns.get(pattern_index(rule)).ok_or_else(invalid_range)?;
        let size = i32::try_from(text.len()).map_err(|_| invalid_range())?;
        self.env.with_local_frame(8, |env| {
            let chars = env.new_char_array(size)?;
            env.set_char_array_region(&chars, 0, text)?;
            let input = env.new_object("java/lang/String", "([C)V", &[JValue::Object(&chars)])?;
            let matcher = env
                .call_method(
                    pattern.as_obj(),
                    "matcher",
                    "(Ljava/lang/CharSequence;)Ljava/util/regex/Matcher;",
                    &[JValue::Object(&input)],
                )?
                .l()?;
            work(env, &matcher)
        })
    }
}

impl Matching for AndroidPatterns<'_, '_> {
    type Error = Error;

    fn find(&mut self, rule: Rule, text: &[u16], limit: usize) -> Result<Vec<Range<usize>>> {
        self.with_matcher(rule, text, |env, matcher| {
            let mut found = Vec::new();
            while found.len() < limit && env.call_method(matcher, "find", "()Z", &[])?.z()? {
                let start = env.call_method(matcher, "start", "()I", &[])?.i()?;
                let end = env.call_method(matcher, "end", "()I", &[])?.i()?;
                let start = usize::try_from(start).map_err(|_| invalid_range())?;
                let end = usize::try_from(end).map_err(|_| invalid_range())?;
                if start > end || end > text.len() {
                    return Err(invalid_range());
                }
                found.push(start..end);
            }
            Ok(found)
        })
    }

    fn whole(&mut self, rule: Rule, text: &[u16]) -> Result<bool> {
        self.with_matcher(rule, text, |env, matcher| env.call_method(matcher, "matches", "()Z", &[])?.z())
    }

    fn at(&mut self, rule: Rule, text: &[u16], start: usize) -> Result<bool> {
        let start = i32::try_from(start).map_err(|_| invalid_range())?;
        let end = i32::try_from(text.len()).map_err(|_| invalid_range())?;
        self.with_matcher(rule, text, |env, matcher| {
            env.call_method(matcher, "useAnchoringBounds", "(Z)Ljava/util/regex/Matcher;", &[JValue::Bool(0)])?;
            env.call_method(matcher, "useTransparentBounds", "(Z)Ljava/util/regex/Matcher;", &[JValue::Bool(1)])?;
            env.call_method(matcher, "region", "(II)Ljava/util/regex/Matcher;", &[JValue::Int(start), JValue::Int(end)])?;
            env.call_method(matcher, "lookingAt", "()Z", &[])?.z()
        })
    }

    fn is_space(&self, unit: u16) -> bool {
        self.character_classes[usize::from(unit)] & 1 != 0
    }

    fn is_letter(&self, unit: u16) -> bool {
        self.character_classes[usize::from(unit)] & 2 != 0
    }

    fn is_digit(&self, unit: u16) -> bool {
        self.character_classes[usize::from(unit)] & 4 != 0
    }
}

pub const UNRELATED_RULE_COUNT: usize = PATTERNS.len() - 15;

fn pattern_index(rule: Rule) -> usize {
    match rule {
        Rule::Code => 0,
        Rule::ExplicitLabel => 1,
        Rule::GenericLabel => 2,
        Rule::CodeLabel => 3,
        Rule::ActivationCode => 4,
        Rule::DialingInstructions => 5,
        Rule::OtherLabel => 6,
        Rule::ForwardLink => 7,
        Rule::BackwardLink => 8,
        Rule::AmountPrefix => 9,
        Rule::AmountSuffix => 10,
        Rule::NumericUnit => 11,
        Rule::CommercialPurpose => 12,
        Rule::RetrieverHash => 13,
        Rule::OriginalDigits => 14,
        Rule::UnrelatedNumber(index) => 15_usize.saturating_add(index),
    }
}

fn invalid_range() -> Error {
    Error::WrongJValueType("bounded UTF-16 range", "regex match")
}
