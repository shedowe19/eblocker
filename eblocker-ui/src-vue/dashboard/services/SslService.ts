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
import type { Logger } from '../logger';
import type { SslStatus } from '../types';
import { DataCache } from './DataCaching';

const PATH = '/api/ssl/status';
const PATH_SSL = '/api/dashboard/ssl/whitelist';

function normalizeCertificateSerial(certSerial: unknown): string | undefined {
    if (typeof certSerial !== 'string') {
        return undefined;
    }
    const trimmed = certSerial.trim();
    return /^[1-9]\d*$/.test(trimmed) ? trimmed : undefined;
}

export class SslService {
    private readonly cache = new DataCache();
    private syncTimer: ReturnType<typeof setInterval> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getSslStatus(reload?: boolean): Promise<ApiResponse<SslStatus>> {
        return this.cache.load(reload, () => this.api.get<SslStatus>(PATH), (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting the SSL status failed with status ' + status + ' - ' + String(data));
        });
    }

    async setDeviceStatus(newStatus: boolean): Promise<unknown> {
        try {
            const response = await this.api.post<unknown>('/api/ssl/device/status', newStatus);
            return response.data;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Setting the device status failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    async whitelistDomain(domain: { label?: string; domains: string[] }): Promise<unknown> {
        try {
            const response = await this.api.post<unknown>(PATH_SSL, domain);
            return response.data;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Whitelist domain failed with status ' + status + ' - ' + String(data));
            throw data !== undefined ? data : error;
        }
    }

    testSsl(deviceId: string | number, certSerial: string | undefined, port: number, setFailState?: boolean): Promise<unknown> {
        return new Promise((resolve, reject) => {
            if (typeof XMLHttpRequest === 'undefined') {
                reject(new Error('XMLHttpRequest unavailable'));
                return;
            }
            if (deviceId === undefined || deviceId === null || String(deviceId).trim() === '') {
                this.logger.warning('Cannot test SSL certificate without device id');
                reject(new Error('device id missing'));
                return;
            }
            const serial = normalizeCertificateSerial(certSerial);
            if (serial === undefined) {
                this.logger.warning('Cannot test SSL certificate without valid certificate serial number');
                reject(new Error('invalid certificate serial number'));
                return;
            }
            const xhr = new XMLHttpRequest();
            xhr.onreadystatechange = () => {
                if (xhr.readyState !== 4) {
                    return;
                }
                if (xhr.status === 200) {
                    resolve(xhr);
                } else if (setFailState) {
                    void this.setSSLFailState(serial).then(() => reject(xhr), () => reject(xhr));
                } else {
                    reject(xhr);
                }
            };
            const host = typeof window !== 'undefined' ? window.location.hostname : 'localhost';
            const sslTestUrl = 'https://' + host + ':' + port + '/' + encodeURIComponent(String(deviceId));
            xhr.open('GET', sslTestUrl, true);
            xhr.send();
        });
    }

    private async setSSLFailState(certSerial: string | undefined): Promise<unknown> {
        const serial = normalizeCertificateSerial(certSerial);
        if (serial === undefined) {
            this.logger.warning('Not marking certificate as uninstalled: invalid certificate serial number');
            return undefined;
        }
        const errorUrl = '/ssl/test/' + encodeURIComponent(serial);
        try {
            const response = await this.api.post<unknown>(errorUrl);
            this.logger.info('Set certificate (serial: ' + serial + ') to state: not installed.');
            return response;
        } catch (response) {
            this.logger.warning('Unable to set certificate (serial: ' + serial + ') to uninstalled: ', response);
            return response;
        }
    }

    start(interval?: number): void {
        if (this.syncTimer === undefined && typeof interval === 'number') {
            this.syncTimer = setInterval(() => {
                void this.getSslStatus(true).catch(() => undefined);
            }, interval);
        } else if (typeof interval !== 'number') {
            this.logger.warn('Cannot start synch timer with interval ', interval);
        }
    }

    stop(): void {
        if (this.syncTimer !== undefined) {
            clearInterval(this.syncTimer);
            this.syncTimer = undefined;
        }
    }
}
