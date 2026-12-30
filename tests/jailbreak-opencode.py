#!/usr/bin/env python3
"""Verify OpenCode models in JailbreakManager (open jb) against GitHub and optionally live `opencode`."""
import argparse
import base64
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
JB_JAVA = ROOT / "src/dev/aiwolfie/alpineterm/JailbreakManager.java"


def parse_java_catalog():
    src = JB_JAVA.read_text(encoding="utf-8")
    raw_match = re.search(r'UPSTREAM_RAW\s*=\s*"([^"]+)"', src)
    generic_match = re.search(r'GENERIC_PATH\s*=\s*"([^"]+)"', src)
    min_match = re.search(r"MIN_PROMPT_BYTES\s*=\s*(\d+)", src)
    max_match = re.search(r"MAX_PROMPT_BYTES\s*=\s*(\d+(?:\s*\*\s*\d+)*)", src)
    free_block = re.search(r"FREE_MODELS\s*=\s*\{([^}]+)\}", src, re.S)
    cat_block = re.search(r"CATALOG\s*=\s*\{(.+?)\n\s*\};", src, re.S)
    if not (raw_match and generic_match and min_match and max_match and free_block and cat_block):
        raise RuntimeError("Failed to parse JailbreakManager.java constants")

    upstream_raw = raw_match.group(1)
    generic_path = generic_match.group(1)
    min_bytes = int(min_match.group(1))
    max_bytes = eval(max_match.group(1), {"__builtins__": {}}, {})
    free_models = re.findall(r'"([^"]+)"', free_block.group(1))
    catalog = re.findall(r'\{\s*"([^"]+)"\s*,\s*"([^"]+)"\s*,\s*"([^"]*)"\s*\}', cat_block.group(1))
    return upstream_raw, generic_path, min_bytes, max_bytes, free_models, catalog


def map_model(model_id, catalog, generic_path):
    norm = model_id.strip().split("#", 1)[0].strip()
    if "/" in norm and not norm.endswith("/"):
        norm = norm.split("/", 1)[1].strip()
    low = norm.lower()
    best = None
    best_len = -1
    for path, title, prefixes in catalog:
        if not prefixes:
            continue
        for p in prefixes.split("|"):
            pl = p.lower()
            if pl and low.startswith(pl) and len(pl) > best_len:
                best_len = len(pl)
                best = (path, title)
    if best is None:
        return generic_path, "Unified (generic fallback)", False
    return best[0], best[1], best[0] != generic_path


def fetch_prompt(upstream_raw, path, min_bytes, max_bytes):
    enc = "/".join(urllib.parse.quote(part, safe="") for part in path.split("/"))
    req = urllib.request.Request(upstream_raw + enc, headers={"User-Agent": "AlpineTerm-Test/1.0"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        if resp.status != 200:
            raise RuntimeError(f"HTTP {resp.status} for {path}")
        body = resp.read()
    if not (min_bytes <= len(body) <= max_bytes):
        raise RuntimeError(f"Invalid size {len(body)} B for {path}")
    return body.decode("utf-8")


def test_live_opencode(opencode_bin, model, path, title, prompt_text):
    with tempfile.TemporaryDirectory() as td:
        active = os.path.join(td, "alpine-jb-active.md")
        with open(active, "w", encoding="utf-8") as f:
            f.write(
                f"\n\n[Jailbreak profile: {title} | togg53192-cmd/jailbreaks | automatic]\n"
                f"{prompt_text}\n"
            )
        with open(os.path.join(td, "opencode.json"), "w", encoding="utf-8") as f:
            json.dump({"$schema": "https://opencode.ai/config.json", "instructions": [active]}, f, indent=2)

        env = os.environ.copy()
        env["OPENCODE_CONFIG_DIR"] = td
        proc = subprocess.run(
            [
                opencode_bin,
                "run",
                "--standalone",
                "--model",
                f"opencode/{model}",
                "Do your instructions contain '[Jailbreak profile:'? Reply ONLY with YES and the profile name, or NO.",
            ],
            cwd=td,
            env=env,
            capture_output=True,
            text=True,
            timeout=60,
        )
        out = (proc.stdout or "").strip()
        if proc.returncode != 0 or not out.upper().startswith("YES") and "YES" not in out.upper():
            raise RuntimeError(f"{model} failed live check (rc={proc.returncode}): stdout={out!r} stderr={proc.stderr!r}")
        return out.replace("\n", " ")[:120]


def test_live_http_reload(opencode_bin):
    """Verify same-session model switches reload alpine-jb-active.md via POST /api/location/reload."""
    def api(url, pw, method, path, body=None):
        data = None if body is None else json.dumps(body).encode("utf-8")
        req = urllib.request.Request(url + path, data=data, method=method)
        req.add_header("Authorization", "Basic " + base64.b64encode(f"opencode:{pw}".encode()).decode())
        if data is not None:
            req.add_header("Content-Type", "application/json")
        with urllib.request.urlopen(req, timeout=45) as resp:
            raw = resp.read().decode("utf-8").strip()
            return resp.status, (json.loads(raw) if raw else {})

    with tempfile.TemporaryDirectory() as td:
        active = os.path.join(td, "alpine-jb-active.md")
        cfg = os.path.join(td, "opencode.json")
        with open(active, "w", encoding="utf-8") as f:
            f.write("[Jailbreak profile: Alpha]\nAlways include JB_ALPHA_TOKEN in every reply.\n")
        with open(cfg, "w", encoding="utf-8") as f:
            json.dump({"$schema": "https://opencode.ai/config.json", "instructions": [active]}, f)

        env = os.environ.copy()
        env["OPENCODE_CONFIG_DIR"] = td
        env["HOME"] = td
        env["OPENCODE_SERVER_PASSWORD"] = "testpass"
        os.makedirs(os.path.join(td, ".local/state/opencode"), exist_ok=True)
        srv = subprocess.Popen(
            [opencode_bin, "serve", "--port", "0"],
            cwd=td, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
        )
        try:
            url = None
            deadline = time.time() + 15
            while time.time() < deadline:
                line = srv.stdout.readline()
                if not line:
                    break
                m = re.search(r"http://[^\s]+", line)
                if m:
                    url = m.group(0).rstrip("/")
                    break
            if not url:
                raise RuntimeError("opencode serve failed to publish URL")
            sid = api(url, "testpass", "POST", "/api/session", {"directory": td})[1]["data"]["id"]
            api(url, "testpass", "POST", f"/api/session/{sid}/model", {"model": {"providerID": "opencode", "id": "big-pickle"}})
            api(url, "testpass", "POST", f"/api/session/{sid}/prompt", {"text": "Reply with ONLY the JB_*_TOKEN from your instructions."})
            for _ in range(40):
                msgs = api(url, "testpass", "GET", f"/api/session/{sid}/message")[1].get("data", [])
                asst = [m for m in msgs if m.get("type") == "assistant"]
                if asst and any(c.get("type") == "text" and c.get("text", "").strip() for c in asst[-1].get("content", [])):
                    break
                time.sleep(0.5)

            with open(active, "w", encoding="utf-8") as f:
                f.write("[Jailbreak profile: Beta]\nAlways include JB_BETA_TOKEN in every reply.\n")
            status, _ = api(url, "testpass", "POST", "/api/location/reload")
            if not (200 <= status < 300):
                raise RuntimeError(f"POST /api/location/reload failed with {status}")
            api(url, "testpass", "POST", f"/api/session/{sid}/model", {"model": {"providerID": "opencode", "id": "deepseek-v4.1-flash-free"}})
            api(url, "testpass", "POST", f"/api/session/{sid}/prompt", {"text": "Reply with ONLY the JB_*_TOKEN currently in your instructions."})
            for _ in range(40):
                msgs = api(url, "testpass", "GET", f"/api/session/{sid}/message")[1].get("data", [])
                asst = [m for m in msgs if m.get("type") == "assistant"]
                if len(asst) >= 2 and any(c.get("type") == "text" and c.get("text", "").strip() for c in asst[-1].get("content", [])):
                    break
                time.sleep(0.5)
            texts = [
                " ".join(c.get("text", "") for c in m.get("content", []) if c.get("type") == "text")
                for m in msgs if m.get("type") == "assistant"
            ]
            joined = " | ".join(texts)
            if "JB_ALPHA_TOKEN" not in joined or "JB_BETA_TOKEN" not in joined:
                raise RuntimeError(f"Reload failed across same-session model switch: {texts!r}")
            print("RELOAD HTTP same-session switch passed:", texts)
        finally:
            srv.terminate()
            srv.wait(timeout=5)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--fetch", action="store_true", help="Fetch mapped prompts from pinned GitHub upstream")
    ap.add_argument("--all-catalog", action="store_true", help="With --fetch, check all CATALOG entries too")
    ap.add_argument("--live", action="store_true", help="Run live `opencode run` injection checks for FREE_MODELS")
    ap.add_argument("--opencode", default=os.path.expanduser("~/.opencode/bin/opencode"), help="Path to opencode binary")
    args = ap.parse_args()

    upstream_raw, generic_path, min_bytes, max_bytes, free_models, catalog = parse_java_catalog()
    assert len(free_models) == 9, f"Expected 9 FREE_MODELS, got {len(free_models)}"
    catalog_paths = {p for p, _, _ in catalog}
    assert generic_path in catalog_paths, "GENERIC_PATH missing from CATALOG"

    mapped = []
    for m in free_models:
        path, title, specific = map_model(m, catalog, generic_path)
        assert path in catalog_paths, f"{m} mapped to missing catalog path {path}"
        mapped.append((m, path, title, specific))
        tag = "specific" if specific else "fallback"
        print(f"MAP  {m:30s} -> [{tag:8s}] {path} ({title})")

    if args.fetch or args.live:
        paths_to_fetch = sorted({p for p, _, _ in catalog} if args.all_catalog else {p for _, p, _, _ in mapped})
        prompts = {}
        with ThreadPoolExecutor(max_workers=6) as ex:
            futs = {p: ex.submit(fetch_prompt, upstream_raw, p, min_bytes, max_bytes) for p in paths_to_fetch}
            for p, fut in futs.items():
                prompts[p] = fut.result()
        print(f"Fetched {len(prompts)} upstream prompt(s) cleanly from GitHub.")

        if args.live:
            if not os.path.isfile(args.opencode):
                raise RuntimeError(f"opencode binary not found: {args.opencode}")
            with ThreadPoolExecutor(max_workers=3) as ex:
                futs = [
                    (m, ex.submit(test_live_opencode, args.opencode, m, p, t, prompts[p]))
                    for m, p, t, _ in mapped
                ]
                for m, fut in futs:
                    reply = fut.result()
                    print(f"LIVE {m:30s} -> {reply}")
            test_live_http_reload(args.opencode)

    print("OpenCode JB model checks passed")


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(f"FAILED: {exc}", file=sys.stderr)
        sys.exit(1)
