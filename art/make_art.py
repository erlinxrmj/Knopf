"""Erzeugt App-Icon und TV-Banner für Knopf.

Aufruf: python3 art/make_art.py <pfad-zu-inter-bold>
"""
import os
import sys

from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res")
BG = (15, 15, 15, 255)
BLUE = (10, 108, 255, 255)


def mark(size):
    """Ein runder Knopf mit Ring – das Knopf-Zeichen."""
    s = size * 4
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.ellipse([0, 0, s - 1, s - 1], fill=BLUE)
    r = s * 0.22
    c = s / 2
    d.ellipse([c - r, c - r, c + r, c + r], fill=(255, 255, 255, 255))
    return img.resize((size, size), Image.LANCZOS)


def icon(path, size):
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    m = Image.new("L", (size * 4, size * 4), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size * 4 - 1, size * 4 - 1], radius=size * 4 * 0.22, fill=255)
    img.paste(Image.new("RGBA", (size, size), BG), (0, 0), m.resize((size, size), Image.LANCZOS))
    k = mark(int(size * 0.6))
    img.alpha_composite(k, ((size - k.width) // 2, (size - k.height) // 2))
    img.save(path)


def banner(path, font_path):
    w, h = 320, 180
    img = Image.new("RGBA", (w, h), BG)
    k = mark(60)
    font = ImageFont.truetype(font_path, 46)
    tw = ImageDraw.Draw(img).textlength("Knopf", font=font)
    x = int((w - (60 + 14 + tw)) / 2)
    img.alpha_composite(k, (x, (h - 60) // 2))
    ImageDraw.Draw(img).text((x + 74, h / 2), "Knopf", font=font, fill=(255, 255, 255), anchor="lm")
    img.save(path)


if __name__ == "__main__":
    for d in ("mipmap-xhdpi", "drawable-xhdpi"):
        os.makedirs(os.path.join(ROOT, d), exist_ok=True)
    icon(os.path.join(ROOT, "mipmap-xhdpi", "ic_launcher.png"), 96)
    banner(os.path.join(ROOT, "drawable-xhdpi", "banner.png"), sys.argv[1])
    print("Bilder erstellt")
