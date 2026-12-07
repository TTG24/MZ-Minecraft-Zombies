"""The hum of a power-up lying on the ground (mz:powerup_hum_<power-up>_*), a different one for each power-up:

  max_ammo       haunted metal: a low drone, the crate's metal moaning as if bowed, whispers coming and going
  insta_kill     an ominous, dissonant drone over a slow double thump, like a heartbeat, and a low growl swelling
  double_points  two low tones a half step apart grinding, a ghostly wail, a rasping breath in and out
  nuke           a deep rumble swelling and falling, an air-raid siren wailing far off, the odd Geiger tick
  carpenter      a coffin: a hollow, woody drone, the lid creaking, two slow knocks from inside
  fire_sale      a low hum under a crackling, roaring fire, a faint choir of ghosts singing over it

Run:  python make_powerup_hums.py [sounds dir ...]   (default: ./assets/mz/sounds next to this script)
Each sounds dir's ../sounds.json gets the events added (the ones already there are left as they are).

As with the repair loop (make_repair_loop.py), Minecraft cannot change the volume of a playing sound, so each 4 s loop is
cut into pieces the plugin plays back to back (PowerUpManager.Drop):
  powerup_hum_<p>_in       the first IN_SEGS segments, fading in
  powerup_hum_<p>_seg_<k>  segment k of the loop (SEG seconds each, SEGS of them)
  powerup_hum_<p>_out_<k>  the loop from segment k on, fading out over OUT seconds (picked up, or gone)
Each piece runs XF seconds past its end, fading out while the next fades in, so pieces that arrive a little late or early
still join without a gap or a click. SEG, SEGS and IN_SEGS must match PowerUpManager. Tones are whole multiples of
1 / LOOP Hz so they repeat exactly; everything else is folded over the loop's start. Dark like the pickup sounds (nothing
above DARK_HZ, a little grit), and each is levelled to the same loudness as the ear hears it.
Needs numpy, scipy and ffmpeg (Minecraft only plays mono Ogg Vorbis for positional sounds).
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
SEG = 0.5  # seconds per segment = 10 ticks
SEGS = 8  # 4 s loop
IN_SEGS = 2  # fade in over the first second
OUT = 0.6  # fade out length
XF = 0.06  # overlap between pieces
LOOP = SEG * SEGS
EXTRA = 1.0  # rendered past the loop's end, folded over its start
SETTLE = 0.5  # rendered before it, for the filters to settle, then cut off
DARK_HZ = 5000
LOUDNESS = 0.08  # the ear-weighted RMS every hum is set to
PEAK = 0.8


# ------------------------------------------------------------------------------------------------------------ helpers
def lp(x, fc, order=2):
    return signal.sosfilt(signal.butter(order, fc, "low", fs=SR, output="sos"), x)


def hp(x, fc, order=2):
    return signal.sosfilt(signal.butter(order, fc, "high", fs=SR, output="sos"), x)


def bp(x, lo, hi, order=2):
    return signal.sosfilt(signal.butter(order, [lo, min(hi, SR * 0.45)], "band", fs=SR, output="sos"), x)


def tone(t, f, phase=0.0):
    """A sine; f should be a multiple of 1 / LOOP Hz so it repeats exactly over the loop."""
    return np.sin(2 * np.pi * f * t + phase)


def wander(rng, n, rate):
    """Smooth random control signal in [-1, 1], drifting at roughly `rate` Hz."""
    x = lp(rng.standard_normal(n), rate, 2)
    return x / (np.abs(x).max() + 1e-12)


def clicks(rng, n, per_second, decay, amp_spread=0.7):
    """Sparse random impulses, each a short decaying burst: crackles, ticks."""
    out = np.zeros(n)
    count = rng.poisson(per_second * n / SR)
    length = int(decay * 6 * SR)
    env = np.exp(-np.arange(length) / (decay * SR))
    for at in rng.integers(0, n - length, count):
        a = 1 - amp_spread * rng.random()
        out[at:at + length] += a * env * rng.standard_normal(length)
    return out


def pulses(t, period, at, width):
    """1 for `width` seconds starting `at` seconds into every `period`, smoothed: a gate that repeats exactly."""
    phase = np.mod(t - at, period)
    g = (phase < width).astype(float)
    return lp(g, 30, 2)


def bump(t, a, b):
    """A smooth swell and fall from `a` to `b` seconds into every loop (0 outside)."""
    return np.sin(np.pi * np.clip((np.mod(t, LOOP) - a) / (b - a), 0, 1)) ** 2


def place(t, start, x):
    """x (samples) laid into a signal over t from `start` seconds on, cut off where t runs out."""
    out = np.zeros_like(t)
    i = int(round((start - t[0]) * SR))
    a, b = max(i, 0), min(i + len(x), len(t))
    if a < b:
        out[a:b] = x[a - i:b - i]
    return out


def each_loop(t, start, x):
    """x laid in at `start` seconds into every loop that t covers, so it repeats exactly."""
    out = np.zeros_like(t)
    for k in range(int(np.floor((t[0] - start - len(x) / SR) / LOOP)), int(np.ceil((t[-1] - start) / LOOP)) + 1):
        out += place(t, k * LOOP + start, x)
    return out


def verb(x, rng, length, decay, dark=2500):
    """Only the echo of x in a big, dark room (a noise tail dying away over `decay` seconds), at x's own peak."""
    s = np.arange(int(length * SR)) / SR
    ir = rng.standard_normal(len(s)) * np.exp(-s / decay)
    ir[0] = 0
    wet = lp(signal.fftconvolve(x, ir)[:len(x)], dark, 2)
    return wet * np.abs(x).max() / (np.abs(wet).max() + 1e-12)


def creak(rng, dur, lo=14, hi=45):
    """Old wood creaking (a lid, a hinge): stick and slip, the ticks speeding up and slowing again, each one ringing in
    the wood. `dur` seconds of samples."""
    n = int(dur * SR)
    p = np.arange(n) / n
    rate = (lo + (hi - lo) * np.sin(np.pi * p)) * (1 + 0.15 * wander(rng, n, 8))
    cycles = np.cumsum(rate) / SR
    ticks = (np.diff(np.floor(cycles), prepend=0) > 0) * (0.6 + 0.4 * rng.random(n))
    x = bp(ticks, 520, 600) + 0.8 * bp(ticks, 980, 1080) + 0.5 * bp(ticks, 1650, 1800)
    x *= np.sin(np.pi * p) ** 0.5
    return x / (np.abs(x).max() + 1e-12)


def knock(rng, f=130, decay=0.09):
    """A knock on hollow wood (a coffin lid): a low tone dropping a little, with the click of the knuckle. 0.5 s."""
    s = np.arange(int(0.5 * SR)) / SR
    body = np.sin(2 * np.pi * f * s * (1 - 0.2 * np.minimum(s / decay, 1))) * np.exp(-s / decay)
    x = bp(body + 0.5 * rng.standard_normal(len(s)) * np.exp(-s / 0.003), 80, 700)
    return x / (np.abs(x).max() + 1e-12)


# ---------------------------------------------------------------------------------------------------------- the hums
# Each spooky in its own way, like Double points' (the first): a dark drone, then its own creature or haunting on top.

def max_ammo(t, rng):
    """Haunted metal: a low drone with a tritone in it, the ammo crate's metal moaning as if bowed (each ring warbling
    and swelling on its own), and whispers that come and go."""
    n = len(t)
    drone = tone(t, 55) + tone(t, 55.25, 0.7) + 0.5 * (tone(t, 77.75, 1.3) + tone(t, 78, 2.1))
    metal = 0
    for i, (f, a) in enumerate(((206.25, 1.0), (309.75, 0.7), (465.5, 0.45), (694.5, 0.3))):
        warble = 0.8 * np.sin(2 * np.pi * 0.5 * t + i * 1.7)
        metal = metal + a * np.sin(2 * np.pi * f * t + warble) * (0.5 + 0.5 * tone(t, 0.25 * (i % 2 + 1), i * 1.3)) ** 2
    noise = rng.standard_normal(n)
    syllables = np.clip(wander(rng, n, 4), 0, 1) ** 1.5
    whisper = (bp(noise, 600, 1000) + 0.7 * bp(noise, 1400, 2400)) * syllables * (0.4 + 0.6 * np.clip(wander(rng, n, 0.4), 0, 1))
    return 0.55 * drone + 0.3 * metal + 0.5 * whisper


def insta_kill(t, rng):
    """An ominous, dissonant drone over a slow double thump, like a heartbeat, and something growling low in its throat,
    swelling once a loop."""
    n = len(t)
    sub = tone(t, 41.25) + 0.55 * tone(t, 58.25, 0.4)  # (close to a tritone over it)
    sour = (tone(t, 233) + tone(t, 234, 0.3)) * (0.6 + 0.4 * tone(t, 0.25, 2.0))  # beating once a second
    thump_tone = tone(t, 48) + 0.5 * tone(t, 96)
    thumps = thump_tone * (pulses(t, 1.0, 0.0, 0.09) + 0.7 * pulses(t, 1.0, 0.26, 0.08))
    f = 68 * (1 + 0.04 * wander(rng, n, 3))
    throat = signal.sawtooth(2 * np.pi * np.cumsum(f) / SR) * (0.6 + 0.4 * tone(t, 27)) + 0.3 * rng.standard_normal(n)
    growl = (bp(throat, 380, 720) + 0.5 * bp(throat, 1000, 1400)) * bump(t, 0.4, 3.6)
    return 0.55 * sub + 0.22 * sour + 0.6 * thumps + 0.45 * growl


def double_points(t, rng):
    """Spooky (it had coin glints): two low tones a half step apart grinding, each beating against a twin a little off
    it, a ghostly wail swelling once a loop, and something breathing: a rasping breath in and out, once a loop."""
    low_pair = tone(t, 98) + tone(t, 98.5, 1.1)
    rub_pair = tone(t, 103.75) + tone(t, 104.25, 0.6)  # a half step up
    sub = tone(t, 49, 0.3)
    wail = np.sin(2 * np.pi * 415.25 * t + 1.2 * np.sin(2 * np.pi * 5 * t)) * (0.5 + 0.5 * tone(t, 0.25, -np.pi / 2))
    # the breath: noise that repeats every loop (so the fold joins it seamlessly), through a throat
    ph = np.mod(t, LOOP)
    loop_noise = rng.standard_normal(int(LOOP * SR))
    noise = loop_noise[np.round(ph * SR).astype(int) % len(loop_noise)]

    def bump(a, b):
        return np.sin(np.pi * np.clip((ph - a) / (b - a), 0, 1)) ** 2
    inhale = bp(noise, 900, 2600) * bump(0.2, 1.5)
    exhale = (bp(noise, 350, 1300) + 0.6 * bp(noise, 1700, 2500)) * bump(1.8, 3.8) * (0.65 + 0.35 * tone(t, 29))  # growled
    breath = 0.5 * inhale + exhale
    return 0.45 * low_pair + 0.4 * rub_pair + 0.3 * sub + 0.07 * wail + 1.1 * breath


def nuke(t, rng):
    """A deep rumble swelling and falling, an air-raid siren wailing up and down far off, and now and then the tick of a
    Geiger counter."""
    n = len(t)
    brown = np.cumsum(rng.standard_normal(n))
    rumble = lp(hp(brown, 20), 110, 4)
    rumble /= np.abs(rumble).max() + 1e-12
    swell = 0.55 + 0.45 * tone(t, 0.25, -np.pi / 2)  # up and down once a loop
    sub = tone(t, 36.75) + 0.4 * tone(t, 73.5, 0.5)
    # 300 Hz up to 480 and back once a loop (390 on average: whole cycles in the loop, so it joins)
    ph = 2 * np.pi * np.cumsum(390 - 90 * np.cos(2 * np.pi * t / LOOP)) / SR
    siren = lp(np.sin(ph) + 0.3 * np.sin(2 * ph) + 0.12 * np.sin(3 * ph), 1400, 2)
    siren = 0.35 * siren + verb(siren, rng, 1.6, 0.5, 1400)
    siren /= np.abs(siren).max() + 1e-12
    geiger = hp(clicks(rng, n, 3, 0.0015, 0.3), 1500)
    return 0.7 * rumble * swell + 0.45 * sub * (0.7 + 0.3 * swell) + 0.2 * siren + 0.3 * geiger


def carpenter(t, rng):
    """A coffin: a hollow, woody drone, its lid creaking once a loop, and two slow knocks from inside it."""
    saw = signal.sawtooth(2 * np.pi * 55 * t)
    body = 0.9 * bp(saw, 150, 210) + 0.6 * bp(saw, 320, 420) + 0.3 * lp(saw, 120)
    body *= 0.8 + 0.2 * tone(t, 0.5, 1.0)
    lid = each_loop(t, 0.6, creak(rng, 1.5))
    knocks = each_loop(t, 2.7, knock(rng, 120)) + 0.8 * each_loop(t, 3.15, knock(rng, 110))
    knocks = 0.7 * knocks + 0.3 * verb(knocks, rng, 0.8, 0.2, 1200)
    return 0.6 * body + 0.4 * lid + 0.9 * knocks


def fire_sale(t, rng):
    """A low hum with a tritone in it under a crackling, roaring fire, and a faint choir of ghosts singing over it."""
    n = len(t)
    hum = tone(t, 65.5) + 0.5 * tone(t, 131, 0.9) + 0.4 * tone(t, 92.75, 2.1)
    roar = lp(rng.standard_normal(n), 380, 4) * (0.6 + 0.4 * wander(rng, n, 0.6))
    roar /= np.abs(roar).max() + 1e-12
    crackle = bp(clicks(rng, n, 7, 0.004), 1000, 3600)
    pops = lp(clicks(rng, n, 1.2, 0.02), 700)
    choir = sum(signal.sawtooth(2 * np.pi * f * t + 0.6 * np.sin(2 * np.pi * (4.75 + 0.5 * i) * t + i))
                for i, f in enumerate((440.0, 523.25, 622.25)))
    choir = bp(choir, 380, 1100) * (0.4 + 0.6 * (0.5 + 0.5 * tone(t, 0.25, np.pi / 2)))
    choir /= np.abs(choir).max() + 1e-12
    return 0.45 * hum + 0.45 * roar + 0.25 * crackle + 0.4 * pops + 0.18 * choir


HUMS = {"max_ammo": max_ammo, "insta_kill": insta_kill, "double_points": double_points, "nuke": nuke,
        "carpenter": carpenter, "fire_sale": fire_sale}


# --------------------------------------------------------------------------------------------------------- the loop
def render(name, make):
    """LOOP + EXTRA of the hum, darkened and levelled, with the extra folded over the start so the loop joins."""
    rng = np.random.default_rng(sum(map(ord, name)) * 7919)  # the same hum every run
    n = int((SETTLE + LOOP + EXTRA) * SR)
    t = np.arange(n) / SR - SETTLE
    x = make(t, rng)
    x = hp(x, 28, 2)
    x = lp(x, DARK_HZ, 4)
    x = np.tanh(1.3 * x / (np.abs(x).max() + 1e-12)) / np.tanh(1.3)  # a little grit
    x = x[int(SETTLE * SR):]
    L, F = int(LOOP * SR), int(EXTRA * SR)
    loop = x[:L].copy()
    w = np.linspace(0, 1, F)
    loop[:F] = x[:F] * w + x[L:L + F] * (1 - w)
    # Levelled as the ear hears it (low tones count for less), then kept under PEAK
    heard = hp(np.tile(loop, 2), 180, 1)[L:]
    loop *= LOUDNESS / (np.sqrt(np.mean(heard ** 2)) + 1e-12)
    peak = np.abs(loop).max()
    if peak > PEAK:
        loop = np.tanh(loop / PEAK) * PEAK
    return loop


def piece(loop, start, length):
    """loop[start : start + length] (seconds), wrapping round."""
    s = int(round(start * SR))
    return np.take(loop, np.arange(s, s + int(round(length * SR))), mode="wrap").copy()


def ramps(x, fade_in, fade_out):
    a, b = int(fade_in * SR), int(fade_out * SR)
    if a:
        x[:a] *= np.linspace(0, 1, a)
    if b:
        x[-b:] *= np.linspace(1, 0, b)
    return x


def pieces_of(name, loop):
    out = {}
    p = piece(loop, 0, IN_SEGS * SEG + XF)
    env = np.clip(np.arange(len(p)) / (IN_SEGS * SEG * SR), 0, 1)
    p *= env * env * (3 - 2 * env)
    out[f"powerup_hum_{name}_in"] = ramps(p, 0, XF)
    for k in range(SEGS):
        out[f"powerup_hum_{name}_seg_{k}"] = ramps(piece(loop, k * SEG, SEG + XF), XF, XF)
        p = piece(loop, k * SEG, OUT)
        p *= np.cos(np.linspace(0, np.pi / 2, len(p))) ** 2
        out[f"powerup_hum_{name}_out_{k}"] = ramps(p, XF, 0)
    return out


def save(folder, name, x):
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, name + ".wav")
        wavfile.write(wav, SR, (np.clip(x, -1, 1) * 32767).astype(np.int16))
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-ac", "1", "-c:a", "libvorbis", "-q:a", "5",
                        os.path.join(folder, name + ".ogg")], check=True)


def add_events(sounds_json, names):
    """Adds an event for each piece to sounds.json, leaving every event already there alone."""
    with open(sounds_json, encoding="utf-8") as f:
        events = json.load(f)
    added = 0
    for name in names:
        if name not in events:
            events[name] = {"sounds": [{"name": "mz:" + name, "volume": 1.0}]}
            added += 1
    with open(sounds_json, "w", encoding="utf-8", newline="\n") as f:
        json.dump(events, f, indent=2)
        f.write("\n")
    return added


def preview(name, pieces):
    """What a player hears: fade in, the loop twice and a bit, picked up."""
    order = [pieces[f"powerup_hum_{name}_in"]] + [pieces[f"powerup_hum_{name}_seg_{k % SEGS}"]
                                                     for k in range(IN_SEGS, IN_SEGS + 2 * SEGS + 3)]
    order.append(pieces[f"powerup_hum_{name}_out_{(IN_SEGS + 2 * SEGS + 3) % SEGS}"])
    starts, total = [], 0.0
    for i in range(len(order)):
        starts.append(total)
        total += IN_SEGS * SEG if i == 0 else SEG
    out = np.zeros(int((total + OUT) * SR) + 1)
    for s, x in zip(starts, order):
        i = int(round(s * SR))
        out[i:i + len(x)] += x
    return out


def main():
    folders = sys.argv[1:] or [os.path.join(os.path.dirname(os.path.abspath(__file__)), "assets", "mz", "sounds")]
    everything = {}
    previews = []
    for name, make in HUMS.items():
        loop = render(name, make)
        pieces = pieces_of(name, loop)
        everything.update(pieces)
        # The seam: the jump from the loop's last sample to its first, against a typical step inside it
        seam = abs(loop[-1] - loop[0])
        step = np.mean(np.abs(np.diff(loop)))
        print(f"{name:14s} peak {np.abs(loop).max():.2f}  rms {np.sqrt(np.mean(loop ** 2)):.3f}  seam {seam:.4f} "
              f"(typical step {step:.4f})")
        previews.append(preview(name, pieces))
    for folder in folders:
        os.makedirs(folder, exist_ok=True)
        for name, x in everything.items():
            save(folder, name, x)
        sounds_json = os.path.join(os.path.dirname(os.path.normpath(folder)), "sounds.json")
        added = add_events(sounds_json, everything) if os.path.exists(sounds_json) else 0
        print(f"{len(everything)} files -> {folder}; {added} events added to {sounds_json}")
    gap = np.zeros(int(0.8 * SR))
    path = os.path.join(tempfile.gettempdir(), "powerup_hums_preview.wav")
    wavfile.write(path, SR, (np.clip(np.concatenate([np.concatenate([p, gap]) for p in previews]), -1, 1) * 32767)
                  .astype(np.int16))
    print("preview (all six, in the order above):", path)


if __name__ == "__main__":
    main()
