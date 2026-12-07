import dataclasses
import gzip
import json
import random
import re
from time import perf_counter
from types import SimpleNamespace

import numpy as np
import psutil
from scipy.sparse import hstack
from scipy.optimize import minimize
from sklearn.feature_extraction.text import CountVectorizer, HashingVectorizer, TfidfTransformer
from sklearn.isotonic import IsotonicRegression
from sklearn.linear_model import LogisticRegression
from sklearn.preprocessing import normalize

from dataset import sanitize
from evaluation import benchmark, outcomes, report, threshold
from lite_transfer_normalization import V2_TRANSFER, normalize_transfer
from lite_v2_review import sanitize_v2_continuation

MAX_FPR = .001
SPLITS = ("train","calibration","validation","screened_new","screened_regression","historical","critical")
TOKENS = r"(?u)\b\w+\b"


@dataclasses.dataclass(frozen=True)
class Trial:
    name: str
    silver: float = 0.
    normalizer: str = "v2-continuation"
    word: tuple = (1,2)
    char: tuple = (2,5)
    min_df: int = 3
    features: int | None = 18000
    c: float = 2.
    class_weight: str | None = "balanced"
    char_weight: float = 1.
    norm: str = "l2"
    sublinear: bool = True
    hashed: bool = False
    augment: bool = False
    anchor_strength: float | None = None


def input_transform(name):
    if name == V2_TRANSFER:
        return normalize_transfer
    return sanitize if name == "v2" else sanitize_v2_continuation


def count_block(part, ngram_range, hashed, vocabulary=None, limit=None, min_df=1):
    settings = {"analyzer":part,"ngram_range":tuple(ngram_range),"token_pattern":TOKENS if part == "word" else None}
    if hashed:
        return HashingVectorizer(**settings,n_features=2**17,alternate_sign=False,norm=None)
    return CountVectorizer(**settings,vocabulary=vocabulary,max_features=limit,min_df=min_df)


def block_design(all_text, train_text, trial, character_analyzer="char", export=True):
    info, training, scoring = [], [], []
    for analyzer,ranges,weight in (("word",trial.word,1.),(character_analyzer,trial.char,trial.char_weight)):
        counts = count_block(analyzer,ranges,trial.hashed,limit=trial.features,min_df=trial.min_df)
        seen = counts.transform(train_text) if trial.hashed else counts.fit_transform(train_text)
        full = counts.transform(all_text) if len(all_text) else None
        if trial.hashed:
            bins = np.flatnonzero(seen.getnnz(axis=0)>=trial.min_df)
            seen = seen[:,bins]
            full = full[:,bins] if full is not None else None
        weighting = TfidfTransformer(norm=trial.norm,sublinear_tf=trial.sublinear).fit(seen)
        training.append(weighting.transform(seen)*weight)
        if full is not None:
            scoring.append(weighting.transform(full)*weight)
        if export:
            features = {"indices":bins.tolist()} if trial.hashed else {"vocabulary":counts.vocabulary_}
            info.append({**features,"analyzer":analyzer,"ngram_range":list(ranges),"idf":weighting.idf_.tolist(),"weight":weight})
    return hstack(training,format="csr"), hstack(scoring,format="csr") if scoring else None, info


def augment_pairs(messages, texts, labels, weights):
    augmented = []
    for m,text,label,w in zip(messages,texts,labels,weights,strict=True):
        if label == 0 or m.tier not in {"GOLD","REVIEWED"} or len(text) > 400:
            continue
        variant = text.replace("‌"," ")
        if re.search(r"حراج|تخفیف|جشنواره|فروش ویژه|پیشنهاد ویژه|قرعه\s*کشی|ارسال رایگان",variant):
            variant = re.sub(r"\bURL\b|(?:^|\n)لغو\s*[:：]?\s*(?:11|NUMBER)?\s*$"," ",variant)
        variant = re.sub(r"\s+"," ",variant).strip()
        if len(variant.split()) >= 4 and variant != text:
            augmented.append((variant,label,w*.28))
    return augmented[:420]


def calibrated(scores, labels, mask, method):
    if method == "platt":
        model = LogisticRegression(C=1000.).fit(scores[mask,None],labels[mask])
        config = {"method":"platt","slope":float(model.coef_[0,0]),"offset":float(model.intercept_[0])}
    else:
        model = IsotonicRegression(out_of_bounds="clip").fit(scores[mask],labels[mask])
        config = {"method":"isotonic","score":model.X_thresholds_.tolist(),"probability":model.y_thresholds_.tolist()}
    return probability(scores,config),config


def probability(scores, config):
    if config.get("method","platt") == "isotonic":
        return np.interp(scores,config["score"],config["probability"])
    return 1/(1+np.exp(-np.clip(scores*config["slope"]+config["offset"],-60,60)))


def anchored_fit(matrix, labels, weights, baseline, strength):
    base_weights = np.asarray(baseline["weights"],dtype=float)
    base_intercept = baseline["intercept"]
    weight = np.asarray(weights,dtype=float)
    weight /= weight.sum()
    prior = matrix@base_weights+base_intercept
    adjustment_penalty = np.ones(len(base_weights)+1)/strength
    adjustment_penalty[-1] *= .2

    def objective(delta):
        raw = prior+matrix@delta[:-1]+delta[-1]
        logistic = 1/(1+np.exp(-np.clip(raw,-60,60)))
        error = weight*(logistic-labels)
        value = np.dot(weight,np.logaddexp(0,raw)-labels*raw)+.5*np.dot(adjustment_penalty,delta**2)
        gradient = np.r_[matrix.T@error,error.sum()]+adjustment_penalty*delta
        return value,gradient

    trained = minimize(objective,np.zeros(len(base_weights)+1),method="L-BFGS-B",jac=True,
                       options={"maxiter":120,"gtol":1e-8,"ftol":1e-13})
    if not trained.success or not np.isfinite(trained.x).all():
        raise RuntimeError("Anchor-constrained V2 training failed")
    return SimpleNamespace(coef_=np.asarray([base_weights+trained.x[:-1]]),
                           intercept_=np.asarray([base_intercept+trained.x[-1]]))


def fit(messages, guards, full_guards, baseline, out):
    y = np.array([m.label for m in messages])
    validation = np.array([m.split=="validation" for m in messages])
    cal = np.array([m.split=="calibration" for m in messages])
    quality = np.array([m.tier in {"GOLD","REVIEWED"} for m in messages])
    for mask in (cal,validation,validation & quality):
        if len(set(y[mask])) != 2:
            raise ValueError("Missing both classes in family-disjoint calibration or validation")
    base_c = baseline["c"]
    weighted = Trial("expanded_weighted",silver=.32,c=base_c)
    trials = [Trial("trusted_legacy_mask",normalizer="v2",c=base_c),Trial("trusted_revised_mask",c=base_c),
              dataclasses.replace(weighted,name="expanded_uniform",silver=1.),weighted,
              dataclasses.replace(weighted,name="augmented_lexical",augment=True),
              dataclasses.replace(weighted,name="rebalanced_combined_features",char=(3,5),features=22000,min_df=2,
                                  char_weight=.7,c=.5,class_weight=None,augment=True),
              dataclasses.replace(weighted,name="linear_tf_l1",char=(3,5),norm="l1",sublinear=False,c=8.),
              dataclasses.replace(weighted,name="hashed_same_features",hashed=True)]
    trials += [Trial(f"anchored_v2_{normalizer}_{strength}",.32,normalizer,class_weight=None,anchor_strength=strength)
               for normalizer in ("v2","v2-continuation") for strength in (.25,1.,4.)]
    texts = {"v2":[sanitize(m.original) for m in messages],"v2-continuation":[m.text for m in messages]}
    frozen_features = baseline_export(baseline)
    anchored_matrices = {}
    winner, scored = None, {}
    for trial in trials:
        train_mask = np.array([m.split=="train" and (m.tier in {"GOLD","REVIEWED"} or trial.silver>0) for m in messages])
        inputs = texts[trial.normalizer]
        train_text = [t for t,k in zip(inputs,train_mask,strict=True) if k]
        rows = [m for m,k in zip(messages,train_mask,strict=True) if k]
        train_labels = y[train_mask].tolist()
        weights = [1. if m.tier=="GOLD" else .85 if m.tier=="REVIEWED" else trial.silver for m in rows]
        augmented = augment_pairs(rows,train_text,train_labels,weights) if trial.augment else []
        for value,label,weight in augmented:
            train_text.append(value)
            train_labels.append(label)
            weights.append(weight)
        if trial.anchor_strength is None:
            train_matrix,scoring,blocks = block_design(inputs,train_text,trial)
            model = LogisticRegression(C=trial.c,class_weight=trial.class_weight,random_state=1909,max_iter=500)
            model.fit(train_matrix,train_labels,sample_weight=weights)
        else:
            if trial.normalizer not in anchored_matrices:
                anchored_matrices[trial.normalizer] = portable_matrix(frozen_features,inputs)
            scoring = anchored_matrices[trial.normalizer]
            blocks = frozen_features["parts"]
            model = anchored_fit(scoring[train_mask],np.asarray(train_labels),weights,baseline,trial.anchor_strength)
        raw = scoring@model.coef_[0]+model.intercept_[0]
        for method in ("platt","isotonic"):
            p,calibration = calibrated(raw,y,cal,method)
            level = max(threshold(p[validation],y[validation],guards[validation],MAX_FPR),
                        threshold(p[validation & quality],y[validation & quality],guards[validation & quality],MAX_FPR))
            validation_result = outcomes(y[validation],(p[validation]>=level)&~guards[validation])
            trusted_result = outcomes(y[validation & quality],(p[validation & quality]>=level)&~guards[validation & quality])
            name = trial.name+"/"+method
            width = sum(len(b["idf"]) for b in blocks)
            key = (trusted_result["tp"],validation_result["tp"],-validation_result["fp"],-width,method=="platt")
            scored[name] = {"training":dict(dataclasses.asdict(trial),rows=int(sum(train_mask)),augmented=len(augmented)),
                            "threshold":level,"validation":validation_result,"trusted_validation":trusted_result,"features":width}
            if winner is None or key>winner[0]:
                winner = (key, name, trial, model, blocks, p, calibration, level, raw)
        print(f"Completed {trial.name}",flush=True)
    _,name,trial,model,blocks,p,calibration,level,raw = winner
    config = {"format":"lite-v2-continuation-1","trial":name,"representation":"hashing" if trial.hashed else "vocabulary",
              "normalizer":trial.normalizer,"norm":trial.norm,"sublinear_tf":trial.sublinear,"hash_bins":2**17,
              "parts":blocks,"weights":model.coef_[0].tolist(),"intercept":float(model.intercept_[0]),
              "calibration":calibration,"spam_threshold":level,"ham_threshold":min(.2,level),"guard":"V58 dedicated"}
    portable = portable_evaluate(config,texts[trial.normalizer])
    if not np.allclose(portable[0],raw,atol=1e-10) or not np.allclose(portable[1],p,atol=1e-10):
        raise ValueError("Portable V2 continuation inference diverges from training")
    decisions = (p>=level)&~guards
    result = {"dedicated":report(messages,decisions,p,level,min(.2,level),SPLITS),
              "full":report(messages,(p>=level)&~full_guards,p,level,min(.2,level),SPLITS),
              "standalone":report(messages,p>=level,p,level,min(.2,level),SPLITS),
              "uncertain_stays_in_inbox":True,"budget":MAX_FPR}
    original_probability = probability(raw,baseline["calibration"])
    frozen_cutoff = baseline["recalibrated_cutoff"]
    result["candidate_at_frozen_probability_transform_and_cutoff"] = report(
        messages,(original_probability>=frozen_cutoff)&~guards,original_probability,frozen_cutoff,min(.2,frozen_cutoff),SPLITS)
    with gzip.open(out/"persiansms-lite-v2-continuation.json.gz","wt",encoding="utf-8") as file:
        json.dump(config,file,ensure_ascii=False,separators=(",",":"))
    fixtures = ["ثبت نام باز است", "سلام نیکا نمونه، خوبی؟", "نام بیمار: آزاده نمونه\nنسخه شما ثبت شد",
                "", "  \n ", "می‌رسیم یا می رسیم؟", "رزرو کن با ۳۵٪ تخفیف", "کد ورود۱۲۳۴۵۶ برای حساب شما",
                "کد تخفیف AZ2027 فقط تا امشب", "خرید اقساطی بدون پیش!", "نشانی محل سکونت: محل نمونه\nزمان مراجعه ثبت شد",
                "قیمت ٢٥٠٠٠ تومان\n همین حالا بخر!", "پرداخت شد، شناسه تراکنش: 123456",
                "password 3N54XYA", "salam, kharid kon!", "تخفیف امروز 😄", "كتابت رسيد كجا بودي؟", "آزمایش دراز "*248]
    normalized = [input_transform(trial.normalizer)(value) for value in fixtures]
    logits,probs = portable_evaluate(config,normalized)
    golden = [{"fixture":text,"normalized":value,"logit":float(logit),"probability":float(score),
               "classification":"spam" if score>=level else "ham" if score<min(.2,level) else "uncertain"}
              for text,value,logit,score in zip(fixtures,normalized,logits,probs,strict=True)]
    return config,scored,result,golden


class PortableScorer:
    def __init__(self, config):
        self.config = config
        self.hashed = config["representation"] == "hashing"
        self.blocks = [(count_block(part["analyzer"],part["ngram_range"],self.hashed,part.get("vocabulary")),
                        np.asarray(part["idf"]),part) for part in config["parts"]]
        self.weights = np.asarray(config["weights"],dtype=float)

    def matrix(self, normalized_texts):
        matrices = []
        for vectorizer,idf,part in self.blocks:
            counts = vectorizer.transform(normalized_texts).astype(float)
            if self.hashed:
                counts = counts[:,part["indices"]]
            if self.config["sublinear_tf"]:
                np.log(counts.data,out=counts.data)
                counts.data+=1
            weighted = normalize(counts.multiply(idf),norm=self.config["norm"])
            matrices.append(weighted*part["weight"])
        return hstack(matrices,format="csr")

    def score(self, normalized_texts):
        raw = self.matrix(normalized_texts)@self.weights+self.config["intercept"]
        scores = probability(raw,self.config["calibration"])
        if not np.isfinite(scores).all():
            raise RuntimeError("Invalid calibrated scores")
        return raw,scores


def portable_matrix(config, normalized_texts):
    return PortableScorer(config).matrix(normalized_texts)


def portable_evaluate(config, normalized_texts):
    return PortableScorer(config).score(normalized_texts)


def baseline_export(config):
    return {**config,"representation":"vocabulary","norm":"l2","sublinear_tf":True,"normalizer":"v2",
            "parts":[{**part,"weight":1.} for part in config["parts"]]}


def benchmark_history(baseline, paths, records, evidence, cutoff):
    corpus = [m.original for m in records]
    sample = random.Random(1909).sample(corpus,64)
    golden_probability = np.array([baseline.predict(sanitize(s))[0] for s in sample])

    def measure(path, frozen=False):
        rss = psutil.Process().memory_info().rss
        started = perf_counter()
        with gzip.open(path,"rt",encoding="utf-8") as file:
            config = json.load(file)
        if frozen:
            config = baseline_export(config)
        scorer = PortableScorer(config)
        load_ms = (perf_counter()-started)*1000
        load_rss = psutil.Process().memory_info().rss-rss
        preprocessing = input_transform(config["normalizer"])
        samples = [preprocessing(s) for s in sample]
        if frozen and not np.allclose(scorer.score(samples)[1],golden_probability,atol=1e-10):
            raise ValueError("Benchmark inference does not match frozen V2 portable inference")
        start = perf_counter()
        normalized = [preprocessing(body) for body in corpus]
        normalization_seconds = perf_counter()-start
        inference = benchmark(scorer.score,samples,normalized)
        total = normalization_seconds+inference["corpus_ms"]/1000
        return {"preprocessing_seconds_full":normalization_seconds,
                "full_preprocessing_and_inference_seconds":total,"full_history_messages_per_second":len(corpus)/total,
                "model_bytes":path.stat().st_size,"load_and_scorer_init_ms":load_ms,"load_rss_delta_bytes":load_rss,
                "preprocessing_latency":benchmark(lambda vals:[preprocessing(s) for s in vals],sample),
                "inference_latency":inference}
    return {"desktop_only":True,"incoming_rows":len(corpus),"baseline_cutoff":cutoff,
            "baseline":measure(paths[0],True),"candidate":measure(paths[1]),"host_memory_bytes":psutil.virtual_memory().total,
            "reused_same_snapshot_guard_replay":True,"dedicated_seconds":sum(x[4] for x in evidence.values())/1e9,
            "full_seconds":sum(x[5] for x in evidence.values())/1e9,
            "known_guard_errors":sum(x[7] for x in evidence.values()),"inference_errors":0}
