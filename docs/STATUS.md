# Status

Version 0.1.0, 22.12.2026

| Prüfstufe | Stand |
|---|---|
| Implementiert | Meilensteine 1 bis 5, Ausnahmen in der [Feature-Matrix](FEATURES.md) |
| Build | Debug-APK und verkleinerter Release-Build (unsigniert) laufen durch |
| Automatisch getestet | 128 Tests bestehen, Android-Lint ohne Fehler |
| Echtes Netz | Beide Teststreams abgerufen und als direkt abspielbar eingestuft |
| Erkennungsskript | In echtem Chromium geprüft, nicht in Android WebView |
| Emulator | **Nicht getestet** (die Build-Umgebung unterstützt keinen) |
| Echtes Android-Gerät | **Nicht getestet** |
| Echtes Google TV | **Nicht getestet** |
| GitHub Actions | Erster Lauf erfolgreich: Tests, Lint und APK |

Die App ist damit ein Testkandidat, kein fertiges Produkt.

## Prüfliste für Handy und Google TV

- [ ] App startet stabil
- [ ] Google TV wird gefunden
- [ ] Verbindung kommt zustande und lässt sich trennen
- [ ] MP4-Testvideo läuft
- [ ] HLS-Teststream läuft
- [ ] Pause, Spulen und Lautstärke wirken
- [ ] Normale Webseiten laden, Video lässt sich in der Seite starten
- [ ] Webseitenvideo wird erkannt und läuft auf dem TV
- [ ] Nächstes Video der Warteschlange startet, auch bei gesperrtem Handy
- [ ] App schließen und öffnen: Wiedergabe ist weiter steuerbar
- [ ] WLAN kurz aus und an: Verbindung kommt zurück
- [ ] Weiterschauen startet an der richtigen Stelle
- [ ] Favoriten und Playlists sind nach Neustart da
- [ ] Lokale Datei und eigene Untertitel laufen

Bei Fehlern im Player hilft der Text unter **Details anzeigen**.

## Bekannte Grenzen

- Der Fernseher muss das Format beherrschen. HEVC und MKV können scheitern, umgewandelt wird nichts.
- Die Erkennung findet nur, was der Player über das Netz lädt. Aus Einzelteilen zusammengesetzte Videos ohne Manifest lassen sich nicht übertragen.
- Seiten, die für jeden Abruf eine Anmeldung per Cookie verlangen, funktionieren nicht, weil Cookies das Handy nie verlassen.
- Wechselt die Warteschlange bei gesperrtem Handy erstmals auf eine Weiterleitung, kann Android den Server beenden.
- Ein Live-Stream lässt sich nicht spulen.
- Ab targetSdk 37 verlangt Android eine Berechtigung für das lokale Netzwerk. Die App bleibt vorerst bei 36.
- Zum Namen „NovaCast“ gab es nur eine Websuche ohne Treffer, keine Markenprüfung.

## Dünne Belege

Die Nutzerprobleme in `replica/fixes.md` stützen sich auf nur drei wörtliche Rezensionen und einige nicht nachgeprüfte Zusammenfassungen.
