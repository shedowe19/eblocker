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
import type { ApiClient, ApiResponse } from '../../shared/api/http';
import type { Logger } from '../logger';
import type { VpnProfile, VpnStatus } from '../types';

const PATH = '/api/vpn/profiles';

export class VpnService {
    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getVpnProfiles(): Promise<ApiResponse<VpnProfile[]>> {
        return this.api.get<VpnProfile[]>(PATH);
    }

    async getVpnStatus(profileId: number): Promise<ApiResponse<VpnStatus>> {
        try {
            return await this.api.get<VpnStatus>(PATH + '/' + profileId + '/status');
        } catch (error) {
            this.logger.error('Error loading VPN status ', error);
            throw error;
        }
    }

    async getVpnStatusByDevice(device: string): Promise<ApiResponse<VpnStatus>> {
        try {
            return await this.api.get<VpnStatus>(PATH + '/status/' + device);
        } catch (error) {
            this.logger.error('Error loading VPN device status ', error);
            throw error;
        }
    }

    async setVpnDeviceStatus(
        profileId: number,
        device: string,
        activate: boolean
    ): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.put<unknown>(PATH + '/' + profileId + '/status/' + device, activate);
        } catch (error) {
            this.logger.error('Error setting VPN device status ', error);
            throw error;
        }
    }
}
