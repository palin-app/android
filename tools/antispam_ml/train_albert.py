import hashlib
import shutil
import time

import numpy as np
import onnx
import onnxruntime as ort
import torch
from onnxruntime.quantization import QuantType, quantize_dynamic
from sklearn.linear_model import LogisticRegression
from transformers import AutoModel, AutoTokenizer

from evaluation import benchmark, calibrated, outcomes, report, save, threshold
from fetch_albert import REVISION, verify


class Encoder(torch.nn.Module):
    def __init__(self, encoder):
        super().__init__()
        self.encoder = encoder

    def forward(self, input_ids, attention_mask):
        hidden = self.encoder(input_ids, attention_mask=attention_mask, return_dict=False)[0]
        mask = attention_mask.unsqueeze(-1).float()
        return (hidden * mask).sum(1) / mask.sum(1).clamp(min=1)


def inputs(tokenizer, values, maximum):
    ids = tokenizer(values, add_special_tokens=False, verbose=False)["input_ids"]
    cap = maximum - 2
    tokens = [
        tokenizer.build_inputs_with_special_tokens(
            seq if len(seq) <= cap else seq[: cap // 2] + seq[-(cap - cap // 2):]
        )
        for seq in ids
    ]
    return dict(tokenizer.pad({"input_ids": tokens}, padding=True, return_tensors="np"))


def batches(values, batch_size):
    for start in range(0, len(values), batch_size):
        yield values[start:start + batch_size]


def length_batched(values, evaluate):
    order = np.argsort([len(value) for value in values], kind="stable")
    ordered = [values[int(i)] for i in order]
    return evaluate(ordered)[np.argsort(order)]


def canonicalize_shared_weights(path):
    model = onnx.load(path)
    weights = {value.name for value in model.graph.initializer}
    aliases = {}
    kept = []
    outputs = {value.name for value in model.graph.output}
    for node in model.graph.node:
        for i, name in enumerate(node.input):
            node.input[i] = aliases.get(name, name)
        if node.op_type == "Identity" and node.input[0] in weights and node.output[0] not in outputs:
            aliases[node.output[0]] = node.input[0]
        else:
            kept.append(node)
    del model.graph.node[:]
    model.graph.node.extend(kept)
    onnx.checker.check_model(model)
    onnx.save(model, path)


def export(encoder, lr, out, tokenizer, version=1, ops=("MatMul", "Gather")):
    head = torch.nn.Linear(lr.coef_.shape[1], 1)
    with torch.no_grad():
        head.weight.copy_(torch.from_numpy(lr.coef_).float())
        head.bias.copy_(torch.from_numpy(lr.intercept_).float())

    class Model(torch.nn.Module):
        def __init__(self):
            super().__init__()
            self.encoder = encoder
            self.head = head

        def forward(self, input_ids, attention_mask):
            return self.head(self.encoder(input_ids, attention_mask)).squeeze(-1)

    initial = inputs(tokenizer, ["آزمایش", "ثبت سفارش نمونه"], 64)
    fp32 = out / f"persiansms-semantic-v{version}-fp32.onnx"
    torch.onnx.export(Model().eval(), tuple(torch.from_numpy(initial[k]) for k in ("input_ids", "attention_mask")),
                      fp32, input_names=["input_ids", "attention_mask"], output_names=["spam_logit"],
                      dynamic_axes={"input_ids": {0: "batch", 1: "sequence"},
                                    "attention_mask": {0: "batch", 1: "sequence"},
                                    "spam_logit": {0: "batch"}}, opset_version=17, dynamo=False)
    onnx.checker.check_model(str(fp32))
    canonicalize_shared_weights(fp32)
    int8 = out / f"persiansms-semantic-v{version}-int8.onnx"
    quantize_dynamic(str(fp32), str(int8), weight_type=QuantType.QInt8,
                     op_types_to_quantize=list(ops), per_channel=True)
    onnx.checker.check_model(str(int8))
    return fp32, int8


def run(messages, pretrained, out, guards, benchmark_samples, threads):
    verify(pretrained)
    torch.set_num_threads(threads)
    torch.manual_seed(5821)
    tokenizer = AutoTokenizer.from_pretrained(pretrained, local_files_only=True)
    encoder = Encoder(AutoModel.from_pretrained(pretrained, local_files_only=True,
                                                 add_pooling_layer=False, attn_implementation="eager",
                                                 use_safetensors=True)).eval().requires_grad_(False)
    texts = [m.text for m in messages]
    y = np.array([m.label for m in messages])
    train = np.array([m.split == "train" for m in messages])
    val = np.array([m.split == "validation" for m in messages])
    models = []
    feature_cache = out.parent / "semantic-feature-cache"
    feature_cache.mkdir(exist_ok=True)
    source_key = (pretrained / "source.json").read_bytes()
    fingerprint = hashlib.sha256(source_key + "\x00".join(texts).encode("utf-8")).hexdigest()

    def features(values, maximum):
        with torch.inference_mode():
            return np.concatenate([
                encoder(*(torch.from_numpy(feed[k]) for k in ("input_ids", "attention_mask"))).cpu().numpy()
                for batch in batches(values, 24)
                for feed in [inputs(tokenizer, batch, maximum)]
            ])

    lengths = [len(tokens) for tokens in tokenizer(texts, add_special_tokens=False, verbose=False)["input_ids"]]
    selected_lengths = {}
    for limit in (64, 128, 256):
        key = feature_cache / f"{fingerprint}-{limit}.npy"
        previous = next((p for p in (64, 128) if p < limit and max(lengths) <= p - 2), None)
        if previous is not None:
            data = np.load(feature_cache / f"{fingerprint}-{previous}.npy")
        elif key.exists():
            data = np.load(key)
        elif limit == 64:
            data = features(texts, limit)
            np.save(key, data)
        else:
            prior = 64 if limit == 128 else 128
            data = np.load(feature_cache / f"{fingerprint}-{prior}.npy").copy()
            changed = [i for i, size in enumerate(lengths) if size > prior - 2]
            if changed:
                data[changed] = features([texts[i] for i in changed], limit)
            np.save(key, data)
        best = None
        for c in (0.25, 1, 4):
            lr = LogisticRegression(C=c, class_weight="balanced", max_iter=500, random_state=5821)
            lr.fit(data[train], y[train])
            raw = lr.decision_function(data)
            p, cal = calibrated(raw, y, val)
            level = threshold(p[val], y[val], guards[val])
            validation = outcomes(y[val], (p[val] >= level) & ~guards[val])
            score = (validation["tp"], -validation["fp"], -limit, -c)
            if best is None or score > best[0]:
                best = (score, limit, lr, raw)
        models.append(best)
        selected_lengths[str(limit)] = {"validated_tp": best[0][0], "validated_fp": -best[0][1]}
        print(f"ALBERT head evaluated at {limit} tokens", flush=True)

    _, length, lr, reference = max(models, key=lambda x: x[0])
    fp32, int8 = export(encoder, lr, out, tokenizer)
    tokenizer_dir = out / "tokenizer"
    tokenizer.save_pretrained(tokenizer_dir)
    if (pretrained / "spiece.model").exists():
        shutil.copyfile(pretrained / "spiece.model", tokenizer_dir / "spiece.model")
    trials = {}
    timings = {}
    thresholds = {}
    predictions = {}
    probabilities = {}
    vectors = []
    for name, path in (("fp32", fp32), ("int8", int8)):
        options = ort.SessionOptions()
        options.intra_op_num_threads = threads
        options.inter_op_num_threads = 1
        start = time.perf_counter()
        session = ort.InferenceSession(str(path), options, providers=["CPUExecutionProvider"])
        load_ms = (time.perf_counter() - start) * 1000

        def inference_batch(values):
            return np.concatenate([
                session.run(None, {k: v for k, v in inputs(tokenizer, b, length).items() if k != "token_type_ids"})[0]
                for b in batches(values, 24)
            ])

        def inference(values):
            return length_batched(values, inference_batch)

        raw = inference(texts)
        if name == "fp32" and not np.allclose(reference, raw, atol=8e-4):
            raise RuntimeError("FP32 ONNX logits diverged from trained ALBERT")
        p, calibration = calibrated(raw, y, val)
        standalone = threshold(p[val], y[val], np.zeros(int(sum(val)), dtype=bool))
        protected = threshold(p[val], y[val], guards[val])
        probabilities[name] = p
        decisions = (p >= protected) & ~guards
        thresholds[name] = {"standalone": standalone, "protected": protected, "calibration": calibration}
        predictions[name] = decisions
        trials[name] = {"metrics": report(messages, p >= standalone, p, standalone, min(.2, standalone)),
                        "protected_metrics": report(messages, decisions, p, protected, min(.2, protected)),
                        "size_bytes": path.stat().st_size, "logit_mae_vs_fp32_torch": float(np.abs(raw - reference).mean())}
        timings[name] = benchmark(inference, benchmark_samples)
        timings[name]["session_load_ms"] = load_ms
        token_start = time.perf_counter()
        inputs(tokenizer, benchmark_samples, length)
        timings[name]["batch_tokenization_ms"] = (time.perf_counter() - token_start) * 1000
        fixture = "مبلغ سفارش دریافت شد. برای استفاده از خدمات با ما تماس بگیرید."
        feed = inputs(tokenizer, [fixture], length)
        golden_logit = float(inference([fixture])[0])
        golden_probability = 1 / (1 + np.exp(-np.clip(golden_logit * calibration["slope"] + calibration["offset"], -50, 50)))
        vectors.append({"fixture": fixture, "model": name, "input_ids": feed["input_ids"][0].tolist(),
                        "attention_mask": feed["attention_mask"][0].tolist(), "logit": golden_logit,
                        "calibrated_probability": float(golden_probability),
                        "decision": "spam" if golden_probability >= standalone else
                        "ham" if golden_probability < min(.2, standalone) else "uncertain"})
    save(out / "golden-vectors.json", vectors)
    return trials, predictions, probabilities, thresholds, timings, {
        "revision": REVISION, "encoder": "frozen ALBERT",
        "max_length": length, "length_trials": selected_lengths, "device": "CPU",
        "tokenizer_bytes": sum(p.stat().st_size for p in tokenizer_dir.iterdir()), "opset": 17,
    }
