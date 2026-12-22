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
import type { ApiResponse } from '../../shared/api/http';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';

export const HTTPS_SHIELD_MODES = ['OFF', 'STANDARD', 'STRICT'] as const;
export type HttpsShieldMode = (typeof HTTPS_SHIELD_MODES)[number];

export const HTTPS_SHIELD_CONTENT_BLOCKER_PATH = '/api/adminconsole/https-shield/content-blocker';
export const HTTPS_SHIELD_MEDIA_ADBLOCK_PATH = '/api/adminconsole/https-shield/media-adblock';
export const HTTPS_SHIELD_DOWNLOAD_PROTECTION_PATH = '/api/adminconsole/https-shield/download-protection';

export function normalizeHttpsShieldMode(value: unknown): HttpsShieldMode {
    if (typeof value === 'string') {
        const upper = value.trim().toUpperCase();
        if ((HTTPS_SHIELD_MODES as readonly string[]).includes(upper)) {
            return upper as HttpsShieldMode;
        }
    }
    return 'OFF';
}

export class HttpsShieldService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    getContentBlockerMode(): Promise<HttpsShieldMode> {
        return this.api.get<{ mode?: string }>(HTTPS_SHIELD_CONTENT_BLOCKER_PATH).then((response) => {
            return normalizeHttpsShieldMode(response.data ? response.data.mode : undefined);
        }).catch((error) => {
            this.logger.error('Error loading HTTPS shield content blocker mode', error);
            throw error;
        });
    }

    setContentBlockerMode(mode: HttpsShieldMode): Promise<HttpsShieldMode> {
        const normalized = normalizeHttpsShieldMode(mode);
        return this.api.put<{ mode?: string }>(HTTPS_SHIELD_CONTENT_BLOCKER_PATH, { mode: normalized })
            .then((response: ApiResponse<{ mode?: string }>) => {
                return normalizeHttpsShieldMode(response.data && response.data.mode !== undefined
                    ? response.data.mode
                    : normalized);
            })
            .catch((error) => {
                this.logger.error('Error saving HTTPS shield content blocker mode', error);
                throw error;
            });
    }

    getMediaAdblockEnabled(): Promise<boolean> {
        return this.api.get<{ enabled?: boolean }>(HTTPS_SHIELD_MEDIA_ADBLOCK_PATH).then((response) => {
            return response.data ? response.data.enabled === true : false;
        }).catch((error) => {
            this.logger.error('Error loading HTTPS shield media adblock setting', error);
            throw error;
        });
    }

    setMediaAdblockEnabled(enabled: boolean): Promise<boolean> {
        return this.api.put<{ enabled?: boolean }>(HTTPS_SHIELD_MEDIA_ADBLOCK_PATH, { enabled: enabled === true })
            .then((response) => {
                return response.data && typeof response.data.enabled === 'boolean'
                    ? response.data.enabled
                    : enabled === true;
            })
            .catch((error) => {
                this.logger.error('Error saving HTTPS shield media adblock setting', error);
                throw error;
            });
    }

    getDownloadProtectionMode(): Promise<HttpsShieldMode> {
        return this.api.get<{ mode?: string }>(HTTPS_SHIELD_DOWNLOAD_PROTECTION_PATH).then((response) => {
            return normalizeHttpsShieldMode(response.data ? response.data.mode : undefined);
        }).catch((error) => {
            this.logger.error('Error loading HTTPS shield download protection mode', error);
            throw error;
        });
    }

    setDownloadProtectionMode(mode: HttpsShieldMode): Promise<HttpsShieldMode> {
        const normalized = normalizeHttpsShieldMode(mode);
        return this.api.put<{ mode?: string }>(HTTPS_SHIELD_DOWNLOAD_PROTECTION_PATH, { mode: normalized })
            .then((response) => {
                return normalizeHttpsShieldMode(response.data && response.data.mode !== undefined
                    ? response.data.mode
                    : normalized);
            })
            .catch((error) => {
                this.logger.error('Error saving HTTPS shield download protection mode', error);
                throw error;
            });
    }
}
