"""Phase 13. Tune on the handbook, calibrate on office policies, test on library rules."""
import argparse
import hashlib
import json
import os
import re
from pathlib import Path
from time import perf_counter

os.environ.setdefault("CUBLAS_WORKSPACE_CONFIG", ":4096:8")
import torch
import torch.nn.functional as F
from safetensors.torch import load_file, save_file
from train import HERE, LOCAL, candidates, contrast, dataset, encode, encoder, metrics, read, score

# Predeclared variants. Each row changes one factor from its predecessor.
RUNS = [
    ("static", False, False, False, 2e-5),
    ("augmented", True, False, False, 2e-5),
    ("dynamic", True, True, False, 2e-5),
    ("cosine", True, True, True, 2e-5),
    ("lower_lr", True, True, True, 1e-5),
]
SEED = 42
EPOCHS = 10
PATIENCE = 3


def data():
    docs, splits = dataset()
    extra = [(r["question"], [int(r["part"])]) for r in read(HERE / "augment.tsv")]
    if len(extra) != 32 or any(not 1 <= g[0] <= 8 for _, g in extra):
        raise ValueError("Invalid augmentation")
    splits["extra"] = extra
    corpus = json.loads((LOCAL / "documents13.json").read_text(encoding="utf8"))
    passages = set()
    for name in ("calibration", "holdout"):
        file = HERE / f"{name}.tsv"
        if corpus[name]["source"] != hashlib.sha256(file.read_bytes()).hexdigest():
            raise ValueError("Stale vectors. Run prepare.py again")
        matrix = torch.tensor(corpus[name]["vectors"])
        if matrix.shape != (8, 512) or not torch.allclose(matrix.norm(dim=1), torch.ones(8), atol=1e-5):
            raise ValueError("Expected eight unit vectors")
        docs[name] = matrix
        rows = []
        for i, row in enumerate(read(file), 1):
            if not row["passage"] or row["passage"] in passages:
                raise ValueError("Duplicate or missing document")
            passages.add(row["passage"])
            for key in ("first", "second", "near", "other"):
                rows.append((row[key], [i] if key in ("first", "second") else []))
        if len(rows) != 32:
            raise ValueError("Expected eight passages per set")
        splits[name] = rows
    keys = [re.sub(r"\W", "", q.casefold()) for rows in splits.values() for q, _ in rows]
    if not all(keys) or len(set(keys)) != len(keys):
        raise ValueError("Duplicate question across fixtures")
    return docs, splits


def calibrate(scores, rows):
    """Maximize Recall@3 under one false retrieval. Break ties toward stricter cutoffs."""
    if any(len(gold) > 1 for _, gold in rows) or not torch.isfinite(scores).all():
        raise ValueError("Expected finite scores and single-label calibration data")
    pos, neg = [], []
    for values, (_, gold) in zip(scores, rows, strict=True):
        if not gold:
            neg.append(values.max().item())
        elif gold[0]-1 in values.argsort(descending=True)[:3].tolist():
            pos.append(values[gold[0]-1].item())
    if len(neg) < 2 or len(neg) == len(rows):
        raise ValueError("Need answerable and unanswerable calibration questions")
    # Include a reject-all candidate for degenerate data.
    grid = [x / 1000 for x in range(-1000, 1002)]
    # Cast thresholds to the same precision as metrics() before comparing.
    cutoffs = torch.tensor(grid, dtype=scores.dtype).tolist()
    eligible = [i for i, t in enumerate(cutoffs) if sum(v >= t for v in neg) <= 1]
    best = max(eligible, key=lambda i: (sum(v >= cutoffs[i] for v in pos), i))
    return grid[best]


def fit(model, tok, splits, docs, variant, out):
    name, augment, dynamic, cosine, lr = variant
    torch.manual_seed(SEED)
    rows = splits["train"] + (splits["extra"] if augment else [])
    labels = torch.tensor([g[0]-1 for _, g in rows], device=docs.device)
    dev = splits["dev"]
    targets = torch.tensor([g[0]-1 for _, g in dev], device=docs.device)
    block = model.encoder.layer[-1]
    optimizer = torch.optim.AdamW(block.parameters(), lr=lr, weight_decay=0.01)
    scheduler = torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, EPOCHS, eta_min=lr/10)
    choices = candidates(score(model, tok, rows, docs), labels)
    best, history, stale = None, [], 0
    for epoch in range(1, EPOCHS+1):
        changed = 0
        if dynamic and epoch > 1:
            updated = candidates(score(model, tok, rows, docs), labels)
            changed = (updated.sort().values != choices.sort().values).any(dim=1).sum().item()
            choices = updated
        for batch in torch.randperm(len(rows)).split(8):
            optimizer.zero_grad(set_to_none=True)
            q = encode(model, tok, [rows[i][0] for i in batch.tolist()])
            idx = batch.to(docs.device)
            loss = contrast(q @ docs.T, choices[idx])
            loss.backward()
            torch.nn.utils.clip_grad_norm_(block.parameters(), 1.0, error_if_nonfinite=True)
            optimizer.step()
        valid = score(model, tok, dev, docs)
        mrr = metrics(valid.cpu(), dev)[0]["mrr3"]
        dev_loss = F.cross_entropy(valid / 0.05, targets).item()
        history.append(dict(epoch=epoch, lr=optimizer.param_groups[0]["lr"], changed=changed,
                            dev_mrr3=mrr, dev_loss=round(dev_loss, 6)))
        # MRR alone resets patience. Cross-entropy breaks ties for checkpoint selection.
        stale = 0 if best is None or mrr > -best[0] else stale + 1
        key = (-mrr, dev_loss)
        if best is None or key < best:
            best, selected = key, epoch
            save_file({k: v.cpu() for k, v in block.state_dict().items()}, str(out / f"{name}.safetensors"))
        if stale >= PATIENCE:
            break
        if cosine:
            scheduler.step()
    print(name, "best", selected, "epochs", len(history), "MRR", -best[0], flush=True)
    return best, dict(examples=len(rows), dynamic=dynamic, cosine=cosine, initial_lr=lr,
                      selected=selected, history=history)


def evaluate(scores, rows, threshold):
    raw, ranks = metrics(scores, rows)
    old = metrics(scores, rows, 0.60)[0]
    calibrated, kept = metrics(scores, rows, threshold)
    return dict(raw=raw, fixed=old, calibrated=calibrated, details=[
        dict(question=q, gold=g, top3=r, kept=k, best=round(s.max().item(), 6))
        for (q, g), r, k, s in zip(rows, ranks, kept, scores, strict=True)])


def run(out, device):
    torch.set_num_threads(4)
    torch.manual_seed(SEED)
    torch.use_deterministic_algorithms(True)
    out.mkdir(parents=True, exist_ok=True)
    docs, splits = data()
    model, tok = encoder()
    model.to(device)
    block = model.encoder.layer[-1]
    original = {k: v.detach().cpu().clone() for k, v in block.state_dict().items()}
    train_docs = docs["handbook"].to(device)
    base = score(model, tok, splits["dev"], train_docs).cpu()
    targets = torch.tensor([g[0]-1 for _, g in splits["dev"]])
    base_key = (-metrics(base, splits["dev"])[0]["mrr3"], F.cross_entropy(base / 0.05, targets).item())
    report = dict(seed=SEED, torch=str(torch.__version__), device=device, base_mrr=-base_key[0],
                  base_loss=round(base_key[1], 6), variants={})
    if device == "cuda":
        report["gpu"] = torch.cuda.get_device_name()
        torch.cuda.reset_peak_memory_stats()
    start = perf_counter()
    keys = {}
    for config in RUNS:
        block.load_state_dict(original)
        keys[config[0]], report["variants"][config[0]] = fit(model, tok, splits, train_docs, config, out)
    report["fit_seconds"] = round(perf_counter() - start, 2)
    if device == "cuda":
        report["peak_allocated_mib"] = round(torch.cuda.max_memory_allocated() / 2**20, 2)
    winner = min(keys, key=keys.get)
    report["candidate"] = winner
    report["dev_choice"] = winner if keys[winner] < base_key else "base"
    states = {"base": original, winner: load_file(str(out / f"{winner}.safetensors"))}
    # All checkpoints and cutoffs are fixed before the first holdout inference.
    for name, state in states.items():
        block.load_state_dict(state)
        rows = splits["calibration"]
        scores = score(model, tok, rows, docs["calibration"].to(device)).cpu()
        threshold = calibrate(scores, rows)
        report[name] = dict(threshold=threshold, calibration=evaluate(scores, rows, threshold))
    for name, state in states.items():
        block.load_state_dict(state)
        for corpus, matrix in (("holdout", "holdout"), ("test", "handbook")):
            rows = splits[corpus]
            scores = score(model, tok, rows, docs[matrix].to(device)).cpu()
            report[name][corpus] = evaluate(scores, rows, report[name]["threshold"])
            print(name, corpus, report[name]["threshold"], report[name][corpus]["calibrated"])
    (out / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2)+"\n", encoding="utf8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--device", choices=["cpu", "cuda"], default="cpu")
    parser.add_argument("--out", type=Path, default=LOCAL / "run13")
    args = parser.parse_args()
    run(args.out, args.device)
