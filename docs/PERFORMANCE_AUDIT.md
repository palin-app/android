# PersianSMS real-device performance audit

Audit date is 2026-12-05 in Asia/Tehran. Foreground contention and native memory growth during history scanning had the largest measured impact. Several screen transitions also had long first frames. The installed Debug build provides a baseline for reproducing these symptoms on this handset. Release impact requires separate measurement.

## Device and protocol

| Item | Observed value |
| --- | --- |
| Physical handset | Samsung Galaxy A54, SM-A546E |
| CPU and memory | `s5e8835` (Exynos 1380), eight online CPUs, 7,614,464 KiB kernel-reported RAM |
| GPU and renderer | ARM Mali-G68, OpenGL ES 3.2, HWUI Skia (OpenGL) |
| OS | Android 16, API 36, `user` OS build, security patch 2026-09-05 |
| Installed app | PersianSMS `1.0.0` (`versionCode=1`, `targetSdk=37`, `DEBUGGABLE`), `org.persiansms.app` |
| Source reference | Checkout `5360e23` at audit start. Exact installed APK revision and ART compilation state were unverified. |
| Display | 1080 × 2340 px, 450 configured dpi, 60 and 120 Hz modes. Initial active mode was 60 Hz. Scroll and transition samples used both modes. |
| Battery | USB connected and charging. Initial battery was 42% and 34.0 °C. Power saver was off. |

Used the installed application over USB ADB for all measurements. ADB replay supplied four alternating 400 ms swipes with 120 ms gaps and a short settle for list scenarios. Settings had a separate two-swipe recipe. Single transitions use one tap and a bounded settle. Search typed a fixed synthetic miss. Screen verification used accessibility snapshots parsed in memory. Those snapshots, message bodies, contact details, and screenshots were excluded from retained files. Conversation opens used the read-only list filter, which was restored. The scanner ran once through the history tool and applied its ordinary routing and checkpoint updates. Confirmation dialogs were dismissed. No SMS was sent. Application code, signing and the SMS role were untouched, and no user data was cleared.

Local data is in `performance-report/`, excluded via `.git/info/exclude`. The directory contains measurement scripts, scoped or filtered dumpsys output, startup samples, aggregate history telemetry, traces, and trace queries. Perfetto Trace Processor v59.1 ran locally. Trace sources included FrameTimeline, scheduling and CPU frequency, process stats, graphics, view, ART and app sections. Tracing itself adds overhead. Trace Processor warned about absent periodic flushing. The active scan trace had incomplete app process-name metadata, so its frame and scheduling queries use the contemporaneously sampled PID.

## Startup

| Entry path | Android state | Runs | `TotalTime` samples, ms | Median, ms | Range, ms |
| --- | --- | ---: | --- | ---: | --- |
| Force-stop, then launcher alias | Cold | 5 | 1843, 1241, 1871, 1815, 1801 | 1815 | 1241–1871 |
| Home, then launcher alias with same process | Warm reported by Android | 5 | 209, 198, 216, 207, 203 | 207 | 198–216 |
| Root Back, then launcher alias with same process | Warm reported by Android | 5 | 426, 423, 430, 497, 460 | 430 | 423–497 |

Each group uses `am start -W` against the enabled launcher alias and records PID reuse. Cold means process-cold with retained disk caches and user data. The alias briefly starts `AppEntryActivity` and forwards to `MainActivity`. The two warm paths are distinct Android-reported entry cases. `TotalTime` is a first-display proxy. The installation did not expose a `reportFullyDrawn` or equivalent ready marker to time the populated inbox across launches. [AppEntryActivity.kt](../app/src/main/kotlin/org/persiansms/app/AppEntryActivity.kt) · [Android startup timing](https://developer.android.com/topic/performance/issues/launch-time)

**Hot task return.** The same Activity instance and process resumed from Recent Apps in all three repetitions. Perfetto paired launcher tap-up delivery with the first subsequently submitted app buffer and its SurfaceFlinger display frame. The interval was **214.7, 183.0, and 205.8 ms** (median **205.8 ms**). The task animation can show a cached image sooner. This endpoint differs from the launcher alias’s `am start -W` timing. [Perfetto FrameTimeline](https://perfetto.dev/docs/data-sources/frametimeline)

## Foreground frame baselines

HWUI counts are the `dumpsys gfxinfo` post-reset summaries. FPS is submitted app frames per scripted wall-clock second, including pauses, command overhead, and static portions of a transition. It can be low when a short animation finishes within a mostly idle sampling window. Hz comes from recent valid `framestats` rows. `P50/P90/P95/P99` use the HWUI duration histogram in ms. GPU P95 is the HWUI GPU duration histogram in ms. Missed vsync is HWUI's counter. Physical drops are measured separately with Perfetto. The raw per-window ring retains at most 120 recent rows and can omit previously closed windows. The aggregate histograms cover more frames than the ring for several scenarios. Low-frame transition percentiles represent individual outliers and have limited repeatability. Idle percentiles are undefined.

| Scenario | Window s | Hz | Frames | FPS | Jank n (%) | P50/P90/P95/P99 ms | GPU P95 ms | Missed vsync | CPU % | PSS/RSS MiB | Java/Native/Graphics PSS MiB |
| --- | ---: | --- | ---: | ---: | ---: | --- | ---: | ---: | ---: | --- | --- |
| Initial foreground idle | 10.18 | — | 0 | 0.0 | — | — | — | 0 | 0.39 | 169.6/267.3 | 21.5/24.5/43.6 |
| Inbox scroll A | 3.06 | 60 | 129 | 42.2 | 21 (16.3%) | 17/48/57/73 | 7 | 4 | 97.71 | 160.6/260.2 | 18.9/24.6/32.9 |
| Inbox scroll B | 3.04 | 60 | 143 | 47.0 | 15 (10.5%) | 15/48/53/77 | 5 | 2 | 101.32 | 161.2/261.1 | 19.4/24.8/32.6 |
| Inbox scroll with Perfetto | 2.98 | 60 | 76 | 25.5 | 10 (13.2%) | 14/48/53/65 | 6 | 2 | 57.38 | 161.4/261.2 | 19.8/24.9/32.6 |
| Inbox conversation open | 0.99 | 120 | 16 | 16.2 | 7 (43.8%) | 16/89/150/150 | 5 | 2 | 43.43 | 246.8/298.7 | 35.8/79.9/43.3 |
| Inbox conversation scroll A | 3.02 | 120 | 317 | 105.0 | 9 (2.8%) | 8/10/11/17 | 6 | 0 | 95.03 | 229.5/281.4 | 17.0/75.7/49.2 |
| Inbox conversation scroll B | 2.89 | 120 | 306 | 105.9 | 14 (4.6%) | 7/8/10/14 | 3 | 1 | 81.66 | 221.5/273.5 | 15.8/75.2/43.0 |
| Inbox → archive | 1.12 | 60/120 | 65 | 58.0 | 8 (12.3%) | 10/17/101/250 | 8 | 3 | 105.36 | 172.6/218.2 | 28.5/22.9/35.2 |
| Archive scroll A | 3.00 | 120 | 279 | 93.0 | 51 (18.3%) | 15/24/44/65 | 7 | 18 | 131.67 | 178.9/225.2 | 18.8/24.1/49.8 |
| Archive scroll B | 3.06 | 120 | 283 | 92.5 | 55 (19.4%) | 15/26/40/57 | 7 | 14 | 128.76 | 175.7/222.3 | 17.5/24.1/47.8 |
| Archive conversation open | 0.90 | 60/120 | 18 | 20.0 | 6 (33.3%) | 17/93/133/133 | 13 | 3 | 56.67 | 427.1/477.9 | 60.8/235.7/42.8 |
| Archive conversation scroll | 2.97 | 120 | 312 | 105.1 | 12 (3.8%) | 8/13/17/23 | 6 | 0 | 92.26 | 230.3/281.2 | 22.9/77.5/42.7 |
| Settings open | 0.96 | 60 | 15 | 15.6 | 2 (13.3%) | 9/200/250/250 | 5 | 0 | 58.33 | 170.3/270.5 | 17.9/25.4/42.3 |
| Settings scroll | 2.07 | 60 | 99 | 47.8 | 1 (1.0%) | 10/13/16/17 | 7 | 0 | 53.14 | 168.2/268.4 | 16.7/25.0/42.1 |
| Search and IME open | 1.06 | 60/120 | 56 | 52.8 | 25 (44.6%) | 19/53/81/89 | 10 | 12 | 110.38 | 144.8/186.0 | 16.4/21.4/21.3 |
| Search, synthetic miss | 2.43 | 60 | 113 | 46.5 | 11 (9.7%) | 11/61/61/93 | 7 | 4 | 125.93 | 170.3/214.9 | 35.3/21.3/27.7 |
| Inbox sender details menu | 0.91 | 120 | 53 | 58.2 | 6 (11.3%) | 8/40/101/109 | 7 | 2 | 53.85 | 209.5/261.6 | 14.7/75.3/31.7 |
| Archive conversation menu | 0.89 | 60/120 | 57 | 64.0 | 4 (7.0%) | 8/10/36/97 | 6 | 2 | 47.19 | 213.0/264.2 | 14.0/76.3/35.5 |
| Sender rule confirmation dialog | 1.04 | 60/120 | 46 | 44.2 | 9 (19.6%) | 12/61/105/109 | 9 | 2 | 39.42 | 222.0/274.1 | 14.7/75.5/44.0 |
| New folder bottom sheet | 1.01 | 60 | 49 | 48.5 | 10 (20.4%) | 14/150/200/250 | 8 | 5 | 119.80 | 215.4/316.8 | 23.2/28.5/77.1 |
| Spam tools bottom sheet | 1.01 | 60/120 | 97 | 96.0 | 15 (15.5%) | 11/22/46/200 | 12 | 3 | 105.94 | 175.3/222.3 | 14.1/24.1/50.7 |
| History panel within sheet | 0.94 | 60/120 | 22 | 23.4 | 9 (40.9%) | 28/32/89/97 | 11 | 3 | 52.13 | 183.0/229.9 | 13.9/24.3/58.3 |
| Conversation options bottom sheet | 1.06 | 60/120 | 107 | 100.9 | 6 (5.6%) | 8/16/21/150 | 9 | 0 | 80.19 | 213.9/266.0 | 15.8/76.1/34.2 |
| Archive scroll during scan | 3.25 | 120 | 255 | 78.5 | 85 (33.3%) | 19/42/53/73 | 8 | 45 | 369.85 | 368.3/417.2 | 40.5/203.5/37.4 |
| Diagnostics on, inbox idle | 7.25 | — | 0 | 0.0 | — | — | — | 0 | 0.00 | 219.3/271.5 | 23.7/77.3/30.3 |
| Diagnostics on, inbox scroll A | 2.95 | 120 | 286 | 96.9 | 21 (7.3%) | 10/17/23/36 | 7 | 4 | 105.76 | 221.3/273.6 | 18.1/76.2/38.9 |
| Diagnostics on, inbox scroll B | 3.00 | 120 | 296 | 98.7 | 20 (6.8%) | 10/17/21/32 | 6 | 4 | 103.67 | 214.8/267.1 | 18.1/75.9/32.7 |
| Diagnostics off, inbox idle | 7.19 | — | 0 | 0.0 | — | — | — | 0 | 0.00 | 243.1/296.3 | 25.4/77.9/51.7 |
| Diagnostics off, inbox scroll A | 2.92 | 120 | 290 | 99.3 | 25 (8.6%) | 10/17/23/31 | 7 | 4 | 104.79 | 227.8/281.0 | 18.5/77.1/44.1 |
| Diagnostics off, inbox scroll B | 2.96 | 120 | 294 | 99.3 | 20 (6.8%) | 10/16/23/31 | 7 | 3 | 100.68 | 215.7/269.0 | 18.2/76.6/32.9 |
| Home, app in background | 8.27 | — | 0 | 0.0 | — | — | — | 0 | 1.09 | 197.7/250.8 | 24.5/77.8/7.6 |

One inbox swipe attempt produced zero frames and was excluded as an invalid interaction. Raw files retain it. The initial inbox baseline was captured at 60 Hz. The later diagnostics comparisons used 120 Hz throughout their valid scroll rows.

## Conversation and data latency

From tap-up delivery to the first newly presented application buffer took **156.2 ms** in the inbox conversation and **150.5 ms** in the archive conversation, one trace per path. Perfetto paired each app frame with the SurfaceFlinger display token. These are first-transition-frame times. A separate accessibility sample observed message text within **2.55 s** of initiating the inbox row tap. This coarse upper bound includes the ADB command and accessibility collection. The instrumentation did not identify the first frame containing loaded message bubbles.

For inbox paging and search, `SmsPagingRepository` joins bounded Telephony windows to Room metadata on I/O workers. Conversation pages use date/ID boundaries and resolve the current scope before applying paging results. Search can walk successive windows when there are no matches, and the ViewModel debounces nonblank terms. The synthetic miss used 126% app CPU in its 2.43 s sample window. A follow-up accessibility sample observed the empty state within **3.05 s** of initiating synthetic input, including input injection and accessibility collection. These intervals do not isolate search execution. Successful queries, contact-name queries, and exact Paging refresh/append, cursor, SQLite statement, Room transaction, and lock-wait times outside the scanner are unverified. [SmsPagingRepository.kt](../app/src/main/kotlin/org/persiansms/app/sms/SmsPagingRepository.kt) · [SmsProvider.kt](../app/src/main/kotlin/org/persiansms/app/sms/SmsProvider.kt) · [SmsViewModel.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/SmsViewModel.kt)

## Active history scan

The scan processed **18,132 incoming rows in 54.98 s**, averaging **330 rows/s**. The app's 25 nonempty checkpoint intervals reported 220–753 rows/s, up to four workers, and 1,046 cache hits from 18,132 lookups (5.8%). The cumulative `DATABASE_MS` diagnostic was 5,004 ms. It measures the app's timed persistence path, including application work around Room, and cannot be interpreted as SQLite execution time. No page reported app-policy throttling. This was an existing-history rescan with the original diagnostics setting enabled. [ClassificationRepository.kt](../app/src/main/kotlin/org/persiansms/app/sms/ClassificationRepository.kt) · [ScanDiagnostics.kt](../app/src/main/kotlin/org/persiansms/app/diagnostics/ScanDiagnostics.kt)

| Perfetto section in 13.87 s capture | Completed slices | Mean wall ms | P95 wall ms | Max wall ms |
| --- | ---: | ---: | ---: | ---: |
| `PersianSMS.classifyHistory` | 192 | 206.05 | 444.80 | 720.96 |
| `PersianSMS.historyRead` | 49 | 44.03 | 78.36 | 113.87 |
| `PersianSMS.historyValidate` | 47 | 20.85 | 33.68 | 53.00 |
| `PersianSMS.historyPersist` | 47 | 28.69 | 60.30 | 83.56 |

History read and validation include provider work and coroutine resumption. Persistence is the combined app/Room span and classifier slices overlap across workers. They cannot be added to compute scan wall time. The writer holds the shared classification mutex around validation and persistence. Paging also joins routing metadata under this mutex. Lock contention is a plausible contributor, but the measured runnable time confirms CPU contention and the trace did not instrument mutex acquisition. [ClassificationRepository.kt](../app/src/main/kotlin/org/persiansms/app/sms/ClassificationRepository.kt) · [SmsPagingRepository.kt](../app/src/main/kotlin/org/persiansms/app/sms/SmsPagingRepository.kt)

At 120 Hz the fixed archive swipe replay changed from 92.5–93.0 app frames/s and 18.3–19.4% HWUI jank to **78.5 frames/s and 33.3% jank** during the scan. CPU rose from 129–132% to 370%. Missed vsync rose from 14–18 to 45. Slow UI frames rose from 50–54 to 82, and slow draw-command frames from 17–18 to 69. The scan comparison has one captured active run. It includes a history-driven list invalidation workload and was not counterbalanced with another scan.

## Rendering, scheduling, and GC

| Perfetto window | App FrameTimeline slices | App deadline missed, including combined labels | Dropped | Other evidence |
| --- | ---: | ---: | ---: | --- |
| Inbox scroll at 60 Hz | 75 | 9 | 0 | 106 aggregate `Compose:recompose` slices, 167 ms summed, 11.7 ms max. Longest marked `doFrame` 51.8 ms. |
| Archive conversation scroll at 120 Hz | 312 | 12 | 0 | 245 aggregate recomposition slices, 90 ms summed, 7.2 ms max. |
| Archive scroll during active scan at 120 Hz | 227 | 82 | 0 in swipe window | 78 aggregate recomposition slices, 289 ms summed, 21.6 ms max. Longest marked `doFrame` 79.2 ms. |

The entire 13.87 s scan trace included 16 FrameTimeline drops outside the clipped swipe interval. The inbox trace also showed 65 late presents labeled solely `Buffer Stuffing`, which indicates queueing and can increase latency even when frames are produced regularly. HWUI and FrameTimeline use different collection and classification rules. Recomposition slices include runtime and lazy subcomposition work, possibly nested. Their count and summed time do not identify invalidated composables or skipped groups. [Perfetto FrameTimeline](https://perfetto.dev/docs/data-sources/frametimeline)

The main thread accumulated 8.6 ms runnable but off-CPU in the 2.98 s traced inbox sample, compared with about 335 ms during the 3.25 s traced active-scan archive sample. Main-thread uninterruptible spans during the latter totaled about 3.3 ms and were not flagged as I/O wait. Different screens and refresh rates limit the direct comparison. The magnitude and long `doFrame` slices support foreground scheduling and UI work as higher priority than raw GPU execution. GPU P95 in the archive scroll moved from 7 to 8 ms during scanning, nearly the 8.33 ms 120 Hz interval. GPU frequency and HWUI timing do not attribute GPU busy time or bandwidth to individual features.

ART recorded three native-allocation-triggered concurrent mark-compact GCs during the active swipe interval, 419 ms summed elapsed with a 193 ms longest concurrent cycle. The longest named compaction pause was 4.0 ms and the longest marking pause was 1.9 ms. These pauses are separate from concurrent cycle duration. The scan's app-reported managed heap ranged from 18 to 57 MiB across nonempty checkpoints. GC and allocation pressure are observable during the scan. The available data do not establish which allocation sites drove native growth.

## Memory, diagnostics, and background work

The frame table shows the CPU sample for each action and its immediately following memory snapshot. CPU uses the process user plus system tick delta over device uptime and is normalized to one logical CPU. Values over 100% reflect parallel work. Scoped `dumpsys cpuinfo` excerpts are retained for cross-checking. The dump's averaging interval often spans several interactions. Raw `meminfo` uses KiB for PSS/RSS and the Java, Native and Graphics PSS buckets. The table converts these to MiB. Swap PSS was substantial in some samples and is retained locally. Individual buckets can change with residency, GC, graphics windows and the order of the scenarios.

Initial foreground idle was **0.39% CPU, 0 submitted frames over 10.18 s**, and **169.6 MiB PSS / 267.3 MiB RSS**. Active archive scroll during the scan reached **368.3 MiB PSS / 417.2 MiB RSS**, of which 203.5 MiB was Native Heap PSS. The highest sampled PSS was **427.1 MiB** immediately after completion when opening the first archived conversation, including **235.7 MiB** native. A later archive conversation scroll fell to about **230.3 MiB PSS** and **77.5 MiB native** on the same PID. These are point samples. The observed fall establishes substantial recovery. Longer repeat/cooldown tests and allocation profiling are needed to identify retained allocations or a leak.

### Diagnostics recording on and off

Paired foreground tests used the same 120 Hz inbox swipe recipe, two runs per setting after the scan. Recording on gave 96.9–98.7 window FPS, 6.8–7.3% jank, 104–106% CPU, and 21–23 ms P95. Recording off gave 99.3 window FPS in each run, 6.8–8.6% jank, 101–105% CPU, and 23 ms P95 in both. Both idle samples had zero app frames and 0.00% sampled CPU. Immediate PSS snapshots overlap across the scroll runs and the off idle point was higher than the on idle point. With two ordered samples, differing caches, and no instrumentation of diagnostic call overhead, the tests did not establish a reliable recording cost during ordinary inbox use. High-event-volume overhead and a scan on/off comparison were unverified. The original enabled state was restored and existing diagnostic data were retained. [Diagnostics.kt](../app/src/main/kotlin/org/persiansms/app/diagnostics/Diagnostics.kt)

### Background and stability

A Home transition and eight seconds of background residence averaged 1.09% app CPU, with zero submitted app frames and a final snapshot of 197.7 MiB PSS. This short window includes the foreground-to-background transition. The retained app exit history listed five audit force-stops and zero crashes, ANRs, or unexpected exits during the inspected interval. The sampled Android event log contained no matching `am_anr` or `am_crash` event. Individual long frames were visible in the traces. A dedicated watchdog and long background runs were outside the capture, as were screen-off drain, inbound SMS recovery, and background-only scan throughput.

### Battery and thermal conditions

Battery stayed at 42% and moved from 34.0 to 34.3 °C during the measured session. Thermal service moved from status 0 (`NONE`) to 1 (`LIGHT`) at the end snapshot. Observed CPU frequency events ranged from 0.53 to 2.00 GHz on CPUs 0–3 and 0.67 to 2.40 GHz on CPUs 4–7 in the active trace. There is no controlled evidence of a sustained frequency cap. The device was charging and the scan telemetry recorded zero pages throttled under its own policy. BatteryStats estimated 23.9 mAh for the app UID over its since-charge accounting window, which included over eight hours on battery and earlier use. That cumulative figure cannot establish audit-specific drain or energy per row.

## Avatars, wallpaper, blur, shadows, and caches

- **Contact avatars.** Normal lists and thread headers drew their existing visual content. Baseline inbox and both normal conversation scrolls logged zero slow bitmap uploads. Source reads Contacts off the main thread and performs sampled decode and circular conversion with bounded caching. This measures the aggregate screen and cannot separate photo rows from fallback initials, cache hit latency, Contacts IPC, or bitmap upload cost. [SmsContacts.kt](../app/src/main/kotlin/org/persiansms/app/sms/SmsContacts.kt) · [ThreadHeader.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/ThreadHeader.kt)
- **Wallpaper and blur.** The app stores sampled wallpapers in a 12 MiB bitmap LRU, serializes cache-miss decode/blur on an I/O worker, and draws one conversation backdrop behind the scroller. The blur implementation allocates intermediate arrays and its cache keys include blur level. No distinct wallpaper/blur configurations or cold/warm cache pairs were exercised. Quantified decode time, cache hit rate, memory churn, and compositing or GPU costs for these assets remain open. [ConversationWallpapers.kt](../app/src/main/kotlin/org/persiansms/app/data/ConversationWallpapers.kt) · [SmsMessageList.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/SmsMessageList.kt)
- **Shadows and translucent surfaces.** Measured menus, dialogs and bottom sheets include the current theme's drawing and separate windows where applicable. Significant Graphics PSS growth was visible for some transitions, including the New folder sheet at 77.1 MiB. Window lifetime, snapshot timing, layers and buffers affect this bucket. Theme and effect costs were not isolated. Compare the same synthetic screen under matched graphic settings with GPU render stages or hardware counters before simplifying shared effects. [GlassSurface.kt](../app/src/main/kotlin/org/persiansms/app/design/GlassSurface.kt) · [NavigationSurfaces.kt](../app/src/main/kotlin/org/persiansms/app/design/NavigationSurfaces.kt) · [AppMotion.kt](../app/src/main/kotlin/org/persiansms/app/design/AppMotion.kt)

## Findings and optimization order

| Priority | Observed bottleneck and impact | Verification and next step |
| --- | --- | --- |
| High | History scan competes with the UI at 120 Hz, with 33.3% jank, 370% app CPU, and about 335 ms main-thread runnable wait in 3.25 s. It also produces the highest native memory samples. | Measure a 1/2/4-worker sweep with identical data and a foreground interaction. Compare throughput, jank, input-to-present and peak native PSS. Profile native and ART allocation separately before adjusting batch sizes or caches. Consider adapting worker limits while interactive windows are visible and measure any throughput trade-off. [ClassificationRepository.kt](../app/src/main/kotlin/org/persiansms/app/sms/ClassificationRepository.kt) |
| High | Opening screens can consume several frame budgets. Cold startup median was 1.815 s. Standout samples included the Settings opening frame at 291 ms, inbox conversation opening at 150 ms HWUI P95, and Search/IME opening at 44.6% jank. | Separate launch/route composition, first data, layout, and keyboard for repeated profileable runs. Evaluate deferred initialization and a baseline/startup profile with compilation state controlled. Use same-screen repeats before changing animations. [MainActivity.kt](../app/src/main/kotlin/org/persiansms/app/MainActivity.kt) · [SmsViewModel.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/SmsViewModel.kt) · [AppMotion.kt](../app/src/main/kotlin/org/persiansms/app/design/AppMotion.kt) |
| Medium | Baseline archive scrolling recorded 18.3–19.4% jank at 120 Hz. Inbox scrolling at 60 Hz recorded 10.5–16.3%. Normal conversation scrolling performed better at 2.8–4.6% at 120 Hz. | Identify the composables and lists that own expensive subcomposition and layout slices, and correlate paging invalidation and avatar cache misses with the same frame IDs. Keep stable keys and content types in the existing lazy lists. [ConversationList.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/inbox/ConversationList.kt) · [SmsPagingRepository.kt](../app/src/main/kotlin/org/persiansms/app/sms/SmsPagingRepository.kt) |
| Medium | Search miss consumed about 1.26 cores during the sampled interval and exact query phases are unverified. A slow or empty search can traverse several provider windows. | Time provider cursor acquisition/iteration, normalization, Room routing joins and Paging delivery separately. Use bounded positive, negative, and contact-name queries with a synthetic corpus. [SmsPagingRepository.kt](../app/src/main/kotlin/org/persiansms/app/sms/SmsPagingRepository.kt) |
| Low | Ordinary inbox diagnostics comparison showed overlapping jank and CPU. Image and surface-specific GPU overhead is unverified. | Repeat recording with balanced order and a controlled high-event workload. Use separate synthetic wallpaper, blur, and avatar-cache experiments after the higher-impact CPU work. [Diagnostics.kt](../app/src/main/kotlin/org/persiansms/app/diagnostics/Diagnostics.kt) · [ConversationWallpapers.kt](../app/src/main/kotlin/org/persiansms/app/data/ConversationWallpapers.kt) |

## Before/after baseline and limitations

Record the same Android build, app compilation mode, navigation entry state, device refresh mode, charging and thermal condition, theme and corpus characteristics in the next run. Keep both the idle and scanning states, and preserve the original interaction timings. Primary comparison metrics are cold median 1,815 ms, standard archive 18.3–19.4% jank, active archive 33.3% jank with 370% CPU, scan throughput 330 rows/s, and active memory 368.3 MiB PSS. Report presentation drops and latency separately from app frame production. Absolute app CPU and memory are workload and device specific.

For release validation, use a physical device and a `profileable`, non-debuggable, release-like build with the intended R8 and baseline-profile configuration, a deterministic synthetic corpus, and matched 60/120 Hz runs. Debug app verification, JIT, missing release optimization, profiling probes, ADB gesture injection and step order can shift these metrics. Startup `TTFD`, exact tap-to-first-message and search result time, per-composable invalidation counts, detailed GPU attribution, provider/SQLite statement latency, corroborated sustained thermal throttling, and controlled energy usage all remain unverified. Resolving release-like SMS access requires a sanctioned test configuration and compatible permissions. This audit used the existing Debug role setup. [Android Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) · [Macrobenchmark metrics](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics)
