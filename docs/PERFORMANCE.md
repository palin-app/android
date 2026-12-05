# PersianSMS performance

The [real-device audit](PERFORMANCE_AUDIT.md) is the before-optimization baseline. It recorded 33.3% archive jank and 370% app CPU during scanning at 120 Hz, compared with 18.3–19.4% jank during archive scrolling alone. Cold startup had a 1,815 ms median on the installed Debug build. Compare future measurements on the same handset, corpus, refresh rate, startup path, and thermal conditions. Use a profileable release-like build with controlled ART compilation for release conclusions.

The [before/after comparison](PERFORMANCE_COMPARISON.md) is the baseline for Phase 2. Its inbox trace shows main-thread execution during scroll and separate app deadline misses and late presentations. Keep these measures separate when attributing frame delays. Compare warm launch paths independently and measure first message rendering, search readiness, and IME readiness independently of the first frame and accessibility observation.

The [Phase 3 controlled replay](PERFORMANCE_PHASE3.md) compares the Phase 1 and Phase 2 builds on the same handset. Repeat transitions across builds before assigning a regression to a code change. Sample Graphics PSS before opening a surface, during the transition, and after closing it so retained buffers from earlier surfaces are visible in the comparison.

The [Phase 4 subtree audit](PERFORMANCE_PHASE4.md) maps Compose work to individual UI components. Keep diagnostic probes in an isolated build and use uninstrumented captures to compare frame times.

The [Phase 5 component replay](PERFORMANCE_PHASE5.md) isolates archive overflow from the search layout and records the before, candidate, and repeat-baseline runs.

The [scrolling replay](PERFORMANCE_SCROLLING.md) separates forward motion into new rows, flings, reverse motion, and Paging append traces at measured handset refresh rates.

## Scheduling and storage

- Process one bounded history page at a time. Use 32 rows on constrained devices with a visible window, 64 rows on other visible, power-limited, or constrained devices, and up to 128 otherwise. Keep the chosen limit through validation. Leave a CPU core available where possible and cap the background pool at four workers, or two on low-RAM devices and devices with four or fewer available CPUs. Use one worker during recent input, battery saver, supported moderate thermal warnings, or while a window is visible on a constrained device. Allow at most two workers in an idle visible window. Check incoming SMS and the interactive worker budget between messages.
- Prepare decisions and read relevant Contacts data outside the routing mutex. Recheck contact revision and permission before using the snapshot. Keep provider revalidation and the permission and rules checks at the write boundary. Verify an exhausted tail independently. Apply routing, predictions, and the checkpoint atomically, including stale ID cleanup and existing manual and adaptive protections. Let incoming receipt work take precedence at page and commit boundaries.
- Share and coalesce archive invalidation for Paging, unread counts, and other observers. Emit new provider changes separately so read state and arrivals do not wait behind history scan throttling. Keep paged results anchored by row keys and preserve loaded content during refresh.

## First display, scrolling, and search

- Initialize optional tools and observe aggregate adaptive state when needed. Coalesce nonurgent contact-history review away from startup. Start all-SIM paging once inbox preferences are available. Wait for subscription lookup when a saved SIM filter actually needs it.
- Keep authorization checks at their use boundaries. Seed process-wide access observers asynchronously and let a current access update take precedence over their initial snapshot. Read notification status off the main thread and tie refreshes to the lifecycle or settings state that requested them.
- Compose Settings groups as they approach the viewport. Keep keyboard insets and navigation offsets in layout, and preserve the existing transition effects. Pass row-specific state to list items and keep their stable keys, content types, and page-boundary behavior.
- Keep conversation first load to one page and retain the same refresh anchors, prefetch distance, and retained-page limit. Read viewport-derived state in the smallest scope that needs it. Scan existing visible items directly when only one item is needed.
- Bound display caches, and key formatted data by its locale and formatting context. Reuse prepared text and contact data while preserving permission checks and revision invalidation. Keep provider queries, display-sized avatar decoding, and paged message-body preparation off the main thread. Share concurrent reads of the same contact or avatar.
- Use plain text layout for conversation previews when the base typography already supplies the required font. Include preview styling in the text cache key so locale and theme changes use the correct representation.
- Prepare normalized plain previews while loading paged search results so a new Persian row measures its final text on first display. Use the existing annotated text path when the base typography needs font spans.
- Normalize other previews on demand in the screen's bounded cache. Render the final text on the first measure and use a shared, bounded executor for Compose text measurement where supported.
- For a repeated row action with a fixed icon, use the fixed icon rendering path while retaining the shared press feedback, ripple, and accessibility behavior.
- Use the first eligible descending inbox window to resolve conversation heads. Keep the ordered lookup for subsequent windows and other sort directions. Use narrow initial reply queries and broaden the window only when the leading messages are archived. Keep search cancellable and preserve Persian matching, sort order, and routing scope. In conversation searches, match within bounded provider windows before acquiring the routing lock and joining matching rows with Room. Skip Room lookups for empty match batches and advance by the last provider row.

## Debug Performance Recorder

Open Settings → Diagnostics → Performance Recorder in a Debug build. Start a session manually or arm recording for the next app launch. Lightweight mode records component aggregates, slow operations, and paging events. Enable detailed recording for per-invocation spans, viewport samples, and heartbeat stacks. The recorder survives navigation and activity recreation. Stop and export to a destination you select, or export or delete a saved session from the same page. Each session is limited to 30 minutes or approximately 100 MiB of raw records. Files stay in private no-backup storage, including recoverable partial sessions after process termination.

The ZIP contains `session.json` for build, device, capabilities, limits and loss counters, `frames.csv` for Android frame metrics, `events.jsonl` for correlated UI and data spans, `resources.csv` for one-second resource samples and five-second PSS samples, `stalls.jsonl` for long frames and heartbeat samples, and `summary.json` plus `summary.md` for aggregates. Event and frame times are monotonic nanoseconds relative to the session origin. Missing values are empty or omitted. Span IDs are session-local and can reference a parent. Operation distributions report inclusive durations independently to avoid summing nested spans.

Android frame deadlines are used when reported. Refresh-budget estimates, lost frame callbacks, and recorder queue losses are identified separately. Attribute frames to the screen and interaction at intended vsync when the timestamp is available. Report callback-time fallback and unavailable attribution separately from frame deadline metrics. Input-to-draw latency, scroll velocity and fling classification are estimates. Heartbeat stacks are bounded samples. Frame data describes app rendering and cannot establish physical display presentation or GPU utilization. Startup capture begins when the next-launch setting has been read and the window listener attaches. Exports report writer CPU separately from the unavailable total recorder overhead. The recorder adds Debug measurement overhead and stores no message contents or contact identifiers.

## Memory evidence

The audit's raw samples showed native heap allocations falling from about 186 MiB after the scan to about 54 MiB during later scrolling on the same process, while concurrent GC activity spiked during the scan. The traces have no native allocation stacks. Keep image cache limits tied to feature-specific allocation evidence. Compare peak and cooled-down memory under the same workload before drawing conclusions about retention.

- Limit concurrent contact avatar loads. Release private decode buffers after drawing the final thumbnail into its own bitmap. Preserve the lifetime of images held by caches and the UI.
- Keep wallpaper color processing keyed to the selected effect values. Recalculate crop geometry when the drawing area changes and reuse the drawing modifier when the image and its effects stay the same.
- Keep diagnostic writes batched. Reuse a single retained-segment inventory for each read or write and preserve existing retention and event budgets. Compare diagnostics enabled and disabled under the same foreground workload before attributing CPU or frame delays to logging.
