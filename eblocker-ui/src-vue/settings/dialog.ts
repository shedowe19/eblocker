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
import { reactive } from 'vue';

export interface DialogEntry {
    id: number;
    kind: string;
    props: Record<string, any>;
    resolve: (value?: any) => void;
    reject: (reason?: any) => void;
}

export class DialogController {
    readonly entries = reactive<DialogEntry[]>([]);
    private nextId = 1;

    open<T = unknown>(kind: string, props: Record<string, any> = {}): Promise<T> {
        return new Promise<T>((resolve, reject) => {
            const id = this.nextId++;
            const entry: DialogEntry = {
                id,
                kind,
                props,
                resolve: (value?: any) => resolve(value as T),
                reject: (reason?: any) => reject(reason)
            };
            this.entries.push(entry);
        });
    }

    resolve(id: number, value?: unknown): void {
        const index = this.entries.findIndex((entry) => entry.id === id);
        if (index !== -1) {
            const [entry] = this.entries.splice(index, 1);
            entry.resolve(value);
        }
    }

    cancel(id: number, reason: unknown = 'cancel'): void {
        const index = this.entries.findIndex((entry) => entry.id === id);
        if (index !== -1) {
            const [entry] = this.entries.splice(index, 1);
            entry.reject(reason);
        }
    }

    cancelAll(reason: unknown = 'cancel'): void {
        const entries = this.entries.splice(0, this.entries.length);
        entries.forEach((entry) => entry.reject(reason));
    }
}

export interface ConfirmDialogOptions {
    titleKey?: string;
    titleText?: string;
    textKey?: string;
    textText?: string;
    textParams?: Record<string, unknown>;
    additionalTextKey?: string;
    moreAdditionalTextKey?: string;
    okKey?: string;
    cancelKey?: string;
    danger?: boolean;
    hideCancel?: boolean;
}

export interface InformationDialogOptions {
    titleKey?: string;
    titleText?: string;
    textKey?: string;
    textText?: string;
    additionalTextKey?: string;
    moreAdditionalTextKey?: string;
    textKeys?: string[];
    textParams?: Record<string, unknown>;
    okKey?: string;
    richText?: boolean;
}

export interface PromptDialogOptions {
    titleKey?: string;
    titleText?: string;
    labelKey?: string;
    labelText?: string;
    value?: string;
    inputType?: 'text' | 'password' | 'date' | 'textarea' | 'number' | 'select';
    options?: Array<{ labelKey?: string; labelText?: string; value: string | number | boolean }>;
    maxLength?: number;
    minLength?: number;
    required?: boolean;
    rows?: number;
    okKey?: string;
    cancelKey?: string;
    uniqueCheck?: (value: string) => Promise<unknown>;
    okAction?: (value: string) => Promise<unknown>;
    errorKey?: string;
    allowEmpty?: boolean;
}

export interface MessageKeys {
    title?: string;
    titleKey?: string;
    text?: string;
    textKey?: string;
    okButton?: string;
    okKey?: string;
    cancelButton?: string;
    cancelKey?: string;
    heading?: string;
    label?: string;
    headingKey?: string;
    labelKey?: string;
    [key: string]: unknown;
}

export class DialogService {
    constructor(private readonly controller: DialogController) {}

    get entries(): DialogEntry[] {
        return this.controller.entries;
    }

    confirm(options: ConfirmDialogOptions): Promise<true> {
        return this.controller.open<true>('confirm', { ...options });
    }

    confirmMessageKeys(msgKeys: {
        title?: string;
        text?: string;
        okButton?: string;
        cancelButton?: string;
        additionalText?: string;
        moreAdditionalText?: string;
        [key: string]: unknown;
    }, textParams?: Record<string, unknown>): Promise<true> {
        return this.controller.open<true>('confirm', {
            titleKey: msgKeys.titleKey || msgKeys.title,
            textKey: msgKeys.textKey || msgKeys.text,
            additionalTextKey: msgKeys.additionalText,
            moreAdditionalTextKey: msgKeys.moreAdditionalText,
            okKey: msgKeys.okButton || msgKeys.okKey,
            cancelKey: msgKeys.cancelButton || msgKeys.cancelKey,
            textParams
        });
    }

    information(options: InformationDialogOptions): Promise<true> {
        return this.controller.open<true>('information', { ...options });
    }

    prompt(options: PromptDialogOptions): Promise<string> {
        return this.controller.open<string>('prompt', { ...options });
    }

    edit(options: {
        titleKey?: string;
        labelKey?: string;
        value?: string;
        maxLength?: number;
        minLength?: number;
        isPassword?: boolean;
        isDate?: boolean;
        uniqueCheck?: (value: string) => Promise<unknown>;
        okAction?: (value: string) => Promise<unknown>;
    }): Promise<string> {
        return this.controller.open<string>('prompt', {
            titleKey: options.titleKey,
            labelKey: options.labelKey,
            value: options.value,
            maxLength: options.maxLength,
            minLength: options.minLength,
            required: (options.minLength || 0) > 0,
            inputType: options.isDate ? 'date' : options.isPassword ? 'password' : 'text',
            uniqueCheck: options.uniqueCheck,
            okAction: options.okAction
        });
    }

    editDomains(options: {
        titleKey?: string;
        labelKey?: string;
        value?: string;
        maxLength?: number;
        okAction?: (value: string) => Promise<unknown>;
    }): Promise<string> {
        return this.controller.open<string>('prompt', {
            titleKey: options.titleKey,
            labelKey: options.labelKey,
            value: options.value,
            maxLength: options.maxLength || 2048,
            inputType: 'textarea',
            rows: 6,
            required: true,
            okAction: options.okAction
        });
    }

    editFormat(options: {
        titleKey?: string;
        labelKey?: string;
        value: string;
        formats: string[];
        okAction?: (value: string) => Promise<unknown>;
    }): Promise<string> {
        return this.controller.open<string>('prompt', {
            titleKey: options.titleKey,
            labelKey: options.labelKey,
            value: options.value,
            inputType: 'select',
            options: options.formats.map((format) => ({
                labelKey: 'ADMINCONSOLE.FILTER_OVERVIEW.FORMAT_LIST.' + format,
                value: format
            })),
            okAction: options.okAction
        });
    }

    openPassword(enable: boolean, passwordRequired: boolean): Promise<unknown> {
        return this.controller.open('password', { enable, passwordRequired });
    }

    openUpdateLicense(): Promise<unknown> {
        return this.controller.open('updateLicense', {});
    }

    openConfigBackupExport(): Promise<unknown> {
        return this.controller.open('configBackupExport', {});
    }

    openConfigBackupImport(props: Record<string, unknown> = {}): Promise<unknown> {
        return this.controller.open('configBackupImport', { ...props });
    }

    openConfigBackupExportToDrive(): Promise<unknown> {
        return this.controller.open('configBackupExportToDrive', {});
    }

    openRegistrationReset(): Promise<unknown> {
        return this.controller.open('registrationReset', {});
    }

    openUpdateStartConfirm(): Promise<unknown> {
        return this.controller.open('updateStartConfirm', {});
    }

    openRebootNowConfirm(): Promise<unknown> {
        return this.controller.open('rebootNowConfirm', {});
    }

    openSetUpdateTime(config: unknown, updateIntervalHours: number): Promise<unknown> {
        return this.controller.open('setUpdateTime', { config, updateIntervalHours });
    }

    openUserAdd(user: unknown): Promise<any> {
        return this.controller.open('userAdd', { user });
    }

    openUserRoleEdit(user: unknown): Promise<any> {
        return this.controller.open('userRoleEdit', { user });
    }

    openUserAddDevice(user: unknown, devices: unknown[]): Promise<any[]> {
        return this.controller.open<any[]>('userAddDevice', { user, devices });
    }

    openAccessRestrictions(module: unknown): Promise<any> {
        return this.controller.open('accessRestrictions', { module });
    }

    openAccessContingent(module: unknown): Promise<any> {
        return this.controller.open('accessContingent', { module });
    }

    openAccessUsage(usageByDay: unknown): Promise<void> {
        return this.controller.open<void>('accessUsage', { usageByDay });
    }

    openFilterAdd(module: unknown, filterType: string): Promise<any> {
        return this.controller.open('filterAdd', { module, filterType });
    }

    openSetPin(user: unknown): Promise<any> {
        return this.controller.open('setPin', { user });
    }

    openPinResetConfirm(user: unknown): Promise<any> {
        return this.controller.open<any>('pinResetConfirm', { user });
    }

    openBlockerList(props: Record<string, unknown>): Promise<any> {
        return this.controller.open('blockerList', props);
    }

    openElementHidingRules(): Promise<any> {
        return this.controller.open('elementHidingRules', {});
    }

    openTrustedAppAdd(module: unknown): Promise<any> {
        return this.controller.open('trustedAppAdd', { module });
    }

    openAddDomainToApp(appModules: unknown, suggestions: unknown, selectedDomains: unknown): Promise<any> {
        return this.controller.open('addDomainToApp', { appModules, suggestions, selectedDomains });
    }

    openTrustedDomainAddEdit(module: unknown): Promise<any> {
        return this.controller.open('trustedDomainAddEdit', { module });
    }

    openSslTestOnce(props: Record<string, unknown>): Promise<any> {
        return this.controller.open('sslTestOnce', { ...props });
    }

    openSslExact(props: Record<string, unknown>): Promise<any> {
        return this.controller.open('sslExact', { ...props });
    }

    openDnsServer(entry: unknown, update: boolean, transport: string = 'custom'): Promise<any> {
        return this.controller.open('dnsServer', { entry, update, transport });
    }

    openDnsRecord(props: Record<string, unknown>): Promise<any> {
        return this.controller.open('dnsRecord', props);
    }

    openTorCountries(countryList: unknown, selectedList: unknown): Promise<string[]> {
        return this.controller.open<string[]>('torCountries', { countryList, selectedList });
    }

    openSslWizard(ssl: unknown, caOptions: unknown): Promise<any> {
        return this.controller.open('sslWizard', { ssl, caOptions });
    }

    openDomainIpRange(module: unknown): Promise<void> {
        return this.controller.open<void>('domainIpRange', { module });
    }

    openAnalysisDetails(details: unknown, content: string): Promise<void> {
        return this.controller.open<void>('analysisDetails', { details, content });
    }

    openNetworkMode(config: unknown): Promise<any> {
        return this.controller.open('networkMode', { config });
    }

    openNetworkContent(configuration: unknown, dnsEnabled: unknown): Promise<any> {
        return this.controller.open('networkContent', { configuration, dnsEnabled });
    }

    openExpertConfirm(eblockerIsDhcp: boolean): Promise<true> {
        return this.controller.open<true>('expertConfirm', { eblockerIsDhcp });
    }

    openVpnEdit(dialog: unknown, isProfileNew: boolean, profile: unknown, parsedOptions: unknown): Promise<any> {
        return this.controller.open('vpnEdit', { dialog, isProfileNew, profile, parsedOptions });
    }

    openVpnTest(profile: unknown): Promise<void> {
        return this.controller.open<void>('vpnTest', { profile });
    }

    openMobileSaveConfirm(props: Record<string, unknown>): Promise<any> {
        return this.controller.open('mobileSaveConfirm', props);
    }

    openTasksConfig(config: unknown, headers: unknown): Promise<any> {
        return this.controller.open('tasksConfig', { config, headers });
    }

    openTorActivation(showWarnings: boolean): Promise<boolean> {
        return this.controller.open<boolean>('torActivation', { showWarnings });
    }

    openMessageKeysDialog(msgKeys: MessageKeys & Record<string, unknown>): Promise<true> {
        return this.controller.open<true>('information', {
            titleKey: (msgKeys.titleKey as string) || (msgKeys.title as string),
            textKey: (msgKeys.textKey as string) || (msgKeys.text as string),
            okKey: (msgKeys.okButton as string) || (msgKeys.okKey as string),
            textKeys: Array.isArray(msgKeys.textKeys) ? msgKeys.textKeys as string[] : undefined
        });
    }
}
