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
import { afterEach, describe, expect, it, vi } from 'vitest';
import { mount } from '@vue/test-utils';
import { ref } from 'vue';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import AboutPage from '../settings/components/pages/AboutPage.vue';
import ShutdownView from '../settings/components/pages/ShutdownView.vue';
import StandByView from '../settings/components/pages/StandByView.vue';
import { settle } from './helpers';

function makeContext(overrides: Record<string, unknown> = {}) {
    const i18n = createI18n(settingsMessages, 'en');
    const base: Record<string, any> = {
        i18n,
        logger: { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() },
        router: {
            current: ref({ params: {} }),
            goToState: vi.fn()
        },
        system: {
            isScanningForStatus: () => false,
            getStatusPromise: vi.fn(async () => ({ executionState: 'RUNNING' })),
            loadSystemStatus: vi.fn(async () => undefined),
            isRestarting: () => false,
            setCurrentProcess: vi.fn(),
            stop: vi.fn()
        },
        ...overrides
    };
    return base as SettingsContext & Record<string, any>;
}

function expectNoRawTags(text: string): void {
    expect(text).not.toMatch(/<\/?(?:b|strong|br|p|ol|ul|li|a)\b/i);
}

describe('Settings HTML-bearing translations render safely', () => {
    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('AboutPage renders formatting tags in non-profit and donate texts', () => {
        const wrapper = mount(AboutPage, {
            global: { provide: { [settingsContextKey]: makeContext() } }
        });
        const view = wrapper.get('.settings-about-view');
        expect(view.text()).toContain('non-profit project');
        expect(view.text()).toContain('not a large company');
        expect(view.text()).toContain('To ensure eBlockerOS is secure in the long term');
        expectNoRawTags(view.text());
        const boldTexts = view.findAll('b').map((node) => node.text());
        expect(boldTexts).toContain('non-profit project');
        expect(boldTexts).toContain('not a large company');
        expect(boldTexts.some((text) => text.startsWith('To ensure eBlockerOS is secure'))).toBe(true);
        const donateLink = view.get('a.eb-button');
        expect(donateLink.attributes('href')).toBe('https://eblocker.org/en/donate-now');
        expect(donateLink.attributes('target')).toBe('_blank');
        wrapper.unmount();
    });

    it('ShutdownView renders the reboot hint formatting', async () => {
        vi.useFakeTimers();
        const ctx = makeContext({
            system: {
                isScanningForStatus: () => false,
                getStatusPromise: vi.fn(async () => ({ executionState: 'SHUTTING_DOWN_FOR_REBOOT' })),
                loadSystemStatus: vi.fn(async () => undefined),
                isRestarting: () => false,
                setCurrentProcess: vi.fn(),
                stop: vi.fn()
            }
        });
        const wrapper = mount(ShutdownView, {
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await settle(10);
        const content = wrapper.get('.settings-card-content');
        expect(content.text()).toContain('Please wait until the eBlocker restarts');
        expect(content.get('b').text()).toBe('10 minutes');
        expectNoRawTags(content.text());
        wrapper.unmount();
    });

    it('StandByView renders the wait hint formatting while rebooting', async () => {
        vi.useFakeTimers();
        const ctx = makeContext({
            system: {
                isScanningForStatus: () => false,
                getStatusPromise: vi.fn(async () => ({ executionState: 'DOWN' })),
                loadSystemStatus: vi.fn(async () => undefined),
                isRestarting: () => true,
                setCurrentProcess: vi.fn(),
                stop: vi.fn()
            }
        });
        const wrapper = mount(StandByView, {
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await settle(10);
        await vi.advanceTimersByTimeAsync(1000);
        await settle(10);
        const content = wrapper.get('.settings-card-content');
        expect(content.text()).toContain('Please wait 10 minutes. The unit will restart.');
        expect(content.get('b').text()).toBe('10 minutes');
        expectNoRawTags(content.text());
        wrapper.unmount();
    });
});
