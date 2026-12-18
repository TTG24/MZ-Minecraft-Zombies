"""Each gun's own texture (guns.py's guns, not the props or power-ups): every face of every box gets its own place on the
gun's sheet (gun_<id>.png, 512 x 512 for firearms), cut at its true size (TEXELS per model pixel) out of a picture of its material
for that gun, so a stock shows wood grain running along it, a receiver worn bluing, a grip its stippling. The pictures
are AI-made (texture_jobs.py: SDXL, a prompt per gun and material, <gun>__<material>.png in TILES); a missing one is made
up from the material's swatch colour, so the pack builds without them.

Each picture is brought to the material's own colour (its swatch in guns.py) and its detail kept, then each face gets a
light top and left edge and a darker bottom and right one, the way Minecraft's own blocks are shaded: real, but blocky.
The Pack-a-Punch sheet (gun_<id>_pap.png) is the same detail in guns.py's purple camo.
"""
import math
import os

import guns

TEXELS = 3          # texels per model pixel
SIZE = 256          # each gun's sheet
TILE = 256          # each material picture, once brought down to the game's texel size
GLOW = ('ray_glow', 'tesla_glow')
# finishes that wear through to bare metal on the edges
WORN = ('blued', 'olive', 'ray_red', 'tan', 'steel_dark')
TILES = os.environ.get('MZ_GUN_TILES') or os.path.join(os.environ.get('LOCALAPPDATA', ''), 'mz-audio-ai', 'gun-tiles')
HUE = 0.3
# each material's detail: (share of its colour it lights or darkens per standard deviation, the same outright 0..255; a
# dark finish, bluing or black plastic, multiplied alone keeps hardly any of its wear)
DETAIL = {'wood': (0.22, 3), 'wood_dark': (0.22, 3), 'wood_light': (0.2, 3), 'bakelite': (0.1, 3), 'blued': (0.1, 6),
          'steel': (0.07, 5), 'steel_dark': (0.1, 5), 'chrome': (0.05, 6), 'brass': (0.08, 3), 'copper': (0.12, 4),
          'polymer': (0.06, 3), 'grip_black': (0.08, 3), 'tan': (0.05, 2), 'olive': (0.08, 3), 'glass': (0.06, 3),
          'ray_red': (0.07, 3), 'ray_silver': (0.05, 4)}
WOOD = ('wood', 'wood_dark', 'wood_light')
# (all but wood: the picture's big light and dark patches, reflections and stains, mostly taken out, its fine detail kept)
FLATTEN = 0.85
# the picture drawn this many times smaller (repeated, mirrored, to fill the tile): the plastics' stippling came out as
# big bubbles or a grid at full size, a fine grain at a third
SHRINK = {'polymer': 3, 'grip_black': 3, 'tan': 3}


def textured(gid):
    g = guns.GUNS[gid]
    return g['kind'] != 'prop' and not g.get('powerup')


def face_size(b, face):
    """(width, height) in texels of a face's place on the sheet, and its rotation (up and down: turned so the grain runs
    along the gun)."""
    dx, dy, dz = (b['to'][i] - b['from'][i] for i in range(3))
    px = {'north': (dx, dy, 0), 'south': (dx, dy, 0), 'east': (dz, dy, 0), 'west': (dz, dy, 0),
          'up': (dz, dx, 90), 'down': (dz, dx, 90)}[face]
    return max(1, round(px[0] * TEXELS)), max(1, round(px[1] * TEXELS)), px[2]


def layout(gid):
    """Each (box index, face): its rectangle (x, y, w, h) on the sheet and its rotation. Shelves, tallest first, a texel of
    border round each (filled with its edge, so nothing bleeds in from the next at a distance)."""
    rects = []
    for i, b in enumerate(guns.GUNS[gid]['boxes']):
        for face in ('north', 'south', 'east', 'west', 'up', 'down'):
            w, h, rot = face_size(b, face)
            rects.append(((i, face), w, h, rot))
    rects.sort(key=lambda r: (-r[2], -r[1]))
    out, x, y, shelf = {}, 0, 0, 0
    for key, w, h, rot in rects:
        if x + w + 2 > SIZE:
            x, y, shelf = 0, y + shelf, 0
        if y + h + 2 > SIZE:
            raise ValueError('%s does not fit on a %d sheet' % (gid, SIZE))
        out[key] = (x + 1, y + 1, w, h, rot)
        x += w + 2
        shelf = max(shelf, h + 2)
    return out


def uvs(gid):
    """Per box index: the faces' 'uv' (Minecraft's 0..16 across the sheet) and rotation."""
    out = {}
    for (i, face), (x, y, w, h, rot) in layout(gid).items():
        k = 16 / SIZE
        f = {'uv': [round(x * k, 4), round(y * k, 4), round((x + w) * k, 4), round((y + h) * k, 4)]}
        if rot:
            f['rotation'] = rot
        out.setdefault(i, {})[face] = f
    return out


# ------------------------------------------------------------------------------------------------------------ painting

# Finish targets for the existing material pictures. Keep the two fantasy weapons' signature colours.
WALNUT = {
    'm1911': (105, 58, 34), 'thompson': (110, 64, 36), 'm1_garand': (95, 54, 32),
    'bar': (87, 53, 32), 'm14': (108, 64, 39), 'm1_carbine': (118, 74, 45),
    'kar98k': (140, 89, 48), 'springfield': (98, 57, 34), 'arisaka': (132, 65, 32),
    'type100': (115, 62, 32), 'stg44': (131, 82, 44), 'rpd': (151, 89, 39),
    'python': (127, 63, 33), 'olympia': (120, 69, 36), 'trench_gun': (100, 59, 35),
    'double_barrel': (94, 51, 29), 'sawed_off': (98, 57, 34), 'ptrs41': (125, 78, 42),
}
PARKERIZED = {'m1911', 'm1_garand', 'm1_carbine', 'bar', 'm14', 'springfield', 'trench_gun'}
MODERN = {'m16a1', 'm27', 'mp5', 'fal', 'barrett', 'r870', 'five_seven', 'an94', 's12'}


def finish(gid, mat, base):
    if mat in WOOD and gid in WALNUT:
        return tuple(int(c * (.72 if mat == 'wood_dark' else 1)) for c in WALNUT[gid])
    if mat == 'blued':
        if gid in PARKERIZED:
            return (66, 69, 65)
        if gid in MODERN:
            return (53, 56, 59)
        return (43, 48, 56)
    return {'bakelite': (76, 40, 30), 'steel': (105, 109, 112), 'chrome': (181, 186, 191),
            'polymer': (43, 44, 44), 'grip_black': (31, 31, 30), 'tan': (155, 132, 95),
            'olive': (92, 94, 68)}.get(mat, base)


def surface(gid, b, face, x, y, w, h):
    """Subtle directional highlights, checkering and a recessed muzzle on the front cap."""
    mat = b['mat']
    dx, dy, dz = (hi - lo for lo, hi in zip(b['from'], b['to']))
    if face in ('east', 'west'):
        along = x if face == 'west' else w - 1 - x
        if gid in ('m1911', 'b23r', 'five_seven', 'kap40') and dz >= 18:
            # Rear slide serrations slope toward the muzzle.
            groove = along + y // 4
            if .74 * w < groove < .93 * w and 1 < y < h - 2:
                return (.48, 1.42, 1)[groove % 3]
        if mat == 'steel_dark' and gid in ('type100', 'trench_gun') and dz > 8:
            if 1 < y < h - 2 and math.hypot((x + 3 * (y // 6)) % 6 - 3, y % 6 - 3) < 1.8:
                return .18
        if gid in ('m16a1', 'm27', 'fal') and mat == 'polymer' and 9 <= dz <= 11 and dy < 4:
            if 2 < along < w - 3 and 1 < y < h - 2:
                return (.62, 1.32, 1, 1, 1)[along % 5]
        if gid == 'python' and mat == 'chrome' and 5 < dz < 7:
            if .16 < along / w < .82 and y % 9 in (3, 4, 5):
                return .56 if y % 9 != 5 else 1.28
        if mat == 'grip_black' or (gid in ('m1911', 'python') and mat in WOOD and dy > dz):
            if min(x, y, w - 1 - x, h - 1 - y) > 1:
                return .77 if (x + y) % 6 == 0 or (x - y) % 6 == 0 else 1.08
        if mat in ('steel', 'blued', 'chrome', 'ray_silver', 'copper', 'brass'):
            t = (y + .5) / h
            strength = .36 if mat == 'chrome' else .16
            return 1 + strength * (1.6 * math.exp(-100 * (t - .27) ** 2) - t)
    if (face == 'north' and b['from'][2] <= 0 and .56 < dx / dy < 1.5
            and mat in ('steel', 'blued', 'chrome', 'steel_dark') and min(w, h) >= 5):
        radius = math.hypot((x + .5) / w - .5, (y + .5) / h - .5)
        return .18 if radius < .29 else 1.28 if radius < .37 else 1
    return 1


def _tile(gid, mat):
    """The material's picture for this gun as rows of (r, g, b), TILE square, in its swatch colour."""
    from PIL import Image
    base, amount, kind = guns.SWATCH[mat]
    if gid != 'knife':
        base = finish(gid, mat, base)
    path = os.path.join(TILES, '%s__%s.png' % (gid, mat))
    if not os.path.exists(path):
        # (a model with no pictures of its own yet, the knife, borrows a gun's: guns.py's 'tiles', material -> gun)
        src = guns.GUNS[gid].get('tiles', {}).get(mat)
        if src:
            path = os.path.join(TILES, '%s__%s.png' % (src, mat))
    if mat in GLOW or not os.path.exists(path):
        # made up: the swatch's own noise, larger
        px = []
        for y in range(TILE):
            row = []
            for x in range(TILE):
                n = guns.noise(x // 2, y // 2, 3) - 0.5
                if kind == 'grain':
                    n = (guns.noise(0, y // 2, 5) - 0.5) * 1.3 + n * 0.4
                f = 1 + n * amount * 2
                row.append(tuple(max(0, min(255, int(c * f))) for c in base))
            px.append(row)
        return px
    img = Image.open(path).convert('RGB')
    # the middle of it (the model likes a plate's rim or rivets round the edge), lines running along the gun
    w, h = img.size
    img = img.crop((int(w * 0.15), int(h * 0.15), int(w * 0.85), int(h * 0.85)))
    if _lines_upright(img):
        img = img.transpose(Image.ROTATE_90)
    k = SHRINK.get(mat, 1)
    if k > 1:
        small = img.resize((TILE // k + 1, TILE // k + 1), Image.LANCZOS)
        big = Image.new('RGB', ((TILE // k + 1) * k, (TILE // k + 1) * k))
        for j in range(k):
            for i in range(k):
                part = small.transpose(Image.FLIP_LEFT_RIGHT) if i % 2 else small
                part = part.transpose(Image.FLIP_TOP_BOTTOM) if j % 2 else part
                big.paste(part, (i * small.width, j * small.height))
        img = big.crop((0, 0, TILE, TILE))
    else:
        img = img.resize((TILE, TILE), Image.LANCZOS)
    data = list(img.getdata())
    lum = [0.3 * r + 0.59 * g + 0.11 * b for r, g, b in data]
    mean = sum(lum) / len(lum) or 1
    if mat not in WOOD:
        from PIL import ImageFilter
        broad = list(img.convert('L').filter(ImageFilter.GaussianBlur(14)).getdata())
        lum = [v - FLATTEN * (bv - mean) for v, bv in zip(lum, broad)]
    mr, mg, mb = (sum(c[i] for c in data) / len(data) for i in range(3))
    # its detail, at the same strength whatever the picture: standard deviations from its mean, clipped at 3
    sd = (sum((v - mean) ** 2 for v in lum) / len(lum)) ** 0.5 or 1
    mul, add = DETAIL.get(mat, (0.08, 4))
    # Avoid exaggerated wear and striped reflections on the larger firearm sheets.
    contrast = 1 if gid == 'knife' or mat in GLOW else .72 if mat in WOOD else .50
    px = []
    for y in range(TILE):
        row = []
        for x in range(TILE):
            r, g, b = data[y * TILE + x]
            d = max(-3.0, min(3.0, (lum[y * TILE + x] - mean) / sd))
            # the swatch's colour, lit and darkened by the detail (and some outright, so a dark one keeps it), with a little
            # of the picture's own tint
            own = (r / (mr or 1), g / (mg or 1), b / (mb or 1))
            col = [base[k] * (1 + d * mul) * (1 - HUE + HUE * own[k]) + d * add for k in range(3)]
            row.append(tuple(max(0, min(255, int(base[i] + contrast * (v - base[i])))) for i, v in enumerate(col)))
        px.append(row)
    return px


def _lines_upright(img):
    """Do its grain or brushing lines run up and down (it changes more across than down)?"""
    g = list(img.convert('L').resize((64, 64)).getdata())
    across = sum(abs(g[y * 64 + x + 1] - g[y * 64 + x]) for y in range(64) for x in range(63))
    down = sum(abs(g[(y + 1) * 64 + x] - g[y * 64 + x]) for y in range(63) for x in range(64))
    return across > down * 1.15


def paint(gid):
    """The sheet and its Pack-a-Punch camo version, as rows of (r, g, b, a)."""
    boxes = guns.GUNS[gid]['boxes']
    tiles = {m: _tile(gid, m) for m in {b['mat'] for b in boxes}}
    density = 1 if gid == 'knife' else 2
    size = SIZE * density
    sheet = [[(0, 0, 0, 0)] * size for _ in range(size)]
    mats = [[None] * size for _ in range(size)]
    for (i, face), (x0, y0, w, h, rot) in layout(gid).items():
        x0, y0, w, h = x0 * density, y0 * density, w * density, h * density
        b = boxes[i]
        tile = tiles[b['mat']]
        # where on the picture this face is cut from (its own place, so no two faces look alike)
        seed = (i * 7 + ('north', 'south', 'east', 'west', 'up', 'down').index(face)) * 131 + sum(map(ord, gid))
        ox = int(guns.noise(seed, 1, 11) * max(1, TILE - w))
        oy = int(guns.noise(seed, 2, 11) * max(1, TILE - h))
        sx, sy = (w / TILE if w > TILE else 1.0), (h / TILE if h > TILE else 1.0)
        boxlight = 1 + (guns.noise(i, 3, 13) - 0.5) * 0.08
        for dy in range(-1, h + 1):
            for dx in range(-1, w + 1):
                cx, cy = min(w - 1, max(0, dx)), min(h - 1, max(0, dy))   # the border repeats the edge
                tx, ty = int(ox + cx / sx) % TILE, int(oy + cy / sy) % TILE
                k = boxlight
                if density > 1:
                    k *= surface(gid, b, face, cx, cy, w, h)
                if b['mat'] not in GLOW and w >= 3 and h >= 3:
                    if cy == 0:
                        k *= 1.12
                    elif cy == h - 1:
                        k *= 0.84
                    if cx == 0:
                        k *= 1.06
                    elif cx == w - 1:
                        k *= 0.9
                r, g, bl = tile[ty][tx]
                if b['mat'] in WORN and w >= 3 and h >= 3 and cy == 0 and guns.noise(x0 + cx, y0, 17) > 0.72:
                    # the finish worn through here and there along the top edge: bare metal showing
                    r, g, bl = (int(v * 0.55 + 125 * 0.45) for v in (r, g, bl))
                X, Y = x0 + dx, y0 + dy
                sheet[Y][X] = (min(255, int(r * k)), min(255, int(g * k)), min(255, int(bl * k)), 255)
                mats[Y][X] = b['mat']
    return sheet, camo(sheet, mats)


def camo(sheet, mats):
    """guns.py's Pack-a-Punch camo (purple and violet blotches; wood and grips darker), over the sheet's own detail."""
    size = len(sheet)
    out = [[(0, 0, 0, 0)] * size for _ in range(size)]
    means = {}
    for y in range(size):
        for x in range(size):
            m = mats[y][x]
            if m is not None:
                r, g, b, _ = sheet[y][x]
                s = means.setdefault(m, [0.0, 0])
                s[0] += 0.3 * r + 0.59 * g + 0.11 * b
                s[1] += 1
    for y in range(size):
        for x in range(size):
            m = mats[y][x]
            if m is None:
                continue
            r, g, b, a = sheet[y][x]
            if m in GLOW:
                out[y][x] = (r, g, b, a)
                continue
            rel = (0.3 * r + 0.59 * g + 0.11 * b) / (means[m][0] / means[m][1] or 1)
            base = (70, 40, 110) if m.startswith(('wood', 'bakelite', 'grip')) else (110, 60, 170)
            blotch = 1.35 if guns.noise(x // 6, y // 6, 9) > 0.6 else 1.0
            out[y][x] = tuple(max(0, min(255, int(c * (0.4 + 0.6 * rel) * blotch))) for c in base) + (255,)
    return out
