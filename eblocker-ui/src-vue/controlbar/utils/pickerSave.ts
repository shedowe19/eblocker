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
import { isObject } from '../../shared/utils/post-message';

export interface PickerSaveTexts {
    title: string;
    selectedRule: string;
    matches: string;
    password: string;
    confirmWide: string;
    confirmRule: string;
    check: string;
    apply: string;
    cancel: string;
    choose: string;
    authUnavailable: string;
    wrongSite: string;
    statusCheck: string;
    duplicate: string;
    rechoose: (count: number) => string;
    noMatchesReported: string;
    wide: string;
    valid: string;
    authFailed: string;
    invalid: string;
    checkFailed: string;
    saved: string;
    disabled: string;
    authExpired: string;
    saveFailed: string;
    securityNote: string;
}

export function pickerBrowserLanguage(): string {
    if (typeof navigator === 'undefined') {
        return 'en';
    }
    const languages = navigator.languages;
    if (languages && languages.length > 0 && languages[0]) {
        return languages[0];
    }
    return navigator.language || 'en';
}

export function createPickerSaveTexts(language: string): PickerSaveTexts {
    const german = /^de(?:-|$)/i.test(language || '');
    if (german) {
        return {
            title: 'In eBlocker übernehmen',
            selectedRule: 'Ausgewählte Regel',
            matches: 'Treffer auf dieser Seite:',
            password: 'Admin-Passwort',
            confirmWide: 'Große Ausblendung bestätigen',
            confirmRule: 'Regeltext und Domain geprüft – Übernahme bestätigt',
            check: 'Prüfen',
            apply: 'Übernehmen',
            cancel: 'Abbrechen',
            choose: 'Element auswählen',
            authUnavailable: 'eBlocker-Anmeldung nicht erreichbar',
            wrongSite: 'Regel passt nicht zur Webseite',
            statusCheck: 'Regel prüfen',
            duplicate: 'Regel ist bereits vorhanden',
            rechoose: (count: number) => count + ' Treffer: Bitte Element erneut auswählen',
            noMatchesReported: 'Keine Trefferzahl gemeldet: Bitte Element erneut auswählen',
            wide: 'Regel gültig, blendet aber eine große Fläche aus',
            valid: 'Regel gültig: 1 Treffer auf dieser Seite',
            authFailed: 'Anmeldung fehlgeschlagen',
            invalid: 'Ungültige Domain oder CSS-Regel',
            checkFailed: 'Regelprüfung fehlgeschlagen',
            saved: 'Regel übernommen',
            disabled: 'eigene Regeln sind deaktiviert',
            authExpired: 'Anmeldung abgelaufen',
            saveFailed: 'Regel konnte nicht gespeichert werden',
            securityNote: 'Trefferzahl und Fläche werden von der Webseite gemeldet und nicht unabhängig geprüft. Bitte Regeltext und Domain vor dem Übernehmen prüfen.'
        };
    }
    return {
        title: 'Save in eBlocker',
        selectedRule: 'Selected rule',
        matches: 'Matches on this page:',
        password: 'Admin password',
        confirmWide: 'Confirm hiding a large area',
        confirmRule: 'Rule text and domain checked – apply confirmed',
        check: 'Check',
        apply: 'Apply',
        cancel: 'Cancel',
        choose: 'Select an element',
        authUnavailable: 'eBlocker login is unavailable',
        wrongSite: 'The rule does not match this website',
        statusCheck: 'Check the rule',
        duplicate: 'This rule already exists',
        rechoose: (count: number) => count + ' matches: Please select the element again',
        noMatchesReported: 'No match count reported: Please select the element again',
        wide: 'Valid rule, but it hides a large area',
        valid: 'Valid rule: 1 match on this page',
        authFailed: 'Login failed',
        invalid: 'Invalid domain or CSS rule',
        checkFailed: 'Rule check failed',
        saved: 'Rule applied',
        disabled: 'custom rules are disabled',
        authExpired: 'Login expired',
        saveFailed: 'Could not save the rule',
        securityNote: 'Match count and area are reported by the website and are not independently verified. Check the rule text and domain before applying.'
    };
}

export interface ValidatedPickerRule {
    rule: string;
    hostname: string;
    origin: string;
    matches: number;
    coverage: number;
}

export type PickerRuleParseResult =
    | { status: 'ignore' }
    | { status: 'wrong-site' }
    | ({ status: 'ok' } & ValidatedPickerRule);

const CONTROL_CHARS = /[\u0000-\u001f\u007f\u2028\u2029]/;
const MAX_RULE_LENGTH = 512;

/*
 * Security note: `matches` and `coverage` are reported by the embedding page
 * and are not a trust boundary. They are strictly typed and clamped here for
 * display, while the backend validates syntax/duplicates and requires admin
 * authentication. The UI additionally requires an explicit confirmation of the
 * rule text/domain before applying, so faked small-area/one-match values cannot
 * silently skip the admin's review.
 */

export function parsePickerRuleMessage(event: unknown, parentWindow: unknown): PickerRuleParseResult {
    if (!isObject(event)) {
        return { status: 'ignore' };
    }
    if ((event as { source?: unknown }).source !== parentWindow) {
        return { status: 'ignore' };
    }
    const data = (event as { data?: unknown }).data;
    if (!isObject(data) || data.type !== 'eblocker-picker-rule') {
        return { status: 'ignore' };
    }
    const origin = (event as { origin?: unknown }).origin;
    if (typeof origin !== 'string' || origin.length === 0 || origin === 'null') {
        return { status: 'wrong-site' };
    }
    let originUrl: URL;
    try {
        originUrl = new URL(origin);
    } catch (e) {
        return { status: 'wrong-site' };
    }
    if ((originUrl.protocol !== 'http:' && originUrl.protocol !== 'https:') || !originUrl.hostname) {
        return { status: 'wrong-site' };
    }
    const hostname = originUrl.hostname.toLowerCase();
    const candidate = data.rule;
    if (typeof candidate !== 'string' || candidate.length === 0 || candidate.length > MAX_RULE_LENGTH ||
            CONTROL_CHARS.test(candidate) || candidate !== candidate.trim() ||
            !candidate.startsWith(hostname + '##')) {
        return { status: 'wrong-site' };
    }
    const selector = candidate.slice(hostname.length + 2);
    if (selector.length === 0 || selector.indexOf('##') !== -1) {
        return { status: 'wrong-site' };
    }
    const matches = typeof data.matches === 'number' && Number.isFinite(data.matches) && data.matches >= 0
        ? Math.floor(data.matches)
        : -1;
    const coverage = typeof data.coverage === 'number' && Number.isFinite(data.coverage)
        ? Math.round(Math.max(0, Math.min(100, data.coverage)))
        : 0;
    return {
        status: 'ok',
        rule: candidate,
        hostname,
        origin: originUrl.origin,
        matches,
        coverage
    };
}
