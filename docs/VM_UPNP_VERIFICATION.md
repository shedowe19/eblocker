# Router UPnP and Real LAN Client Verification (KVM Lab)

Date: 2026-12-18. Status: lab bring-up, router UPnP IGD discovery and port
mapping, watchdog repair, error handling and real LAN-client traffic were
verified on a disposable clone of the frozen verification VM. The core UPnP
paths pass; one product defect was found in the handling of a rejected
`DeletePortMapping` request (section 4.4), and one incidental ARP startup race
was observed (section 4.5). No product code or existing test was changed by
this verification track.

> **Update (final integration):** the rejected-`DeletePortMapping` bug
> (`==` identity check and INFO-level failure log) and the concurrent
> `UserService` listener race were fixed in
> [VM_UPNP_FIXES.md](VM_UPNP_FIXES.md) and verified in the UPnP lab with the
> rebuilt backend package; the final integrated package
> `4.1.2.20261218170058` contains the same fixes (see
> [VM_VERIFICATION.md](VM_VERIFICATION.md) §6). Original observations are
> preserved below.

Scope: complement [VM_VERIFICATION.md](VM_VERIFICATION.md), whose QEMU user
networking (slirp) has no UPnP IGD peer. This lab connects the eBlocker VM by
TAP/bridge to an emulated UPnP IGD in a router network namespace, adds a real
LAN client network namespace, and exercises the unmodified eBlocker packages
from the frozen baseline (`4.1.2.20261218082506`, real Squid/CoreDNS/network
tools). The persistent main VM and the `eblocker-test-device` Docker container
were not touched.

## 1. Code research: IGD expectations and triggers

### 1.1 UPnP stack and IGD model

* eBlocker uses jUPnP `4.0.0` (`org.jupnp`, `org.jupnp.support`,
  `org.jupnp.transport.jetty12`; ADR-0011). `EblockerModule.provideUpnpService`
  starts `UpnpServiceImpl` explicitly and installs a custom
  `NetworkAddressFactory` (`NetworkAddressFactoryCustomization`) that accepts
  only `network.interface.name` (`eth0`) and RFC 1918 IPv4 addresses.
* `UpnpManagementService` calls `ControlPoint.search()` in its constructor.
  Observed on the wire: M-SEARCH to `239.255.255.250:1900` with
  `MAN: "ssdp:discover"`, `ST: ssdp:all`, `MX: 3` (multiple repeats from
  jUPnP's search/initial discovery).
* Device model expected by `UpnpManagementService`:
  * root device `urn:schemas-upnp-org:device:InternetGatewayDevice:1`;
  * embedded `urn:schemas-upnp-org:device:WANConnectionDevice:1` (looked up
    via `gatewayDevice.findDevices(CONNECTION_DEVICE_TYPE)`);
  * service `urn:schemas-upnp-org:service:WANIPConnection:1`, fallback
    `urn:schemas-upnp-org:service:WANPPPConnection:1`.
  * jUPnP retrieves the root device descriptor and every service description
    (SCPD) over HTTP; the emulator serves `rootDesc.xml`,
    `WANIPConnection.xml` and `WANCommonInterfaceConfig.xml`.
* `WANCommonInterfaceConfig:1` is present in the emulated IGD (and its SOAP
  dispatcher is implemented) for a realistic IGD, but eBlocker's current code
  does not call it. The emulator also implements `GetExternalIPAddress`, yet
  eBlocker has no code path that invokes it; neither action appeared in the
  IGD call log. `WANPPPConnection` fallback was not exercised on-device
  (covered by unit tests with mocks; the emulator exposes `WANIPConnection`).

### 1.2 Actions and SOAP arguments observed

The IGD emulator logged only these SOAP actions from eBlocker:

| Action | Arguments observed |
| --- | --- |
| `AddPortMapping` | `NewRemoteHost=""`, `NewExternalPort=1194`, `NewProtocol=UDP`, `NewInternalPort=1194`, `NewInternalClient=192.168.77.10`, `NewEnabled=1`, `NewPortMappingDescription="eBlocker Mobile"`, `NewLeaseDuration=60` or `0` |
| `DeletePortMapping` | `NewRemoteHost=""`, `NewExternalPort=1194`, `NewProtocol=UDP` |
| `GetGenericPortMappingEntry` | `NewPortMappingIndex=0,1,...` until the IGD returns an error (emulator uses UPnP error 713 `SpecifiedArrayIndexInvalid`); returns all port-mapping fields |

### 1.3 Triggers and configuration

| Trigger | Condition | UPnP behavior |
| --- | --- | --- |
| icapserver start | `UpnpManagementService` construction | M-SEARCH (`ssdp:all`, `MX:3`) |
| OpenVPN server start via `POST /api/adminconsole/openvpn/status` (`isRunning=true`), or service init when OpenVPN server state is enabled | `PortForwardingMode.AUTO` (default) | `AddPortMapping` external = mapped port (default `1194`), internal `1194`, UDP, lease `0`, description `eBlocker Mobile`; OpenVPN server binds UDP 1194/tun33 |
| OpenVPN server stop via `POST /api/adminconsole/openvpn/status` (`isRunning=false`), reset (`DELETE /openvpn/status`) or backup restore with server disabled | `openedPorts` non-empty | `DeletePortMapping` for each opened mapping |
| `PUT /api/adminconsole/upnpn/{port}` (used by `MobileWizardPage.vue` step "Automatic Port Mapping") | `PortForwardingMode.AUTO` | `AddPortMapping` external = `{port}`, internal `1194`, UDP, lease `60` (`openvpn.server.portforwarding.duration.initial`), description `eBlocker Mobile`; overwrites `openedPorts` |
| `POST /api/adminconsole/openvpn/test` (eBlocker Mobile connection check) | `PortForwardingMode.AUTO` | Code: `MobileConnectionCheckService.openPort()` adds external = mapped port, internal `1194`, lease `60`; not exercised on-device because it requires the cloud registration/callback service |
| Watchdog (`UpnpWatchdogScheduler`, `executor.upnpWatchdog.startupDelay=120`, `fixedRate=3600` seconds) | `activePortForwardings` non-empty | `GetGenericPortMappingEntry` loop, then `AddPortMapping` for expected mappings missing on the router |
| eBlocker IPv4 address change (`NetworkInterfaceWrapper.addIpAddressChangeListener`) | active forwardings for old IP | Code: remove old mappings, add with new IP; not exercised on-device (would require changing the VM DHCP lease) |
| Add failure conflict analysis (`VpnServerService.enablePortForwarding`/`setAndMapExternalPortTemporarily`) | `AddPortMapping` failed | Calls `findExistingForwardingsBlockingRequest()` -> `GetGenericPortMappingEntry` loop; if an existing mapping blocks port/internal port, returns `ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.CONFLICTING_FORWARDINGS` |

Configuration defaults in `configuration.properties`: `openvpn.server.port=1194`,
`openvpn.server.portforwarding.duration.initial=60`,
`openvpn.server.portforwarding.duration.use=0`,
`openvpn.server.portforwarding.duration.connectiontest=60`,
`openvpn.server.portforwarding.description=eBlocker Mobile`,
discovery `max.steps=3`, `waiting.time=1000` ms.

### 1.4 Admin API, UI, LED/console and logs

* **API:** `GET/POST/DELETE /api/adminconsole/openvpn/status` returns
  `VpnServerStatus` (`isRunning`, `isFirstStart`, `host`, `mappedPort`,
  `externalAddressType`, `portForwardingMode`); `PUT
  /api/adminconsole/upnpn/{port}` maps a port temporarily. There is no
  dedicated router/IGD UPnP status endpoint.
* **UI:** `MobileStatusPage.vue` displays `mappedPort` and the translated
  `portForwardingMode` (`Automatic (UPnP)` for `AUTO`); `MobileWizardPage.vue`
  calls `PUT /api/adminconsole/upnpn/{port}` and reports success/failure. The
  `/settings/#!/mobile` page was captured from the lab VM (evidence
  `ui-mobile-status.png`/`.txt`): fixed external address `lab.eblocker.test`,
  eBlocker Mobile port `1194`, mapped external router port `1194`, port
  forwarding `Automatic (UPnP)`, no page/console errors.
* **LED/console:** the LED helper (`led_controller`) only maps boot status
  `UP`/`SELF_CHECK_OK`/`SELF_CHECK_NOT_OK`; there is no UPnP or router IGD
  indication. The serial console only shows the access URL (`Settings:
  http://:3000/`).
* **Logs:** `icapserver-log4j2.xml` has root level `warn` and
  `org.jupnp` level `error`. Successful add/delete (`log.info`) is therefore
  not written to `eblocker-system.log` by default; add failures are visible
  (`UpnpPortForwardingAdd`, ERROR), delete failures are logged at INFO in
  `UpnpPortForwardingDelete` (not visible at default level).
* No other feature requests port mappings: only `VpnServerService`
  (OpenVPN/eBlocker Mobile, including the wizard API) and
  `MobileConnectionCheckService` call `UpnpManagementService.addPortForwarding`.

## 2. Lab topology and provisioning

All resources carry the `ebupnp-` prefix and are created/removed by
[tools/vm/upnp-lab.sh](../tools/vm/upnp-lab.sh). The frozen baseline
`/var/lib/eblocker-vm/disks/baseline-eblocker-vm.qcow2` is used as a read-only
backing file for a disposable overlay in `labs/upnp/disk.qcow2`.

| Component | Address / interface | Notes |
| --- | --- | --- |
| Host uplink | `ens18` `10.0.17.83/24`, default via `10.0.17.254` | untouched; host NAT rules live in dedicated `EBUPNP-LAB` iptables chains |
| Host-router uplink | `ebupnp-uph` `10.99.77.1/30` <-> `ebupnp-up0` `10.99.77.2/30` in `ebupnp-router` | router default route via host, MASQUERADE in router and host namespaces |
| Lab bridge | `ebupnp-br0`, host management IP `192.168.77.254/24` | multicast snooping disabled for SSDP |
| Router namespace | `ebupnp-router`: LAN `ebupnp-r0` `192.168.77.1/24` | dnsmasq DHCP/DNS + emulated IGD (HTTP `192.168.77.1:5000`, SSDP `239.255.255.250:1900`) |
| eBlocker VM | TAP `ebupnp-tap0` -> guest `eth0` `192.168.77.10/24`, MAC `52:54:00:eb:20:03` | DHCP lease from router dnsmasq (hostname `eblocker-lab`), gateway `192.168.77.1`; SSH/HTTP/HTTPS reached directly at `192.168.77.10:22/3000/3443` |
| LAN client | `ebupnp-client`: `ebupnp-c0` `192.168.77.50/24`, MAC `52:54:00:eb:20:04` | static IP/gateway; per-netns `/etc/netns/ebupnp-client/resolv.conf` -> `192.168.77.1` |

```
host ens18 10.0.17.83
  └─ ebupnp-uph 10.99.77.1/30 --(veth)-- ebupnp-up0 10.99.77.2/30 [ebupnp-router]
                                                   ├─ ebupnp-r0 192.168.77.1/24 (dnsmasq, IGD)
                                                   └─ NAT -> host MASQUERADE -> ens18
ebupnp-br0 192.168.77.254/24 (host management)
  ├─ ebupnp-tap0 -> VM eth0 192.168.77.10 (DHCP), MAC 52:54:00:eb:20:03
  ├─ ebupnp-br-r0
  └─ ebupnp-br-c0 -> ebupnp-client ebupnp-c0 192.168.77.50/24, MAC 52:54:00:eb:20:04
```

Notes:

* The management ports `22322/23300/23743` from the task are not used: with
  TAP/bridge the guest is directly reachable at `192.168.77.10` over ports
  22/3000/3443, so no host `hostfwd` is possible/needed. The stock
  `eblocker-vm.sh` only launches QEMU with `-netdev user`; `upnp-lab.sh`
  therefore launches its own QEMU instance with `-netdev tap` (same overlays,
  seed ISO, serial/monitor sockets, MAC) and manages its own PID file.
* This host has `net.bridge.bridge-nf-call-iptables=1` and a `DROP` policy on
  the host `FORWARD` chain. During bring-up, bridged lab packets were dropped
  by that policy (no DHCP, no router<->client traffic). The lab helper puts
  `-A EBUPNP-LAB -i ebupnp-br0 -o ebupnp-br0 -j ACCEPT` at the top of its
  dedicated chain; no existing Docker/bridge rules are changed.
* Guest `/etc/network/interfaces` remains `eth0 inet dhcp`; eBlocker writes
  `/etc/resolv.conf` (`nameserver 127.0.0.1`) after startup, as in the baseline.
  CoreDNS resolves upstream via the DHCP-provided nameservers.
* IGD emulator (`igd.py`, embedded in `upnp-lab.sh` and written to
  `LABDIR/bin/igd.py`): Python stdlib only; implements SSDP (`ssdp:all`,
  `upnp:rootdevice`, device-type and UUID responses, NOTIFY alive), device
  description, SCPD for `WANIPConnection:1` and `WANCommonInterfaceConfig:1`,
  SOAP dispatch, JSONL call logging (`igd-calls.jsonl`/`igd.log`) and a small
  `/_lab` control API:
  * `GET /_lab/state` - mode, mappings, counters;
  * `POST /_lab/mode?mode=normal|reject-add|reject-delete|conflict-add|ssdp-off[&code=...]`;
  * `POST /_lab/preset?...` - preload a conflicting mapping;
  * `POST /_lab/delete?port=...&protocol=...` - delete directly;
  * `POST /_lab/clear` - reset mode and mappings.
  The helper exposes the control API through `tools/vm/upnp-lab.sh igd <path> [json]`.

## 3. Lab helper (tools/vm/upnp-lab.sh)

`tools/vm/upnp-lab.sh` has the EUPL header, is executable and supports:

```sh
tools/vm/upnp-lab.sh up       # overlay if needed, network, dnsmasq, IGD, QEMU, wait SSH
tools/vm/upnp-lab.sh status   # VM/network/daemon state (exit 3 when VM stopped)
tools/vm/upnp-lab.sh ssh ...  # command in the lab VM as eblocker@192.168.77.10
tools/vm/upnp-lab.sh igd ...  # GET/POST IGD control endpoint inside ebupnp-router
tools/vm/upnp-lab.sh stop     # stop VM + tear down daemons/network (keeps overlay/logs)
tools/vm/upnp-lab.sh cleanup  # stop everything and delete LABDIR (evidence untouched)
```

`cleanup` removes the VM process, IGD/dnsmasq processes, both namespaces,
bridge/TAP/veth links, `/etc/netns/ebupnp-client`, the dedicated iptables
chains and `LABDIR` (overlay, runtime files, logs copied to evidence before
cleanup). The main VM, Docker bridges/containers and unrelated iptables rules
are never modified. `up` uses 2 vCPUs, 3072 MiB RAM and fresh copy-on-write
overlay from the read-only baseline. It waits for SSH readiness; allow roughly
15-30 s after that for `icapserver`/firewall warm-up and the initial UPnP
search to complete before querying the API or IGD state.

## 4. Verification results

Raw evidence is under `/var/lib/eblocker-vm/evidence/upnp/` (manifest in
section 6). The main transcript is `verification-transcript.log`; the watchdog
run is `watchdog-test.log`; the complete IGD call/SSDP log is
`igd-calls.jsonl` (226 events; 11 successful AddPortMapping, 8 successful
DeletePortMapping, 3 successful GetGenericPortMappingEntry calls, plus fault
tests below).

### 4.1 Lab bring-up, DHCP and IGD discovery - passed

* VM booted from TAP; DHCP: dnsmasq logged DHCPDISCOVER/OFFER/REQUEST/
  ACK for `52:54:00:eb:20:03`; guest got `192.168.77.10/24`, default route
  `192.168.77.1`, `resolv.conf` `127.0.0.1`; `icapserver`, `squid`,
  `eblocker-coredns`, `arpread`, `arpwrite` active; failed units list empty
  (after the known brief Squid start during warm-up). Guest `curl
  http://example.com/` returned 200 via router NAT/host masquerade.
* IGD discovery: IGD log shows M-SEARCH (`ST ssdp:all`, `MAN
  "ssdp:discover"`, `MX 3`) from `192.168.77.10:<ephemeral>`, SSDP 200
  responses for `upnp:rootdevice`, `InternetGatewayDevice:1` and UUID, followed
  by `GET /rootDesc.xml`, `GET /WANCommonInterfaceConfig.xml`,
  `GET /WANIPConnection.xml` from `192.168.77.10`. This repeated on each
  icapserver restart (3 normal starts in evidence; plus 6 ignored M-SEARCHes
  in the `ssdp-off` test).
* Status: `/api/adminconsole/network` reported `automatic=true`, IP
  `192.168.77.10`, gateway `192.168.77.1`; `/api/adminconsole/openvpn/status`
  reported `mappedPort: 1194`, `portForwardingMode: "AUTO"`; `/settings/#!/mobile`
  showed `Automatic (UPnP)` and `1194` (screenshot/evidence).

### 4.2 Port mapping add/delete and OpenVPN lifecycle - passed

* `PUT /api/adminconsole/upnpn/1194` (MobileWizardPage API) -> HTTP 200;
  IGD received `AddPortMapping` with external/internal `1194`, protocol `UDP`,
  internal client `192.168.77.10`, enabled `1`, description `eBlocker Mobile`,
  lease `60`; `GET /_lab/state` showed the mapping. `POST
  /api/adminconsole/openvpn/status` with `isRunning=false` triggered
  `DeletePortMapping` (external `1194`, UDP, empty remote host); mapping list
  became empty.
* Full OpenVPN server lifecycle with `externalAddressType=FIXED_IP`,
  `host=lab.eblocker.test`, `portForwardingMode=AUTO`: `POST
  /api/adminconsole/openvpn/status` (`isRunning=true`) returned 200;
  `openvpn@eblocker.service` became active, `tun33` created, OpenVPN bound
  UDP 1194; IGD logged `AddPortMapping` lease `0`; a subsequent
  `isRunning=false` stopped OpenVPN and logged `DeletePortMapping`; mapping
  list empty.
* Note: API method for status updates is `POST` (the UI uses `POST`); `PUT`
  returns 405 (observed during exploration, logged in `eblocker-system.log`),
  matching `EblockerHttpsServer`.

### 4.3 Watchdog repair - passed

`watchdog-test.log` and `igd-calls.jsonl`:

1. OpenVPN started via API -> `AddPortMapping` lease 0 at `14:01:33.030Z`.
2. icapserver restarted; startup init added the mapping again at
   `14:01:39.802Z`.
3. Mapping deleted directly on the IGD at `14:01:42Z` (simulating a lost
   forwarding).
4. At `14:03:39.053Z` (120 s after icapserver startup, matching
   `executor.upnpWatchdog.startupDelay=120`) the watchdog called
   `GetGenericPortMappingEntry(0)` -> error 713, and at `14:03:39.063Z`
   re-added the mapping with `AddPortMapping` lease 0.
5. OpenVPN stop via API at `14:03:43Z` logged `DeletePortMapping`; IGD mapping
   list empty; `openvpn@eblocker` inactive.

### 4.4 Error handling

| Case | Observed eBlocker behavior | Result |
| --- | --- | --- |
| IGD rejects `AddPortMapping` (UPnP 501 ActionFailed) | API `PUT /upnpn/1194` returned HTTP 500 `"Error: Action Failed (HTTP response was: 500 Internal Server Error)"`; eBlocker followed with `GetGenericPortMappingEntry(0)` -> 713; `eblocker-system.log` ERROR `Port mapping failed: ...`; no mapping created | passed (graceful error) |
| Existing conflicting mapping from `192.168.77.99` (UPnP 718 ConflictInMappingEntry) | Add -> 718; conflict analysis called `GetGenericPortMappingEntry(0)` (returned existing mapping) and index 1 (713); API returned HTTP 500 `"ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.CONFLICTING_FORWARDINGS"` | passed (conflict recognized) |
| IGD process down (connection refused) | API returned HTTP 500 `"Error: Current state of service prevents invoking that action. Connection error or no response received."`; eBlocker ERROR log; after restarting the emulator (without icapserver restart) the next `PUT /upnpn/1194` succeeded (registry retains the described device until a new search/restart) | passed (observed) |
| No UPnP IGD (emulator `ssdp-off` + icapserver restart) | 6 M-SEARCHes from `192.168.77.10` logged as ignored; no descriptor GET; `PUT /upnpn/1194` took 6.04 s and returned HTTP 500 `"No device found"`; eBlocker ERROR `No gateway devices found on which to establish a port forwarding`; no `AddPortMapping`; after restoring `normal` mode and restarting icapserver discovery and mapping worked again | passed |
| **IGD rejects `DeletePortMapping` (UPnP 501) while mapping remains** | Add temporary mapping (lease 60) OK; switch emulator to `reject-delete`; `POST /api/adminconsole/openvpn/status` (`isRunning=false`) returned **HTTP 200** and `isRunning=false`, IGD logged `DeletePortMapping` error 501 followed by `GetGenericPortMappingEntry(0)` returning the still-existing mapping and index 1 -> 713; **mapping still present in `/_lab/state`**; eBlocker dropped it from its in-memory forwarding list and logged nothing at default log level | **failed (product bug)** |

**Bug: rejected DeletePortMapping is silently treated as success** (repro in
section 5; evidence `verification-transcript.log`, `igd-calls.jsonl`,
`eblocker-system-log-upnp.txt`).

* Observed: after `AddPortMapping` succeeded, an IGD 501 on
  `DeletePortMapping` produced `result: error` and the mapping remained in the
  emulated router, but eBlocker returned HTTP 200 (no `UpnpPortForwardingException`)
  and did not retry or report failure.
* Suspected cause: in
  `eblocker-icapserver/src/main/java/org/eblocker/server/upnp/UpnpManagementService.java`
  (`removePortForwarding`), failed deletions are re-evaluated with
  `existingForwardings.stream().filter(e -> e == result.getCorrespondingPortForwarding())`.
  `getPortForwardings()` creates new `UpnpPortForwarding` objects, so reference
  equality (`==`) is always false; `setSuccess(true)` is applied even when an
  equal mapping is still listed, and `removeForwardingForService` drops it
  from `activePortForwardings` (so the watchdog will not retry it either).
  `UpnpPortForwardingDelete.failure` logs at `INFO`, below the configured root
  `WARN` level. No product code was fixed.

### 4.5 Incidental finding: ARP startup race (outside UPnP)

During the first real-ARP boot, `eblocker-system.log` recorded once at
`2026-12-18T14:57:43,879`:

```
[ERROR] org.eblocker.server.common.pubsub.JedisSubscriberWrapper - Caught unchecked exception in channel arp:in:
java.util.ConcurrentModificationException
  at java.util.ArrayList.forEach(...)
  at org.eblocker.server.http.service.UserService.notifyListeners(UserService.java:451)
  ...
  at org.eblocker.server.common.network.DeviceIpUpdater.refresh(DeviceIpUpdater.java:75)
  at org.eblocker.server.common.network.ArpListener.reactToRespondingDevice(ArpListener.java:120)
```

This occurred when a new device arrived over the real ARP channel during
startup (`restoreDefaultSystemUserAsUsers` -> `notifyListeners`). The
subscriber caught the exception; all subsequent tests and device detection
worked. Observed once in this run; suspected race on `UserService.listeners`
(`ArrayList` iterated with `forEach` without synchronization while listeners
are added/removed). Full trace in
`evidence/upnp/eblocker-arp-startup-exception.txt`. Not fixed.

### 4.6 Real LAN client detection, DNS, HTTP and filtering - passed

Client namespace `ebupnp-client` (`192.168.77.50`, MAC
`52:54:00:eb:20:04`) attached to the same bridge:

* **ARP spoofing / device detection:** client neighbor table showed
  `192.168.77.1 dev ebupnp-c0 lladdr 52:54:00:eb:20:03 REACHABLE` (the router
  MAC replaced by eBlocker's MAC); `arpread` and `arpwrite` active. eBlocker
  auto-detected `device:525400eb2004` (`192.168.77.50`,
  `52:54:00:eb:20:04`, `enabled=true`, `filterMode=AUTOMATIC`) and the router
  `device:aeab123de298` (`192.168.77.1`, `isGateway=true`). Host bridge IP
  `192.168.77.254` was also detected as a device, and eBlocker ARP-spoofed it
  too; direct management to `192.168.77.10` continued to work.
* **DNS:** client query to `192.168.77.1` was intercepted by eBlocker: NAT
  counter `-i eth0 udp dpt:53 -> 192.168.77.10:5300` incremented; dnsmasq log
  contains 0 `example.com` lines. `dig @192.168.77.1 example.com` returned
  real A records `172.66.147.243`/`104.20.23.154`; `example.org` returned real
  A records `172.66.157.237`/`104.20.26.136`.
* **Allowed HTTP via eBlocker/Squid:** `curl http://example.com/` returned
  HTTP 200 (577 bytes) and `http://example.org/` returned HTTP 200 (577
  bytes); eBlocker NAT PREROUTING counter for `-i eth0 tcp dport 80 ->
  192.168.77.10:3128` incremented 3 times (Squid intercept).
* **Blocking test without production lists:** created a temporary custom
  domain blocker through the admin API (`POST /api/blockers/`,
  `type=DOMAIN`, `category=ADS`, `format=DOMAINS`, `content="example.com\n"`,
  `filterType=blacklist`); it became `READY` and created a filterlist entry.
  Then DNS `example.com` returned eBlocker's blocked address
  `169.254.93.109`; HTTP `http://example.com/` returned HTTP 200, 576 bytes,
  `Content-Type: image/svg+xml`, body redirecting to
  `http://controlbar.eblocker.org:3000/dashboard/#!/blocked/EBLKR_BLOCKED_ADS_TRACKERS?target=http%3A%2F%2Fexample.com%2F&category=ADS&domain=.example.com`;
  NAT counter for `169.254.93.109:80 -> 169.254.93.109:3003` incremented once;
  `example.org` remained HTTP 200. Deleted the temporary blocker via
  `DELETE /api/blockers/<id>` (HTTP 200); custom blocker list empty;
  `example.com` resolved to real A records and HTTP returned 200 (577 bytes)
  again. Details/body in `client-blocked-example.headers/.body` and
  `verification-transcript.log`.
* No production list download was performed; baseline list placeholders
  remain unchanged. (`eblocker-lists` easylist/malware gaps remain as
  documented in [VM_VERIFICATION.md](VM_VERIFICATION.md).)

## 5. Reproduction

Prerequisites on the host: root with `CAP_NET_ADMIN`, `/dev/kvm`, QEMU/KVM
(`qemu-system-x86`, `qemu-utils`), `dnsmasq`, `curl`, `jq`, `python3`,
`iproute2`, `iptables`, `openssh-client`. The frozen baseline, seed ISO and
SSH key remain under `/var/lib/eblocker-vm/`.

```sh
# Fresh clone, network, dnsmasq + IGD emulator + VM (creates overlay if absent)
tools/vm/upnp-lab.sh up
tools/vm/upnp-lab.sh status

# API token (admin password disabled in baseline; never print/store it)
TOKEN=$(curl -sS http://192.168.77.10:3000/api/adminconsole/authentication/token/ADMINCONSOLE | jq -r .token)
AUTH="Authorization: Bearer $TOKEN"

curl -sS -H "$AUTH" http://192.168.77.10:3000/api/adminconsole/network | jq .
curl -sS -H "$AUTH" http://192.168.77.10:3000/api/adminconsole/openvpn/status | jq .

# Temporary UPnP mapping (MobileWizardPage path)
curl -sS -X PUT -H "$AUTH" http://192.168.77.10:3000/api/adminconsole/upnpn/1194 -w '\nHTTP %{http_code}\n'
tools/vm/upnp-lab.sh igd /_lab/state | jq .

# Delete it through the OpenVPN status path
curl -sS -X POST -H "$AUTH" -H 'Content-Type: application/json' \
  --data '{"isRunning":false,"isFirstStart":false,"host":"lab.eblocker.test","mappedPort":1194,"externalAddressType":"FIXED_IP","portForwardingMode":"AUTO"}' \
  http://192.168.77.10:3000/api/adminconsole/openvpn/status

# Error cases: IGD faults / no UPnP
tools/vm/upnp-lab.sh igd '/_lab/mode?mode=reject-add&code=501'
curl -sS -X PUT -H "$AUTH" http://192.168.77.10:3000/api/adminconsole/upnpn/1194 -w '\nHTTP %{http_code}\n'
tools/vm/upnp-lab.sh igd '/_lab/mode?mode=normal'
tools/vm/upnp-lab.sh igd '/_lab/clear'

# Reject DeletePortMapping bug repro
tools/vm/upnp-lab.sh igd '/_lab/clear'
curl -sS -X PUT -H "$AUTH" http://192.168.77.10:3000/api/adminconsole/upnpn/1194
tools/vm/upnp-lab.sh igd '/_lab/mode?mode=reject-delete&code=501'
curl -sS -X POST -H "$AUTH" -H 'Content-Type: application/json' \
  --data '{"isRunning":false,"isFirstStart":false,"host":"lab.eblocker.test","mappedPort":1194,"externalAddressType":"FIXED_IP","portForwardingMode":"AUTO"}' \
  http://192.168.77.10:3000/api/adminconsole/openvpn/status
# -> HTTP 200, but mapping is still in /_lab/state
tools/vm/upnp-lab.sh igd /_lab/state | jq .mappings
tools/vm/upnp-lab.sh igd '/_lab/mode?mode=normal'
tools/vm/upnp-lab.sh igd '/_lab/delete?port=1194&protocol=UDP'

# Real client traffic (client resolver is preconfigured in the client netns)
ip netns exec ebupnp-client ip neigh
ip netns exec ebupnp-client dig +time=2 +tries=1 @192.168.77.1 example.com A +short
ip netns exec ebupnp-client curl -sS -o /dev/null -w '%{http_code} %{size_download}\n' http://example.com/
# Temporary blocker + delete (use the response id as <id>)
curl -sS -X POST -H "$AUTH" -H 'Content-Type: application/json' \
  --data '{"name":{"en":"Lab Test Blocklist"},"description":{"en":"Temporary UPnP lab filtering test"},"type":"DOMAIN","category":"ADS","content":"example.com\n","format":"DOMAINS","updateInterval":"NEVER","enabled":true,"filterType":"blacklist"}' \
  http://192.168.77.10:3000/api/blockers/
ip netns exec ebupnp-client dig +time=2 +tries=1 @192.168.77.1 example.com A +short   # 169.254.93.109
ip netns exec ebupnp-client curl -sS -o /dev/null -w '%{http_code} %{size_download}\n' http://example.com/
curl -sS -X DELETE -H "$AUTH" http://192.168.77.10:3000/api/blockers/<id>

# Watchdog: start OpenVPN, restart icapserver, delete mapping on IGD, wait ~120 s
# (see evidence/upnp/watchdog-test.log for the exact sequence)

# Cleanup: stop VM + network + namespace + iptables chains, remove overlay/LABDIR
tools/vm/upnp-lab.sh cleanup
```

Cleanup was verified after the tests: `ip link`/`ip netns`/iptables showed no
`ebupnp` resources, no lab processes remained, `labs/upnp` was removed, and the
evidence directory was untouched (see `cleanup-verification.txt` in evidence).

## 6. Open points and limits

* `WANPPPConnection` fallback, IP-address-change remapping and the cloud
  Mobile connection check (`POST /api/adminconsole/openvpn/test`) were not
  exercised on-device; behavior summarized above is from code inspection.
* `GetExternalIPAddress` and `WANCommonInterfaceConfig` SOAP actions are
  implemented by the emulator but not called by current eBlocker code; no
  evidence of these calls was observed.
* A real router or MiniUPnPd was not used; the lightweight emulator covers the
  SSDP/HTTP/SOAP subset eBlocker uses (including UPnP fault responses 501,
  713, 718).
* The delete-failure bug (section 4.4) and the ARP startup race (section 4.5)
  were not fixed here; they need product changes in a separate task.
* Lab management ports `22322/23300/23743` are unused because bridged
  management uses guest IP `192.168.77.10` directly; the stock helper cannot
  attach a TAP interface, so `upnp-lab.sh` owns the QEMU invocation.

## 7. Evidence manifest

All files in `/var/lib/eblocker-vm/evidence/upnp/`:

| File | Content |
| --- | --- |
| `verification-transcript.log` | Complete rerun transcript: snapshot, discovery, mapping cycles, all error cases, client traffic, NAT counters |
| `watchdog-test.log` | Watchdog 120 s repair sequence with timestamps |
| `igd-calls.jsonl`, `igd.log`, `igd.out` | Full IGD call log (JSONL), text log and emulator stdout |
| `igd.py`, `upnp-lab.sh` | Snapshot of the emulator and lab helper used |
| `dnsmasq.log` | Router DHCP/DNS log (shows VM lease; no client `example.com` queries) |
| `serial.log` | Lab VM serial console log |
| `eblocker-system-log-upnp.txt` | eBlocker system log lines for UPnP failures/events |
| `eblocker-arp-startup-exception.txt` | Full `ConcurrentModificationException` trace from real `arp:in` during boot |
| `client-blocked-example.headers`, `client-blocked-example.body` | Blocked HTTP response (block-page SVG) for `example.com` |
| `ui-mobile-status.png`, `ui-mobile-status.txt` | eBlocker Settings -> Mobile page showing `1194` and `Automatic (UPnP)` |
| `cleanup-verification.txt` | Proof that lab VM/network/iptables/LABDIR were removed after testing |
| `script-rerun-check.txt` | Final fresh `up` + `status` + `cleanup` run of the delivered helper (DHCP, client netns resolver, clean teardown) |
