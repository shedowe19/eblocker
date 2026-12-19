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
import { ApiError, type ApiClient } from '../../shared/api/http';
import type { Logger } from '../logger';
import type { BlockedDomainsStatistic, StatisticsResponse, TotalStatisticsResponse } from '../types';

export class FilterStatisticsService {
    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    async getStatistics(deviceId: unknown, numberOfBins: number, binSizeMinutes: number): Promise<StatisticsResponse> {
        try {
            const response = await this.api.get<StatisticsResponse>(
                '/api/filter/stats/device/' + deviceId +
                '?numberOfBins=' + encodeURIComponent(String(numberOfBins)) +
                '&binSizeMinutes=' + encodeURIComponent(String(binSizeMinutes))
            );
            return response.data;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting filter statistics failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async getTotalStatistics(): Promise<TotalStatisticsResponse> {
        try {
            const response = await this.api.get<TotalStatisticsResponse>('/api/filter/totalStats');
            return response.data;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting filter total statistics failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async getFilterNames(): Promise<unknown> {
        try {
            const response = await this.api.get<unknown>('/filterlists');
            return response.data;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting filter list names failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async getBlockedDomainsStatistic(deviceId: unknown): Promise<BlockedDomainsStatistic> {
        try {
            const response = await this.api.get<BlockedDomainsStatistic>('/api/filter/blockeddomains/' + deviceId);
            return response.data;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting stats for blocked domains failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async resetBlockedDomainsStatistic(deviceId: unknown): Promise<BlockedDomainsStatistic> {
        try {
            const response = await this.api.delete<BlockedDomainsStatistic>('/api/filter/blockeddomains/' + deviceId);
            return response.data;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Resetting stats for blocked domains failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }
}
