# Phase 5 Compose UI performance

Phase 5 starts from `1fdd086` and preserves the preview text change documented in the [Phase 4 subtree audit](PERFORMANCE_PHASE4.md). Measurements use the current Debug configuration on the physical Galaxy A54 running Android 16. The same application ID, Debug signing, data, and SMS role were used. Local artifacts are in the Git-excluded `performance-report-after/phase5-ui/` directory, alongside the retained earlier baselines.

## What the subtree traces show

| Component | Evidence and scope |
| --- | --- |
| AppShell and first inbox composition | A new marked launch on the Phase 4 build recorded a 648.1 ms inclusive shell measure, including descendant composition and layout. The shell's constraints select the compact layout or navigation rail and establish the inset-adjusted viewport. The trace did not isolate a redundant shell pass. |
| Sticky inbox and archive controls | The first inbox sticky control measure took 73.6 ms on the marked launch. The archive mode selector composed twice during the Phase 4 swipe as scrolling toggled visibility. The measured behavior includes sticky placement and the documented collapse and settling animation. |
| Daily cards | Four intrinsic queries took 16.8 ms in the new launch capture, within 59.3 ms of measured daily-card layout. Intrinsic height gives the pair a common height with scaled labels and counts. Removing those queries would require an equivalent height calculation at constrained widths and large text sizes. |
| Archive row actions | Reanalysis of the traces after the Phase 4 preview change measured 12 archive action button compositions in 56.5 ms in one swipe window. The trace associated them with `ConversationRow` through the slice ancestry. The archive conversation menu always uses the same overflow icon. |
| Contact avatars | The new inbox swipe recorded 16 avatar compositions totaling 34.6 ms. The Phase 4 avatar measure spans totaled about 3.2 ms. The traces do not separate the cost of initial fallback display from the cost of updating an avatar after an authorized contact result. |
| Conversation message bubbles | In the new conversation capture two bubble measures totaled 40.7 ms, including 38.4 ms in the annotated text node. The same renderer handles links, Arabic font runs, and paragraph direction, so the preview fast path cannot be extended to those spans. |
| SettingsSection, SettingsRow, and AppPanel | In the new trace, Settings list measure was 128.2 ms, two inclusive AppPanel composition slices totaled 46.9 ms, and five SettingsRow measure slices totaled 18.8 ms. Section and panel slices include their visible rows, so inclusive timing cannot establish duplicate row measurement. |
| Search and IME | The new trace recorded one search field measure of 7.7 ms. The shell and inbox list accumulated 72.4 and 80.0 ms of nested measure during keyboard opening. The changing viewport height accounts for necessary list work. The inbox path also had a passthrough wrapper around the search field and inline progress. |

Two independent trials were built from the same Debug baseline. The archive trial omits the icon-change transition host only for the fixed archive conversation menu icon. Press scale, ripple, accessibility label, touch target, and menu animation use their existing paths. The inbox search trial removes the outer passthrough layout while preserving the animated wrapper for archive search and the existing keyboard and focus behavior.

The named traces came from isolated Debug builds with the same Phase 4 composition and layout probes. New cold, inbox, archive, Settings, search/IME, and read-conversation captures confirmed that the largest spans include nested subtree work. They are useful for attribution. Uninstrumented builds supplied the frame comparisons, since the probes add their own work.

The archive button's mean composition time was 4.71–5.26 ms in the retained Phase 4 baseline traces and 4.80 ms in a new baseline trace. The two candidate captures measured 2.64 and 2.51 ms per call. Probe slices were counted only when nested under `ConversationRow`. The two traced variants did not execute exactly the same number of row compositions.

## Uninstrumented comparisons

The archive comparison used six samples per group with the same warm-up and up/down swipe sequence at 120 Hz. The three groups ran baseline, archive candidate, and baseline again. Row rectangles matched at the end of each run, and the menu still opened with its selection and restoration items. The first baseline and candidate started at 35.4 °C and both ended at thermal status 0. The repeat baseline ended at status 1, so it is a weaker temperature control.

| Archive up/down median | Baseline | Fixed-icon trial | Repeat baseline |
| --- | ---: | ---: | ---: |
| HWUI jank | 11.35% | 11.80% | 13.50% |
| P95 frame time | 35 ms | 33 ms | 36 ms |
| Submitted FPS | 98.85 | 99.65 | 95.75 |

Four additional forward-scroll windows per build brought new archive rows into view. Median jank went from 48.25% to 42.75%, and the render rate from 55.55 to 59.55 frames/s. P90 fell from 54.5 to 50.5 ms, while P95 moved from 65 to 69 ms. The swipes matched and the ending positions differed by 19 px. Both arms remained at thermal status 1 and started at 35.9 and 36.0 °C. These results corroborate the scoped archive change with flatter typical frame times and mixed tail behavior across workloads.

The initial search baseline opened with its field 218 px higher than the candidate. The repeat baseline matched the candidate's field bounds. Over six matching-position openings, baseline jank and P95 were 31.6% and 48 ms, and the search candidate measured 34.9% and 61 ms. The two groups had different process histories, so an extra comparison used a force-stopped app in each arm.

The extra search comparison matched the initial field bounds and captured four openings per build at thermal status 1. Median jank was 36.6% before and 36.2% with the trial, while P95 was 73 and 63 ms respectively. The warm and fresh runs disagreed on frame-time direction. The search trial was discarded.

The fixed archive overflow icon path was retained based on the measured composition cost, the lower up/down P95 against both baseline groups, and the lower forward-scroll jank and P90. The change is limited to the archive conversation-row call site. The preview optimization, primary navigation, available sticky controls, daily cards, avatar renderer, message spans, and Settings layout keep their existing behavior.
