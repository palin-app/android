# Phase 4 Compose UI performance

This audit continues the [Phase 3 replay](PERFORMANCE_PHASE3.md) on the physical Galaxy A54 running Android 16. The original audits and measurement directories remain the historical baselines. Phase 4 raw traces, aggregate numbers, and replay tools are in the Git-excluded `performance-report-after/phase4-ui/` directory.

## Build and method

The installed app holds the SMS role. `SmsAccess` and `AppEntryActivity` gate role behavior on `BuildConfig.DEBUG` and `sms_role_ready`. A normal R8 Release-like replacement would fail that runtime gate. A different application ID would use separate app storage and would not exercise the current SMS role and dataset. The representative Release-like run was unavailable under these constraints. The measurements below are from Debug. [Android profileable build guidance](https://developer.android.com/studio/profile/build-run-manually).

An isolated checkout built with the existing Debug signer added filtered Compose compiler trace callbacks and measure, intrinsic measure, placement, and draw probes around selected subtrees. Perfetto recorded these slices alongside Android framework UI, ART, scheduling, and RenderThread events. Trace labels contain fixed names. No message bodies, contact details, or identifiers were captured by the probes. The production checkout contains no tracing changes. Compiler reports and named spans help identify work. Probe timings include instrumentation and nesting, so they cannot be added across ancestors and descendants. Uninstrumented comparisons use separate HWUI captures. [Android Compose tracing guidance](https://developer.android.com/develop/ui/compose/tooling/tracing).

The replay used the existing swipe sequence in the inbox and in the archive's conversation mode, with 60 Hz and 120 Hz caps respectively. It also captured launch, opening a previously read conversation, opening Settings, and showing search and the keyboard. The refresh cap and temporary read filter were restored. ART reported `run-from-apk`. Figures are local to the handset and workloads.

## Subtree findings

| Workload | Composition and main-thread UI evidence |
| --- | --- |
| Cold launch and first inbox frame | DEX opened in 316.2 ms within 444.1 ms of application binding. The shell's biggest measure pass was 506.6 ms and included descendant work. The initial sticky control measure was 65.6 ms, and the daily card group measured in 50.4 ms. Its individual cards recorded four intrinsic queries totaling 18.1 ms. |
| Inbox scroll | The row composition spans totaled 147.3 ms over 19 executions. On the labeled preview subtree, 14 annotated text measurements took 77.8 ms, with a maximum of 20.8 ms. Preview placement totaled 1.0 ms and its drawing totaled 17.3 ms in the same window. |
| Archive scroll | The list recorded 732.1 ms of inclusive measure and 243.1 ms of placement. Row composition totaled 157.6 ms. Archive row action buttons accounted for 61.7 ms of nested composition across 13 executions. Thirteen annotated preview measurements took 48.2 ms. The sticky mode selector composed twice during the captured swipe sequence. |
| Conversation entry | The largest thread subtree measure was 36.8 ms. The visible bubble's measurement took 19.7 ms, including 18.1 ms in the annotated text node. The largest named RenderThread draw frame was 7.5 ms. The body renderer preserves link spans, font runs, and paragraph direction. |
| Settings entry | The first Settings list measure was 101.2 ms within the destination transition. `SettingsSection` composition took 30.8 ms, including work in its visible rows. The longest named RenderThread draw frame was 6.8 ms. |
| Search and keyboard | The search field composed in 5.8 ms and its labeled measure took 4.8 ms. Over the opening window the shell and inbox list accumulated 98.5 and 78.9 ms of nested measure respectively. The keyboard transition resizes the full viewport and is a larger source of layout work than the field alone in this sample. |

Compose compiler reports marked `AppShell`, `ConversationList`, `ConversationRow`, `MessageList`, `SettingsRow`, and `UnicodeTextField` as skippable. Screen scopes still receive evolving UI state, and several parameters use identity-based skipping. These traces identify executions but do not establish which individual state write invalidated each execution.

The inbox replay also recorded 37.3 ms of nested `SmsAvatar` composition, while the combined photo and fallback avatar measure spans totaled 3.2 ms. During Settings entry, two `AppPanel` executions totaled 36.4 ms including their content. The startup trace timed lazy and constraint-driven subcomposition inside the measured ancestors. The daily card intrinsic measurement supports equal-height cards, so its cost alone does not establish that it is removable.

## Retained preview change

[ConversationList.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/inbox/ConversationList.kt) and [SmsText.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/SmsText.kt) now use plain text layout for inbox and archive conversation previews when the base type style already uses Vazirmatn. The previous font spans duplicated the base font in that case. The same background whitespace normalization, preview bounds, weight, text direction, two-line cap, and ellipsis apply. When the base style uses another family, Arabic-script runs still receive Vazirmatn spans. Full message content keeps its existing styled path.

For the comparison, both APKs were uninstrumented Debug builds installed in place. Each surface had one warm-up and four measured swipe windows per build. The baseline ran first. All four groups started at a battery temperature of 35.0 °C and Android thermal status 0. The rectangles of the visible inbox and archive rows were identical in the after-run accessibility snapshots.

| Metric | Inbox before | Inbox after | Archive before | Archive after |
| --- | ---: | ---: | ---: | ---: |
| HWUI jank | 11.95% | 7.75% | 11.75% | 10.15% |
| Submitted FPS | 46.8 | 49.9 | 98.2 | 101.15 |
| P90 frame time | 42 ms | 34 ms | 27.5 ms | 25 ms |
| P95 frame time | 47 ms | 43 ms | 35 ms | 32 ms |
| P99 frame time | 63 ms | 50.5 ms | 61 ms | 57 ms |
| PSS | 158.2 MiB | 155.3 MiB | 168.0 MiB | 165.6 MiB |

Each before/after pair improved in HWUI jank by run order. The table shows medians of the four individual windows. PSS is a point sample and does not establish a lower sustained working set. The before/after result applies to the measured inbox and archive sequences.

Two additional marked windows per surface verified the rendering path. Before the change the preview subtrees used `TextAnnotatedStringNode` for every observed text measure. Afterward they used `TextStringSimpleNode` throughout. The median of each window's mean preview measure time per invocation fell from 4.17 to 1.51 ms in the inbox and from 3.88 to 1.12 ms in the archive. Invocation counts and final scrolled positions varied across the marked windows, so the per-invocation values describe the observed work with probe overhead. The independent HWUI comparison above provides the end-to-end frame measurements.
