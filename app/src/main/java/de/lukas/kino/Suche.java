package de.lukas.kino;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Suche wie bei Netflix (neu seit 23.12.2026, Wunsch Lukas): findet nicht nur Titel, sondern auch Themen
 * („Weltraum“ → Star Wars, Attraction, Der Marsianer …), Schauspieler und Regisseure, Kategorien, Jahre und Wörter aus
 * der Beschreibung. Reihenfolge: Titel > Schauspieler > Thema/Kategorie > Beschreibung. Tippfehler sind erlaubt
 * („matchbocks“ → Matchbox), aber nur eng und nur, wenn es sonst nichts Passendes gibt – früher kamen bei „Weltraum“
 * deshalb Gunfighters, Der Teufel trägt Prada 2 und Turbo.
 * Alles wird einmal vorbereitet (Index), eine Suche über 900 Filme dauert dann nur wenige Millisekunden.
 * Reines Java ohne Android, damit es sich auch am PC testen lässt. Gleiche Regeln wie in der LG-Version (app.js).
 */
final class Suche {

    private Suche() {
    }

    /** Kleinschreibung, Umlaute ausgeschrieben, Akzente weg, Satzzeichen weg, Leerzeichen zusammengefasst. */
    static String normal(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.GERMAN)
                .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
                .replace("&", " und ");
        t = Normalizer.normalize(t, Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder(t.length());
        boolean leer = true;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9') {
                sb.append(c);
                leer = false;
            } else if (Character.getType(c) != Character.NON_SPACING_MARK && !leer) {
                sb.append(' ');
                leer = true;
            }
        }
        int n = sb.length();
        if (n > 0 && sb.charAt(n - 1) == ' ') sb.setLength(n - 1);
        return sb.toString();
    }

    // ------------------------------------------------------------------ Index

    /** Suchthema vom Pi (katalog.json): Name für die Anzeige und deutsche Suchwörter. */
    static final class Thema {
        final String name;
        final String[] worte;

        Thema(String name, String[] worte) {
            this.name = name;
            this.worte = worte;
        }
    }

    private static final class Eintrag<T> {
        T wert;
        String titel, original;          // „ wort wort “ mit Leerzeichen außen, so findet indexOf(" x") Wortanfänge
        String titelK, originalK;        // ohne Leerzeichen
        String[] worte;                  // Wörter aus Titel und Originaltitel (für Tippfehler)
        String leute, inhalt, gattung, kategorie, reihe;   // ebenso mit Leerzeichen außen
        String kategorieName;            // für die Überschrift
        int[] themen, stark;             // stark = darum geht es wirklich (Kategorie passt oder steht in der Beschreibung)
        String jahr;
        double note;
        int jahrZahl;
    }

    static final class Index<T> {
        private final List<Eintrag<T>> alle = new ArrayList<>();
        private final List<Thema> themen;
        private final int[] themaZahl;
        private final Map<String, Integer> leuteZahl = new HashMap<>();   // Name → Anzahl Filme
        private final Map<String, String> leuteNormal = new HashMap<>();

        Index(List<Thema> themen) {
            this.themen = themen;
            themaZahl = new int[themen.size()];
        }

        void dazu(T wert, String titel, String original, String kategorie, String reihe, List<String> genres, List<String> leute,
                  int[] themen, int[] stark, String inhalt, int jahr, double note) {
            Eintrag<T> e = new Eintrag<>();
            e.wert = wert;
            String t = normal(titel), o = normal(original);
            if (o.equals(t)) o = "";
            e.titel = " " + t + " ";
            e.original = " " + o + " ";
            e.titelK = t.replace(" ", "");
            e.originalK = o.replace(" ", "");
            Set<String> w = new HashSet<>(Arrays.asList(t.split(" ")));
            if (!o.isEmpty()) w.addAll(Arrays.asList(o.split(" ")));
            e.worte = w.toArray(new String[0]);
            StringBuilder sb = new StringBuilder(" ");
            for (String l : leute) {
                String n = leuteNormal.get(l);
                if (n == null) leuteNormal.put(l, n = normal(l));
                sb.append(n).append("  ");
                Integer z = leuteZahl.get(l);
                leuteZahl.put(l, z == null ? 1 : z + 1);
            }
            e.leute = sb.toString();
            e.kategorie = " " + normal(kategorie) + " ";
            e.kategorieName = kategorie == null ? "" : kategorie;
            e.reihe = " " + normal(reihe) + " ";
            sb = new StringBuilder(" ");
            for (String g : genres) sb.append(normal(g)).append(' ');
            e.gattung = sb.toString();
            e.themen = themen;
            e.stark = stark;
            for (int i : themen) if (i >= 0 && i < themaZahl.length) themaZahl[i]++;
            e.inhalt = " " + normal(inhalt) + " ";
            e.jahrZahl = jahr;
            e.jahr = String.valueOf(jahr);
            e.note = note;
            alle.add(e);
        }

        /** Neueste Fassung eines Films einsetzen (gleiche Reihenfolge, gleiche Suchwörter). */
        void ersetzen(T alt, T neu) {
            for (Eintrag<T> e : alle) if (e.wert == alt) e.wert = neu;
        }

        int groesse() {
            return alle.size();
        }
    }

    static final class Ergebnis<T> {
        final List<T> liste = new ArrayList<>();
        String kopf = "Treffer";                                    // Überschrift über den Treffern
        final List<String> vorschlaege = new ArrayList<>();         // „Weltraum“, „Tom Hanks“ … zum direkten Auswählen
    }

    // ------------------------------------------------------------------ Suchen

    /** Füllwörter: zählen nicht, wenn noch etwas anderes dasteht („Filme mit Hunden“ → Hunden). */
    private static final Set<String> FUELL = new HashSet<>(Arrays.asList("film", "filme", "mit", "ueber", "von", "der", "die", "das",
            "den", "dem", "ein", "eine", "einem", "und", "im", "in", "am", "auf", "zu", "the", "a", "of", "wo", "was", "gute", "guter"));

    /** Themen, die auf halb Hollywood passen – als „verwandt“ sagen sie nichts. */
    private static final Set<String> ALLERWELT = new HashSet<>(Arrays.asList("Familie", "Liebe", "Überleben", "Roadtrip", "Krieg", "Mord", "Slasher",
            "Parodie & Satire", "Wahre Begebenheit", "Superhelden", "Teenager"));

    private static final int TITEL = 1, PERSON = 2, THEMA = 3, INHALT = 4, AEHNLICH = 5;

    /** Alltagswörter → Kategorie („was Lustiges“, „gruselig“). Ab fünf Buchstaben reicht der Wortanfang. */
    private static final String[][] KATEGORIE_WORT = {
            {"komoedien", "lustig", "lustige", "lustiges", "witzig", "comedy", "lachen", "komisch"},
            {"horror", "gruselig", "grusel", "gruselfilm", "gruselfilme", "schocker", "angst"},
            {"thriller", "spannend", "spannung", "nervenkitzel"},
            {"liebesfilme", "romantisch", "romantik", "romanze", "romanzen", "liebesfilm"},
            {"historienfilme", "historisch", "historie"},
            {"western", "wildwest"},
            {"kindheit", "zeichentrick", "zeichentrickfilm", "trickfilm", "animationsfilm"},
    };

    /** Wie man es sagt → wie es in den Daten steht. */
    private static final String[][] ANDERS = {
            {"scifi", "science fiction"}, {"sci fi", "science fiction"}, {"sf", "science fiction"}, {"formel 1", "rennen"}, {"formel eins", "rennen"},
            {"bully", "herbig"}, {"arnie", "schwarzenegger"}, {"schwarzi", "schwarzenegger"}, {"sly", "stallone"}, {"jlo", "jennifer lopez"},
            {"u boot", "uboot"}, {"wilder westen", "western"}, {"2 weltkrieg", "zweiter weltkrieg"}, {"1 weltkrieg", "erster weltkrieg"},
    };

    /** Ein getipptes Wort mit allem, was einmal vorab feststeht. */
    private static final class Wort {
        final String w, s;                // das Wort; mit Leerzeichen davor (Wortanfang)
        final boolean letztes;            // wird vielleicht noch getippt: Namen dürfen dann auch nur anfangen
        int[] passt;                      // je Thema 0/1/2
        String kategorie;                 // Kategorie, für die das Wort steht („ komoedien “) oder null
        int von, bis;                     // Jahrzehnt („90er“) oder 0

        Wort(String w, boolean letztes) {
            this.w = w;
            this.s = " " + w;
            this.letztes = letztes;
            for (String[] k : KATEGORIE_WORT)
                for (int i = 1; i < k.length; i++)
                    if (k[i].equals(w) || (w.length() >= 5 && k[i].startsWith(w))) kategorie = " " + k[0] + " ";
            int n = w.length();
            if ((n == 4 || n == 6) && w.endsWith("0er") && Character.isDigit(w.charAt(0)) && Character.isDigit(w.charAt(n - 4))) {
                int z = Integer.parseInt(w.substring(0, n - 2));
                von = n == 6 ? z : z >= 30 ? 1900 + z : 2000 + z;
                bis = von + 9;
            }
        }
    }

    /** Beugung am Wortende. Nur diese – „weltr“ ist der Anfang von Weltraum und nicht „Welt“ mit Endung. */
    private static final Set<String> ENDUNG = new HashSet<>(Arrays.asList("e", "n", "s", "en", "er", "es", "em"));

    /** Passt das Wort zu einem Thema? Ganz genau (auch gebeugt: „Hunden“) = 2, Wortanfang = 1, sonst 0. */
    private static int themaPasst(Thema t, String w) {
        int best = 0;
        for (String s : t.worte) {
            if (s.equals(w)) return 2;
            if (w.length() >= 4 && s.length() >= 4 && w.startsWith(s) && ENDUNG.contains(w.substring(s.length()))) best = 2;
            else if (w.length() >= 3 && s.startsWith(w)) best = Math.max(best, s.length() - w.length() <= 2 && w.length() >= 4 ? 2 : 1);
        }
        return best;
    }

    /** Wort in der Beschreibung: genau oder mit kurzer Endung („Hund“ → Hunde, aber nicht hundert). */
    private static boolean imInhalt(String inhalt, String w) {
        int von = 0, i;
        while ((i = inhalt.indexOf(w, von)) >= 0) {
            if (inhalt.charAt(i - 1) == ' ') {
                int e = inhalt.indexOf(' ', i);
                if (e - i - w.length() <= 2) return true;
            }
            von = i + 1;
        }
        return false;
    }

    static <T> Ergebnis<T> suchen(String anfrage, Index<T> ix, int max) {
        final Ergebnis<T> erg = new Ergebnis<>();
        String roh = normal(anfrage);
        if (roh.isEmpty() || ix == null) return erg;
        for (String[] a : ANDERS) if (roh.equals(a[0])) roh = a[1];
        final String q = roh;
        final String qk = q.replace(" ", "");
        List<String> wl = new ArrayList<>(Arrays.asList(q.split(" ")));
        if (wl.size() > 1) {
            List<String> ohne = new ArrayList<>();
            for (String w : wl) if (!FUELL.contains(w)) ohne.add(w);
            if (!ohne.isEmpty()) wl = ohne;
        }
        final String[] ws = wl.toArray(new String[0]);
        final Wort[] wo = new Wort[ws.length];
        for (int i = 0; i < ws.length; i++) {
            wo[i] = new Wort(ws[i], i == ws.length - 1);
            wo[i].passt = new int[ix.themen.size()];
            for (int k = 0; k < ix.themen.size(); k++) wo[i].passt[k] = themaPasst(ix.themen.get(k), ws[i]);
        }

        List<Fund<T>> l = new ArrayList<>();
        for (Eintrag<T> e : ix.alle) {
            Fund<T> f = bewerten(e, q, qk, wo);
            if (f != null) l.add(f);
        }
        // Tippfehler nur, wenn es sonst (fast) nichts gibt: ein bis zwei falsche Buchstaben, nie quer durchs Wort
        int gut = 0;
        for (Fund<T> f : l) if (f.art != INHALT) gut++;
        if (gut < 3 && qk.length() >= 4) {
            Set<T> da = new HashSet<>();
            for (Fund<T> f : l) da.add(f.e.wert);
            for (Eintrag<T> e : ix.alle) {
                if (da.contains(e.wert)) continue;
                int d = fehler(e, qk, ws);
                // „atraction“: Attraction vor Attraction 2 – der kürzere Rest zählt
                if (d < 99) l.add(new Fund<>(e, 900 - d * 200 - Math.min(90, Math.abs(e.titelK.length() - qk.length())), AEHNLICH));
            }
        }
        if (l.isEmpty() && qk.length() >= 5) {
            // gar nichts: vielleicht ein Name mit Tippfehler („scharzenegger“)
            String wer = null;
            int besteD = 99;
            for (Map.Entry<String, String> x : ix.leuteNormal.entrySet()) {
                int d = 0;
                for (String w : ws) {
                    int b = 99, g = w.length() <= 3 ? 0 : w.length() <= 6 ? 1 : 2;
                    for (String n : x.getValue().split(" ")) b = Math.min(b, abstand(w, n, g));
                    d += b;
                }
                if (d < besteD || (d == besteD && d < 99 && ix.leuteZahl.get(x.getKey()) > ix.leuteZahl.get(wer))) {
                    besteD = d;
                    wer = x.getKey();
                }
            }
            if (besteD <= 3 && wer != null) {
                String n = " " + ix.leuteNormal.get(wer) + " ";
                for (Eintrag<T> e : ix.alle) if (e.leute.contains(n)) l.add(new Fund<>(e, 800, PERSON));
                Collections.sort(l);
                for (Fund<T> f : l) erg.liste.add(f.e.wert);
                erg.kopf = "Mit " + wer;
                return erg;
            }
        }
        Collections.sort(l);
        for (int i = 0; i < Math.min(max, l.size()); i++) erg.liste.add(l.get(i).e.wert);
        kopfUndVorschlaege(erg, ix, l, q, ws, wo[ws.length - 1]);
        return erg;
    }

    private static final class Fund<T> implements Comparable<Fund<T>> {
        final Eintrag<T> e;
        final int punkte, art;

        Fund(Eintrag<T> e, int punkte, int art) {
            this.e = e;
            this.punkte = punkte;
            this.art = art;
        }

        @Override
        public int compareTo(Fund<T> o) {
            if (punkte != o.punkte) return Integer.compare(o.punkte, punkte);
            int n = Double.compare(o.e.note, e.note);
            return n != 0 ? n : Integer.compare(o.e.jahrZahl, e.jahrZahl);
        }
    }

    private static <T> Fund<T> bewerten(Eintrag<T> e, String q, String qk, Wort[] ws) {
        // 1. die ganze Eingabe im Titel
        int p = titelPunkte(e.titel, e.titelK, q, qk);
        if (p == 0 && e.originalK.length() > 0) {
            p = titelPunkte(e.original, e.originalK, q, qk);
            if (p > 0) p -= 400;
        }
        if (p == 0 && q.length() >= 3 && e.reihe.contains(" " + q)) p = 6000;     // „Eberhofer“, „Marvel“: Name der Filmreihe
        if (p > 0) return new Fund<>(e, p, TITEL);
        if (ws.length > 1 && qk.length() >= 6 && e.leute.contains(" " + qk)) return new Fund<>(e, 3900, PERSON);     // „di caprio“
        Fund<T> f = wortweise(e, ws);
        // 3. mitten in einem Wort des Titels („königin“ → Eiskönigin), aber nach allem Genaueren: „action“ soll nicht zuerst Attraction bringen
        if ((f == null || f.punkte < MITTEN) && qk.length() >= 5 && (e.titelK.contains(qk) || e.originalK.contains(qk))) return new Fund<>(e, MITTEN, TITEL);
        return f;
    }

    private static <T> Fund<T> wortweise(Eintrag<T> e, Wort[] ws) {
        // 2. Wort für Wort: jedes muss irgendwo passen (Titel, Leute, Kategorie, Thema, Jahr, Beschreibung) – der beste Fund zählt
        int summe = 0, art = TITEL;
        for (Wort x : ws) {
            final String w = x.w, s = x.s;
            final int n = w.length();
            int b = 0, a = 0;
            if (e.titel.contains(s) || e.original.contains(s)) {
                b = 5000;
                a = TITEL;
            } else if (n == 4 && w.equals(e.jahr) || x.von > 0 && e.jahrZahl >= x.von && e.jahrZahl <= x.bis) {
                b = 4600;
                a = TITEL;
            } else if (n >= 3 && e.reihe.contains(s)) {
                b = 4500;
                a = TITEL;
            } else if (n >= 3 && e.kategorie.contains(s + " ") || x.kategorie != null && x.kategorie.equals(e.kategorie)) {
                b = KATEGORIE;                                                      // „Space“, „Horror“, „lustig“: vor Kevin Spacey
                a = THEMA;
            } else {
                int t = 0, st = 0;
                for (int k : e.themen) if (k >= 0 && k < x.passt.length) t = Math.max(t, x.passt[k]);
                if (t > 0) for (int k : e.stark) if (k >= 0 && k < x.passt.length) st = Math.max(st, x.passt[k]);
                if (n >= 3 && e.leute.contains(s + " ")) {
                    b = 4000;
                    a = PERSON;
                } else if (t == 2) {
                    b = st == 2 ? 3900 : 3800;                                      // „hai“: Haie vor Hailee Steinfeld
                    a = THEMA;
                } else if (n >= 3 && x.letztes && e.leute.contains(s)) {
                    b = 3700;
                    a = PERSON;
                } else if (n >= 3 && e.kategorie.contains(s)) {
                    b = KATEGORIE_ANFANG;
                    a = THEMA;
                } else if (n >= 3 && e.gattung.contains(s)) {
                    b = 3000;
                    a = THEMA;
                } else if (t == 1) {
                    b = st == 1 ? 2500 : 2400;
                    a = THEMA;
                } else if (n >= 4 && imInhalt(e.inhalt, w)) {
                    b = 1500;
                    a = INHALT;
                }
            }
            if (b == 0) return null;
            summe += b;
            art = Math.max(art, a);
        }
        return new Fund<>(e, summe / ws.length, art);
    }

    private static final int KATEGORIE = 4300, KATEGORIE_ANFANG = 3500, MITTEN = 2200;

    private static int titelPunkte(String t, String tk, String q, String qk) {
        if (t.length() - 2 == q.length() && t.startsWith(q, 1)) return 10000;                 // genau dieser Titel
        if (t.startsWith(q, 1)) return 9000 - Math.min(300, t.length() - q.length());          // Titel beginnt so
        if (qk.length() >= 2 && tk.startsWith(qk)) return 8600 - Math.min(300, tk.length() - qk.length());   // „spiderman“
        int i = t.indexOf(" " + q);
        if (i >= 0) return 8000 - Math.min(300, i) - (t.startsWith(" ", i + 1 + q.length()) ? 0 : 60);       // ein Wort beginnt so
        return 0;
    }

    /** Anzahl Tippfehler, wenn die Eingabe zu Wörtern im Titel passt, sonst 99. */
    private static <T> int fehler(Eintrag<T> e, String qk, String[] ws) {
        int gesamt = 0;
        for (String w : ws) {
            int best = 99, grenze = w.length() <= 3 ? 0 : w.length() <= 6 ? 1 : w.length() <= 9 ? 2 : 3;
            for (String x : e.worte) {
                if (x.length() < 3 && !x.equals(w)) continue;
                int d = abstand(w, x, grenze);
                // beim Tippen noch nicht fertig: gegen den Wortanfang halten
                if (d > grenze && x.length() > w.length() && w.length() >= 5) d = abstand(w, x.substring(0, w.length()), Math.min(1, grenze));
                if (d <= grenze) best = Math.min(best, d);
            }
            if (best > grenze) {
                gesamt = 99;
                break;
            }
            gesamt += best;
        }
        if (gesamt >= 99 && qk.length() >= 6) {
            // zusammengeschrieben und vertippt („spiderrman“)
            int g = qk.length() <= 8 ? 1 : 2;
            for (String k : new String[]{e.titelK, e.originalK}) {
                if (k.length() < qk.length() - 2) continue;
                int d = 99;                          // Anfang des Titels, auch einen Buchstaben kürzer oder länger („jon wick“)
                for (int n = qk.length() - 1; n <= qk.length() + 1; n++) d = Math.min(d, abstand(qk, k.length() > n ? k.substring(0, n) : k, g));
                if (d <= g) return d;
            }
        }
        return gesamt;
    }

    /** Änderungen von a nach b (vertauschte Nachbarn = 1), bricht ab, sobald es mehr als grenze werden. */
    static int abstand(String a, String b, int grenze) {
        int m = a.length(), n = b.length();
        if (Math.abs(m - n) > grenze) return 99;
        int[] v2 = new int[n + 1], v1 = new int[n + 1], v = new int[n + 1];
        for (int j = 0; j <= n; j++) v1[j] = j;
        for (int i = 1; i <= m; i++) {
            v[0] = i;
            int klein = i;
            for (int j = 1; j <= n; j++) {
                int k = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                int x = Math.min(Math.min(v1[j] + 1, v[j - 1] + 1), v1[j - 1] + k);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) x = Math.min(x, v2[j - 2] + 1);
                v[j] = x;
                klein = Math.min(klein, x);
            }
            if (klein > grenze) return 99;
            int[] t = v2;
            v2 = v1;
            v1 = v;
            v = t;
        }
        return v1[n];
    }

    // ------------------------------------------------------------------ Überschrift und Vorschläge

    /** Vorschläge, solange noch nichts getippt ist – passend zur Jahreszeit. monat 1 bis 12. */
    static <T> List<String> anfang(Index<T> ix, int monat) {
        List<String> l = new ArrayList<>();
        String[] wahl = {monat >= 11 ? "Weihnachten" : monat == 10 ? "Halloween" : "Superhelden", "Weltraum", "Agenten", "Wahre Begebenheit", "Zombies",
                "Zeitreise", "Superhelden"};
        for (String n : wahl)
            for (int k = 0; k < ix.themen.size(); k++)
                if (ix.themen.get(k).name.equals(n) && ix.themaZahl[k] >= 3 && !l.contains(n) && l.size() < 5) l.add(n);
        return l;
    }

    private static <T> void kopfUndVorschlaege(Ergebnis<T> erg, Index<T> ix, List<Fund<T>> l, String q, String[] ws, Wort letztes) {
        final String w = letztes.w;
        final int[] pl = letztes.passt;
        // Themen, die mit dem Getippten anfangen – das meiste zuerst
        List<Integer> th = new ArrayList<>();
        for (int k = 0; k < ix.themen.size(); k++)
            if (ix.themaZahl[k] > 0 && (pl[k] > 0 || (w.length() == 2 && normal(ix.themen.get(k).name).startsWith(w)))) th.add(k);
        final Map<Integer, Boolean> name = new HashMap<>();
        for (int k : th) name.put(k, normal(ix.themen.get(k).name).startsWith(w));
        Collections.sort(th, (a, b) -> {
            boolean na = name.get(a), nb = name.get(b);
            if (na != nb) return na ? -1 : 1;
            if (pl[a] != pl[b]) return pl[b] - pl[a];
            return ix.themaZahl[b] - ix.themaZahl[a];
        });
        // Leute, deren Vor- oder Nachname so anfängt (mindestens zwei Filme)
        List<String> leute = new ArrayList<>();
        if (w.length() >= 3) {
            for (Map.Entry<String, String> x : ix.leuteNormal.entrySet()) {
                if (ix.leuteZahl.get(x.getKey()) < 2) continue;
                String n = " " + x.getValue();
                boolean ok = true;
                for (String t : ws) if (!n.contains(" " + t)) ok = false;
                if (ok) leute.add(x.getKey());
            }
            Collections.sort(leute, (a, b) -> {
                int d = ix.leuteZahl.get(b) - ix.leuteZahl.get(a);
                return d != 0 ? d : a.compareTo(b);
            });
        }
        // genau der Name eines Themas (zum Beispiel über einen Vorschlag gewählt): dann steht das auch oben, selbst wenn ein Titel so heißt
        int genau = -1, imThema = 0;
        for (int k = 0; k < ix.themen.size(); k++) if (ix.themaZahl[k] >= 3 && normal(ix.themen.get(k).name).equals(q)) genau = k;
        if (genau >= 0) for (Fund<T> f : l) if (f.art == THEMA) imThema++;
        if (imThema < 3) genau = -1;
        LinkedHashMap<String, String> v = new LinkedHashMap<>();
        for (int k : th) if (v.size() < 3) v.put(normal(ix.themen.get(k).name), ix.themen.get(k).name);
        for (String p : leute) if (v.size() < 5) v.put(normal(p), p);
        for (int k : th) if (v.size() < 5) v.put(normal(ix.themen.get(k).name), ix.themen.get(k).name);
        v.remove(q);
        if (leute.size() == 1 && th.isEmpty()) v.clear();   // nur eine Person passt: steht schon in der Überschrift
        // Platz übrig: verwandte Themen aus den Treffern („Weltraum“ → Außerirdische, Roboter & KI)
        if (v.size() < 4 && l.size() >= 5 && (genau >= 0 || l.get(0).art != TITEL) && l.get(0).art != AEHNLICH) {
            final int[] n = new int[ix.themen.size()];
            for (Fund<T> f : l) if (f.art != INHALT) for (int k : f.e.themen) if (k >= 0 && k < n.length) n[k]++;
            List<Integer> nah = new ArrayList<>();
            for (int k = 0; k < n.length; k++) if (n[k] >= 4 && k != genau && !th.contains(k) && !ALLERWELT.contains(ix.themen.get(k).name)) nah.add(k);
            Collections.sort(nah, (a, b) -> Double.compare(n[b] * (double) n[b] / ix.themaZahl[b], n[a] * (double) n[a] / ix.themaZahl[a]));
            for (int k : nah) if (v.size() < 4) v.put(normal(ix.themen.get(k).name), ix.themen.get(k).name);
        }
        erg.vorschlaege.addAll(v.values());

        if (l.isEmpty()) {
            erg.kopf = "Nichts gefunden";
            return;
        }
        int art = l.get(0).art;
        String katName = null;                               // genau der Name einer Kategorie, auch wenn ein Titel so anfängt
        for (Fund<T> f : l) if (f.punkte == KATEGORIE && f.e.kategorie.equals(" " + q + " ")) katName = f.e.kategorieName;
        if (katName == null) for (Fund<T> f : l) if (ws.length > 1 && f.e.kategorie.equals(" " + q + " ")) katName = f.e.kategorieName;
        if (katName != null) erg.kopf = "Kategorie " + katName;
        else if (letztes.von > 0 && ws.length == 1) erg.kopf = "Filme von " + letztes.von + " bis " + letztes.bis;
        else if (genau >= 0 && art != THEMA) erg.kopf = "Thema " + ix.themen.get(genau).name;
        else if (art == AEHNLICH) erg.kopf = "Meintest du …";
        else if (art == PERSON) {
            // steht genau eine Person dahinter, dann mit Namen („Mit Jason Statham“)
            String wer = null;
            for (String p : leute) {
                if (wer == null) wer = p;
                else if (ix.leuteZahl.get(p) * 3 > ix.leuteZahl.get(wer)) {
                    wer = null;
                    break;
                }
            }
            erg.kopf = wer != null ? "Mit " + wer : "Schauspieler und Regie";
        } else if (art == THEMA) {
            int pk = l.get(0).punkte;
            boolean kat = ws.length == 1 && (pk == KATEGORIE || pk == KATEGORIE_ANFANG);
            erg.kopf = kat ? "Kategorie " + l.get(0).e.kategorieName : !th.isEmpty() ? "Thema " + ix.themen.get(th.get(0)).name : "Passend dazu";
        } else if (art == INHALT) erg.kopf = "Kommt in der Beschreibung vor";
    }
}
