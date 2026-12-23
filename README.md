# Bilder und Videos der Kategorien

Vorlagen von Lukas (mit ChatGPT gemacht, 23.12.2026), fertig gebaut mit `werkzeuge/genre_kunst/genre_medien.py` im Zweig `filme`.

- `genre/` → auf dem Pi nach `/share/kino/genre/`: `genre.json`, je Kategorie ein Video (TCL) und ein bewegtes WebP (LG)
- `kachel/`, `breit/` → `genre_bilder_hochladen.py <Ordner> --los` setzt sie in Jellyfin
