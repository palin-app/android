# Anti-spam engine

[نسخه فارسی](ANTI_SPAM_ENGINE.fa.md)

PALIN AI powers Android routing. PALIN 1.2 uses model ID `palin`, routing revision `66`, and probability threshold `0.8296217775156474`. It continues PALIN 1.1 with coefficients fitted to reviewed Persian spam feedback. The vocabulary, IDF, block weights, calibration, and essential-message protections are unchanged. Kotlin loads the asset once, off Main, and evaluates word and character TF-IDF blocks offline. Classification failures leave the message visible. An app-private `no_backup/use-v58` marker selects emergency V58 routing at process startup.

The routing revision lets a requested history scan revisit previously classified messages while preserving manual decisions.

PALIN Debug can evaluate the private PALIN 1.4 review checkpoint from the ignored `app/src/debug/assets/palin.pack` path. Routing revision 67 uses the same feature vocabulary, threshold, calibration, and protections. The continuation deduplicates confirmed spam and evaluates similar-text groups in separate folds. Its local evaluation routed 52 of 108 unique feedback messages to Spam, with 34 recognized when their groups were held out. Across 828 labeled normal controls and 1,666 previously routed spam controls, it added no false positives and preserved the previous spam routes. The Release build uses PALIN 1.2 and routing revision 66.

Inference and essential matching in `sms/classification` accept one message and return a deterministic decision. The Android adapter handles asset loading and selects the routing version.

1. `ClassificationText` creates a bounded matching copy with the shared Persian normalizer. The original message stays in Telephony.
2. `PalinProtection` preserves actual authentication, completed bank activity, account security and evidenced service notices. `PalinCommercialEvidence` corroborates checkout codes, public service catalogs, conditional trading rewards and acquisition offers with separate textual cues. The exceptions require a qualifying model score and respect independent evidence of a credential, transaction or account event.
3. PALIN supplies the promotion decision for new and historical messages. V58 emergency routing keeps its keyword filter and sent-reply checks. A base-model promotion from a saved contact also requires independent textual evidence of an explicit solicitation.
4. The platform layer applies per-message overrides first, followed by explicit sender rules and individual feedback for identical text. A history scan applies routing and commits a resumable checkpoint in bounded pages. The startup path resumes an interrupted scan with the same routing revision. Spam remains recoverable.

Rule patterns are compiled at declaration. The classifier caps input at 16,384 UTF-16 code units. Scored rules cap collected matches per rule. The contextual matcher checks separate evidence spans in a bounded window around the offer or call to action. If a recursive regex exhausts the stack, the routing adapter treats it as a classification failure and leaves the message visible. Keep added expressions bounded and consider overlapping branches on long inputs.

Keep the classifier version stable for structural refactors. When evidence or decisions change, document the reason and bump the version so old predictions can be reconsidered. Use fabricated examples and record both expected promotions and the protected cases they resemble. Stored predictions and reason codes are internal.

## PALIN Base and PALIN Adaptive

The production pack stays outside the public source tree. Its TF-IDF vocabulary includes corpus-derived word and character sequences, so redistribution requires a separate privacy and rights review. Public source builds can exercise the routing code and fabricated regression fixtures without the production pack. [Source release checklist](RELEASING_SOURCE.md)

The base scorer uses the frozen 210,042 word and character TF-IDF features with the original scaling and calibration. PALIN Adaptive learns from active labels for individual messages across all categories. It stores a salted fingerprint of the original text and bounded salted fingerprints of normalized three-word phrases. Saved labels are recovered from their verified original messages when the feature format changes.

Per-message manual choices take priority. For a different message with identical text, the latest explicit label applies even if the base score or its protections disagree. Similarity uses substantial overlap across multiple consecutive phrases. A similar Ham example takes priority over similar Spam. Essential-message and saved-contact protection still governs inferred Spam. The learner leaves the base threshold intact.

Changes enqueue exact fingerprints and phrase anchors. Historical review uses the existing bounded, restartable index, updates known automatic routes, and respects manual overrides. Removing or undoing a label updates its effect on matching messages. History processing uses the existing silent reconciliation and excludes old messages from new-message alerts. The ledger allows 4,096 current labels and keeps one predecessor per identity for undo.

A confirmed sender rule archives past and future incoming messages from that sender. An individual decision takes priority over the rule. PALIN stores separately attributed salted samples for received messages and excludes explicitly restored messages from the sender evidence. This evidence transfers across senders only with six matching three-word phrases, at least 90 percent phrase overlap, and the automatic protections. Duplicate texts contribute one sample to the bounded matcher. Revoking a sender rule removes its samples and rechecks learned routes while preserving independent individual feedback and archives.

## PALIN Training Data

The UTF-8 JSON format uses `schema: palin-human-feedback` and `schemaVersion: 1`. The offline reader also accepts earlier exports named `palay-human-feedback`. The export includes incoming messages in Spam from manual moves, adaptive routing or user-selected sender rules, including retained copies with qualifying provenance. `falseNegatives` contains manual spam labels that disagree with a recorded engine decision. `otherHumanLabels` carries other manual spam labels. `adaptiveSpam` carries learned and sender-rule results, with `feedbackOrigin` recording the source. `falsePositives` is empty in a spam export. `decisionBeforeFeedback` contains the recorded model and routing context when available.

An export with `textRedacted: false` includes the original SMS text. `contentSha256` hashes the exported UTF-8 text, including line breaks. Each eligible message is exported once, so different messages with identical text share a hash. Review the content and verify inferred spam labels before using the file for training. The export has no separate sender fields, provider IDs, message timestamps, model weights or local fingerprints.

## Rule version 10

The outbound campaign rules combine an offer or broadcast purpose with independent evidence such as a recurring price list, enrollment terms, a public schedule, an acquisition action, or a feature announcement. Depending on the pattern, the rules also require a content link, an opt-out footer, or a reply instruction. The carrier catalog rule accepts multiple timed data allowances with a linked activation action as well as a catalog with distinct dial codes. Scored rules also recognize colloquial discount, financing, and purchase language.

| Fabricated promotion | Similar message that stays visible |
| --- | --- |
| Several grocery prices with a store location, a sale marker, and an opt-out footer | An itemized receipt confirming a completed purchase |
| Several mobile data plans with durations and an activation link | An activated package with an expiry or remaining data |
| A rental pitch with installment terms and a booking link | Confirmation of the recipient's reservation |
| A promotional announcement that a ticket feature is available on a site | A response to an individual support ticket |
| A public performance schedule with venue details and a program link | A confirmed registration or a notice that a booked event was moved |
| A financing offer with a product, terms, and an application link | A bill or a security notice, even when it contains a link |

The historical scan recalculates predictions from earlier rule versions while continuing to honor saved contacts and manual overrides.

## Rule version 11

The campaign matcher now recognizes short offers for rides, career training, tickets, initial medical booking, hosting and storage, installment subscriptions, seasonal retail, collateral-backed loans, and asset trading. It combines sector terms with independent sales cues such as pricing, an incentive, or an acquisition action. Business rules apply the same approach to trades, retail, hospitality, real estate, insurance, recruiting, and business services. Telecom rules look for an acquisition or activation message with a product, benefit, and link or dial code. No sender or brand list is required.

| Fabricated promotion | Similar message that stays visible |
| --- | --- |
| Internet taxi service promising affordable intercity rides with a booking link | A confirmed ride or assigned driver |
| Online consultation offered through a booking link and subscription footer | A scheduled medical appointment reminder |
| Three installment payments for a yearly subscription with a tonight-only deadline | A reminder that an existing installment is due |
| A cloud hosting campaign extended with free server time | A notice confirming renewal of the user's server |
| A link promoting commission-free asset purchases | A notice that the user's wallet deposit address changed |
| Fiber installation offered at a discount with a signup link | A network outage or a notice about an existing line |

Research references: [Persian SMS corpus study](https://zenodo.org/records/7832188), [advertising SMS examples by Inboxino](https://inboxino.com/sample-text-of-advertising-sms/), [home and professional services examples by Sanjagh](https://sanjaghapp.com/blog/article/%DB%B3%DB%B0-%D9%85%D8%AA%D9%86-%D8%AA%D8%A8%D9%84%DB%8C%D8%BA%D8%A7%D8%AA%DB%8C-%D8%A8%D8%B1%D8%A7%DB%8C-%D9%85%D8%B4%D8%A7%D8%BA%D9%84-%D8%AE%D8%AF%D9%85%D8%A7%D8%AA%DB%8C), and [ticketing SMS examples by Farapayamak](https://farapayamak.ir/news/cinema-theater-concert-marketing/).

## Rule version 12

The sector vocabulary now covers agriculture and livestock, mining and manufacturing, energy and environmental services, commercial freight and customs, training and sports, crafts and home production, care services, and technical services. A sector-specific term must accompany a sales offer and an invitation to act, with a contact route. Trade-fair invitations require an explicit exhibition location or visitor-registration cue and an invitation or launch cue, with a contact route or opt-out footer.

| Fabricated promotion | Similar message that stays visible |
| --- | --- |
| Wholesale livestock feed with a number for ordering | A notice that the recipient's feed shipment was unloaded |
| Industrial machinery sold directly with a link to request a quotation | The recipient's issued invoice or shipment tracking notice |
| Discounted solar installation with a booking link | A scheduled power outage due to maintenance |
| A free trial lesson and contact number for a language school | A student's exam result or a school closure |
| A trade-fair invitation advertising a new product and giving a booth number | A confirmed registration or an event cancellation |

Sector coverage was compared with the [UN economic activity classification](https://unstats.un.org/unsd/classifications/Family/Detail/27) and with Iranian SMS providers' [exhibition](https://farapayamak.ir/news/exhibition-advertising/) and [education](https://hamkaransms.com/Blog/school-university-sms-panel-and-message-template-2090/) use cases.

## Adaptive rule format 1

The built-in classifier remains authoritative for protected messages. A generalizable adaptive candidate needs a built-in promotional result or a commercial offer with independent textual corroboration. Unprotected unknown messages with at least six distinct substantive words can also supply a strict fingerprint following explicit feedback. A strict match retains normalized numbers and URLs in the digest input. The ordered context fingerprint generalizes variable fields and requires at least six distinct substantive terms after normalization. Saved contacts remain protected from learned-only filtering. The index and rules store salted digests without message text, addresses, URLs, or codes.

An enabled template can filter after the first valid explicit Spam correction. Only the latest vote per message counts. Review counts deduplicate feedback samples. One enabled matching Not Spam decision vetoes any matching learned rule and can also veto a built-in promotion. The veto applies across exact, context, and intent fingerprints. Feedback never affects an entire sender. Explicit individual moves train the matcher. Moving a conversation trains it only when the operation moves exactly one message.

Changes are queued by template, context, and intent fingerprints. Automatic history processing builds a checkpointed candidate index and processes dirty matches in batches of 64. The single-sample upgrade keeps existing votes and settings, queues existing matches, and derives context keys from available local examples in the background. Rules with unavailable examples retain their original fingerprint. Requested scans can apply the current rules when automatic history review is paused. Archive provenance distinguishes manual, built-in, and learned moves. Rechecks restore known automatic moves when their rule no longer applies. Existing archive rows without reliable provenance stay in place until the user moves them. Reconciliation updates only existing notifications silently.

The Spam menu provides learning and automatic history switches, counts, pattern management, undo, and confirmed reset. Manual decisions commit before optional learning. Undo rolls back the latest learning vote and preserves the message's explicit decision. Rule storage is capped at 2,048 patterns and 8,192 feedback events. At the feedback cap, negative evidence can replace the oldest positive vote. Diagnostics count ineligible samples, duplicate votes, and capacity limits.

## Built-in rule version 13

The rules recognize online course and webinar offers, job digests, cloud and web tools, application launches, abandoned checkouts, online groceries, brief store price lists, telecom plans, merchant credit, cashback, and investment promotions. They use message structure and corroborating cues across different senders and brands. Composed discount percentages and editorial funding invitations are interpreted in context.

The public broadcast filter recognizes political and election campaigns, religious observances and invitations, and conflict or military outreach through combinations of topic and broadcast cues. Authentication, essential services, and manual decisions retain precedence. An isolated topic word, country name, or place name does not trigger a move. Public broadcast decisions do not contribute adaptive training evidence.

Reference examples include the [Faradars campaign feed](https://t.me/s/faradars?before=6881), [Iranian SMS commerce examples](https://promall.io/blog/matn-payamak-tablighati), and the [organizer's description of the Ghadir broadcast](https://sabanews.ir/568193/%D9%85%D9%87%D9%85%D8%A7%D9%86%DB%8C-%DB%B1%DB%B0-%DA%A9%DB%8C%D9%84%D9%88%D9%85%D8%AA%D8%B1%DB%8C-%D8%BA%D8%AF%DB%8C%D8%B1-%D8%A8%D8%B1%DA%AF%D8%B2%D8%A7%D8%B1-%D9%85%DB%8C%E2%80%8C%D8%B4%D9%88%D8%AF-%DA%AF%D8%B3%D8%AA%D8%B1%D8%B4-%D8%A7%D9%84%DA%AF%D9%88%DB%8C-%D8%AC%D8%B4%D9%86-%D8%BA%D8%AF%DB%8C%D8%B1-%D8%A8%D9%87-%DB%B8-%DA%A9%D8%B4%D9%88%D8%B1-%D8%AC%D9%87%D8%A7%D9%86/).

## Built-in rule version 14

The seasonal matcher covers Iranian cultural, calendar, religious, and professional occasions alongside international retail events. Named dates and general campaign framing can corroborate an offer. The rules look for independent commercial signals such as a discount, qualifying purchase, prize, store location, or participation route. A greeting can qualify as brand outreach when it also carries a business signature, opt-out footer, and link. A festive greeting on its own remains visible.

The product and retail rules recognize merchant openings, shorthand prices and vouchers, model launches, growth and advertising tools, school exam preparation, webinars, campaign draws, and compact carrier plans. Individual account expiry, completed payments, existing appointments, and order confirmations keep their protection. Offers are matched by structure across senders and brands.

Sources: [Iranian cultural practices documented by UNESCO](https://ich.unesco.org/en/state/iran-islamic-republic-of-IR?info=elements-on-the-lists), [seasonal SMS examples by Radin Payamak](https://radinpayamak.com/blog/posts/influential-sms-strategies-seasonal-sales/), and [Iranian seasonal sale templates](https://icosms.ir/sale-sms-templates/).

## Built-in rule version 15

Three local phrase lists expand coverage of occasions and retail campaigns, Persian and English advertising language, and public religious, political, election, and conflict broadcasts. Matching uses normalized phrases within the bounded message text. An occasion phrase can support an independent offer with a contact or participation route. The general commercial fallback also requires an independent call to action or deadline. Public broadcast vocabulary supports a separate topic and public outreach cue.

The phrase lists contain 2,065 input entries, including overlapping spellings and repeated phrases. A dictionary hit, place name, brand, or opt-out marker alone cannot trigger a move. Protection for authentication, essential services, saved contacts, and manual decisions still applies.

## Built-in rule version 16

Short sale notices can qualify when a festival or sale headline appears alongside prices, discount values, or a call to order. The rules handle split-line vouchers, dental and medical offers with quotes or reply instructions, subsidized grocery promotions, wholesale electronics, web services, tourism and ride offers, live webinar invitations, and scheduled media and public broadcasts. The detection combinations work across senders and brands.

A monthly bill teaser with a fee-free credit pitch and an incentive can qualify when it omits identifying billing details. A generic numeric label attached to a shopping voucher can qualify when a discount, minimum purchase, content link, and opt-out corroborate the voucher. Explicit verification codes, security warnings, individual billing and appointment notices, and confirmed service events stay protected.

After a rule upgrade, the app starts a new bounded scan when the previous scan was completed or running and the SMS and contacts permissions are available. An initial history scan or a scan paused by the user still requires a user action. Saved contacts and message-level decisions apply during the new scan.

## Built-in rule version 17

Ringback-tone catalogs can qualify from a popular or selected tone heading, multiple track codes, a short-code activation instruction, and a recurring fee or preview cue. Ads that name the ringback service can also qualify when they combine a subscription or selection pitch with a purchase, preview, or activation route. Classification applies to individual messages across operators. Confirmed activation, renewal, and cancellation notices retain service protection.

## Built-in rule version 19

A promotion-only matching copy recognizes curated Persian noun inflections, common colloquial imperatives, selected Finglish and English equivalents, and variable spacing in compound words. It folds repeated letters only when they resolve to a known offer word. Authentication, essential-message rules, and the original message continue using their existing text paths. Built-in scoring uses message evidence independent of the sender.

New contextual rules require distinct nearby evidence for incentives, qualifying purchases, cart reminders, financing, mobile offers, catalogue sales, job and survey invitations, and public outreach. An event or product can appear before or after the call to action. A link, contact route, or offer word cannot trigger archive on its own. The original score thresholds still apply to the scored rules.

The essential-message rules recognize additional mobile quota and expiry statements and preserve emergency notices. An acquisition condition attached to an apparent status change can identify a future offer. Real billing, authentication, completed actions, active service facts, and essential information with an accompanying offer keep their protection.

An explicit solicitation supported by separate textual cues can qualify for automatic filtering even if the contact is saved. Contact lookup must still succeed. Saved contacts remain protected from learned-only filtering and conversation-wide moves. A user can explicitly move selected messages from a saved contact. Contact reviews and history scans can restore a known automatic archive when the message qualifies for protection. They preserve manual actions and entries without known automatic provenance.

| Fabricated promotion | Similar message that stays visible |
| --- | --- |
| An online catalogue with several prices and instructions for placing an order | A receipt confirming the items already paid for |
| A reward offered in exchange for first-time registration | A completed credit to the recipient's account |
| An advertised data plan with a duration and activation instructions | A report of remaining data on the recipient's current plan, even with a purchase link |
| An invitation to a public exhibition with participation instructions and a schedule | Confirmation of the recipient's existing registration |
| A discounted consultation offered via an acquisition call | An appointment reminder with the recipient's time |

### Adaptive intent fingerprint 1

An additional salted key combines a corroborated commercial purpose with at least six distinct substantive words. It disregards the order of those words, filler, grouped amounts, percentages, dates, links and codes, and folds selected close lexical forms. Generic promotion terms alone do not reach the minimum. The existing exact and ordered-context keys remain available. Historical reindexing derives the additional key from available feedback examples and leaves older keys in place when examples are missing. Storage limits and veto precedence are unchanged.

## Built-in rule version 20

The additional campaign matchers use a separate normalized view for Persian and Arabic spelling, colloquial calls to action, emoji separators, grouped amounts, shorthand tomans, and percentages. The original body and existing protection and fingerprint inputs retain their existing formats. URL hosts are transient matching context for content links. Host identity, sender identity, URL paths, and opt-out footers do not establish promotional intent.

| Family | Required corroboration |
| --- | --- |
| Retail price lists | Distinct priced product entries plus a commercial or deadline frame. A branch or discount cue with a delivery marker can support a compact catalogue. |
| Landing-page guides | A help or FAQ heading alongside a commercial subject and a separate invitation to read, enroll, or activate through a content link. |
| Wallet, cashback, credit, and asset campaigns | A monetary pitch plus a qualifying purchase, activation, application, fee term, or deadline, with a content link. A signed credit styled as a deposit can qualify when paired with a deadline and a linked offer. |
| Operator offers | A data bundle or ringback product, a purchase or activation invitation, and a distinct offer term, with a content link or dial code. The earlier track-code catalogue matcher still applies. |
| Media, courses, channels, apps, recruiting, and rewards | An offer or public outreach subject plus distinct enrollment, viewing, application, or participation cues. The required campaign frame or incentive depends on the family. |
| Public, ceremonial, and donation calls | A campaign subject, a distinct participation or donation request, and evidence of public distribution or an event schedule. |

The nearby-evidence matcher retains the archive threshold of seven. A strong subject scores four and a separate action scores three. A medium subject scores three and requires an additional independent term worth two. Supporting spans do not overlap and are evaluated within the existing context-distance bound. A content link or dial code is a routing prerequisite for some families.

Authentication, structured banking fields, completed payments, security alerts, service confirmations, and personal notices retain priority. A bare balance mention can be treated as an offer only when the same clause immediately qualifies it and the cashback matcher independently corroborates the campaign. Recorded numeric balances and completed transactions retain their existing protection. Applicant-specific recruitment updates also get service protection.

Version 20 uses the existing history scan and manual override flow. The confirmed new commercial families can supply an intent family to adaptive learning when the earlier context matcher did not recognize one. Existing exact keys, ordered context keys, protection checks, vote precedence, and sample limits continue to apply.

## Built-in rule version 21

The existing bounded evidence scorer now recognizes commercial lifecycle cues across more industries. Product browsing, a left cart, stock returning, and a price drop can support a retention decision. Trials, cross-brand offers, referral incentives, driver recruitment, and feature and milestone announcements each require additional independent terms or a clear invitation. Independent acquisition and benefit cues can qualify without a link. Body-level brand aliases are sector context only. Sender identifiers do not enter these decisions.

Operator offers now recognize personalized package selection, an invitation to buy or activate through a dial code, conditional internet gifts, and opt-in recurring recharge. A dated activation or recipient-specific expiry of an existing package retains service protection, including when the same message advertises another product. A conditional reward headline needs corroboration from acquisition terms. The narrow exception for a purported completed credit requires immediate qualifying language and yields to structured banking fields or a transaction reference.

The runtime uses the existing contextual and adaptive paths. Exact and ordered-context adaptive fingerprints retain their inputs. Public mobilization remains subject to specific solicitation and public context. Versioned historical review retains the existing provenance and manual override checks.

Local corpus review used normalized variable slots and bounded token-shingle matching to find recurring families. Repeated messages were inspected for service or transaction evidence before applying changes to runtime rules. The previously disputed examples remain a separate evaluation set.

Public wording references include [driver incentives](https://t.me/s/snappdrivers/11020), [credit and cashback offers](https://www.youtube.com/watch?v=_zuWMTHnSxU), [education promotions](https://t.me/s/faradars/6187), and [hosting campaigns](https://t.me/s/iranservercom?before=781).

## Built-in rule version 22

First-action rewards require a qualifying purchase, payment, charge, or sign-in plus a separate reward and application, storefront, or payment cue. Loyalty and referral rules require a separate redemption or acquisition action. Numeric replies can corroborate an educational offer when an enrollment or course-detail cue is present. A standalone number, verification prompt, or opt-out footer does not establish a campaign. The current score threshold and distinct-span requirements remain in place.

Cart and product-view rules recognize colloquial possessives, recent browsing references, and a request to return and complete an unfinished cart. Linked discounts can also qualify through a separate acquisition action and deadline or sale frame. An existing order or payment update remains subject to the same essential-message protection.

Purchase conditions immediately before a comma or after a credit claim can disambiguate a promotional credit if the financial campaign has independent corroboration. A completed transaction with structured banking fields or a reference retains priority. The route-free conditional reward path now reports a qualifying-purchase cue rather than a linked offer. Fraud warnings also recognize explicit phishing or fake-payment warnings paired with instructions to avoid sharing account details or sending money.

The campaign rules feed existing adaptive matching and versioned history scans. Room storage, old fingerprints, single-sample activation, and manual override precedence are unchanged.

Public wording references include [conditional charge and referral offers](https://t.me/s/irancell/1329), [return offers](https://t.me/s/irancell?after=3237), and [the distinction between service purchase and activation receipt](https://t.me/s/mcinews/1695).

## Built-in rule version 23

Retail catalog and limited-stock offers require a shopping action and separate merchandise or sales terms. Return offers pair an unfinished cart or an invitation to come back with a concrete next purchase or redemption cue. Food delivery ads link a food-service subject to both an order action and a selling point. A distributed redemption code can corroborate an independently quantified discount.

Streaming offers use separate access terms, viewing invitations, or vouchers. Software acquisition requires a distinct launch or trial benefit, while job-platform acquisition can qualify through explicit discovery of open roles. Course and recruitment matches require enrollment or application language and separate terms. Investment price headlines require a related purchase or investment invitation before a link can support the decision.

First sign-in offers recognize quantified mobile rewards and platform-specific installation instructions. Paid referral offers require a separate reward amount or redemption action. Package catalogs require multiple priced plans alongside a selection pitch and an activation route. A dated call notice with a caller number takes service priority when a first sign-in reward accompanies it. The existing adaptive matching and manual override flow remain in use.

## Built-in rule version 24

The routing outcome is binary. A corroborated message is moved to Spam silently. Essential and uncertain messages retain normal inbox routing. Internal classifications and reason codes support precedence and diagnosis.

Accommodation and ride offers require a booking or ride-request action with a separate selling point. Travel surveys require a booking benefit. Curated products and shop openings require a purchase, price, or campaign cue. Reward announcements require a separate redemption or first-purchase condition.

Wallet conversion offers combine a balance subject, an affirmative growth promise, and a top-up or acquisition action. Financing and insurance installment offers require a separate application or purchase action. Gold signup offers require reward or investment context. Streaming invitations use separate content and acquisition or viewing cues. A generic subscription reminder can qualify when it carries a linked renewal offer and lacks concrete service-status fields.

Linked fundraising and news outreach require separate participation and distribution cues. Existing emergency, transaction, authentication, saved-contact, and manual protections retain their precedence. The shared campaign score and distinct-span checks still apply. The matching copy handles additional Finglish action variants alongside existing Persian character, digit, spacing, and punctuation normalization.

## Built-in rule version 25

Shared lifecycle matching covers customer acquisition, win-back, club redemption, and conditional rewards across industries. A commercial subject plus independent terms and a linked action can express sales intent across retail, food, logistics, hosting, finance, training, healthcare, automotive, housing, insurance, and professional services. Contest advertising can qualify from a separate activity, participation mechanic, and prize. An explicit sale event and an independent price or amount can establish a compact offer without a URL. An offer-specific restock message requires a separate stock update and link.

Travel and ride rules include early booking, holidays, limited accommodation and delivery discounts. Streaming rules include releases, clips and viewing incentives. Renewal pressure requires an independent immediate action or a linked incentive. Dated and recorded service evidence still takes priority. A scheduled network disruption with a maintenance cause retains service protection alongside an offer. Conditional wallet headlines and expiring merchant credits require separate qualifying or deadline evidence. Account and transaction records, OTPs, medical and booking notices, and actionable warnings keep their protection. A dated call notice cannot be classified by the new lifecycle fallback. Donation outreach needs a campaign subject and action with a separate distribution cue or payment instructions.

Matching normalizes compact sale names, colloquial calls to action, Persian hashtag separators, padded numeric grouping separators, and links broken after a scheme or www prefix. The adaptive matcher can reuse the new contextual campaign reasons while retaining exact and ordered-context keys, negative evidence, and single-sample activation. Notifications and historical scans continue to use binary routing with manual decisions honored.

Public examples include [retail offers](https://t.me/s/digikalaofficialaccount?before=14276), [SMS marketing guidance](https://irannajva.ir/%DA%86%DA%AF%D9%88%D9%86%D9%87-%D8%A7%D8%B2-%D9%BE%DB%8C%D8%A7%D9%85%DA%A9-%D8%AF%D8%B1-%D8%AA%D8%A8%D9%84%DB%8C%D8%BA%D8%A7%D8%AA-%D9%88-%D8%A7%D9%81%D8%B2%D8%A7%DB%8C%D8%B4-%D9%81%D8%B1%D9%88%D8%B4/), [gold rewards](https://t.me/s/milligold_official/90), [driver incentives](https://t.me/s/snappdrivers/11529), [telecom offers](https://t.me/s/irancell/3196), [hosting cross-sells](https://t.me/s/IranServerCom), and [training offers](https://t.me/s/faradars?before=6422).

## Built-in rule version 26

Structured retail offers recognize buy-and-get quantities, reduced payment for a larger selection, historical prices, and deferred installments. A bare plus expression requires independent retail and sale evidence. The campaign copy handles attached percent signs, slash decimals in percentages, compact financial terms, and punctuated opt-out footers.

Institutional greetings require a public occasion or an organizational signature with formal greetings. Public speeches and event invitations require separate distribution, schedule, attendance, or affiliation evidence. Business outreach, customer feedback, food, travel, technology, healthcare and contests combine a subject with separate promotional terms, participation, or acquisition evidence. Sender, brand, and link presence can support a match alongside independent text evidence.

Investment publicity combines an investment vehicle with yield, solicitation, or project documentation. A linked trading reward can qualify when a deposit claim is followed by a first-trade condition or a referral and payout. Financial references and structured account fields keep priority. A telecom gift can qualify when the activation is paired with an entertainment invitation and a separate campaign cue. Dated activation, expiry, usage, balance, and missed-call evidence guard package and network promotions.

Historical classification continues to use 128-message pages, up to four workers, and ordered persistence. These campaign reasons feed the existing adaptive matcher. Saved contacts, individual manual decisions, and stored feedback retain their precedence.

## Built-in rule version 27

Incoming classification, historical review, and manual training share the same per-message normalization and scored cues. Campaign rules skip route-dependent matching when the message lacks the required route. If the preferred call to action overlaps useful support and leaves an offer below the archive threshold, the scorer can evaluate a different independent action. The existing threshold and required action types still apply.

Personalized recommendations require separate evidence of prior browsing, searching, or buying, a recommendation, and an invitation to explore or acquire the goods. Explicit application instructions and lending terms can corroborate an offer without a link. A published lending offer may also qualify from paired financing terms and a content link. Public calls for submissions require a separate event subject and participation cue. An opt-in network-mode pitch requires a network subject, selection terms, and an activation route. Completed service events and corroborated dated missed-call notices keep their priority alongside promotions.

For personalized recommendations, the intent fingerprint can generalize recognized cue wording and labeled variable fields while requiring six distinct substantive words. Exact and ordered context fingerprints preserve their existing formats. Manual decisions and matching negative feedback retain priority. The routing decision remains binary.

Rules version 28 extends corroboration for compact priced sales, joined sale and purchase wording, Arabic discounts, first-trade rewards, priced mobile plans, and recommendations based on viewing history. Authentication and completed financial or service evidence retain priority.

## Built-in rule version 29

Structured Persian receipts can establish a financial transaction through a recognized heading and corroborating amount, balance, account or card identifier, date, and reference fields. The new receipt check ends at the first unrelated line. It accepts masked identifiers and localized grouping, decimal, and sign formats. A numeric amount in a commercial sentence supplies no receipt evidence.

Completed credits to a recipient's wallet and adjacent recorded balances take financial priority. Conditional credit requires an offer or activation cue linked to the apparent credit. Outstanding debt, dated installments, existing insurance expiry, dated decimal data-package expiry, confirmed SIM conversion, and changes to recurring subscription status retain protection alongside a separate offer. Missed-call protection uses a caller number with dated notice structure and recognizes additional completed Persian verb forms.

The existing campaign evidence matcher evaluates independent spans for SIM conversion rewards, sized mobile offers with prices or discount terms, app and account acquisition rewards, product installment sales, subscription acquisition, tours, and incentivized checkout completion. Personal greetings stay visible and the public-topic rules require independent evidence of public distribution or participation. The marketing copy preserves decimal punctuation and the receipt check uses normalized line boundaries.

Versioned history review reuses the saved-contact and adaptive decisions. When a completed decision keeps a message visible, the review can restore a dated archive whose built-in origin is recorded. Explicit message-level decisions and imported archives retain their precedence. Existing adaptive matching uses the new corroborated campaign evidence with the same salted fingerprints, storage bounds, individual feedback requirement, similarity rules, and negative-feedback precedence.

The offline replay runs the production Kotlin classifier with the adaptive and saved-contact context left unknown. It groups identical incoming bodies for computation and weights the results by their original occurrence counts. A second grouping folds number slots, formatting, and URLs to identify related message shapes. The Spam-only export is checked for overlap without contributing additional replay rows. Stored archive membership measures routing agreement. The supplied diagnostics and prior review totals lack row-level reference labels for a held-out semantic comparison.

The replay covered 20,637 incoming messages, 19,018 distinct bodies, and 9,498 normalized shapes. Both classifiers completed every classification without a fail-open exception. Version 28 proposed archiving 4,274 messages. Version 29 proposed archiving 4,077. Of the 197 decisions that moved toward Inbox, 171 were stored in the archive and 26 were stored in Inbox. The changes included 32 messages now given mobile-service protection and 164 previously matched by a public-topic rule. Version 29 also gave confirmed service protection to 270 previously unknown messages. The replay produced zero transitions from Inbox to Spam. New campaign coverage was verified with synthetic lookalikes. Corpus precision and recall remain unmeasured.

For future local replay, use an encrypted anti-spam training export from Settings or the previously cleaned incoming dataset. Both use the standard PersianSMS Backup 2 parser. The training export excludes non-incoming rows, saved phone contacts, and Iranian mobile numbers with a successful send and a received SMS. Organizational short codes remain eligible unless they match a saved contact. Both inbox and archived examples are included. Archive membership records existing routing and requires independent semantic review for accuracy measurement.

## Built-in rule version 30

Structured purchase receipts accept masked identifiers on their own lines and labeled timestamps with seconds. Completed bank payments require completion language and a numeric reference. Posted wallet credits can take priority through an adjacent balance. Existing debt, itemized bills, personalized insurance expiry, and order delays retain protection alongside a separate offer. Mobile protections cover dated package expiry, qualified activation, exhausted tariff limits, corroborated current charges, and existing ringtone renewals tied to a code, validity, or charge. Completed SIM conversion and dated missed calls retain service priority. The matching copy removes trailing NUL padding while preserving receipt lines and the original SMS.

SIM conversion campaigns pair conversion with a reward, price term, or lottery and an acquisition instruction. Compact package offers pair a discount or priced allowance with a purchase route. Deferred mobile offers require separate payment terms and an acquisition action. App installation and sign-in rewards, call and referral rewards, contests, installment offers, and subscription offers use separate participation and commercial cues. Existing evidence thresholds and adaptive fingerprints remain in use. A generic assertion of current unbundled billing does not by itself establish service protection or qualify for the new direct operator rule.

History reconciliation restores current protected decisions from dated archives with a recorded built-in or learned origin, including limited-confidence protection. The scanner verifies the provider row date and honors explicit decisions. Restored backups store imported archives as manual or sender-rule entries, so their archive membership is preserved. Across 18,668 identical incoming records in the previous and current exports, 14,373 stayed in Inbox, 4,286 stayed in Spam, and 9 moved to Spam. In the current export, 67 groups with the same normalized sender and identical body span both folders, with 75 Inbox entries and 71 Spam entries. Built-in classification is deterministic for each body. The exports lack the decision history, saved-contact status, and adaptive or manual provenance needed to attribute these differences.

The local replay compared the production versions on 36,806 incoming messages. The 8,453 Spam-only rows matched the complete backup and counted once. The promotional review excluded bidirectional personal conversations, leaving 31,403 incoming messages. Version 29 proposed 8,226 archives and version 30 proposed 8,259. Version 30 withdrew 87 recommendations for messages stored in Spam and added 120 for messages stored in Inbox. It added protection evidence to 251 messages. No previously protected decision changed to archive and neither run recorded a classification failure.

Content criteria grouped related templates before comparing outcomes. They identified 118 of the new recommendations as promotional, including 72 SIM-conversion offers and 46 deferred mobile offers. Among withdrawn recommendations, they identified 67 protected messages, including 46 bank receipts, 12 posted wallet credits, 8 dated package expiries, and 1 order delay. The remaining 20 were withdrawn with financial protection outside the reference criteria. The criteria found zero newly archived protected or ambiguous messages and zero lost promotional detections. Two new recommendations were outside the labeled sample. The review still found 45 protected candidates recommended for archive and 292 promotional candidates kept in Inbox. These are exploratory content checks on grouped templates. The supplied review lacks row-level labels, the split was used during development, and corpus precision and recall remain unmeasured.

## Built-in rule version 31

Completed payments can use a labeled reference on an adjacent line. A completed service payment with less specific wording also requires a monetary amount. Itemized bills accept more billing and account fields. Package activation paired with a concrete usage deadline, and ringtone renewals tied to a known subscription and actual debit terms, retain service priority alongside appended offers.

Personalized package catalogs require a separate selection or activation instruction and purchase route. SIM-conversion campaigns recognize additional lottery terms. First-sign-in mobile incentives and installment offers accept more wording while keeping their separate reward, product, or acquisition evidence. Versioned history continues through the recorded-provenance checks and existing adaptive and individual decision rules.

The local review used all 31,273 incoming rows from the training export, which applies the contact and bidirectional exclusions at export. The Spam export corroborated all 8,508 archived training rows and contained 40 additional rows outside that export. The review used the current rules and grouped related wording by template. Stored folders lack decision provenance, and version 31 accuracy was not measured.

## Built-in rule version 32

The local review found missed SIM-conversion prize draws, targeted call packages, no-upfront-charge data offers, and installment upgrade offers. The rules now pair the conversion invitation with the draw, prize amount, and acquisition route. Call packages require a targeted offer or priced allowance and a separate action. A no-upfront-charge offer requires an explicit acquisition action, a package, and a route. An installment upgrade requires the product, payment terms, and a purchase route.

The shared campaign matcher also covers priced subscriptions with a purchase-and-activation instruction, installation points tied to a prize draw, and explicit entry into a merchandise draw for activating a ringtone. A completed package activation with a concrete validity date retains service priority. Versioned history continues to honor saved contacts, individual decisions, and adaptive safeguards.

## Built-in rule version 33

Compact coupons, amount and price tables, seasonal sales, and financing offers combine separate signs of an offer, its terms, and a way to act. Contextual rules also cover recruitment, local services, courses, entertainment, operator plans, investment offers, and broad institutional outreach. The matcher recognizes bounded contact routes where the advertised service uses a phone number.

Confirmed credits, receipts, dated service events, urgent alerts, and individual decisions retain priority. A wallet balance line alone does not establish a transaction when the wording identifies a loyalty gift with a separate purchase-credit expiry and redemption link. History review and adaptive filtering use the existing safeguards.

## Built-in rule version 34

The matcher recognizes joined opt-out instructions and alternate spellings of discussion-room launches. The version advances so devices that already reviewed their history with version 33 reconsider those messages.

## Built-in rule version 35

Public judicial briefings require an initiative and a stated public benefit. Religious and cultural outreach combines a program or ritual with a public sponsor, venue, audience action, or participation route. Dates and amounts in compact retail catalogs, loyalty purchases, installment financing, and operator offers are interpreted alongside independent evidence of an offer.

Service introductions, feedback requests, and booking or payment invitations require specific usage or acquisition wording. Actual transactions, personal legal notices, confirmed bookings, account events, and emergency alerts retain priority. Review used live message and routing metadata locally, with saved contacts and bidirectional personal conversations excluded from campaign analysis.

## Built-in rule version 36

The device review identified missed signed public advisories, civic memorial announcements, compact discount lists, and colloquial payment and seller invitations. Rules recognize these formats with separate topical and participation or commercial evidence. Itemized receipts and individual legal notices retain priority, and retail catalog rules exclude receipt-style headings.

## Built-in rule version 37

The messaging-service outreach rule accepts the normalized form of the service-line term. It requires separate offer and benefit cues, a contact route, and an opt-out footer.

## Built-in rule version 38

Review of the on-device received history and recurring Spam folder templates identified missing operator offers, retail and booking pitches, software and media introductions, training and service listings, financing and investment offers, and public participation campaigns. The rules require corroborating signals such as a separate benefit, acquisition instruction, or participation route. Close matches in the Spam folder inform the review. Moving a message still requires rule evidence for that message.

Authentication, transactions, confirmed service events, and manual decisions retain priority. The existing versioned history scan and adaptive safeguards apply on upgrade.

## Built-in rule version 39

The campaign matcher expands Persian vocabulary for occupations, personal and professional services, retail merchandise and venues, travel and immigration, supplier catalogs, vocational training, and property. It also recognizes compact formats and combines terms with commercial or participation cues. Storefront and destination patterns can recognize names outside their vocabulary when the surrounding message supplies the evidence.

An offer still requires independent message-level evidence such as submission, booking, enrollment, contact, pricing, or a sales incentive. Authentication, completed transactions, appointment and booking notices, explicit message decisions, and saved-contact safeguards retain priority. When the stored history scan is paused during a rule upgrade, the next full scan waits for a user request.

## Built-in rule version 40

The rules cover additional SIM conversion incentives, daily package catalogs, free-bundle enrollment, multi-employer job digests, free viewing and subscription giveaways, app launches, and club-funded contributions. Coupon, installment, rewards, booking, and immigration offers require independent offer and action cues. A tariff reference in a conversion pitch can coexist with a separately stated conversion reward. Concrete usage, transaction, account, and booking notices retain protection.

A classifier upgrade waits for the user's request to review history with the new rules. Foreground recovery resumes only an interrupted scan for the current rule version.

## Built-in rule version 41

The user-supplied keyword list matches complete words and phrases anywhere in normalized incoming text. A single match supplies the archive decision before the contextual classifier. The keyword rule requires available contacts and SMS history and skips saved contacts and threads with a sent reply. A standalone unsubscribe reply does not establish a personal conversation. Manual message decisions retain priority.

Keyword matches do not create adaptive patterns or qualify senders for bulk unsubscribe. A requested history scan reconciles known automatic moves when a contact or thread qualifies for the exception.

## Built-in rule version 42

Live and historical routing apply authentication and essential-notice protection before the user keyword list. The detectors recognize compact transfer credentials, structured transfer authorization requests, signed loan agreements, tracked prescriptions, expiring clinical links, and roadside estimates tied to a dated work order. A bank sender or financial term alone does not establish protection.

A requested history scan restores protected messages from dated, automatic archives and preserves manual decisions. The same user keyword list and conversation exceptions continue to apply to unprotected messages.

## Built-in rule version 43

The rules recognize compact bank records with amount, account, date, and balance fields. Completed bank payments can include a decimal service quantity when nearby fields supply both a payment reference and a posted amount. A dated prescription can use its recorded insurance payment instead of an inline tracking code.

The explicit service recovery action also reviews confirmed financial receipts, wallet postings, and structured prescriptions in Spam. It preserves sender rules and explicit per-message Spam feedback.

## Built-in rule version 44

The rules recognize dated package expiry, completed package activation and gift delivery, reserved packages, charged ringtone renewals, and purchase receipts with banking and payment references. Confirmed billing fields, issued insurance records, dated exam access, booked orders, and recorded account expiry take priority over an appended offer.

Service recovery uses the same recorded mobile and service evidence. The keyword list, contact exceptions, and manual decisions retain their existing precedence.

## Built-in rule version 45

A numbered subscriber notice that states the current internet tariff in the present tense retains service protection alongside a package or SIM conversion offer. General tariff descriptions and conditional offers still require the usual campaign evidence.

## Built-in rule version 46

The rules recognize app redesign campaigns, linked customer surveys, purchase digests, alternative sales channels, prepaid deals, automated investment offers, open enrollment, entertainment releases, sports prediction prizes, and public awareness broadcasts. Each added pattern combines independent evidence of the subject and the offer or participation. Authentication and recorded account, payment, and service events keep priority over contextual campaign rules.

## Built-in rule version 47

A numbered subscriber notice with a nearby monetary amount and completed posting to the subscriber's credit account receives financial protection. The amount may be recorded alongside the posting or in a separate field. The same evidence supports restoration of automatic archive entries, including notices that also describe a purchase or activation option.

## Built-in rule version 48

Retail rules recognize linked discounts with redemption codes, trade-in offers, and priced catalogs with separate sales or stock terms. Service and training rules cover more clinic procedures, food orders, and vocational courses when the message includes independent offer and contact or enrollment cues. Confirmed notices and explicit feedback retain their priority.

## Built-in rule version 49

Linked campaign rules recognize colloquial viewing invitations with separate release or access cues, booking invitations with distinct price or availability terms, and mobile bundle offers that pair acquisition with month-end repayment. Bill financing and investment rules combine an action with independent commercial terms. Recorded account credits, existing debts, posted payments, and manual decisions retain priority.

## Built-in rule version 50

Catalogs can match through several distinct coded titles followed by an explicit SMS activation instruction. Linked viewing and booking invitations use separate reward or availability cues. Public economic-awareness campaigns require an institutional or civic topic, an appeal, and a public reporting instruction. Authentication and confirmed account and service events retain priority.

## Built-in rule version 51

Catalog detection accepts titles with space-separated codes and can pair a recommendation heading with instructions to submit a code by SMS. Linked survey invitations combine a feedback request with a separate service-improvement goal. Retail recommendations can match colloquial browsing references and purchase invitations when the recommendation, history, and action are distinct.

## Built-in rule version 52

Referral campaigns match invitations that offer participation in a prize draw. Vehicle enrollment campaigns combine a linked proxy-account setup instruction with a vehicle purchase cue and exclude completed authorizations or fund holds. Mobile club offers require a separate bundle benefit and enrollment instruction. Confirmed mobile status keeps priority.

## Built-in rule version 53

The engine recognizes linked project and job digests, market briefings, reminders to finish an unsubmitted checkout, and webinar announcements with an entry invitation. Payment feature campaigns can describe access to a secondary password or payment without it. Actual password fields, transfer verification, and confirmed commerce and registration events retain priority.

## Built-in rule version 54

Generic fraud-prevention broadcasts use independent evidence of a risk and preventive advice or general risk framing. Individual security incidents, authentication, and emergency alerts keep their protection. Public legal, health, news, and site-access notices and offers for SIM upgrades, downloads, hosting, and birthday rewards use separate topic and action cues.

## Built-in rule version 55

Completed subscription activations, numbered subscriber credit postings, bank transaction alert destination changes, and feedback tied to a dated service request are protected. The same records qualify for automatic archive recovery.

## Built-in rule version 56

Shared commercial evidence pairs subjects, benefit claims, and action language across nearby clauses. Specific combinations cover comparative sales, priced packages, open enrollment, entertainment releases, software acquisition, public surveys, and other commercial solicitations. Public advisories have a distinct reason. Individual security incidents and urgent alerts retain priority.

Separate fields corroborate completed charge credits, recorded ringback debits, confirmed appointments, payment requests, and pending orders. References to selling authentication services can qualify as commercial descriptions when no actual code or transfer verification is present.

Room migration 20 to 21 adds an indexed strict fingerprint to adaptive candidates and preserves earlier keys, votes, and the installation salt. History commits only after classification covers every row in the verified page. Reclassification uses the current rules and restores dated automatic archives when the relevant evidence expires. Local diagnostics count routing protection and changes without collecting message data.

The local JVM replay used 1,924 user-labeled promotional examples and 138 reviewed non-promotional examples. The holdout contained 373 promotional and 19 non-promotional examples, grouped by normalized body with numeric fields and URLs masked. Reviewed examples include difficult cases. These rates describe the selected messages.

| Metric | All v55 | All v56 | Holdout v55 | Holdout v56 |
|---|---:|---:|---:|---:|
| True positives | 227 | 279 | 63 | 74 |
| True negatives | 72 | 79 | 12 | 12 |
| False positives | 66 | 59 | 7 | 7 |
| False negatives | 1,697 | 1,645 | 310 | 299 |
| Precision | 77.47% | 82.54% | 90.00% | 91.36% |
| Recall | 11.80% | 14.50% | 16.89% | 19.84% |
| F1 | 20.48% | 24.67% | 28.44% | 32.60% |
| False positive rate | 47.83% | 42.75% | 36.84% | 36.84% |
| False negative rate | 88.20% | 85.50% | 83.11% | 80.16% |
| Unknown among labeled promotions | 85.50% | 82.90% | 80.97% | 78.02% |
| Protected among labeled promotions | 3.01% | 3.01% | 2.14% | 2.14% |
| Adaptive candidate coverage among missed promotions | 0.82% | 91.49% | 0.97% | 94.31% |

Candidate coverage measures the ability to derive a template. Activation and live routing depend on explicit feedback, contact access, existing decisions, and the current history scan. A read-only device check before the upgrade found 187 of 227 reference promotions in the archive and found stored version 54 predictions for the 40 remaining messages.

## Built-in rule version 57

The shared campaign matcher links independent subjects, actions, and qualifiers across bounded clause windows. It uses those roles for conversational and compact offers, service introductions, retail listings, enrollment, recruiting, app distribution, public media, feedback invitations, rewards, and mobile or financial offers. Authentication, operational notices, and public appeals use different evidence. Claimed credits and product availability may occur in solicitations. Dated package activations, numbered subscriber credits, account access records, and transaction credentials take precedence over appended offers. Personal conversation cues retain protection when independent evidence of a solicitation is insufficient. No sender names, device identifiers, or per-message exceptions enter the rules.

Operational checks recognize the audited installment, balance, application update, package, SIM transfer, messaging panel, insurance, account, and late-fee notices. They also recognize confirmed ringback membership and a secure payment request tied to a listing. Public safety advice uses audience, risk, reporting, or verification cues. A recorded account incident and an urgent emergency retain protection.

A local replay invoked the production Kotlin base classifier on 1,924 labeled promotions and 177 reviewed negatives. It grouped normalized bodies into 1,442 families using masked digit and URL slots and overlapping word sequences. A deterministic split kept entire families together. The holdout contained 406 promotions and 18 reviewed negatives. The contradicted credit label follows the newer service ruling. The version 56 replay reproduced the audit's archive decisions. The reviewed negatives are enriched for difficult cases.

| Metric | All v56 | All v57 | Holdout v56 | Holdout v57 |
|---|---:|---:|---:|---:|
| True positives | 279 | 428 | 78 | 101 |
| True negatives | 79 | 119 | 6 | 9 |
| False positives | 98 | 58 | 12 | 9 |
| False negatives | 1,645 | 1,496 | 328 | 305 |
| Precision | 74.01% | 88.07% | 86.67% | 91.82% |
| Recall | 14.50% | 22.25% | 19.21% | 24.88% |
| F1 | 24.25% | 35.52% | 31.45% | 39.15% |
| Unknown among labeled promotions | 1,595 | 1,461 | 324 | 301 |
| Protected among labeled promotions | 58 | 43 | 4 | 4 |

Version 57 protects all 37 newly audited service messages and both earlier mixed-service cases in replay. It classifies 134 of the 1,587 unprotected unknown audit entries and 15 previously protected audit promotions as spam. Across the 251 user-labeled public-policy examples, built-in detection increased from 84 to 145. The replay measures the base classifier independently of learned rules, archive metadata, contact status, and device routing.

## Built-in rule version 58

The base engine reuses the normalized matching text and tokenizes it into clauses. A shared lexicon assigns semantic roles to spans. A decision requires separate spans for the relevant roles, such as a product, price or benefit, and acquisition instruction. Role groups apply to offers, surveys, media, courses, employment, financial and telecom proposals, and general advisories. Compact voucher codes are tied to the nearby code label. A link or unsubscribe instruction supplies no commercial intent on its own. Each search bounds cue counts, clause distance, and word distance.

Completed operations and requests use different evidence. Recorded subscription allowances and enrollment receipts remain protected when another clause contains an offer. A loosely phrased hosting status or transfer claim can yield to independently corroborated sales or referral evidence. Authentication retains priority for a bound credential or structured transfer challenge. The commercial case requires independent acquisition or consultation wording.

The version 57 audit identified 1,453 unprotected unknown messages and 43 protected messages among the 1,496 misses. Structural review found omitted action wording, short sales without recognized product names, cross-clause surveys and media invitations, undercovered public advisories, and generic protective cues covering solicitations. Some sparse messages provide only a link or omit the recipient context needed to distinguish a mass invitation from a requested service. Bounded phrase and role matching cannot infer the content of an external link, a recipient's prior request, or an offer implied solely by unfamiliar wording. These cases limit recall even when false archives carry a higher cost than retaining ambiguous messages.

The replay used the same 1,924 labeled promotions, 177 difficult reviewed negatives, and 1,442 family groups used for version 57. The holdout contained 406 promotions and 18 reviewed negatives. All runs used the Kotlin base decision. The separate audit set of 130 reviewed negatives includes additional records beyond the comparison set.

| Evaluation stage | True positives | False positives | Precision | Recall |
|---|---:|---:|---:|---:|
| Version 57 | 428 | 58 | 88.07% | 22.25% |
| Clause roles | 597 | 59 | 91.01% | 31.03% |
| Protection arbitration and additional roles | 630 | 62 | 91.04% | 32.74% |
| Version 58 after tightening | 596 | 58 | 91.13% | 30.98% |

| Metric | All v57 | All v58 | Holdout v57 | Holdout v58 |
|---|---:|---:|---:|---:|
| True positives | 428 | 596 | 101 | 118 |
| True negatives | 119 | 119 | 9 | 9 |
| False positives | 58 | 58 | 9 | 9 |
| False negatives | 1,496 | 1,328 | 305 | 288 |
| Precision | 88.07% | 91.13% | 91.82% | 92.91% |
| Recall | 22.25% | 30.98% | 24.88% | 29.06% |
| F1 | 35.52% | 46.24% | 39.15% | 44.28% |
| Unknown among labeled promotions | 1,461 | 1,296 | 301 | 284 |
| Protected among labeled promotions | 43 | 40 | 4 | 4 |

The 39 confirmed service cases remain protected. The final replay agrees with all 50 synthetic audit probes, which were used for development checks. In the separate 130-message audit negative set, false positives increased from one to two. The remaining cases concern a previously allocated data reward and an approval with a session invitation. Public policy detection increased from 145 to 178 of 251. Coverage remains incomplete, including public healthcare, general health advice, and website-access announcements. A full export replay during development processed 36,812 received messages without classifier errors. Its archive counts do not measure semantic accuracy. No device scan or device performance comparison was performed.
