"""Small-corpus lexical retrieval, rank fusion and optional local cross-encoder."""
from collections import Counter
from functools import lru_cache
from math import isfinite, log1p
import os
from pathlib import Path
import re
import unicodedata

from fastapi import APIRouter
from pydantic import BaseModel, Field, FiniteFloat, model_validator

from knowledge import capacity

router = APIRouter(prefix="/knowledge")


def terms(text):
    for block in re.findall(r"[\u3400-\u9fff]+|[a-z0-9]+", unicodedata.normalize("NFKC", text).lower()):
        if block[0] < "\u3400" or len(block) == 1:
            yield block
        else:
            for i in range(len(block)-1):
                yield block[i:i+2]


def bm25(text, documents, k1=1.5, b=0.75):
    counts = [Counter(terms(doc)) for doc in documents]
    lengths = [c.total() for c in counts]
    avg = sum(lengths) / max(1, len(counts)) or 1
    scores = [0.0] * len(counts)
    for term in sorted(set(terms(text))):
        df = sum(term in c for c in counts)
        idf = log1p((len(counts)-df+0.5)/(df+0.5))
        for i, c in enumerate(counts):
            tf = c[term]
            if tf:
                scores[i] += idf * tf * (k1+1)/(tf + k1*(1-b+b*lengths[i]/avg))
    return scores


def fuse(*lists, constant=60):
    scores = Counter()
    for ids in lists:
        for rank, idx in enumerate(ids, 1):
            scores[idx] += 1/(constant+rank)
    return scores


def model_dir():
    default = Path(__file__).resolve().parents[2] / "DevTools/FlowMindModels/bge-reranker-base"
    return Path(os.getenv("FLOWMIND_RERANK_DIR", default))


@lru_cache(maxsize=1)
def load_ranker():
    import onnxruntime as ort
    from tokenizers import Tokenizer
    directory = model_dir()
    tokenizer = Tokenizer.from_file(str(directory / "tokenizer.json"))
    tokenizer.enable_truncation(max_length=512)
    tokenizer.enable_padding(pad_id=tokenizer.token_to_id("<pad>"), pad_token="<pad>")
    options = ort.SessionOptions()
    options.intra_op_num_threads = 3
    session = ort.InferenceSession(str(directory / "model_quantized.onnx"), options,
                                   providers=["CPUExecutionProvider"])
    return tokenizer, session


def cross_encode(text, passages):
    import numpy as np
    tokenizer, session = load_ranker()
    pairs = tokenizer.encode_batch([(text, p) for p in passages])
    fields = {"input_ids": "ids", "attention_mask": "attention_mask", "token_type_ids": "type_ids"}
    inputs = {arg.name: np.asarray([getattr(pair, fields[arg.name]) for pair in pairs], dtype=np.int64)
              for arg in session.get_inputs()}
    scores = session.run(None, inputs)[0].reshape(-1).tolist()
    if len(scores) != len(passages) or not all(map(isfinite, scores)):
        raise ValueError("Unexpected reranker output")
    return scores


def rank(text, documents, cosine, reranker=None):
    lexical = bm25(text, documents)
    dense = sorted(range(len(documents)), key=lambda i: -cosine[i])[:5]
    sparse = sorted((i for i, score in enumerate(lexical) if score > 0),
                    key=lambda i: (-lexical[i], -cosine[i], i))[:5]
    combined = fuse(dense, sparse)
    fused = sorted(combined, key=lambda i: (-combined[i], -cosine[i], i))[:5]
    result = {"baseline": [i for i in dense if cosine[i] >= 0.60][:3], "dense": dense[:3],
              "bm25": sparse[:3], "rrf": fused[:3]}
    logits = [None] * len(documents)
    if reranker and fused:
        scores = reranker(text, [documents[i] for i in fused])
        for i, score in zip(fused, scores, strict=True):
            logits[i] = score
        ordered = sorted(fused, key=lambda i: -logits[i])
        result["rerank"] = ordered[:3]
        result["filtered"] = [i for i in ordered if logits[i] >= 0][:3]
        result["cascade"] = result["baseline"] or result["filtered"]
    return dict(rankings=result, lexical=lexical, fusion=[combined[i] for i in range(len(documents))],
                logits=logits)


class Candidates(BaseModel):
    text: str = Field(min_length=1, max_length=500)
    documents: list[str] = Field(min_length=1, max_length=500)
    cosine: list[FiniteFloat] = Field(min_length=1, max_length=500)

    @model_validator(mode="after")
    def check(self):
        if len(self.documents) != len(self.cosine) or any(not d or len(d) > 360 for d in self.documents):
            raise ValueError("Invalid candidate list")
        return self


@router.post("/rank")
def compare(data: Candidates):
    with capacity():
        enabled = all((model_dir() / f).is_file() for f in ("model_quantized.onnx", "tokenizer.json"))
        return rank(data.text, data.documents, data.cosine, cross_encode if enabled else None)
