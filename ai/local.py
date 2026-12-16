"""Start an authenticated loopback llama.cpp worker and the FlowMind AI service."""
import argparse
import os
from pathlib import Path
import secrets
import subprocess
import time
from urllib.request import Request, urlopen

import uvicorn


def main():
    tools = Path(__file__).resolve().parents[2] / "DevTools"
    parser = argparse.ArgumentParser()
    parser.add_argument("--server", type=Path, default=tools / "llama-b13368/llama-server.exe")
    parser.add_argument("--model", type=Path, default=tools / "FlowMindModels/qwen2.5-1.5b-instruct-q4_k_m.gguf")
    parser.add_argument("--port", type=int, default=18181)
    parser.add_argument("--model-port", type=int, default=18182)
    args = parser.parse_args()
    if not args.model.is_file() or not args.server.is_file():
        parser.error("Set --server and --model to the llama-server executable and GGUF model")

    token = secrets.token_urlsafe(32)
    base = f"http://127.0.0.1:{args.model_port}"
    name = args.model.stem
    command = [str(args.server), "-m", str(args.model), "-a", name, "--host", "127.0.0.1",
               "--port", str(args.model_port), "-c", "8192", "-t", "6", "-np", "1", "--no-ui"]
    with subprocess.Popen(command, env={**os.environ, "LLAMA_API_KEY": token}) as worker:
        try:
            for _ in range(120):
                if worker.poll() is not None:
                    raise RuntimeError("llama-server exited during startup")
                try:
                    req = Request(base + "/v1/models", headers={"Authorization": "Bearer " + token})
                    with urlopen(req, timeout=1) as response:
                        if response.status == 200:
                            break
                except OSError:
                    time.sleep(0.5)
            else:
                raise RuntimeError("Model did not become ready")
            os.environ.update(FLOWMIND_MODE="model", FLOWMIND_URL=base+"/v1",
                              FLOWMIND_MODEL=name, FLOWMIND_KEY=token)
            uvicorn.run("main:app", host="127.0.0.1", port=args.port, access_log=False)
        finally:
            if worker.poll() is None:
                worker.terminate()


if __name__ == "__main__":
    main()
