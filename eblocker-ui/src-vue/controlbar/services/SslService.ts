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

const PATH = '/api/controlbar/ssl/status';

export interface SslStatusResponse {
    globalSslStatus?: boolean;
    data?: {
        globalSslStatus?: boolean;
    };
    [key: string]: unknown;
}

export class SslService {
    private sslStatusCache: Promise<ApiResponse<SslStatusResponse>> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getSslStatus(reload: boolean = false): Promise<ApiResponse<SslStatusResponse>> {
        if (this.sslStatusCache === undefined || reload) {
            let request: Promise<ApiResponse<SslStatusResponse>>;
            request = this.api.get<SslStatusResponse>(PATH).catch((error) => {
                const status = error instanceof ApiError ? error.status : 0;
                const data = error instanceof ApiError ? error.data : undefined;
                this.logger.error('Getting the SSL status failed with status ' + status + ' - ' + String(data));
                if (this.sslStatusCache === request) {
                    this.sslStatusCache = undefined;
                }
                throw error;
            });
            this.sslStatusCache = request;
        }
        return this.sslStatusCache;
    }
}
