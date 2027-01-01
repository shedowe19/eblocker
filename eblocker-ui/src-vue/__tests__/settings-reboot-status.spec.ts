import { afterEach, describe, expect, it, vi } from 'vitest';
import { mount } from '@vue/test-utils';
import { nextTick, ref } from 'vue';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import {
    UpdateService,
    drainStateI18nKey,
    formatRebootCountdown,
    getDrainState,
    getRebootCountdown,
    getRebootReasonEntries,
    getRebootStatus,
    parseRebootReasons,
    parseRebootScheduledAt,
    rebootReasonKey,
    type DrainState
} from '../settings/services/update';
import { AdminApiClient } from '../settings/services/AdminApi';
import { DialogController, DialogService } from '../settings/dialog';
import { formatLocaleDate } from '../settings/services/utils';
import UpdatePage from '../settings/components/pages/UpdatePage.vue';
import UpdatingView from '../settings/components/pages/UpdatingView.vue';
import DialogHost from '../settings/components/DialogHost.vue';
import { createMockFetch, settle } from './helpers';

const FIXED_NOW = Date.parse('2027-01-01T12:00:00Z');
const SCHEDULED_ISO = new Date(FIXED_NOW + 10 * 60 * 1000).toISOString();

function makeLogger() {
    return { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
}

function baseStatus(overrides: Record<string, unknown> = {}): Record<string, unknown> {
    return {
        beginHour: 1,
        beginMin: 15,
        endHour: 3,
        endMin: 15,
        automaticUpdatesActivated: true,
        automaticUpdatesAllowed: true,
        quietUpdateEnabled: true,
        quietUpdateMaxWait: 900,
        quietUpdateWindow: 30,
        quietUpdateInterval: 5,
        quietUpdateThresholdKib: 8,
        updatesAvailable: true,
        updateablePackages: ['eblocker-icapserver'],
        updateProgress: [],
        ...overrides
    };
}

function mountUpdatePage(options: {
    status?: Record<string, unknown>;
    getStatus?: ReturnType<typeof vi.fn>;
    setStatus?: ReturnType<typeof vi.fn>;
    openRebootNowConfirm?: ReturnType<typeof vi.fn>;
    openUpdateStartConfirm?: ReturnType<typeof vi.fn>;
    lang?: 'en' | 'de';
} = {}) {
    const status = options.status || baseStatus();
    const getStatus = options.getStatus || vi.fn(async () => ({ data: { ...status } }));
    const setStatus = options.setStatus || vi.fn(async () => ({ data: { updating: true } }));
    const openRebootNowConfirm = options.openRebootNowConfirm || vi.fn(async () => true);
    const openUpdateStartConfirm = options.openUpdateStartConfirm || vi.fn(async () => true);
    const setAutoUpdateStatus = vi.fn(async () => ({ data: { ...status } }));
    const setAutoUpdateConfig = vi.fn(async (config: Record<string, unknown>) => ({ data: { ...status, ...config } }));
    const i18n = createI18n(settingsMessages, options.lang || 'en');
    const ctx = {
        i18n,
        logger: makeLogger(),
        notifications: new NotificationStore(),
        router: { goToState: vi.fn() },
        dialogService: {
            openSetUpdateTime: vi.fn(async () => undefined),
            openUpdateStartConfirm,
            openRebootNowConfirm
        },
        registration: {
            isRegistered: () => false,
            isLocalMode: () => true,
            getRegistrationInfo: () => ({})
        },
        update: {
            getStatus,
            setAutoUpdateConfig,
            setAutoUpdateStatus,
            setStatus,
            getUpdatingStatus: vi.fn(() => undefined)
        }
    } as unknown as SettingsContext & Record<string, any>;
    const wrapper = mount(UpdatePage, {
        attachTo: document.body,
        global: { provide: { [settingsContextKey]: ctx } }
    });
    return {
        ctx,
        wrapper,
        i18n,
        getStatus,
        setStatus,
        setAutoUpdateStatus,
        setAutoUpdateConfig,
        openRebootNowConfirm,
        openUpdateStartConfirm
    };
}

function mountUpdatingView(options: {
    lang?: 'en' | 'de';
    updatingStatus?: Record<string, unknown> | undefined;
    getUpdatingStatus?: ReturnType<typeof vi.fn>;
    getStatusPromise?: ReturnType<typeof vi.fn>;
    setStatus?: ReturnType<typeof vi.fn>;
    openRebootNowConfirm?: ReturnType<typeof vi.fn>;
} = {}) {
    const i18n = createI18n(settingsMessages, options.lang || 'en');
    const getStatusPromise = options.getStatusPromise || vi.fn(async () => ({ executionState: 'UPDATING' }));
    const getUpdatingStatus = options.getUpdatingStatus || vi.fn(() => options.updatingStatus === undefined
        ? { progress: 0, waitingForQuietNetwork: false, updateablePackages: [], updateProgress: [] }
        : options.updatingStatus);
    const setStatus = options.setStatus || vi.fn(async () => ({ data: { updating: true } }));
    const openRebootNowConfirm = options.openRebootNowConfirm || vi.fn(async () => true);
    const ctx = {
        i18n,
        logger: makeLogger(),
        router: { current: ref({ params: {} }), goToState: vi.fn() },
        dialogService: { openRebootNowConfirm },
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
    return { ctx, wrapper, i18n, getStatusPromise, getUpdatingStatus, setStatus, openRebootNowConfirm };
}

describe('Reboot and drain status helpers', () => {
    it('parses, sanitizes and deduplicates reboot reason tokens', () => {
        expect(parseRebootReasons(undefined)).toEqual([]);
        expect(parseRebootReasons('')).toEqual([]);
        expect(parseRebootReasons(123)).toEqual([]);
        expect(parseRebootReasons(' package-requested, linux-image-amd64 ,package-requested,,<script>alert(1)</script>, libc6 '))
            .toEqual(['package-requested', 'linux-image-amd64', 'libc6']);
    });

    it('maps known reason classes and keeps a safe unknown fallback with token', () => {
        expect(rebootReasonKey('package-requested')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.PACKAGE_REQUESTED');
        expect(rebootReasonKey('linux-image-amd64')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.KERNEL');
        expect(rebootReasonKey('linux-base')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.KERNEL');
        expect(rebootReasonKey('libc6')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.LIBC');
        expect(rebootReasonKey('libc-bin')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.LIBC');
        expect(rebootReasonKey('systemd')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.SYSTEMD');
        expect(rebootReasonKey('systemd-resolved')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.SYSTEMD');
        expect(rebootReasonKey('udev')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.SYSTEMD');
        expect(rebootReasonKey('initramfs-tools-core')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.INITRAMFS');
        expect(rebootReasonKey('grub-efi-amd64')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.BOOTLOADER');
        expect(rebootReasonKey('shim-signed')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.BOOTLOADER');
        expect(rebootReasonKey('kmod')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.KMOD');
        expect(rebootReasonKey('dmsetup')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.DMESETUP');
        expect(rebootReasonKey('mystery-pkg')).toBe('ADMINCONSOLE.UPDATE.REBOOT.REASON.UNKNOWN');

        const entries = getRebootReasonEntries(
            'package-requested,linux-image-amd64,linux-base,mystery-pkg,mystery-pkg,libc6,<bad>'
        );
        expect(entries.map((entry) => entry.key)).toEqual([
            'ADMINCONSOLE.UPDATE.REBOOT.REASON.PACKAGE_REQUESTED',
            'ADMINCONSOLE.UPDATE.REBOOT.REASON.KERNEL',
            'ADMINCONSOLE.UPDATE.REBOOT.REASON.UNKNOWN',
            'ADMINCONSOLE.UPDATE.REBOOT.REASON.LIBC'
        ]);
        expect(entries.find((entry) => entry.key.endsWith('UNKNOWN'))?.token).toBe('mystery-pkg');
        expect(entries.find((entry) => entry.key.endsWith('KERNEL'))?.token).toBe('');
    });

    it('normalizes drain state and reboot status fields', () => {
        expect(getDrainState(undefined)).toBe('idle');
        expect(getDrainState({})).toBe('idle');
        expect(getDrainState({ drainState: 'bogus' })).toBe('idle');
        expect(getDrainState({ drainState: 3 })).toBe('idle');
        for (const state of ['idle', 'waiting', 'draining', 'restarting', 'rebooting']) {
            expect(getDrainState({ drainState: state })).toBe(state);
        }
        expect(getRebootStatus(undefined)).toEqual({
            rebootPending: false,
            rebootScheduledAt: '',
            rebootReason: '',
            drainState: 'idle'
        });
        expect(getRebootStatus({
            rebootPending: false,
            rebootScheduledAt: SCHEDULED_ISO,
            rebootReason: 'package-requested',
            drainState: 'draining'
        })).toEqual({
            rebootPending: false,
            rebootScheduledAt: '',
            rebootReason: '',
            drainState: 'draining'
        });
        expect(getRebootStatus({
            rebootPending: true,
            rebootScheduledAt: SCHEDULED_ISO,
            rebootReason: 'package-requested,linux-image-amd64',
            drainState: 'waiting'
        })).toEqual({
            rebootPending: true,
            rebootScheduledAt: SCHEDULED_ISO,
            rebootReason: 'package-requested,linux-image-amd64',
            drainState: 'waiting'
        });
        expect(getRebootStatus({ rebootPending: true, rebootScheduledAt: 5, rebootReason: null, drainState: 'nope' }))
            .toEqual({ rebootPending: true, rebootScheduledAt: '', rebootReason: '', drainState: 'idle' });
    });

    it('formats countdowns for due, minute, hour and invalid deadlines', () => {
        const i18n = createI18n(settingsMessages, 'en');
        const de = createI18n(settingsMessages, 'de');
        expect(parseRebootScheduledAt('')).toBeNull();
        expect(parseRebootScheduledAt('not-a-date')).toBeNull();
        expect(parseRebootScheduledAt(SCHEDULED_ISO)).toBe(FIXED_NOW + 600000);
        expect(getRebootCountdown('', FIXED_NOW)).toBeNull();
        expect(getRebootCountdown(SCHEDULED_ISO, FIXED_NOW)).toEqual({
            due: false, totalSeconds: 600, hours: 0, minutes: 10, seconds: 0
        });
        expect(getRebootCountdown(SCHEDULED_ISO, FIXED_NOW + 600000)).toEqual({
            due: true, totalSeconds: 0, hours: 0, minutes: 0, seconds: 0
        });
        expect(formatRebootCountdown('', FIXED_NOW, i18n)).toBe('');
        expect(formatRebootCountdown(SCHEDULED_ISO, FIXED_NOW, i18n)).toBe('in 10 min');
        expect(formatRebootCountdown(SCHEDULED_ISO, FIXED_NOW, de)).toBe('in 10 Min.');
        expect(formatRebootCountdown(new Date(FIXED_NOW + 30000).toISOString(), FIXED_NOW, i18n))
            .toBe('in less than a minute');
        expect(formatRebootCountdown(new Date(FIXED_NOW + 2 * 3600000).toISOString(), FIXED_NOW, i18n))
            .toBe('in 2 h');
        expect(formatRebootCountdown(new Date(FIXED_NOW + 2 * 3600000 + 5 * 60000).toISOString(), FIXED_NOW, i18n))
            .toBe('in 2 h 5 min');
        expect(formatRebootCountdown(SCHEDULED_ISO, FIXED_NOW + 700000, i18n))
            .toBe('scheduled time reached');
    });

    it('maps drain states to localized keys with reboot-aware waiting text', () => {
        expect(drainStateI18nKey('idle', true)).toBe('');
        expect(drainStateI18nKey('waiting', true)).toBe('ADMINCONSOLE.UPDATE.REBOOT.DRAIN.WAITING_REBOOT');
        expect(drainStateI18nKey('waiting', false)).toBe('ADMINCONSOLE.UPDATE.REBOOT.DRAIN.WAITING_RESTART');
        expect(drainStateI18nKey('draining', true)).toBe('ADMINCONSOLE.UPDATE.REBOOT.DRAIN.DRAINING');
        expect(drainStateI18nKey('restarting', false)).toBe('ADMINCONSOLE.UPDATE.REBOOT.DRAIN.RESTARTING');
        expect(drainStateI18nKey('rebooting', true)).toBe('ADMINCONSOLE.UPDATE.REBOOT.DRAIN.REBOOTING');
    });

    it('maps additive status fields through UpdateService and reuses the status endpoint for preemption', async () => {
        const mock = createMockFetch({
            'GET /api/adminconsole/updates/status': {
                body: baseStatus({
                    rebootPending: true,
                    rebootScheduledAt: SCHEDULED_ISO,
                    rebootReason: 'package-requested,linux-image-amd64',
                    drainState: 'draining'
                })
            },
            'POST /api/adminconsole/updates/status': (request) => ({ body: { ...baseStatus(), ...(request.body as object) } })
        });
        const i18n = createI18n(settingsMessages, 'en');
        const service = new UpdateService(new AdminApiClient(() => 'jwt', mock.fetchFn), i18n);
        const statusResponse = await service.getStatus();
        expect(statusResponse.data).toMatchObject({
            rebootPending: true,
            rebootScheduledAt: SCHEDULED_ISO,
            rebootReason: 'package-requested,linux-image-amd64',
            drainState: 'draining'
        });

        const view = service.getUpdatingStatus({
            updatingStatus: baseStatus({
                rebootPending: true,
                rebootScheduledAt: SCHEDULED_ISO,
                rebootReason: 'package-requested',
                drainState: 'restarting',
                updateProgress: ['Preparing to unpack ...']
            })
        });
        expect(view).toMatchObject({
            rebootPending: true,
            rebootScheduledAt: SCHEDULED_ISO,
            rebootReason: 'package-requested',
            drainState: 'restarting'
        });
        expect(service.getUpdatingStatus({
            updatingStatus: baseStatus({
                rebootPending: false,
                rebootScheduledAt: SCHEDULED_ISO,
                rebootReason: 'package-requested',
                drainState: 'unknown'
            })
        })).toMatchObject({
            rebootPending: false,
            rebootScheduledAt: '',
            rebootReason: '',
            drainState: 'idle'
        });

        await service.setStatus({ updating: true });
        expect(mock.count('POST', '/api/adminconsole/updates/status')).toBe(1);
        expect(mock.find('POST', '/api/adminconsole/updates/status')[0].body).toEqual({ updating: true });
    });
});

describe('UpdatePage pending reboot banner', () => {
    afterEach(() => {
        document.body.innerHTML = '';
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('shows localized reasons, scheduled time, countdown, drain status and honest explanation', async () => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(FIXED_NOW));
        const status = baseStatus({
            rebootPending: true,
            rebootScheduledAt: SCHEDULED_ISO,
            rebootReason: 'package-requested,linux-image-amd64,mystery-pkg',
            drainState: 'waiting'
        });
        const { wrapper, i18n } = mountUpdatePage({ status });
        await settle();

        const banner = wrapper.get('.settings-reboot-banner');
        expect(banner.get('h4').text()).toBe('Restart pending');
        expect(banner.text()).toContain('Waiting for a quiet network window before restarting the eBlocker.');
        expect(banner.text()).toContain('A system update requires a restart.');
        expect(banner.text()).toContain('A system package requested a restart');
        expect(banner.text()).toContain('Kernel update');
        expect(banner.text()).toContain('Other system component (mystery-pkg)');
        const formatted = formatLocaleDate(SCHEDULED_ISO, 'ADMINCONSOLE.UPDATE.DATE_TIME_FORMAT', i18n);
        expect(banner.text()).toContain('Latest restart: ' + formatted);
        expect(banner.text()).toContain('(in 10 min)');
        expect(banner.text()).toContain('draining is time-limited');
        const button = banner.get('.settings-reboot-actions button');
        expect(button.text()).toContain('Reboot now');
        expect(button.attributes('disabled')).toBeUndefined();

        await vi.advanceTimersByTimeAsync(60000);
        await settle();
        expect(wrapper.get('.settings-reboot-countdown').text()).toContain('in 9 min');
        expect(wrapper.get('.settings-reboot-banner').text()).toContain('Latest restart: ' + formatted);
        wrapper.unmount();
    });

    it('disables automatic updates and normal update start while a reboot is pending', async () => {
        const status = baseStatus({
            rebootPending: true,
            rebootReason: 'package-requested',
            drainState: 'waiting'
        });
        const { wrapper, openUpdateStartConfirm, setAutoUpdateStatus } = mountUpdatePage({ status });
        await settle();

        const autoToggle = wrapper.get('.config-frame input[type="checkbox"]').element as HTMLInputElement;
        expect(autoToggle.disabled).toBe(true);
        expect(wrapper.text()).toContain('Automatic updates are paused until the pending restart is complete.');
        await wrapper.get('.config-frame input[type="checkbox"]').trigger('change');
        await settle();
        expect(setAutoUpdateStatus).not.toHaveBeenCalled();

        const updateButton = wrapper.findAll('.settings-update-actions button')
            .find((candidate) => candidate.text().includes('Update now'));
        expect(updateButton).toBeDefined();
        expect(updateButton!.attributes('disabled')).toBeDefined();
        expect(wrapper.text()).toContain('Updates cannot be started until the pending restart is complete.');
        await updateButton!.trigger('click');
        await settle();
        expect(openUpdateStartConfirm).not.toHaveBeenCalled();
        wrapper.unmount();
    });

    it('hides the banner when rebootPending is false or status is not loaded and handles missing metadata', async () => {
        const first = mountUpdatePage({
            status: baseStatus({
                rebootPending: false,
                rebootScheduledAt: SCHEDULED_ISO,
                rebootReason: 'package-requested',
                drainState: 'idle'
            })
        });
        await settle();
        expect(first.wrapper.find('.settings-reboot-banner').exists()).toBe(false);
        first.wrapper.unmount();

        const failed = mountUpdatePage({
            getStatus: vi.fn(async () => { throw new Error('offline'); }),
            status: baseStatus({ rebootPending: true, rebootReason: 'package-requested' })
        });
        await settle();
        expect(failed.wrapper.find('.settings-reboot-banner').exists()).toBe(false);
        expect(failed.wrapper.find('.settings-update-load-error').exists()).toBe(true);
        failed.wrapper.unmount();

        const partial = mountUpdatePage({
            status: baseStatus({ rebootPending: true, rebootReason: '', rebootScheduledAt: '', drainState: 'idle' })
        });
        await settle();
        const banner = partial.wrapper.get('.settings-reboot-banner');
        expect(banner.text()).toContain('A system update requires a restart.');
        expect(banner.text()).toContain('The latest restart time will be set as soon as the restart gate starts.');
        expect(banner.find('.settings-reboot-countdown').exists()).toBe(false);
        expect(banner.find('.settings-reboot-drain').exists()).toBe(false);
        partial.wrapper.unmount();
    });

    it('maps every drain state and disables the action while draining, restarting or rebooting', async () => {
        const cases: Array<{ state: DrainState; text: string; disabled: boolean }> = [
            { state: 'waiting', text: 'Waiting for a quiet network window before restarting the eBlocker.', disabled: false },
            { state: 'draining', text: 'Draining active connections before the restart…', disabled: true },
            { state: 'restarting', text: 'Restarting eBlocker services…', disabled: true },
            { state: 'rebooting', text: 'The eBlocker is restarting now.', disabled: true }
        ];
        for (const entry of cases) {
            const { wrapper } = mountUpdatePage({
                status: baseStatus({
                    rebootPending: true,
                    rebootReason: 'package-requested',
                    drainState: entry.state
                })
            });
            await settle();
            expect(wrapper.get('.settings-reboot-drain').text(), entry.state).toBe(entry.text);
            const button = wrapper.get('.settings-reboot-actions button');
            expect(button.attributes('disabled') !== undefined, entry.state).toBe(entry.disabled);
            if (entry.disabled) {
                expect(button.text()).toContain('Restart in progress…');
            }
            if (entry.state === 'draining') {
                expect(wrapper.get('.settings-reboot-banner').text())
                    .toContain('Connections get a short, bounded time to finish; long-running streams may still be interrupted.');
            }
            wrapper.unmount();
        }
    });

    it('confirms, requests reboot preemption once and shows pending, error and retry states', async () => {
        let resolveRequest: ((value: unknown) => void) | undefined;
        const setStatus = vi.fn(() => new Promise((resolve) => { resolveRequest = resolve; }));
        const openRebootNowConfirm = vi.fn(async () => true);
        const { wrapper } = mountUpdatePage({
            status: baseStatus({ rebootPending: true, rebootReason: 'package-requested', drainState: 'waiting' }),
            setStatus,
            openRebootNowConfirm
        });
        await settle();

        const button = () => wrapper.get('.settings-reboot-actions button');
        await button().trigger('click');
        await settle();
        expect(openRebootNowConfirm).toHaveBeenCalledTimes(1);
        expect(setStatus).toHaveBeenCalledTimes(1);
        expect(setStatus).toHaveBeenCalledWith({ updating: true });
        expect(button().attributes('disabled')).toBeDefined();
        expect(button().text()).toContain('Requesting restart…');
        expect(button().find('.eb-spinner').exists()).toBe(true);

        await button().trigger('click');
        await settle();
        expect(openRebootNowConfirm).toHaveBeenCalledTimes(1);
        expect(setStatus).toHaveBeenCalledTimes(1);

        resolveRequest?.({ data: { updating: true } });
        await settle();
        expect(button().attributes('disabled')).toBeDefined();
        expect(button().text()).toContain('Restart requested…');
        expect(wrapper.find('.settings-reboot-actions [role="alert"]').exists()).toBe(false);
        await button().trigger('click');
        await settle();
        expect(setStatus).toHaveBeenCalledTimes(1);
        wrapper.unmount();

        const retrySetStatus = vi.fn()
            .mockRejectedValueOnce(new Error('offline'))
            .mockResolvedValueOnce({ data: { updating: true } });
        const retry = mountUpdatePage({
            status: baseStatus({ rebootPending: true, rebootReason: 'package-requested', drainState: 'waiting' }),
            setStatus: retrySetStatus
        });
        await settle();
        await retry.wrapper.get('.settings-reboot-actions button').trigger('click');
        await settle();
        expect(retry.wrapper.get('.settings-reboot-actions [role="alert"]').text())
            .toBe('The restart could not be requested. Please try again.');
        expect(retry.wrapper.get('.settings-reboot-actions button').attributes('disabled')).toBeUndefined();
        expect(retry.wrapper.get('.settings-reboot-actions button').text()).toContain('Reboot now');
        await retry.wrapper.get('.settings-reboot-actions button').trigger('click');
        await settle();
        expect(retrySetStatus).toHaveBeenCalledTimes(2);
        expect(retry.wrapper.find('.settings-reboot-actions [role="alert"]').exists()).toBe(false);
        expect(retry.wrapper.get('.settings-reboot-actions button').text()).toContain('Restart requested…');
        await retry.wrapper.get('.settings-reboot-actions button').trigger('click');
        await settle();
        expect(retrySetStatus).toHaveBeenCalledTimes(2);
        retry.wrapper.unmount();

        const cancelled = mountUpdatePage({
            status: baseStatus({ rebootPending: true, rebootReason: 'package-requested', drainState: 'waiting' }),
            openRebootNowConfirm: vi.fn(async () => { throw 'cancel'; })
        });
        await settle();
        await cancelled.wrapper.get('.settings-reboot-actions button').trigger('click');
        await settle();
        expect(cancelled.setStatus).not.toHaveBeenCalled();
        expect(cancelled.wrapper.find('.settings-reboot-actions [role="alert"]').exists()).toBe(false);
        expect(cancelled.wrapper.get('.settings-reboot-actions button').text()).toContain('Reboot now');
        cancelled.wrapper.unmount();

        const emptyResponse = mountUpdatePage({
            status: baseStatus({ rebootPending: true, rebootReason: 'package-requested', drainState: 'waiting' }),
            setStatus: vi.fn(async () => ({ data: null }))
        });
        await settle();
        await emptyResponse.wrapper.get('.settings-reboot-actions button').trigger('click');
        await settle();
        expect(emptyResponse.wrapper.find('.settings-reboot-actions [role="alert"]').exists()).toBe(true);
        emptyResponse.wrapper.unmount();
    });

    it('polls status while pending and returns to normal when the reboot state clears', async () => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(FIXED_NOW));
        let current: Record<string, unknown> = baseStatus({
            rebootPending: true,
            rebootReason: 'package-requested',
            drainState: 'draining'
        });
        const getStatus = vi.fn(async () => ({ data: { ...current } }));
        const { wrapper } = mountUpdatePage({ getStatus });
        await settle();
        expect(wrapper.get('.settings-reboot-drain').text()).toBe('Draining active connections before the restart…');
        expect(getStatus).toHaveBeenCalledTimes(1);

        current = baseStatus({ rebootPending: true, rebootReason: 'package-requested', drainState: 'restarting' });
        await vi.advanceTimersByTimeAsync(5000);
        await settle();
        expect(getStatus.mock.calls.length).toBeGreaterThan(1);
        expect(wrapper.get('.settings-reboot-drain').text()).toBe('Restarting eBlocker services…');

        current = baseStatus({ rebootPending: false, rebootScheduledAt: '', rebootReason: '', drainState: 'idle' });
        await vi.advanceTimersByTimeAsync(5000);
        await settle();
        expect(wrapper.find('.settings-reboot-banner').exists()).toBe(false);
        wrapper.unmount();
    });

    it('renders German reboot banner, reasons, drain status and action', async () => {
        const { wrapper, i18n } = mountUpdatePage({
            lang: 'de',
            status: baseStatus({
                rebootPending: true,
                rebootScheduledAt: SCHEDULED_ISO,
                rebootReason: 'package-requested,linux-image-amd64,mystery-pkg',
                drainState: 'waiting'
            })
        });
        await settle();
        const banner = wrapper.get('.settings-reboot-banner');
        expect(banner.text()).toContain('Neustart ausstehend');
        expect(banner.text()).toContain('Warte auf einen ruhigen Netzwerkmoment, bevor der eBlocker neu startet.');
        expect(banner.text()).toContain('Ein Systempaket hat einen Neustart angefordert');
        expect(banner.text()).toContain('Kernel-Aktualisierung');
        expect(banner.text()).toContain('Weitere Systemkomponente (mystery-pkg)');
        expect(banner.text()).toContain('Spätester Neustart: ' +
            formatLocaleDate(SCHEDULED_ISO, 'ADMINCONSOLE.UPDATE.DATE_TIME_FORMAT', i18n));
        expect(banner.get('.settings-reboot-actions button').text()).toContain('Jetzt neu starten');
        expect(banner.text()).not.toContain('ADMINCONSOLE.');
        wrapper.unmount();
    });
});

describe('UpdatingView reboot pending and drain states', () => {
    afterEach(() => {
        document.body.innerHTML = '';
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('shows reboot reasons, schedule, countdown, waiting status and hides install-now while reboot is pending', async () => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(FIXED_NOW));
        const status = {
            progress: 0,
            waitingForQuietNetwork: true,
            updateablePackages: ['a'],
            updateProgress: [],
            rebootPending: true,
            rebootScheduledAt: SCHEDULED_ISO,
            rebootReason: 'package-requested,linux-image-amd64,mystery-pkg',
            drainState: 'waiting'
        };
        const { wrapper, i18n } = mountUpdatingView({ updatingStatus: status });
        await settle();

        expect(wrapper.get('.settings-updating-status').text())
            .toContain('Waiting for a quiet network window before restarting the eBlocker.');
        expect(wrapper.text()).not.toContain('Updates are in progress:');
        expect(wrapper.text()).not.toContain('Install now');
        expect(wrapper.find('.settings-update-immediate').exists()).toBe(false);
        const section = wrapper.get('.settings-update-reboot');
        expect(section.get('h3').text()).toBe('Restart pending');
        expect(section.text()).toContain('A system package requested a restart');
        expect(section.text()).toContain('Kernel update');
        expect(section.text()).toContain('Other system component (mystery-pkg)');
        expect(section.text()).toContain('Latest restart: ' +
            formatLocaleDate(SCHEDULED_ISO, 'ADMINCONSOLE.UPDATE.DATE_TIME_FORMAT', i18n));
        expect(section.text()).toContain('(in 10 min)');
        expect(section.text()).toContain('draining is time-limited');
        expect(section.get('.settings-update-reboot-actions button').text()).toContain('Reboot now');
        expect(section.get('.settings-update-reboot-actions button').attributes('disabled')).toBeUndefined();
        wrapper.unmount();
    });

    it('gives drain states priority over updating and quiet-network waiting text', async () => {
        const cases: Array<{ state: DrainState; text: string }> = [
            { state: 'draining', text: 'Draining active connections before the restart…' },
            { state: 'restarting', text: 'Restarting eBlocker services…' },
            { state: 'rebooting', text: 'The eBlocker is restarting now.' }
        ];
        for (const entry of cases) {
            const { wrapper } = mountUpdatingView({
                updatingStatus: {
                    progress: 40,
                    waitingForQuietNetwork: true,
                    updateablePackages: ['a'],
                    updateProgress: [],
                    drainState: entry.state
                }
            });
            await settle();
            expect(wrapper.get('.settings-updating-status').text(), entry.state).toBe(entry.text);
            expect(wrapper.text(), entry.state).not.toContain('Updates are in progress:');
            expect(wrapper.text(), entry.state).not.toContain('40%');
            expect(wrapper.text(), entry.state).not.toContain('Install now');
            expect(wrapper.find('.settings-update-immediate').exists(), entry.state).toBe(false);
            if (entry.state === 'draining') {
                expect(wrapper.text()).toContain('Connections get a short, bounded time to finish; long-running streams may still be interrupted.');
            }
            wrapper.unmount();
        }

        const restartWait = mountUpdatingView({
            updatingStatus: { progress: 40, waitingForQuietNetwork: false, updateablePackages: ['a'], updateProgress: [], drainState: 'waiting' }
        });
        await settle();
        expect(restartWait.wrapper.get('.settings-updating-status').text())
            .toBe('Waiting for a quiet network window before restarting eBlocker services.');
        restartWait.wrapper.unmount();

        const rebootWait = mountUpdatingView({
            updatingStatus: {
                progress: 0,
                waitingForQuietNetwork: false,
                updateablePackages: ['a'],
                updateProgress: [],
                rebootPending: true,
                rebootReason: 'package-requested',
                drainState: 'waiting'
            }
        });
        await settle();
        expect(rebootWait.wrapper.get('.settings-updating-status').text())
            .toBe('Waiting for a quiet network window before restarting the eBlocker.');
        rebootWait.wrapper.unmount();

        const unknownDrain = mountUpdatingView({
            updatingStatus: { progress: 40, waitingForQuietNetwork: false, updateablePackages: ['a'], updateProgress: [], drainState: 'bogus' }
        });
        await settle();
        expect(unknownDrain.wrapper.get('.settings-updating-status').text()).toContain('Updates are in progress:');
        expect(unknownDrain.wrapper.text()).toContain('40%');
        expect(unknownDrain.wrapper.text()).not.toContain('Waiting for a quiet network window before restarting');
        unknownDrain.wrapper.unmount();

        const legacyWait = mountUpdatingView({
            updatingStatus: { progress: 0, waitingForQuietNetwork: true, updateablePackages: ['a'], updateProgress: [], drainState: 'idle' }
        });
        await settle();
        expect(legacyWait.wrapper.get('.settings-updating-status').text())
            .toBe('Waiting for a quiet network moment before installing the update.');
        expect(legacyWait.wrapper.text()).toContain('Active network traffic was detected.');
        expect(legacyWait.wrapper.get('.settings-update-immediate button').text()).toContain('Install now');
        legacyWait.wrapper.unmount();
    });

    it('updates drain states while polling, holds the view during pending reboot and leaves after reboot state clears', async () => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(FIXED_NOW));
        let updatingStatus: Record<string, unknown> = {
            progress: 40,
            waitingForQuietNetwork: false,
            updateablePackages: ['a'],
            updateProgress: [],
            rebootPending: true,
            rebootReason: 'package-requested',
            drainState: 'draining'
        };
        let executionState = 'RUNNING';
        const getStatusPromise = vi.fn(async () => ({ executionState }));
        const getUpdatingStatus = vi.fn(() => updatingStatus);
        const { wrapper, ctx } = mountUpdatingView({ updatingStatus, getStatusPromise, getUpdatingStatus });
        await settle();
        expect(wrapper.get('.settings-updating-status').text()).toBe('Draining active connections before the restart…');

        for (let i = 1; i <= 4; i++) {
            await vi.advanceTimersByTimeAsync(1000);
            await settle();
        }
        expect(getStatusPromise.mock.calls.length).toBeGreaterThanOrEqual(5);
        expect(ctx.router.goToState).not.toHaveBeenCalled();
        expect(wrapper.get('.settings-updating-status').text()).toBe('Draining active connections before the restart…');

        updatingStatus = {
            progress: 40,
            waitingForQuietNetwork: false,
            updateablePackages: ['a'],
            updateProgress: [],
            rebootPending: true,
            rebootReason: 'package-requested',
            drainState: 'idle'
        };
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.get('.settings-updating-status').text()).toContain('Restart pending.');

        updatingStatus = {
            progress: 40,
            waitingForQuietNetwork: false,
            updateablePackages: ['a'],
            updateProgress: [],
            rebootPending: true,
            drainState: 'rebooting'
        };
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.get('.settings-updating-status').text()).toBe('The eBlocker is restarting now.');

        updatingStatus = {
            progress: 40,
            waitingForQuietNetwork: false,
            updateablePackages: ['a'],
            updateProgress: [],
            rebootPending: false,
            drainState: 'idle'
        };
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.get('.settings-updating-status').text()).toContain('Updates are in progress:');
        expect(wrapper.text()).toContain('40%');
        expect(wrapper.find('.settings-update-reboot').exists()).toBe(false);

        await vi.advanceTimersByTimeAsync(3000);
        await settle();
        expect(ctx.router.goToState).toHaveBeenCalledWith('standby');
        expect(ctx.system.setCurrentProcess).toHaveBeenCalledWith('RESTART');
        expect(ctx.system.reloadAfterBoot).toHaveBeenCalledWith(true);
        wrapper.unmount();
    });

    it('confirms, requests reboot preemption once and handles pending, cancel, error, retry and in-progress states', async () => {
        const pendingStatus = {
            progress: 0,
            waitingForQuietNetwork: false,
            updateablePackages: ['a'],
            updateProgress: [],
            rebootPending: true,
            rebootReason: 'package-requested',
            drainState: 'waiting'
        };
        let resolveRequest: ((value: unknown) => void) | undefined;
        const setStatus = vi.fn(() => new Promise((resolve) => { resolveRequest = resolve; }));
        const openRebootNowConfirm = vi.fn(async () => true);
        const first = mountUpdatingView({ updatingStatus: pendingStatus, setStatus, openRebootNowConfirm });
        await settle();

        const button = () => first.wrapper.get('.settings-update-reboot-actions button');
        await button().trigger('click');
        await settle();
        expect(openRebootNowConfirm).toHaveBeenCalledTimes(1);
        expect(setStatus).toHaveBeenCalledTimes(1);
        expect(setStatus).toHaveBeenCalledWith({ updating: true });
        expect(button().attributes('disabled')).toBeDefined();
        expect(button().text()).toContain('Requesting restart…');
        expect(button().find('.eb-spinner').exists()).toBe(true);
        await button().trigger('click');
        await settle();
        expect(openRebootNowConfirm).toHaveBeenCalledTimes(1);
        expect(setStatus).toHaveBeenCalledTimes(1);
        resolveRequest?.({ data: { updating: true } });
        await settle();
        expect(button().attributes('disabled')).toBeDefined();
        expect(button().text()).toContain('Restart requested…');
        await button().trigger('click');
        await settle();
        expect(setStatus).toHaveBeenCalledTimes(1);
        first.wrapper.unmount();

        const retrySetStatus = vi.fn()
            .mockRejectedValueOnce(new Error('offline'))
            .mockResolvedValueOnce({ data: { updating: true } });
        const retry = mountUpdatingView({ updatingStatus: pendingStatus, setStatus: retrySetStatus });
        await settle();
        await retry.wrapper.get('.settings-update-reboot-actions button').trigger('click');
        await settle();
        expect(retry.wrapper.get('.settings-update-reboot-actions [role="alert"]').text())
            .toBe('The restart could not be requested. Please try again.');
        expect(retry.wrapper.get('.settings-update-reboot-actions button').attributes('disabled')).toBeUndefined();
        expect(retry.wrapper.get('.settings-update-reboot-actions button').text()).toContain('Reboot now');
        await retry.wrapper.get('.settings-update-reboot-actions button').trigger('click');
        await settle();
        expect(retrySetStatus).toHaveBeenCalledTimes(2);
        expect(retry.wrapper.find('.settings-update-reboot-actions [role="alert"]').exists()).toBe(false);
        expect(retry.wrapper.get('.settings-update-reboot-actions button').text()).toContain('Restart requested…');
        retry.wrapper.unmount();

        const cancelled = mountUpdatingView({
            updatingStatus: pendingStatus,
            openRebootNowConfirm: vi.fn(async () => { throw 'cancel'; })
        });
        await settle();
        await cancelled.wrapper.get('.settings-update-reboot-actions button').trigger('click');
        await settle();
        expect(cancelled.setStatus).not.toHaveBeenCalled();
        expect(cancelled.wrapper.find('.settings-update-reboot-actions [role="alert"]').exists()).toBe(false);
        expect(cancelled.wrapper.get('.settings-update-reboot-actions button').text()).toContain('Reboot now');
        cancelled.wrapper.unmount();

        const draining = mountUpdatingView({
            updatingStatus: { ...pendingStatus, drainState: 'draining' }
        });
        await settle();
        const drainingButton = draining.wrapper.get('.settings-update-reboot-actions button');
        expect(drainingButton.attributes('disabled')).toBeDefined();
        expect(drainingButton.text()).toContain('Restart in progress…');
        await drainingButton.trigger('click');
        await settle();
        expect(draining.openRebootNowConfirm).not.toHaveBeenCalled();
        expect(draining.setStatus).not.toHaveBeenCalled();
        draining.wrapper.unmount();
    });

    it('renders German UpdatingView reboot and drain strings without raw keys', async () => {
        const { wrapper } = mountUpdatingView({
            lang: 'de',
            updatingStatus: {
                progress: 0,
                waitingForQuietNetwork: false,
                updateablePackages: ['a'],
                updateProgress: [],
                rebootPending: true,
                rebootScheduledAt: SCHEDULED_ISO,
                rebootReason: 'package-requested,linux-image-amd64,mystery-pkg',
                drainState: 'waiting'
            }
        });
        await settle();
        expect(wrapper.get('.settings-updating-status').text())
            .toBe('Warte auf einen ruhigen Netzwerkmoment, bevor der eBlocker neu startet.');
        expect(wrapper.text()).toContain('Neustart ausstehend');
        expect(wrapper.text()).toContain('Ein Systempaket hat einen Neustart angefordert');
        expect(wrapper.text()).toContain('Kernel-Aktualisierung');
        expect(wrapper.text()).toContain('Weitere Systemkomponente (mystery-pkg)');
        expect(wrapper.get('.settings-update-reboot-actions button').text()).toContain('Jetzt neu starten');
        expect(wrapper.text()).not.toContain('ADMINCONSOLE.');
        wrapper.unmount();
    });
});

describe('Reboot confirmation dialog', () => {
    afterEach(() => {
        document.body.innerHTML = '';
        vi.restoreAllMocks();
    });

    function mountDialogHost(lang: 'en' | 'de' = 'en') {
        const i18n = createI18n(settingsMessages, lang);
        const controller = new DialogController();
        const service = new DialogService(controller);
        const ctx = { i18n, dialog: controller } as unknown as SettingsContext;
        const wrapper = mount(DialogHost, {
            attachTo: document.body,
            global: { provide: { [settingsContextKey]: ctx } }
        });
        return { wrapper, service, controller };
    }

    it('warns about interrupted streams, resolves on confirm and rejects on cancel', async () => {
        const { wrapper, service } = mountDialogHost();
        const first = service.openRebootNowConfirm().then(
            (value) => ({ ok: true, value }),
            (reason) => ({ ok: false, reason })
        );
        await nextTick();
        await nextTick();
        const dialog = wrapper.get('.settings-dialog');
        expect(dialog.attributes('role')).toBe('dialog');
        expect(dialog.attributes('aria-modal')).toBe('true');
        expect(dialog.attributes('aria-label')).toBe('Restart confirmation');
        expect(dialog.text()).toContain('Reboot now?');
        expect(dialog.text()).toContain('The eBlocker will restart immediately instead of waiting for a quiet network window.');
        expect(dialog.text()).toContain('Active streams and connections may be interrupted during the restart.');
        expect(dialog.text()).toContain('Do not disconnect the power supply!');
        expect(document.activeElement).toBe(dialog.findAll('button')[0].element);

        const buttons = dialog.findAll('button');
        expect(buttons.map((button) => button.text())).toEqual(['Cancel', 'Reboot now']);
        await buttons[0].trigger('click');
        expect(await first).toEqual({ ok: false, reason: 'cancel' });

        const second = service.openRebootNowConfirm();
        await nextTick();
        await nextTick();
        await wrapper.get('.settings-dialog form').trigger('submit');
        expect(await second).toBe(true);
        wrapper.unmount();

        const german = mountDialogHost('de');
        const third = german.service.openRebootNowConfirm();
        await nextTick();
        await nextTick();
        expect(german.wrapper.get('.settings-dialog').attributes('aria-label')).toBe('Neustart bestätigen');
        expect(german.wrapper.get('.settings-dialog').text()).toContain('Aktive Streams und Verbindungen können während des Neustarts unterbrochen werden.');
        expect(german.wrapper.get('.settings-dialog').findAll('button').map((button) => button.text()))
            .toEqual(['Abbrechen', 'Jetzt neu starten']);
        german.controller.cancelAll();
        await third.catch(() => undefined);
        german.wrapper.unmount();
    });
});
