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
import type { ApiClient } from '../../shared/api/http';
import type { Device, NetworkInfo, RegistrationInfo, Settings } from '../../shared/types';

export class SetupServices {
    constructor(private readonly api: ApiClient) {}

    async loadSettings(): Promise<Settings | null> {
        try {
            const response = await this.api.get<Settings>('/api/settings');
            return response.data || {};
        } catch (error) {
            console.error('Cannot load settings: ', error);
            return null;
        }
    }

    async loadDevices(): Promise<Device[]> {
        try {
            const response = await this.api.get<Device[]>('/devices');
            return Array.isArray(response.data) ? response.data : [];
        } catch (error) {
            console.error('Unable to get devices: ', error);
            return [];
        }
    }

    async loadNetworkInfo(): Promise<NetworkInfo | null> {
        try {
            const response = await this.api.get<NetworkInfo>('/network/setupPageInfo');
            return response.data || {};
        } catch (error) {
            console.error('Unable to get network status: ', error);
            return null;
        }
    }

    async loadLicenseStatus(): Promise<RegistrationInfo | null> {
        try {
            const response = await this.api.get<RegistrationInfo>('/registration');
            return response.data || {};
        } catch (error) {
            console.error('Unable to get license status: ', error);
            return null;
        }
    }

    async prepareConsoleUrl(): Promise<string | null> {
        try {
            const scheme = typeof window !== 'undefined' ? window.location.protocol : '';
            const response = await this.api.get<unknown>('/controlbar/console/ip', {
                headers: { Scheme: scheme }
            });
            if (typeof response.data === 'string') {
                return response.data;
            }
        } catch (error) {
            console.error('Error while getting server url ', error);
        }
        return null;
    }
}
