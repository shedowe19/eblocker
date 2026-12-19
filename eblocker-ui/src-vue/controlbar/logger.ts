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

export interface Logger {
    error(message: string, data?: unknown): void;
    warning(message: string, data?: unknown): void;
    warn(message: string, data?: unknown): void;
    info(message: string, data?: unknown): void;
    debug(message: string, data?: unknown): void;
    success(message: string, data?: unknown): void;
}

/*
 * Mirrors src/shared/services/logger/logger.service.js: only errors and
 * warnings are written to the console, info/debug are intentionally quiet.
 */
export function createLogger(): Logger {
    const error = (message: string, data?: unknown): void => {
        if (data !== undefined) {
            console.error('Error: ' + message, data);
        } else {
            console.error('Error: ' + message, '');
        }
    };
    const warning = (message: string, data?: unknown): void => {
        if (data !== undefined) {
            console.warn('Warning: ' + message, data);
        } else {
            console.warn('Warning: ' + message, '');
        }
    };
    return {
        error,
        warning,
        warn: warning,
        info: () => undefined,
        debug: () => undefined,
        success: (message: string, data?: unknown): void => {
            if (data !== undefined) {
                console.info('Success: ' + message, data);
            } else {
                console.info('Success: ' + message, '');
            }
        }
    };
}
