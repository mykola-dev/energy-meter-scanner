"""Train the meter reader: cutout image of the drum counter -> 5 digits.

Model: small fully-convolutional CRNN with CTC loss.
  CNN   - "eyes": stacked 3x3 filters turn pixels into stroke/shape features,
          pooling squeezes the height to 1, the width stays as a sequence of
          32 vertical slices of the image.
  1D conv head - "reader": looks at neighbouring slices (context) and says,
          for every slice, which symbol it sees: blank or 0..9.
  CTC   - the loss that lets us train from "51594" alone, without marking
          where each digit is. Decoding: take the best symbol per slice,
          collapse repeats, drop blanks: "--55-1--55-99--4" -> "51594".
No LSTM on purpose: conv-only models export cleanly to LiteRT and run fast.

Usage: python train.py [--epochs 300]
Output: runs/<timestamp>/ model.pt, errors.png (model vs label disagreements)
"""
import argparse
import csv
import random
import time
from pathlib import Path

import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F
from PIL import Image, ImageDraw, ImageFilter

ML = Path(__file__).resolve().parent
DATA = ML / "data"
H, W = 32, 128          # network input, grayscale
NUM_CLASSES = 11        # 0 = CTC blank, 1..10 = digits 0..9


# ---------------------------------------------------------------- model
def conv(cin, cout, k=3, p=1):
    return nn.Sequential(nn.Conv2d(cin, cout, k, padding=p, bias=False), nn.BatchNorm2d(cout), nn.ReLU(inplace=True))


class MeterReader(nn.Module):
    def __init__(self):
        super().__init__()
        self.cnn = nn.Sequential(
            conv(1, 32), nn.MaxPool2d(2),            # 16 x 64
            conv(32, 64), nn.MaxPool2d(2),           #  8 x 32
            conv(64, 128), conv(128, 128), nn.MaxPool2d((2, 1)),   # 4 x 32
            conv(128, 160), nn.MaxPool2d((2, 1)),   #  2 x 32
            conv(160, 160, k=(2, 1), p=0),           #  1 x 32  -> sequence of 32 slices
        )
        self.head = nn.Sequential(
            nn.Conv1d(160, 160, 3, padding=1), nn.ReLU(inplace=True), nn.Dropout(0.2),
            nn.Conv1d(160, NUM_CLASSES, 1),
        )

    def forward(self, x):                 # x: B x 1 x 32 x 128, values 0..1
        f = self.cnn(x).squeeze(2)        # B x 160 x 32
        return self.head(f)               # B x 11 x 32 logits (class per slice)


def decode(logits):
    """Greedy CTC decode: best class per slice, collapse repeats, drop blanks."""
    out = []
    for seq in logits.argmax(1).tolist():
        s, prev = [], 0
        for c in seq:
            if c != prev and c != 0:
                s.append(str(c - 1))
            prev = c
        out.append("".join(s))
    return out


# ---------------------------------------------------------------- data
def load_split(split):
    rows = [r for r in csv.DictReader((DATA / "labels.csv").open()) if r["split"] == split]
    return [(Image.open(DATA / "images" / r["file"]).convert("L"), r["label"], r["file"]) for r in rows]


def to_tensor(img):
    return torch.from_numpy(np.asarray(img.resize((W, H), Image.BILINEAR), dtype=np.float32) / 255.0)[None]


class Augment:
    """Random distortions so the model learns digits, not these exact 373 photos."""
    def __init__(self):
        from torchvision.transforms import v2 as T   # training only; export runs without torchvision
        self.affine = T.RandomAffine(degrees=3, translate=(0.02, 0.05), scale=(0.93, 1.07), shear=(-6, 6, -2, 2), fill=128)
        self.jitter = T.ColorJitter(brightness=0.45, contrast=0.45)

    def __call__(self, img):
        w, h = img.size
        # jitter the cutout borders like a hand-held framing would: sometimes the
        # red decimals are in, sometimes cut off; never cut into the 5 black digits
        l, r = random.uniform(-0.04, 0.04) * w, random.uniform(-0.04, 0.12) * w
        t, b = random.uniform(-0.08, 0.1) * h, random.uniform(-0.08, 0.1) * h
        img = img.crop((int(l), int(t), int(w - r), int(h - b)))
        img = self.jitter(self.affine(img))
        if random.random() < 0.3:
            img = img.filter(ImageFilter.GaussianBlur(random.uniform(0.3, 1.2)))
        x = to_tensor(img)
        if random.random() < 0.3:
            x = (x + torch.randn_like(x) * random.uniform(0.01, 0.06)).clamp(0, 1)
        return x


def batches(samples, bs, augment=None, shuffle=False):
    idx = list(range(len(samples)))
    if shuffle:
        random.shuffle(idx)
    for i in range(0, len(idx), bs):
        chunk = [samples[j] for j in idx[i:i + bs]]
        x = torch.stack([augment(img) if augment else to_tensor(img) for img, _, _ in chunk])
        yield x, [lab for _, lab, _ in chunk], [f for _, _, f in chunk]


# ---------------------------------------------------------------- train / eval
@torch.no_grad()
def evaluate(model, samples, dev):
    model.eval()
    preds, labels, files = [], [], []
    for x, y, f in batches(samples, 128):
        preds += decode(model(x.to(dev)).cpu())
        labels += y
        files += f
    acc = sum(p == l for p, l in zip(preds, labels)) / max(len(labels), 1)
    digit_acc = np.mean([sum(a == b for a, b in zip(p.ljust(5), l)) / 5 for p, l in zip(preds, labels)])
    return acc, digit_acc, list(zip(files, labels, preds))


def error_sheet(rows, path):
    if not rows:
        return
    cell = (320, 80)
    sheet = Image.new("RGB", (2 * cell[0], -(-len(rows) // 2) * cell[1]), "white")
    d = ImageDraw.Draw(sheet)
    for n, (split, f, lab, pred) in enumerate(rows):
        x, y = n % 2 * cell[0], n // 2 * cell[1]
        img = Image.open(DATA / "images" / f).convert("RGB")
        img.thumbnail((cell[0] - 10, cell[1] - 24))
        sheet.paste(img, (x + 5, y + 3))
        d.text((x + 5, y + cell[1] - 20), f"{split}  label {lab}  model {pred or '-'}  {f[:-4]}", fill="red")
    sheet.save(path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--epochs", type=int, default=300)
    ap.add_argument("--bs", type=int, default=32)
    ap.add_argument("--lr", type=float, default=2e-3)
    args = ap.parse_args()

    torch.manual_seed(0); random.seed(0)
    dev = "cuda" if torch.cuda.is_available() else "cpu"
    train, val, test = load_split("train"), load_split("val"), load_split("test")
    run = ML / "runs" / time.strftime("%Y%m%d-%H%M%S")
    run.mkdir(parents=True)

    model = MeterReader().to(dev)
    params = sum(p.numel() for p in model.parameters())
    print(f"device {dev} | train {len(train)} val {len(val)} test {len(test)} | "
          f"params {params:,} (~{params * 4 / 1e6:.1f} MB float32, ~{params / 1e6:.2f} MB int8)")

    steps = args.epochs * -(-len(train) // args.bs)
    opt = torch.optim.AdamW(model.parameters(), lr=args.lr, weight_decay=1e-4)
    sched = torch.optim.lr_scheduler.OneCycleLR(opt, max_lr=args.lr, total_steps=steps)
    ctc = nn.CTCLoss(blank=0, zero_infinity=True)
    aug = Augment()

    best, t0 = (-1, -1), time.time()
    for epoch in range(1, args.epochs + 1):
        model.train()
        losses = []
        for x, y, _ in batches(train, args.bs, aug, shuffle=True):
            logits = model(x.to(dev))                                   # B x C x T
            log_probs = F.log_softmax(logits, 1).permute(2, 0, 1)      # T x B x C for CTCLoss
            targets = torch.tensor([int(c) + 1 for s in y for c in s])
            loss = ctc(log_probs, targets,
                       torch.full((len(y),), log_probs.size(0), dtype=torch.long),
                       torch.tensor([len(s) for s in y]))
            opt.zero_grad()
            loss.backward()
            opt.step()
            sched.step()
            losses.append(loss.item())
        if epoch % 10 == 0 or epoch == args.epochs:
            acc, dacc, _ = evaluate(model, val, dev)
            mark = ""
            if (acc, dacc) > best:
                best = (acc, dacc)
                torch.save(model.state_dict(), run / "model.pt")
                mark = "  <- best"
            print(f"epoch {epoch:4d}  loss {np.mean(losses):.4f}  val: number {acc:6.1%}  digit {dacc:6.1%}"
                  f"  ({time.time() - t0:.0f}s){mark}")

    model.load_state_dict(torch.load(run / "model.pt"))
    errors = []
    for name, samples in (("train", train), ("val", val), ("test", test)):
        acc, dacc, res = evaluate(model, samples, dev)
        print(f"{name:5s}  number {acc:6.1%}  digit {dacc:6.1%}  wrong {sum(p != l for _, l, p in res)}")
        errors += [(name, f, l, p) for f, l, p in res if p != l]
    error_sheet(errors, run / "errors.png")

    # rough speed check: one frame at a time on this PC's CPU
    cpu = MeterReader().eval()
    cpu.load_state_dict(torch.load(run / "model.pt", map_location="cpu"))
    x = torch.rand(1, 1, H, W)
    with torch.no_grad():
        for _ in range(10):
            cpu(x)
        t = time.perf_counter()
        for _ in range(200):
            cpu(x)
    print(f"cpu inference: {(time.perf_counter() - t) / 200 * 1000:.2f} ms/frame | saved {run}")


if __name__ == "__main__":
    main()
