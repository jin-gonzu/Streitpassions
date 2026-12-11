# Streitpatience: TODO – Offene Aufgaben

> **Status:** Projekt-Grundgerüst steht. Dies ist die Liste der **noch offenen** Aufgaben.
> **Letzte Validierung:** Alle abgeschlossenen Punkte wurden entfernt.

---

## 🔴 KRITISCH – Self-Update-System implementieren

### Update-Klassen erstellen
- [ ] **`app/src/main/java/com/example/streitpatience/update/ReleaseInfo.kt`** erstellen
  - Datenklasse für Release-Metadaten (tag, versionName, versionCode, sha256, apkName)
  - `parse()` für version.json
  - `isNewer()` für Versionsvergleich
  - `VERSION_JSON_URL` auf eigenes GitHub-Repo anpassen (`REPO = "[DEIN_USERNAME]/Streitpassions"`)

- [ ] **`app/src/main/java/com/example/streitpatience/update/UpdateManager.kt`** erstellen
  - Zustandsmaschine: Idle → Checking → Available → Downloading → ReadyToInstall / Error
  - `checkForUpdate()`: Holt version.json von GitHub, vergleicht Version-Codes
  - `startDownload()`: DownloadManager mit Fortschritts-Polling
  - `verifySha256()`: Integritätsprüfung der APK
  - `install()`: FileProvider + ACTION_VIEW Intent
  - Guard gegen Doppel-Download (Receiver vorher unregistrieren)
  - Code-Vorlage siehe `AGENTS.md` Abschnitt "Self-Update-System"

### Update-UI in MainActivity integrieren
- [ ] **`MainActivity.kt` erweitern:**
  - UpdateManager initialisieren (mit CoroutineScope)
  - `checkForUpdate()` beim App-Start aufrufen
  - StateFlow beobachten und Dialoge anzeigen:
    - "Update verfügbar" → Ja/Nein
    - "Download läuft" → Fortschrittsbalken
    - "Bereit zur Installation" → Installieren-Button
    - Fehlermeldungen anzeigen
  - `onResume()`: `tryInstallPending()` aufrufen
  - `onDestroy()`: Receiver unregistrieren

---

## 🟠 HOCH – CI/CD & Release-Pipeline

- [ ] **`.github/workflows/release.yml`** erstellen
  - Trigger: Tag-Push `v*` oder manueller Dispatch
  - Java 17 + Gradle Build
  - Keystore aus GitHub Secrets laden
  - Version aus Tag parsen (`v1.2.3` → versionCode `10203`)
  - `version.json` generieren mit SHA256 der APK
  - GitHub Release erstellen mit APK + version.json
  - Vorlage siehe `AGENTS.md`

- [ ] **GitHub Secrets konfigurieren** (im Remote-Repo):
  - `KEYSTORE_BASE64` (base64 des keystore)
  - `KEYSTORE_PASSWORD`
  - `KEY_ALIAS`
  - `KEY_PASSWORD`

- [ ] **Keystore lokal generieren:**
  ```bash
  keytool -genkeypair -v -keystore boulder-release.keystore \
      -alias streitpassions -keyalg RSA -keysize 2048 -validity 10000
  ```

- [ ] **Remote-Repository auf GitHub erstellen** und pushen:
  ```bash
  git remote add origin https://github.com/[USERNAME]/Streitpassions.git
  git push -u origin master
  ```

- [ ] **`.gitignore` erstellen** (Android-Standard):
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

- [ ] **Gradle Wrapper vervollständigen:**
  - `gradlew` und `gradlew.bat` Scripts
  - `gradle/wrapper/gradle-wrapper.properties`
  - (Oder: `gradle wrapper` in Android Studio ausführen)

---

## 🟡 MITTEL – Spielregeln vervollständigen

- [ ] **"Stopp!"-Regel** in `Game.kt`:
  - Methode `hasMandatoryMove(player: Int): Boolean`
  - Prüft, ob ein Pflichtzug verfügbar ist (z. B. Dreizehner auf Ass-Stapel)
  - UI: Button "Stopp!" für Gegner, wenn Pflichtzug übersehen

- [ ] **Zugpriorisierung:**
  - Logik in `canMove()` oder separate Methode
  - Reihenfolge: Dreizehner → Ass-Stapel → Tableau → Waste

- [ ] **Startspieler bei gleichem Rang:**
  - In `newGame()`: Wenn `reserves[0].top.rank == reserves[1].top.rank`
  - Farbvergleich oder Zufall entscheiden

- [ ] **Handkarten-Regel klären & implementieren:**
  - Muss aufgedeckte Handkarte sofort gespielt werden?

- [ ] **Blockade als Unentschieden anzeigen:**
  - `isBlocked()` ist implementiert, aber UI zeigt noch keinen "Unentschieden"-Text
  - In `GameView.onDraw()`: Prüfung auf `game.isBlocked()` und Anzeige

---

## 🟡 MITTEL – Spielstand & Persistenz

- [ ] **`Parcelable` für Spielzustand:**
  - `Game`, `Card`, `Pile` als `Parcelable` implementieren
  - Oder: Serialisierung zu JSON/String

- [ ] **`onSaveInstanceState` / `onRestoreInstanceState`** in `MainActivity.kt`:
  - Spielstand beim Drehen des Geräts speichern
  - Aktuell geht das Spiel verloren!

---

## 🟢 NIEDRIG – UI-Verbesserungen

- [ ] **Gültige Ziele beim Ziehen hervorheben** (`GameView.kt`):
  - Während Drag: Ziel-Stapel mit grüner Umrandung markieren

- [ ] **Ungültige Züge animiert zurückspringen lassen:**
  - Karte animiert zur Ursprungsposition zurück

- [ ] **Lange Reihen lesbar machen:**
  - Zoomen (Pinch-to-Zoom) oder Antippen zum Ansehen

- [ ] **Kartenfolgen verschieben** (falls Hausregeln es erlauben):
  - Mehrere Karten gleichzeitig ziehen

- [ ] **Rückgängig-Funktion:**
  - `MoveHistory`-Stack in `Game.kt`
  - `undo()`-Methode
  - UI-Button in `GameView`

- [ ] **Obere Seite um 180° drehen:**
  - Button/Geste für Gegenübersitzen
  - Canvas-Rotation in `GameView`

---

## 🟢 NIEDRIG – Dokumentation & Sonstiges

- [ ] **`README.md` erstellen:**
  - Projektbeschreibung
  - Build-Anleitung
  - Release-Prozess
  - Lizenz

- [ ] **App-Icon ersetzen** (aktuell Platzhalter `ic_launcher.xml`)

- [ ] **Splash Screen** (optional)

---

## 🔵 SPÄTER – Erweiterte Features (nach Release 1.0)

- [ ] Startmenü mit Spielernamen & Punktestand
- [ ] Computergegner (KI)
- [ ] Online-Modus (Firebase) oder Bluetooth
- [ ] Eigene Kartengrafiken & Sounds
- [ ] Querformat-Unterstützung
- [ ] Einstellungen (Hausregeln konfigurierbar)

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
- [x] `GameTest.kt` mit umfangreichen Unit-Tests (canMove, move, tapHand, winner)
- [x] Ressourcen: `strings.xml`, `colors.xml`, `styles.xml`, `file_paths.xml`, `activity_main.xml`
- [x] `proguard-rules.pro` für Release-Builds
- [x] `AGENTS.md` mit Build-Hinweisen & Code-Vorlagen
- [x] Signing-Konfiguration in `build.gradle.kts` vorbereitet

---

*Letzte Aktualisierung: Nach Validierung aller abgeschlossenen Arbeiten*
