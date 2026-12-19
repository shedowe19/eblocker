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
import { ref } from 'vue';
import { ApiError, type ApiClient, type ApiResponse } from '../../shared/api/http';
import type { DashboardUser } from '../types';
import { DataCache } from './DataCaching';

const PATH = '/api/dashboard/users';
const SYNC_INTERVAL = 10000;

export class UserService {
    private readonly cache = new DataCache();
    private cachedRawUsers: DashboardUser[] | undefined;
    private timer: ReturnType<typeof setInterval> | undefined;
    readonly version = ref(0);

    constructor(private readonly api: ApiClient) {}

    getUsers(reload?: boolean): Promise<ApiResponse<DashboardUser[]>> {
        return this.cache.load(reload, async () => {
            const response = await this.api.get<DashboardUser[]>(PATH);
            const users = Array.isArray(response.data) ? response.data : [];
            this.cachedRawUsers = users;
            this.version.value++;
            return { ...response, data: users };
        });
    }

    getCachedUsers(): DashboardUser[] | undefined {
        return this.cachedRawUsers;
    }

    async savePin(user: DashboardUser): Promise<ApiResponse<unknown>> {
        return this.api.post<unknown>(PATH + '/' + user.id + '/changepin', user);
    }

    async setOperatingUser(user: { id?: number; [key: string]: unknown }, pin?: string): Promise<unknown> {
        try {
            const response = await this.api.put<unknown>(PATH + '/operatinguser', { id: user.id, pin });
            return response.data;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            if (status === 401) {
                throw 'pinInvalid';
            }
            if (status === 403) {
                throw 'notPermitted';
            }
            throw 'otherError';
        }
    }

    getUserById(id: unknown): DashboardUser | undefined {
        void this.version.value;
        if (!Array.isArray(this.cachedRawUsers) || id === undefined || id === null) {
            return undefined;
        }
        const found = this.cachedRawUsers.find((user) => user.id === id || String(user.id) === String(id));
        return found ? { ...found } : undefined;
    }

    getUsersWithPinAsList(users: DashboardUser[], assignedUserId: unknown): DashboardUser[] {
        return (users || []).filter((user) =>
            user.id !== undefined &&
            !user.system &&
            (user.containsPin || String(user.id) === String(assignedUserId))
        );
    }

    start(interval: number = SYNC_INTERVAL): void {
        if (this.timer !== undefined || typeof interval !== 'number') {
            return;
        }
        this.timer = setInterval(() => {
            void this.getUsers(true).catch(() => undefined);
        }, interval);
    }

    stop(): void {
        if (this.timer !== undefined) {
            clearInterval(this.timer);
            this.timer = undefined;
        }
    }
}
