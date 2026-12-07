"""
The bus for MinecraftZombies: a rusty old two-tone city bus, armoured for the apocalypse (a plough on the front, plates
over its flanks, windows barred or boarded, a ladder up the back to the roof). Item models, which any client draws (no mod
needed), shown by the plugin with item displays riding one invisible root that it drives along an arena's route.

    python tools/vehicle_models/bus.py <guns pack dir> [plugin resources dir]

writes into the pack (the guns pack: namespace mzguns, which the plugin's models already use):
    assets/mzguns/textures/item/bus.png                     the bus's texture sheet
    assets/mzguns/models/item/bus_front.json, bus_rear.json the body, in two halves (a model can't reach past 3 blocks)
    assets/mzguns/models/item/bus_wheel.json, bus_wheel_rear.json   a front wheel, a rear (twin) wheel
    assets/mzguns/models/item/bus_door.json, bus_door_f.json        a door panel (eight to the bus, folding in pairs)
    assets/mzguns/items/<each>.json
and, with the second argument, bus.json into the plugin's resources: where the parts, wheels, seats and doors are, and the
boxes players stand on and bump into (the plugin hands those to the client mod, which lets its players walk in the bus).

    python tools/vehicle_models/bus.py --preview <out.png> [front middle]   pictures of it from a few sides (needs
        Pillow), each door drawn as far open as given (0 shut to 1 open; the front open, the middle shut if not given)

Bus space, in blocks: the origin on the ground under the middle of the bus (halfway between its axles), +z forwards, +y up,
+x to the bus's left (so its right, the door side, is -x). An item display turns its item half round about y, so a model
pixel (mx, my, mz) of a part shown at scale S with its anchor A at the display's origin is the bus point
A + S * (-(mx - 8), my - 8, -(mz - 8)) / 16.
"""
import json, math, os, struct, sys, zlib

NS = 'mzguns'
SCALE = 2.0          # the body's display scale: a model's 48 pixels reach 6 blocks
CELL = 16            # texture cells are 16x16, 8 to a row of the 128x128 sheet
SHEET = 128

# ------------------------------------------------------------------------------------------------------------ texture

def _noise(x, y, s):
    n = (x * 374761393 + y * 668265263 + s * 2147483647) & 0xffffffff
    n = ((n ^ (n >> 13)) * 1274126177) & 0xffffffff
    return ((n ^ (n >> 16)) & 0xffff) / 65535.0


def _clamp(v):
    return max(0, min(255, int(v)))


def _paint(base, x, y, seed, amount=0.07, rust=0.0, blood=0.0, grime=True):
    """Weathered paint: speckle, grime gathering at the bottom, rust and blood spots."""
    r, g, b = base
    f = 1 + (_noise(x, y, seed) - 0.5) * amount * 2
    if grime:
        f *= 1 - 0.18 * (y / 15) ** 2
    col = [r * f, g * f, b * f]
    if rust > 0:
        spot = _noise(x // 2, y // 2, seed + 7) * 0.6 + _noise(x, y, seed + 9) * 0.4
        streak = _noise(x, 0, seed + 11)
        if spot > 1 - rust or (streak > 1 - rust * 0.5 and y > 6 + 8 * _noise(x, 1, seed + 3)):
            k = 0.55 + 0.4 * _noise(x, y, seed + 13)
            col = [128 * k + 10, 62 * k + 4, 28 * k]
    if blood > 0:
        d = math.hypot(x - 5.5 - 4 * _noise(1, 2, seed), y - 6 - 3 * _noise(2, 1, seed))
        drip = (x % 5 == 2 and y > 6 and _noise(x, 3, seed + 5) < 0.5 and y < 10 + 6 * _noise(x, 4, seed))
        if d < 3.2 + 1.6 * _noise(x, y, seed + 17) or drip:
            k = 0.7 + 0.3 * _noise(x, y, seed + 19)
            col = [110 * k, 14 * k, 12 * k]
    return (_clamp(col[0]), _clamp(col[1]), _clamp(col[2]), 255)


def _cell_paint(base, seed, **kw):
    return lambda x, y: _paint(base, x, y, seed, **kw)


def _plate(x, y):
    """A welded steel plate: mottled, darker at its edges, a rivet in each corner."""
    edge = x in (0, 15) or y in (0, 15)
    rivet = (x in (2, 13) and y in (2, 13))
    shade = (x in (3, 14) and y in (3, 14))
    k = 0.62 if edge else (1.35 if rivet else (0.7 if shade else 1 + (_noise(x, y, 41) - 0.5) * 0.22))
    if not edge and _noise(x // 3, y // 3, 43) > 0.82:
        return (_clamp(110 * k), _clamp(64 * k), _clamp(34 * k), 255)
    return (_clamp(92 * k), _clamp(96 * k), _clamp(94 * k), 255)


def _planks(x, y):
    seam = y % 5 == 4
    nail = (x in (2, 13)) and y % 5 == 2
    k = 0.55 if seam else (0.45 if nail else 1 + (_noise(0, y // 5 * 5 + x // 7, 51) - 0.5) * 0.3 + (_noise(x, y, 53) - 0.5) * 0.12)
    return (_clamp(118 * k), _clamp(84 * k), _clamp(50 * k), 255)


def _tread(x, y):
    groove = (y + (2 if x > 7 else 0)) % 4 == 0
    k = 0.45 if groove else 1 + (_noise(x, y, 61) - 0.5) * 0.15
    return (_clamp(34 * k), _clamp(34 * k), _clamp(36 * k), 255)


def _tyre_side(x, y):
    d = math.hypot(x - 7.5, y - 7.5)
    k = 0.8 if 5.5 < d < 6.5 else 1 + (_noise(x, y, 63) - 0.5) * 0.12
    return (_clamp(30 * k), _clamp(30 * k), _clamp(32 * k), 255)


def _rim(x, y):
    d = math.hypot(x - 7.5, y - 7.5)
    bolt = any(math.hypot(x - 7.5 - 3.2 * math.cos(a), y - 7.5 - 3.2 * math.sin(a)) < 0.9 for a in
               (0, math.pi / 2, math.pi, 3 * math.pi / 2, math.pi / 4, 3 * math.pi / 4, 5 * math.pi / 4, 7 * math.pi / 4))
    if d < 1.8:
        k = 0.6
    elif bolt:
        k = 1.4
    elif d > 6.8:
        k = 0.75
    else:
        k = 1 + (_noise(x, y, 65) - 0.5) * 0.18
    return (_clamp(128 * k), _clamp(124 * k), _clamp(116 * k), 255)


def _floor(x, y):
    rib = x % 3 == 0
    k = 1.25 if rib else 1 + (_noise(x, y, 71) - 0.5) * 0.2
    return (_clamp(44 * k), _clamp(46 * k), _clamp(44 * k), 255)


def _vinyl(x, y):
    seam = x % 8 == 7 or y in (0, 15)
    k = 0.7 if seam else 1 + (_noise(x, y, 73) - 0.5) * 0.14
    if _noise(x // 2, y // 2, 75) > 0.9:  # torn, the stuffing showing
        return (196, 180, 140, 255)
    return (_clamp(56 * k), _clamp(84 * k), _clamp(62 * k), 255)


def _grille(x, y):
    slat = y % 3 != 0
    k = (1.0 if slat else 0.3) * (1 + (_noise(x, y, 77) - 0.5) * 0.15)
    return (_clamp(54 * k), _clamp(56 * k), _clamp(58 * k), 255)


def _mesh(x, y):
    """Wire mesh over a window: diamonds of wire, open between (cut out)."""
    if (x + y) % 5 == 0 or (x - y) % 5 == 0:
        k = 1 + (_noise(x, y, 79) - 0.5) * 0.3
        return (_clamp(96 * k), _clamp(92 * k), _clamp(84 * k), 255)
    return (0, 0, 0, 0)


def _hazard(x, y):
    yellow = ((x + y) // 4) % 2 == 0
    k = 1 + (_noise(x, y, 81) - 0.5) * 0.2
    if _noise(x // 2, y // 2, 83) > 0.8:
        return (_clamp(110 * k), _clamp(58 * k), _clamp(28 * k), 255)
    return (_clamp(214 * k), _clamp(168 * k), _clamp(30 * k), 255) if yellow else (_clamp(30 * k), _clamp(28 * k), _clamp(26 * k), 255)


def _glow(base, hot=None):
    def f(x, y):
        d = math.hypot(x - 7.5, y - 7.5) / 8
        c = base if hot is None else tuple(base[i] + (hot[i] - base[i]) * max(0, 1 - d * 1.4) for i in range(3))
        return (_clamp(c[0]), _clamp(c[1]), _clamp(c[2]), 255)
    return f


def _solid(base, amount=0.08, seed=91):
    return lambda x, y: (_clamp(base[0] * (1 + (_noise(x, y, seed) - 0.5) * amount * 2)),
                         _clamp(base[1] * (1 + (_noise(x, y, seed) - 0.5) * amount * 2)),
                         _clamp(base[2] * (1 + (_noise(x, y, seed) - 0.5) * amount * 2)), 255)


# 3x5 letters for the destination sign
_FONT = {'M': ['#.#', '###', '###', '#.#', '#.#'], 'Z': ['###', '..#', '.#.', '#..', '###'],
         '1': ['.#.', '##.', '.#.', '.#.', '###'], '5': ['###', '#..', '##.', '..#', '##.'], ' ': ['...'] * 5}


def _sign_cells():
    """The destination sign (two cells side by side): amber letters on black, "MZ 115"."""
    w, h = 32, 16
    px = [[(14, 12, 10, 255)] * w for _ in range(h)]
    text = 'MZ 115'
    x0 = (w - (len(text) * 4 - 1)) // 2
    for i, ch in enumerate(text):
        for r, row in enumerate(_FONT[ch]):
            for c, on in enumerate(row):
                if on == '#':
                    for yy in (5 + r,):
                        px[yy + 0][x0 + i * 4 + c] = (255, 176, 40, 255)
    for x in range(w):
        px[0][x] = px[h - 1][x] = (40, 40, 40, 255)
    return px


CREAM, TEAL, STRIPE = (212, 198, 158), (50, 102, 106), (124, 36, 28)
MATS = {
    'cream': _cell_paint(CREAM, 1),
    'cream_rust': _cell_paint(CREAM, 2, rust=0.22),
    'cream_blood': _cell_paint(CREAM, 3, blood=1.0, rust=0.1),
    'teal': _cell_paint(TEAL, 4),
    'teal_rust': _cell_paint(TEAL, 5, rust=0.3),
    'teal_mud': _cell_paint((70, 82, 64), 6, rust=0.15, amount=0.12),
    'stripe': _cell_paint(STRIPE, 7, grime=False),
    'roof': _cell_paint((150, 148, 140), 8, rust=0.12, grime=False),
    'rust': _cell_paint((118, 60, 30), 9, amount=0.2, grime=False),
    'plate': _plate,
    'steel': _solid((58, 60, 62), 0.12, 93),
    'chrome': _solid((170, 172, 168), 0.06, 95),
    'black': _solid((20, 20, 22), 0.05, 97),
    'tread': _tread,
    'tyre': _tyre_side,
    'rim': _rim,
    'planks': _planks,
    'floor': _floor,
    'vinyl': _vinyl,
    'wall_in': _cell_paint((178, 168, 140), 10, amount=0.05),
    'ceiling': _solid((196, 190, 172), 0.04, 99),
    'dash': _solid((34, 34, 36), 0.08, 101),
    'grille': _grille,
    'mesh': _mesh,
    'hazard': _hazard,
    'light': _glow((255, 236, 190), (255, 255, 240)),
    'headlight': _glow((255, 240, 170), (255, 255, 235)),
    'tail': _glow((200, 20, 14), (255, 90, 60)),
    'amber': _glow((255, 150, 20), (255, 220, 120)),
    'gauge': _glow((120, 255, 170), (220, 255, 230)),
    'sign': None,  # two cells, drawn by _sign_cells
    'sign_b': None,
}
NAMES = list(MATS)


def cell_of(mat):
    i = NAMES.index(mat)
    return (i % 8) * CELL, (i // 8) * CELL


def sheet():
    px = [[(0, 0, 0, 0)] * SHEET for _ in range(SHEET)]
    for name, f in MATS.items():
        if f is None:
            continue
        cx, cy = cell_of(name)
        for y in range(CELL):
            for x in range(CELL):
                px[cy + y][cx + x] = f(x, y)
    sx, sy = cell_of('sign')
    sign = _sign_cells()
    for y in range(16):
        for x in range(32):
            px[sy + y][sx + x] = sign[y][x]
    return px


def png(px):
    h, w = len(px), len(px[0])
    raw = b''.join(b'\0' + b''.join(bytes(c) for c in row) for row in px)

    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data) & 0xffffffff)
    return (b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 6, 0, 0, 0))
            + chunk(b'IDAT', zlib.compress(raw, 9)) + chunk(b'IEND', b''))


def uv(mat, wide=False):
    """A material's cell as model UVs (0..16 across the whole sheet), half a texel in from its edges."""
    x, y = cell_of(mat)
    k = 16 / SHEET
    w = (2 * CELL if wide else CELL)
    return [round((x + 0.5) * k, 4), round((y + 0.5) * k, 4), round((x + w - 0.5) * k, 4), round((y + CELL - 0.5) * k, 4)]


# ------------------------------------------------------------------------------------------------------------ boxes
# A box in bus space (blocks). faces: a material per face to override mat ('front' +z, 'back' -z, 'left' +x, 'right' -x,
# 'up', 'down'); skip: faces not drawn. rot: (axis, degrees, (ox, oy, oz) pivot in bus space), axis 'x', 'y' or 'z'.

def B(x0, x1, y0, y1, z0, z1, mat, glow=False, faces=None, skip=(), rot=None):
    return {'lo': [min(x0, x1), min(y0, y1), min(z0, z1)], 'hi': [max(x0, x1), max(y0, y1), max(z0, z1)], 'mat': mat,
            'glow': glow, 'faces': dict(faces or {}), 'skip': tuple(skip), 'rot': rot}


def subtract(a, cut):
    """Box a with the box `cut` taken out of it, as up to six boxes."""
    lo, hi = a['lo'], a['hi']
    clo, chi = cut['lo'], cut['hi']
    if any(chi[i] <= lo[i] or clo[i] >= hi[i] for i in range(3)):
        return [a]
    out = []
    lo, hi = list(lo), list(hi)
    for i in range(3):
        if clo[i] > lo[i]:
            p = dict(a, lo=list(lo), hi=list(hi))
            p['hi'][i] = clo[i]
            out.append(p)
            lo[i] = clo[i]
        if chi[i] < hi[i]:
            p = dict(a, lo=list(lo), hi=list(hi))
            p['lo'][i] = chi[i]
            out.append(p)
            hi[i] = chi[i]
    return out


def subtract_all(boxes, cuts):
    for c in cuts:
        boxes = [p for b in boxes for p in subtract(b, c)]
    return boxes


# The bus's measurements (blocks)
W = 1.45                         # half its width
TH = 0.07                        # its skin
Z_FRONT, Z_REAR = 5.15, -5.35    # its front and back faces
Y_SKIRT, Y_FLOOR, Y_BELT, Y_WIN, Y_ROOF, Y_TOP = 0.42, 1.0, 1.95, 2.85, 3.1, 3.28
AXLE_F, AXLE_R, R_WHEEL = 3.2, -2.9, 0.52
TRACK_F, TRACK_R = 1.18, 1.12    # the wheels' middles from the bus's middle
ARCH = 0.66                      # half an arch's length
ARCH_TOP = 1.1
DOORS = [(3.95, 4.95), (-1.25, -0.2)]   # on the right (-x) side
STEP_IN = -1.15                  # the steps reach in this far from the right side
Y_STEP = 0.5
SEAT_TOP = 1.47
# The doors: two leaves to a doorway, each of two panels that fold inwards (an old bus's folding doors), hinged at the
# doorway's edges on a line just inside the skin, hanging from the header down to the step. Their own models (bus_door,
# along +z from its hinge, and bus_door_f, along -z), which the plugin turns open and shut.
DOOR_X = -(W - 0.035)            # the hinges' line
DOOR_Y0, DOOR_Y1 = Y_STEP + 0.03, Y_WIN + 0.02
DOOR_PANEL = 0.25                # a panel's length in its model (the plugin stretches it to its doorway's)
DOOR_T = 0.022                   # half a panel's thickness
DOOR_FOLD = 78                   # how far (degrees) a leaf's first panel turns in, open
DOOR_ANCHOR = (DOOR_Y1 - DOOR_Y0) / 2


# The windows zombies break in by (what 'barrier' in side_layout): empty frames, boarded up by the plugin with
# bus_board planks (BOARDS: each one's height and tilt), which zombies hanging on the side tear off and players nail back.
BOARDS = [(2.04, 7), (2.21, -6), (2.38, 4), (2.55, -8), (2.72, 6)]
BOARD_LEN = 1.4
# Where a zombie hangs on at a window (its feet: out from the side, up), and its path climbing in: as the zombie
# animations in the client mod (tools/models/zombie_anims.py: BUS_HULL, BUS_FEET, BUS_CLIMB_PATH) were made for
HANG_OUT, HANG_FEET = 0.6, 0.95
CLIMB_PATH = [[0.0, 0.6, 0.95], [0.35, 0.4, 1.6], [0.55, 0.05, 2.1], [0.9, -0.65, 2.1], [1.2, -0.9, 1.0]]
# a zombie leaping up onto the roof from the ground beside it (zombie_anims.py: BUS_LEAP_PATH)
LEAP_PATH = [[0.0, 0.6, 0.0], [0.25, 0.6, 0.0], [0.55, 0.45, 1.6], [0.8, 0.35, 1.45], [1.1, -0.2, Y_TOP], [1.3, -0.5, Y_TOP]]


def board():
    """A plank across a window (along z, its middle at the origin): the plugin turns and places each one."""
    return [B(-0.025, 0.025, -0.08, 0.08, -BOARD_LEN / 2, BOARD_LEN / 2, 'planks')]


def side_layout(right):
    """(z0, z1, what) along a side, back to front: windows (open, barred, boarded, meshed, or a barrier: boarded by the
    plugin), and on the right the doors."""
    if not right:
        return [(-5.28, -4.08, 'boards'), (-4.0, -2.8, 'bars'), (-2.72, -1.52, 'mesh'), (-1.44, -0.24, 'bars'),
                (-0.16, 1.04, 'barrier'), (1.12, 2.32, 'boards2'), (2.4, 3.6, 'barrier'), (3.68, 5.08, 'driver')]
    return [(-5.28, -4.08, 'mesh'), (-4.0, -2.8, 'barrier'), (-2.72, -1.33, 'boards'), (-1.25, -0.2, 'door'),
            (-0.12, 1.12, 'bars'), (1.2, 2.44, 'barrier'), (2.52, 3.87, 'boards2'), (3.95, 4.95, 'door'), (5.0, 5.08, 'post')]


def side(right):
    """One side of the body: panels below the windows (two-tone, a stripe, plated here and there), the window frames and
    what fills them, the panel above, the pillars between, and the lining inside."""
    s = -1 if right else 1
    x_out, x_in = s * W, s * (W - TH)
    out = []
    lay = side_layout(right)
    for i, (z0, z1, what) in enumerate(lay):
        seed = i + (10 if right else 0)
        if what == 'post':
            out.append(B(x_out, x_in, Y_SKIRT, Y_ROOF, z0, Z_FRONT, 'cream'))
            continue
        if what == 'door':
            # The doorway: open from the step to the header; above, the panel; inside over it, the box the doors' engine
            # is in (the doors are models of their own: door_panel)
            out.append(B(x_out, x_in, Y_WIN + 0.1, Y_ROOF, z0, z1, 'cream'))
            out.append(B(x_out, x_out - s * 0.02, Y_WIN + 0.02, Y_WIN + 0.1, z0, z1, 'steel'))
            out.append(B(x_in, s * (W - 0.24), Y_WIN + 0.03, Y_WIN + 0.19, z0 + 0.04, z1 - 0.04, 'steel'))
            continue
        # below the window: teal, the stripe, cream
        low = 'teal_rust' if seed % 3 == 1 else ('teal_mud' if seed % 4 == 2 else 'teal')
        high = 'cream_blood' if seed in (2, 13) else ('cream_rust' if seed % 3 == 0 else 'cream')
        out += [B(x_out, x_in, Y_SKIRT, 1.55, z0, z1, low),
                B(x_out, x_in, 1.55, 1.68, z0, z1, 'stripe'),
                B(x_out, x_in, 1.68, Y_BELT, z0, z1, high),
                B(x_out, x_in, Y_WIN, Y_ROOF, z0, z1, 'cream_rust' if seed % 2 else 'cream')]
        if seed % 2 == 0 and what != 'driver':
            out.append(B(x_out + s * 0.03, x_out, 0.55, 1.45, z0 + 0.06, z1 - 0.06, 'plate'))  # a plate welded on
        # inside: lined below the window
        out.append(B(x_in, x_in - s * 0.02, Y_FLOOR, Y_BELT, z0, z1, 'wall_in'))
        # the window sill and what fills the window
        out.append(B(x_out + s * 0.02, x_in - s * 0.03, Y_BELT - 0.04, Y_BELT + 0.02, z0, z1, 'steel'))
        if what in ('bars', 'driver'):
            for y in (2.2, 2.55):
                out.append(B(x_out - s * 0.01, x_out - s * 0.05, y - 0.025, y + 0.025, z0, z1, 'steel'))
            out.append(B(x_out - s * 0.01, x_out - s * 0.05, Y_BELT, Y_WIN, (z0 + z1) / 2 - 0.025, (z0 + z1) / 2 + 0.025, 'steel'))
        elif what == 'mesh':
            out.append(B(x_out - s * 0.02, x_out - s * 0.04, Y_BELT, Y_WIN, z0, z1, 'mesh'))
        elif what in ('boards', 'boards2'):
            ys = (2.05, 2.45) if what == 'boards' else (2.2, 2.62)
            for j, y in enumerate(ys):
                cz = (z0 + z1) / 2
                ang = (-22.5 if j == 0 else 22.5) * s * (1 if what == 'boards' else -1)
                out.append(B(x_out + s * 0.02, x_out - s * 0.01, y - 0.09, y + 0.09, z0 - 0.05, z1 + 0.05, 'planks',
                             rot=('x', ang, (x_out, y, cz))))
    # pillars between the windows and the doors
    for (a0, a1, wa), (b0, b1, wb) in zip(lay, lay[1:]):
        if a1 < b0:
            out.append(B(x_out, x_in, Y_SKIRT if 'door' not in (wa, wb) else Y_STEP, Y_ROOF, a1, b0, 'cream_rust' if a1 > 0 else 'cream'))
    # the back corner post
    out.append(B(x_out, x_in, Y_SKIRT, Y_ROOF, Z_REAR, lay[0][0], 'cream'))
    if not right:
        out.append(B(x_out, x_in, Y_SKIRT, Y_ROOF, lay[-1][1], Z_FRONT, 'cream'))
    # the wheel arches cut out of the skirt, with black rubber over them
    cuts = [B(s * 2, s * (W - 0.5), 0, ARCH_TOP, a - ARCH, a + ARCH, 'black') for a in (AXLE_F, AXLE_R)]
    out = subtract_all(out, cuts)
    for a in (AXLE_F, AXLE_R):
        out.append(B(x_out + s * 0.04, x_in, ARCH_TOP, ARCH_TOP + 0.08, a - ARCH - 0.04, a + ARCH + 0.04, 'black'))
        out.append(B(x_out + s * 0.04, x_in, Y_SKIRT, ARCH_TOP, a - ARCH - 0.08, a - ARCH, 'black'))
        out.append(B(x_out + s * 0.04, x_in, Y_SKIRT, ARCH_TOP, a + ARCH, a + ARCH + 0.08, 'black'))
    return out


def front():
    """The front: below the windscreen a grille and headlights, the windscreen (open, a post up its middle), the sign over
    it; a bumper, and a plough for the zombies in the road."""
    z = Z_FRONT
    out = [B(-W, W, Y_SKIRT, 1.75, z - TH, z, 'cream', faces={'front': 'cream_rust', 'back': 'wall_in'}),
           B(-W, W, 1.42, 1.55, z, z + 0.02, 'stripe'),
           B(-0.72, 0.72, 0.62, 1.22, z, z + 0.05, 'grille'),
           B(-0.78, 0.78, 1.22, 1.27, z, z + 0.06, 'chrome'),
           B(-0.78, 0.78, 0.57, 0.62, z, z + 0.06, 'chrome')]
    for s in (-1, 1):
        out += [B(s * 0.95, s * 1.25, 0.82, 1.12, z, z + 0.06, 'headlight', glow=True),
                B(s * 0.9, s * 1.3, 0.77, 1.17, z, z + 0.03, 'chrome'),
                B(s * 1.02, s * 1.18, 1.2, 1.3, z, z + 0.05, 'amber', glow=True)]
    # windscreen frame: the sides, a post up the middle, the bottom and the top
    out += [B(-W, -W + 0.12, 1.75, Y_ROOF, z - TH, z, 'cream'), B(W - 0.12, W, 1.75, Y_ROOF, z - TH, z, 'cream'),
            B(-0.04, 0.04, 1.75, 2.95, z - 0.05, z, 'steel'),
            B(-W, W, 2.92, Y_ROOF, z - TH, z, 'cream'),
            B(-1.1, 1.1, 2.95, 3.12, z, z + 0.04, 'black', faces={'front': 'sign'}, glow=True),
            B(-1.33, 1.33, 1.75, 1.8, z - 0.1, z + 0.01, 'steel')]
    # wipers
    out += [B(-0.7, -0.1, 1.82, 1.85, z + 0.01, z + 0.03, 'black', rot=('z', 22.5, (-0.1, 1.83, z))),
            B(0.1, 0.7, 1.82, 1.85, z + 0.01, z + 0.03, 'black', rot=('z', 22.5, (0.1, 1.83, z)))]
    # bumper and plough
    out += [B(-W - 0.02, W + 0.02, 0.3, 0.6, z, z + 0.2, 'steel'),
            B(-1.5, 1.5, 0.08, 0.72, z + 0.32, z + 0.4, 'hazard', faces={'back': 'rust'}, rot=('x', -22.5, (0, 0.4, z + 0.36)))]
    for x in (-1.1, -0.37, 0.37, 1.1):
        out.append(B(x - 0.05, x + 0.05, 0.2, 0.55, z + 0.18, z + 0.36, 'rust'))
    return out


def rear():
    """The back: an engine grille, tail lights, the back window (barred), a bumper, and a ladder up to the roof."""
    z = Z_REAR
    out = [B(-W, W, Y_SKIRT, Y_BELT, z, z + TH, 'cream', faces={'back': 'teal_rust', 'front': 'wall_in'}),
           B(-W, W, 1.55, 1.68, z - 0.02, z, 'stripe'),
           B(-W, -1.0, Y_BELT, Y_ROOF, z, z + TH, 'cream'), B(1.0, W, Y_BELT, Y_ROOF, z, z + TH, 'cream'),
           B(-1.0, 1.0, Y_WIN, Y_ROOF, z, z + TH, 'cream_rust'),
           B(-0.85, 0.85, 0.6, 1.3, z - 0.05, z, 'grille'),
           B(-W - 0.02, W + 0.02, 0.3, 0.6, z - 0.2, z, 'steel')]
    for y in (2.15, 2.5):
        out.append(B(-1.0, 1.0, y - 0.025, y + 0.025, z - 0.04, z, 'steel'))
    for x in (-0.5, 0.0, 0.5):
        out.append(B(x - 0.025, x + 0.025, Y_BELT, Y_WIN, z - 0.04, z, 'steel'))
    for s in (-1, 1):
        out += [B(s * 1.05, s * 1.3, 0.85, 1.2, z - 0.05, z, 'tail', glow=True),
                B(s * 1.05, s * 1.3, 1.24, 1.34, z - 0.04, z, 'amber', glow=True)]
    # the ladder, on the left of the back
    for x in (0.45, 0.95):
        out.append(B(x - 0.03, x + 0.03, 0.35, Y_TOP + 0.35, z - 0.28, z - 0.22, 'steel'))
        out.append(B(x - 0.03, x + 0.03, 0.6, 0.66, z - 0.22, z, 'steel'))
        out.append(B(x - 0.03, x + 0.03, 2.9, 2.96, z - 0.22, z, 'steel'))
    y = 0.6
    while y < Y_TOP + 0.3:
        out.append(B(0.45, 0.95, y, y + 0.05, z - 0.27, z - 0.23, 'chrome'))
        y += 0.33
    return out


def roof():
    """The roof: a slab, crowned a little, the ceiling under it with its lights; a hatch, rails, a spotlight and a crate."""
    out = [B(-W, W, Y_ROOF, Y_TOP, Z_REAR, Z_FRONT, 'roof', faces={'down': 'ceiling'}),
           B(-1.05, 1.05, Y_TOP, Y_TOP + 0.04, Z_REAR + 0.15, Z_FRONT - 0.15, 'roof', skip=('down',)),
           B(-0.45, 0.45, Y_TOP + 0.04, Y_TOP + 0.14, -1.0, 0.0, 'plate'),
           B(-0.5, 0.5, Y_TOP + 0.04, Y_TOP + 0.08, -1.05, 0.05, 'steel')]
    for s in (-1, 1):
        out.append(B(s * 1.3, s * 1.37, Y_TOP + 0.16, Y_TOP + 0.21, -4.8, 4.6, 'steel'))
        for zz in (-4.8, -2.4, 0.0, 2.4, 4.6):
            out.append(B(s * 1.31, s * 1.36, Y_TOP, Y_TOP + 0.16, zz - 0.03, zz + 0.03, 'steel'))
        # ceiling lights, in strips (glowing)
        for z0 in (-4.6, -2.6, -0.6, 1.4, 3.4):
            out.append(B(s * 0.55, s * 0.68, Y_ROOF - 0.03, Y_ROOF, z0, z0 + 1.2, 'light', glow=True, skip=('up',)))
        # a grab rail along each side of the ceiling
        out.append(B(s * 0.84, s * 0.88, 2.82, 2.86, -4.6, 3.6, 'chrome'))
    out += [B(-0.2, 0.2, Y_TOP, Y_TOP + 0.22, 4.4, 4.8, 'steel'),
            B(-0.16, 0.16, Y_TOP + 0.04, Y_TOP + 0.2, 4.8, 4.83, 'headlight', glow=True),
            B(0.3, 1.0, Y_TOP, Y_TOP + 0.45, -4.6, -3.7, 'planks'),
            B(-1.0, -0.4, Y_TOP, Y_TOP + 0.3, -4.5, -4.0, 'teal_mud')]
    return out


def interior():
    """The floor, the step wells, the benches along the sides and across the back, the poles, the driver's place."""
    out = []
    # under the floor: the chassis; the floor on it, in pieces (a long face stretches its texture), but not over the steps
    chassis = [B(-W + 0.02, W - 0.02, Y_SKIRT - 0.07, Y_FLOOR - 0.05, Z_REAR + 0.05, Z_FRONT - 0.05, 'steel', skip=('up',))]
    # wheel wells: open round each wheel, a dark lining over it
    wells_w = [B(s * 0.8, s * 2, 0, Y_FLOOR - 0.05, a - ARCH, a + ARCH, 'black') for s in (-1, 1) for a in (AXLE_F, AXLE_R)]
    out += subtract_all(chassis, wells_w)
    for s in (-1, 1):
        for a in (AXLE_F, AXLE_R):
            out += [B(s * 0.8, s * (W - 0.02), Y_FLOOR - 0.09, Y_FLOOR - 0.05, a - ARCH, a + ARCH, 'black', skip=('up',)),
                    B(s * 0.8, s * 0.84, Y_SKIRT - 0.07, Y_FLOOR - 0.05, a - ARCH, a + ARCH, 'black')]
    floor = []
    z = Z_REAR + TH
    while z < Z_FRONT - TH - 0.01:
        z1 = min(z + 1.75, Z_FRONT - TH)
        floor.append(B(-W + TH, W - TH, Y_FLOOR - 0.05, Y_FLOOR, z, z1, 'floor'))
        z = z1
    wells = [B(-W - 0.1, STEP_IN, 0, Y_FLOOR + 0.1, z0, z1, 'floor') for z0, z1 in DOORS]
    out += subtract_all(floor, wells)
    for z0, z1 in DOORS:
        out += [B(-W, STEP_IN, Y_STEP - 0.06, Y_STEP, z0, z1, 'floor'),          # the step
                B(-W, STEP_IN, Y_SKIRT - 0.07, Y_STEP - 0.06, z0, z1, 'steel', skip=('up',)),
                B(-W + 0.01, -W - 0.01, Y_STEP - 0.06, Y_STEP - 0.03, z0, z1, 'hazard'),
                B(STEP_IN, STEP_IN + 0.02, Y_STEP, Y_FLOOR, z0, z1, 'hazard', faces={'right': 'hazard'})]
    # benches: a base, a cushion, a back against the wall
    def bench_x(s, z0, z1):
        xi, xo = s * 0.93, s * (W - TH)
        return [B(xi, xo, Y_FLOOR, SEAT_TOP - 0.09, z0, z1, 'steel'),
                B(xi - s * 0.02, xo, SEAT_TOP - 0.09, SEAT_TOP, z0, z1, 'vinyl'),
                B(s * (W - TH - 0.08), xo, SEAT_TOP, 2.0, z0, z1, 'vinyl')]
    for s, spans in ((1, [(-4.85, -2.45), (-2.45, -0.05), (-0.05, 2.35), (2.35, 3.0)]),
                     (-1, [(-4.85, -2.85), (-2.85, -1.4), (0.0, 1.8), (1.8, 3.7)])):
        for z0, z1 in spans:
            out += bench_x(s, z0, z1)
    out += [B(-W + TH, W - TH, Y_FLOOR, SEAT_TOP - 0.09, Z_REAR + TH, -4.85, 'steel'),
            B(-W + TH, W - TH, SEAT_TOP - 0.09, SEAT_TOP, Z_REAR + TH, -4.85, 'vinyl'),
            B(-W + TH, W - TH, SEAT_TOP, 2.0, Z_REAR + TH, Z_REAR + TH + 0.08, 'vinyl')]
    # the front wheel's housing on the left, by the driver (the others are under the benches)
    out.append(B(0.98, W - TH, Y_FLOOR, 1.32, 3.0, 3.8, 'steel'))
    # poles from the floor to the ceiling, by the doors and down the aisle
    for x, zz in ((-0.88, 3.85), (-0.88, -1.4), (-0.88, -0.05), (0.88, -3.6), (0.88, 1.0)):
        out.append(B(x - 0.03, x + 0.03, Y_FLOOR, Y_ROOF, zz - 0.03, zz + 0.03, 'chrome'))
    # the driver's seat, the wheel, the dashboard with its gauges, the fare box by the door
    out += [B(0.5, 1.0, Y_FLOOR, SEAT_TOP - 0.09, 3.8, 4.25, 'steel'),
            B(0.48, 1.02, SEAT_TOP - 0.09, SEAT_TOP, 3.78, 4.27, 'vinyl'),
            B(0.48, 1.02, SEAT_TOP, 2.25, 3.72, 3.8, 'vinyl'),
            B(-0.95, W - TH, Y_FLOOR, 1.78, 4.82, Z_FRONT - TH, 'dash'),
            B(0.72, 0.78, 1.5, 1.9, 4.55, 4.85, 'steel', rot=('x', 22.5, (0.75, 1.7, 4.7))),
            B(0.45, 1.05, 1.88, 1.93, 4.38, 4.72, 'dash', rot=('x', 22.5, (0.75, 1.9, 4.55))),
            B(0.4, 0.62, 1.79, 1.83, 4.86, 4.98, 'gauge', glow=True),
            B(0.88, 1.1, 1.79, 1.83, 4.86, 4.98, 'gauge', glow=True),
            B(-0.95, -0.7, Y_FLOOR, 1.6, 4.55, 4.8, 'steel'),
            B(-0.93, -0.72, 1.6, 1.66, 4.57, 4.78, 'chrome')]
    return out


def body():
    return side(False) + side(True) + front() + rear() + roof() + interior()


# The body's two halves (a model reaches at most 3 blocks from its anchor at scale 2): each takes the boxes, cut, on its
# side of z = 0
PARTS = [('bus_front', (0.0, 1.75, 2.95), 0.0, 99.0), ('bus_rear', (0.0, 1.75, -2.95), -99.0, 0.0)]


def wheel(dual):
    """A wheel (its axle along x, its middle at the origin): an eight-sided tyre, the rim with its bolts; dual: the twin
    rear wheel, as wide as two."""
    w = 0.44 if dual else 0.3
    r = R_WHEEL
    a, b = r * math.cos(math.radians(22.5)), r * math.sin(math.radians(22.5))
    out = []
    for xs in ((-w / 2, w / 2),):
        x0, x1 = xs
        for (hy, hz) in ((a, b), (b, a)):
            out.append(B(x0, x1, -hy, hy, -hz, hz, 'tread', faces={'left': 'tyre', 'right': 'tyre'}))
            out.append(B(x0 + 0.002, x1 - 0.002, -hy, hy, -hz, hz, 'tread', faces={'left': 'tyre', 'right': 'tyre'},
                         rot=('x', 45, (0, 0, 0))))
    rr = 0.32
    a2, b2 = rr * math.cos(math.radians(22.5)), rr * math.sin(math.radians(22.5))
    for s in (-1, 1):
        for (hy, hz) in ((a2, b2), (b2, a2)):
            out.append(B(s * w / 2, s * (w / 2 + 0.02), -hy, hy, -hz, hz, 'rim'))
            out.append(B(s * w / 2, s * (w / 2 + 0.02), -hy, hy, -hz, hz, 'rim', rot=('x', 45, (0, 0, 0))))
        out.append(B(s * (w / 2 + 0.02), s * (w / 2 + 0.06), -0.1, 0.1, -0.1, 0.1, 'steel'))
        # a spoke across the rim, so it can be seen turning
        out.append(B(s * (w / 2 + 0.02), s * (w / 2 + 0.035), -0.28, 0.28, -0.035, 0.035, 'chrome'))
        if dual:
            out.append(B(s * 0.005, -s * 0.005, -0.4, 0.4, -0.4, 0.4, 'black'))
    return out


def door_panel(dz):
    """A door panel in its own space: its hinged edge up the y axis from y 0, reaching DOOR_PANEL along +z (dz 1) or -z
    (dz -1), its outside to -x. A steel frame, a painted kick panel, the stripe, a window of wire mesh in two, rubber
    along the edge that meets the other leaf."""
    h, L, t, f = DOOR_Y1 - DOOR_Y0, DOOR_PANEL, DOOR_T, 0.03

    def P(x0, x1, y0, y1, z0, z1, mat, **kw):
        return B(x0, x1, y0, y1, dz * z0, dz * z1, mat, **kw)
    out = [P(-t, t, 0, h, 0, f, 'steel'), P(-t, t, 0, h, L - f, L, 'steel'),
           P(-t - 0.006, t + 0.006, 0.02, h - 0.02, L - 0.012, L, 'black'),
           P(-t + 0.004, t - 0.004, 0, 0.9, f, L - f, 'teal', faces={'left': 'wall_in'}),
           P(-t, t, 0.9, 1.0, f, L - f, 'stripe'),
           P(-t, t, 1.78, 1.84, f, L - f, 'steel'),
           P(-t, t, h - 0.09, h, f, L - f, 'steel')]
    # the mesh in squares (a face takes a whole texture cell: a tall one would stretch the wire)
    for y0, y1, n in ((1.0, 1.78, 4), (1.84, h - 0.09, 2)):
        for i in range(n):
            out.append(P(-0.006, 0.006, y0 + (y1 - y0) * i / n, y0 + (y1 - y0) * (i + 1) / n, f, L - f, 'mesh',
                         skip=('up', 'down')))
    return out


def door_poses(za, zb, theta):
    """A doorway's four panels (hinged at za and zb) open by theta (radians; 0 shut), as the plugin poses them: each
    panel's hinge (bus space), its turn about y (radians), its model's way (1: bus_door, -1: bus_door_f); and how long
    each panel is. The first panel of each leaf turns in about the doorway's edge, the second folds back from its end,
    its far end running along the doorway."""
    L = (zb - za) / 4
    s, c = math.sin(theta), math.cos(theta)
    return L, [((DOOR_X, DOOR_Y0, za), theta, 1), ((DOOR_X + L * s, DOOR_Y0, za + L * c), -theta, 1),
               ((DOOR_X, DOOR_Y0, zb), -theta, -1), ((DOOR_X + L * s, DOOR_Y0, zb - L * c), theta, -1)]


def door_hinges(z0, z1):
    return z0 + 0.01, z1 - 0.01


def doors_posed(open_by):
    """Every door's panels as bus-space boxes, open by open_by[i] (0 shut, 1 open): for the preview."""
    out = []
    for (z0, z1), o in zip(DOORS, open_by):
        e = o * o * (3 - 2 * o)
        L, poses = door_poses(*door_hinges(z0, z1), math.radians(DOOR_FOLD) * e)
        k = L / DOOR_PANEL
        for (hx, hy, hz), ang, dz in poses:
            for b in door_panel(dz):
                lo, hi = b['lo'], b['hi']
                out.append(dict(b, lo=[lo[0] + hx, lo[1] + hy, lo[2] * k + hz], hi=[hi[0] + hx, hi[1] + hy, hi[2] * k + hz],
                                rot=('y', math.degrees(ang), (hx, hy, hz))))
    return out


# ---------------------------------------------------------------------------------------------------- model export

FACE_OF = {'front': 'north', 'back': 'south', 'left': 'west', 'right': 'east', 'up': 'up', 'down': 'down'}


def element(b, anchor, scale):
    """A box in bus space as a model element of a part anchored at `anchor` shown at `scale` (x and z turned round)."""
    k = 16 / scale
    ax, ay, az = anchor
    lo, hi = b['lo'], b['hi']
    frm = [8 - k * (hi[0] - ax), 8 + k * (lo[1] - ay), 8 - k * (hi[2] - az)]
    to = [8 - k * (lo[0] - ax), 8 + k * (hi[1] - ay), 8 - k * (lo[2] - az)]
    for i in range(3):
        if frm[i] < -16 - 1e-6 or to[i] > 32 + 1e-6:
            raise ValueError('box %s %s outside the model (%s %s)' % (lo, hi, frm, to))
    faces = {}
    for name, mc in FACE_OF.items():
        if name in b['skip']:
            continue
        mat = b['faces'].get(name, b['mat'])
        f = {'uv': uv('sign', True) if mat == 'sign' else uv(mat), 'texture': '#bus'}
        if b['mat'] in ('tread',) and name in ('up', 'down', 'front', 'back'):
            f['rotation'] = 90
        faces[mc] = f
    e = {'from': [round(v, 4) for v in frm], 'to': [round(v, 4) for v in to], 'faces': faces}
    if b['rot']:
        axis, ang, (ox, oy, oz) = b['rot']
        # the half turn about y turns a turn about x or z the other way
        if axis in ('x', 'z'):
            ang = -ang
        e['rotation'] = {'angle': ang, 'axis': axis,
                         'origin': [round(8 - k * (ox - ax), 4), round(8 + k * (oy - ay), 4), round(8 - k * (oz - az), 4)]}
    if b['glow']:
        e['light_emission'] = 15
    e['shade'] = not b['glow']
    return e


def clip_z(b, z0, z1):
    lo, hi = b['lo'], b['hi']
    if b['rot']:
        # turned boxes are not cut: they go wholly to the half their middle is in
        mid = (lo[2] + hi[2]) / 2
        return [b] if z0 <= mid < z1 else []
    if hi[2] <= z0 or lo[2] >= z1:
        return []
    c = dict(b, lo=list(lo), hi=list(hi))
    c['lo'][2] = max(lo[2], z0)
    c['hi'][2] = min(hi[2], z1)
    return [c]


def model(boxes, anchor, scale):
    return {'textures': {'bus': NS + ':item/bus', 'particle': NS + ':item/bus'},
            'elements': [element(b, anchor, scale) for b in boxes],
            'display': {'fixed': {'rotation': [0, 0, 0], 'translation': [0, 0, 0], 'scale': [1, 1, 1]},
                        'gui': {'rotation': [20, 135, 0], 'translation': [0, 0, 0], 'scale': [0.35, 0.35, 0.35]}}}


def part_boxes():
    allb = body()
    out = {}
    for name, anchor, z0, z1 in PARTS:
        out[name] = [c for b in allb for c in clip_z(b, z0, z1)]
    return out


# ----------------------------------------------------------------------------------------------- what the plugin needs

def manifest():
    """Where everything is, for the plugin (bus space, blocks)."""
    seats = []
    for z in (-4.45, -3.65, -2.85, -2.05, -1.25, -0.45, 0.35, 1.15, 1.95):
        seats.append({'at': [1.12, SEAT_TOP, z], 'facing': [-1, 0, 0]})
    for z in (-4.45, -3.65, -2.85, -2.05, 0.4, 1.2, 2.0, 2.8):
        seats.append({'at': [-1.12, SEAT_TOP, z], 'facing': [1, 0, 0]})
    for x in (-0.75, 0.0, 0.75):
        seats.append({'at': [x, SEAT_TOP, -5.02], 'facing': [0, 0, 1]})
    solid = []

    def box(x0, x1, y0, y1, z0, z1):
        solid.append([round(min(x0, x1), 3), round(min(y0, y1), 3), round(min(z0, z1), 3),
                      round(max(x0, x1), 3), round(max(y0, y1), 3), round(max(z0, z1), 3)])
    # the floor (and the body under it), all but the steps; the steps
    box(STEP_IN, W, 0.35, Y_FLOOR, Z_REAR, Z_FRONT)
    zs = [Z_REAR] + [v for d in DOORS[::-1] for v in d] + [Z_FRONT]
    zs = sorted(zs)
    for i in range(0, len(zs), 2):
        box(-W, STEP_IN, 0.35, Y_FLOOR, zs[i], zs[i + 1])
    for z0, z1 in DOORS:
        box(-W, STEP_IN, 0.35, Y_STEP, z0, z1)
    # walls (the right one but for the doors, with a header over each), the front with the dashboard, the back, the roof
    box(W - 0.13, W, Y_FLOOR, Y_ROOF, Z_REAR, Z_FRONT)
    for i in range(0, len(zs), 2):
        box(-W, -W + 0.13, Y_FLOOR, Y_ROOF, zs[i], zs[i + 1])
    for z0, z1 in DOORS:
        box(-W, -W + 0.13, Y_WIN + 0.1, Y_ROOF, z0, z1)
    box(-W, W, Y_FLOOR, Y_ROOF, Z_FRONT - 0.13, Z_FRONT)
    box(-0.95, W, Y_FLOOR, 1.78, 4.82, Z_FRONT)
    box(-W, W, Y_FLOOR, Y_ROOF, Z_REAR, Z_REAR + 0.13)
    box(-W, W, Y_ROOF, Y_TOP, Z_REAR, Z_FRONT)
    # benches, the driver's seat, the wheel housing
    box(0.93, W, Y_FLOOR, SEAT_TOP, -4.85, 3.0)
    box(-W, -0.93, Y_FLOOR, SEAT_TOP, -4.85, -1.4)
    box(-W, -0.93, Y_FLOOR, SEAT_TOP, 0.0, 3.7)
    box(-W, W, Y_FLOOR, SEAT_TOP, Z_REAR, -4.85)
    box(0.5, 1.0, Y_FLOOR, SEAT_TOP, 3.8, 4.25)
    box(0.98, W, Y_FLOOR, 1.32, 3.0, 3.8)
    # bumpers and the plough
    box(-W, W, 0.3, 0.6, Z_FRONT, Z_FRONT + 0.2)
    box(-1.5, 1.5, 0.1, 0.7, Z_FRONT + 0.2, Z_FRONT + 0.55)
    box(-W, W, 0.3, 0.6, Z_REAR - 0.2, Z_REAR)
    ride = [[-W, 0.3, Z_REAR, W, Y_ROOF, Z_FRONT],                        # inside
            [-1.65, Y_ROOF, Z_REAR - 0.3, 1.65, 6.0, Z_FRONT + 0.3],      # on the roof (and jumping on it)
            [0.2, 0.0, Z_REAR - 0.6, 1.2, Y_TOP + 0.6, Z_REAR]]           # on the ladder
    for z0, z1 in DOORS:
        ride.append([-1.8, 0.4, z0, -W, 2.6, z1])                        # on a step, half out of the door
    climb = [[0.4, 0.3, Z_REAR - 0.3, 1.0, Y_TOP + 0.35, Z_REAR]]
    return {
        'scale': SCALE,
        'parts': [{'model': name, 'anchor': list(anchor)} for name, anchor, _, _ in PARTS],
        'wheels': [{'model': 'bus_wheel', 'at': [s * TRACK_F, R_WHEEL, AXLE_F], 'steer': True} for s in (1, -1)]
                  + [{'model': 'bus_wheel_rear', 'at': [s * TRACK_R, R_WHEEL, AXLE_R], 'steer': False} for s in (1, -1)],
        'wheelRadius': R_WHEEL, 'frontAxle': AXLE_F, 'rearAxle': AXLE_R,
        'seats': seats,
        # each doorway: where it is, where riders get off, its doors' hinges (x, the bottom, the two ends: door_poses),
        # and the box that blocks it while they're shut
        'doors': [{'z0': z0, 'z1': z1, 'exit': [-2.25, 0.0, (z0 + z1) / 2], 'hingeX': DOOR_X, 'bottom': DOOR_Y0,
                   'hinges': list(door_hinges(z0, z1)), 'shut': [-W, Y_STEP, z0, -W + 0.13, Y_WIN + 0.1, z1]}
                  for z0, z1 in DOORS],
        # the windows zombies break in by: the side (1 left, -1 right), where along it, where a zombie hangs on outside
        # tearing at the boards, where it lands inside, and each board (x, y, z, tilt in degrees about x)
        'windows': [{'side': sd, 'z0': z0, 'z1': z1, 'latch': [sd * (W + HANG_OUT), HANG_FEET, (z0 + z1) / 2],
                     'inside': [sd * 0.55, Y_FLOOR, (z0 + z1) / 2],
                     'boards': [[sd * (W + 0.035), y, (z0 + z1) / 2, ang] for y, ang in BOARDS]}
                    for right, sd in ((False, 1), (True, -1)) for z0, z1, what in side_layout(right) if what == 'barrier'],
        'board': 'bus_board',
        # a zombie climbing in: where its feet go as the client's bus_climb animation plays (seconds, blocks out from the
        # side (- inside), height); bus_tear's length, and when in it the plank comes away (the mod's zombie_anims.py)
        'climbIn': CLIMB_PATH, 'tear': {'length': 1.0, 'free': 0.6},
        # up onto the roof: the leap's path, the roof's top and where on it a zombie walks (x0, z0, x1, z1)
        'leap': LEAP_PATH, 'roof': {'top': Y_TOP, 'area': [-1.2, Z_REAR + 0.4, 1.2, Z_FRONT - 0.5]},
        # the floor, and where in the bus a zombie that broke in may walk (x0, z0, x1, z1)
        'floor': Y_FLOOR, 'aisle': [-W + 0.35, Z_REAR + 0.45, W - 0.35, 4.6],
        'door': {'models': ['bus_door', 'bus_door_f'], 'panel': DOOR_PANEL, 'anchor': DOOR_ANCHOR, 'fold': DOOR_FOLD},
        'solid': solid, 'ride': ride, 'climb': climb,
        'hit': [-1.6, 0.0, Z_REAR - 0.25, 1.6, Y_TOP + 0.2, Z_FRONT + 0.7],
        'size': [2 * W, Y_TOP, Z_FRONT - Z_REAR],
    }


def write(pack, resources=None):
    def put(rel, data):
        p = os.path.join(pack, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, 'wb') as f:
            f.write(data if isinstance(data, bytes) else json.dumps(data, separators=(',', ':')).encode())
    put('assets/%s/textures/item/bus.png' % NS, png(sheet()))
    names = []
    for name, boxes in part_boxes().items():
        anchor = [a for n, a, _, _ in PARTS if n == name][0]
        put('assets/%s/models/item/%s.json' % (NS, name), model(boxes, anchor, SCALE))
        names.append(name)
        print(name, len(boxes), 'boxes')
    for name, dual in (('bus_wheel', False), ('bus_wheel_rear', True)):
        put('assets/%s/models/item/%s.json' % (NS, name), model(wheel(dual), (0, 0, 0), 1.0))
        names.append(name)
    put('assets/%s/models/item/bus_board.json' % NS, model(board(), (0, 0, 0), 1.0))
    names.append('bus_board')
    for name, dz in (('bus_door', 1), ('bus_door_f', -1)):
        put('assets/%s/models/item/%s.json' % (NS, name), model(door_panel(dz), (0, DOOR_ANCHOR, 0), 1.0))
        names.append(name)
    for name in names:
        put('assets/%s/items/%s.json' % (NS, name), {'model': {'type': 'minecraft:model', 'model': NS + ':item/' + name}})
    if resources:
        with open(os.path.join(resources, 'bus.json'), 'w') as f:
            json.dump(manifest(), f, indent=1)
    print('wrote the bus to', pack)


# -------------------------------------------------------------------------------------------------------- preview

def _corners(b):
    lo, hi = b['lo'], b['hi']
    return lo, hi


FACES = {  # name: (corner picks (x, y, z) 0=lo 1=hi, in order round the face, outward normal)
    'front': (((0, 0, 1), (1, 0, 1), (1, 1, 1), (0, 1, 1)), (0, 0, 1)),
    'back': (((1, 0, 0), (0, 0, 0), (0, 1, 0), (1, 1, 0)), (0, 0, -1)),
    'left': (((1, 0, 1), (1, 0, 0), (1, 1, 0), (1, 1, 1)), (1, 0, 0)),
    'right': (((0, 0, 0), (0, 0, 1), (0, 1, 1), (0, 1, 0)), (-1, 0, 0)),
    'up': (((0, 1, 1), (1, 1, 1), (1, 1, 0), (0, 1, 0)), (0, 1, 0)),
    'down': (((0, 0, 0), (1, 0, 0), (1, 0, 1), (0, 0, 1)), (0, -1, 0)),
}


def _rot(p, rot):
    if not rot:
        return p
    axis, ang, o = rot
    c, s = math.cos(math.radians(ang)), math.sin(math.radians(ang))
    x, y, z = p[0] - o[0], p[1] - o[1], p[2] - o[2]
    if axis == 'x':
        y, z = y * c - z * s, y * s + z * c
    elif axis == 'y':
        x, z = x * c + z * s, -x * s + z * c
    else:
        x, y = x * c - y * s, x * s + y * c
    return [x + o[0], y + o[1], z + o[2]]


_SHEET = None


def _avg(mat):
    global _SHEET
    if _SHEET is None:
        _SHEET = sheet()
    x0, y0 = cell_of(mat)
    w = 32 if mat == 'sign' else 16
    px = [_SHEET[y0 + j][x0 + i] for j in range(16) for i in range(w)]
    px = [p for p in px if p[3] > 0] or [(0, 0, 0, 0)]
    alpha = len([1 for j in range(16) for i in range(w) if _SHEET[y0 + j][x0 + i][3] > 0]) / (16 * w)
    return tuple(sum(p[i] for p in px) / len(px) for i in range(3)), alpha


def quads(boxes, offset=(0, 0, 0)):
    out = []
    for b in boxes:
        lo, hi = b['lo'], b['hi']
        for name, (cs, n) in FACES.items():
            if name in b['skip']:
                continue
            pts = [_rot([(lo, hi)[cx][0], (lo, hi)[cy][1], (lo, hi)[cz][2]], b['rot']) for cx, cy, cz in cs]
            pts = [[p[0] + offset[0], p[1] + offset[1], p[2] + offset[2]] for p in pts]
            nn = _rot([n[0], n[1], n[2]], (b['rot'][0], b['rot'][1], (0, 0, 0)) if b['rot'] else None)
            mat = b['faces'].get(name, b['mat'])
            col, alpha = _avg(mat)
            out.append((pts, nn, col, b['glow'], alpha))
    return out


def preview(path, open_by=(1.0, 0.0)):
    """open_by: how far open each door is drawn (0 shut, 1 open), front door first."""
    from PIL import Image, ImageDraw
    boards = [dict(b, lo=[b['lo'][0] + w['boards'][k][0], b['lo'][1] + w['boards'][k][1], b['lo'][2] + w['boards'][k][2]],
                   hi=[b['hi'][0] + w['boards'][k][0], b['hi'][1] + w['boards'][k][1], b['hi'][2] + w['boards'][k][2]],
                   rot=('x', w['boards'][k][3], tuple(w['boards'][k][:3])))
              for w in manifest()['windows'] for k in range(len(BOARDS) - (1 if w['side'] < 0 else 0)) for b in board()]
    allq = quads(body() + doors_posed(open_by) + boards)
    for wdef in manifest()['wheels']:
        allq += quads(wheel(wdef['model'] == 'bus_wheel_rear'), wdef['at'])
    views = [((7, 3.2, 10), (0, 1.4, 2.5), 'front-left'), ((-7, 3.5, -9), (0, 1.4, -2.5), 'back-right'),
             ((-11, 1.8, 0), (0, 1.5, 0), 'right side (doors)'), ((0.3, 2.5, -4.6), (-0.2, 1.8, 3), 'inside, looking forwards'),
             ((-0.5, 2.4, 4.2), (0.3, 1.6, -3), 'inside, looking back'), ((4, 9, -9), (0, 2, -1), 'roof and ladder'),
             ((-4.2, 2.0, 6.5), (-1.4, 1.6, 4.4), 'front door, outside'), ((0.4, 2.4, 1.6), (-1.4, 1.4, -0.7), 'middle door, inside')]
    W_, H_ = 560, 360
    img = Image.new('RGB', (W_ * 2, H_ * ((len(views) + 1) // 2)), (120, 150, 180))
    for idx, (eye, target, title) in enumerate(views):
        sub = Image.new('RGB', (W_, H_), (130, 160, 190))
        d = ImageDraw.Draw(sub)
        fx, fy, fz = (target[i] - eye[i] for i in range(3))
        l = math.sqrt(fx * fx + fy * fy + fz * fz)
        f = [fx / l, fy / l, fz / l]
        r = [f[1] * 0 - f[2] * 1, f[2] * 0 - f[0] * 0, f[0] * 1 - f[1] * 0]
        rl = math.sqrt(sum(c * c for c in r))
        r = [c / rl for c in r]
        u = [r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0]]
        k = 1 / math.tan(math.radians(55) / 2)
        light = [0.4, 0.8, 0.45]
        drawn = []
        for pts, n, col, glow, alpha in allq:
            vs = [[p[i] - eye[i] for i in range(3)] for p in pts]
            if sum(n[i] * (pts[0][i] - eye[i]) for i in range(3)) > 0:
                continue
            cam = [(sum(v[i] * r[i] for i in range(3)), sum(v[i] * u[i] for i in range(3)), sum(v[i] * f[i] for i in range(3))) for v in vs]
            # clip to in front of the camera
            clipped = []
            for i in range(len(cam)):
                a, b = cam[i], cam[(i + 1) % len(cam)]
                if a[2] >= 0.1:
                    clipped.append(a)
                if (a[2] >= 0.1) != (b[2] >= 0.1):
                    t = (0.1 - a[2]) / (b[2] - a[2])
                    clipped.append(tuple(a[j] + (b[j] - a[j]) * t for j in range(3)))
            cam = clipped
            if len(cam) < 3:
                continue
            scr = [(W_ / 2 + c[0] / c[2] * k * H_ / 2, H_ / 2 - c[1] / c[2] * k * H_ / 2) for c in cam]
            depth = sum(c[2] for c in cam) / len(cam)
            sh = 1.0 if glow else 0.55 + 0.45 * max(0, sum(n[i] * light[i] for i in range(3)))
            c = tuple(int(min(255, col[i] * sh)) for i in range(3))
            drawn.append((depth, scr, c, alpha))
        # ground
        d.rectangle([0, H_ * 0.55, W_, H_], fill=(96, 110, 80))
        for depth, scr, c, alpha in sorted(drawn, key=lambda q: -q[0]):
            if alpha < 0.6:
                d.polygon(scr, outline=c)
            else:
                d.polygon(scr, fill=c, outline=tuple(max(0, v - 25) for v in c))
        d.text((8, 8), title, fill=(255, 255, 255))
        img.paste(sub, ((idx % 2) * W_, (idx // 2) * H_))
    img.save(path)
    print('preview', path)


if __name__ == '__main__':
    if sys.argv[1] == '--preview':
        preview(sys.argv[2], tuple(float(a) for a in sys.argv[3:5]) if len(sys.argv) > 4 else (1.0, 0.0))
    else:
        write(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else None)
