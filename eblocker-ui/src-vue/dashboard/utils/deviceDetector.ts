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

export interface DeviceDetectorInfo {
    os: string;
    browser: string;
}

export function detectDevice(
    userAgent?: string,
    platform?: string,
    maxTouchPoints?: number
): DeviceDetectorInfo {
    const ua = userAgent !== undefined
        ? userAgent
        : (typeof navigator !== 'undefined' ? navigator.userAgent || '' : '');
    const plat = platform !== undefined
        ? platform
        : (typeof navigator !== 'undefined' ? navigator.platform || '' : '');
    const touchPoints = maxTouchPoints !== undefined
        ? maxTouchPoints
        : (typeof navigator !== 'undefined' ? navigator.maxTouchPoints || 0 : 0);

    let os = 'other';
    if (/Windows Phone|IEMobile|Windows Mobile/i.test(ua)) {
        os = 'windows-phone';
    } else if (/iPad|iPhone|iPod/i.test(ua) ||
        (plat === 'MacIntel' && touchPoints > 2)) {
        os = 'ios';
    } else if (/Android/i.test(ua)) {
        os = 'android';
    } else if (/Mac OS X|Macintosh/i.test(ua) || plat.indexOf('Mac') === 0) {
        os = 'mac';
    } else if (/Windows/i.test(ua) || plat.indexOf('Win') === 0) {
        os = 'windows';
    } else if (/Linux/i.test(ua) || plat.indexOf('Linux') === 0) {
        os = 'linux';
    }

    let browser = 'other';
    if (/Firefox\//i.test(ua) || /FxiOS\//i.test(ua)) {
        browser = 'firefox';
    } else if (/Edg\//i.test(ua) || /Edge\//i.test(ua)) {
        browser = 'edge';
    } else if (/OPR\//i.test(ua) || /Opera/i.test(ua)) {
        browser = 'opera';
    } else if (/Chrome\//i.test(ua) || /CriOS\//i.test(ua)) {
        browser = 'chrome';
    } else if (/Safari\//i.test(ua)) {
        browser = 'safari';
    } else if (/MSIE|Trident/i.test(ua)) {
        browser = 'ie';
    }

    return { os, browser };
}

export function isIpad(maxTouchPoints?: number, platform?: string): boolean {
    const touchPoints = maxTouchPoints !== undefined
        ? maxTouchPoints
        : (typeof navigator !== 'undefined' ? navigator.maxTouchPoints || 0 : 0);
    const plat = platform !== undefined
        ? platform
        : (typeof navigator !== 'undefined' ? navigator.platform || '' : '');
    return touchPoints > 2 && /MacIntel/.test(plat);
}
