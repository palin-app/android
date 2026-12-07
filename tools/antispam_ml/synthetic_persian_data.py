import argparse
import collections
import dataclasses
import itertools
import json
import random
from pathlib import Path

from dataset import digest
from evaluation import save
from phase3_data import file_hash
from synthetic_persian_scenarios import FRESH_HAM, FRESH_SPAM, TRAIN_HAM, TRAIN_SPAM, VALIDATION_HAM, VALIDATION_SPAM
from synthetic_regression import load_benchmark
from train_lite_v2_continuation import input_transform

SEEDS = {"fresh": 6120704, "calibration": 6120705, "development": 6120706, "training": 6120707}
COUNTS = {"fresh": 6000, "calibration": 1200, "development": 1200, "training": 30000}
SOURCES = {"training": "SYNTHETIC_TRAINING", "development": "SYNTHETIC_DEVELOPMENT",
           "calibration": "SYNTHETIC_CALIBRATION", "fresh": "SYNTHETIC_HOLDOUT"}
INTRO = ("پیام امروز", "یه خبر", "در ادامه", "اطلاع کوتاه", "پیام این نوبت")
NORMALIZE = input_transform("v2-continuation")
REFERENCE_FILE = "PersianSMS-synthetic-test-30000.json"
MAX_POSTINGS = 220


@dataclasses.dataclass(frozen=True)
class Scenario:
    category: str
    critical: bool
    openings: tuple
    details: tuple
    actions: tuple


def parse_scenarios(text):
    rows = []
    for line in text.strip().splitlines():
        category, a, b, c = line.split("|")
        blocks = tuple(tuple(s.strip() for s in group.split("~")) for group in (a, b, c))
        if any(len(group) < 3 or len(set(group)) != len(group) or not all(group) for group in blocks):
            raise ValueError(f"Scenario {category} needs distinct clauses")
        rows.append(Scenario(category.removesuffix("!"), category.endswith("!"), *blocks))
    return rows


def signature(text):
    words = "".join(c if c.isalnum() else " " for c in NORMALIZE(text).lower()).split()
    return tuple(words)


def trigrams(tokens):
    return set(zip(tokens, tokens[1:], tokens[2:], strict=False))


class ExclusionIndex:
    def __init__(self):
        self.exact = set()
        self.by_term = collections.defaultdict(list)
        self.sizes = []

    def add(self, tokens):
        if tokens in self.exact:
            return
        self.exact.add(tokens)
        terms = trigrams(tokens)
        index = len(self.sizes)
        self.sizes.append(len(terms))
        for term in terms:
            bucket = self.by_term[term]
            if len(bucket) <= MAX_POSTINGS:
                bucket.append(index)

    def collision(self, tokens):
        if tokens in self.exact:
            return "normalized_duplicate"
        terms = trigrams(tokens)
        hits = collections.Counter()
        for term in terms:
            bucket = self.by_term.get(term, ())
            if len(bucket) <= MAX_POSTINGS:
                hits.update(bucket)
        if any(shared >= 4 and shared >= .72 * len(terms) and shared >= .72 * self.sizes[index]
               for index, shared in hits.items()):
            return "near_duplicate"
        return None


def render(options, template, label):
    a, b, c, intro = options
    if template == 0:
        return f"{a}، {b}. {c}."
    if template == 1:
        return f"{a}.\n{c}. توضیح: {b}."
    if template == 2:
        return f"{intro} | {b}. {a}. {c}."
    if template == 3:
        return f"{intro} — {a}\n{b}\n{c}"
    if template == 4:
        return f"{a}. {c}."
    if template == 5:
        return f"{a}؛ {b}\nاقدام: {c}."
    if template == 6:
        return f"{intro}\n{c}.\n{a}؛ {b}."
    if template == 7:
        return f"{b}\n{c}\n{a}"
    if template == 8:
        return f"{a}\nجزئیات پیام: {b}. {c}."
    if template == 9:
        return f"{a}. برای پیگیری{' خرید' if label else ''}: {c}. {b}."
    if template == 10:
        return f"{a}  /  {b}\n{c}"
    if template == 11:
        return f"{intro}، {a}. ادامه پیام: {c}؛ {b}."
    if template == 12:
        return f"{b}. {intro}: {a}. آخرش {c[0].lower() + c[1:]}."
    return f"{a}.\n{intro} — {c}؛ برای اطلاع بیشتر {b[0].lower() + b[1:]}."


def cosmetic(body, label, category, rng):
    can_market = label and category not in {"short_sale", "indirect_offer", "spelling_offer", "short_offer_fresh",
                                           "informal_indirect_fresh", "discount_no_link"}
    if can_market:
        token = rng.random()
        if token < .12:
            body += "\nexample.invalid/offer"
        elif token < .23:
            body += "\nلغو ۱۱"
        elif token < .27:
            body += "\nexample.invalid/offer\nلغو11"
    if rng.random() < .08:
        body = body.replace("می", "مي", 1)
    if rng.random() < .11:
        body = body.replace("، ", "\n", 1)
    return body


def scenarios_for(split, label):
    if split == "training":
        return parse_scenarios(TRAIN_SPAM if label else TRAIN_HAM), (0, 1, 2, 3, 4, 12, 13)
    if split == "fresh":
        return parse_scenarios(FRESH_SPAM if label else FRESH_HAM), range(8, 12)
    values = parse_scenarios(VALIDATION_SPAM if label else VALIDATION_HAM)
    offset = int(split == "calibration")
    return values[offset::2], range(5, 8)


def generate_split(split, blocked, real_signatures, generated_signatures, *, scenario_plan=scenarios_for,
                   render_message=render, stylize=cosmetic, counts=COUNTS, seed=None, namespace=""):
    randomizer = random.Random(SEEDS[split] if seed is None else seed)
    result = []
    rejected = collections.Counter()
    category_counts, families = collections.Counter(), collections.Counter()
    max_per_family = 160 if split == "training" else 115
    for label in (0, 1):
        scenarios, templates = scenario_plan(split, label)
        generators = []
        for scenario, template in itertools.product(scenarios, templates):
            options = list(itertools.product(scenario.openings, scenario.details, scenario.actions, INTRO))
            randomizer.shuffle(options)
            key = f"{namespace}{split}.{label}.{scenario.category}.{template}"
            generators.append((scenario, template, key, iter(options)))
        count = 0
        target = counts[split] // 2
        randomizer.shuffle(generators)
        while count < target and generators:
            remaining = []
            for scenario, template, key, options in generators:
                if count >= target:
                    break
                for candidate in options:
                    plain = render_message(candidate, template, label)
                    plain_signature = signature(plain)
                    if len(plain_signature) < 4:
                        rejected["too_short_after_normalization"] += 1
                        continue
                    if plain_signature in real_signatures or plain_signature in generated_signatures:
                        rejected["known_or_generated_normalized_duplicate"] += 1
                        continue
                    collision = blocked.collision(plain_signature)
                    if collision:
                        rejected[f"legacy_or_other_split_{collision}"] += 1
                        continue
                    body = stylize(plain, label, scenario.category, randomizer)
                    final_signature = signature(body)
                    if final_signature in real_signatures or final_signature in generated_signatures:
                        rejected["known_or_generated_normalized_duplicate"] += 1
                        continue
                    collision = blocked.collision(final_signature)
                    if collision:
                        rejected[f"legacy_or_other_split_{collision}"] += 1
                        continue
                    generated_signatures.update((plain_signature, final_signature))
                    result.append({"id": f"{namespace}{split}-{len(result) + 1:05d}", "body": body, "label": label,
                                   "category": scenario.category, "critical": scenario.critical,
                                   "family_id": key, "body_sha256": digest(body), "label_source": SOURCES[split]})
                    category_counts[scenario.category] += 1
                    families[key] += 1
                    count += 1
                    if families[key] < max_per_family:
                        remaining.append((scenario, template, key, options))
                    break
            generators = remaining
        if count != target:
            raise ValueError(f"{split} exhausted authored combinations for class {label}: {count}/{target}")
    assert len({r["body_sha256"] for r in result}) == len(result)
    for row in result:
        blocked.add(signature(row["body"]))
    randomizer.shuffle(result)
    return result, {
        "rows": len(result), "ham": int(sum(r["label"] == 0 for r in result)),
        "spam": int(sum(r["label"] == 1 for r in result)), "families": len(families),
        "largest_family": max(families.values()), "scenario_categories": dict(category_counts),
        "critical_synthetic_ham": sum(r["critical"] and r["label"] == 0 for r in result),
        "spam_without_link": sum(r["label"] and "example.invalid" not in r["body"] for r in result),
        "spam_without_unsubscribe": sum(r["label"] and "لغو" not in r["body"] for r in result),
        "spam_short_at_most_95_characters": sum(r["label"] and len(r["body"]) <= 95 for r in result),
        "discarded_candidates": dict(rejected),
    }


def main():
    parser = argparse.ArgumentParser()
    for option in ("ham", "spam", "legacy-report", "out"):
        parser.add_argument("--" + option, type=Path, required=True)
    parser.add_argument("--legacy-test", type=Path)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    legacy, source_rows, complete = load_benchmark(args.legacy_report, args.legacy_test)
    blocked = ExclusionIndex()
    for row in source_rows:
        blocked.add(signature(row["body"]))
    real = set()
    for label, path, count in ((0, args.ham, 24276), (1, args.spam, 1924)):
        rows = json.loads(path.read_bytes())["messages"]
        if len(rows) != count or any(r["label"] != label for r in rows):
            raise ValueError("Approved label file counts changed")
        real.update(signature(r["body"]) for r in rows)
    manifest = {"legacy_source_report_sha256": file_hash(args.legacy_report), "legacy_reference_sha256": legacy["test_file_sha256"],
                "legacy_exclusion_scope": "complete" if complete else "available_error_rows",
                "legacy_exclusion_rows": len(source_rows), "label_method": "author-defined scenario roles",
                "splits": {}}
    generated = set()
    for split in ("fresh", "calibration", "development", "training"):
        rows, summary = generate_split(split, blocked, real, generated)
        path = args.out / f"synthetic-{split}.jsonl"
        with path.open("w", encoding="utf-8", newline="\n") as file:
            for row in rows:
                file.write(json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n")
        manifest["splits"][split] = {**summary, "sha256": file_hash(path), "seed": SEEDS[split]}
        print(f"Frozen {split}: {summary['rows']} rows in {summary['families']} families", flush=True)
    save(args.out / "synthetic-dataset-manifest.json", manifest)


if __name__ == "__main__":
    main()
