#!/usr/bin/env python3
# Kino-Pflege (Claude, Konto B, 03.11.2026) – Trailer-Liste und Kategorien für Lukas Kino (TCL und LG).
#
# Läuft auf dem Pi: im File editor (zum Testen, Pfade /homeassistant/...) oder in Home Assistant über
# den command_line-Sensor sensor.kino_pflege (Paket packages/kino_pflege.yaml, Pfade /config/...).
# Jellyfin-Schlüssel nur aus <config>/jellyfin_schluessel.txt (wird nie ausgegeben).
#
# Befehle:
#   vorwaermen [alles|kategorien|filme|fotos] [--neue] [--max N]   alle Vorschaubilder in den Größen der Fernseher bei Jellyfin
#                            einmal anfragen (danach liegen sie fertig im Zwischenspeicher), Stand in vorwaermen_stand.json
#   logos [--los]            verpixelte Logos (SVG oder klein) gegen große PNG-Logos aus TMDB/Fanart tauschen
#   daten [ziel.json]        alle Filme mit Genres, Sammlungen, Trailer-Links (zum Prüfen)
#   trailer [--alle|--ohne|--suche]  /share/kino/trailer.json neu (--suche: Treffer der YouTube-Suche nochmal prüfen): je Film der beste YouTube-Trailer
#                            (eigene Liste > KinoCheck deutsch > Jellyfin deutsch > KinoCheck englisch > Jellyfin),
#                            jeder Kandidat wird per YouTube-oEmbed geprüft (gibt es ihn, darf man ihn einbetten?) und
#                            seit 23.12.2026 auf seine gesprochene Sprache: deutsch gewinnt immer, erst sonst Englisch.
#                            --pruefen: alle ohne geprüften Ton auf einmal (langsam, damit YouTube nicht bremst).
#                            Ohne --alle nur Filme, die noch nicht in der Liste stehen oder ohne Trailer älter als 7 Tage.
#   kategorien [--los]       Sammlungen in Jellyfin abgleichen: jeder Film nur in seiner einen Kategorie (kino_katalog.py
#                            einteilung, seit 23.12.2026). Ohne --los nur anzeigen, was sich ändern würde.
#   qualitaet [--los]        Jellyfin-Tags für die Schilder: „DVD“, „Blu-ray“ (ab 1080p), „DVD 720p“/„Blu-ray 720p“, „Ripping-Station“
#   filmreihen [--los]       TMDB-Filmreihen (ab 2 Filmen) und „Marvel Cinematic Universe“ als Sammlungen anlegen/ergänzen
#   reihen [--los]           Filmreihen: Namen aufräumen, Reihenfolge (Episoden), Poster des ersten Films -> /share/kino/reihen.json
#   hintergrund ID ADRESSE   Hintergrund eines Films von Hand setzen (Bild-Adresse von TMDB); bleibt dann fest
#   luecken [--los]          fehlende Beschreibungen, Hintergründe und Poster (statt Standbild) von TMDB/Fanart nachziehen,
#                            Hintergründe unter 1900 Pixel gegen größere tauschen
#   taeglich                 alles für den täglichen Lauf (Trailer, Kategorien, Qualität, Filmreihen, Lücken, Logos,
#                            Querformat-Kacheln, Katalog für die Suche, nur neue Vorschaubilder)
#   auto                     trailer (höchstens 30 Filme je Lauf) und kategorien --los (für den Sensor, kurze Ausgabe)
import gzip, json, os, re, sys, time, unicodedata, urllib.request, urllib.parse, urllib.error

S = "http://192.168.178.44:8096"
C = "/config" if os.path.isdir("/config/.storage") else "/homeassistant"
WERK = os.path.join(C, "kino_werkzeuge")
TRAILER_ZIEL = "/share/kino/trailer.json"
TRAILER_LAUF = os.path.join(WERK, "trailer_lauf.txt")      # liegt nur da, solange ein Trailer-Lauf arbeitet
TRAILER_EIGEN = os.path.join(WERK, "trailer_eigen.json")      # {Jellyfin-ID oder tmdb:N: {"yt": "...", "t": "..."}} oder {"keiner": true}
KATEGORIEN = os.path.join(WERK, "kategorien.json")
# Die 16 Genre-Kategorien. Alles andere, was in Jellyfin eine Sammlung ist, gilt als Filmreihe.
GENRES = {"Abenteuer", "Action", "Drama", "Fantasy", "Historienfilme", "Horror", "Kindheit", "Komödien", "Kriegsfilme", "Krimi",
          "Liebesfilme", "Mystery", "Science-Fiction", "Space", "Thriller", "Western"}


def genre_namen():
    return GENRES | set((lesen(KATEGORIEN).get("zuordnung") or {}).values())




def lesen(pfad, leer=None):
    try:
        with open(pfad, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {} if leer is None else leer


def schreiben(pfad, daten):
    tmp = pfad + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(daten, f, ensure_ascii=False, indent=1)
    os.replace(tmp, pfad)


def schluessel():
    k = open(os.path.join(C, "jellyfin_schluessel.txt"), encoding="utf-8").read().strip().strip('"')
    if len(k) < 20:
        raise SystemExit("kein Jellyfin-Schlüssel")
    return k


def anfrage(pfad, key, methode="GET", daten=None):
    url = S + pfad
    kopf = {"Authorization": 'MediaBrowser Token="{}"'.format(key), "Accept": "application/json"}
    body = None
    if daten is not None:
        body = json.dumps(daten).encode("utf-8")
        kopf["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=body, headers=kopf, method=methode)
    with urllib.request.urlopen(req, timeout=60) as r:
        d = r.read()
    return json.loads(d) if d and d[:1] in (b"{", b"[") else None


def anfrage_sicher(pfad, key, stand=None):
    """Wie anfrage, aber ein Fehler (z. B. 502 bei einem einzelnen Ordner) bricht den Lauf nicht ab:
    einmal nach 3 s nochmal versuchen, sonst None (und als Fehler zählen)."""
    for versuch in (0, 1):
        try:
            return anfrage(pfad, key)
        except Exception:
            if versuch == 0:
                time.sleep(3)
    if stand is not None:
        stand["fehler"] = stand.get("fehler", 0) + 1
        stand["ordner_fehler"] = stand.get("ordner_fehler", 0) + 1
    return None


def q(**werte):
    return "&".join("{}={}".format(k, urllib.parse.quote(str(v), safe=",")) for k, v in werte.items())


def filme_holen(key, user):
    felder = "Genres,Tags,ProviderIds,RemoteTrailers,ProductionYear,OriginalTitle,Overview,Studios,ImageTags"
    return anfrage("/Items?" + q(userId=user, includeItemTypes="Movie", recursive="true", fields=felder), key).get("Items") or []


def sammlungen_holen(key, user):
    out = []
    for b in anfrage("/Items?" + q(userId=user, includeItemTypes="BoxSet", recursive="true", sortBy="SortName"), key).get("Items") or []:
        kinder = anfrage("/Items?" + q(userId=user, parentId=b["Id"]), key).get("Items") or []
        out.append({"name": b.get("Name"), "id": b["Id"], "filme": [x["Id"] for x in kinder]})
    return out


# ------------------------------------------------------------------ daten

def befehl_daten(ziel):
    key = schluessel()
    user = [u for u in anfrage("/Users", key) if u["Policy"]["IsAdministrator"]][0]["Id"]
    filme = filme_holen(key, user)
    samm = sammlungen_holen(key, user)
    drin = {}
    for s in samm:
        for i in s["filme"]:
            drin.setdefault(i, []).append(s["name"])
    out = []
    for e in sorted(filme, key=lambda x: (x.get("Name") or "").lower()):
        ids = e.get("ProviderIds") or {}
        out.append({"id": e["Id"], "t": e.get("Name"), "o": e.get("OriginalTitle"), "j": e.get("ProductionYear"),
                    "tmdb": ids.get("Tmdb") or ids.get("tmdb"), "imdb": ids.get("Imdb") or ids.get("imdb"),
                    "g": e.get("Genres") or [], "tags": e.get("Tags") or [], "k": sorted(drin.get(e["Id"], [])),
                    "tr": len(e.get("RemoteTrailers") or []), "s": (e.get("Overview") or "")[:160]})
    schreiben(ziel, {"stand": time.strftime("%Y-%m-%d %H:%M"), "sammlungen": [{"name": s["name"], "id": s["id"], "n": len(s["filme"])} for s in samm],
                     "filme": out})
    print("{} Filme, {} Sammlungen -> {}".format(len(out), len(samm), ziel))



# ------------------------------------------------------------------ trailer

YT = re.compile(r"(?:v=|youtu\.be/|embed/|shorts/)([A-Za-z0-9_-]{11})")
UNTERTITEL = re.compile(r"\bomu\b|\bov\b|untertitel|subtitle|\bsub\b|\bomdu\b", re.I)
DEUTSCH = re.compile(r"german|deutsch|\bde\b|offiziell", re.I)
DEUTSCH_SICHER = re.compile(r"german|deutsch", re.I)


def web(url, timeout=20):
    req = urllib.request.Request(url, headers={"User-Agent": "LukasKino/1.0", "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read().decode("utf-8"))


def yt_pruefen(yt, merker):
    """True = gibt es und darf eingebettet werden, False = nicht einbettbar/weg, None = unklar (Netz)."""
    if yt in merker:
        return merker[yt]
    url = "https://www.youtube.com/oembed?format=json&url=" + urllib.parse.quote("https://www.youtube.com/watch?v=" + yt, safe="")
    try:
        web(url, 15)
        ok = True
    except urllib.error.HTTPError as ex:
        ok = False if ex.code in (400, 401, 403, 404) else None
    except Exception:
        ok = None
    merker[yt] = ok
    return ok


YT_KOPF = {"User-Agent": "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36",
           "Accept-Language": "de-DE,de;q=0.9", "Accept-Encoding": "gzip", "Cookie": "SOCS=CAI; CONSENT=YES+1"}


class Gebremst(Exception):
    """YouTube sagt „zu viele Anfragen“ (429). Dann ist für diesen Lauf Schluss – der nächste macht weiter."""


YT_PAUSE = 7.0            # Sekunden zwischen zwei YouTube-Seiten (nach ca. 200 schnellen Abrufen kam am 23.12.2026 die 429)
_yt_zuletzt = [0.0]


def yt_seite(url, timeout=25):
    """Eine YouTube-Seite lesen, mit Abstand. 429 → Gebremst."""
    warten = _yt_zuletzt[0] + YT_PAUSE - time.time()
    if warten > 0:
        time.sleep(warten)
    _yt_zuletzt[0] = time.time()
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=YT_KOPF), timeout=timeout) as r:
            d = r.read()
            return (gzip.decompress(d) if r.headers.get("Content-Encoding") == "gzip" else d).decode("utf-8", "replace")
    except urllib.error.HTTPError as ex:
        if ex.code == 429:
            raise Gebremst("YouTube bremst (429)")
        raise


def yt_info(yt, merker):
    """Seite eines Videos lesen: {"ton": gesprochene Sprache, "text": Titel, Kanal, Beschreibung, Stichworte}.
    ton laut den automatischen Untertiteln von YouTube („de“, „en“ …), "" = unklar (nur Musik, keine Untertitel).
    None = Video weg oder Seite nicht lesbar. Seit 23.12.2026: der Titel allein lügt oft („TORNADO Trailer (2025)“ stand
    als deutsch in der Liste und war englisch)."""
    if yt in merker:
        return merker[yt]
    try:
        h = yt_seite("https://www.youtube.com/watch?hl=de&gl=DE&v=" + yt)
    except Gebremst:
        raise
    except Exception:
        return None            # nicht merken: vielleicht nur kurz keine Verbindung
    st = re.search(r'"playabilityStatus":\{"status":"([A-Z_]+)"', h)
    if not st or st.group(1) != "OK":
        merker[yt] = None
        return None
    ton = ""
    m = re.search(r'"captionTracks":(\[.*?\])', h)
    if m:
        try:
            spuren = json.loads(m.group(1))
        except ValueError:
            spuren = []
        auto = [s.get("languageCode") or "" for s in spuren if s.get("kind") == "asr"]
        hand = [s.get("languageCode") or "" for s in spuren if s.get("kind") != "asr"]
        if auto:
            ton = auto[0]
        elif hand and not any(x.startswith("de") for x in hand):
            ton = hand[0]
    text = []
    v = h.find('"videoDetails":{')
    teil = h[v:v + 30000] if v >= 0 else ""
    for feld in ("title", "author", "shortDescription"):
        m = re.search('"' + feld + r'":"((?:[^"\\]|\\.)*)"', teil)
        if m:
            try:
                text.append(json.loads('"' + m.group(1) + '"'))
            except ValueError:
                pass
    m = re.search(r'"keywords":(\[.*?\])', teil)
    if m:
        try:
            text.extend(json.loads(m.group(1)))
        except ValueError:
            pass
    merker[yt] = {"ton": ton.split("-")[0], "text": normal(" | ".join(text))}
    return merker[yt]


def yt_ton(yt, merker):
    i = yt_info(yt, merker)
    return i["ton"] if i else None


def kinocheck(tmdb, sprache):
    out = []
    try:
        j = web("https://api.kinocheck.de/movies?" + q(tmdb_id=tmdb, language=sprache, categories="Trailer"))
    except Exception:
        return out
    if not isinstance(j, dict):
        return out
    kand = []
    if isinstance(j.get("trailer"), dict):
        kand.append(j["trailer"])
    kand.extend(x for x in (j.get("videos") or []) if isinstance(x, dict))
    for v in kand:
        yt = v.get("youtube_video_id") or ""
        kat = v.get("categories") or []
        if not yt or (kat and "Trailer" not in kat):
            continue
        if v.get("language") and v.get("language") != sprache:
            continue
        out.append({"yt": yt, "t": v.get("title") or "", "q": "KinoCheck", "spr": sprache})
    return out


def normal(t):
    t = (t or "").lower().replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss").replace("&", " und ")
    t = "".join(c for c in unicodedata.normalize("NFD", t) if unicodedata.category(c) != "Mn")
    return re.sub(r"\s+", " ", re.sub(r"[^a-z0-9 ]", " ", t)).strip()


NICHT_TRAILER = re.compile(r"reaction|review|kritik|explained|breakdown|fan ?made|fan ?film|fan ?trailer|home ?made|selbst ?gemacht|parod|re ?cut|"
                           r"concept|\bending\b|ende erkl|recap|interview|behind|making of|\bclips?\b|featurette|scene|szene|fahrschul|"
                           r"gameplay|\bspiel ?trailer|\bgame ?trailer|hoerbuch|hoerspiel|staffel|season \d|episode", re.I)
FUELLWORT = set("the a an der die das den dem des ein eine einer of and und in on to zu im am von vom mit for fuer la le les il lo el de du".split())
ALLERWELT = set("seiner seinem seinen seines einem einer einen eines werden wurden koennen koennte muessen musste sollen wollen gegen zwischen "
                "waehrend nachdem jedoch wieder gemeinsam anderen andere dieser dieses diesem diesen welche welcher beginnt findet kommen "
                "machen trailer deutsch german offiziell schnell schliesslich allerdings zusammen niemand jemand gerade".split())


# Wörter, die in jedem Trailer-Titel stehen können und nichts über den Film sagen
TITELWORT = set("trailer teaser deutsch deutscher deutsche german germany official offizieller offiziell offizielle original clip hd full "
                "fullhd uhd hq 2k 4k 1080p 720p dvd blu ray bluray bd vod kino kinotrailer filmtrailer germantrailer film movie filme movies ab "
                "jetzt auf im in am um zum zur zuhause und oder mit nach von vom der die das den dem des ein eine the an of and to on for ov omu "
                "engl english englisch exklusiv exclusive netflix prime video amazon disney plus sky wow hbo paramount digital erhaeltlich "
                "streamen streaming stream start kinostart heute neu neue neuer new now out coming soon ger fsk uncut thriller horror action "
                "komoedie drama western fantasy abenteuer krimi scifi sci fi science fiction cinema tv vhs realverfilmung remastered teil part "
                "filmtipp kostenlos www com net".split())
MONATE = ("januar|februar|maerz|april|mai|juni|juli|august|september|oktober|november|dezember|january|february|march|may|june|july|october|"
          "december|jan|feb|mar|apr|jun|jul|aug|sep|sept|okt|oct|nov|dez|dec")
DATUM = re.compile(r"\b(?:\d{1,2} \d{1,2}|(?:\d{1,2} )?(?:" + MONATE + r")(?: \d{1,2})?) (?:19|20)\d\d\b")
BELEG = 2        # Stand der Regeln unten. Einträge mit älterem Stand sieht der nächste Lauf nochmal an.


def jahre_in(text):
    """Jahreszahlen, aber nicht die aus einem Datum: „ab 6.11.2026 streamen“ sagt nichts darüber, von wann der Film ist
    (so kam ein ganz anderer „The Protector“ von 2025 zu „Protector“ von 2026)."""
    return [int(x) for x in re.findall(r"\b(?:19|20)\d\d\b", DATUM.sub(" ", normal(text)))]


def _filmnamen(e):
    return [x for x in [e.get("Name"), e.get("OriginalTitle")] if x]


def fremde_worte(titel, e, menschen=()):
    """Wörter im Videotitel, die beim Film nirgends vorkommen – z. B. „Home Invasion – Der Feind in meinem Haus“ ist ein anderer
    Film als „Home Invasion“."""
    kennt = set(normal(" ".join(_filmnamen(e) + [e.get("Overview") or ""] + list(menschen))).split())
    return [w for w in normal(titel).split() if len(w) > 2 and not w.isdigit() and w not in TITELWORT and w not in kennt]


def _titeljahre(titel, e):
    eigene = set(jahre_in(" ".join(_filmnamen(e))))          # „2001 Maniacs“, „Blade Runner 2049“
    return [x for x in jahre_in(titel) if x not in eigene]


def name_punkte(titel, e):
    """Wie sicher gehört ein Video mit diesem Titel zum Film? 0 = gar nicht (Filmname steht nicht drin, falsches Jahr oder kein
    Trailer), ab 3 reicht der Titel allein. Je mehr eindeutige Wörter der Name hat, desto sicherer; „Justin“ (vorderer
    Teil von „Justin – völlig verrittert!“) passt auch auf „RUNNER RUNNER | 2013 Justin Timberlake“ und braucht einen Beleg."""
    nt = normal(titel)
    pad = " " + nt + " "
    jahr = int(e.get("ProductionYear") or 0)
    jahre = _titeljahre(titel, e)
    if jahre and jahr and all(abs(x - jahr) > 1 for x in jahre):
        return 0
    punkte = 0
    for n in _filmnamen(e):
        for i, teil in enumerate([n] + re.split(r"\s+[-–:]\s+|:\s*", n)[:1]):
            nn = normal(teil)
            if len(nn) < 3 or (" " + nn + " ") not in pad or NICHT_TRAILER.search(pad.replace(" " + nn + " ", " ")):
                continue
            w = len([x for x in nn.split() if x not in FUELLWORT]) or 0.5
            punkte = max(punkte, min(3, w) if i == 0 or nn == normal(n) else min(2, w) - 0.5)
    if punkte and jahre and jahr:
        punkte += 1 if jahr in jahre else 0.5
    return punkte


def _ganzer_name(titel, e):
    pad = " " + normal(titel) + " "
    return any(len(normal(n)) >= 3 and " " + normal(n) + " " in pad for n in _filmnamen(e))


_menschen = {}


def gehoert_dazu(k, text, e, key):
    """Beleg aus der Beschreibung des Videos: jemand aus dem Film (Darsteller, Regie), beim ganzen Filmnamen auch das genaue
    Jahr, oder ein gutes Stück der Handlung. True = passt, None = nichts Genaues (kurze Beschreibung, nichts spricht dagegen,
    auch kein fremdes Wort im Titel), False = wohl ein anderer Film. Am 23.12.2026 an 55 Trailern geprüft, z. B. „Black Box“ (2020) gegen den von 2021 und
    „Hunting Season“ (2013) gegen den von 2026."""
    if e["Id"] not in _menschen:
        d = anfrage("/Items?" + q(ids=e["Id"], fields="People"), key) or {}
        p = ((d.get("Items") or [{}])[0].get("People")) or []
        l = [x.get("Name") for x in p if x.get("Type") == "Actor"][:12] + [x.get("Name") for x in p if x.get("Type") == "Director"]
        _menschen[e["Id"]] = [n for n in (normal(x) for x in l if x) if " " in n or len(n) >= 4]
    t = " " + text + " "
    if any(" " + n + " " in t for n in _menschen[e["Id"]]):
        return True
    ganz, jahr, jahre, imtitel = _ganzer_name(k.get("t"), e), e.get("ProductionYear"), jahre_in(text), _titeljahre(k.get("t"), e)
    if ganz and jahr in jahre and (not imtitel or jahr in imtitel):
        return True
    worte = set(x for x in normal(e.get("Overview")).split() if len(x) >= 6 and x not in ALLERWELT)
    da = sum(1 for x in worte if " " + x + " " in t)
    if da >= 6 and da >= len(worte) * 0.3:
        return True
    if ganz and k.get("punkte", name_punkte(k.get("t"), e)) >= 2 and len(text.split()) < 45 and not jahre \
            and not fremde_worte(k.get("t"), e, _menschen[e["Id"]]):
        return None
    return False


def yt_suche(suche):
    """YouTube-Suche ohne Schlüssel (Ergebnisseite lesen). Liste {yt, t, sek}."""
    try:
        html = yt_seite("https://www.youtube.com/results?" + q(search_query=suche, hl="de", gl="DE"))
    except Gebremst:
        raise
    except Exception:
        return []
    out = []
    for m in re.finditer(r'"videoRenderer":\{"videoId":"([A-Za-z0-9_-]{11})"(.{0,4000}?)"lengthText":\{.{0,300}?"simpleText":"([0-9:]+)"', html):
        if '"videoRenderer"' in m.group(2):
            continue
        tm = re.search(r'"title":\{"runs":\[\{"text":"((?:[^"\\]|\\.)*)"', m.group(2))
        titel = json.loads('"' + tm.group(1) + '"') if tm else ""
        teile = [int(x) for x in m.group(3).split(":")]
        sek = 0
        for x in teile:
            sek = sek * 60 + x
        out.append({"yt": m.group(1), "t": titel, "sek": sek})
    return out


def youtube_kandidaten(e, nur_deutsch=False):
    namen = _filmnamen(e)
    jahr = e.get("ProductionYear") or ""
    l, gesehen = [], set()
    fragen = [("{} {} Trailer Deutsch".format(namen[0], jahr), "de")]
    if len(namen) > 1 and normal(namen[1]) != normal(namen[0]):
        fragen.append(("{} {} Trailer Deutsch German".format(namen[1], jahr), "de"))      # „The Forger“ statt „Der Auftrag“
    if nur_deutsch is False:
        fragen.append(("{} {} official trailer".format(namen[-1], jahr), "en"))
    for suche, spr in fragen:
        for v in yt_suche(suche)[:10]:
            t = v["t"]
            nt = normal(t)
            if v["yt"] in gesehen or v["sek"] > 300 or v["sek"] < 30 or ("trailer" not in nt and "teaser" not in nt):
                continue
            p = name_punkte(t, e)
            if not p:
                continue
            gesehen.add(v["yt"])
            l.append({"yt": v["yt"], "t": t, "q": "YouTube-Suche", "spr": "de" if DEUTSCH.search(t) else spr, "punkte": p})
    l.sort(key=lambda x: -min(3, x["punkte"]))          # die eindeutigen zuerst (sonst bleibt die Reihenfolge von YouTube)
    return l


def kandidaten(e, eigen):
    ids = e.get("ProviderIds") or {}
    tmdb = ids.get("Tmdb") or ids.get("tmdb") or ""
    l = []
    x = eigen.get(e["Id"]) or (eigen.get("tmdb:" + tmdb) if tmdb else None)
    if x:
        if x.get("keiner"):
            return None
        l.append({"yt": x.get("yt", ""), "t": x.get("t", ""), "q": "eigen", "spr": x.get("spr", "de"), "fest": True})
    if tmdb:
        l.extend(kinocheck(tmdb, "de"))
    jf = []
    for t in e.get("RemoteTrailers") or []:
        m = YT.search(t.get("Url") or "")
        if m:
            name = t.get("Name") or ""
            jf.append({"yt": m.group(1), "t": name, "q": "Jellyfin", "spr": "de" if DEUTSCH.search(name) else "en"})
    l.extend(x for x in jf if x["spr"] == "de")
    if tmdb:
        l.extend(kinocheck(tmdb, "en"))
    l.extend(x for x in jf if x["spr"] != "de")
    return l          # die YouTube-Suche kommt erst dazu, wenn hier nichts Deutsches dabei ist (_trailer_suchen)


def rang(k, i):
    # eigene Wahl zuerst, dann deutscher Ton ohne Untertitel, dann Original ohne Untertitel, ganz hinten OmU/Untertitel
    if k.get("fest"):
        return (0, i)
    unter = 1 if UNTERTITEL.search(k.get("t") or "") else 0
    return (1 + unter * 2 + (0 if k.get("spr") == "de" else 1), i)


def sicher_deutsch(k):
    """Deutsch ohne Nachsehen: KinoCheck nennt die Sprache selbst, und „Trailer German Deutsch“ im Titel stimmt immer."""
    t = k.get("t") or ""
    return not UNTERTITEL.search(t) and ((k.get("q") == "KinoCheck" and k.get("spr") == "de") or bool(DEUTSCH_SICHER.search(t)))


def _trailer_suchen(e, eigen, merker, toene, key):
    """Bester Trailer: der erste mit deutschem Ton. Gibt es keinen, der beste andere. None = gar keiner."""
    l = kandidaten(e, eigen)
    if l is None:
        return None
    ersatz, vielleicht, dran = None, None, set()

    def durch(liste, hoechstens):
        nonlocal ersatz, vielleicht
        n = 0
        for k in sorted(liste, key=lambda x: rang(x, liste.index(x))):
            yt = k.get("yt")
            if not yt or yt in dran:
                continue
            dran.add(yt)
            if k.get("fest"):
                return dict(k, ton="de")
            if n >= hoechstens:
                break
            if yt_pruefen(yt, merker) is False:
                continue
            n += 1
            if k.get("punkte", 9) < 3:          # YouTube-Suche mit mehrdeutigem Titel: Beleg in der Beschreibung verlangen
                i = yt_info(yt, toene)
                passt = gehoert_dazu(k, i["text"], e, key) if i else False
                if passt is None and vielleicht is None and (i["ton"] == "de" or (not i["ton"] and sicher_deutsch(k))):
                    vielleicht = dict(k, ton="de")
                if not passt:
                    continue
                if i["ton"] not in ("", "de") and not sicher_deutsch(k):
                    ersatz = ersatz or dict(k, ton=i["ton"])
                    continue
            if sicher_deutsch(k):
                return dict(k, ton="de")
            ton = yt_ton(yt, toene)
            if ton == "de":
                return dict(k, ton="de")
            if ersatz is None and ton is not None:
                ersatz = dict(k, ton=ton or "?")
        return None

    # was sicher deutsch ist, zuerst – dafür braucht es keine YouTube-Seite
    bester = durch([k for k in l if k.get("fest") or sicher_deutsch(k)], 6) or durch(l, 4)
    if not bester:
        weitere = youtube_kandidaten(e, nur_deutsch=ersatz is not None)
        bester = durch([k for k in weitere if sicher_deutsch(k)], 4) or durch(weitere, 3)
    return bester or vielleicht or ersatz


def befehl_trailer(alle=False, still=False, ohne_neu=False, suche_neu=False, max_neu=None, pruefen=False):
    """Trailer-Liste. Seit 23.12.2026 zählt der gesprochene Ton (Feld „ton“): Einträge ohne geprüften Ton und Filme, die
    inzwischen anders heißen (neu zugeordnet), kommen nochmal dran, Filme ohne deutschen Trailer alle 14 Tage.
    --pruefen: alles auf einmal statt höchstens max_neu je Lauf."""
    # läuft schon einer (z. B. von Hand im File editor)? Beide würden dieselbe Datei schreiben – dann lieber auslassen.
    if os.path.exists(TRAILER_LAUF) and time.time() - os.path.getmtime(TRAILER_LAUF) < 300:
        if not still:
            print("Trailer-Suche läuft schon – übersprungen")
        return "läuft schon"
    try:
        return _trailer_lauf(alle, still, ohne_neu, suche_neu, max_neu, pruefen)
    finally:
        try:
            os.remove(TRAILER_LAUF)
        except OSError:
            pass


def _trailer_lauf(alle, still, ohne_neu, suche_neu, max_neu, pruefen):
    key = schluessel()
    user = [u for u in anfrage("/Users", key) if u["Policy"]["IsAdministrator"]][0]["Id"]
    filme = filme_holen(key, user)
    eigen = lesen(TRAILER_EIGEN)
    alt = lesen(TRAILER_ZIEL).get("filme") or {}
    merker, toene, neu, weg, gezaehlt = {}, {}, {}, set(), {"neu": 0, "ohne": 0, "geprueft": 0}
    jetzt = int(time.time())
    dran = []
    for e in filme:
        a = alt.get(e["Id"])
        tm = str((e.get("ProviderIds") or {}).get("Tmdb", ""))
        fest = eigen.get(e["Id"]) or eigen.get("tmdb:" + tm)
        gleich = a and (str(a.get("tmdb") or tm) == tm) and (a.get("tmdb") or a.get("name") == e.get("Name"))
        if a and gleich and not alle and not fest:
            alter = jetzt - a.get("z", 0)
            if a.get("yt") and not a.get("ton") and sicher_deutsch(a):
                a["ton"] = "de"
            if a.get("q") == "YouTube-Suche" and a.get("beleg") != BELEG:
                if name_punkte(a.get("t"), e) >= 3:
                    a["beleg"] = BELEG
                else:                         # nach älteren Regeln gewählt: nochmal ansehen, ob das der richtige Film ist
                    neu[e["Id"]] = a
                    dran.append(e)
                    continue
            if a.get("ton") == "de" or (a.get("yt") and a.get("ton") and alter < 14 * 86400 and not suche_neu):
                neu[e["Id"]] = a
                continue
            if not a.get("yt") and not ohne_neu and alter < 7 * 86400 and not pruefen and not suche_neu:
                neu[e["Id"]] = a
                continue
        if a:
            neu[e["Id"]] = a          # bleibt stehen, bis etwas Besseres gefunden ist
        dran.append(e)
    # neue Filme und solche ohne Trailer zuerst, dann der Rest
    dran.sort(key=lambda e: (1 if (alt.get(e["Id"]) or {}).get("yt") else 0))
    if max_neu is not None and not pruefen:
        dran = dran[:max_neu]

    def eins(e):
        a = alt.get(e["Id"]) or {}
        tm = str((e.get("ProviderIds") or {}).get("Tmdb", ""))
        gleich = a.get("yt") and (str(a.get("tmdb") or tm) == tm) and (a.get("tmdb") or a.get("name") == e.get("Name"))
        if gleich and not alle and a.get("q") == "YouTube-Suche" and a.get("beleg") != BELEG:
            i = yt_info(a["yt"], toene) if name_punkte(a.get("t"), e) else None
            if i and gehoert_dazu(a, i["text"], e, key) is not False:
                a["beleg"] = BELEG
                if a.get("ton") == "de":
                    return dict(a, tmdb=tm)
            else:
                weg.add(e["Id"])                          # gehört wohl zu einem anderen Film
                gleich = False
        if gleich and not alle and not a.get("ton") and not eigen.get(e["Id"]) and not eigen.get("tmdb:" + tm):
            ton = yt_ton(a["yt"], toene)
            if ton == "de":                               # der bisherige ist schon deutsch? Dann bleibt er
                return dict(a, ton="de", spr="de", tmdb=tm)
            if ton is None:
                weg.add(e["Id"])                          # Video gibt es nicht mehr
        b = _trailer_suchen(e, eigen, merker, toene, key)
        if b and b.get("yt"):
            r = {"yt": b["yt"], "t": b.get("t", ""), "q": b["q"], "spr": "de" if b.get("ton") == "de" else "en", "ton": b.get("ton", "?"),
                 "name": e.get("Name"), "tmdb": tm, "z": jetzt}
            if b["q"] == "YouTube-Suche":
                r["beleg"] = BELEG
            return r
        return {"yt": "", "keiner": True, "name": e.get("Name"), "j": e.get("ProductionYear"), "tmdb": tm, "z": jetzt}

    def sichern():
        ohne = sorted([v.get("name") or k for k, v in neu.items() if not v.get("yt")])
        fremd = sorted([v.get("name") or k for k, v in neu.items() if v.get("yt") and v.get("ton") and v.get("ton") != "de"])
        schreiben(TRAILER_ZIEL, {"stand": time.strftime("%Y-%m-%d %H:%M"), "hinweis": "kino_pflege.py trailer", "filme": neu, "ohne": ohne,
                                 "nicht_deutsch": fremd})
        return ohne, fremd

    for e in dran:
        with open(TRAILER_LAUF, "w") as f:
            f.write(time.strftime("%H:%M:%S"))
        try:
            r = eins(e)
        except Gebremst as ex:
            print("  angehalten: {} – der nächste Lauf macht weiter ({} offen)".format(ex, len(dran) - gezaehlt["geprueft"])) if not still else None
            break
        except Exception as ex:
            if not still:
                print("  Fehler {}: {}".format(e.get("Name"), str(ex)[:80]), flush=True)
            continue
        gezaehlt["geprueft"] += 1
        a = alt.get(e["Id"]) or {}
        if a.get("yt") and a.get("name") == e.get("Name") and r.get("ton") != "de" and e["Id"] not in weg:
            r = dict(a, ton=r.get("ton") or "?", tmdb=r["tmdb"], z=jetzt)      # nichts Deutsches gefunden: der alte bleibt
        neu[e["Id"]] = r
        if r.get("yt") != a.get("yt"):
            gezaehlt["neu"] += 1
            if not still:
                print("  {} [{}] -> {} ({}, {}) {}".format(e.get("Name"), a.get("ton") or a.get("spr") or "-", r.get("yt") or "keiner", r.get("ton"),
                                                         r.get("q"), (r.get("t") or "")[:70]), flush=True)
        if gezaehlt["geprueft"] % 5 == 0:
            sichern()
    ohne, fremd = sichern()
    if not still:
        print("Filme {}, geprüft {}, geändert {}, mit deutschem Trailer {}, andere Sprache {}, ohne {}".format(
            len(filme), gezaehlt["geprueft"], gezaehlt["neu"], sum(1 for v in neu.values() if v.get("ton") == "de"), len(fremd), len(ohne)))
        print("  nicht deutsch:", ", ".join(fremd))
        print("  ohne:", ", ".join(ohne))
    return len(ohne)


# ------------------------------------------------------------------ kategorien

def befehl_kategorien(los=False, still=False):
    regeln = lesen(KATEGORIEN)
    if not regeln:
        raise SystemExit("keine Regeln in " + KATEGORIEN)
    zuo = regeln.get("zuordnung") or {}
    aus = regeln.get("filme") or {}
    key = schluessel()
    user = [u for u in anfrage("/Users", key) if u["Policy"]["IsAdministrator"]][0]["Id"]
    filme = filme_holen(key, user)
    # Nur die Genre-Kategorien aus kategorien.json anfassen. Alle anderen Sammlungen in Jellyfin sind Filmreihen
    # (Star Wars, Eberhofer ... - seit 16.11.2026) und bleiben, wie sie sind; frueher haette dieser Abgleich sie geleert.
    samm = {s["name"]: s for s in sammlungen_holen(key, user) if s["name"] in set(zuo.values())}
    fehlt = sorted(set(zuo.values()) - set(samm))
    if fehlt:
        print("Sammlungen fehlen in Jellyfin (werden nicht angelegt):", ", ".join(fehlt))
    soll = {n: set() for n in samm}
    namen = {}
    for e in filme:
        namen[e["Id"]] = e.get("Name")
        k = {zuo[g] for g in (e.get("Genres") or []) if g in zuo}
        a = aus.get("tmdb:" + str((e.get("ProviderIds") or {}).get("Tmdb", ""))) or aus.get(e["Id"]) or {}
        k |= set(a.get("dazu") or [])
        k -= set(a.get("weg") or [])
        for n in k:
            if n in soll:
                soll[n].add(e["Id"])
    film_ids = set(namen)
    dazu_n = weg_n = 0
    zeilen = []
    for n, s in samm.items():
        ist = set(s["filme"]) & film_ids          # nur Filme anfassen (falls jemand Serien hineinlegt)
        dazu = sorted(soll[n] - ist, key=lambda i: namen[i] or "")
        weg = sorted(ist - soll[n], key=lambda i: namen[i] or "")
        if not dazu and not weg:
            continue
        zeilen.append("{}: +{} -{}".format(n, len(dazu), len(weg)))
        for i in dazu:
            zeilen.append("   + " + str(namen[i]))
        for i in weg:
            zeilen.append("   - " + str(namen[i]))
        dazu_n += len(dazu)
        weg_n += len(weg)
        if los:
            for i in range(0, len(dazu), 40):
                anfrage("/Collections/{}/Items?{}".format(s["id"], q(ids=",".join(dazu[i:i + 40]))), key, "POST")
            for i in range(0, len(weg), 40):
                anfrage("/Collections/{}/Items?{}".format(s["id"], q(ids=",".join(weg[i:i + 40]))), key, "DELETE")
    ohne = sorted(str(namen[i]) for i in film_ids if not any(i in s for s in soll.values()))
    if not still:
        print("\n".join(zeilen) if zeilen else "Alles passt schon.")
        print("{}: {} dazu, {} raus{}".format("Geändert" if los else "Vorschau", dazu_n, weg_n, "" if los else " (mit --los ausführen)"))
        if ohne:
            print("Ohne Kategorie:", ", ".join(ohne))
    return dazu_n, weg_n



# ------------------------------------------------------------------ logos

SPRACHE_RANG = {"de": 0, "en": 1, None: 2, "": 2}


def befehl_logos(los=False):
    """Logos, die als SVG oder sehr klein vorliegen, sehen am Fernseher verpixelt aus (Jellyfin rechnet SVG in der
    winzigen Grundgröße, z. B. 36x24, und die Apps ziehen das hoch). Für diese Filme ein großes PNG-Logo aus den
    Bildquellen von Jellyfin (TMDB, Fanart) holen. Ohne --los nur anzeigen."""
    key = schluessel()
    user = [u for u in anfrage("/Users", key) if u["Policy"]["IsAdministrator"]][0]["Id"]
    filme = filme_holen(key, user)
    schlecht, besser, ohne = 0, 0, []
    for e in filme:
        if not (e.get("ImageTags") or {}).get("Logo"):
            continue
        info = [x for x in (anfrage("/Items/{}/Images".format(e["Id"]), key) or []) if x.get("ImageType") == "Logo"]
        if not info:
            continue
        i = info[0]
        svg = (i.get("Path") or "").lower().endswith(".svg")
        if not svg and (i.get("Width") or 0) >= 400:
            continue
        schlecht += 1
        fern = anfrage("/Items/{}/RemoteImages?".format(e["Id"]) + q(type="Logo", includeAllLanguages="true"), key) or {}
        kand = [b for b in (fern.get("Images") or []) if b.get("Url") and not b["Url"].lower().endswith(".svg")
                and (b.get("Width") or 0) >= 400]
        kand.sort(key=lambda b: (SPRACHE_RANG.get(b.get("Language"), 3), -(b.get("Width") or 0)))
        if not kand:
            ohne.append("{} ({}x{}{})".format(e.get("Name"), i.get("Width"), i.get("Height"), ", svg" if svg else ""))
            continue
        b = kand[0]
        print("{}: {}x{}{} -> {}x{} {} {}".format(e.get("Name"), i.get("Width"), i.get("Height"), " svg" if svg else "",
                                                b.get("Width"), b.get("Height"), b.get("Language") or "-", b.get("ProviderName")))
        if los:
            anfrage("/Items/{}/RemoteImages/Download?".format(e["Id"]) + q(type="Logo", imageUrl=b["Url"]), key, "POST")
        besser += 1
    print("Logos verpixelt/klein: {}, {} {}".format(schlecht, "ersetzt" if los else "ersetzbar", besser))
    for x in ohne:
        print("  kein besseres gefunden:", x)



# ------------------------------------------------------------------ qualitaet (Tags „DVD“ und „Blu-ray“)

KINO_MITSCHNITT = re.compile(r"(?i)(^|[ ._\-\[(])(cam|hdcam|camrip|ts|hdts|telesync|tc|hdtc|telecine|scr|screener|dvdscr)([ ._\-\])]|$)")


HD_GUT = 0.14        # so viele Bit je Bildpunkt braucht ein 720p-Film, damit er als „Blu-ray“ durchgeht (x264: darunter sieht man Klötzchen)


def bilddaten(e):
    """Bit je Bildpunkt des Videos (aus Dateigröße und Laufzeit, die Tonspuren abgezogen; HEVC und AV1 brauchen weniger)."""
    m = (e.get("MediaSources") or [{}])[0]
    dauer = (e.get("RunTimeTicks") or m.get("RunTimeTicks") or 0) / 1e7
    if not m.get("Size") or not dauer:
        return 0
    ton, faktor = 0, 1.0
    for s in m.get("MediaStreams") or []:
        c = (s.get("Codec") or "").lower()
        if s.get("Type") == "Audio":
            ton += 1500000 if c in ("dts", "truehd", "flac", "pcm_s16le") else 450000 if c in ("ac3", "eac3") and (s.get("Channels") or 2) > 2 else 190000
        elif s.get("Type") == "Video" and c in ("hevc", "av1"):
            faktor = 1.6
    video = max(100000, m["Size"] * 8 / dauer - ton)
    return video * faktor / ((e.get("Width") or 1280) * (e.get("Height") or 720) * 24)


def befehl_qualitaet(los=False, still=False):
    """Jellyfin-Tags für die Qualitäts-Kacheln in Lukas Kino (seit 21.11.2026):
    „DVD“ (rote Kachel) für Dateien mit „ [DVD]“ im Namen, „Blu-ray“ (blaue Kachel) für alles ab Full HD
    (1080p und 4K) – außer DVDs und Kino-Mitschnitten (CAM, TS …). Die Reihe „Neu“ zeigt nur Filme mit „Blu-ray“.
    Seit 23.12.2026 (Wunsch Lukas) hat jeder Film ein Schild: 720p liegt zwischen DVD (576p) und Blu-ray (1080p). Stecken genug
    Bilddaten in der Datei (HD_GUT), heißt es „Blu-ray 720p“, sonst „DVD 720p“ – die Oberflächen zeigen davon nur „Blu-ray“ oder
    „DVD“, die Auflösung steht daneben. Eigene Tags, damit die Reihe „Neu“ wie bisher nur Filme ab 1080p zeigt.
    Ändert nur die Jellyfin-Datenbank, nichts auf der Platte. Ohne --los nur anzeigen."""
    key = schluessel()
    user = [u for u in anfrage("/Users", key) if u["Policy"]["IsAdministrator"]][0]["Id"]
    filme, start = [], 0
    while True:                                      # in Portionen, MediaSources sind groß
        teil = anfrage("/Items?" + q(userId=user, includeItemTypes="Movie", recursive="true", fields="Path,Tags,Width,Height,MediaSources",
                                     sortBy="SortName", startIndex=start, limit=150), key).get("Items") or []
        filme.extend(teil)
        start += len(teil)
        if len(teil) < 150:
            break
    eigen = ("DVD", "Blu-ray", "DVD 720p", "Blu-ray 720p", "Ripping-Station")
    n, zahl = 0, {t: 0 for t in eigen}
    for e in filme:
        pfad = e.get("Path") or ""
        datei = os.path.basename(pfad)
        tags = list(e.get("Tags") or [])
        w, h = e.get("Width") or 0, e.get("Height") or 0
        # selbst gerippt (seit 22.11.2026): Tag „Ripping-Station“, DVD erkennt man dort an der Auflösung (576p/480p)
        rip = "/Ripping-Station/" in pfad
        dvd = " [DVD]" in datei or (rip and 0 < h < 700 and w < 1100)
        bd = not dvd and (h >= 1000 or w >= 1900) and not KINO_MITSCHNITT.search(os.path.splitext(datei)[0])
        if not dvd and not bd:                       # Kino-Mitschnitte und alles unter 720p: DVD; 720p nach der Datenmenge
            hd = (h >= 700 or w >= 1200) and not KINO_MITSCHNITT.search(os.path.splitext(datei)[0])
            soll = ["Blu-ray 720p" if hd and bilddaten(e) >= HD_GUT else "DVD 720p" if hd else "DVD"]
        else:
            soll = ["DVD"] if dvd else ["Blu-ray"]
        soll += ["Ripping-Station"] if rip else []
        for t in soll:
            zahl[t] += 1
        if sorted(t for t in tags if t in eigen) == sorted(soll):
            continue
        n += 1
        if not still:
            print("  {} {}: {} -> {}".format("ändere" if los else "würde ändern", e.get("Name"),
                                             [t for t in tags if t in eigen] or "-", soll or "-"))
        if los:
            voll = anfrage("/Users/{}/Items/{}".format(user, e["Id"]), key)
            voll["Tags"] = [t for t in (voll.get("Tags") or []) if t not in eigen] + soll
            anfrage("/Items/{}".format(e["Id"]), key, "POST", voll)
    if not still:
        print("Qualität: {}, {} {}".format(", ".join("{} {}".format(z, t) for t, z in zahl.items()), n, "geändert" if los else "zu ändern"))
    return n


# ------------------------------------------------------------------ filmreihen

def befehl_filmreihen(los=False, still=False):
    """Filmreihen als Jellyfin-Sammlungen (seit 21.11.2026): jede TMDB-Filmreihe, von der mindestens 2 verschiedene
    Filme da sind (Star Wars, Mission: Impossible, Deadpool …), dazu „Marvel Cinematic Universe“ (Studio „Marvel
    Studios“, ab 2008). Name und Bilder holt Jellyfin selbst von TMDB (Fernsuche, kein eigener TMDB-Schlüssel).
    Legt nur an und fügt nur hinzu, nimmt nie etwas heraus. Die Genre-Kategorien bleiben unberührt."""
    genres = genre_namen()
    key = schluessel()
    user = [u for u in anfrage("/Users", key) if u["Policy"]["IsAdministrator"]][0]["Id"]
    filme = anfrage("/Items?" + q(userId=user, includeItemTypes="Movie", recursive="true",
                                  fields="ProviderIds,Studios,ProductionYear"), key).get("Items") or []
    gruppen = {}
    for e in filme:
        p = e.get("ProviderIds") or {}
        film = p.get("Tmdb") or e["Id"]
        if p.get("TmdbCollection"):
            g = gruppen.setdefault("c" + p["TmdbCollection"], {"tmdb": p["TmdbCollection"], "name": None, "ids": set(), "filme": set()})
            g["ids"].add(e["Id"])
            g["filme"].add(film)
        if (e.get("ProductionYear") or 0) >= 2008 and any((s.get("Name") or "") == "Marvel Studios" for s in (e.get("Studios") or [])):
            g = gruppen.setdefault("mcu", {"tmdb": None, "name": "Marvel Cinematic Universe", "ids": set(), "filme": set()})
            g["ids"].add(e["Id"])
            g["filme"].add(film)
    da = anfrage("/Items?" + q(userId=user, includeItemTypes="BoxSet", recursive="true", fields="ProviderIds"), key).get("Items") or []
    nach_tmdb = {(b.get("ProviderIds") or {}).get("Tmdb"): b for b in da if b.get("Name") not in genres}
    nach_name = {(b.get("Name") or "").lower(): b for b in da}
    neu_n = dazu_n = 0
    for g in sorted(gruppen.values(), key=lambda x: -len(x["filme"])):
        if len(g["filme"]) < 2:
            continue
        b = nach_tmdb.get(g["tmdb"]) if g["tmdb"] else None
        if not b and not g["name"]:
            r = anfrage("/Items/RemoteSearch/BoxSet", key, "POST",
                        {"SearchInfo": {"ProviderIds": {"Tmdb": g["tmdb"]}, "MetadataLanguage": "de", "MetadataCountryCode": "DE"}}) or []
            g["name"] = (r[0].get("Name") or "").strip() if r else ""
            if not g["name"]:
                if not still:
                    print("  ohne Namen bei TMDB, übersprungen: Reihe", g["tmdb"])
                continue
        if not b:
            # auch unter dem aufgeräumten Namen suchen (reihen benennt „Star Wars Filmreihe“ in „Star Wars“ um, 21.11.2026)
            b = nach_name.get(g["name"].lower()) or nach_name.get(reihen_name(g["name"]).lower())
        if b and b.get("Name") in genres:
            continue
        if b:
            ist = {x["Id"] for x in anfrage("/Items?" + q(userId=user, parentId=b["Id"]), key).get("Items") or []}
            dazu = sorted(g["ids"] - ist)
            if not dazu:
                continue
            dazu_n += len(dazu)
            if not still:
                print("  {}: +{}".format(b.get("Name"), len(dazu)))
            if los:
                anfrage("/Collections/{}/Items?{}".format(b["Id"], q(ids=",".join(dazu))), key, "POST")
            continue
        neu_n += 1
        if not still:
            print("  neu: {} ({} Filme)".format(g["name"], len(g["filme"])))
        if not los:
            continue
        c = anfrage("/Collections?" + q(name=g["name"], ids=",".join(sorted(g["ids"]))), key, "POST") or {}
        cid = c.get("Id")
        if cid and g["tmdb"]:
            # TMDB-Nummer eintragen, damit Jellyfin Poster, Hintergrund und Text der Reihe holt; Name bleibt fest
            voll = anfrage("/Users/{}/Items/{}".format(user, cid), key)
            voll["ProviderIds"] = dict(voll.get("ProviderIds") or {}, Tmdb=g["tmdb"])
            voll["LockedFields"] = sorted(set((voll.get("LockedFields") or []) + ["Name"]))
            anfrage("/Items/{}".format(cid), key, "POST", voll)
            anfrage("/Items/{}/Refresh?{}".format(cid, q(metadataRefreshMode="FullRefresh", imageRefreshMode="FullRefresh",
                                                          replaceAllMetadata="false", replaceAllImages="false")), key, "POST")
    if not still:
        print("Filmreihen: {} {}, {} Filme {}".format(neu_n, "neu angelegt" if los else "würden neu angelegt",
                                                       dazu_n, "hinzugefügt" if los else "würden hinzugefügt"))
    return neu_n, dazu_n


# ------------------------------------------------------------------ reihen (Kacheln und Reihenfolge der Filmreihen)

REIHEN_ZIEL = "/share/kino/reihen.json"
REIHEN_SZENEN = "/share/kino/reihen_szenen.json"   # {Sammlungs-Id: {"film": Film-Id, "url": TMDB-Bild}} – schon gesetzt
# Aus welchem Film das Bild der Sammlung kommt, wenn nicht aus dem ersten (Wünsche Lukas 21.11.2026). Schlüssel = Teil
# des Sammlungsnamens (klein), Wert = Anfänge der Filmtitel in der gewünschten Reihenfolge.
REIHEN_BILD_FILM = {
    "james bond": ["skyfall", "casino royale", "spectre", "keine zeit zu sterben", "no time to die", "ein quantum trost"],
    "unverbesserlich": ["minions", "ich - einfach unverbesserlich", "ich – einfach unverbesserlich", "ich einfach unverbesserlich"],
}
# schöne Namen für die Kacheln (sonst fällt nur „Filmreihe“/„Collection“ weg) – Wunsch Lukas 21.11.2026: sinnige Titel
REIHEN_NAMEN = {
    "spider-man (avengers)": "Spider-Man",
    "star trek: die kelvin-zeitachse": "Star Trek",
    "asterix und obelix (animation)": "Asterix & Obelix",
    "millennium (remake)": "Millennium – Neuverfilmung",
    "ich - einfach unverbesserlich": "Ich – Einfach unverbesserlich",
    "winnetou - der mythos lebt": "Winnetou – Der Mythos lebt",
}
EPISODE = re.compile(r"(?i)\bEpisode\s+([IVX]+|\d+)\b")
# Star-Wars-Filme, deren Titel keine Episode nennt (deutsch „Krieg der Sterne“ usw.), nach Originaltitel
SW_EPISODE = {"star wars": 4, "the empire strikes back": 5, "return of the jedi": 6, "the force awakens": 7,
              "the last jedi": 8, "the rise of skywalker": 9}


def _roemisch(t):
    if t.isdigit():
        return int(t)
    w = {"I": 1, "V": 5, "X": 10}
    t = t.upper()
    n = 0
    for i, ch in enumerate(t):
        v, nach = w.get(ch, 0), (w.get(t[i + 1], 0) if i + 1 < len(t) else 0)
        n += -v if v < nach else v
    return n


def reihen_name(n):
    k = re.sub(r"(?i)[\s-]*\b(Filmreihe|Collection|Sammlung)\b", "", n or "")
    k = re.sub(r"\s+", " ", k).replace(" :", ":").strip(" -–:")
    return REIHEN_NAMEN.get(k.lower(), k) or n


def _episode(f):
    for t in (f.get("Name") or "", f.get("OriginalTitle") or ""):
        m = EPISODE.search(t)
        if m:
            return _roemisch(m.group(1))
    o = (f.get("OriginalTitle") or "").strip().lower()
    o2 = o[len("star wars: "):] if o.startswith("star wars: ") else o
    return SW_EPISODE.get(o, SW_EPISODE.get(o2)) if "star wars" in o or o2 in SW_EPISODE else None


def reihen_ordnung(filme):
    """Reihenfolge in einer Filmreihe: nach Episode (Star Wars I, II, III …), sonst nach Erscheinen.
    Filme ohne Episode kommen hinter die letzte Episode, die vor ihnen erschienen ist."""
    def datum(f):
        return f.get("PremiereDate") or "{:04d}".format(f.get("ProductionYear") or 9999)
    ep = {f["Id"]: _episode(f) for f in filme}
    if not any(v is not None for v in ep.values()):
        return sorted(filme, key=datum)

    def schl(f):
        e = ep[f["Id"]]
        if e is None:
            frueher = [ep[g["Id"]] for g in filme if ep[g["Id"]] is not None and datum(g) <= datum(f)]
            e = (max(frueher) if frueher else 0) + 0.5
        return (e, datum(f))
    return sorted(filme, key=schl)


def _bild_film(schoen, ordnung):
    """Film, aus dem das Bild der Sammlung kommt: laut REIHEN_BILD_FILM, sonst der erste der Reihe."""
    for teil, titel in REIHEN_BILD_FILM.items():
        if teil in schoen.lower():
            for t in titel:
                for f in ordnung:
                    if any((f.get(x) or "").lower().startswith(t) for x in ("Name", "OriginalTitle")):
                        return f
    return ordnung[0]


def _szene_suchen(film, key):
    """Bestes Szenenbild ohne Schrift (TMDB/Fanart, Sprache leer), mindestens 1280 breit, nach Bewertung."""
    fern = anfrage("/Items/{}/RemoteImages?".format(film["Id"]) + q(type="Backdrop", includeAllLanguages="true"), key) or {}
    kand = [b for b in (fern.get("Images") or []) if b.get("Url") and (b.get("Width") or 0) >= 1280
            and b.get("Language") in (None, "")]
    kand.sort(key=lambda b: (-(b.get("CommunityRating") or 0), -(b.get("VoteCount") or 0), -(b.get("Width") or 0)))
    return kand[0] if kand else None


def befehl_reihen(los=False, still=False):
    """Seit 21.11.2026: für jede Filmreihe (keine Genre-Kategorie) Name aufräumen (Jellyfin, gesperrt), Reihenfolge der
    Filme und ein schlichtes Szenenbild nach /share/kino/reihen.json – daraus bauen TCL und LG die Sammlungs-Kacheln.
    Das Szenenbild (ohne Schrift, vom ersten Film bzw. laut REIHEN_BILD_FILM) wird einmal als Hintergrund an der
    Sammlung in Jellyfin abgelegt (wie „Bild wählen“ in Jellyfin) und in REIHEN_SZENEN gemerkt. Ohne --los nur anzeigen."""
    genres = genre_namen()
    key = schluessel()
    user = [u for u in anfrage("/Users", key) if u["Policy"]["IsAdministrator"]][0]["Id"]
    da = anfrage("/Items?" + q(userId=user, includeItemTypes="BoxSet", recursive="true", fields="BackdropImageTags"),
                 key).get("Items") or []
    daten, umbenannt, neu_bild = {}, 0, 0
    szenen = lesen(REIHEN_SZENEN)
    alt = (lesen(REIHEN_ZIEL).get("reihen") or {})
    for b in da:
        if b.get("Name") in genres:
            continue
        kinder = anfrage("/Items?" + q(userId=user, parentId=b["Id"],
                                       fields="OriginalTitle,PremiereDate,PrimaryImageAspectRatio,BackdropImageTags"),
                         key).get("Items") or []
        kinder = [f for f in kinder if f.get("Type") == "Movie"]
        if not kinder:
            continue
        ordnung = reihen_ordnung(kinder)
        bild = next((f for f in ordnung if (f.get("ImageTags") or {}).get("Primary")
                     and (f.get("PrimaryImageAspectRatio") or 1) < 1), None)
        schoen = reihen_name(b["Name"])
        d = {"name": schoen, "filme": [f["Id"] for f in ordnung], "n": len(ordnung),
             "bild": {"id": bild["Id"], "tag": bild["ImageTags"]["Primary"]} if bild else None}
        if "fokus" in (alt.get(b["Id"]) or {}):
            d["fokus"] = alt[b["Id"]]["fokus"]
        quelle = _bild_film(schoen, ordnung)
        tags = b.get("BackdropImageTags") or []
        s = szenen.get(b["Id"]) or {}
        if s.get("film") == quelle["Id"] and tags:
            d["szene"] = {"id": b["Id"], "tag": tags[0]}
        else:
            best = None
            try:
                best = _szene_suchen(quelle, key)
            except Exception as ex:
                print("  Bildsuche {}: {}".format(schoen, ex))
            if not still:
                print("  Bild {}: {} {}".format(schoen, quelle.get("Name"),
                                                 "{}x{} {}".format(best.get("Width"), best.get("Height"), best.get("ProviderName"))
                                                 if best else "– kein Bild ohne Schrift, nehme den Hintergrund des Films"))
            if best and los:
                try:
                    for _ in tags:   # alte Hintergründe der Sammlung weg, damit unser Bild an Stelle 0 steht
                        anfrage("/Items/{}/Images/Backdrop/0".format(b["Id"]), key, "DELETE")
                    anfrage("/Items/{}/RemoteImages/Download?".format(b["Id"]) + q(type="Backdrop", imageUrl=best["Url"]), key, "POST")
                    neu = anfrage("/Users/{}/Items/{}".format(user, b["Id"]), key)
                    nt = neu.get("BackdropImageTags") or []
                    if nt:
                        d["szene"] = {"id": b["Id"], "tag": nt[0]}
                        szenen[b["Id"]] = {"film": quelle["Id"], "url": best["Url"]}
                        neu_bild += 1
                except Exception as ex:
                    print("  Bild ablegen {}: {}".format(schoen, ex))
            if "szene" not in d:
                ft = quelle.get("BackdropImageTags") or []
                if ft:
                    d["szene"] = {"id": quelle["Id"], "tag": ft[0]}
        daten[b["Id"]] = d
        if not still:
            print("  {} -> {} | {}".format(b["Name"], schoen, " · ".join(f.get("Name") for f in ordnung)))
        if schoen != b["Name"]:
            umbenannt += 1
            if los:
                voll = anfrage("/Users/{}/Items/{}".format(user, b["Id"]), key)
                voll["Name"] = schoen
                voll["LockedFields"] = sorted(set((voll.get("LockedFields") or []) + ["Name"]))
                anfrage("/Items/{}".format(b["Id"]), key, "POST", voll)
    if los:
        schreiben(REIHEN_SZENEN, szenen)
        schreiben(REIHEN_ZIEL, {"stand": time.strftime("%Y-%m-%d %H:%M"), "hinweis": "kino_pflege.py reihen", "reihen": daten})
    if not still:
        print("Reihen: {} Filmreihen, {} Namen {}, {} neue Bilder".format(len(daten), umbenannt,
                                                                          "geändert" if los else "zu ändern", neu_bild))
    return len(daten)



# ------------------------------------------------------------------ lücken (Beschreibung, Hintergrund, Poster)

def befehl_luecken(los=False, still=False):
    """Seit 21.11.2026: Filme ohne Beschreibung bekommen den Text von TMDB (deutsch, sonst englisch) über die
    Jellyfin-Fernsuche. Filme ohne Hintergrundbild bekommen das größte von TMDB/Fanart (am liebsten ohne Schrift).
    Hat ein Film statt eines Posters nur ein querformatiges Standbild aus dem Film (so macht es Jellyfin, wenn TMDB
    kein Poster hat), wird es gegen ein echtes Poster getauscht, falls es eins gibt. Ohne --los nur anzeigen."""
    key = schluessel()
    user = [u for u in anfrage("/Users", key) if u["Policy"]["IsAdministrator"]][0]["Id"]
    filme = anfrage("/Items?" + q(userId=user, includeItemTypes="Movie", recursive="true",
                                  fields="Overview,ProviderIds,BackdropImageTags,PrimaryImageAspectRatio"), key).get("Items") or []
    n_text = n_hg = n_poster = 0
    rest = []
    for e in filme:
        name = e.get("Name")
        tmdb = (e.get("ProviderIds") or {}).get("Tmdb")
        if not (e.get("Overview") or "").strip() and tmdb:
            txt, spr = "", ""
            for spr, land in (("de", "DE"), ("en", "US")):
                r = anfrage("/Items/RemoteSearch/Movie", key, "POST",
                            {"SearchInfo": {"ProviderIds": {"Tmdb": tmdb}, "MetadataLanguage": spr, "MetadataCountryCode": land}}) or []
                txt = ((r[0].get("Overview") if r else "") or "").strip()
                if txt:
                    break
            if txt:
                n_text += 1
                if not still:
                    print("  Beschreibung ({}): {}".format(spr, name))
                if los:
                    voll = anfrage("/Users/{}/Items/{}".format(user, e["Id"]), key)
                    voll["Overview"] = txt
                    anfrage("/Items/{}".format(e["Id"]), key, "POST", voll)
            else:
                rest.append("{} (keine Beschreibung bei TMDB)".format(name))
        for typ, fehlt, mind in (("Backdrop", not e.get("BackdropImageTags"), 1280),
                                 ("Primary", (e.get("PrimaryImageAspectRatio") or 0) > 1.0, 500)):
            if not fehlt:
                continue
            fern = anfrage("/Items/{}/RemoteImages?".format(e["Id"]) + q(type=typ, includeAllLanguages="true"), key) or {}
            kand = [b for b in (fern.get("Images") or []) if b.get("Url") and (b.get("Width") or 0) >= mind]
            if typ == "Backdrop":
                kand.sort(key=lambda b: (b.get("Language") not in (None, ""), -(b.get("Width") or 0)))
            else:
                kand = [b for b in kand if (b.get("Height") or 0) > (b.get("Width") or 0)]
                kand.sort(key=lambda b: (SPRACHE_RANG.get(b.get("Language"), 3), -(b.get("Height") or 0)))
            if not kand:
                rest.append("{} (kein {} gefunden)".format(name, "Hintergrund" if typ == "Backdrop" else "Poster"))
                continue
            if typ == "Backdrop":
                n_hg += 1
            else:
                n_poster += 1
            if not still:
                print("  {}: {} {}x{} {}".format("Hintergrund" if typ == "Backdrop" else "Poster", name,
                                                 kand[0].get("Width"), kand[0].get("Height"), kand[0].get("ProviderName")))
            if los:
                anfrage("/Items/{}/RemoteImages/Download?".format(e["Id"]) + q(type=typ, imageUrl=kand[0]["Url"]), key, "POST")
    n_scharf = _hintergruende_schaerfen(filme, key, los, still)
    if not still:
        print("Lücken: {} Beschreibungen, {} Hintergründe, {} Poster, {} unscharfe Hintergründe {}".format(
            n_text, n_hg, n_poster, n_scharf, "ergänzt" if los else "ergänzbar"))
        for x in rest:
            print("  offen:", x)
    return n_text + n_hg + n_poster + n_scharf


ALTE_HINTERGRUENDE = "/media/Filme4/Kino/_Pruefen/Hintergruende_alt"


def _hintergruende(film, key):
    return [b for b in (anfrage("/Items/{}/Images".format(film), key) or []) if b.get("ImageType") == "Backdrop"]


def hintergrund_allein(film, soll, key, name=""):
    """Nur den Hintergrund mit soll = (Breite, Dateigröße) behalten. Hat ein Film mehrere, merkt sich Jellyfin die
    Reihenfolge nicht (nach einer Weile steht wieder der alte vorn, festgestellt 23.12.2026). Die anderen werden vorher
    auf die 14-TB-Platte gesichert (ALTE_HINTERGRUENDE); ohne Platte passiert nichts. Gibt True zurück, wenn alles passt."""
    if not os.path.isdir(os.path.dirname(ALTE_HINTERGRUENDE)):
        return False
    os.makedirs(ALTE_HINTERGRUENDE, exist_ok=True)
    for _ in range(8):
        l = _hintergruende(film, key)
        if not any((b.get("Width"), b.get("Size")) == tuple(soll) for b in l):
            return False
        weg = [(n, b) for n, b in enumerate(l) if (b.get("Width"), b.get("Size")) != tuple(soll)]
        if not weg:
            return len(l) == 1 or all((b.get("Width"), b.get("Size")) == tuple(soll) for b in l)
        n, b = weg[-1]
        req = urllib.request.Request(S + "/Items/{}/Images/Backdrop/{}".format(film, n), headers={"Authorization": 'MediaBrowser Token="{}"'.format(key)})
        with urllib.request.urlopen(req, timeout=60) as r:
            roh = r.read()
        if len(roh) != b.get("Size"):
            return False              # nicht das erwartete Bild – lieber nichts wegnehmen
        ziel = os.path.join(ALTE_HINTERGRUENDE, "{}_{}_{}.jpg".format(film, b.get("Width"), b.get("Size")))
        if not os.path.exists(ziel):
            with open(ziel, "wb") as f:
                f.write(roh)
            with open(os.path.join(ALTE_HINTERGRUENDE, "liste.tsv"), "a", encoding="utf-8") as f:
                f.write("\t".join((time.strftime("%Y-%m-%d %H:%M"), film, name, os.path.basename(ziel))) + "\n")
        anfrage("/Items/{}/Images/Backdrop/{}".format(film, n), key, "DELETE")
    return False


def hintergrund_setzen(film, url, key, name=""):
    """Hintergrund eines Films gegen das Bild unter url (TMDB) tauschen; der alte wird gesichert."""
    alt = {(b.get("Width"), b.get("Size")) for b in _hintergruende(film, key)}
    anfrage("/Items/{}/RemoteImages/Download?".format(film) + q(type="Backdrop", imageUrl=url), key, "POST")
    neu = [(b.get("Width"), b.get("Size")) for b in _hintergruende(film, key) if (b.get("Width"), b.get("Size")) not in alt]
    return bool(neu) and hintergrund_allein(film, neu[0], key, name)


def _hintergruende_schaerfen(filme, key, los, still, hoechstens=40):
    """Hintergründe unter 1900 Pixel Breite wirken am großen Fernseher unscharf (Meldung Lukas 23.12.2026, z. B. Attraction
    mit 1280x720). Gibt es ein größeres Szenenbild ohne Schrift, wird getauscht. Gemerkt wird in hintergrund_geprueft.json:
    „fest“ = von Hand ausgesucht, bleibt; sonst wird ein Film ohne besseres Bild erst nach 60 Tagen nochmal geprüft."""
    merk_p = os.path.join(WERK, "hintergrund_geprueft.json")
    merk, n, jetzt = lesen(merk_p), 0, int(time.time())
    for e in filme:
        tag = (e.get("BackdropImageTags") or [""])[0]
        m = merk.get(e["Id"]) or {}
        if not tag or m.get("fest") or (m.get("tag") == tag and (m.get("w", 0) >= 1900 or jetzt - m.get("z", 0) < 60 * 86400)):
            continue
        da = _hintergruende(e["Id"], key)
        w = max([b.get("Width") or 0 for b in da] or [0])
        if da and w < 1900:
            if n >= hoechstens:
                continue
            fern = anfrage("/Items/{}/RemoteImages?".format(e["Id"]) + q(type="Backdrop", includeAllLanguages="true"), key) or {}
            kand = [b for b in (fern.get("Images") or []) if b.get("Url") and (b.get("Width") or 0) >= 1900 and not b.get("Language")]
            kand.sort(key=lambda b: (-(b.get("CommunityRating") or 0) * min(1, (b.get("VoteCount") or 0) / 4.0), -(b.get("Width") or 0)))
            if kand:
                n += 1
                if not still:
                    print("  schärfer: {} {} -> {}".format(e.get("Name"), w, kand[0].get("Width")))
                if los:
                    hintergrund_setzen(e["Id"], kand[0]["Url"], key, e.get("Name") or "")
                    continue          # der neue Stand wird beim nächsten Lauf gemerkt
        if los:
            merk[e["Id"]] = {"tag": tag, "w": w, "z": jetzt}
    if los:
        schreiben(merk_p, merk)
    return n


# ------------------------------------------------------------------ vorwaermen

WEBP = "image/webp,image/apng,image/*,*/*;q=0.8"   # so fragt der Browser der LG-Fernseher (bekommt WebP)


def _frei_mb():
    """Freier Arbeitsspeicher des Pi in MB (0, wenn nicht lesbar)."""
    try:
        with open("/proc/meminfo") as f:
            return int(re.search(r"MemAvailable:\s+(\d+)", f.read()).group(1)) // 1024
    except Exception:
        return 0


class _Schluss(Exception):
    """Vorwärmen für heute beenden – der nächste Lauf macht dort weiter."""


def befehl_vorwaermen(teil="alles", nur_neue=False, hoechstens=0, pause=0.4, mindestens_frei=600):
    """Alle Vorschaubilder einmal in genau den Größen anfragen, die die Fernseher benutzen. Jellyfin rechnet jedes Bild
    beim ersten Abruf aus dem Original klein und legt es in seinen Zwischenspeicher – danach kommt es sofort.
    TCL (ohne Accept, bekommt JPEG) und LG-Browser (WebP) bekommen je eine eigene Fassung.
    teil: alles, kategorien, filme, fotos oder ordner. hoechstens: so viele Abrufe je Lauf (0 = alle). Stand in vorwaermen_stand.json.

    Bewusst gemütlich (seit 23.12.2026): immer nur EIN Bild auf einmal mit einer kleinen Pause. Ein schneller Lauf hat
    Jellyfin an dem Abend den Arbeitsspeicher vollgeschrieben (4 GB für alles), der Pi hat Jellyfin beendet und neu
    gestartet. Darum: vor jedem Bild wird der freie Speicher geprüft, schaut jemand einen Film, wird gewartet, und bei
    Fehlern hintereinander ist für heute Schluss. Was fertig ist, wird sofort gemerkt (vorwaermen_erledigt.txt)."""
    # läuft schon ein Vorwärmen (auch aus dem anderen Container, z. B. von Hand im File editor)? Dann nicht doppelt.
    sp = os.path.join(WERK, "vorwaermen_stand.json")
    alt = lesen(sp)
    if alt and alt.get("phase") not in ("fertig", "morgen weiter") and time.time() - os.path.getmtime(sp) < 600:
        print("Vorwärmen läuft schon – übersprungen")
        return "läuft schon"
    key = schluessel()
    user = [u for u in anfrage("/Users", key) if u["Policy"]["IsAdministrator"]][0]["Id"]
    stand = {"phase": "start", "fertig": 0, "fehler": 0, "bytes": 0, "grund": ""}
    beginn = time.time()
    merk_pfad = os.path.join(WERK, "vorwaermen_erledigt.txt")
    gemerkt = set()
    try:
        with open(merk_pfad, encoding="utf-8") as f:
            gemerkt = set(z.strip() for z in f if z.strip())
    except Exception:
        pass
    dran = set()        # in diesem Lauf schon gemacht
    puffer = []         # fertig, aber noch nicht in der Merkliste gespeichert
    uhr = {"schaut": 0.0, "folge": 0}

    def melden():
        dauer = max(1, time.time() - beginn)
        schreiben(sp, {"phase": stand["phase"], "fertig": stand["fertig"], "fehler": stand["fehler"],
                       "mb": round(stand["bytes"] / 1e6), "pro_sekunde": round(stand["fertig"] / dauer, 1),
                       "minuten": round(dauer / 60), "grund": stand["grund"], "zeit": time.strftime("%H:%M")})

    def sichern():
        if puffer:
            with open(merk_pfad, "a", encoding="utf-8") as f:
                f.write("\n".join(puffer) + "\n")
            del puffer[:]
        melden()

    def jemand_schaut():
        try:
            return any(s.get("NowPlayingItem") and not (s.get("PlayState") or {}).get("IsPaused")
                       for s in (anfrage("/Sessions?activeWithinSeconds=180", key) or []))
        except Exception:
            return False

    def luft_holen():
        """Wartet, bis genug Speicher frei ist und niemand schaut. Dauert das zu lange: Schluss für heute."""
        seit = time.time()
        while True:
            knapp = _frei_mb() < mindestens_frei
            if not knapp and time.time() - uhr["schaut"] > 20:
                if jemand_schaut():
                    if time.time() - seit > 3 * 3600:
                        raise _Schluss("es schaut jemand")
                    melden()
                    time.sleep(60)
                    continue
                uhr["schaut"] = time.time()
            if not knapp:
                return
            if time.time() - seit > 900:
                raise _Schluss("Speicher knapp")
            melden()
            time.sleep(20)

    def dazu(pfad, arten=(None, WEBP)):
        if pfad in dran or (nur_neue and pfad in gemerkt):
            return
        dran.add(pfad)
        gut = True
        for accept in arten:
            if hoechstens and stand["fertig"] >= hoechstens:
                raise _Schluss("Tagesmenge erreicht")
            luft_holen()
            kopf = {"Authorization": 'MediaBrowser Token="{}"'.format(key)}
            if accept:
                kopf["Accept"] = accept
            try:
                with urllib.request.urlopen(urllib.request.Request(S + pfad, headers=kopf), timeout=120) as r:
                    stand["bytes"] += len(r.read())
                uhr["folge"] = 0
            except Exception as ex:
                gut = False
                stand["fehler"] += 1
                if getattr(ex, "code", None) not in (400, 404):      # ein kaputtes Bild ist kein Grund zum Aufhören
                    uhr["folge"] += 1
                    if uhr["folge"] >= 6:
                        raise _Schluss("Jellyfin antwortet nicht")
                    time.sleep(20)
            stand["fertig"] += 1
            time.sleep(pause)
        if gut and pfad not in gemerkt:
            gemerkt.add(pfad)
            puffer.append(pfad)
        if stand["fertig"] % 40 < len(arten):
            sichern()

    try:
        _vorwaermen_liste(teil, key, user, stand, dazu, melden, luft_holen)
        stand["phase"] = "fertig"
    except _Schluss as ex:
        stand["phase"], stand["grund"] = "morgen weiter", str(ex)
    sichern()
    text = "{} Abrufe, Fehler {}, {} MB, {} Minuten{}".format(
        stand["fertig"], stand["fehler"], round(stand["bytes"] / 1e6), round((time.time() - beginn) / 60),
        ", " + stand["grund"] if stand["grund"] else "")
    print("vorgewärmt:", text)
    return ("ok" if stand["phase"] == "fertig" else "morgen weiter: " + stand["grund"])


def _vorwaermen_liste(teil, key, user, stand, dazu, melden, luft_holen):
    """Welche Bilder die Fernseher in welcher Größe holen (dazu() fragt sie einzeln an)."""
    if teil in ("alles", "filme", "kategorien"):
        # zuerst die Bilder der 16 Kategorien (in bester Qualität, siehe Jellyfin.genreKachel) und die Kacheln der Filmreihen:
        # beides sieht man gleich beim Öffnen
        stand["phase"] = "kategorien"
        melden()
        genres = genre_namen()
        for e in anfrage("/Items?" + q(userId=user, includeItemTypes="BoxSet", recursive="true",
                                         fields="ImageTags,BackdropImageTags"), key).get("Items") or []:
            i, t, b = e["Id"], (e.get("ImageTags") or {}).get("Primary"), (e.get("BackdropImageTags") or [None])[0]
            if e.get("Name") in genres:
                if t:
                    dazu("/Items/{}/Images/Primary?fillHeight=588&quality=96&tag={}".format(i, t))
                if b:
                    dazu("/Items/{}/Images/Backdrop/0?fillWidth=1920&quality=96&tag={}".format(i, b))
                    dazu("/Items/{}/Images/Backdrop/0?fillWidth=1280&quality=96&tag={}".format(i, b), (WEBP,))
            elif b:
                dazu("/Items/{}/Images/Backdrop/0?fillHeight=400&quality=90&tag={}".format(i, b), (None,))      # Kachel am TCL
                dazu("/Items/{}/Images/Backdrop/0?fillHeight=440&quality=90&tag={}".format(i, b), (WEBP,))      # Kachel am LG
                dazu("/Items/{}/Images/Backdrop/0?fillWidth=1920&quality=85&tag={}".format(i, b))
                dazu("/Items/{}/Images/Backdrop/0?fillWidth=1280&quality=80&tag={}".format(i, b), (WEBP,))
    if teil in ("alles", "filme"):
        stand["phase"] = "filme"
        melden()
        for e in anfrage("/Items?" + q(userId=user, includeItemTypes="Movie,Series", recursive="true",
                                         fields="ImageTags,BackdropImageTags"), key).get("Items") or []:
            i, t, b = e["Id"], e.get("ImageTags") or {}, e.get("BackdropImageTags") or []
            if t.get("Primary"):
                dazu("/Items/{}/Images/Primary?fillHeight=330&quality=90&tag={}".format(i, t["Primary"]))
                if not b:
                    dazu("/Items/{}/Images/Primary?fillHeight=1080&quality=90&tag={}".format(i, t["Primary"]))
            if t.get("Logo"):
                dazu("/Items/{}/Images/Logo?fillHeight=220&quality=90&tag={}".format(i, t["Logo"]))
            if b:
                # am 23.12.2026 nachgemessen: TCL und LG der Eltern holen 1920/85, das leichte LG (Jonas) 1280/80
                dazu("/Items/{}/Images/Backdrop/0?fillWidth=1920&quality=85&tag={}".format(i, b[0]))
                dazu("/Items/{}/Images/Backdrop/0?fillWidth=1280&quality=80&tag={}".format(i, b[0]), (WEBP,))
    fotos = None
    if teil in ("alles", "fotos", "ordner"):
        for v in anfrage("/UserViews?" + q(userId=user), key).get("Items") or []:
            if v.get("CollectionType") in ("photos", "homevideos") and fotos is None:
                fotos = v["Id"]
    if fotos and teil in ("alles", "ordner"):
        # zuerst die Titelbilder der obersten Ordner (das sieht man beim Umschalten auf Fotos zuerst)
        stand["phase"] = "ordner"
        melden()
        wurzel = anfrage("/Items?" + q(userId=user, parentId=fotos, fields="ImageTags", enableUserData="false"),
                         key).get("Items") or []
        ebene = [o["Id"] for o in wurzel if o.get("IsFolder")]
        mit_fotos = teil == "alles"     # beim Durchgehen gleich alle Fotos für die Bilderwand mitnehmen
        if mit_fotos:
            for x in wurzel:
                tg = (x.get("ImageTags") or {}).get("Primary")
                if x.get("Type") == "Photo" and tg:
                    dazu("/Items/{}/Images/Primary?fillWidth=360&quality=85&tag={}".format(x["Id"], tg))
        gesehen = set()
        while ebene:
            naechste = []
            for oid in ebene:
                if oid in gesehen:
                    continue
                gesehen.add(oid)
                luft_holen()
                time.sleep(0.1)
                inhalt = (anfrage_sicher("/Items?" + q(userId=user, parentId=oid, fields="ImageTags",
                                                       enableUserData="false"), key, stand) or {}).get("Items") or []
                naechste.extend(x["Id"] for x in inhalt if x.get("IsFolder"))
                if mit_fotos:
                    for x in inhalt:
                        tg = (x.get("ImageTags") or {}).get("Primary")
                        if x.get("Type") == "Photo" and tg:
                            dazu("/Items/{}/Images/Primary?fillWidth=360&quality=85&tag={}".format(x["Id"], tg))
                a = [x for x in inhalt if x.get("Type") == "Photo" and (x.get("ImageTags") or {}).get("Primary")][:1]
                if not a:
                    a = (anfrage_sicher("/Items?" + q(userId=user, parentId=oid, recursive="true", includeItemTypes="Photo",
                                                      imageTypes="Primary", limit=1, fields="ImageTags"), key, stand)
                         or {}).get("Items") or []
                if a and (a[0].get("ImageTags") or {}).get("Primary"):
                    tg = a[0]["ImageTags"]["Primary"]
                    for w in (536, 704, 1280):
                        dazu("/Items/{}/Images/Primary?fillWidth={}&quality=85&tag={}".format(a[0]["Id"], w, tg))
            ebene = naechste
    if fotos and teil == "fotos":
        stand["phase"] = "fotos"
        melden()
        start = 0
        while True:
            seite = anfrage("/Items?" + q(userId=user, parentId=fotos, recursive="true", includeItemTypes="Photo",
                                          fields="ImageTags", enableUserData="false", startIndex=start, limit=500), key).get("Items") or []
            for e in seite:
                tg = (e.get("ImageTags") or {}).get("Primary")
                if tg:
                    dazu("/Items/{}/Images/Primary?fillWidth=360&quality=85&tag={}".format(e["Id"], tg))
            if len(seite) < 500:
                break
            start += 500


if __name__ == "__main__":
    a = sys.argv[1:]
    if not a:
        print(__doc__ or "Befehle: daten, trailer, kategorien, auto")
    elif a[0] == "daten":
        befehl_daten(a[1] if len(a) > 1 else os.path.join(WERK, "film_daten.json"))
    elif a[0] == "trailer":
        befehl_trailer(alle="--alle" in a, ohne_neu="--ohne" in a, suche_neu="--suche" in a, pruefen="--pruefen" in a)
    elif a[0] == "vorwaermen":
        befehl_vorwaermen(a[1] if len(a) > 1 and not a[1].startswith("-") else "alles", nur_neue="--neue" in a,
                          hoechstens=int(a[a.index("--max") + 1]) if "--max" in a else 0)
    elif a[0] == "taeglich":
        # täglicher Lauf (Automation 89 über shell_command.kino_pflege_starten): Trailer und Kategorien für neue Filme,
        # Logos, dann nur neue Vorschaubilder. Kurzer Stand für sensor.kino_pflege in kino_pflege_stand.txt.
        stand_pfad = os.path.join(WERK, "kino_pflege_stand.txt")
        teile = []
        try:
            import kino_katalog as kk      # seit 23.12.2026: eine Kategorie je Film, Suchthemen, Querformat-Kacheln

            def einteilen(los=True, still=True):
                d, w = kk.befehl_einteilung(los=los, still=still)
                return "+{} -{}".format(d, w)
            # kein Schritt darf den restlichen Lauf aufhalten
            for titel, schritt in (("Zuordnung", kk.befehl_zuordnung), ("Trailer", lambda los, still: befehl_trailer(still=True, max_neu=30)),
                                   ("Kategorien", einteilen), ("Qualität", befehl_qualitaet), ("Reihen", befehl_filmreihen),
                                   ("Sammlungen", befehl_reihen), ("Lücken", befehl_luecken), ("Logos", lambda los, still: befehl_logos(los=True) or 0),
                                   ("Kacheln", lambda los, still: kk.befehl_kacheln(still=True)), ("Katalog", lambda los, still: kk.befehl_katalog(still=True))):
                try:
                    erg = schritt(los=True, still=True)
                    teile.append("{} {}".format(titel, erg if titel != "Trailer" or isinstance(erg, str) else str(erg) + " ohne"))
                except Exception as fx:
                    teile.append("{} fehler {}".format(titel, str(fx)[:40]))
            if os.path.exists(os.path.join(WERK, "vorwaermen_pause")):
                # Notbremse: liegt die Datei vorwaermen_pause hier, wird nichts vorgewärmt (z. B. während eines Umzugs)
                teile.append("Bilder pausiert")
            else:
                # den Stand schon jetzt schreiben – das Vorwärmen kann dauern (es wartet, wenn jemand schaut)
                with open(stand_pfad, "w", encoding="utf-8") as f:
                    f.write(("ok " + time.strftime("%d.%m. %H:%M") + ": " + ", ".join(teile + ["Bilder laufen"]))[:250] + "\n")
                teile.append("Bilder " + str(befehl_vorwaermen("alles", nur_neue=True, hoechstens=1500)))
            text = "ok " + time.strftime("%d.%m. %H:%M") + ": " + ", ".join(teile)
        except BaseException as ex:
            text = "fehler " + time.strftime("%d.%m. %H:%M") + ": " + str(ex)[:150]
        with open(stand_pfad, "w", encoding="utf-8") as f:
            f.write(text[:250] + "\n")
    elif a[0] == "logos":
        befehl_logos(los="--los" in a)
    elif a[0] == "kategorien":
        # seit 23.12.2026: jeder Film nur noch in einer Kategorie (kino_katalog.py); die alte Einteilung nach Genres gibt es
        # mit „kategorien --alt“ nur noch zum Nachsehen
        if "--alt" in a:
            befehl_kategorien(los=False)
        else:
            import kino_katalog as kk
            kk.befehl_einteilung(los="--los" in a)
    elif a[0] == "qualitaet":
        befehl_qualitaet(los="--los" in a)
    elif a[0] == "filmreihen":
        befehl_filmreihen(los="--los" in a)
    elif a[0] == "reihen":
        befehl_reihen(los="--los" in a)
    elif a[0] == "luecken":
        befehl_luecken(los="--los" in a)
    elif a[0] == "hintergrund":
        # von Hand: hintergrund FILM-ID BILD-ADRESSE (TMDB). Bleibt danach „fest“, der Tageslauf tauscht ihn nicht mehr
        ok = hintergrund_setzen(a[1], a[2], schluessel())
        mp = os.path.join(WERK, "hintergrund_geprueft.json")
        m = lesen(mp)
        m[a[1]] = {"fest": True, "z": int(time.time())}
        schreiben(mp, m)
        print("gesetzt" if ok else "nicht geklappt")
    elif a[0] == "auto":
        # für den Sensor: kurze Zeile, Fehler als „fehler: …“
        try:
            import kino_katalog as kk
            o = befehl_trailer(still=True, max_neu=30)
            d, w = kk.befehl_einteilung(los=True, still=True)
            print("ok {} ohne Trailer, Kategorien +{} -{}".format(o, d, w))
        except SystemExit as ex:
            print("fehler: " + str(ex)[:100])
        except Exception as ex:
            print("fehler: " + str(ex)[:100])
