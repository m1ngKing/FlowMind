"""Offline query-side fine tuning. Train only on public synthetic fixtures."""
import argparse
import csv
import hashlib
import json
import math
from pathlib import Path
import re

import torch
import torch.nn.functional as F
from safetensors.torch import load_file, save_file
from tokenizers import Tokenizer
from transformers import BertModel

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
LOCAL = ROOT / ".local"
PREFIX = "为这个句子生成表示以用于检索相关文章："
TEMP = 0.05
VOCAB_SHA256 = "48cea5d44424912a6fd1ea647bf4fe50b55ab8b1e5879c3275f80e339e8fae26"
HASHES = {
    "model.safetensors": "354763b9b1357bc9c44f62c6be2276321081ed2567773608c0d0785b61d5a026",
    "tokenizer.json": VOCAB_SHA256,
    "config.json": "3853a7979202c348751b753e36f579c41d8da7d36af617d3d907e1fc9b441f2a",
}


def read(path):
    with path.open(encoding="utf8") as stream:
        return list(csv.DictReader(stream, delimiter="\t"))


def dataset():
    vectors = json.loads((LOCAL / "documents12.json").read_text(encoding="utf8"))
    hand = (ROOT / "web/src/售后服务手册（演示）.md").read_bytes()
    transfer = HERE / "transfer.tsv"
    if vectors["source"] != hashlib.sha256(hand + transfer.read_bytes()).hexdigest():
        raise ValueError("Stale vectors. Run prepare.py again")
    docs = {k: torch.tensor(vectors[k]) for k in ("handbook", "transfer")}
    for matrix in docs.values():
        if matrix.shape != (8, 512) or not torch.allclose(matrix.norm(dim=1), torch.ones(8), atol=1e-5):
            raise ValueError("Expected eight unit vectors")
    splits = {k: [] for k in ("train", "dev", "test", "transfer")}
    for r in read(HERE / "questions.tsv"):
        if r["split"] not in ("train", "dev"):
            raise ValueError("Invalid training split")
        splits[r["split"]].append((r["question"], [int(r["part"])]))
    for r in read(ROOT / "ai/eval/after_sales.tsv"):
        gold = [] if r["relevant"] == "-" else [int(i) for i in r["relevant"].split(",")]
        splits["test"].append((r["question"], gold))
    for i, r in enumerate(read(transfer), 1):
        splits["transfer"].extend((r[key], [i]) for key in ("first", "second"))
    seen = set()
    for rows in splits.values():
        for q, gold in rows:
            key = re.sub(r"\W", "", q.casefold())
            if not key or key in seen or not set(gold) <= set(range(1, 9)):
                raise ValueError(f"Duplicate question or invalid label: {q}")
            seen.add(key)
    return docs, splits


def encoder():
    path = LOCAL / "bge12"
    for name, digest in HASHES.items():
        if hashlib.sha256((path / name).read_bytes()).hexdigest() != digest:
            raise ValueError(f"Unexpected base file: {name}")
    model = BertModel.from_pretrained(path, local_files_only=True, attn_implementation="eager")
    # Disable dropout for stable small-data comparisons. eval() still permits gradients.
    model.eval().requires_grad_(False)
    model.encoder.layer[-1].requires_grad_(True)
    tokenizer = Tokenizer.from_file(str(path / "tokenizer.json"))
    tokenizer.enable_padding()
    tokenizer.enable_truncation(max_length=512)
    return model, tokenizer


def encode(model, tokenizer, texts):
    batch = tokenizer.encode_batch([PREFIX + q for q in texts])
    device = next(model.parameters()).device
    ids = torch.tensor([item.ids for item in batch], device=device)
    mask = torch.tensor([item.attention_mask for item in batch], device=device)
    cls = model(input_ids=ids, attention_mask=mask).last_hidden_state[:, 0]
    return F.normalize(cls, dim=1)


def candidates(scores, labels):
    # Positive in column zero, followed by the three most similar other passages.
    wrong = scores.scatter(1, labels[:, None], -torch.inf)
    return torch.cat([labels[:, None], wrong.topk(3).indices], dim=1)


def contrast(scores, choices):
    logits = scores.gather(1, choices) / TEMP
    return F.cross_entropy(logits, torch.zeros(len(logits), dtype=torch.long, device=logits.device))


def metrics(scores, rows, cutoff=-math.inf):
    recalls, reciprocal, ndcg, rejected, rankings = [], [], [], 0, []
    for score, (_, gold) in zip(scores, rows, strict=True):
        top = [i+1 for i in score.argsort(descending=True).tolist()[:3] if score[i] >= cutoff]
        rankings.append(top)
        if not gold:
            rejected += int(not top)
            continue
        hits = [i for i, idx in enumerate(top, 1) if idx in gold]
        recalls.append(len(hits)/len(gold))
        reciprocal.append(1/hits[0] if hits else 0)
        ideal = sum(1/math.log2(i+1) for i in range(1, min(len(gold), 3)+1))
        ndcg.append(sum(1/math.log2(i+1) for i in hits)/ideal)
    def mean(values):
        return round(sum(values)/len(values), 5) if values else None
    return dict(recall3=mean(recalls), mrr3=mean(reciprocal), ndcg3=mean(ndcg),
                positives=len(recalls), negatives=len(rows)-len(recalls), rejected=rejected), rankings


@torch.no_grad()
def score(model, tok, rows, docs):
    return encode(model, tok, [q for q, _ in rows]) @ docs.T


def run(out):
    torch.manual_seed(42)
    torch.set_num_threads(4)
    torch.use_deterministic_algorithms(True)
    out.mkdir(parents=True, exist_ok=True)
    checkpoint = out / "best-tuned.safetensors"
    vectors, splits = dataset()
    docs = vectors["handbook"]
    train, dev = splits["train"], splits["dev"]
    model, tok = encoder()
    block = model.encoder.layer[-1]
    original = {k: v.clone().detach() for k, v in block.state_dict().items()}
    optimizer = torch.optim.AdamW(block.parameters(), lr=2e-5, weight_decay=0.01)
    labels = torch.tensor([g[0]-1 for _, g in train])
    dev_labels = torch.tensor([g[0]-1 for _, g in dev])
    choices = candidates(score(model, tok, train, docs), labels)
    history = []
    best = None
    best_tuned = None
    for epoch in range(9):
        if epoch:
            for batch in torch.randperm(len(train)).split(8):
                optimizer.zero_grad(set_to_none=True)
                q = encode(model, tok, [train[i][0] for i in batch.tolist()])
                loss = contrast(q @ docs.T, choices[batch])
                loss.backward()
                torch.nn.utils.clip_grad_norm_(block.parameters(), 1.0, error_if_nonfinite=True)
                optimizer.step()
        train_loss = contrast(score(model, tok, train, docs), choices).item()
        valid = score(model, tok, dev, docs)
        dev_loss = F.cross_entropy(valid / TEMP, dev_labels).item()
        dev_mrr = metrics(valid, dev)[0]["mrr3"]
        entry = dict(epoch=epoch, train_loss=round(train_loss, 6),
                     dev_loss=round(dev_loss, 6), dev_mrr3=dev_mrr)
        print(entry, flush=True)
        history.append(entry)
        key = (-dev_mrr, dev_loss)
        if best is None or key < best:
            best, selected = key, epoch
        if epoch and (best_tuned is None or key < best_tuned):
            best_tuned, trained_epoch = key, epoch
            save_file(block.state_dict(), str(checkpoint))
    report = dict(seed=42, trainable=sum(p.numel() for p in block.parameters()),
                  total=sum(p.numel() for p in model.parameters()), selected=selected,
                  trained_epoch=trained_epoch, history=history, train_candidates=(choices+1).tolist())
    # Hold both evaluation sets out until checkpoint selection is final.
    for name in ("test", "transfer"):
        rows = splits[name]
        matrix = vectors["transfer"] if name == "transfer" else docs
        results = {}
        for tag, state in (("base", original), ("tuned", load_file(str(checkpoint)))):
            block.load_state_dict(state)
            predictions = score(model, tok, rows, matrix)
            raw, ranking = metrics(predictions, rows)
            filtered, kept = metrics(predictions, rows, 0.60)
            results[tag] = dict(raw=raw, filtered=filtered, ranking=ranking, kept=kept,
                                top_cosine=[round(v, 5) for v in predictions.max(dim=1).values.tolist()])
            print(name, tag, raw, filtered)
        report[name] = results
    (out / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2)+"\n", encoding="utf8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, default=LOCAL / "run12")
    run(parser.parse_args().out)
