"""Export a standalone FP32 LoRA model on CPU without changing the live service."""
import argparse
from pathlib import Path
import torch
from peft import PeftModel
from transformers import AutoModelForCausalLM, AutoTokenizer
from examples import LOCAL, cases, prompt
from finetune import BASE, check_files


@torch.inference_mode()
def export(out):
    check_files()
    if out.exists():
        raise FileExistsError("Choose a new export directory")
    torch.set_num_threads(4)
    tok = AutoTokenizer.from_pretrained(BASE, local_files_only=True)
    model = AutoModelForCausalLM.from_pretrained(BASE, dtype=torch.float32, local_files_only=True)
    adapter = PeftModel.from_pretrained(model, LOCAL / "run14/lora").eval()
    inputs = tok.pad([{"input_ids": prompt(tok, r)} for r in cases()["dev"]], padding=True,
                     return_tensors="pt")
    def logits(m):
        values = m(**inputs, use_cache=False).logits
        return values[torch.arange(len(values)), inputs.attention_mask.sum(1)-1]
    reference = logits(adapter)
    merged = adapter.merge_and_unload(safe_merge=True).eval()
    merged.save_pretrained(out, safe_serialization=True)
    tok.save_pretrained(out)
    del merged, adapter, model
    restored = AutoModelForCausalLM.from_pretrained(out, dtype=torch.float32, local_files_only=True).eval()
    actual = logits(restored)
    torch.testing.assert_close(reference, actual, atol=0.002, rtol=0.0001)
    print("dev first-token max logit delta", (reference-actual).abs().max().item())


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, default=LOCAL / "merged15")
    export(parser.parse_args().out)
