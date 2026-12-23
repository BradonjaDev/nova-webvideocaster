# Feature-Matrix

Quelle: `replica/features.csv`. **Die Funktionen wurden noch nicht einzeln auf echter Hardware abgehakt.** „nur Build“ heißt: kompiliert, aber von keinem automatischen Test abgedeckt.

| Funktion | Beschreibung | Komplexität | Nutzen | Priorität | Abhängigkeiten | Akzeptanzkriterium | Status | Nachweis |
|---|---|---|---|---|---|---|---|---|
| Cast-Geräte finden | Google TV/Chromecast im WLAN auflisten | mittel | hoch | Muss | Cast SDK, MediaRouter | TV erscheint in der Geräteliste | implementiert | nur Build |
| Verbinden mit einem Tipp | Session starten, Timeout nach 20 s | mittel | hoch | Muss | Geräteerkennung | Kein endloser Spinner, nie zwei Sessions | implementiert | Unit-Test (Zustandslogik) |
| Wiedergabe steuern | Play/Pause/Seek/Lautstärke/Stopp | mittel | hoch | Muss | Session | TV reagiert auf jede Taste | implementiert | Unit-Test (Zustandsabbildung) |
| Session-Wiederherstellung | Nach App-Neustart oder WLAN-Aussetzer | mittel | hoch | Muss | Session | Laufende Wiedergabe ist wieder steuerbar | implementiert | Unit-Test (Zustandslogik) |
| Benachrichtigung und Sperrbildschirm | Steuerung über das Cast SDK | gering | mittel | Soll | Session | Steuerung ohne geöffnete App | implementiert | nur Build |
| Testvideos | MP4 und HLS ohne Webseite | gering | mittel | Soll | Session | Startet aus den Einstellungen | implementiert | Streams real abgerufen; Wiedergabe ungetestet |
| Integrierter Browser | Adressleiste, Suche, Vor/Zurück, Neu laden | hoch | hoch | Muss | WebView | Übliche Webseiten laden | implementiert | Unit-Test (URL-Logik) |
| Mehrere Tabs | Öffnen, wechseln, schließen, wiederherstellen | mittel | hoch | Muss | Room | Tabs nach Neustart vorhanden | implementiert | Robolectric-Test |
| Vollbildvideo in der Seite | Video füllt den Bildschirm | gering | mittel | Soll | WebView | Vollbild und zurück | implementiert | nur Build |
| Pop-ups blockieren | Fenster nur auf Wunsch | mittel | hoch | Soll | WebView | Kein Fenster öffnet von selbst | implementiert | nur Build |
| Fremde Weiterleitungen blockieren | Seitenwechsel nur nach echtem Link-Tipp | mittel | hoch | Muss | WebView | Skripte können den Tab nicht entführen | implementiert | Unit-Test (Entscheidungslogik) |
| Werbe-Server blockieren | Kleine eingebaute Hostliste | mittel | hoch | Soll | WebView | Bekannte Hosts laden nicht | teilweise | Unit-Test; kein vollständiger Blocker |
| Videoerkennung | Netzwerkbeobachtung und DOM-Analyse | hoch | hoch | Muss | Browser | MP4/HLS/DASH erscheinen in der Liste | implementiert | Unit-Test + Chromium |
| Duplikate und Rangfolge | Laufendes Video oben, Varianten gebündelt | hoch | hoch | Soll | Manifest-Parser | HLS-Varianten sind keine eigenen Treffer | implementiert | Unit-Test |
| Kompatibilitätsprüfung | CORS, Referer, DRM, Codec, Live | hoch | hoch | Muss | HTTP | Urteil vor dem Senden | implementiert | Unit-Test + echtes HTTP |
| Weiterleitung über das Handy | Relay für geschützte Herkunft/CORS | hoch | hoch | Muss | LocalMediaServer | Keine Cookies, nur für den TV | implementiert | Unit-Test (echte Sockets) |
| Verständliche Fehlerdiagnose | Ursache und nächster Schritt | mittel | hoch | Muss | Prüfung | Jeder Fehler nennt eine Aktion | implementiert | Unit-Test |
| Mini-Player und Player | Status auf jeder Seite sichtbar | mittel | hoch | Muss | Session | Gerät und Titel jederzeit erkennbar | implementiert | Screenshots |
| Warteschlange | Als Nächstes, ans Ende, Shuffle, Repeat | mittel | hoch | Muss | Player | Nächstes Video startet von selbst | implementiert | Unit-Test |
| Playlists | Anlegen, bearbeiten, sortieren, duplizieren | mittel | hoch | Muss | Room | Übersteht Neustart | implementiert | Robolectric-Test |
| M3U-Import und -Export | Mit Abgrenzung zu HLS-Manifesten | mittel | mittel | Soll | Playlists | HLS wird nicht als Liste importiert | implementiert | Robolectric-Test |
| Serien und Folgen | Folgenlisten von Webseiten, Staffeln, gesehen-Status | hoch | hoch | Muss | Browser, Room | Folge startet aus der App heraus | implementiert | Unit-Test, Robolectric, Chromium; nicht am Gerät |
| Ganze Serie speichern | Alle Staffeln per Tipp oder Adresse; nur Listen, keine Videos | mittel | hoch | Soll | Serien | Jede Staffel wird einmal gelesen | implementiert | Robolectric-Test |
| Nächste Folge | Auch über Staffelgrenzen, automatisch bei offener App | hoch | hoch | Muss | Serien, Erkennung | Folge startet, ohne dass die Webseite erscheint | implementiert | Unit-Test (Auswahl); Ablauf nicht am Gerät |
| Favoriten mit Ordnern | Stern, Suche, Favicons, Schnellzugriff | mittel | hoch | Muss | Room | Übersteht Neustart | implementiert | Robolectric-Test |
| Browserverlauf | Zuletzt und oft besucht | gering | mittel | Muss | Room | Abschaltbar, löschbar | implementiert | Robolectric-Test |
| Weiterschauen | Seite, Folge, Position | hoch | hoch | Muss | Verlauf | Position nur, wenn der TV sie meldet | implementiert | Robolectric-Test |
| Lokale Dateien | Video/Audio vom Handy | mittel | mittel | Muss | LocalMediaServer | Datei läuft mit Spulen | implementiert | Unit-Test (Server) |
| Untertitel (VTT/SRT) | Erkannte und eigene Dateien | mittel | hoch | Soll | LocalMediaServer | SRT wird umgewandelt | implementiert | Unit-Test |
| Teilen aus anderen Apps | Links und Mediendateien | gering | mittel | Soll | Intents | Link öffnet in NovaCast | implementiert | nur Build |
| Sicherung und Wiederherstellung | Lokale JSON-Datei | mittel | mittel | Soll | Room | Keine Duplikate beim Import | implementiert | Robolectric-Test |
| Untertitel-Onlinesuche | OpenSubtitles | mittel | mittel | Kann | API-Schlüssel | - | offen | nicht begonnen |
| Bild-in-Bild lokal | Wiedergabe auf dem Handy | mittel | gering | Kann | Media3 | - | offen | nicht begonnen |
| Fotos casten | Bilder auf den TV | gering | gering | Kann | LocalMediaServer | - | offen | nicht begonnen |
| AniList/MAL-Synchronisierung | Nur Schnittstelle vorhanden | hoch | mittel | Kann | Verlauf | - | offen | nur Interface |
| Roku, DLNA, Fire TV | Weitere Empfänger | hoch | gering | Kann | - | - | ausgelassen | nicht Teil von Version 1 |
