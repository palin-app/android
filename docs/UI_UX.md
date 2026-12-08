# PALIN UI and UX

[نسخه فارسی](UI_UX.fa.md)

This is the canonical design reference for the Android app. It records the current Jetpack Compose and Material 3 implementation. Source links are relative to this document. Read this guide before changing UI, reuse the existing tokens and components, and update this guide in the same change when a design-system value or behavior changes.

## Theme and design tokens

Android 12 and newer use the saved app night mode for the native splash background and system icon contrast. System mode follows Android, and Dark and Amoled share the black launch background. Older Android versions use the in-app loading view and AppCompat day/night resources.

[PersianTheme.kt](../app/src/main/kotlin/org/persiansms/app/design/PersianTheme.kt) installs a fixed color scheme, shared shapes and localized typography. `ThemeMode` in [SettingsRepository.kt](../app/src/main/kotlin/org/persiansms/app/data/SettingsRepository.kt) persists System, Light, Dark or Amoled. The default is Dark. System selects the light or dark palette from Android. `MainActivity` matches edge-to-edge system bar icon colors to the active app or conversation appearance.

Use `MaterialTheme.colorScheme` for standard surfaces and their paired foregrounds. Panels use surface container roles, secondary text uses `onSurfaceVariant`, primary actions use `primaryContainer` with `onPrimaryContainer`, and destructive text uses `error`. `floatingBarTint()` is `#38383A` in dark modes and `surfaceContainerLow` in light mode. `unreadBadgeColor()` is `#C44E1E` in dark modes and `#E65B17` in light mode. The same accent marks checked switches.

Explicit app roles are listed below. Unspecified roles inherit their Material 3 scheme defaults.

| Color role | Light | Dark | AMOLED override |
| --- | --- | --- | --- |
| `primary` | `#343438` | `#E2E2E4` | Inherits Dark |
| `onPrimary` | `#FFFFFF` | `#202022` | Inherits Dark |
| `primaryContainer` | `#DDDDE0` | `#4A4A4C` | Inherits Dark |
| `onPrimaryContainer` | `#202023` | `#F8F8F9` | Inherits Dark |
| `inversePrimary` | `#E2E2E4` | `#505052` | Inherits Dark |
| `secondary` | `#58585F` | `#C5C5C8` | Inherits Dark |
| `onSecondary` | `#FFFFFF` | `#252527` | Inherits Dark |
| `secondaryContainer` | `#E1E1E5` | `#373739` | Inherits Dark |
| `onSecondaryContainer` | `#48484E` | `#B8B8BB` | Inherits Dark |
| `tertiary` | `#505056` | `#BCBCBF` | Inherits Dark |
| `onTertiary` | `#FFFFFF` | `#262628` | Inherits Dark |
| `tertiaryContainer` | `#E4E4E7` | `#2D2D2F` | Inherits Dark |
| `onTertiaryContainer` | `#08080A` | `#F8F8F9` | Inherits Dark |
| `background` | `#F1F1F3` | `#000000` | Inherits Dark |
| `onBackground` | `#08080A` | `#F8F8F9` | Inherits Dark |
| `surface` | `#FCFCFF` | `#171719` | `#000000` |
| `onSurface` | `#08080A` | `#F8F8F9` | Inherits Dark |
| `surfaceVariant` | `#E2E2E6` | `#323234` | Inherits Dark |
| `onSurfaceVariant` | `#707076` | `#A9A9AD` | Inherits Dark |
| `surfaceTint` | `#343438` | `#E2E2E4` | Inherits Dark |
| `inverseSurface` | `#303033` | `#E5E5E7` | Inherits Dark |
| `inverseOnSurface` | `#F2F2F4` | `#29292B` | Inherits Dark |
| `error` | `#A23240` | Material 3 default | Inherits Dark |
| `onError` | `#FFFFFF` | Material 3 default | Inherits Dark |
| `errorContainer` | `#FFDADD` | Material 3 default | Inherits Dark |
| `onErrorContainer` | `#61121F` | Material 3 default | Inherits Dark |
| `surfaceBright` | `#FCFCFF` | `#4A4A4C` | Inherits Dark |
| `surfaceDim` | `#DADADD` | `#171719` | Inherits Dark |
| `surfaceContainerLowest` | `#FFFFFF` | `#000000` | Inherits Dark |
| `surfaceContainerLow` | `#FCFCFF` | `#171719` | `#101012` |
| `surfaceContainer` | `#F2F2F4` | `#262628` | Inherits Dark |
| `surfaceContainerHigh` | `#E8E8EB` | `#3A3A3C` | Inherits Dark |
| `surfaceContainerHighest` | `#DADADD` | `#4A4A4C` | Inherits Dark |
| `outline` | `#74747B` | `#858589` | Inherits Dark |
| `outlineVariant` | `#E8E8EB` | `#3A3A3C` | Inherits Dark |

### Conversation palette

`chatPalette()` supplies the semantic message colors. Dark and AMOLED share the dark chat palette. An explicit Dark conversation uses the Dark scheme's `surface` behind messages. An explicit AMOLED conversation uses black.

| Token | Light | Dark |
| --- | --- | --- |
| `background` | `#F8F8FA` | `#000000` |
| `incoming` | `#EFEFF0` | `#454545` |
| `outgoing` | `#008473` | `#00806B` |
| `onOutgoing` | `#FFFFFF` | `#F8F8F9` |
| `link` | `#1E42A6` | `#85B6FF` |
| `metadata` | `#606064` | `#9E9E9E` |
| `composer` | `#EFEFF0` | `#262626` |
| `sim` | `#825015` | `#FFB33A` |

### Typography

Persian uses bundled Vazirmatn Regular and Medium. English uses `FontFamily.Default`. The app takes each role's weight from Material 3 `Typography()` and applies a locale list and content-aware text direction. Values are in sp.

| Role | Font size / line height |
| --- | --- |
| Display large / medium / small | 44 / 66, 38 / 56, 33 / 50 |
| Headline large / medium / small | 30 / 45, 26 / 39, 23 / 35 |
| Title large / medium / small | 20 / 30, 16 / 26, 14 / 23 |
| Body large / medium / small | 16 / 28, 14 / 25, 12 / 21 |
| Label large / medium / small | 15 / 24, 13 / 21, 11 / 18 |

`ThreadHeader` uses a 22 sp semibold identity with a 28 sp line height. `SmsBubbleText` scales `bodyLarge` and a 26 sp base line height. `MessageStampLabel` uses `bodySmall` with an 18 sp line height. Preserve font scaling and allow long content to wrap where the current component does.

### Spacing, shapes and icons

| Token or component | Value |
| --- | --- |
| `Space.tiny`, `small`, `compact`, `medium`, `gutter` | 4, 8, 12, 16, 24 dp |
| `Space.large`, `extraLarge`, `touch`, `contentWidth` | 32, 40, 48, 640 dp |
| Material shapes `extraSmall`, `small`, `medium`, `large`, `extraLarge` | 8, 12, 16, 24, 32 dp |
| Secondary page and sheet navigation actions | 48 dp target. 22 dp icon in light mode. 20 dp icon on a 32 dp glass face in dark mode |
| `TonalIcon` and default `BrandIcon` | 40 dp outer size |
| `DestinationRow` unframed leading icon and trailing arrow | 20 dp and 18 dp |
| `SettingsChoice` check, `SettingsArrow`, theme preview | 20 dp, 18 dp, 56 × 40 dp |
| `messageBubbleShape` defaults | 20 dp on all four corners |
| `AppDropdownMenu` | 208–288 dp wide, 4 dp vertical offset, large shape, hairline border |
| `glassSurface` and `lightFloatingShadow` | 1 dp rim in light and 1.5 dp in dark. Light shadow has a 5 dp blur and a 2 dp vertical offset |

Use existing [vector drawables](../app/src/main/res/drawable) and their semantic roles. Use circular or pill treatments where the component already uses `CircleShape`. New screens should select spacing from `Space` and inherit shapes from the theme. Screen-specific dimensions stay with their owning component.

## Shared components

| Source | Components and usage |
| --- | --- |
| [NavigationSurfaces.kt](../app/src/main/kotlin/org/persiansms/app/design/NavigationSurfaces.kt) | `PageToolbar` for a secondary page title and Back. `SheetHeader` for title, optional Back and Close. `AppDropdownMenu` for anchored actions. `ActionSheet` for a scrollable list of actions. `SlidingSheet` for custom and multistep sheets. Use its dismissal callback to navigate after the hide animation. |
| [NavigationSurfaces.kt](../app/src/main/kotlin/org/persiansms/app/design/NavigationSurfaces.kt) | `AppPanel` for grouped surfaces, `AppPanelDivider` for inset separators, `DestinationRow` for destinations with an optional icon or card treatment, and `SelectionToolbarSurface` for contextual actions. |
| [AppMotion.kt](../app/src/main/kotlin/org/persiansms/app/design/AppMotion.kt) | `AppIconButton` for labeled icon actions and `AppAlertDialog` for centered confirmation or detail. Use `ExplicitDismissDialogProperties` from `Components.kt` for workflows that require explicit controls. Use `AnimatedPage`, `pressFeedback` and `chevronMotion` for existing interaction patterns. |
| [Components.kt](../app/src/main/kotlin/org/persiansms/app/design/Components.kt) | `BrandLockup`, `BrandIcon`, `localizedAppVersion`, `PageHeading`, `DetailRow`, `AppIcon` and `primaryButtonColors()`. In-app branding uses the full-color chat-and-shield artwork from `config/app-icon.png`. Android uses the same artwork in launcher masks and a monochrome derivative for themed icons and notifications. |
| [Components.kt](../app/src/main/kotlin/org/persiansms/app/design/Components.kt) | `AppSwitchIndicator` renders a passive switch inside a full-row `toggleable` with `Role.Switch`. Checked has an orange track and a white thumb with a check. The checked thumb is on the physical right in both layout directions. The row still mirrors with the language. |
| [UnicodeTextField.kt](../app/src/main/kotlin/org/persiansms/app/design/UnicodeTextField.kt) | `UnicodeTextField` handles Message, Search, Phone and Name. Search has a glass pill and an accessible label. Phone fields force LTR and use a phone keyboard. Composer fields retain selection, IME composition, cursor and emoji insertion. |
| [LoadingFeedback.kt](../app/src/main/kotlin/org/persiansms/app/design/LoadingFeedback.kt), [EmptyState.kt](../app/src/main/kotlin/org/persiansms/app/design/EmptyState.kt) | `showLoadingFeedback` waits 300 ms. `InlineLoadingProgress` reserves 4 dp and uses a localized description. `LoadingListPlaceholder` uses 72 dp rows, or 60 dp in selection panels. `EmptyState` provides the shared icon, title, optional description and recovery action. |
| [SettingsScreen.kt](../app/src/main/kotlin/org/persiansms/app/feature/settings/SettingsScreen.kt), [SmsChrome.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/SmsChrome.kt) | `SettingsSection`, `SettingsRow` and the private `SettingsChoice` supply grouped and radio choices. `SmsIconButton`, `SmsMenu`, `SmsAvatar` and `SmsSelectionMark` supply conversation controls. The selection mark is 22 dp with a 14 dp check. Use selectable groups for exclusive options and retain the whole row as the touch target. |

## Screens and navigation

- **PALIN smart learning.** The tools menu card shows a green outline with a check when learning is on and a red outline with a cross when it is off. TalkBack reads the localized state from the card. The learning page shows the fixed model version, learning switches, feedback counts, effective training examples, decisions influenced and the last model update. Its learning history loads feedback on demand and resolves original messages from Telephony. Undo, deletion and reset use a confirmation dialog. The labeled SMS export opens Android's save picker directly from the learning sheet and the backup settings. The resulting JSON includes all eligible messages.

- **App shell and inbox.** [AppShell.kt](../app/src/main/kotlin/org/persiansms/app/AppShell.kt) owns destinations and Back behavior. Conversations, Spam and Contacts appear in that order. Contacts launches Android's contact picker. The bottom pill uses a maximum width of 320 dp scaled by font scale and a 20 dp bottom inset. On wide layouts the shell uses a navigation rail when width is at least 600 dp and usable height after the bottom inset is at least 320 dp. Compact content has 10 dp horizontal padding and wide content uses `Space.medium`. [ConversationList.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/inbox/ConversationList.kt) owns the list and places the daily cards and sticky controls. Conversation tabs scroll horizontally, and the gear opens Settings directly. Daily cards count the local day across filters and SIMs. They stay in an equal-width row and compact their single-line labels when space is limited. Returning to Conversations or Spam from another main destination starts its list at the top. Back from an open conversation preserves the list position. The list reserves room for the bottom overlay. New message uses a plus icon in a 56 dp button and scroll-to-top uses an up arrow with a top bar in a 36 dp face and a 56 dp touch target.
- **Contacts tab.** The Conversations tab strip includes conversations with saved numbers regardless of direction. Unsaved numbers must use the Iranian mobile format `09…` or `+989…` and have outgoing and incoming messages that count as interaction. Numeric service replies, verification codes, cancellation notices and incoming messages with opt-out instructions do not count. Contacts uses the shared conversation filters. The Add to contacts action opens Android’s new-contact editor with the conversation number prefilled.
- **Conversation filters.** The tab strip starts with All and Contacts, then shows active SIM slots in slot order and user folders. A horizontal drag on the conversation list moves one tab in layout direction and stops at either end. Vertical scrolling and the strip's own horizontal scrolling retain their gestures. The list gesture is disabled during search and selection. Each SIM tab scopes the conversation list to that subscription. Contacts and folders cover all SIMs, as does the Spam destination. Choose sort order and read status in labeled cards with wrapping single-select controls. Pinned-only has its own switch. Reset and Apply stay below the scrolling options and affect the sheet controls.
- **Tab loading.** Home startup preloads the available Conversation tabs and both Spam views. Switching tabs shows the loaded rows immediately when available, with refresh and further paging handled separately. A slow first read does not hold the startup screen indefinitely.
- **Today's messages.** Daily cards count incoming messages across all SIMs and filters. Each daily sheet shows one card per conversation using its latest qualifying incoming message for the local day. Opening a card dismisses the sheet and opens the full conversation in Conversations or Spam, as appropriate.
- **Mark all messages as read.** The Conversations filter sheet offers an action that covers unread messages in both destinations. The current filters and loaded pages do not limit it. The filter sheet shows when the action is running and the app reports completion, an empty scope, or an unfinished operation.
- **Conversation and composer.** [SmsMessageList.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/SmsMessageList.kt), [ThreadHeader.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/ThreadHeader.kt), [ThreadOptions.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/ThreadOptions.kt) and [SmsComposer.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/SmsComposer.kt) provide identity, search, actions, paged history, day separators and composer. Tapping the contact identity opens sender details in Conversations and Spam, where users can turn automatic archiving for that sender on or off and unblock numbers already on Android's blocklist. The reverse list anchors short history above the composer. It uses 8 dp top padding and 20 dp bottom padding with the composer or 8 dp without. SMS times sit beside their bubbles. Sending can show a status label, while send and delivery failures show an outlined error icon with a localized accessibility label. Date chips on photos use 10 dp horizontal and 6 dp vertical padding. Time and error indicators stay transparent, and time labels over photos use a contrast shadow. Opening a chat marks existing messages read in the current inbox or archive scope. Selection uses the contextual bar. The composer preserves drafts and uses a 48 dp-wide send action.
- **Emoji picker.** [MessageEmojiPicker.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/MessageEmojiPicker.kt) opens inline below the composer so the draft and cursor stay accessible. The AndroidX grid keeps its categories, recent emoji and variants. Search matches Persian or English names and keywords offline using Unicode CLDR 48 and fully qualified Unicode Emoji 17.0 data in the app assets. Search insertion uses the same composer selection as browsing. Opening the picker hides the keyboard. The grid shrinks when the keyboard is visible. Device keyboard switches back to the active keyboard for the message field.
- **Conversation options.** [ThreadOptions.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/ThreadOptions.kt) uses an `ActionSheet` with quick tiles for search and selection, a customization card, and rows for notification sound, folder and sending SIM. The settings rows show their current values. Labeled mute and pin tiles expose switch state and show a check when active.
- **Spam archive.** [SpamListControls.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/SpamListControls.kt) keeps SIM scope, search, filters and the wrench action for spam tools in the toolbar. Its conversations and single-messages selector collapses during scrolling and returns after a 100 ms settling delay. Both views put the latest archive additions first. Single messages use archive-date separators with sender identity, unread state, and the original message time below the bubble. Each message uses the shared chat bubble shape, colors, and text rendering. Tapping the row opens the matching message in its conversation. The overflow provides the restore action. [SpamToolsSheet.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/SpamToolsSheet.kt) shares one sheet across history scanning, adaptive filtering and bulk unsubscribe. While scanning, the history card shows an approximate time remaining after the current run has measured its processing rate. The card displays today's completion time or the number of local calendar days since the last completed scan. After completion, it shows messages added by that scan and the current Spam total. Back returns to the tools menu. Preserve restoration actions, list position and the fixed approval controls in [UnsubscribeApprovalPanel.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/unsubscribe/UnsubscribeApprovalPanel.kt).
- **Settings.** `DeviceInformationCard` appears above SMS access. The card centers a vertical stack with the phone icon at the top, followed by the heading, manufacturer and model, and a compact Android version label. The model can wrap at large font scales. The card only reads public Android build information. The overview groups Appearance, Language, Calendar, Notifications, backup, Diagnostics and About. The About card shows the app version beside the app name. The App Lock page offers a masked numeric PIN or Android phone security, with a choice of screen-off, 5-minute, or 10-minute locking. Changing an active lock requires fresh authentication. The lock screen covers all app destinations and opens Android authentication automatically when phone security is selected. Each detail page returns to the overview. `AppearanceSettings`, `LanguageSettings` and `CalendarSettings` use exclusive choices. [NotificationSettingsScreen.kt](../app/src/main/kotlin/org/persiansms/app/feature/settings/NotificationSettingsScreen.kt) includes sound, vibration, previews, access and system notification settings.
- **Onboarding.** [OnboardingScreen.kt](../app/src/main/kotlin/org/persiansms/app/feature/onboarding/OnboardingScreen.kt) uses a Compose pager in a 480 dp-wide column with native RTL/LTR navigation. The progress indicators are 8 dp tall with widths of 8 dp inactive and 24 dp active. The first page shows fictional SMS examples. The privacy page uses local, theme-aware illustrations with finite Compose motion. The permissions page groups required SMS access and optional permissions in separate panels, with a check icon for granted access and individual Allow actions. Request the default SMS role and any missing SMS permissions on separate user actions. After an unsuccessful required-access attempt, the shared help panel in [SmsAccessSettings.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/SmsAccessSettings.kt) offers conditional Restricted Settings guidance on API 35+ and a link to Android app info. Returning from settings refreshes access. In the final step, Scan starts the history review and shows its progress. Start becomes available at 3% or when the scan completes.
- **Notifications.** [SmsNotifications.kt](../app/src/main/kotlin/org/persiansms/app/sms/SmsNotifications.kt) uses Android's messaging notification UI. Private notifications can show the sender avatar and previews, while public lock-screen content is generic. Preserve read, reply and eligible copy-code actions and respect muted threads and preview settings. On Android 8 and newer, the launcher badge uses unread inbox counts and follows the launcher and channel settings. A silent notification supplies unread messages that are absent from conversation notifications. Historical scanning reconciles silently.
- **Long messages.** Conversation bubbles show up to ten rendered lines. The bubble and its overflow footer share one press target that opens a full-screen reader. The reader keeps Android's system bars visible. Text scrolls and fades behind the floating glass controls, with enough scroll space for the final line to clear them. Back returns to the same conversation position. A long press retains the message actions.
- **Verification codes.** In conversations and the full message reader, recognized codes are underlined and tapping the digits copies the original code using the sensitive clipboard option.
- **Sender direction.** Conversation identities and notification sender labels isolate numeric addresses left to right, including international prefixes and spaced digit groups. Direction controls in sender labels are filtered for display. Stored addresses, names and SMS bodies keep their original values.
- **Notification avatars.** PALIN supplies a circular sender avatar to Android's native messaging template for collapsed and expanded notifications. Android controls the surrounding notification chrome.
- **Diagnostics.** [DiagnosticsSettings.kt](../app/src/main/kotlin/org/persiansms/app/feature/settings/DiagnosticsSettings.kt) has one switch, on by default, search, severity/category/component/date filters, 30 events per page, selectable structured details, JSON/TXT export, sharing and confirmed clearing.

- **SMS backup.** The backup panel uses title-only rows for all-message backup, spam backup, training backup, labeled-message export, and restore. The training backup confirmation explains exclusions and the sensitivity of retained messages before document selection and password entry, or opens the existing contacts permission prompt. Progress and cancellation use the shared backup controls. A successful export shows counts, reduction, and file size in the result panel.

The history scan posts a silent progress notification while it runs. The notification shows a percentage when the message count is available and disappears when the scan pauses or stops.

## Conversation appearance and inheritance

[ThreadCustomizationScreen.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/ThreadCustomizationScreen.kt) is shared by **Settings → Global conversation appearance** and **Customize conversation**. A sample conversation previews the header, composer and message settings using the shared palette and wallpaper and bubble rendering. Wallpaper, Colors and Layout use a labeled segmented selector. Each section shows the current scope and its reset action beneath the controls. The footer keeps Save and Cancel available. Save applies the draft immediately. Cancel and Back discard unsaved edits.

- At 560 dp of content width and 264 dp of editor body height with regular font scaling, preview and controls are side by side. At narrower widths with at least 400 dp of body height, the preview stays above the scrollable controls. Shorter layouts and larger fonts scroll the preview and controls together. The footer stays below the scroll area.
- [ThreadStyleControls.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/ThreadStyleControls.kt) groups wallpaper sources into visual tiles, photo controls into crop and image adjustments, and colors into incoming, outgoing, and header and composer groups. Layout presents visual theme options ahead of message controls. Use the preview's **Crop** action before dragging or pinching. Crop sliders give an alternative to gestures. The color picker uses the shared bottom sheet with a live color sample, selectable swatches and a six-character hex input. Apply and Default update the editor draft after sheet dismissal.

- Global conversation appearance applies to existing and future threads that inherit it. Editing an inherited thread starts from the global style and saves a complete thread override. That override takes precedence as a whole. **Use global appearance** previews inheritance and removes the override on Save. **Reset defaults** in the global editor previews the built-in conversation defaults and applies them on Save.
- [ConversationStyle.kt](../app/src/main/kotlin/org/persiansms/app/data/ConversationStyle.kt) and `SettingsRepository` persist the global profile and each optional thread override separately in DataStore. Older custom styles remain overrides. Sound and sending SIM are independent of appearance. Shared wallpaper files remain available while either scope references them.

- The App theme option follows the main app theme. Light, Dark and AMOLED apply to the scope of the conversation profile. Default, Calm and Contrast are legacy bubble presets. Explicit color overrides take precedence over the preset palette.
- Default background follows the theme and preset. Solid color or a picked image overrides only the message pane. Custom backgrounds and non-default presets use the large 24 dp rounded shape on the message pane and its preview. The header and composer have independent color overrides. A custom header color fills a pill-shaped surface in the conversation and its live preview. An image supports pinch, drag and accessible crop sliders. Zoom is 1–3×, crop axes are −1 to 1, blur levels are 0–6, brightness is 55–145%, and dimming is 0–80% with a 25% default.
- Customize text and bubble colors separately for incoming and outgoing messages. [ConversationVisuals.kt](../app/src/main/kotlin/org/persiansms/app/feature/sms/ConversationVisuals.kt) uses a 4.5:1 contrast threshold for custom text and falls back to readable black or white. It uses readable foregrounds for custom chrome. Date and time text can use an opaque backplate on a photo.
- Bubble radius is 0–32 dp, default 20 dp, with the smaller lower corner at 30% of the radius. Message spacing is 4–28 dp, default 16 dp. The conversation has zero horizontal inset for the built-in appearance and 8 dp on both sides when the resolved style is customized. The live preview always uses 8 dp to keep sample bubbles clear of the card border. Text scale inherits the app setting unless overridden. The allowed range is 87.5–200%. Preserve the message sides, timestamp placement, header structure, composer and navigation.

## Motion, accessibility and localization

`AppMotion` defines feedback at 160 ms, layout at 220 ms and page movement at 260 ms. Its cubic Bézier curves are standard `(0.2, 0, 0, 1)` and enter `(0.05, 0.7, 0.1, 1)`. The shared press animation scales to 0.93. `AnimatedPage` fades peer screens and mirrors directional travel for deeper screens with a maximum offset of 28 dp. Use Compose motion so Android's animator scale applies. Keep a single interactive page during navigation. Use stable list keys and defer sheet navigation until dismissal.

Use heading and role semantics, localized labels on icon buttons, selected or checked state on choices, and descriptive progress. Hide decorative icons and inactive transition controls from accessibility. Keep controls keyboard and TalkBack reachable, preserve full touch targets, and support large fonts with wrapping or scrolling. Use text or checkmarks alongside color for state. Avoid exposing message text or identifiers in diagnostics or accessibility labels for unrelated actions.

Localized strings and accessibility labels live in [values/strings.xml](../app/src/main/res/values/strings.xml) and [values-fa/strings.xml](../app/src/main/res/values-fa/strings.xml). [AppLanguage.kt](../app/src/main/kotlin/org/persiansms/app/data/AppLanguage.kt) supplies Persian, English and Follow device via Android per-app localization. Persian is the first-launch default. `LocalAppLocale` drives typography and digit formatting, while `LocalAppDateLocale` drives calendar formatting. Use start/end alignment and auto-mirrored navigation vectors. Preserve original SMS and contact text. Keep phone numbers, OTPs and technical JSON readable in LTR. Persian UI copy uses plain modern spelling and preserves meaningful half-spaces.

The calendar can follow the app language or explicitly use Solar Hijri or Gregorian. Date helpers in `SmsDates.kt` use Android ICU and can render English Solar Hijri dates such as `17 Azar`. Calendar choice affects formatting and keeps stored timestamps and the app layout independent. The message clock respects Android's 12/24-hour preference.

## Images and rendering performance

- Use `BrandIcon` for the launcher bitmap and `SmsAvatar` for contacts. [SmsContacts.kt](../app/src/main/kotlin/org/persiansms/app/sms/SmsContacts.kt) uses sampled decoding and bounded contact and avatar caches. Localized illustration assets use the shared empty or onboarding components.
- [ConversationWallpapers.kt](../app/src/main/kotlin/org/persiansms/app/data/ConversationWallpapers.kt) limits selected encoded input to 32 MiB and source dimensions to 150 megapixels. It samples to a maximum 1440 px edge, re-encodes JPEG at quality 84, and uses a 12 MiB bitmap LRU. Blur variants use reduced-size images. The photo picker falls back to document selection on older systems. Drafts are temporary, saved files use private no-backup storage, and replaced or unreferenced images are cleaned up.
- Draw the wallpaper once behind the scrolling message area, with `drawWithCache` for crop, brightness and dimming. Keep decoding and CPU work off the UI thread. Reuse shared glass and shadow drawing and use draw- or layout-phase reads for changing visual state where practical.
- Keep message histories and search results paged through `SmsPagingRepository`. Retain stable lazy keys and content types, loaded content through refresh, and cancellable provider queries. Reuse the text and contact caches. Keep observer and progress updates scoped to the affected surfaces. Use determinate progress when a total exists.
- Follow the verification rules in [AGENTS.md](../AGENTS.md) and [DEVELOPMENT.md](DEVELOPMENT.md). [ARCHITECTURE.md](ARCHITECTURE.md) describes data flow and [PRIVACY.md](PRIVACY.md) describes storage and privacy behavior.

