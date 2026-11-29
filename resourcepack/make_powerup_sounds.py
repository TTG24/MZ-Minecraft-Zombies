"""Synthesized power-up pickup sounds, the first version of mz:powerup_grab_<power-up>. The pack now uses AI takes
instead (Stable Audio Open; resourcepack/ai/), so this only writes to a folder you name. All synthesized, nothing recorded:

  max_ammo       two metallic chamber clacks, a rattle of cartridges, a low minor figure ending on a wrong note
  insta_kill     a quick intake into a short hard strike, a crack, and a dissonant, ominous death toll of bells
  double_points  two heavy, sour coin strikes, metal on metal, a dull rattle
  nuke           a rising whoosh into a deep explosion and a long crackling rumble
  carpenter      three hammer knocks on wood, a saw rasp, a low minor chime
  fire_sale      a fire whoosh with crackles, then a cash-register clank and low, sour bells ("cha-ching")

Run:  python make_powerup_sounds.py <sounds dir> [more dirs ...]
Dark and gritty: the bells and chimes low, in minor and clashing intervals with a detuned double, a low hit under each,
then distortion and a lo-fi crush (GRIT), nothing above about 6 kHz (DARK_HZ), and a dark room.
Each is levelled to the same loudness as the ear hears it. Needs numpy, scipy and ffmpeg.
"""
import os
import subprocess
import sys
import tempfile

import numpy as np
from scipy import signal
from scipy.io import wavfile

SR = 44100
LOUDNESS = 0.16   # the ear-weighted level every sound is set to (then limited to a 0.89 peak)
GRIT = 0.6        # distortion and lo-fi crush (0 = clean)
DARK_HZ = 6000    # nothing above this
UNDERHIT = 0.7    # a low hit under the start of each sound
rng = np.random.default_rng(11)


# ------------------------------------------------------------------------------------------------------------ helpers
def T(sec):
    return np.arange(int(sec * SR)) / SR


def buf(sec):
    return np.zeros(int(sec * SR))


def put(out, x, at):
    i = int(at * SR)
    n = min(len(x), len(out) - i)
    if n > 0:
        out[i:i + n] += x[:n]


def band(x, lo, hi, order=2):
    return signal.sosfilt(signal.butter(order, [lo, min(hi, SR * 0.45)], 'band', fs=SR, output='sos'), x)


def low(x, f, order=2):
    return signal.sosfilt(signal.butter(order, f, 'low', fs=SR, output='sos'), x)


def high(x, f, order=2):
    return signal.sosfilt(signal.butter(order, f, 'high', fs=SR, output='sos'), x)


def decay(sec, tau, attack=0.002):
    t = T(sec)
    e = np.exp(-t / tau)
    a = int(attack * SR)
    if a:
        e[:a] *= np.linspace(0, 1, a)
    return e


def bell(f, sec=1.2, tau=0.35, bright=1.0):
    """A struck bell, with a second one a little out of tune under it (metallic and wrong, not pretty): out-of-tune
    partials, the high ones dying first."""
    return bell1(f, sec, tau, bright) + 0.6 * bell1(f * 1.013, sec, tau * 0.9, bright)


def bell1(f, sec=1.2, tau=0.35, bright=1.0):
    t = T(sec)
    x = np.zeros(len(t))
    for ratio, amp, d in ((1, 1, 1), (2.01, 0.55 * bright, 0.6), (2.76, 0.35 * bright, 0.45), (4.07, 0.25 * bright, 0.3),
                          (5.43, 0.12 * bright, 0.2)):
        x += amp * np.sin(2 * np.pi * f * ratio * t + rng.uniform(0, 6)) * np.exp(-t / (tau * d))
    x[:int(0.002 * SR)] *= np.linspace(0, 1, int(0.002 * SR))
    return x


def click(sec=0.03, lo=1500, hi=6000, tau=0.006):
    return band(rng.standard_normal(int(sec * SR)), lo, hi) * decay(sec, tau, 0.0005)


def thump(f0, f1, sec, tau):
    """A low hit: a sine sliding down from f0 to f1."""
    t = T(sec)
    f = f1 + (f0 - f1) * np.exp(-t / (sec * 0.25))
    return np.sin(2 * np.pi * np.cumsum(f) / SR) * decay(sec, tau, 0.001)


def whoosh(sec, f0, f1, tau=None):
    """Noise through a band sweeping from f0 to f1, swelling up."""
    n = int(sec * SR)
    x = rng.standard_normal(n)
    out = np.zeros(n)
    block = 1024
    for i in range(0, n, block):
        p = i / n
        c = f0 * (f1 / f0) ** p
        out[i:i + block] = band(x[i:i + block], c * 0.6, c * 1.6)
    env = np.linspace(0, 1, n) ** 2
    return low(out * env, 9000)


def room(x, sec=0.8, wet=0.15, tone=4000):
    m = int(sec * SR)
    t = np.arange(m) / SR
    ir = low(rng.standard_normal(m) * np.exp(-t * 6), tone)
    ir[:int(0.01 * SR)] = 0
    w = signal.fftconvolve(x, ir)[:len(x)]
    return x + wet * w / (np.abs(w).max() + 1e-9) * np.abs(x).max()


def heard(x):
    k = high(x, 100)
    k = k + 0.6 * high(k, 1500)
    return np.sqrt(np.mean(k ** 2)) + 1e-9


def grit(x):
    """Distortion, then a lo-fi crush (held samples, coarse steps) mixed in, then nothing above DARK_HZ."""
    if GRIT <= 0:
        return low(x, DARK_HZ, 4)
    x = x / (np.abs(x).max() + 1e-9)
    d = np.tanh((1 + 4 * GRIT) * x) / np.tanh(1 + 4 * GRIT)
    hold = 4                                                    # about 11 kHz
    crushed = np.repeat(d[::hold], hold)[:len(d)]
    steps = 2 ** 7
    crushed = np.round(crushed * steps) / steps
    y = (1 - 0.5 * GRIT) * d + 0.5 * GRIT * crushed
    return low(y, DARK_HZ, 4)


def finish(x, tail=0.6):
    # a low hit under the start
    start = np.argmax(np.abs(x) > 0.05 * np.abs(x).max())
    hit = thump(75, 32, 0.6, 0.18) * UNDERHIT * np.abs(x).max()
    put(x, hit, start / SR)
    x = grit(x)
    x = np.pad(x, (0, int(tail * SR)))
    x = room(x, 1.1, 0.22, 2500)
    loud = np.where(np.abs(x) > 0.002 * np.abs(x).max())[0]
    x = x[:loud[-1] + int(0.05 * SR)]
    fade = int(0.08 * SR)
    x[-fade:] *= np.linspace(1, 0, fade)
    x = x * LOUDNESS / heard(x)
    peak = np.abs(x).max()
    if peak > 0.89:
        x = np.tanh(x / peak * 1.5) / np.tanh(1.5) * 0.89  # (soft limit)
    return x


# ------------------------------------------------------------------------------------------------------------- sounds
def max_ammo():
    out = buf(1.4)
    for at, f in ((0.0, 1900), (0.13, 2300)):                       # chamber clacks: a click with a metal ring
        put(out, click(0.04, 1500, 7000, 0.007) * 1.2, at)
        put(out, np.sin(2 * np.pi * f * T(0.12)) * decay(0.12, 0.02) * 0.4, at)
        put(out, thump(220, 120, 0.08, 0.02) * 0.6, at)
    for i in range(6):                                              # cartridges rattling
        put(out, click(0.02, 3000, 9000, 0.003) * rng.uniform(0.3, 0.6), 0.25 + i * 0.035 + rng.uniform(0, 0.01))
    for i, f in enumerate((220, 262, 330, 311)):                    # a falling-back minor figure: A C E Eb (the last wrong)
        put(out, bell(f, 1.0, 0.3, 0.8) * 0.45, 0.48 + i * 0.1)
    return out


def insta_kill():
    out = buf(2.0)
    swell = whoosh(0.28, 600, 5000) * 0.45                          # a quick intake...
    put(out, swell, 0.0)
    put(out, thump(140, 45, 0.5, 0.12) * 1.2, 0.28)                 # ...a short, hard strike (not the nuke's long blast)
    put(out, click(0.08, 800, 6000, 0.02) * 1.1, 0.28)              # crack
    for f, a in ((233, 0.5), (247, 0.45), (330, 0.35), (466, 0.25)):   # Bb3 B3 E4 Bb4: an ugly, ominous death toll
        put(out, bell(f, 1.6, 0.6, 1.3) * a, 0.29)
    return out


def double_points():
    out = buf(1.2)
    put(out, bell(392, 1.2, 0.35, 0.9) * 0.6, 0.0)                  # two heavy coins: G4...
    put(out, bell(466, 1.2, 0.4, 0.9) * 0.6, 0.14)                  # ...Bb4 (minor, not bright)
    put(out, click(0.05, 1500, 5000, 0.01) * 0.6, 0.0)              # metal on metal
    put(out, click(0.05, 1500, 5000, 0.01) * 0.6, 0.14)
    sh = band(rng.standard_normal(int(0.8 * SR)), 2500, 5500) * decay(0.8, 0.25, 0.05) * 0.12   # a dull rattle
    put(out, sh, 0.14)
    return out


def nuke():
    out = buf(3.0)
    put(out, whoosh(0.4, 200, 4000) * 0.6, 0.0)                     # incoming
    put(out, thump(90, 22, 2.2, 0.7) * 1.6, 0.4)                    # the blast: a long sub drop
    rumble = low(rng.standard_normal(int(2.4 * SR)), 300, 4) * decay(2.4, 0.8, 0.01)
    put(out, rumble * 5, 0.4)
    crack = band(rng.standard_normal(int(0.4 * SR)), 300, 5000) * decay(0.4, 0.06, 0.001)
    put(out, crack * 1.4, 0.4)
    debris = np.zeros(int(2.0 * SR))
    for i in range(40):                                             # crackling after
        put(debris, click(0.02, 1000, 5000, 0.004) * rng.uniform(0.05, 0.25) * np.exp(-i / 18), rng.uniform(0, 1.8))
    put(out, debris, 0.55)
    return np.tanh(out * 1.4)


def carpenter():
    out = buf(1.5)
    for i in range(3):                                              # hammer on wood
        at = i * 0.17
        put(out, thump(240, 150, 0.12, 0.03) * 0.9, at)
        put(out, band(rng.standard_normal(int(0.06 * SR)), 600, 2500) * decay(0.06, 0.012) * 0.9, at)
        put(out, np.sin(2 * np.pi * 420 * T(0.1)) * decay(0.1, 0.025) * 0.3, at)   # the wood's ring
    saw_t = T(0.42)                                                 # a saw stroke
    strokes = 0.5 + 0.5 * np.sign(np.sin(2 * np.pi * 9 * saw_t))
    saw = band(rng.standard_normal(len(saw_t)), 2000, 7000) * strokes * np.sin(np.pi * saw_t / 0.42) * 0.35
    put(out, saw, 0.5)
    put(out, bell(262, 0.9, 0.3, 0.8) * 0.4, 0.95)                  # done: C4, Eb4 (minor)
    put(out, bell(311, 0.9, 0.3, 0.8) * 0.4, 1.03)
    return out


def fire_sale():
    out = buf(1.8)
    fire = whoosh(0.6, 400, 2500) * 0.7                             # flames
    put(out, fire, 0.0)
    for i in range(25):                                             # crackle
        put(out, click(0.015, 1500, 8000, 0.003) * rng.uniform(0.1, 0.4), rng.uniform(0.05, 0.75))
    put(out, click(0.06, 1000, 6000, 0.015) * 1.2, 0.62)            # the register drawer: clank
    put(out, thump(300, 160, 0.1, 0.03) * 0.6, 0.62)
    put(out, bell(659, 1.1, 0.3, 0.8) * 0.5, 0.66)                  # cha-ching, low and sour: E5, then Bb4 + E5 (a tritone)
    put(out, bell(466, 1.1, 0.35, 0.8) * 0.45, 0.78)
    put(out, bell(659, 1.1, 0.35, 0.8) * 0.3, 0.78)
    return out


SOUNDS = {'max_ammo': max_ammo, 'insta_kill': insta_kill, 'double_points': double_points, 'nuke': nuke,
          'carpenter': carpenter, 'fire_sale': fire_sale}


def save(folder, name, x, tmp):
    wav = os.path.join(tmp, name + '.wav')
    wavfile.write(wav, SR, (np.clip(x, -1, 1) * 32767).astype(np.int16))
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '6',
                    os.path.join(folder, name + '.ogg')], check=True)


def main():
    folders = sys.argv[1:]
    if not folders:   # (the pack now has the AI takes: don't overwrite them by accident)
        sys.exit('Give the folder to write to. The pack (assets/mz/sounds) now uses the AI takes; see resourcepack/ai/.')
    with tempfile.TemporaryDirectory() as tmp:
        for key, fn in SOUNDS.items():
            x = finish(fn())
            for folder in folders:
                os.makedirs(folder, exist_ok=True)
                save(folder, 'powerup_grab_' + key, x, tmp)
            print('powerup_grab_%s: %.2f s, peak %.2f' % (key, len(x) / SR, np.abs(x).max()))
    print('%d sounds -> %s' % (len(SOUNDS), ', '.join(folders)))


if __name__ == '__main__':
    main()
