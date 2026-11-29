"""A local soundboard of every custom sound the server plays: one HTML page, each sound event with a play button, its
variants, and a volume slider, plus a master volume, search and stop-all. It plays the real files in the server's packs.

    python tools/soundboard/make_soundboard.py [pack dir ...] [-o out.html]

Default packs: the TacticalMovementPlugin packs on the server (Z:/plugins/TacticalMovementPlugin/packs/*), which hold the
zombie sounds (mz:*, and the vanilla zombie sounds they replace) and the gun sounds (mzguns:*). Default output:
tools/soundboard/soundboard.html (not committed: it points at this machine's files). Run it again after changing a pack.
Preview packs in tools/soundboard/previews/<name>/ (same layout as a pack) are added too, as their own group.

Play toggles (click again to stop; each sound plays once, never stacked), and the sliders change a sound while it plays.
Sliders start at 100% (each file at its sounds.json volume); slider changes are remembered by the browser, and "Copy changed
volumes" puts them on the clipboard as JSON (event -> volume) to carry back into sounds.json.
"""
import json
import os
import sys
import urllib.parse

HERE = os.path.dirname(os.path.abspath(__file__))
DEFAULT_PACKS = [r'Z:\plugins\TacticalMovementPlugin\packs\zombie-sounds', r'Z:\plugins\TacticalMovementPlugin\packs\guns']


def file_url(path):
    path = os.path.abspath(path).replace('\\', '/')
    return 'file:///' + urllib.parse.quote(path, safe='/:')


def read_pack(pack):
    """Every sound event in the pack: (pack, namespace, event, [variants]); and the .ogg files nothing points at."""
    events, used = [], set()
    assets = os.path.join(pack, 'assets')
    if not os.path.isdir(assets):
        return events, []
    for ns in sorted(os.listdir(assets)):
        sj = os.path.join(assets, ns, 'sounds.json')
        if not os.path.isfile(sj):
            continue
        with open(sj, encoding='utf-8') as f:
            data = json.load(f)
        for event, spec in data.items():
            variants = []
            for s in spec.get('sounds', []):
                s = {'name': s} if isinstance(s, str) else dict(s)
                if s.get('type') == 'event':
                    variants.append({'label': '-> ' + s['name'], 'url': None, 'volume': s.get('volume', 1.0)})
                    continue
                name = s['name']
                sns, path = name.split(':', 1) if ':' in name else ('minecraft', name)
                f = os.path.join(assets, sns, 'sounds', *path.split('/')) + '.ogg'
                used.add(os.path.normcase(os.path.abspath(f)))
                variants.append({'label': os.path.basename(path), 'url': file_url(f) if os.path.isfile(f) else None,
                                 'volume': float(s.get('volume', 1.0)), 'pitch': float(s.get('pitch', 1.0)),
                                 'weight': int(s.get('weight', 1))})
            events.append({'pack': os.path.basename(os.path.normpath(pack)), 'ns': ns, 'event': event,
                           'replace': bool(spec.get('replace')), 'variants': variants})
    unused = []
    for root, _, files in os.walk(assets):
        for fn in files:
            if fn.endswith('.ogg'):
                f = os.path.join(root, fn)
                if os.path.normcase(os.path.abspath(f)) not in used:
                    unused.append({'label': os.path.relpath(f, assets).replace('\\', '/'), 'url': file_url(f), 'volume': 1.0,
                                   'pitch': 1.0, 'weight': 1})
    return events, unused


PAGE = r'''<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>MZ soundboard</title>
<style>
  :root { color-scheme: dark; --bg:#141017; --panel:#1f1924; --line:#33283c; --text:#ece6f0; --dim:#9a8fa5; --accent:#d23c3c; }
  * { box-sizing: border-box; }
  body { margin:0; font:14px/1.4 system-ui, sans-serif; background:var(--bg); color:var(--text); }
  header { position:sticky; top:0; z-index:2; background:#0f0c12ee; border-bottom:1px solid var(--line); padding:12px 20px;
           display:flex; gap:18px; align-items:center; flex-wrap:wrap; }
  h1 { font-size:17px; margin:0 8px 0 0; }
  label { color:var(--dim); display:flex; align-items:center; gap:8px; }
  input[type=search] { background:var(--panel); border:1px solid var(--line); color:var(--text); padding:6px 10px; border-radius:6px; width:220px; }
  input[type=range] { accent-color:var(--accent); width:140px; }
  button { background:var(--panel); color:var(--text); border:1px solid var(--line); border-radius:6px; padding:5px 10px; cursor:pointer; font:inherit; }
  button:hover { border-color:var(--accent); }
  button.play { background:var(--accent); border-color:var(--accent); color:#fff; min-width:64px; }
  button.playing { outline:2px solid #fff6; }
  main { padding:16px 20px 60px; }
  h2 { font-size:13px; letter-spacing:.08em; text-transform:uppercase; color:var(--dim); margin:26px 0 10px; }
  .grid { display:grid; grid-template-columns:repeat(auto-fill, minmax(330px, 1fr)); gap:10px; }
  .card { background:var(--panel); border:1px solid var(--line); border-radius:8px; padding:10px 12px; }
  .top { display:flex; align-items:center; gap:10px; }
  .name { font-weight:600; flex:1; overflow-wrap:anywhere; }
  .tag { font-size:11px; color:var(--dim); border:1px solid var(--line); border-radius:4px; padding:0 5px; }
  .vol { display:flex; align-items:center; gap:8px; margin-top:8px; color:var(--dim); font-size:12px; }
  .vol output { width:38px; text-align:right; font-variant-numeric:tabular-nums; }
  .vol.changed output { color:#ffb347; }
  .vars { margin-top:8px; display:flex; flex-wrap:wrap; gap:5px; }
  .vars button { font-size:12px; padding:2px 7px; }
  .missing { color:#e06060; font-size:12px; }
  .hidden { display:none; }
  #count { color:var(--dim); }
</style>
</head>
<body>
<header>
  <h1>MZ soundboard</h1>
  <input type="search" id="q" placeholder="Search sounds..." autofocus>
  <label>Master <input type="range" id="master" min="0" max="100" value="80"><output id="masterOut">80%</output></label>
  <button id="stop">Stop all</button>
  <button id="copy">Copy changed volumes</button>
  <button id="reset">Reset volumes</button>
  <span id="count"></span>
</header>
<main id="main"></main>
<script>
const DATA = __DATA__;
const main = document.getElementById('main');
const masterEl = document.getElementById('master');
const saved = JSON.parse(localStorage.getItem('mzsb-volumes') || '{}');
masterEl.value = localStorage.getItem('mzsb-master') || 80;
// What plays now, per sound event: one at a time each (clicking again stops it; another variant takes its place)
const playing = new Map();   // event key -> {audio, e, v, btn}
let cards = [];

function masterVol() { return masterEl.value / 100; }
function key(e) { return e.ns + ':' + e.event; }
function volumeOf(e, v) { return Math.max(0, Math.min(1, cardVol(e) * (v.volume || 1) * masterVol())); }

function stop(k) {
  const p = playing.get(k);
  if (!p) return;
  p.audio.pause();
  playing.delete(k);
  setButton(p.btn, false);
}

function setButton(btn, on) {
  if (!btn) return;
  btn.classList.toggle('playing', on);
  if (btn.classList.contains('play')) btn.innerHTML = on ? '&#9632; Stop' : '&#9654; Play';
}

// Play this variant of the sound, or stop it if it is what's playing now
function toggle(e, v, btn) {
  if (!v || !v.url) return;
  const k = key(e), cur = playing.get(k);
  if (cur && cur.btn === btn && !cur.audio.paused) { stop(k); return; }
  stop(k);
  const a = new Audio(v.url);
  a.preservesPitch = false;
  a.playbackRate = v.pitch || 1;
  a.volume = volumeOf(e, v);
  const p = {audio: a, e, v, btn};
  playing.set(k, p);
  setButton(btn, true);
  a.addEventListener('ended', () => { if (playing.get(k) === p) { playing.delete(k); setButton(btn, false); } });
  a.play().catch(err => { if (playing.get(k) === p) { playing.delete(k); setButton(btn, false); } console.warn(v.url, err); });
}

// The sliders moved: what's playing follows straight away
function refreshVolumes() { for (const p of playing.values()) p.audio.volume = volumeOf(p.e, p.v); }

function pick(e) {
  const vs = e.variants.filter(v => v.url);
  let total = vs.reduce((s, v) => s + (v.weight || 1), 0), r = Math.random() * total;
  for (const v of vs) { r -= (v.weight || 1); if (r <= 0) return v; }
  return vs[0];
}

function cardVol(e) { const k = key(e); return k in saved ? saved[k] : e.base; }

function render() {
  const groups = {};
  for (const e of DATA.events) {
    // sounds.json volumes are per variant (played as they are); the slider scales them all (100% = as in the pack)
    e.base = 1;
    const g = e.pack + ' / ' + e.ns + (e.ns === 'minecraft' ? ' (vanilla sounds replaced)' : '');
    (groups[g] = groups[g] || []).push(e);
  }
  if (DATA.unused.length) groups['Files no event plays'] = DATA.unused.map(v => ({pack:'', ns:'file', event:v.label, variants:[v], base:1}));
  for (const [g, list] of Object.entries(groups)) {
    const h = document.createElement('h2'); h.textContent = g + ' (' + list.length + ')'; main.appendChild(h);
    const grid = document.createElement('div'); grid.className = 'grid'; main.appendChild(grid);
    list.sort((a, b) => a.event.localeCompare(b.event));
    for (const e of list) {
      const c = document.createElement('div'); c.className = 'card';
      c.dataset.search = (e.ns + ':' + e.event + ' ' + e.variants.map(v => v.label).join(' ')).toLowerCase();
      const ok = e.variants.some(v => v.url);
      c.innerHTML = '<div class="top"><button class="play">&#9654; Play</button><span class="name"></span>' +
        (e.variants.length > 1 ? '<span class="tag">' + e.variants.length + ' variants</span>' : '') +
        (e.replace ? '<span class="tag">replaces vanilla</span>' : '') + '</div>' +
        '<div class="vol">Volume <input type="range" min="0" max="100"><output></output></div>' +
        '<div class="vars"></div>';
      c.querySelector('.name').textContent = e.ns === 'file' ? e.event : e.ns + ':' + e.event;
      const btn = c.querySelector('.play');
      if (!ok) { btn.disabled = true; btn.textContent = 'silent'; }
      btn.onclick = () => {
        const cur = playing.get(key(e));
        if (cur && cur.btn === btn) { stop(key(e)); return; }
        toggle(e, pick(e), btn);
      };
      const range = c.querySelector('input'), out = c.querySelector('output'), vol = c.querySelector('.vol');
      const show = () => { const v = cardVol(e); range.value = Math.round(v * 100); out.textContent = Math.round(v * 100) + '%';
                           vol.classList.toggle('changed', key(e) in saved); };
      range.oninput = () => { saved[key(e)] = range.value / 100; localStorage.setItem('mzsb-volumes', JSON.stringify(saved)); show();
                              refreshVolumes(); };
      show();
      const vars = c.querySelector('.vars');
      if (e.variants.length > 1) for (const v of e.variants) {
        const b = document.createElement('button'); b.textContent = v.label; b.title = 'volume ' + v.volume + (v.pitch !== 1 ? ', pitch ' + v.pitch : '');
        if (!v.url) { b.disabled = true; b.title = 'not in the pack (a vanilla sound or another event)'; }
        b.onclick = () => toggle(e, v, b); vars.appendChild(b);
      }
      if (!ok) vars.innerHTML = '<span class="missing">No sound file (silences the vanilla sound, or uses vanilla sounds)</span>';
      grid.appendChild(c); cards.push(c);
    }
  }
  filter();
}

function filter() {
  const q = document.getElementById('q').value.trim().toLowerCase();
  let n = 0;
  for (const c of cards) { const show = !q || c.dataset.search.includes(q); c.classList.toggle('hidden', !show); if (show) n++; }
  document.querySelectorAll('h2').forEach(h => {
    const grid = h.nextElementSibling;
    const any = [...grid.children].some(c => !c.classList.contains('hidden'));
    h.classList.toggle('hidden', !any); grid.classList.toggle('hidden', !any);
  });
  document.getElementById('count').textContent = n + ' sounds';
}

document.getElementById('q').oninput = filter;
masterEl.oninput = () => { document.getElementById('masterOut').textContent = masterEl.value + '%'; localStorage.setItem('mzsb-master', masterEl.value);
  refreshVolumes(); };
document.getElementById('masterOut').textContent = masterEl.value + '%';
document.getElementById('stop').onclick = () => { for (const k of [...playing.keys()]) stop(k); };
document.getElementById('copy').onclick = () => {
  const text = JSON.stringify(saved, null, 2);
  navigator.clipboard.writeText(text).then(() => alert('Copied ' + Object.keys(saved).length + ' changed volume(s):\n' + text),
    () => prompt('Copy these volumes:', text));
};
document.getElementById('reset').onclick = () => { if (!confirm('Put every slider back to the pack volume?')) return;
  for (const k of [...playing.keys()]) stop(k);
  for (const k of Object.keys(saved)) delete saved[k]; localStorage.removeItem('mzsb-volumes'); main.innerHTML = ''; cards = []; render(); };
render();
</script>
</body>
</html>
'''


def main():
    args = sys.argv[1:]
    out = os.path.join(HERE, 'soundboard.html')
    if '-o' in args:
        i = args.index('-o')
        out = args[i + 1]
        del args[i:i + 2]
    # plus any preview packs (tools/soundboard/previews/<name>: sounds tried out before they go in a pack)
    previews = os.path.join(HERE, 'previews')
    extra = [os.path.join(previews, d) for d in sorted(os.listdir(previews))] if os.path.isdir(previews) else []
    packs = (args or DEFAULT_PACKS) + extra
    events, unused = [], []
    for p in packs:
        e, u = read_pack(p)
        events += e
        unused += u
    data = json.dumps({'events': events, 'unused': unused}).replace('</', '<\\/')
    with open(out, 'w', encoding='utf-8', newline='\n') as f:
        f.write(PAGE.replace('__DATA__', data))
    files = sum(1 for e in events for v in e['variants'] if v.get('url'))
    print('%d events (%d files), %d files no event plays -> %s' % (len(events), files, len(unused), out))


if __name__ == '__main__':
    main()
