package de.lukas.kino;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Laedt Poster und Hintergruende vom Jellyfin-Server.
 * Sparsam, weil der TCL nur 2,4 GB Arbeitsspeicher hat: RGB_565 und kleiner Zwischenspeicher im Arbeitsspeicher.
 * Seit 23.12.2026 liegt jedes Bild zusätzlich auf dem Speicher des Fernsehers (höchstens 260 MB) – beim nächsten Mal ist es
 * ohne Netz sofort da. Die Adressen enthalten die Kennung des Bildes, ein neues Bild hat also immer eine neue Adresse.
 */
final class Bilder {

    interface Fertig {
        void bild(String url, Bitmap b);
    }

    private static final long PLATTE_MAX = 260L * 1024 * 1024, PLATTE_ZIEL = 200L * 1024 * 1024;
    private static final long FEHLER_MS = 60_000;     // danach nochmal versuchen (z. B. Pi war kurz beschäftigt)

    private static Bilder instanz;

    private final LruCache<String, Bitmap> cache;
    // Poster und Kacheln in vier Fäden, die großen Bilder (Hintergrund, Logo) eigen, damit sie nicht hinter 60 Postern warten
    private final ExecutorService pool = Executors.newFixedThreadPool(4), grossPool = Executors.newFixedThreadPool(2);
    private final Handler haupt = new Handler(Looper.getMainLooper());
    private final Map<String, Set<Fertig>> wartend = new HashMap<>();
    private final Map<String, Long> fehler = new HashMap<>();
    private Jellyfin jf;
    private volatile File ordner;

    private Bilder() {
        int max = 44 * 1024 * 1024; // 44 MB fuer Bilder
        cache = new LruCache<String, Bitmap>(max) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
    }

    static synchronized Bilder get(Jellyfin jf) {
        if (instanz == null) instanz = new Bilder();
        instanz.jf = jf;
        return instanz;
    }

    /** Ordner für den Zwischenspeicher auf dem Gerät festlegen (einmal beim Start) und alte Bilder aufräumen. */
    void platte(File cacheDir) {
        if (ordner != null || cacheDir == null) return;
        File o = new File(cacheDir, "bilder");
        if (!o.isDirectory() && !o.mkdirs()) return;
        ordner = o;
        pool.execute(this::aufraeumen);
    }

    private void aufraeumen() {
        try {
            File[] l = ordner.listFiles();
            if (l == null) return;
            long summe = 0;
            for (File f : l) summe += f.length();
            if (summe <= PLATTE_MAX) return;
            Arrays.sort(l, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            for (File f : l) {
                if (summe <= PLATTE_ZIEL) break;
                summe -= f.length();
                f.delete();
            }
        } catch (Exception ignored) {
            // dann eben beim nächsten Start
        }
    }

    Bitmap sofort(String url) {
        return url == null ? null : cache.get(url);
    }

    boolean fehlgeschlagen(String url) {
        synchronized (wartend) {
            Long z = fehler.get(url);
            if (z == null) return false;
            if (SystemClock.uptimeMillis() - z < FEHLER_MS) return true;
            fehler.remove(url);
            return false;
        }
    }

    private static boolean gross(String url) {
        return url.contains("fillWidth=1920") || url.contains("/Images/Logo") || url.contains("maxWidth=1920");
    }

    /** Laedt im Hintergrund; ruft fertig auf dem Hauptthread auf (auch null bei Fehler). */
    void laden(final String url, final Fertig fertig) {
        if (url == null) return;
        Bitmap b = cache.get(url);
        if (b != null) {
            if (fertig != null) fertig.bild(url, b);
            return;
        }
        if (fehlgeschlagen(url)) {
            if (fertig != null) fertig.bild(url, null);
            return;
        }
        synchronized (wartend) {
            Set<Fertig> s = wartend.get(url);
            if (s != null) {
                if (fertig != null) s.add(fertig);
                return;
            }
            s = new HashSet<>();
            if (fertig != null) s.add(fertig);
            wartend.put(url, s);
        }
        (gross(url) ? grossPool : pool).execute(() -> {
            Bitmap bild = holen(url);
            if (bild != null) cache.put(url, bild);
            haupt.post(() -> {
                Set<Fertig> s;
                synchronized (wartend) {
                    s = wartend.remove(url);
                    if (bild == null) fehler.put(url, SystemClock.uptimeMillis());
                }
                if (s != null) for (Fertig f : s) f.bild(url, bild);
            });
        });
    }

    /** Nur auf das Gerät holen, nicht in den Arbeitsspeicher (Hintergründe der Nachbarn: beim Weiterblättern sofort da). */
    void vorab(final String url) {
        if (url == null) return;
        final File f = datei(url);
        if (f == null || cache.get(url) != null || f.exists()) return;
        synchronized (wartend) {
            if (!vorabLaeuft.add(url)) return;
        }
        pool.execute(() -> {
            try {
                if (!f.exists()) netz(url, f);
            } catch (Throwable ignored) {
                // war nur ein Vorgriff
            } finally {
                synchronized (wartend) {
                    vorabLaeuft.remove(url);
                }
            }
        });
    }

    private final Set<String> vorabLaeuft = new HashSet<>();

    void leeren() {
        cache.evictAll();
    }

    /** Datei zu einer Adresse (ohne den Teil hinter #, der ist nur für uns). Nur Bilder mit Kennung – die ändern sich nie. */
    private File datei(String url) {
        File o = ordner;
        if (o == null || url == null) return null;
        int k = url.indexOf('#');
        String u = k >= 0 ? url.substring(0, k) : url;
        if (!u.contains("tag=") && !u.contains("?v=")) return null;
        long h = 1125899906842597L;
        for (int i = 0; i < u.length(); i++) h = 31 * h + u.charAt(i);
        return new File(o, Long.toHexString(h) + "_" + u.length());
    }

    private static byte[] alles(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(65536);
        byte[] buf = new byte[32768];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toByteArray();
    }

    private byte[] netz(String url, File f) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(5000);
            c.setReadTimeout(15000);
            if (jf != null && url.startsWith(Jellyfin.SERVER)) c.setRequestProperty("Authorization", jf.authHeader());
            if (c.getResponseCode() != 200) return null;
            byte[] daten = alles(c.getInputStream());
            if (f != null && daten.length > 0) {
                File t = new File(f.getPath() + ".neu" + Thread.currentThread().getId());
                try (FileOutputStream o = new FileOutputStream(t)) {
                    o.write(daten);
                    if (!t.renameTo(f)) t.delete();
                } catch (Exception voll) {
                    t.delete();
                }
            }
            return daten;
        } finally {
            c.disconnect();
        }
    }

    private Bitmap holen(String url) {
        try {
            File f = datei(url);
            byte[] daten = null;
            if (f != null && f.exists()) {
                try {
                    daten = alles(new FileInputStream(f));
                    if (System.currentTimeMillis() - f.lastModified() > 86_400_000L) f.setLastModified(System.currentTimeMillis());
                } catch (Exception kaputt) {
                    daten = null;
                }
            }
            Bitmap b = daten != null && daten.length > 0 ? entpacken(url, daten) : null;
            if (b == null) {
                if (f != null && f.exists()) f.delete();
                daten = netz(url, f);
                b = daten != null ? entpacken(url, daten) : null;
            }
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Bitmap entpacken(String url, byte[] daten) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        // Logos brauchen Transparenz, alles andere spart mit RGB_565 die Haelfte.
        // Ausnahme: die gezeichneten Genre-Bilder (in der Adresse an quality=96 zu erkennen). Ihre weichen Farbverlaeufe
        // zeigen mit RGB_565 deutliche waagerechte Streifen (Meldung Lukas 16.11.2026) – sie brauchen die volle Farbtiefe.
        // Auch die Schriftzüge der Kategorien sind durchsichtig. Sie liegen doppelt so groß auf dem Pi (für die LG-Fernseher),
        // hier reicht die halbe Größe: die Bühne ist 1920 breit.
        boolean titel = url.contains(GenreVideo.TITEL);
        boolean fein = titel || url.contains("/Images/Logo") || url.contains(Jellyfin.FEIN);
        o.inPreferredConfig = fein ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        if (titel) o.inSampleSize = 2;
        Bitmap b = BitmapFactory.decodeByteArray(daten, 0, daten.length, o);
        int k = url.indexOf("#karte=");
        if (b != null && k >= 0 && b.getWidth() > b.getHeight()) {
            // Szenenbild einer Sammlung: nur den Kachel-Ausschnitt behalten (ca. 280 x 400 statt 711 x 400)
            float fokus = 0.5f;
            try {
                fokus = Math.max(0f, Math.min(1f, Float.parseFloat(url.substring(k + 7))));
            } catch (NumberFormatException ignored) {
            }
            int ch = b.getHeight();
            int cw = Math.min(b.getWidth(), Math.round(ch * FilmeActivity.PW / (float) (FilmeActivity.PH - 16)));
            int x = Math.round((b.getWidth() - cw) * fokus);
            Bitmap z = Bitmap.createBitmap(b, x, 0, cw, ch);
            if (z != b) b.recycle();
            return z;
        }
        return b;
    }
}
