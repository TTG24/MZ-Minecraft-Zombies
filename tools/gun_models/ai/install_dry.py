"""One picked dry-fire click (an empty gun's trigger) for every gun: handling.<gun>.dry and the shared handling.dry all play
mzguns:handling/dry_fire, at a few pitches for variety. The Ray Gun and the Wunderwaffe keep their own electric ones.

    python install_dry.py <take.wav> <guns pack dir>

Run it after install_handling.py (which writes every gun's own dry clicks again). Chosen 2026-12-12: MOSS "dry double"
take 2 (G:\\mz-audio-ai\\takes-dry-moss-cut\\dry_double_1.wav). Needs numpy, soundfile and ffmpeg.
"""
import json
import os
import subprocess
import sys
import tempfile

import numpy as np
import soundfile as sf

KEEP_OWN = ('ray_gun', 'wunderwaffe')
SR = 48000


def main():
    take, pack = sys.argv[1], sys.argv[2]
    root = os.path.join(pack, 'assets', 'mzguns')
    y, sr = sf.read(take, always_2d=True)
    y = y.mean(axis=1)
    if sr != SR:
        y = np.interp(np.linspace(0, len(y) - 1, int(len(y) * SR / sr)), np.arange(len(y)), y)
    y = y / (np.abs(y).max() + 1e-9) * 0.8
    dest = os.path.join(root, 'sounds', 'handling', 'dry_fire.ogg')
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, 'x.wav')
        sf.write(wav, y, SR)
        subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-c:a', 'libvorbis', '-q:a', '6', dest], check=True)
    sj = os.path.join(root, 'sounds.json')
    events = json.load(open(sj, encoding='utf-8'))
    sounds = [{'name': 'mzguns:handling/dry_fire', 'attenuation_distance': 16, **({'pitch': p} if p != 1.0 else {})}
              for p in (1.0, 0.94, 1.06)]
    changed = 0
    for event in list(events):
        if event == 'handling.dry' or (event.startswith('handling.') and event.endswith('.dry')
                                       and event.split('.')[1] not in KEEP_OWN):
            events[event] = {'subtitle': 'Gun clicks empty', 'sounds': sounds}
            changed += 1
    with open(sj, 'w', encoding='utf-8') as f:
        json.dump(events, f, indent=1)
    print('dry fire set for', changed, 'events; kept their own:', ', '.join(KEEP_OWN))


if __name__ == '__main__':
    main()
