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
import type { ApiResponse } from '../../shared/api/http';

export class DataCache {
    private value: Promise<ApiResponse<unknown>> | undefined;

    load<T>(
        reload: boolean | undefined,
        loader: () => Promise<ApiResponse<T>>,
        onError?: (error: unknown) => void
    ): Promise<ApiResponse<T>> {
        if (this.value === undefined || reload === true) {
            let request: Promise<ApiResponse<unknown>>;
            request = loader().catch((error) => {
                if (this.value === request) {
                    this.value = undefined;
                }
                if (onError) {
                    onError(error);
                }
                throw error;
            }) as Promise<ApiResponse<unknown>>;
            this.value = request;
        }
        return this.value as Promise<ApiResponse<T>>;
    }

    clear(): void {
        this.value = undefined;
    }
}

export class KeyedDataCache {
    private readonly values = new Map<string, Promise<ApiResponse<unknown>>>();

    load<T>(
        path: string,
        reload: boolean | undefined,
        loader: () => Promise<ApiResponse<T>>,
        onError?: (error: unknown) => void
    ): Promise<ApiResponse<T>> {
        const existing = this.values.get(path);
        if (existing !== undefined && reload !== true) {
            return existing as Promise<ApiResponse<T>>;
        }
        let request: Promise<ApiResponse<unknown>>;
        request = loader().catch((error) => {
            if (this.values.get(path) === request) {
                this.values.delete(path);
            }
            if (onError) {
                onError(error);
            }
            throw error;
        }) as Promise<ApiResponse<unknown>>;
        this.values.set(path, request);
        return request as Promise<ApiResponse<T>>;
    }

    clear(path?: string): void {
        if (path === undefined) {
            this.values.clear();
        } else {
            this.values.delete(path);
        }
    }
}
