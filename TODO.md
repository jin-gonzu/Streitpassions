# Streitpatience: TODO – Offene Aufgaben

> **Status:** Projekt-Grundgerüst steht. Dies ist die Liste der **noch offenen** Aufgaben.
> **Letzte Validierung:** Alle abgeschlossenen Punkte wurden entfernt.

---

## 🔴 KRITISCH – Self-Update-System implementieren

### Update-Klassen erstellen
- [x] **`app/src/main/java/com/example/streitpatience/update/ReleaseInfo.kt`** erstellen
  - Datenklasse für Release-Metadaten (tag, versionName, versionCode, sha256, apkName)
  - `parse()` für version.json
  - `isNewer()` für Versionsvergleich
  - `VERSION_JSON_URL` auf eigenes GitHub-Repo anpassen (`REPO = "[DEIN_USERNAME]/Streitpassions"`)
  > **Empfohlenes Modell:** GLM 5.3 Flash – Reine Datenklasse mit einfachen Parsing-Methoden, Vorlage in AGENTS.md vorhanden
  > **✅ Erledigt:** Datei vorhanden, alle Anforderungen abgedeckt, Build erfolgreich

- [x] **`app/src/main/java/com/example/streitpatience/update/UpdateManager.kt`** erstellen
  - Zustandsmaschine: Idle → Checking → Available → Downloading → ReadyToInstall / Error
  - `checkForUpdate()`: Holt version.json von GitHub, vergleicht Version-Codes
  - `startDownload()`: DownloadManager mit Fortschritts-Polling
  - `verifySha256()`: Integritätsprüfung der APK
  - `install()`: FileProvider + ACTION_VIEW Intent
  - Guard gegen Doppel-Download (Receiver vorher unregistrieren)
  - Code-Vorlage siehe `AGENTS.md` Abschnitt "Self-Update-System"
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Komplexe Android-Logik mit Coroutines, DownloadManager und Zustandsmanagement
  > **✅ Erledigt:** Datei vorhanden, alle Anforderungen abgedeckt, Build erfolgreich

### Update-UI in MainActivity integrieren
- [x] **`MainActivity.kt` erweitern:**
  - UpdateManager initialisieren (mit CoroutineScope)
  - `checkForUpdate()` beim App-Start aufrufen
  - StateFlow beobachten und Dialoge anzeigen:
    - "Update verfügbar" → Ja/Nein
    - "Download läuft" → Fortschrittsbalken
    - "Bereit zur Installation" → Installieren-Button
    - Fehlermeldungen anzeigen
  - `onResume()`: `tryInstallPending()` aufrufen
  - `onDestroy()`: Receiver unregistrieren
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Mehrere UI-Zustände, Android-Lifecycle-Management und Dialog-Handling
  > **✅ Erledigt:** Integration vorhanden, Optimierungen durchgeführt (destroy()-Methode, Dialog-Verwaltung, onDestroy-Cleanup), Build erfolgreich

---

## 🔴 KRITISCH – Fehlerbehebungen

- [ ] **Unentschieden-Meldung erscheint zu oft:**
  - Aktuell wird `isDraw = true` in `checkWinner()` gesetzt, wenn `isBlocked()` true ist
  - Prüfen, ob die Blockade-Erkennung korrekt funktioniert oder zu früh auslöst
  - Nur bei echter Pattsituation (kein Spieler kann mehr ziehen) anzeigen

---

## 🟠 HOCH – CI/CD & Release-Pipeline

- [x] **`.github/workflows/release.yml`** erstellen
  - Trigger: Tag-Push `v*` oder manueller Dispatch
  - Java 17 + Gradle Build
  - Keystore aus GitHub Secrets laden
  - Version aus Tag parsen (`v1.2.3` → versionCode `10203`)
  - `version.json` generieren mit SHA256 der APK
  - GitHub Release erstellen mit APK + version.json
  - Vorlage siehe `AGENTS.md`
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – Textbasierte YAML-Konfiguration mit klarer Vorlage

- [ ] **GitHub Secrets konfigurieren** (im Remote-Repo):
  - `KEYSTORE_BASE64` (base64 des keystore)
  - `KEYSTORE_PASSWORD`
  - `KEY_ALIAS`
  - `KEY_PASSWORD`
  > **Hinweis:** Manuelle Konfiguration im GitHub-Webinterface – kein Code-Agent nötig

- [ ] **Keystore lokal generieren:**
  ```bash
  keytool -genkeypair -v -keystore boulder-release.keystore \
      -alias streitpassions -keyalg RSA -keysize 2048 -validity 10000
  ```
  > **Hinweis:** Einmaliger Terminal-Befehl – kein Code-Agent nötig

- [x] **Remote-Repository auf GitHub erstellen** und pushen:
  ```bash
  git remote add origin https://github.com/[USERNAME]/Streitpassions.git
  git push -u origin master
  ```
  > **Hinweis:** Manuelle Aufgabe – Terminal-Befehle

- [x] **`.gitignore` erstellen** (Android-Standard):
  ```gitignore
  *.iml
  .gradle/
  .idea/
  build/
  local.properties
  .DS_Store
  keystore.properties
  *.keystore
  .cxx/
  ```
  > **Empfohlenes Modell:** GLM 5.3 Flash – Einfache Textdatei mit Standard-Einträgen

- [x] **Gradle Wrapper vervollständigen:** ✅ Erledigt (12.12.)
  - `gradlew` und `gradlew.bat` Scripts
  - `gradle/wrapper/gradle-wrapper.properties`
  - `gradle/wrapper/gradle-wrapper.jar` ersetzt (war defekt: 169-Byte-HTML-Fehlerseite)
  - Offizielle Gradle-8.5-Scripts installiert, `gradlew` mit LF-Zeilenenden
  - Verifiziert: `./gradlew --version` läuft (Gradle 8.5, JVM 17, Exit-Code 0)

---

## 🟡 MITTEL – Spielregeln vervollständigen

- [x] **"Stopp!"-Regel** in `Game.kt`:
  - ~~Methode `hasMandatoryMove(player: Int): Boolean`~~ Erledigt:
    - `hasMandatoryMove(player)` vorhanden (generischer Check); zusätzlich gezielt `hasFoundationMove(player)`: Pflichtzug = Karte auf Ass-Stapel (auch vom Dreizehner-Stapel)
    - `stoppClaimableFor`: Beim Zugwechsel wird vermerkt, wenn der Spieler noch einen Pflichtzug hatte (`move()` und `tapHand()`-Wechsel)
    - `claimStopp(byPlayer)`: Gegner ruft "Stopp!" → Zug geht an den säumigen Spieler zurück, der den Pflichtzug ausführen muss; Anspruch verfällt beim nächsten Zugwechsel
    - Abschaltbar über `GameRules.stoppRuleEnabled` (Einstellungen), in Parcelable/JSON-Spielstand serialisiert
    - UI: Roter "STOPP!"-Button in `GameView` (unten links), solange der Gegner rufen darf; Statuszeile zeigt "Stopp! ... muss den Pflichtzug ausführen"
    - Tests: `GameStoppTest.kt` (13 Unit-Tests, alle grün)

- [x] **Zugpriorisierung:**
  - ~~Logik in `canMove()` oder separate Methode~~ Erledigt: Separate Methoden in `Game.kt` (lässt `canMove()`/`move()` unangetastet):
    - `MovePriority`-Enum: DREIZEHNER → ASS_STAPEL → TABLEAU → WASTE
    - `movePriority(from, to)`: Priorität eines Zugs (null bei ungültig)
    - `prioritizedMoves()`: alle gültigen Züge sortiert nach Priorität
    - `bestMove()`: höchst-priorisierter Zug (für Auto-Play/Hinweise)
    - `hasHigherPriorityMove(from, to)`: Grundlage für "Stopp!"-Regel
  - Reihenfolge: Dreizehner → Ass-Stapel → Tableau → Waste
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Komplexe Spiel-Logik mit Priorisierungsregeln

- [x] **Startspieler bei gleichem Rang:**
  - In `newGame()`: Wenn `reserves[0].top.rank == reserves[1].top.rank`
  - ~~Farbvergleich oder Zufall entscheiden~~ Erledigt: `Game.determineStartPlayer()` – Rot schlägt Schwarz, gleiche Farbe → Zufall (Tests in `GameTest.kt`)
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – Kleine Logik-Änderung in bestehender Methode

- [x] **Handkarten-Regel klären & implementieren:**
  - Entscheidung (Recherche: pagat.com Crapette/Russian Bank, Zank-Patience-Regeln): **Ja** – eine aufgedeckte Handkarte muss sofort gespielt werden, wenn sie einen regelgerechten Zug hat. Nur wenn sie nirgendwo spielbar ist, darf sie auf den eigenen Ablagestapel (Waste) gelegt werden; diese Ablage beendet den Zug.
  - Implementiert als Hausregel `HandCardRuleOption.MUST_PLAY` in `GameRules.allowsMove()` (sperrt Ablage spielbarer Handkarten auf den eigenen Waste und alle anderen Züge, solange die Handkarte spielbar ist), plus korrigierte `Game.mustPlayHandCard()` / `Game.autoPlayHandCard()`. Standard bleibt `FREE` (in den Einstellungen umstellbar). Tests in `GameRulesTest.kt`.

---

## 🟡 MITTEL – Spielstand & Persistenz

- [x] **`Parcelable` für Spielzustand:**
  - `Game`, `Card`, `Pile` als `Parcelable` implementiert (in `Game.kt`)
  - JSON-Serialisierung (`Game.serialize()`/`deserialize()`) ebenfalls vorhanden
  - Parcelable sichert zusätzlich Zug-Historie (Rückgängig möglich) und Stopp-Status
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Mehrere Dateien mit Android-spezifischem Parcelable-Code

- [x] **`onSaveInstanceState` / `onRestoreInstanceState`** in `MainActivity.kt`:
  - Spielstand beim Drehen des Geräts speichern ✅
  - `onSaveInstanceState`: `putParcelable(KEY_GAME_STATE, game)` (erhält auch Zug-Historie/Stopp-Status)
  - `onRestoreInstanceState`: `gameView.game.restoreFrom(saved)` – Karten landen in den bestehenden Stapel-Objekten, Rückgängig funktioniert nach Wiederherstellung
  - Zusätzlich als Fallback/Netzwerk-Pfad: JSON `Game.serialize()`/`deserialize()` (mit 5 Unit-Tests abgesichert)
  - Namen, Menü-Sichtbarkeit und vsAi werden mitgespeichert
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – Kleine Erweiterung bestehender Lifecycle-Methoden

---

## 🟢 NIEDRIG – UI-Verbesserungen

- [x] **Gültige Ziele beim Ziehen hervorheben** (`GameView.kt`):
  - Während Drag: Ziel-Stapel mit grüner Umrandung markieren
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – Kleine UI-Änderung in bestehender Datei

- [x] **Ungültige Züge animiert zurückspringen lassen:** ✅ Fertig (GameView.kt – ValueAnimator-Rücksprung mit rotem Karten-Rahmen und rot markiertem Ziel-Slot als Hinweis)
  - Karte animiert zur Ursprungsposition zurück
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – Animations-Logik in GameView

- [x] **Lange Reihen lesbar machen:**
  - Antippen zum Ansehen umgesetzt: Tap auf eine Tableau-Reihe (>= 2 Karten) öffnet ein vergrößertes Overlay mit allen Karten, ein weiterer Tap schließt es
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – UI-Improvement mit Gesten-Handling

- [ ] **Abstand zwischen Karten in der Mitte und Karten an der Seite etwas größer und visuell besser darstellen:**
  - z.B. mittels schwarzer Kanten für bessere visuelle Trennung
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – UI-Layout-Anpassungen

- [ ] **Karten in der Mitte sollen immer gleich liegen:**
  - Auf dem Hintergrund soll das entsprechende Symbol (Herz, Karo, Kreuz, Pik) dargestellt werden
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – GameView Layout-Anpassungen

- [ ] **Animationen hinzufügen für das Bewegen von Karten:**
  - Glatte Übergänge beim Ziehen und Ablegen
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – Animations-Logik in GameView

- [ ] **Bessere Karten, Grafiken runterladen:**
  - Professionelle Kartendesigns statt einfacher Text-Darstellung
  > **Hinweis:** Grafikaufgabe – Ressourcen in `res/drawable/` ablegen

- [x] **Kartenfolgen verschieben** (falls Hausregeln es erlauben):
  - Mehrere Karten gleichzeitig ziehen
  - `isRun()`/`canMoveSequence()`/`moveSequence()` in `Game.kt`
  - Multi-Card-Drag in `GameView.kt` (jede Karte einer gültigen Reihe greifbar)
  - Hausregel `sequenceMovesEnabled` in `GameRules`/Einstellungen (Standard: aktiv)
  - `undo()` nimmt eine verschobene Folge als einen Zug zurück
  - Unit-Tests in `SequenceMoveTest.kt`
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Neue Spiel-Logik für Multi-Card-Drag

- [x] **Rückgängig-Funktion:**
  - `MoveHistory`-Stack in `Game.kt`
  - `undo()`-Methode
  - UI-Button in `GameView`
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Stack-basierte Logik über mehrere Dateien

- [x] **Obere Seite um 180° drehen:**
  - Button/Geste für Gegenübersitzen
  - Canvas-Rotation in `GameView`
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – Kleine UI-Änderung mit Canvas-Transformation

---

## 🟢 NIEDRIG – Dokumentation & Sonstiges

- [x] **`README.md` erstellen:**
  - Projektbeschreibung
  - Build-Anleitung
  - Release-Prozess
  - Lizenz
  > Erledigt: README.md im Projektroot, zusätzlich LICENSE (MIT) erstellt

- [ ] **App-Icon ersetzen** (aktuell Platzhalter `ic_launcher.xml`)
  > **Hinweis:** Grafikaufgabe – kein Code-Agent nötig

- [x] **Splash Screen** (optional)
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – Kleine Android-UI-Implementierung
  > **Erledigt:** `SplashActivity` als Launcher, zeigt Logo + App-Name, leitet nach 1,5 s zu `MainActivity` über (Fade-Animation).

---

## 🔵 SPÄTER – Erweiterte Features (nach Release 1.0)

- [x] Startmenü mit Spielernamen & Punktestand
  > **Erledigt:** `ScoreStore.kt` (Punkte/Highscores, JSON-Persistenz), Startmenü-UI in `MainActivity.kt` (Namenseingabe, Punktestand, Top-5-Highscores, Start-Button, Menü-Button im Spiel), `GameView.onGameEnd`-Callback + anpassbare Spielernamen. Unit-Tests in `ScoreStoreTest.kt` (16 Tests).

- [x] Computergegner (KI) ✅
  - `AiPlayer.kt`: Reine Kotlin-KI-Logik mit Zugbewertung (eigene Karte auf Ass-Stapel 100 > Angriff auf gegnerische Ablage/Dreizehner 90 > eigenes Tableau 70 > Tableau-Ass-Stapel 50); sonst Handkarte aufdecken, spielen oder ablegen (Zugende)
  - KI ruft ihrerseits "Stopp!", wenn der Mensch einen Pflichtzug übersehen hat
  - `Game.vsAi`-Flag inkl. JSON-Serialisierung (abwärtskompatibel mit alten Spielständen)
  - UI: "Gegen Computer spielen"-Checkbox im Startmenü (`MainActivity.kt`), KI-Spieler heißt "Computer", Eingaben während des KI-Zugs gesperrt, KI-Züge mit 500 ms Verzögerung sichtbar (`GameView.kt`: `kickAi()`/`pauseAi()`)
  - Unit-Tests in `AiPlayerTest.kt` (12 Tests)

- [x] **Online-Modus: Bluetooth P2P implementiert** ✅
  - `multiplayer/MultiplayerProtocol.kt`: JSON-Protokoll (hello/new/state/bye), Stapel-IDs, transportunabhängig (Firebase später möglich)
  - `multiplayer/BluetoothGameConnection.kt`: RFCOMM-Server/-Client, Lese-/Schreib-Threads, zeilenweise JSON-Nachrichten
  - `multiplayer/MultiplayerManager.kt`: Rollen (Host = Rot, Gast = Schwarz), StateFlow-UiState, Verbindungsabbruck-Handling
  - Zustands-Synchronisation nach jedem Zug via `Game.serialize()/deserialize()`
  - `GameView`: Perspektive (lokaler Spieler unten), Eingabe nur am Zug, Restart-Anfrage vom Gast
  - `MainActivity`: Menü-Buttons, BLUETOOTH_CONNECT-Berechtigung, Geräteauswahl (gekoppelte Geräte), Dialoge
  - Manifest: BLUETOOTH/BLUETOOTH_ADMIN (maxSdk 30) + BLUETOOTH_CONNECT
  - Unit-Tests: `MultiplayerProtocolTest` (10 Tests, alle grün)
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Netzwerk-Implementierung

- [ ] Eigene Kartengrafiken & Sounds
  > **Hinweis:** Grafikaufgabe – kein Code-Agent nötig

- [x] **Querformat-Unterstützung** ✅ Erledigt
  - `screenOrientation="portrait"` aus dem Manifest entfernt (MainActivity)
  - `GameView.kt`: eigenes Landscape-Layout (Tableau mittig, Schwarz links, Rot rechts)
  - Drag wird beim Orientierungswechsel abgebrochen, Positionen werden neu berechnet
  - Gegenübersitzen-Flip orientierungsabhängig (oben ↔ links)

- [x] Einstellungen (Hausregeln konfigurierbar)
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Neues Feature mit UI und Logik

---

## ✅ Bereits erledigt (aus TODO entfernt)

- [x] Lokales Git-Repository initialisiert
- [x] Initiale Commits erstellt
- [x] Android-Projektstruktur erstellt (`app/`, Gradle-Dateien)
- [x] `AndroidManifest.xml` mit Berechtigungen (INTERNET, REQUEST_INSTALL_PACKAGES)
- [x] Hochformat festgelegt (`screenOrientation="portrait"`)
- [x] minSdk=26, targetSdk=35, Java 17, Kotlin 1.9.22
- [x] `Game.kt`, `GameView.kt`, `MainActivity.kt` in Package-Struktur verschoben
- [x] `Game.kt` erweitert: `isBlocked()` für Blockade-Erkennung
- [x] Blockade wird als Unentschieden angezeigt (`GameView.kt` + String-Ressource `game_draw`)
- [x] `GameTest.kt` mit umfangreichen Unit-Tests (canMove, move, tapHand, winner)
- [x] Ressourcen: `strings.xml`, `colors.xml`, `styles.xml`, `file_paths.xml`, `activity_main.xml`
- [x] `proguard-rules.pro` für Release-Builds
- [x] `AGENTS.md` mit Build-Hinweisen & Code-Vorlagen
- [x] Signing-Konfiguration in `build.gradle.kts` vorbereitet

---

## 📋 Modell-Zusammenfassung (nur offene Code-Aufgaben)

> **✅ Alle Code-Aufgaben erledigt!**

| Priorität | Aufgabe | Modell | Status |
|-----------|---------|--------|--------|
| 🔴 KRITISCH | ReleaseInfo.kt erstellen | GLM 5.3 Flash | ✅ Vorhanden |
| 🔴 KRITISCH | UpdateManager.kt erstellen | GLM 5.3 Hoch | ✅ Vorhanden |
| 🔴 KRITISCH | Update-UI in MainActivity integrieren | GLM 5.3 Hoch | ✅ Implementiert & optimiert |

> **Hinweis:** Alle Code-Aufgaben sind erledigt. Offene Punkte sind nur noch manuelle Aufgaben (GitHub Secrets, Keystore, Grafiken).

---

> **Wichtig:** Die Agenten starten **nicht automatisch**. Jede Code-Session muss manuell mit den Prompts aus [AGENT-PROMPTS.md](file:///G:/Software%20Development/Streitpassions/AGENT-PROMPTS.md) gestartet werden.

*Letzte Aktualisierung: Nach Validierung und Modell-Bewertung durch todo-bewertung Skill*
