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

    it('AboutPage explains eBlockerOS for end users, shows the edition and has no donation links', async () => {
        const openHelp = vi.fn();
        const goToState = vi.fn();
        const ctx = makeContext({
            openHelp,
            router: { current: ref({ params: {} }), goToState }
        });
        const wrapper = mount(AboutPage, {
            global: { provide: { [settingsContextKey]: ctx } }
        });
        const view = wrapper.get('.settings-about-view');
        const text = view.text();
        expect(text).toContain('Shedowe Edition');
        expect(text).toContain('protection for your entire home network');
        expect(text).toContain('Independent project: Shedowe Edition');
        expect(text).toContain('not affiliated with, operated by, or endorsed by eBlocker Open Source GmbH');
        expect(text).toContain('Ad, tracker & malware filtering');
        expect(text).toContain('DNS firewall');
        expect(text).toContain('Parental controls');
        expect(text).toContain('HTTPS protection');
        expect(text).toContain('Tor, VPN & eBlocker Mobile');
        expect(text).toContain('Backup, updates & diagnostics');
        expect(text).toContain('Open source & edition');
        expect(text).toContain('Help & support');
        expect(text).not.toMatch(/donat|spend/i);
        expect(view.findAll('a').some((link) => /donat|spend/i.test(link.attributes('href') || ''))).toBe(false);
        expect(view.find('img[src="/img/about-1.png"]').exists()).toBe(false);
        expectNoRawTags(text);

        const buttons = view.findAll('.settings-about-actions button');
        await buttons[0].trigger('click');
        expect(openHelp).toHaveBeenCalledTimes(1);
        await buttons[1].trigger('click');
        expect(goToState).toHaveBeenCalledWith('legal');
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
