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
import type { NotificationStore } from '../../shared/notifications/NotificationStore';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';
import type { BlockerData } from '../types';

export const BLOCKER_TYPE = {
    PATTERN: 'PATTERN',
    DOMAIN: 'DOMAIN'
} as const;

export const BLOCKER_CATEGORY = {
    ADS: 'ADS',
    TRACKER: 'TRACKER',
    MALWARE: 'MALWARE',
    MALWARE_PATTERN: 'MALWARE_PATTERN',
    MALWARE_DOMAIN: 'MALWARE_DOMAIN',
    PARENTAL_CONTROL: 'PARENTAL_CONTROL',
    CUSTOM: 'CUSTOM',
    CONTENT: 'CONTENT'
} as const;

const BLOCKER_PATH = '/api/blockers/';
// Activating or deactivating a blocker synchronously reloads large filter lists
// on the eBlocker, which can take well over the default 10 s request timeout.
export const BLOCKER_MUTATION_TIMEOUT_MS = 180000;
const BLOCKER_FORMAT = [
    { key: 'AUTO', availableTypeList: [BLOCKER_TYPE.DOMAIN as string] },
    { key: 'EASYLIST', availableTypeList: [BLOCKER_TYPE.PATTERN as string, BLOCKER_TYPE.DOMAIN as string] },
    { key: 'URLS', availableTypeList: [BLOCKER_TYPE.PATTERN as string] },
    { key: 'DOMAINS', availableTypeList: [BLOCKER_TYPE.DOMAIN as string] },
    { key: 'SQUID_ACL', availableTypeList: [BLOCKER_TYPE.DOMAIN as string] },
    { key: 'ETC_HOSTS', availableTypeList: [BLOCKER_TYPE.DOMAIN as string] },
    { key: 'REGEX', availableTypeList: [BLOCKER_TYPE.DOMAIN as string] },
    { key: 'DNSMASQ', availableTypeList: [BLOCKER_TYPE.DOMAIN as string] },
    { key: 'UNBOUND', availableTypeList: [BLOCKER_TYPE.DOMAIN as string] },
    { key: 'RPZ', availableTypeList: [BLOCKER_TYPE.DOMAIN as string] }
];

export interface BlockerQueryConfig {
    params?: Record<string, unknown>;
}

function buildQuery(params?: Record<string, unknown>): string {
    if (!params) {
        return '';
    }
    const parts: string[] = [];
    Object.keys(params).forEach((key) => {
        const value = params[key];
        if (value !== undefined && value !== null) {
            parts.push(encodeURIComponent(key) + '=' + encodeURIComponent(String(value)));
        }
    });
    return parts.length > 0 ? '?' + parts.join('&') : '';
}

export class BlockerService {
    private cache = new Map<string, Promise<ApiResponse<BlockerData[]>>>();

    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    getBlockers(reload: boolean = false, config?: BlockerQueryConfig): Promise<ApiResponse<BlockerData[]>> {
        const url = BLOCKER_PATH + buildQuery(config && config.params);
        if (this.cache.has(url) && !reload) {
            return this.cache.get(url) as Promise<ApiResponse<BlockerData[]>>;
        }
        const request = reload
            ? this.api.get<BlockerData[]>(url, { timeoutMs: BLOCKER_MUTATION_TIMEOUT_MS })
            : this.api.get<BlockerData[]>(url);
        const promise = request.catch((error) => {
            this.cache.delete(url);
            throw error;
        });
        this.cache.set(url, promise);
        return promise;
    }

    invalidateCache(): void {
        this.cache.clear();
    }

    createBlocker(blocker: BlockerData): Promise<ApiResponse<BlockerData>> {
        return this.api.post<BlockerData>(BLOCKER_PATH, blocker, { timeoutMs: BLOCKER_MUTATION_TIMEOUT_MS })
            .finally(() => this.invalidateCache());
    }

    updateBlocker(blocker: BlockerData): Promise<ApiResponse<BlockerData>> {
        return this.api.put<BlockerData>(BLOCKER_PATH + blocker.id, blocker, { timeoutMs: BLOCKER_MUTATION_TIMEOUT_MS })
            .finally(() => this.invalidateCache());
    }

    deleteBlocker(id: number | undefined): Promise<ApiResponse<unknown>> {
        return this.api.delete(BLOCKER_PATH + id, { timeoutMs: BLOCKER_MUTATION_TIMEOUT_MS })
            .finally(() => this.invalidateCache());
    }

    getFormatList(type: string | undefined): Array<{ key: string; availableTypeList: string[] }> {
        return BLOCKER_FORMAT.filter((format) => type !== undefined && format.availableTypeList.indexOf(type) > -1)
            .map((format) => ({ key: format.key, availableTypeList: format.availableTypeList.slice() }));
    }

    getElementHidingStatus(): Promise<ApiResponse<{ enabled?: boolean }>> {
        return this.api.get<{ enabled?: boolean }>('/api/blockers/element-hiding/status');
    }

    updateElementHidingStatus(enabled: boolean): Promise<ApiResponse<{ enabled?: boolean }>> {
        return this.api.put<{ enabled?: boolean }>('/api/blockers/element-hiding/status', enabled);
    }

    getElementHidingRules(): Promise<ApiResponse<string[]>> {
        return this.api.get<string[]>('/api/blockers/element-hiding/');
    }

    updateElementHidingRules(rules: string[]): Promise<ApiResponse<string[]>> {
        return this.api.put<string[]>('/api/blockers/element-hiding/', rules);
    }
}

class SimpleSettingService {
    constructor(
        protected readonly api: AdminApiClient,
        protected readonly logger: Logger,
        private readonly path: string
    ) {}

    get(): Promise<ApiResponse<any>> {
        return this.api.get(this.path).catch((error) => {
            this.logger.error('Error loading settings from ' + this.path, error);
            throw error;
        });
    }

    set(config: unknown): Promise<ApiResponse<any>> {
        return this.api.put(this.path, config).catch((error) => {
            this.logger.error('Error saving settings to ' + this.path, error);
            throw error;
        });
    }
}

export class CaptivePortalService extends SimpleSettingService {
    constructor(api: AdminApiClient, logger: Logger) {
        super(api, logger, '/api/adminconsole/captiveportal');
    }
}

export class CompressionService extends SimpleSettingService {
    constructor(api: AdminApiClient, logger: Logger) {
        super(api, logger, '/api/adminconsole/compressionmode');
    }
}

export class DoNotTrackService extends SimpleSettingService {
    constructor(api: AdminApiClient, logger: Logger) {
        super(api, logger, '/api/adminconsole/dnt');
    }
}

export class ReferrerService extends SimpleSettingService {
    constructor(api: AdminApiClient, logger: Logger) {
        super(api, logger, '/api/adminconsole/referrer');
    }
}

export class WebRtcService extends SimpleSettingService {
    constructor(api: AdminApiClient, logger: Logger) {
        super(api, logger, '/api/adminconsole/webrtc');
    }
}

const RECORDER_PATH = '/api/adminconsole/recorder';
const RECORDER_RESULTS = RECORDER_PATH + '/results';
const RECORDER_WHATIF = RECORDER_PATH + '/whatifmode';

export class AnalysisToolService {
    private statusChecker: ReturnType<typeof setInterval> | undefined;
    private statusCheckActive = false;

    constructor(
        private readonly api: AdminApiClient,
        private readonly notifications: NotificationStore,
        private readonly logger: Logger
    ) {}

    start(transactionRecorderInfo: Record<string, unknown>): Promise<boolean> {
        this.logger.debug('Start recording');
        return this.api.post(RECORDER_PATH, transactionRecorderInfo).then(() => true).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.ANALYSIS_TOOL.NOTIFICATION.ERROR_SERVICE_RECORDER_START', error);
            return false;
        });
    }

    stop(): Promise<boolean> {
        this.logger.debug('Stop recording');
        return this.api.delete(RECORDER_PATH).then(() => true).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.ANALYSIS_TOOL.NOTIFICATION.ERROR_SERVICE_RECORDER_STOP', error);
            return false;
        });
    }

    checkStatus(callback: (info: Record<string, unknown>) => void): void {
        if (this.statusCheckActive) {
            return;
        }
        this.statusCheckActive = true;
        this.api.get<Record<string, unknown>>(RECORDER_PATH).then((response) => {
            callback(response.data);
        }).catch((error) => {
            this.logger.error('Error checking recorder status', error);
        }).finally(() => {
            this.statusCheckActive = false;
        });
    }

    activateStatusCheck(callback: (info: Record<string, unknown>) => void): void {
        if (this.statusChecker !== undefined) {
            return;
        }
        this.statusChecker = setInterval(() => {
            this.checkStatus(callback);
        }, 2000);
    }

    deactivateStatusCheck(): void {
        if (this.statusChecker !== undefined) {
            clearInterval(this.statusChecker);
            this.statusChecker = undefined;
        }
    }

    getAll(): Promise<Array<Record<string, any>>> {
        this.logger.debug('Get recorded transactions');
        return this.api.get<Array<Record<string, any>>>(RECORDER_RESULTS).then((response) => {
            return Array.isArray(response.data) ? response.data : [];
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.ANALYSIS_TOOL.NOTIFICATION.ERROR_SERVICE_RECORDER_GETALL', error);
            return [];
        });
    }

    getWhatIfMode(): Promise<boolean> {
        return this.api.get<{ mode?: boolean }>(RECORDER_WHATIF).then((response) => {
            return response.data ? response.data.mode === true : false;
        }).catch((error) => {
            this.notifications.error(
                'ADMINCONSOLE.SERVICE.ANALYSIS_TOOL.NOTIFICATION.ERROR_SERVICE_RECORDER_GETWHATIFMODE', error);
            return false;
        });
    }

    setWhatIfMode(whatIfMode: boolean): Promise<void> {
        return this.api.put(RECORDER_WHATIF, { mode: whatIfMode }).then(() => undefined).catch((error) => {
            this.notifications.error(
                'ADMINCONSOLE.SERVICE.ANALYSIS_TOOL.NOTIFICATION.ERROR_SERVICE_RECORDER_PUTWHATIFMODE', error);
        });
    }
}

export interface RecordedUrl extends Record<string, any> {
    recordedDomain?: string;
    recordedIp?: string;
    recommendation?: string;
    flag?: string;
    iprangemask?: number;
    selectedDomain?: string;
    selectedIp?: string;
    whitelistedBy?: Array<string[] | string>;
    currentConfig?: string;
    recommendedConfig?: string;
    testingConfig?: string;
    parentDomains?: string[];
}

const RECORDING_PATH = '/api/adminconsole/recording';

function numericalIP(ipaddress: string): number {
    const octets = ipaddress.split('.');
    let numericalip = parseInt(octets[0], 10);
    numericalip = numericalip * 256 + parseInt(octets[1] || '0', 10);
    numericalip = numericalip * 256 + parseInt(octets[2] || '0', 10);
    numericalip = numericalip * 256 + parseInt(octets[3] || '0', 10);
    return numericalip;
}

function minIpRangeNumerical(numip: number, netmask: number): number {
    const hostBits = 32 - netmask;
    if (!(hostBits > 0)) {
        return numip;
    }
    const blockSize = Math.pow(2, hostBits);
    return Math.floor(numip / blockSize) * blockSize;
}

function maxIpRangeNumerical(numip: number, netmask: number): number {
    const hostBits = 32 - netmask;
    if (!(hostBits > 0)) {
        return numip;
    }
    const blockSize = Math.pow(2, hostBits);
    return minIpRangeNumerical(numip, netmask) + blockSize - 1;
}

export class ManualRecordingService {
    private statusChecker: ReturnType<typeof setInterval> | undefined;
    private statusCheckActive = false;

    constructor(
        private readonly api: AdminApiClient,
        private readonly notifications: NotificationStore,
        private readonly logger: Logger
    ) {}

    start(recordingContext: { deviceId: unknown; timeLimit: number; sizeLimit: number }): Promise<boolean> {
        this.logger.debug('Start recording');
        return this.api.post(RECORDING_PATH + '/toggle', {
            recordingStatus: 'start',
            targetID: recordingContext.deviceId,
            timeLimit: recordingContext.timeLimit,
            sizeLimit: recordingContext.sizeLimit
        }).then(() => true).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.MANUAL_RECORDING.NOTIFICATION.ERROR_START', error);
            return false;
        });
    }

    stop(): Promise<boolean> {
        this.logger.debug('Stop recording');
        return this.api.post(RECORDING_PATH + '/toggle', { recordingStatus: 'stop' }).then(() => true).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.MANUAL_RECORDING.NOTIFICATION.ERROR_STOP', error);
            return false;
        });
    }

    domainWhitelistedBy(newUrl: RecordedUrl, whitelistedDomainsByApps: Record<string, string[]>): void {
        let domain = newUrl.recordedDomain;
        if (!domain) {
            return;
        }
        do {
            if (whitelistedDomainsByApps[domain] !== undefined) {
                newUrl.whitelistedBy = newUrl.whitelistedBy || [];
                newUrl.whitelistedBy.push(whitelistedDomainsByApps[domain]);
                newUrl.selectedDomain = domain;
            }
            const dotpos = domain.search('\\.');
            if (dotpos === -1) {
                break;
            }
            domain = domain.substring(dotpos + 1, domain.length);
        } while (domain.length > 0);
    }

    ipWhitelistedBy(newUrl: RecordedUrl, whitelistedIPsByApps: Record<string, string[]>): void {
        const ip = newUrl.recordedIp;
        if (!ip) {
            return;
        }
        let appList: string[] = [];
        if (whitelistedIPsByApps[ip] !== undefined) {
            appList = appList.concat(whitelistedIPsByApps[ip]);
        }
        const numip = numericalIP(ip);
        Object.keys(whitelistedIPsByApps).forEach((iprange) => {
            if (iprange.search('/') < 0) {
                return;
            }
            const parts = iprange.split('/');
            const rangeIPNumerical = numericalIP(parts[0]);
            const netmask = parseInt(parts[1], 10);
            const minIpRangeNum = minIpRangeNumerical(rangeIPNumerical, netmask);
            const maxIpRangeNum = maxIpRangeNumerical(rangeIPNumerical, netmask);
            if (minIpRangeNum <= numip && numip <= maxIpRangeNum) {
                newUrl.flag = 'iprange';
                appList = appList.concat(whitelistedIPsByApps[iprange]);
                if (netmask < (newUrl.iprangemask || 32)) {
                    newUrl.iprangemask = netmask;
                }
            }
            if (appList.length > 0) {
                newUrl.whitelistedBy = appList;
            }
        });
    }

    getResult(recordedUrls: RecordedUrl[], whitelistedDomainsIps: Record<string, string[]>): Promise<RecordedUrl[]> {
        return this.api.get<RecordedUrl[]>(RECORDING_PATH + '/result').then((response) => {
            const newRecordedUrls = Array.isArray(response.data) ? response.data : [];
            let resultsNew = 0;
            newRecordedUrls.forEach((newUrl) => {
                if (typeof newUrl.recordedDomain === 'string' && newUrl.recordedDomain !== '') {
                    newUrl.flag = 'domain';
                } else {
                    newUrl.flag = 'iprange';
                }
                newUrl.iprangemask = 32;
                let found = false;
                recordedUrls.forEach((oldUrl) => {
                    if ((newUrl.flag === 'domain' && oldUrl.recordedDomain === newUrl.recordedDomain) ||
                        (newUrl.flag !== 'domain' && oldUrl.recordedIp === newUrl.recordedIp)) {
                        found = true;
                        if (oldUrl.recommendation === 'RECOMMENDATION_BUMP') {
                            oldUrl.recommendation = newUrl.recommendation;
                            oldUrl.recommendedConfig = getRecommendedConfiguration(oldUrl);
                        }
                    }
                });
                if (!found) {
                    newUrl.whitelistedBy = [];
                    this.ipWhitelistedBy(newUrl, whitelistedDomainsIps);
                    if (!newUrl.whitelistedBy || newUrl.whitelistedBy.length === 0) {
                        this.domainWhitelistedBy(newUrl, whitelistedDomainsIps);
                    }
                    if (newUrl.whitelistedBy) {
                        newUrl.whitelistedBy = newUrl.whitelistedBy.slice().sort();
                        if (newUrl.whitelistedBy.length === 0) {
                            newUrl.whitelistedBy = undefined;
                        }
                    }
                    newUrl.currentConfig = getCurrentConfiguration(newUrl);
                    newUrl.recommendedConfig = getRecommendedConfiguration(newUrl);
                    newUrl.testingConfig = 'NO_CHANGE';
                    if (newUrl.flag === 'domain') {
                        if (!newUrl.selectedDomain) {
                            newUrl.selectedDomain = newUrl.recordedDomain;
                        }
                        newUrl.selectedIp = undefined;
                    } else {
                        newUrl.selectedIp = newUrl.recordedIp;
                        newUrl.selectedDomain = undefined;
                    }
                    recordedUrls.push(newUrl);
                    resultsNew++;
                }
            });
            this.notifications.info('ADMINCONSOLE.SERVICE.MANUAL_RECORDING.NOTIFICATION.SUCCESS_LOADED_RESULTS',
                { new: resultsNew, total: recordedUrls.length });
            return recordedUrls;
        }).catch((error) => {
            this.logger.error('Error loading recorded results', error);
            throw error;
        });
    }

    checkStatus(callback: (status: boolean) => void): void {
        if (this.statusCheckActive) {
            return;
        }
        this.statusCheckActive = true;
        this.api.get<boolean>(RECORDING_PATH + '/status').then((response) => {
            callback(response.data === true);
        }).catch((error) => {
            this.logger.error('Error checking manual recording status', error);
        }).finally(() => {
            this.statusCheckActive = false;
        });
    }

    activateStatusCheck(callback: (status: boolean) => void): void {
        if (this.statusChecker !== undefined) {
            return;
        }
        this.statusChecker = setInterval(() => {
            this.checkStatus(callback);
        }, 2000);
    }

    deactivateStatusCheck(): void {
        if (this.statusChecker !== undefined) {
            clearInterval(this.statusChecker);
            this.statusChecker = undefined;
        }
    }
}

export function getCurrentConfiguration(recordedUrl: RecordedUrl | undefined): string {
    if (!recordedUrl) {
        return 'FILTER';
    }
    if (recordedUrl.whitelistedBy && recordedUrl.whitelistedBy.length > 0) {
        return 'ALLOW';
    }
    return 'FILTER';
}

export function getRecommendedConfiguration(recordedUrl: RecordedUrl | undefined): string {
    if (!recordedUrl || !recordedUrl.recommendation) {
        return 'NONE';
    }
    if (recordedUrl.recommendation === 'RECOMMENDATION_BUMP') {
        return 'FILTER';
    }
    if (recordedUrl.recommendation === 'RECOMMENDATION_WHITELIST') {
        return 'ALLOW';
    }
    return 'NONE';
}

const STATS_TOTAL_PATH = '/api/adminconsole/stats/total';

export class DnsStatisticsService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    getTotalStatistics(type: string): Promise<Record<string, any>> {
        return this.api.get<Record<string, any>>(STATS_TOTAL_PATH + '?type=' + encodeURIComponent(type))
            .then((response) => response.data)
            .catch((error) => {
                const status = error instanceof ApiError ? error.status : 0;
                const data = error instanceof ApiError ? error.data : undefined;
                this.logger.error('Getting total filter statistics failed with status ' + status + ' - ' + String(data));
                throw data !== undefined ? data : error;
            });
    }
}
