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
import type { NotificationStore } from '../../shared/notifications/NotificationStore';
import type { AdminApiClient } from './AdminApi';
import type { FileDownloadService } from './FileDownloadService';
import type { Logger } from '../logger';
import type { DeviceData, TorCountry, VpnHomeStatus, VpnProfile } from '../types';
import type { TorStatusStrictModeDto } from './torStatus';

const TOR_PATH = '/api/adminconsole/tor';

export interface TorStrictModeSetRequest {
    enabled: boolean;
    confirm?: boolean;
}

export interface TorStrictModeSetResponse {
    device?: DeviceData;
    strictMode?: TorStatusStrictModeDto;
}

export class TorService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    getAllTorCountries(): Promise<ApiResponse<TorCountry[]>> {
        return this.api.get<TorCountry[]>(TOR_PATH + '/countries');
    }

    getSelectedTorExitNodes(): Promise<ApiResponse<string[]>> {
        return this.api.get<string[]>(TOR_PATH + '/countries/selected');
    }

    updateSelectedTorExitNodes(nodes: string[]): Promise<ApiResponse<unknown>> {
        return this.api.put(TOR_PATH + '/countries/selected', nodes);
    }

    getDeviceConfig(deviceId: string | number | undefined): Promise<ApiResponse<Record<string, any>>> {
        return this.api.get(TOR_PATH + '/config/' + deviceId);
    }

    setDeviceConfig(config: Record<string, unknown>, deviceId: string | number | undefined): Promise<ApiResponse<unknown>> {
        return this.api.put(TOR_PATH + '/config/' + deviceId, config);
    }

    setStrictMode(deviceId: string | number | undefined, request: TorStrictModeSetRequest): Promise<ApiResponse<TorStrictModeSetResponse>> {
        const body: TorStrictModeSetRequest = request.enabled
            ? (request.confirm === true ? { enabled: true, confirm: true } : { enabled: true })
            : { enabled: false };
        return this.api.put<TorStrictModeSetResponse>(TOR_PATH + '/strict/' + deviceId, body).catch((error) => {
            this.logger.warn('Unable to update strict Tor mode', error);
            throw error;
        });
    }

    getShowWarnings(): Promise<ApiResponse<boolean>> {
        return this.api.get<boolean>(TOR_PATH + '/device/showwarnings').catch((error) => {
            this.logger.error('Unable to get show warnings for Tor activation dialog', error);
            throw error;
        });
    }

    setShowWarnings(value: boolean): Promise<ApiResponse<unknown>> {
        return this.api.post(TOR_PATH + '/device/showwarnings', { showWarnings: value }).catch((error) => {
            this.logger.error('Unable to set show warnings for Tor activation dialog', error);
            throw error;
        });
    }

    getNewTorIdentity(): Promise<ApiResponse<unknown>> {
        return this.api.put(TOR_PATH + '/newidentity').catch((error) => {
            this.logger.error('Unable to get new Tor identity', error);
            throw error;
        });
    }
}

const VPN_PATH = '/api/adminconsole/vpn/';
const VPN_PROFILE = VPN_PATH + 'profile';
const VPN_STATUS_BY_DEVICE = VPN_PROFILE + '/status/';

export interface VpnCompletionDialog {
    parsedOptions?: {
        requiredFiles?: Array<{ option: string; uploaded?: boolean }>;
        validationErrors?: unknown[];
        [key: string]: any;
    } | null;
    requiredFileError?: Record<string, boolean>;
    configurationComplete?: boolean;
    profile: VpnProfile;
    [key: string]: any;
}

export class VpnService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    createProfile(profile: VpnProfile): Promise<ApiResponse<VpnProfile>> {
        return this.api.post(VPN_PROFILE, profile);
    }

    getProfile(profile: VpnProfile): Promise<ApiResponse<VpnProfile>> {
        return this.api.get(VPN_PROFILE + '/' + profile.id);
    }

    getProfiles(): Promise<ApiResponse<VpnProfile[]>> {
        return this.api.get(VPN_PROFILE + 's');
    }

    updateProfile(profile: VpnProfile): Promise<ApiResponse<VpnProfile>> {
        return this.api.put(VPN_PROFILE + '/' + profile.id, profile);
    }

    deleteProfile(profile: VpnProfile): Promise<ApiResponse<unknown>> {
        return this.api.delete(VPN_PROFILE + '/' + profile.id);
    }

    getProfileConfig(profile: VpnProfile): Promise<ApiResponse<Record<string, any>>> {
        return this.api.get<Record<string, any>>(VPN_PROFILE + '/' + profile.id + '/config');
    }

    uploadProfileConfig(profile: VpnProfile, config: Blob | ArrayBuffer | Uint8Array | string): Promise<ApiResponse<Record<string, any>>> {
        return this.api.putBinary<Record<string, any>>(VPN_PROFILE + '/' + profile.id + '/config', config, 'application/octet-stream');
    }

    uploadProfileConfigOption(
        profile: VpnProfile,
        optionParam: string,
        optionContent: Blob | ArrayBuffer | Uint8Array | string
    ): Promise<ApiResponse<Record<string, any>>> {
        return this.api.putBinary<Record<string, any>>(VPN_PROFILE + '/' + profile.id + '/config/' + optionParam, optionContent, 'application/octet-stream');
    }

    setVpnStatus(profile: VpnProfile, status: Record<string, unknown>): Promise<ApiResponse<Record<string, any>>> {
        return this.api.put(VPN_PROFILE + '/' + profile.id + '/status', status);
    }

    getVpnStatus(profile: VpnProfile): Promise<ApiResponse<Record<string, any>>> {
        return this.api.get(VPN_PROFILE + '/' + profile.id + '/status');
    }

    getVpnDeviceStatus(profile: VpnProfile, deviceId: string | number | undefined): Promise<ApiResponse<Record<string, any>>> {
        return this.api.get(VPN_PROFILE + '/' + profile.id + '/status/' + deviceId);
    }

    getVpnStatusByDeviceId(deviceId: unknown): Promise<ApiResponse<{ up?: boolean; [key: string]: unknown }>> {
        return this.api.get(VPN_STATUS_BY_DEVICE + deviceId);
    }

    setVpnDeviceStatus(profile: VpnProfile, deviceId: string | number | undefined, status: boolean): Promise<ApiResponse<Record<string, any>>> {
        return this.api.put(VPN_PROFILE + '/' + profile.id + '/status/' + deviceId, status);
    }

    updateCompletionStatus(dialog: VpnCompletionDialog): VpnCompletionDialog {
        const tmpDialog: VpnCompletionDialog = { ...dialog };
        if (!tmpDialog.parsedOptions) {
            tmpDialog.configurationComplete = false;
            return tmpDialog;
        }
        const requiredFiles = tmpDialog.parsedOptions.requiredFiles;
        const requiredFilesUploaded = requiredFiles === undefined
            ? true
            : !requiredFiles.some((file) => !file.uploaded || (tmpDialog.requiredFileError && tmpDialog.requiredFileError[file.option]));
        const validationErrors = tmpDialog.parsedOptions.validationErrors;
        const noValidationErrors = validationErrors === undefined || validationErrors.length === 0;
        tmpDialog.configurationComplete = requiredFilesUploaded && noValidationErrors;
        return tmpDialog;
    }
}

const OPENVPN_PATH = '/api/adminconsole/openvpn';
const PATH_CONNECTION_TEST = OPENVPN_PATH + '/test';
const PATH_HOSTNAME_TEST = OPENVPN_PATH + '/dns';
const STATUS_UPDATE_TIMEOUT = 60000;
const CONNECTION_TEST_INTERVAL = 1000;
const CONNECTION_TEST_REPEAT = 20;

interface Deferred<T> {
    promise: Promise<T>;
    resolve: (value: T) => void;
    reject: (reason?: unknown) => void;
}

function createDeferred<T>(): Deferred<T> {
    let resolve!: (value: T) => void;
    let reject!: (reason?: unknown) => void;
    const promise = new Promise<T>((res, rej) => {
        resolve = res;
        reject = rej;
    });
    return { promise, resolve, reject };
}

export class VpnHomeService {
    private connectionTestDeferred: Deferred<ApiResponse<Record<string, any>>> | undefined;
    private hostTestDeferred: Deferred<void> | undefined;
    private connectionTestInterval: ReturnType<typeof setInterval> | undefined;
    private connectionTestIntervalRepeat = CONNECTION_TEST_REPEAT;
    private connectionTestCancelled = false;
    private lastStatus: Record<string, any> | undefined;

    constructor(
        private readonly api: AdminApiClient,
        private readonly notifications: NotificationStore,
        private readonly logger: Logger,
        private readonly fileDownload?: FileDownloadService
    ) {}

    startStopServer(status: VpnHomeStatus): Promise<ApiResponse<VpnHomeStatus>> {
        return this.api.post<VpnHomeStatus>(OPENVPN_PATH + '/status', status, { timeoutMs: STATUS_UPDATE_TIMEOUT })
            .catch((error) => {
                this.notifications.error('ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.SERVER_START', error);
                throw error;
            });
    }

    setStatus(status: VpnHomeStatus): Promise<ApiResponse<VpnHomeStatus>> {
        return this.api.post<VpnHomeStatus>(OPENVPN_PATH + '/status', status, { timeoutMs: STATUS_UPDATE_TIMEOUT })
            .catch((error) => {
                this.notifications.error('ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.SERVER_POST', error);
                throw error;
            });
    }

    resetServer(): Promise<ApiResponse<unknown>> {
        return this.api.delete(OPENVPN_PATH + '/status').catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.SERVER_RESET', error);
            throw error;
        });
    }

    loadStatus(): Promise<ApiResponse<VpnHomeStatus>> {
        return this.api.get<VpnHomeStatus>(OPENVPN_PATH + '/status').catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.SERVER_GET', error);
            throw error;
        });
    }

    loadCertificates(): Promise<ApiResponse<string[]>> {
        return this.api.get<string[]>(OPENVPN_PATH + '/certificates').catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.CERTIFICATES_GET', error);
            throw error;
        });
    }

    /*
     * The legacy URL-generating endpoint (JWT in the query string) was
     * removed; configurations are downloaded directly with the
     * Authorization header.
     */
    getClientConfigDownloadPath(deviceId: string | number | undefined, operatingSystemType: string): string {
        return OPENVPN_PATH + '/certificates/downloadClientConf/' + encodeURIComponent(String(deviceId)) +
            '?deviceType=' + encodeURIComponent(operatingSystemType);
    }

    async downloadClientConfig(deviceId: string | number | undefined, operatingSystemType: string): Promise<string> {
        if (!this.fileDownload) {
            throw 'download-not-supported';
        }
        const path = this.getClientConfigDownloadPath(deviceId, operatingSystemType);
        try {
            return await this.fileDownload.download(path, 'eblocker-mobile.ovpn', { timeoutMs: STATUS_UPDATE_TIMEOUT });
        } catch (error) {
            this.notifications.error('ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.CONFIG_DOWNLOAD', error);
            throw error;
        }
    }

    enableDevice(deviceId: string | number | undefined): Promise<ApiResponse<unknown>> {
        return this.api.post(OPENVPN_PATH + '/enable/' + deviceId).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.ENABLE_DEVICE', error);
            throw error;
        });
    }

    disableDevice(deviceId: string | number | undefined): Promise<ApiResponse<unknown>> {
        return this.api.post(OPENVPN_PATH + '/disable/' + deviceId).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.DISABLE_DEVICE', error);
            throw error;
        });
    }

    setPrivateNetworkAccess(deviceId: string | number | undefined, privateNetworkAccess: unknown): Promise<ApiResponse<unknown>> {
        return this.api.put(OPENVPN_PATH + '/privateNetworkAccess/' + deviceId, privateNetworkAccess).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.PRIVATE_NETWORK_ACCESS', error);
            throw error;
        });
    }

    doConnectionTest(): Promise<ApiResponse<Record<string, any>>> {
        this.cancelPendingConnectionTest();
        this.connectionTestCancelled = false;
        this.connectionTestIntervalRepeat = CONNECTION_TEST_REPEAT;
        const deferred = createDeferred<ApiResponse<Record<string, any>>>();
        this.connectionTestDeferred = deferred;
        this.startConnectionTest().then(() => {
            if (!this.connectionTestCancelled) {
                this.startPollingForConnectionStatus();
            }
        }, (error) => {
            deferred.reject(error);
        });
        return deferred.promise;
    }

    cancelConnectionTest(): void {
        if (this.connectionTestDeferred) {
            this.connectionTestDeferred.reject({ customReason: 'CANCELED' });
            this.connectionTestDeferred = undefined;
        }
        this.connectionTestCancelled = true;
        this.stopConnectionTest().catch(() => undefined);
        this.stopPollingForConnectionStatus();
    }

    private cancelPendingConnectionTest(): void {
        if (this.connectionTestDeferred) {
            this.connectionTestDeferred.reject({ customReason: 'CANCELED' });
            this.connectionTestDeferred = undefined;
        }
        this.stopPollingForConnectionStatus();
    }

    private startPollingForConnectionStatus(): void {
        this.stopPollingForConnectionStatus();
        this.connectionTestInterval = setInterval(() => {
            this.pollForConnectionStatusUpdate();
        }, CONNECTION_TEST_INTERVAL);
    }

    private stopPollingForConnectionStatus(): void {
        if (this.connectionTestInterval !== undefined) {
            clearInterval(this.connectionTestInterval);
            this.connectionTestInterval = undefined;
        }
    }

    private pollForConnectionStatusUpdate(): void {
        const deferred = this.connectionTestDeferred;
        if (!deferred) {
            this.stopPollingForConnectionStatus();
            return;
        }
        this.connectionTestIntervalRepeat--;
        this.logger.debug('Polling for connection test status (' + this.connectionTestIntervalRepeat + ' sec).');
        if (this.connectionTestIntervalRepeat <= 0) {
            this.logger.debug('Stop polling for connection test status');
            this.stopPollingForConnectionStatus();
            deferred.reject({ data: this.lastStatus });
            return;
        }
        this.getConnectionTestStatus().then((response) => {
            this.lastStatus = response.data;
            const status = response.data ? response.data.state : undefined;
            if (status === 'SUCCESS') {
                this.stopPollingForConnectionStatus();
                this.connectionTestDeferred = undefined;
                deferred.resolve(response);
            } else if (status === 'ERROR' || status === 'FAILURE') {
                this.stopPollingForConnectionStatus();
                this.connectionTestDeferred = undefined;
                deferred.reject(response);
            } else {
                this.logger.debug('Status not yet decided: ' + status);
            }
        }).catch((error) => {
            this.logger.error('Error polling connection test status', error);
            this.stopPollingForConnectionStatus();
            this.connectionTestDeferred = undefined;
            deferred.reject(error);
        });
    }

    startConnectionTest(): Promise<ApiResponse<Record<string, any>>> {
        return this.api.post(PATH_CONNECTION_TEST, {});
    }

    stopConnectionTest(): Promise<ApiResponse<unknown>> {
        return this.api.delete(PATH_CONNECTION_TEST);
    }

    getConnectionTestStatus(): Promise<ApiResponse<Record<string, any>>> {
        return this.api.get(PATH_CONNECTION_TEST);
    }

    getConnectionTestResult(response: any): { status: unknown; msg: unknown; data: unknown } {
        const status = response && response.data ? response.data : {};
        let data: unknown;
        if (status && status.udpMessagesSent !== undefined && status.tcpMessagesSent !== undefined) {
            data = 'UDP sent: ' + status.udpMessagesSent + ', received: ' + status.udpMessagesReceived + ' / ' +
                'TCP sent: ' + status.tcpMessagesSent + ', received: ' + status.tcpMessagesReceived;
        } else {
            data = status;
        }
        const responseStatus = response && response.status !== undefined ? response.status : '-';
        const msg = response && response.msg !== undefined ? response.msg
            : response && response.statusText !== undefined && response.statusText !== '' ? response.statusText : '-';
        return {
            status: responseStatus,
            msg,
            data
        };
    }

    doHostnameTest(): Promise<void> {
        const deferred = createDeferred<void>();
        this.hostTestDeferred = deferred;
        this.api.post(PATH_HOSTNAME_TEST, {}).then((response) => {
            this.logger.info('hostname result', response.data);
            this.hostTestDeferred = undefined;
            if (response.data) {
                deferred.resolve();
            } else {
                deferred.reject(false);
            }
        }).catch(() => {
            this.hostTestDeferred = undefined;
            deferred.reject(true);
        });
        return deferred.promise;
    }

    cancelHostNameTest(): void {
        if (this.hostTestDeferred) {
            this.hostTestDeferred.reject({ customReason: 'CANCELED' });
            this.hostTestDeferred = undefined;
        }
    }

    stopAllTests(): void {
        this.stopPollingForConnectionStatus();
        if (this.connectionTestDeferred) {
            this.connectionTestDeferred.reject({ customReason: 'CANCELED' });
            this.connectionTestDeferred = undefined;
        }
        if (this.hostTestDeferred) {
            this.hostTestDeferred.reject({ customReason: 'CANCELED' });
            this.hostTestDeferred = undefined;
        }
    }
}

export class UpnpService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    mapVpnPorts(port: number): Promise<ApiResponse<unknown>> {
        return this.api.put('/api/adminconsole/upnpn/' + port).catch((error) => {
            this.logger.error('Unable to map VPN ports', error);
            throw error;
        });
    }
}

export class DoctorService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    runDiagnosis(): Promise<ApiResponse<Array<Record<string, any>>>> {
        return this.api.get<Array<Record<string, any>>>('/api/adminconsole/doctor/diagnosis').catch((error) => {
            this.logger.error('Unable to get diagnosis', error);
            throw error;
        });
    }
}
