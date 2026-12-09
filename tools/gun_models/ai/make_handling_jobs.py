"""Writes own_handling_jobs.json: every gun's own handling sounds for Stable Audio Open (sao_multi.py), one job per gun and
action, the actions its reload uses (the client mod's GunAnim styles, kept in step with HANDLING_STYLE below), and its
own inspect and dry fire (an empty gun's trigger).

    python make_handling_jobs.py
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))

# the gun as the prompts name it
GUN = {
    'm1911': 'a steel M1911 .45 pistol', 'b23r': 'a modern polymer 9mm burst pistol', 'five_seven': 'a FN Five-seveN pistol',
    'kap40': 'a polymer .40 caliber pistol', 'ray_gun': 'a retro 1950s sci-fi ray gun pistol',
    'executioner': 'a heavy revolver shotgun', 'python': 'a Colt Python .357 Magnum revolver',
    'thompson': 'a Thompson submachine gun', 'mp40': 'a WW2 MP40 submachine gun', 'type100': 'a WW2 Japanese Type 100 submachine gun',
    'chicom': 'a compact Chinese submachine gun', 'mp5': 'an MP5 submachine gun', 'pdw57': 'a P90 style personal defense weapon',
    'stg44': 'a WW2 StG 44 assault rifle', 'gewehr43': 'a WW2 Gewehr 43 rifle', 'fg42': 'a WW2 FG 42 rifle',
    'an94': 'an AN-94 assault rifle', 'm16a1': 'an M16 rifle', 'fal': 'an FN FAL battle rifle', 'm8a1': 'a futuristic bullpup carbine',
    'm14': 'an M14 rifle', 'm27': 'a modern M27 rifle', 'mtar': 'a Tavor bullpup rifle', 'smr': 'a marksman rifle',
    'type25': 'a Chinese bullpup assault rifle', 'm1_garand': 'a WW2 M1 Garand rifle', 'm1_carbine': 'a WW2 M1 Carbine',
    'svu': 'a Russian SVU sniper rifle', 'barrett': 'a heavy .50 caliber Barrett rifle', 'm1216': 'a rotary magazine automatic shotgun',
    's12': 'a semi-automatic combat shotgun', 'ptrs41': 'a huge WW2 anti-tank rifle',
    'kar98k': 'a WW2 Kar98k bolt-action rifle', 'springfield': 'an M1903 Springfield bolt-action rifle',
    'arisaka': 'a Japanese Arisaka bolt-action rifle', 'dsr50': 'a bolt-action .50 caliber sniper rifle',
    'trench_gun': 'a WW2 pump-action trench shotgun', 'r870': 'a pump-action 12 gauge shotgun',
    'double_barrel': 'an old double-barrel shotgun', 'olympia': 'an over-under shotgun', 'sawed_off': 'a sawed-off shotgun',
    'bar': 'a WW2 Browning automatic rifle', 'hamr': 'a heavy machine gun', 'lsat': 'a futuristic light machine gun',
    'rpd': 'a Soviet RPD belt-fed machine gun', 'wunderwaffe': 'a tesla lightning gun with glass bulbs',
}
# the client mod's GunAnim.STYLES (the Wunderwaffe isn't listed there: a rifle)
HANDLING_STYLE = {}
for style, ids in {
    'pistol': ('m1911', 'b23r', 'five_seven', 'kap40', 'ray_gun'),
    'revolver': ('executioner', 'python'),
    'smg': ('thompson', 'mp40', 'type100', 'chicom', 'mp5', 'pdw57'),
    'rifle': ('stg44', 'gewehr43', 'fg42', 'an94', 'm16a1', 'fal', 'm8a1', 'm14', 'm27', 'mtar', 'smr', 'type25', 'm1_garand',
              'm1_carbine', 'svu', 'barrett', 'm1216', 's12', 'ptrs41', 'wunderwaffe'),
    'bolt': ('kar98k', 'springfield', 'arisaka', 'dsr50'),
    'pump': ('trench_gun', 'r870'),
    'double': ('double_barrel', 'olympia', 'sawed_off'),
    'lmg': ('bar', 'hamr', 'lsat', 'rpd'),
}.items():
    for g in ids:
        HANDLING_STYLE[g] = style

ACTIONS = {
    'mag': ('mag_out', 'mag_in', 'charge'), 'bolt': ('bolt_open', 'bolt_close', 'shell'), 'pump': ('pump', 'shell'),
    'double': ('break_open', 'break_close', 'shell'), 'revolver': ('cyl_open', 'cyl_close', 'shell'),
}


def actions(gid):
    style = HANDLING_STYLE[gid]
    return ACTIONS.get(style, ACTIONS['mag']) + ('inspect', 'dry')


F = 'close up foley sound of '
PROMPT = {
    'mag_out': F + 'the magazine being released and pulled out of {g}, a sharp metallic click and a scrape',
    'mag_in': F + 'a magazine slapped into {g}, a firm metallic clack as it locks in',
    'charge': F + 'the charging handle of {g} pulled back and released, a heavy metallic double clack',
    'bolt_open': F + 'the bolt of {g} lifted and pulled back, a metallic clack and slide',
    'bolt_close': F + 'the bolt of {g} pushed forward and locked down, a solid metallic clunk',
    'pump': F + 'the pump of {g} racked back and forward, a loud mechanical chk-chk',
    'break_open': F + '{g} broken open on its hinge, a clack and empty shells sliding out',
    'break_close': F + '{g} snapped shut, a solid hinge clunk',
    'cyl_open': F + 'the cylinder of {g} swung open, a light metallic click and a short spin',
    'cyl_close': F + 'the cylinder of {g} snapped shut, a crisp metallic click',
    'inspect': F + '{g} turned over in the hands, light metallic rattles, clicks and handling',
    'dry': F + 'the trigger of an empty {g} pulled, one single dry metallic click',
}
SHELL = {
    'bolt': F + 'a single rifle cartridge pushed into {g}, a small brass click',
    'pump': F + 'a single shotgun shell pushed into the tube of {g}, a firm plastic and brass click',
    'double': F + 'a shotgun shell slid into the barrel of {g}, a hollow click',
    'revolver': F + 'a single round dropped into the cylinder of {g}, a small brass click',
}
PISTOL_CHARGE = F + 'the slide of {g} pulled back and released, a crisp metallic double clack'
SPECIAL = {
    ('ray_gun', 'mag_out'): 'close up sound of a glowing energy cell ejected from a retro sci-fi ray gun, a pneumatic hiss and a metallic clunk',
    ('ray_gun', 'mag_in'): 'close up sound of an energy cell clicked into a retro sci-fi ray gun, a click and a short rising electric whine',
    ('ray_gun', 'charge'): 'close up sound of a retro sci-fi ray gun powering up, a click and a rising warbling electric whine',
    ('ray_gun', 'inspect'): 'close up sound of a retro sci-fi ray gun turned in the hands, soft electric humming and small metal clicks',
    ('ray_gun', 'dry'): 'close up sound of an empty retro sci-fi ray gun trigger pulled, one click and a dying electric fizzle',
    ('wunderwaffe', 'mag_out'): 'close up sound of glass light bulbs pulled out of a tesla lightning gun, glass clinks and an electric crackle',
    ('wunderwaffe', 'mag_in'): 'close up sound of glass light bulbs pushed into a tesla lightning gun, glass clinks and a buzzing hum',
    ('wunderwaffe', 'charge'): 'close up sound of a tesla coil gun powering up, a switch clunk and a rising electric hum with crackles',
    ('wunderwaffe', 'inspect'): 'close up sound of a heavy tesla lightning gun turned in the hands, metal creaks and a faint electric buzz',
    ('wunderwaffe', 'dry'): 'close up sound of an empty tesla lightning gun trigger pulled, one heavy click and a weak electric spark',
}
SECONDS = {'inspect': 1.5, 'charge': 1.2, 'pump': 1.2, 'break_open': 1.2}
NEG = 'gunshot, firing, explosion, music, melody, speech, voice, talking, low quality, distant, reverb'


def main():
    jobs = []
    for gid, g in GUN.items():
        style = HANDLING_STYLE[gid]
        for a in actions(gid):
            p = SPECIAL.get((gid, a))
            if p is None:
                if a == 'shell':
                    p = SHELL[style]
                elif a == 'charge' and style == 'pistol':
                    p = PISTOL_CHARGE
                else:
                    p = PROMPT[a]
                p = p.format(g=g)
            jobs.append({'name': 'hand_%s__%s' % (gid, a), 'seconds': SECONDS.get(a, 1.0), 'takes': 3,
                         'prompt': p + ', high quality sound effect', 'negative': NEG})
    with open(os.path.join(HERE, 'own_handling_jobs.json'), 'w', encoding='utf-8') as f:
        f.write('[\n' + ',\n'.join('  ' + json.dumps(j) for j in jobs) + '\n]\n')
    print(len(jobs), 'jobs')


if __name__ == '__main__':
    main()
