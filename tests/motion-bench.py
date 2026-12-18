"""Measure actual frame presentation from the foreground SurfaceFlinger layer."""

import argparse
import json
import math
from pathlib import Path
import re
import statistics
import subprocess
import time
import threading

SKIN = "prefabs_spine_30490_skin_mareerouge06b_spine"
ROOT = Path("build/motion-audit")
PACKAGES = {"viewer": "com.hemanager.viewer.qa", "he": "com.hemanager.mobile.motionqa"}
COMPONENT = "com.hemanager.motion."
parser = argparse.ArgumentParser()
parser.add_argument("serial")
parser.add_argument("runs", nargs="+")
parser.add_argument("--seconds", type=int, default=60)
parser.add_argument("--skin", default=SKIN)
parser.add_argument("--output", default="results")
args = parser.parse_args()
if not re.fullmatch("[A-Za-z0-9_-]{1,180}", args.skin) or not re.fullmatch(
    "[A-Za-z0-9_-]+", args.output
):
    parser.error("Invalid skin or output name")
if args.seconds < 3:
    parser.error("Need at least 3 seconds")
ROOT.mkdir(exist_ok=True, parents=True)


def shell(cmd, timeout=20):
    return subprocess.check_output(
        ["adb", "-s", args.serial, "shell", cmd],
        encoding="utf8",
        errors="replace",
        timeout=timeout,
    ).strip()


def snapshot(pkg):
    mem = shell("dumpsys meminfo " + pkg)

    def value(key):
        m = re.search(key + r":\s+(\d+)", mem)
        return round(int(m.group(1)) / 1024, 1) if m else None

    return dict(
        pss=value("TOTAL PSS"),
        graphics=value("Graphics"),
        java=value("Java Heap"), native=value("Native Heap"), code=value("Code"),
        stack=value("Stack"), privateOther=value("Private Other"), system=value("System"),
        temp=shell("dumpsys battery |grep temperature"),
    )


def monitor(pkg, stop):
    start = time.monotonic()
    while not stop.is_set():
        record = {"second": int(time.monotonic() - start), **snapshot(pkg)}
        with (ROOT / (args.output + "-memory.jsonl")).open("a") as out:
            out.write(json.dumps(record) + "\n")
        if stop.wait(10 if args.seconds >= 120 else 3):
            break


def measure(tag):
    pkg = PACKAGES["he" if tag == "he" else "viewer"]
    web = tag == "web"
    activity = COMPONENT + ("WebBenchmarkActivity" if web else "BenchmarkActivity")
    mode = (
        tag
        if tag in ("update", "freeze", "cycle", "async", "sync", "lens", "script", "play")
        else "bench"
    )
    scale = 75 if tag == "low" else 100
    if tag == "gallery":
        # The authenticated QA gallery owns the session and requested backdrop.
        # Attach only to its actual foreground stage, never to a regular package.
        activity = COMPONENT + "MotionActivity"
        launch = "existing QA gallery player"
        if pkg + "/" + activity not in shell("dumpsys window | grep mCurrentFocus="):
            raise RuntimeError("Open the outfit from the QA gallery first")
    else:
        launch = shell(
            f"am start -W -S -n {pkg}/{activity} --es skin {args.skin} --es mode {mode} --ei percent {scale}"
        )
        if "Status: ok" not in launch:
            raise RuntimeError(launch)
    time.sleep(2)
    pid = shell("pidof " + pkg)
    if not pid.isdigit():
        raise RuntimeError("QA process not running")
    log = "logcat -d -t 6000 --pid=" + pid + " -s HEMotion"
    for _ in range(16):
        info = shell(log)
        ready = next((line.split("ready ", 1)[1] for line in reversed(info.splitlines())
                      if "ready " in line and (tag != "gallery" or "ready native " in line)), None)
        if ready and (tag != "gallery" or "background ready " in info):
            break
        time.sleep(0.5)
    if not ready:
        raise RuntimeError(info[-500:])
    if tag == "gallery":
        scenes = re.findall(r"scene ([A-Za-z0-9_-]+) zones=", info)
        if not scenes or scenes[-1] != args.skin or "background ready " not in info:
            raise RuntimeError("Expected gallery scene and a loaded game backdrop")
    layer_list = shell("dumpsys SurfaceFlinger --list")
    suffix = re.escape(pkg + "/" + activity)
    pattern = (
        r"(VRI-" + suffix + r"#\d+)"
        if web
        else r"([\da-f]+ SurfaceView\[" + suffix + r"\]\(BLAST\)#\d+)"
    )
    # The previous QA process may leave a retiring surface in the list after
    # am start -S. Pick the newest layer and require the original foreground PID.
    layers = re.findall(pattern, layer_list)
    if not layers:
        raise RuntimeError("no matching QA surface")
    layer = max(layers, key=lambda name: int(name.rsplit("#", 1)[1]))
    time.sleep(2)
    if (shell("pidof " + pkg) != pid
            or pkg + "/" + activity not in shell("dumpsys window | grep mCurrentFocus=")):
        raise RuntimeError("QA foreground changed")
    print(
        "collect",
        tag,
        layer,
        ready[:70],
        flush=True,
    )

    def sample():
        lines = shell("dumpsys SurfaceFlinger --latency '" + layer + "'").splitlines()
        return [
            int(row.split()[1])
            for row in lines[1:]
            if len(row.split()) == 3 and 0 < int(row.split()[1]) < 2**62
        ]

    initial = sample()
    if not initial:
        raise RuntimeError("no presentation fence times")
    last = max(initial)
    stamps = {last}
    # Poll on-device. The 128-fence buffer can wrap while Wi-Fi is busy.
    cmd = (
        "end=$(($(cut -d. -f1 /proc/uptime)+" + str(args.seconds + 2) + ")); "
        "while [ $(cut -d. -f1 /proc/uptime) -lt $end ]; do "
        "dumpsys SurfaceFlinger --latency '"
        + layer
        + "'; echo endsample; sleep .48; done"
    )
    stop = threading.Event()
    if args.seconds >= 20:
        threading.Thread(target=monitor, args=(pkg, stop), daemon=True).start()
    try:
        samples = shell(cmd, args.seconds + 30)
    finally:
        stop.set()
    for block in samples.split("endsample"):
        if not block.strip():
            continue
        points = [
            int(row.split()[1])
            for row in block.strip().splitlines()[1:]
            if len(row.split()) == 3 and 0 < int(row.split()[1]) < 2**62
        ]
        if not points:
            raise RuntimeError("QA surface disappeared")
        if min(points) > max(stamps):
            raise RuntimeError("SurfaceFlinger sampling gap")
        stamps.update(t for t in points if t > last)
    points = sorted(stamps)
    if len(points) < args.seconds * 2:
        raise RuntimeError("insufficient frames")
    delta = sorted((y - x) / 1e6 for x, y in zip(points, points[1:]))
    duration = (points[-1] - points[0]) / 1e9
    if duration < args.seconds - 2:
        raise RuntimeError("Insufficient active time")
    logdata = shell(log)
    metrics = re.findall(r"updateUs=(\d+) submitUs=(\d+) draws=(\d+)", logdata)
    result = dict(
        run=tag,
        model=args.skin,
        seconds=round(duration, 2),
        frames=len(delta),
        fps=round(len(delta) / duration, 2),
        **{
            "p" + str(k): round(delta[math.ceil(len(delta) * k / 100) - 1], 3)
            for k in (50, 95, 99, 100)
        },
        over12=round(sum(x > 12 for x in delta) / len(delta) * 100, 3),
        over16_67=round(sum(x > 1000 / 60 for x in delta) / len(delta) * 100, 3),
        over18=round(sum(x > 18 for x in delta) / len(delta) * 100, 3),
        stalls50=sum(x > 50 for x in delta),
        **snapshot(pkg),
        ready=ready,
        loop_cpu_us=[round(statistics.median(map(int, v))) for v in zip(*metrics)],
    )
    print(json.dumps(result), flush=True)
    with (ROOT / (args.output + ".jsonl")).open("a") as f:
        f.write(json.dumps(result) + "\n")
    (ROOT / f"{args.output}-{tag}-{int(time.time())}.json").write_text(
        json.dumps(dict(stamps=points, log=logdata, initial=info, launch=launch))
    )


if __name__ == "__main__":
    if shell("getprop ro.product.model") != "25032RP42C" or shell("getprop ro.product.device") != "jinghu":
        raise SystemExit("Wrong device")
    if not set(args.runs) <= {
        "viewer",
        "gallery",
        "web",
        "he",
        "low",
        "freeze",
        "update",
        "cycle",
        "async",
        "sync",
        "lens",
        "script",
        "play",
    }:
        raise SystemExit("Unsupported profile")
    for tag in args.runs:
        measure(tag)
