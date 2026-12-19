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
import { ApiError, type ApiResponse } from '../../shared/api/http';
import type { NotificationStore } from '../../shared/notifications/NotificationStore';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';
import type { ProductInfo, RegistrationData, RegistrationInfo } from '../types';

const REGISTRATION_PATH = '/api/adminconsole/registration';
const REGISTRATION_CONFIG = { timeoutMs: 3000 };
const SETUP_PATH = '/api/adminconsole/setup/';
const TOS_PATH = '/api/adminconsole/tos';
const CUSTOMER_INFO_PATH = '/api/adminconsole/customerInfo';
const UPSELL_PATH = '/api/adminconsole/upsellInfo/';

export interface TosView {
    licenseText?: string;
    licenseDate?: number;
    licenseVersion?: string;
}

export interface SetupInfo {
    setupRequired?: boolean;
    registrationAvailable?: boolean;
    localMode?: boolean;
    tosContainer?: { text?: Record<string, string>; date?: string; version?: string };
    [key: string]: unknown;
}

function normalizeFeatures(productInfo: ProductInfo | undefined): ProductInfo {
    const info: ProductInfo = productInfo && typeof productInfo === 'object' ? { ...productInfo } : {};
    if (!Array.isArray(info.productFeatures)) {
        info.productFeatures = [];
    }
    return info;
}

function buildTosView(tosContainer: unknown, langKey: string): TosView {
    const result: TosView = {};
    if (tosContainer && typeof tosContainer === 'object') {
        const container = tosContainer as { text?: Record<string, string>; date?: string; version?: string };
        if (container.text && typeof container.text === 'object' && typeof container.text[langKey] === 'string') {
            // Kept as plain text; views must never render this through v-html.
            result.licenseText = container.text[langKey];
        }
        if (typeof container.date === 'string') {
            result.licenseDate = Date.parse(container.date);
        }
        if (typeof container.version === 'string') {
            result.licenseVersion = container.version;
        }
    }
    return result;
}

export class RegistrationService {
    private productInfo: ProductInfo | undefined;
    private registrationInfo: RegistrationInfo | undefined;
    private cachedRegistration: Promise<ApiResponse<RegistrationData>> | undefined;

    constructor(
        private readonly api: AdminApiClient,
        private readonly notifications: NotificationStore,
        private readonly logger: Logger
    ) {}

    loadRegistrationInfo(reload: boolean = false): Promise<ApiResponse<RegistrationData>> {
        if (this.cachedRegistration && !reload) {
            return this.cachedRegistration;
        }
        const promise = this.api.get<RegistrationData>(REGISTRATION_PATH, REGISTRATION_CONFIG).then((response) => {
            const data = response.data || {};
            this.productInfo = normalizeFeatures(data.productInfo);
            data.productInfo = this.productInfo;
            this.registrationInfo = this.setRegistrationData(data);
            return response;
        }).catch((error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting product info from eBlocker failed with status ' + status + ' - ' + String(data));
            this.cachedRegistration = undefined;
            throw data !== undefined ? data : error;
        });
        this.cachedRegistration = promise;
        return promise;
    }

    invalidateCache(): void {
        this.cachedRegistration = undefined;
    }

    private setRegistrationData(registrationData: RegistrationData): RegistrationInfo {
        const now = new Date();
        const info: RegistrationInfo = {
            deviceId: registrationData.deviceId,
            deviceName: registrationData.deviceName,
            registrationState: registrationData.registrationState,
            licenseType: registrationData.licenseType,
            deviceRegisteredBy: registrationData.deviceRegisteredBy,
            productInfo: registrationData.productInfo
        };
        if (registrationData.deviceRegisteredAt !== undefined && registrationData.deviceRegisteredAt !== null) {
            info.deviceRegisteredAt = new Date(registrationData.deviceRegisteredAt);
        }
        if (registrationData.licenseNotValidAfter !== undefined && registrationData.licenseNotValidAfter !== null) {
            info.licenseNotValidAfter = new Date(registrationData.licenseNotValidAfter);
            info.licenseExpired = info.licenseNotValidAfter < now;
        }
        info.isRegistered = registrationData.registrationState === 'OK' ||
            registrationData.registrationState === 'OK_UNREGISTERED';
        info.licenseLifetime = registrationData.licenseLifetime;
        info.licenseAboutToExpire = registrationData.licenseAboutToExpire;
        info.localMode = registrationData.localMode === true;
        info.postRegistrationInformation = registrationData.postRegistrationInformation;
        return info;
    }

    async register(registrationUserData: Record<string, unknown>): Promise<RegistrationInfo | ApiResponse<Record<string, unknown>>> {
        try {
            const response = await this.api.post<Record<string, unknown>>(REGISTRATION_PATH, registrationUserData);
            const data = response.data || {};
            if (!data.needsConfirmation) {
                return this.setRegistrationData(data as RegistrationData);
            }
            this.logger.info('User confirmation is required to proceed with registration.');
            return response;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.info('status code received while registering: ' + status);
            let errorKey = typeof data === 'string' && data.length > 0
                ? data.toUpperCase().replace(/\./g, '_')
                : '';
            if (status === 400) {
                if (errorKey === '') {
                    errorKey = 'FILL_IN_ALL_FIELDS';
                }
            } else {
                this.notifications.error('ADMINCONSOLE.SERVICE.REGISTRATION.ERROR_REGISTRATION_NOT_POSSIBLE', error);
                errorKey = 'REGISTRATION_NOT_POSSIBLE';
            }
            throw errorKey;
        } finally {
            this.invalidateCache();
        }
    }

    hasProductKey(key: string): boolean {
        if (key === 'WOL') {
            return true;
        }
        const features = (this.productInfo && this.productInfo.productFeatures) || [];
        return features.indexOf(key) > -1;
    }

    isEvaluationLicense(): boolean {
        const features = (this.productInfo && this.productInfo.productFeatures) || [];
        return features.some((feature) => typeof feature === 'string' && feature.substring(0, 4) === 'EVL_');
    }

    getProductInfo(): ProductInfo | undefined {
        return this.productInfo;
    }

    getRegistrationInfo(): RegistrationInfo | undefined {
        return this.registrationInfo;
    }

    isRegistered(): boolean {
        return this.registrationInfo !== undefined && this.registrationInfo.isRegistered === true;
    }

    isLocalMode(): boolean {
        return this.registrationInfo !== undefined && this.registrationInfo.localMode === true;
    }

    reset(): Promise<ApiResponse<unknown>> {
        return this.api.delete(REGISTRATION_PATH).then((response) => {
            this.invalidateCache();
            return response;
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.REGISTRATION.ERROR_RESET', error);
            throw error;
        });
    }
}

export class SetupService {
    private infoCache: Promise<ApiResponse<SetupInfo>> | undefined;
    private setupExecuted = false;

    constructor(private readonly api: AdminApiClient) {}

    getInfo(reload: boolean = false): Promise<ApiResponse<SetupInfo>> {
        if (this.infoCache && !reload) {
            return this.infoCache;
        }
        const promise = this.api.get<SetupInfo>(SETUP_PATH + 'info').catch((error) => {
            this.infoCache = undefined;
            throw error;
        });
        this.infoCache = promise;
        return promise;
    }

    async getTos(langKey: string): Promise<TosView> {
        const response = await this.getInfo();
        const setupInfo = response.data || {};
        return buildTosView(setupInfo.tosContainer, langKey);
    }

    async getTosHtml(langKey: string): Promise<TosView> {
        return this.getTos(langKey);
    }

    hasSetupBeenExecuted(value?: boolean): boolean {
        if (value !== undefined) {
            this.setupExecuted = value;
        }
        return this.setupExecuted;
    }
}

export class TosService {
    private tosCache: Promise<ApiResponse<{ text?: Record<string, string>; date?: string; version?: string }>> | undefined;

    constructor(private readonly api: AdminApiClient) {}

    loadTos(): Promise<ApiResponse<{ text?: Record<string, string>; date?: string; version?: string }>> {
        if (this.tosCache) {
            return this.tosCache;
        }
        const promise = this.api.get<{ text?: Record<string, string>; date?: string; version?: string }>(TOS_PATH)
            .catch((error) => {
                this.tosCache = undefined;
                throw error;
            });
        this.tosCache = promise;
        return promise;
    }

    async getTos(langKey: string): Promise<TosView> {
        const response = await this.loadTos();
        return buildTosView(response.data, langKey);
    }

    async getTosHtml(langKey: string): Promise<TosView> {
        return this.getTos(langKey);
    }
}

export class CustomerInfoService {
    constructor(private readonly api: AdminApiClient) {}

    getCustomerInfo(): Promise<ApiResponse<unknown>> {
        return this.api.get(CUSTOMER_INFO_PATH);
    }

    save(customerInfo: Record<string, unknown>): Promise<ApiResponse<unknown>> {
        return this.api.post(CUSTOMER_INFO_PATH, customerInfo);
    }

    remove(): Promise<ApiResponse<unknown>> {
        return this.api.delete(CUSTOMER_INFO_PATH);
    }
}

export class UpsellService {
    constructor(private readonly api: AdminApiClient) {}

    getUpsellInfo(requestedFeature: string): Promise<ApiResponse<{ upsellInfoList?: Array<Record<string, unknown>> }>> {
        return this.api.get(UPSELL_PATH + encodeURIComponent(requestedFeature));
    }
}
