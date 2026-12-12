# Streitpatience: TODO – Offene Aufgaben

> **Status:** Projekt-Grundgerüst steht. Dies ist die Liste der **noch offenen** Aufgaben.
> **Letzte Validierung:** Alle abgeschlossenen Punkte wurden entfernt.

---

## 🔴 KRITISCH – Fehlerbehebungen

- [x] **Unentschieden-Meldung erscheint zu oft:**
  - Aktuell wird `isDraw = true` in `checkWinner()` gesetzt, wenn `isBlocked()` true ist
  - Prüfen, ob die Blockade-Erkennung korrekt funktioniert oder zu früh auslöst
  - Nur bei echter Pattsituation (kein Spieler kann mehr ziehen) anzeigen
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Feature-Arbeit über mehrere Dateien (Game.kt, GameView.kt) mit Debugging der Blockade-Logik
  > **✅ Erledigt:** isBlocked() um Hand-Aktionen (tapHand) erweitert, 9 neue Tests hinzugefügt

---

## 🟠 HOCH – CI/CD & Release-Pipeline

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

---

## 🟢 NIEDRIG – UI-Verbesserungen

- [x] **Abstand zwischen Karten in der Mitte und Karten an der Seite etwas größer und visuell besser darstellen:**
  - z.B. mittels schwarzer Kanten für bessere visuelle Trennung
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – Einfache Code-Änderungen in GameView.kt (Layout-Parameter)
  > **✅ Erledigt:** Portrait/Abstände angepasst, schwarze 3px-Rahmen um Slots, Trennlinien zwischen Gruppen

- [x] **Karten in der Mitte sollen immer gleich liegen:**
  - Auf dem Hintergrund soll das entsprechende Symbol (Herz, Karo, Kreuz, Pik) dargestellt werden
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – UI-Layout-Anpassungen in GameView.kt (Positionierung + Hintergrund-Drawables)
  > **✅ Erledigt:** drawSlot() mit Hintergrund-Symbolen (♥,♦,♣,♠) für Tableau/Foundation, farblich angepasst

- [x] **Animationen hinzufügen für das Bewegen von Karten:**
  - Glatte Übergänge beim Ziehen und Ablegen
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – Animations-Logik in GameView.kt (ValueAnimator/ObjectAnimator)
  > **✅ Erledigt:** Drop-Animation (150ms) und Drag-Animation (100ms) mit DecelerateInterpolator implementiert

- [x] **Bessere Karten, Grafiken runterladen:**
  - Professionelle Kartendesigns statt einfacher Text-Darstellung
  > **Empfohlenes Modell:** Manuell – PNG-Karten von hayeah/playing-cards-assets heruntergeladen
  > **✅ Erledigt:** 52 Karten + 2 Rückseiten als PNG in res/drawable/, GameView.kt für Bitmap-Nutzung angepasst

---

## 🟢 NIEDRIG – Dokumentation & Sonstiges

- [ ] **App-Icon ersetzen** (aktuell Platzhalter `ic_launcher.xml`)
  > **Hinweis:** Grafikaufgabe – kein Code-Agent nötig

---

## 🟡 MITTEL – Zweites Layout (über Einstellungen wählbar)

> **Ziel:** Alternativen Layout-Bildschirm (3-Zonen-Design) zusätzlich zum bestehenden Layout, in den Einstellungen umschaltbar.
> **Alle Punkte erfordern GLM 5.3 Hoch**, da sie Feature-Arbeit über mehrere Dateien umfassen (neue Layout-View, GameView/MainActivity-Anpassung, Einstellungen via SharedPreferences, Ressourcen) und Architektur-Entscheidungen (Umschaltmechanismus zwischen Layouts).

- [x] **Einstellungs-Screen mit Layout-Auswahl erstellen** (Einstellungen → Layout: „Klassisch" / „Zonen")
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Neues Settings-UI + SharedPreferences-Persistenz + Umschaltlogik in MainActivity
  > **✅ Erledigt:** LayoutMode.kt + LayoutSettings (SharedPreferences `layout_mode`), RadioGroup in SettingsActivity, MainActivity liest LayoutMode

- [x] **Screen in drei feste Zonen gliedern:** Computer oben, Ass-Stapel Mitte, Spieler unten
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Grundgerüst der neuen Layout-View, vertikale Kette mit festen Höhenanteilen
  > **✅ Erledigt:** ZonesGameView.kt (neu) mit 5 festen Zonen + Rahmenfarben, MainActivity applyLayoutMode() schaltet zwischen GameView/ZonesGameView um

- [x] **Computer-Zone aufbauen:** Talon mit Zähler-Badge, Ablagestapel, 4 Auslagereihen
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Zone-Komponente mit Talon/Badge/Ablage + 4 Auslagereihen in der neuen Layout-View
  > **✅ Erledigt:** drawComputerZone() in ZonesGameView.kt mit Talon+Badge, Ablagestapel, 4 Rasterspalten, aufrechte Karten, gestrichelte Platzhalter; Game-Referenz über MainActivity

- [x] **Spieler-Zone aufbauen:** 4 Auslagereihen, Ablagestapel, Talon mit Zähler-Badge
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Spiegel der Computer-Zone in der neuen Layout-View
  > **✅ Erledigt:** drawPlayerZone() in ZonesGameView.kt als Spiegel der Computer-Zone, Faecher nach oben, Talon+Badge rechts

- [x] **Ass-Stapel als 2×4-Block mittig einrichten**
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Mittlere Zone mit 2×4-Slot-Raster in der neuen Layout-View
  > **✅ Erledigt:** drawAcesZone() in ZonesGameView.kt: 8 Slots 2x4 mittig, belegte offen, leere gestrichelt mit Suit-Symbol

- [x] **Alle Auslagereihen auf feste Rasterspalten ausrichten**
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Raster-Layout für Auslagereihen, Coordination mit Zonen-Grundgerüst
  > **✅ Erledigt:** tableauColumnXs() in ZonesGameView.kt berechnet gemeinsame Spalten-x-Positionen, beide Zonen nutzen dasselbe Raster

- [x] **Karten-Fächer mit konstanter Überlappung (~30 % der Kartenhöhe)**
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Fächer-Logik mit konstanter Überlappung, mehrere Stapel betroffen
  > **✅ Erledigt:** drawTableauColumn() nutzt konstanten Schritt cardH * 0.30 (FAN_OVERLAP), unabhaengig von Reihenlaenge

- [x] **HUD-Leiste oben zusammenführen:** Menü-Icon, Timer, Zugstatus
  > **Empfohlenes Modell:** GLM 5.3 Hoch – HUD-Komponente mit Menü/Status-Anbindung an Game-State
  > **✅ Erledigt:** drawHud() in ZonesGameView.kt (Menü-Icon ☰ links mit onMenuClick-Callback, Timer-Platzhalter m:ss Mitte, Zugstatus mit Farbpunkt rechts aus game.currentPlayer, Trennlinie unten), PopupMenu in MainActivity (Einstellungen/Neues Spiel/Zum Menü), Strings in strings.xml

- [x] **Freistehende Restkarten-Zahlen (31/32) entfernen, als Badge am Talon zeigen**
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Umbau Talon-Darstellung + Badge-Komponente in beiden Zonen
  > **✅ Erledigt:** Geprüft – Restkartenanzahl wird ausschließlich als Badge via drawCountBadge am Talon gezeichnet (Computer: game.hands[1].size, Spieler: game.hands[0].size); keine freistehende Zahl vorhanden; ./gradlew compileDebugKotlin fehlerfrei

- [x] **Aktive Zone farblich hervorheben** (Rahmen/Glow um die Zone des Spielers am Zug)
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Dynamische Rahmen-/Glow-Logik abhängig vom Zugstatus, beide Zonen betroffen
  > **✅ Erledigt:** drawZoneFrame() um Parameter `active: Boolean` erweitert (dickerer Kernrahmen 4dp + äußerer Glow 8dp mit Alpha 70), onDraw übergibt `game.currentPlayer == 0/1` für Spieler-/Computer-Zone; ./gradlew compileDebugKotlin fehlerfrei

- [x] **180°-Drehung entfernen, Gegnerkarten aufrecht darstellen**
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Änderung der Kartendarstellung in der neuen Layout-View, alle Gegnerkarten betroffen
  > **✅ Erledigt:** Geprüft – in ZonesGameView.kt existiert keine canvas.rotate(180f, ...)/scale/flip-Transformation (grep bestätigt: kein rotate/scale/skew). drawZoneCard/drawCardFace/drawCardBack zeichnen ALLE Karten (Computer- und Spieler-Zone) aufrecht und lesbar; dokumentierter Kommentar in drawComputerZone. Keine Code-Änderung nötig; ./gradlew compileDebugKotlin fehlerfrei

- [x] **Rückgängig als dezenter FAB unten rechts umsetzen**
  > **Empfohlenes Modell:** GLM 5.3 Hoch – FAB-Komponente + Anbindung an MoveHistory/Rückgängig-Logik
  > **✅ Erledigt:** drawActionsBar() in ZonesGameView.kt zeichnet dezentes rundes ↺-FAB (36 dp) unten rechts in der Aktionsleiste, links frei für „Stopp!“; Touch ruft onUndoClick-Callback auf; MainActivity bindet Callback an Game.canUndo()/Game.undo() mit anschließendem invalidate() beider Views + onLocalAction für Multiplayer-Sync; strings.xml um zone_undo_desc ergänzt; ./gradlew compileDebugKotlin fehlerfrei

- [x] **Leere Stapel und Slots als gestrichelte Platzhalter andeuten**
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Gestrichelte Platzhalter für alle leeren Stapel/Slots in der neuen Layout-View
  > **✅ Erledigt:** Geprüft – ALLE leeren Bereiche zeichnen einheitlich drawDashedPlaceholder (DashPathEffect in slot_border): Talon beider Zonen (drawTalon), Ablagestapel beider Zonen (drawWaste), alle 8 Auslagereihen (drawTableauColumn), alle 8 Ass-Slots (drawAcesZone, inkl. Suit-Symbol). Keine Lücke gefunden; ./gradlew compileDebugKotlin fehlerfrei

### Layout-Spezifikation (Referenz)

- **HUD-Leiste (oben, ~48 dp):** Menü-Icon (☰) links, Timer Mitte, Zugstatus rechts mit Farbpunkt („● Computer ist am Zug")
- **Computer-Zone (oben, ~25 %):** Blauer Rahmen; links Talon mit Badge + Ablagestapel, rechts 4 Auslagereihen in festen Rasterspalten
- **Ass-Stapel (Mitte, ~30 %):** 8 Slots als 2×4, mittig zentriert, vertiefte Fläche; belegte Slots zeigen Karte, leere gestrichelt mit Suit-Symbol
- **Spieler-Zone (unten, ~25 %):** Grüner Rahmen (Spielerfarbe); links 4 Auslagereihen, rechts Ablagestapel + Talon mit Badge
- **Aktionsleiste (unten, ~48 dp):** Rückgängig-FAB (↺) rechts, links frei für „Stopp!"
- **Globale Regeln:** Kartenbreite = Bildschirmbreite ÷ 9, Fächer-Überlappung ~30 %, Zonen-Rahmen als einzige Akzentfarben, Spielfläche grün

---

## 🔵 SPÄTER – Erweiterte Features (nach Release 1.0)

- [ ] **Eigene Kartengrafiken & Sounds**
  > **Hinweis:** Grafikaufgabe – kein Code-Agent nötig

---

## 🐛 GITHUB ISSUES – Offene Meldungen

- [x] **Issue #1 – Handkarte größer anzeigen, wenn der Spieler eine Karte in der Hand hat:**
  - Die oberste Handkarte soll vergrößert dargestellt werden (z. B. als Detail-Overlay am unteren Bildschirmrand oder per Tipp-Einstellung)
  - Betrifft primär GameView.kt und ZonesGameView.kt (Handkarten-Darstellung)
  - [GitHub Issue #1](https://github.com/jin-gonzu/Streitpassions/issues/1)
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Feature-Arbeit über mehrere Dateien (GameView.kt, ZonesGameView.kt, ggf. strings.xml) mit neuem UI-Verhalten (Vergrößerung/Overlay) und Interaktionslogik
  > **✅ Erledigt:** HandCardZoom.kt (neu, AUTO/TAP-Modus), vergrößerte interaktive Handkarte in GameView.kt + ZonesGameView.kt, Einstellung in SettingsActivity/GameSettings/strings.xml, 3 neue Unit-Tests; compileDebugKotlin + testDebugUnitTest fehlerfrei (194 Tests)

- [x] **Issue #2 – Settings-Checkboxen lassen sich nicht beliebig umschalten:**
  - In SettingsActivity.kt sind Switches und RadioButtons gesetzt, aber das freie Umschalten (z. B. RadioButton abwählen) funktioniert nicht wie erwartet
  - Betrifft SettingsActivity.kt (ggf. GameSettings.kt)
  - [GitHub Issue #2](https://github.com/jin-gonzu/Streitpassions/issues/2)
  > **Empfohlenes Modell:** GLM 5.3 Niedrig – Einfache Code-Änderung in einer Datei (SettingsActivity.kt), klar umrissenes UI-Verhalten
  > **✅ Erledigt:** Ursache: RadioButtons ohne ID (NO_ID=-1) → RadioGroup.check() brach ab. Fix: View.generateViewId() für alle 8 RadioButtons; compileDebugKotlin + testDebugUnitTest fehlerfrei

- [x] **Issue #3 – Umdrehen des 35er-Stapels wird als eigener Zug gewertet:**
  - In Game.kt tapHand(): Wenn die Hand leer ist und die Waste nicht, wird die Waste zurück auf die Hand gelegt – aktuell endet das den Zug (currentPlayer wechselt). Das Umdrehen soll KEIN eigener Zug sein, sondern ohne Zugwechsel erfolgen
  - Betrifft Game.kt (tapHand-Logik), ggf. isBlocked() und MoveHistory
  - [GitHub Issue #3](https://github.com/jin-gonzu/Streitpassions/issues/3)
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Game-Logik-Änderung mit Auswirkung auf Zugfluss, Blockade-Erkennung, Pflichtzug-Check und Multiplayer-Sync; mehrere Stellen in Game.kt betroffen
  > **✅ Erledigt:** tapHand() Umdrehen = freie Aktion (kein currentPlayer-Wechsel, kein stoppClaimableFor); isBlocked()/checkWinner()/undo() geprüft; 4 Tests in GameTest.kt; compileDebugKotlin + testDebugUnitTest fehlerfrei (101 GameTest-Tests grün)

- [x] **Issue #4 – Am Ende des Spiels passiert nichts (kein End-Screen/Animation):**
  - Aktuell wird nur ein Text-Overlay („gewinnt! Tippen für neues Spiel“) angezeigt. Es soll ein richtiger End-Screen (z. B. Dialog mit Ergebnis, Statistik, Neustart-Button) erscheinen
  - Betrifft GameView.kt, ZonesGameView.kt, MainActivity.kt, strings.xml
  - [GitHub Issue #4](https://github.com/jin-gonzu/Streitpassions/issues/4)
  > **Empfohlenes Modell:** GLM 5.3 Hoch – Feature-Arbeit über mehrere Dateien (beide Views, MainActivity für Ergebnis-Anzeige, Ressourcen) mit neuem End-Screen-Konzept
  > **✅ Erledigt:** EndScreen.kt (neu) als gemeinsames Overlay in beiden Layouts mit Ergebnis, Statistik (Züge/Dauer/Punktestand) und Buttons; Game.kt um startedAtMs/endedAtMs/elapsedSeconds() erweitert; MainActivity onEndToMenu + endScreenScores; 6 neue EndScreenTest-Tests; compileDebugKotlin + testDebugUnitTest fehlerfrei (203 Tests)

---

## 📋 Modell-Zusammenfassung

| Priorität | Aufgabe | Modell | Begründung |
|-----------|---------|--------|------------|
| 🟡 MITTEL | Zweites Layout (alle 13 Punkte) | GLM 5.3 Hoch | Feature-Arbeit über mehrere Dateien (neue Layout-View, MainActivity, SharedPreferences, Ressourcen) + Architektur-Entscheidungen (Layout-Umschaltung) |
| 🐛 #1 | Handkarte größer anzeigen | GLM 5.3 Hoch | UI-Feature über GameView.kt + ZonesGameView.kt mit neuem Overlay-Verhalten |
| 🐛 #2 | Settings-Checkboxen umschaltbar | GLM 5.3 Niedrig | Ein-Datei-Änderung in SettingsActivity.kt, klar umrissen |
| 🐛 #3 | 35er-Stapel umdrehen ohne Zug | GLM 5.3 Hoch | Game-Logik in Game.kt mit Zugfluss-/Blockade-Auswirkungen |
| 🐛 #4 | End-Screen nach Spielende | GLM 5.3 Hoch | Feature über beide Views + MainActivity + Ressourcen |

> **Hinweis:** Manuelle Aufgaben (GitHub Secrets, Keystore, Grafiken, App-Icon) benötigen keinen Code-Agent.

---

> **Wichtig:** Die Agenten starten **nicht automatisch**. Jede Code-Session muss manuell mit den Prompts aus [AGENT-PROMPTS.md](file:///G:/Software%20Development/Streitpassions/AGENT-PROMPTS.md) gestartet werden.

*Letzte Aktualisierung: Alle abgeschlossenen Aufgaben entfernt, Modell-Empfehlungen hinzugefügt*
