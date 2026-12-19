"""Verify the published answers and strict counts with the Python standard library."""
import argparse
import json
from pathlib import Path

from examples import ABSTAIN, HERE, cases, grade


def refusal_counts(rows):
    refused = [r for r in rows if r["output"].rstrip("。.!！?？") == ABSTAIN]
    hits = sum(r["expected"] == ABSTAIN for r in refused)
    return dict(refusal=hits, over_refusal=len(refused)-hits)


def check(report, mode):
    if report["mode"] != mode or report["trainable"] <= 0:
        raise ValueError("Invalid experiment metadata")
    best = min(report["history"], key=lambda r: (
        -r["dev"]["exact"] - r["dev"]["refusal"], r["dev_loss"]))
    if best["epoch"] != report["selected"]:
        raise ValueError("Unexpected epoch selection")
    for variant in ("baseline", "adapted"):
        rows = report[variant]["predictions"]
        for row, example in zip(rows, cases()["test"], strict=True):
            if any(row[k] != value for k, value in example.items()):
                raise ValueError("Prediction does not match the held-out dataset")
        counts = grade(rows)
        if report[variant]["counts"] != counts:
            raise ValueError("Stale scores")
        print(mode, variant, counts, "ignore terminal punctuation", refusal_counts(rows))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("directory", nargs="?", type=Path, default=HERE.parents[1] / "docs/learning/14")
    args = parser.parse_args()
    for name in ("lora", "qlora"):
        check(json.loads((args.directory / f"{name}.json").read_text(encoding="utf8")), name)
