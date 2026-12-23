#!/usr/bin/env python3
# Kino-Katalog (Claude, Konto B, 23.12.2026) – Ergänzung zu kino_pflege.py, gleicher Ordner auf dem Pi.
#
# Seit 23.12.2026 steht jeder Film in genau EINER Kategorie (Wunsch Lukas und Jonas, vorher bis zu sieben), neu dabei:
# „Space“. Die Apps holen sich Kategorie, Suchthemen, Schauspieler und Kachel-Bilder fertig aus einer Datei:
#   /share/kino/katalog.json      je Film: Kategorie, Themen (Suche „Weltraum“ findet auch Attraction), Leute, Filmreihe
#   /share/kino/kacheln/<ID>.jpg  querformatige Kacheln im Netflix-Stil (Szenenbild + Logo immer an derselben Stelle)
#
# Dateien im Ordner kino_werkzeuge:
#   zuordnung.json          Filme, die Jellyfin falsch erkannt hat: Dateiname -> TMDB-Nummer (bleibt so auch richtig,
#                           wenn Jellyfin einmal neu aufgebaut wird)
#   kategorien_filme.json   Einteilung: "filme" von Hand (gilt immer), "auto" vom Programm für neue Filme
#   kategorien_modell.json  kleines Modell für neue Filme (gelernt aus der Einteilung von Hand)
#   themen.json             Suchthemen: Name, deutsche Suchwörter, Muster für die TMDB-Stichwörter
#   kacheln.json            Einstellungen je Film für die Querformat-Kacheln (Bild, Ausschnitt), „reihen“: Logo oder Name je Filmreihe
#   bildfokus.json          wo auf dem Hintergrundbild Gesichter bzw. das Motiv sind (für Kacheln und Filmansicht)
#
# Befehle: zuordnung [--los] · einteilung [--los] · katalog · kacheln [--alle] [--nur ID,ID]
import json, os, re, sys, time, unicodedata, urllib.request
import kino_pflege as kp

KATALOG = "/share/kino/katalog.json"
KACHELN = "/share/kino/kacheln"
ZUORDNUNG = os.path.join(kp.WERK, "zuordnung.json")
FILME_KAT = os.path.join(kp.WERK, "kategorien_filme.json")
MODELL = os.path.join(kp.WERK, "kategorien_modell.json")
THEMEN = os.path.join(kp.WERK, "themen.json")
KACHEL_CFG = os.path.join(kp.WERK, "kacheln.json")
KATEGORIEN = ["Abenteuer", "Action", "Drama", "Fantasy", "Historienfilme", "Horror", "Kindheit", "Komödien", "Kriegsfilme",
              "Krimi", "Liebesfilme", "Mystery", "Science-Fiction", "Space", "Thriller", "Western"]
KACHEL_KATEGORIEN = list(KATEGORIEN)  # Querformat-Wand im Netflix-Stil: seit 23.12.2026 überall (vorher Test nur bei Horror)
EINZELN = ["Horror"]                  # hier steht jeder Film einzeln, sonst eine Filmreihe als eine Kachel am Ende der Wand
NEUE_ANSICHT = list(KATEGORIEN)       # neue Filmansicht (Bild mit eigenem Platz, „Passt dazu“): erst Pilot bei Horror, seit 23.12.2026 alle
BILDFOKUS = os.path.join(kp.WERK, "bildfokus.json")      # Gesichter und Motive je Hintergrundbild: {ID: {"b": Bild, "g": [...], "m": [...]}}


def admin(key):
    return [u for u in kp.anfrage("/Users", key) if u["Policy"]["IsAdministrator"]][0]["Id"]


def alle_filme(key, user, felder):
    """Alle Filme in Portionen (schont den Speicher von Jellyfin)."""
    out, start = [], 0
    while True:
        it = kp.anfrage("/Items?" + kp.q(userId=user, includeItemTypes="Movie", recursive="true", fields=felder,
                                         sortBy="SortName", startIndex=start, limit=150), key).get("Items") or []
        out.extend(it)
        start += len(it)
        if len(it) < 150:
            return out


def tmdb(e):
    p = e.get("ProviderIds") or {}
    return str(p.get("Tmdb") or p.get("tmdb") or "")


# ------------------------------------------------------------------ zuordnung (falsch erkannte Filme)

def befehl_zuordnung(los=False, still=False):
    """Filme, die Jellyfin am Dateinamen falsch erkannt hat (z. B. „AUFTRAG (2026)“ = The Forger von 2014), fest dem
    richtigen TMDB-Film zuordnen – wie „Identifizieren“ in Jellyfin. Ändert nur die Jellyfin-Datenbank."""
    liste = kp.lesen(ZUORDNUNG).get("filme") or {}
    key = kp.schluessel()
    user = admin(key)
    n = 0
    for e in alle_filme(key, user, "Path,ProviderIds"):
        z = liste.get(os.path.basename(e.get("Path") or ""))
        if not z or tmdb(e) == str(z["tmdb"]):
            continue
        n += 1
        if not still:
            print("  {} {} ({}) -> {} (tmdb {})".format("ändere" if los else "würde ändern", e.get("Name"), e.get("ProductionYear"),
                                                        z.get("t"), z["tmdb"]), flush=True)
        if los:
            # gesperrte Felder (z. B. eine von Hand geschriebene Handlung) gehören noch zum falschen Film: erst freigeben,
            # sonst bleibt bei „Der Auftrag“ die Handlung eines anderen Films stehen (23.12.2026)
            d = kp.anfrage("/Items/{}?userId={}".format(e["Id"], user), key)
            if d and d.get("LockedFields"):
                d["LockedFields"] = []
                kp.anfrage("/Items/" + e["Id"], key, "POST", d)
            kp.anfrage("/Items/RemoteSearch/Apply/{}?replaceAllImages=true".format(e["Id"]), key, "POST",
                       {"Name": z.get("t"), "ProductionYear": z.get("j"), "ProviderIds": {"Tmdb": str(z["tmdb"])},
                        "SearchProviderName": "TheMovieDb"})
    if not still:
        print("Zuordnung: {} {}".format(n, "geändert" if los else "zu ändern"))
    return n


# ------------------------------------------------------------------ einteilung (eine Kategorie je Film)

WELTRAUM = {"space", "spacecraft", "space opera", "space travel", "astronaut", "nasa", "outer space", "alien planet", "planet mars", "moon",
            "galaxy", "space battle", "space marine", "space station", "spaceship", "mars", "planet", "alien race", "alien invasion",
            "extraterrestrial", "space colony", "space war", "ufo", "space mission", "deep space"}
EIGENE_TAGS = {"dvd", "blu-ray", "ripping-station"}


def grundregel(g, tags):
    """Einfache Regel aus den TMDB-Genres (das wichtigste steht meist vorne). Liefert auch ohne Modell etwas Sinnvolles."""
    g = list(g or [])
    s, t = set(g), {x.lower() for x in (tags or [])}
    pos = {x: i for i, x in enumerate(g)}

    def p(x):
        return max(0, 4 - pos[x]) if x in pos else 0
    w, n = {}, len(t & WELTRAUM)
    if "Science Fiction" in s and n:
        w["Space"] = 6 + n if n >= 2 else 4
    if "Western" in s:
        w["Western"] = 7 + p("Western") / 2 - (3 if "Komödie" in s else 0)
    for genre, kat, grund in (("Horror", "Horror", 4.5), ("Kriegsfilm", "Kriegsfilme", 4), ("Science Fiction", "Science-Fiction", 4),
                              ("Fantasy", "Fantasy", 3), ("Historie", "Historienfilme", 2.6), ("Liebesfilm", "Liebesfilme", 3.4),
                              ("Komödie", "Komödien", 3.6), ("Krimi", "Krimi", 2.2), ("Abenteuer", "Abenteuer", 2.4),
                              ("Mystery", "Mystery", 1.6), ("Thriller", "Thriller", 2.2), ("Drama", "Drama", 2.3)):
        if genre in s:
            w[kat] = grund + p(genre)
    if "Action" in s:
        w["Action"] = 3.6 + p("Action") + (1.5 if t & {"superhero", "martial arts", "assassin", "hitman", "one man army", "based on comic"} else 0)
    if "Animation" in s and "Familie" in s:
        w["Kindheit"] = 12
    elif "Familie" in s:
        w["Kindheit"] = 4.5 + p("Familie")
    elif "Animation" in s:
        w["Kindheit"] = 7
    if "Dokumentarfilm" in s:
        w["Drama"] = max(w.get("Drama", 0), 5)
    if "Musik" in s and "Komödie" not in s:
        w["Drama"] = w.get("Drama", 0) + 1
    return max(w.items(), key=lambda x: x[1])[0] if w else "Drama"


def modell_kategorie(g, tags, modell):
    """Kategorie für einen neuen Film nach dem kleinen Modell (gelernt aus 911 von Hand eingeteilten Filmen)."""
    regel = grundregel(g, tags)
    if not modell or not modell.get("w"):
        return regel
    g = list(g or [])
    m = {"r:" + regel: 1.2}
    for i, x in enumerate(g):
        m["g:" + x] = 1.0
        if i == 0:
            m["1:" + x] = 1.0
        elif i == 1:
            m["2:" + x] = 0.6
        for y in g[i + 1:]:
            m["p:" + "+".join(sorted((x, y)))] = 0.5
    for t in tags or []:
        if t.lower() not in EIGENE_TAGS:
            m["t:" + t.lower()] = 0.7
    s = dict(modell.get("start") or {})
    for k, v in m.items():
        for kat, gew in (modell["w"].get(k) or {}).items():
            s[kat] = s.get(kat, 0) + gew * v
    return max(s.items(), key=lambda x: x[1])[0]


def einteilung(filme, los=False):
    """{Jellyfin-ID: Kategorie} für alle Filme. Von Hand > Filmreihe (bleibt zusammen) > Modell. Neue Entscheidungen
    werden unter „auto“ gemerkt, damit ein Film nicht hin und her springt."""
    d = kp.lesen(FILME_KAT)
    hand, auto = d.get("filme") or {}, d.get("auto") or {}
    modell = kp.lesen(MODELL)
    reihen = (kp.lesen(kp.REIHEN_ZIEL).get("reihen") or {})
    zu_reihe = {i: r for r, x in reihen.items() for i in (x.get("filme") or [])}
    out, neu = {}, []

    def schl(e):
        return "tmdb:" + tmdb(e) if tmdb(e) else "id:" + e["Id"]
    for e in filme:
        k = hand.get(schl(e)) or hand.get("id:" + e["Id"]) or auto.get(schl(e))
        if k in KATEGORIEN:
            out[e["Id"]] = k
        else:
            neu.append(e)
    for e in neu:
        k = None
        r = zu_reihe.get(e["Id"])
        if r:
            z = {}
            for i in reihen[r]["filme"]:
                if i in out:
                    z[out[i]] = z.get(out[i], 0) + 1
            if z:
                k = max(z.items(), key=lambda x: x[1])[0]
        out[e["Id"]] = k or modell_kategorie(e.get("Genres"), e.get("Tags"), modell)
    if neu and los:
        d["auto"] = dict(auto, **{schl(e): out[e["Id"]] for e in neu})
        kp.schreiben(FILME_KAT, d)
    return out, neu


def befehl_einteilung(los=False, still=False):
    """Sammlungen (Genre-Kategorien) in Jellyfin auf die Einteilung bringen: jeder Film nur in seiner einen Kategorie.
    Filmreihen-Sammlungen bleiben unberührt. Fehlt eine Kategorie (z. B. „Space“), wird sie angelegt."""
    key = kp.schluessel()
    user = admin(key)
    filme = alle_filme(key, user, "Genres,Tags,ProviderIds")
    kat, neu = einteilung(filme, los)
    namen = {e["Id"]: e.get("Name") for e in filme}
    samm = {s["name"]: s for s in kp.sammlungen_holen(key, user) if s["name"] in KATEGORIEN}
    dazu_n = weg_n = 0
    for n in KATEGORIEN:
        soll = {i for i, k in kat.items() if k == n}
        s = samm.get(n)
        if not s:
            if not still:
                print("  neue Kategorie: {} ({} Filme)".format(n, len(soll)))
            if los and soll:
                c = kp.anfrage("/Collections?" + kp.q(name=n, ids=",".join(sorted(soll)[:40])), key, "POST") or {}
                s = {"id": c.get("Id"), "filme": sorted(soll)[:40]}
                if not s["id"]:
                    continue
                voll = kp.anfrage("/Users/{}/Items/{}".format(user, s["id"]), key)
                voll["LockData"] = True          # Jellyfin soll hier nichts aus dem Netz holen
                kp.anfrage("/Items/{}".format(s["id"]), key, "POST", voll)
            else:
                dazu_n += len(soll)
                continue
        ist = set(s["filme"]) & set(namen)
        dazu, weg = sorted(soll - ist), sorted(ist - soll)
        dazu_n += len(dazu)
        weg_n += len(weg)
        if not still and (dazu or weg):
            print("  {}: {} Filme (+{} -{})".format(n, len(soll), len(dazu), len(weg)))
        if los:
            for i in range(0, len(dazu), 40):
                kp.anfrage("/Collections/{}/Items?{}".format(s["id"], kp.q(ids=",".join(dazu[i:i + 40]))), key, "POST")
            for i in range(0, len(weg), 40):
                kp.anfrage("/Collections/{}/Items?{}".format(s["id"], kp.q(ids=",".join(weg[i:i + 40]))), key, "DELETE")
    if not still:
        for e in neu:
            print("  neu eingeteilt: {} -> {}".format(e.get("Name"), kat[e["Id"]]))
        print("Einteilung: {} dazu, {} raus{}".format(dazu_n, weg_n, "" if los else " (mit --los ausführen)"))
    return dazu_n, weg_n


# ------------------------------------------------------------------ katalog (für die Suche und die Kategorien der Apps)

def norm(t):
    t = (t or "").lower().replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
    t = "".join(c for c in unicodedata.normalize("NFD", t) if unicodedata.category(c) != "Mn")
    return re.sub(r"\s+", " ", re.sub(r"[^a-z0-9]+", " ", t)).strip()


def themen_finden(e, kategorie, themen):
    """Nummern der Themen, die zu einem Film passen (TMDB-Stichwörter, Kategorie; Inhalt nur, wenn es kaum Stichwörter gibt)
    und davon die, um die es wirklich geht (Kategorie passt oder steht in Titel/Beschreibung) – die kommen in der Suche zuerst."""
    tags = [t.lower() for t in (e.get("Tags") or []) if t.lower() not in EIGENE_TAGS]
    text = (e.get("Name") or "") + " " + (e.get("Overview") or "")
    alle, stark = [], []
    for i, th in enumerate(themen):
        kat = kategorie in (th.get("kat") or [])
        inh = bool(th["_i"] and th["_i"].search(text))
        if kat or any(th["_t"].search(t) for t in tags) or (inh and len(tags) < 5):
            alle.append(i)
            if kat or inh:
                stark.append(i)
    return alle, stark


def befehl_katalog(still=False):
    key = kp.schluessel()
    user = admin(key)
    filme = alle_filme(key, user, "Genres,Tags,ProviderIds,Overview,People,BackdropImageTags,ProductionYear")
    kat, _ = einteilung(filme)
    themen = kp.lesen(THEMEN).get("themen") or []
    for th in themen:
        th["_t"] = re.compile(th["muster"])
        th["_i"] = re.compile(th["inhalt"], re.I) if th.get("inhalt") else None
    reihen = (kp.lesen(kp.REIHEN_ZIEL).get("reihen") or {})
    zu_reihe = {i: r for r, x in reihen.items() for i in (x.get("filme") or [])}
    leute, leute_nr, daten = [], {}, {}
    fokus, kachel_cfg = kp.lesen(BILDFOKUS), kp.lesen(KACHEL_CFG).get("filme") or {}

    def nr(name):
        if name not in leute_nr:
            leute_nr[name] = len(leute)
            leute.append(name)
        return leute_nr[name]
    for e in filme:
        d = {"k": kat.get(e["Id"], "")}
        th, stark = themen_finden(e, d["k"], themen)
        if th:
            d["t"] = th
        if stark:
            d["s"] = stark
        p = e.get("People") or []
        l = [x["Name"] for x in p if x.get("Type") == "Actor" and x.get("Name")][:8] + [x["Name"] for x in p if x.get("Type") == "Director" and x.get("Name")][:2]
        if l:
            d["p"] = [nr(n) for n in dict.fromkeys(l)]
        if e["Id"] in zu_reihe:
            d["r"] = zu_reihe[e["Id"]]
        if (kachel_cfg.get("tmdb:" + tmdb(e)) or kachel_cfg.get("id:" + e["Id"]) or {}).get("ohne_logo"):
            d["ol"] = 1                                 # nur ein Logo in fremder Sprache da: der Titel steht als Schrift
        q = os.path.join(KACHELN, e["Id"] + ".jpg")
        if os.path.exists(q):
            d["q"] = int(os.path.getmtime(q))
        x = fokus.get(e["Id"]) or {}
        if x.get("b") and x["b"] == (e.get("BackdropImageTags") or [""])[0]:
            m = motiv_bereich(x)
            if m:
                d["f"] = [round(100 * v) for v in m]
        daten[e["Id"]] = d
    for i, l in aehnliche(filme, kat, zu_reihe).items():
        daten[i]["a"] = l
    rq = {i: int(os.path.getmtime(os.path.join(KACHELN, i + ".jpg"))) for i in reihen if os.path.exists(os.path.join(KACHELN, i + ".jpg"))}
    # Solange in kacheln.json nicht "freigabe": true steht, bleibt es bei der alten Aufteilung (breit nur Horror, alte Filmansicht).
    # Erst freigeben, wenn auf TCL und LG die neuen Fassungen laufen (App ab build-78, LG-Dateien vom 24.12.2026).
    frei = bool(kp.lesen(KACHEL_CFG).get("freigabe"))
    quer, ansicht, rq = (KACHEL_KATEGORIEN, NEUE_ANSICHT, rq) if frei else (["Horror"], [], {})
    kp_out = {"stand": time.strftime("%Y-%m-%d %H:%M"), "hinweis": "kino_katalog.py katalog", "kategorien": KATEGORIEN,
              "quer": quer, "quer_einzeln": EINZELN, "quer_reihen": rq, "ansicht": ansicht, "themen": [{"n": th["name"], "w": [w for w in norm(th["worte"]).split() if len(w) > 1 and w not in ("der", "die", "das", "des", "und")]} for th in themen], "leute": leute, "filme": daten}
    tmp = KATALOG + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(kp_out, f, ensure_ascii=False, separators=(",", ":"))
    os.replace(tmp, KATALOG)
    if not still:
        print("Katalog: {} Filme, {} Leute, {} KB".format(len(daten), len(leute), os.path.getsize(KATALOG) // 1024))
    return len(daten)


def motiv_bereich(x):
    """Wo auf dem Hintergrundbild das Wichtige ist: (links, rechts, Mitte) als Anteil der Bildbreite, oder None. Gesichter
    zählen am meisten, sonst das auffällige Motiv. Die Filmansicht schiebt das Bild so, dass dieser Bereich frei steht."""
    g, m = x.get("g") or [], x.get("m")
    if g:
        gr = max(q[3] for q in g)
        g = [q for q in g if q[3] >= gr * 0.5]
        gew = sum(q[2] * q[3] for q in g)
        l, r = min(q[0] for q in g), max(q[0] + q[2] for q in g)
        c = sum((q[0] + q[2] / 2) * q[2] * q[3] for q in g) / gew
        rand = 0.35 * max(q[2] for q in g)                      # Haare und Schultern gehören dazu
        l, r = l - rand, r + rand
        if m and len(g) == 1 and m[2] - m[0] < 0.6:             # ein Mensch: der ganze Körper soll zu sehen sein
            l, r = min(l, m[0] + 0.02), max(r, min(m[2], r + 0.2))
        return max(0.0, l), min(1.0, r), c
    if m:
        return m[0], m[2], (m[0] + m[2]) / 2
    return None


QUALITAET = {"dvd", "blu-ray", "ripping-station", "dvd 720p", "blu-ray 720p"}


def aehnliche(filme, kat, zu_reihe, wie_viele=8):
    """„Passt dazu“: je Film die ähnlichsten anderen (die ersten 8 Zeichen der ID). Zählt gemeinsame TMDB-Stichwörter (seltene
    mehr), Kategorie, Genres, Leute und dieselbe Filmreihe; bei Gleichstand der besser bewertete."""
    import math
    tag = {e["Id"]: {t.lower() for t in e.get("Tags") or [] if t.lower() not in QUALITAET} for e in filme}
    wie_oft = {}
    for t in tag.values():
        for x in t:
            wie_oft[x] = wie_oft.get(x, 0) + 1
    n = len(filme)
    wert = {t: min(4.0, math.log(n / z)) for t, z in wie_oft.items() if 1 < z <= n * 0.2}   # ein einzelnes seltenes Stichwort entscheidet nicht allein
    mit = {}
    for i, t in tag.items():
        for x in t:
            if x in wert:
                mit.setdefault(x, []).append(i)
    wer = {e["Id"]: [p["Name"] for p in e.get("People") or [] if p.get("Name") and p.get("Type") in ("Actor", "Director")][:9] for e in filme}
    bei = {}
    for i, l in wer.items():
        for p in set(l):
            bei.setdefault(p, []).append(i)
    genre = {e["Id"]: set(e.get("Genres") or []) for e in filme}
    note = {e["Id"]: min(9.0, e.get("CommunityRating") or 5.5) for e in filme}
    in_kat = {}
    for i in tag:
        in_kat.setdefault(kat.get(i), []).append(i)
    aus = {}
    for i in tag:
        z = {}
        for x in tag[i]:
            for j in mit.get(x, ()):
                z[j] = z.get(j, 0) + wert[x]
        for p in set(wer[i]):
            for j in bei[p]:
                z[j] = z.get(j, 0) + 2.5
        for j in in_kat.get(kat.get(i), ()):
            z[j] = z.get(j, 0) + 7
        r = zu_reihe.get(i)
        for j in list(z):
            z[j] += 1.2 * len(genre[i] & genre[j]) + 0.5 * note[j] + (8 if r and zu_reihe.get(j) == r else 0)
        z.pop(i, None)
        z = {j: w for j, w in z.items() if (kat.get(i) == "Kindheit") == (kat.get(j) == "Kindheit")}   # Kinderfilme bleiben unter sich
        aus[i] = [j[:8] for j in sorted(z, key=lambda j: -z[j])[:wie_viele]]
    return aus


# ------------------------------------------------------------------ kacheln (Querformat wie bei Netflix)

KB, KH = 640, 360            # Größe der Kachel (Anzeige ca. 340x191 bzw. vergrößert)


def _holen(pfad, key):
    req = urllib.request.Request(pfad if pfad.startswith("http") else kp.S + pfad, headers={"Authorization": 'MediaBrowser Token="{}"'.format(key)} if not pfad.startswith("http") else {"User-Agent": "LukasKino/1.0"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


def logo_art(lo):
    """Wie ein Logo auf dunklem Grund lesbar wird: "" (passt so), "weiss" (dunkle Schrift: ganz weiß färben) oder "schein" (dunkle
    Plakette mit Schrift darin, z. B. Jurassic World – weiß gefärbt bliebe davon nur ein weißer Klecks; bekommt einen hellen Schein)."""
    from PIL import ImageChops, ImageFilter
    g, a = lo.convert("RGB").convert("L"), lo.getchannel("A")
    h = g.histogram(a.point(lambda q: 255 if q > 100 else 0))
    n = sum(h) or 1
    if sum(i * z for i, z in enumerate(h)) / n >= 88:
        return ""
    # Kanten im Inneren der Fläche: viele davon und kaum Ränder = Plakette, sonst Schriftzug
    innen = a.point(lambda q: 255 if q > 200 else 0).filter(ImageFilter.MinFilter(5))
    d = ImageChops.lighter(ImageChops.difference(g, ImageChops.offset(g, 2, 0)), ImageChops.difference(g, ImageChops.offset(g, 0, 2))).histogram(innen)
    return "schein" if sum(d) >= 0.9 * n and sum(d[60:]) >= 0.08 * sum(d) else "weiss"


def kachel_bauen(bild, logo, titel, fokus=(0.5, 0.38), zoom=1.0, hell=1.0, weiss=False):
    """Szenenbild auf 640x360 zuschneiden, unten weich abdunkeln, Logo unten mittig immer in dieselbe Fläche setzen."""
    from PIL import Image, ImageDraw, ImageFilter, ImageEnhance
    im = bild.convert("RGB")
    z = max(KB / im.width, KH / im.height) * max(1.0, zoom)
    b, h = max(KB, round(im.width * z)), max(KH, round(im.height * z))
    im = im.resize((b, h), Image.LANCZOS)
    x = min(max(0, round(b * fokus[0] - KB / 2)), b - KB)
    y = min(max(0, round(h * fokus[1] - KH / 2)), h - KH)
    im = im.crop((x, y, x + KB, y + KH))
    if hell != 1.0:
        im = ImageEnhance.Brightness(im).enhance(hell)
    im = im.filter(ImageFilter.UnsharpMask(1.2, 60, 2))
    # Verlauf: untere 60 % werden dunkel, damit jedes Logo gut lesbar ist
    v = Image.new("L", (1, KH))
    for j in range(KH):
        t = max(0.0, (j / KH - 0.34) / 0.66)
        v.putpixel((0, j), int(255 * min(0.94, (t * t * (3 - 2 * t)) * 0.98)))
    im.paste((4, 4, 7), (0, 0, KB, KH), v.resize((KB, KH)))
    # Logo: Fläche 400x116, Mitte bei (320, 278) – bei allen Filmen gleich
    LB, LH, MX, MY = 400, 112, KB // 2, 282
    ebene = Image.new("RGBA", (KB, KH), (0, 0, 0, 0))
    if logo is not None:
        lo = logo.convert("RGBA")
        box = lo.getchannel("A").point(lambda a: 255 if a > 24 else 0).getbbox()
        if box:
            lo = lo.crop(box)
        # gleiche „Fläche“ statt gleicher Breite: lange Schriftzüge werden breiter, kompakte höher
        ziel = 26500.0
        f = min(LB / lo.width, LH / lo.height, (ziel / (lo.width * lo.height)) ** 0.5)
        lo = lo.resize((max(1, round(lo.width * f)), max(1, round(lo.height * f))), Image.LANCZOS)
        a = lo.getchannel("A")
        art = "weiss" if weiss else logo_art(logo.convert("RGBA"))
        if art == "weiss":
            hell_lo = Image.new("RGBA", lo.size, (255, 255, 255, 0))
            hell_lo.putalpha(a)
            lo = hell_lo
        elif art == "schein":
            schein = Image.new("L", (KB, KH), 0)
            schein.paste(a, (MX - lo.width // 2, MY - lo.height // 2))
            for r, st in ((9, 0.42), (2.2, 0.8)):
                hof = Image.new("RGBA", (KB, KH), (255, 255, 255, 0))
                hof.putalpha(schein.filter(ImageFilter.GaussianBlur(r)).point(lambda q: int(q * st)))
                ebene.alpha_composite(hof)
        ebene.alpha_composite(lo, (MX - lo.width // 2, MY - lo.height // 2))
    else:
        zeilen, groesse = None, 46
        d = ImageDraw.Draw(ebene)
        while groesse >= 24:
            fo = _schrift(groesse)
            worte, zeilen, akt = titel.upper().split(), [], ""
            for w in worte:
                p = (akt + " " + w).strip()
                if d.textlength(p, font=fo) <= LB + 60 or not akt:
                    akt = p
                else:
                    zeilen.append(akt)
                    akt = w
            zeilen.append(akt)
            if len(zeilen) <= 2 and all(d.textlength(z_, font=fo) <= LB + 60 for z_ in zeilen):
                break
            groesse -= 3
        hoch = groesse * 1.08
        y0 = MY - hoch * len(zeilen) / 2
        for i, z_ in enumerate(zeilen):
            d.text((MX, y0 + i * hoch), z_, font=fo, fill=(255, 255, 255, 255), anchor="ma")
    schatten = Image.new("RGBA", (KB, KH), (0, 0, 0, 0))
    schatten.putalpha(ebene.getchannel("A").filter(ImageFilter.GaussianBlur(7)).point(lambda q: min(255, int(q * 1.1))))
    im = im.convert("RGBA")
    im.alpha_composite(schatten)
    im.alpha_composite(ebene)
    return im.convert("RGB")


def ausschnitt(x):
    """Ausschnitt der Kachel aus Gesichtern bzw. Motiv: ((quer, hoch), zoom). Das Wichtige soll gross genug und über dem Logo
    zu sehen sein (die unteren 40 % der Kachel sind dunkel)."""
    g, m = x.get("g") or [], x.get("m")
    if g:
        gr = max(q[3] for q in g)
        g = [q for q in g if q[3] >= gr * 0.45]
        breit = max(q[2] for q in g)
        l, r = min(q[0] for q in g) - 0.3 * breit, max(q[0] + q[2] for q in g) + 0.3 * breit
        o, u = min(q[1] for q in g) - 0.25 * gr, max(q[1] + q[3] for q in g) + 0.12 * gr
        z = min(0.36 / gr, 0.62 / max(0.05, u - o), 0.94 / max(0.05, r - l))
        ziel, hoechstens = 0.33, 1.7
    elif m:
        l, o, r, u = m
        z = min(0.9 / max(0.05, r - l), 0.74 / max(0.05, u - o))
        ziel, hoechstens = 0.42, 1.45
    else:
        return (0.5, 0.38), 1.0
    z = min(hoechstens, max(1.0, z))
    mitte = min(0.95, max(0.02, (o + u) / 2))
    if mitte > 0.44:                                    # liegt es tief im Bild, geht Hochschieben nur mit etwas mehr Zoom
        z = max(z, min(1.5, 0.94 / max(0.1, r - l), (1 - 0.44) / (1 - mitte)))
    return ((l + r) / 2, mitte + (0.5 - ziel) / z), round(z, 3)


def _schrift(g):
    """Inter Tight fett – die Schrift der Oberfläche (liegt bei der LG-Version auf dem Pi)."""
    from PIL import ImageFont
    p = "/share/kino/web/fonts/InterTight.ttf"
    if os.path.exists(p):
        f = ImageFont.truetype(p, g)
        try:
            f.set_variation_by_axes([800])
        except Exception:
            pass
        return f
    return ImageFont.load_default(g)


def befehl_kacheln(alle=False, nur=None, still=False, hoechstens=0):
    """Querformat-Kacheln für alle Filme und Filmreihen. Ohne --alle nur, was fehlt oder dessen Bild/Logo sich geändert hat.
    Bildwahl: kacheln.json > gesetztes Hintergrundbild. Ausschnitt: kacheln.json > bildfokus.json > Mitte.
    Nimmt die Bilder in den Größen, die Jellyfin schon fertig hat (vorwaermen) – sonst rechnet der Pi alles doppelt."""
    import io
    from PIL import Image
    key = kp.schluessel()
    user = admin(key)
    filme = alle_filme(key, user, "Genres,Tags,ProviderIds,BackdropImageTags")
    kat, _ = einteilung(filme)
    datei = kp.lesen(KACHEL_CFG)
    cfg, cfg_reihen, fokus = datei.get("filme") or {}, datei.get("reihen") or {}, kp.lesen(BILDFOKUS)
    nach_id = {e["Id"]: e for e in filme}
    os.makedirs(KACHELN, exist_ok=True)
    merk_p = os.path.join(KACHELN, "stand.json")
    merk = kp.lesen(merk_p)
    dran = [(e, cfg.get("tmdb:" + tmdb(e)) or cfg.get("id:" + e["Id"]) or {}, e) for e in filme if kat.get(e["Id"]) in KACHEL_KATEGORIEN]
    reihen = kp.lesen(kp.REIHEN_ZIEL).get("reihen") or {}
    for b in kp.anfrage("/Items?" + kp.q(userId=user, includeItemTypes="BoxSet", recursive="true", fields="BackdropImageTags"), key).get("Items") or []:
        r = reihen.get(b["Id"])
        if not r or b.get("Name") in KATEGORIEN:
            continue
        c = dict(cfg_reihen.get(r.get("name")) or {})
        c.setdefault("titel", r.get("name") or b.get("Name"))
        # Logo: das eines Films der Reihe („logo“ = Nummer in der Reihenfolge ab 1, „quelle“ = Filmname, „teil“ = nur dieser
        # Ausschnitt davon, damit „Die Dunkle Bedrohung“ o. ä. wegfällt), sonst steht der Name der Reihe da
        n = c.get("logo") or 0
        quelle = nach_id.get(r["filme"][n - 1]) if 0 < n <= len(r.get("filme") or []) else None
        if c.get("quelle"):
            quelle = next((f for f in filme if (f.get("Name") or "").startswith(c["quelle"])), None)
        dran.append((b, c, quelle))
    n, fehler = 0, []
    for e, c, quelle in dran:
        i = e["Id"]
        if nur and i not in nur and i[:6] not in nur:
            continue
        bd = (e.get("BackdropImageTags") or [""])[0]
        lo = ((quelle or {}).get("ImageTags") or {}).get("Logo") or ""
        x = fokus.get(i) or {}
        aus = ausschnitt(x) if not c.get("bild") and x.get("b") == bd and not c.get("fokus") else None
        sig = json.dumps([c, "" if c.get("bild") else bd, lo, 3] + ([aus, 5] if not c.get("bild") else []), sort_keys=True)
        ziel = os.path.join(KACHELN, i + ".jpg")
        if not alle and not nur and merk.get(i) == sig and os.path.exists(ziel):
            continue
        if hoechstens and n >= hoechstens:
            break
        try:
            while kp._frei_mb() < 450:
                time.sleep(10)
            if c.get("bild"):
                roh = _holen(c["bild"], key)
            elif bd:
                roh = _holen("/Items/{}/Images/Backdrop/0?fillWidth=1920&quality=85&tag={}".format(i, bd), key)
            else:
                fehler.append(e.get("Name"))
                continue
            logo = None
            if lo and not c.get("ohne_logo"):
                logo = Image.open(io.BytesIO(_holen("/Items/{}/Images/Logo?fillHeight=220&quality=90&tag={}".format(quelle["Id"], lo), key))).convert("RGBA")
                if c.get("teil"):
                    k = logo.getchannel("A").point(lambda a: 255 if a > 24 else 0).getbbox()
                    t, bb, bh = c["teil"], k[2] - k[0], k[3] - k[1]
                    logo = logo.crop((round(k[0] + t[0] * bb), round(k[1] + t[1] * bh), round(k[0] + t[2] * bb), round(k[1] + t[3] * bh)))
            fo, zo = aus or (tuple(c.get("fokus") or (0.5, 0.38)), float(c.get("zoom") or 1.0))
            im = kachel_bauen(Image.open(io.BytesIO(roh)), logo, c.get("titel") or e.get("Name") or "", fo, zo, float(c.get("hell") or 1.0), bool(c.get("weiss")))
            im.save(ziel + ".tmp", "JPEG", quality=88, optimize=True, progressive=False)
            os.replace(ziel + ".tmp", ziel)
            merk[i] = sig
            n += 1
            if n % 25 == 0:
                kp.schreiben(merk_p, merk)
                if not still:
                    print("  {} Kacheln {}".format(n, time.strftime("%H:%M:%S")), flush=True)
            time.sleep(0.08)
        except Exception as ex:
            fehler.append("{} ({})".format(e.get("Name"), str(ex)[:60]))
    kp.schreiben(merk_p, merk)
    if not still:
        print("Kacheln: {} gebaut, ohne Bild/Fehler: {}".format(n, ", ".join(str(x) for x in fehler) or "-"))
    return n


if __name__ == "__main__":
    a = sys.argv[1:]
    los = "--los" in a
    if not a:
        print("Befehle: zuordnung, einteilung, katalog, kacheln")
    elif a[0] == "zuordnung":
        befehl_zuordnung(los)
    elif a[0] == "einteilung":
        befehl_einteilung(los)
    elif a[0] == "katalog":
        befehl_katalog()
    elif a[0] == "kacheln":
        befehl_kacheln("--alle" in a, a[a.index("--nur") + 1].split(",") if "--nur" in a else None,
                       hoechstens=int(a[a.index("--max") + 1]) if "--max" in a else 0)
