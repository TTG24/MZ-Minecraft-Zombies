"""Builds the "nomod-hud" resource pack: the bottom-right player panel for players WITHOUT the MZ-Movement mod.

The server (MinecraftZombies' HudPack.java) shows each such player a pink boss bar whose title is the whole panel, made of
this pack's font glyphs. The pack's core text shader (text.vsh) moves that title from the top-middle of the screen to the
bottom-right corner, and the pack makes the pink boss bar itself invisible.

    python make_hud_pack.py <output folder> [path to the 26.3 client jar]

Every number shared with HudPack.java is marked "(HudPack)": keep the two in step. The ASCII advance table HudPack needs
is printed at the end.
"""
import json
import os
import random
import shutil
import sys
import zipfile

from PIL import Image, ImageDraw

OUT = sys.argv[1]
CLIENT_JAR = sys.argv[2] if len(sys.argv) > 2 else os.path.expanduser("~/.gradle/caches/fabric-loom/26.3/minecraft-client.jar")
NS = "mzhud"

# ---------------------------------------------------------------- layout (HudPack)
W, H = 150, 82              # the panel's size (GUI pixels); HudPack pads the title to exactly W
TOP = 8                     # HUD y 0 is this far below the title's top (keeps every ascent <= its height)
LINE_TOP = 3                # the first boss bar's title is drawn at y = 3
MARGIN_RIGHT, MARGIN_BOTTOM = 4, 4
PANEL_TOP = 42              # main panel: y 42..82
MATE_ROWS = 3               # teammates shown, bottom-up above the panel, 14 apart
MATE_PITCH = 14


def ascent_for(y):
    """The ascent that puts a glyph's top at HUD y (glyph top = line top + 7 - ascent)."""
    return 7 - (TOP + y)


# ---------------------------------------------------------------- code points (HudPack)
FACE = 0xE000           # + row (0..7): the portrait's 4x4 pixels
MATE_FACE = 0xE010      # + 8 * slot + row: teammates' 1x1 face pixels
PLATE = 0xE040
MATE_PLATE = 0xE041     # + slot
SEGMENT = 0xE050        # a 2x6 health bar segment
BIG = 0xE100            # + ASCII code: points, double size
BIG_SHADOW = 0xE200     # + ASCII code: the points' shadow, 1 lower
POPUP = 0xE300          # + ASCII code: "+50" next to the points
MATE_TEXT = 0xE400      # + 0x100 * slot + ASCII code: teammate name and points
NEG = 0xF000            # + i: advance -(1 << i), i 0..7
POS = 0xF010            # + i: advance +(1 << i)

# HUD y of each piece (HudPack places x)
FACE_Y = PANEL_TOP + 4                  # 46: 8 rows of 4
POINTS_Y = PANEL_TOP + 5                # 47
POPUP_Y = PANEL_TOP + 9                 # 51
BAR_Y = PANEL_TOP + 28                  # 70


def mate_top(slot):
    return PANEL_TOP - MATE_PITCH * (slot + 1)


# ---------------------------------------------------------------- output
if os.path.exists(OUT):
    shutil.rmtree(OUT)
tex = os.path.join(OUT, "assets", NS, "textures", "font")
os.makedirs(tex)
os.makedirs(os.path.join(OUT, "assets", NS, "font"))


def save(img, name):
    img.save(os.path.join(tex, name))
    return f"{NS}:font/{name}"


def square(size):
    return save(Image.new("RGBA", (size, size), (255, 255, 255, 255)), f"px{size}.png")


px4 = square(4)
px1 = square(1)
segment = save(Image.new("RGBA", (2, 6), (255, 255, 255, 255)), "segment.png")

rng = random.Random(7)


def plate_image(w, h, alpha, trim):
    """A dark, slightly worn plate; a blood-red line along the top."""
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for y in range(h):
        for x in range(w):
            fade = 1.0 if x > 14 else 0.35 + 0.65 * x / 14          # the left end fades in
            n = rng.randint(-6, 6)
            a = int(alpha * fade) + rng.randint(-10, 10)
            img.putpixel((x, y), (14 + n, 12 + n, 12 + n, max(0, min(255, a))))
    if trim:
        for x in range(w):
            fade = 1.0 if x > 14 else x / 14
            img.putpixel((x, 0), (150, 14, 14, int(230 * fade)))
            if rng.random() < 0.85:
                img.putpixel((x, 1), (90, 8, 8, int(150 * fade)))
    # the last column must not be empty: the glyph's advance is measured to its last non-empty column
    for y in range(h):
        if img.getpixel((w - 1, y))[3] == 0:
            img.putpixel((w - 1, y), (0, 0, 0, 1))
    return img


plate = plate_image(W, 40, 185, True)
pd = ImageDraw.Draw(plate)
# the portrait's frame: a dark red border round the 32x32 face at (4, 4)
pd.rectangle((2, 2, 37, 37), outline=(110, 10, 10, 255))
pd.rectangle((3, 3, 36, 36), outline=(20, 4, 4, 255))
# the health bar's sunk groove: x 40..115, y 27..34
pd.rectangle((40, 27, 115, 34), fill=(4, 3, 3, 220))
plate_file = save(plate, "plate.png")
mate_file = save(plate_image(W - 36, 12, 150, False), "mate_plate.png")

providers = []

# spaces
adv = {}
for i in range(8):
    adv[chr(NEG + i)] = -(1 << i)
    adv[chr(POS + i)] = 1 << i
providers.append({"type": "space", "advances": adv})


def bitmap(file, height, y, chars):
    providers.append({"type": "bitmap", "file": file, "height": height, "ascent": ascent_for(y), "chars": chars})


bitmap(plate_file, 40, PANEL_TOP, [chr(PLATE)])
for r in range(8):
    bitmap(px4, 4, FACE_Y + 4 * r, [chr(FACE + r)])
for s in range(MATE_ROWS):
    bitmap(mate_file, 12, mate_top(s), [chr(MATE_PLATE + s)])
    for r in range(8):
        bitmap(px1, 1, mate_top(s) + 2 + r, [chr(MATE_FACE + 8 * s + r)])
bitmap(segment, 6, BAR_Y, [chr(SEGMENT)])


def ascii_grid(base):
    return ["".join(chr(base + 16 * row + col) for col in range(16)) for row in range(16)]


bitmap("minecraft:font/ascii.png", 16, POINTS_Y, ascii_grid(BIG))
bitmap("minecraft:font/ascii.png", 16, POINTS_Y + 1, ascii_grid(BIG_SHADOW))
bitmap("minecraft:font/ascii.png", 8, POPUP_Y, ascii_grid(POPUP))
for s in range(MATE_ROWS):
    bitmap("minecraft:font/ascii.png", 8, mate_top(s) + 2, ascii_grid(MATE_TEXT + 0x100 * s))

with open(os.path.join(OUT, "assets", NS, "font", "hud.json"), "w", encoding="utf-8") as f:
    json.dump({"providers": providers}, f, indent=1)

# ---------------------------------------------------------------- the invisible pink boss bar
bar = os.path.join(OUT, "assets", "minecraft", "textures", "gui", "sprites", "boss_bar")
os.makedirs(bar)
for name in ("pink_background.png", "pink_progress.png"):
    Image.new("RGBA", (182, 5), (0, 0, 0, 0)).save(os.path.join(bar, name))

# ---------------------------------------------------------------- the shader
here = os.path.dirname(os.path.abspath(__file__))
shaders = os.path.join(OUT, "assets", "minecraft", "shaders", "core")
os.makedirs(shaders)
with open(os.path.join(here, "text.vsh"), encoding="utf-8") as f:
    vsh = f.read()
vsh = (vsh.replace("@HUD_SHIFT_X@", f"{-(W // 2) - MARGIN_RIGHT}.0")
       .replace("@HUD_SHIFT_Y@", f"{-(LINE_TOP + TOP + H + MARGIN_BOTTOM)}.0")
       .replace("@HUD_NARROW@", f"{2 * (W + MARGIN_RIGHT) + 182}.0")   # the panel would reach the 182-wide hotbar
       .replace("@HUD_LIFT@", "46.0")                                    # above the hotbar, hearts/hunger and air rows
       .replace("@HUD_BAND_TOP@", f"{LINE_TOP + TOP - 2}.0")
       .replace("@HUD_BAND_BOTTOM@", f"{LINE_TOP + TOP + H + 2}.0"))
with open(os.path.join(shaders, "text.vsh"), "w", encoding="utf-8", newline="\n") as f:
    f.write(vsh)

with open(os.path.join(OUT, "pack.mcmeta"), "w", encoding="utf-8") as f:
    # (from format 65 on, supported_formats is refused: min_format / max_format only)
    json.dump({"pack": {"description": "MinecraftZombies player panel (players without the mod)",
                        "min_format": [97, 0], "max_format": [97, 1]}}, f, indent=1)

# ---------------------------------------------------------------- ASCII advances for HudPack
z = zipfile.ZipFile(CLIENT_JAR)
with z.open("assets/minecraft/textures/font/ascii.png") as f:
    ascii_png = Image.open(f).convert("RGBA")
cw = ascii_png.width // 16


def actual_width(code):
    gx, gy = (code % 16) * cw, (code // 16) * cw
    for x in range(cw - 1, -1, -1):
        for y in range(cw):
            if ascii_png.getpixel((gx + x, gy + y))[3] != 0:
                return x + 1
    return 0


widths = [actual_width(c) for c in range(128)]
print("ASCII glyph widths at 8px (HudPack.ASCII_WIDTH):")
print("{" + ", ".join(str(w) for w in widths) + "}")
print("pack written to", OUT)
