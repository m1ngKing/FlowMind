"""Compare one evidence-question pair locally, without modifying the running service."""
import argparse

from peft import PeftModel
from transformers import AutoTokenizer
from examples import LOCAL
from finetune import BASE, backbone, check_files, generate


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["lora", "qlora"])
    parser.add_argument("evidence")
    parser.add_argument("question")
    args = parser.parse_args()
    check_files()
    tok = AutoTokenizer.from_pretrained(BASE, local_files_only=True, padding_side="left")
    rows = [dict(evidence=args.evidence, question=args.question)]
    model = backbone(args.mode)
    print("原模型", generate(model, tok, rows)[0]["output"])
    tuned = PeftModel.from_pretrained(model, LOCAL / "run14" / args.mode, is_trainable=False)
    print("微调后", generate(tuned, tok, rows)[0]["output"])


if __name__ == "__main__":
    main()
