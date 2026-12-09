"""Every gun's own handling sounds, made by AI (own_handling_jobs.json, made by make_handling_jobs.py: one Stable Audio
Open job per gun and action, 3 takes each, sao_multi.py), picked, finished and put in a guns pack as
mzguns:handling.<gun>.<action> (mag_out, mag_in, charge, bolt_open, bolt_close, pump, shell, break_open, break_close,
cyl_open, cyl_close, inspect, dry). The client mod plays a gun's own and falls back to the shared mzguns:handling.<action>;
MinecraftZombies plays them for players without the mod, and the dry fire for everyone.

  picking    each take starts at its first click (prepare_takes.attack_start); ranked by how much of it is in its first
             part (a click, not a long rattle) and how sharp it starts; the best 2 kept (own_handling_picks.json; reused
             unless --repick).
  finishing  cut to the action's length, saturated to a 13 dB crest (as punch.py does the shared ones), the same light
             blocky crunch as the shots (install_own.blocky), levelled to 0.8, and no louder than LOUDEST over the
             action's usual loudness (USUAL).

    python install_handling.py <takes dir: hand_<gun>__<action>_<n>.wav> <pack dir> [--repick]

Run with the Stable Audio venv's Python (it has soundfile).
"""
import json
import os
import sys

import numpy as np
from scipy import signal

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import install_own as own  # noqa: E402

SR = own.SR
KEEP = 2
PEAK = 0.8
PICKS = os.path.join(HERE, 'own_handling_picks.json')
# how long each plays at most (s)
LENGTH = {'mag_out': 0.6, 'mag_in': 0.6, 'charge': 0.75, 'bolt_open': 0.5, 'bolt_close': 0.5, 'pump': 0.7, 'shell': 0.35,
          'break_open': 0.7, 'break_close': 0.5, 'cyl_open': 0.6, 'cyl_close': 0.45, 'inspect': 1.2, 'dry': 0.3}
ZAPPY = ('ray_gun', 'wunderwaffe')  # (their handling hums and whines: allowed to be longer)
# the usual loudness of each action (dB RMS, the guns' median); none may be more than LOUDEST over it (the Ray Gun's
# whines and hums, levelled by their peak like the clicks, came out 6 to 11 dB louder than every other gun's)
USUAL = {'mag_out': -22.3, 'mag_in': -19.0, 'charge': -21.5, 'bolt_open': -20.7, 'bolt_close': -19.7, 'pump': -17.5,
         'shell': -19.2, 'break_open': -21.9, 'break_close': -18.1, 'cyl_open': -23.5, 'cyl_close': -22.5, 'inspect': -22.4,
         'dry': -22.2}
LOUDEST = 1.0


def load(path):
    x = own.load(path)
    return signal.sosfilt(signal.butter(2, 60, 'high', fs=SR, output='sos'), x)


def score(x, action):
    cap = int(LENGTH[action] * SR)
    e = own.envelope(x)
    rise = int(np.argmax(e[:max(1, cap // 44)]))
    inside = np.sum(x[:cap] ** 2) / (np.sum(x ** 2) + 1e-12)
    early = np.sum(x[:cap // 2] ** 2) / (np.sum(x[:cap] ** 2) + 1e-12)
    return 60 * inside + 30 * early - 0.3 * rise


def finish(x, action, gid):
    seconds = LENGTH[action] * (1.6 if gid in ZAPPY and action in ('mag_in', 'charge', 'inspect') else 1.0)
    x = own.cut(x, seconds)
    x = own.saturate(x, own.CREST_DB, len(x))
    x = own.blocky(x)
    x = x / (np.abs(x).max() + 1e-9) * PEAK
    db = 20 * np.log10(np.sqrt(np.mean(x ** 2)) + 1e-9)
    over = db - (USUAL[action] + LOUDEST)
    return x * 10 ** (-over / 20) if over > 0 else x


def main():
    takes, pack = sys.argv[1], sys.argv[2]
    repick = '--repick' in sys.argv
    root = os.path.join(pack, 'assets', 'mzguns')
    jobs = json.load(open(os.path.join(HERE, 'own_handling_jobs.json'), encoding='utf-8'))
    with open(os.path.join(root, 'sounds.json'), encoding='utf-8') as f:
        events = json.load(f)
    picks = {} if repick or not os.path.exists(PICKS) else json.load(open(PICKS, encoding='utf-8'))
    files = 0
    for job in jobs:
        key = job['name'][len('hand_'):]
        gid, action = key.split('__')
        if key not in picks:
            ranked = []
            for n in range(job['takes']):
                path = os.path.join(takes, '%s_%d.wav' % (job['name'], n))
                if os.path.exists(path):
                    ranked.append((-score(load(path), action), n))
            picks[key] = [n for _, n in sorted(ranked)[:KEEP]]
        variants = []
        for v, n in enumerate(picks[key]):
            x = finish(load(os.path.join(takes, '%s_%d.wav' % (job['name'], n))), action, gid)
            own.write_ogg(os.path.join(root, 'sounds', 'handling', gid, '%s_%d.ogg' % (action, v)), x)
            variants.append({'name': 'mzguns:handling/%s/%s_%d' % (gid, action, v), 'attenuation_distance': 16})
            files += 1
        events['handling.%s.%s' % (gid, action)] = {'subtitle': 'Gun handled' if action != 'dry' else 'Gun clicks empty',
                                                    'sounds': variants}
    with open(os.path.join(root, 'sounds.json'), 'w', encoding='utf-8') as f:
        json.dump(events, f, indent=1)
    with open(PICKS, 'w', encoding='utf-8') as f:
        json.dump(picks, f, indent=1)
    print('%d files, %d events' % (files, len(events)))


if __name__ == '__main__':
    main()
