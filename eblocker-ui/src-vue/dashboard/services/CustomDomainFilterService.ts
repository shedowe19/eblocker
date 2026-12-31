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
import type { CustomDomainFilter, DashboardDevice } from '../types';
import { KeyedDataCache } from './DataCaching';
import type { DeviceSelectorService } from './DeviceSelectorService';
import type { DeviceService } from './DeviceService';
import type { DialogService } from './DialogService';
import type { UserService } from './UserService';

const PATH = '/api/dashboard/customdomainfilter';
const CONFIG = { timeoutMs: 3000 };

export class CustomDomainFilterService {
    private readonly cache = new KeyedDataCache();
    readonly customDomainFilter: CustomDomainFilter = { blacklistedDomains: [], whitelistedDomains: [] };

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger,
        private readonly deviceService: DeviceService,
        private readonly deviceSelector: DeviceSelectorService,
        private readonly userService: UserService,
        private readonly dialogService: DialogService
    ) {}

    emptyFilter(): CustomDomainFilter {
        return {
            blacklistedDomains: [],
            whitelistedDomains: []
        };
    }

    getUserId(): unknown {
        const device = this.deviceSelector.getSelectedDevice();
        return device ? device.operatingUser : undefined;
    }

    getUserName(): string | undefined {
        const device = this.deviceSelector.getSelectedDevice();
        if (!device) {
            return undefined;
        }
        const operatingUser = this.userService.getUserById(device.operatingUser);
        if (operatingUser && !operatingUser.system && operatingUser.name) {
            return operatingUser.name;
        }
        return undefined;
    }

    getCustomDomainFilter(reload?: boolean): Promise<ApiResponse<CustomDomainFilter>> {
        const path = PATH + '/' + String(this.getUserId());
        return this.cache.load(path, reload, async () => {
            const response = await this.api.get<Partial<CustomDomainFilter>>(path, CONFIG);
            const data = response.data || {};
            this.customDomainFilter.blacklistedDomains = Array.isArray(data.blacklistedDomains)
                ? data.blacklistedDomains.slice()
                : [];
            this.customDomainFilter.whitelistedDomains = Array.isArray(data.whitelistedDomains)
                ? data.whitelistedDomains.slice()
                : [];
            return { ...response, data: this.customDomainFilter };
        }, (error) => {
            this.logger.error('Unable to get custom domain filter', error);
        });
    }

    async setCustomDomainFilter(filter: CustomDomainFilter): Promise<ApiResponse<unknown>> {
        const path = PATH + '/' + String(this.getUserId());
        try {
            const response = await this.api.put<unknown>(path, filter);
            const body = response.data && typeof response.data === 'object'
                ? response.data as Partial<CustomDomainFilter>
                : undefined;
            const hasFilterLists = body !== undefined &&
                (Array.isArray(body.blacklistedDomains) || Array.isArray(body.whitelistedDomains));
            this.applyFilter(hasFilterLists ? body : filter);
            return response;
        } catch (error) {
            this.logger.error('Unable to save custom domain filter', error);
            throw error;
        }
    }

    updateBlocklist(domains: string[]): Promise<ApiResponse<unknown>> {
        const wanted = domains.slice();
        return this.save({
            blacklistedDomains: wanted,
            whitelistedDomains: this.customDomainFilter.whitelistedDomains.filter((domain) => wanted.indexOf(domain) === -1)
        });
    }

    updatePasslist(domains: string[]): Promise<ApiResponse<unknown>> {
        const wanted = domains.slice();
        return this.save({
            blacklistedDomains: this.customDomainFilter.blacklistedDomains.filter((domain) => wanted.indexOf(domain) === -1),
            whitelistedDomains: wanted
        });
    }

    private applyFilter(filter: Partial<CustomDomainFilter> | undefined): void {
        if (!filter) {
            return;
        }
        if (Array.isArray(filter.blacklistedDomains)) {
            this.customDomainFilter.blacklistedDomains = filter.blacklistedDomains.slice();
        }
        if (Array.isArray(filter.whitelistedDomains)) {
            this.customDomainFilter.whitelistedDomains = filter.whitelistedDomains.slice();
        }
    }

    private async save(filter: CustomDomainFilter): Promise<ApiResponse<unknown>> {
        const pending = {
            blacklistedDomains: filter.blacklistedDomains.slice(),
            whitelistedDomains: filter.whitelistedDomains.slice()
        };
        let device: DashboardDevice | undefined;
        try {
            const response = await this.deviceService.getDevice(false);
            device = response.data;
        } catch (e) {
            device = undefined;
        }
        if (!device || !device.showDnsFilterInfoDialog) {
            return this.setCustomDomainFilter(pending);
        }
        const deviceToUpdate = device;
        try {
            await this.dialogService.dnsFilterChangeInfo(undefined, (subject, checkboxValue) => {
                const target = subject as DashboardDevice;
                target.showDnsFilterInfoDialog = !checkboxValue;
                return this.deviceService.update(target);
            }, deviceToUpdate);
        } catch (e) {
            // Legacy semantics: the filter is saved even when the info dialog is dismissed.
        }
        return this.setCustomDomainFilter(pending);
    }
}
