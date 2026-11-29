"""Prepares AI-generated takes (Stable Audio Open, from powerup_grab_jobs.json) for the game: mono (Minecraft only places
mono sounds), silence trimmed, the tail faded, levelled to the same loudness as the other pickup sounds, and given a
light dark, gritty finish (a gentle version of make_powerup_sounds.py's) so they sit with the rest.

    python prepare_takes.py <takes dir> <out sounds dir> [--prefix powerup_grab_] [--grit 0.25] [--dark 9000]

<takes dir>/<name>_<n>.wav -> <out sounds dir>/<prefix><name>_<n>.ogg, and prints the sounds.json entries' names.
Run it with the Stable Audio environment's Python (it has soundfile): %LOCALAPPDATA%/mz-audio-ai/sao/Scripts/python.exe
"""
import argparse
import glob
import os
import subprocess
import tempfile

import numpy as np
from scipy import signal
from scipy.io import wavfile
import soundfile as sf

SR = 44100
LOUDNESS = 0.16   # as make_powerup_sounds.py


def heard(x):
    k = signal.sosfilt(signal.butter(2, 100, 'high', fs=SR, output='sos'), x)
    k = k + 0.6 * signal.sosfilt(signal.butter(2, 1500, 'high', fs=SR, output='sos'), k)
    return np.sqrt(np.mean(k ** 2)) + 1e-9


def prepare(path, grit, dark):
    x, sr = sf.read(path, always_2d=True)
    x = x.mean(axis=1)
    if sr != SR:
        x = signal.resample_poly(x, SR, sr)
    x = signal.sosfilt(signal.butter(2, 30, 'high', fs=SR, output='sos'), x)
    if grit > 0:
        x = x / (np.abs(x).max() + 1e-9)
        x = (1 - grit) * x + grit * np.tanh(3 * x) / np.tanh(3)
    x = signal.sosfilt(signal.butter(4, dark, 'low', fs=SR, output='sos'), x)
    loud = np.where(np.abs(x) > 0.003 * np.abs(x).max())[0]
    x = x[max(0, loud[0] - int(0.005 * SR)):loud[-1] + int(0.05 * SR)]
    fade = min(len(x) // 4, int(0.15 * SR))
    x[-fade:] *= np.linspace(1, 0, fade) ** 1.5
    x[:int(0.002 * SR)] *= np.linspace(0, 1, int(0.002 * SR))
    x = x * LOUDNESS / heard(x)
    peak = np.abs(x).max()
    if peak > 0.89:
        x = np.tanh(x / peak * 1.5) / np.tanh(1.5) * 0.89
    return x


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('takes')
    ap.add_argument('out')
    ap.add_argument('--prefix', default='powerup_grab_')
    ap.add_argument('--grit', type=float, default=0.25)
    ap.add_argument('--dark', type=float, default=9000)
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    names = []
    with tempfile.TemporaryDirectory() as tmp:
        for path in sorted(glob.glob(os.path.join(a.takes, '*.wav'))):
            name = a.prefix + os.path.splitext(os.path.basename(path))[0]
            x = prepare(path, a.grit, a.dark)
            wav = os.path.join(tmp, name + '.wav')
            wavfile.write(wav, SR, (np.clip(x, -1, 1) * 32767).astype(np.int16))
            subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '6',
                            os.path.join(a.out, name + '.ogg')], check=True)
            names.append(name)
            print('%s: %.2f s' % (name, len(x) / SR))
    print('NAMES', ' '.join(names))


if __name__ == '__main__':
    main()
