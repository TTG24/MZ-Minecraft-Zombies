"""The sprite left where a power-up was picked up (font mz:pickup, PowerUpPickupFx in the plugin).

Each power-up gets FRAMES frames of a 64 x 64 sprite, drawn here, in the dark zombie style of the rest of the pack (a dark
outline round everything so it reads against any wall, a coloured glow, blood red, rot green and fire):

  nuke           a fireball that rises into a mushroom cloud, its fire cooling into dark smoke
  insta_kill     a bone skull with glowing red eyes, cracking, red mist rising off it
  double_points  "x2" in old gold, a shine sweeping across it, a blood-red glow
  max_ammo       a burst of brass rounds flying out from a flash
  carpenter      a hammer swinging down onto a nail, sparks and splinters on the hit
  fire_sale      a green-gold "$" in flames

The plugin shows them on a text display (one glyph a frame, swapped every few ticks while the display rises, grows and
fades out), so players without the client mod see them too; players without the server pack see nothing.

Writes, next to this script (or under the pack folders given on the command line):
  assets/mz/textures/font/pickup.png   the sheet: a row per power-up (ROWS order), FRAMES frames a row
  assets/mz/font/pickup.json           the font: row r, frame c is U+E100 + 16 r + c
and, with --preview <file>, an enlarged sheet on a grey background to look at.

Run:  python make_powerup_pickup_fx.py [pack dir ...] [--preview preview.png]     (needs Pillow and numpy)
ROWS, FRAMES and the code points must match PowerUpPickupFx.
"""
import json
import math
import os
import random
import sys

from PIL import Image, ImageChops, ImageDraw, ImageFilter

CELL = 64          # pixels a frame in the sheet
SS = 4             # drawn this many times bigger, then scaled down (smooth edges)
FRAMES = 6
ROWS = ["nuke", "insta_kill", "double_points", "max_ammo", "carpenter", "fire_sale"]
FIRST = 0xE100     # row r, frame c: FIRST + 16 r + c
GLYPH_HEIGHT = 32  # in font pixels: 0.8 block on a text display at scale 1
GLYPH_ASCENT = 19  # centres the glyph on the text line

W = CELL * SS
OUTLINE = (14, 8, 8, 255)


def rgba(hexcode, a=255):
    hexcode = hexcode.lstrip("#")
    return tuple(int(hexcode[i:i + 2], 16) for i in (0, 2, 4)) + (a,)


def layer():
    return Image.new("RGBA", (W, W), (0, 0, 0, 0))


def px(v):
    """A size in sprite pixels (0..64) to canvas pixels."""
    return v * SS


def outlined(img, width=2.0, color=OUTLINE):
    """The picture over a dark outline round its shape (alpha dilated by `width` sprite pixels)."""
    a = img.getchannel("A").point(lambda v: 255 if v > 40 else 0)
    size = int(px(width)) * 2 + 1
    grown = a.filter(ImageFilter.MaxFilter(size))
    out = Image.new("RGBA", img.size, color[:3] + (0,))
    out.putalpha(grown.point(lambda v: v * color[3] // 255))
    out.alpha_composite(img)
    return out


def glow(img, radius, color, strength=1.0):
    """A soft coloured glow round the picture's shape (under it)."""
    a = img.getchannel("A").filter(ImageFilter.GaussianBlur(px(radius)))
    a = a.point(lambda v: min(255, int(v * 1.8 * strength)))
    g = Image.new("RGBA", img.size, color[:3] + (0,))
    g.putalpha(ImageChops.multiply(a, Image.new("L", img.size, color[3])))
    return g


def stack(*layers):
    out = layer()
    for l in layers:
        out.alpha_composite(l)
    return out


def stroke(draw, points, width, fill):
    """A thick line through the points (sprite pixels), with round ends and joints."""
    pts = [(px(x), px(y)) for x, y in points]
    draw.line(pts, fill=fill, width=int(px(width)), joint="curve")
    r = px(width) / 2
    for x, y in (pts[0], pts[-1]):
        draw.ellipse((x - r, y - r, x + r, y + r), fill=fill)


def arc_points(cx, cy, r, a0, a1, n=40, ry=None):
    """Points on an arc (sprite pixels; angles in degrees, counterclockwise with y up)."""
    ry = r if ry is None else ry
    return [(cx + r * math.cos(math.radians(a0 + (a1 - a0) * i / n)),
             cy - ry * math.sin(math.radians(a0 + (a1 - a0) * i / n))) for i in range(n + 1)]


def circle(draw, cx, cy, r, fill):
    draw.ellipse((px(cx - r), px(cy - r), px(cx + r), px(cy + r)), fill=fill)


def flash_burst(t, color, rays=10, seed=1, core=True):
    """A star of light from the middle: big and bright at t = 0, gone by t = 0.5."""
    img = layer()
    if t >= 0.5:
        return img
    k = 1 - t / 0.5
    d = ImageDraw.Draw(img)
    rnd = random.Random(seed)
    for i in range(rays):
        a = i * 2 * math.pi / rays + rnd.uniform(-0.15, 0.15)
        length = (14 + 14 * (1 - k)) * rnd.uniform(0.8, 1.15)
        w = 3.2 * k + 0.6
        tip = (32 + math.cos(a) * length, 32 + math.sin(a) * length)
        side = (math.cos(a + math.pi / 2) * w, math.sin(a + math.pi / 2) * w)
        poly = [(px(32 + side[0]), px(32 + side[1])), (px(tip[0]), px(tip[1])), (px(32 - side[0]), px(32 - side[1]))]
        d.polygon(poly, fill=color[:3] + (int(220 * k),))
    if core:
        circle(d, 32, 32, 9 * k + 2, (255, 240, 200, int(255 * k)))
    return stack(glow(img, 4, color, k), img)


def smoke_wisps(t, seed, color=(40, 34, 34), count=5, top=6, spread=18):
    """Dark wisps drifting up and fading (t: 0..1)."""
    img = layer()
    d = ImageDraw.Draw(img)
    rnd = random.Random(seed)
    for i in range(count):
        x0 = 32 + rnd.uniform(-spread, spread)
        y0 = 40 + rnd.uniform(-6, 6)
        rise = (y0 - top) * (0.25 + 0.75 * t) * rnd.uniform(0.6, 1.0)
        r = 2.5 + 4 * t * rnd.uniform(0.7, 1.3)
        a = int(170 * (1 - t) * rnd.uniform(0.6, 1.0))
        circle(d, x0 + math.sin(t * 3 + i) * 2, y0 - rise, r, color + (a,))
    return img.filter(ImageFilter.GaussianBlur(px(0.8)))


# ------------------------------------------------------------------------------------------------------------- nuke

def nuke(f):
    t = f / (FRAMES - 1)
    if f == 0:
        # the fireball
        img = layer()
        d = ImageDraw.Draw(img)
        circle(d, 32, 40, 13, rgba("ff7a1a"))
        circle(d, 32, 40, 9, rgba("ffd24a"))
        circle(d, 31, 38, 5, rgba("fff6d8"))
        return stack(flash_burst(0.1, rgba("ff9a30"), 12, 3), glow(img, 5, rgba("ff5a10")), outlined(img, 1.5))
    rnd = random.Random(7)
    grow = 0.5 + 0.38 * min(1, t * 1.6)
    cap_y = 44 - 22 * min(1, 0.35 + t)      # the cap rises
    smoke = layer()
    fire = layer()
    ds, df = ImageDraw.Draw(smoke), ImageDraw.Draw(fire)
    # dust ring on the ground
    ds.ellipse((px(32 - 22 * grow), px(54), px(32 + 22 * grow), px(61)), fill=rgba("3a2c26"))
    # the stem: dark smoke round a fire core, wider at the foot
    for i in range(14):
        y = 57 - (57 - cap_y) * i / 13
        w = (7.5 - 3 * i / 13) * grow
        circle(ds, 32 + rnd.uniform(-0.7, 0.7), y, w, rgba("4a3a32"))
        circle(df, 32, y, w * 0.45, rgba("ff6a18", int(230 * (1 - 0.6 * t))))
    # the cap: billows, a ring of them round a hot middle
    billows = [(-14, 0, 9), (14, 0, 9), (-7, -6, 10), (7, -6, 10), (0, -9, 10), (-17, 5, 6), (17, 5, 6), (0, 2, 11)]
    for bx, by, br in billows:
        circle(ds, 32 + bx * grow, cap_y + by * grow, br * grow, rgba("564238"))
    heat = 1 - 0.8 * t  # cooling: yellow -> orange -> dull red
    core = (255, int(110 + 120 * heat), int(30 + 60 * heat), int(255 * (0.45 + 0.55 * heat)))
    for bx, by, br in billows[:5] + [(0, 2, 11)]:
        circle(df, 32 + bx * grow * 0.75, cap_y + by * grow * 0.8 + 1, br * grow * 0.55, core)
    circle(df, 32, cap_y, 6 * grow, (255, 240, 180, int(220 * heat)))
    fire = fire.filter(ImageFilter.GaussianBlur(px(1.2)))
    body = stack(smoke, fire)
    return stack(glow(body, 4, rgba("ff4a10", 200), 0.4 + 0.6 * heat), outlined(body, 1.5),
                 smoke_wisps(t, 11, count=6, top=2, spread=20))


# ------------------------------------------------------------------------------------------------------- insta_kill

def skull(eye_glow, cracks):
    img = layer()
    d = ImageDraw.Draw(img)
    bone, shade = rgba("ddd3bd"), rgba("a89c84")
    # cranium and cheeks
    circle(d, 32, 28, 17, bone)
    d.rounded_rectangle((px(20), px(30), px(44), px(46)), radius=px(6), fill=bone)
    # jaw
    d.rounded_rectangle((px(23), px(43), px(41), px(53)), radius=px(4), fill=bone)
    d.rectangle((px(23), px(43), px(41), px(45)), fill=shade)
    # teeth
    for x in range(25, 41, 3):
        d.line((px(x), px(45), px(x), px(52)), fill=OUTLINE, width=int(px(0.9)))
    # eye sockets and nose
    for ex in (25, 39):
        d.ellipse((px(ex - 5.5), px(29), px(ex + 5.5), px(39)), fill=OUTLINE)
    d.polygon([(px(32), px(38)), (px(29.5), px(43)), (px(34.5), px(43))], fill=OUTLINE)
    # cracks
    if cracks > 0:
        n = int(cracks)
        paths = [[(30, 11), (28, 16), (31, 19), (29, 24)], [(41, 14), (38, 18), (40, 22)], [(19, 24), (23, 26), (22, 30)]]
        for p in paths[:n]:
            d.line([(px(x), px(y)) for x, y in p], fill=OUTLINE, width=int(px(1.0)), joint="curve")
    eyes = layer()
    de = ImageDraw.Draw(eyes)
    for ex in (25, 39):
        circle(de, ex, 34, 2.6, (255, 40, 30, int(255 * eye_glow)))
        circle(de, ex, 34, 1.2, (255, 200, 170, int(255 * eye_glow)))
    return img, eyes


def insta_kill(f):
    t = f / (FRAMES - 1)
    pulse = [1.0, 1.0, 0.55, 1.0, 0.7, 0.9][f]
    img, eyes = skull(pulse, min(3, f))
    body = outlined(img, 1.8)
    red_mist = smoke_wisps(t, 21, color=(150, 10, 10), count=6, top=4, spread=16)
    return stack(flash_burst(t, rgba("ff2010"), 9, 5), glow(img, 4, rgba("b00000", 220), 0.6 + 0.4 * pulse), body,
                 glow(eyes, 2.5, rgba("ff2000"), pulse), eyes, red_mist)


# ---------------------------------------------------------------------------------------------------- double_points

def x2_shape():
    img = layer()
    d = ImageDraw.Draw(img)
    gold = rgba("d9a520")
    # the x
    stroke(d, [(9, 26), (25, 46)], 6.5, gold)
    stroke(d, [(25, 26), (9, 46)], 6.5, gold)
    # the 2: over the top, down to the bottom left, along the foot
    top = arc_points(43, 23, 9, 165, -35, 30)
    stroke(d, top + [(34.5, 49), (53, 49)], 6.5, gold)
    return img


def double_points(f):
    t = f / (FRAMES - 1)
    shape = x2_shape()
    # a shine sweeping across, a band of light from bottom-left to top-right
    shine = layer()
    ds = ImageDraw.Draw(shine)
    c = -20 + 100 * t
    ds.polygon([(px(c), px(64)), (px(c + 10), px(64)), (px(c + 34), px(0)), (px(c + 24), px(0))], fill=(255, 250, 220, 210))
    shine = ImageChops.multiply(shine, Image.merge("RGBA", (shape.getchannel("A"),) * 4))
    darker = layer()
    darker.paste(rgba("8a5a10", 120), (0, int(px(36)), W, W))
    darker = ImageChops.multiply(darker, Image.merge("RGBA", (shape.getchannel("A"),) * 4))
    pulse = 0.6 + 0.4 * math.cos(t * math.pi * 2)
    body = stack(outlined(shape, 2.2), darker, shine)
    return stack(flash_burst(t, rgba("ffb020"), 10, 9, core=False), glow(shape, 5, rgba("9a0000", 230), pulse), body,
                 smoke_wisps(t, 31, count=4, top=8))


# --------------------------------------------------------------------------------------------------------- max_ammo

def bullet(angle, dist, length=13, width=5):
    """A round pointing out from the middle, `dist` sprite pixels out."""
    img = layer()
    d = ImageDraw.Draw(img)
    ca, sa = math.cos(angle), math.sin(angle)

    def at(u, v):  # u along the round, v across it
        return (px(32 + ca * (dist + u) - sa * v), px(32 + sa * (dist + u) + ca * v))

    case = [at(0, -width / 2), at(length * 0.62, -width / 2), at(length * 0.62, width / 2), at(0, width / 2)]
    d.polygon(case, fill=rgba("c8913a"))
    d.polygon([at(0, -width / 2), at(length * 0.62, -width / 2), at(length * 0.62, -width / 6), at(0, -width / 6)], fill=rgba("eec46a"))
    tip = [at(length * 0.62, -width / 2), at(length * 0.85, -width / 2.4), at(length, 0), at(length * 0.85, width / 2.4),
           at(length * 0.62, width / 2)]
    d.polygon(tip, fill=rgba("b0603a"))
    d.polygon([at(-1.2, -width / 2 - 0.6), at(0, -width / 2 - 0.6), at(0, width / 2 + 0.6), at(-1.2, width / 2 + 0.6)],
              fill=rgba("8a6224"))
    return img


def max_ammo(f):
    t = f / (FRAMES - 1)
    rounds = layer()
    count = 8
    for i in range(count):
        a = i * 2 * math.pi / count + math.pi / 8 + t * 0.35
        rounds.alpha_composite(bullet(a, 4 + 15 * math.sqrt(t) + (i % 2) * 2))
    burst = flash_burst(min(0.45, t * 0.6), rgba("ff7a20"), 12, 13)
    # an ammo box in the middle while the rounds fly out of it
    box = layer()
    if t < 0.7:
        d = ImageDraw.Draw(box)
        s = 8 * (1 - t / 0.7) + 2
        d.rectangle((px(32 - s), px(32 - s * 0.7), px(32 + s), px(32 + s * 0.7)), fill=rgba("3d4a26"))
        d.rectangle((px(32 - s), px(32 - s * 0.7), px(32 + s), px(32 - s * 0.35)), fill=rgba("56662f"))
    body = stack(box, rounds)
    return stack(burst, glow(body, 3, rgba("c03000", 200), 1 - 0.5 * t), outlined(body, 1.6),
                 smoke_wisps(t, 41, count=5, top=6))


# -------------------------------------------------------------------------------------------------------- carpenter

def hammer(angle):
    """The hammer turning about its grip end (bottom right), angle 0 = head down on the nail at the left."""
    img = layer()
    d = ImageDraw.Draw(img)
    gx, gy = 48, 52          # the grip
    ca, sa = math.cos(angle), math.sin(angle)

    def at(u, v):  # u from the grip towards the head, v across
        bx, by = -0.78 * u, -0.62 * u      # the handle runs up and left from the grip
        nx, ny = 0.62 * v, -0.78 * v
        x, y = bx + nx, by + ny
        return (px(gx + x * ca - y * sa), px(gy + x * sa + y * ca))

    d.polygon([at(0, -2.4), at(30, -2.0), at(30, 2.0), at(0, 2.4)], fill=rgba("7a4a24"))
    d.polygon([at(0, -2.4), at(30, -2.0), at(30, -0.6), at(0, -0.8)], fill=rgba("9c6634"))
    d.polygon([at(0, -2.6), at(7, -2.6), at(7, 2.6), at(0, 2.6)], fill=rgba("3a2416"))   # grip wrap
    # the head: face down (the -v side), claw up
    d.polygon([at(27, -9), at(36, -9), at(36, 5), at(27, 5)], fill=rgba("6e747a"))
    d.polygon([at(27, -9), at(36, -9), at(36, -6.5), at(27, -6.5)], fill=rgba("a8b0b6"))
    d.polygon([at(28, 5), at(35, 5), at(37, 12), at(33.5, 8.5), at(30.5, 12)], fill=rgba("5a6066"))
    return img


def carpenter(f):
    t = f / (FRAMES - 1)
    swing = [0.95, 0.5, 0.0, 0.0, 0.08, 0.15][f]       # radians up from the strike
    img = hammer(swing)
    plank = layer()
    d = ImageDraw.Draw(plank)
    d.rectangle((px(6), px(50), px(40), px(57)), fill=rgba("6b4426"))
    d.line((px(6), px(53), px(40), px(53)), fill=rgba("4e301a"), width=int(px(0.8)))
    sparks = layer()
    if f >= 2:
        k = (f - 2) / 3
        ds = ImageDraw.Draw(sparks)
        rnd = random.Random(51)
        for i in range(9):
            a = math.radians(rnd.uniform(200, 340))
            r = 4 + 14 * k * rnd.uniform(0.6, 1.2)
            x, y = 17 + math.cos(a) * r, 47 + math.sin(a) * r * 0.8
            c = (255, 200, 90, int(255 * (1 - k * 0.8))) if i % 3 else (150, 100, 60, int(255 * (1 - k * 0.6)))
            circle(ds, x, y, 1.6 - 0.8 * k, c)
    body = stack(plank, img)
    return stack(flash_burst(0.15 if f == 2 else 1, rgba("ffc060"), 8, 17), glow(body, 3, rgba("a02000", 200), 0.7),
                 outlined(body, 1.6), glow(sparks, 1.5, rgba("ff8020")), sparks,
                 smoke_wisps((f - 2) / 3, 61, count=3, top=20) if f >= 2 else layer())


# -------------------------------------------------------------------------------------------------------- fire_sale

def dollar():
    img = layer()
    d = ImageDraw.Draw(img)
    green = rgba("5fb23a")
    # the S: the top bowl round to the left, across, the bottom bowl round to the right
    s = arc_points(32, 23, 9, 40, 270, 30) + arc_points(32, 41, 9, 90, -140, 30)
    stroke(d, s, 5.5, green)
    stroke(d, [(32, 8), (32, 56)], 3.6, green)
    return img


def flames(f, seed):
    img = layer()
    d = ImageDraw.Draw(img)
    rnd = random.Random(seed * 100 + f)
    for layer_i, (col, scale) in enumerate(((rgba("8a0e00"), 1.0), (rgba("e0400a"), 0.78), (rgba("ffb020"), 0.5))):
        for i in range(7):
            x = 10 + i * 7.3 + rnd.uniform(-1.5, 1.5)
            h = (16 + 18 * math.sin(i * 1.7 + f * 1.3) ** 2) * scale * rnd.uniform(0.85, 1.1)
            w = 6.5 * scale + 1
            base = 58
            tipx = x + rnd.uniform(-3, 3)
            d.polygon([(px(x - w), px(base)), (px(x - w * 0.6), px(base - h * 0.5)), (px(tipx), px(base - h)),
                       (px(x + w * 0.6), px(base - h * 0.5)), (px(x + w), px(base))], fill=col)
    return img.filter(ImageFilter.GaussianBlur(px(0.6)))


def fire_sale(f):
    t = f / (FRAMES - 1)
    fire = flames(f, 3)
    sign = dollar()
    shine = layer()
    ImageDraw.Draw(shine).rectangle((0, 0, W, int(px(30))), fill=(230, 255, 160, 110))
    shine = ImageChops.multiply(shine, Image.merge("RGBA", (sign.getchannel("A"),) * 4))
    return stack(flash_burst(t, rgba("ff6a10"), 10, 19), glow(fire, 4, rgba("ff3000", 200)), fire,
                 glow(sign, 3, rgba("2a8a10", 230)), outlined(stack(sign, shine), 2.0), smoke_wisps(t, 71, count=5, top=2))


DRAW = {"nuke": nuke, "insta_kill": insta_kill, "double_points": double_points, "max_ammo": max_ammo,
        "carpenter": carpenter, "fire_sale": fire_sale}


def sheet():
    out = Image.new("RGBA", (CELL * FRAMES, CELL * len(ROWS)), (0, 0, 0, 0))
    for r, name in enumerate(ROWS):
        for c in range(FRAMES):
            frame = DRAW[name](c).resize((CELL, CELL), Image.LANCZOS)
            out.alpha_composite(frame, (c * CELL, r * CELL))
            # Minecraft makes a bitmap glyph as wide as its rightmost pixel that isn't fully clear: one all but invisible
            # pixel at the right edge keeps every frame the full width, so frames don't jump sideways when swapped
            x, y = c * CELL + CELL - 1, r * CELL + CELL - 1
            if out.getpixel((x, y))[3] == 0:
                out.putpixel((x, y), (0, 0, 0, 1))
    return out


def font_json():
    chars = ["".join(chr(FIRST + 16 * r + c) for c in range(FRAMES)) for r in range(len(ROWS))]
    return {"providers": [{"type": "bitmap", "file": "mz:font/pickup.png", "height": GLYPH_HEIGHT, "ascent": GLYPH_ASCENT,
                           "chars": chars}]}


def main(argv):
    preview = None
    if "--preview" in argv:
        i = argv.index("--preview")
        preview = argv[i + 1]
        argv = argv[:i] + argv[i + 2:]
    packs = argv or [os.path.dirname(os.path.abspath(__file__))]
    img = sheet()
    for pack in packs:
        tex = os.path.join(pack, "assets", "mz", "textures", "font", "pickup.png")
        fnt = os.path.join(pack, "assets", "mz", "font", "pickup.json")
        os.makedirs(os.path.dirname(tex), exist_ok=True)
        os.makedirs(os.path.dirname(fnt), exist_ok=True)
        img.save(tex, optimize=True)
        with open(fnt, "w", encoding="utf-8", newline="\n") as fh:
            json.dump(font_json(), fh, indent=2)
            fh.write("\n")
        print("wrote", tex, "and", fnt)
    if preview:
        big = img.resize((img.width * 3, img.height * 3), Image.NEAREST)
        bg = Image.new("RGBA", big.size, (96, 100, 104, 255))
        bg.alpha_composite(big)
        bg.convert("RGB").save(preview)
        print("preview", preview)


if __name__ == "__main__":
    main(sys.argv[1:])
