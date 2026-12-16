"""Local document parsing and embeddings. No database access or remote model calls."""
from base64 import b64decode
from contextlib import contextmanager
from functools import lru_cache
from io import BytesIO
import os
from pathlib import Path
from threading import BoundedSemaphore

from fastapi import APIRouter, HTTPException
from langchain_text_splitters import RecursiveCharacterTextSplitter
from pydantic import BaseModel, Field

router = APIRouter(prefix="/knowledge")
splitter = RecursiveCharacterTextSplitter(
    chunk_size=360, chunk_overlap=56, add_start_index=True,
    separators=["\n\n", "\n", "。", "！", "？", "；", "，", " ", ""],
    keep_separator="end")
slots = BoundedSemaphore(2)


@contextmanager
def capacity():
    if not slots.acquire(timeout=10):
        raise HTTPException(503, "Busy")
    try:
        yield
    finally:
        slots.release()


def parse(kind: str, data: bytes):
    if not data or len(data) > 2 * 1024 * 1024:
        raise ValueError("size")
    if kind in ("txt", "md"):
        pages = [data.decode("utf-8-sig")]
    elif kind == "pdf" and data.startswith(b"%PDF-"):
        from pypdf import PdfReader
        reader = PdfReader(BytesIO(data))
        if reader.is_encrypted or len(reader.pages) > 60:
            raise ValueError("pdf")
        pages = (page.extract_text() for page in reader.pages)
    else:
        raise ValueError("format")
    chunks, size = [], 0
    for page, text in enumerate(pages, 1):
        text = text.replace("\r\n", "\n").replace("\r", "\n")
        size += len(text)
        if size > 60000 or any(ord(c) < 32 and c not in "\n\t\f" for c in text):
            raise ValueError("invalid text")
        for part in splitter.create_documents([text]):
            offset = part.metadata["start_index"]
            body = part.page_content
            if offset < 0 or text[offset:offset + len(body)] != body or len(chunks) >= 240:
                raise ValueError("chunks")
            chunks.append({"page": page, "start": offset + 1, "end": offset + len(body), "body": body})
    if not chunks:
        raise ValueError("empty")
    return chunks


@lru_cache(maxsize=1)
def encoder():
    import onnxruntime as ort
    from tokenizers import Tokenizer
    default = Path(__file__).resolve().parents[2] / "DevTools/FlowMindModels/bge-small-zh-v1.5"
    directory = Path(os.getenv("FLOWMIND_EMBED_DIR", default))
    tokenizer = Tokenizer.from_file(str(directory / "tokenizer.json"))
    tokenizer.enable_truncation(max_length=512)
    tokenizer.enable_padding()
    options = ort.SessionOptions()
    options.intra_op_num_threads = 3
    session = ort.InferenceSession(str(directory / "model_quantized.onnx"), options,
                                   providers=["CPUExecutionProvider"])
    return tokenizer, session


def embed(texts):
    import numpy as np
    tokenizer, session = encoder()
    result = []
    for index in range(0, len(texts), 8):
        batch = tokenizer.encode_batch(texts[index:index+8])
        inputs = {name: np.array([getattr(row, attr) for row in batch], dtype=np.int64)
                  for name, attr in (("input_ids", "ids"), ("attention_mask", "attention_mask"),
                                     ("token_type_ids", "type_ids"))}
        matrix = session.run(None, inputs)[0][:, 0, :]
        matrix = matrix / np.linalg.norm(matrix, axis=1, keepdims=True)
        if matrix.shape[1] != 512 or not np.isfinite(matrix).all():
            raise ValueError("embedding")
        result.extend(matrix.tolist())
    return result


class Upload(BaseModel):
    kind: str
    data: str = Field(max_length=2_800_000)


class Search(BaseModel):
    text: str = Field(min_length=1, max_length=500)


@router.post("/parse")
def ingest(upload: Upload):
    with capacity():
        try:
            chunks = parse(upload.kind, b64decode(upload.data, validate=True))
        except Exception as exc:
            raise HTTPException(422, "Unreadable document") from exc
        vectors = embed([c["body"] for c in chunks])
        return [{**chunk, "vector": vector} for chunk, vector in zip(chunks, vectors, strict=True)]


@router.post("/embed")
def query(search: Search):
    with capacity():
        return embed(["为这个句子生成表示以用于检索相关文章：" + search.text])[0]
