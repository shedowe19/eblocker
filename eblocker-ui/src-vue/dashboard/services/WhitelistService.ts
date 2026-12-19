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
import type { ApiClient, ApiResponse } from '../../shared/api/http';
import type { Logger } from '../logger';
import type { WhitelistConfig, WhitelistEntry } from '../types';
import { DataCache } from './DataCaching';

type WhitelistMap = Record<string, { ads?: boolean; trackers?: boolean }>;

export class WhitelistService {
    private readonly whitelistCache = new DataCache();
    private readonly configCache = new DataCache();
    private syncTimer: ReturnType<typeof setInterval> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getWhitelist(reload?: boolean): Promise<ApiResponse<WhitelistMap>> {
        return this.whitelistCache.load(reload, () => this.api.get<WhitelistMap>('/summary/whitelist/all'), (error) => {
            this.logger.error('Failed to call getWhitelist: ', error);
        });
    }

    async setWhitelist(whitelist: unknown): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.put<unknown>('/summary/whitelist/all', whitelist);
        } catch (error) {
            this.logger.error('Error while updating whitelist: ', error);
            throw error;
        }
    }

    async updateWhitelistEntry(entry: WhitelistEntry | { domain: string; ads?: boolean; trackers?: boolean }): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.put<unknown>('/summary/whitelist/update', entry);
        } catch (error) {
            this.logger.error('Error while updating entry: ', error);
            throw error;
        }
    }

    async updateWhitelistConfig(config: WhitelistConfig): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.put<unknown>('/summary/whitelist/config', config);
        } catch (error) {
            this.logger.error('Error while updating config: ', error);
            throw error;
        }
    }

    getWhitelistConfig(reload?: boolean): Promise<ApiResponse<WhitelistConfig>> {
        return this.configCache.load(reload, () => this.api.get<WhitelistConfig>('/summary/whitelist/config'), (error) => {
            this.logger.error('Error while loading config: ', error);
        });
    }

    start(interval?: number): void {
        if (this.syncTimer === undefined && typeof interval === 'number') {
            this.syncTimer = setInterval(() => {
                void this.getWhitelist(true).catch(() => undefined);
                void this.getWhitelistConfig(true).catch(() => undefined);
            }, interval);
        } else if (typeof interval !== 'number') {
            this.logger.warn('Cannot start synch timer with interval ', interval);
        }
    }

    stop(): void {
        if (this.syncTimer !== undefined) {
            clearInterval(this.syncTimer);
            this.syncTimer = undefined;
        }
    }
}
