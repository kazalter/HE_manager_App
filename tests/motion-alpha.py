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
            if "bounds" not in values:
                continue
            x, y, w, h = map(int, values["bounds"].split(","))
            if values.get("rotate") in ("90", "270", "true"):
                w, h = h, w
            n, v = measure(pixels[y:y+h, x:x+w])
            regions += 1
            edges += n
            violations += v
        yield [atlas.parent.name, name, int(pma), samples, over, regions, edges, violations]


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    args = parser.parse_args()
    output = Path("build/motion-audit/alpha-regions.csv")
    output.parent.mkdir(exist_ok=True, parents=True)
    with output.open("w", newline="", encoding="utf8") as file:
        writer = csv.writer(file)
        writer.writerow(["id", "page", "pma", "samples", "over", "regions", "edges", "violations"])
        for atlas in sorted((args.root / "skins").glob("*/character.atlas")):
            writer.writerows(inspect(atlas))
            file.flush()
