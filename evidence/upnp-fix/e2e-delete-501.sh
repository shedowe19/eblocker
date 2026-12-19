#!/usr/bin/env bash
set -u
REPO=/tmp/opencode/eblocker
EVI=/var/lib/eblocker-vm/evidence/upnp-fix
LABDIR=/var/lib/eblocker-vm/labs/upnp-fix
API=http://192.168.77.10:3000
export EBUPNP_LAB_DIR="$LABDIR" EBUPNP_EVIDENCE_DIR="$EVI" EBUPNP_VM_MAC=52:54:00:eb:20:05
OUT="$EVI/delete-501-e2e.log"
cd "$REPO" || exit 1
{
  ts() { date -u +%Y-%m-%dT%H:%M:%SZ; }
  tok() { curl -sS -m 5 "$API/api/adminconsole/authentication/token/ADMINCONSOLE" | jq -r .token; }
  igd_state() { tools/vm/upnp-lab.sh igd /_lab/state | jq -c .; }
  STOP='{"isRunning":false,"isFirstStart":false,"host":"lab.eblocker.test","mappedPort":1194,"externalAddressType":"FIXED_IP","portForwardingMode":"AUTO"}'

  echo "=== E2E DeletePortMapping 501 repro on fixed package ($(ts)) ==="
  echo "installed jar:"
  tools/vm/upnp-lab.sh ssh 'ls -l /opt/eblocker-icap/lib/eblocker-icapserver_4.1.2.20261218141939_all.jar'
  echo "reset IGD:"
  tools/vm/upnp-lab.sh igd '/_lab/clear' | jq -c '{mode,mappings}'

  T=$(tok)
  echo "[$(ts)] PUT /api/adminconsole/upnpn/1194 (lease 60) -> add mapping"
  curl -sS -m 20 -w '\nHTTP %{http_code}\n' -X PUT -H "Authorization: Bearer $T" "$API/api/adminconsole/upnpn/1194"
  echo "IGD state: $(igd_state)"
  tail -2 "$LABDIR/logs/igd.log"

  echo "[$(ts)] IGD mode reject-delete 501:"
  tools/vm/upnp-lab.sh igd '/_lab/mode?mode=reject-delete&code=501' | jq -c '{mode,rejectCode}'

  echo "[$(ts)] POST /api/adminconsole/openvpn/status (isRunning=false) -> triggers DeletePortMapping"
  curl -sS -m 30 -w '\nHTTP %{http_code}\n' -X POST -H "Authorization: Bearer $T" -H 'Content-Type: application/json' --data "$STOP" "$API/api/adminconsole/openvpn/status"
  echo "IGD state after rejected delete: $(igd_state)"
  echo "--- IGD log tail ---"
  grep -E 'DeletePortMapping|GetGenericPortMappingEntry' "$LABDIR/logs/igd.log" | tail -5
  echo "--- eBlocker log excerpt (WARN/ERROR) ---"
  tools/vm/upnp-lab.sh ssh 'sudo -n grep -E "Removing port mapping failed|Returning 500.*openvpn/status|UpnpPortForwardingException|UpnpManagementService" /var/log/eblocker/eblocker-system.log | tail -6'
  echo "--- API GET openvpn/status after failed removal ---"
  curl -sS -H "Authorization: Bearer $T" "$API/api/adminconsole/openvpn/status" | jq -c .

  echo "[$(ts)] IGD normal; delete mapping directly at IGD to simulate lost forwarding"
  tools/vm/upnp-lab.sh igd '/_lab/mode?mode=normal' >/dev/null
  tools/vm/upnp-lab.sh igd '/_lab/delete?port=1194&protocol=UDP' | jq -c .mappings

  echo "[$(ts)] waiting for watchdog (~120 s after icapserver startup) to re-add mapping from activePortForwardings"
  START=$(date +%s)
  ADDED=0
  for i in $(seq 1 36); do
    sleep 5
    M=$(ip netns exec ebupnp-router curl -sS http://192.168.77.1:5000/_lab/state | jq -c .mappings)
    if [ "$M" != "[]" ]; then
      echo "[$(ts)] watchdog re-added mapping after $(( $(date +%s) - START ))s wait: $M"
      ADDED=1
      break
    fi
  done
  if [ "$ADDED" -ne 1 ]; then
    echo "[$(ts)] ERROR: watchdog did not re-add mapping within 180s"
  fi
  echo "--- IGD log watchdog lines ---"
  grep -E 'GetGenericPortMappingEntry|AddPortMapping' "$LABDIR/logs/igd.log" | tail -8
  echo "IGD state after watchdog: $(igd_state)"

  echo "[$(ts)] restore normal mode (already normal) and retry POST isRunning=false -> Delete succeeds"
  curl -sS -m 30 -w '\nHTTP %{http_code}\n' -X POST -H "Authorization: Bearer $T" -H 'Content-Type: application/json' --data "$STOP" "$API/api/adminconsole/openvpn/status"
  echo "IGD state after retry: $(igd_state)"
  grep -E 'DeletePortMapping' "$LABDIR/logs/igd.log" | tail -3
  echo "--- final GET openvpn/status ---"
  curl -sS -H "Authorization: Bearer $T" "$API/api/adminconsole/openvpn/status" | jq -c .
  echo "--- final eBlocker UPnP log excerpt ---"
  tools/vm/upnp-lab.sh ssh 'sudo -n grep -E "Removing port mapping failed|Port mapping failed|No gateway devices" /var/log/eblocker/eblocker-system.log | tail -6'
} 2>&1 | tee "$OUT"
