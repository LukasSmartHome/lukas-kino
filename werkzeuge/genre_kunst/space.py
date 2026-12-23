#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Bilder der Kategorie „Space“ (Claude, Konto B, 23.12.2026, Wunsch Lukas: Weltraum als eigene Kategorie, nicht im Cartoon-Stil).

Übersetzt und startet space.c (Szene wird komplett berechnet, keine fremden Bilder) und schreibt
  BILDER/kachel/space.jpg  1000 x 1500 mit Namen, BILDER/breit/space.jpg  1920 x 1080 ohne Schrift, Motiv oben rechts
Danach wie alle anderen: genre_bilder_hochladen.py BILDER --los

Aufruf: python3 space.py [BILDER]      Braucht: gcc, Pillow, die Schrift ../../lg/web/fonts/InterTight.ttf
"""
import os
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw, ImageFont

HIER = os.path.dirname(os.path.abspath(__file__))
SCHRIFT = os.path.join(HIER, "..", "..", "lg", "web", "fonts", "InterTight.ttf")


def main():
    ordner = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HIER, "bilder")
    for u in ("kachel", "breit"):
        os.makedirs(os.path.join(ordner, u), exist_ok=True)
    with tempfile.TemporaryDirectory() as t:
        prog = os.path.join(t, "space")
        subprocess.run(["gcc", "-O3", "-ffast-math", "-fopenmp", os.path.join(HIER, "space.c"), "-o", prog, "-lm"], check=True)
        for art in ("kachel", "breit"):
            subprocess.run([prog, art, os.path.join(t, art + ".ppm")], check=True)
        k = Image.open(os.path.join(t, "kachel.ppm")).convert("RGB")
        # unten dunkler Verlauf und der Name – Maße wie in genre_kunst.py
        v = Image.new("L", (1, 1500), 0)
        for y in range(1500):
            q = max(0.0, min(1.0, (y - 1090) / 290.0))
            v.putpixel((0, y), int(225 * (q * q * (3 - 2 * q))))
        k.paste(Image.new("RGB", k.size, (6, 6, 9)), (0, 0), v.resize(k.size))
        d = ImageDraw.Draw(k)
        f = ImageFont.truetype(SCHRIFT, 128)
        try:
            f.set_variation_by_name(b"ExtraBold")
        except Exception:
            pass
        x, y = (1000 - d.textlength("Space", font=f)) / 2, 1500 - 96 - int(128 * 1.06)
        d.text((x + 3, y + 4), "Space", font=f, fill=(0, 0, 0))
        d.text((x, y), "Space", font=f, fill=(255, 255, 255))
        k.save(os.path.join(ordner, "kachel", "space.jpg"), "JPEG", quality=93, optimize=True, subsampling=0)
        Image.open(os.path.join(t, "breit.ppm")).save(os.path.join(ordner, "breit", "space.jpg"), "JPEG", quality=92, optimize=True, subsampling=0)
    print("ok Space")


if __name__ == "__main__":
    main()
