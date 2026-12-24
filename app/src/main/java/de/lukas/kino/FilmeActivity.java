package de.lukas.kino;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Kino-Bereich von Lukas Kino: eigene Oberflaeche fuer Filme, Serien und Fotos auf dem Jellyfin-Server.
 * Grosses Hintergrundbild, Infos links, Reihen nur mit Bildern, Glas-Seitenleiste (Suche, Filme, Serien, Fotos),
 * Suche mit Bildschirmtastatur und Tippfehler-Toleranz, Foto-Vollbild mit Diashow.
 * Buehne 1920x1080 wie die Startseite, alles selbst gezeichnet (schnell, wenig Speicher).
 */
public class FilmeActivity extends Activity {

    // ------------------------------------------------------------------ Masse der Buehne
    static final int PW = 196, PH = 294;          // Poster 2:3
    static final int QW = 352, QH = 198;          // Querformat 16:9 (Folgen, Fotos, Alben)
    static final int ABSTAND = 26, LINKS = 110, REIHE_Y = 668;
    static final int GELB = 0xFFF2B705;
    static final int GRUEN = 0xFF3DDC68;          // Rahmen um schon gesehene Filme (statt Haken, Wunsch Lukas 16.11.2026)
    static final int POSTER = 0, QUER = 1;

    /** Farben der Kategorien (wie die Sammlungsbilder in Plex und Jellyfin). */
    static final Map<String, Integer> FARBEN = new HashMap<>();

    static {
        FARBEN.put("Action", 0xFFE3261B);
        FARBEN.put("Komödien", 0xFFFFC61A);
        FARBEN.put("Horror", 0xFF4A0F5E);
        FARBEN.put("Thriller", 0xFF3B414B);
        FARBEN.put("Science-Fiction", 0xFF1592C4);
        FARBEN.put("Space", 0xFF3A2C86);                    // Weltraumfilme, seit 23.12.2026 (Wunsch Lukas)
        FARBEN.put("Krimi", 0xFF1D438F);
        FARBEN.put("Drama", 0xFF8E2345);
        FARBEN.put("Abenteuer", 0xFF2E8B3F);
        FARBEN.put("Fantasy", 0xFF6A3DE8);
        FARBEN.put("Mystery", 0xFF2F6E73);
        FARBEN.put("Liebesfilme", 0xFFE8508D);
        FARBEN.put("Familie & Animation", 0xFF3E9BF0);     // alter Name, bis 16.11.2026
        FARBEN.put("Kindheit", 0xFF3E9BF0);                 // neuer Name (Lukas: keine Rubrik „Familie“, lieber Erinnerung)
        FARBEN.put("Kriegsfilme", 0xFF5E6B2B);
        FARBEN.put("Historienfilme", 0xFF9C7442);
        FARBEN.put("Western", 0xFFE9A23B);
        FARBEN.put("Gesehen", 0xFF3E4A5E);
        FARBEN.put("Schlechte Qualität", 0xFF5C4630);
        FARBEN.put("Sammlungen", 0xFF3A3380);
    }

    // ------------------------------------------------------------------ Daten

    static final class Reihe {
        final String titel;
        final String quelle; // wird erst bei Bedarf geladen (samml:, @alle, staffel:, ordner:)
        final int form;
        final List<JSONObject> eintraege = new ArrayList<>();
        int fokus;
        int live;            // so viele Live-Kacheln stehen vorne (nur Weiterschauen)
        int merk;            // so viele Merkliste-Filme stehen hinten (nur Weiterschauen, seit 21.11.2026)
        boolean geladen, laedt;

        Reihe(String titel, String quelle, int form) {
            this.titel = titel;
            this.quelle = quelle;
            this.form = form;
        }

        float abstand() {
            return form == QUER ? QH + 118 : PH + 116;
        }
    }

    static final class Seite {
        final String titel;
        final List<Reihe> reihen = new ArrayList<>();
        int akt;
        float anim;
        String leer; // Text, wenn nichts da ist
        JSONObject kopf; // Serie oder Ordner, zu dem die Seite gehoert

        // Raster (Fotos wie in Plex): jede Reihe ist eine Zeile der Wand, fokus = Spalte
        boolean raster;
        boolean poster;           // Wand aus Film-Postern (Kategorie, Filmreihe, Sammlungen, Gesehen) statt Fotos
        boolean quer;             // Poster-Wand im Netflix-Stil: Querformat-Kacheln mit Logo (Test bei Horror, 23.12.2026)
        int spalten, kw, kh, luecke;
        float kopfAnim = 1f;      // 1 = grosser Kopf (erste Zeile), 0 = kleine Zeile ganz oben
        String kopfInfo = "";     // Zeile unter dem Namen (Zeitraum, Anzahl)
        boolean ohneFilter;       // Merkliste und Gesehen zeigen auch Gesehenes

        Seite(String titel) {
            this.titel = titel;
        }
    }

    // Raster-Masse: Ordner 6 nebeneinander (16:9), Fotos 7 nebeneinander (4:3), wenig Abstand
    static final int ORDNER_SPALTEN = 6, ORDNER_W = 268, ORDNER_H = 151, ORDNER_LUECKE = 17;
    static final int FOTO_SPALTEN = 7, FOTO_W = 230, FOTO_H = 172, FOTO_LUECKE = 14;
    // Live-Kacheln ganz links in Weiterschauen: breiter, mit Abstand zu den normalen Postern
    static final int LIVE_W = 470, LIVE_LUECKE = 64;
    static final int RASTER_OBEN_KLEIN = 112, RASTER_OBEN_GROSS = 300;
    // Poster-Wand (geöffnete Kategorie oder Filmreihe, seit 16.11.2026): 9 Poster nebeneinander über die ganze Fläche
    static final int POSTER_SPALTEN = 9, POSTER_W = 172, POSTER_H = 258, POSTER_LUECKE = 25, POSTER_OBEN_GROSS = 190;
    /** Kategorie mit gezeichneter Szene: in der ersten Zeile gehört das obere Drittel dem Bild (Wunsch Lukas 16.11.2026). */
    static final int SZENE_OBEN_GROSS = 372;

    // Querformat-Wand (Netflix-Stil): 5 Kacheln 16:9 nebeneinander, das Logo steht im Bild immer an derselben Stelle
    static final int QUER_SPALTEN = 5, QUER_W = 334, QUER_H = 188, QUER_LUECKE = 20;

    /** Baut eine Poster-Wand: Filme (und Filmreihen-Kacheln) zeilenweise, 9 nebeneinander (Querformat: 5). */
    static void posterWandFuellen(Seite s, List<JSONObject> eintraege) {
        s.raster = true;
        s.poster = true;
        s.spalten = s.quer ? QUER_SPALTEN : POSTER_SPALTEN;
        s.kw = s.quer ? QUER_W : POSTER_W;
        s.kh = s.quer ? QUER_H : POSTER_H;
        s.luecke = s.quer ? QUER_LUECKE : POSTER_LUECKE;
        s.reihen.clear();
        for (int i = 0; i < eintraege.size(); i += s.spalten) {
            Reihe r = new Reihe("", null, POSTER);
            r.eintraege.addAll(eintraege.subList(i, Math.min(eintraege.size(), i + s.spalten)));
            r.geladen = true;
            s.reihen.add(r);
        }
        s.akt = 0;
        s.anim = 0;
    }

    /** Baut eine Raster-Seite: erst die Ordner, dann Fotos und Videos, zeilenweise. */
    static void rasterFuellen(Seite s, List<JSONObject> eintraege) {
        boolean nurOrdner = true;
        for (JSONObject o : eintraege) if (!o.optBoolean("IsFolder", false)) nurOrdner = false;
        s.raster = true;
        s.spalten = nurOrdner ? ORDNER_SPALTEN : FOTO_SPALTEN;
        s.kw = nurOrdner ? ORDNER_W : FOTO_W;
        s.kh = nurOrdner ? ORDNER_H : FOTO_H;
        s.luecke = nurOrdner ? ORDNER_LUECKE : FOTO_LUECKE;
        s.reihen.clear();
        for (int i = 0; i < eintraege.size(); i += s.spalten) {
            Reihe r = new Reihe("", null, QUER);
            r.eintraege.addAll(eintraege.subList(i, Math.min(eintraege.size(), i + s.spalten)));
            r.geladen = true;
            s.reihen.add(r);
        }
        s.akt = 0;
        s.anim = 0;
    }

    /** Zeitraum der Aufnahmen („3.–12. April 2025“), aus dem Aufnahmedatum der Fotos. */
    static String zeitraum(List<JSONObject> l) {
        String von = null, bis = null;
        for (JSONObject o : l) {
            String d = o.optString("PremiereDate", "");
            if (d.length() < 10 || o.optBoolean("IsFolder", false)) continue;
            d = d.substring(0, 10);
            if (von == null || d.compareTo(von) < 0) von = d;
            if (bis == null || d.compareTo(bis) > 0) bis = d;
        }
        if (von == null) return null;
        String[] monate = {"Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August", "September", "Oktober", "November", "Dezember"};
        try {
            String[] a = von.split("-"), b = bis.split("-");
            int ta = Integer.parseInt(a[2]), tb = Integer.parseInt(b[2]);
            String ma = monate[Integer.parseInt(a[1]) - 1], mb = monate[Integer.parseInt(b[1]) - 1];
            if (von.equals(bis)) return ta + ". " + ma + " " + a[0];
            if (a[0].equals(b[0]) && a[1].equals(b[1])) return ta + ".–" + tb + ". " + ma + " " + a[0];
            if (a[0].equals(b[0])) return ta + ". " + ma + " – " + tb + ". " + mb + " " + a[0];
            return ma + " " + a[0] + " – " + mb + " " + b[0];
        } catch (Exception e) {
            return null;
        }
    }

    static String ordnerName(JSONObject e) {
        return e.optString("Name").trim().replaceAll("\\s+", " ");
    }

    enum Bereich { FILME, SERIEN, MUSIK, MERKLISTE, EMPFOHLEN, FOTOS } // Reihenfolge = Reihenfolge in der Leiste

    enum Ansicht { LADEN, ANMELDEN, FEHLER, LISTE, DETAIL, SUCHE, FOTO }

    private Jellyfin jf;
    private Bilder bilder;
    private Buehne buehne;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService netz = Executors.newFixedThreadPool(2);
    // Titelbilder der Foto-Ordner eigen, damit sie das Öffnen von Ordnern und Reihen nicht ausbremsen
    private final ExecutorService bildSuche = Executors.newFixedThreadPool(2);
    // Rechnen (weichzeichnen) und der große Katalog laufen eigen, damit sie das Öffnen von Seiten nie aufhalten (23.12.2026)
    private final ExecutorService rechnen = Executors.newSingleThreadExecutor(), vorrat = Executors.newSingleThreadExecutor();
    private SharedPreferences titelSpeicher;
    private static final Merkliste merkliste = new Merkliste();   // bleibt zwischen zwei Besuchen im Speicher
    private KinoHa.Waechter auftrag;   // Film vom Dashboard starten (Skript 01g)
    private String[] detailTrailer;          // {youtubeId, titel} zum Film in der Detailansicht
    private String detailTrailerId;
    private String hinweisText;              // kurzer Hinweis unten (z. B. „Auf der Merkliste“)
    private long hinweisBis, familieZeit;

    private Ansicht ansicht = Ansicht.LADEN;
    private Bereich bereich = Bereich.FILME;
    private final Map<Bereich, Seite> startseiten = new EnumMap<>(Bereich.class);
    private final Deque<Seite> stapel = new ArrayDeque<>();
    private Seite seite = new Seite("");
    // Filmreihen (Star Wars, Eberhofer …): Jellyfin-Sammlungen, die keine Genre-Kategorie sind (seit 16.11.2026)
    private volatile List<JSONObject> filmreihen = new ArrayList<>();
    private String filmeId, serienId, fotosId;

    private String qcCode, qcSecret, fehlerText;
    private int detailKnopf;
    private JSONObject detailEintrag;
    private Ansicht detailZurueck = Ansicht.LISTE;

    // Neue Filmansicht (Pilot bei Horror, 23.12.2026): Bild mit eigenem Platz (Filmseite), unten „Passt dazu“
    private boolean detailNeu;                       // dieser Film bekommt sie
    private JSONObject detailVoll;                   // derselbe Film mit Spruch, Schauspielern und Regie (kommt kurz nach dem Öffnen)
    private List<JSONObject> detailDazu = new ArrayList<>();
    private boolean detailUnten;                     // Fokus steht in „Passt dazu“ statt auf den Knöpfen
    private int detailDazuFokus;
    private final java.util.ArrayDeque<Object[]> detailStapel = new java.util.ArrayDeque<>();   // {Film, Platz in „Passt dazu“}
    private final java.util.LinkedHashMap<String, Object[]> seiten = new java.util.LinkedHashMap<>();   // Film-ID → {Bitmap, Akzentfarbe}, höchstens 3
    private boolean ausPlayer;

    // Seitenleiste
    private boolean leiste;
    private int leistePos;
    // Ganz oben in der Leiste Streaming-Apps (Wunsch Lukas 03.11.2026): Prime Video, Netflix, YouTube direkt
    // über der Suche; seit 04.11.2026 Spotify ganz oben. Alle öffnen die echte App (YouTube früher die Webseite
    // youtube.com/tv, YouTubeWebActivity, YT_ALS_WEB). Zurück aus der App landet wieder hier, Leiste offen.
    static final int APPS = 4;
    static final String[][] APP_PAKETE = {
            {"com.spotify.tv.android"},
            {"com.amazon.amazonvideo.livingroom", "com.amazon.firebat"},
            {"com.netflix.ninja"},
            {"com.google.android.youtube.tv", "com.amazon.firetv.youtube"}};
    static final int APP_YOUTUBE = 3;
    static final boolean YT_ALS_WEB = false; // seit 03.11.2026 abends: YouTube öffnet die echte App (Wunsch Lukas)
    // 04.11.2026 (Wunsch Lukas): Überschrift „Lukas Kino“ raus, dafür Spotify oben und Musik unter Serien
    static final String[] LEISTE = {"Spotify", "Prime Video", "Netflix", "YouTube",
            "Suche", "Filme", "Serien", "Musik", "Merkliste", "Empfohlen", "Fotos"};
    private static final float LEISTE_SCHRITT = 84;
    private int appZurueck = -1; // nach der Rückkehr aus einer App die Leiste dort wieder öffnen
    static final int MUSIK_POS = APPS + Bereich.MUSIK.ordinal() + 1; // Platz von „Musik“ in der Leiste
    /** In der Musik-Leiste gewählt (MusikActivity ist dann schon zu), sonst -1. */
    static int nachMusik = -1;
    private boolean ausMusik;

    // Suche
    private final StringBuilder suchText = new StringBuilder();
    private final List<JSONObject> treffer = new ArrayList<>();
    private int tasteZeile, tasteSpalte, trefferFokus;
    private boolean inTreffern;
    private Ansicht sucheZurueck = Ansicht.LISTE;
    static final String[][] TASTEN = {
            {"a", "b", "c", "d", "e", "f"}, {"g", "h", "i", "j", "k", "l"}, {"m", "n", "o", "p", "q", "r"},
            {"s", "t", "u", "v", "w", "x"}, {"y", "z", "ä", "ö", "ü", "ß"}, {"1", "2", "3", "4", "5", "6"},
            {"7", "8", "9", "0", "-", "."}};
    static final int SUCH_SPALTEN = 5;

    // Live: was gerade an den Fernsehern läuft (sensor.kino_jetzt über auftrag.json), ganz links in Weiterschauen
    private final List<JSONObject> liveListe = new ArrayList<>();
    private String liveSig = "";

    // Bewerten (nach dem Film ab 80 % oder über den Knopf in den Details)
    private boolean bew;
    private BewertenKarte bewKarte;   // Zustand und Zeichnen des Fensters (seit 03.11.2026)
    private final List<String> ungesehen = new ArrayList<>(); // in den Details als „nicht gesehen“ markiert (seit 05.11.2026)

    // Foto-Vollbild
    private final List<JSONObject> fotos = new ArrayList<>();
    private int fotoIdx;
    private boolean diashow, fotoInfo;
    private Reihe fotoReihe;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        jf = Jellyfin.get(this);
        bilder = Bilder.get(jf);
        bilder.platte(getCacheDir());
        titelSpeicher = getSharedPreferences("lukaskino_titelbilder2", MODE_PRIVATE);
        buehne = new Buehne(this);
        film = new GenreVideo(this, () -> buehne.invalidate());
        setContentView(film.rahmen(buehne));
        verstecken();
        auftrag = new KinoHa.Waechter(this, this::abspielen, this::liveNeu);
        if (jf.angemeldet()) laden();
        else anmelden();
    }

    @Override
    protected void onResume() {
        super.onResume();
        verstecken();
        if (ausPlayer) {
            ausPlayer = false;
            nachDemFilm();
        }
        if (ausMusik) {
            // zurück aus der Musik: Leiste offen; wurde dort etwas anderes gewählt, gleich dorthin
            ausMusik = false;
            leiste = true;
            leistePos = MUSIK_POS;
            buehne.leisteFokusY = -1;
            int ziel = nachMusik;
            nachMusik = -1;
            if (ziel >= 0 && ziel != MUSIK_POS && ziel < LEISTE.length) {
                leistePos = ziel;
                leisteTaste(KeyEvent.KEYCODE_DPAD_CENTER, true, false);
            }
            buehne.invalidate();
        }
        if (appZurueck >= 0) {
            // zurück aus Spotify, Prime, Netflix oder YouTube: Leiste offen, die App von eben ausgewählt
            leiste = true;
            leistePos = appZurueck;
            appZurueck = -1;
            buehne.leisteFokusY = -1;
            buehne.invalidate();
        }
        if (jf.angemeldet() && familieZeit > 0 && SystemClock.uptimeMillis() - familieZeit > 180_000) netz.execute(this::familieLaden);
        if (jf.angemeldet() && familieZeit > 0) katalogLaden(20 * 60_000L);
        auftrag.an();
        film.an();
        genreVideosLaden();
    }

    @Override
    protected void onPause() {
        super.onPause();
        auftrag.aus();
        film.aus();        // Decoder freigeben, bevor ein Film oder Trailer startet
    }

    /** Liste und Videos der Kategorien im Hintergrund holen (liegt danach auf dem Fernseher). */
    private void genreVideosLaden() {
        final java.io.File ablage = getCacheDir();
        Thread t = new Thread(() -> {
            GenreVideo.laden(ablage);
            h.post(() -> {
                GenreVideo.titelVorab(bilder);
                buehne.invalidate();
            });
        }, "genre-videos");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
        h.postDelayed(() -> {
            if (!isFinishing()) film.vorbereiten();
        }, 3500);
    }

    @Override
    protected void onDestroy() {
        auftrag.aus();
        h.removeCallbacksAndMessages(null);
        netz.shutdownNow();
        bildSuche.shutdownNow();
        rechnen.shutdownNow();
        vorrat.shutdownNow();
        suchFaden.shutdownNow();
        super.onDestroy();
    }

    private void verstecken() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    // ------------------------------------------------------------------ Anmelden (Quick Connect)

    private void anmelden() {
        ansicht = Ansicht.ANMELDEN;
        qcCode = null;
        buehne.invalidate();
        netz.execute(() -> {
            try {
                JSONObject o = jf.quickConnectStart();
                String code = o.getString("Code"), secret = o.getString("Secret");
                h.post(() -> {
                    qcCode = code;
                    qcSecret = secret;
                    buehne.invalidate();
                    h.postDelayed(qcPruefen, 3000);
                });
            } catch (Exception e) {
                fehler("Jellyfin ist nicht erreichbar");
            }
        });
    }

    private final Runnable qcPruefen = new Runnable() {
        @Override
        public void run() {
            if (ansicht != Ansicht.ANMELDEN || qcSecret == null) return;
            final String s = qcSecret;
            final Runnable ich = this;
            netz.execute(() -> {
                try {
                    if (jf.quickConnectBestaetigt(s)) {
                        jf.quickConnectAbschliessen(s);
                        h.post(FilmeActivity.this::laden);
                    } else {
                        h.postDelayed(ich, 3000);
                    }
                } catch (Exception e) {
                    h.postDelayed(ich, 5000);
                }
            });
        }
    };

    private void fehler(String text) {
        h.post(() -> {
            fehlerText = text;
            ansicht = Ansicht.FEHLER;
            buehne.invalidate();
        });
    }

    // ------------------------------------------------------------------ Laden der Bereiche

    // Letzter Stand der Filme-Startseite (bleibt, solange die App im Speicher ist): beim nächsten Öffnen steht sie sofort da
    private static JSONArray vorWeiter, vorNeu, vorSamml;
    private static String vorFilme, vorSerien, vorFotos;

    private void laden() {
        if (vorNeu != null && vorSamml != null && vorWeiter != null) {
            // schon einmal geladen: sofort zeigen, danach still auffrischen
            filmeId = vorFilme;
            serienId = vorSerien;
            fotosId = vorFotos;
            zeigeStart(Bereich.FILME, filmeSeiteAus(vorWeiter, vorNeu, vorSamml));
            netz.execute(() -> {
                try {
                    startHolen();
                    h.post(this::startAuffrischen);
                } catch (Exception e) {
                    if (!jf.angemeldet()) h.post(this::anmelden);
                }
                nachStart();
            });
            return;
        }
        ansicht = Ansicht.LADEN;
        buehne.invalidate();
        netz.execute(() -> {
            try {
                startHolen();
                h.post(() -> zeigeStart(Bereich.FILME, filmeSeiteAus(vorWeiter, vorNeu, vorSamml)));
                nachStart();
            } catch (Exception e) {
                if (!jf.angemeldet()) h.post(this::anmelden);
                else fehler("Jellyfin ist nicht erreichbar");
            }
        });
    }

    /** Alles für die Filme-Startseite holen, die Abfragen laufen gleichzeitig (vorher nacheinander). Blockiert. */
    private void startHolen() throws Exception {
        final Exception[] fehler = new Exception[1];
        final ExecutorService p = Executors.newFixedThreadPool(5);
        try {
            List<java.util.concurrent.Future<?>> l = new ArrayList<>();
            l.add(p.submit(() -> {
                try {
                    JSONArray views = jf.bibliotheken();
                    for (int i = 0; i < views.length(); i++) {
                        JSONObject v = views.getJSONObject(i);
                        String typ = v.optString("CollectionType");
                        if ("movies".equals(typ)) vorFilme = filmeId = v.optString("Id");
                        else if ("tvshows".equals(typ)) vorSerien = serienId = v.optString("Id");
                        else if ("homevideos".equals(typ) || "photos".equals(typ)) vorFotos = fotosId = v.optString("Id");
                    }
                } catch (Exception e) {
                    fehler[0] = e;
                }
            }));
            l.add(p.submit(() -> {
                try {
                    vorNeu = jf.neu();
                } catch (Exception e) {
                    fehler[0] = e;
                }
            }));
            l.add(p.submit(() -> {
                try {
                    vorSamml = jf.sammlungen();
                } catch (Exception e) {
                    fehler[0] = e;
                }
            }));
            l.add(p.submit(FilmeActivity::reihenInfoLaden));
            // Gesehen und Merkliste gehören zur Startseite, die übrigen Familien-Daten kommen danach (nachStart)
            l.add(p.submit(() -> {
                try {
                    Familie.laden();
                    Gesehen.ausHa(jf);
                    merkliste.ausHa(jf);
                } catch (Exception ignored) {
                    // ohne Bewertungen weiter
                }
            }));
            for (java.util.concurrent.Future<?> f : l) {
                try {
                    f.get(12, java.util.concurrent.TimeUnit.SECONDS);
                } catch (java.util.concurrent.TimeoutException spaet) {
                    // Familien-Daten hängen: Seite trotzdem zeigen
                }
            }
            vorWeiter = jf.weiterschauen();   // erst jetzt: braucht „Gesehen“
        } finally {
            p.shutdown();
        }
        if (fehler[0] != null) throw fehler[0];
        if (vorNeu == null || vorSamml == null) throw new Exception("unvollständig");
    }

    /** Was die Startseite nicht sofort braucht: Empfohlen, Meldungen und der große Katalog (Kategorien, Suche). */
    private void nachStart() {
        familieLaden();
        h.postDelayed(() -> katalogLaden(5 * 60_000L), 250);
    }

    /** Katalog laden, wenn er fehlt oder älter ist. Läuft im Hintergrund, danach öffnen Kategorien und Suche sofort. */
    private void katalogLaden(final long aelterAls) {
        if (!Katalog.aelterAls(aelterAls) || vorrat.isShutdown()) return;
        vorrat.execute(() -> {
            if (!Katalog.aelterAls(aelterAls)) return;
            try {
                if (!Katalog.laden(jf)) return;
                h.post(() -> {
                    if (ansicht == Ansicht.SUCHE) suchenJetzt();
                    nachladen();
                    buehne.invalidate();
                });
            } catch (Exception ignored) {
                // dann wie bisher über Jellyfin, beim nächsten Mal neu
            }
        });
    }

    /** Frisch geholte Startseite einsetzen, ohne dass etwas springt: gleiche Reihen, neuer Inhalt. */
    private void startAuffrischen() {
        final Seite start = startseiten.get(Bereich.FILME);
        if (start == null) return;
        List<JSONObject> wl = new ArrayList<>();
        for (int i = 0; i < vorWeiter.length(); i++) if (vorWeiter.optJSONObject(i) != null) wl.add(vorWeiter.optJSONObject(i));
        liveEinsetzen(wl);
        Seite frisch = filmeSeiteAus(vorWeiter, vorNeu, vorSamml);
        for (Reihe r : start.reihen) {
            if (!"Neu".equals(r.titel) && !"Kategorien".equals(r.titel)) continue;
            for (Reihe n : frisch.reihen) {
                if (!r.titel.equals(n.titel) || gleicheIds(r.eintraege, n.eintraege)) continue;
                r.eintraege.clear();
                r.eintraege.addAll(n.eintraege);
                r.fokus = Math.min(r.fokus, Math.max(0, r.eintraege.size() - 1));
            }
        }
        if (seite == start) {
            nachladen();
            fokusGeaendert();
        }
        buehne.invalidate();
    }

    private static boolean gleicheIds(List<JSONObject> a, List<JSONObject> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).optString("Id").equals(b.get(i).optString("Id"))) return false;
            if (a.get(i).optInt("ChildCount", 0) != b.get(i).optInt("ChildCount", 0)) return false;
        }
        return true;
    }

    /** Bereich wechseln (Seitenleiste). Startseiten werden einmal geladen und dann gemerkt. */
    private void bereichOeffnen(Bereich b) {
        stapel.clear();
        if (b == Bereich.MERKLISTE) startseiten.put(Bereich.MERKLISTE, merklisteSeite());
        if (b == Bereich.EMPFOHLEN) startseiten.put(Bereich.EMPFOHLEN, empfohlenSeite());
        if (b == Bereich.MERKLISTE || b == Bereich.EMPFOHLEN) netz.execute(this::familieLaden); // frisch aus HA
        Seite fertig = startseiten.get(b);
        if (fertig != null) {
            bereich = b;
            seite = fertig;
            ansicht = Ansicht.LISTE;
            fokusGeaendert();
            return;
        }
        ansicht = Ansicht.LADEN;
        bereich = b;
        buehne.invalidate();
        netz.execute(() -> {
            try {
                Seite s = b == Bereich.SERIEN ? serienSeite() : b == Bereich.FOTOS ? fotosSeite() : filmeSeite();
                h.post(() -> zeigeStart(b, s));
            } catch (Exception e) {
                fehler("Jellyfin ist nicht erreichbar");
            }
        });
    }

    private void zeigeStart(Bereich b, Seite s) {
        startseiten.put(b, s);
        if (b == Bereich.FILME) liveEinsetzen();
        if (bereich != b) return;
        seite = s;
        ansicht = Ansicht.LISTE;
        nachladen();
        fokusGeaendert();
    }

    private Seite filmeSeite() throws Exception {
        startHolen();
        return filmeSeiteAus(vorWeiter, vorNeu, vorSamml);
    }

    private Seite filmeSeiteAus(JSONArray weiter, JSONArray neu, JSONArray samml) {
        Seite s = new Seite("Filme");
        // Weiterschauen und Merkliste in einer Reihe (Wunsch Lukas 21.11.2026): links was man weiterschauen kann,
        // rechts daneben die Merkliste. Den Merkliste-Teil hängt liveEinsetzen() an (auch nach jeder Änderung).
        Reihe wr = reihe("Weiterschauen", weiter, POSTER);
        merkAnhaengen(wr);
        if (!wr.eintraege.isEmpty()) s.reihen.add(wr);
        s.reihen.add(ohneGesehenes(reihe("Neu", neu, POSTER)));
        boolean qk = Qualitaet.nurLukas() && Qualitaet.anzahl() > 0;
        // Genre-Kategorien und Filmreihen (Star Wars, Eberhofer …) trennen – beides sind in Jellyfin Sammlungen
        List<JSONObject> genres = new ArrayList<>(), reihenL = new ArrayList<>();
        for (int i = 0; i < samml.length(); i++) {
            JSONObject k = samml.optJSONObject(i);
            if (k == null) continue;
            if (istGenre(k)) genres.add(k);
            else if (mehrereFilme(k)) reihenL.add(alsFilmreihe(k));
        }
        filmreihen = reihenL;
        if (!genres.isEmpty() || !reihenL.isEmpty() || Gesehen.anzahl() > 0 || qk) {
            Reihe kat = reiheAus("Kategorien", genres, POSTER);
            if (!reihenL.isEmpty()) kat.eintraege.add(0, sammlungenKachel(reihenL.size()));
            if (Gesehen.anzahl() > 0) kat.eintraege.add(gesehenKachel());
            if (qk) kat.eintraege.add(qualitaetKachel());
            s.reihen.add(kat);
            for (JSONObject k : genres) s.reihen.add(new Reihe(k.optString("Name"), "samml:" + k.optString("Id"), POSTER));
        }
        s.reihen.add(new Reihe("Alle Filme", "@alle", POSTER));
        return s;
    }

    private Seite merklisteSeite() {
        Seite s = new Seite("Merkliste");
        s.ohneFilter = true;
        List<JSONObject> filme = new ArrayList<>(), serien = new ArrayList<>();
        for (JSONObject o : merkliste.liste()) {
            if ("Series".equals(typ(o))) serien.add(o);
            else filme.add(o);
        }
        if (!filme.isEmpty()) s.reihen.add(reiheAus("Filme", filme, POSTER));
        if (!serien.isEmpty()) s.reihen.add(reiheAus("Serien", serien, POSTER));
        if (s.reihen.isEmpty()) s.leer = "Noch nichts gemerkt";
        return s;
    }

    /** Merkliste geändert: Reihe auf der Filme-Startseite und die Merkliste-Seite nachziehen. */
    private void merklisteGeaendert() {
        // Filme-Startseite: die Merkliste steht hinten in der Reihe Weiterschauen (seit 21.11.2026)
        liveEinsetzen();
        Seite alt = startseiten.get(Bereich.MERKLISTE);
        Seite neu = merklisteSeite();
        startseiten.put(Bereich.MERKLISTE, neu);
        if (alt != null && seite == alt) {
            neu.akt = Math.min(alt.akt, Math.max(0, neu.reihen.size() - 1));
            neu.anim = neu.akt;
            seite = neu;
        }
        buehne.invalidate();
    }

    /** Bewertungen, Merkliste und Empfohlen aus Home Assistant holen (blockiert – im Hintergrund). */
    private void familieLaden() {
        try {
            if (familieZeit > 0 || Familie.roh() == null) Familie.laden();   // beim Start hat startHolen() sie gerade geholt
            familieZeit = SystemClock.uptimeMillis();
        } catch (Exception ignored) {
            familieZeit = 1;
            return; // ohne Bewertungen weiter
        }
        boolean m = false, e = false, g = false;
        try {
            m = merkliste.ausHa(jf);
        } catch (Exception ignored) {
            // Merkliste bleibt, wie sie war
        }
        try {
            g = Gesehen.ausHa(jf);
        } catch (Exception ignored) {
            // Gesehen bleibt, wie es war
        }
        try {
            if (Qualitaet.ausHa(jf)) g = true;
        } catch (Exception ignored) {
            // Meldungen bleiben, wie sie waren
        }
        try {
            e = Empfohlen.berechnen(jf);
        } catch (Exception ignored) {
            // Empfohlen bleibt, wie es war
        }
        final boolean mm = m, ee = e, gg = g;
        h.post(() -> {
            if (mm) merklisteGeaendert();
            if (ee) empfohlenGeaendert();
            if (gg) gesehenGeaendert();
            buehne.invalidate();
        });
    }

    private Seite empfohlenSeite() {
        Seite s = new Seite("Empfohlen");
        for (Empfohlen.Gruppe g : Empfohlen.gruppen()) {
            // Gesehenes bleibt drin (grüner Rahmen ums Poster zeigt es an)
            List<JSONObject> l = new ArrayList<>(g.eintraege);
            if (!l.isEmpty()) s.reihen.add(reiheAus("Mit " + g.note + " bewertet", l, POSTER));
        }
        if (s.reihen.isEmpty())
            s.leer = Empfohlen.geladen() ? "Noch nichts mit 7 oder besser bewertet" : "Bewertungen werden geladen …";
        return s;
    }

    private void empfohlenGeaendert() {
        Seite alt = startseiten.get(Bereich.EMPFOHLEN);
        Seite neu = empfohlenSeite();
        startseiten.put(Bereich.EMPFOHLEN, neu);
        if (alt != null && seite == alt) {
            neu.akt = Math.min(alt.akt, Math.max(0, neu.reihen.size() - 1));
            neu.anim = neu.akt;
            if (neu.akt < neu.reihen.size() && alt.akt < alt.reihen.size())
                neu.reihen.get(neu.akt).fokus = Math.min(alt.reihen.get(alt.akt).fokus, neu.reihen.get(neu.akt).eintraege.size() - 1);
            seite = neu;
            fokusGeaendert();
        }
        buehne.invalidate();
    }

    // ------------------------------------------------------------------ Live (wer schaut gerade was, wo)

    /** Alle 4 s aus auftrag.json (KinoHa.Waechter). Neue Filme werden bei Jellyfin geholt, Zeiten laufend übernommen. */
    private void liveNeu(JSONObject laeuft, double serverJetzt) {
        List<String> wer = new ArrayList<>();
        Iterator<String> it = laeuft.keys();
        while (it.hasNext()) {
            String w = it.next();
            JSONObject x = laeuft.optJSONObject(w);
            String typ = x != null ? x.optString("typ", "movie") : "";
            if (x != null && ("movie".equals(typ) || "episode".equals(typ))) wer.add(w);
        }
        // das Aktuellste ganz links
        Collections.sort(wer, (a, b) -> Double.compare(laeuft.optJSONObject(b).optDouble("ts", 0), laeuft.optJSONObject(a).optDouble("ts", 0)));
        StringBuilder sb = new StringBuilder();
        for (String w : wer) sb.append(w).append('|').append(laeuft.optJSONObject(w).optString("id")).append(',');
        final String sig = sb.toString();
        if (sig.equals(liveSig)) {
            // gleiche Filme: nur Stand, Pause und Zeit übernehmen
            for (JSONObject e : liveListe) {
                JSONObject li = e.optJSONObject("_live");
                JSONObject x = li != null ? laeuft.optJSONObject(li.optString("wer")) : null;
                if (x == null) continue;
                try {
                    if (li.optDouble("jetzt", 0) != serverJetzt) {
                        li.put("jetzt", serverJetzt);
                        li.put("empfangen", SystemClock.uptimeMillis());
                    }
                    li.put("pos", x.optDouble("pos", 0));
                    li.put("dauer", x.optDouble("dauer", 0));
                    li.put("status", x.optString("status", "playing"));
                    li.put("ts", x.optDouble("ts", serverJetzt));
                } catch (Exception ignored) {
                }
            }
            buehne.invalidate();
            return;
        }
        final long empfangen = SystemClock.uptimeMillis();
        netz.execute(() -> {
            Map<String, String> jfIds = new HashMap<>();
            List<String> ids = new ArrayList<>();
            for (String w : wer) {
                String id = Merkliste.jfFuerHa(laeuft.optJSONObject(w).optString("id"));
                if (id == null || id.isEmpty()) continue;
                jfIds.put(w, id);
                if (!ids.contains(id)) ids.add(id);
            }
            Map<String, JSONObject> items = new HashMap<>();
            if (!ids.isEmpty()) {
                try {
                    JSONArray a = jf.nachIds(ids);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.optJSONObject(i);
                        if (o != null) items.put(o.optString("Id"), o);
                    }
                } catch (Exception e) {
                    return; // beim nächsten Mal nochmal
                }
            }
            List<JSONObject> weiter = null;
            try {
                JSONArray a = jf.weiterschauen();
                weiter = new ArrayList<>();
                for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) != null) weiter.add(a.optJSONObject(i));
            } catch (Exception ignored) {
                // dann bleibt Weiterschauen, wie es ist
            }
            final List<JSONObject> weiterFertig = weiter;
            List<JSONObject> neu = new ArrayList<>();
            for (String w : wer) {
                JSONObject f = items.get(jfIds.get(w));
                if (f == null) continue;
                try {
                    JSONObject k = new JSONObject(f.toString());
                    JSONObject x = laeuft.optJSONObject(w), li = new JSONObject();
                    li.put("wer", w);
                    li.put("pos", x.optDouble("pos", 0));
                    li.put("dauer", x.optDouble("dauer", 0));
                    li.put("status", x.optString("status", "playing"));
                    li.put("ts", x.optDouble("ts", serverJetzt));
                    li.put("jetzt", serverJetzt);
                    li.put("empfangen", empfangen);
                    k.put("_live", li);
                    neu.add(k);
                } catch (Exception ignored) {
                }
            }
            h.post(() -> {
                liveSig = sig;
                liveListe.clear();
                liveListe.addAll(neu);
                liveEinsetzen(weiterFertig);
                fokusGeaendert();
            });
        });
    }

    private void liveEinsetzen() {
        liveEinsetzen(null);
    }

    /**
     * Live-Kacheln vorne in die Reihe Weiterschauen der Filme-Startseite setzen (Reihe notfalls anlegen oder entfernen).
     * weiter = frische Weiterschauen-Liste von Jellyfin oder null (dann bleibt der normale Teil, wie er ist).
     */
    private void liveEinsetzen(List<JSONObject> weiter) {
        Seite start = startseiten.get(Bereich.FILME);
        if (start == null) return;
        Reihe w = start.reihen.isEmpty() ? null : start.reihen.get(0);
        boolean da = w != null && "Weiterschauen".equals(w.titel);
        int alt = da ? w.live : 0;
        Set<String> liveIds = new HashSet<>();
        for (JSONObject e : liveListe) liveIds.add(e.optString("Id"));
        List<JSONObject> regulaer = new ArrayList<>();
        if (weiter != null) regulaer.addAll(weiter);
        else if (da) for (JSONObject e : w.eintraege) if (!e.has("_live") && !e.has("_merk")) regulaer.add(e);
        regulaer.removeIf(e -> liveIds.contains(e.optString("Id")));
        List<JSONObject> alle = new ArrayList<>(liveListe);
        alle.addAll(regulaer);
        Set<String> vorne = new HashSet<>(liveIds);
        for (JSONObject e : regulaer) vorne.add(e.optString("Id"));
        List<JSONObject> merk = merkTeil(vorne);
        alle.addAll(merk);
        if (alle.isEmpty()) {
            if (da && start.reihen.size() > 1) {
                start.reihen.remove(0);
                if (start.akt > 0) start.akt--;
                start.anim = start.akt;
            }
            buehne.invalidate();
            return;
        }
        if (!da) {
            w = new Reihe("Weiterschauen", null, POSTER);
            w.geladen = true;
            start.reihen.add(0, w);
            if (seite == start) {
                start.akt++;
                start.anim = start.akt;
            }
        }
        w.eintraege.clear();
        w.eintraege.addAll(alle);
        w.live = liveListe.size();
        w.merk = merk.size();
        // stand man ganz vorne, bleibt man vorne (Live zuerst sehen), sonst bleibt der Fokus auf demselben Film
        w.fokus = Math.max(0, Math.min(alt == 0 && w.fokus == 0 ? 0 : w.fokus + w.live - alt, w.eintraege.size() - 1));
        buehne.invalidate();
    }

    /** Merkliste als hinterer Teil der Reihe Weiterschauen (ohne Filme, die vorne schon stehen), als Kopien mit „_merk“. */
    private List<JSONObject> merkTeil(Set<String> ohne) {
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject o : merkliste.liste()) {
            if (o == null || ohne.contains(o.optString("Id"))) continue;
            try {
                JSONObject k = new JSONObject(o.toString());
                k.put("_merk", true);
                out.add(k);
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    private void merkAnhaengen(Reihe r) {
        Set<String> vorne = new HashSet<>();
        for (JSONObject e : r.eintraege) vorne.add(e.optString("Id"));
        List<JSONObject> m = merkTeil(vorne);
        r.eintraege.addAll(m);
        r.merk = m.size();
    }

    /** „Mama und Papa · Wohnzimmer“, „Jonas · in seinem Zimmer“, „Du · dein Zimmer“. */
    static String liveWo(String wer) {
        if (wer.equals(Merkliste.WER)) return "Du  ·  dein Zimmer";
        if ("Eltern".equals(wer)) return "Mama und Papa  ·  Wohnzimmer";
        return wer + "  ·  in seinem Zimmer";
    }

    // ------------------------------------------------------------------ Gesehen (je Profil, ab 80 %)

    private static Reihe ohneGesehenes(Reihe r) {
        r.eintraege.removeIf(Gesehen::hat);
        return r;
    }

    /** Kachel „Gesehen“ ganz rechts in der Reihe Kategorien. */
    /** Genre-Kategorie (Action, Horror …) oder Filmreihe? Beides sind in Jellyfin Sammlungen (BoxSets). */
    private static boolean istGenre(JSONObject k) {
        String n = k.optString("Name");
        return FARBEN.containsKey(n) || "Familie und Animation".equals(n);
    }

    /** Markiert eine Jellyfin-Sammlung als Filmreihe (Star Wars, Eberhofer …). */
    private static JSONObject alsFilmreihe(JSONObject k) {
        try {
            k.put("_reihe", true);
        } catch (Exception ignored) {
        }
        return k;
    }

    static boolean istFilmreihe(JSONObject e) {
        return e != null && e.optBoolean("_reihe", false);
    }

    /** Infos zu den Filmreihen vom Pi (kino_pflege.py reihen → /share/kino/reihen.json, seit 21.11.2026): sauberer Name,
     *  Reihenfolge der Filme (Star Wars nach Episode) und das Poster des ersten Films für die Sammlungs-Kachel. */
    private static volatile JSONObject reihenInfo = new JSONObject();

    static void reihenInfoLaden() {
        try {
            JSONObject j = new JSONObject(Jellyfin.holen(Familie.BASIS + "reihen.json?t=" + System.currentTimeMillis()));
            JSONObject r = j.optJSONObject("reihen");
            if (r != null) reihenInfo = r;
        } catch (Exception ignored) {
        }
    }

    static JSONObject reiheInfo(JSONObject e) {
        return e == null ? null : reihenInfo.optJSONObject(e.optString("Id"));
    }

    /** Eine „Filmreihe“, von der nur ein Film da ist, ist keine – der Film steht dann ganz normal in seiner Kategorie. */
    static boolean mehrereFilme(JSONObject e) {
        JSONObject ri = reiheInfo(e);
        JSONArray f = ri == null ? null : ri.optJSONArray("filme");
        return f == null || f.length() > 1;
    }

    /** Name einer Filmreihe zu ihrer Jellyfin-ID (für die Suche: „Eberhofer“, „Marvel“) oder leer. */
    static String reihenNameZu(String id) {
        JSONObject ri = id == null ? null : reihenInfo.optJSONObject(id);
        return ri == null ? "" : ri.optString("name");
    }

    /** Name einer Filmreihe ohne das angehängte „Filmreihe“ bzw. „Collection“ von TMDb. */
    static String reihenName(JSONObject e) {
        JSONObject ri = reiheInfo(e);
        if (ri != null && !ri.optString("name").isEmpty()) return ri.optString("name");
        String voll = ordnerName(e);
        String kurz = voll.replaceAll("(?i)\\s*[-–]?\\s*(Filmreihe|Collection|Sammlung)$", "").trim();
        return kurz.isEmpty() ? voll : kurz;
    }

    /** Kachel „Sammlungen“ in den Kategorien: führt zu allen Filmreihen. */
    private static JSONObject sammlungenKachel(int anzahl) {
        JSONObject o = new JSONObject();
        try {
            o.put("Type", "Sammlungen");
            o.put("Id", "@sammlungen");
            o.put("Name", "Sammlungen");
            o.put("ChildCount", anzahl);
        } catch (Exception ignored) {
        }
        return o;
    }

    /** Film-Id → Filmreihe, aus reihen.json vom Pi (steht schon im Speicher). Früher wurde dafür jede der 64 Filmreihen
     *  einzeln bei Jellyfin abgefragt – darum dauerte die erste Kategorie so lange (Meldung Lukas 23.12.2026). */
    private Map<String, JSONObject> filmreihenMitglieder() {
        Map<String, JSONObject> m = new HashMap<>();
        for (JSONObject fr : filmreihen) {
            JSONObject ri = reiheInfo(fr);
            JSONArray f = ri != null ? ri.optJSONArray("filme") : null;
            for (int i = 0; f != null && i < f.length(); i++) m.put(f.optString(i), fr);
        }
        return m;
    }

    private static JSONObject gesehenKachel() {
        JSONObject o = new JSONObject();
        try {
            o.put("Type", "Gesehen");
            o.put("Id", "@gesehen");
            o.put("Name", "Gesehen");
            o.put("ChildCount", Gesehen.anzahl());
        } catch (Exception ignored) {
        }
        return o;
    }

    /** Kachel „Schlechte Qualität“ ganz rechts in der Reihe Kategorien – nur bei Lukas. */
    private static JSONObject qualitaetKachel() {
        JSONObject o = new JSONObject();
        try {
            o.put("Type", "Qualitaet");
            o.put("Id", "@qualitaet");
            o.put("Name", "Schlechte Qualität");
            o.put("ChildCount", Qualitaet.anzahl());
        } catch (Exception ignored) {
        }
        return o;
    }

    /** Neue Gesehen-Liste: Gesehenes aus allen offenen Reihen nehmen, Kachel nachziehen. */
    private void gesehenGeaendert() {
        List<Seite> alle = new ArrayList<>(startseiten.values());
        alle.addAll(stapel);
        if (!alle.contains(seite)) alle.add(seite);
        for (Seite s : alle) {
            if (s.ohneFilter || s.raster) continue;
            for (int i = s.reihen.size() - 1; i >= 0; i--) {
                Reihe r = s.reihen.get(i);
                if ("Merkliste".equals(r.titel)) continue;
                // Weiterschauen: Gesehenes fliegt auch hier raus (seit 16.11.2026), die Live-Kacheln vorne bleiben
                final boolean wr = "Weiterschauen".equals(r.titel);
                if (!r.eintraege.removeIf(o -> Gesehen.hat(o) && !(wr && (o.has("_live") || o.has("_merk"))))) continue;
                r.fokus = Math.min(r.fokus, Math.max(0, r.eintraege.size() - 1));
                if (r.eintraege.isEmpty() && r.geladen && s.reihen.size() > 1) {
                    s.reihen.remove(i);
                    if (s.akt > i || s.akt >= s.reihen.size()) s.akt = Math.max(0, s.akt - 1);
                    s.anim = s.akt;
                }
            }
        }
        Seite start = startseiten.get(Bereich.FILME);
        if (start != null) {
            for (Reihe r : start.reihen) {
                if (!"Kategorien".equals(r.titel)) continue;
                r.eintraege.removeIf(o -> "Gesehen".equals(typ(o)) || "Qualitaet".equals(typ(o)));
                if (Gesehen.anzahl() > 0) r.eintraege.add(gesehenKachel());
                if (Qualitaet.nurLukas() && Qualitaet.anzahl() > 0) r.eintraege.add(qualitaetKachel());
                r.fokus = Math.min(r.fokus, Math.max(0, r.eintraege.size() - 1));
            }
        }
        if (bereich == Bereich.EMPFOHLEN || startseiten.containsKey(Bereich.EMPFOHLEN)) empfohlenGeaendert();
        fokusGeaendert();
    }

    /** Ein Film ist nicht mehr gesehen: Neu frisch holen, geladene Kategorien und Alle Filme beim nächsten Hinsehen neu laden. */
    private void ungesehenNachziehen() {
        final Seite start = startseiten.get(Bereich.FILME);
        if (start == null) return;
        for (Reihe r : start.reihen) {
            if (r.quelle == null || !r.geladen || r.laedt) continue;
            r.eintraege.clear();
            r.geladen = false;
            r.fokus = 0;
        }
        netz.execute(() -> {
            try {
                final JSONArray neu = jf.neu();
                // ein angefangener Film gehört dann auch wieder nach Weiterschauen
                List<JSONObject> wl = null;
                try {
                    JSONArray wa = jf.weiterschauen();
                    wl = new ArrayList<>();
                    for (int k = 0; k < wa.length(); k++) if (wa.optJSONObject(k) != null) wl.add(wa.optJSONObject(k));
                } catch (Exception ignored) {
                    // dann bleibt Weiterschauen, wie es ist
                }
                final List<JSONObject> weiterNeu = wl;
                h.post(() -> {
                    if (weiterNeu != null) liveEinsetzen(weiterNeu);
                    for (Reihe r : start.reihen) {
                        if (r.quelle != null || !"Neu".equals(r.titel)) continue;
                        r.eintraege.clear();
                        for (int k = 0; k < neu.length(); k++) {
                            JSONObject o = neu.optJSONObject(k);
                            if (o != null && !Gesehen.hat(o)) r.eintraege.add(o);
                        }
                        r.fokus = Math.min(r.fokus, Math.max(0, r.eintraege.size() - 1));
                    }
                    if (seite == start) {
                        nachladen();
                        fokusGeaendert();
                    }
                    buehne.invalidate();
                });
            } catch (Exception ignored) {
                // dann beim nächsten Öffnen
            }
        });
    }

    /** Beim Verlassen der Details: Filme, die nicht mehr gesehen sind, aus offenen Seiten „Gesehen“ nehmen. */
    private void gesehenSeitenAufraeumen() {
        List<String> weg = new ArrayList<>();
        for (String id : ungesehen) {
            JSONObject o = new JSONObject();
            try {
                o.put("Id", id);
                o.put("Type", "Movie");
            } catch (Exception ignored) {
            }
            if (!Gesehen.hat(o)) weg.add(id);
        }
        ungesehen.clear();
        if (weg.isEmpty()) return;
        List<Seite> alle = new ArrayList<>(stapel);
        alle.add(seite);
        for (Seite s : alle) {
            if (s == null || !s.ohneFilter || !"Gesehen".equals(s.titel)) continue;
            for (Reihe r : s.reihen) {
                if (r.eintraege.removeIf(o -> weg.contains(o.optString("Id"))))
                    r.fokus = Math.min(r.fokus, Math.max(0, r.eintraege.size() - 1));
            }
            s.reihen.removeIf(r -> r.eintraege.isEmpty());
            if (s.reihen.isEmpty()) {
                s.akt = 0;
                s.leer = "Noch nichts gesehen";
            } else s.akt = Math.min(s.akt, s.reihen.size() - 1);
            s.anim = s.akt;
        }
    }

    /** Kategorie „Gesehen“: alle Filme, die dieses Profil schon gesehen hat, zuletzt gesehen zuerst. */
    private void gesehenOeffnen(JSONObject kachel) {
        listeOeffnen(kachel, "Gesehen", Gesehen.liste(), "Noch nichts gesehen");
    }

    /** Kategorie „Schlechte Qualität“ (nur Lukas): gemeldete Filme, zuletzt gemeldet zuerst. */
    private void qualitaetOeffnen(JSONObject kachel) {
        listeOeffnen(kachel, "Schlechte Qualität", Qualitaet.liste(), "Nichts gemeldet");
    }

    private void listeOeffnen(JSONObject kachel, String titel, final List<String> ids, final String leer) {
        final Seite neu = new Seite(titel);
        neu.kopf = kachel;
        neu.ohneFilter = true;
        neu.raster = true;   // Poster-Wand wie bei den Kategorien (seit 16.11.2026)
        neu.poster = true;
        neu.quer = Katalog.querUeberall();
        neueSeite(neu);
        netz.execute(() -> {
            Map<String, JSONObject> gefunden = new HashMap<>();
            for (int i = 0; i < ids.size(); i += 60) {
                try {
                    JSONArray a = jf.nachIds(ids.subList(i, Math.min(ids.size(), i + 60)));
                    for (int k = 0; k < a.length(); k++) {
                        JSONObject o = a.optJSONObject(k);
                        if (o != null) gefunden.put(o.optString("Id"), o);
                    }
                } catch (Exception ignored) {
                }
            }
            h.post(() -> {
                List<JSONObject> l = new ArrayList<>();
                for (String id : ids) if (gefunden.containsKey(id)) l.add(gefunden.get(id));
                posterWandFuellen(neu, l);
                neu.kopfInfo = l.size() == 1 ? "1 Film" : l.size() + " Filme";
                if (l.isEmpty()) neu.leer = leer;
                if (seite == neu) {
                    nachladen();
                    fokusGeaendert();
                }
            });
        });
    }

    // ------------------------------------------------------------------ Bewerten

    /**
     * Fenster „Lukas, wie hat dir der Film gefallen?“ – Eltern bekommen zwei Zähler (Papa links, Mama rechts).
     * nachFilm = true: nach dem Film, dann gibt es rechts „Noch wer dabei?“ für Mitschauer (seit 05.11.2026).
     */
    private void bewertenOeffnen(JSONObject film, boolean nachFilm) {
        if (film == null || !"Movie".equals(typ(film))) return;
        String[] namen = Bewerten.namen();
        int[] alt = new int[namen.length];
        Familie.Info info = Familie.fuer(film);
        for (int i = 0; i < namen.length; i++) {
            Integer n = info != null ? info.noten.get(namen[i]) : null;
            alt[i] = n != null && n >= 1 && n <= 10 ? n : 0;
        }
        bewKarte = new BewertenKarte(this, film, namen, alt, nachFilm);
        bew = true;
        leiste = false;
        buehne.invalidate();
    }

    private boolean bewertenTaste(int k, boolean ok, boolean zurueck, int wiederholung) {
        if (bewKarte == null) {
            bewSchliessen();
            return true;
        }
        int was = bewKarte.taste(k, ok, zurueck, wiederholung);
        if (was == BewertenKarte.SCHLIESSEN) bewSchliessen();
        else if (was == BewertenKarte.ABGEBEN) bewSenden();
        buehne.invalidate();
        return true;
    }

    /** Schickt nur, was geändert wurde (Note 0 = eigene Bewertung herausnehmen). */
    private void bewSenden() {
        final BewertenKarte karte = bewKarte;
        final List<int[]> l = karte.aenderungen();
        final List<String> dazu = karte.dazu();
        if (l.isEmpty()) {
            bewSchliessen();
            if (dazu.isEmpty()) {
                hinweis("Nichts geändert");
                return;
            }
            List<String> kurz = new ArrayList<>();
            for (String n : dazu) kurz.add(Bewerten.kurz(n));
            hinweis("Gesehen eingetragen für " + TextUtils.join(", ", kurz));
            netz.execute(() -> {
                if (!mitschauerGesehen(karte.film, dazu)) h.post(() -> hinweis("Gesehen ließ sich nicht speichern"));
                h.postDelayed(() -> netz.execute(this::familieLaden), 3000);
            });
            return;
        }
        karte.danke();
        buehne.invalidate();
        h.postDelayed(() -> {
            if (bewKarte == karte && karte.imDanke()) bewSchliessen();
        }, karte.mitZehn() ? 3200 : 2200);
        netz.execute(() -> {
            boolean alles = true;
            for (int[] e : l) {
                try {
                    Bewerten.senden(karte.film, karte.namen.get(e[0]), e[1]);
                } catch (Exception ex) {
                    alles = false;
                }
            }
            if (!dazu.isEmpty() && !mitschauerGesehen(karte.film, dazu)) alles = false;
            if (!alles) h.post(() -> hinweis("Bewertung ließ sich nicht speichern"));
            // HA schreibt die Datei sofort neu – kurz danach abholen
            h.postDelayed(() -> netz.execute(this::familieLaden), 3000);
        });
    }

    /** Mitschauer gelten bei ihrem Profil als gesehen (Papa und Mama = Eltern). Blockiert – nur im Hintergrund. */
    private static boolean mitschauerGesehen(JSONObject film, List<String> namen) {
        List<String> profile = new ArrayList<>();
        for (String n : namen) {
            String pr = Bewerten.profil(n);
            if (!pr.equals(Merkliste.WER) && !profile.contains(pr)) profile.add(pr);
        }
        boolean ok = true;
        for (String pr : profile) {
            try {
                Gesehen.senden(film, pr, true);
            } catch (Exception ex) {
                ok = false;
            }
        }
        return ok;
    }

    private void bewSchliessen() {
        bew = false;
        buehne.invalidate();
    }

    private void hinweis(String text) {
        hinweisText = text;
        hinweisBis = SystemClock.uptimeMillis() + 2200;
        buehne.invalidate();
    }

    /** Knöpfe der Detailansicht: {art, text}. */
    private List<String[]> knoepfeFuer(JSONObject e) {
        List<String[]> l = new ArrayList<>();
        if (e == null) return l;
        if (abspielbar(e)) {
            long pos = Jellyfin.position(e);
            if (pos > 0) {
                l.add(new String[]{"weiter", "Fortsetzen  ·  " + PlayerActivity.zeit(pos / 10_000L)});
                l.add(new String[]{"vorne", "Von vorne"});
            } else {
                l.add(new String[]{"abspielen", "Abspielen"});
            }
        }
        if (detailTrailer != null && e.optString("Id").equals(detailTrailerId)) l.add(new String[]{"trailer", "Trailer"});
        if ("Movie".equals(typ(e))) {
            // runde Knöpfe nur mit Symbol (Wunsch Lukas 05.11.2026): Merkliste, Stern, Gesehen, Fahne
            l.add(new String[]{merkliste.hat(e.optString("Id")) ? "gemerkt" : "merken", ""});
            l.add(new String[]{"bewerten", ""});
            l.add(new String[]{"gesehen", ""});
            l.add(new String[]{"qualitaet", ""});   // ganz rechts
        }
        return l;
    }

    /** Eigene Noten zu einem Film (Eltern: Papa / Mama), z. B. „8“ oder „7 / 9“; leer = noch nicht bewertet. */
    private static String eigeneNotenText(JSONObject e) {
        Familie.Info info = Familie.fuer(e);
        StringBuilder sb = new StringBuilder();
        for (String n : Bewerten.namen()) {
            Integer w = info != null ? info.noten.get(n) : null;
            if (w != null) sb.append(sb.length() > 0 ? " / " : "").append(w);
        }
        return sb.toString();
    }

    /** Text unter einem runden Knopf, solange er ausgewählt ist. */
    private String knopfTipp(String art, JSONObject e) {
        switch (art) {
            case "merken":
                return "Auf die Merkliste";
            case "gemerkt":
                return "Auf der Merkliste  ·  drücken = entfernen";
            case "bewerten": {
                String n = eigeneNotenText(e);
                return n.isEmpty() ? "Bewerten" : "Bewertet  ·  " + n + "  ·  drücken = ändern";
            }
            case "gesehen":
                return Gesehen.hat(e) ? "Gesehen  ·  drücken = doch nicht gesehen" : "Schon gesehen? Als gesehen markieren";
            default:
                return "";
        }
    }

    private void knopfAusfuehren(String art, JSONObject f) {
        switch (art) {
            case "weiter":
            case "abspielen":
                abspielen(f, true);
                break;
            case "vorne":
                abspielen(f, false);
                break;
            case "trailer":
                if (detailTrailer != null) TrailerActivity.starten(this, detailTrailer[0], f.optString("Name"));
                break;
            case "bewerten":
                bewertenOeffnen(f, false);
                break;
            case "gesehen": {
                final boolean an = !Gesehen.hat(f);
                Gesehen.lokalSetzen(f, an);
                if (an) ungesehen.remove(f.optString("Id"));
                else if (!ungesehen.contains(f.optString("Id"))) ungesehen.add(f.optString("Id"));
                gesehenGeaendert();
                if (!an) ungesehenNachziehen();
                hinweis(an ? "Als gesehen markiert" : "Nicht mehr gesehen – der Film taucht wieder überall auf");
                netz.execute(() -> {
                    try {
                        Gesehen.senden(f, an);
                        h.postDelayed(() -> netz.execute(this::familieLaden), 2500);
                    } catch (Exception ex) {
                        h.post(() -> hinweis("Gesehen ließ sich nicht speichern"));
                    }
                });
                break;
            }
            case "qualitaet": {
                final boolean an = Qualitaet.umschalten(f);
                gesehenGeaendert(); // Kachel „Schlechte Qualität“ nachziehen
                hinweis(an ? "Danke! Schlechte Qualität gemeldet" : Qualitaet.nurLukas() ? "Meldung erledigt" : "Meldung zurückgenommen");
                netz.execute(() -> {
                    try {
                        Qualitaet.senden(f, an);
                        h.postDelayed(() -> netz.execute(this::familieLaden), 2500);
                    } catch (Exception ex) {
                        Qualitaet.vergessen(f.optString("Id"));
                        h.post(() -> hinweis("Meldung ließ sich nicht senden"));
                        familieLaden();
                    }
                });
                break;
            }
            case "merken":
            case "gemerkt": {
                final boolean drin = merkliste.umschalten(f);
                merklisteGeaendert();
                hinweis(drin ? "Auf der Merkliste" : "Von der Merkliste entfernt");
                netz.execute(() -> {
                    try {
                        merkliste.senden(f, drin);
                        // HA schreibt die Datei sofort neu – kurz danach abholen
                        h.postDelayed(() -> netz.execute(this::familieLaden), 2500);
                    } catch (Exception ex) {
                        merkliste.vergessen(f.optString("Id"));
                        h.post(() -> hinweis("Merkliste ließ sich nicht speichern"));
                        familieLaden();
                    }
                });
                break;
            }
            default:
        }
    }

    private Seite serienSeite() throws Exception {
        Seite s = new Seite("Serien");
        JSONArray weiter = jf.serienWeiterschauen();
        JSONArray naechste = jf.naechsteFolgen();
        JSONArray neu = jf.neueSerien();
        JSONArray alle = jf.serien();
        if (weiter.length() > 0) s.reihen.add(reihe("Weiterschauen", weiter, QUER));
        if (naechste.length() > 0) s.reihen.add(reihe("Nächste Folgen", naechste, QUER));
        if (neu.length() > 0) s.reihen.add(reihe("Neu", neu, POSTER));
        if (alle.length() > 0) s.reihen.add(reihe("Alle Serien", alle, POSTER));
        if (s.reihen.isEmpty()) s.leer = "Noch keine Serien";
        return s;
    }

    private Seite fotosSeite() throws Exception {
        Seite s = new Seite("Fotos");
        if (fotosId == null) {
            s.leer = "Noch keine Fotos";
            return s;
        }
        // Die oberste Ebene ändert sich selten: aus dem Speicher sofort zeigen, im Hintergrund auffrischen
        JSONArray inhalt = null;
        String gemerkt = titelSpeicher.getString("@wurzel:" + fotosId, null);
        if (gemerkt != null) {
            try {
                inhalt = new JSONArray(gemerkt);
            } catch (Exception ignored) {
            }
        }
        final String fid = fotosId;
        if (inhalt == null) {
            inhalt = jf.fotoWurzel(fid);
            titelSpeicher.edit().putString("@wurzel:" + fid, inhalt.toString()).apply();
        } else {
            bildSuche.execute(() -> {
                try {
                    titelSpeicher.edit().putString("@wurzel:" + fid, jf.fotoWurzel(fid).toString()).apply();
                } catch (Exception ignored) {
                }
            });
        }
        // Wie in Plex: alle Ordner der Fotos-Bibliothek nach Namen als Kachel-Wand, lose Bilder dahinter
        List<JSONObject> ordner = new ArrayList<>(), lose = new ArrayList<>();
        for (int i = 0; i < inhalt.length(); i++) {
            JSONObject o = inhalt.getJSONObject(i);
            if (o.optBoolean("IsFolder", false)) ordner.add(o);
            else lose.add(o);
        }
        List<JSONObject> alle = new ArrayList<>(ordner);
        alle.addAll(lose);
        if (alle.isEmpty()) {
            s.leer = "Die Fotos werden gerade eingelesen";
            return s;
        }
        rasterFuellen(s, alle);
        s.kopfInfo = ordner.size() + " Ordner" + (lose.isEmpty() ? "" : " · " + anzahlText(lose));
        return s;
    }

    private static Reihe reihe(String titel, JSONArray a, int form) {
        Reihe r = new Reihe(titel, null, form);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) r.eintraege.add(o);
        }
        r.geladen = true;
        return r;
    }

    /**
     * Eine geöffnete Kategorie in Reihen, die man auch sieht (Meldung Lukas 03.11.2026: Kanu des Manitu fehlte scheinbar
     * in Komödien). Seit 1.0.35 zeigen Reihen unter der aktiven nur ihre Überschrift – die alten Reihen „zu je 8 ohne
     * Überschrift“ waren dadurch unsichtbar. Jetzt: bis 10 Filme eine Reihe, sonst nach Jahren (neueste zuerst),
     * Jahre mit weniger als 4 Filmen zusammengefasst („2019 – 2024“).
     */
    private static List<Reihe> reihenNachJahren(String titel, List<JSONObject> roh) {
        List<Reihe> out = new ArrayList<>();
        if (roh.isEmpty()) return out;
        if (roh.size() <= 10) {
            out.add(reiheAus(titel, roh, POSTER));
            return out;
        }
        // nach Jahr (neueste zuerst), innerhalb eines Jahres bleibt die Reihenfolge von Jellyfin (stabil sortiert)
        List<JSONObject> l = new ArrayList<>(roh);
        Collections.sort(l, (a, b) -> Integer.compare(b.optInt("ProductionYear", 0), a.optInt("ProductionYear", 0)));
        Map<Integer, Integer> anzahl = new HashMap<>();
        for (JSONObject o : l) {
            int j = o.optInt("ProductionYear", 0);
            Integer n = anzahl.get(j);
            anzahl.put(j, n == null ? 1 : n + 1);
        }
        List<JSONObject> gruppe = new ArrayList<>();
        int von = 0, bis = 0;
        boolean grossGruppe = false;
        for (JSONObject o : l) {
            int j = o.optInt("ProductionYear", 0);
            boolean gross = j != 0 && anzahl.get(j) >= 4;
            if (!gruppe.isEmpty()) {
                boolean passt = grossGruppe ? (gross && j == von) : (!gross && (j == 0) == (von == 0));
                if (!passt) {
                    out.add(reiheAus(jahrTitel(von, bis), gruppe, POSTER));
                    gruppe = new ArrayList<>();
                }
            }
            if (gruppe.isEmpty()) {
                von = j;
                bis = j;
                grossGruppe = gross;
            }
            von = Math.min(von, j);
            bis = Math.max(bis, j);
            gruppe.add(o);
        }
        if (!gruppe.isEmpty()) out.add(reiheAus(jahrTitel(von, bis), gruppe, POSTER));
        if (!out.isEmpty()) {
            Reihe erste = out.get(0);   // oben steht die Kategorie dabei
            Reihe neu = reiheAus(titel + "  ·  " + erste.titel, erste.eintraege, POSTER);
            out.set(0, neu);
        }
        return out;
    }

    private static String jahrTitel(int von, int bis) {
        if (von == 0 && bis == 0) return "Ohne Jahr";
        return von == bis ? String.valueOf(von) : von + " – " + bis;
    }

    private static Reihe reiheAus(String titel, List<JSONObject> l, int form) {
        Reihe r = new Reihe(titel, null, form);
        r.eintraege.addAll(l);
        r.geladen = true;
        return r;
    }

    /** Reihen in der Naehe des Fokus nachladen. */
    private void nachladen() {
        final Seite s = seite;
        if (s.raster) {
            // Wand: sichtbare Zeilen plus ein paar darunter vorladen (nach Nähe zum Fokus)
            for (int d = 0; d <= 7; d++)
                for (int i : new int[]{s.akt + d, s.akt - d}) {
                    if (i < 0 || i >= s.reihen.size() || (i < s.akt && d > 2)) continue;
                    for (JSONObject o : s.reihen.get(i).eintraege) {
                        String vorab = s.quer ? querUrl(o) : s.poster ? kartenUrl(o, POSTER) : rasterUrl(o);
                        if (vorab != null) bilder.laden(vorab, (u, bm) -> buehne.invalidate());
                    }
                }
            return;
        }
        for (int i = Math.max(0, s.akt - 1); i < Math.min(s.reihen.size(), s.akt + 3); i++) {
            final Reihe r = s.reihen.get(i);
            if (r.geladen || r.laedt || r.quelle == null) continue;
            List<JSONObject> da = ausKatalog(s, r);
            if (da != null) {
                for (JSONObject o : da) if (s.ohneFilter || !Gesehen.hat(o)) r.eintraege.add(o);
                r.geladen = true;
                if (seite == s && i == s.akt) h.post(this::fokusGeaendert);
                continue;
            }
            r.laedt = true;
            netz.execute(() -> {
                try {
                    JSONArray a = holen(r.quelle);
                    h.post(() -> {
                        for (int k = 0; k < a.length(); k++) {
                            JSONObject o = a.optJSONObject(k);
                            if (o != null && (s.ohneFilter || !Gesehen.hat(o))) r.eintraege.add(o);
                        }
                        r.geladen = true;
                        r.laedt = false;
                        if (seite == s && s.reihen.indexOf(r) == s.akt) fokusGeaendert();
                        buehne.invalidate();
                    });
                } catch (Exception e) {
                    h.post(() -> r.laedt = false);
                }
            });
        }
        for (int i = Math.max(0, s.akt - 1); i < Math.min(s.reihen.size(), s.akt + 2); i++) {
            Reihe r = s.reihen.get(i);
            int von = Math.max(0, r.fokus - 2), bis = Math.min(r.eintraege.size(), r.fokus + 9);
            for (int k = von; k < bis; k++) bilder.laden(kartenUrl(r.eintraege.get(k), r.form), (u, bm) -> buehne.invalidate());
        }
    }

    /** Inhalt einer Reihe der Startseite direkt aus dem Speicher (oder null, dann holt ihn holen() vom Pi). */
    private List<JSONObject> ausKatalog(Seite s, Reihe r) {
        Katalog.Stand k = Katalog.stand();
        if (k == null || r.quelle == null) return null;
        if ("@alle".equals(r.quelle)) {
            List<JSONObject> l = new ArrayList<>();
            for (JSONObject o : k.alle) if ("Movie".equals(typ(o))) l.add(o);
            return l;
        }
        if (!r.quelle.startsWith("samml:") || !FARBEN.containsKey(r.titel)) return null;
        List<JSONObject> l = Katalog.inKategorie(r.titel);
        if (l != null) nachErscheinen(l);
        return l;
    }

    /** Neueste zuerst (so sortiert Jellyfin die Reihen auch). */
    private static void nachErscheinen(List<JSONObject> l) {
        l.sort((a, b) -> b.optString("PremiereDate", b.optString("ProductionYear", "")).compareTo(a.optString("PremiereDate", a.optString("ProductionYear", ""))));
    }

    private JSONArray holen(String quelle) throws Exception {
        if ("@alle".equals(quelle)) return jf.alle();
        if (quelle.startsWith("samml:")) return jf.inhalt(quelle.substring(6));
        if (quelle.startsWith("ordner:")) return jf.ordner(quelle.substring(7));
        if (quelle.startsWith("staffel:")) {
            String[] t = quelle.split(":");
            return jf.folgen(t[1], t[2]);
        }
        return new JSONArray();
    }

    /** Nach dem Film: Weiterschauen und den Film selbst frisch holen. */
    private void nachDemFilm() {
        final JSONObject f0 = detailEintrag != null ? detailEintrag : fokusEintrag();
        // Zuletzt gespielt (auch bei Filmen vom Dashboard) und wie weit
        final String zuletzt = PlayerActivity.zuletztId;
        final float quote = zuletzt != null ? PlayerActivity.zuletztQuote : 0f;
        PlayerActivity.zuletztId = null;
        final JSONObject f = zuletzt != null && (f0 == null || !zuletzt.equals(f0.optString("Id"))) ? null : f0;
        // Weiterschauen gibt es nur auf den Startseiten von Filme und Serien (aus Merkliste oder Suche: Filme)
        final Bereich b = bereich == Bereich.SERIEN ? Bereich.SERIEN : Bereich.FILME;
        netz.execute(() -> {
            try {
                JSONObject frisch = zuletzt != null ? jf.film(zuletzt) : f != null ? jf.film(f.optString("Id")) : null;
                JSONArray weiter = b == Bereich.SERIEN ? jf.serienWeiterschauen() : jf.weiterschauen();
                if (b == Bereich.FILME) vorWeiter = weiter;
                h.post(() -> {
                    if (frisch != null && "Movie".equals(typ(frisch)) && quote >= Gesehen.GRENZE) {
                        // ab 80 %: bei diesem Profil gesehen, und fragen, wie er gefallen hat
                        boolean schon = Gesehen.hat(frisch);
                        Gesehen.lokalDazu(frisch);
                        if (!schon) {
                            netz.execute(() -> {
                                try {
                                    Gesehen.senden(frisch, true);
                                } catch (Exception ignored) {
                                    // Automation 44 trägt es sonst ohnehin ein
                                }
                            });
                        }
                        bewertenOeffnen(frisch, true);
                    }
                    if (frisch != null) {
                        ersetzen(frisch);
                        Katalog.ersetzen(frisch);
                        merkliste.ersetzen(frisch);
                        Empfohlen.ersetzen(frisch);
                        if (detailEintrag != null && frisch.optString("Id").equals(detailEintrag.optString("Id")))
                            detailEintrag = frisch;
                    }
                    Seite start = startseiten.get(b);
                    if (b == Bereich.FILME) {
                        // Filme: Weiterschauen + Live + Merkliste in einer Reihe, das setzt liveEinsetzen zusammen
                        List<JSONObject> wl = new ArrayList<>();
                        for (int i = 0; i < weiter.length(); i++) wl.add(weiter.optJSONObject(i));
                        liveEinsetzen(wl);
                    } else if (start != null) {
                        Reihe w = start.reihen.isEmpty() ? null : start.reihen.get(0);
                        if (w != null && "Weiterschauen".equals(w.titel)) {
                            w.eintraege.clear();
                            for (int i = 0; i < weiter.length(); i++) w.eintraege.add(weiter.optJSONObject(i));
                            w.fokus = Math.min(w.fokus, Math.max(0, w.eintraege.size() - 1));
                            if (w.eintraege.isEmpty() && start.reihen.size() > 1) {
                                start.reihen.remove(0);
                                if (start.akt > 0) start.akt--;
                                start.anim = start.akt;
                            }
                        } else if (weiter.length() > 0) {
                            start.reihen.add(0, reihe("Weiterschauen", weiter, b == Bereich.SERIEN ? QUER : POSTER));
                            if (seite == start) {
                                start.akt++;
                                start.anim = start.akt;
                            }
                        }
                    }
                    if (frisch != null && "Movie".equals(typ(frisch)) && quote >= Gesehen.GRENZE) gesehenGeaendert();
                    fokusGeaendert();
                });
            } catch (Exception ignored) {
            }
        });
    }

    private void ersetzen(JSONObject neu) {
        String id = neu.optString("Id");
        List<Seite> alle = new ArrayList<>(startseiten.values());
        alle.addAll(stapel);
        alle.add(seite);
        for (Seite s : alle)
            for (Reihe r : s.reihen)
                for (int i = 0; i < r.eintraege.size(); i++) {
                    JSONObject alt = r.eintraege.get(i);
                    if (!id.equals(alt.optString("Id")) || alt.has("_live")) continue;
                    if (!alt.has("_merk")) {
                        r.eintraege.set(i, neu);
                        continue;
                    }
                    try {
                        // Merkliste-Teil der Reihe Weiterschauen: Kopie mit Kennzeichen, sonst rutscht der Film nach vorne
                        JSONObject k = new JSONObject(neu.toString());
                        k.put("_merk", true);
                        r.eintraege.set(i, k);
                    } catch (Exception ignored) {
                    }
                }
    }

    // ------------------------------------------------------------------ Fokus und Hintergrund

    private Reihe aktuelle() {
        if (seite.reihen.isEmpty()) return null;
        return seite.reihen.get(Math.max(0, Math.min(seite.akt, seite.reihen.size() - 1)));
    }

    private JSONObject fokusEintrag() {
        Reihe r = aktuelle();
        if (r == null || r.eintraege.isEmpty()) return null;
        return r.eintraege.get(Math.max(0, Math.min(r.fokus, r.eintraege.size() - 1)));
    }

    static String typ(JSONObject e) {
        return e == null ? "" : e.optString("Type");
    }

    static boolean abspielbar(JSONObject e) {
        String t = typ(e);
        return "Movie".equals(t) || "Episode".equals(t);
    }

    /** Das Element, dessen Infos und Hintergrund gerade gezeigt werden. */
    private JSONObject heldEintrag() {
        if (ansicht == Ansicht.DETAIL && detailEintrag != null) return detailEintrag;
        if (ansicht == Ansicht.SUCHE) return inTreffern && trefferFokus < treffer.size() ? treffer.get(trefferFokus) : null;
        return fokusEintrag();
    }

    // Hintergrund: aktuelles und vorheriges Bild fuer die Ueberblendung, dazu eine verwischte Kopie fuers Glas
    private Bitmap bildAlt, bildNeu, logo, unscharf;
    private int farbeAlt, farbeNeu;
    /** Zeigt der Hintergrund gerade die gezeichnete Szene einer Kategorie (Horror, Western …)? Dann ihr Name, sonst null. */
    private String szeneGenre;
    private float hubGezeigt, hubAlt;   // senkrechter Versatz des aktuellen bzw. des vorherigen Bildes (für die Überblendung)
    private GenreVideo film;            // bewegte Bilder hinter den Kategorien (seit 23.12.2026)
    private boolean filmAlt;            // beim Wechsel lief gerade ein Kategorie-Video: es bleibt unter der Überblendung stehen
    private long ueberblendStart;
    private String bildUrl, logoUrl;
    private final Map<String, String> titelbilder = new HashMap<>(); // Ordner-Id -> Bild-URL
    private final Set<String> titelbildLaedt = new HashSet<>();

    private String weichUrl;      // letzter weichgezeichneter Hintergrund (Film ohne Szenenbild)
    private Bitmap weichBild;

    private final Runnable hintergrundLaden = () -> {
        // In der Foto-Wand bleibt der Hintergrund ruhig: Titelbild des Ordners (Startseite: dunkel)
        boolean wand = seite.raster && ansicht == Ansicht.LISTE;
        JSONObject e = wand ? seite.kopf : heldEintrag();
        if (e == null) {
            if (wand) setzeHintergrund(null, 0xFF1B1E25);
            return;
        }
        String t = typ(e);
        // Sammlung mit eigenem Bild: Filmreihe (Bild von Jellyfin) oder Kategorie mit gezeichneter Szene (seit 16.11.2026)
        boolean sammlungMitBild = "BoxSet".equals(t) && Jellyfin.hintergrundTag(e) != null;
        final String genre = sammlungMitBild && !istFilmreihe(e) ? e.optString("Name") : null;
        JSONObject riH = "BoxSet".equals(t) && !sammlungMitBild && istFilmreihe(e) ? reiheInfo(e) : null;
        JSONObject biH = riH != null ? riH.optJSONObject("bild") : null;
        if (biH != null) {
            // Filmreihe ohne eigenes Bild (z. B. Marvel Cinematic Universe): Szenenbild des ersten Films (21.11.2026)
            final String u2 = Jellyfin.hintergrund(biH.optString("id"), null);
            bildUrl = u2;
            bilder.laden(u2, (u, bm) -> {
                if (!u.equals(bildUrl)) return;
                if (bm != null) setzeHintergrund(bm, 0);
                else setzeHintergrund(null, 0xFF2B2550);
            });
            return;
        }
        if (("BoxSet".equals(t) && !sammlungMitBild) || "Gesehen".equals(t) || "Qualitaet".equals(t) || "Sammlungen".equals(t)) {
            Integer f = FARBEN.get(e.optString("Name"));
            setzeHintergrund(null, f != null ? f : 0xFF444444);
            return;
        }
        if (ansicht == Ansicht.DETAIL && detailNeu) {
            seiteLaden(e);
            return;
        }
        final String url = genre != null ? Jellyfin.genreHintergrund(e.optString("Id"), Jellyfin.hintergrundTag(e)) : hintergrundUrl(e);
        if (url == null) {
            setzeHintergrund(null, 0xFF1D2027);
            return;
        }
        // Film ohne Szenenbild (z. B. „AUFTRAG“): nicht das kleine Poster riesig und verpixelt über den ganzen Bildschirm
        // ziehen, sondern eine weiche, abgedunkelte Farbwolke daraus machen (Meldung Lukas 21.11.2026)
        final boolean weich = genre == null && posterStattSzene(e);
        bildUrl = url;
        if (weich && url.equals(weichUrl) && weichBild != null) {
            setzeHintergrund(weichBild, 0);
            return;
        }
        nachbarnVorab();
        bilder.laden(url, (u, bm) -> {
            if (!u.equals(bildUrl) || bm == null) return;
            if (!weich) {
                setzeHintergrund(bm, 0, genre);
                return;
            }
            if (!rechnen.isShutdown()) rechnen.execute(() -> {
                Bitmap w;
                try {
                    w = Glas.verwischen(bm);
                    Canvas dc = new Canvas(w);
                    dc.drawColor(0x66000000);   // abdunkeln, damit Titel und Text gut lesbar bleiben
                } catch (Throwable x) {
                    w = null;
                }
                final Bitmap fertig = w;
                h.post(() -> {
                    if (!u.equals(bildUrl)) return;
                    if (fertig == null) {
                        setzeHintergrund(null, 0xFF1D2027);
                        return;
                    }
                    weichUrl = u;
                    weichBild = fertig;
                    setzeHintergrund(fertig, 0);
                });
            });
        });
    };

    /** Hintergrund der neuen Filmansicht: Szenenbild laden, im Hintergrund zusammensetzen (Filmseite), dann überblenden. */
    private void seiteLaden(final JSONObject e) {
        final String id = e.optString("Id"), url = hintergrundUrl(e);
        Object[] da = seiten.get(id);
        if (da != null) {
            bildUrl = url;
            setzeHintergrund((Bitmap) da[0], 0);
            return;
        }
        if (url == null) return;
        bildUrl = url;
        final float[] bereich = Katalog.bereich(id);
        bilder.laden(url, (u, bm) -> {
            if (!u.equals(bildUrl) || bm == null || rechnen.isShutdown()) return;
            rechnen.execute(() -> {
                Bitmap b = null;
                int farbe = 0xFFE9E4DC;
                try {
                    b = Filmseite.bauen(bm, bereich);
                    farbe = Filmseite.akzent(bm);
                } catch (Throwable x) {
                    // zu wenig Speicher: dann bleibt das Bild wie in der alten Ansicht dahinter
                }
                final Object[] neu = b != null ? new Object[]{b, farbe} : null;
                h.post(() -> {
                    if (neu != null) {
                        seiten.put(id, neu);
                        while (seiten.size() > 3) seiten.remove(seiten.keySet().iterator().next());
                    }
                    if (!u.equals(bildUrl)) return;
                    setzeHintergrund(neu != null ? (Bitmap) neu[0] : bm, 0);
                });
            });
        });
    }

    /** Hintergrund und Logo der beiden Nachbarn schon einmal auf das Gerät holen – beim Weiterblättern sind sie dann sofort da. */
    private void nachbarnVorab() {
        if (ansicht != Ansicht.LISTE || seite.raster) return;
        Reihe r = aktuelle();
        if (r == null) return;
        for (int d : new int[]{1, 2, -1}) {
            int i = r.fokus + d;
            if (i < 0 || i >= r.eintraege.size()) continue;
            JSONObject e = r.eintraege.get(i);
            if ("BoxSet".equals(typ(e)) && !istFilmreihe(e) && Jellyfin.hintergrundTag(e) != null) {
                // Nachbar-Kategorie: Hintergrund auf das Gerät, Schriftzug gleich in den Arbeitsspeicher
                bilder.vorab(Jellyfin.genreHintergrund(e.optString("Id"), Jellyfin.hintergrundTag(e)));
                bilder.laden(GenreVideo.titelUrl(e.optString("Name")), null);
                continue;
            }
            if (!"Movie".equals(typ(e))) continue;
            if (Jellyfin.hintergrundTag(e) != null) bilder.vorab(hintergrundUrl(e));
            String l = logoUrlFuer(e);
            if (l != null) bilder.vorab(l);
        }
    }

    /** Poster-Wand einer Genre-Kategorie mit gezeichneter Szene. Hängt nur an der Seite, nicht am gerade geladenen Bild –
     *  sonst sprang die Wand beim Öffnen einer Filmreihe aus einer Kategorie erst tief und dann hoch (Meldung Lukas 21.11.2026). */
    private boolean wandMitSzene(Seite s) {
        JSONObject k = s.kopf;
        return s.poster && k != null && "BoxSet".equals(typ(k)) && !istFilmreihe(k) && Jellyfin.hintergrundTag(k) != null;
    }

    /** Film/Folge ohne eigenes Szenenbild, bei dem hintergrundUrl aufs Poster ausweicht. */
    private boolean posterStattSzene(JSONObject e) {
        String t = typ(e);
        if ("Episode".equals(t) || "Photo".equals(t) || "Video".equals(t) || "Folder".equals(t) || "PhotoAlbum".equals(t)
                || "CollectionFolder".equals(t)) return false;
        return Jellyfin.hintergrundTag(e) == null && Jellyfin.tag(e, "Primary") != null;
    }

    private String hintergrundUrl(JSONObject e) {
        String t = typ(e), id = e.optString("Id");
        switch (t) {
            case "Episode": {
                JSONArray pt = e.optJSONArray("ParentBackdropImageTags");
                String pid = e.optString("ParentBackdropItemId", null);
                if (pt != null && pt.length() > 0 && pid != null) return Jellyfin.hintergrund(pid, pt.optString(0));
                String pr = Jellyfin.tag(e, "Primary");
                return pr != null ? Jellyfin.quer(id, pr, 1280) : null;
            }
            case "Photo":
            case "Video":
                return Jellyfin.quer(id, Jellyfin.tag(e, "Primary"), 1280);
            case "Folder":
            case "PhotoAlbum":
            case "CollectionFolder": {
                String pr = Jellyfin.tag(e, "Primary");
                if (pr != null) return Jellyfin.quer(id, pr, 1280);
                String tb = titelbilder.get(id);
                if (tb != null && !tb.isEmpty()) return tb.replace("fillWidth=" + QW * 2, "fillWidth=1280");
                return null;
            }
            default: {
                String tag = Jellyfin.hintergrundTag(e);
                if (tag != null) return Jellyfin.hintergrund(id, tag);
                // nur fürs Weichzeichnen (posterStattSzene): ein kleines Poster reicht und spart Speicher
                String pr = Jellyfin.tag(e, "Primary");
                return pr != null ? Jellyfin.poster(id, pr, 360) : null;
            }
        }
    }

    private String logoUrlFuer(JSONObject e) {
        if (e == null || Katalog.ohneLogo(e.optString("Id"))) return null;
        String lt = Jellyfin.tag(e, "Logo");
        if (lt != null) return Jellyfin.logo(e.optString("Id"), lt);
        String pid = e.optString("ParentLogoItemId", null), ptag = e.optString("ParentLogoImageTag", null);
        if (pid != null && ptag != null && !ptag.isEmpty()) return Jellyfin.logo(pid, ptag);
        return null;
    }

    private void setzeHintergrund(Bitmap b, int farbe) {
        setzeHintergrund(b, farbe, null);
    }

    /** genre = Name der Kategorie, wenn b ihre gezeichnete Szene ist (dann bewegt sich etwas darin), sonst null. */
    private void setzeHintergrund(Bitmap b, int farbe, String genre) {
        if (b == bildNeu && farbe == farbeNeu) {
            szeneGenre = genre;
            return;
        }
        szeneGenre = genre;
        filmAlt = buehne.filmA > 0.5f;
        buehne.filmA = 0f;
        hubAlt = hubGezeigt;
        bildAlt = bildNeu;
        farbeAlt = farbeNeu;
        bildNeu = b;
        farbeNeu = farbe;
        ueberblendStart = SystemClock.uptimeMillis();
        final Bitmap quelle = b;
        if (quelle != null && !rechnen.isShutdown()) {
            rechnen.execute(() -> {
                Bitmap u;
                try {
                    u = Glas.verwischen(quelle);
                } catch (Throwable t) {
                    u = null;
                }
                final Bitmap fertig = u;
                h.post(() -> {
                    if (bildNeu == quelle) {
                        unscharf = fertig;
                        buehne.invalidate();
                    }
                });
            });
        } else {
            unscharf = null;
        }
        buehne.invalidate();
    }

    private void fokusGeaendert() {
        h.removeCallbacks(hintergrundLaden);
        JSONObject e = heldEintrag();
        String lurl = logoUrlFuer(e);
        logoUrl = lurl;
        logo = lurl != null ? bilder.sofort(lurl) : null;
        if (lurl != null && logo == null) {
            bilder.laden(lurl, (u, bm) -> {
                if (u.equals(logoUrl)) {
                    logo = bm;
                    buehne.invalidate();
                }
            });
        }
        h.postDelayed(hintergrundLaden, 130);
        buehne.invalidate();
    }

    /** Bild einer Karte: Poster oder Querformat; Ordner ohne eigenes Bild bekommen das erste Foto. */
    String kartenUrl(JSONObject e, int form) {
        if (e == null) return null;
        String id = e.optString("Id"), t = typ(e);
        if (form == QUER) {
            if ("Folder".equals(t) || "PhotoAlbum".equals(t)) {
                String pr = Jellyfin.tag(e, "Primary");
                if (pr != null) return Jellyfin.quer(id, pr, QW * 2);
                String tb = titelbilder.get(id);
                if (tb == null) {
                    titelbildSuchen(id);
                    tb = titelbilder.get(id); // kann jetzt schon aus dem Speicher da sein
                }
                return tb == null || tb.isEmpty() ? null : tb;
            }
            String pr = Jellyfin.tag(e, "Primary");
            if (pr != null || "Photo".equals(t) || "Video".equals(t)) return Jellyfin.quer(id, pr, QW * 2);
            String tag = Jellyfin.hintergrundTag(e);
            return tag != null ? Jellyfin.hintergrund(id, tag) : null;
        }
        if (istFilmreihe(e)) {
            JSONObject ri = reiheInfo(e), bi = ri != null ? ri.optJSONObject("bild") : null;
            JSONObject sz = ri != null ? ri.optJSONObject("szene") : null;
            // echtes, schlichtes Szenenbild aus der Reihe (ohne Schrift, kino_pflege legt es an der Sammlung ab)
            if (sz != null && !sz.optString("id").isEmpty())
                return Jellyfin.szene(sz.optString("id"), sz.optString("tag", null), ri.optDouble("fokus", 0.5));
            if (bi != null) return Jellyfin.poster(bi.optString("id"), bi.optString("tag"), 330);
        }
        String pr = Jellyfin.tag(e, "Primary");
        if (pr != null && "BoxSet".equals(t) && istGenre(e)) return Jellyfin.genreKachel(id, pr);   // gezeichnet: volle Farbtiefe
        if (pr != null) return Jellyfin.poster(id, pr, 330);
        if ("Episode".equals(t) || "Season".equals(t)) {
            String sid = e.optString("SeriesId", null), stag = e.optString("SeriesPrimaryImageTag", null);
            if (sid != null && stag != null) return Jellyfin.poster(sid, stag, 330);
        }
        return null;
    }

    /** Bild einer Querformat-Kachel: fertig vom Pi, sonst das Szenenbild des Films. */
    String querUrl(JSONObject e) {
        if (e == null) return null;
        String id = e.optString("Id"), q = Katalog.querKachel(id);
        if (q != null) return q;
        String tag = Jellyfin.hintergrundTag(e);
        return tag != null ? Jellyfin.szene(id, tag, 640) : kartenUrl(e, POSTER);
    }

    /** Bild einer Kachel in der Wand: kleiner als in den Reihen, damit viele in den Speicher passen. */
    String rasterUrl(JSONObject e) {
        if (e == null) return null;
        String id = e.optString("Id"), pr = Jellyfin.tag(e, "Primary");
        if (e.optBoolean("IsFolder", false)) {
            if (pr != null) return Jellyfin.quer(id, pr, ORDNER_W * 2);
            String tb = titelbilder.get(id);
            if (tb == null) {
                titelbildSuchen(id);
                tb = titelbilder.get(id);
            }
            return tb == null || tb.isEmpty() ? null : tb.replace("fillWidth=" + QW * 2, "fillWidth=" + ORDNER_W * 2);
        }
        return Jellyfin.quer(id, pr, 360);
    }

    private void titelbildSuchen(final String ordner) {
        if (titelbildLaedt.contains(ordner)) return;
        titelbildLaedt.add(ordner);
        // schon einmal gefunden: sofort aus dem Speicher (Fotos ändern sich in alten Ordnern praktisch nie)
        String gemerkt = titelSpeicher.getString(ordner, null);
        if (gemerkt != null && !gemerkt.isEmpty()) {
            titelbilder.put(ordner, gemerkt);
            return;
        }
        bildSuche.execute(() -> {
            String url = "";
            try {
                JSONObject f = jf.erstesFoto(ordner);
                if (f != null && Jellyfin.tag(f, "Primary") != null) url = Jellyfin.quer(f.optString("Id"), Jellyfin.tag(f, "Primary"), QW * 2);
            } catch (Exception ignored) {
            }
            final String fertig = url;
            if (!fertig.isEmpty()) titelSpeicher.edit().putString(ordner, fertig).apply();
            h.post(() -> {
                titelbilder.put(ordner, fertig);
                if (fertig.isEmpty()) h.postDelayed(() -> {
                    titelbilder.remove(ordner);
                    titelbildLaedt.remove(ordner);
                    buehne.invalidate();
                }, 90_000);
                buehne.invalidate();
                JSONObject e = heldEintrag();
                if (e != null && ordner.equals(e.optString("Id"))) fokusGeaendert();
            });
        });
    }

    // ------------------------------------------------------------------ Tasten

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (ev.getAction() != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(ev);
        film.taste();
        tasteWdh = ev.getRepeatCount();
        tasteZeit = ev.getEventTime();
        int k = ev.getKeyCode();
        boolean zurueck = k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE;
        boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER;
        boolean pfeil = k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT
                || k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN;
        boolean medien = k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;

        // Tastatur (Handy-App, echte Tastatur) tippt direkt in die Suche
        if (ansicht == Ansicht.SUCHE && !leiste && !bew) {
            if (k == KeyEvent.KEYCODE_DEL) {
                loeschen();
                return true;
            }
            int u = ev.getUnicodeChar();
            if (u > 0 && !ok && !pfeil && (Character.isLetterOrDigit(u) || u == ' ' || u == '-')) {
                tippen(String.valueOf((char) u).toLowerCase(Locale.GERMAN));
                return true;
            }
        }
        if (!(zurueck || ok || pfeil || medien)) return super.dispatchKeyEvent(ev);

        if (bew) return bewertenTaste(k, ok, zurueck, ev.getRepeatCount());
        if (leiste) return leisteTaste(k, ok, zurueck);
        switch (ansicht) {
            case ANMELDEN:
            case LADEN:
                if (zurueck) finish();
                return true;
            case FEHLER:
                if (zurueck) finish();
                else if (ok) {
                    if (jf.angemeldet()) laden();
                    else anmelden();
                }
                return true;
            case DETAIL:
                return detailTaste(k, ok, zurueck);
            case SUCHE:
                return sucheTaste(k, ok, zurueck);
            case FOTO:
                return fotoTaste(k, ok, zurueck);
            case LISTE:
            default:
                return listeTaste(k, ok, zurueck, ev.getRepeatCount());
        }
    }

    private void leisteAuf() {
        leiste = true;
        // ausgewählt ist, wo man gerade ist (Suche, Filme, Serien oder Fotos)
        leistePos = ansicht == Ansicht.SUCHE ? APPS : APPS + bereich.ordinal() + 1;
        buehne.leisteFokusY = -1; // Auswahl-Pille springt direkt dorthin statt von der alten Stelle zu gleiten
        buehne.invalidate();
    }

    private boolean leisteTaste(int k, boolean ok, boolean zurueck) {
        if (zurueck || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            leiste = false;
        } else if (k == KeyEvent.KEYCODE_DPAD_UP) {
            leistePos = Math.max(0, leistePos - 1);
        } else if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
            leistePos = Math.min(LEISTE.length - 1, leistePos + 1);
        } else if (ok) {
            if (leistePos < APPS) {
                appOeffnen(leistePos); // Leiste bleibt offen und steht nach der Rückkehr noch dort
                return true;
            }
            if (leistePos == MUSIK_POS) {
                // Musik ist eine eigene Seite (musik.js vom Pi, mit eigener Leiste). Die Leiste hier bleibt offen.
                ausMusik = true;
                MusikActivity.starten(this);
                return true;
            }
            leiste = false;
            if (leistePos == APPS) sucheOeffnen();
            else bereichOeffnen(Bereich.values()[leistePos - APPS - 1]);
        }
        buehne.invalidate();
        return true;
    }

    /** Paket einer Streaming-App aus der Leiste, das auf diesem Fernseher installiert ist (sonst null). */
    String appPaket(int i) {
        for (String pkg : APP_PAKETE[i]) {
            try {
                getPackageManager().getPackageInfo(pkg, 0);
                return pkg;
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private void appOeffnen(int i) {
        if (i == APP_YOUTUBE && YT_ALS_WEB) {
            appZurueck = i;
            YouTubeWebActivity.starten(this);
            return;
        }
        String pkg = appPaket(i);
        Intent in = pkg == null ? null : getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (in == null && pkg != null) in = getPackageManager().getLaunchIntentForPackage(pkg);
        if (in == null) {
            hinweis(LEISTE[i] + " ist hier nicht installiert");
            return;
        }
        in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            appZurueck = i;
            startActivity(in);
        } catch (Exception e) {
            appZurueck = -1;
            hinweis(LEISTE[i] + " startet nicht");
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("appZurueck", appZurueck);
    }

    @Override
    protected void onRestoreInstanceState(Bundle b) {
        super.onRestoreInstanceState(b);
        appZurueck = b.getInt("appZurueck", -1);
    }

    private boolean listeTaste(int k, boolean ok, boolean zurueck, int wiederholung) {
        Reihe r = aktuelle();
        if (zurueck) {
            if (!stapel.isEmpty()) {
                seite = stapel.pop();
                fokusGeaendert();
            } else if (seite.akt > 0 || (r != null && r.fokus > 0)) {
                if (r != null) r.fokus = 0;
                seite.akt = 0;
                Reihe erste = aktuelle();
                if (erste != null) erste.fokus = 0;
                fokusGeaendert();
            } else if (bereich != Bereich.FILME) {
                bereichOeffnen(Bereich.FILME);
            } else {
                finish();
            }
            return true;
        }
        if (r == null) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) leisteAuf();
            return true;
        }
        if (seite.raster) return rasterTaste(k, ok, r, wiederholung);
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (r.fokus > 0) {
                    r.fokus -= wiederholung > 6 ? Math.min(r.fokus, 3) : 1;
                    fokusGeaendert();
                } else if (wiederholung == 0) {
                    leisteAuf();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (r.fokus < r.eintraege.size() - 1) {
                    r.fokus = Math.min(r.eintraege.size() - 1, r.fokus + (wiederholung > 6 ? 3 : 1));
                    fokusGeaendert();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (seite.akt > 0) {
                    seite.akt--;
                    nachladen();
                    fokusGeaendert();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (seite.akt < seite.reihen.size() - 1) {
                    seite.akt++;
                    nachladen();
                    fokusGeaendert();
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: {
                JSONObject f = fokusEintrag();
                if (abspielbar(f)) abspielen(f, true);
                return true;
            }
            default:
                if (ok) oeffnen(fokusEintrag(), r, Ansicht.LISTE);
                return true;
        }
    }

    /** Pfeile in der Foto-Wand: frei in alle Richtungen, rechts am Zeilenende geht es in der nächsten Zeile weiter. */
    private boolean rasterTaste(int k, boolean ok, Reihe r, int wiederholung) {
        int spalte = r.fokus;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (r.fokus > 0) r.fokus--;
                else if (wiederholung == 0) leisteAuf();
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (r.fokus < r.eintraege.size() - 1) r.fokus++;
                else if (seite.akt < seite.reihen.size() - 1) {
                    seite.akt++;
                    seite.reihen.get(seite.akt).fokus = 0;
                    nachladen();
                }
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (seite.akt > 0) {
                    seite.akt--;
                    Reihe n = seite.reihen.get(seite.akt);
                    n.fokus = Math.min(spalte, n.eintraege.size() - 1);
                    nachladen();
                }
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (seite.akt < seite.reihen.size() - 1) {
                    seite.akt++;
                    Reihe n = seite.reihen.get(seite.akt);
                    n.fokus = Math.min(spalte, n.eintraege.size() - 1);
                    nachladen();
                }
                break;
            default:
                if (ok) oeffnen(fokusEintrag(), r, Ansicht.LISTE);
                else if (k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                    // Play auf einem Foto: gleich als Diashow ab diesem Bild
                    JSONObject f = fokusEintrag();
                    if (f != null && "Photo".equals(typ(f))) {
                        fotoOeffnen(f);
                        diashow = true;
                        h.postDelayed(diaWeiter, 5000);
                    } else if (f != null) oeffnen(f, r, Ansicht.LISTE);
                }
                return true;
        }
        fokusGeaendert();
        return true;
    }

    /** OK auf einem Element – je nach Art. */
    private void oeffnen(JSONObject e, Reihe r, Ansicht von) {
        if (e == null) return;
        String t = typ(e);
        switch (t) {
            case "BoxSet":
                kategorieOeffnen(e);
                break;
            case "Gesehen":
                gesehenOeffnen(e);
                break;
            case "Sammlungen":
                sammlungenOeffnen(e);
                break;
            case "Qualitaet":
                qualitaetOeffnen(e);
                break;
            case "Series":
                serieOeffnen(e);
                break;
            case "Folder":
            case "PhotoAlbum":
            case "CollectionFolder":
                ordnerOeffnen(e);
                break;
            case "Photo":
                fotoOeffnen(e);
                break;
            case "Video":
                abspielen(e, true);
                break;
            default:
                detailStapel.clear();
                detailZurueck = von;
                filmZeigen(e);
        }
    }

    /** Detailansicht eines Films (oder einer Folge) zeigen; auch für einen Film aus „Passt dazu“. */
    private void filmZeigen(final JSONObject e) {
        final String id = e.optString("Id"), t = typ(e);
        detailEintrag = e;
        ansicht = Ansicht.DETAIL;
        detailKnopf = 0;
        detailTrailer = null;
        detailTrailerId = null;
        detailNeu = "Movie".equals(t) && Jellyfin.hintergrundTag(e) != null && Katalog.neueAnsicht(id);
        detailVoll = null;
        detailUnten = false;
        detailDazuFokus = 0;
        detailDazu = new ArrayList<>();
        if (detailNeu) {
            for (JSONObject o : Katalog.passtDazu(id)) {
                if (Gesehen.hat(o) || detailDazu.size() >= QUER_SPALTEN) continue;
                detailDazu.add(o);
                bilder.laden(querUrl(o), (u, bm) -> buehne.invalidate());
            }
            netz.execute(() -> {
                try {
                    final JSONObject voll = jf.film(id);
                    h.post(() -> {
                        if (detailEintrag == null || !id.equals(detailEintrag.optString("Id"))) return;
                        detailVoll = voll;
                        buehne.invalidate();
                    });
                } catch (Exception ignored) {
                    // dann eben ohne Spruch und Schauspieler
                }
            });
        }
        fokusGeaendert();
        if (!"Movie".equals(t)) return;
        netz.execute(() -> {
            final String[] tr = Trailer.suchen(this, e);
            if (tr == null) return;
            h.post(() -> {
                if (detailEintrag != null && id.equals(detailEintrag.optString("Id"))) {
                    detailTrailer = tr;
                    detailTrailerId = id;
                    buehne.invalidate();
                }
            });
        });
    }

    private boolean detailTaste(int k, boolean ok, boolean zurueck) {
        JSONObject f = detailEintrag;
        List<String[]> kn = knoepfeFuer(f);
        if (zurueck && !detailStapel.isEmpty()) {
            // aus einem Film von „Passt dazu“ zurück zum vorherigen Film, der Fokus steht wieder auf derselben Kachel
            Object[] v = detailStapel.pop();
            filmZeigen((JSONObject) v[0]);
            detailDazuFokus = Math.max(0, Math.min((Integer) v[1], detailDazu.size() - 1));
            detailUnten = !detailDazu.isEmpty();
        } else if (detailNeu && k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (!detailDazu.isEmpty()) detailUnten = true;
        } else if (detailNeu && k == KeyEvent.KEYCODE_DPAD_UP) {
            detailUnten = false;
        } else if (detailNeu && detailUnten && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            detailDazuFokus = Math.max(0, Math.min(detailDazu.size() - 1, detailDazuFokus + (k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1)));
        } else if (detailNeu && detailUnten && ok) {
            if (detailDazuFokus < detailDazu.size()) {
                detailStapel.push(new Object[]{f, detailDazuFokus});
                filmZeigen(detailDazu.get(detailDazuFokus));
            }
        } else if (zurueck) {
            ansicht = detailZurueck;
            detailEintrag = null;
            detailTrailer = null;
            if (!ungesehen.isEmpty()) gesehenSeitenAufraeumen();
            fokusGeaendert();
        } else if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
            detailKnopf = Math.max(0, detailKnopf - 1);
        } else if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            detailKnopf = Math.min(Math.max(0, kn.size() - 1), detailKnopf + 1);
        } else if (ok) {
            if (f != null && detailKnopf < kn.size()) knopfAusfuehren(kn.get(detailKnopf)[0], f);
        } else if ((k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) && f != null && abspielbar(f)) {
            abspielen(f, true);
        }
        buehne.invalidate();
        return true;
    }

    private void neueSeite(Seite s) {
        stapel.push(seite);
        seite = s;
        ansicht = Ansicht.LISTE;
        fokusGeaendert();
    }

    /**
     * Kategorie oder Filmreihe öffnen: seit 16.11.2026 als Poster-Wand über den ganzen Bildschirm (Wunsch Lukas – in den
     * Reihen nach Jahren hat man leicht übersehen, dass darunter noch Filme kommen). Oben steht groß der Name.
     * Genre: zuerst die Filmreihen als eigene Kachel (ab 2 Filmen der Reihe in diesem Genre), dann die übrigen Filme,
     * die am besten bewerteten zuerst; Gesehenes fehlt wie bisher. Filmreihe: alle Teile in der Reihenfolge des Erscheinens.
     */
    private void kategorieOeffnen(JSONObject s) {
        final String id = s.optString("Id");
        final boolean istReihe = istFilmreihe(s);
        final Seite neu = new Seite(istReihe ? reihenName(s) : s.optString("Name"));
        neu.kopf = s;
        neu.raster = true;
        neu.poster = true;
        neu.quer = istReihe ? Katalog.querUeberall() : Katalog.istQuer(s.optString("Name"));
        // Seit 23.12.2026 steht der Inhalt schon im Speicher (Katalog): die Wand ist sofort da, ohne Platzhalter
        JSONObject ri = istReihe ? reiheInfo(s) : null;
        List<JSONObject> da = istReihe ? Katalog.zu(ri != null ? ri.optJSONArray("filme") : null) : Katalog.inKategorie(s.optString("Name"));
        if (da != null) {
            wandFuellen(neu, s, istReihe, da);
            neueSeite(neu);
            nachladen();
            return;
        }
        neueSeite(neu);
        netz.execute(() -> {
            try {
                final JSONArray roh = jf.inhalt(id);
                h.post(() -> {
                    List<JSONObject> l = new ArrayList<>();
                    for (int k = 0; k < roh.length(); k++) if (roh.optJSONObject(k) != null) l.add(roh.optJSONObject(k));
                    wandFuellen(neu, s, istReihe, l);
                    if (seite == neu) {
                        nachladen();
                        fokusGeaendert();
                    }
                });
            } catch (Exception ignored) {
            }
        });
    }

    /** Poster-Wand einer Kategorie oder Filmreihe zusammenstellen. alle = ihre Filme (Reihenfolge egal). */
    private void wandFuellen(Seite neu, JSONObject s, boolean istReihe, List<JSONObject> alle) {
        List<JSONObject> filme = new ArrayList<>();
        for (JSONObject o : alle) if (istReihe || !Gesehen.hat(o)) filme.add(o);
        List<JSONObject> wand = new ArrayList<>();
        int reihenN = 0;
        JSONObject ri = istReihe ? reiheInfo(s) : null;
        JSONArray ord = ri != null ? ri.optJSONArray("filme") : null;
        if (istReihe) {
            // eine Filmreihe beginnt man beim ersten Teil
            nachErscheinen(filme);
            Collections.reverse(filme);
            wand.addAll(filme);
            if (ord != null && ord.length() > 0) {
                // Reihenfolge vom Pi: nach Episode (Star Wars I, II, III …), sonst nach Erscheinen (21.11.2026)
                Map<String, Integer> pos = new HashMap<>();
                for (int k = 0; k < ord.length(); k++) pos.put(ord.optString(k), k);
                wand.sort((x, y) -> Integer.compare(pos.getOrDefault(x.optString("Id"), 9999), pos.getOrDefault(y.optString("Id"), 9999)));
            }
        } else {
            // Filmreihen als eine Kachel am Ende der Wand; bei Horror steht jeder Film einzeln (quer_einzeln in katalog.json)
            Map<String, JSONObject> zuReihe = Katalog.einzeln(s.optString("Name")) ? new HashMap<>() : filmreihenMitglieder();
            Map<String, Integer> zahl = new HashMap<>();
            for (JSONObject o : filme) {
                JSONObject fr = zuReihe.get(o.optString("Id"));
                if (fr != null) zahl.merge(fr.optString("Id"), 1, Integer::sum);
            }
            Set<String> drin = new HashSet<>();
            List<JSONObject> rest = new ArrayList<>();
            for (JSONObject o : filme) {
                JSONObject fr = zuReihe.get(o.optString("Id"));
                Integer z = fr == null ? null : zahl.get(fr.optString("Id"));
                if (fr != null && z != null && z >= 2) {
                    if (drin.add(fr.optString("Id"))) wand.add(fr);
                } else rest.add(o);
            }
            reihenN = wand.size();
            wand.sort((x, y) -> reihenName(x).compareToIgnoreCase(reihenName(y)));
            rest.sort((x, y) -> Double.compare(note(y), note(x)));
            // Filmreihen ganz unten nach den Filmen, nicht mehr vorne dazwischen (Wunsch Lukas 22.11.2026)
            rest.addAll(wand);
            wand.clear();
            wand.addAll(rest);
        }
        posterWandFuellen(neu, wand);
        int n = wand.size() - reihenN;
        neu.kopfInfo = (n == 1 ? "1 Film" : n + " Filme")
                + (reihenN > 0 ? "   ·   " + (reihenN == 1 ? "1 Filmreihe" : reihenN + " Filmreihen") : "");
        if (wand.isEmpty()) neu.leer = !alle.isEmpty() ? "Alles schon gesehen" : "Keine Filme";
    }

    /** Bewertung aus TMDB. Eine glatte 10 (oder fast) stammt immer von ein, zwei Leuten und zählt nicht – sonst stand z. B.
     *  „Eiszeit“ mit 10,0 ganz vorne (23.12.2026). 0 = keine brauchbare Bewertung. */
    static double note(JSONObject e) {
        double n = e == null ? 0 : e.optDouble("CommunityRating", 0);
        return Double.isNaN(n) || n > 9.2 ? 0 : n;
    }

    /** Auflösung der Datei, wie man sie kennt: 4K, 1080p, 720p, 576p (DVD), 480p. Zählt die Breite, weil Kinoformate oben und
     *  unten beschnitten sind (1920x800 ist 1080p). null = unbekannt. */
    static String aufloesung(JSONObject e) {
        int b = e.optInt("Width", 0), hh = e.optInt("Height", 0);
        if (b <= 0 || hh <= 0) return null;
        if (b >= 3200 || hh >= 1900) return "4K";
        if (b >= 1800 || hh >= 1000) return "1080p";
        if (b >= 1200 || hh >= 700) return "720p";
        if (hh >= 500) return "576p";
        return b >= 940 ? "540p" : "480p";
    }

    /** Kachel „Sammlungen“: alle Filmreihen (Star Wars, Eberhofer …) als Poster-Wand. */
    private void sammlungenOeffnen(JSONObject kachel) {
        final Seite neu = new Seite("Sammlungen");
        neu.kopf = kachel;
        neu.quer = Katalog.querUeberall();
        List<JSONObject> l = new ArrayList<>(filmreihen);
        l.sort((x, y) -> reihenName(x).compareToIgnoreCase(reihenName(y)));
        posterWandFuellen(neu, l);
        neu.kopfInfo = l.size() == 1 ? "1 Filmreihe" : l.size() + " Filmreihen";
        if (l.isEmpty()) neu.leer = "Noch keine Filmreihen";
        neueSeite(neu);
    }

    private void serieOeffnen(JSONObject serie) {
        final String id = serie.optString("Id");
        final Seite neu = new Seite(serie.optString("Name"));
        neu.kopf = serie;
        neu.reihen.add(new Reihe("Staffeln", null, QUER));
        neueSeite(neu);
        netz.execute(() -> {
            try {
                JSONArray st = jf.staffeln(id);
                h.post(() -> {
                    neu.reihen.clear();
                    for (int i = 0; i < st.length(); i++) {
                        JSONObject s = st.optJSONObject(i);
                        neu.reihen.add(new Reihe(s.optString("Name"), "staffel:" + id + ":" + s.optString("Id"), QUER));
                    }
                    if (neu.reihen.isEmpty()) neu.leer = "Keine Folgen";
                    if (seite == neu) {
                        nachladen();
                        fokusGeaendert();
                    }
                });
            } catch (Exception ignored) {
            }
        });
    }

    private void ordnerOeffnen(JSONObject ordner) {
        final String id = ordner.optString("Id");
        final Seite neu = new Seite(ordnerName(ordner));
        neu.kopf = ordner;
        neu.raster = true; // Kopf sofort, die Wand kommt, sobald der Inhalt da ist
        neu.kopfInfo = "";
        neueSeite(neu);
        netz.execute(() -> {
            try {
                JSONArray a = jf.ordner(id);
                h.post(() -> {
                    List<JSONObject> unter = new ArrayList<>(), bilderListe = new ArrayList<>();
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.optJSONObject(i);
                        if (o == null) continue;
                        if (o.optBoolean("IsFolder", false)) unter.add(o);
                        else bilderListe.add(o);
                    }
                    List<JSONObject> alle = new ArrayList<>(unter);
                    alle.addAll(bilderListe);
                    rasterFuellen(neu, alle);
                    StringBuilder info = new StringBuilder();
                    String zr = zeitraum(bilderListe);
                    if (zr != null) info.append(zr);
                    if (!unter.isEmpty()) info.append(info.length() > 0 ? "   ·   " : "").append(unter.size()).append(" Ordner");
                    if (!bilderListe.isEmpty()) info.append(info.length() > 0 ? "   ·   " : "").append(anzahlText(bilderListe));
                    neu.kopfInfo = info.toString();
                    if (neu.reihen.isEmpty()) neu.leer = "Leer";
                    if (seite == neu) {
                        nachladen();
                        fokusGeaendert();
                    }
                });
            } catch (Exception ignored) {
            }
        });
    }

    static String anzahlText(List<JSONObject> l) {
        int f = 0, v = 0;
        for (JSONObject o : l) {
            if ("Video".equals(typ(o))) v++;
            else f++;
        }
        StringBuilder sb = new StringBuilder();
        if (f > 0) sb.append(f).append(f == 1 ? " Foto" : " Fotos");
        if (v > 0) sb.append(sb.length() > 0 ? " · " : "").append(v).append(v == 1 ? " Video" : " Videos");
        return sb.toString();
    }

    private void abspielen(JSONObject f, boolean fortsetzen) {
        String id = f.optString("Id");
        String titel = f.optString("Name");
        if ("Episode".equals(typ(f))) titel = f.optString("SeriesName", titel) + " · " + titel;
        ausPlayer = true;
        PlayerActivity.starten(this, id, titel, fortsetzen ? Jellyfin.position(f) : 0, logoUrlFuer(f));
    }

    // ------------------------------------------------------------------ Suche

    private void sucheOeffnen() {
        if (ansicht != Ansicht.SUCHE) sucheZurueck = ansicht == Ansicht.DETAIL ? Ansicht.LISTE : ansicht;
        ansicht = Ansicht.SUCHE;
        inTreffern = false;
        inVorschlag = false;
        tasteZeile = 1;
        tasteSpalte = 0;
        katalogLaden(10 * 60_000L);   // meist längst fertig (lädt schon beim Start)
        suchenJetzt();
        fokusGeaendert();
    }

    // Eingabe (neu 23.12.2026, Meldung Lukas: „ich drücke Löschen, Löschen, Löschen, dann tut er einen Buchstaben weg“):
    // Jeder echte Tastendruck zählt, egal wie schnell. Früher galt alles unter 300 ms als doppelt, und jeder verschluckte
    // Druck hat diese Sperre auch noch verlängert.
    // Was wirklich doppelt kam (Meldung 22.11.2026), sind Wiederholungen: Die Fernbedienung meldet das Loslassen spät und
    // Android schickt getRepeatCount > 0 hinterher. Die tippen weiterhin nie. Bleibt OK auf „Löschen“ aber wirklich
    // gedrückt (ab ca. 0,6 s), löscht es zügig weiter.
    private String letzteEingabe = "";
    private long letzteEingabeZeit;
    private int tasteWdh;
    private long tasteZeit;
    private long halteBeginn, halteLetzte;

    /** true = dieses Ereignis zählt nicht (Wiederholung oder Prellen). */
    private boolean zaehltNicht(String was) {
        if (tasteWdh > 0) return true;
        long z = tasteZeit > 0 ? tasteZeit : SystemClock.uptimeMillis();
        boolean prellt = was.equals(letzteEingabe) && z - letzteEingabeZeit < 45;   // so schnell drückt niemand zweimal
        if (!prellt) {
            letzteEingabe = was;
            letzteEingabeZeit = z;
        }
        return prellt;
    }

    private void tippen(String s) {
        if (zaehltNicht("t" + s)) return;
        if (suchText.length() < 40 && !(" ".equals(s) && (suchText.length() == 0 || suchText.charAt(suchText.length() - 1) == ' '))) suchText.append(s);
        eingabeGeaendert();
    }

    private void loeschen() {
        long z = tasteZeit > 0 ? tasteZeit : SystemClock.uptimeMillis();
        if (tasteWdh > 0) {
            // gehalten: erst nach 600 ms loslegen (einzelne verspätete Wiederholungen zählen nicht), dann alle 70 ms ein Zeichen
            if (z - halteBeginn < 600 || z - halteLetzte < 70) return;
            halteLetzte = z;
        } else {
            if (zaehltNicht("l")) return;
            halteBeginn = z;
            halteLetzte = z;
        }
        if (suchText.length() > 0) suchText.setLength(suchText.length() - 1);
        eingabeGeaendert();
    }

    private void allesLoeschen() {
        if (zaehltNicht("a")) return;
        suchText.setLength(0);
        eingabeGeaendert();
    }

    private void eingabeGeaendert() {
        strichAb = SystemClock.uptimeMillis();   // der Strich bleibt beim Tippen sichtbar
        trefferFokus = 0;
        suchenJetzt();
        buehne.invalidate();
    }

    // Die Suche läuft im Hintergrund, es gilt immer nur das Ergebnis der neuesten Eingabe.
    private final ExecutorService suchFaden = Executors.newSingleThreadExecutor();
    private int suchNr;
    private volatile int suchNrAktuell;
    private final List<String> vorschlaege = new ArrayList<>();
    private String suchKopf = "";
    private boolean inVorschlag;
    private int vorschlagFokus;
    private long strichAb;

    private void suchenJetzt() {
        final int nr = ++suchNr;
        suchNrAktuell = nr;
        final Katalog.Stand k = Katalog.stand();
        final String q = suchText.toString().trim();
        if (k == null) {
            suchErgebnis(nr, new ArrayList<>(), "Wird geladen …", null);
            return;
        }
        if (suchFaden.isShutdown()) return;
        suchFaden.execute(() -> {
            if (nr != suchNrAktuell) return;   // inzwischen weitergetippt: gar nicht erst rechnen
            List<JSONObject> erg;
            String kopf;
            List<String> vor = null;
            try {
                if (q.isEmpty()) {
                    // Vorschläge: zuletzt hinzugefügt
                    List<JSONObject> l = new ArrayList<>(k.alle);
                    l.sort((a, b) -> b.optString("DateCreated").compareTo(a.optString("DateCreated")));
                    erg = new ArrayList<>(l.subList(0, Math.min(15, l.size())));
                    kopf = "Neu hinzugefügt";
                    vor = Suche.anfang(k.index, java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1);
                } else {
                    Suche.Ergebnis<JSONObject> e = Suche.suchen(q, k.index, 90);
                    erg = e.liste;
                    kopf = e.kopf;
                    vor = e.vorschlaege;
                }
            } catch (Exception e) {
                erg = new ArrayList<>();
                kopf = "Nichts gefunden";
            }
            final List<JSONObject> fertig = erg;
            final String kf = kopf;
            final List<String> vf = vor;
            h.post(() -> suchErgebnis(nr, fertig, kf, vf));
        });
    }

    private void suchErgebnis(int nr, List<JSONObject> erg, String kopf, List<String> vor) {
        if (nr != suchNr) return; // inzwischen weitergetippt
        treffer.clear();
        treffer.addAll(erg);
        suchKopf = kopf;
        vorschlaege.clear();
        if (vor != null) vorschlaege.addAll(vor);
        if (inVorschlag && vorschlaege.isEmpty()) {
            inVorschlag = false;
            if (!treffer.isEmpty() && zuTreffern) inTreffern = true;
        }
        if (zuTreffern) {
            // Vorschlag ausgewählt: gleich zum ersten Film springen
            zuTreffern = false;
            inVorschlag = false;
            inTreffern = !treffer.isEmpty();
            trefferFokus = 0;
        }
        vorschlagFokus = Math.min(vorschlagFokus, Math.max(0, vorschlaege.size() - 1));
        trefferFokus = Math.min(trefferFokus, Math.max(0, treffer.size() - 1));
        if (treffer.isEmpty()) inTreffern = false;
        for (int i = 0; i < Math.min(15, treffer.size()); i++)
            bilder.laden(kartenUrl(treffer.get(i), POSTER), (u, b) -> buehne.invalidate());
        fokusGeaendert();
        buehne.invalidate();
    }

    private boolean zuTreffern;

    /** Vorschlag („Weltraum“, „Tom Hanks“) übernehmen: ganzes Wort steht im Suchfeld, Fokus auf dem ersten Film. */
    private void vorschlagNehmen(String v) {
        suchText.setLength(0);
        suchText.append(v.toLowerCase(Locale.GERMAN));
        zuTreffern = true;
        strichAb = SystemClock.uptimeMillis();
        suchenJetzt();
    }

    /** Taste der Bildschirmtastatur: Zeile 0 = Leerzeichen, Löschen, Alles löschen; danach das Buchstabenfeld. */
    private boolean sucheTaste(int k, boolean ok, boolean zurueck) {
        if (zurueck) {
            ansicht = sucheZurueck;
            fokusGeaendert();
            return true;
        }
        if (inVorschlag) {
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (vorschlagFokus > 0) vorschlagFokus--;
                    else {
                        inVorschlag = false;
                        tasteSpalte = 5;
                    }
                    break;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (vorschlagFokus < vorschlaege.size() - 1) vorschlagFokus++;
                    break;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (!treffer.isEmpty()) {
                        inVorschlag = false;
                        inTreffern = true;
                        trefferFokus = Math.min(trefferFokus, Math.min(SUCH_SPALTEN, treffer.size()) - 1);
                        fokusGeaendert();
                    }
                    break;
                default:
                    if (ok && tasteWdh == 0 && vorschlagFokus < vorschlaege.size()) vorschlagNehmen(vorschlaege.get(vorschlagFokus));
            }
            buehne.invalidate();
            return true;
        }
        if (inTreffern) {
            int sp = trefferFokus % SUCH_SPALTEN;
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (sp == 0) {
                        inTreffern = false;
                        tasteSpalte = 5;
                    } else trefferFokus--;
                    break;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (sp < SUCH_SPALTEN - 1 && trefferFokus < treffer.size() - 1) trefferFokus++;
                    break;
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (trefferFokus >= SUCH_SPALTEN) trefferFokus -= SUCH_SPALTEN;
                    else if (!vorschlaege.isEmpty()) {
                        inTreffern = false;
                        inVorschlag = true;
                        vorschlagFokus = 0;
                    }
                    break;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (trefferFokus + SUCH_SPALTEN < treffer.size()) trefferFokus += SUCH_SPALTEN;
                    else if (trefferFokus / SUCH_SPALTEN < (treffer.size() - 1) / SUCH_SPALTEN) trefferFokus = treffer.size() - 1;
                    break;
                default:
                    if ((ok && tasteWdh == 0) || k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                        if (trefferFokus < treffer.size()) {
                            JSONObject e = treffer.get(trefferFokus);
                            if (!ok && abspielbar(e)) abspielen(e, true);
                            else oeffnen(e, null, Ansicht.SUCHE);
                        }
                    }
            }
            // nächste Zeilen vorladen
            for (int i = trefferFokus; i < Math.min(treffer.size(), trefferFokus + 3 * SUCH_SPALTEN); i++)
                bilder.laden(kartenUrl(treffer.get(i), POSTER), (u, b) -> buehne.invalidate());
            fokusGeaendert();
            return true;
        }
        int zeilen = TASTEN.length + 1;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (tasteZeile == 0) {
                    if (tasteSpalte >= 2) tasteSpalte -= 2;
                    else leisteAuf();
                } else if (tasteSpalte > 0) tasteSpalte--;
                else leisteAuf();
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (tasteZeile == 0 && tasteSpalte < 4) tasteSpalte += 2;
                else if (tasteZeile > 0 && tasteSpalte < 5) tasteSpalte++;
                else if (tasteZeile <= 1 && !vorschlaege.isEmpty()) {
                    // oben rechts hinaus: zu den Vorschlägen, weiter unten direkt zu den Filmen
                    inVorschlag = true;
                    vorschlagFokus = 0;
                } else if (!treffer.isEmpty()) {
                    inTreffern = true;
                    int zeile = Math.max(0, tasteZeile - 1) / 3;
                    trefferFokus = Math.min(treffer.size() - 1, zeile * SUCH_SPALTEN);
                    fokusGeaendert();
                }
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (tasteZeile > 0) tasteZeile--;
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (tasteZeile < zeilen - 1) tasteZeile++;
                break;
            default:
                if (ok) {
                    if (tasteZeile == 0) {
                        if (tasteSpalte < 2) tippen(" ");
                        else if (tasteSpalte < 4) loeschen();
                        else allesLoeschen();
                    } else {
                        tippen(TASTEN[tasteZeile - 1][tasteSpalte]);
                    }
                }
        }
        buehne.invalidate();
        return true;
    }

    // ------------------------------------------------------------------ Fotos im Vollbild

    private Bitmap fotoBild, fotoVorher;
    private long fotoWechsel;
    private String fotoUrl;

    private void fotoOeffnen(JSONObject e) {
        fotos.clear();
        fotoReihe = aktuelle();
        for (Reihe r : seite.reihen)
            for (JSONObject o : r.eintraege)
                if ("Photo".equals(typ(o)) || "Video".equals(typ(o))) fotos.add(o);
        fotoIdx = 0;
        for (int i = 0; i < fotos.size(); i++) if (fotos.get(i).optString("Id").equals(e.optString("Id"))) fotoIdx = i;
        ansicht = Ansicht.FOTO;
        diashow = false;
        fotoInfo = true;
        h.postDelayed(() -> {
            fotoInfo = false;
            buehne.invalidate();
        }, 2500);
        fotoLaden();
    }

    private void fotoLaden() {
        if (fotos.isEmpty()) return;
        JSONObject e = fotos.get(fotoIdx);
        final String url = Jellyfin.foto(e.optString("Id"), Jellyfin.tag(e, "Primary"));
        fotoUrl = url;
        Bitmap b = bilder.sofort(url);
        if (b != null) fotoZeigen(b);
        else bilder.laden(url, (u, bm) -> {
            if (u.equals(fotoUrl) && bm != null) fotoZeigen(bm);
        });
        // Nachbarn vorladen
        for (int d : new int[]{1, -1}) {
            int n = fotoIdx + d;
            if (n >= 0 && n < fotos.size()) {
                JSONObject o = fotos.get(n);
                bilder.laden(Jellyfin.foto(o.optString("Id"), Jellyfin.tag(o, "Primary")), null);
            }
        }
    }

    private void fotoZeigen(Bitmap b) {
        if (b == fotoBild) return;
        fotoVorher = fotoBild;
        fotoBild = b;
        fotoWechsel = SystemClock.uptimeMillis();
        buehne.invalidate();
    }

    private final Runnable diaWeiter = new Runnable() {
        @Override
        public void run() {
            if (ansicht != Ansicht.FOTO || !diashow) return;
            if (fotoIdx < fotos.size() - 1) fotoIdx++;
            else fotoIdx = 0;
            fotoLaden();
            h.postDelayed(this, 5000);
        }
    };

    private boolean fotoTaste(int k, boolean ok, boolean zurueck) {
        if (zurueck) {
            diashow = false;
            h.removeCallbacks(diaWeiter);
            // Fokus in der Liste auf das zuletzt gezeigte Bild setzen
            if (!fotos.isEmpty()) {
                String id = fotos.get(fotoIdx).optString("Id");
                for (int i = 0; i < seite.reihen.size(); i++) {
                    Reihe r = seite.reihen.get(i);
                    for (int j = 0; j < r.eintraege.size(); j++)
                        if (r.eintraege.get(j).optString("Id").equals(id)) {
                            seite.akt = i;
                            r.fokus = j;
                        }
                }
            }
            fotoBild = null;
            fotoVorher = null;
            ansicht = Ansicht.LISTE;
            fokusGeaendert();
            return true;
        }
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (fotoIdx > 0) {
                    fotoIdx--;
                    fotoLaden();
                }
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (fotoIdx < fotos.size() - 1) {
                    fotoIdx++;
                    fotoLaden();
                }
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                fotoInfo = !fotoInfo;
                break;
            default:
                if (fotos.isEmpty()) break;
                JSONObject e = fotos.get(fotoIdx);
                if ("Video".equals(typ(e))) {
                    abspielen(e, false);
                } else if (ok || k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                    diashow = !diashow;
                    h.removeCallbacks(diaWeiter);
                    if (diashow) h.postDelayed(diaWeiter, 5000);
                    fotoInfo = true;
                    h.postDelayed(() -> {
                        fotoInfo = false;
                        buehne.invalidate();
                    }, 1800);
                }
        }
        buehne.invalidate();
        return true;
    }

    // ------------------------------------------------------------------ Texte

    static String dauer(long ticks) {
        long min = ticks / 600_000_000L;
        if (min <= 0) return null;
        long std = min / 60, rest = min % 60;
        return std > 0 ? std + " Std. " + rest + " Min." : rest + " Min.";
    }

    /** Film nur in DVD-Qualität? (Jellyfin-Tag „DVD“) */
    static boolean dvd(JSONObject e) {
        return tag(e, "DVD") || tag(e, "DVD 720p");
    }

    /** Blaues Schild „Blu-ray“: ab 1080p, dazu 720p-Filme mit genug Bilddaten (Tag „Blu-ray 720p“, Regel in kino_pflege.py, 23.12.2026). */
    static boolean bluray(JSONObject e) {
        return tag(e, "Blu-ray") || tag(e, "Blu-ray 720p");
    }

    static boolean tag(JSONObject e, String name) {
        JSONArray t = e.optJSONArray("Tags");
        if (t == null) return false;
        for (int i = 0; i < t.length(); i++) if (name.equalsIgnoreCase(t.optString(i))) return true;
        return false;
    }

    static String fsk(String r) {
        if (r == null || r.isEmpty()) return null;
        String z = r.replaceAll("[^0-9]", "");
        if (z.isEmpty()) return null;
        return "FSK " + z;
    }

    static String datum(JSONObject e) {
        String d = e.optString("PremiereDate", "");
        if (d.isEmpty()) d = e.optString("DateCreated", "");
        if (d.length() < 10) return null;
        String[] t = d.substring(0, 10).split("-");
        if (t.length < 3) return null;
        String[] monate = {"Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August", "September", "Oktober", "November", "Dezember"};
        try {
            int m = Integer.parseInt(t[1]);
            return Integer.parseInt(t[2]) + ". " + monate[Math.max(0, Math.min(11, m - 1))] + " " + t[0];
        } catch (Exception ex) {
            return null;
        }
    }

    // ------------------------------------------------------------------ Zeichnen

    private final class Buehne extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint symbolStift = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint titel, meta, text, reiheText, knopf, gross, klein, karte, leisteText, taste, reiheName, reiheKlein;
        private final RectF r = new RectF();
        private final Matrix m = new Matrix();
        private long letzt = SystemClock.uptimeMillis();
        private final Map<Reihe, Float> scrolls = new HashMap<>();
        private float fokusZoom = 1f, detailAnim, leisteAnim, leisteFokusY = -1, sucheScroll, bewAnim;
        private float szeneHoch;          // 0..1: in der Poster-Wand einer Kategorie rutscht die Szene nach oben (Motiv neben den Namen)
        private long blinkt;              // in so vielen Millisekunden wechselt der Strich im Suchfeld
        private boolean effektAn;         // die Genre-Szene bewegt sich: ruhig weiterzeichnen (ca. 25 Bilder pro Sekunde)
        private float filmA;              // 0..1: so weit ist das ruhige Bild der Kategorie ausgeblendet (darunter läuft ihr Video)
        private float hell;               // 0..1: Kategorie mit neuem Hintergrund – nur ein Hauch dunkler Verlauf, sonst sieht man links nichts
        private String titelWartet;       // Schriftzug, der gerade geladen wird, und seit wann
        private long titelSeit;
        private JSONObject letzterFokus;
        private final Path[] symbole = new Path[LEISTE.length];
        private final Bitmap[] appSymbole = new Bitmap[APPS]; // echte App-Symbole (Spotify, Prime, Netflix, YouTube)

        Buehne(Context c) {
            super(c);          // kein eigener Hintergrund: darunter liegen die Grundfarbe und das Video der Kategorie (GenreVideo)
            titel = stift(c, 88, 800, 0xFFFFFFFF);
            titel.setLetterSpacing(-0.02f);
            meta = stift(c, 28, 600, 0xE6FFFFFF);
            text = stift(c, 28, 450, 0xC8FFFFFF);
            reiheText = stift(c, 30, 650, 0xE6FFFFFF);
            reiheName = stift(c, 25, 700, 0xFFFFFFFF);
            reiheName.setShadowLayer(6, 0, 2, 0xA6000000);
            reiheKlein = stift(c, 12.5f, 600, 0xF2FFFFFF);   // Schildchen „Sammlung · 3 Filme“ (gläsern, kein Gelb)
            reiheKlein.setLetterSpacing(0.02f);
            reiheKlein.setShadowLayer(2, 0, 1, 0x59000000);
            knopf = stift(c, 30, 650, 0xFFFFFFFF);
            gross = stift(c, 130, 800, 0xFFFFFFFF);
            klein = stift(c, 26, 500, 0xB3FFFFFF);
            karte = stift(c, 26, 650, 0xFFFFFFFF);
            leisteText = stift(c, 38, 650, 0xFFFFFFFF);
            taste = stift(c, 36, 600, 0xFFFFFFFF);
            sFakt = stift(c, 27, 600, 0xFFFFFFFF);
            sSchild = stift(c, 23, 700, 0xFFFFFFFF);
            sSpruch = stift(c, 31, 700, 0xFFFFFFFF);
            sSpruch.setLetterSpacing(-0.003f);
            sText = stift(c, 27, 450, 0xE6FFFFFF);
            sLeute = stift(c, 23, 600, 0xDBFFFFFF);
            sReihe = stift(c, 27, 700, 0xFFFFFFFF);
            symbole[APPS] = Symbole.SUCHE;
            symbole[APPS + 1] = symbolFilm();
            symbole[APPS + 2] = symbolSerie();
            symbole[APPS + 3] = symbolMusik();
            symbole[APPS + 4] = symbolMerk();
            symbole[APPS + 5] = symbolStern();
            symbole[APPS + 6] = symbolFoto();
            for (int i = 0; i < APPS; i++) {
                symbole[i] = symbolFilm(); // falls die App fehlt
                appSymbole[i] = appSymbol(appPaket(i));
            }
        }

        /** Symbol der installierten App als kleines Bild (einmal beim Start gezeichnet). */
        private Bitmap appSymbol(String pkg) {
            if (pkg == null) return null;
            try {
                Drawable d = getPackageManager().getApplicationIcon(pkg);
                Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                d.setBounds(0, 0, 96, 96);
                d.draw(c);
                return b;
            } catch (Exception e) {
                return null;
            }
        }

        private TextPaint stift(Context c, float g, int w, int farbe) {
            TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
            t.setTypeface(Schriften.gewicht(c, w));
            t.setTextSize(g);
            t.setColor(farbe);
            return t;
        }

        private Path symbolFilm() {
            Path s = new Path();
            s.addRoundRect(new RectF(3, 5, 21, 19), 3, 3, Path.Direction.CW);
            s.moveTo(10, 9);
            s.lineTo(15, 12);
            s.lineTo(10, 15);
            s.close();
            return s;
        }

        private Path symbolSerie() {
            Path s = new Path();
            s.addRoundRect(new RectF(3, 7, 21, 18), 2.5f, 2.5f, Path.Direction.CW);
            s.moveTo(8.5f, 3);
            s.lineTo(12, 7);
            s.lineTo(15.5f, 3);
            s.moveTo(8, 21);
            s.lineTo(16, 21);
            return s;
        }

        private Path symbolMusik() {
            Path s = new Path();
            s.moveTo(9, 17.5f);
            s.lineTo(9, 6);
            s.lineTo(19.5f, 4);
            s.lineTo(19.5f, 15.5f);
            s.moveTo(9, 9.5f);
            s.lineTo(19.5f, 7.5f);
            s.addCircle(6.6f, 17.5f, 2.4f, Path.Direction.CW);
            s.addCircle(17.1f, 15.5f, 2.4f, Path.Direction.CW);
            return s;
        }

        private Path symbolMerk() {
            Path s = new Path();
            s.moveTo(6.5f, 3.5f);
            s.lineTo(17.5f, 3.5f);
            s.lineTo(17.5f, 20.5f);
            s.lineTo(12f, 16.5f);
            s.lineTo(6.5f, 20.5f);
            s.close();
            return s;
        }

        private Path symbolStern() {
            Path s = new Path();
            float[] xy = {12f, 3.2f, 14.7f, 8.7f, 20.7f, 9.6f, 16.35f, 13.8f, 17.35f, 19.8f, 12f, 17f, 6.65f, 19.8f, 7.65f, 13.8f,
                    3.3f, 9.6f, 9.3f, 8.7f};
            s.moveTo(xy[0], xy[1]);
            for (int i = 2; i < xy.length; i += 2) s.lineTo(xy[i], xy[i + 1]);
            s.close();
            return s;
        }

        private Path symbolFoto() {
            Path s = new Path();
            s.addRoundRect(new RectF(3, 5, 21, 19), 3, 3, Path.Direction.CW);
            s.moveTo(3.5f, 17);
            s.lineTo(9, 11.5f);
            s.lineTo(13, 15.5f);
            s.lineTo(15.5f, 13);
            s.lineTo(20.5f, 17.5f);
            s.addCircle(16.2f, 9.2f, 1.6f, Path.Direction.CW);
            return s;
        }

        /** weiche Annaeherung, zeitbasiert (unabhaengig von der Bildrate) */
        private float naeher(float ist, float soll, float dt, float tau) {
            float k = 1f - (float) Math.exp(-dt / tau);
            float v = ist + (soll - ist) * k;
            return Math.abs(soll - v) < 0.001f ? soll : v;
        }

        @Override
        protected void onDraw(Canvas c) {
            long jetzt = SystemClock.uptimeMillis();
            float dt = Math.min(64, jetzt - letzt);
            letzt = jetzt;
            boolean weiter = false;
            effektAn = false;

            float s = getWidth() / 1920f;
            c.save();
            c.scale(s, s);

            switch (ansicht) {
                case ANMELDEN:
                    anmeldenZeichnen(c);
                    break;
                case LADEN:
                    hintergrundLeer(c, 0xFF2A1F05);
                    break;
                case FEHLER:
                    hintergrundLeer(c, 0xFF3A0F0F);
                    mitte(c, fehlerText != null ? fehlerText : "Fehler", "OK = nochmal versuchen");
                    break;
                case FOTO:
                    weiter = fotoZeichnen(c);
                    break;
                default:
                    weiter = listeZeichnen(c, dt);
            }

            // Seitenleiste liegt ueber allem
            float ziel = leiste ? 1f : 0f;
            leisteAnim = naeher(leisteAnim, ziel, dt, 45);
            if (leisteAnim != ziel) weiter = true;
            if (leisteAnim > 0.002f) weiter |= leisteZeichnen(c, dt);

            // Bewerten liegt ganz oben
            float bz = bew ? 1f : 0f;
            bewAnim = naeher(bewAnim, bz, dt, 60);
            if (bewAnim != bz) weiter = true;
            if (bewAnim > 0.002f && bewKarte != null) weiter |= bewertenZeichnen(c);

            if (hinweisText != null && SystemClock.uptimeMillis() < hinweisBis) {
                knopf.setTextSize(30);
                float hw = knopf.measureText(hinweisText) + 80;
                RectF pl = new RectF(960 - hw / 2, 948, 960 + hw / 2, 1020);
                p.setColor(0xD91A1C22);
                c.drawRoundRect(pl, 36, 36, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f);
                p.setColor(0x40FFFFFF);
                c.drawRoundRect(pl, 36, 36, p);
                p.setStyle(Paint.Style.FILL);
                knopf.setTextAlign(Paint.Align.CENTER);
                c.drawText(hinweisText, 960, 995, knopf);
                knopf.setTextAlign(Paint.Align.LEFT);
                weiter = true;
            }
            c.restore();
            if (weiter) postInvalidateOnAnimation();
            else if (effektAn) postInvalidateDelayed(40);
            else if (blinkt > 0) postInvalidateDelayed(blinkt);
            blinkt = 0;
        }

        private void hintergrundLeer(Canvas c, int farbe) {
            p.setShader(new RadialGradient(1500, 160, 1100, farbe, 0xFF07080B, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, 1920, 1080, p);
            p.setShader(null);
        }

        private void mitte(Canvas c, String oben, String unten) {
            knopf.setTextAlign(Paint.Align.CENTER);
            knopf.setTextSize(44);
            c.drawText(oben, 960, 520, knopf);
            knopf.setTextSize(30);
            knopf.setTextAlign(Paint.Align.LEFT);
            if (unten != null) {
                klein.setTextAlign(Paint.Align.CENTER);
                c.drawText(unten, 960, 580, klein);
                klein.setTextAlign(Paint.Align.LEFT);
            }
        }

        private void anmeldenZeichnen(Canvas c) {
            hintergrundLeer(c, 0xFF3A2C05);
            glas(c, 510, 300, 1410, 780, 44, 0x2EFFFFFF);
            knopf.setTextAlign(Paint.Align.CENTER);
            knopf.setTextSize(40);
            c.drawText("Filme verbinden", 960, 400, knopf);
            if (qcCode != null) {
                String code = qcCode.length() == 6 ? qcCode.substring(0, 3) + " " + qcCode.substring(3) : qcCode;
                gross.setTextAlign(Paint.Align.CENTER);
                gross.setColor(GELB);
                c.drawText(code, 960, 590, gross);
                gross.setColor(0xFFFFFFFF);
                gross.setTextAlign(Paint.Align.LEFT);
                klein.setTextAlign(Paint.Align.CENTER);
                c.drawText("Jellyfin am Handy oder PC  →  Profil  →  Quick Connect", 960, 690, klein);
                klein.setTextAlign(Paint.Align.LEFT);
            }
            knopf.setTextSize(30);
            knopf.setTextAlign(Paint.Align.LEFT);
        }

        /** Einfaches Glas (ohne Unschaerfe) */
        private void glas(Canvas c, float l, float t, float rr, float b, float rad, int toenung) {
            r.set(l, t, rr, b);
            p.setStyle(Paint.Style.FILL);
            p.setColor(toenung);
            c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(0x4DFFFFFF);
            c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
        }

        /** Liquid Glass: verwischter Hintergrund, Toenung, Lichtkante oben, feiner Rand. */
        private void echtesGlas(Canvas c, RectF flaeche, float rad, float alpha) {
            int a = Math.round(255 * alpha);
            Bitmap u = unscharf;
            // Schatten
            p.setColor(0xFF000000);
            p.setAlpha(a);
            p.setShadowLayer(Ani.schatten(80), 0, 30, Ani.farbe(0x000000, 0.45f * alpha));
            c.drawRoundRect(flaeche, rad, rad, p);
            p.clearShadowLayer();
            if (u != null) {
                BitmapShader sh = new BitmapShader(u, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                Matrix mm = new Matrix();
                mm.setScale(1920f / u.getWidth(), 1080f / u.getHeight());
                sh.setLocalMatrix(mm);
                p.setShader(sh);
                p.setAlpha(a);
                c.drawRoundRect(flaeche, rad, rad, p);
                p.setShader(null);
            } else {
                p.setColor(0xFF1C1F26);
                p.setAlpha(a);
                c.drawRoundRect(flaeche, rad, rad, p);
            }
            // dunkle Toenung fuer Lesbarkeit, darueber etwas Weiss
            p.setColor(0x59000000);
            p.setAlpha(Math.round(0x59 * alpha));
            c.drawRoundRect(flaeche, rad, rad, p);
            p.setColor(0x1AFFFFFF);
            p.setAlpha(Math.round(0x1A * alpha));
            c.drawRoundRect(flaeche, rad, rad, p);
            // Lichtkante oben
            p.setShader(new LinearGradient(0, flaeche.top, 0, flaeche.top + 220,
                    Ani.farbe(0xFFFFFF, 0.16f * alpha), 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawRoundRect(flaeche, rad, rad, p);
            p.setShader(null);
            // Rand
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.6f);
            p.setColor(Ani.farbe(0xFFFFFF, 0.32f * alpha));
            c.drawRoundRect(flaeche, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(255);
        }

        // -------------------------------------------------- Seitenleiste

        /** Mitte des Leisten-Eintrags i (11 Einträge, zwischen Apps und Suche etwas Luft für die Linie).
         *  Ohne Überschrift beginnt die Leiste oben; Abstand oben und unten zum Glasrand gleich. */
        private float leisteY(int i) {
            return 108 + i * LEISTE_SCHRITT + (i >= APPS ? 24 : 0);
        }

        private boolean leisteZeichnen(Canvas c, float dt) {
            boolean weiter = false;
            float a = Ani.AUS.getInterpolation(leisteAnim);
            // Inhalt abdunkeln
            p.setColor(0xFF000000);
            p.setAlpha(Math.round(110 * a));
            c.drawRect(0, 0, 1920, 1080, p);
            p.setAlpha(255);

            float x = -440 + 480 * a; // von links hereinfahren
            RectF f = new RectF(x, 40, x + 420, 1040);
            echtesGlas(c, f, 48, Math.min(1f, a * 1.4f));

            // Oben die Apps (Spotify, Prime Video, Netflix, YouTube), dann eine feine Linie, dann Suche und die
            // Bereiche. Die Überschrift „Lukas Kino“ ist seit 04.11.2026 raus (Platz für Spotify und Musik).
            float zielY = leisteY(leistePos);
            leisteFokusY = leisteFokusY < 0 ? zielY : naeher(leisteFokusY, zielY, dt, 45);
            if (leisteFokusY != zielY) weiter = true;
            // Auswahl-Pille gleitet
            r.set(f.left + 22, leisteFokusY - 40, f.right - 22, leisteFokusY + 40);
            p.setColor(0xFFFFFFFF);
            p.setAlpha(Math.round(242 * a));
            p.setShadowLayer(Ani.schatten(24), 0, 8, Ani.farbe(0x000000, 0.25f * a));
            c.drawRoundRect(r, 40, 40, p);
            p.clearShadowLayer();

            // Trennlinie zwischen den Apps und dem Kino
            float linieY = (leisteY(APPS - 1) + leisteY(APPS)) / 2f;
            p.setColor(0xFFFFFFFF);
            p.setAlpha(Math.round(46 * a));
            c.drawRect(f.left + 52, linieY - 1, f.right - 52, linieY + 1, p);
            p.setAlpha(255);

            for (int i = 0; i < LEISTE.length; i++) {
                float y = leisteY(i);
                float naehe = Math.max(0f, 1f - Math.abs(leisteFokusY - y) / LEISTE_SCHRITT);
                int farbe = mischen(0xFFFFFFFF, 0xFF15171C, naehe);
                Bitmap app = i < APPS ? appSymbole[i] : null;
                if (app != null) {
                    // echtes App-Symbol, abgerundet
                    r.set(f.left + 50, y - 22, f.left + 94, y + 22);
                    p.setAlpha(Math.round(255 * a));
                    BitmapShader bs = new BitmapShader(app, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    m.reset();
                    m.setScale(r.width() / app.getWidth(), r.height() / app.getHeight());
                    m.postTranslate(r.left, r.top);
                    bs.setLocalMatrix(m);
                    p.setShader(bs);
                    c.drawRoundRect(r, 11, 11, p);
                    p.setShader(null);
                    p.setAlpha(255);
                } else {
                    Symbole.malen(c, symbole[i], f.left + 52, y - 20, 40, 2f, Ani.farbe(farbe & 0xFFFFFF, a), symbolStift);
                    symbolStift.setStyle(Paint.Style.FILL);
                }
                leisteText.setColor(farbe);
                leisteText.setAlpha(Math.round(255 * a));
                c.drawText(LEISTE[i], f.left + 114, y + 13, leisteText);
                // aktiver Bereich: kleiner gelber Punkt
                boolean aktiv = (i == APPS && ansicht == Ansicht.SUCHE)
                        || (i > APPS && ansicht != Ansicht.SUCHE && bereich == Bereich.values()[i - APPS - 1]);
                if (aktiv) {
                    p.setColor(GELB);
                    p.setAlpha(Math.round(255 * a));
                    c.drawCircle(f.right - 58, y, 7, p);
                }
            }
            leisteText.setColor(0xFFFFFFFF);
            p.setAlpha(255);
            return weiter;
        }

        // -------------------------------------------------- Liste mit Hintergrund, Infos und Reihen

        private boolean listeZeichnen(Canvas c, float dt) {
            boolean weiter = false;
            float blend = Math.min(1f, (SystemClock.uptimeMillis() - ueberblendStart) / 280f);
            blend = Ani.EASE.getInterpolation(blend);
            if (blend < 1f) weiter = true;
            // Genre-Szene: in der Poster-Wand der Kategorie rutscht das Bild nach oben, damit das Motiv neben dem Namen steht
            boolean wandSzene = szeneGenre != null && seite.raster && seite.poster && ansicht == Ansicht.LISTE;
            float hz = wandSzene ? 1f : 0f;
            szeneHoch = naeher(szeneHoch, hz, dt, 90);
            if (szeneHoch != hz) weiter = true;
            // großer Kopf (erste Zeile, oberes Drittel): fast das ganze Motiv; kleiner Kopf: der wichtigste Streifen
            float kopfK = Ani.EASE.getInterpolation(Math.max(0f, Math.min(1f, seite.kopfAnim)));
            float hub = szeneGenre != null ? -Ani.mix(GenreVideo.schub(szeneGenre, false), GenreVideo.schub(szeneGenre, true), kopfK)
                    * Ani.EASE.getInterpolation(Math.max(0f, Math.min(1f, szeneHoch))) : 0f;
            hubGezeigt = hub;
            // Kategorie mit eigenem Video: steht man kurz darauf, läuft es unter der Bühne an und das ruhige Bild blendet aus
            boolean mitFilm = GenreVideo.kennt(szeneGenre) && bildNeu != null && ansicht == Ansicht.LISTE && blend >= 1f;
            film.zeigen(mitFilm ? szeneGenre : null);
            float filmSoll = mitFilm && film.laeuft(szeneGenre) ? 1f : 0f;
            filmA = naeher(filmA, filmSoll, dt, filmSoll > 0 ? 230 : 110);
            if (filmA != filmSoll) weiter = true;
            if (blend < 1f && filmAlt) {
                film.versatz(hubAlt * getHeight() / 1080f);          // das Video der vorherigen Kategorie bleibt darunter stehen
            } else {
                if (blend < 1f) bildMalen(c, bildAlt, farbeAlt, 1f, hubAlt);
                film.versatz(hub * getHeight() / 1080f);
            }
            Object[] seiteJetzt = ansicht == Ansicht.DETAIL && detailNeu && detailEintrag != null ? seiten.get(detailEintrag.optString("Id")) : null;
            boolean seiteDa = seiteJetzt != null && seiteJetzt[0] == bildNeu;
            if (seiteDa) {
                // das Bild kommt ganz langsam näher (15 Sekunden lang, dann steht es)
                float t = Math.min(1f, (SystemClock.uptimeMillis() - ueberblendStart) / 15000f);
                float nah = 1f + 0.035f * (1f - (1f - t) * (1f - t));
                if (t < 1f) weiter = true;
                c.save();
                c.scale(nah, nah, 1345, 340);
                bildMalen(c, bildNeu, farbeNeu, blend, 0);
                c.restore();
            } else if (filmA < 1f) bildMalen(c, bildNeu, farbeNeu, blend * (1f - filmA), hub);
            if (szeneGenre != null && bildNeu != null && !GenreVideo.kennt(szeneGenre) && GenreEffekt.kennt(szeneGenre) && ansicht != Ansicht.DETAIL) {
                GenreEffekt.malen(c, p, szeneGenre, jetztMs(), blend, hub,
                        wandSzene ? RASTER_OBEN_KLEIN + (SZENE_OBEN_GROSS - RASTER_OBEN_KLEIN) * kopfK + 6 : 640);
                effektAn = true;
            }

            boolean detail = ansicht == Ansicht.DETAIL;
            if (seite.raster && ansicht == Ansicht.LISTE) return rasterZeichnen(c, dt) | weiter;
            boolean suche = ansicht == Ansicht.SUCHE || (detail && detailZurueck == Ansicht.SUCHE && false);
            float zielDetail = detail ? 1f : 0f;
            detailAnim = naeher(detailAnim, zielDetail, dt, 50);
            if (detailAnim != zielDetail) weiter = true;
            // dunkle Verläufe unter der Schrift; im fertigen Bild der neuen Filmansicht stecken sie schon drin. Bei den Kategorien geht das
            // Bild links weiter und der Schriftzug leuchtet selbst: dort nur ein Hauch (Wunsch Lukas 23.12.2026, gleiche Werte in app.css)
            float hs = ansicht == Ansicht.LISTE && bildNeu != null && GenreVideo.titel(szeneGenre) != null ? 1f : 0f;
            hell = naeher(hell, hs, dt, 80);
            if (hell != hs) weiter = true;
            int dunkel = Math.round(255 * (seiteDa ? 1f - blend : 1f));
            if (dunkel > 0) {
                p.setAlpha(dunkel);
                p.setShader(new LinearGradient(0, 0, 1250, 0, new int[]{dunkel(0xF2, 0x80, hell), dunkel(0x99, 0x4D, hell), 0x00050608},
                        new float[]{0f, Ani.mix(0.55f, 0.5f, hell), 1f}, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, 1920, 1080, p);
                float ab = Ani.mix(420, 480, hell);
                p.setShader(new LinearGradient(0, 1080, 0, ab, new int[]{dunkel(0xFA, 0xEB, hell), dunkel(0xB3, 0x9E, hell), 0x00050608},
                        new float[]{0f, Ani.mix(0.45f, 0.5f, hell), 1f}, Shader.TileMode.CLAMP));
                c.drawRect(0, ab, 1920, 1080, p);
                p.setShader(null);
                p.setAlpha(255);
            }

            if (suche) return sucheZeichnen(c, dt) | weiter;

            JSONObject fokus = fokusEintrag();
            if (fokus != letzterFokus) {
                letzterFokus = fokus;
                fokusZoom = 1f;
            }
            fokusZoom = naeher(fokusZoom, 1.1f, dt, 42);
            if (fokusZoom != 1.1f) weiter = true;

            // Reihen (fahren im Detail nach unten weg)
            seite.anim = naeher(seite.anim, seite.akt, dt, 58);
            if (seite.anim != seite.akt) weiter = true;
            float wegY = detailAnim * 520;
            float reihenAlpha = seite.raster ? 0f : 1f - detailAnim;   // aus der Wand heraus gibt es keine Reihen
            if (reihenAlpha > 0.01f && seite.leer == null) {
                float basis = versatz(seite, seite.anim);
                for (int i = 0; i < seite.reihen.size(); i++) {
                    Reihe rh = seite.reihen.get(i);
                    float y = REIHE_Y + versatz(seite, i) - basis + wegY;
                    if (y < -PH - 100 || y > 1180) continue;
                    float a = reihenAlpha;
                    if (i < seite.akt) a *= Math.max(0f, Math.min(1f, (y - REIHE_Y + 250) / 250f));
                    float kachelA = 1f;
                    if (i > seite.akt) {
                        a *= 0.6f;
                        // Reihen darunter: nur die Überschrift, keine angeschnittenen Kacheln am unteren Rand
                        // (Wunsch Lukas 02.11.2026). Erst wenn fast die ganze Kachel Platz hat, blendet sie ein.
                        float hoch = rh.form == QUER ? QH : PH;
                        kachelA = Math.max(0f, Math.min(1f, ((1080f - y) / hoch - 0.55f) / 0.35f));
                    }
                    if (a <= 0.01f) continue;
                    weiter |= reiheZeichnen(c, rh, y, i == seite.akt, a, kachelA, dt);
                }
            }

            JSONObject e = heldEintrag();
            if (seite.leer != null && !detail) {
                gross.setTextSize(96);
                c.drawText(seite.leer, LINKS - 4, 420, gross);
                gross.setTextSize(130);
                klein.setAlpha(200);
                c.drawText(seite.titel, LINKS, 480, klein);
                klein.setAlpha(0xB3);
            } else if (e != null) {
                String t = typ(e);
                if ("BoxSet".equals(t) || "Gesehen".equals(t) || "Qualitaet".equals(t) || "Sammlungen".equals(t)) kategorieInfo(c, e);
                else if ("Folder".equals(t) || "PhotoAlbum".equals(t) || "CollectionFolder".equals(t)) ordnerInfo(c, e);
                else if ("Photo".equals(t) || "Video".equals(t)) fotoInfo(c, e);
                else if (detail && detailNeu) weiter |= filmSeite(c, e, seiteJetzt != null ? (Integer) seiteJetzt[1] : 0xFFE9E4DC, dt);
                else filmInfo(c, e, detail);
            }
            return weiter;
        }

        /** Fast-Schwarz mit einer Deckkraft zwischen a (k = 0) und b (k = 1). */
        private int dunkel(int a, int b, float k) {
            return Math.round(Ani.mix(a, b, k)) << 24 | 0x050608;
        }

        /** Senkrechter Versatz einer (auch gebrochenen) Reihennummer. */
        private float versatz(Seite s, float i) {
            float v = 0;
            int ganz = (int) Math.floor(i);
            for (int k = 0; k < Math.min(ganz, s.reihen.size()); k++) v += s.reihen.get(k).abstand();
            if (ganz < s.reihen.size() && i > ganz) v += (i - ganz) * s.reihen.get(ganz).abstand();
            return v;
        }

        private long jetztMs() {
            return SystemClock.uptimeMillis();
        }

        /** dy = senkrechter Versatz des Bildes (Genre-Szene in der Poster-Wand: nach oben), darunter wird es dunkel. */
        private void bildMalen(Canvas c, Bitmap b, int farbe, float alpha, float dy) {
            int al = Math.round(255 * alpha);
            if (b != null) {
                float sk = Math.max(1920f / b.getWidth(), 1080f / b.getHeight());
                m.setScale(sk, sk);
                m.postTranslate((1920 - b.getWidth() * sk) / 2f, (1080 - b.getHeight() * sk) / 2f + dy);
                p.setAlpha(al);
                c.drawBitmap(b, m, p);
                if (dy < -0.5f) {
                    p.setColor(0xFF050608);
                    p.setAlpha(al);
                    c.drawRect(0, 1080 + dy - 1, 1920, 1080, p);
                }
                p.setAlpha(255);
            } else if (farbe != 0) {
                int dunkel = mischen(farbe, 0xFF050608, 0.55f);
                p.setShader(new RadialGradient(1450, 300, 1300, new int[]{farbe, dunkel, 0xFF050608},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                p.setAlpha(al);
                c.drawRect(0, 0, 1920, 1080, p);
                p.setShader(null);
                p.setAlpha(255);
            }
        }

        private int mischen(int a, int b, float t) {
            int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
            int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
            return 0xFF000000 | (Math.round(ar + (br - ar) * t) << 16) | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
        }

        private boolean reiheZeichnen(Canvas c, Reihe rh, float y, boolean aktiv, float alpha, float kachelA, float dt) {
            boolean weiter = false;
            int al = Math.round(255 * alpha * kachelA);
            int w = rh.form == QUER ? QW : PW, hh = rh.form == QUER ? QH : PH;
            float schritt = w + ABSTAND;
            float soll = rh.fokus;
            Float ist = scrolls.get(rh);
            float sc = ist == null ? soll : naeher(ist, soll, dt, 55);
            scrolls.put(rh, sc);
            if (sc != soll) weiter = true;
            if ((rh.live > 0 || rh.merk > 0) && rh.form == POSTER) return liveReiheZeichnen(c, rh, y, aktiv, alpha * kachelA, sc) | weiter;
            if (!rh.titel.isEmpty()) {
                reiheText.setAlpha(Math.round((aktiv ? 230 : 170) * alpha));
                c.drawText(rh.titel, LINKS, y - 24, reiheText);
            }
            if (al <= 2) return weiter;
            if (!rh.geladen && rh.eintraege.isEmpty()) {
                for (int k = 0; k < 8; k++) {
                    r.set(LINKS + k * schritt, y, LINKS + k * schritt + w, y + hh);
                    p.setColor(0x14FFFFFF);
                    p.setAlpha(Math.round(0x14 * alpha * kachelA));
                    c.drawRoundRect(r, 18, 18, p);
                }
                return weiter;
            }
            int erster = Math.max(0, (int) Math.floor(sc) - 1);
            int letzter = Math.min(rh.eintraege.size() - 1, (int) Math.ceil(sc) + (int) (1900 / schritt) + 1);
            for (int k = erster; k <= letzter; k++) {
                if (aktiv && k == rh.fokus) continue;
                float px = LINKS + (k - sc) * schritt;
                float links = Math.max(0f, Math.min(1f, (px - LINKS + schritt * 0.5f) / (schritt * 0.5f)));
                int a2 = Math.round(al * (0.25f + 0.75f * links));
                karteZeichnen(c, rh.eintraege.get(k), rh.form, px, y, 1f, a2, false);
            }
            if (aktiv && rh.fokus >= erster && rh.fokus <= letzter) {
                karteZeichnen(c, rh.eintraege.get(rh.fokus), rh.form, LINKS + (rh.fokus - sc) * schritt, y,
                        fokusZoom, al, true);
            }
            return weiter;
        }

        // -------------------------------------------------- Bewerten

        private boolean bewertenZeichnen(Canvas c) {
            float a = Ani.AUS.getInterpolation(Math.max(0f, Math.min(1f, bewAnim)));
            p.setColor(0xFF000000);
            p.setAlpha(Math.round(150 * a));
            c.drawRect(0, 0, 1920, 1080, p);
            p.setAlpha(255);
            echtesGlas(c, bewKarte.rahmen(a), 52, a);
            boolean weiter = bewKarte.zeichnen(c, a);
            p.setAlpha(255);
            return weiter && bew;
        }

        // -------------------------------------------------- Weiterschauen mit Live-Kacheln vorne

        /** x-Position einer (auch gebrochenen) Stelle in einer Reihe mit Live-Kacheln vorne. */
        private float liveX(Reihe rh, float k) {
            int a = (int) Math.floor(k);
            float xa = livePunkt(rh, a), xb = livePunkt(rh, a + 1);
            return xa + (xb - xa) * (k - a);
        }

        private float livePunkt(Reihe rh, int k) {
            int n = rh.live, m0 = rh.eintraege.size() - rh.merk;
            float lw = LIVE_W + ABSTAND, sw = PW + ABSTAND;
            float x = k < n ? k * lw : n * lw + (n > 0 ? LIVE_LUECKE : 0) + (k - n) * sw;
            // vor der Merkliste dieselbe Lücke wie hinter den Live-Kacheln (wenn davor etwas steht)
            if (rh.merk > 0 && m0 > 0 && k >= m0) x += LIVE_LUECKE;
            return x;
        }

        private boolean liveReiheZeichnen(Canvas c, Reihe rh, float y, boolean aktiv, float alpha, float sc) {
            int al = Math.round(255 * alpha);
            float basis = liveX(rh, sc);
            // Überschriften, die mitwandern: „Läuft gerade“ über den Live-Kacheln, „Weiterschauen“ über den
            // angefangenen Filmen, „Merkliste“ über den gemerkten (seit 21.11.2026 in derselben Reihe)
            reiheText.setAlpha(Math.round((aktiv ? 230 : 170) * alpha));
            float tx = LINKS + livePunkt(rh, 0) - basis;
            int m0 = rh.eintraege.size() - rh.merk;
            if (rh.live > 0 && tx > -400) {
                p.setColor(0xFFE5484D);
                p.setAlpha(al);
                c.drawCircle(Math.max(tx, -300) + 8, y - 34, 8, p);
                c.drawText("Läuft gerade", tx + 26, y - 24, reiheText);
            }
            if (m0 > rh.live)
                c.drawText("Weiterschauen", LINKS + livePunkt(rh, rh.live) - basis, y - 24, reiheText);
            if (rh.merk > 0)
                c.drawText("Merkliste", LINKS + livePunkt(rh, m0) - basis, y - 24, reiheText);
            int erster = Math.max(0, (int) Math.floor(sc) - 1);
            int letzter = Math.min(rh.eintraege.size() - 1, (int) Math.ceil(sc) + 10);
            for (int k = erster; k <= letzter; k++) {
                if (aktiv && k == rh.fokus) continue;
                float px = LINKS + livePunkt(rh, k) - basis;
                if (px > 1920) break;
                float bw = k < rh.live ? LIVE_W : PW;
                float links = Math.max(0f, Math.min(1f, (px - LINKS + bw * 0.5f) / (bw * 0.5f)));
                int a2 = Math.round(al * (0.25f + 0.75f * links));
                if (k < rh.live) liveKarte(c, rh.eintraege.get(k), px, y, 1f, a2, false);
                else karteZeichnen(c, rh.eintraege.get(k), POSTER, px, y, 1f, a2, false);
            }
            if (aktiv && rh.fokus >= erster && rh.fokus <= letzter) {
                float px = LINKS + livePunkt(rh, rh.fokus) - basis;
                if (rh.fokus < rh.live) liveKarte(c, rh.eintraege.get(rh.fokus), px, y, fokusZoom, al, true);
                else karteZeichnen(c, rh.eintraege.get(rh.fokus), POSTER, px, y, fokusZoom, al, true);
            }
            p.setAlpha(255);
            return false;
        }

        /** Live-Kachel: Szenenbild, LIVE, wer wo, Titel, Fortschritt in der Farbe der Person, „noch … · fertig ca. …“. */
        private void liveKarte(Canvas c, JSONObject e, float x, float y, float zoom, int al, boolean fokus) {
            JSONObject li = e.optJSONObject("_live");
            if (li == null) return;
            float cx = x + LIVE_W / 2f, cy = y + PH / 2f, w = LIVE_W * zoom, hh = PH * zoom;
            r.set(cx - w / 2, cy - hh / 2, cx + w / 2, cy + hh / 2);
            float rad = 18 * zoom;
            if (fokus) {
                p.setColor(0xFF000000);
                p.setAlpha(al);
                p.setShadowLayer(Ani.schatten(50), 0, 22, Ani.farbe(0x000000, 0.6f * al / 255f));
                c.drawRoundRect(r, rad, rad, p);
                p.clearShadowLayer();
            }
            String wer = li.optString("wer");
            Integer pf = Familie.FARBEN.get(wer);
            int farbe = pf != null ? pf : GELB;
            // Bild: Szene des Films (bei Folgen der Serie), sonst das Poster
            String url = null;
            String tag = Jellyfin.hintergrundTag(e);
            if (tag != null) url = Jellyfin.szene(e.optString("Id"), tag, LIVE_W * 2);
            else {
                JSONArray pt = e.optJSONArray("ParentBackdropImageTags");
                String pid = e.optString("ParentBackdropItemId", null);
                if (pt != null && pt.length() > 0 && pid != null) url = Jellyfin.szene(pid, pt.optString(0), LIVE_W * 2);
                else url = kartenUrl(e, POSTER);
            }
            Bitmap b = url != null ? bilder.sofort(url) : null;
            if (b == null && url != null && !bilder.fehlgeschlagen(url)) bilder.laden(url, (u, bm) -> invalidate());
            c.save();
            Path clip = new Path();
            clip.addRoundRect(r, rad, rad, Path.Direction.CW);
            c.clipPath(clip);
            if (b != null) {
                float sk = Math.max(r.width() / b.getWidth(), r.height() / b.getHeight());
                m.setScale(sk, sk);
                m.postTranslate(r.left + (r.width() - b.getWidth() * sk) / 2f, r.top + (r.height() - b.getHeight() * sk) / 2f);
                p.setAlpha(al);
                c.drawBitmap(b, m, p);
            } else {
                p.setColor(0xFF1D2027);
                p.setAlpha(al);
                c.drawRect(r, p);
            }
            // dunkler Verlauf unten für die Schrift, leichter Farbschimmer der Person
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom, new int[]{0x26000000, 0x8C000000, 0xF2000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            p.setAlpha(al);
            c.drawRect(r, p);
            p.setShader(null);
            c.restore();
            // Rand in der Farbe der Person
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3f * zoom);
            p.setColor(farbe);
            p.setAlpha(Math.round((fokus ? 255 : 170) * al / 255f));
            c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
            float l = r.left + 22 * zoom, breite = r.width() - 44 * zoom;
            // LIVE
            knopf.setTextSize(20 * zoom);
            float lw = knopf.measureText("LIVE") + 44 * zoom;
            RectF pill = new RectF(l, r.top + 18 * zoom, l + lw, r.top + 52 * zoom);
            p.setColor(0xFFE5484D);
            p.setAlpha(al);
            c.drawRoundRect(pill, 17 * zoom, 17 * zoom, p);
            p.setColor(0xFFFFFFFF);
            p.setAlpha(al);
            c.drawCircle(pill.left + 16 * zoom, pill.centerY(), 5 * zoom, p);
            knopf.setAlpha(al);
            c.drawText("LIVE", pill.left + 28 * zoom, pill.centerY() + 7 * zoom, knopf);
            knopf.setTextSize(30);
            knopf.setAlpha(255);
            // wer und wo
            karte.setTextSize(22 * zoom);
            karte.setColor(farbe);
            karte.setAlpha(al);
            c.drawText(kuerzen(liveWo(wer), karte, breite), l, r.bottom - 124 * zoom, karte);
            karte.setColor(0xFFFFFFFF);
            // Titel
            String titel = e.optString("Name");
            if ("Episode".equals(typ(e)))
                titel = e.optString("SeriesName") + "  ·  S" + e.optInt("ParentIndexNumber", 0) + " E" + e.optInt("IndexNumber", 0);
            karte.setTextSize(31 * zoom);
            karte.setAlpha(al);
            c.drawText(kuerzen(titel, karte, breite), l, r.bottom - 84 * zoom, karte);
            // Stand: läuft weiter, solange gespielt wird
            double dauer = li.optDouble("dauer", 0), pos = li.optDouble("pos", 0);
            boolean pause = !"playing".equals(li.optString("status"));
            if (!pause)
                pos += Math.max(0, li.optDouble("jetzt", 0) - li.optDouble("ts", 0)) + (SystemClock.uptimeMillis() - li.optLong("empfangen", SystemClock.uptimeMillis())) / 1000.0;
            if (dauer > 0) pos = Math.min(pos, dauer);
            float anteil = dauer > 0 ? (float) (pos / dauer) : 0f;
            RectF bahn = new RectF(l, r.bottom - 62 * zoom, l + breite, r.bottom - 55 * zoom);
            p.setColor(0x4DFFFFFF);
            p.setAlpha(Math.round(0x4D * al / 255f));
            c.drawRoundRect(bahn, 4 * zoom, 4 * zoom, p);
            bahn.right = l + breite * anteil;
            p.setColor(farbe);
            p.setAlpha(al);
            c.drawRoundRect(bahn, 4 * zoom, 4 * zoom, p);
            long rest = Math.max(0, Math.round((dauer - pos) / 60.0));
            String restText = rest >= 60 ? (rest / 60) + " Std. " + (rest % 60) + " Min." : rest + " Min.";
            String zeile;
            if (dauer <= 0) zeile = pause ? "pausiert" : "läuft";
            else if (pause) zeile = "pausiert  ·  noch " + restText;
            else {
                java.util.Calendar cal = java.util.Calendar.getInstance();
                cal.add(java.util.Calendar.SECOND, (int) Math.round(dauer - pos));
                zeile = "noch " + restText + "  ·  fertig ca. " + String.format(Locale.GERMAN, "%d:%02d", cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE));
            }
            klein.setTextSize(22 * zoom);
            klein.setAlpha(Math.round(0xE6 * al / 255f));
            c.drawText(kuerzen(zeile, klein, breite), l, r.bottom - 22 * zoom, klein);
            klein.setTextSize(26);
            klein.setAlpha(0xB3);
            karte.setTextSize(26);
            karte.setAlpha(255);
            p.setAlpha(255);
        }

        // -------------------------------------------------- Foto-Wand (wie in Plex)

        private boolean rasterZeichnen(Canvas c, float dt) {
            boolean weiter = false;
            Seite s = seite;
            final boolean szene = wandMitSzene(s);
            if (szene) {
                // Kategorie mit gezeichneter Szene: oben bleibt das Motiv gut sichtbar (in der ersten Zeile das obere Drittel),
                // links hinter dem Namen und ab den Postern wird es ruhig
                float kv = Ani.EASE.getInterpolation(Math.max(0f, Math.min(1f, s.kopfAnim)));
                float kante = RASTER_OBEN_KLEIN + (SZENE_OBEN_GROSS - RASTER_OBEN_KLEIN) * kv + 14;
                // weiter unten liegt die Zeile mit Name, Jahr und Auflösung über dem Motiv (bei Horror über dem Mond): dort dunkler
                boolean neu = GenreVideo.titel(s.titel) != null;       // neuer Hintergrund mit Schriftzug: heller (wie in der Vorschau)
                p.setShader(new LinearGradient(0, 0, 0, kante, new int[]{dunkel(0xA6, neu ? 0x1A : 0x26, kv),
                        dunkel(0xB8, neu ? 0x26 : 0x33, kv), 0xD9050608}, new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, 1920, kante, p);
                // darunter 85 % dunkel und bis zur Unterkante des (nach oben gerutschten) Bildes ganz dunkel, sonst sieht man dort einen Absatz
                float ende = Math.max(kante + 40, 1078 + hubGezeigt);
                p.setShader(new LinearGradient(0, kante, 0, ende, 0xD9050608, 0xFF050608, Shader.TileMode.CLAMP));
                c.drawRect(0, kante, 1920, 1080, p);
                p.setShader(null);
                p.setShader(new LinearGradient(0, 0, 1000, 0, neu ? dunkel(0xA6, 0x73, kv) : 0xA6050608, 0x00050608, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, 1000, kante, p);
                p.setShader(null);
            } else {
                // ruhiger, stark abgedunkelter Hintergrund, damit die Bilder leuchten
                p.setColor(0xC7050608);
                c.drawRect(0, 0, 1920, 1080, p);
                p.setShader(new LinearGradient(0, 0, 0, 360, 0x73000000, 0x00000000, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, 1920, 360, p);
                p.setShader(null);
            }

            JSONObject fokus = fokusEintrag();
            if (fokus != letzterFokus) {
                letzterFokus = fokus;
                fokusZoom = 1f;
            }
            fokusZoom = naeher(fokusZoom, 1.1f, dt, 42);
            if (fokusZoom != 1.1f) weiter = true;

            // grosser Kopf nur in der ersten Zeile, sonst rutscht er als kleine Zeile nach oben
            float kz = s.akt == 0 ? 1f : 0f;
            s.kopfAnim = naeher(s.kopfAnim, kz, dt, 52);
            if (s.kopfAnim != kz) weiter = true;
            s.anim = naeher(s.anim, s.akt, dt, 52);
            if (s.anim != s.akt) weiter = true;
            float k = Ani.EASE.getInterpolation(Math.max(0f, Math.min(1f, s.kopfAnim)));
            float obenGross = szene ? SZENE_OBEN_GROSS : s.poster ? POSTER_OBEN_GROSS : RASTER_OBEN_GROSS;
            float oben = RASTER_OBEN_KLEIN + (obenGross - RASTER_OBEN_KLEIN) * k;

            // Kopf: Name, darunter Zeitraum und Anzahl (nur gross), rechts das Foto im Fokus
            String name = s.poster ? s.titel : s.kopf != null ? ordnerName(s.kopf) : s.titel;
            float titelY = 80 + ((szene ? 206 : s.poster ? 108 : 190) - 80) * k;
            float gr = 44 + (szene ? 46 : s.poster ? 24 : 40) * k;
            if (!szene || !schriftzug(c, name, LINKS - 3, titelY, gr, 1f)) {
                gross.setTextSize(gr);
                gross.setShadowLayer(Ani.schatten(24), 0, 3, 0x80000000);
                c.drawText(kuerzen(name, gross, s.poster ? 880 : 1180 + 520 * k), LINKS - 3, titelY, gross);
                gross.clearShadowLayer();
                gross.setTextSize(130);
            }
            if (s.kopfInfo != null && !s.kopfInfo.isEmpty() && k > 0.02f) {
                meta.setAlpha(Math.round(0xE6 * k));
                c.drawText(s.kopfInfo, LINKS, titelY + (szene ? 60 : s.poster ? 48 : 62) * k, meta);
                meta.setAlpha(0xE6);
            }
            if (s.poster) {
                // rechts: was gerade ausgewählt ist (die Poster haben keine Schrift)
                if (fokus != null) {
                    String txt;
                    if ("BoxSet".equals(typ(fokus))) {
                        int fn = fokus.optInt("ChildCount", 0);
                        txt = reihenName(fokus) + (fn > 0 ? "   ·   " + (fn == 1 ? "1 Film" : fn + " Filme") : "");
                    } else {
                        int jahr = fokus.optInt("ProductionYear", 0);
                        String au = aufloesung(fokus);                    // Wunsch Lukas 23.12.2026: Auflösung bei jedem Film
                        txt = fokus.optString("Name") + (jahr > 0 ? "   ·   " + jahr : "") + (au != null ? "   ·   " + au : "");
                    }
                    meta.setTextAlign(Paint.Align.RIGHT);
                    if (szene) meta.setShadowLayer(Ani.schatten(14), 0, 2, 0xE6000000);   // liegt über dem Bild
                    // mit Szene steht der Name des ausgewählten Films unten im Kopf (direkt über den Postern), das Motiv bleibt frei
                    c.drawText(kuerzen(txt, meta, 800), 1810, szene ? 80 + (oben - 30 - 80) * k : 80 + 28 * k, meta);
                    meta.clearShadowLayer();
                    meta.setTextAlign(Paint.Align.LEFT);
                }
            } else if (fokus != null && !fokus.optBoolean("IsFolder", false)) {
                int nr = 0, gesamt = 0;
                for (int i = 0; i < s.reihen.size(); i++) {
                    Reihe rr = s.reihen.get(i);
                    for (int j = 0; j < rr.eintraege.size(); j++) {
                        if (rr.eintraege.get(j).optBoolean("IsFolder", false)) continue;
                        gesamt++;
                        if (i < s.akt || (i == s.akt && j <= rr.fokus)) nr++;
                    }
                }
                String d = datum(fokus);
                String txt = (d != null ? d + "      " : "") + nr + " / " + gesamt;
                meta.setTextAlign(Paint.Align.RIGHT);
                c.drawText(txt, 1810, 80 + (252 - 80) * k, meta);
                meta.setTextAlign(Paint.Align.LEFT);
            }

            if (s.reihen.isEmpty()) {
                if (s.leer != null) {
                    c.drawText(s.leer, LINKS, oben + 60, meta);
                } else {
                    // lädt noch: Platzhalter-Wand
                    int ps = s.quer ? QUER_SPALTEN : s.poster ? POSTER_SPALTEN : FOTO_SPALTEN, pw = s.quer ? QUER_W : s.poster ? POSTER_W : FOTO_W;
                    int ph = s.quer ? QUER_H : s.poster ? POSTER_H : FOTO_H, pl = s.quer ? QUER_LUECKE : s.poster ? POSTER_LUECKE : FOTO_LUECKE;
                    for (int i = 0; i < (s.poster ? 3 : 4); i++)
                        for (int j = 0; j < ps; j++) {
                            float x = LINKS + j * (pw + pl), y = oben + i * (ph + pl);
                            r.set(x, y, x + pw, y + ph);
                            p.setColor(0x14FFFFFF);
                            c.drawRoundRect(r, 12, 12, p);
                        }
                }
                return weiter;
            }

            float step = s.kh + s.luecke;
            float gesamtH = s.reihen.size() * step - s.luecke;
            float maxScroll = Math.max(0f, gesamtH - (1080 - RASTER_OBEN_KLEIN - 40));
            // die Zeile im Fokus steht als zweite Zeile, so sieht man immer, was darüber war
            float scroll = Math.min(maxScroll, Math.max(0f, s.anim - 1f) * step);
            float zoom = 1f + (fokusZoom - 1f) * 0.7f;

            c.save();
            c.clipRect(0, oben - 28, 1920, 1080);
            float fx = -1, fy = -1;
            JSONObject fe = null;
            for (int i = 0; i < s.reihen.size(); i++) {
                float y = oben + i * step - scroll;
                if (y > 1080 || y + s.kh < oben - 28) continue;
                float a = y < oben ? Math.max(0f, 1f - (oben - y) / (s.kh * 0.8f)) : 1f;
                if (a <= 0.01f) continue;
                Reihe rh = s.reihen.get(i);
                for (int j = 0; j < rh.eintraege.size(); j++) {
                    float x = LINKS + j * (s.kw + s.luecke);
                    if (i == s.akt && j == rh.fokus) {
                        fx = x;
                        fy = y;
                        fe = rh.eintraege.get(j);
                        continue;
                    }
                    if (s.quer) querKachel(c, rh.eintraege.get(j), x, y, 1f, Math.round(255 * a), false);
                    else if (s.poster) posterKachel(c, rh.eintraege.get(j), x, y, 1f, Math.round(235 * a), false);
                    else rasterKachel(c, rh.eintraege.get(j), x, y, s.kw, s.kh, 1f, Math.round(235 * a), false);
                }
            }
            if (fe != null && s.quer) querKachel(c, fe, fx, fy, 1f + (fokusZoom - 1f) * 1.25f, 255, true);
            else if (fe != null && s.poster) posterKachel(c, fe, fx, fy, fokusZoom, 255, true);
            else if (fe != null) rasterKachel(c, fe, fx, fy, s.kw, s.kh, zoom, 255, true);
            c.restore();
            return weiter;
        }

        /** Poster-Wand: dieselbe Karte wie in den Reihen (Poster, Haken, Sonderkacheln), nur etwas kleiner. */
        private void posterKachel(Canvas c, JSONObject e, float x, float y, float zoom, int al, boolean fokus) {
            float f = POSTER_W / (float) PW;
            c.save();
            c.translate(x, y);
            c.scale(f, f);
            karteZeichnen(c, e, POSTER, 0, 0, zoom, al, fokus);
            if (fokus) {
                // weißer Rahmen: bei so vielen Postern sieht man sofort, wo man gerade ist.
                // Um einen gesehenen Film liegt er außen um den grünen Rahmen, damit man beides sieht.
                float w = PW * zoom, hh = PH * zoom;
                float ein = gesehenRahmen(e) ? -3.5f : 2.5f;
                r.set(PW / 2f - w / 2 + ein, PH / 2f - hh / 2 + ein, PW / 2f + w / 2 - ein, PH / 2f + hh / 2 - ein);
                if (istFilmreihe(e)) r.top += 16 * zoom;   // Sammlung: Rahmen um die Karte, nicht um den Stapel
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(5f);
                p.setColor(0xF2FFFFFF);
                c.drawRoundRect(r, 18 * zoom - ein, 18 * zoom - ein, p);
                p.setStyle(Paint.Style.FILL);
            }
            c.restore();
        }

        /**
         * Querformat-Kachel im Netflix-Stil (Test bei Horror, 23.12.2026): fertiges Bild vom Pi (kino_katalog.py kacheln) –
         * Szene aus dem Film, unten weich abgedunkelt, das Logo immer an derselben Stelle. Fehlt es noch (ganz neuer Film),
         * wird sie hier aus Hintergrundbild und Titel zusammengesetzt.
         */
        private void querKachel(Canvas c, JSONObject e, float x, float y, float zoom, int al, boolean fokus) {
            float cx = x + QUER_W / 2f, cy = y + QUER_H / 2f, w = QUER_W * zoom, hh = QUER_H * zoom;
            // am Rand nicht aus dem Bild wachsen
            if (cx - w / 2 < 40) cx = 40 + w / 2;
            r.set(cx - w / 2, cy - hh / 2, cx + w / 2, cy + hh / 2);
            float rad = 12 * zoom;
            if (fokus) {
                p.setColor(0xFF000000);
                p.setShadowLayer(Ani.schatten(46), 0, 18, 0xB3000000);
                c.drawRoundRect(r, rad, rad, p);
                p.clearShadowLayer();
            }
            boolean reihe = "BoxSet".equals(typ(e));
            if (reihe) {
                // Filmreihe: dahinter schauen zwei weitere Karten heraus (wie bisher bei den Postern)
                p.setColor(0xFFFFFFFF);
                p.setAlpha(Math.round(0x2E * al / 255f));
                c.drawRoundRect(new RectF(r.left + 26 * zoom, r.top - 11 * zoom, r.right - 26 * zoom, r.top + 30 * zoom), 9 * zoom, 9 * zoom, p);
                p.setAlpha(Math.round(0x59 * al / 255f));
                c.drawRoundRect(new RectF(r.left + 13 * zoom, r.top - 5.5f * zoom, r.right - 13 * zoom, r.top + 30 * zoom), 10 * zoom, 10 * zoom, p);
                p.setAlpha(255);
            }
            String url = querUrl(e);
            boolean fertig = url != null && url.startsWith(Familie.BASIS);
            Bitmap b = url != null ? bilder.sofort(url) : null;
            if (b == null && url != null && !bilder.fehlgeschlagen(url)) bilder.laden(url, (u, bm) -> invalidate());
            if (b != null) {
                BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                float sk = Math.max(r.width() / b.getWidth(), r.height() / b.getHeight());
                m.setScale(sk, sk);
                m.postTranslate(r.left + (r.width() - b.getWidth() * sk) / 2f, r.top + (r.height() - b.getHeight() * sk) / 2f);
                sh.setLocalMatrix(m);
                p.setShader(sh);
                p.setAlpha(al);
                c.drawRoundRect(r, rad, rad, p);
                p.setShader(null);
            } else {
                p.setColor(0xFF191A20);
                p.setAlpha(al);
                c.drawRoundRect(r, rad, rad, p);
            }
            if (!fertig || (b == null && bilder.fehlgeschlagen(url))) {
                p.setShader(new LinearGradient(0, r.top + hh * 0.35f, 0, r.bottom, 0x00040407, 0xF0040407, Shader.TileMode.CLAMP));
                p.setAlpha(al);
                c.drawRoundRect(r, rad, rad, p);
                p.setShader(null);
                karte.setTextSize(24 * zoom);
                karte.setAlpha(al);
                karte.setTextAlign(Paint.Align.CENTER);
                c.drawText(kuerzen(reihe ? reihenName(e) : e.optString("Name"), karte, w - 40 * zoom), r.centerX(), r.top + hh * 0.81f, karte);
                karte.setTextAlign(Paint.Align.LEFT);
                karte.setTextSize(26);
                karte.setAlpha(255);
            }
            int teile = reihe ? e.optInt("ChildCount", 0) : 0;
            if (teile > 0) {
                String tz = teile == 1 ? "1 Film" : teile + " Filme";
                sSchild.setTextSize(15.5f * zoom);
                float tw = sSchild.measureText(tz) + 18 * zoom;
                RectF sr = new RectF(r.left + 10 * zoom, r.top + 10 * zoom, r.left + 10 * zoom + tw, r.top + 35 * zoom);
                p.setColor(0xFF0A0B0F);
                p.setAlpha(Math.round(0xB8 * al / 255f));
                c.drawRoundRect(sr, 7 * zoom, 7 * zoom, p);
                p.setAlpha(255);
                sSchild.setAlpha(al);
                c.drawText(tz, sr.left + 9 * zoom, grund(sSchild, sr.centerY()), sSchild);
                sSchild.setAlpha(255);
                sSchild.setTextSize(23);
            }
            float f = reihe ? 0f : Jellyfin.fortschritt(e);   // bei einer Filmreihe kein Balken (wie bei den Postern)
            if (f > 0.01f && f < 0.97f && !Jellyfin.gesehen(e)) {
                RectF bar = new RectF(r.left + 14 * zoom, r.bottom - 12 * zoom, r.right - 14 * zoom, r.bottom - 7 * zoom);
                p.setColor(0x80FFFFFF);
                p.setAlpha(Math.round(0x80 * al / 255f));
                c.drawRoundRect(bar, 3 * zoom, 3 * zoom, p);
                bar.right = bar.left + (bar.right - bar.left) * f;
                p.setColor(GELB);
                p.setAlpha(al);
                c.drawRoundRect(bar, 3 * zoom, 3 * zoom, p);
            }
            boolean gs = gesehenRahmen(e);
            if (gs || fokus) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(4.5f);
                if (gs) {
                    p.setColor(GRUEN);
                    p.setAlpha(al);
                    c.drawRoundRect(new RectF(r.left + 2, r.top + 2, r.right - 2, r.bottom - 2), rad - 2, rad - 2, p);
                }
                if (fokus) {
                    float aus = gs ? 3 : -2;
                    p.setColor(0xF2FFFFFF);
                    c.drawRoundRect(new RectF(r.left - aus, r.top - aus, r.right + aus, r.bottom + aus), rad + aus, rad + aus, p);
                }
                p.setStyle(Paint.Style.FILL);
            }
            p.setAlpha(255);
        }

        private void rasterKachel(Canvas c, JSONObject e, float x, float y, int w0, int h0, float zoom, int al, boolean fokus) {
            float cx = x + w0 / 2f, cy = y + h0 / 2f, w = w0 * zoom, hh = h0 * zoom;
            r.set(cx - w / 2, cy - hh / 2, cx + w / 2, cy + hh / 2);
            float rad = 12 * zoom;
            if (fokus) {
                p.setColor(0xFF000000);
                p.setShadowLayer(Ani.schatten(40), 0, 18, 0x99000000);
                c.drawRoundRect(r, rad, rad, p);
                p.clearShadowLayer();
            }
            String url = rasterUrl(e);
            Bitmap b = url != null ? bilder.sofort(url) : null;
            if (b == null && url != null && !bilder.fehlgeschlagen(url)) bilder.laden(url, (u, bm) -> invalidate());
            boolean ordner = e.optBoolean("IsFolder", false);
            if (b != null) {
                BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                float sk = Math.max(r.width() / b.getWidth(), r.height() / b.getHeight());
                m.setScale(sk, sk);
                m.postTranslate(r.left + (r.width() - b.getWidth() * sk) / 2f, r.top + (r.height() - b.getHeight() * sk) / 2f);
                sh.setLocalMatrix(m);
                p.setShader(sh);
                p.setAlpha(al);
                c.drawRoundRect(r, rad, rad, p);
                p.setShader(null);
            } else {
                p.setColor(ordner ? 0x2EFFFFFF : 0x1AFFFFFF);
                p.setAlpha(Math.round((ordner ? 0x2E : 0x1A) * al / 255f));
                c.drawRoundRect(r, rad, rad, p);
            }
            if (ordner) {
                // Name unten im Bild auf dunklem Verlauf, bis zu zwei Zeilen
                c.save();
                Path clip = new Path();
                clip.addRoundRect(r, rad, rad, Path.Direction.CW);
                c.clipPath(clip);
                p.setShader(new LinearGradient(0, r.bottom - hh * 0.72f, 0, r.bottom, 0x00000000, 0xE6000000, Shader.TileMode.CLAMP));
                p.setAlpha(al);
                c.drawRect(r.left, r.bottom - hh * 0.72f, r.right, r.bottom, p);
                p.setShader(null);
                c.restore();
                karte.setTextSize(23 * zoom);
                karte.setAlpha(al);
                StaticLayout sl = umbruch(ordnerName(e), karte, (int) (w - 28 * zoom), 2);
                c.save();
                c.translate(r.left + 14 * zoom, r.bottom - 12 * zoom - sl.getHeight());
                sl.draw(c);
                c.restore();
                karte.setTextSize(26);
                karte.setAlpha(255);
            }
            if ("Video".equals(typ(e))) {
                float px = r.right - 26 * zoom, py = r.top + 26 * zoom;
                p.setColor(0xB3000000);
                p.setAlpha(Math.round(0xB3 * al / 255f));
                c.drawCircle(px, py, 16 * zoom, p);
                Path d = new Path();
                d.moveTo(px - 5 * zoom, py - 7 * zoom);
                d.lineTo(px + 7 * zoom, py);
                d.lineTo(px - 5 * zoom, py + 7 * zoom);
                d.close();
                p.setColor(0xFFFFFFFF);
                p.setAlpha(al);
                c.drawPath(d, p);
            }
            if (fokus) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(4f);
                p.setColor(0xF2FFFFFF);
                c.drawRoundRect(r, rad, rad, p);
                p.setStyle(Paint.Style.FILL);
            }
            p.setAlpha(255);
        }

        /** Bekommt die Karte den grünen „schon gesehen“-Rahmen? Nicht auf der Seite „Gesehen“ – dort ist ohnehin alles gesehen. */
        private boolean gesehenRahmen(JSONObject e) {
            if (e == null || "Gesehen".equals(seite.titel)) return false;
            String t = typ(e);
            if ("BoxSet".equals(t) || "Gesehen".equals(t) || "Qualitaet".equals(t) || "Sammlungen".equals(t)) return false;
            return "Movie".equals(t) ? Gesehen.hat(e) : Jellyfin.gesehen(e);
        }

        private void karteZeichnen(Canvas c, JSONObject e, int form, float x, float y, float zoom, int al, boolean fokus) {
            int w0 = form == QUER ? QW : PW, h0 = form == QUER ? QH : PH;
            if (x > 1920 || x + w0 < -40) return;
            float cx = x + w0 / 2f, cy = y + h0 / 2f;
            float w = w0 * zoom, hh = h0 * zoom;
            r.set(cx - w / 2, cy - hh / 2, cx + w / 2, cy + hh / 2);
            float rad = 18 * zoom;
            if (fokus) {
                p.setColor(0xFF000000);
                p.setAlpha(al);
                p.setShadowLayer(Ani.schatten(50), 0, 22, Ani.farbe(0x000000, 0.6f * al / 255f));
                // Sammlung: Schatten nur unter der eigentlichen Karte, nicht unter dem Stapel oben
                if (form == POSTER && istFilmreihe(e)) c.drawRoundRect(r.left, r.top + 16 * zoom, r.right, r.bottom, rad, rad, p);
                else c.drawRoundRect(r, rad, rad, p);
                p.clearShadowLayer();
            }
            String t = typ(e);
            if ("Gesehen".equals(t)) {
                gesehenKarte(c, e, rad, al);
                p.setAlpha(255);
                return;
            }
            if ("Qualitaet".equals(t)) {
                qualitaetKarte(c, e, rad, al);
                p.setAlpha(255);
                return;
            }
            if ("Sammlungen".equals(t)) {
                sammlungenKarte(c, e, rad, al);
                p.setAlpha(255);
                return;
            }
            if (form == POSTER && istFilmreihe(e)) {
                String u0 = kartenUrl(e, form);
                Bitmap b0 = u0 != null ? bilder.sofort(u0) : null;
                if (b0 == null && u0 != null && !bilder.fehlgeschlagen(u0)) bilder.laden(u0, (u, bm) -> invalidate());
                c.save();
                c.translate(cx, cy);
                c.scale(zoom, zoom);
                c.translate(-w0 / 2f, -h0 / 2f);
                reiheKarte(c, e, b0, al);
                c.restore();
                p.setAlpha(255);
                return;
            }
            String url = kartenUrl(e, form);
            Bitmap b = url != null ? bilder.sofort(url) : null;
            if (b == null && url != null && !bilder.fehlgeschlagen(url)) bilder.laden(url, (u, bm) -> invalidate());
            boolean ordner = "Folder".equals(t) || "PhotoAlbum".equals(t) || "CollectionFolder".equals(t);
            boolean querBild = b != null && form == POSTER && b.getWidth() > b.getHeight() * 1.05f
                    && ("Movie".equals(t) || "Series".equals(t));
            if (querBild) {
                // Film ohne echtes Poster (Jellyfin hat nur ein Standbild im Querformat, z. B. „AUFTRAG“): nicht mittig
                // abgeschnitten, sondern das ganze Bild oben und der Name darunter (Meldung Lukas 21.11.2026)
                p.setColor(0xFF15171C);
                p.setAlpha(al);
                c.drawRoundRect(r, rad, rad, p);
                c.save();
                Path clip = new Path();
                clip.addRoundRect(r, rad, rad, Path.Direction.CW);
                c.clipPath(clip);
                float sk = r.width() / b.getWidth();
                m.setScale(sk, sk);
                m.postTranslate(r.left, r.top + r.height() * 0.14f);
                p.setAlpha(al);
                c.drawBitmap(b, m, p);
                c.restore();
                klein.setAlpha(al);
                StaticLayout sl = umbruch(e.optString("Name"), klein, (int) (r.width() - 32), 3);
                c.save();
                c.translate(r.left + 16, r.bottom - sl.getHeight() - 22 * zoom);
                sl.draw(c);
                c.restore();
                klein.setAlpha(0xB3);
            } else if (b != null) {
                BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                float sk = Math.max(r.width() / b.getWidth(), r.height() / b.getHeight());
                m.setScale(sk, sk);
                m.postTranslate(r.left + (r.width() - b.getWidth() * sk) / 2f, r.top + (r.height() - b.getHeight() * sk) / 2f);
                sh.setLocalMatrix(m);
                p.setShader(sh);
                p.setAlpha(al);
                c.drawRoundRect(r, rad, rad, p);
                p.setShader(null);
            } else {
                p.setColor(ordner ? 0x33FFFFFF : 0x26FFFFFF);
                p.setAlpha(Math.round((ordner ? 0x33 : 0x26) * al / 255f));
                c.drawRoundRect(r, rad, rad, p);
                if (!ordner && !"Photo".equals(t) && !"Video".equals(t)) {
                    klein.setAlpha(al);
                    StaticLayout sl = umbruch(e.optString("Name"), klein, (int) (r.width() - 32), 4);
                    c.save();
                    c.translate(r.left + 16, r.top + 20);
                    sl.draw(c);
                    c.restore();
                    klein.setAlpha(0xB3);
                }
            }
            // Beschriftung im Bild: Ordner (Name) und Folgen (Nummer und Titel), unten auf dunklem Verlauf
            String unten = null;
            if (ordner) unten = e.optString("Name");
            else if ("Episode".equals(t)) {
                int n = e.optInt("IndexNumber", 0);
                unten = (n > 0 ? n + ". " : "") + e.optString("Name");
            } else if (istFilmreihe(e)) unten = reihenName(e);   // Filmreihe: Name im Bild, damit man sie von einem Film unterscheidet
            if (unten != null) {
                c.save();
                Path clip = new Path();
                clip.addRoundRect(r, rad, rad, Path.Direction.CW);
                c.clipPath(clip);
                p.setShader(new LinearGradient(0, r.bottom - 110 * zoom, 0, r.bottom, 0x00000000, 0xD9000000, Shader.TileMode.CLAMP));
                p.setAlpha(al);
                c.drawRect(r.left, r.bottom - 110 * zoom, r.right, r.bottom, p);
                p.setShader(null);
                c.restore();
                karte.setTextSize(26 * zoom);
                karte.setAlpha(al);
                c.drawText(kuerzen(unten, karte, r.width() - 40 * zoom), r.left + 20 * zoom, r.bottom - 22 * zoom, karte);
            }
            // Video-Symbol bei Heimvideos
            if ("Video".equals(t)) {
                float px = r.right - 34 * zoom, py = r.top + 34 * zoom;
                p.setColor(0xB3000000);
                p.setAlpha(Math.round(0xB3 * al / 255f));
                c.drawCircle(px, py, 20 * zoom, p);
                Path d = new Path();
                d.moveTo(px - 6 * zoom, py - 9 * zoom);
                d.lineTo(px + 9 * zoom, py);
                d.lineTo(px - 6 * zoom, py + 9 * zoom);
                d.close();
                p.setColor(0xFFFFFFFF);
                p.setAlpha(al);
                c.drawPath(d, p);
            }
            // Fortschritt angefangener Filme/Folgen – nicht bei Kategorien, Serien oder Ordnern (Wunsch Lukas 02.11.2026)
            float f = e.optBoolean("IsFolder", false) ? 0f : Jellyfin.fortschritt(e);
            if (f > 0.01f && f < 0.97f && !Jellyfin.gesehen(e)) {
                float l = r.left + 14 * zoom, rr = r.right - 14 * zoom, by = r.bottom - 16 * zoom;
                RectF bar = new RectF(l, by - 6 * zoom, rr, by);
                p.setColor(0x99000000);
                p.setAlpha(Math.round(0x99 * al / 255f));
                c.drawRoundRect(bar, 3 * zoom, 3 * zoom, p);
                bar.right = l + (rr - l) * f;
                p.setColor(GELB);
                p.setAlpha(al);
                c.drawRoundRect(bar, 3 * zoom, 3 * zoom, p);
            }
            if (!ordner && gesehenRahmen(e)) {
                // Schon gesehen: grüner Rahmen ums ganze Poster statt des kleinen Hakens oben rechts (Wunsch Lukas 16.11.2026) –
                // sieht man auf einen Blick, auch ohne dass das Poster ausgewählt ist
                float ein = 2.5f * zoom;
                RectF gr = new RectF(r.left + ein, r.top + ein, r.right - ein, r.bottom - ein);
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(5f * zoom);
                p.setColor(GRUEN);
                p.setAlpha(al);
                c.drawRoundRect(gr, rad - ein, rad - ein, p);
                p.setStyle(Paint.Style.FILL);
            }
            p.setAlpha(255);
        }

        // -------------------------------------------------- Sammlungs-Kachel (Filmreihe), seit 21.11.2026

        private final java.util.WeakHashMap<Bitmap, Bitmap> bandWeich = new java.util.WeakHashMap<>();
        private final Map<String, StaticLayout> reiheLayouts = new HashMap<>();

        /**
         * Filmreihe als eigene Kachel (Wunsch Lukas 21.11.2026 abends): ein echtes, schlichtes Szenenbild aus der Reihe
         * ohne Schrift (kino_pflege legt es an der Sammlung in Jellyfin ab), oben zwei Kanten von Karten dahinter
         * (Stapel = Sammlung), oben links ein gläsernes Schildchen „Sammlung · 6 Filme“, unten der Name weiß und ganz –
         * mehrzeilig, notfalls kleiner, nie abgeschnitten. Querbilder werden auf „fokus“ (0 links … 1 rechts) zugeschnitten.
         * Gezeichnet in Kachel-Koordinaten (PW x PH), der Zoom kommt von außen.
         */
        private void reiheKarte(Canvas c, JSONObject e, Bitmap b, int al) {
            float rad = 18, st = 16;
            RectF k = new RectF(24, 0, PW - 24, 40);
            p.setShader(null);
            p.setColor(0xFF2E323B);
            p.setAlpha(Math.round(al * 0.75f));
            c.drawRoundRect(k, 14, 14, p);
            k.set(12, 8, PW - 12, 48);
            p.setColor(0xFF4C515E);
            p.setAlpha(Math.round(al * 0.95f));
            c.drawRoundRect(k, 16, 16, p);
            RectF h = new RectF(0, st, PW, PH);
            c.save();
            Path clip = new Path();
            clip.addRoundRect(h, rad, rad, Path.Direction.CW);
            c.clipPath(clip);
            p.setColor(0xFF22252C);
            p.setAlpha(al);
            c.drawRect(h, p);
            JSONObject ri = reiheInfo(e);
            Matrix bm = null;
            if (b != null) {
                bm = new Matrix();
                float sk = Math.max(h.width() / b.getWidth(), h.height() / b.getHeight());
                float fokus = ri != null ? (float) Math.max(0, Math.min(1, ri.optDouble("fokus", 0.5))) : 0.5f;
                bm.setScale(sk, sk);
                bm.postTranslate(h.left - (b.getWidth() * sk - h.width()) * fokus, h.top + (h.height() - b.getHeight() * sk) / 2f);
                p.setAlpha(al);
                c.drawBitmap(b, bm, p);
            }
            // unten sanft abdunkeln, damit der Name auf jedem Bild lesbar ist
            float bh = h.height() * 0.52f;
            p.setShader(new LinearGradient(0, h.bottom - bh, 0, h.bottom, new int[]{0x00000000, 0x4D000000, 0xC2000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            p.setAlpha(al);
            c.drawRect(h.left, h.bottom - bh, h.right, h.bottom, p);
            p.setShader(null);
            // gläsernes Schildchen oben links: das Bild darunter weichgezeichnet, hell überlagert, feiner Rand
            int n = ri != null ? ri.optInt("n", 0) : e.optInt("ChildCount", 0);
            String schild = "Sammlung" + (n > 0 ? " · " + n + (n == 1 ? " Film" : " Filme") : "");
            reiheKlein.setAlpha(al);
            RectF g = new RectF(h.left + 10, h.top + 10, h.left + 10 + reiheKlein.measureText(schild) + 20, h.top + 34);
            Path gp = new Path();
            gp.addRoundRect(g, 12, 12, Path.Direction.CW);
            c.save();
            c.clipPath(gp);
            if (b != null) {
                Bitmap w = bandWeich.get(b);
                if (w == null) {
                    w = weichGanz(b);
                    if (w != null) bandWeich.put(b, w);
                }
                if (w != null) {
                    Matrix wm = new Matrix(bm);
                    wm.preScale(b.getWidth() / (float) w.getWidth(), b.getHeight() / (float) w.getHeight());
                    p.setAlpha(al);
                    c.drawBitmap(w, wm, p);
                }
            }
            p.setColor(0x2EFFFFFF);
            p.setAlpha(Math.round(0x2E * al / 255f));
            c.drawRect(g, p);
            c.restore();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1f);
            p.setColor(0x5CFFFFFF);
            p.setAlpha(Math.round(0x5C * al / 255f));
            c.drawRoundRect(new RectF(g.left + 0.5f, g.top + 0.5f, g.right - 0.5f, g.bottom - 0.5f), 11.5f, 11.5f, p);
            p.setStyle(Paint.Style.FILL);
            c.drawText(schild, g.left + 10, g.centerY() - (reiheKlein.descent() + reiheKlein.ascent()) / 2f, reiheKlein);
            c.restore();
            // feiner heller Rand: hebt die Sammlung von normalen Postern ab
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f);
            p.setColor(0x59FFFFFF);
            p.setAlpha(Math.round(0x59 * al / 255f));
            c.drawRoundRect(new RectF(h.left + 1, h.top + 1, h.right - 1, h.bottom - 1), rad, rad, p);
            p.setStyle(Paint.Style.FILL);
            String name = reihenName(e);
            StaticLayout sl = reiheLayouts.get(name);
            if (sl == null) {
                sl = reiheSchrift(name, PW - 28);
                reiheLayouts.put(name, sl);
            }
            reiheName.setAlpha(al);
            c.save();
            c.translate(h.left + 14, h.bottom - 14 - sl.getHeight());
            sl.draw(c);
            c.restore();
        }

        /** Name einer Sammlung: bis 3 Zeilen, lieber kleiner als abgeschnitten (auch kein Wort mittendrin getrennt). */
        private StaticLayout reiheSchrift(String t, int breite) {
            StaticLayout sl = null;
            for (int gr : new int[]{25, 23, 21, 19, 17, 15}) {
                reiheName.setTextSize(gr);
                sl = StaticLayout.Builder.obtain(t, 0, t.length(), reiheName, breite).setIncludePad(false)
                        .setLineSpacing(0, 0.92f).build();
                boolean passt = sl.getLineCount() <= 3;
                if (passt) for (String wort : t.split("\\s+")) if (reiheName.measureText(wort) > breite) passt = false;
                if (passt) return sl;
            }
            return sl;
        }

        /** Ganzes Bild stark verkleinert und wieder vergrößert = weichgezeichnet (Milchglas fürs Schildchen). */
        private Bitmap weichGanz(Bitmap b) {
            try {
                int kh = Math.max(1, Math.round(24f * b.getHeight() / b.getWidth()));
                Bitmap klein = Bitmap.createScaledBitmap(b, 24, kh, true);
                Bitmap mittel = Bitmap.createScaledBitmap(klein, 96, kh * 4, true);
                if (klein != mittel) klein.recycle();
                return mittel;
            } catch (Throwable t) {
                return null;
            }
        }

        /** Kachel „Gesehen“ in den Kategorien: ruhiges Blaugrau, Auge mit Haken, Anzahl. */
        /** Kachel „Sammlungen“ (Filmreihen wie Star Wars oder Eberhofer): drei gestapelte Poster auf Violett. */
        private void sammlungenKarte(Canvas c, JSONObject e, float rad, int al) {
            p.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom, 0xFF5A4FCF, 0xFF1C1947, Shader.TileMode.CLAMP));
            p.setAlpha(al);
            c.drawRoundRect(r, rad, rad, p);
            p.setShader(null);
            float cx = r.centerX(), cy = r.top + r.height() * 0.38f, s = r.width() / 196f;
            float pw = 44 * s, ph = 64 * s;
            RectF q = new RectF();
            p.setColor(0xFFFFFFFF);
            p.setAlpha(Math.round(0x40 * al / 255f));
            q.set(cx - pw / 2 - 30 * s, cy - ph / 2 + 6 * s, cx + pw / 2 - 30 * s, cy + ph / 2 + 6 * s);
            c.drawRoundRect(q, 7 * s, 7 * s, p);
            q.set(cx - pw / 2 + 30 * s, cy - ph / 2 + 6 * s, cx + pw / 2 + 30 * s, cy + ph / 2 + 6 * s);
            c.drawRoundRect(q, 7 * s, 7 * s, p);
            p.setColor(GELB);
            p.setAlpha(al);
            q.set(cx - pw / 2, cy - ph / 2 - 4 * s, cx + pw / 2, cy + ph / 2 - 4 * s);
            c.drawRoundRect(q, 7 * s, 7 * s, p);
            karte.setTextSize(28 * s);
            karte.setAlpha(al);
            karte.setTextAlign(Paint.Align.CENTER);
            c.drawText("Sammlungen", cx, r.top + r.height() * 0.74f, karte);
            int n = e.optInt("ChildCount", 0);
            klein.setTextSize(22 * s);
            klein.setAlpha(Math.round(0xB3 * al / 255f));
            klein.setTextAlign(Paint.Align.CENTER);
            c.drawText(n == 1 ? "1 Filmreihe" : n + " Filmreihen", cx, r.top + r.height() * 0.83f, klein);
            karte.setTextAlign(Paint.Align.LEFT);
            karte.setTextSize(26);
            karte.setAlpha(255);
            klein.setTextAlign(Paint.Align.LEFT);
            klein.setTextSize(26);
            klein.setAlpha(0xB3);
        }

        /** Kachel „Schlechte Qualität“: Fahne auf braunem Grund. */
        private void qualitaetKarte(Canvas c, JSONObject e, float rad, int al) {
            p.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom, 0xFF7A5A36, 0xFF2E2418, Shader.TileMode.CLAMP));
            p.setAlpha(al);
            c.drawRoundRect(r, rad, rad, p);
            p.setShader(null);
            float cx = r.centerX(), cy = r.top + r.height() * 0.40f, s = r.width() / 196f;
            fahne(c, cx - 4 * s, cy, 2.2f * s, true, GELB, al);
            karte.setTextSize(28 * s);
            karte.setAlpha(al);
            karte.setTextAlign(Paint.Align.CENTER);
            c.drawText("Schlechte", cx, r.top + r.height() * 0.70f, karte);
            c.drawText("Qualität", cx, r.top + r.height() * 0.79f, karte);
            int n = e.optInt("ChildCount", 0);
            klein.setTextSize(22 * s);
            klein.setAlpha(Math.round(0xB3 * al / 255f));
            klein.setTextAlign(Paint.Align.CENTER);
            c.drawText(n == 1 ? "1 Film" : n + " Filme", cx, r.top + r.height() * 0.88f, klein);
            karte.setTextAlign(Paint.Align.LEFT);
            karte.setTextSize(26);
            karte.setAlpha(255);
            klein.setTextAlign(Paint.Align.LEFT);
            klein.setTextSize(26);
            klein.setAlpha(0xB3);
        }

        /** Kleine Fahne (Melden-Knopf, Kachel). Mitte (x, y), g = Größe (1 = Knopf). voll = gemeldet. */
        private void fahne(Canvas c, float x, float y, float g, boolean voll, int farbe, int al) {
            p.setColor(farbe);
            p.setAlpha(al);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3.4f * g);
            c.drawLine(x - 10 * g, y - 15 * g, x - 10 * g, y + 16 * g, p);
            Path d = new Path();
            d.moveTo(x - 10 * g, y - 14 * g);
            d.lineTo(x + 14 * g, y - 14 * g);
            d.lineTo(x + 8 * g, y - 7 * g);
            d.lineTo(x + 14 * g, y);
            d.lineTo(x - 10 * g, y);
            d.close();
            p.setStrokeWidth(2.8f * g);
            if (voll) p.setStyle(Paint.Style.FILL_AND_STROKE);
            c.drawPath(d, p);
            p.setStyle(Paint.Style.FILL);
        }

        private void gesehenKarte(Canvas c, JSONObject e, float rad, int al) {
            p.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom, 0xFF56637A, 0xFF242B38, Shader.TileMode.CLAMP));
            p.setAlpha(al);
            c.drawRoundRect(r, rad, rad, p);
            p.setShader(null);
            float cx = r.centerX(), cy = r.top + r.height() * 0.40f, s = r.width() / 196f;
            // Auge
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(5f * s);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(0xFFFFFFFF);
            p.setAlpha(al);
            Path auge = new Path();
            auge.moveTo(cx - 46 * s, cy);
            auge.quadTo(cx, cy - 44 * s, cx + 46 * s, cy);
            auge.quadTo(cx, cy + 44 * s, cx - 46 * s, cy);
            c.drawPath(auge, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, cy, 13 * s, p);
            // gelber Haken
            p.setColor(GELB);
            p.setAlpha(al);
            c.drawCircle(cx + 40 * s, cy + 26 * s, 17 * s, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(4.2f * s);
            p.setColor(0xFF1A1C22);
            p.setAlpha(al);
            c.drawLine(cx + 32 * s, cy + 26 * s, cx + 38 * s, cy + 32 * s, p);
            c.drawLine(cx + 38 * s, cy + 32 * s, cx + 49 * s, cy + 19 * s, p);
            p.setStyle(Paint.Style.FILL);
            karte.setTextSize(30 * s);
            karte.setAlpha(al);
            karte.setTextAlign(Paint.Align.CENTER);
            c.drawText("Gesehen", cx, r.top + r.height() * 0.74f, karte);
            int n = e.optInt("ChildCount", 0);
            klein.setTextSize(22 * s);
            klein.setAlpha(Math.round(0xB3 * al / 255f));
            klein.setTextAlign(Paint.Align.CENTER);
            c.drawText(n == 1 ? "1 Film" : n + " Filme", cx, r.top + r.height() * 0.85f, klein);
            karte.setTextAlign(Paint.Align.LEFT);
            karte.setTextSize(26);
            karte.setAlpha(255);
            klein.setTextAlign(Paint.Align.LEFT);
            klein.setTextSize(26);
            klein.setAlpha(0xB3);
        }

        private String kuerzen(String t, TextPaint tp, float max) {
            if (tp.measureText(t) <= max) return t;
            while (t.length() > 2 && tp.measureText(t + "…") > max) t = t.substring(0, t.length() - 1);
            return t + "…";
        }

        private StaticLayout umbruch(String t, TextPaint tp, int breite, int zeilen) {
            return StaticLayout.Builder.obtain(t, 0, t.length(), tp, Math.max(10, breite))
                    .setMaxLines(zeilen)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0, 1.12f)
                    .build();
        }

        // -------------------------------------------------- Neue Filmansicht (Pilot Horror, 23.12.2026)

        private final TextPaint sFakt, sSchild, sSpruch, sText, sLeute, sReihe;
        private StaticLayout sInhalt;
        private String sInhaltZu;
        private float dazuZoom = 1f;
        private int dazuZuletzt = -1;

        /** Grundlinie, damit die Schrift senkrecht in der Mitte von cy steht. */
        private float grund(Paint t, float cy) {
            return cy - (t.ascent() + t.descent()) / 2f;
        }

        /**
         * Text links, immer in denselben Zeilen: Logo, Angaben, Spruch, Handlung, Leute, Knöpfe, darunter „Passt dazu“. Das Bild rechts
         * und die Farben kommen fertig aus Filmseite. Gleich gebaut wie seiteZeichnen in lg/web/app.js.
         */
        private boolean filmSeite(Canvas c, JSONObject e, int akzent, float dt) {
            boolean weiter = false;
            float a = detailAnim;
            int ebene = -1;
            if (a < 0.995f) ebene = c.saveLayerAlpha(0, 0, 1920, 1080, Math.round(255 * a));
            c.save();
            c.translate(-26 * (1f - a), 0);
            JSONObject voll = detailVoll != null ? detailVoll : e;

            // Logo (gleiche Fläche statt gleicher Breite), Unterkante immer bei 276
            if (logo != null) {
                float lw = logo.getWidth(), lh = logo.getHeight();
                float sk = Math.min(600 / lw, 178 / lh);
                if (lw / lh < 3f) sk = Math.min(sk, (float) Math.sqrt(66000 / (lw * lh)));
                r.set(LINKS, 276 - lh * sk, LINKS + lw * sk, 276);
                Logo.malen(c, logo, r, p, 255);
            } else if (logoUrlFuer(e) == null) {
                titel.setTextSize(74);
                titel.setShadowLayer(Ani.schatten(24), 0, 3, 0x80000000);
                StaticLayout sl = umbruch(e.optString("Name"), titel, 700, 2);
                c.save();
                c.translate(LINKS - 3, 282 - sl.getHeight());
                sl.draw(c);
                c.restore();
                titel.clearShadowLayer();
                titel.setTextSize(88);
            }

            // Jahr · Dauer, FSK, DVD/Blu-ray, Auflösung, Bewertung
            float x = LINKS, cy = 337, y = grund(sFakt, cy);
            int jahr = e.optInt("ProductionYear", 0);
            String da = dauer(e.optLong("RunTimeTicks", 0));
            if (jahr > 0) {
                c.drawText(String.valueOf(jahr), x, y, sFakt);
                x += sFakt.measureText(String.valueOf(jahr));
            }
            if (da != null) {
                if (jahr > 0) {
                    p.setColor(0x99FFFFFF);
                    c.drawCircle(x + 15.5f, cy, 2.6f, p);
                    x += 31;
                }
                c.drawText(da, x, y, sFakt);
                x += sFakt.measureText(da);
            }
            String f = fsk(e.optString("OfficialRating", null));
            if (f != null) x = schild(c, f, x + 13, cy, 0, true);
            // „Ripping-Station“ steht hier unten neben der Regie: im Schild lief die Zeile bis über die Gesichter (frei ist nur bis 830)
            if (dvd(e)) x = schild(c, "DVD", x + 13, cy, 0xFFC62828, false);
            else if (bluray(e)) x = schild(c, "Blu-ray", x + 13, cy, 0xFF1565C0, false);
            String au = aufloesung(e);
            if (au != null) x = schild(c, au, x + 13, cy, 0x33FFFFFF, false);
            double bew = note(e);
            if (bew > 0) {
                sFakt.setColor(GELB);
                c.drawText("★ " + String.format(Locale.GERMAN, "%.1f", bew), x + 18, y, sFakt);
                sFakt.setColor(0xFFFFFFFF);
            }

            // eine Zeile: Noten der Familie, sonst der Spruch zum Film (nur wenn er ganz hineinpasst)
            float oben = 384;
            Familie.Info fam = Familie.fuer(e);
            JSONArray sp = voll.optJSONArray("Taglines");
            String spruch = sp != null ? sp.optString(0, "").replace("...", "…").replace(" …", "…").trim() : "";
            if (fam != null) {
                familieZeichnen(c, fam, 413, 1f);
                oben = 434;
            } else if (!spruch.isEmpty()) {
                sSpruch.setTextSize(31);
                while (sSpruch.getTextSize() > 26 && sSpruch.measureText(spruch) > 690) sSpruch.setTextSize(sSpruch.getTextSize() - 1);
                if (sSpruch.measureText(spruch) <= 690) {
                    sSpruch.setColor(akzent);
                    c.drawText(spruch, LINKS, grund(sSpruch, 404), sSpruch);
                    oben = 436;
                }
            }

            // Handlung: endet immer vor den Schauspielern
            String inhalt = e.optString("Overview", "");
            int zeilen = oben > 400 ? 4 : 5;
            if (!inhalt.isEmpty()) {
                String zu = e.optString("Id") + zeilen;
                if (!zu.equals(sInhaltZu)) {
                    sInhaltZu = zu;
                    float hoch = sText.descent() - sText.ascent();
                    sInhalt = StaticLayout.Builder.obtain(inhalt, 0, inhalt.length(), sText, Filmseite.TEXT_BREITE).setMaxLines(zeilen)
                            .setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).setLineSpacing(39 - hoch, 1f).build();
                }
                c.save();
                c.translate(LINKS, oben + 2);
                sInhalt.draw(c);
                c.restore();
            }

            // Schauspieler und Regie; angefangene Filme zeigen statt der Regie, wie viel noch fehlt
            String mit = leute(voll, "Actor", 3), regie = leute(voll, "Director", 2);
            long pos = Jellyfin.position(e), ges = e.optLong("RunTimeTicks", 0);
            boolean rip = tag(e, "Ripping-Station");
            float ende = LINKS;
            if (!mit.isEmpty()) leuteZeile(c, "Mit ", mit, 622, 700);
            if (pos > 0 && ges > pos && !Jellyfin.gesehen(e)) {
                RectF bar = new RectF(LINKS, 652, LINKS + 220, 659);
                p.setColor(0x4DFFFFFF);
                c.drawRoundRect(bar, 4, 4, p);
                bar.right = LINKS + 220 * Jellyfin.fortschritt(e);
                p.setColor(GELB);
                c.drawRoundRect(bar, 4, 4, p);
                sLeute.setTypeface(Schriften.gewicht(FilmeActivity.this, 600));
                sLeute.setColor(0xDBFFFFFF);
                String noch = "noch " + dauer(ges - pos);
                c.drawText(noch, LINKS + 240, grund(sLeute, 655), sLeute);
                ende = LINKS + 240 + sLeute.measureText(noch);
            } else if (!regie.isEmpty()) ende = leuteZeile(c, "Regie ", regie, 655, rip ? 500 : 700);
            if (rip) {
                sLeute.setTypeface(Schriften.gewicht(FilmeActivity.this, 500));
                sLeute.setColor(0x9EFFFFFF);
                c.drawText((ende > LINKS ? "   ·   " : "") + "Ripping-Station", ende, grund(sLeute, 655), sLeute);
            }

            // Knöpfe: dieselben wie sonst, etwas kleiner
            float kl = 0.93f;
            c.save();
            c.translate(LINKS * (1 - kl), 702 * (1 - kl));
            c.scale(kl, kl);
            knoepfe(c, e, 702, 1f);
            c.restore();

            // Passt dazu
            if (!detailDazu.isEmpty()) {
                int jetzt = detailUnten ? detailDazuFokus : -1;
                if (jetzt != dazuZuletzt) {
                    dazuZuletzt = jetzt;
                    dazuZoom = 1f;
                }
                if (jetzt >= 0) {
                    dazuZoom = naeher(dazuZoom, 1.1f, dt, 42);
                    if (dazuZoom != 1.1f) weiter = true;
                }
                c.drawText("Passt dazu", LINKS, grund(sReihe, 843), sReihe);
                for (int i = 0; i < detailDazu.size(); i++)
                    if (i != jetzt) querKachel(c, detailDazu.get(i), LINKS + i * (QUER_W + QUER_LUECKE), 872, 1f, jetzt >= 0 ? 205 : 235, false);
                if (jetzt >= 0 && jetzt < detailDazu.size())
                    querKachel(c, detailDazu.get(jetzt), LINKS + jetzt * (QUER_W + QUER_LUECKE), 872, dazuZoom, 255, true);
            }
            c.restore();
            if (ebene >= 0) c.restoreToCount(ebene);
            return weiter;
        }

        /** Kleines Schild (FSK mit Rand, DVD/Blu-ray/Auflösung gefüllt). Gibt die rechte Kante zurück. */
        private float schild(Canvas c, String t, float x, float cy, int farbe, boolean rand) {
            float w = sSchild.measureText(t) + 24;
            r.set(x, cy - 19, x + w, cy + 19);
            if (rand) {
                r.inset(1, 1);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                p.setColor(0xB3FFFFFF);
                c.drawRoundRect(r, 8.5f, 8.5f, p);
                p.setStyle(Paint.Style.FILL);
            } else {
                p.setColor(farbe);
                c.drawRoundRect(r, 9, 9, p);
            }
            c.drawText(t, x + 12, grund(sSchild, cy), sSchild);
            return x + w;
        }

        private float leuteZeile(Canvas c, String was, String namen, float cy, float breite) {
            float y = grund(sLeute, cy);
            sLeute.setTypeface(Schriften.gewicht(FilmeActivity.this, 500));
            sLeute.setColor(0x9EFFFFFF);
            c.drawText(was, LINKS, y, sLeute);
            float x = LINKS + sLeute.measureText(was);
            sLeute.setTypeface(Schriften.gewicht(FilmeActivity.this, 600));
            sLeute.setColor(0xDBFFFFFF);
            String t = kuerzen(namen, sLeute, breite - (x - LINKS));
            c.drawText(t, x, y, sLeute);
            return x + sLeute.measureText(t);
        }

        /** Die ersten Namen einer Rolle (Actor, Director) aus der vollen Film-Auskunft. */
        private String leute(JSONObject e, String art, int hoechstens) {
            JSONArray a = e.optJSONArray("People");
            StringBuilder sb = new StringBuilder();
            int n = 0;
            for (int i = 0; a != null && i < a.length() && n < hoechstens; i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null || !art.equals(o.optString("Type")) || o.optString("Name").isEmpty()) continue;
                sb.append(n++ > 0 ? ", " : "").append(o.optString("Name"));
            }
            return sb.toString();
        }

        // -------------------------------------------------- Infos

        private void filmInfo(Canvas c, JSONObject e, boolean detail) {
            float y = 150 - detailAnim * 20;
            boolean folge = "Episode".equals(typ(e));
            if (folge) {
                // Serienname klein darueber
                String s = e.optString("SeriesName", "");
                int st = e.optInt("ParentIndexNumber", 0), fo = e.optInt("IndexNumber", 0);
                String kopf = s + (st > 0 ? "  ·  Staffel " + st : "") + (fo > 0 ? "  ·  Folge " + fo : "");
                meta.setColor(GELB);
                c.drawText(kopf, LINKS, y + 10, meta);
                meta.setColor(0xE6FFFFFF);
                y += 40;
            }
            if (logo != null && !folge) {
                float maxW = 640, maxH = 200;
                float sk = Math.min(maxW / logo.getWidth(), maxH / logo.getHeight());
                float w = logo.getWidth() * sk, hh = logo.getHeight() * sk;
                r.set(LINKS, y + (maxH - hh), LINKS + w, y + maxH);
                Logo.malen(c, logo, r, p, 255);
                y += maxH + 46;
            } else {
                titel.setTextSize(folge ? 68 : 88);
                titel.setShadowLayer(Ani.schatten(24), 0, 3, 0x80000000);
                StaticLayout sl = umbruch(e.optString("Name"), titel, 1000, 2);
                float hoehe = folge ? 150 : 200;
                c.save();
                c.translate(LINKS, y + hoehe - sl.getHeight());
                sl.draw(c);
                c.restore();
                titel.clearShadowLayer();
                titel.setTextSize(88);
                y += hoehe + 46;
            }

            float x = LINKS;
            List<String> teile = new ArrayList<>();
            int jahr = e.optInt("ProductionYear", 0);
            if ("Series".equals(typ(e))) {
                String ende = e.optString("EndDate", "");
                if (jahr > 0) teile.add(jahr + (ende.length() >= 4 ? "–" + ende.substring(0, 4) : ""));
                int n = e.optInt("ChildCount", 0);
                if (n > 0) teile.add(n == 1 ? "1 Staffel" : n + " Staffeln");
            } else {
                if (jahr > 0 && !folge) teile.add(String.valueOf(jahr));
                String d = dauer(e.optLong("RunTimeTicks", 0));
                if (d != null) teile.add(d);
            }
            for (int i = 0; i < teile.size(); i++) {
                String t = (i > 0 ? "·  " : "") + teile.get(i) + "  ";
                c.drawText(t, x, y, meta);
                x += meta.measureText(t);
            }
            String f = fsk(e.optString("OfficialRating", null));
            if (f != null) {
                float w = meta.measureText(f) + 24;
                r.set(x, y - 30, x + w, y + 10);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                p.setColor(0xB3FFFFFF);
                c.drawRoundRect(r, 9, 9, p);
                p.setStyle(Paint.Style.FILL);
                c.drawText(f, x + 12, y, meta);
                x += w + 16;
            }
            boolean istDvd = dvd(e), istBd = !istDvd && bluray(e);
            if (istDvd || istBd) {
                // Qualität als kleine Kachel: rot „DVD“ (Tag „DVD“, nach „ [DVD]“ im Dateinamen), blau „Blu-ray“
                // (Tag „Blu-ray“: ab Full HD, keine Kino-Mitschnitte – seit 21.11.2026), beide von kino_pflege.py qualitaet
                String t = istDvd ? "DVD" : "Blu-ray";
                // selbst gerippt (Tag „Ripping-Station“, seit 22.11.2026): „Blu-ray · Ripping-Station“ bzw. „DVD · Ripping-Station“
                if (tag(e, "Ripping-Station")) t += " · Ripping-Station";
                float w = meta.measureText(t) + 24;
                r.set(x, y - 30, x + w, y + 10);
                p.setStyle(Paint.Style.FILL);
                p.setColor(istDvd ? 0xFFC62828 : 0xFF1565C0);
                c.drawRoundRect(r, 9, 9, p);
                c.drawText(t, x + 12, y, meta);
                x += w + 12;
            }
            String aufl = "Movie".equals(typ(e)) || folge ? aufloesung(e) : null;
            if (aufl != null) {
                // Auflösung bei jedem Film (Wunsch Lukas 23.12.2026) – 720p-Filme hatten vorher gar keine Angabe
                float w = meta.measureText(aufl) + 24;
                r.set(x, y - 30, x + w, y + 10);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x47FFFFFF);
                c.drawRoundRect(r, 9, 9, p);
                c.drawText(aufl, x + 12, y, meta);
                x += w + 12;
            }
            if (istDvd || istBd || aufl != null) x += 4;
            double bew = note(e);
            if (bew > 0) {
                String t = "★ " + String.format(Locale.GERMAN, "%.1f", bew) + "  ";
                meta.setColor(GELB);
                c.drawText(t, x, y, meta);
                meta.setColor(0xE6FFFFFF);
                x += meta.measureText(t);
            }
            JSONArray g = e.optJSONArray("Genres");
            if (g != null && g.length() > 0) {
                StringBuilder sb = new StringBuilder("·  ");
                for (int i = 0; i < Math.min(2, g.length()); i++) sb.append(i > 0 ? ", " : "").append(g.optString(i));
                c.drawText(sb.toString(), x, y, meta);
            }
            y += 56;

            // Bei „Empfohlen“ steht schon in der Liste, wer wie bewertet hat (dafür ohne Restzeit und mit kürzerem Text)
            boolean empf = bereich == Bereich.EMPFOHLEN && !detail;
            float famA = Math.max(detailAnim, empf ? 1f : 0f);
            if (famA > 0.01f) {
                Familie.Info fam = Familie.fuer(e);
                if (fam != null) y = familieZeichnen(c, fam, y, famA);
            }

            long pos = Jellyfin.position(e), ges = e.optLong("RunTimeTicks", 0);
            if (!empf && pos > 0 && ges > pos && !Jellyfin.gesehen(e)) {
                float bw = 220;
                RectF bar = new RectF(LINKS, y - 14, LINKS + bw, y - 7);
                p.setColor(0x4DFFFFFF);
                c.drawRoundRect(bar, 4, 4, p);
                bar.right = LINKS + bw * Jellyfin.fortschritt(e);
                p.setColor(GELB);
                c.drawRoundRect(bar, 4, 4, p);
                c.drawText("noch " + dauer(ges - pos), LINKS + bw + 20, y, meta);
                y += 50;
            }

            String inhalt = e.optString("Overview", "");
            if (!inhalt.isEmpty()) {
                StaticLayout sl = umbruch(inhalt, text, 880, detail ? 8 : empf ? 2 : 3);
                c.save();
                c.translate(LINKS, y - 22);
                text.setAlpha(Math.round(200 + 40 * detailAnim));
                sl.draw(c);
                c.restore();
                y += sl.getHeight() + 30;
            }

            if (detailAnim > 0.01f && abspielbar(e)) knoepfe(c, e, Math.max(y + 40, 780), detailAnim);
        }

        private void knoepfe(Canvas c, JSONObject e, float y, float a) {
            List<String[]> k = knoepfeFuer(e);
            float x = LINKS;
            for (int i = 0; i < k.size(); i++) {
                String art = k.get(i)[0], text = k.get(i)[1];
                boolean f = i == detailKnopf && !(detailNeu && detailUnten);
                float w = text.isEmpty() ? 84 : knopf.measureText(text) + 120;
                r.set(x, y, x + w, y + 84);
                if (f) {
                    p.setColor(0xFFFFFFFF);
                    p.setAlpha(Math.round(255 * a));
                    p.setShadowLayer(Ani.schatten(30), 0, 10, Ani.farbe(0x000000, 0.45f * a));
                    c.drawRoundRect(r, 42, 42, p);
                    p.clearShadowLayer();
                } else {
                    p.setColor(0x33FFFFFF);
                    p.setAlpha(Math.round(0x33 * a));
                    c.drawRoundRect(r, 42, 42, p);
                }
                // runde Knöpfe: aktiv (gemerkt, bewertet, gesehen) in Gelb, solange sie nicht ausgewählt sind
                boolean an = "gemerkt".equals(art) || ("bewerten".equals(art) && !eigeneNotenText(e).isEmpty())
                        || ("gesehen".equals(art) && Gesehen.hat(e));
                int farbe = f ? 0xFF111317 : an ? GELB : 0xFFFFFFFF;
                p.setColor(farbe);
                p.setAlpha(Math.round(255 * a));
                float tx = x + 42, ty = y + 42;
                Path d = new Path();
                switch (art) {
                    case "bewerten": {
                        // Stern: leer = noch nicht bewertet, voll = bewertet
                        for (int s = 0; s < 10; s++) {
                            double wi = Math.PI / 2 + s * Math.PI / 5;
                            float rad = s % 2 == 0 ? 16f : 6.8f;
                            float sx = tx - (float) Math.cos(wi) * rad, sy = ty + 1.5f - (float) Math.sin(wi) * rad;
                            if (s == 0) d.moveTo(sx, sy);
                            else d.lineTo(sx, sy);
                        }
                        d.close();
                        p.setStrokeJoin(Paint.Join.ROUND);
                        if (an) {
                            p.setStyle(Paint.Style.FILL_AND_STROKE);
                            p.setStrokeWidth(1.5f);
                        } else {
                            p.setStyle(Paint.Style.STROKE);
                            p.setStrokeWidth(3f);
                        }
                        c.drawPath(d, p);
                        p.setStyle(Paint.Style.FILL);
                        break;
                    }
                    case "gesehen": {
                        // Auge; gesehen = Auge mit Haken (wie die Kachel „Gesehen“)
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(3f);
                        p.setStrokeCap(Paint.Cap.ROUND);
                        p.setStrokeJoin(Paint.Join.ROUND);
                        d.moveTo(tx - 17, ty);
                        d.quadTo(tx, ty - 17, tx + 17, ty);
                        d.quadTo(tx, ty + 17, tx - 17, ty);
                        d.close();
                        c.drawPath(d, p);
                        if (an) {
                            p.setStrokeWidth(3.4f);
                            Path hk = new Path();
                            hk.moveTo(tx - 6.5f, ty + 0.5f);
                            hk.lineTo(tx - 1.8f, ty + 5f);
                            hk.lineTo(tx + 7f, ty - 5f);
                            c.drawPath(hk, p);
                        } else {
                            c.drawCircle(tx, ty, 4.6f, p);
                        }
                        p.setStyle(Paint.Style.FILL);
                        break;
                    }
                    case "vorne":
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(3.5f);
                        p.setStrokeCap(Paint.Cap.ROUND);
                        c.drawArc(new RectF(tx - 13, ty - 13, tx + 13, ty + 13), -60, 300, false, p);
                        p.setStyle(Paint.Style.FILL);
                        d.moveTo(tx + 4, ty - 19);
                        d.lineTo(tx + 13, ty - 12);
                        d.lineTo(tx + 3, ty - 6);
                        d.close();
                        c.drawPath(d, p);
                        break;
                    case "trailer":
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(3f);
                        c.drawRoundRect(new RectF(tx - 15, ty - 11, tx + 15, ty + 11), 5, 5, p);
                        p.setStyle(Paint.Style.FILL);
                        d.moveTo(tx - 4, ty - 6);
                        d.lineTo(tx + 6, ty);
                        d.lineTo(tx - 4, ty + 6);
                        d.close();
                        c.drawPath(d, p);
                        break;
                    case "merken":
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(3.6f);
                        p.setStrokeCap(Paint.Cap.ROUND);
                        c.drawLine(tx, ty - 12, tx, ty + 12, p);
                        c.drawLine(tx - 12, ty, tx + 12, ty, p);
                        p.setStyle(Paint.Style.FILL);
                        break;
                    case "qualitaet": {
                        boolean qa = Qualitaet.an(e);
                        fahne(c, tx + 1, ty, 1f, qa, f ? 0xFF111317 : qa ? GELB : 0xFFFFFFFF, Math.round(255 * a));
                        if (f) {
                            klein.setTextAlign(Paint.Align.RIGHT);
                            klein.setAlpha(Math.round(0xE6 * a));
                            c.drawText(qualitaetTipp(e, qa), x + w, y + 84 + 44, klein);
                            klein.setTextAlign(Paint.Align.LEFT);
                            klein.setAlpha(0xB3);
                        }
                        break;
                    }
                    case "gemerkt":
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(3.6f);
                        p.setStrokeCap(Paint.Cap.ROUND);
                        p.setStrokeJoin(Paint.Join.ROUND);
                        d.moveTo(tx - 12, ty + 1);
                        d.lineTo(tx - 3, ty + 9);
                        d.lineTo(tx + 12, ty - 9);
                        c.drawPath(d, p);
                        p.setStyle(Paint.Style.FILL);
                        break;
                    default:
                        d.moveTo(tx - 9, ty - 13);
                        d.lineTo(tx + 13, ty);
                        d.lineTo(tx - 9, ty + 13);
                        d.close();
                        c.drawPath(d, p);
                }
                knopf.setColor(farbe);
                knopf.setAlpha(Math.round(255 * a));
                if (!text.isEmpty()) c.drawText(text, x + 74, y + 53, knopf);
                knopf.setColor(0xFFFFFFFF);
                if (f && text.isEmpty() && !"qualitaet".equals(art) && !bew) {
                    // Tipp mittig unter dem runden Knopf (die Fahne hat ihren eigenen)
                    klein.setTextAlign(Paint.Align.CENTER);
                    klein.setAlpha(Math.round(0xE6 * a));
                    c.drawText(knopfTipp(art, e), x + w / 2, y + 84 + 44, klein);
                    klein.setTextAlign(Paint.Align.LEFT);
                    klein.setAlpha(0xB3);
                }
                x += w + 24;
            }
            p.setAlpha(255);
        }

        /** Text unter dem Melden-Knopf, solange er ausgewählt ist. */
        private String qualitaetTipp(JSONObject e, boolean an) {
            if (!an) return "Schlechte Qualität melden";
            if (!Qualitaet.nurLukas()) return "Gemeldet  ·  nochmal drücken nimmt es zurück";
            return "Gemeldet von " + TextUtils.join(", ", Qualitaet.werHat(e)) + "  ·  drücken = erledigt";
        }

        /** Bewertungen der Familie als kleine Pillen (Name in der eigenen Farbe, Note) und „Gesehen: …“. */
        private float familieZeichnen(Canvas c, Familie.Info f, float y, float a) {
            float x = LINKS;
            int al = Math.round(255 * a);
            if (!f.namen.isEmpty()) {
                int summe = 0;
                for (String n : f.namen) summe += f.noten.get(n);
                String sch = "Ø " + String.format(Locale.GERMAN, "%.1f", summe / (float) f.namen.size());
                meta.setColor(GELB);
                meta.setAlpha(al);
                c.drawText(sch, x, y, meta);
                x += meta.measureText(sch) + 22;
                meta.setColor(0xE6FFFFFF);
                karte.setTextSize(26);
                for (String n : f.namen) {
                    String z = String.valueOf(f.noten.get(n));
                    float wn = karte.measureText(n), wz = karte.measureText(z);
                    float w = wn + wz + 10 + 36;
                    r.set(x, y - 33, x + w, y + 13);
                    p.setColor(0x1FFFFFFF);
                    p.setAlpha(Math.round(0x1F * a));
                    c.drawRoundRect(r, 23, 23, p);
                    Integer fc = Familie.FARBEN.get(n);
                    karte.setColor(fc != null ? fc : 0xFFFFFFFF);
                    karte.setAlpha(al);
                    c.drawText(n, x + 18, y, karte);
                    karte.setColor(0xFFFFFFFF);
                    karte.setAlpha(al);
                    c.drawText(z, x + 18 + wn + 10, y, karte);
                    x += w + 12;
                }
                karte.setColor(0xFFFFFFFF);
            }
            if (!f.gesehen.isEmpty()) {
                klein.setAlpha(Math.round(0xB3 * a));
                c.drawText("Gesehen: " + TextUtils.join(", ", f.gesehen), x > LINKS ? x + 6 : x, y, klein);
                klein.setAlpha(0xB3);
            }
            p.setAlpha(255);
            return y + 58;
        }

        /**
         * Eigener Schriftzug einer Kategorie statt der normalen Schrift (seit 24.12.2026, Wunsch Lukas: Horror mit Spinnweben …), genau an
         * derselben Stelle und gleich groß: x = Textanfang, y = Grundlinie, groesse = Schriftgröße. false = es gibt keinen, dann der Text.
         */
        private boolean schriftzug(Canvas c, String genre, float x, float y, float groesse, float alpha) {
            float[] t = GenreVideo.titel(genre);
            String url = t != null ? GenreVideo.titelUrl(genre) : null;
            if (url == null || bilder.fehlgeschlagen(url)) return false;
            Bitmap b = bilder.sofort(url);
            if (b == null) {
                // liegt meistens schon auf dem Fernseher und ist gleich da: so lange nichts zeigen, sonst blitzt kurz die normale Schrift auf
                if (!url.equals(titelWartet)) {
                    titelWartet = url;
                    titelSeit = jetztMs();
                }
                bilder.laden(url, (u, bm) -> invalidate());
                if (jetztMs() - titelSeit > 500) return false;
                postInvalidateDelayed(520);
                return true;
            }
            titelWartet = null;
            float f = groesse / 130f;
            r.set(x - t[2] * f, y - t[3] * f, x + (t[0] - t[2]) * f, y + (t[1] - t[3]) * f);
            p.setAlpha(Math.round(255 * alpha));
            c.drawBitmap(b, null, r, p);
            p.setAlpha(255);
            return true;
        }

        private void kategorieInfo(Canvas c, JSONObject e) {
            // der Schriftzug blendet in etwa einer Achtelsekunde ein (fokusZoom läuft nach jedem Wechsel von 1 auf 1,1)
            if (istFilmreihe(e) || !schriftzug(c, e.optString("Name"), LINKS - 6, 330, 130, Math.max(0f, Math.min(1f, (fokusZoom - 1f) / 0.095f)))) {
                gross.setShadowLayer(Ani.schatten(30), 0, 4, 0x66000000);
                c.drawText(istFilmreihe(e) ? reihenName(e) : e.optString("Name"), LINKS - 6, 330, gross);
                gross.clearShadowLayer();
            }
            int n = e.optInt("ChildCount", 0);
            if (n > 0 && "Sammlungen".equals(typ(e))) c.drawText(n == 1 ? "1 Filmreihe" : n + " Filmreihen", LINKS, 400, meta);
            else if (n > 0) c.drawText(n == 1 ? "1 Film" : n + " Filme", LINKS, 400, meta);
        }

        private void ordnerInfo(Canvas c, JSONObject e) {
            String name = e.optString("Name").trim();
            gross.setTextSize(name.length() > 16 ? 84 : 120);
            gross.setShadowLayer(Ani.schatten(30), 0, 4, 0x80000000);
            StaticLayout sl = umbruch(name, gross, 1300, 2);
            c.save();
            c.translate(LINKS - 4, 400 - sl.getHeight());
            sl.draw(c);
            c.restore();
            gross.clearShadowLayer();
            gross.setTextSize(130);
            int n = e.optInt("ChildCount", 0);
            if (n > 0) c.drawText(n == 1 ? "1 Element" : n + " Elemente", LINKS, 460, meta);
        }

        private void fotoInfo(Canvas c, JSONObject e) {
            String d = datum(e);
            String kopf = seite.kopf != null ? seite.kopf.optString("Name").trim() : seite.titel;
            gross.setTextSize(84);
            gross.setShadowLayer(Ani.schatten(30), 0, 4, 0x80000000);
            StaticLayout sl = umbruch(kopf, gross, 1300, 2);
            c.save();
            c.translate(LINKS - 4, 400 - sl.getHeight());
            sl.draw(c);
            c.restore();
            gross.clearShadowLayer();
            gross.setTextSize(130);
            if (d != null) c.drawText(d, LINKS, 460, meta);
        }

        // -------------------------------------------------- Suche

        private boolean sucheZeichnen(Canvas c, float dt) {
            boolean weiter = false;
            // Suchfeld
            RectF feld = new RectF(LINKS, 96, LINKS + 660, 184);
            echtesGlas(c, feld, 44, 1f);
            Symbole.malen(c, Symbole.SUCHE, feld.left + 30, feld.top + 26, 36, 2.2f, 0xCCFFFFFF, symbolStift);
            symbolStift.setStyle(Paint.Style.FILL);
            String t = suchText.toString();
            taste.setTextSize(40);
            float tx = feld.left + 86, ty = feld.top + 58, strichX = tx;
            if (t.isEmpty()) {
                taste.setColor(0x80FFFFFF);
                taste.setTextSize(36);
                c.drawText("Titel, Schauspieler, Thema", tx + 12, ty - 1, taste);
            } else {
                taste.setColor(0xFFFFFFFF);
                String sichtbar = t;
                while (taste.measureText(sichtbar) > 530 && sichtbar.length() > 1) sichtbar = sichtbar.substring(1);
                c.drawText(sichtbar, tx, ty, taste);
                strichX = tx + taste.measureText(sichtbar);
            }
            // Strich direkt hinter dem letzten Buchstaben (vorher 4 Pixel daneben), beim Tippen durchgehend sichtbar
            long seit = SystemClock.uptimeMillis() - strichAb;
            if (seit < 600 || (seit / 530) % 2 == 0) {
                p.setColor(GELB);
                c.drawRoundRect(strichX + 1, ty - 33, strichX + 4.5f, ty + 9, 1.7f, 1.7f, p);
            }
            blinkt = seit < 600 ? 600 - seit : 530 - seit % 530;
            taste.setTextSize(36);
            taste.setColor(0xFFFFFFFF);

            // Tastatur
            float kx = LINKS, ky = 222, kw = 100, kh = 84, gap = 12;
            boolean tastFokus = !inTreffern && !inVorschlag;
            // Zeile 0: Leerzeichen, Löschen, Alles löschen (Wunsch Lukas 23.12.2026)
            for (int i = 0; i < 3; i++) {
                float x = kx + i * 2 * (kw + gap);
                r.set(x, ky, x + 2 * kw + gap, ky + kh);
                boolean f = tastFokus && tasteZeile == 0 && tasteSpalte / 2 == i;
                tasteMalen(c, r, i == 0 ? "Leerzeichen" : i == 1 ? "Löschen" : "Alles löschen", f, 23);
                sonderSymbol(c, i, r.left + (i == 1 ? 30 : 18), r.centerY(), f ? 0xFF111317 : 0xFFFFFFFF);
            }
            for (int z = 0; z < TASTEN.length; z++) {
                for (int s = 0; s < 6; s++) {
                    float x = kx + s * (kw + gap), y = ky + (z + 1) * (kh + gap);
                    r.set(x, y, x + kw, y + kh);
                    boolean f = tastFokus && tasteZeile == z + 1 && tasteSpalte == s;
                    tasteMalen(c, r, TASTEN[z][s].toUpperCase(Locale.GERMAN).replace("SS", "ß"), f, 36);
                }
            }

            // Rechts: Überschrift mit Anzahl, Vorschläge zum Auswählen, darunter die Filme
            float gx = 850, gy = 306, tw = 170, th = 255, tg = 24;
            String kopf = suchKopf.isEmpty() ? "Wird geladen …" : suchKopf;
            reiheText.setAlpha(230);
            c.drawText(kopf, gx, 136, reiheText);
            if (!t.trim().isEmpty() && treffer.size() > 1) {
                float kopfB = reiheText.measureText(kopf);
                klein.setAlpha(0x99);
                c.drawText("·  " + (treffer.size() >= 90 ? "90+" : String.valueOf(treffer.size())), gx + kopfB + 14, 136, klein);
                klein.setAlpha(0xB3);
            }
            float vx = gx;
            for (int i = 0; i < vorschlaege.size(); i++) {
                String v = vorschlaege.get(i);
                karte.setTextSize(25);
                float vb = karte.measureText(v) + 44;
                if (vx + vb > 1880) break;
                boolean f = inVorschlag && i == vorschlagFokus;
                r.set(vx, 160, vx + vb, 208);
                p.setColor(f ? 0xFFFFFFFF : 0x24FFFFFF);
                c.drawRoundRect(r, 24, 24, p);
                karte.setColor(f ? 0xFF111317 : 0xE6FFFFFF);
                c.drawText(v, vx + 22, 193, karte);
                karte.setColor(0xFFFFFFFF);
                karte.setTextSize(26);
                vx += vb + 14;
            }
            if (treffer.isEmpty() && Katalog.stand() != null && !t.trim().isEmpty() && "Nichts gefunden".equals(suchKopf)) {
                klein.setAlpha(0xB3);
                c.drawText("Den Film gibt es hier (noch) nicht. Such auch nach Schauspielern", gx, 322, klein);
                c.drawText("oder Themen – zum Beispiel Weltraum, Zombies oder Weihnachten.", gx, 360, klein);
            }
            JSONObject held = inTreffern && trefferFokus < treffer.size() ? treffer.get(trefferFokus) : null;
            if (held != null) {
                String info = held.optString("Name");
                int j = held.optInt("ProductionYear", 0);
                if (j > 0) info += "  ·  " + j;
                if ("Series".equals(typ(held))) info += "  ·  Serie";
                else {
                    String d = dauer(held.optLong("RunTimeTicks", 0)), au = aufloesung(held);
                    if (d != null) info += "  ·  " + d;
                    if (au != null) info += "  ·  " + au;
                }
                meta.setColor(0xFFFFFFFF);
                c.drawText(kuerzen(info, meta, 1000), gx, 256, meta);
                meta.setColor(0xE6FFFFFF);
            }
            int zeileFokus = trefferFokus / SUCH_SPALTEN;
            float sollScroll = Math.max(0, zeileFokus - 1);
            sucheScroll = naeher(sucheScroll, sollScroll, dt, 55);
            if (sucheScroll != sollScroll) weiter = true;
            if (held != letzterFokus) {
                letzterFokus = held;
                fokusZoom = 1f;
            }
            fokusZoom = naeher(fokusZoom, 1.08f, dt, 42);
            if (fokusZoom != 1.08f) weiter = true;
            c.save();
            c.clipRect(gx - 40, 276, 1920, 1080);
            int fokusIdx = -1;
            for (int i = 0; i < treffer.size(); i++) {
                int zz = i / SUCH_SPALTEN, ss = i % SUCH_SPALTEN;
                float y = gy + (zz - sucheScroll) * (th + tg + 16);
                if (y > 1080 || y + th < 200) continue;
                if (inTreffern && i == trefferFokus) {
                    fokusIdx = i;
                    continue;
                }
                kleinePosterkarte(c, treffer.get(i), gx + ss * (tw + tg), y, tw, th, 1f, inTreffern ? 255 : 215, false);
            }
            if (fokusIdx >= 0) {
                int zz = fokusIdx / SUCH_SPALTEN, ss = fokusIdx % SUCH_SPALTEN;
                float y = gy + (zz - sucheScroll) * (th + tg + 16);
                kleinePosterkarte(c, treffer.get(fokusIdx), gx + ss * (tw + tg), y, tw, th, fokusZoom, 255, true);
            }
            c.restore();
            return weiter;
        }

        /** Kleine Zeichen auf den drei breiten Tasten: 0 = Leerzeichen, 1 = Löschen (Pfeil mit x), 2 = Papierkorb. */
        private void sonderSymbol(Canvas c, int art, float x, float y, int farbe) {
            Path d = new Path();
            if (art == 0) {
                d.moveTo(x, y - 3);
                d.lineTo(x, y + 7);
                d.lineTo(x + 28, y + 7);
                d.lineTo(x + 28, y - 3);
            } else if (art == 1) {
                d.moveTo(x, y);
                d.lineTo(x + 10, y - 11);
                d.lineTo(x + 30, y - 11);
                d.lineTo(x + 30, y + 11);
                d.lineTo(x + 10, y + 11);
                d.close();
                d.moveTo(x + 15, y - 5);
                d.lineTo(x + 24, y + 5);
                d.moveTo(x + 24, y - 5);
                d.lineTo(x + 15, y + 5);
            } else {
                Symbole.malen(c, Symbole.MUELL, x - 2, y - 16, 32, 1.9f, farbe, symbolStift);
                symbolStift.setStyle(Paint.Style.FILL);
                return;
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.6f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(farbe);
            c.drawPath(d, p);
            p.setStyle(Paint.Style.FILL);
        }

        private void tasteMalen(Canvas c, RectF rr, String text, boolean fokus, float groesse) {
            if (fokus) {
                p.setColor(0xFFFFFFFF);
                p.setShadowLayer(Ani.schatten(20), 0, 6, 0x40000000);
                c.drawRoundRect(rr, 20, 20, p);
                p.clearShadowLayer();
            } else {
                p.setColor(0x1FFFFFFF);
                c.drawRoundRect(rr, 20, 20, p);
            }
            taste.setTextSize(groesse);
            taste.setColor(fokus ? 0xFF111317 : 0xFFFFFFFF);
            taste.setTextAlign(Paint.Align.CENTER);
            Paint.FontMetrics fm = taste.getFontMetrics();
            float mitte = rr.width() > 150 ? rr.centerX() + 21 : rr.centerX();   // breite Tasten: links steht noch ein Zeichen
            c.drawText(text, mitte, rr.centerY() - (fm.ascent + fm.descent) / 2f, taste);
            taste.setTextAlign(Paint.Align.LEFT);
            taste.setColor(0xFFFFFFFF);
        }

        private void kleinePosterkarte(Canvas c, JSONObject e, float x, float y, float w0, float h0, float zoom, int al, boolean fokus) {
            float cx = x + w0 / 2f, cy = y + h0 / 2f, w = w0 * zoom, hh = h0 * zoom;
            r.set(cx - w / 2, cy - hh / 2, cx + w / 2, cy + hh / 2);
            float rad = 16 * zoom;
            if (fokus) {
                p.setColor(0xFF000000);
                p.setShadowLayer(Ani.schatten(44), 0, 18, 0x99000000);
                c.drawRoundRect(r, rad, rad, p);
                p.clearShadowLayer();
            }
            String url = kartenUrl(e, POSTER);
            Bitmap b = url != null ? bilder.sofort(url) : null;
            if (b == null && url != null && !bilder.fehlgeschlagen(url)) bilder.laden(url, (u, bm) -> invalidate());
            if (b != null) {
                BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                float sk = Math.max(r.width() / b.getWidth(), r.height() / b.getHeight());
                m.setScale(sk, sk);
                m.postTranslate(r.left + (r.width() - b.getWidth() * sk) / 2f, r.top + (r.height() - b.getHeight() * sk) / 2f);
                sh.setLocalMatrix(m);
                p.setShader(sh);
                p.setAlpha(al);
                c.drawRoundRect(r, rad, rad, p);
                p.setShader(null);
            } else {
                p.setColor(0x26FFFFFF);
                c.drawRoundRect(r, rad, rad, p);
                klein.setAlpha(al);
                StaticLayout sl = umbruch(e.optString("Name"), klein, (int) (r.width() - 28), 4);
                c.save();
                c.translate(r.left + 14, r.top + 18);
                sl.draw(c);
                c.restore();
                klein.setAlpha(0xB3);
            }
            if (fokus) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(4.5f);
                p.setColor(0xF2FFFFFF);
                c.drawRoundRect(new RectF(r.left + 2, r.top + 2, r.right - 2, r.bottom - 2), rad - 2, rad - 2, p);
                p.setStyle(Paint.Style.FILL);
            }
            p.setAlpha(255);
        }

        // -------------------------------------------------- Foto-Vollbild

        private boolean fotoZeichnen(Canvas c) {
            boolean weiter = false;
            c.drawColor(0xFF000000);
            float t = Math.min(1f, (SystemClock.uptimeMillis() - fotoWechsel) / 380f);
            if (t < 1f) weiter = true;
            if (t < 1f && fotoVorher != null) fotoMalen(c, fotoVorher, 1f - t);
            if (fotoBild != null) fotoMalen(c, fotoBild, t);
            else {
                klein.setTextAlign(Paint.Align.CENTER);
                c.drawText("…", 960, 540, klein);
                klein.setTextAlign(Paint.Align.LEFT);
            }
            if (!fotos.isEmpty()) {
                JSONObject e = fotos.get(fotoIdx);
                if ("Video".equals(typ(e))) {
                    p.setColor(0x99000000);
                    c.drawCircle(960, 540, 72, p);
                    Path d = new Path();
                    d.moveTo(945, 510);
                    d.lineTo(990, 540);
                    d.lineTo(945, 570);
                    d.close();
                    p.setColor(0xFFFFFFFF);
                    c.drawPath(d, p);
                }
                if (fotoInfo) {
                    // Glas-Pille unten mit Datum, Nummer und Diashow-Zustand
                    String d = datum(e);
                    String txt = (d != null ? d + "   ·   " : "") + (fotoIdx + 1) + " / " + fotos.size()
                            + (diashow ? "   ·   Diashow" : "");
                    knopf.setTextSize(30);
                    float w = knopf.measureText(txt) + 80;
                    RectF pille = new RectF(960 - w / 2, 960, 960 + w / 2, 1032);
                    p.setColor(0xB31A1C22);
                    c.drawRoundRect(pille, 36, 36, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(1.5f);
                    p.setColor(0x40FFFFFF);
                    c.drawRoundRect(pille, 36, 36, p);
                    p.setStyle(Paint.Style.FILL);
                    knopf.setTextAlign(Paint.Align.CENTER);
                    c.drawText(txt, 960, 1007, knopf);
                    knopf.setTextAlign(Paint.Align.LEFT);
                }
            }
            return weiter;
        }

        private void fotoMalen(Canvas c, Bitmap b, float alpha) {
            float sk = Math.min(1920f / b.getWidth(), 1080f / b.getHeight());
            float w = b.getWidth() * sk, hh = b.getHeight() * sk;
            r.set((1920 - w) / 2f, (1080 - hh) / 2f, (1920 + w) / 2f, (1080 + hh) / 2f);
            p.setAlpha(Math.round(255 * alpha));
            c.drawBitmap(b, null, r, p);
            p.setAlpha(255);
        }
    }
}
