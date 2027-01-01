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
import { ApiError, type ApiResponse } from '../../shared/api/http';
import type { I18n } from '../../shared/i18n';
import type { AdminApiClient } from './AdminApi';
import {
    DECISION_DEVICE_BASE_PATH,
    DECISION_TIMEOUT_MS,
    buildDecisionQueryString,
    decisionErrorKey,
    normalizeDecisionResponse,
    type DecisionRequestParams,
    type DecisionResponseDto
} from './firewallDecisions';
import {
    formatRelativeTimestamp,
    sortIpAddresses,
    sortingKeyIpAddress,
    sortByProperty
} from './utils';
import type { Logger } from '../logger';
import type { DeviceData, PauseStatus, UserData } from '../types';

const PATH = '/api/adminconsole/devices';
const PATH_ALL = PATH + '/all/';
const PATH_SCAN = PATH + '/scanningInterval';
const PATH_SCAN_DEV = PATH + '/scan';
const PATH_AUTO_ENABLE_NEW_DEVICES = PATH + '/autoEnableNewDevices';
const PATH_AUTO_ENABLE_NEW_DEVICES_AFTER_ACTIVATION = PATH + '/autoEnableNewDevicesAfterActivation';

export type DeviceListSortKey = 'sortingKeyIpAddress' | 'name' | 'tmpIsCurrentDevice' | 'enabled' | 'isOnline' | 'lastSeen' | 'tmpUser';

export interface DeviceListSortState {
    orderKey: DeviceListSortKey;
    reverseOrder: boolean;
    secondaryOrderKey?: DeviceListSortKey;
}

export class DeviceService {
    private devicesCache: Promise<ApiResponse<DeviceData[]>> | undefined;
    private deviceListSortState: DeviceListSortState | undefined;

    constructor(
        private readonly api: AdminApiClient,
        private readonly i18n: I18n,
        private readonly logger: Logger
    ) {}

    update(id: string | number | undefined, device: DeviceData): Promise<ApiResponse<DeviceData>> {
        return this.api.put<DeviceData>(PATH + '/' + id, device).catch((error) => {
            throw error;
        }).finally(() => {
            this.invalidateCache();
        });
    }

    getById(id: string | number): Promise<ApiResponse<DeviceData>> {
        return this.api.get<DeviceData>(PATH + '/' + id);
    }

    getAll(reload: boolean = false): Promise<ApiResponse<DeviceData[]>> {
        if (this.devicesCache && !reload) {
            return this.devicesCache;
        }
        const promise = this.api.get<DeviceData[]>(PATH).then((response) => {
            const devices = response.data || [];
            devices.forEach((device) => {
                device.displayIpAddresses = Array.isArray(device.ipAddresses)
                    ? device.ipAddresses.join(', ')
                    : '';
                device.displayName = (device.name !== undefined && device.name !== ''
                    ? device.name + ' (' + device.displayIpAddresses + ')'
                    : device.displayIpAddresses);
            });
            return { ...response, data: devices };
        }).catch((error) => {
            this.devicesCache = undefined;
            throw error;
        });
        this.devicesCache = promise;
        return promise;
    }

    invalidateCache(): void {
        this.devicesCache = undefined;
    }

    deleteSeveralDevices(mode: string): Promise<ApiResponse<unknown>> {
        return this.api.delete(PATH_ALL + encodeURIComponent(mode)).finally(() => {
            this.invalidateCache();
        });
    }

    deleteDevice(deviceId: string | number | undefined): Promise<ApiResponse<unknown>> {
        return this.api.delete(PATH + '/' + deviceId).catch((error) => {
            // Fixes the legacy implementation which swallowed the rejection.
            throw error;
        }).finally(() => {
            this.invalidateCache();
        });
    }

    resetDevice(device: DeviceData): Promise<ApiResponse<DeviceData>> {
        return this.api.put<DeviceData>(PATH + '/reset/' + device.id, {});
    }

    setScanningInterval(seconds: number): Promise<ApiResponse<unknown>> {
        return this.api.post(PATH_SCAN, seconds);
    }

    getScanningInterval(): Promise<ApiResponse<number>> {
        return this.api.get(PATH_SCAN);
    }

    isScanningAvailable(): Promise<ApiResponse<boolean>> {
        return this.api.get(PATH_SCAN_DEV);
    }

    isAutoEnableNewDevices(): Promise<ApiResponse<boolean>> {
        return this.api.get(PATH_AUTO_ENABLE_NEW_DEVICES);
    }

    setAutoEnableNewDevices(autoEnableNewDevices: boolean): Promise<ApiResponse<unknown>> {
        return this.api.post(PATH_AUTO_ENABLE_NEW_DEVICES, autoEnableNewDevices);
    }

    setAutoEnableNewDevicesAfterActivation(autoEnableNewDevices: boolean): Promise<ApiResponse<unknown>> {
        return this.api.post(PATH_AUTO_ENABLE_NEW_DEVICES_AFTER_ACTIVATION, autoEnableNewDevices);
    }

    scan(): Promise<ApiResponse<unknown>> {
        return this.api.post(PATH_SCAN_DEV).finally(() => {
            this.invalidateCache();
        });
    }

    setDisplayValues(device: DeviceData): DeviceData {
        let ipAddress = '-';
        device.displayIpAddresses = '';
        device.sortingKeyIpAddress = 0;
        device.sortingIpAddress = '';
        if (Array.isArray(device.ipAddresses) && device.ipAddresses.length > 0) {
            const ipAddresses = sortIpAddresses(device.ipAddresses);
            device.sortingKeyIpAddress = sortingKeyIpAddress(ipAddresses[0]);
            device.sortingIpAddress = ipAddresses[0];
            device.displayIpAddresses = ipAddresses.join(',\n');
            ipAddress = ipAddresses[0];
        }
        device.displayIpAddress = ipAddress;
        device.displayMacAddress = device.hardwareAddress !== undefined
            ? String(device.hardwareAddress).toUpperCase()
            : '-';
        device.displayVendor = device.vendor !== undefined ? device.vendor : '-';
        device.displayName = device.name !== undefined && device.name !== ''
            ? device.name
            : device.vendor !== undefined ? device.vendor : ipAddress;
        if (typeof device.lastSeen === 'number' && device.lastSeen > 0) {
            device.lastSeenString = formatRelativeTimestamp(device.lastSeen, this.i18n.locale.value);
        } else {
            device.lastSeen = 0;
            device.lastSeenString = '-';
        }
        switch (device.iconMode) {
            case 'OFF':
                device.displayIconOn = false;
                device.displayIconFiveSeconds = false;
                device.displayIconBrowserOnly = false;
                break;
            case 'ON_ALL_DEVICES':
                device.displayIconOn = true;
                device.displayIconFiveSeconds = false;
                device.displayIconBrowserOnly = false;
                break;
            case 'ON':
                device.displayIconOn = true;
                device.displayIconFiveSeconds = false;
                device.displayIconBrowserOnly = true;
                break;
            case 'FIVE_SECONDS':
                device.displayIconOn = true;
                device.displayIconFiveSeconds = true;
                device.displayIconBrowserOnly = false;
                break;
            case 'FIVE_SECONDS_BROWSER_ONLY':
                device.displayIconOn = true;
                device.displayIconFiveSeconds = true;
                device.displayIconBrowserOnly = true;
                break;
            default:
                break;
        }
        return device;
    }

    getDevicesAssignedOrOperatedByUser(users: UserData[], devices: DeviceData[]): DeviceData[] {
        const userIds = users.map((user) => user.id);
        return devices.filter((device) =>
            userIds.indexOf(device.operatingUser) > -1 || userIds.indexOf(device.assignedUser) > -1);
    }

    reassignDefaultUserToDevices(users: UserData[], devices: DeviceData[]): Promise<unknown[]> {
        const userIds = users.map((user) => user.id);
        const promises: Array<Promise<unknown>> = [];
        devices.forEach((device) => {
            if (userIds.indexOf(device.assignedUser) > -1) {
                device.assignedUser = device.defaultSystemUser;
            }
            if (userIds.indexOf(device.operatingUser) > -1) {
                device.operatingUser = device.assignedUser !== device.defaultSystemUser
                    ? device.assignedUser
                    : device.defaultSystemUser;
            }
            promises.push(this.update(device.id, device));
        });
        return Promise.all(promises);
    }

    getDeviceListSortState(): DeviceListSortState | undefined {
        return this.deviceListSortState ? { ...this.deviceListSortState } : undefined;
    }

    setDeviceListSortState(state: DeviceListSortState): void {
        this.deviceListSortState = { ...state };
    }

    sortByProperty<T extends Record<string, unknown>>(list: T[], property: string): T[] {
        return sortByProperty(list, property);
    }
}

export interface RecordedDomainEntry {
    domain: string;
    count: number;
    blocked: boolean;
    patternBlocked?: number;
    patternPassed?: number;
    hasDnsData?: boolean;
    hasPatternData?: boolean;
}

export interface DeviceRecordingResponse {
    deviceId?: string;
    enabled?: boolean;
    from?: string | number | null;
    to?: string | number | null;
    domains: Record<string, {
        count?: number;
        blocked?: boolean;
        patternBlocked?: number;
        patternPassed?: number;
    }>;
}

const DEVICE_RECORDER_PATH = '/api/adminconsole/device-recorder/';
const DASHBOARD_RECORDER_PATH = '/api/dashboard/domain/recorder/';

export class DeviceRecorderService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    async getRecording(deviceId: string | number): Promise<DeviceRecordingResponse> {
        try {
            const response = await this.api.get<Record<string, any>>(DEVICE_RECORDER_PATH + encodeURIComponent(String(deviceId)));
            const data = response.data;
            if (!data || (typeof data === 'object' && Object.keys(data).length === 0)) {
                // Tolerance for older backends that only expose the dashboard recording endpoint.
                try {
                    const legacy = await this.api.get<Record<string, any>>(DASHBOARD_RECORDER_PATH + encodeURIComponent(String(deviceId)));
                    if (legacy.data && typeof legacy.data === 'object' && Object.keys(legacy.data).length > 0) {
                        return { enabled: true, domains: legacy.data };
                    }
                } catch (legacyError) {
                    // Ignore and return the original empty recording.
                }
            }
            return this.normalizeRecording(data);
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            if (status === 404 && error instanceof ApiError && !(typeof error.data === 'object' && error.data !== null && 'domains' in (error.data as Record<string, unknown>))) {
                // Legacy/alternative backend: read the existing dashboard recording map.
                try {
                    const legacy = await this.api.get<Record<string, any>>(DASHBOARD_RECORDER_PATH + encodeURIComponent(String(deviceId)));
                    return { enabled: true, domains: legacy.data || {} };
                } catch (legacyError) {
                    throw legacyError;
                }
            }
            throw error;
        }
    }

    resetRecording(deviceId: string | number): Promise<ApiResponse<unknown>> {
        return this.api.delete(DEVICE_RECORDER_PATH + encodeURIComponent(String(deviceId)));
    }

    getDecisions(
        deviceId: string | number,
        query: DecisionRequestParams,
        signal?: AbortSignal
    ): Promise<ApiResponse<DecisionResponseDto>> {
        const search = buildDecisionQueryString({ ...query, deviceId: undefined }, { includeDeviceId: false });
        const path = DECISION_DEVICE_BASE_PATH + encodeURIComponent(String(deviceId))
            + '/decisions' + (search ? '?' + search : '');
        return this.api.get<unknown>(path, { timeoutMs: DECISION_TIMEOUT_MS, signal })
            .then((response) => ({
                ...response,
                data: normalizeDecisionResponse(response.data)
            }))
            .catch((error) => {
                const aborted = error instanceof ApiError && error.status === 0 && error.statusText === 'aborted';
                if (!aborted) {
                    this.logger.warn('Unable to load device firewall decisions', decisionErrorKey(error, 'device'));
                }
                throw error;
            });
    }

    normalizeRecording(data: Record<string, any> | undefined | null): DeviceRecordingResponse {
        if (!data) {
            return { domains: {} };
        }
        if (data.domains && typeof data.domains === 'object') {
            return {
                deviceId: data.deviceId,
                enabled: data.enabled !== false,
                from: data.from,
                to: data.to,
                domains: data.domains
            };
        }
        if (data.deviceId !== undefined || data.enabled !== undefined || data.from !== undefined || data.to !== undefined) {
            return {
                deviceId: data.deviceId,
                enabled: data.enabled !== false,
                from: data.from,
                to: data.to,
                domains: {}
            };
        }
        return { enabled: true, domains: data as Record<string, any> };
    }
}

const CLOAKING_PATH = '/api/adminconsole/useragent/';

export class CloakingService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    getCloakedUserAgentByDeviceId(deviceId: unknown, assignedUserId: unknown): Promise<ApiResponse<{ agentName?: string; agentSpec?: string }>> {
        return this.api.get(CLOAKING_PATH + 'cloaked?deviceId=' + deviceId + '&userId=' + assignedUserId);
    }

    setCloakedUserAgentByDeviceId(cloaked: {
        deviceId: unknown;
        userId: unknown;
        userAgentName: string;
        userAgentValue?: string;
    }): Promise<ApiResponse<unknown>> {
        return this.api.put(CLOAKING_PATH + 'cloaked', cloaked);
    }

    getUserAgents(): Promise<ApiResponse<string[]>> {
        return this.api.get(CLOAKING_PATH + 'list');
    }
}

const PAUSE_PATH = '/api/adminconsole/device/pause';
const PAUSE_TIMEOUT_MS = 3000;

export class PauseService {
    private pauseCache = new Map<string, Promise<PauseStatus>>();

    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    getPause(reload: boolean = false, deviceId: string | number | undefined = ''): Promise<PauseStatus> {
        const key = String(deviceId);
        if (this.pauseCache.has(key) && !reload) {
            return this.pauseCache.get(key) as Promise<PauseStatus>;
        }
        const promise = this.api.get<PauseStatus>(PAUSE_PATH + '?deviceId=' + encodeURIComponent(key), {
            timeoutMs: PAUSE_TIMEOUT_MS
        }).then((response) => response.data).catch((error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting pause status failed with status ' + status + ' - ' + String(data));
            this.pauseCache.delete(key);
            throw data !== undefined ? data : error;
        });
        this.pauseCache.set(key, promise);
        return promise;
    }

    setPause(seconds: number, deviceId: string | number | undefined = ''): Promise<PauseStatus> {
        const data = { pausing: seconds };
        return this.api.put<PauseStatus>(PAUSE_PATH + '?deviceId=' + encodeURIComponent(String(deviceId)), data, {
            timeoutMs: PAUSE_TIMEOUT_MS
        }).then((response) => response.data).catch((error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const dataValue = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Setting pause status failed with status ' + status + ' - ' + String(dataValue));
            throw dataValue !== undefined ? dataValue : error;
        });
    }
}
