import csv
import math
from xml.sax.saxutils import escape

import numpy as np
from sklearn.metrics import average_precision_score, brier_score_loss, roc_auc_score

from evaluation import outcomes

FPR_BUDGETS = (.001, .005, .01, .02, .05)
QUANTILES = (0., .05, .25, .50, .75, .90, .95, .99, 1.)


def operating_curve(labels, scores, guarded):
    eligible = np.flatnonzero(~guarded)
    order = eligible[np.argsort(-scores[eligible], kind="stable")]
    positives, negatives = int(sum(labels == 1)), int(sum(labels == 0))
    if not positives or not negatives:
        raise ValueError("A diagnostic cohort needs both classes")
    rows = [{"threshold":None,"tp":0,"fp":0,"recall":0.,"fpr":0.,"precision":1.}]
    if not len(order):
        return rows
    y = labels[order]
    tp, fp = np.cumsum(y == 1), np.cumsum(y == 0)
    boundaries = np.flatnonzero(np.r_[scores[order][:-1] != scores[order][1:], True])
    for i in boundaries:
        a,b = int(tp[i]),int(fp[i])
        rows.append({"threshold":float(scores[order[i]]),"tp":a,"fp":b,"recall":a/positives,
                     "fpr":b/negatives,"precision":a/(a+b)})
    return rows


def diagnostic_summary(labels, raw, calibrated, guard, cutoff):
    curves = {"raw_unguarded":operating_curve(labels,raw,np.zeros(len(labels),bool)),
              "calibrated_unguarded":operating_curve(labels,calibrated,np.zeros(len(labels),bool)),
              "calibrated_guarded":operating_curve(labels,calibrated,guard)}
    points = {}
    negatives = int(sum(labels==0))
    for name,rows in curves.items():
        points[name] = []
        for budget in FPR_BUDGETS:
            allowed = math.floor(budget*negatives)
            point = max((r for r in rows if r["fp"]<=allowed),key=lambda r:(r["tp"],-r["fp"]))
            points[name].append({"budget":budget,"allowed_fp":allowed,**point})
    quantiles = {}
    for name,values in (("raw",raw),("calibrated",calibrated)):
        quantiles[name] = {label:{str(q):float(p) for q,p in zip(QUANTILES,np.quantile(values[labels==number],QUANTILES),strict=True)}
                           for number,label in ((0,"ham"),(1,"spam"))}
    return {"counts":{"spam":int(sum(labels==1)),"ham":negatives},"score_quantiles":quantiles,
            "raw_roc_auc":float(roc_auc_score(labels,raw)),"raw_average_precision":float(average_precision_score(labels,raw)),
            "calibrated_brier":float(brier_score_loss(labels,calibrated)),"fixed_cutoff":cutoff,
            "fixed_cutoff_metrics":outcomes(labels,(calibrated>=cutoff)&~guard),"fpr_analysis_only":points},curves


def export_curves(out, cohorts):
    with (out/"precision-recall.csv").open("w",encoding="utf-8",newline="") as file:
        columns = ("cohort","model","curve","threshold","tp","fp","recall","fpr","precision")
        writer = csv.DictWriter(file,fieldnames=columns)
        writer.writeheader()
        for cohort,models in cohorts.items():
            for model,variants in models.items():
                for curve,rows in variants.items():
                    writer.writerows({"cohort":cohort,"model":model,"curve":curve,**row} for row in rows)

    width,height,left,top,plot_width,plot_height = 820,420,70,42,704,308
    elements = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}">',
                '<rect width="100%" height="100%" fill="white"/>',
                '<g font-family="sans-serif" font-size="13" fill="#182435">',
                '<text x="70" y="23" font-size="17" font-weight="bold">Validation precision-recall with V58 guards</text>']
    for tick in range(0,101,20):
        x,y = left+plot_width*tick/100,top+plot_height*(100-tick)/100
        elements += [f'<path d="M {x} {top} v {plot_height} M {left} {y} h {plot_width}" stroke="#dde3e9"/>',
                     f'<text x="{x}" y="370" text-anchor="middle">{tick}%</text>',
                     f'<text x="59" y="{y+4}" text-anchor="end">{tick}%</text>']
    elements += ['<text x="420" y="399" text-anchor="middle">Recall</text>',
                 '<text x="20" y="200" text-anchor="middle" transform="rotate(-90 20 200)">Precision</text>']
    for index,(name,model) in enumerate(cohorts["validation"].items()):
        color = ("#006b80","#a72f52")[index]
        coords = " ".join(f"{left+plot_width*r['recall']:.2f},{top+plot_height*(1-r['precision']):.2f}"
                          for r in model["calibrated_guarded"])
        elements.append(f'<polyline points="{coords}" fill="none" stroke="{color}" stroke-width="2.5"/>')
        y = 313+index*18
        elements.append(f'<path d="M 590 {y} h 24" stroke="{color}" stroke-width="2.5"/>')
        elements.append(f'<text x="622" y="{y+4}">{escape(name)}</text>')
    elements += ['</g>','</svg>']
    (out/"precision-recall.svg").write_text("\n".join(elements)+"\n",encoding="utf-8")
