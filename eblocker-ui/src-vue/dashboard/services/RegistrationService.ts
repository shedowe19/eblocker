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
import { ApiError, type ApiClient, type ApiResponse } from '../../shared/api/http';
import type { ProductInfo } from '../../shared/types';
import type { Logger } from '../logger';
import type { DashboardRegistrationInfo } from '../types';
import { DataCache } from './DataCaching';

const PATH = '/api/registrationdata';
const CONFIG = { timeoutMs: 3000 };

interface RawRegistrationData extends Record<string, unknown> {
    deviceId?: string;
    deviceName?: string;
    registrationState?: string;
    licenseType?: string;
    deviceRegisteredBy?: string;
    productInfo?: ProductInfo;
    deviceRegisteredAt?: string | number | null;
    licenseNotValidAfter?: string | number | null;
    licenseLifetime?: boolean;
    licenseAboutToExpire?: boolean;
}

export class RegistrationService {
    private readonly cache = new DataCache();
    private productInfo: ProductInfo = { productFeatures: [] };
    private registrationInfo: DashboardRegistrationInfo | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    loadProductInfo(reload?: boolean): Promise<ApiResponse<RawRegistrationData>> {
        return this.cache.load(reload, async () => {
            const response = await this.api.get<RawRegistrationData>(PATH, CONFIG);
            const data = response.data && typeof response.data === 'object' ? response.data : {};
            const productInfo: ProductInfo = data.productInfo ? { ...data.productInfo } : {};
            if (!Array.isArray(productInfo.productFeatures)) {
                productInfo.productFeatures = [];
            }
            this.productInfo = productInfo;
            this.registrationInfo = this.setRegistrationData(data, productInfo);
            return { ...response, data };
        }, (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting registration info failed with status ' + status + ' - ' + String(data));
        });
    }

    getProductInfo(): ProductInfo {
        return this.productInfo;
    }

    getRegistrationInfo(): DashboardRegistrationInfo | undefined {
        return this.registrationInfo;
    }

    hasProductKey(key: string): boolean {
        if (key === 'WOL') {
            return true;
        }
        const features = this.productInfo.productFeatures || [];
        return features.indexOf(key) > -1;
    }

    private setRegistrationData(registrationData: RawRegistrationData, productInfo: ProductInfo): DashboardRegistrationInfo {
        const now = new Date();
        const registrationInfo: DashboardRegistrationInfo = {
            deviceId: registrationData.deviceId,
            deviceName: registrationData.deviceName,
            registrationState: registrationData.registrationState,
            licenseType: registrationData.licenseType,
            deviceRegisteredBy: registrationData.deviceRegisteredBy,
            productInfo
        };
        registrationInfo.deviceRegisteredAt = registrationData.deviceRegisteredAt !== undefined && registrationData.deviceRegisteredAt !== null
            ? new Date(registrationData.deviceRegisteredAt)
            : undefined;
        if (registrationData.licenseNotValidAfter !== undefined && registrationData.licenseNotValidAfter !== null) {
            registrationInfo.licenseNotValidAfter = new Date(registrationData.licenseNotValidAfter);
            registrationInfo.licenseExpired = registrationInfo.licenseNotValidAfter < now;
        } else {
            registrationInfo.licenseNotValidAfter = undefined;
        }
        registrationInfo.isRegistered = registrationData.registrationState === 'OK' ||
            registrationData.registrationState === 'OK_UNREGISTERED';
        registrationInfo.licenseLifetime = registrationData.licenseLifetime;
        registrationInfo.licenseAboutToExpire = registrationData.licenseAboutToExpire;
        return registrationInfo;
    }
}
