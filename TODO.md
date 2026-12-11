# Streitpatience: TODO – Offene Aufgaben

> **Status:** Projekt-Grundgerüst steht. Dies ist die Liste der **noch offenen** Aufgaben.
> **Letzte Validierung:** Alle abgeschlossenen Punkte wurden entfernt.

---

## 🔴 KRITISCH – Fehlerbehebungen

- [ ] **Unentschieden-Meldung erscheint zu oft:**
  - Aktuell wird `isDraw = true` in `checkWinner()` gesetzt, wenn `isBlocked()` true ist
  - Prüfen, ob die Blockade-Erkennung korrekt funktioniert oder zu früh auslöst
  - Nur bei echter Pattsituation (kein Spieler kann mehr ziehen) anzeigen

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

---

## 🟢 NIEDRIG – Dokumentation & Sonstiges

- [ ] **App-Icon ersetzen** (aktuell Platzhalter `ic_launcher.xml`)
  > **Hinweis:** Grafikaufgabe – kein Code-Agent nötig

---

## 🔵 SPÄTER – Erweiterte Features (nach Release 1.0)

- [ ] **Eigene Kartengrafiken & Sounds**
  > **Hinweis:** Grafikaufgabe – kein Code-Agent nötig

---

## 📋 Modell-Zusammenfassung (nur offene Code-Aufgaben)

> **Hinweis:** Alle Code-Aufgaben sind erledigt. Offene Punkte sind nur noch manuelle Aufgaben (GitHub Secrets, Keystore, Grafiken, UI-Feinjustierung).

---

> **Wichtig:** Die Agenten starten **nicht automatisch**. Jede Code-Session muss manuell mit den Prompts aus [AGENT-PROMPTS.md](file:///G:/Software%20Development/Streitpassions/AGENT-PROMPTS.md) gestartet werden.

*Letzte Aktualisierung: Alle abgeschlossenen Aufgaben entfernt*
