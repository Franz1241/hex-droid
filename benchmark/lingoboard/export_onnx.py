#!/usr/bin/env python3
"""Exports the checkpoint to ONNX (opset 18, dynamic batch, time and past) and makes the smaller builds.

    python export_onnx.py HF_DIR OUT_DIR

One graph serves both steps, so a phone keeps one copy of the weights:
  prefix      input_ids [1, P], past [8, 2, 1, 8, 0, 64]  -> logits, present: once per word, after its space
  candidates  input_ids [B, T], past = the prefix's present -> logits: once per set of candidates
`past` has batch 1 always: the graph repeats it for every candidate. P + T is at most 32."""
import argparse, hashlib, logging, shutil, tempfile
from pathlib import Path

import numpy as np
import onnx
import torch
from onnx import numpy_helper
from onnxruntime.quantization import QuantType, quantize_dynamic
from onnxruntime.quantization.matmul_nbits_quantizer import DefaultWeightOnlyQuantConfig, MatMulNBitsQuantizer

import lingo_model
from lingo_text import Tokenizer, Trie


class Broadcast(torch.nn.Module):
    def __init__(self, model):
        super().__init__()
        self.model = model

    def forward(self, input_ids, past):
        return self.model(input_ids, past.expand(-1, -1, input_ids.shape[0], -1, -1, -1))


def export(hf, path):
    model = Broadcast(lingo_model.load(hf / "lingoboard_26m_weights.pt"))
    ids, past = torch.zeros(3, 4, dtype=torch.long), torch.zeros(8, 2, 1, 8, 6, 64)
    batch, time, before = torch.export.Dim("batch"), torch.export.Dim("time"), torch.export.Dim("past_time")
    program = torch.onnx.export(model, (ids, past), dynamo=True, opset_version=18, optimize=True,
                                input_names=["input_ids", "past"], output_names=["logits", "present"],
                                dynamic_shapes=({0: batch, 1: time}, {4: before}))
    program.save(str(path), external_data=False)
    onnx.checker.check_model(str(path))


def halves(source, target):
    """fp32 weights stored as fp16 and cast back when the session loads: half the file, fp32 kernels and memory."""
    model = onnx.load(str(source))
    casts = []
    for tensor in list(model.graph.initializer):
        if tensor.data_type != onnx.TensorProto.FLOAT or np.prod(tensor.dims) < 1024:
            continue
        small = numpy_helper.from_array(numpy_helper.to_array(tensor).astype(np.float16), tensor.name + "_fp16")
        casts.append(onnx.helper.make_node("Cast", [small.name], [tensor.name], to=onnx.TensorProto.FLOAT))
        model.graph.initializer.remove(tensor)
        model.graph.initializer.append(small)
    for node in reversed(casts):
        model.graph.node.insert(0, node)
    onnx.save(model, str(target))


def nbits(source, target, bits):
    """Weight-only blocks of 32 (MatMulNBits, computed in int8); the embedding table is int8 as in the plain int8 build."""
    with tempfile.TemporaryDirectory() as scratch:
        quantize_dynamic(str(source), f"{scratch}/gather.onnx", weight_type=QuantType.QInt8, op_types_to_quantize=["Gather"])
        model = onnx.load(f"{scratch}/gather.onnx")
    config = DefaultWeightOnlyQuantConfig(block_size=32, is_symmetric=True, accuracy_level=4, bits=bits)
    quantizer = MatMulNBitsQuantizer(model, algo_config=config)
    quantizer.process()
    quantizer.model.save_model_to_file(str(target), False)


def main():
    logging.disable(logging.INFO)
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("hf", type=Path)
    parser.add_argument("out", type=Path)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    full = args.out / "lingoboard-fp32.onnx"
    export(args.hf, full)
    quantize_dynamic(str(full), str(args.out / "lingoboard-int8.onnx"), weight_type=QuantType.QInt8, per_channel=True,
                     op_types_to_quantize=["MatMul", "Gather"], extra_options={"MatMulConstBOnly": True})
    halves(full, args.out / "lingoboard-fp16-weights.onnx")
    for bits in (8, 4):
        nbits(full, args.out / f"lingoboard-w{bits}.onnx", bits)
    for name in ("tokenizer_mobile.json", "lingoboard_vocab.lbtrie"):
        shutil.copyfile(args.hf / name, args.out / name)
    names = sorted(p for p in args.out.iterdir() if p.is_file() and p.name != "SHA256SUMS")
    lines = [f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}" for p in names]
    (args.out / "SHA256SUMS").write_text("\n".join(lines) + "\n")
    for p in names:
        print(f"{p.stat().st_size / 1e6:8.2f} MB  {p.name}")
    ops = sorted({n.op_type for n in onnx.load(str(args.out / "lingoboard-int8.onnx")).graph.node})
    print("int8 ops:", ", ".join(ops))


if __name__ == "__main__":
    main()
