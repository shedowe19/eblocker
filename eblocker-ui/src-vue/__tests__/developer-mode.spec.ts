import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick, reactive, ref } from 'vue';
import { ApiError } from '../shared/api/http';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { AdminApiClient } from '../settings/services/AdminApi';
import { DeveloperService, developerErrorKey } from '../settings/services/developer';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import LicensePage from '../settings/components/pages/LicensePage.vue';
import SettingsApp from '../settings/App.vue';
import { STATES, getNavbarStates, getStateByName } from '../settings/states';
import { NavigationController, type NavigationDeps } from '../settings/router';
import { createMockFetch, setLocation, setWindowWidth, settle } from './helpers';
import {
    findButtonExact,
    makeSettingsMock,
    makeSettingsRoutes,
    settleSettings,
    type SettingsRouteOptions
} from './settings-helpers';

function makeLogger() {
    return {
        debug: vi.fn(),
        info: vi.fn(),
        warn: vi.fn(),
        error: vi.fn()
    };
}

const ACTIVATED_AT = Date.UTC(2026, 11, 30, 12, 0, 0);

describe('DeveloperService', () => {
    it('loads the developer status and stores it in reactive state', async () => {
        const mock = createMockFetch({
            'GET /api/adminconsole/developer/status': {
                body: {
                    active: true,
                    activatedAt: ACTIVATED_AT,
                    deviceId: 'eb-admin-1',
                    serverUrl: 'https://license.example',
                    sshEnabled: true,
                    sshRunning: false,
                    rootPasswordSet: true,
                    sshKeyCount: 2
                }
            }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const logger = makeLogger();
        const developer = new DeveloperService(api, logger);

        expect(developer.isActive()).toBe(false);
        expect(developer.state.active).toBe(false);
        expect(developer.state.statusLoaded).toBe(false);

        const response = await developer.getStatus();
        expect(response.data.active).toBe(true);
        expect(developer.isActive()).toBe(true);
        expect(developer.state.active).toBe(true);
        expect(developer.state.activatedAt).toBe(ACTIVATED_AT);
        expect(developer.state.statusLoaded).toBe(true);
        expect(developer.state.error).toBeUndefined();
        expect(developer.state.developerModeActive).toBe(true);
        expect(developer.state.statusError).toBeUndefined();
        expect(developer.developerModeActive).toBe(true);

        const request = mock.find('GET', '/api/adminconsole/developer/status')[0];
        expect(request.headers.get('Authorization')).toBe('Bearer admin-jwt');

        await developer.status();
        expect(mock.count('GET', '/api/adminconsole/developer/status')).toBe(2);
        expect(developer.isActive()).toBe(true);
    });

    it('keeps statusLoaded false after a failed status request so a later retry succeeds', async () => {
        const mock = createMockFetch({
            'GET /api/adminconsole/developer/status': { status: 500, body: {} }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const logger = makeLogger();
        const developer = new DeveloperService(api, logger);

        await developer.getStatus().catch(() => undefined);
        expect(developer.state.statusLoaded).toBe(false);
        expect(developer.state.error).toBeDefined();

        mock.route('GET', '/api/adminconsole/developer/status', {
            body: { active: true, activatedAt: ACTIVATED_AT }
        });
        await developer.getStatus();
        expect(developer.state.statusLoaded).toBe(true);
        expect(developer.state.active).toBe(true);
        expect(developer.state.error).toBeUndefined();
    });

    it('trims and uppercases the key before activation and never stores or logs it', async () => {
        let receivedBody: unknown;
        const mock = createMockFetch({
            'POST /api/adminconsole/developer/activate': (request) => {
                receivedBody = request.body;
                return { body: { active: true, activatedAt: ACTIVATED_AT } };
            }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const logger = makeLogger();
        const developer = new DeveloperService(api, logger);

        const response = await developer.activate('  abcd2345  ');

        expect(receivedBody).toEqual({ key: 'ABCD2345' });
        expect(response.data.active).toBe(true);
        expect(developer.isActive()).toBe(true);
        expect(developer.state.active).toBe(true);
        expect(developer.state.activatedAt).toBe(ACTIVATED_AT);
        expect(developer.state.error).toBeUndefined();
        expect(JSON.stringify(developer.state)).not.toContain('ABCD2345');
        for (const logFn of Object.values(logger)) {
            expect(JSON.stringify((logFn as any).mock.calls)).not.toContain('ABCD2345');
            expect(JSON.stringify((logFn as any).mock.calls)).not.toContain('abcd2345');
        }
        expect(mock.find('POST', '/api/adminconsole/developer/activate')[0].headers.get('Authorization'))
            .toBe('Bearer admin-jwt');
    });

    it('rejects a blank key locally with the invalid key error and no request', async () => {
        const mock = createMockFetch({});
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const developer = new DeveloperService(api, makeLogger());

        await expect(developer.activate('   ')).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_KEY');
        expect(mock.requests).toHaveLength(0);
        expect(developer.state.error).toBe('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_KEY');
        expect(developer.isActive()).toBe(false);
    });

    it('maps backend error message keys to translated i18n error keys', () => {
        const cases: Array<[string, string]> = [
            ['adminconsole.developer.error.invalidKey', 'ADMINCONSOLE.DEVELOPER.ERROR.INVALID_KEY'],
            ['adminconsole.developer.error.rateLimited', 'ADMINCONSOLE.DEVELOPER.ERROR.RATE_LIMITED'],
            ['adminconsole.developer.error.serverUnreachable', 'ADMINCONSOLE.DEVELOPER.ERROR.SERVER_UNREACHABLE'],
            ['adminconsole.developer.error.serverError', 'ADMINCONSOLE.DEVELOPER.ERROR.SERVER_ERROR'],
            ['adminconsole.developer.error.invalidResponse', 'ADMINCONSOLE.DEVELOPER.ERROR.INVALID_RESPONSE'],
            ['adminconsole.developer.error.invalidToken', 'ADMINCONSOLE.DEVELOPER.ERROR.INVALID_TOKEN'],
            ['adminconsole.developer.error.inactive', 'ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE'],
            ['adminconsole.developer.error.invalidRequest', 'ADMINCONSOLE.DEVELOPER.ERROR.INVALID_REQUEST'],
            ['adminconsole.developer.error.invalidPassword', 'ADMINCONSOLE.DEVELOPER.ERROR.INVALID_PASSWORD'],
            ['adminconsole.developer.error.invalidSshKey', 'ADMINCONSOLE.DEVELOPER.ERROR.INVALID_SSH_KEY'],
            ['adminconsole.developer.error.passwordTooShort', 'ADMINCONSOLE.DEVELOPER.ERROR.PASSWORD_TOO_SHORT'],
            ['adminconsole.developer.error.credentialsRequired', 'ADMINCONSOLE.DEVELOPER.ERROR.CREDENTIALS_REQUIRED'],
            ['adminconsole.developer.error.caGenerationFailed', 'ADMINCONSOLE.DEVELOPER.ERROR.CA_GENERATION_FAILED'],
            ['adminconsole.developer.error.cacheClearFailed', 'ADMINCONSOLE.DEVELOPER.ERROR.CACHE_CLEAR_FAILED'],
            ['adminconsole.developer.error.historyUnavailable', 'ADMINCONSOLE.DEVELOPER.ERROR.HISTORY_UNAVAILABLE'],
            ['adminconsole.developer.error.historyProtected', 'ADMINCONSOLE.DEVELOPER.ERROR.HISTORY_PROTECTED']
        ];
        cases.forEach(([backendKey, expected]) => {
            expect(developerErrorKey(new ApiError(400, 'Bad Request', backendKey))).toBe(expected);
            expect(expected).not.toBe('ADMINCONSOLE.DEVELOPER.ERROR.UNKNOWN');
        });
        expect(developerErrorKey(new ApiError(409, 'Conflict', 'adminconsole.developer.error.historyUnavailable')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.HISTORY_UNAVAILABLE');
        expect(developerErrorKey(new ApiError(403, 'Forbidden', 'adminconsole.developer.error.historyProtected')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.HISTORY_PROTECTED');
        expect(developerErrorKey(new ApiError(400, 'Bad Request', { error: 'adminconsole.developer.error.rateLimited' })))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.RATE_LIMITED');
        expect(developerErrorKey(new ApiError(400, 'Bad Request', { error: 'invalid_key' })))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_KEY');
        expect(developerErrorKey('ADMINCONSOLE.DEVELOPER.ERROR.SERVER_UNREACHABLE'))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.SERVER_UNREACHABLE');
        expect(developerErrorKey(new Error('boom'))).toBe('ADMINCONSOLE.DEVELOPER.ERROR.UNKNOWN');
    });

    it.each([
        ['adminconsole.developer.error.invalidKey', 'ADMINCONSOLE.DEVELOPER.ERROR.INVALID_KEY'],
        ['adminconsole.developer.error.rateLimited', 'ADMINCONSOLE.DEVELOPER.ERROR.RATE_LIMITED'],
        ['adminconsole.developer.error.serverUnreachable', 'ADMINCONSOLE.DEVELOPER.ERROR.SERVER_UNREACHABLE'],
        ['adminconsole.developer.error.serverError', 'ADMINCONSOLE.DEVELOPER.ERROR.SERVER_ERROR'],
        ['adminconsole.developer.error.invalidToken', 'ADMINCONSOLE.DEVELOPER.ERROR.INVALID_TOKEN']
    ])('rejects activation with the mapped error for %s', async (backendKey, expectedKey) => {
        const mock = createMockFetch({
            'POST /api/adminconsole/developer/activate': { status: 400, body: backendKey }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const developer = new DeveloperService(api, makeLogger());

        await expect(developer.activate('ABCD2345')).rejects.toBe(expectedKey);
        expect(developer.state.error).toBe(expectedKey);
        expect(developer.state.active).toBe(false);
        expect(developer.isActive()).toBe(false);
    });

    it('deactivates and clears the active state', async () => {
        const mock = createMockFetch({
            'POST /api/adminconsole/developer/deactivate': { body: { active: false } }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const developer = new DeveloperService(api, makeLogger());
        developer.state.active = true;
        developer.state.activatedAt = ACTIVATED_AT;

        const response = await developer.deactivate();

        expect(response.data.active).toBe(false);
        expect(developer.isActive()).toBe(false);
        expect(developer.state.active).toBe(false);
        expect(developer.state.activatedAt).toBeNull();
        expect(developer.state.error).toBeUndefined();
        expect(mock.count('POST', '/api/adminconsole/developer/deactivate')).toBe(1);
    });

    it('maps a deactivation error and keeps the state unchanged', async () => {
        const mock = createMockFetch({
            'POST /api/adminconsole/developer/deactivate': {
                status: 403,
                body: 'adminconsole.developer.error.inactive'
            }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const developer = new DeveloperService(api, makeLogger());

        await expect(developer.deactivate()).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE');
        expect(developer.state.error).toBe('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE');
    });
});

function makeDeveloperStub(options: {
    active?: boolean;
    activatedAt?: number | null;
    statusLoaded?: boolean;
    activateImpl?: (key: string) => Promise<unknown>;
    deactivateImpl?: () => Promise<unknown>;
} = {}) {
    const state = reactive({
        active: options.active === true,
        activatedAt: options.activatedAt !== undefined ? options.activatedAt : null as number | null,
        statusLoaded: options.statusLoaded !== false,
        error: undefined as string | undefined
    });
    const activate = vi.fn(options.activateImpl || (async (key: string) => {
        void key;
        state.active = true;
        if (state.activatedAt === null) {
            state.activatedAt = ACTIVATED_AT;
        }
        state.error = undefined;
        return { data: { active: true, activatedAt: state.activatedAt } };
    }));
    const deactivate = vi.fn(options.deactivateImpl || (async () => {
        state.active = false;
        state.activatedAt = null;
        state.error = undefined;
        return { data: { active: false } };
    }));
    const getStatus = vi.fn(async () => ({
        data: { active: state.active, activatedAt: state.activatedAt }
    }));
    return {
        state,
        getStatus,
        activate,
        deactivate,
        isActive: () => state.active === true
    };
}

function makeLicenseContext(developer: unknown, language: 'en' | 'de' = 'en', overrides: Record<string, unknown> = {}) {
    const i18n = createI18n(settingsMessages, language);
    const notifications = { info: vi.fn(), warning: vi.fn(), error: vi.fn() };
    const router = {
        current: ref({ name: 'license', params: {}, query: {}, path: '#!/home/license' }),
        goToState: vi.fn(),
        setWorkflowState: vi.fn(),
        clearWorkflow: vi.fn(),
        setDynamicFlags: vi.fn()
    };
    const dialogService = { confirm: vi.fn(async () => true) };
    const base: Record<string, any> = {
        i18n,
        notifications,
        router,
        dialogService,
        logger: makeLogger(),
        developer,
        registration: {
            getRegistrationInfo: () => ({
                deviceId: 'eb-1',
                deviceName: 'Test eBlocker',
                registrationState: 'OK',
                licenseType: 'lifetime',
                licenseLifetime: true,
                deviceRegisteredAt: '2026-01-01T10:00:00Z',
                productInfo: {
                    productId: 'FAMLFT',
                    productName: 'eBlocker Family',
                    productFeatures: ['WOL', 'BAS', 'PRO', 'FAM']
                }
            }),
            isLocalMode: () => true,
            isEvaluationLicense: () => false,
            hasProductKey: () => true,
            loadRegistrationInfo: vi.fn(async () => ({ data: {} }))
        },
        setup: {
            getInfo: vi.fn(async () => ({ data: { setupRequired: false, localMode: true } }))
        },
        ...overrides
    };
    return base as unknown as SettingsContext & Record<string, any>;
}

function mountLicensePage(ctx: SettingsContext) {
    return mount(LicensePage, {
        global: { provide: { [settingsContextKey]: ctx } }
    });
}

describe('LicensePage Developer Mode card', () => {
    it('shows the inactive activation card with explanation, key input and activate button', async () => {
        const developer = makeDeveloperStub();
        const ctx = makeLicenseContext(developer);
        const wrapper = mountLicensePage(ctx);
        await settle();

        const card = wrapper.get('.settings-license-developer-card');
        expect(card.text()).toContain('Developer Mode');
        expect(card.text()).toContain('online');
        expect(card.text()).toContain('rotating developer key');
        expect(card.text()).toContain('stays unlocked');
        const input = card.get('input[name="developerKey"]');
        expect(input.attributes('maxlength')).toBe('16');
        expect(input.attributes('autocomplete')).toBe('off');
        expect(card.find('label').text()).toContain('Developer key');
        const button = findButtonExact(wrapper, 'Activate');
        expect(button.attributes('type')).toBe('submit');
        expect(button.attributes('disabled')).toBeUndefined();
        wrapper.unmount();
    });

    it('converts input to uppercase, trims it and calls activate with the normalized key', async () => {
        const developer = makeDeveloperStub();
        const ctx = makeLicenseContext(developer);
        const wrapper = mountLicensePage(ctx);
        await settle();

        const input = wrapper.get('input[name="developerKey"]');
        await input.setValue('  abcd2345  ');
        expect((input.element as HTMLInputElement).value).toBe('  ABCD2345  ');
        await wrapper.get('form.settings-developer-form').trigger('submit');
        await settle();

        expect(developer.activate).toHaveBeenCalledTimes(1);
        expect(developer.activate).toHaveBeenCalledWith('ABCD2345');
        expect(developer.state.active).toBe(true);
        expect(wrapper.find('.settings-license-developer-card input[name="developerKey"]').exists()).toBe(false);
        expect(wrapper.get('.settings-license-developer-card').text()).toContain('Developer Mode active since');
        wrapper.unmount();
    });

    it('shows a busy state while activation is pending', async () => {
        let resolveActivation!: (value: unknown) => void;
        const developer = makeDeveloperStub({
            activateImpl: () => new Promise((resolve) => {
                resolveActivation = resolve;
            })
        });
        const ctx = makeLicenseContext(developer);
        const wrapper = mountLicensePage(ctx);
        await settle();

        await wrapper.get('input[name="developerKey"]').setValue('abcd2345');
        await wrapper.get('form.settings-developer-form').trigger('submit');
        await nextTick();

        const button = wrapper.get('form.settings-developer-form button[type="submit"]');
        expect(button.attributes('disabled')).toBeDefined();
        expect(button.text()).toContain('Activating...');

        resolveActivation({ data: { active: true, activatedAt: ACTIVATED_AT } });
        await settle();
        expect(wrapper.get('form.settings-developer-form button[type="submit"]').attributes('disabled')).toBeUndefined();
        wrapper.unmount();
    });

    it.each([
        ['adminconsole.developer.error.invalidKey', 'The developer key is invalid or has expired.'],
        ['adminconsole.developer.error.rateLimited', 'Too many failed activation attempts. Please wait a few minutes and try again.'],
        ['adminconsole.developer.error.serverUnreachable', 'The license server is not reachable. Check the network connection and try again.'],
        ['adminconsole.developer.error.serverError', 'The license server reported an error. Please try again later.']
    ])('shows the translated error for %s', async (backendKey, expectedText) => {
        const mock = createMockFetch({
            'POST /api/adminconsole/developer/activate': { status: 400, body: backendKey }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const developer = new DeveloperService(api, makeLogger());
        developer.state.statusLoaded = true;
        const ctx = makeLicenseContext(developer);
        const wrapper = mountLicensePage(ctx);
        await settle();

        await wrapper.get('input[name="developerKey"]').setValue('abcd2345');
        await wrapper.get('form.settings-developer-form').trigger('submit');
        await settle();

        const alert = wrapper.get('.settings-license-developer-card [role="alert"]');
        expect(alert.text()).toBe(expectedText);
        expect(wrapper.find('.settings-license-developer-card input[name="developerKey"]').exists()).toBe(true);
        expect(mock.find('POST', '/api/adminconsole/developer/activate')[0].body).toEqual({ key: 'ABCD2345' });
        wrapper.unmount();
    });

    it('shows the German error message for an invalid key', async () => {
        const mock = createMockFetch({
            'POST /api/adminconsole/developer/activate': {
                status: 400,
                body: 'adminconsole.developer.error.invalidKey'
            }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const developer = new DeveloperService(api, makeLogger());
        developer.state.statusLoaded = true;
        const ctx = makeLicenseContext(developer, 'de');
        const wrapper = mountLicensePage(ctx);
        await settle();

        await wrapper.get('input[name="developerKey"]').setValue('abcd2345');
        await wrapper.get('form.settings-developer-form').trigger('submit');
        await settle();

        expect(wrapper.get('.settings-license-developer-card [role="alert"]').text())
            .toBe('Der Entwicklerschlüssel ist ungültig oder abgelaufen.');
        wrapper.unmount();
    });

    it('shows the active status with localized date and opens the Developer page', async () => {
        const developer = makeDeveloperStub({ active: true, activatedAt: ACTIVATED_AT });
        const ctx = makeLicenseContext(developer);
        const wrapper = mountLicensePage(ctx);
        await settle();

        const card = wrapper.get('.settings-license-developer-card');
        expect(card.text()).toContain('Developer Mode active since');
        expect(card.text()).toContain('Dec 30th, 2026');
        expect(card.find('input[name="developerKey"]').exists()).toBe(false);

        await findButtonExact(wrapper, 'Open Developer Mode').trigger('click');
        expect(ctx.router.goToState).toHaveBeenCalledWith('developer');
        wrapper.unmount();
    });

    it('localizes the active status date in German', async () => {
        const developer = makeDeveloperStub({ active: true, activatedAt: ACTIVATED_AT });
        const ctx = makeLicenseContext(developer, 'de');
        const wrapper = mountLicensePage(ctx);
        await settle();

        const card = wrapper.get('.settings-license-developer-card');
        expect(card.text()).toContain('Entwicklermodus aktiv seit');
        expect(card.text()).toContain('30. Dez. 2026');
        expect(card.text()).toContain('Entwicklermodus öffnen');
        expect(card.text()).toContain('Deaktivieren');
        wrapper.unmount();
    });

    it('deactivates only after confirming the dialog', async () => {
        const developer = makeDeveloperStub({ active: true, activatedAt: ACTIVATED_AT });
        const ctx = makeLicenseContext(developer);
        let resolveConfirm!: (value: true) => void;
        ctx.dialogService.confirm = vi.fn(() => new Promise<true>((resolve) => {
            resolveConfirm = resolve;
        }));
        const wrapper = mountLicensePage(ctx);
        await settle();

        await findButtonExact(wrapper, 'Deactivate').trigger('click');
        expect(ctx.dialogService.confirm).toHaveBeenCalledTimes(1);
        expect(ctx.dialogService.confirm).toHaveBeenCalledWith(expect.objectContaining({
            titleKey: 'ADMINCONSOLE.DEVELOPER.CARD.DEACTIVATE_CONFIRM.TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.CARD.DEACTIVATE_CONFIRM.TEXT',
            okKey: 'ADMINCONSOLE.DEVELOPER.CARD.DEACTIVATE_CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVELOPER.CARD.DEACTIVATE_CONFIRM.CANCEL',
            danger: true
        }));
        expect(developer.deactivate).not.toHaveBeenCalled();

        resolveConfirm(true);
        await settle();
        expect(developer.deactivate).toHaveBeenCalledTimes(1);
        expect(ctx.notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.CARD.DEACTIVATED');
        expect(wrapper.get('.settings-license-developer-card').text()).toContain('rotating developer key');
        expect(wrapper.find('.settings-license-developer-card input[name="developerKey"]').exists()).toBe(true);
        wrapper.unmount();
    });

    it('keeps Developer Mode active when the deactivation confirmation is cancelled', async () => {
        const developer = makeDeveloperStub({ active: true, activatedAt: ACTIVATED_AT });
        const ctx = makeLicenseContext(developer);
        ctx.dialogService.confirm = vi.fn(async () => {
            throw 'cancel';
        });
        const wrapper = mountLicensePage(ctx);
        await settle();

        await findButtonExact(wrapper, 'Deactivate').trigger('click');
        await settle();

        expect(developer.deactivate).not.toHaveBeenCalled();
        expect(wrapper.get('.settings-license-developer-card').text()).toContain('Developer Mode active since');
        wrapper.unmount();
    });

    it('shows a translated error when deactivation fails', async () => {
        const developer = makeDeveloperStub({
            active: true,
            activatedAt: ACTIVATED_AT,
            deactivateImpl: async () => {
                throw 'ADMINCONSOLE.DEVELOPER.ERROR.SERVER_UNREACHABLE';
            }
        });
        const ctx = makeLicenseContext(developer);
        const wrapper = mountLicensePage(ctx);
        await settle();

        await findButtonExact(wrapper, 'Deactivate').trigger('click');
        await settle();

        expect(wrapper.get('.settings-license-developer-card [role="alert"]').text())
            .toBe('The license server is not reachable. Check the network connection and try again.');
        expect(developer.state.active).toBe(true);
        wrapper.unmount();
    });
});

function createNavigationRouter(): NavigationController {
    const features = ['BAS', 'PRO', 'FAM', 'WOL'];
    const deps: NavigationDeps = {
        security: { isAuthenticated: () => true },
        registration: {
            getProductInfo: () => ({ productFeatures: features }),
            getRegistrationInfo: () => undefined,
            hasProductKey: (key: string) => features.indexOf(key) !== -1
        },
        console: {
            isPageSpinner: () => false,
            isGlobalSpinner: () => false,
            initiallyShowNavBar: () => false
        }
    };
    return new NavigationController(deps);
}

describe('Developer Mode state and navigation', () => {
    it('defines the developer state with conditional navbar visibility', () => {
        expect(STATES.DEVELOPER).toBe('developer');
        const state = getStateByName(STATES.DEVELOPER);
        expect(state).toBeDefined();
        expect(state!.parent).toBe(STATES.MAIN);
        expect(state!.url).toBe('developer');
        expect(state!.component).toBe('developer');
        expect(state!.translationKey).toBe('ADMINCONSOLE.DEVELOPER.LABEL');
        expect(state!.showInNavbar).toBe(false);
        expect(state!.navbarOrder).toBeGreaterThan(11);

        const defaultNav = getNavbarStates().map((candidate) => candidate.name);
        expect(defaultNav).toEqual([
            'home', 'devices', 'parentalcontrol', 'anonymization', 'mobile', 'filter', 'dns', 'https',
            'system', 'network', 'doctor'
        ]);
        expect(defaultNav).not.toContain('developer');

        const activeNav = getNavbarStates(true).map((candidate) => candidate.name);
        expect(activeNav).toContain('developer');
        expect(activeNav[activeNav.length - 1]).toBe('developer');
    });

    it('hides the developer state unless developerModeActive is set', () => {
        const router = createNavigationRouter();
        router.bootToShell();

        expect(router.isStateHidden('developer')).toBe(true);
        const blocked = router.goToState('developer');
        expect(blocked.entered).toBe(false);
        expect(blocked.cancelled).toBe(true);
        expect(router.current.value.name).not.toBe('developer');

        router.setDynamicFlags({ developerModeActive: true });
        expect(router.isStateHidden('developer')).toBe(false);
        const entered = router.goToState('developer');
        expect(entered.entered).toBe(true);
        expect(router.current.value.name).toBe('developer');
        expect(router.current.value.path).toBe('#!/developer');
        expect(router.activeStateName.value).toBe('developer');

        router.setDynamicFlags({ developerModeActive: false });
        expect(router.isStateHidden('developer')).toBe(true);
    });
});

describe('Settings app Developer Mode integration', () => {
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

    async function startApp(hash: string, options: SettingsRouteOptions = {}) {
        setLocation('/settings/' + hash);
        const mock = makeSettingsMock(options);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();
        return mock;
    }

    it('hides the Developer Mode navigation entry when inactive and does not break boot', async () => {
        const mock = await startApp('#!/devices/list');
        expect(wrapper!.find('.settings-devices-view').exists()).toBe(true);
        expect(mock.count('GET', '/api/adminconsole/developer/status')).toBe(1);
        const labels = wrapper!.findAll('.settings-nav-entry').map((entry) => entry.text().trim());
        expect(labels).not.toContain('Developer Mode');
    });

    it('shows the Developer Mode navigation entry when active and renders the Developer page', async () => {
        await startApp('#!/devices/list', { developerActive: true, developerActivatedAt: ACTIVATED_AT });
        const navEntry = wrapper!.findAll('.settings-nav-entry')
            .find((entry) => entry.text().trim() === 'Developer Mode');
        expect(navEntry).toBeDefined();

        await navEntry!.trigger('click');
        await settleSettings();

        expect(window.location.hash).toBe('#!/developer');
        expect(wrapper!.find('.settings-developer-view').exists()).toBe(true);
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('Developer Mode');
        const activeEntry = wrapper!.findAll('.settings-nav-entry')
            .find((entry) => entry.text().trim() === 'Developer Mode');
        expect(activeEntry!.classes()).toContain('state-is-active');
    });

    it('keeps booting normally when the developer status request fails', async () => {
        const base = makeSettingsRoutes();
        const mock = makeSettingsMock({
            extraRoutes: {
                ...base,
                'GET /api/adminconsole/developer/status': { status: 500, body: {} }
            }
        });
        setLocation('/settings/#!/devices/list');
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();

        expect(wrapper!.find('.settings-devices-view').exists()).toBe(true);
        expect(mock.count('GET', '/api/adminconsole/developer/status')).toBe(1);
        const labels = wrapper!.findAll('.settings-nav-entry').map((entry) => entry.text().trim());
        expect(labels).not.toContain('Developer Mode');
    });

    it('shows the Developer Mode navigation entry after activating on the License page', async () => {
        let active = false;
        const base = makeSettingsRoutes();
        const mock = makeSettingsMock({
            extraRoutes: {
                ...base,
                'GET /api/adminconsole/developer/status': () => ({
                    body: active ? { active: true, activatedAt: ACTIVATED_AT } : { active: false }
                }),
                'POST /api/adminconsole/developer/activate': (request) => {
                    const body = request.body as { key?: string };
                    if (body.key === 'ABCD2345') {
                        active = true;
                        return { body: { active: true, activatedAt: ACTIVATED_AT } };
                    }
                    return { status: 400, body: 'adminconsole.developer.error.invalidKey' };
                }
            }
        });
        setLocation('/settings/#!/home/license');
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();

        let labels = wrapper!.findAll('.settings-nav-entry').map((entry) => entry.text().trim());
        expect(labels).not.toContain('Developer Mode');

        await wrapper!.get('.settings-license-developer-card input[name="developerKey"]').setValue(' abcd2345 ');
        await wrapper!.get('.settings-license-developer-card form.settings-developer-form').trigger('submit');
        await settleSettings();

        expect(wrapper!.get('.settings-license-developer-card').text()).toContain('Developer Mode active since');
        labels = wrapper!.findAll('.settings-nav-entry').map((entry) => entry.text().trim());
        expect(labels).toContain('Developer Mode');
    });
});
