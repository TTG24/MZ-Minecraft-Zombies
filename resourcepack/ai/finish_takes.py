"""Second-pass edits on chosen AI takes, after the owner's notes:

  tame   - a take that is "too extreme": no grit, duller top, fades after the opening, quieter.
  layer  - a take that "needs a whoosh": a whoosh take laid in under the start, rising into the hit.

    python finish_takes.py tame  <in.wav> <out.ogg> <amount 0..1>
    python finish_takes.py layer <in.wav> <whoosh.wav> <out.ogg> <whoosh level> <lead seconds>

Output is prepared like prepare_takes.py (mono, trimmed, levelled). Run with the Stable Audio venv's Python.
"""
import subprocess
import sys
import tempfile
import os

import numpy as np
from scipy import signal
from scipy.io import wavfile
import soundfile as sf

from prepare_takes import SR, LOUDNESS, heard


def load(path):
    x, sr = sf.read(path, always_2d=True)
    x = x.mean(axis=1)
    if sr != SR:
        x = signal.resample_poly(x, SR, sr)
    return signal.sosfilt(signal.butter(2, 30, 'high', fs=SR, output='sos'), x)


def envelope(x, attack, release):
    a, r = np.exp(-1 / (attack * SR)), np.exp(-1 / (release * SR))
    env = np.zeros_like(x)
    e = 0.0
    for i, v in enumerate(np.abs(x)):
        e = a * e + (1 - a) * v if v > e else r * e + (1 - r) * v
        env[i] = e
    return env


def finish(x, level=1.0):
    loud = np.where(np.abs(x) > 0.003 * np.abs(x).max())[0]
    x = x[max(0, loud[0] - int(0.005 * SR)):loud[-1] + int(0.05 * SR)]
    fade = min(len(x) // 4, int(0.15 * SR))
    x[-fade:] *= np.linspace(1, 0, fade) ** 1.5
    x[:int(0.002 * SR)] *= np.linspace(0, 1, int(0.002 * SR))
    x = x * LOUDNESS * level / heard(x)
    peak = np.abs(x).max()
    if peak > 0.89:
        x = np.tanh(x / peak * 1.5) / np.tanh(1.5) * 0.89
    return x


def tame(x, amount):
    """For a dense, bright wall of sound: a duller top, the body fading after the opening instead of staying flat
    (down by 12 dB x amount at the end), and quieter overall (-6 dB x amount)."""
    x = signal.sosfilt(signal.butter(2, 7000 - 3500 * amount, 'low', fs=SR, output='sos'), x)
    hit = int(np.argmax(envelope(x, 0.005, 0.05)))      # the opening's loudest point
    t = np.arange(len(x)) - hit
    decay = np.where(t > 0, 10 ** (-(12 * amount) * np.clip(t / (len(x) - hit), 0, 1) / 20), 1.0)
    return finish(x * decay, level=10 ** (-6 * amount / 20))


def layer(x, w, level, lead):
    """The whoosh starts <lead> s before the take and swells into it."""
    w = w / (np.abs(w).max() + 1e-9) * np.abs(x).max()
    w = signal.sosfilt(signal.butter(2, 6000, 'low', fs=SR, output='sos'), w)
    peak = int(np.argmax(envelope(w, 0.01, 0.05)))
    n = int(lead * SR)
    start = max(0, peak - n)                     # whoosh's swell lines up with the take's start
    w = w[start:]
    # ...and dies away once the take lands, so the take stays the loudest moment
    after = np.arange(len(w)) - n
    w = w * np.where(after > 0, np.clip(1 - after / (0.3 * SR), 0, 1) ** 2, 1.0)
    out = np.zeros(max(len(w), n + len(x)))
    out[:len(w)] += level * w
    out[n:n + len(x)] += x
    return finish(out)


def write(x, out):
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, 'x.wav')
        wavfile.write(wav, SR, (np.clip(x, -1, 1) * 32767).astype(np.int16))
        subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '6', out],
                       check=True)
    print('%s: %.2f s' % (out, len(x) / SR))


if __name__ == '__main__':
    mode = sys.argv[1]
    if mode == 'tame':
        write(tame(load(sys.argv[2]), float(sys.argv[4])), sys.argv[3])
    elif mode == 'layer':
        write(layer(load(sys.argv[2]), load(sys.argv[3]), float(sys.argv[5]), float(sys.argv[6])), sys.argv[4])
    else:
        sys.exit(__doc__)
