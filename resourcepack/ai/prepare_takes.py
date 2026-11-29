"""Prepares AI-generated takes (Stable Audio Open, from powerup_grab_jobs.json) for the game: mono (Minecraft only places
mono sounds), silence trimmed, the tail faded, levelled to the same loudness as the other pickup sounds, and given a
light dark, gritty finish (a gentle version of make_powerup_sounds.py's) so they sit with the rest.

    python prepare_takes.py <takes dir> <out sounds dir> [--prefix powerup_grab_] [--grit 0.25] [--dark 9000] [--peak 0.9] [--attack]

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


def attack_start(x, share=0.3):
    """Where the main hit begins: the first 5 ms window at <share> of the loudest one, less 8 ms. (The model often puts a
    quiet lead-in before a gunshot or a click, and those have to sound right when the gun fires or the animation gets
    there.)"""
    w = int(0.005 * SR)
    e = np.sqrt(np.convolve(x ** 2, np.ones(w) / w, 'same'))
    first = int(np.argmax(e >= share * e.max()))
    return max(0, first - w // 2 - int(0.008 * SR))


def prepare(path, grit, dark, peak=None, attack=False):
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
    if attack:
        x = x[attack_start(x):]
    fade = min(len(x) // 4, int(0.15 * SR))
    x[-fade:] *= np.linspace(1, 0, fade) ** 1.5
    x[:int(0.002 * SR)] *= np.linspace(0, 1, int(0.002 * SR))
    if peak is not None:
        # by peak (gunshots and clicks: one hit and a tail, whose length would sway an average)
        return x * peak / (np.abs(x).max() + 1e-9)
    x = x * LOUDNESS / heard(x)
    top = np.abs(x).max()
    if top > 0.89:
        x = np.tanh(x / top * 1.5) / np.tanh(1.5) * 0.89
    return x


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('takes')
    ap.add_argument('out')
    ap.add_argument('--prefix', default='powerup_grab_')
    ap.add_argument('--grit', type=float, default=0.25)
    ap.add_argument('--dark', type=float, default=9000)
    ap.add_argument('--peak', type=float, default=None, help='level by peak (0..1) instead of by loudness')
    ap.add_argument('--attack', action='store_true', help='start at the main hit (shots and timed clicks)')
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    names = []
    with tempfile.TemporaryDirectory() as tmp:
        for path in sorted(glob.glob(os.path.join(a.takes, '*.wav'))):
            name = a.prefix + os.path.splitext(os.path.basename(path))[0]
            x = prepare(path, a.grit, a.dark, a.peak, a.attack)
            wav = os.path.join(tmp, name + '.wav')
            wavfile.write(wav, SR, (np.clip(x, -1, 1) * 32767).astype(np.int16))
            subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '6',
                            os.path.join(a.out, name + '.ogg')], check=True)
            names.append(name)
            print('%s: %.2f s' % (name, len(x) / SR))
    print('NAMES', ' '.join(names))


if __name__ == '__main__':
    main()
