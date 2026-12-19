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
import type { AdviceDevice } from '../../shared/types';

export interface WelcomeFlags {
    showWelcomePage?: boolean;
    showBookmarkDialog?: boolean;
}

const PATH = '/api/advice/device';

export class DeviceService {
    private deviceCache: Promise<ApiResponse<AdviceDevice>> | undefined;

    constructor(private readonly api: ApiClient) {}

    get(reload: boolean = false): Promise<ApiResponse<AdviceDevice>> {
        if (!this.deviceCache || reload) {
            this.deviceCache = this.load().catch((error) => {
                // Do not cache rejected requests so a later call can retry.
                this.deviceCache = undefined;
                throw error;
            });
        }
        return this.deviceCache;
    }

    private load(): Promise<ApiResponse<AdviceDevice>> {
        return this.api.get<AdviceDevice>(PATH, { timeoutMs: 3000 }).catch((error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            console.error('Getting device from the eBlocker failed with status ' + status + ' - ' + String(data));
            throw error;
        });
    }

    updateShowWelcomeFlags(flags: WelcomeFlags): Promise<ApiResponse<unknown>> {
        return this.api.put(PATH + '/showWelcomeFlags', flags);
    }
}
