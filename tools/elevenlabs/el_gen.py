"""Make sound-effect takes with ElevenLabs (SFX v3) and put them on the soundboard as a preview pack.

    python tools/elevenlabs/el_gen.py [jobs.json] [--dry]

Jobs: el_jobs.json next to this script, a list of {name, seconds, takes, prompt[, influence]}. Takes already made are
skipped, so raise a job's "takes" and run again to get more of one sound.

The API key is read from ELEVENLABS_API_KEY, or else from G:/mz-audio-ai/elevenlabs_key.txt (never kept in
the repo). Costs 40 credits a second of sound (the free plan gives 10,000 a month); --dry prints the cost and stops.

Raw takes: G:/mz-audio-ai/takes-elevenlabs/<name>_<n>.mp3. Previews: tools/soundboard/previews/elevenlabs
(see add_preview.py), then the soundboard page is rebuilt.
"""
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
AI_DIR = r'G:\mz-audio-ai'  # all AI models and takes live on G:
TAKES = os.path.join(AI_DIR, 'takes-elevenlabs')
sys.path.insert(0, os.path.join(REPO, 'tools', 'soundboard'))
from add_preview import add_preview  # noqa: E402
API = 'https://api.elevenlabs.io/v1'
MODEL = 'eleven_text_to_sound_v3'


def api_key():
    key = os.environ.get('ELEVENLABS_API_KEY', '').strip()
    if not key:
        path = os.path.join(AI_DIR, 'elevenlabs_key.txt')
        if os.path.isfile(path):
            with open(path, encoding='utf-8-sig') as f:
                key = f.read().strip()
    if not key:
        sys.exit('No ElevenLabs key: set ELEVENLABS_API_KEY or put it in ' + os.path.join(AI_DIR, 'elevenlabs_key.txt'))
    return key


def credits_left(key):
    req = urllib.request.Request(API + '/user/subscription', headers={'xi-api-key': key})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            s = json.load(r)
        return s.get('character_limit', 0) - s.get('character_count', 0), s.get('tier')
    except Exception:
        return None, None  # a key without user_read permission can't see this


def generate(key, job, out):
    body = {'text': job['prompt'], 'model_id': MODEL, 'duration_seconds': max(0.5, float(job['seconds'])),
            'prompt_influence': float(job.get('influence', 0.5))}
    req = urllib.request.Request(API + '/sound-generation?output_format=mp3_44100_128', data=json.dumps(body).encode(),
                                 headers={'xi-api-key': key, 'Content-Type': 'application/json'}, method='POST')
    try:
        with urllib.request.urlopen(req, timeout=180) as r:
            data = r.read()
    except urllib.error.HTTPError as e:
        sys.exit('ElevenLabs refused %s: HTTP %d %s' % (os.path.basename(out), e.code, e.read().decode(errors='replace')[:500]))
    with open(out, 'wb') as f:
        f.write(data)



def main():
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    dry = '--dry' in sys.argv
    with open(args[0] if args else os.path.join(HERE, 'el_jobs.json'), encoding='utf-8') as f:
        jobs = json.load(f)
    os.makedirs(TAKES, exist_ok=True)
    todo = [(j, n) for j in jobs for n in range(j['takes'])
            if not os.path.isfile(os.path.join(TAKES, '%s_%d.mp3' % (j['name'], n)))]
    cost = sum(40 * max(0.5, float(j['seconds'])) for j, _ in todo)
    print('%d takes to make, about %d credits' % (len(todo), cost))
    if dry:
        return
    key = api_key() if todo else None
    if todo:
        left, tier = credits_left(key)
        if left is not None:
            print('credits left: %d (%s plan)' % (left, tier))
            if left < cost:
                sys.exit('Not enough credits for this run; lower some "takes" and run again.')
    for j, n in todo:
        out = os.path.join(TAKES, '%s_%d.mp3' % (j['name'], n))
        print('making', os.path.basename(out), flush=True)
        generate(key, j, out)

    add_preview(TAKES, 'elevenlabs', rebuild=True)


if __name__ == '__main__':
    main()
