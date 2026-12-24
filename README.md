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
- **KI-Gegner mit drei Schwierigkeitsgraden** (Leicht / Mittel / Schwer, Issue #17) – Auswahl im Startmenü, Anzeige im Spiel
- **Online-Multiplayer** für zwei Geräte über einen Relay-Server (Host/Gast mit Raumcode, Zustands-Sync inkl. Hausregeln und Stopp-Anspruch mid-turn, `MultiplayerProtocol`, `TcpGameConnection`; Server: `server/`-Modul)
- **Vier Spielfeld-Layouts** (klassisch, Zonen, Extra, Extra senkrecht) mit konsistenten Aktions-Buttons (Issue #29)
- **13er-Stapel inspizieren** (Issue #41): Tap auf einen 13er-Stapel (Reserve) öffnet in allen Layouts eine Ansicht mit Kartenanzahl, allen aufgedeckten Karten (oberste zuerst) und den Gegner-Karten; ein Tap schließt sie, der Spielzustand bleibt unverändert
- Drag & Drop auf einem selbst gezeichneten Spieltisch (`GameView.kt`), gültige Ziele werden beim Ziehen hervorgehoben
- **Gegnerzug-Highlight:** Start- und Zielfeld des zuletzt gegnerischen Zuges (KI oder Multiplayer-Gegner) werden farbig markiert (`Game.lastMove`, blau in allen Layouts)
- **Rückgängig (Undo)** über die Zug-Historie (`MoveHistory.kt`), auch nach Rotation/Prozess-Tod (Parcelable, Issue #20)
- **Kartenstil** wählbar (Modern / Klassisch); im Release-Build nur Modern, klassisch nur in Debug (Issue #28, #18)
- Blockade-Erkennung: Spiel endet als Unentschieden
- **Selbst-Update-System:** Prüft beim Start auf neue GitHub-Releases, lädt die APK per `DownloadManager` herunter, verifiziert die SHA256-Prüfsumme gegen `version.json` und installiert über den `FileProvider`

## Screenshots

<table>
  <tr>
    <td><img src="docs/screenshots/classic_eigener_zug.svg" width="270" alt="Klassisches Layout, eigener Zug"></td>
    <td><img src="docs/screenshots/drag_ziel_hervorhebung.svg" width="270" alt="Drag mit hervorgehobenen Zielen"></td>
  </tr>
  <tr>
    <td align="center"><sub>Klassisches Layout – eigener Zug (Zonen-Panels, Count-Chips, HUD-Pille)</sub></td>
    <td align="center"><sub>Drag &amp; Drop – gültige Ziele grün hervorgehoben</sub></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/gegnerzug_stopp.svg" width="270" alt="Gegnerzug mit Stopp-Anspruch"></td>
    <td><img src="docs/screenshots/menue.svg" width="270" alt="Ueberlauf-Menue"></td>
  </tr>
  <tr>
    <td align="center"><sub>Gegnerzug – „Stopp!“-Pille aktiv, letzter Gegnerzug blau markiert</sub></td>
    <td align="center"><sub>Überlauf-Menü (⋮)</sub></td>
  </tr>
</table>

<sub>Vektor-Rekonstruktion des Spielfelds aus den Canvas-Zeichenfunktionen (`GameViewRenderer` / `BoardLayout`): Layout, Farben, Schrift- und Kartenmaße entsprechen exakt dem Code.</sub>

## Projektstruktur

```
Streitpassions/
├── .github/workflows/release.yml   # CI/CD: Tests + Lint + Release-Build bei Tag-Push
├── app/src/main/java/com/example/streitpatience/
│   ├── Game.kt                     # Spiel-Logik (Züge, Stopp, Sieg/Unentschieden)
│   ├── GameRules.kt                # Regel-Validierung + Hausregeln (GameRules)
│   ├── AiPlayer.kt                 # KI-Zugauswahl (Schwierigkeitsgrade #17)
│   ├── MoveHistory.kt              # Zug-Historie für Undo + Parcel
│   ├── BaseGameView.kt             # Gemeinsame Basis aller 4 Layout-Views
│   ├── GameView.kt                 # Klassisches Layout (Custom View)
│   ├── ZonesGameView.kt            # Zonen-Layout
│   ├── ExtraBaseGameView.kt        # Basis der Extra-Layouts (horizontal/senkrecht)
│   ├── GameViewRenderer.kt         # Canvas-Rendering klassisches Layout
│   ├── GameDragController.kt       # Drag & Drop klassisches Layout
│   ├── CardArt.kt / CardStyle.kt   # Kartengrafiken (Modern/Klassisch) + Bitmap-Cache
│   ├── MainActivity.kt             # Entry Point
│   ├── StartMenuController.kt      # Startmenü (XML-Layout)
│   ├── MultiplayerController.kt    # Online-Multiplayer
│   ├── GameStateStore.kt           # Persistenz (Prefs, Spielstand, Score)
│   ├── update/                     # Self-Update (ReleaseInfo, UpdateManager)
│   └── multiplayer/                # Multiplayer (MultiplayerProtocol, TcpGameConnection)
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

## Hausregeln

Im Spiel lässt sich im Überlauf-Menü (⋮) der TopBar unter „Hausregeln“ ein Dialog mit allen fünf Regeln öffnen (Übernehmen speichert sofort via `GameSettings`, Abbrechen verwirft). Sie gelten pro Gerät, werden beim Start einer Partie übernommen und im Online-Multiplayer mit dem Spielzustand synchronisiert (`Game.serialize()` führt die Regeln mit, `GameRules.RULES_JSON_VERSION = 2`); gemischte App-Versionen werden bereits am Protokoll-Handshake abgewiesen (`MultiplayerProtocol.VERSION = 2`).

**Karten vom eigenen Ablagestapel spielen** (`wasteCardsPlayable`, Standard: an)

Hausregel des Product Owners („In meinen Regeln darf man auch immer Karten von Waste nehmen und legen“): Die oberste aufgedeckte Karte der eigenen Ablage (Waste) darf jederzeit als Zug-Quelle genommen und gelegt werden – auf die Ass-Stapel, das Tableau oder als Streit auf gegnerische Stapel. Ein solcher Zug beendet den Zug nicht, und der eigene Waste bleibt als *Ziel* der Handkarte vorbehalten (Ablegen beendet weiterhin den Zug). Nur die oberste Karte zählt; die darunterliegenden werden erst über das Wenden der Ablage auf die Hand zurückgeholt.

Die Regel greift an allen Stellen gleichzeitig: Zug-Validierung (`isSource()`), Stopp-Pflichtzug-Prüfung (Waste zählt als Pflichtzug-Quelle der Stufe P2: Tableau → Ass-Stapel hat immer Vorrang, danach zählt jeder eigene Stapel – Dreizehner/Waste/Hand), Drag & Drop in allen Layouts (der eigene Waste wird greifbar), Zug-Hinweise/Priorisierung (`MovePrioritizer`) und der Computergegner, der Waste-Züge wie Hand- und Dreizehner-Züge bewertet. Bei ausgeschalteter Regel gilt das Standardverhalten der Vollregeln (der Waste bleibt dann als normale Zug-Quelle gesperrt, die P2-Pflichtzug-Prüfung erfolgt direkt nach der Ass-Stapel-Regel).

## 13er-Stapel inspizieren (Issue #41)

Ein Tap auf einen der beiden 13er-Stapel (Reserve, beide Spieler-Slots) öffnet in allen vier Layouts dieselbe Ansicht (`BaseGameView.drawReserveInspectOverlay`, zentral in der Basis-View): Gesamtanzahl der Karten, alle aufgedeckten Karten vergrößert – **oberste zuerst, mit vollständiger Identität** – und die Gegner-Karten klar gekennzeichnet („Gegner“-Label unter aufgedeckten Gegner-Karten, Anzahl-Zeile für die verdeckten). Ein beliebiger Tap schließt die Ansicht wieder; der Spielzustand bleibt dabei unverändert. Die Ansicht ist rein lesend: Während sie offen ist, startet kein Drag, Klopfen/„Stopp!“ und Undo feuern nicht – und umgekehrt stört der Hook keine dieser Interaktionen. Inspezieren ist auch am Zug des Gegners bzw. des Computergegners möglich. Die Inhaltsaufbereitung liegt bewusst testbar außerhalb der View in `ReserveInspection`/`Pile.reserveInspection()` (`ReserveInspectionTest`).

**Regelfrage-Entscheidung – verdeckte Gegner-Karten:** Verdeckte Gegner-Karten auf dem 13er-Stapel werden **nur als Anzahl** angezeigt, nie mit Identität (Farbe/Rang). Begründung: Die Identität einer verdeckten Karte ist nach den Streitpatience-Regeln keine zulässige Information; würde die Ansicht sie zeigen, könnte im Online-Multiplayer ein Spieler Information von der Anzeige des gegnerischen Geräts mitnehmen bzw. ein Bluff des Gegners wäre aufdeckbar, ohne eine Karte zu spielen. Aufgedeckte Karten (eigene wie gegnerische) sind dagegen ohnehin offen auf dem Tisch sichtbar und werden vollständig mit Identität angezeigt.

## KI-Gegner: Schwierigkeitsgrade (Issue #17)

Im Einzelspieler-Modus („Gegen Computer spielen“) ist der Computergegner in drei Stufen spielbar. Die Auswahl steht im Startmenü unter der Computergegner-Checkbox (Leicht / Mittel / Schwer), wird pro Partie übernommen und dauerhaft in den Preferences gespeichert (`GameStateStore`, Schlüssel `aiDifficulty`, Standard: **Mittel**). Während der Partie zeigt die HUD-Leiste die aktive Stufe an (z. B. „Computer (Mittel) ist am Zug“).

Die Stufen unterscheiden sich nur in der **Auswahl** unter den regelkonformen Zügen (`AiPlayer.bestMove()`), nicht in der Zug-Validierung:

| Stufe | Zugauswahl |
|---|---|
| **Leicht** | eigene friedfertige Anfänger-KI (`EasyAi`): bewertete eigene Abbau-Züge, keine Streit-Züge gegen den Menschen; nur 25 % wählen direkt den besten Zug, sonst kommt ein zufälliger bewerteter Zug als Fehler. Übersieht Pflichtzüge und ruft nie „Stopp!“ |
| **Mittel** | wählt deterministisch den besten aktuellen Greedy-Score, ohne Zufallsauswahl, Zug-Simulation oder Wissen über verdeckte Folgekarten. Angriffe werden um 25 % reduziert; Phasen-Modi greifen erst ab 6 Restkarten Unterschied |
| **Schwer** | unverändert: beste Zugauswahl mit Zugplanung und Simulation, voller Gegenzug-Bewertung (#31), Ausgrab-Ketten und Phasen-/Rennbewertung ab 4 Restkarten Unterschied (#35) |

Bei Score-Gleichstand eigener Ass-Stapel-Züge (99er) geht außerdem die Karte vom Dreizehner (Reserve) vor der Handkarte, wenn sie aufgedeckt und sofort spielbar ist (Issue #36). Schlägt ein KI-Schritt wiederholt fehl, bricht die View den Endlos-Retry nach drei Fehlversuchen ab und gibt den KI-Zug ab (Issue #36).

Nur EASY zieht seine Zufälligkeit aus einem seeded `Random` (Konstruktor-Parameter von `AiPlayer`), damit Unit-Tests deterministisch sind (`AiDifficultyTest`); im Spiel bekommt jede Partie ein frisches Seed. MEDIUM und HARD wählen deterministisch. Die Stufe ist bewusst **nicht** Teil von `Game.serialize()`/Parcel – das Format bleibt für Multiplayer und alte Spielstände unverändert.

## Layouts und Aktions-Buttons (Konsistenz, Issue #29)

Es gibt vier Spielfeld-Layouts (klassisch, Zonen, Extra, Extra senkrecht). **Referenz für die Darstellung ist das Extra-Layout (horizontal, `ExtraGameView`)**; alle Layouts nutzen dieselben Symbole, Platzierungen und Größen für die Aktions-Buttons:

- **HUD-Leiste oben** (in allen vier Layouts identisch, `BaseGameView.drawHud` bzw. `GameViewRenderer.drawHud`): Zurück-Pfeil (←) ganz links, Settings-Zahnrad (⚙) direkt daneben (je mind. 48 dp Touchfläche), Timer mittig (m:ss, startet bei jeder neuen Partie neu), Zugstatus rechts, Trennlinie unten.
- **Aktionsleiste unten** (in allen vier Layouts identisch): einziger Button „Klopfen“ („Stopp!“-Ruf) als flache Pille über die volle Breite, desaturiert solange kein Stopp-Anspruch offen ist.
- **End-Screen** (in allen vier Layouts dieselbe `EndScreen`-Instanz): Buttons „Neues Spiel“ (hervorgehoben) und „Zum Menü“.
- **Einstellungen / Zurück** öffnen in allen Layouts dieselben Ziele (SettingsActivity bzw. Startmenü), verdrahtet in `MainActivity`.

**Dokumentierte Ausnahmen (bewusste Alleinstellungsmerkmale):**

- **Klassisches Layout:** HUD-Icons und -Texte in Weiß auf dem grünen Tisch (statt Dunkel auf Hell); Karten der Gegner-Zone stehen kopfüber (180°); im Online-Multiplayer sieht Spieler 1 das Brett an der Mittelachse gespiegelt (180°-Gegenübersitzen, `GameView.mirrorLayout`); Suit-Symbole als Slot-Hintergrund; Rückgängig als **Zwei-Finger-Tap-Geste** (kein Button, `GameDragController`); Detail-Overlay per Tap auf eine lange Reihe.
- **Zonen-Layout:** HUD-Zugstatus aus Sicht des lokalen Spielers inkl. Stopp-Hinweis.
- **Extra-Senkrecht:** Klopfen feuert ohne Vorab-Prüfung des Stopp-Anspruchs (`stoppRequiredForKnock = false`; die Claim-Prüfung macht `MainActivity`); engere Karten-Lücken in den Blöcken; Häuser fächern horizontal.
- **Extra-Layouts:** Accessibility-Klick (`performClick`) öffnet die Einstellungen (`ExtraBaseGameView`).

## Release-Prozess

Releases laufen automatisch über GitHub Actions (`.github/workflows/release.yml`), ausgelöst durch einen **Tag-Push** (`v*`) oder manuell per `workflow_dispatch`.

### Versionierungsschema

- **Tag:** `v<Major>.<Minor>[.<Patch>]` (z. B. `v1.2.3` oder `v0.1`; fehlender Patch zählt als 0, Suffix wie `-rc1` erlaubt)
- **versionCode:** `Major * 10000 + Minor * 100 + Patch` → `v1.2.3` = `10203`, `v0.1` = `100` (Minor und Patch müssen < 100 sein, sonst kollidieren die Codes – die CI weist solche Tags ab, Issue #27)
- Die Version wird aus dem Tag geparst und als `-PversionCode` / `-PversionName` an den Build übergeben

### Ablauf (CI)

1. Keystore wird aus dem GitHub Secret `KEYSTORE_BASE64` wiederhergestellt, Passwörter aus Secrets in `keystore.properties` geschrieben
2. `./gradlew testDebugUnitTest lintDebug` – **keine Release-APK ohne grüne Unit-Tests und Lint**
3. `./gradlew assembleRelease` baut und signiert die APK
4. Aus der APK wird `version.json` erzeugt (Tag, versionName, versionCode, **SHA256**, APK-Dateiname)
5. Ein GitHub Release wird erstellt mit **APK + `version.json`** als Assets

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
