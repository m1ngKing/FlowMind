"""Single-worker loopback model service. No document storage or remote inference."""
from contextlib import asynccontextmanager, nullcontext
from pathlib import Path
import secrets
import threading
from time import perf_counter
from typing import Literal

from fastapi import FastAPI, Header, HTTPException
from pydantic import BaseModel, Field

ROOT = Path(__file__).resolve().parents[2]
KEY = ROOT / ".flowmind/private/sft.key"
MODES = ("base", "lora", "nf4", "qlora")
lock = threading.Lock()


class Query(BaseModel):
    question: str = Field(min_length=1, max_length=500)
    passages: list[str] = Field(min_length=1, max_length=3)
    mode: Literal["compare", "lora", "qlora"]


def authorize(key):
    if not key or not secrets.compare_digest(key.encode(), app.state.secret.encode()):
        raise HTTPException(401, "Authentication required")


def load():
    from peft import PeftModel
    from transformers import AutoTokenizer
    from finetune import BASE, LOCAL, backbone, check_files, generate
    check_files()
    tok = AutoTokenizer.from_pretrained(BASE, local_files_only=True, padding_side="left")
    models = {k: PeftModel.from_pretrained(backbone(k), LOCAL / "run14" / k).eval()
              for k in ("lora", "qlora")}

    def infer(mode, row):
        model = models["lora" if mode in ("base", "lora") else "qlora"]
        with model.disable_adapter() if mode in ("base", "nf4") else nullcontext():
            return generate(model, tok, [row])[0]["output"]
    return infer


@asynccontextmanager
async def lifespan(app):
    KEY.parent.mkdir(exist_ok=True, parents=True)
    if not KEY.exists():
        with KEY.open("x", encoding="ascii") as file:
            file.write(secrets.token_hex(32))
    app.state.secret = KEY.read_text(encoding="ascii").strip()
    if len(app.state.secret) < 32:
        raise ValueError("Missing service key")
    app.state.infer = load()
    yield


app = FastAPI(lifespan=lifespan, docs_url=None, redoc_url=None, openapi_url=None)


@app.get("/ready")
def ready(x_model_key: str = Header("")):
    authorize(x_model_key)
    return {"modes": MODES}


@app.post("/infer")
def infer(query: Query, x_model_key: str = Header("")):
    authorize(x_model_key)
    if any(not p.strip() or len(p) > 360 for p in query.passages):
        raise HTTPException(422, "Invalid passage")
    if not lock.acquire(blocking=False):
        raise HTTPException(429, "Inference busy")
    try:
        row = {"question": query.question, "evidence": "\n".join(query.passages)}
        result = []
        for mode in MODES if query.mode == "compare" else (query.mode,):
            start = perf_counter()
            output = app.state.infer(mode, row)
            result.append(dict(mode=mode, output=output, ms=round(1000*(perf_counter()-start))))
        return result
    finally:
        lock.release()


if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host="127.0.0.1", port=18185, access_log=False)
