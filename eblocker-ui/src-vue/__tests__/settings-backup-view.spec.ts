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
import { mount, type VueWrapper } from '@vue/test-utils';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import RestoreFromBackupView from '../settings/components/pages/RestoreFromBackupView.vue';
import { clearBackupCompletion, saveBackupCompletion, takeBackupCompletion } from '../settings/services/backupCompletion';
import { settle } from './helpers';

function makeLogger() {
    return { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
}

function makeContext(overrides: Record<string, unknown> = {}) {
    const i18n = createI18n(settingsMessages, 'en');
    const notifications = new NotificationStore();
    const logger = makeLogger();
    const router = { goToState: vi.fn() };
    const restoreFromBackup = {
        verifyConfig: vi.fn(async () => ({ warnings: [] })),
        importConfig: vi.fn(async () => ({ warnings: [] })),
        cancelImport: vi.fn(async () => ({ data: {} }))
    };
    const configBackup = {
        mountedPartition: vi.fn(async () => null),
        partitionStatus: vi.fn(async () => ({ attached: false }))
    };
    const system = {
        setCurrentProcess: vi.fn(),
        reboot: vi.fn(async () => ({ data: {} }))
    };
    const base: Record<string, any> = {
        i18n,
        notifications,
        logger,
        router,
        restoreFromBackup,
        configBackup,
        system,
        ...overrides
    };
    return base as SettingsContext & Record<string, any>;
}

function mountView(overrides: Record<string, unknown> = {}) {
    const ctx = makeContext(overrides);
    const wrapper = mount(RestoreFromBackupView, {
        attachTo: document.body,
        global: { provide: { [settingsContextKey]: ctx } }
    });
    return { ctx, wrapper };
}

function findButton(wrapper: VueWrapper, text: string) {
    const button = wrapper.findAll('button, a').find((candidate) => candidate.text().trim() === text);
    if (!button) {
        throw new Error('Button not found: ' + text + ' in ' + wrapper.text());
    }
    return button;
}

describe('RestoreFromBackupView', () => {
    afterEach(() => {
        document.body.innerHTML = '';
        vi.useRealTimers();
        vi.restoreAllMocks();
        clearBackupCompletion();
    });

    it('resumes the file dialog once even when writing sessionStorage fails', () => {
        vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('quota'); });
        const record = { kind: 'dialog' as const, warnings: [], fileName: 'sample.eblcfg' };
        saveBackupCompletion(record);
        expect(takeBackupCompletion('dialog')).toEqual(record);
        expect(takeBackupCompletion('dialog')).toBeUndefined();
    });

    it('ignores stale completion when the backend reports a fresh restore', async () => {
        saveBackupCompletion({ kind: 'restore', warnings: [] });
        const { wrapper } = mountView({
            restoreFromBackup: { status: async () => ({ importCompleted: false }) }
        });
        await settle(10);
        expect(wrapper.find('input[type="password"]').exists()).toBe(true);
        wrapper.unmount();
    });

    it('keeps reboot disabled when USB status fails and retries without another import', async () => {
        vi.useFakeTimers();
        const mountedPartition = vi.fn().mockRejectedValueOnce(new Error('offline'))
            .mockResolvedValueOnce({ attached: true, path: '/test' });
        const partitionStatus = vi.fn().mockResolvedValueOnce({ attached: true })
            .mockResolvedValueOnce({ attached: false });
        const { wrapper } = mountView({
            restoreFromBackup: { status: async () => ({ importCompleted: true }) },
            configBackup: { mountedPartition, partitionStatus }
        });
        await vi.advanceTimersByTimeAsync(1);
        expect(wrapper.find('[role="alert"]').exists()).toBe(true);
        expect(wrapper.get('.eb-button-primary').attributes('disabled')).toBeDefined();
        await vi.advanceTimersByTimeAsync(3000);
        expect(wrapper.get('.eb-button-primary').attributes('disabled')).toBeDefined();
        await vi.advanceTimersByTimeAsync(3000);
        expect(wrapper.get('.eb-button-primary').attributes('disabled')).toBeUndefined();
        expect(mountedPartition).toHaveBeenCalledTimes(2);
        expect(partitionStatus).toHaveBeenCalledTimes(2);
        wrapper.unmount();
    });

    it('keeps the password field for v6, sends includeKeys/allowUnsigned flags and imports', async () => {
        const { ctx, wrapper } = mountView();
        const includeKeys = wrapper.get('.settings-checkbox input[type="checkbox"]');
        expect((includeKeys.element as HTMLInputElement).checked).toBe(true);
        expect(wrapper.find('input[type="password"]').exists()).toBe(true);
        await includeKeys.setValue(false);
        expect(wrapper.find('input[type="checkbox"]').exists()).toBe(true);
        const passwordInput = wrapper.get('input[type="password"]');
        await passwordInput.setValue('pw');
        await findButton(wrapper, 'Verify').trigger('click');
        await settle(20);
        expect(ctx.restoreFromBackup.verifyConfig).toHaveBeenCalledWith({
            password: 'pw',
            includeKeys: false,
            allowUnsigned: false
        });
        expect(wrapper.text()).toContain('can now be imported');
        await findButton(wrapper, 'Import').trigger('click');
        await settle(20);
        expect(ctx.restoreFromBackup.importConfig).toHaveBeenCalledWith({
            password: 'pw',
            includeKeys: false,
            allowUnsigned: false
        });
        expect(wrapper.text()).toContain('The settings have been restored');
        wrapper.unmount();
    });

    it('shows password_required and then validates the required password locally', async () => {
        const verifyConfig = vi.fn()
            .mockRejectedValueOnce('adminconsole.config_backup.error.password_required')
            .mockResolvedValueOnce({ warnings: [] });
        const { ctx, wrapper } = mountView({
            restoreFromBackup: {
                verifyConfig,
                importConfig: vi.fn(async () => ({ warnings: [] })),
                cancelImport: vi.fn(async () => ({ data: {} }))
            }
        });
        await wrapper.get('.settings-checkbox input[type="checkbox"]').setValue(false);
        expect(wrapper.find('input[type="password"]').exists()).toBe(true);
        await findButton(wrapper, 'Verify').trigger('click');
        await settle(10);
        expect(verifyConfig).toHaveBeenCalledTimes(1);
        expect(verifyConfig).toHaveBeenCalledWith({
            password: undefined,
            includeKeys: false,
            allowUnsigned: false
        });
        expect(wrapper.text()).toContain('Password is required for this backup file.');
        await findButton(wrapper, 'Verify').trigger('click');
        await settle(10);
        expect(verifyConfig).toHaveBeenCalledTimes(1);
        await wrapper.get('input[type="password"]').setValue('pw');
        await findButton(wrapper, 'Verify').trigger('click');
        await settle(10);
        expect(verifyConfig).toHaveBeenCalledTimes(2);
        expect(verifyConfig).toHaveBeenLastCalledWith({
            password: 'pw',
            includeKeys: false,
            allowUnsigned: false
        });
        wrapper.unmount();
    });

    it('warns for legacy unsigned backups, requires confirmation and sends allowUnsigned=true', async () => {
        const verifyConfig = vi.fn()
            .mockRejectedValueOnce('ADMINCONSOLE.CONFIG_BACKUP.ERROR.UNSIGNED_BACKUP')
            .mockResolvedValueOnce({ warnings: [] });
        const importConfig = vi.fn(async () => ({ warnings: [] }));
        const { ctx, wrapper } = mountView({
            restoreFromBackup: {
                verifyConfig,
                importConfig,
                cancelImport: vi.fn(async () => ({ data: {} }))
            }
        });
        await findButton(wrapper, 'Verify').trigger('click');
        await settle(10);
        expect(verifyConfig).toHaveBeenCalledWith({
            password: undefined,
            includeKeys: true,
            allowUnsigned: false
        });
        expect(wrapper.text()).toContain('legacy backup file is not authenticated');
        expect(wrapper.find('.backup-legacy-warning').exists()).toBe(true);
        const includeKeys = wrapper.get('.settings-checkbox input[type="checkbox"]');
        await includeKeys.setValue(false);
        await settle(5);
        const noPasswordWarning = wrapper.get('.settings-warning-text');
        expect(noPasswordWarning.find('b').text()).toBe('Warning:');
        expect(noPasswordWarning.text()).toContain('without the password the HTTPS, OpenVPN and license keys are not restored');
        expect(noPasswordWarning.text()).not.toContain('<b>');
        expect(noPasswordWarning.text()).not.toContain('</b>');
        await includeKeys.setValue(true);
        await settle(5);
        expect(findButton(wrapper, 'Verify').attributes('disabled')).toBeDefined();
        const confirm = wrapper.get('.backup-legacy-confirm input[type="checkbox"]');
        await confirm.setValue(true);
        expect(findButton(wrapper, 'Verify').attributes('disabled')).toBeUndefined();
        await findButton(wrapper, 'Verify').trigger('click');
        await settle(10);
        expect(verifyConfig).toHaveBeenLastCalledWith({
            password: undefined,
            includeKeys: true,
            allowUnsigned: true
        });
        await findButton(wrapper, 'Import').trigger('click');
        await settle(10);
        expect(importConfig).toHaveBeenCalledWith({
            password: undefined,
            includeKeys: true,
            allowUnsigned: true
        });
        expect(wrapper.text()).toContain('The settings have been restored');
        wrapper.unmount();
    });

    it('shows completion directly after re-login when the backend reports a completed import', async () => {
        const status = vi.fn(async () => ({
            backupAvailable: true,
            importCompleted: true,
            warnings: [{ id: 'ITEM_NOT_IMPORTED', itemId: 'VPN_PROFILE', itemName: 'A' }]
        }));
        const mountedPartition = vi.fn(async () => null);
        const { ctx, wrapper } = mountView({
            restoreFromBackup: {
                status,
                verifyConfig: vi.fn(),
                importConfig: vi.fn(),
                cancelImport: vi.fn(async () => ({ data: {} }))
            },
            configBackup: { mountedPartition, partitionStatus: vi.fn(async () => ({ attached: false })) }
        });
        await settle(20);
        expect(status).toHaveBeenCalledTimes(1);
        expect(wrapper.find('input[type="password"]').exists()).toBe(false);
        expect(wrapper.text()).toContain('The settings have been restored');
        expect(wrapper.text()).toContain('The VPN profile');
        expect(ctx.restoreFromBackup.verifyConfig).not.toHaveBeenCalled();
        expect(mountedPartition).toHaveBeenCalledTimes(1);
        await findButton(wrapper, 'Cancel').trigger('click');
        await settle(10);
        expect(ctx.restoreFromBackup.cancelImport).toHaveBeenCalledTimes(1);
        expect(ctx.router.goToState).toHaveBeenCalledWith('home');
        wrapper.unmount();
    });

    it('redirects to login with preserved workflow after an import invalidates the session', async () => {
        const importConfig = vi.fn(async () => ({ warnings: [], sessionInvalidated: true }));
        const mountedPartition = vi.fn(async () => null);
        const { ctx, wrapper } = mountView({
            restoreFromBackup: {
                verifyConfig: vi.fn(async () => ({ warnings: [] })),
                importConfig,
                cancelImport: vi.fn(async () => ({ data: {} }))
            },
            router: {
                goToState: vi.fn(),
                setWorkflowState: vi.fn(),
                isWorkflowStatePersistent: vi.fn()
            },
            configBackup: { mountedPartition, partitionStatus: vi.fn(async () => ({ attached: false })) }
        });
        await wrapper.get('input[type="password"]').setValue('pw');
        await findButton(wrapper, 'Verify').trigger('click');
        await settle(10);
        await findButton(wrapper, 'Import').trigger('click');
        await settle(10);
        expect(importConfig).toHaveBeenCalledTimes(1);
        expect(ctx.router.isWorkflowStatePersistent).toHaveBeenCalledWith(true);
        expect(ctx.router.setWorkflowState).toHaveBeenCalledWith('restoreFromBackup', { pendingBackupImport: true });
        expect(ctx.router.goToState).toHaveBeenCalledWith('logout');
        expect(mountedPartition).not.toHaveBeenCalled();
        wrapper.unmount();
    });

    it('shows invalid_password, integrity_failed and corrupted errors', async () => {
        const verifyConfig = vi.fn()
            .mockRejectedValueOnce('ADMINCONSOLE.CONFIG_BACKUP.ERROR.INVALID_PASSWORD')
            .mockRejectedValueOnce('ADMINCONSOLE.CONFIG_BACKUP.ERROR.INTEGRITY_FAILED')
            .mockRejectedValueOnce('ADMINCONSOLE.CONFIG_BACKUP.ERROR.CORRUPTED')
            .mockResolvedValueOnce({ warnings: [] });
        const { wrapper } = mountView({
            restoreFromBackup: {
                verifyConfig,
                importConfig: vi.fn(async () => ({ warnings: [] })),
                cancelImport: vi.fn(async () => ({ data: {} }))
            }
        });
        await wrapper.get('input[type="password"]').setValue('pw');
        await findButton(wrapper, 'Verify').trigger('click');
        await settle(5);
        expect(wrapper.text()).toContain('The backup password is incorrect');
        await findButton(wrapper, 'Verify').trigger('click');
        await settle(5);
        expect(wrapper.text()).toContain('failed its integrity check');
        await findButton(wrapper, 'Verify').trigger('click');
        await settle(5);
        expect(wrapper.text()).toContain('corrupted and could not be read');
        await findButton(wrapper, 'Verify').trigger('click');
        await settle(10);
        expect(wrapper.text()).toContain('can now be imported');
        wrapper.unmount();
    });
});
