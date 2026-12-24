# eblocker-quic-proxy

Transparenter QUIC/HTTP/3-MITM-Proxy für eBlocker. Der Daemon terminiert HTTP/3 auf
UDP `:3140`, erzeugt Leaf-Zertifikate pro SNI aus der eBlocker-CA und schickt jeden
Request zur Filterung durch den lokalen eBlocker-ICAP-Server. Nur wenn ICAP mit
`204 No Modification` antwortet (typischerweise Streaming-/Großantworten oder
deaktivierter Upstream-Forwarder), holt der Proxy die Antwort selbst per HTTPS
(HTTP/2 oder HTTP/1.1) und streamt sie an den Client. Extended CONNECT für WebSocket
und WebTransport wird ebenfalls über ICAP REQMOD gefiltert und bei erlaubtem Request
sauber getunnelt.

## Build & Test

```bash
make test
make all
```

Benötigt Go 1.27.5 (siehe `go.mod`). `make all` baut statische Linux-Binaries
(CGO deaktiviert, `-trimpath -ldflags="-s -w"`):

- `build/eblocker-quic-proxy-amd64`
- `build/eblocker-quic-proxy-arm64`

Abhängigkeiten: `github.com/quic-go/quic-go v0.61.0`,
`github.com/quic-go/webtransport-go v0.12.0` (dazu passende WebTransport-Implementierung)
und `github.com/dunglas/httpsfv v1.1.0` für Structured-Field-Header.

## Flags und Defaults

| Flag | Default | Bedeutung |
|---|---|---|
| `-listen` | `:3140` | UDP-Listen-Adresse; Wildcard bindet auf Linux dual-stack IPv4/IPv6 |
| `-icap` | `127.0.0.1:1344` | lokaler ICAP-Server (`host:port`) |
| `-ca-cert` | `/opt/eblocker-icap/keys/ssl/eblocker.cert` | eBlocker-CA-Zertifikat (PEM) |
| `-ca-key` | `/opt/eblocker-icap/keys/ssl/eblocker.key` | eBlocker-CA-Key (PEM) |
| `-upstream-insecure` | `false` | TLS-Verifikation für direkten Upstream-Fallback deaktivieren |
| `-upstream-ca` | `""` | optionales PEM-CA-Bundle für Upstream-Fallback (sonst System-Roots) |
| `-max-icap-body` | `16777216` | maximale Request-/ICAP-Body-Größe in Bytes |
| `-read-timeout` | `30s` | Timeout für einen vollständigen ICAP-Austausch |
| `-upstream-header-timeout` | `30s` | Timeout auf Upstream-Response-Header/Tunnel-Handshake |
| `-cert-cache-size` | `1024` | LRU-Größe des Leaf-Zertifikat-Caches pro CA-Generation |
| `-resmod` | `true` | RESPMOD für bufferbare HTML-Antworten, Download-/Dokument-Kandidaten und CONNECT-Handshake-Antworten |
| `-tunnel-idle-timeout` | `2m` | Idle-Timeout für WebSocket-/WebTransport-Tunnel |
| `-max-tunnel-streams` | `64` | maximale gleichzeitig gebrückte WebTransport-Streams pro Tunnel |
| `-max-tunnel-datagram-size` | `1200` | maximale weitergeleitete WebTransport-Datagramm-Nutzlast in Bytes |

## Verhalten

- **SNI/TLS:** TLS 1.3; nur gültige ASCII-DNS-Namen als SNI. Leeres SNI,
  IP-Literale, ungültige Namen und Legacy-ECH (`0xff50`) werden im
  `GetConfigForClient`-Callback abgelehnt. Fehlgeschlagene Handshakes werden
  rate-limitiert nur als Kategorie geloggt (ohne SNI-Wert), damit keine Log-Flut
  entsteht; der Client kann auf TCP/TLS zurückfallen und wird dort von Squid
  gefiltert. Es gibt keinen TLS-Offload/Passthrough.
- **Modernes ECH (RFC 9849):** Go 1.27.5 unterstützt serverseitige ECH-Keys und
  `retry_configs`. Der Proxy erzeugt und cached (LRU, 1 h) einen X25519-ECH-Key pro
  outer SNI und meldet ihn als Retry-Konfiguration. Kennt der Client eine
  Origin-ECH-Konfiguration, deren Key der Proxy nicht besitzt, antwortet der Proxy
  mit einer regulären ECH-Rejection inklusive `retry_configs` statt mit einem harten
  Handshake-Fehler. Folgt der Client dem Retry, entschlüsselt der Proxy die innere
  ClientHello und terminiert ECH mit dem inneren SNI (Leaf für den inneren SNI).
  Clients, die keinen Retry durchführen, fallen auf TCP/Squid zurück oder werden
  abgelehnt; ein fail-open findet nicht statt. ECH-Keys werden nie geloggt.
- **0-RTT:** Der QUIC-Listener erlaubt 0-RTT (`Allow0RTT=true`), damit
  Session-Resumption mit 0-RTT-Handshake funktioniert. Alle HTTP-Requests, die vor
  Abschluss des TLS-Handshakes eintreffen (`!r.TLS.HandshakeComplete`), werden ohne
  ICAP- oder Upstream-Kontakt mit `425 Too Early` abgelehnt. Nach Abschluss des
  Handshakes bleibt dieselbe Verbindung für normale Requests nutzbar. 0-RTT-Daten
  lösen damit keine wiederholbaren Seiteneffekte aus.
- **Zertifikate:** ECDSA-P-256-Leaf-Key pro SNI, CN/SAN = SNI, ServerAuth,
  DigitalSignature/KeyEncipherment, CA:FALSE, Gültigkeit ≤30 Tage und ≤ CA-NotAfter,
  zufällige positive 127-Bit-Seriennummer. CA-Cert/Key werden auf Übereinstimmung,
  CA:TRUE, KeyUsage und Ablauf geprüft. Änderungen an mtime/size einer der beiden
  CA-Dateien lösen einen Reload aus; schlägt er fehl, werden keine alten Leaves
  mehr ausgeliefert (fail closed). Leaf-Zertifikat und -Key werden als ein
  unveränderliches `tls.Certificate` atomar im LRU-Cache abgelegt.
- **Host/SNI-Konsistenz:** `:authority`/`Host` muss nach Normalisierung exakt dem
  SNI entsprechen; nur Port 443 (oder kein Port) ist erlaubt. Abweichungen liefern
  `421 Misdirected Request`, ungültige Autoritäten `400 Bad Request`. Das gilt auch
  für Extended-CONNECT-Requests und für von ICAP modifizierte Requests: ein
  modifizierter Request darf Host, Port und SNI nicht wechseln (sonst `502`).
  `Upgrade`-Header bleiben mit `400` abgelehnt.
- **Request-Body-Limit:** Uploads über `-max-icap-body` werden vor ICAP/Upstream
  mit `413 Payload Too Large` abgelehnt. Requests werden bis zum Limit gepuffert,
  damit sie vollständig über ICAP REQMOD gehen können; es gibt keinen ungefilterten
  Upload-Fallback über TCP. Extended-CONNECT-Requests dürfen keinen Body tragen
  (`400`).
- **ICAP REQMOD:** `REQMOD icap://<icap>/request ICAP/1.0` mit `Allow: 204`,
  `X-Client-IP` (ohne Port, IPv4-gemappte IPv6 normalisiert), `Host`, `Encapsulated`
  und IE-Chunked-Body. Das eingekapselte HTTP-Request-Head enthält die absolute
  `https://`-URL, `Host`, `Content-Length` (bei Body) und alle End-to-End-Header;
  Pseudo-Header, Hop-by-Hop-Header und in `Connection` genannte Header werden
  entfernt. `Preview` wird nicht verwendet. Extended CONNECT wird als
  `CONNECT https://host/path?query HTTP/1.1` mit `Host` und den End-to-End-Headern
  eingekapselt, sodass URL-Filter, Block/Redirect und Header-Änderungen der
  ICAP-Politik greifen.
- **ICAP-Antworten:**
  - `204 No Modification` → direkter Upstream-Fallback bzw. Tunnelaufbau.
  - `200` mit `req-hdr`/`req-body` (oder `null-body`) → geänderter Request wird
    (nach erneuter Header-Bereinigung und Host/SNI-Prüfung) per HTTPS bzw. Tunnel
    an den Upstream geschickt. Bei Extended CONNECT muss die Methode `CONNECT`
    bleiben und der Body leer sein.
  - `200` mit `res-hdr`/`res-body` (oder `null-body`) → Status, Header und Body
    werden als HTTP/3-Antwort ausgeliefert (Hop-by-Hop-Header entfernt,
    `Content-Encoding`/`Content-Length`/mehrfache Header bleiben erhalten).
  - `100 Continue` wird als Zwischenantwort konsumiert und auf die finale Antwort
    gewartet; `Preview`/`206`/`use-original-body` werden nicht unterstützt. Jeder
    andere Status, Protokollfehler, Verbindungsfehler oder Timeout führt zu
    `502 Bad Gateway` (fail closed), ohne Upstream-Kontakt.
- **Upstream-Fallback (nach ICAP 204):** Go-`http.Transport` mit
  `ForceAttemptHTTP2=true`, `DisableCompression=true`, System-Roots bzw.
  `-upstream-ca`/`-upstream-insecure`, Redirects werden nicht verfolgt. Antworten
  werden gestreamt (inkl. großer Videos, Range, HEAD, Streaming ohne
  Content-Length). `Content-Encoding` wird nicht angetastet; Header und Status
  werden verlustfrei weitergereicht. Fehler vor den Response-Headern liefern
  `502 Bad Gateway`; Fehler mitten im Stream setzen den HTTP/3-Stream zurück.
- **Optionales RESPMOD:** Nach einem ICAP-204-Fallback werden HTML-Antworten
  (`text/html`, `text/xhtml`, `application/xhtml+xml`) und
  Download-/Dokument-Kandidaten (Status 200, Methode GET/POST) bis
  `-max-icap-body` gepuffert und via
  `RESPMOD icap://<icap>/response` mit `req-hdr`, `res-hdr`, `res-body` geprüft.
  Kandidaten sind Antworten mit fehlendem/leerem `Content-Type`,
  `text/plain`, den Download-/Archiv-/Dokument-/Dangerous-MIME-Typen
  (`application/octet-stream`, `binary/octet-stream`, PDF, ZIP/RAR/7z/TAR/
  gzip/bzip2/xz, OOXML/ODF/EPUB, Office, ausführbare Typen, u. a.;
  `application/x-download`, `application/force-download`, `application/download`),
  `Content-Disposition: attachment` oder gefährlicher/Archiv-/Dokument-Endung
  der URL (z. B. `.com`, `.exe`, `.zip`, `.docx`). Eine bekannte Länge über dem
  Limit wird sofort gestreamt; bei unbekannter Länge wird höchstens bis
  `-max-icap-body` gepuffert und die bereits gelesenen Bytes vor dem Reststream
  wieder eingespeist, sodass kein Präfix verloren geht. Große Medienströme
  (`video/*`, `image/*`, `application/javascript` usw.) werden nicht gepuffert.
  `204` liefert die gepufferte Originalantwort, `200 res-hdr` die gefilterte
  Antwort (z. B. eBlocker-Blockseite), Fehler `502` (fail closed, kein
  Original-Body). Mit `-resmod=false` entfällt dieser zusätzliche ICAP-Aufruf.
  Für Tunnel-Handshakes
  gilt eine ICAP-`200`-Antwort nur dann als unverändert, wenn Status, Body und
  alle End-to-End-Header (ohne das bei leerem Body normalisierte
  `Content-Length`) exakt der gesendeten Handshake-Antwort entsprechen; damit
  funktionieren auch ICAP-Server, die eine unveränderte leere Handshake-Antwort
  als `200` mit `Content-Length: 0` zurückschreiben. Jede Abweichung bleibt eine
  Policy-Ersatzantwort und verhindert den Tunnelstart (fail closed).
- **Extended CONNECT – WebSocket (RFC 9220/8441):** `CONNECT` mit
  `:protocol websocket` wird nach Host/SNI-Prüfung durch ICAP REQMOD geschickt.
  Bei `204` oder erlaubtem modifiziertem Request baut der Proxy upstream eine
  TLS-Verbindung (HTTP/1.1) auf und sendet einen WebSocket-Upgrade-Request mit
  eigenem `Sec-WebSocket-Key`, `Sec-WebSocket-Version: 13` und den gefilterten
  End-to-End-Headern (inkl. `Origin`, `Sec-WebSocket-Protocol`,
  `Sec-WebSocket-Extensions`, Cookies). Die upstream `101 Switching Protocols`-
  Antwort wird validiert (`Upgrade`, `Connection`, `Sec-WebSocket-Accept`) und
  gemäß RFC 8441 als HTTP/3-`200` mit `Sec-WebSocket-Protocol`/weiteren
  End-to-End-Headern ohne `Upgrade`/`Connection`/`Sec-WebSocket-Accept`
  weitergereicht. Die Handshake-Antwort läuft durch ICAP RESPMOD (Status 200,
  Header, leerer Body); eine Policy-Antwort ersetzt den Tunnelstart, ein
  RESPMOD-Fehler liefert `502`. Danach werden HTTP/3-DATA-Frames und die
  TLS-Upstream-Verbindung bidirektional gestreamt (32 KiB-Puffer,
  `-tunnel-idle-timeout`). Die WebSocket-Nutzlast nach dem Handshake ist wie bei
  Squid Ende-zu-Ende zwischen Client und Upstream und wird nicht inhaltlich
  gefiltert; die Politik entscheidet über die URL/den Handshake. Upstream wird
  ausschließlich HTTP/1.1-Upgrade unterstützt (kein HTTP/2-Extended-CONNECT-
  Upstream-Fallback). Nicht-101-Antworten des Upstreams werden durch RESPMOD
  geführt und als HTTP/3-Antwort ausgeliefert; ein ungültiger 101-Handshake
  liefert `502`.
- **Extended CONNECT – WebTransport (RFC 9221/9297):** Akzeptiert werden
  `:protocol webtransport-h3` (aktueller Draft/Standard) und das Legacy-Token
  `:protocol webtransport`. Nach ICAP REQMOD baut der Proxy eine eigene
  Upstream-QUIC/HTTP/3-Verbindung mit Datagrams und Stream-Reset-Partial-Delivery
  auf und öffnet dort eine WebTransport-Session. `WT-Available-Protocols` wird
  durchgereicht und `WT-Protocol` der Upstream-Antwort an den Client übernommen.
  Die Upstream-Handshake-Antwort (2xx → HTTP/3 `200`) läuft durch ICAP RESPMOD;
  Policy-Antworten ersetzen den Sessionstart, Fehler liefern `502` und schließen
  die Upstream-Session. Nicht-2xx-Upstream-Antworten werden durch RESPMOD geführt
  und mit Status/Headern (ohne Body) an den Client gegeben. Danach werden
  client- und upstream-initiierte bidirektionale sowie unidirektionale Streams und
  Datagrams in beide Richtungen gebrückt. Schutz: `-max-tunnel-streams` pro Tunnel
  (überschüssige Streams werden zurückgesetzt), `-max-tunnel-datagram-size`
  (zu große Datagramme werden verworfen), `-tunnel-idle-timeout` (schließt beide
  Sessions), WebTransport-Flow-Control-/Stream-Limits sowie QUIC-Stream-Limits.
  Die WebTransport-Streams/Datagrams sind nach dem erlaubten Session-Setup
  protokollbedingt undurchsichtig und werden nicht inhaltlich gefiltert; die
  ICAP-Politik wirkt auf den Session-Request (URL/Host/Header) und die
  Handshake-Antwort. Es werden keine Inhalte ungefiltert an ICAP vorbei
  durchgelassen: ohne `204`/erlaubten Request und ohne bestandene
  Handshake-Prüfung wird keine Session gebrückt.
- **Generisches CONNECT / MASQUE:** Normales `CONNECT` (RFC 9114 §4.4) sowie
  unbekannte Extended-CONNECT-Protokolle (z. B. `connect-udp`, `connect-ip`)
  werden vor ICAP/Upstream mit `405 Method Not Allowed` abgelehnt. Ein generischer
  TCP-/MASQUE-Tunnel würde beliebige, nicht inhaltsprüfbare Nutzlast transportieren
  und wird deshalb bewusst nicht angeboten.
- **Logging:** Nur Methode, Hostname und Fehlerkategorie werden geloggt; keine
  URLs, Query-Parameter, Header, Cookies, Tokens oder Bodies. Handshake-
  Ablehnungen (fehlendes/ungültiges SNI, Legacy-ECH, Zertifikatsfehler) und
  Limit-Treffer werden pro Kategorie rate-limitiert (30 s) ohne Client-Daten
  geloggt. ICAP-/Upstream-/Tunnel-Fehler werden ohne Fehlertexte mit möglichen
  Request-Daten protokolliert.
