# Streitpatience – AGENTS.md

> **Projekt:** Android-Kartenspiel Streitpatience für zwei Spieler
> **Ziel:** Voll funktionsfähige Android-App mit Selbst-Update, korrekter Spiel-Logik und guter UX
> **Standort:** `G:\Software Development\Streitpassions`
> **Repository:** `https://github.com/jin-gonzu/Streitpassions`
> **Hauptbranch:** `master`

Diese Datei beschreibt Architektur, verbindliche Konventionen, Checks und Projekt-Erkenntnisse. Sie dupliziert keine vollständigen Quelldateien mehr: Bei Abweichungen sind der aktuelle Code und die tatsächlichen Konfigurationsdateien maßgeblich.

---

## Projektübersicht

- **Plattform:** Native Android-App, vollständig in Kotlin
- **Min-SDK:** API 26 (Android 8.0 Oreo)
- **Compile-SDK:** API 37 – **Target-SDK:** API 35 (Android 15)
- **Java:** 17
- **Gradle Wrapper:** 9.9.4
- **Android Gradle Plugin:** 9.5.3 (Built-in Kotlin, siehe Build-Hinweise unten)
- **Kotlin:** 2.5.0
- **Paket:** `com.example.streitpatience`
- **Ausrichtung:** Hochformat

### Verbindliche UI-Konvention

- **Spielbrett:** Custom View mit Canvas-Zeichnung (`GameView`, klassisches Layout – die Zusatz-Layouts sind seit Issue #73 entfernt), programmatisch ohne XML-Layout für das Spielfeld.
- **Neben-Screens:** Startmenü, Einstellungen, Splash und Dialoge verwenden XML-Layouts aus `res/layout/` und `findViewById`.
- **ViewBinding:** Projektweit deaktiviert (`viewBinding = false`).
- **Jetpack Compose:** Nicht verwenden.

### Wichtige Module

- `Game.kt`, `GameRules.kt`: Spielzustand, Zugvalidierung, Hausregeln, Stopp, Sieg und Remis.
- `AiPlayer.kt`: KI-Aktionsauswahl über `chooseAction()` und Ausführung über `executeNext()`.
- `AiAction.kt`, `AiDifficulty.kt`: KI-Aktionen und die vier Stufen EASY, MEDIUM, HARD, EXPERT.
- `AiScoring.kt`, `AiOpponentReply.kt`, `AiDigChains.kt`, `AiHeuristics.kt`, `AiBoardKey.kt`: ausgelagerte Bewertung und Zustandsschlüssel.
- `GreedyAi.kt`: Greedy-Auswahl für MEDIUM und HARD; `EasyAi.kt` und `KiStrategy.kt` halten Kompatibilität zur früheren Strategie-API.
- `ai/core/`: `AiPolicy`, Legal-Move-Generierung, Loop-Schutz, Ausführungs- und Diagnosebausteine.
- `ai/policy/EasyPolicy.kt`: lernfreundliche EASY-Strategie.
- `ai/policy/ExpertPolicy.kt`: Stufe EXPERT – deterministische Beam-Suche mit Rollout-Bewertung über komplette Zugzyklen (Details im Abschnitt KI-Architektur).
- `BaseGameView.kt`, `GameView.kt` (mit `GameViewRenderer.kt`, `GameDragController.kt`, `BoardLayout.kt`): Spielfeld-View – nur noch das klassische Layout (Issue #73).
- `LayoutSettings.kt`: Persistenz der App-Einstellungen (Kartenstil, Zug-Hinweise, Debug-Drop-Zonen, KI-Geschwindigkeit; ehemals auch Layout-Auswahl).
- `MoveHistory.kt`: Undo-Historie und Parcelable-Wiederherstellung.
- `multiplayer/`: Online-Multiplayer über TCP/Relay-Server (`GameConnection`, `TcpGameConnection`, `MultiplayerManager`, `MultiplayerProtocol`); Bluetooth ist entfernt.
- `update/`: `ReleaseInfo.kt` und `UpdateManager.kt` für GitHub-Releases.
- `app/src/test/`: JUnit-Tests einschließlich Headless-KI-Simulation.
- `simulate-ai.sh`, `simulations/`: reproduzierbare KI-Simulationen, Presets und der Benchmark-Pool.
- `.github/workflows/`: `unit-tests.yml`, `branch-apk.yml`, `release.yml`; dazu `.github/dependabot.yml` (wöchentliche Updates, Actions auf Commit-SHAs gepinnt).

Die weiterführenden Stände auf `expert-ki` und `feature/online-multiplayer` sind nicht im aktuellen `master` enthalten. Dokumentation immer gegen den tatsächlich ausgecheckten Branch prüfen.

---

## KI-Architektur und Verhalten

- `AiPlayer.chooseAction(game)` wählt eine Aktion, ohne sie auszuführen; `executeNext(game)` führt sie aus.
- Die Karten-Zugauswahl liegt hinter `AiPolicy`: EASY verwendet `EasyPolicy`, MEDIUM und HARD `GreedyAi`, EXPERT `ExpertPolicy`.
- HARD-Zugplanung, Fallbacks und Stopp-Ruf bleiben zentral in `AiPlayer` koordiniert. Bewertung, Gegenzüge und Ausgrab-Ketten sind in eigenen Klassen ausgelagert.
- **EXPERT** (`ai/policy/ExpertPolicy.kt`): deterministische Beam-Suche mit Rollout-Bewertung auf Zug-Granularität. Pro Aktion: legale Züge mit der HARD-Heuristik vorsortieren (Top 12), Fallback-Baseline bewerten (Aufdecken/Ablegen/Passen), pro Kandidat auf einer `StateSnapshot`-Kopie den kompletten Zugzyklus simulieren (eigener Zug, Stopp-Check, greedy Rest des eigenen Zuges, kompletter gegnerischer Zug durch einen echten `AiPlayer` in HARD-Stärke via `takeTurn`, eigener Stopp-Anspruch), dann statische Eval (Restkarten-Differenz ×1000, Reserve-Differenz ×300, Fortschritts-Mobilität ×100 – seit 2026-12-30 nur Züge, die eigene Restkarten abbauen oder den Gegner belasten (`isProgressMove`), nichtlinearer Endgame-Term). Gespielt wird nur, was den Fallback strikt schlägt; strenger Loop-Schutz; Tableau-Shuffle-Deckel 6/Zug via `AiTurnContext.tableauShuffles`; deterministisches Arbeitsbudget pro Entscheidung in Aktions-Einheiten (Kandidat/Snapshot/eigene Aktion/Gegner-Aktion ×3, Default 100) begrenzt die Zahl bewerteter Kandidaten in komplexen Stellungen (Latenz-Deckel, bewusst kein Wall-Clock – erhält die Bit-Identität der Simulationen). Terminalzustände (Sieg/Niederlage/Remis) haben eigene Werte. Pflichtzüge erzwingt `AiPlayer.chooseAction` für EASY und EXPERT (Stopp-Regel). Latenz (Desktop-JVM, n=3820 Entscheidungen auf identischen Positionen, 2026-12-30): avg 28 ms, p99 297 ms, max 1067 ms. Seit 2026-12-29 im Startmenü als vierte Schwierigkeits-Pille wählbar (Layout `start_menu.xml` + `StartMenuController.difficultyButtons`); seit 2026-12-30 heißt sie in der UI **„Unfair“** (interne Bezeichner bleiben EXPERT) und ist **freischaltpflichtig**: ausgegraut/gesperrt, bis der Mensch mindestens eine Partie gegen HARD gewonnen hat (geräteweit; Bestandsschutz: wer EXPERT bereits gespeichert hatte, bleibt freigeschaltet via `GameStateStore.grandfatherUnfairIfExpertSaved`). Die Bilanz pro KI-Stufe führt `ScoreStore` (recordAiGame/aiStatsFor/hasBeaten, eigener Prefs-Schlüssel `aiScores`, Spieler-JSON-Format unverändert) und zeigt das Startmenü unter den Pillen an; solange die Stufe gesperrt ist, erklärt ein Gold-Hinweis (`menu_ai_difficulty_lock_hint`) die Freischalt-Bedingung.
- EASY verwendet standardmäßig `easyBestMoveProbability = 0.65`, `easyRandomCandidateCount = 3` und `easyMaxTableauShuffles = 4` aus `AiConfig.kt`.
- EASY spielt keine Streit-Züge auf gegnerische Stapel, führt offene Foundation-Pflichtzüge regelkonform aus und ruft niemals „Stopp!“.
- Nur EASY verwendet einen seeded `Random`; MEDIUM und HARD wählen deterministisch.
- Ass-Stapel werden in fester Reihenfolge **Herz → Karo → Kreuz → Pik** belegt (`FOUNDATION_SUIT_ORDER` in `AiHeuristics.kt`).
- `AiPlayer.onActionChosen` ist ein optionaler Diagnose-Hook. Er feuert in `executeNext()` nach der Wahl und vor der Ausführung; Default ist `null`.
- `ProgressClassifier` in `ai/core/ProgressClassification.kt` wird aktuell von der **Simulations-Diagnose** verwendet, nicht von `EasyPolicy`.

Spielregeln, `Game.kt`, UI oder andere KI-Stufen nicht im Rahmen einer einzelnen Policy-Änderung mit umbauen.

---

## Remis und Multiplayer

- Maßgeblich ist die **Dreifachwiederholung** in `Game.kt`, nicht die frühere automatische Blockade-zu-Remis-Regel. `isBlocked()` dient nur noch der Diagnose.
- Gezählt werden vollständige Stellungen einschließlich Karten-Offenheit, Regeln, Stopp-Status und Spieler am Zug über einen SHA-256-Schlüssel.
- Beim dritten Vorkommen setzt `drawOfferPending` eine menschliche Partie pausierend aus; `MainActivity` öffnet den Remis-Dialog.
- **Annehmen:** `acceptDrawOffer()` setzt `isDraw`. **Ablehnen:** `declineDrawOffer()` setzt die Wiederholungszählung auf 0, ohne die aktuelle Stellung als neue Wiederholung zu zählen.
- Ohne UI-Callback und in KI-vs-KI wird das Angebot automatisch angenommen.
- Zählung und Angebot sind in JSON, Parcel und `restoreFrom()` enthalten. Ein vorhandener Sieg hat Vorrang.
- Aktueller Stand: Online-Multiplayer (TCP) mit `MultiplayerProtocol.VERSION = 7` und `GameRules.RULES_JSON_VERSION = 4`. Raum bleibt bei Verbindungsverlust offen (Lobby-Nachrichten `peer_left`/`peer_joined`, Rejoin mit freiem Spieler-Slot); Raum-Host-Rolle (Code sehen, Neustart-Recht) ist entkoppelt vom Spieler-Index.
- Multiplayer-Security: Der Server relayed nur `hello`/`new`/`state`/`bye`/`stopp`; reservierte Lobby-Typen und fehlerhaftes JSON werden verworfen. Die App verbindet immer mit TLS (TLS-Schalter entfallen, `connectOnline` ohne tls-Parameter); der Transport lehnt Klartext in Release-Builds generell ab, in Debug-Builds nur zu lokalen Adressen (`CleartextTargetPolicy`, nur noch von Unit-Tests genutzt). Absolute Fristen: 15 s für den Join und 30 min je weiterer Zeile. Gepuffert wird vor der ersten vollen Besetzung nur `hello` (16 Ki Zeichen/Raum, 256 Ki global); Outbound-Queues sind auf 32 Zeilen und 1 MiB pro Peer begrenzt.

---

## Build-, Manifest- und Release-Konfiguration

Verbindliche Dateien:

- `build.gradle.kts`, `app/build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`
- `gradle/wrapper/gradle-wrapper.properties`
- `app/src/main/AndroidManifest.xml`
- `app/proguard-rules.pro`
- `.github/workflows/release.yml`

Wichtige aktuelle Einstellungen:

- Versionsproperties heißen **`VERSION_CODE` und `VERSION_NAME`** (Großschreibung).
- `SplashActivity` ist Launcher; `MainActivity` ist nicht exportiert. Beide erzwingen Hochformat und behandeln `orientation|screenSize|keyboardHidden`.
- `FileProvider` verwendet `${applicationId}.fileprovider` und `res/xml/file_paths.xml`.
- AGP 9 nutzt **Built-in Kotlin**: Das Plugin `org.jetbrains.kotlin.android` wird nicht angewendet; die KGP-Version (2.5.0) ist im Root-`build.gradle.kts` per `apply false` deklariert gepinnt. `kotlin { compilerOptions { ... } }` steht im `android`-Block der App.
- Das Manifest enthält **kein `<uses-sdk>`** mehr (AGP 9 verbietet SDK-Angaben dort); `minSdk`/`targetSdk`/`compileSdk` stehen ausschließlich in `app/build.gradle.kts`.
- CI-Actions sind auf Commit-SHAs gepinnt (Dependabot hält sie aktuell); Secrets in `release.yml` werden per `env` statt direkter Interpolation übergeben.
- Berechtigungen umfassen Internet/Netzwerkstatus und APK-Installation (Bluetooth-Berechtigungen sind mit dem Bluetooth-Multiplayer entfernt).
- Release-Builds aktivieren Minify und ShrinkResources. Eigene Proguard-Regeln sind bewusst minimal; keine Blanket-Keeps wieder einführen.
- Release-Signierung erfolgt über eine nicht eingecheckte `keystore.properties` mit `storeFile`, `storePassword`, `keyAlias` und `keyPassword`.

### Versionierung

- Tag-Format: `vX.Y` oder `vX.Y.Z`, optional mit Suffix wie `-rc1`; fehlender Patch zählt als 0.
- Version-Code: `Major * 10000 + Minor * 100 + Patch`.
- Minor und Patch müssen kleiner als 100 sein; die CI weist andere Tags wegen möglicher Code-Kollisionen ab.
- Beispiele: `v1.2.3` → `10203`, `v0.1` → `100`.

### Release-Ablauf

`.github/workflows/release.yml` validiert Tag und Keystore, führt `testDebugUnitTest lintDebug` aus, baut mit `-PVERSION_CODE` und `-PVERSION_NAME`, erzeugt `version.json` mit SHA256 und veröffentlicht APK plus Metadaten als GitHub Release.

`ReleaseInfo.kt` verwendet `jin-gonzu/Streitpassions`. `UpdateManager.kt` prüft `version.json`, lädt per `DownloadManager`, verifiziert SHA256 und installiert über `FileProvider`.

Benötigte GitHub Secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

---

## Checks für Worker

| Art der Änderung | Befehl |
|---|---|
| Kotlin-Logik | `./gradlew compileDebugKotlin` |
| UI | `./gradlew compileDebugKotlin` |
| Änderung mit Test | `./gradlew testDebugUnitTest --tests "<Klasse>"` |
| Große Umbauten | `./gradlew assembleDebug` |
| Release-relevante Änderung | `./gradlew testDebugUnitTest lintDebug assembleRelease` |
| Dokumentation | Diff und Verweise prüfen; bei gemischten Code-Änderungen zusätzlich die passenden Tests |

**Regel:** kleinster Check, der die Änderung abdeckt; nicht blind den Vollbuild für eine einzelne Zeile verwenden.

---

## Nützliche Befehle

### Gradle und ADB

```bash
./gradlew assembleDebug
./gradlew assembleRelease
./gradlew assembleRelease -PVERSION_CODE=10000 -PVERSION_NAME=1.0.0
./gradlew testDebugUnitTest
./gradlew lintDebug

adb devices
adb install app/build/outputs/apk/debug/app-debug.apk
adb logcat | grep -i "Streitpatience\|UpdateManager"
```

### Aktueller Git-Workflow

Direkte Merges nach `master` sind im Projekt vorgesehen; ein Pull Request ist nicht zwingend.

```bash
git checkout master
git pull --ff-only origin master
git merge --no-edit <branch>
git push origin master
```

### Release-Tag

```bash
git tag -a v1.0.0 -m "Release 1.0.0"
git push origin v1.0.0
```

---

## KI-Simulationen

Die Skripte sind für **Git Bash** ausgelegt und wiederverwendbar committed:

```bash
# Standard: 10 Partien HARD vs HARD, Seeds ab 1, höchstens 150 Aktionen
./simulate-ai.sh

# Beispiel: zwei EASY-Partien
AI_SIM_GAMES=2 AI_SIM_SEED=1 AI_SIM_P0=EASY AI_SIM_P1=EASY ./simulate-ai.sh

# Preset: 20 Partien EASY vs EASY, höchstens 300 Aktionen
./simulations/easy-long.sh
```

Weitere Presets: `easy-medium-sequences.sh`, `hard-seed-1.sh`, `hard-turn-limit.sh`.

Wichtige Umgebungsvariablen: `AI_SIM_GAMES`, `AI_SIM_SEED`, `AI_SIM_P0`, `AI_SIM_P1`, `AI_SIM_MAX_ACTIONS`, `AI_SIM_MAX_TURN_ACTIONS`, `AI_SIM_ALLOW_LONG` sowie die Regel-Schalter `AI_SIM_STOPP`, `AI_SIM_MUST_PLAY`, `AI_SIM_SEQUENCES`, `AI_SIM_WASTE_PLAYABLE` und `AI_SIM_AUTO_REVEAL`.

- Standardfenster: **150 Aktionen**. Größere Fenster benötigen ausdrücklich `AI_SIM_ALLOW_LONG=true`; `easy-long.sh` verwendet derzeit 300.
- Diagnostische Vergleiche mit 1000 Aktionen sind davon getrennte ausdrückliche Läufe, kein neuer Standard.
- `LIMIT` bedeutet nur „Simulationsfenster erreicht“ und ist kein Remis.
- Berichte: `app/build/reports/ai-vs-ai/` mit `summary.txt`, `results.txt`, `draw-*.txt`, `limit-*.txt` und `failure-*.txt`.
- Diagnose: spielergetrennte Zähler F/V/VF/S = Fortschritt / vermeidbar / vermeidbar friedlich / Sackgasse; Ausgaben als `diag0`/`diag1`, `diagnose=...` und `DIAGNOSE`.
- Simulationsberichte unter `app/build/` sind Build-Artefakte und werden nicht committed.

### Benchmark „Herausforderer vs HARD“

- `simulations/benchmark-seeds.txt`: 500 Kandidaten-Seeds als SplitMix64-Kette ab Master-Seed `0x5EED20261228` – gestreut über den vollen 64-Bit-Raum, keine Konsequenzen (konsekutive Seeds können korrelierte Blätter liefern).
- `simulations/benchmark-baseline.sh`: HARD-vs-HARD-Baseline auf den Kandidaten (Fenster 1000, 1 Partie pro Seed – bei identischen KIs ist der Sitz irrelevant) und neutraler Filter zum eingefrorenen Pool: nur entschiedene Partien, 250–700 Schritte, Verlierer-Rest ≤ 35 (kein Blowout). Archiv: `app/build/reports/ai-vs-ai-benchmark/baseline-<timestamp>/`. Filter-Grenzen per `AI_BENCH_*`-Env überschreibbar.
- `simulations/benchmark-pool.txt`: eingefrorener Pool (Stand 2026-12-29: 384 Seeds). Wird **vor** jedem Herausforderer eingefroren und hängt nur von der Mirror-Baseline ab – niemals nach Herausforderer-Ergebnissen filtern (Zirkularität).
- `AiVsAiSimulationTest` akzeptiert zusätzlich `AI_SIM_SEED_FILE` (ein Seed pro Zeile, `#`-Kommentare/Leerzeilen werden übersprungen).
- Herausforderer-Messung: auf dem eingefrorenen Pool in **beiden Sitzen** (P0/P1 getauscht – verschiedene Algorithmen sind nicht sitzaustauschbar), Fenster 1000; triviale Siege (<100 Züge) separat ausweisen. Seeds 1–50 gelten als Dev-Set, der Pool als gehaltenes Test-Set.
- Baseline 2026-12-29 (500 Kandidaten): 214:209 Siege, 75 REMIS, 2 LIMIT, 0 Fehler; Filter 384 behalten / 77 ungeeignet / 7 Länge / 32 Blowout; Pool-Partien 266–688 Schritte (Ø 426), Sitze 194:190; Determinismus-Stichprobe (5 Seeds) bit-identisch.
- `simulations/match.sh`: Match-Messung eines Herausforderers gegen einen Gegner in beiden Sitzen mit Archiv und Aggregation (Wilson-95%-KI, Remis, Ø Schritte, triviale Siege). Env: `AI_MATCH_CHALLENGER` (Pflicht), `AI_MATCH_OPPONENT` (Default HARD), `AI_MATCH_GAMES`/`AI_MATCH_SEED` oder `AI_MATCH_SEED_FILE`, `AI_MATCH_WINDOW`, `AI_MATCH_TRIVIAL_BELOW`.
- EXPERT-Messungen 2026-12-29 (Dev-Seeds 1–50, beide Sitze, 100 Partien, Fenster 1000): vs HARD **74 % Siege** (Wilson 64,6–81,6 %), 10 Niederlagen, 14 Remis, 2 Limits; vs MEDIUM 77 % (HARD selbst: 57 %); vs EASY 91 % (HARD selbst: 86 %). Entwicklungsreihe der Suche: 37 → 50 → 63 → 66 → 74 %. Latenz ~26 ms/Zug (Desktop-JVM).
- **Finale Pool-Messung 2026-12-29** (eingefrorener Pool, 384 Seeds × 2 Sitze = 768 Partien, Fenster 1000): **68,4 % Siege** (525/768, Wilson 65,0–71,6 %), 139 Niederlagen, 92 Remis, 12 Limits, 0 triviale Siege (<100 Züge), Ø 369 Schritte; 454 Stopp-Claims gegen HARD, 0 gegen EXPERT. Pass 1 (EXPERT als p0) 66,1 %, Pass 2 (als p1) 70,6 %. Dev→Pool-Differenz (74 → 68 %) zeigt teilweises Dev-Overfitting; das Ziel >75 % wurde auf dem gehaltenen Pool nicht erreicht. Archiv: `app/build/reports/ai-vs-ai-benchmark/match-20261229-155623/`.
- **EXPERT-Überarbeitung 2026-12-30** (Commit `a892b59`, aus Live-Spiel-Analyse Mensch vs EXPERT): Mobilitäts-Term zählt nur noch Rest-Fortschritte (`isProgressMove`: eigene Hand-/Ablage-/Reserve-Karten verlassen oder Gegner-Stapel belasten – reine Tableau-Umsortierung zählt nicht mehr); neu deterministisches Arbeitsbudget pro Entscheidung in Aktions-Einheiten (Kandidat 1 / Snapshot 3 / eigene Aktion 1 / Gegner-Aktion ×3, Default 100) – teure Kandidaten verbrauchen mehr Budget, in komplexen Stellungen werden weniger bewertet; bewusst kein Wall-Clock (Bit-Identität der Simulationen). Loop-Guard unverändert (akkumuliert bereits alle Zug-Zustände; Log-„Oszillationen“ waren verschiedene Karten zweier Decks). Dev-Messung vs HARD (Seeds 1–50, beide Sitze, 100 Partien): **70,0 %** (70/100, Wilson 60,4–78,1 %), 12 Niederlagen, 16 Remis, 2 Limits – innerhalb der Konfidenzintervalle der 74-%-Baseline (n=100, SE ≈ 4,5 Prozentpunkte; Zwischenstand Config A mit Gegner-Gewicht 1: 71,0 %). Latenz auf identischen Positionen (HARD-vs-HARD-Verlauf, n=3820 Entscheidungen, Desktop-JVM): avg 43,0→28,1 ms, p50 12→10 ms, p99 547→297 ms, max 1745→1067 ms, nur 12/3820 >500 ms. Laufzeit pro Partie: alt ~6–7 s → neu ~4,7–5,2 s (100-Partien-Matches: 8:44 min bzw. 7:51 min). **Pool-Messung auf dem eingefrorenen Pool ausstehend** (gestartet 14:45:54, vom Nutzer vorzeitig gestoppt; Archiv-Reste `match-20261230-144554/` ohne verwertbare Teilergebnisse).

---

## Referenzen

- [README.md](README.md): Features, Build-Anleitung und Release-Prozess
- [TODO.md](TODO.md): offene Aufgaben und manuelle Validierung
- [Android Manifest](app/src/main/AndroidManifest.xml)
- [App Build](app/build.gradle.kts)
- [Release Workflow](.github/workflows/release.yml)
- [Proguard-Regeln](app/proguard-rules.pro)
- [DownloadManager](https://developer.android.com/reference/android/app/DownloadManager)
- [FileProvider](https://developer.android.com/reference/androidx/core/content/FileProvider)
- [App-Versionierung](https://developer.android.com/studio/publish/versioning)
- Inspiration für Self-Update: [jin-gonzu/Sodoku-App](https://github.com/jin-gonzu/Sodoku-App)

---

## Aktualisierungen

| Datum | Änderung | Verantwortlich |
|---|---|---|
| undatiert | AGENTS.md erstellt | Mistral Vibe |
| undatiert | Self-Update-System integriert | Mistral Vibe |
| undatiert | Hochformat und minSdk 26 festgelegt | Mistral Vibe |
| 2026-12-12 | Tag-Formate `vX.Y` und `vX.Y.Z` erlaubt; fehlender Patch zählt als 0 | Mistral Vibe |
| 2026-12-13 | UI-Konvention für Custom Views und XML-Neben-Screens präzisiert | Mistral Vibe |
| 2026-12-23 | Online-Multiplayer über Relay-Server (`server/`-Modul, `TcpGameConnection`, Online-Dialog) | Mistral Vibe |
| 2026-12-24 | Remis- und KI-Simulations-Erkenntnisse dokumentiert | Mistral Vibe |
| 2026-12-24 | EASY-Messkampagne und Fortschrittsdiagnose dokumentiert | Mistral Vibe |
| 2026-12-24 | `refactoring/ki-aufteilung` per Fast-forward in `master` integriert | Mistral Vibe |
| 2026-12-24 | README und AGENTS.md an `master` angeglichen; veraltete Codevorlagen durch Datei-Referenzen ersetzt | Mistral Vibe |
| 2026-12-24 | Bluetooth-Multiplayer vollständig entfernt (nur noch TCP/Online); master in `feature/online-multiplayer` gemergt | Mistral Vibe |
| 2026-12-24 | Startmenü-Buttonbereich überarbeitet: Online-Hosten/-Beitreten als Sekundär-Reihe (`bg_menu_secondary.xml`), KI-vs-KI-Debug-Button als dezenter Text-Button unter dem Highscore-Panel, einheitlich 12dp-Abstände | Mistral Vibe |
| 2026-12-24 | Online-Buttons im Startmenü mit dezentem Gold-Ton (`menu_gold_soft`) und Kartensymbolen im Text versehen (Herz = hosten, Karo = beitreten, wie das Pik beim Spielen-Button) | Mistral Vibe |
| 2026-12-24 | Online-Dialog (`dialog_online.xml`) ins Onboarding-Design gehoben: Custom `Dialog` statt `AlertDialog`, Kopf mit ♥/♦-Icon-Kasten und Modus-Titel, beige Eingabefelder (`bg_onboarding_input.xml`), TLS-Switch, Terrakotta-Primärbutton; Warte-/Fehlerdialoge weiter Stock-AlertDialogs | Mistral Vibe |
| 2026-12-24 | Fix: „Spiel beenden“ verwirft den Spielstand-Checkpoint sofort (`clearSavedGame` im Exit-Confirm) und `saveGameState` entfernt bei `gameStarted=false` alte Checkpoints – beendete Partien starten nach App-Neustart nicht mehr wieder | Mistral Vibe |
| 2026-12-24 | Security-Härtung Online-Multiplayer (TDD, rot-grün): `Game.deserialize` zweiphasig mit Validierung (Spieler-Indizes, Rang 1–13, Owner 0–1, Stapelzahlen, lastStopp-Indizes) plus striktem Modus am MP-Empfangsrand (Karten-Eindeutigkeit); Client-Zeilenlimit (OOM-Schutz) in `TcpGameConnection`; `SecureRandom`-Raumcodes und Namens-Sanitizing in `MultiplayerProtocol`; Server: Connection-Cap (64), Join-Rate-Limit pro IP (30/60 s, `rate_limited`), Keystore-Passwort nur via Env/Datei (`ServerConfig`) | Mistral Vibe |
| 2026-12-24 | Online-Dialog abbrechbar gemacht: Tippen neben den Dialog oder Zurück-Taste schließen ihn; `OnDismissListener` räumt die `mpDialog`-Referenz auf; Warte-/Fehlerdialoge bleiben bewusst nicht abbrechbar | Mistral Vibe |
| 2026-12-24 | Multiplayer-Info-Dialoge (Warten/Verbinden/Reconnect/Fehler) ins Onboarding-Design gehoben: gemeinsames Layout `dialog_mp_info.xml` + `showInfoDialog`-Helper statt Stock-AlertDialogs, Raumcode als großer Code-Kasten, Terrakotta-Primärbuttons; Button-Semantik unverändert | Mistral Vibe |
| 2026-12-25 | Multiplayer-Schnellpaket nach Security-Test: serverseitige Relay-Allowlist und Client-Lobby-Zustandsmaschine, Hello-only-Puffer mit globalen Limits, absolute Lesefristen, byte-begrenzte asynchrone Outbound-Queues, Rate-Limit-Cleanup und Namensfilter; Release nur TLS, Debug-Cleartext nur lokal | Mistral Vibe |
| 2026-12-25 | Feature „Partie teilen“ (Branch `feature/join-link`): Join-Link als https-App-Link (`JoinLink.kt`, Format `https://<domain>/join?server=…&room=…[&tls=1]`), intent-filter mit `autoVerify` am `SplashActivity` (Domain aus `joinLinkHost` in `app/build.gradle.kts`, speist Manifest-Placeholder + `BuildConfig.JOIN_LINK_HOST`), Link wird in `MainActivity` geparst und öffnet den vorbefüllten Online-Dialog; Teilen-Button (`ACTION_SEND`) in `dialog_mp_info.xml` für Warten/Reconnect (Produktiv-Schaltung: siehe nächster Eintrag) | Mistral Vibe |
| 2026-12-25 | Fix: „Link teilen“-Button im Warte-Dialog war unsichtbar (Text nie gesetzt, nur `tools:text` im Layout) – `showInfoDialog` setzt jetzt `R.string.mp_share_button` | Mistral Vibe |
| 2026-12-25 | TLS-Pflicht in der App: TLS-Schalter aus `dialog_online.xml` entfernt, `OnlineSettings` ohne TLS-Flag, `MultiplayerManager.connectOnline` ohne tls-Parameter (immer TLS), Join-Link ohne `&tls=1` (alte Links mit Flag werden weiter geparst, Flag ignoriert), Default-Port 8443 statt 8080, Server-Hinweis auf TLS-Beispiel umgestellt. Transport (`TcpGameConnection` mit tls-Parameter, `CleartextTargetPolicy`, Debug-Overlay) und Server bewusst unverändert (Entscheidung: nur App-Ebene) | Mistral Vibe |
| 2026-12-25 | Join-Link produktiv geschaltet: Link-Domain `jin-gonzu.github.io` (GitHub Pages, Repo `jin-gonzu.github.io`, Source `main`/`(root)`, HTTPS erzwungen) mit veröffentlichter `assetlinks.json` (SHA256-Fingerprint gegen Release-APK v1.5.0 verifiziert) und Fallback-Seite unter `/join`; leere `.nojekyll`-Datei im Pages-Repo nötig (Jekyll ignoriert `.well-known`); `joinLinkHost` in `app/build.gradle.kts` umgestellt, `compileDebugKotlin` + `JoinLinkTest` grün | Mistral Vibe |
| 2026-12-26 | UI/UX-Review-Batch (Issues #66–#72, Branch `ui-ux-review`): #69 EndScreen-Gewinner in Gold mit Spieler-Farb-Chip; #72 Update-Dialoge mit GitHub/SHA-256-Hinweis; #68 Stopp-/Remis-Dialoge ins Card-Design migriert (neues `dialog_stopp.xml`, Remis nutzt `dialog_exit_confirm.xml` wieder, alle Texte in `strings.xml`); #66 Hausregeln-Abfrage erst nach der ersten Partie (neues `hasPlayedGame`-Flag, Info-Dialog `showRulesHintDialog`, Onboarding abbrechbar) plus Hausregeln-Button im Startmenü; #67 Regeln-Ansicht (`showRulesDialog` + `rules_content.xml`) im ⋮-Menü und als Text-Button im Startmenü; #71 Layout-Auswahl aus dem UI entfernt (`layoutMode` fest `CLASSIC`, Einstellungen-Kacheln/Sketch-Layouts/Strings entfernt – komplette Layout-Entfernung in Issue #73) plus Einstellungen-Button im Startmenü (Zweier-Reihe mit Hausregeln); #70 EndScreen-Textgrößen auf `sp` umgestellt (`computeTextSizes` mit Clamping + Panel-Guard, `EndScreenTest` erweitert) und TalkBack-Knoten für Canvas-Buttons (`CanvasButtonA11yHelper`/`ExploreByTouchHelper` in `BaseGameView`, gemeinsame `perform*`-Aktionspfade für Touch und Accessibility). Verifikation: 672 Unit-Tests grün, `lintDebug` ohne Fehler/neue Warnungen, `assembleDebug` grün. Offene #65-Restpakete als Einzel-Issues angelegt | Mistral Vibe |
| 2026-12-26 | UI/UX-Runde 2 (Branch `ui-ux-rest`, inkl. Merge von `vibe/ui-first-slice`): #78 UI-Begriff vereinheitlicht auf „Klopfen“ (alle „Stopp!“-UI-Texte umgestellt, hartkodierte Texte als String-Ressourcen ausgelagert; Code-Bezeichner/Protokoll unverändert); #80 Undo-Button in der Aktionsleiste nur gegen die KI (rechts 1/3, Klopfen 2/3, sonst Klopfen volle Breite; Zwei-Finger-Tap komplett entfernt; TalkBack-Knoten `A11Y_UNDO`); #75 Startmenü scrollbar mit fixiertem „Spielen“-Footer, Online-Dialog mit ScrollView + `DialogScrollFix`, interaktive Controls auf ≥48dp; #77 Spielernamen auf 20 Zeichen begrenzt (`ScoreStore.MAX_NAME_LENGTH`, `maxLength` auf Startmenü- und Online-Dialog-Feldern, `MultiplayerProtocol.sanitizeDisplayName`), Gewinnertexte/13er-Titel ellipsisiert, TalkBack-Knoten `A11Y_RESULT` mit vollem Ergebnistext; Merge `vibe/ui-first-slice` (Stapel-Beschriftungen + Count-Chips, kompakter HUD-Status) mit subsequentem Fix: Chips werden pro Zone geclampt und mit Mindestabstand gelayoutet (überlappen keine Panel-Ränder mehr); KI-Geschwindigkeits-Segment horizontal über volle Breite umstrukturiert. Hilfe-(Zug-Hinweise)-Default auf aus gestellt. Verifikation: 675 Unit-Tests grün, `assembleDebug` grün, Optik auf Emulator verifiziert | Mistral Vibe |
| 2026-12-27 | Issue #73 „Komplette Layout-Entfernung“: `ZonesGameView.kt`, `ExtraGameView.kt`, `ExtraVerticalGameView.kt`, `ExtraBaseGameView.kt` und das `LayoutMode`-Enum gelöscht; `MainActivity` verdrahtet nur noch `GameView` (classic); `LayoutMode.kt` in `LayoutSettings.kt` umbenannt und um die Layout-Anteile reduziert (KI-Geschwindigkeit/Kartenstil/Hilfe bleiben, Prefs-Name unverändert); in `BaseGameView` die nur von den Zusatz-Layouts genutzten Teile entfernt (`drawHud`-Wrapper, `scheduleHudInvalidation`, `drawZoneFrame`, `INK`); `ZONE_MARGIN`/`ZONE_RADIUS`/`ZONE_PAD` aus `BoardLayout.kt` entfernt; verwaister String `zone_turn_computer` gelöscht (`zone_timer_format`/`zone_turn_*` bleiben, werden von `drawTopBar`/`hudStatus` genutzt). Verifikation: 707 Unit-Tests grün, `compileDebugKotlin`/`assembleDebug`/`lintDebug` grün | Mistral Vibe |
| 2026-12-27 | UI/UX-Runde 3 (Issues #85, #83, #76, #84, alle auf `master` gepusht): #85 Gegnerzug zwei Farben (Start Gold `#FFD166` gestrichelt/dünn, Ziel Hellblau `#90CAF9` kräftig, Form-Unterschied als nicht-farblicher Hinweis; neue Farbe `highlight_opponent_move_start`); #83 Online-Dialog umgebaut (Host ohne Raumcode-Feld – Code entsteht beim „Raum erstellen“ und erscheint im Warte-Dialog; Server in aufklappbarer Sektion „Erweiterte Einstellungen“ mit Last-Used und Auto-Aufklappen bei Validierungsfehler; Join-Pflichtfeld unverändert); #76 Canvas-Schriftskalierung (Karten-Texte über `computeCardTextSizes` mit Faktor `scaledDensity/density`, Clamping [1.0, 1.3] + Fit-Clamp auf 52 % Kartenbreite; TopBar-Status mit PO-Hybrid: einzeilig mit max. ~10 % Shrink zuerst – bei font_scale 1.0 exakt Release-Aussehen –, sonst zweizeiliger Umbruch bei voller Größe via `wrapStatusText`/`selectStatusTextLayout`, vertikaler Guard, Ellipsize nur noch als letztes Netz; neuer TalkBack-Knoten `A11Y_STATUS`); #84 Reserve-Inspektion als CardWhite-Dialog (`ReserveInspectDialogController` + `dialog_reserve_inspect.xml`, Callback `onReserveInspectClick`, scrollbares Raster mit 64dp-Karten, Auto-Close bei jeder Zustandsänderung über `onLocalAction`). Verifikation: 707 Unit-Tests grün, `lintDebug` grün, alle UI-Änderungen auf Emulator optisch geprüft (inkl. font_scale 1.0/1.3/1.5) | Mistral Vibe |
| 2026-12-27 | #84 Follow-up (PO-Feedback): Reserve-Dialog-Footer auf „Offen: N Karten“ / „Verdeckt: M Karten“ reduziert – verdeckte Gegnerkarten kommen regulär nicht vor; Gegner-Anzahl-Zeile entfernt, `faceDownOpponentCount`/`opponentTotalCount`/`opponentFaceUpCount` aus dem Modell entfernt; „Gegner“-Labels unter aufgedeckten Gegner-Karten im Raster bleiben (PO-Entscheidung); KDoc `ReserveInspection.kt` und README angeglichen | Mistral Vibe |
| 2026-12-27 | Post-#73-Cleanup: Tote Member in `BaseGameView` entfernt (−606 LOC: Basis-`onTouchEvent`-Skelett inkl. exklusiver Felder, `pileAreaRect`, `stoppRequiredForKnock`, komplette Zeichen-Kette `drawTalon`…`drawDraggedCards`, `drawKnockPill`/`drawActionsShading`/`drawEndScreenOverlay`/Basis-`drawOpponentMoveHighlight`, `cardArt`, `GOLD`/`FAN_STEP`, unverdrahteter Callback `onAfterAction`; `hitCardIndex`/`clearCardArtCache` nur noch abstrakt – Geometrie-Vertrag, TalkBack-Komplex, `drawTopBar`/`hudStatus` und alle verdrahteten Callbacks bleiben) sowie in `CardArt` (`drawCardShadow`, `MODERN_SHADOW_ALPHA`, `backResourceKey`); Nachzügler `accent_orange` (colors.xml) und `CARD_RADIUS` (BoardLayout.kt) entfernt, KDoc-Reste in GameView/GameViewRenderer bereinigt. Ungenutzte Resources entfernt (Lint UnusedResources: `activity_main.xml`, Joker-PNGs, `ic_launcher_foreground.xml`, Strings `undo_label`/`menu_button`/`settings_section_misc`/`settings_open`) – Lint-Warnungen 147→135, 0 UnusedResources. Verifikation: 707 Unit-Tests grün, Emulator-Smoke-Test aller Touch-Pfade (Zurück/Exit-Dialog, ⋮-Menü, Reserve-Dialog, Hand-Aufdecken inkl. regelkonformer Stopp-Auslösung, Drag & Drop, Undo, deaktivierter Klopfen-Button) | Mistral Vibe |
| 2026-12-28 | CI-Fix `SocketPeerTest` (Linux-Windows-Determinismus): Die Queue-Tests setzten voraus, dass der Writer nach einer großen Zeile im `write()` blockiert bleibt – unter Linux passen Megabyte-Zeilen in die Loopback-Puffer, der Writer leert die Queue sofort (POISON-Test rot, Byte-Queue-Test flaky). `paar()` in `SocketPeerTest.kt` nimmt jetzt optionale kleine Sende-/Empfangspuffer (4096 Bytes, Empfangspuffer vor dem Connect); die drei betroffenen Tests nutzen sie. Verifikation: 5× `:server:test` grün im Linux-Container (Temurin 17), Windows grün, CI auf master grün. Release **v1.5.4** (Tag neu gesetzt, da v1.5.3-Lauf am alten Commit scheiterte; v1.5.3-Tag zeigt weiter auf 645b0b2, kein Release veröffentlicht) | Mistral Vibe |
| 2026-12-28 | Fix „Host spielt im Online-Multiplayer gegen den Computer“: `Game.newGame()` setzt die Modus-Flags `vsAi`/`aiVsAi` bewusst nicht zurück (Startmenü setzt `vsAi` vor jedem lokalen Start selbst) – stand nach einer KI-Partie noch `vsAi=true` im geteilten Game-Objekt, ließ `isAiTurn()` die lokale KI für Spieler 1 ziehen und `inputAllowed()` die eigene Eingabe sperren; der serialisierte Zustand mit `vsAi=true` übernahm den Fehler auf dem Gast. Neu: `Game.clearAiModes()` setzt beide Flags zurück, aufgerufen in `MainActivity` bei `onSessionStarted` und nach jedem Remote-Deserialisieren in `onRemoteState` (zusätzlich Schutz vor präpariertem `vsAi=true` des Peers). Verifikation: `compileDebugKotlin` grün, volle Suite 734 Tests grün inkl. 3 neuer Regressionstests in `GameTest` | Mistral Vibe |
| 2026-12-29 | Benchmark-Infrastruktur für „KI schlägt HARD in >75 %“: `AiVsAiSimulationTest` mit `AI_SIM_SEED_FILE` (Seed-Liste statt Konsequenz, 2 neue Unit-Tests); `simulations/benchmark-seeds.txt` (500 SplitMix64-Kandidaten ab Master-Seed `0x5EED20261228`, gestreut über den 64-Bit-Raum); `simulations/benchmark-baseline.sh` (HARD-vs-HARD-Baseline, Fenster 1000, 1 Partie/Seed, neutraler Filter → eingefrorener `simulations/benchmark-pool.txt`: entschieden, 250–700 Schritte, Verlierer-Rest ≤ 35; Archiv unter `app/build/reports/ai-vs-ai-benchmark/`). Baseline auf 500 Kandidaten: 214:209 Siege, 75 REMIS, 2 LIMIT, 0 Fehler → Pool 384 Seeds (77 ungeeignet, 7 Länge, 32 Blowout); Determinismus-Stichprobe (5 Seeds) bit-identisch. Methodik: Pool vor dem Herausforderer einfrieren (keine Zirkularität), Herausforderer später in beiden Sitzen auf dem Pool, triviale Siege (<100 Züge) separat ausweisen; Seeds 1–50 = Dev-Set. Verifikation: 8 Tests der Klasse grün, Smoke-Lauf Seed-File-Modus, Filter gegen Alt-Daten validiert (37/8/0/5) | Mistral Vibe |
| 2026-12-29 | Neue KI-Stufe **EXPERT** (`ai/policy/ExpertPolicy.kt`): deterministische Beam-Suche (Top-12-Kandidaten) mit Rollout-Bewertung über komplette Zugzyklen auf `StateSnapshot`-Kopien; echter HARD-`AiPlayer` als Gegnermodell (`takeTurn`), Fallback-Baseline-Vergleich, strenger Loop-Schutz, Tableau-Shuffle-Deckel 6/Zug, statische Eval mit Restkarten-/Reserve-/Mobilitäts-/Endgame-Termen. Verdrahtung: `AiDifficulty.EXPERT` (Schwellen wie HARD), `AiPlayer.moveStrategy`-When, Pflichtzug-Gate für EXPERT, Label-String `ai_difficulty_expert` (kein UI-Button). Neu: `simulations/match.sh` (beide Sitze, Wilson-KI), 6 Tests in `ExpertPolicyTest`. Dev-Messung (Seeds 1–50, beide Sitze): vs HARD 74 % Siege (Wilson 64,6–81,6 %), vs MEDIUM 77 % (HARD: 57 %), vs EASY 91 % (HARD: 86 %) – Generalisierungs-Kontrollläufe widerlegen reines HARD-Overfitting. Latenz ~26 ms/Zug. Verifikation: volle Suite 742 Tests grün, 0 Failures | Mistral Vibe |
| 2026-12-30 | EXPERT-Überarbeitung nach Live-Spiel-Analyse (Mensch vs EXPERT, Seed 1850650686109623150, Log unter `app/build/reports/spielverlauf/`): Mobilitäts-Term zählt nur Rest-Fortschritte (`isProgressMove`), deterministisches Arbeitsbudget (Aktions-Einheiten, Gegner-Aktionen ×3) gegen Latenz-Spitzen; Loop-Guard unverändert (funktionierte bereits – „Oszillationen“ im Log waren Karten zweier Decks). Dazu aus anderer Session (Commit `f918a4b`): Undo gegen KI nimmt letzten Menschen-Zug inkl. aller danach erfolgten KI-Züge zurück (`undoToLastHumanMove`, auch während des KI-Zugs), KI-Zug-Fliganimation (300 ms), Debug-Seed-Eingabe im Startmenü (Default 1850650686109623150); eigene Nacharbeit `8dcdd8c` (KDoc-Tippfehler). Messungen: Dev vs HARD 70,0 % (Wilson 60,4–78,1, innerhalb der 74-%-Baseline-KI); Latenz identische Positionen n=3820: avg 43,0→28,1 ms, p99 547→297 ms, max 1745→1067 ms; Partie-Laufzeit ~6–7 s → ~4,7–5,2 s. Pool-Messung ausstehend (vorzeitig gestoppt). Verifikation: volle Suite 749 Tests grün (2 neue Tests in `ExpertPolicyTest`), `assembleDebug` grün, APK auf Emulator installiert | Mistral Vibe |
| 2026-12-30 | Vollendete Ass-Stapel (13 Karten, Ass bis König) werden im Spielfeld wie im realen Spiel umgedreht markiert: statt des Königs liegt der Kartenrücken oben (Farbe = Owner des Asses, das beim Umdrehen zu oberst kommt). Neu: `Game.isFoundationComplete(pile)` (Typ-Prüfung, da auch der Dreizehner-Stapel 13 Karten hat); Zeichnung in `GameViewRenderer.drawPileCards` über eine synthetische verdeckte Karte (funktioniert in beiden Kartenstilen CLASSIC/MODERN); während Snap-/KI-Animation auf den Stapel wird noch die darunterliegende Karte gezeigt, der Rücken erscheint erst mit dem König. Verifikation: volle Suite 756 Tests grün (5 neue in `FoundationCompleteTest`), `compileDebugKotlin` grün; Optik am Gerät noch nicht geprüft | Mistral Vibe |
| 2026-12-30 | KI-Stufe EXPERT heißt in der UI jetzt **„Unfair“** (nur Anzeigename in `strings.xml`, interne Bezeichner/Simulationen unverändert) und ist **freischaltpflichtig**: Startmenü-Pille ausgegraut/gesperrt bis zum ersten Sieg des Menschen gegen HARD (geräteweit, Remis zählt nicht; Bestandsschutz für bereits gespeicherte EXPERT-Spieler via `GameStateStore.grandfatherUnfairIfExpertSaved`, Flag `unfairUnlocked`). Neu: Bilanz pro KI-Stufe in `ScoreStore` (`recordAiGame`/`aiStatsFor`/`hasBeaten`, eigene Serialisierung unter Prefs-Schlüssel `aiScores` – garantiertes Spieler-JSON-Format von `serialize()` unverändert), Anzeige als Zeile unter den Schwierigkeits-Pillen (`menu_ai_difficulty_stats`); `GameStateStore.recordResult` um optionalen `aiDifficulty`-Parameter erweitert, `MainActivity.recordFinishedGame` übergibt die Stufe nur bei lokalen KI-Partien (Mensch = Spieler 0). UI-Feedback ergänzt: Gold-Hinweis `menu_ai_difficulty_lock_hint` („Unfair ist noch gesperrt: Gewinne einmal gegen Schwer, um die Stufe freizuschalten.“, String `ai_difficulty_locked_hint` mit Stufen-Labels als Parameter) nur sichtbar im KI-Modus und solange gesperrt. Verifikation: volle Suite 774 Tests grün (18 neue in `ScoreStoreTest`/`GameStateStoreTest`), `compileDebugKotlin`/`assembleDebug`/`lintDebug`/`assembleRelease` grün (2 neue UseKtx-Warnungen auf neuen `prefs.edit()`-Aufrufen – gleiches, im Projekt akzeptiertes Muster wie die 31 Bestandsfälle); Release-APK auf neuem AVD `Streitpassions_Release` (API 35, emulator-5556) installiert und per Screenshot geprüft: Pille ausgegraut, Hinweis sichtbar, Tap ohne Auswirkung; Optik im freigeschalteten Zustand noch nicht am Gerät geprüft | Mistral Vibe |

---

## Projekt-Notizen

### Aktueller Stand

- **Hausregeln:** In `GameRules.kt` implementiert und in der README beschrieben; Änderungen nur auf ausdrücklichen Wunsch.
- **Querformat:** Vorerst nur Hochformat.
- **Self-Update:** Implementiert.
- **Min-SDK:** API 26.
- **Manuelle EASY-Lernbarkeits-Validierung:** Weiter offen; Checkliste in `TODO.md`, bisher nicht menschlich validiert.

### Remis- und KI-Simulations-Erkenntnisse (2026-12-24)

- Die Remis-Regel nicht zur Ergebnis-Kosmetik abschalten. Echte Sackgassen und vermeidbare KI-Schleifen können gemischt vorkommen.
- Bei 1000 Aktionen und 100 Seeds ergab EASY/EASY 42 Siege, 51 `REMIS`, 7 `LIMIT`. HARD/EASY in beiden Seitenversionen über 200 Partien ergab 169 HARD-Siege, 9 EASY-Siege, 20 `REMIS`, 2 `LIMIT`, 0 Fehler.
- In den zehn untersuchten Remis-Endständen von EASY (p0) gegen HARD (p1) hatten nur fünf HARD-Seiten insgesamt eine Restkarte; bei allen fünf war nach dem Aufdecken nur die eigene Ablage als Parkaktion verfügbar.
- Eine begrenzte kooperative Suche fand für HARD bei Seeds 12/57/60 Fortschritte nach 5/7/20 Aktionen, bei Seeds 59/88 keinen bis Tiefe 20. Das beweist nicht, dass die aktuelle KI diese Pfade findet.
- Die später gebaute Fortschrittsdiagnose protokolliert legale Alternativen über `onActionChosen` vor jeder Aktion; eine Auswertung nur des Endzustands reicht für diese Klassifikation nicht.

### EASY-Feinschliff-Messkampagne (2026-12-24)

integriert in `master` mit `9e9b628`; Experiment- und Revert-Commits der Mess-Session wurden nicht in die Haupt-History übernommen.

- **Diagnose-Infrastruktur:** `ProgressClassifier` mit FOUNDATION / REST_REDUCTION / REVEAL / FOLLOW_UP / NONE, `onActionChosen`-Hook und `AiDiagnosisRecorder`. Damaliger Stand: 25 neue Tests, Suite 589 grün, Debug und Release kompiliert.
- **Nebenwirkungsfreiheit:** Finale Läufe mit Diagnose reproduzierten die Baseline bit-identisch: EASY/EASY 18/24 Siege, 51 `REMIS`, 7 `LIMIT`, `SCHRITTE=46860`; HARD(p0)/EASY 84/5, 10 `REMIS`, 1 `LIMIT`; EASY(p0)/HARD 4/85, 10 `REMIS`, 1 `LIMIT`; jeweils 0 Fehler.
- **1-Ply-Metrik:** Etwa 98 % der EASY-„vermeidbar“-Fälle hatten nur eine Streit-Alternative. Streit-Quellen in den Endspiel-Berichten: etwa 55 % Hand, 27 % Waste/Reserve, 31 % Tableau.
- **Streit-Abbau vor Fallback verworfen:** VERMEIDBAR sank um 83 % (1997 → 346), aber EASY/EASY-`REMIS` stieg 51 → 66 und gegen HARD 20 → 50; 55/100 Seeds kippten überwiegend von Sieg zu Remis.
- **Weitere Hebel verworfen:** Slot-Swap-Vorfilter entfernen blieb im Rauschbereich und erzeugte mehr sichtbare Shuffles. Sechs `AiConfig`-Varianten bewegten `REMIS` nur zwischen 51 und 66; mehr Determinismus verschlechterte auf 61–63. Ein klassenbeschränkter Zufallspool verletzte die getestete EASY-Zufalls-Invariante.
- **Strukturbefund:** Untersuchte Remis-Endspiele waren überwiegend regelgeforcede Sackgassen mit `legale=1, fortschrittAlts=0`. Der Fallback aus Aufdecken/Parken/Wenden/PASS ist regelkonform; die Dreifachwiederholung beendet die Schleife.
- **Entscheidung:** Dead-End-Remis als regelkorrekt akzeptieren. `EasyPolicy.kt` und `EasyPolicyTest.kt` blieben bei der Integration unverändert gegenüber `8f809ca`; kein begrenzter 2-Ply-Vorausschau und keine Regeländerung.

---

*Letzte Aktualisierung: 2026-12-30*
