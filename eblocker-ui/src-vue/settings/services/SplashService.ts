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
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';

const PATH = '/api/adminconsole/splash';

export class SplashService {
    private showSplash: boolean | undefined;
    private shown = false;

    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    get(): Promise<ApiResponse<boolean>> {
        return this.api.get<boolean>(PATH).then((response) => {
            this.showSplash = response.data === true;
            return response;
        }).catch((error) => {
            this.logger.error('Could not load splash screen setting', error);
            throw error;
        });
    }

    set(value: boolean): Promise<ApiResponse<unknown>> {
        return this.api.post(PATH, value).then((response) => {
            this.showSplash = value;
            return response;
        }).catch((error) => {
            this.logger.error('Could not save splash screen setting', error);
            throw error;
        });
    }

    getValue(): boolean | undefined {
        return this.showSplash;
    }

    hasBeenShown(value?: boolean): boolean {
        if (value !== undefined) {
            this.shown = value;
        }
        return this.shown;
    }
}
