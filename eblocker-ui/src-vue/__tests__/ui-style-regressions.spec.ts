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
import { readFileSync } from 'node:fs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { mount } from '@vue/test-utils';
import { ref } from 'vue';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import BootingView from '../settings/components/pages/BootingView.vue';
import UpdatingView from '../settings/components/pages/UpdatingView.vue';
import { settle } from './helpers';

function read(relativePath: string): string {
    return readFileSync(new URL(relativePath, import.meta.url), 'utf8');
}

const baseCss = read('../shared/styles/base.css');
const settingsCss = read('../settings/styles/settings.css');
const dashboardCss = read('../dashboard/styles/dashboard.css');
const controlbarCss = read('../controlbar/styles/controlbar.css');

describe('UI style regressions', () => {
    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('defines sized small and tiny spinners and danger button variants', () => {
        expect(baseCss).toMatch(/\.eb-spinner-small\s*\{[^}]*width:\s*20px;[^}]*height:\s*20px;/s);
        expect(baseCss).toMatch(/\.eb-spinner-tiny\s*\{[^}]*width:\s*14px;[^}]*height:\s*14px;/s);
        expect(baseCss).toContain('.eb-button-danger {');
        expect(baseCss).toContain('.eb-button-danger-outline {');
        expect(settingsCss).toMatch(/\.settings-card-header \.eb-spinner[\s\S]*?border-top-color:\s*#ffffff;/);
    });

    it('shows the quiet-network wait status in UpdatingView instead of the generic percentage', async () => {
        const i18nEn = createI18n(settingsMessages, 'en');
        const makeCtx = (i18n: ReturnType<typeof createI18n>, waitingForQuietNetwork: boolean): SettingsContext => ({
            i18n,
            logger: { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() },
            router: { current: ref({ params: {} }), goToState: vi.fn() },
            system: {
                isScanningForStatus: () => false,
                getStatusPromise: vi.fn(async () => ({ executionState: 'UPDATING' })),
                setCurrentProcess: vi.fn(),
                reloadAfterBoot: vi.fn()
            },
            update: {
                getUpdatingStatus: vi.fn(() => ({
                    progress: 40, waitingForQuietNetwork, updateablePackages: ['a'], updateProgress: []
                }))
            }
        } as unknown as SettingsContext);
        const wrapperEn = mount(UpdatingView, {
            global: { provide: { [settingsContextKey]: makeCtx(i18nEn, true) } }
        });
        await settle();
        expect(wrapperEn.text()).toContain('Waiting for a quiet network moment before installing the update.');
        expect(wrapperEn.text()).toContain('Active network traffic was detected.');
        expect(wrapperEn.text()).not.toContain('Updates are in progress:');
        expect(wrapperEn.text()).not.toContain('40%');
        wrapperEn.unmount();

        const i18nDe = createI18n(settingsMessages, 'de');
        const wrapperDeWaiting = mount(UpdatingView, {
            global: { provide: { [settingsContextKey]: makeCtx(i18nDe, true) } }
        });
        await settle();
        expect(wrapperDeWaiting.text()).toContain('Warte auf einen ruhigen Netzwerkmoment');
        expect(wrapperDeWaiting.text()).toContain('Es wurde aktiver Netzwerkverkehr erkannt.');
        wrapperDeWaiting.unmount();

        const wrapperDe = mount(UpdatingView, {
            global: { provide: { [settingsContextKey]: makeCtx(i18nDe, false) } }
        });
        await settle();
        expect(wrapperDe.text()).toContain('Das System wird aktualisiert:');
        expect(wrapperDe.text()).toContain('40%');
        expect(wrapperDe.text()).not.toContain('Warte auf einen ruhigen Netzwerkmoment');
        expect(wrapperDe.text()).not.toContain('Es wurde aktiver Netzwerkverkehr erkannt.');
        wrapperDe.unmount();
    });

    it('keeps pending card headers flush and renders spinner and status icons in BootingView', async () => {
        expect(settingsCss).not.toContain('.settings-pending-card > div:first-child');
        expect(settingsCss).toMatch(/\.settings-card-header,[\s\S]*?display:\s*flex;/);

        const i18n = createI18n(settingsMessages, 'en');
        const ctx: Record<string, any> = {
            i18n,
            logger: { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() },
            router: { current: ref({ params: {} }), goToState: vi.fn() },
            system: {
                isScanningForStatus: () => true,
                getStatusPromise: vi.fn(async () => ({
                    executionState: 'BOOTING',
                    projectVersion: '4.6.14',
                    subSystemDetails: [
                        { name: 'HTTP', status: 'OK', order: 1, msgKey: 'SUB_SYSTEM_STATUS_HTTP_SERVER_OK', msgContext: { httpPort: 3000 } },
                        { name: 'OLD', status: 'OFF', order: 2, msgKey: 'SUB_SYSTEM_STATUS_RESTORE_FROM_BACKUP_OFF', msgContext: {} },
                        { name: 'WARN', status: 'WARN', order: 3, msgKey: 'SUB_SYSTEM_STATUS_HTTP_SERVER_OK', msgContext: {} },
                        { name: 'ERR', status: 'ERROR', order: 4, msgKey: 'SUB_SYSTEM_STATUS_HTTP_SERVER_OK', msgContext: {} }
                    ]
                })),
                stop: vi.fn()
            }
        };
        const wrapper = mount(BootingView, {
            global: { provide: { [settingsContextKey]: ctx as SettingsContext } }
        });
        await settle();
        expect(wrapper.find('.settings-card-header .eb-spinner.eb-spinner-small').exists()).toBe(true);
        expect(wrapper.find('img.settings-status-icon.settings-status-ok').exists()).toBe(true);
        expect(wrapper.find('img.settings-status-icon.settings-status-off').exists()).toBe(true);
        expect(wrapper.find('img.settings-status-icon.settings-status-warn').exists()).toBe(true);
        expect(wrapper.find('img.settings-status-icon.settings-status-error').exists()).toBe(true);
        wrapper.unmount();
    });

    it('sizes the filter details status image and colors status icons with filters', () => {
        expect(settingsCss).toMatch(/\.settings-filter-status-image\s*\{[^}]*width:\s*56px;[^}]*height:\s*56px;/s);
        expect(settingsCss).toMatch(/\.settings-status-ok\s*\{[^}]*filter:/s);
        expect(settingsCss).toMatch(/\.settings-status-off\s*\{[^}]*opacity:/s);
        expect(settingsCss).toMatch(/\.settings-status-warn\s*\{[^}]*filter:/s);
        expect(settingsCss).toMatch(/\.settings-status-error\s*\{[^}]*filter:/s);
        expect(settingsCss).toContain('.settings-highlight-list');
        expect(settingsCss).toContain('.setup-eula-container');
        expect(settingsCss).toContain('.settings-hint-box');
    });

    it('themes the PR #492 picker save view through the shared design tokens', () => {
        expect(controlbarCss).toMatch(/\.picker-save-view\s*\{[^}]*background:\s*var\(--eb-bg-surface\);[^}]*color:\s*var\(--eb-text-primary\);/s);
        expect(controlbarCss).toMatch(/\.picker-save-status\.is-error\s*\{[^}]*color:\s*var\(--eb-error-text\);/s);
        expect(controlbarCss).not.toMatch(/\.picker-save-view\s*\{[^}]*background:\s*#fff;/s);
    });

    it('normalizes dialog title styling for h2 and header wrappers and raises overlay layers coherently', () => {
        expect(settingsCss).toMatch(/\.settings-dialog-title\s*\{[^}]*margin:\s*0;[^}]*font-size:\s*1\.35rem;[^}]*font-weight:\s*500;/s);
        expect(settingsCss).toMatch(/header\.settings-dialog-title\s*\{[^}]*display:\s*flex;[^}]*justify-content:\s*space-between;/s);
        expect(settingsCss).toMatch(/\.settings-dialog-title h2\s*\{[^}]*margin:\s*0;[^}]*font-size:\s*1\.35rem;/s);
        expect(dashboardCss).toMatch(/\.dashboard-dialog-backdrop\s*\{[^}]*z-index:\s*100;/s);
        expect(dashboardCss).toMatch(/\.dashboard-paused-overlay-visible\s*\{[^}]*z-index:\s*4;/s);
        expect(dashboardCss).toMatch(/img\.content-ok\s*\{[^}]*filter:/s);
        expect(dashboardCss).toMatch(/img\.content-error\s*\{[^}]*filter:/s);
    });

    it('ships a responsive, self-contained eBlocker error page while preserving Squid placeholders and redirects', () => {
        const errorPage = read('../../../eblocker-baseconfig/src/main/squid-errors/ERR_ICAP_FAILURE');
        expect(errorPage).toContain('%c');
        expect(errorPage).toContain('%D');
        expect(errorPage).toContain('%E');
        expect(errorPage).toContain('data:image/png;base64,');
        expect(errorPage).toContain('prefers-color-scheme: dark');
        expect(errorPage).toContain('name="viewport"');
        expect(errorPage).not.toMatch(/<script/i);
        expect(errorPage).not.toContain('http://');
        expect(errorPage).not.toContain('https://');
        expect(errorPage).not.toContain('<link');

        const secureConnect = read('../../../eblocker-baseconfig/src/main/squid-errors/ERR_SECURE_CONNECT_FAIL');
        expect(secureConnect).toContain("window.location = 'https://' + context.ip + ':3443/dashboard/#!/blocked/ERR_SECURE_CONNECT_FAIL?error='");
        expect(secureConnect).toContain('&token=');

        const redirect = read('../../../eblocker-baseconfig/src/main/squid-errors/REDIRECT_TO_EBLOCKER');
        expect(redirect).toContain('/dashboard/#!/blocked/');
        expect(redirect).toContain('var port   = is_https ? 3443    : 3000;');
        expect(redirect).toContain('&token=');
    });
});
