# Streitpatience: TODO

## Einrichten
- [ ] Android Studio: New Project → "Empty Views Activity", Sprache Kotlin, Package `com.example.streitpatience`
- [ ] `Game.kt`, `GameView.kt` und `MainActivity.kt` in den Package-Ordner kopieren (vorhandene MainActivity ersetzen)
- [ ] App auf Emulator oder Handy starten

## Regeln (mit euren Hausregeln abgleichen)
- [ ] "Stopp!"-Regel: Gegner darf den Zug abbrechen, wenn ein Pflichtzug übersehen wurde
- [ ] Vorrang der Züge (z. B. zuerst Dreizehner auf die Ass-Stapel)
- [ ] Prüfen, wer beginnt, auch bei gleichem Rang der Dreizehner-Karten
- [ ] Prüfen, ob eine aufgedeckte Handkarte sofort gespielt oder abgelegt werden muss
- [ ] Blockade erkennen (unentschieden)

## Bedienung
- [ ] Gültige Ziele beim Ziehen hervorheben
- [ ] Ungültige Züge mit Animation zurückspringen lassen
- [ ] Lange Reihen besser lesbar machen (zoomen oder antippen zum Ansehen)
- [ ] Ganze Kartenfolgen verschieben (falls bei euch erlaubt)
- [ ] Rückgängig-Funktion
- [ ] Obere Seite um 180° drehen (wenn man sich gegenübersitzt)

## Technik
- [ ] Spielstand speichern (beim Drehen des Geräts geht das Spiel aktuell verloren)
- [ ] Hochformat festlegen oder Querformat gestalten
- [ ] Unit-Tests für `canMove` und `move`

## Später
- [ ] Eigene Kartengrafiken und Sounds
- [ ] Startmenü mit Spielernamen und Punktestand
- [ ] Computergegner
- [ ] Online-Modus (z. B. Firebase) oder Bluetooth
