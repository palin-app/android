# Scrolling performance on Galaxy A54

The comparison starts at `62627d2` and uses the physical Galaxy A54 (SM-A546E), Android 16, and the project's Debug APK. The probe verifies the frame interval in HWUI samples at 60 and 120 Hz and restores the original refresh settings afterward. The existing SMS role, message store, and user settings are used. Captures contain timings and frame metadata, with no SMS bodies or contact identities written by the probe.

## Method

Each replay warms the screen with one gesture, then measures forward motion into new rows, three quick flings, and the reverse direction after the flings. Separate runs start from the top of each list or the newest end of the chosen conversation. The search replay uses a single synthetic digit and dismisses the keyboard before measuring. Settings provides a reference without SMS paging. Jank and the P95 frame time come from HWUI. The render rate in the local CSV uses the full gesture window, including the pauses between gestures. Perfetto runs are separated from the forward comparison. The first baseline has one untraced forward sample per surface and rate, and the later baseline and candidate runs supply repetitions.

## Initial baseline

Each cell gives the share of janky frames and P95 frame time in milliseconds.

| Surface | Refresh rate | Forward | Fling | Reverse |
| --- | ---: | ---: | ---: | ---: |
| Inbox | 60 Hz | 18.9% / 57 | 59.4% / 148.5 | 12.6% / 40 |
| Inbox | 120 Hz | 57.8% / 61 | 59.4% / 95 | 21.6% / 37 |
| Archive | 60 Hz | 40.0% / 97 | 22.1% / 105 | 17.5% / 45 |
| Archive | 120 Hz | 70.5% / 85 | 47.1% / 117 | 21.7% / 40 |
| Conversation | 60 Hz | 2.4% / 16 | 5.5% / 26.5 | 2.2% / 15.5 |
| Conversation | 120 Hz | 12.6% / 16 | 10.5% / 34 | 4.6% / 12 |
| Search results | 60 Hz | 22.1% / 69 | 55.8% / 101 | 15.8% / 39 |
| Search results | 120 Hz | 69.8% / 77 | 89.6% / 156.5 | 29.0% / 41 |
| Settings | 60 Hz | 0.0% / 13 | 0.6% / 13.5 | 0.6% / 12 |
| Settings | 120 Hz | 0.6% / 13 | 3.6% / 17.5 | 3.7% / 12.5 |

## Attribution

At 120 Hz, the archive forward trace spent 1,430 ms inside 133 main-thread Compose measure-and-layout slices. The longest was 47.5 ms. Simple text measurement contributed 147 ms across 74 calls. The longest urgent lazy prefetch slice was 15.4 ms against an 8.3 ms display interval. The corresponding longest measure-and-layout slices were 36.0 ms in the inbox and 38.4 ms in search results. The conversation trace included an annotated text measure of 26.4 ms. These are inclusive slices whose nested times overlap. FrameTimeline attributed an app deadline miss to 69 of 96 sampled archive frames, 79 of 169 inbox frames, and 84 of 117 search-result frames in those traced windows. Settings had one app deadline miss in 326 sampled frames.

These slices point to the cost of composing and measuring incoming rows in [ConversationList.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/inbox/ConversationList.kt) and [SmsMessageList.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/SmsMessageList.kt). HWUI GPU P95 was 6–7 ms across the 120 Hz forward traces. Its slow bitmap upload counter was one in the inbox and zero in the other surfaces. There were no completed concurrent GC slices attributed to the app within those captured gesture windows. This evidence prioritizes Compose work over changes to graphics or garbage collection. It cannot isolate costs on a handset with more contact photos or a different conversation wallpaper. Contact queries and sampled thumbnail work run off main through [SmsContacts.kt](../app/src/main/kotlin/org/persiansms/app/sms/SmsContacts.kt). Sticky controls use derived or deferred scroll state.

## Trials

- **Larger lazy cache window.** Preparing 35% of a viewport ahead and retaining 25% behind lowered the archive forward median P95 from 97 to 63 ms at 60 Hz. In the same thermal status, archive fling jank rose from 22.1% to 49.1% and median P95 rose from 105 to 175 ms. The candidate was discarded.
- **Deferred row menus.** The candidate first composed the row menu when opened and kept it mounted through the dismissal transition. The handset reached thermal status 2 in this arm. The results varied widely by surface and direction, with no demonstrated end-to-end gain under comparable conditions.
- **Prepared previews across conversation lists.** Computing the normalized preview as the page loads lets the Persian row display its final text immediately and removes the second layout when the asynchronous preview arrives. At 120 Hz, search forward jank was 57.9% with the trial, compared with 69.8% and 88.7% in the initial and repeat baseline. The same candidate increased inbox forward jank to 68.8% from 57.8% and 56.4%. Archive forward jank improved at 120 Hz and the 60 Hz replay did not confirm an improvement against both baselines. This evidence ruled out a rollout across the conversation lists.

The narrower preview trial prepared text only for paged search results. The 120 Hz samples repeated the forward improvement with jank between 54.6% and 65.6%. Both samples remained below either baseline. Its 120 Hz medians were:

| Search gesture | Initial baseline | Repeat baseline | Search-only preview |
| --- | ---: | ---: | ---: |
| Forward | 69.8% / 77 ms | 88.7% / 109 ms | 60.1% / 57 ms |
| Fling | 89.6% / 156.5 ms | 82.5% / 119 ms | 67.4% / 115 ms |
| Reverse | 29.0% / 41 ms | 34.0% / 48.5 ms | 25.5% / 38 ms |

| Search gesture at 60 Hz | Initial baseline | Repeat baseline | Search-only preview |
| --- | ---: | ---: | ---: |
| Forward | 22.1% / 69 ms | 18.2% / 55 ms | 15.6% / 50.5 ms |
| Fling | 55.8% / 101 ms | 34.9% / 113 ms | 39.1% / 131.5 ms |
| Reverse | 15.8% / 39 ms | 10.8% / 35 ms | 14.2% / 40 ms |

The search-only preview was retained for its repeatable benefit during forward scrolling at both rates and across the three 120 Hz replays. The 60 Hz fling tail remains a regression in the medians above. The normalized preview uses the existing display limit and whitespace rules. The query path prepares it off main, and Persian typography uses it directly. The annotated text path continues to supply font spans when needed.

## Paging

A separate Debug APK traced the wall time of [SeekPagingSource](../app/src/main/kotlin/org/persiansms/app/data/sms/SeekPagingSource.kt) loads during a longer sequence of twelve forward flings at 120 Hz. The inbox captured one append of 189 ms, with one app frame inside its interval and no app deadline miss on that frame. Search captured appends of 139 and 261 ms. One of two and three of three app frames missed their deadlines in the corresponding intervals. Few frames were submitted inside these load spans. These observations cannot establish whether the viewport reached an unloaded edge or how long the user waited there.

The archive and sampled conversation scrolled during the same replay without a captured append. The comparison therefore cannot verify page-boundary behavior on either surface. Paging wall time includes worker dispatch, queries, and any contention before the page is returned. It is not a measurement of Room query time or main-thread blocking.

An uninstrumented search trial moved the Paging prefetch distance from four to ten rows. Each build replayed the twelve-fling sequence twice per rate at thermal status 1. At 60 Hz, median jank moved from 48.6% to 47.5% and P95 from 121 to 107 ms. At 120 Hz, jank moved from 94.3% to 91.7%, P95 stayed at 150 ms, and P99 increased from 175 to 250 ms. The candidate was discarded because the long frame tail worsened at 120 Hz.

## Limits

The main lists did not reach the 5% jank target. Thermal status varied from 0 to 2 across arms, and the Debug runs retain the variability of JIT compilation and USB input timing. The raw per-run data, traces, and `comparison.csv` are Git-excluded under `performance-report-after/phase5-ui/scrolling/`. The results describe this handset and SMS corpus.
