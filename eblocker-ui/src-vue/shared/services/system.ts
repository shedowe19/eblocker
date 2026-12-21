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
import { ref } from 'vue';
import { ApiClient, ApiError } from '../api/http';

export interface SystemStatus {
    executionState?: string;
    [key: string]: unknown;
}

export interface SystemParameters {
    cpuTemperatureCelsius?: number | null;
    loadAverage1Minute?: number | null;
    loadAverage5Minutes?: number | null;
    loadAverage15Minutes?: number | null;
    memoryAvailableBytes?: number | null;
    memoryTotalBytes?: number | null;
    swapFreeBytes?: number | null;
    swapTotalBytes?: number | null;
    uptimeSeconds?: number | null;
    rootDiskAvailableBytes?: number | null;
    rootDiskTotalBytes?: number | null;
    cpuCoreCount?: number | null;
    architecture?: string | null;
    operatingSystemName?: string | null;
    kernelVersion?: string | null;
    hardwareModel?: string | null;
}

export interface SystemServiceOptions {
    path?: string;
    statusTimeoutMs?: number;
    tokenWatcherIntervalMs?: number;
    logger?: (...args: unknown[]) => void;
}

export type TokenRenewalCallback = (contextName: string) => Promise<unknown> | unknown;

interface TokenWatcher {
    getToken: TokenRenewalCallback;
    contextName: string;
}

const SERVER_NOT_RUNNING_THRESHOLD = 2;

/*
 * Vue/TypeScript equivalent of src/shared/services/system/SystemService.js,
 * covering the polling and reboot/token-renewal behavior needed by setup.
 */
export class SystemService {
    readonly currentStatus = ref<string>('DOWN');
    readonly serverIsRunning = ref<boolean | undefined>(undefined);
    readonly scanning = ref(false);

    private readonly path: string;
    private readonly statusTimeoutMs: number;
    private readonly tokenWatcherIntervalMs: number;
    private readonly logger: (...args: unknown[]) => void;

    private currentServerState: string | undefined;
    private serverNotRunningCounter = 0;
    private currentProcess: string | undefined;
    private hasBeenRebooted = false;
    private isReloadAfterBoot = false;
    private syncTimer: ReturnType<typeof setInterval> | undefined;
    private rebootWatcherTimer: ReturnType<typeof setInterval> | undefined;
    private tokenWatcher: TokenWatcher | undefined;
    private tokenRenewalInProgress = false;
    private systemStatusPromise: Promise<SystemStatus> | undefined;

    constructor(private readonly api: ApiClient, options: SystemServiceOptions = {}) {
        this.path = options.path || '/api/adminconsole/systemstatus';
        this.statusTimeoutMs = options.statusTimeoutMs !== undefined ? options.statusTimeoutMs : 2000;
        this.tokenWatcherIntervalMs = options.tokenWatcherIntervalMs !== undefined
            ? options.tokenWatcherIntervalMs : 5000;
        this.logger = options.logger || ((...args: unknown[]) => console.warn(...args));
    }

    reboot(): Promise<unknown> {
        return this.api.post(this.path + '/reboot', undefined, { timeoutMs: 2000 });
    }

    shutdown(): Promise<unknown> {
        return this.api.post(this.path + '/shutdown', undefined, { timeoutMs: 2000 });
    }

    rebootOnError(): Promise<unknown> {
        return this.api.post(this.path + '/reboot/onerror', undefined, { timeoutMs: 2000 });
    }

    shutdownOnError(): Promise<unknown> {
        return this.api.post(this.path + '/shutdown/onerror', undefined, { timeoutMs: 2000 });
    }

    start(interval: number = 3000): void {
        if (this.syncTimer !== undefined) {
            return;
        }
        if (typeof interval !== 'number') {
            this.logger('Cannot start synch timer with interval ', interval);
            return;
        }
        this.scanning.value = true;
        this.syncTimer = setInterval(() => {
            void this.loadSystemStatus().catch((error) => {
                this.logger('Failed to load system status: ', error);
            });
        }, interval);
    }

    stop(): void {
        if (this.syncTimer !== undefined) {
            clearInterval(this.syncTimer);
            this.syncTimer = undefined;
        }
        this.scanning.value = false;
    }

    isScanningForStatus(): boolean {
        return this.scanning.value;
    }

    getStatusPromise(): Promise<SystemStatus> {
        return this.systemStatusPromise || Promise.reject({});
    }

    loadSystemParameters(): Promise<SystemParameters> {
        return this.api.get<SystemParameters>(this.path + '/parameters', { timeoutMs: 2000 })
            .then((response) => response.data || {});
    }

    loadSystemStatus(): Promise<SystemStatus> {
        const promise = (async (): Promise<SystemStatus> => {
            try {
                const response = await this.api.get<SystemStatus>(this.path, { timeoutMs: this.statusTimeoutMs });
                const state = response.data && typeof response.data.executionState === 'string'
                    ? response.data.executionState : undefined;
                this.currentServerState = state;
                if (state === 'UPDATING' || state === 'BOOTING' || state === 'RUNNING') {
                    this.setCurrentProcess(state);
                }
                if (state === 'BOOTING') {
                    this.hasBeenRebooted = true;
                }
                if (state !== 'RUNNING') {
                    this.serverNotRunningCounter++;
                } else {
                    this.serverNotRunningCounter = 0;
                }
                const running = state === 'RUNNING' || this.serverNotRunningCounter <= SERVER_NOT_RUNNING_THRESHOLD;
                this.serverIsRunning.value = running;
                this.currentStatus.value = state || 'DOWN';
                this.maybeRenewTokenAfterReboot();
                return response.data;
            } catch (error) {
                const status = error instanceof ApiError ? error.status : 0;
                this.serverNotRunningCounter++;
                this.serverIsRunning.value = this.serverNotRunningCounter <= SERVER_NOT_RUNNING_THRESHOLD;
                this.currentServerState = 'DOWN';
                this.currentStatus.value = 'DOWN';
                if (status >= 400 && status <= 499) {
                    throw error instanceof ApiError ? error.data : error;
                }
                // Server error indicates eBlocker is shutting down or rebooting.
                return { executionState: 'DOWN' };
            }
        })();
        this.systemStatusPromise = promise;
        return promise;
    }

    isServerRunning(): boolean | undefined {
        return this.serverIsRunning.value;
    }

    getCurrentStatus(): string {
        return this.currentStatus.value;
    }

    setCurrentProcess(state: string | undefined): void {
        this.currentProcess = state;
    }

    isRestarting(): boolean {
        return this.currentProcess === 'RESTART';
    }

    reloadAfterBoot(bool?: boolean): boolean {
        if (bool !== undefined) {
            this.isReloadAfterBoot = bool;
        }
        return this.isReloadAfterBoot;
    }

    startTokenWatcher(getToken: TokenRenewalCallback, contextName: string): void {
        this.stopTokenWatcher();
        this.tokenWatcher = { getToken, contextName };
        this.rebootWatcherTimer = setInterval(() => {
            this.maybeRenewTokenAfterReboot();
        }, this.tokenWatcherIntervalMs);
    }

    stopTokenWatcher(): void {
        if (this.rebootWatcherTimer !== undefined) {
            clearInterval(this.rebootWatcherTimer);
            this.rebootWatcherTimer = undefined;
        }
        this.tokenWatcher = undefined;
    }

    private maybeRenewTokenAfterReboot(): void {
        if (!this.tokenWatcher || !this.hasBeenRebooted || this.tokenRenewalInProgress) {
            return;
        }
        if (this.currentServerState !== 'RUNNING' || this.serverIsRunning.value !== true) {
            return;
        }
        const watcher = this.tokenWatcher;
        this.hasBeenRebooted = false;
        this.tokenRenewalInProgress = true;
        Promise.resolve()
            .then(() => watcher.getToken(watcher.contextName))
            .catch((error) => {
                this.logger('Failed to renew token after reboot: ', error);
            })
            .finally(() => {
                this.tokenRenewalInProgress = false;
            });
    }
}
