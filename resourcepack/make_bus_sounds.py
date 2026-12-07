"""The bus's sounds (mz:bus_*): an old diesel city bus, worn and loud.

  bus_engine  (2.0 s) the engine running: the diesel's chug (each cylinder firing, a knock in each), the exhaust's rumble, the
              rattle of the body on it. The plugin plays it over and over (overlapping a little: it fades in and out), its
              pitch up with the bus's speed (0.72 idling to about 1.4 flat out)
  bus_start   (2.6 s) started up: the starter grinding, the engine catching and revving, settling to a fast idle
  bus_horn    (1.3 s) two blasts of an old two-note horn, rough and brassy
  bus_brake   (1.5 s) pulling in: the brakes squealing, the air brakes' hiss, a clunk as it settles
  bus_hit     (0.6 s) something run down: a heavy thump on the front, a crunch, the plough's metal ringing
  bus_door_open, bus_door_close  (1.1 s, 1.25 s) the folding doors: a hiss of air, the leaves swinging, the thump at
              the end in time with the plugin's 0.7 s swing
  bus_idle    (2.0 s) stopped: the body shaking on the idling engine, ticking, creaking (played over and over)
  bus_drive   (2.0 s) driving: the tyres' roar, bumps, rattles, wind (over and over, pitched up with the speed)

The plugin plays them following the bus (World.playSound with an entity), the hit where it hit.

Run:  python make_bus_sounds.py [sounds dir ...]   (default: ./assets/mz/sounds next to this script)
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
from make_powerup_hums import SR, add_events, bp, hp, lp, ramps, save, verb  # noqa: E402
from make_powerup_active import thud  # noqa: E402

PEAK = 0.85


def seconds(d):
    return np.arange(int(d * SR)) / SR


def env(t, a, b, c, d):
    up = np.clip((t - a) / max(b - a, 1e-6), 0, 1)
    down = np.clip((d - t) / max(d - c, 1e-6), 0, 1)
    e = np.minimum(up, down)
    return e * e * (3 - 2 * e)


def level(x, loudness):
    heard = hp(x, 180, 1)
    x = x * loudness / (np.sqrt(np.mean(heard ** 2)) + 1e-12)
    return np.tanh(x / PEAK) * PEAK if np.abs(x).max() > PEAK else x


def finish(x, dark_hz):
    x = hp(x, 25, 2)
    x = lp(x, dark_hz, 4)
    return np.tanh(1.3 * x / (np.abs(x).max() + 1e-12)) / np.tanh(1.3)


def diesel(t, rng, f0, load=0.5):
    """A diesel at firing rate f0 (Hz, may change over t): a knock each firing (a click of bandpassed noise ringing in the
    block), an uneven pulse under it (the cylinders aren't alike), the exhaust's rumble and the body's rattle."""
    n = len(t)
    f0 = np.broadcast_to(f0, t.shape).astype(float)
    phase = np.cumsum(f0) / SR
    noise = rng.standard_normal(n)
    # the firings: a pulse at each whole phase, every sixth a little stronger (one cylinder worn)
    k = np.floor(phase).astype(int)
    fire = np.zeros(n)
    edges = np.nonzero(np.diff(k))[0] + 1
    for i, e in enumerate(edges):
        fire[e] = 1.0 + (0.35 if k[e] % 6 == 0 else 0.0) + 0.15 * rng.standard_normal()
    # each knock rings in the block (a short resonance) and thumps in the exhaust
    knock = signal.lfilter(*signal.iirpeak(720, 4, fs=SR), fire * 8) + signal.lfilter(*signal.iirpeak(1300, 6, fs=SR), fire * 4)
    thump = lp(signal.lfilter([1], [1, -0.995], fire), 160, 2)
    thump = thump - lp(thump, 20, 1)
    # the pulse under it: a lopsided saw at the firing rate and half of it
    pulse = signal.sawtooth(2 * np.pi * phase) + 0.6 * signal.sawtooth(np.pi * phase + 0.7)
    pulse = lp(pulse, 260, 2)
    rumble = lp(noise, 140, 2) * (0.6 + 0.4 * np.sin(2 * np.pi * phase))
    rattle = bp(noise, 2000, 4500) * (0.5 + 0.5 * np.sin(2 * np.pi * phase * 0.5)) ** 4
    x = (0.9 + load) * thump * 3 + 0.5 * knock * (0.6 + load) + 0.55 * pulse + 0.7 * rumble + 0.08 * rattle
    return x


def bus_engine(rng):
    t = seconds(2.0)
    # a little uneven, as old engines are
    f0 = 31 * (1 + 0.012 * np.sin(2 * np.pi * 1.5 * t) + 0.006 * np.sin(2 * np.pi * 3.7 * t + 1))
    x = diesel(t, rng, f0, 0.5)
    x = 0.85 * x + 0.15 * verb(x, rng, 0.4, 0.08, 1500)
    return ramps(x, 0.15, 0.15), 0.11, 2600


def bus_start(rng):
    t = seconds(2.6)
    n = len(t)
    noise = rng.standard_normal(n)
    # the starter: a grinding whine and the engine turning over in slow chugs
    crank = (t < 0.85)
    whine = signal.sawtooth(2 * np.pi * np.cumsum(520 + 120 * np.clip(t / 0.8, 0, 1)) / SR) * 0.25
    whine = bp(whine, 300, 2500) * env(t, 0.0, 0.03, 0.75, 0.9)
    chug_f = 7 + 4 * np.clip(t / 0.8, 0, 1)
    chug = (0.5 + 0.5 * np.sin(2 * np.pi * np.cumsum(chug_f) / SR)) ** 3
    turning = lp(noise, 300, 2) * chug * crank * 2.2 + bp(noise, 900, 3000) * chug * crank * 0.3
    # it catches: a cough, a roar, revving up and settling to a fast idle
    f0 = np.where(t < 0.85, 8, 0) + np.where(t >= 0.85, 28 + 34 * np.exp(-(t - 1.25) ** 2 / 0.08) * (t > 0.85) + 10 * np.exp(-np.maximum(t - 1.4, 0) / 0.5), 0)
    f0 = lp(f0, 6, 1) + 6
    run = diesel(t, rng, f0, 0.9) * env(t, 0.8, 0.9, 2.2, 2.6)
    cough = thud(t, 0.86, 70, 0.12, noise) * 1.2 + bp(noise, 400, 2500) * env(t, 0.85, 0.86, 0.9, 1.05) * 0.8
    x = turning + whine + 1.1 * run + cough
    x = 0.85 * x + 0.15 * verb(x, rng, 0.8, 0.2, 2000)
    return ramps(x, 0.005, 0.3), 0.12, 5000


def horn_blast(t, start, length, rng):
    """One blast of a two-note horn: two buzzy reeds a sixth apart, through a brassy bell, a bit out of tune."""
    s = t - start
    on = (s >= 0) & (s < length)
    e = np.clip(s / 0.03, 0, 1) * np.clip((length - s) / 0.06, 0, 1) * on
    notes = (277.2, 349.2)
    src = sum(signal.sawtooth(2 * np.pi * f * (1 + 0.004 * np.sin(2 * np.pi * 5.5 * t + i)) * t) for i, f in enumerate(notes))
    src = src + 0.6 * signal.square(2 * np.pi * notes[0] * 0.5 * t, 0.3)
    bell = signal.lfilter(*signal.iirpeak(1100, 2.5, fs=SR), src) + signal.lfilter(*signal.iirpeak(2300, 3, fs=SR), src) * 0.6 + 0.3 * src
    return np.tanh(2.2 * bell / (np.abs(bell).max() + 1e-12)) * e


def bus_horn(rng):
    t = seconds(1.3)
    x = horn_blast(t, 0.0, 0.38, rng) + horn_blast(t, 0.5, 0.65, rng)
    x = 0.8 * x + 0.2 * verb(x, rng, 1.0, 0.25, 3500)
    return ramps(x, 0.002, 0.15), 0.16, 6000


def bus_brake(rng):
    t = seconds(1.5)
    n = len(t)
    noise = rng.standard_normal(n)
    # the brakes squealing as it stops, wavering
    sq = np.sin(2 * np.pi * np.cumsum(2400 + 180 * np.sin(2 * np.pi * 7 * t) - 300 * t) / SR)
    squeal = sq * env(t, 0.0, 0.05, 0.3, 0.5) * 0.35
    # the air brakes letting go: a hard hiss
    hiss = hp(noise, 2200, 2) * (np.exp(-np.maximum(t - 0.45, 0) / 0.45) * (t >= 0.45)) * np.clip((t - 0.45) / 0.01, 0, 1)
    hiss = hiss + 0.4 * bp(noise, 900, 2500) * np.exp(-np.maximum(t - 0.45, 0) / 0.2) * (t >= 0.45)
    # settling on its springs
    clunk = thud(t, 0.42, 80, 0.14, noise) + 0.4 * thud(t, 0.43, 420, 0.04, noise)
    x = squeal + 0.9 * hiss + clunk
    x = 0.85 * x + 0.15 * verb(x, rng, 0.8, 0.2, 4000)
    return ramps(x, 0.003, 0.2), 0.13, 9000


def bus_hit(rng):
    t = seconds(0.6)
    n = len(t)
    noise = rng.standard_normal(n)
    body = 1.6 * thud(t, 0.0, 70, 0.12, noise) + 0.8 * thud(t, 0.005, 160, 0.07, noise)
    crunch = bp(noise, 700, 3500) * np.exp(-t / 0.05) * (0.6 + 0.4 * rng.standard_normal(n).clip(-1, 1))
    ring = sum(np.sin(2 * np.pi * f * t) * np.exp(-t / d) for f, d in ((612, 0.18), (1385, 0.12), (2210, 0.08))) * 0.25
    x = body + 0.7 * crunch + ring
    x = 0.85 * x + 0.15 * verb(x, rng, 0.5, 0.12, 3000)
    return ramps(x, 0.001, 0.1), 0.14, 7000


def air(t, noise, start, decay, bright=3000):
    """Air let out of a valve: a sharp hiss dying away over `decay` seconds."""
    s = t - start
    e = np.clip(s / 0.008, 0, 1) * np.exp(-np.maximum(s, 0) / decay) * (s >= 0)
    return (hp(noise, bright, 2) + 0.4 * bp(noise, 700, bright)) * e


def door_swing(t, rng, noise, start, length):
    """The leaves folding over `length` seconds from `start` (as the plugin moves them: eased in and out): the air they
    push, the panels rattling in their frames and the hinges squeaking, loudest at full speed, halfway."""
    u = np.clip((t - start) / length, 0, 1)
    speed = 6 * u * (1 - u) / 1.5
    whoosh = bp(noise, 250, 1400) * speed * 0.35
    clicks = (rng.random(len(t)) < speed * 0.0025) * rng.uniform(0.3, 1.0, len(t))
    rattle = signal.lfilter(*signal.iirpeak(2600, 8, fs=SR), clicks) + 0.7 * signal.lfilter(*signal.iirpeak(4100, 10, fs=SR), clicks)
    squeak = np.sin(2 * np.pi * np.cumsum(1150 + 300 * u + 40 * np.sin(2 * np.pi * 9 * t)) / SR) * speed ** 2 * 0.06
    return whoosh + 0.6 * rattle + squeak


def clunk(t, start, noise, heavy):
    """The leaves hitting their stops (or each other): a thump, and the steel frame ringing."""
    s = np.maximum(t - start, 0)
    ring = sum(np.sin(2 * np.pi * f * s) * np.exp(-s / d) for f, d in ((870, 0.07), (1630, 0.05), (2480, 0.03))) * (t >= start)
    return thud(t, start, 95 if heavy else 150, 0.1 if heavy else 0.07, noise) * (1.5 if heavy else 1.0) + 0.3 * ring


def bus_door_open(rng):
    """The doors opening (0.7 s, as the plugin swings them): the valve's click and a hiss of air, the leaves folding
    back, a clunk as they hit their stops."""
    t = seconds(1.1)
    noise = rng.standard_normal(len(t))
    x = (0.4 * thud(t, 0.0, 900, 0.01, noise) + 0.8 * air(t, noise, 0.0, 0.22, 2800) + door_swing(t, rng, noise, 0.06, 0.66)
         + clunk(t, 0.76, noise, False) + 0.15 * air(t, noise, 0.8, 0.12, 4000))
    x = 0.85 * x + 0.15 * verb(x, rng, 0.5, 0.12, 4000)
    return ramps(x, 0.002, 0.15), 0.12, 9000


def bus_door_close(rng):
    """The doors shutting: a hiss, the leaves swinging to, slamming together (rubber edges, a heavy thump, the panels
    rattling) and the lock's pssht."""
    t = seconds(1.25)
    noise = rng.standard_normal(len(t))
    slap = lp(noise, 500, 2) * np.exp(-np.maximum(t - 0.76, 0) / 0.03) * (t >= 0.76)
    shake = bp(noise, 1800, 4500) * np.exp(-np.maximum(t - 0.77, 0) / 0.08) * (t >= 0.77) * (0.5 + 0.5 * np.sin(2 * np.pi * 38 * t)) ** 2
    x = (0.4 * thud(t, 0.0, 800, 0.01, noise) + 0.7 * air(t, noise, 0.0, 0.18, 2200) + door_swing(t, rng, noise, 0.06, 0.66)
         + clunk(t, 0.76, noise, True) + 0.8 * slap + 0.5 * shake + 0.55 * air(t, noise, 0.86, 0.1, 3500))
    x = 0.85 * x + 0.15 * verb(x, rng, 0.5, 0.12, 4000)
    return ramps(x, 0.002, 0.15), 0.13, 9000


def bus_idle(rng):
    """Stopped (2.0 s, over and over, over the engine): the body shaking on the idling engine (loose panels and the
    windows' bars buzzing), tappets ticking, the frame creaking, the air tank topping itself up."""
    t = seconds(2.0)
    n = len(t)
    noise = rng.standard_normal(n)
    shake = (0.5 + 0.5 * np.sin(2 * np.pi * 15.5 * t)) ** 6
    buzz = bp(noise, 1500, 4000) * shake * 0.25 + bp(noise, 300, 900) * shake * 0.3
    ticks = np.zeros(n)
    for s in np.arange(0.02, 2.0, 1 / 15.5):
        ticks[int(s * SR)] = 0.6 + 0.4 * rng.random()
    tick = signal.lfilter(*signal.iirpeak(3300, 12, fs=SR), ticks) * 0.5
    creak = np.sin(2 * np.pi * np.cumsum(180 + 60 * np.sin(2 * np.pi * 0.7 * t)) / SR) * env(t, 0.7, 0.9, 1.2, 1.45)
    creak = bp(creak * (1 + 0.8 * signal.square(2 * np.pi * 31 * t, 0.2)), 200, 2000) * 0.15
    compressor = bp(noise, 500, 1800) * (0.5 + 0.5 * np.sin(2 * np.pi * 24 * t)) ** 2 * 0.12
    x = buzz + tick + creak + compressor + 0.35 * lp(noise, 120, 2)
    x = 0.85 * x + 0.15 * verb(x, rng, 0.4, 0.08, 2500)
    return ramps(x, 0.15, 0.15), 0.07, 6000


def bus_drive(rng):
    """Driving (2.0 s, over and over, over the engine; the plugin raises its pitch and volume with the speed): the tyres
    roaring on the road, its bumps knocking through the body, the body rattling, the wind through the open windows,
    something loose clanking now and then."""
    t = seconds(2.0)
    n = len(t)
    noise = rng.standard_normal(n)
    roar = lp(bp(noise, 70, 700), 500, 2) * (1 + 0.25 * np.sin(2 * np.pi * 3.1 * t) + 0.15 * np.sin(2 * np.pi * 7.3 * t))
    bumps = sum(thud(t, s, 60 + 30 * rng.random(), 0.09, noise) * (0.6 + 0.6 * rng.random())
                for s in np.sort(rng.uniform(0.1, 1.8, 6)))
    jolt = (0.5 + 0.5 * np.sin(2 * np.pi * 11 * t + 2 * np.sin(2 * np.pi * 1.3 * t))) ** 5
    rattle = bp(noise, 1400, 4500) * jolt * 0.35
    wind = hp(noise, 900, 2) * (0.6 + 0.4 * np.sin(2 * np.pi * 0.5 * t + 1)) * 0.12
    clank = sum(clunk(t, s, noise, False) for s in (0.55, 1.42)) * 0.5
    x = 1.2 * roar + 0.8 * bumps + rattle + wind + clank
    x = 0.85 * x + 0.15 * verb(x, rng, 0.4, 0.08, 3000)
    return ramps(x, 0.15, 0.15), 0.1, 5500


SOUNDS = {"bus_engine": bus_engine, "bus_start": bus_start, "bus_horn": bus_horn, "bus_brake": bus_brake, "bus_hit": bus_hit,
          "bus_door_open": bus_door_open, "bus_door_close": bus_door_close, "bus_idle": bus_idle, "bus_drive": bus_drive}


def main():
    folders = sys.argv[1:] or [os.path.join(os.path.dirname(os.path.abspath(__file__)), "assets", "mz", "sounds")]
    everything = {}
    for name, make in SOUNDS.items():
        rng = np.random.default_rng(sum(map(ord, name)) * 7919)
        x, loudness, dark = make(rng)
        x = level(finish(x, dark), loudness)
        everything[name] = x
        print(f"{name:12s} {len(x) / SR:.2f} s  peak {np.abs(x).max():.2f}  rms {np.sqrt(np.mean(x ** 2)):.3f}")
    for folder in folders:
        os.makedirs(folder, exist_ok=True)
        for name, x in everything.items():
            save(folder, name, x)
        sounds_json = os.path.join(os.path.dirname(os.path.normpath(folder)), "sounds.json")
        added = add_events(sounds_json, everything) if os.path.exists(sounds_json) else 0
        print(f"{len(everything)} files -> {folder}; {added} events added to {sounds_json}")
    gap = np.zeros(int(0.6 * SR))
    # the engine as the plugin plays it: idling, then faster (overlapping copies, sped up)
    loop = []
    for pitch in (0.72, 0.72, 0.9, 1.1, 1.3, 1.4, 1.4):
        k = np.interp(np.arange(0, len(everything["bus_engine"]), pitch), np.arange(len(everything["bus_engine"])), everything["bus_engine"])
        loop.append(k[:int(len(k) - 0.2 * SR)] if pitch else k)
    order = [everything["bus_start"], np.concatenate(loop), everything["bus_horn"], everything["bus_brake"], everything["bus_hit"],
             everything["bus_door_open"], everything["bus_door_close"], np.tile(everything["bus_idle"], 2), np.tile(everything["bus_drive"], 2)]
    path = os.path.join(tempfile.gettempdir(), "bus_sounds_preview.wav")
    wavfile.write(path, SR, (np.clip(np.concatenate([np.concatenate([p, gap]) for p in order]), -1, 1) * 32767).astype(np.int16))
    print("preview (start, engine speeding up, horn, brake, hit):", path)


if __name__ == "__main__":
    main()
