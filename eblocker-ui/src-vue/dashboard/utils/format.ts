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
import type { HourMinuteDuration, LocalTimestamp } from '../types';

export function formatDuration(seconds: number): string {
    const mins = Math.floor((seconds / 60) % 60);
    const secs = Math.floor(seconds % 60);
    const hours = Math.floor(seconds / 3600);
    const mm = (mins < 10 ? '0' : '') + mins;
    const ss = (secs < 10 ? '0' : '') + secs;
    if (hours > 0) {
        return hours + ':' + mm + ':' + ss;
    }
    return mins + ':' + ss;
}

const DOMAIN_REGEX = /^([a-z0-9\-]+\.)+([a-z][a-z0-9\-]*)$/i;

export function isDomain(domain: unknown): boolean {
    return typeof domain === 'string' && DOMAIN_REGEX.test(domain);
}

export function truncateDomain(
    longHost: string | undefined | null,
    max?: number,
    numBefore?: number,
    numAfter?: number
): string {
    const maxNum = max || 200;
    const numOfCharsBefore = numBefore || 100;
    const numOfCharsAfter = numAfter || 100;
    const first = longHost || '';
    if (first.length > maxNum) {
        return first.slice(0, numOfCharsBefore) + '...' +
            first.slice(first.length - numOfCharsAfter, first.length);
    }
    return longHost as string;
}

export function convertToStringWithSeparator(value: number | string | undefined | null, separator: string): string {
    const numAsString = String(value === undefined || value === null ? 0 : value);
    let resultString = '';
    let indexCounter = 0;
    for (let i = numAsString.length - 1; i >= 0; i--) {
        indexCounter++;
        resultString = numAsString[i] + resultString;
        if (indexCounter % 3 === 0) {
            resultString = separator + resultString;
        }
    }
    if (numAsString.length % 3 === 0) {
        // Legacy implementation prepends a separator for multiples of three;
        // keep exact behaviour for parity with the AngularJS filter usage.
        return resultString;
    }
    return resultString;
}

export function formatNumberForDisplay(value: number | string | undefined | null): string {
    return convertToStringWithSeparator(value, '\u2008')
        .replace(/^\u2008/, '')
        .replace(/\u2008$/, '')
        .replace(/^\u2008/, '');
}

export function convertTimeToStringByLanguage(hours: number, minutes: string | number, lang: string): string {
    const padded = (h: number): string => (h < 10 ? '0' : '') + h;
    const minuteString = String(minutes);
    if (lang === 'en') {
        if (hours < 12) {
            return padded(hours) + ':' + minuteString + ' am';
        }
        if (hours > 12 && hours < 24) {
            return padded(hours - 12) + ':' + minuteString + ' pm';
        }
        return '12:' + minuteString + (hours === 12 ? ' pm' : ' am');
    }
    return padded(hours) + ':' + minuteString + ' Uhr';
}

export function formatDateLocal(value: Date | string | number | undefined | null, format: string, lang: string): string {
    if (value === undefined || value === null || value === '') {
        return '';
    }
    const parsed = moment(value as Date | string | number);
    if (!parsed.isValid()) {
        return '';
    }
    return parsed.locale(lang === 'de' ? 'de' : 'en').format(format);
}

export function getCurrentDateLocal(format: string, lang: string): string {
    return moment().locale(lang === 'de' ? 'de' : 'en').format(format);
}

export function formatLocalTimestamp(timestamp: LocalTimestamp): string {
    const hours = String(timestamp.hour).padStart(2, '0');
    const minutes = String(timestamp.minute).padStart(2, '0');
    return hours + ':' + minutes;
}

export function getHourMinuteDurationFromSeconds(seconds: number, roundUp: boolean): HourMinuteDuration {
    const retHours = Math.floor(seconds / 3600);
    const min = roundUp
        ? Math.ceil((seconds % 3600) / 60)
        : Math.floor((seconds % 3600) / 60);
    let retMinutes: string;
    if (min > 9) {
        retMinutes = String(min);
    } else if (min > 0) {
        retMinutes = '0' + min;
    } else {
        retMinutes = '00';
    }
    return { hours: Number.isFinite(retHours) ? retHours : 0, minutes: retMinutes };
}

export function getHourMinuteDurationFromMinutes(minutes: number): HourMinuteDuration {
    const retHours = Math.floor(minutes / 60);
    const min = minutes % 60;
    let retMinutes: string;
    if (min > 9) {
        retMinutes = String(min);
    } else if (min > 0) {
        retMinutes = '0' + min;
    } else {
        retMinutes = '00';
    }
    return { hours: Number.isFinite(retHours) ? retHours : 0, minutes: retMinutes };
}

export function getPaddedHours(hours: number): string {
    return (hours < 10 ? '0' : '') + hours;
}

/*
 * Extract the first embedded iframe URL from server-provided search-engine
 * markup. The legacy AngularJS code used $sce.trustAsHtml here; returning
 * only a validated http(s)/relative src lets Vue render a plain <iframe>
 * without injecting arbitrary HTML.
 */
export function extractSafeIframeUrl(markup: unknown): string | undefined {
    if (typeof markup !== 'string' || markup.length === 0) {
        return undefined;
    }
    let iframe: HTMLIFrameElement | null = null;
    try {
        if (typeof DOMParser !== 'undefined') {
            const doc = new DOMParser().parseFromString(markup, 'text/html');
            iframe = doc.querySelector('iframe');
        }
    } catch (e) {
        iframe = null;
    }
    let src: string | null = iframe ? iframe.getAttribute('src') : null;
    if (!src) {
        const match = /<iframe\b[^>]*\bsrc\s*=\s*["']([^"']+)["']/i.exec(markup);
        src = match ? match[1] : null;
    }
    if (!src) {
        return undefined;
    }
    const trimmed = src.trim();
    if (/^https?:\/\//i.test(trimmed)) {
        try {
            const parsed = new URL(trimmed);
            if (parsed.protocol === 'http:' || parsed.protocol === 'https:') {
                return trimmed;
            }
        } catch (e) {
            return undefined;
        }
    }
    if (trimmed.startsWith('/') && !trimmed.startsWith('//')) {
        return trimmed;
    }
    return undefined;
}
