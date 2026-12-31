import { afterEach, describe, expect, it, vi } from 'vitest';
import { mount } from '@vue/test-utils';
import { nextTick } from 'vue';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import ResetPage from '../settings/components/pages/ResetPage.vue';
import BackupPage from '../settings/components/pages/BackupPage.vue';
import LicensePage from '../settings/components/pages/LicensePage.vue';
import HelpIcon from '../settings/components/HelpIcon.vue';
import { saveBackupCompletion } from '../settings/services/backupCompletion';
import { settle } from './helpers';

function makeLogger() {
    return { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
}

function resetContext(overrides: Record<string, any> = {}) {
    const i18n = createI18n(settingsMessages, 'en');
    const notifications = new NotificationStore();
    const logger = makeLogger();
    const router = { goToState: vi.fn() };
    const configBackup = {
        uploadConfig: vi.fn(async () => ({ fileReference: 'upload-1', passwordRequired: true, signed: true }))
    };
    const factoryReset = {
        verifyBackup: vi.fn(async () => ({ token: 'reset-token-1', expiresAt: 12345 })),
        factoryReset: vi.fn(async () => ({ data: {} })),
        restoreHistory: vi.fn(async () => ({ data: {} })),
        cancelVerification: vi.fn(async () => undefined)
    };
    const dialogService = {
        confirm: vi.fn(async () => true)
    };
    const base: Record<string, any> = {
        i18n,
        notifications,
        logger,
        router,
        configBackup,
        factoryReset,
        dialogService,
        ...overrides
    };
    return base as SettingsContext & Record<string, any>;
}

function selectBackupFile(wrapper: ReturnType<typeof mount>, name = 'backup.eblcfg') {
    const input = wrapper.get('input[type="file"]');
    Object.defineProperty(input.element, 'files', {
        value: [new File(['backup'], name)], configurable: true
    });
    return input.trigger('change');
}

function buttonByText(wrapper: ReturnType<typeof mount>, text: string) {
    const button = wrapper.findAll('button').find((candidate) => candidate.text().trim() === text);
    if (!button) {
        throw new Error('Button not found: ' + text);
    }
    return button;
}

describe('ResetPage factory reset verification', () => {
    afterEach(() => {
        vi.restoreAllMocks();
        document.body.innerHTML = '';
    });

    it('has no license server reference and requires a uploaded, verified backup before reset', async () => {
        const ctx = resetContext();
        const wrapper = mount(ResetPage, {
            attachTo: document.body,
            global: { provide: { [settingsContextKey]: ctx } }
        });
        expect(wrapper.text()).not.toMatch(/license server|Lizenzserver/i);
        expect(wrapper.findAll('a[href]')).toHaveLength(0);
        expect(buttonByText(wrapper, 'Factory reset').attributes('disabled')).toBeDefined();

        await buttonByText(wrapper, 'Verify backup').trigger('click');
        await settle(10);
        expect(wrapper.text()).toContain('Please select the current backup file.');
        expect(ctx.configBackup.uploadConfig).not.toHaveBeenCalled();

        await selectBackupFile(wrapper);
        await wrapper.get('input[type="password"]').setValue('backup-password');
        await buttonByText(wrapper, 'Verify backup').trigger('click');
        await settle(10);
        expect(ctx.configBackup.uploadConfig).toHaveBeenCalledTimes(1);
        expect(ctx.factoryReset.verifyBackup).toHaveBeenCalledWith('upload-1', 'backup-password');
        expect(wrapper.text()).toContain('The backup is current and complete');
        expect(buttonByText(wrapper, 'Factory reset').attributes('disabled')).toBeDefined();
        await wrapper.get('input[type="password"]').setValue('backup-password');
        expect(buttonByText(wrapper, 'Factory reset').attributes('disabled')).toBeUndefined();

        // Selecting another file invalidates and revokes the previous verification proof:
        await selectBackupFile(wrapper, 'other.eblcfg');
        await settle(5);
        expect(ctx.factoryReset.cancelVerification).toHaveBeenCalledWith('reset-token-1');
        expect(buttonByText(wrapper, 'Factory reset').attributes('disabled')).toBeDefined();
        wrapper.unmount();
    });

    it('blocks reset on missing password, backend verification errors and changed configuration', async () => {
        const verifyBackup = vi.fn()
            .mockRejectedValueOnce('ADMINCONSOLE.CONFIG_BACKUP.ERROR.INVALID_PASSWORD')
            .mockRejectedValueOnce('ADMINCONSOLE.FACTORY_RESET.ERROR.CONFIGURATION_CHANGED')
            .mockRejectedValueOnce('ADMINCONSOLE.FACTORY_RESET.ERROR.EXPORT_REQUIRED');
        const ctx = resetContext({
            factoryReset: { verifyBackup, factoryReset: vi.fn() }
        });
        const wrapper = mount(ResetPage, {
            attachTo: document.body,
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await selectBackupFile(wrapper);

        await buttonByText(wrapper, 'Verify backup').trigger('click');
        await settle(10);
        expect(wrapper.text()).toContain('Password is required');
        expect(verifyBackup).not.toHaveBeenCalled();

        await wrapper.get('input[type="password"]').setValue('wrong');
        await buttonByText(wrapper, 'Verify backup').trigger('click');
        await settle(10);
        expect(wrapper.text()).toContain('The backup password is incorrect');
        expect(buttonByText(wrapper, 'Factory reset').attributes('disabled')).toBeDefined();

        await buttonByText(wrapper, 'Verify backup').trigger('click');
        await settle(10);
        expect(wrapper.text()).toContain('The configuration changed since the backup was created');

        await buttonByText(wrapper, 'Verify backup').trigger('click');
        await settle(10);
        expect(wrapper.text()).toContain('A current configuration backup is required before resetting');
        expect(buttonByText(wrapper, 'Factory reset').attributes('disabled')).toBeDefined();
        expect(ctx.factoryReset.factoryReset).not.toHaveBeenCalled();
        wrapper.unmount();
    });

    it('requires fresh verification after the user cancels the reset', async () => {
        const ctx = resetContext({ dialogService: { confirm: vi.fn().mockRejectedValueOnce('cancel') } });
        const wrapper = mount(ResetPage, { global: { provide: { [settingsContextKey]: ctx } } });
        await selectBackupFile(wrapper);
        await wrapper.get('input[type="password"]').setValue('pw');
        await buttonByText(wrapper, 'Verify backup').trigger('click');
        await settle(10);
        await wrapper.get('input[type="password"]').setValue('pw');
        await buttonByText(wrapper, 'Factory reset').trigger('click');
        await settle(10);
        expect(ctx.factoryReset.factoryReset).not.toHaveBeenCalled();
        expect(ctx.factoryReset.cancelVerification).toHaveBeenCalledWith('reset-token-1');
        expect(buttonByText(wrapper, 'Factory reset').attributes('disabled')).toBeDefined();
        expect(buttonByText(wrapper, 'Verify backup').attributes('disabled')).toBeUndefined();
        wrapper.unmount();
    });

    it('separately confirms USB history restore and clears the password on cancel and success', async () => {
        const ctx = resetContext();
        const wrapper = mount(ResetPage, { global: { provide: { [settingsContextKey]: ctx } } });
        const input = wrapper.findAll('input[type="password"]')[1]!;
        await input.setValue('pw');
        vi.mocked(ctx.dialogService.confirm).mockRejectedValueOnce('cancel');
        await buttonByText(wrapper, 'Import history').trigger('click');
        await settle(10);
        expect(ctx.factoryReset.restoreHistory).not.toHaveBeenCalled();
        expect((input.element as HTMLInputElement).value).toBe('');
        await input.setValue('pw');
        await buttonByText(wrapper, 'Import history').trigger('click');
        await settle(10);
        expect(ctx.factoryReset.restoreHistory).toHaveBeenCalledWith('pw');
        expect(ctx.factoryReset.factoryReset).not.toHaveBeenCalled();
        expect(wrapper.text()).toContain('The separate history archive was saved');
        expect((input.element as HTMLInputElement).value).toBe('');
        wrapper.unmount();
    });

    it('revokes the server-side token when leaving the page after verification', async () => {
        const ctx = resetContext();
        const wrapper = mount(ResetPage, {
            attachTo: document.body,
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await selectBackupFile(wrapper);
        await wrapper.get('input[type="password"]').setValue('pw');
        await buttonByText(wrapper, 'Verify backup').trigger('click');
        await settle(10);
        expect(ctx.factoryReset.cancelVerification).not.toHaveBeenCalled();

        wrapper.unmount();
        await settle(5);
        expect(ctx.factoryReset.cancelVerification).toHaveBeenCalledWith('reset-token-1');
    });

    it('confirms and resets with the one-time verification token, clearing it when reset is rejected', async () => {
        const factoryReset = vi.fn()
            .mockRejectedValueOnce('ADMINCONSOLE.FACTORY_RESET.ERROR.CONFIGURATION_CHANGED')
            .mockResolvedValueOnce({ data: {} });
        const ctx = resetContext({
            factoryReset: { verifyBackup: vi.fn(async () => ({ token: 'reset-token-1' })), factoryReset }
        });
        const wrapper = mount(ResetPage, {
            attachTo: document.body,
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await selectBackupFile(wrapper);
        await wrapper.get('input[type="password"]').setValue('pw');
        await buttonByText(wrapper, 'Verify backup').trigger('click');
        await settle(10);

        await wrapper.get('input[type="password"]').setValue('pw');
        await buttonByText(wrapper, 'Factory reset').trigger('click');
        await settle(10);
        expect(ctx.dialogService.confirm).toHaveBeenCalledTimes(1);
        expect(factoryReset).toHaveBeenCalledWith('reset-token-1', 'pw');
        expect(wrapper.text()).toContain('The configuration changed since the backup was created');
        expect(buttonByText(wrapper, 'Factory reset').attributes('disabled')).toBeDefined();

        // The failed reset consumed the token and requires a fresh verification.
        await wrapper.get('input[type="password"]').setValue('pw');
        await buttonByText(wrapper, 'Verify backup').trigger('click');
        await settle(10);
        await wrapper.get('input[type="password"]').setValue('pw');
        await buttonByText(wrapper, 'Factory reset').trigger('click');
        await settle(10);
        expect(factoryReset).toHaveBeenCalledTimes(2);
        expect(ctx.router.goToState).toHaveBeenCalledWith('factoryResetScreen');
        wrapper.unmount();
    });
});

describe('BackupPage and restore completion', () => {
    afterEach(() => {
        sessionStorage.clear();
        document.body.innerHTML = '';
        vi.restoreAllMocks();
    });

    it('reopens the import dialog at completion after re-login and clears pending state', async () => {
        saveBackupCompletion({
            kind: 'dialog',
            warnings: [{ id: 'ITEM_NOT_IMPORTED', itemId: 'VPN_PROFILE', itemName: 'A' }],
            fileName: 'my-backup.eblcfg'
        });
        const openConfigBackupImport = vi.fn(async () => undefined);
        const ctx = resetContext({
            dialogService: {
                openConfigBackupExport: vi.fn(),
                openConfigBackupImport,
                openConfigBackupExportToDrive: vi.fn()
            }
        });
        const wrapper = mount(BackupPage, {
            attachTo: document.body,
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await nextTick();
        expect(openConfigBackupImport).toHaveBeenCalledWith({
            initialStep: 3,
            warnings: [{ id: 'ITEM_NOT_IMPORTED', itemId: 'VPN_PROFILE', itemName: 'A' }],
            fileName: 'my-backup.eblcfg'
        });
        expect(sessionStorage.getItem('eblocker.backupCompletion')).toBeNull();
        wrapper.unmount();
    });

    it('ships local-license help without a license-server release hint', async () => {
        const ctx = resetContext({
            registration: {
                getRegistrationInfo: () => ({
                    localMode: true,
                    registrationState: 'OK_UNREGISTERED',
                    productInfo: { productId: 'FAMLFT', productName: 'Local', productFeatures: ['WOL'] }
                }),
                isLocalMode: () => true,
                hasProductKey: () => true,
                isEvaluationLicense: () => false,
                loadRegistrationInfo: vi.fn()
            },
            setup: { getInfo: vi.fn(async () => ({ data: { localMode: true, setupRequired: false } })) },
            developer: { state: { active: false, statusLoaded: false }, getStatus: vi.fn(async () => ({})) },
            router: { goToState: vi.fn(), setWorkflowState: vi.fn() },
            notifications: new NotificationStore()
        });
        const wrapper = mount(LicensePage, {
            attachTo: document.body,
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await settle(10);
        const help = wrapper.findComponent(HelpIcon);
        expect(help.props('template')).toBe('app/components/home/license/help-license-local.template.html');
        wrapper.unmount();
    });
});
