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
export interface ApiResponse<T = unknown> {
    data: T;
    status: number;
    statusText: string;
    headers: Headers;
}

export interface ApiRequestConfig {
    method?: string;
    headers?: Record<string, string>;
    body?: unknown;
    timeoutMs?: number;
    auth?: boolean;
    signal?: AbortSignal;
}

export interface BlobDownloadResult {
    blob: Blob;
    filename?: string;
    contentType: string;
    status: number;
    statusText: string;
    headers: Headers;
}

function parseContentDispositionFilename(value: string | null): string | undefined {
    if (!value) {
        return undefined;
    }
    const utf8Match = /filename\*\s*=\s*(?:UTF-8'')?([^;]+)/i.exec(value);
    if (utf8Match && utf8Match[1]) {
        try {
            return decodeURIComponent(utf8Match[1].trim().replace(/^"|"$/g, ''));
        } catch (e) {
            return utf8Match[1].trim().replace(/^"|"$/g, '');
        }
    }
    const match = /filename\s*=\s*"?([^";]+)"?/i.exec(value);
    return match && match[1] ? match[1].trim() : undefined;
}

export class ApiError extends Error {
    readonly status: number;
    readonly statusText: string;
    readonly data: unknown;

    constructor(status: number, statusText: string, data: unknown) {
        super(`Request failed with status ${status}${statusText ? ' (' + statusText + ')' : ''}`);
        this.name = 'ApiError';
        this.status = status;
        this.statusText = statusText;
        this.data = data;
    }
}

type FetchLike = (input: string, init?: RequestInit) => Promise<Response>;
type TokenGetter = () => string | undefined;

async function parseResponseBody(response: Response): Promise<unknown> {
    if (response.status === 204) {
        return null;
    }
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
    if (typeof response.json === 'function') {
        try {
            return await response.json();
        } catch (e) {
            return null;
        }
    }
    return null;
}

export class ApiClient {
    private readonly fetchFn: FetchLike;

    constructor(protected readonly tokenGetter?: TokenGetter, fetchFn?: FetchLike) {
        this.fetchFn = fetchFn || ((input, init) => globalThis.fetch(input, init));
    }

    get<T = unknown>(path: string, config: Omit<ApiRequestConfig, 'method' | 'body'> = {}): Promise<ApiResponse<T>> {
        return this.request<T>(path, { ...config, method: 'GET' });
    }

    post<T = unknown>(path: string, body?: unknown, config: Omit<ApiRequestConfig, 'method' | 'body'> = {}): Promise<ApiResponse<T>> {
        return this.request<T>(path, { ...config, method: 'POST', body });
    }

    put<T = unknown>(path: string, body?: unknown, config: Omit<ApiRequestConfig, 'method' | 'body'> = {}): Promise<ApiResponse<T>> {
        return this.request<T>(path, { ...config, method: 'PUT', body });
    }

    delete<T = unknown>(path: string, config: Omit<ApiRequestConfig, 'method' | 'body'> = {}): Promise<ApiResponse<T>> {
        return this.request<T>(path, { ...config, method: 'DELETE' });
    }

    /**
     * Authenticated binary download. The JWT is sent in the Authorization header only.
     */
    async downloadBinary(path: string, config: { timeoutMs?: number; auth?: boolean } = {}): Promise<BlobDownloadResult> {
        const headers = new Headers();
        const token = config.auth === false ? undefined : this.tokenGetter && this.tokenGetter();
        if (token) {
            headers.set('Authorization', 'Bearer ' + token);
        }
        const controller = new AbortController();
        let timeoutTimer: ReturnType<typeof setTimeout> | undefined;
        let timedOut = false;
        const operation = (async () => {
            const response = await this.fetchFn(path, { method: 'GET', headers, signal: controller.signal });
            if (!response.ok) {
                const data = await parseResponseBody(response);
                throw new ApiError(response.status, response.statusText, data);
            }
            let blob: Blob;
            if (typeof response.blob === 'function') {
                try {
                    blob = await response.blob();
                } catch (e) {
                    blob = await this.readResponseBlob(response);
                }
            } else {
                blob = await this.readResponseBlob(response);
            }
            const contentType = response.headers && typeof response.headers.get === 'function'
                ? response.headers.get('Content-Type') || 'application/octet-stream'
                : 'application/octet-stream';
            const disposition = response.headers && typeof response.headers.get === 'function'
                ? response.headers.get('Content-Disposition')
                : null;
            return {
                blob,
                filename: parseContentDispositionFilename(disposition),
                contentType,
                status: response.status,
                statusText: response.statusText,
                headers: response.headers || new Headers()
            };
        })();
        try {
            if (typeof config.timeoutMs === 'number') {
                const timeoutPromise = new Promise<never>((resolve, reject) => {
                    timeoutTimer = setTimeout(() => {
                        timedOut = true;
                        controller.abort();
                        reject(new ApiError(0, 'timeout', undefined));
                    }, config.timeoutMs);
                });
                return await Promise.race([operation, timeoutPromise]);
            }
            return await operation;
        } catch (error) {
            if (error instanceof ApiError) {
                throw error;
            }
            if (timedOut) {
                throw new ApiError(0, 'timeout', undefined);
            }
            const message = error instanceof Error ? error.message : String(error);
            throw new ApiError(0, message, undefined);
        } finally {
            if (timeoutTimer !== undefined) {
                clearTimeout(timeoutTimer);
            }
        }
    }

    private async readResponseBlob(response: Response): Promise<Blob> {
        if (typeof response.arrayBuffer === 'function') {
            return new Blob([await response.arrayBuffer()]);
        }
        if (typeof response.text === 'function') {
            return new Blob([await response.text()]);
        }
        return new Blob([]);
    }

    async request<T = unknown>(path: string, config: ApiRequestConfig = {}): Promise<ApiResponse<T>> {
        const headers = new Headers();
        if (config.headers) {
            Object.keys(config.headers).forEach((name) => {
                headers.set(name, config.headers![name]);
            });
        }
        const token = config.auth === false ? undefined : this.tokenGetter && this.tokenGetter();
        if (token) {
            headers.set('Authorization', 'Bearer ' + token);
        }

        let body: BodyInit | undefined;
        if (config.body !== undefined) {
            if (typeof config.body === 'string') {
                body = config.body;
            } else {
                body = JSON.stringify(config.body);
                if (!headers.has('Content-Type')) {
                    headers.set('Content-Type', 'application/json');
                }
            }
        }

        const externalSignal = config.signal;
        if (externalSignal && externalSignal.aborted) {
            throw new ApiError(0, 'aborted', undefined);
        }
        const controller = new AbortController();
        let timeoutTimer: ReturnType<typeof setTimeout> | undefined;
        let timedOut = false;
        let aborted = false;
        let rejectAborted: ((error: unknown) => void) | undefined;
        const abortedPromise = new Promise<never>((resolve, reject) => {
            rejectAborted = reject;
        });
        const onExternalAbort = (): void => {
            aborted = true;
            controller.abort();
            rejectAborted?.(new ApiError(0, 'aborted', undefined));
        };
        if (externalSignal) {
            externalSignal.addEventListener('abort', onExternalAbort, { once: true });
        }

        const operation = (async () => {
            const response = await this.fetchFn(path, {
                method: config.method || 'GET',
                headers,
                body,
                signal: controller.signal
            });
            const data = await parseResponseBody(response);
            return { response, data };
        })();
        // Avoid unhandled rejections when the request wins the race first.
        operation.catch(() => undefined);

        try {
            let result: { response: Response; data: unknown };
            const contenders: Array<Promise<{ response: Response; data: unknown }>> = [operation];
            if (externalSignal) {
                contenders.push(abortedPromise);
            }
            if (typeof config.timeoutMs === 'number') {
                const timeoutPromise = new Promise<never>((resolve, reject) => {
                    timeoutTimer = setTimeout(() => {
                        timedOut = true;
                        controller.abort();
                        reject(new ApiError(0, 'timeout', undefined));
                    }, config.timeoutMs);
                });
                contenders.push(timeoutPromise);
            }
            result = await Promise.race(contenders);

            const response = result.response;
            if (!response.ok) {
                throw new ApiError(response.status, response.statusText, result.data);
            }
            return {
                data: result.data as T,
                status: response.status,
                statusText: response.statusText,
                headers: response.headers || new Headers()
            };
        } catch (error) {
            if (error instanceof ApiError) {
                throw error;
            }
            if (aborted) {
                throw new ApiError(0, 'aborted', undefined);
            }
            if (timedOut) {
                throw new ApiError(0, 'timeout', undefined);
            }
            const message = error instanceof Error ? error.message : String(error);
            throw new ApiError(0, message, undefined);
        } finally {
            if (timeoutTimer !== undefined) {
                clearTimeout(timeoutTimer);
            }
            if (externalSignal) {
                externalSignal.removeEventListener('abort', onExternalAbort);
            }
        }
    }
}
