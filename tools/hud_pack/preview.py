"""Shows the no-mod player panel in the MZ-Movement dev client, for a look before it goes live.

    python preview.py <mz movement project> <pack folder> <hud-sample.json>

Puts the pack into the dev client's resource packs (and turns it on), and a datapack into its "New World" that shows a
pink boss bar with the sample title (HudPackTest writes it) and, after it, an ordinary red boss bar. Then run the client
with --quickPlaySingleplayer "New World".
"""
import json
import os
import re
import shutil
import sys

project, pack, sample = sys.argv[1:4]
run = os.path.join(project, "run")

dest = os.path.join(run, "resourcepacks", "nomod-hud")
if os.path.exists(dest):
    shutil.rmtree(dest)
shutil.copytree(pack, dest)

options = os.path.join(run, "options.txt")
with open(options, encoding="utf-8") as f:
    text = f.read()
text = re.sub(r"^resourcePacks:.*$", 'resourcePacks:["vanilla","file/nomod-hud"]', text, flags=re.M)
text = re.sub(r"^pauseOnLostFocus:.*$", "pauseOnLostFocus:false", text, flags=re.M)
with open(options, "w", encoding="utf-8") as f:
    f.write(text)

with open(sample, encoding="utf-8") as f:
    title = f.read().strip()

dp = os.path.join(run, "saves", "New World", "datapacks", "hudpreview")
if os.path.exists(dp):
    shutil.rmtree(dp)
fn = os.path.join(dp, "data", "hudpreview", "function")
tags = os.path.join(dp, "data", "minecraft", "tags", "function")
os.makedirs(fn)
os.makedirs(tags)
with open(os.path.join(dp, "pack.mcmeta"), "w", encoding="utf-8") as f:
    json.dump({"pack": {"description": "HUD preview", "pack_format": 121, "min_format": [121, 0], "max_format": [121, 0]}}, f)
with open(os.path.join(fn, "load.mcfunction"), "w", encoding="utf-8") as f:
    f.write("bossbar remove hudpreview:a\nbossbar remove hudpreview:b\n")
    f.write(f"bossbar add hudpreview:a {title}\n")
    f.write("bossbar set hudpreview:a color pink\nbossbar set hudpreview:a value 0\n")
    f.write('bossbar add hudpreview:b {"text":"Max Ammo","color":"red"}\n')
    f.write("bossbar set hudpreview:b color red\nbossbar set hudpreview:b value 60\n")
    f.write("time set noon\nweather clear\n")
with open(os.path.join(fn, "tick.mcfunction"), "w", encoding="utf-8") as f:
    f.write("bossbar set hudpreview:a players @a\nbossbar set hudpreview:b players @a\n")
for name, fun in (("load.json", "hudpreview:load"), ("tick.json", "hudpreview:tick")):
    with open(os.path.join(tags, name), "w", encoding="utf-8") as f:
        json.dump({"values": [fun]}, f)
print("preview ready:", dest, dp)
