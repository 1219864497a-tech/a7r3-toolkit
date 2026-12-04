"""CinePivot launcher icon: violet field, a crooked paper-backed ink slab with
violet slash bars cut across it, a big hand-cut star, and a tilted CP monogram.
Same collage grammar as the in-app cards (stacked plates + torn edges)."""

import math
import os
import random

from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "res")
INK = (18, 18, 18, 255)
PAPER = (246, 244, 236, 255)
VIOLET = (92, 26, 130, 255)
WHITE = (255, 255, 255, 255)
FONT = "C:/Windows/Fonts/ariblk.ttf"


def slab(cx, cy, w, h, n=9, amp=0.115, seed=11):
    """Square-boundary polygon with per-vertex radial noise: reads as a crooked
    hand-cut slab instead of a rectangle."""
    rnd = random.Random(seed)
    pts = []
    for i in range(n):
        a = -math.pi / 2 + 2 * math.pi * i / n
        c, s = math.cos(a), math.sin(a)
        m = max(abs(c), abs(s))
        px, py = c / m, s / m
        k = 1.0 + rnd.uniform(-amp, amp)
        pts.append((cx + px * w / 2.0 * k, cy + py * h / 2.0 * k))
    return pts


def star(cx, cy, r, points=6, inner=0.36, seed=5):
    rnd = random.Random(seed)
    pts = []
    for i in range(points * 2):
        a = -math.pi / 2 + math.pi * i / points
        rr = r if i % 2 == 0 else r * inner
        rr *= 1.0 + rnd.uniform(-0.20, 0.20)
        pts.append((cx + math.cos(a) * rr, cy + math.sin(a) * rr))
    return pts


def slash_bars(img, poly, cx, cy, size, s, step, width, angle, color):
    """Clip diagonal bars to the slab polygon."""
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).polygon(poly, fill=255)

    bars = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    bd = ImageDraw.Draw(bars)
    span = int(math.hypot(size, size))
    rad = math.radians(angle)
    dx, dy = math.cos(rad), math.sin(rad)
    for t in range(-span, span, step):
        ox, oy = cx + dx * t, cy + dy * t
        nx, ny = -dy * width / 2.0, dx * width / 2.0
        bd.line([(ox - nx * 2 - dy * span, oy - ny * 2 + dx * span),
                 (ox + nx * 2 + dy * span, oy + ny * 2 - dx * span)],
                fill=color, width=width)
    bars.putalpha(Image.composite(bars.getchannel("A"), Image.new("L", (size, size), 0), mask))
    return Image.alpha_composite(img, bars)


def draw_art(size, scale=1.0):
    """RGBA art on a transparent field."""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    s = size / 432.0
    cx = size / 2.0
    cy = size / 2.0 + 6 * s
    w, h = 288 * s * scale, 246 * s * scale

    # paper backing, deliberately offset from the ink slab
    back = slab(cx - 11 * s, cy + 11 * s, w + 26 * s, h + 24 * s, n=7, amp=0.135, seed=6)
    ImageDraw.Draw(img).polygon(back, fill=PAPER)

    body = slab(cx, cy, w, h, n=7, amp=0.125, seed=11)
    ImageDraw.Draw(img).polygon(body, fill=INK)

    # violet slash bars across the slab
    img = slash_bars(img, body, cx, cy, size, s,
                     step=int(46 * s), width=int(19 * s), angle=-34, color=VIOLET)

    # monogram
    glyph = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glyph)
    fs = int(100 * s * scale)
    try:
        font = ImageFont.truetype(FONT, fs)
    except OSError:
        font = ImageFont.load_default()
    gd.text((cx - 4 * s, cy - 4 * s), "CP", font=font, fill=WHITE, anchor="mm",
            stroke_width=int(4 * s * scale), stroke_fill=WHITE)
    glyph = glyph.rotate(-9, resample=Image.BICUBIC, center=(cx, cy))
    img = Image.alpha_composite(img, glyph)

    d = ImageDraw.Draw(img)

    # big star, punched over the top-right corner
    sp = star(cx + 121 * s * scale, cy - 116 * s * scale, 64 * s * scale,
              points=6, inner=0.34, seed=9)
    d.polygon(sp, fill=WHITE)
    d.line(sp + [sp[0]], fill=INK, width=max(2, int(12 * s)), joint="curve")

    # small star, bottom-left
    sp2 = star(cx - 122 * s * scale, cy + 92 * s * scale, 42 * s * scale,
               points=7, inner=0.32, seed=21)
    d.polygon(sp2, fill=PAPER)
    d.line(sp2 + [sp2[0]], fill=INK, width=max(2, int(4 * s)), joint="curve")
    return img


def legacy(size):
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    plate = Image.new("RGBA", (size, size), VIOLET)
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, size - 1, size - 1], radius=int(size * 0.20), fill=255)
    img.paste(plate, (0, 0), mask)
    art = draw_art(int(size * 1.18)).resize((size, size), Image.LANCZOS)
    return Image.alpha_composite(img, art)


def round_icon(size):
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    plate = Image.new("RGBA", (size, size), VIOLET)
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, size - 1, size - 1], fill=255)
    img.paste(plate, (0, 0), mask)
    art = draw_art(int(size * 1.10)).resize((size, size), Image.LANCZOS)
    clip = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    clip.paste(art, (0, 0), mask)
    return Image.alpha_composite(img, clip)


DPI = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}

for name, f in DPI.items():
    folder = os.path.join(ROOT, "mipmap-" + name)
    os.makedirs(folder, exist_ok=True)
    draw_art(int(108 * f)).save(os.path.join(folder, "ic_launcher_foreground.png"))
    legacy(int(48 * f)).save(os.path.join(folder, "ic_launcher.png"))
    round_icon(int(48 * f)).save(os.path.join(folder, "ic_launcher_round.png"))
    print(name, int(108 * f), int(48 * f))

draw_art(432).save(os.path.join(os.path.dirname(ROOT), "icon_preview.png"))

comp = Image.new("RGBA", (432, 432), VIOLET)
comp.alpha_composite(draw_art(432))
comp.save(os.path.join(os.path.dirname(ROOT), "icon_preview_violet.png"))
print("ok")
