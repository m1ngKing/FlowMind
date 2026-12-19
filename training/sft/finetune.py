"""Local Qwen assistant-only SFT with paired BF16 and NF4 controls."""
import argparse
import gc
import hashlib
import json
import random
from time import perf_counter

import torch
from peft import LoraConfig, PeftModel, get_peft_model
from transformers import (AutoModelForCausalLM, AutoTokenizer, BitsAndBytesConfig,
                          GenerationConfig, set_seed)

from examples import LOCAL, cases, grade, prompt, tokens

BASE = LOCAL / "qwen14"
SEED = 42
EPOCHS = 4
LR = 2e-4
DTYPE = torch.bfloat16
VOCAB_CONFIG_SHA256 = "5b5d4f65d0acd3b2d56a35b56d374a36cbc1c8fa5cf3b3febbbfabf22f359583"
VOCAB_SHA256 = "c0382117ea329cdf097041132f6d735924b697924d6f6fc3945713e96ce87539"


def check_files():
    checks = [
        ("config.json", "18e18afcaccafade98daf13a54092927904649e1dd4eba8299ab717d5d94ff45"),
        ("generation_config.json", "e558847a8b4402616f1273797b015104dc266fe4b520056fca88823ba8f8ebe6"),
        ("tokenizer_config.json", VOCAB_CONFIG_SHA256),
        ("tokenizer.json", VOCAB_SHA256),
        ("model.safetensors", "fdf756fa7fcbe7404d5c60e26bff1a0c8b8aa1f72ced49e7dd0210fe288fb7fe"),
    ]
    for file, digest in checks:
        with (BASE / file).open("rb") as stream:
            if hashlib.file_digest(stream, "sha256").hexdigest() != digest.lower():
                raise ValueError(f"Check Qwen file: {file}")


def backbone(mode):
    options = {}
    if mode == "qlora":
        options["quantization_config"] = BitsAndBytesConfig(
            load_in_4bit=True, bnb_4bit_quant_type="nf4",
            bnb_4bit_use_double_quant=True, bnb_4bit_compute_dtype=DTYPE)
    model = AutoModelForCausalLM.from_pretrained(
        BASE, local_files_only=True, device_map={"": 0}, dtype=DTYPE, **options)
    if bool(getattr(model, "is_loaded_in_4bit", False)) != (mode == "qlora"):
        raise RuntimeError("Unexpected base precision")
    return model.requires_grad_(False)


def batch(samples, pad):
    width = max(len(ids) for ids, _ in samples)
    ids, labels, masks = [], [], []
    for seq, target in samples:
        n = width - len(seq)
        ids.append(seq + [pad]*n)
        labels.append(target + [-100]*n)
        masks.append([1]*len(seq) + [0]*n)
    return {k: torch.tensor(v, device="cuda") for k, v in
            dict(input_ids=ids, attention_mask=masks, labels=labels).items()}


@torch.no_grad()
def generate(model, tok, rows):
    model.eval()
    config = GenerationConfig(do_sample=False, max_new_tokens=48, use_cache=True,
                              eos_token_id=tok.eos_token_id, pad_token_id=tok.pad_token_id)
    results = []
    for start in range(0, len(rows), 4):
        group = rows[start:start+4]
        inputs = tok.pad([{"input_ids": prompt(tok, r)} for r in group],
                         padding=True, return_tensors="pt").to("cuda")
        output = model.generate(**inputs, generation_config=config)
        text = tok.batch_decode(output[:, inputs.input_ids.shape[1]:], skip_special_tokens=True)
        results.extend(dict(r, output=s.strip()) for r, s in zip(group, text, strict=True))
    return results


def predict(model, tok, rows):
    results = generate(model, tok, rows)
    return dict(counts=grade(results), predictions=results)


@torch.no_grad()
def dev_loss(model, samples, pad):
    model.eval()
    total, count = 0, 0
    for i in range(0, len(samples), 2):
        inputs = batch(samples[i:i+2], pad)
        n = (inputs["labels"] != -100).sum().item()
        total += model(**inputs, use_cache=False).loss.item() * n
        count += n
    return total / count


def fit(mode, tok, splits, out):
    set_seed(SEED)
    torch.cuda.reset_peak_memory_stats()
    model = backbone(mode)
    config = LoraConfig(task_type="CAUSAL_LM", target_modules=["q_proj", "v_proj"],
                        r=8, lora_alpha=16, lora_dropout=0.05, bias="none")
    model = get_peft_model(model, config)
    params = [p for p in model.parameters() if p.requires_grad]
    if not params or any("lora_" not in k for k, p in model.named_parameters() if p.requires_grad):
        raise RuntimeError("Expected adapter-only training")
    optimizer = torch.optim.AdamW(params, lr=LR)
    train = [tokens(tok, r) for r in splits["train"]]
    dev = [tokens(tok, r) for r in splits["dev"]]
    history = []
    best = None
    train_seconds = 0
    for epoch in range(1, EPOCHS+1):
        model.train()
        random.Random(SEED+epoch).shuffle(train)
        torch.cuda.synchronize()
        start = perf_counter()
        losses = []
        for i in range(0, len(train), 2):
            optimizer.zero_grad(set_to_none=True)
            inputs = batch(train[i:i+2], tok.pad_token_id)
            loss = model(**inputs, use_cache=False).loss
            loss.backward()
            torch.nn.utils.clip_grad_norm_(params, 1.0, error_if_nonfinite=True)
            optimizer.step()
            losses.append(loss.item())
        torch.cuda.synchronize()
        train_seconds += perf_counter()-start
        peak = torch.cuda.max_memory_allocated() / 2**20
        valid = dev_loss(model, dev, tok.pad_token_id)
        counts = predict(model, tok, splits["dev"])["counts"]
        item = dict(epoch=epoch, mean_batch_loss=round(sum(losses)/len(losses), 5),
                    dev_loss=round(valid, 5), dev=counts)
        print(mode, item, flush=True)
        history.append(item)
        key = (-(counts["exact"] + counts["refusal"]), valid)
        if best is None or key < best:
            best, selected = key, epoch
            model.save_pretrained(out / mode, safe_serialization=True, save_embedding_layers=False)
    return dict(trainable=sum(p.numel() for p in params), selected=selected,
                fit_seconds=round(train_seconds, 2), peak_mib=round(peak, 1), history=history)


def release():
    gc.collect()
    torch.cuda.empty_cache()


def run(mode):
    if not torch.cuda.is_available() or not torch.cuda.is_bf16_supported():
        raise RuntimeError("Use a BF16-capable CUDA device for this experiment")
    check_files()
    out = LOCAL / "run14"
    out.mkdir(exist_ok=True)
    splits = cases()
    tok = AutoTokenizer.from_pretrained(BASE, local_files_only=True, padding_side="left")
    report = fit(mode, tok, splits, out)
    release()
    # Both controls use a newly loaded backbone of the same precision.
    model = backbone(mode)
    report["baseline"] = predict(model, tok, splits["test"])
    model = PeftModel.from_pretrained(model, out / mode, is_trainable=False)
    report["adapted"] = predict(model, tok, splits["test"])
    report.update(mode=mode, seed=SEED, torch=str(torch.__version__), gpu=torch.cuda.get_device_name())
    print(mode, report["baseline"]["counts"], report["adapted"]["counts"], flush=True)
    (out / f"{mode}.json").write_text(json.dumps(report, ensure_ascii=False, indent=2)+"\n", encoding="utf8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["lora", "qlora"])
    run(parser.parse_args().mode)
