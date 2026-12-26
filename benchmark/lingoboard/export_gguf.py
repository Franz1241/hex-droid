#!/usr/bin/env python3
"""The checkpoint as GGUF for ggml/: one table for the embeddings and the output, as the network ties them.

    python export_gguf.py HF_DIR OUT_DIR"""
import argparse
from pathlib import Path

import gguf

import lingo_model

KINDS = {"q8_0": gguf.GGMLQuantizationType.Q8_0, "q5_0": gguf.GGMLQuantizationType.Q5_0, "q4_0": gguf.GGMLQuantizationType.Q4_0}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("hf", type=Path)
    parser.add_argument("out", type=Path)
    args = parser.parse_args()
    tensors = {k: v.numpy() for k, v in lingo_model.load(args.hf / "lingoboard_26m_weights.pt").state_dict().items() if k != "lm_head.weight"}
    for name, kind in KINDS.items():
        path = args.out / f"lingoboard-{name}.gguf"
        writer = gguf.GGUFWriter(str(path), "lingoboard")
        for key, value in tensors.items():
            if value.ndim == 2:
                writer.add_tensor(key, gguf.quants.quantize(value, kind), raw_dtype=kind)
            else:
                writer.add_tensor(key, value)
        writer.write_header_to_file()
        writer.write_kv_data_to_file()
        writer.write_tensors_to_file()
        writer.close()
        print(f"{path.stat().st_size / 1e6:.2f} MB  {path.name}")


if __name__ == "__main__":
    main()
