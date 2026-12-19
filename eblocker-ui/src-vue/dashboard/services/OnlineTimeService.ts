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
import type { UsageAccount } from '../types';
import { DataCache } from './DataCaching';

const CONFIG = { timeoutMs: 3000 };

export class OnlineTimeService {
    private readonly cache = new DataCache();
    private syncTimer: ReturnType<typeof setInterval> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getRemainingTime(reload?: boolean): Promise<ApiResponse<UsageAccount>> {
        return this.cache.load(reload, () => this.api.get<UsageAccount>('/api/parentalcontrol/usage'), (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting remaining time failed with status ' + status + ' - ' + String(data));
        });
    }

    async getRemainingTimeById(id: unknown): Promise<ApiResponse<UsageAccount>> {
        try {
            return await this.api.get<UsageAccount>('/api/parentalcontrol/usage/' + id);
        } catch (error) {
            this.logger.error('Failed to get remaining time for user id ' + id);
            throw error;
        }
    }

    async stopUsingRemainingTime(): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.delete<unknown>('/api/parentalcontrol/usage', CONFIG);
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Setting remaining time failed with status ' + status + ' - ' + String(data));
            throw error;
        }
    }

    async startUsingRemainingTime(): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.post<unknown>('/api/parentalcontrol/usage', {}, CONFIG);
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Setting remaining time failed with status ' + status + ' - ' + String(data));
            throw error;
        }
    }

    start(interval?: number): void {
        if (this.syncTimer === undefined && typeof interval === 'number') {
            this.syncTimer = setInterval(() => {
                void this.getRemainingTime(true).catch(() => undefined);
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
