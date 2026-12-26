#!/usr/bin/env python3
"""Downloads the pinned Lingoboard snapshot and checks every file's SHA-256 (standard library only).

    python3 benchmark/lingoboard/download.py HF_DIR [--coreml]

HF_DIR should be new, empty and outside the repo. --coreml also fetches the two Core ML packages, which only
parity.py's macOS cross-check needs. The hashes are the ones measured when this port was made; they equal upstream's
SHA256SUMS.txt except README.md, which upstream edited without updating its list."""
import argparse, hashlib, urllib.request
from pathlib import Path

REVISION = "f5c09450d3ac7cea9cf0723a1c74b0d05ed8ba67"
BASE = f"https://huggingface.co/carneasado/lingoboard-26m/resolve/{REVISION}/"
CORE = {
    "config.json": "a45bc2b0f61f39410033da251476abfc007f27f79049a4d5bfc1716f24b0afe8",
    "README.md": "e3424fa2614eb2c066b6a355df698229e94a6ec965f843023fe8377bf7d70647",
    "tokenizer.json": "0f1bfab99584add74845ad51066bae2c5a8dacfb418c2e39a1d756bde20f95cf",
    "tokenizer_mobile.json": "f3a87a7f91807320920aa5e4545f9ef03422e506d15bb3a16ebb923e3dfdd16f",
    "lingoboard_vocab.lbtrie": "ff72355243d132b7f3696a91791b4aa55666507f9382e3250067b9494b4774e5",
    "lingoboard_26m_weights.pt": "95e66b11952c539c81b967c8e575da83a1caf7aba72105cfff8ce159e67c1932",
}
COREML = {
    "LingoBoardLM_v2_26m_int8.mlpackage/Manifest.json": "d34d3d5a2b081de20eae61a15dd1aca4795d65dd340a5277e855ab5d4e46c321",
    "LingoBoardLM_v2_26m_int8.mlpackage/Data/com.apple.CoreML/model.mlmodel": "d06f9fe060e4331d189535f5d561c101e94e9858169fecb0eab558328a66beb3",
    "LingoBoardLM_v2_26m_int8.mlpackage/Data/com.apple.CoreML/weights/weight.bin": "4a44a772dc1ebc5e51ee098c9224d0dc1a142a81506623bd4c1428524184c9a4",
    "LingoBoardLM_v2_26m_pal6.mlpackage/Manifest.json": "78ecf1358d989ee8a72ce21ee502126edcac5000c0e57df6e6969931aafb1caf",
    "LingoBoardLM_v2_26m_pal6.mlpackage/Data/com.apple.CoreML/model.mlmodel": "6135e3d8074908129e3e9e535916181a0e89b61b4c64792e87c64a4a8b5fd915",
    "LingoBoardLM_v2_26m_pal6.mlpackage/Data/com.apple.CoreML/weights/weight.bin": "b928bc08704f361d493721dc125aa270ae609d7143b50eee18ba3905553ffdef",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", type=Path)
    parser.add_argument("--coreml", action="store_true")
    args = parser.parse_args()
    for name, expected in {**CORE, **(COREML if args.coreml else {})}.items():
        path = args.out / name
        if not path.is_file():
            path.parent.mkdir(parents=True, exist_ok=True)
            partial = path.with_name(path.name + ".part")
            with urllib.request.urlopen(BASE + name) as response, open(partial, "wb") as file:
                while chunk := response.read(1 << 20):
                    file.write(chunk)
            partial.rename(path)
        actual = hashlib.sha256(path.read_bytes()).hexdigest()
        if actual != expected:
            raise SystemExit(f"{name}: SHA-256 {actual}, expected {expected}")
        print("ok", name)


if __name__ == "__main__":
    main()
