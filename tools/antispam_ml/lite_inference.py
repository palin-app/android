import collections
import gzip
import json
import math
import re


class LiteModel:
    def __init__(self, path):
        with gzip.open(path, "rt", encoding="utf-8") as file:
            self.config = json.load(file)
        if self.config["format"] != 1:
            raise ValueError("Unsupported Lite model format")

    def score(self, sanitized_text):
        logit = self.config["intercept"]
        offset = 0
        text = sanitized_text.lower()
        for part in self.config["parts"]:
            if part["analyzer"] == "char":
                terms = re.sub(r"\s\s+", " ", text)
            else:
                terms = re.findall(part["token_pattern"], text)
            start, end = part["ngram_range"]
            vocab = part["vocabulary"]
            counts = collections.Counter()
            for size in range(start, end + 1):
                for i in range(len(terms) - size + 1):
                    window = terms[i:i + size]
                    token = window if isinstance(terms, str) else " ".join(window)
                    if token in vocab:
                        counts[vocab[token]] += 1
            weighted = {i: (1 + math.log(count)) * part["idf"][i] for i, count in counts.items()}
            norm = math.sqrt(sum(x * x for x in weighted.values()))
            if norm:
                logit += sum(self.config["weights"][offset + i] * x / norm for i, x in weighted.items())
            offset += len(vocab)
        return logit

    def predict(self, sanitized_text):
        calibration = self.config["calibration"]
        score = calibration["slope"] * self.score(sanitized_text) + calibration["offset"]
        p = 1 / (1 + math.exp(-max(-60, min(60, score))))
        if p >= self.config["spam_threshold"]:
            return p, "spam"
        return p, "ham" if p < self.config["ham_threshold"] else "uncertain"
