import ctypes
import os
import platform
import time
from ctypes import wintypes

import numpy as np

from semantic_encoder import CPU_THREADS, ENCODER_INT8_SHA256, MAX_LENGTH, hash_file, pooled, public_inputs
from semantic_heads import STRUCTURE, cleaned, decode, features


def working_set():
    if os.name != "nt":
        return None

    class Counters(ctypes.Structure):
        _fields_ = [("size", wintypes.DWORD), ("page_faults", wintypes.DWORD),
                    ("peak_working_set", ctypes.c_size_t), ("working_set", ctypes.c_size_t),
                    *((name, ctypes.c_size_t) for name in ("peak_paged", "paged", "peak_nonpaged", "nonpaged",
                                                           "pagefile", "peak_pagefile"))]

    counters = Counters()
    counters.size = ctypes.sizeof(counters)
    kernel = ctypes.WinDLL("kernel32")
    kernel.GetCurrentProcess.restype = wintypes.HANDLE
    psapi = ctypes.WinDLL("psapi")
    psapi.GetProcessMemoryInfo.argtypes = (wintypes.HANDLE, ctypes.POINTER(Counters), wintypes.DWORD)
    if psapi.GetProcessMemoryInfo(kernel.GetCurrentProcess(), ctypes.byref(counters), counters.size):
        return {"current_working_set_bytes": counters.working_set, "peak_working_set_bytes": counters.peak_working_set}
    return None


def physical_memory():
    if os.name != "nt":
        return None

    class Status(ctypes.Structure):
        _fields_ = [("size", wintypes.DWORD), ("load", wintypes.DWORD),
                    *((name, ctypes.c_ulonglong) for name in ("total", "available", "page_total", "page_available",
                                                             "virtual_total", "virtual_available", "virtual_extended"))]

    status = Status()
    status.size = ctypes.sizeof(status)
    if ctypes.WinDLL("kernel32").GlobalMemoryStatusEx(ctypes.byref(status)):
        return {"physical_bytes": status.total, "available_at_report_bytes": status.available}
    return None


def onnx_baseline(output, stress_matrix, model_output):
    import onnx
    from onnx import TensorProto, helper, numpy_helper

    width = stress_matrix.shape[1]
    with np.load(output / "sms-local-semantic.npz", allow_pickle=False) as checkpoint:
        data = {name: checkpoint[name].astype(np.float32) for name in ("w0", "w1", "b0", "b1")}
    builds = {
        "fp32": data,
        "fp16_storage_fp32_compute": {name: value.astype(np.float16) for name, value in data.items()},
        "int8_storage_fp32_compute": {name: value for name, value in data.items()},
    }
    for mode, arrays in builds.items():
        initializers, prefix = [], []
        for name, array in arrays.items():
            target = name
            if mode.startswith("fp16"):
                target = name + "_compressed"
                prefix.append(helper.make_node("Cast", [target], [name], to=TensorProto.FLOAT))
            elif mode.startswith("int8") and name.startswith("w"):
                scale = np.maximum(np.abs(array).max(axis=0) / 127, 1e-8).astype(np.float32)
                target = name + "_compressed"
                array = np.clip(np.rint(array / scale), -127, 127).astype(np.int8)
                initializers.append(numpy_helper.from_array(scale, name + "_scale"))
                prefix.append(helper.make_node("DequantizeLinear", [target, name + "_scale"], [name], axis=1))
            initializers.append(numpy_helper.from_array(array, target))
        nodes = prefix + [
            helper.make_node("MatMul", ["inputs", "w0"], ["dense0"]),
            helper.make_node("Add", ["dense0", "b0"], ["biased0"]),
            helper.make_node("Tanh", ["biased0"], ["hidden"]),
            helper.make_node("MatMul", ["hidden", "w1"], ["dense1"]),
            helper.make_node("Add", ["dense1", "b1"], ["logits"]),
        ]
        inputs = [helper.make_tensor_value_info("inputs", TensorProto.FLOAT, ["N", width])]
        outputs = [helper.make_tensor_value_info("logits", TensorProto.FLOAT, ["N", data["b1"].size])]
        model = helper.make_model(helper.make_graph(nodes, "semantic_head", inputs, outputs, initializers),
                                  opset_imports=[helper.make_opsetid("", 17)], ir_version=9)
        onnx.checker.check_model(model)
        path = output / f"sms-local-semantic-{mode}.onnx"
        onnx.save(model, path)
        try:
            model_output[mode] = benchmark(path, {"inputs": stress_matrix.astype(np.float32)})
        except (ValueError, RuntimeError, OSError) as error:
            model_output[mode] = {"status": type(error).__name__, "bytes": path.stat().st_size}


def benchmark(path, values):
    import onnxruntime as ort

    options = ort.SessionOptions()
    options.intra_op_num_threads = CPU_THREADS
    options.inter_op_num_threads = 1
    before_memory = working_set()
    before_start = time.perf_counter()
    session = ort.InferenceSession(path, sess_options=options, providers=["CPUExecutionProvider"])
    actual_inputs = {item.name for item in session.get_inputs()}
    if isinstance(values, dict):
        total = next(iter(values.values())).shape[0]
        values = [{key: value[i:i + 1] for key, value in values.items()} for i in range(total)]
    batches = [{key: value for key, value in inputs.items() if key in actual_inputs} for inputs in values]
    initialize = time.perf_counter() - before_start
    scores, times = [], []
    for _ in range(3):
        session.run(None, batches[0])
    for inputs in batches:
        started = time.perf_counter()
        scores.append(session.run(None, inputs)[0])
        times.append((time.perf_counter() - started) * 1000)
    after_memory = working_set()
    delta = (max(0, after_memory["current_working_set_bytes"] - before_memory["current_working_set_bytes"])
             if after_memory and before_memory else None)
    return {"status": "desktop_cpu_verified", "bytes": path.stat().st_size, "median_ms_batch1": float(np.median(times)),
            "p95_ms_batch1": float(np.quantile(times, 0.95)), "initialization_seconds": initialize,
            "working_set_delta_bytes": delta, "scores": decode(np.vstack(scores))[:, 1]}


def onnx_transformer(output, trained, stress):
    cache, last, head, use_structure, key = trained
    torch = cache.torch

    class Combined(torch.nn.Module):
        def __init__(self):
            super().__init__()
            self.base, self.last, self.head = cache.base, last, head

        def forward(self, ids, mask, structure):
            hidden = self.base(input_ids=ids, attention_mask=mask, return_dict=True).last_hidden_state
            result = pooled(self.last, hidden, mask.bool())
            if use_structure:
                result = torch.cat((result, structure), dim=1)
            else:
                result = result + structure[:, :1] * 0
            return self.head(result)

    texts = [cleaned(row["text"]) for row in stress]
    tokens = cache.tokenizer(texts, padding="max_length", max_length=MAX_LENGTH, truncation=True, return_tensors="pt")
    structural = torch.from_numpy(np.asarray([features(text) for text in texts], dtype=np.float32))
    model = Combined().eval()
    values = {"input_ids": tokens["input_ids"].numpy(), "attention_mask": tokens["attention_mask"].numpy(),
              "structure": structural.numpy()}
    model_path = output / "sms-minilm-fp32.onnx"
    with torch.inference_mode():
        torch.onnx.export(model, (tokens["input_ids"][:1], tokens["attention_mask"][:1], structural[:1]), str(model_path),
                          input_names=list(values), output_names=["logits"], opset_version=17, dynamo=False,
                          dynamic_axes={name: {0: "batch"} for name in (*values, "logits")})
    results = {"fp32": benchmark(model_path, values)}
    from onnxruntime.quantization import QuantType, quantize_dynamic

    quantized = output / "sms-minilm-int8.onnx"
    try:
        quantize_dynamic(model_path, quantized, weight_type=QuantType.QInt8, op_types_to_quantize=["MatMul", "Gather"])
        results["int8"] = benchmark(quantized, values)
    except Exception as error:
        results["int8"] = {"status": "not_verified", "error_class": type(error).__name__}
    try:
        import onnx
        from onnxruntime.transformers.float16 import convert_float_to_float16

        converted = output / "sms-minilm-fp16.onnx"
        onnx.save(convert_float_to_float16(onnx.load(model_path), keep_io_types=True), converted)
        results["fp16"] = benchmark(converted, values)
    except Exception as error:
        results["fp16"] = {"status": "not_verified", "error_class": type(error).__name__}
    return key, results


def benchmark_public_backbone(path, stress):
    import onnxruntime as ort
    from tokenizers import Tokenizer

    model = path / "model_public_int8.onnx"
    if hash_file(model) != ENCODER_INT8_SHA256:
        raise ValueError("Public backbone checksum mismatch.")
    tokenizer = Tokenizer.from_file(str(path / "tokenizer.json"))
    tokenizer.enable_truncation(max_length=MAX_LENGTH)
    tokenizer.no_padding()
    options = ort.SessionOptions()
    options.intra_op_num_threads = CPU_THREADS
    options.inter_op_num_threads = 1
    started = time.perf_counter()
    session = ort.InferenceSession(model, sess_options=options, providers=["CPUExecutionProvider"])
    initialize = time.perf_counter() - started
    input_keys = {item.name for item in session.get_inputs()}
    encoded = tokenizer.encode_batch([cleaned(row["text"]) for row in stress])
    times = []
    for loop, item in enumerate((encoded[0], *encoded)):
        values = public_inputs(item, input_keys)
        started = time.perf_counter()
        session.run(["last_hidden_state"], values)
        if loop:
            times.append((time.perf_counter() - started) * 1000)
    return {"status": "desktop_cpu_verified", "bytes": model.stat().st_size, "median_ms_batch1": float(np.median(times)),
            "p95_ms_batch1": float(np.quantile(times, 0.95)), "initialization_seconds": initialize,
            "scope": "publisher AVX2 INT8 backbone only; task head and tokenizer timing not included"}


def exported_public_adapter(output, encoder_path, stress, candidate):
    import onnx
    from onnx import TensorProto, helper, numpy_helper
    from tokenizers import Tokenizer

    original = encoder_path / "model_public_int8.onnx"
    if hash_file(original) != ENCODER_INT8_SHA256:
        raise ValueError("Public backbone checksum mismatch.")
    model = onnx.load(original)
    graph = model.graph
    if not any(item.name == "last_hidden_state" for item in graph.output):
        raise ValueError("Unexpected public backbone output.")
    initializers = [numpy_helper.from_array(np.asarray([1], dtype=np.int64), "psms_sequence_axis"),
                    numpy_helper.from_array(np.asarray([2], dtype=np.int64), "psms_channel_axis")]
    nodes = [
        helper.make_node("Cast", ["attention_mask"], ["psms_mask_float"], to=TensorProto.FLOAT),
        helper.make_node("Unsqueeze", ["psms_mask_float", "psms_channel_axis"], ["psms_mask"]),
        helper.make_node("Mul", ["last_hidden_state", "psms_mask"], ["psms_masked_tokens"]),
        helper.make_node("ReduceSum", ["psms_masked_tokens", "psms_sequence_axis"], ["psms_token_sum"], keepdims=0),
        helper.make_node("ReduceSum", ["psms_mask_float", "psms_sequence_axis"], ["psms_token_count"], keepdims=1),
        helper.make_node("Div", ["psms_token_sum", "psms_token_count"], ["psms_pooled"]),
    ]
    source = "psms_pooled"
    if "_structural_" in candidate:
        graph.input.append(helper.make_tensor_value_info("semantic_structure", TensorProto.FLOAT, ["batch", len(STRUCTURE)]))
        nodes.append(helper.make_node("Concat", [source, "semantic_structure"], ["psms_features"], axis=1))
        source = "psms_features"
    with np.load(output / f"sms-{candidate}.npz", allow_pickle=False) as weights:
        initializers.extend(numpy_helper.from_array(weights[key].astype(np.float32), "psms_" + key)
                            for key in ("w0", "w1", "b0", "b1"))
        num_outputs = weights["b1"].size
    nodes += [
        helper.make_node("MatMul", [source, "psms_w0"], ["psms_dense0"]),
        helper.make_node("Add", ["psms_dense0", "psms_b0"], ["psms_biased0"]),
        helper.make_node("Tanh", ["psms_biased0"], ["psms_hidden"]),
        helper.make_node("MatMul", ["psms_hidden", "psms_w1"], ["psms_dense1"]),
        helper.make_node("Add", ["psms_dense1", "psms_b1"], ["psms_logits"]),
    ]
    graph.initializer.extend(initializers)
    graph.node.extend(nodes)
    del graph.output[:]
    graph.output.append(helper.make_tensor_value_info("psms_logits", TensorProto.FLOAT, ["batch", num_outputs]))
    onnx.checker.check_model(model)
    asset = output / "sms-minilm-public-int8-task-head.onnx"
    onnx.save(model, asset)
    tokenizer = Tokenizer.from_file(str(encoder_path / "tokenizer.json"))
    tokenizer.enable_truncation(max_length=MAX_LENGTH)
    tokenizer.no_padding()
    texts = [cleaned(row["text"]) for row in stress]
    tokens = tokenizer.encode_batch(texts)
    values = [{**public_inputs(item, {entry.name for entry in graph.input}),
               "semantic_structure": np.asarray([features(text)], dtype=np.float32)}
              for item, text in zip(tokens, texts, strict=True)]
    return benchmark(asset, values)


def benchmark_transformer_e2e(output, encoder_path, stress):
    import onnx
    import onnxruntime as ort
    from tokenizers import Tokenizer

    formats = {}
    for variant in ("fp32", "fp16", "int8"):
        path = output / f"sms-minilm-{variant}.onnx"
        if not path.is_file():
            formats[variant] = {"status": "no_export"}
            continue
        try:
            graph = onnx.load(path, load_external_data=False)
            operators = sorted({f"{node.domain or 'ai.onnx'}::{node.op_type}" for node in graph.graph.node})
            opsets = {op.domain or "ai.onnx": op.version for op in graph.opset_import}
            del graph
            options = ort.SessionOptions()
            options.intra_op_num_threads = CPU_THREADS
            options.inter_op_num_threads = 1
            started = time.perf_counter()
            tokenizer = Tokenizer.from_file(str(encoder_path / "tokenizer.json"))
            tokenizer.enable_truncation(max_length=MAX_LENGTH)
            tokenizer.enable_padding(length=MAX_LENGTH, pad_id=tokenizer.token_to_id("<pad>"), pad_token="<pad>")
            session = ort.InferenceSession(path, sess_options=options, providers=["CPUExecutionProvider"])
            inputs = {name.name for name in session.get_inputs()}
            startup = time.perf_counter() - started

            def infer(text):
                message = cleaned(text)
                values = public_inputs(tokenizer.encode(message), inputs)
                if "structure" in inputs:
                    values["structure"] = np.asarray([features(message)], dtype=np.float32)
                return decode(session.run(None, values)[0])[0]

            infer(stress[0]["text"])
            intervals = []
            for row in stress:
                started = time.perf_counter()
                scores = infer(row["text"])
                intervals.append((time.perf_counter() - started) * 1000)
                if not np.isfinite(scores).all():
                    raise ValueError("Nonfinite ONNX output.")
            formats[variant] = {"status": "desktop_cpu_verified", "bytes": path.stat().st_size,
                                "initialization_seconds_including_tokenizer": startup,
                                "median_ms": float(np.median(intervals)), "p95_ms": float(np.quantile(intervals, 0.95)),
                                "synthetic_inputs": len(stress), "working_set": working_set(), "operator_domains": opsets,
                                "operators": operators, "android_abi": "arm64-v8a/x86_64 not tested on device"}
            del session
        except Exception as error:
            formats[variant] = {"status": "unverified", "error_class": type(error).__name__, "bytes": path.stat().st_size}
    return formats


def deployment_experiment(output, encoder_path, trained, matrix, local_best, semantic_best, scores, stress_pos, stress):
    from model import labels

    formats = {"nonlinear_fallback": {}, "transformer": {}}
    reference = {local_best: scores[local_best][stress_pos]}
    try:
        onnx_baseline(output, matrix[stress_pos], formats["nonlinear_fallback"])
    except (ImportError, OSError, ValueError, RuntimeError) as error:
        formats["nonlinear_fallback"]["status"] = type(error).__name__
    transformer_key = None
    if trained:
        try:
            transformer_key, formats["transformer"] = onnx_transformer(output, trained, stress)
            reference[transformer_key] = scores[transformer_key][stress_pos]
        except Exception as error:
            formats["transformer"]["status"] = f"export_or_runtime_unverified_{type(error).__name__}"
    if encoder_path and (encoder_path / "model_public_int8.onnx").is_file():
        try:
            formats["public_encoder"] = {"avx2_int8": benchmark_public_backbone(encoder_path, stress)}
        except Exception as error:
            formats["public_encoder"] = {"status": type(error).__name__}
        if semantic_best.startswith("minilm_int8_frozen_"):
            try:
                transformer_key = semantic_best
                reference[transformer_key] = scores[transformer_key][stress_pos]
                formats["transformer"]["public_int8_frozen_with_private_head"] = exported_public_adapter(
                    output, encoder_path, stress, semantic_best
                )
            except Exception as error:
                formats["transformer"]["public_int8_frozen_with_private_head"] = {
                    "status": "not_verified", "error_class": type(error).__name__
                }
    actual = labels(stress)
    for name, variants in formats.items():
        original = reference.get(transformer_key if name == "transformer" else local_best)
        for item in variants.values():
            if not isinstance(item, dict) or "scores" not in item:
                continue
            series = item.pop("scores")
            item["maximum_score_change_from_python"] = float(np.max(np.abs(series - original)))
            item["changed_binary_results"] = int(((series >= 0.5) != (original >= 0.5)).sum())
            item["synthetic_error_count"] = int(((series >= 0.5) != actual).sum())
    return {"formats": formats, "tokenizer_json_bytes": (encoder_path / "tokenizer.json").stat().st_size
            if encoder_path and (encoder_path / "tokenizer.json").is_file() else None,
            "device": platform.machine() + " Windows CPU", "timing_scope": "desktop inference only, tokenizer and preprocessing excluded",
            "android": "ONNX Runtime Android and equivalent tokenizer/preprocessing are candidates for API 24. "
                       "An arm64 model run, startup memory, latency and battery are unmeasured. No mobile integration.",
            "working_set": working_set(), "distillation_status": "no trained mobile distillation student beyond the pretrained public MiniLM"}
