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
import type { FilterBlockedDomain, FilterConfig, FilterStats } from '../types';
import type { PageContextService } from './PageContextService';

const PATH = '/api/filter';
const PATH_META = PATH + '/meta';

interface CachedRequest<T> {
    contextId: string | undefined;
    promise: Promise<ApiResponse<T>>;
}

function extractDomain(url: string): string {
    try {
        const parsed = new URL(url);
        if (parsed.host) {
            return parsed.host;
        }
    } catch {
        // Not an absolute URL; try the fallbacks below.
    }
    if (url.startsWith('//')) {
        try {
            const parsed = new URL('https:' + url);
            if (parsed.host) {
                return parsed.host;
            }
        } catch {
            // Fall back to the raw entry below.
        }
    }
    if (!url.startsWith('/')) {
        const host = url.split(/[/?#]/, 1)[0];
        if (host && (host.includes('.') || host.includes(':') || host === 'localhost')) {
            return host;
        }
    }
    return url;
}

export class FilterService {
    private filterConfig: FilterConfig | undefined;
    private cachedFilterStats: CachedRequest<FilterStats> | undefined;
    private cachedFilterConfig: CachedRequest<FilterConfig> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger,
        private readonly pageContext: PageContextService
    ) {}

    private contextId(): string {
        return String(this.pageContext.getPageContext());
    }

    getFilterStats(): Promise<ApiResponse<FilterStats>> {
        const contextId = this.contextId();
        if (this.cachedFilterStats === undefined || this.cachedFilterStats.contextId !== contextId) {
            let promise: Promise<ApiResponse<FilterStats>>;
            promise = this.api.get<FilterStats>(PATH + '/stats/' + contextId).catch((error) => {
                this.logger.error('Unable to get filter stats ', error);
                if (this.cachedFilterStats && this.cachedFilterStats.promise === promise) {
                    this.cachedFilterStats = undefined;
                }
                throw error;
            });
            this.cachedFilterStats = { contextId, promise };
        }
        return this.cachedFilterStats.promise;
    }

    getFilterConfig(): Promise<ApiResponse<FilterConfig>> {
        const contextId = this.contextId();
        if (this.cachedFilterConfig === undefined || this.cachedFilterConfig.contextId !== contextId) {
            let promise: Promise<ApiResponse<FilterConfig>>;
            promise = this.api.get<FilterConfig>(PATH + '/config').then(
                (response) => {
                    this.filterConfig = response.data;
                    return response;
                },
                (error) => {
                    this.logger.error('Error loading filter config: ', error);
                    if (this.cachedFilterConfig && this.cachedFilterConfig.promise === promise) {
                        this.cachedFilterConfig = undefined;
                    }
                    throw error;
                }
            );
            this.cachedFilterConfig = { contextId, promise };
        }
        return this.cachedFilterConfig.promise;
    }

    setFilterConfigBlockTracker(bool: boolean): void {
        if (this.filterConfig === undefined) {
            this.logger.error('Unable to set config for trackers; config is not defined.');
            return;
        }
        this.filterConfig.blockTrackings = bool;
    }

    setFilterConfigBlockAds(bool: boolean): void {
        if (this.filterConfig === undefined) {
            this.logger.error('Unable to set config for ads; confg is not defined.');
            return;
        }
        this.filterConfig.blockAds = bool;
    }

    saveFilterConfig(): Promise<ApiResponse<unknown>> {
        if (this.filterConfig === undefined) {
            return Promise.reject('Filter config is not defined.');
        }
        return this.api.put<unknown>(PATH + '/config', this.filterConfig).catch((error) => {
            this.logger.error('Unable to set filter config ', error);
            throw error;
        });
    }

    getBlockedAds(): Promise<ApiResponse<string[]>> {
        return this.api.get<string[]>(PATH + '/blockedAds/' + this.contextId()).catch((error) => {
            this.logger.error('Unable to get blocked ads ', error);
            throw error;
        });
    }

    getBlockedTrackers(): Promise<ApiResponse<string[]>> {
        return this.api.get<string[]>(PATH + '/blockedTrackings/' + this.contextId()).catch((error) => {
            this.logger.error('Unable to get blocked trackings ', error);
            throw error;
        });
    }

    processUrls(urls: string[]): FilterBlockedDomain[] {
        const grouped = new Map<string, string[]>();
        (Array.isArray(urls) ? urls : []).forEach((entry) => {
            if (typeof entry !== 'string') {
                return;
            }
            const url = entry.trim();
            if (!url) {
                return;
            }
            const domain = extractDomain(url);
            if (!domain) {
                return;
            }
            const domainUrls = grouped.get(domain);
            if (domainUrls === undefined) {
                grouped.set(domain, [url]);
            } else {
                domainUrls.push(url);
            }
        });
        return Array.from(grouped.entries()).map(([domain, domainUrls]) => ({
            url: domain,
            countBlocked: domainUrls.length,
            urls: domainUrls
        }));
    }

    getFilterMetaData(): Promise<ApiResponse<unknown>> {
        return this.api.get<unknown>(PATH_META).catch((error) => error as ApiResponse<unknown>);
    }
}
