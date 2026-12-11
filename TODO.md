# Streitpatience: TODO

> **Projekt:** Android-Kartenspiel Streitpatience (2-Spieler)
> **Aktueller Stand:** Grundlegende Spiel-Logik und UI existieren (Game.kt, GameView.kt, MainActivity.kt)
> **Git-Repo:** Lokales Repository angelegt, initialer Commit erstellt

---

## 🚀 Phase 0: Projekt-Setup & Versionsverwaltung
*(Priorität: KRITISCH – Grundlage für alles Weitere)*

### Git & Repository
- [x] Lokales Git-Repository initialisieren
- [x] Initialer Commit mit bestehenden Dateien
- [ ] Remote-Repository auf GitHub/GitLab erstellen
- [ ] `.gitignore` für Android-Projekte anlegen (IDE-Dateien, Build-Outputs, etc.)
- [ ] Branch-Strategie festlegen (z. B. `main` für Releases, `develop` für Entwicklung)

### Android-Projektstruktur
- [ ] **build.gradle (Project & Module)** erstellen
  - `compileSdk = 35`, `targetSdk = 35`, `minSdk = 26` (wie Sodoku-App)
  - `namespace = "com.example.streitpatience"`
  - Kotlin 1.9+ mit Java 17 Kompatibilität
- [ ] **AndroidManifest.xml** erstellen
  - Package-Name: `com.example.streitpatience`
  - `android:screenOrientation="portrait"` (Hochformat festlegen)
  - **Update-Berechtigungen:** `INTERNET`, `ACCESS_NETWORK_STATE`
  - **Installations-Berechtigung:** `REQUEST_INSTALL_PACKAGES` für Self-Update
- [ ] **res/-Verzeichnis** erstellen
  - `res/layout/activity_main.xml` (leer, da GameView programmatisch)
  - `res/values/strings.xml` (App-Name, Update-Strings)
  - `res/values/colors.xml` (Farbdefinitionen)
  - `res/xml/file_paths.xml` für FileProvider (Update-Installation)
- [ ] **Proguard/R8-Regeln** für Release-Builds
- [ ] **Signing-Konfiguration** für Release-APKs vorbereiten

### Versionierung (inspiriert von [jin-gonzu/Sodoku-App](https://github.com/jin-gonzu/Sodoku-App))
- [ ] **Semantische Versionierung** einführen
  - Schema: `v<Major>.<Minor>.<Patch>` (z. B. `v1.0.0`)
  - Version-Code: `Major * 10000 + Minor * 100 + Patch` (z. B. v1.2.3 → 10203)
- [ ] **GitHub Actions Workflow** erstellen (`/.github/workflows/release.yml`)
  - Automatisches Bauen bei Tag-Push (`v*`)
  - APK signieren mit Keystore (über GitHub Secrets)
  - `version.json` generieren mit:
    - `tag`: Git-Tag (z. B. "v1.0.0")
    - `versionName`: Version-Name (z. B. "1.0.0")
    - `versionCode`: Numerischer Version-Code
    - `sha256`: SHA256-Hash der APK
    - `apk`: Dateiname der APK
  - Release-Artefakte auf GitHub veröffentlichen
- [ ] **build.gradle** für dynamische Versionierung anpassen
  ```kotlin
  defaultConfig {
      versionCode = (findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
      versionName = (findProperty("versionName") as String?) ?: "1.0"
  }
  ```

### Selbst-Update-Funktionalität
- [ ] **Update-Package** erstellen (`/update`):
  - [ ] `ReleaseInfo.kt` – Datenklasse für Release-Metadaten (wie Sodoku-App)
    - Parsen von `version.json`
    - Vergleich von Version-Codes
    - SHA256-Hash-Verifizierung
  - [ ] `UpdateManager.kt` – Update-Logik (wie Sodoku-App)
    - **Zustandsmaschine:** `UiState` (Idle, Checking, Available, Downloading, ReadyToInstall, Error)
    - **Update-Prüfung:** beim App-Start (automatisch) und manuell
    - **Download-Manager:** APK herunterladen mit Fortschrittsbalken
    - **SHA256-Verifizierung:** Integrität der heruntergeladenen APK prüfen
    - **Installation:** Über FileProvider mit `ACTION_VIEW` Intent
    - **Fehlerbehandlung:** Offline, Timeout, Host nicht erreichbar, Download fehlgeschlagen
    - **Guard gegen Doppel-Download** (Fix für Issue #39 der Sodoku-App):
      - Receiver vor Neuregistrierung entfernen
      - Download-Status prüfen, bevor neuer Download gestartet wird
  - [ ] `FileProvider`-Konfiguration in `AndroidManifest.xml` und `file_paths.xml`
  - [ ] **Strings für Update-UI** in `res/values/strings.xml`:
    ```xml
    <string name="update_error_offline">Keine Internetverbindung</string>
    <string name="update_error_host">Server nicht erreichbar</string>
    <string name="update_error_timeout">Zeitüberschreitung beim Laden</string>
    <string name="update_error_generic">Update-Prüfung fehlgeschlagen</string>
    ```
- [ ] **Update-UI in MainActivity** integrieren
  - Dialog für verfügbares Update anzeigen
  - Download-Fortschritt anzeigen
  - Installationsbestätigung

---

## ⚙️ Phase 1: Spiel-Logik vervollständigen
*(Priorität: HOCH – Kernfunktionalität)*

### Regeln implementieren
- [ ] **"Stopp!"-Regel**
  - Methode `hasMandatoryMove()`: Prüft, ob Pflichtzug verfügbar ist
  - Gegner kann Zug abbrechen, wenn Pflichtzug übersehen wurde
  - *Betroffene Datei:* `Game.kt`

- [ ] **Zugpriorisierung**
  - Dreizehner auf Ass-Stapel hat Vorrang
  - Dann Ass-Stapel
  - Dann Tableau
  - *Betroffene Datei:* `Game.kt` (`canMove()` anpassen)

- [ ] **Startspieler-Logik verbessern**
  - Bei gleichem Rang der Dreizehner-Karten: Farbvergleich (♥/♦ vor ♣/♠?)
  - Oder: Zufallsentscheidung
  - *Betroffene Datei:* `Game.kt` (Init-Block)

- [ ] **Handkarten-Regel**
  - Prüfen: Muss aufgedeckte Handkarte sofort gespielt oder abgelegt werden?
  - *Betroffene Datei:* `Game.kt`

- [ ] **Blockade-Erkennung**
  - Methode `isBlocked()`: Kein Spieler kann gültigen Zug machen
  - Spiel endet unentschieden
  - *Betroffene Datei:* `Game.kt`

### Spielmechanik erweitern
- [ ] **Ganze Kartenfolgen verschieben** (falls erlaubt)
  - Möglichkeit, mehrere Karten gleichzeitig zu ziehen
  - *Betroffene Dateien:* `Game.kt` (`canMove`, `move`), `GameView.kt`

- [ ] **Rückgängig-Funktion**
  - Spielzüge in Stack (`mutableListOf<MoveHistory>`) speichern
  - `undo()`-Methode implementieren
  - *Neue Datei:* `MoveHistory.kt` (Datenklasse für Zug-Historie)
  - *Betroffene Dateien:* `Game.kt`, `GameView.kt`

- [ ] **Spielstand speichern/laden**
  - `Parcelable` für `Game`, `Card`, `Pile` implementieren
  - `onSaveInstanceState`/`onRestoreInstanceState` in `MainActivity`
  - *Betroffene Dateien:* Alle Datenklassen, `MainActivity.kt`

---

## 🎨 Phase 2: UI & Bedienung verbessern
*(Priorität: MITTEL – Nutzererfahrung)*

### Visualisierung
- [ ] **Gültige Ziele hervorheben**
  - Bei Drag: Ziel-Stapel mit grüner Umrandung markieren
  - *Betroffene Datei:* `GameView.kt` (`onDraw`)

- [ ] **Ungültige Züge animiert zurücksetzen**
  - Karte springt mit Animation zur Ursprungsposition zurück
  - *Betroffene Datei:* `GameView.kt` (Animationslogik in `onTouchEvent`)

- [ ] **Lange Reihen besser lesbar machen**
  - Option 1: Zoomen mit zwei Fingern
  - Option 2: Antippen zum Ansehen (Popup mit Kartenliste)
  - *Betroffene Datei:* `GameView.kt`

- [ ] **Karten-Grafik verbessern**
  - Aktuell: Einfache geometrische Formen
  - Ziel: PNGs für Karten (Ass, 2-10, Bube, Dame, König pro Farbe)
  - *Neue Dateien:* `res/drawable/*` für Kartengrafiken

### Layout & Orientierung
- [ ] **Hochformat festlegen** (falls noch nicht in Manifest)
  - `android:screenOrientation="portrait"`

- [ ] **Querformat-Unterstützung** (optional)
  - Alternative Layouts für Querformat
  - oder: Querformat sperren

- [ ] **Obere Seite um 180° drehen**
  - Button oder Geste zum Drehen der Ansicht
  - Nützlich, wenn Spieler sich gegenübersitzen
  - *Betroffene Datei:* `GameView.kt` (Canvas-Transformation)

### Touch-Interaktion
- [ ] **Tap-Zonen vergrößern**
  - Berührungsfläche für Stapels erhöhen
  - *Betroffene Datei:* `GameView.kt` (`topRect` anpassen)

- [ ] **Multi-Touch-Unterstützung**
  - Zwei-Finger-Gesten für Zoom

---

## 🧪 Phase 3: Tests & Qualitätssicherung
*(Priorität: MITTEL – Stabilität)*

### Unit-Tests
- [ ] **Test-Klasse `GameTest.kt`** erstellen
  - Tests für `canMove()` mit verschiedenen Kartenkombinationen:
    - Gültige Züge (Dreizehner → Ass-Stapel)
    - Ungültige Züge (falsche Farbe, falscher Rang)
    - Randfälle (leere Stapels, volle Stapels)
  - Tests für `move()` und Spielzustandsänderungen
  - Tests für `newGame()` und Initialisierung
  - Tests für `tapHand()` (Handstapel aufdecken)
  - Tests für Gewinnererkennung
  - Tests für Blockade-Erkennung
  - *Neue Datei:* `app/src/test/java/com/example/streitpatience/GameTest.kt`

### Integrationstests
- [ ] **UI-Tests** (optional, später)
  - Testen von Touch-Interaktionen
  - Testen von Update-Dialogen

### Code-Qualität
- [ ] **Kotlin-Style-Guide** anwenden
  - Konsistente Namenskonventionen
  - Dokumentation (KDoc-Kommentare)
- [ ] **Lint-Checks** aktivieren
- [ ] **Code-Coverage** messen (optional)

---

## 🎮 Phase 4: Erweiterte Features
*(Priorität: NIEDRIG – Nice-to-Have)*

### Menü & Konfiguration
- [ ] **Startmenü** erstellen
  - Spieler Namen eingeben
  - Punktestand anzeigen
  - Neue Spiel starten
  - *Neue Datei:* `MainMenuActivity.kt`
  - *Neue Datei:* `res/layout/activity_main_menu.xml`

- [ ] **Einstellungen**
  - Spielregeln anpassen (Hausregeln)
  - Kartengrafiken auswählen
  - Sounds ein/aus
  - *Neue Datei:* `SettingsActivity.kt`

- [ ] **Punktestand speichern**
  - `SharedPreferences` für Highscores
  - *Betroffene Datei:* `MainMenuActivity.kt`

### Sound & Grafik
- [ ] **Spiel-Sounds** hinzufügen
  - Karten ziehen/ablegen
  - Spielende (Gewinn/Unentschieden)
  - *Neues Verzeichnis:* `res/raw/` für Sound-Dateien

- [ ] **Eigene Kartengrafiken**
  - Professionelle Karten-Designs
  - *Neues Verzeichnis:* `res/drawable/` für PNGs

### KI & Multiplayer
- [ ] **Computergegner (Einzelspieler-Modus)**
  - Einfache regelbasierte KI
  - Verschiedene Schwierigkeitsstufen
  - *Neue Datei:* `AIPlayer.kt`

- [ ] **Online-Modus** (z. B. Firebase)
  - Echtzeit-Synchronisation
  - Matchmaking
  - *Neue Dateien:* Netzwerk-Logik, Firebase-Konfiguration

- [ ] **Bluetooth/Lokales Netzwerk**
  - Direktverbindung zwischen zwei Geräten
  - *Neue Dateien:* Bluetooth-Service

---

## 📦 Phase 5: Build & Deployment
*(Priorität: MITTEL – Release-Vorbereitung)*

### CI/CD
- [ ] **GitHub Actions** für automatische Builds
  - PR-Checks (Lint, Tests)
  - Nightly Builds
- [ ] **Release-Pipeline** (bereits in Phase 0 vorbereitet)

### Testing
- [ ] **Beta-Tests** mit Testern
- [ ] **Fehlerbehebung** basierend auf Feedback

### Veröffentlichung
- [ ] **Google Play Store**
  - App-Listing erstellen
  - Screenshots & Beschreibung
  - Privacy Policy
- [ ] **Alternative App-Stores** (optional)

---

## 📌 Offene Fragen & Entscheidungen

### ❓ Regel-Fragen
- [ ] Welche **Hausregeln** gelten genau? (z. B. "Stopp!"-Regel, Zugpriorisierung)
- [ ] Darf man **ganze Kartenfolgen verschieben**?
- [ ] Muss eine aufgedeckte Handkarte **sofort gespielt** werden?

### ❓ Technische Entscheidungen
- [ ] Soll die App **nur im Hochformat** laufen oder auch Querformat unterstützen?
- [ ] Soll der **Self-Update-Mechanismus** implementiert werden? (benötigt `REQUEST_INSTALL_PACKAGES`)
- [ ] Welche **Kotlin-Version** soll verwendet werden? (Empfehlung: 1.9+)
- [ ] Welche **Android-Versionen** sollen unterstützt werden? (Empfehlung: minSdk 26)

### ❓ Design-Entscheidungen
- [ ] Soll es ein **Startmenü** geben oder direkt ins Spiel starten?
- [ ] Soll es **Sounds** geben?
- [ ] Soll es **animierte Übergänge** geben?

---

## 🔗 Referenzen

- **Inspiration für Update-System:** [jin-gonzu/Sodoku-App](https://github.com/jin-gonzu/Sodoku-App)
  - Versionierung über GitHub Releases
  - Selbst-Update mit DownloadManager
  - SHA256-Verifizierung
  - FileProvider für Installation

- **Android-Dokumentation:**
  - [DownloadManager](https://developer.android.com/reference/android/app/DownloadManager)
  - [FileProvider](https://developer.android.com/reference/androidx/core/content/FileProvider)
  - [Request Install Packages](https://developer.android.com/reference/android/Manifest.permission#REQUEST_INSTALL_PACKAGES)

---

## 📅 Zeitplan (Schätzung)

| Phase | Dauer | Priorität |
|-------|-------|-----------|
| Phase 0: Setup & Versionierung | 1-2 Tage | KRITISCH |
| Phase 1: Spiel-Logik | 2-3 Tage | HOCH |
| Phase 2: UI & Bedienung | 2-3 Tage | MITTEL |
| Phase 3: Tests | 1-2 Tage | MITTEL |
| Phase 4: Erweiterte Features | 3-5 Tage | NIEDRIG |
| Phase 5: Build & Deployment | 1-2 Tage | MITTEL |

**Gesamt:** ~10-15 Tage (bei Teilzeit-Entwicklung)

---

*Letzte Aktualisierung: [Datum]*
*Erstellt von: Mistral Vibe (mit Input vom Nutzer)*
