#!/bin/sh
#
# Copyright 2025 eBlocker Open Source UG (haftungsbeschraenkt)
#
# Licensed under the EUPL, Version 1.2 or - as soon they will be
# approved by the European Commission - subsequent versions of the EUPL
# (the "License"); You may not use this work except in compliance with
# the License. You may obtain a copy of the License at:
#
#   https://joinup.ec.europa.eu/page/eupl-text-11-12
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" basis,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
# implied. See the License for the specific language governing
# permissions and limitations under the License.
#

BASEDIR=/opt/eblocker-icap
LOG4JCONF=file://$BASEDIR/conf/icapserver-log4j2.xml

# Size the JVM heap dynamically from available RAM and pattern list volume.
# Experience: the old ~12 MB set of pattern lists ran fine with 500 MB heap,
# while the current ~20 MB set (including the HaGeZi Multi PRO/TIF mini
# adblock lists) needs roughly 1.8-2.0 GB. Estimate 400 MB base plus 80 MB
# per MB of *.txt pattern lists, with a floor of 512 MB. Cap the heap at 60%
# of system RAM so at least 40% remains for the OS, other services (including
# the memory-bounded Go TLS forwarder), JVM metaspace/native memory and direct
# memory; keep at least 256 MB.
MEMINFO_FILE="${EBLOCKER_ICAP_MEMINFO:-/proc/meminfo}"
SYSTEM_MEMORY_IN_MB=2048
if [ -r "$MEMINFO_FILE" ]; then
    MEM_TOTAL_KB=$(awk '/^MemTotal:/ { print $2; exit }' "$MEMINFO_FILE" 2>/dev/null)
    case "$MEM_TOTAL_KB" in
        ''|*[!0-9]*) MEM_TOTAL_KB=0 ;;
    esac
    if [ "$MEM_TOTAL_KB" -gt 0 ] 2>/dev/null; then
        # Round kB to the nearest MB (e.g. 4021200 kB -> 3927 MB).
        SYSTEM_MEMORY_IN_MB=$(( (MEM_TOTAL_KB + 512) / 1024 ))
    fi
fi

LIST_DIR="${EBLOCKER_ICAP_LIST_DIR:-$BASEDIR/conf/easylist}"
LIST_BYTES=0
if [ -d "$LIST_DIR" ]; then
    LIST_BYTES=$(find "$LIST_DIR" -maxdepth 1 -type f -name '*.txt' -printf '%s\n' 2>/dev/null | awk '{ sum += $1 } END { printf "%.0f\n", sum + 0 }')
    case "$LIST_BYTES" in
        ''|*[!0-9]*) LIST_BYTES=0 ;;
    esac
fi

if [ "$LIST_BYTES" -gt 0 ]; then
    LIST_MB=$(( (LIST_BYTES + 1048575) / 1048576 ))
else
    LIST_MB=0
fi

ESTIMATED_HEAP_MB=$(( 400 + LIST_MB * 80 ))
if [ "$ESTIMATED_HEAP_MB" -lt 512 ]; then
    ESTIMATED_HEAP_MB=512
fi

MAX_HEAP_BY_RAM_MB=$(( SYSTEM_MEMORY_IN_MB * 60 / 100 ))
if [ "$MAX_HEAP_BY_RAM_MB" -lt 256 ]; then
    MAX_HEAP_BY_RAM_MB=256
fi

if [ "$ESTIMATED_HEAP_MB" -gt "$MAX_HEAP_BY_RAM_MB" ]; then
    MAX_JVM_HEAP_SIZE_IN_MB=$MAX_HEAP_BY_RAM_MB
    echo "eblocker-icapserver: WARNING: pattern lists ($LIST_MB MB) estimate $ESTIMATED_HEAP_MB MB heap, capping to $MAX_JVM_HEAP_SIZE_IN_MB MB for $SYSTEM_MEMORY_IN_MB MB RAM" >&2
else
    MAX_JVM_HEAP_SIZE_IN_MB=$ESTIMATED_HEAP_MB
fi

MAX_DIRECT_MEMORY_IN_MB=200
NUM_ARENAS=8

MEMORY_SETTINGS="\
-XX:+ExitOnOutOfMemoryError \
-Xmx${MAX_JVM_HEAP_SIZE_IN_MB}m \
-XX:MaxDirectMemorySize=${MAX_DIRECT_MEMORY_IN_MB}m \
-Dio.netty.allocator.numDirectArenas=${NUM_ARENAS} \
-Dio.netty.allocator.numHeapArenas=${NUM_ARENAS}"

if [ "${EBLOCKER_ICAP_DRY_RUN:-}" = "1" ]; then
    echo "SYSTEM_MEMORY_IN_MB=$SYSTEM_MEMORY_IN_MB"
    echo "LIST_BYTES=$LIST_BYTES"
    echo "LIST_MB=$LIST_MB"
    echo "ESTIMATED_HEAP_MB=$ESTIMATED_HEAP_MB"
    echo "MAX_HEAP_BY_RAM_MB=$MAX_HEAP_BY_RAM_MB"
    echo "MAX_JVM_HEAP_SIZE_IN_MB=$MAX_JVM_HEAP_SIZE_IN_MB"
    echo "MEMORY_SETTINGS=$MEMORY_SETTINGS"
    exit 0
fi

# Run the ICAP server:
# Keep child process creation working when a JDK update replaces jspawnhelper.
exec java -Djdk.lang.Process.launchMechanism=FORK $MEMORY_SETTINGS -Dlog4j2.configurationFile=$LOG4JCONF -jar $BASEDIR/lib/${project.build.finalName}.jar
