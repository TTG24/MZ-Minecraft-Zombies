"""Shows the no-mod HUD in the MZ-Movement dev client, for a look before it goes live.

    python preview.py <mz movement project> <pack folder> <sample.json or a folder of them> [world]

Puts the pack into the dev client's resource packs (and turns it on), and a datapack into its world (default "New World")
that shows a pink boss bar with a sample title (HudPackTest writes them to Core/build/hud-samples) and, after it, an
ordinary red boss bar. With a folder of samples, `/function hudpreview:<name>` switches to that one (the first is shown at
load). Then run the client with --quickPlaySingleplayer "<world>".
"""
import json
import os
import re
import shutil
import sys

project, pack, samples = sys.argv[1:4]
world = sys.argv[4] if len(sys.argv) > 4 else "New World"
run = os.path.join(project, "run")

dest = os.path.join(run, "resourcepacks", "nomod-hud")
if os.path.exists(dest):
    shutil.rmtree(dest)
shutil.copytree(pack, dest)

options = os.path.join(run, "options.txt")
with open(options, encoding="utf-8") as f:
    text = f.read()
packs = re.search(r"^resourcePacks:(.*)$", text, flags=re.M)
enabled = json.loads(packs.group(1)) if packs else ["vanilla"]
if "file/nomod-hud" not in enabled:
    enabled.append("file/nomod-hud")
text = re.sub(r"^resourcePacks:.*$", "resourcePacks:" + json.dumps(enabled, separators=(",", ":")), text, flags=re.M)
text = re.sub(r"^pauseOnLostFocus:.*$", "pauseOnLostFocus:false", text, flags=re.M)
with open(options, "w", encoding="utf-8") as f:
    f.write(text)

if os.path.isdir(samples):
    files = sorted(f for f in os.listdir(samples) if f.endswith(".json"))
    titles = {os.path.splitext(f)[0]: open(os.path.join(samples, f), encoding="utf-8").read().strip() for f in files}
else:
    titles = {"sample": open(samples, encoding="utf-8").read().strip()}

dp = os.path.join(run, "saves", world, "datapacks", "hudpreview")
if os.path.exists(dp):
    shutil.rmtree(dp)
fn = os.path.join(dp, "data", "hudpreview", "function")
tags = os.path.join(dp, "data", "minecraft", "tags", "function")
os.makedirs(fn)
os.makedirs(tags)
with open(os.path.join(dp, "pack.mcmeta"), "w", encoding="utf-8") as f:
    json.dump({"pack": {"description": "HUD preview", "pack_format": 121, "min_format": [121, 0], "max_format": [121, 0]}}, f)
for name, title in titles.items():
    with open(os.path.join(fn, f"{name}.mcfunction"), "w", encoding="utf-8") as f:
        f.write(f"bossbar set hudpreview:a name {title}\n")
first = next(iter(titles))
with open(os.path.join(fn, "load.mcfunction"), "w", encoding="utf-8") as f:
    f.write("bossbar remove hudpreview:a\nbossbar remove hudpreview:b\n")
    f.write('bossbar add hudpreview:a ""\n')
    f.write(f"function hudpreview:{first}\n")
    f.write("bossbar set hudpreview:a color pink\nbossbar set hudpreview:a value 0\n")
    f.write('bossbar add hudpreview:b {"text":"Max Ammo","color":"red"}\n')
    f.write("bossbar set hudpreview:b color red\nbossbar set hudpreview:b value 60\n")
    f.write("time set noon\nweather clear\n")
with open(os.path.join(fn, "tick.mcfunction"), "w", encoding="utf-8") as f:
    f.write("bossbar set hudpreview:a players @a\nbossbar set hudpreview:b players @a\n")
for name, fun in (("load.json", "hudpreview:load"), ("tick.json", "hudpreview:tick")):
    with open(os.path.join(tags, name), "w", encoding="utf-8") as f:
        json.dump({"values": [fun]}, f)
print("preview ready:", dest, dp, "samples:", ", ".join(titles))
