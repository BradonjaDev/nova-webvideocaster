# Recon Map — Referenz: „Web Video Cast | Browser to TV" (InstantBits)

Methode: `replica-recon` (Clean-Room). Erhoben am 2026-11-16 ausschließlich aus öffentlich
zugänglichen Quellen. Keine Dekompilierung, keine Netzwerkmitschnitte der Referenz-App, keine
Assets übernommen. Screenshots der Referenz wurden **nicht** gespeichert (`replica/screens/` leer).

## 1. Scope

| Frage | Antwort |
| --- | --- |
| App / Plattform | Web Video Cast (Android-Sender), Paket `com.instantbits.cast.webvideo` |
| Slice | Kernschleife: **Im Browser Video finden → auf Google TV/Chromecast abspielen → vom Handy steuern**, plus Playlists/Queue, Favoriten, Verlauf, Weiterschauen |
| Für wen | Eigene Alltagsnutzung (Serien/Anime), Samsung-Phone → Google TV |
| Nicht im Scope v1 | Roku, DLNA, Fire TV, Smart-TV-Protokolle, Web-Receiver `cast2tv.app`, IPTV-Verwaltung, OpenSubtitles-Suche, Downloads, Fotos |

## 2. Quellen

| Quelle | URL | Zugriff | Liefert |
| --- | --- | --- | --- |
| Google-Play-Eintrag (Beschreibung, „What's new", Bewertung, 3 sichtbare Rezensionen) | https://play.google.com/store/apps/details?id=com.instantbits.cast.webvideo&hl=en_US&gl=US | gelesen 2026-11-16 | Funktionsliste, Geräte, Formate, Premium-Abgrenzung, Limitierungen, Berechtigungen |
| Apple Reviews-RSS (iOS-Version, App-ID 1400866497) | https://itunes.apple.com/us/rss/customerreviews/id=1400866497/sortBy=mostRecent/json | abgerufen, Feed lieferte **0 Einträge** | nichts |
| Hersteller-Website | https://www.webvideocaster.com/ | abgerufen, reine JS-App ohne lesbaren Inhalt | nichts |
| Websuche: Aggregator-/Review-Seiten | siehe `fixes.md` → Sekundärquellen | nur Suchergebnis-Zusammenfassungen | Beschwerdemuster (nicht wörtlich verifiziert) |

Fakten aus dem Play-Eintrag (Stand 2026-11-16): Bewertung 4,6 bei rund 2,41 Mio. Bewertungen, 50 Mio.+
Downloads, „Contains ads", „In-app purchases", zuletzt aktualisiert am 15.11.2026.

## 3. Was die Referenz laut eigener Beschreibung kann

- Integrierter Browser; Videos von Websites, Livestreams, lokale Videos, Fotos, Audio.
- Untertitel: auf der Webseite erkannt, eigene Datei, integrierte OpenSubtitles-Suche.
- Empfänger: Chromecast, Roku, DLNA, Fire TV, LG/Samsung/Sony-TVs, PS4-Browser, Web-Receiver.
- Medien: HLS (M3U8) „where supported by your streaming device", MP4, „Any HTML5 videos".
- Ausdrücklich: **kein Decoding/Transcoding** – das Empfangsgerät muss das Format beherrschen.
- Ausdrücklich: **kein Tab-Casting**.
- Bedienablauf laut Anleitung: (1) Seite öffnen, (2) Video in der Seite abspielen, (3) mit Gerät verbinden.
- **Premium (bezahlt):** keine Werbung, Lesezeichen, Startseite, Videoverlauf, Queue,
  Homescreen-Shortcut, meistbesuchte Seite.
- Berechtigungen u. a.: Wake-Lock „to keep phone awake while routing videos through phone. Should
  only affect live streams and authenticated videos" → die Referenz leitet bestimmte Streams über
  das Handy.
- Changelog (aktuell): Lesezeichen-Ordner, markierte Lesezeichen, Sortieroptionen, IPTV,
  Kompatibilitätseinstellungen für Wiedergabe.

## 4. Screen-Inventar (abgeleitet, Konfidenz angegeben)

| ID | Screen | Zweck | Zustände | Konfidenz |
| --- | --- | --- | --- | --- |
| S01 | Browser | Seite laden, Video finden | leer, lädt, Seite, Fehler, Video erkannt | hoch (Beschreibung) |
| S02 | Video-Auswahl | erkannte Videos wählen | 0 / 1 / n Treffer | mittel (Rezension: „process-of-elimination") |
| S03 | Gerätewahl | Empfänger verbinden | sucht, Liste, keine Geräte, Fehler | hoch |
| S04 | Player/Fernbedienung | Play/Pause/Seek/Lautstärke/Untertitel | lädt, spielt, pausiert, Fehler | hoch |
| S05 | Lesezeichen (+Ordner) | Seiten merken | leer, Liste | hoch (Changelog) |
| S06 | Verlauf / Videoverlauf | Wiederfinden | leer, Liste | hoch (Premium-Liste) |
| S07 | Playlists / Queue | Reihenfolgen | leer, Liste | hoch (Premium-Liste + Rezension) |
| S08 | Lokale Medien | Dateien casten | Berechtigung, leer, Liste | hoch |
| S09 | Einstellungen | Startseite, Kompatibilität | – | mittel |

Eigene Informationsarchitektur von NovaCast: siehe `docs/DESIGN.md` (bewusst anders aufgebaut:
Home/Browser/Bibliothek + Player-Sheet).

## 5. User Flows (mit Klickzahl als „number to beat")

```
F01 Webvideo auf den TV            Browser → Seite → Video antippen → Auswahl → Gerät → spielt
    edge: kein Gerät, Werbevideo erkannt statt Hauptvideo, Stream braucht Referer/CORS, DRM
F02 Fernbedienen                   Mini-Player/Player: Play/Pause/Seek/Lautstärke/Stop/Trennen
    edge: App im Hintergrund, Bildschirm gesperrt, WLAN weg, Session verloren
F03 Serie weiterschauen            Start → Weiterschauen-Kachel → läuft ab letzter Position
    edge: Stream-URL abgelaufen, Position unbekannt, Folge fertig
F04 Queue                          erkanntes Video → „Zur Warteschlange" → spielt automatisch weiter
    edge: leere Queue, Shuffle/Repeat, Umsortieren während Wiedergabe
F05 Playlist pflegen               Bibliothek → Playlist → Einträge hinzufügen/sortieren/löschen → abspielen
    edge: M3U-Import, HLS-Manifest ≠ Wiedergabeliste, kaputte Einträge
F06 Favorit                        Browser → Stern → Home-Schnellzugriff
F07 Lokale Datei / Untertitel      Bibliothek → Datei wählen → TV; Player → Untertitel laden
F08 Geteilter Link                 andere App → Teilen → NovaCast → Browser/Cast
```

Ziel NovaCast für F01 bei bereits verbundenem Gerät: **2 Tipps** ab laufender Seite
(„Videos"-Pille → „Auf TV abspielen"); ohne Verbindung 3 Tipps (zusätzlich Gerät wählen, danach
startet das vorgemerkte Video automatisch).

## 6. Abgeleitetes Datenmodell

```
Bookmark       url, title, favicon, folder, position, visits, lastVisited   Evidenz: Premium-Liste, Changelog   hoch
BookmarkFolder name, position                                               Evidenz: Changelog                 hoch
Playlist       name, description, items[], lastPlayed                       Evidenz: Rezension 2020-05-31      hoch
PlaylistItem   title, mediaUrl, pageUrl, type, position                     Evidenz: Rezension („obscure names") mittel
WatchHistory   title, mediaUrl, pageUrl, position, duration, completed      Evidenz: „Video history"           mittel
BrowserHistory url, title, visitedAt                                        Evidenz: „Most visited site"       hoch
Queue          items[], index, shuffle, repeat                              Evidenz: „Queue"                   hoch
```

## 7. Nicht klonbar / bewusst ausgelassen

| Thema | Grund |
| --- | --- |
| Inhalte der Websites | gehören den Anbietern; NovaCast hostet nichts |
| DRM-geschützte Streams (Widevine/PlayReady/FairPlay) | wird erkannt und **abgelehnt**, kein Bypass |
| Marke, Logo, Texte, Layout der Referenz | Trade Dress; NovaCast hat eigene Identität |
| Roku/DLNA/Fire-TV/Smart-TV-Protokolle | v1-Scope ist Google Cast; Architektur lässt weitere Sender zu |

## 8. Größe

9 Screens, 8 Flows, 7 Entitäten. Harte Teile: (1) Stream-Erkennung in WebView inkl. iframes,
(2) Kompatibilität mit dem Default Media Receiver (CORS, Referer, Codecs), (3) Session-Robustheit
im Hintergrund. Größe **L** für „fertig poliert", ein belastbarer v1 ist als **M** machbar.
