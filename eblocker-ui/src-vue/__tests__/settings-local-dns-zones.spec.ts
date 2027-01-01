import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import { ApiError } from '../shared/api/http';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import SettingsApp from '../settings/App.vue';
import { AdminApiClient } from '../settings/services/AdminApi';
import {
    buildLocalDnsZonePayload,
    defaultTestQueryName,
    displayLocalDnsZoneName,
    formatLocalDnsZoneLatency,
    isIpv6LinkLocalTarget,
    LOCAL_DNS_ZONE_ERROR_CODES,
    LOCAL_DNS_ZONE_QUERY_TYPES,
    localDnsZoneErrorText,
    localDnsZoneErrorTextFromCode,
    localDnsZoneLookupKey,
    localDnsZoneTestErrorText,
    localDnsZoneTestStatusText,
    LocalDnsZonesService,
    normalizeLocalDnsZoneName,
    parseLocalDnsZoneError,
    toLocalDnsZoneDraft,
    validateLocalDnsZoneRules,
    type LocalDnsZoneDraft
} from '../settings/services/localDnsZones';
import type { LocalDnsZone, LocalDnsZoneRouterSuggestion, LocalDnsZoneStats, LocalDnsZoneTestResult } from '../settings/types';
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings, type SettingsRouteOptions } from './settings-helpers';

const LOCAL_ZONES_URL = '/api/adminconsole/dns/config/local-zones';
const LOCAL_ZONES_TEST_URL = LOCAL_ZONES_URL + '/test';
const LOCAL_ZONES_STATS_URL = LOCAL_ZONES_URL + '/stats';
const LOCAL_ZONES_ROUTER_URL = LOCAL_ZONES_URL + '/router';

function makeDraft(overrides: Partial<LocalDnsZoneDraft> = {}): LocalDnsZoneDraft {
    return {
        enabled: true,
        zone: 'fritz.box',
        targetAddress: '192.168.1.1',
        port: '53',
        description: '',
        interfaceName: '',
        allowTor: false,
        allowVpn: false,
        ...overrides
    };
}

function codesFor(overrides: Partial<LocalDnsZoneDraft>): string[] {
    return validateLocalDnsZoneRules([makeDraft(overrides)]).map((error) => error.code);
}

function makeI18n(language: 'en' | 'de' = 'en') {
    return createI18n(settingsMessages, language);
}

function makeZone(overrides: Partial<LocalDnsZone> = {}): LocalDnsZone {
    return {
        enabled: true,
        zone: 'fritz.box.',
        targetAddress: '192.168.1.1',
        port: 53,
        description: 'Router',
        interfaceName: null,
        allowTor: false,
        allowVpn: false,
        ...overrides
    };
}

function normalizedServerZones(rules: Array<Record<string, any>>): LocalDnsZone[] {
    return rules.map((rule) => ({
        enabled: rule.enabled === true,
        zone: normalizeLocalDnsZoneName(String(rule.zone || '')) || String(rule.zone || ''),
        targetAddress: String(rule.targetAddress || '').trim(),
        port: typeof rule.port === 'number' ? rule.port : 53,
        description: rule.description ?? null,
        interfaceName: rule.interfaceName ?? null,
        allowTor: rule.allowTor === true,
        allowVpn: rule.allowVpn === true
    }));
}

describe('Local DNS zones service and validation helpers', () => {
    it('validates zones, targets, ports, interfaces, descriptions and duplicates', () => {
        expect(validateLocalDnsZoneRules([makeDraft()])).toEqual([]);
        expect(validateLocalDnsZoneRules([makeDraft({ zone: 'FRITZ.BOX.', targetAddress: '192.168.1.1', port: '53' })])).toEqual([]);
        expect(validateLocalDnsZoneRules([makeDraft({ targetAddress: 'fd00::1', port: '5353' })])).toEqual([]);

        for (const zone of ['', '.', 'bad..zone', '*.fritz.box', 'fritz.box*', '-bad.box', 'bad-.box', 'bad_.box', 'a'.repeat(64) + '.box']) {
            expect(codesFor({ zone })).toContain('LOCAL_ZONE_INVALID_ZONE');
        }
        for (const port of ['', '0', '65536', '53.5', 'abc']) {
            expect(codesFor({ port })).toContain('LOCAL_ZONE_INVALID_PORT');
        }
        for (const targetAddress of ['', '800.1.1.1', 'fritz.box', '[192.168.1.1]', '192.168.1.1:53', 'fe80::1%eth0', '::ffff:192.168.1.1']) {
            expect(codesFor({ targetAddress })).toContain('LOCAL_ZONE_INVALID_TARGET');
        }
        for (const targetAddress of ['8.8.8.8', '172.32.0.1', '169.254.1.1', '0.0.0.0', '224.0.0.1', '100.64.0.1', '2001:db8::1']) {
            expect(codesFor({ targetAddress })).toContain('LOCAL_ZONE_TARGET_NOT_ALLOWED');
        }
        for (const targetAddress of ['10.1.2.3', '172.16.0.1', '172.31.255.1', '192.168.1.1', 'fc00::1', 'fd12:3456::1']) {
            expect(codesFor({ targetAddress })).toEqual([]);
        }

        expect(codesFor({ targetAddress: '127.0.0.1', port: '53' })).toContain('LOCAL_ZONE_TARGET_LOOPBACK_SERVICE');
        expect(codesFor({ targetAddress: '::1', port: '53' })).toContain('LOCAL_ZONE_TARGET_LOOPBACK_SERVICE');
        for (const port of ['9053', '12346', '12347']) {
            expect(codesFor({ targetAddress: '127.0.0.1', port })).toContain('LOCAL_ZONE_TARGET_LOOPBACK_SERVICE');
        }
        expect(codesFor({ targetAddress: '127.0.0.1', port: '5301' })).toEqual([]);

        expect(codesFor({ targetAddress: 'fe80::1', interfaceName: '' })).toContain('LOCAL_ZONE_INTERFACE_REQUIRED');
        expect(codesFor({ targetAddress: 'fe80::1', interfaceName: 'eth0' })).toEqual([]);
        expect(codesFor({ targetAddress: 'fe80::1', interfaceName: 'eth 0' })).toContain('LOCAL_ZONE_INVALID_INTERFACE');
        expect(codesFor({ targetAddress: 'fe80::1', interfaceName: 'abcdefghijklmnop' })).toContain('LOCAL_ZONE_INVALID_INTERFACE');
        expect(codesFor({ targetAddress: '192.168.1.1', interfaceName: 'eth0' })).toContain('LOCAL_ZONE_INTERFACE_NOT_ALLOWED');

        expect(codesFor({ description: 'x'.repeat(201) })).toContain('LOCAL_ZONE_INVALID_DESCRIPTION');
        expect(codesFor({ description: 'line\nbreak' })).toContain('LOCAL_ZONE_INVALID_DESCRIPTION');
        expect(codesFor({ description: 'x'.repeat(200) })).toEqual([]);

        const duplicates = validateLocalDnsZoneRules([
            makeDraft({ zone: 'Fritz.Box.', enabled: true }),
            makeDraft({ zone: 'fritz.box', enabled: false, targetAddress: '192.168.1.2' })
        ]);
        expect(duplicates.filter((error) => error.code === 'LOCAL_ZONE_DUPLICATE').map((error) => error.index))
            .toEqual([0, 1]);

        const fieldErrors = validateLocalDnsZoneRules([makeDraft({ zone: '', port: '0', targetAddress: '8.8.8.8' })]);
        expect(fieldErrors.map((error) => error.field)).toEqual(expect.arrayContaining(['zone', 'port', 'targetAddress']));
    });

    it('normalizes names, builds explicit payloads and derives test query defaults', () => {
        expect(normalizeLocalDnsZoneName(' FRITZ.BOX. ')).toBe('fritz.box.');
        expect(normalizeLocalDnsZoneName('example.com')).toBe('example.com.');
        expect(normalizeLocalDnsZoneName('..')).toBeNull();
        expect(localDnsZoneLookupKey('FRITZ.BOX')).toBe('fritz.box.');
        expect(localDnsZoneLookupKey('fritz.box.')).toBe('fritz.box.');
        expect(displayLocalDnsZoneName('fritz.box.')).toBe('fritz.box');
        expect(displayLocalDnsZoneName('fritz.box')).toBe('fritz.box');
        expect(displayLocalDnsZoneName(' . ')).toBe('.');
        expect(displayLocalDnsZoneName(null)).toBe('');

        expect(isIpv6LinkLocalTarget('fe80::1')).toBe(true);
        expect(isIpv6LinkLocalTarget('FE80::abcd')).toBe(true);
        expect(isIpv6LinkLocalTarget('fd00::1')).toBe(false);
        expect(isIpv6LinkLocalTarget('192.168.1.1')).toBe(false);
        expect(defaultTestQueryName('Fritz.Box.')).toBe('testgeraet.fritz.box');
        expect(defaultTestQueryName('')).toBe('');

        const payload = buildLocalDnsZonePayload([
            makeDraft({ zone: ' Fritz.Box. ', targetAddress: ' 192.168.1.1 ', port: ' 53 ', description: '  ', allowTor: true }),
            makeDraft({ zone: 'local.test', targetAddress: 'fe80::1', interfaceName: ' eth0 ', allowVpn: true }),
            makeDraft({ zone: 'ula.test', targetAddress: 'fd00::1', interfaceName: 'eth0', description: 'ULA' })
        ]);
        expect(payload).toEqual([
            {
                enabled: true,
                zone: 'fritz.box.',
                targetAddress: '192.168.1.1',
                port: 53,
                description: null,
                interfaceName: null,
                allowTor: true,
                allowVpn: false
            },
            {
                enabled: true,
                zone: 'local.test.',
                targetAddress: 'fe80::1',
                port: 53,
                description: null,
                interfaceName: 'eth0',
                allowTor: false,
                allowVpn: true
            },
            {
                enabled: true,
                zone: 'ula.test.',
                targetAddress: 'fd00::1',
                port: 53,
                description: 'ULA',
                interfaceName: null,
                allowTor: false,
                allowVpn: false
            }
        ]);

        const draft = toLocalDnsZoneDraft(makeZone({ description: null, interfaceName: null, port: 5353, allowTor: true }));
        expect(draft).toEqual({
            enabled: true,
            zone: 'fritz.box',
            targetAddress: '192.168.1.1',
            port: '5353',
            description: '',
            interfaceName: '',
            allowTor: true,
            allowVpn: false
        });
        expect(buildLocalDnsZonePayload([draft])[0].zone).toBe('fritz.box.');
        expect(JSON.stringify(buildLocalDnsZonePayload([draft]))).toBe(JSON.stringify(buildLocalDnsZonePayload([makeDraft(draft)])));
    });

    it('maps contract error codes, unknown errors, test results and latency to localized text', () => {
        const en = makeI18n('en');
        const de = makeI18n('de');
        for (const code of LOCAL_DNS_ZONE_ERROR_CODES) {
            const key = 'ADMINCONSOLE.DNS_LOCAL_ZONES.ERROR.' + code;
            expect(en.has(key)).toBe(true);
            expect(de.has(key)).toBe(true);
            expect(en.t(key)).not.toBe(key);
            expect(de.t(key)).not.toBe(key);
        }
        expect(localDnsZoneErrorText(en, new ApiError(400, 'Bad Request', 'LOCAL_ZONE_DUPLICATE: zone fritz.box. is configured more than once')))
            .toContain('already configured');
        expect(localDnsZoneErrorText(de, new ApiError(400, 'Bad Request', 'LOCAL_ZONE_DUPLICATE: zone fritz.box. is configured more than once')))
            .toContain('bereits konfiguriert');
        expect(localDnsZoneErrorText(en, 'LOCAL_ZONE_FUTURE: extra details'))
            .toContain('Unknown error (LOCAL_ZONE_FUTURE)');
        expect(localDnsZoneErrorText(en, 'LOCAL_ZONE_FUTURE: extra details')).toContain('extra details');
        expect(localDnsZoneErrorText(en, 'network down', 'ADMINCONSOLE.DNS_LOCAL_ZONES.SAVE_ERROR'))
            .toContain('Could not save local DNS zones');
        expect(localDnsZoneErrorTextFromCode(en, 'LOCAL_ZONE_INVALID_ZONE')).toContain('Invalid zone');
        expect(localDnsZoneErrorTextFromCode(de, 'LOCAL_ZONE_INVALID_ZONE')).toContain('Ungültige Zone');
        expect(parseLocalDnsZoneError({ data: 'LOCAL_ZONE_INVALID_PORT: bad port' }))
            .toEqual({ code: 'LOCAL_ZONE_INVALID_PORT', detail: 'bad port' });
        expect(parseLocalDnsZoneError('')).toEqual({ code: '', detail: '' });

        expect(localDnsZoneTestErrorText(en, 'timeout')).toContain('Timeout');
        expect(localDnsZoneTestErrorText(de, 'timeout')).toContain('Zeitüberschreitung');
        expect(localDnsZoneTestErrorText(en, '')).toBe('');
        expect(localDnsZoneTestStatusText(en, 'ok')).toBe('OK');
        expect(localDnsZoneTestStatusText(en, 'nxdomain')).toContain('NXDOMAIN');
        expect(localDnsZoneTestStatusText(de, 'timeout')).toBe('Zeitüberschreitung');
        expect(localDnsZoneTestStatusText(en, 'weird')).toContain('weird');
        expect(formatLocalDnsZoneLatency(3.25, 'de')).toBe('3,3 ms');
        expect(formatLocalDnsZoneLatency(3.25, 'en')).toBe('3.3 ms');
        expect(formatLocalDnsZoneLatency(Number.NaN, 'en')).toBe('-');
    });

    it('maps every generic CoreDNS lastError reason in DE and EN with unknown fallback', () => {
        const en = makeI18n('en');
        const de = makeI18n('de');
        expect(localDnsZoneTestErrorText(en, 'upstream failure'))
            .toBe('The target resolver did not respond or failed (upstream failure).');
        expect(localDnsZoneTestErrorText(de, 'upstream failure'))
            .toBe('Der Ziel-Resolver hat nicht geantwortet oder ist ausgefallen (Upstream-Fehler).');

        const lastErrorCases: Array<[string, string]> = [
            ['upstream failure', 'target resolver'],
            ['filter failure', 'filter check failed'],
            ['invalid response', 'invalid DNS response'],
            ['invalid_response', 'invalid DNS response'],
            ['timeout', 'Timeout'],
            ['unreachable', 'unreachable'],
            ['interface_not_found', 'interface was not found'],
            ['servfail', 'server failure'],
            ['refused', 'refused'],
            ['concurrency limit exceeded', 'Too many concurrent queries'],
            ['response write failed', 'could not be written'],
            ['CNAME chain too long', 'CNAME chain is too long'],
            ['CNAME loop detected', 'contains a loop'],
            ['CNAME target denied in current profile', 'denied by a rule'],
            ['domain filter unavailable', 'domain filter is unavailable'],
            ['no downstream resolver configured', 'No downstream resolver'],
            ['downstream resolver produced no response', 'produced no response']
        ];
        for (const [reason, expected] of lastErrorCases) {
            const enText = localDnsZoneTestErrorText(en, reason);
            const deText = localDnsZoneTestErrorText(de, reason);
            expect(enText.toLowerCase()).toContain(expected.toLowerCase());
            expect(enText).not.toContain('Unknown error');
            expect(deText).not.toContain('Unbekannter Fehler');
            expect(deText).not.toBe(enText);
        }

        expect(localDnsZoneTestErrorText(en, 'external CNAME target resolution returned SERVFAIL'))
            .toBe('Resolving the external CNAME target failed (SERVFAIL).');
        expect(localDnsZoneTestErrorText(de, 'external CNAME target resolution returned SERVFAIL'))
            .toBe('Die Auflösung des externen CNAME-Ziels ist fehlgeschlagen (SERVFAIL).');
        expect(localDnsZoneTestErrorText(en, 'downstream resolver returned REFUSED'))
            .toBe('The downstream resolver returned REFUSED.');
        expect(localDnsZoneTestErrorText(de, 'downstream resolver returned REFUSED'))
            .toBe('Der Downstream-Resolver hat REFUSED zurückgegeben.');
        expect(localDnsZoneTestErrorText(en, 'unexpected_code')).toContain('Unknown error (unexpected_code)');
        expect(localDnsZoneTestErrorText(de, 'unexpected_code')).toContain('Unbekannter Fehler (unexpected_code)');

        const keyNames = [
            'UPSTREAM_FAILURE', 'FILTER_FAILURE', 'INVALID_RESPONSE', 'TIMEOUT', 'UNREACHABLE',
            'INTERFACE_NOT_FOUND', 'SERVFAIL', 'REFUSED', 'CONCURRENCY_LIMIT_EXCEEDED',
            'RESPONSE_WRITE_FAILED', 'CNAME_CHAIN_TOO_LONG', 'CNAME_LOOP_DETECTED', 'CNAME_TARGET_DENIED',
            'EXTERNAL_CNAME_RESOLUTION', 'DOMAIN_FILTER_UNAVAILABLE', 'NO_DOWNSTREAM_RESOLVER',
            'DOWNSTREAM_RESOLVER_NO_RESPONSE', 'DOWNSTREAM_RESOLVER_RETURNED', 'UNKNOWN'
        ];
        for (const keyName of keyNames) {
            const key = 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.' + keyName;
            expect(en.has(key)).toBe(true);
            expect(de.has(key)).toBe(true);
        }
    });

    it('calls all local zone admin endpoints with the admin token and expected bodies', async () => {
        const zones = [makeZone()];
        const stats: LocalDnsZoneStats[] = [
            { zone: 'fritz.box.', hits: 2, errors: 0, latencyCount: 2, latencyMsSum: 8, latencyMsAvg: 4, lastError: null, lastErrorUnix: 0 }
        ];
        const router: LocalDnsZoneRouterSuggestion = { available: true, address: '192.168.1.1', port: 53, error: null };
        const testResult: LocalDnsZoneTestResult = {
            success: true, zone: 'fritz.box.', name: 'testgeraet.fritz.box.', type: 'A',
            rcode: 'NOERROR', rcodeValue: 0, status: 'ok',
            answers: [{ name: 'testgeraet.fritz.box.', type: 'A', ttl: 60, data: '192.168.1.20' }],
            latencyMs: 4, target: '192.168.1.1:53', protocol: 'udp', error: null
        };
        const mock = createMockFetch({
            ['GET ' + LOCAL_ZONES_URL]: { body: zones },
            ['PUT ' + LOCAL_ZONES_URL]: (request) => ({ body: request.body }),
            ['POST ' + LOCAL_ZONES_TEST_URL]: { body: testResult },
            ['GET ' + LOCAL_ZONES_STATS_URL]: { body: stats },
            ['GET ' + LOCAL_ZONES_ROUTER_URL]: { body: router }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const service = new LocalDnsZonesService(api);

        expect(await service.loadLocalDnsZones()).toEqual(zones);
        expect(await service.saveLocalDnsZones([makeZone({ zone: 'new.box.' })]))
            .toEqual([makeZone({ zone: 'new.box.' })]);
        expect(await service.testLocalDnsZone({
            zone: 'fritz.box.', name: 'testgeraet.fritz.box.', type: 'A', targetAddress: '192.168.1.1', port: 53, interfaceName: null
        })).toEqual(testResult);
        expect(await service.loadLocalDnsZoneStats()).toEqual(stats);
        expect(await service.loadLocalDnsZoneRouter()).toEqual(router);

        expect(mock.find('GET', LOCAL_ZONES_URL)[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(mock.find('PUT', LOCAL_ZONES_URL)[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(mock.find('POST', LOCAL_ZONES_TEST_URL)[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(mock.find('GET', LOCAL_ZONES_STATS_URL)[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(mock.find('GET', LOCAL_ZONES_ROUTER_URL)[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(mock.find('PUT', LOCAL_ZONES_URL)[0].body).toEqual([makeZone({ zone: 'new.box.' })]);
        expect(mock.find('POST', LOCAL_ZONES_TEST_URL)[0].body).toEqual({
            zone: 'fritz.box.', name: 'testgeraet.fritz.box.', type: 'A',
            targetAddress: '192.168.1.1', port: 53, interfaceName: null
        });
    });

    it('exposes all backend contract query types', () => {
        expect([...LOCAL_DNS_ZONE_QUERY_TYPES]).toEqual([
            'A', 'AAAA', 'SOA', 'SRV', 'TXT', 'CNAME', 'MX', 'NS', 'PTR', 'CAA', 'SVCB', 'HTTPS', 'ANY'
        ]);
    });
});

describe('Settings Vue app - Local DNS zones page', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 30, 12, 0, 0));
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
        setLocation('/settings/');
        document.body.innerHTML = '';
    });

    async function start(
        routes: Record<string, MockHandler | MockResponseSpec>,
        extra: SettingsRouteOptions = {}
    ) {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        setLocation('/settings/#!/dns/localzones');
        const mock = createMockFetch({ ...makeSettingsRoutes(extra), ...routes }, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    function clickButton(label: string): Promise<void> {
        const root = wrapper!;
        const button = root.findAll('button').find((candidate) => candidate.text().replace(/\s+/g, ' ').trim().includes(label));
        if (!button) {
            throw new Error('Button not found: ' + label);
        }
        return button.trigger('click').then(() => settleSettings());
    }

    it('shows empty state, warnings and allowTor/VPN hints, validates, saves and removes rules', async () => {
        const zones: LocalDnsZone[] = [];
        const putBodies: Array<Array<Record<string, any>>> = [];
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            ['GET ' + LOCAL_ZONES_URL]: () => ({ body: zones }),
            ['PUT ' + LOCAL_ZONES_URL]: (request) => {
                const body = request.body as Array<Record<string, any>>;
                putBodies.push(JSON.parse(JSON.stringify(body)));
                zones.splice(0, zones.length, ...normalizedServerZones(body));
                return { body: zones };
            },
            ['GET ' + LOCAL_ZONES_STATS_URL]: { body: [] }
        };
        const mock = await start(routes);
        const view = () => wrapper!.find('.settings-dns-local-zones');
        expect(wrapper!.find('.settings-tabs').text()).toContain('Local DNS zones');
        expect(view().get('.settings-local-zones-title').text()).toBe('Local DNS zones');
        expect(view().text()).toContain('Notes and limits of local DNS zones');
        expect(view().findAll('.settings-local-zones-warning-list li')).toHaveLength(6);
        const warningText = view().get('.settings-local-zones-warning-list').text();
        expect(warningText).toContain('unencrypted');
        expect(warningText).toContain('DNSSEC');
        expect(warningText).toContain('protected devices');
        expect(warningText).toContain('REFUSED');
        expect(warningText).toContain('configuration backups');
        expect(view().get('.settings-local-zones-empty').text()).toContain('No local DNS zones configured');
        expect(view().get('.settings-local-zones-empty').text()).toContain('empty and disabled');
        expect(mock.find('GET', LOCAL_ZONES_URL)[0].headers.get('Authorization')).toBe('Bearer admin-jwt');

        const toolbarButtons = () => view().findAll('.settings-local-zones-toolbar button');
        const saveButton = () => toolbarButtons().find((button) => button.text().trim() === 'Save')!;
        expect(saveButton().attributes('disabled')).toBeDefined();
        expect(view().findAll('.settings-local-zone-card')).toHaveLength(0);

        await clickButton('Add rule');
        expect(view().findAll('.settings-local-zone-card')).toHaveLength(1);
        expect(view().text()).toContain('Unsaved changes');
        expect(saveButton().attributes('disabled')).toBeUndefined();
        const card = () => view().findAll('.settings-local-zone-card')[0];
        expect((card().get('[data-field="enabled"]').element as HTMLInputElement).checked).toBe(true);
        expect((card().get('[data-field="port"]').element as HTMLInputElement).value).toBe('53');
        expect((card().get('[data-field="allowTor"]').element as HTMLInputElement).checked).toBe(false);
        expect((card().get('[data-field="allowVpn"]').element as HTMLInputElement).checked).toBe(false);
        expect(card().text()).toContain('Tor/VPN permission (default: off)');
        expect(card().text()).toContain('answered locally with REFUSED');
        expect(card().find('[data-field="interface"]').exists()).toBe(false);

        // Saving an incomplete draft is blocked with a localized validation message.
        await clickButton('Save');
        expect(putBodies).toHaveLength(0);
        expect(card().text()).toContain('Invalid zone');
        expect(card().find('.settings-local-zone-errors').attributes('role')).toBe('alert');
        expect(card().get('[data-field="zone"]').attributes('aria-invalid')).toBe('true');

        await card().get('[data-field="zone"]').setValue('Fritz.Box.');
        await card().get('[data-field="target"]').setValue('192.168.1.1');
        await card().get('[data-field="description"]').setValue('Router');
        await clickButton('Save');
        expect(putBodies).toHaveLength(1);
        expect(putBodies[0]).toEqual([{
            enabled: true,
            zone: 'fritz.box.',
            targetAddress: '192.168.1.1',
            port: 53,
            description: 'Router',
            interfaceName: null,
            allowTor: false,
            allowVpn: false
        }]);
        expect(mock.find('PUT', LOCAL_ZONES_URL)[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(view().text()).toContain('Rule 1: fritz.box');
        expect((card().get('[data-field="zone"]').element as HTMLInputElement).value).toBe('fritz.box');
        expect(view().text()).toContain('Local DNS zones saved');
        expect(wrapper!.find('.settings-notification').text()).toContain('Local DNS zones saved');
        expect(saveButton().attributes('disabled')).toBeDefined();
        expect(mock.count('GET', LOCAL_ZONES_STATS_URL)).toBeGreaterThanOrEqual(2);

        // Adding an IPv6 link-local target requires an interface.
        await clickButton('Add rule');
        const secondCard = () => view().findAll('.settings-local-zone-card')[1];
        await secondCard().get('[data-field="zone"]').setValue('lan.home');
        await secondCard().get('[data-field="target"]').setValue('fd00::1');
        expect(secondCard().find('[data-field="interface"]').exists()).toBe(false);
        await secondCard().get('[data-field="target"]').setValue('fe80::1');
        await nextTick();
        expect(secondCard().find('[data-field="interface"]').exists()).toBe(true);
        await clickButton('Save');
        expect(putBodies).toHaveLength(1);
        expect(secondCard().text()).toContain('An interface is required');
        await secondCard().get('[data-field="interface"]').setValue('eth0');
        await secondCard().get('[data-field="allowTor"]').setValue(true);
        await secondCard().get('[data-field="allowVpn"]').setValue(true);
        await secondCard().get('[data-field="description"]').setValue('IPv6');
        await clickButton('Save');
        expect(putBodies).toHaveLength(2);
        expect(putBodies[1]).toHaveLength(2);
        expect(putBodies[1][0]).toMatchObject({ zone: 'fritz.box.', targetAddress: '192.168.1.1', description: 'Router', interfaceName: null });
        expect(putBodies[1][1]).toMatchObject({
            enabled: true,
            zone: 'lan.home.',
            targetAddress: 'fe80::1',
            port: 53,
            description: 'IPv6',
            interfaceName: 'eth0',
            allowTor: true,
            allowVpn: true
        });

        // Changing a rule marks the form dirty; discarding restores the saved state.
        await view().findAll('.settings-local-zone-card')[0].get('[data-field="zone"]').setValue('changed.test');
        expect(view().text()).toContain('Unsaved changes');
        await clickButton('Discard changes');
        expect((view().findAll('.settings-local-zone-card')[0].get('[data-field="zone"]').element as HTMLInputElement).value)
            .toBe('fritz.box');
        expect(view().text()).not.toContain('Unsaved changes');

        // Removing a rule is applied through the full-list PUT.
        const removeButton = view().findAll('.settings-local-zone-card')[0]
            .findAll('button').find((button) => button.text().trim() === 'Remove')!;
        await removeButton.trigger('click');
        await settleSettings();
        expect(view().findAll('.settings-local-zone-card')).toHaveLength(1);
        expect(view().text()).toContain('Rule 1: lan.home');
        await clickButton('Save');
        expect(putBodies).toHaveLength(3);
        expect(putBodies[2]).toHaveLength(1);
        expect(putBodies[2][0]).toMatchObject({ zone: 'lan.home.', interfaceName: 'eth0' });

        // Dismissing the only rule saves an explicitly empty list.
        const lastRemove = view().findAll('.settings-local-zone-card')[0]
            .findAll('button').find((button) => button.text().trim() === 'Remove')!;
        await lastRemove.trigger('click');
        await settleSettings();
        expect(view().find('.settings-local-zones-empty').exists()).toBe(true);
        await clickButton('Save');
        expect(putBodies[3]).toEqual([]);
        expect(zones).toEqual([]);
    });

    it('shows per-rule diagnostics, refreshes them and tests unsaved target values and errors', async () => {
        let stats: LocalDnsZoneStats[] = [{
            zone: 'fritz.box.',
            hits: 12,
            errors: 1,
            latencyCount: 13,
            latencyMsSum: 42,
            latencyMsAvg: 3.230769230769231,
            lastError: 'upstream failure',
            lastErrorUnix: 1767070000
        }];
        let testResult: LocalDnsZoneTestResult = {
            success: true,
            zone: 'fritz.box.',
            name: 'printer.fritz.box',
            type: 'AAAA',
            rcode: 'NOERROR',
            rcodeValue: 0,
            status: 'ok',
            answers: [{ name: 'printer.fritz.box.', type: 'AAAA', ttl: 60, data: 'fd00::20' }],
            latencyMs: 12.4,
            target: '192.168.50.2:5353',
            protocol: 'udp',
            error: null
        };
        let testErrorResponse: MockResponseSpec | undefined;
        const testRequests: Array<Record<string, any>> = [];
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            ['GET ' + LOCAL_ZONES_URL]: { body: [makeZone()] },
            ['GET ' + LOCAL_ZONES_STATS_URL]: () => ({ body: stats }),
            ['POST ' + LOCAL_ZONES_TEST_URL]: (request) => {
                testRequests.push(JSON.parse(JSON.stringify(request.body)));
                if (testErrorResponse) {
                    return testErrorResponse;
                }
                return { body: testResult };
            }
        };
        const mock = await start(routes);
        const view = () => wrapper!.find('.settings-dns-local-zones');
        const card = () => view().findAll('.settings-local-zone-card')[0];
        expect(card().text()).toContain('Hits: 12');
        expect(card().text()).toContain('Errors: 1');
        expect(card().text()).toContain('Avg latency: 3.2 ms');
        expect(card().text()).toContain('Last error: The target resolver did not respond or failed (upstream failure).');
        expect(card().text()).not.toContain('Unknown error');
        expect((card().get('[data-field="zone"]').element as HTMLInputElement).value).toBe('fritz.box');
        expect(view().text()).toContain('no private device names or client addresses');
        expect(view().text()).toContain('localzones plugin');
        expect(view().text()).toContain('Connections rejected before CoreDNS');
        expect(view().text()).toContain('refused TCP connection');

        stats = [{
            zone: 'fritz.box.', hits: 20, errors: 0, latencyCount: 0, latencyMsSum: 0,
            latencyMsAvg: 0, lastError: null, lastErrorUnix: 0
        }];
        await clickButton('Refresh diagnostics');
        expect(mock.count('GET', LOCAL_ZONES_STATS_URL)).toBe(2);
        expect(card().text()).toContain('Hits: 20');
        expect(card().text()).toContain('Errors: 0');
        expect(card().text()).toContain('Avg latency: –');
        expect(card().text()).not.toContain('Last error:');

        const testToggle = () => card().findAll('button').find((button) => button.text().trim() === 'Test function')!;
        expect(testToggle().attributes('aria-expanded')).toBe('false');
        const panelId = testToggle().attributes('aria-controls')!;
        await testToggle().trigger('click');
        await settleSettings();
        expect(card().findAll('button').find((button) => button.text().trim() === 'Close test function')!.attributes('aria-expanded'))
            .toBe('true');
        const panel = card().get('#' + panelId);
        expect(panel.find('[data-field="testName"]').element).toBeInstanceOf(HTMLInputElement);
        expect((panel.get('[data-field="testName"]').element as HTMLInputElement).value).toBe('testgeraet.fritz.box');
        const typeSelect = panel.get('[data-field="testType"]');
        expect(typeSelect.findAll('option').map((option) => option.attributes('value'))).toEqual([...LOCAL_DNS_ZONE_QUERY_TYPES]);

        await panel.get('[data-field="testName"]').setValue('printer.fritz.box');
        await typeSelect.setValue('AAAA');
        await card().get('[data-field="target"]').setValue('192.168.50.2');
        await card().get('[data-field="port"]').setValue('5353');
        await clickButton('Run test');
        expect(testRequests).toHaveLength(1);
        expect(testRequests[0]).toEqual({
            zone: 'fritz.box.',
            name: 'printer.fritz.box',
            type: 'AAAA',
            targetAddress: '192.168.50.2',
            port: 5353,
            interfaceName: null
        });
        const resultText = card().get('.settings-local-zone-test-result').text();
        expect(resultText).toContain('Test result');
        expect(resultText).toContain('Successful');
        expect(resultText).toContain('OK');
        expect(resultText).toContain('NOERROR (0)');
        expect(resultText).toContain('12.4 ms');
        expect(resultText).toContain('UDP');
        expect(resultText).toContain('192.168.50.2:5353');
        expect(resultText).toContain('printer.fritz.box.');
        expect(resultText).toContain('AAAA');
        expect(card().get('.settings-local-zone-answer-table').text()).toContain('fd00::20');
        expect(card().get('.settings-local-zone-answer-table').attributes('aria-label')).toBe('Answers');

        testResult = {
            success: false,
            zone: 'fritz.box.',
            name: 'printer.fritz.box',
            type: 'AAAA',
            rcode: 'SERVFAIL',
            rcodeValue: 2,
            status: 'servfail',
            answers: [],
            latencyMs: 2001,
            target: '192.168.50.2:5353',
            protocol: 'tcp',
            error: 'timeout'
        };
        await clickButton('Run test');
        expect(testRequests).toHaveLength(2);
        const failedText = card().get('.settings-local-zone-test-result').text();
        expect(failedText).toContain('Failed');
        expect(failedText).toContain('Server failure (SERVFAIL)');
        expect(failedText).toContain('Timeout while waiting for the target.');
        expect(failedText).toContain('No answer data.');
        expect(failedText).toContain('TCP');
        expect(card().find('.settings-local-zone-answer-table').exists()).toBe(false);

        testErrorResponse = { status: 400, body: 'LOCAL_ZONE_INVALID_QUERY_NAME: query name is not inside zone' };
        await clickButton('Run test');
        expect(testRequests).toHaveLength(3);
        expect(card().text()).toContain('Invalid query name');
        expect(card().find('.settings-local-zone-test-result').exists()).toBe(false);

        // Testing an unsaved rule without a target uses the stored values via the API.
        await card().get('[data-field="target"]').setValue('');
        testErrorResponse = { status: 400, body: 'LOCAL_ZONE_NOT_FOUND: no local DNS zone configured' };
        await clickButton('Run test');
        expect(testRequests[3]).toEqual({
            zone: 'fritz.box.',
            name: 'printer.fritz.box',
            type: 'AAAA'
        });
        expect(card().text()).toContain('No stored rule exists for this zone');
    });

    it('maps server errors and renders the German UI including fallback for unknown codes', async () => {
        let putResponse: MockResponseSpec = {
            status: 400,
            body: 'LOCAL_ZONE_DUPLICATE: zone fritz.box. is configured more than once'
        };
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            ['GET ' + LOCAL_ZONES_URL]: { body: [] },
            ['PUT ' + LOCAL_ZONES_URL]: () => putResponse,
            ['GET ' + LOCAL_ZONES_STATS_URL]: { body: [] }
        };
        await start(routes, { localeLanguage: 'de' });
        const view = () => wrapper!.find('.settings-dns-local-zones');
        expect(view().get('.settings-local-zones-title').text()).toBe('Lokale DNS-Zonen');
        expect(wrapper!.find('.settings-tabs').text()).toContain('Lokale DNS-Zonen');
        expect(view().text()).toContain('unverschlüsselt');
        expect(view().text()).toContain('DNSSEC');
        expect(view().text()).toContain('geschützte Geräte');
        expect(view().text()).toContain('REFUSED');
        expect(view().text()).toContain('Konfigurationssicherung');

        await clickButton('Regel hinzufügen');
        const card = () => view().findAll('.settings-local-zone-card')[0];
        expect(card().text()).toContain('Regel aktiv');
        expect(card().text()).toContain('Tor-/VPN-Freigabe (Standard: aus)');
        expect(card().text()).toContain('lokal mit REFUSED abgelehnt');
        await card().get('[data-field="zone"]').setValue('fritz.box');
        await card().get('[data-field="target"]').setValue('192.168.1.1');
        await clickButton('Speichern');
        expect(view().text()).toContain('Diese Zone ist bereits konfiguriert');
        expect(view().text()).not.toContain('LOCAL_ZONE_DUPLICATE');

        putResponse = { status: 400, body: 'LOCAL_ZONE_FUTURE: server detail' };
        await clickButton('Speichern');
        expect(view().text()).toContain('Unbekannter Fehler (LOCAL_ZONE_FUTURE)');
        expect(view().text()).toContain('server detail');
    });

    it('requires explicit confirmation for the DHCP router suggestion and revalidates on every click', async () => {
        let routerSuggestion: LocalDnsZoneRouterSuggestion = {
            available: false,
            address: '203.0.113.1',
            port: 53,
            error: 'LOCAL_ZONE_TARGET_NOT_ALLOWED: target address for zone fritz.box. must be internal'
        };
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            ['GET ' + LOCAL_ZONES_URL]: { body: [] },
            ['GET ' + LOCAL_ZONES_STATS_URL]: { body: [] },
            ['GET ' + LOCAL_ZONES_ROUTER_URL]: () => ({ body: routerSuggestion })
        };
        const mock = await start(routes);
        const view = () => wrapper!.find('.settings-dns-local-zones');
        expect(mock.count('GET', LOCAL_ZONES_ROUTER_URL)).toBe(0);
        expect(view().findAll('.settings-local-zone-card')).toHaveLength(0);

        await clickButton('Use DHCP router');
        expect(mock.count('GET', LOCAL_ZONES_ROUTER_URL)).toBe(1);
        expect(view().find('.settings-dialog').exists()).toBe(false);
        expect(view().findAll('.settings-local-zone-card')).toHaveLength(0);
        expect(view().text()).toContain('This target is not allowed');

        routerSuggestion = { available: false, address: null, port: 53, error: null };
        await clickButton('Use DHCP router');
        expect(mock.count('GET', LOCAL_ZONES_ROUTER_URL)).toBe(2);
        expect(view().find('.settings-dialog').exists()).toBe(false);
        expect(view().text()).toContain('No valid DHCP router is available as a target');

        routerSuggestion = { available: true, address: '192.168.1.1', port: 53, error: null };
        await clickButton('Use DHCP router');
        expect(mock.count('GET', LOCAL_ZONES_ROUTER_URL)).toBe(3);
        expect(view().findAll('.settings-local-zone-card')).toHaveLength(0);
        expect(wrapper!.find('.settings-dialog').text()).toContain('192.168.1.1:53');
        await wrapper!.findAll('.settings-dialog button')
            .find((button) => button.text().trim() === 'Cancel')!.trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(view().findAll('.settings-local-zone-card')).toHaveLength(0);

        await clickButton('Use DHCP router');
        expect(mock.count('GET', LOCAL_ZONES_ROUTER_URL)).toBe(4);
        expect(wrapper!.find('.settings-dialog').text()).toContain('The DHCP router 192.168.1.1:53 will be used as the target for a new rule.');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(view().findAll('.settings-local-zone-card')).toHaveLength(1);
        const card = () => view().findAll('.settings-local-zone-card')[0];
        expect((card().get('[data-field="target"]').element as HTMLInputElement).value).toBe('192.168.1.1');
        expect((card().get('[data-field="port"]').element as HTMLInputElement).value).toBe('53');
        expect((card().get('[data-field="zone"]').element as HTMLInputElement).value).toBe('');
        expect(document.activeElement).toBe(card().get('[data-field="zone"]').element);
        expect(view().text()).toContain('Unsaved changes');
        expect(view().text()).toContain('Router 192.168.1.1:53 was added as the target of a new rule');
        expect(mock.count('PUT', LOCAL_ZONES_URL)).toBe(0);
    });
});
