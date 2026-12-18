"""Check Spine atlas PMA tags against texels. Reads local assets, writes numbers only.

Requires Pillow and NumPy. The RGB<=alpha inequality can disprove PMA, never prove
that a particular material or blend mode looks correct on a device.
"""
import argparse
import csv
from pathlib import Path
import re

import numpy as np
from PIL import Image


def measure(pixels):
    # Ignore quantisation near transparent/opaque. Allow small compression errors.
    edge = pixels[(pixels[:, :, 3] > 8) & (pixels[:, :, 3] < 247)]
    return len(edge), int((edge[:, :3].max(axis=1) > edge[:, 3].astype("int16") + 5).sum())


def inspect(atlas):
    for page in re.split(r"\n\s*\n", atlas.read_text(encoding="utf-8-sig").strip()):
        name, *lines = page.splitlines()
        path = (atlas.parent / name).resolve()
        if path.parent != atlas.parent.resolve() or path.suffix.lower() != ".png":
            raise ValueError("Unexpected atlas page")
        pma = bool(re.search(r"(?m)^\s*pma:\s*true\s*$", page))
        with Image.open(path) as image:
            pixels = np.asarray(image.convert("RGBA"))
        size = re.search(r"(?m)^\s*size:\s*(\d+)\s*,\s*(\d+)", page)
        logical_w, logical_h = map(int, size.groups()) if size else image.size
        sx, sy = image.width / logical_w, image.height / logical_h
        samples, over = measure(pixels[::7, ::7])
        regions = edges = violations = 0
        for i, line in enumerate(lines):
            if ":" in line or not re.search(r"eye|mouth|(?:^|_)(?:yan|zui)(?:_|$)", line, re.I):
                continue
            values = {}
            for field in lines[i + 1:i + 9]:
                key, sep, value = field.partition(":")
                if not sep:
                    break
                values[key.strip()] = value.strip()
            if "xy" in values and "size" in values:
                values["bounds"] = values["xy"] + "," + values["size"]
            if "bounds" not in values:
                continue
            x, y, w, h = map(int, values["bounds"].split(","))
            if values.get("rotate") in ("90", "270", "true"):
                w, h = h, w
            # Texture UVs are normalized by the logical atlas page, not the decoded PNG.
            x0, x1 = round(x * sx), round((x + w) * sx)
            y0, y1 = round(y * sy), round((y + h) * sy)
            n, v = measure(pixels[y0:y1, x0:x1])
            regions += 1
            edges += n
            violations += v
        yield [atlas.parent.name, name, int(pma), samples, over, regions, edges, violations, logical_w, logical_h, image.width, image.height]


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    args = parser.parse_args()
    output = Path("build/motion-v3/alpha-regions.csv")
    output.parent.mkdir(exist_ok=True, parents=True)
    with output.open("w", newline="", encoding="utf8") as file:
        writer = csv.writer(file)
        writer.writerow(["id", "page", "pma", "samples", "over", "regions", "edges", "violations", "atlasW", "atlasH", "pngW", "pngH"])
        for atlas in sorted((args.root / "skins").glob("*/character.atlas")):
            writer.writerows(inspect(atlas))
            file.flush()
