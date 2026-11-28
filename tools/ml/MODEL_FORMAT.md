# PersianSMS model format v1

The logistic regression artifact is a single binary file with four numeric tables occupying 1,048,576 bytes. The exporter enforces a 2,000,000 byte cap. All binary integers and floating-point values use little-endian byte order.

| Order | Type | Value |
| --- | --- | --- |
| 1 | 8 bytes | ASCII `PSMSML` followed by two NUL bytes |
| 2 | uint32 | Format version, 1 |
| 3 | uint32 | UTF-8 header length in bytes |
| 4 | JSON object | Header fields below |
| 5 | float32[65536] | Character IDF |
| 6 | float32[65536] | Character weights |
| 7 | float32[65536] | Word IDF |
| 8 | float32[65536] | Word weights |

| Header field | Type | Version 1 value or meaning |
| --- | --- | --- |
| `normalization_version` | Integer | 2 for current exports, text pipeline in `text.py` |
| `buckets_per_channel` | Integer | 65536 |
| `intercept` | Number | Finite logistic regression intercept |
| `low_threshold` | Number | 0.05 |
| `promotion_threshold` | Number or null | Validation-selected threshold, or disabled |
| `requires_existing_unprotected_promotion` | Boolean | true |
| `automatic_archive` | Boolean | false |
| `experimental` | Optional boolean | true for a weak-supervision export, with `promotion_threshold` null |
| `exclude_unsubscribe_footer` | Optional boolean | If true, remove the canonical unsubscribe marker and its immediately preceding line marker, then collapse whitespace to ASCII spaces and trim before generating features |
| `classifier` | Optional string | Model family. A binary Naive Bayes export stores class-1 minus class-0 log feature likelihoods and log priors, so it uses the same sigmoid scoring formula |
| `variant` | Optional string | Name of the private training variant. Unused feature channels carry zero weights and unit IDF |
| `structural_features` | Optional integer | 1 appends the active `zzstructure…zz` tokens in the fixed order and with the patterns in `semantics.py`, after removing the footer |

Before use, reject unsupported versions, oversized files, inconsistent lengths, trailing data, non-finite values, non-positive IDF, invalid threshold ordering, or policy fields that differ from the supported values. Apply the protection and notification policy in the README before considering a recommendation.

## Feature extraction and scoring

1. Match the normalization version in the header. Version 2 preserves a recognized unsubscribe-11 instruction as `zzunsubscribe11zz`. The optional workspace-specific mask terms are private and are absent from the binary. Verify preprocessing and masking parity on an approved corpus before interpreting desktop scores on Android.
2. Generate overlapping character 3-, 4- and 5-grams from Unicode code points in the full prepared string, including spaces and punctuation. Use contiguous slices without padding. For the word channel, split into runs of Unicode letter and number categories (L and N), excluding underscores. Emit each word and each adjacent two-word sequence joined by a single ASCII space.
3. For each UTF-8 n-gram, use MurmurHash3 x86 32-bit with seed zero. Interpret the hash as a signed integer, widen to a signed 64-bit integer, then take its absolute value modulo 65536. Count occurrences independently per channel. Feature signs are always positive.
4. Multiply each bucket count by its channel's stored IDF. Divide the resulting channel vector by its Euclidean norm, or leave it at zero if empty. The exported IDF is the smoothed training IDF `1 + ln((1 + n) / (1 + df))` at bucket level.
5. Accumulate the two channel dot products with their corresponding weights and add the intercept using double precision. Compute the logistic sigmoid of that logit using a numerically stable branch. Compare the score with the header thresholds. Apply the supplied abstention policy and leave normal Android behavior in effect.

IDF tables and logistic coefficients are rounded to float32 for evaluation and export. Scoring parity across Python and Kotlin, including the Unicode version and borderline threshold decisions, remains future integration work.
