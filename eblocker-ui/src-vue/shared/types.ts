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
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
export type Locale = 'en' | 'de';

export interface Settings {
    language?: string;
    country?: string;
    timezone?: string;
    clock24?: boolean;
}

export interface Device {
    isEblocker?: boolean;
    enabled?: boolean;
    isOnline?: boolean;
    isGateway?: boolean;
    ipAddress?: string;
    [key: string]: unknown;
}

export interface NetworkInfo {
    automatic?: boolean;
    ipAddress?: string;
    gateway?: string;
    userIpAddress?: string;
}

export interface ProductInfo {
    productId?: string;
    productName?: string;
    productFeatures?: string[];
    [key: string]: unknown;
}

export interface RegistrationInfo {
    deviceId?: string;
    deviceName?: string;
    registrationState?: string;
    licenseType?: string;
    deviceRegisteredBy?: string;
    productInfo?: ProductInfo;
    deviceRegisteredAt?: Date;
    licenseNotValidAfter?: Date;
    licenseExpired?: boolean;
    isRegistered?: boolean;
    licenseLifetime?: boolean;
    licenseAboutToExpire?: boolean;
    localMode?: boolean;
    [key: string]: unknown;
}

export interface AdviceDevice {
    showWelcomePage?: boolean;
    showBookmarkDialog?: boolean;
    [key: string]: unknown;
}
