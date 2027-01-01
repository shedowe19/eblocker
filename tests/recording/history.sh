#!/bin/bash
# Exercise recording helpers with synthetic data only. No privileges or network required.
set -euo pipefail
src=eblocker-icapserver/src/main/package/scripts
temp=$(mktemp -d)
mkdir "$temp/run"
cat > "$temp/tshark" <<'STUB'
#!/bin/bash
set -eu
if [[ $1 == -r ]]; then
    echo synthetic-analysis
    exit 0
fi
[[ "$*" == *"duration:10"* && "$*" == *"filesize:2048"* ]]
while [[ $1 != -w ]]; do shift; done
printf '%s' "$SYNTHETIC" > "$2"
STUB
chmod 700 "$temp/tshark"
for helper in recording_start processing-script.sh; do
    sed -e "s|/var/lib/eblocker-history-capture|$temp/history|g" \
        -e "s|/run/|$temp/run/|g" -e "s|/usr/bin/tshark|$temp/tshark|g" \
        -e "s|^tshark |$temp/tshark |" \
        -e "s|-o root -g icapd|-o $(id -u) -g $(id -g)|g" \
        -e "s|chgrp icapd|chgrp $(id -g)|g" "$src/$helper" > "$temp/$helper"
    bash -n "$temp/$helper"
    if grep 'tshark' "$temp/$helper" | grep -vF "$temp/tshark"; then exit 1; fi
done
cd "$temp"
run_capture() {
    SYNTHETIC=$1 bash recording_start 02:00:00:00:00:01 10 2
    for _ in {1..100}; do
        [[ -s history/current/recording.pcap ]] && break
        sleep 0.02
    done
    [[ $(cat history/current/recording.pcap) == "$1" ]]
    [[ $(stat -c '%a' history/current/recording.pcap) == 600 ]]
    [[ $(stat -c '%a' history/current/recording.log) == 600 ]]
    if SYNTHETIC=duplicate bash recording_start 02:00:00:00:00:01 10 2; then exit 1; fi
    mv run/recording.pid "run/$1.pid"
    bash processing-script.sh
    [[ $(stat -c '%a' history/current/recording_ssl_handshakes) == 640 ]]
    [[ $(cat history/current/recording_ssl_data) == synthetic-analysis ]]
}
run_capture first
prior=$(readlink history/current)
run_capture second
[[ $(readlink history/current) != "$prior" ]]
[[ $(cat "$prior/recording.pcap") == first ]]
[[ $(stat -c '%a' "$prior") == 710 ]]
echo 'PASS two distinct sessions, previous data retained, running session protected, file modes and analysis verified'
