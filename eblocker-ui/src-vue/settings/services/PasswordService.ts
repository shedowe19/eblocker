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
import { ApiError, type ApiResponse } from '../../shared/api/http';
import type { NotificationStore } from '../../shared/notifications/NotificationStore';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';

const PATH = '/api/adminconsole/authentication/';

export interface Credentials {
    currentPassword: string;
    newPassword?: string;
}

function errorKeyFromResponse(error: unknown, fallback: string): string {
    if (error instanceof ApiError && typeof error.data === 'string' && error.data.length > 0) {
        return error.data.toUpperCase().replace(/\./g, '_');
    }
    return fallback;
}

export class PasswordService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly notifications: NotificationStore,
        private readonly logger: Logger
    ) {}

    enable(credentials: Credentials): Promise<ApiResponse<unknown>> {
        return this.api.post(PATH + 'enable', credentials).catch((error) => {
            if (error instanceof ApiError && error.status === 401) {
                throw 'passwordInvalid';
            }
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Setting/changing password failed with status ' + status + ' - ' + String(data));
            this.notifications.error('ADMINCONSOLE.PASSWORD_SERVICE.NOTIFICATION.ERROR_SERVICE_PASSWORD_ENABLE', error);
            throw error;
        });
    }

    disable(credentials: Credentials): Promise<ApiResponse<unknown>> {
        return this.api.post(PATH + 'disable', credentials).catch((error) => {
            if (error instanceof ApiError && error.status === 401) {
                throw 'passwordInvalid';
            }
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Removing password failed with status ' + status + ' - ' + String(data));
            this.notifications.error('ADMINCONSOLE.PASSWORD_SERVICE.NOTIFICATION.ERROR_SERVICE_PASSWORD_DISABLE', error);
            throw error;
        });
    }

    initiateReset(): Promise<{ resetToken: string; shutdownGracePeriod: number }> {
        return this.api.post<{ resetToken: string; shutdownGracePeriod: number }>(PATH + 'initiateReset', {}).then((response) => {
            return response.data;
        }).catch((error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.info('Initiating password reset failed with status ' + status + ' - ' + String(data));
            throw errorKeyFromResponse(error, 'ADMINCONSOLE.PASSWORD_SERVICE.NOTIFICATION.ERROR_SERVICE_PASSWORD_INITIATE_RESET');
        });
    }

    executeReset(resetToken: string): Promise<void> {
        return this.api.post(PATH + 'executeReset', { resetToken }).then(() => undefined).catch((error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Executing password reset failed with status ' + status + ' - ' + String(data));
            throw errorKeyFromResponse(error, 'ADMINCONSOLE.PASSWORD_SERVICE.NOTIFICATION.ERROR_SERVICE_PASSWORD_EXECUTE_RESET');
        });
    }

    cancelReset(resetToken: string): Promise<void> {
        return this.api.post(PATH + 'cancelReset', { resetToken }).then(() => undefined).catch((error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Cancelling password reset failed with status ' + status + ' - ' + String(data));
            throw errorKeyFromResponse(error, 'ADMINCONSOLE.PASSWORD_SERVICE.NOTIFICATION.ERROR_SERVICE_PASSWORD_CANCEL_RESET');
        });
    }
}
