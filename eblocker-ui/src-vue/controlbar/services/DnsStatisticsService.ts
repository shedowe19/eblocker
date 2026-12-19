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
import type { DnsStatisticBin, DnsStatistics } from '../types';

const PATH = '/api/controlbar/stats/filter';

export class DnsStatisticsService {
    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    async getStatistics(numberOfBins: number, binSizeMinutes: number, type: string): Promise<DnsStatistics> {
        const query = 'numberOfBins=' + encodeURIComponent(String(numberOfBins)) +
            '&binSizeMinutes=' + encodeURIComponent(String(binSizeMinutes)) +
            '&type=' + encodeURIComponent(type);
        try {
            const response = await this.api.get<DnsStatistics>(PATH + '?' + query);
            return response.data;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting filter statistics failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    getBlockedInLastMinutes(bins: DnsStatisticBin[], minutes: number, listType: string): number {
        const until = bins.length - minutes;
        let blocked = 0;
        for (let i = bins.length - 1; i >= until && i >= 0; i--) {
            const reasons = bins[i].blockedQueriesByReason;
            if (reasons && Object.prototype.hasOwnProperty.call(reasons, listType)) {
                blocked = blocked + reasons[listType];
            }
        }
        return blocked;
    }
}
