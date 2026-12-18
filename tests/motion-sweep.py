"""Release QA only. Inspect the GL output of each installed dynamic outfit, optional fixed-pose GPU capture."""
import argparse
import json
import re
import subprocess
import time
from pathlib import Path

p = argparse.ArgumentParser()
p.add_argument("serial")
p.add_argument("root", type=Path)
p.add_argument("--output", default="sweep")
p.add_argument("--cuts", action="store_true", help="Also sample cut assets at startup")
p.add_argument("--bridge", choices=("forward", "back"), help="Only measure cut handoffs")
p.add_argument("--visual", action="store_true", help="Pull QA-only frame probes via adb")
p.add_argument("--all-clips", action="store_true", help="With --visual, include each clip at the middle pose")
p.add_argument("--portrait", action="store_true", help="Render a phone-shaped framebuffer")
p.add_argument("--only", help="Regex on IDs")
args = p.parse_args()
if args.visual and (args.cuts or args.bridge == "back"):
    p.error("Visual sweep uses a separate --bridge forward pass capturing both directions")
pkg = "com.hemanager.viewer.qa"


def shell(cmd):
    return subprocess.check_output(["adb", "-s", args.serial, "shell", cmd],
                                   encoding="utf8", errors="replace", timeout=35).strip()


if (shell("getprop ro.product.model"), shell("getprop ro.product.device")) != ("25032RP42C", "jinghu"):
    raise SystemExit("Wrong device")
if not re.fullmatch("[a-zA-Z0-9_-]+", args.output):
    p.error("Invalid output")
suffix = "-" + args.bridge if args.bridge else ""
if args.visual:
    suffix += "-portrait" if args.portrait else "-visual"
    folder = Path("build/motion-v3") / (args.output + suffix)
    folder.mkdir(parents=True, exist_ok=True)
out = Path("build/motion-v3" if args.visual else "build/motion-audit") / (args.output + suffix + ".jsonl")
out.parent.mkdir(parents=True, exist_ok=True)
done = set()
if out.exists():
    done = {json.loads(s)["id"] for s in out.read_text().splitlines()}
cuts = {r["id"] for r in json.loads((args.root / "catalog.json").read_text("utf-8-sig")) if r.get("transition")}
ids = sorted(f.name for f in (args.root / "skins").iterdir()
             if (not args.only or re.search(args.only, f.name)) and f.name not in done and (f.name in cuts if args.bridge else args.cuts or f.name not in cuts)
             and re.fullmatch("[A-Za-z0-9_-]{1,180}", f.name) and (f / "character.atlas").is_file())
for start in range(0, len(ids), 32):
    batch = ids[start:start+32]
    cmd = f"am start -W -S -n {pkg}/com.hemanager.motion.BenchmarkActivity --es mode sweep --es skin {batch[0]}"
    if args.visual:
        cmd += " --ez visual true"
        if args.all_clips:
            cmd += " --ez allClips true"
        if args.portrait:
            cmd += " --ez portrait true"
        if args.bridge:
            cmd += " --ez cut true"
    elif args.bridge:
        cmd += " --es bridge " + args.bridge
    if len(batch) > 1:
        cmd += " --es batch " + ",".join(batch[1:])
    if "Status: ok" not in shell(cmd):
        raise RuntimeError("launch failed")
    pid = shell("pidof " + pkg)
    if not pid.isdigit():
        raise RuntimeError("Missing QA process")
    last = time.monotonic()
    while True:
        log = shell(f"logcat -d --pid={pid} -v raw -t 12000 -s HEAudit:I")
        for line in log.splitlines():
            key, _, detail = line.partition(" ")
            if key not in batch or key in done:
                continue
            if args.visual and "gl=0" in detail:
                remote = f"/sdcard/Android/data/{pkg}/files/audit/{key}"
                subprocess.run(["adb", "-s", args.serial, "pull", remote, str(folder)],
                               timeout=45, check=True, capture_output=True)
                meta = json.loads((folder / key / "frames.json").read_text("utf8"))
                if (meta["id"] != key or not meta["frames"]
                        or not all((folder / key / frame["file"]).is_file() for frame in meta["frames"])):
                    raise RuntimeError("Incomplete transfer")
            with out.open("a") as f:
                f.write(json.dumps(dict(id=key, result=detail)) + "\n")
            done.add(key)
            last = time.monotonic()
            if "error" in detail or "gl=0" not in detail:
                print(key, detail, flush=True)
        if all(k in done for k in batch):
            print(len(done), "sampled", flush=True)
            break
        if time.monotonic() - last > 75 or not shell("pidof " + pkg + " || true"):
            raise RuntimeError("Interrupted. Rerun to resume at " + next(k for k in batch if k not in done))
        time.sleep(1.5)

if not out.exists():
    raise SystemExit("No results")
records = [json.loads(line) for line in out.read_text().splitlines()]
bad = [r["id"] for r in records if "gl=0" not in r["result"]]
if bad:
    raise SystemExit(f"Load or GL errors in {len(bad)} entries: {bad[:5]}")
print(len(records), "loaded with no GL errors")
