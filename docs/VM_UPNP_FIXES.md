# UPnP Delete-Failure and User Listener Fixes (Verification Lab)

Date: 2026-12-18. Scope: fixes for the product defects found in
[VM_UPNP_VERIFICATION.md](VM_UPNP_VERIFICATION.md), regression tests, rebuilt
`eblocker-icapserver` package and end-to-end verification in a fresh clone of
the frozen KVM baseline. The factory-reset lifecycle changes from the parallel
workstream in the shared working tree were kept unchanged and are included in
the package build. No secrets are recorded here. Final integration note: the
per-track verification used package `4.1.2.20261218141939` (backend suite
2255 tests at that stage); the latest final integrated build
`4.1.2.20261218170058` contains the same backend fixes and was installed on
the persistent main VM via APT (see [VM_VERIFICATION.md](VM_VERIFICATION.md)
§6 and `CHANGELOG.md`; final backend suite 2314 tests).

## 1. Root causes and fixes

### 1.1 Failed `DeletePortMapping` silently treated as success

`UpnpManagementService.removePortForwarding` re-checked failed deletions
against `getPortForwardings()` using object identity:

```java
existingForwardings.stream()
        .filter(e -> e == result.getCorrespondingPortForwarding())
        .findAny().isPresent();
```

`getPortForwardings()` builds fresh `UpnpPortForwarding` objects from the SOAP
`GetGenericPortMappingEntry` responses, so `==` was always false even for an
equal mapping still present on the router. As a result, eBlocker marked the
delete as successful, returned HTTP 200, removed the mapping from
`activePortForwardings` and lost the watchdog/retry state.

**Fix:** use value equality via `existingForwardings.contains(...)`
(`UpnpPortForwarding.equals` compares external port, internal port, internal
client and protocol):

```java
result.setSuccess(!existingForwardings.contains(result.getCorrespondingPortForwarding()));
```

Behavior after the fix:

* mapping still present on the IGD -> result remains failed with the original
  error message; `activePortForwardings` keeps the mapping; `VpnServerService`
  throws `UpnpPortForwardingException` and the API returns HTTP 500;
* mapping no longer present on the router despite a failed/unnecessary
  `DeletePortMapping` (e.g. error 714 or an already-removed entry) -> result is
  still considered successful, preserving the previous intent;
* since the mapping stays in `activePortForwardings`, the watchdog can still
  repair/refresh it and a later disable call can retry the delete.

### 1.2 Delete failures were invisible at default log level

`UpnpPortForwardingDelete.failure` logged at `INFO`, while the production
`icapserver-log4j2.xml` root logger is `WARN`.

**Fix:** changed the failure log to `log.warn(...)`, so rejected deletes are
visible in `/var/log/eblocker/eblocker-system.log` with the reason.

### 1.3 `ConcurrentModificationException` in `UserService.notifyListeners`

`UserService.listeners` was a plain `ArrayList`, iterated with `forEach` while
startup/ARP-triggered notifications could run concurrently with
`addListener(...)` (observed once during real `arp:in` device creation in the
previous lab run).

**Fix:** `listeners` is now a `CopyOnWriteArrayList` (all other `UserService`
behavior unchanged). Iteration uses a stable snapshot; a listener added during
an active notification is not called for that in-flight notification but is
included in subsequent notifications, and concurrent add/notification no
longer throws `ConcurrentModificationException`.

### Files changed

| File | Change |
| --- | --- |
| `eblocker-icapserver/src/main/java/org/eblocker/server/upnp/UpnpManagementService.java` | value comparison (`contains`) for existing forwardings after a failed delete |
| `eblocker-icapserver/src/main/java/org/eblocker/server/upnp/UpnpPortForwardingDelete.java` | delete failure logged at `WARN` |
| `eblocker-icapserver/src/main/java/org/eblocker/server/http/service/UserService.java` | `CopyOnWriteArrayList` for user change listeners |
| `eblocker-icapserver/src/test/java/org/eblocker/server/upnp/UpnpManagementServiceTest.java` | new regression test for equal-but-not-identical existing forwarding + watchdog retention |
| `eblocker-icapserver/src/test/java/org/eblocker/server/upnp/UpnpPortForwardingDeleteTest.java` | new test asserting the delete failure is logged at `WARN` |
| `eblocker-icapserver/src/test/java/org/eblocker/server/http/service/UserServiceTest.java` | new deterministic listener-add-during-notification test |

No existing test was removed or weakened. The lifecycle-fix files, existing
docs and `tools/vm/upnp-lab.sh` were not modified.

## 2. Regression tests and full backend suite

New tests:

* `UpnpManagementServiceTest.testRemovePortForwardingsFailsWhenForwardingStillExistsAndKeepsWatchdogState`:
  mocks a failed `DeletePortMapping` and a `getPortForwardings()` result
  containing a *different object* equal to the requested forwarding; asserts
  the removal result is failed with the original error message, then lets the
  watchdog query the now-empty router and verifies it re-adds the forwarding
  (proving the mapping stayed in `activePortForwardings`). The existing
  `testRemovePortForwardingsAlreadyRemoved` still covers the "mapping is
  really gone" success case.
* `UpnpPortForwardingDeleteTest.testFailureLogsAtWarn`: attaches a Log4j2
  appender and asserts a `WARN` event containing `Removing port mapping failed`
  and the reason.
* `UserServiceTest.testListenerAddedDuringNotificationDoesNotThrow`: inside an
  `onChange` callback registers another listener, then asserts no exception,
  the new listener is skipped by the current snapshot and notified by the next
  update. With the old `ArrayList` this deterministically throws
  `ConcurrentModificationException`; in production the same list mutation
  happened concurrently via `addListener` during ARP-triggered notifications.

Focused run (79 tests, 0 failures/errors/skipped) covered
`UpnpManagementServiceTest`, `UpnpPortForwardingDeleteTest`,
`UpnpPortForwardingAddTest`, `UserServiceTest`, `UserServiceInitTest`,
`OpenVpnServerServiceTest`, `OpenVpnServerControllerImplTest`.

Full backend suite (`JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp
-pl eblocker-icapserver -am -DargLine='-Duser.language=en -Duser.country=US'
test`): **2255 tests run, 0 failures, 0 errors, 6 skipped** (baseline
2252 + 3 new tests). Log: `/var/lib/eblocker-vm/evidence/upnp-fix/backend-tests.log`.
Per-class reports: `org.eblocker.server.upnp.UpnpManagementServiceTest.txt`
(11 tests), `UpnpPortForwardingDeleteTest.txt` (3 tests),
`UserServiceTest.txt` (13 tests).

## 3. Package build

Command: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp
-DskipTests -pl eblocker-icapserver -am package`.

| Item | Value |
| --- | --- |
| Package file | `eblocker-icapserver/target/eblocker-icapserver_4.1.2.20261218141939_all.deb` |
| Build timestamp | `20261218141939` (artifact filename / jar) |
| Debian control version | `4.1.2` (`install ok installed`, arch `all`) |
| Size | `50,158,022` bytes |
| SHA-256 (`.deb`) | `c3662bca2fa67b6eebd253069077f83e9080a4b229d6a1ee5ee0d16ea8e37e19` |
| Installed jar | `/opt/eblocker-icap/lib/eblocker-icapserver_4.1.2.20261218141939_all.jar` (`2,507,987` bytes) |
| SHA-256 (installed jar) | `0ae31e62e5608e2dcecd1f7ce94ca71cd48fee0be47e65b9bcb30956ea17c50b` |

The package was built from the current shared working tree and therefore
contains both these UPnP/listener fixes and the parallel factory-reset fixes.
Evidence: `package-build.log`, `package-info.txt`.

## 4. End-to-end verification in a fresh VM clone

Lab environment: `EBUPNP_LAB_DIR=/var/lib/eblocker-vm/labs/upnp-fix`,
`EBUPNP_EVIDENCE_DIR=/var/lib/eblocker-vm/evidence/upnp-fix`,
`EBUPNP_VM_MAC=52:54:00:eb:20:05`, fresh overlay from the read-only baseline
`baseline-eblocker-vm.qcow2`. The unchanged `tools/vm/upnp-lab.sh` provided
the bridge/TAP, router namespace with dnsmasq + emulated UPnP IGD and client
namespace; management via `192.168.77.10` (SSH/HTTP/HTTPS). All evidence is
under `/var/lib/eblocker-vm/evidence/upnp-fix/`.

### 4.1 Package installation

`sudo -n dpkg -i /home/eblocker/eblocker-icapserver_4.1.2.20261218141939_all.deb`
in the guest:

* `Unpacking eblocker-icapserver (4.1.2) over (4.1.2) ...`,
  `Setting up eblocker-icapserver (4.1.2) ...`, postinst output
  `1 0 1 Service eblocker-updater is not running. Restarting icapserver.`,
  `DPKG_EXIT=0`.
* Installed jar replaced with timestamp `20261218141939` (SHA-256 above);
  `dpkg-query`: `eblocker-icapserver 4.1.2 install ok installed all`.
* Services after installation: `icapserver`, `squid`, `eblocker-coredns`,
  `certvalidator`, `redis-server`, `arpread`, `arpwrite` all `active`;
  `systemctl --failed` empty; IGD log shows new M-SEARCH + `/rootDesc.xml`,
  `/WANCommonInterfaceConfig.xml`, `/WANIPConnection.xml` GETs from
  `192.168.77.10`. Evidence: `install.log`, `igd.log`.

### 4.2 `DeletePortMapping` 501 repro - before vs after

Before the fix (previous lab, `VM_UPNP_VERIFICATION.md` §4.4): rejected delete
returned HTTP 200, mapping remained on the IGD and eBlocker dropped it from
its state.

After the fix (`delete-501-e2e.log`):

1. `PUT /api/adminconsole/upnpn/1194` -> HTTP 200; IGD got
   `AddPortMapping` external/internal `1194`, UDP, client `192.168.77.10`,
   description `eBlocker Mobile`, lease `60`.
2. IGD mode set to `reject-delete`, code `501`.
3. `POST /api/adminconsole/openvpn/status` (`isRunning=false`, mode `AUTO`,
   fixed host `lab.eblocker.test`) -> **HTTP 500**,
   body `"Error: Action Failed (HTTP response was: 500 Internal Server Error)"`.
4. IGD log at `14:22:49.554Z`: `DeletePortMapping` error 501 `Action Failed`;
   `14:22:49.575Z`: `GetGenericPortMappingEntry(0)` returned the still-present
   mapping; `14:22:49.583Z`: index 1 -> 713. `/_lab/state` still contains the
   mapping.
5. eBlocker log at `15:22:49,568` (CET): **WARN**
   `UpnpPortForwardingDelete - Removing port mapping failed: (UpnpPortForwarding) Protocol: UDP, 1194 => 192.168.77.10, Reason: Error: Action Failed (HTTP response was: 500 Internal Server Error)`;
   ExceptionLogger at `15:22:49,631` recorded the 500 with
   `UpnpPortForwardingException`.
6. Watchdog/active-state proof: the mapping was deleted directly at the IGD
   (`/_lab/delete`, `14:22:50Z`); at `14:24:30.586Z` (120 s after icapserver
   startup) the watchdog called `GetGenericPortMappingEntry(0)` -> 713 and at
   `14:24:30.594Z` re-added the mapping (`AddPortMapping` lease 60, same
   parameters). This proves the failed removal retained the forwarding in
   `activePortForwardings`.
7. Retry/cleanup: with IGD back in `normal` mode, repeating `POST
   /api/adminconsole/openvpn/status` (`isRunning=false`) returned **HTTP 200**,
   IGD logged `DeletePortMapping` ok at `14:24:35.284Z`, and `/_lab/state`
   mappings were empty; final status `isRunning=false, isFirstStart=true,
   host=lab.eblocker.test, mappedPort=1194, externalAddressType=FIXED_IP,
   portForwardingMode=AUTO`.
8. Counter-case (`delete-501-gone-e2e.log`): after adding a mapping, deleting
   it directly at the IGD and setting `reject-delete` 501, the retry POST
   returned HTTP 200 because `getPortForwardings()` found no remaining mapping
   (Delete 501 + GetGeneric index 0 -> 713); IGD mappings remained empty. The
   "already gone" success semantics are preserved.

### 4.3 Boot with real `arp:in`

To exercise the listener path, a raw-socket injector in the client namespace
(`arp_inject.py`) sent 1800 gratuitous ARP frames over 100 s for the real
client plus 8 synthetic devices while the VM booted and during the following
minutes. eBlocker detected the devices over the real `arp:in` channel
(devices `device:525400eb2004` and all eight `device:525400eb2101`..`2108`
appeared, enabled / AUTOMATIC; the post-install icapserver restart logged
`Checked device/user relation for 16 devices: OK`).
`grep -c ConcurrentModificationException` in
`/var/log/eblocker/eblocker-system.log` was **0** and no
`Caught unchecked exception in channel arp:in` occurred. Evidence:
`arp-inject.log`, `boot-arp-in-evidence.txt`,
`eblocker-system-log-excerpt.txt`. Combined with the deterministic unit test
this confirms the listener-list fix; the previous run's single CME did not
recur.

### 4.4 Cleanup

`tools/vm/upnp-lab.sh cleanup` stopped the VM and IGD/dnsmasq and removed the
bridge/TAP/veths, both namespaces, `EBUPNP-LAB` iptables chains,
`/etc/netns/ebupnp-client` and `/var/lib/eblocker-vm/labs/upnp-fix` (overlay,
runtime files). Post-checks: no `ebupnp` links/namespaces/chains/processes,
`status` exit 3, `labs/upnp-fix` absent; evidence untouched. Main VM
`eblocker-vm` process remained running and `eblocker-test-device` remained
`Up` (untouched). Evidence: `cleanup-verification.txt`.

## 5. Remaining points

* The API error message on a failed delete is still the raw jUPnP/default
  message (`Error: Action Failed (HTTP response was: 500 Internal Server
  Error)`), surfaced as HTTP 500 by the existing controller; no UI
  localization/error-message mapping was added.
* The watchdog refreshes/repairs missing expected mappings; if a delete fails
  while the mapping remains, the mapping stays tracked and a later disable
  request (or a watchdog refresh if it disappears) acts on it. There is no
  separate periodic background delete retry; this matches the existing
  architecture.
* The fix was verified with the existing lightweight IGD emulator; no real
  hardware router or MiniUPnPd was used.
* The shared working tree contains the parallel factory-reset changes from
  another workstream; they were intentionally left intact and are part of the
  tested/built tree, not part of this change set.

## 6. Reproducing

```sh
# Build/test
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp \
  -pl eblocker-icapserver -am \
  -DargLine='-Duser.language=en -Duser.country=US' test
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp \
  -DskipTests -pl eblocker-icapserver -am package

# Lab with fresh clone (keep the helper unchanged)
export EBUPNP_LAB_DIR=/var/lib/eblocker-vm/labs/upnp-fix
export EBUPNP_EVIDENCE_DIR=/var/lib/eblocker-vm/evidence/upnp-fix
export EBUPNP_VM_MAC=52:54:00:eb:20:05
tools/vm/upnp-lab.sh up
# copy the new deb into the guest and install with sudo -n dpkg -i ...
# then run /evidence/upnp-fix/e2e-delete-501.sh logic (API token obtained at
# runtime, never printed):
#   PUT /api/adminconsole/upnpn/1194 (mapping lease 60)
#   tools/vm/upnp-lab.sh igd '/_lab/mode?mode=reject-delete&code=501'
#   POST /api/adminconsole/openvpn/status isRunning=false -> HTTP 500, WARN log
#   IGD normal, delete mapping at IGD, wait ~120 s -> watchdog re-adds
#   retry POST isRunning=false -> HTTP 200, DeletePortMapping ok
tools/vm/upnp-lab.sh cleanup
```

## 7. Evidence manifest (`/var/lib/eblocker-vm/evidence/upnp-fix/`)

| File | Content |
| --- | --- |
| `backend-tests.log` | Full backend suite output (`Tests run: 2255, Failures: 0, Errors: 0, Skipped: 6`) |
| `org.eblocker.server.upnp.*.txt`, `org.eblocker.server.http.service.UserServiceTest.txt` | Surefire summaries for the touched test classes |
| `package-build.log`, `package-info.txt` | Maven package build log, deb/jar hashes and installed package info |
| `changes.diff` | Diff of the six changed source/test files |
| `up.log`, `arp-inject.log`, `arp_inject.py` | Fresh lab start and real ARP injection run |
| `boot-arp-in-evidence.txt`, `eblocker-system-log-excerpt.txt` | Zero CME after real `arp:in`, detected devices, UPnP log excerpts |
| `install.log` | `dpkg -i`, postinst, installed jar, service status |
| `delete-501-e2e.log` | Fixed 501 delete repro: HTTP 500, WARN, watchdog re-add, retry 200 |
| `delete-501-gone-e2e.log` | Counter-case: failed delete but mapping already gone -> HTTP 200 |
| `igd-calls.jsonl`, `igd.log`, `igd.out`, `igd.py` | Complete IGD call/SSDP log and emulator |
| `dnsmasq.log`, `serial.log` | Router DHCP/DNS log and VM serial log |
| `e2e-delete-501.sh`, `upnp-lab.sh` | Scripts used for reproduction |
| `cleanup-verification.txt` | Proof that lab VM/network/iptables/LABDIR were removed; main VM and Docker test device untouched |
