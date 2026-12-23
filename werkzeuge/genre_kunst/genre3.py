#!/usr/bin/env python3
"""Hintergründe der Kategorien, dritte Fassung: links geht das Bild weiter (LaMa für die Formen, Farben aus dem Bild selbst). genre3.py blatt|eins [Name …]"""
import os, sys, numpy as np, cv2
import genre2 as g2
from genre2 import KAT, B, H, lage, schneiden, frames
# Name: (so breit zählt der Bildrand, so viel vom gespiegelten Bild, dunkle Farben statt Mittel, Sterne)
BASIS = {"Space": (420, 0.0, 30, 420, 60), "Fantasy": (300, 0.55, 0, 90, 320), "Kriegsfilme": (200, 0.45, 0, 0, 320), "Thriller": (260, 0.45, 0, 0, 320), "Kindheit": (330, 0.6, 0, 0, 320)}
def weit(im, s):
    """sehr weiches Weichzeichnen, gerechnet in Viertelgröße"""
    k = cv2.resize(im, (im.shape[1] // 4, im.shape[0] // 4), interpolation=cv2.INTER_AREA); k = cv2.GaussianBlur(k, (0, 0), s / 4, borderType=cv2.BORDER_REPLICATE)
    return cv2.resize(k, (im.shape[1], im.shape[0]), interpolation=cv2.INTER_CUBIC)
def grund(n):
    """1920x1080: links geht das Bild weich weiter (Farben aus dem Bild, feine Formen von LaMa), rechts unscharf – darauf blendet das scharfe Bild ein"""
    d, s, o, r, w, x, z = lage(n); l = cv2.imread("p_%s.png" % d); a = l[:, x:].astype(np.float32); l = l.astype(np.float32)
    e = cv2.copyMakeBorder(a, 0, 0, x, 0, cv2.BORDER_REFLECT); halb, fern = weit(e, 30), weit(e, 84)
    ra, an, pz, st, ue = BASIS.get(n, (260, 0.6, 0, 0, 320))
    pr = np.percentile(a[:, :ra], pz, axis=1, keepdims=True).astype(np.float32) if pz else a[:, 20:ra].mean(1, keepdims=True)
    pr = np.repeat(pr, 8, 1); pr = cv2.GaussianBlur(pr, (0, 0), 46, borderType=cv2.BORDER_REPLICATE)[:, 4:5]
    t = np.clip((x - np.arange(B)) / x, 0, 1)[None, :, None].astype(np.float32)                                # 0 an der Naht … 1 ganz links
    q = np.clip((t * x) / ue, 0, 1); q = q * q * (3 - 2 * q)
    m = halb * (1 - q) + (pr * (1 - an) + fern * an) * q
    fein = np.zeros_like(m); li = l[:, :x + 200]; fe = li - weit(li, 40); fein[:, :x + 200] = fe * (0.9 - 0.3 * t[:, :x + 200])
    m += fein; m *= 1 - 0.26 * t
    if n == "Space":                                                                                             # Nachthimmel mit zartem Nebel statt der gespiegelten Glut
        zz = np.random.default_rng(23); k = (H // 8, x // 8); ne = np.zeros(k, np.float32)
        for st_, g in ((17, 1.0), (8, .55), (4, .28)):
            f = cv2.GaussianBlur(zz.normal(0, 1, k).astype(np.float32), (0, 0), st_, borderType=cv2.BORDER_REFLECT); ne += g * (f - f.mean()) / f.std()
        ne = cv2.resize(cv2.GaussianBlur(ne, (0, 0), 2), (x, H), interpolation=cv2.INTER_CUBIC); ne = np.clip((ne + 0.35) / 2.6, 0, 1)[:, :, None]
        nacht = np.array([28, 10, 15], np.float32) + ne * np.array([84, 28, 62], np.float32) + np.clip(ne - .55, 0, 1) * np.array([40, 30, 90], np.float32)
        v = np.clip((t[:, :x] * x - 4) / 120, 0, 1); v = v * v * (3 - 2 * v); m[:, :x] = m[:, :x] * (1 - v) + nacht * v
    if st:                                                                                                       # Sternenhimmel geht weiter
        zz = np.random.default_rng(5); im = np.zeros((H * 2, x * 2, 3), np.uint8)
        for i in range(st):
            f = 0.25 + 0.75 * zz.random() ** 2; c = [(255, 235, 225), (255, 200, 190), (240, 190, 240)][zz.integers(3)]
            cv2.circle(im, (int(zz.random() * x * 2), int(zz.random() ** 1.2 * H * 2)), 1 if zz.random() < .7 else 2, tuple(int(v * f) for v in c), -1, cv2.LINE_AA)
        im = cv2.resize(im, (x, H), interpolation=cv2.INTER_AREA).astype(np.float32); m[:, :x] += (im + weit(im, 6) * 3) * np.clip(t[:, :x] * 6, 0, 1)
    rau = np.random.default_rng(7).normal(0, 1.1, (H, B, 1)).astype(np.float32)                                  # feines Korn gegen Streifen
    return np.clip(m + rau, 0, 255).astype(np.uint8)
def naht(n, w):
    na = 230; m = np.clip((np.arange(w) - 6) / na, 0, 1); return (m * m * (3 - 2 * m))[None, :, None].astype(np.float32)
def bild(n, im, g=None):
    d, s, o, r, w, x, z = lage(n); g = (grund(n) if g is None else g).copy(); a = schneiden(im, n); m = naht(n, w)
    g[:, x:] = (g[:, x:].astype(np.float32) * (1 - m) + a * m).astype(np.uint8)
    if n in UNTEN: g = (g.astype(np.float32) * UNTEN[n] + weich_unten(n, g) * (1 - UNTEN[n])).astype(np.uint8)
    return g
def _unten(y0, y1):
    t = np.clip((np.arange(H) - y0) / (y1 - y0), 0, 1); return (1 - t * t * (3 - 2 * t))[:, None, None].astype(np.float32)
UNTEN = {"Komödien": _unten(500, 650)}       # der halbe Kopf und die Torte lugten hinter den Kacheln hervor (Meldung Lukas 23.12.2026)
_wu = {}
def weich_unten(n, g):
    if n not in _wu:
        d, s, o, r, w, x, z = lage(n); q = g[360:560].astype(np.float32).mean((0, 1), keepdims=True); _wu[n] = np.repeat(np.repeat(q * 0.55, H, 0), B, 1)
    return _wu[n]
def app(f, titel, wand=None):
    """so liegt später die Oberfläche darüber (hellere Verläufe bei Kategorien)"""
    f = f.astype(np.float32); y, x = np.mgrid[0:H, 0:B].astype(np.float32); D = np.array([8, 6, 5], np.float32)
    if wand is None:
        a = np.interp(x[0] / 1250, [0, .5, 1], [.50, .30, 0])[None, :, None]; f = f * (1 - a) + D * a
        a = np.interp((1080 - y[:, 0]) / 600, [0, .5, 1], [.92, .62, 0])[:, None, None]; f = f * (1 - a) + D * a
        f = np.clip(f, 0, 255).astype(np.uint8).copy()
        for i in range(8): cv2.rectangle(f, (110 + i * 222, 668), (110 + i * 222 + 196, 962), (70, 66, 62), -1)
        cv2.putText(f, titel, (106, 400), cv2.FONT_HERSHEY_DUPLEX, 3.6, (255, 255, 255), 8, cv2.LINE_AA)
    else:
        f = np.roll(f, -wand, 0); f[H - wand:] = D
        a = np.interp(y[:, 0], [0, 280, 386, H], [.10, .15, .85, .85])[:, None, None]; f = f * (1 - a) + D * a
        a = np.interp(x[0], [0, 1000], [.45, 0])[None, :, None] * (y[:, :1, None] < 386); f = f * (1 - a) + D * a
        f = np.clip(f, 0, 255).astype(np.uint8).copy()
        for i in range(5):
            for j in range(4): cv2.rectangle(f, (110 + i * 354, 372 + j * 208), (110 + i * 354 + 334, 372 + j * 208 + 188), (70, 66, 62), -1)
        cv2.putText(f, titel, (106, 210), cv2.FONT_HERSHEY_DUPLEX, 3, (255, 255, 255), 7, cv2.LINE_AA)
    return f
SCHUB = {"Abenteuer": (120, 260), "Action": (170, 300), "Drama": (150, 300), "Fantasy": (230, 340), "Historienfilme": (30, 160), "Horror": (330, 430), "Kindheit": (120, 260), "Komödien": (10, 110),
         "Kriegsfilme": (190, 290), "Krimi": (0, 40), "Liebesfilme": (220, 330), "Mystery": (50, 170), "Science-Fiction": (90, 190), "Space": (110, 220), "Thriller": (0, 60), "Western": (230, 330)}
if __name__ == "__main__":
    N = sys.argv[2:] or list(KAT); R = []; k = 460 if len(N) > 5 else 920; h = k * 9 // 16
    for n in N:
        f = bild(n, cv2.imread(g2.ROH + "/stills/" + KAT[n][0] + ".png")); q = lambda i: cv2.resize(i, (k, h), interpolation=cv2.INTER_AREA)
        R.append(np.hstack([q(f), q(app(f, n))]) if len(N) <= 5 else np.hstack([q(app(f, n)), q(app(f, n, SCHUB[n][0]))]))
    if len(N) > 5: R = [np.hstack(R[i:i + 2]) for i in range(0, len(R), 2)]
    cv2.imwrite("blatt3.jpg", np.vstack(R), [cv2.IMWRITE_JPEG_QUALITY, 88])
