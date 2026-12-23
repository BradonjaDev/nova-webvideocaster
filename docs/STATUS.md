# Status

Version 0.6.0, 23.12.2026

| Prüfstufe | Stand |
|---|---|
| Implementiert | Meilensteine 1 bis 5, Ausnahmen in der [Feature-Matrix](FEATURES.md) |
| Build | Debug-APK und optimiertes APK (3 MB) laufen durch |
| Automatisch getestet | 154 Tests, davon eine optionale Netzprüfung, Android-Lint ohne Fehler |
| Echtes Netz | Beide Teststreams abgerufen und als direkt abspielbar eingestuft |
| Erkennungsskript | In echtem Chromium geprüft, nicht in Android WebView |
| Emulator | Android 14, bei jedem Push: Start, Webseite öffnen, Folgenliste erkennen, ganze Serie speichern, Neustart ohne Datenverlust, Folge im Hintergrund starten |
| Echtes Android-Gerät | Browser auf einem Samsung-Handy benutzt; Prüfliste noch offen |
| Echtes Google TV | **Noch keine Rückmeldung** |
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
- [ ] Folgenliste wird auf der Serienseite erkannt
- [ ] Nächste Folge startet aus dem Player heraus
- [ ] Lokale Datei und eigene Untertitel laufen

Bei Fehlern im Player hilft der Text unter **Details anzeigen**.

## Bekannte Grenzen

- Gespeichert werden Folgenlisten, keine Videos. Zum Abspielen ist Internet nötig.
- Folgenlisten werden nur erkannt, wenn die Seite normale Links mit Staffel- und Folgennummern hat. Beim Start einer Folge drückt die App im Hintergrund bis zu viermal auf Play. Hilft das nicht oder verlangt die Seite eine Bestätigung, dass ein Mensch davorsitzt, erscheint die Webseite.
- Die nächste Folge startet nur bei geöffneter App von allein, weil Android Webseiten im Hintergrund anhält.
- Der Weiterleitungsschutz ist nur als Logik getestet, nicht auf einzelnen Webseiten. Werbung innerhalb einer Seite entfernt er nicht. Eine Anmeldung über eine fremde Seite braucht unter Umständen einen Tipp auf „Öffnen“.
- Der Fernseher muss das Format beherrschen. HEVC und MKV können scheitern, umgewandelt wird nichts.
- Die Erkennung findet nur, was der Player über das Netz lädt. Aus Einzelteilen zusammengesetzte Videos ohne Manifest lassen sich nicht übertragen.
- Seiten, die für jeden Abruf eine Anmeldung per Cookie verlangen, funktionieren nicht, weil Cookies das Handy nie verlassen.
- Wechselt die Warteschlange bei gesperrtem Handy erstmals auf eine Weiterleitung, kann Android den Server beenden.
- Ein Live-Stream lässt sich nicht spulen.
- Ab targetSdk 37 verlangt Android eine Berechtigung für das lokale Netzwerk. Die App bleibt vorerst bei 36.
- Zum Namen „NovaCast“ gab es nur eine Websuche ohne Treffer, keine Markenprüfung.

## Dünne Belege

Die Nutzerprobleme in `replica/fixes.md` stützen sich auf nur drei wörtliche Rezensionen und einige nicht nachgeprüfte Zusammenfassungen.
