use crate::android_patterns::AndroidPatterns;
use crate::essential::{self, Context, Fact, Rule, Signal};
use crate::essential_patterns::{NOTICES, PATTERNS, index};
use jni::JNIEnv;
use jni::errors::{Error, Result};
use jni::objects::{GlobalRef, JCharArray, JClass, JIntArray, JObject, JValue};
use jni::sys::jintArray;
use std::ops::Range;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::ptr;
use std::sync::OnceLock;

static PROTECTION_PATTERNS: OnceLock<Vec<GlobalRef>> = OnceLock::new();
static UNUSED_CHARACTER_CLASSES: [u8; 65536] = [0; 65536];

struct MessageContext<'env, 'local, 'input> {
    patterns: AndroidPatterns<'env, 'local>,
    input: &'input JObject<'input>,
}

impl Context for MessageContext<'_, '_, '_> {
    type Error = Error;

    fn find(&mut self, rule: Rule, text: &[u16], limit: usize) -> Result<Vec<Range<usize>>> {
        self.patterns.find_index(rule_index(rule)?, text, limit)
    }

    fn whole(&mut self, rule: Rule, text: &[u16]) -> Result<bool> {
        self.patterns.whole_index(rule_index(rule)?, text)
    }

    fn fact(&mut self, fact: Fact) -> Result<bool> {
        let value = match fact {
            Fact::Emergency => 0,
            Fact::RingbackCatalog => 1,
            Fact::WebinarPitch => 2,
            Fact::GiftCampaign => 3,
            Fact::FinancialCashbackOffer => 4,
            Fact::ConditionalTradingCredit => 5,
            Fact::DatedCallNotice => 6,
            Fact::SignInReward => 7,
            Fact::BankingReference => 8,
            Fact::BalanceTransferReward => 9,
            Fact::BalanceGrowthOffer => 10,
            Fact::RenewalOffer => 11,
        };
        Ok(self.patterns.callback(self.input, "fact", "(I)I", &[JValue::Int(value)])? != 0)
    }

    fn is_token_credit(&mut self, value: &[u16]) -> Result<bool> {
        Ok(self.patterns.callback_with_text(self.input, "tokenCredit", "(Ljava/lang/String;)I", value, &[])? != 0)
    }

    fn is_bill_teaser(&mut self, value: &[u16]) -> Result<bool> {
        Ok(self.patterns.callback_with_text(self.input, "billTeaser", "(Ljava/lang/String;)I", value, &[])? != 0)
    }

    fn is_undated_gift_activation(&mut self, clause: &[u16], evidence: &Range<usize>) -> Result<bool> {
        let span = [JValue::Int(evidence.start as i32), JValue::Int(evidence.end as i32)];
        Ok(self.patterns.callback_with_text(
            self.input, "undatedGiftActivation", "(Ljava/lang/String;II)I", clause, &span,
        )? != 0)
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_persiansms_app_sms_EssentialMigrationOracle_detect(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JCharArray<'_>,
    ends: JIntArray<'_>,
    input: JObject<'_>,
) -> jintArray {
    catch_unwind(AssertUnwindSafe(|| {
        let mut text_units = vec![0; usize::try_from(env.get_array_length(&text).ok()?).ok()?];
        let mut end_offsets = vec![0; usize::try_from(env.get_array_length(&ends).ok()?).ok()?];
        env.get_char_array_region(&text, 0, &mut text_units).ok()?;
        env.get_int_array_region(&ends, 0, &mut end_offsets).ok()?;
        let mut start = 0;
        let mut parts = Vec::with_capacity(end_offsets.len());
        for end in end_offsets {
            let end = usize::try_from(end).ok()?;
            parts.push(text_units.get(start..end)?);
            start = end;
        }
        let [lines, with_links, clauses @ ..] = parts.as_slice() else {
            return None;
        };
        if start != text_units.len() {
            return None;
        }
        let patterns = AndroidPatterns::with_patterns(
            &mut env, &UNUSED_CHARACTER_CLASSES, &PATTERNS, &PROTECTION_PATTERNS,
        ).ok()?;
        let mut ctx = MessageContext { patterns, input: &input };
        let evidence = essential::detect(&mut ctx, lines, with_links, clauses, &NOTICES).ok()?;
        let values = evidence.map_or([-1, 0, 0], |evidence| {
            let signal = match evidence.signal {
                Signal::Financial => 2,
                Signal::Security => 4,
                Signal::Service => 8,
                Signal::Personal => 16,
            };
            [i32::from(evidence.reason.0), signal, i32::from(evidence.confirmed)]
        });
        let output = env.new_int_array(3).ok()?;
        env.set_int_array_region(&output, 0, &values).ok()?;
        Some(output.into_raw())
    }))
    .ok()
    .flatten()
    .unwrap_or(ptr::null_mut())
}

fn rule_index(rule: Rule) -> Result<usize> {
    index(rule).ok_or(Error::WrongJValueType("protection pattern", "absent regex"))
}
