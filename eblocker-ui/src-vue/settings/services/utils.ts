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
import moment from 'moment';
import 'moment/locale/de';
import type { I18n } from '../../shared/i18n';
import type { Locale } from '../../shared/types';

export function sortByProperty<T extends Record<string, unknown>>(list: T[], property: string): T[] {
    return list.slice().sort((a, b) => {
        const av = a[property] as string | number | undefined;
        const bv = b[property] as string | number | undefined;
        if (av === bv) {
            return 0;
        }
        if (av === undefined || av === null) {
            return 1;
        }
        if (bv === undefined || bv === null) {
            return -1;
        }
        return av < bv ? -1 : 1;
    });
}

export function getItemBy<T extends Record<string, unknown>>(list: T[] | undefined, property: string, value: unknown): T | undefined {
    if (!Array.isArray(list)) {
        return undefined;
    }
    return list.find((item) => item[property] === value);
}

export function removeByProperty<T extends Record<string, unknown>>(list: T[], item: T, property: string): T[] {
    return list.filter((entry) => entry[property] !== item[property]);
}

export function contains(list: unknown[] | undefined, value: unknown): boolean {
    return Array.isArray(list) && list.indexOf(value) > -1;
}

export function ipv4ToNumber(ip: string): number {
    const parts = ip.split('.').map((part) => parseInt(part, 10));
    return ((parts[0] || 0) * 256 * 256 * 256) + ((parts[1] || 0) * 256 * 256) +
        ((parts[2] || 0) * 256) + (parts[3] || 0);
}

export function isIpv4Address(value: string): boolean {
    if (!/^\d{1,3}(\.\d{1,3}){3}$/.test(value)) {
        return false;
    }
    return value.split('.').every((part) => {
        const num = parseInt(part, 10);
        return num >= 0 && num <= 255;
    });
}

export function isIpv6Address(value: string): boolean {
    return /^[0-9a-fA-F:]+$/.test(value) && value.includes(':') && value.length <= 39;
}

function parseIpv6Groups(ip: string): number[] | undefined {
    let value = ip.trim().toLowerCase();
    const zoneIndex = value.indexOf('%');
    if (zoneIndex >= 0) {
        value = value.slice(0, zoneIndex);
    }
    if (!value.includes(':') || !/^[0-9a-f:.]+$/.test(value)) {
        return undefined;
    }
    const halves = value.split('::');
    if (halves.length > 2) {
        return undefined;
    }
    const parsePart = (part: string): number[] | undefined => {
        if (part === '') {
            return [];
        }
        const groups: number[] = [];
        const tokens = part.split(':');
        for (let i = 0; i < tokens.length; i++) {
            const token = tokens[i];
            if (token.includes('.')) {
                if (!isIpv4Address(token)) {
                    return undefined;
                }
                const octets = token.split('.').map((item) => parseInt(item, 10));
                groups.push((octets[0] << 8) | octets[1], (octets[2] << 8) | octets[3]);
            } else {
                if (!/^[0-9a-f]{1,4}$/.test(token)) {
                    return undefined;
                }
                groups.push(parseInt(token, 16));
            }
        }
        return groups;
    };
    const head = parsePart(halves[0]);
    if (!head) {
        return undefined;
    }
    if (halves.length === 1) {
        return head.length === 8 ? head : undefined;
    }
    const tail = parsePart(halves[1]);
    if (!tail || head.length + tail.length >= 8) {
        return undefined;
    }
    const zeros = new Array(8 - head.length - tail.length).fill(0);
    return head.concat(zeros, tail);
}

export function ipv6ToBigInt(ip: string): bigint | undefined {
    const groups = parseIpv6Groups(ip);
    if (!groups) {
        return undefined;
    }
    return groups.reduce((value, group) => (value << 16n) + BigInt(group), 0n);
}

export function ipAddressSortKey(ip: string): string {
    const value = String(ip || '').trim();
    if (!value) {
        return '';
    }
    if (isIpv4Address(value)) {
        return '0:' + value.split('.').map((part) => part.padStart(3, '0')).join('.');
    }
    const v6 = ipv6ToBigInt(value);
    if (v6 !== undefined) {
        return '1:' + v6.toString(16).padStart(32, '0');
    }
    return '2:' + value.toLowerCase();
}

export function sortIpAddresses(addresses: string[]): string[] {
    return addresses.slice().sort((a, b) => {
        const aV6 = a.includes(':');
        const bV6 = b.includes(':');
        if (aV6 !== bV6) {
            return aV6 ? 1 : -1;
        }
        if (!aV6) {
            return ipv4ToNumber(a) - ipv4ToNumber(b);
        }
        const aNum = ipv6ToBigInt(a);
        const bNum = ipv6ToBigInt(b);
        if (aNum !== undefined && bNum !== undefined) {
            return aNum < bNum ? -1 : aNum > bNum ? 1 : 0;
        }
        return a.localeCompare(b);
    });
}

export function sortingKeyIpAddress(ip: string): number {
    if (!ip) {
        return 0;
    }
    if (ip.includes(':')) {
        return Number.MAX_SAFE_INTEGER;
    }
    return ipv4ToNumber(ip);
}

export function formatLocaleDate(value: unknown, formatKeyOrFormat: string, i18n: I18n): string {
    if (value === undefined || value === null || value === '') {
        return '';
    }
    const format = i18n.has(formatKeyOrFormat) ? i18n.t(formatKeyOrFormat) : formatKeyOrFormat;
    const parsed = moment(value as string | number | Date);
    if (!parsed.isValid()) {
        return '';
    }
    return parsed.locale(i18n.locale.value as Locale).format(format);
}

export function formatRelativeTimestamp(timestampSeconds: number, locale: Locale): string {
    if (!timestampSeconds || timestampSeconds <= 0) {
        return '-';
    }
    return moment.unix(timestampSeconds).locale(locale).fromNow();
}

export function calculateAge(birthday: number | undefined | null): number | undefined {
    if (birthday === undefined || birthday === null) {
        return undefined;
    }
    const today = new Date();
    const birth = new Date(birthday);
    let age = today.getFullYear() - birth.getFullYear();
    const monthDiff = today.getMonth() - birth.getMonth();
    if (monthDiff < 0 || (monthDiff === 0 && today.getDate() < birth.getDate())) {
        age--;
    }
    return age;
}

export function displayHours(minutes: number): number {
    return Math.floor(minutes / 60);
}

export function displayMinutes(minutes: number): number {
    return minutes % 60;
}

export function formatDuration(minutes: number, i18n: I18n): string {
    const hours = displayHours(minutes);
    const mins = displayMinutes(minutes);
    if (hours > 0 && mins > 0) {
        return i18n.t('ADMINCONSOLE.USERS.DETAILS.PROFILE.USAGE_RESTRICTIONS_HOURS_MINUTES',
            { hours, minutes: mins });
    }
    if (hours > 0) {
        return i18n.t('ADMINCONSOLE.USERS.DETAILS.PROFILE.USAGE_RESTRICTIONS_HOURS', { hours });
    }
    if (mins > 0) {
        return i18n.t('ADMINCONSOLE.USERS.DETAILS.PROFILE.USAGE_RESTRICTIONS_MINUTES', { minutes: mins });
    }
    return i18n.t('ADMINCONSOLE.USERS.DETAILS.PROFILE.USAGE_RESTRICTIONS_NO_TIME');
}

export function getContingentDayTranslationKey(onDay: number): string {
    return 'SHARED.PARENTAL_CONTROL.ACCESS_CONTINGENTS.PARENTAL_CONTROL_DAY_' + onDay;
}

export function getContingentDisplayTime(minutesFromMidnight: number, locale: string): string {
    let hours = Math.floor(minutesFromMidnight / 60);
    const minutes = minutesFromMidnight % 60;
    const zeroMinutes = minutes < 10 ? '0' : '';
    let ampm = '';
    if (locale === 'en') {
        if (hours <= 11) {
            ampm = ' am';
        } else if (hours === 12) {
            ampm = ' pm';
        } else if (hours <= 23) {
            hours -= 12;
            ampm = ' pm';
        } else {
            hours -= 12;
            ampm = ' am';
        }
    }
    return hours + ':' + zeroMinutes + minutes + ampm;
}

export function passwordQuality(password: string): { score: number; labelKey: string } {
    let score = 0;
    if (!password) {
        return { score: 0, labelKey: 'ADMINCONSOLE.DIALOG.PASSWORD.QUALITY.NONE' };
    }
    if (password.length >= 8) {
        score++;
    }
    if (password.length >= 12) {
        score++;
    }
    if (/[a-z]/.test(password) && /[A-Z]/.test(password)) {
        score++;
    }
    if (/\d/.test(password)) {
        score++;
    }
    if (/[^A-Za-z0-9]/.test(password)) {
        score++;
    }
    if (password.length < 4) {
        return { score: 1, labelKey: 'ADMINCONSOLE.DIALOG.PASSWORD.QUALITY.WEAK' };
    }
    if (score >= 5) {
        return { score: 5, labelKey: 'ADMINCONSOLE.DIALOG.PASSWORD.QUALITY.STRONG' };
    }
    if (score >= 3) {
        return { score: 3, labelKey: 'ADMINCONSOLE.DIALOG.PASSWORD.QUALITY.MEDIUM' };
    }
    return { score: 2, labelKey: 'ADMINCONSOLE.DIALOG.PASSWORD.QUALITY.WEAK' };
}

export function getDeviceDisplayName(device: Record<string, any>): string {
    const hasName = typeof device.name === 'string' && device.name !== '';
    if (hasName) {
        return device.name;
    }
    let addresses: string[] = [];
    if (Array.isArray(device.ipAddresses)) {
        addresses = device.ipAddresses.filter((entry: unknown) => typeof entry === 'string' && entry !== '');
    } else if (typeof device.displayIpAddresses === 'string' && device.displayIpAddresses.trim() !== '') {
        addresses = device.displayIpAddresses.split(/\s*,\s*|\s*\n\s*/).filter((entry: string) => entry !== '');
    }
    const address = addresses.length > 0 ? addresses.join(', ') : (device.hardwareAddress || '');
    if (typeof device.vendor === 'string' && device.vendor !== '') {
        return address ? device.vendor + ' (' + address + ')' : device.vendor;
    }
    return address || '';
}
