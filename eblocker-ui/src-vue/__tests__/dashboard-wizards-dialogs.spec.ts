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
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { nextTick } from 'vue';
import { mount, type DOMWrapper, type VueWrapper } from '@vue/test-utils';
import DashboardApp from '../dashboard/App.vue';
import { browserNavigation } from '../dashboard/utils/navigation';
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import { DEFAULT_USERS, makeDashboardRoutes, settleDashboard, type DashboardRouteOptions } from './dashboard-helpers';

function findButton(wrapper: VueWrapper | DOMWrapper<Element>, label: string) {
    const button = wrapper.findAll('button, a').find((candidate) => candidate.text().trim().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

function setNavigator(userAgent: string, platform: string, maxTouchPoints = 0): () => void {
    const originalUa = Object.getOwnPropertyDescriptor(navigator, 'userAgent');
    const originalPlatform = Object.getOwnPropertyDescriptor(navigator, 'platform');
    const originalTouch = Object.getOwnPropertyDescriptor(navigator, 'maxTouchPoints');
    Object.defineProperty(navigator, 'userAgent', { configurable: true, value: userAgent });
    Object.defineProperty(navigator, 'platform', { configurable: true, value: platform });
    Object.defineProperty(navigator, 'maxTouchPoints', { configurable: true, value: maxTouchPoints });
    return () => {
        if (originalUa) {
            Object.defineProperty(navigator, 'userAgent', originalUa);
        }
        if (originalPlatform) {
            Object.defineProperty(navigator, 'platform', originalPlatform);
        }
        if (originalTouch) {
            Object.defineProperty(navigator, 'maxTouchPoints', originalTouch);
        }
    };
}

describe('Dashboard wizards and dialogs', () => {
    let wrapper: VueWrapper | undefined;
    let restoreNavigator: (() => void) | undefined;
    let replaceSpy: ReturnType<typeof vi.spyOn>;
    let assignSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setLocation('/dashboard/#!/main');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch(makeDashboardRoutes()).fetchFn);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        vi.spyOn(console, 'warn').mockImplementation(() => undefined);
        replaceSpy = vi.spyOn(browserNavigation, 'replace').mockImplementation(() => undefined);
        assignSpy = vi.spyOn(browserNavigation, 'assign').mockImplementation(() => undefined);
        vi.spyOn(browserNavigation, 'open').mockImplementation(() => null);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        if (restoreNavigator) {
            restoreNavigator();
            restoreNavigator = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        setLocation('/dashboard/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
        localStorage.clear();
        sessionStorage.clear();
    });

    async function start(
        path: string,
        options: DashboardRouteOptions = {},
        route?: (routes: ReturnType<typeof makeDashboardRoutes>) => Record<string, MockHandler | MockResponseSpec>
    ): Promise<ReturnType<typeof createMockFetch>> {
        setLocation(path.startsWith('/dashboard/') ? path : '/dashboard/' + path);
        const base = makeDashboardRoutes(options);
        const routes = route ? route(base) : base;
        const mock = createMockFetch(routes);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(DashboardApp);
        await settleDashboard();
        return mock;
    }

    it('walks through the Windows mobile setup wizard and closes back to dashboard', async () => {
        restoreNavigator = setNavigator(
            'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0 Safari/537.36',
            'Win32'
        );
        const mock = await start('/dashboard/#!/mobileSetup', { cards: ['PAUSE'] });
        expect(wrapper!.text()).toContain('eBlocker Mobile Assistant');
        expect(wrapper!.text()).toContain('eBlocker Mobile is based on OpenVPN');
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('1. Download OpenVPN app');
        const select = wrapper!.find('.wizard-os-row select');
        expect((select.element as HTMLSelectElement).value).toBe('WINDOWS');
        await select.setValue('MAC');
        await settleDashboard();
        expect(mock.count('GET', '/api/dashboard/openvpn/filename/1/MAC')).toBe(1);
        await select.setValue('WINDOWS');
        await settleDashboard();
        expect(mock.count('GET', '/api/dashboard/openvpn/filename/1/WINDOWS')).toBeGreaterThanOrEqual(1);
        expect(wrapper!.find('.wizard-os-row a.eb-button').attributes('target')).toBe('_blank');
        expect(wrapper!.find('.wizard-os-row a.eb-button').attributes('rel')).toBe('noopener noreferrer');

        const confirmDownload = wrapper!.find('.wizard-confirm-row input');
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.find('.wizard-step').text()).toContain('1. Download OpenVPN app');
        await confirmDownload.setValue(true);
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Install OpenVPN app (Windows)');

        const installConfirm = wrapper!.find('.wizard-confirm-row input');
        expect(findButton(wrapper!, 'Continue').attributes('disabled')).toBeDefined();
        await installConfirm.setValue(true);
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Download OpenVPN configuration for this device.');
        await findButton(wrapper!, 'Download').trigger('click');
        await settleDashboard();
        expect(mock.count('GET', '/api/dashboard/openvpn/certificates/downloadClientConf/1?deviceType=WINDOWS')).toBe(1);
        expect(mock.count('GET', '/api/dashboard/openvpn/certificates/generateDownloadUrl/1/WINDOWS')).toBe(0);
        expect(assignSpy).not.toHaveBeenCalled();
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Copy the OpenVPN file into the folder for configuration files');
        expect(wrapper!.text()).toContain('eblocker.ovpn');
        await wrapper!.find('.wizard-confirm-row input').setValue(true);
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Connect your device with your eBlocker');
        expect(wrapper!.find('img.wizard-image').attributes('src'))
            .toContain('Screenshot_Windows_OpenVPN_taskbar-icon-select.png');
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Test');
        expect(wrapper!.text()).toContain('You may disconnect the VPN connection at any time');
        await findButton(wrapper!, 'Close').trigger('click');
        await settleDashboard();
        expect(window.location.hash).toBe('#!/main');
        expect(wrapper!.text()).toContain('Dashboard for');
    });

    it('skips desktop-only mobile wizard steps on iOS and confirms closing', async () => {
        restoreNavigator = setNavigator(
            'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 Version/17.0 Mobile Safari/604.1',
            'iPhone'
        );
        await start('/dashboard/#!/mobileSetup', { cards: ['PAUSE'] });
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('1. Download OpenVPN app');
        await wrapper!.find('.wizard-confirm-row input').setValue(true);
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Configuration (iOS)');
        await findButton(wrapper!, 'Back').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('1. Download OpenVPN app');
        await findButton(wrapper!, 'Cancel').trigger('click');
        await settleDashboard();
        const dialog = wrapper!.find('.dashboard-dialog');
        expect(dialog.exists()).toBe(true);
        expect(dialog.text()).toContain('Close Assistant');
        expect(dialog.text()).toContain('Are you sure that you want to close the assistant?');
        await dialog.find('form').trigger('submit');
        await settleDashboard();
        expect(wrapper!.find('.dashboard-dialog').exists()).toBe(false);
        await settleDashboard();
        expect(window.location.hash).toBe('#!/main');
    });

    it('shows HTTPS no-wizard page for unsupported browsers and closes to dashboard', async () => {
        restoreNavigator = setNavigator('CustomBrowser/1.0', 'Linux x86_64');
        await start('/dashboard/#!/httpsguide', { cards: ['PAUSE'] });
        expect(wrapper!.text()).toContain('eBlocker HTTPS Assistant');
        expect(wrapper!.text()).toContain('Please install the eBlocker certificate manually');
        const downloadLink = wrapper!.find('a[href="/api/ssl/caCertificate.crt"]');
        expect(downloadLink.exists()).toBe(true);
        await findButton(wrapper!, 'Done').trigger('click');
        await settleDashboard();
        expect(window.location.hash).toBe('#!/main');
        expect(wrapper!.text()).toContain('Dashboard for');
    });

    it('walks through the Firefox HTTPS wizard including certificate test and confirms closing', async () => {
        restoreNavigator = setNavigator(
            'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:121.0) Gecko/20100101 Firefox/121.0',
            'Win32'
        );
        class PendingXhr {
            readyState = 0;
            status = 0;
            onreadystatechange: (() => void) | null = null;
            open(): void {}
            send(): void {
                this.readyState = 4;
                this.status = 0;
                if (this.onreadystatechange) {
                    this.onreadystatechange();
                }
            }
        }
        vi.stubGlobal('XMLHttpRequest', PendingXhr as unknown as typeof XMLHttpRequest);
        const mock = await start('/dashboard/#!/httpsguide', {
            cards: ['PAUSE'],
            sslStatus: {
                currentCertificateInstalled: false,
                renewalCertificateAvailable: false,
                renewalCertificateInstalled: false
            }
        });
        expect(wrapper!.text()).toContain('This assistant helps you to store the eBlocker HTTPS certificate');
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Install HTTPS certificate in Firefox');
        const download = wrapper!.find('.wizard-step a.eb-button');
        expect(download.attributes('href')).toBe('/api/ssl/caCertificate.crt');
        expect(wrapper!.find('img.image-frame').attributes('src')).toContain('en/firefox-01-EN.png');
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Install HTTPS certificate in the operating system');
        await findButton(wrapper!, 'Test').trigger('click');
        await settleDashboard();
        expect(wrapper!.text()).toBeDefined();
        await vi.advanceTimersByTimeAsync(11000);
        await settleDashboard();
        expect(wrapper!.text()).toContain('Certificate could not be verified successfully');
        expect(mock.count('GET', '/api/ssl/status')).toBeGreaterThanOrEqual(3);
        const confirm = wrapper!.find('.wizard-confirm-row input');
        await confirm.setValue(true);
        await nextTick();
        await wrapper!.find('.wizard-step a.orange-link').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Install HTTPS certificate (Windows)');
        const winDownload = wrapper!.find('.wizard-step a.eb-button');
        expect(winDownload.attributes('href')).toBe('/api/ssl/firefox/caCertificate.crt');
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Place all certificates in the following store');
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Trusted Root Certification Authorities');
        expect(wrapper!.find('.wizard-confirm-row input').exists()).toBe(true);
        expect(findButton(wrapper!, 'Continue').attributes('disabled')).toBeDefined();
        await wrapper!.find('.wizard-confirm-row input').setValue(true);
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Install HTTPS certificate (Windows)');
        expect(wrapper!.text()).toContain('Start our certificate test');
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('Finished');
        expect(wrapper!.text()).toContain('We recommend importing the eBlocker certificate');
        await findButton(wrapper!, 'Done').trigger('click');
        await settleDashboard();
        expect(window.location.hash).toBe('#!/main');
    });

    it('detects already installed Firefox certificate and supports closing the HTTPS wizard', async () => {
        restoreNavigator = setNavigator(
            'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:121.0) Gecko/20100101 Firefox/121.0',
            'Win32'
        );
        await start('/dashboard/#!/httpsguide', {
            cards: ['PAUSE'],
            sslStatus: {
                currentCertificateInstalled: true,
                renewalCertificateAvailable: false,
                renewalCertificateInstalled: false
            }
        });
        await findButton(wrapper!, 'Continue').trigger('click');
        await nextTick();
        expect(wrapper!.text()).toContain('HTTPS certificate in other browsers');
        expect(wrapper!.text()).toContain('The HTTPS certificate is already installed on Firefox.');
        await findButton(wrapper!, 'Done').trigger('click');
        await settleDashboard();
        expect(window.location.hash).toBe('#!/main');

        wrapper!.unmount();
        wrapper = undefined;
        await start('/dashboard/#!/httpsguide', {
            cards: ['PAUSE'],
            sslStatus: {
                currentCertificateInstalled: true,
                renewalCertificateAvailable: false,
                renewalCertificateInstalled: false
            }
        });
        await findButton(wrapper!, 'Cancel').trigger('click');
        await settleDashboard();
        expect(wrapper!.find('.dashboard-dialog').text()).toContain('Close Assistant');
        await wrapper!.find('.dashboard-dialog form').trigger('submit');
        await settleDashboard();
        expect(window.location.hash).toBe('#!/main');
    });

    it('shows set PIN dialog variant and can cancel a lock confirmation', async () => {
        const users = DEFAULT_USERS.map((user) => user.id === 1 ? { ...user, containsPin: false } : user);
        await start('/dashboard/#!/main', { cards: ['USER'], users });
        const card = wrapper!.find('.dashboard-card-wrapper#USER');
        expect(card.text()).toContain('Set PIN');
        await findButton(card, 'Set PIN').trigger('click');
        await settleDashboard();
        expect(wrapper!.find('#change-pin-dialog').text()).toContain('Set PIN for user Alice');
        expect(wrapper!.find('#old-pin').exists()).toBe(false);
        await findButton(wrapper!.find('#change-pin-dialog'), 'Cancel').trigger('click');
        await nextTick();
        expect(wrapper!.find('#change-pin-dialog').exists()).toBe(false);
    });

    it('cancels the lock Internet confirmation without changing the operating user', async () => {
        const mock = await start('/dashboard/#!/main', { cards: ['USER'] });
        const card = wrapper!.find('.dashboard-card-wrapper#USER');
        await findButton(card, 'Lock device').trigger('click');
        await settleDashboard();
        const dialog = wrapper!.find('#pin-dialog');
        expect(dialog.text()).toContain('Lock Internet access');
        await findButton(dialog, 'Cancel').trigger('click');
        await nextTick();
        expect(wrapper!.find('#pin-dialog').exists()).toBe(false);
        expect(mock.count('PUT', '/api/dashboard/users/operatinguser')).toBe(0);
    });

    it('shows DNS filter change info dialog and saves device flag and filter', async () => {
        const mock = await start('/dashboard/#!/main', {
            cards: ['DEVICE_FIREWALL'],
            device: { showDnsFilterInfoDialog: true }
        });
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');
        const rows = card.findAll('.recorded-domain-row');
        await rows[0].find('input[type="checkbox"]').setValue(true);
        await nextTick();
        await findButton(card, 'Apply').trigger('click');
        await settleDashboard();
        const dialog = wrapper!.find('.dashboard-dialog');
        expect(dialog.exists()).toBe(true);
        expect(dialog.text()).toContain('DNS Blocker Settings');
        expect(dialog.text()).toContain('It may take a few minutes for the settings to take effect.');
        const checkbox = dialog.find('input[type="checkbox"]');
        expect((checkbox.element as HTMLInputElement).checked).toBe(true);
        await dialog.find('form').trigger('submit');
        await settleDashboard();
        expect(wrapper!.find('.dashboard-dialog').exists()).toBe(false);
        const devicePut = mock.find('PUT', '/api/device/1')[0];
        expect(devicePut.body).toMatchObject({ showDnsFilterInfoDialog: false });
        expect(mock.count('PUT', '/api/dashboard/customdomainfilter/1')).toBeGreaterThanOrEqual(1);
    });

    it('shows OS-specific bookmark instructions in welcome dialog', async () => {
        restoreNavigator = setNavigator(
            'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Version/17.0 Safari/605.1.15',
            'MacIntel'
        );
        await start('/dashboard/#!/main', {
            cards: ['PAUSE'],
            device: { showBookmarkDialog: true, showWelcomePage: true }
        });
        await settleDashboard();
        const dialog = wrapper!.find('.welcome-dialog');
        expect(dialog.exists()).toBe(true);
        expect(dialog.find('img[src="/img/AppleCmdSymbol200px.png"]').exists()).toBe(true);
        expect(dialog.text()).toContain('+ D');
        await findButton(dialog, 'Continue').trigger('click');
        await settleDashboard();
        expect(wrapper!.find('.welcome-dialog').exists()).toBe(false);
    });

    it('handles dialog dismissal via escape and replacement safely', async () => {
        await start('/dashboard/#!/main', { cards: ['USER'] });
        await findButton(wrapper!, 'Change PIN').trigger('click');
        await settleDashboard();
        expect(wrapper!.find('#change-pin-dialog').exists()).toBe(true);
        window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
        await nextTick();
        expect(wrapper!.find('#change-pin-dialog').exists()).toBe(false);
        expect(replaceSpy).not.toHaveBeenCalled();
        void nextTick;
    });
});
