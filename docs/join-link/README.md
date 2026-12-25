# Join-Link „Partie teilen“ – Setup der Link-Domain

Die App-Version mit diesem Feature kann gehostete Online-Partien als Link
teilen (Share-Button im Warte-Dialog → WhatsApp, Signal, SMS …). Tippt der
Empfänger auf den Link, öffnet sich die App direkt mit vorbefülltem
Online-Dialog (Server, Raumcode) – er bestätigt nur noch mit seinem
Namen. Die Verbindung läuft immer mit TLS.

Technisch ist das ein **Android App Link**: `https://<link-domain>/join?...`.
Damit Android den Link der App zuordnet statt den Browser zu öffnen, muss die
Domain die App über eine Datei `/.well-known/assetlinks.json` verknüpfen.
**Diese Verknüpfung ist der einzige manuelle Schritt, der vor dem produktiven
Einsatz noch aussteht** – im Code ist alles vorbereitet.

## Link-Format

```
https://<link-domain>/join?server=<host>:<port>&room=<CODE>
```

Frühere Links mit optionalem `&tls=1` (aus der Zeit mit TLS-Schalter in der
App) werden beim Parsen weiterhin akzeptiert – das Flag wird ignoriert, da
die App seitdem immer mit TLS verbindet.

- `<link-domain>` ist **nicht** der Spiel-Server, sondern eine beliebige
  HTTPS-Domain, die du kontrollierst (siehe unten). Server-Adresse und
  Raumcode stehen in den Query-Parametern.
- Baut und parst die Links: `app/src/main/java/com/example/streitpatience/JoinLink.kt`
  (Tests: `JoinLinkTest.kt`).

## Einrichtung (einmalig)

1. **Domain wählen.** Beispiel: `join.deine-domain.de`. Sie muss per HTTPS
   erreichbar sein. Optionen:
   - **GitHub Pages** (einfachste Variante, kein Server-Umbau): ein
     öffentliches Repo mit den Dateien aus diesem Ordner, Pages aktivieren,
     unter `https://<user>.github.io/<repo>/` erreichbar. Eigene Domain per
     CNAME möglich.
   - **Eigener Server** (z. B. der Raspberry Pi mit dem Relay-Server): ein
     kleiner HTTP-Server oder Reverse-Proxy, der `/.well-known/assetlinks.json`
     und `/join` ausliefert.
2. **Domain im Code eintragen.** In `app/build.gradle.kts` die Variable
   `joinLinkHost` von `join.streitpatience.example.org` auf die echte Domain
   ändern. Der Wert speist automatisch den Manifest-Placeholder
   (`AndroidManifest.xml`, intent-filter mit `autoVerify="true"`) und
   `BuildConfig.JOIN_LINK_HOST` (Link-Bau im `MultiplayerController`).
3. **SHA256-Fingerprint des Release-Keystores ermitteln:**

   ```bash
   keytool -list -v -keystore <dein-keystore> -alias <keyAlias>
   # Ausgabe: SHA256: AA:BB:CC:...
   ```

4. **`assetlinks.json` anpassen und veröffentlichen.** Den Platzhalter in
   `docs/join-link/assetlinks.json` durch den Fingerprint aus Schritt 3
   ersetzen (Doppelpunkte können bleiben oder entfernt werden) und die Datei
   unter `https://<link-domain>/.well-known/assetlinks.json` erreichbar
   machen. Inhalt muss mit `application/json` ausgeliefert werden.
5. **Fallback-Seite veröffentlichen.** `docs/join-link/index.html` unter
   `https://<link-domain>/join` (und optional `/`) ablegen. Sie erscheint,
   wenn der Empfänger die App **nicht installiert** hat, und verweist auf den
   GitHub-Release-Download.

## Testen

- Link manuell öffnen (z. B. per `adb shell am start -a android.intent.action.VIEW -d "https://<link-domain>/join?server=192.168.178.20:8080&room=K7XQ"`)
  – die App muss den Online-Dialog vorbefüllt öffnen.
- `autoVerify` prüft Android beim Installieren gegen die veröffentlichte
  `assetlinks.json`. **Wichtig:** Geprüft wird der Fingerprint des
  installierten Builds – ein Debug-Build (anderer Key) wird nicht automatisch
  verknüpft, dann erscheint der „App öffnen mit …“-Chooser. Der Release-Build
  (mit dem Keystore aus Schritt 3) öffnet direkt.
- Verteilter Stand prüfen:
  `adb shell pm get-app-links com.example.streitpatience`

## Hinweise und Grenzen

- **LAN vs. Internet:** Der Link enthält die Server-Adresse wie eingegeben.
  Eine LAN-IP (`192.168.x.x`) funktioniert nur im selben Netz; für Freunde
  unterwegs braucht es einen öffentlich erreichbaren Relay-Server (TLS).
- **Sicherheit:** Wer den Link hat, kann mit dem Raumcode beitreten – bei
  2-Spieler-Partien unter Bekannten akzeptabel; der Server hat zusätzlich
  Join-Rate-Limits. Der Empfänger bestätigt den Beitritt bewusst im Dialog
  (kein stiller Auto-Join).
- Die Raumcode-Eingabe von Hand funktioniert weiterhin wie bisher – der Link
  ist eine Abkürzung, kein Ersatz.
