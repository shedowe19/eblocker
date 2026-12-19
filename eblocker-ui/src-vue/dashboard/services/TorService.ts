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
import { ApiError, type ApiClient, type ApiResponse } from '../../shared/api/http';
import type { Logger } from '../logger';
import type { TorConfig } from '../types';
import { DataCache } from './DataCaching';

const PATH = '/api/dashboard/tor/';

export class TorService {
    private readonly cache = new DataCache();
    private syncTimer: ReturnType<typeof setInterval> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getDeviceConfig(reload?: boolean): Promise<ApiResponse<TorConfig>> {
        return this.cache.load(reload, () => this.api.get<TorConfig>(PATH + 'config'), (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting the Tor config failed with status ' + status + ' - ' + String(data));
        });
    }

    async setDeviceConfig(config: TorConfig): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.put<unknown>(PATH + 'config', config);
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Setting Tor config failed with status ' + status + ' - ' + String(data));
            throw error;
        }
    }

    async getShowWarnings(): Promise<ApiResponse<boolean>> {
        try {
            return await this.api.get<boolean>(PATH + 'device/showwarnings');
        } catch (error) {
            this.logger.error('Unable to get show warnings for Tor activation dialog', error);
            throw error;
        }
    }

    async setShowWarnings(bool: boolean): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.post<unknown>(PATH + 'device/showwarnings', { showWarnings: bool });
        } catch (error) {
            this.logger.error('Unable to set show warnings for Tor activation dialog', error);
            throw error;
        }
    }

    async getNewTorIdentity(): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.put<unknown>(PATH + 'newidentity');
        } catch (error) {
            this.logger.error('Unable to get new Tor identity', error);
            throw error;
        }
    }

    start(interval?: number): void {
        if (this.syncTimer === undefined && typeof interval === 'number') {
            this.syncTimer = setInterval(() => {
                void this.getDeviceConfig(true).catch(() => undefined);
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
