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
import { describe, expect, it } from 'vitest';
import {
    adviceMessages,
    createI18n,
    deepMerge,
    formatMessage,
    normalizeLocale,
    setupMessages,
    translateMessage
} from '../shared/i18n';
import { formatDate } from '../shared/utils/dates';

describe('translator', () => {
    it('translates simple keys and falls back to English', () => {
        expect(translateMessage(setupMessages, 'en', 'APP.HEADER.TITLE')).toBe('eBlocker Setup');
        expect(translateMessage(setupMessages, 'de', 'APP.HEADER.TITLE')).toBe('eBlocker Setup');
        expect(translateMessage(adviceMessages, 'de', 'ADVICE.ACTION.OK')).toBe('Weiter');
        expect(translateMessage(adviceMessages, 'de', 'ADVICE.NOTIFICATION.UPDATE_ERROR'))
            .toBe('Es ist ein Fehler aufgetreten.');
        expect(translateMessage(adviceMessages, 'en', 'ADVICE.NOTIFICATION.UPDATE_ERROR'))
            .toBe('An error occurred.');
        expect(translateMessage(setupMessages, 'en', 'SHARED.LOGIN.CARD.TITLE')).toBe('Log in');
    });

    it('returns the key for unknown translations', () => {
        expect(translateMessage(setupMessages, 'en', 'DOES.NOT.EXIST')).toBe('DOES.NOT.EXIST');
    });

    it('formats MessageFormat select blocks for countdown labels in English and German', () => {
        const key = 'GENERAL.COUNTDOWN.LABEL';
        expect(translateMessage(adviceMessages, 'en', key, { sec: 15 }))
            .toBe('This dialog will automatically close in 15 seconds');
        expect(translateMessage(adviceMessages, 'en', key, { sec: 1 }))
            .toBe('This dialog will automatically close in one second');
        expect(translateMessage(adviceMessages, 'en', key, { sec: 0 }))
            .toBe('This dialog will automatically close now');
        expect(translateMessage(adviceMessages, 'de', key, { sec: 15 }))
            .toBe('Dieses Fenster wird in 15 Sekunden automatisch geschlossen');
        expect(translateMessage(adviceMessages, 'de', key, { sec: 1 }))
            .toBe('Dieses Fenster wird in einer Sekunde automatisch geschlossen');
        expect(translateMessage(adviceMessages, 'de', key, { sec: 0 }))
            .toBe('Dieses Fenster wird jetzt automatisch geschlossen');
    });

    it('formats select blocks from the shared bundle', () => {
        expect(translateMessage(setupMessages, 'en', 'SHARED.LOGIN.CARD.ACTION.SUBMIT_COUNTDOWN', { sec: 2 }))
            .toBe('Please wait 2 seconds');
        expect(translateMessage(setupMessages, 'de', 'SHARED.LOGIN.CARD.ACTION.SUBMIT_COUNTDOWN', { sec: 2 }))
            .toBe('Bitte 2 Sekunden warten');
    });

    it('formats double-brace and single-brace parameters', () => {
        expect(formatMessage('Your license expires in {{ days }} days on {{ displayDate }}.', {
            days: 12,
            displayDate: 'Dec 18, 2026'
        })).toBe('Your license expires in 12 days on Dec 18, 2026.');
        expect(formatMessage('Device {name} not assigned', { name: 'Tablet' }))
            .toBe('Device Tablet not assigned');
        expect(formatMessage('Value: {{ missing }}')).toBe('Value: {{ missing }}');
    });

    it('supports nested parameters inside select branches', () => {
        expect(formatMessage('{sec, select, 1{in {sec} second} other{in {{ sec }} seconds}}', { sec: 1 }))
            .toBe('in 1 second');
        expect(formatMessage('{sec, select, 1{in {sec} second} other{in {{ sec }} seconds}}', { sec: 4 }))
            .toBe('in 4 seconds');
        expect(formatMessage('{sec, select, 0{now} other{later}}', { sec: 9 })).toBe('later');
    });

    it('supports printf-style placeholders used in legacy locales', () => {
        expect(translateMessage(adviceMessages, 'en', 'ADVICE.NOTIFICATION.UPDATE_HINT', {})).toBe(
            'This notice will be shown every time on this device'
        );
    });

    it('normalizes languages and merges bundles', () => {
        expect(normalizeLocale('de')).toBe('de');
        expect(normalizeLocale('de-DE')).toBe('de');
        expect(normalizeLocale('en-US')).toBe('en');
        expect(normalizeLocale('fr')).toBe('en');
        expect(normalizeLocale(undefined)).toBe('en');

        const merged = deepMerge({ a: { b: 'base', c: 'keep' } }, { a: { b: 'override' }, d: 'new' });
        expect(merged).toEqual({ a: { b: 'override', c: 'keep' }, d: 'new' });
    });

    it('creates reactive i18n instances that switch language', () => {
        const i18n = createI18n(adviceMessages, 'en');
        expect(i18n.locale.value).toBe('en');
        expect(i18n.t('ADVICE.ACTION.OK')).toBe('Continue');
        i18n.setLanguage('de-DE');
        expect(i18n.locale.value).toBe('de');
        expect(i18n.t('ADVICE.ACTION.OK')).toBe('Weiter');
        expect(i18n.has('ADVICE.ACTION.OK')).toBe(true);
        expect(i18n.has('ADVICE.MISSING')).toBe(false);
    });

    it('formats dates with moment tokens and locale', () => {
        const date = new Date(2026, 11, 18, 12, 0, 0);
        expect(formatDate(date, 'MMM D, YYYY', 'en')).toBe('Dec 18, 2026');
        expect(formatDate(date, 'MMM Do, YYYY', 'en')).toBe('Dec 18th, 2026');
        expect(formatDate(date, 'D. MMM YYYY', 'de')).toBe('18. Dez. 2026');
        expect(formatDate(undefined, 'MMM D, YYYY', 'en')).toBe('');
        expect(formatDate('not-a-date', 'MMM D, YYYY', 'en')).toBe('');
    });
});
