package de.lukas.kino;

import android.app.Activity;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.OptIn;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bewegte Bilder hinter den Kategorien (Bilder und Videos von Lukas, 23.12.2026): Bleibt man auf einer Kategorie stehen
 * oder öffnet sie, läuft hinter der Oberfläche leise ein kurzes Video in Schleife.
 *
 * Aufbau: Das Video liegt in einer eigenen Ansicht UNTER der gezeichneten Bühne. Solange es noch nicht bereit ist, malt die
 * Bühne das ruhige Bild darüber – es ist genau das erste Bild des Videos, darum sieht man keinen Sprung. Dann blendet die
 * Bühne das ruhige Bild aus.
 *
 * Die Videos (1920x1080, ohne Ton, je 1–3 MB) liegen auf dem Pi unter /share/kino/genre und werden einmal auf den Fernseher
 * kopiert. genre.json daneben sagt, welche Kategorie welches Video hat und wie weit das Bild in der geöffneten Kategorie nach
 * oben rutscht. Fehlt sie, bleibt alles wie vorher (gezeichnete Szenen mit GenreEffekt). Gebaut mit
 * werkzeuge/genre_kunst/genre_medien.py.
 */
@OptIn(markerClass = UnstableApi.class)
final class GenreVideo {

    private static final String TAG = "GenreVideo", QUELLE = Familie.BASIS + "genre/";
    private static final long WARTEN = 420;                  // so lange muss man auf der Kategorie stehen bleiben
    private static final int RUNDEN = 110;                   // nach etwa zehn Minuten ohne Taste reicht es (Strom, Wärme)

    /** So endet die Datei mit dem eigenen Schriftzug einer Kategorie (durchsichtiges Bild, doppelt so groß wie auf der Bühne). */
    static final String TITEL = "_titel.webp";

    private static final class Eintrag {
        String datei;
        float gross, klein;
        float[] titel;
    }

    // bleibt beim Verlassen des Filmbereichs erhalten
    private static final Map<String, Eintrag> LISTE = new ConcurrentHashMap<>();
    private static volatile String stand = "";
    private static final AtomicBoolean LAEDT = new AtomicBoolean();
    private static volatile long geladen;

    private Activity activity;
    private Runnable neuMalen;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Set<String> kaputt = new HashSet<>();
    private TextureView bild;
    private ExoPlayer player;
    private String wunsch, spielt;           // gewünschte Kategorie, geladenes Video
    private boolean bereit, vorn;
    private int runden;

    GenreVideo(Activity a, Runnable neuMalen) {
        activity = a;
        this.neuMalen = neuMalen;
    }

    /** Video-Ansicht unten, Bühne oben drauf. */
    View rahmen(View buehne) {
        FrameLayout f = new FrameLayout(activity);
        f.setBackgroundColor(0xFF07080B);
        bild = new TextureView(activity);
        bild.setOpaque(true);
        bild.setVisibility(View.INVISIBLE);
        f.addView(bild, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        f.addView(buehne, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return f;
    }

    // ------------------------------------------------------------------ Liste

    static boolean kennt(String genre) {
        return genre != null && LISTE.containsKey(genre);
    }

    /** Wie weit rutscht das Bild in der geöffneten Kategorie nach oben (Bühnen-Pixel)? */
    static float schub(String genre, boolean gross) {
        Eintrag e = LISTE.get(genre);
        return e == null ? GenreEffekt.wandHub(genre, gross) : gross ? e.gross : e.klein;
    }

    /**
     * Eigener Schriftzug der Kategorie (seit 24.12.2026, Horror mit Spinnweben …): {Breite, Höhe, Rand links bis zum Textanfang,
     * Grundlinie} in Bühnen-Pixeln bei 130 px Schrift. null = keiner da, dann steht der Name in normaler Schrift. Zu diesen
     * Kategorien gehören auch die neuen Hintergründe, die links weitergehen – darüber liegen dann nur helle Verläufe.
     */
    static float[] titel(String genre) {
        Eintrag e = genre != null ? LISTE.get(genre) : null;
        return e != null ? e.titel : null;
    }

    static String titelUrl(String genre) {
        Eintrag e = genre != null ? LISTE.get(genre) : null;
        return e != null && e.titel != null ? QUELLE + e.datei + TITEL + "?v=" + stand : null;
    }

    /** Alle Schriftzüge schon einmal auf den Fernseher holen, damit beim Blättern keiner nachkommt. */
    static void titelVorab(Bilder bilder) {
        for (String g : LISTE.keySet()) bilder.vorab(titelUrl(g));
    }

    /** genre.json holen und die Videos nach und nach auf den Fernseher kopieren. Blockiert – nur im Hintergrund. */
    static void laden(File cache) {
        if (geladen > 0 && android.os.SystemClock.uptimeMillis() - geladen < 20 * 60_000L) return;
        if (!LAEDT.compareAndSet(false, true)) return;
        try {
            JSONObject o = new JSONObject(Jellyfin.holen(QUELLE + "genre.json?t=" + System.currentTimeMillis()));
            JSONObject k = o.optJSONObject("kategorien");
            if (k == null) return;
            stand = o.optString("stand", "1");
            Set<String> da = new HashSet<>();
            for (Iterator<String> it = k.keys(); it.hasNext(); ) {
                String n = it.next();
                JSONObject x = k.optJSONObject(n);
                if (x == null) continue;
                Eintrag e = new Eintrag();
                e.datei = x.optString("datei");
                JSONArray s = x.optJSONArray("schub");
                e.gross = s != null ? (float) s.optDouble(0, 60) : 60;
                e.klein = s != null ? (float) s.optDouble(1, 200) : 200;
                JSONObject t = x.optJSONObject("titel");
                if (t != null && t.optInt("b") > 0 && t.optInt("h") > 0)
                    e.titel = new float[]{t.optInt("b"), t.optInt("h"), t.optInt("x"), t.optInt("y")};
                LISTE.put(n, e);
                da.add(n);
            }
            LISTE.keySet().retainAll(da);
            geladen = android.os.SystemClock.uptimeMillis();
            kopieren(new File(cache, "genre"));
        } catch (Exception e) {
            Log.i(TAG, "genre.json nicht da: " + e);
        } finally {
            LAEDT.set(false);
        }
    }

    private static File ablage(File cache, Eintrag e) {
        return new File(new File(cache, "genre"), stand.replaceAll("[^0-9A-Za-z]", "") + "_" + e.datei + ".mp4");
    }

    private static void kopieren(File ordner) throws Exception {
        if (!ordner.isDirectory() && !ordner.mkdirs()) return;
        Set<String> soll = new HashSet<>();
        for (Eintrag e : LISTE.values()) soll.add(ablage(ordner.getParentFile(), e).getName());
        File[] alt = ordner.listFiles();
        if (alt != null) for (File f : alt) if (!soll.contains(f.getName())) f.delete();
        for (Eintrag e : LISTE.values()) {
            File ziel = ablage(ordner.getParentFile(), e);
            if (ziel.length() > 0) continue;
            File neu = new File(ordner, "neu.tmp");
            HttpURLConnection c = (HttpURLConnection) new URL(QUELLE + e.datei + ".mp4?v=" + stand).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(15000);
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(neu)) {
                byte[] puffer = new byte[64 * 1024];
                int n;
                long summe = 0, laenge = c.getContentLength();
                while ((n = in.read(puffer)) > 0) {
                    out.write(puffer, 0, n);
                    summe += n;
                    Thread.sleep(4);         // nebenbei, nicht die Poster ausbremsen
                }
                if (laenge > 0 && summe != laenge) continue;
            } finally {
                c.disconnect();
            }
            if (!neu.renameTo(ziel)) Log.i(TAG, "nicht gespeichert: " + ziel);
        }
    }

    // ------------------------------------------------------------------ Abspielen

    /** Diese Kategorie soll laufen (null = keine). Startet erst, wenn man kurz stehen geblieben ist. */
    void zeigen(String genre) {
        String g = kennt(genre) && !kaputt.contains(genre) ? genre : null;
        if (g == null ? wunsch == null : g.equals(wunsch)) return;
        wunsch = g;
        h.removeCallbacks(starten);
        h.removeCallbacks(anhalten);
        if (g == null) h.postDelayed(anhalten, 700);          // erst noch ausblenden lassen
        else if (vorn) h.postDelayed(starten, WARTEN);
    }

    /** Läuft gerade das Video dieser Kategorie und ist schon ein Bild da? */
    boolean laeuft(String genre) {
        return bereit && genre != null && genre.equals(spielt) && runden < RUNDEN;
    }

    void versatz(float dy) {
        if (bild != null && bild.getTranslationY() != dy) bild.setTranslationY(dy);
    }

    /** Eine Taste wurde gedrückt: falls das Video nach zehn Minuten Ruhe angehalten hat, darf es wieder. */
    void taste() {
        if (runden >= RUNDEN && player != null && wunsch != null) player.play();
        runden = 0;
    }

    private final Runnable starten = () -> {
        String g = wunsch;
        Eintrag e = g != null ? LISTE.get(g) : null;
        if (e == null || !vorn) return;
        runden = 0;
        if (g.equals(spielt) && player != null) {
            player.play();
            return;
        }
        bereit = false;
        spielt = g;
        vorbereiten();
        File f = ablage(activity.getCacheDir(), e);
        Uri u = f.length() > 0 ? Uri.fromFile(f) : Uri.parse(QUELLE + e.datei + ".mp4?v=" + stand);
        bild.setVisibility(View.VISIBLE);
        player.setMediaItem(MediaItem.fromUri(u));
        player.prepare();
        player.play();
    };

    private final Runnable anhalten = () -> {
        bereit = false;
        spielt = null;
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }
        if (bild != null) bild.setVisibility(View.INVISIBLE);
    };

    /** Abspieler schon einmal anlegen (das dauert beim ersten Mal kurz – lieber in einem ruhigen Moment). */
    void vorbereiten() {
        if (player != null || bild == null) return;
        player = new ExoPlayer.Builder(activity)
                .setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(6000, 12000, 200, 400)
                        .setTargetBufferBytes(8 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build())
                .build();
        player.setVolume(0f);
        player.setRepeatMode(Player.REPEAT_MODE_ONE);
        player.setVideoTextureView(bild);
        player.addListener(new Player.Listener() {
            @Override
            public void onRenderedFirstFrame() {
                if (spielt == null) return;
                bereit = true;
                neuMalen.run();
            }

            @Override
            public void onMediaItemTransition(MediaItem m, int grund) {
                if (grund != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return;
                if (++runden == RUNDEN) {
                    neuMalen.run();                               // Bühne blendet auf das ruhige Bild zurück
                    h.postDelayed(() -> {
                        if (runden >= RUNDEN && player != null) player.pause();
                    }, 1500);
                }
            }

            @Override
            public void onPlayerError(PlaybackException e) {
                Log.i(TAG, spielt + ": " + e);
                if (spielt != null) kaputt.add(spielt);           // dann bleibt es beim ruhigen Bild
                bereit = false;
                spielt = null;
                bild.setVisibility(View.INVISIBLE);
                neuMalen.run();
            }
        });
    }

    /** Der Filmbereich ist (wieder) vorn. */
    void an() {
        vorn = true;
        if (wunsch != null) {
            h.removeCallbacks(starten);
            h.postDelayed(starten, WARTEN);
        }
    }

    /** Etwas anderes ist vorn (Film, Trailer, Musik, andere App): Abspieler ganz freigeben, damit der Decoder frei ist. */
    void aus() {
        vorn = false;
        h.removeCallbacks(starten);
        h.removeCallbacks(anhalten);
        bereit = false;
        spielt = null;
        if (player != null) {
            player.release();
            player = null;
        }
        if (bild != null) bild.setVisibility(View.INVISIBLE);
        neuMalen.run();
    }
}
