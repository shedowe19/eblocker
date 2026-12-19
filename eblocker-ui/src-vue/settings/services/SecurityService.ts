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
import { reactive } from 'vue';
import { ApiError } from '../../shared/api/http';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';

export const APP_CONTEXT = 'ADMINCONSOLE';
const PATH = '/api/adminconsole/authentication';
const TOKEN_TIMEOUT_MS = 3000;

export interface SecurityContext {
    token?: string;
    appContext?: string;
    expiresOn?: number;
    passwordRequired?: boolean;
    isLoggedIn?: boolean;
}

/*
 * Admin console authentication.
 *
 * Unlike the legacy AngularJS implementation, the JWT security context is kept
 * in memory only and is never persisted in localStorage/sessionStorage. A full
 * page reload therefore requests a fresh initial admin console token. If an
 * admin password is set, the user is asked to log in again after a reload
 * (instead of restoring the session silently from browser storage).
 */
export class AdminSecurityService {
    private readonly context: SecurityContext = reactive<SecurityContext>({});

    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    getToken(): string | undefined {
        return this.context.token;
    }

    getSecurityContext(): SecurityContext {
        return { ...this.context };
    }

    requestInitToken(): Promise<SecurityContext> {
        return this.api.get<SecurityContext>(PATH + '/token/' + APP_CONTEXT, {
            headers: { appContext: APP_CONTEXT },
            auth: false,
            timeoutMs: TOKEN_TIMEOUT_MS
        }).then((response) => {
            this.logger.debug('Successfully loaded initial token from server.');
            return response.data || {};
        }).catch((error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Failed to load initial token from server with status ' + status + '.', error);
            throw data !== undefined ? data : error;
        });
    }

    login(password: string): Promise<SecurityContext> {
        return this.api.post<SecurityContext>(PATH + '/login/' + APP_CONTEXT, {
            currentPassword: password
        }, {
            headers: { appContext: APP_CONTEXT },
            auth: false,
            timeoutMs: TOKEN_TIMEOUT_MS
        }).then((response) => {
            this.logger.info('Received login token from server.');
            return response.data || {};
        }).catch((error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            if (status === 401) {
                this.logger.error('Authentication failed - did not receive valid JWT: ', data);
            } else {
                this.logger.error('Login failed with status ' + status + ' - ' + String(data));
            }
            throw error;
        });
    }

    renewToken(): Promise<SecurityContext> {
        return this.api.get<SecurityContext>(PATH + '/renew/' + APP_CONTEXT, {
            headers: { appContext: APP_CONTEXT },
            timeoutMs: TOKEN_TIMEOUT_MS
        }).then((response) => {
            return response.data || {};
        }).catch((error) => {
            const status = error instanceof ApiError ? error.status : 0;
            this.logger.error('Renew token failed with status ' + status, error);
            throw error;
        });
    }

    isLoginAvailable(): Promise<number> {
        return this.api.get<number>(PATH + '/wait', {
            auth: false,
            timeoutMs: TOKEN_TIMEOUT_MS
        }).then((response) => {
            return typeof response.data === 'number' ? response.data : 0;
        }).catch((error) => {
            this.logger.error('Getting login status failed', error);
            return 0;
        });
    }

    storeSecurityContext(data: SecurityContext): void {
        this.context.token = data.token;
        this.context.appContext = data.appContext;
        this.context.expiresOn = data.expiresOn;
        this.context.passwordRequired = data.passwordRequired;
        this.context.isLoggedIn = data.isLoggedIn;
    }

    logout(): void {
        delete this.context.token;
        delete this.context.appContext;
        delete this.context.expiresOn;
        delete this.context.passwordRequired;
        delete this.context.isLoggedIn;
    }

    isAuthenticated(): boolean {
        return this.context.token !== undefined &&
            (!this.isPasswordRequired() || this.context.isLoggedIn === true);
    }

    isPasswordRequired(value?: boolean): boolean {
        if (value !== undefined) {
            this.context.passwordRequired = value;
        }
        return this.context.passwordRequired === true;
    }
}
