"""Writes texture_jobs.json: one SDXL picture per gun and material it is made of (not the glowing ones), for skins.py.
Each prompt is the material's alone (naming a gun gets a picture of one), worn as for the gun's era (a WW2 rifle's
walnut old and dented, a modern rifle's polymer scuffed); each gun's own seed makes its own picture. Made with
%LOCALAPPDATA%/mz-audio-ai/sdxl_tiles.py (seeded per job) into the tiles folder skins.py reads
(%LOCALAPPDATA%/mz-audio-ai/gun-tiles, or MZ_GUN_TILES).

    python texture_jobs.py
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import guns  # noqa: E402
import skins  # noqa: E402

ERA = {
    'ww2': ('m1911', 'thompson', 'mp40', 'stg44', 'trench_gun', 'kar98k', 'm1_garand', 'gewehr43', 'bar', 'fg42', 'type100', 'ptrs41',
            'springfield', 'arisaka', 'm1_carbine', 'double_barrel', 'sawed_off', 'wunderwaffe', 'ray_gun'),
    'cold war': ('m16a1', 'fal', 'm14', 'rpd', 'python', 'olympia', 'chicom'),
}
WEAR = {'ww2': 'old, heavily worn and scratched', 'cold war': 'worn, scratched', 'modern': 'lightly scuffed'}
MATERIAL = {
    'wood': 'walnut wood plank with long straight grain, old oil finish, small dents',
    'wood_dark': 'dark stained walnut wood plank with fine straight grain, worn lacquer',
    'wood_light': 'light birch wood plank with straight grain, satin varnish',
    'blued': 'blue-black blued steel plate, dark bluish metal with silver wear on the edges, fine machining lines',
    'steel': 'bare grey steel plate, brushed and machined metal, light scratches',
    'steel_dark': 'dark grey parkerized steel sheet perforated with round ventilation holes',
    'bakelite': 'brown bakelite plastic with a checkered pattern',
    'grip_black': 'black stippled rubber',
    'polymer': 'black matte stippled plastic',
    'tan': 'tan coyote brown matte textured plastic',
    'olive': 'olive drab painted metal with chipped paint',
    'chrome': 'polished nickel plated metal plate with soft reflections and fine polish lines',
    'brass': 'polished brass metal plate with light tarnish',
    'copper': 'tightly wound shiny copper wire coil',
    'glass': 'dark blue tinted glass with soft reflections',
    'ray_red': 'glossy red painted metal with worn paint on the edges',
    'ray_silver': 'polished silver metal plate with small rivets',
}
NEG = ('gun, pistol, rifle, weapon, object, tool, text, letters, logo, watermark, frame, border, hand, person, shadow, '
       'perspective, vignette, blurry, background')


def era(gid):
    for name, ids in ERA.items():
        if gid in ids:
            return name
    return 'modern'


def main():
    jobs = []
    for gid, g in guns.GUNS.items():
        if not skins.textured(gid):
            continue
        for mat in sorted({b['mat'] for b in g['boxes']}):
            if mat in skins.GLOW:
                continue
            prompt = ('flat texture of %s, %s, top-down macro photograph, flat even lighting, the surface fills the whole '
                      'frame, highly detailed' % (MATERIAL[mat], WEAR[era(gid)]))
            jobs.append({'name': '%s__%s' % (gid, mat), 'prompt': prompt, 'negative': NEG})
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'texture_jobs.json')
    with open(out, 'w', encoding='utf-8') as f:
        f.write('[\n' + ',\n'.join('  ' + json.dumps(j) for j in jobs) + '\n]\n')
    print(len(jobs), 'pictures')


if __name__ == '__main__':
    main()
