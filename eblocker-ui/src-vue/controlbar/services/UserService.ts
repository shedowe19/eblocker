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
import type { NotificationStore } from '../../shared/notifications/NotificationStore';
import type { ControlbarDevice, ControlbarUser } from '../types';

const PATH = '/api/controlbar/users';

export class UserService {
    private userCache: Promise<ApiResponse<Record<string, ControlbarUser>>> | undefined;
    private operatingUser: ControlbarUser | undefined;
    private assignedUser: ControlbarUser | undefined;
    private allUsers: ControlbarUser[] | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly notifications: NotificationStore
    ) {}

    getUsers(): Promise<ApiResponse<Record<string, ControlbarUser>>> {
        if (this.userCache === undefined) {
            let promise: Promise<ApiResponse<Record<string, ControlbarUser>>>;
            promise = this.api.get<Record<string, ControlbarUser>>(PATH).catch((error) => {
                this.notifications.error('CONTROLBAR.SERVICE.USER.NOTIFICATION.ERROR.USER_NOT_AVAILABLE', error);
                if (this.userCache === promise) {
                    this.userCache = undefined;
                }
                throw error;
            });
            this.userCache = promise;
        }
        return this.userCache;
    }

    async savePin(user: ControlbarUser): Promise<ApiResponse<unknown>> {
        try {
            const response = await this.api.post<unknown>(PATH + '/' + user.id + '/changepin', user);
            this.notifications.info('CONTROLBAR.SERVICE.USER.NOTIFICATION.SUCCESS.CHANGE_PIN');
            return response;
        } catch (error) {
            this.notifications.error(
                'CONTROLBAR.SERVICE.USER.NOTIFICATION.ERROR.CHANGE_PIN_FAIL',
                error,
                3000
            );
            throw error;
        }
    }

    async setOperatingUser(user: ControlbarUser, pin?: string): Promise<unknown> {
        try {
            const response = await this.api.put<unknown>(PATH + '/operatinguser', {
                id: user.id,
                pin
            });
            return response.data;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            if (status === 401) {
                this.notifications.error(
                    'CONTROLBAR.SERVICE.USER.NOTIFICATION.ERROR.PIN_INVALID',
                    error,
                    3000
                );
                // must be 'pinInvalid' or the same as in the dialog validation
                throw 'pinInvalid';
            } else if (status === 403) {
                this.notifications.error('CONTROLBAR.SERVICE.USER.NOTIFICATION.ERROR.NOT_PERMITTED', error);
                throw 'notPermitted';
            }
            this.notifications.error('CONTROLBAR.SERVICE.USER.NOTIFICATION.ERROR.OTHER_ERROR', error);
            throw 'otherError';
        }
    }

    async initializeUserService(device: ControlbarDevice): Promise<ControlbarUser[]> {
        const response = await this.getUsers();
        if (response && response.data && typeof response.data === 'object' && !Array.isArray(response.data)) {
            const users = response.data;
            this.allUsers = [];
            Object.keys(users).forEach((userId) => {
                const user = users[userId];
                if (user && user.id !== undefined &&
                    !user.system &&
                    user.containsPin &&
                    user.id !== device.operatingUser) {
                    this.allUsers!.push(user);
                }
            });
            this.operatingUser = device.operatingUser !== undefined
                ? users[device.operatingUser] : undefined;
            this.assignedUser = device.assignedUser !== undefined
                ? users[device.assignedUser] : undefined;
        }
        return this.allUsers || [];
    }

    getAllUsers(): ControlbarUser[] | undefined {
        return this.allUsers;
    }

    getAssignedUser(): ControlbarUser | undefined {
        return this.assignedUser;
    }

    getOperatingUser(): ControlbarUser | undefined {
        return this.operatingUser;
    }

    reset(): void {
        this.userCache = undefined;
        this.operatingUser = undefined;
        this.assignedUser = undefined;
        this.allUsers = undefined;
    }
}
