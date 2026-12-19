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
import { ApiClient, ApiError, type ApiRequestConfig, type ApiResponse } from '../../shared/api/http';

export const TOKEN_INVALID_DATA = 'error.token.invalid';
const DEFAULT_TIMEOUT_MS = 10000;

export interface RawResponseResult {
    blob: Blob;
    response: Response;
    contentType: string;
}

export class AdminApiClient extends ApiClient {
    private tokenInvalidHandlers: Array<() => void> = [];
    private serviceUnavailableHandlers: Array<() => void> = [];
    private readonly rawFetch: (input: string, init?: RequestInit) => Promise<Response>;

    constructor(
        tokenGetter: () => string | undefined,
        fetchFn?: (input: string, init?: RequestInit) => Promise<Response>
    ) {
        super(tokenGetter, fetchFn);
        this.rawFetch = fetchFn || ((input, init) => globalThis.fetch(input, init));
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

    onServiceUnavailable(handler: () => void): () => void {
        this.serviceUnavailableHandlers.push(handler);
        return () => {
            const index = this.serviceUnavailableHandlers.indexOf(handler);
            if (index !== -1) {
                this.serviceUnavailableHandlers.splice(index, 1);
            }
        };
    }

    override async request<T = unknown>(path: string, config: ApiRequestConfig = {}): Promise<ApiResponse<T>> {
        const requestConfig: ApiRequestConfig = {
            ...config,
            timeoutMs: config.timeoutMs !== undefined ? config.timeoutMs : DEFAULT_TIMEOUT_MS
        };
        try {
            return await super.request<T>(path, requestConfig);
        } catch (error) {
            this.handleRequestError(error, config);
            throw error;
        }
    }

    private handleRequestError(error: unknown, config: ApiRequestConfig): void {
        if (!(error instanceof ApiError)) {
            return;
        }
        if (config.auth !== false && error.status === 401 && error.data === TOKEN_INVALID_DATA) {
            this.tokenInvalidHandlers.slice().forEach((handler) => handler());
        } else if (error.status === 503) {
            this.serviceUnavailableHandlers.slice().forEach((handler) => handler());
        }
    }

    private buildAuthHeaders(extra?: Record<string, string>): Headers {
        const headers = new Headers();
        if (extra) {
            Object.keys(extra).forEach((name) => headers.set(name, extra[name]));
        }
        const token = this.tokenGetter ? this.tokenGetter() : undefined;
        if (token) {
            headers.set('Authorization', 'Bearer ' + token);
        }
        return headers;
    }

    /*
     * Authenticated raw request used for binary downloads and uploads.
     * The JWT is sent in the Authorization header and never in the URL.
     */
    async rawRequest(
        path: string,
        init: RequestInit = {},
        timeoutMs: number = DEFAULT_TIMEOUT_MS
    ): Promise<Response> {
        const controller = new AbortController();
        let timedOut = false;
        let timer: ReturnType<typeof setTimeout> | undefined;
        const operation = this.rawFetch(path, {
            ...init,
            headers: this.buildAuthHeaders(init.headers as Record<string, string> | undefined),
            signal: controller.signal
        });
        try {
            if (timeoutMs > 0) {
                const timeoutPromise = new Promise<never>((resolve, reject) => {
                    timer = setTimeout(() => {
                        timedOut = true;
                        controller.abort();
                        reject(new ApiError(0, 'timeout', undefined));
                    }, timeoutMs);
                });
                const response = await Promise.race([operation, timeoutPromise]);
                if (!response.ok) {
                    throw new ApiError(response.status, response.statusText, await safeResponseData(response));
                }
                return response;
            }
            const response = await operation;
            if (!response.ok) {
                throw new ApiError(response.status, response.statusText, await safeResponseData(response));
            }
            return response;
        } catch (error) {
            if (error instanceof ApiError) {
                this.handleRequestError(error, {});
                throw error;
            }
            if (timedOut) {
                throw new ApiError(0, 'timeout', undefined);
            }
            const message = error instanceof Error ? error.message : String(error);
            throw new ApiError(0, message, undefined);
        } finally {
            if (timer !== undefined) {
                clearTimeout(timer);
            }
        }
    }

    async downloadBlob(path: string, timeoutMs: number = DEFAULT_TIMEOUT_MS): Promise<RawResponseResult> {
        const response = await this.rawRequest(path, { method: 'GET' }, timeoutMs);
        let blob: Blob;
        if (typeof response.blob === 'function') {
            try {
                blob = await response.blob();
            } catch (e) {
                blob = await this.blobFromFallback(response);
            }
        } else {
            blob = await this.blobFromFallback(response);
        }
        const contentType = response.headers && typeof response.headers.get === 'function'
            ? response.headers.get('Content-Type') || 'application/octet-stream'
            : 'application/octet-stream';
        return { blob, response, contentType };
    }

    private async blobFromFallback(response: Response): Promise<Blob> {
        if (typeof response.arrayBuffer === 'function') {
            const buffer = await response.arrayBuffer();
            return new Blob([buffer]);
        }
        if (typeof response.text === 'function') {
            return new Blob([await response.text()]);
        }
        return new Blob([]);
    }

    async putBinary<T = unknown>(
        path: string,
        data: Blob | ArrayBuffer | Uint8Array | string,
        contentType: string = 'application/octet-stream',
        timeoutMs: number = 300000
    ): Promise<ApiResponse<T>> {
        const response = await this.rawRequest(path, {
            method: 'PUT',
            headers: { 'Content-Type': contentType },
            body: data as BodyInit
        }, timeoutMs);
        const text = typeof response.text === 'function' ? await response.text() : '';
        let parsed: unknown = null;
        if (text.length > 0) {
            try {
                parsed = JSON.parse(text);
            } catch (e) {
                parsed = text;
            }
        }
        return {
            data: parsed as T,
            status: response.status,
            statusText: response.statusText,
            headers: response.headers
        };
    }
}

async function safeResponseData(response: Response): Promise<unknown> {
    try {
        if (typeof response.text === 'function') {
            const text = await response.text();
            if (text.length === 0) {
                return null;
            }
            try {
                return JSON.parse(text);
            } catch (e) {
                return text;
            }
        }
    } catch (e) {
        return null;
    }
    return null;
}

export function isApiError(error: unknown): error is ApiError {
    return error instanceof ApiError;
}

export function errorStatus(error: unknown): number {
    return error instanceof ApiError ? error.status : 0;
}

export function errorData(error: unknown): unknown {
    return error instanceof ApiError ? error.data : undefined;
}

export function errorStatusText(error: unknown): string {
    return error instanceof ApiError ? error.statusText : '';
}
