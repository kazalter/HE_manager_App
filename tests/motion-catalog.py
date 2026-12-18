"""Create local playback audit inputs with the HE resolver. No authentication or service required."""
import json
import os
import sys
from pathlib import Path

base = Path(sys.argv[1]).resolve()
os.environ["HE_CROSSCORE_DIR"] = str(base)
sys.path.insert(0, str(Path("../HE_manager/backend").resolve()))
from app.routers import crosscore

out = Path("build/motion-audit/scenes")
out.mkdir(exist_ok=True, parents=True)
rows = crosscore._index()
counts = {"outfits": 0, "cuts": 0, "switches": 0, "intros": 0, "objects": 0, "tracks": 0}
for folder in sorted((base / "skins").iterdir()):
    if not (folder / "character.atlas").is_file():
        continue
    key = folder.name
    scene = crosscore.scene(key)
    scene["cut"] = bool(rows.get(key, {}).get("transition"))
    counts["cuts" if scene["cut"] else "outfits"] += 1
    counts["tracks"] += len(scene.pop("tracks", []))
    counts["intros"] += int("intro" in scene)
    scene.pop("voices", None)
    for action in scene["actions"] + ([scene["intro"]] if "intro" in scene else []):
        action.pop("audio", None)
        counts["objects"] += int("object" in action)
        if "switch" not in action:
            continue
        counts["switches"] += 1
        change = action["switch"]
        assert change["target"] in scene["scenes"]
        for field in ("target", "via"):
            if field in change:
                assert (base / "skins" / change[field] / "character.atlas").is_file()
    (out / (key + ".json")).write_text(json.dumps(scene), encoding="utf8")
print(counts)
