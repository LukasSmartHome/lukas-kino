#!/usr/bin/env python3
"""Schriftzüge der Kategorien: überall dieselbe Schrift, Größe und Stelle, aber jede aus dem Stoff ihres eigenen Bildes, dazu eine kleine
passende Verzierung (Horror: Spinnweben …). Durchsichtige Bilder in doppelter Größe. titel.py [Name …] -> aus/<datei>.webp + titel.json"""
import json, os, sys, math, numpy as np, cv2
from PIL import Image, ImageDraw, ImageFont
HIER = os.path.dirname(os.path.abspath(__file__)); STILLS = "/home/claude/arbeit/chatgpt/roh/stills"; SCHRIFT = "/home/claude/lukas-kino/lg/web/fonts/InterTight.ttf"
S = 2; G = 130; LI, OB, HO = 64, 196, 290          # Rand links, Grundlinie, Höhe (in Bühnen-Pixeln bei 130 px Schrift)
def f3(h): return np.array([int(h[i:i + 2], 16) for i in (4, 2, 0)], np.float32) / 255      # "RRGGBB" -> BGR 0..1
def lum(a): return a[..., 0] * .114 + a[..., 1] * .587 + a[..., 2] * .299
# Name: datei, Bildstoff (x, y, Breite im Original), Verlauf oben/mitte/unten, Anteil Bildstoff, Schein-Farbe, Kantenlicht
K = {
 "Horror":          ("horror",          (250, 700, 520), "F4ECFF", "B98CF2", "5B2C9E", .45, "8A3FE0", "E9D8FF"),
 "Action":          ("action",          (180, 330, 640), "FFF3C4", "FFA62B", "E2420A", .62, "FF5A00", "FFF0B8"),
 "Abenteuer":       ("abenteuer",       (330, 210, 420), "FBF7DC", "D3DB95", "86A34A", .50, "7FA33A", "FFF7CF"),
 "Komödien":        ("komoedien",       (560, 60, 300),  "FFF6D8", "F2C65A", "B67A1C", .60, "E0A020", "FFF8DC"),
 "Thriller":        ("thriller",        (640, 300, 380), "FFFFFF", "D9D9DE", "8E8E98", .35, "D0101C", "FFFFFF"),
 "Science-Fiction": ("science-fiction", (330, 330, 520), "F2FCFF", "A9C9D2", "4E7F8C", .55, "14B8C8", "E4FDFF"),
 "Space":           ("weltraum",        (90, 60, 760),   "FFFFFF", "D9CCFF", "9A74F0", .42, "7A3BE0", "FFE3B8"),
 "Krimi":           ("krimi",           (300, 700, 600), "FFF6DC", "BFD0E4", "5F82AB", .25, "2F6FC0", "FFF2C8"),
 "Drama":           ("drama",           (430, 420, 560), "FFF2F3", "F0B4BD", "B3566A", .32, "A01C34", "FFF0F2"),
 "Fantasy":         ("fantasy",         (60, 60, 620),   "FFE9FF", "F07AE0", "8A34D8", .50, "D030D0", "FFE4FF"),
 "Mystery":         ("mystery",         (560, 230, 330), "E9FFFB", "6FE9DC", "168C88", .55, "00C8B8", "D8FFFA"),
 "Liebesfilme":     ("liebesfilme",     (60, 520, 560),  "FFF0F5", "FF9CC0", "E0457F", .30, "F03078", "FFE8F0"),
 "Kindheit":        ("kindheit",        (300, 330, 480), "FFF4D2", "FFC46B", "D9772A", .42, "F09020", "FFF6D8"),
 "Kriegsfilme":     ("kriegsfilme",     (180, 160, 640), "F6F3E6", "D2CCAE", "8C8763", .22, "B02A10", "FFFBE8"),
 "Historienfilme":  ("historienfilme",  (420, 260, 520), "FFF8E2", "EBCB86", "A8752E", .48, "D09030", "FFF6D8"),
 "Western":         ("western",         (420, 560, 480), "FFEFD2", "E5A254", "8F4A1A", .55, "D06A18", "FFEBC4"),
}
def schrift(name):
    f = ImageFont.truetype(SCHRIFT, G * S); f.set_variation_by_axes([800]); b = f.getlength(name) / S
    W = int(math.ceil(b + LI * 2)) // 2 * 2; im = Image.new("L", (W * S, HO * S), 0); ImageDraw.Draw(im).text((LI * S, OB * S), name, font=f, fill=255, anchor="ls")
    x = [LI + f.getlength(name[:i]) / S for i in range(len(name) + 1)]; return np.asarray(im, np.float32) / 255, W, x, f
def weich(a, s): return cv2.GaussianBlur(a, (0, 0), s * S)
class Bild:
    """Vormultipliziertes RGBA (BGR), Größe in Bühnen-Pixeln mal S"""
    def __init__(b, W): b.c = np.zeros((HO * S, W * S, 3), np.float32); b.a = np.zeros((HO * S, W * S), np.float32); b.W = W
    def drauf(b, farbe, a):
        a = np.clip(a, 0, 1); farbe = np.asarray(farbe, np.float32); b.c = b.c * (1 - a[..., None]) + farbe * a[..., None]; b.a = b.a * (1 - a) + a
    def licht(b, farbe, a):                          # leuchtet: hellt auf, deckt kaum
        a = np.clip(a, 0, 1); b.c = np.clip(b.c + np.asarray(farbe, np.float32) * a[..., None], 0, 1); b.a = np.maximum(b.a, np.clip(b.c.max(-1), 0, 1) * np.clip(a * 1.6, 0, 1)); b.a = np.maximum(b.a, b.c.max(-1))
def maler(W):
    im = Image.new("L", (W * S * 2, HO * S * 2), 0); return im, ImageDraw.Draw(im)
def zu(im): return cv2.resize(np.asarray(im), (im.width // 2, im.height // 2), interpolation=cv2.INTER_AREA).astype(np.float32) / 255
def P(p): return [(x * S * 2, y * S * 2) for x, y in p]
def bogen(p0, p1, p2, n=14): return [((1 - t) ** 2 * p0[0] + 2 * t * (1 - t) * p1[0] + t * t * p2[0], (1 - t) ** 2 * p0[1] + 2 * t * (1 - t) * p1[1] + t * t * p2[1]) for t in np.linspace(0, 1, n)]
def netz(d, x, y, w0, w1, r, strahlen=6, ringe=5, dick=1.25, rz=None):
    """Spinnwebe in einer Ecke bei (x, y), offen von Winkel w0 bis w1 (Grad, 0 = rechts, 90 = unten)"""
    rz = rz or np.random.default_rng(1); W_ = [math.radians(w0 + (w1 - w0) * i / (strahlen - 1)) for i in range(strahlen)]; L = [r * (1 if i in (0, strahlen - 1) else rz.uniform(.78, .98)) for i in range(strahlen)]
    for w, l in zip(W_, L): d.line(P([(x, y), (x + l * math.cos(w), y + l * math.sin(w))]), fill=235, width=int(dick * S * 2))
    for k in range(1, ringe + 1):
        q = (k / ringe) ** 1.15 * .93
        for i in range(strahlen - 1):
            a, b = W_[i], W_[i + 1]; ra, rb = L[i] * q, L[i + 1] * q; m = (a + b) / 2; rm = (ra + rb) / 2 * .80
            d.line(P(bogen((x + ra * math.cos(a), y + ra * math.sin(a)), (x + rm * math.cos(m), y + rm * math.sin(m)), (x + rb * math.cos(b), y + rb * math.sin(b)))), fill=205, width=int(dick * .8 * S * 2), joint="curve")
def baue(name):
    datei, (tx, ty, tb), o, mi, u, anteil, schein, kante = K[name]; M, W, X, f = schrift(name); h, w = M.shape
    # Stoff aus dem Bild der Kategorie
    st = cv2.imread(os.path.join(STILLS, next(n for n in os.listdir(STILLS) if n[3:] == datei + ".png"))); th = int(tb * h / w); st = st[ty:ty + th, tx:tx + tb]
    T = cv2.resize(st, (w, h), interpolation=cv2.INTER_CUBIC).astype(np.float32) / 255
    y = (np.arange(h) / S - (OB - 96)) / 100; y = np.clip(y, 0, 1)[:, None, None]; V = np.where(y < .5, f3(o) + (f3(mi) - f3(o)) * y * 2, f3(mi) + (f3(u) - f3(mi)) * (y * 2 - 1)).astype(np.float32); V = np.repeat(V, w, 1)
    l = lum(T); lz = l / max(.05, np.percentile(l[M > .5], 88)); struktur = np.clip(.42 + .78 * lz, .3, 1.35)[..., None]; F = V * (1 - anteil) + V * struktur * anteil
    Tn = np.clip(T * (lum(V) / np.maximum(.12, cv2.GaussianBlur(l, (0, 0), 30 * S)))[..., None], 0, 1.2); F = F * (1 - anteil * .45) + Tn * anteil * .45
    # Kante mit Licht von links oben
    D = cv2.distanceTransform((M > .5).astype(np.uint8), cv2.DIST_L2, 5); H_ = weich(np.minimum(D, 3.6 * S) / (3.6 * S), .7); gx, gy = cv2.Sobel(H_, cv2.CV_32F, 1, 0, ksize=3), cv2.Sobel(H_, cv2.CV_32F, 0, 1, ksize=3)
    s = np.clip((gx * .35 + gy * .95) * 2.1, -1, 1); F = F + np.clip(s, 0, 1)[..., None] * .5 * (f3(kante) - F * .45); F = F * (1 - np.clip(-s, 0, 1)[..., None] * .30)
    b = Bild(W); z = {"M": M, "X": X, "W": W, "D": D, "F": F, "T": T, "rz": np.random.default_rng(4), "f": f}
    b.drauf((0, 0, 0), np.clip(weich(np.roll(M, 5 * S, 0), 7) * .75, 0, .7)); b.drauf(f3(schein), np.clip(weich(M, 22) * .55, 0, .36))
    vor = globals().get("vor_" + datei.replace("-", "_")); nach = globals().get("nach_" + datei.replace("-", "_"))
    if vor: vor(b, z)
    b.drauf(np.clip(z["F"], 0, 1), z["M"])
    if nach: nach(b, z)
    a = np.clip(b.a, 0, 1); c = np.where(a[..., None] > .003, b.c / np.maximum(a[..., None], .003), 0); aus = np.dstack([np.clip(c, 0, 1), a]); aus = (aus * 255 + .5).astype(np.uint8)
    os.makedirs(HIER + "/aus", exist_ok=True); Image.fromarray(cv2.cvtColor(aus, cv2.COLOR_BGRA2RGBA)).save(HIER + "/aus/" + datei + "_titel.webp", quality=92, method=5, exact=False)
    return aus, {"b": W, "h": HO, "x": LI, "y": OB, "text": round(X[-1] - X[0])}
# ------------------------------------------------------------------ Verzierungen
def nach_horror(b, z):
    X = z["X"]; im, d = maler(b.W); rz = np.random.default_rng(3)
    ober, quer = OB - 94, OB - 52                                                          # Oberkante der Großbuchstaben, Querbalken vom H
    netz(d, X[0] + 27, quer - 2, -88, -4, 42, 5, 4, 1.4, rz); netz(d, X[0] + 66, quer + 14, 92, 178, 40, 5, 4, 1.35, rz)
    netz(d, X[-1] - 9, OB - 62, 38, 168, 58, 6, 5, 1.2, rz); netz(d, X[2] + 28, OB - 44, 20, 92, 33, 4, 3, 1.0, rz)
    # Spinne am Faden
    sx, sy = X[-1] - 2, OB + 34; d.line(P([(sx, OB - 62), (sx, sy)]), fill=210, width=int(1.2 * S * 2))
    d.ellipse(P([(sx - 6.5, sy), (sx + 6.5, sy + 15)])[0] + P([(sx + 6.5, sy + 15)])[0], fill=255); d.ellipse(P([(sx - 4.2, sy + 13)])[0] + P([(sx + 4.2, sy + 21)])[0], fill=255)
    for v in (-1, 1):
        for i, (dx, dy) in enumerate(((15, -7), (18, 2), (17, 13), (13, 24))): d.line(P(bogen((sx + v * 3, sy + 12), (sx + v * (dx * .75), sy + 12 + dy * .2 - 8), (sx + v * dx, sy + 12 + dy))), fill=250, width=int(1.7 * S * 2), joint="curve")
    a = zu(im); b.drauf((.02, .0, .03), weich(a, 1.6) * .7); b.drauf(f3("F1E8FF"), a * .92)
def funken(b, z, farben, n, rauf=True, lang=1.0, seed=5):
    rz = np.random.default_rng(seed); im, d = maler(b.W)
    for i in range(n):
        x, y = rz.uniform(LI - 30, b.W - 20), OB + 6 - rz.random() ** .7 * 150; r = rz.uniform(.7, 2.3); l = rz.uniform(2, 11) * lang; w = rz.uniform(-2.0, -1.0)
        d.line(P([(x, y), (x + l * math.cos(w), y + l * math.sin(w))]), fill=int(rz.uniform(120, 255)), width=max(1, int(r * S * 2)))
    a = zu(im); b.licht(f3(farben[0]), weich(a, 3.5) * 1.1); b.drauf(f3(farben[1]), a)
def nach_action(b, z): funken(b, z, ("FF6A00", "FFE9A0"), 46)
def nach_abenteuer(b, z):
    # Blätterranke an den ersten Buchstaben
    rz = np.random.default_rng(8); X = z["X"]
    def ranke(p, n, gr, sd):
        im, d = maler(b.W); d.line(P(p), fill=255, width=int(2.2 * S * 2), joint="curve"); b.drauf(f3("3E5A22"), zu(im))
        for i in range(n):
            q = p[int((i + .5) / n * (len(p) - 1))]; w = rz.uniform(-.5, .5) + (1 if i % 2 else -1) * 1.15 + sd; L = gr * rz.uniform(.75, 1.15); im, d = maler(b.W); e = (q[0] + L * math.cos(w), q[1] + L * math.sin(w)); nx, ny = -math.sin(w) * L * .34, math.cos(w) * L * .34; mx, my = (q[0] + e[0]) / 2, (q[1] + e[1]) / 2
            d.polygon(P(bogen(q, (mx + nx * 1.7, my + ny * 1.7), e) + bogen(e, (mx - nx * 1.7, my - ny * 1.7), q)), fill=255); a = zu(im); b.drauf((0, 0, 0), weich(np.roll(a, 2 * S, 0), 1.6) * .5); b.drauf(f3(["7FA53A", "5F8A2C", "9CBF4C"][i % 3]), a)
            im, d = maler(b.W); d.line(P([q, e]), fill=200, width=int(1 * S * 2)); b.drauf(f3("D8E89A"), zu(im) * .7)
    ranke(bogen((X[0] - 6, OB + 8), (X[0] + 14, OB - 26), (X[0] + 6, OB - 74)), 7, 17, -1.4); ranke(bogen((X[-1] + 2, OB - 78), (X[-1] - 30, OB - 92), (X[-1] - 78, OB - 72)), 6, 16, -1.6)
def nach_komoedien(b, z):
    rz = np.random.default_rng(12)
    for i in range(34):
        x, y = rz.uniform(8, b.W - 8), rz.uniform(OB - 160, OB + 44); drin = z["M"][int(min(HO - 1, max(0, y)) * S), int(min(b.W - 1, x) * S)] > .3
        if drin and rz.random() < .8: continue
        g, w = rz.uniform(5, 11), rz.uniform(0, 3.1); co, si = math.cos(w), math.sin(w); k = rz.uniform(.3, .6); im, d = maler(b.W); d.polygon(P([(x + g * co, y + g * si), (x - g * k * si, y + g * k * co), (x - g * co, y - g * si), (x + g * k * si, y - g * k * co)]), fill=255); a = zu(im)
        b.drauf((0, 0, 0), weich(np.roll(a, 3 * S, 0), 2) * .4); b.drauf(f3(["F5C542", "FFE9A8", "E98BA8", "D99A1E", "FFFFFF"][i % 5]), a)
    sterne(b, z, [(z["X"][1] - 12, OB - 92, 15), (z["X"][-2] + 8, OB - 66, 12)], "FFFFFF")
def sterne(b, z, l, farbe):
    for x, y, r in l:
        im, d = maler(b.W); 
        for w in (0, math.pi / 2):
            co, si = math.cos(w), math.sin(w); d.polygon(P([(x + r * co, y + r * si), (x - r * .09 * si, y + r * .09 * co), (x - r * co, y - r * si), (x + r * .09 * si, y - r * .09 * co)]), fill=255)
        a = zu(im); b.licht(f3(farbe), weich(a, 2.4) * 1.3); b.drauf(f3(farbe), a)
def vor_thriller(b, z):
    # ein Schnitt quer durch die Schrift, der untere Teil ist leicht verschoben
    M, F = z["M"], z["F"]; h, w = M.shape; xx = np.arange(w)[None, :] / S; yy = np.arange(h)[:, None] / S; g = OB - 40 - (xx - b.W / 2) * .055; oben = (yy < g - 1.6); unten = (yy > g + 1.6); d = int(5 * S)
    z["M"] = np.where(oben, M, np.where(unten, np.roll(M, d, 1), 0)); z["F"] = np.where(oben[..., None], F, np.roll(F, d, 1)); z["g"] = g
def nach_thriller(b, z):
    xx = np.arange(b.W * S)[None, :] / S; yy = np.arange(HO * S)[:, None] / S; g = z["g"]; st = np.exp(-((yy - g) / 1.0) ** 2) * np.clip((xx - 26) / 60, 0, 1) * np.clip((b.W - 26 - xx) / 60, 0, 1); b.licht(f3("FF1424"), np.exp(-((yy - g) / 7) ** 2) * .55 * np.clip((xx - 20) / 80, 0, 1) * np.clip((b.W - 20 - xx) / 80, 0, 1)); b.drauf(f3("FF5560"), st)
def nach_science_fiction(b, z):
    xx = np.arange(b.W * S)[None, :] / S; yy = np.arange(HO * S)[:, None] / S; g = OB - 34; m = z["M"]
    b.drauf((0.02, .03, .03), m * np.exp(-((yy - g) / 1.7) ** 4) * .9); b.licht(f3("35F0FF"), np.exp(-((yy - g) / 4.5) ** 2) * .36 * np.clip((xx - 10) / 120, 0, 1) * np.clip((b.W - 10 - xx) / 120, 0, 1)); b.drauf(f3("D8FEFF"), np.exp(-((yy - g) / .9) ** 2) * np.clip((xx - 20) / 140, 0, 1) * np.clip((b.W - 20 - xx) / 140, 0, 1) * .95); sterne(b, z, [(z["X"][8] + 6, g, 26)], "BFFBFF")
def nach_weltraum(b, z):
    rz = np.random.default_rng(6); im, d = maler(b.W)
    for i in range(70):
        x, y, r = rz.uniform(10, b.W - 10), rz.uniform(OB - 130, OB + 40), rz.choice([.6, .8, 1.3]); d.ellipse(P([(x - r, y - r)])[0] + P([(x + r, y + r)])[0], fill=int(rz.uniform(110, 255)))
    b.drauf(f3("FFFFFF"), zu(im)); sterne(b, z, [(z["X"][1] - 8, OB - 88, 22), (z["X"][-1] - 6, OB - 22, 14)], "FFF2D8")
    # Ringplanet statt Punkt gibt es nicht – nur ein Ring aus Licht um das „S“
    im, d = maler(b.W); cx, cy = z["X"][0] + 41, OB - 47
    pts = [(cx + 66 * math.cos(t) * .97 + 15 * math.sin(t) * .24, cy - 66 * math.cos(t) * .24 + 15 * math.sin(t) * .97) for t in np.linspace(0, math.pi, 60)]; d.line(P(pts), fill=255, width=int(3.2 * S * 2), joint="curve"); a = zu(im); b.licht(f3("FF9A2E"), weich(a, 4) * 1.4); b.drauf(f3("FFE6B0"), a)
def nach_krimi(b, z):
    # Fingerabdruck-Rillen in der Schrift
    yy, xx = np.mgrid[0:HO * S, 0:b.W * S].astype(np.float32) / S; cx, cy = z["X"][0] + 150, OB - 40; r = np.sqrt(((xx - cx) / 1.0) ** 2 + ((yy - cy) * 1.35) ** 2); w = np.arctan2(yy - cy, xx - cx); ril = np.sin((r + 5 * np.sin(w * 3 + r * .03) + 3 * np.sin(xx * .045)) * 2 * math.pi / 7.5)
    f = np.clip(1.15 - r / 210, 0, 1); b.drauf(f3("16324F"), z["M"] * np.clip(ril * 1.6 + .1, 0, 1) * .55 * f); b.licht(f3("FFD98A"), z["M"] * np.clip((xx - b.W * .5) / (b.W * .5), 0, 1) ** 1.5 * .38)
def nach_drama(b, z):
    # Regen: dünne Fäden vor der Schrift, unten Tropfen
    rz = np.random.default_rng(9); im, d = maler(b.W)
    for i in range(95):
        x, y, l = rz.uniform(0, b.W), rz.uniform(OB - 170, OB + 30), rz.uniform(12, 46); d.line(P([(x, y), (x - l * .05, y + l)]), fill=int(rz.uniform(50, 170)), width=max(1, int(rz.uniform(.6, 1.2) * S * 2)))
    b.drauf(f3("FFDDE2"), zu(im) * .55); xx = np.arange(b.W * S)[None, :] / S; yy = np.arange(HO * S)[:, None] / S
    # Spiegelung auf dem nassen Bahnsteig
    M, F = z["M"], z["F"]; n = int(46 * S); g = int((OB + 3) * S); q = M[g - n:g][::-1]; f = F[g - n:g][::-1]; wel = (np.sin(np.arange(n) / S * 1.25) * 1.6 * S * np.linspace(.2, 1, n)).astype(int); q = np.stack([np.roll(q[i], wel[i]) for i in range(n)]); a = np.zeros_like(M); a[g:g + n] = weich(q, .7) * np.linspace(.42, 0, n)[:, None]; c = np.zeros_like(F); c[g:g + n] = f * .8; b.drauf(np.clip(c, 0, 1), a)
def nach_fantasy(b, z):
    X = z["X"]; rz = np.random.default_rng(3); im, d = maler(b.W)
    for i in range(60):
        t = i / 59; x = LI - 26 + t * (b.W - 2 * LI + 60); y = OB - 40 + math.sin(t * 5.2) * 62 - 20 + rz.normal(0, 6); r = rz.uniform(.6, 1.9); d.ellipse(P([(x - r, y - r)])[0] + P([(x + r, y + r)])[0], fill=int(rz.uniform(120, 255)))
    a = zu(im); b.licht(f3("FF9AF8"), weich(a, 2.5) * 1.3); b.drauf(f3("FFF0FF"), a); sterne(b, z, [(X[1] - 8, OB - 90, 24), (X[3] + 34, OB - 74, 14), (X[-1] + 2, OB - 14, 19)], "FFF2FF")
def nach_mystery(b, z):
    # Nebel zieht durch den unteren Teil
    rz = np.random.default_rng(14); k = (HO * S // 8, b.W * S // 8); n = sum(g * cv2.GaussianBlur(rz.normal(0, 1, k).astype(np.float32), (0, 0), sigmaX=s * 2.2, sigmaY=s) * s * 3.2 for s, g in ((6, 1), (3, .5), (1.6, .25))); n = cv2.resize(n, (b.W * S, HO * S), interpolation=cv2.INTER_CUBIC); n = np.clip((n - n.mean()) / n.std() * .28 + .5, 0, 1)
    yy = np.arange(HO * S)[:, None] / S; xx = np.arange(b.W * S)[None, :] / S; h = np.exp(-((yy - (OB + 2)) / 24) ** 2) * np.clip(xx / 70, 0, 1) * np.clip((b.W - xx) / 70, 0, 1); b.drauf(f3("9FF5EC"), n * h * .74)
def nach_liebesfilme(b, z):
    # Punkte auf dem i werden Herzen
    X = z["X"]; M = z["M"]
    def herz(cx, cy, g, w=0):
        t = np.linspace(0, 2 * math.pi, 80); hx, hy = 16 * np.sin(t) ** 3 / 17, -(13 * np.cos(t) - 5 * np.cos(2 * t) - 2 * np.cos(3 * t) - np.cos(4 * t)) / 17; im, d = maler(b.W); d.polygon(P([(cx + g * (a * math.cos(w) - c * math.sin(w)), cy + g * (a * math.sin(w) + c * math.cos(w))) for a, c in zip(hx, hy)]), fill=255); return zu(im)
    for i, ch in enumerate("Liebesfilme"):
        if ch != "i": continue
        cx = (X[i] + X[i + 1]) / 2; cy = OB - 90; x0, x1 = int((cx - 17) * S), int((cx + 17) * S); y1 = int((OB - 77) * S)
        a = herz(cx, cy + 1, 17, -.12 if i == 1 else .1); b.licht(f3("FF2E74"), weich(a, 5) * .8); b.drauf(f3("FF4F88"), a); g = herz(cx - 3, cy - 3, 8, -.3); b.drauf(f3("FFD0E0"), weich(g, 1.6) * .75)
def vor_liebesfilme(b, z):
    X = z["X"]; M = z["M"].copy()
    for i, ch in enumerate("Liebesfilme"):
        if ch == "i": cx = (X[i] + X[i + 1]) / 2; M[:int((OB - 75) * S), int((cx - 15) * S):int((cx + 15) * S)] = 0
    z["M"] = M
def nach_kindheit(b, z):
    # Lichterkette unter der Schrift, wie am Baumhaus
    W = b.W; p = []; X = z["X"]; n = 3; x0, x1 = X[0] - 30, X[-1] + 30
    for k in range(n): a = (x0 + (x1 - x0) * k / n, OB + 14); e = (x0 + (x1 - x0) * (k + 1) / n, OB + 14); p += bogen(a, ((a[0] + e[0]) / 2, OB + 52), e, 24)
    im, d = maler(W); d.line(P(p), fill=255, width=int(1.7 * S * 2), joint="curve"); b.drauf(f3("3A2412"), zu(im) * .95); q = p[3::6]
    im, d = maler(W)
    for x, y in q: d.ellipse(P([(x - 4.4, y + 2)])[0] + P([(x + 4.4, y + 13)])[0], fill=255)
    a = zu(im); b.licht(f3("FFA020"), weich(a, 7) * 1.7); b.drauf(f3("FFE9A6"), a)
def vor_kriegsfilme(b, z):
    # Schablone wie auf Munitionskisten: feine Stege, dazu Kratzer
    M = z["M"].copy(); X = z["X"]; rz = np.random.default_rng(21); xx = np.arange(M.shape[1])[None, :] / S; yy = np.arange(M.shape[0])[:, None] / S; f = z["f"]; st = np.zeros_like(M)
    for i, ch in enumerate("Kriegsfilme"):
        if ch in "eg": c = (X[i] + X[i + 1]) / 2; st = np.maximum(st, (np.abs(xx - c) < 2.6) * (np.abs(yy - (OB - 34)) < 44))
        if ch in "Km": pass
    M = M * (1 - st); im, d = maler(b.W)
    for i in range(150):
        x, y = rz.uniform(LI, b.W - LI), rz.uniform(OB - 98, OB + 28); l = rz.uniform(2, 20); w = rz.normal(-.35, .25); d.line(P([(x, y), (x + l * math.cos(w), y + l * math.sin(w))]), fill=int(rz.uniform(60, 220)), width=max(1, int(rz.uniform(.5, 1.5) * S * 2)))
    z["M"] = M * (1 - zu(im) * .8)
def nach_historienfilme(b, z):
    # feine Gravur entlang der Kante und Lichtreflex
    D = z["D"] / S; b.drauf(f3("7A4E14"), z["M"] * np.exp(-((D - 7.2) / .75) ** 2) * .75); xx = np.arange(b.W * S)[None, :] / S; yy = np.arange(HO * S)[:, None] / S
    for c, br in ((b.W * .27, 26), (b.W * .72, 18)): b.licht(f3("FFF6D0"), z["M"] * np.exp(-(((xx - c) + (yy - OB) * .5) / br) ** 2) * .42)
    sterne(b, z, [(z["X"][0] + 14, OB - 92, 15)], "FFFBE6")
def nach_western(b, z):
    # Einschusslöcher und abgewetztes Holz
    X = z["X"]; rz = np.random.default_rng(2)
    for x, y, r in ((X[0] + 34, OB - 58, 6.4), (X[2] + 50, OB - 30, 5.4), (X[5] + 22, OB - 47, 5.8)):
        im, d = maler(b.W); pts = [(x + r * 1.75 * rz.uniform(.82, 1.2) * math.cos(t), y + r * 1.75 * rz.uniform(.82, 1.2) * math.sin(t)) for t in np.linspace(0, 6.1, 11)]; d.polygon(P(pts), fill=255); b.drauf(f3("FFE0B0"), zu(im) * z["M"] * .75)
        im, d = maler(b.W); d.ellipse(P([(x - r, y - r)])[0] + P([(x + r, y + r)])[0], fill=255); b.drauf(f3("140802"), zu(im) * .97)
        im, d = maler(b.W)
        for t in rz.uniform(0, 6.28, 4): d.line(P([(x + r * math.cos(t), y + r * math.sin(t)), (x + r * 2.9 * math.cos(t + .15), y + r * 2.9 * math.sin(t + .15))]), fill=220, width=int(1.1 * S * 2))
        b.drauf(f3("2A1206"), zu(im) * z["M"] * .8)
def vor_western(b, z):
    yy, xx = np.mgrid[0:HO * S, 0:b.W * S].astype(np.float32) / S; rz = np.random.default_rng(5); n = cv2.resize(rz.normal(0, 1, (HO * S // 3, max(4, b.W * S // 90))).astype(np.float32), (b.W * S, HO * S), interpolation=cv2.INTER_CUBIC); z["F"] = z["F"] * (1 + np.clip(n, -1.5, 1.5) * .13)[..., None]
if __name__ == "__main__":
    J = json.load(open(HIER + "/titel.json")) if os.path.exists(HIER + "/titel.json") else {}
    for n in sys.argv[1:] or list(K):
        a, e = baue(n); J[n] = e; print(n, a.shape, os.path.getsize(HIER + "/aus/" + K[n][0] + "_titel.webp") // 1024, "KB", flush=True)
    json.dump(J, open(HIER + "/titel.json", "w"), ensure_ascii=False)
