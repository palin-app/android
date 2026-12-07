import collections
import dataclasses
from pathlib import Path

from dataset import Message, digest, group, identity, json_file, read_snapshot, reviewed_records, signature
from evaluation import save
from lite_v2_review import sanitize_v2_continuation, semantic_review
from phase3_data import communication, file_hash
from run_phase3 import load, partition
from run_phase4 import pool

CONTENT_REVIEW = "CHATGPT_CONTENT_REVIEW"
TRUSTED = {"GOLD", "REVIEWED"}
SPLITS = ("train", "calibration", "validation", "independent_content_test", "historical", "critical", "critical_content")
ESSENTIAL_CATEGORIES = {"authentication", "operational_service", "financial_service", "financial_transaction",
                        "actual_credit", "actual_balance_warning", "payment_receipt", "package_activation",
                        "account_security", "account_status", "debt_reminder", "order_update", "service_suspension",
                        "service_completion", "service_activation", "purchase_confirmation", "actual_service_credit"}


@dataclasses.dataclass
class Phase5Data:
    examples: list
    records: dict
    evidence: dict
    summaries: dict
    family: dict
    chosen: dict
    uncertain: set
    conflicts: set
    prior_exposure: set
    previous_holdout: set


def load_content_review(path, source_directory, records):
    doc = json_file(path)
    source_name = doc.get("source_export")
    if not isinstance(source_name, str) or Path(source_name).name != source_name:
        raise ValueError("Invalid content review source filename")
    source = source_directory / source_name
    archive_hash = file_hash(source)
    if archive_hash != doc.get("source_sha256"):
        raise ValueError("Content review source checksum mismatch")
    if type(doc.get("schema_version")) is not int or doc["schema_version"] != 1 or not isinstance(doc.get("messages"), list):
        raise ValueError("Unsupported content review schema")
    primary = read_snapshot(source)
    rows = doc["messages"]
    counts = collections.Counter()
    reviews = {}
    label_names = {0: "ham", 1: "spam", None: "uncertain"}
    for index, row in enumerate(rows, 1):
        if not isinstance(row, dict):
            raise ValueError("Invalid content review record")
        sms_id, label = row.get("sms_id"), row.get("label", "missing")
        original = primary.get(sms_id) if type(sms_id) is int else None
        if (original is None or sms_id in reviews or sms_id not in records or row.get("review_index") != index
                or original.get("sms_type") != 1 or not isinstance(row.get("body"), str)
                or identity(row)[:2] != identity(original)[:2] or row["body"] != original["body"]
                or row["body"] != records[sms_id].original or digest(row["body"]) != row.get("body_sha256")):
            raise ValueError(f"Content review record identity mismatch at row {index}")
        if ((label is not None and (type(label) is not int or label not in (0, 1)))
                or row.get("classification") != label_names[label]
                or row.get("label_source") != "chatgpt_individual_content_review"
                or row.get("human_verified") is not False
                or not isinstance(row.get("category"), str)
                or (label is not None and row.get("review_status") != "content_reviewed")):
            raise ValueError(f"Invalid label provenance at row {index}")
        category = row["category"]
        if not category or any(c not in "abcdefghijklmnopqrstuvwxyz_" for c in category):
            raise ValueError(f"Unsupported content review category at row {index}")
        counts[label_names[label]] += 1
        reviews[sms_id] = (label, category)
    if doc.get("message_count") != len(rows) or dict(counts) != doc.get("counts"):
        raise ValueError("Content review counts do not match its schema")
    return reviews, {"label_source": CONTENT_REVIEW, "human_verified": False, "matched_record_identities": len(rows),
                     "matched_text_sha256": len(rows), "counts": dict(counts), "source_sha256": archive_hash,
                     "file_sha256": file_hash(path)}


def combined_families(records, texts):
    revised = [Message(m.original, texts[i]) for i,m in records.items()]
    group(revised)
    parent = list(range(len(records)))

    def root(i):
        while parent[i] != i:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i

    for index, (previous, current) in enumerate(zip(records.values(), revised, strict=True)):
        parent[root(previous.family)] = root(index)
        parent[root(current.family)] = root(index)
    return {i:root(index) for index,i in enumerate(records)}


def phase5_records(args, out):
    records,evidence,p2,historical,exposed,excluded = load(args,out)
    review, intake = load_content_review(args.content_review,args.downloads,records)
    phase3_unknown = []
    phase3, phase3_splits, _ = partition(records,p2,historical,exposed,excluded,unlabelled=phase3_unknown)
    if phase3_splits != json_file(args.v3/"split-manifest.json")["splits"]:
        raise ValueError("Phase 3 family split mismatch")
    rows = read_snapshot(args.device_snapshot)
    previous_reviews, *_ = reviewed_records(args.downloads,include_latest=False)
    excluded |= {i for i in previous_reviews if i in records and records[i].label < 0
                 and type(rows[i].get("manual_spam")) is bool and rows[i]["manual_spam"] != bool(previous_reviews[i].label)}
    pairs = communication(rows)
    rubric = {i:semantic_review(rows[i],pairs) if len(m.original) <= 16384 else (None,"over_limit","bounded_input")
              for i,m in records.items()}
    phase4, phase4_splits, _ = pool(records,phase3,p2,exposed,phase3_unknown,rubric,excluded)
    if phase4_splits != json_file(args.v4/"split-manifest.json")["splits"]:
        raise ValueError("Phase 4 family split mismatch")

    texts = {i:sanitize_v2_continuation(m.original) for i,m in records.items()}
    family = combined_families(records,texts)
    prior_fit = {family[i] for i,m in records.items() if i in p2 or m.original in exposed}
    prior_fit.update(family[i] for i,m in phase3+phase4 if m.split in {"train","calibration","validation"})
    prior_eval = {family[i] for i,m in phase3+phase4 if m.split not in {"train","calibration","validation"}}
    critical_families = {family[i] for i,m in records.items() if m.critical}
    uncertain = {i for i,(label,_) in review.items() if label is None}
    conflicts = set(excluded)
    all_excluded = excluded | uncertain
    counts = collections.Counter(unresolved_old_conflicts=len(excluded),uncertain=len(uncertain))
    chosen = {}
    for i, old in records.items():
        if i in all_excluded or not signature(texts[i]) or len(old.original)>16384:
            continue
        label = review.get(i)
        if old.tier in TRUSTED:
            if label and label[0] != old.label:
                counts["trusted_label_overrides_chatgpt"] += 1
            item = old
        elif type(rows[i].get("manual_spam")) is bool:
            manual = int(rows[i]["manual_spam"])
            if label and label[0] != manual:
                counts["chatgpt_disagrees_with_manual_withheld"] += 1
                conflicts.add(i)
                continue
            item = Message(old.original,texts[i],manual,"historical_manual","GOLD")
        elif label:
            item = Message(old.original,texts[i],label[0],label[1],CONTENT_REVIEW)
            if old.label >= 0 and old.label != label[0]:
                counts["chatgpt_overrides_heuristic"] += 1
        else:
            previous_label, category, _ = rubric[i]
            if previous_label is None:
                continue
            item = Message(old.original,texts[i],previous_label,category,"SILVER")
        chosen[i] = dataclasses.replace(item,text=texts[i],family=family[i])

    group_rows = collections.defaultdict(list)
    source_priority = {"GOLD":3,"REVIEWED":3,CONTENT_REVIEW:2,"SILVER":1}
    for i,m in chosen.items():
        group_rows[(m.family,signature(m.text))].append((i,m))
    reps = collections.defaultdict(list)
    for (group_id,_), members in group_rows.items():
        rank = max(source_priority[m.tier] for _,m in members)
        best = [(i,m) for i,m in members if source_priority[m.tier]==rank]
        if len({m.label for _,m in best}) != 1:
            counts["contradictory_normalized_group"] += 1
            conflicts.update(i for i,_ in members)
            continue
        i,m = min(best,key=lambda row:row[0])
        reps[group_id].append((i,m))
        counts["duplicate_rows_removed"] += len(members)-1

    historical_ids = {i for i,m in phase3 if m.split == "historical"}
    historical_families = {family[i] for i in historical_ids}
    examples = []
    def place(i,m,stage):
        examples.append((i, dataclasses.replace(m,split=stage)))

    for i,m in chosen.items():
        if m.critical:
            place(i,m,"critical")
        elif i in historical_ids and i not in all_excluded and m.tier in TRUSTED and m.family not in critical_families:
            place(i,m,"historical")

    for group_id, members in sorted(reps.items()):
        if group_id in critical_families or group_id in historical_families:
            continue
        development_only = group_id in prior_fit or group_id in prior_eval
        content = [(i,m) for i,m in members if m.tier==CONTENT_REVIEW]
        key = int(digest(f"phase5-frozen-split:{group_id}")[:12],16)%100
        if content and not development_only and key<32:
            heldout = sorted(content,key=lambda row:digest(f"phase5-heldout:{row[0]}"))
            essential = [(i,m) for i,m in heldout if m.label==0 and m.category in ESSENTIAL_CATEGORIES]
            if key<12 and essential:
                place(*essential[0],"critical_content")
            else:
                place(*heldout[0],"independent_content_test")
            continue
        stage = "calibration" if 32<=key<47 else "validation" if 47<=key<67 else "train"
        for i,m in members:
            if stage=="train" or m.tier!= "SILVER":
                place(i,m,stage)

    buckets = {s:[m for _,m in examples if m.split==s] for s in SPLITS}
    groups = {s:{m.family for m in items} for s,items in buckets.items()}
    if any(a&b for j,a in enumerate(groups.values()) for b in list(groups.values())[j+1:]):
        raise ValueError("Phase 5 cohort shares a template across splits")
    if (groups["critical_content"]|groups["independent_content_test"]) & (prior_fit|prior_eval):
        raise ValueError("Prior training or evaluation exposure in Phase 5 independent families")
    if len(buckets["critical"]) != 39 or not buckets["critical_content"] or any(i in uncertain for i,_ in examples):
        raise ValueError("Critical or uncertain cohort accounting changed")
    summaries = {s:{"spam":sum(m.label==1 for m in rows),"ham":sum(m.label==0 for m in rows),
                    "families":len(groups[s]),"by_provenance_and_label":{
                        tier:{"ham":sum(m.tier==tier and m.label==0 for m in rows),
                              "spam":sum(m.tier==tier and m.label==1 for m in rows)}
                        for tier in sorted({m.tier for m in rows})},
                    "sha256":digest("\n".join(sorted(f"{m.label}:{digest(m.text)}" for m in rows)))}
                 for s,rows in buckets.items()}
    save(out/"content-review-manifest.json",{**intake,"merge_counts":dict(counts),
         "previously_exposed_review_rows":sum(family[i] in prior_fit or family[i] in prior_eval for i in review),
         "unlabelled_checkpoint_rows_not_assumed_ham":True})
    save(out/"split-manifest.json",{"frozen_before_training":True,"family_overlap":0,"prior_exposure_overlap":0,
         "exposure_policy":"Includes all previously reconstructed training, calibration and evaluation cohorts",
         "independent_labels_human_verified":False,"splits":summaries})
    print("Content review identities verified and Phase 5 family cohorts frozen",flush=True)
    return Phase5Data(examples,records,evidence,summaries,family,chosen,uncertain,conflicts,
                      prior_fit | prior_eval,prior_eval)
