"""Makes the extraction sounds from AI takes (Stable Audio Open: extraction_jobs.json and extraction_jobs_2.json).

    python finish_extraction.py <takes dir 1> <takes dir 2> <out sounds dir> [more out dirs ...]

All stay stereo (Minecraft plays stereo sounds at the listener, not at a spot in the world). Writes:
  extract_start.ogg    the radio sweep (extract_start take 0) over a deep brass hit (extract_start_hit take 4)
The other three are built around that start sound:
  extract_music.ogg    extract_music_strings take 2, cut to loop: LOOP seconds (12 bars at 90 BPM) plus OVERLAP seconds
                       that fade out while the next one fades in (ExtractionManager.MUSIC_LOOP_TICKS = LOOP * 20), with
                       the start sound struck on its beat every 8 beats
  extract_success.ogg  the start sound, 2 semitones up, opening onto extract_success take 0; evened out so it doesn't
                       swell at the end (settle)
  extract_fail.ogg     the start sound, 5 semitones down, sinking into extract_fail take 0
Needs numpy, scipy and ffmpeg.
"""
import os
import subprocess
import sys
import tempfile
from fractions import Fraction

import numpy as np
from scipy import signal
from scipy.io import wavfile
from scipy.ndimage import gaussian_filter1d, uniform_filter1d

SR = 44100
LOOP = 32.0
OVERLAP = 1.5
MUSIC_FROM = 4.0  # where in the take the loop is cut from
BEAT = 60 / 90    # the music's beat, seconds
# level of the louder parts, dB (the pack's round and game-over music sits at about -21 to -25)
LEVEL = {"extract_start": -18.0, "extract_music": -23.0, "extract_success": -20.0, "extract_fail": -20.0}


def load(folder, name):
    sr, a = wavfile.read(os.path.join(folder, name + ".wav"))
    a = a.astype(float) / (32768.0 if a.dtype == np.int16 else 1.0)
    assert sr == SR and a.ndim == 2, (name, sr, a.shape)
    return signal.sosfilt(signal.butter(2, 28, "high", fs=SR, output="sos"), a, axis=0)


def trim(a):
    """Without the silence at both ends."""
    m = np.abs(a).max(axis=1)
    loud = np.where(m > 0.004 * m.max())[0]
    return a[max(0, loud[0] - int(0.005 * SR)):loud[-1] + int(0.05 * SR)].copy()


def fade(a, fade_in, fade_out):
    i, o = int(fade_in * SR), int(fade_out * SR)
    if i:
        a[:i] *= np.linspace(0, 1, i)[:, None]
    if o:
        a[-o:] *= np.linspace(1, 0, o)[:, None] ** 1.5
    return a


def level(a, db):
    """Brings the louder parts to db, soft-limiting what would pass 0.95."""
    w = SR // 2
    m = a.mean(axis=1)
    parts = np.array([np.sqrt(np.mean(m[i:i + w] ** 2)) for i in range(0, max(1, len(m) - w + 1), w)])
    heard = 20 * np.log10(parts + 1e-9)
    a = a * 10 ** ((db - heard[heard > heard.max() - 25].mean()) / 20)
    knee = 0.7
    over = np.abs(a) > knee
    a[over] = np.sign(a[over]) * (knee + 0.25 * np.tanh((np.abs(a[over]) - knee) / 0.25))
    return a


def settle(a, hold=-18.0, end=-22.0):
    """
    Keeps a sound from swelling: as the ear hears it, no louder than hold (dB) until just past half way, easing to end
    by the time it dies away. Quiet parts before that come up a little (6 dB at most); the ending is never pushed up.
    """
    k = signal.sosfilt(signal.butter(2, 100, "high", fs=SR, output="sos"), a, axis=0)
    k = k + 0.6 * signal.sosfilt(signal.butter(2, 1500, "high", fs=SR, output="sos"), k, axis=0)
    step = SR // 100
    power = uniform_filter1d((k ** 2).mean(axis=1), int(0.4 * SR))[::step]
    heard = 10 * np.log10(np.maximum(power, 1e-12))
    t = np.arange(len(heard)) * step / SR
    dies = t[np.where(heard > heard.max() - 20)[0][-1]]
    turn = 0.55 * dies
    gain = np.minimum(np.interp(t, [0, turn, dies], [hold, hold, end]) - heard, 6.0)
    gain[(t > turn) | (heard < -40)] = np.minimum(gain[(t > turn) | (heard < -40)], 0)
    # (past its end the ending keeps the last cut: no jump back up in the tail)
    gain[t > dies] = np.minimum(gain[t > dies], gain[t <= dies][-1])
    gain = gaussian_filter1d(gain, 0.3 * 100)
    a = a * 10 ** (np.interp(np.arange(len(a)) / SR, t, gain) / 20)[:, None]
    return a * min(1.0, 0.95 / (np.abs(a).max() + 1e-9))


def unit(a):
    return a / (np.abs(a).max() + 1e-9)


def pitch(a, semitones):
    """Higher and shorter, or lower and longer (as a tape played faster or slower)."""
    r = Fraction(2 ** (-semitones / 12)).limit_denominator(200)
    return signal.resample_poly(a, r.numerator, r.denominator, axis=0)


def lay(*parts):
    """Adds up (sound, start seconds, gain)."""
    out = np.zeros((max(int(at * SR) + len(a) for a, at, _ in parts), 2))
    for a, at, gain in parts:
        i = int(at * SR)
        out[i:i + len(a)] += gain * a
    return out


def beat_phase(a):
    """Where in the beat the pulses of this music fall (seconds)."""
    hop = 441
    _, _, s = signal.spectrogram(a.mean(axis=1), SR, nperseg=1024, noverlap=1024 - hop)
    flux = np.maximum(0, np.diff(np.log(s + 1e-10), axis=1)).sum(axis=0)
    t = (np.arange(len(flux)) + 1) * hop / SR + 512 / SR
    phases = np.arange(0, BEAT, 0.005)
    score = [flux[((t - p + 0.03) % BEAT) < 0.06].mean() for p in phases]
    return float(phases[int(np.argmax(score))])


def rumble_cut(a):
    return signal.sosfilt(signal.butter(2, 28, "high", fs=SR, output="sos"), a, axis=0)


def save(a, name, outs):
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, "a.wav")
        wavfile.write(wav, SR, (np.clip(a, -1, 1) * 32767).astype(np.int16))
        for out in outs:
            os.makedirs(out, exist_ok=True)
            subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", wav, "-c:a", "libvorbis", "-q:a", "4",
                            os.path.join(out, name + ".ogg")], check=True)
    print("%-16s %5.2f s  peak %.2f" % (name, len(a) / SR, np.abs(a).max()))


def main(first, second, outs):
    sweep = load(first, "extract_start_0")
    hit = load(second, "extract_start_hit_4")
    n = min(len(sweep), len(hit))
    mix = 0.55 * sweep[:n] / np.abs(sweep).max() + hit[:n] / np.abs(hit).max()
    start = level(fade(trim(mix), 0.002, 0.6), LEVEL["extract_start"])
    save(start, "extract_start", outs)
    start = unit(start)

    take = load(second, "extract_music_strings_2")
    a, n = int(MUSIC_FROM * SR), int((LOOP + OVERLAP) * SR)
    loop = take[a:a + n].copy()
    assert len(loop) == n
    # the same shape going out and coming in, so the two add up across the join
    o = int(OVERLAP * SR)
    ramp = np.linspace(0, 1, o)[:, None]
    loop[:o] *= ramp ** 0.75
    loop[-o:] *= (1 - ramp) ** 0.75
    loop = unit(level(loop, LEVEL["extract_music"]))
    # every strike starts and ends inside one loop, so the join stays as it is
    parts = [(loop, 0, 1.0)]
    at = beat_phase(loop)
    while at + len(start) / SR < LOOP:
        parts.append((start, at, 0.45))
        at += 8 * BEAT
    music = lay(*parts)
    assert len(music) == n
    save(level(rumble_cut(music), LEVEL["extract_music"]), "extract_music", outs)

    def theme(name):
        return unit(level(fade(trim(load(first, name + "_0")), 0.002, 0.8), LEVEL[name]))

    def built(parts, name):
        return level(fade(trim(rumble_cut(lay(*parts))), 0.002, 0.6), LEVEL[name])

    success = built([(pitch(start, 2), 0, 0.9), (theme("extract_success"), 1.0, 0.85)], "extract_success")
    save(settle(success), "extract_success", outs)
    save(built([(pitch(start, -5), 0, 1.0), (theme("extract_fail"), 1.4, 0.8)], "extract_fail"), "extract_fail", outs)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2], sys.argv[3:])
