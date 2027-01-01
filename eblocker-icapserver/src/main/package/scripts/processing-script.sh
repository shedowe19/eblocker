#!/bin/bash
#
# Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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

set -eu
umask 077
exec 9>/run/eblocker-recording.lock
flock -n 9 || exit 1
cd /var/lib/eblocker-history-capture/current
[[ -f recording.pcap ]] || exit 1
# Only analysis results are readable by the service group. Raw packets and
# error output stay private to the privileged capture helper.
tshark -r recording.pcap -R "tls.handshake" -2 -T fields \
    -e ip.dst -e ipv6.dst -e tls.handshake.extensions_server_name -e tcp.stream \
    > recording_ssl_handshakes.new 2>> processing.log
tshark -r recording.pcap -R "tls.app_data" -2 -T fields \
    -e ip.dst -e ipv6.dst -e tcp.stream \
    > recording_ssl_data.new 2>> processing.log
for target in recording_ssl_handshakes recording_ssl_data; do
    chgrp icapd "$target.new"
    chmod 0640 "$target.new"
    mv -T "$target.new" "$target"
done
