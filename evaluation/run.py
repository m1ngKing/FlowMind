"""One-shot local evaluation. Starts and stops only the llama.cpp process it owns."""
import argparse
import asyncio
import json
import os
from pathlib import Path
import subprocess
import time
import urllib.request

from report import ROOT, run

TOOLS = ROOT.parent / "DevTools"


def ready():
    client = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    try:
        with client.open("http://127.0.0.1:18186/v1/models", timeout=2) as reply:
            return any(m["id"] == "judge" for m in json.load(reply)["data"])
    except (OSError, ValueError, KeyError):
        return False


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--refresh", action="store_true", help="Run the local HTTP retrieval experiment first")
    parser.add_argument("--publish", action="store_true", help="Update the bundled public fixture report")
    args = parser.parse_args()
    local = ROOT / ".local"
    local.mkdir(exist_ok=True)
    source = ROOT / "docs/learning/15-results.json"
    if args.refresh:
        subprocess.run(["node", "scripts/evaluate-adapters.mjs"], cwd=ROOT, check=True)
        source = local / "evaluation15.json"
    out = ROOT / "web/src/evaluation16.json" if args.publish else local / "score16.json"
    executable = Path(os.getenv("FLOWMIND_LLAMA_SERVER", TOOLS/"llama-b13368/llama-server.exe"))
    model = TOOLS / "FlowMindModels/qwen2.5-1.5b-instruct-q4_k_m.gguf"
    if ready():
        raise RuntimeError("Port 18186 is in use. Use report.py with an existing local judge.")
    with (local / "judge16.log").open("w", encoding="utf8") as log:
        process = subprocess.Popen([str(executable), "-m", str(model), "--host", "127.0.0.1",
                                    "--port", "18186", "-c", "4096", "-np", "1", "-t", "5",
                                    "--no-ui", "--alias", "judge"],
                                   stdout=log, stderr=log, creationflags=getattr(subprocess,"CREATE_NO_WINDOW",0))
        try:
            for _ in range(90):
                if process.poll() is not None:
                    raise RuntimeError("Local judge exited. Check .local/judge16.log")
                if ready():
                    break
                time.sleep(1)
            else:
                raise TimeoutError("Judge not ready")
            asyncio.run(run(source, out))
        finally:
            if process.poll() is None:
                process.terminate()
                process.wait(timeout=15)


if __name__ == "__main__":
    main()
