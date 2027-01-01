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
import type { ApiResponse } from '../../shared/api/http';
import type { I18n } from '../../shared/i18n';
import type { NotificationStore } from '../../shared/notifications/NotificationStore';
import type { AdminApiClient } from './AdminApi';
import type { DeviceService } from './devices';
import { formatLocaleDate } from './utils';
import { normalizeSuggestionDevices, normalizeSuggestionMetadata, toMillis } from './sslExceptions';
import type { Logger } from '../logger';
import type { SslSettings, TrustedAppModule } from '../types';

const PATH_SSL_STATUS = '/api/adminconsole/ssl/status';
const PATH_ATA_STATUS = '/api/adminconsole/ata/status';
const PATH_SSL_STATUS_RENEWAL = '/api/adminconsole/ssl/status/renewal';
const PATH_SSL_ROOTCA = '/api/adminconsole/ssl/rootca';
const PATH_SSL_ROOTCA_OPTIONS = PATH_SSL_ROOTCA + '/options';
const PATH_SSL_CERT_STATUS = '/api/adminconsole/ssl/certs/status';
const PATH_SSL_WHITELIST = '/api/adminconsole/ssl/whitelist';
const PATH_SSL_ERRORS = '/api/adminconsole/ssl/errors';
const PATH_SSL_RECORDING = '/api/adminconsole/ssl/errors/recording';
const PATH_APPS = '/api/adminconsole/trusteddomains/onlyenabled';

function createInitialSslSettings(): SslSettings {
    return {
        enabled: true,
        step: 0,
        generateCa: false,
        renew: false,
        certificatesReady: false,
        waitingForCertificates: false,
        rootCertificate: {},
        renewalCertificateReady: false,
        recordingEnabled: true,
        display: {}
    };
}

export class SslService {
    readonly state = reactive<SslSettings>(createInitialSslSettings());
    private sslStatusCache: Promise<ApiResponse<boolean>> | undefined;

    constructor(
        private readonly api: AdminApiClient,
        private readonly i18n: I18n,
        private readonly notifications: NotificationStore,
        private readonly logger: Logger
    ) {}

    getStatus(reload: boolean = false): Promise<ApiResponse<boolean>> {
        if (this.sslStatusCache && !reload) {
            return this.sslStatusCache;
        }
        const promise = this.api.get<boolean>(PATH_SSL_STATUS).then((response) => {
            this.state.enabled = response.data === true;
            return response;
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.SSL.ERROR_SERVICE_SSL_GET_STATUS', error);
            this.sslStatusCache = undefined;
            throw error;
        });
        this.sslStatusCache = promise;
        return promise;
    }

    invalidateCache(): void {
        this.sslStatusCache = undefined;
    }

    getUpdatedSettingsRenewalStatus(): Promise<SslSettings> {
        return this.api.get<Record<string, any>>(PATH_SSL_STATUS_RENEWAL).then((response) => {
            const data = response.data || {};
            this.state.renewalCertificateReady = data.renewalCertificateAvailable === true;
            const dateFormat = 'ADMINCONSOLE.SSL_STATUS.DATE_FORMAT';
            const currentCertificate = data.currentCertificate;
            if (currentCertificate && currentCertificate.distinguishedName) {
                this.state.display.cn = currentCertificate.distinguishedName.commonName;
                this.state.display.validityNotBefore = formatLocaleDate(currentCertificate.notBefore, dateFormat, this.i18n);
                this.state.display.validityNotAfter = formatLocaleDate(currentCertificate.notAfter, dateFormat, this.i18n);
            }
            const renewalCertificate = data.renewalCertificate;
            if (renewalCertificate && renewalCertificate.distinguishedName) {
                this.state.display.renewalCn = renewalCertificate.distinguishedName.commonName;
                this.state.display.renewalValidityNotBefore = formatLocaleDate(renewalCertificate.notBefore, dateFormat, this.i18n);
                this.state.display.renewalValidityNotAfter = formatLocaleDate(renewalCertificate.notAfter, dateFormat, this.i18n);
            }
            this.state.caRenewWeeks = data.caRenewWeeks;
            return this.getSslSettings();
        }).catch((error) => {
            this.logger.error('Error loading SSL renewal status', error);
            throw error;
        });
    }

    setStatus(status: { enabled: boolean; caOptions?: unknown }): Promise<ApiResponse<unknown>> {
        return this.api.post(PATH_SSL_STATUS, status).then((response) => {
            this.state.enabled = status.enabled;
            return response;
        }).finally(() => {
            this.invalidateCache();
        });
    }

    setAtaStatus(status: boolean): Promise<boolean> {
        return this.api.post<boolean>(PATH_ATA_STATUS, status).then((response) => response.data);
    }

    getAtaStatus(): Promise<boolean> {
        return this.api.get<boolean>(PATH_ATA_STATUS).then((response) => response.data);
    }

    setRootCa(caOptions: unknown): Promise<ApiResponse<Record<string, any>>> {
        return this.api.post<Record<string, any>>(PATH_SSL_ROOTCA, caOptions);
    }

    getRootCa(): Promise<ApiResponse<Record<string, any>>> {
        return this.api.get<Record<string, any>>(PATH_SSL_ROOTCA).then((response) => {
            const cert = { ...response.data };
            this.state.rootCertificate = cert;
            const dateFormat = 'ADMINCONSOLE.SSL_STATUS.DATE_FORMAT';
            cert.notAfter = formatLocaleDate(cert.notAfter, dateFormat, this.i18n);
            this.state.rootCertificate = cert;
            return { ...response, data: cert };
        });
    }

    getRootCaOptions(): Promise<ApiResponse<Record<string, any>>> {
        return this.api.get(PATH_SSL_ROOTCA_OPTIONS);
    }

    getSslCertStatus(): Promise<ApiResponse<boolean>> {
        return this.api.get<boolean>(PATH_SSL_CERT_STATUS).then((response) => {
            this.state.certificatesReady = response.data === true;
            return response;
        });
    }

    getAllWhitelistedDomains(): Promise<Record<string, string[]>> {
        return this.api.get<TrustedAppModule[]>(PATH_APPS).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.SSL.ERROR_SERVICE_SSL_GETWHITELISTEDDOMAINS_APPS', error);
            return { data: [] } as unknown as ApiResponse<TrustedAppModule[]>;
        }).then((response) => {
            const whitelistedDomainsIps: Record<string, string[]> = {};
            const data = response && Array.isArray(response.data) ? response.data : [];
            data.forEach((appModule) => {
                const name = typeof appModule.name === 'string' && appModule.name !== '' ? appModule.name : '-';
                const domainIps = Array.isArray(appModule.whitelistedDomainsIps) ? appModule.whitelistedDomainsIps : [];
                domainIps.forEach((domainIp) => {
                    if (domainIp !== undefined && domainIp !== null) {
                        if (!(domainIp in whitelistedDomainsIps)) {
                            whitelistedDomainsIps[domainIp] = [];
                        }
                        whitelistedDomainsIps[domainIp].push(name);
                    }
                });
            });
            return whitelistedDomainsIps;
        });
    }

    parseAndSave(module: Record<string, any>): Promise<any> {
        if (typeof module.domainsText === 'string') {
            module.domains = module.domainsText.split('\n');
        }
        return this.save(module);
    }

    save(module: Record<string, any>): Promise<any> {
        return this.api.post(PATH_SSL_WHITELIST, module).then((response) => response.data)
            .finally(() => this.invalidateCache());
    }

    getErrors(): Promise<ApiResponse<Record<string, any>>> {
        return this.api.get(PATH_SSL_ERRORS);
    }

    clearErrors(): Promise<ApiResponse<unknown>> {
        return this.api.delete(PATH_SSL_ERRORS);
    }

    getSslErrorRecordingEnabled(): Promise<ApiResponse<{ enabled?: boolean }>> {
        return this.api.get<{ enabled?: boolean }>(PATH_SSL_RECORDING).then((response) => {
            this.state.recordingEnabled = response.data ? response.data.enabled === true : false;
            return response;
        });
    }

    setSslErrorRecordingEnabled(enabled: boolean): Promise<ApiResponse<{ enabled?: boolean }>> {
        return this.api.put<{ enabled?: boolean }>(PATH_SSL_RECORDING, { enabled }).then((response) => {
            this.state.recordingEnabled = response.data ? response.data.enabled === true : false;
            return response;
        });
    }

    getSslSettings(): SslSettings {
        return JSON.parse(JSON.stringify({
            ...this.state,
            display: { ...this.state.display },
            rootCertificate: { ...this.state.rootCertificate }
        })) as SslSettings;
    }

    setSslSettings(settings: SslSettings): void {
        Object.keys(settings).forEach((key) => {
            (this.state as Record<string, unknown>)[key] = (settings as Record<string, unknown>)[key];
        });
    }
}

const TRUSTED_APPS_PATH = '/api/adminconsole/trustedapps';

export class TrustedAppsService {
    private trustedAppsCache: Promise<{ data: TrustedAppModule[] }> | undefined;

    constructor(
        private readonly api: AdminApiClient,
        private readonly i18n: I18n,
        private readonly logger: Logger
    ) {}

    get(id: number): Promise<ApiResponse<TrustedAppModule>> {
        return this.api.get(TRUSTED_APPS_PATH + '/id/' + id);
    }

    uniqueName(name: string, id?: number | string): Promise<unknown> {
        const url = TRUSTED_APPS_PATH + '/unique?name=' + encodeURIComponent(name) +
            (id !== undefined && id !== null ? '&id=' + encodeURIComponent(String(id)) : '');
        return this.api.get(url);
    }

    getAll(reload: boolean = false): Promise<{ data: TrustedAppModule[] }> {
        if (this.trustedAppsCache && !reload) {
            return this.trustedAppsCache;
        }
        const promise = this.api.get<TrustedAppModule[]>(TRUSTED_APPS_PATH + '/all').then((response) => {
            return { data: this.initModules(response.data || []) };
        }).catch((error) => {
            this.trustedAppsCache = undefined;
            throw error;
        });
        this.trustedAppsCache = promise;
        return promise;
    }

    invalidateCache(): void {
        this.trustedAppsCache = undefined;
    }

    private initModules(modules: TrustedAppModule[]): TrustedAppModule[] {
        return modules.map((module) => this.initModule(module));
    }

    initModule(param: TrustedAppModule): TrustedAppModule {
        const module: TrustedAppModule = JSON.parse(JSON.stringify(param));
        module.whitelistedDomainsIps = Array.isArray(module.whitelistedDomainsIps) ? module.whitelistedDomainsIps : [];
        module.blacklistedDomains = Array.isArray(module.blacklistedDomains) ? module.blacklistedDomains : [];
        module.domainsIps = module.whitelistedDomainsIps.join('\n');
        const langId = this.i18n.locale.value;
        if (module.description && typeof module.description === 'object' && module.description[langId] !== undefined) {
            module.localizedDescription = module.description[langId];
        }
        return module;
    }

    deleteById(id: number | undefined): Promise<ApiResponse<unknown>> {
        return this.deleteOrReset(id);
    }

    reset(id: number | undefined): Promise<ApiResponse<unknown>> {
        return this.deleteOrReset(id);
    }

    private deleteOrReset(id: number | undefined): Promise<ApiResponse<unknown>> {
        return this.api.delete(TRUSTED_APPS_PATH + '/id/' + id).then((response) => {
            this.invalidateCache();
            return response;
        });
    }

    toggleAppModule(module: TrustedAppModule): Promise<ApiResponse<unknown>> {
        return this.api.put(TRUSTED_APPS_PATH + '/enable', {
            setEnabled: '' + module.enabled,
            id: '' + module.id
        });
    }

    parseAndSave(module: TrustedAppModule): Promise<ApiResponse<TrustedAppModule>> {
        module.whitelistedDomainsIps = [];
        if (module.domainsIps !== undefined) {
            const lines = module.domainsIps.split('\n');
            lines.forEach((line) => {
                const domainIp = line.trim();
                if (domainIp.length > 0) {
                    module.whitelistedDomainsIps!.push(domainIp);
                }
            });
        }
        if (!module.description) {
            module.description = {};
        }
        const lang = this.i18n.locale.value;
        module.description[lang] = module.localizedDescription || '';
        if (!module.description.en) {
            module.description.en = module.localizedDescription || '';
        }
        if (!module.description.de) {
            module.description.de = module.localizedDescription || '';
        }
        return this.save(module);
    }

    save(module: TrustedAppModule): Promise<ApiResponse<TrustedAppModule>> {
        const request = module.id !== undefined
            ? this.api.put<TrustedAppModule>(TRUSTED_APPS_PATH + '/id/' + module.id, module)
            : this.api.post<TrustedAppModule>(TRUSTED_APPS_PATH + '/id', module);
        return request.then((response) => {
            const result = { ...response, data: this.initModule(response.data || module) };
            this.invalidateCache();
            return result;
        });
    }
}

const TRUSTED_DOMAINS_PATH = '/api/adminconsole/trusteddomains/';
const SINGLE_ENTRIES_USER_DEFINED_MODULE_ID = 9998;

export class TrustedDomainsService {
    private trustedDomainsCache: Promise<ApiResponse<TrustedAppModule[]>> | undefined;

    constructor(private readonly api: AdminApiClient) {}

    getEnabledDomains(reload: boolean = false): Promise<ApiResponse<TrustedAppModule[]>> {
        if (this.trustedDomainsCache && !reload) {
            return this.trustedDomainsCache;
        }
        const promise = this.api.get<TrustedAppModule[]>(TRUSTED_DOMAINS_PATH + 'onlyenabled').catch((error) => {
            this.trustedDomainsCache = undefined;
            throw error;
        });
        this.trustedDomainsCache = promise;
        return promise;
    }

    invalidateCache(): void {
        this.trustedDomainsCache = undefined;
    }

    deleteDomain(url: Record<string, unknown>): Promise<ApiResponse<unknown>> {
        return this.api.put(TRUSTED_DOMAINS_PATH + 'delete', url).finally(() => {
            this.invalidateCache();
        });
    }

    deleteAllDomains(urls: Array<Record<string, unknown>>): Promise<ApiResponse<unknown>> {
        return this.api.put(TRUSTED_DOMAINS_PATH + 'deleteall', urls).finally(() => {
            this.invalidateCache();
        });
    }

    isSingleEntriesModule(module: TrustedAppModule): boolean {
        return module.id === SINGLE_ENTRIES_USER_DEFINED_MODULE_ID;
    }
}

export interface SslSuggestions {
    domainsIps: Array<Record<string, any>>;
    modules: Array<Record<string, any>>;
}

export class SslSuggestionsService {
    private suggestions: SslSuggestions | undefined;

    constructor(
        private readonly trustedApps: TrustedAppsService,
        private readonly devices: DeviceService,
        private readonly ssl: SslService
    ) {}

    getSuggestions(): SslSuggestions | undefined {
        return this.suggestions;
    }

    resetSuggestions(): void {
        this.suggestions = { domainsIps: [], modules: [] };
    }

    loadSuggestions(): Promise<SslSuggestions> {
        return Promise.all([
            this.trustedApps.getAll(),
            this.devices.getAll(),
            this.ssl.getErrors()
        ]).then(([appsResponse, devicesResponse, errorsResponse]) => {
            const modulesById: Record<string, TrustedAppModule> = {};
            appsResponse.data.forEach((module) => {
                modulesById[String(module.id)] = module;
            });
            const devicesById: Record<string, Record<string, any>> = {};
            devicesResponse.data.forEach((device) => {
                devicesById[String(device.id)] = device as Record<string, any>;
            });
            const data = (errorsResponse.data || {}) as { domains?: Record<string, any>; modules?: Record<string, any> };
            const getDeviceNameById = (id: unknown): string => {
                const device = devicesById[String(id)];
                return device ? device.displayName : String(id);
            };
            const lookupDevice = (id: string): Record<string, any> | undefined => devicesById[String(id)];
            const domainsIps: Array<Record<string, any>> = [];
            if (data.domains) {
                Object.keys(data.domains).forEach((domainIp) => {
                    const entry = data.domains![domainIp] || {};
                    const metadata = normalizeSuggestionMetadata(entry as Record<string, unknown>);
                    const deviceList = normalizeSuggestionDevices(entry.devices, entry.deviceIds, lookupDevice);
                    const host = typeof entry.domain === 'string' && entry.domain.length > 0 ? entry.domain : domainIp;
                    const kind = entry.kind === 'IP' || entry.kind === 'HOST'
                        ? entry.kind
                        : (/^(\d{1,3}\.){3}\d{1,3}$/.test(host) || host.includes(':') ? 'IP' : 'HOST');
                    domainsIps.push({
                        domainIp,
                        domain: host,
                        kind,
                        devices: (entry.deviceIds || []).map(getDeviceNameById).join('\n'),
                        deviceIds: Array.isArray(entry.deviceIds) ? entry.deviceIds.map((id: unknown) => String(id)) : [],
                        deviceList,
                        errors: metadata.errors,
                        rawErrors: metadata.rawErrors,
                        occurrenceCount: metadata.occurrenceCount,
                        occurrences: metadata.occurrences,
                        firstOccurrence: metadata.firstOccurrence,
                        lastOccurrence: toMillis(entry.lastOccurrence),
                        windowDays: metadata.windowDays,
                        existingRules: metadata.existingRules,
                        activeTest: metadata.activeTest,
                        dismissed: metadata.dismissed
                    });
                });
            }
            const modules: Array<Record<string, any>> = [];
            if (data.modules) {
                Object.keys(data.modules).forEach((id) => {
                    const entry = data.modules![id] || {};
                    const module = modulesById[id];
                    if (module) {
                        const metadata = normalizeSuggestionMetadata(entry as Record<string, unknown>);
                        const deviceList = normalizeSuggestionDevices(entry.devices, entry.deviceIds, lookupDevice);
                        modules.push({
                            id,
                            name: module.name,
                            enabled: module.enabled,
                            devices: (entry.deviceIds || []).map(getDeviceNameById).join('\n'),
                            domainsIps: (entry.domains || []).join('\n'),
                            deviceIds: Array.isArray(entry.deviceIds) ? entry.deviceIds.map((deviceId: unknown) => String(deviceId)) : [],
                            deviceList,
                            errors: metadata.errors,
                            rawErrors: metadata.rawErrors,
                            occurrenceCount: metadata.occurrenceCount,
                            occurrences: metadata.occurrences,
                            firstOccurrence: metadata.firstOccurrence,
                            lastOccurrence: toMillis(entry.lastOccurrence),
                            windowDays: metadata.windowDays,
                            existingRules: metadata.existingRules,
                            dismissed: metadata.dismissed
                        });
                    }
                });
            }
            this.suggestions = { domainsIps, modules };
            return this.suggestions;
        });
    }
}
