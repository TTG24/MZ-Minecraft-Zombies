"""The barrier repair loop (mz:repair_loop_*): a dull, roaming drone heard while a barrier is being repaired.

Run:  python make_repair_loop.py [sounds dir ...]   (default: ./assets/mz/sounds next to this script)

Minecraft cannot change the volume of a sound that is already playing, so the loop is cut into pieces the plugin plays
back to back (RepairLoop.java):
  repair_loop_in       the first IN_SEGS segments, fading in
  repair_loop_seg_<k>  segment k of the loop (SEG seconds each, SEGS of them)
  repair_loop_out_<k>  the loop from segment k on, fading out over OUT seconds (played instead of seg_k when the repair stops)
Each piece runs XF seconds past its end, fading out while the next piece fades in over the same stretch, so pieces that
arrive a little late or early still join without a gap or a click. SEG, SEGS and IN_SEGS must match RepairLoop.java.
Needs numpy, scipy and ffmpeg (Minecraft only plays mono Ogg Vorbis for positional sounds).
"""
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
OUT = 1.2  # fade out length
XF = 0.06  # overlap between pieces
LOOP = SEG * SEGS
rng = np.random.default_rng(7)


def lp(x, fc, order=2):
    return signal.sosfilt(signal.butter(order, fc, "low", fs=SR, output="sos"), x)


def hp(x, fc, order=2):
    return signal.sosfilt(signal.butter(order, fc, "high", fs=SR, output="sos"), x)


def wander(n, rate):
    """Smooth random control signal in [-1, 1], drifting at roughly `rate` Hz."""
    x = lp(rng.standard_normal(n), rate, 2)
    x /= np.abs(x).max() + 1e-12
    return x


def tv_bandpass(x, fc, q):
    """Bandpass whose centre moves sample by sample (state-variable filter)."""
    g = np.tan(np.pi * np.clip(fc, 20, SR * 0.45) / SR)
    k = 1.0 / q
    a1 = 1 / (1 + g * (g + k))
    a2 = g * a1
    a3 = g * a2
    out = np.empty_like(x)
    ic1 = ic2 = 0.0
    for i, (v0, b1, b2, b3) in enumerate(zip(x.tolist(), a1.tolist(), a2.tolist(), a3.tolist())):
        v3 = v0 - ic2
        v1 = b1 * ic1 + b2 * v3
        v2 = ic2 + b2 * ic1 + b3 * v3
        ic1 = 2 * v1 - ic1
        ic2 = 2 * v2 - ic2
        out[i] = v1 * k
    return out


def render():
    """LOOP + 1 s of drone, then folds the extra second over the start so the loop joins seamlessly."""
    extra = 1.0
    n = int((LOOP + extra) * SR) + int(0.5 * SR)  # + filter settling time, cut off below
    t = np.arange(n) / SR
    # Brown-ish noise: the body of the sound
    noise = np.cumsum(rng.standard_normal(n))
    noise = hp(noise, 40)
    noise /= np.abs(noise).max()
    # A band that roams slowly between ~140 and ~380 Hz: the "moving" part
    centre = 240 + 110 * wander(n, 0.5) + 30 * np.sin(2 * np.pi * t / 2.0)
    body = tv_bandpass(noise, centre, 2.2)
    body /= np.abs(body).max()
    # Soft low hum, two close pairs that beat slowly, swelling and receding
    hum = (np.sin(2 * np.pi * 82 * t) + 0.8 * np.sin(2 * np.pi * 82.5 * t)
           + 0.5 * np.sin(2 * np.pi * 123 * t) + 0.4 * np.sin(2 * np.pi * 123.75 * t))
    hum *= 0.55 + 0.45 * (0.5 + 0.5 * wander(n, 0.35))
    hum /= np.abs(hum).max()
    x = 0.75 * body + 0.35 * hum
    x *= 0.8 + 0.2 * wander(n, 0.8)  # gentle breathing in level
    x = lp(x, 650, 4)  # dull: nothing bright
    x = np.tanh(1.4 * x) / np.tanh(1.4)
    x = x[int(0.5 * SR):]
    L = int(LOOP * SR)
    F = int(extra * SR)
    loop = x[:L].copy()
    w = np.linspace(0, 1, F)
    loop[:F] = x[:F] * w + x[L:L + F] * (1 - w)
    return loop / np.abs(loop).max() * 0.7


def piece(loop, start, length):
    """loop[start : start + length] (seconds), wrapping round."""
    s = int(round(start * SR))
    n = int(round(length * SR))
    return np.take(loop, np.arange(s, s + n), mode="wrap").copy()


def ramps(x, fade_in, fade_out):
    """Linear fade in over the first fade_in seconds and out over the last fade_out seconds."""
    a, b = int(fade_in * SR), int(fade_out * SR)
    if a:
        x[:a] *= np.linspace(0, 1, a)
    if b:
        x[-b:] *= np.linspace(1, 0, b)
    return x


def save(folder, name, x):
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, name + ".wav")
        wavfile.write(wav, SR, (np.clip(x, -1, 1) * 32767).astype(np.int16))
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-ac", "1", "-c:a", "libvorbis", "-q:a", "5",
                        os.path.join(folder, name + ".ogg")], check=True)


def main():
    folders = sys.argv[1:] or [os.path.join(os.path.dirname(os.path.abspath(__file__)), "assets", "mz", "sounds")]
    loop = render()
    pieces = {}
    # Fade in: an S-curve over the first IN_SEGS segments (its first sample is silent, so no crossfade is needed)
    p = piece(loop, 0, IN_SEGS * SEG + XF)
    env = np.clip(np.arange(len(p)) / (IN_SEGS * SEG * SR), 0, 1)
    p *= env * env * (3 - 2 * env)
    pieces["repair_loop_in"] = ramps(p, 0, XF)
    for k in range(SEGS):
        pieces[f"repair_loop_seg_{k}"] = ramps(piece(loop, k * SEG, SEG + XF), XF, XF)
        p = piece(loop, k * SEG, OUT)
        p *= np.cos(np.linspace(0, np.pi / 2, len(p))) ** 2
        pieces[f"repair_loop_out_{k}"] = ramps(p, XF, 0)
    for folder in folders:
        os.makedirs(folder, exist_ok=True)
        for name, x in pieces.items():
            save(folder, name, x)
        print(f"{len(pieces)} files -> {folder}")
    preview = os.path.join(tempfile.gettempdir(), "repair_loop_preview.wav")
    # What a player hears: fade in, the loop twice and a bit, then a fade out
    order = [pieces["repair_loop_in"]] + [pieces[f"repair_loop_seg_{k % SEGS}"] for k in range(IN_SEGS, IN_SEGS + 2 * SEGS + 3)]
    stop = (IN_SEGS + 2 * SEGS + 3) % SEGS
    order.append(pieces[f"repair_loop_out_{stop}"])
    starts, total = [], 0.0
    for i, x in enumerate(order):
        starts.append(total)
        total += IN_SEGS * SEG if i == 0 else SEG
    out = np.zeros(int((total + OUT) * SR) + 1)
    for s, x in zip(starts, order):
        i = int(round(s * SR))
        out[i:i + len(x)] += x
    wavfile.write(preview, SR, (np.clip(out, -1, 1) * 32767).astype(np.int16))
    print("preview:", preview)


if __name__ == "__main__":
    main()
