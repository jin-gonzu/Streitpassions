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

## 🔵 SPÄTER – Erweiterte Features (nach Release 1.0)

**Manuelle Aufgabe (kein Code-Agent nötig):**
- [ ] Eigene Kartengrafiken & Sounds – Grafikaufgabe

---

## 📊 Zusammenfassung offener Code-Aufgaben

| Priorität | Aufgabe | Modell | Grund |
|-----------|---------|--------|-------|
| 🔴 KRITISCH | Unentschieden-Meldung erscheint zu oft | GLM 5.3 Hoch | Debugging über mehrere Dateien, Logik-Analyse |
| 🟢 NIEDRIG | Abstand zwischen Karten | GLM 5.3 Niedrig | Einfache UI-Anpassung, klare Beschreibung |
| 🟢 NIEDRIG | Karten in der Mitte gleich lagern | GLM 5.3 Niedrig | Einfache UI-Anpassung, klare Beschreibung |
| 🟢 NIEDRIG | Animationen für Kartenbewegungen | GLM 5.3 Niedrig | Einfache Animations-Logik, klare Beschreibung |

---

*Generiert durch worker-bewertung Skill – Letzte Aktualisierung: 2025-12-11*
