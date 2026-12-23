#!/usr/bin/env python3
"""Macht aus den hochkanten Bildern und Videos je Kategorie (1024x1536) alles, was die Kino-Oberflächen brauchen:
Kachel, Hintergrund im Querformat, Video-Schleife fürs TCL (1920x1080) und bewegtes WebP für die LG-Fernseher.

Aufbau des Querformats: das Bild sitzt rechts, links geht es gespiegelt weiter und wird immer weicher und dunkler –
dort steht der Text. Der bewegte Teil und der ruhige Teil passen Pixel für Pixel zusammen.
  genre_medien.py vorschau | bauen [Name …]"""
import json, os, subprocess, sys
import cv2, numpy as np

HIER = os.path.dirname(os.path.abspath(__file__))
ROH, AUS = os.path.join(HIER, "roh"), os.path.join(HIER, "aus")
SCHRIFT = next((p for p in (os.path.join(HIER, "..", "..", "lg", "web", "fonts", "InterTight.ttf"), "/home/claude/lukas-kino/lg/web/fonts/InterTight.ttf") if os.path.exists(p)), None)
B, H = 1920, 1080
# Name in Jellyfin: (Datei, Maßstab, Versatz oben im Original, Schub gross, Schub klein)
#  Versatz = so viele Pixel des Originals liegen über dem oberen Bildschirmrand
#  Schub   = so weit rutscht das Bild in der geöffneten Kategorie nach oben (erste Zeile / weiter unten)
KAT = {
    "Action": ("01-action", 1.05, 250, 40, 150),
    "Abenteuer": ("02-abenteuer", 1.05, 130, 50, 200),
    "Komödien": ("03-komoedien", 1.0, 220, 235, 330),
    "Horror": ("04-horror", 1.05, 430, 120, 320),
    "Thriller": ("05-thriller", 1.05, 0, 20, 60),
    "Science-Fiction": ("06-science-fiction", 1.0, 0, 60, 150),
    "Space": ("07-weltraum", 1.05, 0, 40, 60),
    "Krimi": ("08-krimi", 1.05, 0, 20, 70),
    "Drama": ("09-drama", 1.05, 420, 125, 330),
    "Fantasy": ("10-fantasy", 1.05, 60, 45, 150),
    "Mystery": ("11-mystery", 1.05, 60, 60, 200),
    "Liebesfilme": ("12-liebesfilme", 1.0, 420, 300, 420),
    "Kindheit": ("13-kindheit", 1.05, 120, 60, 200),
    "Kriegsfilme": ("14-kriegsfilme", 1.05, 40, 60, 260),
    "Historienfilme": ("15-historienfilme", 1.05, 170, 60, 200),
    "Western": ("16-western", 1.05, 220, 60, 170),
}
UEBER = 12      # so viele Bilder am Ende blenden in den Anfang über (die Schleife hat dann keinen Ruck)
NAHT = 150      # so breit ist der Übergang vom ruhigen linken Teil zum bewegten Bild


def bilder(datei):
    p = subprocess.run(["ffmpeg", "-v", "error", "-i", datei, "-pix_fmt", "bgr24", "-f", "rawvideo", "-"], capture_output=True, check=True).stdout
    return np.frombuffer(p, np.uint8).reshape(-1, 1536, 1024, 3)


def lage(name):
    """Wo das Bild liegt: x links, Breite, Höhe (Bühne) und der Ausschnitt im Original."""
    d, s, oben, gross, klein = KAT[name]
    w = int(round(1024 * s)) // 2 * 2
    h = min(H, int((1536 - oben) * s)) // 2 * 2
    return d, s, oben, w, h, B - w


def zuschneiden(bild, name):
    d, s, oben, w, h, x = lage(name)
    q = int(round(h / s))
    return cv2.resize(bild[oben:oben + q], (w, h), interpolation=cv2.INTER_CUBIC if s >= 1 else cv2.INTER_AREA)


def ruhig(erstes, name):
    """Der ruhige Untergrund: links gespiegelt weiter, nach außen immer weicher und dunkler; unten auslaufend."""
    d, s, oben, w, h, x = lage(name)
    a = zuschneiden(erstes, name)
    if h < H:
        a = cv2.copyMakeBorder(a, 0, H - h, 0, 0, cv2.BORDER_REFLECT)
    e = cv2.copyMakeBorder(a, 0, 0, x, 0, cv2.BORDER_REFLECT)
    # mehrere Weichheiten, je weiter links desto mehr
    kl = cv2.resize(e, (B // 4, H // 4), interpolation=cv2.INTER_AREA)
    st = [e.astype(np.float32)] + [cv2.resize(cv2.GaussianBlur(kl, (0, 0), g, borderType=cv2.BORDER_REPLICATE), (B, H), interpolation=cv2.INTER_CUBIC).astype(np.float32) for g in (2.5, 7, 18, 34)]
    weg = np.clip((x + NAHT * 0.6 - np.arange(B)) / (x * 0.62), 0, 1) * (len(st) - 1)        # 0 = scharf … 4 = ganz weich
    out = np.zeros((H, B, 3), np.float32)
    for i, b in enumerate(st):
        g = np.clip(1 - np.abs(weg - i), 0, 1)[None, :, None].astype(np.float32)
        out += b * g
    dunkel = 1 - 0.45 * np.clip((x - np.arange(B)) / x, 0, 1) ** 0.8
    out *= dunkel[None, :, None].astype(np.float32)
    if h < H:       # unten endet das Original: dort weich weiter
        t = np.clip((np.arange(H) - (h - 160)) / 160, 0, 1)[:, None, None].astype(np.float32)
        out = out * (1 - t) + st[3] * 0.8 * t
    rau = np.random.default_rng(7).normal(0, 1.1, (H, B, 1)).astype(np.float32)          # feines Korn gegen Streifen in den Verläufen
    return np.clip(out + rau, 0, 255).astype(np.uint8)


def maske(name):
    d, s, oben, w, h, x = lage(name)
    mx = np.clip(np.arange(w) / NAHT, 0, 1); mx = mx * mx * (3 - 2 * mx)
    my = np.ones(h)
    if h < H:
        my = np.clip((h - np.arange(h)) / 160, 0, 1); my = my * my * (3 - 2 * my)
    return (my[:, None] * mx[None, :] * 255).astype(np.uint8)


def setzen(grund, bild, name, m3, m3i):
    d, s, oben, w, h, x = lage(name)
    z = zuschneiden(bild, name)
    out = grund.copy()
    feld = out[0:h, x:x + w]
    out[0:h, x:x + w] = cv2.add(cv2.multiply(z, m3, scale=1 / 255), cv2.multiply(feld, m3i, scale=1 / 255))
    return out


def buehne(bild, titel, wand=None):
    """So sieht es mit den dunklen Verläufen der Oberfläche aus (nur für die Vorschau)."""
    f = bild.astype(np.float32); y, x = np.mgrid[0:H, 0:B].astype(np.float32)
    if wand is None:
        a = np.interp(x[0] / 1250, [0, .55, 1], [.95, .6, 0])[None, :, None]; f = f * (1 - a) + np.array([8, 6, 5]) * a
        a = np.interp((1080 - y[:, 0]) / 660, [0, .45, 1], [.98, .70, 0])[:, None, None]; f = f * (1 - a) + np.array([8, 6, 5]) * a
        f = np.clip(f, 0, 255).astype(np.uint8).copy()
        for i in range(8): cv2.rectangle(f, (110 + i * 222, 668), (110 + i * 222 + 196, 668 + 294), (70, 66, 62), -1)
        cv2.putText(f, titel, (106, 430), cv2.FONT_HERSHEY_DUPLEX, 3.6, (255, 255, 255), 8, cv2.LINE_AA)
    else:
        f = np.roll(f, -wand, 0); f[H - wand:] = (8, 6, 5); k = 386
        a = np.interp(y[:, 0], [0, k * .72, k, H], [.15, .2, .85, .85])[:, None, None]; f = f * (1 - a) + np.array([8, 6, 5]) * a
        a = (np.interp(x[0], [0, 1000], [.65, 0])[None, :, None] * (y[:, :1, None] < k)); f = f * (1 - a) + np.array([8, 6, 5]) * a
        f = np.clip(f, 0, 255).astype(np.uint8).copy()
        for i in range(8):
            for j in range(3): cv2.rectangle(f, (110 + i * 222, 372 + j * 316), (110 + i * 222 + 196, 372 + j * 316 + 294), (70, 66, 62), -1)
        cv2.putText(f, titel, (106, 210), cv2.FONT_HERSHEY_DUPLEX, 3, (255, 255, 255), 7, cv2.LINE_AA)
    return f


def schleife(roh):
    """Letzte Bilder in die ersten überblenden: 144 -> 132 Bilder, danach geht es ohne Ruck von vorne los."""
    n = len(roh) - UEBER
    for i in range(n):
        if i < UEBER:
            t = (i + 1) / (UEBER + 1)
            yield cv2.addWeighted(roh[n + i], 1 - t, roh[i], t, 0)
        else:
            yield roh[i]


def mittel(roh):
    return np.clip(np.mean(roh[::4].astype(np.float32), axis=0), 0, 255).astype(np.uint8)


def bauen(name):
    d = KAT[name][0]; kurz = d.split("-", 1)[1]
    ds, s, oben, w, h, x = lage(name)
    roh = bilder(os.path.join(ROH, "mp4", d + ".mp4"))
    g = ruhig(mittel(roh), name); m = maske(name); m3 = cv2.merge([m, m, m]); m3i = 255 - m3
    ziel = os.path.join(AUS, kurz)
    ff = subprocess.Popen(["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "bgr24", "-s", "1920x1080", "-r", "24", "-i", "-", "-an",
                           "-vf", "scale=out_color_matrix=bt709:out_range=tv", "-c:v", "libx264", "-preset", "medium", "-crf", "20", "-maxrate", "9M", "-bufsize", "9M",
                           "-profile:v", "high", "-level", "4.1", "-pix_fmt", "yuv420p", "-g", "66", "-colorspace", "bt709", "-color_primaries", "bt709",
                           "-color_trc", "bt709", "-movflags", "+faststart", ziel + ".mp4"], stdin=subprocess.PIPE)
    klein = []
    for i, b in enumerate(schleife(roh)):
        f = setzen(g, b, name, m3, m3i)
        ff.stdin.write(f.tobytes())
        if i == 0:
            cv2.imwrite(ziel + "_breit.jpg", f, [cv2.IMWRITE_JPEG_QUALITY, 92])
        if i % 2 == 0:
            klein.append(cv2.resize(f[0:H, x + NAHT // 2:], (int((w - NAHT // 2) * 0.75) // 2 * 2, 810), interpolation=cv2.INTER_AREA))
    ff.stdin.close(); ff.wait()
    from PIL import Image
    im = [Image.fromarray(cv2.cvtColor(z, cv2.COLOR_BGR2RGB)) for z in klein]
    im[0].save(ziel + ".webp", save_all=True, append_images=im[1:], duration=83, loop=0, quality=82, method=4)      # unter 75 sieht man in dunklen Szenen Klötzchen
    kachel(name, ziel + "_kachel.jpg")
    gr = lambda e: os.path.getsize(ziel + e) // 1024
    return name, {"datei": kurz, "schub": [KAT[name][3], KAT[name][4]], "webp_x": x + NAHT // 2, "naht": NAHT}, "mp4 %d KB, webp %d KB, breit %d KB, kachel %d KB" % (gr(".mp4"), gr(".webp"), gr("_breit.jpg"), gr("_kachel.jpg"))


def kachel(name, ziel):
    """Hochkante Kachel: Bild, unten dunkel auslaufend, darauf der Name (gleiche Schrift und Stelle wie bei den alten Kacheln)."""
    from PIL import Image, ImageDraw, ImageFilter, ImageFont
    im = np.asarray(Image.open(os.path.join(ROH, "stills", KAT[name][0] + ".png")).convert("RGB")).astype(np.float32)
    h, w = im.shape[:2]
    t = np.clip((np.arange(h) / h - 0.60) / 0.34, 0, 1); a = (0.90 * t * t * (3 - 2 * t))[:, None, None].astype(np.float32)
    im = Image.fromarray(np.clip(im * (1 - a) + np.array([5, 6, 8], np.float32) * a, 0, 255).astype(np.uint8))
    for g in range(131, 60, -1):
        f = ImageFont.truetype(SCHRIFT, g); f.set_variation_by_name(b"ExtraBold")
        if f.getlength(name) <= w * 0.90:
            break
    x, y = (w - f.getlength(name)) / 2, h - 98 - int(131 * 1.06)
    y += (131 - g) * 0.55                       # lange Namen sind kleiner, stehen aber auf derselben Linie
    s = Image.new("L", im.size, 0); ImageDraw.Draw(s).text((x, y + 5), name, font=f, fill=190)
    im.paste((0, 0, 0), (0, 0), s.filter(ImageFilter.GaussianBlur(12)))
    ImageDraw.Draw(im).text((x, y), name, font=f, fill=(255, 255, 255))
    im.save(ziel, "JPEG", quality=93, subsampling=0)


def vorschau(namen):
    k = 3; zeilen = []
    for n in namen:
        roh = bilder(os.path.join(ROH, "mp4", KAT[n][0] + ".mp4")); erstes = roh[0]
        g = ruhig(mittel(roh), n); m = maske(n); m3 = cv2.merge([m, m, m]); f = setzen(g, erstes, n, m3, 255 - m3)
        r = [cv2.resize(x, (B // k, H // k), interpolation=cv2.INTER_AREA) for x in (f, buehne(f, n), buehne(f, n, KAT[n][3]))]
        zeilen.append(np.hstack(r))
    return np.vstack(zeilen)


if __name__ == "__main__":
    if sys.argv[1] == "vorschau":
        namen = sys.argv[2:] or list(KAT)
        for i in range(0, len(namen), 4):
            cv2.imwrite(os.path.join(HIER, "vorschau_%d.jpg" % (i // 4)), vorschau(namen[i:i + 4]), [cv2.IMWRITE_JPEG_QUALITY, 86])
    if sys.argv[1] == "webp":                 # nur die bewegten WebP neu, aus den fertigen Videos
        from PIL import Image
        for n in sys.argv[2:] or list(KAT):
            d, s, oben, w, h, x = lage(n); z = os.path.join(AUS, d.split("-", 1)[1]); x0, b = x + NAHT // 2, int((w - NAHT // 2) * 0.75) // 2 * 2
            p = subprocess.run(["ffmpeg", "-v", "error", "-i", z + ".mp4", "-pix_fmt", "rgb24", "-f", "rawvideo", "-"], capture_output=True, check=True).stdout
            im = [Image.fromarray(cv2.resize(f[:, x0:], (b, 810), interpolation=cv2.INTER_AREA)) for f in np.frombuffer(p, np.uint8).reshape(-1, H, B, 3)[::2]]
            im[0].save(z + ".webp", save_all=True, append_images=im[1:], duration=83, loop=0, quality=82, method=4); print(n, os.path.getsize(z + ".webp") // 1024, "KB", flush=True)
    if sys.argv[1] == "kacheln":
        for n in sys.argv[2:] or list(KAT):
            kachel(n, os.path.join(AUS, KAT[n][0].split("-", 1)[1] + "_kachel.jpg"))
    if sys.argv[1] == "bauen":
        os.makedirs(AUS, exist_ok=True); zp = os.path.join(AUS, "genre.json")
        alles = json.load(open(zp, encoding="utf-8")) if os.path.exists(zp) else {"kategorien": {}}
        for n in sys.argv[2:] or list(KAT):
            name, daten, text = bauen(n); alles["kategorien"][name] = daten; print(name, text, flush=True)
            json.dump(alles, open(zp, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
