"""Summarize QA framebuffer readbacks locally. Requires Pillow and NumPy."""
import argparse
import csv
import html
import json
import re
from collections import Counter
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw


def metrics(image, cut):
    # RGB has already been blended over the player's background. The alpha channel
    # is diagnostic (additive and straight-alpha slots do not encode coverage).
    a = np.asarray(image)[::2, ::2].astype(np.int16)
    rgb = a[:, :, :3]
    clear = 153 if cut else [10, 12, 17]
    occupied = np.abs(rgb - clear).max(axis=2) > 5
    luma = (rgb @ [2, 5, 1]) / 8.
    detail = np.minimum(64, np.abs(np.diff(luma, axis=0, prepend=luma[:1])) +
                       np.abs(np.diff(luma, axis=1, prepend=luma[:, :1])))
    detail[detail < 9] = 0

    def axis(profile):
        s = np.cumsum(profile)
        if not s[-1]:
            return 0., 0.
        lo, hi = np.searchsorted(s, [.03 * s[-1], .97 * s[-1]]) / len(s)
        return round(float(np.average(np.arange(len(s)) + .5, weights=profile) / len(s)), 3), round(hi-lo, 3)

    x, w = axis(detail.sum(0))
    y, h = axis(detail.sum(1))
    dark = (rgb.max(2) <= 22)
    blank = ~occupied | dark
    rows, cols = blank.mean(1) > .99, blank.mean(0) > .99
    bars = [round(float(np.cumprod(p).mean()), 3) for p in (cols, rows, cols[::-1], rows[::-1])]
    flags = []
    if cut:
        if occupied.mean() < .03:
            flags.append("weak-cut")
    else:
        if dark.mean() > .88 or detail.mean() < .5:
            flags.append("low-detail")
        if (a[:, :, 3] > 20).mean() < .12:
            flags.append("low-alpha")
        if min(w, h) < .25 or w * h < .21:
            flags.append("small-detail")
        if abs(x - .5) > .18 or abs(y - .5) > .18:
            flags.append("off-centre")
        if max(bars) > .28:
            flags.append("margin")
        if max((detail[:, :3].mean(), detail[:, -3:].mean(),
                detail[:3].mean(), detail[-3:].mean())) > 19:
            flags.append("edge-detail")
    return dict(x=x, y=y, w=w, h=h, bars=bars, detail=round(detail.mean(), 2),
                changed=round(occupied.mean(), 4), alpha=round((a[:, :, 3] > 20).mean(), 4),
                flags=flags)


def sheets(out, name, records):
    for offset in range(0, len(records), 30):
        subset = records[offset:offset+30]
        sheet = Image.new("RGB", (1200, ((len(subset)+4)//5)*190), "#131820")
        draw = ImageDraw.Draw(sheet)
        for j, row in enumerate(subset):
            x, y = j % 5 * 240, j // 5 * 190
            with Image.open(out / row["path"]) as raw:
                im = raw.convert("RGB")
                im.thumbnail((236, 158))
                sheet.paste(im, (x+(240-im.width)//2, y))
            label = re.sub(r"prefabs_spine_|textures_bigs_character_|_spine$|_draw$", "", row["id"])
            draw.text((x+4, y+159), label[:40], fill="#ebebeb")
            draw.text((x+4, y+172), row["clip"][:21]+" "+",".join(row["flags"])[:22],
                      fill="#ffb887" if row["flags"] else "#82c8ce")
        sheet.save(out / f"{name}-{offset//30+1:02}.jpg", quality=90)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("run", help="Same --output as motion-sweep.py")
    p.add_argument("--portrait", action="store_true")
    p.add_argument("--compare", help="Optional prior QA run")
    p.add_argument("--base", help="Include unchanged scenes from this run, marking the source of each frame")
    args = p.parse_args()
    if not all(re.fullmatch("[a-zA-Z0-9_-]+", key) for key in [args.run, args.compare or "none", args.base or "none"]):
        p.error("Invalid run")
    suffix = "-portrait" if args.portrait else "-visual"
    root = Path("build/motion-v3")
    out = root / (args.run + suffix)
    rows, counts = [], Counter()
    (out / "rgb").mkdir(exist_ok=True)
    for direction in ("", "-forward"):
        sources = [root / (run + direction + suffix) for run in [args.base, args.run] if run]
        files = {file.parent.name: file for src in sources for file in src.glob("*/frames.json")}
        for key, file in sorted(files.items()):
            meta = json.loads(file.read_text("utf8"))
            if meta["id"] != key or not re.fullmatch("[A-Za-z0-9_-]+", key):
                raise ValueError("Invalid frame ID")
            before = None
            for frame in meta["frames"]:
                if not re.fullmatch(r"[0-9]+[.]png", frame["file"]):
                    raise ValueError("Invalid capture filename")
                path = file.parent / frame["file"]
                kind = frame["kind"]
                counts[kind] += 1
                with Image.open(path) as raw:
                    values = metrics(raw, kind in ("forward", "back"))
                    rgb = raw.convert("RGB")
                # PNG alpha is a diagnostic channel. Do not let the HTML viewer multiply RGB again.
                preview = Path("rgb") / (meta["id"] + "-" + frame["file"])
                rgb.save(out / preview, compress_level=1)
                row = dict(id=meta["id"], path=preview.as_posix(), source=file.parents[1].name,
                           pma=meta["pma"], tint=meta["tint"], **frame, **values)
                if kind == "single":
                    diff = np.abs(np.asarray(rgb, dtype=np.int16) - np.asarray(previous)).max(2)
                    row["tintPixels"] = int((diff > 5).sum())
                if kind == "idle":
                    before = row
                    if args.compare and file.parents[1] == out:
                        ref = root / (args.compare + suffix) / row["id"] / "frames.json"
                        if ref.exists() and json.loads(ref.read_text("utf8"))["frames"][0] == frame:
                            with Image.open(ref.parent / frame["file"]) as old:
                                diff = np.abs(np.asarray(rgb, dtype=np.int16) - np.asarray(old.convert("RGB")))
                                row["delta"] = round(float((diff.max(2) > 8).mean()), 4)
                                if row["delta"] > .001:
                                    old_file = Path("rgb") / (row["id"] + "-before.png")
                                    old.convert("RGB").save(out / old_file, compress_level=1)
                                    row["before"] = old_file.as_posix()
                elif before and kind != "single" and row["detail"] < .25 * before["detail"]:
                    row["flags"].append("detail-loss")
                previous = rgb
                rows.append(row)
    if not rows:
        raise SystemExit("No QA frames")
    with (out / "frames.csv").open("w", encoding="utf-8-sig", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(dict.fromkeys(k for r in rows for k in r)))
        writer.writeheader()
        writer.writerows(rows)
    flagged = [row for row in rows if row["flags"] and row["kind"] != "single"]
    for name, sample in [("review", flagged), ("all", rows),
                         ("idle", [row for row in rows if row["kind"] == "idle"])]:
        sheets(out, name, sample)
    with (out / "index.html").open("w", encoding="utf8") as index:
        index.write("""<!doctype html><html lang=zh-CN><meta charset=utf-8>
<meta name=viewport content="width=device-width,initial-scale=1"><title>HE Viewer · 画面复查</title>
<style>
*{box-sizing:border-box}body{background:#10151d;color:#edf2f9;font:14px system-ui;margin:0}
header{position:sticky;top:0;background:#10151df7;padding:14px 18px;border-bottom:1px solid #344155}
nav{display:flex;gap:16px;align-items:center;flex-wrap:wrap}h2{font-size:19px;margin:0 0 12px}
input,select{padding:8px;font:inherit;border:1px solid #405065;background:#182435;color:inherit;border-radius:6px}
main{padding:15px;display:grid;grid-template-columns:repeat(auto-fill,minmax(min(310px,100%),1fr));gap:20px 14px}
figure{margin:0;overflow-wrap:anywhere}figcaption{line-height:1.55}img{width:100%;aspect-ratio:3/2;object-fit:contain}
b{color:#ffc48a}a,output{color:#82e6cc}small{color:#b5c1d1}label{cursor:pointer}
</style><header>""")
        index.write(f'<h2>HE Viewer · {len(rows)} 帧 · {len(flagged)} 帧待复查</h2>')
        index.write('<nav><input type=search id=q placeholder="编号 / 动作 / 异常"><select id=kind aria-label="帧类型">'
                    '<option value="">全部类型</option>')
        for key, label in [("idle", "待机"), ("intro", "入场"), ("alternate", "其他待机"), ("clip", "动作"),
                           ("forward", "正向交接"), ("back", "反向交接"), ("single", "单色对照")]:
            if counts[key]:
                index.write(f'<option value="{key}">{label} · {counts[key]}</option>')
        index.write('</select><label><input type=checkbox id=flag>只看待复查</label>'
                    '<label><input type=checkbox id=changed>有前后对照</label><output></output></nav></header><main>')
        for row in rows:
            title = html.escape(f'{row["id"]} · {row["kind"]} / {row["clip"]} · {row["seconds"]:.3f}s')
            link = html.escape(row["path"], quote=True)
            ref = html.escape(row.get("before", ""), quote=True)
            badge = f'<a href="{ref}">调整前</a> · ' if ref else ""
            # Single-colour controls are comparisons only. Match the review contact sheets.
            flags = [] if row["kind"] == "single" else row["flags"]
            index.write(f'<figure data-kind="{html.escape(row["kind"], quote=True)}" data-review="{int(bool(flags))}" '
                        f'data-compare="{int(bool(ref))}"><a href="{link}"><img loading=lazy src="{link}" alt="{title}"></a>'
                        f'<figcaption>{title}<br>{badge}<small>{html.escape(row["source"])}</small><br>'
                        f'<b>{html.escape(", ".join(flags))}</b></figcaption></figure>')
        index.write("""</main><script>
const get = id => document.getElementById(id);
const items = [...document.querySelectorAll('figure')].map(f => [f, f.textContent.toLowerCase()]);
function filterRows() {
  let visible = 0;
  const query = get('q').value.trim().toLowerCase(), kind = get('kind').value;
  for (let [f, text] of items) {
    f.hidden = (get('flag').checked && f.dataset.review !== '1') ||
               (get('changed').checked && f.dataset.compare !== '1') ||
               (kind && f.dataset.kind !== kind) || !text.includes(query);
    if (!f.hidden) visible++;
  }
  document.querySelector('output').textContent = '显示 ' + visible + ' 帧';
}
document.querySelector('nav').addEventListener('input', filterRows);
filterRows();
</script></html>""")
    print(counts, len(flagged), Counter(f for row in flagged for f in row["flags"]))


if __name__ == "__main__":
    main()
