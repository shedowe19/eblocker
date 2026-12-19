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
import type { LocalTimestamp } from '../types';

const PATH = '/api/localtimestamp';
const CONFIG = { timeoutMs: 3000 };
const CLOCK_INTERVAL = 1000;

export class LocalTimestampService {
    private serverTimeCache: Promise<ApiResponse<LocalTimestamp>> | undefined;
    private time: LocalTimestamp | undefined;
    private syncTimer: ReturnType<typeof setInterval> | undefined;
    private clockTimer: ReturnType<typeof setInterval> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getLocalTimestamp(reload?: boolean): Promise<ApiResponse<LocalTimestamp>> {
        if (this.serverTimeCache === undefined || reload === true) {
            let request: Promise<ApiResponse<LocalTimestamp>>;
            request = this.api.get<LocalTimestamp>(PATH, CONFIG).then((response) => {
                this.time = response.data ? { ...response.data } : response.data;
                if (this.time && response.data) {
                    return { ...response, data: this.time };
                }
                return response;
            }).catch((error) => {
                if (this.serverTimeCache === request) {
                    this.serverTimeCache = undefined;
                }
                const status = error instanceof ApiError ? error.status : 0;
                const data = error instanceof ApiError ? error.data : undefined;
                this.logger.error('Getting timestamp from the eBlocker failed with status ' + status + ' - ' + String(data));
                throw data !== undefined ? data : error;
            });
            this.serverTimeCache = request;
        }
        return this.serverTimeCache;
    }

    start(interval?: number): void {
        if (this.syncTimer === undefined && typeof interval === 'number') {
            this.syncTimer = setInterval(() => {
                void this.getLocalTimestamp(true).catch(() => undefined);
            }, interval);
        } else if (typeof interval !== 'number') {
            this.logger.warn('Cannot start synch timer with interval ', interval);
        }
        if (this.clockTimer === undefined) {
            this.clockTimer = setInterval(() => this.clockUpdate(), CLOCK_INTERVAL);
        }
    }

    stop(): void {
        if (this.syncTimer !== undefined) {
            clearInterval(this.syncTimer);
            this.syncTimer = undefined;
        }
        if (this.clockTimer !== undefined) {
            clearInterval(this.clockTimer);
            this.clockTimer = undefined;
        }
    }

    private clockUpdate(): void {
        const time = this.time;
        if (!time) {
            return;
        }
        time.second += CLOCK_INTERVAL / 1000;
        if (time.second >= 60) {
            time.minute += Math.floor(time.second / 60);
            time.second = time.second % 60;
            if (time.minute >= 60) {
                time.hour += Math.floor(time.minute / 60);
                time.minute = time.minute % 60;
                if (time.hour >= 24) {
                    time.dayOfWeek += Math.floor(time.hour / 24) % 7;
                    time.hour = time.hour % 24;
                }
            }
        }
    }
}
