import { afterEach, describe, expect, it, vi } from 'vitest';
import { mount } from '@vue/test-utils';
import { ref } from 'vue';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import {
    QUIET_UPDATE_DEFAULTS,
    UpdateService,
    getQuietUpdateSettings,
    isValidQuietUpdateValue,
    validateQuietUpdateValues
} from '../settings/services/update';
import { AdminApiClient } from '../settings/services/AdminApi';
import UpdatePage from '../settings/components/pages/UpdatePage.vue';
import UpdatingView from '../settings/components/pages/UpdatingView.vue';
import { createMockFetch, settle } from './helpers';

const STATUS = {
    beginHour: 1,
    beginMin: 15,
    endHour: 3,
    endMin: 15,
    automaticUpdatesActivated: true,
    automaticUpdatesAllowed: true,
    quietUpdateEnabled: false,
    quietUpdateMaxWait: 600,
    quietUpdateWindow: 45,
    quietUpdateInterval: 10,
    quietUpdateThresholdKib: 12,
    updateablePackages: [],
    updateProgress: []
};

function makeLogger() {
    return { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
}

function mountUpdatePage(overrides: {
    status?: Record<string, unknown>;
    setAutoUpdateConfig?: ReturnType<typeof vi.fn>;
    getStatus?: ReturnType<typeof vi.fn>;
    lang?: 'en' | 'de';
} = {}) {
    const status = overrides.status || STATUS;
    const setAutoUpdateConfig = overrides.setAutoUpdateConfig
        || vi.fn(async (config: Record<string, unknown>) => ({ data: { ...status, ...config } }));
    const getStatus = overrides.getStatus || vi.fn(async () => ({ data: { ...status } }));
    const i18n = createI18n(settingsMessages, overrides.lang || 'en');
    const ctx = {
        i18n,
        logger: makeLogger(),
        notifications: new NotificationStore(),
        router: { goToState: vi.fn() },
        dialogService: { openSetUpdateTime: vi.fn(async () => undefined) },
        registration: {
            isRegistered: () => false,
            isLocalMode: () => true,
            getRegistrationInfo: () => ({})
        },
        update: {
            getStatus,
            setAutoUpdateConfig,
            setAutoUpdateStatus: vi.fn(async () => ({ data: { ...status } })),
            setStatus: vi.fn(async () => ({ data: { updating: true } })),
            getUpdatingStatus: vi.fn(() => undefined)
        }
    } as unknown as SettingsContext & Record<string, any>;
    const wrapper = mount(UpdatePage, {
        attachTo: document.body,
        global: { provide: { [settingsContextKey]: ctx } }
    });
    return { ctx, wrapper, setAutoUpdateConfig };
}

function mountUpdatingView(options: {
    lang?: 'en' | 'de';
    updatingStatus?: Record<string, unknown> | undefined;
    setStatus?: ReturnType<typeof vi.fn>;
    getStatusPromise?: ReturnType<typeof vi.fn>;
    getUpdatingStatus?: ReturnType<typeof vi.fn>;
} = {}) {
    const i18n = createI18n(settingsMessages, options.lang || 'en');
    const getStatusPromise = options.getStatusPromise || vi.fn(async () => ({ executionState: 'UPDATING' }));
    const setStatus = options.setStatus || vi.fn(async () => ({ data: { updating: true } }));
    const getUpdatingStatus = options.getUpdatingStatus || vi.fn(() => options.updatingStatus === undefined
        ? { progress: 0, waitingForQuietNetwork: false, updateablePackages: [], updateProgress: [] }
        : options.updatingStatus);
    const ctx = {
        i18n,
        logger: makeLogger(),
        router: { current: ref({ params: {} }), goToState: vi.fn() },
        system: {
            isScanningForStatus: () => false,
            getStatusPromise,
            setCurrentProcess: vi.fn(),
            reloadAfterBoot: vi.fn()
        },
        update: {
            getUpdatingStatus,
            setStatus
        }
    } as unknown as SettingsContext & Record<string, any>;
    const wrapper = mount(UpdatingView, {
        attachTo: document.body,
        global: { provide: { [settingsContextKey]: ctx } }
    });
    return { ctx, wrapper, setStatus, getStatusPromise, getUpdatingStatus };
}

describe('UpdateService quiet-update settings', () => {
    it('posts time window together with all quiet fields', async () => {
        const mock = createMockFetch({
            'POST /api/adminconsole/updates/automaticUpdatesConfig': (request) => ({ body: request.body })
        });
        const i18n = createI18n(settingsMessages, 'en');
        const service = new UpdateService(new AdminApiClient(() => 'jwt', mock.fetchFn), i18n);
        await service.setAutoUpdateConfig({
            beginHour: 1,
            beginMin: 15,
            endHour: 3,
            endMin: 15,
            quietUpdateEnabled: false,
            quietUpdateMaxWait: 600,
            quietUpdateWindow: 45,
            quietUpdateInterval: 10,
            quietUpdateThresholdKib: 12
        });
        expect(mock.requests).toHaveLength(1);
        expect(mock.requests[0].body).toEqual({
            beginHour: 1,
            beginMin: 15,
            endHour: 3,
            endMin: 15,
            quietUpdateEnabled: false,
            quietUpdateMaxWait: 600,
            quietUpdateWindow: 45,
            quietUpdateInterval: 10,
            quietUpdateThresholdKib: 12
        });
    });

    it('reads effective quiet values with defaults and rejects invalid persisted values', () => {
        expect(getQuietUpdateSettings(undefined)).toEqual(QUIET_UPDATE_DEFAULTS);
        expect(getQuietUpdateSettings({})).toEqual(QUIET_UPDATE_DEFAULTS);
        expect(getQuietUpdateSettings({
            quietUpdateEnabled: false,
            quietUpdateMaxWait: 600,
            quietUpdateWindow: 45,
            quietUpdateInterval: 10,
            quietUpdateThresholdKib: 12
        })).toEqual({
            enabled: false,
            maxWait: 600,
            quietWindow: 45,
            interval: 10,
            thresholdKib: 12
        });
        expect(getQuietUpdateSettings({
            quietUpdateEnabled: 'yes',
            quietUpdateMaxWait: 0,
            quietUpdateWindow: 86401,
            quietUpdateInterval: 1.5,
            quietUpdateThresholdKib: '8'
        })).toEqual(QUIET_UPDATE_DEFAULTS);
        expect(getQuietUpdateSettings({ quietUpdateMaxWait: 1, quietUpdateWindow: 86400 })).toMatchObject({
            maxWait: 1,
            quietWindow: 86400
        });
    });

    it('validates integer bounds 1..86400', () => {
        expect(isValidQuietUpdateValue(1)).toBe(true);
        expect(isValidQuietUpdateValue(86400)).toBe(true);
        expect(isValidQuietUpdateValue(0)).toBe(false);
        expect(isValidQuietUpdateValue(86401)).toBe(false);
        expect(isValidQuietUpdateValue(-5)).toBe(false);
        expect(isValidQuietUpdateValue(5.5)).toBe(false);
        expect(isValidQuietUpdateValue('5')).toBe(false);
        expect(isValidQuietUpdateValue('')).toBe(false);
        expect(isValidQuietUpdateValue(Number.NaN)).toBe(false);
        expect(validateQuietUpdateValues({ maxWait: 1, quietWindow: 0, interval: '5', thresholdKib: 86401 }))
            .toEqual({ maxWait: true, quietWindow: false, interval: false, thresholdKib: false });
    });
});

describe('UpdatePage quiet-network configuration', () => {
    afterEach(() => {
        document.body.innerHTML = '';
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('loads effective quiet settings from status and saves them preserving the time window', async () => {
        const { wrapper, setAutoUpdateConfig } = mountUpdatePage();
        await settle();
        const enabled = wrapper.get('#update-quiet-enabled').element as HTMLInputElement;
        expect(enabled.checked).toBe(false);
        expect((wrapper.get('#update-quiet-max-wait').element as HTMLInputElement).value).toBe('600');
        expect((wrapper.get('#update-quiet-window').element as HTMLInputElement).value).toBe('45');
        expect((wrapper.get('#update-quiet-interval').element as HTMLInputElement).value).toBe('10');
        expect((wrapper.get('#update-quiet-threshold').element as HTMLInputElement).value).toBe('12');
        expect(wrapper.get('#update-quiet-max-wait').attributes('min')).toBe('1');
        expect(wrapper.get('#update-quiet-max-wait').attributes('max')).toBe('86400');

        await wrapper.get('#update-quiet-enabled').setValue(true);
        await wrapper.get('#update-quiet-max-wait').setValue('900');
        await wrapper.get('#update-quiet-window').setValue('30');
        await wrapper.get('#update-quiet-interval').setValue('5');
        await wrapper.get('#update-quiet-threshold').setValue('8');
        await wrapper.get('.settings-quiet-update').trigger('submit');
        await settle();

        expect(setAutoUpdateConfig).toHaveBeenCalledTimes(1);
        expect(setAutoUpdateConfig).toHaveBeenCalledWith({
            beginHour: 1,
            beginMin: 15,
            endHour: 3,
            endMin: 15,
            quietUpdateEnabled: true,
            quietUpdateMaxWait: 900,
            quietUpdateWindow: 30,
            quietUpdateInterval: 5,
            quietUpdateThresholdKib: 8
        });
        const status = wrapper.get('[role="status"]');
        expect(status.text()).toContain('Quiet-network settings saved.');
        expect((wrapper.get('#update-quiet-enabled').element as HTMLInputElement).checked).toBe(true);
        expect((wrapper.get('#update-quiet-max-wait').element as HTMLInputElement).value).toBe('900');
        wrapper.unmount();
    });

    it('blocks out-of-range values with accessible errors and does not call the API', async () => {
        const { wrapper, setAutoUpdateConfig } = mountUpdatePage();
        await settle();
        await wrapper.get('#update-quiet-max-wait').setValue('0');
        await wrapper.get('#update-quiet-window').setValue('86401');
        await wrapper.get('#update-quiet-interval').setValue('');
        await wrapper.get('#update-quiet-threshold').setValue('5.5');
        await wrapper.get('.settings-quiet-update').trigger('submit');
        await settle();

        expect(setAutoUpdateConfig).not.toHaveBeenCalled();
        expect(wrapper.findAll('.settings-quiet-update .settings-field-error')).toHaveLength(4);
        for (const id of ['update-quiet-max-wait', 'update-quiet-window', 'update-quiet-interval', 'update-quiet-threshold']) {
            const input = wrapper.get('#' + id);
            expect(input.attributes('aria-invalid')).toBe('true');
            expect(input.attributes('aria-describedby')).toContain(id + '-error');
        }
        expect(wrapper.get('#update-quiet-max-wait').attributes('aria-describedby')).toContain('update-quiet-max-wait-help');
        expect(wrapper.text()).toContain('Enter a whole number between 1 and 86400.');
        await wrapper.unmount();
    });

    it('accepts boundary values 1 and 86400', async () => {
        const { wrapper, setAutoUpdateConfig } = mountUpdatePage();
        await settle();
        await wrapper.get('#update-quiet-max-wait').setValue('1');
        await wrapper.get('#update-quiet-window').setValue('86400');
        await wrapper.get('#update-quiet-interval').setValue('1');
        await wrapper.get('#update-quiet-threshold').setValue('86400');
        await wrapper.get('.settings-quiet-update').trigger('submit');
        await settle();
        expect(setAutoUpdateConfig).toHaveBeenCalledTimes(1);
        expect(setAutoUpdateConfig.mock.calls[0][0]).toMatchObject({
            quietUpdateMaxWait: 1,
            quietUpdateWindow: 86400,
            quietUpdateInterval: 1,
            quietUpdateThresholdKib: 86400
        });
        wrapper.unmount();
    });

    it('rolls back the draft and shows an alert when saving fails', async () => {
        const setAutoUpdateConfig = vi.fn(async () => { throw new Error('offline'); });
        const { wrapper } = mountUpdatePage({ setAutoUpdateConfig });
        await settle();
        await wrapper.get('#update-quiet-enabled').setValue(true);
        await wrapper.get('#update-quiet-max-wait').setValue('120');
        await wrapper.get('.settings-quiet-update').trigger('submit');
        await settle();

        expect(setAutoUpdateConfig).toHaveBeenCalledTimes(1);
        expect(setAutoUpdateConfig).toHaveBeenCalledWith(expect.objectContaining({
            beginHour: 1,
            beginMin: 15,
            endHour: 3,
            endMin: 15,
            quietUpdateEnabled: true,
            quietUpdateMaxWait: 120
        }));
        expect(wrapper.get('.settings-quiet-update [role="alert"]').text())
            .toContain('Saving failed. The previous settings were restored.');
        expect((wrapper.get('#update-quiet-enabled').element as HTMLInputElement).checked).toBe(false);
        expect((wrapper.get('#update-quiet-max-wait').element as HTMLInputElement).value).toBe('600');
        expect(wrapper.find('[role="status"]').exists()).toBe(false);
        wrapper.unmount();
    });

    it('disables config and save on failed initial status load and never posts defaults', async () => {
        const getStatus = vi.fn(async (): Promise<{ data: Record<string, unknown> }> => { throw new Error('offline'); });
        const { wrapper, ctx, setAutoUpdateConfig } = mountUpdatePage({ getStatus });
        await settle();
        expect(wrapper.get('.settings-update-load-error [role="alert"]').text())
            .toContain('The update status could not be loaded. Update settings are disabled until the status is available.');
        expect(wrapper.get('.config-frame input[type="checkbox"]').attributes('disabled')).toBeDefined();
        expect(wrapper.get('#update-quiet-enabled').attributes('disabled')).toBeDefined();
        for (const id of ['update-quiet-max-wait', 'update-quiet-window', 'update-quiet-interval', 'update-quiet-threshold']) {
            expect(wrapper.get('#' + id).attributes('disabled'), id).toBeDefined();
        }
        expect(wrapper.get('.settings-quiet-update button[type="submit"]').attributes('disabled')).toBeDefined();
        expect(wrapper.find('.settings-auto-update-edit').exists()).toBe(false);
        // Programmatic submit/toggle mutations must not post defaults either.
        await wrapper.get('.settings-quiet-update').trigger('submit');
        await settle();
        expect(setAutoUpdateConfig).not.toHaveBeenCalled();
        expect(ctx.update.setAutoUpdateStatus).not.toHaveBeenCalled();
        expect(wrapper.find('[role="status"]').exists()).toBe(false);

        // Retry loads the server values and re-enables editing/saving with those values.
        getStatus.mockImplementation(async () => ({ data: { ...STATUS } }));
        await wrapper.get('.settings-update-load-error button').trigger('click');
        await settle();
        expect(wrapper.find('.settings-update-load-error').exists()).toBe(false);
        expect(wrapper.get('#update-quiet-enabled').attributes('disabled')).toBeUndefined();
        expect((wrapper.get('#update-quiet-max-wait').element as HTMLInputElement).value).toBe('600');
        await wrapper.get('#update-quiet-max-wait').setValue('700');
        await wrapper.get('.settings-quiet-update').trigger('submit');
        await settle();
        expect(setAutoUpdateConfig).toHaveBeenCalledTimes(1);
        expect(setAutoUpdateConfig.mock.calls[0][0]).toEqual({
            beginHour: 1,
            beginMin: 15,
            endHour: 3,
            endMin: 15,
            quietUpdateEnabled: false,
            quietUpdateMaxWait: 700,
            quietUpdateWindow: 45,
            quietUpdateInterval: 10,
            quietUpdateThresholdKib: 12
        });
        wrapper.unmount();
    });

    it('blocks saving while the initial status request is still pending', async () => {
        let resolveStatus: ((value: unknown) => void) | undefined;
        const getStatus = vi.fn(() => new Promise((resolve) => { resolveStatus = resolve; }));
        const { wrapper, setAutoUpdateConfig } = mountUpdatePage({ getStatus });
        await settle(5);
        expect(wrapper.get('#update-quiet-max-wait').attributes('disabled')).toBeDefined();
        expect(wrapper.get('.settings-quiet-update button[type="submit"]').attributes('disabled')).toBeDefined();
        expect(wrapper.get('.config-frame input[type="checkbox"]').attributes('disabled')).toBeDefined();
        await wrapper.get('.settings-quiet-update').trigger('submit');
        await settle(5);
        expect(setAutoUpdateConfig).not.toHaveBeenCalled();

        resolveStatus?.({ data: { ...STATUS } });
        await settle();
        expect(wrapper.get('#update-quiet-max-wait').attributes('disabled')).toBeUndefined();
        expect(wrapper.get('.settings-quiet-update button[type="submit"]').attributes('disabled')).toBeUndefined();
        await wrapper.get('.settings-quiet-update').trigger('submit');
        await settle();
        expect(setAutoUpdateConfig).toHaveBeenCalledTimes(1);
        expect(setAutoUpdateConfig.mock.calls[0][0]).toMatchObject({
            beginHour: 1,
            beginMin: 15,
            endHour: 3,
            endMin: 15,
            quietUpdateMaxWait: 600
        });
        wrapper.unmount();
    });

    it('treats a null save response as failure and restores the previous values', async () => {
        const setAutoUpdateConfig = vi.fn(async () => ({ data: null }));
        const { wrapper } = mountUpdatePage({ setAutoUpdateConfig });
        await settle();
        await wrapper.get('#update-quiet-max-wait').setValue('150');
        await wrapper.get('.settings-quiet-update').trigger('submit');
        await settle();
        expect(setAutoUpdateConfig).toHaveBeenCalledTimes(1);
        expect((wrapper.get('#update-quiet-max-wait').element as HTMLInputElement).value).toBe('600');
        expect(wrapper.get('.settings-quiet-update [role="alert"]').text())
            .toContain('Saving failed. The previous settings were restored.');
        wrapper.unmount();
    });

    it('renders German labels and keeps help text associated with inputs', async () => {
        const { wrapper } = mountUpdatePage({ lang: 'de' });
        await settle();
        expect(wrapper.text()).toContain('Installation bei ruhigem Netzwerk');
        const label = wrapper.get('label[for="update-quiet-threshold"]');
        expect(label.text()).toBe('Verkehrsschwellwert (KiB/s)');
        expect(wrapper.get('#update-quiet-threshold-help').text()).toContain('Empfangsrate');
        expect(wrapper.get('#update-quiet-max-wait-help').text()).toContain('Maximale Zeit');
        wrapper.unmount();
    });
});

describe('UpdatingView immediate installation', () => {
    afterEach(() => {
        document.body.innerHTML = '';
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('shows Install now while waiting and preempts with a disabled pending state', async () => {
        vi.useFakeTimers();
        let resolveStatus: ((value: unknown) => void) | undefined;
        const setStatus = vi.fn(() => new Promise((resolve) => { resolveStatus = resolve; }));
        const waiting = {
            progress: 0,
            waitingForQuietNetwork: true,
            updateablePackages: ['a'],
            updateProgress: ['Update: waiting for quiet network: active traffic']
        };
        const { wrapper, getStatusPromise } = mountUpdatingView({
            updatingStatus: waiting,
            setStatus
        });
        await settle();
        const button = wrapper.get('.settings-update-immediate button');
        expect(button.text()).toContain('Install now');
        expect(button.attributes('disabled')).toBeUndefined();
        expect(wrapper.text()).toContain('Start the installation immediately');

        await button.trigger('click');
        await settle();
        expect(setStatus).toHaveBeenCalledTimes(1);
        expect(setStatus).toHaveBeenCalledWith({ updating: true });
        expect(wrapper.get('.settings-update-immediate button').attributes('disabled')).toBeDefined();
        expect(wrapper.get('.settings-update-immediate button').text()).toContain('Starting installation…');
        expect(wrapper.get('.settings-update-immediate button').text()).not.toContain('Install now');

        await wrapper.get('.settings-update-immediate button').trigger('click');
        await settle();
        expect(setStatus).toHaveBeenCalledTimes(1);

        // Polling keeps running while the immediate preemption is pending.
        const callsBefore = getStatusPromise.mock.calls.length;
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(getStatusPromise.mock.calls.length).toBeGreaterThan(callsBefore);

        resolveStatus?.({ data: { updating: true } });
        await settle();
        expect(wrapper.find('.settings-update-immediate [role="alert"]').exists()).toBe(false);
        wrapper.unmount();
    });

    it('shows an error, re-enables the button and allows retrying after a failed preemption', async () => {
        const setStatus = vi.fn()
            .mockRejectedValueOnce(new Error('offline'))
            .mockResolvedValueOnce({ data: { updating: true } });
        const { wrapper } = mountUpdatingView({
            updatingStatus: {
                progress: 0,
                waitingForQuietNetwork: true,
                updateablePackages: ['a'],
                updateProgress: []
            },
            setStatus
        });
        await settle();
        await wrapper.get('.settings-update-immediate button').trigger('click');
        await settle();
        expect(wrapper.get('.settings-update-immediate [role="alert"]').text())
            .toContain('The immediate installation could not be started. Please try again.');
        const button = wrapper.get('.settings-update-immediate button');
        expect(button.attributes('disabled')).toBeUndefined();
        expect(button.text()).toContain('Install now');
        await button.trigger('click');
        await settle();
        expect(setStatus).toHaveBeenCalledTimes(2);
        expect(wrapper.find('.settings-update-immediate [role="alert"]').exists()).toBe(false);
        expect(wrapper.get('.settings-update-immediate button').attributes('disabled')).toBeDefined();
        wrapper.unmount();
    });

    it('does not offer immediate installation outside the quiet-network wait state', async () => {
        for (const state of ['DOWNLOADING', 'CHECKING', 'RECOVERING', 'IDLING']) {
            const { wrapper, setStatus } = mountUpdatingView({
                updatingStatus: {
                    progress: 40,
                    waitingForQuietNetwork: false,
                    updateablePackages: ['a'],
                    updateProgress: []
                },
                getStatusPromise: vi.fn(async () => ({ executionState: state }))
            });
            await settle(5);
            expect(wrapper.find('.settings-update-immediate').exists(), state).toBe(false);
            expect(wrapper.find('button').exists(), state).toBe(false);
            expect(setStatus).not.toHaveBeenCalled();
            wrapper.unmount();
        }
    });

    it('clears a stale error when the wait state changes and on a later wait', async () => {
        vi.useFakeTimers();
        let waiting = true;
        const getUpdatingStatus = vi.fn(() => ({
            progress: 0,
            waitingForQuietNetwork: waiting,
            updateablePackages: ['a'],
            updateProgress: []
        }));
        const setStatus = vi.fn().mockRejectedValueOnce(new Error('offline'))
            .mockResolvedValue({ data: { updating: true } });
        const { wrapper } = mountUpdatingView({ getUpdatingStatus, setStatus });
        await settle();
        await wrapper.get('.settings-update-immediate button').trigger('click');
        await settle();
        expect(wrapper.find('.settings-update-immediate [role="alert"]').exists()).toBe(true);

        // Wait ends: error (and action) disappear.
        waiting = false;
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.find('.settings-update-immediate').exists()).toBe(false);
        expect(wrapper.find('[role="alert"]').exists()).toBe(false);

        // A later quiet-network wait starts clean without the stale error.
        waiting = true;
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.find('.settings-update-immediate button').exists()).toBe(true);
        expect(wrapper.find('.settings-update-immediate [role="alert"]').exists()).toBe(false);
        expect(wrapper.get('.settings-update-immediate button').attributes('disabled')).toBeUndefined();
        await wrapper.get('.settings-update-immediate button').trigger('click');
        await settle();
        expect(setStatus).toHaveBeenCalledTimes(2);
        wrapper.unmount();
    });

    it('renders the German immediate-install action', async () => {
        const { wrapper } = mountUpdatingView({
            lang: 'de',
            updatingStatus: {
                progress: 0,
                waitingForQuietNetwork: true,
                updateablePackages: ['a'],
                updateProgress: []
            }
        });
        await settle();
        const button = wrapper.get('.settings-update-immediate button');
        expect(button.text()).toContain('Jetzt installieren');
        expect(wrapper.text()).toContain('Starte die Installation sofort');
        wrapper.unmount();
    });
});
