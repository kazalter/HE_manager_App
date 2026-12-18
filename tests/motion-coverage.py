"""Read the current HE resolver, source actions and Spine timelines. Local QA output only."""
import argparse
import json
import os
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("root", type=Path)
parser.add_argument("--replay", type=Path, help="JSONL from a fresh motion-touch run")
args = parser.parse_args()
base = args.root.resolve()
os.environ["HE_CROSSCORE_DIR"] = str(base)
sys.path.insert(0, str(Path("../HE_manager/backend").resolve()))
from app.routers import crosscore

out = Path("build/motion-v3")
out.mkdir(exist_ok=True, parents=True)
index = crosscore._index()
counts, types, gestures, fields, raw, events, blend = [Counter() for _ in range(7)]
raw_items, voice_fields, conditions = Counter(), Counter(), Counter()
missing, errors, records, references = [], [], [], []
clips = defaultdict(list)
missing_intros = []
unclassified_events = Counter()
fields_observed = Counter()
verified = set()
if args.replay:
    for line in args.replay.read_text("utf8").splitlines():
        case = json.loads(line)
        if "passed" in case:
            for trace in case.get("observed", []):
                if trace.get("id") and trace.get("skin") and trace.get("outcome"):
                    verified.add((trace["skin"], trace["id"]))


def read(path):
    return json.loads(path.read_bytes()) if path.is_file() else {}


def inspect(folder):
    key = folder.name
    scene = crosscore.scene(key)
    skeleton = read(folder / "character.json")
    animations = skeleton["animations"]
    counts["cuts" if index.get(key, {}).get("transition") else "outfits"] += 1
    counts["tracks"] += len(scene.get("tracks", []))
    counts["intros"] += int("intro" in scene)
    if "intro" in scene and scene["intro"]["name"] not in animations:
        missing_intros.append(key)
    counts["animations"] += len(animations)
    counts["twoColor"] += int(any("dark" in slot for slot in skeleton["slots"]))
    blend.update(slot.get("blend", "normal") for slot in skeleton["slots"])
    for skin in skeleton["skins"]:
        for slot in skin.get("attachments", {}).values():
            for att in slot.values():
                counts["attachment." + att.get("type", "region")] += 1
    for name, animation in animations.items():
        clips[name].append(key)
        for event in animation.get("events", []):
            val = event["name"]
            trigger = re.fullmatch(r"Trigger[Il]ndex_(\d+)", val)
            if trigger:
                references.append((key, name, trigger[1]))
            elif val.lower() != "spineui":
                unclassified_events[val] += 1
            events["trigger" if trigger else "panel" if val.lower() == "spineui" else "other"] += 1
    for line in read(folder / "voice/voice.json").get("lines", []):
        voice_fields.update(line.keys())
    for item in read(folder / "actions.json").get("items", []):
        counts["rawActions"] += 1
        counts["multipleAreas"] += int(len(item.get("areas", [])) > 1)
        raw_items.update(item.keys())
        raw.update((item.get("content") or {}).keys())
    for item in scene["actions"]:
        name = item["name"]
        counts["actions"] += 1
        types[str(item.get("type"))] += 1
        gestures[str(item["gesture"])] += 1
        used = [k for k, v in item.items() if v]
        for k in ("switch", "drag", "object", "idle", "actions"):
            used.extend(k + "." + field for field in (item.get(k) or {}))
        fields.update(used)
        if item.get("switch"):
            counts["via" if item["switch"].get("via") else "direct"] += 1
        if item.get("conditions"):
            c = item["conditions"]
            conditions["range" if len(c) == 3 else "absent" if c[1] == 0 else "minimum"] += 1
        audio = item["audio"]
        counts["emptyAudioFiles"] += sum(not a["file"] for a in audio)
        if len(audio) > 1:
            counts["indexedVoice" if any(item.get(k) for k in ("clicks", "order", "random", "actions"))
                   else "freeVoice"] += 1
        names = item.get("order") or [v[0] for v in item.get("random", [])]
        if not names and name and not item.get("switch"):
            names = [name]
        names += [t[2] for t in item.get("object", {}).get("targets", [])]
        absent = [n for n in names if n not in animations]
        if absent:
            missing.append(dict(skin=key, id=item["id"], names=absent))
        tested = (key, item["id"]) in verified
        if tested:
            fields_observed.update(used)
        status = "missing" if absent else "observed" if tested else "unverified"
        records.append(dict(skin=key, id=item["id"], type=item.get("type"), name=name,
                            status=status, fields=used))


for atlas in sorted((base / "skins").glob("*/character.atlas")):
    try:
        inspect(atlas.parent)
    except Exception as exc:
        errors.append([atlas.parent.name, type(exc).__name__])
ids = {(item["skin"], item["id"]) for item in records}
summary = dict(counts=counts, fields=fields, types=types, gestures=gestures, conditions=conditions,
               rawItem=raw_items, rawContent=raw, voiceFields=voice_fields, events=events, blend=blend,
               missingIntro=missing_intros, otherEventNames=unclassified_events,
               observedActionFields=fields_observed, unmatchedHits=sorted(verified - ids),
               missing=missing, elsewhere={n: clips[n] for item in missing for n in item["names"]},
               invalidTriggers=[r for r in references if (r[0], r[2]) not in ids],
               errors=errors, evidence=Counter(item["status"] for item in records))
(out / "actions.json").write_text(json.dumps(records, ensure_ascii=False), "utf8")
(out / "coverage.json").write_text(json.dumps(summary, ensure_ascii=False, indent=2), "utf8")
print(json.dumps(summary, ensure_ascii=False))
if errors:
    raise SystemExit("Some scenes failed resolution")
