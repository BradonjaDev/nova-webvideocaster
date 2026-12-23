# Design

Ruhig, dunkel zuerst, ein Akzent. Violett steht für Aktionen. Eisblau ist reserviert und bedeutet immer: mit dem Fernseher verbunden.

Tokens liegen in `replica/design/tokens.json` und gespiegelt in `ui/theme/Theme.kt`. Komponenten verwenden Rollen statt Farbwerte. Alle 37 geprüften Farbpaare erfüllen WCAG AA:

```bash
python3 .claude/skills/replica-design/contrast.py replica/design/tokens.json
```

## Aufbau

- **Start:** Weiterschauen, Favoriten, zuletzt besucht (3), Playlists
- **Browser:** Adresse, Seite, Tabs, erkannte Videos
- **Bibliothek:** Playlists, Favoriten, Verlauf, lokale Dateien
- Darüber: Mini-Player auf jeder Seite, Player, Geräteauswahl, Einstellungen

## Regeln

- Touch-Flächen mindestens 48 dp, Abstände im 4er-Raster.
- Jeder Bereich hat Zustände für leer, lädt, gefüllt und Fehler. Leere Zustände nennen den nächsten Schritt.
- Unbekanntes bleibt unbekannt: keine geschätzte Qualität, keine erfundene Position.
- Animationen dauern 120 bis 320 ms und erklären Zustandswechsel.

Screenshots entstehen mit `./gradlew :app:recordRoborazziDebug`.
