#!/usr/bin/env python3
"""Bild nach links (und wenn nötig oben/unten) weitermalen lassen: LaMa, in Schritten. aussen.py [Name …]"""
import sys, os, json, time, numpy as np, cv2, torch
torch.set_num_threads(2)
ROH = "/home/claude/arbeit/chatgpt/roh"
sys.path.insert(0, "/home/claude/arbeit/chatgpt"); import genre_medien as gm
L = torch.jit.load("/home/claude/modelle/big-lama.pt", map_location="cpu").eval()
def lama(bild, maske):
    """bild BGR uint8, maske 0/255 (255 = neu malen), Größe Vielfaches von 8"""
    a = torch.from_numpy(bild[:, :, ::-1].astype(np.float32).transpose(2, 0, 1) / 255)[None]; m = torch.from_numpy((maske > 0).astype(np.float32))[None, None]
    with torch.no_grad(): o = L(a * (1 - m), m)[0].numpy().transpose(1, 2, 0)
    return np.clip(o[:, :, ::-1] * 255, 0, 255).astype(np.uint8)
def malen(teil, x0, schritt=192, kontext=640, h=576):
    """teil = Bild rechts (1080 hoch, Breite 1920-x0). Ergebnis 1920x1080, links gemalt."""
    k = h / 1080; b = 1024; xk = int(round(x0 * k)) // 8 * 8
    c = np.zeros((h, b, 3), np.uint8); r = cv2.resize(teil, (b - xk, h), interpolation=cv2.INTER_AREA); c[:, xk:] = r
    x = xk
    while x > 0:
        n = max(0, x - schritt); e = min(b, x + kontext); e = n + (e - n) // 8 * 8
        f = c[:, n:e].copy(); m = np.zeros(f.shape[:2], np.uint8); m[:, :x - n + 4] = 255
        o = lama(f, m); f[m > 0] = o[m > 0]; c[:, n:e] = f; x = n
    return cv2.resize(c, (1920, 1080), interpolation=cv2.INTER_CUBIC)
if __name__ == "__main__":
    for n in sys.argv[1:] or list(gm.KAT):
        t = time.time(); d, s, oben, w, hh, x = gm.lage(n)
        im = cv2.imread(os.path.join(ROH, "stills", d + ".png")); a = gm.zuschneiden(im, n)
        if hh < 1080: a = cv2.copyMakeBorder(a, 0, 1080 - hh, 0, 0, cv2.BORDER_REFLECT)
        z = malen(a, x); m = np.clip((np.arange(1920) - x) / 90, 0, 1)[None, :, None]; g = z.copy(); g[:, x:] = a
        g = (z * (1 - m) + g * m).astype(np.uint8); cv2.imwrite("a_%s.jpg" % d, g, [cv2.IMWRITE_JPEG_QUALITY, 92]); print(n, round(time.time() - t, 1), "s", flush=True)
