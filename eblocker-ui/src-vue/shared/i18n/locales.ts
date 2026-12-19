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
import adviceDe from '../../../src/locale/lang-advice-de.json';
import adviceEn from '../../../src/locale/lang-advice-en.json';
import controlbarDe from '../../../src/locale/lang-controlbar-de.json';
import controlbarEn from '../../../src/locale/lang-controlbar-en.json';
import dashboardDe from '../../../src/locale/lang-dashboard-de.json';
import dashboardEn from '../../../src/locale/lang-dashboard-en.json';
import settingsDe from '../../../src/locale/lang-settings-de.json';
import settingsEn from '../../../src/locale/lang-settings-en.json';
import setupDe from '../../../src/locale/lang-setup-de.json';
import setupEn from '../../../src/locale/lang-setup-en.json';
import sharedDe from '../../../src/locale/lang-shared-de.json';
import sharedEn from '../../../src/locale/lang-shared-en.json';
import type { Locale } from '../types';
import type { MessageTree } from './translator';

function isMessageTree(value: unknown): value is MessageTree {
    return value !== null && typeof value === 'object' && !Array.isArray(value);
}

export function deepMerge(base: MessageTree, override: MessageTree): MessageTree {
    const result: MessageTree = {};
    Object.keys(base).forEach((key) => {
        result[key] = isMessageTree(base[key]) ? deepMerge(base[key] as MessageTree, {}) : base[key];
    });
    Object.keys(override).forEach((key) => {
        const overrideValue = override[key];
        const baseValue = result[key];
        if (isMessageTree(baseValue) && isMessageTree(overrideValue)) {
            result[key] = deepMerge(baseValue, overrideValue);
        } else {
            result[key] = overrideValue;
        }
    });
    return result;
}

export const setupMessages: Record<Locale, MessageTree> = {
    en: deepMerge(sharedEn as MessageTree, setupEn as MessageTree),
    de: deepMerge(sharedDe as MessageTree, setupDe as MessageTree)
};

export const adviceMessages: Record<Locale, MessageTree> = {
    en: deepMerge(sharedEn as MessageTree, adviceEn as MessageTree),
    de: deepMerge(sharedDe as MessageTree, adviceDe as MessageTree)
};

export const controlbarMessages: Record<Locale, MessageTree> = {
    en: deepMerge(sharedEn as MessageTree, controlbarEn as MessageTree),
    de: deepMerge(sharedDe as MessageTree, controlbarDe as MessageTree)
};

export const dashboardMessages: Record<Locale, MessageTree> = {
    en: deepMerge(sharedEn as MessageTree, dashboardEn as MessageTree),
    de: deepMerge(sharedDe as MessageTree, dashboardDe as MessageTree)
};

export const settingsMessages: Record<Locale, MessageTree> = {
    en: deepMerge(sharedEn as MessageTree, settingsEn as MessageTree),
    de: deepMerge(sharedDe as MessageTree, settingsDe as MessageTree)
};
