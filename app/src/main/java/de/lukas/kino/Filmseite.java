package de.lukas.kino;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;

import java.util.Random;

/**
 * Hintergrund der neuen Filmansicht (Pilot bei Horror, 23.12.2026, Entwurf mit Lukas abgestimmt): Das Szenenbild steht nicht mehr
 * hinter der Schrift, sondern hat rechts seinen eigenen Platz und läuft links und unten weich aus. Es wird je Film so geschoben, dass
 * das Wichtige (Gesicht, Monster – Bereich aus katalog.json) neben dem Text frei steht. Der ganze Bildschirm nimmt dahinter die
 * Farben des Films an. Das Ergebnis ist ein einziges fertiges Bild 1920x1080, einmal gerechnet – beim Zeichnen kostet es nichts.
 * Gleich gebaut wie {@code .seite} in lg/web/app.css.
 */
final class Filmseite {
    static final int TEXT_BREITE = 630;
    /** Hier fängt rechts vom Text der freie Platz an, hier soll die Mitte des Motivs stehen. */
    private static final float FREI = 830, ZIEL = 1345;

    private Filmseite() {
    }

    /** Wo das Bild liegt: {links, Breite, Höhe, Länge des Auslaufs links}. bereich = {links, rechts, Mitte} als Anteil der Bildbreite. */
    static float[] lage(float[] bereich) {
        float l = 0.3f, r = 0.8f, m = 0.55f;
        if (bereich != null && bereich.length == 3 && bereich[1] > bereich[0]) {
            l = bereich[0];
            r = bereich[1];
            m = bereich[2];
        }
        float w = Math.min(1520, Math.max(1160, 1085 / Math.max(0.05f, r - l)));
        float x = Math.max(Math.max(ZIEL - m * w, FREI - l * w), 1920 - w);
        x = Math.min(x, 930);
        float aus = Math.min(470, Math.max(230, l * w * 1.35f));
        return new float[]{x, w, w * 9f / 16f, aus};
    }

    static Bitmap bauen(Bitmap bild, float[] bereich) {
        float[] g = lage(bereich);
        Bitmap ziel = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(ziel);
        c.drawColor(0xFF050608);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);

        // 1. Farben des Films über den ganzen Bildschirm: winzig klein, mehrfach verwischt, wieder groß
        Bitmap k = Bitmap.createScaledBitmap(bild, 64, 36, true);
        if (k.getConfig() != Bitmap.Config.ARGB_8888) k = k.copy(Bitmap.Config.ARGB_8888, true);
        weich(k, 3, 3);
        Bitmap mittel = Bitmap.createScaledBitmap(k, 320, 180, true);
        weich(mittel, 7, 2);
        ColorMatrix f = new ColorMatrix();
        f.setSaturation(1.3f);
        ColorMatrix hell = new ColorMatrix();
        hell.setScale(0.56f, 0.56f, 0.56f, 1f);
        f.postConcat(hell);
        p.setColorFilter(new ColorMatrixColorFilter(f));
        Matrix m = new Matrix();
        m.setScale(2240f / 320, 1260f / 180);
        m.postTranslate(-160, -90);
        c.drawBitmap(mittel, m, p);
        p.setColorFilter(null);
        c.drawColor(0x5C050608);

        // 2. das Szenenbild rechts, links und unten weich auslaufend
        float x = g[0], w = g[1], h = g[2], aus = g[3];
        int ebene = c.saveLayer(x, 0, 1920, h, null);
        float sk = Math.max(w / bild.getWidth(), h / bild.getHeight());
        m.setScale(sk, sk);
        m.postTranslate(x + (w - bild.getWidth() * sk) / 2f, (h - bild.getHeight() * sk) / 2f);
        c.save();
        c.clipRect(x, 0, x + w, h);
        c.drawBitmap(bild, m, p);
        c.restore();
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        p.setShader(new LinearGradient(x, 0, x + aus, 0, new int[]{0x00000000, 0x29000000, 0x99000000, 0xFF000000},
                new float[]{0f, 0.25f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(x, 0, 1920, h, p);
        p.setShader(new LinearGradient(0, h - 250, 0, h, new int[]{0xFF000000, 0xB8000000, 0x38000000, 0x00000000},
                new float[]{0f, 0.4f, 0.76f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(x, 0, 1920, h, p);
        p.setXfermode(null);
        c.restoreToCount(ebene);

        // 3. links und unten etwas dunkler, damit Text und „Passt dazu“ gut lesbar sind
        p.setShader(new LinearGradient(0, 0, 1000, 0, new int[]{0x85050608, 0x66050608, 0x00050608}, new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 1000, 1080, p);
        p.setShader(new LinearGradient(0, 1080, 0, 660, new int[]{0xBD050608, 0x6B050608, 0x00050608}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 660, 1920, 1080, p);
        p.setShader(null);

        // 4. ein Hauch Korn, sonst sieht man in den dunklen Verläufen Streifen
        Bitmap korn = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
        int[] px = new int[128 * 128];
        Random z = new Random(7);
        for (int i = 0; i < px.length; i++) px[i] = z.nextBoolean() ? 0x05FFFFFF : 0x07000000;
        korn.setPixels(px, 0, 128, 0, 0, 128, 128);
        p.setShader(new android.graphics.BitmapShader(korn, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        c.drawRect(0, 0, 1920, 1080, p);
        p.setShader(null);
        return ziel;
    }

    /** Einfaches Weichzeichnen (Mittelwert über radius, mehrere Durchgänge ≈ Gauß). */
    private static void weich(Bitmap b, int radius, int mal) {
        int w = b.getWidth(), h = b.getHeight();
        int[] a = new int[w * h], z = new int[w * h];
        b.getPixels(a, 0, w, 0, 0, w, h);
        for (int i = 0; i < mal; i++) {
            zeilen(a, z, w, h, radius);
            zeilen(z, a, h, w, radius);
        }
        b.setPixels(a, 0, w, 0, 0, w, h);
    }

    /** Zeilenweise mitteln und dabei drehen (Zeilen werden Spalten) – zweimal angewandt ist das Bild wieder richtig herum. */
    private static void zeilen(int[] a, int[] z, int w, int h, int r) {
        int n = 2 * r + 1;
        for (int y = 0; y < h; y++) {
            int rr = 0, gg = 0, bb = 0;
            for (int i = -r; i <= r; i++) {
                int q = a[y * w + Math.max(0, Math.min(w - 1, i))];
                rr += (q >> 16) & 255;
                gg += (q >> 8) & 255;
                bb += q & 255;
            }
            for (int x = 0; x < w; x++) {
                z[x * h + y] = 0xFF000000 | (rr / n) << 16 | (gg / n) << 8 | bb / n;
                int ein = a[y * w + Math.min(w - 1, x + r + 1)], raus = a[y * w + Math.max(0, x - r)];
                rr += ((ein >> 16) & 255) - ((raus >> 16) & 255);
                gg += ((ein >> 8) & 255) - ((raus >> 8) & 255);
                bb += (ein & 255) - (raus & 255);
            }
        }
    }

    /** Heller Farbton passend zum Film (für den Spruch): die häufigste kräftige Farbe des Bildes. */
    static int akzent(Bitmap bild) {
        Bitmap k = Bitmap.createScaledBitmap(bild, 96, 54, true);
        int[] px = new int[96 * 54];
        k.getPixels(px, 0, 96, 0, 0, 96, 54);
        float[] hsv = new float[3], topf = new float[36];
        float summe = 0;
        for (int q : px) {
            Color.colorToHSV(q, hsv);
            float mx = hsv[2], mn = mx * (1 - hsv[1]), l = (mx + mn) / 2;
            float s = mx == mn ? 0 : (mx - mn) / (1 - Math.abs(2 * l - 1) + 1e-4f);
            if (mx <= 0.18f || s <= 0.25f) continue;
            topf[(int) (hsv[0] / 10f) % 36] += s * mx;
            summe += s * mx;
        }
        if (summe < 18) return 0xFFE9E4DC;
        int best = 0;
        float wert = -1;
        for (int i = 0; i < 36; i++) {
            float v = topf[i] + (topf[(i + 35) % 36] + topf[(i + 1) % 36]) / 2f;
            if (v > wert) {
                wert = v;
                best = i;
            }
        }
        // Farbton behalten, Helligkeit und Sättigung fest (HSL 74 % / 86 %)
        float c = (1 - Math.abs(2 * 0.74f - 1)) * 0.86f, mx = 0.74f + c / 2;
        return Color.HSVToColor(new float[]{best * 10 + 5, c / mx, mx});
    }
}
