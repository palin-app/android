import json
import os
import subprocess
import tempfile
import time
from pathlib import Path
from base64 import b64encode

import numpy as np
import psutil
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import average_precision_score, brier_score_loss, roc_auc_score


def save(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2, allow_nan=False) + "\n", encoding="utf-8")


def outcomes(labels, decision):
    y = np.asarray(labels)
    d = np.asarray(decision)
    tp, tn = int(sum((y == 1) & d)), int(sum((y == 0) & ~d))
    fp, fn = int(sum((y == 0) & d)), int(sum((y == 1) & ~d))

    def divide(a, b):
        return a / b if b else None

    return {"n": len(y), "tp": tp, "tn": tn, "fp": fp, "fn": fn,
            "accuracy": divide(tp + tn, len(y)), "precision": divide(tp, tp + fp),
            "recall": divide(tp, tp + fn), "f1": divide(2 * tp, 2 * tp + fp + fn),
            "specificity": divide(tn, tn + fp), "fpr": divide(fp, fp + tn),
            "fnr": divide(fn, tp + fn), "matrix_tn_fp_fn_tp": [[tn, fp], [fn, tp]]}


def calibrated(scores, labels, validation):
    calibration = LogisticRegression(C=1e3).fit(scores[validation, None], labels[validation])
    return calibration.predict_proba(scores[:, None])[:, 1], {
        "slope": float(calibration.coef_[0, 0]), "offset": float(calibration.intercept_[0]),
    }


def threshold(prob, labels, guards, max_fpr=0.1):
    order = np.argsort(prob)[::-1]
    scores, y, eligible = prob[order], labels[order], ~guards[order]
    positives = np.cumsum((y == 1) & eligible)
    negatives = np.cumsum((y == 0) & eligible)
    ends = np.flatnonzero(np.r_[scores[:-1] != scores[1:], True]) if len(scores) else []
    budget = int(sum(labels == 0) * max_fpr)
    best = (0, 0, float(np.nextafter(1.0, 2.0)))
    for i in ends:
        if negatives[i] > budget:
            break
        best = max(best, (int(positives[i]), -int(negatives[i]), float(scores[i])))
    return best[-1]


def report(messages, decision, probabilities=None, high=None, low=None,
           splits=("train", "validation", "test", "critical")):
    labels = np.asarray([m.label for m in messages])
    result = {}
    for split in splits:
        mask = np.array([m.split == split for m in messages])
        notes = outcomes(labels[mask], decision[mask])
        if probabilities is not None and mask.any():
            y, p = labels[mask], probabilities[mask]
            notes["brier"] = brier_score_loss(y, p)
            notes["pr_auc_average_precision"] = average_precision_score(y, p) if len(set(y)) == 2 else None
            notes["roc_auc"] = roc_auc_score(y, p) if len(set(y)) == 2 else None
            notes["uncertain_rate"] = float(np.mean((p >= low) & (p < high)))
        result[split] = notes
    result["test_categories"] = {}
    for category in sorted({m.category for m in messages if m.split == "test"}):
        mask = np.array([m.split == "test" and m.category == category for m in messages])
        result["test_categories"][category] = outcomes(labels[mask], decision[mask])
    return result


def benchmark(predict, samples, corpus=None):
    def run(values):
        start = time.perf_counter()
        predict(values)
        return (time.perf_counter() - start) * 1e3

    process = psutil.Process()
    before = process.memory_info().rss
    first = run(samples[:1])
    times = [run([s]) for s in samples]
    batch = run(samples)
    result = {"first_inference_ms": first, "warm_n": len(times), "p50_ms": np.percentile(times, 50),
              "p95_ms": np.percentile(times, 95), "p99_ms": np.percentile(times, 99),
              "batch_messages": len(samples), "batch_ms": batch, "batch_per_second": len(samples) * 1e3 / batch,
              "process_rss_before_bytes": before, "process_rss_after_bytes": process.memory_info().rss}
    if corpus is not None:
        result.update(corpus_n=len(corpus), corpus_ms=run(corpus))
    return result


def kotlin(texts, detailed=False, diagnostics=False, classes=None):
    classes = classes or Path("app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes").resolve()
    cache = Path.home() / ".gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib"
    jar = next(cache.glob("2.4.21/*/kotlin-stdlib-2.4.21.jar"))
    java = """
import java.io.*;
import java.util.Base64;
import org.persiansms.app.sms.classification.*;
class Reference {
    static void diagnostic(String text) {
        int archive = 0, full = 1, dedicated = 1, fullError = 0, dedicatedError = 0;
        long start = System.nanoTime();
        try {
            var decision = OfflineMessageClassifier.INSTANCE.classify(text, "");
            archive = decision.getArchive() ? 1 : 0;
            full = decision.getClassification() == Classification.AUTHENTICATION
                || decision.getProtection().contains(ProtectionSignal.SECURITY)
                || (!decision.getProtection().isEmpty() && text.length() <= 16384
                    && EssentialDetector.INSTANCE.isRestorableNotice(new ClassificationText(text))) ? 1 : 0;
        } catch (RuntimeException | StackOverflowError e) { fullError = 1; }
        long fullNanos = System.nanoTime() - start;
        start = System.nanoTime();
        String reason = "INSUFFICIENT_EVIDENCE";
        try {
            boolean valid = !text.isBlank() && text.length() <= 16384;
            var msg = valid ? new ClassificationText(text) : null;
            var auth = valid ? AuthenticationDetector.INSTANCE.detect(msg) : null;
            var notice = valid && auth == null ? EssentialDetector.INSTANCE.detect(msg) : null;
            boolean confirmedAuth = auth != null && auth.getCode() != null;
            boolean confirmedNotice = notice != null && notice.getConfirmed() && notice.getSignal() != ProtectionSignal.PERSONAL;
            dedicated = confirmedAuth || confirmedNotice ? 1 : 0;
            long nanos = System.nanoTime() - start;
            if (confirmedAuth) reason = auth.getReason().name();
            else if (confirmedNotice && EssentialDetector.INSTANCE.isRestorableNotice(msg)) reason = notice.getReason().name();
            System.out.printf("%d %d %d %s %d %d %d %d%n", archive, full, dedicated, reason, nanos, fullNanos, fullError, dedicatedError);
        } catch (RuntimeException | StackOverflowError e) {
            dedicatedError = 1;
            System.out.printf("%d %d 1 %s %d %d %d %d%n", archive, full, "INSUFFICIENT_EVIDENCE", System.nanoTime() - start, fullNanos, fullError, dedicatedError);
        }
    }
    public static void main(String[] args) throws Exception {
        if (OfflineMessageClassifier.class.getField("VERSION").getInt(null) != 58) throw new IllegalStateException();
        var input = new BufferedReader(new InputStreamReader(System.in));
        for (String line; (line = input.readLine()) != null;) {
            try {
                var text = new String(Base64.getDecoder().decode(line), java.nio.charset.StandardCharsets.UTF_8);
                if (args.length > 0 && args[0].equals("diagnostics")) { diagnostic(text); continue; }
                var classifier = OfflineMessageClassifier.INSTANCE;
                var decision = classifier.classify(text, "");
                var strong = decision.getClassification() == Classification.AUTHENTICATION
                    || decision.getProtection().contains(ProtectionSignal.SECURITY)
                    || (!decision.getProtection().isEmpty() && text.length() <= 16384
                        && EssentialDetector.INSTANCE.isRestorableNotice(new ClassificationText(text)));
                if (args.length == 0) {
                    System.out.printf("%d %d %d%n", decision.getArchive() ? 1 : 0, strong ? 1 : 0,
                        decision.getClassification() == Classification.UNKNOWN ? 1 : 0);
                } else {
                    long started = System.nanoTime();
                    boolean valid = !text.isBlank() && text.length() <= 16384;
                    var matching = valid ? new ClassificationText(text) : null;
                    var auth = valid ? AuthenticationDetector.INSTANCE.detect(matching) : null;
                    var notice = valid && auth == null ? EssentialDetector.INSTANCE.detect(matching) : null;
                    var dedicated = auth != null && auth.getCode() != null || notice != null && notice.getConfirmed()
                        && notice.getSignal() != ProtectionSignal.PERSONAL;
                    var nanos = System.nanoTime() - started;
                    var restorable = notice != null && dedicated && EssentialDetector.INSTANCE.isRestorableNotice(matching);
                    var reason = auth != null && auth.getCode() != null ? auth.getReason() :
                         restorable ? notice.getReason() : ClassificationReason.INSUFFICIENT_EVIDENCE;
                    System.out.printf("%d %d %d %d %s %d%n", decision.getArchive() ? 1 : 0,
                        strong ? 1 : 0, decision.getClassification() == Classification.UNKNOWN ? 1 : 0,
                        dedicated ? 1 : 0, reason.name(), nanos);
                }
            } catch (RuntimeException | StackOverflowError e) {
                System.out.println(args.length == 0 ? "0 1 1" : "0 1 1 1 INSUFFICIENT_EVIDENCE 0");
            }
        }
    }
}
"""
    with tempfile.TemporaryDirectory() as work:
        source = Path(work) / "Reference.java"
        source.write_text(java, encoding="utf-8")
        res = subprocess.run(["java", "-cp", os.pathsep.join(map(str, (classes, jar))), str(source)]
                             + (["diagnostics"] if diagnostics else ["details"] if detailed else []),
                             input=b"\n".join(b64encode(s.encode()) for s in texts) + b"\n",
                             capture_output=True, timeout=360)
    if res.returncode:
        raise RuntimeError("The version 58 reference could not run. Compile :app:compileDebugKotlin first.")
    lines = res.stdout.decode("ascii").splitlines()
    if len(lines) != len(texts):
        raise RuntimeError("Unexpected number of version 58 decisions")
    if diagnostics:
        return [(bool(int(a)), bool(int(b)), bool(int(d)), reason, int(ns), int(full_ns), int(full_error), int(dedicated_error))
                for a, b, d, reason, ns, full_ns, full_error, dedicated_error in map(str.split, lines)]
    if detailed:
        return [(bool(int(a)), bool(int(b)), bool(int(d)), reason, int(ns))
                for a, b, _, d, reason, ns in map(str.split, lines)]
    values = np.asarray([[int(x) for x in line.split()] for line in lines], dtype=bool)
    return values[:, 0], values[:, 1], values[:, 2]
