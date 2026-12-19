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
import { ApiError, type ApiClient } from '../../shared/api/http';
import type { ProductInfo, RegistrationInfo } from '../../shared/types';
import type { Logger } from '../logger';
import type { ControlbarRegistrationInfo } from '../types';

interface RawRegistrationResponse {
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
    [key: string]: unknown;
}

export class RegistrationService {
    private productInfo: ProductInfo = { productFeatures: [] };
    private registrationInfo: ControlbarRegistrationInfo | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    async getProductInfo(): Promise<ProductInfo> {
        try {
            const response = await this.api.get<RawRegistrationResponse>('/api/controlbar/registration', {
                timeoutMs: 3000
            });
            const data = response.data || {};
            const productInfo: ProductInfo = data.productInfo ? { ...data.productInfo } : {};
            if (!Array.isArray(productInfo.productFeatures)) {
                productInfo.productFeatures = [];
            }
            this.productInfo = productInfo;
            this.registrationInfo = this.setRegistrationData(data);
            return productInfo;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting product info from eBlocker failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    private setRegistrationData(registrationData: RawRegistrationResponse): ControlbarRegistrationInfo {
        const now = new Date();
        const registrationInfo: ControlbarRegistrationInfo = {
            deviceId: registrationData.deviceId,
            deviceName: registrationData.deviceName,
            registrationState: registrationData.registrationState,
            licenseType: registrationData.licenseType,
            deviceRegisteredBy: registrationData.deviceRegisteredBy,
            productInfo: registrationData.productInfo
        };
        if (registrationData.deviceRegisteredAt !== undefined) {
            registrationInfo.deviceRegisteredAt = new Date(registrationData.deviceRegisteredAt as string | number);
        } else {
            registrationInfo.deviceRegisteredAt = undefined;
        }
        if (registrationData.licenseNotValidAfter !== undefined) {
            registrationInfo.licenseNotValidAfter = new Date(registrationData.licenseNotValidAfter as string | number);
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

    /**
     * @param key FAM, PRO, BAS or WOL
     * Case WOL: return true, in case WOL is not (yet) in database
     */
    hasProductKey(key: string): boolean {
        if (key === 'WOL') {
            return true;
        }
        const features = this.productInfo.productFeatures || [];
        return features.indexOf(key) > -1;
    }

    getRegistrationInfo(): RegistrationInfo | undefined {
        return this.registrationInfo;
    }
}
