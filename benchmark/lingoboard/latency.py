#!/usr/bin/env python3
"""Single-thread ONNX Runtime CPU times of each build, its load time and the memory it adds.

    python latency.py OUT_DIR [--threads 1] [--runs 200]

KleidiAI is off by default (--kleidiai turns it on): on an Apple M4 or later it uses SME, which mid-range phones lack."""
import argparse, json, resource, subprocess, sys, time
from pathlib import Path

import numpy as np
import onnxruntime as ort

# (what, batch, tokens, tokens already cached). 12 x 32 is upstream's fixed Core ML shape.
CASES = [("upstream shape, no cache", 12, 32, 0), ("prefix after a space", 1, 8, 0), ("prefix after a space", 1, 24, 0),
         ("one more context word", 1, 2, 20), ("8 candidates, 2 tokens", 8, 2, 20), ("8 candidates, 4 tokens", 8, 4, 20),
         ("12 candidates, 4 tokens", 12, 4, 20), ("20 completions, 3 tokens", 20, 3, 20)]


def measure(path, threads, runs, kleidiai):
    options = ort.SessionOptions()
    options.intra_op_num_threads, options.inter_op_num_threads = threads, 1
    options.log_severity_level = 3
    if not kleidiai:
        options.add_session_config_entry("mlas.disable_kleidiai", "1")
    before = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
    start = time.perf_counter()
    session = ort.InferenceSession(str(path), options, providers=["CPUExecutionProvider"])
    load = (time.perf_counter() - start) * 1e3
    rng, rows = np.random.default_rng(1), []
    for what, batch, tokens, cached in CASES:
        feed = {"input_ids": rng.integers(11, 3072, (batch, tokens)),
                "past": rng.normal(size=(8, 2, 1, 8, cached, 64)).astype(np.float32)}
        times = []
        for _ in range(runs + 10):
            start = time.perf_counter()
            session.run(["logits"], feed)
            times.append((time.perf_counter() - start) * 1e3)
        times = np.sort(times[10:])
        rows.append((what, batch, tokens, cached, float(np.median(times)), float(times[int(.95 * runs)])))
    peak = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
    unit = 1 if sys.platform == "darwin" else 1024
    return {"load": load, "memory": (peak - before) * unit / 1e6, "rows": rows}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", type=Path)
    parser.add_argument("--threads", type=int, default=1)
    parser.add_argument("--runs", type=int, default=200)
    parser.add_argument("--kleidiai", action="store_true")
    parser.add_argument("--one", type=Path, help=argparse.SUPPRESS)
    args = parser.parse_args()
    if args.one:
        print(json.dumps(measure(args.one, args.threads, args.runs, args.kleidiai)))
        return
    # Each build in a process of its own, so its peak memory is its own.
    builds = {}
    for path in sorted(args.out.glob("lingoboard-*.onnx")):
        command = [sys.executable, __file__, str(args.out), "--one", str(path), "--threads", str(args.threads), "--runs", str(args.runs)]
        builds[path.stem.removeprefix("lingoboard-")] = json.loads(
            subprocess.run(command + ["--kleidiai"] * args.kleidiai, check=True, capture_output=True, text=True).stdout)
    print(f"ONNX Runtime {ort.__version__}, {args.threads} thread(s), KleidiAI {'on' if args.kleidiai else 'off'}; ms, median / p95\n")
    print("| Step | batch x tokens (+ cached) | " + " | ".join(builds) + " |")
    print("|---|---|" + "---:|" * len(builds))
    for i, (what, batch, tokens, cached) in enumerate(CASES):
        print(f"| {what} | {batch} x {tokens} (+{cached}) | " +
              " | ".join(f"{b['rows'][i][4]:.2f} / {b['rows'][i][5]:.2f}" for b in builds.values()) + " |")
    print("| Session load | | " + " | ".join(f"{b['load']:.0f}" for b in builds.values()) + " |")
    print("| Peak memory added, MB | | " + " | ".join(f"{b['memory']:.0f}" for b in builds.values()) + " |")


if __name__ == "__main__":
    main()
