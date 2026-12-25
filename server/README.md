# Streitpatience Relay-Server

Kleiner TCP-Relay-Server, über den zwei Geräte der Streitpatience-App online
miteinander spielen (LAN und später Internet). Reines Kotlin/JVM, ohne
Android-Abhängigkeiten – läuft auf dem dedizierten **Raspberry Pi 3**.

Der Server versteht keine Spiellogik: Er verwaltet Räume (4-stelliger Code),
teilt die Rollen `host`/`guest` (Raum-Host) und die Spieler-Slots 0/1 zu und
leitet danach nur validierte Spiel-Nachrichten 1:1 an den Gegenpart weiter.
Reservierte Lobby-Nachrichten dürfen ausschließlich vom Server stammen.
Raum-Host-Rolle und Spieler-Slot sind entkoppelt: Verliert der Host die
Verbindung, wird der Gast Raum-Host, behält aber seinen Slot (Farbe).
Das Spiel-Protokoll (`hello`/`new`/`state`/`bye`/`stopp`) bleibt in der App,
siehe `app/.../multiplayer/MultiplayerProtocol.kt`.

## Protokoll (zeilenbasiertes JSON, eine Nachricht pro Zeile)

| Richtung        | Nachricht | Bedeutung |
|-----------------|-----------|-----------|
| Client → Server | `{"type":"join","payload":{"room":"ABCD","name":"Max"}}` | allererste Zeile; legt den Raum an, falls nötig |
| Server → Client | `{"type":"joined","payload":{"room":"ABCD","role":"host","slot":0}}` | Beitritt bestätigt; `role` = `host`/`guest` (Raum-Host-Rolle), `slot` = Spieler-Index 0/1, optional `peer` = Name des Gegenparts |
| Server → Client | `{"type":"peer_left","payload":{"room":"ABCD","peer":"Max","host":true}}` | Gegenpart hat den Raum verlassen; der Raum bleibt offen, der Empfänger ist (neu) Raum-Host |
| Server → Client | `{"type":"peer_joined","payload":{"room":"ABCD","peer":"Max"}}` | ein (Ersatz-)Spieler hat den frei gewordenen Platz übernommen |
| Server → Client | `{"type":"error","payload":{"code":"room_full","message":"..."}}` | Beitritt abgelehnt; danach close |
| danach beide Richtungen | `hello`/`new`/`state`/`bye`/`stopp` | valide Spiel-Nachrichten werden 1:1 relayed; andere Typen und fehlerhaftes JSON werden verworfen. Vor der ersten vollen Besetzung wird nur `hello` gepuffert |

Raumcode: 4 Zeichen aus `ABCDEFGHJKMNPQRSTUVWXYZ23456789` (ohne O/0/I/1).
Verlässt ein Spieler den Raum, bleibt er mit dem Verbleibenden **offen**:
Der Verbleibende erhält `peer_left`, behält seine Verbindung und kann auf
einen Ersatzspieler warten, der mit demselben Code den freien Slot übernimmt
(`peer_joined`). Erst wenn das letzte Mitglied geht, wird der Raum gelöscht.

## Bauen

```bash
./gradlew :server:installDist
# -> server/build/install/server/bin/server  (Startskript, braucht Java 17)
./gradlew :server:test          # Unit- + Loopback-Tests
```

## Setup auf dem Raspberry Pi 3 (LAN-Debug-Phase, Klartext)

```bash
# 1) Java 17 (JRE reicht) installieren
sudo apt update && sudo apt install -y openjdk-17-jre-headless

# 2) Distribution auf den Pi kopieren (vom Entwicklungs-PC aus)
scp -r server/build/install/server pi@<pi3-ip>:/opt/streitpatience-server

# 3) systemd-Service einrichten: /etc/systemd/system/streitpatience-server.service
#    (siehe unten), dann:
sudo systemctl daemon-reload
sudo systemctl enable --now streitpatience-server
sudo systemctl status streitpatience-server
# Logs: journalctl -u streitpatience-server -f
```

`streitpatience-server.service`:

```ini
[Unit]
Description=Streitpatience Relay-Server
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
WorkingDirectory=/opt/streitpatience-server
Environment=PORT=8080
Environment=BIND=0.0.0.0
ExecStart=/opt/streitpatience-server/bin/server --port 8080
Restart=always
RestartSec=3
User=pi

[Install]
WantedBy=multi-user.target
```

Danach lauscht der Server auf `<pi3-ip>:8080`. In der App im Startmenü
**„Online hosten“** bzw. **„Online beitreten“** wählen und als Server
`z. B. 192.168.178.20:8080` eintragen. Statische IP für den Pi 3 im Router
(DHCP-Reservierung) vergeben, damit die Adresse stabil bleibt.

**Wichtig:** Die App verbindet seit dem Wegfall des TLS-Schalters **immer
mit TLS** – der Klartext-Schnellstart oben funktioniert mit aktuellen
App-Versionen nicht mehr (der TLS-Handshake gegen einen Klartext-Server
schlägt fehl). Für die Nutzung mit der App daher den folgenden
TLS-Abschnitt verwenden. (Klartext bleibt nur als Transport-Option in
Debug-Builds zu lokalen Adressen bestehen, wird von der App aber nicht
mehr angeboten.)

## TLS + Portweiterleitung (Release/Internet)

1. **DuckDNS** (kostenlos, z. B. `streitpatience.duckdns.org`) einrichten und
   im Router auf die IP des Pi 3 zeigen lassen (DuckDNS-Client auf dem Pi 3
   aktualisiert die IP automatisch, z. B. per Cron alle 5 Min).
2. **Let's Encrypt Zertifikat** per DNS-01-Challenge (geht bei DuckDNS ohne
   offenen Port während der Ausstellung):
   ```bash
   sudo apt install -y certbot
   sudo certbot certonly --manual --preferred-challenges dns -d streitpatience.duckdns.org
   # DNS-TXT-Record bei DuckDNS eintragen, dann Enter
   ```
3. Zertifikat nach PKCS12 konvertieren (der Server lädt direkt PKCS12):
   ```bash
   sudo openssl pkcs12 -export \
     -inkey /etc/letsencrypt/live/streitpatience.duckdns.org/privkey.pem \
     -in /etc/letsencrypt/live/streitpatience.duckdns.org/fullchain.pem \
     -out /opt/streitpatience-server/keystore.p12 -passout pass:geheim
   sudo chown pi:pi /opt/streitpatience-server/keystore.p12
   ```
4. Service um TLS ergänzen:
   ```ini
   Environment=TLS_KEYSTORE_PATH=/opt/streitpatience-server/keystore.p12
   Environment=TLS_KEYSTORE_PASSWORD=geheim
   ```
   und `ExecStart=/opt/streitpatience-server/bin/server --port 8443`.
5. **Portweiterleitung** im Router: TCP 8443 → Pi 3:8443.
6. In der App Server `streitpatience.duckdns.org:8443` eintragen – die
   App verbindet immer mit TLS (es gibt keinen Schalter mehr). Android
   vertraut Let's Encrypt
   (ISRG Root X1) ab Android 7.1.1 – minSdk 26 ist also fein.
   Zertifikat-Erneuerung (certbot renew) ggf. automatisieren und den
   Service danach neu starten (`ExecStartPost`/Cron + `systemctl restart`).

## Sicherheit

- App: verbindet immer mit TLS (kein Klartext-Schalter mehr). Transport:
  Release-Builds lehnen Klartext generell ab; Debug-Builds erlauben ihn
  nur zu Loopback-, privaten, site-local-, link-local- und IPv6-ULA-Zielen –
  öffentliche Ziele werden bereits vor dem Connect abgelehnt.
- Internet: nur TLS-Port weiterleiten, nie 8080 (Klartext) öffnen.
- Relay-Allowlist: Nur `hello`/`new`/`state`/`bye`/`stopp` werden weitergeleitet;
  reservierte Lobby-Typen, unbekannte Typen und fehlerhaftes JSON verwirft der Server.
- Raumcode (4 Zeichen) ist die einzige „Auth“ – für Freundschaftspartien
  ausreichend. Der Server limitiert Zeilenlänge (256 Ki Zeichen) und Raumzahl (1000).
- Puffer: Vor der ersten vollen Besetzung wird nur `hello` gepuffert, maximal
  100 Zeilen und 16 Ki Zeichen pro Raum sowie 256 Ki Zeichen über alle Räume.
- Lesefristen: absolut 15 s für die Join-Zeile und 30 min für jede weitere
  Zeile; `SO_TIMEOUT` dient nur als Aufwach-Slice von einer Sekunde.
- DoS-Schutz: max. 64 gleichzeitig offene Verbindungen (`maxConnections`),
  Überschreitung wird sofort getrennt, bevor ein Handler-Thread gespawnt wird.
- Outbound: max. 32 Zeilen und 1 MiB wartende Bytes pro Peer; Writer und
  Closer laufen asynchron, volle Queues oder Schreibfehler trennen den Peer.
- Brute-Force-Schutz: max. 30 join-Versuche pro Absender-IP und 60 s
  (`maxJoinsPerWindow`/`joinWindowMillis`); Überschreitung antwortet mit
  `error`/`rate_limited` und trennt die Verbindung. Abgelaufene IP-Einträge
  werden zeitgesteuert entfernt.
- Keystore-Passwort nur aus `TLS_KEYSTORE_PASSWORD` oder der Datei laut
  `TLS_KEYSTORE_PASSWORD_FILE` – niemals als Kommandozeilen-Argument
  (in `ps` lesbar).
- Der Server loggt nur Raum-/Verbindungsereignisse, keine Spielinhalte.
