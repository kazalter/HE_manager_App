"""Match already archived menu artwork to CfgMenuBg. Read-only, no ADB or network.
Without --output only emits the local audit. A new pack is created only if real images matched.
"""
import argparse
import csv
import hashlib
import io
import json
from pathlib import Path
import re
import zipfile

from PIL import Image

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("config", type=Path)
parser.add_argument("assets", type=Path, nargs="+")
parser.add_argument("--listing", type=Path, help="Optional previously recorded directory listing")
parser.add_argument("--output", help="New preview directory and ZIP under build/motion-v31")
parser.add_argument("--pack", type=Path, default=Path("build/motion-v3/previews-v1.zip"))
args = parser.parse_args()
root = Path("build/motion-v31")
root.mkdir(parents=True, exist_ok=True)
if any(not folder.is_dir() for folder in args.assets):
    parser.error("Missing local input folder")
names = {row.split()[-1] for row in args.listing.read_text("utf8").splitlines() if row.strip()} if args.listing else set()
records = {}
for row in args.config.read_text("utf-8-sig").splitlines():
    fields = dict(re.findall(r'''\["(name|sName|id)"\]=['"]?([^'",}]+)''', row))
    if not fields:
        continue
    idx = int(fields["id"])
    if idx in records or not 1 <= idx <= 33:
        raise ValueError("Duplicate or unsupported menu index")
    asset = fields["name"]
    if not re.fullmatch(r"(BGs|Plot)/bg_[0-9]+/[Bb][Gg](_[0-9]+)?[.](png|jpg)", asset):
        raise ValueError("Unexpected resource path")
    bundle = "textures_bigs_uis_" + asset.rsplit("/", 1)[0].replace("/", "_").lower()
    records[idx] = dict(key=f"menu_{idx:02}", name=fields["sName"], asset=asset, bundle=bundle,
                        listed=bundle in names if args.listing else "", status="missing")
if not records:
    parser.error("No menu items in config")


def find_texture(file, asset):
    if file.suffix.lower() in (".jpg", ".png"):
        with Image.open(file) as source:
            return source.convert("RGB")
    import UnityPy
    data = file.read_bytes()
    offset = data.find(b"UnityFS")
    if not 0 <= offset < 4096:
        raise ValueError("Unrecognized bundle, supply an extracted PNG or JPEG")
    env = UnityPy.load(data[offset:])
    expected = Path(asset).stem.lower()
    textures = [item.read() for item in env.objects if item.type.name == "Texture2D"]
    matched = [item for item in textures if item.m_Name.lower() == expected]
    if len(matched) != 1:
        raise ValueError("Ambiguous or missing texture")
    return matched[0].image.convert("RGB")


images = {}
for row in records.values():
    for folder in args.assets:
        base = folder.resolve()
        candidates = [base / row["asset"], base / row["bundle"]]
        file = next((f for f in candidates if f.is_file() and not f.is_symlink()
                     and f.resolve().is_relative_to(base)), None)
        if not file:
            continue
        image = find_texture(file, row["asset"])
        if image.width < 640 or image.height < 320 or image.width < image.height:
            row["status"] = "check dimensions"
            continue
        buffer = io.BytesIO()
        image.thumbnail((1600, 900), Image.Resampling.LANCZOS)
        image.save(buffer, "JPEG", quality=89, optimize=True)
        images[row["key"]] = buffer.getvalue()
        row["status"] = "ready"
        break
with (root / "menu-audit.csv").open("w", newline="", encoding="utf-8-sig") as out:
    writer = csv.DictWriter(out, fieldnames=list(next(iter(records.values()))))
    writer.writeheader()
    writer.writerows(records.values())
print("configured", len(records), "in listing", sum(r["listed"] is True for r in records.values()), "ready", len(images))

if args.output:
    if not re.fullmatch(r"[a-zA-Z0-9_-]+", args.output) or not images:
        parser.error("A new pack requires a valid output name and at least one matched menu image")
    target = root / args.output
    if target.exists() or target.with_suffix(".zip").exists():
        parser.error("Choose a new pack name")
    # Rebuild only declared image entries, never extract an arbitrary archive path.
    with zipfile.ZipFile(args.pack) as pack:
        doc = json.loads(pack.read("index.json"))
        if doc["version"] != 1:
            raise ValueError("Unsupported pack")
        entries = {}
        for group in ("covers", "backgrounds"):
            for key, digest in doc[group].items():
                if not re.fullmatch("[A-Za-z0-9_-]{1,180}", key):
                    raise ValueError("Invalid key")
                name = f"{group}/{key}.jpg"
                if pack.getinfo(name).file_size > 2 * 1024 * 1024:
                    raise ValueError("Image too large")
                entries[name] = pack.read(name)
                if hashlib.sha256(entries[name]).hexdigest() != digest:
                    raise ValueError("Source image checksum mismatch")
    for row in records.values():
        key = row["key"]
        if key not in images:
            continue
        entries[f"backgrounds/{key}.jpg"] = images[key]
        doc["backgrounds"][key] = hashlib.sha256(images[key]).hexdigest()
        doc.setdefault("backgroundNames", {})[key] = row["name"]
    entries["index.json"] = json.dumps(doc, ensure_ascii=False, sort_keys=True, indent=2).encode()
    if sum(map(len, entries.values())) + sum(120 + len(name)*2 for name in entries) > 40 * 1024 * 1024:
        raise ValueError("Combined pack exceeds the app's 40 MiB limit")
    target.mkdir()
    with zipfile.ZipFile(target.with_suffix(".zip"), "x") as pack:
        for name, data in entries.items():
            (target / name).parent.mkdir(exist_ok=True)
            (target / name).write_bytes(data)
            pack.writestr(name, data)
    print("Wrote", target.name)
