"""Every gun's own shot, made by AI: own_shot_jobs.json has a Stable Audio Open prompt for each gun (its calibre, action,
era and character), 6 takes each (12 for a few; 3 for the Ray Gun and Wunderwaffe) (sao_batch.py; take n is seed n). This picks each gun's best 3 takes, finishes them
and puts them in a guns pack, in place of install_ai.py's shots (there, all guns of a kind shared the same 4 takes).

  picking    each take starts at its hit (prepare_takes.attack_start; a Ray Gun or Wunderwaffe zap that swells up, just
             before its loudest); one with a second shot in it (a burst or a double) is left out; the rest are ranked by
             how sharp the hit is and how full it sounds, and the best 3 kept (2 when only 2 came out single). The
             picks are written to own_shot_picks.json; when that file is there, its picks are used again (--repick to
             pick afresh).
  finishing  cut to its kind's length (automatic guns shortest, so fast fire doesn't smear), the gun's own synthesized
             low end (sounds.shot) under it as the close-up thump, saturated to a 13 dB crest like punch.py, then a
             "blocky" pass: every other sample held and the result rounded to 11 bits, mixed in under the clean shot, and
             a 12 kHz roll-off. Close to the real thing, with a little Minecraft crunch.
  Pack-a-Punch  a gun's own finished shot with sounds.py's electric zap over it (as before); the Ray Gun and the
             Wunderwaffe have their own Pack-a-Punched prompts (own_ray_gun_pap, own_wunderwaffe_pap) instead.
  specials   the Ray Gun a deep void blast, the Wunderwaffe crackling high-voltage arcs; both pitched down (PITCH).

    python install_own.py <takes dir: own_<gun>_<n>.wav> <pack dir> [--repick]

Run with the Stable Audio venv's Python (it has soundfile): %LOCALAPPDATA%/mz-audio-ai/sao/Scripts/python.exe
"""
import json
import os
import subprocess
import sys
import tempfile

import numpy as np
import soundfile as sf
from scipy import signal
from scipy.io import wavfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..'))
sys.path.insert(0, os.path.join(HERE, '..', '..', '..', 'resourcepack', 'ai'))
import sounds  # noqa: E402
from prepare_takes import attack_start  # noqa: E402

SR = 44100
KEEP = 3
# how many takes each gun has (own_shot_jobs.json: 6, or 12 where too few of the first 6 came out right)
TAKES = {j['name'][4:]: j['takes'] for j in json.load(open(os.path.join(HERE, 'own_shot_jobs.json'), encoding='utf-8'))}
PEAK = 0.95
PICKS = os.path.join(HERE, 'own_shot_picks.json')
# longest a shot of each kind plays (s): automatic fire every 2 ticks would smear long tails into a roar
LENGTH = {'pistol': 0.9, 'revolver': 1.4, 'smg': 0.7, 'rifle': 0.85, 'battle': 1.3, 'bolt': 1.8, 'sniper': 2.4,
          'lmg': 0.85, 'shotgun': 1.4, 'ray': 1.3, 'tesla': 1.9}
SPECIAL = {'ray_gun': 'ray', 'ray_gun_pap': 'ray', 'wunderwaffe': 'tesla', 'wunderwaffe_pap': 'tesla'}
LOW_HZ, THUMP = 220, 0.15
CREST_DB = 13.0


def load(path, special=False):
    x, sr = sf.read(path, always_2d=True)
    x = x.mean(axis=1)
    if sr != SR:
        x = signal.resample_poly(x, SR, sr)
    x = signal.sosfilt(signal.butter(2, 30, 'high', fs=SR, output='sos'), x)
    x = x / (np.abs(x).max() + 1e-9)
    x = x[attack_start(x):]
    if special:
        # a zap that swells up (the model's often do) starts just before its loudest: it goes off with the trigger
        p = int(np.argmax(envelope(x)))
        if p > 60:
            x = x[(p - 30) * int(0.001 * SR):].copy()
            x[:int(0.003 * SR)] *= np.linspace(0, 1, int(0.003 * SR))
    return x


def envelope(x):
    w = int(0.005 * SR)
    return np.sqrt(np.convolve(x ** 2, np.ones(w) / w, 'same'))[::int(0.001 * SR)]  # one value a millisecond


def second_shot(e):
    """Is there another hit after the first: a rise to a third of the loudest, from a dip at least 8 dB under it?"""
    p = int(np.argmax(e))
    low = e[p]
    for i in range(p + 60, len(e)):
        low = min(low, e[i])
        if e[i] > 0.33 * e.max() and e[i] > 2.5 * low:
            return True
    return False


def score(x, special):
    e = envelope(x)
    p = int(np.argmax(e))
    rise = p  # ms from the start of the hit to its loudest
    low = signal.sosfilt(signal.butter(2, 300, 'low', fs=SR, output='sos'), x[:int(0.25 * SR)])
    body = np.sqrt(np.mean(low ** 2)) / (np.sqrt(np.mean(x[:int(0.25 * SR)] ** 2)) + 1e-9)
    # (the Ray Gun and the Wunderwaffe: a zap that has to go off as the trigger is pulled, not swell up to it)
    # (the Wunderwaffe's zap is mostly crackle: one nearly all low rumble is not one; the Ray Gun's void blast may be deep)
    if special == 'ray':
        s = -rise * 0.5 + 30 * body
    elif special:
        s = -rise * 0.5 + 10 * min(body, 0.4) - (40 if body > 0.6 else 0)
    else:
        s = -rise + 40 * body
    double = not special and second_shot(e)
    return s, double, rise, body


def cut(x, seconds):
    n = min(len(x), int(seconds * SR))
    x = x[:n].copy()
    fade = min(n // 3, int(0.3 * SR))
    x[-fade:] *= np.linspace(1, 0, fade) ** 1.6
    x[:int(0.001 * SR)] *= np.linspace(0, 1, int(0.001 * SR))
    return x


def thump(gid, kind, size, n):
    low = sounds.shot('own_thump_' + gid, kind, size)
    low = signal.sosfiltfilt(signal.butter(4, LOW_HZ, 'low', fs=SR, output='sos'), low)
    low = low / (np.abs(low).max() + 1e-9)
    out = np.zeros(n)
    out[:min(n, len(low))] = low[:n]
    return out


def crest(x):
    return 20 * np.log10(np.abs(x).max() / (np.sqrt(np.mean(x ** 2)) + 1e-9))


def saturate(x, target, window):
    x = x / (np.abs(x).max() + 1e-9)
    y = x
    for drive in np.arange(1.0, 12.01, 0.25):
        y = np.tanh(x * drive) / np.tanh(drive)
        if crest(y[:window]) <= target:
            return y
    return y


def blocky(x, hold=2, bits=11, mix=0.4):
    held = np.repeat(x[::hold], hold)[:len(x)]
    q = 2 ** (bits - 1)
    crushed = np.round(held * q) / q
    y = (1 - mix) * x + mix * crushed
    return signal.sosfilt(signal.butter(2, 12000, 'low', fs=SR, output='sos'), y)


# the Ray Gun and the Wunderwaffe brought down (a rate: 0.8 plays it at 80%, lower and longer): the takes came out too high
PITCH = {'ray': 0.9, 'tesla': 0.8}


def finish(x, gid, kind, size):
    if kind in PITCH:
        x = signal.resample(x, int(round(len(x) / PITCH[kind])))
    x = cut(x, LENGTH[kind])
    if kind == 'ray':
        # the void blast's rumble taken down to a third under 150 Hz (where small speakers play nothing anyway), so its
        # warping and shimmer are what's heard once it is levelled
        lo = signal.sosfiltfilt(signal.butter(4, 150, 'low', fs=SR, output='sos'), x)
        x = (x - lo) + 0.3 * lo
    if kind == 'tesla':
        # the crackle's weight: the synthesized Wunderwaffe's low thump and thunder (sounds.tesla) under it
        low = sounds.tesla('own_low_' + gid, gid.endswith('_pap'))
        low = signal.sosfiltfilt(signal.butter(4, 250, 'low', fs=SR, output='sos'), low)
        low = np.pad(low, (0, max(0, len(x) - len(low))))[:len(x)]
        x = x / (np.abs(x).max() + 1e-9) + 0.45 * low / (np.abs(low).max() + 1e-9)
    if kind not in ('ray', 'tesla'):
        x = x / (np.abs(x).max() + 1e-9) + THUMP * thump(gid, kind, size, len(x))
    x = saturate(x, CREST_DB, int(0.15 * SR))
    x = blocky(x)
    return x / (np.abs(x).max() + 1e-9) * PEAK


def pap(key, x):
    zap = sounds.pap_layer(key, np.zeros(len(x)))
    y = x / (np.abs(x).max() + 1e-9) + 0.35 * zap
    return y / (np.abs(y).max() + 1e-9) * PEAK


def write_ogg(path, x):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, 'x.wav')
        wavfile.write(wav, SR, (np.clip(x, -1, 1) * 32767).astype(np.int16))
        subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '6', path],
                       check=True)


def pick(takes, name, special):
    ranked = []
    for n in range(TAKES[name]):
        path = os.path.join(takes, 'own_%s_%d.wav' % (name, n))
        if not os.path.exists(path):
            continue
        s, double, rise, body = score(load(path, special), special)
        ranked.append((double, -s, n, rise, body))
    ranked.sort()
    singles = sum(1 for r in ranked if not r[0])
    if singles < KEEP:
        print('  %s: only %d takes with a single shot' % (name, singles))
    if 2 <= singles < KEEP:
        ranked = ranked[:singles]  # (two good ones rather than a third with a second shot in it)
    for double, s, n, rise, body in ranked:
        print('  %s take %d: %s rise %d ms, body %.2f, score %.1f' % (name, n, 'DOUBLE' if double else 'single', rise, body, -s))
    return [n for _, _, n, _, _ in ranked[:KEEP]]


def main():
    takes, pack = sys.argv[1], sys.argv[2]
    repick = '--repick' in sys.argv
    root = os.path.join(pack, 'assets', 'mzguns')
    with open(os.path.join(root, 'sounds.json'), encoding='utf-8') as f:
        events = json.load(f)
    picks = {} if repick or not os.path.exists(PICKS) else json.load(open(PICKS, encoding='utf-8'))
    guns = [(gid, kind, size) for gid, (kind, size) in sounds.GUN_SOUNDS.items()]
    guns += [(gid, kind, 1.0) for gid, kind in SPECIAL.items() if gid.endswith('_pap')]
    files = 0
    for gid, kind, size in guns:
        special = kind if kind in ('ray', 'tesla') else None
        if gid not in picks:
            picks[gid] = pick(takes, gid, special)
        plain, papped = [], []
        for v, n in enumerate(picks[gid]):
            x = finish(load(os.path.join(takes, 'own_%s_%d.wav' % (gid, n)), special), gid, kind, size)
            write_ogg(os.path.join(root, 'sounds', 'gun', '%s_%d.ogg' % (gid, v)), x)
            plain.append({'name': 'mzguns:gun/%s_%d' % (gid, v), 'attenuation_distance': 64 if kind == 'tesla' else 48})
            files += 1
            if not special:
                write_ogg(os.path.join(root, 'sounds', 'gun', '%s_pap_%d.ogg' % (gid, v)), pap('gun.%s_pap_%d' % (gid, v), x))
                papped.append({'name': 'mzguns:gun/%s_pap_%d' % (gid, v), 'attenuation_distance': 48})
                files += 1
        events['gun.' + gid] = {'subtitle': 'Gunshot', 'sounds': plain}
        if papped:
            events['gun.%s_pap' % gid] = {'subtitle': 'Gunshot', 'sounds': papped}
        # variants past the ones kept (the old sets had 4) are no longer played
        for v in range(len(picks[gid]), 8):
            for stem in ('%s_%d' % (gid, v), '%s_pap_%d' % (gid, v)):
                old = os.path.join(root, 'sounds', 'gun', stem + '.ogg')
                if os.path.exists(old) and not any(s['name'] == 'mzguns:gun/' + stem for e in events.values() for s in e['sounds']):
                    os.remove(old)
    with open(os.path.join(root, 'sounds.json'), 'w', encoding='utf-8') as f:
        json.dump(events, f, indent=1)
    with open(PICKS, 'w', encoding='utf-8') as f:
        json.dump(picks, f, indent=1)
    print('%d files, %d events' % (files, len(events)))


if __name__ == '__main__':
    main()
