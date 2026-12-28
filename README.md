# Streitpatience

**Streitpatience** ist ein Kartenspiel für zwei Spieler als native Android-App – vollständig in Kotlin, gebaut mit einer Custom View (`GameView`) statt Jetpack Compose. Beide Spieler spielen gegeneinander an einem gemeinsamen Spieltisch (Hochformat), mit Ansage-Logik („Stopp!" bei übersehenen Pflichtzügen), Lernhinweisen und Remis-Erkennung über Dreifachwiederholung.

| | |
|---|---|
| **Plattform** | Android |
| **Sprache** | Kotlin (100 %) |
| **Min-SDK** | API 26 (Android 8.0 Oreo) |
| **Target-/Compile-SDK** | API 35 (Android 15) |
| **Java** | 17 |
| **UI** | Custom Views + XML-Neben-Screens (kein Compose) |
| **Ausrichtung** | Hochformat |

## Features

- 2-Spieler-Streitpatience mit vollständiger Spiel-Logik (`Game.kt`) und Unit-Tests (`GameTest.kt`)
- **KI-Gegner mit drei Schwierigkeitsgraden** (Leicht / Mittel / Schwer, Issue #17) – Auswahl im Startmenü, Anzeige im Spiel
- **Online-Multiplayer** für zwei Geräte über einen Relay-Server (Host/Gast mit Raumcode, Zustands-Sync inkl. Hausregeln und Stopp-Anspruch mid-turn, `MultiplayerProtocol`, `TcpGameConnection`; Server: `server/`-Modul)
- **Multiplayer-Härtung:** Die App verbindet immer mit TLS (der TLS-Schalter ist entfallen, kein Klartext mehr); der Transport lehnt Klartext in Release-Builds generell ab. Der Relay-Server lässt nur Spiel-Nachrichten zu und begrenzt Puffer, Lesefristen und Outbound-Queues.
- **Klassisches Spielfeld-Layout** (`GameView`) mit konsistenten Aktions-Buttons (Issue #29) – die früheren Zusatz-Layouts (Zonen, Extra, Extra senkrecht) sind seit Issue #73 komplett entfernt
- **13er-Stapel inspizieren** (Issue #41/#84): Tap auf einen 13er-Stapel (Reserve) öffnet einen CardWhite-Dialog mit Kartenanzahl, allen aufgedeckten Karten (oberste zuerst, ohne zusätzliche Besitzer-Markierung) sowie „Offen“-/„Verdeckt“-Anzahlen im Footer; Schließen-Button, Zurück-Taste oder Tippen neben den Dialog schließen ihn, der Spielzustand bleibt unverändert
- Drag & Drop auf einem selbst gezeichneten Spieltisch (`GameView.kt`), gültige Ziele werden beim Ziehen hervorgehoben
- **Gegnerzug-Highlight:** Start- und Zielfeld des zuletzt gegnerischen Zuges (KI oder Multiplayer-Gegner) werden farbig markiert (`Game.lastMove`, blau)
- **Rückgängig (Undo)** über die Zug-Historie (`MoveHistory.kt`), auch nach Rotation/Prozess-Tod (Parcelable, Issue #20)
- **Kartenstil** wählbar (Modern / Klassisch); im Release-Build nur Modern, klassisch nur in Debug (Issue #28, #18)
- **Remis durch Dreifachwiederholung:** Beim dritten Vorkommen derselben vollständigen Stellung pausiert eine menschliche Partie und öffnet einen Dialog. **Annehmen** beendet die Partie als Remis, **Ablehnen** setzt den Wiederholungszähler auf 0 und lässt sie weiterspielen; KI-vs-KI nimmt automatisch an. Die frühere automatische Blockade-zu-Remis-Regel ist entfernt.
- **Lern- und Sichtbarkeitshilfen:** zweizeiliger „Stopp! möglich"-Hinweis auch im Release sowie feste KI-Ass-Stapel-Reihenfolge **Herz → Karo → Kreuz → Pik**.
- **Headless-KI-Simulationen:** KI-gegen-KI-Läufe mit reproduzierbaren Seeds, `REMIS`-/`LIMIT`-Zustandsberichten und Fortschrittsdiagnose über `simulate-ai.sh` und die Presets in `simulations/`.
- **Selbst-Update-System:** Prüft beim Start auf neue GitHub-Releases, lädt die APK per `DownloadManager` herunter, verifiziert die SHA256-Prüfsumme gegen `version.json` und installiert über den `FileProvider`

## Barrierefreiheit

**TalkBack und andere Screenreader werden derzeit nicht unterstützt.** Insbesondere das selbst gezeichnete Spielfeld (`GameView`) ist nicht vollständig für Screenreader zugänglich; Karten, Stapel und Spielaktionen können nicht zuverlässig vorgelesen oder bedient werden. Die App ist daher aktuell nicht für die Nutzung mit TalkBack ausgelegt.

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
├── .github/workflows/
│   ├── release.yml                 # Tests, Lint, signierter Release-Build bei Tag-Push
│   ├── unit-tests.yml              # Unit-Tests bei jedem Push und Pull Request
│   └── branch-apk.yml              # Tests + Debug-APK für den Refactoring-Branch
├── app/src/main/java/com/example/streitpatience/
│   ├── Game.kt                     # Spiel-Logik, Stopp, Sieg und Dreifachwiederholung
│   ├── GameRules.kt                # Regel-Validierung + Hausregeln
│   ├── AiPlayer.kt                 # KI-Aktionsauswahl und -ausführung
│   ├── AiAction.kt / AiDifficulty.kt
│   ├── AiScoring.kt / AiOpponentReply.kt / AiDigChains.kt
│   ├── AiBoardKey.kt / AiHeuristics.kt / MovePrioritizer.kt
│   ├── GreedyAi.kt / EasyAi.kt / KiStrategy.kt
│   ├── ai/core/                    # Policy-API, Legal Moves, Loop-Schutz, Diagnose
│   ├── ai/policy/EasyPolicy.kt     # Lernfreundliche EASY-Strategie
│   ├── BaseGameView.kt             # Gemeinsame Basis der Spielfeld-View
│   ├── GameView.kt                 # Klassisches Spielfeld-Layout (einzige View, Issue #73)
│   ├── LayoutSettings.kt           # Persistenz (Kartenstil, Hilfe, KI-Tempo)
│   ├── GameViewRenderer.kt / GameDragController.kt
│   ├── CardArt.kt / CardStyle.kt   # Kartengrafiken + Bitmap-Cache
│   ├── MainActivity.kt / SplashActivity.kt
│   ├── StartMenuController.kt / SettingsController.kt
│   ├── MoveHistory.kt              # Zug-Historie für Undo + Parcel
│   ├── MultiplayerController.kt    # Online-Multiplayer-Dialoge
│   ├── OnlineSettings.kt           # Server/Name (persistiert)
│   ├── GameStateStore.kt           # Persistenz (Prefs, Spielstand, Score)
│   ├── multiplayer/                # Multiplayer (Protokoll + TCP-Verbindung)
│   └── update/                     # ReleaseInfo und UpdateManager
├── app/src/test/                   # Unit-Tests (JUnit)
├── docs/screenshots/               # Vektor-Rekonstruktionen der Spielfelder
├── simulations/                    # Wiederverwendbare KI-Simulations-Presets
├── simulate-ai.sh                  # Headless-KI-Simulation (Git Bash)
├── server/                         # Online-Relay-Server (Kotlin/JVM, siehe server/README.md)
├── build.gradle.kts
├── gradle.properties               # VERSION_NAME / VERSION_CODE
├── TODO.md                         # Offene Aufgaben
└── AGENTS.md                       # Architektur, Konventionen und Projekt-Notizen
```

## Bauen

### Voraussetzungen

- **Android Studio** (aktuelle Version) oder ein JDK 17 + Android SDK mit API 35
- Min-SDK 26 – zum Testen reicht ein Emulator oder Gerät mit Android 8.0+

### Android Studio

1. Repository klonen bzw. Ordner öffnen (`File → Open`)
2. Gradle-Sync abwarten (Android Studio kümmert sich um SDK & Wrapper)
3. `Run ▶` drücken oder `app → assembleDebug` über die Gradle-Toolbox bauen

### Kommandozeile (Gradle Wrapper, Gradle 8.7)

```bash
# Debug-APK bauen
./gradlew assembleDebug

# Release-APK bauen (signiert, wenn keystore.properties vorhanden)
./gradlew assembleRelease -PVERSION_CODE=10000 -PVERSION_NAME=1.0.0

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

Im Spiel lässt sich im Überlauf-Menü (⋮) der TopBar unter „Hausregeln“ ein Dialog mit allen fünf Regeln öffnen (Übernehmen speichert sofort via `GameSettings`, Abbrechen verwirft). Sie gelten pro Gerät, werden beim Start einer Partie übernommen und im Online-Multiplayer mit dem Spielzustand synchronisiert (`Game.serialize()` führt die Regeln mit, `GameRules.RULES_JSON_VERSION = 4`); gemischte App-Versionen werden bereits am Protokoll-Handshake abgewiesen (`MultiplayerProtocol.VERSION = 5`).

**Karten vom eigenen Ablagestapel spielen** (`wasteCardsPlayable`, Standard: an)

Hausregel des Product Owners („In meinen Regeln darf man auch immer Karten von Waste nehmen und legen“): Die oberste aufgedeckte Karte der eigenen Ablage (Waste) darf jederzeit als Zug-Quelle genommen und gelegt werden – auf die Ass-Stapel, das Tableau oder als Streit auf gegnerische Stapel. Ein solcher Zug beendet den Zug nicht, und der eigene Waste bleibt als *Ziel* der Handkarte vorbehalten (Ablegen beendet weiterhin den Zug). Nur die oberste Karte zählt; die darunterliegenden werden erst über das Wenden der Ablage auf die Hand zurückgeholt.

Die Regel greift an allen Stellen gleichzeitig: Zug-Validierung (`isSource()`), Stopp-Pflichtzug-Prüfung (Waste zählt als Pflichtzug-Quelle der Stufe P2: Tableau → Ass-Stapel hat immer Vorrang, danach zählt jeder eigene Stapel – Dreizehner/Waste/Hand), Drag & Drop (der eigene Waste wird greifbar), Zug-Hinweise/Priorisierung (`MovePrioritizer`) und der Computergegner, der Waste-Züge wie Hand- und Dreizehner-Züge bewertet. Bei ausgeschalteter Regel gilt das Standardverhalten der Vollregeln (der Waste bleibt dann als normale Zug-Quelle gesperrt, die P2-Pflichtzug-Prüfung erfolgt direkt nach der Ass-Stapel-Regel).

## 13er-Stapel inspizieren (Issue #41)

Ein Tap auf einen der beiden 13er-Stapel (Reserve, beide Spieler-Slots) öffnet denselben Dialog (Issue #84: CardWhite-Dialog über `ReserveInspectDialogController`): Gesamtanzahl der Karten im Titel, alle aufgedeckten Karten – **oberste zuerst, mit vollständiger Identität und ohne zusätzliche Besitzer-Markierung**. Der Footer zeigt nur noch **„Offen: N Karten“** und **„Verdeckt: M Karten“** (PO-Entscheidung #84). Geschlossen wird über den Schließen-Button, die Zurück-Taste oder einen Tap neben den Dialog; der Spielzustand bleibt dabei unverändert. Die Ansicht ist rein lesend: Während sie offen ist, startet kein Drag, Klopfen/„Stopp!“ und Undo feuern nicht – und umgekehrt stört der Hook keine dieser Interaktionen. Inspezieren ist auch am Zug des Gegners bzw. des Computergegners möglich. Die Inhaltsaufbereitung liegt bewusst testbar außerhalb der View in `ReserveInspection`/`Pile.reserveInspection()` (`ReserveInspectionTest`).

**Ist-Zustand – verdeckte Gegner-Karten (PO-Entscheidung #84):** Verdeckte Gegner-Karten kommen auf dem 13er-Stapel regulär **nicht vor** – verdeckte Reserve-Karten gehören immer dem Stapel-Besitzer. Daher gibt es keine Gegner-Anzahl für verdeckte Karten; verdeckte Karten werden grundsätzlich **nur als Anzahl** gezählt („Verdeckt: M Karten“), nie mit Identität (Farbe/Rang) angezeigt. Aufgedeckte Karten (eigene wie gegnerische) sind dagegen ohnehin offen auf dem Tisch sichtbar und werden vollständig mit Identität, aber ohne zusätzliche Besitzer-Markierung angezeigt.

## KI-Gegner: Schwierigkeitsgrade (Issue #17)

Im Einzelspieler-Modus („Gegen Computer spielen“) ist der Computergegner in drei Stufen spielbar. Die Auswahl steht im Startmenü unter der Computergegner-Checkbox (Leicht / Mittel / Schwer), wird pro Partie übernommen und dauerhaft in den Preferences gespeichert (`GameStateStore`, Schlüssel `aiDifficulty`, Standard: **Mittel**). Während der Partie zeigt die HUD-Leiste die aktive Stufe an (z. B. „Computer (Mittel) ist am Zug“).

Die Stufen unterscheiden sich in der **Auswahl** unter den regelkonformen Zügen (`AiPlayer.chooseAction()`), nicht in der Zug-Validierung. Die Karten-Zugauswahl liegt hinter `AiPolicy`; `KiStrategy` hält die bisherige Strategie-API kompatibel:

| Stufe | Zugauswahl |
|---|---|
| **Leicht** | `EasyPolicy`: friedfertige eigene Abbau-Züge, keine Streit-Züge auf gegnerische Stapel. Standardmäßig 65 % direkt den besten Kandidaten, sonst zufällig einer der besten drei; Loop-Schutz und regelkonformer Fallback, Tableau-Shuffles auf vier begrenzt. Offene Foundation-Pflichtzüge werden ausgeführt, „Stopp!“ wird nie gerufen. |
| **Mittel** | `GreedyAi`: deterministisch den besten aktuellen Greedy-Score, ohne Zufallsauswahl, Zug-Simulation oder Wissen über verdeckte Folgekarten. Angriffe werden um 25 % reduziert; Phasen-Modi greifen erst ab 6 Restkarten Unterschied. |
| **Schwer** | `GreedyAi` plus HARD-Zugplanung in `AiPlayer`: Simulation, volle Gegenzug-Bewertung (#31), Ausgrab-Ketten und Phasen-/Rennbewertung ab 4 Restkarten Unterschied (#35). |

Die KI belegt ihre Ass-Stapel in fester Reihenfolge **Herz → Karo → Kreuz → Pik**. Bei Score-Gleichstand eigener Ass-Stapel-Züge (99er) geht außerdem die Karte vom Dreizehner (Reserve) vor der Handkarte, wenn sie aufgedeckt und sofort spielbar ist (Issue #36). Schlägt ein KI-Schritt wiederholt fehl, bricht die View den Endlos-Retry nach drei Fehlversuchen ab und gibt den KI-Zug ab (Issue #36).

Nur EASY zieht seine Zufälligkeit aus einem seeded `Random` (Konstruktor-Parameter von `AiPlayer`), damit Unit-Tests deterministisch sind (`AiDifficultyTest`); im Spiel bekommt jede Partie einen frischen Seed. MEDIUM und HARD wählen deterministisch. Die Stufe ist bewusst **nicht** Teil von `Game.serialize()`/Parcel – das Format bleibt für Multiplayer und alte Spielstände unverändert.

## Spielfeld-Layout und Aktions-Buttons (Issue #29, #73)

Es gibt nur noch das **klassische Layout** (`GameView` mit `GameViewRenderer`) – die früheren Zusatz-Layouts (Zonen, Extra, Extra senkrecht) sind seit Issue #73 komplett entfernt. Symbole, Platzierungen und Größen der Aktions-Buttons:

- **HUD-Leiste oben** (`GameViewRenderer.drawHud`, TopBar-Inhalt aus `BaseGameView.drawTopBar`): Zurück-Pfeil (←) ganz links, Überlauf-Menü (⋮) rechts (je mind. 48 dp Touchfläche), Timer mittig (m:ss, startet bei jeder neuen Partie neu), Zugstatus-Pille, Trennlinie unten.
- **Aktionsleiste unten**: Button „Klopfen“ („Stopp!“-Ruf) als flache Pille, desaturiert solange kein Stopp-Anspruch offen ist; gegen die KI rechts daneben der **Undo-Button** (Issue #80).
- **End-Screen** (`EndScreen`): Buttons „Neues Spiel“ (hervorgehoben) und „Zum Menü“.
- **Einstellungen / Zurück** öffnen dieselben Ziele (Einstellungs-Dialog über `SettingsController` bzw. Startmenü), verdrahtet in `MainActivity`.

**Bewusste Alleinstellungsmerkmale des klassischen Layouts:**

- HUD-Icons und -Texte in Weiß auf dem grünen Tisch; Karten der Gegner-Zone stehen kopfüber (180°); im Online-Multiplayer sieht der Gast (Spieler 1) seine eigene Zone unten – die Spielerzonen werden vertikal getauscht statt links-rechts gespiegelt (`BoardLayout.bottomPlayer`); Suit-Symbole als Slot-Hintergrund; Rückgängig nur gegen die KI über den **Undo-Button** in der Aktionsleiste (Issue #80, zuvor Zwei-Finger-Tap-Geste); Detail-Overlay per Tap auf eine lange Reihe.

## Release-Prozess

Releases laufen automatisch über GitHub Actions (`.github/workflows/release.yml`), ausgelöst durch einen **Tag-Push** (`v*`) oder manuell per `workflow_dispatch`.

### Versionierungsschema

- **Tag:** `v<Major>.<Minor>[.<Patch>]` (z. B. `v1.2.3` oder `v0.1`; fehlender Patch zählt als 0, Suffix wie `-rc1` erlaubt)
- **versionCode:** `Major * 10000 + Minor * 100 + Patch` → `v1.2.3` = `10203`, `v0.1` = `100` (Minor und Patch müssen < 100 sein, sonst kollidieren die Codes – die CI weist solche Tags ab, Issue #27)
- Die Version wird aus dem Tag geparst und als `-PVERSION_CODE` / `-PVERSION_NAME` an den Build übergeben

### Ablauf (CI)

1. Release-Tag wird validiert und der entsprechende Stand ausgecheckt
2. Keystore wird aus dem GitHub Secret `KEYSTORE_BASE64` wiederhergestellt und mit `keytool` geprüft; Passwörter aus Secrets kommen in `keystore.properties`
3. `./gradlew testDebugUnitTest lintDebug` – **keine Release-APK ohne grüne Unit-Tests und Lint**
4. `./gradlew assembleRelease -PVERSION_CODE=... -PVERSION_NAME=...` baut und signiert die APK
5. Aus der APK wird `version.json` erzeugt (Tag, versionName, versionCode, **SHA256**, APK-Dateiname)
6. Ein GitHub Release wird erstellt mit **APK + `version.json`** als Assets

### Selbst-Update in der App

Die App prüft beim Start `https://github.com/jin-gonzu/Streitpassions/releases/latest/download/version.json` ab. Ist der `versionCode` dort höher als der der installierten App, bietet sie das Update an:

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
- Architektur, Konventionen, Checks und Projekt-Notizen sind in [AGENTS.md](AGENTS.md) dokumentiert
- Tests: `./gradlew testDebugUnitTest` (JUnit)
- CI: `unit-tests.yml` bei jedem Push/Pull Request, `branch-apk.yml` zusätzlich mit Debug-APK für den Refactoring-Branch

### KI-Simulationen (Git Bash)

```bash
# Standard: 10 Partien HARD vs HARD, höchstens 150 Aktionen
./simulate-ai.sh

# Kleiner EASY-Lauf mit anderen Matchup-/Seed-Parametern
AI_SIM_GAMES=2 AI_SIM_SEED=1 AI_SIM_P0=EASY AI_SIM_P1=EASY ./simulate-ai.sh

# Preset: 20 Partien EASY vs EASY, höchstens 300 Aktionen
./simulations/easy-long.sh
```

Ohne `AI_SIM_ALLOW_LONG=true` sind Simulationsfenster auf 150 Aktionen begrenzt; `easy-long.sh` setzt es für sein 300-Aktionen-Fenster selbst. Berichte liegen unter `app/build/reports/ai-vs-ai/` (`summary.txt`, `results.txt` sowie `draw-*.txt`, `limit-*.txt` und `failure-*.txt`). `LIMIT` bezeichnet nur das erreichte Simulationsfenster, nicht ein spielregelkonformes Remis. Die Berichte enthalten spielergetrennte Diagnosen (`diag0`/`diag1`, `diagnose=...`, `DIAGNOSE`) und sind Build-Artefakte, keine Commit-Dateien.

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
