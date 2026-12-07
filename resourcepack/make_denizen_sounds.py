"""The denizen's sounds (mz:denizen_*), made from scratch (no samples): a small, feral fog creature.

Run:  python make_denizen_sounds.py <sounds dir>   (the zombie-sounds pack's assets/mz/sounds)

  denizen_ambient_<n>  chittering: bursts of wet clicks, a rasping hiss, now and then a thin squeak (ZombieSounds, ~every 4-9 s)
  denizen_screech_<n>  a short, shrill, rasping shriek (when it comes out of the fog)
  denizen_attack_<n>   a hissing snarl ending in a snap of teeth (each claw)
  denizen_death_<n>    a squeal falling away into a wet gurgle
  denizen_step_<n>     a quick scrabble of claws (every ~0.7 blocks it crawls)

Every take is mono (Minecraft only places mono sounds), levelled to the loudness the other zombie sounds are heard at, and
the same on every run (fixed seeds). Needs numpy, scipy and ffmpeg. The sounds.json entries are printed at the end.
"""
import json
import os
import subprocess
import sys
import tempfile

import numpy as np
from scipy import signal
from scipy.io import wavfile

SR = 44100
TAKES = {'ambient': 4, 'screech': 4, 'attack': 4, 'death': 3, 'step': 4}
LOUD = {'ambient': 0.13, 'screech': 0.17, 'attack': 0.16, 'death': 0.16, 'step': 0.05}


# ------------------------------------------------------------------------------------------------------------ helpers

def t_of(seconds):
    return np.arange(int(seconds * SR)) / SR


def band(x, lo, hi, order=2):
    return signal.sosfilt(signal.butter(order, [lo, min(hi, SR / 2 - 100)], 'band', fs=SR, output='sos'), x)


def high(x, f):
    return signal.sosfilt(signal.butter(2, f, 'high', fs=SR, output='sos'), x)


def low(x, f):
    return signal.sosfilt(signal.butter(2, f, 'low', fs=SR, output='sos'), x)


def env(n, attack, release, curve=2.0):
    """0 -> 1 over `attack` seconds, held, 1 -> 0 over the last `release` seconds."""
    e = np.ones(n)
    a, r = max(1, int(attack * SR)), max(1, int(release * SR))
    e[:a] = np.linspace(0, 1, a) ** curve
    e[-r:] *= np.linspace(1, 0, r) ** curve
    return e


def wander(rng, n, rate, amount):
    """A slow random wobble around 1 (pitch jitter): smoothed noise at about `rate` Hz."""
    k = max(2, int(n / SR * rate) + 2)
    pts = rng.normal(0, amount, k)
    return 1 + np.interp(np.linspace(0, k - 1, n), np.arange(k), pts)


def voice(rng, f0, rough=55.0, formants=((1100, 1.0), (2500, 0.7), (3900, 0.4)), breath=0.35, drive=2.5):
    """A rasping creature voice following the pitch curve f0 (Hz per sample): a buzzy pulse with jitter, shaped by
    formant bands, rough (amplitude-modulated at about `rough` Hz, unevenly), with breath noise, driven into grit."""
    n = len(f0)
    f = f0 * wander(rng, n, 30, 0.03)
    phase = np.cumsum(f) / SR
    src = 2 * (phase % 1.0) - 1                       # sawtooth
    src = src + 0.6 * np.sign(np.sin(2 * np.pi * phase * 2))  # a hollow, buzzy edge
    noise = rng.normal(0, 1, n)
    out = np.zeros(n)
    for fc, gain in formants:
        out += gain * band(src + breath * noise, fc * 0.8, fc * 1.25)
    am = 1 - 0.55 * (0.5 + 0.5 * np.sin(2 * np.pi * np.cumsum(rough * wander(rng, n, 8, 0.25)) / SR))
    out *= am
    out = np.tanh(drive * out / (np.abs(out).max() + 1e-9))
    return out


def click(rng, length=0.006, lo=1800, hi=5200):
    n = int(length * SR)
    c = rng.normal(0, 1, n) * np.exp(-np.linspace(0, 7, n))
    return band(np.concatenate([c, np.zeros(200)]), lo, hi)


def put(dst, src, at):
    i = int(at * SR)
    j = min(len(dst), i + len(src))
    if i < len(dst):
        dst[i:j] += src[:j - i]


def heard(x):
    """How loud it sounds (the ear weighs the low end down)."""
    k = high(x, 120)
    k = k + 0.6 * high(k, 1500)
    return np.sqrt(np.mean(k ** 2)) + 1e-9


def finish(x, loud):
    x = high(x, 70)
    x = x * (loud / heard(x))
    peak = np.abs(x).max()
    if peak > 0.95:
        x = np.tanh(x / peak * 1.2) * 0.95 / np.tanh(1.2)  # a soft limit rather than clipping
    fade = int(0.01 * SR)
    x[-fade:] *= np.linspace(1, 0, fade)
    return x


# ------------------------------------------------------------------------------------------------------------- sounds

def ambient(rng):
    dur = rng.uniform(1.5, 2.0)
    n = int(dur * SR)
    x = np.zeros(n)
    # Bursts of wet clicks, chattering faster towards the middle of each burst
    t = rng.uniform(0.02, 0.15)
    while t < dur - 0.25:
        burst = rng.uniform(0.18, 0.45)
        rate = rng.uniform(18, 32)
        s = 0.0
        while s < burst:
            k = np.sin(np.pi * s / burst)
            lo = rng.uniform(1500, 2600)
            put(x, click(rng, rng.uniform(0.003, 0.008), lo, lo * 2.4) * (0.4 + 0.6 * k) * rng.uniform(0.6, 1.0), t + s)
            s += 1 / (rate * (0.7 + 0.6 * k)) * rng.uniform(0.75, 1.25)
        t += burst + rng.uniform(0.12, 0.4)
    # A rasping hiss under it, breathing in and out
    hiss = band(rng.normal(0, 1, n), 2800, 7500) * (0.5 + 0.5 * np.sin(np.linspace(0, np.pi * rng.uniform(2, 4), n)) ** 2)
    x += 0.35 * hiss * env(n, 0.15, 0.3)
    # Now and then a thin, rising squeak
    if rng.random() < 0.75:
        sl = rng.uniform(0.18, 0.32)
        m = int(sl * SR)
        f0 = np.linspace(rng.uniform(1100, 1500), rng.uniform(1700, 2300), m) ** 1.0
        sq = voice(rng, f0, rough=rng.uniform(40, 70), formants=((1600, 1.0), (3200, 0.6)), breath=0.5) * env(m, 0.03, 0.12)
        put(x, 0.6 * sq, rng.uniform(0.2, dur - sl - 0.05))
    return x


def screech(rng):
    dur = rng.uniform(1.0, 1.35)
    n = int(dur * SR)
    t = np.linspace(0, 1, n)
    start, peak, end = rng.uniform(700, 950), rng.uniform(1500, 1900), rng.uniform(650, 900)
    rise = rng.uniform(0.12, 0.22)
    f0 = np.where(t < rise, start + (peak - start) * np.sqrt(t / rise),
                  peak + (end - peak) * np.clip((t - rise) / (1 - rise), 0, 1) ** 1.5)
    f0 = f0 * (1 + 0.04 * np.sin(2 * np.pi * rng.uniform(9, 14) * t * dur))  # a shrill trill
    x = voice(rng, f0, rough=rng.uniform(55, 80), formants=((1300, 1.0), (2700, 0.9), (4200, 0.5)), breath=0.45, drive=3.5)
    x *= env(n, 0.025, dur * 0.45, 1.5)
    # A sharp intake of breath right before it
    pre = band(rng.normal(0, 1, int(0.12 * SR)), 2500, 8000) * env(int(0.12 * SR), 0.09, 0.02)
    return np.concatenate([0.4 * pre, x])


def attack(rng):
    hs = rng.uniform(0.08, 0.14)
    hiss = band(rng.normal(0, 1, int(hs * SR)), 3000, 8500) * env(int(hs * SR), 0.05, 0.02)
    sn = rng.uniform(0.28, 0.38)
    m = int(sn * SR)
    f0 = np.linspace(rng.uniform(380, 480), rng.uniform(560, 700), m)
    snarl = voice(rng, f0, rough=rng.uniform(65, 90), formants=((700, 1.0), (1700, 0.8), (3100, 0.4)), breath=0.6, drive=4)
    snarl *= env(m, 0.02, 0.08, 1.5)
    snap = np.zeros(int(0.04 * SR))
    put(snap, 2.2 * click(rng, 0.004, 900, 6000), 0)
    put(snap, 0.8 * low(click(rng, 0.012, 150, 900), 900), 0)
    x = np.zeros(int((hs + sn + 0.25) * SR))
    put(x, 0.45 * hiss, 0)
    put(x, snarl, hs - 0.02)
    put(x, snap, hs + sn - 0.04)
    put(x, 0.6 * click(rng, 0.003, 1200, 5000), hs + sn - 0.01)  # the teeth meeting
    return x


def death(rng):
    sq = rng.uniform(0.5, 0.7)
    m = int(sq * SR)
    t = np.linspace(0, 1, m)
    f0 = rng.uniform(1300, 1600) * (1 - 0.75 * t ** 1.3)
    rough = np.linspace(50, 30, m)
    x1 = voice(rng, f0, rough=float(rough.mean()), formants=((1200, 1.0), (2500, 0.7), (3600, 0.35)), breath=0.5, drive=3)
    x1 *= env(m, 0.02, sq * 0.5, 1.3)
    # The gurgle: wet bubbles, each a quick downward blip, thinning out
    gl = rng.uniform(0.55, 0.75)
    g = np.zeros(int(gl * SR))
    s = 0.0
    while s < gl - 0.05:
        bl = rng.uniform(0.012, 0.03)
        k = int(bl * SR)
        fb = rng.uniform(220, 650)
        ph = np.cumsum(np.linspace(fb, fb * 0.55, k)) / SR
        b = np.sin(2 * np.pi * ph) * np.exp(-np.linspace(0, 5, k))
        put(g, b * (1 - s / gl) * rng.uniform(0.5, 1.0), s)
        s += rng.uniform(0.02, 0.07) * (1 + 1.5 * s / gl)
    g = low(g + 0.15 * low(rng.normal(0, 1, len(g)), 500) * np.linspace(1, 0, len(g)), 1400)
    x = np.zeros(m + len(g))
    put(x, x1, 0)
    put(x, 1.4 * g, sq * 0.8)
    return x


def step(rng):
    taps = rng.integers(3, 6)
    x = np.zeros(int(0.42 * SR))
    s = 0.0
    for _ in range(taps):
        lo = rng.uniform(1300, 2200)
        n = int(rng.uniform(0.012, 0.03) * SR)
        scratch = band(rng.normal(0, 1, n), lo, lo * 2.6) * np.exp(-np.linspace(0, 4, n))
        thump = low(rng.normal(0, 1, int(0.02 * SR)), 260) * np.exp(-np.linspace(0, 6, int(0.02 * SR)))
        put(x, scratch * rng.uniform(0.6, 1.0), s)
        put(x, 0.35 * thump, s)
        put(x, 0.5 * click(rng, 0.003, 2500, 7000), s + rng.uniform(0.0, 0.01))  # a claw tip
        s += rng.uniform(0.04, 0.07)
    return x


MAKERS = {'ambient': ambient, 'screech': screech, 'attack': attack, 'death': death, 'step': step}


def save(folder, name, x, tmp):
    wav = os.path.join(tmp, name + '.wav')
    wavfile.write(wav, SR, (np.clip(x, -1, 1) * 32767).astype(np.int16))
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '6',
                    os.path.join(folder, name + '.ogg')], check=True)


def main():
    folder = sys.argv[1]
    os.makedirs(folder, exist_ok=True)
    entries = {}
    with tempfile.TemporaryDirectory() as tmp:
        for kind, count in TAKES.items():
            names = []
            for i in range(count):
                rng = np.random.default_rng(4100 + 37 * list(TAKES).index(kind) + i)
                x = finish(MAKERS[kind](rng), LOUD[kind])
                name = 'denizen_%s_%d' % (kind, i)
                save(folder, name, x, tmp)
                names.append(name)
                print('%-20s %.2f s  peak %.2f' % (name, len(x) / SR, np.abs(x).max()))
            # Footsteps fade out sooner: they are many
            far = 12 if kind == 'step' else 24
            entries['denizen_' + kind] = {'sounds': [{'name': 'mz:' + n, 'attenuation_distance': far} for n in names]}
    print(json.dumps(entries))


if __name__ == '__main__':
    main()
