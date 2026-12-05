# Phase 3 UI performance on Galaxy A54

The [original audit](PERFORMANCE_AUDIT.md), [Phase 1 comparison](PERFORMANCE_COMPARISON.md), and Phase 2 measurements remain the historical baselines. This replay compared the Debug builds from `113c31e` and `f90ac07` on the same physical Galaxy A54 (SM-A546E, Android 16). The phone retained its existing data and SMS role. Local measurements, replay scripts, and Perfetto captures are under `performance-report-after/phase3-ui/`.

## Controlled replay

Both builds were reinstalled in place with their existing Debug signing. The Phase 2 build ran first. Both reported `run-from-apk`. The phone was charging over USB at 46% battery. Starting battery temperatures were 34.1 °C for Phase 2 and 34.3 °C for Phase 1. Android thermal status remained 0 at the snapshots. The same ADB swipe and tap sequences were used, with a 60 Hz cap for inbox and Settings and a 120 Hz cap afterward. The transition traces occasionally contain a 60 Hz frame at entry. The previous refresh setting and read filter were restored. Conversation taps used the same first qualifying read row rule, and both runs observed one content text node per opening. The replay retained no message identifiers or text. No history scan was started.

Cold start is the median of four untraced `am start -W` launches after force-stop. One additional launch provided the Perfetto trace. Other values are medians of three trials. Frame percentiles and jank come from HWUI. First presentation is the time from delivered tap to the first presented app frame, which can precede the first message bubble.

| Metric | Phase 1 | Phase 2 |
| --- | ---: | ---: |
| Cold launch median | 1806.5 ms | 1301 ms |
| Conversation first presentation | 133.9 ms | 117.3 ms |
| Conversation opening jank | 41.7% | 23.5% |
| Conversation opening P95 | 125 ms | 93 ms |
| Conversation opening PSS | 195.5 MiB | 199.9 MiB |
| Archive scroll jank / P95 | 18.0% / 42 ms | 16.5% / 38 ms |
| Inbox scroll jank / P95 | 16.4% / 65 ms | 18.0% / 57 ms |
| Search opening jank / P99 | 38.7% / 85 ms | 37.7% / 97 ms |
| Search opening Graphics PSS | 20.2 MiB | 19.7 MiB |
| Settings opening jank / P95 | 13.3% / 150 ms | 13.3% / 150 ms |

The prior cold, conversation, archive, and Settings regressions did not reproduce. Inbox remained uneven on both builds, with overlapping jank ranges of 12.8–26.1% and 11.3–25.0%. The search P99 signal persisted in the medians, but trial ranges overlapped substantially (65–150 ms and 69–150 ms). Phase 2 search Graphics was already at 60.7 MiB before the first search opened, measured 62.0 MiB in that opening window, and returned to 18.9 MiB after closing. The other openings were near 19–20 MiB. This associates the earlier graphics difference with transition order and snapshot timing. Allocation ownership was not instrumented.

## Trace attribution

| Work on the main thread | Phase 1 | Phase 2 |
| --- | ---: | ---: |
| Cold launch maximum Compose measure/layout slice | 629.5 ms | 620.5 ms |
| Inbox scroll total / maximum measure and layout | 999.4 / 47.9 ms | 974.8 / 40.9 ms |
| Archive scroll total / maximum measure and layout | 1023.9 / 31.5 ms | 1000.9 / 30.4 ms |
| Settings opening maximum measure and layout | 97.2 ms | 100.1 ms |
| Search opening total / maximum measure and layout | 365.5 / 25.9 ms | 353.3 / 20.0 ms |

Perfetto captured FrameTimeline, scheduling, View/Compose/HWUI, ART, input, and Binder. On the traced Phase 2 cold launch, opening DEX from the APK took 349.9 ms inside 484.4 ms of application binding. The largest layout occurred in a roughly 716 ms main-thread frame, with nested Compose work. Main-thread runnable wait was about 9 ms during the startup window. These Debug numbers identify ART and first UI construction costs, with no established code cause for the original cold regression.

During inbox and archive scrolling, the main thread ran for about 2.22 and 2.46 seconds in the traced Phase 2 swipe windows, respectively. Their measure and layout spans included recomposition, so those elapsed times cannot be added. In the Phase 2 archive trace, 47 FrameTimeline app deadline misses and 223 late presentations labeled solely `Buffer Stuffing` were distinct. During Settings, the Phase 2 main-thread layout peak was 100.1 ms, while the longest named RenderThread draw frame was 5.7 ms. Search also included IME and window work, so its frame tail cannot be assigned to a single composable. The HWUI GPU P95 in the traced Phase 2 inbox, archive, Settings, and search runs was 5, 7, 5, and 10 ms, respectively.

The conversation traces showed Telephony Binder calls on workers. In Phase 2 the call count was 12 per opening with 42–69 ms of summed client wall time. This does not isolate Telephony execution, Room statements, or routing-lock wait. The data support investigating main-thread layout before changing database or page-size policy. The larger PSS savings previously observed after conversation opening were not isolated from process history in the earlier runs and did not reproduce under this sequence.

## Composer experiment

[SmsComposer.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/SmsComposer.kt) uses an intrinsic height pass to size the Send button to the message field. Given the layout cost during conversation opening, a trial used the measured field height directly and laid out both children once. The focused replay selected a read conversation with a visible composer, performed one unmeasured opening, and captured three openings per build. Both builds showed four content text nodes, identical field and Send button bounds, and thermal status 0. Start temperatures were 34.6 and 34.8 °C.

| Targeted composer measure | Phase 2 | Trial |
| --- | ---: | ---: |
| Tap to first present | 188.8 ms | 186.3 ms |
| Maximum main-thread layout per opening | 47.95 ms | 47.90 ms |
| Per-opening sum of Compose recomposition slices | 97.64 ms | 97.57 ms |
| HWUI P95 | 150 ms | 150 ms |
| HWUI jank | 35.7% | 42.9% |
| PSS | 181.8 MiB | 181.3 MiB |

The trial did not produce a repeatable reduction in layout or presentation time and was discarded. Phase 2 production changes remain in the build. The replay did not establish a regression that justified rolling back a specific Phase 2 change.

## Remaining UI bottlenecks

1. Attribute the largest main-thread measure and layout slices in list scrolling and destination entry to specific composables. The captured Compose slices are aggregate and can overlap. Inbox and archive have stable item keys today. A targeted subtree trace would help separate new row layout from the sticky controls and other per-frame work.
2. Isolate ART verification and first UI construction in a profileable release-like build with fixed compilation state. The Debug cold trace includes both costs.
3. Keep search keyboard readiness and app-frame latency separate. Use the same previous surface and buffer state for graphics snapshots. Collect more repetitions before treating the P99 difference as a regression.
