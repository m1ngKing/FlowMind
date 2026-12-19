"""Paired evidence extraction and abstention fixtures for assistant-only SFT."""
import csv
from pathlib import Path

HERE = Path(__file__).resolve().parent
LOCAL = HERE.parents[1] / ".local"
ABSTAIN = "依据不足"
SYSTEM = "只根据材料回答。能回答就逐字复制最直接回答问题的一个完整原句，保留句号。材料没有答案时只输出“依据不足”。不要解释。"


def cases(path=HERE / "cases.tsv"):
    splits = {key: [] for key in ("train", "dev", "test")}
    evidence, questions = set(), set()
    with path.open(encoding="utf8") as stream:
        for row in csv.DictReader(stream, delimiter="\t"):
            pair = (row["first"], row["second"])
            if row["gold"] not in ("1", "2") or len(set(pair)) != 2 or evidence.intersection(pair):
                raise ValueError("Invalid or duplicated evidence")
            evidence.update(pair)
            for key in ("answerable", "missing"):
                q = row[key].strip()
                if not q or q in questions or any(not s.endswith("。") for s in pair):
                    raise ValueError("Check question and evidence")
                questions.add(q)
                answer = pair[int(row["gold"])-1] if key == "answerable" else ABSTAIN
                splits[row["split"]].append(dict(question=q, evidence="".join(pair), expected=answer))
    return splits


def prompt(tok, row):
    messages = [{"role": "system", "content": SYSTEM},
                {"role": "user", "content": f"材料：{row['evidence']}\n问题：{row['question']}"}]
    return tok.apply_chat_template(messages, tokenize=True, add_generation_prompt=True)


def tokens(tok, row):
    prefix = prompt(tok, row)
    target = tok.encode(row["expected"], add_special_tokens=False) + [tok.eos_token_id]
    if len(prefix) + len(target) > 192 or len(target) > 48:
        raise ValueError("Example exceeds the experiment budget")
    return prefix + target, [-100] * len(prefix) + target


def grade(predictions):
    pos = [r for r in predictions if r["expected"] != ABSTAIN]
    neg = [r for r in predictions if r["expected"] == ABSTAIN]
    if not pos or not neg:
        raise ValueError("Both question types are required")
    return dict(answerable=len(pos), exact=sum(r["output"] == r["expected"] for r in pos),
                over_refusal=sum(r["output"] == ABSTAIN for r in pos),
                missing=len(neg), refusal=sum(r["output"] == ABSTAIN for r in neg))
