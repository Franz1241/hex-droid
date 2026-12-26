#!/usr/bin/env python3
"""ONNX builds against the PyTorch checkpoint (and, on a Mac with coremltools, the published Core ML packages).

    python parity.py HF_DIR OUT_DIR [--coreml] [--ggml LINGO_BINARY]

Every position of every sentence in sentences.tsv counts: that is what ranks a word or predicts the next one. The
cached path (prefix, then the rest over its KV cache) is compared as well, since it is the one a keyboard runs."""
import argparse, os, subprocess
from pathlib import Path

import numpy as np
import onnxruntime as ort
import torch

import lingo_model
from lingo_text import BOS, Tokenizer

HERE = Path(__file__).resolve().parent


def sentences():
    return [line.split("\t") for line in (HERE / "sentences.tsv").read_text("utf-8").splitlines()]


def session(path, threads=1, optimize=True):
    options = ort.SessionOptions()
    options.intra_op_num_threads = threads
    options.inter_op_num_threads = 1
    options.log_severity_level = 3
    return ort.InferenceSession(str(path), options, providers=["CPUExecutionProvider"])


EMPTY = np.zeros((8, 2, 1, 8, 0, 64), np.float32)


def report(name, pairs):
    diffs, one, three, overlap, kl, cosine = [], [], [], [], [], []
    for a, b in pairs:
        diffs.append(np.abs(a - b).ravel())
        cosine.append((a * b).sum(-1) / np.linalg.norm(a, axis=-1) / np.linalg.norm(b, axis=-1))
        ta, tb = np.argsort(-a, -1, kind="stable")[:, :3], np.argsort(-b, -1, kind="stable")[:, :3]
        one.append(ta[:, 0] == tb[:, 0])
        three.append((np.sort(ta, -1) == np.sort(tb, -1)).all(-1))
        overlap.append([len(set(x) & set(y)) / 3 for x, y in zip(ta, tb)])
        la = a - np.logaddexp.reduce(a, -1, keepdims=True)
        lb = b - np.logaddexp.reduce(b, -1, keepdims=True)
        kl.append((np.exp(la) * (la - lb)).sum(-1))
    d, c = np.concatenate(diffs), np.concatenate(cosine)
    print(f"| {name} | {d.max():.4f} | {d.mean():.4f} | {c.min():.6f} / {c.mean():.6f} | {100 * np.concatenate(one).mean():.2f}% | "
          f"{100 * np.concatenate(three).mean():.2f}% | {100 * np.concatenate(overlap).mean():.2f}% | {np.concatenate(kl).mean():.5f} |")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("hf", type=Path)
    parser.add_argument("out", type=Path)
    parser.add_argument("--coreml", action="store_true")
    parser.add_argument("--ggml", type=Path, help="ggml/'s desktop tool: also compares export_gguf.py's files, cached")
    args = parser.parse_args()
    tokenizer = Tokenizer(args.hf / "tokenizer_mobile.json")
    model = lingo_model.load(args.hf / "lingoboard_26m_weights.pt")
    ids = [[BOS] + tokenizer.encode(text) for _, text in sentences()]
    ids = [x[:lingo_model.MAX_LENGTH] for x in ids]
    with torch.no_grad():
        reference = [model(torch.tensor([x]), lingo_model.empty_cache())[0][0].numpy() for x in ids]
    print(f"{len(ids)} prompts, {sum(map(len, ids))} positions\n")
    print("| Build | max abs diff | mean abs diff | cosine min / mean | top-1 same | same top-3 set | top-3 overlap | mean KL (nats) |")
    print("|---|---:|---:|---:|---:|---:|---:|---:|")
    for path in sorted(args.out.glob("lingoboard-*.onnx")):
        run = session(path, os.cpu_count()).run
        plain, cached = [], []
        for x, ref in zip(ids, reference):
            x = np.array([x])
            plain.append((ref, run(["logits"], {"input_ids": x, "past": EMPTY})[0][0]))
            cut = max(1, x.shape[1] // 2)
            head, past = run(None, {"input_ids": x[:, :cut], "past": EMPTY})
            tail = run(["logits"], {"input_ids": np.repeat(x[:, cut:], 2, 0), "past": past})[0][1] if cut < x.shape[1] else head[0, :0]
            cached.append((ref, np.concatenate((head[0], tail))))
        report(path.stem.removeprefix("lingoboard-"), plain)
        report(path.stem.removeprefix("lingoboard-") + ", cached", cached)
    for path in sorted(args.out.glob("lingoboard-*.gguf")) if args.ggml else ():
        lines = "\n".join(" ".join(map(str, x)) for x in ids) + "\n"
        raw = subprocess.run([args.ggml, path, "4"], input=lines.encode(), check=True, capture_output=True).stdout
        logits = np.split(np.frombuffer(raw, np.float32).reshape(-1, 3072), np.cumsum([len(x) for x in ids])[:-1])
        report(f"ggml {path.stem.removeprefix('lingoboard-')}, cached", list(zip(reference, logits)))
    if args.coreml:
        import coremltools
        for variant in ("int8", "pal6"):
            core = coremltools.models.MLModel(str(args.hf / f"LingoBoardLM_v2_26m_{variant}.mlpackage"),
                                              compute_units=coremltools.ComputeUnit.CPU_ONLY)
            pairs = []
            for at in range(0, len(ids), 12):
                batch = np.zeros((12, 32), np.int32)
                for i, x in enumerate(ids[at:at + 12]):
                    batch[i, :len(x)] = x
                logits = core.predict({"input_ids": batch})["logits"].astype(np.float32)
                pairs += [(reference[at + i], logits[i, :len(x)]) for i, x in enumerate(ids[at:at + 12])]
            report(f"upstream Core ML {variant}", pairs)


if __name__ == "__main__":
    main()
