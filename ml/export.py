"""Export a trained run to LiteRT (.tflite) and check it reads the same as PyTorch.

Runs on Linux/macOS only (the LiteRT converter has no Windows wheels), e.g. WSL:
    ~/.venvs/meter-export/bin/python export.py [runs/<run>]

Model I/O for Android:
    input  float32 [1, 1, 32, 128]  grayscale cutout resized to 128x32, values 0..1
    output float32 [1, 32, 11]      per slice: P(blank), P(0) .. P(9)
Decode: argmax per slice, collapse repeats, drop blanks. Confidence of a digit
= its max probability; a frame is trusted only if every digit is confident.
"""
import sys
from pathlib import Path

import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F

import litert_torch
from ai_edge_litert.interpreter import Interpreter

from train import H, W, MeterReader, decode, load_split, to_tensor

ML = Path(__file__).resolve().parent


class WithProbs(nn.Module):
    def __init__(self, model):
        super().__init__()
        self.model = model

    def forward(self, x):
        return F.softmax(self.model(x), dim=1).permute(0, 2, 1)   # 1 x 32 x 11


def main():
    run = Path(sys.argv[1]) if len(sys.argv) > 1 else max((ML / "runs").glob("*/model.pt")).parent
    model = MeterReader()
    model.load_state_dict(torch.load(run / "model.pt", map_location="cpu"))
    wrapped = WithProbs(model).eval()

    out = run / "meter_reader.tflite"
    litert_torch.convert(wrapped, (torch.rand(1, 1, H, W),)).export(str(out))
    print(f"exported {out} ({out.stat().st_size / 1e6:.2f} MB)")

    interp = Interpreter(model_path=str(out))
    interp.allocate_tensors()
    inp, outp = interp.get_input_details()[0], interp.get_output_details()[0]
    print("input", inp["shape"], inp["dtype"].__name__, "| output", outp["shape"], outp["dtype"].__name__)

    for split in ("val", "test"):
        same = right = 0
        samples = load_split(split)
        for img, label, _ in samples:
            x = to_tensor(img)[None]
            interp.set_tensor(inp["index"], x.numpy())
            interp.invoke()
            lite = decode(torch.from_numpy(interp.get_tensor(outp["index"])).permute(0, 2, 1))[0]
            with torch.no_grad():
                ref = decode(model(x))[0]
            same += lite == ref
            right += lite == label
        print(f"{split}: litert == pytorch on {same}/{len(samples)}, correct {right}/{len(samples)}")


if __name__ == "__main__":
    main()
