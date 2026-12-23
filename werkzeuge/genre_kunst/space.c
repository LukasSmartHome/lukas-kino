// Weltraum-Szene für die Kategorie "Space" (Kachel und Hintergrund): Nebel, Sterne, Gasriese mit Ringen, Mond, Asteroiden.
// gcc -O3 -march=native -ffast-math -fopenmp space.c -o space -lm ; ./space breit|kachel aus.ppm
#include <stdio.h>
#include <stdlib.h>
#include <math.h>
#include <string.h>
typedef struct { float x, y, z; } V;
static inline V v(float x, float y, float z) { V a = {x, y, z}; return a; }
static inline V add(V a, V b) { return v(a.x + b.x, a.y + b.y, a.z + b.z); }
static inline V mul(V a, float f) { return v(a.x * f, a.y * f, a.z * f); }
static inline float dot(V a, V b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
static inline V cross(V a, V b) { return v(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x); }
static inline V norm(V a) { return mul(a, 1.f / sqrtf(dot(a, a) + 1e-12f)); }
static inline float cl(float x, float a, float b) { return x < a ? a : x > b ? b : x; }
static inline float ss(float a, float b, float x) { float t = cl((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t); }
static inline float mix(float a, float b, float t) { return a + (b - a) * t; }
static inline V mixv(V a, V b, float t) { return v(mix(a.x, b.x, t), mix(a.y, b.y, t), mix(a.z, b.z, t)); }
static inline V modv(V a, V b) { return v(a.x * b.x, a.y * b.y, a.z * b.z); }
static V hex(unsigned h) { float r = ((h >> 16) & 255) / 255.f, g = ((h >> 8) & 255) / 255.f, b = (h & 255) / 255.f; return v(powf(r, 2.2f), powf(g, 2.2f), powf(b, 2.2f)); }
static unsigned char PT[1024];
static void saat(unsigned s) { int i; for (i = 0; i < 256; i++) PT[i] = i; for (i = 255; i > 0; i--) { s = s * 1664525u + 1013904223u; int j = (s >> 13) % (i + 1); unsigned char t = PT[i]; PT[i] = PT[j]; PT[j] = t; } for (i = 256; i < 1024; i++) PT[i] = PT[i & 255]; }
static inline float gr(int h, float x, float y, float z) { h &= 15; float u = h < 8 ? x : y, w = h < 4 ? y : (h == 12 || h == 14) ? x : z; return ((h & 1) ? -u : u) + ((h & 2) ? -w : w); }
static float pn(float x, float y, float z) {
  int X = (int)floorf(x), Y = (int)floorf(y), Z = (int)floorf(z); x -= X; y -= Y; z -= Z; X &= 255; Y &= 255; Z &= 255;
  float a = x * x * x * (x * (x * 6 - 15) + 10), b = y * y * y * (y * (y * 6 - 15) + 10), c = z * z * z * (z * (z * 6 - 15) + 10);
  int A = PT[X] + Y, AA = PT[A] + Z, AB = PT[A + 1] + Z, B = PT[X + 1] + Y, BA = PT[B] + Z, BB = PT[B + 1] + Z;
  return mix(mix(mix(gr(PT[AA], x, y, z), gr(PT[BA], x - 1, y, z), a), mix(gr(PT[AB], x, y - 1, z), gr(PT[BB], x - 1, y - 1, z), a), b),
             mix(mix(gr(PT[AA + 1], x, y, z - 1), gr(PT[BA + 1], x - 1, y, z - 1), a), mix(gr(PT[AB + 1], x, y - 1, z - 1), gr(PT[BB + 1], x - 1, y - 1, z - 1), a), b), c);
}
static float fbm(V p, int o) { float s = 0, a = .5f; while (o--) { s += a * pn(p.x, p.y, p.z); p = v(p.x * 2.03f + 7.1f, p.y * 2.03f + 3.7f, p.z * 2.03f + 1.3f); a *= .5f; } return s; }
static float rid(V p, int o) { float s = 0, a = .5f, w = 1; while (o--) { float n = 1 - fabsf(pn(p.x, p.y, p.z)); n *= n; s += a * n * w; w = cl(n * 1.6f, 0, 1); p = v(p.x * 2.07f + 5.3f, p.y * 2.07f + 9.1f, p.z * 2.07f + 2.9f); a *= .5f; } return s; }
static double rnd(unsigned *s) { *s ^= *s << 13; *s ^= *s >> 17; *s ^= *s << 5; return (*s & 0xFFFFFF) / 16777216.0; }

static int W, H, SS = 2;
static float CX, CY, R;            // Planet in Pixeln
static V AX, E1, E2, L;            // Achse, Äquator, Licht
static float RI = 1.28f, RA = 2.32f;

static float ring(float r, V *f) {  // Dichte und Farbe der Ringe
  if (r < RI || r > RA) return 0;
  float t = (r - RI) / (RA - RI);
  float d = .55f + .75f * pn(r * 9.f, 3.3f, 1.7f) + .42f * pn(r * 31.f, 8.1f, 2.2f) + .30f * pn(r * 88.f, 1.1f, 6.2f) + .18f * pn(r * 190.f, 4.4f, 9.2f);
  d *= ss(0, .05f, t) * (1 - ss(.93f, 1, t));
  d *= 1 - .92f * (ss(.60f, .615f, t) - ss(.655f, .67f, t));      // große Lücke
  d *= 1 - .8f * (ss(.86f, .865f, t) - ss(.875f, .88f, t));
  d *= mix(.45f, 1.f, ss(.02f, .30f, t));
  *f = mixv(mixv(hex(0x9C8FB8), hex(0xF2D9BC), ss(.05f, .45f, t)), hex(0xB9A6D6), ss(.62f, 1, t));
  return cl(d, 0, 1);
}
static V planet(V n, float *gl) {   // Oberfläche: Wolkenbänder mit Wirbeln
  V p = v(dot(n, E1), dot(n, AX), dot(n, E2));
  float w1 = fbm(v(p.x * 2.1f + 4, p.y * 5.f, p.z * 2.1f), 5), w2 = fbm(v(p.x * 5.f + w1 * 2.2f, p.y * 15.f + 9, p.z * 5.f + w1 * 2.2f), 5);
  float la = p.y + .055f * w1 + .034f * w2;
  // zwei große Stürme
  float st = 0; V s1 = norm(v(.52f, -.30f, .80f)), s2 = norm(v(.86f, .27f, .42f));
  float d1 = sqrtf(powf((p.x - s1.x) * .8f, 2) + powf((p.y - s1.y) * 1.75f, 2) + powf((p.z - s1.z) * .8f, 2)), d2 = sqrtf(powf(p.x - s2.x, 2) + powf((p.y - s2.y) * 1.9f, 2) + powf(p.z - s2.z, 2));
  la += .06f * expf(-d1 * d1 * 40) * sinf(d1 * 60) + .04f * expf(-d2 * d2 * 90) * sinf(d2 * 90);
  st = expf(-d1 * d1 * 95) + .6f * expf(-d2 * d2 * 260);
  float b = .5f + .5f * sinf(la * 17.f + 2.6f * pn(la * 4.2f, 5.5f, .4f) + .7f), b2 = .5f + .5f * sinf(la * 43.f + 4.f * pn(la * 9.f, 1.5f, 7.4f));
  float fein = fbm(v(p.x * 9.f + w2 * 1.6f, la * 72.f, p.z * 9.f), 5);
  float t = cl(.62f * b + .26f * b2 + .62f * fein + .06f, 0, 1);
  V c = mixv(hex(0x6E3B4A), hex(0xC9744E), ss(.02f, .36f, t)); c = mixv(c, hex(0xE9AE7C), ss(.34f, .62f, t)); c = mixv(c, hex(0xFBE6CB), ss(.60f, .95f, t));
  c = mixv(c, hex(0x5A4C86), .72f * ss(.50f, .92f, fabsf(p.y) + .05f * w2));     // Pole kühl violett
  c = mixv(c, hex(0xFFE9D2), cl(st * 1.0f, 0, .85f)); c = mixv(c, hex(0xB8482C), cl(1.5f * (expf(-d1 * d1 * 210)), 0, .75f));
  *gl = t; return c;
}
static float *bild;                 // HDR, W*H*3
static void auf(float *b, int x, int y, V c) { if (x < 0 || y < 0 || x >= W || y >= H) return; float *p = b + 3 * (y * W + x); p[0] += c.x; p[1] += c.y; p[2] += c.z; }
static void weich(float *b, int w, int h, float sg) {  // Gauß, getrennt
  int k = (int)ceilf(sg * 3); float *g = malloc((k + 1) * 4), s = 0; for (int i = 0; i <= k; i++) { g[i] = expf(-.5f * i * i / (sg * sg)); s += i ? 2 * g[i] : g[i]; } for (int i = 0; i <= k; i++) g[i] /= s;
  float *t = malloc(w * h * 12L);
#pragma omp parallel for
  for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) for (int c = 0; c < 3; c++) { float q = b[3 * (y * w + x) + c] * g[0]; for (int i = 1; i <= k; i++) { int a = x - i < 0 ? 0 : x - i, e = x + i >= w ? w - 1 : x + i; q += g[i] * (b[3 * (y * w + a) + c] + b[3 * (y * w + e) + c]); } t[3 * (y * w + x) + c] = q; }
#pragma omp parallel for
  for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) for (int c = 0; c < 3; c++) { float q = t[3 * (y * w + x) + c] * g[0]; for (int i = 1; i <= k; i++) { int a = y - i < 0 ? 0 : y - i, e = y + i >= h ? h - 1 : y + i; q += g[i] * (t[3 * (a * w + x) + c] + t[3 * (e * w + x) + c]); } b[3 * (y * w + x) + c] = q; }
  free(t); free(g);
}
static float fels(V p, float s) {
  V q = v(p.x * (1.f + .22f * sinf(s * 3.1f)), p.y * (1.22f + .16f * sinf(s * 5.3f)), p.z * 1.1f);
  float r = sqrtf(dot(q, q)), d = r - .84f - .30f * pn(q.x * 1.05f + s, q.y * 1.05f, q.z * 1.05f) - .13f * pn(q.x * 2.3f, q.y * 2.3f + s, q.z * 2.3f);
  V n = mul(q, 1.f / (r + 1e-5f));
  for (int i = 0; i < 9; i++) {     // Krater: Kugelkappen
    float a = 2.399f * i + s, z = 1 - 2 * (i + .5f) / 9, w = sqrtf(1 - z * z), g = .20f + .30f * fabsf(sinf(s * 7 + i * 4.7f)); V c = v(w * cosf(a), z, w * sinf(a));
    float e = sqrtf(fmaxf(0, 2 - 2 * dot(n, c))) / g; if (e < 1.35f) d += .20f * g * (e < 1 ? (1 - e * e) : -.55f * (1.35f - e) * (e - 1) * 8 * .4f);
  }
  return d - .028f * fbm(v(p.x * 6.5f + s, p.y * 6.5f, p.z * 6.5f), 4);
}
static void asteroid(float *b, float *al, float cx, float cy, float r, float s, V lf, float hell) {
  int x0 = cx - r * 1.4f, x1 = cx + r * 1.4f, y0 = cy - r * 1.4f, y1 = cy + r * 1.4f; float a = s * 2.4f, ca = cosf(a), sa = sinf(a);
#pragma omp parallel for schedule(dynamic, 4)
  for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
    if (x < 0 || y < 0 || x >= W || y >= H) continue; V so = v(0, 0, 0); float ga = 0;
    for (int q = 0; q < 9; q++) {
      float X = (x + (q % 3 + .5f) / 3 - cx) / r, Y = -(y + (q / 3 + .5f) / 3 - cy) / r, z = 1.35f; int tr = 0;
      if (X * X + Y * Y > 1.7f) continue;
      for (int i = 0; i < 90 && z > -1.35f; i++) { float d = fels(v(X * ca - Y * sa, X * sa + Y * ca, z), s); if (d < .008f) { tr = 1; break; } z -= fmaxf(.008f, d * .6f); }
      if (!tr) continue; float e = .02f; V p = v(X * ca - Y * sa, X * sa + Y * ca, z); float f0 = fels(p, s);
      V n = norm(v(fels(v(p.x + e, p.y, p.z), s) - f0, fels(v(p.x, p.y + e, p.z), s) - f0, fels(v(p.x, p.y, p.z + e), s) - f0)); n = v(n.x * ca + n.y * sa, -n.x * sa + n.y * ca, n.z);
      float di = fmaxf(0, dot(n, L)), rm = powf(1 - cl(n.z, 0, 1), 2.5f) * ss(-.2f, .7f, dot(n, L)); float tx = .72f + .75f * fbm(v(p.x * 5, p.y * 5, p.z * 5), 5);
      V c = mul(modv(hex(0x6B5F62), lf), tx * powf(di, 1.15f) * 2.3f * hell); c = add(c, mul(hex(0x4A48A8), .035f * tx * (1 + .8f * n.y))); c = add(c, mul(lf, rm * .28f * hell)); so = add(so, c); ga += 1;
    }
    if (ga > 0) { float *p = b + 3 * (y * W + x), k = ga / 9; so = mul(so, 1.f / 9); p[0] = p[0] * (1 - k) + so.x; p[1] = p[1] * (1 - k) + so.y; p[2] = p[2] * (1 - k) + so.z; if (al) al[y * W + x] = fmaxf(al[y * W + x], k); }
  }
}
int main(int argc, char **argv) {
  int kachel = argc > 1 && !strcmp(argv[1], "kachel"); saat(kachel ? 4711 : 20261223);
  float roll, neig = .36f;
  if (kachel) { W = 1000; H = 1500; CX = 520; CY = 610; R = 300; roll = -.50f; } else { W = 1920; H = 1080; CX = 1475; CY = 262; R = 178; roll = -.36f; }
  L = norm(v(.74f, .46f, .40f)); V lf = hex(0xFFE7C9);
  V a = v(0, cosf(neig), sinf(neig)); AX = v(a.x * cosf(roll) - a.y * sinf(roll), a.x * sinf(roll) + a.y * cosf(roll), a.z); E1 = norm(cross(AX, v(.2f, .1f, 1))); E2 = cross(E1, AX);
  bild = calloc(W * H * 3L, 4); float M = kachel ? 1000.f : 1080.f;
  // ---- Nebel
#pragma omp parallel for schedule(dynamic, 8)
  for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
    float u = x / M, w = y / M; V p = v(u * 1.55f, w * 1.55f, .3f);
    float q1 = fbm(v(p.x + 1.7f, p.y + 9.2f, .5f), 5), q2 = fbm(v(p.x + 8.3f, p.y + 2.8f, 1.5f), 5);
    float r1 = fbm(v(p.x + 2.4f * q1 + 1.1f, p.y + 2.4f * q2, 2.1f), 6), r2 = fbm(v(p.x + 2.1f * q2 + 5.2f, p.y + 2.1f * q1 + 1.3f, 4.1f), 6);
    float d = ss(-.12f, .42f, r1), m = ss(-.05f, .45f, r2), st = rid(v(p.x * 1.3f + 1.6f * q1, p.y * 1.3f + 1.6f * q2, 7.f), 6);
    float dx = (x - CX) / (kachel ? 640.f : 760.f), dy = (y - CY) / (kachel ? 760.f : 470.f), naeh = expf(-(dx * dx + dy * dy));       // um den Planeten dichter
    float band = kachel ? expf(-powf((w - .45f - .35f * (u - .5f)) * 1.35f, 2)) : expf(-powf((w - .28f + .22f * (u - 1.35f)) * 2.1f, 2)) * ss(.25f, 1.25f, u);
    float g = .25f * naeh + .95f * band * (.35f + .65f * naeh);
    V c = mul(hex(0x2B2866), .52f * g + .035f);
    c = add(c, mul(hex(0x3F6CC4), .92f * g * d * (.22f + .95f * powf(st, 1.35f))));
    c = add(c, mul(hex(0xB24C92), 1.05f * g * m * m * (.18f + 1.15f * powf(st, 1.4f))));
    c = add(c, mul(hex(0xFFA070), 1.55f * g * powf(d * m, 1.5f) * powf(st, 1.6f)));
    float staub = ss(.50f, .86f, rid(v(p.x * 1.1f + 1.1f * q2 + 3, p.y * 1.7f + 1.1f * q1, 3.3f), 6)); c = mul(c, 1 - .72f * staub * ss(.05f, .5f, g));
    float *o = bild + 3 * (y * W + x); o[0] = c.x; o[1] = c.y; o[2] = c.z;
  }
  // ---- Sterne
  unsigned s = 90210; int n = (int)(W * (long)H / 430);
  for (int i = 0; i < n; i++) {
    float x = rnd(&s) * W, y = rnd(&s) * H, h = powf(rnd(&s), 22.f) * 2.5f + .012f + .075f * powf(rnd(&s), 5), t = rnd(&s), sg = .50f + .16f * rnd(&s) + fminf(.75f, h * .34f);
    V c = t < .62f ? mixv(hex(0xFFFFFF), hex(0xBBD0FF), rnd(&s)) : mixv(hex(0xFFF2DC), hex(0xFFC58F), rnd(&s)); int k = (int)ceilf(sg * 3.5f);
    float *pp = bild + 3 * ((int)y * W + (int)x), dicht = pp[0] + pp[1] + pp[2]; h *= .55f + cl(dicht * 2.2f, 0, .9f);
    for (int j = -k; j <= k; j++) for (int l = -k; l <= k; l++) { float ex = (int)x + l + .5f - x, ey = (int)y + j + .5f - y; auf(bild, (int)x + l, (int)y + j, mul(c, h * expf(-.5f * (ex * ex + ey * ey) / (sg * sg)) / (sg * .9f))); }
  }
  int gz = kachel ? 9 : 13;            // helle Sterne mit feinen Strahlen
  for (int i = 0; i < gz; i++) {
    float x = kachel ? 60 + rnd(&s) * 880 : 720 + rnd(&s) * 1180, y = kachel ? 40 + rnd(&s) * 1150 : 24 + rnd(&s) * 520, h = .9f + 1.8f * rnd(&s), len = 13 + 26 * rnd(&s); V c = rnd(&s) < .6f ? hex(0xCFE0FF) : hex(0xFFE3C4);
    float ab = hypotf(x - CX, (y - CY)); if (ab < R * 1.5f) continue;
    for (int j = -60; j <= 60; j++) for (int l = -60; l <= 60; l++) { float e = l * l + j * j, k = 1.9f * expf(-e / 2.6f) + .10f * expf(-e / 90) + .018f * expf(-e / 700); k += .55f * expf(-fabsf(l) / len * 3.2f) * expf(-j * j * 1.5f) + .55f * expf(-fabsf(j) / len * 3.2f) * expf(-l * l * 1.5f); auf(bild, (int)x + l, (int)y + j, mul(c, h * k * .75f)); }
  }
  // ---- Planet und Ringe
  int N = 3; float RO = RA * R * 1.03f;
#pragma omp parallel for schedule(dynamic, 4)
  for (int y = (int)fmaxf(0, CY - RO); y < (int)fminf(H, CY + RO); y++) for (int x = (int)fmaxf(0, CX - RO); x < (int)fminf(W, CX + RO); x++) {
    float *o = bild + 3 * (y * W + x); V hg = v(o[0], o[1], o[2]), so = v(0, 0, 0);
    for (int q = 0; q < N * N; q++) {
      float X = (x + (q % N + .5f) / N - CX) / R, Y = -(y + (q / N + .5f) / N - CY) / R, r2 = X * X + Y * Y, r = sqrtf(r2); V c = hg;
      // Lichthof der Atmosphäre
      float li = (X * L.x + Y * L.y) / (r + 1e-4f) / sqrtf(L.x * L.x + L.y * L.y);
      if (r > 1) { float k = expf(-(r - 1) * 26.f) * ss(-.55f, .95f, li); c = add(c, mul(hex(0xFFC79A), .85f * k)); c = add(c, mul(hex(0x8F7BFF), .20f * expf(-(r - 1) * 7.f) * ss(-.6f, 1, li))); }
      float Z = -(X * AX.x + Y * AX.y) / AX.z, rr = sqrtf(r2 + Z * Z); V rf = v(1, 1, 1); float rd = ring(rr, &rf); V rc = v(0, 0, 0);
      if (rd > 0) { V P = v(X, Y, Z); float bb = dot(P, L), dd = sqrtf(fmaxf(0, dot(P, P) - bb * bb)), sch = bb < 0 ? ss(.965f, 1.03f, dd) : 1; float hl = .50f + .75f * powf(cl(.5f + .5f * (X * L.x + Y * L.y) / rr, 0, 1), 1.5f); rc = mul(modv(rf, lf), (.95f * hl) * mix(.025f, 1, sch)); }
      float nz = r2 < 1 ? sqrtf(1 - r2) : -9;
      if (rd > 0 && (r2 >= 1 || Z < -nz)) { float al = cl(rd * .93f, 0, 1); c = add(mul(c, 1 - al), mul(rc, al)); }   // Ring dahinter
      if (r2 < 1) {
        V nn = v(X, Y, nz); float gl; V t = planet(nn, &gl); float nl = dot(nn, L), di = ss(-.10f, 1.02f, nl) * fmaxf(0, .12f + .88f * nl);
        if (nl > 0) { float tt = -dot(nn, AX) / dot(L, AX); if (tt > 0) { V Q = add(nn, mul(L, tt)); V ff; float rs = ring(sqrtf(dot(Q, Q)), &ff); di *= 1 - .74f * rs; } }
        V k = mul(modv(t, lf), 1.75f * di); k = add(k, mul(modv(t, hex(0x4B3BA0)), .055f));                              // Nebellicht auf der Nachtseite
        float fr = powf(1 - nz, 2.6f); k = add(k, mul(hex(0xFFB98A), fr * ss(-.05f, .85f, nl) * .95f)); k = add(k, mul(hex(0x6A5BFF), powf(1 - nz, 4.f) * .16f));
        c = k;
      }
      if (rd > 0 && r2 < 1 && Z > nz) { float al = cl(rd * .93f, 0, 1); c = add(mul(c, 1 - al), mul(rc, al)); }          // Ring davor
      so = add(so, c);
    }
    o[0] = so.x / (N * N); o[1] = so.y / (N * N); o[2] = so.z / (N * N);
  }
  // ---- Mond
  { float mx = kachel ? 812 : 1058, my = kachel ? 1098 : 128, mr = kachel ? 66 : 31;
    for (int y = my - mr - 8; y < my + mr + 8; y++) for (int x = mx - mr - 8; x < mx + mr + 8; x++) { if (x < 0 || y < 0 || x >= W || y >= H) continue; V so = v(0, 0, 0); float k = 0;
      for (int q = 0; q < 9; q++) { float X = (x + (q % 3 + .5f) / 3 - mx) / mr, Y = -(y + (q / 3 + .5f) / 3 - my) / mr, r2 = X * X + Y * Y; if (r2 > 1) continue; float z = sqrtf(1 - r2), e = .03f; V p = v(X * 2.2f + 3, Y * 2.2f, z * 2.2f);
#define HO(a, b, c) (.55f * fbm(v(a, b, c), 6) - .32f * ss(.62f, .9f, rid(v((a) * .9f + 4, (b) * .9f, (c) * .9f), 3)))
        float h0 = HO(p.x, p.y, p.z); V nn = norm(v(X - (HO(p.x + e, p.y, p.z) - h0) / e * .33f, Y - (HO(p.x, p.y + e, p.z) - h0) / e * .33f, z - (HO(p.x, p.y, p.z + e) - h0) / e * .33f));
        float di = fmaxf(0, dot(nn, L)) * ss(-.02f, .25f, X * L.x + Y * L.y + z * L.z); V c = mul(modv(mixv(hex(0x7F7690), hex(0xE0D3CC), ss(-.3f, .35f, h0)), lf), di * 1.5f); c = add(c, mul(hex(0x40327C), .05f)); so = add(so, c); k += 1; }
      if (k > 0) { float *o = bild + 3 * (y * W + x); k /= 9; o[0] = o[0] * (1 - k) + so.x / 9; o[1] = o[1] * (1 - k) + so.y / 9; o[2] = o[2] * (1 - k) + so.z / 9; } } }
  // ---- Asteroiden (klein im Ring-Umfeld, groß und unscharf vorn)
  { unsigned t = 777; int m = kachel ? 11 : 15;
    for (int i = 0; i < m; i++) { float f = rnd(&t), x, y, r; if (kachel) { x = 30 + 620 * f; y = 985 + 120 * f * f + 120 * (rnd(&t) - .5f); r = 4 + 20 * powf(rnd(&t), 2.6f); } else { x = 1420 + 500 * f; y = 520 - 70 * f + 74 * (rnd(&t) - .5f); r = 3 + 11 * powf(rnd(&t), 2.4f); } asteroid(bild, 0, x, y, r, 3.1f * i + 1, lf, 1.f); }
    float *vb = calloc(W * H * 3L, 4), *va = calloc(W * (long)H, 4); float vg[3][4] = {{kachel ? 118 : 1796, kachel ? 1130 : 470, kachel ? 112 : 66, 11.3f}, {kachel ? 905 : 1880, kachel ? 150 : 84, kachel ? 52 : 40, 5.9f}, {-900, -900, 10, 8.2f}};
    for (int i = 0; i < 3; i++) asteroid(vb, va, vg[i][0], vg[i][1], vg[i][2], vg[i][3], lf, .8f);
    float *v3 = malloc(W * H * 12L); for (long i = 0; i < W * (long)H; i++) v3[3 * i] = v3[3 * i + 1] = v3[3 * i + 2] = va[i]; weich(vb, W, H, kachel ? 1.9f : 1.6f); weich(v3, W, H, kachel ? 1.9f : 1.6f);
    for (long i = 0; i < W * (long)H * 3; i++) bild[i] = bild[i] * (1 - cl(v3[i], 0, 1)) + vb[i]; free(vb); free(va); free(v3); }
  // ---- Raumschiff mit Lichtspur (quadratische Kurve P0 → P1 → P2)
  { float P[6]; if (kachel) { float q[6] = {60, 1290, 300, 1240, 470, 1010}; memcpy(P, q, sizeof P); } else { float q[6] = {880, 560, 1080, 545, 1196, 432}; memcpy(P, q, sizeof P); } float gr_ = kachel ? 1.7f : 1.f;
    int NN = 900; for (int i = 0; i <= NN; i++) { float t = i / (float)NN, a = (1 - t) * (1 - t), bb = 2 * t * (1 - t), cc = t * t, x = a * P[0] + bb * P[2] + cc * P[4], y = a * P[1] + bb * P[3] + cc * P[5], h = powf(t, 3.2f), sg = (.55f + .85f * t) * gr_, sg2 = 5.f * gr_; int k = (int)(sg2 * 2.5f);
      for (int j = -k; j <= k; j++) for (int l = -k; l <= k; l++) { float ex = (int)x + l + .5f - x, ey = (int)y + j + .5f - y, e2 = ex * ex + ey * ey, q = h * (.17f * expf(-.5f * e2 / (sg * sg)) / gr_ + .0032f * expf(-.5f * e2 / (sg2 * sg2)) / gr_); auf(bild, (int)x + l, (int)y + j, mul(mixv(hex(0x4C7DFF), hex(0xBFE6FF), powf(t, 6)), q * 1.7f)); } }
    float dx = P[4] - P[2], dy = P[5] - P[3], ln = sqrtf(dx * dx + dy * dy); dx /= ln; dy /= ln; float sx = P[4] + dx * 17 * gr_, sy = P[5] + dy * 17 * gr_;   // Mitte des Schiffs
    for (int y = sy - 40 * gr_; y < sy + 40 * gr_; y++) for (int x = sx - 40 * gr_; x < sx + 40 * gr_; x++) { if (x < 0 || y < 0 || x >= W || y >= H) continue; float ga = 0; V so = v(0, 0, 0);
      for (int q = 0; q < 16; q++) { float X = (x + (q % 4 + .5f) / 4 - sx) / gr_, Y = (y + (q / 4 + .5f) / 4 - sy) / gr_, a = X * dx + Y * dy, b = -X * dy + Y * dx;   // a = nach vorn, b = quer
        float rumpf = a > -16 && a < 21 ? 3.5f * sqrtf(cl(1 - powf((a - 1) / 20.f, 2), 0, 1)) + (a < -6 ? .8f : 0) : -1, fl = a > -17 && a < 3 ? (3 - a) * .66f : -1; if (a < -13) fl = fminf(fl, 13 - (-13 - a) * 2.f);
        int im = fabsf(b) < rumpf, fg = fabsf(b) < fl; if (!im && !fg) continue; float li = im ? cl(.55f - b / (rumpf + .01f) * .75f, 0, 1) : (b < 0 ? .55f : .16f); V c = im ? mul(hex(0xC9CEDB), .10f + .85f * li) : mul(hex(0x8088A0), .06f + .62f * li);
        if (im && a > 6 && a < 13 && fabsf(b) < 1.5f) c = mul(hex(0x9FE0FF), .75f); if (a < -14.2f && (fabsf(fabsf(b) - 2.4f) < 1.5f)) c = mul(hex(0xD5F2FF), 3.2f); so = add(so, c); ga += 1; }
      if (ga > 0) { float *o = bild + 3 * (y * W + x), k = ga / 16; o[0] = o[0] * (1 - k) + so.x / 16; o[1] = o[1] * (1 - k) + so.y / 16; o[2] = o[2] * (1 - k) + so.z / 16; } } }
  // ---- Überstrahlen (Viertelgröße)
  { int w = W / 4, h = H / 4; float *k = calloc(w * h * 3L, 4), *k2; for (int y = 0; y < h * 4; y++) for (int x = 0; x < w * 4; x++) for (int c = 0; c < 3; c++) { float q = bild[3 * (y * W + x) + c]; k[3 * ((y / 4) * w + x / 4) + c] += fmaxf(0, q - .55f) / 16; }
    k2 = malloc(w * h * 12L); memcpy(k2, k, w * h * 12L); weich(k, w, h, 4); weich(k2, w, h, 18);
    for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) { float fx = cl((x + .5f) / 4 - .5f, 0, w - 1.001f), fy = cl((y + .5f) / 4 - .5f, 0, h - 1.001f); int ix = fx, iy = fy; fx -= ix; fy -= iy; int i2 = ix + 1 < w ? ix + 1 : ix, j2 = iy + 1 < h ? iy + 1 : iy;
      for (int c = 0; c < 3; c++) { float A = mix(mix(k[3 * (iy * w + ix) + c], k[3 * (iy * w + i2) + c], fx), mix(k[3 * (j2 * w + ix) + c], k[3 * (j2 * w + i2) + c], fx), fy), B = mix(mix(k2[3 * (iy * w + ix) + c], k2[3 * (iy * w + i2) + c], fx), mix(k2[3 * (j2 * w + ix) + c], k2[3 * (j2 * w + i2) + c], fx), fy); bild[3 * (y * W + x) + c] += .42f * A + .34f * B; } } free(k); free(k2); }
  // ---- Filmkurve, Korn, Ausgabe
  FILE *f = fopen(argc > 2 ? argv[2] : "aus.ppm", "wb"); fprintf(f, "P6\n%d %d\n255\n", W, H); unsigned kk = 1234567;
  for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) { unsigned char z[3]; float ko = (rnd(&kk) + rnd(&kk) - 1) * .011f; for (int c = 0; c < 3; c++) { float q = bild[3 * (y * W + x) + c] * 1.02f; q = (q * (2.51f * q + .03f)) / (q * (2.43f * q + .59f) + .14f); q = powf(cl(q, 0, 1), 1 / 2.2f); q += ko * (.35f + q * .65f) + (rnd(&kk) - .5f) / 255.f; z[c] = (unsigned char)(cl(q, 0, 1) * 255 + .5f); } fwrite(z, 1, 3, f); }
  fclose(f); return 0;
}
