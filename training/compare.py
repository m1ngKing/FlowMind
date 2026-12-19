"""Inspect the base and trained query encoders without changing the running service."""
import argparse
from pathlib import Path

from safetensors.torch import load_file
import torch

from train import LOCAL, dataset, encoder, score


def compare(question, checkpoint, corpus):
    torch.set_num_threads(4)
    vectors, _ = dataset()
    model, tok = encoder()
    for name in ("原始", "微调"):
        if name == "微调":
            model.encoder.layer[-1].load_state_dict(load_file(str(checkpoint)))
        values = score(model, tok, [(question, [])], vectors[corpus])[0]
        print(name)
        for index in values.argsort(descending=True)[:3]:
            status = "保留" if values[index] >= 0.60 else "过滤"
            print(f"  片段 {index.item()+1}  余弦 {values[index]:.5f}  {status}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("question")
    parser.add_argument("--corpus", choices=["handbook", "transfer"], default="handbook")
    parser.add_argument("--checkpoint", type=Path, default=LOCAL / "run12/best-tuned.safetensors")
    args = parser.parse_args()
    compare(args.question, args.checkpoint, args.corpus)
