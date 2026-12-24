/*
 * Lukas Kino für die LG-Fernseher (webOS) – Web-Version der Kino-Oberfläche aus der Android-App
 * (FilmeActivity, PlayerActivity, Suche, Jellyfin). Läuft in der offiziellen Jellyfin-App aus dem LG Store:
 * Dort wird als Server http://192.168.178.44:8123/local/kino eingetragen. Die App lädt dann
 * /local/kino/web/index.html als Vollbild – und das ist diese Oberfläche.
 *
 * Bedienung wie am TCL: Pfeile, OK, Zurück (461). Links in einer Reihe = Glas-Seitenleiste.
 * Die Magic-Remote-Maus geht auch: Antippen öffnet, ganz an den linken Rand = Seitenleiste.
 *
 * Hier stehen keine Schlüssel: /local ist ohne Anmeldung lesbar. Der Jellyfin-Schlüssel entsteht
 * am Fernseher per Quick Connect und liegt nur dort (localStorage).
 */
(function () {
  'use strict';

  // ------------------------------------------------------------------ Einstellungen

  const parameter = {};
  location.search.replace(/^\?/, '').split('&').forEach(function (p) {
    if (!p) return;
    const t = p.split('=');
    parameter[decodeURIComponent(t[0])] = decodeURIComponent(t.slice(1).join('=') || '');
  });

  const SERVER = (parameter.server || 'http://192.168.178.44:8096').replace(/\/+$/, '');
  // Home Assistant (für die Merkliste): gleicher Rechner wie diese Seite, Port 8123
  const HA = (parameter.ha || (location.protocol + '//' + (location.hostname || '192.168.178.44') + ':8123')).replace(/\/+$/, '');

  // Wer schaut an diesem Fernseher? Steht in der Server-Adresse der LG-App:
  //   http://192.168.178.44:8098        -> Eltern (Wohnzimmer, Moni und Uli gemeinsam)
  //   http://192.168.178.44:8098/jonas  -> Jonas
  //   http://192.168.178.44:8098/lukas  -> Lukas
  // ich = Namen, die in HA zu diesem Fernseher gehören (Bewertungen, Verlauf, Merkliste).
  // ohneTon = Tonformate, die der Fernseher im Browser nicht abspielt – die wandelt der Pi um.
  const PERSONEN = {
    eltern: { name: 'Eltern', ha: 'Eltern', ich: ['Moni', 'Uli', 'Eltern'], listen: ['Moni', 'Uli', 'Eltern'], ohneTon: ['truehd', 'mlp'] },
    jonas: { name: 'Jonas', ha: 'Jonas', ich: ['Jonas'], listen: ['Jonas'], ohneTon: ['dts', 'dca', 'truehd', 'mlp'], leicht: true },
    lukas: { name: 'Lukas', ha: 'Lukas', ich: ['Lukas'], listen: ['Lukas'], ohneTon: ['truehd', 'mlp'] }
  };
  const PERSON = (function () {
    let k = String(parameter.person || '').toLowerCase();
    if (!PERSONEN[k]) {
      const m = String(location.pathname || '').match(/\/(eltern|jonas|lukas)\//i);
      k = m ? m[1].toLowerCase() : 'eltern';
    }
    return Object.assign({ schluessel: k }, PERSONEN[k]);
  })();
  // Leichter Modus (ohne Glas-Unschärfe und große Schatten) für schwächere Fernseher; ?leicht=1/0 erzwingt
  const LEICHT = parameter.leicht === '1' || (parameter.leicht !== '0' && !!PERSON.leicht);
  if (LEICHT) document.documentElement.classList.add('leicht');
  const CLIENT = 'Lukas Kino Web';
  const VERSION = '1.0.0';
  const GELB = '#F2B705';

  // Maße der Bühne (wie in der Android-App)
  const PW = 196, PH = 294;   // Poster 2:3
  const QW = 352, QH = 198;   // Querformat 16:9
  const ABSTAND = 26, LINKS = 110, REIHE_Y = 668;
  const POSTER = 0, QUER = 1;

  const FELDER = 'Overview,Genres,OfficialRating,CommunityRating,ProductionYear,RunTimeTicks,'
    + 'ImageTags,BackdropImageTags,UserData,ChildCount,OriginalTitle,ParentBackdropImageTags,DateCreated,PremiereDate,EndDate,ProviderIds,RemoteTrailers,Tags,Width,Height';
  const FELDER_FOTO = 'ImageTags,ChildCount,DateCreated,PremiereDate,RunTimeTicks,UserData,Width,Height';

  const FARBEN = {
    'Action': '#E3261B', 'Komödien': '#FFC61A', 'Horror': '#4A0F5E', 'Thriller': '#3B414B',
    'Science-Fiction': '#1592C4', 'Krimi': '#1D438F', 'Drama': '#8E2345', 'Abenteuer': '#2E8B3F',
    'Fantasy': '#6A3DE8', 'Mystery': '#2F6E73', 'Liebesfilme': '#E8508D', 'Familie & Animation': '#3E9BF0',
    'Kindheit': '#3E9BF0', 'Familie und Animation': '#3E9BF0', 'Kriegsfilme': '#5E6B2B', 'Historienfilme': '#9C7442', 'Western': '#E9A23B',
    'Space': '#3A2C86'
  };

  // Oben in der Seitenleiste die Apps des Fernsehers (seit 04.11.2026, wie am TCL), dann Suche und die Bereiche.
  // Öffnen geht über den Webhook an Automation 84 (art=app) – die startet die App am Fernseher dieser Person.
  // Seit 04.11.2026 mittags wie am TCL (1.0.47): Spotify ganz oben, keine Überschrift, Reiter Musik unter Serien.
  const APPS = [
    { name: 'Spotify', app: 'spotify' },
    { name: 'Prime Video', app: 'prime' },
    { name: 'Netflix', app: 'netflix' },
    { name: 'YouTube', app: 'youtube' }
  ];
  const LEISTE = APPS.map(function (a) { return a.name; }).concat(['Suche', 'Filme', 'Serien', 'Musik', 'Merkliste', 'Empfohlen', 'Fotos']);
  // Oberkante des Leisten-Eintrags i (11 Einträge, Schritt 84, zwischen Apps und Suche 24 px Luft für die Linie).
  // Ohne Überschrift beginnt die Leiste oben; Abstand oben und unten zum Glasrand gleich (je 28 px).
  function leisteTop(i) { return 28 + 84 * i + (i >= APPS.length ? 24 : 0); }
  const BEREICHE = ['filme', 'serien', 'musik', 'merkliste', 'empfohlen', 'fotos'];
  const TASTEN = [
    ['a', 'b', 'c', 'd', 'e', 'f'], ['g', 'h', 'i', 'j', 'k', 'l'], ['m', 'n', 'o', 'p', 'q', 'r'],
    ['s', 't', 'u', 'v', 'w', 'x'], ['y', 'z', 'ä', 'ö', 'ü', 'ß'], ['1', '2', '3', '4', '5', '6'],
    ['7', '8', '9', '0', '-', '.']];
  const SUCH_SPALTEN = 5;

  const A = { LADEN: 'laden', ANMELDEN: 'anmelden', FEHLER: 'fehler', LISTE: 'liste', DETAIL: 'detail', SUCHE: 'suche', FOTO: 'foto' };

  // ------------------------------------------------------------------ kleine Helfer

  function speicherLesen(k) {
    try { return window.localStorage.getItem(k); } catch (e) { return null; }
  }

  function speicherSetzen(k, v) {
    try {
      if (v == null) window.localStorage.removeItem(k);
      else window.localStorage.setItem(k, v);
    } catch (e) { /* kein Speicher – dann eben nur für diese Sitzung */ }
  }

  function div(klasse, text) {
    const d = document.createElement('div');
    if (klasse) d.className = klasse;
    if (text != null) d.textContent = text;
    return d;
  }

  function svg(inhalt, klasse) {
    return '<svg' + (klasse ? ' class="' + klasse + '"' : '') + ' viewBox="0 0 24 24" fill="none" stroke="currentColor" '
      + 'stroke-width="2" stroke-linecap="round" stroke-linejoin="round">' + inhalt + '</svg>';
  }

  const APP_SYMBOL = '<path d="M14 3.5h6.5V10M20.5 3.5L11.5 12.5"/><path d="M18.5 14v4.5a2 2 0 0 1-2 2h-11a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2H10"/>';
  const SYMBOLE = [
    '<circle cx="11" cy="11" r="6.5"/><path d="M20 20l-4.2-4.2"/>',
    '<rect x="3" y="5" width="18" height="14" rx="3"/><path d="M10 9l5 3-5 3z"/>',
    '<rect x="3" y="7" width="18" height="11" rx="2.5"/><path d="M8.5 3L12 7l3.5-4M8 21h8"/>',
    '<path d="M9 17.5V6l10.5-2v11.5M9 9.5l10.5-2"/><circle cx="6.6" cy="17.5" r="2.4"/><circle cx="17.1" cy="15.5" r="2.4"/>',
    '<path d="M6.5 3.5h11a1 1 0 0 1 1 1v16l-6.5-4.2-6.5 4.2v-16a1 1 0 0 1 1-1z"/>',
    '<path d="M12 3.2l2.7 5.5 6 .9-4.35 4.2 1 6-5.35-2.8-5.35 2.8 1-6L3.3 9.6l6-.9z"/>',
    '<rect x="3" y="5" width="18" height="14" rx="3"/><path d="M3.5 17L9 11.5l4 4 2.5-2.5 5 4.5"/><circle cx="16.2" cy="9.2" r="1.6"/>'
  ];

  function begrenzen(v, a, b) { return Math.max(a, Math.min(b, v)); }

  function zeit(sek) {
    sek = Math.max(0, Math.floor(sek || 0));
    const h = Math.floor(sek / 3600), m = Math.floor((sek % 3600) / 60), s = sek % 60;
    const zz = function (n) { return (n < 10 ? '0' : '') + n; };
    return h > 0 ? h + ':' + zz(m) + ':' + zz(s) : m + ':' + zz(s);
  }

  function dauer(ticks) {
    const min = Math.floor((ticks || 0) / 600000000);
    if (min <= 0) return null;
    const std = Math.floor(min / 60), rest = min % 60;
    return std > 0 ? std + ' Std. ' + rest + ' Min.' : rest + ' Min.';
  }

  function fsk(r) {
    if (!r) return null;
    const z = String(r).replace(/[^0-9]/g, '');
    return z ? 'FSK ' + z : null;
  }

  const MONATE = ['Januar', 'Februar', 'März', 'April', 'Mai', 'Juni', 'Juli', 'August', 'September', 'Oktober', 'November', 'Dezember'];

  function datum(e) {
    let d = e.PremiereDate || e.DateCreated || '';
    if (d.length < 10) return null;
    const t = d.substring(0, 10).split('-');
    const m = parseInt(t[1], 10), tag = parseInt(t[2], 10);
    if (!m || !tag) return null;
    return tag + '. ' + MONATE[begrenzen(m - 1, 0, 11)] + ' ' + t[0];
  }

  function mischen(a, b, t) {
    const pa = parseInt(a.slice(1), 16), pb = parseInt(b.slice(1), 16);
    const k = function (x, s) { return (x >> s) & 255; };
    const r = Math.round(k(pa, 16) + (k(pb, 16) - k(pa, 16)) * t);
    const g = Math.round(k(pa, 8) + (k(pb, 8) - k(pa, 8)) * t);
    const bl = Math.round(k(pa, 0) + (k(pb, 0) - k(pa, 0)) * t);
    return '#' + ((1 << 24) | (r << 16) | (g << 8) | bl).toString(16).slice(1);
  }

  function farbVerlauf(f) {
    return 'radial-gradient(circle 1300px at 1450px 300px, ' + f + ' 0%, ' + mischen(f, '#050608', 0.55) + ' 55%, #050608 100%)';
  }

  // ------------------------------------------------------------------ Gerät

  let geraetId = speicherLesen('lk_geraet');
  if (!geraetId) {
    geraetId = 'lukaskino-web-' + Math.random().toString(36).slice(2, 10);
    speicherSetzen('lk_geraet', geraetId);
  }
  const istWebos = /web0s|webos/i.test(navigator.userAgent);

  function geraetName() {
    // eindeutiger Name je Fernseher (in Jellyfin unter Geräte/Aktivität zu sehen)
    let n = parameter.name || ('Kino ' + PERSON.name);
    n = String(n).replace(/ä/g, 'ae').replace(/ö/g, 'oe').replace(/ü/g, 'ue').replace(/ß/g, 'ss');
    return n.replace(/[^\x20-\x7e]/g, '').replace(/"/g, '') || 'LG Fernseher';
  }

  // ------------------------------------------------------------------ Jellyfin

  // Vorab laden (16.11.2026): Beim Start gehen alle Anfragen der Startseite sofort gleichzeitig los (vorabStarten),
  // statt nacheinander. Der normale Ablauf bleibt gleich - er bekommt nur Antworten, die schon unterwegs sind.
  const vorab = { an: false, jf: {}, datei: {} };

  /** Vorab geholte Datei (bewertungen.json, plexfilme.json) genau einmal und nur frisch (15 s) hergeben. */
  function vorabDatei(name) {
    const v = vorab.datei[name];
    if (!v) return null;
    delete vorab.datei[name];
    return Date.now() - v.zeit < 15000 ? v.p : null;
  }

  const jf = {
    token: speicherLesen('lk_token'),
    benutzer: speicherLesen('lk_user'),

    angemeldet: function () { return !!(this.token && this.benutzer); },

    abmelden: function () {
      this.token = null;
      this.benutzer = null;
      speicherSetzen('lk_token', null);
      speicherSetzen('lk_user', null);
    },

    auth: function () {
      let s = 'MediaBrowser Client="' + CLIENT + '", Device="' + geraetName() + '", DeviceId="' + geraetId
        + '", Version="' + VERSION + '"';
      if (this.token) s += ', Token="' + this.token + '"';
      return s;
    },

    anfrage: async function (methode, pfad, body, alsText) {
      const opt = { method: methode, headers: { 'Authorization': this.auth(), 'Accept': 'application/json' } };
      let timer = 0;
      if (window.AbortController) {
        const ctrl = new AbortController();
        opt.signal = ctrl.signal;
        timer = setTimeout(function () { ctrl.abort(); }, 20000);
      }
      if (body !== undefined) {
        opt.headers['Content-Type'] = 'application/json';
        opt.body = JSON.stringify(body);
      }
      try {
        const r = await fetch(SERVER + pfad, opt);
        if (r.status === 401 && this.token) this.abmelden();
        if (!r.ok) {
          const f = new Error('Jellyfin ' + r.status + ' ' + pfad);
          f.status = r.status;
          throw f;
        }
        const t = await r.text();
        if (alsText) return t;
        return t ? JSON.parse(t) : {};
      } finally {
        clearTimeout(timer);
      }
    },

    liste: function (pfad) {
      const self = this;
      const eintraege = function (o) { return o ? (o.Items || []) : []; };
      const frisch = function () { return self.anfrage('GET', pfad).then(eintraege); };
      if (vorab.an) {
        // Vorab: Anfrage starten und unter ihrem Pfad merken
        const p = self.anfrage('GET', pfad);
        vorab.jf[pfad] = { zeit: Date.now(), p: p };
        return p.then(eintraege);
      }
      const v = vorab.jf[pfad];
      if (v) {
        // genau einmal und nur frisch (15 s); ging sie schief, ganz normal neu fragen
        delete vorab.jf[pfad];
        if (Date.now() - v.zeit < 15000) return v.p.then(eintraege, frisch);
      }
      return frisch();
    },

    weiterschauen: function () {
      // Was dieses Profil als gesehen führt – auch selbst so markiert, um einen abgebrochenen Film loszuwerden –
      // steht nicht mehr in Weiterschauen (Wunsch Lukas 16.11.2026). Die Stelle zum Fortsetzen bleibt bei Jellyfin erhalten.
      return this.liste('/UserItems/Resume?userId=' + this.benutzer + '&mediaTypes=Video&includeItemTypes=Movie&limit=24&fields='
        + FELDER + '&enableImageTypes=Primary,Backdrop,Logo').then(function (l) {
        return l.filter(function (e) { return e && !istGesehen(e); });
      });
    },
    neu: function () {
      // nur Filme in guter Qualität (Jellyfin-Tag „Blu-ray“, ab Full HD – setzt kino_pflege.py qualitaet): DVDs stehen
      // weiter in ihren Kategorien, aber nicht mehr vorne bei „Neu“ (Wunsch Lukas 21.11.2026)
      return this.liste('/Items?userId=' + this.benutzer + '&includeItemTypes=Movie&recursive=true&sortBy=DateCreated'
        + '&sortOrder=Descending&tags=Blu-ray&limit=40&fields=' + FELDER);
    },
    sammlungen: function () {
      return this.liste('/Items?userId=' + this.benutzer + '&includeItemTypes=BoxSet&recursive=true&sortBy=SortName&fields=ChildCount');
    },
    inhalt: function (id) {
      return this.liste('/Items?userId=' + this.benutzer + '&parentId=' + id
        + '&includeItemTypes=Movie&sortBy=PremiereDate,SortName&sortOrder=Descending&fields=' + FELDER);
    },
    alle: function () {
      return this.liste('/Items?userId=' + this.benutzer + '&includeItemTypes=Movie&recursive=true&sortBy=SortName&fields=' + FELDER);
    },
    bibliotheken: function () { return this.liste('/UserViews?userId=' + this.benutzer); },
    serienWeiterschauen: function () {
      return this.liste('/UserItems/Resume?userId=' + this.benutzer + '&mediaTypes=Video&includeItemTypes=Episode&limit=24&fields=' + FELDER);
    },
    naechsteFolgen: function () {
      return this.liste('/Shows/NextUp?userId=' + this.benutzer + '&limit=24&fields=' + FELDER);
    },
    serien: function () {
      return this.liste('/Items?userId=' + this.benutzer + '&includeItemTypes=Series&recursive=true&sortBy=SortName&fields=' + FELDER);
    },
    neueSerien: function () {
      return this.liste('/Items?userId=' + this.benutzer + '&includeItemTypes=Series&recursive=true'
        + '&sortBy=DateLastContentAdded,DateCreated&sortOrder=Descending&limit=30&fields=' + FELDER);
    },
    staffeln: function (serie) {
      return this.liste('/Shows/' + serie + '/Seasons?userId=' + this.benutzer + '&fields=' + FELDER);
    },
    folgen: function (serie, staffel) {
      return this.liste('/Shows/' + serie + '/Episodes?userId=' + this.benutzer + '&seasonId=' + staffel + '&fields=' + FELDER);
    },
    // Oberste Ebene der Fotos nur nach Name: die Datums-Sortierung kostet am Pi mehrere Sekunden
    fotoWurzel: function (id) {
      return this.liste('/Items?userId=' + this.benutzer + '&parentId=' + id + '&sortBy=SortName&fields=ChildCount,ImageTags,DateCreated,PremiereDate');
    },
    // Erstes Foto eines Ordners: erst direkt (ca. 40 ms), sonst in Unterordnern – ohne Sortierung (sortiert ca. 5 s)
    erstesFoto: async function (ordner) {
      // nur Fotos, die schon ein Vorschaubild haben (imageTypes=Primary) – der Scan erzeugt sie erst nach und nach
      let a = await this.liste('/Items?userId=' + this.benutzer + '&parentId=' + ordner
        + '&includeItemTypes=Photo&imageTypes=Primary&limit=1&fields=ImageTags');
      if (!a.length) {
        a = await this.liste('/Items?userId=' + this.benutzer + '&parentId=' + ordner
          + '&recursive=true&includeItemTypes=Photo&imageTypes=Primary&limit=1&fields=ImageTags');
      }
      return a[0] || null;
    },
    ordner: function (id) {
      return this.liste('/Items?userId=' + this.benutzer + '&parentId=' + id
        + '&sortBy=IsFolder,PremiereDate,DateCreated,SortName&sortOrder=Ascending&fields=' + FELDER_FOTO);
    },
    /** In Portionen (24.12.2026): Über 900 Filme auf einmal auszupacken hielt den LG fast 0,4 s an – mitten im Blättern. */
    suchIndex: async function () {
      const alle = [], da = {}, n = 120;
      for (let ab = 0; ab < 30000; ab += n) {
        const l = await this.liste('/Items?userId=' + this.benutzer + '&includeItemTypes=Movie,Series&recursive=true&sortBy=SortName,DateCreated'
          + '&enableTotalRecordCount=false&startIndex=' + ab + '&limit=' + n + '&fields=' + FELDER);
        l.forEach(function (e) {
          if (!e || da[e.Id]) return;
          da[e.Id] = true;
          alle.push(e);
        });
        if (l.length < n) break;
        await inRuhe();
      }
      return alle;
    },
    film: function (id) {
      return this.anfrage('GET', '/Items/' + id + '?userId=' + this.benutzer + '&fields=' + FELDER + ',MediaSources,MediaStreams');
    },
    streamUrl: function (id, quelle) {
      return SERVER + '/Videos/' + id + '/stream?static=true&mediaSourceId=' + encodeURIComponent(quelle)
        + '&deviceId=' + encodeURIComponent(geraetId) + '&ApiKey=' + this.token + '&api_key=' + this.token;
    },
    // Über den Pi: Bild wird nur umverpackt (kein Umrechnen), der Ton wird zu Dolby Digital 5.1 (AC3) –
    // oder ebenfalls nur kopiert, wenn die gewählte Spur schon AC3/E-AC3/AAC ist.
    hlsUrl: function (id, quelle, sitzung, tonIndex) {
      let u = SERVER + '/Videos/' + id + '/master.m3u8?MediaSourceId=' + encodeURIComponent(quelle)
        + '&DeviceId=' + encodeURIComponent(geraetId) + '&PlaySessionId=' + encodeURIComponent(sitzung)
        + '&VideoCodec=hevc,h264,av1&AudioCodec=ac3,eac3,aac,mp3&AllowVideoStreamCopy=true&AllowAudioStreamCopy=true'
        + '&TranscodingMaxAudioChannels=6&AudioBitrate=640000&SegmentContainer=mp4&MinSegments=1&RequireAvc=false'
        + '&ApiKey=' + this.token + '&api_key=' + this.token;
      if (tonIndex != null && tonIndex >= 0) u += '&AudioStreamIndex=' + tonIndex;
      return u;
    }
  };

  // Bilder (Jellyfin liefert sie ohne Anmeldung)
  function mitTag(tag) { return tag ? '&tag=' + tag : ''; }
  function posterUrl(id, tag, h) { return SERVER + '/Items/' + id + '/Images/Primary?fillHeight=' + h + '&quality=90' + mitTag(tag); }
  function hintergrundBild(id, tag) {
    return SERVER + '/Items/' + id + '/Images/Backdrop/0?fillWidth=' + (LEICHT ? 1280 : 1920) + '&quality=' + (LEICHT ? 80 : 85) + mitTag(tag);
  }
  // Gezeichnete Genre-Bilder (Kachel und Hintergrund einer Kategorie): beste Qualität, damit die weichen Farbverläufe
  // keine Streifen zeigen (Meldung Lukas 16.11.2026). Höhe wie bei den Filmpostern: Gezeigt werden höchstens 323 Punkte,
  // mit 588 stand der LG beim Erreichen der Reihe „Kategorien“ jedes Mal 0,3 s (gemessen 24.12.2026).
  function genreKachel(id, tag) { return SERVER + '/Items/' + id + '/Images/Primary?fillHeight=330&quality=96' + mitTag(tag); }
  function genreHintergrund(id, tag) {
    return SERVER + '/Items/' + id + '/Images/Backdrop/0?fillWidth=' + (LEICHT ? 1280 : 1920) + '&quality=96' + mitTag(tag);
  }
  function logoBild(id, tag) { return SERVER + '/Items/' + id + '/Images/Logo?fillHeight=220&quality=90' + mitTag(tag); }
  function querUrl(id, tag, b) { return SERVER + '/Items/' + id + '/Images/Primary?fillWidth=' + b + '&quality=85' + mitTag(tag); }
  function fotoUrl(id, tag) { return SERVER + '/Items/' + id + '/Images/Primary?maxWidth=1920&maxHeight=1080&quality=90' + mitTag(tag); }

  function tag(e, art) { return (e && e.ImageTags && e.ImageTags[art]) || null; }
  function hintergrundTag(e) { return e && e.BackdropImageTags && e.BackdropImageTags.length ? e.BackdropImageTags[0] : null; }
  function typ(e) { return e ? e.Type || '' : ''; }
  function abspielbar(e) { const t = typ(e); return t === 'Movie' || t === 'Episode'; }
  function istOrdner(e) { const t = typ(e); return t === 'Folder' || t === 'PhotoAlbum' || t === 'CollectionFolder'; }
  function position(e) { return (e && e.UserData && e.UserData.PlaybackPositionTicks) || 0; }
  function gesehen(e) { return !!(e && e.UserData && e.UserData.Played); }

  function fortschritt(e) {
    const u = e && e.UserData;
    if (!u) return 0;
    let p = u.PlayedPercentage || 0;
    if (p <= 0) {
      const pos = u.PlaybackPositionTicks || 0, ges = e.RunTimeTicks || 0;
      if (pos > 0 && ges > 0) p = 100 * pos / ges;
    }
    return begrenzen(p / 100, 0, 1);
  }

  // ------------------------------------------------------------------ Suche wie bei Netflix (aus Suche.java, seit 23.12.2026)
  // Findet nicht nur Titel, sondern auch Themen („Weltraum“ → Star Wars, Attraction, Der Marsianer …), Schauspieler und
  // Regisseure, Kategorien, Jahre und Wörter aus der Beschreibung. Reihenfolge: Titel > Person > Thema/Kategorie >
  // Beschreibung. Tippfehler sind erlaubt, aber nur eng und nur, wenn es sonst (fast) nichts Passendes gibt.
  // Alles wird einmal vorbereitet (Index), eine Suche über 900 Filme dauert dann nur wenige Millisekunden.
  // Gleiche Regeln wie am TCL – wer hier etwas ändert, ändert es auch in Suche.java.

  const Suche = (function () {
    const TITEL = 1, PERSON = 2, THEMA = 3, INHALT = 4, AEHNLICH = 5;
    const KATEGORIE = 4300, KATEGORIE_ANFANG = 3500, MITTEN = 2200;

    /** Füllwörter: zählen nicht, wenn noch etwas anderes dasteht („Filme mit Hunden“ → Hunden). */
    const FUELL = ['film', 'filme', 'mit', 'ueber', 'von', 'der', 'die', 'das', 'den', 'dem', 'ein', 'eine', 'einem', 'und', 'im', 'in',
      'am', 'auf', 'zu', 'the', 'a', 'of', 'wo', 'was', 'gute', 'guter'];
    /** Themen, die auf halb Hollywood passen – als „verwandt“ sagen sie nichts. */
    const ALLERWELT = ['Familie', 'Liebe', 'Überleben', 'Roadtrip', 'Krieg', 'Mord', 'Slasher', 'Parodie & Satire', 'Wahre Begebenheit',
      'Superhelden', 'Teenager'];
    /** Alltagswörter → Kategorie („was Lustiges“, „gruselig“). Ab fünf Buchstaben reicht der Wortanfang. */
    const KATEGORIE_WORT = [
      ['komoedien', 'lustig', 'lustige', 'lustiges', 'witzig', 'comedy', 'lachen', 'komisch'],
      ['horror', 'gruselig', 'grusel', 'gruselfilm', 'gruselfilme', 'schocker', 'angst'],
      ['thriller', 'spannend', 'spannung', 'nervenkitzel'],
      ['liebesfilme', 'romantisch', 'romantik', 'romanze', 'romanzen', 'liebesfilm'],
      ['historienfilme', 'historisch', 'historie'],
      ['western', 'wildwest'],
      ['kindheit', 'zeichentrick', 'zeichentrickfilm', 'trickfilm', 'animationsfilm']];
    /** Wie man es sagt → wie es in den Daten steht. */
    const ANDERS = {
      'scifi': 'science fiction', 'sci fi': 'science fiction', 'sf': 'science fiction', 'formel 1': 'rennen', 'formel eins': 'rennen',
      'bully': 'herbig', 'arnie': 'schwarzenegger', 'schwarzi': 'schwarzenegger', 'sly': 'stallone', 'jlo': 'jennifer lopez',
      'u boot': 'uboot', 'wilder westen': 'western', '2 weltkrieg': 'zweiter weltkrieg', '1 weltkrieg': 'erster weltkrieg' };

    /** Kleinschreibung, Umlaute ausgeschrieben, Akzente weg, Satzzeichen weg, Leerzeichen zusammengefasst. */
    function normal(s) {
      if (!s) return '';
      let t = String(s).toLowerCase().replace(/ä/g, 'ae').replace(/ö/g, 'oe').replace(/ü/g, 'ue').replace(/ß/g, 'ss').replace(/&/g, ' und ');
      if (t.normalize) t = t.normalize('NFD').replace(/[\u0300-\u036f]+/g, '');
      return t.replace(/[^a-z0-9]+/g, ' ').trim();
    }

    // ---------------- Index

    function Index(themen) {
      this.alle = [];
      this.themen = themen;                               // [{ n: Name, w: [Suchwörter] }]
      this.themaZahl = themen.map(function () { return 0; });
      this.leuteZahl = new Map();                         // Name → Anzahl Filme
      this.leuteNormal = new Map();
    }

    /** x: { wert, titel, original, kategorie, reihe, genres, leute, themen, stark, inhalt, jahr, note } */
    Index.prototype.dazu = function (x) {
      const self = this, t = normal(x.titel);
      let o = normal(x.original);
      if (o === t) o = '';
      const e = { wert: x.wert, titel: ' ' + t + ' ', original: ' ' + o + ' ', titelK: t.replace(/ /g, ''), originalK: o.replace(/ /g, '') };
      e.worte = Array.from(new Set(t.split(' ').concat(o ? o.split(' ') : [])));
      let l = ' ';
      x.leute.forEach(function (n) {
        let nn = self.leuteNormal.get(n);
        if (nn === undefined) {
          nn = normal(n);
          self.leuteNormal.set(n, nn);
        }
        l += nn + '  ';
        self.leuteZahl.set(n, (self.leuteZahl.get(n) || 0) + 1);
      });
      e.leute = l;
      e.kategorie = ' ' + normal(x.kategorie) + ' ';
      e.kategorieName = x.kategorie || '';
      e.reihe = ' ' + normal(x.reihe) + ' ';
      e.gattung = ' ' + x.genres.map(normal).join(' ') + ' ';
      e.themen = x.themen;
      e.stark = x.stark;
      x.themen.forEach(function (i) { if (i >= 0 && i < self.themaZahl.length) self.themaZahl[i]++; });
      e.inhalt = ' ' + normal(x.inhalt) + ' ';
      e.jahrZahl = x.jahr || 0;
      e.jahr = String(x.jahr || 0);
      e.note = x.note || 0;
      this.alle.push(e);
    };

    /** Neueste Fassung eines Films einsetzen (gleiche Reihenfolge, gleiche Suchwörter). */
    Index.prototype.ersetzen = function (alt, neu) {
      this.alle.forEach(function (e) { if (e.wert === alt) e.wert = neu; });
    };

    // ---------------- Suchen

    /** Passt das Wort zu einem Thema? Ganz genau (auch gebeugt: „Hunden“) = 2, Wortanfang = 1, sonst 0. */
    // Beugung am Wortende. Nur diese – „weltr“ ist der Anfang von Weltraum und nicht „Welt“ mit Endung.
    const ENDUNG = ' e n s en er es em ';
    function themaPasst(t, w) {
      let best = 0;
      for (let i = 0; i < t.w.length; i++) {
        const s = t.w[i];
        if (s === w) return 2;
        if (w.length >= 4 && s.length >= 4 && w.indexOf(s) === 0 && ENDUNG.indexOf(' ' + w.slice(s.length) + ' ') >= 0) best = 2;
        else if (w.length >= 3 && s.indexOf(w) === 0) best = Math.max(best, s.length - w.length <= 2 && w.length >= 4 ? 2 : 1);
      }
      return best;
    }

    /** Wort in der Beschreibung: genau oder mit kurzer Endung („Hund“ → Hunde, aber nicht hundert). */
    function imInhalt(inhalt, w) {
      let i = -1;
      while ((i = inhalt.indexOf(w, i + 1)) >= 0) {
        if (inhalt[i - 1] === ' ' && inhalt.indexOf(' ', i) - i - w.length <= 2) return true;
      }
      return false;
    }

    function wortVorbereiten(w, letztes, ix) {
      const x = { w: w, s: ' ' + w, letztes: letztes, kategorie: null, von: 0, bis: 0 };
      x.passt = ix.themen.map(function (t) { return themaPasst(t, w); });
      KATEGORIE_WORT.forEach(function (k) {
        for (let i = 1; i < k.length; i++) if (k[i] === w || (w.length >= 5 && k[i].indexOf(w) === 0)) x.kategorie = ' ' + k[0] + ' ';
      });
      const m = /^(\d\d)?(\d0)er$/.exec(w);               // „90er“, „1990er“, „2000er“
      if (m) {
        const z = Number((m[1] || '') + m[2]);
        x.von = m[1] ? z : z >= 30 ? 1900 + z : 2000 + z;
        x.bis = x.von + 9;
      }
      return x;
    }

    function vergleiche(a, b) { return b.punkte - a.punkte || b.e.note - a.e.note || b.e.jahrZahl - a.e.jahrZahl; }

    function suchen(anfrage, ix, max) {
      const erg = { liste: [], kopf: 'Treffer', vorschlaege: [] };
      let q = normal(anfrage);
      if (!q || !ix) return erg;
      if (Object.prototype.hasOwnProperty.call(ANDERS, q)) q = ANDERS[q];
      const qk = q.replace(/ /g, '');
      let ws = q.split(' ');
      if (ws.length > 1) {
        const ohne = ws.filter(function (w) { return FUELL.indexOf(w) < 0; });
        if (ohne.length) ws = ohne;
      }
      const wo = ws.map(function (w, i) { return wortVorbereiten(w, i === ws.length - 1, ix); });
      const l = [];
      ix.alle.forEach(function (e) {
        const f = bewerten(e, q, qk, wo);
        if (f) l.push(f);
      });
      // Tippfehler nur, wenn es sonst (fast) nichts gibt: ein bis zwei falsche Buchstaben, nie quer durchs Wort
      let gut = 0;
      l.forEach(function (f) { if (f.art !== INHALT) gut++; });
      if (gut < 3 && qk.length >= 4) {
        const da = new Set(l.map(function (f) { return f.e; }));
        ix.alle.forEach(function (e) {
          if (da.has(e)) return;
          const d = fehler(e, qk, ws);
          // „atraction“: Attraction vor Attraction 2 – der kürzere Rest zählt
          if (d < 99) l.push({ e: e, punkte: 900 - d * 200 - Math.min(90, Math.abs(e.titelK.length - qk.length)), art: AEHNLICH });
        });
      }
      if (!l.length && qk.length >= 5) {
        // gar nichts: vielleicht ein Name mit Tippfehler („scharzenegger“)
        let wer = null, besteD = 99;
        ix.leuteNormal.forEach(function (nn, name) {
          let d = 0;
          const teile = nn.split(' ');
          for (let i = 0; i < ws.length; i++) {
            const w = ws[i], g = w.length <= 3 ? 0 : w.length <= 6 ? 1 : 2;
            let b = 99;
            for (let k = 0; k < teile.length; k++) b = Math.min(b, abstand(w, teile[k], g));
            d += b;
          }
          if (d < besteD || (d === besteD && d < 99 && ix.leuteZahl.get(name) > ix.leuteZahl.get(wer))) {
            besteD = d;
            wer = name;
          }
        });
        if (besteD <= 3 && wer != null) {
          const n = ' ' + ix.leuteNormal.get(wer) + ' ';
          ix.alle.forEach(function (e) { if (e.leute.indexOf(n) >= 0) l.push({ e: e, punkte: 800, art: PERSON }); });
          l.sort(vergleiche);
          erg.liste = l.map(function (f) { return f.e.wert; });
          erg.kopf = 'Mit ' + wer;
          return erg;
        }
      }
      l.sort(vergleiche);
      erg.liste = l.slice(0, max).map(function (f) { return f.e.wert; });
      kopfUndVorschlaege(erg, ix, l, q, ws, wo[wo.length - 1]);
      return erg;
    }

    function bewerten(e, q, qk, ws) {
      // 1. die ganze Eingabe im Titel
      let p = titelPunkte(e.titel, e.titelK, q, qk);
      if (p === 0 && e.originalK.length > 0) {
        p = titelPunkte(e.original, e.originalK, q, qk);
        if (p > 0) p -= 400;
      }
      if (p === 0 && q.length >= 3 && e.reihe.indexOf(' ' + q) >= 0) p = 6000;     // „Eberhofer“, „Marvel“: Name der Filmreihe
      if (p > 0) return { e: e, punkte: p, art: TITEL };
      if (ws.length > 1 && qk.length >= 6 && e.leute.indexOf(' ' + qk) >= 0) return { e: e, punkte: 3900, art: PERSON };   // „di caprio“
      const f = wortweise(e, ws);
      // 3. mitten in einem Wort des Titels („königin“ → Eiskönigin), aber nach allem Genaueren
      if ((!f || f.punkte < MITTEN) && qk.length >= 5 && (e.titelK.indexOf(qk) >= 0 || e.originalK.indexOf(qk) >= 0)) {
        return { e: e, punkte: MITTEN, art: TITEL };
      }
      return f;
    }

    function wortweise(e, ws) {
      // 2. Wort für Wort: jedes muss irgendwo passen (Titel, Leute, Kategorie, Thema, Jahr, Beschreibung) – der beste Fund zählt
      let summe = 0, art = TITEL;
      for (let i = 0; i < ws.length; i++) {
        const x = ws[i], w = x.w, s = x.s, n = w.length;
        let b = 0, a = 0;
        if (e.titel.indexOf(s) >= 0 || e.original.indexOf(s) >= 0) {
          b = 5000;
          a = TITEL;
        } else if ((n === 4 && w === e.jahr) || (x.von > 0 && e.jahrZahl >= x.von && e.jahrZahl <= x.bis)) {
          b = 4600;
          a = TITEL;
        } else if (n >= 3 && e.reihe.indexOf(s) >= 0) {
          b = 4500;
          a = TITEL;
        } else if ((n >= 3 && e.kategorie.indexOf(s + ' ') >= 0) || (x.kategorie != null && x.kategorie === e.kategorie)) {
          b = KATEGORIE;                                                      // „Space“, „Horror“, „lustig“: vor Kevin Spacey
          a = THEMA;
        } else {
          let t = 0, st = 0;
          for (let k = 0; k < e.themen.length; k++) t = Math.max(t, x.passt[e.themen[k]] || 0);
          if (t > 0) for (let k = 0; k < e.stark.length; k++) st = Math.max(st, x.passt[e.stark[k]] || 0);
          if (n >= 3 && e.leute.indexOf(s + ' ') >= 0) {
            b = 4000;
            a = PERSON;
          } else if (t === 2) {
            b = st === 2 ? 3900 : 3800;                                       // „hai“: Haie vor Hailee Steinfeld
            a = THEMA;
          } else if (n >= 3 && x.letztes && e.leute.indexOf(s) >= 0) {
            b = 3700;
            a = PERSON;
          } else if (n >= 3 && e.kategorie.indexOf(s) >= 0) {
            b = KATEGORIE_ANFANG;
            a = THEMA;
          } else if (n >= 3 && e.gattung.indexOf(s) >= 0) {
            b = 3000;
            a = THEMA;
          } else if (t === 1) {
            b = st === 1 ? 2500 : 2400;
            a = THEMA;
          } else if (n >= 4 && imInhalt(e.inhalt, w)) {
            b = 1500;
            a = INHALT;
          }
        }
        if (b === 0) return null;
        summe += b;
        art = Math.max(art, a);
      }
      return { e: e, punkte: Math.floor(summe / ws.length), art: art };
    }

    function titelPunkte(t, tk, q, qk) {
      const vorn = t.indexOf(q, 1) === 1;
      if (vorn && t.length - 2 === q.length) return 10000;                                  // genau dieser Titel
      if (vorn) return 9000 - Math.min(300, t.length - q.length);                           // Titel beginnt so
      if (qk.length >= 2 && tk.indexOf(qk) === 0) return 8600 - Math.min(300, tk.length - qk.length);   // „spiderman“
      const i = t.indexOf(' ' + q);
      if (i >= 0) return 8000 - Math.min(300, i) - (t[i + 1 + q.length] === ' ' ? 0 : 60);  // ein Wort beginnt so
      return 0;
    }

    /** Anzahl Tippfehler, wenn die Eingabe zu Wörtern im Titel passt, sonst 99. */
    function fehler(e, qk, ws) {
      let gesamt = 0;
      for (let i = 0; i < ws.length; i++) {
        const w = ws[i], grenze = w.length <= 3 ? 0 : w.length <= 6 ? 1 : w.length <= 9 ? 2 : 3;
        let best = 99;
        for (let k = 0; k < e.worte.length; k++) {
          const x = e.worte[k];
          if (x.length < 3 && x !== w) continue;
          let d = abstand(w, x, grenze);
          // beim Tippen noch nicht fertig: gegen den Wortanfang halten
          if (d > grenze && x.length > w.length && w.length >= 5) d = abstand(w, x.substring(0, w.length), Math.min(1, grenze));
          if (d <= grenze) best = Math.min(best, d);
        }
        if (best > grenze) {
          gesamt = 99;
          break;
        }
        gesamt += best;
      }
      if (gesamt >= 99 && qk.length >= 6) {
        // zusammengeschrieben und vertippt („spiderrman“)
        const g = qk.length <= 8 ? 1 : 2, l = [e.titelK, e.originalK];
        for (let i = 0; i < 2; i++) {
          const k = l[i];
          if (k.length < qk.length - 2) continue;
          let d = 99;                                // Anfang des Titels, auch einen Buchstaben kürzer oder länger („jon wick“)
          for (let n = qk.length - 1; n <= qk.length + 1; n++) d = Math.min(d, abstand(qk, k.length > n ? k.substring(0, n) : k, g));
          if (d <= g) return d;
        }
      }
      return gesamt;
    }

    /** Änderungen von a nach b (vertauschte Nachbarn = 1), bricht ab, sobald es mehr als grenze werden. */
    function abstand(a, b, grenze) {
      const m = a.length, n = b.length;
      if (Math.abs(m - n) > grenze) return 99;
      let v2 = new Array(n + 1), v1 = new Array(n + 1), v = new Array(n + 1);
      for (let j = 0; j <= n; j++) v1[j] = j;
      for (let i = 1; i <= m; i++) {
        v[0] = i;
        let klein = i;
        for (let j = 1; j <= n; j++) {
          const k = a[i - 1] === b[j - 1] ? 0 : 1;
          let x = Math.min(v1[j] + 1, v[j - 1] + 1, v1[j - 1] + k);
          if (i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) x = Math.min(x, v2[j - 2] + 1);
          v[j] = x;
          if (x < klein) klein = x;
        }
        if (klein > grenze) return 99;
        const t = v2;
        v2 = v1;
        v1 = v;
        v = t;
      }
      return v1[n];
    }

    // ---------------- Überschrift und Vorschläge

    /** Vorschläge, solange noch nichts getippt ist – passend zur Jahreszeit. monat 1 bis 12. */
    function anfang(ix, monat) {
      const l = [];
      [monat >= 11 ? 'Weihnachten' : monat === 10 ? 'Halloween' : 'Superhelden', 'Weltraum', 'Agenten', 'Wahre Begebenheit', 'Zombies',
        'Zeitreise', 'Superhelden'].forEach(function (n) {
        ix.themen.forEach(function (t, k) { if (t.n === n && ix.themaZahl[k] >= 3 && l.indexOf(n) < 0 && l.length < 5) l.push(n); });
      });
      return l;
    }

    function kopfUndVorschlaege(erg, ix, l, q, ws, letztes) {
      const w = letztes.w, pl = letztes.passt;
      // Themen, die mit dem Getippten anfangen – das meiste zuerst
      const th = [], name = {};
      ix.themen.forEach(function (t, k) {
        const nn = normal(t.n);
        if (ix.themaZahl[k] > 0 && (pl[k] > 0 || (w.length === 2 && nn.indexOf(w) === 0))) {
          th.push(k);
          name[k] = nn.indexOf(w) === 0;
        }
      });
      th.sort(function (a, b) {
        if (name[a] !== name[b]) return name[a] ? -1 : 1;
        return pl[b] - pl[a] || ix.themaZahl[b] - ix.themaZahl[a] || a - b;
      });
      // Leute, deren Vor- oder Nachname so anfängt (mindestens zwei Filme)
      const leute = [];
      if (w.length >= 3) {
        ix.leuteNormal.forEach(function (nn, n) {
          if (ix.leuteZahl.get(n) < 2) return;
          const s = ' ' + nn;
          if (ws.every(function (t) { return s.indexOf(' ' + t) >= 0; })) leute.push(n);
        });
        leute.sort(function (a, b) { return ix.leuteZahl.get(b) - ix.leuteZahl.get(a) || (a < b ? -1 : a > b ? 1 : 0); });
      }
      // genau der Name eines Themas (zum Beispiel über einen Vorschlag gewählt): dann steht das auch oben, selbst wenn ein Titel so heißt
      let genau = -1, imThema = 0;
      ix.themen.forEach(function (t, k) { if (ix.themaZahl[k] >= 3 && normal(t.n) === q) genau = k; });
      if (genau >= 0) l.forEach(function (f) { if (f.art === THEMA) imThema++; });
      if (imThema < 3) genau = -1;
      const v = new Map();
      th.forEach(function (k) { if (v.size < 3) v.set(normal(ix.themen[k].n), ix.themen[k].n); });
      leute.forEach(function (p) { if (v.size < 5) v.set(normal(p), p); });
      th.forEach(function (k) { if (v.size < 5) v.set(normal(ix.themen[k].n), ix.themen[k].n); });
      v.delete(q);
      if (leute.length === 1 && !th.length) v.clear();   // nur eine Person passt: steht schon in der Überschrift
      // Platz übrig: verwandte Themen aus den Treffern („Weltraum“ → Außerirdische, Roboter & KI)
      if (v.size < 4 && l.length >= 5 && (genau >= 0 || l[0].art !== TITEL) && l[0].art !== AEHNLICH) {
        const n = ix.themen.map(function () { return 0; });
        l.forEach(function (f) { if (f.art !== INHALT) f.e.themen.forEach(function (k) { if (k >= 0 && k < n.length) n[k]++; }); });
        const nah = [];
        n.forEach(function (z, k) { if (z >= 4 && k !== genau && th.indexOf(k) < 0 && ALLERWELT.indexOf(ix.themen[k].n) < 0) nah.push(k); });
        nah.sort(function (a, b) { return n[b] * n[b] / ix.themaZahl[b] - n[a] * n[a] / ix.themaZahl[a] || a - b; });
        nah.forEach(function (k) { if (v.size < 4) v.set(normal(ix.themen[k].n), ix.themen[k].n); });
      }
      erg.vorschlaege = Array.from(v.values());

      if (!l.length) {
        erg.kopf = 'Nichts gefunden';
        return;
      }
      const art = l[0].art;
      let katName = null;                               // genau der Name einer Kategorie, auch wenn ein Titel so anfängt
      l.forEach(function (f) { if (f.punkte === KATEGORIE && f.e.kategorie === ' ' + q + ' ') katName = f.e.kategorieName; });
      if (katName == null && ws.length > 1) l.forEach(function (f) { if (f.e.kategorie === ' ' + q + ' ') katName = f.e.kategorieName; });
      if (katName != null) erg.kopf = 'Kategorie ' + katName;
      else if (letztes.von > 0 && ws.length === 1) erg.kopf = 'Filme von ' + letztes.von + ' bis ' + letztes.bis;
      else if (genau >= 0 && art !== THEMA) erg.kopf = 'Thema ' + ix.themen[genau].n;
      else if (art === AEHNLICH) erg.kopf = 'Meintest du …';
      else if (art === PERSON) {
        // steht genau eine Person dahinter, dann mit Namen („Mit Jason Statham“)
        let wer = null;
        for (let i = 0; i < leute.length; i++) {
          if (wer == null) wer = leute[i];
          else if (ix.leuteZahl.get(leute[i]) * 3 > ix.leuteZahl.get(wer)) {
            wer = null;
            break;
          }
        }
        erg.kopf = wer != null ? 'Mit ' + wer : 'Schauspieler und Regie';
      } else if (art === THEMA) {
        const pk = l[0].punkte, kat = ws.length === 1 && (pk === KATEGORIE || pk === KATEGORIE_ANFANG);
        erg.kopf = kat ? 'Kategorie ' + l[0].e.kategorieName : th.length ? 'Thema ' + ix.themen[th[0]].n : 'Passend dazu';
      } else if (art === INHALT) erg.kopf = 'Kommt in der Beschreibung vor';
    }

    return { normal: normal, Index: Index, suchen: suchen, anfang: anfang };
  })();
  window.LukasKinoSuche = Suche; // für Tests

  // ------------------------------------------------------------------ Katalog: alle Filme und Serien im Speicher (23.12.2026)
  // Damit öffnen Kategorien, Filmreihen und die Suche sofort, ohne den Pi zu fragen. katalog.json vom Pi (kino_katalog.py)
  // liefert dazu die eine Kategorie je Film, Suchthemen, Schauspieler, Filmreihe und die Querformat-Kacheln. Wie Katalog.java.

  const KAT = { stand: null, zeit: 0, laedt: null, pi: null };

  /** Beim nächsten Bild weitermachen. Nicht per setTimeout: Hintereinander gestellte Timer lässt der LG nur etwa einmal
   *  pro Sekunde laufen – der Katalog brauchte dadurch über 20 s statt 5 s (gemessen 24.12.2026). */
  function beimNaechstenBild(f) {
    let lief = false;
    const einmal = function () {
      if (lief) return;
      lief = true;
      f();
    };
    requestAnimationFrame(einmal);
    setTimeout(einmal, 1000);                             // falls gerade nichts gezeichnet wird
  }

  /** Kurz Luft für das Bild, und solange jemand blättert, wartet die Arbeit im Hintergrund (höchstens 12 s). */
  function inRuhe() {
    return new Promise(function (fertig) {
      const seit = Date.now();
      const pruefen = function () {
        const jetzt = Date.now();
        if (jetzt - letzteZeit < 380 && jetzt - seit < 12000) beimNaechstenBild(pruefen);
        else fertig();
      };
      beimNaechstenBild(pruefen);
    });
  }

  function katalogLaden(maxAlter) {
    if (KAT.laedt) return KAT.laedt;
    if (KAT.stand && Date.now() - KAT.zeit < (maxAlter || 0)) return Promise.resolve(KAT.stand);
    const datei = fetch('../katalog.json?t=' + Date.now()).then(function (r) { return r.ok ? r.json() : null; }).catch(function () { return null; });
    KAT.laedt = Promise.all([datei, jf.suchIndex()]).then(function (l) {
      if (l[0] && l[0].filme) KAT.pi = l[0];
      return katalogBauen(KAT.pi, l[1]);
    }).then(function (s) {
      KAT.stand = s;
      KAT.zeit = Date.now();
      KAT.laedt = null;
      return s;
    }, function (x) {
      KAT.laedt = null;
      throw x;
    });
    return KAT.laedt;
  }

  async function katalogBauen(k, items) {
    const s = { alle: [], nachId: {}, kategorie: {}, reihe: {}, quer: {}, querKategorien: (k && k.quer) || [],
      einzeln: (k && k.quer_einzeln) || [], ansicht: (k && k.ansicht) || [], bereich: {}, passt: {}, kurz: {}, ohneLogo: {}, querReihen: false, mitKategorien: false };
    const qr = (k && k.quer_reihen) || {};           // Kacheln der Filmreihen (Sammlungs-ID → Stand)
    Object.keys(qr).forEach(function (i) { s.quer[i] = qr[i]; s.querReihen = true; });
    const leute = (k && k.leute) || [], filme = (k && k.filme) || {};
    s.index = new Suche.Index((k && k.themen) || []);
    let n = 0, seit = performance.now();
    for (let i = 0; i < items.length; i++) {
      const o = items[i];
      if (!o) continue;
      const x = filme[o.Id] || {};
      s.alle.push(o);
      s.nachId[o.Id] = o;
      s.kurz[String(o.Id).substring(0, 8)] = o;
      if (x.f && x.f.length === 3) s.bereich[o.Id] = x.f.map(function (v) { return v / 100; });   // wo auf dem Szenenbild das Wichtige ist
      if (x.a) s.passt[o.Id] = x.a;                                                              // „Passt dazu“
      if (x.k) {
        s.kategorie[o.Id] = x.k;
        n++;
      }
      if (x.r) s.reihe[o.Id] = x.r;
      if (x.q) s.quer[o.Id] = x.q;
      if (x.ol) s.ohneLogo[o.Id] = true;
      s.index.dazu({ wert: o, titel: o.Name, original: o.OriginalTitle, kategorie: x.k || '', reihe: x.r && reihenInfo[x.r] ? reihenInfo[x.r].name : '',
        genres: (o.Genres || []).concat(typ(o) === 'Series' ? ['Serie'] : []), leute: (x.p || []).map(function (p) { return leute[p]; }).filter(Boolean),
        themen: x.t || [], stark: x.s || [], inhalt: o.Overview, jahr: o.ProductionYear || 0, note: note(o) });
      // in kleinen Portionen, damit der Fernseher dabei nicht hakt
      if (performance.now() - seit > 6) {
        await inRuhe();
        seit = performance.now();
      }
    }
    s.mitKategorien = n > 50;
    return s;
  }

  /** Neueste Fassung eines Films (nach dem Anschauen: Stand, gesehen). */
  function katalogErsetzen(neu) {
    const s = KAT.stand, alt = s && neu ? s.nachId[neu.Id] : null;
    if (!alt) return;
    s.nachId[neu.Id] = neu;
    s.kurz[String(neu.Id).substring(0, 8)] = neu;
    const i = s.alle.indexOf(alt);
    if (i >= 0) s.alle[i] = neu;
    s.index.ersetzen(alt, neu);
  }

  /** Filme einer Genre-Kategorie, oder null, wenn der Katalog das (noch) nicht weiß. */
  function katalogKategorie(name) {
    const s = KAT.stand;
    if (!s || !s.mitKategorien) return null;
    const l = s.alle.filter(function (o) { return s.kategorie[o.Id] === name; });
    return l.length ? l : null;
  }

  /** Filme zu diesen IDs, oder null, wenn einer fehlt. */
  function katalogZu(ids) {
    const s = KAT.stand;
    if (!s || !ids || !ids.length) return null;
    const l = ids.map(function (id) { return s.nachId[id]; });
    return l.every(Boolean) ? l : null;
  }

  function istQuerKategorie(name) { return !!(KAT.stand && KAT.stand.querKategorien.indexOf(name) >= 0); }

  /** Querformat auch bei Sammlungen, geöffneten Filmreihen und „Gesehen“ (seit 23.12.2026, sobald der Pi die Kacheln dafür hat). */
  function querUeberall() { return !!(KAT.stand && KAT.stand.querReihen); }

  /** Kategorie, in der jeder Film einzeln steht (sonst eine Filmreihe als eine Kachel am Ende). */
  function istEinzeln(name) { return !!(KAT.stand && KAT.stand.einzeln.indexOf(name) >= 0); }

  /** Bekommt dieser Film die neue Filmansicht (Pilot: nur Horror)? */
  function neueAnsichtFuer(e) {
    const s = KAT.stand, k = s && e ? s.kategorie[e.Id] : null;
    return !!(k && s.ansicht.indexOf(k) >= 0 && typ(e) === 'Movie' && hintergrundTag(e));
  }

  /** „Passt dazu“: ähnliche Filme, die ähnlichsten zuerst, ohne schon Gesehenes. */
  function passtDazu(id) {
    const s = KAT.stand;
    return ((s && s.passt[id]) || []).map(function (i) { return s.kurz[i]; }).filter(function (o) { return o && !istGesehen(o); });
  }

  /** Fertige Querformat-Kachel (Szenenbild mit Logo) oder null. */
  function querKachelUrl(e) {
    const v = KAT.stand && e ? KAT.stand.quer[e.Id] : null;
    return v ? '../kacheln/' + e.Id + '.jpg?v=' + v : null;
  }

  /** Bewertung aus TMDB. Eine glatte 10 (oder fast) stammt immer von ein, zwei Leuten und zählt nicht. 0 = keine brauchbare. */
  function note(e) {
    const n = Number(e && e.CommunityRating) || 0;
    return n > 9.2 ? 0 : n;
  }

  /** Auflösung der Datei, wie man sie kennt. Zählt die Breite, weil Kinoformate oben und unten beschnitten sind
   *  (1920x800 ist 1080p). null = unbekannt. Wunsch Lukas 23.12.2026: steht bei jedem Film dabei. */
  /** Schild „DVD“ oder „Blu-ray“ (Tags von kino_pflege.py qualitaet; „… 720p“ = 720p mit wenig bzw. genug Bilddaten, 23.12.2026). */
  function qualitaetVon(e) {
    const t = (e && e.Tags) || [];
    if (t.indexOf('DVD') >= 0 || t.indexOf('DVD 720p') >= 0) return 'DVD';
    return t.indexOf('Blu-ray') >= 0 || t.indexOf('Blu-ray 720p') >= 0 ? 'Blu-ray' : '';
  }

  function aufloesung(e) {
    const b = Number(e && e.Width) || 0, h = Number(e && e.Height) || 0;
    if (b <= 0 || h <= 0) return null;
    if (b >= 3200 || h >= 1900) return '4K';
    if (b >= 1800 || h >= 1000) return '1080p';
    if (b >= 1200 || h >= 700) return '720p';
    if (h >= 500) return '576p';
    return b >= 940 ? '540p' : '480p';
  }

  // ------------------------------------------------------------------ Filme nach Titel finden
  // Home Assistant kennt Filme mit Plex-ID und "Titel (Jahr)". Zugeordnet wird über Name und Jahr
  // (Jahr ±1, weil Plex und Jellyfin manchmal ein Jahr auseinander liegen), sonst über einen eindeutigen Namen.

  const filmIndex = { laedt: null, fertig: false, schluessel: {}, name: {}, jfZuSchluessel: {} };

  function filmIndexLaden() {
    if (filmIndex.laedt) return filmIndex.laedt;
    filmIndex.laedt = jf.liste('/Items?userId=' + jf.benutzer + '&includeItemTypes=Movie&recursive=true'
      + '&fields=OriginalTitle&enableImages=false&enableUserData=false').then(function (a) {
      const k = {}, n = {}, r = {};
      a.forEach(function (e) {
        const s = familienSchluessel(e.Name, e.ProductionYear);
        if (!k[s]) k[s] = e.Id;
        r[e.Id] = s;
        if (e.OriginalTitle) {
          const o = familienSchluessel(e.OriginalTitle, e.ProductionYear);
          if (!k[o]) k[o] = e.Id;
        }
        const nn = Suche.normal(e.Name);
        n[nn] = n[nn] === undefined ? e.Id : null; // null = mehrdeutig
      });
      filmIndex.schluessel = k;
      filmIndex.name = n;
      filmIndex.jfZuSchluessel = r;
      filmIndex.fertig = true;
    }).catch(function () { filmIndex.laedt = null; });
    return filmIndex.laedt;
  }

  /** Jellyfin-ID zu einem Plex-Titel "Name (Jahr)", sonst null. */
  function jfIdFuerTitel(t) {
    const p = plexTitel(t);
    if (!p.name) return null;
    const j = parseInt(p.jahr, 10);
    const k = filmIndex.schluessel;
    return k[familienSchluessel(p.name, p.jahr)]
      || (j ? k[familienSchluessel(p.name, j - 1)] || k[familienSchluessel(p.name, j + 1)] : null)
      || filmIndex.name[Suche.normal(p.name)] || null;
  }

  // ------------------------------------------------------------------ Merkliste (dieselbe wie im HA-Profil)
  // Quelle ist sensor.plex_merkliste in Home Assistant (über bewertungen.json, Paket kino_export.yaml).
  // Am Eltern-Fernseher gilt die gemeinsame Liste von Moni und Uli, bei Jonas seine, bei Lukas seine.
  // Merken/Entfernen geht per Webhook an Automation 84 – die ändert dieselbe Liste wie das Dashboard.
  // Die Webhook-Adresse steht nur in /share/kino/kino_geheim.json (nicht im Code).

  const merk = {
    ids: [],          // Jellyfin-IDs, zuletzt gemerkt zuerst
    items: {},        // Jellyfin-ID -> Eintrag
    haIds: {},        // Jellyfin-ID -> [IDs in HA] (Plex-ID oder jf:<Jellyfin-ID>)
    lokal: {},        // Jellyfin-ID -> {an, bis}: gerade geändert, HA-Datei hängt noch hinterher
    plex: null,       // Name|Jahr -> Plex-ID (aus plexfilme.json und den Bewertungen)
    webhook: null,
    roh: null,        // letzte Daten aus HA

    laden: async function () {
      // nur noch für den Start: HA-Daten kommen über familieLaden()
      await filmIndexLaden();
      if (this.roh) await this.ausHa(this.roh);
    },

    /** Liste dieses Fernsehers aus den HA-Daten übernehmen. */
    ausHa: async function (j) {
      this.roh = j;
      if (!filmIndex.fertig) await filmIndexLaden();
      const listen = (j && j.merkliste) || {}, titel = (j && j.merktitel) || {};
      const reihenfolge = [], haIds = {};
      PERSON.listen.forEach(function (w) {
        (listen[w] || []).forEach(function (roh) {
          const id = String(roh);
          let jfId = null;
          if (id.indexOf('jf:') === 0) jfId = id.substring(3);
          else if (titel[id]) jfId = jfIdFuer(id, titel[id]);
          else jfId = jfIdFuer(id, null);
          if (!jfId) return;
          if (reihenfolge.indexOf(jfId) < 0) reihenfolge.push(jfId);
          (haIds[jfId] = haIds[jfId] || []);
          if (haIds[jfId].indexOf(id) < 0) haIds[jfId].push(id);
        });
      });
      // eigene Änderungen der letzten Sekunden gelten, bis HA sie bestätigt
      const jetzt = Date.now(), self = this;
      Object.keys(this.lokal).forEach(function (jfId) {
        const l = self.lokal[jfId];
        const drin = reihenfolge.indexOf(jfId) >= 0;
        if (l.bis < jetzt || drin === l.an) { delete self.lokal[jfId]; return; }
        if (l.an) reihenfolge.unshift(jfId);
        else reihenfolge.splice(reihenfolge.indexOf(jfId), 1);
      });
      const fehlen = reihenfolge.filter(function (id) { return !self.items[id]; });
      if (fehlen.length) {
        for (let i = 0; i < fehlen.length; i += 60) {
          try {
            const a = await jf.liste('/Items?userId=' + jf.benutzer + '&ids=' + fehlen.slice(i, i + 60).join(',') + '&fields=' + FELDER);
            a.forEach(function (e) { self.items[e.Id] = e; });
          } catch (e) { /* dann fehlen sie eben */ }
        }
      }
      const neu = reihenfolge.filter(function (id) { return !!self.items[id]; });
      this.haIds = haIds;
      if (neu.join(',') !== this.ids.join(',')) {
        this.ids = neu;
        merklisteGeaendert();
      }
    },

    hat: function (id) { return this.ids.indexOf(id) >= 0; },

    liste: function () {
      const self = this;
      return this.ids.map(function (id) { return self.items[id]; }).filter(Boolean);
    },

    /** HA-ID zu einem Jellyfin-Film (alte Plex-ID oder jf:<ID>, für dieselbe Liste wie im Dashboard), sonst null. */
    plexIdFuer: function (e) {
      if (this.jfZuHa && this.jfZuHa[e.Id]) return this.jfZuHa[e.Id];
      if (!this.plex) return null;
      const j = parseInt(e.ProductionYear, 10) || 0;
      const namen = [e.Name, e.OriginalTitle].filter(Boolean);
      for (let i = 0; i < namen.length; i++) {
        const n = namen[i];
        const t = this.plex[familienSchluessel(n, j || '')] || (j ? this.plex[familienSchluessel(n, j - 1)] || this.plex[familienSchluessel(n, j + 1)] : null);
        if (t) return t;
      }
      return null;
    },

    // plexfilme.json = Film-Katalog aus HA (seit 02.11.2026 aus Jellyfin, sensor.jellyfin_katalog):
    // { filme: { HA-ID: {t, j, jf} } } – HA-ID ist die alte Plex-ID, sonst jf:<Jellyfin-ID>
    plexLaden: async function () {
      if (this.plex && Date.now() - (this.plexZeit || 0) < 1800000) return;
      const p = {}, zuHa = {}, zuJf = {};
      try {
        let pj = vorabDatei('plexfilme.json');
        if (pj) pj = await pj;
        if (!pj) {
          const r = await fetch(`../plexfilme.json?t=${Date.now()}`);
          if (r.ok) pj = await r.json();
        }
        if (pj) {
          const f = pj.filme || {};
          Object.keys(f).forEach(function (id) {
            if (f[id] && f[id].t) p[familienSchluessel(f[id].t, f[id].j || '')] = id;
            if (f[id] && f[id].jf) {
              zuHa[f[id].jf] = id;
              zuJf[id] = f[id].jf;
            }
          });
        }
      } catch (e) { /* ohne Katalog: dann jf:<ID> */ }
      this.jfZuHa = zuHa;
      this.haZuJf = zuJf;
      this.plexZeit = Date.now();
      const roh = this.roh || {};
      [roh.bewertungen || {}, roh.merktitel || {}].forEach(function (q, art) {
        Object.keys(q).forEach(function (id) {
          if (id.indexOf('jf:') === 0) return;
          const t = plexTitel(art === 0 ? q[id].t : q[id]);
          const k = familienSchluessel(t.name, t.jahr);
          if (!p[k]) p[k] = id;
        });
      });
      this.plex = p;
    },

    webhookLaden: async function () {
      if (this.webhook) return this.webhook;
      const r = await fetch('../kino_geheim.json?t=' + Date.now());
      if (!r.ok) throw new Error('kein Webhook');
      const j = await r.json();
      if (!j || !j.merkWebhook) throw new Error('kein Webhook');
      this.webhook = HA + '/api/webhook/' + encodeURIComponent(j.merkWebhook);
      return this.webhook;
    },

    senden: async function (daten) {
      const url = await this.webhookLaden();
      const body = Object.keys(daten).map(function (k) {
        return encodeURIComponent(k) + '=' + encodeURIComponent(daten[k]);
      }).join('&');
      // no-cors: HA antwortet ohne CORS-Freigabe, die Antwort brauchen wir nicht
      await fetch(url, { method: 'POST', mode: 'no-cors', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: body });
    },

    umschalten: function (e) {
      const self = this;
      const an = !this.hat(e.Id);
      if (an) {
        this.ids.unshift(e.Id);
        this.items[e.Id] = e;
      } else {
        this.ids = this.ids.filter(function (x) { return x !== e.Id; });
      }
      this.lokal[e.Id] = { an: an, bis: Date.now() + 120000 };
      merklisteGeaendert();
      (async function () {
        try {
          await self.plexLaden();
          const titel = (e.Name || '') + (e.ProductionYear ? ' (' + e.ProductionYear + ')' : '');
          let ids;
          if (an) ids = [self.plexIdFuer(e) || 'jf:' + e.Id];
          else ids = (self.haIds[e.Id] || []).concat([self.plexIdFuer(e), 'jf:' + e.Id]).filter(function (x, i, a) { return x && a.indexOf(x) === i; });
          for (let i = 0; i < ids.length; i++) {
            await self.senden({ wer: PERSON.ha, id: ids[i], titel: titel, an: an ? 'true' : 'false' });
          }
          // HA schreibt die Datei sofort neu – kurz danach abholen
          setTimeout(familieLaden, 2500);
        } catch (x) {
          hinweis('Merkliste ließ sich nicht speichern');
          delete self.lokal[e.Id];
          setTimeout(familieLaden, 500);
        }
      })();
    }
  };

  /** Jellyfin-ID zu einer Plex-ID aus HA (über den Titel). */
  function jfIdFuer(plexId, titel) {
    if (titel) return jfIdFuerTitel(titel);
    const b = merk.roh && merk.roh.bewertungen && merk.roh.bewertungen[plexId];
    return b && b.t ? jfIdFuerTitel(b.t) : null;
  }

  function merklisteSeite() {
    const s = neueSeite('Merkliste');
    s.ohneFilter = true;
    const l = merk.liste();
    const filme = l.filter(function (e) { return typ(e) !== 'Series'; });
    const serien = l.filter(function (e) { return typ(e) === 'Series'; });
    if (filme.length) s.reihen.push(reiheAus('Filme', filme, POSTER));
    if (serien.length) s.reihen.push(reiheAus('Serien', serien, POSTER));
    if (!s.reihen.length) s.leer = 'Noch nichts gemerkt';
    return s;
  }

  /** Merkliste geändert: Reihe auf der Filme-Startseite und die Merkliste-Seite nachziehen. */
  function merklisteGeaendert() {
    // Filme-Startseite: die Merkliste steht hinten in der Reihe Weiterschauen (seit 21.11.2026)
    liveEinsetzen(null);
    const alt = startseiten.merkliste;
    const neu = merklisteSeite();
    startseiten.merkliste = neu;
    if (alt && seite === alt) {
      neu.akt = Math.min(alt.akt, Math.max(0, neu.reihen.length - 1));
      seite = neu;
    }
    zeichnen();
  }

  // ------------------------------------------------------------------ Trailer (KinoCheck auf Deutsch, sonst Jellyfin)

  let trailerSpeicher = {};
  try { trailerSpeicher = JSON.parse(speicherLesen('lk_trailer') || '{}') || {}; } catch (e) { trailerSpeicher = {}; }

  function ytId(u) {
    const m = String(u || '').match(/(?:v=|youtu\.be\/|embed\/|shorts\/)([A-Za-z0-9_-]{11})/);
    return m ? m[1] : null;
  }

  function deutschWert(name) { return /german|deutsch|\bde\b|offiziell/i.test(name || '') ? 1 : 0; }

  // Liste vom Pi (werkzeuge/kino_pflege.py trailer, /share/kino/trailer.json): dort ist jeder Film schon geprüft
  // (gibt es den Trailer, darf man ihn einbetten, deutsch zuerst, ohne Untertitel). Nur für Filme, die dort noch
  // fehlen (ganz neu), sucht die Oberfläche selbst wie bisher.
  let trailerListe = null, trailerListeZeit = 0;

  async function trailerListeHolen() {
    if (trailerListe && Date.now() - trailerListeZeit < 10 * 60000) return trailerListe;
    try {
      const r = await fetch('../trailer.json?t=' + Date.now());
      if (r.ok) {
        const j = await r.json();
        trailerListe = (j && j.filme) || {};
        trailerListeZeit = Date.now();
      }
    } catch (x) { /* dann selbst suchen */ }
    return trailerListe || {};
  }

  async function trailerSuchen(e) {
    const liste = await trailerListeHolen();
    const eintrag = liste[e.Id];
    if (eintrag) return eintrag.yt ? { yt: eintrag.yt, titel: eintrag.t || '', quelle: eintrag.q || 'Pi' } : null;
    const tmdb = e.ProviderIds && (e.ProviderIds.Tmdb || e.ProviderIds.tmdb);
    const key = tmdb ? 'm' + tmdb : 'j' + e.Id;
    const s = trailerSpeicher[key];
    if (s && (s.yt || Date.now() - s.z < 3 * 86400000)) return s.yt ? s : null;
    let tr = null;
    if (tmdb) {
      try {
        const r = await fetch('https://api.kinocheck.de/movies?tmdb_id=' + encodeURIComponent(tmdb) + '&language=de&categories=Trailer');
        if (r.ok) {
          const j = await r.json();
          let v = j && j.trailer && j.trailer.youtube_video_id ? j.trailer : null;
          if (!v && j && j.videos) {
            v = j.videos.filter(function (x) {
              return x.youtube_video_id && x.language === 'de' && (x.categories || []).indexOf('Trailer') >= 0;
            })[0] || null;
          }
          if (v) tr = { yt: v.youtube_video_id, titel: v.title || '', quelle: 'KinoCheck' };
        }
      } catch (x) { /* KinoCheck nicht erreichbar – dann Jellyfin */ }
    }
    if (!tr && e.RemoteTrailers && e.RemoteTrailers.length) {
      const l = e.RemoteTrailers.map(function (t) { return { yt: ytId(t.Url), titel: t.Name || '' }; })
        .filter(function (t) { return t.yt; });
      l.sort(function (a, b) { return deutschWert(b.titel) - deutschWert(a.titel); });
      if (l.length) tr = { yt: l[0].yt, titel: l[0].titel, quelle: 'Jellyfin' };
    }
    trailerSpeicher[key] = tr ? Object.assign({ z: Date.now() }, tr) : { yt: '', z: Date.now() };
    speicherSetzen('lk_trailer', JSON.stringify(trailerSpeicher));
    return tr;
  }

  // ------------------------------------------------------------------ Familien-Bewertungen aus Home Assistant
  // HA schreibt sie alle 5 Minuten nach /share/kino/bewertungen.json (Paket kino_export.yaml).
  // Plex-Titel "Name (Jahr)" werden über Name und Jahr den Jellyfin-Filmen zugeordnet.

  const FAMILIE = { Lukas: '#F2B705', Moni: '#E8559A', Uli: '#1FA463', Jonas: '#2F6FEB', Eltern: '#E8559A' };
  const familie = { noten: {}, gesehen: {}, nurName: {} };

  function familienSchluessel(name, jahr) { return Suche.normal(name) + '|' + (jahr || ''); }

  function plexTitel(t) {
    const m = String(t || '').match(/^(.*)\s\((\d{4})\)\s*$/);
    return m ? { name: m[1], jahr: m[2] } : { name: String(t || ''), jahr: '' };
  }

  async function familieLaden() {
    try {
      let j = vorabDatei('bewertungen.json');
      if (j) j = await j;
      if (!j) {
        const r = await fetch(`../bewertungen.json?t=${Date.now()}`);
        if (!r.ok) return;
        j = await r.json();
      }
      const noten = {}, gesehen = {}, nurName = {};
      Object.keys(j.bewertungen || {}).forEach(function (id) {
        const f = j.bewertungen[id], t = plexTitel(f.t);
        const k = familienSchluessel(t.name, t.jahr);
        noten[k] = f.w || {};
        nurName[Suche.normal(t.name)] = nurName[Suche.normal(t.name)] === undefined ? k : null; // null = mehrdeutig
      });
      (j.verlauf || []).forEach(function (v) {
        if (v.typ && v.typ !== 'movie') return;
        const t = plexTitel(v.titel), k = familienSchluessel(t.name, t.jahr);
        (gesehen[k] = gesehen[k] || []);
        if (v.wer && gesehen[k].indexOf(v.wer) < 0) gesehen[k].push(v.wer);
        if (nurName[Suche.normal(t.name)] === undefined) nurName[Suche.normal(t.name)] = k;
      });
      familie.noten = noten;
      familie.gesehen = gesehen;
      familie.nurName = nurName;
      infoSchluessel = '';
      if (ansicht === A.LISTE || ansicht === A.DETAIL) zeichnen();
      try { await merk.ausHa(j); } catch (x) { /* Merkliste bleibt, wie sie war */ }
      try { await gesehenAusHa(j); } catch (x) { /* Gesehen bleibt, wie es war */ }
      try { qualitaetAusHa(j); } catch (x) { /* Meldungen bleiben, wie sie waren */ }
      // Empfohlen braucht die Startseite nicht: laeuft im Hintergrund weiter, der Start wartet nicht darauf (16.11.2026)
      empfohlenAusHa(j).catch(function () { /* Empfohlen bleibt, wie es war */ });
    } catch (e) { /* ohne Bewertungen weiter */ }
  }

  // ------------------------------------------------------------------ Empfohlen: alles, was jemand in der Familie mit 7 bis 10 bewertet hat
  // Seit 04.11.2026 (Wunsch Jonas/Lukas): auch die eigenen Bewertungen und auch schon Gesehenes – so dient Empfohlen
  // gleichzeitig als Liste der eigenen Lieblingsfilme zum Wiederanschauen.
  // Gruppiert nach der besten Note; innerhalb einer Gruppe zuerst, was man selbst noch nicht gesehen/bewertet hat.

  const empfohlen = { sig: null, gruppen: [] };   // gruppen: [{note, eintraege}]
  const eintragSpeicher = {};                      // Jellyfin-ID -> Eintrag (für Empfohlen)

  async function empfohlenAusHa(j) {
    if (!filmIndex.fertig) await filmIndexLaden();
    if (!filmIndex.fertig) return;
    const andere = function (n) { return PERSON.ich.indexOf(n) < 0; };
    const k = {};
    Object.keys(j.bewertungen || {}).forEach(function (pid) {
      const f = j.bewertungen[pid] || {}, w = f.w || {};
      const gut = Object.keys(w).filter(function (n) { return Number(w[n]) >= 7; }); // alle, auch die eigenen
      if (!gut.length) return;
      const id = jfIdFuerTitel(f.t);
      if (!id) return;
      const x = k[id] || (k[id] = { id: id, best: 0, summe: 0, n: 0, selbst: false });
      gut.forEach(function (n) {
        const v = Number(w[n]);
        x.best = Math.max(x.best, v);
        x.summe += v;
        x.n++;
      });
      if (Object.keys(w).some(function (n) { return !andere(n); })) x.selbst = true;
    });
    (j.verlauf || []).forEach(function (v) {
      if (PERSON.ich.indexOf(v.wer) < 0 || (v.typ && v.typ !== 'movie')) return;
      const id = jfIdFuerTitel(v.titel);
      if (id && k[id]) k[id].selbst = true;
    });
    const l = Object.keys(k).map(function (id) { return k[id]; });
    l.sort(function (a, b) {
      if (a.best !== b.best) return b.best - a.best;
      if (a.selbst !== b.selbst) return a.selbst ? 1 : -1;
      if (a.summe / a.n !== b.summe / b.n) return b.summe / b.n - a.summe / a.n;
      return b.n - a.n;
    });
    const sig = l.map(function (x) { return x.id + ':' + x.best + (x.selbst ? 's' : ''); }).join(',');
    if (sig === empfohlen.sig) return;
    const fehlen = l.map(function (x) { return x.id; }).filter(function (id) { return !eintragSpeicher[id]; });
    for (let i = 0; i < fehlen.length; i += 60) {
      try {
        const a = await jf.liste('/Items?userId=' + jf.benutzer + '&ids=' + fehlen.slice(i, i + 60).join(',') + '&fields=' + FELDER);
        a.forEach(function (e) { eintragSpeicher[e.Id] = e; });
      } catch (e) { /* dann fehlen sie eben */ }
    }
    const gruppen = [];
    l.forEach(function (x) {
      const e = eintragSpeicher[x.id];
      if (!e) return;
      let g = gruppen[gruppen.length - 1];
      if (!g || g.note !== x.best) gruppen.push(g = { note: x.best, eintraege: [] });
      g.eintraege.push(e);
    });
    empfohlen.sig = sig;
    empfohlen.gruppen = gruppen;
    empfohlenGeaendert();
  }

  function empfohlenSeite() {
    const s = neueSeite('Empfohlen');
    empfohlen.gruppen.forEach(function (g) {
      // Gesehenes bleibt drin (grüner Rahmen ums Poster zeigt es an)
      if (g.eintraege.length) {
        s.reihen.push(reiheAus('Mit ' + g.note + ' bewertet', g.eintraege, POSTER));
      }
    });
    if (!s.reihen.length) s.leer = empfohlen.sig === null ? 'Bewertungen werden geladen …' : 'Noch nichts mit 7 oder besser bewertet';
    return s;
  }

  function empfohlenGeaendert() {
    const alt = startseiten.empfohlen;
    const neu = empfohlenSeite();
    startseiten.empfohlen = neu;
    if (alt && seite === alt) {
      neu.akt = Math.min(alt.akt, Math.max(0, neu.reihen.length - 1));
      const r = neu.reihen[neu.akt], ra = alt.reihen[alt.akt];
      if (r && ra) r.fokus = Math.min(ra.fokus, r.eintraege.length - 1);
      seite = neu;
      infoSchluessel = '';
      zeichnen();
    }
  }

  // ------------------------------------------------------------------ Live: wer schaut gerade was, wo (ganz links in Weiterschauen)
  // Quelle: sensor.kino_jetzt in HA, kommt mit auftrag.json (alle 4 s). Die Zeit läuft am Fernseher weiter.

  const LIVE_W = 470, LIVE_LUECKE = 64;
  const live = { liste: [], sig: '', laedt: false };

  function liveWo(w) {
    if (w === PERSON.ha) return PERSON.schluessel === 'eltern' ? 'Ihr  ·  Wohnzimmer' : 'Du  ·  dein Zimmer';
    if (w === 'Eltern') return 'Mama und Papa  ·  Wohnzimmer';
    return w + '  ·  in seinem Zimmer';
  }

  function liveFarbe(w) { return w === 'Eltern' ? '#E8559A' : PERSONEN_FARBE[w] || GELB; }

  async function liveNeu(laeuft, jetzt) {
    const wer = Object.keys(laeuft).filter(function (w) {
      const x = laeuft[w];
      return x && (!x.typ || x.typ === 'movie' || x.typ === 'episode');
    });
    wer.sort(function (a, b) { return (Number(laeuft[b].ts) || 0) - (Number(laeuft[a].ts) || 0); }); // das Aktuellste ganz links
    const sig = wer.map(function (w) { return w + '|' + laeuft[w].id; }).join(',');
    if (sig === live.sig) {
      live.liste.forEach(function (e) {
        const li = e._live, x = laeuft[li.wer];
        if (!x) return;
        if (li.jetzt !== jetzt) {
          li.jetzt = jetzt;
          li.empfangen = Date.now();
        }
        li.pos = Number(x.pos) || 0;
        li.dauer = Number(x.dauer) || 0;
        li.status = x.status || 'playing';
        li.ts = Number(x.ts) || jetzt;
      });
      liveTexte();
      return;
    }
    if (live.laedt) return;
    live.laedt = true;
    try {
      await merk.plexLaden();
      const ids = {};
      wer.forEach(function (w) {
        const id = String(laeuft[w].id || '');
        const jid = id.indexOf('jf:') === 0 ? id.substring(3) : (merk.haZuJf || {})[id];
        if (jid) ids[w] = jid;
      });
      const uniq = Object.keys(ids).map(function (k) { return ids[k]; }).filter(function (x, i, a) { return a.indexOf(x) === i; });
      const items = {};
      if (uniq.length) {
        (await jf.liste('/Items?userId=' + jf.benutzer + '&ids=' + uniq.join(',') + '&fields=' + FELDER))
          .forEach(function (e) { items[e.Id] = e; });
      }
      const weiter = await jf.weiterschauen();
      const liste = [];
      wer.forEach(function (w) {
        const f = items[ids[w]], x = laeuft[w];
        if (!f) return;
        const k = Object.assign({}, f);
        k._live = { wer: w, pos: Number(x.pos) || 0, dauer: Number(x.dauer) || 0, status: x.status || 'playing',
          ts: Number(x.ts) || jetzt, jetzt: jetzt, empfangen: Date.now() };
        liste.push(k);
      });
      live.sig = sig;
      live.liste = liste;
      liveEinsetzen(weiter);
    } catch (e) {
      /* beim nächsten Mal nochmal */
    } finally {
      live.laedt = false;
    }
  }

  /** Merkliste als hinterer Teil der Reihe Weiterschauen (ohne Filme, die vorne schon stehen), als Kopien mit „_merk“. */
  function merkTeil(ohne) {
    return merk.liste().filter(function (o) { return o && ohne.indexOf(o.Id) < 0; })
      .map(function (o) { return Object.assign({}, o, { _merk: true }); });
  }

  /** Live-Kacheln vorne in die Reihe Weiterschauen der Filme-Startseite (weiter = frische Liste von Jellyfin oder null). */
  function liveEinsetzen(weiter) {
    const start = startseiten.filme;
    if (!start) return;
    let w = start.reihen[0];
    const da = !!w && w.titel === 'Weiterschauen';
    const alt = da ? (w.live || 0) : 0;
    const liveIds = live.liste.map(function (e) { return e.Id; });
    let regulaer = weiter ? weiter.slice() : (da ? w.eintraege.filter(function (e) { return e && !e._live && !e._merk; }) : []);
    regulaer = regulaer.filter(function (e) { return e && liveIds.indexOf(e.Id) < 0; });
    const mt = merkTeil(liveIds.concat(regulaer.map(function (e) { return e.Id; })));
    const alle = live.liste.concat(regulaer, mt);
    if (!alle.length) {
      if (da && start.reihen.length > 1) {
        start.reihen.shift();
        if (start.akt > 0) start.akt--;
      }
    } else {
      if (!da) {
        w = reiheAus('Weiterschauen', [], POSTER);
        start.reihen.unshift(w);
        if (seite === start) start.akt++;
      }
      w.eintraege = alle;
      w.live = live.liste.length;
      w.merkN = mt.length;
      w.version++;
      // stand man ganz vorne, bleibt man vorne (Live zuerst sehen), sonst bleibt der Fokus auf demselben Film
      w.fokus = begrenzen(alt === 0 && w.fokus === 0 ? 0 : w.fokus + w.live - alt, 0, alle.length - 1);
    }
    if (seite === start && (ansicht === A.LISTE || ansicht === A.DETAIL)) {
      infoSchluessel = '';
      zeichnen();
    }
  }

  function liveKarteBauen(e) {
    const li = e._live || {};
    const c = div('karte live');
    c.style.setProperty('--farbe', liveFarbe(li.wer));
    let url = null;
    if (e.BackdropImageTags && e.BackdropImageTags.length) {
      url = SERVER + '/Items/' + e.Id + '/Images/Backdrop/0?fillWidth=' + LIVE_W * 2 + '&quality=85&tag=' + e.BackdropImageTags[0];
    } else if (e.ParentBackdropItemId && e.ParentBackdropImageTags && e.ParentBackdropImageTags.length) {
      url = SERVER + '/Items/' + e.ParentBackdropItemId + '/Images/Backdrop/0?fillWidth=' + LIVE_W * 2 + '&quality=85&tag=' + e.ParentBackdropImageTags[0];
    } else url = kartenUrl(e, POSTER);
    if (url) {
      const img = document.createElement('img');
      img.alt = '';
      img.decoding = 'async';
      img.onerror = function () { if (img.parentNode) img.parentNode.removeChild(img); };
      img.src = url;
      c.appendChild(img);
    }
    c.insertAdjacentHTML('beforeend', '<div class="lv-verlauf"></div><div class="lv-live"><i></i>LIVE</div><div class="lv-wer"></div>'
      + '<div class="lv-titel"></div><div class="lv-bahn"><i></i></div><div class="lv-zeit"></div>');
    c.querySelector('.lv-wer').textContent = liveWo(li.wer);
    c.querySelector('.lv-titel').textContent = typ(e) === 'Episode'
      ? (e.SeriesName || '') + '  ·  S' + (e.ParentIndexNumber || 0) + ' E' + (e.IndexNumber || 0) : (e.Name || '');
    c._liveEintrag = e;
    liveKarteText(c);
    return c;
  }

  function liveKarteText(c) {
    const li = c._liveEintrag && c._liveEintrag._live;
    if (!li) return;
    const dauer = li.dauer || 0, pause = li.status !== 'playing';
    let pos = li.pos || 0;
    if (!pause) pos += Math.max(0, (li.jetzt || 0) - (li.ts || 0)) + (Date.now() - (li.empfangen || Date.now())) / 1000;
    if (dauer > 0) pos = Math.min(pos, dauer);
    c.querySelector('.lv-bahn i').style.width = (dauer > 0 ? 100 * pos / dauer : 0) + '%';
    const rest = Math.max(0, Math.round((dauer - pos) / 60));
    const restText = rest >= 60 ? Math.floor(rest / 60) + ' Std. ' + (rest % 60) + ' Min.' : rest + ' Min.';
    let z;
    if (dauer <= 0) z = pause ? 'pausiert' : 'läuft';
    else if (pause) z = 'pausiert  ·  noch ' + restText;
    else {
      const ende = new Date(Date.now() + (dauer - pos) * 1000);
      z = 'noch ' + restText + '  ·  fertig ca. ' + ende.getHours() + ':' + zweistellig(ende.getMinutes());
    }
    c.querySelector('.lv-zeit').textContent = z;
  }

  function liveTexte() {
    const start = startseiten.filme, w = start && start.reihen[0];
    if (!w || !w.live || !w.karten) return;
    Object.keys(w.karten).forEach(function (k) { if (w.karten[k].classList.contains('live')) liveKarteText(w.karten[k]); });
  }

  // ------------------------------------------------------------------ Gesehen je Profil (ab 80 %)
  // Quelle: Home Assistant (sensor.kino_gesehen, Paket kino_gesehen.yaml) über bewertungen.json → gesehen → Profil.
  // Gesehene Filme verschwinden bei diesem Profil aus Neu, den Kategorien und Alle Filme (Empfohlen behält sie) und stehen in der
  // Kategorie „Gesehen“ ganz rechts, seit 16.11.2026 auch nicht mehr in Weiterschauen. Merkliste und Suche zeigen weiter alles.

  const GESEHEN_GRENZE = 0.8;
  const ges = { ids: [], menge: {}, lokal: {}, sig: '' };

  function istGesehen(e) { return !!(e && typ(e) === 'Movie' && ges.menge[e.Id]); }

  async function gesehenAusHa(j) {
    await merk.plexLaden();
    await filmIndexLaden();
    const mein = ((j && j.gesehen) || {})[PERSON.ha] || {};
    const l = [];
    Object.keys(mein).forEach(function (id) {
      const x = mein[id] || {};
      let jfId = id.indexOf('jf:') === 0 ? id.substring(3) : (merk.haZuJf || {})[id];
      if (!jfId) jfId = jfIdFuerTitel(x.t);
      if (jfId) l.push({ id: jfId, z: String(x.z || '') });
    });
    l.sort(function (a, b) { return b.z.localeCompare(a.z); });
    const ids = [];
    l.forEach(function (x) { if (ids.indexOf(x.id) < 0) ids.push(x.id); });
    Object.keys(ges.lokal).forEach(function (id) {
      if (ids.indexOf(id) >= 0 || ges.lokal[id] < Date.now()) delete ges.lokal[id];
      else ids.unshift(id);
    });
    Object.keys(gesWeg).forEach(function (id) {
      const i = ids.indexOf(id);
      if (i < 0 || gesWeg[id] < Date.now()) delete gesWeg[id];
      else ids.splice(i, 1);
    });
    gesehenSetzen(ids);
  }

  function gesehenSetzen(ids) {
    const sig = ids.join(',');
    if (sig === ges.sig) return;
    ges.ids = ids;
    ges.menge = {};
    ids.forEach(function (id) { ges.menge[id] = true; });
    ges.sig = sig;
    gesehenGeaendert();
  }

  /** Gerade eben ab 80 % geschaut: sofort als gesehen führen und HA Bescheid geben. */
  function gesehenDazu(f) {
    if (!f || typ(f) !== 'Movie' || istGesehen(f)) return;
    ges.lokal[f.Id] = Date.now() + 15 * 60000;
    gesehenSetzen([f.Id].concat(ges.ids));
    (async function () {
      try {
        await merk.plexLaden();
        await merk.senden({ art: 'gesehen', wer: PERSON.ha, id: merk.plexIdFuer(f) || 'jf:' + f.Id,
          titel: (f.Name || '') + (f.ProductionYear ? ' (' + f.ProductionYear + ')' : ''), an: 'true' });
      } catch (x) { /* Automation 44 trägt es sonst ohnehin ein */ }
    })();
  }

  // Gesehen-Knopf in den Details (Wunsch Lukas 05.11.2026): wie die Merkliste ein Umschalter. Selbst als gesehen markieren
  // (auch Filme, die man von früher kennt) oder wieder herausnehmen – dann taucht der Film überall wieder auf.
  const gesWeg = {};          // gerade als „nicht gesehen“ markiert: Jellyfin-ID -> gilt bis (bis HA es bestätigt)
  let gesUngesehen = [];      // beim Verlassen der Details aus der Seite „Gesehen“ nehmen

  function gesehenUmschalten(f) {
    if (!f || typ(f) !== 'Movie') return;
    const an = !istGesehen(f);
    if (an) {
      delete gesWeg[f.Id];
      ges.lokal[f.Id] = Date.now() + 15 * 60000;
      gesUngesehen = gesUngesehen.filter(function (id) { return id !== f.Id; });
      gesehenSetzen([f.Id].concat(ges.ids.filter(function (id) { return id !== f.Id; })));
    } else {
      delete ges.lokal[f.Id];
      gesWeg[f.Id] = Date.now() + 15 * 60000;
      if (gesUngesehen.indexOf(f.Id) < 0) gesUngesehen.push(f.Id);
      gesehenSetzen(ges.ids.filter(function (id) { return id !== f.Id; }));
      ungesehenNachziehen();
    }
    knoepfeAktualisieren();
    hinweis(an ? 'Als gesehen markiert' : 'Nicht mehr gesehen – der Film taucht wieder überall auf');
    (async function () {
      try {
        await merk.plexLaden();
        await merk.senden({ art: 'gesehen', wer: PERSON.ha, id: merk.plexIdFuer(f) || 'jf:' + f.Id,
          titel: (f.Name || '') + (f.ProductionYear ? ' (' + f.ProductionYear + ')' : ''), an: String(an) });
      } catch (x) {
        hinweis('Gesehen ließ sich nicht speichern');
      }
    })();
  }

  /** Ein Film ist nicht mehr gesehen: Neu frisch holen, geladene Kategorien und Alle Filme beim nächsten Hinsehen neu laden. */
  function ungesehenNachziehen() {
    const s = startseiten.filme;
    if (!s) return;
    s.reihen.forEach(function (r) {
      if (!r.quelle || !r.geladen || r.laedt) return;
      r.geladen = false;
      r.eintraege = [];
      r.fokus = 0;
      r.version++;
    });
    // ein angefangener Film gehört dann auch wieder nach Weiterschauen
    jf.weiterschauen().then(function (w) { liveEinsetzen(w); }, function () { /* bleibt, wie es ist */ });
    jf.neu().then(function (neu) {
      s.reihen.forEach(function (r) {
        if (r.titel !== 'Neu' || r.quelle) return;
        r.eintraege = neu.filter(function (e) { return e && !istGesehen(e); });
        r.fokus = Math.min(r.fokus, Math.max(0, r.eintraege.length - 1));
        r.version++;
      });
      if (seite === s) {
        nachladen();
        zeichnen();
      }
    }, function () { /* dann beim nächsten Start */ });
  }

  /** Beim Verlassen der Details: Filme, die nicht mehr gesehen sind, aus der offenen Seite „Gesehen“ nehmen. */
  function gesehenSeitenAufraeumen() {
    const weg = gesUngesehen.filter(function (id) { return !ges.menge[id]; });
    gesUngesehen = [];
    if (!weg.length) return;
    stapel.concat([seite]).forEach(function (s) {
      if (!s || s.titel !== 'Gesehen' || !s.ohneFilter) return;
      s.reihen.forEach(function (r) {
        const vorher = r.eintraege.length;
        r.eintraege = r.eintraege.filter(function (e) { return !e || weg.indexOf(e.Id) < 0; });
        if (r.eintraege.length === vorher) return;
        const n = r.eintraege.length;
        if (/^\d+ Filme?$/.test(r.titel)) r.titel = n === 1 ? '1 Film' : n + ' Filme';
        r.fokus = Math.min(r.fokus, Math.max(0, n - 1));
        r.version++;
      });
      s.reihen = s.reihen.filter(function (r) { return r.eintraege.length; });
      if (!s.reihen.length) {
        s.akt = 0;
        s.leer = 'Noch nichts gesehen';
      } else s.akt = Math.min(s.akt, s.reihen.length - 1);
    });
  }

  // ------------------------------------------------------------------ Schlechte Qualität melden (03.11.2026)
  // Kleiner Fahnen-Knopf ganz rechts in der Detailansicht. Jeder kann melden, die Liste sieht nur Lukas (am TCL).
  // Quelle: sensor.kino_qualitaet (Paket kino_qualitaet.yaml) über bewertungen.json → qualitaet
  // { HA-ID: { t, wer: [Profile], z } }. Schreiben: Webhook (art=qualitaet, an=true/false).
  const qual = { wer: {}, lokal: {} };

  function qualitaetAn(e) {
    const l = e ? qual.wer[e.Id] : null;
    if (!l || !l.length) return false;
    return PERSON.ha === 'Lukas' || l.indexOf(PERSON.ha) >= 0;
  }

  function qualitaetAnwenden(w, id, an) {
    let l = (w[id] || []).slice();
    if (an) { if (l.indexOf(PERSON.ha) < 0) l.push(PERSON.ha); }
    else l = PERSON.ha === 'Lukas' ? [] : l.filter(function (x) { return x !== PERSON.ha; });
    if (l.length) w[id] = l; else delete w[id];
  }

  function qualitaetAusHa(j) {
    const alle = (j && j.qualitaet) || {}, w = {};
    Object.keys(alle).forEach(function (id) {
      const x = alle[id] || {};
      let jfId = id.indexOf('jf:') === 0 ? id.substring(3) : (merk.haZuJf || {})[id];
      if (!jfId) jfId = jfIdFuerTitel(x.t);
      if (jfId && x.wer && x.wer.length) w[jfId] = x.wer.slice();
    });
    Object.keys(qual.lokal).forEach(function (id) {
      const lo = qual.lokal[id];
      const ist = !!(w[id] && w[id].length && (PERSON.ha === 'Lukas' || w[id].indexOf(PERSON.ha) >= 0));
      if (ist === lo.an || lo.bis < Date.now()) delete qual.lokal[id];
      else qualitaetAnwenden(w, id, lo.an);
    });
    qual.wer = w;
    knoepfeAktualisieren();
  }

  function qualitaetUmschalten(f) {
    if (!f || typ(f) !== 'Movie') return;
    const an = !qualitaetAn(f);
    qual.lokal[f.Id] = { an: an, bis: Date.now() + 15 * 60000 };
    qualitaetAnwenden(qual.wer, f.Id, an);
    knoepfeAktualisieren();
    hinweis(an ? 'Danke! Schlechte Qualität gemeldet' : PERSON.ha === 'Lukas' ? 'Meldung erledigt' : 'Meldung zurückgenommen');
    (async function () {
      try {
        await merk.plexLaden();
        await merk.senden({ art: 'qualitaet', wer: PERSON.ha, id: merk.plexIdFuer(f) || 'jf:' + f.Id,
          titel: (f.Name || '') + (f.ProductionYear ? ' (' + f.ProductionYear + ')' : ''), an: String(an) });
      } catch (x) {
        delete qual.lokal[f.Id];
        hinweis('Meldung ließ sich nicht senden');
      }
    })();
  }

  // Filmreihen (Star Wars, Eberhofer …) sind in Jellyfin Sammlungen wie die Genre-Kategorien – unterschieden wird am Namen
  // (seit 16.11.2026, wie am TCL): Genre = hat eine Farbe, alles andere ist eine Filmreihe.
  let filmreihen = [], reiheVonFilm = null, reiheVonFilmZeit = 0;
  // Infos vom Pi (kino_pflege.py reihen -> /share/kino/reihen.json, seit 21.11.2026): sauberer Name, Reihenfolge
  // der Filme (Star Wars nach Episode) und Poster des ersten Films für die Sammlungs-Kachel
  let reihenInfo = {};
  function reiheInfo(e) { return (e && reihenInfo[e.Id]) || null; }

  /** Eine „Filmreihe“, von der nur ein Film da ist, ist keine – der Film steht dann ganz normal in seiner Kategorie. */
  function mehrereFilme(e) { const ri = reiheInfo(e); return !(ri && ri.filme && ri.filme.length < 2); }

  function istGenre(k) { return Object.prototype.hasOwnProperty.call(FARBEN, (k && k.Name) || ''); }
  function istFilmreihe(e) { return typ(e) === 'BoxSet' && !istGenre(e); }

  /** Name einer Filmreihe ohne das angehängte „Filmreihe“ bzw. „Collection“ von TMDb. */
  function reihenName(e) {
    const ri = reiheInfo(e);
    if (ri && ri.name) return ri.name;
    const voll = String((e && e.Name) || '').trim().replace(/\s+/g, ' ');
    const kurz = voll.replace(/\s*[-–]?\s*(Filmreihe|Collection|Sammlung)$/i, '').trim();
    return kurz || voll;
  }

  function sammlungenKachel(anzahl) { return { Type: 'Sammlungen', Id: '@sammlungen', Name: 'Sammlungen', ChildCount: anzahl }; }

  /** Film-Id → Filmreihe; wird 10 Minuten gemerkt. Geht etwas schief, gibt es eben keine Filmreihen-Kacheln. */
  function filmreihenMitglieder() {
    if (reiheVonFilm && Date.now() - reiheVonFilmZeit < 600000) return Promise.resolve(reiheVonFilm);
    const l = filmreihen.slice();
    // seit 23.12.2026: die Filme jeder Reihe stehen schon in reihen.json – keine Abfrage je Reihe (das waren 64)
    if (l.length && l.every(function (fr) { const ri = reiheInfo(fr); return ri && ri.filme && ri.filme.length; })) {
      const m = {};
      l.forEach(function (fr) { reiheInfo(fr).filme.forEach(function (id) { m[id] = fr; }); });
      reiheVonFilm = m;
      reiheVonFilmZeit = Date.now();
      return Promise.resolve(m);
    }
    return Promise.all(l.map(function (fr) { return jf.inhalt(fr.Id).then(function (a) { return a; }, function () { return null; }); }))
      .then(function (alle) {
        const m = {};
        let ganz = true;
        alle.forEach(function (kinder, i) {
          if (!kinder) { ganz = false; return; }
          kinder.forEach(function (o) { if (o && o.Id) m[o.Id] = l[i]; });
        });
        if (ganz) {
          reiheVonFilm = m;
          reiheVonFilmZeit = Date.now();
        }
        return m;
      });
  }

  function gesehenKachel() {
    return { Type: 'Gesehen', Id: '@gesehen', Name: 'Gesehen', ChildCount: ges.ids.length };
  }

  /** Neue Gesehen-Liste: Gesehenes aus allen offenen Reihen nehmen, Kachel nachziehen. */
  function gesehenGeaendert() {
    const alle = Object.keys(startseiten).map(function (k) { return startseiten[k]; }).concat(stapel);
    if (alle.indexOf(seite) < 0) alle.push(seite);
    alle.forEach(function (s) {
      if (s.poster) s.wandVersion = (s.wandVersion || 0) + 1;   // grüne Rahmen auf den Postern nachziehen
      if (s.ohneFilter || s.raster) return;
      for (let i = s.reihen.length - 1; i >= 0; i--) {
        const r = s.reihen[i];
        if (r.titel === 'Merkliste') continue;
        // Weiterschauen: Gesehenes fliegt auch hier raus (seit 16.11.2026), die Live-Kacheln vorne bleiben
        const wr = r.titel === 'Weiterschauen';
        const vorher = r.eintraege.length;
        r.eintraege = r.eintraege.filter(function (e) { return !istGesehen(e) || (wr && e && (e._live || e._merk)); });
        if (r.eintraege.length === vorher) continue;
        r.version++;
        r.fokus = Math.min(r.fokus, Math.max(0, r.eintraege.length - 1));
        if (!r.eintraege.length && r.geladen && s.reihen.length > 1) {
          s.reihen.splice(i, 1);
          if (s.akt > i || s.akt >= s.reihen.length) s.akt = Math.max(0, s.akt - 1);
        }
      }
    });
    const start = startseiten.filme;
    if (start) {
      start.reihen.forEach(function (r) {
        if (r.titel !== 'Kategorien') return;
        r.eintraege = r.eintraege.filter(function (e) { return typ(e) !== 'Gesehen'; });
        if (ges.ids.length) r.eintraege.push(gesehenKachel());
        r.fokus = Math.min(r.fokus, Math.max(0, r.eintraege.length - 1));
        r.version++;
      });
    }
    if (startseiten.empfohlen) empfohlenGeaendert();
    infoSchluessel = '';
    if (ansicht === A.LISTE || ansicht === A.DETAIL) zeichnen();
  }

  function gesehenOeffnen(k) {
    const neu = neueSeite('Gesehen');
    neu.kopf = k;
    neu.ohneFilter = true;
    neu.raster = true;   // Poster-Wand wie bei den Kategorien (seit 16.11.2026)
    neu.poster = true;
    neu.quer = querUeberall();
    seiteZeigen(neu);
    const ids = ges.ids.slice();
    (async function () {
      const gefunden = {};
      for (let i = 0; i < ids.length; i += 60) {
        try {
          const a = await jf.liste('/Items?userId=' + jf.benutzer + '&ids=' + ids.slice(i, i + 60).join(',') + '&fields=' + FELDER);
          a.forEach(function (e) { gefunden[e.Id] = e; });
        } catch (x) { /* dann fehlen sie */ }
      }
      const l = ids.map(function (id) { return gefunden[id]; }).filter(Boolean);
      posterWandFuellen(neu, l);
      neu.kopfInfo = l.length === 1 ? '1 Film' : l.length + ' Filme';
      if (!l.length) neu.leer = 'Noch nichts gesehen';
      if (seite === neu) fokusGeaendert();
    })();
  }

  // ------------------------------------------------------------------ Bewerten (nach dem Film ab 80 % und in den Details)
  // Wie am TCL (BewertenKarte.java, Wunsch Lukas 03.11.2026):
  // - Feld ohne Bewertung zeigt „–“, erst ↑ oder ↓ holt die 5. Abgeben schickt nur geänderte Felder
  //   (ändert Papa seine Note, bleibt Mama unberührt).
  // - Neben jedem Zähler ein Feld „Keine Bewertung“ (links neben Papa bzw. dem eigenen Zähler, rechts neben Mama):
  //   OK darauf nimmt die Bewertung heraus (Note 0). Lukas/Jonas: geht sofort raus.
  // - Jede Note hat ihren eigenen Look: 1 Gewitter mit Riss, ab 7 grün, 8 funkelt, 9 grün mit Konfetti,
  //   10 golden mit Konfetti, Luftschlangen und Lichtschein.
  // Geht über den Webhook von Automation 84 an Skript 00v (Plex bewerten) – dieselben Bewertungen wie im Dashboard.

  // Seit 05.11.2026 (Wunsch Lukas): nach dem Film ganz rechts das Feld „Noch wer dabei?“ – dort lassen sich alle dazunehmen,
  // die mitgeschaut haben (TCL: Jonas, Papa, Mama; Eltern: Lukas, Jonas; Jonas: Lukas, Papa, Mama; oder „Alle“). Jeder
  // bekommt seinen eigenen Zähler mit seiner alten Note (bleibt, wenn man sie nicht ändert) und gilt bei seinem Profil als
  // gesehen. Ohne Dazunehmen fragt das Fenster wie immer nur den, dem der Fernseher gehört.

  const B = { offen: false, film: null, namen: [], alt: [], wert: [], geaendert: [], fokus: 1, danke: 0, timer: 0,
    nurEntfernt: false, stufe: [], dom: null, eigene: 1, nachFilm: false, waehlen: false, wFokus: 0 };
  const PERSONEN_FARBE = { Lukas: '#F2B705', Moni: '#E8559A', Uli: '#1FA463', Jonas: '#2F6FEB' };
  const ALLE_BEWERTER = ['Lukas', 'Jonas', 'Uli', 'Moni'];
  const PROFIL_VON = { Lukas: 'Lukas', Jonas: 'Jonas', Uli: 'Eltern', Moni: 'Eltern' };
  const B_WORT = ['Noch keine Note', 'Katastrophe', 'Schlecht', 'Schwach', 'Mäh', 'Geht so', 'Ganz okay', 'Gut', 'Sehr gut',
    'Super!', 'Meisterwerk!'];
  const B_FARBE = ['#FFFFFF', '#E0322F', '#EF4444', '#F26B3A', '#F59E0B', '#F2C94C', '#B5D334', '#6BD48A', '#22C55E', '#39E072', '#FFD54A'];
  const B_BUNT = ['#F2B705', '#E8559A', '#22C55E', '#3E9BF0', '#FF6B35', '#A855F7', '#FFFFFF', '#2DD4BF'];
  const B_GRUEN = ['#4ADE80', '#22C55E', '#BBF7D0', '#F2B705', '#FFFFFF'];
  const B_MASS = { x: 150, z: 380, plus: 150, luecke: 26, mitte: 40, rand: 88, max: 1840 };

  function bewNamen() { return PERSON.schluessel === 'eltern' ? ['Uli', 'Moni'] : [PERSON.ha]; }
  function bewFrage() {
    if (B.namen.length > B.eigene) return 'Wie hat euch der Film gefallen?';
    return PERSON.schluessel === 'eltern' ? 'Mama und Papa, wie hat euch der Film gefallen?' : PERSON.ha + ', wie hat dir der Film gefallen?';
  }
  function bewSchild(n) { return n === 'Uli' ? 'Papa · Uli' : n === 'Moni' ? 'Mama · Moni' : n; }
  function bewKurz(n) { return n === 'Uli' ? 'Papa' : n === 'Moni' ? 'Mama' : n; }
  function notenFarbe(n) {
    const st = ['#E5484D', '#F97316', '#F2B705', '#22C55E'];
    const t = begrenzen((n - 1) / 9, 0, 1) * (st.length - 1), i = Math.min(st.length - 2, Math.floor(t));
    return mischen(st[i], st[i + 1], t - i);
  }

  /** Eigene Noten zu einem Film (Eltern: Papa / Mama), z. B. [8] oder [7, 9]. */
  function eigeneNotenListe(e) {
    const f = familieFuer(e), l = [];
    bewNamen().forEach(function (n) { if (f && f.noten[n]) l.push(f.noten[n]); });
    return l;
  }

  function eigeneNoten(e) {
    const l = eigeneNotenListe(e);
    return l.length ? 'Bewertet  ·  ' + l.join(' / ') : 'Bewerten';
  }

  function bewMehr() { return B.namen.length > 1; }
  function bewKandidaten() { return ALLE_BEWERTER.filter(function (n) { return B.namen.indexOf(n) < 0; }); }
  function bewWahl() { const k = bewKandidaten(); return k.length > 1 ? k.concat(['@alle']) : k; }

  /** Reihe des Fensters: x = Keine Bewertung, z = Zähler, plus = Noch wer dabei? (p = Person). */
  function bewSlotListe() {
    const l = B.eigene > 1 ? [{ t: 'x', p: 0 }, { t: 'z', p: 0 }, { t: 'z', p: 1 }, { t: 'x', p: 1 }] : [{ t: 'x', p: 0 }, { t: 'z', p: 0 }];
    for (let i = B.eigene; i < B.namen.length; i++) l.push({ t: 'z', p: i });
    if (B.nachFilm && bewKandidaten().length) l.push({ t: 'plus', p: -1 });
    return l;
  }
  function bewSlot() { return bewSlotListe()[B.fokus] || { t: 'z', p: 0 }; }
  function bewZSlot(pi) {
    const l = bewSlotListe();
    for (let i = 0; i < l.length; i++) if (l[i].t === 'z' && l[i].p === pi) return i;
    return 1;
  }

  function bewAenderungen() {
    const l = [];
    B.namen.forEach(function (n, i) {
      if (!B.geaendert[i] || B.wert[i] === B.alt[i]) return;
      if (B.wert[i] === 0 && B.alt[i] === 0) return;
      l.push({ i: i, note: B.wert[i] });
    });
    return l;
  }

  function bewAlteNote(fam, n) {
    const w = fam && fam.noten[n] ? Number(fam.noten[n]) : 0;
    return w >= 1 && w <= 10 ? w : 0;
  }

  /** nachFilm = true: Fenster nach dem Film (dann gibt es „Noch wer dabei?“), sonst über den Stern in den Details. */
  function bewertenOeffnen(f, nachFilm) {
    if (!f || typ(f) !== 'Movie') return;
    const fam = familieFuer(f);
    B.film = f;
    B.namen = bewNamen();
    B.eigene = B.namen.length;
    B.nachFilm = !!nachFilm;
    B.waehlen = false;
    B.wFokus = 0;
    B.alt = B.namen.map(function (n) { return bewAlteNote(fam, n); });
    B.wert = B.alt.slice();
    B.geaendert = B.namen.map(function () { return false; });
    B.stufe = B.namen.map(function () { return -1; });
    B.fokus = 1;
    B.danke = 0;
    B.nurEntfernt = false;
    B.offen = true;
    B.dom = null;
    if (leiste) leisteZu();
    bewertenZeichnen();
  }

  /** Mitschauer dazunehmen: eigener Zähler mit der alten Note, Fokus auf den ersten neuen. */
  function bewHinzu(namen) {
    const fam = familieFuer(B.film);
    let erster = -1;
    namen.forEach(function (n) {
      if (B.namen.indexOf(n) >= 0) return;
      B.namen.push(n);
      B.alt.push(bewAlteNote(fam, n));
      B.wert.push(B.alt[B.alt.length - 1]);
      B.geaendert.push(false);
      B.stufe.push(-1);
      if (erster < 0) erster = B.namen.length - 1;
    });
    B.dom = null;
    if (erster >= 0) B.fokus = bewZSlot(erster);
    bewertenZeichnen();
  }

  function bewertenSchliessen() {
    B.offen = false;
    B.danke = 0;
    B.waehlen = false;
    B.dom = null;
    clearTimeout(B.timer);
    bewertenZeichnen();
  }

  function bewWahlTaste(k) {
    const w = bewWahl();
    if (k === TASTE.ZURUECK) B.waehlen = false;
    else if (k === TASTE.LINKS && wiederholung === 0) B.wFokus = Math.max(0, B.wFokus - 1);
    else if (k === TASTE.RECHTS && wiederholung === 0) B.wFokus = Math.min(w.length - 1, B.wFokus + 1);
    else if (k === TASTE.OK && wiederholung === 0 && w.length) {
      const x = w[Math.min(B.wFokus, w.length - 1)];
      B.waehlen = false;
      bewHinzu(x === '@alle' ? bewKandidaten() : [x]);
      return;
    }
    bewertenZeichnen();
  }

  function bewertenTaste(k) {
    if (B.danke) {
      if (k === TASTE.ZURUECK || k === TASTE.OK) bewertenSchliessen();
      return;
    }
    if (B.waehlen) return bewWahlTaste(k);
    if (k === TASTE.ZURUECK) return bewertenSchliessen();
    const s = bewSlot(), pi = s.p;
    if (k === TASTE.HOCH || k === TASTE.RUNTER) {
      if (s.t === 'x') {
        B.fokus = bewZSlot(pi);
      } else if (s.t === 'z') {
        const vorher = B.wert[pi];
        if (!B.wert[pi]) B.wert[pi] = 5;
        else if (k === TASTE.HOCH) B.wert[pi] = Math.min(10, B.wert[pi] + 1);
        else B.wert[pi] = Math.max(1, B.wert[pi] - 1);
        if (B.wert[pi] !== vorher) {
          B.geaendert[pi] = true;
          bewertenZeichnen(pi);
          return;
        }
      }
    } else if (k === TASTE.LINKS && wiederholung === 0) {
      B.fokus = Math.max(0, B.fokus - 1);
    } else if (k === TASTE.RECHTS && wiederholung === 0) {
      B.fokus = Math.min(bewSlotListe().length - 1, B.fokus + 1);
    } else if (k === TASTE.OK && wiederholung === 0) {
      if (s.t === 'plus') {
        B.waehlen = true;
        B.wFokus = 0;
        bewertenZeichnen();
        return;
      }
      if (s.t === 'x') {
        B.wert[pi] = 0;
        B.geaendert[pi] = true;
        if (!bewMehr()) {
          B.nurEntfernt = true;
          return bewAenderungen().length ? bewertenSenden() : bewertenSchliessen();
        }
        B.fokus = bewZSlot(pi);
        bewertenZeichnen(pi);
        return;
      }
      B.nurEntfernt = !bewAenderungen().some(function (a) { return a.note > 0; });
      return bewertenSenden();
    }
    bewertenZeichnen();
  }

  /** Mitschauer gelten bei ihrem Profil als gesehen (Papa und Mama = Eltern). Das eigene Profil macht nachDemFilm. */
  async function bewGesehenFuer(f, namen) {
    const profile = [];
    namen.forEach(function (n) {
      const p = PROFIL_VON[n];
      if (p && p !== PERSON.ha && profile.indexOf(p) < 0) profile.push(p);
    });
    if (!profile.length) return;
    await merk.plexLaden();
    const id = merk.plexIdFuer(f) || 'jf:' + f.Id;
    const titel = (f.Name || '') + (f.ProductionYear ? ' (' + f.ProductionYear + ')' : '');
    for (let i = 0; i < profile.length; i++) {
      await merk.senden({ art: 'gesehen', wer: profile[i], id: id, titel: titel, an: 'true' });
    }
  }

  function bewertenSenden() {
    const f = B.film, namen = B.namen.slice(), l = bewAenderungen(), dazu = B.namen.slice(B.eigene);
    if (!l.length) {
      bewertenSchliessen();
      if (dazu.length) {
        hinweis('Gesehen eingetragen für ' + dazu.map(bewKurz).join(', '));
        bewGesehenFuer(f, dazu).then(function () { setTimeout(familieLaden, 3000); },
          function () { hinweis('Gesehen ließ sich nicht speichern'); });
      } else hinweis('Nichts geändert');
      return;
    }
    B.danke = Date.now();
    B.dom = null;
    bewertenZeichnen();
    B.timer = setTimeout(bewertenSchliessen, l.some(function (a) { return a.note === 10; }) ? 3200 : 2200);
    (async function () {
      try {
        await merk.plexLaden();
        const id = merk.plexIdFuer(f) || 'jf:' + f.Id;
        const titel = (f.Name || '') + (f.ProductionYear ? ' (' + f.ProductionYear + ')' : '');
        for (let i = 0; i < l.length; i++) {
          await merk.senden({ art: 'bewerten', wer: namen[l[i].i], id: id, titel: titel, wertung: String(l[i].note) });
        }
        if (dazu.length) await bewGesehenFuer(f, dazu);
        setTimeout(familieLaden, 3000);
      } catch (x) {
        hinweis('Bewertung ließ sich nicht speichern');
      }
    })();
  }

  // --- Effekte je Note (nur neu gebaut, wenn sich die Stufe ändert, damit die Animationen weiterlaufen)
  function bewZufall(k) {
    let x = (k * 374761393 + 668265263) | 0;
    x = Math.imul(x ^ (x >>> 13), 1274126177);
    x ^= x >>> 16;
    return (x & 0xFFFFFF) / 0x1000000;
  }

  function bewKonfetti(n, farben, tempo, saat) {
    let h = '';
    for (let k = 0; k < n; k++) {
      const s = k * 3 + saat * 997;
      const dauer = (2.2 + 2.4 * bewZufall(s + 2)) / tempo;
      h += '<i class="bx-k" style="left:' + (bewZufall(s + 1) * 100).toFixed(1) + '%;width:' + (10 + 6 * bewZufall(s + 3)).toFixed(0)
        + 'px;background:' + farben[k % farben.length] + ';animation-duration:' + dauer.toFixed(2)
        + 's;animation-delay:-' + (bewZufall(s + 4) * dauer).toFixed(2) + 's"></i>';
    }
    return h;
  }

  function bewFunkeln(n, farbe) {
    let h = '';
    for (let k = 0; k < n; k++) {
      const g = 16 + 20 * bewZufall(k * 7 + 5);
      h += '<i class="bx-f" style="left:' + (7 + bewZufall(k * 7 + 3) * 86).toFixed(1) + '%;top:' + (12 + bewZufall(k * 7 + 4) * 70).toFixed(1)
        + '%;width:' + g.toFixed(0) + 'px;height:' + g.toFixed(0) + 'px;color:' + farbe + ';animation-delay:-' + (k * 0.73).toFixed(2) + 's"></i>';
    }
    return h;
  }

  function bewSchlangen() {
    const stellen = [8, 28, 50, 72, 92];
    let h = '<svg class="bx-l" viewBox="0 0 380 430" preserveAspectRatio="none">';
    stellen.forEach(function (x0, i) {
      const x = x0 * 3.8, laenge = 110 + 90 * bewZufall(i * 11 + 5);
      let d = 'M' + x.toFixed(1) + ' -4';
      for (let s = 6; s <= laenge; s += 6) {
        const amp = 16 * (s / laenge) + 4;
        d += ' L' + (x + amp * Math.sin(s / 11 + i * 1.3)).toFixed(1) + ' ' + s;
      }
      h += '<path d="' + d + '" stroke="' + B_BUNT[(i * 3) % B_BUNT.length] + '" style="animation-delay:-' + (i * 0.4).toFixed(1) + 's"/>';
    });
    return h + '</svg>';
  }

  function bewRegen(n, breite, links) {
    let h = '';
    for (let k = 0; k < n; k++) {
      const dauer = 0.55 + 0.3 * bewZufall(k * 5 + 2);
      h += '<i class="bx-r" style="left:calc(' + links + '% + ' + ((bewZufall(k * 5 + 1) - 0.5) * breite).toFixed(0)
        + 'px);animation-duration:' + dauer.toFixed(2) + 's;animation-delay:-' + (bewZufall(k * 5 + 3) * dauer).toFixed(2) + 's"></i>';
    }
    return h;
  }

  // Jonas' Fernseher (leichter Modus, Wunsch Lukas 03.11.2026): deutlich weniger bewegte Teile, keine 3D-Drehungen,
  // kein Lichtschein, stehende Luftschlangen – der Look je Note bleibt, nur ruhiger.
  function bewEffekt(note, saat) {
    const wenig = LEICHT;
    if (note === 10) {
      return (wenig ? '' : '<div class="bx-schein"></div>') + bewKonfetti(wenig ? 10 : 54, B_BUNT, wenig ? 0.8 : 1, saat) + bewSchlangen();
    }
    if (note === 9) return (wenig ? '' : bewKonfetti(16, B_GRUEN, 0.7, saat)) + bewFunkeln(wenig ? 3 : 8, '#FFFFFF');
    if (note === 8) return bewFunkeln(wenig ? 2 : 4, '#D1FAE5');
    if (note === 1) {
      return '<svg class="bx-riss" viewBox="0 0 380 430" preserveAspectRatio="none"><path d="M27 0 L57 56 L38 95 L72 150 M57 56 L91 73'
        + ' M361 430 L327 374 L346 331 L308 284"/></svg>'
        + bewRegen(wenig ? 6 : 22, 150, 50) + '<div class="bx-wolke"></div><div class="bx-blitz"></div>' + (wenig ? '' : '<div class="bx-flash"></div>');
    }
    if (note === 2) return bewRegen(wenig ? 3 : 6, 110, 68) + '<div class="bx-wolke klein"></div>';
    return '';
  }

  function bewXFeld(pi, slot) {
    const entfernt = B.geaendert[pi] && B.wert[pi] === 0 && B.alt[pi] > 0;
    return '<div class="b-x' + (B.fokus === slot ? ' aktiv' : '') + (entfernt ? ' entfernt' : '') + '">'
      + '<div class="b-x-symbol"></div><div class="b-x-text">' + (entfernt ? 'Wird<br>entfernt' : 'Keine<br>Bewertung') + '</div></div>';
  }

  function bewPlusFeld(slot) {
    return '<div class="b-x b-plus' + (B.fokus === slot ? ' aktiv' : '') + '">'
      + '<div class="b-plus-symbol"></div><div class="b-x-text">Noch wer<br>dabei?</div></div>';
  }

  function bewertenAufbauen() {
    const b = el.bewerten, l = bewSlotListe(), mehr = bewMehr();
    const spalte = function (pi, slot, st) {
      return '<div class="b-spalte" data-p="' + pi + '" data-s="' + slot + '"' + st + '><div class="b-fx"></div><div class="b-rand"></div>'
        + '<div class="b-pfeil hoch"></div><div class="b-zahl"></div><div class="b-wort"></div><div class="b-pfeil runter"></div>'
        + '<div class="b-punkte">' + '<i></i>'.repeat(10) + '</div><div class="b-wer"></div><div class="b-knall"></div></div>';
    };
    let breite = 0, reihe = '';
    l.forEach(function (s, i) {
      const vorher = l[i - 1];
      const abstand = !vorher ? 0 : (vorher.t === 'z' && s.t === 'z' ? B_MASS.mitte : B_MASS.luecke);
      const st = ' style="margin-left:' + abstand + 'px"';
      breite += abstand + B_MASS[s.t];
      if (s.t === 'z') reihe += spalte(s.p, i, st);
      else reihe += '<div class="b-x-platz" data-s="' + i + '"' + st + '></div>';
    });
    // allein und ohne „Noch wer dabei?“: rechts ein leerer Platz, damit der Zähler in der Mitte bleibt (wie bisher)
    if (l.length === 2) {
      reihe += '<div class="b-x-leer" style="margin-left:' + B_MASS.luecke + 'px"></div>';
      breite += B_MASS.luecke + B_MASS.x;
    }
    // viele Mitschauer: Reihe verkleinern, damit sie auf den Bildschirm passt
    let karte = breite + B_MASS.rand, skala = 1;
    if (karte > B_MASS.max) {
      skala = (B_MASS.max - B_MASS.rand) / breite;
      karte = B_MASS.max;
    }
    b.innerHTML = '<div class="glas b-karte' + (mehr ? ' zwei' : '') + '" style="width:' + karte + 'px;left:' + Math.round((1920 - karte) / 2)
      + 'px"><div class="b-film"></div><div class="b-frage"></div><div class="b-reihe"'
      + (skala < 1 ? ' style="transform:scale(' + skala.toFixed(3) + ');transform-origin:50% 0"' : '') + '>' + reihe + '</div>'
      + '<div class="b-wahl aus"></div></div><div class="b-hilfe"></div>';
    b.querySelector('.b-film').textContent = B.film ? String(B.film.Name || '') : '';
    b.querySelector('.b-frage').textContent = bewFrage();
    B.dom = { spalten: Array.prototype.slice.call(b.querySelectorAll('.b-spalte')), x: Array.prototype.slice.call(b.querySelectorAll('.b-x-platz')),
      hilfe: b.querySelector('.b-hilfe'), wahl: b.querySelector('.b-wahl') };
    B.dom.spalten.forEach(function (sp) {
      const n = B.namen[Number(sp.getAttribute('data-p'))];
      const w = sp.querySelector('.b-wer');
      w.textContent = bewSchild(n);
      w.style.color = PERSONEN_FARBE[n] || '#fff';
    });
  }

  function bewWahlZeichnen() {
    const w = B.dom.wahl;
    w.classList.toggle('aus', !B.waehlen);
    if (!B.waehlen) {
      w.innerHTML = '';
      return;
    }
    const l = bewWahl();
    B.wFokus = Math.min(B.wFokus, Math.max(0, l.length - 1));
    let h = '<div class="b-wahl-titel">Wer hat noch mitgeschaut?</div><div class="b-wahl-reihe">';
    l.forEach(function (n, i) {
      h += '<div class="b-wahl-chip' + (i === B.wFokus ? ' aktiv' : '') + (n === '@alle' ? ' alle' : '') + '" style="--c:'
        + (PERSONEN_FARBE[n] || '#fff') + '"><i></i><span>' + (n === '@alle' ? 'Alle' : bewKurz(n)) + '</span></div>';
    });
    w.innerHTML = h + '</div>';
  }

  function bewertenZeichnen(geaendertBei) {
    const b = el.bewerten;
    b.classList.toggle('aus', !B.offen);
    document.documentElement.classList.toggle('bew-offen', B.offen);   // Tipps unter den Knöpfen ausblenden
    if (!B.offen) {
      b.innerHTML = '';
      return;
    }
    if (B.danke) return bewertenDankeZeichnen();
    if (!B.dom) bewertenAufbauen();
    const l = bewSlotListe();
    B.fokus = Math.min(B.fokus, l.length - 1);
    B.dom.spalten.forEach(function (sp) {
      const i = Number(sp.getAttribute('data-p')), slot = Number(sp.getAttribute('data-s'));
      const note = B.wert[i];
      const entfernt = B.geaendert[i] && note === 0 && B.alt[i] > 0;
      sp.className = 'b-spalte s' + note + (B.fokus === slot ? ' aktiv' : '');
      const z = sp.querySelector('.b-zahl');
      z.textContent = note ? String(note) : '–';
      z.style.color = note === 10 ? '' : (note ? B_FARBE[note] : 'rgba(255,255,255,.5)');
      const wo = sp.querySelector('.b-wort');
      wo.textContent = entfernt ? 'Wird entfernt' : B_WORT[note];
      wo.style.color = entfernt ? '#FCA5A5' : (note >= 9 || (note && note <= 2) ? B_FARBE[note] : '');
      sp.querySelector('.b-pfeil.hoch').classList.toggle('grau', note >= 10);
      sp.querySelector('.b-pfeil.runter').classList.toggle('grau', note === 1);
      const punkte = sp.querySelectorAll('.b-punkte i');
      for (let q = 0; q < 10; q++) {
        const an = q < note;
        punkte[q].style.background = an ? (note === 10 ? B_BUNT[q % B_BUNT.length] : B_FARBE[note]) : '';
        punkte[q].style.opacity = an ? '1' : '';
        punkte[q].className = (q + 1 === note ? 'jetzt' : '') + (note === 10 && an ? ' huepf' : '');
        punkte[q].style.animationDelay = note === 10 ? (-q * 0.12).toFixed(2) + 's' : '';
      }
      if (B.stufe[i] !== note) {
        sp.querySelector('.b-fx').innerHTML = bewEffekt(note, i);
        B.stufe[i] = note;
      }
      if (geaendertBei === i) {
        // kurzer Pop der Zahl, bei 10 platzt Konfetti aus der Zahl, bei 1 wackelt sie
        z.classList.remove('pop', 'wackeln');
        void z.offsetWidth;
        z.classList.add(note === 1 ? 'wackeln' : 'pop');
        const knall = sp.querySelector('.b-knall');
        if (note === 10) {
          let h = '';
          for (let k = 0; k < (LEICHT ? 10 : 36); k++) {
            const w = bewZufall(k * 13 + i * 101) * Math.PI * 2, v = 160 + 260 * bewZufall(k * 13 + 7 + i * 101);
            h += '<i style="background:' + B_BUNT[k % B_BUNT.length] + ';--dx:' + (Math.cos(w) * v).toFixed(0) + 'px;--dy:'
              + (Math.sin(w) * v + 120).toFixed(0) + 'px"></i>';
          }
          knall.innerHTML = h;
        } else knall.innerHTML = '';
      }
    });
    B.dom.x.forEach(function (xp) {
      const slot = Number(xp.getAttribute('data-s')), s = l[slot];
      if (!s) return;
      xp.innerHTML = s.t === 'plus' ? bewPlusFeld(slot) : bewXFeld(s.p, slot);
    });
    bewWahlZeichnen();
    const s = l[B.fokus] || { t: 'z', p: 0 };
    const elternAllein = B.eigene === 2 && B.namen.length === 2;
    const plus = B.nachFilm && bewKandidaten().length > 0;
    let hilfe;
    if (B.waehlen) {
      hilfe = 'OK  dazunehmen      ← →  wählen      Zurück  abbrechen';
    } else if (s.t === 'plus') {
      hilfe = 'OK  noch jemand hat mitgeschaut      ←  zurück      Zurück  später';
    } else if (s.t === 'x') {
      hilfe = bewMehr() ? 'OK  keine Bewertung für ' + bewKurz(B.namen[s.p]) + '      ← →  wechseln      Zurück  später'
        : 'OK  keine Bewertung      →  zurück zur Note      Zurück  später';
    } else if (elternAllein && !plus) {
      hilfe = '↑ ↓  Note      ← →  Papa / Mama / keine      OK  abgeben      Zurück  später';
    } else if (bewMehr()) {
      hilfe = '↑ ↓  Note      ← →  wechseln      OK  abgeben      Zurück  später';
    } else {
      hilfe = '↑ ↓  Note      ←  keine Bewertung' + (plus ? '      →  noch wer dabei?' : '') + '      OK  abgeben      Zurück  später';
    }
    B.dom.hilfe.textContent = hilfe;
  }

  function bewertenDankeZeichnen() {
    const b = el.bewerten, mehr = bewMehr(), l = bewAenderungen();
    const zehn = l.some(function (a) { return a.note === 10; });
    // Breite wie das Fenster davor, aber mindestens so breit, dass alle Namen nebeneinander passen
    const karte = Math.min(B_MASS.max, Math.max(mehr ? 1240 : 820, 240 + l.length * 330));
    let h = '<div class="glas b-karte' + (mehr ? ' zwei' : '') + ' danke" style="width:' + karte + 'px;left:' + Math.round((1920 - karte) / 2) + 'px">';
    if (zehn) h += '<div class="b-fx">' + bewKonfetti(LEICHT ? 12 : 70, B_BUNT, 1.1, 3) + '</div>';
    h += '<div class="b-haken' + (B.nurEntfernt ? ' grau' : '') + '"><svg viewBox="0 0 40 40" fill="none" stroke="#fff" stroke-width="4.5" '
      + 'stroke-linecap="round" stroke-linejoin="round"><path d="M11 21l6 6 13-14"/></svg></div>'
      + '<div class="b-danke"></div><div class="b-zus">';
    l.forEach(function (a) {
      const n = B.namen[a.i];
      h += '<span style="color:' + (a.note ? B_FARBE[a.note] : '#FCA5A5') + '">' + (mehr ? bewSchild(n) + ':  ' : '')
        + (a.note ? a.note + ' von 10' : 'entfernt') + '</span>';
    });
    h += '</div><div class="b-film b-name-unten"></div>';
    const dazu = B.namen.slice(B.eigene);
    if (dazu.length) h += '<div class="b-mit">Auch als gesehen eingetragen: ' + dazu.map(bewKurz).join(', ') + '</div>';
    h += '</div>';
    b.innerHTML = h;
    b.querySelector('.b-danke').textContent = B.nurEntfernt ? 'Bewertung entfernt'
      : (PERSON.schluessel === 'eltern' || B.namen.length > 1 ? 'Danke für eure Bewertung!' : 'Danke für deine Bewertung!');
    b.querySelector('.b-name-unten').textContent = B.film ? String(B.film.Name || '') : '';
  }

  function familieFuer(e) {
    if (!e || typ(e) !== 'Movie') return null;
    let k = familienSchluessel(e.Name, e.ProductionYear);
    if (!familie.noten[k] && !familie.gesehen[k]) {
      const n = familie.nurName[Suche.normal(e.Name)];
      if (n) k = n;
      else if (e.OriginalTitle) k = familienSchluessel(e.OriginalTitle, e.ProductionYear);
    }
    const w = familie.noten[k] || {}, g = familie.gesehen[k] || [];
    if (!Object.keys(w).length && !g.length) return null;
    return { noten: w, gesehen: g };
  }

  function familienZeile(e, immer) {
    const f = familieFuer(e);
    if (!f) return null;
    const d = div('i-familie' + (immer ? '' : ' nur-detail'));
    const namen = Object.keys(f.noten).sort(function (a, b) { return f.noten[b] - f.noten[a]; });
    if (namen.length) {
      const summe = namen.reduce(function (a, n) { return a + Number(f.noten[n] || 0); }, 0);
      const schnitt = div('f-schnitt', 'Ø ' + (summe / namen.length).toFixed(1).replace('.', ','));
      d.appendChild(schnitt);
      namen.forEach(function (n) {
        const p = div('f-note');
        const nm = document.createElement('b');
        nm.textContent = n;
        nm.style.color = FAMILIE[n] || '#fff';
        const z = document.createElement('span');
        z.textContent = f.noten[n];
        p.appendChild(nm);
        p.appendChild(z);
        d.appendChild(p);
      });
    }
    if (f.gesehen.length) d.appendChild(div('f-gesehen', 'Gesehen: ' + f.gesehen.join(', ')));
    return d;
  }

  // ------------------------------------------------------------------ Zustand

  function neueReihe(titel, quelle, form) {
    return { titel: titel, quelle: quelle, form: form, eintraege: [], fokus: 0, geladen: false, laedt: false,
      el: null, titelEl: null, streifen: null, karten: {}, version: 0, gebaut: -1, platzhalter: false };
  }

  function reiheAus(titel, liste, form) {
    const r = neueReihe(titel, null, form);
    r.eintraege = liste.filter(Boolean);
    r.geladen = true;
    return r;
  }

  function neueSeite(titel) { return { titel: titel, reihen: [], akt: 0, leer: null, kopf: null, ohneFilter: false, raster: false, poster: false }; }

  let ansicht = A.LADEN;
  let bereich = 'filme';
  const startseiten = {};
  const stapel = [];
  let seite = neueSeite('');
  let filmeId = null, serienId = null, fotosId = null;

  let qcCode = null, qcSecret = null, qcTimer = 0, qcFehler = 0, fehlerText = null;
  let detailKnopf = 0, detailEintrag = null, detailZurueck = A.LISTE;
  let detailKnoepfe = [];        // [{art, text}] – Abspielen/Fortsetzen, Von vorne, Trailer, Merken
  let detailTrailer = null;      // {id, yt, titel} zum Film in der Detailansicht
  // Neue Filmansicht (Pilot bei Horror, 23.12.2026): Bild mit eigenem Platz, unten „Passt dazu“
  let detailNeu = false, detailVoll = null, detailDazu = [], detailUnten = false, detailDazuFokus = 0;
  let detailStapel = [];         // [{film, platz}] – Filme, von denen aus „Passt dazu“ geöffnet wurde

  let leiste = false, leistePos = 0, leisteMaus = false;

  let suchText = '';
  let treffer = [], trefferVersion = 0;
  let tasteZeile = 1, tasteSpalte = 0, trefferFokus = 0, inTreffern = false;
  let sucheZurueck = A.LISTE;

  const fotos = [];
  let fotoIdx = 0, diashow = false, fotoInfoAn = false, fotoInfoTimer = 0, diaTimer = 0;

  const titelbilder = {};      // Ordner-Id -> Bild-URL ('' = keins)
  const titelbildLaedt = {};
  // gefundene Titelbilder bleiben am Fernseher gespeichert (Fotos in alten Ordnern ändern sich praktisch nie)
  let titelSpeicher = {};
  try { titelSpeicher = JSON.parse(speicherLesen('lk_titelbilder2') || '{}') || {}; } catch (e) { titelSpeicher = {}; }
  const titelWarteschlange = [];
  let titelLaufend = 0;

  // ------------------------------------------------------------------ DOM aufbauen

  const el = {};

  const SONDER_SYMBOL = [
    '<svg viewBox="0 0 34 24" fill="none" stroke="currentColor" stroke-width="2.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 10v7h26v-7"/></svg>',
    '<svg viewBox="0 0 34 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M11 3h19v18H11L3 12z"/><path d="M16 8.500l8 7M24 8.500l-8 7"/></svg>',
    '<svg viewBox="0 0 26 26" fill="none" stroke="currentColor" stroke-width="2.3" stroke-linecap="round" stroke-linejoin="round"><path d="M3.500 6.500h19M9.500 6.500V3.500h7v3M5.500 6.500l1.300 16h12.400l1.300-16M10.700 11v7M15.300 11v7"/></svg>'];

  function bauen() {
    const b = div();
    b.id = 'buehne';
    b.innerHTML = ''
      + '<div class="ebene" id="bgs"><div class="bg"></div><div class="bg"></div></div>'
      + '<div class="ebene" id="szfilm"></div>'
      + '<div class="ebene" id="verlauf"></div>'
      + '<div class="ebene" id="verlauf2"></div>'
      + '<div class="ebene" id="fx"></div>'
      + '<div class="ebene" id="liste"><div id="reihen"></div><div id="info"></div><div class="ebene aus" id="fs"></div></div>'
      + '<div class="ebene aus" id="wand"><div class="w-kopf"><div class="w-name"></div><div class="w-titel"></div><div class="w-info"></div>'
      + '  <div class="w-rechts"></div></div><div class="w-fenster"><div class="w-gitter"></div><div class="w-leer"></div></div></div>'
      + '<div class="ebene aus" id="suche">'
      + '  <div class="glas feld">' + svg(SYMBOLE[0]) + '<div class="text"></div></div>'
      + '  <div class="tastatur"></div><div class="kopf"></div><div class="vorschlaege"></div><div class="held"></div>'
      + '  <div class="fenster"><div class="gitter"></div></div>'
      + '</div>'
      + '<div class="ebene aus" id="mitte"></div>'
      + '<div class="ebene aus" id="foto"><div class="fbild"></div><div class="fbild"></div>'
      + '  <div class="f-video aus"></div><div class="f-pille aus"></div></div>'
      + '<div class="ebene" id="leiste-dunkel"></div>'
      + '<div class="glas" id="leiste"><div class="pille"></div><div class="punkt"></div></div>'
      + '<div class="ebene aus" id="trailer"><div class="t-box"></div>'
      + '  <div class="ebene p-leiste t-leiste"><div class="p-oben"></div><div class="p-unten"></div>'
      + '    <div class="t-marke">Trailer</div><div class="p-titel t-titel"></div>'
      + '    <div class="p-bahn"><div class="p-pos t-pos"></div><div class="p-knubbel t-knubbel"></div></div>'
      + '    <div class="p-zeit t-zeit"></div><div class="p-rest t-rest"></div>'
      + '    <div class="p-pause t-pause aus"></div><div class="p-meldung t-meldung aus"></div></div></div>'
      + '<div class="hinweis aus"></div>'
      + '<div class="ebene aus" id="bewerten"></div>'
      + '<div class="ebene aus" id="player">'
      + '  <video preload="auto"></video>'
      + '  <div class="p-untertitel"></div>'
      + '  <div class="ebene p-leiste">'
      + '    <div class="p-oben"></div><div class="p-unten"></div>'
      + '    <img class="p-logo aus" alt=""><div class="p-titel"></div>'
      + '    <div class="p-bahn"><div class="p-puffer"></div><div class="p-pos"></div><div class="p-knubbel"></div></div>'
      + '    <div class="p-zeit"></div><div class="p-rest"></div><div class="p-blase aus"></div>'
      + '    <div class="p-pause aus"></div><div class="p-meldung aus"></div>'
      + '    <div class="p-menue aus"></div>'
      + '  </div>'
      + '</div>';
    document.body.appendChild(b);

    const q = function (s) { return b.querySelector(s); };
    el.buehne = b;
    el.bg = Array.prototype.slice.call(b.querySelectorAll('.bg'));
    el.bgs = q('#bgs');
    el.szfilm = q('#szfilm');
    el.verlauf = q('#verlauf');
    el.verlauf2 = q('#verlauf2');
    el.fx = q('#fx');
    el.liste = q('#liste');
    el.reihen = q('#reihen');
    el.info = q('#info');
    el.fs = q('#fs');
    el.suche = q('#suche');
    el.sText = q('#suche .feld .text');
    el.tastatur = q('#suche .tastatur');
    el.sKopf = q('#suche .kopf');
    el.sHeld = q('#suche .held');
    el.sVor = q('#suche .vorschlaege');
    el.gitter = q('#suche .gitter');
    el.mitte = q('#mitte');
    el.foto = q('#foto');
    el.fbild = Array.prototype.slice.call(b.querySelectorAll('.fbild'));
    el.fVideo = q('.f-video');
    el.fPille = q('.f-pille');
    el.dunkel = q('#leiste-dunkel');
    el.leiste = q('#leiste');
    el.lPille = q('#leiste .pille');
    el.lPunkt = q('#leiste .punkt');
    el.player = q('#player');
    el.video = q('#player video');
    el.untertitel = q('.p-untertitel');
    el.pLeiste = q('.p-leiste');
    el.pLogo = q('.p-logo');
    el.pTitel = q('.p-titel');
    el.pPuffer = q('.p-puffer');
    el.pPos = q('.p-pos');
    el.pKnubbel = q('.p-knubbel');
    el.pZeit = q('.p-zeit');
    el.pRest = q('.p-rest');
    el.pBlase = q('.p-blase');
    el.pPause = q('.p-pause');
    el.pMeldung = q('.p-meldung');
    el.pMenue = q('.p-menue');
    el.trailer = q('#trailer');
    el.tBox = q('#trailer .t-box');
    el.tLeiste = q('#trailer .t-leiste');
    el.tTitel = q('#trailer .t-titel');
    el.tPos = q('#trailer .t-pos');
    el.tKnubbel = q('#trailer .t-knubbel');
    el.tZeit = q('#trailer .t-zeit');
    el.tRest = q('#trailer .t-rest');
    el.tPause = q('#trailer .t-pause');
    el.tMeldung = q('#trailer .t-meldung');
    el.hinweis = q('.hinweis');
    el.bewerten = q('#bewerten');
    el.wand = q('#wand');
    el.wName = q('#wand .w-name');
    el.wTitel = q('#wand .w-titel');
    el.wInfo = q('#wand .w-info');
    el.wRechts = q('#wand .w-rechts');
    el.wGitter = q('#wand .w-gitter');
    el.wLeer = q('#wand .w-leer');

    // Seitenleiste
    el.lEintraege = LEISTE.map(function (name, i) {
      const e = div('l-eintrag' + (i < APPS.length ? ' l-app' : ''));
      e.innerHTML = svg(i < APPS.length ? APP_SYMBOL : SYMBOLE[i - APPS.length]) + '<span></span>';
      e.querySelector('span').textContent = name;
      e.style.top = leisteTop(i) + 'px';
      e._leiste = i;
      el.leiste.appendChild(e);
      return e;
    });
    const linie = div('l-linie');
    linie.style.top = Math.round((leisteTop(APPS.length - 1) + leisteTop(APPS.length)) / 2 + 39) + 'px';
    el.leiste.appendChild(linie);

    // Bildschirmtastatur
    el.tasten = [];
    for (let i = 0; i < 3; i++) {
      const t = div('taste breit');
      t.innerHTML = SONDER_SYMBOL[i] + '<span></span>';
      t.querySelector('span').textContent = ['Leerzeichen', 'Löschen', 'Alles löschen'][i];
      t.style.left = (LINKS + i * 2 * 112) + 'px';
      t.style.top = '222px';
      t._taste = [0, i * 2];
      el.tastatur.appendChild(t);
      el.tasten.push(t);
    }
    for (let z = 0; z < TASTEN.length; z++) {
      for (let s = 0; s < 6; s++) {
        const t = div('taste', TASTEN[z][s] === 'ß' ? 'ß' : TASTEN[z][s].toUpperCase());
        t.style.left = (LINKS + s * 112) + 'px';
        t.style.top = (222 + (z + 1) * 96) + 'px';
        t._taste = [z + 1, s];
        el.tastatur.appendChild(t);
        el.tasten.push(t);
      }
    }

    playerVorbereiten();
  }

  function skalieren() {
    const w = window.innerWidth || 1920, h = window.innerHeight || 1080;
    const s = Math.min(w / 1920, h / 1080);
    el.skala = s;
    el.versatzX = (w - 1920 * s) / 2;
    el.versatzY = (h - 1080 * s) / 2;
    el.buehne.style.transform = 'translate(' + el.versatzX + 'px,' + el.versatzY + 'px) scale(' + s + ')';
  }

  function sofort(e) {
    e.classList.add('sofort');
    void e.offsetWidth;
  }

  function sofortEnde(e) {
    void e.offsetWidth;
    e.classList.remove('sofort');
  }

  // ------------------------------------------------------------------ Anmelden (Quick Connect)

  async function anmelden() {
    ansicht = A.ANMELDEN;
    qcCode = null;
    qcSecret = null;
    qcFehler = 0;
    clearTimeout(qcTimer);
    zeichnen();
    try {
      const o = await jf.anfrage('POST', '/QuickConnect/Initiate');
      qcCode = o.Code;
      qcSecret = o.Secret;
      zeichnen();
      qcTimer = setTimeout(qcPruefen, 3000);
    } catch (e) {
      fehler(e && e.status === 401 ? 'Quick Connect ist in Jellyfin ausgeschaltet' : 'Jellyfin ist nicht erreichbar');
    }
  }

  async function qcPruefen() {
    if (ansicht !== A.ANMELDEN || !qcSecret) return;
    const s = qcSecret;
    try {
      const o = await jf.anfrage('GET', '/QuickConnect/Connect?secret=' + encodeURIComponent(s));
      if (ansicht !== A.ANMELDEN || s !== qcSecret) return;
      qcFehler = 0;
      if (o.Authenticated) {
        const a = await jf.anfrage('POST', '/Users/AuthenticateWithQuickConnect', { Secret: s });
        jf.token = a.AccessToken;
        jf.benutzer = a.User.Id;
        speicherSetzen('lk_token', jf.token);
        speicherSetzen('lk_user', jf.benutzer);
        laden();
      } else {
        qcTimer = setTimeout(qcPruefen, 3000);
      }
    } catch (e) {
      // abgelaufener Code: nach ein paar Fehlversuchen einen neuen holen
      if (++qcFehler >= 3) anmelden();
      else qcTimer = setTimeout(qcPruefen, 5000);
    }
  }

  function fehler(text) {
    fehlerText = text;
    ansicht = A.FEHLER;
    zeichnen();
  }

  // ------------------------------------------------------------------ Laden der Bereiche

  async function laden() {
    ansicht = A.LADEN;
    zeichnen();
    try {
      const views = await jf.bibliotheken();
      views.forEach(function (v) {
        const t = v.CollectionType;
        if (t === 'movies') filmeId = v.Id;
        else if (t === 'tvshows') serienId = v.Id;
        else if ((t === 'homevideos' || t === 'photos') && !fotosId) fotosId = v.Id;
      });
      // Merkliste und Bewertungen aus HA vor der Startseite holen (höchstens 4 Sekunden warten)
      await Promise.race([
        (async function () {
          try { await merk.laden(); } catch (e) { /* ohne Merkliste weiter */ }
          await familieLaden();
        })(),
        new Promise(function (ok) { setTimeout(ok, 4000); })
      ]);
      clearInterval(laden.familieTimer);
      laden.familieTimer = setInterval(familieLaden, 180000);
      const s = await filmeSeite();
      zeigeStart('filme', s);
      clearInterval(laden.auftragTimer);
      laden.auftragTimer = setInterval(auftragPruefen, 4000);
      auftragPruefen();
    } catch (e) {
      if (!jf.angemeldet()) anmelden();
      else fehler('Jellyfin ist nicht erreichbar');
    }
  }

  async function bereichOeffnen(b) {
    if (b === 'musik') return musikOeffnen();
    stapel.length = 0;
    if (b === 'merkliste') startseiten.merkliste = merklisteSeite();
    if (b === 'empfohlen') startseiten.empfohlen = empfohlenSeite();
    if (b === 'merkliste' || b === 'empfohlen') familieLaden(); // frisch aus HA nachziehen
    const fertig = startseiten[b];
    bereich = b;
    if (fertig) {
      seite = fertig;
      ansicht = A.LISTE;
      nachladen();
      fokusGeaendert();
      return;
    }
    ansicht = A.LADEN;
    zeichnen();
    try {
      const s = b === 'serien' ? await serienSeite() : b === 'fotos' ? await fotosSeite() : await filmeSeite();
      zeigeStart(b, s);
    } catch (e) {
      fehler('Jellyfin ist nicht erreichbar');
    }
  }

  function zeigeStart(b, s) {
    startseiten[b] = s;
    if (b === 'filme') liveEinsetzen(null);
    if (bereich !== b) return;
    seite = s;
    ansicht = A.LISTE;
    nachladen();
    fokusGeaendert();
    // Startseite steht: jetzt alles für Kategorien und Suche in den Speicher (stört nicht, läuft in kleinen Portionen)
    if (b === 'filme') genreLaden();
    if (b === 'filme') setTimeout(function () { if (!P.offen) katalogLaden(600000).then(null, function () { /* dann beim Öffnen */ }); }, 900);
  }

  async function filmeSeite() {
    const s = neueSeite('Filme');
    const l = await Promise.all([jf.weiterschauen(), jf.neu(), jf.sammlungen(),
      fetch('../reihen.json?t=' + Date.now()).then(function (r) { return r.json(); }).then(function (j) {
        reihenInfo = (j && j.reihen) || reihenInfo;
      }, function () { /* ohne Liste wie bisher */ })]);
    const weiter = l[0], neu = l[1], samml = l[2];
    // Weiterschauen und Merkliste in einer Reihe (Wunsch Lukas 21.11.2026): links was man weiterschauen kann,
    // rechts daneben die Merkliste. Den Merkliste-Teil setzt liveEinsetzen() neu zusammen (auch nach jeder Änderung).
    const wr = reiheAus('Weiterschauen', weiter, POSTER);
    const mt = merkTeil(weiter.map(function (e) { return e.Id; }));
    wr.eintraege = wr.eintraege.concat(mt);
    wr.merkN = mt.length;
    if (wr.eintraege.length) s.reihen.push(wr);
    s.reihen.push(reiheAus('Neu', neu.filter(function (e) { return !istGesehen(e); }), POSTER));
    // Genre-Kategorien und Filmreihen trennen; die Filmreihen stecken hinter der Kachel „Sammlungen“
    const genres = samml.filter(istGenre);
    filmreihen = samml.filter(function (k) { return !istGenre(k) && mehrereFilme(k); });
    reiheVonFilm = null;
    if (genres.length || filmreihen.length || ges.ids.length) {
      const kat = reiheAus('Kategorien', genres, POSTER);
      if (filmreihen.length) kat.eintraege.unshift(sammlungenKachel(filmreihen.length));
      if (ges.ids.length) kat.eintraege.push(gesehenKachel());
      s.reihen.push(kat);
      genres.forEach(function (k) { s.reihen.push(neueReihe(k.Name, 'samml:' + k.Id, POSTER)); });
    }
    s.reihen.push(neueReihe('Alle Filme', '@alle', POSTER));
    return s;
  }

  // -------------------------------------------------- Musik und Karaoke (04.11.2026, Wunsch Lukas)
  // Der ganze Bereich steckt in musik.js (gleiche Datei wie am TCL). Er liegt als eigene Ebene über allem und hat
  // links eine eigene Leiste im gleichen Aussehen. Wählt man dort etwas anderes, endet die Musik und app.js macht weiter.

  let musikSkript = null;

  function musikModul() {
    if (window.LukasMusik) return Promise.resolve(window.LukasMusik);
    if (!musikSkript) {
      musikSkript = new Promise(function (ok, nein) {
        const sk = document.createElement('script');
        sk.src = 'musik.js?t=' + Date.now();
        sk.onload = function () { ok(window.LukasMusik); };
        sk.onerror = function () { musikSkript = null; nein(new Error('musik.js fehlt')); };
        document.body.appendChild(sk);
      });
    }
    return musikSkript;
  }

  function musikOpts() {
    return {
      server: SERVER, token: jf.token, benutzer: jf.benutzer, auth: function () { return jf.auth(); },
      leicht: LEICHT, eigeneLeiste: true, leisteNamen: LEISTE, apps: APPS.length,
      musikPos: APPS.length + 1 + BEREICHE.indexOf('musik'), verlassen: musikVerlassen
    };
  }

  function musikOeffnen() {
    leiste = false;
    leisteMaus = false;
    zeichnen();
    musikModul().then(function (LM) { LM.bereich(musikOpts()); }, function () { hinweis('Musik lässt sich gerade nicht laden'); });
  }

  // In der Musik-Leiste etwas anderes gewählt (die Musik ist da schon aus)
  function musikVerlassen(pos) {
    if (pos < APPS.length) {
      leiste = true;
      leistePos = pos;
      zeichnen();
      appOeffnen(pos);
      return;
    }
    leisteWaehlen(pos);
  }

  const MUSIK_TASTEN = {};
  function musikTaste(k) {
    if (!MUSIK_TASTEN[TASTE.OK]) {
      MUSIK_TASTEN[TASTE.OK] = 'ok'; MUSIK_TASTEN[TASTE.LINKS] = 'links'; MUSIK_TASTEN[TASTE.RECHTS] = 'rechts';
      MUSIK_TASTEN[TASTE.HOCH] = 'hoch'; MUSIK_TASTEN[TASTE.RUNTER] = 'runter'; MUSIK_TASTEN[TASTE.ZURUECK] = 'zurueck';
      MUSIK_TASTEN[MEDIEN.PLAY] = 'play'; MUSIK_TASTEN[MEDIEN.PAUSE] = 'pause'; MUSIK_TASTEN[MEDIEN.STOP] = 'stop';
      MUSIK_TASTEN[MEDIEN.VOR] = 'vor'; MUSIK_TASTEN[MEDIEN.RUECK] = 'rueck'; MUSIK_TASTEN[MEDIEN.PLAYPAUSE] = 'playpause';
    }
    if (MUSIK_TASTEN[k]) window.LukasMusik.taste(MUSIK_TASTEN[k]);
  }

  async function serienSeite() {
    const s = neueSeite('Serien');
    const l = await Promise.all([jf.serienWeiterschauen(), jf.naechsteFolgen(), jf.neueSerien(), jf.serien()]);
    if (l[0].length) s.reihen.push(reiheAus('Weiterschauen', l[0], QUER));
    if (l[1].length) s.reihen.push(reiheAus('Nächste Folgen', l[1], QUER));
    if (l[2].length) s.reihen.push(reiheAus('Neu', l[2], POSTER));
    if (l[3].length) s.reihen.push(reiheAus('Alle Serien', l[3], POSTER));
    if (!s.reihen.length) s.leer = 'Noch keine Serien';
    return s;
  }

  async function fotosSeite() {
    const s = neueSeite('Fotos');
    if (!fotosId) {
      s.leer = 'Noch keine Fotos';
      return s;
    }
    // Die oberste Ebene ändert sich selten: aus dem Speicher sofort zeigen, im Hintergrund auffrischen
    const schluessel = 'lk_fotos_' + fotosId;
    let inhalt = null;
    try { inhalt = JSON.parse(speicherLesen(schluessel) || 'null'); } catch (e) { inhalt = null; }
    if (!inhalt) {
      inhalt = await jf.fotoWurzel(fotosId);
      speicherSetzen(schluessel, JSON.stringify(inhalt));
    } else {
      jf.fotoWurzel(fotosId).then(function (a) { speicherSetzen(schluessel, JSON.stringify(a)); }, function () {});
    }
    // Wie in Plex: alle Ordner nach Namen als Kachel-Wand, lose Bilder dahinter
    const ordner = inhalt.filter(function (o) { return o && o.IsFolder; });
    const lose = inhalt.filter(function (o) { return o && !o.IsFolder; });
    if (!ordner.length && !lose.length) {
      s.leer = 'Die Fotos werden gerade eingelesen';
      return s;
    }
    rasterFuellen(s, ordner.concat(lose));
    s.kopfInfo = ordner.length + ' Ordner' + (lose.length ? ' · ' + anzahlText(lose) : '');
    return s;
  }

  /** Reihen in der Nähe des Fokus nachladen. */
  function nachladen() {
    const s = seite;
    for (let i = Math.max(0, s.akt - 1); i < Math.min(s.reihen.length, s.akt + 3); i++) {
      const r = s.reihen[i];
      if (r.geladen || r.laedt || !r.quelle) continue;
      r.laedt = true;
      holen(r.quelle).then(function (a) {
        r.eintraege = a.filter(function (e) { return e && (s.ohneFilter || !istGesehen(e)); });
        r.geladen = true;
        r.laedt = false;
        r.version++;
        if (seite === s) {
          if (s.reihen.indexOf(r) === s.akt) fokusGeaendert();
          else zeichnen();
        }
      }, function () { r.laedt = false; });
    }
  }

  function holen(quelle) {
    if (quelle === '@alle') return jf.alle();
    if (quelle.indexOf('samml:') === 0) return jf.inhalt(quelle.substring(6));
    if (quelle.indexOf('ordner:') === 0) return jf.ordner(quelle.substring(7));
    if (quelle.indexOf('staffel:') === 0) {
      const t = quelle.split(':');
      return jf.folgen(t[1], t[2]);
    }
    return Promise.resolve([]);
  }

  /** Nach dem Film: Weiterschauen und den Film selbst frisch holen. */
  async function nachDemFilm(f, quote) {
    const b = bereich;
    // ab 80 %: bei diesem Profil gesehen, und fragen, wie er gefallen hat
    if (f && typ(f) === 'Movie' && quote >= GESEHEN_GRENZE) {
      gesehenDazu(f);
      bewertenOeffnen(f, true);
    }
    try {
      const l = await Promise.all([f ? jf.film(f.Id) : Promise.resolve(null),
        b === 'serien' ? jf.serienWeiterschauen() : jf.weiterschauen()]);
      const frisch = l[0], weiter = l[1];
      if (frisch) {
        ersetzen(frisch);
        katalogErsetzen(frisch);
        if (detailEintrag && frisch.Id === detailEintrag.Id) detailEintrag = frisch;
      }
      const start = startseiten[b];
      if (b === 'filme') {
        liveEinsetzen(weiter);   // Weiterschauen + Live + Merkliste in einer Reihe
      } else if (start && b !== 'fotos') {
        const w = start.reihen[0];
        if (w && w.titel === 'Weiterschauen') {
          w.eintraege = weiter.slice();
          w.version++;
          w.fokus = Math.min(w.fokus, Math.max(0, w.eintraege.length - 1));
          if (!w.eintraege.length && start.reihen.length > 1) {
            start.reihen.shift();
            if (start.akt > 0) start.akt--;
          }
        } else if (weiter.length) {
          start.reihen.unshift(reiheAus('Weiterschauen', weiter, b === 'serien' ? QUER : POSTER));
          if (seite === start) start.akt++;
        }
      }
      fokusGeaendert();
    } catch (e) { /* nicht schlimm */ }
  }

  function ersetzen(neu) {
    const alle = Object.keys(startseiten).map(function (k) { return startseiten[k]; }).concat(stapel, [seite]);
    alle.forEach(function (s) {
      s.reihen.forEach(function (r) {
        for (let i = 0; i < r.eintraege.length; i++) {
          if (r.eintraege[i] && r.eintraege[i].Id === neu.Id && !r.eintraege[i]._live) {
            r.eintraege[i] = r.eintraege[i]._merk ? Object.assign({}, neu, { _merk: true }) : neu;
            r.version++;
          }
        }
      });
    });
  }

  // ------------------------------------------------------------------ Fokus

  function aktuelle() {
    if (!seite.reihen.length) return null;
    return seite.reihen[begrenzen(seite.akt, 0, seite.reihen.length - 1)];
  }

  function fokusEintrag() {
    const r = aktuelle();
    if (!r || !r.eintraege.length) return null;
    return r.eintraege[begrenzen(r.fokus, 0, r.eintraege.length - 1)];
  }

  function heldEintrag() {
    if (ansicht === A.DETAIL && detailEintrag) return detailEintrag;
    if (ansicht === A.SUCHE) return inTreffern && trefferFokus < treffer.length ? treffer[trefferFokus] : null;
    return fokusEintrag();
  }

  let bgTimer = 0;

  function fokusGeaendert() {
    clearTimeout(bgTimer);
    bgTimer = setTimeout(hintergrundLaden, LEICHT ? 300 : 130);
    zeichnen();
  }

  function hintergrundLaden() {
    if (ansicht === A.DETAIL && detailNeu && detailEintrag) {
      const f = detailEintrag;
      seiteBild(f, function (b) {
        if (ansicht !== A.DETAIL || detailEintrag !== f) return;
        if (b) hintergrundSetzen(null, 'seite:' + f.Id, null, b.leinwand);
        else hintergrundSetzen(hintergrundUrl(f), null);
        zeichnen();
      });
      return;
    }
    // In der Foto-Wand bleibt der Hintergrund ruhig: Titelbild des Ordners (Startseite: dunkel)
    const wand = seite.raster && ansicht === A.LISTE;
    const e = wand ? seite.kopf : heldEintrag();
    if (!e) {
      if (wand) hintergrundSetzen(null, '#1B1E25');
      return;
    }
    // Sammlung mit eigenem Bild: Filmreihe (Bild von Jellyfin) oder Kategorie mit gezeichneter Szene (seit 16.11.2026)
    const sammlungMitBild = typ(e) === 'BoxSet' && !!hintergrundTag(e);
    const genre = sammlungMitBild && !istFilmreihe(e) ? e.Name : null;
    const riH = typ(e) === 'BoxSet' && !sammlungMitBild && istFilmreihe(e) ? reiheInfo(e) : null;
    if (riH && riH.bild) {
      // Filmreihe ohne eigenes Bild (z. B. Marvel Cinematic Universe): Szenenbild des ersten Films (21.11.2026)
      hintergrundSetzen(hintergrundBild(riH.bild.id, null), null);
      return;
    }
    if ((typ(e) === 'BoxSet' && !sammlungMitBild) || typ(e) === 'Gesehen' || typ(e) === 'Sammlungen') {
      hintergrundSetzen(null, typ(e) === 'Gesehen' ? '#3E4A5E' : typ(e) === 'Sammlungen' ? '#3A3380' : FARBEN[e.Name] || '#444444');
      return;
    }
    const url = genre ? genreHintergrund(e.Id, hintergrundTag(e)) : hintergrundUrl(e);
    if (!url) hintergrundSetzen(null, '#1D2027');
    else hintergrundSetzen(url, null, genre);
    if (!wand) nachbarnVorab();
  }

  const vorabBilder = [];
  let vorabTimer = 0;
  function nachbarnVorab() {
    clearTimeout(vorabTimer);
    if (LEICHT || ansicht !== A.LISTE || P.offen) return;
    vorabTimer = setTimeout(function () {
      const r = aktuelle();
      if (!r || r.form !== POSTER) return;
      [1, -1, 2].forEach(function (d) {
        const n = r.eintraege[r.fokus + d];
        if (!n || typ(n) !== 'Movie' || !hintergrundTag(n)) return;
        const u = hintergrundUrl(n);
        if (!u || vorabBilder.some(function (b) { return b._u === u; })) return;
        const img = new Image();
        img._u = u;
        img.decoding = 'async';
        img.src = u;
        vorabBilder.push(img);
        if (vorabBilder.length > 8) vorabBilder.shift();
      });
    }, 260);
  }

  // ------------------------------------------------------------------ Genre-Szenen: ein bisschen Leben (16.11.2026)
  // Über dem gezeichneten Hintergrund einer Kategorie bewegt sich etwas Passendes (Funken bei Action, Herzen bei
  // Liebesfilmen …). Bewusst sparsam: wenige kleine Teile, reine CSS-Bewegung (nur transform und opacity, das macht
  // die Grafikkarte), im leichten Modus (Jonas) gar nichts. In der geöffneten Kategorie rutscht das Bild nach oben
  // (hub = so viele Pixel), damit der wichtigste Teil des Motivs im schmalen Streifen über den Postern steht.
  const FX = {
    // hub = so weit rutscht das Bild in der geöffneten Kategorie nach oben: [erste Zeile (oberes Drittel frei), weiter unten (schmaler Streifen)]
    'Action':          { hub: [90, 200],  art: 'action',   n: 14, feld: [1350, 300, 520, 120], dx: [-60, 60],  dy: [-420, -280], t: [3, 6.5] },
    'Komödien':        { hub: [90, 180],  art: 'konfetti', n: 16, feld: [1000, -30, 900, 10],  dx: [-40, 40],  dy: [540, 580],   t: [5, 9], dreh: 720 },
    'Horror':          { hub: [60, 180],  art: 'fleder',   n: 9,  feld: [1960, 50, 10, 300],   dx: [-1250, -1150], dy: [-40, 40], t: [8, 15], innen: true },
    'Thriller':        { hub: [60, 150],  art: 'regen',    n: 26, feld: [980, -60, 990, 10],   dx: [-46, -46], dy: [600, 600],   t: [0.8, 1.5] },
    'Science-Fiction': { hub: [60, 170],  art: 'sterne',   n: 20, feld: [900, 0, 1010, 300],   t: [1.6, 4], funkeln: true },
    'Krimi':           { hub: [140, 200], art: 'staub',    n: 12, feld: [1300, 190, 300, 290], dx: [-20, 20],  dy: [-46, -20],   t: [7, 13] },
    'Drama':           { hub: [150, 290], art: 'staub',    n: 12, feld: [1450, 0, 210, 470],   dx: [-16, 16],  dy: [20, 46],     t: [7, 13] },
    'Abenteuer':       { hub: [110, 250], art: 'blatt',    n: 11, feld: [1000, -30, 900, 10],  dx: [-70, 70],  dy: [540, 580],   t: [7, 12], dreh: 300 },
    'Fantasy':         { hub: [30, 200],  art: 'funken',   n: 14, feld: [980, 10, 920, 400],   t: [2.2, 4.5], funkeln: true },
    'Mystery':         { hub: [130, 280], art: 'irrlicht', n: 11, feld: [1000, 380, 900, 90],  dx: [-40, 40],  dy: [-360, -200], t: [8, 14] },
    'Liebesfilme':     { hub: [90, 255],  art: 'herz',     n: 10, feld: [1040, 440, 840, 40],  dx: [-40, 40],  dy: [-520, -420], t: [7, 12] },
    'Kindheit':        { hub: [40, 170],  art: 'gluehwurm', n: 12, feld: [1000, 250, 900, 230], dx: [-50, 50],  dy: [-60, -10],   t: [6, 11] },
    'Kriegsfilme':     { hub: [140, 320], art: 'asche',    n: 16, feld: [1500, 0, 440, 470],   dx: [-700, -300], dy: [-70, -30], t: [6, 11] },
    'Historienfilme':  { hub: [110, 260], art: 'gold',     n: 16, feld: [1500, 0, 440, 470],   dx: [-700, -300], dy: [30, 70],   t: [6, 11] },
    'Western':         { hub: [130, 280], art: 'sand',     n: 14, feld: [940, 290, 300, 190],  dx: [700, 1000], dy: [-10, 10],   t: [2.4, 5] },
    // Space (23.12.2026): Sterne funkeln (nie vor dem Planeten), Teilchen strömen aus dem Raumschiff, ab und zu eine Sternschnuppe
    'Space':           { hub: [50, 205],  art: 'space',    n: 24, feld: [760, 8, 1150, 560],   t: [2.6, 6], funkeln: true }
  };
  FX['Familie & Animation'] = FX['Kindheit'];   // alter Name, bis 16.11.2026
  FX['Familie und Animation'] = FX['Kindheit'];
  let bgGenre = null, fxGenre = null;

  /** Fester Zufallswert 0..1 (immer gleich für dasselbe Teilchen – kein Springen beim Neuaufbau). */
  function fxZufall(i, k) {
    const x = Math.sin(i * 127.1 + k * 311.7 + 17) * 43758.5453;
    return x - Math.floor(x);
  }

  function fxSetzen(genre) {
    const f = !LEICHT && genre ? FX[genre] : null;
    const name = f ? genre : null;
    if (name === fxGenre) return;
    fxGenre = name;
    el.fx.className = 'ebene' + (f ? ' fx-' + f.art : '');
    if (!f) {
      el.fx.innerHTML = '';
      return;
    }
    let h = '';
    for (let i = 0; i < f.n; i++) {
      const x = f.feld[0] + fxZufall(i, 1) * f.feld[2], y = f.feld[1] + fxZufall(i, 2) * f.feld[3];
      if (f.art === 'space') {
        // Planet bei 1475/262 (Radius 178), Ringe 413 x 150, um 0,36 gedreht – siehe werkzeuge/genre_kunst/space.c
        const dx = x - 1475, dy = y - 262, u = (dx * 0.936 + dy * 0.352) / 430, w = (-dx * 0.352 + dy * 0.936) / 165;
        if (u * u + w * w < 1 || dx * dx + dy * dy < 195 * 195) continue;
      }
      const dauer = f.t[0] + fxZufall(i, 3) * (f.t[1] - f.t[0]);
      let st = 'left:' + Math.round(x) + 'px;top:' + Math.round(y) + 'px;animation-duration:' + dauer.toFixed(2)
        + 's;animation-delay:-' + (fxZufall(i, 4) * dauer).toFixed(2) + 's';
      if (!f.funkeln) {
        st += ';--dx:' + Math.round(f.dx[0] + fxZufall(i, 6) * (f.dx[1] - f.dx[0])) + 'px;--dy:'
          + Math.round(f.dy[0] + fxZufall(i, 7) * (f.dy[1] - f.dy[0])) + 'px';
        if (f.dreh) st += ';--r:' + Math.round((fxZufall(i, 8) > 0.5 ? 1 : -1) * f.dreh) + 'deg';
      }
      // innen: ein zweites Element für die eigene Bewegung (Fledermaus flattert), außen läuft die Strecke
      const innen = f.innen ? '<u style="animation-duration:' + (0.22 + 0.12 * fxZufall(i, 9)).toFixed(2) + 's"></u>' : '';
      h += '<i class="' + (f.funkeln ? 'fk' : 'zg') + ' n' + (i % 6) + '" style="' + st + '">' + innen + '</i>';
    }
    if (f.art === 'sterne') h += '<b class="schnuppe"></b>';
    if (f.art === 'sand') h += '<b class="laeufer"></b>';
    if (f.art === 'space') {
      h += '<b class="schnuppe"></b>';
      for (let i = 0; i < 7; i++) h += '<b class="schub" style="animation-delay:-' + (i * 0.31).toFixed(2) + 's;--q:' + Math.round((fxZufall(i, 5) - 0.5) * 14) + 'px"></b>';
    }
    el.fx.innerHTML = h;
  }

  // ------------------------------------------------------------------ Bewegte Bilder hinter den Kategorien (23.12.2026)
  // Bilder und Videos von Lukas: genre.json auf dem Pi (/share/kino/genre) sagt, welche Kategorie welches Bild hat und wie weit
  // es in der geöffneten Kategorie nach oben rutscht. Bleibt man kurz auf einer Kategorie stehen, blendet über dem ruhigen
  // Bild ein bewegtes WebP ein (nur der rechte, bewegte Teil). Bewusst kein <video>: das LG-Gerät hat dafür nur einen
  // Abspieler, der soll für Filme und Musik frei bleiben. Im leichten Modus (Jonas) bleibt es beim ruhigen Bild.
  // Fehlt genre.json, bleibt alles wie vorher (gezeichnete Szenen mit FX). Gleich gebaut wie GenreVideo.java am TCL.
  let GENRE = {}, genreStand = '', szJetzt = null, szTimer = 0;

  function genreLaden() {
    fetch('../genre/genre.json?t=' + Date.now()).then(function (r) { return r.ok ? r.json() : null; }).then(function (o) {
      if (!o || !o.kategorien) return;
      GENRE = o.kategorien;
      genreStand = o.stand || '1';
      infoSchluessel = '';                   // steht schon eine Kategorie da, bekommt sie gleich ihren Schriftzug
      if (bgGenre) zeichnen();
      setTimeout(titelVorab, 4000);
    }).catch(function () { /* dann wie vorher */ });
  }

  // Eigener Schriftzug je Kategorie (seit 24.12.2026, Wunsch Lukas: Horror mit Spinnweben …): durchsichtiges Bild genau über der
  // normalen Schrift, gleiche Stelle, gleiche Größe. genre.json: titel = {b, h: Größe, x: Rand links bis zum Textanfang, y: Grundlinie},
  // alles in Bühnen-Pixeln bei 130 px Schrift. Der Text bleibt unsichtbar darunter und kommt zurück, falls das Bild fehlt.
  // Gleich gebaut wie schriftzug() in FilmeActivity.java.

  function genreTitel(genre) { return (genre && GENRE[genre] && GENRE[genre].titel) || null; }

  function titelUrl(genre) { return '../genre/' + GENRE[genre].datei + '_titel.webp?v=' + genreStand; }

  /** Schriftzug in ziel hängen (dort steht der Name in Größe groesse mit der Zeilenhöhe zeile). fehlt() läuft, wenn das Bild nicht kommt. */
  function schriftzugDazu(ziel, genre, groesse, zeile, fehlt) {
    const t = genreTitel(genre);
    if (!t) return false;
    const f = groesse / 130, grund = groesse * (zeile / 2 + 0.36377), img = new Image();   // Grundlinie von Inter Tight in der Zeile
    img.className = 'schriftzug';
    img.alt = '';
    img.style.width = t.b * f + 'px';
    img.style.height = t.h * f + 'px';
    img.style.left = -t.x * f + 'px';
    img.style.top = grund - t.y * f + 'px';
    img.onerror = function () {
      if (img.parentNode) img.parentNode.removeChild(img);
      fehlt();
    };
    img.src = titelUrl(genre);
    ziel.appendChild(img);
    return true;
  }

  /** Alle Schriftzüge nacheinander in den Zwischenspeicher holen, damit beim Blättern keiner nachkommt. */
  function titelVorab() {
    const l = Object.keys(GENRE).filter(genreTitel);
    const weiter = function () {
      const g = l.shift();
      if (!g || P.offen) return;
      const img = new Image();
      img.onload = img.onerror = function () { setTimeout(weiter, 60); };
      img.src = titelUrl(g);
    };
    weiter();
  }

  function szFilmSetzen(genre) {
    const g = !LEICHT && genre && GENRE[genre] ? genre : null;
    if ((szJetzt && szJetzt.genre) === g || (!szJetzt && !g)) return;
    clearTimeout(szTimer);
    const alt = szJetzt && szJetzt.img;
    if (alt) {
      alt.classList.remove('an');
      setTimeout(function () { if (alt.parentNode) alt.parentNode.removeChild(alt); alt.src = ''; }, 420);
    }
    szJetzt = g ? { genre: g, img: null } : null;
    if (!g) return;
    const ich = szJetzt;
    szTimer = setTimeout(function () {
      if (szJetzt !== ich) return;
      const e = GENRE[g], img = new Image();
      ich.img = img;
      img.className = 'szf';
      img.style.left = e.webp_x + 'px';
      img.style.width = 1920 - e.webp_x + 'px';
      img.decoding = 'async';
      img.onload = function () {
        if (szJetzt !== ich) return;
        requestAnimationFrame(function () { requestAnimationFrame(function () { img.classList.add('an'); }); });
      };
      el.szfilm.appendChild(img);
      img.src = '../genre/' + e.datei + '.webp?v=' + genreStand;
    }, 600);
  }

  /** Beim Blättern in der geöffneten Kategorie steht das bewegte Bild still (24.12.2026): Es zu entpacken und gleichzeitig neue
   *  Kacheln zu zeichnen schafft der LG nicht flüssig. Nach einer guten Sekunde Ruhe läuft es weiter. */
  let szRuheTimer = 0, szTaste = 0;
  function szPause() {
    clearTimeout(szRuheTimer);
    const img = szJetzt && szJetzt.img;
    if (!img) return;
    const rest = seite.raster && ansicht === A.LISTE ? szTaste + 1200 - Date.now() : 0;
    img.style.display = rest > 0 ? 'none' : '';
    if (rest > 0) szRuheTimer = setTimeout(szPause, rest + 20);
  }

  /** Poster-Wand einer Genre-Kategorie mit gezeichneter Szene. Hängt nur an der Seite, nicht am gerade geladenen Bild –
   *  sonst sprang die Wand beim Öffnen einer Filmreihe aus einer Kategorie erst tief und dann hoch (Meldung Lukas 21.11.2026). */
  function wandMitSzene(s) {
    const k = s && s.kopf;
    return !!(s && s.raster && s.poster && k && typ(k) === 'BoxSet' && !istFilmreihe(k) && hintergrundTag(k));
  }

  /** Klassen für Genre-Szene und Wand setzen (Bild rutscht in der geöffneten Kategorie nach oben). */
  function szeneAnwenden() {
    if (!el.fx) return;
    const liste = ansicht === A.LISTE;
    const wand = liste && wandMitSzene(seite) && !!bgGenre;
    const hubs = (GENRE[bgGenre] && GENRE[bgGenre].schub) || (FX[bgGenre] && FX[bgGenre].hub) || [100, 250];
    const hub = wand ? 'translateY(-' + (seite.akt === 0 ? hubs[0] : hubs[1]) + 'px)' : '';
    el.bgs.style.transform = hub;
    // hier hört das nach oben gerutschte Bild auf: bis dahin wird die Wand ganz dunkel, sonst sieht man dort einen Absatz
    el.wand.style.setProperty('--ende', (wand ? 1078 - (seite.akt === 0 ? hubs[0] : hubs[1]) : 1080) + 'px');
    el.wand.classList.toggle('szene', liste && wandMitSzene(seite));
    // Kategorien mit neuem Hintergrund (das Bild geht links weiter): nur ein Hauch dunkler Verlauf, sonst sähe man links wieder nichts.
    // In der geöffneten Kategorie bringt die Wand ihren eigenen mit (#wand.szene.hell).
    const hell = liste && !!genreTitel(bgGenre);
    el.verlauf.classList.toggle('hell', hell);
    el.verlauf2.classList.toggle('an', hell && !wand);
    fxSetzen(liste && bgGenre && !GENRE[bgGenre] ? bgGenre : null);
    el.fx.style.transform = hub;
    szFilmSetzen(liste && bgGenre && !P.offen && !T.offen ? bgGenre : null);
    szPause();
    el.szfilm.style.transform = hub;
  }

  function hintergrundUrl(e) {
    const t = typ(e), id = e.Id;
    if (t === 'Episode') {
      const pt = e.ParentBackdropImageTags, pid = e.ParentBackdropItemId;
      if (pt && pt.length && pid) return hintergrundBild(pid, pt[0]);
      const pr = tag(e, 'Primary');
      return pr ? querUrl(id, pr, 1280) : null;
    }
    if (t === 'Photo' || t === 'Video') return querUrl(id, tag(e, 'Primary'), 1280);
    if (istOrdner(e)) {
      const pr = tag(e, 'Primary');
      if (pr) return querUrl(id, pr, 1280);
      const tb = titelbilder[id];
      return tb ? tb.replace('fillWidth=' + QW * 2, 'fillWidth=1280') : null;
    }
    const h = hintergrundTag(e);
    if (h) return hintergrundBild(id, h);
    // Film ohne Szenenbild (z. B. „AUFTRAG“): nicht das kleine Poster riesig und verpixelt über den ganzen Bildschirm
    // ziehen, sondern weichgezeichnet (macht Jellyfin) – abgedunkelt wird in hintergrundSetzen (Meldung Lukas 21.11.2026)
    const pr = tag(e, 'Primary');
    return pr ? posterUrl(id, pr, 240) + '&blur=40' : null;
  }

  function logoUrlFuer(e) {
    if (!e || (KAT.stand && KAT.stand.ohneLogo[e.Id])) return null;   // Logo nur in fremder Sprache: Titel als Schrift
    const lt = tag(e, 'Logo');
    if (lt) return logoBild(e.Id, lt);
    if (e.ParentLogoItemId && e.ParentLogoImageTag) return logoBild(e.ParentLogoItemId, e.ParentLogoImageTag);
    return null;
  }

  function kartenUrl(e, form) {
    if (!e) return null;
    const id = e.Id, t = typ(e);
    if (form === QUER) {
      if (t === 'Folder' || t === 'PhotoAlbum') {
        const pr = tag(e, 'Primary');
        if (pr) return querUrl(id, pr, QW * 2);
        let tb = titelbilder[id];
        if (tb === undefined) {
          titelbildSuchen(id);
          tb = titelbilder[id]; // kann jetzt schon aus dem Speicher da sein
        }
        return tb || null;
      }
      const pr = tag(e, 'Primary');
      if (pr || t === 'Photo' || t === 'Video') return querUrl(id, pr, QW * 2);
      const h = hintergrundTag(e);
      return h ? hintergrundBild(id, h) : null;
    }
    const ri = istFilmreihe(e) ? reiheInfo(e) : null;
    // echtes, schlichtes Szenenbild aus der Reihe (ohne Schrift, kino_pflege legt es an der Sammlung ab)
    if (ri && ri.szene && ri.szene.id) return SERVER + '/Items/' + ri.szene.id + '/Images/Backdrop/0?fillHeight=440&quality=90' + mitTag(ri.szene.tag);
    if (ri && ri.bild) return posterUrl(ri.bild.id, ri.bild.tag, 330);
    const pr = tag(e, 'Primary');
    if (pr && t === 'BoxSet' && istGenre(e)) return genreKachel(id, pr);
    if (pr) return posterUrl(id, pr, 330);
    if ((t === 'Episode' || t === 'Season') && e.SeriesId && e.SeriesPrimaryImageTag) return posterUrl(e.SeriesId, e.SeriesPrimaryImageTag, 330);
    return null;
  }

  /** Titelbild eines Foto-Ordners: aus dem Speicher, sonst höchstens 2 Suchen gleichzeitig, die zuletzt gewünschte zuerst. */
  function titelbildSuchen(ordner) {
    if (titelbildLaedt[ordner]) return;
    titelbildLaedt[ordner] = true;
    if (titelSpeicher[ordner]) {
      titelbilder[ordner] = titelSpeicher[ordner];
      return;
    }
    titelWarteschlange.push(ordner);
    titelWeiter();
  }

  function titelWeiter() {
    while (titelLaufend < 2 && titelWarteschlange.length) {
      const ordner = titelWarteschlange.pop();
      titelLaufend++;
      titelbildHolen(ordner).then(function () {
        titelLaufend--;
        titelWeiter();
      });
    }
  }

  async function titelbildHolen(ordner) {
    let url = '';
    try {
      const f = await jf.erstesFoto(ordner);
      if (f && tag(f, 'Primary')) url = querUrl(f.Id, tag(f, 'Primary'), QW * 2);
    } catch (e) { /* später nochmal */ }
    titelbilder[ordner] = url;
    if (url) {
      titelSpeicher[ordner] = url;
      speicherSetzen('lk_titelbilder2', JSON.stringify(titelSpeicher));
    } else {
      setTimeout(function () {
        delete titelbilder[ordner];
        delete titelbildLaedt[ordner];
      }, 90000);
    }
    // nur die betroffenen Karten ergänzen, nicht die ganze Reihe neu bauen (sonst flackert es)
    if (url) {
      seite.reihen.forEach(function (r) {
        Object.keys(r.karten).forEach(function (k) {
          const c = r.karten[k], e = r.eintraege[c._index];
          if (!e || e.Id !== ordner || c.querySelector('img')) return;
          const img = document.createElement('img');
          img.alt = '';
          img.decoding = 'async';
          img.onerror = function () { if (img.parentNode) img.parentNode.removeChild(img); };
          img.src = url;
          c.insertBefore(img, c.firstChild);
        });
      });
    }
    if (url && seite.raster && seite.wKarten) {
      Object.keys(seite.wKarten).forEach(function (k) {
        const c = seite.wKarten[k];
        if (c._id !== ordner || c.querySelector('img')) return;
        wandBild(c, url.replace('fillWidth=' + QW * 2, 'fillWidth=' + ORDNER_RASTER.kw * 2));
      });
    }
    const e = heldEintrag();
    if (e && e.Id === ordner) fokusGeaendert();
  }

  // ------------------------------------------------------------------ Hintergrund mit Überblendung

  let bgOben = 0, bgSchluessel = null, bgAufraeumen = 0;

  /** leinwand = fertig gemaltes Bild der neuen Filmansicht (seiteBild); die dunklen Verläufe stecken dann schon darin. */
  function hintergrundSetzen(url, farbe, genre, leinwand) {
    const key = url || farbe;
    if (key === bgSchluessel) return;
    bgSchluessel = key;
    const zeigen = function () {
      if (bgSchluessel !== key) return;
      bgGenre = genre || null;     // gezeichnete Szene einer Kategorie? Dann bewegt sich etwas darin
      szeneAnwenden();
      const neu = el.bg[1 - bgOben], alt = el.bg[bgOben];
      sofort(neu);
      neu.classList.remove('an');
      neu.style.zIndex = '2';
      alt.style.zIndex = '1';
      while (neu.firstChild) neu.removeChild(neu.firstChild);
      if (leinwand) neu.appendChild(leinwand);
      el.verlauf.classList.toggle('seite', !!leinwand);
      neu.style.backgroundImage = leinwand ? 'none' : url ? (url.indexOf('&blur=') >= 0 ? 'linear-gradient(rgba(5,6,8,.45),rgba(5,6,8,.45)),' : '')
        + 'url("' + url + '")' : farbVerlauf(farbe);
      sofortEnde(neu);
      neu.classList.add('an');
      bgOben = 1 - bgOben;
      clearTimeout(bgAufraeumen);
      bgAufraeumen = setTimeout(function () {
        sofort(alt);
        alt.classList.remove('an');
        alt.style.backgroundImage = 'none';
        while (alt.firstChild) alt.removeChild(alt.firstChild);
        sofortEnde(alt);
      }, 520);
    };
    if (url) {
      const img = new Image();
      img.onload = zeigen;
      img.onerror = function () {
        if (bgSchluessel === key) {
          bgSchluessel = null;
          hintergrundSetzen(null, '#1D2027');
        }
      };
      img.src = url;
    } else {
      zeigen();
    }
  }

  // ------------------------------------------------------------------ Logos (dunkle werden weiß oder bekommen einen Schein)
  // Fast ganz dunkle, einfarbige Logos (schwarze Schrift) werden weiß. Dunkle Logos mit hellen oder bunten Teilen
  // (z. B. Masters of the Universe) bleiben wie sie sind und bekommen nur einen hellen Schein – früher wurden auch sie
  // ganz weiß und waren dann ein weißer Klecks (Meldung Lukas 03.11.2026). Gleiche Regel wie Logo.java am TCL.

  let logoArt = {};
  try { logoArt = JSON.parse(speicherLesen('lk_logos3') || '{}') || {}; } catch (e) { logoArt = {}; }
  let logoSpeichern = 0;

  function logoKlasse(img, art) {
    img.classList.toggle('weiss', art === 'w');
    img.classList.toggle('schein', art === 's');
  }

  function logoPruefen(img, url) {
    if (logoArt[url] !== undefined) {
      logoKlasse(img, logoArt[url]);
      return;
    }
    try {
      const c = document.createElement('canvas');
      c.width = 64;
      c.height = 32;
      const g = c.getContext('2d', { willReadFrequently: true });
      g.drawImage(img, 0, 0, 64, 32);
      const d = g.getImageData(0, 0, 64, 32).data;
      let summe = 0, quadrat = 0, n = 0, hell = 0, bunt = 0;
      for (let i = 0; i < d.length; i += 4) {
        if (d[i + 3] < 128) continue;
        const l = (d[i] * 299 + d[i + 1] * 587 + d[i + 2] * 114) / 1000;
        const sat = Math.max(d[i], d[i + 1], d[i + 2]) - Math.min(d[i], d[i + 1], d[i + 2]);
        summe += l;
        quadrat += l * l;
        if (l > 160) hell++;
        if (sat > 60 && l > 50) bunt++;
        n++;
      }
      let art = '';
      if (n > 0) {
        const L = summe / n, H = hell / n, B = bunt / n;
        // Logos auf dunklem Schild/Banner nicht weiß färben (wurde ein weißer Fleck, Salazars Rache 22.11.2026)
        const deckung = n / (d.length / 4), streuung = Math.sqrt(Math.max(0, quadrat / n - L * L));
        if (L < 95 && H < 0.10 && B < 0.15 && deckung < 0.55 && streuung < 38) art = 'w';
        else if (L < 115) art = 's';
      }
      logoArt[url] = art;
      clearTimeout(logoSpeichern);
      logoSpeichern = setTimeout(function () {
        const k = Object.keys(logoArt);
        if (k.length > 800) k.slice(0, k.length - 800).forEach(function (x) { delete logoArt[x]; });
        speicherSetzen('lk_logos3', JSON.stringify(logoArt));
      }, 3000);
    } catch (e) {
      logoArt[url] = '';
    }
    logoKlasse(img, logoArt[url]);
  }

  // ------------------------------------------------------------------ Zeichnen

  function zeichnen() {
    const player = P.offen;
    const liste = ansicht === A.LISTE || ansicht === A.DETAIL;
    const suche = ansicht === A.SUCHE;
    const mitte = ansicht === A.LADEN || ansicht === A.ANMELDEN || ansicht === A.FEHLER;

    el.player.classList.toggle('aus', !player);
    el.trailer.classList.toggle('aus', !T.offen);
    el.bgs.classList.toggle('aus', !(liste || suche));
    el.verlauf.classList.toggle('aus', !(liste || suche));
    el.verlauf2.classList.toggle('aus', !(liste || suche));
    szeneAnwenden();
    const wand = liste && seite.raster && ansicht === A.LISTE;
    el.liste.classList.toggle('aus', !liste || wand);
    el.wand.classList.toggle('aus', !wand);
    el.suche.classList.toggle('aus', !suche);
    el.mitte.classList.toggle('aus', !mitte);
    el.foto.classList.toggle('aus', ansicht !== A.FOTO);

    if (wand) wandZeichnen();
    else if (liste) {
      if (seite.raster) el.reihen.style.opacity = '0';   // Detail aus der Wand heraus: dahinter gibt es keine Reihen
      else reihenZeichnen();
      infoPlanen();
      seiteZeichnen();
    }
    if (suche) sucheZeichnen();
    if (mitte) mitteZeichnen();
    if (ansicht === A.FOTO) fotoZeichnen();
    leisteZeichnen();
  }

  // -------------------------------------------------- Reihen

  function abstandVon(r) { return r.form === QUER ? QH + 118 : PH + 116; }

  function versatz(s, i) {
    let v = 0;
    for (let k = 0; k < Math.min(i, s.reihen.length); k++) v += abstandVon(s.reihen[k]);
    return v;
  }

  let vorbauTimer = 0, vorbauJetzt = false;
  function vorbauen() {
    if (ansicht !== A.LISTE || seite.raster || P.offen || T.offen) return;
    if (Date.now() - letzteZeit < 400) {   // es wird noch geblättert
      vorbauTimer = setTimeout(vorbauen, 450);
      return;
    }
    vorbauJetzt = true;
    try { reihenZeichnen(); } finally { vorbauJetzt = false; }
  }

  function reihenZeichnen() {
    const s = seite, cont = el.reihen;
    let neu = false;
    if (cont._seite !== s) {
      cont.innerHTML = '';
      cont._seite = s;
      s.reihen.forEach(function (r) { r.el = null; r.karten = {}; r.gebaut = -1; r.platzhalter = false; });
      neu = true;
    }
    // Reihen entfernen, die es auf der Seite nicht mehr gibt
    Array.prototype.slice.call(cont.children).forEach(function (c) {
      if (s.reihen.indexOf(c._reihe) < 0) {
        cont.removeChild(c);
        if (c._reihe) c._reihe.el = null;
      }
    });
    const detail = ansicht === A.DETAIL;
    if (neu) sofort(cont);
    cont.style.transform = 'translate3d(0,' + (-versatz(s, s.akt) + (detail ? 520 : 0)) + 'px,0)';
    cont.style.opacity = detail || s.leer ? '0' : '1';
    for (let i = 0; i < s.reihen.length; i++) {
      const r = s.reihen[i];
      const nah = !s.leer && i >= s.akt - 1 && i <= s.akt + 2;
      if (!nah) {
        if (r.el) r.el.style.display = 'none';
        continue;
      }
      if (i > s.akt + 1 && !vorbauJetzt && (!r.el || r.gebaut !== r.version || r.platzhalter)) {
        // Die übernächste Reihe sieht man noch nicht: Ihre bis zu 13 Poster erst holen und entpacken, wenn die Bewegung
        // fertig ist – sonst ruckelt genau das Runterblättern (24.12.2026)
        if (r.el) r.el.style.display = 'none';
        clearTimeout(vorbauTimer);
        vorbauTimer = setTimeout(vorbauen, 450);
        continue;
      }
      if (!r.el) reiheBauen(r);
      r.el.style.display = '';
      r.el.style.top = (REIHE_Y + versatz(s, i)) + 'px';
      r.el.style.opacity = i < s.akt ? '0' : i > s.akt ? '0.6' : '1';
      r.titelEl.style.opacity = i === s.akt ? '0.9' : '0.67';
      // Reihen darunter: nur die Überschrift, keine angeschnittenen Kacheln am unteren Rand (Wunsch Lukas 02.11.2026)
      const obenAmSchirm = REIHE_Y + versatz(s, i) - versatz(s, s.akt);
      const sicht = (1080 - obenAmSchirm) / (r.form === QUER ? QH : PH);
      r.streifen.style.opacity = i > s.akt ? String(Math.max(0, Math.min(1, (sicht - 0.55) / 0.35))) : '1';
      r.titelEl.textContent = r.live || r.merkN ? '' : r.titel;
      kartenZeichnen(r, i === s.akt);
    }
    if (neu) sofortEnde(cont);
  }

  function reiheBauen(r) {
    const d = div('reihe');
    d._reihe = r;
    const t = div('reihe-titel');
    const st = div('streifen');
    d.appendChild(t);
    d.appendChild(st);
    r.el = d;
    r.titelEl = t;
    r.streifen = st;
    r.karten = {};
    r.gebaut = -1;
    r.platzhalter = false;
    el.reihen.appendChild(d);
  }

  /** x-Position einer Karte; in Weiterschauen stehen vorne die breiteren Live-Kacheln mit Abstand. */
  function kartenX(r, k) {
    const n = r.live || 0, sw = (r.form === QUER ? QW : PW) + ABSTAND, m = r.merkN || 0, m0 = r.eintraege.length - m;
    let x = !n ? k * sw : (k < n ? k * (LIVE_W + ABSTAND) : n * (LIVE_W + ABSTAND) + LIVE_LUECKE + (k - n) * sw);
    // vor der Merkliste dieselbe Lücke wie hinter den Live-Kacheln (wenn davor etwas steht)
    if (m && m0 > 0 && k >= m0) x += LIVE_LUECKE;
    return x;
  }

  function kartenZeichnen(r, aktiv) {
    const quer = r.form === QUER, schritt = (quer ? QW : PW) + ABSTAND;
    if (r.gebaut !== r.version) {
      r.streifen.innerHTML = '';
      r.karten = {};
      r.platzhalter = false;
      r.gebaut = r.version;
      if (r.live || r.merkN) {
        // Überschriften wandern mit: „Läuft gerade“ über den Live-Kacheln, „Weiterschauen“ über den angefangenen
        // Filmen, „Merkliste“ über den gemerkten (seit 21.11.2026 in derselben Reihe)
        const m0 = r.eintraege.length - (r.merkN || 0);
        if (r.live) {
          const t1 = div('live-titel');
          t1.innerHTML = '<i></i>Läuft gerade';
          t1.style.left = '0px';
          r.streifen.appendChild(t1);
        }
        if (m0 > (r.live || 0)) {
          const t2 = div('live-titel', 'Weiterschauen');
          t2.style.left = kartenX(r, r.live || 0) + 'px';
          r.streifen.appendChild(t2);
        }
        if (r.merkN) {
          const t3 = div('live-titel', 'Merkliste');
          t3.style.left = kartenX(r, m0) + 'px';
          r.streifen.appendChild(t3);
        }
      }
    }
    r.streifen.style.transform = 'translate3d(' + (-kartenX(r, r.fokus)) + 'px,0,0)';
    if (!r.geladen && !r.eintraege.length) {
      if (!r.platzhalter) {
        for (let k = 0; k < 8; k++) {
          const c = div('karte platz' + (quer ? ' quer' : ''));
          c.style.left = (k * schritt) + 'px';
          r.streifen.appendChild(c);
        }
        r.platzhalter = true;
      }
      return;
    }
    if (r.platzhalter) {
      r.streifen.innerHTML = '';
      r.karten = {};
      r.platzhalter = false;
    }
    const von = Math.max(0, r.fokus - 3);
    const bis = Math.min(r.eintraege.length - 1, r.fokus + Math.ceil(1810 / schritt) + 3);
    Object.keys(r.karten).forEach(function (k) {
      const n = +k;
      if (n < von || n > bis) {
        r.streifen.removeChild(r.karten[k]);
        delete r.karten[k];
      }
    });
    for (let k = von; k <= bis; k++) {
      let c = r.karten[k];
      if (!c) {
        c = k < (r.live || 0) ? liveKarteBauen(r.eintraege[k]) : karteBauen(r.eintraege[k], r.form);
        c.style.left = kartenX(r, k) + 'px';
        c._reihe = r;
        c._index = k;
        r.streifen.appendChild(c);
        r.karten[k] = c;
      }
      c.classList.toggle('fokus', aktiv && k === r.fokus);
      c.classList.toggle('vorher', k < r.fokus);
    }
  }

  function karteBauen(e, form) {
    const t = typ(e), ordner = istOrdner(e);
    const c = div('karte' + (form === QUER ? ' quer' : '') + (ordner ? ' ordner' : ''));
    if (!e) return c;
    if (t === 'Gesehen') {
      c.classList.add('k-gesehen');
      c.innerHTML = '<svg viewBox="0 0 120 80" fill="none"><path d="M14 40Q60 -4 106 40Q60 84 14 40Z" stroke="#fff" stroke-width="5" '
        + 'stroke-linejoin="round"/><circle cx="60" cy="40" r="13" fill="#fff"/><circle cx="98" cy="64" r="16" fill="' + GELB + '"/>'
        + '<path d="M90 64l6 6 10-12" stroke="#1A1C22" stroke-width="4.2" stroke-linecap="round" stroke-linejoin="round"/></svg>'
        + '<div class="kg-name">Gesehen</div><div class="kg-zahl"></div>';
      const n = e.ChildCount || 0;
      c.querySelector('.kg-zahl').textContent = n === 1 ? '1 Film' : n + ' Filme';
      return c;
    }
    if (t === 'Sammlungen') {
      c.classList.add('k-sammlungen');
      c.innerHTML = '<svg viewBox="0 0 120 80" fill="none"><rect x="12" y="14" width="34" height="50" rx="5" fill="#fff" fill-opacity=".25"/>'
        + '<rect x="74" y="14" width="34" height="50" rx="5" fill="#fff" fill-opacity=".25"/>'
        + '<rect x="43" y="6" width="34" height="50" rx="5" fill="' + GELB + '"/></svg>'
        + '<div class="kg-name">Sammlungen</div><div class="kg-zahl"></div>';
      const n = e.ChildCount || 0;
      c.querySelector('.kg-zahl').textContent = n === 1 ? '1 Filmreihe' : n + ' Filmreihen';
      return c;
    }
    if (form !== QUER && istFilmreihe(e)) return reiheKarteBauen(c, e);
    if (!ordner && t !== 'Photo' && t !== 'Video') c.appendChild(div('k-name', istFilmreihe(e) ? reihenName(e) : e.Name || ''));
    const url = kartenUrl(e, form);
    if (url) {
      const img = document.createElement('img');
      img.alt = '';
      img.decoding = 'async';
      img.onerror = function () { if (img.parentNode) img.parentNode.removeChild(img); };
      if (form !== QUER && (t === 'Movie' || t === 'Series')) {
        // Film ohne echtes Poster (nur ein Standbild im Querformat, z. B. „AUFTRAG“): ganzes Bild oben, Name darunter
        img.onload = function () { if (img.naturalWidth > img.naturalHeight * 1.05) c.classList.add('k-querbild'); };
      }
      img.src = url;
      c.appendChild(img);
    }
    let unten = null;
    if (ordner) unten = e.Name || '';
    else if (t === 'Episode') unten = (e.IndexNumber > 0 ? e.IndexNumber + '. ' : '') + (e.Name || '');
    else if (istFilmreihe(e)) unten = reihenName(e);   // Filmreihe: Name im Bild, damit man sie von einem Film unterscheidet
    if (unten != null) {
      const u = div('k-unten');
      const sp = document.createElement('span');
      sp.textContent = unten;
      u.appendChild(sp);
      c.appendChild(u);
    }
    if (t === 'Video') c.appendChild(div('k-video'));
    // Fortschritt nur bei Filmen/Folgen, nicht bei Kategorien, Serien oder Ordnern (Wunsch Lukas 02.11.2026)
    const f = e.IsFolder ? 0 : fortschritt(e);
    if (f > 0.01 && f < 0.97 && !gesehen(e)) {
      const b = div('k-balken');
      b.innerHTML = '<i></i>';
      b.firstChild.style.width = (f * 100) + '%';
      c.appendChild(b);
    }
    // Schon gesehen: grüner Rahmen ums ganze Poster statt des kleinen Hakens oben rechts (Wunsch Lukas 16.11.2026) –
    // sieht man auf einen Blick, auch ohne Fokus. Nicht auf der Seite „Gesehen“ (dort ist ohnehin alles gesehen).
    if ((t === 'Movie' ? istGesehen(e) : gesehen(e)) && !ordner && t !== 'BoxSet' && seite.titel !== 'Gesehen') {
      c.classList.add('gesehen');
      c.appendChild(div('k-gruen'));
    }
    return c;
  }

  /**
   * Filmreihe als eigene Kachel (Wunsch Lukas 21.11.2026): Poster des ersten Films, oben zwei Kanten von Karten dahinter
   * (ein Stapel = Sammlung), unten das Bild weichgezeichnet als Streifen (blur von Jellyfin, Farbe passt von allein),
   * darauf „SAMMLUNG · 6 FILME“ und der Name groß und ganz (mehrzeilig, je nach Länge kleiner, nie abgeschnitten).
   */
  function reiheKarteBauen(c, e) {
    // Sammlung (Wunsch Lukas 21.11.2026 abends): echtes Szenenbild, Stapel oben, gläsernes Schildchen, Name unten
    c.classList.add('k-reihe');
    const ri = reiheInfo(e), name = reihenName(e), n = (ri && ri.n) || e.ChildCount || 0;
    c.appendChild(div('k-stapel k-s2'));
    c.appendChild(div('k-stapel k-s1'));
    const h = div('k-rbild');
    const url = kartenUrl(e, POSTER);
    if (url) {
      const img = document.createElement('img');
      img.alt = '';
      img.decoding = 'async';
      img.onerror = function () { if (img.parentNode) img.parentNode.removeChild(img); };
      if (ri && ri.szene) img.style.objectPosition = Math.round((ri.fokus != null ? ri.fokus : 0.5) * 100) + '% 50%';
      img.src = url;
      h.appendChild(img);
    }
    h.appendChild(div('k-schild', 'Sammlung' + (n > 0 ? ' · ' + n + (n === 1 ? ' Film' : ' Filme') : '')));
    const t = div('k-rtext');
    const lang = Math.max.apply(null, name.split(/\s+/).map(function (w) { return w.length; }));
    t.appendChild(div('k-rname ' + (name.length <= 11 && lang <= 10 ? 'g1' : name.length <= 20 && lang <= 12 ? 'g2' : lang <= 14 ? 'g3' : 'g4'), name));
    h.appendChild(t);
    c.appendChild(h);
    return c;
  }

  // -------------------------------------------------- Infos oben links

  let infoSchluessel = '';

  // Beim schnellen Durchscrollen (Taste gehalten oder schnell hintereinander) erst die Reihe bewegen –
  // Titel, Logo und Text oben links erst, wenn man kurz anhält. Spart dem Fernseher viel Arbeit.
  let infoTimer = 0;

  function infoPlanen() {
    clearTimeout(infoTimer);
    const schnell = ansicht === A.LISTE && wiederholung > 0 && Date.now() - letzteZeit < 200;
    if (schnell) infoTimer = setTimeout(infoZeichnen, 140);
    else infoZeichnen();
  }

  function infoZeichnen() {
    clearTimeout(infoTimer);
    const e = heldEintrag();
    const detail = ansicht === A.DETAIL;
    el.info.classList.toggle('detail', detail);
    el.info.classList.toggle('empf', bereich === 'empfohlen');
    let key;
    if (seite.leer) key = 'leer|' + seite.leer + '|' + seite.titel;
    else if (!e) key = '';
    else {
      const u = e.UserData || {};
      key = e.Id + '|' + bereich + '|' + (u.PlaybackPositionTicks || 0) + '|' + (u.Played ? 1 : 0) + '|' + (seite.kopf ? seite.kopf.Id : '')
        + '|' + (titelbilder[e.Id] || '');
    }
    if (key !== infoSchluessel) {
      infoSchluessel = key;
      el.info.innerHTML = '';
      const box = div('neu');
      box.style.display = 'contents';
      if (seite.leer) leerInfo(box);
      else if (e) {
        const t = typ(e);
        if (t === 'BoxSet' || t === 'Gesehen' || t === 'Sammlungen') kategorieInfo(box, e);
        else if (istOrdner(e)) ordnerInfo(box, e);
        else if (t === 'Photo' || t === 'Video') fotoInfo(box, e);
        else filmInfo(box, e);
      }
      // "display: contents" mögen ältere Fernseher nicht immer – darum die Kinder direkt einhängen
      while (box.firstChild) {
        const k = box.firstChild;
        // Einblenden nur für Text und Bild – die Knöpfe sind außerhalb der Detailansicht unsichtbar und sollen es bleiben
        if (k.classList && !k.classList.contains('i-knoepfe') && !k.classList.contains('i-platz')) k.classList.add('neu');
        el.info.appendChild(k);
      }
    }
    knoepfeAktualisieren();
  }

  function filmInfo(box, e) {
    const folge = typ(e) === 'Episode';
    if (folge) {
      const st = e.ParentIndexNumber || 0, fo = e.IndexNumber || 0;
      box.appendChild(div('i-kopf', (e.SeriesName || '') + (st > 0 ? '  ·  Staffel ' + st : '') + (fo > 0 ? '  ·  Folge ' + fo : '')));
    }
    const lurl = folge ? null : logoUrlFuer(e);
    const titelBox = function () {
      const d = div('i-titel' + (folge ? ' folge' : ''));
      const sp = document.createElement('span');
      sp.textContent = e.Name || '';
      d.appendChild(sp);
      return d;
    };
    if (lurl) {
      const d = div('i-logo');
      const img = document.createElement('img');
      img.crossOrigin = 'anonymous';
      img.alt = '';
      img.style.opacity = '0';
      img.style.transition = 'opacity .15s';
      img.onload = function zeigen() {
        if (!img.isConnected) return;                       // schon weitergeblättert
        if (logoArt[lurl] === undefined && Date.now() - letzteZeit < 260) {
          setTimeout(zeigen, 90);                           // unbekanntes Logo: erst prüfen, wenn man stehen bleibt (24.12.2026)
          return;
        }
        logoPruefen(img, lurl);
        img.style.opacity = '1';
      };
      img.onerror = function () {
        if (d.parentNode) d.parentNode.replaceChild(titelBox(), d);
      };
      img.src = lurl;
      d.appendChild(img);
      box.appendChild(d);
    } else {
      box.appendChild(titelBox());
    }

    const meta = div('i-meta');
    const teile = [];
    if (typ(e) === 'Series') {
      const ende = e.EndDate || '';
      if (e.ProductionYear > 0) teile.push(e.ProductionYear + (ende.length >= 4 ? '–' + ende.substring(0, 4) : ''));
      const n = e.ChildCount || 0;
      if (n > 0) teile.push(n === 1 ? '1 Staffel' : n + ' Staffeln');
    } else {
      if (e.ProductionYear > 0 && !folge) teile.push(String(e.ProductionYear));
      const d = dauer(e.RunTimeTicks);
      if (d) teile.push(d);
    }
    teile.forEach(function (t, i) {
      const sp = document.createElement('span');
      sp.className = 'teil';
      sp.textContent = (i > 0 ? '·  ' : '') + t;
      meta.appendChild(sp);
    });
    const f = fsk(e.OfficialRating);
    if (f) {
      const sp = document.createElement('span');
      sp.className = 'fsk';
      sp.textContent = f;
      meta.appendChild(sp);
    }
    const tags = (e.Tags || []).map(function (t) { return String(t).toUpperCase(); });
    const qual = qualitaetVon(e);
    if (qual) {
      // Qualität als kleine Kachel: rot „DVD“ (Tag „DVD“, nach „ [DVD]“ im Dateinamen), blau „Blu-ray“
      // (Tag „Blu-ray“: ab Full HD, keine Kino-Mitschnitte – seit 21.11.2026), beide von kino_pflege.py qualitaet
      const dvd = qual === 'DVD';
      const sp = document.createElement('span');
      sp.className = dvd ? 'dvd' : 'dvd bluray';
      // selbst gerippt (Tag „Ripping-Station“, seit 22.11.2026): „Blu-ray · Ripping-Station“ bzw. „DVD · Ripping-Station“
      sp.textContent = (dvd ? 'DVD' : 'Blu-ray') + (tags.indexOf('RIPPING-STATION') >= 0 ? ' · Ripping-Station' : '');
      meta.appendChild(sp);
    }
    const au = typ(e) === 'Movie' || typ(e) === 'Episode' ? aufloesung(e) : null;
    if (au) {
      const sp = document.createElement('span');
      sp.className = 'hd';
      sp.textContent = au;
      meta.appendChild(sp);
    }
    if (note(e) > 0) {
      const sp = document.createElement('span');
      sp.className = 'stern';
      sp.textContent = '★ ' + note(e).toFixed(1).replace('.', ',');
      meta.appendChild(sp);
    }
    if (e.Genres && e.Genres.length) {
      const sp = document.createElement('span');
      sp.textContent = '·  ' + e.Genres.slice(0, 2).join(', ');
      meta.appendChild(sp);
    }
    box.appendChild(meta);

    const fam = familienZeile(e, bereich === 'empfohlen');
    if (fam) box.appendChild(fam);

    const pos = position(e), ges = e.RunTimeTicks || 0;
    if (pos > 0 && ges > pos && !gesehen(e)) {
      const r = div('i-rest');
      r.innerHTML = '<div class="bar"><i></i></div><span></span>';
      r.querySelector('i').style.width = (fortschritt(e) * 100) + '%';
      r.querySelector('span').textContent = 'noch ' + dauer(ges - pos);
      box.appendChild(r);
    }

    if (e.Overview) box.appendChild(div('i-inhalt', e.Overview));

    if (abspielbar(e)) {
      box.appendChild(div('i-platz'));
      box.appendChild(div('i-knoepfe'));
    }
  }

  const KNOPF_SYMBOL = {
    abspielen: '<svg viewBox="0 0 30 30"><path d="M8 4l18 11-18 11z" fill="currentColor"/></svg>',
    vorne: '<svg viewBox="0 0 30 30" fill="none" stroke="currentColor" stroke-width="3.5" stroke-linecap="round">'
      + '<path d="M21.5 6.3A13 13 0 1 1 9 4.5"/><path d="M19 1.5l3.5 5-6 1.5" fill="currentColor" stroke-width="1"/></svg>',
    trailer: '<svg viewBox="0 0 30 30" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linejoin="round">'
      + '<rect x="3" y="6" width="24" height="18" rx="4"/><path d="M12.5 11l6 4-6 4z" fill="currentColor"/></svg>',
    merken: '<svg viewBox="0 0 30 30" fill="none" stroke="currentColor" stroke-width="3.4" stroke-linecap="round">'
      + '<path d="M15 5v20M5 15h20"/></svg>',
    gemerkt: '<svg viewBox="0 0 30 30" fill="none" stroke="currentColor" stroke-width="3.4" stroke-linecap="round" '
      + 'stroke-linejoin="round"><path d="M5 15.5l6.5 6.5L25 8.5"/></svg>',
    bewerten: '<svg viewBox="0 0 30 30"><path d="M15 3.5l3.4 7 7.6 1-5.5 5.3 1.4 7.6L15 20.8l-6.9 3.6 1.4-7.6L4 11.5l7.6-1z" '
      + 'fill="none" stroke="currentColor" stroke-width="2.6" stroke-linejoin="round"/></svg>',
    bewertet: '<svg viewBox="0 0 30 30"><path d="M15 3.5l3.4 7 7.6 1-5.5 5.3 1.4 7.6L15 20.8l-6.9 3.6 1.4-7.6L4 11.5l7.6-1z" '
      + 'fill="currentColor" stroke="currentColor" stroke-width="1.5" stroke-linejoin="round"/></svg>',
    ungesehen: '<svg viewBox="0 0 30 30" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linejoin="round">'
      + '<path d="M2 15s4.8-8.5 13-8.5S28 15 28 15s-4.8 8.5-13 8.5S2 15 2 15z"/><circle cx="15" cy="15" r="4.2"/></svg>',
    gesehen: '<svg viewBox="0 0 30 30" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round">'
      + '<path d="M2 15s4.8-8.5 13-8.5S28 15 28 15s-4.8 8.5-13 8.5S2 15 2 15z"/><path d="M10.2 15.3l3.2 3.2 6.4-6.6" stroke-width="3"/></svg>',
    melden: '<svg viewBox="0 0 30 30" fill="none" stroke="currentColor" stroke-width="2.8" stroke-linecap="round" '
      + 'stroke-linejoin="round"><path d="M6 2.5v26"/><path d="M6 3.5h18l-5 6 5 6H6z"/></svg>',
    gemeldet: '<svg viewBox="0 0 30 30" fill="currentColor" stroke="currentColor" stroke-width="2.8" stroke-linecap="round" '
      + 'stroke-linejoin="round"><path d="M6 2.5v26" fill="none"/><path d="M6 3.5h18l-5 6 5 6H6z"/></svg>'
  };

  function knoepfeFuer(e) {
    const l = [];
    if (!e) return l;
    if (abspielbar(e)) {
      const pos = position(e);
      if (pos > 0) {
        l.push({ art: 'weiter', text: 'Fortsetzen  ·  ' + zeit(pos / 10000000), symbol: 'abspielen' });
        l.push({ art: 'vorne', text: 'Von vorne', symbol: 'vorne' });
      } else {
        l.push({ art: 'abspielen', text: 'Abspielen', symbol: 'abspielen' });
      }
    }
    if (detailTrailer && detailTrailer.id === e.Id && detailTrailer.yt) l.push({ art: 'trailer', text: 'Trailer', symbol: 'trailer' });
    if (typ(e) === 'Movie') {
      // runde Knöpfe nur mit Symbol (Wunsch Lukas 05.11.2026); ausgewählt steht darunter, was er tut
      const drin = merk.hat(e.Id);
      l.push({ art: 'merken', text: '', symbol: drin ? 'gemerkt' : 'merken', an: drin,
        tipp: drin ? 'Auf der Merkliste  ·  drücken = entfernen' : 'Auf die Merkliste' });
      const noten = eigeneNotenListe(e);
      l.push({ art: 'bewerten', text: '', symbol: noten.length ? 'bewertet' : 'bewerten', an: noten.length > 0,
        tipp: noten.length ? 'Bewertet  ·  ' + noten.join(' / ') + '  ·  drücken = ändern' : 'Bewerten' });
      const gs = istGesehen(e);
      l.push({ art: 'gesehen', text: '', symbol: gs ? 'gesehen' : 'ungesehen', an: gs,
        tipp: gs ? 'Gesehen  ·  drücken = doch nicht gesehen' : 'Schon gesehen? Als gesehen markieren' });
      const qa = qualitaetAn(e);
      l.push({ art: 'qualitaet', text: '', symbol: qa ? 'gemeldet' : 'melden', an: qa,
        tipp: qa ? (PERSON.ha === 'Lukas' ? 'Gemeldet von ' + (qual.wer[e.Id] || []).join(', ') + '  ·  drücken = erledigt'
          : 'Gemeldet  ·  nochmal drücken nimmt es zurück') : 'Schlechte Qualität melden' });
    }
    return l;
  }

  function knoepfeAktualisieren() {
    const detail = ansicht === A.DETAIL;
    const k = (detail && detailNeu ? el.fs : el.info).querySelector('.i-knoepfe');
    detailKnoepfe = detail ? knoepfeFuer(detailEintrag) : [];
    if (!k) return;
    if (!detail) return; // außerhalb der Detailansicht unsichtbar, Inhalt bleibt
    const sig = detailKnoepfe.map(function (x) { return x.art + ':' + x.text + ':' + (x.tipp || ''); }).join('|');
    if (k._sig !== sig) {
      k._sig = sig;
      k.innerHTML = '';
      detailKnoepfe.forEach(function (x, i) {
        const b = div('knopf');
        b._knopf = i;
        b.innerHTML = KNOPF_SYMBOL[x.symbol] + '<span></span>';
        b.querySelector('span').textContent = x.text;
        if (!x.text) b.classList.add('nur-symbol');
        if (x.an) b.classList.add('an');
        if (x.tipp) {
          const t = document.createElement('em');
          t.className = 'tipp';
          t.textContent = x.tipp;
          b.appendChild(t);
        }
        k.appendChild(b);
      });
    }
    detailKnopf = Math.max(0, Math.min(detailKnopf, detailKnoepfe.length - 1));
    for (let i = 0; i < k.children.length; i++) k.children[i].classList.toggle('fokus', i === detailKnopf && !(detailNeu && detailUnten));
  }

  // ------------------------------------------------------------------ Neue Filmansicht (Pilot bei Horror, 23.12.2026)
  // Das Szenenbild steht nicht mehr hinter der Schrift, sondern hat rechts seinen eigenen Platz und läuft links und unten weich
  // aus. Es wird je Film so geschoben, dass das Wichtige (Gesicht, Monster – Bereich aus katalog.json) neben dem Text frei steht.
  // Der ganze Bildschirm nimmt dahinter die Farben des Films an. Einmal auf eine Leinwand gemalt, danach kostet es nichts mehr.
  // Gleich gebaut wie Filmseite.java und filmSeite() am TCL.

  const seiten = {};
  let seitenFolge = [];

  function seiteBild(e, fertig) {
    if (seiten[e.Id]) {
      fertig(seiten[e.Id]);
      return;
    }
    // eigene Adresse: dasselbe Bild liegt sonst ohne CORS-Freigabe im Zwischenspeicher
    seiteBildHolen(hintergrundUrl(e) + '&seite=1').then(async function (img) {
      const b = await seiteMalen(img, KAT.stand && KAT.stand.bereich[e.Id]);
      if (img.close) img.close();
      seiten[e.Id] = b;
      seitenFolge = seitenFolge.filter(function (i) { return i !== e.Id; }).concat(e.Id);
      while (seitenFolge.length > (LEICHT ? 2 : 3)) delete seiten[seitenFolge.shift()];
      return b;
    }).catch(function () { return null; }).then(fertig);
  }

  /** Bild fertig entpackt holen. createImageBitmap entpackt nebenher, mit einem <img> stünde dafür die Oberfläche still (24.12.2026). */
  function seiteBildHolen(url) {
    const alsBild = function () {
      return new Promise(function (ok, nein) {
        const img = new Image();
        img.crossOrigin = 'anonymous';
        img.onload = function () { ok(img); };
        img.onerror = nein;
        img.src = url;
      });
    };
    if (!window.createImageBitmap) return alsBild();
    return fetch(url).then(function (r) {
      if (!r.ok) throw new Error('Bild ' + r.status);
      return r.blob();
    }).then(function (b) { return createImageBitmap(b); }).catch(alsBild);
  }

  function leinwand(b, h) {
    const c = document.createElement('canvas');
    c.width = b;
    c.height = h;
    return c;
  }

  /** Wo das Bild liegt: {x, w, h, aus}. bereich = [links, rechts, Mitte] des Motivs als Anteil der Bildbreite. */
  function seiteLage(bereich) {
    let l = 0.3, r = 0.8, m = 0.55;
    if (bereich && bereich[1] > bereich[0]) {
      l = bereich[0];
      r = bereich[1];
      m = bereich[2];
    }
    const w = Math.min(1520, Math.max(1160, 1085 / Math.max(0.05, r - l)));
    return { x: Math.min(930, Math.max(1345 - m * w, 830 - l * w, 1920 - w)), w: w, h: w * 9 / 16, aus: Math.min(470, Math.max(230, l * w * 1.35)) };
  }

  // In Schritten mit einem Bild Pause dazwischen, sonst stand der LG beim Öffnen 0,3 bis 1 s (24.12.2026). Die kleinen Leinwände
  // liegen im normalen Speicher (willReadFrequently), damit das Weichzeichnen sie nicht erst aus der Grafikkarte zurückholen muss.
  async function seiteMalen(img, bereich) {
    const pause = function () { return new Promise(beimNaechstenBild); }, lesbar = { willReadFrequently: true };
    const g = seiteLage(bereich), ziel = leinwand(1920, 1080), c = ziel.getContext('2d');
    c.fillStyle = '#050608';
    c.fillRect(0, 0, 1920, 1080);
    c.imageSmoothingQuality = 'high';
    // 1. Farben des Films über den ganzen Bildschirm: winzig klein, mehrfach verwischt, wieder groß
    const mitte = leinwand(160, 90), mc = mitte.getContext('2d', lesbar), klein = leinwand(64, 36), kc = klein.getContext('2d', lesbar);
    kc.drawImage(img, 0, 0, 64, 36);
    seiteWeich(kc, 64, 36, 3, 3, 1, 1);
    mc.drawImage(klein, 0, 0, 160, 90);
    await pause();
    seiteWeich(mc, 160, 90, 3, 2, 1.3, 0.56);
    c.drawImage(mitte, -160, -90, 2240, 1260);
    const farbe = seiteAkzent(img);
    await pause();
    c.fillStyle = 'rgba(5,6,8,.36)';
    c.fillRect(0, 0, 1920, 1080);
    // 2. das Szenenbild rechts, links und unten weich auslaufend
    const b = leinwand(1920 - Math.floor(g.x), Math.ceil(g.h)), d = b.getContext('2d'), dx = g.x - Math.floor(g.x);
    const iw = img.naturalWidth || img.width, ih = img.naturalHeight || img.height, sk = Math.max(g.w / iw, g.h / ih);
    d.imageSmoothingQuality = 'high';
    d.save();
    d.beginPath();
    d.rect(dx, 0, g.w, g.h);
    d.clip();
    d.drawImage(img, dx + (g.w - iw * sk) / 2, (g.h - ih * sk) / 2, iw * sk, ih * sk);
    d.restore();
    const verlauf = function (x0, y0, x1, y1, l) {
      const v = d.createLinearGradient(x0, y0, x1, y1);
      l.forEach(function (q) { v.addColorStop(q[0], 'rgba(0,0,0,' + q[1] + ')'); });
      d.fillStyle = v;
      d.fillRect(0, 0, b.width, b.height);
    };
    d.globalCompositeOperation = 'destination-in';
    verlauf(dx, 0, dx + g.aus, 0, [[0, 0], [0.25, 0.16], [0.6, 0.6], [1, 1]]);
    verlauf(0, g.h - 250, 0, g.h, [[0, 1], [0.4, 0.72], [0.76, 0.22], [1, 0]]);
    c.drawImage(b, Math.floor(g.x), 0);
    await pause();
    // 3. links und unten etwas dunkler, damit Text und „Passt dazu“ gut lesbar sind
    let v = c.createLinearGradient(0, 0, 1000, 0);
    v.addColorStop(0, 'rgba(5,6,8,.52)');
    v.addColorStop(0.6, 'rgba(5,6,8,.4)');
    v.addColorStop(1, 'rgba(5,6,8,0)');
    c.fillStyle = v;
    c.fillRect(0, 0, 1000, 1080);
    v = c.createLinearGradient(0, 1080, 0, 660);
    v.addColorStop(0, 'rgba(5,6,8,.74)');
    v.addColorStop(0.55, 'rgba(5,6,8,.42)');
    v.addColorStop(1, 'rgba(5,6,8,0)');
    c.fillStyle = v;
    c.fillRect(0, 660, 1920, 420);
    // 4. ein Hauch Korn gegen Streifen in den dunklen Verläufen
    const korn = leinwand(128, 128), kk = korn.getContext('2d'), kd = kk.createImageData(128, 128);
    for (let i = 0; i < kd.data.length; i += 4) {
      const hell = Math.random() < 0.5;
      kd.data[i] = kd.data[i + 1] = kd.data[i + 2] = hell ? 255 : 0;
      kd.data[i + 3] = hell ? 5 : 7;
    }
    kk.putImageData(kd, 0, 0);
    c.fillStyle = c.createPattern(korn, 'repeat');
    c.fillRect(0, 0, 1920, 1080);
    ziel.className = 'seite-bild';
    return { leinwand: ziel, farbe: farbe };
  }

  /** Weichzeichnen (Mittelwert über r Pixel, mehrere Durchgänge) und dabei Sättigung und Helligkeit ändern. */
  function seiteWeich(k, w, h, r, mal, satt, hell) {
    const bild = k.getImageData(0, 0, w, h), n = 2 * r + 1;
    let a = new Float32Array(w * h * 3), z = new Float32Array(w * h * 3);
    for (let i = 0, j = 0; i < bild.data.length; i += 4) {
      a[j++] = bild.data[i];
      a[j++] = bild.data[i + 1];
      a[j++] = bild.data[i + 2];
    }
    const zeilen = function (b, h2) {          // zeilenweise mitteln und dabei drehen: zweimal angewandt stimmt es wieder
      for (let f = 0; f < 3; f++) {
        for (let y = 0; y < h2; y++) {
          let s = 0;
          for (let i = -r; i <= r; i++) s += a[(y * b + Math.max(0, Math.min(b - 1, i))) * 3 + f];
          for (let x = 0; x < b; x++) {
            z[(x * h2 + y) * 3 + f] = s / n;
            s += a[(y * b + Math.min(b - 1, x + r + 1)) * 3 + f] - a[(y * b + Math.max(0, x - r)) * 3 + f];
          }
        }
      }
      const t = a;
      a = z;
      z = t;
    };
    for (let i = 0; i < mal; i++) {
      zeilen(w, h);
      zeilen(h, w);
    }
    for (let i = 0, j = 0; i < bild.data.length; i += 4, j += 3) {
      const g = 0.213 * a[j] + 0.715 * a[j + 1] + 0.072 * a[j + 2];
      for (let f = 0; f < 3; f++) bild.data[i + f] = Math.max(0, Math.min(255, (g + (a[j + f] - g) * satt) * hell));
      bild.data[i + 3] = 255;
    }
    k.putImageData(bild, 0, 0);
  }

  /** Heller Farbton passend zum Film (für den Spruch): die häufigste kräftige Farbe des Bildes. */
  function seiteAkzent(img) {
    const k = leinwand(96, 54), c = k.getContext('2d', { willReadFrequently: true }), topf = new Float32Array(36);
    c.drawImage(img, 0, 0, 96, 54);
    const d = c.getImageData(0, 0, 96, 54).data;
    let summe = 0;
    for (let i = 0; i < d.length; i += 4) {
      const r = d[i] / 255, g = d[i + 1] / 255, b = d[i + 2] / 255, mx = Math.max(r, g, b), mn = Math.min(r, g, b), l = (mx + mn) / 2, u = mx - mn;
      const s = u === 0 ? 0 : u / (1 - Math.abs(2 * l - 1) + 1e-4);
      if (mx <= 0.18 || s <= 0.25) continue;
      let t = mx === r ? (g - b) / u : mx === g ? 2 + (b - r) / u : 4 + (r - g) / u;
      if (t < 0) t += 6;
      topf[Math.floor(t * 6) % 36] += s * mx;
      summe += s * mx;
    }
    if (summe < 18) return '#E9E4DC';
    let best = 0, wert = -1;
    for (let i = 0; i < 36; i++) {
      const v = topf[i] + (topf[(i + 35) % 36] + topf[(i + 1) % 36]) / 2;
      if (v > wert) {
        wert = v;
        best = i;
      }
    }
    return 'hsl(' + (best * 10 + 5) + ',86%,74%)';
  }

  let textMass = null;
  function textBreite(t, schrift) {
    if (!textMass) textMass = leinwand(8, 8).getContext('2d');
    textMass.font = schrift;
    return textMass.measureText(t).width;
  }

  function leuteVon(e, art, hoechstens) {
    return ((e && e.People) || []).filter(function (p) { return p && p.Type === art && p.Name; }).slice(0, hoechstens).map(function (p) { return p.Name; }).join(', ');
  }

  /** Text links, immer in denselben Zeilen: Logo, Angaben, Spruch, Handlung, Leute, Knöpfe, darunter „Passt dazu“. */
  function seiteZeichnen() {
    const an = ansicht === A.DETAIL && detailNeu && !!detailEintrag, f = el.fs;
    el.info.classList.toggle('weg', an);
    if (f.classList.contains('aus') === an) f.classList.toggle('aus', !an);
    if (!an) {
      f._zu = '';
      return;
    }
    const e = detailEintrag, voll = detailVoll || e, bild = seiten[e.Id], zu = e.Id + '|' + (detailVoll ? 1 : 0) + '|' + position(e) + '|' + (bild ? 1 : 0)
      + '|' + JSON.stringify(familieFuer(e) || 0);
    if (f._zu !== zu) {
      const wechsel = String(f._zu || '').split('|')[0] !== e.Id;
      f._zu = zu;
      if (wechsel) {
        f.innerHTML = '<div class="fs-links"><div class="fs-kopf"></div><div class="fs-text"></div><div class="i-knoepfe"></div></div><div class="fs-dazu"></div>';
        f.classList.remove('kommt');
        void f.offsetWidth;
        f.classList.add('kommt');
        seiteKopf(f.querySelector('.fs-kopf'), e);
        const dz = f.querySelector('.fs-dazu');
        if (detailDazu.length) dz.appendChild(div('fs-titel2', 'Passt dazu'));
        detailDazu.forEach(function (o, i) {
          const k = querKarte(o);
          k.classList.add('wp');
          k.style.left = LINKS + i * (QUER_RASTER.kw + QUER_RASTER.luecke) + 'px';
          k._dazu = i;
          dz.appendChild(k);
        });
      }
      seiteText(f.querySelector('.fs-text'), e, voll, bild ? bild.farbe : '#E9E4DC');
    }
    knoepfeAktualisieren();
    const karten = f.querySelectorAll('.fs-dazu .karte');
    for (let i = 0; i < karten.length; i++) karten[i].classList.toggle('fokus', detailUnten && i === detailDazuFokus);
    f.classList.toggle('unten', detailUnten);
  }

  function seiteKopf(k, e) {
    const lurl = logoUrlFuer(e);
    const name = function () {
      const d = div('fs-name'), sp = document.createElement('span');
      sp.textContent = e.Name || '';
      d.appendChild(sp);
      return d;
    };
    if (lurl) {
      const img = document.createElement('img');
      img.crossOrigin = 'anonymous';
      img.alt = '';
      img.className = 'fs-logo';
      img.onload = function () {
        // gleiche Fläche statt gleicher Breite: hohe Logos (The Hunt) und breite (Send Help) wirken so gleich groß
        const lw = img.naturalWidth, lh = img.naturalHeight;
        let sk = Math.min(600 / lw, 178 / lh);
        if (lw / lh < 3) sk = Math.min(sk, Math.sqrt(66000 / (lw * lh)));
        img.style.width = Math.round(lw * sk) + 'px';
        img.style.height = Math.round(lh * sk) + 'px';
        logoPruefen(img, lurl);
        img.classList.add('da');
      };
      img.onerror = function () { if (img.parentNode) img.parentNode.replaceChild(name(), img); };
      img.src = lurl;
      k.appendChild(img);
    } else k.appendChild(name());
    const z = div('fs-fakt'), dazu = function (klasse, text) {
      const sp = document.createElement('span');
      if (klasse) sp.className = klasse;
      sp.textContent = text;
      z.appendChild(sp);
    };
    const d = dauer(e.RunTimeTicks), qual = qualitaetVon(e);
    if (e.ProductionYear > 0) dazu('', String(e.ProductionYear));
    if (e.ProductionYear > 0 && d) dazu('punkt', '');
    if (d) dazu('', d);
    const fs = fsk(e.OfficialRating), au = aufloesung(e);
    if (fs) dazu('sch rand', fs);
    // „Ripping-Station“ steht hier unten neben der Regie: im Schild lief die Zeile bis über die Gesichter (frei ist nur bis 830)
    if (qual) dazu(qual === 'DVD' ? 'sch dvd' : 'sch bluray', qual);
    if (au) dazu('sch', au);
    if (note(e) > 0) dazu('stern', '★ ' + note(e).toFixed(1).replace('.', ','));
    k.appendChild(z);
  }

  function seiteText(k, e, voll, farbe) {
    k.innerHTML = '';
    // eine Zeile: Noten der Familie, sonst der Spruch zum Film (nur wenn er ganz hineinpasst)
    const fam = familienZeile(e, true);
    let hoch = true;
    if (fam) {
      fam.classList.add('fs-fam');
      k.appendChild(fam);
      hoch = false;
    } else {
      const sp = String((voll.Taglines || [])[0] || '').replace(/\s*\.\.\.$/, '…').replace(/\.\.\./g, '…').trim();
      let g = 31;
      while (sp && g > 26 && textBreite(sp, '700 ' + g + 'px "Inter Tight"') > 690) g--;
      if (sp && textBreite(sp, '700 ' + g + 'px "Inter Tight"') <= 690) {
        const d = div('fs-spruch', sp);
        d.style.fontSize = g + 'px';
        d.style.color = farbe;
        k.appendChild(d);
        hoch = false;
      }
    }
    if (e.Overview) k.appendChild(div('fs-inhalt' + (hoch ? ' hoch' : ''), e.Overview));
    const zeile = function (was, namen, oben) {
      const d = div('fs-leute', was), b = document.createElement('b');
      b.textContent = namen;
      d.appendChild(b);
      d.style.top = oben + 'px';
      k.appendChild(d);
      return d;
    };
    let unten = null;
    const mit = leuteVon(voll, 'Actor', 3), regie = leuteVon(voll, 'Director', 2), pos = position(e), ges = e.RunTimeTicks || 0;
    if (mit) zeile('Mit ', mit, 606);
    if (pos > 0 && ges > pos && !gesehen(e)) {
      const r = div('fs-rest');
      r.innerHTML = '<div class="bar"><i></i></div><span></span>';
      r.querySelector('i').style.width = (fortschritt(e) * 100) + '%';
      r.querySelector('span').textContent = 'noch ' + dauer(ges - pos);
      k.appendChild(r);
      unten = r;
    } else if (regie) unten = zeile('Regie ', regie, 639);
    if ((e.Tags || []).indexOf('Ripping-Station') >= 0) {
      if (!unten) unten = zeile('', '', 639);
      unten.classList.add('mit-rip');
      const sp = document.createElement('span');
      sp.className = 'rip';
      sp.textContent = (unten.textContent ? '\u00a0\u00a0 · \u00a0\u00a0' : '') + 'Ripping-Station';
      unten.appendChild(sp);
    }
  }

  function knopfAusfuehren(x) {
    const f = detailEintrag;
    if (!x || !f) return;
    if (x.art === 'weiter' || x.art === 'abspielen') abspielen(f, true);
    else if (x.art === 'vorne') abspielen(f, false);
    else if (x.art === 'trailer' && detailTrailer) trailerAbspielen(detailTrailer, f.Name || '');
    else if (x.art === 'bewerten') bewertenOeffnen(f);
    else if (x.art === 'qualitaet') qualitaetUmschalten(f);
    else if (x.art === 'gesehen') gesehenUmschalten(f);
    else if (x.art === 'merken') {
      merk.umschalten(f);
      hinweis(merk.hat(f.Id) ? 'Auf der Merkliste' : 'Von der Merkliste entfernt');
    }
  }

  function kategorieInfo(box, e) {
    const g = div('i-gross', istFilmreihe(e) ? reihenName(e) : e.Name || '');
    g.style.marginTop = '66px';
    if (!istFilmreihe(e) && schriftzugDazu(g, e.Name, 130, 1.02, function () { g.classList.remove('mit-bild'); })) g.classList.add('mit-bild');
    box.appendChild(g);
    const n = e.ChildCount || 0;
    if (n > 0) {
      const wort = typ(e) === 'Sammlungen' ? ['1 Filmreihe', ' Filmreihen'] : ['1 Film', ' Filme'];
      const z = div('i-zahl', n === 1 ? wort[0] : n + wort[1]);
      z.style.marginTop = '24px';   // wie am TCL: unter die Lichterkette von „Kindheit“ und die Spinne von „Horror“
      box.appendChild(z);
    }
  }

  function grossBox(box, text, klein) {
    const b = div('i-gross-box');
    const g = div('i-gross ' + (klein ? 'klein' : 'mittel'), text);
    b.appendChild(g);
    box.appendChild(b);
  }

  function ordnerInfo(box, e) {
    const name = String(e.Name || '').trim();
    grossBox(box, name, name.length > 16);
    const n = e.ChildCount || 0;
    if (n > 0) box.appendChild(div('i-zahl', n === 1 ? '1 Element' : n + ' Elemente'));
  }

  function fotoInfo(box, e) {
    const kopf = seite.kopf ? String(seite.kopf.Name || '').trim() : seite.titel;
    grossBox(box, kopf, true);
    const d = datum(e);
    if (d) box.appendChild(div('i-zahl', d));
  }

  function leerInfo(box) {
    box.appendChild(div('i-leer', seite.leer));
    box.appendChild(div('i-leer-titel', seite.titel));
  }

  // -------------------------------------------------- Mitte (Laden, Anmelden, Fehler)

  let mitteSchluessel = '';

  function mitteZeichnen() {
    const key = ansicht + '|' + (qcCode || '') + '|' + (fehlerText || '');
    if (key === mitteSchluessel) return;
    mitteSchluessel = key;
    const m = el.mitte;
    m.className = 'ebene ' + (ansicht === A.ANMELDEN ? 'anmelden-bg' : ansicht === A.FEHLER ? 'fehler-bg' : 'laden-bg');
    m.innerHTML = '';
    if (ansicht === A.LADEN) {
      m.appendChild(div('lade-punkt'));
    } else if (ansicht === A.ANMELDEN) {
      m.appendChild(div('glas kasten'));
      m.appendChild(div('zeile z-kopf', 'Filme verbinden'));
      if (qcCode) {
        const c = String(qcCode);
        m.appendChild(div('zeile z-code', c.length === 6 ? c.substring(0, 3) + ' ' + c.substring(3) : c));
        m.appendChild(div('zeile z-hilfe', 'Jellyfin am Handy oder PC  →  Profil  →  Quick Connect'));
      } else {
        const p = div('lade-punkt');
        p.style.top = '520px';
        m.appendChild(p);
      }
    } else {
      m.appendChild(div('zeile z-fehler', fehlerText || 'Fehler'));
      m.appendChild(div('zeile z-fehler2', 'OK = nochmal versuchen'));
    }
  }

  // -------------------------------------------------- Seitenleiste

  function leisteZeichnen() {
    el.leiste.classList.toggle('auf', leiste);
    el.dunkel.classList.toggle('auf', leiste);
    el.leiste.style.pointerEvents = leiste ? '' : 'none';
    el.lPille.style.top = leisteTop(leistePos) + 'px';
    let aktiv = APPS.length + (ansicht === A.SUCHE ? 0 : BEREICHE.indexOf(bereich) + 1);
    el.lEintraege.forEach(function (e, i) { e.classList.toggle('fokus', i === leistePos); });
    el.lPunkt.style.top = (leisteTop(aktiv) + 40 - 7) + 'px';
  }

  function leisteAuf(maus) {
    leiste = true;
    leisteMaus = !!maus;
    leistePos = APPS.length + (ansicht === A.SUCHE ? 0 : BEREICHE.indexOf(bereich) + 1); // ausgewählt ist, wo man gerade ist
    zeichnen();
  }

  function leisteZu() {
    leiste = false;
    leisteMaus = false;
    zeichnen();
  }

  function leisteWaehlen(i) {
    if (i < APPS.length) return appOeffnen(i); // Leiste bleibt offen und steht nach der Rückkehr noch dort
    leiste = false;
    leisteMaus = false;
    if (i === APPS.length) sucheOeffnen();
    else bereichOeffnen(BEREICHE[i - APPS.length - 1]);
    zeichnen();
  }

  // App am Fernseher öffnen (Prime Video, Netflix, YouTube): HA startet sie per LG-Integration (Automation 84, art=app).
  let appZeit = 0;
  function appOeffnen(i) {
    const a = APPS[i];
    const jetzt = Date.now();
    if (jetzt - appZeit < 2500) return; // doppeltes OK nicht zweimal schicken
    appZeit = jetzt;
    hinweis(a.name + ' wird geöffnet …');
    merk.senden({ art: 'app', wer: PERSON.ha, app: a.app }).catch(function () {
      hinweis(a.name + ' ließ sich nicht öffnen');
    });
  }

  // -------------------------------------------------- Suche

  let gitterVersion = -1, vorschlagSig = '';
  const TREFFER_B = 194, TREFFER_H = 295;

  function sucheZeichnen() {
    // Suchfeld: der Strich steht direkt am letzten Buchstaben; bei langem Text bleibt das Ende sichtbar
    const t = suchText;
    if (el.sText._t !== t) {
      el.sText._t = t;
      el.sText.className = t ? 'text' : 'text leer';
      el.sText.textContent = '';
      const strich = document.createElement('b');
      if (t) el.sText.appendChild(document.createTextNode(t));
      el.sText.appendChild(strich);
      if (!t) el.sText.appendChild(document.createTextNode('Titel, Schauspieler, Thema'));
      el.sText.scrollLeft = t ? el.sText.scrollWidth : 0;
    }
    // Tastatur
    const aufTasten = !inTreffern && !inVorschlag;
    el.tasten.forEach(function (k) {
      const z = k._taste[0], s = k._taste[1];
      k.classList.toggle('fokus', aufTasten && tasteZeile === z && (z === 0 ? Math.floor(tasteSpalte / 2) === s / 2 : tasteSpalte === s));
    });
    el.suche.classList.toggle('in-treffern', inTreffern);
    // Überschrift mit Anzahl, darunter die Vorschläge zum Auswählen
    el.sKopf.textContent = suchKopf || 'Wird geladen …';
    if (t.trim() && treffer.length > 1) {
      const n = document.createElement('i');
      n.textContent = '·  ' + (treffer.length >= 90 ? '90+' : treffer.length);
      el.sKopf.appendChild(n);
    }
    const sig = vorschlaege.join('|');
    if (sig !== vorschlagSig) {
      vorschlagSig = sig;
      el.sVor.innerHTML = '';
      vorschlaege.forEach(function (v, i) {
        const p = div('s-pille', v);
        p._vorschlag = i;
        el.sVor.appendChild(p);
      });
    }
    for (let i = 0; i < el.sVor.children.length; i++) el.sVor.children[i].classList.toggle('fokus', inVorschlag && i === vorschlagFokus);
    const held = inTreffern && trefferFokus < treffer.length ? treffer[trefferFokus] : null;
    let info = '';
    if (held) {
      info = held.Name || '';
      if (held.ProductionYear > 0) info += '  ·  ' + held.ProductionYear;
      if (typ(held) === 'Series') info += '  ·  Serie';
      else {
        const d = dauer(held.RunTimeTicks), au = aufloesung(held);
        if (d) info += '  ·  ' + d;
        if (au) info += '  ·  ' + au;
      }
    } else if (!treffer.length && KAT.stand && t.trim() && suchKopf === 'Nichts gefunden') {
      info = 'Den Film gibt es hier (noch) nicht. Such auch nach Schauspielern oder Themen – z. B. Weltraum.';
    }
    el.sHeld.textContent = info;
    el.sHeld.classList.toggle('hilfe', !held && !!info);
    // Treffer: Karten werden wiederverwendet (beim Weitertippen rutschen sie nur um), gebaut wird nur, was zu sehen ist
    const zeile = Math.floor(trefferFokus / SUCH_SPALTEN), oben = Math.max(0, zeile - 1);
    const von = Math.max(0, (oben - 1) * SUCH_SPALTEN), bis = Math.min(treffer.length, (oben + 5) * SUCH_SPALTEN);
    if (gitterVersion !== trefferVersion) {
      gitterVersion = trefferVersion;
      sofort(el.gitter);
      setTimeout(function () { sofortEnde(el.gitter); }, 0);
    }
    const alt = el.gitter._karten || {}, neu = {};
    for (let i = von; i < bis; i++) {
      const e = treffer[i];
      let c = alt[e.Id];
      if (!c) c = trefferKarte(e);
      else delete alt[e.Id];
      c.style.left = (40 + (i % SUCH_SPALTEN) * TREFFER_B) + 'px';
      c.style.top = (60 + Math.floor(i / SUCH_SPALTEN) * TREFFER_H) + 'px';
      c._treffer = i;
      c.classList.toggle('fokus', inTreffern && i === trefferFokus);
      if (c.parentNode !== el.gitter) el.gitter.appendChild(c);
      neu[e.Id] = c;
    }
    Object.keys(alt).forEach(function (id) { if (alt[id].parentNode) alt[id].parentNode.removeChild(alt[id]); });
    el.gitter._karten = neu;
    el.gitter.style.transform = 'translate3d(0,' + (-oben * TREFFER_H) + 'px,0)';
  }

  function trefferKarte(e) {
    const c = div('treffer');
    c.appendChild(div('k-name', e.Name || ''));
    const url = kartenUrl(e, POSTER);
    if (url) {
      const img = document.createElement('img');
      img.alt = '';
      img.decoding = 'async';
      img.onerror = function () { if (img.parentNode) img.parentNode.removeChild(img); };
      img.src = url;
      c.appendChild(img);
    }
    return c;
  }

  let suchKopf = '', vorschlaege = [], inVorschlag = false, vorschlagFokus = 0;

  function sucheOeffnen() {
    if (ansicht !== A.SUCHE) sucheZurueck = ansicht === A.DETAIL ? A.LISTE : ansicht === A.FOTO ? A.LISTE : ansicht;
    if (sucheZurueck !== A.LISTE) sucheZurueck = A.LISTE;
    ansicht = A.SUCHE;
    inTreffern = false;
    inVorschlag = false;
    tasteZeile = 1;
    tasteSpalte = 0;
    // meist längst fertig (lädt schon nach dem Start)
    katalogLaden(600000).then(function () { if (ansicht === A.SUCHE) suchenJetzt(); }, function () { /* beim nächsten Öffnen */ });
    suchenJetzt();
  }

  // Eingabe (neu 23.12.2026, Meldung Lukas: „ich drücke Löschen, Löschen, Löschen, dann tut er einen Buchstaben weg“):
  // Jeder echte Druck zählt, egal wie schnell. Früher galt alles unter 180 ms als doppelt, und jeder verschluckte Druck hat
  // die Sperre auch noch verlängert. Was wirklich doppelt kam (22.11.2026): Wiederholungen, solange die Taste noch unten ist,
  // Prellen (unter 45 ms) und OK plus Klick der Magic Remote (das fangen letztesOk/letzterKlick ab). Bleibt OK auf „Löschen“
  // wirklich gedrückt (ab 0,55 s), löscht es zügig weiter.
  let letzteEingabe = '', letzteEingabeZeit = 0, okGehalten = false, halteBeginn = 0, halteLetzte = 0;

  function zaehltNicht(was) {
    if (okGehalten) return true;
    const jetzt = Date.now(), prellt = was === letzteEingabe && jetzt - letzteEingabeZeit < 45;
    if (!prellt) {
      letzteEingabe = was;
      letzteEingabeZeit = jetzt;
    }
    return prellt;
  }

  function tippen(s) {
    if (zaehltNicht('t' + s)) return;
    if (suchText.length < 40 && !(s === ' ' && (!suchText || suchText[suchText.length - 1] === ' '))) suchText += s;
    eingabeGeaendert();
  }

  function loeschen() {
    const jetzt = Date.now();
    if (okGehalten) {
      if (jetzt - halteBeginn < 550 || jetzt - halteLetzte < 65) return;
      halteLetzte = jetzt;
    } else {
      if (zaehltNicht('l')) return;
      halteBeginn = jetzt;
      halteLetzte = jetzt;
    }
    if (suchText.length) suchText = suchText.slice(0, -1);
    eingabeGeaendert();
  }

  function allesLoeschen() {
    if (zaehltNicht('a')) return;
    suchText = '';
    eingabeGeaendert();
  }

  // Das Suchfeld zeigt den Buchstaben sofort, die Treffer kommen direkt danach – so bleibt das Tippen immer flüssig
  let suchPlan = 0;
  function eingabeGeaendert() {
    trefferFokus = 0;
    sucheZeichnen();
    clearTimeout(suchPlan);
    suchPlan = setTimeout(suchenJetzt, 0);
  }

  function suchenJetzt() {
    clearTimeout(suchPlan);
    const k = KAT.stand, q = suchText.trim();
    let neu = [];
    if (!k) {
      suchKopf = 'Wird geladen …';
      vorschlaege = [];
    } else if (!q) {
      neu = k.alle.slice().sort(function (a, b) { return String(b.DateCreated || '').localeCompare(String(a.DateCreated || '')); }).slice(0, 15);
      suchKopf = 'Neu hinzugefügt';
      vorschlaege = Suche.anfang(k.index, new Date().getMonth() + 1);
    } else {
      const erg = Suche.suchen(q, k.index, 90);
      neu = erg.liste;
      suchKopf = erg.kopf;
      vorschlaege = erg.vorschlaege;
    }
    treffer = neu;
    trefferVersion++;
    vorschlagFokus = Math.min(vorschlagFokus, Math.max(0, vorschlaege.length - 1));
    if (inVorschlag && !vorschlaege.length) inVorschlag = false;
    trefferFokus = Math.min(trefferFokus, Math.max(0, treffer.length - 1));
    if (!treffer.length) inTreffern = false;
    fokusGeaendert();
  }

  /** Vorschlag („Weltraum“, „Tom Hanks“) übernehmen: ganzes Wort steht im Suchfeld, Fokus auf dem ersten Film. */
  function vorschlagNehmen(v) {
    suchText = v.toLowerCase();
    trefferFokus = 0;
    suchenJetzt();
    inVorschlag = false;
    inTreffern = treffer.length > 0;
    fokusGeaendert();
  }

  // -------------------------------------------------- Öffnen

  function oeffnen(e, von) {
    if (!e) return;
    const t = typ(e);
    if (t === 'BoxSet') kategorieOeffnen(e);
    else if (t === 'Gesehen') gesehenOeffnen(e);
    else if (t === 'Sammlungen') sammlungenOeffnen(e);
    else if (t === 'Series') serieOeffnen(e);
    else if (istOrdner(e)) ordnerOeffnen(e);
    else if (t === 'Photo') fotoOeffnen(e);
    else if (t === 'Video') abspielen(e, true);
    else {
      detailStapel = [];
      detailZurueck = von;
      filmZeigen(e);
    }
  }

  /** Detailansicht eines Films (oder einer Folge) zeigen; auch für einen Film aus „Passt dazu“. */
  function filmZeigen(e) {
    detailEintrag = e;
    ansicht = A.DETAIL;
    detailKnopf = 0;
    detailTrailer = null;
    detailNeu = neueAnsichtFuer(e);
    detailVoll = null;
    detailUnten = false;
    detailDazuFokus = 0;
    detailDazu = detailNeu ? passtDazu(e.Id).slice(0, QUER_RASTER.spalten) : [];
    if (detailNeu) {
      jf.film(e.Id).then(function (voll) {
        if (!voll || !detailEintrag || detailEintrag.Id !== e.Id) return;
        detailVoll = voll;
        zeichnen();
      }, function () { /* dann eben ohne Spruch und Schauspieler */ });
    }
    fokusGeaendert();
    if (typ(e) !== 'Movie') return;
    if (!detailNeu && !KAT.stand) {
      // Gleich nach dem Start fehlt der Filmkatalog noch – sobald er da ist, auf die neue Filmansicht wechseln (24.12.2026)
      katalogLaden(600000).then(function () {
        if (ansicht !== A.DETAIL || P.offen || T.offen || !detailEintrag || detailEintrag.Id !== e.Id || detailNeu || !neueAnsichtFuer(e)) return;
        const knopf = detailKnopf;
        filmZeigen(e);
        detailKnopf = knopf;
        zeichnen();
      }, function () { /* dann bleibt es bei der alten Ansicht */ });
    }
    trailerSuchen(e).then(function (tr) {
      if (tr && detailEintrag && detailEintrag.Id === e.Id) {
        detailTrailer = { id: e.Id, yt: tr.yt, titel: tr.titel };
        zeichnen();
      }
    }, function () {});
  }

  function seiteZeigen(s) {
    stapel.push(seite);
    seite = s;
    ansicht = A.LISTE;
    fokusGeaendert();
  }

  // Eine geöffnete Kategorie in Reihen, die man auch sieht (Meldung Lukas 03.11.2026: Kanu des Manitu fehlte scheinbar
  // in Komödien). Reihen unter der aktiven zeigen nur ihre Überschrift – die alten Reihen „zu je 8 ohne Überschrift“
  // waren dadurch unsichtbar. Jetzt: bis 10 Filme eine Reihe, sonst nach Jahren (neueste zuerst), Jahre mit weniger
  // als 4 Filmen zusammengefasst („2019 – 2024“). Gleiche Regel wie am TCL (reihenNachJahren).
  function reihenNachJahren(titel, roh) {
    if (!roh.length) return [];
    if (roh.length <= 10) return [reiheAus(titel, roh, POSTER)];
    const jahr = function (e) { return Number(e.ProductionYear) || 0; };
    const l = roh.map(function (e, i) { return { e: e, i: i }; })
      .sort(function (a, b) { return jahr(b.e) - jahr(a.e) || a.i - b.i; }).map(function (x) { return x.e; });
    const anzahl = {};
    l.forEach(function (e) { anzahl[jahr(e)] = (anzahl[jahr(e)] || 0) + 1; });
    const titelVon = function (von, bis) { return !von && !bis ? 'Ohne Jahr' : (von === bis ? String(von) : von + ' – ' + bis); };
    const out = [];
    let gruppe = [], von = 0, bis = 0, grossGruppe = false;
    l.forEach(function (e) {
      const j = jahr(e), gross = j !== 0 && anzahl[j] >= 4;
      if (gruppe.length) {
        const passt = grossGruppe ? (gross && j === von) : (!gross && (j === 0) === (von === 0));
        if (!passt) {
          out.push(reiheAus(titelVon(von, bis), gruppe, POSTER));
          gruppe = [];
        }
      }
      if (!gruppe.length) {
        von = j;
        bis = j;
        grossGruppe = gross;
      }
      von = Math.min(von, j);
      bis = Math.max(bis, j);
      gruppe.push(e);
    });
    if (gruppe.length) out.push(reiheAus(titelVon(von, bis), gruppe, POSTER));
    if (out.length) out[0].titel = titel + '  ·  ' + out[0].titel;   // oben steht die Kategorie dabei
    return out;
  }

  /**
   * Kategorie oder Filmreihe öffnen: seit 16.11.2026 als Poster-Wand über den ganzen Bildschirm (Wunsch Lukas – in den
   * Reihen nach Jahren hat man leicht übersehen, dass darunter noch Filme kommen). Oben steht groß der Name.
   * Genre: zuerst die Filmreihen als eigene Kachel (ab 2 Filmen der Reihe in diesem Genre), dann die übrigen Filme,
   * die am besten bewerteten zuerst; Gesehenes fehlt wie bisher. Filmreihe: alle Teile in der Reihenfolge des Erscheinens.
   */
  function kategorieOeffnen(k) {
    const istReihe = istFilmreihe(k);
    const neu = neueSeite(istReihe ? reihenName(k) : k.Name);
    neu.kopf = k;
    neu.raster = true;
    neu.poster = true;
    neu.quer = istReihe ? querUeberall() : istQuerKategorie(k.Name);
    // Seit 23.12.2026 steht der Inhalt schon im Speicher (Katalog): die Wand ist sofort da, ohne Platzhalter
    const da = istReihe ? katalogZu(reiheInfo(k) && reiheInfo(k).filme) : katalogKategorie(k.Name);
    if (da) {
      filmreihenMitglieder().then(function (m) {
        wandZusammenstellen(neu, k, istReihe, da, m || {});
        seiteZeigen(neu);
      }, function () {
        wandZusammenstellen(neu, k, istReihe, da, {});
        seiteZeigen(neu);
      });
      return;
    }
    seiteZeigen(neu);
    Promise.all([jf.inhalt(k.Id), istReihe ? Promise.resolve({}) : filmreihenMitglieder().then(null, function () { return {}; })]).then(function (l) {
      wandZusammenstellen(neu, k, istReihe, l[0], l[1] || {});
      if (seite === neu) fokusGeaendert();
    }, function () {
      neu.reihen = [];
      neu.leer = 'Keine Filme';
      if (seite === neu) fokusGeaendert();
    });
  }

  /** Poster-Wand einer Kategorie oder Filmreihe zusammenstellen. alle = ihre Filme (Reihenfolge egal). */
  function wandZusammenstellen(neu, k, istReihe, alle, zuReihe) {
    const filme = alle.filter(function (e) { return istReihe || !istGesehen(e); });
    let wand = [], reihenN = 0;
    if (istReihe) {
      // eine Filmreihe beginnt man beim ersten Teil; Reihenfolge vom Pi: nach Episode (Star Wars I, II, III …), sonst nach Erscheinen
      const ord = (reiheInfo(k) && reiheInfo(k).filme) || [];
      const datumVon = function (e) { return String(e.PremiereDate || e.ProductionYear || ''); };
      wand = filme.slice().sort(function (x, y) {
        const a = ord.indexOf(x.Id), b = ord.indexOf(y.Id);
        return (a < 0 ? 9999 : a) - (b < 0 ? 9999 : b) || datumVon(x).localeCompare(datumVon(y));
      });
    } else {
      const zahl = {}, drin = {}, rest = [], m = istEinzeln(k.Name) ? {} : zuReihe;   // Horror: jeder Film einzeln
      filme.forEach(function (o) {
        const fr = m[o.Id];
        if (fr) zahl[fr.Id] = (zahl[fr.Id] || 0) + 1;
      });
      filme.forEach(function (o, i) {
        const fr = m[o.Id];
        if (fr && zahl[fr.Id] >= 2) {
          if (!drin[fr.Id]) {
            drin[fr.Id] = true;
            wand.push(fr);
          }
        } else rest.push({ o: o, i: i });
      });
      reihenN = wand.length;
      wand.sort(function (x, y) { return reihenName(x).toLowerCase() < reihenName(y).toLowerCase() ? -1 : 1; });
      rest.sort(function (x, y) { return note(y.o) - note(x.o) || x.i - y.i; });
      // Filmreihen ganz unten nach den Filmen, nicht mehr vorne dazwischen (Wunsch Lukas 22.11.2026)
      wand = rest.map(function (x) { return x.o; }).concat(wand);
    }
    posterWandFuellen(neu, wand);
    const n = wand.length - reihenN;
    neu.kopfInfo = (n === 1 ? '1 Film' : n + ' Filme')
      + (reihenN > 0 ? '   ·   ' + (reihenN === 1 ? '1 Filmreihe' : reihenN + ' Filmreihen') : '');
    if (!wand.length) neu.leer = alle.length ? 'Alles schon gesehen' : 'Keine Filme';
  }

  /** Kachel „Sammlungen“: alle Filmreihen (Star Wars, Eberhofer …) als Poster-Wand. */
  function sammlungenOeffnen(k) {
    const neu = neueSeite('Sammlungen');
    neu.kopf = k;
    neu.quer = querUeberall();
    const l = filmreihen.slice().sort(function (x, y) { return reihenName(x).toLowerCase() < reihenName(y).toLowerCase() ? -1 : 1; });
    posterWandFuellen(neu, l);
    neu.kopfInfo = l.length === 1 ? '1 Filmreihe' : l.length + ' Filmreihen';
    if (!l.length) neu.leer = 'Noch keine Filmreihen';
    seiteZeigen(neu);
  }

  function serieOeffnen(serie) {
    const neu = neueSeite(serie.Name);
    neu.kopf = serie;
    neu.reihen.push(neueReihe('Staffeln', null, QUER));
    seiteZeigen(neu);
    jf.staffeln(serie.Id).then(function (st) {
      neu.reihen = st.map(function (s) { return neueReihe(s.Name, 'staffel:' + serie.Id + ':' + s.Id, QUER); });
      if (!neu.reihen.length) neu.leer = 'Keine Folgen';
      if (seite === neu) {
        nachladen();
        fokusGeaendert();
      }
    }, function () {});
  }

  function anzahlText(l) {
    let f = 0, v = 0;
    l.forEach(function (o) { if (typ(o) === 'Video') v++; else f++; });
    let s = '';
    if (f > 0) s += f + (f === 1 ? ' Foto' : ' Fotos');
    if (v > 0) s += (s ? ' · ' : '') + v + (v === 1 ? ' Video' : ' Videos');
    return s;
  }

  function ordnerOeffnen(ordner) {
    const neu = neueSeite(ordnerName(ordner));
    neu.kopf = ordner;
    neu.raster = true; // Kopf sofort, die Wand kommt, sobald der Inhalt da ist
    neu.kopfInfo = '';
    seiteZeigen(neu);
    jf.ordner(ordner.Id).then(function (a) {
      const unter = [], bilder = [];
      a.forEach(function (o) {
        if (!o) return;
        if (o.IsFolder) unter.push(o);
        else bilder.push(o);
      });
      rasterFuellen(neu, unter.concat(bilder));
      const info = [];
      const zr = zeitraum(bilder);
      if (zr) info.push(zr);
      if (unter.length) info.push(unter.length + ' Ordner');
      if (bilder.length) info.push(anzahlText(bilder));
      neu.kopfInfo = info.join('   ·   ');
      if (!neu.reihen.length) neu.leer = 'Leer';
      if (seite === neu) fokusGeaendert();
    }, function () {});
  }

  // -------------------------------------------------- Foto-Wand (wie in Plex)
  // Fotos-Startseite = alle Ordner als Kachel-Wand (6 nebeneinander), im Ordner eine dichte Bilder-Wand
  // (7 nebeneinander). In der ersten Zeile steht oben groß, was es ist; ab der zweiten rutscht das als
  // kleine Zeile nach oben und die ganze Fläche gehört den Bildern. Jede Reihe ist eine Zeile, fokus = Spalte.

  const ORDNER_RASTER = { spalten: 6, kw: 268, kh: 151, luecke: 17 };
  const FOTO_RASTER = { spalten: 7, kw: 230, kh: 172, luecke: 14 };
  const WAND_OBEN_KLEIN = 112, WAND_OBEN_GROSS = 300;

  function ordnerName(e) { return String((e && e.Name) || '').trim().replace(/\s+/g, ' '); }

  // Poster-Wand (geöffnete Kategorie oder Filmreihe, seit 16.11.2026): 9 Poster nebeneinander über die ganze Fläche
  const POSTER_RASTER = { spalten: 9, kw: 172, kh: 258, luecke: 25 };
  // Querformat wie bei Netflix (Test bei Horror, Wunsch Lukas 23.12.2026): Szenenbild, Titel immer an derselben Stelle
  const QUER_RASTER = { spalten: 5, kw: 334, kh: 188, luecke: 20 };

  function posterWandFuellen(s, eintraege) {
    const m = s.quer ? QUER_RASTER : POSTER_RASTER;
    s.raster = true;
    s.poster = true;
    s.spalten = m.spalten;
    s.kw = m.kw;
    s.kh = m.kh;
    s.luecke = m.luecke;
    s.reihen = [];
    for (let i = 0; i < eintraege.length; i += m.spalten) s.reihen.push(reiheAus('', eintraege.slice(i, i + m.spalten), POSTER));
    s.akt = 0;
    s.wandVersion = (s.wandVersion || 0) + 1;
  }

  function rasterFuellen(s, eintraege) {
    const nurOrdner = eintraege.every(function (o) { return o && o.IsFolder; });
    const m = nurOrdner ? ORDNER_RASTER : FOTO_RASTER;
    s.raster = true;
    s.spalten = m.spalten;
    s.kw = m.kw;
    s.kh = m.kh;
    s.luecke = m.luecke;
    s.reihen = [];
    for (let i = 0; i < eintraege.length; i += m.spalten) s.reihen.push(reiheAus('', eintraege.slice(i, i + m.spalten), QUER));
    s.akt = 0;
    s.wandVersion = (s.wandVersion || 0) + 1;
  }

  /** Zeitraum der Aufnahmen („3.–12. April 2025“), aus dem Aufnahmedatum der Fotos. */
  function zeitraum(l) {
    let von = null, bis = null;
    l.forEach(function (o) {
      const d = String((o && o.PremiereDate) || '');
      if (d.length < 10 || o.IsFolder) return;
      const t = d.substring(0, 10);
      if (!von || t < von) von = t;
      if (!bis || t > bis) bis = t;
    });
    if (!von) return null;
    const M = ['Januar', 'Februar', 'März', 'April', 'Mai', 'Juni', 'Juli', 'August', 'September', 'Oktober', 'November', 'Dezember'];
    const a = von.split('-'), b = bis.split('-');
    const ta = parseInt(a[2], 10), tb = parseInt(b[2], 10), ma = M[parseInt(a[1], 10) - 1], mb = M[parseInt(b[1], 10) - 1];
    if (von === bis) return ta + '. ' + ma + ' ' + a[0];
    if (a[0] === b[0] && a[1] === b[1]) return ta + '.–' + tb + '. ' + ma + ' ' + a[0];
    if (a[0] === b[0]) return ta + '. ' + ma + ' – ' + tb + '. ' + mb + ' ' + a[0];
    return ma + ' ' + a[0] + ' – ' + mb + ' ' + b[0];
  }

  /** Bild einer Kachel in der Wand – kleiner als in den Reihen. */
  function rasterUrl(e) {
    if (e.IsFolder) {
      const pr = tag(e, 'Primary');
      if (pr) return querUrl(e.Id, pr, ORDNER_RASTER.kw * 2);
      let tb = titelbilder[e.Id];
      if (tb === undefined) {
        titelbildSuchen(e.Id);
        tb = titelbilder[e.Id];
      }
      return tb ? tb.replace('fillWidth=' + QW * 2, 'fillWidth=' + ORDNER_RASTER.kw * 2) : null;
    }
    return querUrl(e.Id, tag(e, 'Primary'), 360);
  }

  function wandBild(c, url) {
    const img = document.createElement('img');
    img.alt = '';
    img.decoding = 'async';
    img.onerror = function () { if (img.parentNode) img.parentNode.removeChild(img); };
    img.src = url;
    c.insertBefore(img, c.firstChild);
  }

  function wandKarte(e, s, r, i, j) {
    if (s.poster) {
      // dieselbe Karte wie in den Reihen (Poster, Haken, Name der Filmreihe), nur etwas kleiner
      const p = s.quer ? querKarte(e) : karteBauen(e, POSTER);
      p.classList.add('wp');
      p.style.left = (LINKS + j * (s.kw + s.luecke)) + 'px';
      p.style.top = (i * (s.kh + s.luecke)) + 'px';
      p._id = e.Id;
      p._reihe = r;
      p._index = j;
      return p;
    }
    const c = div('wk' + (e.IsFolder ? ' ordner' : ''));
    c.style.left = (LINKS + j * (s.kw + s.luecke)) + 'px';
    c.style.top = (i * (s.kh + s.luecke)) + 'px';
    c.style.width = s.kw + 'px';
    c.style.height = s.kh + 'px';
    c._id = e.Id;
    c._reihe = r;
    c._index = j;
    const url = rasterUrl(e);
    if (url) wandBild(c, url);
    if (e.IsFolder) {
      const u = div('wk-name');
      const sp = document.createElement('span');
      sp.textContent = ordnerName(e);
      u.appendChild(sp);
      c.appendChild(u);
    }
    if (typ(e) === 'Video') c.appendChild(div('k-video'));
    return c;
  }

  /** Querformat-Kachel: fertig vom Pi (Szenenbild mit Logo), sonst Hintergrundbild mit Titel darauf. */
  function querKarte(e) {
    const c = div('karte wq'), fertig = querKachelUrl(e), h = hintergrundTag(e);
    const url = fertig || (h ? SERVER + '/Items/' + e.Id + '/Images/Backdrop/0?fillWidth=668&quality=88' + mitTag(h) : null);
    const reihe = typ(e) === 'BoxSet', teile = reihe ? e.ChildCount || 0 : 0;
    let ziel = c;
    if (reihe) {
      // Filmreihe: dahinter schauen zwei weitere Karten heraus, oben links steht, wie viele Filme es sind
      c.classList.add('wq-reihe');
      c.appendChild(div('k-stapel wq-s2'));
      c.appendChild(div('k-stapel wq-s1'));
      ziel = div('wq-bild');
      c.appendChild(ziel);
      if (teile) ziel.appendChild(div('wq-zahl', teile === 1 ? '1 Film' : teile + ' Filme'));
    }
    const mitName = function () { ziel.appendChild(div('wq-name', (reihe ? reihenName(e) : e.Name) || '')); };
    if (url) {
      const img = document.createElement('img');
      img.alt = '';
      img.decoding = 'async';
      img.onerror = function () {
        if (img.parentNode) img.parentNode.removeChild(img);
        if (fertig) mitName();
      };
      img.src = url;
      ziel.insertBefore(img, ziel.firstChild);
    }
    if (!fertig) mitName();
    const f = reihe ? 0 : fortschritt(e);   // bei einer Filmreihe kein Balken (wie bei den Postern)
    if (f > 0.01 && f < 0.97 && !gesehen(e)) {
      const b = div('k-balken');
      b.innerHTML = '<i></i>';
      b.firstChild.style.width = (f * 100) + '%';
      c.appendChild(b);
    }
    if (istGesehen(e)) {
      c.classList.add('gesehen');
      c.appendChild(div('k-gruen'));
    }
    return c;
  }

  function wandZeichnen() {
    const s = seite, g = el.wGitter;
    const gross = s.akt === 0;
    el.wand.classList.toggle('klein', !gross);
    el.wand.classList.toggle('poster', !!s.poster);
    el.wand.classList.toggle('szene', ansicht === A.LISTE && wandMitSzene(s));
    el.wName.textContent = s.poster ? s.titel : s.kopf ? ordnerName(s.kopf) : s.titel;
    const kat = ansicht === A.LISTE && wandMitSzene(s) && genreTitel(s.titel) ? s.titel : '';
    el.wand.classList.toggle('hell', !!kat);
    if (el.wTitel._kat !== kat + genreStand) {
      el.wTitel._kat = kat + genreStand;
      el.wTitel.innerHTML = '';
      el.wand.classList.toggle('mit-titel', !!kat && schriftzugDazu(el.wTitel, kat, 90, 1.1, function () { el.wand.classList.remove('mit-titel'); }));
    }
    el.wInfo.textContent = s.kopfInfo || '';
    // rechts: Aufnahmedatum und Nummer des Fotos im Fokus; in der Poster-Wand der Film im Fokus (die Poster haben keine Schrift)
    const f = fokusEintrag();
    let rechts = '';
    if (s.poster) {
      if (f && typ(f) === 'BoxSet') {
        const fn = f.ChildCount || 0;
        rechts = reihenName(f) + (fn > 0 ? '   ·   ' + (fn === 1 ? '1 Film' : fn + ' Filme') : '');
      } else if (f) {
        const au = aufloesung(f);
        rechts = (f.Name || '') + (f.ProductionYear > 0 ? '   ·   ' + f.ProductionYear : '') + (au ? '   ·   ' + au : '');
      }
    } else if (f && !f.IsFolder) {
      let nr = 0, gesamt = 0;
      s.reihen.forEach(function (r, i) {
        r.eintraege.forEach(function (o, j) {
          if (!o || o.IsFolder) return;
          gesamt++;
          if (i < s.akt || (i === s.akt && j <= r.fokus)) nr++;
        });
      });
      const d = datum(f);
      rechts = (d ? d + '      ' : '') + nr + ' / ' + gesamt;
    }
    el.wRechts.textContent = rechts;
    const neu = g._seite !== s || g._version !== s.wandVersion;
    if (neu) {
      g.innerHTML = '';
      g._seite = s;
      g._version = s.wandVersion;
      s.wKarten = {};
    }
    el.wLeer.textContent = s.reihen.length ? '' : (s.leer || '');
    if (!s.reihen.length) {
      if (!s.leer && !g.children.length) {
        const pm = s.quer ? QUER_RASTER : s.poster ? POSTER_RASTER : FOTO_RASTER;
        for (let i = 0; i < (s.poster ? 3 : 4); i++) {
          for (let j = 0; j < pm.spalten; j++) {
            const c = div('wk platz');
            c.style.left = (LINKS + j * (pm.kw + pm.luecke)) + 'px';
            c.style.top = (i * (pm.kh + pm.luecke)) + 'px';
            c.style.width = pm.kw + 'px';
            c.style.height = pm.kh + 'px';
            g.appendChild(c);
          }
        }
      }
      g.style.transform = 'translate3d(0,14px,0)';
      return;
    }
    const schritt = s.kh + s.luecke;
    const gesamtH = s.reihen.length * schritt - s.luecke;
    const max = Math.max(0, gesamtH - (1080 - WAND_OBEN_KLEIN - 40));
    // die Zeile im Fokus steht als zweite Zeile, so sieht man immer, was darüber war
    const scroll = Math.min(max, Math.max(0, s.akt - 1) * schritt);
    if (neu) sofort(g);
    g.style.transform = 'translate3d(0,' + (14 - scroll) + 'px,0)';
    const von = Math.max(0, s.akt - (s.poster && !s.quer ? 2 : 3)), bis = Math.min(s.reihen.length - 1, s.akt + (s.quer ? 6 : s.poster ? 4 : 7));
    Object.keys(s.wKarten).forEach(function (k) {
      const i = parseInt(k, 10);
      if (i < von || i > bis) {
        const c = s.wKarten[k];
        if (c.parentNode) c.parentNode.removeChild(c);
        delete s.wKarten[k];
      }
    });
    for (let i = von; i <= bis; i++) {
      const r = s.reihen[i];
      r.eintraege.forEach(function (e, j) {
        if (!e) return;
        const k = i + ':' + j;
        let c = s.wKarten[k];
        if (!c) {
          c = wandKarte(e, s, r, i, j);
          g.appendChild(c);
          s.wKarten[k] = c;
        }
        c.classList.toggle('fokus', i === s.akt && j === r.fokus);
      });
    }
    if (neu) sofortEnde(g);
  }

  /** Pfeile in der Wand: frei in alle Richtungen, rechts am Zeilenende geht es in der nächsten Zeile weiter. */
  function wandTaste(k, r) {
    const s = seite, spalte = r.fokus;
    szTaste = Date.now();
    if (k === TASTE.LINKS) {
      if (r.fokus > 0) r.fokus--;
      else if (wiederholung === 0) return leisteAuf();
      else return;
    } else if (k === TASTE.RECHTS) {
      if (r.fokus < r.eintraege.length - 1) r.fokus++;
      else if (s.akt < s.reihen.length - 1) {
        s.akt++;
        s.reihen[s.akt].fokus = 0;
      }
    } else if (k === TASTE.HOCH) {
      if (s.akt > 0) {
        s.akt--;
        s.reihen[s.akt].fokus = Math.min(spalte, s.reihen[s.akt].eintraege.length - 1);
      }
    } else if (k === TASTE.RUNTER) {
      if (s.akt < s.reihen.length - 1) {
        s.akt++;
        s.reihen[s.akt].fokus = Math.min(spalte, s.reihen[s.akt].eintraege.length - 1);
      }
    } else if (k === TASTE.OK || k === MEDIEN.PLAY || k === MEDIEN.PLAYPAUSE) {
      return oeffnen(fokusEintrag(), A.LISTE);
    } else return;
    fokusGeaendert();
  }

  // -------------------------------------------------- Fotos im Vollbild

  let fotoOben = 0, fotoSchluessel = null;

  function fotoOeffnen(e) {
    fotos.length = 0;
    seite.reihen.forEach(function (r) {
      r.eintraege.forEach(function (o) { if (typ(o) === 'Photo' || typ(o) === 'Video') fotos.push(o); });
    });
    fotoIdx = 0;
    for (let i = 0; i < fotos.length; i++) if (fotos[i].Id === e.Id) fotoIdx = i;
    ansicht = A.FOTO;
    diashow = false;
    fotoInfoZeigen(2500);
    fotoLaden();
    zeichnen();
  }

  function fotoInfoZeigen(ms) {
    fotoInfoAn = true;
    clearTimeout(fotoInfoTimer);
    if (ms > 0) fotoInfoTimer = setTimeout(function () { fotoInfoAn = false; zeichnen(); }, ms);
  }

  function fotoLaden() {
    if (!fotos.length) return;
    const e = fotos[fotoIdx];
    const url = fotoUrl(e.Id, tag(e, 'Primary'));
    fotoSchluessel = url;
    const img = new Image();
    img.onload = function () {
      if (fotoSchluessel !== url) return;
      const neu = el.fbild[1 - fotoOben], alt = el.fbild[fotoOben];
      sofort(neu);
      neu.classList.remove('an');
      neu.style.zIndex = '2';
      alt.style.zIndex = '1';
      neu.style.backgroundImage = 'url("' + url + '")';
      sofortEnde(neu);
      neu.classList.add('an');
      alt.classList.remove('an');
      fotoOben = 1 - fotoOben;
    };
    img.src = url;
    [1, -1].forEach(function (d) {
      const n = fotoIdx + d;
      if (n >= 0 && n < fotos.length) (new Image()).src = fotoUrl(fotos[n].Id, tag(fotos[n], 'Primary'));
    });
    zeichnen();
  }

  function fotoZeichnen() {
    if (!fotos.length) return;
    const e = fotos[fotoIdx];
    el.fVideo.classList.toggle('aus', typ(e) !== 'Video');
    el.fPille.classList.toggle('aus', !fotoInfoAn);
    const d = datum(e);
    el.fPille.textContent = (d ? d + '   ·   ' : '') + (fotoIdx + 1) + ' / ' + fotos.length + (diashow ? '   ·   Diashow' : '');
  }

  function fotoSchliessen() {
    diashow = false;
    clearTimeout(diaTimer);
    if (fotos.length) {
      const id = fotos[fotoIdx].Id;
      seite.reihen.forEach(function (r, i) {
        r.eintraege.forEach(function (o, j) {
          if (o && o.Id === id) {
            seite.akt = i;
            r.fokus = j;
          }
        });
      });
    }
    el.fbild.forEach(function (b) { b.classList.remove('an'); b.style.backgroundImage = 'none'; });
    fotoSchluessel = null;
    ansicht = A.LISTE;
    nachladen();
    fokusGeaendert();
  }

  function diaWeiter() {
    if (ansicht !== A.FOTO || !diashow) return;
    fotoIdx = fotoIdx < fotos.length - 1 ? fotoIdx + 1 : 0;
    fotoLaden();
    diaTimer = setTimeout(diaWeiter, 5000);
  }

  // ------------------------------------------------------------------ Player

  const P = {
    offen: false, eintrag: null, id: null, quelle: null, sitzung: null, gemeldet: false, gestoppt: false,
    streams: [], spulZiel: -1, spulSchritte: 0, letzteSpul: 0, spulTimer: 0,
    leisteAn: false, bisWann: 0, menue: false, spalte: 0, zeile: 0, ton: [], unter: [],
    tonAktiv: -1, uAktiv: -1, cues: null, meldung: null, tick: 0, meldeTick: 0, start: 0,
    art: 'direkt', tonStandard: -1, tonWunsch: -1, spurenFertig: false, hlsVersucht: false, direktVersucht: false, startNr: 0
  };

  function playerVorbereiten() {
    const v = el.video;
    v.addEventListener('loadedmetadata', function () {
      if (!P.offen) return;
      if (P.start > 0 && P.start < (v.duration || Infinity) - 5) {
        try { v.currentTime = P.start; } catch (e) { /* egal */ }
      }
      if (!P.spurenFertig) {
        P.spurenFertig = true;
        spurenStart();
      }
      playerLeisteZeichnen();
    });
    v.addEventListener('playing', function () {
      if (!P.offen) return;
      P.meldung = null;
      if (!P.gemeldet) {
        P.gemeldet = true;
        melde(0);
      } else {
        melde(1);
      }
      leisteZeigen(2500);
    });
    v.addEventListener('pause', function () {
      if (!P.offen || v.ended) return;
      if (P.gemeldet) melde(1);
      leisteZeigen(0);
    });
    v.addEventListener('ended', function () {
      if (!P.offen) return;
      melde(2);
      P.gestoppt = true;
      playerSchliessen();
    });
    v.addEventListener('error', function () {
      if (!P.offen || !v.getAttribute('src')) return;
      const c = v.error ? v.error.code : 0;
      const pos = v.currentTime > 1 ? v.currentTime : P.start;
      // Direkt ging nicht (z. B. Tonformat) -> über den Pi; über den Pi ging nicht -> direkt mit der Standardspur
      if (P.art === 'direkt' && !P.hlsVersucht) {
        P.meldung = 'Wird über den Pi angepasst …';
        leisteZeigen(0);
        streamStarten('hls', pos);
        return;
      }
      const std = P.ton[P.tonStandard];
      if (P.art === 'hls' && !P.direktVersucht && (!std || kompatibel(std.stream))) {
        P.tonAktiv = P.tonStandard;
        P.meldung = 'Ging über den Pi nicht – spiele direkt';
        leisteZeigen(0);
        streamStarten('direkt', pos);
        return;
      }
      P.meldung = 'Abspielen ging nicht' + (c ? ' (Fehler ' + c + ')' : '');
      leisteZeigen(0);
    });
    v.addEventListener('progress', function () { if (P.leisteAn) playerLeisteZeichnen(); });
  }

  async function abspielen(f, fortsetzen) {
    if (!f) return;
    clearTimeout(diaTimer);
    diashow = false;
    Object.assign(P, {
      offen: true, eintrag: f, id: f.Id, quelle: f.Id, sitzung: 'lk' + Date.now().toString(36) + Math.random().toString(36).slice(2, 7),
      gemeldet: false, gestoppt: false, streams: [], spulZiel: -1, spulSchritte: 0, menue: false, tonAktiv: -1, uAktiv: -1,
      cues: null, meldung: null, start: fortsetzen ? position(f) / 10000000 : 0, ton: [], unter: [],
      art: 'direkt', tonStandard: -1, tonWunsch: -1, spurenFertig: false, hlsVersucht: false, direktVersucht: false
    });
    el.untertitel.textContent = '';
    let titel = f.Name || '';
    if (typ(f) === 'Episode') titel = (f.SeriesName || '') + ' · ' + titel;
    el.pTitel.textContent = titel;
    el.pTitel.classList.remove('aus');
    el.pLogo.classList.add('aus');
    const lurl = typ(f) === 'Movie' ? logoUrlFuer(f) : null;
    if (lurl) {
      el.pLogo.crossOrigin = 'anonymous';
      el.pLogo.onload = function () {
        if (!P.offen || P.id !== f.Id) return;
        logoPruefen(el.pLogo, lurl);
        el.pLogo.classList.remove('aus');
        el.pTitel.classList.add('aus');
      };
      el.pLogo.src = lurl;
    }
    leisteZeigen(4000);
    zeichnen();

    try {
      const voll = await jf.film(f.Id);
      if (!P.offen || P.id !== f.Id) return;
      const ms = voll && voll.MediaSources && voll.MediaSources[0];
      if (ms) {
        P.quelle = ms.Id || f.Id;
        P.streams = ms.MediaStreams || voll.MediaStreams || [];
      }
      spurenListen();
    } catch (e) { /* dann eben ohne Spurliste */ }
    if (!P.offen || P.id !== f.Id) return;
    const v = el.video;
    const w = tonWahl();
    P.tonWunsch = w.j;
    P.tonAktiv = w.hls ? w.j : P.tonStandard;
    if (w.hls) {
      P.meldung = 'Ton wird über den Pi angepasst …';
      leisteZeigen(0);
    }
    streamStarten(w.hls ? 'hls' : 'direkt', P.start);
    clearInterval(P.tick);
    clearInterval(P.meldeTick);
    P.tick = setInterval(playerTick, 250);
    P.meldeTick = setInterval(function () { if (P.gemeldet) melde(1); }, 10000); // auch pausiert: HA soll wissen, dass noch geschaut wird
    requestAnimationFrame(untertitelSchleife);
  }

  // -------------------------------------------------- Direkt oder über den Pi

  function kompatibel(s) {
    const c = String((s && s.Codec) || '').toLowerCase();
    return PERSON.ohneTon.indexOf(c) < 0;
  }

  /** Welche Tonspur, und geht das direkt? Deutsch bevorzugt, davon am liebsten eine, die der Fernseher selbst kann. */
  function tonWahl() {
    if (!P.ton.length) return { j: -1, hls: false };
    const std = P.tonStandard >= 0 ? P.tonStandard : 0;
    const ok = function (i) { return kompatibel(P.ton[i].stream); };
    let j = std;
    const de = [];
    P.ton.forEach(function (t, i) { if (istDeutsch(t.stream)) de.push(i); });
    if (de.length) {
      const deOk = de.filter(ok);
      if (de.indexOf(std) >= 0 && ok(std)) j = std;
      else if (deOk.length) j = deOk[0];
      else j = de.indexOf(std) >= 0 ? std : de[0];
    } else if (!ok(std)) {
      const sprache = P.ton[std].stream.Language;
      for (let i = 0; i < P.ton.length; i++) {
        if (ok(i) && P.ton[i].stream.Language === sprache) { j = i; break; }
      }
    }
    // Ohne audioTracks spielt der Fernseher immer die Standardspur der Datei – eine andere geht dann nur über den Pi
    const umschaltbar = !!el.video.audioTracks;
    return { j: j, hls: !ok(j) || (j !== std && !umschaltbar) };
  }

  function encodingStoppen() {
    if (!jf.token || !P.sitzung) return Promise.resolve();
    return jf.anfrage('DELETE', '/Videos/ActiveEncodings?deviceId=' + encodeURIComponent(geraetId)
      + '&playSessionId=' + encodeURIComponent(P.sitzung)).catch(function () { /* egal */ });
  }

  /** Stream (neu) starten – direkt vom Server oder als HLS über den Pi – ab Sekunde ab. */
  async function streamStarten(art, ab) {
    const nr = ++P.startNr, id = P.id;
    const v = el.video;
    if (P.art === 'hls' && v.getAttribute('src')) {
      try { v.pause(); } catch (e) { /* egal */ }
      await encodingStoppen();
      if (!P.offen || P.id !== id || nr !== P.startNr) return;
    }
    P.art = art;
    if (art === 'hls') P.hlsVersucht = true;
    else P.direktVersucht = true;
    P.start = ab || 0;
    const t = P.ton[P.tonAktiv];
    v.src = art === 'hls'
      ? jf.hlsUrl(P.id, P.quelle, P.sitzung, t && t.stream ? t.stream.Index : -1)
      : jf.streamUrl(P.id, P.quelle);
    const p = v.play();
    if (p && p.catch) p.catch(function () { /* Autoplay im Browser ggf. gesperrt – OK drücken */ });
  }

  /** Tonspur wechseln: direkt, wenn der Browser umschalten kann, sonst Neustart an derselben Stelle (ggf. über den Pi). */
  function tonWechseln(j) {
    const t = P.ton[j];
    if (!t || j === P.tonAktiv) return;
    if (P.art === 'direkt' && kompatibel(t.stream) && tonSetzen(j)) {
      melde(1);
      return;
    }
    const v = el.video;
    const pos = v.currentTime > 1 ? v.currentTime : P.start;
    P.tonAktiv = j;
    P.hlsVersucht = false;
    P.direktVersucht = false;
    P.meldung = 'Tonspur wird gewechselt …';
    leisteZeigen(0);
    streamStarten(j === P.tonStandard && kompatibel(t.stream) ? 'direkt' : 'hls', pos);
  }

  /** 0 = Start, 1 = Fortschritt, 2 = Stopp */
  function melde(art) {
    if (!P.id || !jf.token) return;
    const v = el.video;
    const ticks = Math.round((v.currentTime || 0) * 10000000);
    const pfad = art === 0 ? '/Sessions/Playing' : art === 1 ? '/Sessions/Playing/Progress' : '/Sessions/Playing/Stopped';
    const body = {
      ItemId: P.id, MediaSourceId: P.quelle, PositionTicks: ticks, IsPaused: !!v.paused, CanSeek: true,
      PlayMethod: P.art === 'hls' ? 'Transcode' : 'DirectPlay', PlaySessionId: P.sitzung
    };
    const ton = P.ton[P.tonAktiv];
    if (ton && ton.stream) body.AudioStreamIndex = ton.stream.Index;
    body.SubtitleStreamIndex = P.uAktiv >= 0 ? P.uAktiv : -1;
    jf.anfrage('POST', pfad, body).catch(function () { /* nicht kritisch */ });
    haWiedergabe(art === 0 ? 'start' : art === 2 ? 'stopp' : 'stand');
  }

  // Home Assistant erfährt, wer was schaut (Automation 84 → sensor.kino_jetzt): für den Verlauf im Dashboard,
  // den Hinweis bei Lukas, wenn jemand etwas startet, und das Abspann-Licht. Stand höchstens jede Minute,
  // Start, Pause/Weiter und Stopp sofort.
  let haLetzte = 0, haPause = null;

  function zweistellig(n) { n = parseInt(n, 10) || 0; return (n < 10 ? '0' : '') + n; }

  function haWiedergabe(art) {
    const e = P.eintrag, v = el.video;
    if (!e || !P.id) return;
    const jetzt = Date.now(), pause = !!v.paused;
    if (art === 'stand' && jetzt - haLetzte < 55000 && pause === haPause) return;
    haLetzte = jetzt;
    haPause = pause;
    const folge = typ(e) === 'Episode';
    let titel = e.Name || '';
    if (folge) titel = (e.SeriesName || '') + ' – S' + zweistellig(e.ParentIndexNumber) + 'E' + zweistellig(e.IndexNumber);
    else if (e.ProductionYear) titel += ' (' + e.ProductionYear + ')';
    const bildId = folge && e.SeriesId ? e.SeriesId : e.Id;
    const dauer = v.duration && isFinite(v.duration) ? v.duration : (e.RunTimeTicks || 0) / 10000000;
    const daten = {
      art: art, wer: PERSON.ha, id: 'jf:' + e.Id, titel: titel, typ: folge ? 'episode' : 'movie',
      serie: folge ? (e.SeriesName || '') : '', pos: Math.round(v.currentTime || 0), dauer: Math.round(dauer || 0),
      status: art === 'stopp' ? 'stopped' : pause ? 'paused' : 'playing',
      bild: SERVER + '/Items/' + bildId + '/Images/Primary?fillHeight=450&quality=90'
    };
    (async function () {
      // Filme mit derselben ID wie im Dashboard melden (alte Plex-ID), damit Verlauf, Bewertungen und Poster passen
      if (!folge) {
        try { await merk.plexLaden(); } catch (x) { /* dann jf:<ID> */ }
        daten.id = merk.plexIdFuer(e) || daten.id;
      }
      await merk.senden(daten);
    })().catch(function () { /* HA nicht erreichbar – nicht schlimm */ });
  }

  // ------------------------------------------------------------------ Film vom Dashboard starten
  // Skript 01g (script.kino_film_abspielen) legt in HA einen Auftrag für diesen Fernseher ab, kino_export schreibt ihn
  // nach /share/kino/auftrag.json: { auftraege: { Eltern|Jonas|Lukas: {id, titel, ts} } }. Die Oberfläche schaut alle
  // 4 Sekunden nach und spielt einen neuen Auftrag einmal ab (gemerkt über ts, auch über einen Neustart der App).

  let auftragZuletzt = null, auftragErster = true, auftragLaeuft = false;
  try { auftragZuletzt = localStorage.getItem('lk_auftrag'); } catch (e) { /* ohne Speicher */ }

  async function auftragPruefen() {
    if (auftragLaeuft || document.hidden || !jf.angemeldet() || ansicht === A.LADEN) return;
    auftragLaeuft = true;
    const erster = auftragErster;
    auftragErster = false;
    try {
      const r = await fetch('../auftrag.json?t=' + Date.now());
      if (!r.ok) return;
      const j = await r.json();
      liveNeu((j && j.laeuft) || {}, Number(j && j.jetzt) || Date.now() / 1000);
      const a = j && j.auftraege && j.auftraege[PERSON.ha];
      if (!a || !a.id || !a.ts) return;
      const kennung = String(a.ts) + '|' + a.id;
      if (kennung === auftragZuletzt) return;
      auftragZuletzt = kennung;
      try { localStorage.setItem('lk_auftrag', kennung); } catch (e) { /* egal */ }
      // Beim ersten Blick nach dem Start (App gerade vom Skript geöffnet) nur, wenn er frisch ist –
      // danach ist jeder neue Auftrag frisch, egal wie die Uhr des Fernsehers geht.
      if (erster && Math.abs(Date.now() / 1000 - Number(a.ts)) > 150) return;
      let id = String(a.id);
      if (id.indexOf('jf:') === 0) id = id.substring(3);
      const f = await jf.film(id);
      if (!f || !f.Id) return;
      if (T.offen) trailerSchliessen();
      if (P.offen) playerSchliessen();
      const lauf = f.RunTimeTicks || 0, pos = position(f);
      abspielen(f, pos > 0 && (!lauf || pos < lauf * 0.95));
    } catch (e) {
      /* kein Auftrag oder HA/Pi nicht erreichbar */
    } finally {
      auftragLaeuft = false;
    }
  }

  function playerSchliessen() {
    if (!P.offen) return;
    if (P.gemeldet && !P.gestoppt) melde(2);
    if (P.art === 'hls') encodingStoppen();
    P.startNr++;
    clearInterval(P.tick);
    clearInterval(P.meldeTick);
    clearTimeout(P.spulTimer);
    const f = P.eintrag;
    const v = el.video;
    const lauf = (f && f.RunTimeTicks ? f.RunTimeTicks / 10000000 : 0) || v.duration || 0;
    const quote = lauf > 0 ? Math.min(1, (v.currentTime || 0) / lauf) : 0;
    P.offen = false;
    P.menue = false;
    P.cues = null;
    try {
      v.pause();
      v.removeAttribute('src');
      v.load();
    } catch (e) { /* egal */ }
    el.untertitel.textContent = '';
    zeichnen();
    nachDemFilm(f, quote);
  }

  function leisteZeigen(ms) {
    P.leisteAn = true;
    P.bisWann = ms <= 0 ? Infinity : Date.now() + ms;
    playerLeisteZeichnen();
  }

  function playerTick() {
    if (!P.offen) return;
    const v = el.video;
    if (P.leisteAn && Date.now() > P.bisWann && !P.menue && P.spulZiel < 0 && !v.paused && !P.meldung) P.leisteAn = false;
    playerLeisteZeichnen();
  }

  function playerLeisteZeichnen() {
    const v = el.video;
    el.pLeiste.classList.toggle('an', P.leisteAn);
    el.player.classList.toggle('leiste-an', P.leisteAn);
    if (!P.leisteAn && !P.menue) return;
    const ges = v.duration && isFinite(v.duration) ? v.duration : 0;
    const pos = P.spulZiel >= 0 ? P.spulZiel : v.currentTime || 0;
    let puffer = 0;
    try {
      for (let i = 0; i < v.buffered.length; i++) {
        if (v.buffered.start(i) <= pos + 1 && v.buffered.end(i) >= pos) puffer = v.buffered.end(i);
      }
    } catch (e) { /* egal */ }
    const anteil = ges > 0 ? begrenzen(pos / ges, 0, 1) : 0;
    el.pPos.style.width = (anteil * 1700) + 'px';
    el.pPuffer.style.width = (ges > 0 ? begrenzen(puffer / ges, 0, 1) * 1700 : 0) + 'px';
    el.pKnubbel.style.left = (anteil * 1700) + 'px';
    el.pKnubbel.classList.toggle('gross', P.spulZiel >= 0);
    el.pZeit.textContent = zeit(pos);
    el.pRest.textContent = ges > 0 ? '−' + zeit(ges - pos) : '';
    if (P.spulZiel >= 0) {
      el.pBlase.textContent = zeit(P.spulZiel);
      el.pBlase.classList.remove('aus');
      const w = el.pBlase.offsetWidth || 160;
      el.pBlase.style.left = begrenzen(110 + anteil * 1700 - w / 2, 110, 1810 - w) + 'px';
    } else {
      el.pBlase.classList.add('aus');
    }
    el.pPause.classList.toggle('aus', !(v.paused && P.gemeldet && !P.menue && P.spulZiel < 0 && !P.meldung));
    el.pMeldung.classList.toggle('aus', !P.meldung);
    el.pMeldung.textContent = P.meldung || '';
    menueZeichnen();
  }

  function spulen(richtung) {
    const v = el.video;
    if (!v.duration || !isFinite(v.duration)) return;
    const jetzt = Date.now();
    if (jetzt - P.letzteSpul > 700) P.spulSchritte = 0;
    P.letzteSpul = jetzt;
    P.spulSchritte++;
    const schritt = P.spulSchritte < 4 ? 10 : P.spulSchritte < 10 ? 30 : P.spulSchritte < 20 ? 60 : 180;
    const basis = P.spulZiel >= 0 ? P.spulZiel : v.currentTime;
    P.spulZiel = begrenzen(basis + richtung * schritt, 0, Math.max(0, v.duration - 2));
    leisteZeigen(3000);
    clearTimeout(P.spulTimer);
    P.spulTimer = setTimeout(spulAusfuehren, 650);
  }

  function spulAusfuehren() {
    clearTimeout(P.spulTimer);
    if (P.spulZiel >= 0) {
      try { el.video.currentTime = P.spulZiel; } catch (e) { /* egal */ }
      setTimeout(function () { melde(1); }, 300);
    }
    P.spulZiel = -1;
    P.spulSchritte = 0;
    leisteZeigen(2500);
  }

  // -------------------------------------------------- Ton und Untertitel

  const SPRACHEN = {
    ger: 'Deutsch', deu: 'Deutsch', de: 'Deutsch', eng: 'Englisch', en: 'Englisch', fre: 'Französisch', fra: 'Französisch',
    fr: 'Französisch', spa: 'Spanisch', es: 'Spanisch', ita: 'Italienisch', it: 'Italienisch', jpn: 'Japanisch', ja: 'Japanisch',
    tur: 'Türkisch', tr: 'Türkisch', rus: 'Russisch', ru: 'Russisch', pol: 'Polnisch', pl: 'Polnisch', por: 'Portugiesisch',
    pt: 'Portugiesisch', nld: 'Niederländisch', dut: 'Niederländisch', nl: 'Niederländisch', swe: 'Schwedisch', dan: 'Dänisch',
    nor: 'Norwegisch', fin: 'Finnisch', kor: 'Koreanisch', chi: 'Chinesisch', zho: 'Chinesisch', hin: 'Hindi', ara: 'Arabisch',
    ces: 'Tschechisch', cze: 'Tschechisch', hun: 'Ungarisch', gre: 'Griechisch', ell: 'Griechisch', ukr: 'Ukrainisch',
    hrv: 'Kroatisch', srp: 'Serbisch', bos: 'Bosnisch', ron: 'Rumänisch', rum: 'Rumänisch', bul: 'Bulgarisch', tha: 'Thailändisch'
  };

  function istDeutsch(s) { const l = String(s.Language || '').toLowerCase(); return l === 'ger' || l === 'deu' || l === 'de'; }

  function spurName(s, audio) {
    const l = String(s.Language || '').toLowerCase();
    let name = SPRACHEN[l] || (l && l !== 'und' ? l.toUpperCase() : (audio ? 'Tonspur' : 'Untertitel'));
    const titel = s.Title || '';
    if (titel && titel.toLowerCase() !== name.toLowerCase() && titel.length < 40) name += ' · ' + titel;
    if (audio) {
      const c = String(s.Codec || '').toLowerCase();
      if (c === 'eac3') name += ' · Dolby Digital+';
      else if (c === 'ac3') name += ' · Dolby Digital';
      else if (c === 'truehd') name += ' · Dolby TrueHD';
      else if (c.indexOf('dts') === 0) name += ' · DTS';
      if (s.Channels >= 6) name += ' ' + (s.Channels === 8 ? '7.1' : '5.1');
    } else if (s.IsForced) {
      name += ' · erzwungen';
    }
    return name;
  }

  function textUntertitel(s) {
    if (s.IsTextSubtitleStream === true) return true;
    if (s.IsTextSubtitleStream === false) return false;
    return /^(srt|subrip|ass|ssa|webvtt|vtt|mov_text|text)$/i.test(s.Codec || '');
  }

  function tonUmschaltbar() {
    const at = el.video.audioTracks;
    return !!(at && at.length > 1);
  }

  function spurenListen() {
    const audio = P.streams.filter(function (s) { return s.Type === 'Audio'; });
    P.ton = audio.map(function (s) { return { name: spurName(s, true), stream: s }; });
    // aktive Spur: die Standardspur der Datei
    P.tonAktiv = -1;
    audio.forEach(function (s, j) { if (s.IsDefault && P.tonAktiv < 0) P.tonAktiv = j; });
    if (P.tonAktiv < 0 && audio.length) P.tonAktiv = 0;
    P.tonStandard = P.tonAktiv;
    const unter = P.streams.filter(function (s) { return s.Type === 'Subtitle' && textUntertitel(s); });
    P.unter = [{ name: 'Aus', stream: null }].concat(unter.map(function (s) { return { name: spurName(s, false), stream: s }; }));
  }

  function spurenStart() {
    const audio = P.streams.filter(function (s) { return s.Type === 'Audio'; });
    // gewünschte Spur (Deutsch bevorzugt, siehe tonWahl) – direkt nur, wenn der Browser umschalten kann
    const at = el.video.audioTracks;
    if (P.art === 'direkt' && at && at.length === audio.length && audio.length > 1) {
      for (let i = 0; i < at.length; i++) if (at[i].enabled) P.tonAktiv = i;
      if (P.tonWunsch >= 0 && P.tonWunsch !== P.tonAktiv) tonSetzen(P.tonWunsch);
    }
    // Untertitel: nur erzwungene deutsche (bzw. erzwungene in der Sprache der Tonspur) automatisch
    const unter = P.streams.filter(function (s) { return s.Type === 'Subtitle' && textUntertitel(s); });
    const tonSprache = String(((P.ton[P.tonAktiv] || {}).stream || {}).Language || 'ger').toLowerCase();
    let auto = null;
    unter.forEach(function (s) {
      if (auto || !s.IsForced) return;
      const l = String(s.Language || '').toLowerCase();
      if (istDeutsch(s) || l === tonSprache) auto = s;
    });
    if (auto) untertitelLaden(auto);
  }

  function tonSetzen(j) {
    const at = el.video.audioTracks;
    if (!at || at.length <= j) return false;
    for (let i = 0; i < at.length; i++) at[i].enabled = i === j;
    P.tonAktiv = j;
    return true;
  }

  async function untertitelLaden(s) {
    if (!s) {
      P.cues = null;
      P.uAktiv = -1;
      el.untertitel.textContent = '';
      melde(1);
      return;
    }
    const id = P.id;
    P.uAktiv = s.Index;
    try {
      const t = await jf.anfrage('GET', '/Videos/' + P.id + '/' + P.quelle + '/Subtitles/' + s.Index + '/0/Stream.vtt', undefined, true);
      if (P.id !== id || P.uAktiv !== s.Index) return;
      P.cues = vttLesen(t);
      melde(1);
    } catch (e) {
      if (P.id === id) {
        P.meldung = 'Untertitel ließen sich nicht laden';
        leisteZeigen(2500);
        setTimeout(function () { P.meldung = null; }, 2500);
      }
    }
  }

  function zeitWert(s) {
    const t = s.replace(',', '.').split(':').map(parseFloat);
    return t.length === 3 ? t[0] * 3600 + t[1] * 60 + t[2] : t.length === 2 ? t[0] * 60 + t[1] : t[0];
  }

  function vttLesen(text) {
    const cues = [];
    String(text).replace(/\r/g, '').split(/\n\s*\n/).forEach(function (b) {
      const z = b.split('\n');
      let i = -1;
      for (let k = 0; k < z.length; k++) if (z[k].indexOf('-->') >= 0) { i = k; break; }
      if (i < 0) return;
      const m = z[i].match(/([\d:.,]+)\s*-->\s*([\d:.,]+)/);
      if (!m) return;
      const t = z.slice(i + 1).join('\n').replace(/<[^>]+>/g, '').replace(/&amp;/g, '&').replace(/&lt;/g, '<')
        .replace(/&gt;/g, '>').replace(/&nbsp;/g, ' ').trim();
      if (t) cues.push({ a: zeitWert(m[1]), b: zeitWert(m[2]), t: t });
    });
    cues.sort(function (x, y) { return x.a - y.a; });
    return cues;
  }

  let untertitelText = '';

  function untertitelSchleife() {
    if (!P.offen) return;
    let t = '';
    if (P.cues) {
      const ct = el.video.currentTime;
      const teile = [];
      for (let i = 0; i < P.cues.length; i++) {
        const c = P.cues[i];
        if (c.a > ct) break;
        if (ct < c.b) teile.push(c.t);
      }
      t = teile.join('\n');
    }
    if (t !== untertitelText) {
      untertitelText = t;
      el.untertitel.textContent = t;
    }
    requestAnimationFrame(untertitelSchleife);
  }

  function menueAuf() {
    P.menue = true;
    P.spalte = 0;
    P.zeile = Math.max(0, P.tonAktiv);
    leisteZeigen(0);
  }

  function menueZeichnen() {
    const m = el.pMenue;
    m.classList.toggle('aus', !P.menue);
    if (!P.menue) return;
    const n = Math.max(P.ton.length, P.unter.length, 1);
    const sichtbar = Math.min(n, 9);
    m.style.height = (150 + sichtbar * 64 + 40) + 'px';
    m.innerHTML = '';
    [P.ton, P.unter].forEach(function (liste, sp) {
      const s = div('p-spalte' + (sp === P.spalte ? ' aktiv' : ''));
      s.style.left = (sp * 330) + 'px';
      const h = document.createElement('h3');
      h.textContent = sp === 0 ? 'Ton' : 'Untertitel';
      s.appendChild(h);
      const start = sp === P.spalte ? Math.max(0, Math.min(P.zeile - 4, liste.length - 9)) : 0;
      if (!liste.length) {
        const e = div('p-eintrag', sp === 0 ? 'Standard' : 'Keine');
        e.style.top = '100px';
        s.appendChild(e);
      }
      for (let i = start; i < Math.min(liste.length, start + 9); i++) {
        const x = liste[i];
        const an = sp === 0 ? i === P.tonAktiv : (x.stream ? x.stream.Index === P.uAktiv : P.uAktiv < 0);
        const e = div('p-eintrag' + (an ? ' an' : '') + (sp === P.spalte && i === P.zeile ? ' fokus' : ''),
          (an ? '✓ ' : '    ') + x.name);
        e.style.top = (100 + (i - start) * 64) + 'px';
        s.appendChild(e);
      }
      m.appendChild(s);
    });
    if (P.ton.length > 1 && !tonUmschaltbar()) {
      m.appendChild(div('p-hinweis', 'Andere Tonspuren laufen über den Pi – Start dauert ein paar Sekunden.'));
    }
  }

  function menueTaste(k) {
    const liste = P.spalte === 0 ? P.ton : P.unter;
    if (k === TASTE.HOCH) P.zeile = Math.max(0, P.zeile - 1);
    else if (k === TASTE.RUNTER) P.zeile = Math.min(Math.max(0, liste.length - 1), P.zeile + 1);
    else if (k === TASTE.LINKS || k === TASTE.RECHTS) {
      P.spalte = 1 - P.spalte;
      const l2 = P.spalte === 0 ? P.ton : P.unter;
      P.zeile = 0;
      l2.forEach(function (x, i) {
        const an = P.spalte === 0 ? i === P.tonAktiv : (x.stream ? x.stream.Index === P.uAktiv : P.uAktiv < 0);
        if (an) P.zeile = i;
      });
    } else if (k === TASTE.OK) {
      const x = liste[P.zeile];
      if (x) {
        if (P.spalte === 0) {
          tonWechseln(P.zeile);
        } else {
          untertitelLaden(x.stream);
        }
      }
      P.menue = false;
      leisteZeigen(2500);
      return true;
    } else if (k === TASTE.ZURUECK) {
      P.menue = false;
      leisteZeigen(1500);
      return true;
    } else {
      return false;
    }
    playerLeisteZeichnen();
    return true;
  }

  // ------------------------------------------------------------------ Trailer-Player (YouTube im eigenen Vollbild)

  const T = { offen: false, player: null, tick: 0, bis: 0, an: false, meldung: null, zeitZiel: -1 };
  let ytBereit = null;

  function ytLaden() {
    if (ytBereit) return ytBereit;
    ytBereit = new Promise(function (ok, nein) {
      if (window.YT && window.YT.Player) {
        ok();
        return;
      }
      const vorher = window.onYouTubeIframeAPIReady;
      window.onYouTubeIframeAPIReady = function () {
        if (vorher) try { vorher(); } catch (e) { /* egal */ }
        ok();
      };
      const sc = document.createElement('script');
      sc.src = 'https://www.youtube.com/iframe_api';
      sc.onerror = function () {
        ytBereit = null;
        nein(new Error('YouTube nicht erreichbar'));
      };
      document.head.appendChild(sc);
      setTimeout(function () { nein(new Error('YouTube antwortet nicht')); }, 15000);
    });
    return ytBereit;
  }

  async function trailerAbspielen(tr, titel) {
    T.offen = true;
    T.meldung = 'Trailer wird geladen …';
    T.zeitZiel = -1;
    T.utZ = 0;
    el.tTitel.textContent = titel;
    el.tBox.innerHTML = '';
    trailerLeiste(0);
    zeichnen();
    try {
      await ytLaden();
    } catch (e) {
      T.meldung = 'YouTube ist gerade nicht erreichbar';
      trailerLeiste(0);
      setTimeout(trailerSchliessen, 3000);
      return;
    }
    if (!T.offen) return;
    const ziel = document.createElement('div');
    ziel.id = 'yt-ziel';
    el.tBox.appendChild(ziel);
    T.player = new window.YT.Player('yt-ziel', {
      width: 1920,
      height: 1080,
      videoId: tr.yt,
      playerVars: {
        autoplay: 1, controls: 0, disablekb: 1, fs: 0, rel: 0, iv_load_policy: 3, modestbranding: 1,
        playsinline: 1, hl: 'de', cc_load_policy: 0, cc_lang_pref: 'xx', origin: location.origin
      },
      events: {
        onApiChange: function () { trailerOhneUntertitel(); },
        onReady: function (ev) {
          trailerOhneUntertitel();
          try {
            const f = ev.target.getIframe();
            f.setAttribute('tabindex', '-1');
            f.style.pointerEvents = 'none';
          } catch (e) { /* egal */ }
          ev.target.playVideo();
          T.meldung = null;
          trailerLeiste(3000);
          window.focus();
        },
        onStateChange: function (ev) {
          trailerOhneUntertitel();
          if (ev.data === 0) trailerSchliessen();           // zu Ende
          else if (ev.data === 1) {
            T.meldung = null;
            trailerLeiste(2500);
          } else if (ev.data === 2) trailerLeiste(0);       // Pause
          window.focus();
        },
        onError: function () {
          T.meldung = 'Dieser Trailer lässt sich hier leider nicht abspielen';
          trailerLeiste(0);
          setTimeout(trailerSchliessen, 3500);
        }
      }
    });
    clearInterval(T.tick);
    T.tick = setInterval(trailerTick, 250);
  }

  // Untertitel immer aus (Wunsch Lukas 03.11.2026): cc_load_policy allein reicht nicht, YouTube blendet bei
  // fremdsprachigen Trailern sonst automatisch Untertitel ein – darum das Untertitel-Modul jedes Mal entladen.
  function trailerOhneUntertitel() {
    try {
      if (!T.player || !T.player.unloadModule) return;
      T.player.unloadModule('captions');
      T.player.unloadModule('cc');
      if (T.player.setOption) T.player.setOption('captions', 'track', {});
    } catch (e) { /* egal */ }
  }

  function trailerSchliessen() {
    if (!T.offen) return;
    T.offen = false;
    clearInterval(T.tick);
    try { if (T.player) T.player.destroy(); } catch (e) { /* egal */ }
    T.player = null;
    el.tBox.innerHTML = '';
    zeichnen();
    window.focus();
  }

  function trailerLeiste(ms) {
    T.an = true;
    T.bis = ms <= 0 ? Infinity : Date.now() + ms;
    trailerZeichnen();
  }

  function trailerZustand() {
    try { return T.player && T.player.getPlayerState ? T.player.getPlayerState() : -1; } catch (e) { return -1; }
  }

  function trailerTick() {
    if (!T.offen) return;
    T.utZ = (T.utZ || 0) + 1;
    if (T.utZ <= 40 && T.utZ % 4 === 0) trailerOhneUntertitel();   // die ersten 10 Sekunden immer wieder
    if (T.an && Date.now() > T.bis && trailerZustand() === 1 && !T.meldung) T.an = false;
    trailerZeichnen();
  }

  function trailerZeichnen() {
    el.tLeiste.classList.toggle('an', T.an);
    let pos = 0, ges = 0;
    try {
      if (T.player && T.player.getDuration) {
        ges = T.player.getDuration() || 0;
        pos = T.zeitZiel >= 0 ? T.zeitZiel : T.player.getCurrentTime() || 0;
      }
    } catch (e) { /* noch nicht bereit */ }
    const anteil = ges > 0 ? begrenzen(pos / ges, 0, 1) : 0;
    el.tPos.style.width = (anteil * 1700) + 'px';
    el.tKnubbel.style.left = (anteil * 1700) + 'px';
    el.tZeit.textContent = ges > 0 ? zeit(pos) : '';
    el.tRest.textContent = ges > 0 ? '−' + zeit(ges - pos) : '';
    el.tPause.classList.toggle('aus', !(trailerZustand() === 2 && !T.meldung));
    el.tMeldung.classList.toggle('aus', !T.meldung);
    el.tMeldung.textContent = T.meldung || '';
  }

  function trailerTaste(k) {
    const p = T.player;
    if (k === TASTE.ZURUECK || k === MEDIEN.STOP) {
      trailerSchliessen();
      return;
    }
    if (!p || !p.getPlayerState) return;
    try {
      if (k === TASTE.OK || k === MEDIEN.PLAYPAUSE) {
        if (p.getPlayerState() === 1) p.pauseVideo();
        else p.playVideo();
      } else if (k === MEDIEN.PLAY) p.playVideo();
      else if (k === MEDIEN.PAUSE) p.pauseVideo();
      else if (k === TASTE.LINKS || k === TASTE.RECHTS || k === MEDIEN.RUECK || k === MEDIEN.VOR) {
        const r = k === TASTE.LINKS || k === MEDIEN.RUECK ? -10 : 10;
        const ges = p.getDuration() || 0;
        const ziel = begrenzen((T.zeitZiel >= 0 ? T.zeitZiel : p.getCurrentTime()) + r, 0, Math.max(0, ges - 1));
        T.zeitZiel = ziel;
        p.seekTo(ziel, true);
        setTimeout(function () { T.zeitZiel = -1; }, 800);
      }
    } catch (e) { /* Player noch nicht bereit */ }
    trailerLeiste(3000);
  }

  // ------------------------------------------------------------------ kurzer Hinweis unten

  let hinweisTimer = 0;

  function hinweis(text) {
    el.hinweis.textContent = text;
    el.hinweis.classList.remove('aus');
    clearTimeout(hinweisTimer);
    hinweisTimer = setTimeout(function () { el.hinweis.classList.add('aus'); }, 2200);
  }

  // ------------------------------------------------------------------ Tasten

  const TASTE = { LINKS: 37, HOCH: 38, RECHTS: 39, RUNTER: 40, OK: 13, ZURUECK: 461 };
  const MEDIEN = { PLAY: 415, PAUSE: 19, STOP: 413, VOR: 417, RUECK: 412, PLAYPAUSE: 179 };
  let letzteTaste = 0, letzteZeit = 0, wiederholung = 0, letztesOk = 0, letzterKlick = 0, okUnten = 0;

  function beenden() {
    if (window.top !== window) {
      try { window.top.postMessage({ type: 'AppHost.exit' }, '*'); } catch (e) { /* egal */ }
    }
  }

  document.addEventListener('keydown', function (ev) {
    let k = ev.keyCode;
    const jetzt = Date.now();
    wiederholung = (k === letzteTaste && (ev.repeat || jetzt - letzteZeit < 180)) ? wiederholung + 1 : 0;
    letzteTaste = k;
    letzteZeit = jetzt;

    // Tastatur tippt auch in die Musik-Suche
    if (window.LukasMusik && window.LukasMusik.sucheOffen()) {
      const z = ev.key;
      if (k === 8 || (z && z.length === 1 && /[a-z0-9äöüß \-.]/i.test(z) && !ev.ctrlKey && !ev.metaKey && !ev.altKey)) {
        window.LukasMusik.tippen(k === 8 ? '⌫' : z === ' ' ? '␣' : z.toLowerCase());
        ev.preventDefault();
        return;
      }
    }

    // Tastatur (PC, Handy-App) tippt direkt in die Suche
    if (ansicht === A.SUCHE && !leiste && !P.offen) {
      if (k === 8) {
        okGehalten = !!ev.repeat;
        loeschen();
        ev.preventDefault();
        return;
      }
      const z = ev.key;
      okGehalten = false;
      if (z && z.length === 1 && /[a-z0-9äöüß \-.]/i.test(z) && !ev.ctrlKey && !ev.metaKey && !ev.altKey) {
        tippen(z.toLowerCase());
        ev.preventDefault();
        return;
      }
    }
    if (k === 27 || k === 8 || k === 10009) k = TASTE.ZURUECK;
    if (k === 32 && !(ansicht === A.SUCHE && !leiste)) k = TASTE.OK;
    if (k === TASTE.OK) {
      if (jetzt - letzterKlick < 450) { ev.preventDefault(); return; }   // Klick kam schon (Magic Remote schickt beides)
      letztesOk = jetzt;
      okGehalten = !!ev.repeat || (okUnten > 0 && jetzt - okUnten < 400);
      okUnten = jetzt;
    }

    const bekannt = [TASTE.LINKS, TASTE.HOCH, TASTE.RECHTS, TASTE.RUNTER, TASTE.OK, TASTE.ZURUECK,
      MEDIEN.PLAY, MEDIEN.PAUSE, MEDIEN.STOP, MEDIEN.VOR, MEDIEN.RUECK, MEDIEN.PLAYPAUSE].indexOf(k) >= 0;
    if (!bekannt) return;
    ev.preventDefault();
    ev.stopPropagation();

    if (window.LukasMusik && window.LukasMusik.offen()) return musikTaste(k);
    if (T.offen) return trailerTaste(k);
    if (P.offen) return playerTaste(k);
    if (B.offen) return bewertenTaste(k);
    if (leiste) return leisteTaste(k);
    switch (ansicht) {
      case A.ANMELDEN:
      case A.LADEN:
        if (k === TASTE.ZURUECK) beenden();
        return;
      case A.FEHLER:
        if (k === TASTE.ZURUECK) beenden();
        else if (k === TASTE.OK) {
          if (jf.angemeldet()) laden();
          else anmelden();
        }
        return;
      case A.DETAIL: return detailTaste(k);
      case A.SUCHE: return sucheTaste(k);
      case A.FOTO: return fotoTaste(k);
      default: return listeTaste(k);
    }
  }, true);

  document.addEventListener('keyup', function (ev) {
    if (ev.keyCode !== TASTE.OK && ev.keyCode !== 8 && ev.keyCode !== 32) return;
    okUnten = 0;
    okGehalten = false;
  }, true);

  function leisteTaste(k) {
    if (k === TASTE.ZURUECK || k === TASTE.RECHTS) leisteZu();
    else if (k === TASTE.HOCH) leistePos = Math.max(0, leistePos - 1);
    else if (k === TASTE.RUNTER) leistePos = Math.min(LEISTE.length - 1, leistePos + 1);
    else if (k === TASTE.OK) leisteWaehlen(leistePos);
    zeichnen();
  }

  function listeTaste(k) {
    const r = aktuelle();
    if (k === TASTE.ZURUECK) {
      if (stapel.length) {
        seite = stapel.pop();
        fokusGeaendert();
      } else if (seite.akt > 0 || (r && r.fokus > 0)) {
        if (r) r.fokus = 0;
        seite.akt = 0;
        const erste = aktuelle();
        if (erste) erste.fokus = 0;
        fokusGeaendert();
      } else if (bereich !== 'filme') {
        bereichOeffnen('filme');
      } else {
        beenden();
      }
      return;
    }
    if (!r) {
      if (k === TASTE.LINKS) leisteAuf();
      return;
    }
    if (seite.raster) return wandTaste(k, r);
    switch (k) {
      case TASTE.LINKS:
        if (r.fokus > 0) {
          r.fokus -= wiederholung > 6 ? Math.min(r.fokus, 3) : 1;
          fokusGeaendert();
        } else if (wiederholung === 0) {
          leisteAuf();
        }
        return;
      case TASTE.RECHTS:
        if (r.fokus < r.eintraege.length - 1) {
          r.fokus = Math.min(r.eintraege.length - 1, r.fokus + (wiederholung > 6 ? 3 : 1));
          fokusGeaendert();
        }
        return;
      case TASTE.HOCH:
        if (seite.akt > 0) {
          seite.akt--;
          nachladen();
          fokusGeaendert();
        }
        return;
      case TASTE.RUNTER:
        if (seite.akt < seite.reihen.length - 1) {
          seite.akt++;
          nachladen();
          fokusGeaendert();
        }
        return;
      case MEDIEN.PLAY:
      case MEDIEN.PLAYPAUSE: {
        const f = fokusEintrag();
        if (abspielbar(f)) abspielen(f, true);
        return;
      }
      case TASTE.OK:
        oeffnen(fokusEintrag(), A.LISTE);
        return;
      default:
    }
  }

  function detailTaste(k) {
    const f = detailEintrag;
    if (k === TASTE.ZURUECK && detailStapel.length) {
      // aus einem Film von „Passt dazu“ zurück zum vorherigen Film, der Fokus steht wieder auf derselben Kachel
      const v = detailStapel.pop();
      filmZeigen(v.film);
      detailDazuFokus = Math.max(0, Math.min(v.platz, detailDazu.length - 1));
      detailUnten = detailDazu.length > 0;
      zeichnen();
      return;
    }
    if (detailNeu && k === TASTE.RUNTER) {
      if (detailDazu.length) detailUnten = true;
      zeichnen();
      return;
    }
    if (detailNeu && k === TASTE.HOCH) {
      detailUnten = false;
      zeichnen();
      return;
    }
    if (detailNeu && detailUnten && (k === TASTE.LINKS || k === TASTE.RECHTS)) {
      detailDazuFokus = Math.max(0, Math.min(detailDazu.length - 1, detailDazuFokus + (k === TASTE.RECHTS ? 1 : -1)));
      zeichnen();
      return;
    }
    if (detailNeu && detailUnten && k === TASTE.OK) {
      dazuOeffnen(detailDazuFokus);
      return;
    }
    if (k === TASTE.ZURUECK) {
      ansicht = detailZurueck;
      detailEintrag = null;
      detailTrailer = null;
      if (gesUngesehen.length) gesehenSeitenAufraeumen();
      fokusGeaendert();
      return;
    }
    if (k === TASTE.LINKS) detailKnopf = Math.max(0, detailKnopf - 1);
    else if (k === TASTE.RECHTS) detailKnopf = Math.min(detailKnoepfe.length - 1, detailKnopf + 1);
    else if (k === TASTE.OK) {
      knopfAusfuehren(detailKnoepfe[detailKnopf]);
      return;
    } else if ((k === MEDIEN.PLAY || k === MEDIEN.PLAYPAUSE) && f && abspielbar(f)) {
      abspielen(f, true);
      return;
    }
    zeichnen();
  }

  /** Film aus „Passt dazu“ öffnen; Zurück führt wieder hierher. */
  function dazuOeffnen(i) {
    if (!detailDazu[i]) return;
    detailStapel.push({ film: detailEintrag, platz: i });
    filmZeigen(detailDazu[i]);
  }

  function sucheTaste(k) {
    if (k === TASTE.ZURUECK) {
      ansicht = sucheZurueck;
      fokusGeaendert();
      return;
    }
    if (inVorschlag) {
      if (k === TASTE.LINKS) {
        if (vorschlagFokus > 0) vorschlagFokus--;
        else {
          inVorschlag = false;
          tasteSpalte = 5;
        }
      } else if (k === TASTE.RECHTS) {
        if (vorschlagFokus < vorschlaege.length - 1) vorschlagFokus++;
      } else if (k === TASTE.RUNTER) {
        if (treffer.length) {
          inVorschlag = false;
          inTreffern = true;
          trefferFokus = Math.min(trefferFokus, Math.min(SUCH_SPALTEN, treffer.length) - 1);
          fokusGeaendert();
          return;
        }
      } else if (k === TASTE.OK && !okGehalten && vorschlagFokus < vorschlaege.length) {
        vorschlagNehmen(vorschlaege[vorschlagFokus]);
        return;
      }
      zeichnen();
      return;
    }
    if (inTreffern) {
      const sp = trefferFokus % SUCH_SPALTEN;
      if (k === TASTE.LINKS) {
        if (sp === 0) {
          inTreffern = false;
          tasteSpalte = 5;
        } else trefferFokus--;
      } else if (k === TASTE.RECHTS) {
        if (sp < SUCH_SPALTEN - 1 && trefferFokus < treffer.length - 1) trefferFokus++;
      } else if (k === TASTE.HOCH) {
        if (trefferFokus >= SUCH_SPALTEN) trefferFokus -= SUCH_SPALTEN;
        else if (vorschlaege.length) {
          inTreffern = false;
          inVorschlag = true;
          vorschlagFokus = 0;
        }
      } else if (k === TASTE.RUNTER) {
        if (trefferFokus + SUCH_SPALTEN < treffer.length) trefferFokus += SUCH_SPALTEN;
        else if (Math.floor(trefferFokus / SUCH_SPALTEN) < Math.floor((treffer.length - 1) / SUCH_SPALTEN)) trefferFokus = treffer.length - 1;
      } else if (k === TASTE.OK || k === MEDIEN.PLAY || k === MEDIEN.PLAYPAUSE) {
        const e = treffer[trefferFokus];
        if (e && !(k === TASTE.OK && okGehalten)) {
          if (k !== TASTE.OK && abspielbar(e)) abspielen(e, true);
          else oeffnen(e, A.SUCHE);
        }
        return;
      }
      fokusGeaendert();
      return;
    }
    const zeilen = TASTEN.length + 1;
    if (k === TASTE.LINKS) {
      if (tasteZeile === 0) {
        if (tasteSpalte >= 2) tasteSpalte -= 2;
        else leisteAuf();
      } else if (tasteSpalte > 0) tasteSpalte--;
      else leisteAuf();
    } else if (k === TASTE.RECHTS) {
      if (tasteZeile === 0 && tasteSpalte < 4) tasteSpalte += 2;
      else if (tasteZeile > 0 && tasteSpalte < 5) tasteSpalte++;
      else if (tasteZeile <= 1 && vorschlaege.length) {
        // oben rechts hinaus: zu den Vorschlägen, weiter unten direkt zu den Filmen
        inVorschlag = true;
        vorschlagFokus = 0;
      } else if (treffer.length) {
        inTreffern = true;
        const zeile = Math.floor(Math.max(0, tasteZeile - 1) / 3);
        trefferFokus = Math.min(treffer.length - 1, zeile * SUCH_SPALTEN);
        fokusGeaendert();
        return;
      }
    } else if (k === TASTE.HOCH) {
      if (tasteZeile > 0) tasteZeile--;
    } else if (k === TASTE.RUNTER) {
      if (tasteZeile < zeilen - 1) tasteZeile++;
    } else if (k === TASTE.OK) {
      if (tasteZeile === 0) {
        if (tasteSpalte < 2) tippen(' ');
        else if (tasteSpalte < 4) loeschen();
        else allesLoeschen();
      } else {
        tippen(TASTEN[tasteZeile - 1][tasteSpalte]);
      }
      return;
    }
    zeichnen();
  }

  function fotoTaste(k) {
    if (k === TASTE.ZURUECK) {
      fotoSchliessen();
      return;
    }
    if (k === TASTE.LINKS) {
      if (fotoIdx > 0) {
        fotoIdx--;
        fotoLaden();
      }
    } else if (k === TASTE.RECHTS) {
      if (fotoIdx < fotos.length - 1) {
        fotoIdx++;
        fotoLaden();
      }
    } else if (k === TASTE.HOCH || k === TASTE.RUNTER) {
      fotoInfoAn = !fotoInfoAn;
      clearTimeout(fotoInfoTimer);
    } else if (fotos.length) {
      const e = fotos[fotoIdx];
      if (typ(e) === 'Video') {
        abspielen(e, false);
        return;
      }
      if (k === TASTE.OK || k === MEDIEN.PLAY || k === MEDIEN.PLAYPAUSE) {
        diashow = !diashow;
        clearTimeout(diaTimer);
        if (diashow) diaTimer = setTimeout(diaWeiter, 5000);
        fotoInfoZeigen(1800);
      }
    }
    zeichnen();
  }

  function playerTaste(k) {
    const v = el.video;
    if (P.menue && menueTaste(k)) return;
    switch (k) {
      case TASTE.OK:
      case MEDIEN.PLAYPAUSE:
        if (P.spulZiel >= 0) {
          spulAusfuehren();
          return;
        }
        if (P.meldung && !v.getAttribute('src')) return;
        if (v.paused) v.play().catch(function () {});
        else v.pause();
        return;
      case MEDIEN.PLAY:
        v.play().catch(function () {});
        return;
      case MEDIEN.PAUSE:
        v.pause();
        return;
      case TASTE.LINKS:
      case MEDIEN.RUECK:
        spulen(-1);
        return;
      case TASTE.RECHTS:
      case MEDIEN.VOR:
        spulen(1);
        return;
      case TASTE.HOCH:
      case TASTE.RUNTER:
        menueAuf();
        return;
      case TASTE.ZURUECK:
        if (P.spulZiel >= 0) {
          clearTimeout(P.spulTimer);
          P.spulZiel = -1;
          P.spulSchritte = 0;
          playerLeisteZeichnen();
          return;
        }
        playerSchliessen();
        return;
      case MEDIEN.STOP:
        playerSchliessen();
        return;
      default:
    }
  }

  // ------------------------------------------------------------------ Magic-Remote-Zeiger und Maus

  function buehnenPunkt(ev) {
    return { x: (ev.clientX - el.versatzX) / el.skala, y: (ev.clientY - el.versatzY) / el.skala };
  }

  document.addEventListener('click', function (ev) {
    if (Date.now() - letztesOk < 450) return; // OK-Taste der Fernbedienung löst manchmal zusätzlich einen Klick aus
    letzterKlick = Date.now();
    window.focus();
    let t = ev.target;
    while (t && t !== document.body && !(t._reihe || t._treffer != null || t._taste || t._vorschlag != null || t._leiste != null || t._knopf != null || t._dazu != null)) {
      t = t.parentNode;
    }
    if (T.offen) {
      trailerTaste(TASTE.OK);
      return;
    }
    if (P.offen) {
      if (P.menue) return;
      const v = el.video;
      if (v.paused) v.play().catch(function () {});
      else v.pause();
      return;
    }
    if (B.offen) {
      if (B.danke) bewertenSchliessen();
      return;
    }
    if (!t || t === document.body) {
      if (ansicht === A.FEHLER) {
        if (jf.angemeldet()) laden();
        else anmelden();
      } else if (ansicht === A.FOTO) {
        fotoTaste(TASTE.OK);
      } else if (leiste) {
        leisteZu();
      }
      return;
    }
    if (t._leiste != null) {
      leisteWaehlen(t._leiste);
      return;
    }
    if (t._knopf != null && ansicht === A.DETAIL) {
      detailKnopf = t._knopf;
      knopfAusfuehren(detailKnoepfe[detailKnopf]);
      return;
    }
    if (t._dazu != null && ansicht === A.DETAIL) {
      dazuOeffnen(t._dazu);
      return;
    }
    if (t._vorschlag != null && ansicht === A.SUCHE) {
      vorschlagNehmen(vorschlaege[t._vorschlag]);
      return;
    }
    if (t._taste && ansicht === A.SUCHE) {
      okGehalten = false;
      inTreffern = false;
      inVorschlag = false;
      tasteZeile = t._taste[0];
      tasteSpalte = t._taste[1];
      sucheTaste(TASTE.OK);
      return;
    }
    if (t._treffer != null && ansicht === A.SUCHE) {
      inTreffern = true;
      inVorschlag = false;
      trefferFokus = t._treffer;
      oeffnen(treffer[trefferFokus], A.SUCHE);
      return;
    }
    if (t._reihe && (ansicht === A.LISTE)) {
      const i = seite.reihen.indexOf(t._reihe);
      if (i < 0) return;
      seite.akt = i;
      t._reihe.fokus = t._index;
      nachladen();
      oeffnen(t._reihe.eintraege[t._index], A.LISTE);
    } else if (ansicht === A.DETAIL) {
      detailTaste(TASTE.ZURUECK);
    }
  });

  document.addEventListener('mousemove', function (ev) {
    if (T.offen) {
      trailerLeiste(2500);
      return;
    }
    if (P.offen) {
      leisteZeigen(2500);
      return;
    }
    if (ansicht !== A.LISTE && ansicht !== A.SUCHE) return;
    const p = buehnenPunkt(ev);
    if (!leiste && p.x < 40) leisteAuf(true);
    else if (leiste && leisteMaus && p.x > 520) leisteZu();
    else if (leiste && p.x < 460) {
      let i = -1, best = 1e9;
      for (let k = 0; k < LEISTE.length; k++) {
        const d = Math.abs(p.y - (40 + leisteTop(k) + 40));
        if (d < best) { best = d; i = k; }
      }
      if (best > 60) i = -1;
      if (i >= 0 && i < LEISTE.length && i !== leistePos) {
        leistePos = i;
        zeichnen();
      }
    }
  });

  let radZeit = 0;
  document.addEventListener('wheel', function (ev) {
    const jetzt = Date.now();
    if (jetzt - radZeit < 220 || P.offen || leiste) return;
    radZeit = jetzt;
    if (ansicht === A.LISTE) listeTaste(ev.deltaY > 0 ? TASTE.RUNTER : TASTE.HOCH);
    else if (ansicht === A.FOTO) fotoTaste(ev.deltaY > 0 ? TASTE.RECHTS : TASTE.LINKS);
  }, { passive: true });

  // App in den Hintergrund (andere App, Fernseher aus): Film anhalten und melden
  document.addEventListener('visibilitychange', function () {
    if (document.hidden) auftragErster = true; // nach dem Zurückkommen nur frische Aufträge
    else setTimeout(auftragPruefen, 300);
    if (document.hidden && T.offen) trailerSchliessen();
    if (document.hidden && P.offen) {
      el.video.pause();
      melde(1);
    }
  });
  window.addEventListener('pagehide', function () { if (P.offen && P.gemeldet) melde(2); });

  // ------------------------------------------------------------------ Eigenes Jellyfin-Konto je Fernseher
  // (04.11.2026, Konto B) Eltern- und Jonas-Fernseher nutzen ihr eigenes Jellyfin-Konto (Eltern bzw. Jonas,
  // ohne Passwort), damit Weiterschauen und Favoriten zu ihren Handys (Moonfin) passen. Ist ein Fernseher noch
  // als jemand anderes angemeldet, meldet er sich einmal um. Klappt das nicht, bleibt alles wie vorher.
  async function kontoPruefen() {
    if (PERSON.schluessel === 'lukas') return;
    const soll = String(PERSON.name).toLowerCase();
    let alt = null;
    if (jf.angemeldet()) {
      try {
        const ich = await jf.anfrage('GET', '/Users/Me');
        if (String((ich || {}).Name || '').toLowerCase() === soll) return;
        alt = { token: jf.token, benutzer: jf.benutzer };
      } catch (e) {
        if (jf.angemeldet()) return;   // Netz- oder Serverfehler: nichts anfassen
      }
    }
    const merkToken = jf.token, merkBenutzer = jf.benutzer;
    jf.token = null;
    try {
      const a = await jf.anfrage('POST', '/Users/AuthenticateByName', { Username: PERSON.name, Pw: '' });
      if (a) {
        if (a.AccessToken) {
          if (a.User) {
            jf.token = a.AccessToken;
            jf.benutzer = a.User.Id;
            speicherSetzen('lk_token', jf.token);
            speicherSetzen('lk_user', jf.benutzer);
            return;
          }
        }
      }
    } catch (e) { /* kein passendes Konto ohne Passwort: alter Stand bleibt */ }
    if (alt) {
      jf.token = alt.token;
      jf.benutzer = alt.benutzer;
    } else {
      jf.token = merkToken;
      jf.benutzer = merkBenutzer;
    }
  }

  // ------------------------------------------------------------------ Vorab laden (16.11.2026)
  // Das Start-Intro gibt es seit 16.11.2026 nicht mehr (Wunsch Lukas: nervt auf Dauer, lauter Ton).
  // Alles, was die Startseite braucht, wird sofort gleichzeitig angefragt - siehe vorab oben bei Jellyfin.

  function vorabStarten() {
    if (!jf.angemeldet()) return;
    const still = function () { /* Fehler behandelt der normale Ablauf */ };
    ['bewertungen.json', 'plexfilme.json'].forEach(function (name) {
      vorab.datei[name] = {
        zeit: Date.now(),
        p: fetch(`../${name}?t=${Date.now()}`).then(function (r) { return r.ok ? r.json() : null; }).catch(function () { return null; })
      };
    });
    vorab.an = true;
    try {
      [jf.bibliotheken(), jf.weiterschauen(), jf.neu(), jf.sammlungen()].forEach(function (p) { p.catch(still); });
    } catch (e) {
      /* dann eben ohne Vorab */
    }
    vorab.an = false;
    filmIndexLaden();
  }

  // ------------------------------------------------------------------ neue Fassung von selbst übernehmen (seit 23.12.2026)
  // Die App bleibt auf dem Fernseher oft tagelang im Speicher und liefe dann mit altem Stand weiter. Kommt sie wieder nach
  // vorn (oder tut sich lange nichts) und liegt auf dem Pi inzwischen eine neue app.js oder app.css, lädt sie sich einmal
  // neu – nie, während ein Film, ein Trailer oder Musik läuft oder gerade ein Auftrag aus Home Assistant kommt.

  let fassung = '', tasteZuletzt = Date.now();

  function fassungHolen() {
    return Promise.all(['app.js', 'app.css'].map(function (d) {
      return fetch(d, { method: 'HEAD', cache: 'no-store' }).then(function (r) {
        return r.ok ? String(r.headers.get('ETag') || r.headers.get('Last-Modified') || '') : '';
      });
    })).then(function (l) { return l[0] && l[1] ? l.join('|') : ''; }, function () { return ''; });
  }

  function fassungPruefen() {
    const stoert = function () { return document.hidden || P.offen || T.offen || auftragLaeuft || bereich === 'musik'; };
    if (stoert()) return;
    fassungHolen().then(function (f) {
      if (!f || stoert()) return;
      if (!fassung) fassung = f;
      else if (f !== fassung) location.reload();
    });
  }

  document.addEventListener('keydown', function () { tasteZuletzt = Date.now(); }, true);
  document.addEventListener('visibilitychange', function () {
    if (document.hidden) return;
    const da = Date.now();
    setTimeout(fassungPruefen, 2500);
    // Fragt die App im selben Moment gerade nach Aufträgen, fällt der erste Blick aus: noch zweimal schauen, solange niemand drückt
    [6000, 11000].forEach(function (ms) { setTimeout(function () { if (tasteZuletzt < da) fassungPruefen(); }, ms); });
  });
  setInterval(function () { if (Date.now() - tasteZuletzt > 240000) fassungPruefen(); }, 600000);
  // Der Stand, mit dem diese Seite läuft: gleich merken, auch wenn gerade etwas läuft. Früher erst nach 4 s und nur in Ruhe –
  // klappte das nicht, hielt die App später die neue Fassung für ihre eigene und lud sich nicht neu (24.12.2026).
  const standMerken = function () {
    fassungHolen().then(function (f) {
      if (f && !fassung) fassung = f;
      else if (!f) setTimeout(standMerken, 5000);
    });
  };
  setTimeout(standMerken, 1200);

  // ------------------------------------------------------------------ Start

  function start() {
    bauen();
    skalieren();
    window.addEventListener('resize', skalieren);
    try {
      document.body.tabIndex = -1;
      document.body.focus();
      window.focus();
    } catch (e) { /* egal */ }
    if (parameter.abmelden === '1') jf.abmelden();
    const benutzerVorher = jf.benutzer;
    vorabStarten();
    const weiter = function () {
      if (jf.benutzer !== benutzerVorher) {
        // Konto gewechselt (kontoPruefen): die Vorab-Antworten gehoeren zum alten Konto
        vorab.jf = {};
        filmIndex.laedt = null;
        filmIndex.fertig = false;
      }
      if (jf.angemeldet()) laden();
      else anmelden();
    };
    kontoPruefen().then(weiter, weiter);
  }

  if (document.body) start();
  else document.addEventListener('DOMContentLoaded', start);
})();
