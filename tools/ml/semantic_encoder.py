import copy
import hashlib
import json
import os
import time

import numpy as np

from dataset import PipelineError, encoded, write_private


MAX_LENGTH = 80
CPU_THREADS = 6
ENCODER_REVISION = "e8f8c211226b894fcb81acc59f3b34ba3efd5f42"
TEACHER_REVISION = "7ae557604adf67be50417f59c2c2f167def9a775"
ENCODER_SHA256 = "eaa086f0ffee582aeb45b36e34cdd1fe2d6de2bef61f8a559a1bbc9bd955917b"
TEACHER_SHA256 = "fdf756fa7fcbe7404d5c60e26bff1a0c8b8aa1f72ced49e7dd0210fe288fb7fe"
ENCODER_INT8_SHA256 = "98a01d88b7de996cdea58c32ca71208c09968d143798814b2ea09d3439dc334f"


def offline_runtime():
    os.environ["HF_HUB_OFFLINE"] = "1"
    os.environ["TRANSFORMERS_OFFLINE"] = "1"
    os.environ["HF_HUB_DISABLE_TELEMETRY"] = "1"
    os.environ["TOKENIZERS_PARALLELISM"] = "false"
    import torch

    torch.set_num_threads(CPU_THREADS)
    return torch


def local_transformer(path, causal=False):
    from transformers import AutoModel, AutoModelForCausalLM, AutoTokenizer

    if not (path / "model.safetensors").is_file() or not (path / "tokenizer.json").is_file():
        raise PipelineError("The approved local model weights or tokenizer are missing.")
    if hash_file(path / "model.safetensors") != (TEACHER_SHA256 if causal else ENCODER_SHA256):
        raise PipelineError("Approved model weights failed public-file checksum verification.")
    factory = AutoModelForCausalLM if causal else AutoModel
    tokenizer = AutoTokenizer.from_pretrained(path, local_files_only=True, trust_remote_code=False, use_fast=True)
    model = factory.from_pretrained(path, local_files_only=True, trust_remote_code=False, use_safetensors=True,
                                    attn_implementation="eager").eval()
    return tokenizer, model


class EncoderCache:
    def __init__(self, path, work, texts, tail_blocks=1):
        self.torch = offline_runtime()
        torch = self.torch
        self.tokenizer, self.base = local_transformer(path)
        if self.base.config.model_type != "bert":
            raise PipelineError("The Phase 4.6 last-block adapter requires the approved BERT-shaped MiniLM.")
        layers = list(self.base.encoder.layer)
        self.last = (copy.deepcopy(layers[-1]) if tail_blocks == 1 else
                     torch.nn.ModuleList(copy.deepcopy(layers[-tail_blocks:]))).eval()
        self.base.encoder.layer = torch.nn.ModuleList(layers[:-tail_blocks])
        self.base.requires_grad_(False)
        self.unique = list(dict.fromkeys(texts))
        self.mapping = {text: index for index, text in enumerate(self.unique)}
        self.hidden_size = self.base.config.hidden_size
        settings = {"encoder_revision": ENCODER_REVISION, "max_length": MAX_LENGTH, "pre_layer_dtype": "float16",
                     "tail_blocks": tail_blocks,
                    "input_digest": hashlib.sha256(encoded(self.unique)).hexdigest(),
                    "weights_digest": hash_file(path / "model.safetensors"),
                    "tokenizer_digest": hash_file(path / "tokenizer.json"),
                    "unique_inputs": len(self.unique)}
        self.token_ids = self.tokenizer(self.unique, truncation=True, max_length=MAX_LENGTH)["input_ids"]
        self.provenance = settings
        self.lengths = np.asarray([len(tokens) for tokens in self.token_ids])
        self.shape = (len(self.unique), MAX_LENGTH, self.hidden_size)
        storage = work / "sms-encoder-private.f16"
        manifest = work / "sms-encoder-cache.json"
        self.encoding_seconds = 0
        self.cache_reused = (manifest.is_file() and json.loads(manifest.read_bytes()) == settings
                             and storage.is_file() and storage.stat().st_size == int(np.prod(self.shape)) * 2)
        if not self.cache_reused:
            manifest.unlink(missing_ok=True)
            started = time.perf_counter()
            states = np.memmap(storage, dtype=np.float16, mode="w+", shape=self.shape)
            for start, batch in enumerate(self.batches(np.arange(len(self.unique)), 48)):
                tokens = self.tokenizer.pad({"input_ids": [self.token_ids[index] for index in batch]},
                                            padding=True, return_tensors="pt")
                with torch.inference_mode():
                    output = self.base(**tokens, return_dict=True).last_hidden_state
                width = output.shape[1]
                states[batch, :width] = output.numpy().astype(np.float16)
                if (start + 1) % 40 == 0:
                    print(f"Encoded {min((start + 1) * 48, len(self.unique))}/{len(self.unique)} unique inputs.", flush=True)
            states.flush()
            del states
            self.encoding_seconds = time.perf_counter() - started
            write_private(manifest, (encoded(settings),))
        self.states = np.memmap(storage, dtype=np.float16, mode="r", shape=self.shape)

    def indexes(self, texts):
        return np.asarray([self.mapping[text] for text in texts], dtype=np.int64)

    def batches(self, indexes, size):
        order = indexes[np.argsort(self.lengths[indexes], kind="stable")]
        for start in range(0, len(order), size):
            yield order[start:start + size]

    def batch(self, indices):
        torch = self.torch
        width = int(self.lengths[indices].max())
        state = torch.from_numpy(self.states[indices, :width].astype(np.float32))
        mask = torch.from_numpy(np.arange(width)[None, :] < self.lengths[indices, None])
        return state, mask


def hash_file(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def pooled(last, state, mask):
    attention = (~mask[:, None, None, :]).to(state.dtype) * -10000
    layers = last if isinstance(last, last_module_list()) else (last,)
    for layer in layers:
        state = layer(state, attention_mask=attention)[0]
    weights = mask[:, :, None].to(state.dtype)
    return (state * weights).sum(dim=1) / weights.sum(dim=1).clamp_min(1)


def last_module_list():
    from torch.nn import ModuleList

    return ModuleList


def public_inputs(item, input_names):
    return {name: np.asarray([items], dtype=np.int64) for name, items in (
        ("input_ids", item.ids), ("attention_mask", item.attention_mask), ("token_type_ids", item.type_ids)
    ) if name in input_names}


def public_int8_embeddings(path, work, texts):
    import onnxruntime as ort
    from tokenizers import Tokenizer

    started = time.perf_counter()
    model = path / "model_public_int8.onnx"
    if hash_file(model) != ENCODER_INT8_SHA256:
        raise PipelineError("The public ONNX encoder failed checksum verification.")
    unique = list(dict.fromkeys(texts))
    mapping = {text: index for index, text in enumerate(unique)}
    tokenizer_path = path / "tokenizer.json"
    tokenizer = Tokenizer.from_file(str(tokenizer_path))
    digest = hashlib.sha256(encoded([ENCODER_INT8_SHA256, hash_file(tokenizer_path), MAX_LENGTH,
                                     "unpadded_per_example", unique])).hexdigest()
    cache = work / "sms-minilm-quantized-embeddings.npz"
    if cache.is_file():
        with np.load(cache, allow_pickle=False) as saved:
            vectors = saved["embeddings"] if str(saved["digest"]) == digest else None
        if vectors is not None and len(vectors) == len(unique):
            return vectors[np.asarray([mapping[text] for text in texts])], {
                "seconds": time.perf_counter() - started, "reused_cache": True, "unique_inputs": len(unique)
            }
    tokenizer.enable_truncation(max_length=MAX_LENGTH)
    tokenizer.no_padding()
    options = ort.SessionOptions()
    options.intra_op_num_threads = CPU_THREADS
    options.inter_op_num_threads = 1
    session = ort.InferenceSession(model, sess_options=options, providers=["CPUExecutionProvider"])
    input_names = {item.name for item in session.get_inputs()}
    outputs = {item.name for item in session.get_outputs()}
    if not {"input_ids", "attention_mask"}.issubset(input_names) or "last_hidden_state" not in outputs:
        raise PipelineError("The public ONNX encoder exposes an unexpected interface.")
    vectors = np.empty((len(unique), 384), dtype=np.float32)
    for index, item in enumerate(tokenizer.encode_batch(unique)):
        inputs = public_inputs(item, input_names)
        hidden = session.run(["last_hidden_state"], inputs)[0][0]
        vectors[index] = hidden.mean(axis=0)
        if (index + 1) % 1920 == 0:
            print(f"Encoded {index + 1}/{len(unique)} unique inputs with public INT8 MiniLM.", flush=True)
    import io

    result = io.BytesIO()
    np.savez_compressed(result, embeddings=vectors, digest=np.asarray(digest))
    write_private(cache, (result.getvalue(),))
    return vectors[np.asarray([mapping[text] for text in texts])], {
        "seconds": time.perf_counter() - started, "reused_cache": False, "unique_inputs": len(unique),
        "public_int8_backbone_bytes": model.stat().st_size,
    }
