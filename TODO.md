# TODO

## Offen


- [ ] **#17: KI-Gegner: Schwierigkeitsgrade (Leicht / Mittel / Schwer) zum Erlernen des Spiels**
  Drei KI-Stufen (Leicht = absichtlich suboptimal mit seeded Random, Mittel = teils Zufallszug, Schwer = heutige Logik); Auswahl vor Spielstart, Persistenz, Anzeige im Spiel, Unit-Tests, README-Abschnitt. Dateien: `Game.kt`, `GameView.kt`, `MainActivity.kt`, AiPlayer, Settings.
  > Empfohlenes Modell: GLM 5.3 Hoch – Feature-Arbeit über mehrere Dateien: KI-Zugauswahl (Strategy-Pattern), Einstellungs-UI, Persistenz, Spielanzeige, Doku und Tests müssen konsistent zusammengebracht werden. Niedrig reichte nicht, weil Zugauswahl-Strategien und deterministische Testbarkeit über Logik und UI hinweg gemeinsam entworfen werden müssen.


- [ ] **#30: KI-Verbesserung: Gegner-Karten vom eigenen 13er-Stapel nicht auf leere Tableau-Felder ablegen**
  In `AiPlayer.scoreMove()` Reserve → Tableau auf 0 abwerten, wenn `card.owner != player` und die Karte auf ihrem Vorgänger aufsetzt (Gegner stapelt sonst zurück); Ausnahme bei echtem Folgeschaden aufrechnen. Tests in `AiPlayerTest` inkl. Gegenprobe. Datei: `AiPlayer.kt`.
  > Empfohlenes Modell: GLM 5.3 Niedrig – klar spezifizierte Bewertungsanpassung in einer Datei inklusive Tests und Gegenprobe. Flash reichte nicht, weil Stapel-, Owner- und Anschluss-Bedingungen samt Ausnahme spielerisch korrekt sein müssen.

- [ ] **#31: KI: 1-Ply-Gegenzug-Bewertung – Züge bestrafen, die dem Gegner den besten Zug schenken**
  In `bestMove()` Top-N-Kandidaten auf einer Zustandskopie (via serialize/deserialize) simulieren und besten Gegnerzug abziehen (Minimax-lite, Faktor tunen); löst #30 generalisiert. Tests in `AiPlayerTest`.
  > Empfohlenes Modell: GLM 5.3 Hoch – mehrstufige algorithmische Feature-Arbeit an der KI-Kernbewertung: Zustandsklon, Kandidaten-Pruning, Score-Kombination, Performance-Budget. Niedrig reichte nicht, weil Simulation und Bewertung mehrschichtig ineinandergreifen und Debugging bei Fehlverhalten aufwendig ist.

- [ ] **#32: KI: Streit-Zielbewertung – wohin und mit welcher Karte angreifen**
  In `scoreMove()` für `ownSource && toOpponent` differenzieren: Ablage Bonus (92), Reserve bei foundation-fertiger oder sofort tableau-fähiger Karte stark abwerten. Tests: Ablage wird gewählt, foundation-fertige Karte nicht auf die Reserve. Datei: `AiPlayer.kt`.
  > Empfohlenes Modell: GLM 5.3 Niedrig – konditionale Bewertungsregel in einer Datei, Tests und Grenzwerte sind vorgegeben. Flash reichte nicht, weil die differenzierten Bedingungen korrekt auf die Spielregeln abgebildet werden müssen.

- [ ] **#33: KI: Kartenfolgen (Sequenz-Züge) nutzen, wenn die Hausregel aktiviert ist**
  Sequenz-Kandidaten in `bestMove()` aufnehmen (isRun/canMoveSequence, Scoring ~75 mit Bonus/Abzug), `AiAction` um Sequenz-Fall erweitern und `game.moveSequence()` in `executeNext()` ausführen; Tests inkl. Gegenprobe bei `sequenceMovesEnabled == false`. Dateien: `AiPlayer.kt`, ggf. `Game.kt`.
  > Empfohlenes Modell: GLM 5.3 Hoch – erweitert Kandidatengenerierung, Scoring und das Aktions-Modell der KI über mehrere Bereiche; Hausregel-Abhängigkeit und Ausführungspfad (moveSequence) müssen sauber zusammenarbeiten. Niedrig reichte nicht, weil das Action-Modell angefasst und gegen Regeln und Tests abgesichert werden muss.

- [ ] **#34: KI: Leeres Tableau-Feld nur erzeugen, wenn die KI im selben Zug eine Folgekarte dort ablegen kann**
  Bei der 80-Punkte-Bewertung prüfen, ob danach eine eigene spielbare Karte (Hand-Top aufgedeckt oder Reserve-Top) auf ein leeres Tableau darf; sonst abwerten. Zwei Tests in `AiPlayerTest`. Datei: `AiPlayer.kt`.
  > Empfohlenes Modell: GLM 5.3 Niedrig – statische Prüfung in einer Bewertung mit vorgegebenen Tests; klar umrissen. Flash reichte nicht, weil die Folgekarten-Bedingung korrekt gegen canMove/baseCanMove geprüft werden muss.

- [ ] **#35: KI: Phasen-/Rennbewertung – bei Führung Tempo spielen, bei Rückstand blockieren**
  Verhältnis der Restkarten (hand + waste + reserve) bestimmen und als Modus-Faktoren in `scoreMove()` umsetzen (Führung → Tempo, Rückstand → Blockieren, sonst Status quo); Schwellwerte konfigurierbar für #17. Tests mit konstruierten Lagen in `AiPlayerTest`.
  > Empfohlenes Modell: GLM 5.3 Niedrig – Entwurf ist vorgegeben und betrifft im Kern eine Datei mit Tests; die Faktor-Abstimmung erfordert Spiellagen-Verständnis. Flash reichte nicht, weil die Bewertungszweige und Schwellwerte spielerisch korrekt abgebildet werden müssen; Hoch ist nicht nötig, da kein Risiko- oder Architekturpfad berührt wird.

- [ ] **#36: KI: Kleinere Verbesserungen (Reserve-vs-Hand-Tiebreak, Fehler-Robustheit, Schwierigkeitsgrade-Mapping)**
  1) 99er-Tiebreak: Reserve vor Hand, wenn die aufgedeckte Reserve-Karte sofort spielbar ist; 2) wiederholte Exceptions in `GameView.aiStep()` nach Schwellwert abbrechen statt Endlos-Retry; 3) Schwierigkeitsgrade aus #17 mit den Heuristiken #31–#35 befüllen. Tests in `AiPlayerTest`.
  > Empfohlenes Modell: GLM 5.3 Niedrig – drei klar beschriebene Kleinpunkte an wenigen Dateien. Flash reichte nicht, weil Tiebreak-Logik und Retry-Abbruch testbar korrekt sein müssen; Punkt 3 setzt #17 und #31–#35 voraus und sollte erst danach umgesetzt werden.