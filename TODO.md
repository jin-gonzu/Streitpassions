# TODO

## Offen

## Offen

## Erledigt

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
