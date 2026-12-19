"""Run from any directory: python ai/benchmark_retrieval.py [--output report.json]."""
import argparse
import csv
import json
from math import log2
from pathlib import Path
from statistics import mean
from time import perf_counter

from knowledge import Search, embed, parse, query
from retrieval import cross_encode, load_ranker, rank

HERE = Path(__file__).resolve().parent


def metrics(gold, ranked, k=3):
    hits = [pos for pos, idx in enumerate(ranked[:k], 1) if idx in gold]
    ideal = sum(1/log2(i+1) for i in range(1, min(k, len(gold))+1))
    return {"recall": len(hits)/len(gold), "mrr": 1/hits[0] if hits else 0,
            "ndcg": sum(1/log2(i+1) for i in hits)/ideal}


def run(pairwise=True):
    docs = [part["body"] for part in parse("md", (HERE.parent/"web/src/售后服务手册（演示）.md").read_bytes())]
    assert len(docs) == 8 and all(f"## {i:02d} " in doc for i, doc in enumerate(docs, 1))
    with (HERE/"eval/after_sales.tsv").open(encoding="utf8") as f:
        cases = list(csv.DictReader(f, delimiter="\t"))
    vectors = embed(docs)
    if pairwise:
        load_ranker()
        cross_encode("预热", docs[:2])
    query(Search(text="预热"))
    results, timing = [], []
    for case in cases:
        text = case["question"]
        gold = [] if case["relevant"] == "-" else list(map(int, case["relevant"].split(",")))
        start = perf_counter()
        q = query(Search(text=text))
        cosine = [sum(x*y for x, y in zip(q, v, strict=True)) for v in vectors]
        encoded = perf_counter()
        extra = []
        def score(question, passages):
            extra.append(perf_counter())
            return cross_encode(question, passages)
        data = rank(text, docs, cosine, score if pairwise else None)
        end = perf_counter()
        split = extra[0] if extra else end
        timing.append([(encoded-start)*1000, (split-encoded)*1000, (end-split)*1000])
        if pairwise:
            # Ablate sparse retrieval and fusion while keeping the candidate budget and cutoff.
            dense = sorted(range(len(docs)), key=lambda i: -cosine[i])[:5]
            scores = cross_encode(text, [docs[i] for i in dense])
            accepted = [i for value,i in sorted(zip(scores,dense), key=lambda x: -x[0]) if value >= 0]
            data["rankings"]["dense_cascade"] = data["rankings"]["baseline"] or accepted[:3]
        results.append(dict(question=text, gold=gold,
                            rankings={name:[i+1 for i in ids] for name,ids in data["rankings"].items()}))
    summary = {}
    for name in results[0]["rankings"]:
        pos = [metrics(row["gold"], row["rankings"][name]) for row in results if row["gold"]]
        neg = [not row["rankings"][name] for row in results if not row["gold"]]
        summary[name] = {key:round(mean(r[key] for r in pos), 4) for key in pos[0]}
        summary[name].update(rejected=sum(neg), negatives=len(neg), positives=len(pos))
    ms = {label:round(mean(v), 2) for label,v in zip(["dense","bm25_rrf","rerank"],zip(*timing))}
    return dict(summary=summary, mean_ms=ms, details=results)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--no-rerank", action="store_true")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    report = run(not args.no_rerank)
    if args.output:
        args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2)+"\n", encoding="utf8")
    print(report["summary"], report["mean_ms"])
