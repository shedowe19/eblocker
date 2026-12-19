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
import { ref, type Ref } from 'vue';
import { ApiClient, ApiError, type ApiRequestConfig, type ApiResponse } from '../../shared/api/http';
import type { Logger } from '../logger';

export const APP_CONTEXT = 'DASHBOARD';
export const ADMIN_APP_CONTEXT = 'ADMINDASHBOARD';
const TOKEN_INVALID = 'error.token.invalid';

export interface TokenResponse {
    token?: string;
    appContext?: string;
    expiresOn?: number;
    passwordRequired?: boolean;
}

export interface SecurityContext {
    token?: string;
    appContext?: string;
    expiresOn?: number;
    passwordRequired?: boolean;
}

export class DashboardApiClient extends ApiClient {
    private tokenInvalidHandlers: Array<() => void> = [];

    constructor(tokenGetter: () => string | undefined, fetchFn?: (input: string, init?: RequestInit) => Promise<Response>) {
        super(tokenGetter, fetchFn);
    }

    onTokenInvalid(handler: () => void): () => void {
        this.tokenInvalidHandlers.push(handler);
        return () => {
            const index = this.tokenInvalidHandlers.indexOf(handler);
            if (index !== -1) {
                this.tokenInvalidHandlers.splice(index, 1);
            }
        };
    }

    override async request<T = unknown>(path: string, config: ApiRequestConfig = {}): Promise<ApiResponse<T>> {
        try {
            return await super.request<T>(path, config);
        } catch (error) {
            if (error instanceof ApiError && error.status === 401 &&
                error.data === TOKEN_INVALID && config.auth !== false) {
                this.tokenInvalidHandlers.slice().forEach((handler) => handler());
            }
            throw error;
        }
    }
}

/*
 * Dashboard authentication. Unlike the legacy AngularJS service, the JWT is
 * kept in memory only (never written to localStorage). A reload therefore
 * starts with a fresh DASHBOARD token; an admin session has to be
 * re-authenticated via the device menu password dialog.
 */
export class DashboardSecurityService {
    private context: SecurityContext = {};
    readonly isAdmin: Ref<boolean> = ref(false);

    constructor(
        private readonly api: DashboardApiClient,
        private readonly logger: Logger
    ) {}

    getToken(): string | undefined {
        return this.context.token;
    }

    getSecurityContext(): SecurityContext {
        return { ...this.context };
    }

    isLoggedInAsAdmin(): boolean {
        return this.isAdmin.value;
    }

    setTemporaryToken(token: string): void {
        this.context = { token, appContext: APP_CONTEXT };
        this.isAdmin.value = false;
    }

    clearContext(): void {
        this.context = {};
        this.isAdmin.value = false;
    }

    async requestInitialToken(): Promise<string> {
        return this.requestToken(APP_CONTEXT);
    }

    async requestToken(appContext: string): Promise<string> {
        try {
            const response = await this.api.get<TokenResponse>('/api/token/' + appContext, { timeoutMs: 3000 });
            const data = response.data || {};
            this.storeSecurityContext({
                token: data.token,
                appContext: typeof data.appContext === 'string' ? data.appContext : appContext,
                expiresOn: data.expiresOn,
                passwordRequired: data.passwordRequired
            });
            return data.token as string;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Login failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async isPasswordRequired(appContext: string): Promise<boolean> {
        try {
            const response = await this.api.get<{ passwordRequired?: boolean }>(
                '/api/adminconsole/authentication/token/' + appContext,
                { timeoutMs: 3000 }
            );
            return response.data ? response.data.passwordRequired === true : false;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting password requirement failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async requestAdminToken(appContext: string, password: string): Promise<string> {
        try {
            const response = await this.api.post<TokenResponse>(
                '/api/adminconsole/authentication/login/' + appContext,
                { currentPassword: password },
                { timeoutMs: 3000 }
            );
            const data = response.data || {};
            this.storeSecurityContext({
                token: data.token,
                appContext: typeof data.appContext === 'string' ? data.appContext : appContext,
                expiresOn: data.expiresOn,
                passwordRequired: data.passwordRequired
            });
            return data.token as string;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Login failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async renewToken(): Promise<string> {
        if (this.isLoggedInAsAdmin()) {
            const appContext = this.context.appContext || ADMIN_APP_CONTEXT;
            try {
                const response = await this.api.get<TokenResponse>(
                    '/api/admindashboard/authentication/renew/' + appContext,
                    { timeoutMs: 3000 }
                );
                const data = response.data || {};
                this.storeSecurityContext({
                    token: data.token,
                    appContext: typeof data.appContext === 'string' ? data.appContext : appContext,
                    expiresOn: data.expiresOn,
                    passwordRequired: data.passwordRequired
                });
                return data.token as string;
            } catch (error) {
                const status = error instanceof ApiError ? error.status : 0;
                this.logger.error('Renew token failed with status ' + status, error);
                throw error;
            }
        }
        return this.requestToken(this.context.appContext || APP_CONTEXT);
    }

    async logoutAdmin(): Promise<string> {
        this.clearContext();
        return this.requestToken(APP_CONTEXT);
    }

    private storeSecurityContext(data: SecurityContext): void {
        this.context = {
            token: data.token,
            appContext: data.appContext,
            expiresOn: data.expiresOn,
            passwordRequired: data.passwordRequired
        };
        this.isAdmin.value = this.context.appContext === ADMIN_APP_CONTEXT;
    }
}
