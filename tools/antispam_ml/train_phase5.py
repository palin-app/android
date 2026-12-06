import dataclasses
import gzip
import json

import numpy as np
from sklearn.linear_model import LogisticRegression

from dataset import sanitize
from evaluation import outcomes, report, threshold
from phase5_data import CONTENT_REVIEW, SPLITS
from train_lite_v2_continuation import (MAX_FPR, PortableScorer, Trial, anchored_fit, baseline_export,
                                       block_design, calibrated, input_transform, probability)


def at_cutoff(messages, labels, scores, guard, cutoff):
    result = report(messages, (scores>=cutoff)&~guard, scores, cutoff, min(.2,cutoff), SPLITS)
    result.pop("test_categories",None)
    return result


def training_profile(messages, use_content, content_weight, silver_weight, trusted_weights=True):
    weights = {"GOLD":1.,"REVIEWED":.9 if trusted_weights else 1.,
               CONTENT_REVIEW:content_weight if use_content else 0.,"SILVER":silver_weight}
    return np.array([weights[m.tier] if m.split=="train" else 0. for m in messages])


def fit_phase5(messages, guard, baseline, out, baseline_cutoff):
    labels = np.array([m.label for m in messages])
    cal = np.array([m.split=="calibration" for m in messages])
    val = np.array([m.split=="validation" for m in messages])
    if any(len(set(labels[mask])) != 2 for mask in (cal,val)):
        raise ValueError("Calibration and validation each require both label classes")
    original = [sanitize(m.original) for m in messages]
    improved = [m.text for m in messages]
    baseline_scorer = PortableScorer(baseline_export(baseline))
    base_matrix = baseline_scorer.matrix(original)
    base_logits = base_matrix@np.asarray(baseline["weights"])+baseline["intercept"]
    base_scores = probability(base_logits,baseline["calibration"])
    profiles = {"previous_only":training_profile(messages,False,0.,0.),
                "uniform":training_profile(messages,True,1.,0.,False),
                "weighted":training_profile(messages,True,.65,0.),
                "weighted_with_silver":training_profile(messages,True,.65,.16)}
    base = Trial("default_combined",features=None,word=(1,2),char=(2,5),min_df=2,
                 normalizer="v2",c=baseline["c"])
    designs = {}
    best = None
    all_trials = {}

    def evaluate(name,blocks,logits,model,trial,training_counts):
        nonlocal best
        for method in ("platt","isotonic"):
            scores, transform = calibrated(logits,labels,cal,method)
            cutoff = threshold(scores[val],labels[val],guard[val],MAX_FPR)
            predicted = (scores[val]>=cutoff)&~guard[val]
            row = outcomes(labels[val],predicted)
            variant = f"{name}/{method}"
            width = sum(len(part["idf"]) for part in blocks)
            key = (row["tp"],-row["fp"],method=="platt",-width)
            all_trials[variant] = {"validation":row,"threshold":cutoff,"features":width,"training_counts":training_counts,
                                   "features_config":dataclasses.asdict(trial)}
            if best is None or key>best[0]:
                best = (key,variant,blocks,logits,model,trial,scores,transform,cutoff,training_counts)

    def fit_recipe(name,profile,trial):
        weights = profiles[profile]
        mask = weights>0
        mode = original if trial.normalizer=="v2" else improved
        key = (mask.tobytes(),trial.normalizer,trial.word,trial.char,trial.min_df,trial.norm,trial.sublinear,trial.char_weight)
        if key not in designs:
            designs.clear()
            designs[key] = block_design(mode,[t for t,keep in zip(mode,mask,strict=True) if keep],trial)
        train, scoring, blocks = designs[key]
        model = LogisticRegression(C=trial.c,class_weight=trial.class_weight,random_state=5019,max_iter=800,
                                   solver="liblinear")
        model.fit(train,labels[mask],sample_weight=weights[mask])
        training_counts = counts_for(messages,mask)
        evaluate(name,blocks,model.decision_function(scoring),model,trial,training_counts)

    for profile in profiles:
        fit_recipe(profile,profile,base)
    for recipe in (
            dataclasses.replace(base,name="stronger_regularization",c=.5),
            dataclasses.replace(base,name="weaker_regularization",c=12.),
            dataclasses.replace(base,name="word_trigrams",word=(1,3)),
            dataclasses.replace(base,name="character_context",char=(3,6),char_weight=.8),
            dataclasses.replace(base,name="linear_tf",sublinear=False),
            dataclasses.replace(base,name="revised_preprocessing",normalizer="v2-continuation"),
            dataclasses.replace(base,name="unbalanced_loss",class_weight=None),
    ):
        fit_recipe(recipe.name,"weighted",recipe)

    weights = profiles["weighted"]
    mask = weights>0
    for strength in (2.,12.,48.):
        trial = dataclasses.replace(base,name=f"continued_v2_{strength:g}",anchor_strength=strength)
        model = anchored_fit(base_matrix[mask],labels[mask],weights[mask],baseline,strength)
        logits = base_matrix@model.coef_[0]+model.intercept_[0]
        evaluate(trial.name,baseline_export(baseline)["parts"],logits,model,trial,counts_for(messages,mask))

    _,name,blocks,raw,model,trial,scores,calibration,cutoff,counts = best
    config = {"format":"lite-v2-continuation-1","trial":name,"representation":"vocabulary","normalizer":trial.normalizer,
              "norm":trial.norm,"sublinear_tf":trial.sublinear,"parts":blocks,"weights":model.coef_[0].tolist(),
              "intercept":float(model.intercept_[0]),"calibration":calibration,"spam_threshold":cutoff,
              "ham_threshold":min(.2,cutoff),"guard":"V58 dedicated"}
    path = out/"persiansms-lite-v2-phase5.json.gz"
    with gzip.open(path,"wt",encoding="utf-8") as file:
        json.dump(config,file,ensure_ascii=False,separators=(",",":"))
    with gzip.open(path,"rt",encoding="utf-8") as file:
        portable = PortableScorer(json.load(file))
    measured = portable.score(original if trial.normalizer=="v2" else improved)
    if not np.allclose(measured[0],raw,atol=1e-10) or not np.allclose(measured[1],scores,atol=1e-10):
        raise ValueError("Serialized classifier changed model outputs")
    retuned = threshold(base_scores[val],labels[val],guard[val],MAX_FPR)
    controls = {"original_recalibrated":baseline_cutoff,"user_requested_cutoff":.8650976763951811,
                "baseline_equal_validation_budget":retuned}
    reports = {key:at_cutoff(messages,labels,base_scores,guard,value) for key,value in controls.items()}
    reports["candidate"] = at_cutoff(messages,labels,scores,guard,cutoff)
    reports["candidate_without_guards"] = at_cutoff(messages,labels,scores,np.zeros(len(messages),bool),cutoff)
    fixtures = ["", "ثبت نام باز است", "سفارش نمونه ثبت شد. کد پیگیری ۱۲۳۴۵۶", "همین امشب تخفیف ویژه",
                "سلام باربد نمونه، خوبی؟", "كالا ارسال شد\nشناسه سفارش: ۸۷۶۵۴۳۲", "قسط شما در تاریخ ۱۴۰۵/۰۸/۲۰ پرداخت شد",
                "با خرید اول ۵۰٪ تخفیف بگیر", "کد ورود: ۵۵۷۷۲۱. محرمانه", "کد تخفیف EX9283 برای خرید اشتراک",
                "plz kharid kon!", "می‌رسیم یا می رسیم؟", "https://example.invalid/x?id=8965", "متن ساختگی برای آزمون طول "*200]
    normalized = [input_transform(trial.normalizer)(s) for s in fixtures]
    logits, probabilities = portable.score(normalized)
    golden = [{"fixture":text,"normalized":clean,"logit":float(logit),"probability":float(p),
               "classification":"spam" if p>=cutoff else "ham" if p<config["ham_threshold"] else "uncertain"}
              for text,clean,logit,p in zip(fixtures,normalized,logits,probabilities,strict=True)]
    return config,path,counts,reports,all_trials,controls,golden,scores,base_scores


def counts_for(messages,mask):
    chosen = [m for m,use in zip(messages,mask,strict=True) if use]
    return {tier:{"ham":sum(m.tier==tier and m.label==0 for m in chosen),"spam":sum(m.tier==tier and m.label==1 for m in chosen)}
            for tier in sorted({m.tier for m in chosen})}
