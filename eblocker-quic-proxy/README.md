# eblocker-quic-proxy

Transparenter QUIC/HTTP/3-MITM-Proxy für eBlocker. Der Daemon terminiert HTTP/3 auf
UDP `:3140`, erzeugt Leaf-Zertifikate pro SNI aus der eBlocker-CA und schickt jeden
Request zur Filterung durch den lokalen eBlocker-ICAP-Server. Nur wenn ICAP mit
`204 No Modification` antwortet (typischerweise Streaming-/Großantworten oder
deaktivierter Upstream-Forwarder), holt der Proxy die Antwort selbst per HTTPS
(HTTP/2 oder HTTP/1.1) und streamt sie an den Client.

## Build & Test

```bash
make test
make all
```

`make all` baut statische Linux-Binaries (CGO deaktiviert, `-trimpath -ldflags="-s -w"`):

- `build/eblocker-quic-proxy-amd64`
- `build/eblocker-quic-proxy-arm64`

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
| `-upstream-header-timeout` | `30s` | Timeout auf Upstream-Response-Header |
| `-cert-cache-size` | `1024` | LRU-Größe des Leaf-Zertifikat-Caches pro CA-Generation |
| `-resmod` | `true` | RESPMOD für bufferbare HTML-Antworten nach ICAP-204-Fallback |

## Verhalten

- **SNI/TLS:** TLS 1.3; nur gültige ASCII-DNS-Namen als SNI. Leeres SNI,
  IP-Literale, ungültige Namen und ClientHellos mit ECH-Extension (`0xfe0d`,
  legacy `0xff50`) werden im `GetConfigForClient`-Callback abgelehnt. Der
  Handshake schlägt fehl; der Client kann auf TCP/TLS zurückfallen und wird dort
  von Squid gefiltert. Es gibt keinen TLS-Offload/Passthrough.
- **Zertifikate:** ECDSA-P-256-Leaf-Key pro SNI, CN/SAN = SNI, ServerAuth,
  DigitalSignature/KeyEncipherment, CA:FALSE, Gültigkeit ≤30 Tage und ≤ CA-NotAfter,
  zufällige positive 127-Bit-Seriennummer. CA-Cert/Key werden auf Übereinstimmung,
  CA:TRUE, KeyUsage und Ablauf geprüft. Änderungen an mtime/size einer der beiden
  CA-Dateien lösen einen Reload aus; schlägt er fehl, werden keine alten Leaves
  mehr ausgeliefert (fail closed). Leaf-Zertifikat und -Key werden als ein
  unveränderliches `tls.Certificate` atomar im LRU-Cache abgelegt.
- **Host/SNI-Konsistenz:** `:authority`/`Host` muss nach Normalisierung exakt dem
  SNI entsprechen; nur Port 443 (oder kein Port) ist erlaubt. Abweichungen liefern
  `421 Misdirected Request`, ungültige Autoritäten `400 Bad Request`. `CONNECT`
  (inkl. Extended CONNECT/WebSocket/WebTransport) wird mit `405` abgelehnt,
  `Upgrade`-Header mit `400`. Diese Requests erreichen weder ICAP noch Upstream.
- **Request-Body-Limit:** Uploads über `-max-icap-body` werden vor ICAP/Upstream
  mit `413 Payload Too Large` abgelehnt. Requests werden bis zum Limit gepuffert,
  damit sie vollständig über ICAP REQMOD gehen können; es gibt keinen ungefilterten
  Upload-Fallback über TCP.
- **ICAP REQMOD:** `REQMOD icap://<icap>/request ICAP/1.0` mit `Allow: 204`,
  `X-Client-IP` (ohne Port, IPv4-gemappte IPv6 normalisiert), `Host`, `Encapsulated`
  und IE-Chunked-Body. Das eingekapselte HTTP-Request-Head enthält die absolute
  `https://`-URL, `Host`, `Content-Length` (bei Body) und alle End-to-End-Header;
  Pseudo-Header, Hop-by-Hop-Header und in `Connection` genannte Header werden
  entfernt. `Preview` wird nicht verwendet.
- **ICAP-Antworten:**
  - `204 No Modification` → direkter Upstream-Fallback.
  - `200` mit `req-hdr`/`req-body` (oder `null-body`) → geänderter Request wird
    (nach erneuter Header-Bereinigung) per HTTPS an den Upstream geschickt.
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
  (`text/html`, `text/xhtml`, Status 200, Methode GET/POST, deklarierte Länge
  ≤ Limit) bis `-max-icap-body` gepuffert und via
  `RESPMOD icap://<icap>/response` mit `req-hdr`, `res-hdr`, `res-body` geprüft.
  `204` liefert die gepufferte Originalantwort, `200 res-hdr` die gefilterte
  Antwort, Fehler `502`. Ist die Antwort größer/unklar größer als das Limit oder
  kein HTML, wird sie direkt gestreamt (kein Buffern großer Videos). Mit
  `-resmod=false` entfällt dieser zusätzliche ICAP-Aufruf.
- **Logging:** Nur Methode, Hostname und Fehlerkategorie bzw. ICAP-Protokollfehler
  ohne Header-/Body-/Query-Inhalte werden geloggt. Keine Cookies, Tokens, Bodies
  oder vollständigen URLs (Query-Parameter) in Logs.
