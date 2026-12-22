# NovaCast

Android-App, die Videos aus dem eingebauten Browser, aus Playlists oder vom Handy auf Google TV und Chromecast abspielt. Ohne Konto, Werbung und Tracking.

> **Stand 0.1.0:** gebaut und automatisiert getestet, aber noch **nicht** auf einem echten Handy oder Fernseher ausprobiert. Einzelheiten in [docs/STATUS.md](docs/STATUS.md).

## So funktioniert es

1. Seite im Browser öffnen und das Video starten.
2. Auf **Videos** tippen. NovaCast listet gefundene Quellen und prüft, ob der Fernseher sie abspielen kann.
3. **Abspielen** antippen und beim ersten Mal den Fernseher wählen.

Der Fernseher lädt den Stream möglichst selbst. Nur wenn der Server das nicht zulässt, leitet das Handy ihn weiter.

## Bauen

Benötigt JDK 17 oder neuer und das Android SDK (Plattform 37).

```bash
./gradlew :app:assembleDebug        # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest    # Tests
./gradlew :app:recordRoborazziDebug # Tests und Screenshots (app/build/outputs/roborazzi)
./gradlew :app:lintDebug
```

`NOVA_NETWORK_TESTS=1` prüft zusätzlich, ob die eingebauten Teststreams online sind.

## Dokumentation

- [Installation und Kopplung mit Google TV](docs/INSTALL.md)
- [Architektur](docs/ARCHITECTURE.md)
- [Design](docs/DESIGN.md)
- [Feature-Matrix](docs/FEATURES.md)
- [Status, Prüfliste und bekannte Grenzen](docs/STATUS.md)
- [Recherche](replica/recon.md) und [Nutzerprobleme mit Qualitätszielen](replica/fixes.md)

## Grenzen

NovaCast umgeht keinen Kopierschutz und keine Bezahlschranken und wandelt keine Videoformate um. Cookies und Anmeldedaten werden nie an den Fernseher oder an andere Geräte weitergegeben.

Die Skills unter `.claude/skills/replica-*` stammen von Jake Schincariol (MIT-Lizenz, siehe `.claude/skills/REPLICA-LICENSE`) und sind nicht Teil der App.
