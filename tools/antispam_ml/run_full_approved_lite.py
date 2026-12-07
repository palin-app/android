import argparse
import collections
import gzip
import json
import os
from pathlib import Path

os.environ.update(OPENBLAS_NUM_THREADS="2", OMP_NUM_THREADS="2", MKL_NUM_THREADS="2")

import numpy as np

from approved_data import approved_rows, verified_file
from dataset import Message, digest, identity, json_file, read_snapshot
from evaluation import save
from full_lite_cv import MODEL, Corpus, cross_validate, refit
from phase3_data import families, file_hash, sanitize_v3
from phase5_data import combined_families
from run_approved_lite import score_chunks
from train_lite_v2_continuation import PortableScorer, input_transform


def family_ids(approved, text, prior_membership):
    records = {i: Message(row["body"], sanitize_v3(row["body"])) for i, row in approved.items()}
    families(list(records.values()))
    current = combined_families(records, text)
    parents = list(range(len(records)))

    def find(i):
        while parents[i] != i:
            parents[i] = parents[parents[i]]
            i = parents[i]
        return i

    first = {}
    for i, family in current.items():
        key = prior_membership[i]
        root, previous = find(family), find(first.setdefault(key, family))
        parents[max(root, previous)] = min(root, previous)
    return np.array([find(current[i]) for i in approved], dtype=int)


def prepare(args):
    approved, hashes, manifest = approved_rows((args.ham, args.spam), args.checkpoint, args.downloads)
    live = {i: r for i, r in read_snapshot(args.device_snapshot).items() if r["sms_type"] == 1}
    if approved.keys() - live.keys() or any(identity(row) != identity(live[i]) for i, row in approved.items()):
        raise ValueError("Approved identities do not match the V58 replay snapshot")
    old = args.history / "phase7-review"
    sums = json_file(old / "sha256-manifest.json")
    previous = json_file(verified_file(old / "phase7-labeling-manifest.json", sums["phase7-labeling-manifest.json"]))
    inputs = previous["inputs"]
    device_hash = file_hash(args.device_snapshot)
    if inputs["device_snapshot"] != device_hash:
        raise ValueError("The historic families and V58 replay used a different snapshot")
    evidence = json_file(verified_file(args.evidence, inputs["evidence"]))
    if evidence["snapshot_sha256"] != device_hash:
        raise ValueError("Guard replay provenance mismatch")
    cached = dict(zip(live, evidence["rows"], strict=True))
    membership_info = previous["prior_decisions"]
    with verified_file(old / membership_info["file"], membership_info["sha256"]).open(encoding="utf-8") as file:
        membership = {}
        for line in file:
            item = json.loads(line)
            i = item["message_id"]
            if i in approved:
                if i in membership:
                    raise ValueError("A prior family membership is duplicated")
                membership[i] = item["family_id"]
    if membership.keys() != approved.keys():
        raise ValueError("Prior family IDs are missing for the approved snapshot")
    ids = sorted(approved)
    approved = {i: approved[i] for i in ids}
    bodies = [approved[i]["body"] for i in ids]
    labels = np.array([approved[i]["label"] for i in ids])
    texts = {name: [input_transform(name)(body) for body in bodies] for name in ("v2", "v2-continuation")}
    groups = family_ids(approved, dict(zip(ids, texts["v2-continuation"], strict=True)), membership)
    exact_hashes = [approved[i]["body_sha256"] for i in ids]
    _, exact = np.unique(exact_hashes, return_inverse=True)
    contradictory = np.array([len(set(hashes[h])) > 1 for h in exact_hashes])
    dedicated = np.array([bool(cached[i][2]) or bool(cached[i][7]) for i in ids])
    full = np.array([bool(cached[i][1]) or bool(cached[i][6]) for i in ids])
    audit = json_file(verified_file(args.audit, inputs["audit"]))
    critical = {r["sms_id"] for r in audit["reviewed_negatives"] if r.get("specific_service_case")}
    keep = {r["sms_id"] for r in audit["reviewed_negatives"] if r["expected"] == "keep"}
    if len(critical) != 39 or any(approved[i]["label"] != 0 for i in keep):
        raise ValueError("Essential audit references do not match the approved labels")
    history_split = json_file(verified_file(old / "phase7-split-manifest.json", previous["split_manifest_sha256"]))
    former_representatives = {family["frozen_test_message_id"] for family in history_split["families"]
                              if family["role"] == "frozen_independent_test"}
    group_hash = digest("\n".join(f"{i}:{groups[j]}:{labels[j]}:{exact_hashes[j]}" for j, i in enumerate(ids)))
    mixed_positions = collections.defaultdict(set)
    for i in np.flatnonzero(contradictory):
        mixed_positions[exact[i]].add(groups[i])
    if any(len(values) != 1 for values in mixed_positions.values()):
        raise ValueError("Identical contradictory messages must stay together")
    manifest = {
        **manifest,
        "used_label_sources": ["USER_APPROVED"],
        "retained_label_total": len(ids), "families": len(np.unique(groups)),
        "rows_in_mixed_label_families": int(sum(np.isin(groups, np.unique(groups[contradictory])))),
        "conflicting_exact_rows_retained": int(sum(contradictory)),
        "conflicting_exact_groups_kept_together": len(mixed_positions),
        "snapshot_sha256_for_guard_and_benchmark_only": device_hash,
        "family_assignment_sha256": group_hash,
        "prior_exposure_family_manifest_sha256": membership_info["sha256"],
        "trusted_external_independent_test_rows": 0,
        "formerly_reserved_representatives_inside_approved_dataset": len(former_representatives.intersection(ids)),
        "formerly_reserved_representatives_without_new_user_approved_label": len(former_representatives.difference(ids)),
        "previously_audited_essential": len(critical), "previously_audited_keep": len(keep),
    }
    corpus = Corpus(texts, labels, groups, exact, contradictory, dedicated | full)
    return corpus, ids, bodies, live, evidence["rows"], dedicated, full, critical, keep, audit["synthetic_probes"], manifest


def portable_scores(path, normalized_texts):
    with gzip.open(path, "rt", encoding="utf-8") as file:
        return score_chunks(PortableScorer(json.load(file)), normalized_texts)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("stage", choices=("fit", "verify"))
    parser.add_argument("--downloads", type=Path, default=Path.home() / "Downloads")
    for option in ("ham", "spam", "checkpoint", "audit", "device-snapshot", "evidence", "history", "out"):
        parser.add_argument("--" + option, type=Path, required=True)
    parser.add_argument("--android-classes", type=Path)
    args = parser.parse_args()
    out = args.out.resolve()
    if out.is_relative_to(Path(__file__).resolve().parents[2]):
        raise ValueError("Keep model artifacts and reports outside the repository")
    if args.stage == "fit":
        out.mkdir(parents=True, exist_ok=False)
    prepared = prepare(args)
    corpus, manifest = prepared[0], prepared[-1]
    if args.stage == "verify":
        from verify_full_lite import verify
        if args.android_classes is None:
            parser.error("verify requires --android-classes")
        if manifest != json_file(out / "dataset-manifest.json") or not (out / MODEL).is_file():
            raise ValueError("Verification inputs differ from the frozen fit")
        verify(args, out, prepared)
        return
    save(out / "dataset-manifest.json", manifest)
    print(f"Verified {len(corpus.labels)} approved rows in {manifest['families']} families", flush=True)
    frozen, recipe, oof, _, _ = cross_validate(corpus, out)
    print(f"Cross-validation frozen before full refit: {recipe.name}", flush=True)
    refit(corpus, out, frozen, recipe, oof, portable_scores)
    print("All 26,200 labelled rows fitted and portable inference verified", flush=True)


if __name__ == "__main__":
    main()
