from collections import Counter, defaultdict


PRIORITY_CATEGORIES = (
    "PROMOTION", "AUTHENTICATION", "POSSIBLE_AUTHENTICATION", "FINANCIAL",
    "ACCOUNT_SECURITY", "SERVICE", "MIXED_SERVICE_PROMOTION", "UNKNOWN",
)
PER_STRATUM = 12


def review_sample(messages, templates, campaigns, template_ids):
    groups = defaultdict(list)
    for message, template, campaign in zip(messages, templates, campaigns):
        if message.direction == "incoming" and message.text and not message.excluded and message.label is None:
            groups[template].append((message, campaign))

    strata = defaultdict(list)
    for template, rows in groups.items():
        predictions = [message.prediction or {} for message, _ in rows]
        categories = {prediction.get("category", "UNKNOWN") for prediction in predictions}
        category = next(iter(categories)) if len(categories) == 1 else "UNKNOWN"
        confidence = ("HIGH" if category not in {"UNKNOWN", "POSSIBLE_AUTHENTICATION"}
                      and all(prediction.get("confidence") == "HIGH" for prediction in predictions)
                      else "LIMITED")
        representative, campaign = min(rows, key=lambda row: row[0].id)
        strata[category, confidence].append((template_ids[template], campaign, representative.sender))

    def priority(stratum):
        category, confidence = stratum
        return (PRIORITY_CATEGORIES.index(category) if category in PRIORITY_CATEGORIES else len(PRIORITY_CATEGORIES),
                confidence != "LIMITED", category)

    ordered = sorted(strata, key=priority)
    used_campaigns, used_senders, counts = Counter(), Counter(), Counter()
    selected = []
    for _ in range(PER_STRATUM):
        for stratum in ordered:
            candidates = strata[stratum]
            if not candidates:
                continue
            row = min(candidates, key=lambda item: (used_campaigns[item[1]], used_senders[item[2]], item[0]))
            candidates.remove(row)
            template_id, campaign, sender = row
            used_campaigns[campaign] += 1
            if sender:
                used_senders[sender] += 1
            category, confidence = stratum
            counts[f"{category}/{confidence}"] += 1
            selected.append({"template_group": template_id, "category": category, "confidence": confidence})

    return {"templates": selected, "counts": counts, "max_templates_per_stratum": PER_STRATUM}
