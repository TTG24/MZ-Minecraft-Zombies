"""Builds the "nomod-hud" resource pack: the zombies game HUD for players WITHOUT the MZ-Movement mod, made to look as much
like the mod's own HUD as a resource pack allows.

The server (MinecraftZombies' HudPack.java) shows each such player a pink boss bar whose title is the whole HUD, made of
this pack's font glyphs. The pack's core text shader (text.vsh) takes every glyph of that title whose shadow colour carries the
HUD's mark and moves it to its place on the screen: each piece of the HUD has an anchor (a corner, the middle, ...)
written into its colour's low bits, and some carry effects too (a pulse, the hit shake, the low-health interference, the
heartbeat on the blood at the screen's edges, the flicker of the fire on them). The pack also makes the pink boss bar
itself invisible.

    python make_hud_pack.py <output folder> [path to the 26.3 client jar] [path to the mz movement project]

Every number shared with HudPack.java is marked "(HudPack)": keep the two in step. glyphs.json (next to this script) lists
every glyph's code point and advance: it is also written into the plugin's resources (hud_glyphs.json), where
HudPack reads the code points from.
"""
import json
import math
import os
import random
import shutil
import sys
import zipfile

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = sys.argv[1]
CLIENT_JAR = sys.argv[2] if len(sys.argv) > 2 else os.path.expanduser("~/.gradle/caches/fabric-loom/26.3/minecraft-client.jar")
MOD = sys.argv[3] if len(sys.argv) > 3 else os.path.join(HERE, "..", "..", "..", "mz movement")
MOD_GUI = os.path.join(MOD, "src", "main", "resources", "assets", "tacticalmovement", "textures", "gui")
NS = "mzhud"

# ---------------------------------------------------------------- the title (HudPack)
W = 150                     # the title's width: HudPack pads it to exactly this, so it sits centred at a known place
TOP = 8                     # HUD y 0 is this far below the title's top (keeps every ascent <= its height)
LINE_TOP = 3                # the first boss bar's title is drawn at y = 3

# Anchors (HudPack): where a glyph goes. Its HUD x (from the title's left) and y (from its font) are added to the
# anchor's point on the screen: FRAC * the screen's GUI size + OFFSET.
BR, BL, BC, TL, C, TC, FS = 0, 1, 2, 3, 4, 5, 7

# bottom-right: the player's own stack, from the top: teammates, the weapon card, the panel
MATE_ROWS, MATE_PITCH = 7, 14
CARD_TOP = MATE_ROWS * MATE_PITCH           # 98
CARD_H = 36
PANEL_TOP = CARD_TOP + CARD_H               # 134
BR_H = PANEL_TOP + 40                       # 174
MARGIN = 4
# bottom-left, in one row under the chat: the round tally, the zombies left, the perks (the new perk's name over them)
CORNER = 10
BL_H = 44
PERK_Y, TALLY_Y = 26, 26
# bottom-middle: the power-ups, where the mod has them (over its stamina bar, above the hotbar and the action bar)
BC_REF = 102                                # HUD y this far up from the screen's bottom is y 0
# the middle of the screen: the round 1 intro, the RELOAD prompt under the crosshair
C_REF = 100                                 # HUD y 100 is the screen's middle
# the whole screen: a square glyph at FS_X, FS_Y, FS_SIZE big, stretched over it
FS_X, FS_Y, FS_SIZE = 0, 0, 64

ANCHORS = {
    BR: ((1.0, 1.0), (-MARGIN - W, -(MARGIN + BR_H))),
    BL: ((0.0, 1.0), (CORNER, -(CORNER + BL_H))),
    BC: ((0.5, 1.0), (-W / 2, -BC_REF)),
    TL: ((0.0, 0.0), (0.0, 0.0)),
    C: ((0.5, 0.5), (-W / 2, -C_REF)),
    TC: ((0.5, 0.0), (-W / 2, 0.0)),
    6: ((0.5, 0.0), (-W / 2, 0.0)),
    FS: ((0.0, 0.0), (0.0, 0.0)),
}
# narrow screens: the corners would run into the hotbar, so they go up above it (and its hearts and hunger)
LIFT = 46
BL_W = 200                                  # the bottom-left corner's width: tally, zombies left, a few perks

# panel (bottom-right)
FACE_Y = PANEL_TOP + 4
POINTS_Y = PANEL_TOP + 5
POPUP_Y = PANEL_TOP + 9
POPUP_STEPS, POPUP_RISE = 6, 3
BAR_Y = PANEL_TOP + 28


def mate_top(slot):
    return CARD_TOP - MATE_PITCH * (slot + 1)


# weapon card (bottom-right, over the panel)
CARD_NAME_Y = CARD_TOP + 2
CARD_RULE_Y = CARD_NAME_Y + 3
CARD_CLIP_Y = CARD_TOP + 13                 # 2x digits: 14 tall
CARD_RESERVE_Y = CARD_TOP + 20
CARD_SLASH_Y = CARD_TOP + 15
CARD_RELOAD_Y = CARD_TOP + 17
CARD_BAR_Y = CARD_TOP + 30
CARD_GLOW_Y = CARD_TOP - 1

# bottom-left
PERK_NAME_Y = PERK_Y - 11
ROUND_NUM_Y = BL_H - 14
ZOMBIES_NUM_Y = BL_H - 17
ZOMBIES_LABEL_Y = BL_H - 7

# middle
INTRO_SCALE = 4
INTRO_Y = C_REF - 18 * INTRO_SCALE // 2 - 20
PROMPT_Y = C_REF + 16

# top-left
LINK_Y = 8

# bottom-middle
POWER_Y = 0
POWER_BAR_Y = POWER_Y + 26 + 2

HUD_MIN, HUD_MAX = -4, BR_H + 6


def ascent_for(y):
    """The ascent that puts a glyph's top at HUD y (glyph top = line top + 7 - ascent)."""
    return 7 - (TOP + y)


# ---------------------------------------------------------------- output
if os.path.exists(OUT):
    shutil.rmtree(OUT)
tex = os.path.join(OUT, "assets", NS, "textures", "font")
os.makedirs(tex)
os.makedirs(os.path.join(OUT, "assets", NS, "font"))

providers = []
advances = {}            # code point -> advance, for glyphs.json
next_single = [0xE000]   # single glyphs: from U+E000
next_set = [0xF0000]     # ASCII sets: 256 code points each, from U+F0000 (plane 15's private use area)
names = {}               # name -> code point (single) or base (set), for the Java side


def save(img, name):
    # a glyph's advance is measured to its last column with anything in it: keep the last column from being empty
    img = img.convert("RGBA")
    w, h = img.size
    if all(img.getpixel((w - 1, y))[3] == 0 for y in range(h)):
        img.putpixel((w - 1, h - 1), (0, 0, 0, 1))
    img.save(os.path.join(tex, name))
    return f"{NS}:font/{name}"


def single(name, file, img_size, height, y):
    """One glyph: the texture `file` (img_size w x h), drawn `height` tall with its top at HUD y."""
    cp = next_single[0]
    next_single[0] += 1
    providers.append({"type": "bitmap", "file": file, "height": height, "ascent": ascent_for(y), "chars": [chr(cp)]})
    w, h = img_size
    advances[cp] = int(0.5 + w * height / h) + 1
    names[name] = cp
    return cp


def glyph(name, img, height, y):
    return single(name, save(img, name.lower() + ".png"), img.size, height, y)


# ASCII: the client's own font, at a size and a height of our choosing
z = zipfile.ZipFile(CLIENT_JAR)
with z.open("assets/minecraft/textures/font/ascii.png") as f:
    ascii_png = Image.open(f).convert("RGBA")
cw = ascii_png.width // 16


def actual_width(code):
    gx, gy = (code % 16) * cw, (code // 16) * cw
    for x in range(cw - 1, -1, -1):
        for yy in range(cw):
            if ascii_png.getpixel((gx + x, gy + yy))[3] != 0:
                return x + 1
    return 0


ASCII_WIDTH = [actual_width(c) for c in range(128)]


def ascii_set(name, scale, y):
    base = next_set[0]
    next_set[0] += 0x100
    rows = ["".join(chr(base + 16 * row + col) for col in range(16)) for row in range(16)]
    providers.append({"type": "bitmap", "file": "minecraft:font/ascii.png", "height": 8 * scale, "ascent": ascent_for(y),
                      "chars": rows})
    for c in range(0x21, 0x7F):
        advances[base + c] = int(0.5 + ASCII_WIDTH[c] * scale) + 1
    names[name] = base
    return base


def text_set(name, scale, y):
    """A text set and its shadow set, one pixel lower (HudPack draws the shadow one pixel right, first)."""
    ascii_set(name, scale, y)
    ascii_set(name + "_SHADOW", scale, y + 1)


rng = random.Random(7)


def rgba(rgb, a):
    return ((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, max(0, min(255, int(round(a)))))


# ---------------------------------------------------------------- spaces
adv = {}
for i in range(8):
    adv[chr(0xF000 + i)] = -(1 << i)
    adv[chr(0xF010 + i)] = 1 << i
    advances[0xF000 + i] = -(1 << i)
    advances[0xF010 + i] = 1 << i
providers.append({"type": "space", "advances": adv})
names["NEG"], names["POS"] = 0xF000, 0xF010

# ---------------------------------------------------------------- the whole screen (drawn first, under the rest)
for i, src in enumerate(("hurt_edges_1.png", "hurt_edges_2.png")):
    # (a glyph has to fit in one page of the client's font atlas, 256 x 256: the mod's 512 x 512 ones did not, and the
    # client then took the whole title for wider than it is)
    img = Image.open(os.path.join(MOD_GUI, src)).convert("RGBA").resize((248, 248), Image.LANCZOS)
    single(f"EDGES_{i + 1}", save(img, f"edges_{i + 1}.png"), img.size, FS_SIZE, FS_Y)
glyph("WASH", Image.new("RGBA", (16, 16), (138, 0, 0, 255)), FS_SIZE, FS_Y)

# ---------------------------------------------------------------- panel (bottom-right)
px4 = save(Image.new("RGBA", (4, 4), (255, 255, 255, 255)), "px4.png")
px1 = save(Image.new("RGBA", (1, 1), (255, 255, 255, 255)), "px1.png")


def plate_image(w, h, alpha, trim):
    """A dark, slightly worn plate; a blood-red line along the top."""
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    for yy in range(h):
        for x in range(w):
            fade = 1.0 if x > 14 else 0.35 + 0.65 * x / 14          # the left end fades in
            n = rng.randint(-6, 6)
            a = int(alpha * fade) + rng.randint(-10, 10)
            img.putpixel((x, yy), (14 + n, 12 + n, 12 + n, max(0, min(255, a))))
    if trim:
        for x in range(w):
            fade = 1.0 if x > 14 else x / 14
            img.putpixel((x, 0), (150, 14, 14, int(230 * fade)))
            if rng.random() < 0.85:
                img.putpixel((x, 1), (90, 8, 8, int(150 * fade)))
    for yy in range(h):
        if img.getpixel((w - 1, yy))[3] == 0:
            img.putpixel((w - 1, yy), (0, 0, 0, 1))
    return img


plate = plate_image(W, 40, 185, True)
pd = ImageDraw.Draw(plate)
pd.rectangle((2, 2, 37, 37), outline=(110, 10, 10, 255))       # the portrait's frame round the 32x32 face at (4, 4)
pd.rectangle((3, 3, 36, 36), outline=(20, 4, 4, 255))
pd.rectangle((40, 27, 115, 34), fill=(4, 3, 3, 220))           # the health bar's sunk groove: x 40..115, y 27..34
glyph("PLATE", plate, 40, PANEL_TOP)
mate_plate = plate_image(W - 36, 12, 150, False)
for r in range(8):
    single(f"FACE_{r}", px4, (4, 4), 4, FACE_Y + 4 * r)
for s in range(MATE_ROWS):
    single(f"MATE_PLATE_{s}", save(mate_plate, "mate_plate.png"), mate_plate.size, 12, mate_top(s))
    for r in range(8):
        single(f"MATE_FACE_{s}_{r}", px1, (1, 1), 1, mate_top(s) + 2 + r)
glyph("SEGMENT", Image.new("RGBA", (2, 6), (255, 255, 255, 255)), 6, BAR_Y)

# the portrait's blood: the mod's three stages, fitted to the frame (36 x 36 at 2, 2)
for i in range(1, 4):
    img = Image.open(os.path.join(MOD_GUI, f"portrait_blood_{i}.png")).convert("RGBA").resize((36, 36), Image.NEAREST)
    glyph(f"BLOOD_{i}", img, 36, PANEL_TOP + 2)
# fresh splats with a run of blood under them, for a moment after a hit (as the mod's live blood, made up in advance)
for v in range(6):
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    shades = [(0x7A, 0x08, 0x06), (0xA3, 0x0F, 0x0A), (0xD8, 0x28, 0x1A)]
    for _ in range(2 + v % 3):
        cx, cy, r = rng.randint(5, 26), rng.randint(4, 20), rng.randint(1, 3)
        for dy in range(-r - 1, r + 2):
            for dx in range(-r - 1, r + 2):
                d = math.sqrt(dx * dx + dy * dy * 1.2) + (rng.random() - 0.5) * 0.9
                if d <= r and 0 <= cx + dx < 32 and 0 <= cy + dy < 32:
                    k = 2 if d < r * 0.45 else 1 if d < r * 0.8 else 0
                    img.putpixel((cx + dx, cy + dy), shades[k] + (240,))
        if rng.random() < 0.8:
            x, length = cx + rng.randint(-1, 1), rng.randint(4, 12)
            for yy in range(cy + r, min(31, cy + r + length)):
                img.putpixel((x, yy), (0x8E, 0x0B, 0x08, 225))
            if 0 <= x < 31 and cy + r + length < 31:
                img.putpixel((x, cy + r + length), (0xA8, 0x12, 0x0C, 255))
    glyph(f"SPLAT_{v}", img, 32, PANEL_TOP + 4)

text_set("BIG", 2, POINTS_Y)
for k in range(POPUP_STEPS):
    ascii_set(f"POPUP_{k}", 1, POPUP_Y - POPUP_RISE * k)
for s in range(MATE_ROWS):
    ascii_set(f"MATE_TEXT_{s}", 1, mate_top(s) + 2)


# ---------------------------------------------------------------- weapon card (bottom-right, over the panel)
def glow_image(half, h, rgb, alpha):
    """GameHud.glow: a band solid in the middle and fading out to both sides."""
    img = Image.new("RGBA", (2 * half, h), (0, 0, 0, 0))
    steps = 14
    for i in range(steps):
        a, b = half * i // steps, half * (i + 1) // steps
        k = 1 - i / steps
        c = rgba(rgb, 255 * alpha * k * (0.4 + 0.6 * k))
        for x in range(a, b):
            for yy in range(h):
                img.putpixel((half - 1 - x, yy), c)
                img.putpixel((half + x, yy), c)
    return img


glyph("CARD_GLOW", glow_image(W // 2, CARD_H + 2, 0x050101, 0.7), CARD_H + 2, CARD_GLOW_Y)
for side, name in ((-1, "RULE_LEFT"), (1, "RULE_RIGHT")):
    img = Image.new("RGBA", (44, 1), (0, 0, 0, 0))
    for i in range(12):
        a, b = 44 * i // 12, 44 * (i + 1) // 12
        for x in range(a, b):
            img.putpixel((43 - x if side < 0 else x, 0), (255, 255, 255, int(255 * 0.9 * (1 - i / 12))))
    glyph(name, img, 1, CARD_RULE_Y)
slash = Image.new("RGBA", (4, 12), (0, 0, 0, 0))
for row in range(12):
    slash.putpixel((3 - row // 4, row), (255, 255, 255, 230))
glyph("SLASH", slash, 12, CARD_SLASH_Y)
for wdt in range(1, 5):
    glyph(f"TICK_{wdt}", Image.new("RGBA", (wdt, 3), (255, 255, 255, 255)), 3, CARD_BAR_Y)
text_set("CARD_NAME", 1, CARD_NAME_Y)
text_set("CARD_CLIP", 2, CARD_CLIP_Y)
text_set("CARD_RESERVE", 1, CARD_RESERVE_Y)
text_set("CARD_RELOAD", 1, CARD_RELOAD_Y)

# ---------------------------------------------------------------- the middle: RELOAD prompt, round 1 intro
glyph("PROMPT_GLOW", glow_image(48, 13, 0x050101, 0.5), 13, PROMPT_Y - 3)
text_set("PROMPT", 1, PROMPT_Y)


# ---------------------------------------------------------------- bottom-left: round tally, zombies left, perks
def stroke_image(w, h, x0, y0, x1, y1):
    """RoundHud.stroke at scale 1: a 2 px wide stroke with a dark edge (white: HudPack tints it)."""
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    steps = max(1, round(max(abs(x1 - x0), abs(y1 - y0)) / 0.75))
    for edge in (1, 0):
        c = (0x3A, 0x00, 0x00, 0xB0) if edge else (255, 255, 255, 255)
        for i in range(steps + 1):
            t = i / steps
            x, yy = round(x0 + (x1 - x0) * t), round(y0 + (y1 - y0) * t)
            for px in range(x - edge, x + 2 + edge):
                for py in range(yy - edge, yy + 1 + edge):
                    if 0 <= px < w and 0 <= py < h and (edge == 0 or img.getpixel((px, py))[3] < 200):
                        img.putpixel((px, py), c)
    return img


wob = random.Random(1234)
for v in range(4):
    a, b, lean = wob.random(), wob.random(), (wob.random() - 0.5) * 3
    img = stroke_image(7, 20, 2, 1 + round(a * 2), 2 + round(lean), 18 - round(b * 2))
    glyph(f"MARK_{v}", img, 20, TALLY_Y - 1)
    single(f"MARK_BIG_{v}", f"{NS}:font/mark_{v}.png", img.size, 20 * INTRO_SCALE, INTRO_Y - INTRO_SCALE)
glyph("TALLY_SLASH", stroke_image(30, 20, 1, 16, 27, 4), 20, TALLY_Y - 1)
text_set("ROUND_NUM", 2, ROUND_NUM_Y)
text_set("ZOMBIES_NUM", 1, ZOMBIES_NUM_Y)
text_set("ZOMBIES_LABEL", 1, ZOMBIES_LABEL_Y)

PERK = 18
tile = Image.new("RGBA", (PERK, PERK), (10, 5, 5, 217))
for yy in range(5, PERK - 1):
    a = (yy - 5) / (PERK - 7) * 0.55
    for x in range(1, PERK - 1):
        r0, g0, b0, a0 = tile.getpixel((x, yy))
        tile.putpixel((x, yy), (int(r0 + (255 - r0) * a), int(g0 + (255 - g0) * a), int(b0 + (255 - b0) * a), a0))
for i in range(PERK):
    for p in ((i, 0), (i, PERK - 1), (0, i), (PERK - 1, i)):
        tile.putpixel(p, (255, 255, 255, 255))
glyph("PERK_TILE", tile, PERK, PERK_Y)
glyph("PERK_SHINE", Image.new("RGBA", (PERK - 2, PERK - 2), (255, 255, 255, 200)), PERK - 2, PERK_Y + 1)
# each perk's bottle (GameHud.PERKS order), its drink in the perk's colour
PERK_COLOURS = [0xD8302A, 0x3DCB55, 0x5FC2F0, 0xF0A030, 0xF2D94A, 0x9A5CE8, 0x8FA3B5, 0x8DB04A, 0x4A8CFF]
for i, col in enumerate(PERK_COLOURS):
    img = Image.new("RGBA", (12, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    drink = ((col >> 16) & 255, (col >> 8) & 255, col & 255, 255)
    dark = tuple(int(c * 0.55) for c in drink[:3]) + (255,)
    d.rectangle((4, 0, 7, 1), fill=(60, 60, 64, 255))           # cap
    d.rectangle((5, 2, 6, 4), fill=(170, 200, 210, 200))        # neck
    d.rectangle((2, 5, 9, 15), fill=(170, 200, 210, 120))       # glass
    d.rectangle((3, 7, 8, 14), fill=drink)                      # the drink
    d.rectangle((3, 12, 8, 14), fill=dark)
    d.rectangle((3, 9, 8, 10), fill=(240, 235, 220, 255))       # label
    d.point((4, 7), fill=(255, 255, 255, 200))                  # a glint
    glyph(f"BOTTLE_{i}", img, 16, PERK_Y + 1)
text_set("PERK_NAME", 1, PERK_NAME_Y)

# ---------------------------------------------------------------- top-left: the teleporter link
band = Image.new("RGBA", (96, 13), (0, 0, 0, 0))
for i in range(14):
    a, b = 96 * i // 14, 96 * (i + 1) // 14
    k = min(1, max(0, (14 - i) / (14 * 0.55)))
    for x in range(a, b):
        for yy in range(13):
            band.putpixel((x, yy), rgba(0x050101, 255 * 0.72 * k * k))
glyph("LINK_BAND", band, 13, LINK_Y - 3)
glyph("LINK_EDGE", Image.new("RGBA", (2, 13), (255, 255, 255, 255)), 13, LINK_Y - 3)
text_set("LINK_LABEL", 1, LINK_Y)
text_set("LINK_TIME", 1, LINK_Y)

# ---------------------------------------------------------------- bottom-middle: power-ups
for pid, src in ((1, "powerup_insta_kill.png"), (2, "powerup_double_points.png"), (3, "powerup_fire_sale.png")):
    img = Image.open(os.path.join(MOD_GUI, src)).convert("RGBA")
    single(f"POWERUP_{pid}", save(img, f"powerup_{pid}.png"), img.size, 26, POWER_Y)
glyph("POWERUP_GLOW", Image.new("RGBA", (30, 30), (0x30, 0, 0, 0x50)), 30, POWER_Y - 2)
glyph("POWERUP_SEG", Image.new("RGBA", (2, 2), (255, 255, 255, 255)), 2, POWER_BAR_Y)

# ---------------------------------------------------------------- the whole screen: burning (drawn over the blood)
# the mod's four moments of the flames (HudPack shows one and the next half over it, a new one every update) and the heat
# glow behind them, scaled down to fit a font atlas page like the blood's. (Last, so the glyphs before keep their code
# points.)
for i in range(1, 5):
    img = Image.open(os.path.join(MOD_GUI, f"fire_edges_{i}.png")).convert("RGBA").resize((248, 248), Image.LANCZOS)
    single(f"FIRE_{i}", save(img, f"fire_{i}.png"), img.size, FS_SIZE, FS_Y)
img = Image.open(os.path.join(MOD_GUI, "fire_glow.png")).convert("RGBA").resize((248, 248), Image.LANCZOS)
single("FIRE_GLOW", save(img, "fire_glow.png"), img.size, FS_SIZE, FS_Y)

with open(os.path.join(OUT, "assets", NS, "font", "hud.json"), "w", encoding="utf-8") as f:
    json.dump({"providers": providers}, f, indent=1)

# ---------------------------------------------------------------- the invisible pink boss bar
bar = os.path.join(OUT, "assets", "minecraft", "textures", "gui", "sprites", "boss_bar")
os.makedirs(bar)
for name in ("pink_background.png", "pink_progress.png"):
    Image.new("RGBA", (182, 5), (0, 0, 0, 0)).save(os.path.join(bar, name))

# ---------------------------------------------------------------- the shader
with open(os.path.join(HERE, "text.vsh"), encoding="utf-8") as f:
    vsh = f.read()


frac = ", ".join(f"vec2({ANCHORS[i][0][0]:.4f}, {ANCHORS[i][0][1]:.4f})" for i in range(8))
off = ", ".join(f"vec2({ANCHORS[i][1][0]:.4f}, {ANCHORS[i][1][1]:.4f})" for i in range(8))
subs = {
    "@ANCHOR_FRAC@": frac, "@ANCHOR_OFFSET@": off,
    "@MARK_ALPHA@": "253", "@HIDDEN@": "0x4D, 0x5A, 0x01",   # (HudPack)
    "@HUD_W@": f"{W}.0", "@HUD_TOP@": f"{LINE_TOP + TOP}.0",
    "@HUD_MIN@": f"{HUD_MIN}.0", "@HUD_MAX@": f"{HUD_MAX}.0",
    "@FS_X@": f"{FS_X}.0", "@FS_Y@": f"{FS_Y}.0", "@FS_SIZE@": f"{FS_SIZE}.0",
    "@BR_NARROW@": f"{2 * (W + MARGIN) + 182}.0", "@BL_NARROW@": f"{2 * (BL_W + CORNER) + 182}.0", "@LIFT@": f"{LIFT}.0",
}
# One shader for each way Minecraft has set up its text: 26.3 defines IS_GUI / IS_SEE_THROUGH; 26.4 dropped both and defines
# AFFECTED_BY_FOG_AND_LIGHT for lit text in the world instead. There GUI and see-through text compile the same, so the HUD
# also checks for the GUI's flat (orthographic) projection. The 26.4 one is in an overlay, which only 26.4 and later load.
OVERLAY = "mc26_4"
variants = {
    "": {"@MC@": "26.3", "@LIT@": "!defined(IS_GUI) && !defined(IS_SEE_THROUGH)", "@GUI@": "defined(IS_GUI)", "@FLAT@": ""},
    OVERLAY: {"@MC@": "26.4", "@LIT@": "defined(AFFECTED_BY_FOG_AND_LIGHT)", "@GUI@": "!defined(AFFECTED_BY_FOG_AND_LIGHT)",
              "@FLAT@": "ProjMat[2][3] == 0.0 && "},
}
for folder, own in variants.items():
    text = vsh
    for k, v in {**subs, **own}.items():
        text = text.replace(k, v)
    assert "@" not in text, "unfilled placeholder in text.vsh"
    shaders = os.path.join(OUT, folder, "assets", "minecraft", "shaders", "core")
    os.makedirs(shaders)
    with open(os.path.join(shaders, "text.vsh"), "w", encoding="utf-8", newline="\n") as f:
        f.write(text)

with open(os.path.join(OUT, "pack.mcmeta"), "w", encoding="utf-8") as f:
    # (from format 65 on, supported_formats is refused: min_format / max_format only. 97 is 26.3, 104 is 26.4 and 26.4.1)
    json.dump({"pack": {"description": "MinecraftZombies game HUD (players without the mod)",
                        "min_format": [97, 0], "max_format": 104},
               "overlays": {"entries": [{"directory": OVERLAY, "min_format": [98, 0], "max_format": 104}]}}, f, indent=1)

# ---------------------------------------------------------------- for HudPack and its test
glyphs = {"width": W, "ascii_width": ASCII_WIDTH, "names": {k: f"{v:X}" for k, v in names.items()},
          "advances": {f"{k:X}": v for k, v in sorted(advances.items())}}
for path in (os.path.join(HERE, "glyphs.json"),
             os.path.join(HERE, "..", "..", "Core", "src", "main", "resources", "hud_glyphs.json")):
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(glyphs, f, indent=1)
print("ASCII glyph widths at 8px (HudPack.ASCII_WIDTH):")
print("{" + ", ".join(str(w) for w in ASCII_WIDTH) + "}")
print(len(names), "glyphs and sets,", len(advances), "code points")
print("pack written to", OUT)
