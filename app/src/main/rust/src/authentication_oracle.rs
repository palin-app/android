use crate::android_patterns::{AndroidPatterns, UNRELATED_RULE_COUNT};
use crate::authentication::{self, Reason};
use jni::JNIEnv;
use jni::objects::{JByteArray, JCharArray, JClass, JObject, JValue};
use jni::sys::{jboolean, jintArray};
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::ptr;
use std::sync::OnceLock;

static CLASSES: OnceLock<Box<[u8; 65536]>> = OnceLock::new();

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_persiansms_app_sms_AuthenticationMigrationOracle_initialize(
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
    CLASSES.get_or_init(|| table);
    1
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_persiansms_app_sms_AuthenticationMigrationOracle_detect(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    line_chars: JCharArray<'_>,
    input: JObject<'_>,
) -> jintArray {
    catch_unwind(AssertUnwindSafe(|| {
        let length = usize::try_from(env.get_array_length(&line_chars).ok()?).ok()?;
        let mut lines = vec![0; length];
        env.get_char_array_region(&line_chars, 0, &mut lines).ok()?;
        let mut patterns = AndroidPatterns::new(&mut env, CLASSES.get()?).ok()?;
        let found = authentication::detect(
            &mut patterns,
            &lines,
            UNRELATED_RULE_COUNT,
            |matcher| {
                let state = matcher.callback(&input, "retrieverState", "()I", &[])?;
                Ok((state & 1 != 0, state & 2 != 0))
            },
            |matcher, number| {
                let arguments = [JValue::Int(number.start as i32), JValue::Int(number.end as i32)];
                matcher.callback(&input, "purchaseVoucher", "(II)I", &arguments).map(|value| value != 0)
            },
        ).ok()?;

        let result = if let Some(found) = found {
            let reason = match found.reason {
                Reason::StandaloneNumber => 1,
                Reason::Context => 2,
                Reason::Retriever => 3,
                Reason::Ambiguous => 4,
            };
            let (start, end) = found.code.map_or((-1, -1), |range| (range.start as i32, range.end as i32));
            [reason, start, end]
        } else {
            [0, -1, -1]
        };
        let output = env.new_int_array(3).ok()?;
        env.set_int_array_region(&output, 0, &result).ok()?;
        Some(output.into_raw())
    }))
    .ok()
    .flatten()
    .unwrap_or(ptr::null_mut())
}
