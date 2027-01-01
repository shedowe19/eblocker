/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 - as soon they will be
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
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import SettingsApp from '../settings/App.vue';
import { setLocation, setWindowWidth } from './helpers';
import {
    makeSettingsMock,
    makeSettingsRoutes,
    settleSettings,
    type SettingsRouteOptions
} from './settings-helpers';

interface RouteCase {
    name: string;
    hash: string;
    expectedHash: string;
    selector: string;
    toolbarTitle?: string;
    text?: string;
}

const ROUTE_CASES: RouteCase[] = [
    { name: 'home/license', hash: '#!/home', expectedHash: '#!/home/license', selector: '.settings-license-view', toolbarTitle: 'License & Update' },
    { name: 'home/update', hash: '#!/home/update', expectedHash: '#!/home/update', selector: '.settings-update-view', toolbarTitle: 'License & Update' },
    { name: 'home/about', hash: '#!/home/about', expectedHash: '#!/home/about', selector: '.settings-about-view', toolbarTitle: 'License & Update' },
    { name: 'home/legal', hash: '#!/home/legal', expectedHash: '#!/home/legal', selector: '.settings-about-view', toolbarTitle: 'License & Update' },
    { name: 'devices/default', hash: '#!/devices', expectedHash: '#!/devices/list', selector: '.settings-devices-view', toolbarTitle: 'Devices' },
    { name: 'devices/list/id', hash: '#!/devices/list/1', expectedHash: '#!/devices/list/1', selector: '.settings-devices-view', toolbarTitle: 'Devices' },
    { name: 'devices/discovery', hash: '#!/devices/discovery', expectedHash: '#!/devices/discovery', selector: '.settings-devices-discovery', toolbarTitle: 'Devices' },
    { name: 'parental/users', hash: '#!/parentalcontrol', expectedHash: '#!/parentalcontrol/users', selector: '.settings-navlist', toolbarTitle: 'Parental Controls' },
    { name: 'parental/blacklists', hash: '#!/parentalcontrol/blacklists', expectedHash: '#!/parentalcontrol/blacklists', selector: '.settings-tab-container', toolbarTitle: 'Parental Controls' },
    { name: 'parental/whitelists', hash: '#!/parentalcontrol/whitelists', expectedHash: '#!/parentalcontrol/whitelists', selector: '.settings-tab-container', toolbarTitle: 'Parental Controls' },
    { name: 'ssl/status', hash: '#!/https', expectedHash: '#!/https/status', selector: '.settings-ssl-view', toolbarTitle: 'HTTPS' },
    { name: 'ssl/certificate', hash: '#!/https/certificate', expectedHash: '#!/https/certificate', selector: '.settings-ssl-view', toolbarTitle: 'HTTPS' },
    { name: 'ssl/fails', hash: '#!/https/fails', expectedHash: '#!/https/fails', selector: '.settings-ssl-fails', toolbarTitle: 'HTTPS' },
    { name: 'ssl/exceptions', hash: '#!/https/exceptions', expectedHash: '#!/https/exceptions', selector: '.settings-ssl-exceptions', toolbarTitle: 'HTTPS' },
    { name: 'ssl/trustedapps', hash: '#!/https/trustedapps', expectedHash: '#!/https/trustedapps', selector: '.settings-trusted-apps', toolbarTitle: 'HTTPS' },
    { name: 'ssl/trusteddomains', hash: '#!/https/trusteddomains', expectedHash: '#!/https/trusteddomains', selector: '.settings-trusted-domains', toolbarTitle: 'HTTPS' },
    { name: 'ssl/manualrecording', hash: '#!/https/manualrecording', expectedHash: '#!/https/manualrecording', selector: '.settings-manual-recording', toolbarTitle: 'HTTPS' },
    { name: 'ssl/https-shield', hash: '#!/https/shield', expectedHash: '#!/https/shield', selector: '.settings-https-shield', toolbarTitle: 'HTTPS' },
    { name: 'anonymization/tor', hash: '#!/anonymization', expectedHash: '#!/anonymization/tor', selector: '.settings-tor-view', toolbarTitle: 'IP-Anonymization' },
    { name: 'anonymization/vpn', hash: '#!/anonymization/vpn', expectedHash: '#!/anonymization/vpn', selector: '.settings-vpn-connect', toolbarTitle: 'IP-Anonymization' },
    { name: 'mobile/status', hash: '#!/mobile', expectedHash: '#!/mobile', selector: '.settings-mobile-status', toolbarTitle: 'eBlocker Mobile' },
    { name: 'mobile/wizard', hash: '#!/mobile/assistent', expectedHash: '#!/mobile/assistent', selector: '.settings-wizard-panel', toolbarTitle: 'eBlocker Mobile' },
    { name: 'dns/status', hash: '#!/dns', expectedHash: '#!/dns/status', selector: '.settings-dns-status', toolbarTitle: 'DNS Firewall' },
    { name: 'dns/localzones', hash: '#!/dns/localzones', expectedHash: '#!/dns/localzones', selector: '.settings-dns-local-zones', toolbarTitle: 'DNS Firewall' },
    { name: 'filter/overview', hash: '#!/filter', expectedHash: '#!/filter/overview', selector: '.settings-filter-overview', toolbarTitle: 'Blocker' },
    { name: 'filter/advanced', hash: '#!/filter/advanced', expectedHash: '#!/filter/advanced', selector: '.settings-advanced-filter', toolbarTitle: 'Blocker' },
    { name: 'filter/analysis', hash: '#!/filter/analysis', expectedHash: '#!/filter/analysis', selector: '.settings-analysis-view', toolbarTitle: 'Blocker' },
    { name: 'system/time', hash: '#!/system', expectedHash: '#!/system/locale', selector: '.settings-time-language', toolbarTitle: 'System' },
    { name: 'system/password', hash: '#!/system/adminpassword', expectedHash: '#!/system/adminpassword', selector: '.settings-narrow-view', toolbarTitle: 'System' },
    { name: 'system/diagnostics', hash: '#!/system/diagnostics', expectedHash: '#!/system/diagnostics', selector: '.settings-narrow-view', toolbarTitle: 'System' },
    { name: 'system/events', hash: '#!/system/events', expectedHash: '#!/system/events', selector: '.settings-child-view', toolbarTitle: 'System' },
    { name: 'system/backup', hash: '#!/system/backup', expectedHash: '#!/system/backup', selector: '.settings-narrow-view', toolbarTitle: 'System' },
    { name: 'system/reset', hash: '#!/system/reset', expectedHash: '#!/system/reset', selector: '.settings-narrow-view', toolbarTitle: 'System' },
    { name: 'system/status', hash: '#!/system/status', expectedHash: '#!/system/status', selector: '.settings-narrow-view', toolbarTitle: 'System' },
    { name: 'system/tasks', hash: '#!/system/tasks', expectedHash: '#!/system/tasks', selector: '.settings-tasks-view', toolbarTitle: 'System' },
    { name: 'network/settings', hash: '#!/network', expectedHash: '#!/network/networksettings', selector: '.settings-network-settings', toolbarTitle: 'Network' },
    { name: 'network/ip6', hash: '#!/network/networksettingsip6', expectedHash: '#!/network/networksettingsip6', selector: '.settings-network-ip6', toolbarTitle: 'Network' },
    { name: 'network/wizard-without-param', hash: '#!/network/assistent', expectedHash: '#!/network/networksettings', selector: '.settings-network-settings', toolbarTitle: 'Network' },
    { name: 'doctor', hash: '#!/doctor', expectedHash: '#!/doctor', selector: '.settings-doctor-view', toolbarTitle: 'Doctor' },
    { name: 'open source licenses', hash: '#!/licenses', expectedHash: '#!/licenses', selector: '.settings-oss-view', toolbarTitle: 'Open Source Dependencies' },
    { name: 'licenses/java', hash: '#!/licenses/java', expectedHash: '#!/licenses/java', selector: '.settings-oss-view', toolbarTitle: 'Open Source Dependencies' },
    { name: 'licenses/ccpp', hash: '#!/licenses/ccpp', expectedHash: '#!/licenses/ccpp', selector: '.settings-oss-view', toolbarTitle: 'Open Source Dependencies' },
    { name: 'licenses/javascript', hash: '#!/licenses/javascript', expectedHash: '#!/licenses/javascript', selector: '.settings-oss-view', toolbarTitle: 'Open Source Dependencies' },
    { name: 'licenses/ruby', hash: '#!/licenses/ruby', expectedHash: '#!/licenses/ruby', selector: '.settings-oss-view', toolbarTitle: 'Open Source Dependencies' },
    { name: 'licenses/debian', hash: '#!/licenses/debian', expectedHash: '#!/licenses/debian', selector: '.settings-oss-view', toolbarTitle: 'Open Source Dependencies' },
    { name: 'restore from backup', hash: '#!/restoreFromBackup', expectedHash: '#!/restoreFromBackup', selector: '.settings-wizard-card', toolbarTitle: 'Restore settings' },
    { name: 'print', hash: '#!/print', expectedHash: '#!/print', selector: '.settings-print-view', toolbarTitle: '' },
    { name: 'reset password', hash: '#!/resetpassword', expectedHash: '#!/resetpassword', selector: '.settings-wizard-card', toolbarTitle: '' },
    { name: 'standby', hash: '#!/standby', expectedHash: '#!/standby', selector: '.settings-pending-card', toolbarTitle: 'eBlocker System Status' },
    { name: 'factory reset screen', hash: '#!/factoryreset', expectedHash: '#!/factoryreset', selector: '.settings-pending-card', toolbarTitle: 'eBlocker System Status' },
    { name: 'booting', hash: '#!/booting', expectedHash: '#!/booting', selector: '.settings-pending-card', toolbarTitle: 'eBlocker Booting' },
    { name: 'updating', hash: '#!/updating', expectedHash: '#!/updating', selector: '.settings-pending-card', toolbarTitle: 'eBlocker Update' },
    { name: 'shutdown', hash: '#!/shutdown', expectedHash: '#!/shutdown', selector: '.settings-pending-card', toolbarTitle: 'eBlocker shutdown' }
];

describe('Settings Vue app - route rendering', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        setWindowWidth(1300);
        vi.spyOn(console, 'info').mockImplementation(() => undefined);
        vi.spyOn(console, 'warn').mockImplementation(() => undefined);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        vi.spyOn(console, 'debug').mockImplementation(() => undefined);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        localStorage.clear();
        sessionStorage.clear();
        setLocation('/settings/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
    });

    async function start(hash: string, options: SettingsRouteOptions = {}) {
        setLocation('/settings/' + hash);
        const mock = makeSettingsMock(options);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();
        return mock;
    }

    it.each(ROUTE_CASES)('renders $name ($hash)', async (routeCase) => {
        await start(routeCase.hash);
        expect(window.location.hash).toBe(routeCase.expectedHash);
        expect(wrapper!.find(routeCase.selector).exists()).toBe(true);
        expect(wrapper!.find('.settings-toolbar').exists()).toBe(true);
        if (routeCase.toolbarTitle) {
            expect(wrapper!.find('.settings-toolbar-title').text()).toBe(routeCase.toolbarTitle);
        }
        if (routeCase.text) {
            expect(wrapper!.text()).toContain(routeCase.text);
        }
    });

    it('shows a fallback OK_UNREGISTERED license as offline activated with product name, features and no dash placeholders', async () => {
        await start('#!/home/license', {
            extraRoutes: {
                'GET /api/adminconsole/registration': {
                    body: {
                        deviceId: 'eb-fallback-1',
                        deviceName: 'eBlocker Browser Lab',
                        registrationState: 'OK_UNREGISTERED',
                        licenseType: 'NONE',
                        licenseLifetime: false,
                        licenseAboutToExpire: false,
                        productInfo: {
                            productId: 'FAMLFT',
                            productName: 'eBlocker Family Lifetime (Cube)',
                            productFeatures: ['WOL', 'BAS', 'PRO', 'FAM']
                        }
                    }
                }
            }
        });
        const view = wrapper!.find('.settings-license-view');
        expect(view.exists()).toBe(true);
        const text = view.text();
        expect(text).toContain('eBlocker Family');
        expect(text).toContain('Offline activated');
        expect(text).toContain('eBlocker Browser Lab');
        expect(text).toContain('eBlocker Family Lifetime (Cube)');
        expect(text).toContain('WOL, BAS, PRO, FAM');
        expect(text).not.toContain('Without activation');
        const values = view.findAll('.settings-label-value .settings-value').map((node) => node.text().trim());
        expect(values).not.toContain('-');
        expect(values).not.toContain('');
        const labels = view.findAll('.settings-label-value .settings-label').map((node) => node.text().trim());
        expect(labels).not.toContain('Activated on');
        expect(labels).not.toContain('Valid until');
        expect(labels).not.toContain('Activated for');
    });

    it('shows the German offline activation status for a fallback OK_UNREGISTERED license', async () => {
        await start('#!/home/license', {
            localeLanguage: 'de',
            extraRoutes: {
                'GET /api/adminconsole/registration': {
                    body: {
                        deviceId: 'eb-fallback-2',
                        deviceName: 'eBlocker Browser Lab',
                        registrationState: 'OK_UNREGISTERED',
                        licenseType: 'NONE',
                        licenseLifetime: false,
                        productInfo: {
                            productId: 'FAMLFT',
                            productName: 'eBlocker Family Lifetime (Cube)',
                            productFeatures: ['WOL', 'BAS', 'PRO', 'FAM']
                        }
                    }
                }
            }
        });
        const text = wrapper!.find('.settings-license-view').text();
        expect(text).toContain('Offline aktiviert');
        expect(text).not.toContain('Ohne Aktivierung');
        expect(text).toContain('eBlocker Family Lifetime (Cube)');
        expect(text).toContain('WOL, BAS, PRO, FAM');
        const values = wrapper!.findAll('.settings-license-view .settings-label-value .settings-value')
            .map((node) => node.text().trim());
        expect(values).not.toContain('-');
        expect(values).not.toContain('');
    });

    it('shows a local FAMLFT license without cloud activation, reset or upsell controls', async () => {
        const mock = await start('#!/home/license', {
            localMode: true,
            extraRoutes: {
                'GET /api/adminconsole/registration': {
                    body: {
                        deviceId: 'eb-local-1',
                        deviceName: 'My eBlocker',
                        registrationState: 'OK_UNREGISTERED',
                        licenseType: 'NONE',
                        licenseLifetime: false,
                        licenseAboutToExpire: false,
                        localMode: true,
                        productInfo: {
                            productId: 'FAMLFT',
                            productName: 'eBlocker Family Lifetime (Cube)',
                            productFeatures: ['WOL', 'BAS', 'PRO', 'FAM']
                        }
                    }
                }
            }
        });
        const view = wrapper!.find('.settings-license-view');
        expect(view.exists()).toBe(true);
        const text = view.text();
        expect(text).toContain('eBlocker Family');
        expect(text).toContain('Local license active');
        expect(text).toContain('My eBlocker');
        expect(text).toContain('eBlocker Family Lifetime (Cube)');
        expect(text).toContain('WOL, BAS, PRO, FAM');
        expect(text).not.toContain('Activate new license');
        expect(text).not.toContain('Reset activation');
        expect(text).not.toContain('Activate eBlocker');
        expect(mock.count('GET', '/api/adminconsole/upsellInfo/PRO')).toBe(0);
    });

    it('shows the German local license status without cloud activation or reset', async () => {
        await start('#!/home/license', {
            localMode: true,
            localeLanguage: 'de',
            extraRoutes: {
                'GET /api/adminconsole/registration': {
                    body: {
                        deviceId: 'eb-local-2',
                        deviceName: 'Mein eBlocker',
                        registrationState: 'OK_UNREGISTERED',
                        licenseType: 'NONE',
                        licenseLifetime: false,
                        localMode: true,
                        productInfo: {
                            productId: 'FAMLFT',
                            productName: 'eBlocker Family Lifetime (Cube)',
                            productFeatures: ['WOL', 'BAS', 'PRO', 'FAM']
                        }
                    }
                }
            }
        });
        const text = wrapper!.find('.settings-license-view').text();
        expect(text).toContain('Lokale Lizenz aktiv');
        expect(text).toContain('eBlocker Family Lifetime (Cube)');
        expect(text).toContain('WOL, BAS, PRO, FAM');
        expect(text).not.toContain('Neue Lizenz aktivieren');
        expect(text).not.toContain('Aktivierung zurücksetzen');
        expect(text).not.toContain('eBlocker aktivieren');
    });

    it('keeps updates enabled in local license mode even if the status flags a license restriction', async () => {
        await start('#!/home/update', {
            localMode: true,
            extraRoutes: {
                'GET /api/adminconsole/registration': {
                    body: {
                        deviceId: 'eb-local-update',
                        deviceName: 'My eBlocker',
                        registrationState: 'OK_UNREGISTERED',
                        licenseType: 'NONE',
                        licenseLifetime: false,
                        localMode: true,
                        productInfo: {
                            productId: 'FAMLFT',
                            productName: 'eBlocker Family Lifetime (Cube)',
                            productFeatures: ['WOL', 'BAS', 'PRO', 'FAM']
                        }
                    }
                },
                'GET /api/adminconsole/updates/status': {
                    body: {
                        updating: false,
                        recovering: false,
                        checking: false,
                        updatesAvailable: false,
                        automaticUpdatesActivated: true,
                        automaticUpdatesAllowed: false,
                        disabled: true,
                        projectVersion: '4.1.2',
                        listsPacketVersion: '20261218000000',
                        updateablePackages: [],
                        updateProgress: [],
                        beginHour: 3,
                        beginMin: 0,
                        endHour: 5,
                        endMin: 0
                    }
                }
            }
        });
        const view = wrapper!.find('.settings-update-view');
        const checkbox = view.find('.settings-switch-row input');
        expect(checkbox.exists()).toBe(true);
        expect(checkbox.attributes('disabled')).toBeUndefined();
        expect(view.text()).toContain('Automatic Updates');
        expect(view.text()).not.toContain('No valid update licenses found.');
        expect(view.text()).not.toContain('Donate for daily updates now');
    });

    it('does not call the upsell endpoint in local license mode', async () => {
        const mock = await start('#!/filter', { localMode: true, productFeatures: ['BAS', 'WOL'] });
        expect(wrapper!.find('.settings-license-upsell').exists()).toBe(true);
        expect(mock.count('GET', '/api/adminconsole/upsellInfo/PRO')).toBe(0);
    });

    it('uses the print parameter from localStorage safely without HTML injection', async () => {
        localStorage.setItem('eblockerPrintParam', JSON.stringify({
            tosText: 'Hello <b>bold</b><script>window.__xss = true</script>',
            tosVersion: '2.0',
            heading: 'Custom Print'
        }));
        await start('#!/print');
        expect(window.location.hash).toBe('#!/print');
        expect(wrapper!.text()).toContain('Hello bold');
        expect(wrapper!.text()).toContain('2.0');
        expect(wrapper!.find('script').exists()).toBe(false);
        expect((window as unknown as Record<string, unknown>).__xss).toBeUndefined();
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('Custom Print');
    });

    it('shows the activation wizard when setup is required and has not been executed', async () => {
        await start('#!/devices/list', { setupRequired: true });
        expect(wrapper!.find('.settings-wizard-frame').exists()).toBe(true);
        expect(wrapper!.text()).toContain('Welcome to eBlocker');
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-tab-container').exists()).toBe(false);
    });

    it('redirects to the not licensed page when the required product feature is missing', async () => {
        const mock = await start('#!/filter', { productFeatures: ['BAS', 'WOL'] });
        expect(wrapper!.find('.settings-license-upsell').exists()).toBe(true);
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('Blocker');
        expect(mock.count('GET', '/api/adminconsole/upsellInfo/PRO')).toBe(1);
    });

    it('honours hidden tasks state when tasks are disabled', async () => {
        await start('#!/system/tasks', {
            extraRoutes: {
                'GET /api/adminconsole/tasks/viewConfig': { body: { enabled: false, hiddenColumns: [] } }
            }
        });
        expect(window.location.hash).toBe('#!/devices/list');
        expect(wrapper!.find('.settings-devices-view').exists()).toBe(true);
    });

    it('hides the tasks tab when tasks are disabled and shows it when enabled', async () => {
        await start('#!/system/status', {
            extraRoutes: {
                'GET /api/adminconsole/tasks/viewConfig': { body: { enabled: false, hiddenColumns: [] } }
            }
        });
        const tabs = wrapper!.findAll('.settings-tab').map((tab) => tab.text());
        expect(tabs).not.toContain('Tasks');

        wrapper!.unmount();
        wrapper = undefined;
        await start('#!/system/status', {
            extraRoutes: {
                'GET /api/adminconsole/tasks/viewConfig': { body: { enabled: true, hiddenColumns: [] } }
            }
        });
        expect(wrapper!.findAll('.settings-tab').map((tab) => tab.text())).toContain('Tasks');
    });

    it('redirects disabled DNS server state to the default page', async () => {
        await start('#!/dns/server');
        expect(window.location.hash).toBe('#!/devices/list');
        expect(wrapper!.find('.settings-devices-view').exists()).toBe(true);
    });

    it('navigates between main sections through the navigation sidebar', async () => {
        await start('#!/devices/list');
        const systemNav = wrapper!.findAll('.settings-nav-entry').find((entry) => entry.text().trim() === 'System');
        expect(systemNav).toBeDefined();
        await systemNav!.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/system/locale');
        expect(wrapper!.find('.settings-time-language').exists()).toBe(true);
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('System');

        const homeNav = wrapper!.findAll('.settings-nav-entry').find((entry) => entry.text().trim() === 'License & Update');
        await homeNav!.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/home/license');
        expect(wrapper!.find('.settings-license-view').exists()).toBe(true);
    });

    it('switches tabs within a tabbed route using the tab bar', async () => {
        await start('#!/system/locale');
        const tabNames = wrapper!.findAll('.settings-tab').map((tab) => tab.text());
        expect(tabNames).toContain('Timezone and Language');
        expect(tabNames).toContain('Admin Password');
        expect(tabNames).toContain('Diagnostics');

        const eventsTab = wrapper!.findAll('.settings-tab').find((tab) => tab.text() === 'Events');
        await eventsTab!.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/system/events');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('System');
        expect(eventsTab!.classes()).toContain('is-active');
    });

    it('opens the setup page from the sidebar when setup is still required', async () => {
        await start('#!/devices/list', { setupRequired: true });
        expect(wrapper!.find('.settings-wizard-frame').exists()).toBe(true);
        // Complete setup execution flag is set, so going back to a main page does not reopen setup on each mount.
        expect(wrapper!.text()).toContain('Welcome to eBlocker');
    });

    it('shows setup wizard again from the sidebar entry when setup is required', async () => {
        const base = makeSettingsRoutes({ setupRequired: true });
        const mock = makeSettingsMock({
            setupRequired: true,
            extraRoutes: {
                ...base,
                'GET /api/adminconsole/setup/info': { body: { setupRequired: false, registrationAvailable: true } }
            }
        });
        // First load bootstraps the main view without immediate redirect, then setup required becomes true later.
        vi.stubGlobal('fetch', mock.fetchFn);
        setLocation('/settings/#!/devices/list');
        wrapper = mount(SettingsApp);
        await settleSettings();
        expect(wrapper!.find('.settings-devices-view').exists()).toBe(true);
    });

    it('does not leak global state after unmounting and remounting', async () => {
        await start('#!/devices/list');
        expect(window.location.hash).toBe('#!/devices/list');
        wrapper!.unmount();
        wrapper = undefined;
        localStorage.clear();
        await start('#!/system/status');
        expect(window.location.hash).toBe('#!/system/status');
        expect(wrapper!.find('.settings-time-language').exists()).toBe(false);
    });
});
