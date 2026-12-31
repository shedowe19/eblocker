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
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import {
    DEFAULT_PROFILE,
    makeDashboardRoutes,
    settleDashboard,
    type DashboardRouteOptions
} from './dashboard-helpers';

function findButton(wrapper: VueWrapper | DOMWrapper<Element>, label: string) {
    const button = wrapper.findAll('button, a').find((candidate) => candidate.text().trim().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

describe('Dashboard advanced cards', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setLocation('/dashboard/#!/main');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch(makeDashboardRoutes()).fetchFn);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        vi.spyOn(console, 'warn').mockImplementation(() => undefined);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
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
        options: DashboardRouteOptions = {},
        route?: (routes: ReturnType<typeof makeDashboardRoutes>) => Record<string, MockHandler | MockResponseSpec>
    ): Promise<ReturnType<typeof createMockFetch>> {
        const base = makeDashboardRoutes(options);
        const routes = route ? route(base) : base;
        const mock = createMockFetch(routes);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(DashboardApp);
        await settleDashboard();
        return mock;
    }

    it('manages parental control actions, bonus time and time limit switch', async () => {
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        let internetBlocked = false;
        const mock = await start(
            { cards: ['PARENTAL_CONTROL'] },
            (routes) => {
                const baseProfile = { ...DEFAULT_PROFILE };
                return {
                    ...routes,
                    'GET /api/userprofile': () => ({ body: { ...baseProfile, internetBlocked } }),
                    'GET /api/dashboard/userprofiles': () => ({ body: [{ ...baseProfile, internetBlocked }] }),
                    'POST /api/dashboard/userprofile/inetnetaccess/2': (request) => {
                        internetBlocked = request.body === true;
                        return { body: {} };
                    }
                };
            }
        );
        const card = wrapper!.find('.dashboard-card-wrapper#PARENTAL_CONTROL');
        expect(card.text()).toContain('Parental Controls (Alice)');
        expect(card.text()).toContain('Online');
        expect(card.text()).toContain('Used time');
        expect(card.text()).toContain('Remaining time');
        expect(card.text()).toContain('Blocked Content:');
        expect(card.text()).toContain('News');
        expect(card.text()).toContain('00:00');

        await findButton(card, 'Lock Internet').trigger('click');
        await settleDashboard();
        expect(mock.find('POST', '/api/dashboard/userprofile/inetnetaccess/2')[0].body).toBe(true);

        await findButton(card, 'Unlock Internet').trigger('click');
        await settleDashboard();
        expect(mock.find('POST', '/api/dashboard/userprofile/inetnetaccess/2')[1].body).toBe(false);

        await findButton(card, '10').trigger('click');
        await settleDashboard();
        expect(mock.find('POST', '/api/dashboard/userprofile/bonustime/2')[0].body).toBe(10);

        const resetBonus = card.find('.pc-reset-bonus');
        expect(resetBonus.attributes('disabled')).toBeUndefined();
        await resetBonus.trigger('click');
        await settleDashboard();
        expect(mock.count('DELETE', '/api/dashboard/userprofile/bonustime/2')).toBe(1);

        const timeLimitsSwitch = card.find('.switch-input');
        await timeLimitsSwitch.setValue(false);
        await settleDashboard();
        expect(mock.find('POST', '/api/dashboard/userprofile/maxusage/2')[0].body).toBe(false);

        await findButton(card, 'Edit User').trigger('click');
        expect(openSpy).toHaveBeenCalledWith(
            'https://192.168.3.10:3443/#!/parentalcontrol/users/1',
            'eblocker.console',
            'noopener,noreferrer'
        );
    });

    it('activates and deactivates Tor, renews identity and shows activation dialog', async () => {
        const mock = await start({ cards: ['ANONYMIZATION'], productFeatures: ['BAS', 'PRO', 'FAM', 'WOL'] });
        const card = wrapper!.find('.dashboard-card-wrapper#ANONYMIZATION');
        expect(card.text()).toContain('IP Anonymization');
        expect(card.text()).toContain('Device cloaking');
        const select = card.find('.anon-profile-select select');
        const options = select.findAll('option').map((option) => option.text());
        expect(options).toEqual(['Tor Network', 'VPN Home']);
        await select.setValue(select.findAll('option')[0].element.value);
        await nextTick();
        const connect = card.findAll('.anon-profile-actions button').find((b) => b.text().includes('Connect'))!;
        expect(connect.attributes('disabled')).toBeUndefined();
        await connect.trigger('click');
        await settleDashboard();
        const torDialog = wrapper!.find('.tor-activation-dialog');
        expect(torDialog.exists()).toBe(true);
        expect(torDialog.text()).toContain('Activate Tor for this device');
        await torDialog.find('input[type="checkbox"]').setValue(true);
        await torDialog.find('form').trigger('submit');
        await settleDashboard();
        expect(mock.find('POST', '/api/dashboard/tor/device/showwarnings')[0].body).toEqual({ showWarnings: false });
        expect(mock.find('PUT', '/api/dashboard/tor/config')[0].body).toEqual({ sessionUseTor: true });
        expect(card.text()).toContain('Connected');
        expect(card.text()).toContain('Get new Tor ID');

        await findButton(card, 'Get new Tor ID').trigger('click');
        await settleDashboard();
        expect(mock.count('PUT', '/api/dashboard/tor/newidentity')).toBe(1);
        expect(wrapper!.text()).toContain('Tor identity renewed.');

        await findButton(card, 'Disconnect').trigger('click');
        await settleDashboard();
        expect(mock.find('PUT', '/api/dashboard/tor/config').slice(-1)[0].body).toEqual({ sessionUseTor: false });
    });

    it('connects and disconnects VPN profiles with polling and cancel ability', async () => {
        let vpnConnected = false;
        const mock = await start(
            { cards: ['ANONYMIZATION'] },
            (routes) => ({
                ...routes,
                'GET /api/dashboard/vpn/profiles/status/me': () => ({
                    body: vpnConnected
                        ? { active: true, up: true, profileId: 10 }
                        : { active: false, up: false }
                }),
                'PUT /api/dashboard/vpn/profiles/10/status/me': (request) => {
                    vpnConnected = request.body === true;
                    return { body: request.body };
                },
                'GET /api/dashboard/vpn/profiles/10/status': { body: { active: true, up: true } }
            })
        );
        const card = wrapper!.find('.dashboard-card-wrapper#ANONYMIZATION');
        const select = card.find('.anon-profile-select select');
        (select.element as HTMLSelectElement).selectedIndex = 1;
        await select.trigger('change');
        await nextTick();
        await findButton(card, 'Connect').trigger('click');
        await settleDashboard();
        expect(mock.find('PUT', '/api/dashboard/vpn/profiles/10/status/me')[0].body).toBe(true);
        expect(card.text()).toContain('Cancel');
        await vi.advanceTimersByTimeAsync(2000);
        await settleDashboard();
        await vi.advanceTimersByTimeAsync(2000);
        await settleDashboard();
        expect(mock.count('GET', '/api/dashboard/vpn/profiles/10/status')).toBeGreaterThanOrEqual(1);
        expect(card.text()).toContain('Connected');
        await findButton(card, 'Disconnect').trigger('click');
        await settleDashboard();
        expect(mock.find('PUT', '/api/dashboard/vpn/profiles/10/status/me').slice(-1)[0].body).toBe(false);
    });

    it('changes cloaking user agent and opens privacy check', async () => {
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        const mock = await start({ cards: ['ANONYMIZATION'] });
        const card = wrapper!.find('.dashboard-card-wrapper#ANONYMIZATION');
        const selects = card.findAll('select');
        expect(selects).toHaveLength(2);
        const agentSelect = selects[1];
        expect((agentSelect.element as HTMLSelectElement).value).toBe('Mac');
        await agentSelect.setValue('Custom');
        await nextTick();
        const customInput = card.find('.anon-custom-agent input');
        expect(customInput.exists()).toBe(true);
        expect((customInput.element as HTMLInputElement).value).toBe('Mozilla/5.0');
        await customInput.setValue('My Agent');
        await customInput.trigger('change');
        await settleDashboard();
        const put = mock.find('PUT', '/api/dashboard/useragent/cloaked').slice(-1)[0];
        expect(put.body).toEqual({
            deviceId: 1,
            userId: 1,
            userAgentName: 'Custom',
            userAgentValue: 'My Agent'
        });
        await findButton(card, 'Disable').trigger('click');
        await settleDashboard();
        expect(mock.find('PUT', '/api/dashboard/useragent/cloaked').slice(-1)[0].body)
            .toMatchObject({ userAgentName: 'Off' });
        await findButton(card, 'Check privacy status').trigger('click');
        expect(openSpy).toHaveBeenCalledWith(
            'https://eBlocker.org/en/privacy-check/',
            '_blank',
            'noopener,noreferrer'
        );
    });

    it('shows SSL status, toggles device SSL, handles certificates and wizard link', async () => {
        class FakeXhr {
            readyState = 0;
            status = 200;
            onreadystatechange: (() => void) | null = null;
            open(): void {}
            send(): void {
                this.readyState = 4;
                this.status = 200;
                if (this.onreadystatechange) {
                    this.onreadystatechange();
                }
            }
        }
        vi.stubGlobal('XMLHttpRequest', FakeXhr as unknown as typeof XMLHttpRequest);
        const mock = await start({
            cards: ['SSL'],
            profile: { controlmodeTime: false, controlmodeMaxUsage: false, controlmodeUrls: false },
            sslStatus: { executeSslBackgroundCheck: true }
        });
        await settleDashboard();
        const card = wrapper!.find('.dashboard-card-wrapper#SSL');
        expect(card.text()).toContain('HTTPS support');
        expect(card.find('.ssl-status-icon').attributes('title')).toBe('HTTPS support is activated for this device.');
        expect(card.text()).toContain('Certificate available:');
        expect(card.html()).toContain('eBlocker CA');
        const wizardLink = card.find('a[href="#!/httpsguide"]');
        expect(wizardLink.exists()).toBe(true);
        expect(wizardLink.attributes('aria-disabled')).toBe('false');

        await findButton(card, 'Deactivate HTTPS').trigger('click');
        await settleDashboard();
        expect(mock.find('POST', '/api/ssl/device/status')[0].body).toBe(false);
        expect(card.text()).toContain('Activate HTTPS');
        await findButton(card, 'Activate HTTPS').trigger('click');
        await settleDashboard();
        expect(mock.find('POST', '/api/ssl/device/status')[1].body).toBe(true);
    });

    it('shows renewal and uninstalled certificate options on SSL card', async () => {
        class FakeXhr {
            readyState = 0;
            status = 200;
            onreadystatechange: (() => void) | null = null;
            open(): void {}
            send(): void {
                this.readyState = 4;
                this.status = 200;
                if (this.onreadystatechange) {
                    this.onreadystatechange();
                }
            }
        }
        vi.stubGlobal('XMLHttpRequest', FakeXhr as unknown as typeof XMLHttpRequest);
        await start({
            cards: ['SSL'],
            profile: { controlmodeTime: false, controlmodeMaxUsage: false, controlmodeUrls: false },
            sslStatus: {
                executeSslBackgroundCheck: true,
                currentCertificateInstalled: false,
                renewalCertificateAvailable: true,
                renewalCertificateInstalled: false,
                renewalCertificate: { distinguishedName: { commonName: 'eBlocker Renewal CA' } },
                renewalCertificateEndDate: { year: 2027, month: 2, day: 1, daysTill: 400 },
                renewalCertSerialNumber: 'serial-2'
            }
        });
        await settleDashboard();
        const card = wrapper!.find('.dashboard-card-wrapper#SSL');
        expect(card.text()).toContain('Renewal certificate:');
        expect(card.text()).toContain('Add Certificate');
        const certLink = card.find('a[href="/api/ssl/caCertificate.crt"]');
        expect(certLink.exists()).toBe(true);
        expect(card.html()).toContain('A newer certificate is available');
        await certLink.trigger('click');
        await nextTick();
        expect(card.text()).toContain('Add Certificate');
        const renewalLink = card.find('a[href="/api/ssl/renewalCertificate.crt"]');
        expect(renewalLink.exists()).toBe(true);

        wrapper!.unmount();
        wrapper = undefined;
        const second = await start({
            cards: ['SSL'],
            profile: { controlmodeTime: false, controlmodeMaxUsage: false, controlmodeUrls: false },
            sslStatus: {
                executeSslBackgroundCheck: true,
                globalSslStatus: false,
                currentCertificateAvailable: false,
                renewalCertificateAvailable: false
            }
        });
        const card2 = wrapper!.find('.dashboard-card-wrapper#SSL');
        expect(card2.text()).toContain('Settings');
        expect(second.count('GET', '/api/ssl/status')).toBeGreaterThanOrEqual(1);
    });

    it('renders mobile card and reports missing host while downloading from the card', async () => {
        const mock = await start({
            cards: ['MOBILE'],
            extraRoutes: {
                'GET /api/dashboard/openvpn/status': { body: { isRunning: true, isFirstStart: false, host: '' } },
                'GET /api/dashboard/openvpn/filename/1/OTHER': { body: 'eblocker-other.ovpn' }
            }
        });
        const card = wrapper!.find('.dashboard-card-wrapper#MOBILE');
        expect(card.text()).toContain('eBlocker Mobile');
        expect(card.find('a[href="#!/mobileSetup"]').exists()).toBe(true);
        expect(card.find('a[target="_blank"]').attributes('rel')).toBe('noopener noreferrer');
        await findButton(card, 'Download').trigger('click');
        await settleDashboard();
        expect(wrapper!.text()).toContain('Please enter a hostname or IP address');
        expect(mock.count('DELETE', '/api/device/1')).toBe(0);
    });

    it('displays network info in console card, toggles additional IPs and opens console', async () => {
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        await start({ cards: ['CONSOLE'] });
        const card = wrapper!.find('.dashboard-card-wrapper#CONSOLE');
        expect(card.text()).toContain('192.168.3.10');
        expect(card.text()).toContain('192.168.3.1');
        expect(card.text()).toContain('192.168.3.50');
        expect(card.text()).not.toContain('fe80::1');
        await findButton(card, '1 Address').trigger('click');
        await nextTick();
        expect(card.text()).toContain('fe80::1');
        await findButton(card, 'Open settings').trigger('click');
        expect(openSpy).toHaveBeenCalledWith(
            'https://192.168.3.10:3443',
            'eblocker.console',
            'noopener,noreferrer'
        );
    });

    it('runs the connection test, exposes explanations and clears results', async () => {
        const mock = await start({ cards: ['CONNECTION_TEST'] });
        const card = wrapper!.find('.dashboard-card-wrapper#CONNECTION_TEST');
        expect(card.text()).toContain('Function test');
        await findButton(card, 'eBlocker function test').trigger('click');
        await nextTick();
        expect(card.text()).toContain('eBlocker function test running...');
        await vi.advanceTimersByTimeAsync(2000);
        await settleDashboard();
        expect(mock.count('GET', 'http://setup.eblocker.org/_check_/pattern-blocker')).toBe(1);
        expect(card.text()).toContain('Repeat');
        expect(card.text()).toContain('Clear');
        expect(card.text()).toContain('IPv6 filtering');
        expect(card.text()).toContain('not used');
        expect(card.text()).toContain('Domain Blocker (ads)');

        const toggles = card.findAll('.detail-toggle');
        expect(toggles.length).toBeGreaterThanOrEqual(1);
        const ipv6Detail = card.findAll('.connection-test-detail')
            .find((detail) => detail.text().includes('IPv6 filtering'))!;
        await ipv6Detail.find('.detail-toggle').trigger('click');
        await nextTick();
        expect(ipv6Detail.text()).toContain('There is no IPv6 connectivity on the eBlocker.');

        await findButton(card, 'Clear').trigger('click');
        await nextTick();
        expect(card.text()).toContain('eBlocker function test');
        expect(card.text()).not.toContain('IPv6 filtering');
    });

    it('explains a failed DNS firewall test with cache, DoH and DoT/VPN causes automatically', async () => {
        await start(
            { cards: ['CONNECTION_TEST'] },
            (routes) => ({
                ...routes,
                'GET http://dnscheck.eblocker.org/api/check/route': {
                    status: 301,
                    statusText: 'Moved Permanently',
                    body: ''
                }
            })
        );
        const card = wrapper!.find('.dashboard-card-wrapper#CONNECTION_TEST');
        await findButton(card, 'eBlocker function test').trigger('click');
        await nextTick();
        await vi.advanceTimersByTimeAsync(2000);
        await settleDashboard();

        const dnsDetail = card.findAll('.connection-test-detail')
            .find((detail) => detail.text().includes('DNS Firewall'))!;
        const toggle = dnsDetail.find('.detail-toggle');
        expect(toggle.attributes('aria-expanded')).toBe('true');
        expect(toggle.attributes('aria-label')).toBe('Test failed');

        const explanation = dnsDetail.find('.connection-test-details-box');
        expect(explanation.exists()).toBe(true);
        expect(explanation.findAll('li')).toHaveLength(3);
        const text = explanation.text();
        expect(text).toContain('cached DNS response');
        expect(text).toContain('Clear the DNS cache');
        expect(text).toContain('Secure DNS');
        expect(text).toContain('Edge, Chrome or Firefox');
        expect(text).toContain('DNS-over-TLS (DoT)');
        expect(text).toContain('Private DNS');
        expect(text).toContain('VPN');
    });

    it('shows an IPv6 connectivity warning instead of an error when eBlocker has IPv6 but the client test fails', async () => {
        await start(
            { cards: ['CONNECTION_TEST'] },
            (routes) => ({
                ...routes,
                'GET /api/dashboard/network/info': {
                    body: {
                        automatic: true,
                        ipAddress: '192.168.3.10',
                        gateway: '192.168.3.1',
                        userIpAddress: '192.168.3.50',
                        globalIp6AddressAvailable: true
                    }
                },
                'GET http://ipv6.eblocker.org/_check_/routing': { status: 500, body: 'failed' }
            })
        );
        const card = wrapper!.find('.dashboard-card-wrapper#CONNECTION_TEST');
        await findButton(card, 'eBlocker function test').trigger('click');
        await nextTick();
        await vi.advanceTimersByTimeAsync(2000);
        await settleDashboard();

        const ipv6Detail = card.findAll('.connection-test-detail')
            .find((detail) => detail.text().includes('IPv6 filtering'))!;
        const toggle = ipv6Detail.find('.detail-toggle');
        expect(toggle.exists()).toBe(true);
        expect(toggle.attributes('aria-label')).toBe('Warning');
        expect(toggle.find('img.content-warn').exists()).toBe(true);
        expect(toggle.find('img.content-warn').attributes('src')).toBe('/img/icons/ic_warning.svg');
        expect(ipv6Detail.find('.content-error').exists()).toBe(false);

        await toggle.trigger('click');
        await nextTick();
        expect(ipv6Detail.text()).toContain('There is no IPv6 connectivity.');
    });

    it('renders filter statistics chart and updates bins when clicking and switching tabs', async () => {
        const mock = await start({ cards: ['DNS_STATISTICS'] });
        const card = wrapper!.find('.dashboard-card-wrapper#DNS_STATISTICS');
        expect(card.text()).toContain('Blocker Statistics (device)');
        expect(mock.count('GET', '/api/filter/stats/device/1?numberOfBins=31&binSizeMinutes=2')).toBe(1);
        expect(card.findAll('.legend-values > div').map((el) => el.text())).toEqual(['55', '30', '20', '5']);
        expect(card.findAll('.chart-series polyline')).toHaveLength(3);
        expect(card.findAll('.chart-pie-svg path').length).toBeGreaterThanOrEqual(1);
        expect(card.findAll('.chart-x-hits rect')).toHaveLength(2);

        await card.findAll('.chart-x-hits rect')[0].trigger('click');
        await nextTick();
        expect(card.findAll('.legend-values > div').map((el) => el.text())).toEqual(['6', '3', '2', '1']);

        const tabs = card.findAll('.statistics-tab');
        await tabs[1].trigger('click');
        await settleDashboard();
        expect(mock.count('GET', '/api/filter/stats/device/1?numberOfBins=25&binSizeMinutes=60')).toBe(1);
        expect(card.findAll('.legend-values > div').map((el) => el.text())).toEqual(['35', '20', '10', '5']);
        await card.findAll('.statistics-tab')[2].trigger('click');
        await settleDashboard();
        expect(mock.count('GET', '/api/filter/stats/device/1?numberOfBins=31&binSizeMinutes=360')).toBe(1);
        expect(card.findAll('.legend-values > div').map((el) => el.text())).toEqual(['105', '50', '40', '15']);
    });

    it('uses the total blocked count for the percentage when categories are omitted', async () => {
        await start({ cards: ['BLOCKER_STATISTICS_TOTAL'] }, (routes) => ({
            ...routes,
            'GET /api/filter/totalStats': {
                body: {
                    begin: 1765000000,
                    summary: {
                        queries: 100,
                        blockedQueries: 22,
                        blockedQueriesByReason: { TRACKERS: 10 }
                    }
                }
            }
        }));
        const card = wrapper!.find('.dashboard-card-wrapper#BLOCKER_STATISTICS_TOTAL');
        const values = card.findAll('.stats-value').map((el) => el.text().replace(/\u2008/g, ' '));
        expect(values).toEqual(['100', '22', '10', '0', '0', '0', '22.0%']);
    });

    it('renders total blocker statistics, top domains tabs and resets statistics', async () => {
        const mock = await start({ cards: ['BLOCKER_STATISTICS_TOTAL'] });
        const card = wrapper!.find('.dashboard-card-wrapper#BLOCKER_STATISTICS_TOTAL');
        expect(card.text()).toContain('Blocker Statistics (total)');
        const values = card.findAll('.stats-value').map((el) => el.text().replace(/\u2008/g, ' '));
        expect(values).toEqual(['1 000', '315', '200', '100', '5', '10', '31.5%']);
        expect(card.text()).toContain('Top 25 blocked domains for this device');
        expect(card.text()).toContain('tracker.example');
        expect(card.text()).toContain('5');
        const tabs = card.findAll('.statistics-tab');
        expect(tabs.map((tab) => tab.text())).toEqual(['Trackers', 'Ads']);
        await tabs[1].trigger('click');
        await nextTick();
        await nextTick();
        expect(card.text()).toContain('ads.example');
        expect(card.text()).toContain('3');

        await findButton(card, 'Reset').trigger('click');
        await settleDashboard();
        expect(mock.count('DELETE', '/api/filter/blockeddomains/1')).toBe(1);
        expect(card.text()).not.toContain('Top 25 blocked domains for this device');
    });

    it('shows FragFINN iframe only when online and sanitizes embedded HTML', async () => {
        await start({ cards: ['FRAG_FINN'] });
        const card = wrapper!.find('.dashboard-card-wrapper#FRAG_FINN');
        expect(card.text()).toContain('Search with FragFINN');
        const iframe = card.find('iframe');
        expect(iframe.exists()).toBe(true);
        expect(iframe.attributes('src')).toBe('https://search.example/embed');
        expect(card.html()).not.toContain('<script');

        wrapper!.unmount();
        wrapper = undefined;
        await start(
            { cards: ['FRAG_FINN'] },
            (routes) => ({
                ...routes,
                'GET /api/dashboard/searchEngineConfig': {
                    body: {
                        en: { title: 'Search', text: 'Text', iframe: '<iframe src="javascript:alert(1)"></iframe><script>alert(1)</script>' }
                    }
                }
            })
        );
        const card2 = wrapper!.find('.dashboard-card-wrapper#FRAG_FINN');
        expect(card2.find('iframe').exists()).toBe(false);
        expect(card2.text()).toContain('You are currently offline.');
        expect(card2.html()).not.toContain('<script>alert(1)</script>');
    });
});
