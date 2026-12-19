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
import type { IconSettings } from '../types';

export class IconService {
    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    async getSettings(): Promise<IconSettings> {
        try {
            const response = await this.api.get<IconSettings>('/api/device/icon');
            return response.data || {};
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting icon settings failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async setSettings(settings: IconSettings): Promise<IconSettings> {
        try {
            const response = await this.api.post<IconSettings>('/api/device/icon', settings);
            return response.data || {};
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Setting icon settings failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async resetSettings(): Promise<IconSettings> {
        try {
            const response = await this.api.delete<IconSettings>('/api/device/icon');
            return response.data || {};
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Resetting icon settings failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }
}

export type { ApiResponse };
