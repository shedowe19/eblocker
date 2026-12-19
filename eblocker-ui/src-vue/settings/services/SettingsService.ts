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
import type { I18n } from '../../shared/i18n';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';
import type { LocaleSettings, SupportedLanguage } from '../types';

const PATH = '/api/adminconsole/settings';

const SUPPORTED_LANGUAGES: SupportedLanguage[] = [
    { id: 'en', name: 'en_US', languageName: 'English', translationKey: 'EN' },
    { id: 'de', name: 'de_DE', languageName: 'Deutsch', translationKey: 'DE' }
];

export class SettingsService {
    private localeValue: LocaleSettings = {
        name: 'Deutsch',
        country: 'DE',
        language: 'de',
        timezone: 'Europe/Berlin',
        clock24: true
    };

    constructor(
        private readonly api: AdminApiClient,
        private readonly i18n: I18n,
        private readonly logger: Logger
    ) {}

    getSupportedLanguageList(): SupportedLanguage[] {
        return SUPPORTED_LANGUAGES.map((lang) => ({ ...lang }));
    }

    getLocale(): LocaleSettings {
        return { ...this.localeValue };
    }

    locale(): LocaleSettings {
        return this.getLocale();
    }

    getDefaultLocale(): LocaleSettings {
        return {
            name: 'English',
            country: 'US',
            language: 'en',
            timezone: 'Europe/Berlin',
            clock24: true
        };
    }

    async load(): Promise<LocaleSettings> {
        try {
            const response = await this.api.get<LocaleSettings>(PATH);
            return this.applyLocale(response.data || this.getDefaultLocale());
        } catch (error) {
            this.logger.error('Cannot load settings: ', error);
            // No localStorage fallback: sessions are memory-only. Keep the current/default locale.
            throw error;
        }
    }

    async setLocale(locale: LocaleSettings): Promise<LocaleSettings> {
        const response = await this.api.put<LocaleSettings>(PATH, locale);
        return this.applyLocale(response.data || locale);
    }

    private applyLocale(locale: LocaleSettings): LocaleSettings {
        this.localeValue = { ...locale };
        this.i18n.setLanguage(this.localeValue.language);
        this.updateDocumentTitle();
        this.logger.info('Settings loaded ', this.localeValue);
        return this.getLocale();
    }

    updateDocumentTitle(): void {
        if (typeof document !== 'undefined') {
            document.title = this.i18n.t('ADMINCONSOLE.TITLE');
        }
    }
}
