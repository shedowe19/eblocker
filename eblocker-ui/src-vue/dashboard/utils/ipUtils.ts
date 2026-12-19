/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */

function compare(a: string, b: string): number {
    if (a < b) {
        return -1;
    }
    if (a > b) {
        return 1;
    }
    return 0;
}

function normalizeIpv4(address: string): string {
    return address.split('.').map((part) => {
        if (part.length === 1) {
            return '00' + part;
        }
        if (part.length === 2) {
            return '0' + part;
        }
        return part;
    }).join('.');
}

function normalizeIpv6Sequence(sequence: string): string {
    return sequence.split(':').map((part) => {
        if (part.length === 1) {
            return '000' + part;
        }
        if (part.length === 2) {
            return '00' + part;
        }
        if (part.length === 3) {
            return '0' + part;
        }
        return part;
    }).join(':');
}

function normalizeIpv6(address: string): string {
    const tpl = '0000:0000:0000:0000:0000:0000:0000:0000';
    const parts = address.split('::');
    const left = normalizeIpv6Sequence(parts[0]);
    let norm = left + tpl.slice(left.length);
    if (parts.length > 1) {
        const right = normalizeIpv6Sequence(parts[1]);
        norm = norm.slice(0, tpl.length - right.length) + right;
    }
    return norm;
}

export function sortingKey(address: string): string {
    if (address.includes('.')) {
        return 'ipv4_' + normalizeIpv4(address);
    }
    return 'ipv6_' + normalizeIpv6(address);
}

export function compareByVersion(a: string, b: string): number {
    const aIsIpv4 = a.includes('.');
    const bIsIpv4 = b.includes('.');
    if (aIsIpv4 && !bIsIpv4) {
        return -1;
    }
    if (!aIsIpv4 && bIsIpv4) {
        return 1;
    }
    if (aIsIpv4) {
        return compare(normalizeIpv4(a), normalizeIpv4(b));
    }
    return compare(normalizeIpv6(a), normalizeIpv6(b));
}

export function sortByVersion(addresses: string[] | undefined | null): string[] {
    return (addresses || []).slice().sort(compareByVersion);
}
