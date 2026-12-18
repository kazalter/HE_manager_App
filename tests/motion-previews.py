"""Build a private, versioned gallery from QA RGB captures. No upload or service writes."""
import argparse
import csv
import hashlib
import json
import re
import zipfile
from pathlib import Path

from PIL import Image, ImageOps

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("report", type=Path, help="Folder with motion-visual.py frames.csv")
parser.add_argument("--support", type=Path, help="Optional previously archived Unity UI bundles")
parser.add_argument("--output", default="previews-v1")
args = parser.parse_args()
if not re.fullmatch("[a-zA-Z0-9_-]+", args.output):
    parser.error("Invalid pack name")
out = Path("build/motion-v3") / args.output
out.mkdir(parents=True, exist_ok=True)
manifest = {"version": 1, "covers": {}, "backgrounds": {}}


def save(image, group, key):
    path = out / group / (key + ".jpg")
    path.parent.mkdir(exist_ok=True)
    image.convert("RGB").save(path, quality=89, optimize=True)
    manifest[group][key] = hashlib.sha256(path.read_bytes()).hexdigest()


with (args.report / "frames.csv").open(encoding="utf-8-sig", newline="") as stream:
    for row in csv.DictReader(stream):
        if row["kind"] != "idle":
            continue
        key = row["id"]
        if not re.fullmatch("[a-zA-Z0-9_-]{1,180}", key) or key in manifest["covers"]:
            raise ValueError("Invalid/duplicate cover ID")
        source = (args.report / row["path"]).resolve()
        if not source.is_relative_to(args.report.resolve()):
            raise ValueError("Capture outside run")
        with Image.open(source) as image:
            # Retain the actual outfit. Centre only the thumbnail on the measured detail.
            # The 3–97% span guards against a single remote effect moving the crop.
            w, h = image.size
            ratio = max(.52, min(1., max(float(row["w"]), float(row["h"])) * 1.12))
            width = round(w * ratio)
            height = min(h, round(width * 5 / 8))
            x = max(0, min(w - width, round(w * float(row["x"]) - width / 2)))
            y = max(0, min(h - height, round(h * float(row["y"]) - height / 2)))
            tile = image.crop((x, y, x + width, y + height)).resize((480, 300), Image.Resampling.LANCZOS)
            save(tile, "covers", key)
if not manifest["covers"]:
    parser.error("No idle captures")

if args.support:
    import UnityPy

    def sheet(index):
        data = (args.support / ("textures_bigs_uis_spineui_" + str(index))).read_bytes()
        start = data.find(b"UnityFS", 1)
        env = UnityPy.load(data[max(0, start):])
        textures = [entry.read() for entry in env.objects if entry.type.name == "Texture2D"]
        asset = next(t for t in textures if t.m_Name == f"bg_01_0{index}")
        return asset.image.convert("RGBA")

    street, foreground = sheet(1), sheet(2)
    save(ImageOps.contain(street, (1600, 900)), "backgrounds", "street")
    save(ImageOps.contain(Image.alpha_composite(street, foreground), (1600, 900)), "backgrounds", "yard")

tmp = out / "index.tmp"
tmp.write_text(json.dumps(manifest, indent=2, sort_keys=True), "utf8")
tmp.replace(out / "index.json")
with zipfile.ZipFile(out.with_suffix(".zip"), "w", compression=zipfile.ZIP_STORED) as pack:
    pack.write(out / "index.json", "index.json")
    for group in ("covers", "backgrounds"):
        for key in sorted(manifest[group]):
            path = out / group / (key + ".jpg")
            pack.write(path, path.relative_to(out).as_posix())
print("Covers", len(manifest["covers"]), "backgrounds", len(manifest["backgrounds"]),
      "bytes", sum(f.stat().st_size for f in out.rglob("*.jpg")))
