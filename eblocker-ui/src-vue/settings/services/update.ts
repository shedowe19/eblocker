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

export type DrainState = 'idle' | 'waiting' | 'draining' | 'restarting' | 'rebooting';

const DRAIN_STATES: DrainState[] = ['idle', 'waiting', 'draining', 'restarting', 'rebooting'];
const REBOOT_REASON_TOKEN = /^[A-Za-z0-9.+_-]+$/;

export interface RebootStatusInfo {
    rebootPending: boolean;
    rebootScheduledAt: string;
    rebootReason: string;
    drainState: DrainState;
}

export interface RebootReasonEntry {
    id: string;
    key: string;
    token: string;
}

export interface RebootCountdown {
    due: boolean;
    totalSeconds: number;
    hours: number;
    minutes: number;
    seconds: number;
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
    rebootPending?: boolean;
    rebootScheduledAt?: string;
    rebootReason?: string;
    drainState?: string;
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

export function getDrainState(status: Record<string, unknown> | undefined): DrainState {
    const value = status ? status.drainState : undefined;
    return typeof value === 'string' && (DRAIN_STATES as string[]).includes(value)
        ? value as DrainState
        : 'idle';
}

export function getRebootStatus(status: Record<string, unknown> | undefined): RebootStatusInfo {
    if (!status) {
        return { rebootPending: false, rebootScheduledAt: '', rebootReason: '', drainState: 'idle' };
    }
    const pending = status.rebootPending === true;
    return {
        rebootPending: pending,
        rebootScheduledAt: pending && typeof status.rebootScheduledAt === 'string' ? status.rebootScheduledAt : '',
        rebootReason: pending && typeof status.rebootReason === 'string' ? status.rebootReason : '',
        drainState: getDrainState(status)
    };
}

export function parseRebootReasons(value: unknown): string[] {
    if (typeof value !== 'string') {
        return [];
    }
    const seen = new Set<string>();
    const tokens: string[] = [];
    for (const part of value.split(',')) {
        const token = part.trim();
        if (!token || !REBOOT_REASON_TOKEN.test(token) || seen.has(token)) {
            continue;
        }
        seen.add(token);
        tokens.push(token);
    }
    return tokens;
}

export function rebootReasonKey(token: string): string {
    const lower = token.toLowerCase();
    if (lower === 'package-requested') {
        return 'ADMINCONSOLE.UPDATE.REBOOT.REASON.PACKAGE_REQUESTED';
    }
    if (lower === 'linux-base' || lower.startsWith('linux-image') || lower.startsWith('linux-headers') ||
        lower.startsWith('linux-kernel')) {
        return 'ADMINCONSOLE.UPDATE.REBOOT.REASON.KERNEL';
    }
    if (lower === 'libc6' || lower.startsWith('libc6-') || lower === 'libc-bin') {
        return 'ADMINCONSOLE.UPDATE.REBOOT.REASON.LIBC';
    }
    if (lower === 'systemd' || lower.startsWith('systemd-') || lower === 'libsystemd0' || lower === 'udev' ||
        lower.startsWith('udev-')) {
        return 'ADMINCONSOLE.UPDATE.REBOOT.REASON.SYSTEMD';
    }
    if (lower === 'initramfs-tools' || lower.startsWith('initramfs-tools-') || lower === 'busybox' ||
        lower.startsWith('busybox-')) {
        return 'ADMINCONSOLE.UPDATE.REBOOT.REASON.INITRAMFS';
    }
    if (lower === 'grub' || lower.startsWith('grub-') || lower === 'shim' || lower.startsWith('shim-')) {
        return 'ADMINCONSOLE.UPDATE.REBOOT.REASON.BOOTLOADER';
    }
    if (lower === 'kmod') {
        return 'ADMINCONSOLE.UPDATE.REBOOT.REASON.KMOD';
    }
    if (lower === 'dmsetup') {
        return 'ADMINCONSOLE.UPDATE.REBOOT.REASON.DMESETUP';
    }
    return 'ADMINCONSOLE.UPDATE.REBOOT.REASON.UNKNOWN';
}

export function getRebootReasonEntries(value: unknown): RebootReasonEntry[] {
    const entries: RebootReasonEntry[] = [];
    const seen = new Set<string>();
    for (const token of parseRebootReasons(value)) {
        const key = rebootReasonKey(token);
        const unknown = key === 'ADMINCONSOLE.UPDATE.REBOOT.REASON.UNKNOWN';
        const id = unknown ? key + ':' + token : key;
        if (seen.has(id)) {
            continue;
        }
        seen.add(id);
        entries.push({ id, key, token: unknown ? token : '' });
    }
    return entries;
}

export function parseRebootScheduledAt(value: unknown): number | null {
    if (typeof value !== 'string' || value.trim() === '') {
        return null;
    }
    const parsed = Date.parse(value);
    return Number.isFinite(parsed) ? parsed : null;
}

export function getRebootCountdown(value: unknown, nowMs: number): RebootCountdown | null {
    const scheduledMs = parseRebootScheduledAt(value);
    if (scheduledMs === null) {
        return null;
    }
    const diff = scheduledMs - nowMs;
    if (diff <= 0) {
        return { due: true, totalSeconds: 0, hours: 0, minutes: 0, seconds: 0 };
    }
    const totalSeconds = Math.ceil(diff / 1000);
    return {
        due: false,
        totalSeconds,
        hours: Math.floor(totalSeconds / 3600),
        minutes: Math.floor((totalSeconds % 3600) / 60),
        seconds: totalSeconds % 60
    };
}

export function formatRebootCountdown(value: unknown, nowMs: number, i18n: I18n): string {
    const countdown = getRebootCountdown(value, nowMs);
    if (!countdown) {
        return '';
    }
    if (countdown.due) {
        return i18n.t('ADMINCONSOLE.UPDATE.REBOOT.COUNTDOWN.DUE');
    }
    if (countdown.hours > 0) {
        if (countdown.minutes === 0) {
            return i18n.t('ADMINCONSOLE.UPDATE.REBOOT.COUNTDOWN.HOURS_ONLY', { hours: countdown.hours });
        }
        return i18n.t('ADMINCONSOLE.UPDATE.REBOOT.COUNTDOWN.HOURS', {
            hours: countdown.hours,
            minutes: countdown.minutes
        });
    }
    if (countdown.minutes > 0) {
        return i18n.t('ADMINCONSOLE.UPDATE.REBOOT.COUNTDOWN.MINUTES', { minutes: countdown.minutes });
    }
    return i18n.t('ADMINCONSOLE.UPDATE.REBOOT.COUNTDOWN.LESS_THAN_MINUTE');
}

export function drainStateI18nKey(state: DrainState, rebootPending: boolean): string {
    switch (state) {
        case 'waiting':
            return rebootPending
                ? 'ADMINCONSOLE.UPDATE.REBOOT.DRAIN.WAITING_REBOOT'
                : 'ADMINCONSOLE.UPDATE.REBOOT.DRAIN.WAITING_RESTART';
        case 'draining':
            return 'ADMINCONSOLE.UPDATE.REBOOT.DRAIN.DRAINING';
        case 'restarting':
            return 'ADMINCONSOLE.UPDATE.REBOOT.DRAIN.RESTARTING';
        case 'rebooting':
            return 'ADMINCONSOLE.UPDATE.REBOOT.DRAIN.REBOOTING';
        default:
            return '';
    }
}

export interface UpdatingStatusView {
    displayDeviceVersion?: string;
    displayFilterVersion?: string;
    displayLastUpdate?: string;
    displayNextUpdate?: string;
    progress?: number;
    waitingForQuietNetwork?: boolean;
    rebootPending?: boolean;
    rebootScheduledAt?: string;
    rebootReason?: string;
    drainState?: DrainState;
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
        const rebootStatus = getRebootStatus(updatingStatus);
        status.rebootPending = rebootStatus.rebootPending;
        status.rebootScheduledAt = rebootStatus.rebootScheduledAt;
        status.rebootReason = rebootStatus.rebootReason;
        status.drainState = rebootStatus.drainState;
        if (packages.length > 0) {
            status.progress = Math.floor(100 / (packages.length * 4 + 1) * installProgress.length);
        }
        if ((status.progress as number) > 100) {
            status.progress = 100;
        }
        return status;
    }
}
