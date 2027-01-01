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
import type { I18n } from '../../shared/i18n';
import { formatLocaleDate } from './utils';

const PATH = '/api/adminconsole/updates/';

const QUIET_NETWORK_PREFIX = 'Update: waiting for quiet network:';
const QUIET_NETWORK_WAITING_PREFIX = QUIET_NETWORK_PREFIX + ' active traffic';
const QUIET_NETWORK_RESUME_PREFIXES = [
    QUIET_NETWORK_PREFIX + ' network quiet, proceeding',
    QUIET_NETWORK_PREFIX + ' deferral limit reached, proceeding',
    QUIET_NETWORK_PREFIX + ' manual update requested, proceeding'
];
const QUIET_NETWORK_CLEAR_PREFIXES = [
    'Update: traffic counters unavailable, proceeding',
    'Update: manual update, skipping quiet-network deferral',
    'Update: quiet-network deferral disabled'
];
const INSTALL_PROGRESS_PREFIXES = ['Get:', 'Preparing to unpack', 'Unpacking ', 'Setting up '];

export const QUIET_UPDATE_MIN = 1;
export const QUIET_UPDATE_MAX = 86400;
export const QUIET_UPDATE_DEFAULTS: QuietUpdateSettings = {
    enabled: true,
    maxWait: 900,
    quietWindow: 30,
    interval: 5,
    thresholdKib: 8
};

export interface QuietUpdateSettings {
    enabled: boolean;
    maxWait: number;
    quietWindow: number;
    interval: number;
    thresholdKib: number;
}

export interface QuietUpdateConfig {
    quietUpdateEnabled?: boolean;
    quietUpdateMaxWait?: number;
    quietUpdateWindow?: number;
    quietUpdateInterval?: number;
    quietUpdateThresholdKib?: number;
}

export interface AutomaticUpdateConfig extends QuietUpdateConfig {
    beginHour: number;
    beginMin: number;
    endHour: number;
    endMin: number;
}

export interface UpdateStatus extends QuietUpdateConfig {
    updating?: boolean;
    recovering?: boolean;
    checking?: boolean;
    updatesAvailable?: boolean;
    automaticUpdatesActivated?: boolean;
    automaticUpdatesAllowed?: boolean;
    projectVersion?: string;
    listsPacketVersion?: string;
    updateablePackages?: string[];
    updateProgress?: unknown[];
    disabled?: boolean;
    lastUpdateAttemptFailed?: boolean;
    lastAutomaticUpdate?: string;
    nextAutomaticUpdate?: string;
    beginHour?: number;
    beginMin?: number;
    endHour?: number;
    endMin?: number;
    [key: string]: unknown;
}

function effectiveInteger(value: unknown, fallback: number): number {
    return typeof value === 'number' && Number.isInteger(value) && value >= QUIET_UPDATE_MIN && value <= QUIET_UPDATE_MAX
        ? value
        : fallback;
}

export function getQuietUpdateSettings(status: Record<string, unknown> | undefined, fallback: QuietUpdateSettings = QUIET_UPDATE_DEFAULTS): QuietUpdateSettings {
    if (!status) {
        return { ...fallback };
    }
    return {
        enabled: typeof status.quietUpdateEnabled === 'boolean' ? status.quietUpdateEnabled : fallback.enabled,
        maxWait: effectiveInteger(status.quietUpdateMaxWait, fallback.maxWait),
        quietWindow: effectiveInteger(status.quietUpdateWindow, fallback.quietWindow),
        interval: effectiveInteger(status.quietUpdateInterval, fallback.interval),
        thresholdKib: effectiveInteger(status.quietUpdateThresholdKib, fallback.thresholdKib)
    };
}

export function isValidQuietUpdateValue(value: unknown): boolean {
    return typeof value === 'number' && Number.isInteger(value) && value >= QUIET_UPDATE_MIN && value <= QUIET_UPDATE_MAX;
}

export function validateQuietUpdateValues(values: {
    maxWait: unknown;
    quietWindow: unknown;
    interval: unknown;
    thresholdKib: unknown;
}): Record<'maxWait' | 'quietWindow' | 'interval' | 'thresholdKib', boolean> {
    return {
        maxWait: isValidQuietUpdateValue(values.maxWait),
        quietWindow: isValidQuietUpdateValue(values.quietWindow),
        interval: isValidQuietUpdateValue(values.interval),
        thresholdKib: isValidQuietUpdateValue(values.thresholdKib)
    };
}

export interface UpdatingStatusView {
    displayDeviceVersion?: string;
    displayFilterVersion?: string;
    displayLastUpdate?: string;
    displayNextUpdate?: string;
    progress?: number;
    waitingForQuietNetwork?: boolean;
    [key: string]: unknown;
}

export class UpdateService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly i18n: I18n
    ) {}

    getStatus(): Promise<ApiResponse<UpdateStatus>> {
        return this.api.get(PATH + 'status');
    }

    setStatus(config: { updating?: boolean; recovering?: boolean }): Promise<ApiResponse<UpdateStatus>> {
        return this.api.post(PATH + 'status', config);
    }

    getAutoUpdateInfo(): Promise<ApiResponse<Record<string, unknown>>> {
        return this.api.get(PATH + 'autoupdate');
    }

    setAutoUpdateStatus(status: boolean): Promise<ApiResponse<UpdateStatus>> {
        return this.api.post(PATH + 'automaticUpdatesStatus', { automaticUpdatesActivated: status });
    }

    setAutoUpdateConfig(config: AutomaticUpdateConfig): Promise<ApiResponse<UpdateStatus>> {
        return this.api.post(PATH + 'automaticUpdatesConfig', config);
    }

    checkForUpdates(): Promise<ApiResponse<unknown>> {
        return this.api.get(PATH + 'check');
    }

    getUpdatingStatus(systemStatusDetails: Record<string, unknown> | undefined): UpdatingStatusView | undefined {
        const updatingStatus = systemStatusDetails && systemStatusDetails.updatingStatus as Record<string, any> | undefined;
        if (!updatingStatus) {
            return undefined;
        }
        const status: UpdatingStatusView = { ...updatingStatus };
        if (updatingStatus.projectVersion !== undefined) {
            status.displayDeviceVersion = updatingStatus.projectVersion;
        }
        if (typeof updatingStatus.listsPacketVersion === 'string' && updatingStatus.listsPacketVersion.length >= 14) {
            const v = updatingStatus.listsPacketVersion;
            status.displayFilterVersion = v.substr(0, 4) + '-' + v.substr(4, 2) + '-' + v.substr(6, 2) + '-' +
                v.substr(8, 2) + '-' + v.substr(10, 2) + '-' + v.substr(12, 2);
        }
        const dateTimeFormat = 'ADMINCONSOLE.SERVICE.SYSTEM.DATE_TIME_FORMAT';
        if (typeof updatingStatus.lastAutomaticUpdate === 'string' && updatingStatus.lastAutomaticUpdate !== '') {
            status.displayLastUpdate = formatLocaleDate(updatingStatus.lastAutomaticUpdate, dateTimeFormat, this.i18n) || '-';
        } else {
            status.displayLastUpdate = '-';
        }
        if (typeof updatingStatus.nextAutomaticUpdate === 'string' && updatingStatus.nextAutomaticUpdate !== '') {
            status.displayNextUpdate = formatLocaleDate(updatingStatus.nextAutomaticUpdate, dateTimeFormat, this.i18n) || '-';
        } else {
            status.displayNextUpdate = '-';
        }
        status.progress = 0;
        const packages = Array.isArray(updatingStatus.updateablePackages) ? updatingStatus.updateablePackages : [];
        const progress = Array.isArray(updatingStatus.updateProgress) ? updatingStatus.updateProgress : [];
        // updateProgress is cumulative: derive the current phase from the latest
        // relevant line so a wait ends when installation resumes (quiet window
        // elapsed, deferral limit reached, manual preemption or install output).
        let waitingForQuietNetwork = false;
        const installProgress: unknown[] = [];
        for (const line of progress) {
            if (typeof line === 'string') {
                if (line.startsWith('Update: ')) {
                    if (line.startsWith(QUIET_NETWORK_PREFIX)) {
                        if (line.startsWith(QUIET_NETWORK_WAITING_PREFIX)) {
                            waitingForQuietNetwork = true;
                        } else if (QUIET_NETWORK_RESUME_PREFIXES.some((prefix) => line.startsWith(prefix))) {
                            waitingForQuietNetwork = false;
                        }
                    } else if (QUIET_NETWORK_CLEAR_PREFIXES.some((prefix) => line.startsWith(prefix))) {
                        waitingForQuietNetwork = false;
                    }
                    continue;
                }
                if (INSTALL_PROGRESS_PREFIXES.some((prefix) => line.startsWith(prefix))) {
                    waitingForQuietNetwork = false;
                }
            }
            installProgress.push(line);
        }
        status.waitingForQuietNetwork = waitingForQuietNetwork;
        if (packages.length > 0) {
            status.progress = Math.floor(100 / (packages.length * 4 + 1) * installProgress.length);
        }
        if ((status.progress as number) > 100) {
            status.progress = 100;
        }
        return status;
    }
}
