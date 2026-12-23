#!/usr/bin/env python3
"""Neue Hintergründe der Kategorien: das Bild geht über (fast) die ganze Breite, links malt LaMa weiter. genre2.py platte|blatt [Name …]"""
import os, sys, json, subprocess, numpy as np, cv2
ROH = "/home/claude/arbeit/chatgpt/roh"; B, H = 1920, 1080
# Name: Datei, Maßstab, oberste Zeile im Original, wie weit das Bild rechts über den Rand hinausgeht (Original-Pixel)
KAT = {
 "Abenteuer": ("02-abenteuer", 1.36, 120, 0), "Action": ("01-action", 1.44, 60, 0), "Drama": ("09-drama", 1.22, 330, 0), "Fantasy": ("10-fantasy", 1.30, 40, 0),
 "Historienfilme": ("15-historienfilme", 1.42, 0, 0), "Horror": ("04-horror", 1.20, 440, 0), "Kindheit": ("13-kindheit", 1.24, 150, 0), "Komödien": ("03-komoedien", 1.50, 0, 0),
 "Kriegsfilme": ("14-kriegsfilme", 1.18, 10, 0), "Krimi": ("08-krimi", 1.20, 0, 0), "Liebesfilme": ("12-liebesfilme", 1.30, 560, 0), "Mystery": ("11-mystery", 1.22, 60, 0),
 "Science-Fiction": ("06-science-fiction", 1.16, 0, 0), "Space": ("07-weltraum", 1.16, 30, 0), "Thriller": ("05-thriller", 1.20, 0, 0), "Western": ("16-western", 1.40, 130, 0)}
def lage(n):
    d, s, o, r = KAT[n]; w = int(round((1024 - r) * s)) // 2 * 2; return d, s, o, r, w, B - w, int(np.ceil(H / s))
def schneiden(im, n):
    d, s, o, r, w, x, z = lage(n); t = im[o:o + z, :1024 - r]
    if t.shape[0] < z: t = cv2.copyMakeBorder(t, 0, z - t.shape[0], 0, 0, cv2.BORDER_REFLECT)
    g = cv2.resize(t, (w, H), interpolation=cv2.INTER_LANCZOS4); return cv2.addWeighted(g, 1.35, cv2.GaussianBlur(g, (0, 0), 1.6), -0.35, 0)
def frames(d):
    p = subprocess.run(["ffmpeg", "-v", "error", "-i", ROH + "/mp4/" + d + ".mp4", "-pix_fmt", "bgr24", "-f", "rawvideo", "-"], capture_output=True, check=True).stdout
    return np.frombuffer(p, np.uint8).reshape(-1, 1536, 1024, 3)
def platte(n):
    """links weitergemalt aus dem Mittel aller Bilder (ohne herumfliegende Funken), danach Farbe an den Bildrand angleichen und nach links dunkler"""
    import aussen
    d, s, o, r, w, x, z = lage(n); m = np.clip(frames(d)[::6].astype(np.float32).mean(0), 0, 255).astype(np.uint8); a = schneiden(m, n)
    g = aussen.malen(a, x, schritt=max(64, int(x * 576 / 1080) + 8), kontext=760).astype(np.float32)
    rand = cv2.GaussianBlur(a[:, :60].astype(np.float32).mean(1, keepdims=True), (1, 0), 0, sigmaY=60) if False else a[:, :90].astype(np.float32).mean((0, 1), keepdims=True)
    li = g[:, :x]; ist = cv2.GaussianBlur(li, (0, 0), 90); f = np.clip((x - np.arange(x)) / x, 0, 1)[None, :, None] * 0.75
    g[:, :x] = np.clip(li + (rand * 0.85 - ist) * f, 0, 255)
    cv2.imwrite("p_%s.png" % d, np.clip(g, 0, 255).astype(np.uint8)); print(n, "x0", x, flush=True)
def bild(n, im):
    d, s, o, r, w, x, z = lage(n); g = cv2.imread("p_%s.png" % d); a = schneiden(im, n); na = 170
    m = np.clip(np.arange(w) / na, 0, 1); m = (m * m * (3 - 2 * m))[None, :, None]; t = g[:, x:].astype(np.float32); g[:, x:] = (t * (1 - m) + a * m).astype(np.uint8); return g
if __name__ == "__main__":
    N = sys.argv[2:] or list(KAT)
    if sys.argv[1] == "platte":
        for n in N: platte(n)
    if sys.argv[1] == "blatt":
        k = 800; R = []
        for n in N: R.append(cv2.resize(bild(n, cv2.imread(ROH + "/stills/" + KAT[n][0] + ".png")), (k, k * 9 // 16), interpolation=cv2.INTER_AREA))
        while len(R) % 3: R.append(R[0] * 0)
        cv2.imwrite("blatt.jpg", np.vstack([np.hstack(R[i:i + 3]) for i in range(0, len(R), 3)]), [cv2.IMWRITE_JPEG_QUALITY, 88])
