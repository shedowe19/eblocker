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
import { extractFilename } from './FileDownloadService';
import type { FileDownloadService } from './FileDownloadService';
import type { Logger } from '../logger';

const EVENTS_PATH = '/api/adminconsole/events';
const TASKS_LOG_PATH = '/api/adminconsole/tasks/log';
const TASKS_CONFIG_PATH = '/api/adminconsole/tasks/viewConfig';
const TASKS_STATS_PATH = '/api/adminconsole/tasks/stats';
const REPORT_PATH = '/api/adminconsole/diagnostics/report';
const REPORT_PREVIEW_PATH = '/api/adminconsole/diagnostics/preview';
const REPORT_DOWNLOAD_PATH = '/api/adminconsole/diagnostics/download';
const REPORT_DOWNLOAD_FILENAME = 'eblocker-diagnostics-report.zip';
const REPORT_DOWNLOAD_TIMEOUT = 120000;
const FACTORY_RESET_PATH = '/api/adminconsole/factoryreset';
const FACTORY_RESET_VERIFY_PATH = FACTORY_RESET_PATH + '/verify';
const BACKUP_PATH = '/api/configbackup/';
const RESTORE_PATH = '/api/adminconsole/restore/';
const TIMEZONE_PATH = '/api/adminconsole/timezone/';
const BACKUP_TIMEOUT = 300000;

export class EventService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    getEvents(): Promise<ApiResponse<Array<Record<string, any>>>> {
        return this.api.get<Array<Record<string, any>>>(EVENTS_PATH).catch((error) => {
            this.logger.error('Error getting events ', error);
            throw error;
        });
    }
}

export interface TasksViewConfig {
    enabled?: boolean;
    hiddenColumns?: string[];
    [key: string]: unknown;
}

export class TasksService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    getLog(): Promise<Record<string, Array<Record<string, any>>>> {
        return this.api.get(TASKS_LOG_PATH).then((response) => response.data as Record<string, Array<Record<string, any>>>)
            .catch((error) => {
                this.logger.error('Error getting tasks log', error);
                throw error;
            });
    }

    getConfig(): Promise<TasksViewConfig> {
        return this.api.get(TASKS_CONFIG_PATH).then((response) => response.data as TasksViewConfig)
            .catch((error) => {
                this.logger.error('Error getting tasks config', error);
                throw error;
            });
    }

    setConfig(config: TasksViewConfig): Promise<TasksViewConfig> {
        return this.api.put(TASKS_CONFIG_PATH, config).then((response) => response.data as TasksViewConfig)
            .catch((error) => {
                this.logger.error('Error setting tasks config', error);
                throw error;
            });
    }

    getStats(): Promise<Record<string, Record<string, unknown>>> {
        return this.api.get(TASKS_STATS_PATH).then((response) => response.data as Record<string, Record<string, unknown>>)
            .catch((error) => {
                this.logger.error('Error getting tasks stats', error);
                throw error;
            });
    }
}

export type DiagnosticsProfile = 'SHORT' | 'SUPPORT' | 'DETAIL';

export type DiagnosticsReportState =
    | 'NOT_STARTED'
    | 'NOT_RUNNING'
    | 'PENDING'
    | 'RUNNING'
    | 'FINISHED'
    | 'FAILED'
    | 'CANCELLED'
    | 'EXPIRED'
    | 'ERROR';

export interface DiagnosticsReportStatus {
    jobId?: string;
    profile?: DiagnosticsProfile;
    state: DiagnosticsReportState | string;
    error?: string;
}

export interface DiagnosticsReportStart {
    jobId?: string;
    profile?: DiagnosticsProfile;
    state?: DiagnosticsReportState | string;
}

export type DiagnosticsSectionState = 'INCLUDED' | 'REDACTED' | 'SUMMARY' | 'WITHHELD' | 'UNCLASSIFIED';

export interface DiagnosticsSection {
    id?: string;
    title?: string;
    entryPath?: string;
    bytes?: number;
    status?: DiagnosticsSectionState | string;
    sha256?: string;
    redactions?: Record<string, number>;
    withheldCount?: number;
    originalLines?: number;
    includedLines?: number;
    lineLimit?: number;
    curation?: string;
}

export interface DiagnosticsWithheldEntry {
    sectionId?: string;
    entryPath?: string;
    reason?: string;
}

export interface DiagnosticsManifest {
    schemaVersion?: number;
    // Schema version 2 adds net/fields_dropped counters, log curation fields on
    // sections and the verification_failed withheld reason.
    reportId?: string;
    profile?: DiagnosticsProfile;
    scope?: string;
    anonymization?: string;
    generatedAt?: string;
    manifestSha256?: string;
    sections?: DiagnosticsSection[];
    redactionCounts?: Record<string, number>;
    withheld?: DiagnosticsWithheldEntry[];
}

export interface DiagnosticsPreviewSnippet {
    id?: string;
    title?: string;
    content?: string;
    label?: string;
    text?: string;
    truncated?: boolean;
}

export interface DiagnosticsPreview {
    jobId?: string;
    profile?: DiagnosticsProfile;
    state?: DiagnosticsReportState | string;
    sizeBytes?: number;
    fileCount?: number;
    manifest?: DiagnosticsManifest;
    snippets?: DiagnosticsPreviewSnippet[];
    warnings?: string[];
}

export function normalizeReportStatus(data: unknown): DiagnosticsReportStatus {
    if (typeof data === 'string') {
        return { state: data };
    }
    if (data !== null && typeof data === 'object') {
        const record = data as Record<string, unknown>;
        const state = typeof record.state === 'string' ? record.state : 'UNKNOWN';
        return {
            ...(record as object),
            state,
            ...(typeof record.jobId === 'string' ? { jobId: record.jobId } : {}),
            ...(typeof record.profile === 'string' ? { profile: record.profile as DiagnosticsProfile } : {}),
            ...(typeof record.error === 'string' ? { error: record.error } : {})
        } as DiagnosticsReportStatus;
    }
    return { state: 'UNKNOWN' };
}

export function diagnosticsErrorKey(
    error: unknown,
    fallback: string = 'ADMINCONSOLE.REPORT.ERROR.UNKNOWN'
): string {
    if (error instanceof ApiError) {
        switch (error.status) {
            case 0:
                if (error.statusText === 'timeout') {
                    return 'ADMINCONSOLE.REPORT.ERROR.TIMEOUT';
                }
                break;
            case 400:
                return 'ADMINCONSOLE.REPORT.ERROR.INVALID';
            case 401:
                return 'ADMINCONSOLE.REPORT.ERROR.UNAUTHORIZED';
            case 404:
                return 'ADMINCONSOLE.REPORT.ERROR.NOT_FOUND';
            case 409:
                return 'ADMINCONSOLE.REPORT.ERROR.CONFLICT';
            case 503:
                return 'ADMINCONSOLE.REPORT.ERROR.UNAVAILABLE';
            default:
                break;
        }
    }
    return fallback;
}

export class DiagnosticsService {
    readonly downloadPath = REPORT_DOWNLOAD_PATH;

    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger,
        private readonly fileDownload?: FileDownloadService
    ) {}

    startReportGeneration(profile: DiagnosticsProfile = 'SHORT'): Promise<ApiResponse<DiagnosticsReportStart>> {
        return this.api.post<DiagnosticsReportStart>(REPORT_PATH, { profile }).catch((error) => {
            this.logger.error('Error creating diagnostics report ', error);
            throw error;
        });
    }

    getReportStatus(): Promise<ApiResponse<DiagnosticsReportStatus>> {
        return this.api.get<DiagnosticsReportStatus | string>(REPORT_PATH)
            .then((response) => ({
                ...response,
                data: normalizeReportStatus(response.data)
            }))
            .catch((error) => {
                this.logger.error('Error getting report status', error);
                throw error;
            });
    }

    getPreview(): Promise<ApiResponse<DiagnosticsPreview>> {
        return this.api.get<DiagnosticsPreview>(REPORT_PREVIEW_PATH).catch((error) => {
            this.logger.error('Error getting report preview', error);
            throw error;
        });
    }

    downloadReportUrl(jobId: string): string {
        return REPORT_DOWNLOAD_PATH + '?jobId=' + encodeURIComponent(jobId);
    }

    async downloadReport(jobId: string, filename: string = REPORT_DOWNLOAD_FILENAME): Promise<string> {
        if (!this.fileDownload) {
            this.logger.error('Error downloading diagnostics report: file download service is not configured');
            throw new Error('file-download-unavailable');
        }
        try {
            return await this.fileDownload.download(this.downloadReportUrl(jobId), filename, {
                timeoutMs: REPORT_DOWNLOAD_TIMEOUT
            });
        } catch (error) {
            this.logger.error('Error downloading diagnostics report ', error);
            throw error;
        }
    }

    cancelReport(): Promise<ApiResponse<unknown>> {
        return this.api.delete(REPORT_PATH).catch((error) => {
            this.logger.error('Error cancelling diagnostics report ', error);
            throw error;
        });
    }
}

export interface FactoryResetVerification {
    token: string;
    expiresAt?: number;
}

function factoryResetError(error: unknown, fallback: string): string {
    if (error instanceof ApiError && typeof error.data === 'string' && error.data.trim().length > 0) {
        return error.data.trim().toUpperCase();
    }
    return fallback;
}

export class FactoryResetService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly notifications: NotificationStore,
        private readonly logger: Logger
    ) {}

    verifyBackup(fileReference: string, password: string): Promise<FactoryResetVerification> {
        return this.api.post(FACTORY_RESET_VERIFY_PATH, {
            fileReference,
            password,
            includeKeys: true,
            allowUnsigned: false
        }, { timeoutMs: BACKUP_TIMEOUT }).then((response) => response.data as FactoryResetVerification).catch((error) => {
            this.logger.error('Factory reset backup verification failed');
            throw factoryResetError(error, 'ADMINCONSOLE.FACTORY_RESET.ERROR.VERIFICATION_FAILURE');
        });
    }

    restoreHistory(password: string): Promise<ApiResponse<unknown>> {
        return this.api.post(FACTORY_RESET_PATH + '/history/restore', { password, confirmed: true },
            { timeoutMs: BACKUP_TIMEOUT }).catch((error) => {
            throw factoryResetError(error, 'ADMINCONSOLE.FACTORY_RESET.ERROR.HISTORY_FAILED');
        });
    }

    factoryReset(token: string, password: string): Promise<ApiResponse<unknown>> {
        return this.api.post(FACTORY_RESET_PATH, { token, password, confirmed: true }, { timeoutMs: BACKUP_TIMEOUT }).catch((error) => {
            this.logger.error('Factory reset failed');
            this.notifications.error('ADMINCONSOLE.SERVICE.FACTORY_RESET.ERROR', error);
            throw factoryResetError(error, 'ADMINCONSOLE.FACTORY_RESET.ERROR.RESET_FAILURE');
        });
    }

    async cancelVerification(token: string): Promise<void> {
        try {
            await this.api.post(FACTORY_RESET_PATH + '/cancel', { token });
        } catch (error) {
            this.logger.warn('Factory reset verification cancellation failed', error);
        }
    }
}

function backupHandleError(logger: Logger, msg: string, error: unknown): never {
    logger.error(msg, error);
    if (error instanceof ApiError) {
        if (typeof error.data === 'string' && error.data.length > 0) {
            throw error.data.toUpperCase();
        }
        if (error.statusText === 'timeout' || error.status === 0 && error.statusText === 'timeout') {
            throw 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.TIMEOUT';
        }
    }
    throw msg;
}

export const CONFIG_BACKUP_ERROR_PREFIX = 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.';

export function configBackupErrorKey(error: unknown, fallback: string = CONFIG_BACKUP_ERROR_PREFIX + 'IMPORT_FAILURE'): string {
    if (typeof error === 'string' && error.trim().length > 0) {
        const raw = error.trim();
        if (/^adminconsole\./i.test(raw)) {
            return raw.toUpperCase();
        }
        return CONFIG_BACKUP_ERROR_PREFIX + raw.toUpperCase();
    }
    return fallback;
}

export interface ConfigBackupDownload {
    data: Blob;
    filename?: string;
}

export interface ConfigBackupReference {
    fileReference: string;
    passwordRequired?: boolean;
    signed?: boolean;
    [key: string]: unknown;
}

export interface ConfigBackupExportResult {
    configBackupReference?: ConfigBackupReference;
    warnings?: Array<Record<string, any>>;
    [key: string]: unknown;
}

export interface ConfigBackupImportRequest {
    fileReference: string;
    password?: string;
    includeKeys: boolean;
    allowUnsigned: boolean;
    clientFileName?: string;
}

export interface ConfigBackupVerifyResult {
    warnings?: Array<Record<string, any>>;
    signed?: boolean;
    [key: string]: unknown;
}

export interface RestoreBackupCredentials {
    password?: string;
    includeKeys?: boolean;
    allowUnsigned?: boolean;
}

export interface RestoreBackupStatus {
    backupAvailable?: boolean;
    importCompleted?: boolean;
    warnings?: Array<Record<string, any>>;
    [key: string]: unknown;
}

export class ConfigBackupService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    exportConfig(password: string): Promise<ConfigBackupExportResult> {
        if (!password || password.trim().length === 0) {
            return Promise.reject(CONFIG_BACKUP_ERROR_PREFIX + 'PASSWORD_REQUIRED');
        }
        const data = { passwordRequired: true, password };
        return this.api.post(BACKUP_PATH + 'export', data, { timeoutMs: BACKUP_TIMEOUT })
            .then((response) => response.data as ConfigBackupExportResult)
            .catch((error) => backupHandleError(this.logger, 'Error exporting configuration backup', error));
    }

    downloadConfigUrl(fileReference: string): string {
        return BACKUP_PATH + 'download/' + encodeURIComponent(fileReference);
    }

    extractFilename(contentDisposition: string | null | undefined): string | undefined {
        if (!contentDisposition) {
            return undefined;
        }
        const match = /filename="([^"]*)"/.exec(contentDisposition) ||
            /filename=([^;]+)/.exec(contentDisposition);
        if (match == null) {
            return undefined;
        }
        const filename = match[1].trim();
        return filename.length > 0 ? filename : undefined;
    }

    async downloadConfig(fileReference: string): Promise<ConfigBackupDownload> {
        try {
            const result = await this.api.downloadBlob(this.downloadConfigUrl(fileReference), BACKUP_TIMEOUT);
            const contentType = result.contentType.split(';')[0].trim();
            if (contentType !== 'application/octet-stream') {
                this.logger.error('Error downloading config backup. Expected content-type application/octet-stream, but got ' + result.contentType);
                throw 'bad content-type';
            }
            const contentDisposition = result.response.headers && typeof result.response.headers.get === 'function'
                ? result.response.headers.get('Content-Disposition')
                : null;
            return {
                data: result.blob,
                filename: this.extractFilename(contentDisposition)
            };
        } catch (error) {
            if (error === 'bad content-type') {
                throw error;
            }
            backupHandleError(this.logger, 'Error downloading configuration backup', error);
        }
    }

    async uploadConfig(file: Blob | ArrayBuffer | Uint8Array | string): Promise<ConfigBackupReference> {
        try {
            const response = await this.api.putBinary(BACKUP_PATH + 'upload', file, 'application/octet-stream', BACKUP_TIMEOUT);
            return response.data as ConfigBackupReference;
        } catch (error) {
            if (error instanceof ApiError && error.status === 413) {
                backupHandleError(this.logger, 'Error uploading configuration backup',
                    new ApiError(413, error.statusText, 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.UPLOAD_TOO_LARGE'));
            }
            backupHandleError(this.logger, 'Error uploading configuration backup', error);
        }
    }

    verifyConfig(request: ConfigBackupImportRequest): Promise<ConfigBackupVerifyResult> {
        const data = {
            fileReference: request.fileReference,
            password: request.password,
            includeKeys: request.includeKeys !== false,
            allowUnsigned: request.allowUnsigned === true,
            clientFileName: request.clientFileName
        };
        return this.api.post(BACKUP_PATH + 'verify', data, { timeoutMs: BACKUP_TIMEOUT })
            .then((response) => response.data as ConfigBackupVerifyResult)
            .catch((error) => backupHandleError(this.logger, 'Error verifying configuration backup', error));
    }

    importConfig(request: ConfigBackupImportRequest): Promise<Record<string, any>> {
        const data = {
            fileReference: request.fileReference,
            password: request.password,
            includeKeys: request.includeKeys !== false,
            allowUnsigned: request.allowUnsigned === true,
            clientFileName: request.clientFileName
        };
        return this.api.post(BACKUP_PATH + 'import', data, { timeoutMs: BACKUP_TIMEOUT })
            .then((response) => response.data as Record<string, any>)
            .catch((error) => backupHandleError(this.logger, 'Error importing configuration backup', error));
    }

    mountedPartition(): Promise<Record<string, any> | null> {
        return this.api.get(BACKUP_PATH + 'mountedPartition').then((response) => {
            return response.data && typeof response.data === 'object' ? response.data as Record<string, any> : null;
        }).catch((error) => backupHandleError(this.logger, 'Error getting mounted partition name', error));
    }

    partitionStatus(partition: unknown): Promise<Record<string, any>> {
        return this.api.post(BACKUP_PATH + 'partitionStatus', partition)
            .then((response) => response.data as Record<string, any>)
            .catch((error) => backupHandleError(this.logger, 'Error getting partition status', error));
    }

    writeConfigToDisk(fileReference: string): Promise<Record<string, any>> {
        return this.api.post(BACKUP_PATH + 'writeToDisk', { fileReference }, { timeoutMs: BACKUP_TIMEOUT })
            .then((response) => response.data as Record<string, any>)
            .catch((error) => backupHandleError(this.logger, 'Error writing configuration backup to disk', error));
    }
}

export class RestoreFromBackupService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    backupAvailable(): Promise<ApiResponse<boolean>> {
        return this.api.get<boolean>(RESTORE_PATH + 'isBackupAvailable').catch((error) => {
            this.logger.error('Could not find out whether backup is available', error);
            throw error;
        });
    }

    status(): Promise<RestoreBackupStatus> {
        return this.api.get<RestoreBackupStatus>(RESTORE_PATH + 'status')
            .then((response) => (response.data && typeof response.data === 'object' ? response.data : {}))
            .catch((error) => {
                this.logger.error('Could not load restore status', error);
                throw error;
            });
    }

    cancelImport(): Promise<ApiResponse<unknown>> {
        return this.api.post(RESTORE_PATH + 'cancel', {}).catch((error) => {
            this.logger.error('Could not cancel import', error);
            throw error;
        });
    }

    verifyConfig(credentials: RestoreBackupCredentials = {}): Promise<ConfigBackupVerifyResult> {
        const data = {
            password: credentials.password,
            includeKeys: credentials.includeKeys !== false,
            allowUnsigned: credentials.allowUnsigned === true
        };
        return this.api.post(RESTORE_PATH + 'verify', data, { timeoutMs: BACKUP_TIMEOUT })
            .then((response) => response.data as ConfigBackupVerifyResult)
            .catch((error) => backupHandleError(this.logger, 'Error verifying configuration backup', error));
    }

    importConfig(credentials: RestoreBackupCredentials = {}): Promise<Record<string, any>> {
        const data = {
            password: credentials.password,
            includeKeys: credentials.includeKeys !== false,
            allowUnsigned: credentials.allowUnsigned === true
        };
        return this.api.post(RESTORE_PATH + 'import', data, { timeoutMs: BACKUP_TIMEOUT })
            .then((response) => response.data as Record<string, any>)
            .catch((error) => backupHandleError(this.logger, 'Error importing configuration backup', error));
    }
}

export class FeatureToggleService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    isFeatureEnabled(feature: string): Promise<ApiResponse<boolean>> {
        return this.api.get<boolean>('/api/featuretoggle/' + encodeURIComponent(feature)).catch((error) => {
            this.logger.error('Error getting feature ' + feature, error);
            throw error;
        });
    }
}

export class TimezoneService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    getRegions(): Promise<ApiResponse<string[]>> {
        return this.api.get<string[]>(TIMEZONE_PATH + 'continents').catch((error) => {
            this.logger.error('Error getting regions ', error);
            throw error;
        });
    }

    setRegionAndGetCities(region: string): Promise<ApiResponse<string[]>> {
        return this.api.put<string[]>(TIMEZONE_PATH + 'continent/countries', { timezoneContinent: region }).catch((error) => {
            this.logger.error('Error setting regions ', error);
            throw error;
        });
    }

    splitTimezone(timezoneStr: string): string[] {
        const parts = timezoneStr.split('/');
        if (parts.length === 1) {
            return [parts[0]];
        }
        const region = parts.shift() as string;
        return [region, parts.join('/')];
    }
}
