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
import { saveBlobAsFile } from '../../shared/utils/download';
import type { Logger } from '../logger';
import type { VpnHomeStatus } from '../types';
import { DataCache } from './DataCaching';

const PATH = '/api/dashboard/openvpn';
const PATH_CONNECTION_TEST = PATH + '/test';

export class VpnHomeService {
    private readonly statusCache = new DataCache();

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getOpenVpnFileName(deviceId: number | string, osType: string): Promise<ApiResponse<string>> {
        return this.api.get<string>(PATH + '/filename/' + deviceId + '/' + osType);
    }

    startStopServer(status: unknown): Promise<ApiResponse<unknown>> {
        return this.api.post<unknown>(PATH + '/status', status);
    }

    setStatus(status: unknown): Promise<ApiResponse<unknown>> {
        return this.api.post<unknown>(PATH + '/status', status);
    }

    resetServer(): Promise<ApiResponse<unknown>> {
        return this.api.delete<unknown>(PATH + '/status');
    }

    loadStatus(): Promise<ApiResponse<VpnHomeStatus>> {
        return this.statusCache.load(false, () => this.api.get<VpnHomeStatus>(PATH + '/status'));
    }

    loadCertificates(): Promise<ApiResponse<Array<number | string>>> {
        return this.api.get<Array<number | string>>(PATH + '/certificates');
    }

    revokeCertificate(deviceId: number | string): Promise<ApiResponse<unknown>> {
        return this.api.delete<unknown>(PATH + '/certificates/' + deviceId);
    }

    getClientConfigDownloadPath(deviceId: number | string, operatingSystemType: string): string {
        return PATH + '/certificates/downloadClientConf/' + encodeURIComponent(String(deviceId)) +
            '?deviceType=' + encodeURIComponent(operatingSystemType);
    }

    /*
     * Downloads the OpenVPN configuration directly with the Authorization
     * header instead of requesting a legacy URL containing the JWT as query
     * parameter.
     */
    async downloadClientConfiguration(deviceId: number | string, operatingSystemType: string): Promise<string> {
        const result = await this.api.downloadBinary(this.getClientConfigDownloadPath(deviceId, operatingSystemType));
        const filename = result.filename || 'eblocker-mobile.ovpn';
        saveBlobAsFile(result.blob, filename);
        return filename;
    }

    async doConnectionTest(): Promise<ApiResponse<unknown>> {
        await this.startConnectionTest();
        const lastStatus: { data?: unknown } = {};
        for (let attempt = 0; attempt < 20; attempt++) {
            await new Promise((resolve) => setTimeout(resolve, 1000));
            const response = await this.getConnectionTestStatus();
            lastStatus.data = response.data;
            const status = response.data && (response.data as { state?: string }).state;
            if (status === 'SUCCESS') {
                return response;
            }
            if (status === 'ERROR' || status === 'FAILURE') {
                throw response;
            }
        }
        throw { data: lastStatus.data };
    }

    startConnectionTest(): Promise<ApiResponse<unknown>> {
        return this.api.post<unknown>(PATH_CONNECTION_TEST);
    }

    getConnectionTestStatus(): Promise<ApiResponse<unknown>> {
        return this.api.get<unknown>(PATH_CONNECTION_TEST);
    }

    getConnectionTestResult(response: { status?: number; msg?: string; data?: unknown }): {
        status: number | string;
        msg: string;
        data: unknown;
    } {
        const status = (response.data || {}) as Record<string, unknown>;
        let data: unknown;
        if (typeof status.udpMessagesSent === 'number' && typeof status.tcpMessagesSent === 'number') {
            data = 'UDP sent: ' + status.udpMessagesSent + ', received: ' + status.udpMessagesReceived + ' / ' +
                'TCP sent: ' + status.tcpMessagesSent + ', received: ' + status.tcpMessagesReceived;
        } else {
            data = status;
        }
        return {
            status: response.status ? response.status : '-',
            msg: response.msg ? response.msg : '-',
            data
        };
    }
}
