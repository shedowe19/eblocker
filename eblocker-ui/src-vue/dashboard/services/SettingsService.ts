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
import { ref, type Ref } from 'vue';
import { ApiError, type ApiClient } from '../../shared/api/http';
import type { I18n } from '../../shared/i18n';
import type { Logger } from '../logger';
import type { DashboardSettings } from '../types';

export function defaultLocale(): DashboardSettings {
    return {
        name: 'English',
        country: 'US',
        language: 'en',
        timezone: 'Europe/Berlin',
        clock24: true
    };
}

export class SettingsService {
    private readonly localeRef: Ref<DashboardSettings> = ref(defaultLocale());
    private headerKind: 'main' | 'blocker' | 'redirect' = 'main';

    constructor(
        private readonly api: ApiClient,
        private readonly i18n: I18n,
        private readonly logger: Logger
    ) {}

    locale(): DashboardSettings {
        return this.localeRef.value;
    }

    async load(): Promise<DashboardSettings> {
        try {
            const response = await this.api.get<DashboardSettings>('/api/settings');
            this.applyLocale(response.data && typeof response.data === 'object' ? response.data : {});
            this.logger.info('Settings loaded ', this.localeRef.value);
            return this.localeRef.value;
        } catch (error) {
            this.logger.error('Cannot load settings: ', error);
            throw error;
        }
    }

    async setLocale(locale: DashboardSettings): Promise<DashboardSettings> {
        try {
            const response = await this.api.put<DashboardSettings>('/api/settings', locale);
            this.applyLocale(response.data && typeof response.data === 'object' ? response.data : locale);
            return this.localeRef.value;
        } catch (error) {
            this.logger.error('Cannot save settings: ', error);
            this.updateTitle();
            throw error;
        }
    }

    getDefaultLocale(): DashboardSettings {
        return defaultLocale();
    }

    setHeaderTitle(kind?: 'main' | 'blocker' | 'redirect'): void {
        if (kind) {
            this.headerKind = kind;
        }
        this.updateTitle();
    }

    private updateTitle(): void {
        const key = this.headerKind === 'redirect'
            ? 'APP.HEADER.TITLE_REDIRECT'
            : this.headerKind === 'blocker'
                ? 'APP.HEADER.TITLE_BLOCKER'
                : 'APP.HEADER.TITLE';
        if (typeof document !== 'undefined') {
            document.title = this.i18n.t(key);
        }
    }

    private applyLocale(value: DashboardSettings): void {
        const merged: DashboardSettings = {
            ...defaultLocale(),
            ...value,
            language: typeof value.language === 'string' ? value.language : 'en'
        };
        this.localeRef.value = merged;
        this.i18n.setLanguage(merged.language);
        this.updateTitle();
    }
}

export { ApiError };
