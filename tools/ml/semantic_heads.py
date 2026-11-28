import copy
import hashlib
import re
import time

import numpy as np
from sklearn.feature_extraction import FeatureHasher
from sklearn.neural_network import MLPClassifier
from threadpoolctl import threadpool_limits

from context_labels import SLOT
from dataset import encoded, training_label
from debias_model import sigmoid
from semantic_encoder import pooled
from semantics import CLAUSE, CONDITIONAL, NEGATED
from text import normalize, without_unsubscribe


CATEGORIES = (
    "AUTHENTICATION", "FINANCIAL", "ACCOUNT_SECURITY", "SERVICE", "TRANSACTIONAL", "MIXED_SERVICE_PROMOTION",
    "PERSONAL", "COMMERCIAL_ADVERTISING", "PROMOTIONAL_FINANCIAL_OFFER", "MARKETING_CAMPAIGN", "SUSPICIOUS", "UNKNOWN",
)
PROMOTIONAL = {"PROMOTION", "COMMERCIAL_ADVERTISING", "PROMOTIONAL_FINANCIAL_OFFER", "MARKETING_CAMPAIGN"}
ESSENTIAL = {"AUTHENTICATION", "FINANCIAL", "ACCOUNT_SECURITY", "SERVICE", "TRANSACTIONAL", "MIXED_SERVICE_PROMOTION"}
INTENTS = ("non_promotional", "promotional", "ambiguous")
SIZE = 5 + len(CATEGORIES)
STRUCTURE = ("url_placeholder", "number_shape", "code_placeholder", "financial_placeholder", "conditional", "negation",
             "multiple_clauses", "questions", "long_text")


def cleaned(text):
    return without_unsubscribe(normalize(text))


def features(text):
    text = cleaned(text)
    tokens = set(text.split())
    return ("zzurlzz" in tokens, bool(SLOT.search(text)), "zzcodezz" in tokens, "zzfinanceidzz" in tokens,
            bool(CONDITIONAL.search(text)), bool(NEGATED.search(text)),
            sum(bool(clause.strip()) for clause in CLAUSE.split(text)) > 1, "?" in text or "؟" in text,
            len(text) >= 120)


def supervision(row):
    label = training_label(row)
    category = label["category"]
    if category == "PROMOTION":
        category = "COMMERCIAL_ADVERTISING"
    if category == "POSSIBLE_AUTHENTICATION":
        intent, protection, promo = 2, True, False
        details = {"AUTHENTICATION"}
    else:
        intent = 2 if category in {"AMBIGUOUS", "SUSPICIOUS", "UNKNOWN"} else int(label["target"])
        protection = category in ESSENTIAL or row.get("family") == "numeric_uncertainty"
        promo = label["target"] or category == "MIXED_SERVICE_PROMOTION"
        details = {category} if category in CATEGORIES else set()
        if category == "MIXED_SERVICE_PROMOTION":
            details.add("SERVICE")
    vector = np.zeros(SIZE, dtype=np.float32)
    vector[intent] = 1
    vector[3:5] = protection, promo
    vector[5:] = [detail in details for detail in CATEGORIES]
    mask = np.ones(SIZE, dtype=np.float32)
    if category is None:
        mask[3] = 0
        mask[5:] = 0
    return vector, mask


def decode(logits):
    keys = logits[:, :3].astype(np.float64)
    exp = np.exp(keys - keys.max(axis=1, keepdims=True))
    return np.column_stack([exp / exp.sum(axis=1, keepdims=True), sigmoid(logits[:, 3:])])


def fit_adapter(cache, structures, train_indices, valid_indices, targets, masks, weights, valid_target,
                valid_protected, seed, use_structure, tune, checkpoint=None, *, epochs=None, accumulation=1, soft=None):
    torch = cache.torch
    torch.manual_seed(seed)
    last = copy.deepcopy(cache.last).requires_grad_(bool(tune))
    if isinstance(last, torch.nn.ModuleList) and tune == 1:
        last[0].requires_grad_(False)
    features_size = len(STRUCTURE) if use_structure else 0
    head = torch.nn.Sequential(torch.nn.Linear(cache.hidden_size + features_size, 96), torch.nn.GELU(),
                               torch.nn.Dropout(0.15), torch.nn.Linear(96, SIZE))
    optimizer = torch.optim.AdamW([{"params": head.parameters(), "lr": 0.0015},
                                   {"params": last.parameters(), "lr": 0.000025}])
    cache_indices, extra = train_indices
    target, mask, weight = (torch.from_numpy(np.asarray(values, dtype=np.float32))
                            for values in (targets, masks, weights))
    valid_cache, valid_extra = valid_indices
    best, best_rank, history = None, None, []
    start = time.perf_counter()
    epochs = epochs or (5 if tune else 7)
    patience = 2
    unchanged = 0
    first_epoch = 0
    identity = hashlib.sha256(encoded([cache.provenance, seed, use_structure, tune, epochs, accumulation]))
    for value in (*train_indices, *valid_indices, targets, masks, weights, valid_target, valid_protected):
        identity.update(np.asarray(value).tobytes())
    if soft is not None:
        identity.update(np.asarray(soft).tobytes())
        soft = torch.from_numpy(np.asarray(soft, dtype=np.float32))
    signature = identity.hexdigest()
    if checkpoint and checkpoint.is_file():
        saved = torch.load(checkpoint, map_location="cpu", weights_only=True)
        if saved.get("signature") == signature:
            last.load_state_dict(saved["last"])
            head.load_state_dict(saved["head"])
            optimizer.load_state_dict(saved["optimizer"])
            first_epoch, best, best_rank = saved["epoch"], saved["best"], saved["best_rank"]
            history, unchanged = saved["history"], saved["unchanged"]
    for epoch in range(first_epoch if unchanged < patience else epochs, epochs):
        torch.manual_seed(seed + epoch)
        head.train()
        last.train(bool(tune))
        if isinstance(last, torch.nn.ModuleList) and tune == 1:
            last[0].eval()
        order = np.random.default_rng(seed + epoch).permutation(len(cache_indices))
        loss_sum = 0.0
        optimizer.zero_grad(set_to_none=True)
        batch_size = 16 if accumulation > 1 else 32
        batch_count = (len(order) + batch_size - 1) // batch_size
        for batch_index, start_index in enumerate(range(0, len(order), batch_size)):
            positions = order[start_index:start_index + batch_size]
            state, attention = cache.batch(cache_indices[positions])
            hidden = pooled(last, state, attention)
            if use_structure:
                hidden = torch.cat([hidden, torch.from_numpy(structures[extra[positions]])], dim=1)
            raw = head(hidden)
            cross = torch.nn.functional.cross_entropy(raw[:, :3], target[positions, :3].argmax(dim=1), reduction="none")
            if soft is not None:
                distill = soft[positions]
                available = distill.sum(dim=1) > 0
                soft_cross = -(distill * raw[:, :3].log_softmax(dim=1)).sum(dim=1)
                cross = torch.where(available, 0.65 * cross + 0.35 * soft_cross, cross)
            multi = torch.nn.functional.binary_cross_entropy_with_logits(raw[:, 3:], target[positions, 3:], reduction="none")
            active = mask[positions, 3:]
            misc = (multi * active).sum(dim=1) / active.sum(dim=1).clamp_min(1)
            batch_weights = weight[positions]
            loss = ((cross + 0.8 * misc) * batch_weights).sum() / batch_weights.sum()
            (loss / min(accumulation, batch_count - (batch_index // accumulation) * accumulation)).backward()
            if (batch_index + 1) % accumulation == 0 or batch_index + 1 == batch_count:
                torch.nn.utils.clip_grad_norm_(list(last.parameters()) + list(head.parameters()), 1.0)
                optimizer.step()
                optimizer.zero_grad(set_to_none=True)
            loss_sum += float(loss.detach()) * len(positions)
        output = infer_adapter(cache, structures, valid_cache, valid_extra, last, head, use_structure)
        rank = validation_rank(output[:, 1], valid_target, valid_protected)
        history.append({"epoch": epoch + 1, "loss": loss_sum / len(order), "validation_rank": rank})
        if best_rank is None or rank < best_rank:
            best_rank = rank
            best = (copy.deepcopy(last.state_dict()), copy.deepcopy(head.state_dict()), epoch + 1)
            unchanged = 0
        else:
            unchanged += 1
        if checkpoint:
            temporary = checkpoint.with_suffix(".pending")
            torch.save({"signature": signature, "epoch": epoch + 1, "last": last.state_dict(), "head": head.state_dict(),
                        "optimizer": optimizer.state_dict(), "best": best, "best_rank": best_rank,
                        "history": history, "unchanged": unchanged}, temporary)
            temporary.replace(checkpoint)
        if unchanged >= patience:
            break
    last.load_state_dict(best[0])
    head.load_state_dict(best[1])
    original = dict(cache.last.named_parameters())
    changes = {name: float((value.detach() - original[name].detach()).abs().max())
               for name, value in last.named_parameters()}
    return last.eval(), head.eval(), {"epochs": history, "best_epoch": best[2],
                                    "resumed_from_epoch": first_epoch, "seconds": time.perf_counter() - start,
                                    "trainable_backbone_parameters": sum(p.numel() for p in last.parameters() if p.requires_grad),
                                    "trainable_head_parameters": sum(p.numel() for p in head.parameters()),
                                    "changed_backbone_parameter_tensors": sum(value > 0 for value in changes.values()),
                                    "maximum_backbone_parameter_change": max(changes.values()), "gradient_accumulation": accumulation}


def infer_adapter(cache, structures, indexes, extra, last, head, use_structure):
    torch = cache.torch
    last.eval()
    head.eval()
    logits = np.empty((len(indexes), SIZE), dtype=np.float32)
    order = np.argsort(cache.lengths[indexes], kind="stable")
    with torch.inference_mode():
        for start in range(0, len(order), 64):
            members = order[start:start + 64]
            state, mask = cache.batch(indexes[members])
            hidden = pooled(last, state, mask)
            if use_structure:
                hidden = torch.cat([hidden, torch.from_numpy(structures[extra[members]])], dim=1)
            logits[members] = head(hidden).numpy()
    return decode(logits)


def validation_rank(score, target, protection):
    flagged = score >= 0.5
    tp = int((flagged & target).sum())
    fp = int((flagged & ~target).sum())
    fn = int((~flagged & target).sum())
    return int((flagged & protection).sum()), -2 * tp / max(1, 2 * tp + fp + fn), -tp


def local_vectors(texts, structures):
    def grams(text):
        tokens = re.findall(r"[^\W_]+", text)
        for index, token in enumerate(tokens):
            yield f"w:{token}"
            if index < 8:
                yield f"head:{token}"
            if index + 1 < len(tokens):
                yield f"b:{token} {tokens[index + 1]}"
        for index in range(len(text) - 2):
            yield "c:" + text[index:index + 3]

    counts = FeatureHasher(n_features=1024, input_type="string", alternate_sign=False).transform(map(grams, texts))
    counts = np.log1p(counts.toarray().astype(np.float32))
    counts /= np.linalg.norm(counts, axis=1, keepdims=True).clip(1)
    return np.hstack((counts, structures))


def fit_fallback(matrix, indexes, targets, weights, seed):
    estimator = MLPClassifier(hidden_layer_sizes=(96,), activation="tanh", max_iter=35, random_state=seed)
    with threadpool_limits(limits=4):
        estimator.fit(matrix[indexes], targets.astype(int), sample_weight=weights)
    return estimator


def infer_fallback(estimator, matrix):
    from sklearn.utils.extmath import safe_sparse_dot

    middle = np.tanh(safe_sparse_dot(matrix, estimator.coefs_[0]) + estimator.intercepts_[0])
    return decode(safe_sparse_dot(middle, estimator.coefs_[1]) + estimator.intercepts_[1])
