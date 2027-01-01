import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { ApiError } from '../shared/api/http';
import { AdminApiClient } from '../settings/services/AdminApi';
import { DiagnosticsService, diagnosticsErrorKey, normalizeReportStatus, type DiagnosticsProfile } from '../settings/services/system';
import { FileDownloadService } from '../settings/services/FileDownloadService';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import DiagnosticsPage from '../settings/components/pages/DiagnosticsPage.vue';
import {
    countSecretSpans,
    localizeServerWarning,
    localizeWithheldReason,
    redactionLabel,
    replacementSummaryItems,
    sortRedactionKeys
} from '../settings/utils/diagnosticsReport';
import {
    createMockFetch,
    settle,
    type MockFetch,
    type MockHandler,
    type MockResponseSpec
} from './helpers';

interface Harness {
    wrapper: VueWrapper;
    mock: MockFetch;
    ctx: SettingsContext;
    notifications: NotificationStore;
    logger: { debug: ReturnType<typeof vi.fn>; info: ReturnType<typeof vi.fn>; warn: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
    confirm: ReturnType<typeof vi.fn>;
}

interface HarnessOptions {
    routes?: Record<string, MockHandler | MockResponseSpec>;
    language?: 'en' | 'de';
}

function makePreview(profile: DiagnosticsProfile = 'SHORT', overrides: Record<string, any> = {}): Record<string, any> {
    const scope = profile === 'SHORT' ? 'MINIMAL' : profile === 'SUPPORT' ? 'EXTENDED' : 'FULL';
    const anonymization = profile === 'SHORT' ? 'AGGREGATE' : profile === 'SUPPORT' ? 'PSEUDONYMIZE' : 'NONE';
    return {
        jobId: 'job-1',
        profile,
        state: 'FINISHED',
        sizeBytes: 219136,
        fileCount: 4,
        manifest: {
            schemaVersion: 1,
            reportId: 'report-abc',
            profile,
            scope,
            anonymization,
            generatedAt: '2026-12-31T10:15:00Z',
            manifestSha256: 'abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789',
            sections: [
                {
                    id: 'devices',
                    title: 'Devices',
                    entryPath: 'eblocker-diagnostics-report/devices.json',
                    bytes: 1536,
                    status: 'REDACTED',
                    redactions: { ipv4: 3, host: 2 }
                },
                {
                    id: 'status',
                    title: 'Status',
                    entryPath: 'eblocker-diagnostics-report/eblocker-status.log',
                    bytes: 4096,
                    status: 'INCLUDED'
                },
                {
                    id: 'journal',
                    title: 'Journal',
                    entryPath: 'eblocker-diagnostics-report/journal_catalog.log',
                    bytes: 0,
                    status: 'WITHHELD',
                    withheldCount: 1
                },
                {
                    id: 'summary',
                    title: 'Services',
                    entryPath: 'eblocker-diagnostics-report/services.txt',
                    bytes: 512,
                    status: 'SUMMARY'
                },
                {
                    id: 'extra',
                    title: 'Extra',
                    entryPath: 'eblocker-diagnostics-report/new-module.bin',
                    bytes: 12,
                    status: 'UNCLASSIFIED'
                }
            ],
            redactionCounts: { ipv4: 12, ipv6: 4, mac: 3, host: 7, url: 2, secrets: 1 },
            withheld: [
                {
                    entryPath: 'eblocker-diagnostics-report/journal_catalog.log',
                    reason: 'pending_redaction'
                }
            ]
        },
        snippets: [
            { id: 'overview', title: 'Report overview', content: 'eBlockerOS 4.6.14\nuptime: 3 days', truncated: false },
            { id: 'readme', title: 'README', content: 'devices: 4\nservice: active', truncated: false }
        ],
        warnings: ['Journal was withheld in this profile.'],
        ...overrides
    };
}

function blobResponse(blob: Blob, headers: Record<string, string> = {}): Response {
    return {
        ok: true,
        status: 200,
        statusText: 'OK',
        headers: new Headers(headers),
        blob: async () => blob,
        arrayBuffer: async () => new ArrayBuffer(0),
        text: async () => ''
    } as unknown as Response;
}

function mountPage(options: HarnessOptions = {}): Harness {
    const mock = createMockFetch({
        'POST /api/adminconsole/diagnostics/report': {
            status: 202,
            body: { jobId: 'job-1', profile: 'SHORT', state: 'RUNNING' }
        },
        'DELETE /api/adminconsole/diagnostics/report': { status: 204 },
        ...(options.routes || {})
    });
    const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
    const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
    const i18n = createI18n(settingsMessages, options.language || 'en');
    const notifications = new NotificationStore();
    const fileDownload = new FileDownloadService(api, logger);
    const diagnostics = new DiagnosticsService(api, logger, fileDownload);
    const confirm = vi.fn(async (_options?: Record<string, unknown>) => true as const);
    const ctx = {
        api,
        i18n,
        logger,
        notifications,
        diagnostics,
        fileDownload,
        dialogService: { confirm }
    } as unknown as SettingsContext;
    const wrapper = mount(DiagnosticsPage, {
        attachTo: document.body,
        global: {
            provide: { [settingsContextKey]: ctx }
        }
    });
    return { wrapper, mock, ctx, notifications, logger, confirm };
}

async function submitProfile(harness: Harness, profile: DiagnosticsProfile): Promise<void> {
    if (profile !== 'SHORT') {
        await harness.wrapper.get(`input[type="radio"][value="${profile}"]`).setValue();
    }
    if (profile === 'DETAIL') {
        await harness.wrapper.get('[data-testid="diag-detail-ack"]').setValue(true);
    }
    await harness.wrapper.get('[data-testid="diag-create"]').trigger('click');
    await settle();
}

const activeWrappers: VueWrapper[] = [];

describe('Diagnostics report privacy flow', () => {
    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 31, 12, 0, 0));
        Object.defineProperty(window.URL, 'createObjectURL', {
            value: vi.fn(() => 'blob:diagnostics'),
            configurable: true,
            writable: true
        });
        Object.defineProperty(window.URL, 'revokeObjectURL', {
            value: vi.fn(),
            configurable: true,
            writable: true
        });
        document.body.innerHTML = '';
    });

    afterEach(() => {
        activeWrappers.splice(0).forEach((wrapper) => {
            try {
                wrapper.unmount();
            } catch (error) {
                // Wrapper was already unmounted by the test.
            }
        });
        vi.clearAllTimers();
        vi.useRealTimers();
        vi.restoreAllMocks();
        document.body.innerHTML = '';
        localStorage.clear();
        sessionStorage.clear();
    });

    function mountTracked(options: HarnessOptions = {}): Harness {
        const harness = mountPage(options);
        activeWrappers.push(harness.wrapper);
        return harness;
    }

    it('defaults to SHORT on every visit, shows all profile cards and generates nothing before an explicit click', () => {
        const harness = mountTracked();
        const { wrapper, mock } = harness;

        expect(mock.requests).toHaveLength(0);
        expect(wrapper.find('fieldset.diag-profile-options').exists()).toBe(true);
        expect(wrapper.get('fieldset.diag-profile-options legend').text()).toBe('Choose report profile');
        const radios = wrapper.findAll('input[type="radio"][name="diagnostics-profile"]');
        expect(radios).toHaveLength(3);
        expect(radios.map((radio) => (radio.element as HTMLInputElement).value)).toEqual(['SHORT', 'SUPPORT', 'DETAIL']);
        expect((wrapper.get('input[type="radio"][value="SHORT"]').element as HTMLInputElement).checked).toBe(true);
        expect((wrapper.get('input[type="radio"][value="SUPPORT"]').element as HTMLInputElement).checked).toBe(false);
        expect((wrapper.get('input[type="radio"][value="DETAIL"]').element as HTMLInputElement).checked).toBe(false);

        const cards = wrapper.findAll('.diag-profile-card');
        expect(cards).toHaveLength(3);
        expect(cards[0].text()).toContain('Short report');
        expect(cards[0].text()).toContain('Default');
        expect(cards[0].text()).toContain('Included');
        expect(cards[0].text()).toContain('Not included');
        expect(cards[0].text()).toContain('README, manifest and the two non-personal files network-packet-info.log and netty-pool.txt');
        expect(cards[0].text()).toContain('Only aggregate summaries: counts for devices, firewall rules, custom-list findings, events and logs');
        expect(cards[0].text()).not.toMatch(/Version, uptime|DNS.*tasks/i);
        expect(cards[1].text()).toContain('Support');
        expect(cards[1].text()).toContain('README, manifest, the non-personal files network-packet-info.log and netty-pool.txt');
        expect(cards[1].text()).toContain('Consistent replacement tokens (device-1, host-1, net-1-host-1, ...) and curated log excerpts of at most 500 lines per file');
        expect(cards[1].text()).toContain('sections that fail verification are withheld fail-closed');
        expect(cards[2].text()).toContain('Local detail analysis');
        expect(cards[2].text()).toContain('All raw data collected by the diagnostics script');

        const createButton = wrapper.get('[data-testid="diag-create"]');
        expect(createButton.text()).toBe('Create report');
        expect(createButton.attributes('disabled')).toBeUndefined();
        expect(wrapper.find('[data-testid="diag-detail-ack"]').exists()).toBe(false);
        expect(wrapper.find('.diag-detail-warning').exists()).toBe(false);
        expect(wrapper.find('[data-testid="diag-download"]').exists()).toBe(false);
        expect(wrapper.find('.eb-spinner').exists()).toBe(false);
        expect(localStorage.length).toBe(0);
        expect(sessionStorage.length).toBe(0);

        vi.advanceTimersByTime(10000);
        expect(mock.requests).toHaveLength(0);
    });

    it('shows the DETAIL warning, gates submission on the acknowledgement and resets it when switching profiles', async () => {
        const harness = mountTracked();
        const { wrapper, mock } = harness;

        await wrapper.get('input[type="radio"][value="DETAIL"]').setValue();
        await settle(5);
        const warning = wrapper.get('.diag-detail-warning');
        expect(warning.attributes('role')).toBe('alert');
        expect(warning.text()).toContain('Raw data warning');
        expect(warning.text()).toContain('Credentials and keys are removed even in the detail analysis');
        const ack = wrapper.get('[data-testid="diag-detail-ack"]');
        expect((ack.element as HTMLInputElement).checked).toBe(false);
        expect(wrapper.text()).toContain('I understand that the detail analysis contains raw data');
        const button = wrapper.get('[data-testid="diag-create"]');
        expect(button.text()).toBe('Create detail analysis');
        expect(button.attributes('disabled')).toBeDefined();
        await button.trigger('click');
        await settle();
        expect(mock.count('POST', '/api/adminconsole/diagnostics/report')).toBe(0);

        await ack.setValue(true);
        await settle(5);
        expect(wrapper.get('[data-testid="diag-create"]').attributes('disabled')).toBeUndefined();

        await wrapper.get('input[type="radio"][value="SUPPORT"]').setValue();
        await settle(5);
        expect(wrapper.find('.diag-detail-warning').exists()).toBe(false);
        expect(wrapper.find('[data-testid="diag-detail-ack"]').exists()).toBe(false);
        expect(wrapper.get('[data-testid="diag-create"]').text()).toBe('Create report');
        expect(wrapper.get('[data-testid="diag-create"]').attributes('disabled')).toBeUndefined();

        await wrapper.get('input[type="radio"][value="DETAIL"]').setValue();
        await settle(5);
        expect((wrapper.get('[data-testid="diag-detail-ack"]').element as HTMLInputElement).checked).toBe(false);
        expect(wrapper.get('[data-testid="diag-create"]').attributes('disabled')).toBeDefined();
    });

    it('posts the selected profile, shows generation progress and cancels via DELETE', async () => {
        const harness = mountTracked({
            routes: {
                'POST /api/adminconsole/diagnostics/report': {
                    status: 202,
                    body: { jobId: 'job-detail', profile: 'DETAIL', state: 'RUNNING' }
                },
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-detail', profile: 'DETAIL', state: 'RUNNING' }
                }
            }
        });
        const { wrapper, mock } = harness;

        await submitProfile(harness, 'DETAIL');
        expect(mock.count('POST', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(mock.find('POST', '/api/adminconsole/diagnostics/report')[0].body).toEqual({ profile: 'DETAIL' });
        expect(mock.find('POST', '/api/adminconsole/diagnostics/report')[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        const status = wrapper.get('.diag-generating-step [role="status"]');
        expect(status.text()).toContain('Generating diagnostics report (Local detail analysis)');
        expect(wrapper.find('.diag-generating-step .eb-spinner').exists()).toBe(true);
        expect(wrapper.find('[data-testid="diag-download"]').exists()).toBe(false);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-detail')).toBe(0);

        await wrapper.get('[data-testid="diag-cancel"]').trigger('click');
        await settle();
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(mock.find('DELETE', '/api/adminconsole/diagnostics/report')[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(wrapper.find('input[type="radio"][value="SHORT"]').exists()).toBe(true);
        expect((wrapper.get('input[type="radio"][value="SHORT"]').element as HTMLInputElement).checked).toBe(true);
        expect(wrapper.find('.diag-generating-step').exists()).toBe(false);
        expect(wrapper.find('[data-testid="diag-create"]').text()).toBe('Create report');

        await vi.advanceTimersByTimeAsync(5000);
        await settle();
        expect(mock.count('GET', '/api/adminconsole/diagnostics/report')).toBe(0);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-detail')).toBe(0);
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
    });

    it('polls status until FINISHED, fetches the preview, focuses the heading and never auto-downloads', async () => {
        let polls = 0;
        const harness = mountTracked({
            routes: {
                'POST /api/adminconsole/diagnostics/report': {
                    status: 202,
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'RUNNING' }
                },
                'GET /api/adminconsole/diagnostics/report': () => {
                    polls++;
                    return {
                        body: {
                            jobId: 'job-1',
                            profile: 'SHORT',
                            state: polls < 3 ? 'RUNNING' : 'FINISHED'
                        }
                    };
                },
                'GET /api/adminconsole/diagnostics/preview': { body: makePreview('SHORT') },
                'GET /api/adminconsole/diagnostics/download?jobId=job-1': () => blobResponse(
                    new Blob(['zip'], { type: 'application/zip' }),
                    { 'Content-Type': 'application/zip', 'Content-Disposition': 'attachment; filename="diagnostics-report.zip"' }
                )
            }
        });
        const { wrapper, mock } = harness;

        await submitProfile(harness, 'SHORT');
        expect(wrapper.find('.diag-generating-step').exists()).toBe(true);

        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(polls).toBe(1);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/preview')).toBe(0);
        expect(wrapper.find('.diag-generating-step').exists()).toBe(true);

        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(polls).toBe(2);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/preview')).toBe(0);

        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(polls).toBe(3);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/preview')).toBe(1);
        const heading = wrapper.get('[data-testid="diag-preview-heading"]');
        expect(heading.text()).toBe('Preview: Short report');
        expect(heading.attributes('tabindex')).toBe('-1');
        expect(document.activeElement).toBe(heading.element);
        expect(wrapper.find('.diag-generating-step').exists()).toBe(false);
        expect(wrapper.find('.diag-preview-step').exists()).toBe(true);

        await vi.advanceTimersByTimeAsync(30000);
        await settle();
        expect(polls).toBe(3);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-1')).toBe(0);
        expect(window.URL.createObjectURL).not.toHaveBeenCalled();
    });

    it('renders the preview metadata, redaction summary, file table, snippets and warnings as plain text', async () => {
        const clipboardWrite = vi.fn(async () => undefined);
        Object.defineProperty(navigator, 'clipboard', {
            value: { writeText: clipboardWrite },
            configurable: true
        });
        const preview = makePreview('SUPPORT', {
            snippets: [
                { id: 'status', title: 'Status header', content: 'eBlockerOS 4.6.14\nuptime: 3 days', truncated: false },
                { id: 'readme', title: '', content: '<img src=x onerror="window.__xss=1">\ndevices: 4', truncated: true },
                { label: 'Legacy snippet', text: 'legacy text' }
            ]
        });
        const harness = mountTracked({
            routes: {
                'POST /api/adminconsole/diagnostics/report': {
                    status: 202,
                    body: { jobId: 'job-1', profile: 'SUPPORT', state: 'RUNNING' }
                },
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SUPPORT', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': { body: preview }
            }
        });
        const { wrapper } = harness;

        await submitProfile(harness, 'SUPPORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();

        expect(wrapper.get('[data-testid="diag-preview-heading"]').text()).toBe('Preview: Support');
        const metaText = wrapper.get('.diag-preview-meta').text();
        expect(metaText).toContain('Profile');
        expect(metaText).toContain('Support');
        expect(metaText).toContain('Scope');
        expect(metaText).toContain('Extended');
        expect(metaText).toContain('Archive size');
        expect(metaText).toContain('214 KB');
        expect(metaText).toContain('Files in archive');
        expect(metaText).toContain('4 files');
        expect(metaText).not.toContain('5 files');
        expect(metaText).toContain('2026');
        expect(wrapper.get('.diag-sha').text()).toBe('abcdef0123456789…');
        expect(wrapper.get('.diag-sha').attributes('title')).toBe(preview.manifest.manifestSha256);

        await wrapper.get('[data-testid="diag-copy-sha"]').trigger('click');
        await settle();
        expect(clipboardWrite).toHaveBeenCalledWith(preview.manifest.manifestSha256);
        expect(wrapper.get('[data-testid="diag-copy-sha"]').text()).toBe('Copied');
        await vi.advanceTimersByTimeAsync(2000);
        await settle();
        expect(wrapper.get('[data-testid="diag-copy-sha"]').text()).toBe('Copy SHA-256');

        const summary = wrapper.get('[data-testid="diag-redaction-summary"]').text();
        expect(summary).toContain('12 IPv4, 4 IPv6, 3 MACs, 7 Hostnames, 2 URLs');
        expect(summary).toContain('1 entries withheld');
        expect(summary).toContain('1 secrets found / excluded');

        expect(wrapper.get('#diag-files-title').text()).toBe('Report sections (5, incl. withheld)');
        const table = wrapper.get('table.diag-file-table');
        expect(table.get('caption').text()).toBe('Report sections incl. withheld entries (5 entries)');
        const headers = table.findAll('thead th');
        expect(headers).toHaveLength(5);
        expect(headers.every((header) => header.attributes('scope') === 'col')).toBe(true);
        expect(headers.map((header) => header.text())).toEqual([
            'Entry path', 'Size', 'Status', 'Redactions', 'Withheld reason'
        ]);
        const rows = table.findAll('tbody tr');
        expect(rows).toHaveLength(5);
        expect(rows[0].text()).toContain('eblocker-diagnostics-report/devices.json');
        expect(rows[0].text()).toContain('1.5 KB');
        expect(rows[0].text()).toContain('Redacted');
        expect(rows[0].text()).toContain('IPv4: 3, Hostnames: 2');
        expect(rows[1].text()).toContain('Included');
        expect(rows[2].text()).toContain('Withheld');
        expect(rows[2].text()).toContain('Automatic redaction pending (withheld)');
        expect(rows[2].text()).not.toContain('journal content');
        expect(rows[3].text()).toContain('Summary');
        expect(rows[4].text()).toContain('Unclassified');
        expect(rows.map((row) => row.attributes('data-status'))).toEqual([
            'REDACTED', 'INCLUDED', 'WITHHELD', 'SUMMARY', 'UNCLASSIFIED'
        ]);

        const snippets = wrapper.findAll('.diag-snippet pre');
        expect(snippets).toHaveLength(3);
        expect(snippets[0].attributes('aria-label')).toBe('Status header');
        expect(snippets[0].text()).toBe('eBlockerOS 4.6.14\nuptime: 3 days');
        expect(snippets[1].attributes('aria-label')).toBe('Preview snippet 2');
        expect(snippets[1].text()).toBe('<img src=x onerror="window.__xss=1">\ndevices: 4');
        expect(snippets[2].attributes('aria-label')).toBe('Legacy snippet');
        expect(snippets[2].text()).toBe('legacy text');
        expect(wrapper.findAll('.diag-snippet img')).toHaveLength(0);
        expect((window as any).__xss).toBeUndefined();

        expect(wrapper.get('.diag-warnings').text()).toContain('Journal was withheld in this profile.');
        expect(wrapper.find('.diag-preview-step .diag-detail-warning').exists()).toBe(false);
        expect(wrapper.find('[data-testid="diag-download"]').text()).toBe('Download ZIP');
        expect(wrapper.find('[data-testid="diag-cancel"]').text()).toBe('Cancel');
        expect(harness.mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-1')).toBe(0);
    });

    it('shows the raw-data warning and secret-excluded span count for DETAIL previews', async () => {
        const detailPreview = makePreview('DETAIL', {
            manifest: {
                ...makePreview('DETAIL').manifest,
                redactionCounts: { ipv4: 0, secrets: 9 }
            }
        });
        const harness = mountTracked({
            routes: {
                'POST /api/adminconsole/diagnostics/report': {
                    status: 202,
                    body: { jobId: 'job-1', profile: 'DETAIL', state: 'RUNNING' }
                },
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'DETAIL', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': { body: detailPreview }
            }
        });
        const { wrapper } = harness;

        await submitProfile(harness, 'DETAIL');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();

        expect(wrapper.get('[data-testid="diag-preview-heading"]').text()).toBe('Preview: Local detail analysis');
        const alert = wrapper.get('.diag-preview-step .diag-detail-warning');
        expect(alert.attributes('role')).toBe('alert');
        expect(alert.text()).toContain('Raw data warning');
        expect(alert.text()).toContain('9 secret spans excluded');
        expect(wrapper.get('[data-testid="diag-redaction-summary"]').text()).toContain('No identifiers replaced');
        expect(wrapper.get('[data-testid="diag-redaction-summary"]').text()).toContain('9 secrets found / excluded');
    });

    it('downloads only after explicit confirmation, uses the jobId, deletes state locally and allows restart', async () => {
        const downloadedNames: string[] = [];
        const anchorClick = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
            downloadedNames.push(this.download);
        });
        let resolveConfirm: ((value: true) => void) | undefined;
        let rejectConfirm: ((reason?: unknown) => void) | undefined;
        const confirm = vi.fn((_options?: Record<string, unknown>) => new Promise<true>((resolve, reject) => {
            resolveConfirm = resolve;
            rejectConfirm = reject;
        }));
        const harness = mountTracked({
            routes: {
                'POST /api/adminconsole/diagnostics/report': {
                    status: 202,
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'RUNNING' }
                },
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': { body: makePreview('SHORT') },
                'GET /api/adminconsole/diagnostics/download?jobId=job-1': () => blobResponse(
                    new Blob(['zip-bytes'], { type: 'application/zip' }),
                    {
                        'Content-Type': 'application/zip',
                        'Content-Disposition': 'attachment; filename="eblocker-diagnostics-report.zip"'
                    }
                )
            }
        });
        const { wrapper, mock, ctx } = harness;
        (ctx.dialogService as any).confirm = confirm;
        const fileDownloadSpy = vi.spyOn(ctx.fileDownload, 'download');

        await submitProfile(harness, 'SHORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.find('[data-testid="diag-preview-heading"]').exists()).toBe(true);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-1')).toBe(0);

        // Clicking Download only opens the confirmation; nothing is fetched before confirmation.
        await wrapper.get('[data-testid="diag-download"]').trigger('click');
        await settle();
        expect(confirm).toHaveBeenCalledTimes(1);
        expect(confirm.mock.calls[0][0]).toMatchObject({
            titleKey: 'ADMINCONSOLE.REPORT.PREVIEW.DOWNLOAD_CONFIRM_TITLE',
            textKey: 'ADMINCONSOLE.REPORT.PREVIEW.DOWNLOAD_CONFIRM_TEXT',
            okKey: 'ADMINCONSOLE.REPORT.PREVIEW.DOWNLOAD_CONFIRM_OK',
            cancelKey: 'ADMINCONSOLE.REPORT.ACTION.CANCEL'
        });
        expect(mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-1')).toBe(0);
        expect(wrapper.get('[data-testid="diag-download"]').attributes('disabled')).toBeDefined();

        // Dismissing the confirmation keeps the preview and downloads nothing.
        rejectConfirm!('cancel');
        await settle();
        expect(mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-1')).toBe(0);
        expect(wrapper.find('[data-testid="diag-preview-heading"]').exists()).toBe(true);
        expect(wrapper.get('[data-testid="diag-download"]').attributes('disabled')).toBeUndefined();

        // Confirming downloads exactly once with the jobId and Authorization header.
        await wrapper.get('[data-testid="diag-download"]').trigger('click');
        await settle();
        resolveConfirm!(true);
        await settle();
        const downloadRequests = mock.find('GET', '/api/adminconsole/diagnostics/download?jobId=job-1');
        expect(downloadRequests).toHaveLength(1);
        expect(downloadRequests[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(downloadRequests[0].url).toContain('jobId=job-1');
        expect(downloadRequests[0].url).not.toContain('admin-jwt');
        expect(mock.find('GET', '/api/adminconsole/diagnostics/download').length).toBe(0);
        expect(fileDownloadSpy).toHaveBeenCalledWith(
            '/api/adminconsole/diagnostics/download?jobId=job-1',
            'eblocker-diagnostics-report.zip',
            { timeoutMs: 120000 }
        );
        expect(anchorClick).toHaveBeenCalledTimes(1);
        expect(downloadedNames).toEqual(['eblocker-diagnostics-report.zip']);
        expect(wrapper.find('.diag-done-step').exists()).toBe(true);
        expect(wrapper.find('.diag-done-step').text()).toContain('Report downloaded');
        const doneHeading = wrapper.get('.diag-done-step h3');
        expect(doneHeading.attributes('tabindex')).toBe('-1');
        expect(document.activeElement).toBe(doneHeading.element);
        expect(wrapper.find('.diag-preview-step').exists()).toBe(false);
        expect(wrapper.find('[data-testid="diag-download"]').exists()).toBe(false);

        await vi.advanceTimersByTimeAsync(10000);
        await settle();
        expect(mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-1')).toBe(1);
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(0);

        await wrapper.get('[data-testid="diag-restart"]').trigger('click');
        await settle();
        expect((wrapper.get('input[type="radio"][value="SHORT"]').element as HTMLInputElement).checked).toBe(true);
        expect(wrapper.find('[data-testid="diag-create"]').text()).toBe('Create report');
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(0);
    });

    it('cancels from the preview via DELETE, discards preview data and resets to SHORT', async () => {
        const harness = mountTracked({
            routes: {
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': { body: makePreview('SHORT') }
            }
        });
        const { wrapper, mock } = harness;
        await submitProfile(harness, 'SHORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.find('.diag-preview-step').exists()).toBe(true);

        await wrapper.get('.diag-preview-step [data-testid="diag-cancel"]').trigger('click');
        await settle();
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(wrapper.find('.diag-preview-step').exists()).toBe(false);
        expect(wrapper.find('.diag-done-step').exists()).toBe(false);
        expect((wrapper.get('input[type="radio"][value="SHORT"]').element as HTMLInputElement).checked).toBe(true);
        expect(wrapper.get('[data-testid="diag-create"]').attributes('disabled')).toBeUndefined();

        wrapper.unmount();
        await settle();
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
        await vi.advanceTimersByTimeAsync(5000);
        await settle();
        expect(mock.count('GET', '/api/adminconsole/diagnostics/report')).toBe(1);
    });

    it('sends DELETE when leaving the page during generation or preview, but not on the profile step', async () => {
        const generating = mountTracked({
            routes: {
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'RUNNING' }
                }
            }
        });
        await submitProfile(generating, 'SHORT');
        expect(generating.wrapper.find('.diag-generating-step').exists()).toBe(true);
        generating.wrapper.unmount();
        await settle();
        expect(generating.mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
        await vi.advanceTimersByTimeAsync(5000);
        await settle();
        expect(generating.mock.count('GET', '/api/adminconsole/diagnostics/report')).toBe(0);

        const previewing = mountTracked({
            routes: {
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': { body: makePreview('SHORT') }
            }
        });
        await submitProfile(previewing, 'SHORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(previewing.wrapper.find('.diag-preview-step').exists()).toBe(true);
        previewing.wrapper.unmount();
        await settle();
        expect(previewing.mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);

        const profileStep = mountTracked();
        expect(profileStep.wrapper.find('.diag-profile-step').exists()).toBe(true);
        profileStep.wrapper.unmount();
        await settle();
        expect(profileStep.mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(0);
    });

    it('cleans up a job created after the page was left while the start request was in flight', async () => {
        let resolvePost: ((value: MockResponseSpec) => void) | undefined;
        const postPromise = new Promise<MockResponseSpec>((resolve) => {
            resolvePost = resolve;
        });
        const harness = mountTracked({
            routes: {
                'POST /api/adminconsole/diagnostics/report': () => postPromise
            }
        });
        await harness.wrapper.get('[data-testid="diag-create"]').trigger('click');
        await settle();
        expect(harness.wrapper.find('.diag-generating-step').exists()).toBe(true);
        harness.wrapper.unmount();
        await settle();
        expect(harness.mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);

        resolvePost!({ status: 202, body: { jobId: 'late-job', profile: 'SHORT', state: 'RUNNING' } });
        await settle();
        expect(harness.mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(2);
        await vi.advanceTimersByTimeAsync(5000);
        await settle();
        expect(harness.mock.count('GET', '/api/adminconsole/diagnostics/report')).toBe(0);
    });

    it('handles a 409 conflict on start and allows retrying without cancelling unrelated jobs', async () => {
        const harness = mountTracked({
            routes: {
                'POST /api/adminconsole/diagnostics/report': {
                    status: 409,
                    body: { error: 'report already running' }
                }
            }
        });
        const { wrapper, mock, notifications } = harness;
        await submitProfile(harness, 'SHORT');
        expect(wrapper.find('.diag-error-step').exists()).toBe(true);
        const alert = wrapper.get('.diag-error-box');
        expect(alert.attributes('role')).toBe('alert');
        expect(alert.text()).toContain('A report is already being generated');
        expect(notifications.items.some((item) => item.messageKey === 'ADMINCONSOLE.REPORT.ERROR.CONFLICT')).toBe(true);
        expect(wrapper.get('[data-testid="diag-restart"]').text()).toBe('Create again');
        expect(wrapper.find('[data-testid="diag-download"]').exists()).toBe(false);

        await wrapper.get('[data-testid="diag-restart"]').trigger('click');
        await settle();
        expect(wrapper.find('.diag-profile-step').exists()).toBe(true);
        expect(wrapper.find('.diag-error-step').exists()).toBe(false);
        expect((wrapper.get('input[type="radio"][value="SHORT"]').element as HTMLInputElement).checked).toBe(true);
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(0);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-1')).toBe(0);
    });

    it('surfaces FAILED status with localized server error details and cancels the job on restart', async () => {
        const harness = mountTracked({
            routes: {
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'FAILED', error: 'generation_failed' }
                }
            }
        });
        const { wrapper, mock } = harness;
        await submitProfile(harness, 'SHORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.find('.diag-error-step').exists()).toBe(true);
        expect(wrapper.get('.diag-error-box').text()).toContain('The report could not be generated.');
        expect(wrapper.get('.diag-error-box').text()).toContain('The server could not complete the report generation.');
        expect(wrapper.get('.diag-error-box').text()).not.toContain('generation_failed');

        await wrapper.get('[data-testid="diag-restart"]').trigger('click');
        await settle();
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(wrapper.find('.diag-profile-step').exists()).toBe(true);
        expect((wrapper.get('input[type="radio"][value="SHORT"]').element as HTMLInputElement).checked).toBe(true);
    });

    it('keeps unknown server error details as safe plain-text fallback', async () => {
        const harness = mountTracked({
            routes: {
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'FAILED', error: 'collect script failed' }
                }
            }
        });
        const { wrapper } = harness;
        await submitProfile(harness, 'SHORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.get('.diag-error-box').text()).toContain('collect script failed');
    });

    it('cancels the backend job on timeout, disables retry until DELETE settles and then allows restart', async () => {
        let resolveDelete: ((value: MockResponseSpec) => void) | undefined;
        const deletePromise = new Promise<MockResponseSpec>((resolve) => {
            resolveDelete = resolve;
        });
        const harness = mountTracked({
            routes: {
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'RUNNING' }
                },
                'DELETE /api/adminconsole/diagnostics/report': () => deletePromise
            }
        });
        const { wrapper, mock, notifications } = harness;
        await submitProfile(harness, 'SHORT');
        await vi.advanceTimersByTimeAsync(180000);
        await settle();

        expect(wrapper.find('.diag-error-step').exists()).toBe(true);
        expect(wrapper.get('.diag-error-box').text()).toContain('Generating the report took too long. The job is being cancelled.');
        expect(notifications.items.some((item) => item.messageKey === 'ADMINCONSOLE.REPORT.ERROR.TIMEOUT')).toBe(true);
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
        const statusCalls = mock.count('GET', '/api/adminconsole/diagnostics/report');
        expect(statusCalls).toBeGreaterThan(0);

        // Retry stays disabled while the timeout cancellation is still in flight.
        expect(wrapper.get('[data-testid="diag-restart"]').attributes('disabled')).toBeDefined();
        await wrapper.get('[data-testid="diag-restart"]').trigger('click');
        await settle();
        expect(wrapper.find('.diag-error-step').exists()).toBe(true);
        expect(mock.count('POST', '/api/adminconsole/diagnostics/report')).toBe(1);

        resolveDelete!({ status: 204 });
        await settle();
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(wrapper.get('[data-testid="diag-restart"]').attributes('disabled')).toBeUndefined();
        expect(wrapper.get('.diag-error-box').text()).toContain('The job is being cancelled.');

        await vi.advanceTimersByTimeAsync(10000);
        await settle();
        expect(mock.count('GET', '/api/adminconsole/diagnostics/report')).toBe(statusCalls);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-1')).toBe(0);

        await wrapper.get('[data-testid="diag-restart"]').trigger('click');
        await settle();
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(mock.count('POST', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(wrapper.find('.diag-profile-step').exists()).toBe(true);
        expect(wrapper.get('[data-testid="diag-create"]').attributes('disabled')).toBeUndefined();
    });

    it('surfaces a failed timeout cancellation and retries cancellation on restart', async () => {
        const harness = mountTracked({
            routes: {
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'RUNNING' }
                },
                'DELETE /api/adminconsole/diagnostics/report': { status: 500, body: 'failed' }
            }
        });
        const { wrapper, mock, notifications } = harness;
        await submitProfile(harness, 'SHORT');
        await vi.advanceTimersByTimeAsync(180000);
        await settle();
        expect(wrapper.find('.diag-error-step').exists()).toBe(true);
        expect(wrapper.get('.diag-error-box').text()).toContain('the running job could not be cancelled. Please try again.');
        expect(notifications.items.some((item) => item.messageKey === 'ADMINCONSOLE.REPORT.ERROR.CANCEL_FAILED')).toBe(true);
        expect(wrapper.get('[data-testid="diag-restart"]').attributes('disabled')).toBeUndefined();

        await wrapper.get('[data-testid="diag-restart"]').trigger('click');
        await settle();
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(2);
        expect(wrapper.find('.diag-profile-step').exists()).toBe(true);
        expect(wrapper.get('[data-testid="diag-create"]').attributes('disabled')).toBeUndefined();
    });

    it('handles a 409 not-ready preview error with an accurate message and retry action', async () => {
        const harness = mountTracked({
            routes: {
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': {
                    status: 409,
                    body: { error: 'diagnostics.report.notAvailable' }
                }
            }
        });
        const { wrapper, mock, notifications } = harness;
        await submitProfile(harness, 'SHORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.find('.diag-preview-step').exists()).toBe(false);
        expect(wrapper.find('.diag-error-step').exists()).toBe(true);
        expect(wrapper.get('.diag-error-box').text()).toContain('not ready or no longer available');
        expect(wrapper.get('.diag-error-box').text()).not.toContain('diagnostics.report.notAvailable');
        expect(notifications.items.some((item) => item.messageKey === 'ADMINCONSOLE.REPORT.ERROR.NOT_AVAILABLE')).toBe(true);
        expect(wrapper.get('[data-testid="diag-restart"]').text()).toBe('Create again');
        expect(mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-1')).toBe(0);

        await wrapper.get('[data-testid="diag-restart"]').trigger('click');
        await settle();
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(wrapper.find('.diag-profile-step').exists()).toBe(true);
    });

    it('keeps the 404 preview not-found behavior for expired or consumed reports', async () => {
        const harness = mountTracked({
            routes: {
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': {
                    status: 404,
                    body: { error: 'diagnostics.report.artifactUnavailable' }
                }
            }
        });
        const { wrapper, notifications } = harness;
        await submitProfile(harness, 'SHORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.find('.diag-error-step').exists()).toBe(true);
        expect(wrapper.get('.diag-error-box').text()).toContain('The report is no longer available');
        expect(notifications.items.some((item) => item.messageKey === 'ADMINCONSOLE.REPORT.ERROR.NOT_FOUND')).toBe(true);
    });

    it('handles a 409 download error without triggering a browser save and allows recreating', async () => {
        const anchorClick = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
        const harness = mountTracked({
            routes: {
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': { body: makePreview('SHORT') },
                'GET /api/adminconsole/diagnostics/download?jobId=job-1': {
                    status: 409,
                    body: { error: 'diagnostics.report.notAvailable' }
                }
            }
        });
        const { wrapper, mock, notifications } = harness;
        await submitProfile(harness, 'SHORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        await wrapper.get('[data-testid="diag-download"]').trigger('click');
        await settle();
        expect(harness.confirm).toHaveBeenCalledTimes(1);
        expect(wrapper.find('.diag-error-step').exists()).toBe(true);
        expect(wrapper.get('.diag-error-box').text()).toContain('not ready or no longer available');
        expect(notifications.items.some((item) => item.messageKey === 'ADMINCONSOLE.REPORT.ERROR.NOT_AVAILABLE')).toBe(true);
        expect(anchorClick).not.toHaveBeenCalled();
        expect(window.URL.createObjectURL).not.toHaveBeenCalled();
        expect(wrapper.find('.diag-preview-step').exists()).toBe(false);

        await wrapper.get('[data-testid="diag-restart"]').trigger('click');
        await settle();
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(wrapper.find('.diag-profile-step').exists()).toBe(true);
        expect((wrapper.get('input[type="radio"][value="SHORT"]').element as HTMLInputElement).checked).toBe(true);
    });

    it('waits for DELETE before enabling a new report and never lets a slow DELETE cancel the new job', async () => {
        let resolveDelete: ((value: MockResponseSpec) => void) | undefined;
        const deletePromise = new Promise<MockResponseSpec>((resolve) => {
            resolveDelete = resolve;
        });
        let startCount = 0;
        const harness = mountTracked({
            routes: {
                'POST /api/adminconsole/diagnostics/report': () => {
                    startCount++;
                    return {
                        status: 202,
                        body: { jobId: 'job-' + startCount, profile: 'SHORT', state: 'RUNNING' }
                    };
                },
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': { body: makePreview('SHORT') },
                'DELETE /api/adminconsole/diagnostics/report': () => deletePromise
            }
        });
        const { wrapper, mock } = harness;
        await submitProfile(harness, 'SHORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.find('.diag-preview-step').exists()).toBe(true);
        expect(startCount).toBe(1);

        await wrapper.get('.diag-preview-step [data-testid="diag-cancel"]').trigger('click');
        await settle();
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(wrapper.find('.diag-cancelling-status').text()).toContain('Cancelling the previous report');
        const createButton = wrapper.get('[data-testid="diag-create"]');
        expect(createButton.attributes('disabled')).toBeDefined();
        expect(wrapper.get('input[type="radio"][value="SHORT"]').attributes('disabled')).toBeDefined();
        expect(wrapper.get('input[type="radio"][value="SUPPORT"]').attributes('disabled')).toBeDefined();

        // No new POST may start while DELETE is still in flight.
        await createButton.trigger('click');
        await settle();
        expect(startCount).toBe(1);
        expect(mock.count('POST', '/api/adminconsole/diagnostics/report')).toBe(1);

        resolveDelete!({ status: 204 });
        await settle();
        expect(wrapper.find('.diag-cancelling-status').exists()).toBe(false);
        expect(wrapper.get('[data-testid="diag-create"]').attributes('disabled')).toBeUndefined();
        expect(wrapper.get('input[type="radio"][value="SHORT"]').attributes('disabled')).toBeUndefined();

        // The new report starts only after DELETE finished, so the slow DELETE cannot cancel it.
        await wrapper.get('[data-testid="diag-create"]').trigger('click');
        await settle();
        expect(startCount).toBe(2);
        const posts = mock.requests
            .map((request, index) => ({ request, index }))
            .filter((entry) => entry.request.method === 'POST' && entry.request.url === '/api/adminconsole/diagnostics/report');
        const deletes = mock.requests
            .map((request, index) => ({ request, index }))
            .filter((entry) => entry.request.method === 'DELETE' && entry.request.url === '/api/adminconsole/diagnostics/report');
        expect(posts).toHaveLength(2);
        expect(deletes).toHaveLength(1);
        expect(deletes[0].index).toBeLessThan(posts[1].index);
        expect(wrapper.find('.diag-generating-step').exists()).toBe(true);
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
    });

    it('serializes retry from an error state with a slow DELETE cleanup', async () => {
        let resolveDelete: ((value: MockResponseSpec) => void) | undefined;
        const deletePromise = new Promise<MockResponseSpec>((resolve) => {
            resolveDelete = resolve;
        });
        let startCount = 0;
        const harness = mountTracked({
            routes: {
                'POST /api/adminconsole/diagnostics/report': () => {
                    startCount++;
                    return {
                        status: 202,
                        body: { jobId: 'job-' + startCount, profile: 'SHORT', state: 'RUNNING' }
                    };
                },
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SHORT', state: 'FAILED', error: 'generation_failed' }
                },
                'DELETE /api/adminconsole/diagnostics/report': () => deletePromise
            }
        });
        const { wrapper, mock } = harness;
        await submitProfile(harness, 'SHORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(wrapper.find('.diag-error-step').exists()).toBe(true);

        await wrapper.get('[data-testid="diag-restart"]').trigger('click');
        await settle();
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(wrapper.find('.diag-profile-step').exists()).toBe(true);
        expect(wrapper.find('.diag-cancelling-status').exists()).toBe(true);
        expect(wrapper.get('[data-testid="diag-create"]').attributes('disabled')).toBeDefined();
        await wrapper.get('[data-testid="diag-create"]').trigger('click');
        await settle();
        expect(startCount).toBe(1);

        resolveDelete!({ status: 204 });
        await settle();
        expect(wrapper.get('[data-testid="diag-create"]').attributes('disabled')).toBeUndefined();
        await wrapper.get('[data-testid="diag-create"]').trigger('click');
        await settle();
        expect(startCount).toBe(2);
    });

    it('localizes known backend warnings, snippet titles and redaction classes in German', async () => {
        const preview = makePreview('DETAIL', {
            manifest: {
                ...makePreview('DETAIL').manifest,
                redactionCounts: { ipv4: 1, file: 2, resolver: 3, secrets: 1 }
            },
            snippets: [
                { id: 'overview', title: 'Report overview', content: 'Profile: DETAIL', truncated: false },
                { id: 'manifest', title: 'Manifest excerpt', content: 'x', truncated: false },
                { id: 'sections', title: 'Section status', content: 'x', truncated: false },
                { id: 'summary', title: 'Summary excerpt (devices.json)', content: 'x', truncated: false }
            ],
            warnings: [
                'DETAIL profile contains raw local diagnostic data. Keep this archive local and do not upload it. Secrets are removed by SecretGuard in every profile.',
                'This build withholds 3 section(s) whose automatic redaction or summarization is pending (fail-closed). See manifest withheld entries.',
                'Withheld entries: 4 (pending_redaction=3, unclassified=0, key_material=1, withheld=0).',
                'Unclassified entries included in DETAIL: 2. Review manifest.json before sharing.',
                'SecretGuard: 5 secret span(s) excluded.',
                'SUPPORT replaces identifiers with consistent tokens and includes curated log excerpts of at most 500 lines per file. Free-text redaction is heuristic; review manifest.json before sharing.',
                'Post-redaction verification failed for 2 section(s); they were withheld fail-closed.',
                'Unknown server warning stays verbatim.'
            ]
        });
        const harness = mountTracked({
            language: 'de',
            routes: {
                'POST /api/adminconsole/diagnostics/report': {
                    status: 202,
                    body: { jobId: 'job-1', profile: 'DETAIL', state: 'RUNNING' }
                },
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'DETAIL', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': { body: preview }
            }
        });
        const { wrapper } = harness;
        await submitProfile(harness, 'DETAIL');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();

        expect(wrapper.get('[data-testid="diag-redaction-summary"]').text()).toContain('1 IPv4, 3 Resolver, 2 Dateien');
        const labels = wrapper.findAll('.diag-snippet pre').map((pre) => pre.attributes('aria-label'));
        expect(labels).toEqual([
            'Berichtsübersicht',
            'Manifest-Auszug',
            'Abschnittsstatus',
            'Zusammenfassungsauszug (devices.json)'
        ]);
        const warnings = wrapper.get('.diag-warnings').text();
        expect(warnings).toContain('Die Detailanalyse enthält rohe lokale Diagnosedaten');
        expect(warnings).toContain('werden 3 Abschnitte zurückgehalten');
        expect(warnings).toContain('Zurückgehaltene Einträge: 4 (pending_redaction=3, unclassified=0, key_material=1, withheld=0).');
        expect(warnings).toContain('Nicht klassifizierte Einträge in der Detailanalyse enthalten: 2');
        expect(warnings).toContain('SecretGuard: 5 Secret-Fundstellen entfernt.');
        expect(warnings).toContain('SUPPORT ersetzt identifizierende Werte durch konsistente Tokens');
        expect(warnings).toContain('Die Prüfung nach der Redaktion ist für 2 Abschnitte fehlgeschlagen; sie wurden fail-closed zurückgehalten.');
        expect(warnings).toContain('Unknown server warning stays verbatim.');
        expect(warnings).not.toContain('DETAIL profile contains raw local diagnostic data');
        expect(warnings).not.toContain('SecretGuard: 5 secret span(s) excluded.');
        expect(warnings).not.toContain('Abschnitt(e)');
        expect(warnings).not.toContain('Secret-Fundstelle(n)');
        expect(warnings).not.toContain('Free-text redaction is heuristic');
        expect(warnings).not.toContain('Post-redaction verification failed');
    });

    it('uses German labels and terminology', async () => {
        const harness = mountTracked({ language: 'de' });
        const { wrapper } = harness;
        expect(wrapper.get('[data-testid="diag-create"]').text()).toBe('Bericht erstellen');
        const cards = wrapper.findAll('.diag-profile-card');
        expect(cards[0].text()).toContain('Kurzbericht');
        expect(cards[0].text()).toContain('Standard');
        expect(cards[0].text()).toContain('Enthalten');
        expect(cards[0].text()).toContain('Nicht enthalten');
        expect(cards[1].text()).toContain('Support');
        expect(cards[2].text()).toContain('Lokale Detailanalyse');

        await wrapper.get('input[type="radio"][value="DETAIL"]').setValue();
        await settle(5);
        expect(wrapper.get('.diag-detail-warning').attributes('role')).toBe('alert');
        expect(wrapper.get('.diag-detail-warning').text()).toContain('Rohdaten');
        expect(wrapper.text()).toContain('Ich verstehe, dass die Detailanalyse Rohdaten enthält');
        expect(wrapper.get('[data-testid="diag-create"]').text()).toBe('Detailanalyse erstellen');
        expect(wrapper.get('[data-testid="diag-create"]').attributes('disabled')).toBeDefined();
        await wrapper.get('[data-testid="diag-detail-ack"]').setValue(true);
        await settle(5);
        expect(wrapper.get('[data-testid="diag-create"]').attributes('disabled')).toBeUndefined();
    });

    it('renders manifest schema v2 sections and verification_failed withholding (accepting optional curation fields) without rendering withheld content', async () => {
        const preview = makePreview('SUPPORT', {
            manifest: {
                ...makePreview('SUPPORT').manifest,
                schemaVersion: 2,
                sections: [
                    {
                        id: 'journal',
                        title: 'Journal',
                        entryPath: 'eblocker-diagnostics-report/journal_catalog.log',
                        bytes: 4096,
                        status: 'REDACTED',
                        redactions: { ipv4: 2, host: 1 },
                        originalLines: 10000,
                        includedLines: 500,
                        lineLimit: 500,
                        curation: 'tail+severity'
                    },
                    {
                        id: 'devices',
                        title: 'Devices',
                        entryPath: 'eblocker-diagnostics-report/devices.json',
                        bytes: 0,
                        status: 'WITHHELD',
                        withheldCount: 1,
                        content: 'WITHHELD-RAW-CONTENT-MUST-NOT-RENDER'
                    }
                ],
                redactionCounts: {
                    url: 1, ipv6: 2, ipv4: 3, net: 4, mac: 5, bssid: 6, email: 7, host: 8,
                    device: 9, user: 10, ssid: 11, serial: 12, devid: 13, client: 14,
                    gateway: 15, dns: 16, resolver: 17, list: 18, file: 19, fields_dropped: 20,
                    gw: 21, ip: 22, ip6: 23, mystery_class: 24, zero_class: 0, secrets: 25,
                    secret_total: 5
                },
                withheld: [
                    { sectionId: 'devices', reason: 'verification_failed' },
                    { sectionId: 'orphan', reason: 'future_unknown_reason' }
                ]
            }
        });
        const harness = mountTracked({
            routes: {
                'POST /api/adminconsole/diagnostics/report': {
                    status: 202,
                    body: { jobId: 'job-1', profile: 'SUPPORT', state: 'RUNNING' }
                },
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SUPPORT', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': { body: preview }
            }
        });
        const { wrapper } = harness;
        await submitProfile(harness, 'SUPPORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();

        const summary = wrapper.get('[data-testid="diag-redaction-summary"]').text();
        expect(summary).toContain('3 IPv4, 22 IPv4, 2 IPv6, 23 IPv6, 4 Networks, 5 MACs, 6 BSSIDs, 8 Hostnames, '
            + '9 Devices, 10 Users, 7 E-mail addresses, 11 SSIDs, 14 Clients, 15 Gateways, 21 Gateways, '
            + '16 DNS servers, 17 Resolvers, 1 URLs, 12 Serial numbers, 13 Device IDs, 18 Lists, 19 Files, '
            + '20 Unknown fields dropped, 24 mystery_class');
        expect(summary).not.toContain('zero_class');
        expect(summary).toContain('2 entries withheld');
        expect(summary).toContain('30 secrets found / excluded');

        const table = wrapper.get('table.diag-file-table');
        const rows = table.findAll('tbody tr');
        expect(rows).toHaveLength(3);
        expect(rows[0].text()).toContain('journal_catalog.log');
        expect(rows[0].text()).toContain('4 KB');
        expect(rows[0].text()).toContain('IPv4: 2, Hostnames: 1');
        expect(rows[1].text()).toContain('devices.json');
        expect(rows[1].text()).toContain('Verification failed (withheld fail-closed)');
        expect(rows[2].text()).toContain('orphan');
        expect(rows[2].text()).toContain('future_unknown_reason');
        expect(wrapper.text()).not.toContain('WITHHELD-RAW-CONTENT-MUST-NOT-RENDER');
        expect(wrapper.text()).not.toContain('tail+severity');
        expect(wrapper.text()).not.toContain('10000');

        const scroll = wrapper.get('.diag-table-scroll');
        expect(scroll.attributes('tabindex')).toBe('0');
        expect(scroll.attributes('role')).toBe('region');
        expect(scroll.attributes('aria-label')).toBe('Scrollable report sections table (3 entries)');
    });

    it('localizes SUPPORT hostname warnings and count-aware table labels in EN and DE with escaped unknown fallback', async () => {
        const hostnameMissing = 'SUPPORT could not determine the local OS hostname (/etc/hostname or /proc/sys/kernel/hostname); bare hostname redaction may be incomplete.';
        const shortHostnameMissing = 'SUPPORT could not determine the short hostname label; bare short-hostname redaction may be incomplete.';
        const unknown = '<img src=x onerror="window.__xss=2"> Future warning';
        const sectionA = {
            id: 'journal',
            title: 'Journal',
            entryPath: 'eblocker-diagnostics-report/journal_catalog.log',
            bytes: 4096,
            status: 'REDACTED',
            redactions: { ipv4: 2, host: 1 }
        };
        const sectionB = {
            id: 'status',
            title: 'Status',
            entryPath: 'eblocker-diagnostics-report/eblocker-status.log',
            bytes: 2048,
            status: 'INCLUDED'
        };
        const previewWithSections = (sections: any[]) => makePreview('SUPPORT', {
            manifest: {
                ...makePreview('SUPPORT').manifest,
                schemaVersion: 2,
                sections,
                withheld: []
            },
            warnings: [hostnameMissing, shortHostnameMissing, unknown]
        });
        const mountPreview = async (language: 'en' | 'de', sections: any[]) => {
            const harness = mountTracked({
                language,
                routes: {
                    'POST /api/adminconsole/diagnostics/report': {
                        status: 202,
                        body: { jobId: 'job-1', profile: 'SUPPORT', state: 'RUNNING' }
                    },
                    'GET /api/adminconsole/diagnostics/report': {
                        body: { jobId: 'job-1', profile: 'SUPPORT', state: 'FINISHED' }
                    },
                    'GET /api/adminconsole/diagnostics/preview': { body: previewWithSections(sections) }
                }
            });
            await submitProfile(harness, 'SUPPORT');
            await vi.advanceTimersByTimeAsync(1000);
            await settle();
            return harness;
        };

        const enOne = await mountPreview('en', [sectionA]);
        expect(enOne.wrapper.get('.diag-table-scroll').attributes('aria-label'))
            .toBe('Scrollable report sections table (1 entry)');
        expect(enOne.wrapper.findAll('.diag-warnings li').map((li) => li.text())).toEqual([
            hostnameMissing,
            shortHostnameMissing,
            unknown
        ]);
        expect(enOne.wrapper.findAll('.diag-warnings img')).toHaveLength(0);
        expect((window as any).__xss).toBeUndefined();

        const enMany = await mountPreview('en', [sectionA, sectionB]);
        expect(enMany.wrapper.get('.diag-table-scroll').attributes('aria-label'))
            .toBe('Scrollable report sections table (2 entries)');

        const deOne = await mountPreview('de', [sectionA]);
        expect(deOne.wrapper.get('.diag-table-scroll').attributes('aria-label'))
            .toBe('Scrollbare Tabelle der Berichtsabschnitte (1 Eintrag)');
        expect(deOne.wrapper.findAll('.diag-warnings li').map((li) => li.text())).toEqual([
            'SUPPORT konnte den lokalen Betriebssystem-Hostnamen (/etc/hostname oder /proc/sys/kernel/hostname) nicht ermitteln; die Redaktion des bloßen Hostnamens ist möglicherweise unvollständig.',
            'SUPPORT konnte das kurze Hostnamen-Label nicht ermitteln; die Redaktion des bloßen Kurz-Hostnamens ist möglicherweise unvollständig.',
            unknown
        ]);
        expect(deOne.wrapper.findAll('.diag-warnings img')).toHaveLength(0);
        expect((window as any).__xss).toBeUndefined();

        const deMany = await mountPreview('de', [sectionA, sectionB]);
        expect(deMany.wrapper.get('.diag-table-scroll').attributes('aria-label'))
            .toBe('Scrollbare Tabelle der Berichtsabschnitte (2 Einträge)');
    });

    it('renders new warning sentences as localized escaped plain text and keeps unknown warnings verbatim', async () => {
        const xssWarning = '<img src=x onerror="window.__xss=1"> Unexpected warning';
        const preview = makePreview('SUPPORT', {
            warnings: [
                'SUPPORT replaces identifiers with consistent tokens and includes curated log excerpts of at most 500 lines per file. Free-text redaction is heuristic; review manifest.json before sharing.',
                'Post-redaction verification failed for 1 section(s); they were withheld fail-closed.',
                'Unclassified entries included in DETAIL: 1. Review manifest.json before sharing.',
                'SecretGuard: 1 secret span(s) excluded.',
                'Withheld entries: 1 (pending_redaction=1, unclassified=0, key_material=0, withheld=0).',
                xssWarning
            ]
        });
        const harness = mountTracked({
            routes: {
                'POST /api/adminconsole/diagnostics/report': {
                    status: 202,
                    body: { jobId: 'job-1', profile: 'SUPPORT', state: 'RUNNING' }
                },
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SUPPORT', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': { body: preview }
            }
        });
        const { wrapper } = harness;
        await submitProfile(harness, 'SUPPORT');
        await vi.advanceTimersByTimeAsync(1000);
        await settle();

        const items = wrapper.findAll('.diag-warnings li').map((li) => li.text());
        expect(items).toEqual([
            'SUPPORT replaces identifiers with consistent tokens and includes curated log excerpts of at most 500 lines per file. Free-text redaction is heuristic; review manifest.json before sharing.',
            'Post-redaction verification failed for 1 section; it was withheld fail-closed.',
            'Unclassified entry included in DETAIL: 1. Review manifest.json before sharing.',
            'SecretGuard: 1 secret span excluded.',
            'Withheld entry: 1 (pending_redaction=1, unclassified=0, key_material=0, withheld=0).',
            xssWarning
        ]);
        expect(wrapper.findAll('.diag-warnings img')).toHaveLength(0);
        expect((window as any).__xss).toBeUndefined();
    });

    it('maps API errors to localized keys', () => {
        expect(diagnosticsErrorKey({ status: 400 })).toBe('ADMINCONSOLE.REPORT.ERROR.UNKNOWN');
        expect(diagnosticsErrorKey(new ApiError(0, 'timeout', undefined))).toBe('ADMINCONSOLE.REPORT.ERROR.TIMEOUT');
        expect(diagnosticsErrorKey(new ApiError(500, 'Internal Server Error', null), 'FALLBACK')).toBe('FALLBACK');
        const cases: Array<[number, string, string]> = [
            [400, 'Bad Request', 'ADMINCONSOLE.REPORT.ERROR.INVALID'],
            [401, 'Unauthorized', 'ADMINCONSOLE.REPORT.ERROR.UNAUTHORIZED'],
            [404, 'Not Found', 'ADMINCONSOLE.REPORT.ERROR.NOT_FOUND'],
            [409, 'Conflict', 'ADMINCONSOLE.REPORT.ERROR.CONFLICT'],
            [503, 'Service Unavailable', 'ADMINCONSOLE.REPORT.ERROR.UNAVAILABLE']
        ];
        cases.forEach(([status, statusText, expected]) => {
            expect(diagnosticsErrorKey(new ApiError(status, statusText, null))).toBe(expected);
        });
        expect(normalizeReportStatus('FINISHED')).toEqual({ state: 'FINISHED' });
        expect(normalizeReportStatus({ jobId: 'job-1', profile: 'SHORT', state: 'RUNNING' })).toMatchObject({
            jobId: 'job-1',
            profile: 'SHORT',
            state: 'RUNNING'
        });
    });
});


describe('Diagnostics report P2/P3 formatting helpers', () => {
    const en = createI18n(settingsMessages, 'en');
    const de = createI18n(settingsMessages, 'de');

    it('orders and localizes every backend redaction counter class and falls back for unknown keys', () => {
        const counts: Record<string, unknown> = {
            fields_dropped: 30, file: 29, list: 28, devid: 27, serial: 26, url: 25, resolver: 24,
            dns: 23, gateway: 22, client: 21, ssid: 20, email: 19, user: 18, device: 17, host: 16,
            bssid: 15, mac: 14, net: 13, ipv6: 12, ipv4: 11, secrets: 31, other_secret_count: 4,
            mysteryB: 41, mysteryA: 42, zero: 0, negative: -1, text: 'nope', notANumber: null
        };
        const items = replacementSummaryItems(counts, en);
        expect(items.map((item) => item.key)).toEqual([
            'ipv4', 'ipv6', 'net', 'mac', 'bssid', 'host', 'device', 'user', 'email', 'ssid',
            'client', 'gateway', 'dns', 'resolver', 'url', 'serial', 'devid', 'list', 'file',
            'fields_dropped', 'mysteryA', 'mysteryB'
        ]);
        expect(items.map((item) => item.label)).toEqual([
            'IPv4', 'IPv6', 'Networks', 'MACs', 'BSSIDs', 'Hostnames', 'Devices', 'Users',
            'E-mail addresses', 'SSIDs', 'Clients', 'Gateways', 'DNS servers', 'Resolvers', 'URLs',
            'Serial numbers', 'Device IDs', 'Lists', 'Files', 'Unknown fields dropped',
            'mysteryA', 'mysteryB'
        ]);
        expect(countSecretSpans(counts)).toBe(35);
        expect(countSecretSpans(undefined)).toBe(0);
        expect(replacementSummaryItems(undefined, en)).toEqual([]);

        expect(redactionLabel('gw', en)).toBe('Gateways');
        expect(redactionLabel('ip', en)).toBe('IPv4');
        expect(redactionLabel('ip6', en)).toBe('IPv6');
        expect(redactionLabel('network', en)).toBe('Networks');
        expect(redactionLabel('list', de)).toBe('Listen');
        expect(redactionLabel('mystery_class', de)).toBe('mystery_class');
        expect(sortRedactionKeys(['zzz', 'list', 'ipv6', 'aaa', 'ipv4'])).toEqual([
            'ipv4', 'ipv6', 'list', 'aaa', 'zzz'
        ]);
    });

    it('localizes all backend warning sentences in EN and DE with singular/plural forms and verbatim fallback', () => {
        const detailRaw = 'DETAIL profile contains raw local diagnostic data. Keep this archive local and do not upload it. Secrets are removed by SecretGuard in every profile.';
        const supportInfo = 'SUPPORT replaces identifiers with consistent tokens and includes curated log excerpts of at most 500 lines per file. Free-text redaction is heuristic; review manifest.json before sharing.';
        const hostnameMissing = 'SUPPORT could not determine the local OS hostname (/etc/hostname or /proc/sys/kernel/hostname); bare hostname redaction may be incomplete.';
        const shortHostnameMissing = 'SUPPORT could not determine the short hostname label; bare short-hostname redaction may be incomplete.';
        const pendingOne = 'This build withholds 1 section(s) whose automatic redaction or summarization is pending (fail-closed). See manifest withheld entries.';
        const pendingMany = 'This build withholds 3 section(s) whose automatic redaction or summarization is pending (fail-closed). See manifest withheld entries.';
        const verificationOne = 'Post-redaction verification failed for 1 section(s); they were withheld fail-closed.';
        const verificationMany = 'Post-redaction verification failed for 2 section(s); they were withheld fail-closed.';
        const withheldOne = 'Withheld entries: 1 (pending_redaction=1, unclassified=0, key_material=0, withheld=0).';
        const withheldMany = 'Withheld entries: 4 (pending_redaction=3, unclassified=0, key_material=1, withheld=0).';
        const unclassifiedOne = 'Unclassified entries included in DETAIL: 1. Review manifest.json before sharing.';
        const unclassifiedMany = 'Unclassified entries included in DETAIL: 2. Review manifest.json before sharing.';
        const secretsOne = 'SecretGuard: 1 secret span(s) excluded.';
        const secretsMany = 'SecretGuard: 5 secret span(s) excluded.';

        expect(localizeServerWarning(detailRaw, en)).toBe(en.t('ADMINCONSOLE.REPORT.SERVER_WARNING.DETAIL_RAW'));
        expect(localizeServerWarning(supportInfo, en)).toBe(en.t('ADMINCONSOLE.REPORT.SERVER_WARNING.SUPPORT_INFO'));
        expect(localizeServerWarning(hostnameMissing, en)).toBe(en.t('ADMINCONSOLE.REPORT.SERVER_WARNING.SUPPORT_HOSTNAME_MISSING'));
        expect(localizeServerWarning(hostnameMissing, en)).toBe(hostnameMissing);
        expect(localizeServerWarning(shortHostnameMissing, en)).toBe(en.t('ADMINCONSOLE.REPORT.SERVER_WARNING.SUPPORT_SHORT_HOSTNAME_MISSING'));
        expect(localizeServerWarning(shortHostnameMissing, en)).toBe(shortHostnameMissing);
        expect(localizeServerWarning(pendingOne, en)).toBe('This build withholds 1 section whose automatic redaction or summarization is pending (fail-closed). See manifest withheld entries.');
        expect(localizeServerWarning(pendingMany, en)).toBe('This build withholds 3 sections whose automatic redaction or summarization is pending (fail-closed). See manifest withheld entries.');
        expect(localizeServerWarning(verificationOne, en)).toBe('Post-redaction verification failed for 1 section; it was withheld fail-closed.');
        expect(localizeServerWarning(verificationMany, en)).toBe('Post-redaction verification failed for 2 sections; they were withheld fail-closed.');
        expect(localizeServerWarning(withheldOne, en)).toBe('Withheld entry: 1 (pending_redaction=1, unclassified=0, key_material=0, withheld=0).');
        expect(localizeServerWarning(withheldMany, en)).toBe('Withheld entries: 4 (pending_redaction=3, unclassified=0, key_material=1, withheld=0).');
        expect(localizeServerWarning(unclassifiedOne, en)).toBe('Unclassified entry included in DETAIL: 1. Review manifest.json before sharing.');
        expect(localizeServerWarning(unclassifiedMany, en)).toBe('Unclassified entries included in DETAIL: 2. Review manifest.json before sharing.');
        expect(localizeServerWarning(secretsOne, en)).toBe('SecretGuard: 1 secret span excluded.');
        expect(localizeServerWarning(secretsMany, en)).toBe('SecretGuard: 5 secret spans excluded.');

        expect(localizeServerWarning(detailRaw, de)).toContain('Die Detailanalyse enthält rohe lokale Diagnosedaten');
        expect(localizeServerWarning(supportInfo, de)).toContain('SUPPORT ersetzt identifizierende Werte durch konsistente Tokens');
        expect(localizeServerWarning(hostnameMissing, de)).toBe('SUPPORT konnte den lokalen Betriebssystem-Hostnamen (/etc/hostname oder /proc/sys/kernel/hostname) nicht ermitteln; die Redaktion des bloßen Hostnamens ist möglicherweise unvollständig.');
        expect(localizeServerWarning(shortHostnameMissing, de)).toBe('SUPPORT konnte das kurze Hostnamen-Label nicht ermitteln; die Redaktion des bloßen Kurz-Hostnamens ist möglicherweise unvollständig.');
        expect(localizeServerWarning(pendingOne, de)).toBe('In diesem Stand wird 1 Abschnitt zurückgehalten, dessen automatische Redaktion oder Zusammenfassung aussteht (fail-closed). Siehe zurückgehaltene Einträge im Manifest.');
        expect(localizeServerWarning(pendingMany, de)).toBe('In diesem Stand werden 3 Abschnitte zurückgehalten, deren automatische Redaktion oder Zusammenfassung aussteht (fail-closed). Siehe zurückgehaltene Einträge im Manifest.');
        expect(localizeServerWarning(verificationOne, de)).toBe('Die Prüfung nach der Redaktion ist für 1 Abschnitt fehlgeschlagen; er wurde fail-closed zurückgehalten.');
        expect(localizeServerWarning(verificationMany, de)).toBe('Die Prüfung nach der Redaktion ist für 2 Abschnitte fehlgeschlagen; sie wurden fail-closed zurückgehalten.');
        expect(localizeServerWarning(withheldOne, de)).toBe('Zurückgehaltener Eintrag: 1 (pending_redaction=1, unclassified=0, key_material=0, withheld=0).');
        expect(localizeServerWarning(withheldMany, de)).toBe('Zurückgehaltene Einträge: 4 (pending_redaction=3, unclassified=0, key_material=1, withheld=0).');
        expect(localizeServerWarning(unclassifiedOne, de)).toBe('Nicht klassifizierter Eintrag in der Detailanalyse enthalten: 1. Prüfe manifest.json vor der Weitergabe.');
        expect(localizeServerWarning(unclassifiedMany, de)).toBe('Nicht klassifizierte Einträge in der Detailanalyse enthalten: 2. Prüfe manifest.json vor der Weitergabe.');
        expect(localizeServerWarning(secretsOne, de)).toBe('SecretGuard: 1 Secret-Fundstelle entfernt.');
        expect(localizeServerWarning(secretsMany, de)).toBe('SecretGuard: 5 Secret-Fundstellen entfernt.');

        expect(localizeServerWarning('  SecretGuard:   2   secret span(s) excluded.  ', en)).toBe('SecretGuard: 2 secret spans excluded.');
        expect(localizeServerWarning('SecretGuard: 2 secret spans excluded.', en)).toBe('SecretGuard: 2 secret spans excluded.');
        expect(localizeServerWarning('  SUPPORT could not determine the local OS hostname (/etc/hostname or   /proc/sys/kernel/hostname); bare hostname redaction may be incomplete.  ', en)).toBe(hostnameMissing);
        expect(localizeServerWarning('Post-redaction verification failed for 2 sections; they were withheld fail-closed.', en)).toBe('Post-redaction verification failed for 2 sections; they were withheld fail-closed.');
        const unknown = 'Brand new backend warning <img src=x onerror="alert(1)">: 7 things';
        expect(localizeServerWarning(unknown, en)).toBe(unknown);
        expect(localizeServerWarning(unknown, de)).toBe(unknown);
        expect(localizeServerWarning('SUPPORT could not determine the local OS hostname', en)).toBe('SUPPORT could not determine the local OS hostname');
        expect(localizeServerWarning('constructor', en)).toBe('constructor');
        expect(localizeServerWarning(undefined, en)).toBe('');
    });

    it('formats the table scroll label count-aware for one vs multiple entries in EN and DE', () => {
        expect(en.t('ADMINCONSOLE.REPORT.PREVIEW.TABLE_SCROLL_ARIA', { count: 1 })).toBe('Scrollable report sections table (1 entry)');
        expect(en.t('ADMINCONSOLE.REPORT.PREVIEW.TABLE_SCROLL_ARIA', { count: 3 })).toBe('Scrollable report sections table (3 entries)');
        expect(de.t('ADMINCONSOLE.REPORT.PREVIEW.TABLE_SCROLL_ARIA', { count: 1 })).toBe('Scrollbare Tabelle der Berichtsabschnitte (1 Eintrag)');
        expect(de.t('ADMINCONSOLE.REPORT.PREVIEW.TABLE_SCROLL_ARIA', { count: 3 })).toBe('Scrollbare Tabelle der Berichtsabschnitte (3 Einträge)');
    });

    it('localizes withheld reasons including verification_failed and preserves unknown reasons', () => {
        expect(localizeWithheldReason('pending_redaction', en)).toBe('Automatic redaction pending (withheld)');
        expect(localizeWithheldReason('unclassified', en)).toBe('Unclassified entry (withheld)');
        expect(localizeWithheldReason('key_material', en)).toBe('Key material (never included)');
        expect(localizeWithheldReason('withheld', de)).toBe('In diesem Profil nicht enthalten');
        expect(localizeWithheldReason('verification_failed', en)).toBe('Verification failed (withheld fail-closed)');
        expect(localizeWithheldReason('verification_failed', de)).toBe('Prüfung fehlgeschlagen (fail-closed zurückgehalten)');
        expect(localizeWithheldReason('future_reason_x', en)).toBe('future_reason_x');
        expect(localizeWithheldReason('', en)).toBe('No reason given');
        expect(localizeWithheldReason(undefined, de)).toBe('Kein Grund angegeben');
    });
});
