use crate::persian;
use crate::promotion::{self, Cue, Evidence, Part, Rule};
use jni::JNIEnv;
use jni::objects::{JByteArray, JCharArray, JClass, JIntArray};
use jni::sys::{jboolean, jcharArray, jintArray};
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::ptr;
use std::sync::OnceLock;

const CUE_WIDTH: usize = 7;
static PERSIAN_CLASSES: OnceLock<Box<[u8; 65536]>> = OnceLock::new();

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_persiansms_app_sms_classification_NativeClassifierText_initialize(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    classes: JByteArray<'_>,
) -> jboolean {
    let Ok(values) = env.convert_byte_array(&classes) else {
        return 0;
    };
    let Ok(table) = values.into_boxed_slice().try_into() else {
        return 0;
    };
    PERSIAN_CLASSES.get_or_init(|| table);
    1
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_persiansms_app_sms_classification_NativeClassifierText_fold(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    input: JCharArray<'_>,
    line_ends: JIntArray<'_>,
) -> jcharArray {
    let fold = || {
        let classes = PERSIAN_CLASSES.get()?;
        let mut text = vec![0; usize::try_from(env.get_array_length(&input).ok()?).ok()?];
        let mut ends = vec![0; usize::try_from(env.get_array_length(&line_ends).ok()?).ok()?];
        env.get_char_array_region(&input, 0, &mut text).ok()?;
        env.get_int_array_region(&line_ends, 0, &mut ends).ok()?;
        let text = persian::fold_lines(&text, &ends, classes)?;
        let result = env.new_char_array(i32::try_from(text.len()).ok()?).ok()?;
        env.set_char_array_region(&result, 0, &text).ok()?;
        Some(result.into_raw())
    };
    catch_unwind(AssertUnwindSafe(fold))
        .ok()
        .flatten()
        .unwrap_or(ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_persiansms_app_sms_classification_NativePromotionScorer_evaluate(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    input: JIntArray<'_>,
    has_unsubscribe: jboolean,
    adaptive: jboolean,
) -> jintArray {
    catch_unwind(AssertUnwindSafe(|| {
        let length = usize::try_from(env.get_array_length(&input).ok()?).ok()?;
        let mut values = vec![0; length];
        env.get_int_array_region(&input, 0, &mut values).ok()?;
        let output = evaluate(&values, has_unsubscribe != 0, adaptive != 0)?;
        let result = env.new_int_array(i32::try_from(output.len()).ok()?).ok()?;
        env.set_int_array_region(&result, 0, &output).ok()?;
        Some(result.into_raw())
    }))
    .ok()
    .flatten()
    .unwrap_or(ptr::null_mut())
}

fn evaluate(values: &[i32], has_unsubscribe: bool, adaptive: bool) -> Option<Vec<i32>> {
    let [offer_count, supporting_count, body @ ..] = values else {
        return None;
    };
    let offer_count = usize::try_from(*offer_count).ok()?;
    let supporting_count = usize::try_from(*supporting_count).ok()?;
    let cue_count = offer_count.checked_add(supporting_count)?;
    let (encoded_cues, encoded_links) = body.split_at_checked(cue_count.checked_mul(CUE_WIDTH)?)?;
    let cues: Vec<_> = encoded_cues
        .chunks_exact(CUE_WIDTH)
        .map(read_cue)
        .collect::<Option<_>>()?;
    let (offers, supporting) = cues.split_at(offer_count);
    if adaptive {
        return Some(promotion::adaptive_offer(offers, supporting).into_iter().collect());
    }

    let links: Vec<_> = encoded_links
        .iter()
        .map(|&position| usize::try_from(position))
        .collect::<Result<_, _>>()
        .ok()?;
    if !links.is_sorted() {
        return None;
    }
    Some(match promotion::score(offers, supporting, &links, has_unsubscribe) {
        None => Vec::new(),
        Some(Evidence::Scored {
            offer,
            supporting,
            link,
            campaign,
        }) => {
            let mut result = vec![0, i32::from(link), i32::from(campaign), offer];
            result.extend(supporting);
            result
        }
        Some(Evidence::Discount {
            discount,
            corroborating,
            link,
        }) => {
            vec![1, i32::from(link), 1, discount, corroborating]
        }
    })
}

fn read_cue(values: &[i32]) -> Option<Cue> {
    let &[start, end, reason, rule, part, weight, link_pointer] = values else {
        return None;
    };
    if start < 0 || end < start || reason < 0 || !(0..=7).contains(&weight) {
        return None;
    }
    let rule = match rule {
        0 => Rule::Other,
        1 => Rule::Discount,
        2 => Rule::ConditionalReward,
        3 => Rule::QualifyingPurchase,
        4 => Rule::RecurringServiceOffer,
        5 => Rule::ActivationInstructions,
        6 => Rule::CashbackOffer,
        7 => Rule::SurveyInvitation,
        8 => Rule::ProductAnnouncement,
        9 => Rule::FreeDelivery,
        10 => Rule::PurchaseIncentive,
        11 => Rule::Campaign,
        _ => return None,
    };
    let part = match part {
        0 => Part::Offer,
        1 => Part::Action,
        2 => Part::Deadline,
        3 => Part::Terms,
        _ => return None,
    };
    Some(Cue {
        start: usize::try_from(start).ok()?,
        end: usize::try_from(end).ok()?,
        reason,
        rule,
        part,
        weight,
        link_pointer: link_pointer != 0,
    })
}
