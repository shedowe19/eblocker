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
import type { ApiClient, ApiResponse } from '../../shared/api/http';
import type { Logger } from '../logger';
import type { Whitelist } from '../types';
import type { PageContextService } from './PageContextService';

export class WhitelistService {
    private whitelist: Whitelist | undefined;
    private cachedWhitelist: { contextId: string; promise: Promise<ApiResponse<Whitelist>> } | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger,
        private readonly pageContext: PageContextService
    ) {}

    private path(): string {
        return '/api/whitelist/' + String(this.pageContext.getPageContext());
    }

    getWhitelist(): Promise<ApiResponse<Whitelist>> {
        const contextId = String(this.pageContext.getPageContext());
        if (this.cachedWhitelist === undefined || this.cachedWhitelist.contextId !== contextId) {
            let promise: Promise<ApiResponse<Whitelist>>;
            promise = this.api.get<Whitelist>(this.path()).then(
                (response) => {
                    this.whitelist = response.data;
                    return response;
                },
                (error) => {
                    this.logger.error('Error loading whitelist: ', error);
                    if (this.cachedWhitelist && this.cachedWhitelist.promise === promise) {
                        this.cachedWhitelist = undefined;
                    }
                    throw error;
                }
            );
            this.cachedWhitelist = { contextId, promise };
        }
        return this.cachedWhitelist.promise;
    }

    setWhitelistTracker(bool: boolean): void {
        if (this.whitelist === undefined) {
            this.logger.error('Unable to set whitelist for trackers; whitelist is not defined.');
            return;
        }
        this.whitelist.trackers = bool;
    }

    setWhitelistAds(bool: boolean): void {
        if (this.whitelist === undefined) {
            this.logger.error('Unable to set whitelist for ads; whitelist is not defined.');
            return;
        }
        this.whitelist.ads = bool;
    }

    setWhitelist(): Promise<ApiResponse<unknown>> {
        if (this.whitelist === undefined) {
            return Promise.reject('Whitelist is not defined.');
        }
        return this.api.put<unknown>(this.path(), this.whitelist).catch((error) => {
            this.logger.error('Error loading whitelist: ', error);
            throw error;
        });
    }
}
