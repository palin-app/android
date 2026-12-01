# Anti-spam engine

The engine in `sms/classification` accepts a single body and sender and returns a deterministic decision with reason codes. It has no Android framework, storage, network, or UI dependency.

1. `ClassificationText` creates a bounded matching copy with the shared Persian normalizer. The original message stays in Telephony.
2. `AuthenticationDetector` protects definite and possible OTP messages. `EssentialDetector` protects finance, security, personal and service messages. Conflicting service and marketing signals keep the message visible.
3. `PromotionDetector` evaluates contextual offer evidence using `PromotionRules`, `CommercialTerms`, and the campaign matchers. Corroboration may include an action, deadline, terms or structural evidence. Links, sender shape and unsubscribe markers may support a result alongside the message evidence.
4. The platform layer checks routing eligibility, saved contacts and overrides. Classification or contact-access failures preserve the message in Inbox. Incoming and historical classification use the same rule engine. Spam is recoverable and there is no automatic sender-wide block or deletion.

Rule patterns are compiled at declaration. The classifier caps input at 16,384 UTF-16 code units. Scored rules cap collected matches per rule and use a local context window. If a recursive regex exhausts the stack, the routing adapter treats it as a classification failure and leaves the message visible. Keep added expressions bounded and consider overlapping branches on long inputs.

Keep the classifier version stable for structural refactors. When evidence or decisions change, document the reason and bump the version so old predictions can be reconsidered. Use fabricated examples and record both expected promotions and the protected cases they resemble. Stored predictions and reason codes are internal.
