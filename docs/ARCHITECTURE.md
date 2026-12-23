# Architektur

Ein Gradle-Modul, Kotlin, Jetpack Compose. Die Objekte werden in `AppContainer` von Hand verdrahtet. Entscheidungslogik ist reines Kotlin und ohne Gerät testbar, Android- und Cast-Aufrufe liegen in dünnen Klassen darum herum.

```
Compose-UI ──► PlaybackCoordinator ──► MediaPlaybackController ──► Cast SDK ──► Google TV
    │                 │  ├─► StreamCompatibilityAnalyzer (HTTP-Probe)                ▲
    │                 │  ├─► QueueManager, Playback-/Playlist-Repository (Room)      │
    │                 │  └─► LocalServerController ─► LocalMediaServer ──────────────┘
    └─► WebBrowserManager ─► VideoDetectionEngine         (nur bei Weiterleitung/lokalen Dateien)
```

| Komponente | Aufgabe |
|---|---|
| `CastDeviceManager` | Geräteliste. Sucht nur, solange die App sichtbar ist |
| `CastSessionController` | Einzige Session-Quelle. Alle Ereignisse laufen durch `CastConnectionReducer` |
| `MediaPlaybackController` | Laden, Steuern, Status des Fernsehers spiegeln |
| `PlaybackCoordinator` | „Spiele das ab“: prüfen, Weg wählen, laden, Queue und Verlauf pflegen |
| `WebBrowserManager` | Tabs, abgesicherte WebViews, Pop-up-Sperre |
| `VideoDetectionEngine` | Kandidaten aus Netzwerk und DOM zusammenführen und sortieren |
| `StreamCompatibilityAnalyzer` | Fragt den Stream so ab, wie der Fernseher es täte |
| `LocalMediaServer` | Liefert lokale Dateien, Untertitel und weitergeleitete Streams |
| Repositories, `BackupManager` | Room und DataStore |

## Wie ein Stream zum Fernseher kommt

1. Erste Anfrage ohne Referer und mit der Herkunft des Empfängers.
2. Scheitert sie, zweite Anfrage mit Referer, Origin und User-Agent der Seite. Klappt das, wird weitergeleitet.
3. HLS und DASH ohne CORS-Freigabe werden weitergeleitet, ebenso Videos mit separaten Untertiteln.
4. DRM wird erkannt und abgelehnt.

Gespeichert wird immer auch die Seitenadresse. Ist ein Stream-Link abgelaufen, öffnet Weiterschauen die Seite.

## Serien und Folgen

`EpisodeParser` erkennt Folgen an den gewöhnlichen Links einer Seite und kennt keine einzelnen Anbieter. `SeriesRepository` speichert die Adressen der Folgenseiten, nicht die Videolinks, weil diese ablaufen. `EpisodeNavigator` öffnet eine Folgenseite in einem neuen Tab, lässt ihn verdeckt hinter der Oberfläche arbeiten, drückt über `PlayPress` auf Play, wartet auf das erste geprüfte Video und übergibt es an den `PlaybackCoordinator`.

## Sicherheit

- Webseiten bekommen keine JavaScript-Schnittstelle, keinen Datei-, Standort-, Kamera- oder Mikrofonzugriff und können keine anderen Apps öffnen.
- `NavigationGuard` lässt einen Tab nur dann auf eine fremde Seite wechseln, wenn der Nutzer sie geöffnet oder einen Link dorthin angetippt hat. Fremde neue Fenster öffnen nie von selbst.
- Der lokale Server bindet nur an die WLAN-Adresse, verlangt ein zufälliges 128-Bit-Token, antwortet standardmäßig nur dem verbundenen Fernseher und endet mit der Übertragung. Adressen im Heimnetz leitet er nicht weiter.
- Weitergereicht werden nur Range, Referer, Origin und User-Agent, niemals Cookies oder Authorization.
- Klartext-HTTP ist erlaubt, weil die App ein Browser ist und der Fernseher das Handy über HTTP erreicht.

## Versionen

Kotlin 2.4.21, AGP 9.5.1, Gradle 9.9.1, Compose BOM 2026.09.00, Cast SDK 23.0.0, Room 2.8.5. minSdk 26, targetSdk 36, compileSdk 37 (von den AndroidX-Bibliotheken verlangt). Media3 ist nicht enthalten, weil die App nichts lokal abspielt.
