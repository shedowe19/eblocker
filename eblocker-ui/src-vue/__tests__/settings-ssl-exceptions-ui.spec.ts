import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import {
    createMockFetch,
    setLocation,
    setWindowWidth,
    settle,
    type MockFetch,
    type MockHandler,
    type MockRequest,
    type MockResponseSpec
} from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings } from './settings-helpers';

const NOW = Date.UTC(2026, 11, 31, 12, 0, 0);
const NOW_S = NOW / 1000;

const DEVICES = [
    {
        id: 'device:1', name: 'Laptop', vendor: 'Acme', hardwareAddress: 'aa:bb:cc:dd:ee:01',
        ipAddresses: ['192.168.3.50'], isOnline: true, enabled: true, paused: false,
        assignedUser: 1, operatingUser: 1, defaultSystemUser: 2,
        sslEnabled: true, sslRecordErrorsEnabled: true, filterMode: 'AUTOMATIC',
        filterAdsEnabled: true, filterTrackersEnabled: true, malwareFilterEnabled: true,
        controlBarAutoMode: false, iconMode: 'ON', messageShowInfo: true, messageShowAlert: false,
        useAnonymizationService: false, routeThroughTor: false, mobileState: true,
        mobilePrivateNetworkAccess: false, isEblocker: false, isGateway: false
    },
    {
        id: 'device:2', name: 'Phone', vendor: 'PhoneCo', hardwareAddress: 'aa:bb:cc:dd:ee:02',
        ipAddresses: ['192.168.3.51'], isOnline: false, enabled: true, paused: false,
        assignedUser: 1, operatingUser: 1, defaultSystemUser: 2,
        sslEnabled: false, sslRecordErrorsEnabled: true, filterMode: 'AUTOMATIC',
        filterAdsEnabled: true, filterTrackersEnabled: true, malwareFilterEnabled: true,
        controlBarAutoMode: false, iconMode: 'OFF', messageShowInfo: true, messageShowAlert: false,
        useAnonymizationService: false, routeThroughTor: false, mobileState: false,
        mobilePrivateNetworkAccess: false, isEblocker: false, isGateway: false
    }
];

const USERS = [
    { id: 1, name: 'Alice', userRole: 'PARENT', associatedProfileId: 1, system: false },
    { id: 2, name: 'Standard', userRole: 'OTHER', associatedProfileId: 1, system: true, nameKey: 'SHARED.USER.NAME.STANDARD_USER' }
];

function clone<T>(value: T): T {
    return JSON.parse(JSON.stringify(value));
}

function defaultDomainEntry(): Record<string, any> {
    return {
        domain: 'api.example-app.com',
        kind: 'HOST',
        deviceIds: ['device:1', 'device:2'],
        devices: [
            { id: 'device:1', name: 'Laptop', sslEnabled: true, sslRecordErrorsEnabled: true },
            { id: 'device:2', name: 'Phone', sslEnabled: false, sslRecordErrorsEnabled: true }
        ],
        errors: ['TLS_RESET'],
        rawErrors: ['SQUID_TLS_ERR_ACCEPT+TLS_IO_ERR=5+errno=104:system call failure'],
        occurrences: [NOW_S - 600, NOW_S - 60],
        occurrenceCount: 12,
        firstOccurrence: NOW_S - 86400 * 3,
        lastOccurrence: NOW_S - 60,
        windowDays: 7,
        existingRules: [],
        activeTest: null,
        dismissed: false
    };
}

function defaultModuleEntry(): Record<string, any> {
    return {
        id: 12,
        name: 'Example App',
        enabled: false,
        deviceIds: ['device:1'],
        devices: [{ id: 'device:1', name: 'Laptop', sslEnabled: true, sslRecordErrorsEnabled: true }],
        domains: ['api.example-app.com'],
        errors: ['CERT_ERROR'],
        rawErrors: ['crtvd:27:X509_V_ERR_CERT_UNTRUSTED'],
        occurrences: [NOW_S - 600],
        occurrenceCount: 3,
        firstOccurrence: NOW_S - 86400,
        lastOccurrence: NOW_S - 120,
        windowDays: 7,
        existingRules: [],
        dismissed: false
    };
}

function defaultApp(): Record<string, any> {
    return {
        id: 12, name: 'Example App', description: { en: 'Example' }, builtin: false,
        enabled: false, hidden: false, whitelistedDomainsIps: [], source: 'CUSTOM', modified: true
    };
}

interface SslBackendOptions {
    domains?: any[];
    modules?: any[];
    apps?: any[];
    temp?: any[];
    exact?: any[];
    audit?: any[];
    dismissals?: any[];
    recordingEnabled?: boolean;
    httpsDisabled?: boolean;
    exactWarnings?: string[];
    tempPreviewWarnings?: (body: Record<string, any>) => string[];
    previewHandler?: (body: Record<string, any>) => any;
    devices?: any[];
}

function makeSslBackend(options: SslBackendOptions = {}) {
    const devices = options.devices || DEVICES;
    const state = {
        domains: clone(options.domains !== undefined ? options.domains : [defaultDomainEntry()]) as any[],
        modules: clone(options.modules !== undefined ? options.modules : [defaultModuleEntry()]) as any[],
        apps: clone(options.apps !== undefined ? options.apps : [defaultApp()]) as any[],
        temp: clone(options.temp || []) as any[],
        exact: clone(options.exact || []) as any[],
        audit: clone(options.audit || []) as any[],
        dismissals: clone(options.dismissals || []) as any[],
        recordingEnabled: options.recordingEnabled !== false,
        httpsDisabled: options.httpsDisabled === true,
        exactWarnings: options.exactWarnings || [],
        tempPreviewWarnings: options.tempPreviewWarnings,
        previewHandler: options.previewHandler,
        devices,
        nextAuditSeq: 1,
        nextTempSeq: 1,
        nextExactSeq: 1,
        undoConflictIds: new Set<string>(),
        deletedExact: {} as Record<string, any>,
        dismissalBackup: {} as Record<string, any>,
        deletedDismissal: {} as Record<string, any>,
        failOnce: {} as Record<string, { status: number; body: unknown }>,
        settingsFallback
    };

    function nowSeconds(): number {
        return Math.floor(Date.now() / 1000);
    }

    function nextAuditId(): string {
        let id = 'audit-' + state.nextAuditSeq++;
        while (state.audit.some((entry) => entry.id === id)) {
            id = 'audit-' + state.nextAuditSeq++;
        }
        return id;
    }

    function addAudit(action: string, targetId: string, host: string | null, deviceIds: string[] = [], before: Record<string, any> | null = null): string {
        const id = nextAuditId();
        state.audit.unshift({
            id,
            action,
            targetId,
            host,
            deviceIds: deviceIds.slice(),
            createdAt: nowSeconds(),
            actorRef: 'adminconsole',
            before,
            undone: false,
            undoneAt: null,
            expiresAt: nowSeconds() + 86400
        });
        return id;
    }

    function deviceInfo(id: string) {
        const device = state.devices.find((entry) => String(entry.id) === String(id));
        return {
            id: String(id),
            name: device ? device.name : String(id),
            sslEnabled: device ? device.sslEnabled === true : false,
            sslRecordErrorsEnabled: device ? device.sslRecordErrorsEnabled === true : false
        };
    }

    function activeTestFor(host: string) {
        const active = state.temp.find((entry) => entry.host === host && entry.state === 'ACTIVE' && (!entry.expiresAt || entry.expiresAt > nowSeconds()));
        if (!active) {
            return null;
        }
        return { id: active.id, expiresAt: active.expiresAt, scope: active.scope, deviceIds: active.deviceIds || [] };
    }

    function isDismissed(key: string, lastOccurrence?: number): boolean {
        const dismissal = state.dismissals.find((entry) => entry.key === key);
        if (!dismissal) {
            return false;
        }
        return lastOccurrence === undefined || !(dismissal.dismissedAt < lastOccurrence);
    }

    function rulesForDomain(entry: Record<string, any>): any[] {
        const rules: any[] = Array.isArray(entry.existingRules) ? clone(entry.existingRules) : [];
        state.exact.forEach((exact) => {
            if (exact.enabled !== false && exact.host === entry.domain && !rules.some((rule) => rule.type === 'HTTPS_EXACT' && String(rule.id) === String(exact.id))) {
                rules.push({
                    type: 'HTTPS_EXACT',
                    id: exact.id,
                    name: exact.label || exact.host,
                    enabled: true,
                    includesSubdomains: false,
                    hidden: false,
                    openTarget: { state: 'sslexceptions', id: exact.id, host: exact.host }
                });
            }
        });
        return rules;
    }

    function errorsPayload() {
        const domains: Record<string, any> = {};
        state.domains.forEach((entry) => {
            domains[entry.domain] = {
                ...clone(entry),
                deviceIds: (entry.deviceIds || []).map(String),
                existingRules: rulesForDomain(entry),
                activeTest: activeTestFor(entry.domain),
                dismissed: isDismissed(entry.domain, entry.lastOccurrence)
            };
        });
        const modules: Record<string, any> = {};
        state.modules.forEach((entry) => {
            const app = state.apps.find((candidate) => String(candidate.id) === String(entry.id));
            modules[String(entry.id)] = {
                ...clone(entry),
                deviceIds: (entry.deviceIds || []).map(String),
                name: entry.name || (app ? app.name : String(entry.id)),
                enabled: app ? app.enabled === true : entry.enabled === true,
                existingRules: Array.isArray(entry.existingRules) ? clone(entry.existingRules) : [],
                dismissed: isDismissed('module:' + entry.id, entry.lastOccurrence)
            };
        });
        return { domains, modules };
    }

    function overviewPayload() {
        const now = nowSeconds();
        return {
            tempExceptions: state.temp.filter((entry) => entry.state === 'ACTIVE' && (!entry.expiresAt || entry.expiresAt > now)).map(clone),
            exactExceptions: state.exact.filter((entry) => entry.enabled !== false).map(clone),
            audit: state.audit.slice(0, 50).map(clone),
            dismissals: state.dismissals.map(clone)
        };
    }

    function makePreview(body: Record<string, any>) {
        if (state.previewHandler) {
            return state.previewHandler(body);
        }
        if (body.action === 'EXACT') {
            const warnings = state.exactWarnings.slice();
            if (state.httpsDisabled && warnings.indexOf('HTTPS_INSPECTION_DISABLED') === -1) {
                warnings.push('HTTPS_INSPECTION_DISABLED');
            }
            const conflict = state.exact.find((entry) => entry.enabled !== false && entry.host === body.host);
            return {
                effect: 'TLS inspection disabled permanently for exact host ' + body.host,
                affectedDevices: state.devices.map((device) => deviceInfo(device.id)),
                warnings,
                conflicts: conflict ? [{ type: 'EXISTING_EXACT', id: conflict.id }] : [],
                blocked: false,
                requiresConfirmation: false
            };
        }
        if (body.action === 'DNS_ALLOW') {
            return {
                effect: 'DNS allow rule for ' + body.host,
                affectedDevices: [],
                warnings: ['HTTPS_TLS_INSPECTION_UNCHANGED'],
                conflicts: [],
                blocked: false,
                requiresConfirmation: false
            };
        }
        const deviceIds: string[] = Array.isArray(body.deviceIds) ? body.deviceIds.map(String) : state.devices.map((device) => String(device.id));
        const warnings: string[] = state.tempPreviewWarnings ? state.tempPreviewWarnings(body) : [];
        if (state.httpsDisabled && warnings.indexOf('HTTPS_INSPECTION_DISABLED') === -1) {
            warnings.push('HTTPS_INSPECTION_DISABLED');
        }
        const conflicts = state.temp.some((entry) => entry.host === body.host && entry.state === 'ACTIVE' && entry.expiresAt > nowSeconds())
            ? [{ type: 'EXISTING_TEMP', id: state.temp.find((entry) => entry.host === body.host && entry.state === 'ACTIVE')!.id }]
            : [];
        return {
            effect: 'TLS inspection disabled for exact host ' + body.host,
            affectedDevices: deviceIds.map((id) => deviceInfo(id)),
            warnings,
            conflicts,
            blocked: false,
            requiresConfirmation: false
        };
    }

    function findAudit(auditId: string) {
        return state.audit.find((entry) => entry.id === auditId);
    }

    function handlePreview(body: Record<string, any>) {
        if (state.failOnce['preview']) {
            const fail = state.failOnce['preview'];
            delete state.failOnce['preview'];
            return { status: fail.status, body: fail.body };
        }
        return { body: makePreview(body) };
    }

    function handleCreateTemp(body: Record<string, any>) {
        const fail = state.failOnce['temporary'];
        if (fail) {
            delete state.failOnce['temporary'];
            return { status: fail.status, body: fail.body };
        }
        const deviceIds = Array.isArray(body.deviceIds) ? body.deviceIds.map(String) : [];
        const scope = Array.isArray(body.deviceIds) ? 'DEVICES' : 'ALL_DEVICES';
        const minutes = typeof body.durationMinutes === 'number' ? body.durationMinutes : 10;
        const activeDuplicate = state.temp.find((entry) => entry.host === body.host && entry.scope === scope
            && JSON.stringify(entry.deviceIds || []) === JSON.stringify(deviceIds)
            && entry.state === 'ACTIVE' && entry.expiresAt > nowSeconds());
        if (activeDuplicate) {
            return { body: { exception: clone(activeDuplicate), auditId: activeDuplicate.auditId, effect: 'existing' } };
        }
        const id = 'tmp-' + state.nextTempSeq++;
        const exception: any = {
            id,
            host: body.host,
            scope,
            deviceIds,
            createdAt: nowSeconds(),
            expiresAt: nowSeconds() + minutes * 60,
            state: 'ACTIVE',
            source: body.source || 'ADMINCONSOLE',
            createdBy: 'adminconsole',
            revokedAt: null,
            auditId: null
        };
        const auditId = addAudit('TEMP_CREATE', id, body.host, deviceIds);
        exception.auditId = auditId;
        state.temp.push(exception);
        return { body: { exception: clone(exception), auditId, effect: 'TLS inspection disabled' } };
    }

    function handleCreateExact(body: Record<string, any>) {
        const fail = state.failOnce['exact'];
        if (fail) {
            delete state.failOnce['exact'];
            return { status: fail.status, body: fail.body };
        }
        const existing = state.exact.find((entry) => entry.enabled !== false && entry.host === body.host);
        if (existing) {
            return { body: { exception: clone(existing), auditId: existing.auditId } };
        }
        const id = 'exact-' + state.nextExactSeq++;
        const exception: any = {
            id,
            host: body.host,
            label: typeof body.label === 'string' && body.label.length > 0 ? body.label : null,
            createdBy: 'adminconsole',
            createdAt: nowSeconds(),
            enabled: true,
            auditId: null
        };
        const auditId = addAudit('EXACT_CREATE', id, body.host);
        exception.auditId = auditId;
        state.exact.push(exception);
        return { body: { exception: clone(exception), auditId } };
    }

    function handleDynamic(request: MockRequest): MockResponseSpec | undefined {
        const method = request.method;
        const url = request.url;
        if (method === 'DELETE' && url.startsWith('/api/adminconsole/ssl/exceptions/temporary/')) {
            const id = decodeURIComponent(url.substring('/api/adminconsole/ssl/exceptions/temporary/'.length));
            const temp = state.temp.find((entry) => entry.id === id);
            if (!temp) {
                return { status: 404, body: { message: 'TEMP_EXCEPTION_NOT_FOUND' } };
            }
            if (temp.state === 'ACTIVE' && temp.expiresAt <= nowSeconds()) {
                temp.state = 'EXPIRED';
                return { status: 410, body: { message: 'TEMP_EXCEPTION_EXPIRED' } };
            }
            if (temp.state !== 'REVOKED') {
                temp.state = 'REVOKED';
                temp.revokedAt = nowSeconds();
                addAudit('TEMP_REVOKE', id, temp.host, temp.deviceIds || [], clone(temp));
            }
            return { body: clone(temp) };
        }
        if (method === 'DELETE' && url.startsWith('/api/adminconsole/ssl/exceptions/exact/')) {
            const id = decodeURIComponent(url.substring('/api/adminconsole/ssl/exceptions/exact/'.length));
            const index = state.exact.findIndex((entry) => entry.id === id);
            if (index === -1) {
                return { status: 404, body: { message: 'EXACT_EXCEPTION_NOT_FOUND' } };
            }
            const [removed] = state.exact.splice(index, 1);
            state.deletedExact[id] = clone(removed);
            addAudit('EXACT_DELETE', id, removed.host, [], clone(removed));
            return { body: clone(removed) };
        }
        if (method === 'POST' && url.startsWith('/api/adminconsole/ssl/exceptions/undo/')) {
            const auditId = decodeURIComponent(url.substring('/api/adminconsole/ssl/exceptions/undo/'.length));
            const entry = findAudit(auditId);
            if (!entry) {
                return { status: 404, body: { message: 'AUDIT_NOT_FOUND' } };
            }
            if (state.undoConflictIds.has(auditId) || entry.undone || entry.action === 'RECORDING_DISABLED'
                || (entry.expiresAt !== null && entry.expiresAt !== undefined && entry.expiresAt <= nowSeconds())) {
                return { status: 409, body: { message: 'UNDO_CONFLICT' } };
            }
            if (entry.action === 'TEMP_CREATE') {
                const temp = state.temp.find((candidate) => candidate.id === entry.targetId);
                if (!temp || temp.state !== 'ACTIVE' || temp.expiresAt <= nowSeconds()) {
                    return { status: 409, body: { message: 'UNDO_CONFLICT' } };
                }
                temp.state = 'REVOKED';
                temp.revokedAt = nowSeconds();
            } else if (entry.action === 'TEMP_REVOKE') {
                const temp = state.temp.find((candidate) => candidate.id === entry.targetId);
                if (!temp || temp.state !== 'REVOKED' || temp.expiresAt <= nowSeconds()) {
                    return { status: 409, body: { message: 'UNDO_CONFLICT' } };
                }
                temp.state = 'ACTIVE';
                temp.revokedAt = null;
            } else if (entry.action === 'EXACT_CREATE') {
                const index = state.exact.findIndex((candidate) => candidate.id === entry.targetId);
                if (index === -1) {
                    return { status: 409, body: { message: 'UNDO_CONFLICT' } };
                }
                state.exact.splice(index, 1);
            } else if (entry.action === 'EXACT_DELETE') {
                const backup = state.deletedExact[entry.targetId];
                if (!backup || state.exact.some((candidate) => candidate.id === entry.targetId)) {
                    return { status: 409, body: { message: 'UNDO_CONFLICT' } };
                }
                state.exact.push(clone(backup));
                delete state.deletedExact[entry.targetId];
            } else if (entry.action === 'DISMISS') {
                const index = state.dismissals.findIndex((candidate) => candidate.key === entry.targetId);
                if (index === -1) {
                    return { status: 409, body: { message: 'UNDO_CONFLICT' } };
                }
                state.dismissals.splice(index, 1);
            } else if (entry.action === 'UNDISMISS') {
                const backup = state.deletedDismissal[entry.targetId] || { key: entry.targetId, dismissedAt: nowSeconds() };
                if (state.dismissals.some((candidate) => candidate.key === entry.targetId)) {
                    return { status: 409, body: { message: 'UNDO_CONFLICT' } };
                }
                state.dismissals.push(clone(backup));
            }
            entry.undone = true;
            entry.undoneAt = nowSeconds();
            return { body: { auditId, action: entry.action, targetId: entry.targetId, undone: true } };
        }
        if (method === 'DELETE' && url.startsWith('/api/adminconsole/ssl/suggestions/dismiss')) {
            const queryIndex = url.indexOf('?');
            const query = queryIndex === -1 ? '' : url.substring(queryIndex + 1);
            const keyParam = query.split('&').find((part) => part.startsWith('key='));
            if (!keyParam) {
                return { status: 400, body: { message: 'KEY_REQUIRED' } };
            }
            const key = decodeURIComponent(keyParam.substring(4));
            const index = state.dismissals.findIndex((entry) => entry.key === key);
            if (index !== -1) {
                const [removed] = state.dismissals.splice(index, 1);
                state.deletedDismissal[key] = clone(removed);
                addAudit('UNDISMISS', key, key.startsWith('module:') ? null : key, [], clone(removed));
            }
            return { status: 204, body: undefined };
        }
        if (method === 'POST' && url === '/api/adminconsole/centraldomainrules/preview') {
            const body = request.body as Record<string, any>;
            return {
                body: {
                    domain: body.domain,
                    action: body.action,
                    includeSubdomains: body.includeSubdomains,
                    scope: body.scope,
                    deviceId: body.deviceId,
                    affectedDevices: [{ id: body.deviceId, name: 'Laptop', matchedBy: ['DEVICE'], enabled: true, paused: false, sslEnabled: true }],
                    conflicts: [],
                    protectionRequirements: [{ code: 'CENTRAL_OVERRIDES_LOCAL' }, { code: 'MALWARE_PARENTAL_UNCHANGED' }],
                    requiresConfirmation: false,
                    blocked: false
                }
            };
        }
        if (method === 'POST' && url === '/api/adminconsole/centraldomainrules') {
            const body = request.body as Record<string, any>;
            const rule = {
                rule: {
                    id: 5,
                    domain: body.domain,
                    action: body.action,
                    includeSubdomains: body.includeSubdomains === true,
                    scope: body.scope,
                    deviceId: body.deviceId,
                    createdAt: '2026-12-31T12:00:00Z',
                    replacedRules: []
                },
                affectedDevices: [{ id: body.deviceId, name: 'Laptop', matchedBy: ['DEVICE'] }],
                conflicts: [],
                canUndo: false
            };
            return { body: rule };
        }
        return undefined;
    }

    function fallback(request: MockRequest): MockResponseSpec | undefined {
        const dynamic = handleDynamic(request);
        if (dynamic !== undefined) {
            return dynamic;
        }
        const path = request.url.split('?')[0];
        if (path === '/api/adminconsole/ssl/errors' && request.method === 'GET') {
            const fail = state.failOnce['errors'];
            if (fail) {
                delete state.failOnce['errors'];
                return { status: fail.status, body: fail.body };
            }
            return { body: errorsPayload() };
        }
        if (path === '/api/adminconsole/ssl/errors' && request.method === 'DELETE') {
            state.domains = [];
            state.modules = [];
            return { body: {} };
        }
        if (path === '/api/adminconsole/ssl/errors/recording' && request.method === 'GET') {
            return { body: { enabled: state.recordingEnabled } };
        }
        if (path === '/api/adminconsole/ssl/errors/recording' && request.method === 'PUT') {
            const body = request.body as Record<string, any>;
            state.recordingEnabled = body.enabled === true;
            if (!state.recordingEnabled) {
                state.temp.forEach((temp) => {
                    if (temp.state === 'ACTIVE') {
                        temp.state = 'REVOKED';
                        temp.revokedAt = nowSeconds();
                        addAudit('RECORDING_DISABLED', temp.id, temp.host, temp.deviceIds || [], clone(temp));
                    }
                });
            }
            return { body: { enabled: state.recordingEnabled } };
        }
        if (path === '/api/adminconsole/ssl/exceptions' && request.method === 'GET') {
            const fail = state.failOnce['overview'];
            if (fail) {
                delete state.failOnce['overview'];
                return { status: fail.status, body: fail.body };
            }
            return { body: overviewPayload() };
        }
        if (path === '/api/adminconsole/ssl/exceptions/preview' && request.method === 'POST') {
            return handlePreview(request.body as Record<string, any>);
        }
        if (path === '/api/adminconsole/ssl/exceptions/temporary' && request.method === 'POST') {
            return handleCreateTemp(request.body as Record<string, any>);
        }
        if (path === '/api/adminconsole/ssl/exceptions/exact' && request.method === 'POST') {
            return handleCreateExact(request.body as Record<string, any>);
        }
        if (path === '/api/adminconsole/ssl/suggestions/dismiss' && request.method === 'POST') {
            const key = String((request.body as Record<string, any>).key || '');
            const existing = state.dismissals.find((entry) => entry.key === key);
            const before = existing ? clone(existing) : null;
            if (existing) {
                existing.dismissedAt = nowSeconds();
            } else {
                state.dismissals.push({ key, dismissedAt: nowSeconds() });
            }
            addAudit('DISMISS', key, key.startsWith('module:') ? null : key, [], before);
            return { status: 204, body: undefined };
        }
        if (path === '/api/adminconsole/trustedapps/all' && request.method === 'GET') {
            return { body: clone(state.apps) };
        }
        if (path === '/api/adminconsole/trustedapps/enable' && request.method === 'PUT') {
            const body = request.body as Record<string, any>;
            const app = state.apps.find((entry) => String(entry.id) === String(body.id));
            if (app) {
                app.enabled = body.setEnabled === 'true' || body.setEnabled === true;
            }
            const module = state.modules.find((entry) => String(entry.id) === String(body.id));
            if (module) {
                module.enabled = app ? app.enabled : body.setEnabled === 'true';
            }
            return { body: {} };
        }
        if (path.startsWith('/api/adminconsole/trustedapps/id/') && request.method === 'GET') {
            const id = path.substring('/api/adminconsole/trustedapps/id/'.length);
            const app = state.apps.find((entry) => String(entry.id) === id);
            return { body: app ? clone(app) : { id: Number(id), name: 'App ' + id, whitelistedDomainsIps: [] } };
        }
        if (path === '/api/adminconsole/centraldomainrules' && request.method === 'GET') {
            return { body: [] };
        }
        if (path === '/api/adminconsole/ssl/whitelist' && request.method === 'POST') {
            return { body: request.body };
        }
        if (path.startsWith('/api/adminconsole/devices/device:') && request.method === 'GET') {
            const id = decodeURIComponent(path.substring('/api/adminconsole/devices/'.length));
            const device = state.devices.find((entry) => String(entry.id) === id);
            return { body: device ? clone(device) : {} };
        }
        if (path.startsWith('/api/adminconsole/tor/config/') && request.method === 'GET') {
            return { body: { sessionUseTor: false } };
        }
        if (path.startsWith('/api/adminconsole/vpn/profile/status/') && request.method === 'GET') {
            return { body: { up: false } };
        }
        if (path.startsWith('/api/adminconsole/device/pause') && request.method === 'GET') {
            return { body: { pausing: 0, pausingAllowed: true } };
        }
        if (path === '/api/adminconsole/useragent/cloaked' && request.method === 'GET') {
            return { body: { agentName: 'Off' } };
        }
        if (path === '/api/adminconsole/useragent/list' && request.method === 'GET') {
            return { body: ['Off', 'Chrome'] };
        }
        if (path === '/api/adminconsole/network/dhcpstate' && request.method === 'GET') {
            return { body: false };
        }
        if (path === '/api/adminconsole/openvpn/status' && request.method === 'GET') {
            return { body: { isRunning: false, isFirstStart: false, host: null } };
        }
        if (path === '/api/adminconsole/openvpn/certificates' && request.method === 'GET') {
            return { body: [] };
        }
        return settingsFallback(request);
    }

    return { state, fallback };
}

describe('HTTPS suggested exceptions UI', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(NOW));
        setWindowWidth(1280);
        vi.spyOn(console, 'info').mockImplementation(() => undefined);
        vi.spyOn(console, 'warn').mockImplementation(() => undefined);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        vi.spyOn(console, 'debug').mockImplementation(() => undefined);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        localStorage.clear();
        sessionStorage.clear();
        setLocation('/settings/');
        document.body.innerHTML = '';
    });

    async function start(hash: string, backend: ReturnType<typeof makeSslBackend>, extraRoutes: Record<string, MockHandler | MockResponseSpec> = {}) {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        setLocation('/settings/' + hash);
        const throughBackend = (request: MockRequest) => {
            const handled = backend.fallback(request);
            return handled === undefined ? settingsFallback(request) : handled;
        };
        const routes = makeSettingsRoutes({
            devices: DEVICES,
            users: USERS,
            extraRoutes: {
                'GET /api/adminconsole/ssl/errors': throughBackend,
                'DELETE /api/adminconsole/ssl/errors': throughBackend,
                'GET /api/adminconsole/ssl/errors/recording': throughBackend,
                'PUT /api/adminconsole/ssl/errors/recording': throughBackend,
                'GET /api/adminconsole/ssl/exceptions': throughBackend,
                'POST /api/adminconsole/ssl/exceptions/preview': throughBackend,
                'POST /api/adminconsole/ssl/exceptions/temporary': throughBackend,
                'POST /api/adminconsole/ssl/exceptions/exact': throughBackend,
                'POST /api/adminconsole/ssl/suggestions/dismiss': throughBackend,
                'GET /api/adminconsole/trustedapps/all': throughBackend,
                'PUT /api/adminconsole/trustedapps/enable': throughBackend,
                'GET /api/adminconsole/trustedapps/id/12': (request: MockRequest) => {
                    const handled = backend.fallback(request);
                    return handled === undefined ? settingsFallback(request) : handled;
                },
                'GET /api/adminconsole/centraldomainrules': throughBackend,
                'POST /api/adminconsole/centraldomainrules': throughBackend,
                'POST /api/adminconsole/ssl/whitelist': throughBackend,
                ...extraRoutes
            }
        });
        const mock = createMockFetch(routes, throughBackend);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    function domainRow(host: string) {
        const row = wrapper!.findAll('.ssl-fails-domains-table tbody tr.ssl-domain-row')
            .find((entry) => entry.text().includes(host));
        if (!row) {
            throw new Error('Domain row not found: ' + host);
        }
        return row;
    }

    function openDomainMenu(host: string) {
        return domainRow(host).get('.ssl-domain-actions .settings-action-menu-trigger');
    }

    async function chooseMenuAction(host: string, label: string) {
        await openDomainMenu(host).trigger('click');
        await nextTick();
        const item = domainRow(host).findAll('[role="menuitem"]').find((entry) => entry.text().includes(label));
        if (!item) {
            throw new Error('Menu item not found: ' + label);
        }
        await item.trigger('click');
        await settleSettings();
    }

    it('renders decision rows with devices, reason, frequency, last occurrence, rule chips and expandable details', async () => {
        const domain = defaultDomainEntry();
        domain.errors = ['CERT_ERROR', 'TLS_RESET'];
        domain.rawErrors = ['crtvd:27:X509_V_ERR_CERT_UNTRUSTED', 'SQUID_TLS_ERR_ACCEPT+TLS_IO_ERR=5+errno=104'];
        domain.existingRules = [
            { type: 'HTTPS_EXACT', id: 'exact-1', name: 'API exact', enabled: true, includesSubdomains: false, openTarget: { state: 'sslexceptions', id: 'exact-1', host: 'api.example-app.com' } },
            { type: 'HTTPS_APP', id: 12, name: 'Example App', enabled: true, includesSubdomains: true, openTarget: { state: 'trustedappsdetails', id: 12 } },
            { type: 'HTTPS_APP', id: 13, name: 'Disabled App', enabled: false, includesSubdomains: true },
            { type: 'HTTPS_TRUSTED_WEBSITE', id: 9998, name: 'Trusted Websites', enabled: true, includesSubdomains: false, openTarget: { state: 'trustedappsdetails', id: 9998 } },
            { type: 'DNS_CENTRAL_ALLOW', id: 7, name: 'api.example-app.com', enabled: true, includesSubdomains: false, openTarget: { state: 'centraldomainrules', id: 7, domain: 'api.example-app.com' } },
            { type: 'DNS_LOCAL_ALLOW', id: 42, name: 'Alice', enabled: true, includesSubdomains: true, openTarget: { state: 'devicesrules', userId: 3, domain: 'api.example-app.com', deviceId: 'device:1' } }
        ];
        const ip = {
            domain: '203.0.113.7',
            kind: 'IP',
            deviceIds: ['device:1'],
            devices: [{ id: 'device:1', name: 'Laptop', sslEnabled: true, sslRecordErrorsEnabled: true }],
            errors: ['OTHER'],
            rawErrors: ['some raw error'],
            occurrences: [NOW_S - 300],
            occurrenceCount: 2,
            firstOccurrence: NOW_S - 300,
            lastOccurrence: NOW_S - 300,
            windowDays: 7,
            existingRules: []
        };
        const backend = makeSslBackend({ domains: [domain, ip] });
        await start('#!/https/fails', backend);

        const fails = wrapper!.find('.settings-ssl-fails');
        expect(fails.find('[data-ssl-distinction-callout]').text()).toContain('An HTTPS exception only ends TLS inspection for exactly this host');
        expect(wrapper!.find('.settings-tabs').text()).toContain('HTTPS exceptions');
        const row = domainRow('api.example-app.com');
        expect(row.text()).toContain('api.example-app.com');
        expect(row.find('.ssl-kind-badge').text()).toBe('exact');
        expect(row.text()).toContain('Laptop');
        expect(row.text()).toContain('Phone');
        expect(row.text()).toContain('HTTPS inspection off on 1 device');
        expect(row.text()).toContain('Certificate warning');
        expect(row.text()).toContain('TLS connection reset');
        expect(row.text()).toContain('12× in 7 days');
        expect(row.text()).toContain('First:');
        expect(row.find('.ssl-last-relative').text().length).toBeGreaterThan(0);
        expect(row.find('.ssl-last-absolute').text()).toContain('2026');
        expect(row.findAll('.ssl-rule-chip')).toHaveLength(5);
        expect(row.text()).toContain('HTTPS exception (exact): API exact');
        expect(row.text()).toContain('Trusted app (legacy): Example App');
        expect(row.text()).toContain('Trusted website (legacy): Trusted Websites');
        expect(row.text()).toContain('Central DNS allow: api.example-app.com');
        expect(row.text()).toContain('Local DNS allow: Alice');
        expect(row.text()).not.toContain('Disabled App');
        expect(row.find('.ssl-temp-revoke-row').exists()).toBe(false);

        const ipRow = domainRow('203.0.113.7');
        expect(ipRow.find('.ssl-kind-badge').text()).toBe('IP');
        expect(ipRow.text()).toContain('Other HTTPS failure');
        expect(ipRow.text()).toContain('2× in 7 days');

        // expand details
        const expand = row.get('.ssl-row-expand');
        expect(expand.attributes('aria-expanded')).toBe('false');
        const detailsId = expand.attributes('aria-controls');
        expect(detailsId).toBeTruthy();
        await expand.trigger('click');
        await nextTick();
        expect(row.get('.ssl-row-expand').attributes('aria-expanded')).toBe('true');
        const detailsRow = wrapper!.get('#' + detailsId);
        expect(wrapper!.find('#' + detailsId).exists()).toBe(true);
        expect(detailsRow.text()).toContain('api.example-app.com');
        expect(detailsRow.text()).toContain('No subdomains');
        expect(detailsRow.text()).toContain('HTTPS inspection: on');
        expect(detailsRow.text()).toContain('HTTPS inspection: off');
        expect(detailsRow.text()).toContain('Error recording: on');
        expect(detailsRow.findAll('.ssl-device-detail-item')).toHaveLength(2);
        expect(detailsRow.find('.ssl-raw-error-list').exists()).toBe(false);
        const rawToggle = detailsRow.get('.ssl-raw-toggle');
        expect(rawToggle.attributes('aria-expanded')).toBe('false');
        await rawToggle.trigger('click');
        await nextTick();
        expect(detailsRow.get('.ssl-raw-toggle').attributes('aria-expanded')).toBe('true');
        expect(detailsRow.get('.ssl-raw-error-list').text()).toContain('crtvd:27:X509_V_ERR_CERT_UNTRUSTED');
        expect(detailsRow.get('.ssl-raw-error-list').text()).toContain('SQUID_TLS_ERR_ACCEPT');
        expect(detailsRow.text()).toContain('12 failures in 7 days');
        expect(detailsRow.text()).toContain('first');
        expect(detailsRow.text()).toContain('last');
        expect(detailsRow.get('.ssl-effect-summary').text()).toContain('TLS inspection is skipped only for exact host api.example-app.com');
        expect(detailsRow.get('.ssl-open-rule').attributes('disabled')).toBeUndefined();

        // collapse
        await domainRow('api.example-app.com').get('.ssl-row-expand').trigger('click');
        await nextTick();
        expect(wrapper!.find('#' + detailsId).exists()).toBe(false);

        // IP row: test once and DNS allow disabled, open rule disabled
        const ipRowFresh = domainRow('203.0.113.7');
        await ipRowFresh.get('.ssl-row-expand').trigger('click');
        await nextTick();
        const ipExpanded = wrapper!.find('.ssl-domain-expanded-row');
        expect(ipExpanded.exists()).toBe(true);
        expect(ipExpanded.get('.ssl-open-rule').attributes('disabled')).toBeDefined();
        expect(ipExpanded.get('.ssl-action-test-once').attributes('disabled')).toBeDefined();
        expect(ipExpanded.get('.ssl-action-dns').attributes('disabled')).toBeDefined();

        // app rows: metadata, per-row trust with undo, details button
        const appRow = wrapper!.find('.ssl-fails-apps-table tbody tr.ssl-app-row');
        expect(appRow.text()).toContain('Example App');
        expect(appRow.text()).toContain('Laptop');
        expect(appRow.text()).toContain('Certificate warning');
        expect(appRow.text()).toContain('3× in 7 days');
        expect(appRow.text()).toContain('api.example-app.com');
        expect(appRow.text()).toContain('None');
        expect(appRow.find('.ssl-app-trust').text()).toBe('Trust app');
        expect(appRow.find('.ssl-app-details').text()).toBe('Details');
        await appRow.get('.ssl-app-trust').trigger('click');
        await settleSettings();
        const appRowAfter = wrapper!.find('.ssl-fails-apps-table tbody tr.ssl-app-row');
        expect(appRowAfter.find('.settings-status-ok').exists()).toBe(true);
        expect(appRowAfter.find('.ssl-app-trust').exists()).toBe(false);
        expect(backend.state.apps[0].enabled).toBe(true);
        const toast = wrapper!.get('[data-undo-toast]');
        expect(toast.attributes('role')).toBe('status');
        expect(toast.text()).toContain('Saved');
        expect(toast.text()).toContain('Undo');
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('App “Example App” is now trusted');
        expect(wrapper!.find('.ssl-fails-undo-latest').exists()).toBe(true);
        await toast.get('.settings-undo-toast-action').trigger('click');
        await settleSettings();
        expect(backend.state.apps[0].enabled).toBe(false);
        const appRowUndone = wrapper!.find('.ssl-fails-apps-table tbody tr.ssl-app-row');
        expect(appRowUndone.find('.ssl-app-trust').exists()).toBe(true);
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(false);
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('Change undone.');
    });

    it('runs the test-once dialog with preview warnings, device scope, countdown, revoke, undo and expiry', async () => {
        const backend = makeSslBackend({
            tempPreviewWarnings: (body) => (Array.isArray(body.deviceIds) && body.deviceIds.includes('device:2')
                ? ['DEVICE_NO_IP:device:2'] : [])
        });
        const mock = await start('#!/https/fails', backend);
        await domainRow('api.example-app.com').get('.ssl-row-expand').trigger('click');
        await nextTick();
        await wrapper!.get('.ssl-action-test-once').trigger('click');
        await settleSettings();

        const dialog = wrapper!.find('.settings-ssl-test-dialog');
        expect(dialog.exists()).toBe(true);
        expect(dialog.attributes('role')).toBe('dialog');
        expect(dialog.text()).toContain('eBlocker cannot replay the app\'s TLS connection itself');
        const previewCalls = mock.find('POST', '/api/adminconsole/ssl/exceptions/preview');
        expect(previewCalls).toHaveLength(1);
        expect(previewCalls[0].body).toEqual({
            action: 'TEMP',
            host: 'api.example-app.com',
            deviceIds: ['device:1', 'device:2'],
            durationMinutes: 10
        });
        const durationRadios = dialog.findAll('input[name="ssl-test-duration"]');
        expect(durationRadios.map((radio) => (radio.element as HTMLInputElement).value)).toEqual(['5', '10', '15']);
        expect((durationRadios[1].element as HTMLInputElement).checked).toBe(true);
        expect((dialog.findAll('input[name="ssl-test-scope"]')[0].element as HTMLInputElement).checked).toBe(true);
        const deviceChecks = dialog.findAll('.ssl-test-device-list input[type="checkbox"]');
        expect(deviceChecks).toHaveLength(2);
        expect(deviceChecks.every((box) => (box.element as HTMLInputElement).checked)).toBe(true);
        expect(dialog.get('.ssl-test-warnings').text()).toContain('Phone has no known IP address');
        expect(dialog.get('.ssl-test-no-ip').text()).toContain('Choose “All devices” explicitly');
        expect(dialog.get('.ssl-test-confirm').attributes('disabled')).toBeDefined();
        expect(dialog.get('.ssl-test-effect').text()).toContain('api.example-app.com');
        expect(dialog.get('.ssl-test-effect').text()).toContain('Laptop, Phone');
        expect(dialog.get('.ssl-test-effect').text()).toContain('10 minutes');

        // Explicit "All devices" choice clears the no-IP warning and enables the test
        await dialog.findAll('input[name="ssl-test-scope"]')[1].setValue(true);
        await settleSettings();
        const allPreview = mock.find('POST', '/api/adminconsole/ssl/exceptions/preview').slice(-1)[0];
        expect(allPreview.body).toEqual({ action: 'TEMP', host: 'api.example-app.com', durationMinutes: 10 });
        expect(wrapper!.find('.ssl-test-warnings').exists()).toBe(false);
        expect(wrapper!.get('.ssl-test-confirm').attributes('disabled')).toBeUndefined();

        // Duration 5 and per-device scope with one device
        await wrapper!.findAll('input[name="ssl-test-duration"]')[0].setValue(true);
        await settleSettings();
        expect(mock.find('POST', '/api/adminconsole/ssl/exceptions/preview').slice(-1)[0].body).toEqual({
            action: 'TEMP', host: 'api.example-app.com', durationMinutes: 5
        });
        await wrapper!.findAll('input[name="ssl-test-scope"]')[0].setValue(true);
        await settleSettings();
        expect(wrapper!.get('.ssl-test-confirm').attributes('disabled')).toBeDefined();
        const phoneCheck = wrapper!.findAll('.ssl-test-device-list input[type="checkbox"]')
            .find((entry) => entry.attributes('aria-label') === 'Phone')!;
        await phoneCheck.setValue(false);
        await settleSettings();
        expect(mock.find('POST', '/api/adminconsole/ssl/exceptions/preview').slice(-1)[0].body).toEqual({
            action: 'TEMP', host: 'api.example-app.com', deviceIds: ['device:1'], durationMinutes: 5
        });
        expect(wrapper!.find('.ssl-test-warnings').exists()).toBe(false);
        expect(wrapper!.get('.ssl-test-confirm').attributes('disabled')).toBeUndefined();

        await wrapper!.get('.settings-ssl-test-dialog').get('form').trigger('submit');
        await settleSettings();
        const tempPosts = mock.find('POST', '/api/adminconsole/ssl/exceptions/temporary');
        expect(tempPosts).toHaveLength(1);
        expect(tempPosts[0].body).toEqual({
            host: 'api.example-app.com',
            deviceIds: ['device:1'],
            durationMinutes: 5,
            source: 'ADMINCONSOLE'
        });
        expect(wrapper!.find('.settings-ssl-test-dialog').exists()).toBe(false);
        expect(backend.state.temp).toHaveLength(1);
        expect(backend.state.temp[0]).toMatchObject({ id: 'tmp-1', scope: 'DEVICES', deviceIds: ['device:1'] });

        // Row and expanded panel show countdown, stop action, keep hint and undo toast
        const activeRow = domainRow('api.example-app.com');
        expect(activeRow.find('.ssl-row-active-test .ssl-active-countdown').text()).toBe('05:00');
        expect(activeRow.find('.ssl-temp-revoke-row').text()).toBe('Stop & revoke');
        const expanded = wrapper!.find('.ssl-domain-expanded-row');
        expect(expanded.get('.ssl-active-test-panel').text()).toContain('05:00');
        expect(expanded.get('.ssl-active-test-panel').text()).toContain('Scope: Laptop');
        expect(expanded.get('.ssl-active-test-keep-hint').text()).toContain('No new failures during the test window');
        expect(wrapper!.get('[data-countdown-announcer]').text()).toBe('Test exception for api.example-app.com started for 5 minutes.');
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('Temporary test for api.example-app.com started (5 min)');
        expect(wrapper!.get('[data-undo-toast]').text()).toContain('Saved');
        expect(wrapper!.find('.ssl-fails-undo-latest').exists()).toBe(true);

        // Visual countdown advances and announces one minute left
        await vi.advanceTimersByTimeAsync(240000);
        await settleSettings();
        expect(domainRow('api.example-app.com').find('.ssl-row-active-test .ssl-active-countdown').text()).toBe('01:00');
        expect(wrapper!.get('[data-countdown-announcer]').text()).toBe('One minute left for the test exception for api.example-app.com.');

        // Stop & revoke, then undo restores the active test
        await domainRow('api.example-app.com').get('.ssl-temp-revoke-row').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/ssl/exceptions/temporary/tmp-1')).toBe(1);
        expect(backend.state.temp[0].state).toBe('REVOKED');
        expect(wrapper!.find('.ssl-row-active-test').exists()).toBe(false);
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('Temporary test for api.example-app.com stopped and revoked.');
        const revokeAudit = backend.state.audit.find((entry) => entry.action === 'TEMP_REVOKE');
        expect(revokeAudit).toBeTruthy();
        await wrapper!.get('[data-undo-toast] .settings-undo-toast-action').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/ssl/exceptions/undo/' + revokeAudit.id)).toBe(1);
        expect(backend.state.temp[0].state).toBe('ACTIVE');
        expect(domainRow('api.example-app.com').find('.ssl-row-active-test').exists()).toBe(true);
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('Change undone.');

        // Expiry announces once and reconciles away the active test
        await vi.advanceTimersByTimeAsync(61000);
        await settleSettings();
        expect(wrapper!.get('[data-countdown-announcer]').text()).toBe('The test exception for api.example-app.com has expired.');
        expect(domainRow('api.example-app.com').find('.ssl-row-active-test').exists()).toBe(false);
        const overviewCallsAfterExpiry = mock.count('GET', '/api/adminconsole/ssl/exceptions');
        expect(overviewCallsAfterExpiry).toBeGreaterThanOrEqual(3);
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(false);
    });

    it('guards stale preview responses, preview errors and failed test creation retries', async () => {
        const deferred = <T,>() => {
            let resolve!: (value: T) => void;
            const promise = new Promise<T>((res) => { resolve = res; });
            return { promise, resolve };
        };
        const pending: Array<{ body: any; d: ReturnType<typeof deferred<MockResponseSpec>> }> = [];
        const backend = makeSslBackend();
        backend.state.failOnce['temporary'] = { status: 409, body: { message: 'TEMP_EXCEPTION_LIMIT' } };
        const mock = await start('#!/https/fails', backend, {
            'POST /api/adminconsole/ssl/exceptions/preview': (request: MockRequest) => {
                const body = request.body as Record<string, any>;
                const d = deferred<MockResponseSpec>();
                pending.push({ body, d });
                return d.promise;
            }
        });
        await chooseMenuAction('api.example-app.com', 'Test once');
        await settleSettings();
        expect(pending).toHaveLength(1);
        expect(pending[0].body.durationMinutes).toBe(10);
        await wrapper!.get('.ssl-test-confirm').trigger('click');
        expect(mock.find('POST', '/api/adminconsole/ssl/exceptions/temporary')).toHaveLength(0);
        await wrapper!.findAll('input[name="ssl-test-duration"]')[2].setValue(true);
        await settleSettings();
        expect(pending).toHaveLength(2);
        expect(pending[1].body.durationMinutes).toBe(15);
        // resolve newer preview first, older stale preview last: stale must be ignored
        pending[1].d.resolve({
            body: {
                effect: 'new', affectedDevices: [{ id: 'device:1', name: 'Laptop', sslEnabled: true, sslRecordErrorsEnabled: true }],
                warnings: [], conflicts: [], blocked: false, requiresConfirmation: false
            }
        });
        await settleSettings();
        expect(wrapper!.get('.ssl-test-effect').text()).toContain('15 minutes');
        pending[0].d.resolve({
            body: {
                effect: 'old', affectedDevices: [],
                warnings: ['DEVICE_NO_IP:device:2'], conflicts: [], blocked: false, requiresConfirmation: false
            }
        });
        await settleSettings();
        expect(wrapper!.find('.ssl-test-warnings').exists()).toBe(false);
        expect(wrapper!.get('.ssl-test-effect').text()).toContain('15 minutes');
        expect(wrapper!.get('.ssl-test-confirm').attributes('disabled')).toBeUndefined();

        // Failed creation stays in dialog with localized error, retry succeeds
        await wrapper!.get('.settings-ssl-test-dialog').get('form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-ssl-test-dialog').exists()).toBe(true);
        expect(wrapper!.get('.ssl-test-submit-error').text()).toBe('Too many temporary test exceptions are active (limit 20).');
        expect(mock.find('POST', '/api/adminconsole/ssl/exceptions/temporary')).toHaveLength(1);
        await wrapper!.get('.settings-ssl-test-dialog').get('form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-ssl-test-dialog').exists()).toBe(false);
        expect(mock.find('POST', '/api/adminconsole/ssl/exceptions/temporary')).toHaveLength(2);
        expect(backend.state.temp).toHaveLength(1);
        expect(backend.state.temp[0].createdAt).toBe(NOW_S);
        expect(backend.state.temp[0].expiresAt).toBe(NOW_S + 900);

        // Preview failure shows a localized error with retry; retry loads preview
        const failingBackend = makeSslBackend();
        let previewAttempts = 0;
        await start('#!/https/fails', failingBackend, {
            'POST /api/adminconsole/ssl/exceptions/preview': () => {
                previewAttempts += 1;
                if (previewAttempts === 1) {
                    return { status: 500, body: { message: 'boom' } };
                }
                return {
                    body: {
                        effect: 'retry preview', affectedDevices: [{ id: 'device:1', name: 'Laptop', sslEnabled: true, sslRecordErrorsEnabled: true }],
                        warnings: [], conflicts: [], blocked: false, requiresConfirmation: false
                    }
                };
            }
        });
        await chooseMenuAction('api.example-app.com', 'Test once');
        await settleSettings();
        expect(wrapper!.get('.ssl-test-preview-error').text()).toContain('The server reported an error.');
        expect(wrapper!.get('.ssl-test-confirm').attributes('disabled')).toBeDefined();
        await wrapper!.get('.ssl-test-preview-retry').trigger('click');
        await settleSettings();
        expect(previewAttempts).toBe(2);
        expect(wrapper!.find('.ssl-test-preview-error').exists()).toBe(false);
        expect(wrapper!.get('.ssl-test-effect').text()).toContain('api.example-app.com');
        expect(wrapper!.get('.ssl-test-confirm').attributes('disabled')).toBeUndefined();
    });

    it('shows active test new-failure hint when failures occurred after creation', async () => {
        const temp = {
            id: 'tmp-9',
            host: 'api.example-app.com',
            scope: 'ALL_DEVICES',
            deviceIds: [],
            createdAt: NOW_S - 300,
            expiresAt: NOW_S + 300,
            state: 'ACTIVE',
            source: 'ADMINCONSOLE',
            createdBy: 'adminconsole',
            revokedAt: null,
            auditId: 'audit-1'
        };
        const domain = defaultDomainEntry();
        domain.lastOccurrence = NOW_S - 30;
        const backend = makeSslBackend({
            domains: [domain],
            temp: [temp],
            audit: [{
                id: 'audit-1', action: 'TEMP_CREATE', targetId: 'tmp-9', host: 'api.example-app.com',
                deviceIds: [], createdAt: NOW_S - 300, actorRef: 'adminconsole', before: null,
                undone: false, undoneAt: null, expiresAt: NOW_S + 86100
            }]
        });
        await start('#!/https/fails', backend);
        const row = domainRow('api.example-app.com');
        expect(row.find('.ssl-row-active-test .ssl-active-countdown').text()).toBe('05:00');
        await row.get('.ssl-row-expand').trigger('click');
        await nextTick();
        const expanded = wrapper!.find('.ssl-domain-expanded-row');
        expect(expanded.get('.ssl-active-test-new-failures').text()).toContain('New failures occurred during the test');
        expect(expanded.find('.ssl-active-test-keep-hint').exists()).toBe(false);
        // Loaded active test announces one minute left when crossing the threshold
        await vi.advanceTimersByTimeAsync(241000);
        await settleSettings();
        expect(wrapper!.get('[data-countdown-announcer]').text()).toBe('One minute left for the test exception for api.example-app.com.');
    });

    it('creates a permanent exact exception with preview warnings, label and undo', async () => {
        const backend = makeSslBackend({ exactWarnings: ['LEGACY_SUBDOMAIN_RULE'] });
        const mock = await start('#!/https/fails', backend);
        await chooseMenuAction('api.example-app.com', 'Exact domain only (recommended)');
        const dialog = wrapper!.find('.settings-ssl-exact-dialog');
        expect(dialog.exists()).toBe(true);
        expect(dialog.text()).toContain('Creates a permanent HTTPS exception for exactly this host');
        const previewCalls = mock.find('POST', '/api/adminconsole/ssl/exceptions/preview');
        expect(previewCalls).toHaveLength(1);
        expect(previewCalls[0].body).toEqual({ action: 'EXACT', host: 'api.example-app.com' });
        expect(dialog.get('.ssl-test-warnings').text()).toContain('leading-dot');
        expect(dialog.get('.ssl-test-effect').text()).toContain('api.example-app.com');
        expect(dialog.get('.ssl-test-effect').text()).toContain('permanently disabled');
        expect(dialog.get('.ssl-exact-devices').text()).toContain('Laptop');
        expect(dialog.get('.ssl-exact-devices').text()).toContain('Phone');
        const labelInput = dialog.get('.ssl-exact-label');
        expect(labelInput.attributes('maxlength')).toBe('60');
        await labelInput.setValue('API banking');
        await dialog.get('form').trigger('submit');
        await settleSettings();
        const posts = mock.find('POST', '/api/adminconsole/ssl/exceptions/exact');
        expect(posts).toHaveLength(1);
        expect(posts[0].body).toEqual({ host: 'api.example-app.com', label: 'API banking' });
        expect(wrapper!.find('.settings-ssl-exact-dialog').exists()).toBe(false);
        expect(backend.state.exact).toHaveLength(1);
        expect(backend.state.exact[0]).toMatchObject({ host: 'api.example-app.com', label: 'API banking' });
        expect(domainRow('api.example-app.com').text()).toContain('HTTPS exception (exact): API banking');
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('Permanent exact HTTPS exception for api.example-app.com saved.');
        expect(wrapper!.get('[data-undo-toast]').text()).toContain('Saved');
        const audit = backend.state.audit.find((entry) => entry.action === 'EXACT_CREATE');
        expect(audit).toBeTruthy();
        await wrapper!.get('[data-undo-toast] .settings-undo-toast-action').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/ssl/exceptions/undo/' + audit.id)).toBe(1);
        expect(backend.state.exact).toHaveLength(0);
        expect(domainRow('api.example-app.com').text()).not.toContain('HTTPS exception (exact): API banking');
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('Change undone.');

        // Existing exact conflict disables confirmation
        const conflictBackend = makeSslBackend({
            exact: [{ id: 'exact-1', host: 'api.example-app.com', label: 'Existing', createdBy: 'adminconsole', createdAt: NOW_S - 60, enabled: true, auditId: 'audit-1' }]
        });
        await start('#!/https/fails', conflictBackend);
        await chooseMenuAction('api.example-app.com', 'Exact domain only (recommended)');
        await settleSettings();
        expect(wrapper!.get('.ssl-exact-conflict').text()).toContain('already exists');
        expect(wrapper!.get('.ssl-exact-confirm').attributes('disabled')).toBeDefined();

        // Artifact write failure stays in dialog with localized message and allows retry
        const errorBackend = makeSslBackend();
        errorBackend.state.failOnce['exact'] = { status: 500, body: { message: 'SSL_EXCEPTION_ARTIFACT_FAILED' } };
        const errorMock = await start('#!/https/fails', errorBackend);
        await chooseMenuAction('api.example-app.com', 'Exact domain only (recommended)');
        await wrapper!.get('.ssl-exact-confirm').trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-ssl-exact-dialog').exists()).toBe(true);
        expect(wrapper!.get('.ssl-exact-submit-error').text()).toContain('could not be written to the Squid configuration');
        expect(wrapper!.get('.ssl-exact-confirm').attributes('disabled')).toBeUndefined();
        await wrapper!.get('.settings-ssl-exact-dialog').get('form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-ssl-exact-dialog').exists()).toBe(false);
        expect(errorMock.find('POST', '/api/adminconsole/ssl/exceptions/exact')).toHaveLength(2);
        expect(errorBackend.state.exact).toHaveLength(1);
    });

    it('warns about legacy subdomain coverage before opening existing dialogs and closes trusted website flow', async () => {
        const backend = makeSslBackend({ exactWarnings: ['LEGACY_SUBDOMAIN_RULE'] });
        const mock = await start('#!/https/fails', backend);

        await chooseMenuAction('api.example-app.com', 'Trusted website (previous behavior)');
        const confirmDialog = wrapper!.find('.settings-confirm-dialog');
        expect(confirmDialog.exists()).toBe(true);
        expect(confirmDialog.text()).toContain('Legacy exception covers subdomains');
        expect(confirmDialog.text()).toContain('cover api.example-app.com and all subdomains');
        expect(confirmDialog.text()).toContain('leading-dot');
        expect(mock.find('POST', '/api/adminconsole/ssl/exceptions/preview').slice(-1)[0].body)
            .toEqual({ action: 'EXACT', host: 'api.example-app.com' });
        await confirmDialog.get('.eb-button-secondary').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-trusted-domain-dialog').exists()).toBe(false);
        expect(mock.find('POST', '/api/adminconsole/ssl/whitelist')).toHaveLength(0);

        await chooseMenuAction('api.example-app.com', 'Trusted website (previous behavior)');
        await wrapper!.find('.settings-confirm-dialog').get('form').trigger('submit');
        await settleSettings();
        const trustedDialog = wrapper!.find('.settings-trusted-domain-dialog');
        expect(trustedDialog.exists()).toBe(true);
        expect((trustedDialog.get('textarea').element as HTMLTextAreaElement).value).toBe('api.example-app.com');
        await trustedDialog.get('input[type="text"]').setValue('My Website');
        await trustedDialog.get('form').trigger('submit');
        await settleSettings();
        const whitelistPosts = mock.find('POST', '/api/adminconsole/ssl/whitelist');
        expect(whitelistPosts).toHaveLength(1);
        expect(whitelistPosts[0].body).toMatchObject({ label: 'My Website', domainsText: 'api.example-app.com' });
        expect(wrapper!.find('.settings-trusted-domain-dialog').exists()).toBe(false);
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('Legacy exception saved for api.example-app.com');
        expect(wrapper!.find('.ssl-fails-undo-latest').exists()).toBe(false);

        // Existing app and new app dialogs open with the host prefilled after confirming the warning
        await chooseMenuAction('api.example-app.com', 'Add to existing App');
        await wrapper!.find('.settings-confirm-dialog').get('form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog-title').text()).toContain('Add domains to an app');
        expect((wrapper!.find('.settings-dialog textarea').element as HTMLTextAreaElement).value).toBe('api.example-app.com');
        await wrapper!.find('.settings-dialog .eb-button-secondary').trigger('click');
        await nextTick();

        await chooseMenuAction('api.example-app.com', 'New App');
        await wrapper!.find('.settings-confirm-dialog').get('form').trigger('submit');
        await settleSettings();
        const appDialog = wrapper!.find('.settings-trusted-app-dialog');
        expect(appDialog.exists()).toBe(true);
        const appTextareas = appDialog.findAll('textarea');
        expect((appTextareas[appTextareas.length - 1].element as HTMLTextAreaElement).value).toBe('api.example-app.com');
        await appDialog.get('.eb-button-secondary').trigger('click');
        await nextTick();
    });

    it('navigates the DNS allow deep link into device rules with prefill and never auto-applies', async () => {
        const backend = makeSslBackend();
        const mock = await start('#!/https/fails', backend);
        await domainRow('api.example-app.com').get('.ssl-row-expand').trigger('click');
        await nextTick();
        await wrapper!.get('.ssl-action-dns').trigger('click');
        await settleSettings();

        expect(window.location.hash).toBe('#!/devices/details?deviceId=device%3A1&tab=rules&domain=api.example-app.com&action=ALLOW&includeSubdomains=false');
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules/preview')).toBe(0);
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules')).toBe(0);
        expect(wrapper!.find('.settings-device-details').exists()).toBe(true);
        expect(wrapper!.find('.settings-tab.is-active').text()).toBe('Central rules');
        expect((wrapper!.get('#central-rule-domain').element as HTMLInputElement).value).toBe('api.example-app.com');
        const radios = wrapper!.findAll('.settings-central-rules input[type="radio"]');
        const allowRadio = radios.find((radio) => (radio.element as HTMLInputElement).value === 'ALLOW')!;
        expect((allowRadio.element as HTMLInputElement).checked).toBe(true);
        expect((wrapper!.get('#central-rule-subdomains').element as HTMLInputElement).checked).toBe(false);
        const scopeRadios = radios.filter((radio) => ['DEVICE', 'USER'].includes((radio.element as HTMLInputElement).value));
        expect((scopeRadios.find((radio) => (radio.element as HTMLInputElement).value === 'DEVICE')!.element as HTMLInputElement).checked).toBe(true);
        expect(wrapper!.get('.central-rules-prefill-note').text()).toContain('TLS inspection stays active');
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(false);

        await wrapper!.get('.central-rules-preview').trigger('click');
        await settleSettings();
        const previewBody = mock.find('POST', '/api/adminconsole/centraldomainrules/preview')[0].body as Record<string, any>;
        expect(previewBody).toMatchObject({
            domain: 'api.example-app.com',
            action: 'ALLOW',
            includeSubdomains: false,
            scope: 'DEVICE',
            deviceId: 'device:1',
            confirmConflict: false
        });
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(true);
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules')).toBe(0);
        await wrapper!.get('.central-rules-confirm').trigger('click');
        await settleSettings();
        const applyBody = mock.find('POST', '/api/adminconsole/centraldomainrules')[0].body as Record<string, any>;
        expect(applyBody).toMatchObject({
            domain: 'api.example-app.com',
            action: 'ALLOW',
            includeSubdomains: false,
            scope: 'DEVICE',
            deviceId: 'device:1'
        });
        expect(wrapper!.get('.central-rules-notice').text()).toContain('Central rule for api.example-app.com was saved.');
        expect(wrapper!.find('.central-rules-prefill-note').exists()).toBe(false);
        const nextDeviceButton = wrapper!.find('.settings-details-paginator button:last-child');
        if (!nextDeviceButton.attributes('disabled')) {
            await nextDeviceButton.trigger('click');
            await settleSettings();
            expect((wrapper!.get('#central-rule-domain').element as HTMLInputElement).value).toBe('');
            expect(wrapper!.find('.central-rules-prefill-note').exists()).toBe(false);
        }

        // Direct hash deep link resolves the device via query params
        const directBackend = makeSslBackend();
        await start('#!/devices/details?deviceId=device:1&tab=rules&domain=api.example-app.com&action=ALLOW&includeSubdomains=false', directBackend);
        expect(wrapper!.find('.settings-device-details').exists()).toBe(true);
        expect(wrapper!.find('.settings-tab.is-active').text()).toBe('Central rules');
        expect((wrapper!.get('#central-rule-domain').element as HTMLInputElement).value).toBe('api.example-app.com');
        expect((wrapper!.get('#central-rule-subdomains').element as HTMLInputElement).checked).toBe(false);
        expect(wrapper!.find('.central-rules-prefill-note').exists()).toBe(true);
    });

    it('hides and unhides suggestions, derives undo audit ids, keeps panel undo after toast dismiss and supports stale dismissals', async () => {
        const backend = makeSslBackend({ dismissals: [{ key: 'stale.example', dismissedAt: NOW_S - 100 }] });
        const mock = await start('#!/https/fails', backend);
        const hiddenSection = () => wrapper!.find('.settings-ssl-fails-hidden');
        expect(hiddenSection().text()).toContain('Hidden suggestions (1)');
        expect(hiddenSection().text()).toContain('stale.example');
        expect(hiddenSection().text()).toContain('(domain)');

        await chooseMenuAction('api.example-app.com', 'Hide');
        expect(mock.find('POST', '/api/adminconsole/ssl/suggestions/dismiss')[0].body).toEqual({ key: 'api.example-app.com' });
        expect(wrapper!.findAll('.ssl-domain-row').some((row) => row.text().includes('api.example-app.com'))).toBe(false);
        expect(hiddenSection().text()).toContain('Hidden suggestions (2)');
        expect(hiddenSection().text()).toContain('api.example-app.com');
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('Suggestion api.example-app.com hidden.');
        expect(wrapper!.get('[data-undo-toast]').text()).toContain('Saved');
        const dismissAudit = backend.state.audit.find((entry) => entry.action === 'DISMISS' && entry.targetId === 'api.example-app.com');
        expect(dismissAudit).toBeTruthy();

        // toast auto-dismisses after ~8s but the panel undo remains available
        await vi.advanceTimersByTimeAsync(8000);
        await settleSettings();
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(false);
        expect(wrapper!.find('.ssl-fails-undo-latest').exists()).toBe(true);
        await wrapper!.get('.ssl-fails-undo-latest').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/ssl/exceptions/undo/' + dismissAudit.id)).toBe(1);
        expect(wrapper!.findAll('.ssl-domain-row').some((row) => row.text().includes('api.example-app.com'))).toBe(true);
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('Change undone.');

        // module suggestion hide/unhide with key module:<id>
        await wrapper!.find('.ssl-app-hide').trigger('click');
        await settleSettings();
        expect(mock.find('POST', '/api/adminconsole/ssl/suggestions/dismiss').slice(-1)[0].body).toEqual({ key: 'module:12' });
        expect(wrapper!.find('.ssl-fails-apps-table').exists()).toBe(false);
        expect(hiddenSection().text()).toContain('Example App');
        expect(hiddenSection().text()).toContain('(app)');
        const moduleItem = hiddenSection().findAll('.ssl-hidden-item').find((item) => item.text().includes('Example App'))!;
        await moduleItem.get('.ssl-unhide').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/ssl/suggestions/dismiss?key=module%3A12')).toBe(1);
        expect(wrapper!.find('.ssl-fails-apps-table').exists()).toBe(true);
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('Suggestion Example App shown again.');
        const undismissAudit = backend.state.audit.find((entry) => entry.action === 'UNDISMISS' && entry.targetId === 'module:12');
        expect(undismissAudit).toBeTruthy();
        await wrapper!.get('[data-undo-toast] .settings-undo-toast-action').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/ssl/exceptions/undo/' + undismissAudit.id)).toBe(1);
        expect(wrapper!.find('.ssl-fails-apps-table').exists()).toBe(false);
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('Change undone.');

        // stale dismissal without a suggestion can be shown again
        const staleItem = hiddenSection().findAll('.ssl-hidden-item').find((item) => item.text().includes('stale.example'))!;
        await staleItem.get('.ssl-unhide').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/ssl/suggestions/dismiss?key=stale.example')).toBe(1);
        expect(hiddenSection().exists() && hiddenSection().text().includes('stale.example')).toBe(false);
    });

    it('shows localized action errors with retry for failed dismiss and failed suggestion loads', async () => {
        const backend = makeSslBackend();
        let failDismiss = true;
        const mock = await start('#!/https/fails', backend, {
            'POST /api/adminconsole/ssl/suggestions/dismiss': (request: MockRequest) => {
                if (failDismiss) {
                    failDismiss = false;
                    return { status: 500, body: { message: 'boom' } };
                }
                return backend.fallback(request)!;
            }
        });
        await chooseMenuAction('api.example-app.com', 'Hide');
        expect(wrapper!.get('.ssl-fails-action-error').text()).toContain('The server reported an error.');
        expect(domainRow('api.example-app.com').exists()).toBe(true);
        await wrapper!.get('.ssl-fails-retry-action').trigger('click');
        await settleSettings();
        expect(mock.find('POST', '/api/adminconsole/ssl/suggestions/dismiss')).toHaveLength(2);
        expect(wrapper!.find('.ssl-fails-action-error').exists()).toBe(false);
        expect(wrapper!.findAll('.ssl-domain-row').some((row) => row.text().includes('api.example-app.com'))).toBe(false);

        // suggestions load error + overview load error with retry
        const errorBackend = makeSslBackend();
        errorBackend.state.failOnce['errors'] = { status: 500, body: { message: 'boom' } };
        errorBackend.state.failOnce['overview'] = { status: 500, body: { message: 'boom' } };
        await start('#!/https/fails', errorBackend);
        expect(wrapper!.get('.ssl-fails-suggestions-error').text()).toContain('The server reported an error.');
        expect(wrapper!.get('.ssl-fails-overview-error').text()).toContain('The server reported an error.');
        await wrapper!.get('.ssl-fails-suggestions-retry').trigger('click');
        await wrapper!.get('.ssl-fails-overview-retry').trigger('click');
        await settleSettings();
        expect(wrapper!.find('.ssl-fails-suggestions-error').exists()).toBe(false);
        expect(wrapper!.find('.ssl-fails-overview-error').exists()).toBe(false);
        expect(domainRow('api.example-app.com').exists()).toBe(true);
    });

    it('ignores a stale suggestion refresh response that resolves after a newer action reconcile', async () => {
        const deferred = <T,>() => {
            let resolve!: (value: T) => void;
            const promise = new Promise<T>((res) => { resolve = res; });
            return { promise, resolve };
        };
        const backend = makeSslBackend();
        let errorsCalls = 0;
        let initialBody: any;
        const stale = deferred<MockResponseSpec>();
        await start('#!/https/fails', backend, {
            'GET /api/adminconsole/ssl/errors': (request: MockRequest) => {
                errorsCalls += 1;
                const response = backend.fallback(request)!;
                if (errorsCalls === 1) {
                    initialBody = clone(response.body);
                    return response;
                }
                if (errorsCalls === 2) {
                    return stale.promise;
                }
                return response;
            }
        });
        expect(wrapper!.findAll('.ssl-domain-row')).toHaveLength(1);
        // first action: dismiss host; its reconcile GET stays pending
        await openDomainMenu('api.example-app.com').trigger('click');
        await nextTick();
        const hideItem = domainRow('api.example-app.com').findAll('[role="menuitem"]').find((item) => item.text().includes('Hide'))!;
        await hideItem.trigger('click');
        await settleSettings();
        expect(errorsCalls).toBe(2);
        // second action: dismiss app while first reconcile is still in flight
        await wrapper!.get('.ssl-app-hide').trigger('click');
        await settleSettings();
        expect(errorsCalls).toBeGreaterThanOrEqual(3);
        expect(wrapper!.findAll('.ssl-domain-row')).toHaveLength(0);
        expect(wrapper!.find('.ssl-fails-apps-table').exists()).toBe(false);
        // stale response arrives last with the old visible snapshot; it must be ignored
        stale.resolve({ body: initialBody });
        await settleSettings();
        expect(wrapper!.findAll('.ssl-domain-row')).toHaveLength(0);
        expect(wrapper!.find('.ssl-fails-apps-table').exists()).toBe(false);
        expect(wrapper!.find('.settings-ssl-fails-hidden').text()).toContain('Hidden suggestions (2)');
    });

    it('opens owning rules for exact exceptions, trusted apps and DNS rules, disabling open-rule when none exist', async () => {
        const domain = defaultDomainEntry();
        domain.existingRules = [
            { type: 'HTTPS_EXACT', id: 'exact-1', name: 'API exact', enabled: true, includesSubdomains: false, openTarget: { state: 'sslexceptions', id: 'exact-1', host: 'api.example-app.com' } },
            { type: 'HTTPS_APP', id: 12, name: 'Example App', enabled: true, includesSubdomains: true, openTarget: { state: 'trustedappsdetails', id: 12 } },
            { type: 'DNS_CENTRAL_ALLOW', id: 7, name: 'api.example-app.com', enabled: true, includesSubdomains: false, openTarget: { state: 'centraldomainrules', id: 7, domain: 'api.example-app.com' } },
            { type: 'DNS_LOCAL_ALLOW', id: 42, name: 'Alice', enabled: true, includesSubdomains: true, openTarget: { state: 'devicesrules', userId: 3, domain: 'api.example-app.com', deviceId: 'device:1' } }
        ];
        const apps = [defaultApp()];
        apps[0].whitelistedDomainsIps = ['api.example-app.com'];
        const exact = [{ id: 'exact-1', host: 'api.example-app.com', label: 'API exact', createdBy: 'adminconsole', createdAt: NOW_S - 60, enabled: true, auditId: 'audit-1' }];
        const centralRules = [{
            rule: { id: 7, domain: 'api.example-app.com', action: 'ALLOW', includeSubdomains: false, scope: 'DEVICE', deviceId: 'device:1', replacedRules: [] },
            affectedDevices: [{ id: 'device:1', name: 'Laptop', matchedBy: ['DEVICE'] }],
            conflicts: [],
            canUndo: false
        }];
        const backend = makeSslBackend({ domains: [domain], apps, exact });
        await start('#!/https/fails', backend);

        // exact rule chip -> HTTPS exceptions page with highlighted exact row
        const exactChip = domainRow('api.example-app.com').findAll('.ssl-rule-chip').find((chip) => chip.text().includes('HTTPS exception (exact)'))!;
        await exactChip.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/https/exceptions?host=api.example-app.com');
        expect(wrapper!.find('.settings-ssl-exceptions').exists()).toBe(true);
        const exactRow = wrapper!.get('.ssl-exceptions-exact-table tbody tr');
        expect(exactRow.classes()).toContain('ssl-rule-highlight');
        expect(exactRow.attributes('data-highlighted')).toBe('true');

        // trusted app rule chip -> trusted app details with highlighted domain
        await start('#!/https/fails', backend);
        const appChip = domainRow('api.example-app.com').findAll('.ssl-rule-chip').find((chip) => chip.text().includes('Trusted app'))!;
        await appChip.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/https/details?id=12&highlight=api.example-app.com');
        expect(wrapper!.find('.settings-trusted-app-details').exists()).toBe(true);
        const highlightedDomain = wrapper!.find('.settings-trusted-app-details tbody tr.ssl-rule-highlight');
        expect(highlightedDomain.exists()).toBe(true);
        expect(highlightedDomain.attributes('data-highlighted')).toBe('true');
        expect(highlightedDomain.text()).toContain('api.example-app.com');

        // DNS local rule chip -> device rules tab with highlighted central rule
        await start('#!/https/fails', backend, {
            'GET /api/adminconsole/centraldomainrules': { body: centralRules }
        });
        const dnsChip = domainRow('api.example-app.com').findAll('.ssl-rule-chip').find((chip) => chip.text().includes('Local DNS allow'))!;
        await dnsChip.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/details?deviceId=device%3A1&tab=rules&highlight=api.example-app.com');
        expect(wrapper!.find('.settings-device-details').exists()).toBe(true);
        expect(wrapper!.find('.settings-tab.is-active').text()).toBe('Central rules');
        const highlightedRule = wrapper!.find('.central-rules-item.ssl-rule-highlight');
        expect(highlightedRule.exists()).toBe(true);
        expect(highlightedRule.text()).toContain('api.example-app.com');

        // expanded open-rule button enabled when rules exist, disabled otherwise
        await start('#!/https/fails', makeSslBackend({ domains: [defaultDomainEntry()] }));
        await domainRow('api.example-app.com').get('.ssl-row-expand').trigger('click');
        await nextTick();
        expect(wrapper!.get('.ssl-open-rule').attributes('disabled')).toBeDefined();
        await openDomainMenu('api.example-app.com').trigger('click');
        await nextTick();
        const openItem = domainRow('api.example-app.com').findAll('[role="menuitem"]').find((item) => item.text().includes('Open rule'))!;
        expect(openItem.attributes('disabled')).toBeDefined();
    });

    it('clears recordings without touching exceptions and revokes temporary tests when recording is disabled', async () => {
        const temp = {
            id: 'tmp-1', host: 'api.example-app.com', scope: 'DEVICES', deviceIds: ['device:1'],
            createdAt: NOW_S - 60, expiresAt: NOW_S + 240, state: 'ACTIVE', source: 'ADMINCONSOLE',
            createdBy: 'adminconsole', revokedAt: null, auditId: 'audit-1'
        };
        const exact = [{ id: 'exact-1', host: 'api.example-app.com', label: 'Banking', createdBy: 'adminconsole', createdAt: NOW_S - 60, enabled: true, auditId: 'audit-2' }];
        const audit = [
            { id: 'audit-1', action: 'TEMP_CREATE', targetId: 'tmp-1', host: 'api.example-app.com', deviceIds: ['device:1'], createdAt: NOW_S - 60, actorRef: 'adminconsole', before: null, undone: false, undoneAt: null, expiresAt: NOW_S + 86340 },
            { id: 'audit-2', action: 'EXACT_CREATE', targetId: 'exact-1', host: 'api.example-app.com', deviceIds: [], createdAt: NOW_S - 60, actorRef: 'adminconsole', before: null, undone: false, undoneAt: null, expiresAt: NOW_S + 86340 }
        ];
        const backend = makeSslBackend({ temp: [temp], exact, audit });
        const mock = await start('#!/https/fails', backend);
        expect(domainRow('api.example-app.com').find('.ssl-row-active-test').exists()).toBe(true);
        expect(wrapper!.find('.ssl-clear-errors').text()).toBe('Delete all Recordings');
        expect(wrapper!.get('.ssl-clear-errors-hint').text()).toContain('HTTPS exceptions, hidden suggestions and the audit log remain');

        await wrapper!.get('.ssl-clear-errors').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/ssl/errors')).toBe(1);
        expect(wrapper!.find('.settings-ssl-fails').text()).toContain('No HTTPS communication failures recorded so far.');
        expect(wrapper!.get('.ssl-fails-notice').text()).toContain('Recorded failures were deleted. HTTPS exceptions, hidden suggestions and the audit log remain.');
        expect(backend.state.exact).toHaveLength(1);
        expect(backend.state.temp).toHaveLength(1);
        expect(backend.state.audit).toHaveLength(2);
        expect(mock.count('GET', '/api/adminconsole/ssl/exceptions')).toBeGreaterThanOrEqual(2);

        // recording off: backend revokes temp test with RECORDING_DISABLED audit and UI refreshes overview
        const backend2 = makeSslBackend({ temp: [clone(temp)], exact, audit: clone(audit) });
        const mock2 = await start('#!/https/fails', backend2);
        const recordingToggle = wrapper!.get('.settings-ssl-fails .config-frame .settings-switch-row input[type="checkbox"]');
        await recordingToggle.setValue(false);
        await settleSettings();
        const puts = mock2.find('PUT', '/api/adminconsole/ssl/errors/recording');
        expect(puts).toHaveLength(1);
        expect(puts[0].body).toEqual({ enabled: false });
        expect(backend2.state.recordingEnabled).toBe(false);
        expect(backend2.state.temp[0].state).toBe('REVOKED');
        expect(backend2.state.audit.some((entry) => entry.action === 'RECORDING_DISABLED')).toBe(true);
        expect(wrapper!.find('.settings-ssl-fails .settings-ssl-fails-table-scroll').exists()).toBe(false);
        expect(wrapper!.get('.settings-ssl-fails .ssl-fails-notice').text()).toContain('Active temporary test exceptions were revoked by the backend.');
        expect(mock2.count('GET', '/api/adminconsole/ssl/exceptions')).toBeGreaterThanOrEqual(2);
    });

    it('lists temporary and exact HTTPS exceptions with audit, revoke, delete confirm and conflict-checked undo', async () => {
        const temp = {
            id: 'tmp-1', host: 'api.example-app.com', scope: 'DEVICES', deviceIds: ['device:1', 'device:2'],
            createdAt: NOW_S - 60, expiresAt: NOW_S + 3600, state: 'ACTIVE', source: 'ADMINCONSOLE',
            createdBy: 'adminconsole', revokedAt: null, auditId: 'audit-3'
        };
        const exact = {
            id: 'exact-1', host: 'api.example-app.com', label: 'Banking', createdBy: 'adminconsole',
            createdAt: NOW_S - 100, enabled: true, auditId: 'audit-2'
        };
        const audit = [
            {
                id: 'audit-3', action: 'TEMP_CREATE', targetId: 'tmp-1', host: 'api.example-app.com',
                deviceIds: ['device:1', 'device:2'], createdAt: NOW_S - 60, actorRef: 'adminconsole',
                before: null, undone: false, undoneAt: null, expiresAt: NOW_S + 86340
            },
            {
                id: 'audit-2', action: 'EXACT_CREATE', targetId: 'exact-1', host: 'api.example-app.com',
                deviceIds: [], createdAt: NOW_S - 100, actorRef: 'adminconsole',
                before: null, undone: false, undoneAt: null, expiresAt: NOW_S + 86300
            },
            {
                id: 'audit-rec', action: 'RECORDING_DISABLED', targetId: 'tmp-0', host: 'old.example',
                deviceIds: [], createdAt: NOW_S - 200, actorRef: 'system:recording_disabled',
                before: null, undone: false, undoneAt: null, expiresAt: NOW_S + 86200
            },
            {
                id: 'audit-expired', action: 'EXACT_DELETE', targetId: 'exact-0', host: 'old.example',
                deviceIds: [], createdAt: NOW_S - 90000, actorRef: 'adminconsole',
                before: null, undone: false, undoneAt: null, expiresAt: NOW_S - 90000 + 86400
            },
            {
                id: 'audit-undone', action: 'EXACT_CREATE', targetId: 'exact-x', host: 'done.example',
                deviceIds: [], createdAt: NOW_S - 50, actorRef: 'adminconsole',
                before: null, undone: true, undoneAt: NOW_S - 40, expiresAt: NOW_S + 86350
            }
        ];
        const backend = makeSslBackend({ temp: [temp], exact: [exact], audit });
        backend.state.deletedExact['exact-9'] = {
            id: 'exact-9', host: 'deleted.example', label: 'Old', createdBy: 'adminconsole',
            createdAt: NOW_S - 30, enabled: true, auditId: 'audit-old'
        };
        backend.state.audit.unshift({
            id: 'audit-undo-ready', action: 'EXACT_DELETE', targetId: 'exact-9', host: 'deleted.example',
            deviceIds: [], createdAt: NOW_S - 30, actorRef: 'adminconsole',
            before: null, undone: false, undoneAt: null, expiresAt: NOW_S + 86370
        });
        const mock = await start('#!/https/exceptions', backend);

        const page = wrapper!.find('.settings-ssl-exceptions');
        expect(page.exists()).toBe(true);
        expect(page.find('[data-ssl-distinction-callout]').text()).toContain('An HTTPS exception only ends TLS inspection');
        expect(page.text()).toContain('Active temporary test exceptions');
        expect(page.text()).toContain('Permanent exact exceptions');
        expect(page.text()).toContain('Recent audit (last 50, undo window 24 h)');
        const tempRow = page.get('.ssl-temp-row');
        expect(tempRow.text()).toContain('api.example-app.com');
        expect(tempRow.text()).toContain('Laptop, Phone');
        expect(tempRow.text()).toContain('60:00');
        expect(tempRow.text()).toContain('Stop & revoke');
        const exactRow = page.get('.ssl-exact-row');
        expect(exactRow.text()).toContain('api.example-app.com');
        expect(exactRow.text()).toContain('Banking');
        expect(exactRow.text()).toContain('All devices, exact host');
        expect(exactRow.text()).toContain('Active');
        expect(exactRow.text()).toContain('Delete');

        expect(page.findAll('.ssl-audit-row')).toHaveLength(6);
        expect(page.find('.ssl-exceptions-audit-table').text()).toContain('Temporary test created');
        expect(page.find('.ssl-exceptions-audit-table').text()).toContain('Exact HTTPS exception created');
        expect(page.find('.ssl-exceptions-audit-table').text()).toContain('Recording disabled – test revoked');
        const recordingAuditRow = page.findAll('.ssl-audit-row').find((row) => row.text().includes('Recording disabled – test revoked'))!;
        expect(recordingAuditRow.text()).toContain('Not undoable (recording disabled)');
        expect(recordingAuditRow.text()).not.toContain('Undo window expired');
        expect(page.find('.ssl-exceptions-audit-table').text()).toContain('Undo window expired');
        expect(page.find('.ssl-exceptions-audit-table').text()).toContain('Undone');
        expect(page.findAll('.ssl-audit-undo')).toHaveLength(3);

        // Revoke temp and undo via panel undo latest
        await tempRow.get('.ssl-temp-revoke').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/ssl/exceptions/temporary/tmp-1')).toBe(1);
        expect(backend.state.temp[0].state).toBe('REVOKED');
        expect(wrapper!.find('.ssl-temp-row').exists()).toBe(false);
        expect(wrapper!.get('.ssl-exceptions-notice').text()).toContain('Temporary test for api.example-app.com stopped and revoked.');
        const revokeAudit = backend.state.audit.find((entry) => entry.action === 'TEMP_REVOKE');
        expect(revokeAudit).toBeTruthy();
        expect(wrapper!.get('[data-undo-toast]').text()).toContain('Saved');
        await wrapper!.get('.ssl-exceptions-undo-latest').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/ssl/exceptions/undo/' + revokeAudit.id)).toBe(1);
        expect(backend.state.temp[0].state).toBe('ACTIVE');
        expect(wrapper!.find('.ssl-temp-row').exists()).toBe(true);
        expect(wrapper!.get('.ssl-exceptions-notice').text()).toContain('Change undone.');

        // Delete exact: cancel sends nothing; confirm deletes; undo restores via audit
        wrapper!.find('.ssl-exceptions-audit-table').element; // ensure page mounted
        const auditRowsBefore = wrapper!.findAll('.ssl-audit-undo').length;
        expect(auditRowsBefore).toBeGreaterThan(0);
        // remove undo-ready deleted backup from audit list for clarity? keep it; locate exact row button
        await wrapper!.find('.ssl-exceptions-exact-table .ssl-exact-delete').trigger('click');
        await nextTick();
        const confirm = wrapper!.find('.settings-confirm-dialog');
        expect(confirm.exists()).toBe(true);
        expect(confirm.text()).toContain('Remove the permanent exact HTTPS exception for api.example-app.com');
        await confirm.get('.eb-button-secondary').trigger('click');
        await nextTick();
        expect(mock.count('DELETE', '/api/adminconsole/ssl/exceptions/exact/exact-1')).toBe(0);
        expect(wrapper!.find('.ssl-exact-row').exists()).toBe(true);
        await wrapper!.find('.ssl-exceptions-exact-table .ssl-exact-delete').trigger('click');
        await nextTick();
        await wrapper!.find('.settings-confirm-dialog form').trigger('submit');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/ssl/exceptions/exact/exact-1')).toBe(1);
        expect(backend.state.exact.some((entry) => entry.id === 'exact-1')).toBe(false);
        expect(wrapper!.find('.ssl-exact-row').exists()).toBe(false);
        expect(wrapper!.find('.ssl-exceptions-exact-empty').text()).toBe('No permanent exact exceptions.');
        expect(wrapper!.get('.ssl-exceptions-notice').text()).toContain('Permanent exact HTTPS exception for api.example-app.com deleted.');
        const deleteAudit = backend.state.audit.find((entry) => entry.action === 'EXACT_DELETE' && entry.targetId === 'exact-1');
        expect(deleteAudit).toBeTruthy();
        await wrapper!.get('.ssl-exceptions-undo-latest').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/ssl/exceptions/undo/' + deleteAudit.id)).toBe(1);
        expect(backend.state.exact.some((entry) => entry.id === 'exact-1')).toBe(true);
        expect(wrapper!.find('.ssl-exact-row').exists()).toBe(true);
        expect(wrapper!.get('.ssl-exceptions-notice').text()).toContain('Change undone.');

        // Undo from audit row restores deleted exact via its audit id
        const undeleteRow = wrapper!.findAll('.ssl-audit-row').find((row) => row.text().includes('deleted.example'))!;
        await undeleteRow.get('.ssl-audit-undo').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/ssl/exceptions/undo/audit-undo-ready')).toBe(1);
        expect(backend.state.exact.some((entry) => entry.id === 'exact-9')).toBe(true);
        expect(wrapper!.find('.ssl-exceptions-exact-table').text()).toContain('deleted.example');

        // Conflict on undo refreshes overview and shows localized message
        backend.state.undoConflictIds.add('audit-2');
        const overviewCallsBefore = mock.count('GET', '/api/adminconsole/ssl/exceptions');
        const bankRow = wrapper!.findAll('.ssl-audit-row').find((row) => row.text().includes('Exact HTTPS exception created') && row.text().includes('api.example-app.com'))!;
        await bankRow.get('.ssl-audit-undo').trigger('click');
        await settleSettings();
        expect(wrapper!.get('.ssl-exceptions-action-error').text())
            .toContain('This change can no longer be undone because the target changed or the 24-hour window expired. The view was refreshed.');
        expect(mock.count('GET', '/api/adminconsole/ssl/exceptions')).toBeGreaterThan(overviewCallsBefore);
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(false);
    });

    it('handles loading, empty, offline, retry and audit limit states on the HTTPS exceptions page', async () => {
        const emptyBackend = makeSslBackend({ domains: [], modules: [], temp: [], exact: [], audit: [], dismissals: [] });
        await start('#!/https/exceptions', emptyBackend);
        expect(wrapper!.get('.ssl-exceptions-empty').text()).toContain('No HTTPS exceptions or test windows yet');
        expect(wrapper!.get('.ssl-exceptions-temp-empty').text()).toBe('No active temporary test exceptions.');
        expect(wrapper!.get('.ssl-exceptions-exact-empty').text()).toBe('No permanent exact exceptions.');
        expect(wrapper!.get('.ssl-exceptions-audit-empty').text()).toBe('No audit entries yet.');

        // loading state while overview is pending
        let resolveOverview!: (value: MockResponseSpec) => void;
        const pendingOverview = new Promise<MockResponseSpec>((resolve) => { resolveOverview = resolve; });
        const loadingBackend = makeSslBackend({ domains: [], modules: [], temp: [], exact: [], audit: [], dismissals: [] });
        await start('#!/https/exceptions', loadingBackend, {
            'GET /api/adminconsole/ssl/exceptions': () => pendingOverview
        });
        expect(wrapper!.get('.ssl-exceptions-loading').text()).toContain('Loading HTTPS exceptions');
        resolveOverview({
            body: {
                tempExceptions: [], exactExceptions: [],
                audit: Array.from({ length: 55 }, (_, index) => ({
                    id: 'audit-' + index,
                    action: 'DISMISS',
                    targetId: 'host-' + index + '.example',
                    host: 'host-' + index + '.example',
                    deviceIds: [],
                    createdAt: NOW_S - index,
                    actorRef: 'adminconsole',
                    before: null,
                    undone: false,
                    undoneAt: null,
                    expiresAt: NOW_S - index + 86400
                })),
                dismissals: []
            }
        });
        await settleSettings();
        expect(wrapper!.find('.ssl-exceptions-loading').exists()).toBe(false);
        expect(wrapper!.findAll('.ssl-audit-row')).toHaveLength(50);
        expect(wrapper!.find('.ssl-exceptions-audit-table').text()).toContain('host-0.example');
        expect(wrapper!.find('.ssl-exceptions-audit-table').text()).not.toContain('host-54.example');

        // offline error with retry
        const offlineBackend = makeSslBackend({ domains: [], modules: [], temp: [], exact: [], audit: [], dismissals: [] });
        let failOffline = true;
        await start('#!/https/exceptions', offlineBackend, {
            'GET /api/adminconsole/ssl/exceptions': (request: MockRequest) => {
                if (failOffline) {
                    failOffline = false;
                    return Promise.reject(new Error('network down')) as unknown as MockResponseSpec;
                }
                return offlineBackend.fallback(request)!;
            }
        });
        expect(wrapper!.get('.ssl-exceptions-load-error').text()).toContain('The eBlocker could not be reached');
        await wrapper!.get('.ssl-exceptions-load-retry').trigger('click');
        await settleSettings();
        expect(wrapper!.find('.ssl-exceptions-load-error').exists()).toBe(false);
        expect(wrapper!.find('.ssl-exceptions-empty').exists()).toBe(true);

        // countdown expiry triggers overview refresh and notice
        const expiring = {
            id: 'tmp-2', host: 'soon.example', scope: 'ALL_DEVICES', deviceIds: [],
            createdAt: NOW_S - 10, expiresAt: NOW_S + 2, state: 'ACTIVE', source: 'ADMINCONSOLE',
            createdBy: 'adminconsole', revokedAt: null, auditId: 'audit-1'
        };
        const expiryBackend = makeSslBackend({ domains: [], modules: [], temp: [expiring], exact: [], audit: [], dismissals: [] });
        const expiryMock = await start('#!/https/exceptions', expiryBackend);
        expect(wrapper!.get('.ssl-exceptions-countdown').text()).toBe('00:02');
        await vi.advanceTimersByTimeAsync(2200);
        await settleSettings();
        expect(wrapper!.get('.ssl-exceptions-notice').text()).toBe('A temporary test exception expired and was removed from the ACLs.');
        expect(wrapper!.find('.ssl-temp-row').exists()).toBe(false);
        expect(wrapper!.find('.ssl-exceptions-temp-empty').exists()).toBe(true);
        expect(expiryMock.count('GET', '/api/adminconsole/ssl/exceptions')).toBeGreaterThanOrEqual(2);
    });

    it('warns when HTTPS inspection is off and ignores a stale overview refresh on the exceptions page', async () => {
        const backend = makeSslBackend({ httpsDisabled: true });
        await start('#!/https/fails', backend);
        await chooseMenuAction('api.example-app.com', 'Test once');
        await settleSettings();
        expect(wrapper!.get('.ssl-test-warnings').text()).toContain('HTTPS inspection is disabled globally');
        expect(wrapper!.get('.ssl-test-confirm').attributes('disabled')).toBeUndefined();
        await wrapper!.find('.settings-ssl-test-dialog .eb-button-secondary').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-ssl-test-dialog').exists()).toBe(false);

        const deferred = <T,>() => {
            let resolve!: (value: T) => void;
            const promise = new Promise<T>((res) => { resolve = res; });
            return { promise, resolve };
        };
        const temp = {
            id: 'tmp-1', host: 'api.example-app.com', scope: 'ALL_DEVICES', deviceIds: [],
            createdAt: NOW_S - 60, expiresAt: NOW_S + 3600, state: 'ACTIVE', source: 'ADMINCONSOLE',
            createdBy: 'adminconsole', revokedAt: null, auditId: 'audit-1'
        };
        const overviewBackend = makeSslBackend({ domains: [], modules: [], temp: [temp], exact: [], audit: [] });
        let overviewCalls = 0;
        let staleSnapshot: MockResponseSpec | undefined;
        const stale = deferred<MockResponseSpec>();
        await start('#!/https/exceptions', overviewBackend, {
            'GET /api/adminconsole/ssl/exceptions': (request: MockRequest) => {
                overviewCalls += 1;
                const response = overviewBackend.fallback(request)!;
                if (overviewCalls === 1) {
                    return response;
                }
                if (overviewCalls === 2) {
                    staleSnapshot = response;
                    return stale.promise;
                }
                return response;
            }
        });
        expect(wrapper!.find('.ssl-temp-row').exists()).toBe(true);
        await wrapper!.get('.ssl-exceptions-refresh').trigger('click');
        await settleSettings();
        expect(overviewCalls).toBe(2);
        await wrapper!.get('.ssl-temp-revoke').trigger('click');
        await settleSettings();
        expect(overviewCalls).toBeGreaterThanOrEqual(3);
        expect(wrapper!.find('.ssl-temp-row').exists()).toBe(false);
        // stale pre-revoke overview resolves last; it must not resurrect the revoked test row
        stale.resolve(staleSnapshot!);
        await settleSettings();
        expect(wrapper!.find('.ssl-temp-row').exists()).toBe(false);
        expect(wrapper!.find('.ssl-exceptions-temp-empty').exists()).toBe(true);
    });
    it('gates all bulk legacy actions behind the subdomain warning and labels them as legacy', async () => {
        const ipEntry = {
            domain: '203.0.113.7', kind: 'IP', deviceIds: ['device:1'],
            devices: [{ id: 'device:1', name: 'Laptop', sslEnabled: true, sslRecordErrorsEnabled: true }],
            errors: ['OTHER'], rawErrors: ['some raw tls error'], occurrences: [NOW_S - 300],
            occurrenceCount: 2, firstOccurrence: NOW_S - 300, lastOccurrence: NOW_S - 300,
            windowDays: 7, existingRules: [], activeTest: null, dismissed: false
        };
        const backend = makeSslBackend({
            domains: [defaultDomainEntry(), ipEntry],
            exactWarnings: ['LEGACY_SUBDOMAIN_RULE']
        });
        const mock = await start('#!/https/fails', backend);
        const domainBar = () => wrapper!.findAll('.settings-action-bar')[1];
        await domainBar().findAll('.eb-button-flat').find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        const domainCheckboxes = wrapper!.findAll('.ssl-fails-domains-table tbody tr.ssl-domain-row input[type="checkbox"]');
        expect(domainCheckboxes).toHaveLength(2);
        await domainCheckboxes[0].setValue(true);
        await domainCheckboxes[1].setValue(true);
        await nextTick();
        const select = () => domainBar().get('select');
        const optionTexts = select().findAll('option').map((option) => option.text());
        expect(optionTexts).toContain('Add to trusted websites (legacy, includes subdomains)');
        expect(optionTexts).toContain('New trusted app (legacy, includes subdomains)');
        expect(optionTexts).toContain('Add to existing trusted app (legacy, includes subdomains)');
        expect(optionTexts.join(' ')).not.toContain('Allow HTTPS exception');

        // WHITELIST: cancel warning first -> nothing opened
        await select().setValue('WHITELIST');
        await settleSettings();
        let warning = wrapper!.find('.settings-confirm-dialog');
        expect(warning.exists()).toBe(true);
        expect(warning.text()).toContain('Trusted apps and trusted websites are legacy exceptions');
        expect(warning.text()).toContain('cover api.example-app.com, 203.0.113.7 and all subdomains');
        expect(warning.text()).toContain('Preview warnings:');
        expect(warning.text()).toContain('leading-dot');
        await warning.get('.eb-button-secondary').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-trusted-domain-dialog').exists()).toBe(false);
        expect(mock.find('POST', '/api/adminconsole/ssl/whitelist')).toHaveLength(0);

        // WHITELIST: confirm opens TrustedDomainDialog with both hosts
        await select().setValue('WHITELIST');
        await settleSettings();
        await wrapper!.find('.settings-confirm-dialog form').trigger('submit');
        await settleSettings();
        let dialog = wrapper!.find('.settings-trusted-domain-dialog');
        expect(dialog.exists()).toBe(true);
        expect((dialog.get('textarea').element as HTMLTextAreaElement).value).toBe('api.example-app.com\n203.0.113.7');
        await dialog.get('.eb-button-secondary').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-trusted-domain-dialog').exists()).toBe(false);

        // APP: warning then AddDomainToAppDialog prefilled
        await select().setValue('APP');
        await settleSettings();
        warning = wrapper!.find('.settings-confirm-dialog');
        expect(warning.exists()).toBe(true);
        await warning.get('.eb-button-secondary').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog-title').exists()).toBe(false);
        await select().setValue('APP');
        await settleSettings();
        await wrapper!.find('.settings-confirm-dialog form').trigger('submit');
        await settleSettings();
        dialog = wrapper!.find('.settings-dialog');
        expect(dialog.exists()).toBe(true);
        expect(dialog.get('.settings-dialog-title').text()).toContain('Add domains to an app');
        expect((dialog.findAll('textarea')[0].element as HTMLTextAreaElement).value).toBe('api.example-app.com\n203.0.113.7');
        await dialog.get('.eb-button-secondary').trigger('click');
        await nextTick();

        // NEW: warning then TrustedAppAddDialog prefilled
        await select().setValue('NEW');
        await settleSettings();
        warning = wrapper!.find('.settings-confirm-dialog');
        expect(warning.exists()).toBe(true);
        expect(warning.text()).toContain('cover api.example-app.com, 203.0.113.7 and all subdomains');
        await warning.get('form').trigger('submit');
        await settleSettings();
        dialog = wrapper!.find('.settings-trusted-app-dialog');
        expect(dialog.exists()).toBe(true);
        const textareas = dialog.findAll('textarea');
        expect((textareas[textareas.length - 1].element as HTMLTextAreaElement).value).toBe('api.example-app.com\n203.0.113.7');
        await dialog.get('.eb-button-secondary').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-trusted-app-dialog').exists()).toBe(false);
    });

    it('ignores a stale suggestion load that resolves after clearError invalidates it', async () => {
        const deferred = <T,>() => {
            let resolve!: (value: T) => void;
            const promise = new Promise<T>((res) => { resolve = res; });
            return { promise, resolve };
        };
        const backend = makeSslBackend();
        let errorsCalls = 0;
        let initialBody: any;
        const stale = deferred<MockResponseSpec>();
        const mock = await start('#!/https/fails', backend, {
            'GET /api/adminconsole/ssl/errors': (request: MockRequest) => {
                errorsCalls += 1;
                const response = backend.fallback(request)!;
                if (errorsCalls === 1) {
                    initialBody = clone(response.body);
                    return response;
                }
                if (errorsCalls === 2) {
                    return stale.promise;
                }
                return response;
            }
        });
        expect(wrapper!.findAll('.ssl-domain-row')).toHaveLength(1);
        await chooseMenuAction('api.example-app.com', 'Hide');
        expect(errorsCalls).toBe(2);
        await wrapper!.get('.ssl-clear-errors').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/ssl/errors')).toBe(1);
        expect(wrapper!.findAll('.ssl-domain-row')).toHaveLength(0);
        expect(wrapper!.find('.ssl-fails-apps-table').exists()).toBe(false);
        stale.resolve({ body: initialBody });
        await settleSettings();
        expect(wrapper!.findAll('.ssl-domain-row')).toHaveLength(0);
        expect(wrapper!.find('.ssl-fails-apps-table').exists()).toBe(false);
        expect(wrapper!.find('.ssl-fails-suggestions-error').exists()).toBe(false);
    });

    it('ignores stale suggestion loads after recording toggle invalidation on both off and on transitions', async () => {
        const deferred = <T,>() => {
            let resolve!: (value: T) => void;
            const promise = new Promise<T>((res) => { resolve = res; });
            return { promise, resolve };
        };
        const backend = makeSslBackend();
        let errorsCalls = 0;
        let initialBody: any;
        const stale = deferred<MockResponseSpec>();
        const mock = await start('#!/https/fails', backend, {
            'GET /api/adminconsole/ssl/errors': (request: MockRequest) => {
                errorsCalls += 1;
                const response = backend.fallback(request)!;
                if (errorsCalls === 1) {
                    initialBody = clone(response.body);
                    return response;
                }
                if (errorsCalls === 2) {
                    return stale.promise;
                }
                return response;
            }
        });
        expect(wrapper!.findAll('.ssl-domain-row')).toHaveLength(1);
        await chooseMenuAction('api.example-app.com', 'Hide');
        expect(errorsCalls).toBe(2);
        const recordingToggle = () => wrapper!.get('.settings-ssl-fails .config-frame .settings-switch-row input[type="checkbox"]');
        await recordingToggle().setValue(false);
        await settleSettings();
        await recordingToggle().setValue(true);
        await settleSettings();
        const puts = mock.find('PUT', '/api/adminconsole/ssl/errors/recording');
        expect(puts.map((put) => put.body)).toEqual([{ enabled: false }, { enabled: true }]);
        stale.resolve({ body: initialBody });
        await settleSettings();
        expect(wrapper!.findAll('.ssl-domain-row')).toHaveLength(0);
        expect(wrapper!.find('.ssl-fails-apps-table').exists()).toBe(false);
        expect(wrapper!.find('.ssl-fails-suggestions-error').exists()).toBe(false);
    });

    it('suppresses derived undo when the post-mutation overview refresh fails and targets only the newly added audit on success', async () => {
        const olderDismiss = {
            id: 'audit-old', action: 'DISMISS', targetId: 'api.example-app.com', host: 'api.example-app.com',
            deviceIds: [], createdAt: NOW_S - 100, actorRef: 'adminconsole', before: null,
            undone: false, undoneAt: null, expiresAt: NOW_S + 86000
        };
        const backend = makeSslBackend({ audit: [clone(olderDismiss)] });
        const mock = await start('#!/https/fails', backend);
        backend.state.failOnce['overview'] = { status: 500, body: { message: 'boom' } };
        await chooseMenuAction('api.example-app.com', 'Hide');
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(false);
        expect(wrapper!.find('.ssl-fails-undo-latest').exists()).toBe(false);
        expect(wrapper!.get('.ssl-fails-overview-error').text()).toContain('The server reported an error.');
        const newAudit = backend.state.audit.find((entry) => entry.id !== 'audit-old' && entry.action === 'DISMISS' && !entry.undone);
        expect(newAudit).toBeTruthy();
        expect(backend.state.audit.find((entry) => entry.id === 'audit-old').undone).toBe(false);
        expect(mock.requests.some((request) => request.method === 'POST' && request.url.includes('/ssl/exceptions/undo/'))).toBe(false);
        await wrapper!.get('.ssl-fails-overview-retry').trigger('click');
        await settleSettings();
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(false);
        expect(wrapper!.find('.ssl-fails-undo-latest').exists()).toBe(false);

        // successful refresh with older same-target history must use the newly added audit
        const backend2 = makeSslBackend({ audit: [clone(olderDismiss)] });
        const mock2 = await start('#!/https/fails', backend2);
        await chooseMenuAction('api.example-app.com', 'Hide');
        const newAudit2 = backend2.state.audit.find((entry) => entry.id !== 'audit-old' && entry.action === 'DISMISS' && !entry.undone);
        expect(newAudit2).toBeTruthy();
        await wrapper!.get('[data-undo-toast] .settings-undo-toast-action').trigger('click');
        await settleSettings();
        const undoPosts = mock2.requests.filter((request) => request.method === 'POST' && request.url.startsWith('/api/adminconsole/ssl/exceptions/undo/'));
        expect(undoPosts).toHaveLength(1);
        expect(undoPosts[0].url).toBe('/api/adminconsole/ssl/exceptions/undo/' + newAudit2.id);
        expect(backend2.state.audit.find((entry) => entry.id === 'audit-old').undone).toBe(false);
        expect(backend2.state.audit.find((entry) => entry.id === newAudit2.id).undone).toBe(true);
        expect(backend2.state.dismissals.some((entry) => entry.key === 'api.example-app.com')).toBe(false);
    });

    it('suppresses exceptions-page undo after a failed overview refresh and undoes only the newly added revoke audit', async () => {
        const temp = {
            id: 'tmp-1', host: 'api.example-app.com', scope: 'ALL_DEVICES', deviceIds: [],
            createdAt: NOW_S - 600, expiresAt: NOW_S + 3600, state: 'ACTIVE', source: 'ADMINCONSOLE',
            createdBy: 'adminconsole', revokedAt: null, auditId: 'audit-create'
        };
        const olderRevoke = {
            id: 'audit-old-revoke', action: 'TEMP_REVOKE', targetId: 'tmp-1', host: 'api.example-app.com',
            deviceIds: [], createdAt: NOW_S - 100, actorRef: 'adminconsole', before: null,
            undone: false, undoneAt: null, expiresAt: NOW_S + 86000
        };
        const auditBase = [
            { id: 'audit-create', action: 'TEMP_CREATE', targetId: 'tmp-1', host: 'api.example-app.com', deviceIds: [], createdAt: NOW_S - 600, actorRef: 'adminconsole', before: null, undone: false, undoneAt: null, expiresAt: NOW_S + 85800 },
            clone(olderRevoke)
        ];
        const backend = makeSslBackend({ domains: [], modules: [], temp: [clone(temp)], exact: [], audit: clone(auditBase) });
        const mock = await start('#!/https/exceptions', backend);
        backend.state.failOnce['overview'] = { status: 500, body: { message: 'boom' } };
        await wrapper!.get('.ssl-temp-revoke').trigger('click');
        await settleSettings();
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(false);
        expect(wrapper!.find('.ssl-exceptions-undo-latest').exists()).toBe(false);
        const newRevoke = backend.state.audit.find((entry) => entry.action === 'TEMP_REVOKE' && entry.id !== 'audit-old-revoke' && !entry.undone);
        expect(newRevoke).toBeTruthy();
        expect(backend.state.audit.find((entry) => entry.id === 'audit-old-revoke').undone).toBe(false);
        expect(mock.requests.some((request) => request.method === 'POST' && request.url.includes('/ssl/exceptions/undo/'))).toBe(false);

        const backend2 = makeSslBackend({ domains: [], modules: [], temp: [clone(temp)], exact: [], audit: clone(auditBase) });
        const mock2 = await start('#!/https/exceptions', backend2);
        await wrapper!.get('.ssl-temp-revoke').trigger('click');
        await settleSettings();
        const newRevoke2 = backend2.state.audit.find((entry) => entry.action === 'TEMP_REVOKE' && entry.id !== 'audit-old-revoke' && !entry.undone);
        expect(newRevoke2).toBeTruthy();
        await wrapper!.get('.ssl-exceptions-undo-latest').trigger('click');
        await settleSettings();
        const undoPosts = mock2.requests.filter((request) => request.method === 'POST' && request.url.startsWith('/api/adminconsole/ssl/exceptions/undo/'));
        expect(undoPosts).toHaveLength(1);
        expect(undoPosts[0].url).toBe('/api/adminconsole/ssl/exceptions/undo/' + newRevoke2.id);
        expect(backend2.state.audit.find((entry) => entry.id === 'audit-old-revoke').undone).toBe(false);
        expect(backend2.state.audit.find((entry) => entry.id === newRevoke2.id).undone).toBe(true);
        expect(backend2.state.temp[0].state).toBe('ACTIVE');
    });

    it('bounds app-trust undo to the toast lifetime and rejects a stale inverse toggle with conflict refresh', async () => {
        const backend = makeSslBackend();
        await start('#!/https/fails', backend);
        await wrapper!.get('.ssl-app-trust').trigger('click');
        await settleSettings();
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(true);
        expect(wrapper!.find('.ssl-fails-undo-latest').exists()).toBe(true);
        await vi.advanceTimersByTimeAsync(8000);
        await settleSettings();
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(false);
        expect(wrapper!.find('.ssl-fails-undo-latest').exists()).toBe(false);
        expect(backend.state.apps[0].enabled).toBe(true);

        const backend2 = makeSslBackend();
        const mock2 = await start('#!/https/fails', backend2);
        await wrapper!.get('.ssl-app-trust').trigger('click');
        await settleSettings();
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(true);
        // Simulate another admin changing the app state; inverse undo must not blindly disable it again
        backend2.state.apps[0].enabled = false;
        backend2.state.modules[0].enabled = false;
        await wrapper!.get('[data-undo-toast] .settings-undo-toast-action').trigger('click');
        await settleSettings();
        expect(wrapper!.get('.ssl-fails-action-error').text()).toContain('The app state changed in the meantime, so undo is no longer possible. The view was refreshed.');
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(false);
        expect(wrapper!.find('.ssl-fails-undo-latest').exists()).toBe(false);
        const enablePuts = mock2.find('PUT', '/api/adminconsole/trustedapps/enable');
        expect(enablePuts).toHaveLength(1);
        expect(enablePuts[0].body).toEqual({ setEnabled: 'true', id: '12' });
        expect(backend2.state.apps[0].enabled).toBe(false);
        expect(wrapper!.find('.ssl-fails-apps-table tbody tr.ssl-app-row .ssl-app-trust').exists()).toBe(true);
    });

    it('clears a prior pending undo when bulk mark-as-trusted runs', async () => {
        const backend = makeSslBackend();
        await start('#!/https/fails', backend);
        await chooseMenuAction('api.example-app.com', 'Hide');
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(true);
        expect(wrapper!.find('.ssl-fails-undo-latest').exists()).toBe(true);
        const appBar = wrapper!.findAll('.settings-action-bar')[0];
        await appBar.findAll('.eb-button-flat').find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        await wrapper!.get('input[aria-label="Example App"]').setValue(true);
        await nextTick();
        await wrapper!.get('.settings-action-bar .eb-button-primary').trigger('click');
        await settleSettings();
        expect(backend.state.apps[0].enabled).toBe(true);
        expect(wrapper!.find('[data-undo-toast]').exists()).toBe(false);
        expect(wrapper!.find('.ssl-fails-undo-latest').exists()).toBe(false);
        expect(wrapper!.find('.ssl-fails-notice').exists()).toBe(false);
        expect(backend.state.dismissals.some((entry) => entry.key === 'api.example-app.com')).toBe(true);
        expect(wrapper!.find('.settings-ssl-fails-hidden').text()).toContain('api.example-app.com');
    });

});
