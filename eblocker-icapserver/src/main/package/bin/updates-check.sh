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

# Checks whether one or more updates are available
# Returns:
# 0: Updates available
# 1: No Updates available
# >1: Error codes

echo "Executing update-check ..."

# Change license file permission if running on Debian Stretch and above.
# Local-mode installations do not need licence certificate files; missing or
# unreadable files must not make update checks fail.
if id -u _apt > /dev/null 2>&1; then
    for license_file in /opt/eblocker-icap/keys/license.cert /opt/eblocker-icap/keys/license.key; do
        if [ -f "$license_file" ]; then
            chown _apt "$license_file" 2>/dev/null || true
        fi
    done
fi

apt-get -y update
apt-get -y --just-print dist-upgrade | grep -E '^Inst'
result=$?

echo "... returns: " $result
exit $result

