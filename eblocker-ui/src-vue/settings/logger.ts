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
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */

export interface Logger {
    debug(...args: unknown[]): void;
    info(...args: unknown[]): void;
    warn(...args: unknown[]): void;
    error(...args: unknown[]): void;
}

export function createLogger(prefix: string = 'eBlocker settings'): Logger {
    return {
        debug(...args: unknown[]): void {
            // Debug logging is kept quiet in production; tests can spy on console.
            if (typeof console !== 'undefined' && console.debug) {
                console.debug(prefix + ':', ...args);
            }
        },
        info(...args: unknown[]): void {
            if (typeof console !== 'undefined' && console.info) {
                console.info(prefix + ':', ...args);
            }
        },
        warn(...args: unknown[]): void {
            if (typeof console !== 'undefined' && console.warn) {
                console.warn(prefix + ':', ...args);
            }
        },
        error(...args: unknown[]): void {
            if (typeof console !== 'undefined' && console.error) {
                console.error(prefix + ':', ...args);
            }
        }
    };
}
