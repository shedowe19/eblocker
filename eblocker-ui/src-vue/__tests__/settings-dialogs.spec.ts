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
import { nextTick, ref } from 'vue';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { ApiError } from '../shared/api/http';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { USER_ROLES } from '../settings/services/parentalControl';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import { DialogController, DialogService } from '../settings/dialog';
import DialogHost from '../settings/components/DialogHost.vue';
import { settle } from './helpers';

function makeLogger() {
    return { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
}

function makeBackupMocks(overrides: Record<string, unknown> = {}) {
    return {
        exportConfig: vi.fn(async () => ({
            configBackupReference: { fileReference: 'ref-1', passwordRequired: true, signed: true },
            warnings: []
        })),
        downloadConfig: vi.fn(async () => ({ data: new Blob(['backup']), filename: 'backup.eblcfg' })),
        uploadConfig: vi.fn(async () => ({ fileReference: 'ref-1', passwordRequired: true, signed: true })),
        verifyConfig: vi.fn(async () => ({ warnings: [] })),
        importConfig: vi.fn(async () => ({ warnings: [] })),
        writeConfigToDisk: vi.fn(async () => ({ attached: true, friendlyName: 'USB' })),
        mountedPartition: vi.fn(async () => null),
        partitionStatus: vi.fn(async () => ({ attached: false })),
        ...overrides
    };
}

function makeHarnessContext(overrides: Record<string, unknown> = {}) {
    const i18n = createI18n(settingsMessages, 'en');
    const dialog = new DialogController();
    const dialogService = new DialogService(dialog);
    const notifications = new NotificationStore();
    const logger = makeLogger();
    const router = {
        current: ref({ name: 'home', params: {}, query: {}, path: '#!/home/license' }),
        goToState: vi.fn(),
        setWorkflowState: vi.fn(),
        clearWorkflow: vi.fn()
    };
    const base: Record<string, any> = {
        i18n,
        dialog,
        dialogService,
        notifications,
        logger,
        router,
        blockers: {
            getFormatList: vi.fn(() => [{ key: 'EASYLIST' }, { key: 'DOMAINS' }]),
            createBlocker: vi.fn(async (blocker: Record<string, unknown>) => ({ data: { id: 9, ...blocker } })),
            getElementHidingRules: vi.fn(async () => ({ data: ['example.org##.ad-slot'] })),
            updateElementHidingRules: vi.fn(async (rules: string[]) => ({ data: rules }))
        },
        filterService: {
            uniqueName: vi.fn(async () => undefined),
            invalidateCache: vi.fn()
        },
        configBackup: makeBackupMocks(),
        dns: {
            testDnsServer: vi.fn(async () => ({ data: { reachable: true, responseTimeMs: 1 } }))
        },
        network: {
            getDhcpLeaseTimes: vi.fn(() => ({ 600: '10 minutes', 1800: '30 minutes' })),
            setNetworkConfig: vi.fn(async (config: Record<string, unknown>) => ({ data: { ...config, rebootNecessary: false } })),
            processBackendErrors: vi.fn(() => ({}))
        },
        password: {
            enable: vi.fn(async () => ({ data: { enabled: true } })),
            disable: vi.fn(async () => ({ data: { disabled: true } }))
        },
        registration: {
            register: vi.fn(async () => ({ deviceId: 'eb-1', registrationState: 'OK' })),
            reset: vi.fn(async () => ({ data: {} }))
        },
        ssl: {
            setStatus: vi.fn(async () => ({ data: {} })),
            setRootCa: vi.fn(async () => ({ data: {} })),
            getRootCa: vi.fn(async () => ({
                data: {
                    distinguishedName: { commonName: 'eBlocker CA' },
                    notBefore: '2026-01-01',
                    notAfter: '2027-01-01',
                    fingerprintSha256: 'ABCDEF'
                }
            })),
            parseAndSave: vi.fn(async (module: Record<string, unknown>) => ({ data: { ...module, id: 3 } }))
        },
        system: {
            reboot: vi.fn(async () => ({ data: {} })),
            setCurrentProcess: vi.fn()
        },
        tor: {
            setShowWarnings: vi.fn(async () => ({ data: {} })),
            updateSelectedTorExitNodes: vi.fn(async () => ({ data: {} }))
        },
        tos: {
            getTos: vi.fn(async () => ({ licenseText: 'TOS TEXT', licenseVersion: '1.0', licenseDate: Date.parse('2026-01-01') }))
        },
        trustedApps: {
            save: vi.fn(async (module: Record<string, unknown>) => ({ data: { ...module, id: 5 } })),
            toggleAppModule: vi.fn(async () => ({ data: {} })),
            parseAndSave: vi.fn(async (module: Record<string, unknown>) => ({ data: { ...module, id: 6 } }))
        },
        update: {
            setAutoUpdateConfig: vi.fn(async (config: Record<string, unknown>) => ({ data: config }))
        },
        users: {
            getUserRoles: vi.fn(() => USER_ROLES),
            uniqueName: vi.fn(async () => undefined),
            createUserWithProfile: vi.fn(async (user: Record<string, unknown>) => ({ ...user, id: 7 })),
            updateUser: vi.fn(async (user: Record<string, unknown>) => ({ ...user, id: 7 })),
            savePin: vi.fn(async () => undefined),
            resetPin: vi.fn(async () => undefined)
        },
        vpn: {
            uploadProfileConfig: vi.fn(async () => ({
                data: {
                    requiredFiles: [{ option: 'cert', uploaded: false }],
                    options: [{ option: 'cert', label: 'Certificate' }]
                }
            })),
            uploadProfileConfigOption: vi.fn(async () => ({ data: { options: [] } })),
            getProfile: vi.fn(async (profile: Record<string, unknown>) => ({ data: profile })),
            updateProfile: vi.fn(async (profile: Record<string, unknown>) => ({ data: profile })),
            setVpnStatus: vi.fn(async () => ({ data: {} })),
            getVpnStatus: vi.fn(async () => ({ data: { up: true } }))
        }
    };
    return { ...base, ...overrides } as unknown as SettingsContext & Record<string, any>;
}

function makeDialogProps() {
    return {
        accessRestrictions: {
            module: { blacklisted: [{ id: 1, localizedName: 'Bad', active: false }], whitelisted: [], accessRestrictionType: 1 }
        },
        accessContingent: { module: { onDay: 1, fromMinutes: 0, tillMinutes: 60 } },
        accessUsage: { usageByDay: [{ day: 'MONDAY', label: 'PARENTAL_CONTROL_DAY_1', minutes: 60 }] },
        addDomainToApp: {
            appModules: [{ id: 1, name: 'App', whitelistedDomainsIps: [] }],
            selectedDomains: [{ domainIp: 'a.com' }]
        },
        analysisDetails: { details: [{ name: 'X' }], content: '<b>Content</b>' },
        blockerList: { blockerList: { name: 'List' }, formatList: [{ key: 'DOMAINS' }] },
        configBackupExport: {},
        configBackupImport: {},
        configBackupExportToDrive: {},
        confirm: { titleKey: 'ADMINCONSOLE.DIALOG.DELETE_CONFIRM.TITLE', textKey: 'ADMINCONSOLE.DIALOG.DELETE_CONFIRM.TEXT' },
        dnsServer: { entry: { server: '', orderNumber: 0 }, update: false },
        elementHidingRules: {},
        dnsRecord: { record: {}, isNotUnique: () => false, ip6FeatureEnabled: false, save: vi.fn(async () => ({ name: 'new', ipAddress: '1.2.3.4' })) },
        domainIpRange: { module: { recordedDomain: 'example.com', recordedIp: '192.168.3.10', flag: 'domain' } },
        expertConfirm: { eblockerIsDhcp: true },
        filterAdd: { module: {}, filterType: 'DOMAINS' },
        information: { titleKey: 'HELP_ICON.ICON', textKey: 'ADMINCONSOLE.TABLE.EMPTY' },
        mobileSaveConfirm: { close: vi.fn(), save: vi.fn(async () => ({ data: {} })), subject: {}, validateSubject: () => [] },
        networkContent: {
            configuration: {
                automatic: false, expertMode: true, ipAddress: '192.168.3.10', networkMask: '255.255.255.0',
                gateway: '192.168.3.1', dhcp: true, dhcpRangeFirst: '192.168.3.100', dhcpRangeLast: '192.168.3.200',
                dhcpLeaseTime: 600
            },
            dnsEnabled: true
        },
        networkMode: { config: { expertMode: true } },
        password: { enable: true, passwordRequired: false },
        pinResetConfirm: { user: { id: 1 } },
        prompt: { labelKey: 'ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_NAME', value: 'x' },
        registrationReset: {},
        setPin: { user: { id: 1, containsPin: false } },
        setUpdateTime: { config: { beginTime: new Date(2026, 0, 1, 2, 30), endTime: new Date(2026, 0, 1, 4, 30) }, updateIntervalHours: 2 },
        sslWizard: { ssl: { renew: false, certificatesReady: true, rootCertificate: {} }, caOptions: {} },
        tasksConfig: { config: { columns: { NAME: true } }, headers: [{ _tasksViewKey: 'NAME', label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.NAME' }] },
        torActivation: { showWarnings: true },
        torCountries: { countryList: [{ code: 'de', name: 'Germany' }, { code: 'fr', name: 'France' }], selectedList: [] },
        trustedAppAdd: { module: { name: '', domainsIps: '', localizedDescription: '' } },
        trustedDomainAddEdit: { module: { label: '', domainsText: '' } },
        updateLicense: {},
        updateStartConfirm: {},
        userAdd: { user: { name: '', userRole: 'PARENT' } },
        userAddDevice: { user: { id: 1 }, devices: [{ id: 2, name: 'Laptop', ipAddresses: ['10.0.0.2'] }] },
        userRoleEdit: { user: { id: 1, name: 'Kid', userRole: 'CHILD', birthday: Date.now() } },
        vpnEdit: { dialog: {}, isProfileNew: true, profile: { id: 1, name: 'VPN', loginCredentials: {} }, parsedOptions: null },
        vpnTest: { profile: { id: 1, name: 'VPN' } }
    } as Record<string, Record<string, any>>;
}

interface DialogOutcome {
    ok: boolean;
    value?: any;
    reason?: any;
}

async function openDialog(kind: string, props: Record<string, any>, overrides: Record<string, unknown> = {}) {
    const ctx = makeHarnessContext(overrides);
    const wrapper = mount(DialogHost, {
        attachTo: document.body,
        global: { provide: { [settingsContextKey]: ctx } }
    });
    const promise = ctx.dialog.open(kind, props);
    const result: Promise<DialogOutcome> = promise.then(
        (value: unknown) => ({ ok: true, value }),
        (reason: unknown) => ({ ok: false, reason })
    );
    await nextTick();
    await nextTick();
    return { ctx, wrapper, result };
}

function findButton(wrapper: VueWrapper, text: string) {
    const button = wrapper.findAll('button, a').find((candidate) => candidate.text().trim() === text);
    if (!button) {
        throw new Error('Button not found: ' + text + ' in ' + wrapper.text());
    }
    return button;
}

function primaryButton(wrapper: VueWrapper) {
    return wrapper.get('.settings-dialog-actions .eb-button-primary');
}

describe('Settings dialogs', () => {
    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
        document.body.innerHTML = '';
    });

    it('renders every registered dialog kind through DialogHost', async () => {
        const dialogProps = makeDialogProps();
        for (const kind of Object.keys(dialogProps)) {
            const { ctx, wrapper, result } = await openDialog(kind, dialogProps[kind]);
            expect(wrapper.find('.settings-dialog').exists(), kind).toBe(true);
            ctx.dialog.cancelAll();
            const outcome = await result;
            expect(outcome.ok, kind).toBe(false);
            wrapper.unmount();
        }
    });

    it('DialogFrame handles escape, backdrop click, focus trap and focus restoration', async () => {
        const trigger = document.createElement('button');
        document.body.appendChild(trigger);
        trigger.focus();
        const { wrapper, result } = await openDialog('confirm', {
            titleKey: 'ADMINCONSOLE.DIALOG.DELETE_CONFIRM.TITLE',
            textKey: 'ADMINCONSOLE.DIALOG.DELETE_CONFIRM.TEXT'
        });
        await nextTick();
        const dialog = wrapper.find('.settings-dialog');
        expect(dialog.attributes('role')).toBe('dialog');
        expect(dialog.attributes('aria-modal')).toBe('true');
        expect(document.activeElement).toBe(wrapper.find('.settings-dialog button').element);
        window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        await nextTick();
        const outcome = await result;
        expect(outcome.ok).toBe(false);
        expect(outcome.reason).toBe('cancel');
        wrapper.unmount();
        expect(document.activeElement).toBe(trigger);
        trigger.remove();

        const backdrop = await openDialog('confirm', { titleText: 'Title', textText: 'Text' });
        await backdrop.wrapper.get('.settings-dialog-backdrop').trigger('click');
        expect((await backdrop.result).ok).toBe(false);
        backdrop.wrapper.unmount();
    });

    it('ConfirmDialog resolves on OK, cancels on cancel and renders additional texts', async () => {
        const dialog = await openDialog('confirm', {
            titleText: 'Custom Title',
            textKey: 'ADMINCONSOLE.DIALOG.DELETE_CONFIRM.TEXT',
            additionalTextKey: 'ADMINCONSOLE.DIALOG.DELETE_EVENTS_CONFIRM.TEXT.ALL',
            moreAdditionalTextKey: 'ADMINCONSOLE.DIALOG.DELETE_EVENTS_CONFIRM.TEXT.WEEK',
            okKey: 'ADMINCONSOLE.DIALOG.DELETE_CONFIRM.ACTION.OK',
            cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_CONFIRM.ACTION.CANCEL',
            danger: true,
            textParams: {}
        });
        expect(dialog.wrapper.find('.settings-dialog-title').text()).toBe('Custom Title');
        expect(dialog.wrapper.text()).toContain('Are you sure you want to remove all events?');
        expect(dialog.wrapper.text()).toContain('Are you sure you want to remove all events older than one week?');
        expect(dialog.wrapper.find('button[type="submit"]').classes()).toContain('eb-button-danger');
        await dialog.wrapper.get('form').trigger('submit');
        expect(await dialog.result).toEqual({ ok: true, value: true });
        dialog.wrapper.unmount();

        const hiddenCancel = await openDialog('confirm', { titleText: 'X', textText: 'Y', hideCancel: true });
        expect(hiddenCancel.wrapper.findAll('button')).toHaveLength(1);
        await hiddenCancel.wrapper.get('form').trigger('submit');
        expect((await hiddenCancel.result).ok).toBe(true);
        hiddenCancel.wrapper.unmount();
    });

    it('InformationDialog renders single, additional and list texts and resolves', async () => {
        const dialog = await openDialog('information', {
            titleKey: 'ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TITLE',
            textKey: 'ADMINCONSOLE.DIALOG.DELETE_EVENTS_CONFIRM.TEXT.ALL',
            additionalTextKey: 'ADMINCONSOLE.DIALOG.DELETE_EVENTS_CONFIRM.TEXT.WEEK',
            okKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.ACTION.RESET_DEFAULT'
        });
        expect(dialog.wrapper.text()).toContain('Are you sure you want to remove all events?');
        expect(dialog.wrapper.text()).toContain('Are you sure you want to remove all events older than one week?');
        expect(dialog.wrapper.find('button[type="submit"]').text()).toBe('Reset to default');
        await dialog.wrapper.get('form').trigger('submit');
        expect(await dialog.result).toEqual({ ok: true, value: true });
        dialog.wrapper.unmount();

        const listDialog = await openDialog('information', {
            titleText: 'List',
            textKeys: ['ADMINCONSOLE.TABLE.EMPTY', 'HELP_ICON.TAB.OVERVIEW', 'ADMINCONSOLE.TABLE.SEARCH_LABEL']
        });
        expect(listDialog.wrapper.findAll('.settings-dialog-content p').length).toBeGreaterThanOrEqual(1);
        listDialog.ctx.dialog.cancelAll();
        expect((await listDialog.result).ok).toBe(false);
        listDialog.wrapper.unmount();
    });

    it('PromptDialog validates input, runs uniqueCheck/okAction and resolves the value', async () => {
        const uniqueCheck = vi.fn(async () => undefined);
        const okAction = vi.fn(async () => undefined);
        const dialog = await openDialog('prompt', {
            labelKey: 'ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_NAME',
            value: 'old', maxLength: 5, required: true, uniqueCheck, okAction
        });
        const input = dialog.wrapper.get('input');
        await input.setValue('');
        await dialog.wrapper.get('form').trigger('submit');
        expect(dialog.wrapper.text()).toContain('Input is required.');
        await input.setValue('toolong');
        await dialog.wrapper.get('form').trigger('submit');
        expect(dialog.wrapper.text()).toContain('Input is too long.');
        await input.setValue('ok');
        uniqueCheck.mockRejectedValueOnce(new Error('taken'));
        await dialog.wrapper.get('form').trigger('submit');
        await settle(5);
        expect(dialog.wrapper.text()).toContain('Input has already been used.');
        uniqueCheck.mockResolvedValueOnce(undefined);
        await dialog.wrapper.get('form').trigger('submit');
        await settle(5);
        expect(okAction).toHaveBeenCalledWith('ok');
        expect((await dialog.result).value).toBe('ok');
        dialog.wrapper.unmount();

        const invalidFormat = await openDialog('prompt', {
            labelKey: 'ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_NAME',
            value: 'edit',
            inputType: 'select',
            options: [{ labelKey: 'ADMINCONSOLE.TABLE.ACTION.EDIT', value: 'edit' }],
            uniqueCheck: vi.fn(async () => { throw 'invalid-format'; })
        });
        expect(invalidFormat.wrapper.find('select').exists()).toBe(true);
        await invalidFormat.wrapper.get('form').trigger('submit');
        await settle(5);
        expect(invalidFormat.wrapper.text()).toContain('Invalid format.');
        invalidFormat.ctx.dialog.cancelAll();
        await invalidFormat.result;
        invalidFormat.wrapper.unmount();

        const okFails = await openDialog('prompt', {
            labelKey: 'ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_NAME',
            value: 'edit',
            okAction: vi.fn(async () => { throw new Error('bad'); })
        });
        await okFails.wrapper.get('form').trigger('submit');
        await settle(5);
        expect(okFails.ctx.dialog.entries).toHaveLength(1);
        expect(okFails.wrapper.text()).toContain('The change could not be saved.');
        expect(okFails.ctx.logger.error).toHaveBeenCalledWith('okAction failed ', expect.any(Error));
        okFails.ctx.dialog.cancelAll();
        await okFails.result;
        okFails.wrapper.unmount();

        const okConflict = await openDialog('prompt', {
            labelKey: 'ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_NAME',
            value: 'edit',
            okAction: vi.fn(async () => { throw new ApiError(409, 'Conflict', 'Duplicate'); })
        });
        await okConflict.wrapper.get('form').trigger('submit');
        await settle(5);
        expect(okConflict.wrapper.text()).toContain('Input has already been used.');
        okConflict.ctx.dialog.cancelAll();
        await okConflict.result;
        okConflict.wrapper.unmount();

        const short = await openDialog('prompt', {
            labelKey: 'ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_NAME',
            value: 'ab', minLength: 4
        });
        await short.wrapper.get('form').trigger('submit');
        expect(short.wrapper.text()).toContain('at least 4 characters');
        short.ctx.dialog.cancelAll();
        await short.result;
        short.wrapper.unmount();

        const customPrompt = await openDialog('prompt', {
            labelText: 'Label', value: 'x', required: true, errorKey: 'ADMINCONSOLE.DIALOG.EDIT.ERROR.INVALID_FORMAT'
        });
        expect(customPrompt.wrapper.text()).toContain('Label');
        await customPrompt.wrapper.get('form').trigger('submit');
        expect(customPrompt.wrapper.text()).toContain('Invalid format.');
        customPrompt.ctx.dialog.cancelAll();
        await customPrompt.result;
        customPrompt.wrapper.unmount();
    });

    it('PasswordDialog validates and changes a password with quality feedback and backend errors', async () => {
        const dialog = await openDialog('password', { enable: true, passwordRequired: false }, {
            password: {
                enable: vi.fn()
                    .mockRejectedValueOnce(new Error('server'))
                    .mockRejectedValueOnce('passwordInvalid')
                    .mockResolvedValueOnce({ data: { ok: true } }),
                disable: vi.fn(async () => ({ data: { ok: true } }))
            }
        });
        const inputs = dialog.wrapper.findAll('input[type="password"]');
        expect(inputs).toHaveLength(2);
        await dialog.wrapper.get('form').trigger('submit');
        expect(dialog.wrapper.text()).toContain('Enter new password');
        await inputs[0].setValue('Abcdef1234!xy');
        expect(dialog.wrapper.text()).toContain('Strong');
        await inputs[1].setValue('other');
        await dialog.wrapper.get('form').trigger('submit');
        expect(dialog.wrapper.text()).toContain('Passwords do not match.');
        await inputs[1].setValue('Abcdef1234!xy');
        await dialog.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(dialog.wrapper.text()).toContain('Administrator password cannot be enabled.');
        await dialog.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(dialog.wrapper.text()).toContain('Current password is invalid.');
        await dialog.wrapper.get('form').trigger('submit');
        await settle(10);
        expect((await dialog.result).ok).toBe(true);
        dialog.wrapper.unmount();

        const change = await openDialog('password', { enable: true, passwordRequired: true });
        await change.wrapper.get('form').trigger('submit');
        expect(change.wrapper.text()).toContain('Current administrator password is mandatory.');
        expect(change.wrapper.findAll('input[type="password"]')).toHaveLength(3);
        change.ctx.dialog.cancelAll();
        await change.result;
        change.wrapper.unmount();

        const remove = await openDialog('password', { enable: false, passwordRequired: true });
        expect(remove.wrapper.text()).toContain('Remove administrator password');
        remove.ctx.dialog.cancelAll();
        await remove.result;
        remove.wrapper.unmount();
    });

    it('UserAddDialog, UserRoleDialog, UserAddDeviceDialog, SetPinDialog and PinResetConfirmDialog work', async () => {
        const add = await openDialog('userAdd', { user: { name: '', userRole: 'PARENT' } });
        await add.wrapper.get('form').trigger('submit');
        expect(add.wrapper.text()).toContain('The name is required');
        await add.wrapper.get('input[type="text"]').setValue('Alice');
        await add.wrapper.get('select').setValue('CHILD');
        expect(add.wrapper.find('input[type="date"]').exists()).toBe(true);
        await add.wrapper.get('form').trigger('submit');
        await settle(10);
        expect((await add.result).ok).toBe(true);
        expect(add.ctx.users.createUserWithProfile).toHaveBeenCalled();
        add.wrapper.unmount();

        const uniqueFail = await openDialog('userAdd', { user: { name: 'Taken', userRole: 'PARENT' } });
        vi.mocked(uniqueFail.ctx.users.uniqueName).mockRejectedValueOnce(new Error('exists'));
        await uniqueFail.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(uniqueFail.wrapper.text()).toContain('The name is not unique');
        uniqueFail.ctx.dialog.cancelAll();
        await uniqueFail.result;
        uniqueFail.wrapper.unmount();

        const role = await openDialog('userRoleEdit', { user: { id: 1, name: 'Kid', userRole: 'CHILD', birthday: Date.now() } });
        await role.wrapper.get('select').setValue('PARENT');
        expect(role.wrapper.find('input[type="date"]').exists()).toBe(false);
        await role.wrapper.get('form').trigger('submit');
        await settle(10);
        expect((await role.result).ok).toBe(true);
        role.wrapper.unmount();

        const addDevice = await openDialog('userAddDevice', {
            user: { id: 1 },
            devices: [{ id: 2, name: 'Laptop', ipAddresses: ['10.0.0.2'] }, { id: 3, name: 'Phone', hardwareAddress: 'aa:bb' }]
        });
        expect(primaryButton(addDevice.wrapper).attributes('disabled')).toBeDefined();
        await addDevice.wrapper.get('input[type="checkbox"]').setValue(true);
        await primaryButton(addDevice.wrapper).trigger('click');
        const addDeviceResult = await addDevice.result;
        expect(addDeviceResult.ok).toBe(true);
        expect(addDeviceResult.value).toEqual([{ id: 2, name: 'Laptop', ipAddresses: ['10.0.0.2'] }]);
        addDevice.wrapper.unmount();

        const addDeviceEmpty = await openDialog('userAddDevice', {
            user: { id: 1 },
            devices: [{ id: 2, name: 'Laptop', ipAddresses: ['10.0.0.2'] }]
        });
        await addDeviceEmpty.wrapper.get('input[type="search"]').setValue('nomatch');
        expect(addDeviceEmpty.wrapper.text()).toContain('No devices available');
        addDeviceEmpty.ctx.dialog.cancelAll();
        await addDeviceEmpty.result;
        addDeviceEmpty.wrapper.unmount();

        const setPin = await openDialog('setPin', { user: { id: 1, containsPin: false } });
        await setPin.wrapper.get('form').trigger('submit');
        expect(setPin.wrapper.text()).toContain('Please enter a PIN.');
        await setPin.wrapper.get('input[type="password"]').setValue('12345');
        await setPin.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(setPin.ctx.users.savePin).toHaveBeenCalled();
        expect((await setPin.result).ok).toBe(true);
        setPin.wrapper.unmount();

        const setPinReset = await openDialog('setPin', { user: { id: 1, containsPin: true } });
        const resetButton = findButton(setPinReset.wrapper, 'Remove PIN');
        await resetButton.trigger('click');
        expect(setPinReset.wrapper.text()).toContain('Do you want to remove the PIN?');
        await findButton(setPinReset.wrapper, 'OK').trigger('click');
        await settle(10);
        expect(setPinReset.ctx.users.resetPin).toHaveBeenCalledWith(1);
        expect((await setPinReset.result).value).toBe('PIN_RESET');
        setPinReset.wrapper.unmount();

        const pinConfirm = await openDialog('pinResetConfirm', { user: { id: 1 } });
        await pinConfirm.wrapper.get('form').trigger('submit');
        await settle(10);
        const pinResult = await pinConfirm.result;
        expect(pinResult.ok).toBe(true);
        expect(pinResult.value).toBe('PIN_RESET');
        pinConfirm.wrapper.unmount();
    });

    it('AccessRestrictionsDialog, AccessContingentDialog and AccessUsageDialog validate and save', async () => {
        const restrictions = await openDialog('accessRestrictions', {
            module: {
                blacklisted: [{ id: 1, localizedName: 'Bad', active: false }],
                whitelisted: [{ id: 2, localizedName: 'Good', active: false }],
                accessRestrictionType: 1
            }
        });
        await restrictions.wrapper.get('form').trigger('submit');
        const restrictionsResult = await restrictions.result;
        expect(restrictionsResult.ok).toBe(true);
        restrictions.wrapper.unmount();

        const restrictions2 = await openDialog('accessRestrictions', {
            module: {
                blacklisted: [{ id: 1, localizedName: 'Bad', active: true }],
                whitelisted: [{ id: 2, localizedName: 'Good', active: true }],
                accessRestrictionType: 1
            }
        });
        await restrictions2.wrapper.get('form').trigger('submit');
        const result2 = await restrictions2.result;
        expect(result2.ok).toBe(true);
        restrictions2.wrapper.unmount();

        const contingentInvalid = await openDialog('accessContingent', {
            module: { onDay: 1, fromMinutes: 120, tillMinutes: 60, isNew: false }
        });
        expect(contingentInvalid.wrapper.text()).toContain('Invalid timeslot.');
        await contingentInvalid.wrapper.get('form').trigger('submit');
        expect(contingentInvalid.ctx.dialog.entries).toHaveLength(1);
        await contingentInvalid.wrapper.find('#contingent-from').setValue('01:00');
        await contingentInvalid.wrapper.find('#contingent-till').setValue('02:00');
        await contingentInvalid.wrapper.get('form').trigger('submit');
        const cResult = await contingentInvalid.result;
        expect(cResult.ok).toBe(true);
        expect(cResult.value.fromMinutes).toBe(60);
        expect(cResult.value.tillMinutes).toBe(120);
        contingentInvalid.wrapper.unmount();


        const usageByDay = [{ day: 'MONDAY', label: 'PARENTAL_CONTROL_DAY_1', minutes: 125 }];
        const usage = await openDialog('accessUsage', { usageByDay });
        const selects = usage.wrapper.findAll('select');
        await selects[0].setValue('24');
        await usage.wrapper.get('form').trigger('submit');
        expect((await usage.result).ok).toBe(true);
        expect(usageByDay[0].minutes).toBe(1440);
        usage.wrapper.unmount();
    });

    it('DnsServerDialog and DnsRecordDialog validate and save records', async () => {
        const server = await openDialog('dnsServer', { entry: { server: '', orderNumber: 0 }, update: false });
        await server.wrapper.get('form').trigger('submit');
        expect(server.wrapper.find('.settings-field-error').exists()).toBe(true);
        await server.wrapper.findAll('input')[0].setValue('9.9.9.9');
        await server.wrapper.findAll('input')[1].setValue('2');
        await server.wrapper.get('form').trigger('submit');
        const serverResult = await server.result;
        expect(serverResult).toEqual({ ok: true, value: { server: '9.9.9.9', orderNumber: 2 } });
        expect(server.ctx.dns.testDnsServer).toHaveBeenCalledWith('9.9.9.9');
        server.wrapper.unmount();

        const save = vi.fn(async () => ({ name: 'local', ipAddress: '192.168.3.10' }));
        const record = await openDialog('dnsRecord', {
            record: {}, isNotUnique: (name: string) => name === 'existing',
            ip6FeatureEnabled: true, save
        });
        await record.wrapper.get('form').trigger('submit');
        expect(record.wrapper.text()).toContain('Server name is required.');
        await record.wrapper.findAll('input')[0].setValue('existing');
        await record.wrapper.findAll('input')[1].setValue('192.168.3.10');
        await record.wrapper.get('form').trigger('submit');
        expect(record.wrapper.text()).toContain('Server name already used.');
        await record.wrapper.findAll('input')[0].setValue('fresh');
        await record.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(save).toHaveBeenCalled();
        expect((await record.result).ok).toBe(true);
        record.wrapper.unmount();
    });

    it('DnsServerDialog accepts IPv4 and IPv6 addresses and rejects invalid entries', async () => {
        const dialog = await openDialog('dnsServer', { entry: { server: '', orderNumber: 0 }, update: false });
        expect(dialog.wrapper.findAll('input')[0].attributes('maxlength')).toBe('39');
        for (const invalid of ['999.1.1.1', 'invalid', '2001:4860:4860::zzzz', '2001:4860:4860:0000:0000:0000:0000:88888']) {
            await dialog.wrapper.findAll('input')[0].setValue(invalid);
            await dialog.wrapper.findAll('input')[1].setValue('1');
            await dialog.wrapper.get('form').trigger('submit');
            expect(dialog.wrapper.find('.settings-field-error').exists(), invalid).toBe(true);
            expect(dialog.ctx.dialog.entries).toHaveLength(1);
        }
        await dialog.wrapper.findAll('input')[0].setValue(' 2001:4860:4860::8888 ');
        await dialog.wrapper.findAll('input')[1].setValue('2');
        await dialog.wrapper.get('form').trigger('submit');
        expect(await dialog.result).toEqual({ ok: true, value: { server: '2001:4860:4860::8888', orderNumber: 2 } });
        dialog.wrapper.unmount();

        const full = await openDialog('dnsServer', {
            entry: { server: '2001:4860:4860:0000:0000:0000:0000:8888', orderNumber: 3 },
            update: true
        });
        await full.wrapper.findAll('input')[1].setValue('3');
        await full.wrapper.get('form').trigger('submit');
        expect(await full.result).toEqual({
            ok: true,
            value: { server: '2001:4860:4860:0000:0000:0000:0000:8888', orderNumber: 3 }
        });
        full.wrapper.unmount();
    });

    it('DnsServerDialog warns when the server does not answer and saves after confirmation', async () => {
        const testDnsServer = vi.fn(async () => ({ data: { reachable: false, responseTimeMs: 150, error: 'timeout' } }));
        const dialog = await openDialog('dnsServer', { entry: { server: '', orderNumber: 0 }, update: false }, {
            dns: { testDnsServer }
        });
        await dialog.wrapper.findAll('input')[0].setValue('192.168.3.99');
        await dialog.wrapper.findAll('input')[1].setValue('1');
        await dialog.wrapper.get('form').trigger('submit');
        await settle(10);

        expect(dialog.ctx.dialog.entries).toHaveLength(1);
        expect(dialog.wrapper.find('.settings-warning-text').text()).toContain('did not respond');
        expect(dialog.wrapper.get('button[type="submit"]').text()).toContain('Save anyway');
        expect(testDnsServer).toHaveBeenCalledTimes(1);

        await dialog.wrapper.findAll('input')[0].setValue('192.168.3.100');
        await nextTick();
        expect(dialog.wrapper.find('.settings-warning-text').exists()).toBe(false);
        expect(dialog.wrapper.get('button[type="submit"]').text()).toContain('Save');

        await dialog.wrapper.findAll('input')[0].setValue('192.168.3.99');
        await dialog.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(dialog.ctx.dialog.entries).toHaveLength(1);
        expect(dialog.wrapper.get('button[type="submit"]').text()).toContain('Save anyway');
        await dialog.wrapper.get('form').trigger('submit');
        expect(await dialog.result).toEqual({ ok: true, value: { server: '192.168.3.99', orderNumber: 1 } });
        dialog.wrapper.unmount();
    });

    it('DnsServerDialog validates DoT, DoH and DNSSEC server entries and skips UDP probes for encrypted endpoints', async () => {
        const dot = await openDialog('dnsServer', {
            entry: { server: '', orderNumber: 0 }, update: false, transport: 'dot'
        });
        expect(dot.wrapper.findAll('input')[0].attributes('maxlength')).toBe('320');
        expect(dot.wrapper.text()).toContain('Server IP or hostname (DoH: HTTPS URL) | TLS certificate name (optional for hostname)');
        expect(dot.wrapper.text()).toContain('9.9.9.9|dns.quad9.net');
        for (const invalid of ['9.9.9.9', '9.9.9.9|bad name', 'bad_host|dns.quad9.net', 'bad_host', '999.9.9.9|dns.quad9.net', '9.9.9.9|dns..quad9.net', '2620:fe::fe::1|dns.quad9.net']) {
            await dot.wrapper.findAll('input')[0].setValue(invalid);
            await dot.wrapper.findAll('input')[1].setValue('1');
            await dot.wrapper.get('form').trigger('submit');
            expect(dot.wrapper.find('.settings-field-error').exists(), invalid).toBe(true);
            expect(dot.ctx.dialog.entries).toHaveLength(1);
        }
        await dot.wrapper.findAll('input')[0].setValue(' 2620:fe::fe|dns.quad9.net ');
        await dot.wrapper.findAll('input')[1].setValue('2');
        await dot.wrapper.get('form').trigger('submit');
        expect(await dot.result).toEqual({ ok: true, value: { server: '2620:fe::fe|dns.quad9.net', orderNumber: 2 } });
        expect(dot.ctx.dns.testDnsServer).not.toHaveBeenCalled();
        dot.wrapper.unmount();

        const dotHostname = await openDialog('dnsServer', {
            entry: { server: '', orderNumber: 0 }, update: false, transport: 'dot'
        });
        await dotHostname.wrapper.findAll('input')[0].setValue(' suinku6xnj.dns.controld.com|dns.controld.com ');
        await dotHostname.wrapper.findAll('input')[1].setValue('1');
        await dotHostname.wrapper.get('form').trigger('submit');
        expect(await dotHostname.result).toEqual({
            ok: true,
            value: { server: 'suinku6xnj.dns.controld.com|dns.controld.com', orderNumber: 1 }
        });
        expect(dotHostname.ctx.dns.testDnsServer).not.toHaveBeenCalled();
        dotHostname.wrapper.unmount();

        const dotHostnameOnly = await openDialog('dnsServer', {
            entry: { server: '', orderNumber: 0 }, update: false, transport: 'dot'
        });
        await dotHostnameOnly.wrapper.findAll('input')[0].setValue('dot.example.test');
        await dotHostnameOnly.wrapper.findAll('input')[1].setValue('1');
        await dotHostnameOnly.wrapper.get('form').trigger('submit');
        expect(await dotHostnameOnly.result).toEqual({
            ok: true,
            value: { server: 'dot.example.test', orderNumber: 1 }
        });
        dotHostnameOnly.wrapper.unmount();

        const doh = await openDialog('dnsServer', {
            entry: { server: '', orderNumber: 0 }, update: false, transport: 'doh'
        });
        expect(doh.wrapper.text()).toContain('https://dns.quad9.net/dns-query|dns.quad9.net');
        for (const invalid of [
            'https://9.9.9.9/dns-query',
            'https://bad_host/dns-query|dns.quad9.net',
            'https://bad_host/dns-query',
            'https://999.9.9.9/dns-query|dns.quad9.net',
            'http://9.9.9.9/dns-query|dns.quad9.net',
            'https://9.9.9.9:443/dns-query|dns.quad9.net',
            'https://9.9.9.9/other|dns.quad9.net',
            'https://dns.quad9.net/other|dns.quad9.net',
            'https://9.9.9.9/dns-query?x=1|dns.quad9.net',
            'https://[2620:fe::fe]/dns-query|bad name',
            'https://dns.quad9.net/dns-query|bad name'
        ]) {
            await doh.wrapper.findAll('input')[0].setValue(invalid);
            await doh.wrapper.findAll('input')[1].setValue('1');
            await doh.wrapper.get('form').trigger('submit');
            expect(doh.wrapper.find('.settings-field-error').exists(), invalid).toBe(true);
            expect(doh.ctx.dialog.entries).toHaveLength(1);
        }
        await doh.wrapper.findAll('input')[0].setValue('https://[2620:fe::fe]/dns-query|dns.quad9.net');
        await doh.wrapper.findAll('input')[1].setValue('2');
        await doh.wrapper.get('form').trigger('submit');
        expect(await doh.result).toEqual({
            ok: true,
            value: { server: 'https://[2620:fe::fe]/dns-query|dns.quad9.net', orderNumber: 2 }
        });
        expect(doh.ctx.dns.testDnsServer).not.toHaveBeenCalled();
        doh.wrapper.unmount();

        const dohHostname = await openDialog('dnsServer', {
            entry: { server: '', orderNumber: 0 }, update: false, transport: 'doh'
        });
        await dohHostname.wrapper.findAll('input')[0].setValue('https://dns.quad9.net/dns-query|dns.quad9.net');
        await dohHostname.wrapper.findAll('input')[1].setValue('1');
        await dohHostname.wrapper.get('form').trigger('submit');
        expect(await dohHostname.result).toEqual({
            ok: true,
            value: { server: 'https://dns.quad9.net/dns-query|dns.quad9.net', orderNumber: 1 }
        });
        dohHostname.wrapper.unmount();

        const dohHostnameOnly = await openDialog('dnsServer', {
            entry: { server: '', orderNumber: 0 }, update: false, transport: 'doh'
        });
        await dohHostnameOnly.wrapper.findAll('input')[0].setValue('https://dns.quad9.net/dns-query');
        await dohHostnameOnly.wrapper.findAll('input')[1].setValue('1');
        await dohHostnameOnly.wrapper.get('form').trigger('submit');
        expect(await dohHostnameOnly.result).toEqual({
            ok: true,
            value: { server: 'https://dns.quad9.net/dns-query', orderNumber: 1 }
        });
        dohHostnameOnly.wrapper.unmount();

        const plain = await openDialog('dnsServer', {
            entry: { server: '', orderNumber: 0 }, update: false, transport: 'plain'
        });
        expect(plain.wrapper.findAll('input')[0].attributes('maxlength')).toBe('45');
        expect(plain.wrapper.text()).toContain('9.9.9.9 / 2620:fe::fe');
        for (const invalid of ['999.1.1.1', '2001:4860:4860::zzzz', '2001:4860:4860:0:0:0:0:0:0', '009.9.9.9']) {
            await plain.wrapper.findAll('input')[0].setValue(invalid);
            await plain.wrapper.findAll('input')[1].setValue('1');
            await plain.wrapper.get('form').trigger('submit');
            expect(plain.wrapper.find('.settings-field-error').exists(), invalid).toBe(true);
            expect(plain.ctx.dialog.entries).toHaveLength(1);
        }
        await plain.wrapper.findAll('input')[0].setValue('2620:fe::fe');
        await plain.wrapper.findAll('input')[1].setValue('2');
        await plain.wrapper.get('form').trigger('submit');
        expect(await plain.result).toEqual({ ok: true, value: { server: '2620:fe::fe', orderNumber: 2 } });
        expect(plain.ctx.dns.testDnsServer).not.toHaveBeenCalled();
        plain.wrapper.unmount();
    });

    it('TorCountriesDialog, TasksConfigDialog and MobileSaveConfirmDialog handle selection and validation', async () => {
        const tor = await openDialog('torCountries', {
            countryList: [{ code: 'de', name: 'Germany' }, { code: 'fr', name: 'France' }],
            selectedList: ['de']
        });
        expect(tor.wrapper.findAll('input[type="checkbox"]')).toHaveLength(1);
        await tor.wrapper.get('input[type="search"]').setValue('nomatch');
        expect(tor.wrapper.text()).toContain('No more Tor exit nodes are available.');
        await tor.wrapper.get('input[type="search"]').setValue('France');
        await tor.wrapper.get('input[type="checkbox"]').setValue(true);
        await tor.wrapper.get('form').trigger('submit');
        await settle(5);
        expect(tor.ctx.tor.updateSelectedTorExitNodes).toHaveBeenCalledWith(['de', 'fr']);
        expect((await tor.result).value).toEqual(['de', 'fr']);
        tor.wrapper.unmount();

        const tasks = await openDialog('tasksConfig', {
            config: { columns: { NAME: true, STATUS: false } },
            headers: [
                { _tasksViewKey: 'NAME', label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.NAME' },
                { _tasksViewKey: 'STATUS', label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.STATUS' }
            ]
        });
        const checks = tasks.wrapper.findAll('input[type="checkbox"]');
        await checks[0].setValue(false);
        await checks[1].setValue(true);
        await tasks.wrapper.get('form').trigger('submit');
        const taskResult = await tasks.result;
        expect(taskResult.ok).toBe(true);
        expect(taskResult.value.columns).toMatchObject({ NAME: false, STATUS: true });
        tasks.wrapper.unmount();

        let validationErrors = ['ADMINCONSOLE.VPN_HOME_WIZARD.STEP_SET_IP.ERROR.HOST_REQUIRED'];
        const saveStub = vi.fn(async () => ({ data: {} }));
        const closeStub = vi.fn(async () => undefined);
        const mobile = await openDialog('mobileSaveConfirm', {
            close: closeStub,
            save: saveStub,
            subject: { host: 'example.org' },
            validateSubject: () => validationErrors
        });
        await primaryButton(mobile.wrapper).trigger('click');
        expect(mobile.wrapper.text()).toContain('Saving is not possible');
        validationErrors = [];
        await primaryButton(mobile.wrapper).trigger('click');
        await settle(10);
        expect(saveStub).toHaveBeenCalledWith({ host: 'example.org' });
        expect(closeStub).toHaveBeenCalled();
        expect((await mobile.result).ok).toBe(true);
        mobile.wrapper.unmount();

        const mobileNo = await openDialog('mobileSaveConfirm', {
            close: vi.fn(async () => undefined), save: vi.fn(), subject: { host: 'x' }, validateSubject: () => []
        });
        const buttons = mobileNo.wrapper.findAll('.settings-dialog-actions button');
        await buttons[1].trigger('click');
        await settle(10);
        expect((await mobileNo.result).ok).toBe(true);
        mobileNo.wrapper.unmount();
    });

    it('FilterAddDialog and BlockerListDialog validate and save custom lists', async () => {
        const filter = await openDialog('filterAdd', { module: {}, filterType: 'blacklist' });
        await filter.wrapper.get('form').trigger('submit');
        expect(filter.wrapper.text()).toContain('The name is required');
        await filter.wrapper.findAll('input[type="text"]')[0].setValue('My List');
        await filter.wrapper.findAll('input[type="text"]')[1].setValue('Desc');
        await filter.wrapper.get('form').trigger('submit');
        expect(filter.wrapper.text()).toContain('Domain required');
        await filter.wrapper.get('textarea').setValue('a.com\nb.com');
        await filter.wrapper.get('form').trigger('submit');
        await settle(10);
        const filterResult = await filter.result;
        expect(filterResult.ok).toBe(true);
        expect(filter.ctx.blockers.createBlocker).toHaveBeenCalledWith(expect.objectContaining({
            category: 'PARENTAL_CONTROL', filterType: 'blacklist', content: 'a.com\nb.com', format: 'DOMAINS'
        }));
        filter.wrapper.unmount();

        const filterDownload = await openDialog('filterAdd', { module: {}, filterType: 'whitelist' });
        await filterDownload.wrapper.findAll('input[type="radio"]')[1].setValue(true);
        await filterDownload.wrapper.findAll('input[type="text"]')[0].setValue('Download List');
        await filterDownload.wrapper.get('form').trigger('submit');
        expect(filterDownload.wrapper.text()).toContain('URL is required');
        await filterDownload.wrapper.get('input[type="url"]').setValue('https://example.org/list.txt');
        await filterDownload.wrapper.get('form').trigger('submit');
        await settle(10);
        expect((await filterDownload.result).ok).toBe(true);
        filterDownload.wrapper.unmount();

        const uniqueReject = vi.fn(async () => { throw new ApiError(409, 'Conflict', 'Duplicate'); });
        const duplicateFilter = await openDialog('filterAdd', { module: {}, filterType: 'blacklist' }, {
            filterService: { uniqueName: uniqueReject, invalidateCache: vi.fn() }
        });
        await duplicateFilter.wrapper.findAll('input[type="text"]')[0].setValue('Existing List');
        await duplicateFilter.wrapper.get('textarea').setValue('a.com');
        await duplicateFilter.wrapper.get('form').trigger('submit');
        await settle(5);
        expect(duplicateFilter.wrapper.text()).toContain('The name is not unique');
        expect(uniqueReject).toHaveBeenCalledWith('Existing List', undefined, 'blacklist');
        expect(duplicateFilter.ctx.blockers.createBlocker).not.toHaveBeenCalled();
        duplicateFilter.ctx.dialog.cancelAll();
        await duplicateFilter.result;
        duplicateFilter.wrapper.unmount();

        const okAction = vi.fn(async (list: Record<string, any>) => ({ ...list, saved: true }));
        const blockerProps = {
            blockerList: { name: 'Old', content: 'a.com', format: 'DOMAINS' },
            formatList: [{ key: 'DOMAINS' }, { key: 'EASYLIST' }],
            edit: true,
            okAction,
            blockerName: 'custom'
        };
        const blocker = await openDialog('blockerList', blockerProps);
        await blocker.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(okAction).toHaveBeenCalled();
        expect((await blocker.result).value.saved).toBe(true);
        blocker.wrapper.unmount();

        const blockerBad = await openDialog('blockerList', {
            blockerList: { name: '', content: '' }, formatList: [{ key: 'DOMAINS' }]
        });
        await blockerBad.wrapper.get('form').trigger('submit');
        expect(blockerBad.wrapper.text()).toContain('Enter a name');
        await blockerBad.wrapper.get('input[type="text"]').setValue('Valid');
        await blockerBad.wrapper.get('form').trigger('submit');
        expect(blockerBad.wrapper.text()).toContain('Enter at least one filter');
        blockerBad.ctx.dialog.cancelAll();
        await blockerBad.result;
        blockerBad.wrapper.unmount();
    });

    it('ElementHidingRulesDialog loads, validates and saves custom element hiding rules', async () => {
        const dialog = await openDialog('elementHidingRules', {});
        await settle(10);
        const textarea = dialog.wrapper.get('textarea');
        expect((textarea.element as HTMLTextAreaElement).value).toBe('example.org##.ad-slot');

        // Invalid line keeps the dialog open and shows a localized validation message.
        await textarea.setValue('example.org##.ad-slot\nnot-a-rule');
        await dialog.wrapper.get('form').trigger('submit');
        await settle(5);
        expect(dialog.wrapper.text()).toContain('Line 2: Expected domain##CSS-selector');
        expect(dialog.ctx.blockers.updateElementHidingRules).not.toHaveBeenCalled();

        await textarea.setValue('example.org##.ad-slot\nwww.example.org##.new-ad');
        await dialog.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(dialog.ctx.blockers.updateElementHidingRules)
            .toHaveBeenCalledWith(['example.org##.ad-slot', 'www.example.org##.new-ad']);
        expect((await dialog.result).ok).toBe(true);
        dialog.wrapper.unmount();

        const saveError = vi.fn(async () => { throw new ApiError(400, 'Bad Request', 'Invalid CSS selector'); });
        const rejected = await openDialog('elementHidingRules', {}, {
            blockers: {
                getFormatList: vi.fn(() => []),
                getElementHidingRules: vi.fn(async () => ({ data: [] })),
                updateElementHidingRules: saveError
            }
        });
        await settle(10);
        await rejected.wrapper.get('textarea').setValue('example.org##script[onclick=evil]');
        await rejected.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(rejected.wrapper.text()).toContain('The server rejected the rules');
        rejected.ctx.dialog.cancelAll();
        await settle(2);
        expect((await rejected.result).ok).toBe(false);
        rejected.wrapper.unmount();

        const loadFailed = await openDialog('elementHidingRules', {}, {
            blockers: {
                getFormatList: vi.fn(() => []),
                getElementHidingRules: vi.fn(async () => { throw new Error('offline'); }),
                updateElementHidingRules: vi.fn()
            }
        });
        await settle(10);
        expect(loadFailed.wrapper.text()).toContain('Could not load or save rules');
        expect(loadFailed.wrapper.get('textarea').attributes('disabled')).toBeDefined();
        expect(loadFailed.wrapper.get('button[type="submit"]').attributes('disabled')).toBeDefined();
        loadFailed.ctx.dialog.cancelAll();
        await settle(2);
        await loadFailed.result;
        loadFailed.wrapper.unmount();
    });

    it('BlockerListDialog fixes the format to EasyList and shows the content rule hint for CONTENT lists', async () => {
        const okAction = vi.fn(async (list: Record<string, any>) => ({ ...list, saved: true }));
        const dialog = await openDialog('blockerList', {
            blockerList: { name: 'Content', content: 'example.org##.ad', format: 'URLS', category: 'CONTENT', type: 'PATTERN' },
            formatList: [{ key: 'EASYLIST' }, { key: 'URLS' }],
            edit: false,
            okAction,
            blockerName: 'Video Ads & Content Blocker'
        });
        expect(dialog.wrapper.find('.settings-dialog select').exists()).toBe(false);
        expect(dialog.wrapper.text()).toContain('easylist / Adblock');
        expect(dialog.wrapper.text()).toContain('cosmetic ## rules');
        expect(dialog.wrapper.text()).toContain('#@#');
        expect(dialog.wrapper.text()).toContain('+js(...)');
        expect(dialog.wrapper.text()).toContain('Network rules');
        await dialog.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(okAction).toHaveBeenCalledWith(expect.objectContaining({ format: 'EASYLIST', content: 'example.org##.ad' }));
        expect((await dialog.result).ok).toBe(true);
        dialog.wrapper.unmount();

        const urlDialog = await openDialog('blockerList', {
            blockerList: { name: 'Content URL', category: 'CONTENT', type: 'PATTERN', enabled: true },
            formatList: [{ key: 'EASYLIST' }],
            edit: false,
            okAction,
            blockerName: 'Video Ads & Content Blocker'
        });
        await urlDialog.wrapper.findAll('input[type="radio"]')[0].setValue(true);
        await urlDialog.wrapper.get('input[type="url"]').setValue('https://example.org/content.txt');
        await urlDialog.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(okAction).toHaveBeenLastCalledWith(expect.objectContaining({
            format: 'EASYLIST', url: 'https://example.org/content.txt', updateInterval: 'NEVER'
        }));
        await urlDialog.result;
        urlDialog.wrapper.unmount();
    });

    it('exposes new domain rule formats in the filter download dialog', async () => {
        const formatKeys = ['AUTO', 'EASYLIST', 'DOMAINS', 'SQUID_ACL', 'ETC_HOSTS', 'REGEX', 'DNSMASQ', 'UNBOUND', 'RPZ'];
        const formatList = formatKeys.map((key) => ({ key }));
        const createBlocker = vi.fn(async (blocker: Record<string, unknown>) => ({ data: { id: 9, ...blocker } }));
        const dialog = await openDialog('filterAdd', { module: {}, filterType: 'blacklist' }, {
            blockers: { getFormatList: vi.fn(() => formatList), createBlocker }
        });
        await dialog.wrapper.findAll('input[type="radio"]')[1].setValue(true);
        await dialog.wrapper.findAll('input[type="text"]')[0].setValue('DNS Rules');
        await dialog.wrapper.get('input[type="url"]').setValue('https://example.org/rules.txt');
        const select = dialog.wrapper.get('.settings-dialog select');
        expect(select.findAll('option').map((option) => option.attributes('value'))).toEqual(formatKeys);
        expect(dialog.wrapper.text()).toContain('Auto-Detect (Adblock / Hosts / Domains)');
        expect(dialog.wrapper.text()).toContain('Regex List');
        expect(dialog.wrapper.text()).toContain('RPZ Zone List');
        await select.setValue('RPZ');
        await dialog.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(createBlocker).toHaveBeenCalledWith(expect.objectContaining({ format: 'RPZ' }));
        expect((await dialog.result).ok).toBe(true);
        dialog.wrapper.unmount();
    });

    it('TrustedAppAddDialog, TrustedDomainDialog, AddDomainToAppDialog and DomainIpRangeDialog save data', async () => {
        const app = await openDialog('trustedAppAdd', { module: { name: '', domainsIps: '', localizedDescription: '' } });
        await app.wrapper.get('form').trigger('submit');
        expect(app.wrapper.text()).toContain('App name is required.');
        await app.wrapper.findAll('input')[0].setValue('My App');
        await app.wrapper.findAll('textarea')[1].setValue('a.com');
        await app.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(app.ctx.trustedApps.parseAndSave).toHaveBeenCalled();
        expect((await app.result).ok).toBe(true);
        app.wrapper.unmount();

        const domain = await openDialog('trustedDomainAddEdit', { module: { label: '', domainsText: '' } });
        await domain.wrapper.get('form').trigger('submit');
        expect(domain.wrapper.text()).toContain('Name is required');
        await domain.wrapper.findAll('input')[0].setValue('Website');
        await domain.wrapper.get('form').trigger('submit');
        expect(domain.wrapper.text()).toContain('Domain/IP is required.');
        await domain.wrapper.get('textarea').setValue('example.com');
        await domain.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(domain.ctx.ssl.parseAndSave).toHaveBeenCalled();
        expect((await domain.result).ok).toBe(true);
        domain.wrapper.unmount();

        const domainInvalid = await openDialog('trustedDomainAddEdit', { module: { label: 'Site', domainsText: 'bad' } }, {
            ssl: { parseAndSave: vi.fn(async () => { throw new ApiError(400, 'Bad', 'INVALID_DOMAIN'); }) }
        });
        await domainInvalid.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(domainInvalid.wrapper.text()).toContain('Domain/IP is invalid.');
        domainInvalid.ctx.dialog.cancelAll();
        await domainInvalid.result;
        domainInvalid.wrapper.unmount();

        const addDomain = await openDialog('addDomainToApp', {
            appModules: [{ id: 5, name: 'App', whitelistedDomainsIps: ['old.com'] }],
            selectedDomains: [{ domainIp: 'new.com' }]
        });
        await addDomain.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(addDomain.ctx.trustedApps.save).toHaveBeenCalledWith(expect.objectContaining({
            whitelistedDomainsIps: ['old.com', 'new.com']
        }));
        expect(addDomain.ctx.trustedApps.toggleAppModule).toHaveBeenCalled();
        expect((await addDomain.result).ok).toBe(true);
        addDomain.wrapper.unmount();

        const rangeModule: Record<string, any> = { recordedDomain: 'sub.example.com', recordedIp: '192.168.3.10', flag: 'domain' };
        const range = await openDialog('domainIpRange', { module: rangeModule });
        await range.wrapper.get('form').trigger('submit');
        await settle(5);
        expect(rangeModule.selectedDomain).toBe('sub.example.com');
        expect((await range.result).ok).toBe(true);
        range.wrapper.unmount();
    });

    it('SslWizardDialog enables existing certificates and generates new CAs with validation', async () => {
        const existing = await openDialog('sslWizard', {
            ssl: { renew: false, certificatesReady: true, rootCertificate: {} },
            caOptions: {}
        });
        await findButton(existing.wrapper, 'Enable HTTPS support').trigger('click');
        await settle(10);
        expect(existing.ctx.ssl.setStatus).toHaveBeenCalledWith({ enabled: true });
        expect((await existing.result).ok).toBe(true);
        existing.wrapper.unmount();

        const create = await openDialog('sslWizard', {
            ssl: { renew: true, certificatesReady: false, rootCertificate: { distinguishedName: { commonName: 'Old CA' } } },
            caOptions: { distinguishedName: { commonName: '' }, validityInMonths: 24 }
        });
        await findButton(create.wrapper, 'Continue').trigger('click');
        await nextTick();
        const nameInput = create.wrapper.get('input');
        await nameInput.setValue('');
        await findButton(create.wrapper, 'Generate Certificate').trigger('click');
        expect(create.wrapper.text()).toContain('Name is required.');
        await nameInput.setValue('My CA');
        await findButton(create.wrapper, 'Generate Certificate').trigger('click');
        await settle(20);
        expect(create.ctx.ssl.setRootCa).toHaveBeenCalledWith(expect.objectContaining({
            distinguishedName: { commonName: 'My CA' }, validityInMonths: 24
        }));
        expect(create.wrapper.text()).toContain('ABCDEF');
        await findButton(create.wrapper, 'Close').trigger('click');
        expect((await create.result).ok).toBe(true);
        create.wrapper.unmount();
    });

    it('NetworkModeDialog and NetworkContentDialog validate and save or reboot', async () => {
        const mode = await openDialog('networkMode', { config: { expertMode: true, automatic: false } });
        await mode.wrapper.findAll('input[type="radio"]')[0].setValue(true);
        await mode.wrapper.get('form').trigger('submit');
        const modeResult = await mode.result;
        expect(modeResult.ok).toBe(true);
        expect(modeResult.value).toMatchObject({ automatic: true, expertMode: false });
        mode.wrapper.unmount();

        const config: Record<string, any> = {
            automatic: false, expertMode: true, ipAddress: '999.1.1.1', networkMask: '255.255.255.0',
            gateway: '192.168.3.1', dhcp: true, dhcpRangeFirst: '192.168.3.100', dhcpRangeLast: '192.168.3.200',
            dhcpLeaseTime: 600
        };
        const content = await openDialog('networkContent', { configuration: config, dnsEnabled: true });
        await content.wrapper.get('form').trigger('submit');
        expect(content.wrapper.find('.settings-field-error').exists()).toBe(true);
        const inputs = content.wrapper.findAll('input[type="text"]');
        await inputs[0].setValue('192.168.3.10');
        await content.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(content.ctx.network.setNetworkConfig).toHaveBeenCalled();
        expect((await content.result).ok).toBe(true);
        content.wrapper.unmount();

        const rebootConfig: Record<string, any> = {
            automatic: false, expertMode: true, ipAddress: '192.168.3.10', networkMask: '255.255.255.0',
            gateway: '192.168.3.1', dhcp: true, dhcpRangeFirst: '192.168.3.100', dhcpRangeLast: '192.168.3.200',
            dhcpLeaseTime: 600
        };
        const reboot = await openDialog('networkContent', { configuration: rebootConfig, dnsEnabled: true }, {
            network: {
                getDhcpLeaseTimes: vi.fn(() => ({ 600: '10 minutes' })),
                setNetworkConfig: vi.fn(async (cfg: Record<string, unknown>) => ({ data: { ...cfg, rebootNecessary: true } })),
                processBackendErrors: vi.fn(() => ({}))
            }
        });
        await reboot.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(reboot.wrapper.text()).toContain('restart');
        await findButton(reboot.wrapper, 'Restart').trigger('click');
        await settle(10);
        expect(reboot.ctx.system.reboot).toHaveBeenCalled();
        expect(reboot.ctx.router.setWorkflowState).toHaveBeenCalledWith('network');
        expect(reboot.ctx.router.goToState).toHaveBeenCalledWith('standby');
        expect((await reboot.result).ok).toBe(true);
        reboot.wrapper.unmount();
    });

    it('UpdateLicenseDialog walks through TOS, activation, confirmation and registration errors', async () => {
        const success = await openDialog('updateLicense', {});
        await nextTick();
        expect(success.wrapper.text()).toContain('TOS TEXT');
        const checkbox = success.wrapper.get('input[type="checkbox"]');
        await checkbox.setValue(true);
        await findButton(success.wrapper, 'Continue').trigger('click');
        await nextTick();
        await findButton(success.wrapper, 'Activate').trigger('click');
        await settle(10);
        expect(success.ctx.registration.register).toHaveBeenCalledWith(expect.objectContaining({
            licenseKey: 'FAMLFT-OPENSOURCE', tosVersion: '1.0'
        }));
        expect((await success.result).ok).toBe(true);
        success.wrapper.unmount();

        const needs = await openDialog('updateLicense', {}, {
            registration: {
                reset: vi.fn(),
                register: vi.fn()
                    .mockResolvedValueOnce({
                        data: {
                            needsConfirmation: true,
                            confirmationMsgKeys: { MSG: 'ADMINCONSOLE.ACTIVATION.TAB.LICENSE.ERROR.ERROR_REGISTER_DEFAULT' }
                        }
                    })
                    .mockRejectedValueOnce('ERROR_REGISTER_INVALIDLICENSEKEY')
                    .mockResolvedValueOnce({ deviceId: '1', registrationState: 'OK' })
            }
        });
        await nextTick();
        await needs.wrapper.get('input[type="checkbox"]').setValue(true);
        await findButton(needs.wrapper, 'Continue').trigger('click');
        await nextTick();
        await findButton(needs.wrapper, 'Activate').trigger('click');
        await settle(10);
        expect(needs.wrapper.text()).toContain('Back');
        expect(needs.wrapper.text()).toContain('Confirm');
        await findButton(needs.wrapper, 'Confirm').trigger('click');
        await settle(10);
        expect(needs.wrapper.text()).toContain('The license key is invalid.');
        await findButton(needs.wrapper, 'Activate').trigger('click');
        await settle(10);
        expect((await needs.result).ok).toBe(true);
        needs.wrapper.unmount();
    });

    it('ConfigBackupExportDialog always requires a password, creates and saves backups', async () => {
        const createObjectURL = vi.fn(() => 'blob:backup');
        const revokeObjectURL = vi.fn();
        Object.defineProperty(window.URL, 'createObjectURL', { value: createObjectURL, configurable: true, writable: true });
        Object.defineProperty(window.URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true, writable: true });
        const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
        const dialog = await openDialog('configBackupExport', {});
        expect(dialog.wrapper.findAll('input[type="checkbox"]')).toHaveLength(0);
        const warning = dialog.wrapper.get('.settings-warning-text');
        expect(warning.find('b').text()).toBe('Warning:');
        expect(warning.text()).toContain('this password is required to restore the backup later');
        expect(warning.text()).not.toContain('<b>');
        expect(warning.text()).not.toContain('</b>');
        await primaryButton(dialog.wrapper).trigger('click');
        expect(dialog.wrapper.text()).toContain('Enter new password');
        const passwordInputs = dialog.wrapper.findAll('input[type="password"]');
        expect(passwordInputs).toHaveLength(2);
        await passwordInputs[0].setValue('secret-pass');
        await passwordInputs[1].setValue('other');
        await primaryButton(dialog.wrapper).trigger('click');
        expect(dialog.wrapper.text()).toContain('Passwords do not match.');
        await passwordInputs[1].setValue('secret-pass');
        await primaryButton(dialog.wrapper).trigger('click');
        await settle(20);
        expect(dialog.ctx.configBackup.exportConfig).toHaveBeenCalledWith('secret-pass');
        expect(dialog.ctx.configBackup.downloadConfig).toHaveBeenCalledWith('ref-1');
        expect(dialog.wrapper.text()).toContain('backup.eblcfg');
        await findButton(dialog.wrapper, 'Save backup').trigger('click');
        expect(clickSpy).toHaveBeenCalled();
        await findButton(dialog.wrapper, 'OK').trigger('click');
        expect((await dialog.result).ok).toBe(true);
        expect(revokeObjectURL).toHaveBeenCalledWith('blob:backup');
        dialog.wrapper.unmount();
    });

    it('ConfigBackupExportDialog and ConfigBackupExportToDriveDialog show password_required errors', async () => {
        const exportDialog = await openDialog('configBackupExport', {}, {
            configBackup: makeBackupMocks({
                exportConfig: vi.fn(async () => {
                    throw 'adminconsole.config_backup.error.password_required';
                })
            })
        });
        const inputs = exportDialog.wrapper.findAll('input[type="password"]');
        await inputs[0].setValue('secret-pass');
        await inputs[1].setValue('secret-pass');
        await primaryButton(exportDialog.wrapper).trigger('click');
        await settle(20);
        expect(exportDialog.wrapper.text()).toContain('Password is required for this backup file.');
        expect(exportDialog.ctx.configBackup.downloadConfig).not.toHaveBeenCalled();
        exportDialog.wrapper.unmount();

        const driveDialog = await openDialog('configBackupExportToDrive', {}, {
            configBackup: makeBackupMocks({
                exportConfig: vi.fn(async () => {
                    throw 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.PASSWORD_REQUIRED';
                })
            })
        });
        const driveInputs = driveDialog.wrapper.findAll('input[type="password"]');
        await driveDialog.wrapper.get('.settings-dialog-actions .eb-button-primary').trigger('click');
        expect(driveDialog.wrapper.text()).toContain('Enter new password');
        await driveInputs[0].setValue('secret-pass');
        await driveInputs[1].setValue('other');
        await driveDialog.wrapper.get('.settings-dialog-actions .eb-button-primary').trigger('click');
        expect(driveDialog.wrapper.text()).toContain('Passwords do not match.');
        await driveInputs[1].setValue('secret-pass');
        await driveDialog.wrapper.get('.settings-dialog-actions .eb-button-primary').trigger('click');
        await settle(20);
        expect(driveDialog.ctx.configBackup.exportConfig).toHaveBeenCalledWith('secret-pass');
        expect(driveDialog.wrapper.text()).toContain('Password is required for this backup file.');
        driveDialog.wrapper.unmount();
    });

    it('ConfigBackupImportDialog handles signed v6 upload, verify errors, import, reboot', async () => {
        const verifyConfig = vi.fn()
            .mockRejectedValueOnce('ADMINCONSOLE.CONFIG_BACKUP.ERROR.INVALID_PASSWORD')
            .mockResolvedValueOnce({ warnings: [{ id: 'ITEM_NOT_IMPORTED', itemId: 'VPN_PROFILE', itemName: 'A' }] });
        const importConfig = vi.fn(async () => ({ warnings: [] }));
        const exportConfigMock = vi.fn();
        const dialog = await openDialog('configBackupImport', {}, {
            configBackup: makeBackupMocks({ verifyConfig, importConfig, exportConfig: exportConfigMock })
        });
        const fileInput = dialog.wrapper.get('input[type="file"]');
        Object.defineProperty(fileInput.element, 'files', {
            value: [new File(['backup'], 'my-backup.eblcfg')], configurable: true
        });
        await fileInput.trigger('change');
        await settle(20);
        expect(dialog.wrapper.text()).toContain('my-backup.eblcfg');
        expect(dialog.wrapper.text()).not.toContain('old format');
        const passwordInput = dialog.wrapper.get('input[type="password"]');
        await passwordInput.setValue('wrong');
        await findButton(dialog.wrapper, 'Verify').trigger('click');
        await settle(10);
        expect(dialog.wrapper.text()).toContain('The backup password is incorrect');
        await passwordInput.setValue('right');
        await findButton(dialog.wrapper, 'Verify').trigger('click');
        await settle(10);
        expect(dialog.wrapper.text()).toContain('The VPN profile');
        expect(dialog.wrapper.text()).not.toContain('ADMINCONSOLE.CONFIG_BACKUP.WARNING.VPN_PROFILE');
        expect(verifyConfig).toHaveBeenNthCalledWith(1, {
            fileReference: 'ref-1',
            password: 'wrong',
            includeKeys: true,
            allowUnsigned: false,
            clientFileName: 'my-backup.eblcfg'
        });
        expect(verifyConfig).toHaveBeenNthCalledWith(2, {
            fileReference: 'ref-1',
            password: 'right',
            includeKeys: true,
            allowUnsigned: false,
            clientFileName: 'my-backup.eblcfg'
        });
        await findButton(dialog.wrapper, 'Import').trigger('click');
        await settle(10);
        expect(importConfig).toHaveBeenCalledWith({
            fileReference: 'ref-1',
            password: 'right',
            includeKeys: true,
            allowUnsigned: false,
            clientFileName: 'my-backup.eblcfg'
        });
        await findButton(dialog.wrapper, 'Reboot').trigger('click');
        await settle(10);
        expect(dialog.ctx.system.reboot).toHaveBeenCalled();
        expect(dialog.ctx.router.goToState).toHaveBeenCalledWith('standby');
        expect((await dialog.result).ok).toBe(true);
        dialog.wrapper.unmount();
    });

    it('ConfigBackupImportDialog redirects to login after an import that invalidated the session', async () => {
        const importConfig = vi.fn(async () => ({ warnings: [{ id: 'ITEM_NOT_IMPORTED', itemId: 'VPN_PROFILE', itemName: 'A' }], sessionInvalidated: true }));
        const isWorkflowStatePersistent = vi.fn();
        const dialog = await openDialog('configBackupImport', {}, {
            configBackup: makeBackupMocks({ importConfig }),
            router: {
                current: ref({ name: 'backup', params: {}, query: {}, path: '#!/system/backup' }),
                goToState: vi.fn(),
                setWorkflowState: vi.fn(),
                isWorkflowStatePersistent
            }
        });
        const fileInput = dialog.wrapper.get('input[type="file"]');
        Object.defineProperty(fileInput.element, 'files', {
            value: [new File(['backup'], 'my-backup.eblcfg')], configurable: true
        });
        await fileInput.trigger('change');
        await settle(20);
        await dialog.wrapper.get('input[type="password"]').setValue('pw');
        await findButton(dialog.wrapper, 'Verify').trigger('click');
        await settle(10);
        await findButton(dialog.wrapper, 'Import').trigger('click');
        await settle(10);
        expect(importConfig).toHaveBeenCalledTimes(1);
        expect(isWorkflowStatePersistent).toHaveBeenCalledWith(true);
        expect(dialog.ctx.router.setWorkflowState).toHaveBeenCalledWith('backup', { pendingBackupImport: true });
        expect(dialog.ctx.router.goToState).toHaveBeenCalledWith('logout');
        expect((await dialog.result).ok).toBe(true);
        const pending = JSON.parse(sessionStorage.getItem('eblocker.backupCompletion') || '{}');
        expect(pending.kind).toBe('dialog');
        expect(pending.fileName).toBe('my-backup.eblcfg');
        sessionStorage.removeItem('eblocker.backupCompletion');
        dialog.wrapper.unmount();
    });

    it('ConfigBackupImportDialog reopens at the completion step after re-login without asking for import data again', async () => {
        const dialog = await openDialog('configBackupImport', {
            initialStep: 3,
            fileName: 'my-backup.eblcfg',
            warnings: [{ id: 'ITEM_NOT_IMPORTED', itemId: 'VPN_PROFILE', itemName: 'A' }]
        }, {});
        expect(dialog.wrapper.text()).toContain('The settings have been restored');
        expect(dialog.wrapper.find('input[type="file"]').exists()).toBe(false);
        expect(dialog.wrapper.find('input[type="password"]').exists()).toBe(false);
        expect(dialog.wrapper.text()).toContain('The VPN profile');
        await findButton(dialog.wrapper, 'Reboot').trigger('click');
        await settle(10);
        expect(dialog.ctx.system.reboot).toHaveBeenCalled();
        expect((await dialog.result).ok).toBe(true);
        dialog.wrapper.unmount();
    });

    it('ConfigBackupImportDialog requires a v6 password even when includeKeys is unchecked and sends includeKeys=false', async () => {
        const verifyConfig = vi.fn(async () => ({ warnings: [] }));
        const importConfig = vi.fn(async () => ({ warnings: [] }));
        const dialog = await openDialog('configBackupImport', {}, {
            configBackup: makeBackupMocks({
                uploadConfig: vi.fn(async () => ({ fileReference: 'ref-v6', passwordRequired: true, signed: true })),
                verifyConfig,
                importConfig
            })
        });
        const fileInput = dialog.wrapper.get('input[type="file"]');
        Object.defineProperty(fileInput.element, 'files', {
            value: [new File(['backup'], 'v6.eblcfg')], configurable: true
        });
        await fileInput.trigger('change');
        await settle(20);
        const includeKeysInput = dialog.wrapper.get('.settings-checkbox input[type="checkbox"]');
        expect((includeKeysInput.element as HTMLInputElement).checked).toBe(true);
        await includeKeysInput.setValue(false);
        await settle(5);
        const passwordInput = dialog.wrapper.find('input[type="password"]');
        expect(passwordInput.exists()).toBe(true);
        await findButton(dialog.wrapper, 'Verify').trigger('click');
        expect(dialog.wrapper.text()).toContain('Password is required for this backup file.');
        expect(verifyConfig).not.toHaveBeenCalled();
        await passwordInput.setValue('secret-pass');
        await findButton(dialog.wrapper, 'Verify').trigger('click');
        await settle(10);
        expect(verifyConfig).toHaveBeenCalledWith({
            fileReference: 'ref-v6',
            password: 'secret-pass',
            includeKeys: false,
            allowUnsigned: false,
            clientFileName: 'v6.eblcfg'
        });
        await findButton(dialog.wrapper, 'Import').trigger('click');
        await settle(10);
        expect(importConfig).toHaveBeenCalledWith({
            fileReference: 'ref-v6',
            password: 'secret-pass',
            includeKeys: false,
            allowUnsigned: false,
            clientFileName: 'v6.eblcfg'
        });
        dialog.wrapper.unmount();
    });

    it('ConfigBackupImportDialog warns for legacy unsigned backups, requires confirmation and sends allowUnsigned=true', async () => {
        const verifyConfig = vi.fn(async () => ({ warnings: [] }));
        const importConfig = vi.fn(async () => ({ warnings: [] }));
        const dialog = await openDialog('configBackupImport', {}, {
            configBackup: makeBackupMocks({
                uploadConfig: vi.fn(async () => ({ fileReference: 'legacy-1', passwordRequired: false, signed: false })),
                verifyConfig,
                importConfig
            })
        });
        const fileInput = dialog.wrapper.get('input[type="file"]');
        Object.defineProperty(fileInput.element, 'files', {
            value: [new File(['backup'], 'legacy.eblcfg')], configurable: true
        });
        await fileInput.trigger('change');
        await settle(20);
        expect(dialog.wrapper.text()).toContain('This backup uses an old format');
        expect(dialog.wrapper.text()).toContain('I understand that this legacy backup is not authenticated');
        expect(dialog.wrapper.find('input[type="password"]').exists()).toBe(true);
        const checkboxes = dialog.wrapper.findAll('input[type="checkbox"]');
        expect(checkboxes).toHaveLength(2);
        await checkboxes[0].setValue(false);
        await settle(5);
        const noPasswordWarning = dialog.wrapper.get('.settings-warning-text');
        expect(noPasswordWarning.find('b').text()).toBe('Warning:');
        expect(noPasswordWarning.text()).toContain('without the password the HTTPS, OpenVPN and license keys are not restored');
        expect(noPasswordWarning.text()).not.toContain('<b>');
        expect(noPasswordWarning.text()).not.toContain('</b>');
        await checkboxes[0].setValue(true);
        await settle(5);
        const verifyButton = findButton(dialog.wrapper, 'Verify');
        expect(verifyButton.attributes('disabled')).toBeDefined();
        await checkboxes[1].setValue(true);
        expect(findButton(dialog.wrapper, 'Verify').attributes('disabled')).toBeUndefined();
        await findButton(dialog.wrapper, 'Verify').trigger('click');
        await settle(10);
        expect(verifyConfig).toHaveBeenCalledWith({
            fileReference: 'legacy-1',
            password: undefined,
            includeKeys: true,
            allowUnsigned: true,
            clientFileName: 'legacy.eblcfg'
        });
        await findButton(dialog.wrapper, 'Import').trigger('click');
        await settle(10);
        expect(importConfig).toHaveBeenCalledWith({
            fileReference: 'legacy-1',
            password: undefined,
            includeKeys: true,
            allowUnsigned: true,
            clientFileName: 'legacy.eblcfg'
        });
        dialog.wrapper.unmount();
    });

    it('ConfigBackupImportDialog requires a password for legacy manifests with passwordRequired=true', async () => {
        const verifyConfig = vi.fn(async () => ({ warnings: [] }));
        const dialog = await openDialog('configBackupImport', {}, {
            configBackup: makeBackupMocks({
                uploadConfig: vi.fn(async () => ({ fileReference: 'legacy-pw', passwordRequired: true, signed: false })),
                verifyConfig
            })
        });
        const fileInput = dialog.wrapper.get('input[type="file"]');
        Object.defineProperty(fileInput.element, 'files', {
            value: [new File(['backup'], 'legacy-pw.eblcfg')], configurable: true
        });
        await fileInput.trigger('change');
        await settle(20);
        const checkboxes = dialog.wrapper.findAll('input[type="checkbox"]');
        await checkboxes[1].setValue(true);
        await findButton(dialog.wrapper, 'Verify').trigger('click');
        expect(dialog.wrapper.text()).toContain('Password is required for this backup file.');
        expect(verifyConfig).not.toHaveBeenCalled();
        dialog.wrapper.unmount();
    });

    it('ConfigBackupImportDialog maps integrity_failed, corrupted, password_required and invalid_password errors', async () => {
        const verifyConfig = vi.fn()
            .mockRejectedValueOnce('adminconsole.config_backup.error.integrity_failed')
            .mockRejectedValueOnce('ADMINCONSOLE.CONFIG_BACKUP.ERROR.CORRUPTED')
            .mockRejectedValueOnce('ADMINCONSOLE.CONFIG_BACKUP.ERROR.PASSWORD_REQUIRED')
            .mockResolvedValueOnce({ warnings: [] });
        const importConfig = vi.fn()
            .mockRejectedValueOnce('ADMINCONSOLE.CONFIG_BACKUP.ERROR.INVALID_PASSWORD')
            .mockResolvedValueOnce({ warnings: [] });
        const dialog = await openDialog('configBackupImport', {}, {
            configBackup: makeBackupMocks({ verifyConfig, importConfig })
        });
        const fileInput = dialog.wrapper.get('input[type="file"]');
        Object.defineProperty(fileInput.element, 'files', {
            value: [new File(['backup'], 'errors.eblcfg')], configurable: true
        });
        await fileInput.trigger('change');
        await settle(20);
        await dialog.wrapper.get('input[type="password"]').setValue('pw');
        await findButton(dialog.wrapper, 'Verify').trigger('click');
        await settle(5);
        expect(dialog.wrapper.text()).toContain('failed its integrity check');
        await findButton(dialog.wrapper, 'Verify').trigger('click');
        await settle(5);
        expect(dialog.wrapper.text()).toContain('corrupted and could not be read');
        await findButton(dialog.wrapper, 'Verify').trigger('click');
        await settle(5);
        expect(dialog.wrapper.text()).toContain('Password is required for this backup file.');
        await findButton(dialog.wrapper, 'Verify').trigger('click');
        await settle(10);
        await findButton(dialog.wrapper, 'Import').trigger('click');
        await settle(5);
        expect(dialog.wrapper.text()).toContain('The backup password is incorrect');
        await findButton(dialog.wrapper, 'Import').trigger('click');
        await settle(10);
        expect(importConfig).toHaveBeenCalledTimes(2);
        dialog.wrapper.unmount();
    });

    it('ConfigBackupImportDialog shows German legacy warning, confirmation and error strings', async () => {
        const dialog = await openDialog('configBackupImport', {}, {
            i18n: createI18n(settingsMessages, 'de'),
            configBackup: makeBackupMocks({
                uploadConfig: vi.fn(async () => ({ fileReference: 'legacy-de', passwordRequired: false, signed: false }))
            })
        });
        const fileInput = dialog.wrapper.get('input[type="file"]');
        Object.defineProperty(fileInput.element, 'files', {
            value: [new File(['backup'], 'legacy-de.eblcfg')], configurable: true
        });
        await fileInput.trigger('change');
        await settle(20);
        expect(dialog.wrapper.text()).toContain('Diese Sicherungsdatei verwendet ein altes Format');
        expect(dialog.wrapper.text()).toContain('Mir ist bewusst, dass diese alte Sicherungsdatei nicht authentifiziert ist');
        dialog.wrapper.unmount();
    });

    it('ConfigBackupExportToDriveDialog creates a backup, waits for a drive, writes it and waits for removal', async () => {
        vi.useFakeTimers();
        const mountedPartition = vi.fn()
            .mockResolvedValueOnce({ friendlyName: 'USB Stick', attached: true })
            .mockResolvedValueOnce({ friendlyName: 'USB Stick', attached: true });
        const partitionStatus = vi.fn()
            .mockResolvedValueOnce({ attached: true })
            .mockResolvedValueOnce({ attached: false });
        const dialog = await openDialog('configBackupExportToDrive', {}, {
            configBackup: makeBackupMocks({
                mountedPartition,
                partitionStatus,
                writeConfigToDisk: vi.fn(async () => ({ friendlyName: 'USB Stick', attached: true }))
            })
        });
        const passwords = dialog.wrapper.findAll('input[type="password"]');
        const warning = dialog.wrapper.get('.settings-warning-text');
        expect(warning.find('b').text()).toBe('Warning:');
        expect(warning.text()).not.toContain('<b>');
        await passwords[0].setValue('secret-pass');
        await passwords[1].setValue('secret-pass');
        await primaryButton(dialog.wrapper).trigger('click');
        await settle(20);
        expect(dialog.ctx.configBackup.exportConfig).toHaveBeenCalledWith('secret-pass');
        expect(mountedPartition).toHaveBeenCalled();
        expect(dialog.wrapper.text()).toContain('USB Stick');
        await findButton(dialog.wrapper, 'Save backup').trigger('click');
        await settle(20);
        expect(dialog.ctx.configBackup.writeConfigToDisk).toHaveBeenCalledWith('ref-1');
        expect(dialog.wrapper.text()).toContain('Please remove the USB flash drive');
        await vi.advanceTimersByTimeAsync(3000);
        await settle(10);
        const content = dialog.wrapper.get('.settings-dialog-content');
        expect(content.text()).toContain('In order to transfer the settings to a new eBlockerOS image');
        expect(content.html()).not.toContain('&lt;');
        expect(content.text()).not.toContain('<p>');
        expect(content.text()).not.toContain('<ol>');
        expect(content.text()).not.toContain('<li>');
        expect(content.findAll('p').length).toBeGreaterThanOrEqual(1);
        expect(content.findAll('ol li')).toHaveLength(5);
        const okButton = findButton(dialog.wrapper, 'OK');
        await okButton.trigger('click');
        expect((await dialog.result).ok).toBe(true);
        dialog.wrapper.unmount();
    });

    it('VpnEditDialog handles config upload, file requirements, steps and saving', async () => {
        const dialog = await openDialog('vpnEdit', {
            dialog: {},
            isProfileNew: true,
            profile: { id: 1, name: 'VPN', loginCredentials: {} },
            parsedOptions: { requiredFiles: [{ option: 'cert', uploaded: false }], options: [{ option: 'cert', label: 'Cert' }], validationErrors: [] }
        });
        const fileInput = dialog.wrapper.get('input[type="file"]');
        Object.defineProperty(fileInput.element, 'files', {
            value: [new File(['ovpn'], 'config.ovpn')], configurable: true
        });
        await fileInput.trigger('change');
        await settle(20);
        expect(dialog.ctx.vpn.uploadProfileConfig).toHaveBeenCalled();
        expect(primaryButton(dialog.wrapper).attributes('disabled')).toBeDefined();

        const complete = await openDialog('vpnEdit', {
            dialog: {},
            isProfileNew: false,
            profile: { id: 1, name: 'My VPN', loginCredentials: {} },
            parsedOptions: { requiredFiles: [], options: [], validationErrors: [] }
        });
        await primaryButton(complete.wrapper).trigger('click');
        await primaryButton(complete.wrapper).trigger('click');
        await primaryButton(complete.wrapper).trigger('click');
        await nextTick();
        await primaryButton(complete.wrapper).trigger('click');
        await settle(20);
        expect(complete.ctx.vpn.updateProfile).toHaveBeenCalledWith(expect.objectContaining({
            temporary: false, keepAliveMode: 'DISABLED'
        }));
        expect((await complete.result).ok).toBe(true);
        complete.wrapper.unmount();
    });

    it('VpnTestDialog polls status and reports success, auth failure and timeout', async () => {
        vi.useFakeTimers();
        const success = await openDialog('vpnTest', { profile: { id: 1 } });
        await settle(5);
        expect(success.ctx.vpn.setVpnStatus).toHaveBeenCalledWith({ id: 1 }, { active: true });
        await vi.advanceTimersByTimeAsync(2000);
        await settle(10);
        expect(success.wrapper.find('.settings-success-text').exists()).toBe(true);
        expect(success.wrapper.text()).toContain('OK');
        await success.wrapper.findAll('.settings-dialog-actions button')[0].trigger('click');
        expect((await success.result).ok).toBe(true);
        success.wrapper.unmount();

        const authFailed = await openDialog('vpnTest', { profile: { id: 1 } }, {
            vpn: {
                setVpnStatus: vi.fn(async () => ({ data: {} })),
                getVpnStatus: vi.fn(async () => ({ data: { up: false, errors: ['AUTH_FAILED'] } })),
                uploadProfileConfig: vi.fn(),
                uploadProfileConfigOption: vi.fn(),
                getProfile: vi.fn(),
                updateProfile: vi.fn()
            }
        });
        await settle(5);
        await vi.advanceTimersByTimeAsync(2000);
        await settle(10);
        expect(authFailed.wrapper.text()).toContain('AUTH_FAILED');
        authFailed.ctx.dialog.cancelAll();
        await authFailed.result;
        authFailed.wrapper.unmount();

        const timeout = await openDialog('vpnTest', { profile: { id: 1 } }, {
            vpn: {
                setVpnStatus: vi.fn(async () => ({ data: {} })),
                getVpnStatus: vi.fn(async () => ({ data: { up: false } })),
                uploadProfileConfig: vi.fn(),
                uploadProfileConfigOption: vi.fn(),
                getProfile: vi.fn(),
                updateProfile: vi.fn()
            }
        });
        await settle(5);
        await vi.advanceTimersByTimeAsync(61000);
        await settle(10);
        expect(timeout.wrapper.text()).toContain('Timeout');
        timeout.ctx.dialog.cancelAll();
        await timeout.result;
        timeout.wrapper.unmount();
    });

    it('RegistrationResetDialog, SetUpdateTimeDialog, TorActivationDialog and UpdateStartDialog resolve correctly', async () => {
        const reset = await openDialog('registrationReset', {});
        await reset.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(reset.ctx.registration.reset).toHaveBeenCalled();
        expect((await reset.result).ok).toBe(true);
        reset.wrapper.unmount();

        const update = await openDialog('setUpdateTime', {
            config: { beginTime: new Date(2026, 0, 1, 2, 30) },
            updateIntervalHours: 2
        });
        await update.wrapper.findAll('select')[0].setValue('3');
        await update.wrapper.get('form').trigger('submit');
        await settle(10);
        expect(update.ctx.update.setAutoUpdateConfig).toHaveBeenCalledWith({
            beginHour: 3, beginMin: 30, endHour: 5, endMin: 30
        });
        expect((await update.result).ok).toBe(true);
        update.wrapper.unmount();

        const tor = await openDialog('torActivation', { showWarnings: true });
        await tor.wrapper.get('input[type="checkbox"]').setValue(true);
        await tor.wrapper.get('form').trigger('submit');
        expect((await tor.result).value).toBe(false);
        tor.wrapper.unmount();

        const start = await openDialog('updateStartConfirm', {});
        const updateText = start.wrapper.get('.settings-dialog-content');
        expect(updateText.find('b').text()).toBe('30 minutes');
        expect(updateText.text()).toContain('The update process can take up to 30 minutes.');
        expect(updateText.text()).not.toContain('<b>');
        expect(updateText.text()).not.toContain('</b>');
        await start.wrapper.get('form').trigger('submit');
        expect(await start.result).toEqual({ ok: true, value: true });
        start.wrapper.unmount();

        const expert = await openDialog('expertConfirm', { eblockerIsDhcp: true });
        await expert.wrapper.get('form').trigger('submit');
        expect(await expert.result).toEqual({ ok: true, value: true });
        expert.wrapper.unmount();
    });
});
