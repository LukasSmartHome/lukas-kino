#!/usr/bin/env python3
"""Baut die neuen Kategorie-Hintergründe: aus3/<name>.mp4, .webp, _breit.jpg. bauen3.py [Name …]"""
import json, os, subprocess, sys, time, numpy as np, cv2
import genre2 as g2, genre3 as g3
from genre2 import KAT, B, H, lage, frames
cv2.setNumThreads(2); AUS = "aus3"; os.makedirs(AUS, exist_ok=True); UEBER = 12; WS = 0.70
def schleife(roh):
    n = len(roh) - UEBER
    for i in range(n):
        if i < UEBER: t = (i + 1) / (UEBER + 1); yield cv2.addWeighted(roh[n + i], 1 - t, roh[i], t, 0)
        else: yield roh[i]
def scharf(im, n):
    d, s, o, r, w, x, z = lage(n); t = im[o:o + z, :1024 - r]
    if t.shape[0] < z: t = cv2.copyMakeBorder(t, 0, z - t.shape[0], 0, 0, cv2.BORDER_REFLECT)
    g = cv2.resize(t, (w, H), interpolation=cv2.INTER_CUBIC); return cv2.addWeighted(g, 1.35, cv2.GaussianBlur(g, (0, 0), 1.6), -0.35, 0)
def bauen(n):
    d, s, o, r, w, x, z = lage(n); kurz = d.split("-", 1)[1]; t0 = time.time(); roh = frames(d); mitte = np.clip(np.mean(roh[::4].astype(np.float32), 0), 0, 255).astype(np.uint8)
    g3._wu.clear(); grund = g3.grund(n).astype(np.float32); a0 = scharf(mitte, n)
    # links lebt das Licht mit: Unterschied der weichen Farben zum Mittel, gerechnet in Achtelgröße
    def weich(a):
        k = cv2.resize(a, (w // 8, H // 8), interpolation=cv2.INTER_AREA).astype(np.float32); return cv2.GaussianBlur(cv2.copyMakeBorder(k, 0, 0, x // 8, 0, cv2.BORDER_REFLECT), (0, 0), 7)
    w0 = weich(a0); m = g3.naht(n, w); m8 = (np.repeat(m, 3, 2) * 255).astype(np.uint8); m8 = np.repeat(m8, H, 0); i8 = 255 - m8; na = 260
    t = np.clip((x - np.arange(x + na)) / x, 0, 1)[None, :, None].astype(np.float32); staerke = np.repeat((0.85 - 0.35 * t), 3, 2) * (0.0 if n == "Space" else 1.0)
    unten = g3.UNTEN.get(n)
    if unten is not None:
        f = grund.copy().astype(np.uint8); f[:, x:] = cv2.add(cv2.multiply(a0, m8, scale=1 / 255), cv2.multiply(f[:, x:], i8, scale=1 / 255)); dunkel = g3.weich_unten(n, f)
        u8 = np.repeat(np.repeat((unten * 255).astype(np.uint8), B, 1), 3, 2); du = np.clip(dunkel * (1 - unten), 0, 255).astype(np.uint8)
    ziel = AUS + "/" + kurz; webp_x = x + 104
    ff = subprocess.Popen(["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "bgr24", "-s", "1920x1080", "-r", "24", "-i", "-", "-an", "-vf", "scale=out_color_matrix=bt709:out_range=tv",
        "-c:v", "libx264", "-preset", "medium", "-crf", "20", "-maxrate", "9M", "-bufsize", "9M", "-profile:v", "high", "-level", "4.1", "-pix_fmt", "yuv420p", "-g", "66", "-colorspace", "bt709",
        "-color_primaries", "bt709", "-color_trc", "bt709", "-movflags", "+faststart", ziel + ".mp4"], stdin=subprocess.PIPE)
    klein = []; ww = int((1920 - webp_x) * WS) // 2 * 2; hh = int(H * WS) // 2 * 2
    for i, b in enumerate(schleife(roh)):
        a = scharf(b, n); f = grund.copy(); q = cv2.resize(weich(a) - w0, (x // 8 * 8 + w // 8 * 8, H), interpolation=cv2.INTER_CUBIC); f[:, :x + na] += q[:, :x + na] * staerke
        f = np.clip(f, 0, 255).astype(np.uint8); f[:, x:] = cv2.add(cv2.multiply(a, m8, scale=1 / 255), cv2.multiply(f[:, x:], i8, scale=1 / 255))
        if unten is not None: f = cv2.add(cv2.multiply(f, u8, scale=1 / 255), du)
        ff.stdin.write(f.tobytes())
        if i == 0: cv2.imwrite(ziel + "_breit.jpg", f, [cv2.IMWRITE_JPEG_QUALITY, 92])
        if i % 2 == 0: klein.append(cv2.cvtColor(cv2.resize(f[:, webp_x:], (ww, hh), interpolation=cv2.INTER_AREA), cv2.COLOR_BGR2RGB))
    ff.stdin.close(); ff.wait(); t1 = time.time()
    from PIL import Image
    im = [Image.fromarray(k) for k in klein]; im[0].save(ziel + ".webp", save_all=True, append_images=im[1:], duration=83, loop=0, quality=82, method=3)
    gr = lambda e: os.path.getsize(ziel + e) // 1024
    e = {"datei": kurz, "schub": list(g3.SCHUB[n]), "webp_x": webp_x, "naht": 230}; json.dump(e, open(ziel + ".json", "w"))
    print(n, "%.0f + %.0f s" % (t1 - t0, time.time() - t1), "mp4 %d KB, webp %d KB, breit %d KB" % (gr(".mp4"), gr(".webp"), gr("_breit.jpg")), flush=True)
if __name__ == "__main__":
    for n in sys.argv[1:] or list(KAT): bauen(n)
