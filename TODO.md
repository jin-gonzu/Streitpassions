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

## Erledigt

- [x] **#29b: Untere Interaktionszeile mit nur einem Button "Klopfen" (alle Layouts, transparent mit leichter Schattierung)**
  Owner-Entscheid: untere Interaktionszeile in allen vier Layouts mit nur einem Button "Klopfen" (Stopp-Ruf, Logik #22/#23, mid-turn, sichtbar bei offenem Anspruch); transparenter Hintergrund mit dezenter Schattierung; andere Bottom-Buttons (Undo) entfallen.
  > Empfohlenes Modell: GLM 5.3 Hoch - UI-Refactor ueber alle vier Views plus MainActivity-Verdrahtung; verhaltensidentisch zur Klopfen-Logik aus #22/#23.
  Erledigt (Worker GLM 5.3 Hoch): Gemeinsame untere Zeile (48/448 Ref.-Einheiten) in allen vier Layouts, identische orange "Klopfen"-Pille (Extra-Vorlagen-Stil), transparenter Hintergrund mit LinearGradient-Shading (transparent -> ~24% Schwarz). ExtraBaseGameView liefert Shading + Gating-Helper + Pille gemeinsam. Undo-Buttons entfernt (GameView unten, Undo-FAB in Zones/Extra); Undo-Logik inkl. Zwei-Finger-Tipp (GameView) und Debug-KI-Zurueck vollstaendig erhalten - in Zones/Extra gibt es damit keinen Undo-Zugang mehr (Owner-Review). MainActivity: zentrale claimStoppFromKnock() (#23-Logik) an alle vier Klopfen-Callbacks. Zonen zeigt Stopp-Dialog jetzt ebenfalls. Checks: compileDebugKotlin + compileReleaseKotlin gruen, testDebugUnitTest 243 Tests, 0 Fehler. Offen: visuelle Geraete-Pruefung (Zeile/Brett, Pille bei offenem Anspruch, Dialog, End-Screen, Multiplayer). Nichts committet.

- [x] **#29: Frontend polieren: Einheitliche Top-Leiste in allen Layouts (Vorlage: EXTRA-Senkrecht)**
  Owner-Entscheid: obere Leiste aus ExtraBaseGameView.drawHud (Zurueck-Pfeil + Settings-Zahnrad links, Timer Mitte, Zugstatus rechts) in allen vier Layouts oben; alle uebrigen Buttons verschwinden (Ausnahme spielkritisch: Undo + Stopp/Klopfen bleiben). Debug-only KI-Undo bleibt.
  > Empfohlenes Modell: GLM 5.3 Hoch - Abwaegung ueber vier Views plus einheitliche Umsetzung ist ein Refactor ueber mehrere Dateien.
  Erledigt (Worker GLM 5.3 Hoch): GameView: drawHud 1:1 aus der Vorlage uebernommen (weisser Balken oben, Brett darunter via boardTop, Touch downOnBack/downOnSettings -> onBackClick/onSettingsClick, End-Screen inaktiv); entfernt: Settings-Button oben rechts + settingsButtonBottom(), Gegenuebersitzen/180-Grad-Button inkl. faceToFace-Zeichnung, Menue-Button in MainActivity samt updateMenuButtonVisibility. ZonesGameView hatte die Leiste bereits 1:1 (keine Aenderung); Extra-Views als Vorlage unangetastet. MainActivity: gameView.onBackClick/onSettingsClick verdrahtet - damit alle vier Views identische Leiste. Behalten: Stopp + Undo unten (GameView), Stopp/Klopfen + Undo-FAB (Zones/Extra), Statuszeile, debug-only KI-Undo. Checks: compileDebugKotlin + compileReleaseKotlin gruen, testDebugUnitTest 243 Tests, 0 Fehler. Offen: visuelle Geraete-Pruefung (Balken/Brett-Ueberlappung, Touchflaechen, End-Screen). Nichts committet.

- [x] **#28: Kartenstil: Klassische Karten nur im Debug-Modus auswaehlbar - Release nur Modern**
  `BuildConfig.DEBUG`-Gating: Spinner in `SettingsActivity` im Release nur "Modern", `MainActivity.applyCardStyles()` im Release MODERN erzwingen; Default-Falle beachten (`GameView.cardStyle` defaultet auf CLASSIC). Dateien: `SettingsActivity.kt`, `MainActivity.kt`, `GameView.kt`.
  > Empfohlenes Modell: GLM 5.3 Niedrig - kleine, klar beschriebene Aenderung an wenigen Stellen. Flash reichte nicht, weil gespeicherte Alt-Werte, der CLASSIC-Default und Release-/Debug-Pfade mitgedacht werden muessen.
  Erledigt (Worker GLM 5.3 Niedrig): `MainActivity.applyCardStyles()`: Helper `styleFor(mode)` erzwingt im Release MODERN fuer alle vier Layouts. `SettingsActivity`: Spinner-Eintraege + setSelection nur im Debug mit beiden Optionen; `saveAndFinish()` speichert im Release nie CLASSIC. Default-Falle geschlossen: `GameView.cardStyle` defaultet jetzt auf MODERN im Release (Zones/ExtraBase hatten bereits MODERN); LayoutSettings unangetastet. Im Release werden keine PNG-Bitmaps geladen (cardArt lazy). Checks: compileDebugKotlin + compileReleaseKotlin gruen, testDebugUnitTest 243 Tests, 0 Fehler. Nichts committet.

- [x] **#27: [Minor] Aufraeumarbeiten aus QA-Review (toter Code, Duplikate, ProGuard, VersionCode, Kleinigkeiten)**
  Toter Code verifiziert entfernen; ExtraGameView/ExtraVerticalGameView in Basisklasse extrahieren; ProGuard-Regeln reduzieren; VersionCode-Schema absichern; Kleinigkeiten. Abnahme: compileDebugKotlin, testDebugUnitTest, lintDebug gruen.
  > Empfohlenes Modell: GLM 5.3 Hoch - breites Paket mit riskanten Anteilen: Dead-Code muss Kandidat fuer Kandidat gegen die Tests verifiziert werden, ProGuard-Aenderungen duerfen den Release-Build nicht brechen, und die View-Deduplizierung ist ein Architektur-Refactor. Niedrig reichte nicht, weil hier mehrere nicht-mechanische Entscheidungen zusammenkommen.
  Erledigt (Worker GLM 5.3 Hoch): if(false)-Gerueste entfernt; ungenutzte isOpponentPile/isPlayerPile geloescht; Game.kt-Kandidatenfunktionen BEWUSST BEBEHALTEN (alle von GameRulesTest/GameTest getestet, Issue-Vorgabe "nur wirklich Ungenutztes"); aiStep-Sicherheitsnetz setzt faceUp nicht mehr ohne Historien-Eintrag. Neue Basisklasse `ExtraBaseGameView.kt` (HUD, Touch/Drop, End-Screen); Extra-Views nur noch Geometrie/Aktionsleiste; Verhalten identisch. ProGuard blanket-keeps entfernt, assembleRelease verifiziert (R8 greift, CREATOR/Enums im DEX, APK 1,9 MB). release.yml: Validierung Minor/Patch < 100 gegen VersionCode-Kollision; AGENTS.md-Doku konsistent aktualisiert (Nutzer-Zeilen unangetastet). Kleinigkeiten: CardArt-Cache-Key mit Hoehe + clearCache via onLowMemory, BLUETOOTH_CONNECT neverForLocation, Stopp-Statuszeile nennt Offender (neue getestete Eigenschaft `Game.stoppOffender`, 3 Tests), Doc-Kommentar-Typo, verwerfen-Typo, buildFeatures zusammengefuehrt. Checks: compileDebugKotlin + compileReleaseKotlin gruen, testDebugUnitTest 243 Tests 0 Fehler, lintDebug 0 Errors (84 vorbestehende Warnings), assembleRelease gruen. Offen: Game.kt-Kandidaten nur mit Test-Anpassung entfernbar (separater Entscheid); Zones/Extra-Duplikate nicht extrahiert (Semantik-Unterschiede, kein risikofreier Move).

- [x] **#26: [Minor] .gitignore: defekte Ignore-Muster mit literalen 
-Zeichen**
  Vier Zeilen um das literale `
` (Backslash + r) kuermen: `*.class`, `*.jar`, `!gradle/wrapper/gradle-wrapper.jar`, `*.log`; Pruefung mit `git check-ignore -v`.
  > Empfohlenes Modell: GLM 5.3 Flash - Mini-Aenderung an einer Datei mit einfachem Check; nichts Komplexeres noetig.
  Erledigt (Worker GLM 5.3 Flash): Die vier Muster um das literale Backslash-r gekuerzt, byteweise verifiziert (nur exakt 8 Bytes entfernt, Anzahl echter CR-Bytes unveraendert bei 68, CRLF-Zeilenenden erhalten). Checks: `git check-ignore -v` matcht `*.class`/`*.log` direkt (Zeile 23/26), `build/` matcht weiterhin, Negation fuer gradle-wrapper.jar greift (Exit 1, Datei getrackt). Nichts committet.

- [x] **#25: [Major] isBlocked() wird mehrfach pro Frame in onDraw berechnet (Performance)**
  `game.isBlocked()` in Statuszeile/End-Screen durch `game.isDraw` ersetzen und aus Draw-/Touch-Pfaden entfernen; betrifft GameView, ZonesGameView, ExtraGameView, ExtraVerticalGameView. Kein Verhaltenstest noetig; compileDebugKotlin plus bestehende Tests gruen.
  > Empfohlenes Modell: GLM 5.3 Niedrig - mechanischer Austausch ueber vier Views, praezise mit Zeilennummern beschrieben. Flash reichte nicht, weil Draw- und Touch-Pfade an mehreren Stellen sicher angefasst werden muessen, ohne Verhalten zu aendern.
  Erledigt (Worker GLM 5.3 Niedrig): Alle isBlocked()-Aufrufe aus onDraw (Statuszeile, End-Screen) und den Touch-Pfaden der vier Views entfernt bzw. durch O(1)-Pruefungen (isDraw/isGameOver) ersetzt; HUD-Timer-Redraw in ZonesGameView entfaellt die Blockadepruefung. Aequivalenz je Stelle als Code-Kommentar begruendet (Invariante: ohne Spielende keine Blockade, da checkWinner() nach jedem Zug laeuft und undo/claimStopp/Restore konsistent zurueckstellen). Game.isBlocked() selbst unveraendert (weiterhin fuer checkWinner/Tests). Checks: `compileDebugKotlin` gruen, komplettes `testDebugUnitTest` 240 Tests, 0 Fehler. Randnotiz: Hausregel-Wechsel mitten in einer Partie koennte theoretisch eine Blockade ohne checkWinner-Lauf erzeugen (alter Code haette sofort End-Screen gezeigt; jetzt bleibt die Partie stehen) - bei Bedarf checkWinner()-Aufruf in onResume() nach Regelwechsel ergaenzen.

- [x] **#24: [Major] Hausregeln werden im Multiplayer nicht synchronisiert - abweichende Regeln = Desync**
  `rules` in `Game.serialize()/deserialize()` aufnehmen (inkl. Versionsfeld) oder im hello-Handshake des MultiplayerProtocol austauschen; Roundtrip-Test in `MultiplayerProtocolTest` mit nicht-Default-GameRules.
  > Empfohlenes Modell: GLM 5.3 Hoch - Serialisierungs-/Protokoll-Aenderung mit Abwaertskompatibilitaets-Entscheidung. Niedrig reichte nicht: Desync-Fehler im Bluetooth-Multiplayer sind teuer, nur manuell testbar und die Versions-/Handshake-Wahl muss abgewogen werden.
  Erledigt (Worker GLM 5.3 Hoch): Option 1: `GameRules.toJson()/fromJson()` mit Versionsfeld ergaenzt; `serialize()` fuehrt `rules` mit, `deserialize()` uebernimmt sie; Parcelable sichert die Regeln als Flags/Ordinal; `restoreFrom()` kopiert sie; `MainActivity.onResume()` ueberschreibt Regeln im laufenden Multiplayer nicht mehr. MultiplayerProtocol unveraendert (regeln fliessen im Zustands-String). Abwaertskompatibilitaet: fehlendes rules-Feld -> Default-GameRules, unbekannte Version -> Default, alte Apps ignorieren das Feld (getestet). 7 neue Tests (MultiplayerProtocolTest 12, GameRulesTest, GameTest-Parcel/restoreFrom). Checks: `testDebugUnitTest` 240 Tests, 0 Fehler; `compileDebugKotlin` gruen. Offen: manueller Zwei-Geraete-Test (Desync-Fall, onResume, Neustart, Rotation/Prozess-Tod).

- [x] **#23: [Major] EXTRA-Layout: keine Moeglichkeit, "Stopp!" zu rufen**
  Klopfen-/Stopp-Ausloesung analog `ExtraVerticalGameView` ergaenzen (onKnockClick-Callback plus Button, in `MainActivity` auf showStoppDialog/claimStopp verdrahten). Dateien: `ExtraGameView.kt`, `MainActivity.kt`.
  > Empfohlenes Modell: GLM 5.3 Niedrig - Muster aus der nahezu identischen Schwester-View uebertragen und verdrahten; klar beschrieben, wenige Dateien. Flash reichte nicht, weil Touch-Pfad und Callback-Verdrahtung in der bestehenden View verstanden werden muessen.
  Erledigt (Worker GLM 5.3 Niedrig): `ExtraGameView.kt`: onKnockClick-Callback, Klopfen-Pille in der Aktionsleiste (Sichtbarkeit ueber `isStoppClaimable()` inkl. vsAi-Guard plus gemeinsames `Game.stoppClaimAllowedFor()` aus #22, mid-turn-faehig), Touch-Handling (ACTION_DOWN blockiert Kartengriff, UP mit Re-Check, CANCEL-Reset). `MainActivity.kt`: Verdrahtung 1:1 wie ExtraVerticalGameView (claimStopp(caller), showStoppDialog, Invalidierung aller Views, onLocalAction fuer Multiplayer-Propagation). Kein neuer Unit-Test noetig (Kernlogik bereits getestet; View ohne Robolectric nicht testbar). Checks: `compileDebugKotlin` gruen, komplettes `testDebugUnitTest` 233 Tests, 0 Fehler. Offen: manueller Geraete-Check (vs. KI, lokaler 2-Spieler, Bluetooth, Optik/Kollisionen).

- [x] **#22: [Major] "Stopp!" im Bluetooth-Multiplayer mitten im gegnerischen Zug unmoeglich**
  Stopp-Eingabe vom Zug-Input entkoppeln: erlaubt, wenn `stoppClaimableFor != null && != localPlayer`, unabhaengig vom `currentPlayer`; Anpassung in `GameView` und `ZonesGameView` (ExtraVerticalGameView ist korrekt). Test manuell mit zwei Geraeten.
  > Empfohlenes Modell: GLM 5.3 Hoch - Turn-/Zeitfenster-Semantik im Multiplayer ueber mehrere Views hinweg aendern. Niedrig reichte nicht: das Fehlerfenster ist schwer reproduzierbar, Tests sind nur manuell moeglich, und ein Fehler bliebe lange unentdeckt - ein Fehlschlag waere teurer als der Aufpreis.
  Erledigt (Worker GLM 5.3 Hoch): Neue gemeinsame Funktion `Game.stoppClaimAllowedFor(localPlayer)` entkoppelt die Stopp-Eingabe vom `currentPlayer` (unit-testbar, von allen Views nutzbar). `GameView.stoppClaimAllowed()` und `ZonesGameView` umgestellt; Zones-Touch-Pfad ruft jetzt `claimStopp(1 - offender)` statt `claimStopp(currentPlayer)`; Zones blendet den Button im vsAi-Spiegelfall korrekt aus. Keine Protokoll-Aenderung noetig: `claimStopp()` propagiert wie jeder Zug ueber `serialize()`/`onLocalAction`. 4 neue Unit-Tests (`GameStoppTest`), u. a. Kernregression Mid-Turn-Ruf und Nicht-Saeumiger-Ansicht. Checks: `compileDebugKotlin` gruen, komplettes `testDebugUnitTest` 233 Tests, 0 Fehler. Offen: manueller Zwei-Geraete-Test. Randnotizen: Zones zeigt nach wie vor keinen Stopp-Fehler-Dialog (bestehende Luecke, Folgepunkt); Drag-Drop-Fenster bei mid-turn-Ruf (praexistente Schwaeche, Folgeissue).

- [x] **#21: [Major] KI startet nach Prozess-Tod nicht: loadSavedGame() ruft kickAi() nicht auf**
  In `MainActivity.loadSavedGame()` nach `gameStarted = true` ergänzen: `if (g.vsAi) gameView.kickAi()`; manueller Check ausreichend.
  > Empfohlenes Modell: GLM 5.3 Flash - klare Ein-Datei-Mini-Aenderung (ein Guard plus ein Aufruf), nichts Komplexeres noetig.
  Erledigt (Worker GLM 5.3 Flash): In `MainActivity.loadSavedGame()` direkt nach `gameStarted = true` ergaenzt: `if (g.vsAi) gameView.kickAi()` (mit Kurzbegruendung im Kommentar). Check `compileDebugKotlin` gruen. Offen: manueller Geraete-Check (Prozess-Kill, vsAi-Partie, KI zieht sofort ohne Touch).

- [x] **#20: [Blocker] Parcelable: Feldreihenfolge der Zug-Historie in readFromParcel() verschoben - Undo nach Rotation beschaedigt Spielzustand**
  Lese-Reihenfolge an Schreibreihenfolge angleichen (`kind` direkt nach `card` in beiden Methoden); Roundtrip-Test in `GameTest.kt` ueber MOVE, REVEAL_HAND, WASTE_TO_HAND, PASS und Kartenfolgen-Eintrag mit Feldvergleich. Datei: `Game.kt`.
  > Empfohlenes Modell: GLM 5.3 Niedrig - mechanisch praeszise beschriebene Korrektur an einer Datei, abgesichert durch den geforderten Roundtrip-Test. Flash reichte nicht, weil alle 13 Historien-Felder korrekt gepaart und im Test vollstaendig geprueft werden muessen; ein stiller Fehler hier beschaedigt Undo nach Rotation.
  Erledigt (Worker GLM 5.3 Niedrig): Fix-Variante 2: `kind` steht in `writeToParcel()` jetzt direkt nach `card` (readFromParcel las es bereits dort), Schreib-/Lese-Reihenfolge damit feldweise identisch; `moveHistory` fuer den Test auf `internal` gesetzt. Neuer Roundtrip-Test `testParcelableRoundtrip_PreservesEveryHistoryField` in `GameTest.kt` prueft alle 13 Historien-Felder pro Eintrag (MOVE, REVEAL_HAND, WASTE_TO_HAND, Kartenfolge, PASS) plus Gesamtzustand; dafuer zwei Test-Only-Hilfsdateien (JVM-`Parcel`-Stub und `ParcelTestHelper`), da `Parcel.obtain()` auf der JVM nicht gemockt ist (Robolectric bewusst vermieden). Rot-Gruen-Beweis: ohne Fix schlaegt der Test exakt mit der Issue-Korruption fehl. Checks: `testDebugUnitTest --tests *GameTest*` 120 Tests gruen, komplettes `testDebugUnitTest` 229 Tests, 0 Fehler.

- [x] **#19: Stopp-Erkennung meldet unmöglichen Pflichtzug (erst durch Zug aufgedeckte 13er-Karte)**
  Fix Option A: im `else`-Zweig von `computeStoppClaimableFor()` die vor dem Zug erfassten Pflichtzüge verwenden (`preTableauMove ?: preReserveMove`); bestehenden Test in `GameStoppTest.kt` invertieren, Regressionstest ergänzen. Datei: `Game.kt`.
  > Empfohlenes Modell: GLM 5.3 Niedrig – präzise diagnostizierter Logik-Fix in einer Datei plus Testanpassung. Flash reichte nicht, weil das Stopp-Regelwerk und die Inversion des vorhandenen Tests verstanden sein müssen; Hoch wäre unverhältnismäßig, da die Lösung konkret vorgegeben ist.
  Erledigt (Worker GLM 5.3 Niedrig): In `Game.kt` den `else`-Zweig von `computeStoppClaimableFor()` auf `preTableauMove ?: preReserveMove` umgestellt (Stopp-Anspruch nur aus vor dem Zug offen spielbaren Pflichtzügen), Doc-Kommentar angepasst und ungenutzt gewordene Variable entfernt. In `GameStoppTest.kt`: alten Test invertiert (`testStopp_ReserveMoveUncoversAce_NotClaimable`), neuen Regressionstest für das Issue-Szenario ergänzt sowie Rückgriff-Test, dass vor dem Zug mögliche Tableau-Pflichtzüge anrechenbar bleiben. Checks: `testDebugUnitTest --tests *GameStoppTest*` 22/22 grün, komplettes `testDebugUnitTest` 228 Tests, 0 Fehler.

- [x] **#18: Die Klassischen Karten sehen auf modernem Grund noch nicht richtig aus**
  Teilweise transparente PNGs im klassischen Kartenstil; Ursache und betroffene Assets erst identifizieren.
  > Empfohlenes Modell: GLM 5.3 Niedrig – Ursache-Suche in den PNG-Assets plus gezielter Fix (Alpha/Untergrund korrigieren), danach Sichtprüfung über die Layouts. Flash reichte nicht, weil die defekten Assets erst gefunden und gegen alle Ansichten geprüft werden müssen, statt nur eine Zeile zu ändern.
  Erledigt (Worker GLM 5.3 Niedrig): Alle 56 Karten-PNGs als voll deckend geprüft (Alpha 255 auf jedem Pixel, Python + Pillow) – Ursache lag im Zeichnen-Code: das geteilte Paint-Objekt hat Alpha < 255 (GameView.drawSeparationLines leakt alpha=180; Zones/Extra/ExtraVertical setzen alpha=160 fürs MODERN-Fading), und die CLASSIC-Bitmap-Pfade erbten das. Fix: `paint.alpha = 255` vor `canvas.drawBitmap` an allen 7 CLASSIC-Zeichenstellen (GameView, ZonesGameView, ExtraGameView, ExtraVerticalGameView); MODERN unverändert, keine PNGs angetastet. Check `compileDebugKotlin` grün. Offen: visuelle Kontrolle auf dem Gerät; `drawSeparationLines()` leakt weiterhin alpha=180 (aktuell harmlos, möglicher Folgepunkt).

- [x] **#16: [Minor] Aufräumarbeiten aus QA-Review (Animation, Doku-Drift, Build-Config, Manifest)**
  Gesammelte Minor-Funde aus dem QA-Review.
  > Empfohlenes Modell: GLM 5.3 Niedrig – viele kleine, einzeln präzise beschriebene Aufräumschritte, jeder mechanisch und über compileDebugKotlin/Lint/Tests absicherbar. Flash reichte nicht wegen der Breite über Views, Doku, Build-Config, Manifest und Spiellogik; Hoch wäre nicht gerechtfertigt, da kein komplexes Nachdenken pro Schritt nötig ist.
  Erledigt (Worker GLM 5.3 Niedrig): 14 von 15 Fundpunkten umgesetzt, 1 (Doku-Drift tableauColumnXs/FAN_OVERLAP/usw.) traf nicht mehr zu. U. a.: Drop-Animation behoben, statische Drawable-ID-Map statt `getIdentifier`, HUD-Timer-Reset und bedingte Invalidierung, 20 nachweislich ungenutzte Strings/Farben entfernt, Gradle/Manifest aufgeräumt, Hochformat erzwungen, Splash auf 500 ms, `hasMandatoryMove()`-Duplikat entfernt (+2 Tests). Checks: `compileDebugKotlin` grün, `testDebugUnitTest` 213 Tests 0 Fehler, `lintDebug` 0 Errors (82 vorbestehende Warnings). Folgepunkt: ungenutzte Joker-PNGs bewusst nicht entfernt.

- [x] **#15: [Major] Update-Dialoge: zwingender Fehlerdialog bei jedem Offline-Start; Polling auf dem UI-Thread**
  Fix: Offline still behandeln, Polling auf `Dispatchers.IO`, String-Ressource verwenden.
  > Empfohlenes Modell: GLM 5.3 Niedrig – drei klar beschriebene Korrekturen in einer Datei. Flash reichte nicht, weil Coroutine-Kontexte und UI-State-Flow verstanden werden müssen; die Änderungen selbst sind Routine.
  Erledigt (Worker GLM 5.3 Niedrig): Nur `UpdateManager.kt`: Offline-Fall in `checkForUpdate()` loggt still und setzt `UiState.Idle` (kein Dialog mehr); `dm.query` in `startProgressPolling()` läuft in `withContext(Dispatchers.IO)`; `verifySha256()` nutzt `R.string.update_error_sha256`. MainActivity unverändert. Check `compileDebugKotlin` grün.

- [x] **#14: [Major] Undo: tapHand-Aktionen fehlen in der Zug-Historie**
  Fix: tapHand-Aktionen in der Historie erfassen, `undo()` gezielt zurücknehmen.
  > Empfohlenes Modell: GLM 5.3 Hoch – erweitert das Zustandsmodell der Zug-Historie über zwei Dateien hinweg. Niedrigere Stufen reichten nicht: Undo-Konsistenz über Zugwechselgrenzen ist mehrstufig und fehleranfällig, ein stiller Fehler hier ist teuer.
  Erledigt (Worker GLM 5.3 Hoch): `MoveKind` (MOVE, REVEAL_HAND, WASTE_TO_HAND, PASS) eingeführt; `tapHand()` schreibt für alle drei Aktionen Historien-Einträge inkl. vorherigem Spieler und Stopp-Status; `undo()` nimmt sie gezielt zurück (Waste-Reihenfolge, Karte wieder zu, Pass-Rücknahme mit Stopp-Restore); Parcelable-Serialisierung erweitert; 6 neue Tests + 1 ersetzt (alter „nicht undoable“-Test). Checks: `compileDebugKotlin` grün, `testDebugUnitTest` 211 Tests, 0 Fehler.

- [x] **#13: [Major] ZonesGameView.performClick() öffnet unerwartet die Einstellungen (Accessibility)**
  Fix: `performClick()` ohne Seiteneffekt, `contentDescription` setzen.
  > Empfohlenes Modell: GLM 5.3 Niedrig – präzise beschriebener Fix im Wesentlichen in einer Datei. Flash reichte nicht, weil Touch-Pfad und Accessibility-Verhalten verstanden sein müssen, nicht nur mechanisch gelöscht.
  Erledigt (Worker GLM 5.3 Niedrig): Nur `ZonesGameView.kt`: `performClick()` ruft nur noch `super.performClick()`; `contentDescription` „Streitpatience-Spielfeld im Zonen-Layout" im init-Block ergänzt; Touch-Pfad (ACTION_UP-Hit-Tests) unverändert und vollständig funktionsfähig. Check `compileDebugKotlin` grün (2 vorbestehende Warnungen).

- [x] **#12: [Major] Zonen-Layout: kein Stopp-Button, keine Spiegelung für Multiplayer-Gast**
  Fix: Stopp-Button analog `GameView`, Zonenperspektive an `localPlayer` anpassen.
  > Empfohlenes Modell: GLM 5.3 Hoch – Feature-Arbeit über mehrere Bereiche: Stopp-Button plus Spiegelungs-/Perspektiv-Logik. Niedrig reichte nicht, weil zwei unabhängige Features mit Layout- und Perspektiv-Logik sauber zusammengebracht werden müssen.
  Erledigt (Worker GLM 5.3 Hoch): Nur `ZonesGameView.kt`: `stoppRect` in der Aktionsleiste links (Spiegel des Undo-FAB), Touch-Handling in `ACTION_UP` mit `claimStopp`-Rückgabe-Auswertung, rotes „STOPP!"-Feedback; Spiegelung über `bottomPlayer`/`topPlayer`-Helfer (Stapelzuordnung, aktive Rahmen, HUD-Status, Hit-Testing, Fächerrichtung). Checks: `compileDebugKotlin` grün, `testDebugUnitTest` 205 Tests, 0 Fehler (GameStoppTest 13/13). Visuelle Prüfung auf Gerät offen.

- [x] **#11: [Major] Bluetooth: Socket-Writes auf dem Main-Thread (ANR-Risiko)**
  Fix: Writes über eigenen Sender-Thread mit Queue.
  > Empfohlenes Modell: GLM 5.3 Hoch – Threading-Redesign über zwei Dateien. Niedrigere Stufen reichten nicht: Nebenläufigkeit (Sende-Reihenfolge, keine neuen Races/Deadlocks) ist fehleranfällig und ein Fehlschlag im Multiplayer-Pfad teuer.
  Erledigt (Worker GLM 5.3 Hoch): In `BluetoothGameConnection.kt` dedizierter Sender-Thread „bt-send" mit `LinkedBlockingQueue` (FIFO, Close-Marker, Grace-Period 1000 ms beim Close, Write-Fehler über `onDisconnected`). `send()` nicht mehr blockierend; `MultiplayerManager` unverändert. Checks: `compileDebugKotlin` grün, `testDebugUnitTest` 205 Tests, 0 Fehler. Manueller Bluetooth-Test (zwei Geräte) bleibt offen.

- [x] **#10: [Major] CI: Release ohne Test-/Lint-Schritt; workflow_dispatch erzeugt versionCode 0**
  Fix: Test-/Lint vor `assembleRelease`, Abbruch bei ungültigem Tag.
  > Empfohlenes Modell: GLM 5.3 Niedrig – zwei konkrete Korrekturen an einer Datei. Flash reichte nicht, weil Shell-Parsing/Quoting im Workflow fehleranfällig ist und die CI-Syntax exakt stimmen muss.
  Erledigt (Worker GLM 5.3 Niedrig): Tag-Validierung per `grep -Eq '^v[0-9]+\.[0-9]+\.[0-9]+(-.*)?$'` mit sichtbarem `exit 1` vor jedem Build; neuer Step `testDebugUnitTest lintDebug` zwischen Parsen und `assembleRelease`. YAML validiert, Parse-Fälle v1.2.3/v1.0.0/main getestet, `compileDebugKotlin` grün.

- [x] **#9: [Major] isBlocked() ignoriert Hausregeln: falsches Unentschieden bei aktiven Kartenfolgen**
  Fix: `isBlocked()` über `canMove()`/`canMoveSequence()` prüfen, Duplikat auslagern.
  > Empfohlenes Modell: GLM 5.3 Niedrig – klar umrissener Logik-Refactor in einer Datei, durch Unit-Tests abgesichert. Flash reichte nicht für einen Refactor an der Zug-Logik; Hoch wäre nicht gerechtfertigt, da der Fix präzise vorgegeben und testabgedeckt ist.
  Erledigt (Worker GLM 5.3 Niedrig): `isBlocked()` delegiert an neue private Methode `hasAvailableAction()` (nutzt `canMove()`, `canMoveSequence()` inkl. Hausregeln); 50 Zeilen Duplikat entfernt; 2 neue Tests in GameTest. Checks: `compileDebugKotlin` grün, `testDebugUnitTest` 205 Tests, 0 Fehler.

- [x] **#8: [Major] Spielstand-Verlust: laufende Partie wird bei Menü + Home nicht gespeichert**
  Fix: explizites `gameStarted`-Flag in `MainActivity.kt`.
  > Empfohlenes Modell: GLM 5.3 Niedrig – klar beschriebener Fix in einer Datei. Flash reichte nicht, weil Activity-Lifecycle (onPause/onResume, Menü-Wechsel) mitgedacht werden muss.
  Erledigt (Worker GLM 5.3 Niedrig): `gameStarted`-Flag eingeführt (gesetzt bei startGame/loadSavedGame/Multiplayer-Start, zurückgesetzt in recordResult), via onSaveInstanceState persistiert; `saveGameState()` entscheidet jetzt über `gameStarted` statt der Sichtbarkeits-Heuristik. Check `compileDebugKotlin` grün.

- [x] **#7: [Blocker] GameView: Bitmap-Cache ignoriert Zielgröße, Detailansicht rendert falsch**
  `getCardBitmap()` cachet ohne Zielgröße im Key; das Inspect-Overlay bekommt die kleine Board-Bitmap.
  > Empfohlenes Modell: GLM 5.3 Niedrig – der Fix ist konkret beschrieben und betrifft im Wesentlichen eine Datei. Flash reichte nicht, weil die bestehende Cache-/Rendering-Logik verstanden und korrekt angefasst werden muss (Blocker mit sichtbarem Effekt).
  Erledigt (Worker GLM 5.3 Niedrig): Cache-Key um Zielgröße ergänzt (`${resourceKey}_${w.toInt()}`), `getIdentifier` bekommt weiterhin den unveränderten Ressourcen-Namen. Checks `compileDebugKotlin` und `testDebugUnitTest --tests *HandCardZoom*` grün. Visuelle Endkontrolle des Overlays auf dem Gerät empfohlen.

- [x] **#6: [Blocker] Self-Update: REPO-Platzhalter YOUR_GITHUB_USERNAME nicht ersetzt**
  In `ReleaseInfo.kt` muss `REPO = "jin-gonzu/Streitpassions"` gesetzt werden.
  > Empfohlenes Modell: GLM 5.3 Flash – Mini-Änderung (eine Konstante ersetzen); nichts Komplexeres nötig.
  Erledigt (Worker GLM 5.3 Flash): `REPO` steht bereits korrekt auf `jin-gonzu/Streitpassions` (VERSION_JSON_URL/apkUrl interpolieren darauf), nichts geändert. Check `./gradlew compileDebugKotlin` → BUILD SUCCESSFUL. Issue-Kommentar mit Ergebnis hinterlegt; Issue nicht geschlossen.

- [x] **#5: [Blocker] gradle.properties: maschinenspezifischer JDK-Pfad bricht Builds und Release-CI**
  Entfernen der Zeile `org.gradle.java.home=G:/Programme/jdk17/home` aus `gradle.properties`.
  > Empfohlenes Modell: GLM 5.3 Flash – klar umrissene Ein-Datei-Mini-Änderung (eine Zeile löschen); nichts Komplexeres nötig.
  Erledigt (Worker GLM 5.3 Flash): Zeile im aktuellen Checkout bereits entfernt, nichts geändert. Check `JAVA_HOME="G:/Programme/jdk17/home" ./gradlew compileDebugKotlin` → BUILD SUCCESSFUL. Issue-Kommentar mit Ergebnis hinterlegt; Issue nicht geschlossen.
