"""Brings AI gun takes up close. Stable Audio's gunshots came out as a thin, bright crack with almost no low end and a peak
far above the body (crest 18-30 dB, against 8-15 for the synthesized shots in sounds.py): how a shot sounds from far off.
So, per take (already prepared by resourcepack/ai/prepare_takes.py --attack):

  shots     the synthesized shot's low end (below LOW_HZ, from sounds.py for the same kind of gun) laid under it as the
            close-up thump; then saturated until the crest of its first 150 ms is CREST_DB; levelled to SHOT_PEAK.
  others    (reload, inspect, aiming) saturated to CREST_DB over the whole take, levelled to CLICK_PEAK.

    python punch.py <in dir of .ogg> <out dir>     (shot takes are named ..shot_<kind>_<n>.ogg)

Run with the Stable Audio venv's Python (it has soundfile).
"""
import glob
import os
import subprocess
import sys
import tempfile

import numpy as np
import soundfile as sf
from scipy import signal
from scipy.io import wavfile

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..'))
import sounds  # noqa: E402  (tools/gun_models/sounds.py: the synthesized shots)

SR = 44100
LOW_HZ = 220
THUMP = 0.15          # the thump's level against the take's (both peak 1 before mixing)
CREST_DB = 13.0
SHOT_PEAK, CLICK_PEAK = 0.95, 0.8


def crest(x):
    return 20 * np.log10(np.abs(x).max() / (np.sqrt(np.mean(x ** 2)) + 1e-9))


def saturate(x, target, window):
    """tanh drive raised until the crest of x[:window] is at most target (dB)."""
    x = x / (np.abs(x).max() + 1e-9)
    for drive in np.arange(1.0, 12.01, 0.25):
        y = np.tanh(x * drive) / np.tanh(drive)
        if crest(y[:window]) <= target:
            return y
    return y


def thump(kind, n):
    low = sounds.shot('ai_thump_' + kind, kind, 1.0)
    low = signal.sosfiltfilt(signal.butter(4, LOW_HZ, 'low', fs=SR, output='sos'), low)
    low = low / (np.abs(low).max() + 1e-9)
    out = np.zeros(n)
    out[:min(n, len(low))] = low[:n]
    return out


def punch(path):
    x, sr = sf.read(path, always_2d=True)
    x = x.mean(axis=1)
    if sr != SR:
        x = signal.resample_poly(x, SR, sr)
    x = x / (np.abs(x).max() + 1e-9)
    name = os.path.basename(path)[:-4]
    if '_shot_' in name:
        kind = name.split('_shot_')[1].rsplit('_', 1)[0]
        x = x + THUMP * thump(kind, len(x))
        return saturate(x, CREST_DB, int(0.15 * SR)) * SHOT_PEAK
    return saturate(x, CREST_DB, len(x)) * CLICK_PEAK


def main():
    src, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        for p in sorted(glob.glob(os.path.join(src, '*.ogg'))):
            y = punch(p)
            fade = min(len(y) // 4, int(0.05 * SR))
            y[-fade:] *= np.linspace(1, 0, fade)
            wav = os.path.join(tmp, 'x.wav')
            wavfile.write(wav, SR, (np.clip(y, -1, 1) * 32767).astype(np.int16))
            subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '6',
                            os.path.join(out, os.path.basename(p))], check=True)
    print('done')


if __name__ == '__main__':
    main()
