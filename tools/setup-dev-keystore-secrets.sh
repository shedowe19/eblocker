#!/bin/sh
#
# Copyright 2026 eBlocker Open Source GmbH
#
# Licensed under the EUPL, Version 1.2 or - as soon they will be
# approved by the European Commission - subsequent versions of the EUPL
# (the "License"); You may not use this work except in compliance with
# the License. You may obtain a copy of the License at:
#
#   https://joinup.ec.europa.eu/page/eupl-text-11-12
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
# implied. See the License for the specific language governing
# permissions and limitations under the License.
#
# Local development helper: generates per-install-style random secrets in
# /opt/eblocker-icap/keys/keystore-secrets.properties, rekeys existing local
# JKS files from the legacy development password if present, and creates a
# rekeyed registration truststore copy from the source tree. This is a
# development setup convenience only; packaged installations use the package
# postinst invocation of migrate-keystore-secrets.

set -eu

ROOT=$( (CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd) )
KEYDIR="${EBLOCKER_ICAP_KEYDIR:-/opt/eblocker-icap/keys}"
TRUSTSTORE_SOURCE="${EBLOCKER_REGISTRATION_TRUSTSTORE_SOURCE:-$ROOT/eblocker-icapserver/src/main/resources/prod-ca/eblocker-truststore.jks}"

if [ ! -f "$TRUSTSTORE_SOURCE" ]; then
    echo "ERROR: registration truststore source not found: $TRUSTSTORE_SOURCE" >&2
    echo "Set EBLOCKER_REGISTRATION_TRUSTSTORE_SOURCE or run from the repository checkout." >&2
    exit 1
fi

if ! mkdir -p "$KEYDIR" 2>/dev/null; then
    echo "ERROR: cannot create $KEYDIR; create it with your user as owner (see README.md local development setup)." >&2
    exit 1
fi

export EBLOCKER_ICAP_KEYDIR="$KEYDIR"
export EBLOCKER_REGISTRATION_TRUSTSTORE_SOURCE="$TRUSTSTORE_SOURCE"
exec sh "$ROOT/eblocker-icapserver/src/main/package/scripts/migrate-keystore-secrets"
