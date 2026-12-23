package de.lukas.kino;

import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Alle Filme und Serien einmal im Speicher (seit 23.12.2026). Damit öffnen Kategorien, Filmreihen und die Suche sofort,
 * ohne den Pi zu fragen – vorher holte jede Kategorie ihren Inhalt neu und beim ersten Mal zusätzlich alle 64 Filmreihen
 * einzeln (darum hat z. B. „Krimi“ so lange geladen).
 * Dazu kommt katalog.json vom Pi (werkzeuge/kino_katalog.py): die eine Kategorie je Film, Suchthemen, Schauspieler,
 * Filmreihe und ob es eine Querformat-Kachel gibt.
 */
final class Katalog {

    static final class Stand {
        final List<JSONObject> alle = new ArrayList<>();                     // Filme und Serien nach Titel
        final Map<String, JSONObject> nachId = new HashMap<>(2048);
        final Map<String, String> kategorie = new HashMap<>(2048);           // Film-ID → Kategorie
        final Map<String, String> reihe = new HashMap<>(512);                // Film-ID → Filmreihe (Jellyfin-ID der Sammlung)
        final Map<String, Integer> quer = new HashMap<>();                   // Film- oder Sammlungs-ID → Stand der Querformat-Kachel
        final Set<String> querKategorien = new HashSet<>();
        final Set<String> querEinzeln = new HashSet<>();                     // Kategorien ohne Filmreihen-Kacheln (jeder Film einzeln)
        final Set<String> neueAnsicht = new HashSet<>();                     // Kategorien mit der neuen Filmansicht (Pilot)
        final Map<String, float[]> bereich = new HashMap<>(2048);            // Film-ID → wo auf dem Szenenbild das Wichtige ist
        final Map<String, String[]> passt = new HashMap<>(2048);             // Film-ID → ähnliche Filme (Anfang ihrer ID)
        final Map<String, JSONObject> kurz = new HashMap<>(2048);            // Anfang der ID (8 Zeichen) → Film
        final Set<String> ohneLogo = new HashSet<>();                        // Filme, deren Logo in fremder Sprache ist: Titel als Schrift
        boolean querReihen;                                                  // Kacheln für die Filmreihen sind da
        Suche.Index<JSONObject> index;
        boolean mitKategorien;
    }

    private static volatile Stand stand;
    private static volatile long zeit;
    private static JSONObject vomPi;
    private static final AtomicBoolean LAEDT = new AtomicBoolean();

    private Katalog() {
    }

    /** Fertiger Stand oder null (noch nicht geladen). */
    static Stand stand() {
        return stand;
    }

    static boolean aelterAls(long ms) {
        return stand == null || SystemClock.uptimeMillis() - zeit > ms;
    }

    /** Alles laden bzw. auffrischen. Blockiert – nur im Hintergrund. Liefert true, wenn es einen neuen Stand gibt. */
    static boolean laden(Jellyfin jf) throws Exception {
        if (!LAEDT.compareAndSet(false, true)) return false;
        try {
            try {
                JSONObject k = new JSONObject(Jellyfin.holen(Familie.BASIS + "katalog.json?t=" + System.currentTimeMillis()));
                if (k.optJSONObject("filme") != null) vomPi = k;
            } catch (Exception ignored) {
                // Pi-Datei gerade nicht da: mit der letzten weiter (oder ohne)
            }
            Stand s = bauen(vomPi, jf.suchIndex());
            stand = s;
            zeit = SystemClock.uptimeMillis();
            return true;
        } finally {
            LAEDT.set(false);
        }
    }

    static Stand bauen(JSONObject k, JSONArray items) {
        Stand s = new Stand();
        List<Suche.Thema> themen = new ArrayList<>();
        List<String> leute = new ArrayList<>();
        JSONObject filme = null;
        if (k != null) {
            JSONArray th = k.optJSONArray("themen");
            for (int i = 0; th != null && i < th.length(); i++) {
                JSONObject t = th.optJSONObject(i);
                JSONArray w = t != null ? t.optJSONArray("w") : null;
                String[] worte = new String[w != null ? w.length() : 0];
                for (int q = 0; q < worte.length; q++) worte[q] = w.optString(q);
                themen.add(new Suche.Thema(t != null ? t.optString("n") : "", worte));
            }
            JSONArray l = k.optJSONArray("leute");
            for (int i = 0; l != null && i < l.length(); i++) leute.add(l.optString(i));
            JSONArray qk = k.optJSONArray("quer");
            for (int i = 0; qk != null && i < qk.length(); i++) s.querKategorien.add(qk.optString(i));
            JSONArray qe = k.optJSONArray("quer_einzeln"), na = k.optJSONArray("ansicht");
            for (int i = 0; qe != null && i < qe.length(); i++) s.querEinzeln.add(qe.optString(i));
            for (int i = 0; na != null && i < na.length(); i++) s.neueAnsicht.add(na.optString(i));
            JSONObject qr = k.optJSONObject("quer_reihen");
            if (qr != null) {
                for (java.util.Iterator<String> it = qr.keys(); it.hasNext(); ) {
                    String i = it.next();
                    s.quer.put(i, qr.optInt(i));
                }
                s.querReihen = qr.length() > 0;
            }
            filme = k.optJSONObject("filme");
        }
        s.index = new Suche.Index<>(themen);
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("Id");
            schlank(o);
            s.alle.add(o);
            s.nachId.put(id, o);
            if (id.length() > 8) s.kurz.put(id.substring(0, 8), o);
            JSONObject x = filme != null ? filme.optJSONObject(id) : null;
            String kat = "";
            int[] tn = {}, sn = {};
            List<String> wer = Collections.emptyList();
            if (x != null) {
                kat = x.optString("k");
                if (!kat.isEmpty()) s.kategorie.put(id, kat);
                if (!x.optString("r").isEmpty()) s.reihe.put(id, x.optString("r"));
                if (x.optInt("q", 0) > 0) s.quer.put(id, x.optInt("q"));
                if (x.optInt("ol", 0) > 0) s.ohneLogo.add(id);
                JSONArray f = x.optJSONArray("f"), a = x.optJSONArray("a");
                if (f != null && f.length() == 3) s.bereich.put(id, new float[]{f.optInt(0) / 100f, f.optInt(1) / 100f, f.optInt(2) / 100f});
                if (a != null && a.length() > 0) {
                    String[] w = new String[a.length()];
                    for (int q = 0; q < w.length; q++) w[q] = a.optString(q);
                    s.passt.put(id, w);
                }
                JSONArray p = x.optJSONArray("p");
                tn = zahlen(x.optJSONArray("t"));
                sn = zahlen(x.optJSONArray("s"));
                if (p != null) {
                    wer = new ArrayList<>(p.length());
                    for (int q = 0; q < p.length(); q++) if (p.optInt(q) < leute.size()) wer.add(leute.get(p.optInt(q)));
                }
            }
            List<String> genres = new ArrayList<>();
            JSONArray g = o.optJSONArray("Genres");
            for (int q = 0; g != null && q < g.length(); q++) genres.add(g.optString(q));
            if ("Series".equals(o.optString("Type"))) genres.add("Serie");
            s.index.dazu(o, o.optString("Name"), o.optString("OriginalTitle", ""), kat, FilmeActivity.reihenNameZu(s.reihe.get(id)), genres, wer,
                    tn, sn, o.optString("Overview", ""), o.optInt("ProductionYear", 0), FilmeActivity.note(o));
        }
        s.mitKategorien = s.kategorie.size() > 50;
        return s;
    }

    private static int[] zahlen(JSONArray a) {
        int[] r = new int[a != null ? a.length() : 0];
        for (int i = 0; i < r.length; i++) r[i] = a.optInt(i);
        return r;
    }

    /** Was die Oberfläche nicht braucht, gleich weg (spart am TCL einige MB): TMDB-Stichwörter und die Trailer-Liste. */
    private static void schlank(JSONObject o) {
        o.remove("RemoteTrailers");
        JSONArray t = o.optJSONArray("Tags");
        if (t == null || t.length() == 0) return;
        JSONArray n = new JSONArray();
        for (int i = 0; i < t.length(); i++) {
            String x = t.optString(i);
            if (x.startsWith("DVD") || x.startsWith("Blu-ray") || "Ripping-Station".equals(x)) n.put(x);
        }
        try {
            o.put("Tags", n);
        } catch (Exception ignored) {
        }
    }

    /** Neueste Fassung eines Films (nach dem Anschauen: Stand, gesehen). Nur auf dem Haupt-Faden. */
    static void ersetzen(JSONObject neu) {
        Stand s = stand;
        if (s == null || neu == null) return;
        String id = neu.optString("Id");
        JSONObject alt = s.nachId.get(id);
        if (alt == null) return;
        schlank(neu);
        s.nachId.put(id, neu);
        if (id.length() > 8) s.kurz.put(id.substring(0, 8), neu);
        int i = s.alle.indexOf(alt);
        if (i >= 0) s.alle.set(i, neu);
        s.index.ersetzen(alt, neu);
    }

    /** Filme einer Genre-Kategorie, oder null, wenn der Katalog das (noch) nicht weiß. */
    static List<JSONObject> inKategorie(String name) {
        Stand s = stand;
        if (s == null || !s.mitKategorien) return null;
        List<JSONObject> l = new ArrayList<>();
        for (JSONObject o : s.alle) if (name.equals(s.kategorie.get(o.optString("Id")))) l.add(o);
        return l.isEmpty() ? null : l;
    }

    /** Filme zu diesen IDs in dieser Reihenfolge, oder null, wenn einer fehlt. */
    static List<JSONObject> zu(JSONArray ids) {
        Stand s = stand;
        if (s == null || ids == null || ids.length() == 0) return null;
        List<JSONObject> l = new ArrayList<>();
        for (int i = 0; i < ids.length(); i++) {
            JSONObject o = s.nachId.get(ids.optString(i));
            if (o == null) return null;
            l.add(o);
        }
        return l;
    }

    /** Filmreihe (Jellyfin-ID der Sammlung) eines Films oder null. */
    static String reiheVon(String filmId) {
        Stand s = stand;
        return s != null ? s.reihe.get(filmId) : null;
    }

    /** Adresse der fertigen Querformat-Kachel (Szenenbild mit Logo) oder null. */
    static String querKachel(String filmId) {
        Stand s = stand;
        Integer v = s != null ? s.quer.get(filmId) : null;
        return v == null ? null : Familie.BASIS + "kacheln/" + filmId + ".jpg?v=" + v;
    }

    static boolean istQuer(String kategorie) {
        Stand s = stand;
        return s != null && s.querKategorien.contains(kategorie);
    }

    /** Querformat auch bei Sammlungen, geöffneten Filmreihen und „Gesehen“ (seit 23.12.2026, sobald der Pi die Kacheln dafür hat). */
    static boolean querUeberall() {
        Stand s = stand;
        return s != null && s.querReihen;
    }

    /** Kategorie, in der jeder Film einzeln steht (sonst eine Filmreihe als eine Kachel am Ende). */
    static boolean einzeln(String kategorie) {
        Stand s = stand;
        return s != null && s.querEinzeln.contains(kategorie);
    }

    /** Bekommt dieser Film die neue Filmansicht (Pilot: nur Horror)? */
    static boolean neueAnsicht(String filmId) {
        Stand s = stand;
        String k = s != null ? s.kategorie.get(filmId) : null;
        return k != null && s.neueAnsicht.contains(k);
    }

    static boolean ohneLogo(String filmId) {
        Stand s = stand;
        return s != null && s.ohneLogo.contains(filmId);
    }

    /** {links, rechts, Mitte} des Motivs auf dem Szenenbild (Anteil der Breite) oder null. */
    static float[] bereich(String filmId) {
        Stand s = stand;
        return s != null ? s.bereich.get(filmId) : null;
    }

    /** „Passt dazu“: ähnliche Filme, die ähnlichsten zuerst. */
    static List<JSONObject> passtDazu(String filmId) {
        Stand s = stand;
        List<JSONObject> l = new ArrayList<>();
        String[] a = s != null ? s.passt.get(filmId) : null;
        if (a != null) {
            for (String i : a) {
                JSONObject o = s.kurz.get(i);
                if (o != null) l.add(o);
            }
        }
        return l;
    }
}
