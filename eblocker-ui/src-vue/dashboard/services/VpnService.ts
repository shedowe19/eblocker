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
import type { Logger } from '../logger';
import type { VpnProfile, VpnStatus } from '../types';
import { DataCache, KeyedDataCache } from './DataCaching';

const PATH = '/api/dashboard/vpn/profiles';

export class VpnService {
    private readonly profilesCache = new DataCache();
    private readonly statusByDeviceCache = new KeyedDataCache();
    private syncTimer: ReturnType<typeof setInterval> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getVpnProfiles(reload?: boolean): Promise<ApiResponse<VpnProfile[]>> {
        return this.profilesCache.load(reload, () => this.api.get<VpnProfile[]>(PATH), (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting the VPN profile failed with status ' + status + ' - ' + String(data));
        });
    }

    getVpnStatusByDevice(device: string | number, reload?: boolean): Promise<ApiResponse<VpnStatus>> {
        const path = PATH + '/status/' + device;
        return this.statusByDeviceCache.load(path, reload, () => this.api.get<VpnStatus>(path), (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting the VPN status by device failed with status ' + status + ' - ' + String(data));
        });
    }

    async getVpnStatus(profileId: number | string): Promise<ApiResponse<VpnStatus>> {
        try {
            return await this.api.get<VpnStatus>(PATH + '/' + profileId + '/status');
        } catch (error) {
            this.logger.error('Error loading VPN status ', error);
            throw error;
        }
    }

    async setVpnDeviceStatus(profileId: number | string, device: string | number, activate: boolean): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.put<unknown>(PATH + '/' + profileId + '/status/' + device, activate);
        } catch (error) {
            this.logger.error('Error setting VPN device status ', error);
            throw error;
        }
    }

    async setVpnThisDeviceStatus(profileId: number | string): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.put<unknown>(PATH + '/' + profileId + '/status-this');
        } catch (error) {
            this.logger.error('Error setting VPN status-this', error);
            throw error;
        }
    }

    start(interval?: number): void {
        if (this.syncTimer === undefined && typeof interval === 'number') {
            this.syncTimer = setInterval(() => {
                void this.getVpnProfiles(true).catch(() => undefined);
                void this.getVpnStatusByDevice('me', true).catch(() => undefined);
            }, interval);
        } else if (typeof interval !== 'number') {
            this.logger.warn('Cannot start synch timer with interval ', interval);
        }
    }

    stop(): void {
        if (this.syncTimer !== undefined) {
            clearInterval(this.syncTimer);
            this.syncTimer = undefined;
        }
    }
}
