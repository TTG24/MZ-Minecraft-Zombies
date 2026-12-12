"""A local soundboard of every custom sound the server plays: one HTML page, each sound event with a play button, its
variants, and a volume slider, plus a master volume, search and stop-all. It plays the real files in the server's packs.

    python tools/soundboard/make_soundboard.py [pack dir ...] [-o out.html]

Default packs: the MZMovementPlugin packs on the server (Z:/plugins/MZMovementPlugin/packs/*), which hold the
zombie sounds (mz:*, and the vanilla zombie sounds they replace) and the gun sounds (mzguns:*). Default output:
tools/soundboard/soundboard.html (not committed: it points at this machine's files). Run it again after changing a pack.
Preview packs in tools/soundboard/previews/<name>/ (same layout as a pack) are added too, as their own group.

The page has a sidebar of sections (what the sound is: zombies, player, weapons, power-ups, gun shots, gun handling by gun,
each preview pack, ...) to jump to, collapsible sections, search (all words must match; "/" to search, Esc to stop).
A loop the plugin plays as 0.5 s pieces is one card that plays the whole loop. Play toggles (click again to stop; each sound
plays once, never stacked), and the sliders change a sound while it plays.
Sliders start at 100% (each file at its sounds.json volume); slider changes are remembered by the browser, and "Copy changed
volumes" puts them on the clipboard as JSON (event -> volume) to carry back into sounds.json.
"""
import json
import os
import re
import sys
import urllib.parse

HERE = os.path.dirname(os.path.abspath(__file__))
DEFAULT_PACKS = [r'Z:\plugins\MZMovementPlugin\packs\zombie-sounds', r'Z:\plugins\MZMovementPlugin\packs\guns']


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


LIVE_PACKS = ('zombie-sounds', 'guns')

# Where each sound goes: (nav group, section, sub-heading or None), by its namespace and name. Sections show in this order.
SECTIONS = [
    ('On the server', 'Zombies & enemies'), ('On the server', 'Player'), ('On the server', 'Weapons'),
    ('On the server', 'Power-ups'), ('On the server', 'Announcer'), ('On the server', 'Machines & buying'),
    ('On the server', 'Rounds & game'), ('On the server', 'Bus'), ('On the server', 'Vanilla sounds replaced'),
    ('On the server', 'Other'),
    ('Guns pack', 'Gun shots'), ('Guns pack', 'Gun handling'), ('Guns pack', 'Throwables'), ('Guns pack', 'Wonder weapons'),
    ('Guns pack', 'Perks'), ('Guns pack', 'Other gun sounds'),
]
POWERUPS = ('max_ammo', 'insta_kill', 'double_points', 'nuke', 'carpenter', 'fire_sale')
PLAYER = ('player', 'crouch', 'stand', 'go', 'dive', 'sprinting', 'hurt', 'heartbeat', 'lowhealth', 'recovery', 'last',
          'laststand', 'downed', 'dead', 'get')
LOOP_PIECE = re.compile(r'^(.*)_(in|seg_(\d+)|out_(\d+))$')


def pretty(s):
    s = s.replace('_', ' ').replace('.', ' ').strip()
    return s[:1].upper() + s[1:] if s else s


def place(e):
    """Sorts a sound event into its section: sets e['group'], e['section'], e['sub'] and e['short'] (the name shown)."""
    pack, ns, ev = e['pack'], e['ns'], e['event']
    seg = re.split(r'[._]', ev)[0]
    sub, short = None, ev
    if pack not in LIVE_PACKS:
        group, section = 'Being tried out', pretty(pack)
        short = ev.split('.', 1)[1] if ev.startswith('preview.') else ev
    elif ns == 'minecraft':
        group, section = 'On the server', 'Vanilla sounds replaced'
    elif ns == 'mzguns':
        group = 'Guns pack'
        if seg == 'gun':
            section, short = 'Gun shots', ev[4:]
        elif seg == 'handling':
            parts = ev.split('.')
            section = 'Gun handling'
            if len(parts) >= 3:
                sub, short = pretty(parts[1]), '.'.join(parts[2:])
            else:
                sub, short = 'Shared', '.'.join(parts[1:])
        elif seg in ('grenade', 'molotov', 'monkey'):
            section = 'Throwables'
        elif seg in ('raygun', 'wunderwaffe'):
            section = 'Wonder weapons'
        elif seg == 'perk':
            section = 'Perks'
        else:
            section = 'Other gun sounds'
    else:
        group = 'On the server'
        if seg in ('zombie', 'denizen', 'giant', 'screamer', 'soldier'):
            section, sub = 'Zombies & enemies', pretty(seg)
            short = ev[len(seg) + 1:] or ev
        elif seg in PLAYER:
            section = 'Player'
            if seg == 'player':
                parts = ev.split('_')
                sub, short = 'Footsteps: ' + parts[1], ' '.join(parts[2:]) or 'stone (default)'
            elif seg in ('dive', 'crouch', 'stand', 'go', 'sprinting'):
                sub = 'Movement'
            else:
                sub = 'Health & downed'
        elif seg in ('knife', 'bowie', 'gun', 'zap'):
            section = 'Weapons'
        elif seg in ('powerup', 'nuke'):
            section = 'Power-ups'
            name = next((p for p in POWERUPS if p in ev), 'other')
            sub = pretty(name)
            short = ev.replace('powerup_', '').replace(name, '').replace('__', '_').strip('_') or ev
        elif seg == 'announcer':
            section, short = 'Announcer', ev[len('announcer_'):]
        elif seg in ('mysterybox', 'purchase', 'power', 'pap', 'repair'):
            section = 'Machines & buying'
        elif seg in ('round', 'game', 'ambient', 'extract'):
            section = 'Rounds & game'
        elif seg == 'bus':
            section, short = 'Bus', ev[4:]
        else:
            section = 'Other'
    e['group'], e['section'], e['sub'], e['short'] = group, section, sub, pretty(short) if short else pretty(ev)


def merge_loops(events):
    """A loop the plugin plays as 0.5 s pieces (name_in, name_seg_N, name_out_N): one card per loop, its pieces as takes."""
    by_base, out = {}, []
    for e in events:
        m = LOOP_PIECE.match(e['event'])
        if m and any(x['event'] == m.group(1) + '_seg_0' and x['pack'] == e['pack'] for x in events):
            by_base.setdefault((e['pack'], e['ns'], m.group(1)), []).append((m, e))
        else:
            out.append(e)

    def order(item):
        m = item[0]
        if m.group(2) == 'in':
            return (0, 0)
        if m.group(3) is not None:
            return (1, int(m.group(3)))
        return (2, int(m.group(4)))

    for (pack, ns, base), pieces in by_base.items():
        pieces.sort(key=order)
        variants = []
        for m, e in pieces:
            for v in e['variants']:
                v = dict(v)
                v['label'] = m.group(2).replace('seg_', 'piece ').replace('out_', 'end ')
                variants.append(v)
        segs = [m for m, _ in pieces if m.group(3) is not None]
        last_out = 'out_' + segs[-1].group(3) if segs else None
        # played as a loop: the start, every piece, then the end after the last piece
        sequence = [i for i, (m, _) in enumerate(pieces) if m.group(2) == 'in' or m.group(3) is not None or m.group(2) == last_out]
        out.append({'pack': pack, 'ns': ns, 'event': base + '_*', 'replace': False, 'variants': variants, 'loop': sequence})
    return out


PAGE = r'''<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>MZ soundboard</title>
<style>
  :root { color-scheme: dark; --bg:#121015; --side:#17141b; --panel:#1d1922; --panel2:#24202a; --line:#2e2836; --text:#ece6f0;
          --dim:#8f8599; --faint:#5d5566; --accent:#d23c3c; --accent2:#ff6b5b; --warn:#ffb347; }
  * { box-sizing: border-box; }
  html { scroll-behavior: smooth; }
  body { margin:0; font:14px/1.4 system-ui, "Segoe UI", sans-serif; background:var(--bg); color:var(--text); }
  button { font:inherit; color:inherit; cursor:pointer; }
  /* top bar */
  header { position:fixed; top:0; left:0; right:0; height:56px; z-index:5; display:flex; align-items:center; gap:14px;
           padding:0 18px; background:#0e0c11f2; border-bottom:1px solid var(--line); backdrop-filter: blur(6px); }
  h1 { font-size:16px; margin:0; width:226px; flex:none; letter-spacing:.02em; }
  h1 span { color:var(--accent2); }
  .search { position:relative; flex:1; max-width:440px; }
  .search input { width:100%; background:var(--panel); border:1px solid var(--line); color:var(--text); padding:8px 12px 8px 32px;
                  border-radius:8px; font:inherit; }
  .search input:focus { outline:none; border-color:var(--accent); }
  .search svg { position:absolute; left:10px; top:50%; transform:translateY(-50%); opacity:.5; }
  .tools { display:flex; align-items:center; gap:10px; margin-left:auto; }
  .master { display:flex; align-items:center; gap:8px; color:var(--dim); font-size:13px; }
  .master output { width:36px; font-variant-numeric:tabular-nums; color:var(--text); }
  input[type=range] { accent-color:var(--accent); }
  .btn { background:var(--panel); border:1px solid var(--line); border-radius:8px; padding:6px 11px; font-size:13px; }
  .btn:hover { border-color:var(--accent); }
  .menu { position:relative; }
  .menu-list { position:absolute; right:0; top:38px; background:var(--panel2); border:1px solid var(--line); border-radius:8px;
               padding:4px; display:none; min-width:200px; box-shadow:0 8px 24px #0008; }
  .menu.open .menu-list { display:block; }
  .menu-list button { display:block; width:100%; text-align:left; background:none; border:0; padding:7px 10px; border-radius:6px; font-size:13px; }
  .menu-list button:hover { background:var(--panel); }
  /* sidebar */
  nav { position:fixed; top:56px; bottom:0; left:0; width:260px; overflow-y:auto; background:var(--side);
        border-right:1px solid var(--line); padding:12px 10px 40px; }
  nav .grp { font-size:11px; text-transform:uppercase; letter-spacing:.1em; color:var(--faint); margin:16px 10px 6px; }
  nav .grp:first-child { margin-top:4px; }
  nav a { display:flex; align-items:center; gap:8px; padding:6px 10px; border-radius:7px; color:var(--dim); text-decoration:none;
          font-size:13.5px; }
  nav a:hover { background:var(--panel); color:var(--text); }
  nav a.on { background:var(--panel2); color:var(--text); box-shadow: inset 3px 0 0 var(--accent); }
  nav a .n { margin-left:auto; font-size:11.5px; color:var(--faint); font-variant-numeric:tabular-nums; }
  nav a.empty { display:none; }
  /* content */
  main { margin-left:260px; padding:72px 28px 120px; max-width:1500px; }
  section { margin-bottom:26px; scroll-margin-top:68px; }
  section.empty { display:none; }
  .sec-head { display:flex; align-items:center; gap:10px; position:sticky; top:56px; z-index:2; background:var(--bg);
              padding:10px 0 8px; border-bottom:1px solid var(--line); margin-bottom:12px; cursor:pointer; user-select:none; }
  .sec-head h2 { font-size:17px; margin:0; font-weight:650; }
  .sec-head .n { color:var(--faint); font-size:13px; }
  .sec-head .chev { margin-left:auto; color:var(--faint); transition:transform .15s; }
  section.closed .chev { transform:rotate(-90deg); }
  section.closed .body { display:none; }
  .sub { font-size:12px; color:var(--dim); text-transform:uppercase; letter-spacing:.08em; margin:16px 0 8px; }
  .subwrap:first-child .sub { margin-top:0; }
  .subwrap + .subwrap { margin-top:22px; }
  .subwrap .sub { margin-top:0; }
  .grid { display:grid; grid-template-columns:repeat(auto-fill, minmax(270px, 1fr)); gap:8px; }
  .card { background:var(--panel); border:1px solid var(--line); border-radius:10px; padding:9px 10px 8px; transition:border-color .1s; }
  .card:hover { border-color:#463b52; }
  .card.live { border-color:var(--accent); }
  .row { display:flex; align-items:center; gap:9px; }
  .play { width:30px; height:30px; flex:none; border-radius:50%; border:0; background:var(--accent); color:#fff; display:grid;
          place-items:center; font-size:12px; }
  .play:hover { background:var(--accent2); }
  .play:disabled { background:var(--panel2); color:var(--faint); cursor:default; }
  .name { font-weight:600; flex:1; min-width:0; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .tag { font-size:10.5px; color:var(--dim); background:var(--panel2); border-radius:4px; padding:1px 6px; white-space:nowrap; }
  .tag.loop { color:#9fd6ff; }
  .tag.rep { color:var(--warn); }
  .takes { display:flex; flex-wrap:wrap; gap:4px; margin-top:7px; }
  .take { min-width:24px; height:22px; padding:0 6px; border-radius:6px; border:1px solid var(--line); background:var(--panel2);
          font-size:11.5px; color:var(--dim); }
  .take:hover { color:var(--text); border-color:#4a3f57; }
  .take.playing, .play.playing { box-shadow:0 0 0 2px #fff5; }
  .take.playing { background:var(--accent); color:#fff; border-color:var(--accent); }
  .take:disabled { opacity:.35; cursor:default; }
  .vol { display:flex; align-items:center; gap:8px; margin-top:7px; color:var(--faint); font-size:11.5px; }
  .vol input { flex:1; height:4px; }
  .vol output { width:34px; text-align:right; font-variant-numeric:tabular-nums; }
  .vol.changed output { color:var(--warn); }
  .missing { color:#c46a6a; font-size:12px; margin-top:6px; }
  .hidden { display:none !important; }
  #empty { color:var(--dim); padding:40px 0; text-align:center; }
  @media (max-width: 900px) { nav { display:none; } main { margin-left:0; } h1 { width:auto; } }
</style>
</head>
<body>
<header>
  <h1>MZ <span>soundboard</span></h1>
  <div class="search">
    <svg width="14" height="14" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="2"><circle cx="7" cy="7" r="5"/><path d="M11 11l4 4"/></svg>
    <input type="search" id="q" placeholder="Search sounds  (press / )" autocomplete="off">
  </div>
  <span id="count" style="color:var(--dim);font-size:13px"></span>
  <div class="tools">
    <label class="master">Master <input type="range" id="master" min="0" max="100" value="80"><output id="masterOut">80%</output></label>
    <button class="btn" id="stop" title="Stop everything (Esc)">&#9632; Stop all</button>
    <div class="menu" id="menu"><button class="btn" id="menuBtn">&#8943;</button>
      <div class="menu-list">
        <button id="expand">Open all sections</button>
        <button id="collapse">Close all sections</button>
        <button id="copy">Copy changed volumes</button>
        <button id="reset">Reset all volumes</button>
      </div>
    </div>
  </div>
</header>
<nav id="nav"></nav>
<main id="main"></main>
<script>
const DATA = __DATA__;
const ORDER = __ORDER__;
const main = document.getElementById('main'), nav = document.getElementById('nav'), masterEl = document.getElementById('master');
const saved = JSON.parse(localStorage.getItem('mzsb-volumes') || '{}');
const closed = new Set(JSON.parse(localStorage.getItem('mzsb-closed') || '[]'));
masterEl.value = localStorage.getItem('mzsb-master') || 80;
const playing = new Map();   // card key -> {audio, e, btn, seq}
let cards = [], sections = [];

const masterVol = () => masterEl.value / 100;
const key = e => e.ns + ':' + e.event;
const cardVol = e => key(e) in saved ? saved[key(e)] : 1;
const volumeOf = (e, v) => Math.max(0, Math.min(1, cardVol(e) * (v.volume || 1) * masterVol()));
const slug = s => s.toLowerCase().replace(/[^a-z0-9]+/g, '-');

function setOn(btn, on) {
  if (!btn) return;
  btn.classList.toggle('playing', on);
  if (btn.classList.contains('play')) btn.innerHTML = on ? '&#9632;' : '&#9654;';
  const card = btn.closest('.card'); if (card) card.classList.toggle('live', on || !!card.querySelector('.playing'));
}

function stop(k) {
  const p = playing.get(k); if (!p) return;
  p.audio.pause(); playing.delete(k); setOn(p.btn, false);
}

function stopAll() { for (const k of [...playing.keys()]) stop(k); }

// Plays one take, or (a loop) its pieces one after another; clicking what plays stops it
function start(e, list, btn) {
  const k = key(e), cur = playing.get(k);
  if (cur && cur.btn === btn) { stop(k); return; }
  stop(k);
  const p = {e, btn, seq: list.slice()};
  playing.set(k, p); setOn(btn, true);
  const next = () => {
    if (playing.get(k) !== p) return;
    const v = p.seq.shift();
    if (!v) { playing.delete(k); setOn(btn, false); return; }
    const a = new Audio(v.url); p.audio = a; p.v = v;
    a.preservesPitch = false; a.playbackRate = v.pitch || 1; a.volume = volumeOf(e, v);
    a.addEventListener('ended', next);
    a.play().catch(err => { console.warn(v.url, err); next(); });
  };
  next();
}

function refreshVolumes() { for (const p of playing.values()) if (p.audio) p.audio.volume = volumeOf(p.e, p.v); }

function pick(e) {
  const vs = e.variants.filter(v => v.url);
  let r = Math.random() * vs.reduce((s, v) => s + (v.weight || 1), 0);
  for (const v of vs) { r -= (v.weight || 1); if (r <= 0) return v; }
  return vs[0];
}

function el(tag, cls, text) { const x = document.createElement(tag); if (cls) x.className = cls; if (text != null) x.textContent = text; return x; }

function makeCard(e) {
  const c = el('div', 'card');
  c.dataset.search = (e.ns + ':' + e.event + ' ' + e.short + ' ' + (e.sub || '') + ' ' + e.section + ' ' +
                      e.variants.map(v => v.label).join(' ')).toLowerCase();
  const row = el('div', 'row'), play = el('button', 'play'), name = el('span', 'name', e.short);
  play.innerHTML = '&#9654;'; name.title = e.ns + ':' + e.event;
  row.append(play, name);
  const ok = e.variants.some(v => v.url);
  if (e.loop) row.append(el('span', 'tag loop', 'loop'));
  else if (e.variants.length > 1) row.append(el('span', 'tag', e.variants.length + ' takes'));
  if (e.replace) row.append(el('span', 'tag rep', 'replaces vanilla'));
  c.append(row);
  if (!ok) { play.disabled = true; c.append(el('div', 'missing', 'No sound file of its own (silences vanilla, or plays vanilla sounds)')); }
  play.title = e.loop ? 'Play the loop: start, every piece, end' : 'Play a random take';
  play.onclick = () => e.loop ? start(e, e.loop.map(i => e.variants[i]).filter(v => v && v.url), play) : start(e, [pick(e)], play);
  if (e.variants.length > 1) {
    const takes = el('div', 'takes');
    e.variants.forEach((v, i) => {
      const b = el('button', 'take', e.loop ? v.label : String(i + 1));
      b.title = v.label + '  (volume ' + v.volume + (v.pitch !== 1 ? ', pitch ' + v.pitch : '') + ')';
      if (!v.url) { b.disabled = true; b.title = 'not in the pack (a vanilla sound or another event)'; }
      b.onclick = () => start(e, [v], b);
      takes.append(b);
    });
    c.append(takes);
  }
  const vol = el('div', 'vol'), range = el('input'), out = el('output');
  range.type = 'range'; range.min = 0; range.max = 100;
  vol.append(document.createTextNode('vol'), range, out);
  const show = () => { const v = cardVol(e); range.value = Math.round(v * 100); out.textContent = Math.round(v * 100) + '%';
                       vol.classList.toggle('changed', key(e) in saved); };
  range.oninput = () => { saved[key(e)] = range.value / 100; localStorage.setItem('mzsb-volumes', JSON.stringify(saved)); show(); refreshVolumes(); };
  show(); c.append(vol);
  return c;
}

function render() {
  main.innerHTML = ''; nav.innerHTML = ''; cards = []; sections = [];
  const bySection = new Map();
  for (const e of DATA.events) {
    const id = e.group + '|' + e.section;
    if (!bySection.has(id)) bySection.set(id, {group: e.group, title: e.section, events: []});
    bySection.get(id).events.push(e);
  }
  if (DATA.unused.length) bySection.set('Not used|Files no event plays', {group: 'Not used', title: 'Files no event plays',
    events: DATA.unused.map(v => ({pack: '', ns: 'file', event: v.label, short: v.label.split('/').pop(), section: 'Files no event plays',
                                   variants: [v]}))});
  const rank = id => { const i = ORDER.indexOf(id); return i < 0 ? 1000 : i; };
  const groupRank = g => ['On the server', 'Guns pack', 'Being tried out', 'Not used'].indexOf(g);
  const list = [...bySection.entries()].sort((a, b) => groupRank(a[1].group) - groupRank(b[1].group) || rank(a[0]) - rank(b[0]) ||
                                                       a[1].title.localeCompare(b[1].title));
  let lastGroup = null;
  for (const [id, s] of list) {
    if (s.group !== lastGroup) { nav.append(el('div', 'grp', s.group)); lastGroup = s.group; }
    const sid = slug(s.group + '-' + s.title);
    const link = el('a'); link.href = '#' + sid; link.append(el('span', null, s.title)); const ln = el('span', 'n'); link.append(ln);
    link.onclick = () => { sec.classList.remove('closed'); closed.delete(sid); saveClosed(); };
    nav.append(link);
    const sec = el('section'); sec.id = sid; if (closed.has(sid)) sec.classList.add('closed');
    const head = el('div', 'sec-head'), hn = el('span', 'n'), chev = el('span', 'chev', '▾');
    head.append(el('h2', null, s.title), hn, chev);
    head.onclick = () => { sec.classList.toggle('closed'); sec.classList.contains('closed') ? closed.add(sid) : closed.delete(sid); saveClosed(); };
    const body = el('div', 'body');
    // sub-headings (by power-up, by gun, ...) when the section has them
    const subs = new Map();
    for (const e of s.events) { const k = e.sub || ''; if (!subs.has(k)) subs.set(k, []); subs.get(k).push(e); }
    const subKeys = [...subs.keys()].sort((a, b) => (a === '') - (b === '') || a.localeCompare(b));
    for (const k of subKeys) {
      const wrap = el('div', 'subwrap');
      if (k && subs.size > 1) wrap.append(el('div', 'sub', k));
      const grid = el('div', 'grid');
      subs.get(k).sort((a, b) => a.short.localeCompare(b.short, undefined, {numeric: true}));
      for (const e of subs.get(k)) { const c = makeCard(e); grid.append(c); cards.push(c); }
      wrap.append(grid); body.append(wrap);
    }
    sec.append(head, body); main.append(sec);
    sections.push({sec, link, ln, hn});
  }
  const none = el('div', 'hidden', 'No sounds match.'); none.id = 'empty'; main.append(none);
  filter(); spy();
}

function saveClosed() { localStorage.setItem('mzsb-closed', JSON.stringify([...closed])); }

function filter() {
  const q = document.getElementById('q').value.trim().toLowerCase();
  const words = q.split(/\s+/).filter(Boolean);
  let total = 0;
  for (const c of cards) c.classList.toggle('hidden', !words.every(w => c.dataset.search.includes(w)));
  for (const s of sections) {
    for (const w of s.sec.querySelectorAll('.subwrap')) w.classList.toggle('hidden', !w.querySelector('.card:not(.hidden)'));
    const n = s.sec.querySelectorAll('.card:not(.hidden)').length; total += n;
    s.ln.textContent = n; s.hn.textContent = n + (n === 1 ? ' sound' : ' sounds');
    s.sec.classList.toggle('empty', n === 0); s.link.classList.toggle('empty', n === 0);
    if (q && n) s.sec.classList.remove('closed');     // searching opens what it finds
    else if (!q) s.sec.classList.toggle('closed', closed.has(s.sec.id));
  }
  document.getElementById('count').textContent = total + ' sounds';
  document.getElementById('empty').classList.toggle('hidden', total > 0);
}

// The section in view is lit up in the sidebar
function spy() {
  let current = null;
  for (const s of sections) if (!s.sec.classList.contains('empty') && s.sec.getBoundingClientRect().top < 140) current = s;
  if (!current) current = sections.find(s => !s.sec.classList.contains('empty'));
  for (const s of sections) s.link.classList.toggle('on', s === current);
  if (current) { const r = current.link.getBoundingClientRect(), n = nav.getBoundingClientRect();
                 if (r.top < n.top + 40 || r.bottom > n.bottom - 20) current.link.scrollIntoView({block: 'nearest'}); }
}
let spyQueued = false;
addEventListener('scroll', () => { if (!spyQueued) { spyQueued = true; requestAnimationFrame(() => { spyQueued = false; spy(); }); } });

document.getElementById('q').oninput = filter;
masterEl.oninput = () => { document.getElementById('masterOut').textContent = masterEl.value + '%'; localStorage.setItem('mzsb-master', masterEl.value); refreshVolumes(); };
document.getElementById('masterOut').textContent = masterEl.value + '%';
document.getElementById('stop').onclick = stopAll;
const menu = document.getElementById('menu');
document.getElementById('menuBtn').onclick = ev => { ev.stopPropagation(); menu.classList.toggle('open'); };
addEventListener('click', () => menu.classList.remove('open'));
document.getElementById('expand').onclick = () => { closed.clear(); saveClosed(); filter(); };
document.getElementById('collapse').onclick = () => { for (const s of sections) closed.add(s.sec.id); saveClosed(); filter(); spy(); };
document.getElementById('copy').onclick = () => {
  const text = JSON.stringify(saved, null, 2);
  navigator.clipboard.writeText(text).then(() => alert('Copied ' + Object.keys(saved).length + ' changed volume(s):\n' + text),
    () => prompt('Copy these volumes:', text));
};
document.getElementById('reset').onclick = () => { if (!confirm('Put every slider back to the pack volume?')) return;
  stopAll(); for (const k of Object.keys(saved)) delete saved[k]; localStorage.removeItem('mzsb-volumes'); render(); };
addEventListener('keydown', ev => {
  const q = document.getElementById('q');
  if (ev.key === '/' && document.activeElement !== q) { ev.preventDefault(); q.focus(); q.select(); }
  else if (ev.key === 'Escape') { stopAll(); if (document.activeElement === q && q.value) { q.value = ''; filter(); } }
});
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
        events += merge_loops(e)
        unused += u
    for e in events:
        place(e)
    order = [g + '|' + s for g, s in SECTIONS]
    data = json.dumps({'events': events, 'unused': unused}).replace('</', '<\\/')
    with open(out, 'w', encoding='utf-8', newline='\n') as f:
        f.write(PAGE.replace('__DATA__', data).replace('__ORDER__', json.dumps(order)))
    files = sum(1 for e in events for v in e['variants'] if v.get('url'))
    sections = len({(e['group'], e['section']) for e in events})
    print('%d cards in %d sections (%d files), %d files no event plays -> %s' % (len(events), sections, files, len(unused), out))


if __name__ == '__main__':
    main()
