import collections
from time import perf_counter
from types import SimpleNamespace

import numpy as np
import onnxruntime as ort
import torch
from sklearn.linear_model import LogisticRegression
from transformers import AutoModel, AutoTokenizer

from evaluation import benchmark, calibrated, outcomes, save
from fetch_albert import verify
from train_albert import Encoder, batches, export, inputs, length_batched
from train_phase3 import cutoff, describe


def train(messages, guards, directory, pretrained, threads):
    verify(pretrained)
    torch.manual_seed(73141)
    torch.set_num_threads(threads)
    tokenizer = AutoTokenizer.from_pretrained(pretrained, local_files_only=True)
    backbone = AutoModel.from_pretrained(pretrained, local_files_only=True, use_safetensors=True,
                                        add_pooling_layer=False, attn_implementation="eager")
    model = Encoder(backbone).eval().requires_grad_(False)
    cap = 96
    y = np.array([m.label for m in messages])
    val = np.array([m.split == "validation" for m in messages])
    trusted = np.array([m.split == "train" and m.tier in {"GOLD", "REVIEWED", "CONTENT_REVIEW"} for m in messages])
    indices = []
    rng = np.random.default_rng(73141)
    for label in (0, 1):
        eligible = np.flatnonzero(trusted & (y == label))
        indices.extend(rng.permutation(eligible)[:900])
    evaluation = np.flatnonzero([m.split != "train" for m in messages])
    selected = np.unique(np.r_[indices, evaluation])
    texts = [messages[i].text for i in selected]
    y = y[selected]
    val = val[selected]
    local_messages = [messages[i] for i in selected]
    masks = {k:v[selected] for k,v in guards.items()}
    train_mask = np.isin(selected, indices)

    def tensors(values):
        feed = inputs(tokenizer, values, cap)
        return tuple(torch.from_numpy(feed[k]) for k in ("input_ids", "attention_mask"))

    def embeddings(values):
        with torch.inference_mode():
            return length_batched(values, lambda ordered: np.concatenate([
                model(*tensors(batch)).numpy() for batch in batches(ordered, 24)
            ]))

    start = perf_counter()
    embs = embeddings(texts)
    weights = np.array([.55 if m.tier == "CONTENT_REVIEW" else 1. for m in local_messages])
    head = LogisticRegression(C=2., class_weight="balanced", max_iter=500, random_state=73141)
    head.fit(embs[train_mask], y[train_mask], sample_weight=weights[train_mask])
    raw = head.decision_function(embs)
    frozen_seconds = perf_counter() - start
    print("ALBERT V3 frozen encoder and classifier head trained", flush=True)
    tunable = [p for name,p in model.named_parameters() if "layernorm" in name.lower() or "layer_norm" in name.lower()]
    for parameter in tunable:
        parameter.requires_grad_(True)
    original = [p.detach().clone() for p in tunable]
    projection = torch.nn.Linear(embs.shape[1], 1)
    with torch.no_grad():
        projection.weight.copy_(torch.from_numpy(head.coef_))
        projection.bias.copy_(torch.from_numpy(head.intercept_))
    optimizer = torch.optim.AdamW(tunable + list(projection.parameters()), lr=3e-5)
    indices = np.concatenate([rng.permutation(np.flatnonzero(train_mask & (y == label)))[:192] for label in (0, 1)])
    losses = []
    start = perf_counter()
    for batch in batches(rng.permutation(indices).tolist(), 16):
        optimizer.zero_grad()
        scores = projection(model(*tensors([texts[i] for i in batch]))).squeeze(1)
        loss = torch.nn.functional.binary_cross_entropy_with_logits(scores, torch.tensor(y[batch], dtype=torch.float32))
        loss.backward()
        torch.nn.utils.clip_grad_norm_(tunable + list(projection.parameters()), 1.)
        optimizer.step()
        losses.append(float(loss.detach()))
    update_seconds = perf_counter() - start
    adjusted = SimpleNamespace(coef_=projection.weight.detach().numpy().copy(),
                               intercept_=projection.bias.detach().numpy().copy())
    partial_raw = (embeddings(texts) @ adjusted.coef_.T).ravel() + adjusted.intercept_[0]
    print("ALBERT V3 LayerNorm partial fine-tuning evaluated", flush=True)

    def evaluate(logits):
        p, calibration = calibrated(logits, y, val)
        results = {k: describe(local_messages, p, y, val, mask) for k,mask in masks.items()}
        level = cutoff(p, y, val, masks["dedicated"])
        validation = outcomes(y[val], (p[val] >= level) & ~masks["dedicated"][val])
        return (validation["tp"], -validation["fp"]), {
            "calibration": calibration, "cutoffs": {k:r[0] for k,r in results.items()},
            "variants": {k:r[1] for k,r in results.items()},
        }

    frozen_rank, frozen = evaluate(raw)
    partial_rank, partial = evaluate(partial_raw)
    selected_mode = "layernorm" if partial_rank > frozen_rank else "frozen"
    if selected_mode == "frozen":
        with torch.no_grad():
            for param,initial in zip(tunable, original, strict=True):
                param.copy_(initial)
    model.requires_grad_(False)
    reference = raw if selected_mode == "frozen" else partial_raw
    models = export(model, head if selected_mode == "frozen" else adjusted, directory, tokenizer, 3, ("Gather",))
    tokenizer.save_pretrained(directory / "tokenizer")
    details = {}
    fixtures = ["کد ورود نمونه محرمانه است", "سفارش کتاب ثبت شد", "فروش فقط تا جمعه"]
    golden = []
    for precision,path in zip(("fp32", "int8_gather"), models, strict=True):
        opts = ort.SessionOptions()
        opts.intra_op_num_threads = threads
        session = ort.InferenceSession(str(path), opts, providers=["CPUExecutionProvider"])

        def inference(values):
            return length_batched(values, lambda ordered: np.concatenate([
                session.run(None, {k:v for k,v in inputs(tokenizer, batch, cap).items()
                                   if k in {"input_ids", "attention_mask"}})[0] for batch in batches(ordered, 24)
            ]))

        observed = inference(texts)
        if precision == "fp32" and not np.allclose(reference, observed, atol=1e-3):
            raise RuntimeError("ALBERT V3 FP32 export logits do not match selected model")
        _, measured = evaluate(observed)
        measured.update(size_bytes=path.stat().st_size, logit_mae_vs_fp32=float(np.abs(observed - reference).mean()),
                        latency=benchmark(inference, texts[:48]), execution_errors=0)
        details[precision] = measured
        for fixture,value in zip(fixtures, inference(fixtures), strict=True):
            feed = inputs(tokenizer, [fixture], cap)
            golden.append({"model": precision, "fixture": fixture, "logit": float(value),
                           "input_ids": feed["input_ids"][0].tolist(), "attention_mask": feed["attention_mask"][0].tolist()})
    save(directory / "semantic-golden-vectors.json", golden)
    return {"selected_by_validation": selected_mode, "max_tokens": cap,
            "training_counts": dict(collections.Counter("spam" if label else "ham" for label in y[train_mask])),
            "frozen": frozen, "layernorm": partial, "exports": details, "frozen_training_seconds": frozen_seconds,
            "partial_training_rows": len(indices), "partial_update_seconds": update_seconds,
            "updated_encoder_parameters": sum(p.numel() for p in tunable), "full_fine_tuning": False}
