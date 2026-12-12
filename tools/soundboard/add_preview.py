"""Put a folder of AI takes on the soundboard as a preview pack, to compare models side by side.

    python tools/soundboard/add_preview.py <takes dir> <preview name> [--rebuild]

Takes are files named <sound>_<n>.wav/.mp3/.ogg; each <sound> becomes one event (preview.<sound>) with its takes as
variants, converted to mono .ogg in tools/soundboard/previews/<preview name>/. --rebuild remakes the soundboard page.
"""
import json
import os
import re
import shutil
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))


def add_preview(takes, name, rebuild=False):
    pack = os.path.join(HERE, 'previews', name)
    sounds_dir = os.path.join(pack, 'assets', 'mz', 'sounds', 'preview', name)
    if os.path.isdir(pack):
        shutil.rmtree(pack)
    os.makedirs(sounds_dir)
    events = {}
    for fn in sorted(os.listdir(takes), key=lambda f: (re.sub(r'_\d+\.\w+$', '', f), int(re.search(r'_(\d+)\.\w+$', f).group(1)) if re.search(r'_(\d+)\.\w+$', f) else 0)):
        m = re.match(r'(.+)_(\d+)\.(wav|mp3|ogg)$', fn)
        if not m:
            continue
        sound, n = m.group(1), m.group(2)
        out = os.path.join(sounds_dir, '%s_%s.ogg' % (sound, n))
        subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', os.path.join(takes, fn), '-ac', '1', '-ar', '48000',
                        '-c:a', 'libvorbis', '-q:a', '6', out], check=True)
        events.setdefault('preview.' + sound, {'sounds': []})['sounds'].append(
            {'name': 'mz:preview/%s/%s_%s' % (name, sound, n)})
    with open(os.path.join(pack, 'assets', 'mz', 'sounds.json'), 'w', encoding='utf-8') as f:
        json.dump(events, f, indent=1)
    print('%s: %d sounds, %d takes' % (name, len(events), sum(len(e['sounds']) for e in events.values())))
    if rebuild:
        subprocess.run([sys.executable, os.path.join(HERE, 'make_soundboard.py')], check=True)


if __name__ == '__main__':
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    if len(args) != 2:
        sys.exit(__doc__)
    add_preview(args[0], args[1], '--rebuild' in sys.argv)
