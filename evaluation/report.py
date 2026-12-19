"""Offline RAG regression. Reconstruct only the named public fixtures from stage 15."""
import argparse
import asyncio
import csv
import json
import math
from pathlib import Path
import re
from statistics import mean

ROOT = Path(__file__).resolve().parents[1]
MODES = ["base", "lora", "nf4", "qlora"]
NUMBERS = re.compile(r"[0-9]+(?:\.[0-9]+)?(?:个工作日|天|小时|元|本|年|分钟|%)?")


def restore(source):
    with (ROOT / "training/sft/cases.tsv").open(encoding="utf8") as stream:
        cases = [r for r in csv.DictReader(stream, delimiter="\t") if r["split"] == "test"]
    docs = {f"policy-{i}.txt": r["first"] + r["second"] for i, r in enumerate(cases, 1)}
    labels = {r[name]: r[("first","second")[int(r["gold"])-1]] if name=="answerable" else None
              for r in cases for name in ("answerable","missing")}
    rows = json.loads(source.read_text(encoding="utf8"))["details"]
    if len(rows)!=len(labels) or {r["text"]:r["expected"] for r in rows} != labels:
        raise ValueError("Expected the complete public stage 15 question set")
    for row in rows:
        contexts = [docs[name] for name in row["documents"]]
        if [p["mode"] for p in row["predictions"]] != (MODES if contexts else []):
            raise ValueError("Missing or reordered predictions")
        for p in row["predictions"]:
            if p["status"] not in ("quoted", "refused", "unverified"):
                raise ValueError("Unknown prediction status")
            if p["status"]=="quoted" and (not p["citation"] or p["citation"]<1 or
                    p["output"] not in contexts[p["citation"]-1]):
                raise ValueError("Citation differs from original material")
        row["contexts"] = contexts
    return rows


def flags(output, contexts, gold, faith):
    issues = []
    missing = sorted(set(NUMBERS.findall(output)) - set(NUMBERS.findall("\n".join(contexts))))
    if missing:
        issues.append("原文未见数字 " + "、".join(missing))
    if gold is None:
        issues.append("无答案题仍作答")
    if faith is not None and faith < 1:
        issues.append("裁判判定存在无依据陈述")
    return issues


def stat(values):
    valid = [x for x in values if x is not None]
    return dict(value=round(mean(valid), 4) if valid else None, n=len(valid))


def summarize(rows):
    positives = [r for r in rows if r["expected"]]
    summary = dict(questions=len(rows), retrieved=sum(bool(r["contexts"]) for r in rows),
                   precision=stat([r["precision"] for r in positives]),
                   recall=stat([r["recall"] for r in positives]), modes={})
    for mode in MODES:
        predictions = [p for r in rows for p in r["predictions"] if p["mode"]==mode]
        summary["modes"][mode] = dict(
            faith=stat([p["faith"] for p in predictions]),
            relevance=stat([p["relevance"] for p in predictions]),
            risks=sum(bool(p["flags"]) for p in predictions),
            passed_risks=sum(bool(p["flags"]) and p["status"]=="quoted" for p in predictions),
            refused=sum(p["status"]=="refused" for p in predictions),
            exact=sum(p["status"]=="quoted" and r["expected"]==p["output"]
                      for r in positives for p in r["predictions"] if p["mode"]==mode))
    return summary


async def run(source, out):
    from local_judge import setup
    import ragas
    rows = restore(source)
    judge, faith, relevance, precision, recall = setup()

    async def metric(scorer, **kwargs):
        judge.trace.clear()
        value = float((await scorer.ascore(**kwargs)).value)
        if not math.isfinite(value):
            raise ValueError(f"Undefined {scorer.name} for {kwargs['user_input']}")
        return round(value, 5), list(judge.trace)

    for i, row in enumerate(rows, 1):
        q, contexts, gold = row["text"], row["contexts"], row["expected"]
        row.update(precision=None, recall=None)
        if gold and contexts:
            inputs = dict(user_input=q, reference=gold, retrieved_contexts=contexts)
            row["precision"], row["precisionTrace"] = await metric(precision, **inputs)
            row["recall"], row["recallTrace"] = await metric(recall, **inputs)
        elif gold:
            # System-level convention. Ragas disallows empty contexts.
            row["precision"] = row["recall"] = 0
        for p in row["predictions"]:
            p.update(faith=None, relevance=None, flags=[])
            if p["status"]=="refused":
                continue
            answer = p["output"]
            if not answer.strip():
                p["flags"] = ["空输出"]
                continue
            p["faith"], p["faithTrace"] = await metric(
                faith, user_input=q, response=answer, retrieved_contexts=contexts)
            p["relevance"], p["relevanceTrace"] = await metric(relevance, user_input=q, response=answer)
            p["flags"] = flags(answer, contexts, gold, p["faith"])
        print(i, q, [p["faith"] for p in row["predictions"]], flush=True)
    summary = summarize(rows)
    report = dict(ragas=ragas.__version__, judge="Qwen2.5-1.5B-Instruct Q4_K_M",
                  summary=summary, details=rows)
    out.parent.mkdir(exist_ok=True, parents=True)
    out.write_text(json.dumps(report, ensure_ascii=False, indent=2, allow_nan=False)+"\n", encoding="utf8")
    print(summary)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", type=Path, default=ROOT/"docs/learning/15-results.json")
    parser.add_argument("--out", type=Path, default=ROOT/".local/score16.json")
    args = parser.parse_args()
    asyncio.run(run(args.input, args.out))
