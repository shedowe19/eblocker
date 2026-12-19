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
import type { UserAgentInfo } from '../types';

const PATH = '/api/useragent';

export class UserAgentService {
    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    async getUserAgentList(): Promise<ApiResponse<string[]>> {
        try {
            return await this.api.get<string[]>(PATH + '/list');
        } catch (error) {
            this.logger.error('Unable to get user agent list ', error);
            throw error;
        }
    }

    async setUserAgent(name: string, value?: string): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.put<unknown>(PATH + '/cloaked', {
                userAgentName: name,
                userAgentValue: value
            });
        } catch (error) {
            this.logger.error('Unable to set user agent (name: ' + name + ' / value: ' + String(value) + ') ', error);
            throw error;
        }
    }

    async getCloakedUserAgentForDevice(): Promise<ApiResponse<UserAgentInfo>> {
        try {
            return await this.api.get<UserAgentInfo>(PATH + '/cloaked');
        } catch (error) {
            this.logger.error('Unable to get cloaked user agent ', error);
            throw error;
        }
    }
}
