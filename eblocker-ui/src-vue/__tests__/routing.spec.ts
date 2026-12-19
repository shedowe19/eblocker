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
import { parseAdviceHash, parseSetupHash } from '../shared/routing/hash';
import { determineLicensePhase, determineValidDays } from '../advice/services/reminderUtils';

describe('setup hash routes', () => {
    it('parses the root and language routes', () => {
        expect(parseSetupHash('')).toEqual({ name: 'main' });
        expect(parseSetupHash('#')).toEqual({ name: 'main' });
        expect(parseSetupHash('#!/')).toEqual({ name: 'main' });
        expect(parseSetupHash('#!')).toEqual({ name: 'main' });
        expect(parseSetupHash('#!/de')).toEqual({ name: 'main', lang: 'de' });
        expect(parseSetupHash('#!/en/')).toEqual({ name: 'main', lang: 'en' });
        expect(parseSetupHash('#!//de')).toEqual({ name: 'main', lang: 'de' });
        expect(parseSetupHash('#!/de?foo=bar')).toEqual({ name: 'main', lang: 'de' });
    });

    it('parses the expired route', () => {
        expect(parseSetupHash('#!/expired')).toEqual({ name: 'expired' });
        expect(parseSetupHash('#!/expired/')).toEqual({ name: 'expired' });
    });

    it('falls back to the main route for unknown nested paths', () => {
        expect(parseSetupHash('#!/unknown/path')).toEqual({ name: 'main' });
        expect(parseSetupHash('#/some/path')).toEqual({ name: 'main' });
    });
});

describe('advice hash routes', () => {
    it('parses welcome and reminder routes with decoded page context id', () => {
        expect(parseAdviceHash('#!/welcome/context-123')).toEqual({
            view: 'welcome',
            pageContextId: 'context-123'
        });
        expect(parseAdviceHash('#!/reminder/context%2042')).toEqual({
            view: 'reminder',
            pageContextId: 'context 42'
        });
        expect(parseAdviceHash('#!/welcome/ctx/?x=1')).toEqual({
            view: 'welcome',
            pageContextId: 'ctx'
        });
    });

    it('defaults to welcome for empty or unknown routes', () => {
        expect(parseAdviceHash('')).toEqual({ view: 'welcome' });
        expect(parseAdviceHash('#!/')).toEqual({ view: 'welcome' });
        expect(parseAdviceHash('#!/welcome')).toEqual({ view: 'welcome', pageContextId: undefined });
        expect(parseAdviceHash('#!/reminder')).toEqual({ view: 'reminder', pageContextId: undefined });
        expect(parseAdviceHash('#!/something/else')).toEqual({ view: 'welcome' });
    });
});

describe('reminder license phase calculation', () => {
    it('computes valid days with a fallback of 14', () => {
        const now = new Date(2026, 11, 18, 12, 0, 0).getTime();
        expect(determineValidDays(undefined, now)).toBe(14);
        expect(determineValidDays({}, now)).toBe(14);
        const tenDays = new Date(now + 10 * 86400000);
        expect(determineValidDays({ licenseNotValidAfter: tenDays }, now)).toBe(10);
        const twoDaysAgo = new Date(now - 2 * 86400000);
        expect(determineValidDays({ licenseNotValidAfter: twoDaysAgo }, now)).toBe(-2);
        expect(determineValidDays({ licenseNotValidAfter: new Date('invalid') }, now)).toBe(14);
    });

    it('classifies license phases E0 to E4', () => {
        expect(determineLicensePhase(32)).toBe('E0');
        expect(determineLicensePhase(31)).toBe('E1');
        expect(determineLicensePhase(8)).toBe('E1');
        expect(determineLicensePhase(7)).toBe('E2');
        expect(determineLicensePhase(1)).toBe('E2');
        expect(determineLicensePhase(0)).toBe('E3');
        expect(determineLicensePhase(-89)).toBe('E3');
        expect(determineLicensePhase(-90)).toBe('E4');
        expect(determineLicensePhase(-500)).toBe('E4');
    });
});
