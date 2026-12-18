"""Build the labeled dataset from the Firebase export.

Label = the 5 black (integer) drum digits. Anyline sometimes also read the red
decimal drums (50587.8), the integer part is still the black digits.

No monotonic sanity check: two different meters were scanned over the years,
readings interleave. Label errors are found after training instead (samples
where the model disagrees with the label). Corrections go to
data/labels_override.csv (file,label or file,DROP).

Output: data/labels.csv (file,label,timestamp,split,flag)
"""
import csv
import json
import random
from pathlib import Path

from PIL import Image, ImageDraw

ML = Path(__file__).resolve().parent
DATA = ML / "data"
DIGITS = 5
SEED = 42


def contact_sheet(rows, path, cols=4, cell=(300, 90)):
    if not rows:
        return
    sheet = Image.new("RGB", (cols * cell[0], -(-len(rows) // cols) * cell[1]), "white")
    draw = ImageDraw.Draw(sheet)
    for n, r in enumerate(rows):
        x, y = n % cols * cell[0], n // cols * cell[1]
        img = Image.open(DATA / "images" / r["file"]).convert("RGB")
        img.thumbnail((cell[0] - 10, cell[1] - 28))
        sheet.paste(img, (x + 5, y + 4))
        draw.text((x + 5, y + cell[1] - 22), f"{r['label']}  {r['file'][:-4]}", fill="red")
    sheet.save(path)


def main():
    snaps = sorted(json.loads((DATA / "snapshots.json").read_text()).values(), key=lambda s: s["timestamp"])
    rows = []
    for s in snaps:
        f = f"{s['timestamp']}.jpg"
        if s.get("image") and (DATA / "images" / f).exists():
            rows.append({"file": f, "label": str(int(s["value"])).zfill(DIGITS), "timestamp": s["timestamp"], "flag": ""})

    override = DATA / "labels_override.csv"
    if override.exists():
        for f, label in csv.reader(override.open()):
            for r in rows:
                if r["file"] == f:
                    r["label"], r["flag"] = (label, "dropped") if label == "DROP" else (label.zfill(DIGITS), "fixed")
    rows = [r for r in rows if r["flag"] != "dropped"]

    # random split, fixed seed: test is the untouched final exam
    # split by day, not by photo: same-day rescans are near-duplicates and would
    # leak between train and test (inflated accuracy). Test = untouched final exam.
    day = lambda r: r["timestamp"] // 86_400_000
    days = sorted({day(r) for r in rows})
    random.Random(SEED).shuffle(days)
    n = len(rows)
    split_of, seen = {}, 0
    for d in days:
        split_of[d] = "test" if seen < n * 0.15 else "val" if seen < n * 0.30 else "train"
        seen += sum(day(r) == d for r in rows)
    for r in rows:
        r["split"] = split_of[day(r)]

    with (DATA / "labels.csv").open("w", newline="") as fh:
        w = csv.DictWriter(fh, ["file", "label", "timestamp", "split", "flag"])
        w.writeheader()
        w.writerows(rows)

    by_split = {s: sum(r["split"] == s for r in rows) for s in ("train", "val", "test")}
    print(f"samples: {n} {by_split}")


if __name__ == "__main__":
    main()
