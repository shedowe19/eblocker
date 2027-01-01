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
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
    NavigationController,
    buildHashForState,
    getIdFromParam,
    resolveHash,
    type NavigationDeps
} from '../settings/router';
import {
    STATES,
    getFullUrlPattern,
    getNavbarStates,
    getParentChain,
    getStateByName,
    getSubStates,
    isStateUnder,
    states
} from '../settings/states';

function createDeps(overrides: Partial<{
    authenticated: boolean;
    productInfo: unknown;
    registrationInfo: Record<string, unknown> | undefined;
    features: string[];
    pageSpinner: boolean;
    globalSpinner: boolean;
}> = {}) {
    let authenticated = overrides.authenticated === true;
    const features = overrides.features || ['BAS', 'PRO', 'FAM', 'WOL'];
    const consoleService = {
        pageSpinner: overrides.pageSpinner === true,
        globalSpinner: overrides.globalSpinner === true,
        navBarOpen: false,
        isPageSpinner(value?: boolean): boolean {
            if (value !== undefined) {
                this.pageSpinner = value;
            }
            return this.pageSpinner;
        },
        isGlobalSpinner(value?: boolean): boolean {
            if (value !== undefined) {
                this.globalSpinner = value;
            }
            return this.globalSpinner;
        },
        initiallyShowNavBar(value?: boolean): boolean {
            if (value !== undefined) {
                this.navBarOpen = value;
            }
            return this.navBarOpen;
        }
    };
    const hashes: Array<{ hash: string; replace: boolean }> = [];
    const deps = {
        security: {
            isAuthenticated(): boolean {
                return authenticated;
            }
        },
        registration: {
            getProductInfo(): unknown {
                return overrides.productInfo !== undefined
                    ? overrides.productInfo
                    : (overrides.features ? {} : { productFeatures: features });
            },
            getRegistrationInfo(): Record<string, unknown> | undefined {
                return overrides.registrationInfo;
            },
            hasProductKey(key: string): boolean {
                return features.indexOf(key) > -1;
            }
        },
        console: consoleService,
        replaceHash(hash: string, replace?: boolean): void {
            hashes.push({ hash, replace: replace === true });
        }
    };
    return {
        deps,
        consoleService,
        hashes,
        setAuthenticated(value: boolean): void {
            authenticated = value;
        }
    };
}

function createRouter(overrides: Parameters<typeof createDeps>[0] = {}) {
    const harness = createDeps(overrides);
    const router = new NavigationController(harness.deps as unknown as NavigationDeps);
    return { router, ...harness };
}

describe('Settings routing - states, URLs and parameters', () => {
    it('defines all route groups and unique state names', () => {
        const names = states.map((state) => state.name);
        expect(new Set(names).size).toBe(names.length);
        const required = [
            STATES.PARENT, STATES.MAIN, STATES.DEFAULT, STATES.HOME, STATES.DEVICES, STATES.DEVICES_STATE,
            STATES.USERS, STATES.USER_DETAILS, STATES.BLACKLIST, STATES.WHITELIST, STATES.HTTPS,
            STATES.TRUSTED_APPS, STATES.TRUSTED_DOMAIN, STATES.DNS, STATES.DNS_SERVER_LIST,
            STATES.FILTER, STATES.FILTER_OVERVIEW, STATES.FILTER_DETAILS, STATES.FILTER_ANALYSIS,
            STATES.NETWORK, STATES.NETWORK_WIZARD, STATES.DOCTOR, STATES.VPN_HOME, STATES.VPN_HOME_WIZARD,
            STATES.VPN_CONNECT, 'tor', STATES.SYSTEM_PENDING, STATES.STAND_BY, STATES.BOOTING,
            STATES.UPDATING, STATES.SHUTDOWN, STATES.FACTORY_RESET_SCREEN, STATES.ACTIVATION,
            STATES.ACTIVATION_FINISH, STATES.LOGIN, STATES.LOGOUT, STATES.AUTH, STATES.RESET_PASSWORD,
            STATES.SPLASH, STATES.RESTORE_FROM_BACKUP, STATES.EXPIRED, STATES.PRINT,
            STATES.OPEN_SOURCE_LICENSES, STATES.OPEN_SOURCE_LICENSES_JAVA, STATES.OPEN_SOURCE_LICENSES_CCPP,
            STATES.OPEN_SOURCE_LICENSES_JAVASCRIPT, STATES.OPEN_SOURCE_LICENSES_RUBY,
            STATES.OPEN_SOURCE_LICENSES_DEBIAN, STATES.NOT_LICENSED
        ];
        required.forEach((name) => expect(names).toContain(name));
    });

    it('exposes the expected navigation sections in order', () => {
        expect(getNavbarStates().map((state) => state.name)).toEqual([
            'home', 'devices', 'parentalcontrol', 'anonymization', 'mobile', 'filter', 'dns', 'https',
            'system', 'network', 'doctor'
        ]);
    });

    it('builds parent chains, tab substates and ancestor checks', () => {
        expect(getParentChain('users').map((state) => state.name))
            .toEqual(['app', 'main', 'parentalcontrol', 'parentalcontrolstate', 'users']);
        expect(getSubStates('system').map((state) => state.name)).toEqual([
            'timeandlanguage', 'adminpassword', 'status', 'events', 'tasks', 'diagnostics', 'backup', 'reset'
        ]);
        expect(getSubStates('home').map((state) => state.name)).toEqual(['license', 'update', 'about', 'legal']);
        expect(getSubStates('filterstate', 'PRO').map((state) => state.name))
            .toEqual(['filteroverview', 'advancedsettings', 'filteranalysis']);
        expect(getSubStates('sslstate', 'PRO').map((state) => state.name)).toEqual([
            'sslstatus', 'sslcertificate', 'sslfails', 'sslexceptions', 'trustedapps', 'trusteddomains', 'manualrecording', 'httpsShield'
        ]);
        expect(getFullUrlPattern(STATES.HTTPS_SHIELD)).toBe('/https/shield');
        expect(isStateUnder('trustedapps', 'app')).toBe(true);
        expect(isStateUnder('standby', 'main')).toBe(false);
        expect(isStateUnder('main', 'main')).toBe(true);
        expect(getFullUrlPattern('users')).toBe('/parentalcontrol/users/:id');
        expect(getFullUrlPattern('devicedetails')).toBe('/devices/details');
        expect(getFullUrlPattern('standby')).toBe('/standby?origin');
        expect(getStateByName('doesnotexist')).toBeUndefined();
    });

    it('round-trips hashes for all URL states with sample parameters', () => {
        const samples: Record<string, Record<string, unknown>> = {
            users: { id: 7 },
            blacklists: { id: 3 },
            whitelists: { id: 4 },
            deviceslist: { id: '12' },
            filteroverview: { id: 5 },
            trustedapps: { id: 9 },
            vpnconnect: { id: 2 },
            standalone: { origin: 'DASHBOARD' }
        };
        states.filter((state) => !!state.url).forEach((state) => {
            const params = samples[state.name] || {};
            const hash = buildHashForState(state.name, { ...params });
            const resolved = resolveHash(hash);
            expect(resolved.name).toBe(state.name);
            if (samples[state.name]) {
                Object.keys(samples[state.name]).forEach((key) => {
                    if (resolved.name === 'standby') {
                        expect(resolved.params.origin).toBe(String(params.origin));
                    } else {
                        expect(String(resolved.params[key])).toBe(String(samples[state.name][key]));
                    }
                });
            }
        });
    });

    it('omits undefined path parameters and resolves the resulting hashes again', () => {
        expect(buildHashForState('users')).toBe('#!/parentalcontrol/users');
        expect(resolveHash('#!/parentalcontrol/users').name).toBe('users');
        expect(buildHashForState('deviceslist')).toBe('#!/devices/list');
        expect(resolveHash('#!/devices/list').name).toBe('deviceslist');
        expect(buildHashForState('filteroverview')).toBe('#!/filter/overview');
        expect(resolveHash('#!/filter/overview').name).toBe('filteroverview');
        expect(buildHashForState('userdetails')).toBe('#!/parentalcontrol/users/details');
        expect(resolveHash('#!/parentalcontrol/users/details').name).toBe('userdetails');
        expect(buildHashForState('blacklistdetails')).toBe('#!/parentalcontrol/blacklists/details');
        expect(resolveHash('#!/parentalcontrol/blacklists/details').name).toBe('blacklistdetails');
        expect(buildHashForState('trustedappsdetails')).toBe('#!/https/details');
        expect(resolveHash('#!/https/details').name).toBe('trustedappsdetails');
        expect(buildHashForState('vpnhomeassistent')).toBe('#!/mobile/assistent');
        expect(resolveHash('#!/mobile/assistent').name).toBe('vpnhomeassistent');
    });

    it('accepts hashes with or without hashbang, trailing slashes and encoded segments', () => {
        expect(resolveHash('#/system/status').name).toBe('status');
        expect(resolveHash('#!/system/status/').name).toBe('status');
        expect(resolveHash('#/devices/list/hello%20world').params.id).toBe('hello world');
        expect(resolveHash('#/standby?origin=SETUP').params.origin).toBe('SETUP');
        expect(resolveHash('#/standby?origin=SETUP').query.origin).toBe('SETUP');
        expect(resolveHash('').name).toBe(STATES.AUTH);
        expect(resolveHash('').empty).toBe(true);
        expect(resolveHash('#').empty).toBe(true);
        expect(resolveHash('#!').name).toBe(STATES.PARENT);
        expect(resolveHash('#!/').name).toBe(STATES.PARENT);
        expect(resolveHash('#!/unknown/path').name).toBe(STATES.AUTH);
        expect(resolveHash('#!/unknown/path').unknown).toBe(true);
    });

    it('forwards extra query parameters through goToState and buildHashForState', () => {
        const hash = buildHashForState('devicedetails', {
            query: { deviceId: 'device:1', tab: 'rules', domain: 'api.example-app.com', action: 'ALLOW', includeSubdomains: 'false' }
        });
        expect(hash).toBe('#!/devices/details?deviceId=device%3A1&tab=rules&domain=api.example-app.com&action=ALLOW&includeSubdomains=false');
        const resolved = resolveHash(hash);
        expect(resolved.name).toBe('devicedetails');
        expect(resolved.params.query).toEqual({
            deviceId: 'device:1', tab: 'rules', domain: 'api.example-app.com', action: 'ALLOW', includeSubdomains: 'false'
        });
        expect(resolved.query).toEqual(resolved.params.query);
        const { router } = createRouter({ authenticated: true });
        router.bootToShell();
        router.goToState('devicedetails', {
            entry: { id: 'device:1' },
            initialTab: 'rules',
            prefill: { domain: 'api.example-app.com', action: 'ALLOW', includeSubdomains: false },
            query: { deviceId: 'device:1', tab: 'rules', domain: 'api.example-app.com', action: 'ALLOW', includeSubdomains: 'false' }
        });
        expect(router.current.value.name).toBe('devicedetails');
        expect(router.current.value.query).toEqual({
            deviceId: 'device:1', tab: 'rules', domain: 'api.example-app.com', action: 'ALLOW', includeSubdomains: 'false'
        });
        expect(router.current.value.params.query).toEqual(router.current.value.query);
    });

    it('builds query parameters for standby and encodes values', () => {
        expect(buildHashForState('standby', { origin: 'SETUP' })).toBe('#!/standby?origin=SETUP');
        expect(buildHashForState('standby', { origin: 'a b' })).toBe('#!/standby?origin=a%20b');
        expect(buildHashForState('standby')).toBe('#!/standby');
        expect(buildHashForState('users', { param: { id: 5 } })).toBe('#!/parentalcontrol/users/5');
        expect(buildHashForState('doesnotexist')).toBe('#!/auth');
        expect(buildHashForState('auth')).toBe('#!/auth');
        expect(buildHashForState('app')).toBe('#!/');
    });

    it('parses ids from route params', () => {
        expect(getIdFromParam(undefined)).toBeUndefined();
        expect(getIdFromParam({ id: '42' })).toBe(42);
        expect(getIdFromParam({ id: -3 })).toBe(-3);
        expect(getIdFromParam({ param: { id: '17' } })).toBe(17);
        expect(getIdFromParam({ param: { id: 'abc' } })).toBe('abc');
        expect(getIdFromParam({ param: { id: 9 } })).toBe(9);
        expect(getIdFromParam({})).toBeUndefined();
    });
});

describe('Settings routing - guards, redirects and transitions', () => {
    afterEach(() => {
        vi.useRealTimers();
    });

    it('redirects an initial target through the app shell and stores it as workflow', () => {
        const { router, hashes } = createRouter({ authenticated: true });
        const result = router.transition('system', {});
        expect(result.entered).toBe(true);
        expect(router.current.value.name).toBe(STATES.PARENT);
        expect(router.getWorkflowState()).toBe('system');
        expect(hashes.map((entry) => entry.hash)).toContain('#!/');
    });

    it('stores initial state and params as workflow and boots to the shell', () => {
        const { router } = createRouter({ authenticated: false });
        const match = resolveHash('#!/devices/list/5');
        const result = router.bootFromHash(match);
        expect(result.entered).toBe(true);
        expect(router.current.value.name).toBe(STATES.PARENT);
        expect(router.getWorkflowState()).toBe('deviceslist');
        expect(router.getWorkflowParam()).toEqual({ id: '5' });
        expect(router.isStateValid('deviceslist')).toBe(true);
        expect(router.isStateValid('nope')).toBe(false);
    });

    it('does not store workflow for auth, login or logout', () => {
        const { router } = createRouter();
        router.setWorkflowState('logout');
        expect(router.getWorkflowState()).toBeUndefined();
        router.setWorkflowState('login');
        expect(router.getWorkflowState()).toBeUndefined();
        router.setWorkflowState('auth');
        expect(router.getWorkflowState()).toBeUndefined();
        router.setWorkflowState('system', { test: true });
        expect(router.getWorkflowState()).toBe('system');
        expect(router.getWorkflowParam()).toEqual({ test: true });
        router.clearWorkflow();
        expect(router.getWorkflowState()).toBeUndefined();
        expect(router.getWorkflowParam()).toBeUndefined();
    });

    it('persists the workflow flag until explicitly reset', () => {
        const { router } = createRouter();
        expect(router.isWorkflowStatePersistent()).toBe(false);
        router.isWorkflowStatePersistent(true);
        expect(router.isWorkflowStatePersistent()).toBe(true);
        router.isWorkflowStatePersistent(false);
        expect(router.isWorkflowStatePersistent()).toBe(false);
    });

    it('redirects unauthenticated access to protected states to auth', () => {
        const { router } = createRouter({ authenticated: false });
        router.bootToShell();
        const result = router.goToState('devices');
        expect(result.entered).toBe(true);
        expect(router.current.value.name).toBe(STATES.AUTH);
    });

    it('allows ignoreHook states without authentication', () => {
        const { router } = createRouter({ authenticated: false });
        router.bootToShell();
        ['login', 'resetpassword', 'activation', 'activationfinish', 'print', 'standby', 'booting',
            'updating', 'shutdown', 'factoryResetScreen', 'expired', 'restoreFromBackup', 'splashscreen',
            'openSourceLicenses', 'openSourceLicensesJava', 'openSourceLicensesCCPP', 'openSourceLicensesJavascript',
            'openSourceLicensesRuby', 'openSourceLicensesDebian', 'logout'].forEach((name) => {
            const result = router.goToState(name);
            expect(result.entered).toBe(true);
            expect(router.current.value.name).toBe(name);
        });
    });

    it('handles the login guard: allowed when logged out, redirected to auth when authenticated', () => {
        const harness = createRouter({ authenticated: false });
        harness.router.bootToShell();
        expect(harness.router.goToState('login').entered).toBe(true);
        expect(harness.router.current.value.name).toBe('login');

        harness.setAuthenticated(true);
        harness.router.goToState('login');
        expect(harness.router.current.value.name).toBe('auth');
    });

    it('redirects to default when product info is missing', () => {
        const { router } = createRouter({ authenticated: true, productInfo: null });
        router.bootToShell();
        const result = router.goToState('system');
        expect(result.entered).toBe(false);
        expect(router.current.value.name).toBe(STATES.PARENT);
    });

    it('redirects default to license when license type is NONE or about to expire', () => {
        const none = createRouter({
            authenticated: true,
            registrationInfo: { licenseType: 'NONE' }
        });
        none.router.bootToShell();
        expect(none.router.goToState('default').entered).toBe(true);
        expect(none.router.current.value.name).toBe('license');

        const expiring = createRouter({
            authenticated: true,
            registrationInfo: { licenseType: 'lifetime', licenseAboutToExpire: true }
        });
        expiring.router.bootToShell();
        expiring.router.goToState('default');
        expect(expiring.router.current.value.name).toBe('license');
    });

    it('redirects default to devices and opens the navbar when requested', () => {
        const harness = createRouter({
            authenticated: true,
            registrationInfo: { licenseType: 'lifetime', licenseAboutToExpire: false }
        });
        harness.router.bootToShell();
        harness.router.goToState('default', { openNavbar: true });
        expect(harness.router.current.value.name).toBe('deviceslist');
        expect(harness.consoleService.initiallyShowNavBar()).toBe(true);
        expect(harness.router.activeStateName.value).toBe('devices');
    });

    it('follows state redirect chains for all tab parents', () => {
        const { router } = createRouter({ authenticated: true });
        router.bootToShell();
        expect(router.goToState('home').entered).toBe(true);
        expect(router.current.value.name).toBe('license');
        expect(router.goToState('devices').entered).toBe(true);
        expect(router.current.value.name).toBe('deviceslist');
        expect(router.goToState('parentalcontrol').entered).toBe(true);
        expect(router.current.value.name).toBe('users');
        expect(router.goToState('https').entered).toBe(true);
        expect(router.current.value.name).toBe('sslstatus');
        expect(router.goToState('anonymization').entered).toBe(true);
        expect(router.current.value.name).toBe('tor');
        expect(router.goToState('dns').entered).toBe(true);
        expect(router.current.value.name).toBe('dnsstatus');
        expect(router.goToState('filter').entered).toBe(true);
        expect(router.current.value.name).toBe('filteroverview');
        expect(router.goToState('network').entered).toBe(true);
        expect(router.current.value.name).toBe('networksettings');
        expect(router.goToState('system').entered).toBe(true);
        expect(router.current.value.name).toBe('timeandlanguage');
    });

    it('redirects to notLicensed when the required product feature is missing and keeps the active section', () => {
        const { router } = createRouter({
            authenticated: true,
            features: ['BAS', 'WOL']
        });
        router.bootToShell();
        expect(router.goToState('filter').entered).toBe(true);
        expect(router.current.value.name).toBe(STATES.NOT_LICENSED);
        expect(router.activeStateName.value).toBe('filter');
    });

    it('hides tasks unless dynamic tasksEnabled is true', () => {
        const { router } = createRouter({ authenticated: true });
        router.bootToShell();
        expect(router.isStateHidden('tasks')).toBe(true);
        expect(router.isStateHidden('home')).toBe(false);
        const rejected = router.goToState('tasks');
        expect(rejected.entered).toBe(false);
        expect(rejected.cancelled).toBe(true);
        expect(router.current.value.name).toBe(STATES.PARENT);
        router.setDynamicFlags({ tasksEnabled: true });
        expect(router.isStateHidden('tasks')).toBe(false);
        const entered = router.goToState('tasks');
        expect(entered.entered).toBe(true);
        expect(router.current.value.name).toBe('tasks');
    });

    it('disables SSL states when sslEnabled is false and DNS states when DNS is disabled or not custom', () => {
        const { router } = createRouter({ authenticated: true });
        router.bootToShell();
        router.setDynamicFlags({ sslEnabled: false });
        expect(router.isStateDisabled('sslcertificate')).toBe(true);
        expect(router.goToState('sslcertificate').entered).toBe(true);
        expect(router.current.value.name).toBe('deviceslist');

        router.setDynamicFlags({ sslEnabled: true, dnsEnabled: false });
        expect(router.isStateDisabled('dnslocal')).toBe(true);
        router.setDynamicFlags({ dnsEnabled: true, dnsCustom: false });
        expect(router.isStateDisabled('dnslocal')).toBe(false);
        expect(router.isStateDisabled('dnsserver')).toBe(true);
        expect(router.getStateTranslationKey(getStateByName('dnsserver'))).toBe('ADMINCONSOLE.DNS_SERVER.LABEL_NO_EDIT');
        router.setDynamicFlags({ dnsCustom: true });
        expect(router.isStateDisabled('dnsserver')).toBe(false);
        expect(router.getStateTranslationKey(getStateByName('dnsserver'))).toBe('ADMINCONSOLE.DNS_SERVER.LABEL');
        router.goToState('dnsserver');
        expect(router.current.value.name).toBe('dnsserver');

        router.goToState('dnslocal');
        router.setDynamicFlags({ dnsEnabled: false });
        router.goToState('dnslocal');
        expect(router.current.value.name).toBe('deviceslist');
    });

    it('exposes independent secure DNS server list tabs that only require DNS to be enabled', () => {
        const { router } = createRouter({ authenticated: true });
        router.bootToShell();
        expect(getSubStates('dnsstate').map((state) => state.name)).toEqual([
            'dnsstatus', 'dnsserver', 'dnssecserver', 'dnsdotserver', 'dnsdohserver', 'dnslocal', 'dnslocalzones'
        ]);
        expect(getFullUrlPattern(STATES.DNS_SECURE_LIST)).toBe('/dns/dnssecserver');
        expect(getFullUrlPattern(STATES.DNS_DOT_LIST)).toBe('/dns/dotserver');
        expect(getFullUrlPattern(STATES.DNS_DOH_LIST)).toBe('/dns/dohserver');
        router.setDynamicFlags({ dnsEnabled: false, dnsCustom: false });
        for (const name of [STATES.DNS_SECURE_LIST, STATES.DNS_DOT_LIST, STATES.DNS_DOH_LIST]) {
            expect(router.isStateDisabled(name)).toBe(true);
        }
        router.setDynamicFlags({ dnsEnabled: true, dnsCustom: false });
        for (const name of [STATES.DNS_SECURE_LIST, STATES.DNS_DOT_LIST, STATES.DNS_DOH_LIST]) {
            expect(router.isStateDisabled(name)).toBe(false);
        }
        expect(router.isStateDisabled(STATES.DNS_SERVER_LIST)).toBe(true);
        expect(router.getStateTranslationKey(getStateByName(STATES.DNS_SECURE_LIST)))
            .toBe('ADMINCONSOLE.DNS_SERVER.LABEL_DNSSEC');
        expect(router.getStateTranslationKey(getStateByName(STATES.DNS_DOT_LIST)))
            .toBe('ADMINCONSOLE.DNS_SERVER.LABEL_DOT');
        expect(router.getStateTranslationKey(getStateByName(STATES.DNS_DOH_LIST)))
            .toBe('ADMINCONSOLE.DNS_SERVER.LABEL_DOH');
        router.goToState(STATES.DNS_DOT_LIST);
        expect(router.current.value.name).toBe(STATES.DNS_DOT_LIST);
        expect(router.current.value.path).toBe('#!/dns/dotserver');
    });

    it('respects manually disabled states', () => {
        const { router } = createRouter({ authenticated: true });
        router.bootToShell();
        router.disableState('events', true);
        expect(router.isStateDisabled('events')).toBe(true);
        expect(router.goToState('events').entered).toBe(true);
        expect(router.current.value.name).toBe('deviceslist');
        router.disableState('events', false);
        expect(router.isStateDisabled('events')).toBe(false);
    });

    it('updates active navbar state for main child routes and allowActive states', () => {
        const { router } = createRouter({ authenticated: true });
        router.bootToShell();
        router.goToState('adminpassword');
        expect(router.activeStateName.value).toBe('system');
        expect(router.getActiveState()?.name).toBe('system');
        router.goToState('activation');
        expect(router.activeStateName.value).toBe('activation');
        router.resetActiveStates();
        expect(router.activeStateName.value).toBeUndefined();
        expect(router.getActiveState()).toBeUndefined();
        router.goToState('print');
        expect(router.activeStateName.value).toBe('print');
        router.setHighlightedNavbarItem('devices', true);
        expect(router.activeStateName.value).toBe('devices');
        router.setHighlightedNavbarItem('devices', false);
        expect(router.activeStateName.value).toBeUndefined();
    });

    it('special-cases activation finish heading and print state highlighting', () => {
        const { router } = createRouter({ authenticated: false });
        router.bootToShell();
        router.goToState('activation');
        router.goToState('activationfinish');
        expect(router.translationOverrides.activationfinish).toBe('ADMINCONSOLE.ACTIVATION_FINISH.TOOLBAR.TITLE');
        expect(router.getStateTranslationKey(getStateByName('activationfinish')))
            .toBe('ADMINCONSOLE.ACTIVATION_FINISH.TOOLBAR.TITLE');
        router.goToState('devices');
        router.goToState('activationfinish');
        expect(router.translationOverrides.activationfinish).toBe('ADMINCONSOLE.ACTIVATION_FINISH.TOOLBAR.TITLE_REMIND');
        expect(router.getStateTranslationKey(getStateByName('activationfinish')))
            .toBe('ADMINCONSOLE.ACTIVATION_FINISH.TOOLBAR.TITLE_REMIND');
    });

    it('writes hashes on transitions and supports replace', () => {
        vi.useFakeTimers();
        const { router, hashes } = createRouter({ authenticated: true });
        router.bootToShell();
        router.goToState('system', { id: 1 });
        expect(hashes[hashes.length - 1]).toEqual({ hash: '#!/system/locale', replace: false });
        router.goToState('adminpassword', undefined, { replace: true });
        expect(hashes[hashes.length - 1]).toEqual({ hash: '#!/system/adminpassword', replace: true });
        expect(router.isApplyingHash()).toBe(true);
        expect(router.handleHashChange('#!/devices/list').entered).toBe(false);
        vi.runAllTimers();
        expect(router.isApplyingHash()).toBe(false);
    });

    it('processes external hash changes and ignores unchanged targets', () => {
        vi.useFakeTimers();
        const { router, hashes } = createRouter({ authenticated: true });
        router.bootToShell();
        router.goToState('deviceslist');
        vi.runAllTimers();
        const before = hashes.length;
        const same = router.handleHashChange('#!/devices/list');
        expect(same.entered).toBe(false);
        expect(hashes.length).toBe(before);

        const changed = router.handleHashChange('#!/system/events');
        expect(changed.entered).toBe(true);
        expect(router.current.value.name).toBe('events');
        expect(router.activeStateName.value).toBe('system');

        const unknown = router.handleHashChange('#!/does/not/exist');
        expect(unknown.entered).toBe(true);
        expect(router.current.value.name).toBe(STATES.AUTH);
        expect(hashes[hashes.length - 1].hash).toBe('#!/auth');
    });

    it('boots from hash only once and stores deep-link workflow on first external hash', () => {
        const { router } = createRouter({ authenticated: false });
        const result = router.handleHashChange('#!/system/status');
        expect(result.entered).toBe(true);
        expect(router.current.value.name).toBe(STATES.PARENT);
        expect(router.getWorkflowState()).toBe('status');
        expect(router.getWorkflowParam()).toEqual({});
    });

    it('supports typed workflows via goToState wrappers', () => {
        const { router } = createRouter({ authenticated: true });
        router.bootToShell();
        const result = router.goToState('users', { id: 4, origin: 'SETUP' });
        expect(result.entered).toBe(true);
        expect(router.current.value.params.id).toBe(4);
        expect(router.current.value.query.origin).toBe('SETUP');
        expect(router.current.value.path).toBe('#!/parentalcontrol/users/4');
    });

    it('resets target references when redirecting to the same visited state', () => {
        const { router } = createRouter({ authenticated: true, productInfo: null });
        router.bootToShell();
        const result = router.transition('nonexistent', {});
        expect(result.entered).toBe(false);
        expect(result.cancelled).toBe(true);
    });

    it('updates form dirty flag, translation overrides and reload handling', () => {
        const { router } = createRouter();
        expect(router.isFormDirty()).toBe(false);
        router.isFormDirty(true);
        expect(router.isFormDirty()).toBe(true);
        router.translationOverrides.system = 'OVERRIDE';
        const state = getStateByName('system');
        expect(router.getStateTranslationKey(state)).toBe('OVERRIDE');
        delete router.translationOverrides.system;
        expect(router.getStateTranslationKey(state)).toBe('ADMINCONSOLE.SYSTEM.LABEL');
        expect(router.getSubStates('home').length).toBe(4);
        expect(router.getStates().length).toBe(states.length);
        expect(router.getParentChain('users').length).toBe(5);
    });
});
