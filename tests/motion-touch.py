"""Inject Android display coordinates, checking foreground and matching only QA process logs.

Run with the loopback fixture and the isolated release APK, default view and playback
settings. Optional portrait cases restore the initial landscape lock in finally.
"""
import argparse
import json
from pathlib import Path
import re
import subprocess
import time

p = argparse.ArgumentParser(description=__doc__)
p.add_argument("serial")
p.add_argument("--only", help="Substring of the outfit ID")
p.add_argument("--extended", action="store_true", help="Also run rotation and optional QA pinch probe")
p.add_argument("--output", default="touch-v1")
p.add_argument("--rounds", action="store_true", help="Play through panels using a local UiAutomation probe")
p.add_argument("--panels", action="store_true", help="Run additional panel inputs and settlements")
args = p.parse_args()
if not re.fullmatch("[a-zA-Z0-9_-]+", args.output):
    p.error("Invalid output")
spec = json.loads(Path(__file__).with_name("motion-touch-v1.json").read_text("utf8"))
pkg = "com.hemanager.viewer.qa"
activity = pkg + "/com.hemanager.motion.BenchmarkActivity"


def shell(command, timeout=22):
    return subprocess.check_output(
        ["adb", "-s", args.serial, "shell", command],
        timeout=timeout, encoding="utf8", errors="replace"
    ).strip()


def check_focus(pid):
    if (activity not in shell("dumpsys window | grep mCurrentFocus=")
            or shell("pidof " + pkg) != pid):
        raise RuntimeError("Foreground is outside the tested QA activity")


def log(pid):
    return shell(f"logcat -v raw -d --pid={pid} -t 12000 -s HEMotion:I")


def expect(pid, needle, previous):
    until = time.monotonic() + 15
    while time.monotonic() < until:
        entries = [line for line in log(pid).splitlines() if needle in line]
        if len(entries) > previous:
            return entries[-1]
        time.sleep(.32)
    raise AssertionError("No new QA trace for " + needle)


def replay(case):
    skin = case["skin"]
    if not re.fullmatch(r"[A-Za-z0-9_-]{1,180}", skin):
        raise ValueError("Unexpected skin ID")
    command = f"-n {activity} --es mode play --es skin {skin}"
    if "Status: ok" not in shell("am start -W -S " + command):
        raise RuntimeError("QA launch failed")
    pid = shell("pidof " + pkg)
    if not pid.isdigit():
        raise RuntimeError("No QA process")
    expect(pid, f"{spec['width']}x{spec['height']} mode=play", 0)
    expect(pid, "scene " + skin + " zones=", 0)
    output = []
    observed = []
    for step in case["steps"]:
        time.sleep(step.get("afterMs", 450) / 1000)
        needle = step["expect"]
        before = log(pid)
        previous = before.count(needle)
        check_focus(pid)
        if "drive" in step:
            kind = step["drive"]
            if kind not in ("DRAW", "CHOOSE", "TARGETS", "TIMING", "RHYTHM"):
                raise ValueError("Unexpected panel")
            result = shell(f"am instrument -w -e panel {kind} com.hemanager.motionaudit/.Login", timeout=112)
            actual = re.search(r"completed " + kind + r" taps=([1-9][0-9]*)", result)
            if not actual:
                raise AssertionError("Probe did not finish: " + result[-220:])
            print(kind, actual[0], flush=True)
            check_focus(pid)
            trace = expect(pid, needle, previous)
            resolved = re.search(r"result=(-?[0-9]+)", trace)
            if not resolved or int(resolved[1]) not in step["results"]:
                raise AssertionError("Unexpected outcome " + trace)
            needle = trace
            if int(resolved[1]) > 0:
                clip = "play id=" + resolved[1] + " clip="
                expect(pid, clip, before.count(clip))
                output.append(clip)
        elif "observe" in step:
            # Wait for a timeout or scheduled action without fabricating a touch.
            pass
        elif "burst" in step:
            x, y, count = step["burst"]
            if not (0 <= x < spec["width"] and 0 <= y < spec["height"] and 1 <= count <= 12):
                raise ValueError("Invalid tap burst")
            for _ in range(count):
                check_focus(pid)
                shell(f"input tap {int(x)} {int(y)}")
        elif "rotate" in step:
            angle = step["rotate"]
            if angle not in (0, 1):
                raise ValueError("Invalid angle")
            shell(f"wm user-rotation lock {angle}")
            expect(pid, needle, previous)
            check_focus(pid)
        elif step.get("pinch"):
            report = shell("am instrument -w -e pinch true com.hemanager.motionaudit/.Login")
            if "pinch complete" not in report:
                raise AssertionError("Pinch probe unavailable")
            trace = expect(pid, needle, previous)
            if abs(float(trace.split("=")[-1])-step["pinch"]) > .05:
                raise AssertionError("Unexpected zoom")
        elif step.get("background"):
            shell("input keyevent KEYCODE_HOME")
            expect(pid, needle, previous)
            shell("am start -W --activity-reorder-to-front " + command)
            check_focus(pid)
            expect(pid, "loop=", log(pid).count("loop="))
        else:
            swipe = "swipe" in step
            values = step["swipe" if swipe else "tap"]
            if len(values) != (5 if swipe else 2) or not all(type(i) is int for i in values):
                raise ValueError("Invalid pointer sample")
            shell(("input swipe " if swipe else "input tap ") + " ".join(map(str, values)))
            trace = expect(pid, needle, previous)
            if "split" in step:
                # The last Android motion sample can backtrack one or two pixels.
                # Check the numerical result and the side of the configured release threshold.
                drag = re.fullmatch(r"drag progress=([\d.]+) split=([\d.]+)", trace)
                if not drag:
                    raise AssertionError("No drag result")
                progress, split = map(float, drag.groups())
                if (split != step["split"] or abs(progress - split) > step["tolerance"] + 1e-6
                        or progress <= split - .01):
                    raise AssertionError("Outside the release window: " + trace)
                needle = trace
        if "observe" in step or "burst" in step:
            expect(pid, needle, previous)
            check_focus(pid)
        for other in step.get("also", []):
            expect(pid, other, before.count(other))
            output.append(other)
        output.append(needle)
        # Pair a new hit from this pointer with a new, independently checked outcome.
        # A panel button, pinch or an automatically triggered clip isn't another hotspot.
        if "tap" in step or "swipe" in step:
            hits = re.findall(r"hit scene=([A-Za-z0-9_-]+) action=(\d+)", log(pid))
            fresh = hits[before.count("hit scene="):]
            if step.get("action") and fresh != [(step.get("scene", skin), step["action"])]:
                raise AssertionError(f"Expected hotspot {step['action']}, got {fresh}")
            for scene, action in fresh:
                observed.append({"skin": scene, "id": action, "outcome": needle})
        print(skin, needle, flush=True)
    return {"skin": skin, "passed": output, "observed": observed}


if (shell("getprop ro.product.model"), shell("getprop ro.product.device")) != ("25032RP42C", "jinghu"):
    raise SystemExit("Wrong device")
if shell("wm user-rotation") != "lock 1":
    raise SystemExit("Requires the original landscape lock")
if args.panels or args.rounds:
    cases = []
    for branch in spec["rounds" if args.rounds else "panels"]:
        base = next(c for c in spec["cases"] if any(s.get("expect") == "panel open " + branch["kind"] for s in c["steps"]))
        steps = []
        for step in base["steps"]:
            steps.append(step)
            if step["expect"] == "panel open " + branch["kind"]:
                break
        cases.append({"skin": base["skin"], "steps": steps + branch["steps"]})
else:
    cases = spec["cases"] + (spec.get("extended", []) if args.extended else [])
cases = [c for c in cases if not args.only or args.only in c["skin"]]
if not cases:
    p.error("No matching scenario")
audit = Path("build/motion-audit")
audit.mkdir(exist_ok=True, parents=True)
failures = []
with (audit / (args.output + ".jsonl")).open("a", encoding="utf8") as result:
    for case in cases:
        try:
            report = replay(case)
        except AssertionError as error:
            check_focus(shell("pidof " + pkg))
            report = {"skin": case["skin"], "error": str(error)}
            failures.append(report)
            print(report, flush=True)
        finally:
            if any("rotate" in step for step in case["steps"]):
                shell("wm user-rotation lock 1")
                if shell("wm user-rotation") != "lock 1":
                    raise RuntimeError("Landscape not restored")
        result.write(json.dumps(report) + "\n")
        result.flush()
if failures:
    raise SystemExit(f"{len(failures)} scenario(s) failed")
print(len(cases), "passed")
