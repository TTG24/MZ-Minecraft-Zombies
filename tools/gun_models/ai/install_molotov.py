"""Puts the Molotov's AI takes (Stable Audio Open, from molotov_jobs.json) into a guns pack: every take of each sound as a
random variant of its event.

  molotov.light    lighting the rag as it is thrown        the strike brought to the start, cut at 1.2 s
  molotov.shatter  the bottle bursting into flames          the smash brought to the start, cut at 1.8 s
  molotov.burn     the fire burning (the plugin plays it again every 3.5 s while the fire lasts)
                   each take's steady stretch, its level evened out, looped with crossfades to 3.8 s, faded in and out

    python install_molotov.py <takes dir: molotov_<name>_<n>.wav> <pack dir>

Run with the Stable Audio venv's Python (it has soundfile). Run it again after sounds.py, which rewrites sounds.json.
"""
import json
import os
import sys

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from install_ai import SR, load, write_ogg  # noqa: E402

TAKES = (0, 1, 2)
# event -> (attenuation distance, peak)
EVENTS = {'light': (16, 0.75), 'shatter': (32, 0.95), 'burn': (20, 0.8)}
BURN_LENGTH = 3.8
BURN_RMS = 0.12
XFADE = 0.3


def envelope(x, seconds):
    w = max(1, int(seconds * SR))
    return np.sqrt(np.convolve(x ** 2, np.ones(w) / w, 'same')) + 1e-9


def attack_start(x, share=0.3):
    """The first 5 ms window at <share> of the loudest one, less 8 ms."""
    e = envelope(x, 0.005)
    first = int(np.argmax(e >= share * e.max()))
    return max(0, first - int(0.0105 * SR))


def fade(x, fade_in, fade_out):
    x = x.copy()
    a, b = int(fade_in * SR), int(fade_out * SR)
    if a:
        x[:a] *= np.linspace(0, 1, a)
    if b:
        x[-b:] *= np.linspace(1, 0, b) ** 2
    return x


def one_shot(x, cut):
    x = x[attack_start(x):]
    x = x[:int(cut * SR)]
    return fade(x, 0, min(0.25, len(x) / SR / 3))


def burn(x):
    """The steady part (within 12 dB of its loudest 0.25 s), its level evened out (no more than +9 dB anywhere), then
    looped with crossfades to BURN_LENGTH."""
    e = envelope(x, 0.25)
    loud = e.max()
    start = int(np.argmax(e >= loud * 0.5))
    end = start
    while end < len(x) and e[end] >= loud * 10 ** (-12 / 20):
        end += 1
    part = x[start:end]
    if len(part) < int(1.0 * SR):
        part = x[start:start + int(1.0 * SR)]
    pe = envelope(part, 0.2)
    gain = np.minimum(np.median(pe) / pe, 10 ** (9 / 20))
    part = part * gain
    n, xf = int(BURN_LENGTH * SR), int(XFADE * SR)
    out = part.copy()
    while len(out) < n:
        ramp = np.linspace(0, 1, xf)
        nxt = part
        joined = out[-xf:] * np.sqrt(1 - ramp) + nxt[:xf] * np.sqrt(ramp)
        out = np.concatenate([out[:-xf], joined, nxt[xf:]])
    return fade(out[:n], 0.25, 0.5)


def main():
    takes, pack = sys.argv[1], sys.argv[2]
    root = os.path.join(pack, 'assets', 'mzguns')
    path = os.path.join(root, 'sounds.json')
    with open(path, encoding='utf-8') as f:
        events = json.load(f)
    for name, (distance, peak) in EVENTS.items():
        variants = []
        for t in TAKES:
            x = load(os.path.join(takes, 'molotov_%s_%d.wav' % (name, t)))
            y = burn(x) if name == 'burn' else one_shot(x, 1.2 if name == 'light' else 1.8)
            if name == 'burn':
                # levelled by its average (the takes' crackles differ: by peak, one came out 9 dB quieter), peaks rounded off
                y = y * (BURN_RMS / (np.sqrt(np.mean(y ** 2)) + 1e-9))
                y = peak * np.tanh(y / peak)
            else:
                y = y / (np.abs(y).max() + 1e-9) * peak
            write_ogg(os.path.join(root, 'sounds', 'molotov', '%s_%d.ogg' % (name, t)), y)
            variants.append({'name': 'mzguns:molotov/%s_%d' % (name, t), 'attenuation_distance': distance})
            print('molotov.%s take %d: %.2f s' % (name, t, len(y) / SR))
        events['molotov.' + name] = {'sounds': variants}
    with open(path, 'w', encoding='utf-8') as f:
        json.dump(events, f, indent=1)


if __name__ == '__main__':
    main()
