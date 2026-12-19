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
import type { DashboardDevice } from '../types';
import { DataCache } from './DataCaching';

const PATH = '/api/device';
const CONFIG = { timeoutMs: 3000 };

export class DeviceService {
    private readonly cache = new DataCache();
    private syncTimer: ReturnType<typeof setInterval> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getDevice(reload?: boolean): Promise<ApiResponse<DashboardDevice>> {
        return this.cache.load(reload, () => this.api.get<DashboardDevice>(PATH, CONFIG), (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting device from the eBlocker failed with status ' + status + ' - ' + String(data));
        });
    }

    async getAllDevices(): Promise<DashboardDevice[]> {
        try {
            const response = await this.api.get<DashboardDevice[]>('/api/admindashboard/devices', CONFIG);
            return Array.isArray(response.data) ? response.data : [];
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting all devices failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async getOperatingUserDevices(): Promise<DashboardDevice[]> {
        try {
            const response = await this.api.get<DashboardDevice[]>('/api/dashboard/operatinguser/devices', CONFIG);
            return Array.isArray(response.data) ? response.data : [];
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting operating user\'s devices failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async update(device: DashboardDevice): Promise<ApiResponse<DashboardDevice>> {
        try {
            return await this.api.put<DashboardDevice>(PATH + '/' + device.id, device);
        } finally {
            this.cache.clear();
        }
    }

    async updateShowWelcomeFlags(flags: { showBookmarkDialog: boolean; showWelcomePage: boolean }): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.put<unknown>(PATH + '/showWelcomeFlags', flags);
        } finally {
            this.cache.clear();
        }
    }

    start(interval?: number): void {
        if (this.syncTimer === undefined && typeof interval === 'number') {
            this.syncTimer = setInterval(() => {
                void this.getDevice(true).catch(() => undefined);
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
