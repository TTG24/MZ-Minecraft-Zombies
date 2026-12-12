"""Cut single footsteps out of Stable Audio walking/running recordings, extract vanilla step sounds, build a board."""
import glob, json, os, re, shutil, subprocess
import numpy as np, soundfile as sf
SRC = "G:/mz-audio-ai/takes-sao-steps"
CAND = "E:/everything/personal/projects/ai-sound-candidates-steps2"
HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.expandvars("%APPDATA%/PrismLauncher/assets")
os.makedirs(CAND + "/orig", exist_ok=True)
for f in glob.glob(CAND + "/*.ogg"):
    os.remove(f)

def onsets(x, sr):
    hop = int(sr * 0.005)
    env = np.array([np.sqrt(np.mean(x[i:i + hop] ** 2)) for i in range(0, len(x) - hop, hop)])
    env = np.convolve(env, np.ones(3) / 3, "same")
    thr = max(env.max() * 0.22, np.median(env) * 3)
    out, last = [], -1e9
    for i in range(1, len(env)):
        t = i * hop
        if env[i] >= thr and env[i - 1] < thr and t - last > sr * 0.22:
            out.append(max(0, t - int(sr * 0.015)))
            last = t
    return out

count = {}
for f in sorted(glob.glob(SRC + "/*.wav")):
    name = os.path.basename(f)[:-4]
    kind, surf, _ = name.split("_")
    x, sr = sf.read(f)
    if x.ndim > 1:
        x = x.mean(axis=1)
    keep = 0.4 if kind == "walk" else 0.3
    for o in onsets(x, sr):
        seg = x[o:o + int(sr * keep)]
        if len(seg) < sr * keep * 0.9 or np.abs(seg).max() < np.abs(x).max() * 0.3:
            continue
        g = f"{kind}_{surf}"
        n = count.get(g, 0)
        if n >= 8:
            break
        count[g] = n + 1
        fade = int(sr * 0.08)
        seg = seg.copy()
        seg[-fade:] *= np.linspace(1, 0, fade)
        seg[:int(sr * 0.003)] *= np.linspace(0, 1, int(sr * 0.003))
        seg = seg / (np.abs(seg).max() + 1e-9) * 0.9
        tmp = f"{CAND}/tmp.wav"
        sf.write(tmp, seg, sr)
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", tmp, "-af", "highpass=f=80:poles=2",
                        "-c:a", "libvorbis", "-q:a", "6", f"{CAND}/{g}_{n}.ogg"], check=True)
        os.remove(tmp)
print(count)

# Vanilla Minecraft step sounds for comparison (blue buttons).
idx = sorted(glob.glob(ASSETS + "/indexes/*.json"), key=os.path.getmtime)[-1]
objs = json.load(open(idx))["objects"]
VAN = {"stone": "step/stone", "dirt": "step/gravel", "grass": "step/grass", "gravel": "step/gravel", "sand": "step/sand",
       "snow": "step/snow", "wood": "step/wood", "metal": "block/copper/step"}
for kind in ("walk", "run"):
    for surf, base in VAN.items():
        for k in range(1, 4):
            key = f"minecraft/sounds/{base}{k}.ogg"
            if key in objs:
                h = objs[key]["hash"]
                shutil.copy2(f"{ASSETS}/objects/{h[:2]}/{h}", f"{CAND}/orig/{kind}_{surf}_{k}.ogg")

src = open(HERE + "/make_board_h.py", encoding="utf-8").read()
src = src.replace('CAND = ROOT + "/ai-sound-candidates-handling"', 'CAND = ROOT + "/ai-sound-candidates-steps2"')
src = src.replace('ORIG = ROOT + "/ai-sound-candidates"', 'ORIG = CAND + "/orig"')
src = src.replace('"../ai-sound-candidates/" + os.path.basename(f)', '"orig/" + os.path.basename(f)')
src = src.replace("Headshot, knife, gun handling", "Footsteps by surface, take 2")
src = src.replace("Blue = current hand-made sound", "Blue = Minecraft's own step sound for that surface")
open(HERE + "/make_board_st.py", "w", encoding="utf-8").write(src)
subprocess.run(["python", HERE + "/make_board_st.py"], check=True)
