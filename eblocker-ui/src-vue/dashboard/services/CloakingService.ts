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
import type { CloakedUserAgent } from '../types';
import { KeyedDataCache } from './DataCaching';

const PATH = '/api/dashboard/useragent/';
const PATH_CLOAKED = PATH + 'cloaked';
const PATH_LIST = PATH + 'list';

export class CloakingService {
    private readonly cache = new KeyedDataCache();
    private cachedDeviceId: number | string | undefined;
    private cachedAssignedUserId: number | string | undefined;
    private lastPath: string | undefined;
    private syncTimer: ReturnType<typeof setInterval> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getCloakedUserAgentByDeviceId(
        deviceId: number | string | undefined,
        assignedUserId: number | string | undefined,
        reload?: boolean
    ): Promise<ApiResponse<CloakedUserAgent>> {
        if (deviceId === undefined || assignedUserId === undefined) {
            return Promise.reject('Device or user missing');
        }
        this.cachedDeviceId = deviceId;
        this.cachedAssignedUserId = assignedUserId;
        const path = PATH_CLOAKED + '?deviceId=' + deviceId + '&userId=' + assignedUserId;
        this.lastPath = path;
        return this.cache.load(path, reload, () => this.api.get<CloakedUserAgent>(path), (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting the cloaked user agend failed with status ' + status + ' - ' + String(data));
        });
    }

    async setCloakedUserAgentByDeviceId(cloaked: {
        deviceId: unknown;
        userId: unknown;
        userAgentName?: string;
        userAgentValue?: string;
    }): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.put<unknown>(PATH_CLOAKED, cloaked);
        } catch (error) {
            this.logger.error('Setting cloaked user agent failed', error);
            throw error;
        }
    }

    async getUserAgents(): Promise<ApiResponse<string[]>> {
        try {
            return await this.api.get<string[]>(PATH_LIST);
        } catch (error) {
            this.logger.error('Getting user agent list failed', error);
            throw error;
        }
    }

    start(interval?: number): void {
        if (this.syncTimer === undefined && typeof interval === 'number') {
            this.syncTimer = setInterval(() => {
                if (this.cachedDeviceId !== undefined && this.cachedAssignedUserId !== undefined) {
                    void this.getCloakedUserAgentByDeviceId(
                        this.cachedDeviceId,
                        this.cachedAssignedUserId,
                        true
                    ).catch(() => undefined);
                }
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
