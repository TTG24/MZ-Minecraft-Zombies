"""The Nuke's burning zombies (mz:nuke_ignite, mz:zombie_burn, mz:zombie_burn_death), made from scratch (no samples).

Run:  python make_burn_sounds.py <sounds dir>   (the zombie-sounds pack's assets/mz/sounds)

  nuke_ignite_<n>       the fire catching it: a deep whoomp and a rush of flame that roars up and settles into crackling
  zombie_burn_<n>       its agonised, rasping wail as it burns (about the 2 s it burns), over the roar and crackle of the fire
  zombie_burn_death_<n> a last choked groan as it drops, the body hitting the ground, sizzling and popping embers

Mono, levelled like the other zombie sounds, the same on every run (fixed seeds). Helpers from make_denizen_sounds.py.
Needs numpy, scipy and ffmpeg. The sounds.json entries are printed at the end.
"""
import json
import os
import sys
import tempfile

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_denizen_sounds import SR, band, low, high, env, wander, voice, click, put, finish, save  # noqa: E402

TAKES = {'ignite': 3, 'burn': 4, 'death': 3}
NAMES = {'ignite': 'nuke_ignite', 'burn': 'zombie_burn', 'death': 'zombie_burn_death'}
LOUD = {'ignite': 0.17, 'burn': 0.16, 'death': 0.15}


def roar(rng, n, lo=90, hi=900, gust=3.0):
    """The body of a fire: low, rumbling noise that surges unevenly."""
    x = band(rng.normal(0, 1, n), lo, hi)
    surge = wander(rng, n, gust, 0.45)
    return x * np.clip(surge, 0.2, 2.0)


def crackle(rng, n, rate=35.0, lo=1500, hi=7000):
    """Wood-fire crackle: sharp pops at random, some bigger than others."""
    x = np.zeros(n)
    t = 0.0
    dur = n / SR
    while t < dur:
        size = rng.uniform(0.2, 1.0) ** 2.5
        f = rng.uniform(lo, hi * 0.6)
        put(x, click(rng, rng.uniform(0.002, 0.006), f, min(f * 2.5, hi)) * size, t)
        t += rng.exponential(1.0 / rate)
    return x


def sizzle(rng, n):
    return band(rng.normal(0, 1, n), 4000, 11000) * (0.6 + 0.4 * wander(rng, n, 12, 0.5))


def ignite(rng):
    dur = rng.uniform(0.95, 1.2)
    n = int(dur * SR)
    t = np.arange(n) / SR
    # the whoomp: a deep thump that drops in pitch
    f = 70 * np.exp(-t * 3) + 38
    thump = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 9)
    # the rush of flame: noise through a band that sweeps up as it catches, then settles
    rush = np.zeros(n)
    noise = rng.normal(0, 1, n)
    seg = int(0.02 * SR)
    peak_at = rng.uniform(0.12, 0.2)
    for i in range(0, n, seg):
        s = i / SR
        fc = 250 + 2600 * (s / peak_at if s < peak_at else np.exp(-(s - peak_at) * 2.2))
        rush[i:i + seg] = band(noise[max(0, i - 2000):i + seg], fc * 0.5, fc * 1.6)[-len(rush[i:i + seg]):]
    rush *= env(n, peak_at * 0.8, dur * 0.7, 1.4)
    fire = roar(rng, n, 80, 700) * env(n, 0.08, dur * 0.6)
    x = 1.1 * thump + 0.9 * rush + 0.5 * fire + 0.35 * crackle(rng, n, 25) * env(n, 0.15, 0.3)
    return x


def burn(rng):
    dur = rng.uniform(2.1, 2.5)
    n = int(dur * SR)
    x = np.zeros(n)
    # The wail: two or three agonised cries, each rising then breaking down, with ragged gasps between
    t = rng.uniform(0.03, 0.1)
    while t < dur - 0.35:
        cl = min(rng.uniform(0.55, 0.95), dur - t - 0.1)
        m = int(cl * SR)
        u = np.linspace(0, 1, m)
        base = rng.uniform(170, 230)
        top = base * rng.uniform(1.6, 2.1)
        f0 = base + (top - base) * np.sin(np.pi * np.clip(u * 1.25, 0, 1) * 0.5) ** 0.7
        f0 = f0 * (1 - 0.25 * np.clip((u - 0.7) / 0.3, 0, 1))  # breaking down at the end
        f0 = f0 * (1 + 0.035 * np.sin(2 * np.pi * rng.uniform(6, 9) * u * cl))  # a shaking voice
        cry = voice(rng, f0, rough=rng.uniform(70, 110), formants=((750, 1.0), (1250, 0.8), (2700, 0.5)),
                    breath=0.55, drive=4.5)
        cry *= env(m, 0.04, cl * 0.35, 1.3)
        put(x, cry, t)
        t += cl
        # a ragged gasp
        gl = rng.uniform(0.1, 0.2)
        gasp = band(rng.normal(0, 1, int(gl * SR)), 900, 4500) * env(int(gl * SR), gl * 0.6, 0.03)
        put(x, 0.35 * gasp, t)
        t += gl + rng.uniform(0.02, 0.08)
    fire = roar(rng, n, 70, 800, 4.0) * env(n, 0.05, 0.4)
    x = x + 0.55 * fire + 0.3 * crackle(rng, n, 40) + 0.1 * sizzle(rng, n) * env(n, 0.3, 0.4)
    return x


def death(rng):
    dur = rng.uniform(1.3, 1.6)
    n = int(dur * SR)
    x = np.zeros(n)
    # A last choked groan, falling away
    gl = rng.uniform(0.45, 0.6)
    m = int(gl * SR)
    u = np.linspace(0, 1, m)
    f0 = rng.uniform(150, 190) * (1 - 0.45 * u ** 1.2)
    groan = voice(rng, f0, rough=rng.uniform(40, 60), formants=((600, 1.0), (1100, 0.6), (2400, 0.3)), breath=0.7, drive=3.5)
    put(x, groan * env(m, 0.02, gl * 0.6, 1.2), 0)
    # The body hitting the ground
    hit = gl * rng.uniform(0.75, 0.95)
    k = int(0.18 * SR)
    tt = np.arange(k) / SR
    thud = (np.sin(2 * np.pi * np.cumsum(90 * np.exp(-tt * 6) + 45) / SR) * np.exp(-tt * 18)
            + 0.4 * low(rng.normal(0, 1, k), 400) * np.exp(-tt * 25))
    put(x, 1.2 * thud, hit)
    # The fire going on over it: sizzling and popping, dying down
    rest = n - int(hit * SR)
    tail = (0.5 * roar(rng, rest, 70, 600, 3.0) + 0.45 * crackle(rng, rest, 30) + 0.25 * sizzle(rng, rest))
    tail *= np.linspace(1, 0, rest) ** 1.4
    put(x, tail, hit)
    return x


MAKERS = {'ignite': ignite, 'burn': burn, 'death': death}


def main():
    folder = sys.argv[1]
    os.makedirs(folder, exist_ok=True)
    entries = {}
    with tempfile.TemporaryDirectory() as tmp:
        for kind, count in TAKES.items():
            names = []
            for i in range(count):
                rng = np.random.default_rng(7300 + 41 * list(TAKES).index(kind) + i)
                x = finish(MAKERS[kind](rng), LOUD[kind])
                name = '%s_%d' % (NAMES[kind], i)
                save(folder, name, x, tmp)
                names.append(name)
                print('%-22s %.2f s  peak %.2f' % (name, len(x) / SR, np.abs(x).max()))
            entries[NAMES[kind]] = {'sounds': [{'name': 'mz:' + nm, 'attenuation_distance': 32} for nm in names]}
    print(json.dumps(entries))


if __name__ == '__main__':
    main()
