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
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings, type SettingsRouteOptions } from './settings-helpers';

describe('Settings Vue app - SSL, DNS, network and mobile pages', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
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
        document.body.innerHTML = '';
    });

    async function start(
        hash: string,
        routes: Record<string, MockHandler | MockResponseSpec>,
        extra: SettingsRouteOptions = {}
    ) {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        setLocation('/settings/' + hash);
        const mock = createMockFetch({ ...makeSettingsRoutes(extra), ...routes }, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    it('toggles HTTPS support through the SSL wizard, toggles ATA and warns when disabling HTTPS', async () => {
        let sslEnabled = false;
        let ataEnabled = false;
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/ssl/status': () => ({ body: sslEnabled }),
            'POST /api/adminconsole/ssl/status': (request: any) => {
                sslEnabled = request.body.enabled === true;
                return { body: {} };
            },
            'GET /api/adminconsole/ssl/certs/status': { body: true },
            'GET /api/adminconsole/ata/status': () => ({ body: ataEnabled }),
            'POST /api/adminconsole/ata/status': (request: any) => {
                ataEnabled = request.body === true;
                return { body: ataEnabled };
            }
        };
        const devices = [
            { id: 1, name: 'Laptop', ipAddresses: ['192.168.3.50'], enabled: true, filterMode: 'ADVANCED', iconMode: 'ON', isEblocker: false, isGateway: false }
        ];
        const mock = await start('#!/https/status', routes, { devices });
        const switches = () => wrapper!.findAll('.settings-ssl-view input[type="checkbox"]');
        expect((switches()[0].element as HTMLInputElement).checked).toBe(false);
        expect(wrapper!.find('.settings-ssl-view').text()).toContain('HTTPS support deactivated');
        const disabledView = wrapper!.find('.settings-ssl-view');
        expect(disabledView.text()).not.toContain('<br');
        expect(disabledView.text()).not.toContain('<a');
        expect(disabledView.find('.settings-muted br').exists()).toBe(true);
        const docsLink = disabledView.get('a[href="https://eblocker.org/docs/which-functions-require-the-activation-of-https-ssl/"]');
        expect(docsLink.text()).toBe('advanced functions of the eBlocker');
        expect(docsLink.attributes('target')).toBe('_blank');
        expect(docsLink.attributes('rel')).toBe('noopener noreferrer');

        // Enabling opens the SSL wizard; existing certificates can be enabled directly.
        await switches()[0].setValue(true);
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('HTTPS support for your eBlocker');
        await wrapper!.get('.settings-dialog .eb-button-primary').trigger('click');
        await settleSettings();
        expect(mock.find('POST', '/api/adminconsole/ssl/status')[0].body).toEqual({ enabled: true });
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect((switches()[0].element as HTMLInputElement).checked).toBe(true);
        expect(wrapper!.find('.settings-ssl-view').text()).toContain('HTTPS support activated');

        // Auto Trust App switch is visible while HTTPS is enabled.
        expect(switches()).toHaveLength(2);
        await switches()[1].setValue(true);
        await settleSettings();
        expect(mock.find('POST', '/api/adminconsole/ata/status')[0].body).toBe(true);
        expect((switches()[1].element as HTMLInputElement).checked).toBe(true);
        await nextTick();
        const enabledView = wrapper!.find('.settings-ssl-view');
        expect(enabledView.text()).not.toContain('<b>');
        expect(enabledView.text()).not.toContain('<ol>');
        expect(enabledView.findAll('.settings-info-list b')).toHaveLength(4);
        const trustedDomainsLink = enabledView.get('a[href="#!/https/trustedapps/9997"]');
        expect(trustedDomainsLink.text()).toBe('Review the trusted domains');
        expect(trustedDomainsLink.attributes('target')).toBeUndefined();
        expect(enabledView.text()).toContain('added by Auto Trust App');

        // Disabling with an active pattern-blocker/controlbar device shows an information dialog.
        await switches()[0].setValue(false);
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Please note');
        expect(wrapper!.find('.settings-dialog').text()).toContain('The ControlBar and the pattern blocker are enabled');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        const statusPosts = mock.find('POST', '/api/adminconsole/ssl/status');
        expect(statusPosts[statusPosts.length - 1].body).toEqual({ enabled: false });
        expect((switches()[0].element as HTMLInputElement).checked).toBe(false);
        expect(wrapper!.find('.settings-ssl-view').text()).toContain('HTTPS support deactivated');
    });

    it('loads SSL failures, marks suggested apps as trusted, preserves recordings and honors disabled recording on deep links', async () => {
        const apps = [
            {
                id: 5, name: 'App Five', description: { en: 'Five' }, builtin: false, enabled: false, hidden: false,
                whitelistedDomainsIps: [], source: 'CUSTOM', modified: true
            }
        ];
        const devices = [
            { id: 1, name: 'Laptop', ipAddresses: ['192.168.3.50'] }
        ];
        const errorsResponse = {
            modules: {
                '5': { deviceIds: [1], domains: ['a.com', 'b.com'], lastOccurrence: 1766000000 }
            },
            domains: {
                'example.com': { deviceIds: [1], lastOccurrence: 1766000000 }
            }
        };
        let recordingEnabled = true;
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/ssl/errors/recording': () => ({ body: { enabled: recordingEnabled } }),
            'PUT /api/adminconsole/ssl/errors/recording': (request: any) => {
                recordingEnabled = request.body.enabled === true;
                return { body: request.body };
            },
            'GET /api/adminconsole/ssl/errors': { body: errorsResponse },
            'DELETE /api/adminconsole/ssl/errors': { body: {} },
            'GET /api/adminconsole/trustedapps/all': { body: apps },
            'PUT /api/adminconsole/trustedapps/enable': (request: any) => ({ body: request.body })
        };
        const mock = await start('#!/https/fails', routes, { devices });
        const failsView = wrapper!.find('.settings-ssl-fails');
        const recordingDescription = failsView.get('.config-frame p');
        expect(recordingDescription.text()).toContain('Sometimes, apps or websites do not function correctly');
        expect(recordingDescription.text()).not.toContain('<br');
        expect(recordingDescription.findAll('br').length).toBeGreaterThanOrEqual(3);
        expect(failsView.text()).not.toContain('<br');
        expect(failsView.text()).not.toContain('<p>');
        expect(wrapper!.find('.settings-ssl-fails').text()).toContain('App Five');
        expect(wrapper!.find('.settings-ssl-fails').text()).toContain('a.com');
        expect(wrapper!.find('.settings-ssl-fails').text()).toContain('b.com');
        expect(wrapper!.find('.settings-ssl-fails').text()).toContain('Laptop (192.168.3.50)');
        expect(wrapper!.find('.settings-ssl-fails').text()).toContain('example.com');

        // Enter edit mode in the apps table and mark App Five as trusted.
        const firstActionBar = wrapper!.findAll('.settings-action-bar')[0];
        await firstActionBar.findAll('.eb-button-flat')
            .find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        await wrapper!.findAll('.settings-table')[0].get('tbody input[type="checkbox"]').setValue(true);
        await wrapper!.findAll('.settings-action-bar')[0].findAll('button')
            .find((button) => button.text().includes('Mark as trusted'))!.trigger('click');
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/trustedapps/enable')[0].body).toEqual({
            setEnabled: 'true', id: '5'
        });

        expect(wrapper!.get('.history-notice').text()).toContain('Developer Mode');
        const toggle = wrapper!.get('.settings-ssl-fails input[type="checkbox"]');
        await toggle.setValue(false);
        await settleSettings();
        await toggle.setValue(true);
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/ssl/errors')).toBe(0);
        expect(wrapper!.find('.settings-ssl-fails').text()).toContain('App Five');

        // A deep link with recording disabled must reflect the backend setting.
        recordingEnabled = false;
        const disabledMock = await start('#!/https/fails', routes, { devices });
        expect(disabledMock.count('GET', '/api/adminconsole/ssl/errors/recording')).toBe(1);
        expect((wrapper!.get('.settings-ssl-fails input[type="checkbox"]').element as HTMLInputElement).checked).toBe(false);
        expect(wrapper!.find('.settings-ssl-fails').text()).not.toContain('App Five');
    });

    it('changes DNS mode, follows custom DNS list link and flushes the cache', async () => {
        let capturedConfig: Record<string, any> = {
            defaultResolver: 'dhcp',
            dhcpNameServers: ['192.168.3.1'],
            customNameServers: []
        };
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/dns/status': { body: true },
            'GET /api/adminconsole/dns/config/resolvers': () => ({ body: capturedConfig }),
            'PUT /api/adminconsole/dns/config/resolvers': (request: any) => {
                const body = request.body as Record<string, any>;
                capturedConfig = {
                    defaultResolver: body.defaultResolver,
                    customResolverMode: body.customResolverMode,
                    customNameServers: body.customNameServers || [],
                    dhcpNameServers: ['192.168.3.1']
                };
                return { body: capturedConfig };
            }
        };
        const mock = await start('#!/dns/status', routes, { extraRoutes: {
            'GET /api/adminconsole/dns/stats?hours=24': { body: { nameServerStats: [] } }
        }});
        expect(wrapper!.find('.settings-dns-status').text()).toContain('Forwarding of DNS requests:');
        const bypassHint = wrapper!.find('.settings-dns-status-bypass-hint');
        expect(bypassHint.exists()).toBe(true);
        expect(bypassHint.text()).toContain('UDP port 53');
        expect(bypassHint.text()).toContain('port 853');
        expect(bypassHint.text()).toContain('use-application-dns.net');
        expect(bypassHint.text()).toContain('Firefox');
        expect(bypassHint.text()).toContain('Chrome and Edge');
        expect(bypassHint.text()).toContain('Secure DNS');
        const radios = () => wrapper!.findAll('.settings-dns-status input[type="radio"]');
        const customRadio = radios().find((radio) => (radio.element as HTMLInputElement).value === 'custom')!;
        await customRadio.setValue(true);
        await settleSettings();
        const putRequest = mock.find('PUT', '/api/adminconsole/dns/config/resolvers')[0];
        expect(putRequest.body).toMatchObject({ defaultResolver: 'custom', customResolverMode: 'given' });
        expect(wrapper!.find('.settings-notification').text()).toContain('Successfully saved configuration');

        const goCustom = wrapper!.findAll('.settings-dns-status button')
            .find((button) => button.text().includes('Go to custom list'))!;
        expect(goCustom.attributes('disabled')).toBeUndefined();
        await goCustom.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/dns/server');

        // Flush cache is available on the DNS status page.
        wrapper!.unmount();
        wrapper = undefined;
        setLocation('/settings/#!/dns/status');
        const cacheMock = createMockFetch({
            ...makeSettingsRoutes(),
            ...routes,
            'DELETE /api/adminconsole/dns/cache': { body: { requested: true, confirmed: true } }
        }, settingsFallback);
        vi.stubGlobal('fetch', cacheMock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        // Mode is cached in-memory from the previous start only within the same app instance;
        // this fresh mount loads DHCP mode, so switch to custom before flushing.
        const freshCustom = wrapper!.findAll('.settings-dns-status input[type="radio"]')
            .find((radio) => (radio.element as HTMLInputElement).value === 'custom')!;
        await freshCustom.setValue(true);
        await settleSettings();
        const flushButton = wrapper!.findAll('.settings-dns-status button')
            .find((button) => button.text().includes('Empty DNS Cache'))!;
        await flushButton.trigger('click');
        await settleSettings();
        expect(cacheMock.count('DELETE', '/api/adminconsole/dns/cache')).toBe(1);
        expect(wrapper!.find('.settings-notification-region').text()).toContain('Successfully flushed the DNS cache');
        expect(flushButton.attributes('disabled')).toBeUndefined();
    });

    it('re-enables the DNS cache flush button after an HTTP 500 and shows the error', async () => {
        let deleteCalls = 0;
        let resolveFirst!: (spec: MockResponseSpec) => void;
        const firstRequest = new Promise<MockResponseSpec>((resolve) => { resolveFirst = resolve; });
        const mock = await start('#!/dns/status', {
            'DELETE /api/adminconsole/dns/cache': () => {
                deleteCalls++;
                if (deleteCalls === 1) {
                    return firstRequest;
                }
                return { body: { requested: true, confirmed: false } };
            }
        });
        const flushButton = () => wrapper!.findAll('.settings-dns-status button')
            .find((button) => button.text().includes('Empty DNS Cache'))!;

        await flushButton().trigger('click');
        await settleSettings();
        expect(flushButton().attributes('disabled')).toBeDefined();
        expect(mock.count('DELETE', '/api/adminconsole/dns/cache')).toBe(1);

        resolveFirst({ status: 500, statusText: 'Internal Server Error', body: 'flush failed' });
        await settleSettings();
        expect(flushButton().attributes('disabled')).toBeUndefined();
        const alert = wrapper!.find('.settings-notification.notification-error');
        expect(alert.exists()).toBe(true);
        expect(alert.attributes('role')).toBe('alert');
        expect(alert.text()).toContain('Unable to flush DNS Cache.');
        expect(wrapper!.find('.settings-notification-region').text()).not.toContain('Successfully flushed the DNS cache');

        await flushButton().trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/dns/cache')).toBe(2);
        expect(flushButton().attributes('disabled')).toBeUndefined();
        expect(wrapper!.find('.settings-notification-region').text()).toContain('Cache flush requested');
    });

    it('reports only "Leerung angefordert" until the DNS service confirms the cache flush', async () => {
        const mock = await start('#!/dns/status', {
            'DELETE /api/adminconsole/dns/cache': { body: { requested: true, confirmed: false } }
        }, { localeLanguage: 'de' });
        const flushButton = wrapper!.findAll('.settings-dns-status button')
            .find((button) => button.text().includes('DNS-Cache leeren'))!;
        await flushButton.trigger('click');
        await settleSettings();

        expect(mock.count('DELETE', '/api/adminconsole/dns/cache')).toBe(1);
        const region = wrapper!.find('.settings-notification-region').text();
        expect(region).toContain('Leerung angefordert');
        expect(region).not.toContain('erfolgreich geleert');
        expect(flushButton.attributes('disabled')).toBeUndefined();
    });

    it('treats a legacy empty DNS cache flush response as requested, not confirmed', async () => {
        const mock = await start('#!/dns/status', {
            'DELETE /api/adminconsole/dns/cache': { body: {} }
        });
        const flushButton = wrapper!.findAll('.settings-dns-status button')
            .find((button) => button.text().includes('Empty DNS Cache'))!;
        await flushButton.trigger('click');
        await settleSettings();

        expect(mock.count('DELETE', '/api/adminconsole/dns/cache')).toBe(1);
        const region = wrapper!.find('.settings-notification-region').text();
        expect(region).toContain('Cache flush requested');
        expect(region).not.toContain('Successfully flushed the DNS cache');
        expect(flushButton.attributes('disabled')).toBeUndefined();
    });

    it('configures DNSSEC, DoT and DoH modes and shows transport and validation status', async () => {
        let dnsConfig: Record<string, any> = {
            defaultResolver: 'dhcp',
            customResolverMode: 'default',
            dhcpNameServers: ['192.168.3.1'],
            customNameServers: []
        };
        const putBodies: Array<Record<string, any>> = [];
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/dns/status': { body: true },
            'GET /api/adminconsole/dns/config/resolvers': () => ({ body: dnsConfig }),
            'PUT /api/adminconsole/dns/config/resolvers': (request: any) => {
                const body = request.body as Record<string, any>;
                putBodies.push(JSON.parse(JSON.stringify(body)));
                dnsConfig = { ...body, dhcpNameServers: ['192.168.3.1'] };
                return { body: dnsConfig };
            },
            'GET /api/adminconsole/dns/stats?hours=24': { body: { nameServerStats: [] } }
        };
        await start('#!/dns/status', routes);
        const radios = () => wrapper!.findAll('.settings-dns-status input[type="radio"]');
        const radio = (value: string) => radios().find((entry) => (entry.element as HTMLInputElement).value === value)!;
        expect(radio('secure')).toBeDefined();
        expect(radio('dot')).toBeDefined();
        expect(radio('doh')).toBeDefined();
        const statusText = wrapper!.find('.settings-dns-status').text();
        expect(statusText).toContain('DNSSEC validation (unencrypted DNS)');
        expect(statusText).toContain('DNS-over-TLS (DoT)');
        expect(statusText).toContain('DNS-over-HTTPS (DoH)');
        expect(statusText).toContain('Open DNSSEC server list');

        await radio('secure').setValue(true);
        await settleSettings();
        expect(putBodies[putBodies.length - 1]).toMatchObject({
            defaultResolver: 'secure',
            secureDns: {
                transport: 'plain',
                provider: 'quad9',
                validateDnssec: true,
                plainServers: expect.arrayContaining(['9.9.9.9', '2620:fe::fe'])
            }
        });
        let summary = wrapper!.find('.settings-dns-status-summary').text();
        expect(summary).toContain('Connection to DNS provider');
        expect(summary).toContain('Unencrypted (DNS)');
        expect(summary).toContain('DNSSEC validation');
        expect(summary).toContain('Enabled');

        await radio('dot').setValue(true);
        await settleSettings();
        expect(putBodies[putBodies.length - 1]).toMatchObject({
            defaultResolver: 'dot',
            secureDns: {
                transport: 'plain',
                validateDnssec: true,
                dotServers: expect.arrayContaining(['9.9.9.9|dns.quad9.net', '2620:fe::fe|dns.quad9.net'])
            }
        });
        expect(wrapper!.find('.settings-dns-status-dnssec').text()).toContain('Validate DNSSEC locally');
        summary = wrapper!.find('.settings-dns-status-summary').text();
        expect(summary).toContain('DNS-over-TLS (DoT)');
        expect(summary).toContain('Enabled');
        const listButtons = () => wrapper!.findAll('.settings-dns-status button');
        expect(listButtons().find((button) => button.text().includes('Open DNSSEC server list'))!.attributes('disabled')).toBeDefined();
        expect(listButtons().find((button) => button.text().includes('Open DoT server list'))!.attributes('disabled')).toBeUndefined();

        const dnssecCheckbox = wrapper!.find('.settings-dns-status-dnssec input[type="checkbox"]');
        await dnssecCheckbox.setValue(false);
        await settleSettings();
        expect((putBodies[putBodies.length - 1].secureDns as Record<string, any>).validateDnssec).toBe(false);
        summary = wrapper!.find('.settings-dns-status-summary').text();
        expect(summary).toContain('Disabled');

        await radio('doh').setValue(true);
        await settleSettings();
        expect(putBodies[putBodies.length - 1]).toMatchObject({
            defaultResolver: 'doh',
            secureDns: {
                validateDnssec: false,
                dohServers: expect.arrayContaining(['https://9.9.9.9/dns-query|dns.quad9.net'])
            }
        });
        summary = wrapper!.find('.settings-dns-status-summary').text();
        expect(summary).toContain('DNS-over-HTTPS (DoH)');
        expect(summary).toContain('Disabled');
        await listButtons().find((button) => button.text().includes('Open DoH server list'))!.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/dns/dohserver');
    });

    it('shows an error and reloads DNS configuration when saving fails', async () => {
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/dns/status': { body: true },
            'GET /api/adminconsole/dns/config/resolvers': {
                body: { defaultResolver: 'dhcp', dhcpNameServers: ['192.168.3.1'], customNameServers: [] }
            },
            'PUT /api/adminconsole/dns/config/resolvers': { status: 400, body: 'invalid' },
            'GET /api/adminconsole/dns/stats?hours=24': { body: { nameServerStats: [] } }
        };
        const mock = await start('#!/dns/status', routes);
        const initialLoads = mock.count('GET', '/api/adminconsole/dns/config/resolvers');
        const customRadio = wrapper!.findAll('.settings-dns-status input[type="radio"]')
            .find((radio) => (radio.element as HTMLInputElement).value === 'custom')!;
        await customRadio.setValue(true);
        await settleSettings();
        expect(mock.count('GET', '/api/adminconsole/dns/config/resolvers')).toBe(initialLoads + 1);
        expect(wrapper!.find('.settings-notification-region').text()).toContain('Could not save DNS settings.');
        expect((wrapper!.find('.settings-dns-status input[type="radio"][value="dhcp"]').element as HTMLInputElement).checked).toBe(true);
    });

    it('edits independent DNSSEC, DoT and DoH server lists and selection strategies', async () => {
        let dnsConfig: Record<string, any> = {
            defaultResolver: 'dhcp',
            customResolverMode: 'default',
            dhcpNameServers: ['192.168.3.1'],
            customNameServers: []
        };
        const putBodies: Array<Record<string, any>> = [];
        const testedServers: string[] = [];
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/dns/status': { body: true },
            'GET /api/adminconsole/dns/config/resolvers': () => ({ body: dnsConfig }),
            'PUT /api/adminconsole/dns/config/resolvers': (request: any) => {
                const body = request.body as Record<string, any>;
                putBodies.push(JSON.parse(JSON.stringify(body)));
                dnsConfig = { ...body, dhcpNameServers: ['192.168.3.1'] };
                return { body: dnsConfig };
            },
            'POST /api/adminconsole/dns/config/resolvers/test': (request: any) => {
                testedServers.push(request.body.server);
                return { body: { reachable: true, responseTimeMs: 2 } };
            },
            'GET /api/adminconsole/dns/stats?hours=24': {
                body: {
                    nameServerStats: [{
                        nameServer: '9.9.9.9|dns.quad9.net',
                        rating: 'GOOD',
                        responseTimeRating: 'FAST',
                        reliabilityRating: 'HIGH'
                    }]
                }
            }
        };
        await start('#!/dns/dotserver', routes);
        expect(wrapper!.find('.settings-dns-server-dot').exists()).toBe(true);
        const dotView = wrapper!.find('.settings-dns-server-dot');
        expect(dotView.text()).toContain('9.9.9.9|dns.quad9.net');
        expect(dotView.text()).toContain('2620:fe::fe|dns.quad9.net');
        expect(dotView.text()).toContain('Select DNS servers by');
        expect(dotView.text()).toContain('Format: IP|TLS certificate name or hostname|TLS certificate name');
        expect(dotView.text()).toContain('suinku6xnj.dns.controld.com|dns.controld.com');
        expect(dotView.text()).toContain('Hostnames are resolved by eBlocker via the configured DNS resolvers');
        expect(wrapper!.find('.settings-tabs').text()).toContain('DNSSEC servers');
        expect(wrapper!.find('.settings-tabs').text()).toContain('DoT servers');
        expect(wrapper!.find('.settings-tabs').text()).toContain('DoH servers');
        expect((dotView.get('select').element as HTMLSelectElement).value).toBe('default');

        await dotView.get('.settings-action-bar button.eb-button-primary').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Server IP or hostname (DoH: HTTPS URL) | TLS certificate name (optional for hostname)');
        expect(wrapper!.find('.settings-dialog').text()).toContain('9.9.9.9|dns.quad9.net');
        await wrapper!.findAll('.settings-dialog input')[0].setValue('suinku6xnj.dns.controld.com|dns.controld.com');
        await wrapper!.findAll('.settings-dialog input')[1].setValue('1');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(testedServers).toEqual([]);
        expect(putBodies).toHaveLength(1);
        expect(putBodies[0]).toMatchObject({
            defaultResolver: 'dhcp',
            customNameServers: [],
            secureDns: {
                dotMode: 'default',
                plainMode: 'default',
                dohMode: 'default'
            }
        });
        const secureAfterAdd = putBodies[0].secureDns as Record<string, any>;
        expect(secureAfterAdd.dotServers).toEqual([
            '9.9.9.9|dns.quad9.net',
            'suinku6xnj.dns.controld.com|dns.controld.com',
            '149.112.112.112|dns.quad9.net',
            '2620:fe::fe|dns.quad9.net',
            '2620:fe::9|dns.quad9.net'
        ]);
        expect(secureAfterAdd.plainServers).toHaveLength(4);
        expect(secureAfterAdd.dohServers).toHaveLength(4);
        expect(wrapper!.find('.settings-dns-server-dot').text()).toContain('suinku6xnj.dns.controld.com|dns.controld.com');

        await wrapper!.get('.settings-dns-server-dot select').setValue('round_robin');
        await settleSettings();
        expect(putBodies).toHaveLength(2);
        expect((putBodies[1].secureDns as Record<string, any>).dotMode).toBe('round_robin');
        expect((putBodies[1].secureDns as Record<string, any>).dotServers).toEqual(secureAfterAdd.dotServers);

        await start('#!/dns/dnssecserver', routes);
        const plainView = wrapper!.find('.settings-dns-server-plain');
        expect(plainView.exists()).toBe(true);
        expect(plainView.text()).toContain('9.9.9.9');
        expect(plainView.text()).toContain('2620:fe::fe');
        expect(plainView.text()).toContain('DNSSEC answers are validated locally by Unbound');
        await plainView.get('select').setValue('random');
        await settleSettings();
        const plainPut = putBodies[putBodies.length - 1];
        expect(plainPut).toMatchObject({ defaultResolver: 'dhcp', secureDns: { plainMode: 'random', dotMode: 'round_robin' } });
        expect((plainPut.secureDns as Record<string, any>).dotServers).toEqual(secureAfterAdd.dotServers);

        await start('#!/dns/dohserver', routes);
        const dohView = wrapper!.find('.settings-dns-server-doh');
        expect(dohView.exists()).toBe(true);
        expect(dohView.text()).toContain('https://9.9.9.9/dns-query|dns.quad9.net');
        expect(dohView.text()).toContain('https://[2620:fe::fe]/dns-query|dns.quad9.net');
        expect(dohView.text()).toContain('Format: https://IP/dns-query|TLS certificate name or https://hostname/dns-query|TLS certificate name');
        expect(dohView.text()).toContain('https://dns.quad9.net/dns-query|dns.quad9.net');
        expect(dohView.text()).toContain('Control D /<id>');
        expect(dohView.text()).toContain('Hostnames are resolved by eBlocker via the configured DNS resolvers');
    });

    it('tests custom DNS servers before saving and allows saving unreachable servers after confirmation', async () => {
        let customConfig: Record<string, any> = {
            defaultResolver: 'custom',
            customResolverMode: 'given',
            dhcpNameServers: ['192.168.3.1'],
            customNameServers: ['1.1.1.1']
        };
        const testBodies: Array<Record<string, any>> = [];
        let reachable = true;
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/dns/status': { body: true },
            'GET /api/adminconsole/dns/config/resolvers': () => ({ body: customConfig }),
            'PUT /api/adminconsole/dns/config/resolvers': (request: any) => {
                const body = request.body as Record<string, any>;
                customConfig = {
                    defaultResolver: body.defaultResolver,
                    customResolverMode: body.customResolverMode,
                    customNameServers: body.customNameServers || [],
                    dhcpNameServers: ['192.168.3.1']
                };
                return { body: customConfig };
            },
            'POST /api/adminconsole/dns/config/resolvers/test': (request: any) => {
                testBodies.push(request.body);
                return {
                    body: {
                        reachable,
                        responseTimeMs: 4,
                        error: reachable ? undefined : 'timeout'
                    }
                };
            },
            'GET /api/adminconsole/dns/stats?hours=24': { body: { nameServerStats: [] } }
        };
        const mock = await start('#!/dns/server', routes);
        expect(wrapper!.find('.settings-dns-server').text()).toContain('1.1.1.1');

        await wrapper!.find('.settings-action-bar button.eb-button-primary').trigger('click');
        await nextTick();
        await wrapper!.findAll('.settings-dialog input')[0].setValue('9.9.9.9');
        await wrapper!.findAll('.settings-dialog input')[1].setValue('2');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(testBodies[testBodies.length - 1]).toEqual({ server: '9.9.9.9' });
        expect(mock.count('PUT', '/api/adminconsole/dns/config/resolvers')).toBe(1);
        expect((mock.find('PUT', '/api/adminconsole/dns/config/resolvers')[0].body as Record<string, any>).customNameServers)
            .toEqual(['1.1.1.1', '9.9.9.9']);

        reachable = false;
        await wrapper!.find('.settings-action-bar button.eb-button-primary').trigger('click');
        await nextTick();
        await wrapper!.findAll('.settings-dialog input')[0].setValue('8.8.4.4');
        await wrapper!.findAll('.settings-dialog input')[1].setValue('3');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').text()).toContain('did not respond');
        expect(testBodies[testBodies.length - 1]).toEqual({ server: '8.8.4.4' });
        expect(mock.count('PUT', '/api/adminconsole/dns/config/resolvers')).toBe(1);

        const saveAnyway = wrapper!.findAll('.settings-dialog button[type="submit"]')
            .find((button) => button.text().includes('Save anyway'))!;
        expect(saveAnyway).toBeDefined();
        await saveAnyway.trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(mock.count('PUT', '/api/adminconsole/dns/config/resolvers')).toBe(2);
        expect((mock.find('PUT', '/api/adminconsole/dns/config/resolvers')[1].body as Record<string, any>).customNameServers)
            .toEqual(['1.1.1.1', '9.9.9.9', '8.8.4.4']);
        expect(wrapper!.find('.settings-dns-server').text()).toContain('8.8.4.4');
    });

    it('adds and removes local DNS records through the DNS record dialog', async () => {
        let records: Array<Record<string, any>> = [
            { name: 'local', ipAddress: '192.168.3.10', builtin: true },
            { name: 'custom', ipAddress: '192.168.3.20' }
        ];
        const putBodies: Array<Array<Record<string, any>>> = [];
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/featuretoggle/ip6': { body: true },
            'GET /api/adminconsole/dns/config/records': () => ({ body: records }),
            'PUT /api/adminconsole/dns/config/records': (request: any) => {
                const customRecords = request.body as Array<Record<string, any>>;
                putBodies.push(customRecords);
                records = [...records.filter((record) => record.builtin === true), ...customRecords];
                return { body: records };
            }
        };
        const mock = await start('#!/dns/local', routes);
        expect(wrapper!.find('.settings-dns-local').text()).toContain('local');
        expect(wrapper!.find('.settings-dns-local').text()).toContain('custom');
        expect(wrapper!.find('.settings-dns-local').text()).toContain('IPv6 address');

        await wrapper!.find('.settings-action-bar button.eb-button-primary').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('New DNS Record');
        const dialogInputs = wrapper!.findAll('.settings-dialog input');
        expect(dialogInputs).toHaveLength(3);
        await dialogInputs[0].setValue('printer');
        await dialogInputs[1].setValue('192.168.3.60');
        await dialogInputs[2].setValue('fe80::60');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(putBodies[0]).toEqual(expect.arrayContaining([
            expect.objectContaining({ name: 'printer', ipAddress: '192.168.3.60', ip6Address: 'fe80::60' })
        ]));
        expect(wrapper!.find('.settings-dns-local').text()).toContain('printer');

        // Delete the newly added custom record.
        await wrapper!.findAll('.settings-action-bar .eb-button-flat')
            .find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        const printerRow = wrapper!.findAll('.settings-dns-local tbody tr')
            .find((row) => row.text().includes('printer'))!;
        await printerRow.get('input[type="checkbox"]').setValue(true);
        await wrapper!.findAll('.settings-action-bar button')
            .find((button) => button.text().includes('Remove'))!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Are you sure');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(mock.count('PUT', '/api/adminconsole/dns/config/records')).toBe(2);
        expect(wrapper!.find('.settings-dns-local').text()).not.toContain('printer');
    });

    it('does not leak a rejected local DNS record creation into the next save', async () => {
        let records: Array<Record<string, any>> = [
            { name: 'local', ipAddress: '192.168.3.10', builtin: true },
            { name: 'custom', ipAddress: '192.168.3.20' }
        ];
        const putBodies: Array<Array<Record<string, any>>> = [];
        let putCalls = 0;
        const mock = await start('#!/dns/local', {
            'GET /featuretoggle/ip6': { body: true },
            'GET /api/adminconsole/dns/config/records': () => ({ body: records }),
            'PUT /api/adminconsole/dns/config/records': (request: any) => {
                putCalls++;
                const body = request.body as Array<Record<string, any>>;
                putBodies.push(body);
                if (putCalls === 1) {
                    return { status: 500, statusText: 'Internal Server Error', body: 'rejected' };
                }
                records = [...records.filter((record) => record.builtin === true), ...body];
                return { body: records };
            }
        });

        await wrapper!.find('.settings-action-bar button.eb-button-primary').trigger('click');
        await nextTick();
        let inputs = wrapper!.findAll('.settings-dialog input');
        await inputs[0].setValue('rejected');
        await inputs[1].setValue('192.168.3.60');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(true);
        expect(wrapper!.find('.settings-dialog .settings-field-error').text()).toContain('could not be saved');
        expect(putCalls).toBe(1);

        await wrapper!.findAll('.settings-dialog button')
            .find((button) => button.text().trim() === 'Cancel')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);

        await wrapper!.find('.settings-action-bar button.eb-button-primary').trigger('click');
        await nextTick();
        inputs = wrapper!.findAll('.settings-dialog input');
        await inputs[0].setValue('accepted');
        await inputs[1].setValue('192.168.3.61');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();

        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(mock.count('PUT', '/api/adminconsole/dns/config/records')).toBe(2);
        const secondNames = putBodies[1].map((entry) => entry.name);
        expect(secondNames).toEqual(['custom', 'accepted']);
        expect(secondNames).not.toContain('rejected');
        expect(wrapper!.find('.settings-dns-local').text()).not.toContain('rejected');
        expect(wrapper!.find('.settings-dns-local').text()).toContain('accepted');
    });

    it('does not leak a rejected local DNS record deletion into the next save', async () => {
        let records: Array<Record<string, any>> = [
            { name: 'local', ipAddress: '192.168.3.10', builtin: true },
            { name: 'custom', ipAddress: '192.168.3.20' },
            { name: 'keep', ipAddress: '192.168.3.21' }
        ];
        const putBodies: Array<Array<Record<string, any>>> = [];
        let putCalls = 0;
        const mock = await start('#!/dns/local', {
            'GET /featuretoggle/ip6': { body: true },
            'GET /api/adminconsole/dns/config/records': () => ({ body: records }),
            'PUT /api/adminconsole/dns/config/records': (request: any) => {
                putCalls++;
                const body = request.body as Array<Record<string, any>>;
                putBodies.push(body);
                if (putCalls === 1) {
                    return { status: 500, statusText: 'Internal Server Error', body: 'rejected' };
                }
                records = [...records.filter((record) => record.builtin === true), ...body];
                return { body: records };
            }
        });

        await wrapper!.findAll('.settings-action-bar .eb-button-flat')
            .find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        const customRow = wrapper!.findAll('.settings-dns-local tbody tr')
            .find((row) => row.text().includes('custom'))!;
        await customRow.get('input[type="checkbox"]').setValue(true);
        await wrapper!.findAll('.settings-action-bar button')
            .find((button) => button.text().includes('Remove'))!.trigger('click');
        await nextTick();
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();

        expect(putCalls).toBe(1);
        const alert = wrapper!.find('.settings-notification.notification-error');
        expect(alert.exists()).toBe(true);
        expect(alert.text()).toContain('Could not save DNS records.');
        expect(wrapper!.find('.settings-dns-local').text()).toContain('custom');

        await wrapper!.findAll('.settings-action-bar .eb-button-flat')
            .find((button) => button.text().trim() === 'Done')!.trigger('click');
        await nextTick();
        await wrapper!.find('.settings-action-bar button.eb-button-primary').trigger('click');
        await nextTick();
        const inputs = wrapper!.findAll('.settings-dialog input');
        await inputs[0].setValue('added');
        await inputs[1].setValue('192.168.3.62');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();

        expect(mock.count('PUT', '/api/adminconsole/dns/config/records')).toBe(2);
        const secondNames = putBodies[1].map((entry) => entry.name);
        expect(secondNames).toContain('custom');
        expect(secondNames).toContain('keep');
        expect(secondNames).toContain('added');
    });

    it('trims whitespace before comparing local DNS record names for duplicates', async () => {
        const records: Array<Record<string, any>> = [
            { name: 'local', ipAddress: '192.168.3.10', builtin: true },
            { name: 'custom', ipAddress: '192.168.3.20' }
        ];
        const mock = await start('#!/dns/local', {
            'GET /featuretoggle/ip6': { body: true },
            'GET /api/adminconsole/dns/config/records': { body: records },
            'PUT /api/adminconsole/dns/config/records': (request: any) => ({ body: request.body })
        });

        await wrapper!.find('.settings-action-bar button.eb-button-primary').trigger('click');
        await nextTick();
        const inputs = wrapper!.findAll('.settings-dialog input');
        await inputs[0].setValue(' custom ');
        await inputs[1].setValue('192.168.3.70');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();

        expect(mock.count('PUT', '/api/adminconsole/dns/config/records')).toBe(0);
        expect(wrapper!.find('.settings-dialog').exists()).toBe(true);
        expect(wrapper!.find('.settings-dialog .settings-field-error').text()).toBe('Server name already used.');
    });

    it('validates and saves network settings and updates IPv6 router advertisements', async () => {
        let networkConfig: Record<string, any> = {
            automatic: false, expertMode: true, ipAddress: '192.168.3.10', networkMask: '255.255.255.0',
            gateway: '192.168.3.1', dhcp: true, dhcpRangeFirst: '192.168.3.100', dhcpRangeLast: '192.168.3.200',
            dhcpLeaseTime: 86400
        };
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/network': () => ({ body: networkConfig }),
            'PUT /api/adminconsole/network': (request: any) => {
                networkConfig = { ...request.body, rebootNecessary: false };
                return { body: networkConfig };
            }
        };
        const mock = await start('#!/network/networksettings', routes);
        expect(wrapper!.findAll('.settings-tabs [role="tab"]')).toHaveLength(1);
        expect(wrapper!.get('.settings-network-settings #network-ip6-title').text()).toContain('IPv6');
        expect(wrapper!.findAll('.settings-network-ip6')).toHaveLength(1);
        expect(mock.count('GET', '/api/adminconsole/network/ip6')).toBe(1);
        expect(mock.count('PUT', '/api/adminconsole/network/ip6')).toBe(0);
        expect(wrapper!.find('.settings-network-settings').text()).toContain('Expert');
        expect(wrapper!.find('.settings-network-settings').text()).toContain('192.168.3.10');
        await wrapper!.get('button[aria-label="Edit network settings"]').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Edit Network Settings');
        const inputs = wrapper!.findAll('.settings-dialog input[type="text"]');
        expect(inputs.length).toBeGreaterThanOrEqual(5);
        await inputs[0].setValue('999.1.1.1');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('IP address is invalid');
        expect(mock.count('PUT', '/api/adminconsole/network')).toBe(0);
        await inputs[0].setValue('192.168.3.20');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/network')[0].body).toMatchObject({ ipAddress: '192.168.3.20' });
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(wrapper!.find('.settings-network-settings').text()).toContain('192.168.3.20');
        expect(mock.count('PUT', '/api/adminconsole/network/ip6')).toBe(0);

        // A legacy IPv6 bookmark shows the same combined page with focus on IPv6.
        // IPv6 page shows leak warning, toggles router advertisements and shows missing global address warning.
        wrapper!.unmount();
        wrapper = undefined;
        setLocation('/settings/#!/network/networksettingsip6');
        const ip6Mock = createMockFetch({
            ...makeSettingsRoutes(),
            'GET /api/adminconsole/network/ip6': {
                body: { localAddresses: ['fe80::1'], globalAddresses: ['2001:db8::1'], routerAdvertisementsEnabled: false }
            },
            'PUT /api/adminconsole/network/ip6': (request: any) => ({
                body: { ...request.body, localAddresses: ['fe80::1'], globalAddresses: [] }
            })
        }, settingsFallback);
        vi.stubGlobal('fetch', ip6Mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        expect(wrapper!.findAll('.settings-tabs [role="tab"]')).toHaveLength(1);
        expect(wrapper!.get('.settings-tabs [role="tab"]').attributes('aria-selected')).toBe('true');
        expect(wrapper!.find('.settings-network-settings button[aria-label="Edit network settings"]').exists()).toBe(true);
        expect(document.activeElement).toBe(wrapper!.get('section[aria-labelledby="network-ip6-title"]').element);
        expect(ip6Mock.count('PUT', '/api/adminconsole/network')).toBe(0);
        expect(wrapper!.find('.settings-network-ip6').text()).toContain('IPv6 is enabled in your home network');
        expect(wrapper!.find('.settings-network-ip6').text()).toContain('fe80::1');
        const ip6Switch = wrapper!.get('.settings-network-ip6 input[type="checkbox"]');
        await ip6Switch.setValue(true);
        await settleSettings();
        expect(ip6Mock.find('PUT', '/api/adminconsole/network/ip6')[0].body).toMatchObject({
            routerAdvertisementsEnabled: true
        });
        expect(wrapper!.find('.settings-network-ip6').text()).toContain('does not have a global IPv6 address');
    });

    it('toggles and resets eBlocker Mobile in the mobile status page', async () => {
        let mobileStatus: Record<string, any> = {
            isRunning: false,
            isFirstStart: false,
            host: 'abcdefghijklmnop.test.eblocker.org',
            mappedPort: 1194,
            portForwardingMode: 'AUTO',
            externalAddressType: 'EBLOCKER_DYN_DNS'
        };
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/openvpn/status': () => ({ body: mobileStatus }),
            'POST /api/adminconsole/openvpn/status': (request: any) => {
                mobileStatus = { ...request.body };
                return { body: mobileStatus };
            },
            'DELETE /api/adminconsole/openvpn/status': () => {
                mobileStatus = { ...mobileStatus, isRunning: false };
                return { body: {} };
            }
        };
        const mock = await start('#!/mobile', routes);
        expect(wrapper!.find('.settings-mobile-status').text()).toContain('abcd...mnop.test.eblocker.org');
        expect(wrapper!.find('.settings-mobile-status').text()).toContain('1194');
        const mobileSwitch = wrapper!.get('.settings-mobile-status input[type="checkbox"]');
        expect((mobileSwitch.element as HTMLInputElement).checked).toBe(false);

        await mobileSwitch.setValue(true);
        await settleSettings();
        expect(mock.find('POST', '/api/adminconsole/openvpn/status')[0].body).toMatchObject({ isRunning: true });
        expect(wrapper!.find('.settings-mobile-status').text()).toContain('eBlocker Mobile on');

        await wrapper!.findAll('.settings-mobile-status button')
            .find((button) => button.text().trim() === 'Reset')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Reset OpenVPN server');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/openvpn/status')).toBe(1);
        expect((wrapper!.get('.settings-mobile-status input[type="checkbox"]').element as HTMLInputElement).checked).toBe(false);
        expect(wrapper!.find('.settings-mobile-status').text()).toContain('eBlocker Mobile off');
    });

    it('selects Tor countries and filters VPN profiles on the anonymization pages', async () => {
        const torRoutes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/tor/countries': {
                body: [{ code: 'DE', name: 'Germany' }, { code: 'FR', name: 'France' }]
            },
            'GET /api/adminconsole/tor/countries/selected': { body: ['DE'] },
            'PUT /api/adminconsole/tor/countries/selected': (request: any) => ({ body: request.body })
        };
        const torMock = await start('#!/anonymization/tor', torRoutes);
        expect(wrapper!.find('.settings-tor-view').text()).toContain('Germany');
        const radios = () => wrapper!.findAll('.settings-tor-view input[type="radio"]');
        expect((radios().find((radio) => (radio.element as HTMLInputElement).value === 'MAN')!.element as HTMLInputElement).checked).toBe(true);

        await radios().find((radio) => (radio.element as HTMLInputElement).value === 'AUTO')!.setValue(true);
        await settleSettings();
        expect(torMock.find('PUT', '/api/adminconsole/tor/countries/selected')[0].body).toEqual([]);
        expect(wrapper!.find('.settings-tor-view').text()).not.toContain('Germany');

        await radios().find((radio) => (radio.element as HTMLInputElement).value === 'MAN')!.setValue(true);
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('France');
        const franceLabel = wrapper!.findAll('.settings-dialog .settings-checkbox')
            .find((label) => label.text().includes('France'))!;
        await franceLabel.get('input[type="checkbox"]').setValue(true);
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        const torPuts = torMock.find('PUT', '/api/adminconsole/tor/countries/selected');
        expect(torPuts[torPuts.length - 1].body).toEqual(['FR']);
        expect(wrapper!.find('.settings-tor-view').text()).toContain('France');

        // VPN profiles can be filtered, toggled and deleted after confirmation.
        let profiles = [
            { id: 1, name: 'Office VPN', description: 'Work network', enabled: false, temporary: false },
            { id: 2, name: 'Home VPN', description: 'Private network', enabled: true, temporary: false }
        ];
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/vpn/profiles': () => ({ body: profiles }),
            'PUT /api/adminconsole/vpn/profile/1': (request: any) => {
                profiles = profiles.map((profile) => profile.id === 1 ? { ...profile, ...request.body } : profile);
                return { body: profiles[0] };
            },
            'DELETE /api/adminconsole/vpn/profile/1': () => {
                profiles = profiles.filter((profile) => profile.id !== 1);
                return { body: {} };
            }
        };
        const vpnMock = await start('#!/anonymization/vpn', routes);
        expect(wrapper!.find('.settings-vpn-connect').text()).toContain('Office VPN');
        expect(wrapper!.find('.settings-vpn-connect').text()).toContain('Home VPN');
        await wrapper!.get('.settings-action-bar input[type="search"]').setValue('office');
        await nextTick();
        expect(wrapper!.find('.settings-vpn-connect .settings-table').text()).toContain('Office VPN');
        expect(wrapper!.find('.settings-vpn-connect .settings-table').text()).not.toContain('Home VPN');
        await wrapper!.get('.settings-action-bar input[type="search"]').setValue('');
        await nextTick();
        const officeRow = wrapper!.findAll('.settings-vpn-connect tbody tr')
            .find((row) => row.text().includes('Office VPN'))!;
        await officeRow.get('input[type="checkbox"]').setValue(true);
        await settleSettings();
        expect(vpnMock.find('PUT', '/api/adminconsole/vpn/profile/1')[0].body).toMatchObject({ id: 1, enabled: true });

        await wrapper!.findAll('.settings-action-bar .eb-button-flat')
            .find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        await wrapper!.findAll('.settings-vpn-connect tbody tr')
            .find((row) => row.text().includes('Office VPN'))!.get('td.settings-col-check input').setValue(true);
        await wrapper!.findAll('.settings-action-bar button')
            .find((button) => button.text().includes('Remove'))!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Remove VPN');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(vpnMock.count('DELETE', '/api/adminconsole/vpn/profile/1')).toBe(1);
        expect(wrapper!.find('.settings-vpn-connect').text()).not.toContain('Office VPN');
    });

    it('resets a modified builtin trusted app from its details page after confirmation', async () => {
        const apps = [
            {
                id: 42, name: 'Builtin Modified', description: { en: 'Modified builtin' },
                builtin: true, modified: true, enabled: true, hidden: false,
                whitelistedDomainsIps: ['old.example']
            },
            {
                id: 43, name: 'Builtin Default', description: { en: 'Default builtin' },
                builtin: true, modified: false, enabled: true, hidden: false,
                whitelistedDomainsIps: []
            }
        ];
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/trustedapps/all': { body: apps },
            'DELETE /api/adminconsole/trustedapps/id/42': { body: {} },
            'GET /api/adminconsole/trustedapps/id/42': {
                body: {
                    id: 42, name: 'Builtin Original', description: { en: 'Original builtin' },
                    localizedDescription: 'Original builtin', domainsIps: '',
                    builtin: true, modified: false, enabled: true, hidden: false,
                    whitelistedDomainsIps: []
                }
            }
        };
        const mock = await start('#!/https/trustedapps', routes);
        await wrapper!.findAll('.settings-trusted-apps tbody tr')
            .find((row) => row.text().includes('Builtin Modified'))!.trigger('click');
        await settleSettings();
        const details = () => wrapper!.find('.settings-trusted-app-details');
        expect(details().text()).toContain('Builtin Modified');
        const resetButton = details().findAll('button')
            .find((button) => button.text().trim() === 'Reset app');
        expect(resetButton).toBeDefined();

        await resetButton!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Reset trusted app');
        expect(wrapper!.find('.settings-dialog').text()).toContain('Do you really want to reset this trusted app');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();

        expect(mock.count('DELETE', '/api/adminconsole/trustedapps/id/42')).toBe(1);
        expect(mock.count('GET', '/api/adminconsole/trustedapps/id/42')).toBe(1);
        expect(details().text()).toContain('Builtin Original');
        expect(details().findAll('button')
            .find((button) => button.text().trim() === 'Reset app')).toBeUndefined();

        // An unmodified builtin app does not offer reset on its details page.
        await details().findAll('button')
            .find((button) => button.text().includes('Back to overview'))!.trigger('click');
        await settleSettings();
        await wrapper!.findAll('.settings-trusted-apps tbody tr')
            .find((row) => row.text().includes('Builtin Default'))!.trigger('click');
        await settleSettings();
        expect(details().findAll('button')
            .find((button) => button.text().trim() === 'Reset app')).toBeUndefined();
        expect(mock.count('DELETE', '/api/adminconsole/trustedapps/id/42')).toBe(1);
    });

    it('checks trusted app names for uniqueness before saving and keeps the edit dialog open on conflict', async () => {
        const apps = [
            {
                id: 50, name: 'Original App', description: { en: 'Custom app' },
                builtin: false, modified: true, enabled: true, hidden: false,
                whitelistedDomainsIps: ['example.org']
            }
        ];
        const putRequests: Array<Record<string, any>> = [];
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/trustedapps/all': { body: apps },
            'GET /api/adminconsole/trustedapps/unique?name=Taken%20Name&id=50': { status: 409, body: 'exists' },
            'GET /api/adminconsole/trustedapps/unique?name=Renamed%20App%20%26%20Co&id=50': { body: {} },
            'PUT /api/adminconsole/trustedapps/id/50': (request: Record<string, any>) => {
                putRequests.push(request.body as Record<string, any>);
                return {
                    body: {
                        ...(request.body as Record<string, any>),
                        id: 50,
                        localizedDescription: 'Custom app',
                        domainsIps: 'example.org'
                    }
                };
            }
        };
        const mock = await start('#!/https/trustedapps', routes);
        await wrapper!.findAll('.settings-trusted-apps tbody tr')
            .find((row) => row.text().includes('Original App'))!.trigger('click');
        await settleSettings();
        const nameRow = wrapper!.findAll('.settings-trusted-app-details .settings-label-value')
            .find((row) => row.find('.settings-label').text().trim() === 'Name')!;
        await nameRow.get('button.settings-icon-button').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(true);
        await wrapper!.get('.settings-dialog input').setValue('Taken Name');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(mock.count('GET', '/api/adminconsole/trustedapps/unique?name=Taken%20Name&id=50')).toBe(1);
        expect(wrapper!.find('.settings-dialog').exists()).toBe(true);
        expect(wrapper!.find('.settings-dialog').text()).toContain('Input has already been used.');
        expect(putRequests).toHaveLength(0);

        await wrapper!.get('.settings-dialog input').setValue('Renamed App & Co');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(mock.count('GET', '/api/adminconsole/trustedapps/unique?name=Renamed%20App%20%26%20Co&id=50')).toBe(1);
        expect(putRequests).toHaveLength(1);
        expect(putRequests[0]).toMatchObject({ id: 50, name: 'Renamed App & Co' });
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(wrapper!.find('.settings-trusted-app-details').text()).toContain('Renamed App & Co');
    });
});
