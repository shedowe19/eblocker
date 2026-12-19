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
import type { PauseStatus } from '../types';
import { DataCache } from './DataCaching';
import type { DeviceSelectorService } from './DeviceSelectorService';

const PATH = '/api/device/pause/';
const CONFIG = { timeoutMs: 10000 };
const SYNC_INTERVAL = 10000;

export class PauseService {
    private readonly cache = new DataCache();
    private currentPath = '';
    private syncTimer: ReturnType<typeof setInterval> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger,
        private readonly deviceSelector: DeviceSelectorService
    ) {}

    getPause(reload?: boolean): Promise<ApiResponse<PauseStatus>> {
        const device = this.deviceSelector.getSelectedDevice();
        if (!device) {
            return Promise.reject('No device selected');
        }
        const path = PATH + device.id;
        if (path !== this.currentPath) {
            this.currentPath = path;
            this.cache.clear();
        }
        return this.cache.load(reload, () => this.api.get<PauseStatus>(path, CONFIG), (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting pause status failed with status ' + status + ' - ' + String(data));
        });
    }

    async setPause(seconds: number): Promise<PauseStatus> {
        const device = this.deviceSelector.getSelectedDevice();
        if (!device) {
            throw 'No device selected';
        }
        const path = PATH + device.id;
        try {
            const response = await this.api.put<PauseStatus>(path, { pausing: seconds }, CONFIG);
            return response.data;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Setting pause status failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    start(interval?: number): void {
        if (this.syncTimer === undefined) {
            this.syncTimer = setInterval(() => {
                void this.getPause(true).catch(() => undefined);
            }, typeof interval === 'number' ? interval : SYNC_INTERVAL);
        }
    }

    stop(): void {
        if (this.syncTimer !== undefined) {
            clearInterval(this.syncTimer);
            this.syncTimer = undefined;
        }
    }
}
