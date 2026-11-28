import re

from dataset import PipelineError, ROOT
from text import normalize


class RuleSuggestions:
    def __init__(self):
        directory = ROOT / "app/src/main/kotlin/org/persiansms/app/sms"
        source = (directory / "ClassificationRules.kt").read_text(encoding="utf-8")
        declarations = re.split(r"(?m)^    val (\w+) = ", source)
        expressions = dict(zip(declarations[1::2], declarations[2::2]))
        version = re.search(r"\bconst val VERSION = (\d+)", (directory / "MessageClassifier.kt").read_text(encoding="utf-8"))
        if not version:
            raise PipelineError("Cannot find the Android rule version.")
        self.version = int(version[1])

        def patterns(name, phrase=True, concatenate=False):
            result = []
            literals = re.findall(r'"""(.*?)"""', expressions[name], re.S)
            for pattern in (["".join(literals)] if concatenate and literals else literals):
                pattern = pattern.replace(r"[\p{L}\p{M}\p{N}_]", r"\w")
                pattern = pattern.replace(r"[\p{L}\p{N}_]", r"\w")
                pattern = pattern.replace(r"[\p{L}\p{N}]", r"[^\W_]")
                pattern = pattern.replace(r"[\p{L}\p{N}@]", r"[\w@]")
                if phrase:
                    pattern = r"(?<!\w)(?:" + pattern + r")(?!\w)"
                result.append(re.compile(pattern))
            if not result:
                raise PipelineError("Cannot read an Android rule expression.")
            return result

        names = ("explicitAuthentication genericAuthentication otherCodeLabel unsubscribe code "
                 "financialReceipt bankingAmount financialEvent financialContext installment installmentStatus "
                 "securityNotice securitySubject securityEvent bankingReviewCue serviceReviewCue").split()
        self.rules = {name: patterns(name, concatenate=True)[0] for name in names}
        for name in ("url", "codeLabel"):
            self.rules[name] = patterns(name, phrase=False)[0]
        self.service = list(zip(*[iter(patterns("service"))] * 2, strict=True))
        self.promotion = list(zip(*[iter(patterns("promotion"))] * 2, strict=True))
        self.support = patterns("promotionSupport")

    def __call__(self, body):
        rules = self.rules
        clean = rules["url"].sub(" ", normalize(body))
        footer = bool(rules["unsubscribe"].search(clean))
        text = " ".join(rules["unsubscribe"].sub(" ", clean).split())

        def matches(name):
            return rules[name].search(text) is not None

        def nearby(first, second, overlap=False):
            for left in first.finditer(text):
                for right in second.finditer(text, max(0, left.start() - 160), min(len(text), left.end() + 161)):
                    gap = max(left.start() - right.end() + 1, right.start() - left.end() + 1)
                    if gap <= 80 and (overlap or gap > 0):
                        return True
            return False

        explicit_auth = matches("explicitAuthentication")
        generic_auth = matches("genericAuthentication") or (matches("codeLabel") and not matches("otherCodeLabel"))
        retriever = body.lstrip().startswith("<#>")
        codes = list(rules["code"].finditer(text))
        banking = (matches("financialReceipt") or matches("bankingAmount")
                   or nearby(rules["financialEvent"], rules["financialContext"])
                   or nearby(rules["installment"], rules["installmentStatus"]))
        security = matches("securityNotice") or nearby(rules["securitySubject"], rules["securityEvent"], True)
        service = any(nearby(subject, event, True) for subject, event in self.service)
        cues = [cue for cue, _ in self.promotion]
        corroborated = any(nearby(cue, other) for cue in cues for other in cues + self.support if cue is not other)
        offer = corroborated or any(explicit.search(text) for _, explicit in self.promotion)
        protection = (int(explicit_auth or generic_auth or retriever)
                      | (2 if banking or matches("bankingReviewCue") else 0)
                      | (4 if security or matches("securitySubject") else 0)
                      | (8 if service or matches("serviceReviewCue") else 0))
        if explicit_auth or generic_auth or retriever:
            category = "AUTHENTICATION" if len(codes) == 1 else "POSSIBLE_AUTHENTICATION"
        elif rules["code"].fullmatch(text):
            category, protection = "POSSIBLE_AUTHENTICATION", protection | 1
        elif banking:
            category = "FINANCIAL"
        elif security:
            category = "ACCOUNT_SECURITY"
        elif service:
            category = "MIXED_SERVICE_PROMOTION" if offer else "SERVICE"
        else:
            category = "PROMOTION" if corroborated and not protection else "UNKNOWN"
        promo_cue = offer or footer
        contradictory = (promo_cue and bool(protection)) or protection.bit_count() > 1
        confidence = "HIGH" if category not in {"UNKNOWN", "POSSIBLE_AUTHENTICATION"} and not contradictory else "LIMITED"
        return {"category": category, "version": self.version, "protection": protection,
                "promotion_cue": promo_cue, "offer": offer, "confidence": confidence, "contradictory": contradictory,
                "source": "desktop_rule_suggestion"}
