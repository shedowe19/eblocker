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

const PATH = '/api/dashboard/domain/recorder/';
const CONFIG = { timeoutMs: 3000 };

export type RecordedDomainsResponse = Record<string, {
    count: number;
    blocked?: boolean;
    patternBlocked: number;
    patternPassed: number;
}>;

export class DomainRecorderService {
    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    async getRecordedDomains(deviceId: unknown): Promise<ApiResponse<RecordedDomainsResponse>> {
        try {
            return await this.api.get<RecordedDomainsResponse>(PATH + deviceId, CONFIG);
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting recorded domains from the eBlocker failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async resetRecording(deviceId: unknown): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.delete<unknown>(PATH + deviceId, CONFIG);
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Resetting recording failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }
}
