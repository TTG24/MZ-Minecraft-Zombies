"""Puts picked AI takes into the mz: sound pack, as sound events of their own: the live pack on the server and this repo's
copy (resourcepack/assets/mz), both. A sound replaced is backed up first.

    python resourcepack/install_picked.py picked_sounds.json [--live <zombie-sounds pack dir>] [--backup <dir>]

picked_sounds.json: {"<event>": {"take": "<wav>", "volume": 1.0, "pitches": [1.0], "max": seconds}, ...}
("takes": [<wav>, ...] instead of "take": several takes, sounds/<event>_<n>.ogg, the game picks one at random each time;
 "vanilla": "entity.player.small_fall": the sound also replaces that Minecraft sound, in assets/minecraft/sounds.json)
Each take: mono 48 kHz, leading and trailing silence cut (a short fade at both ends), at most `max` seconds, peak 0.85;
written as sounds/<event>.ogg, and the event plays it at each of `pitches` (several: a little variety).
Needs numpy and soundfile (the MOSS venv: G:\\mz-audio-ai\\moss-venv\\Scripts\\python.exe), and ffmpeg.
"""
import json
import os
import shutil
import subprocess
import sys
import tempfile

import numpy as np
import soundfile as sf

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_PACK = os.path.join(HERE, 'assets', 'mz')
LIVE = r'Z:\plugins\MZMovementPlugin\packs\zombie-sounds'
SR = 48000


def arg(name, default):
    return sys.argv[sys.argv.index(name) + 1] if name in sys.argv else default


def prepare(path, max_s):
    y, sr = sf.read(path, always_2d=True)
    y = y.mean(axis=1)
    if sr != SR:
        y = np.interp(np.linspace(0, len(y) - 1, int(len(y) * SR / sr)), np.arange(len(y)), y)
    loud = np.where(np.abs(y) > np.abs(y).max() * 0.02)[0]
    y = y[max(0, loud[0] - int(SR * 0.005)):min(len(y), loud[-1] + int(SR * 0.05))]
    if max_s:
        y = y[:int(SR * max_s)]
    a, b = int(SR * 0.003), min(len(y) // 3, int(SR * 0.08))
    y[:a] *= np.linspace(0, 1, a)
    y[len(y) - b:] *= np.linspace(1, 0, b) ** 2
    return y / (np.abs(y).max() + 1e-9) * 0.85


def write_ogg(y, dest):
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, 'x.wav')
        sf.write(wav, y, SR)
        subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-c:a', 'libvorbis', '-q:a', '6', dest], check=True)


def main():
    picks = json.load(open(sys.argv[1], encoding='utf-8'))
    live = os.path.join(arg('--live', LIVE), 'assets', 'mz')
    backup = arg('--backup', os.path.join(HERE, '..', '..', 'backups-before-picked-sounds'))
    for root in (live, REPO_PACK):
        sj = os.path.join(root, 'sounds.json')
        events = json.load(open(sj, encoding='utf-8'))
        for event, p in picks.items():
            takes = p['takes'] if 'takes' in p else [p['take']]
            files = [event] if 'take' in p else ['%s_%d' % (event, n) for n in range(len(takes))]
            sounds = []
            for take, file in zip(takes, files):
                dest = os.path.join(root, 'sounds', file + '.ogg')
                if os.path.exists(dest):
                    b = os.path.join(backup, os.path.basename(os.path.dirname(root)) + '_' + os.path.basename(root), file + '.ogg')
                    os.makedirs(os.path.dirname(b), exist_ok=True)
                    if not os.path.exists(b):
                        shutil.copy2(dest, b)
                write_ogg(prepare(take, p.get('max')), dest)
                for pitch in p.get('pitches', [1.0]):
                    s = {'name': 'mz:' + file, 'volume': p.get('volume', 1.0)}
                    if pitch != 1.0:
                        s['pitch'] = pitch
                    sounds.append(s)
            events[event] = {'sounds': sounds}
            if p.get('vanilla'):
                vj = os.path.join(os.path.dirname(root), 'minecraft', 'sounds.json')
                vanilla = json.load(open(vj, encoding='utf-8')) if os.path.exists(vj) else {}
                vanilla[p['vanilla']] = {'replace': True, 'sounds': [{'name': 'mz:' + event, 'type': 'event'}]}
                os.makedirs(os.path.dirname(vj), exist_ok=True)
                with open(vj, 'w', encoding='utf-8') as f:
                    json.dump(vanilla, f, indent=1)
        with open(sj, 'w', encoding='utf-8') as f:
            json.dump(events, f, indent=1)
        print('installed', len(picks), 'events into', root)


if __name__ == '__main__':
    main()
