# Streitpatience

**Streitpatience** ist ein Kartenspiel für zwei Spieler als native Android-App – vollständig in Kotlin, gebaut mit einer Custom View (`GameView`) statt Jetpack Compose. Beide Spieler spielen gegeneinander an einem gemeinsamen Spieltisch (Hochformat), mit Ansage-Logik ("Stopp!" bei übersehenen Pflichtzügen), Blockade-Erkennung und Unentschieden-Wertung.

| | |
|---|---|
| **Plattform** | Android |
| **Sprache** | Kotlin (100 %) |
| **Min-SDK** | API 26 (Android 8.0 Oreo) |
| **Target-/Compile-SDK** | API 35 (Android 15) |
| **Java** | 17 |
| **UI** | Single-Activity, Custom View (kein Compose) |
| **Ausrichtung** | Hochformat |

## Features

- 2-Spieler-Streitpatience mit vollständiger Spiel-Logik (`Game.kt`) und Unit-Tests (`GameTest.kt`)
- Drag & Drop auf einem selbst gezeichneten Spieltisch (`GameView.kt`), gültige Ziele werden beim Ziehen hervorgehoben
- Blockade-Erkennung: Spiel endet als Unentschieden
- **Selbst-Update-System:** Prüft beim Start auf neue GitHub-Releases, lädt die APK per `DownloadManager` herunter, verifiziert die SHA256-Prüfsumme gegen `version.json` und installiert über den `FileProvider`

## Projektstruktur

```
Streitpassions/
├── .github/workflows/release.yml   # CI/CD: Release-Build bei Tag-Push
├── app/src/main/java/com/example/streitpatience/
│   ├── Game.kt                     # Spiel-Logik
│   ├── GameView.kt                 # Custom View für Darstellung
│   ├── MainActivity.kt             # Entry Point
│   ├── MoveHistory.kt              # Rückgängig-Funktion (in Arbeit)
│   └── update/                     # Self-Update (ReleaseInfo, UpdateManager)
├── app/src/test/                   # Unit-Tests (JUnit)
├── build.gradle.kts                # Project Build
├── gradle.properties               # VERSION_NAME / VERSION_CODE
└── TODO.md                         # Offene Aufgaben
```

## Bauen

### Voraussetzungen

- **Android Studio** (aktuelle Version) oder ein JDK 17 + Android SDK mit API 35
- Min-SDK 26 – zum Testen reicht ein Emulator oder Gerät mit Android 8.0+

### Android Studio

1. Repository klonen bzw. Ordner öffnen (`File → Open`)
2. Gradle-Sync abwarten (Android Studio kümmert sich um SDK & Wrapper)
3. `Run ▶` drücken oder `app → assembleDebug` über die Gradle-Toolbox bauen

### Kommandozeile (Gradle Wrapper, Gradle 8.5)

```bash
# Debug-APK bauen
./gradlew assembleDebug

# Release-APK bauen (signiert, wenn keystore.properties vorhanden)
./gradlew assembleRelease -PversionCode=10000 -PversionName=1.0.0

# Unit-Tests ausführen
./gradlew testDebugUnitTest

# Lint-Checks ausführen
./gradlew lintDebug
```

Die APK liegt danach unter `app/build/outputs/apk/debug/app-debug.apk` bzw. `app/build/outputs/apk/release/`. Installieren per ADB:

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

### Signierung (Release)

Release-Builds werden über eine `keystore.properties` im Projektroot signiert (wird nicht eingecheckt):

```properties
storeFile=boulder-release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

Einen Keystore erzeugt man einmalig mit:

```bash
keytool -genkeypair -v -keystore boulder-release.keystore \
    -alias streitpassions -keyalg RSA -keysize 2048 -validity 10000
```

Ohne `keystore.properties` wird die Release-APK unsigniert gebaut.

## Release-Prozess

Releases laufen automatisch über GitHub Actions (`.github/workflows/release.yml`), ausgelöst durch einen **Tag-Push** (`v*`) oder manuell per `workflow_dispatch`.

### Versionierungsschema

- **Tag:** `v<Major>.<Minor>.<Patch>` (z. B. `v1.2.3`)
- **versionCode:** `Major * 10000 + Minor * 100 + Patch` → `v1.2.3` = `10203`
- Die Version wird aus dem Tag geparst und als `-PversionCode` / `-PversionName` an den Build übergeben

### Ablauf (CI)

1. Keystore wird aus dem GitHub Secret `KEYSTORE_BASE64` wiederhergestellt, Passwörter aus Secrets in `keystore.properties` geschrieben
2. `./gradlew assembleRelease` baut und signiert die APK
3. Aus der APK wird `version.json` erzeugt (Tag, versionName, versionCode, **SHA256**, APK-Dateiname)
4. Ein GitHub Release wird erstellt mit **APK + `version.json`** als Assets

### Selbst-Update in der App

Die App prüft beim Start `https://github.com/<REPO>/releases/latest/download/version.json` ab. Ist der `versionCode` dort höher als der der installierten App, bietet sie das Update an:

1. **Checking → Available** – Version wird per `version.json` verglichen
2. **Downloading** – APK läuft über den Android `DownloadManager`, mit Fortschrittsanzeige
3. **ReadyToInstall** – SHA256 der heruntergeladenen APK wird gegen `version.json` verifiziert; bei Abweichung wird die Datei verworfen
4. **Installation** – über den `FileProvider`; dafür muss die App einmalig "Unbekannte Apps installieren" dürfen (`REQUEST_INSTALL_PACKAGES`)

> **Hinweis zu `REQUEST_INSTALL_PACKAGES`:** Diese Berechtigung wäre im Google Play Store ein Ablehnungsgrund, ist hier aber gewollt – die App wird ausschließlich über GitHub Releases verteilt (kein Play-Store-Vertrieb), und das Selbst-Update braucht sie für die APK-Installation.

Dafür benötigte GitHub Secrets (im Remote-Repo konfigurieren): `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

### Release erstellen

```bash
git tag -a v1.0.0 -m "Release 1.0.0"
git push origin v1.0.0
```

Die CI baut, signiert und veröffentlicht das Release automatisch.

## Entwicklung

- Offene Aufgaben und Modell-Empfehlungen stehen in [TODO.md](TODO.md)
- Build-Konfiguration, Code-Vorlagen (UpdateManager, release.yml) und Workflows sind in [AGENTS.md](AGENTS.md) dokumentiert
- Tests: `./gradlew testDebugUnitTest` (JUnit, Spiel-Logik)

## Lizenz

Dieses Projekt steht unter der **MIT-Lizenz** – siehe [LICENSE](LICENSE).

```
MIT License

Copyright (c) 2025 Streitpatience Contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
