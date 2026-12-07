"""The Pack-a-Punch machine's sounds (mz:pap_*), dark and other-worldly like the power-ups', nothing bright repeating:

  pap_insert    (1.4 s) the gun laid on the rollers, a metal scrape and the rollers whirring up, the void breathing in,
                a heavy clunk as it is swallowed, and a low gulp falling away into the dark
  pap_working   (2.15 s, the gun's 2 s inside) the machine at work: a sub drone swelling, a ghostly choir rising out of it, an airy shimmer
                swirling round (the aether), a heartbeat that quickens, bowed metal groaning, all rising to the end
  pap_done      (2.6 s) the gun given back: a rush of air out, a deep boom, the choir opening into a full dark chord and
                the shimmer blooming over it, dying away into the drone
  pap_knuckles  (0.9 s) the hands laced together and pushed out: a rustle, then the knuckles cracking, three and a pair

The plugin plays them (PapMachines): the first three at the machine for everyone near, the knuckles at the player.

Run:  python make_pap_sounds.py [sounds dir ...]   (default: ./assets/mz/sounds next to this script)
Each sounds dir's ../sounds.json gets the events added (the ones already there are left as they are).
Needs numpy, scipy and ffmpeg (run with plain python: they are in the user's site-packages).
"""
import os
import sys
import tempfile

import numpy as np
from scipy import signal
from scipy.io import wavfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_powerup_hums import SR, add_events, bp, hp, lp, place, ramps, save, tone, verb, wander  # noqa: E402
from make_powerup_active import thud, vowels  # noqa: E402

PEAK = 0.85


def seconds(d):
    return np.arange(int(d * SR)) / SR


def env(t, a, b, c, d):
    """0 before a, rising to 1 at b, 1 to c, falling to 0 at d (smooth)."""
    up = np.clip((t - a) / max(b - a, 1e-6), 0, 1)
    down = np.clip((d - t) / max(d - c, 1e-6), 0, 1)
    e = np.minimum(up, down)
    return e * e * (3 - 2 * e)


def choir(t, rng, notes, mouth, vib=4.6, air=0.35):
    """A ghostly choir: each voice a breathy saw with its own vibrato, through a mouth (oo -> ah as mouth goes 0 -> 1)."""
    n = len(t)
    src = sum(signal.sawtooth(2 * np.pi * f * t + 0.45 * np.sin(2 * np.pi * (vib + 0.37 * i) * t + 1.3 * i))
              for i, f in enumerate(notes))
    src = src + air * rng.standard_normal(n)
    x = vowels(src, mouth)
    return x / (np.abs(x).max() + 1e-12)


def shimmer(t, rng, lo, hi, swirl):
    """The aether: airy noise in a band that sweeps up and down `swirl` times a second, the band's air comb-filtered so it
    sings faintly (a moving phaser), like wind through something enormous and far away."""
    n = len(t)
    noise = rng.standard_normal(n)
    out = np.zeros(n)
    centre = np.sqrt(lo * hi) * (1 + 0.35 * np.sin(2 * np.pi * swirl * t))
    # a few overlapping bands following the swirl, each weighted by how near the band centre is
    for f in np.geomspace(lo, hi, 7):
        w = np.exp(-(np.log(f / centre)) ** 2 / 0.08)
        out += bp(noise, f * 0.92, f * 1.08) * w
    delay = (0.002 + 0.0012 * np.sin(2 * np.pi * 0.7 * t)) * SR
    idx = np.clip(np.arange(n) - delay, 0, n - 1)
    out = out + 0.7 * np.interp(idx, np.arange(n), out)
    return out / (np.abs(out).max() + 1e-12)


def drone(t, base=36.75):
    """A sub drone with a tritone in it, two saws beating slowly against each other, kept low."""
    saw = lambda f: signal.sawtooth(2 * np.pi * f * t)  # noqa: E731
    return lp(saw(base) + saw(base * 1.006) + 0.6 * saw(base * 1.414) + 0.4 * saw(base * 2.003), 200, 4)


def finish(x, dark_hz):
    x = hp(x, 28, 2)
    x = lp(x, dark_hz, 4)
    return np.tanh(1.2 * x / (np.abs(x).max() + 1e-12)) / np.tanh(1.2)


def level(x, loudness):
    heard = hp(x, 180, 1)
    x = x * loudness / (np.sqrt(np.mean(heard ** 2)) + 1e-12)
    return np.tanh(x / PEAK) * PEAK if np.abs(x).max() > PEAK else x


# ------------------------------------------------------------------------------------------------------------ sounds
def pap_insert(rng):
    t = seconds(1.4)
    n = len(t)
    noise = rng.standard_normal(n)
    # the gun laid on the rollers: a metal scrape, falling
    scrape = bp(noise, 1400, 3800) * env(t, 0.0, 0.02, 0.12, 0.3) * (0.7 + 0.3 * np.sin(2 * np.pi * 90 * t))
    # the rollers whirring up (a motor rising, a ripple as they turn)
    f = 55 + 95 * np.clip(t / 0.55, 0, 1) ** 0.7
    motor = signal.sawtooth(2 * np.pi * np.cumsum(f) / SR) * (0.6 + 0.4 * np.sin(2 * np.pi * 23 * t))
    motor = lp(motor, 600, 2) * env(t, 0.05, 0.2, 0.5, 0.62)
    # the void breathing in, swelling to the clunk
    breath = lp(bp(noise, 250, 2400), 1800) * np.clip((t - 0.15) / 0.42, 0, 1) ** 3 * (t < 0.6)
    # the clunk as it is swallowed: heavy, with metal in it
    clunk = 1.4 * thud(t, 0.6, 95, 0.16, noise) + 0.5 * thud(t, 0.6, 520, 0.035, noise) + 0.3 * thud(t, 0.63, 330, 0.05, noise)
    # a low gulp falling away into the dark
    s = np.maximum(t - 0.62, 0)
    gulp = np.sin(2 * np.pi * np.cumsum(70 * np.exp(-s / 0.35) + 30) / SR) * (t > 0.62) * np.exp(-s / 0.3)
    x = 0.35 * scrape + 0.45 * motor + 0.5 * breath + clunk + 0.8 * gulp + 0.25 * drone(t) * env(t, 0.3, 0.6, 0.7, 1.4)
    x = 0.75 * x + 0.25 * verb(x, rng, 1.2, 0.35, 2200)
    return ramps(x, 0.002, 0.2), 0.09, 4500


def pap_working(rng):
    D = 2.15  # the gun is inside 2 s (gameSettings.packAPunchSeconds); the end runs into pap_done
    t = seconds(D)
    n = len(t)
    p = t / t[-1]
    rise = p ** 1.4
    sub = drone(t) * (0.4 + 0.6 * env(t, 0, 0.5, D - 0.2, D))
    # the choir rising out of it: D minor with a ninth, sliding up a little as it builds, the mouth opening
    bend = 1 + 0.03 * rise
    voices = choir(t * bend, rng, (146.83, 174.61, 220.0, 329.63), 0.2 + 0.7 * rise)
    voices *= env(t, 0.12, 0.85, D - 0.12, D)
    air = shimmer(t, rng, 1500, 5200, 1.1 + 1.6 * rise) * (0.25 + 0.75 * rise)
    # a heartbeat that quickens: beats closer and closer together
    beats, at, gap = np.zeros(n), 0.1, 0.55
    while at < D - 0.12:
        beats += thud(t, at, 52, 0.12) + 0.6 * thud(t, at + 0.16 * gap / 0.55, 47, 0.1)
        at += gap
        gap = max(0.2, gap * 0.82)
    # bowed metal groaning: a resonant moan whose pitch wanders and climbs
    fm = 210 * (1 + 0.25 * rise) * (1 + 0.04 * wander(rng, n, 2))
    bow = signal.sawtooth(2 * np.pi * np.cumsum(fm) / SR) + 0.4 * rng.standard_normal(n)
    metal = sum(bp(bow, f * 0.97, f * 1.03) for f in (420, 1130, 1810)) * (0.3 + 0.7 * wander(rng, n, 0.8) ** 2)
    metal /= np.abs(metal).max() + 1e-12
    x = 0.55 * sub + 0.45 * voices + 0.3 * air + 0.7 * beats + 0.18 * metal * env(t, 0.25, 0.75, D - 0.25, D)
    x = 0.7 * x + 0.3 * verb(x, rng, 1.6, 0.5, 3000)
    x *= 0.55 + 0.45 * rise  # building to the end
    return ramps(x, 0.05, 0.08), 0.085, 5600


def pap_done(rng):
    t = seconds(2.6)
    n = len(t)
    noise = rng.standard_normal(n)
    # a rush of air out of the slot
    rush = bp(noise, 300, 3000) * env(t, 0.0, 0.08, 0.12, 0.35)
    # a deep boom and the thud of the machine settling
    boom = 1.6 * thud(t, 0.12, 48, 0.45) + 0.6 * thud(t, 0.12, 110, 0.12, noise) + 0.35 * lp(noise, 160) * env(t, 0.1, 0.13, 0.2, 0.9)
    # the choir opening into a full dark chord (D minor, low A under it), held and dying away
    voices = choir(t, rng, (110.0, 146.83, 174.61, 220.0, 261.63, 349.23), 0.85, vib=4.2, air=0.25)
    voices *= env(t, 0.12, 0.35, 1.2, 2.5)
    # the shimmer blooming over it
    air = shimmer(t, rng, 2200, 6000, 0.6) * env(t, 0.1, 0.4, 0.9, 2.2)
    sub = drone(t, 36.75) * env(t, 0.1, 0.3, 1.6, 2.6)
    x = 0.4 * rush + boom + 0.5 * voices + 0.32 * air + 0.4 * sub
    x = 0.65 * x + 0.35 * verb(x, rng, 2.0, 0.7, 3200)
    return ramps(x, 0.002, 0.3), 0.095, 6000


def crack(t, at, rng, size=1.0):
    """One knuckle cracking: a sharp, bony click with a little knock of the finger behind it."""
    s = t - at
    on = s >= 0
    s = np.maximum(s, 0)
    noise = rng.standard_normal(len(t))
    click = noise * np.exp(-s / 0.0012)
    bone = bp(noise * np.exp(-s / 0.006), 1300, 3200)
    knock = np.sin(2 * np.pi * 160 * s) * np.exp(-s / 0.018)
    return (size * (0.9 * click + 0.8 * bone) + 0.5 * knock) * on


def pap_knuckles(rng):
    t = seconds(0.9)
    n = len(t)
    rustle = bp(rng.standard_normal(n), 500, 2200) * env(t, 0.0, 0.05, 0.12, 0.2) * (0.6 + 0.4 * wander(rng, n, 20))
    x = 0.25 * rustle
    for at, size in ((0.2, 1.0), (0.31, 0.8), (0.45, 1.1), (0.62, 0.9), (0.645, 0.7)):
        x += crack(t, at + 0.008 * rng.standard_normal(), rng, size)
    x = 0.85 * x + 0.15 * verb(x, rng, 0.3, 0.06, 4000)
    return ramps(x, 0.002, 0.05), 0.06, 7500


SOUNDS = {"pap_insert": pap_insert, "pap_working": pap_working, "pap_done": pap_done, "pap_knuckles": pap_knuckles}


def main():
    folders = sys.argv[1:] or [os.path.join(os.path.dirname(os.path.abspath(__file__)), "assets", "mz", "sounds")]
    everything = {}
    for name, make in SOUNDS.items():
        rng = np.random.default_rng(sum(map(ord, name)) * 104729)
        x, loudness, dark = make(rng)
        x = level(finish(x, dark), loudness)
        everything[name] = x
        print(f"{name:14s} {len(x) / SR:.2f} s  peak {np.abs(x).max():.2f}  rms {np.sqrt(np.mean(x ** 2)):.3f}")
    for folder in folders:
        os.makedirs(folder, exist_ok=True)
        for name, x in everything.items():
            save(folder, name, x)
        sounds_json = os.path.join(os.path.dirname(os.path.normpath(folder)), "sounds.json")
        added = add_events(sounds_json, everything) if os.path.exists(sounds_json) else 0
        print(f"{len(everything)} files -> {folder}; {added} events added to {sounds_json}")
    gap = np.zeros(int(0.8 * SR))
    path = os.path.join(tempfile.gettempdir(), "pap_sounds_preview.wav")
    order = [everything[k] for k in ("pap_insert", "pap_knuckles", "pap_working", "pap_done")]
    wavfile.write(path, SR, (np.clip(np.concatenate([np.concatenate([p, gap]) for p in order]), -1, 1) * 32767).astype(np.int16))
    print("preview (insert, knuckles, working, done):", path)


if __name__ == "__main__":
    main()
