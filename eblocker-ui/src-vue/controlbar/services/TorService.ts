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
import type { TorConfig } from '../types';

export class TorService {
    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getDeviceConfig(): Promise<ApiResponse<TorConfig>> {
        return this.api.get<TorConfig>('/api/tor/config');
    }

    setDeviceConfig(config: TorConfig): Promise<ApiResponse<unknown>> {
        return this.api.put<unknown>('/api/tor/config', config);
    }

    async getShowWarnings(): Promise<ApiResponse<boolean>> {
        try {
            return await this.api.get<boolean>('/api/tor/device/showwarnings');
        } catch (error) {
            this.logger.error('Unable to get show warnings for Tor activation dialog', error);
            throw error;
        }
    }

    async setShowWarnings(bool: boolean): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.post<unknown>('/api/tor/device/showwarnings', { showWarnings: bool });
        } catch (error) {
            this.logger.error('Unable to set show warnings for Tor activation dialog', error);
            throw error;
        }
    }

    async getNewTorIdentity(): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.put<unknown>('/api/tor/newidentity');
        } catch (error) {
            this.logger.error('Unable to get new Tor identity', error);
            throw error;
        }
    }
}
