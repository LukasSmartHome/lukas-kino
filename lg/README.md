# Lukas Kino für die LG-Fernseher

Web-Version der Kino-Oberfläche (gleicher Look wie die Android-App) für die offizielle Jellyfin-App aus dem LG Store.

- `web/` – die Oberfläche: `index.html` (kleiner Lader, ändert sich nie), `app.js`, `app.css`, `manifest.json`, Schrift.
- Auf dem Pi liegt alles in `/share/kino/` (`web/` plus `System/Info/Public` = Kopie von Jellyfins `/System/Info/Public`).
- Ausgeliefert vom kleinen App-Webserver `kino_web/` (Home-Assistant-App „Lukas Kino Web“, Port 8098). Home Assistant selbst
  geht nicht: Es schickt `X-Frame-Options: SAMEORIGIN`, die Jellyfin-App lädt die Seite aber in ein iframe (grauer Bildschirm).
- In der LG-Jellyfin-App als Server eintragen: `192.168.178.44:8098`.
- Die App lädt `System/Info/Public`, dann `web/manifest.json` und zeigt `web/index.html` im Vollbild. Zurück-Taste = keyCode 461,
  Beenden per `postMessage({type: 'AppHost.exit'})`.
- Anmeldung nur per Quick Connect, der Schlüssel liegt im localStorage am Fernseher.

## Wer schaut wo (seit 02.11.2026)

Die Server-Adresse in der LG-App sagt der Oberfläche, wer davor sitzt (in `/share/kino/` sind `eltern`, `jonas`, `lukas`
Verweise auf denselben Ordner):

| Fernseher | Adresse in der LG-App | Person | Besonderheit |
|---|---|---|---|
| Wohnzimmer (LG C3) | `192.168.178.44:8098` | Eltern (Moni + Uli gemeinsam) | – |
| Jonas (LG B5) | `192.168.178.44:8098/jonas` | Jonas | leichter Modus (ohne Glas-Unschärfe), DTS/TrueHD über den Pi |

- **Merkliste** = dieselbe wie im HA-Profil (`sensor.plex_merkliste`). Lesen über `bewertungen.json` (Paket `kino_export.yaml`),
  schreiben per Webhook an Automation 84 (Adresse nur in `/share/kino/kino_geheim.json`, nicht im Repo).
  Plex-IDs werden über Titel + Jahr zugeordnet (`plexfilme.json`), Filme nur in Jellyfin als `jf:<ID>`.
- **Empfohlen** = Filme, die die anderen mit 7–10 bewertet haben, gruppiert nach bester Note.
- **Ton**: Kann der Fernseher die Tonspur nicht (Jonas: DTS, TrueHD) oder ist die gewünschte (deutsche) Spur nicht die
  Standardspur der Datei, spielt der Film als HLS über Jellyfin auf dem Pi: Bild nur umverpackt, Ton → AC3 5.1.
  Geht direkt etwas schief, wird automatisch auf den Pi gewechselt (und umgekehrt).
- `?person=`, `?leicht=1/0`, `?ha=` überschreiben das zum Testen.

## Poster-Wand und Sammlungen (seit 16.11.2026)

Wie am TCL: eine geöffnete Kategorie, Filmreihe oder „Gesehen“ ist eine Poster-Wand (`posterWandFuellen`, 9 Poster nebeneinander, `#wand.poster`), keine Reihen nach Jahren mehr. Genre-Kategorie = Sammlung mit Farbe in `FARBEN`, alles andere ist eine Filmreihe (`istFilmreihe`). Kachel „Sammlungen“ vorn in den Kategorien; im Genre steht eine Filmreihe als eine Kachel, wenn dort mindestens 2 ihrer Filme liegen. Einspielen: `werkzeuge/kino_web_patch_wand_1611.py` (Stand davor auf dem Pi: `app.js.bak_vor_wand2_16-11-2026`).

## Flüssig auf den LGs (24.12.2026 abends, an Jonas’ LG B5 gemessen)

- Nie `setTimeout` hintereinander stellen, um Pausen zu machen: Der LG lässt verkettete Timer nur etwa einmal pro Sekunde laufen (Katalog
  fertig nach 21–55 s). `beimNaechstenBild` bzw. `inRuhe` nehmen (jetzt 5 s). `inRuhe` wartet auch, solange jemand blättert.
- Bilder nur so groß holen, wie sie gezeigt werden (Bühne = 1920x1080). Kategorie-Kacheln kamen mit 588 statt 330 Höhe: 0,3 s Hänger.
- `reihenZeichnen` baut die übernächste Reihe erst nach der Bewegung (`vorbauen`), Logos werden erst geprüft, wenn man stehen bleibt.
- `seiteMalen` läuft in Schritten, das Bild wird vorher nebenher entpackt (`seiteBildHolen`). Bewegtes Bild einer Kategorie pausiert
  beim Blättern (`szPause`). Film gleich nach dem Start geöffnet: wechselt auf die neue Ansicht, sobald der Katalog da ist.
- `fassungPruefen`: eigener Stand wird gleich nach dem Start gemerkt, nach dem Zurückkommen dreimal geschaut.
- Gemessen (Bilder/s): Startseite runter 24 → 38, zweiter Durchgang 47, Kategorie blättern 38 → 50–55, längster Hänger 0,5 → 0,1 s.
- Messanzeige zum Wiederholen: `/config/kino_werkzeuge/messung_lg_24-12-2026/`. Stand davor auf dem Pi: `app.js.bak_vor_fluessig_24-12-2026`.

## Neue Filmansicht, breite Kacheln, Schriftzüge der Kategorien (seit 24.12.2026)

- Neue Filmansicht für alle Filme (`seiteZeichnen`, `seiteMalen`): Bild rechts mit eigenem Platz, Text links immer an derselben Stelle,
  unten „Passt dazu“. Breite Kacheln überall, wo man hineingeht (Kategorien, Sammlungen, Filmreihen, Gesehen). Text nur bis 830 px
  (danach kommen Gesichter), deshalb steht „Ripping-Station“ hier neben der Regie statt im Schild (`.mit-rip`).
- Beides schaltet der Pi frei: `"freigabe": true` in `/config/kino_werkzeuge/kacheln.json`, dann `python3 kino_katalog.py katalog`.
  Zurück: Zeile wieder weg und nochmal `katalog` – die Apps brauchen dafür kein Update.
- Kategorien: Das Bild geht links weiter, jede hat ihren eigenen Schriftzug (`schriftzugDazu`, `titel` in `genre.json`, Dateien
  `…_titel.webp`). Darüber liegt der helle Verlauf `#verlauf2` statt `#verlauf`. Der Text bleibt als Rückfall unter dem Bild.
- Schilder: jeder Film Blu-ray oder DVD (Tags „Blu-ray“, „Blu-ray 720p“, „DVD“, „DVD 720p“), daneben die Auflösung.
- Stand davor auf dem Pi: `app.js.bak_vor_breit_24-12-2026`, `app.css.bak_vor_breit_24-12-2026`.

## Suche, eine Kategorie je Film, Querformat bei Horror (seit 23.12.2026)

- Gleiche Suche wie am TCL (`Suche`, `Index` in `app.js`, siehe `Suche.java`): Themen, Leute, Kategorien, Jahrzehnte, Tippfehler. Tasten
  „Leerzeichen“, „Löschen“ (halten löscht schneller), „Alles löschen“, darunter Vorschläge zum Antippen.
- `katalogLaden` holt alle Filme einmal in den Speicher, Kategorien und Filmreihen öffnen ohne neue Abfrage.
- Kategorien aus `quer` in `katalog.json` (bisher nur Horror) zeigen Kacheln im Querformat aus `/share/kino/kacheln/` (`querKarte`).
- Die Auflösung der Datei (1080p, 720p, 576p …) steht bei jedem Film neben „DVD“ bzw. „Blu-ray“.
- Filmreihen, von denen nur ein Film da ist, werden nicht als Sammlung gezeigt.
- Neue Fassungen übernimmt die App von selbst (`fassungPruefen`): wieder nach vorn geholt oder lange unbenutzt und `app.js` bzw.
  `app.css` auf dem Pi sind neuer → einmal neu laden, nie während Film, Trailer oder Musik.
- Stand davor auf dem Pi: `app.js.bak_vor_netflixsuche_23-12-2026`, `app.css.bak_vor_netflixsuche_23-12-2026`.

## Kategorien mit Bild und Video (seit 23.12.2026)

- Kachel und ruhiger Hintergrund kommen wie bisher aus Jellyfin (Bild und Hintergrund der 16 Sammlungen). Bleibt man kurz auf einer Kategorie
  stehen oder öffnet sie, blendet darüber ein bewegtes WebP ein (`genreLaden`, `szFilmSetzen` in `app.js`, `#szfilm` in `app.css`).
- Dateien auf dem Pi: `/share/kino/genre/` (`genre.json` = welche Kategorie welche Datei, wie weit das Bild in der geöffneten Kategorie nach
  oben rutscht, `stand` für den Browser-Zwischenspeicher). Neue Bilder: `stand` in `genre.json` ändern.
- Bewusst kein `<video>`: der Fernseher hat dafür nur einen Abspieler, der für Filme und Musik frei bleiben soll.
- Im leichten Modus (`LEICHT`, Jonas) bleibt es beim ruhigen Bild. Fehlt `genre.json`, laufen wie früher die gezeichneten Teilchen (`FX`).
- Stand davor auf dem Pi: `app.js.bak_vor_genrevideos_23-12-2026`, `app.css.bak_vor_genrevideos_23-12-2026`.

## Schneller Start, kein Intro (seit 16.11.2026)

- Das Start-Intro ist entfernt (Wunsch Lukas: nervt auf Dauer, lauter Ton). Die Datei `/share/kino/intro.mp4` wird nicht mehr geladen.
- Beim Start gehen alle Anfragen der Startseite sofort gleichzeitig los (`vorabStarten` in `app.js`: Bibliotheken, Weiterschauen,
  Neu, Kategorien, Film-Index, `bewertungen.json`, `plexfilme.json`) statt nacheinander. Der Ablauf danach ist unverändert –
  er bekommt nur Antworten, die schon unterwegs sind (einmalig, höchstens 15 s alt; ging eine schief, fragt er normal neu).
  „Empfohlen“ wird im Hintergrund berechnet, der Start wartet nicht mehr darauf.
- Gemessen im Browser mit nachgestelltem Jellyfin (150 ms je Antwort): Startseite nach 1,11 s → 0,44 s. Aussehen unverändert.
- Eingespielt mit `werkzeuge/kino_web_patch_1611.py ORDNER` (läuft gleich im Repo und auf dem Pi, vergleicht sich über Prüfsummen).
