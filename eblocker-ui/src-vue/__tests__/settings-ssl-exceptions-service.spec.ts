import { describe, expect, it } from 'vitest';
import { ApiError } from '../shared/api/http';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { AdminApiClient } from '../settings/services/AdminApi';
import {
    auditActionKey,
    formatRemainingTime,
    normalizeErrorCategories,
    normalizeExistingRules,
    normalizePreview,
    normalizeSslExceptionsOverview,
    normalizeSuggestionMetadata,
    previewHasDeviceNoIp,
    previewWarningText,
    reasonHintKey,
    ruleTypeKey,
    SslExceptionsService,
    sslErrorCode,
    sslExceptionErrorKey,
    toMillis
} from '../settings/services/sslExceptions';
import { createMockFetch } from './helpers';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';

function makeApi(mock: ReturnType<typeof createMockFetch>): AdminApiClient {
    return new AdminApiClient(() => 'jwt', mock.fetchFn);
}

function flattenKeys(tree: Record<string, unknown>, prefix: string = '', result: Record<string, unknown> = {}): Record<string, unknown> {
    Object.keys(tree).forEach((key) => {
        const value = tree[key];
        const path = prefix ? prefix + '.' + key : key;
        if (value !== null && typeof value === 'object' && !Array.isArray(value)) {
            flattenKeys(value as Record<string, unknown>, path, result);
        } else {
            result[path] = value;
        }
    });
    return result;
}

describe('SSL exceptions service and helpers', () => {
    it('normalizes timestamps, suggestions, rules, previews and overviews defensively', () => {
        expect(toMillis(1766000000)).toBe(1766000000000);
        expect(toMillis(1766000000.5)).toBe(1766000000500);
        expect(toMillis(1766000000000)).toBe(1766000000000);
        expect(toMillis('2026-12-31T10:00:00Z')).toBe(Date.parse('2026-12-31T10:00:00Z'));
        expect(toMillis('not-a-date')).toBeUndefined();
        expect(toMillis(undefined)).toBeUndefined();

        const metadata = normalizeSuggestionMetadata({
            deviceIds: ['device:1'],
            devices: [{ id: 'device:1', name: 'Laptop', sslEnabled: true, sslRecordErrorsEnabled: false }],
            errors: ['TLS_RESET', 'CERT_ERROR'],
            rawErrors: ['SQUID_TLS_ERR_ACCEPT+reset'],
            occurrenceCount: 12,
            totalCount: 12,
            occurrences: [1766000000, '2026-12-31T11:00:00Z'],
            firstOccurrence: 1765900000,
            lastOccurrence: 1766000000,
            windowDays: 7,
            existingRules: [
                { type: 'HTTPS_EXACT', id: 'exact-1', name: 'Exact', enabled: true, includesSubdomains: false, openTarget: { state: 'sslexceptions', id: 'exact-1', host: 'api.example-app.com' } },
                { type: 'HTTPS_APP', id: 12, name: 'Disabled', enabled: false, includesSubdomains: true },
                { type: 'DNS_CENTRAL_ALLOW', id: 7, name: 'api.example-app.com', enabled: true, includesSubdomains: false, openTarget: { state: 'centraldomainrules', id: 7, domain: 'api.example-app.com' } }
            ],
            activeTest: { id: 'tmp-7', expiresAt: 1766000600, scope: 'DEVICES', deviceIds: ['device:1'] },
            dismissed: true
        });
        expect(metadata.deviceList).toEqual([
            { id: 'device:1', name: 'Laptop', sslEnabled: true, sslRecordErrorsEnabled: false }
        ]);
        expect(metadata.errors).toEqual(['CERT_ERROR', 'TLS_RESET']);
        expect(metadata.rawErrors).toEqual(['SQUID_TLS_ERR_ACCEPT+reset']);
        expect(metadata.occurrenceCount).toBe(12);
        expect(metadata.occurrences).toEqual([1766000000000, Date.parse('2026-12-31T11:00:00Z')]);
        expect(metadata.firstOccurrence).toBe(1765900000000);
        expect(metadata.lastOccurrence).toBe(1766000000000);
        expect(metadata.windowDays).toBe(7);
        expect(metadata.existingRules).toHaveLength(2);
        expect(metadata.existingRules.map((rule) => rule.type)).toEqual(['HTTPS_EXACT', 'DNS_CENTRAL_ALLOW']);
        expect(metadata.activeTest).toMatchObject({ id: 'tmp-7', expiresAt: 1766000600000, scope: 'DEVICES', deviceIds: ['device:1'] });
        expect(metadata.dismissed).toBe(true);

        expect(normalizeErrorCategories(['RESET_ERRNO=104'], undefined)).toEqual(['TLS_RESET']);
        expect(normalizeErrorCategories(['X509_V_ERR_CERT_UNTRUSTED'], undefined)).toEqual(['CERT_ERROR']);
        expect(normalizeErrorCategories(['something else'], undefined)).toEqual(['OTHER']);
        expect(normalizeErrorCategories(['OTHER', 'CERT_ERROR'], ['raw'])).toEqual(['CERT_ERROR', 'OTHER']);
        expect(normalizeExistingRules([
            { type: 'HTTPS_EXACT', enabled: false },
            { type: 'HTTPS_EXACT', enabled: true, id: 'e1' },
            { enabled: true }
        ])).toHaveLength(1);

        const preview = normalizePreview({
            effect: 'TLS off',
            affectedDevices: [{ id: 'device:1', name: 'Laptop', sslEnabled: true, sslRecordErrorsEnabled: true }],
            warnings: ['HTTPS_INSPECTION_DISABLED', 'DEVICE_NO_IP:device:2'],
            conflicts: [{ type: 'EXISTING_TEMP', id: 'tmp-1' }, 'ignored'],
            blocked: false,
            requiresConfirmation: true
        });
        expect(preview.effect).toBe('TLS off');
        expect(preview.affectedDevices).toHaveLength(1);
        expect(preview.warnings).toEqual(['HTTPS_INSPECTION_DISABLED', 'DEVICE_NO_IP:device:2']);
        expect(preview.conflicts).toEqual([{ type: 'EXISTING_TEMP', id: 'tmp-1' }]);
        expect(preview.requiresConfirmation).toBe(true);

        const overview = normalizeSslExceptionsOverview({
            tempExceptions: [{
                id: 'tmp-1', host: 'api.example-app.com', scope: 'ALL_DEVICES', deviceIds: [],
                createdAt: 1766000000, expiresAt: '2026-12-31T12:10:00Z', state: 'ACTIVE',
                source: 'ADMINCONSOLE', createdBy: 'adminconsole', auditId: 'audit-1'
            }, { id: '', host: 'dropped' }],
            exactExceptions: [{ id: 'exact-1', host: 'api.example-app.com', label: 'Banking', enabled: true }],
            audit: [{ id: 'audit-1', action: 'TEMP_CREATE', targetId: 'tmp-1', host: 'api.example-app.com', createdAt: 1766000000, expiresAt: 1766086400 }],
            dismissals: [{ key: 'api.example-app.com', dismissedAt: 1766000000 }, { key: '' }]
        });
        expect(overview.tempExceptions).toHaveLength(1);
        expect(overview.tempExceptions[0]).toMatchObject({
            id: 'tmp-1', host: 'api.example-app.com', scope: 'ALL_DEVICES', state: 'ACTIVE',
            createdAt: 1766000000000, expiresAt: Date.parse('2026-12-31T12:10:00Z'), auditId: 'audit-1'
        });
        expect(overview.exactExceptions).toHaveLength(1);
        expect(overview.exactExceptions[0]).toMatchObject({ id: 'exact-1', host: 'api.example-app.com', label: 'Banking', enabled: true });
        expect(overview.audit).toHaveLength(1);
        expect(overview.audit[0]).toMatchObject({ id: 'audit-1', action: 'TEMP_CREATE', createdAt: 1766000000000, expiresAt: 1766086400000, undone: false });
        expect(overview.dismissals).toEqual([{ key: 'api.example-app.com', dismissedAt: 1766000000000 }]);
        expect(normalizeSslExceptionsOverview(null)).toEqual({ tempExceptions: [], exactExceptions: [], audit: [], dismissals: [] });
    });

    it('formats remaining time, rule/reason/audit labels and preview warnings', () => {
        expect(formatRemainingTime(600000)).toBe('10:00');
        expect(formatRemainingTime(61000)).toBe('01:01');
        expect(formatRemainingTime(1000)).toBe('00:01');
        expect(formatRemainingTime(0)).toBe('00:00');
        expect(formatRemainingTime(-5)).toBe('00:00');
        expect(reasonHintKey('CERT_ERROR')).toBe('ADMINCONSOLE.SSL_FAILS.REASON.CERT_ERROR');
        expect(reasonHintKey('TLS_RESET')).toBe('ADMINCONSOLE.SSL_FAILS.REASON.TLS_RESET');
        expect(reasonHintKey('OTHER')).toBe('ADMINCONSOLE.SSL_FAILS.REASON.OTHER');
        expect(ruleTypeKey('HTTPS_EXACT')).toBe('ADMINCONSOLE.SSL_FAILS.RULE.TYPE.HTTPS_EXACT');
        expect(ruleTypeKey('HTTPS_TRUSTED_WEBSITE')).toBe('ADMINCONSOLE.SSL_FAILS.RULE.TYPE.HTTPS_TRUSTED_WEBSITE');
        expect(ruleTypeKey('HTTPS_APP')).toBe('ADMINCONSOLE.SSL_FAILS.RULE.TYPE.HTTPS_APP');
        expect(ruleTypeKey('DNS_CENTRAL_ALLOW')).toBe('ADMINCONSOLE.SSL_FAILS.RULE.TYPE.DNS_CENTRAL_ALLOW');
        expect(ruleTypeKey('DNS_LOCAL_ALLOW')).toBe('ADMINCONSOLE.SSL_FAILS.RULE.TYPE.DNS_LOCAL_ALLOW');
        expect(ruleTypeKey('SOMETHING')).toBe('ADMINCONSOLE.SSL_FAILS.RULE.TYPE.UNKNOWN');
        expect(auditActionKey('TEMP_CREATE')).toBe('ADMINCONSOLE.SSL_FAILS.AUDIT.ACTION.TEMP_CREATE');
        expect(auditActionKey('RECORDING_DISABLED')).toBe('ADMINCONSOLE.SSL_FAILS.AUDIT.ACTION.RECORDING_DISABLED');
        expect(auditActionKey('WHAT')).toBe('ADMINCONSOLE.SSL_FAILS.AUDIT.ACTION.UNKNOWN');

        const i18n = createI18n(settingsMessages, 'en');
        expect(previewWarningText(i18n, 'HTTPS_INSPECTION_DISABLED')).toContain('disabled globally');
        expect(previewWarningText(i18n, 'LEGACY_SUBDOMAIN_RULE')).toContain('leading-dot');
        expect(previewWarningText(i18n, 'HTTPS_TLS_INSPECTION_UNCHANGED')).toContain('stays active');
        expect(previewWarningText(i18n, 'DEVICE_NO_IP:device:2', { 'device:2': 'Phone' })).toContain('Phone');
        expect(previewWarningText(i18n, 'DEVICE_DISABLED:device:2', { 'device:2': 'Phone' })).toContain('eBlocker is disabled');
        expect(previewWarningText(i18n, 'DEVICE_PAUSED:device:2', { 'device:2': 'Phone' })).toContain('paused');
        expect(previewWarningText(i18n, 'HTTPS_NOT_ENABLED')).toContain('URL pattern');
        expect(previewWarningText(i18n, 'MALWARE_PARENTAL_UNCHANGED')).toContain('Malware');
        expect(previewWarningText(i18n, 'CENTRAL_OVERRIDES_LOCAL')).toContain('precedence');
        expect(previewWarningText(i18n, 'UNKNOWN_WARNING')).toBe('UNKNOWN_WARNING');
        expect(previewHasDeviceNoIp(['DEVICE_NO_IP:a', 'HTTPS_INSPECTION_DISABLED', 'DEVICE_NO_IP:b'], ['a', 'b'])).toEqual(['a', 'b']);
        expect(previewHasDeviceNoIp(['DEVICE_NO_IP:a'], ['b'])).toEqual([]);
    });

    it('maps backend error codes and statuses to localized keys', () => {
        expect(sslErrorCode(new ApiError(409, 'Conflict', { message: 'UNDO_CONFLICT' }))).toBe('UNDO_CONFLICT');
        expect(sslErrorCode(new ApiError(400, 'Bad Request', 'HOST_REQUIRED'))).toBe('HOST_REQUIRED');
        expect(sslExceptionErrorKey(new ApiError(409, 'Conflict', { message: 'UNDO_CONFLICT' })))
            .toBe('ADMINCONSOLE.SSL_FAILS.ERROR.UNDO_CONFLICT');
        expect(sslExceptionErrorKey(new ApiError(409, 'Conflict', 'TEMP_EXCEPTION_LIMIT')))
            .toBe('ADMINCONSOLE.SSL_FAILS.ERROR.TEMP_LIMIT');
        expect(sslExceptionErrorKey(new ApiError(409, 'Conflict', 'TEMP_HOST_LIMIT')))
            .toBe('ADMINCONSOLE.SSL_FAILS.ERROR.TEMP_HOST_LIMIT');
        expect(sslExceptionErrorKey(new ApiError(410, 'Gone', 'TEMP_EXCEPTION_EXPIRED')))
            .toBe('ADMINCONSOLE.SSL_FAILS.ERROR.TEMP_EXPIRED');
        expect(sslExceptionErrorKey(new ApiError(404, 'Not Found', 'AUDIT_NOT_FOUND')))
            .toBe('ADMINCONSOLE.SSL_FAILS.ERROR.NOT_FOUND');
        expect(sslExceptionErrorKey(new ApiError(500, 'Error', 'SSL_EXCEPTION_ARTIFACT_FAILED')))
            .toBe('ADMINCONSOLE.SSL_FAILS.ERROR.ARTIFACT_FAILED');
        expect(sslExceptionErrorKey(new ApiError(400, 'Bad Request', 'IP_EXACT_ONLY')))
            .toBe('ADMINCONSOLE.SSL_FAILS.ERROR.IP_EXACT_ONLY');
        expect(sslExceptionErrorKey(new ApiError(400, 'Bad Request', 'DEVICE_NOT_FOUND')))
            .toBe('ADMINCONSOLE.SSL_FAILS.ERROR.DEVICE_NOT_FOUND');
        expect(sslExceptionErrorKey(new ApiError(400, 'Bad Request', 'KEY_REQUIRED')))
            .toBe('ADMINCONSOLE.SSL_FAILS.ERROR.INVALID_KEY');
        expect(sslExceptionErrorKey(new ApiError(0, 'timeout', undefined)))
            .toBe('ADMINCONSOLE.SSL_FAILS.ERROR.OFFLINE');
        expect(sslExceptionErrorKey(new ApiError(409, 'Conflict', 'SOMETHING_ELSE')))
            .toBe('ADMINCONSOLE.SSL_FAILS.ERROR.CONFLICT');
        expect(sslExceptionErrorKey(new Error('boom'), 'ADMINCONSOLE.FALLBACK')).toBe('ADMINCONSOLE.FALLBACK');
    });

    it('uses the documented exception endpoints, bodies and query encoding', async () => {
        const mock = createMockFetch({
            'GET /api/adminconsole/ssl/exceptions': {
                body: {
                    tempExceptions: [],
                    exactExceptions: [],
                    audit: [],
                    dismissals: []
                }
            },
            'POST /api/adminconsole/ssl/exceptions/preview': (request) => ({
                body: {
                    effect: 'preview ' + JSON.stringify(request.body),
                    affectedDevices: [],
                    warnings: [],
                    conflicts: [],
                    blocked: false,
                    requiresConfirmation: false
                }
            }),
            'POST /api/adminconsole/ssl/exceptions/temporary': (request) => ({
                body: {
                    exception: {
                        id: 'tmp-1',
                        host: (request.body as Record<string, any>).host,
                        scope: (request.body as Record<string, any>).deviceIds ? 'DEVICES' : 'ALL_DEVICES',
                        deviceIds: (request.body as Record<string, any>).deviceIds || [],
                        createdAt: 1766000000,
                        expiresAt: 1766000600,
                        state: 'ACTIVE',
                        auditId: 'audit-1'
                    },
                    auditId: 'audit-1',
                    effect: 'effect'
                }
            }),
            'DELETE /api/adminconsole/ssl/exceptions/temporary/tmp-1': {
                body: {
                    id: 'tmp-1', host: 'api.example-app.com', scope: 'DEVICES', deviceIds: ['device:1'],
                    createdAt: 1766000000, expiresAt: 1766000600, state: 'REVOKED', revokedAt: 1766000010
                }
            },
            'POST /api/adminconsole/ssl/exceptions/exact': (request) => ({
                body: {
                    exception: {
                        id: 'exact-1',
                        host: (request.body as Record<string, any>).host,
                        label: (request.body as Record<string, any>).label || null,
                        enabled: true,
                        auditId: 'audit-2'
                    },
                    auditId: 'audit-2'
                }
            }),
            'DELETE /api/adminconsole/ssl/exceptions/exact/exact-1': {
                body: { id: 'exact-1', host: 'api.example-app.com', label: 'Banking', enabled: true }
            },
            'POST /api/adminconsole/ssl/exceptions/undo/audit-1': {
                body: { auditId: 'audit-1', action: 'TEMP_CREATE', targetId: 'tmp-1', undone: true }
            },
            'POST /api/adminconsole/ssl/suggestions/dismiss': { status: 204, body: undefined },
            'DELETE /api/adminconsole/ssl/suggestions/dismiss?key=module%3A12': { status: 204, body: undefined }
        });
        const service = new SslExceptionsService(makeApi(mock));

        expect(await service.getOverview()).toEqual({ tempExceptions: [], exactExceptions: [], audit: [], dismissals: [] });

        await service.preview({ action: 'TEMP', host: 'api.example-app.com', deviceIds: ['device:1'], durationMinutes: 10 });
        await service.preview({ action: 'EXACT', host: 'api.example-app.com' });
        const previewCalls = mock.find('POST', '/api/adminconsole/ssl/exceptions/preview');
        expect(previewCalls[0].body).toEqual({ action: 'TEMP', host: 'api.example-app.com', deviceIds: ['device:1'], durationMinutes: 10 });
        expect(previewCalls[1].body).toEqual({ action: 'EXACT', host: 'api.example-app.com' });

        const tempAll = await service.createTemporary({ host: 'api.example-app.com', durationMinutes: 10, source: 'ADMINCONSOLE' });
        expect(tempAll.exception.scope).toBe('ALL_DEVICES');
        expect(tempAll.exception.expiresAt).toBe(1766000600000);
        expect(tempAll.auditId).toBe('audit-1');
        const tempScoped = await service.createTemporary({ host: 'api.example-app.com', deviceIds: ['device:1'], durationMinutes: 5 });
        expect(tempScoped.exception.scope).toBe('DEVICES');
        const tempCalls = mock.find('POST', '/api/adminconsole/ssl/exceptions/temporary');
        expect(tempCalls[0].body).toEqual({ host: 'api.example-app.com', durationMinutes: 10, source: 'ADMINCONSOLE' });
        expect(tempCalls[1].body).toEqual({ host: 'api.example-app.com', deviceIds: ['device:1'], durationMinutes: 5 });

        const revoked = await service.revokeTemporary('tmp-1');
        expect(revoked.state).toBe('REVOKED');
        expect(revoked.revokedAt).toBe(1766000010000);
        expect(mock.count('DELETE', '/api/adminconsole/ssl/exceptions/temporary/tmp-1')).toBe(1);

        const exact = await service.createExact({ host: 'api.example-app.com', label: '  Banking  ' });
        expect(exact.exception.label).toBe('Banking');
        expect(exact.auditId).toBe('audit-2');
        await service.createExact({ host: '203.0.113.7', label: '   ' });
        const exactCalls = mock.find('POST', '/api/adminconsole/ssl/exceptions/exact');
        expect(exactCalls[0].body).toEqual({ host: 'api.example-app.com', label: 'Banking' });
        expect(exactCalls[1].body).toEqual({ host: '203.0.113.7' });

        const deleted = await service.deleteExact('exact-1');
        expect(deleted.host).toBe('api.example-app.com');
        expect(mock.count('DELETE', '/api/adminconsole/ssl/exceptions/exact/exact-1')).toBe(1);

        const undo = await service.undo('audit-1');
        expect(undo).toEqual({ auditId: 'audit-1', action: 'TEMP_CREATE', targetId: 'tmp-1', undone: true });
        expect(mock.find('POST', '/api/adminconsole/ssl/exceptions/undo/audit-1')[0].body).toEqual({});

        await service.dismiss('module:12');
        expect(mock.find('POST', '/api/adminconsole/ssl/suggestions/dismiss')[0].body).toEqual({ key: 'module:12' });
        await service.undismiss('module:12');
        expect(mock.count('DELETE', '/api/adminconsole/ssl/suggestions/dismiss?key=module%3A12')).toBe(1);
    });

    it('keeps DE/EN parity and valid placeholders for the new locale keys', () => {
        const enKeys = Object.keys(flattenKeys(enSettings as Record<string, unknown>)).sort();
        const deKeys = Object.keys(flattenKeys(deSettings as Record<string, unknown>)).sort();
        expect(deKeys).toEqual(enKeys);
        const enFlat = flattenKeys(enSettings as Record<string, unknown>);
        const deFlat = flattenKeys(deSettings as Record<string, unknown>);
        const newKeys = Object.keys(enFlat).filter((key) =>
            key.startsWith('ADMINCONSOLE.SSL_FAILS.') ||
            key.startsWith('ADMINCONSOLE.SSL_EXCEPTIONS.') ||
            key === 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREFILL_FROM_HTTPS');
        expect(newKeys.length).toBeGreaterThan(200);
        const placeholder = /\{\{\s*([\w.-]+)\s*\}\}|\{\s*([\w.-]+)\s*[,}]/g;
        const placeholders = (value: string) => {
            const found: string[] = [];
            let match: RegExpExecArray | null;
            while ((match = placeholder.exec(value)) !== null) {
                found.push(match[1] || match[2]);
            }
            return found.sort();
        };
        newKeys.forEach((key) => {
            expect(typeof enFlat[key], key).toBe('string');
            expect(typeof deFlat[key], key).toBe('string');
            expect(placeholders(String(enFlat[key])), key).toEqual(placeholders(String(deFlat[key])));
            expect(String(enFlat[key]).trim().length, key).toBeGreaterThan(0);
            expect(String(deFlat[key]).trim().length, key).toBeGreaterThan(0);
        });
        const en = createI18n(settingsMessages, 'en');
        const de = createI18n(settingsMessages, 'de');
        expect(en.t('ADMINCONSOLE.SSL_EXCEPTIONS.LABEL')).toBe('HTTPS exceptions');
        expect(de.t('ADMINCONSOLE.SSL_EXCEPTIONS.LABEL')).toBe('HTTPS-Ausnahmen');
        expect(en.t('ADMINCONSOLE.SSL_FAILS.ACTION.ADD_DOMAINS_TO_WHITELIST')).toBe('Add to trusted websites (legacy, includes subdomains)');
        expect(de.t('ADMINCONSOLE.SSL_FAILS.ACTION.ADD_DOMAINS_TO_WHITELIST')).toBe('Zu vertrauenswürdigen Websites (bisher, inkl. Subdomains)');
        expect(en.t('ADMINCONSOLE.SSL_FAILS.ACTION.NEW_APP_DEFINITION')).toContain('legacy, includes subdomains');
        expect(de.t('ADMINCONSOLE.SSL_FAILS.ACTION.ADD_DOMAINS_EXISTING_APP')).toContain('bisher, inkl. Subdomains');
        expect(en.t('ADMINCONSOLE.SSL_FAILS.LEGACY_WARN.BULK_TEXT', { domains: 'a.example, b.example' })).toContain('cover a.example, b.example and all subdomains');
        expect(de.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.AUDIT_STATE_NOT_UNDOABLE')).toBe('Nicht widerrufbar (Aufzeichnung deaktiviert)');
        expect(en.t('ADMINCONSOLE.SSL_FAILS.ERROR.APP_UNDO_CONFLICT')).toContain('app state changed');
        const enWindowOne = en.t('ADMINCONSOLE.SSL_FAILS.FREQUENCY.WINDOW', { count: 1, days: 7, first: 'A', last: 'B' });
        const enWindowMany = en.t('ADMINCONSOLE.SSL_FAILS.FREQUENCY.WINDOW', { count: 3, days: 7, first: 'A', last: 'B' });
        const deWindowOne = de.t('ADMINCONSOLE.SSL_FAILS.FREQUENCY.WINDOW', { count: 1, days: 7, first: 'A', last: 'B' });
        const deWindowMany = de.t('ADMINCONSOLE.SSL_FAILS.FREQUENCY.WINDOW', { count: 3, days: 7, first: 'A', last: 'B' });
        expect(enWindowOne).toBe('1 failure in 7 days (first A, last B)');
        expect(enWindowMany).toBe('3 failures in 7 days (first A, last B)');
        expect(deWindowOne).toBe('1 Fehlschlag in 7 Tagen (erstmals A, zuletzt B)');
        expect(deWindowMany).toBe('3 Fehlschläge in 7 Tagen (erstmals A, zuletzt B)');
        expect(en.t('ADMINCONSOLE.SSL_FAILS.DEVICE.SSL_OFF_COUNT', { count: 1 })).toBe('HTTPS inspection off on 1 device');
        expect(en.t('ADMINCONSOLE.SSL_FAILS.DEVICE.SSL_OFF_COUNT', { count: 2 })).toBe('HTTPS inspection off on 2 devices');
        expect(de.t('ADMINCONSOLE.SSL_FAILS.DEVICE.RECORDING_OFF_COUNT', { count: 2 })).toBe('Aufzeichnung auf 2 Geräten aus');
    });
});
