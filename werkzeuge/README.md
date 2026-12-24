# Werkzeuge

## filmsortierer.py – Platten durchsuchen, Filme erkennen, Doppelte finden, sauber einsortieren

**Grundregel (Lukas, 02.11.2026): Es wird nie etwas gelöscht oder überschrieben.** Doppeltes und Zusatzkram wandern
nach `Kino/_Pruefen/…` – mit dem alten Pfad dahinter, damit Lukas sieht, wo es lag. Löschen macht nur Lukas, nach dem Bericht.
Alles ohne `--los` ist nur Vorschau. Jeder Lauf hat ein Protokoll und lässt sich komplett zurücknehmen.

Läuft im File editor auf dem Pi (dort sind `/media` und `/share` eingehängt) und genauso am Windows-PC (Python 3.8+).
Braucht nur Python. Der Jellyfin-Schlüssel kommt aus `jellyfin_schluessel.txt` im HA-Konfigordner (wird nie ausgegeben;
am PC: `--schluessel=\\192.168.178.44\config\jellyfin_schluessel.txt`). Filme werden über Jellyfin bei TMDB erkannt –
es braucht keinen eigenen TMDB-Schlüssel. ffprobe/ffmpeg sind optional (genauere Qualität, Kontaktbögen).

### Runde 1 – nur Filme, am PC (v3, Konto B, 20.11.2026)

Lukas' Vorgaben für Filme4 (14 TB vom Kollegen): erst nur die Filme, Musik bleibt komplett liegen (Runde 2 später);
nichts darf verloren gehen; sortiert wird am PC dicke-berta (Windows kann NTFS am sichersten), dann kommt die Platte an den Pi.

Neu in v3:
- `karte` – schneller Überblick, öffnet keine Datei (nur Namen und Größen), sichert dabei den Bestand. Reine Musik-Ordner
  (kein Video ab 300 MB, mindestens 5 Lieder) landen in `bereiche.json` und werden von `pruefen` gar nicht betreten.
  Korrektur von Hand: `bereich QUELLE "Ordner"=musik|filme`.
- `pruefen` ist standardmäßig „nur Filme“: Musik-Dateien bleiben liegen, auch außerhalb der Musik-Ordner (`--mit-musik` für Runde 2).
  Die Optionen von `pruefen` werden gemerkt (`optionen.json`), `entscheiden` und `endtest` bauen denselben Plan.
- **Qualitäts-Ampel** (nur Anzeige, es wird deswegen nichts verschoben): rot = kaputt/unlesbar, Ende fehlt, im Kino abgefilmt
  (CAM/TS/Telesync im Namen), unter SD oder extrem komprimiert; gelb = SD/DVD, alter Codec (XviD/DivX), stark komprimiert,
  Vorab-/Kino-Ton (TS, LD, MD im Namen), unter 50 Minuten. Maß: GB pro Filmstunde je Auflösung (HEVC/AV1 brauchen 60 %).
  Grenzen in `GRENZEN`. Liste für Lukas: `qualitaet.tsv` (Excel, schlechteste zuerst), Überblick oben in `bericht.md`.
- `endtest` spielt bei jedem Film die letzten Sekunden ab → findet abgebrochene Kopien (MKV zeigt sonst die volle Laufzeit).
  Nur lesen, ca. 1–3 s pro Film, mit `fortschritt.txt`.
- Bei Doppelten zählt jetzt zuerst „heil“, dann deutscher Ton, Auflösung (nach Breite, Breitbild = 1080p), HDR, Kanäle, Größe.
- Windows: lange Pfade (ab 240 Zeichen) gehen über `\\?\`; was nicht lesbar ist, wird gemeldet statt still übersprungen.
- `ausfuehren --los` schreibt jede Zeile ins Protokoll, bevor verschoben wird (sofort auf die Platte) – auch nach einem
  Stromausfall kann `zurueck-lauf` alles zurückschieben.

v3.1 (20.11.2026 nachts, nach Lukas' Rundgang über die echte Platte – Filme4 hängt als `D:`):
- **Markierung ganz oben:** Ordner mit `(MUSIK)` im Namen werden nie betreten (auch nicht von `karte`). Gibt es Ordner mit
  `(FILM)`, werden nur diese gelesen. Auf Filme4: `Filme A-Z (FILM)`, `Filme PC (FILM)`, `Filme von a-z (FILM)` (DVD-Kopien),
  `25 (FILM)` (neue Filme 2024–2026, dazu Serien und zweimal „Mega Hits 2026“), `Star Wars 1--8 (FILM)`.
- **`--ziel="Lukas Filme geordnet"`** (Wunsch Lukas): einzelne Filme liegen flach als `Titel (Jahr).mkv` direkt darin,
  Filmreihen bekommen einen Unterordner (`Star Wars/…`, `Taxi/Taxi (1998).avi`, `Taxi/Taxi 2 (2000).mkv`) – auch wenn erst
  ein Teil da ist. Kein „Reihe - …“ am Dateianfang (sonst hält Jellyfin die Teile für Versionen eines Films).
  Nur **erzwungene Untertitel** (forced) gehen mit (`Titel (Jahr).de.forced.srt`), normale Untertitel, Info-Bilder, .nfo
  kommen nach `Kino/_Pruefen/Beiseite`, schlechtere Doppelte nach `Kino/_Pruefen/Doppelt` (beides außerhalb des Zielordners).
  In Runde 1 bleiben liegen: Serien, DVD/Blu-ray-Abbilder (VIDEO_TS/VOB, BDMV) und rote Filme (abgefilmt, kaputt).
  Ziele sind jetzt relativ zur Platte; das Protokoll merkt sich das (`basis`), `zurueck-lauf` kann alte und neue Läufe.
- **Eigener TMDB-Schlüssel** `tmdb_schluessel.txt` neben dem Skript (Lukas legt ihn an, wird nie ausgegeben): dann erkennt
  das Skript Filme direkt bei TMDB (deutsche Titel, Originaltitel zählt auch), braucht am PC weder Jellyfin noch Samba,
  holt die **Filmreihe** und vergleicht die **Laufzeit** (deutlich kürzer = rot/gelb). Ohne Schlüssel: Jellyfin wie bisher,
  dann aber keine Reihen-Ordner.
- Filmname aus dem Ordner, wenn der Dateiname nur ein Teil davon ist („west.ac3.xvid“ im Ordner „A Million Ways to Die in
  the West german“); findet TMDB den einen Namen nicht sicher, wird der andere probiert.
- Bei Doppelten verliert eine abgefilmte Fassung immer gegen eine ordentliche.

v3.2 (20.11.2026 23:55, Wunsch Lukas): **Nur sicher gute Filme (Ampel grün) kommen nach „Lukas Filme geordnet“.**
Alles andere landet in **„Lukas Filme nochmal drüber schauen“** (`--review=` ändert den Namen), sortiert nach dem
wichtigsten Grund: `1 Kaputt oder unvollständig`, `2 Im Kino abgefilmt`, `3 TV-Aufnahme` (Sendername im Namen, .ts,
deutlich länger als bei TMDB), `4 Schlechte Qualität`, `5 Vielleicht schlechte Qualität`, `6 DVD und Blu-ray (umwandeln)`
(ganze Disc bleibt zusammen, wird nur ganz oder gar nicht verschoben), `7 Serien (kommen später)`. Erkannte Filme heißen
dort schon `Titel (Jahr)`. Entscheidung `NR=gut` oder `NR=tmdb:…!` = trotzdem nach „Lukas Filme geordnet“.
TMDB-Anfragen höchstens 20 pro Sekunde (TMDB erlaubt ca. 40), bei 429 wird gewartet.

Ablauf am PC (Platte z. B. `E:`; Pfad immer als `E:/` schreiben, `"E:\"` verschluckt das Anführungszeichen):

| Schritt | Befehl | Dauer (ca. 1.500 Filme) |
|---|---|---|
| 0 | CrystalDiskInfo ansehen, `chkdsk E:` **ohne /f** (nur lesen). „Scannen und reparieren“ nicht ohne Rückfrage | 15 min |
| 1 | `python fs.py karte E:/` | Minuten |
| 2 | `python fs.py pruefen D:/ --ohne-bibliothek "--ziel=Lukas Filme geordnet"` | 1–3 h |
| 3 | `python fs.py endtest E:/` | 1–2 h |
| 4 | Unsichere: `suche …`, `vorschau E:/ NR …`, `entscheiden E:/ NR=… …` | je nach Dateinamen |
| 5 | `python fs.py ausfuehren E:/`, dann `… --los` | Minuten |
| 6 | Lukas liest `E:/Kino/_sortierer/bericht.md` und `qualitaet.tsv` | – |

Vorbereitung einmalig: Python 3 und ffmpeg (winget), Skript von raw.githubusercontent.com (Zweig filme) nach `C:\Kino\fs.py`.
Der Jellyfin-Schlüssel kommt über `\\192.168.178.44\config\jellyfin_schluessel.txt` (Samba), wird nie ausgegeben.

Holen und starten auf dem Pi (File editor, `/api/exec_command` mit `sh -c "…"`):

```
wget -q -O /tmp/fs.py https://raw.githubusercontent.com/LukasSmartHome/lukas-kino/filme/werkzeuge/filmsortierer.py
python3 /tmp/fs.py
```

Längere Läufe (mehr als ca. 15 s) mit `nohup python3 /tmp/fs.py pruefen /media/Filme4 > /tmp/fs.log 2>&1 &` starten,
dann nur `cat /media/Filme4/Kino/_sortierer/fortschritt.txt` und am Ende `tail -n 8 /tmp/fs.log` lesen.

### A) Eingang – eine ganze Platte sortieren (die 14-TB-Platte Filme4)

| Schritt | Befehl | Was passiert |
|---|---|---|
| 1 | `bestand /media/Filme4` | Liste aller Dateien mit Größe und Datum → `Kino/_sortierer/bestand_*.tsv` (vorhandene Ordnung festhalten, Vorgabe Lukas) |
| 2 | `pruefen /media/Filme4 --ohne-bibliothek` | alles einordnen, Filme bei TMDB erkennen, Doppelte suchen → `bericht.md`, `unsicher.tsv`, `plan.json`. `--ohne-bibliothek` beim großen Umzug (sonst gelten die SSD-Filme als „schon in der Bibliothek“); später bei neuen Filmen weglassen |
| 3 | `vorschau /media/Filme4 12 47` | nur wenn der Name nichts hergibt: Kontaktbogen (12 Standbilder) → `http://192.168.178.44:8098/pruefung/e12.jpg` (braucht ffmpeg) |
| 4 | `entscheiden /media/Filme4 12=tmdb:603 47=beiseite 50=serie:Dark:2` | Unsichere festlegen (viele auf einmal) |
| 5 | `ausfuehren /media/Filme4` | Vorschau: was wohin geht, Konflikte |
| 6 | `ausfuehren /media/Filme4 --los` | verschieben (gleiche Platte = sofort, nichts wird kopiert) |
| 7 | Lukas liest `Kino/_sortierer/bericht.md` | und entscheidet über `_Pruefen/Doppelt` und `_Pruefen/Beiseite` |
| zurück | `zurueck-lauf /media/Filme4 --los` | letzten Lauf komplett rückgängig |
| kopieren | `kopieren /media/Filme /media/Filme4/Von_SSD --los` | die SSD-Filme als weiteren Eingang auf die große Platte (vor Schritt 2): jede Datei mit Prüfsumme geprüft, die SSD bleibt unberührt |

Ergebnis auf der Platte:

```
Kino/Filme/Titel (Jahr) [tmdbid-N]/Titel (Jahr) [tmdbid-N].mkv   (+ Untertitel mit gleichem Namen, z. B. .de.srt)
Kino/Serien/Serienname/Staffel 01/<Originalname mit S01E01>
Kino/Musik/<alter Pfad>                                           (Ordnung bleibt – ob sie bleibt, entscheidet Lukas)
Kino/_Pruefen/Doppelt/<alter Pfad>                                (schlechtere Fassungen und exakte Kopien)
Kino/_Pruefen/Beiseite/<alter Pfad>                               (Samples, Trailer, Extras, .nfo, Thumbs.db, Untertitel ohne Film)
Kino/_sortierer/                                                  (Bestand, Plan, Bericht, Protokolle, Caches)
```

Was liegen bleibt: unsichere Filme (bis entschieden), DVD-/Blu-ray-Abbilder (VIDEO_TS, BDMV, ISO), Ordner ohne Film/Musik
(z. B. Fotos). Ein zweiter `pruefen`-Lauf sieht nur noch den Rest (der Ordner `Kino` wird übersprungen).

Wie entschieden wird:
- **Sicher erkannt** = Name und Jahr passen genau zu einem TMDB-Treffer, oder es gibt im Jahr nur genau einen Treffer
  (z. B. „The Matrix 1999“ → „Matrix“), oder die ID steht schon im Namen (`[tmdbid-603]`, `imdbid-tt…`).
  Name und Jahr kommen aus dem Dateinamen oder – nur bei Ordnern mit genau einem Film – aus dem Ordnernamen.
- **Doppelt** = a) exakt gleiche Datei (Größe + Prüfsumme der ersten/letzten 4 MiB), b) gleicher Film (TMDB-ID) bzw.
  gleiche Folge – die bessere Fassung bleibt: **deutscher Ton vor Auflösung vor HDR vor Tonkanälen vor Größe**,
  c) schon in der Jellyfin-Bibliothek in mindestens gleicher Qualität. Ist die neue Fassung besser als die in der Bibliothek,
  steht das im Bericht („Bessere Fassung als in der Bibliothek“) – die alte nimmt niemand automatisch raus.
- **Serien** erkennt es an `S01E02` oder `1x02`, den Serienamen aus dem Dateinamen oder dem Ordner (Staffel-Ordner zählen nicht).
- Entscheidungen werden nach Pfad gespeichert (`entscheidungen.json`) und gelten auch nach einem neuen `pruefen`.
- TMDB-Antworten, ffprobe-Werte und Prüfsummen werden gecacht – ein zweiter Lauf ist schnell.

Entscheidungen (`entscheiden QUELLE NR=AKTION`): `tmdb:603`, `imdb:tt0133093`, `titel:Eigener_Titel:1999` (ohne ID),
`serie:Name_der_Serie[:Staffel]`, `musik`, `beiseite`, `doppelt`, `lassen`.

#### Tokensparend arbeiten (wichtig für Konto B mit Pro-Plan)

- Das Skript macht die Masse. Claude liest **nie** `plan.json` oder `bestand_*.tsv`, sondern nur die Zusammenfassung,
  die `pruefen`/`ausfuehren` ausgeben, und `unsicher.tsv` – bei vielen Fällen stückweise (`sed -n 1,40p`).
- Unsichere gesammelt klären: mehrere Namen auf einmal mit `suche Name_mit_Unterstrich:Jahr Anderer:2011 …`,
  dann **ein** `entscheiden` mit allen Nummern. Kontaktbogen (`vorschau`) nur, wenn Name und Datei gar nichts hergeben.
- Lange Läufe mit nohup starten und nur `fortschritt.txt` lesen, nicht das ganze Log.
- `bericht.md` ist für Lukas (lang). Claude fasst daraus nur die Zahlen und Auffälligkeiten zusammen.

### B) Bibliothek – Filme, die schon in Jellyfin sind

| Befehl | Was |
|---|---|
| `inventar` | alle Filme mit Größe, Laufzeit, Ton, TMDB-ID → `/share/kino/pruefung/inventar.json` |
| `offen` | Filme ohne Zuordnung, mit Namensvorschlag aus dem Dateinamen |
| `suche Name_mit_Unterstrich:Jahr …` | TMDB-Kandidaten über Jellyfin (kein eigener TMDB-Schlüssel) |
| `bilder ID …` | Kontaktbogen mit 12 Standbildern → `http://192.168.178.44:8098/pruefung/ID.jpg` (nur Heimnetz) |
| `doppelte` | gleiche TMDB-ID, gleicher Titel und Jahr oder exakt gleiche Datei |
| `umbenennen ID TMDB-Nr\|ttIMDb [--titel=..] [--jahr=..] [--los]` | verschiebt nach `Titel (Jahr) [tmdbid-N]/Titel (Jahr) [tmdbid-N].ext` |
| `stapel ID,ZIEL ID,ZIEL … [--los]` | mehrere auf einmal |
| `scan` | nur die Film-Bibliothek neu einlesen |
| `titel ID Neuer_Titel` | Anzeigenamen in Jellyfin setzen und sperren |
| `zurueck [--los]` | letzte umbenennen-Verschiebung rückgängig (Protokoll `/media/Filme/.filmsortierer_log.jsonl`) |

Für Standbilder braucht es ffmpeg (`apk add --no-cache ffmpeg` im File editor, verschwindet beim Neustart der App).

## Plan für die große Platte (Stand 02.11.2026)

0. **Vorgaben Lukas:** Nichts darf verloren gehen. Vorher die vorhandene Ordnung festhalten (`bestand`). Die Musik ist schon
   geordnet – ob die Ordnung bleibt, entscheidet Lukas. Viele Doppelte, auch in verschiedenen Ordnern. Zusatzdateien neben
   Filmen erst beiseitelegen, löschen nur nach OK. Möglichst tokensparend. Ziel: Filme in die Jellyfin-Filmbibliothek,
   Serien getrennt, Musik als eigener Reiter in Jellyfin.
1. **Platz:** 14-TB-Platte Filme4 (real 12,7 TB, NTFS). Alle Filme kommen dorthin, auch die jetzigen von der 1-TB-SSD
   am Pi (`/media/Filme`, auf die kommen keine weiteren) – mit `kopieren`, die SSD-Fassung bleibt, bis alles läuft.
2. **Wo es läuft:** Am Pi direkt auf der Platte (`/media/Filme4`, gleiche Platte = Verschieben ohne Kopieren). Am PC geht
   es genauso, falls die Platte dort hängt (z. B. `E:\`).
3. **Danach in Jellyfin:** `/media/Filme4/Kino/Filme` als weiteren Ordner der Bibliothek „Filme“, `/media/Filme4/Kino/Serien`
   zur Bibliothek „Serien“, neue Bibliothek „Musik“ mit `/media/Filme4/Kino/Musik`. Achtung: Merkliste, Gesehen und
   Bewertungen in HA hängen an den HA-IDs (alte Plex-IDs bzw. `jf:<Jellyfin-ID>`) – Filme, die Jellyfin neu anlegt,
   bekommen neue IDs. Die Apps finden sie über den Titel wieder (FilmIndex), trotzdem erst mit wenigen Filmen testen.
4. **Trailer:** Dafür braucht es keine Dateien (TMDB/KinoCheck in der Kino-Oberfläche).

## kino_pflege.py – Trailer und Kategorien (Konto B, 03.11.2026)

Läuft im File editor auf dem Pi (Kopie in `/config/kino_werkzeuge/`, Jellyfin-Schlüssel aus `/config/jellyfin_schluessel.txt`).

- `trailer` – schreibt `/share/kino/trailer.json` (Lukas Kino Web liefert sie unter `:8098/trailer.json` aus). Je Film der beste
  YouTube-Trailer: eigene Wahl (`trailer_eigen.json`) > KinoCheck deutsch > Jellyfin deutsch > KinoCheck englisch > Jellyfin >
  YouTube-Suche (ganzer Filmname und Jahr müssen passen). OmU/Untertitel nach hinten, jeder Kandidat per oEmbed geprüft.
  Ohne Schalter nur neue Filme und solche ohne Trailer (älter als 7 Tage); `--alle` alles neu, `--ohne` nur die ohne Trailer,
  `--suche` die Treffer der YouTube-Suche nochmal. Die TV-Apps nehmen zuerst diese Liste.
  Seit 23.12.2026 zählt, was wirklich gesprochen wird: die Sprache kommt aus den automatischen Untertiteln der YouTube-Seite
  (`yt_ton`), ein deutscher Trailer gewinnt immer. Zwischen zwei YouTube-Seiten liegen 7 Sekunden; bei „429“ hört der Lauf auf
  und der nächste macht weiter. `--pruefen` = alle noch ungeprüften auf einmal.
  Aus der YouTube-Suche zählt nur, was sicher zum Film gehört: ein eindeutiger Titel (`name_punkte` ab 3) oder ein Beleg in der
  Beschreibung des Videos (`gehoert_dazu`: Darsteller, Regie, beim ganzen Filmnamen das genaue Jahr, oder die Handlung). Sonst
  kommt bei „Black Box“ (2020) der Trailer des Films von 2021. Lieber der richtige auf Englisch als ein falscher auf Deutsch.
- `kategorien` – seit 23.12.2026 steht jeder Film nur noch in **einer** Kategorie (siehe `kino_katalog.py`). Ohne `--los` nur
  Vorschau, `--alt` zeigt die frühere Einteilung nach Genres (`kategorien.json`).
- `luecken` – fehlende Beschreibungen, Poster und Hintergründe; seit 23.12.2026 auch Hintergründe unter 1900 Pixel gegen
  größere ohne Schrift. Je Film gibt es nur **einen** Hintergrund (Jellyfin merkt sich bei mehreren die Reihenfolge nicht); der
  alte liegt auf der 14-TB-Platte unter `Kino/_Pruefen/Hintergruende_alt`. `hintergrund ID ADRESSE` setzt einen von Hand, der
  bleibt dann fest (`hintergrund_geprueft.json`).
- `taeglich` – der Lauf der Automation „Kino-Pflege“: Zuordnung, Trailer, Kategorien, Qualität, Filmreihen, Lücken, Logos,
  Querformat-Kacheln, Katalog, Vorschaubilder. Kein Schritt hält den nächsten auf.
- `vorwaermen [kategorien|filme|fotos|alles] [--neue] [--max N]` – lässt Jellyfin die Bilder schon vorher in den Größen der Fernseher
  berechnen. Absichtlich langsam (ein Bild nach dem anderen, 2 je Sekunde): Der Pi hat nur 4 GB, ein schneller Lauf hat Jellyfin
  am 23.12.2026 abstürzen lassen. Wartet, wenn jemand schaut oder weniger als 600 MB frei sind. Notbremse: Datei
  `vorwaermen_pause` neben das Skript legen.
- `daten` – alle Filme mit Genres, Sammlungen und Trailer-Anzahl als JSON (zum Prüfen).
- `auto` – Trailer und Kategorien nacheinander, kurze Ausgabe.

## kino_katalog.py – Kategorien, Suche und Querformat-Kacheln (Konto B, 23.12.2026)

- `zuordnung [--los]` – Filme, die Jellyfin am Dateinamen falsch erkannt hat, dem richtigen TMDB-Film zuordnen. Die Liste
  `zuordnung.json` (Dateiname → TMDB-Nummer) liegt nur auf dem Pi.
- `einteilung [--los]` – jeder Film in genau einer der 16 Kategorien (neu: „Space“). Von Hand (`kategorien_filme.json` auf dem Pi,
  Schlüssel `tmdb:N`) > Filmreihe bleibt zusammen > `kategorien_modell.json` (aus den Hand-Entscheidungen gelernt: Genres und
  TMDB-Stichwörter). Die Filmreihen-Sammlungen bleiben unberührt.
- `kacheln [--alle|--nur ID]` – Kacheln im Querformat (640x360) für alle Filme und Filmreihen (`KACHEL_KATEGORIEN`): ein
  Szenenbild ohne Schrift, unten abgedunkelt, das Film-Logo immer an derselben Stelle. Bildwahl je Film in `kacheln.json` auf dem Pi
  (`bild`, `fokus`, `zoom`, `hell`, `titel`, `ohne_logo`, `weiss`). Ergebnis unter `/share/kino/kacheln/`.
- `katalog` – `/share/kino/katalog.json` für die Apps: je Film Kategorie, Themen, Leute, Filmreihe und Stand der Kachel. Die Themen
  („Weltraum“, „Haie“, „Weihnachten“ …) stehen in `themen.json`: `worte` = was man tippen kann, `muster` = TMDB-Stichwörter.

## genre_kunst/ – Bilder und Videos für die Kategorien

### Bilder und Videos von Lukas (seit 23.12.2026, aktuell im Einsatz)

Je Kategorie ein hochkantes Bild und ein Video (1024 x 1536, 6 s, mit ChatGPT gemacht). `genre_medien.py` baut daraus alles Weitere:

- `vorschau` = Blatt mit allen Ausschnitten, `bauen [Name …]` = alles, `kacheln` und `webp` = nur diese Teile. Vorlagen in `roh/`, Ergebnis in `aus/`
  (beides nicht im Repository). Braucht ffmpeg, OpenCV und Pillow.
- Seit 24.12.2026 gilt die dritte Fassung: `genre2.py platte` malt das Bild links weiter (LaMa), `genre3.py` setzt es zusammen (Farben aus
  dem Bild, `SCHUB` = Versatz in der geöffneten Kategorie), `bauen3.py` macht daraus `.mp4`, `.webp` und `_breit.jpg`. `titel.py` macht die
  Schriftzüge (`_titel.webp`, doppelt so groß) und die Werte für `titel` in `genre.json`. `space_naht.py` nimmt bei „Space“ die Kante im
  Nebel weg, `kategorien_blatt.py` zeigt alles auf einem Blatt. Fertig liegt das im Zweig `genre-medien`, Ordner `neu/`.
- Fassung davor (23.12.2026): Das Bild sitzt rechts, links geht es gespiegelt, weich und dunkel weiter. Ausschnitt und Versatz stehen in `KAT`.
- Die letzten 12 Bilder des Videos blenden in den Anfang über, dadurch hat die Schleife keinen Ruck.
- Ergebnis: `genre/` (`genre.json`, je Kategorie `.mp4` 1920 x 1080 fürs TCL und `.webp` für die LG), `kachel/` (mit Name) und `breit/` für Jellyfin.
- Die fertigen Dateien liegen im eigenen Zweig `genre-medien` (86 MB, ohne Verlauf, damit `filme` klein bleibt) und auf dem Pi unter
  `/share/kino/genre/` (`genre.json` immer zuletzt kopieren). In Jellyfin setzt sie `genre_bilder_hochladen.py ORDNER --los`.
- Zurück zu den gezeichneten Bildern: `genre.json` auf dem Pi umbenennen und die Bilder aus `genre_bilder.tar` bzw. `bilder/` hochladen.

### Gezeichnete Bilder (16.11.2026, Reserve)

Statt einfarbiger Kacheln mit „SAMMLUNG“ und Strich hatte jede der 15 Kategorien ein gezeichnetes Motiv, alle im selben
Stil (flache Scherenschnitt-Plakate in der Farbe der Kategorie, Name unten).

- `genre_kunst.py` zeichnet je Kategorie eine Kachel (1000 x 1500, mit Name) und einen Hintergrund (1920 x 1080, Motiv
  oben rechts, ohne Schrift). Braucht `rsvg-convert` und Pillow. Aufruf: `python3 genre_kunst.py zielordner`.
- `genre_bilder.tar` = die fertigen Bilder (Ordner `kachel/` und `breit/`).
- `space.c` und `space.py` rechnen die Bilder für „Space“ (Ringplanet, Nebel, Asteroiden, Raumschiff; seit 23.12.2026), fertig unter
  `bilder/`.
- `genre_bilder_hochladen.py` setzt sie in Jellyfin als Bild (Primary) und Hintergrund (Backdrop) der Sammlungen.
  Ohne `--los` nur Vorschau; die alten Kachel-Bilder werden vorher gesichert, `--zurueck` holt sie wieder.

Die TCL-App (`GenreEffekt.java`) und die LG-Oberfläche (`FX` in `app.js`) lassen dann (nur ohne `genre.json`) über dem Hintergrund etwas Passendes
laufen (Funken, Konfetti, Fledermäuse, Regen, Herzen …). Die Bilder bekommen ein feines Korn, und die Oberflächen laden sie in
bester Qualität (`quality=96`, am TCL in voller Farbtiefe) – sonst sieht man in den Farbverläufen Streifen.
Die Kategorie „Familie & Animation“ heißt seit 16.11.2026 „Kindheit“ (`--umbenennen` im Hochlade-Skript). Wer das Motiv verschiebt, muss dort die Lage nachziehen
(Motiv im Bild: x = 1160 + 0,75 * Kern-x, y = -120 + 0,75 * Kern-y).

Stand-Spiegel (v3.3): Jede Fortschrittsmeldung steht zusätzlich in `status.txt` neben dem Skript (am PC `C:\Kino\status.txt`), nach jedem Plan liegen `bericht.md`, `unsicher.tsv`, `qualitaet.tsv` als Kopie in `C:\Kino\bericht\`. So kann Claude den Stand über die Desktop-App lesen, ohne die Film-Platte anzufassen.
