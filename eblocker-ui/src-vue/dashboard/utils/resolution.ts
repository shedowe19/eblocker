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
export type ScreenSize = 'xs' | 'sm' | 'mdsm' | 'md' | 'lg';

export function getScreenSize(innerWidth?: number): ScreenSize {
    const width = innerWidth !== undefined
        ? innerWidth
        : (typeof window !== 'undefined' ? window.innerWidth : 1024);
    if (width < 550) {
        return 'xs';
    }
    if (width < 680) {
        return 'sm';
    }
    if (width < 960) {
        return 'mdsm';
    }
    if (width < 1280) {
        return 'md';
    }
    return 'lg';
}

export function isOneColumnSize(size: ScreenSize): boolean {
    return size === 'xs' || size === 'sm' || size === 'mdsm';
}
