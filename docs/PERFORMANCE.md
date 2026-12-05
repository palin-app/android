# PersianSMS performance

The [real-device audit](PERFORMANCE_AUDIT.md) is the before-optimization baseline. It recorded 33.3% archive jank and 370% app CPU during scanning at 120 Hz, compared with 18.3–19.4% jank during archive scrolling alone. Cold startup had a 1,815 ms median on the installed Debug build. Compare future measurements on the same handset, corpus, refresh rate, startup path, and thermal conditions. Use a profileable release-like build with controlled ART compilation for release conclusions.

## Scheduling and storage

- Process one bounded history page at a time. Use 32 rows on constrained devices with a visible window, 64 rows on other visible, power-limited, or constrained devices, and up to 128 otherwise. Keep the chosen limit through validation. Leave a CPU core available where possible and cap the background pool at four workers, or two on low-RAM devices and devices with four or fewer available CPUs. Use one worker during recent input, battery saver, supported moderate thermal warnings, or while a window is visible on a constrained device. Allow at most two workers in an idle visible window. Check incoming SMS and the interactive worker budget between messages.
- Prepare decisions and read relevant Contacts data outside the routing mutex. Recheck contact revision and permission before using the snapshot. Keep provider revalidation and the permission and rules checks at the write boundary. Verify an exhausted tail independently. Apply routing, predictions, and the checkpoint atomically, including stale ID cleanup and existing manual and adaptive protections. Let incoming receipt work take precedence at page and commit boundaries.
- Share and coalesce archive invalidation for Paging, unread counts, and other observers. Emit new provider changes separately so read state and arrivals do not wait behind history scan throttling. Keep paged results anchored by row keys and preserve loaded content during refresh.

## First display, scrolling, and search

- Initialize optional tools and observe aggregate adaptive state when needed. Coalesce nonurgent contact-history review away from startup. Start all-SIM paging once inbox preferences are available. Wait for subscription lookup when a saved SIM filter actually needs it.
- Compose Settings groups as they approach the viewport. Keep keyboard insets and navigation offsets in layout, and preserve the existing transition effects. Pass row-specific state to list items and keep their stable keys, content types, and page-boundary behavior.
- Bound display caches, and key formatted data by its locale and formatting context. Reuse prepared text and contact data while preserving permission checks and revision invalidation. Keep provider queries, image decoding, and text preparation off the main thread.
- Use the first eligible descending inbox window to resolve conversation heads. Keep the ordered lookup for subsequent windows and other sort directions. Use narrow initial reply queries and broaden the window only when the leading messages are archived. Apply the same cancellable Persian search rules and scope before materializing matching rows. Skip Room lookups for empty match batches.

## Memory evidence

The audit's raw samples showed native heap allocations falling from about 186 MiB after the scan to about 54 MiB during later scrolling on the same process, while concurrent GC activity spiked during the scan. The traces have no native allocation stacks. Keep image cache limits tied to feature-specific allocation evidence. Compare peak and cooled-down memory under the same workload before drawing conclusions about retention.
