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
import type { ApiClient } from '../../shared/api/http';
import { DEFAULT_SETTINGS } from '../constants';
import type { Logger } from '../logger';
import type { ControlbarSettings } from '../types';

export class SettingsService {
    private localeData: ControlbarSettings = { ...DEFAULT_SETTINGS };

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    locale(): ControlbarSettings {
        return this.localeData;
    }

    async load(): Promise<ControlbarSettings> {
        try {
            const response = await this.api.get<ControlbarSettings>('/api/settings');
            this.localeData = response.data || {};
            this.logger.info('Settings loaded ', this.localeData);
            return this.localeData;
        } catch (error) {
            this.logger.error('Cannot load settings: ', error);
            throw error;
        }
    }
}
