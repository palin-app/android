use crate::android_patterns::AndroidPatterns;
use crate::campaign::{Context, Evidence, Fact};
use crate::campaign_catalog as catalog;
use jni::JNIEnv;
use jni::errors::Result;
use jni::objects::{GlobalRef, JCharArray, JClass, JObject, JValue};
use jni::sys::{jboolean, jintArray};
use std::ops::Range;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::ptr;
use std::sync::OnceLock;

static CAMPAIGN_PATTERNS: OnceLock<Vec<GlobalRef>> = OnceLock::new();
static UNUSED_CHARACTER_CLASSES: [u8; 65536] = [0; 65536];

struct MessageContext<'env, 'local, 'input> {
    patterns: AndroidPatterns<'env, 'local>,
    input: &'input JObject<'input>,
}

impl Context for MessageContext<'_, '_, '_> {
    type Error = jni::errors::Error;

    fn find(&mut self, pattern: usize, text: &[u16], limit: usize) -> Result<Vec<Range<usize>>> {
        self.patterns.find_index(pattern, text, limit)
    }

    fn fact(&mut self, fact: Fact) -> Result<bool> {
        let value = match fact {
            Fact::BalanceGrowthOffer => 0,
            Fact::SignInReward => 1,
            Fact::Unsubscribe => 2,
            Fact::CampaignDomain => 3,
        };
        Ok(self.patterns.callback(self.input, "fact", "(I)I", &[JValue::Int(value)])? != 0)
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_persiansms_app_sms_CampaignMigrationOracle_matchCampaigns(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JCharArray<'_>,
    has_link: jboolean,
    input: JObject<'_>,
) -> jintArray {
    catch_unwind(AssertUnwindSafe(|| {
        let mut units = vec![0; usize::try_from(env.get_array_length(&text).ok()?).ok()?];
        env.get_char_array_region(&text, 0, &mut units).ok()?;
        let patterns = AndroidPatterns::with_patterns(
            &mut env, &UNUSED_CHARACTER_CLASSES, &catalog::PATTERNS, &CAMPAIGN_PATTERNS,
        ).ok()?;
        let mut ctx = MessageContext { patterns, input: &input };
        let mut e = Evidence::new(&mut ctx, &units, has_link != 0, catalog::DIAL);
        let matches = [
            catalog::travel(&mut e).ok()?,
            catalog::institutional(&mut e).ok()?,
            catalog::acquisition(&mut e).ok()?,
            catalog::financial(&mut e).ok()?,
            catalog::trading(&mut e).ok()?,
            catalog::digital_discovery(&mut e).ok()?,
            catalog::storefront(&mut e).ok()?,
            catalog::services(&mut e).ok()?,
            catalog::lifecycle(&mut e).ok()?,
            catalog::market_lifecycle(&mut e).ok()?,
        ];
        let values: Vec<_> = matches.into_iter().flat_map(|found| {
            found.map_or([-1, -1, 0], |found| [
                i32::from(found.reason), i32::from(found.support), i32::from(found.explicit),
            ])
        }).collect();
        let output = env.new_int_array(i32::try_from(values.len()).ok()?).ok()?;
        env.set_int_array_region(&output, 0, &values).ok()?;
        Some(output.into_raw())
    }))
    .ok()
    .flatten()
    .unwrap_or(ptr::null_mut())
}
