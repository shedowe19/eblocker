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
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
import { ApiClient, ApiError } from './http';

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

/*
 * The JWT is kept in memory only. It is never written to localStorage,
 * sessionStorage or the URL and is attached as Bearer token by ApiClient.
 */
export class SecurityService {
    private context: SecurityContext = {};

    constructor(private readonly api: ApiClient) {}

    getToken(): string | undefined {
        return this.context.token;
    }

    getSecurityContext(): SecurityContext {
        return { ...this.context };
    }

    async requestToken(appContext: string): Promise<string> {
        try {
            const response = await this.api.get<TokenResponse>('/api/token/' + appContext, { timeoutMs: 3000 });
            const data = response.data || {};
            this.storeToken({
                token: data.token,
                appContext: typeof data.appContext === 'string' ? data.appContext : appContext,
                expiresOn: data.expiresOn,
                passwordRequired: data.passwordRequired
            });
            return data.token as string;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            console.error('Login failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    private storeToken(data: SecurityContext): void {
        this.context = {
            token: data.token,
            appContext: data.appContext,
            expiresOn: data.expiresOn,
            passwordRequired: data.passwordRequired
        };
    }
}

export function createApiAndSession(fetchFn?: (input: string, init?: RequestInit) => Promise<Response>): {
    api: ApiClient;
    session: SecurityService;
} {
    let session: SecurityService | undefined;
    const api = new ApiClient(() => session && session.getToken(), fetchFn);
    session = new SecurityService(api);
    return { api, session };
}
