# TODO

## Offen

- [ ] **KI baut in einem Zug eine Folge auf eine Spalte auf (wirkt wie „2 Karten auf einmal")** – Beobachten: HARD spielt z. B. ♣7→♥8, dann ♥6→♣7 (auf ♥8) im selben Zug. Regelkonform (Einzelzüge), aber visuell irritierend bei schnellem Tempo. Lösung offen: entweder KI-Tempo pro Zug visuell klarer staffeln, oder Folge-Aufbau in der Anzeige hervorheben (z. B. kurzer Highlight der wachsenden Spalte), damit klar ist, dass es zwei Einzelzüge sind.Nie als Sequenz-Zug (Hausregel AUS) darstellen.
  > Empfohlenes Modell: GLM 5.3 Hoch – UI/Rendering-Frage (GameViewRenderer/BaseGameView) + KI-Timing, mehrere Stellen betroffen.

## Erledigt

- [x] **#46: Bug: tapReserve() ohne Besitzer-Prüfung** – Gelöst durch worker-glm-5-3-hoch. Owner-Check in `Game.tapReserve()`, Defense-in-Depth in BaseGameView.kt/GameView.kt, Regressionstest in GameTest.kt + ReserveFlipTest.kt. Checks grün (compileDebugKotlin + testDebugUnitTest). GitHub-Label: "in Bearbeitung abgeschlossen".
- [x] **#47: Bug: isBlocked() ignoriert 13er-Spitze** – Gelöst durch worker-glm-5-3-niedrig. `hasAvailableAction()` prüft jetzt verdeckte Reserve-Spitze (`tapReserve`). Regressionstest in GameTest.kt (136 Tests grün). GitHub-Label: "in Bearbeitung abgeschlossen".
- [x] **#48: Bug: Undo nimmt KI-Züge zurück** – Gelöst durch worker-glm-5-3-hoch. `Game.canUndo()` blockiert im vsAi-Modus KI-Einträge oben auf der History; `undo()` abgesichert. 4 Regressionstests in GameTest.kt (140 Tests grün). GitHub-Label: "in Bearbeitung abgeschlossen".
- [x] **#49: Bug: KI-Planung verschmutzt visitedTurnStates** – Gelöst durch worker-glm-5-3-hoch. Eigener `planVisitedStates`-Satz + `loopGuardStates`-Zeiger in AiPlayer.kt; Sim-Zustände landen nicht mehr im echten Loop-Schutz. Neuer Test in AiPlayerTest.kt, volle Suite 443 Tests grün. GitHub-Label: "in Bearbeitung abgeschlossen".
- [x] **#50: Bug: KI-Freeze (IndexOutOfBounds-Endlosschleife)** – Gelöst durch worker-glm-5-3-hoch. Bounds-Check im Resume-Pfad von `chooseAction()` + Circuit-Breaker in `GameView.aiStep()`. Regressionstest validiert gegen unfixierten Zustand (schlägt ohne Fix mit exakt `Index 1 out of bounds` fehl). Volle Suite 460 Tests grün. GitHub-Label: "in Bearbeitung abgeschlossen".
- [x] **#51: Bug: KI klopft nicht bei gegnerischer Tableau-Karte (owner-Check)** – Gelöst durch worker-glm-5-3-hoch. Owner-Check in `findAllFoundationMovesFrom()`/`findOwnPileFoundationMove()` entfernt; 3 Regressionstests (P1 Tableau, P2 eigener Stapel, Spiegelfall). GameTest 143 Tests grün, AiClaimStoppTest 23/23 grün, volle Suite grün. GitHub-Label: "in Bearbeitung abgeschlossen".
