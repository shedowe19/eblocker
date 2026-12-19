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
import type { Logger } from '../logger';
import { DataCache } from './DataCaching';

const PATH = '/api/dashboard/dns/status';
const PATHRESOLVERS = '/api/adminconsole/dns/stats?hours=24';

export class DnsService {
    private readonly statusCache = new DataCache();
    private readonly resolverCache = new DataCache();
    private syncTimer: ReturnType<typeof setInterval> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getStatus(reload?: boolean): Promise<ApiResponse<boolean>> {
        return this.statusCache.load(reload, () => this.api.get<boolean>(PATH), (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting the DNS status failed with status ' + status + ' - ' + String(data));
        });
    }

    getResolvers(reload?: boolean): Promise<ApiResponse<unknown>> {
        return this.resolverCache.load(reload, () => this.api.get<unknown>(PATHRESOLVERS), (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting the DNS resolvers failed with status ' + status + ' - ' + String(data));
        });
    }

    start(interval?: number): void {
        if (this.syncTimer === undefined && typeof interval === 'number') {
            this.syncTimer = setInterval(() => {
                void this.getStatus(true).catch(() => undefined);
            }, interval);
        } else if (typeof interval !== 'number') {
            this.logger.warn('Cannot start synch timer with interval ', interval);
        }
    }

    stop(): void {
        if (this.syncTimer !== undefined) {
            clearInterval(this.syncTimer);
            this.syncTimer = undefined;
        }
    }
}
