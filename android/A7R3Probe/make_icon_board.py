"""Render an icon presentation board from the generated launcher assets."""

import os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "res")
OUT = os.path.dirname(ROOT)
INK = (18, 18, 18, 255)
PAPER = (246, 244, 236, 255)
VIOLET = (92, 26, 130, 255)
FONT_B = "C:/Windows/Fonts/ariblk.ttf"
FONT_R = "C:/Windows/Fonts/arial.ttf"

fg = Image.open(os.path.join(ROOT, "mipmap-xxxhdpi", "ic_launcher_foreground.png")).convert("RGBA")
legacy = Image.open(os.path.join(ROOT, "mipmap-xxxhdpi", "ic_launcher.png")).convert("RGBA")
rnd = Image.open(os.path.join(ROOT, "mipmap-xxxhdpi", "ic_launcher_round.png")).convert("RGBA")

W, H = 1240, 890
board = Image.new("RGBA", (W, H), PAPER)
d = ImageDraw.Draw(board)

fb = ImageFont.truetype(FONT_B, 54)
fs = ImageFont.truetype(FONT_B, 24)
fr = ImageFont.truetype(FONT_R, 22)

d.text((56, 40), "CINEPIVOT  ICON", font=fb, fill=INK)
d.rectangle([56, 110, 214, 118], fill=VIOLET)
d.text((56, 134), "VIOLET FIELD  /  TORN INK SLAB  /  SLASH BARS", font=fs, fill=INK)


def avatar(size, corner=0.24):
    plate = Image.new("RGBA", (size, size), VIOLET)
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, size - 1, size - 1],
                                           radius=int(size * corner), fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(plate, (0, 0), mask)
    art = fg.resize((size, size), Image.LANCZOS)
    out = Image.alpha_composite(out, art)
    return Image.composite(out, Image.new("RGBA", (size, size), (0, 0, 0, 0)), mask)


# row 1 : master + launcher sizes
hero = avatar(330)
board.alpha_composite(hero, (56, 200))
d.text((56, 546), "432 px master", font=fr, fill=INK)

col = 450
for size, label in ((216, "72 dp"), (144, "48 dp"), (96, "34 dp")):
    ic = avatar(size)
    top = 200 + (330 - size) // 2
    board.alpha_composite(ic, (col, top))
    d.text((col, 548), label, font=fr, fill=INK)
    col += size + 52

# row 2 : legacy, round, and the live home-screen thumbnail
d.rectangle([56, 618, 1184, 624], fill=(18, 18, 18, 60))
board.alpha_composite(legacy.resize((170, 170), Image.LANCZOS), (56, 646))
d.text((92, 826), "legacy", font=fr, fill=INK)

board.alpha_composite(rnd.resize((170, 170), Image.LANCZOS), (300, 646))
d.text((322, 826), "round", font=fr, fill=INK)

shot = os.path.join(OUT, "ui_home_icon.png")
if os.path.exists(shot):
    hs = Image.open(shot).convert("RGB")
    crop = hs.crop((648, 1148, 780, 1280)).resize((170, 170), Image.LANCZOS)
    board.alpha_composite(crop.convert("RGBA"), (544, 646))
    d.text((544, 826), "on device", font=fr, fill=INK)

board.convert("RGB").save(os.path.join(OUT, "icon_board.png"))
print("board ok")
