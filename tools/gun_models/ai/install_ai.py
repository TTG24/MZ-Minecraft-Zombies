"""Puts the AI gun takes (prepared and brought up close: prepare_takes.py --attack, then punch.py) into a guns pack, in
place of sounds.py's synthesized ones. The ray gun and Wunderwaffe keep theirs.

  shots     every gun gets all its kind's takes (SHOT_PICKS) as variants Minecraft picks between at random, pitched by its
            size in sounds.GUN_SOUNDS (as the synthesized shots are: under 1 deeper, over 1 higher); Pack-a-Punched, the
            same with sounds.py's electric zap over it.
  handling  all takes of each (HANDLING_PICKS) as random variants, including the aiming sounds the mod plays
            (handling.ads_in / ads_out).

    python install_ai.py <takes dir: ai_shot_<kind>_<n>.ogg, ai_<handling>_<n>.ogg> <pack dir>

Run with the Stable Audio venv's Python (it has soundfile).
"""
import json
import os
import subprocess
import sys
import tempfile

import numpy as np
import soundfile as sf
from scipy import signal
from scipy.io import wavfile

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..'))
import sounds  # noqa: E402

SR = 44100
# kind -> the takes its guns pick between at random (drop one from a tuple to leave it out)
ALL4, ALL3 = (0, 1, 2, 3), (0, 1, 2)
SHOT_PICKS = {k: ALL4 for k in ('pistol', 'revolver', 'smg', 'rifle', 'battle', 'bolt', 'sniper', 'lmg', 'shotgun')}
HANDLING_PICKS = {k: ALL3 for k in ('mag_out', 'mag_in', 'charge', 'bolt_open', 'bolt_close', 'pump', 'shell', 'break_open',
                                    'break_close', 'cyl_open', 'cyl_close', 'dry', 'inspect', 'ads_in', 'ads_out')}
PEAK = 0.95
PITCH = 0.5   # how much of a gun's size goes into its pitch: size 0.8 -> x0.89, 1.25 -> x1.12


def load(path):
    x, sr = sf.read(path, always_2d=True)
    x = x.mean(axis=1)
    return signal.resample_poly(x, SR, sr) if sr != SR else x


def pitched(x, size):
    ratio = size ** PITCH
    if abs(ratio - 1) < 1e-3:
        return x
    return signal.resample(x, int(round(len(x) / ratio)))


def pap(key, x):
    """sounds.py's Pack-a-Punch zap over the shot, levelled back to PEAK."""
    zap = sounds.pap_layer(key, np.zeros(len(x)))
    y = x / (np.abs(x).max() + 1e-9) + 0.35 * zap
    return y / (np.abs(y).max() + 1e-9) * PEAK


def write_ogg(path, x):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, 'x.wav')
        wavfile.write(wav, SR, (np.clip(x, -1, 1) * 32767).astype(np.int16))
        subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '5', path],
                       check=True)


def main():
    takes, pack = sys.argv[1], sys.argv[2]
    root = os.path.join(pack, 'assets', 'mzguns')
    with open(os.path.join(root, 'sounds.json'), encoding='utf-8') as f:
        events = json.load(f)
    files = 0
    for gid, (kind, size) in sounds.GUN_SOUNDS.items():
        if kind not in SHOT_PICKS:
            continue  # (ray gun, Wunderwaffe)
        plain, papped = [], []
        for v, take in enumerate(SHOT_PICKS[kind]):
            x = pitched(load(os.path.join(takes, 'ai_shot_%s_%d.ogg' % (kind, take))), size)
            x = x / (np.abs(x).max() + 1e-9) * PEAK
            write_ogg(os.path.join(root, 'sounds', 'gun', '%s_%d.ogg' % (gid, v)), x)
            write_ogg(os.path.join(root, 'sounds', 'gun', '%s_pap_%d.ogg' % (gid, v)), pap('gun.%s_pap_%d' % (gid, v), x))
            plain.append({'name': 'mzguns:gun/%s_%d' % (gid, v), 'attenuation_distance': 48})
            papped.append({'name': 'mzguns:gun/%s_pap_%d' % (gid, v), 'attenuation_distance': 48})
            files += 2
        events['gun.' + gid] = {'subtitle': 'Gunshot', 'sounds': plain}
        events['gun.%s_pap' % gid] = {'subtitle': 'Gunshot', 'sounds': papped}
    for name, picks in HANDLING_PICKS.items():
        variants = []
        for v, take in enumerate(picks):
            write_ogg(os.path.join(root, 'sounds', 'handling', '%s_%d.ogg' % (name, v)),
                      load(os.path.join(takes, 'ai_%s_%d.ogg' % (name, take))))
            variants.append({'name': 'mzguns:handling/%s_%d' % (name, v), 'attenuation_distance': 16})
            files += 1
        events['handling.' + name] = {'sounds': variants}
        # (the single file the synthesized set had is no longer played)
        old = os.path.join(root, 'sounds', 'handling', name + '.ogg')
        if os.path.exists(old):
            os.remove(old)
    with open(os.path.join(root, 'sounds.json'), 'w', encoding='utf-8') as f:
        json.dump(events, f, indent=1)
    print('%d files, %d events' % (files, len(events)))


if __name__ == '__main__':
    main()
