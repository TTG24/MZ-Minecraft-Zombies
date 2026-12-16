"""Re-cut the knife sounds (MinecraftZombies, 2026-12-15).

knife_slash (the cut into a zombie): the Woosh takes are 1 s long with the wet cut 0.5-0.8 s into the file in the takes
played most (ai_2 is 4 of the 8 entries, ai_0 another), so it was heard half a second after the swing. Each take is cut
so its cut starts LEAD_MS into the file (a short run-up of the take's own sound before it), ends after that one cut (the
later splashes some takes go on with are faded out), and is levelled to a -1 dBFS peak (some clipped).

knife_clash (the blade on a block): take 2 is a low rumble with no blade in it at all (95 % of its energy below 120 Hz);
take 3 is 0.6 s of faint noise before its clang. Take 3 is cut to its clang; take 2 is replaced by take 1 played lower
(pitch 0.89): there is no seventh take to use, and only take 0 had pitched copies. The other four are left as
they are.

Run once, on the takes as they were before (git 594a34f: resourcepack/assets/mz/sounds, the same files as the live pack
then): it cuts by fixed times, so running it on its own output cuts again.

usage: python fix_knife_sounds.py <sounds dir with the old takes (read only)> <out dir>
"""
import os
import subprocess
import sys

import numpy as np
from scipy import signal

SR = 44100
LEAD_MS = 100

# knife_slash: file -> (window to find the cut in, ms), fade-out (start, end) in the take's own ms, or None to keep the end
SLASH = {
    "knife_slash_ai_0": ((690, 960), (930, 990)),
    "knife_slash_ai_1": ((60, 300), (270, 360)),
    "knife_slash_ai_2": ((460, 720), (620, 700)),
    "knife_slash_ai_3": ((0, 157), None),
    "knife_slash_ai_4": ((40, 260), (170, 250)),
}


def load(path):
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", path, "-f", "f32le", "-ac", "1", "-ar", str(SR), "-"],
                         capture_output=True, check=True).stdout
    return np.frombuffer(raw, dtype=np.float32).astype(np.float64)


def save(x, path):
    pcm = np.clip(x, -1, 1).astype(np.float32).tobytes()
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(SR), "-ac", "1", "-i", "-", "-c:a", "libvorbis",
                    "-q:a", "6", path], input=pcm, check=True)


def envelope(x):
    w = int(SR * 0.005)
    return np.sqrt(np.convolve(x ** 2, np.ones(w) / w, mode="same"))


def onset(x, lo_ms, hi_ms):
    """First sample in the window where the envelope comes within 20 dB of the window's peak."""
    a, b = int(lo_ms * SR / 1000), min(len(x), int(hi_ms * SR / 1000))
    env = envelope(x)[a:b]
    return a + int(np.argmax(env > env.max() * 0.1))


def ramp(n):
    return 0.5 - 0.5 * np.cos(np.linspace(0, np.pi, n))


def level(x, peak_db=-1.0):
    return x * (10 ** (peak_db / 20) / np.max(np.abs(x)))


def slash(x, window, fade):
    if fade is not None:
        a, b = int(fade[0] * SR / 1000), int(fade[1] * SR / 1000)
        x = x[:b].copy()
        x[a:b] *= ramp(b - a)[::-1]
    elif np.abs(x[-int(SR * 0.005):]).max() > 0.05:  # a take that stops loud: let it end in 20 ms, not a click
        n = int(SR * 0.02)
        x = x.copy()
        x[-n:] *= ramp(n)[::-1]
    start = onset(x, *window) - int(LEAD_MS * SR / 1000)
    if start < 0:
        x = np.concatenate([np.zeros(-start), x])
    else:
        x = x[start:].copy()
        n = int(SR * 0.008)
        x[:n] *= ramp(n)  # cut into its quiet run-up: no click
    return level(x)


def clash3(x):
    """Take 3: only its clang (it starts 0.6 s in), with a longer fade where the take was cut off."""
    start = onset(x, 500, 800) - int(SR * 0.012)
    x = x[start:].copy()
    n = int(SR * 0.004)
    x[:n] *= ramp(n)
    n = int(SR * 0.06)
    x[-n:] *= ramp(n)[::-1]
    return level(x)


def repitch(x, pitch):
    """Played at `pitch` (slower and lower below 1), as Minecraft would."""
    up, down = 100, int(round(100 * pitch))
    return signal.resample_poly(x, up, down)


def main():
    src, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    for name, (window, fade) in SLASH.items():
        save(slash(load(os.path.join(src, name + ".ogg")), window, fade), os.path.join(out, name + ".ogg"))
        print("wrote", name)
    save(clash3(load(os.path.join(src, "knife_clash_ai_3.ogg"))), os.path.join(out, "knife_clash_ai_3.ogg"))
    print("wrote knife_clash_ai_3")
    one = load(os.path.join(src, "knife_clash_ai_1.ogg"))
    save(level(repitch(one, 0.89)), os.path.join(out, "knife_clash_ai_2.ogg"))
    print("wrote knife_clash_ai_2 (take 1 at pitch 0.89)")


if __name__ == "__main__":
    main()
