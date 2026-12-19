"""Compare two phase 13 runs, including per-question outcomes and hardware timing."""
import argparse
import json
from pathlib import Path


def audit(first, second):
    for key in ("seed", "candidate", "dev_choice"):
        if first[key] != second[key]:
            raise ValueError(f"Different {key}")
    if first["variants"].keys() != second["variants"].keys():
        raise ValueError("Different experiment sets")
    for name, cfg in first["variants"].items():
        other = second["variants"][name]
        if any(cfg[k] != other[k] for k in cfg if k != "history"):
            raise ValueError(f"Training settings or selected epoch changed: {name}")
        for a, b in zip(cfg["history"], other["history"], strict=True):
            if any(a[k] != b[k] for k in ("epoch", "lr", "dev_mrr3")):
                raise ValueError(f"Different validation trajectory: {name}")
    count = 0
    max_delta = 0
    for name in ("base", first["candidate"]):
        if first[name]["threshold"] != second[name]["threshold"]:
            raise ValueError(f"Changed cutoff: {name}")
        for corpus in ("calibration", "holdout", "test"):
            left, right = first[name][corpus], second[name][corpus]
            if any(left[k] != right[k] for k in ("raw", "fixed", "calibrated")):
                raise ValueError(f"Different metrics: {name} {corpus}")
            for a, b in zip(left["details"], right["details"], strict=True):
                if any(a[k] != b[k] for k in ("question", "gold", "top3", "kept")):
                    raise ValueError(f"Different ranking: {name} {a['question']}")
                max_delta = max(max_delta, abs(a["best"] - b["best"]))
                count += 1
    return dict(checked=count, max_top_score_delta=round(max_delta, 6),
                time_ratio=round(first["fit_seconds"] / second["fit_seconds"], 2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("first", type=Path)
    parser.add_argument("second", type=Path)
    args = parser.parse_args()
    print(audit(json.loads(args.first.read_text(encoding="utf8")),
                json.loads(args.second.read_text(encoding="utf8"))))
