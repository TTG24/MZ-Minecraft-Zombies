"""The power-up announcer (mz:announcer_<power-up>): a deep, growling boss voice calling out each power-up as it's picked up.

Run:  python make_announcer.py [--style zombie|ghost|ghostgrit|german|germanaccent|germanserious|ghostaccent] [--new-takes] [sounds dir ...]
      (default: DEFAULT_STYLE, into ./assets/mz/sounds next to this script)

Styles (STYLES below; DEFAULT_STYLE, "ghostaccent", is the one in the pack): "zombie" is deep, groaning and dark. "ghost" is lighter and airy: a breathy,
wavering, doubled voice with a faint octave-up shimmer, a reverse-reverb swell rising into the words and a long, pale hall.
"ghostgrit" is the ghost with part of the zombie's grit. "german" and "germanaccent": ghostgrit with a German voice
(python -m piper.download_voices de_DE-thorsten-high), saying the lines in German or reading the English ones.
"ghostaccent": the pure ghost, reading the English lines in that German accent. "germanserious": germanaccent, steady
and commanding.

Piper says a line a little differently every time, so each line's take is kept (in TAKES) and used again on later runs:
changing the effects below changes only the effects. --new-takes has Piper say them all again.

The words are spoken by Piper (offline neural speech: pip install piper-tts) with the voice in VOICE_MODEL, drawn out
like World at War's announcer (LENGTH), then made into a big, gritty voice matched to a reference recording (measured: voice pitch about 95 Hz, almost dry, the weight below
300 Hz, the middle 1-3 kHz scooped about 18 dB, grit kept at 3-8 kHz):
  - the pitch barely lowered (to about 95 Hz), but the throat (formants) lowered a lot, so it sounds huge, not slowed down;
  - a quiet layer an octave below for weight, and a second voice a little out of tune and late (thick, not one clean voice);
  - a rasp: the voice's mouth shapes driven by breath and uneven throat clicks instead of a clean tone (LPC
    cross-synthesis), so it sounds hoarse and dead rather than synthetic;
  - the zombie: the same mouth shapes driven by the pack's own zombie groans (mz:zombie_groan_*, from GROANS), so the
    words come out of a zombie's throat; the cleaner voice stays under it so they can still be understood;
  - an uneven, jittery throat rattle (a steady one is what makes a voice sound like a robot), then distortion;
  - dark EQ (the top cut back);
  - a stutter on the lines in STUTTER ("f-f-f-free sale"): the first sound of the words said quickly a few times
    before them, crisp (added after the tuning in, at the word's own level);
  - tuning in, like the newer games' announcer: the voice fades in from muffled and wavers in and out, steadying until
    it's solid by the end of the words (FADE_IN, FLICKER_DEPTH, FLICKER_END);
  - a gasping wind that follows the words (the reference Fire Sale clip's breathy band sits only about 7 dB under its
    voice): a whispered copy of the words plus a band of moving wind, rising with each word and trailing after it
    (WIND, WIND_RELEASE); added after the dark EQ, so the voice stays dark and the wind airy;
  - a big dark space the words ring on in (after the tuning in, so it rings on through the dips).
Get the voice once with:  python -m piper.download_voices en_GB-alan-medium   (in %LOCALAPPDATA%/piper-voices; or set
PIPER_VOICE to a .onnx voice file). Needs piper-tts, ffmpeg (with rubberband), numpy and scipy. A preview of all of them one after another goes to the temp
folder.
"""
import os
import subprocess
import sys
import tempfile

import numpy as np
from scipy import signal
from scipy.io import wavfile

SR = 44100
LINES = {
    'max_ammo': 'Maximized ammo!',
    'insta_kill': 'Instant death!',
    'double_points': 'Extra points!',
    'nuke': 'Exploding bomb!',
    'carpenter': 'Full repair!',
    'fire_sale': 'Free sale!',
}
VOICE_MODEL = os.environ.get('PIPER_VOICE') or os.path.join(os.environ.get('LOCALAPPDATA', os.path.expanduser('~')), 'piper-voices',
                                                             'en_GB-alan-medium.onnx')
LENGTH = 1.6      # Piper's length scale: words drawn out (1 = normal speed)
TAKES = os.path.join(os.path.dirname(VOICE_MODEL), 'announcer-takes')
# How the voice delivers the words (part of what makes a kept take, so changing them makes new takes):
SPEAKER = None       # a voice with several speakers: which (thorsten_emotional: 1 angry, 4 neutral, ...)
NOISE_SCALE = None   # how much the intonation varies (Piper's default 0.667; lower = flatter, more deadpan)
NOISE_W = None       # how much the word timing varies (default 0.8; lower = steadier)
END = None           # replaces the lines' "!" (e.g. "." for a statement rather than an exclamation)
NEW_TAKES = False
PITCH = 0.88      # the voice's pitch: Alan speaks at about 103-110 Hz, the reference at about 95
FORMANT = 0.71    # the throat: lowered much more than the pitch
TEMPO = 1.0       # (LENGTH already slows it)
SUB_GAIN = 0.35   # the layer an octave down
DOUBLE_GAIN = 0.25# the second voice, a little out of tune and late
RASP_GAIN = 0.5   # the hoarse throat layer
ZOMBIE_GAIN = 0.75 # the words spoken through the zombie groans
GROAN_PITCH = 0.7 # the groans played this much lower (and slower) first, so the zombie stays deep
# Lines that stutter on their first sound: how many times it's said before the words, and how long a piece is cut
# (matched to the reference Fire Sale clip: about 8 quick bursts, one every 0.11-0.12 s, getting louder and running
# straight into the words: "f-f-f-f-f-f-f-fire")
STUTTER = {key: 8 for key in LINES}
STUTTER_LEN = 0.075  # seconds of the first sound in each stutter
STUTTER_GAP = 0.04   # from the end of one to the next (and to the words)
STUTTER_FROM_DB = -17  # the first burst against the last (they build up evenly in dB)
STUTTER_LEVEL_DB = -5  # the last burst against the start of the words, as the ear hears it (the same on every line)
THUMP = 0.0          # a low thump under each burst (0 = none)
ONSET_MIN_DB = -8    # the words' first 0.2 s are raised to at least this against the rest (a quiet "Ex" or "F" stays heard)
WIND = 0.04          # the gasping wind against the voice (0 = none). Keep it low: the ear hears its band far more
                     # than the voice's bass, so even 0.5 drowns the voice
WIND_RELEASE = 0.1   # seconds the wind takes to die away after a word
FADE_IN = 0.25    # tuning in: the share of the words it takes to open up fully
FADE_FROM = 0.55  # how loud the words start (the stutters before them do the building up)
MUFFLE = 0.5      # how muffled the words start (1 = fully: that hides the first consonant, the "fr" of "free")
FLICKER_DEPTH = 0.5   # how far the waver dips at the start
FLICKER_END = 0.5     # the share of the words by which the waver has settled
VOICE_GAIN = 1.0  # the clean(er) voice under it, for the words
GROANS = os.environ.get('MZ_GROANS') or r'Z:\plugins\TacticalMovementPlugin\packs\zombie-sounds\assets\mz\sounds'
DRIVE = 2.4       # distortion
ROUGH = 0.16      # how much the throat rattle shakes the voice
# Tone and space
LOW_SHELF_DB = 3     # bass lift (negative: thinner)
LOWPASS = 6500       # nothing above this (Hz)
ROOM_SECONDS, ROOM_WET, ROOM_DECAY, ROOM_LP = 1.3, 0.26, 5.5, 1800   # the reverb: length, amount, how fast it dies, its tone
# Ghost layers (0 = off in the zombie style)
SHIMMER = 0.0        # a faint copy an octave up, airy
VIBRATO_MS = 0.0     # a slow, uneven drift in pitch (how far, in ms of delay)
PRE_SWELL = 0.0      # a reverse-reverb swell rising into the words

DEFAULT_STYLE = 'ghostaccent'   # the one in the pack

STYLES = {
    'zombie': {},
    'ghost': {
        'PITCH': 0.97, 'FORMANT': 0.92, 'SUB_GAIN': 0.06, 'DOUBLE_GAIN': 0.6, 'RASP_GAIN': 0.35, 'ZOMBIE_GAIN': 0.12,
        'DRIVE': 1.3, 'ROUGH': 0.04, 'WIND': 0.12, 'LOW_SHELF_DB': -3, 'LOWPASS': 9000,
        'ROOM_SECONDS': 2.6, 'ROOM_WET': 0.5, 'ROOM_DECAY': 2.2, 'ROOM_LP': 4500,
        'SHIMMER': 0.18, 'VIBRATO_MS': 2.5, 'PRE_SWELL': 0.5,
    },
    # the ghost's airy layers, with part of the zombie's grit: some groan-throat and rasp, a bit of rattle and
    # distortion, a lower throat and some bass back
    'ghostgrit': {
        'PITCH': 0.92, 'FORMANT': 0.82, 'SUB_GAIN': 0.15, 'DOUBLE_GAIN': 0.45, 'RASP_GAIN': 0.45, 'ZOMBIE_GAIN': 0.4,
        'DRIVE': 2.0, 'ROUGH': 0.1, 'WIND': 0.08, 'LOW_SHELF_DB': 0, 'LOWPASS': 8000,
        'ROOM_SECONDS': 2.1, 'ROOM_WET': 0.42, 'ROOM_DECAY': 2.8, 'ROOM_LP': 3500,
        'SHIMMER': 0.12, 'VIBRATO_MS': 2.0, 'PRE_SWELL': 0.4,
    },
}
# German: the ghostgrit sound with Piper's German voice (Thorsten, who speaks at about 120-130 Hz, so lowered further to
# about 95). "german" says the lines in German; "germanaccent" reads the English lines with German pronunciation.
_THORSTEN = os.path.join(os.path.dirname(VOICE_MODEL), 'de_DE-thorsten-high.onnx')
STYLES['german'] = dict(STYLES['ghostgrit'], VOICE_MODEL=_THORSTEN, PITCH=0.76, FORMANT=0.78, LINES={
    'max_ammo': 'Maximale Munition!',
    'insta_kill': 'Sofortiger Tod!',
    'double_points': 'Extrapunkte!',
    'nuke': 'Explodierende Bombe!',
    'carpenter': 'Volle Reparatur!',
    'fire_sale': 'Gratis Verkauf!',
})
STYLES['germanaccent'] = dict(STYLES['ghostgrit'], VOICE_MODEL=_THORSTEN, PITCH=0.76, FORMANT=0.78)
# the pure ghost, read in Thorsten's German accent (lowered only to where the ghost sits, about 100 Hz)
# germanaccent made serious: steady and commanding (no pitch drift or shimmer, a thinner double, shallow wavering), spoken
# firmer (less drawn out), a little lower with more chest, a tighter hall and less swell; the grit and stutters stay
STYLES['germanserious'] = dict(STYLES['germanaccent'], LENGTH=1.35, PITCH=0.72, LOW_SHELF_DB=3, VIBRATO_MS=0.5, SHIMMER=0.03,
                               DOUBLE_GAIN=0.25, FLICKER_DEPTH=0.3, PRE_SWELL=0.2, WIND=0.05,
                               ROOM_SECONDS=1.6, ROOM_WET=0.32, ROOM_DECAY=3.5)
# The German accent voice made serious, three ways to try: flatter intonation and statements instead of exclamations
# ("flat"); Thorsten's angry voice ("angry"); his neutral voice, flat ("neutral"). All with the germanaccent sound.
_EMOTIONAL = os.path.join(os.path.dirname(VOICE_MODEL), 'de_DE-thorsten_emotional-medium.onnx')
STYLES['serious_flat'] = dict(STYLES['germanaccent'], NOISE_SCALE=0.3, NOISE_W=0.4, END='.')
STYLES['serious_angry'] = dict(STYLES['germanaccent'], VOICE_MODEL=_EMOTIONAL, SPEAKER=1, END='.', PITCH=0.44, FORMANT=0.66)  # (angry: about 175 Hz)
STYLES['serious_neutral'] = dict(STYLES['germanaccent'], VOICE_MODEL=_EMOTIONAL, SPEAKER=4, NOISE_SCALE=0.3, NOISE_W=0.4,
                                 END='.')
STYLES['ghostaccent'] = dict(STYLES['ghost'], VOICE_MODEL=_THORSTEN, PITCH=0.86, FORMANT=0.95, LOW_SHELF_DB=-7)  # (Thorsten is darker: less bass)
rng = np.random.default_rng(3)


def speak(text, wav):
    """Piper to a wav file: the kept take of this line (same voice, length and words), or a new one, then kept."""
    import hashlib
    import shutil
    if END is not None:
        text = text.rstrip('!.') + END
    key = '%s|%s|%s' % (os.path.basename(VOICE_MODEL), LENGTH, text)
    if (SPEAKER, NOISE_SCALE, NOISE_W) != (None, None, None):
        key += '|%s|%s|%s' % (SPEAKER, NOISE_SCALE, NOISE_W)  # (takes made before these existed keep their name)
    take = os.path.join(TAKES, hashlib.sha1(key.encode()).hexdigest()[:16] + '.wav')
    if os.path.isfile(take) and not NEW_TAKES:
        shutil.copy(take, wav)
        return
    if not os.path.isfile(VOICE_MODEL):
        sys.exit('No Piper voice at %s: python -m piper.download_voices en_GB-alan-medium (in that folder), or set PIPER_VOICE.'
                 % VOICE_MODEL)
    cmd = [sys.executable, '-m', 'piper', '-m', VOICE_MODEL, '-f', wav, '--length-scale', str(LENGTH)]
    if SPEAKER is not None:
        cmd += ['-s', str(SPEAKER)]
    if NOISE_SCALE is not None:
        cmd += ['--noise-scale', str(NOISE_SCALE)]
    if NOISE_W is not None:
        cmd += ['--noise-w-scale', str(NOISE_W)]
    subprocess.run(cmd, input=text.encode('utf-8'), check=True, stderr=subprocess.DEVNULL)
    os.makedirs(TAKES, exist_ok=True)
    shutil.copy(wav, take)


def ffmpeg_af(src, dst, af):
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', src, '-af', af, '-ac', '1', '-ar', str(SR), dst], check=True)


def read(p):
    sr, x = wavfile.read(p)
    x = x.astype(np.float64)
    return x / (np.abs(x).max() + 1e-9)


def voice_layer(raw, tmp, pitch, formant, tempo, tag):
    """Pitch and formants moved separately: down by the formant ratio with the formants (the throat follows), then back
    up to the wanted pitch with the formants left where they are."""
    a = os.path.join(tmp, tag + '_a.wav')
    b = os.path.join(tmp, tag + '_b.wav')
    ffmpeg_af(raw, a, 'aresample=%d,rubberband=pitch=%.4f:tempo=%.4f:formant=shifted' % (SR, formant, tempo))
    ffmpeg_af(a, b, 'rubberband=pitch=%.4f:formant=preserved' % (pitch / formant))
    return read(b)


def peak_eq(x, f0, gain_db, q):
    """A peaking EQ band (RBJ)."""
    A = 10 ** (gain_db / 40)
    w = 2 * np.pi * f0 / SR
    al = np.sin(w) / (2 * q)
    b = [1 + al * A, -2 * np.cos(w), 1 - al * A]
    a = [1 + al / A, -2 * np.cos(w), 1 - al / A]
    return signal.lfilter(b, a, x)


def shelf_low(x, f0, gain_db):
    A = 10 ** (gain_db / 40)
    w = 2 * np.pi * f0 / SR
    al = np.sin(w) / 2 * np.sqrt(2)
    c = np.cos(w)
    b = [A * ((A + 1) - (A - 1) * c + 2 * np.sqrt(A) * al), 2 * A * ((A - 1) - (A + 1) * c), A * ((A + 1) - (A - 1) * c - 2 * np.sqrt(A) * al)]
    a = [(A + 1) + (A - 1) * c + 2 * np.sqrt(A) * al, -2 * ((A - 1) + (A + 1) * c), (A + 1) + (A - 1) * c - 2 * np.sqrt(A) * al]
    return signal.lfilter(b, a, x)


def room(x, seconds=None, wet=None, wet_only=False):
    """A big space the words ring on in (ROOM_*: the zombie's is dark and about a second; the ghost's long and pale)."""
    seconds = ROOM_SECONDS if seconds is None else seconds
    wet = ROOM_WET if wet is None else wet
    m = int(seconds * SR)
    t = np.arange(m) / SR
    ir = rng.standard_normal(m) * np.exp(-t * ROOM_DECAY)
    ir = signal.sosfilt(signal.butter(2, ROOM_LP, 'low', fs=SR, output='sos'), ir)
    ir[:int(0.025 * SR)] = 0
    ir /= np.sqrt((ir ** 2).sum())
    w = signal.fftconvolve(x, ir)[:len(x)]
    w = wet * w / (np.abs(w).max() + 1e-9) * np.abs(x).max()
    return w if wet_only else x + w


def drift(v):
    """A ghost's waver: the pitch drifting slowly and unevenly (a delay that moves a few ms)."""
    n = len(v)
    lfo = signal.sosfiltfilt(signal.butter(2, 0.8, 'low', fs=SR, output='sos'), rng.standard_normal(n))
    lfo = lfo / (np.abs(lfo).max() + 1e-9) + 0.5 * np.sin(2 * np.pi * 0.37 * np.arange(n) / SR)
    d = (VIBRATO_MS / 1000 * SR) * (1.5 + lfo / 1.5)
    idx = np.clip(np.arange(n) - d, 0, n - 1)
    return np.interp(idx, np.arange(n), v)


def pre_swell(v):
    """A reverse-reverb swell rising into the words (the reverb of the words, played backwards, before them)."""
    lead = int(1.0 * SR)
    padded = np.pad(v, (lead, 0))
    swell = room(padded[::-1], seconds=2.0, wet=1.0, wet_only=True)[::-1]
    swell = signal.sosfilt(signal.butter(2, 250, 'high', fs=SR, output='sos'), swell)
    # only the part before the words, rising
    start = word_start(v) + lead
    ramp = np.zeros(len(padded))
    ramp[:start] = np.linspace(0, 1, start) ** 2
    return padded + PRE_SWELL * swell * ramp * (np.abs(v).max() / (np.abs(swell).max() + 1e-9))


def lpc(frame, order):
    """Linear prediction coefficients (the mouth shape) of a frame."""
    from scipy.linalg import solve_toeplitz
    r = np.correlate(frame, frame, 'full')[len(frame) - 1:len(frame) + order]
    if r[0] <= 1e-9:
        return np.r_[1.0, np.zeros(order)]
    r[0] *= 1.0001
    a = solve_toeplitz(r[:-1], -r[1:])
    return np.r_[1.0, a]


def throat(n):
    """What drives the rasp: breath, plus uneven clicks 30-60 a second (vocal fry), each a little burst."""
    e = rng.standard_normal(n) * 0.5
    i = 0
    while i < n:
        i += int(SR / rng.uniform(30, 60))
        if i < n:
            m = min(n - i, int(0.004 * SR))
            e[i:i + m] += rng.uniform(1.5, 4.0) * np.exp(-np.arange(m) / (0.0012 * SR)) * rng.choice([-1, 1])
    return e


def groans(n, tmp):
    """The pack's zombie groans one after another (shuffled, silences cut), whitened so their own vowels don't cover
    the words: what the zombie layer speaks with."""
    import glob
    files = sorted(glob.glob(os.path.join(GROANS, 'zombie_groan_*.ogg')))
    if not files:
        sys.exit('No zombie groans (zombie_groan_*.ogg) in %s: set MZ_GROANS to the folder that has them.' % GROANS)
    out = []
    order = list(rng.permutation(len(files)))
    while sum(len(x) for x in out) < n + SR:
        f = files[order[len(out) % len(files)]]
        w = os.path.join(tmp, 'groan.wav')
        subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', f, '-ac', '1', '-ar', str(SR), w], check=True)
        x = read(w)
        loud = np.where(np.abs(x) > 0.05)[0]
        if len(loud):
            x = x[loud[0]:loud[-1]]
            fade = min(len(x) // 4, int(0.02 * SR))
            x[:fade] *= np.linspace(0, 1, fade)
            x[-fade:] *= np.linspace(1, 0, fade)
            x = signal.resample(x, int(len(x) / GROAN_PITCH))  # (deeper, and slower)
            out.append(x / (np.sqrt(np.mean(x ** 2)) + 1e-9))
    g = np.concatenate(out)[:n + 1024]
    # whiten: take each frame's own mouth shape back out, leaving the throat (rasp, gurgle, pitch)
    res = np.zeros_like(g)
    fn, hop = 1024, 512
    win = np.hanning(fn)
    for i in range(0, len(g) - fn, hop):
        a = lpc(g[i:i + fn] * win, 18)
        res[i:i + fn] += signal.lfilter(a, [1.0], g[i:i + fn]) * win
    return 0.75 * res / (np.abs(res).max() + 1e-9) + 0.25 * g / (np.abs(g).max() + 1e-9)


def rasp(voice, src=None):
    """The voice's mouth shapes, frame by frame, driven by src (default throat(): hoarse and breathy) instead of the voice."""
    n, hop, order = 1024, 256, 24
    win = np.hanning(n)
    if src is None:
        src = throat(len(voice) + n)
    src = np.pad(src, (0, max(0, len(voice) + n - len(src))))
    out = np.zeros(len(voice) + n)
    norm = np.zeros(len(voice) + n)
    pre = signal.lfilter([1, -0.9], [1], voice)  # (pre-emphasis: a better mouth shape from the voice)
    for i in range(0, len(voice) - n, hop):
        fr = pre[i:i + n] * win
        a = lpc(fr, order)
        y = signal.lfilter([1.0], a, src[i:i + n] * win)
        rms_v = np.sqrt(np.mean((voice[i:i + n] * win) ** 2))
        rms_y = np.sqrt(np.mean(y ** 2)) + 1e-9
        out[i:i + n] += y / rms_y * rms_v * win
        norm[i:i + n] += win ** 2
    out = out[:len(voice)] / np.maximum(norm[:len(voice)], 1e-3)
    return signal.lfilter([1], [1, -0.9], out) * 0.1  # (undo the pre-emphasis)


def rattle(n):
    """An uneven throat rattle: a shake around 25-45 a second that wanders and stutters, never a steady tone."""
    rate = 35 + 10 * signal.sosfilt(signal.butter(2, 3, 'low', fs=SR, output='sos'), rng.standard_normal(n)) * 6
    phase = 2 * np.pi * np.cumsum(np.clip(rate, 18, 60)) / SR
    shake = np.sign(np.sin(phase)) * np.abs(np.sin(phase)) ** 0.5
    depth = signal.sosfilt(signal.butter(2, 4, 'low', fs=SR, output='sos'), np.abs(rng.standard_normal(n))) * 2.2
    return 1 - ROUGH * np.clip(depth, 0, 1) * (0.5 + 0.5 * shake)


def smoothstep(x):
    x = np.clip(x, 0, 1)
    return x * x * (3 - 2 * x)


def word_start(v):
    """Where the words start: the first sound that stays audible (over 4% of the loudest) for 30 ms, less 10 ms. (Not the
    first point near full loudness: a quiet opening like the "Ex" of "Exploding" or the "F" of "Free" would be cut off.)"""
    env = signal.sosfiltfilt(signal.butter(2, 50, 'low', fs=SR, output='sos'), np.abs(v))
    on = env > 0.04 * env.max()
    run = int(0.03 * SR)
    held = np.convolve(on, np.ones(run), 'valid') >= run
    return max(0, int(np.argmax(held)) - int(0.01 * SR)) if held.any() else 0


def heard(x):
    """Loudness roughly as the ear weighs it (bass counts less, the consonant range more): RMS after a K-like weighting."""
    k = signal.sosfilt(signal.butter(2, 100, 'high', fs=SR, output='sos'), x)
    k = k + 0.6 * signal.sosfilt(signal.butter(2, 1500, 'high', fs=SR, output='sos'), k)
    return np.sqrt(np.mean(k ** 2)) + 1e-9


def lift_onset(v, src):
    """If the words open much quieter than they go on (Piper's "Ex" of "Exploding" is), raise the opening to ONSET_MIN_DB
    under the rest, easing back to normal over the next 0.15 s."""
    a = word_start(src)
    head = v[a:a + int(0.2 * SR)]
    rest = v[a + int(0.2 * SR):a + int(0.8 * SR)]
    if not len(head) or not len(rest):
        return v
    diff = 20 * np.log10(heard(head) / heard(rest))
    if diff >= ONSET_MIN_DB:
        return v
    boost = 10 ** (min(12, ONSET_MIN_DB - diff) / 20)
    g = np.ones(len(v))
    n1, n2 = int(0.2 * SR), int(0.35 * SR)
    g[a:a + n1] = boost
    g[a + n1:a + n2] = np.linspace(boost, 1, n2 - n1)[:max(0, min(n2 - n1, len(v) - a - n1))] if a + n1 < len(v) else []
    return v * g[:len(v)]


def stutter(v, src, times):
    """The first sound of the words (cut from src, the voice before tuning in), said `times` times before them in v:
    "f-f-f-f-free". Every line builds the same way: each burst set by how loud it sounds (not by its raw level, so a dull
    "m" and a bright "f" come out alike), from STUTTER_FROM_DB up to STUTTER_LEVEL_DB under the words, each with the same
    sharp start and short tail; anything before the words (a breath) is left out."""
    if times <= 0:
        return v
    a = word_start(src)
    n = int(STUTTER_LEN * SR)
    piece = src[a:a + n].copy()
    shape = np.ones(len(piece))
    att, rel = int(0.003 * SR), int(0.025 * SR)
    shape[:att] = np.linspace(0, 1, att)
    shape[-rel:] = np.linspace(1, 0, rel) ** 1.5
    piece *= shape
    piece /= heard(piece)
    word = heard(v[a:a + int(0.6 * SR)])
    gap = np.zeros(int(STUTTER_GAP * SR))
    parts = [np.zeros(a)]
    for i in range(times):
        db = STUTTER_LEVEL_DB + STUTTER_FROM_DB * (1 - i / max(1, times - 1))
        parts += [piece * word * 10 ** (db / 20), gap]
        if THUMP > 0:
            m = min(int(0.35 * SR), len(piece) + len(gap))
            tt = np.arange(m) / SR
            parts[-2] = parts[-2].copy()
            thump = np.sin(2 * np.pi * (70 * tt - 40 * tt ** 2)) * np.exp(-tt / 0.09) * word * 10 ** (db / 20) * 1.2 * THUMP
            k = min(len(parts[-2]), m)
            parts[-2][:k] += thump[:k]
    parts.append(v[a:])
    return np.concatenate(parts)


def follow(v, attack=0.02, release=0.25):
    """The voice's loudness, rising fast and falling slowly (so what follows it trails on after each word)."""
    x = np.abs(v)
    x = signal.sosfiltfilt(signal.butter(2, 30, 'low', fs=SR, output='sos'), x)
    up, down = np.exp(-1 / (attack * SR)), np.exp(-1 / (release * SR))
    out = np.zeros_like(x)
    e = 0.0
    xs = x.tolist()
    for i, s in enumerate(xs):
        e = up * e + (1 - up) * s if s > e else down * e + (1 - down) * s
        out[i] = e
    return out


def wind(v, main):
    """A gasping wind that follows the words: a whisper of them (their mouth shapes made of breath) and a band of wind
    whose pitch drifts, both rising with each word and trailing off after it."""
    n = len(v)
    whisper = rasp(np.pad(main, (0, max(0, n - len(main))))[:n], rng.standard_normal(n + 1024))
    whisper = signal.sosfilt(signal.butter(2, 900, 'high', fs=SR, output='sos'), whisper)
    # wind: noise through a band whose middle drifts between about 1.2 and 3.5 kHz
    noise = rng.standard_normal(n)
    drift = signal.sosfiltfilt(signal.butter(2, 1.5, 'low', fs=SR, output='sos'), rng.standard_normal(n))
    drift /= np.abs(drift).max() + 1e-9
    air = np.zeros(n)
    block = 2048
    for i in range(0, n, block):
        c = 2200 + 1100 * drift[min(n - 1, i + block // 2)]
        sos = signal.butter(2, [c * 0.6, c * 1.5], 'band', fs=SR, output='sos')
        air[i:i + block] = signal.sosfilt(sos, noise[i:i + block])
    air = signal.sosfiltfilt(signal.butter(2, 6000, 'low', fs=SR, output='sos'), air)
    env = follow(v, 0.02, WIND_RELEASE)
    env /= env.max() + 1e-9
    w = (whisper / (np.sqrt(np.mean(whisper ** 2)) + 1e-9) * 0.6 + air / (np.sqrt(np.mean(air ** 2)) + 1e-9) * 0.4) * env
    # as loud as WIND against the voice while it speaks
    loud = env > 0.25
    if loud.any():
        w *= WIND * np.sqrt(np.mean(v[loud] ** 2)) / (np.sqrt(np.mean(w[loud] ** 2)) + 1e-9)
    return w


def tune_in(v):
    """The voice coming through: muffled and quiet at first, opening up, and wavering in and out (unevenly, about 5-11
    times a second) less and less until it holds steady."""
    loud = np.where(np.abs(v) > 0.02 * np.abs(v).max())[0]
    if not len(loud):
        return v
    a, b = loud[0], loud[-1]
    n = len(v)
    pos = np.clip((np.arange(n) - a) / max(1, b - a), 0, 1)   # 0 at the first word, 1 at the last sound
    t = np.arange(n) / SR
    opened = smoothstep(pos / FADE_IN)
    # the waver: two uneven wobbles and a slow drift, so it never sounds like a steady tremolo
    w = (np.sin(2 * np.pi * (6.3 * t + 0.8 * np.sin(2 * np.pi * 0.9 * t)) + rng.uniform(0, 6))
         + 0.7 * np.sin(2 * np.pi * 10.7 * t + rng.uniform(0, 6))
         + 0.5 * signal.sosfilt(signal.butter(2, 4, 'low', fs=SR, output='sos'), rng.standard_normal(n)) * 8)
    w = np.clip(w / 2.2, -1, 1)
    depth = FLICKER_DEPTH * (1 - smoothstep(pos / FLICKER_END))
    gain = (FADE_FROM + (1 - FADE_FROM) * opened) * (1 - depth * (0.5 + 0.5 * w))
    # muffled while it's still coming through: the highs open up with it
    muffled = signal.sosfilt(signal.butter(2, 700, 'low', fs=SR, output='sos'), v)
    clear = (1 - MUFFLE + MUFFLE * opened) * (1 - 0.6 * depth * (0.5 + 0.5 * w))
    return (muffled * (1 - clear) + v * clear) * gain


def monster(text, tmp, key=None):
    raw = os.path.join(tmp, 'raw.wav')
    speak(text, raw)
    main = voice_layer(raw, tmp, PITCH, FORMANT, TEMPO, 'main')
    low = voice_layer(raw, tmp, PITCH / 2, FORMANT * 0.85, TEMPO, 'sub')
    double = voice_layer(raw, tmp, PITCH * 0.965, FORMANT * 0.93, TEMPO, 'double')
    n = max(len(main), len(low), len(double)) + int(0.03 * SR)
    main = np.pad(main, (0, n - len(main)))
    low = np.pad(low, (0, n - len(low)))
    lag = int(0.022 * SR)  # the second voice a moment late
    double = np.pad(double, (lag, n - len(double) - lag))
    v = VOICE_GAIN * (main + DOUBLE_GAIN * double) + SUB_GAIN * low
    if SHIMMER > 0:
        hi = voice_layer(raw, tmp, PITCH * 2, FORMANT * 1.05, TEMPO, 'shimmer')
        hi = signal.sosfilt(signal.butter(2, 1200, 'high', fs=SR, output='sos'), np.pad(hi, (0, max(0, n - len(hi))))[:n])
        v = v + SHIMMER * hi / (np.abs(hi).max() + 1e-9) * np.abs(main).max()
    v = v + RASP_GAIN * rasp(main + 0.5 * double)
    v = v + ZOMBIE_GAIN * rasp(main + 0.5 * double, groans(n, tmp))
    # The throat rattle, then distortion (which also gives the gritty top the reference has)
    v = v * rattle(n)
    v = v / (np.abs(v).max() + 1e-9)
    v = np.tanh(DRIVE * v) / np.tanh(DRIVE)
    # Dark: weight low, the middle scooped, nothing above 6.5 kHz; a little lift where consonants are, so the words are clear
    v = signal.sosfilt(signal.butter(2, 45, 'high', fs=SR, output='sos'), v)
    v = shelf_low(v, 220, LOW_SHELF_DB)
    v = peak_eq(v, 1700, -4, 0.7)
    v = peak_eq(v, 2500, 3, 1.0)   # (the consonants: where the words are told apart)
    v = signal.sosfilt(signal.butter(4, LOWPASS, 'low', fs=SR, output='sos'), v)
    if VIBRATO_MS > 0:
        v = drift(v)
    v = stutter(lift_onset(tune_in(v), v), v, STUTTER.get(key, 0))
    if WIND > 0:
        v = v + wind(v, main)
    if PRE_SWELL > 0:
        v = pre_swell(v)
    v = np.pad(v, (0, int(max(1.2, ROOM_SECONDS * 0.8) * SR)))
    v = room(v)
    # trim the silence at both ends, short fades
    loud = np.where(np.abs(v) > 0.004 * np.abs(v).max())[0]
    v = v[max(0, loud[0] - int(0.01 * SR)):min(len(v), loud[-1] + int(0.2 * SR))]
    fade = int(0.25 * SR)
    v[-fade:] *= np.linspace(1, 0, fade)
    return v / np.abs(v).max() * 0.89


def save(folder, name, x, tmp):
    wav = os.path.join(tmp, name + '.wav')
    wavfile.write(wav, SR, (np.clip(x, -1, 1) * 32767).astype(np.int16))
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '6',
                    os.path.join(folder, name + '.ogg')], check=True)


def main():
    global NEW_TAKES
    args = sys.argv[1:]
    if '--new-takes' in args:
        NEW_TAKES = True
        args.remove('--new-takes')
    style = DEFAULT_STYLE
    if '--style' in args:
        i = args.index('--style')
        style = args[i + 1]
        del args[i:i + 2]
    if style not in STYLES:
        sys.exit('No style %s: %s' % (style, ', '.join(STYLES)))
    globals().update(STYLES[style])
    folders = args or [os.path.join(os.path.dirname(os.path.abspath(__file__)), 'assets', 'mz', 'sounds')]
    clips = []
    with tempfile.TemporaryDirectory() as tmp:
        for key, text in LINES.items():
            x = monster(text, tmp, key)
            clips.append(x)
            for folder in folders:
                os.makedirs(folder, exist_ok=True)
                save(folder, 'announcer_' + key, x, tmp)
            print('announcer_%s "%s": %.2f s' % (key, text, len(x) / SR))
    gap = np.zeros(int(0.8 * SR))
    preview = os.path.join(tempfile.gettempdir(), 'announcer_preview.wav')
    wavfile.write(preview, SR, (np.concatenate([np.concatenate([c, gap]) for c in clips]) * 32767).astype(np.int16))
    print('%d lines -> %s' % (len(LINES), ', '.join(folders)))
    print('preview:', preview)


if __name__ == '__main__':
    main()
