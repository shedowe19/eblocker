import { reactive } from 'vue';
import { ApiError, type ApiResponse } from '../../shared/api/http';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';

export const DEVELOPER_STATUS_PATH = '/api/adminconsole/developer/status';
export const DEVELOPER_ACTIVATE_PATH = '/api/adminconsole/developer/activate';
export const DEVELOPER_DEACTIVATE_PATH = '/api/adminconsole/developer/deactivate';

export const DEVELOPER_ERROR_PREFIX = 'ADMINCONSOLE.DEVELOPER.ERROR.';

export interface DeveloperStatus {
    active: boolean;
    activatedAt?: number | null;
    deviceId?: string;
    serverUrl?: string;
    sshEnabled?: boolean;
    sshRunning?: boolean;
    rootPasswordSet?: boolean;
    sshKeyCount?: number;
}

export interface DeveloperState {
    active: boolean;
    activatedAt: number | null;
    statusLoaded: boolean;
    error: string | undefined;
    readonly developerModeActive: boolean;
    readonly statusError: string | undefined;
    deviceId: string | null;
    serverUrl: string | null;
    sshEnabled: boolean;
    sshRunning: boolean;
    rootPasswordSet: boolean;
    sshKeyCount: number;
}

const ERROR_SUFFIX_BY_CODE: Record<string, string> = {
    invalidkey: 'INVALID_KEY',
    ratelimited: 'RATE_LIMITED',
    serverunreachable: 'SERVER_UNREACHABLE',
    servererror: 'SERVER_ERROR',
    invalidresponse: 'INVALID_RESPONSE',
    invalidtoken: 'INVALID_TOKEN',
    inactive: 'INACTIVE',
    invalidrequest: 'INVALID_REQUEST',
    invalidpassword: 'INVALID_PASSWORD',
    invalidsshkey: 'INVALID_SSH_KEY',
    passwordtooshort: 'PASSWORD_TOO_SHORT',
    credentialsrequired: 'CREDENTIALS_REQUIRED',
    cagenerationfailed: 'CA_GENERATION_FAILED',
    cacheclearfailed: 'CACHE_CLEAR_FAILED'
};

function normalizeErrorCode(value: string): string {
    let code = value.trim();
    const errorSegment = code.lastIndexOf('.error.');
    if (errorSegment !== -1) {
        code = code.slice(errorSegment + '.error.'.length);
    } else if (code.indexOf('.') !== -1) {
        code = code.slice(code.lastIndexOf('.') + 1);
    }
    return code.replace(/[_\-\s]/g, '').toLowerCase();
}

function errorKeyForCode(value: string): string | undefined {
    const suffix = ERROR_SUFFIX_BY_CODE[normalizeErrorCode(value)];
    return suffix ? DEVELOPER_ERROR_PREFIX + suffix : undefined;
}

/*
 * Maps backend error message keys (for example
 * 'adminconsole.developer.error.invalidKey') and license-server error codes to
 * the translated ADMINCONSOLE.DEVELOPER.ERROR.* keys used by the UI.
 */
export function developerErrorKey(error: unknown): string {
    let raw: unknown = error;
    if (error instanceof ApiError) {
        raw = error.data;
    } else if (error && typeof error === 'object' && 'data' in error) {
        const data = (error as { data?: unknown }).data;
        if (data !== undefined) {
            raw = data;
        }
    }
    if (raw && typeof raw === 'object') {
        const record = raw as Record<string, unknown>;
        raw = record.error !== undefined
            ? record.error
            : record.message !== undefined
                ? record.message
                : record.code;
    }
    if (typeof raw === 'string') {
        const trimmed = raw.trim();
        if (trimmed.indexOf(DEVELOPER_ERROR_PREFIX) === 0) {
            const known = errorKeyForCode(trimmed);
            return known || trimmed;
        }
        const mapped = errorKeyForCode(trimmed);
        if (mapped) {
            return mapped;
        }
    }
    return DEVELOPER_ERROR_PREFIX + 'UNKNOWN';
}

const STATUS_TIMEOUT_MS = 5000;
const ACTIVATE_TIMEOUT_MS = 20000;
const DEACTIVATE_TIMEOUT_MS = 15000;

function createInitialState(): DeveloperState {
    return {
        active: false,
        activatedAt: null,
        statusLoaded: false,
        error: undefined,
        get developerModeActive(): boolean {
            return this.active === true;
        },
        get statusError(): string | undefined {
            return this.error;
        },
        deviceId: null,
        serverUrl: null,
        sshEnabled: false,
        sshRunning: false,
        rootPasswordSet: false,
        sshKeyCount: 0
    };
}

export class DeveloperService {
    readonly state = reactive<DeveloperState>(createInitialState());

    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    get developerModeActive(): boolean {
        return this.state.active === true;
    }

    get statusError(): string | undefined {
        return this.state.error;
    }

    isActive(): boolean {
        return this.state.active === true;
    }

    clearError(): void {
        this.state.error = undefined;
    }

    getStatus(): Promise<ApiResponse<DeveloperStatus>> {
        return this.api.get<DeveloperStatus>(DEVELOPER_STATUS_PATH, { timeoutMs: STATUS_TIMEOUT_MS })
            .then((response) => {
                this.applyStatus(response.data);
                this.state.statusLoaded = true;
                this.state.error = undefined;
                return response;
            })
            .catch((error) => {
                const errorKey = developerErrorKey(error);
                this.state.statusLoaded = true;
                this.state.error = errorKey;
                this.logger.warn('Unable to load Developer Mode status', errorKey);
                throw errorKey;
            });
    }

    status(): Promise<ApiResponse<DeveloperStatus>> {
        return this.getStatus();
    }

    activate(key: string): Promise<ApiResponse<DeveloperStatus>> {
        const normalizedKey = (key || '').trim().toUpperCase();
        if (normalizedKey.length === 0) {
            this.state.error = developerErrorKey('adminconsole.developer.error.invalidKey');
            return Promise.reject(this.state.error);
        }
        return this.api.post<DeveloperStatus>(
            DEVELOPER_ACTIVATE_PATH,
            { key: normalizedKey },
            { timeoutMs: ACTIVATE_TIMEOUT_MS }
        ).then((response) => {
            this.applyStatus(response.data);
            this.state.statusLoaded = true;
            this.state.error = undefined;
            return response;
        }).catch((error) => {
            const errorKey = developerErrorKey(error);
            this.state.error = errorKey;
            throw errorKey;
        });
    }

    deactivate(): Promise<ApiResponse<DeveloperStatus>> {
        return this.api.post<DeveloperStatus>(
            DEVELOPER_DEACTIVATE_PATH,
            {},
            { timeoutMs: DEACTIVATE_TIMEOUT_MS }
        ).then((response) => {
            this.applyStatus(response.data);
            this.state.statusLoaded = true;
            this.state.error = undefined;
            return response;
        }).catch((error) => {
            const errorKey = developerErrorKey(error);
            this.state.error = errorKey;
            throw errorKey;
        });
    }

    private applyStatus(status: DeveloperStatus | null | undefined): void {
        const next = status && typeof status === 'object' ? status : {} as DeveloperStatus;
        this.state.active = next.active === true;
        this.state.activatedAt = typeof next.activatedAt === 'number' && Number.isFinite(next.activatedAt)
            ? next.activatedAt
            : null;
        this.state.deviceId = typeof next.deviceId === 'string' ? next.deviceId : null;
        this.state.serverUrl = typeof next.serverUrl === 'string' ? next.serverUrl : null;
        this.state.sshEnabled = next.sshEnabled === true;
        this.state.sshRunning = next.sshRunning === true;
        this.state.rootPasswordSet = next.rootPasswordSet === true;
        this.state.sshKeyCount = typeof next.sshKeyCount === 'number' && Number.isFinite(next.sshKeyCount)
            ? next.sshKeyCount
            : 0;
    }
}
