# AGENT-PROMPTS – Startprompts für Vibe-Code-Sessions

> **Hinweis:** Jede Code-Session muss manuell mit dem jeweiligen Prompt gestartet werden. Die Agenten starten **nicht automatisch**.
> **Status:** Nur noch **offene** Aufgaben enthalten (erledigte Punkte wurden entfernt).

---

## 🔴 KRITISCH – Fehlerbehebungen

**Prompt: Unentschieden-Meldung erscheint zu oft beheben**
```
Bearbeite: "Unentschieden-Meldung erscheint zu oft" aus TODO.md.
Analysiere die Spiel-Logik in Game.kt:
- checkWinner() setzt isDraw = true, wenn isBlocked() true ist
- Prüfe, ob isBlocked() korrekt funktioniert oder zu früh auslöst
- Korrigiere die Logik, sodass die Meldung nur bei echter Pattsituation (kein Spieler kann mehr ziehen) angezeigt wird
- Teste die Korrektur mit verschiedenen Spielsituationen
Modell-Empfehlung: GLM 5.3 Hoch
```

---

## 🟠 HOCH – CI/CD & Release-Pipeline

**Manuelle Aufgaben (kein Code-Agent nötig):**
- [ ] GitHub Secrets konfigurieren (im GitHub-Webinterface): KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD
- [ ] Keystore lokal generieren: `keytool -genkeypair -v -keystore boulder-release.keystore -alias streitpassions -keyalg RSA -keysize 2048 -validity 10000`

---

## 🟢 NIEDRIG – UI-Verbesserungen

**Prompt: Abstand zwischen Karten verbessern**
```
Bearbeite: "Abstand zwischen Karten in der Mitte und Karten an der Seite etwas größer und visuell besser darstellen" aus TODO.md.
Passe GameView.kt an:
- Vergrößere den Abstand zwischen Karten in der Mitte und an den Seiten
- Füge visuelle Trennung hinzu, z.B. mittels schwarzer Kanten
- Stelle sicher, dass das Layout weiterhin responsiv bleibt
Modell-Empfehlung: GLM 5.3 Niedrig
```

**Prompt: Karten in der Mitte gleich lagern mit Symbol-Hintergrund**
```
Bearbeite: "Karten in der Mitte sollen immer gleich liegen" aus TODO.md.
Passe GameView.kt an:
- Stelle sicher, dass Karten in der Mitte immer gleich positioniert sind
- Füge Hintergrund-Drawables mit dem entsprechenden Symbol (Herz, Karo, Kreuz, Pik) hinzu
- Die Symbole sollten je nach Farbe/Stapel angepasst werden
Modell-Empfehlung: GLM 5.3 Niedrig
```

**Prompt: Animationen für Kartenbewegungen hinzufügen**
```
Bearbeite: "Animationen hinzufügen für das Bewegen von Karten" aus TODO.md.
Erweitere GameView.kt um:
- Glatte Übergänge beim Ziehen von Karten
- Glatte Übergänge beim Ablegen von Karten
- Verwende ValueAnimator oder ObjectAnimator
- Achte darauf, dass die Animationen nicht zu langsam sind
Modell-Empfehlung: GLM 5.3 Niedrig
```

**Manuelle Aufgabe (kein Code-Agent nötig):**
- [ ] Bessere Karten, Grafiken runterladen – Grafikaufgabe, Ressourcen in `res/drawable/` ablegen

---

## 🟢 NIEDRIG – Dokumentation & Sonstiges

**Manuelle Aufgabe (kein Code-Agent nötig):**
- [ ] App-Icon ersetzen (aktuell Platzhalter ic_launcher.xml) – Grafikaufgabe

---

## 🟡 MITTEL – Zweites Layout (über Einstellungen wählbar)

**Prompt: Einstellungs-Screen mit Layout-Auswahl**
```
Bearbeite: "Einstellungs-Screen mit Layout-Auswahl erstellen" aus TODO.md.
Erstelle einen Einstellungs-Screen (z.B. als Dialog oder eigene Activity) mit Layout-Auswahl:
- Optionen: "Klassisch" (bestehendes Layout) und "Zonen" (neues 3-Zonen-Layout)
- Speichere die Auswahl in SharedPreferences
- Stelle sicher, dass MainActivity beim Start das gewählte Layout lädt
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: Screen in drei feste Zonen gliedern**
```
Bearbeite: "Screen in drei feste Zonen gliedern" aus TODO.md.
Erstelle das Grundgerüst der neuen Layout-View (Zonen-Layout):
- Vertikale Kette: HUD oben, Computer-Zone (~25%), Ass-Stapel (~30%), Spieler-Zone (~25%), Aktionsleiste unten (~48 dp)
- Feste Höhenanteile, nichts "schwimmt" frei
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: Computer-Zone aufbauen**
```
Bearbeite: "Computer-Zone aufbauen" aus TODO.md.
Implementiere die obere Zone in der neuen Layout-View:
- Blauer Rahmen um die Zone
- Links: Talon-Stapel (2-3 versetzte Karten) mit Zähler-Badge + Ablagestapel (gestrichelt wenn leer)
- Rechts: 4 Auslagereihen in 4 festen Rasterspalten, Karten fächern nach unten
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: Spieler-Zone aufbauen**
```
Bearbeite: "Spieler-Zone aufbauen" aus TODO.md.
Implementiere die untere Zone als Spiegel der Computer-Zone:
- Grüner Rahmen (Spielerfarbe)
- Links: 4 Auslagereihen, rechts: Ablagestapel + Talon mit Zähler-Badge
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: Ass-Stapel als 2x4-Block mittig einrichten**
```
Bearbeite: "Ass-Stapel als 2x4-Block mittig einrichten" aus TODO.md.
Implementiere die mittlere Zone:
- 8 Slots als 2 Zeilen x 4 Spalten, mittig zentriert
- Vertiefte Fläche oder eigener Rahmen
- Belegte Slots zeigen die Karte (offen), leere Slots gestrichelt mit Suit-Symbol
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: Auslagereihen auf feste Rasterspalten ausrichten**
```
Bearbeite: "Alle Auslagereihen auf feste Rasterspalten ausrichten" aus TODO.md.
Richte alle 8 Auslagereihen (4 Computer + 4 Spieler) auf feste Rasterspalten aus:
- Gleiche Spaltenbreite über beide Zonen hinweg
- Karten fächern innerhalb der Spalte
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: Karten-Fächer mit konstanter Überlappung**
```
Bearbeite: "Karten-Fächer mit konstanter Überlappung (~30 % der Kartenhöhe)" aus TODO.md.
Implementiere das Fächer der Karten in allen Auslagereihen:
- Konstante Überlappung von ~30 % der Kartenhöhe, egal wie lang die Reihe
- Oberste Karte leicht hervorgehoben, Rest dezenter
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: HUD-Leiste oben zusammenführen**
```
Bearbeite: "HUD-Leiste oben zusammenführen" aus TODO.md.
Erstelle die HUD-Leiste oben (~48 dp):
- Links: Menü-Icon (☰), öffnet Einstellungen/Neues Spiel/Reset
- Mitte: Timer
- Rechts: Zugstatus mit Farbpunkt ("● Computer ist am Zug" / "● Du bist am Zug")
- Trennlinie nach unten
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: Restkarten-Zahlen als Badge am Talon**
```
Bearbeite: "Freistehende Restkarten-Zahlen (31/32) entfernen, als Badge am Talon zeigen" aus TODO.md.
Entferne die freistehenden Zahlen und zeige sie als Badge am Talon-Stapel:
- Computer-Talon: Badge mit Restkartenanzahl
- Spieler-Talon: Badge mit Restkartenanzahl
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: Aktive Zone farblich hervorheben**
```
Bearbeite: "Aktive Zone farblich hervorheben" aus TODO.md.
Hebe die Zone des Spielers am Zug farblich hervor:
- Dickerer/leuchtender Rahmen (Glow) um die aktive Zone
- Schmalerer Rahmen um die inaktive Zone
- Umschaltung bei Zugwechsel
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: 180°-Drehung entfernen**
```
Bearbeite: "180°-Drehung entfernen, Gegnerkarten aufrecht darstellen" aus TODO.md.
Entferne die 180°-Drehung der Computerkarten im neuen Layout:
- Alle Karten (auch Gegner) stehen aufrecht und lesbar für den Spieler
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: Rückgängig als FAB unten rechts**
```
Bearbeite: "Rückgängig als dezenter FAB unten rechts umsetzen" aus TODO.md.
Implementiere die Aktionsleiste unten (~48 dp):
- Rundes FAB (↺) unten rechts, dezent gefärbt
- Klick ruft die Rückgängig-Funktion auf
- Links Platz frei lassen (für späteren "Stopp!"-Ruf)
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: Leere Stapel und Slots als gestrichelte Platzhalter**
```
Bearbeite: "Leere Stapel und Slots als gestrichelte Platzhalter andeuten" aus TODO.md.
Zeige leere Stapel und Slots als gestrichelte Platzhalter:
- Ablagestapel, Talon (wenn leer), Ass-Slots
- Einheitlicher gestrichelter Rahmen über alle leeren Bereiche
Modell-Empfehlung: GLM 5.3 Hoch
```

---

## 🔵 SPÄTER – Erweiterte Features (nach Release 1.0)

**Manuelle Aufgabe (kein Code-Agent nötig):**
- [ ] Eigene Kartengrafiken & Sounds – Grafikaufgabe

---

## 🐛 GITHUB ISSUES – Startprompts

**Prompt: Issue #1 – Handkarte größer anzeigen**
```
Bearbeite GitHub Issue #1: "wenn der user eine Karte in der Hand hat, muss sie größer werden".
Implementiere in GameView.kt und ZonesGameView.kt:
- Die oberste aufgedeckte Handkarte des aktuellen Spielers soll vergrößert dargestellt werden
- Entweder als festes Detail-Overlay am unteren Bildschirmrand oder per Tipp auf die Handkarte
- Optional: Einstellung in SettingsActivity, ob die Vergrößerung per Tipp oder automatisch erfolgen soll
- Stelle sicher, dass beide Layouts (Klassisch + Zonen) das Feature unterstützen
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: Issue #2 – Settings-Checkboxen umschaltbar machen**
```
Bearbeite GitHub Issue #2: "Man kann die checkboxen nicht beliebig umschalten".
In SettingsActivity.kt:
- Prüfe, warum Switches/RadioButtons nicht frei umgeschaltet werden können
- RadioButtons in einer RadioGroup können standardmäßig nicht abgewählt werden – falls das gewünscht ist, prüfe ob das Verhalten korrigiert werden muss oder ob es an fehlenden Listenern liegt
- Stelle sicher, dass alle Einstellungen (Stopp, Priorität, Handkarte, Sequenz, Layout) beim Speichern korrekt übernommen werden
Modell-Empfehlung: GLM 5.3 Niedrig
```

**Prompt: Issue #3 – 35er-Stapel umdrehen ohne Zugwechsel**
```
Bearbeite GitHub Issue #3: "Das umdrehen [des 35er-Stapels] ist kein eigener Zug, wird aktuell als Zug betrachtet".
In Game.kt, Methode tapHand():
- Wenn die Hand leer ist und die Waste nicht, wird aktuell die Waste zurück auf die Hand gelegt UND der Zug beendet (currentPlayer wechselt)
- Das Umdrehen soll KEIN eigener Zug sein: currentPlayer darf sich NICHT ändern, kein stoppClaimableFor setzen
- Prüfe auch isBlocked() und checkWinner(), ob sie das Umdrehen korrekt behandeln
- Füge Unit-Tests hinzu, die prüfen, dass tapHand() beim Umdrehen den currentPlayer nicht wechselt
Modell-Empfehlung: GLM 5.3 Hoch
```

**Prompt: Issue #4 – End-Screen nach Spielende**
```
Bearbeite GitHub Issue #4: "Am Ende des spiels [muss noch was passieren]".
Implementiere einen End-Screen, der bei Spielende (winner != null oder isDraw) angezeigt wird:
- In GameView.kt und ZonesGameView.kt: Statt nur Text-Overlay einen richtigen Dialog/Screen mit Ergebnis (Gewinner/Verlierer/Unentschieden), Spielstatistik (Züge, Dauer) und Buttons (Neues Spiel, Zum Menü)
- MainActivity.kt: onGameEnd-Callback erweitern um Statistik-Anzeige
- strings.xml: Neue Strings für End-Screen
- Stelle sicher, dass der End-Screen in beiden Layouts (Klassisch + Zonen) konsistent ist
Modell-Empfehlung: GLM 5.3 Hoch
```

---

## 📊 Zusammenfassung offener Code-Aufgaben

| Priorität | Aufgabe | Modell | Grund |
|-----------|---------|--------|-------|
| 🟡 MITTEL | Zweites Layout – alle 13 Punkte | GLM 5.3 Hoch | Feature-Arbeit über mehrere Dateien (neue Layout-View, GameView/MainActivity, SharedPreferences, Ressourcen) mit Architektur-Entscheidungen (Umschaltmechanismus) |
| 🐛 Issue #1 | Handkarte größer anzeigen | GLM 5.3 Hoch | UI-Feature über GameView.kt + ZonesGameView.kt mit neuem Overlay-Verhalten |
| 🐛 Issue #2 | Settings-Checkboxen umschaltbar | GLM 5.3 Niedrig | Ein-Datei-Änderung in SettingsActivity.kt, klar umrissen |
| 🐛 Issue #3 | 35er-Stapel umdrehen ohne Zug | GLM 5.3 Hoch | Game-Logik in Game.kt mit Zugfluss-/Blockade-Auswirkungen |
| 🐛 Issue #4 | End-Screen nach Spielende | GLM 5.3 Hoch | Feature über beide Views + MainActivity + Ressourcen |

> Manuelle Aufgaben ohne Code-Agent: GitHub Secrets, Keystore generieren, App-Icon ersetzen, Eigene Kartengrafiken & Sounds

---

*Generiert durch worker-bewertung Skill – Letzte Aktualisierung: 2025-12-11*
