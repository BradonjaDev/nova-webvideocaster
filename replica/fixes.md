# Nutzerprobleme, Fix-Plan und Produktstrategie

Methode: `replica-entrepreneur`. **Stichprobe ehrlich benannt:** 3 wörtliche Rezensionen aus dem
Google-Play-Eintrag (`reviews.csv`, Auswertung in `feedback.md`) plus Sekundärquellen, die nur als
Suchergebnis-Zusammenfassung vorlagen. Das Skill-Ziel „100+ Rezensionen aus 3 Quellen" wurde
**nicht** erreicht: Apples Review-Feed lieferte 0 Einträge, weitere Review-Seiten waren aus dieser
Umgebung nicht abrufbar. Alle Themen unten sind deshalb als **dünn belegt** zu lesen – sie sind
Hypothesen mit Quelle, keine Statistik.

## 1. Was Nutzer stört (wörtlich belegt)

| # | Problem | Beleg (wörtlich) | Quelle |
| --- | --- | --- | --- |
| H1 | Queue ist an Playlists gekoppelt, kein schnelles „Add to queue" | „the app only allows for creating playlists, so you need to create a new playlist every time you want to watch a series of videos" | Play, 2020-05-31, 3★ |
| H2 | Kryptische Videonamen erschweren das Weiterschauen | „you'll end up with a list of obscure names making it hard to resume where you left off if you disconnect" | Play, 2020-05-31, 3★ |
| H3 | Das richtige Video muss man erraten | „The source video can be hiding so you may need to do a process-of-elimination as the end user" | Play, 2022-02-06, 5★ |
| H4 | Livestreams starten am Anfang statt live | „it tends to start hours back at the beginning!" | Play, 2022-02-06, 5★ |
| H5 | Bedienung setzt Technikverständnis voraus | „I'm beyond expert at things of a technical nature, so you may not find it as easy as I do" | Play, 2022-04-27, 5★ |

Quelle aller fünf: https://play.google.com/store/apps/details?id=com.instantbits.cast.webvideo&hl=en_US&gl=US

## 2. Belegt durch die Herstellerangaben selbst

| # | Fakt | Wortlaut im Play-Eintrag |
| --- | --- | --- |
| V1 | Werbung in der Gratis-Version | „Contains ads"; Premium: „No in-app advertising" |
| V2 | Lesezeichen, Startseite, Videoverlauf, Queue nur gegen Bezahlung | Liste „PREMIUM FEATURES" |
| V3 | Kein Transcoding – Formatprobleme landen beim Nutzer | „does not perform any video/audio decoding or transcoding" |
| V4 | Serverseitige Abbrüche/Buffering nicht behebbar | „We cannot do anything to fix issues that arise on the server side" |
| V5 | Manche Streams laufen über das Handy (Wake-Lock) | „To keep phone awake while routing videos through phone" |

## 3. Sekundärquellen (nicht wörtlich verifiziert – nur Suchergebnis-Zusammenfassungen)

| Thema | Aussage laut Zusammenfassung | Quelle |
| --- | --- | --- |
| Werbung | erzwungene, schwer überspringbare Video-Ads; Ads beim App-Start | https://www.appbrain.com/app/com.instantbits.cast.webvideo , https://mwm.ai/apps/web-video-cast-browser-to-tv/1400866497 |
| Verbindungsabbrüche | häufigste Beschwerde; Sessions brechen ab, langes Buffering | https://web-video-caster-receiver.en.download.it/android , https://www.appbrain.com/app/com.instantbits.cast.webvideo |
| Falsches Video erkannt | auf werbelastigen Seiten werden Video-Ads statt des Hauptvideos angeboten | https://pigeoncast.com/blogs/web-video-caster-review |
| Problemfelder | Stream-Erkennung, Empfänger-Kompatibilität, Netzstabilität | https://cast.flashget.com/blog/web-video-cast |
| Anteil negativer Erfahrungen (iOS, automatische Auswertung) | 60,6 % negativ laut Aggregator – Methodik unklar | https://justuseapp.com/en/app/1400866497/web-video-cast-browser-to-tv/reviews |

## 4. Fix-Plan für NovaCast

| Fix | adressiert | Umsetzung | Größe |
| --- | --- | --- | --- |
| X1 Echte Sofort-Queue | H1 | Queue unabhängig von Playlists; „Als Nächstes" / „Ans Ende" direkt im Erkennungs-Sheet | M |
| X2 Lesbare Titel + Weiterschauen | H2 | Titel aus Seitentitel/`og:title`, Folgen-Erkennung (S01E05, Folge 12), Seiten-URL wird immer mitgespeichert | M |
| X3 Rangfolge statt Ratespiel | H3 | Erkanntes Video, das gerade in der Seite läuft, steht oben; Kurzclips und bekannte Werbe-Hosts werden abgewertet/gefiltert; Duplikate (HLS-Varianten) zusammengefasst | M |
| X4 Live an der Live-Kante | H4 | HLS ohne `EXT-X-ENDLIST` wird als LIVE geladen (kein Start bei 0) | S |
| X5 Erklärte Fehler | H5, V3, V4 | Kompatibilitätsanalyse vor dem Cast (Erreichbarkeit, CORS, Codec, DRM) mit Klartext-Diagnose und Vorschlag | L |
| X6 Keine Werbung, kein Paywall-Gate | V1, V2 | Favoriten, Verlauf, Queue, Startseite sind Grundfunktionen; keine Ads, keine Tracker, kein Konto | S |
| X7 Pop-up-Blocker | Sekundär: Werbung | Fenster ohne Nutzergeste werden blockiert, fremde App-Weiterleitungen nachgefragt | S |
| X8 Stabile Session | Sekundär: Abbrüche | eine Session-Quelle (Cast SDK), Timeout statt Dauer-Spinner, automatisches Wiederverbinden, klarer Status | M |

## 5. Produktstrategie

**Frage:** Wie erreichen wir funktionale Gleichwertigkeit und gleichzeitig eine deutlich
angenehmere, modernere und zuverlässigere Nutzung?

**Antwort:** Gleichwertigkeit wird nur für die Kernschleife angestrebt (Browser → erkennen → Google
Cast → steuern → Playlists/Queue/Favoriten/Verlauf). Besser wird NovaCast an drei messbaren
Stellen: weniger Schritte bis zum Bild, Fehler mit Erklärung statt stillem Scheitern, und
Weiterschauen, das auch nach abgelaufenen Stream-Links funktioniert.

### Überprüfbare Qualitätsziele

| ID | Ziel | Messung | Nachweisart |
| --- | --- | --- | --- |
| Q1 | Video → TV in ≤ 2 Tipps bei verbundenem Gerät, ≤ 3 ohne | Flow F01 durchzählen | manuell am Gerät |
| Q2 | Kein Verbindungsdialog hängt länger als 20 s | Timeout-Zustand im Reducer | Unit-Test + manuell |
| Q3 | Nie zwei Sessions gleichzeitig | genau ein `SessionManager`, Reducer-Invarianten | Unit-Test |
| Q4 | Jeder fehlgeschlagene Cast zeigt Ursache + nächste Aktion | Mapping aller Fehlerklassen | Unit-Test |
| Q5 | Qualitätsangabe nur bei gesicherter Auflösung | Parser liefert `null` statt Schätzung | Unit-Test |
| Q6 | HLS-Varianten erscheinen nicht als eigene Treffer | Dedupe über Master-Manifest | Unit-Test |
| Q7 | Wiedergabeposition wird nie erfunden | Position nullable, nur vom Receiver | Unit-Test |
| Q8 | Favoriten/Playlists/Queue/Verlauf überleben Neustart | Room-/Datei-Persistenz | Robolectric-Test |
| Q9 | Keine Cookies/Authorization verlassen das Gerät Richtung TV | Header-Whitelist im Proxy | Unit-Test |
| Q10 | Lokaler Server läuft nur während einer Übertragung und nur für das verbundene Gerät | Token + Client-Allowlist + Stop bei Session-Ende | Unit-Test |
| Q11 | Touch-Ziele ≥ 48 dp, Textkontrast ≥ 4,5:1 | `contrast.py` auf Tokens, Komponenten-Mindestgrößen | Tool + Code-Review |
| Q12 | Keine Werbung, kein Tracking, kein Konto | keine Ads-/Analytics-Abhängigkeit im Build | Dependency-Liste |

### Positionierung (eine Empfehlung)

Für Menschen, die Serien und Anime aus dem Browser auf den Fernseher bringen und es leid sind,
das richtige Video zu erraten und nach jedem Abbruch die Folge neu zu suchen: NovaCast merkt sich
Seite, Folge und Position und erklärt, warum ein Stream nicht läuft.
Evidenz: H1–H3 (eine 3★- und eine 5★-Rezension, 1 Quelle – **dünn**).
