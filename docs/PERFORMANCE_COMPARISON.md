# PersianSMS real-device performance comparison

The after run used the installed Debug build from `113c31e` on the same physical Samsung Galaxy A54 (SM-A546E), Android 16/API 36, Mali-G68, and 1080 × 2340 display. The original measurements and raw files remain the [before baseline](PERFORMANCE_AUDIT.md). All new captures live in the Git-excluded `performance-report-after/` directory.

At 120 Hz, active-scan archive jank fell from 33.3% to 15.7%. Completing the same number of rows took 91.3 s instead of 55.0 s. Cold launcher latency fell in this sample set, while both alias-based warm medians rose. These are measurements of the two installed Debug builds on this handset. Device and workload differences limit attribution.

## Comparability

- The replay reused the baseline ADB swipe and tap timings, cold and warm launcher protocol, Perfetto configuration, HWUI metrics, memory and CPU collection, and synthetic search query. Accessibility snapshots were inspected in memory. The replay used existing read conversations and dismissed confirmation dialogs.
- The initial after temperature was 33.2 °C and battery level was 45% over USB, compared with 34.0 °C and 42% before. Initial Android thermal status was 0 in both runs. The 60 Hz cap was applied temporarily for the original 60 Hz inbox and Settings workloads and restored before search and archive. Per-run refresh bands come from framestats.
- The read-only filter and row-selection rule were repeated for conversations. The baseline intentionally retained no message IDs for replay. The after inbox thread had one qualifying visible accessibility text node versus seven before. Conversation results compare routes with different visible content and cannot isolate a change for an identical thread.
- After ART reported `run-from-apk` for the installed package before the UI replay, and the original ART state was unrecorded. Startup timings are operational observations with that limitation. Both builds were Debug. Process-cold launch preserved disk caches and user data. Hot return used the first new presentation in a retained task.
- CPU is normalized to one logical core. The FPS column counts submitted app frames across the scripted window. Jank uses the HWUI counter and is independent of Perfetto dropped presentations. PSS and RSS are point samples. Short transition percentiles have small sample counts. Percentage change is relative to the before value. Jank absolute changes use percentage points.

## Startup and interaction latency

| Metric | Before | After | Absolute and relative change |
| --- | ---: | ---: | ---: |
| Cold, launcher median (ms) | 1815 | 1471 | -344.00 ms (-19.0%) |
| Warm, Home → launcher median (ms) | 207 | 441 | +234.00 ms (+113.0%) |
| Warm, Back → launcher median (ms) | 430 | 543 | +113.00 ms (+26.3%) |
| Hot from Recents, first new present median (ms) | 205.8 | 187.5 | -18.30 ms (-8.9%) |
| Inbox conversation, tap to first new present (ms) | 156.2 | 97.5 | -58.70 ms (-37.6%) |
| Archive conversation, tap to first new present (ms) | 150.5 | 102.7 | -47.80 ms (-31.8%) |
| Inbox message text observed within (ms) | 2546 | 2435 | -111.00 ms (-4.4%) |
| Synthetic empty state observed within (ms) | 3047 | 3525 | +478.00 ms (+15.7%) |

Cold, Home-warm and Back-warm have five launches each. The cold and warm samples overlap differently between runs, and the original ART state is unknown. Accessibility observations include ADB injection and snapshot latency. They bound the observation time and cannot isolate first-message rendering or provider latency.

## Foreground frame and resource comparison

| Scenario | Hz | Window FPS | HWUI jank % | P50/P90/P95/P99 ms | GPU P95 ms | App CPU % | PSS MiB |
| --- | --- | ---: | ---: | --- | ---: | ---: | ---: |
| Archive scroll during scan | 120 → 120 | 78.5 → 98.4 | 33.3 → 15.7 | 19/42/53/73 → 16/27/36/42 | 8 → 7 | 369.85 → 239.12 | 368.3 → 306.1 |
| Inbox to archive | 60/120 → 60/120 | 58.0 → 32.0 | 12.3 → 15.6 | 10/17/101/250 → 8/25/150/200 | 8 → 7 | 105.36 → 70.0 | 172.6 → 190.4 |
| Archive scroll A | 120 → 120 | 93.0 → 100.3 | 18.3 → 11.0 | 15/24/44/65 → 11/25/36/53 | 7 → 6 | 131.67 → 126.38 | 178.9 → 200.5 |
| Archive scroll B | 120 → 120 | 92.5 → 105.0 | 19.4 → 8.8 | 15/26/40/57 → 10/24/32/44 | 7 → 6 | 128.76 → 126.16 | 175.7 → 199.4 |
| Archive conversation menu | 60/120 → 60/120 | 64.0 → 56.6 | 7.0 → 8.9 | 8/10/36/97 → 7/10/40/105 | 6 → 6 | 47.19 → 45.45 | 213.0 → 225.0 |
| Archive conversation open | 60/120 → 120 | 20.0 → 18.1 | 33.3 → 23.5 | 17/93/133/133 → 10/81/89/89 | 13 → 5 | 56.67 → 44.68 | 427.1 → 246.0 |
| Archive conversation scroll | 120 → 120 | 105.1 → 104.2 | 3.8 → 3.1 | 8/13/17/23 → 8/9/10/20 | 6 → 6 | 92.26 → 92.16 | 230.3 → 235.0 |
| App background after Home | idle/unknown → idle/unknown | 0.0 → 0.0 | — → — | — → — | — → — | 1.09 → 1.09 | 197.7 → 207.9 |
| Sender rule confirmation dialog | 60/120 → 60/120 | 44.2 → 47.0 | 19.6 → 17.0 | 12/61/105/109 → 9/61/101/113 | 9 → 9 | 39.42 → 46.0 | 222.0 → 226.5 |
| diagnostics_off_1 | 120 → 120 | 99.3 → 99.3 | 8.6 → 5.1 | 10/17/23/31 → 10/16/22/32 | 7 → 6 | 104.79 → 104.68 | 227.8 → 228.4 |
| diagnostics_off_2 | 120 → 120 | 99.3 → 100.0 | 6.8 → 6.1 | 10/16/23/31 → 10/16/19/31 | 7 → 6 | 100.68 → 103.7 | 215.7 → 226.4 |
| diagnostics_off_idle | idle/unknown → idle/unknown | 0.0 → 0.0 | — → — | — → — | — → — | 0.0 → 0.0 | 243.1 → 262.4 |
| diagnostics_on_1 | 120 → 120 | 96.9 → 100.3 | 7.3 → 7.5 | 10/17/23/36 → 10/17/23/32 | 7 → 6 | 105.76 → 109.25 | 221.3 → 226.8 |
| diagnostics_on_2 | 120 → 120 | 98.7 → 104.0 | 6.8 → 10.8 | 10/17/21/32 → 10/18/23/30 | 6 → 6 | 103.67 → 119.87 | 214.8 → 234.3 |
| diagnostics_on_idle | idle/unknown → idle/unknown | 0.0 → 0.0 | — → — | — → — | — → — | 0.0 → 0.0 | 219.3 → 220.7 |
| New folder sheet | 60 → 60 | 48.5 → 64.2 | 20.4 → 14.8 | 14/150/200/250 → 12/46/61/150 | 8 → 6 | 119.8 → 113.68 | 215.4 → 224.8 |
| History panel | 60/120 → 60/120 | 23.4 → 25.3 | 40.9 → 24.0 | 28/32/89/97 → 23/31/85/97 | 11 → 10 | 52.13 → 49.49 | 183.0 → 205.3 |
| Foreground idle | idle/unknown → idle/unknown | 0.0 → 0.0 | — → — | — → — | — → — | 0.39 → 0.0 | 169.6 → 153.6 |
| Inbox scroll A | 60 → 60 | 42.2 → 41.0 | 16.3 → 14.6 | 17/48/57/73 → 16/48/53/65 | 7 → 6 | 97.71 → 89.52 | 160.6 → 173.8 |
| Inbox scroll B | 60 → 60 | 47.0 → 49.2 | 10.5 → 9.5 | 15/48/53/77 → 13/36/38/48 | 5 → 6 | 101.32 → 86.38 | 161.2 → 172.8 |
| Inbox scroll with Perfetto | 60 → 60 | 25.5 → 50.5 | 13.2 → 7.9 | 14/48/53/65 → 13/32/38/44 | 6 → 6 | 57.38 → 91.64 | 161.4 → 173.3 |
| Search, synthetic miss | 60 → 120 | 46.5 → 99.5 | 9.7 → 8.3 | 11/61/61/93 → 10/21/46/53 | 7 → 7 | 125.93 → 150.68 | 170.3 → 174.5 |
| Search and IME open | 60/120 → 60/120 | 52.8 → 53.4 | 44.6 → 37.1 | 19/53/81/89 → 10/40/48/61 | 10 → 7 | 110.38 → 90.52 | 144.8 → 167.5 |
| Inbox sender details menu | 120 → 120 | 58.2 → 60.2 | 11.3 → 7.1 | 8/40/101/109 → 8/11/93/101 | 7 → 6 | 53.85 → 48.39 | 209.5 → 214.8 |
| Settings open | 60 → 60 | 15.6 → 15.5 | 13.3 → 6.7 | 9/200/250/250 → 8/150/150/150 | 5 → 5 | 58.33 → 40.21 | 170.3 → 181.2 |
| Settings scroll | 60 → 60 | 47.8 → 47.7 | 1.0 → 3.2 | 10/13/16/17 → 9/12/24/46 | 7 → 7 | 53.14 → 56.85 | 168.2 → 180.0 |
| Spam tools sheet | 60/120 → 60/120 | 96.0 → 106.9 | 15.5 → 10.2 | 11/22/46/200 → 10/18/32/125 | 12 → 12 | 105.94 → 96.04 | 175.3 → 198.5 |
| Inbox conversation open | 120 → 60/120 | 16.2 → 18.6 | 43.8 → 26.3 | 16/89/150/150 → 11/46/73/73 | 5 → 4 | 43.43 → 42.16 | 246.8 → 252.0 |
| Conversation options sheet | 60/120 → 120 | 100.9 → 94.3 | 5.6 → 17.0 | 8/16/21/150 → 11/24/31/150 | 9 → 16 | 80.19 → 86.79 | 213.9 → 224.0 |
| Inbox conversation scroll A | 120 → 120 | 105.0 → 106.8 | 2.8 → 1.9 | 8/10/11/17 → 8/10/11/17 | 6 → 4 | 95.03 → 92.18 | 229.5 → 240.2 |
| Inbox conversation scroll B | 120 → 120 | 105.9 → 100.3 | 4.6 → 5.1 | 7/8/10/14 → 7/9/11/19 | 3 → 4 | 81.66 → 82.65 | 221.5 → 225.2 |
| Search, supplemental 60 Hz miss | 60 → 60 | 46.5 → 52.3 | 9.7 → 4.3 | 11/61/61/93 → 8/25/27/46 | 7 → 6 | 125.93 → 113.07 | 170.3 → 220.2 |

The review package's `comparison_metrics.csv` includes the signed absolute and relative change for each individual matched scenario. It also includes RSS, swap PSS, Java/Native/Graphics PSS, missed vsync, slow UI and draw counters, raw frame samples, main/render stages, and GPU percentiles. A blank relative change indicates a zero or unavailable denominator. A refresh mismatch is an observed difference under different rendering conditions.

The archive swipe without scanning recorded 18.3–19.4% jank before and 8.8–11.0% after, all at 120 Hz. Settings opening had 15 app frames in each run, with HWUI P95 changing from 250 to 150 ms. Settings scrolling had more jank after, increasing from 1.0% to 3.2%. Search/IME opening showed 44.6% → 37.1% jank in its mixed-refresh windows. The shorter tails on these one-off opens need replication.

Ordinary archive PSS increased from roughly 176–179 to 199–201 MiB, while swap PSS in the same samples fell from roughly 37 MiB to under 0.1 MiB. Compare residency, swap, and cooldown together before attributing these snapshots to new allocations. The largest PSS reduction was in the active scan and immediate post-scan samples.

On the optimized build, the two 120 Hz diagnostics-on inbox replays had 7.5–10.8% jank and used 109–120% CPU. With recording off, the two runs had 5.1–6.1% jank and used 104–105% CPU. These small, ordered samples are a signal for a balanced repeat under a known event rate. The original recording setting was restored.

The conversation options sheet had 5.6% → 17.0% jank and GPU P95 9 → 16 ms. It used a different conversation and refresh mix. Compare the same synthetic thread and fixed refresh before attributing the change to sheet rendering.

## History scan, scheduling, and GC

At 120 Hz, active-scan archive jank moved from **33.3% to 15.7%** (-17.60 pp (-52.9%)). Submitted FPS was **78.5 → 98.4** (+19.90 (+25.4%)) and CPU **369.85% → 239.12%** (-130.73 pp (-35.3%)). PSS changed -62.22 MiB (-16.9%). Native Heap PSS changed -72.02 MiB (-35.4%). These are comparable swipe windows, with one active run per build.

| Complete scan | Before | After | Change |
| --- | ---: | ---: | ---: |
| Processed incoming rows | 18132 | 18132 | +0.00 (+0.0%) |
| Wall time (ms) | 54979 | 91316 | +36337.00 (+66.1%) |
| Rows/s | 329.8 | 198.56 | -131.24 (-39.8%) |
| Peak workers reported | 4 | 2 | -2.00 (-50.0%) |
| Cumulative persistence path (ms) | 5004 | 3907 | -1097.00 (-21.9%) |
| Classifier reuse hits | 1046 | 956 | -90.00 (-8.6%) |
| Pages with reported policy throttling | 0 | 284 | +284.00 |

The cumulative persistence path includes application work around Room. Smaller atomic pages can reduce the tail of each commit while increasing the number of commits. Worker policy and page size changed together, so this run cannot attribute the throughput change to either one alone.

| Perfetto, active swipe unless noted | Before | After | Change |
| --- | ---: | ---: | ---: |
| Main-thread runnable off-CPU (ms) | 335.24 | 78.18 | -257.06 (-76.7%) |
| Max main `doFrame` (ms) | 79.22 | 38.33 | -40.89 (-51.6%) |
| App deadline misses | 82 | 46 | -36.00 (-43.9%) |
| Drops during swipe | 0 | 0 | +0.00 |
| Drops in full scan trace | 16 | 23 | +7.00 (+43.8%) |
| Recomposition slice elapsed sum (ms) | 289.04 | 206.39 | -82.65 (-28.6%) |
| Native allocation GC concurrent elapsed sum (ms) | 418.6 | 212.62 | -205.98 (-49.2%) |
| Longest concurrent native-allocation GC (ms) | 193.25 | 80.12 | -113.13 (-58.5%) |
| Longest named compaction pause (ms) | 3.99 | 4.54 | +0.55 (+13.8%) |
| Longest named marking pause (ms) | 1.92 | 0.53 | -1.39 (-72.4%) |
| `PersianSMS.classifyHistory` P95 (ms) | 444.8 | 505.67 | +60.87 (+13.7%) |
| `PersianSMS.historyPersist` P95 (ms) | 60.3 | 30.26 | -30.04 (-49.8%) |
| `PersianSMS.historyRead` P95 (ms) | 78.36 | 60.97 | -17.39 (-22.2%) |
| `PersianSMS.historyValidate` P95 (ms) | 33.68 | 30.21 | -3.47 (-10.3%) |

Perfetto app deadlines and presentation drops use distinct FrameTimeline labels. Choreographer and Compose slices may nest. Concurrent GC elapsed time includes work that overlaps application threads. Historical slice timings are elapsed wall time and can include scheduling, IPC and application work. They do not measure standalone SQLite statements.

The controlled swipe intervals had zero FrameTimeline drops in both builds. Dropped app frames across the full scan traces, which include opening and closing surfaces around the swipe interval, rose from 16 to 23. The frame phase that caused that increase needs a separately bracketed transition trace. The after thermal snapshot reached status 1 (`LIGHT`) by scan completion.

## Integrity and coverage

- The classifier source is identical to the baseline commit. The real-device rescan checks operational coverage and message preservation. Correctness against independently labeled messages, per-message classification equivalence, and forced-interruption recovery were not exercised.
- The on-device SHA-256 digest of ordered SMS rows (ID, thread, date, type, address, body, read and seen) was identical before the scan and after interaction replay. Raw messages stayed on the handset.
- The separate ordered ID/body digest also matched from initial setup to the end of replay. Digests are excluded from the external package.
- The baseline and optimized scans completed with 18,132 and 18,132 processed rows, respectively. The optimized scan began from a completed checkpoint covering 18,132 rows.
- Exact first-message and search readiness, per-composable invalidations, independent avatar/wallpaper effects, energy per row, and sustained thermal throttling remain unverified. Device temperatures, charging state and all captured resource samples are available locally.
- The scoped retained Android event-log sample had no matching ANR or crash events.

The external ZIP includes the report, baseline narrative, aggregate CSV/JSON, and numeric-only HWUI frame rows. Raw Perfetto traces, logs with local paths, message digests, process IDs, and accessibility content stay outside the package.

## Remaining problems

1. **High — warm launch variability.** The Home and Back warm medians rose. Reproduce in a controlled ART state and trace the launcher alias, task forwarding, and first `MainActivity` frame separately.
2. **High — scan throughput and allocation.** Keep the foreground gains and measure worker counts and batch sizes independently. Use a matched, longer native allocation capture to establish which operations drive the temporary memory peak.
3. **Medium — transitions and search variance.** Repeat Settings, archive navigation, history sheet, conversation opening, and search/IME with fixed refresh. Split UI rendering, provider, Room, and IME readiness before assigning a bottleneck.
4. **Medium — retained working set.** Some matched ordinary scrolling runs used more PSS after the change. Compare memory after equal warm-up and cooldown and distinguish residency, swapped pages, and retained allocations.
