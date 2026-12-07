"""What each power-up sounds like while it is in effect (mz:powerup_active_<power-up>*), heard by everyone in the match:

  max_ammo       (once, 3 s, the shortest) dark magazine clacks, a rattle of rounds, the bolt racked, a low boom
  carpenter      (once, 4.5 s) nailing a coffin shut: hollow knocks, the lid creaking, two saw strokes, a dark swell
  insta_kill     (loop, for its timer) a sub drone, a slow heavy heartbeat, a choir of the dead moaning
  double_points  (loop, for its timer) a low drone, a muffled pulse in doubles, far-off zombie groans, trembling strings
  fire_sale      (loop, for its timer) a haunted carnival burning: a warped calliope waltz over a crackling fire
  nuke           (loop, until the last zombie it set alight has dropped) the fire it started, and zombies howling in it

All of them dark and spooky like Double points' loop (the first made so). They start once the announcer has called the
power-up out (PowerUpManager.announcerTicks).

Run:  python make_powerup_active.py [sounds dir ...]   (default: ./assets/mz/sounds next to this script)
Each sounds dir's ../sounds.json gets the events added (the ones already there are left as they are).

The loops are cut like the drop hums (make_powerup_hums.py), and played back to back by PowerUpManager:
  powerup_active_<p>_in       the first IN_SEGS segments, fading in
  powerup_active_<p>_seg_<k>  segment k of the 4 s loop
  powerup_active_<p>_out_<k>  the loop from segment k on, fading out over OUT seconds (the power-up has run out)
The one-shots are a single powerup_active_<p>. SEG, SEGS and IN_SEGS must match PowerUpManager.
Needs numpy, scipy and ffmpeg.
"""
import os
import sys
import tempfile

import numpy as np
from scipy import signal
from scipy.io import wavfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_powerup_hums import (SR, SEG, SEGS, IN_SEGS, XF, LOOP, add_events, bp, clicks, creak, each_loop, hp, lp,  # noqa: E402
                               piece, place, pulses, ramps, save, tone, verb, wander)

OUT = 1.5  # a slower fade than the drop's, as the power-up runs out
EXTRA = 1.0
DARK_HZ = 5500
LOUDNESS = 0.07  # quieter than the pickup sounds: it plays under the game for half a minute
PEAK = 0.85


def note(t, start, f, decay, partials=((1, 1.0), (2.76, 0.35), (5.4, 0.12))):
    """A struck note (music box, bell, chime): a few partials, each dying away, from `start` seconds on."""
    s = t - start
    on = s >= 0
    out = np.zeros_like(t)
    for ratio, a in partials:
        out += a * np.sin(2 * np.pi * f * ratio * s) * np.exp(-np.maximum(s, 0) / (decay / ratio ** 0.5))
    return out * on


def thud(t, start, f=180, decay=0.06, noise=None):
    """A knock on wood or a heavy thump: a low tone dropping in pitch, and a click."""
    s = t - start
    on = s >= 0
    s = np.maximum(s, 0)
    body = np.sin(2 * np.pi * f * s * (1 - 0.3 * np.minimum(s / decay, 1))) * np.exp(-s / decay)
    click = (noise if noise is not None else 0) * np.exp(-s / 0.004)
    return (body + 0.6 * click) * on


def every(period, t0, t1):
    """Start times every `period` seconds covering [t0, t1)."""
    return np.arange(np.floor(t0 / period) * period, t1, period)


# ------------------------------------------------------------------------------------------------------- the loops
# Each gets t from -LOOP (so a note struck before the loop's start still rings into it) to LOOP + EXTRA; everything timed
# repeats every LOOP, and the noise is folded over the start.

def vowels(src, mouth, closed=(300, 870, 2240), open_=(700, 1150, 2450)):
    """src through a mouth: the formants of a closed vowel ("oo") crossfaded to an open one ("ah") as mouth goes 0 to 1."""
    def vowel(formants):
        return sum(g * bp(src, fm * 0.85, fm * 1.15) for fm, g in zip(formants, (1.0, 0.6, 0.25)))
    return vowel(closed) * (1 - mouth) + vowel(open_) * mouth


def insta_kill(t, rng):
    """Death itself: a sub drone with a tritone in it, a slow, heavy heartbeat (three beats a loop) and a choir of the
    dead moaning a diminished chord, their mouths slowly opening and closing again. (It had a bell tolling every two
    seconds: the dings wore thin, as Double points' did.)"""
    n = len(t)
    saw = lambda f: signal.sawtooth(2 * np.pi * f * t)  # noqa: E731
    drone = lp(saw(36.75) + saw(37.0) + 0.6 * saw(52.0) + 0.6 * saw(52.25), 220, 4)
    thump = tone(t, 47) + 0.5 * tone(t, 94)
    beat = LOOP / 3
    heart = thump * (pulses(t, beat, 0.0, 0.1) + 0.7 * pulses(t, beat, 0.28, 0.09))
    # D3 F3 G#3 D4, each voice with its own vibrato (rates that loop), a breath of air in them
    src = sum(signal.sawtooth(2 * np.pi * f * t + 0.5 * np.sin(2 * np.pi * (4.5 + 0.5 * i) * t + i))
              for i, f in enumerate((146.75, 174.5, 207.75, 293.5)))
    src = src + 0.4 * rng.standard_normal(n)
    choir = vowels(src, 0.5 - 0.5 * np.cos(2 * np.pi * t / LOOP))
    choir /= np.abs(choir).max() + 1e-12
    air = bp(rng.standard_normal(n), 200, 700) * (0.5 + 0.5 * wander(rng, n, 0.5))
    return 0.4 * drone + 0.7 * heart + 0.35 * choir + 0.05 * air


def groan(rng, dur, f0, fall, closed=(300, 870, 2240), open_=(640, 1190, 2390), vib=4.5, growl=31, rise=0.0):
    """A zombie's groan: a rough, breathy voice sliding down from f0 Hz (rise: first up by that much, as in pain), the
    mouth opening and closing again (two vowels' formants crossfaded), with a growl in it."""
    n = int(dur * SR)
    s = np.arange(n) / SR
    p = s / dur
    f = f0 * (1 + rise * np.sin(np.pi * p)) * (1 - fall * p) * (1 + 0.02 * np.sin(2 * np.pi * vib * s)) \
        * (1 + 0.03 * wander(rng, n, 6))
    src = signal.sawtooth(2 * np.pi * np.cumsum(f) / SR) + 0.15 * rng.standard_normal(n)
    src *= 0.7 + 0.3 * np.sin(2 * np.pi * growl * s)  # the growl (a rattle in the throat)

    def vowel(formants):
        return sum(g * bp(src, fm * 0.85, fm * 1.15) for fm, g in zip(formants, (1.0, 0.6, 0.25)))
    mouth = np.sin(np.pi * p) ** 2
    x = (vowel(closed) * (1 - mouth) + vowel(open_) * mouth) * np.sin(np.pi * p) ** 1.5
    return x / (np.abs(x).max() + 1e-12)


def double_points(t, rng):
    """Dark, under the game: a low drone with a tritone in it, a muffled pulse in doubles (two notes, a rest; the last
    pair turning up a half step), two zombies groaning far off, overlapping so they blur into one moaning, and thin
    dissonant strings trembling over it. Nothing bright repeats (the first version's coin dings every second wore thin)."""
    n = len(t)
    saw = lambda f: signal.sawtooth(2 * np.pi * f * t)  # noqa: E731
    drone = lp(saw(55) + saw(55.25) + 0.7 * saw(77.75) + 0.7 * saw(78), 260, 4) * (0.75 + 0.25 * tone(t, 0.25))
    # the pulse, (eighth, Hz): A2 A2 . . A2 A2 . . A2 A2 . . Bb2 A2 . .
    step = 0.25
    hits = ((0, 110.0, 1.0), (1, 110.0, 0.6), (4, 110.0, 1.0), (5, 110.0, 0.6), (8, 110.0, 1.0), (9, 110.0, 0.6),
            (12, 116.5, 1.0), (13, 110.0, 0.7))
    pulse = 0
    for i, f, a in hits:
        for s in every(LOOP, t[0] - i * step, t[-1]):
            pulse = pulse + a * note(t, s + i * step, f, 0.2, ((1, 1.0), (2, 0.5), (3, 0.25)))
    pulse = lp(pulse, 450, 2)
    # the groans, each made once and put in every loop (so it repeats exactly), then set far off in a big dark room
    groans = 0
    for start, g in ((0.3, groan(rng, 3.2, 104, 0.18)), (2.3, groan(rng, 2.9, 82, 0.12, (360, 800, 2300), (560, 1000, 2500)))):
        for s in every(LOOP, t[0] - start - len(g) / SR, t[-1]):
            groans = groans + place(t, s + start, g)
    tail = np.arange(int(1.2 * SR)) / SR
    room = rng.standard_normal(len(tail)) * np.exp(-tail / 0.3)
    room[0] = 4.0
    wet = signal.fftconvolve(groans, room)[:n]
    groans = lp(0.6 * groans / (np.abs(groans).max() + 1e-12) + 0.4 * wet / (np.abs(wet).max() + 1e-12), 1800, 2)
    groans /= np.abs(groans).max() + 1e-12
    # the strings: a half-step rub and a tritone, trembling, swelling a little now and then
    strings = lp(saw(440) + saw(466.25) + 0.6 * saw(659.25), 2000, 2) * (0.7 + 0.3 * tone(t, 6.5))
    strings *= 0.6 + 0.4 * wander(rng, n, 0.4)
    strings /= np.abs(strings).max() + 1e-12
    air = bp(rng.standard_normal(n), 250, 900) * (0.5 + 0.5 * wander(rng, n, 0.5))
    return 0.4 * drone + 0.5 * pulse + 0.45 * groans + 0.07 * strings + 0.05 * air


def calliope(rng, start, f0, dur):
    """One note of an old, wheezing steam organ, a little flat and wobbling like a warped tape (the wobble keeps time
    with the loop, so a note sounds the same in every one): `dur` seconds held, then let go."""
    n = int((dur + 0.15) * SR)
    s = np.arange(n) / SR
    at = start + s
    f = f0 * 0.97 * (1 + 0.012 * np.sin(2 * np.pi * 0.5 * at) + 0.005 * np.sin(2 * np.pi * 5.5 * at))
    ph = 2 * np.pi * np.cumsum(f) / SR
    x = sum(np.sin(k * ph) / k for k in range(1, 7)) + 0.3 * np.sin(2 * ph + 0.4) + 0.08 * rng.standard_normal(n)
    return x * np.clip(s / 0.04, 0, 1) * np.clip((dur + 0.15 - s) / 0.15, 0, 1)


def fire_sale(t, rng):
    """A haunted carnival burning down: a slow, wheezing calliope waltz in a minor key, flat and warped like an old tape,
    with its oom-pah-pah, echoing in the dark over a crackling, roaring fire. (It was a music box: tinkling notes four
    times a second.)"""
    n = len(t)
    beat = LOOP / 6  # two bars of three
    # the tune, (beat, Hz, beats held): A3 for two, C4 | B3 G#3 E3, then the oom-pah-pah under it
    tune = ((0, 220.0, 2), (2, 261.63, 1), (3, 246.94, 1), (4, 207.65, 1), (5, 164.81, 1))
    oom = ((0, 110.0, 0.7), (3, 82.41, 0.7))
    pahs = [(b, f, 0.35) for b in (1, 2) for f in (220.0, 261.63, 329.63)] \
        + [(b, f, 0.35) for b in (4, 5) for f in (164.81, 207.65, 246.94)]  # A minor, then E major
    music = 0
    for b, f, held in tune:
        music = music + each_loop(t, b * beat, calliope(rng, b * beat, f, held * beat - 0.08))
    for b, f, held in oom:
        music = music + 0.8 * each_loop(t, b * beat, calliope(rng, b * beat, f, held * beat))
    for b, f, held in pahs:
        music = music + 0.22 * each_loop(t, b * beat, calliope(rng, b * beat, f, held * beat))
    music = lp(0.6 * music + 0.4 * verb(music, rng, 1.6, 0.45), 2600, 2)
    music /= np.abs(music).max() + 1e-12
    roar = lp(rng.standard_normal(n), 320, 4) * (0.55 + 0.45 * wander(rng, n, 0.8))
    roar /= np.abs(roar).max() + 1e-12
    crackle = bp(clicks(rng, n, 6, 0.004), 900, 3500)
    pops = lp(clicks(rng, n, 1.2, 0.02), 600)
    return 0.5 * music + 0.35 * roar + 0.15 * crackle + 0.3 * pops


def nuke(t, rng):
    """The fire it started and what is burning in it: a roar and a low rumble, crackling and popping, a dissonant drone
    under it, and zombies howling as they burn, far off in it."""
    n = len(t)
    roar = lp(rng.standard_normal(n), 320, 4) * (0.55 + 0.45 * wander(rng, n, 0.8))
    roar /= np.abs(roar).max() + 1e-12
    brown = np.cumsum(rng.standard_normal(n))
    rumble = lp(hp(brown, 18), 90, 4)
    rumble /= np.abs(rumble).max() + 1e-12
    crackle = bp(clicks(rng, n, 9, 0.003), 1200, 4000)
    pops = lp(clicks(rng, n, 2.0, 0.025), 600)
    saw = lambda f: signal.sawtooth(2 * np.pi * f * t)  # noqa: E731
    drone = lp(saw(41.25) + saw(41.5) + 0.5 * saw(58.25), 180, 4)
    # two howls of pain, higher and more strained than a groan: up, then falling away
    howls = each_loop(t, 0.5, groan(rng, 2.2, 160, 0.3, vib=7, growl=38, rise=0.25)) \
        + 0.8 * each_loop(t, 2.4, groan(rng, 1.9, 205, 0.35, (360, 900, 2300), (760, 1200, 2500), vib=6.5, growl=43, rise=0.2))
    howls = lp(0.5 * howls + 0.5 * verb(howls, rng, 1.5, 0.4), 2000, 2)
    howls /= np.abs(howls).max() + 1e-12
    return 0.5 * roar + 0.5 * rumble + 0.22 * crackle + 0.4 * pops + 0.3 * drone + 0.45 * howls


LOOPS = {"insta_kill": insta_kill, "double_points": double_points, "fire_sale": fire_sale, "nuke": nuke}


# ------------------------------------------------------------------------------------------------------ the one-shots
def max_ammo(rng):
    """Four magazines seated (lower and darker than a clean click), a rattle of rounds, the bolt back and home, over a
    dark swell with a tritone in it rising to the bolt, and a low boom when it slams home, ringing on in the dark."""
    t = np.arange(int(3.0 * SR)) / SR
    n = len(t)
    noise = rng.standard_normal(n)
    x = np.zeros(n)
    for i, s in enumerate((0.05, 0.3, 0.52, 0.72)):  # four magazines seated, quicker each time
        clack = thud(t, s, 600 + 40 * i, 0.04, noise) + 0.3 * note(t, s, 1100 + 60 * i, 0.06, ((1, 1.0),))
        x += clack * (0.8 + 0.1 * i)
    rattle = bp(noise, 1200, 3000) * np.exp(-np.maximum(t - 0.95, 0) / 0.18) * (t > 0.95) * pulses(t, 0.045, 0, 0.012)
    x += 0.4 * rattle
    x += 1.2 * thud(t, 1.45, 420, 0.05, noise) + 1.4 * thud(t, 1.62, 300, 0.08, noise)  # the bolt back, and home
    swell = (tone(t, 36.75) + 0.6 * tone(t, 52) + 0.4 * tone(t, 73.5)) * np.clip(t / 1.5, 0, 1) ** 2 \
        * np.exp(-np.maximum(t - 1.62, 0) / 0.12)
    x += 0.5 * swell + 1.1 * thud(t, 1.62, 55, 0.45)
    x = 0.7 * x + 0.3 * verb(x, rng, 0.9, 0.3)
    return ramps(x, 0.002, 0.15)


def carpenter(rng):
    """Nailing a coffin shut: heavy, hollow knocks (a few, a pause, a quicker run) with the lid's old wood creaking
    between them, two slow strokes of a saw, the last heavy knock, and a low dissonant swell dying away in the dark."""
    t = np.arange(int(4.5 * SR)) / SR
    n = len(t)
    noise = rng.standard_normal(n)
    x = np.zeros(n)
    for s in (0.05, 0.35, 0.6, 1.4, 1.65, 1.9, 2.15):  # a few knocks, a pause, a quicker run
        x += thud(t, s, 120 + 20 * rng.random(), 0.1, noise) + 0.35 * bp(thud(t, s, 400, 0.03, noise), 200, 900)
    x += 0.35 * place(t, 0.82, creak(rng, 0.5))
    for s, d in ((2.5, 0.5), (3.05, 0.5)):  # two slow saw strokes
        env = np.clip((t - s) / 0.1, 0, 1) * np.clip((s + d - t) / 0.12, 0, 1)
        x += 0.25 * bp(noise, 600, 1800) * env * (0.6 + 0.4 * tone(t, 18))
    x += 1.6 * thud(t, 3.6, 90, 0.16, noise)  # the last heavy knock
    swell = (tone(t, 73.5) + 0.7 * tone(t, 103.75) + 0.4 * tone(t, 146.75)) * (t >= 3.6) \
        * np.clip((t - 3.6) / 0.15, 0, 1) * np.exp(-np.maximum(t - 3.6, 0) / 0.6)
    x += 0.45 * swell
    x = 0.75 * x + 0.25 * verb(x, rng, 1.0, 0.3)
    return ramps(x, 0.002, 0.3)


ONCE = {"max_ammo": max_ammo, "carpenter": carpenter}


# --------------------------------------------------------------------------------------------------------- shaping
def finish(x):
    """Dark (nothing above DARK_HZ, no rumble below hearing) and a little gritty."""
    x = hp(x, 28, 2)
    x = lp(x, DARK_HZ, 4)
    return np.tanh(1.2 * x / (np.abs(x).max() + 1e-12)) / np.tanh(1.2)


def level(x, reference):
    """x set to LOUDNESS as the ear hears `reference` (low tones count for less), then kept under PEAK."""
    heard = hp(reference, 180, 1)
    x = x * LOUDNESS / (np.sqrt(np.mean(heard ** 2)) + 1e-12)
    return np.tanh(x / PEAK) * PEAK if np.abs(x).max() > PEAK else x


def render_loop(name, make):
    rng = np.random.default_rng(sum(map(ord, name)) * 104729)
    n = int((2 * LOOP + EXTRA) * SR)
    t = np.arange(n) / SR - LOOP
    x = finish(make(t, rng))[int(LOOP * SR):]  # from 0: what came before has been ringing on into it
    L, F = int(LOOP * SR), int(EXTRA * SR)
    loop = x[:L].copy()
    w = np.linspace(0, 1, F)
    loop[:F] = x[:F] * w + x[L:L + F] * (1 - w)
    return level(loop, np.tile(loop, 2))


def pieces_of(name, loop):
    out = {}
    p = piece(loop, 0, IN_SEGS * SEG + XF)
    env = np.clip(np.arange(len(p)) / (IN_SEGS * SEG * SR), 0, 1)
    p *= env * env * (3 - 2 * env)
    out[f"powerup_active_{name}_in"] = ramps(p, 0, XF)
    for k in range(SEGS):
        out[f"powerup_active_{name}_seg_{k}"] = ramps(piece(loop, k * SEG, SEG + XF), XF, XF)
        p = piece(loop, k * SEG, OUT)
        p *= np.cos(np.linspace(0, np.pi / 2, len(p))) ** 2
        out[f"powerup_active_{name}_out_{k}"] = ramps(p, XF, 0)
    return out


def main():
    folders = sys.argv[1:] or [os.path.join(os.path.dirname(os.path.abspath(__file__)), "assets", "mz", "sounds")]
    everything, previews = {}, []
    for name, make in LOOPS.items():
        loop = render_loop(name, make)
        pieces = pieces_of(name, loop)
        everything.update(pieces)
        print(f"{name:14s} loop  peak {np.abs(loop).max():.2f}  rms {np.sqrt(np.mean(loop ** 2)):.3f}  "
              f"seam {abs(loop[-1] - loop[0]):.4f} (typical step {np.mean(np.abs(np.diff(loop))):.4f})")
        order = [pieces[f"powerup_active_{name}_in"]] + [pieces[f"powerup_active_{name}_seg_{k % SEGS}"]
                                                          for k in range(IN_SEGS, IN_SEGS + SEGS + 2)]
        order.append(pieces[f"powerup_active_{name}_out_{(IN_SEGS + SEGS + 2) % SEGS}"])
        total, starts = 0.0, []
        for i in range(len(order)):
            starts.append(total)
            total += IN_SEGS * SEG if i == 0 else SEG
        out = np.zeros(int((total + OUT) * SR) + 1)
        for s, x in zip(starts, order):
            i = int(round(s * SR))
            out[i:i + len(x)] += x
        previews.append(out)
    for name, make in ONCE.items():
        rng = np.random.default_rng(sum(map(ord, name)) * 104729)
        x = finish(make(rng))
        x = level(x, x)
        everything[f"powerup_active_{name}"] = x
        print(f"{name:14s} once  {len(x) / SR:.1f} s  peak {np.abs(x).max():.2f}")
        previews.append(x)
    for folder in folders:
        os.makedirs(folder, exist_ok=True)
        for name, x in everything.items():
            save(folder, name, x)
        sounds_json = os.path.join(os.path.dirname(os.path.normpath(folder)), "sounds.json")
        added = add_events(sounds_json, everything) if os.path.exists(sounds_json) else 0
        print(f"{len(everything)} files -> {folder}; {added} events added to {sounds_json}")
    gap = np.zeros(int(0.8 * SR))
    path = os.path.join(tempfile.gettempdir(), "powerup_active_preview.wav")
    wavfile.write(path, SR, (np.clip(np.concatenate([np.concatenate([p, gap]) for p in previews]), -1, 1) * 32767)
                  .astype(np.int16))
    print("preview (loops, then the one-shots, in the order above):", path)


if __name__ == "__main__":
    main()
