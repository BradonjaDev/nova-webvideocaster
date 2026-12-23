# Installation und Kopplung mit Google TV

Voraussetzung: Android 8.0 oder neuer mit Google Play-Diensten. Handy und Fernseher sind im selben WLAN.

## APK auf dem Samsung-Handy installieren

1. `app-optimized.apk` auf das Handy übertragen und in **Eigene Dateien** antippen.
2. Wenn Android nachfragt: **Einstellungen** öffnen, **Dieser Quelle vertrauen** einschalten, zurückgehen.
3. **Installieren** antippen.

Lehnt Samsung die Installation ab, ist meist der **automatische Blocker** aktiv: *Einstellungen → Sicherheit und Datenschutz → Automatischer Blocker*. Danach wieder einschalten.

Mit USB-Debugging geht es auch per `adb install -r app-optimized.apk`.

Meldet ein späteres Update einen Signaturkonflikt, wurde es auf einem anderen Rechner gebaut. Dann in NovaCast unter *Einstellungen → Sicherung exportieren* die Daten sichern, die alte Version deinstallieren und die neue installieren.

## Verbindung testen

1. Fernseher einschalten, NovaCast öffnen und oben auf das Cast-Symbol tippen.
2. Den Fernseher auswählen.
3. *Einstellungen → Verbindung testen → Testvideo abspielen (MP4)*, danach den HLS-Teststream.

Läuft das Testvideo, funktioniert die Strecke Handy → Google TV. Probleme mit einzelnen Webseiten liegen dann am jeweiligen Stream.

## Der Fernseher erscheint nicht

- Beide Geräte müssen im selben Netz sein. Gast-WLAN und „AP-Isolation“ im Router verhindern die Erkennung.
- VPN auf dem Handy abschalten.
- Prüfen, ob YouTube auf dem Handy den Fernseher findet. Wenn nicht, liegt es am Netzwerk.
- Fernseher und Router neu starten.

## Wenn das Handy den Stream weiterleitet

Eine Benachrichtigung zeigt das an. Das Handy muss dann im WLAN bleiben. Bricht die Wiedergabe bei gesperrtem Bildschirm ab: *Einstellungen → Apps → NovaCast → Akku → Nicht eingeschränkt*.
