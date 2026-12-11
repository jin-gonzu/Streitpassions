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

## 🔵 SPÄTER – Erweiterte Features (nach Release 1.0)

- [ ] **Eigene Kartengrafiken & Sounds**
  > **Hinweis:** Grafikaufgabe – kein Code-Agent nötig

---

## 📋 Modell-Zusammenfassung

| Priorität | Aufgabe | Modell | Begründung |
|-----------|---------|--------|------------|
| 🔴 KRITISCH | Unentschieden-Meldung erscheint zu oft | GLM 5.3 Hoch | Debugging über mehrere Dateien, Logik-Analyse |
| 🟢 NIEDRIG | Abstand zwischen Karten | GLM 5.3 Niedrig | Einfache UI-Anpassung, klare Beschreibung |
| 🟢 NIEDRIG | Karten in der Mitte gleich lagern | GLM 5.3 Niedrig | Einfache UI-Anpassung, klare Beschreibung |
| 🟢 NIEDRIG | Animationen für Kartenbewegungen | GLM 5.3 Niedrig | Einfache Animations-Logik, klare Beschreibung |

> **Hinweis:** Manuelle Aufgaben (GitHub Secrets, Keystore, Grafiken) benötigen keinen Code-Agent.

---

> **Wichtig:** Die Agenten starten **nicht automatisch**. Jede Code-Session muss manuell mit den Prompts aus [AGENT-PROMPTS.md](file:///G:/Software%20Development/Streitpassions/AGENT-PROMPTS.md) gestartet werden.

*Letzte Aktualisierung: Alle abgeschlossenen Aufgaben entfernt, Modell-Empfehlungen hinzugefügt*
