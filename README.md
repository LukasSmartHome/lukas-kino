# Lukas Kino

Eigene, werbefreie Startseite für Lukas' TCL-Fernseher (Google TV, Android 14).

- Großes Hintergrundbild, Uhrzeit links oben, Bildname bzw. Land rechts oben.
- Unten die App-Kacheln mit den echten Bannern der Apps; gedrückt halten = verschieben (OK legt ab), nochmal halten = „Deinstallieren“ darüber (hoch, dann OK).
- Hoch: nur das Bild. Runter: Kacheln zurück. Nochmal runter: Suche nach Apps und Spielen. Home oder Zurück: an den Anfang.
- PlayStation-Kachel wechselt auf HDMI 2.
- Beim Einschalten steht alles sofort da (seit 16.11.2026 kein Einflug der Kacheln und kein Zoom mehr – das ruckelte, weil der Fernseher genau dann aufwacht). Das Hintergrundbild wird nur neu geladen, wenn es ein anderes ist.
- Filme: eine geöffnete Kategorie zeigt seit 16.11.2026 (1.0.54) alle Filme als Poster-Wand über den ganzen Bildschirm (9 nebeneinander, Name der Kategorie groß oben, die am besten bewerteten zuerst) statt Reihen nach Jahren. Filmreihen (Jellyfin-Sammlungen, die keine Genre-Kategorie sind, z. B. Star Wars, Eberhofer) stehen in der neuen Kachel „Sammlungen“ ganz vorn in den Kategorien und zusätzlich als eine Kachel im passenden Genre (ab 2 Filmen der Reihe in diesem Genre). Jellyfin legt die Filmreihen selbst an (Bibliothek Filme: „Filme automatisch zu Sammlungen hinzufügen“, braucht mindestens 2 Filme der Reihe).
- Kein Start-Intro mehr und kein Sprach-Teil („Claude am Fernseher“): Mikrofon-Dienst und Mikrofon-Rechte sind seit 16.11.2026 aus (`Sprache.AN = false`, Dienst im Manifest `enabled="false"`).

## Aufbau

- Ganz normale Android-Oberfläche ohne WebView (seit 1.0.11, vorher eine Webseite in einer WebView – brauchte über 250 MB).
- `MainActivity.java` – Bühne 1920x1080 (wird auf den Bildschirm skaliert), Zustände, Tasten, Apps, Hintergründe.
- `Kachel.java` – eine App-Kachel mit Schatten, Banner oder Glas, Verschiebe-Pfeilen und „Deinstallieren“.
- `KachelKunst.java` – selbst gezeichnete Bilder für „Filme“ (Projektor-Licht, gelbe Abspiel-Scheibe) und den HDMI-Eingang der PlayStation (blau, Schild „HDMI 2“). Eigene Formen, keine Marken-Logos. Einmal gezeichnet, dann wie ein App-Banner.
- `Glas.java` – Milchglas: kleine verwischte Kopie des Hintergrunds, jedes Glas-Element zeichnet seinen Ausschnitt.
- `Hintergrund.java` – Hintergrundbild mit Überblendung, sonst der gezeichnete Sonnenuntergang.
- `Beschriftung.java` (Uhr, Bildname), `Pille.java` (Suchfeld, Meldung), `Symbole.java`, `SvgPfad.java`, `Ani.java`, `Schriften.java`.
- `UmzugDienst.java` – einmalig: übernimmt die Kachel-Reihenfolge aus der alten Web-Version (eigener Prozess, beendet sich selbst).
- Schrift: Inter Tight (SIL Open Font License, `assets/fonts/OFL-InterTight.txt`).
- Hintergrundbilder liegen nur auf dem Fernseher in `Android/data/de.lukas.kino/files/hintergruende/` (nicht im Repository). Der Dateiname ohne Endung wird rechts oben angezeigt; beginnt er mit `_`, wird nichts angezeigt.

## Filmbereich (Kachel „Filme“)

Eigene Oberfläche für die Filme auf dem Jellyfin-Server im Heimnetz (`http://192.168.178.44:8096`, Raspberry Pi).

- `FilmeActivity.java` – Bühne 1920x1080: großes Hintergrundbild des ausgewählten Films, Logo bzw. Titel, Jahr, Dauer, FSK, Bewertung, Inhalt. Darunter Reihen nur mit Postern (kein Text): Weiterschauen, Neu, Kategorien, jede Kategorie einzeln, Alle Filme. OK = Details mit Abspielen/Fortsetzen/Von vorne, Kategorie öffnen = alle Filme der Kategorie.
- `PlayerActivity.java` – eigener Player (Media3/ExoPlayer, Direct Play der Originaldatei): OK Pause/Weiter, links/rechts spulen (halten = schneller), hoch/runter Ton und Untertitel, Zurück beendet. Meldet den Fortschritt alle 10 s an Jellyfin.
- `Jellyfin.java` – Anmeldung nur per Quick Connect (Code am Fernseher, in Jellyfin bestätigen), Listen, Bilder, Wiedergabe-Meldungen.
- `Katalog.java` – seit 23.12.2026: alle Filme einmal im Speicher (aus `katalog.json` vom Pi und Jellyfin). Kategorien und Filmreihen öffnen damit sofort.
- `Suche.java` – Suche wie bei Netflix (seit 23.12.2026): Titel, Schauspieler, Regie, Themen („Weltraum“, „Haie“), Kategorien, Jahrzehnte, Beschreibung und Tippfehler. Dieselben Regeln stehen in `lg/web/app.js`; beide Fassungen müssen gleich bleiben.
- `GenreVideo.java` – seit 1.0.77 (23.12.2026): bewegter Hintergrund der Kategorien. Ein tonloses Video (6 s, Schleife ohne Ruck) läuft unter der
  Bühne, sobald man kurz auf einer Kategorie steht oder sie öffnet. Die Dateien kommen vom Pi (`/share/kino/genre/`, Verzeichnis `genre.json`)
  und werden einmal in den Zwischenspeicher der App kopiert. Vor jedem Film, Trailer oder App-Wechsel wird der Decoder freigegeben (`aus()`),
  nach etwa 10 Minuten ohne Taste hält das Video an. Fehlt `genre.json`, erscheinen wie früher die gezeichneten Teilchen (`GenreEffekt.java`).
  Seit 1.0.79 (24.12.2026) geht das Bild links weiter, und jede Kategorie hat ihren eigenen Schriftzug (`…_titel.webp`, `titel` in
  `genre.json`): gleiche Schrift, Größe und Stelle, aber aus dem Stoff ihres Bildes (`schriftzug()` in `FilmeActivity.java`). Darüber
  liegen nur helle Verläufe (`hell`). Ohne `titel` in `genre.json` bleibt alles wie davor: Text und dunkle Verläufe.
- `Filmseite.java` – seit 1.0.79: Hintergrund der neuen Filmansicht (Szenenbild rechts mit eigenem Platz, links und unten auslaufend,
  Farben des Films dahinter), einmal je Film gerechnet. Der Text dazu steht in `filmSeite()` (`FilmeActivity.java`), immer in denselben
  Zeilen, unten „Passt dazu“. Welche Kategorien sie bekommen, sagt `ansicht` in `katalog.json`. Text darf nur bis 830 px gehen, danach
  kommen Gesichter: Die Zeile mit Jahr, Schildern und Note ist bei allen 904 Filmen höchstens 788 px breit. „Ripping-Station“ steht
  deshalb hier nicht im Schild (44 Filme liefen bis 966 px), sondern unten neben der Regie. Beim Durchblättern bleibt es im Schild.
- Breite Kacheln (Querformat) überall, wo man hineingeht (Kategorien, Sammlungen, Filmreihen, Gesehen): `quer`, `quer_reihen` und
  `quer_einzeln` in `katalog.json`. Beim Durchblättern bleibt alles hochkant.
- `Bilder.java` – sparsamer Bildlader (RGB_565, 40 MB Zwischenspeicher), weil der Fernseher nur 2,4 GB Arbeitsspeicher hat.

## Bauen

GitHub Actions baut bei jedem Push die APK und hängt sie als `lukas-kino.apk` an ein Release.
Der Schlüssel in `signing/` ist absichtlich öffentlich: Er sorgt nur dafür, dass neue Versionen über die alte installiert werden können.

Einspielen per ADB: APK nach `/data/local/tmp/` laden, `pm install -r …`, danach sofort
`am start -a android.intent.action.MAIN -c android.intent.category.HOME` – sonst liegt nach der Installation die App darunter vorn (z. B. Netflix).

## Startseite

Lukas Kino ist die einzige Startseite: Die Google-TV-Startseite (`com.google.android.apps.tv.launcherx`) und `com.google.android.tungsten.setupwraith` sind per `pm disable-user --user 0` abgeschaltet, dadurch landet die Home-Taste direkt hier.
Rückgängig: `pm enable com.google.android.apps.tv.launcherx` und `pm enable com.google.android.tungsten.setupwraith`.

Home und Zurück springen immer an den Anfang (erste Kachel).

Reserve: Der Bedienungshilfe-Dienst `StartseitenWaechter` holt Lukas Kino nach vorn, falls die Google-Startseite doch wieder aufgeht (z. B. nach einem Update), und einmal nach dem Hochfahren. Auf TCL braucht er `appops set de.lukas.kino AUTO_START allow`, sonst wird er nicht gestartet.

## Musik und Karaoke (seit 04.11.2026)

Der ganze Musik-Bereich steckt in `lg/web/musik.js` (gleich für LG und TCL). Am TCL zeigt `MusikActivity` die Seite
`musik.html` vom Pi (Port 8098) in einer WebView, am LG lädt `app.js` die Datei nach.

- Karaoke: oben die ganze Zeile (HTML, das gesungene Wort wird gelb aufgedeckt), darunter die nächste, unten die Wellen.
  Zeiten pro Zeile aus LRCLIB (`/share/kino/karaoke`), Wörter nach dem Gesangstempo des Liedes geschätzt
  (dichteste Zeilen = Sekunden pro Silbe); ist bis zur nächsten Zeile Luft, wartet die Zeile fertig gelb.
  Genaue Wort-Zeiten später aus `/karaoke/wort/*.json` werden automatisch bevorzugt.
- Schnell auf dem Fernseher: Hintergrund-Schlieren in einer 240x135-Canvas, eine einzige Bild-Schleife, Katalog im
  localStorage (Startseite sofort, Jellyfin im Hintergrund), kleine Künstlerbilder (`/musik/kuenstler_klein`),
  Schrift-Teilmenge `fonts/InterTight-musik.woff2` (40 KB), WebView am TCL mit Zwischenspeicher.
