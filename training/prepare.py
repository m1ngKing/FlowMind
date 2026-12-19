"""Run with FlowMind's application Python. Only read public fixtures."""
import csv
import hashlib
import json
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
sys.path.insert(0, str(ROOT / "ai"))
from knowledge import embed, parse


def main():
    hand = (ROOT / "web/src/售后服务手册（演示）.md").read_bytes()
    docs = [row["body"] for row in parse("md", hand)]
    if len(docs) != 8 or any(f"## {i:02d} " not in d for i, d in enumerate(docs, 1)):
        raise ValueError("Check handbook labels before continuing")
    transfer = HERE / "transfer.tsv"
    with transfer.open(encoding="utf8") as stream:
        extra = [row["passage"] for row in csv.DictReader(stream, delimiter="\t")]
    out = ROOT / ".local" / "documents12.json"
    out.parent.mkdir(exist_ok=True)
    out.write_text(json.dumps(dict(handbook=embed(docs), transfer=embed(extra),
                                   source=hashlib.sha256(hand + transfer.read_bytes()).hexdigest())),
                   encoding="utf8")
    print(out)
    corpora = {}
    for name in ("calibration", "holdout"):
        path = HERE / f"{name}.tsv"
        with path.open(encoding="utf8") as stream:
            passages = [row["passage"] for row in csv.DictReader(stream, delimiter="\t")]
        corpora[name] = dict(source=hashlib.sha256(path.read_bytes()).hexdigest(),
                             vectors=embed(passages))
    out = out.with_name("documents13.json")
    out.write_text(json.dumps(corpora), encoding="utf8")
    print(out)


if __name__ == "__main__":
    main()
