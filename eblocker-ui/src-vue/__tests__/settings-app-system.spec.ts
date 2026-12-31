/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 - as soon they will be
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
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings, type SettingsRouteOptions } from './settings-helpers';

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

describe('Settings Vue app - system pages', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setWindowWidth(1300);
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

    async function start(
        hash: string,
        routes: Record<string, MockHandler | MockResponseSpec>,
        extra: SettingsRouteOptions = {}
    ) {
        setLocation('/settings/' + hash);
        const base = makeSettingsRoutes(extra);
        const mock = createMockFetch({ ...base, ...routes }, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    it('updates timezone and language from the time and language page', async () => {
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/timezone/continents': { body: ['Europe', 'America'] },
            'PUT /api/adminconsole/timezone/continent/countries': (request: any) => {
                if (request.body.timezoneContinent === 'America') {
                    return { body: ['New_York', 'Chicago'] };
                }
                return { body: ['Berlin', 'London'] };
            }
        };
        const mock = await start('#!/system', routes);
        const selects = wrapper!.findAll('.settings-time-language select');
        expect(selects).toHaveLength(2);
        expect((selects[0].element as HTMLSelectElement).value).toBe('Europe');
        expect((selects[1].element as HTMLSelectElement).value).toBe('Berlin');

        await selects[0].setValue('America');
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/timezone/continent/countries')
            .some((request) => (request.body as any).timezoneContinent === 'America')).toBe(true);
        expect(wrapper!.findAll('.settings-time-language select')[1].text()).toContain('New_York');
        await wrapper!.findAll('.settings-time-language select')[1].setValue('New_York');
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/settings')
            .some((request) => (request.body as any).timezone === 'America/New_York')).toBe(true);
        expect(wrapper!.find('.settings-notification').text()).toContain('Timezone has been set.');

        // Submitting the form persists the timezone again through the explicit action.
        const settingsBeforeSubmit = mock.count('PUT', '/api/adminconsole/settings');
        await wrapper!.get('.settings-time-language form').trigger('submit');
        await settleSettings();
        expect(mock.count('PUT', '/api/adminconsole/settings')).toBe(settingsBeforeSubmit + 1);
        const settingsRequests = mock.find('PUT', '/api/adminconsole/settings');
        expect(settingsRequests[settingsRequests.length - 1].body).toMatchObject({ timezone: 'America/New_York' });

        // Switching the language updates the locale and sends the locale to the backend.
        const languageButtons = wrapper!.findAll('.settings-language-option');
        const germanButton = languageButtons.find((button) => button.text().includes('Deutsch'));
        expect(germanButton).toBeDefined();
        await germanButton!.trigger('click');
        await settleSettings();
        const allSettingsRequests = mock.find('PUT', '/api/adminconsole/settings');
        const languageRequest = allSettingsRequests[allSettingsRequests.length - 1];
        expect(languageRequest.body).toMatchObject({
            language: 'de',
            country: 'DE',
            name: 'de_DE',
            timezone: 'America/New_York'
        });
        expect(wrapper!.find('.settings-language-option .lang-selected').text()).toBe('Deutsch');
    });

    it('enables, changes and disables the administrator password through the password dialog', async () => {
        const mock = await start('#!/system/adminpassword', {});
        const checkbox = () => wrapper!.get('.settings-narrow-view input[type="checkbox"]');
        expect((checkbox().element as HTMLInputElement).checked).toBe(false);

        // Enable password
        await checkbox().setValue(true);
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Set administrator password');
        let inputs = wrapper!.findAll('.settings-dialog input[type="password"]');
        expect(inputs).toHaveLength(2);
        await inputs[0].setValue('Abcdef1234!xy');
        await inputs[1].setValue('Abcdef1234!xy');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        const enableRequest = mock.find('POST', '/api/adminconsole/authentication/enable')[0];
        expect(enableRequest.body).toEqual({
            currentPassword: '',
            newPassword: 'Abcdef1234!xy'
        });
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(wrapper!.find('.settings-notification').text()).toContain('Password successfully enabled');
        expect((checkbox().element as HTMLInputElement).checked).toBe(true);

        // Change password
        await wrapper!.findAll('.settings-narrow-view button')
            .find((button) => button.text().includes('Change password'))!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Change administrator password');
        inputs = wrapper!.findAll('.settings-dialog input[type="password"]');
        expect(inputs).toHaveLength(3);
        await inputs[0].setValue('Abcdef1234!xy');
        await inputs[1].setValue('Newpass1234!z');
        await inputs[2].setValue('Newpass1234!z');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(mock.find('POST', '/api/adminconsole/authentication/enable')[1].body).toEqual({
            currentPassword: 'Abcdef1234!xy',
            newPassword: 'Newpass1234!z'
        });
        expect(wrapper!.find('.settings-notification-region').text()).toContain('Password successfully changed');

        // Disable password
        await checkbox().setValue(false);
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Remove administrator password');
        inputs = wrapper!.findAll('.settings-dialog input[type="password"]');
        expect(inputs).toHaveLength(1);
        await inputs[0].setValue('Newpass1234!z');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(mock.find('POST', '/api/adminconsole/authentication/disable')[0].body).toMatchObject({
            currentPassword: 'Newpass1234!z'
        });
        expect(wrapper!.find('.settings-notification-region').text()).toContain('Password successfully disabled');
        expect((checkbox().element as HTMLInputElement).checked).toBe(false);
    });

    it('generates a diagnostics report with preview, explicit confirmation and no auto-download', async () => {
        const createObjectURL = vi.fn(() => 'blob:diagnostics');
        const revokeObjectURL = vi.fn();
        Object.defineProperty(window.URL, 'createObjectURL', { value: createObjectURL, configurable: true, writable: true });
        Object.defineProperty(window.URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true, writable: true });
        const downloaded: Array<{ download: string; href: string }> = [];
        vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
            downloaded.push({ download: this.download, href: this.href });
        });
        let pollCalls = 0;
        const preview = {
            jobId: 'job-1',
            profile: 'SHORT',
            state: 'FINISHED',
            sizeBytes: 219136,
            fileCount: 2,
            manifest: {
                schemaVersion: 1,
                reportId: 'report-1',
                profile: 'SHORT',
                scope: 'MINIMAL',
                anonymization: 'AGGREGATE',
                generatedAt: '2026-12-31T10:15:00Z',
                manifestSha256: '0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef',
                sections: [
                    {
                        id: 'status',
                        title: 'Status',
                        entryPath: 'eblocker-diagnostics-report/eblocker-status.log',
                        bytes: 2048,
                        status: 'SUMMARY',
                        redactions: {}
                    },
                    {
                        id: 'journal',
                        title: 'Journal',
                        entryPath: 'eblocker-diagnostics-report/journal_catalog.log',
                        bytes: 0,
                        status: 'WITHHELD',
                        withheldCount: 1
                    }
                ],
                redactionCounts: { ipv4: 12, ipv6: 4, secrets: 1 },
                withheld: [
                    {
                        entryPath: 'eblocker-diagnostics-report/journal_catalog.log',
                        reason: 'not included in short report'
                    }
                ]
            },
            snippets: [
                { id: 'overview', title: 'Report overview', content: 'eBlockerOS 4.6.14\nversion: 4.6.14', truncated: false }
            ],
            warnings: ['Journal was withheld in this profile.']
        };
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'POST /api/adminconsole/diagnostics/report': {
                status: 202,
                body: { jobId: 'job-1', profile: 'SHORT', state: 'RUNNING' }
            },
            'GET /api/adminconsole/diagnostics/report': () => {
                pollCalls++;
                return {
                    body: {
                        jobId: 'job-1',
                        profile: 'SHORT',
                        state: pollCalls === 1 ? 'RUNNING' : 'FINISHED'
                    }
                };
            },
            'GET /api/adminconsole/diagnostics/preview': { body: preview },
            'GET /api/adminconsole/diagnostics/download?jobId=job-1': () => blobResponse(
                new Blob(['zip-bytes'], { type: 'application/zip' }),
                {
                    'Content-Type': 'application/zip',
                    'Content-Disposition': 'attachment; filename="eblocker-diagnostics-report.zip"'
                }
            )
        };
        const mock = await start('#!/system/diagnostics', routes);
        const generateButton = wrapper!.findAll('.settings-narrow-view button')
            .find((button) => button.text().includes('Create report'))!;
        expect(generateButton).toBeDefined();
        expect(mock.requests.some((request) => request.url.includes('/diagnostics'))).toBe(false);
        expect((wrapper!.get('input[type="radio"][value="SHORT"]').element as HTMLInputElement).checked).toBe(true);

        await generateButton.trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(mock.find('POST', '/api/adminconsole/diagnostics/report')[0].body).toEqual({ profile: 'SHORT' });
        expect(wrapper!.find('.settings-narrow-view .eb-spinner').exists()).toBe(true);

        await vi.advanceTimersByTimeAsync(1000);
        await settleSettings();
        expect(mock.count('GET', '/api/adminconsole/diagnostics/report')).toBe(1);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/preview')).toBe(0);
        expect(wrapper!.find('.settings-narrow-view .eb-spinner').exists()).toBe(true);

        await vi.advanceTimersByTimeAsync(1000);
        await settleSettings();
        expect(mock.count('GET', '/api/adminconsole/diagnostics/report')).toBe(2);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/preview')).toBe(1);
        expect(wrapper!.find('[data-testid="diag-preview-heading"]').text()).toContain('Short report');

        // No automatic download and no further status polling after the preview appears.
        await vi.advanceTimersByTimeAsync(5000);
        await settleSettings();
        expect(mock.count('GET', '/api/adminconsole/diagnostics/report')).toBe(2);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-1')).toBe(0);
        expect(createObjectURL).not.toHaveBeenCalled();
        expect(downloaded).toHaveLength(0);

        // Download only after explicit confirmation in the dialog.
        await wrapper!.get('[data-testid="diag-download"]').trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Download report?');
        expect(mock.count('GET', '/api/adminconsole/diagnostics/download?jobId=job-1')).toBe(0);
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        const downloadRequest = mock.find('GET', '/api/adminconsole/diagnostics/download?jobId=job-1')[0];
        expect(downloadRequest).toBeDefined();
        expect(downloadRequest.headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(downloadRequest.url).not.toContain('admin-jwt');
        expect(downloadRequest.url).toContain('jobId=job-1');
        expect(createObjectURL).toHaveBeenCalledTimes(1);
        expect(downloaded).toHaveLength(1);
        expect(downloaded[0].download).toBe('eblocker-diagnostics-report.zip');
        expect(wrapper!.find('.settings-narrow-view').text()).toContain('Report downloaded');
        expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(0);

        await vi.advanceTimersByTimeAsync(1000);
        expect(mock.count('GET', '/api/adminconsole/diagnostics/report')).toBe(2);
        await wrapper!.get('[data-testid="diag-restart"]').trigger('click');
        await settleSettings();
        expect((wrapper!.get('input[type="radio"][value="SHORT"]').element as HTMLInputElement).checked).toBe(true);
    });

    it('lists and deletes events after confirmation and refreshes the table', async () => {
        let events = [
            { timestamp: 1766000000, type: 'ICAP_SERVER_STARTED', eventDetails: {} },
            {
                timestamp: 1766000100,
                type: 'CONFIGURATION_BACKUP_RESTORED',
                eventDetails: { clientFileName: 'backup.eblcfg' }
            }
        ];
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/events': () => ({ body: events }),
            'DELETE /api/adminconsole/events/ALL': () => {
                events = [];
                return { body: {} };
            },
            'DELETE /api/adminconsole/events/WEEK': () => {
                events = events.slice(1);
                return { body: {} };
            }
        };
        const mock = await start('#!/system/events', routes);
        expect(wrapper!.find('.settings-table').text()).toContain("eBlocker's main process started.");
        expect(wrapper!.find('.settings-table').text()).toContain('Configuration restored (backup.eblcfg).');

        await wrapper!.findAll('.settings-action-bar .eb-button-flat')
            .find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        await wrapper!.get('#events-delete-mode').setValue('ALL');
        await wrapper!.findAll('.settings-action-bar button')
            .find((button) => button.text().trim() === 'Remove')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Remove events');
        expect(wrapper!.find('.settings-dialog').text()).toContain('Are you sure you want to remove all events?');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/events/ALL')).toBe(1);
        expect(wrapper!.find('.settings-table').text()).toContain('No data available.');
        expect(wrapper!.find('.settings-notification-region').text()).toContain('All events removed');
    });

    it('loads tasks, keeps enabled flag while hiding columns and reports shutdown/reboot and factory reset', async () => {
        const putConfigs: Array<Record<string, any>> = [];
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/tasks/log': {
                body: {
                    'pool-1': [
                        {
                            name: 'Backup Task', running: 0, executions: 2, totalRuntime: 20,
                            minRuntime: 5, maxRuntime: 15, lastStart: 1766000000,
                            lastStop: 1766000010, schedule: { type: 'cron' }
                        }
                    ]
                }
            },
            'GET /api/adminconsole/tasks/stats': {
                body: { 'pool-1': { activeCount: 1, completedTaskCount: 4, queueLength: 0 } }
            },
            'GET /api/adminconsole/tasks/viewConfig': { body: { enabled: true, hiddenColumns: [] } },
            'PUT /api/adminconsole/tasks/viewConfig': (request: any) => {
                putConfigs.push(request.body);
                return { body: request.body };
            },
            'POST /api/adminconsole/systemstatus/reboot': { body: {} }
        };
        const mock = await start('#!/system/tasks', routes);
        expect(wrapper!.find('.settings-tasks-view').text()).toContain('Backup Task');
        expect(wrapper!.find('.settings-tasks-view').text()).toContain('pool-1');

        await wrapper!.findAll('.settings-tasks-view button')
            .find((button) => button.text().includes('Show/Hide Columns'))!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Show/Hide Columns');
        const checkboxes = wrapper!.findAll('.settings-dialog input[type="checkbox"]');
        expect(checkboxes.length).toBeGreaterThanOrEqual(5);
        await checkboxes[0].setValue(false);
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(putConfigs).toHaveLength(1);
        expect(putConfigs[0]).toMatchObject({ enabled: true, hiddenColumns: ['NAME'] });
        const firstHeader = wrapper!.find('.settings-tasks-view table th');
        expect((firstHeader.element as HTMLElement).style.display).toBe('none');

        // Reboot flow redirects to the standby state after confirmation.
        await wrapper!.findAll('.settings-tabs .settings-tab')
            .find((tab) => tab.text().includes('Reboot'))!.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/system/status');
        await wrapper!.findAll('.settings-narrow-view button')
            .find((button) => button.text().trim() === 'Reboot')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Are you sure you want to reboot the eBlocker?');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/systemstatus/reboot')).toBe(1);
        expect(window.location.hash).toBe('#!/standby');
    });

    it('shows live system parameters, refreshes manually and polls only while mounted', async () => {
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/systemstatus/parameters': {
                body: {
                    cpuTemperatureCelsius: 52.375,
                    loadAverage1Minute: 0.11,
                    loadAverage5Minutes: 0.22,
                    loadAverage15Minutes: 0.33,
                    memoryAvailableBytes: 2 * 1024 * 1024 * 1024,
                    memoryTotalBytes: 8 * 1024 * 1024 * 1024,
                    swapFreeBytes: 0,
                    swapTotalBytes: 1024 * 1024 * 1024,
                    rootDiskAvailableBytes: 32 * 1024 * 1024 * 1024,
                    rootDiskTotalBytes: 64 * 1024 * 1024 * 1024,
                    uptimeSeconds: 90061,
                    cpuCoreCount: 4,
                    architecture: 'aarch64',
                    operatingSystemName: 'Debian GNU/Linux 12 (bookworm)',
                    kernelVersion: '6.12.34+rpt-rpi-v8',
                    hardwareModel: 'Raspberry Pi 5 Model B Rev 1.0'
                }
            }
        };
        const mock = await start('#!/system/status', routes);
        const live = wrapper!.find('.settings-system-info-live');
        expect(live.text()).toContain('52.4 °C');
        expect(live.text()).toContain('0.11 / 0.22 / 0.33');
        expect(live.text()).toContain('2.0 GB / 8.0 GB');
        expect(live.text()).toContain('0 MB / 1.0 GB');
        expect(live.text()).toContain('32.0 GB / 64.0 GB');
        expect(live.text()).toContain('1d 1h 1m');
        const specs = wrapper!.find('.settings-system-info-specs');
        expect(specs.text()).toContain('Raspberry Pi 5 Model B Rev 1.0');
        expect(specs.text()).toContain('Debian GNU/Linux 12 (bookworm)');
        expect(specs.text()).toContain('6.12.34+rpt-rpi-v8');
        expect(specs.text()).toContain('aarch64');
        expect(specs.text()).toContain('4');
        expect(wrapper!.find('.settings-system-info').text()).toContain('Updated:');
        expect(mock.count('GET', '/api/adminconsole/systemstatus/parameters')).toBe(1);

        await wrapper!.findAll('.settings-system-info button')
            .find((button) => button.text().trim() === 'Refresh')!.trigger('click');
        await settleSettings();
        expect(mock.count('GET', '/api/adminconsole/systemstatus/parameters')).toBe(2);

        await vi.advanceTimersByTimeAsync(5000);
        await settleSettings();
        expect(mock.count('GET', '/api/adminconsole/systemstatus/parameters')).toBe(3);

        wrapper!.unmount();
        wrapper = undefined;
        await vi.advanceTimersByTimeAsync(10000);
        expect(mock.count('GET', '/api/adminconsole/systemstatus/parameters')).toBe(3);
    });

    it('shows placeholders for unavailable system parameters', async () => {
        await start('#!/system/status', {
            'GET /api/adminconsole/systemstatus/parameters': {
                body: {
                    cpuTemperatureCelsius: null,
                    memoryAvailableBytes: 1024 * 1024,
                    memoryTotalBytes: null,
                    uptimeSeconds: null,
                    architecture: '',
                    cpuCoreCount: null
                }
            }
        });
        expect(wrapper!.find('.settings-system-info-live').text()).toContain('n/a');
        expect(wrapper!.find('.settings-system-info-specs').text()).toContain('n/a');
    });

    it('performs shutdown and factory reset with confirmation dialogs', async () => {
        const mock = await start('#!/system/status', {});
        await wrapper!.findAll('.settings-narrow-view button')
            .find((button) => button.text().trim() === 'Shutdown')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Are you sure you want to shutdown the eBlocker?');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/systemstatus/shutdown')).toBe(1);
        expect(window.location.hash).toBe('#!/standby');

        wrapper!.unmount();
        wrapper = undefined;
        setLocation('/settings/#!/system/reset');
        const verifyBodies: Array<Record<string, any>> = [];
        const resetBodies: Array<Record<string, any>> = [];
        const resetRoutes = {
            ...makeSettingsRoutes(),
            'PUT /api/configbackup/upload': { body: { fileReference: 'upload-1', passwordRequired: true, signed: true } },
            'POST /api/adminconsole/factoryreset/verify': (request: any) => {
                verifyBodies.push(request.body);
                return { body: { token: 'reset-token-1', expiresAt: 1766000000000 } };
            },
            'POST /api/adminconsole/factoryreset': (request: any) => {
                resetBodies.push(request.body);
                return { body: {} };
            }
        };
        const resetMock = createMockFetch(resetRoutes, settingsFallback);
        vi.stubGlobal('fetch', resetMock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        expect(wrapper!.text()).not.toContain('license server');
        expect(wrapper!.findAll('.settings-narrow-view button')
            .find((button) => button.text().trim() === 'Factory reset')!.attributes('disabled')).toBeDefined();
        const fileInput = wrapper!.get('.settings-narrow-view input[type="file"]');
        Object.defineProperty(fileInput.element, 'files', {
            value: [new File(['backup'], 'backup.eblcfg')], configurable: true
        });
        await fileInput.trigger('change');
        await wrapper!.get('.settings-narrow-view input[type="password"]').setValue('backup-password');
        await wrapper!.findAll('.settings-narrow-view button')
            .find((button) => button.text().trim() === 'Verify backup')!.trigger('click');
        await settleSettings();
        expect(verifyBodies[0]).toMatchObject({
            fileReference: 'upload-1',
            password: 'backup-password',
            includeKeys: true,
            allowUnsigned: false
        });
        expect(wrapper!.text()).toContain('The backup is current and complete');
        await wrapper!.findAll('.settings-narrow-view button')
            .find((button) => button.text().trim() === 'Factory reset')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Confirm factory reset');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(resetBodies).toEqual([{ token: 'reset-token-1' }]);
        expect(resetMock.count('POST', '/api/adminconsole/factoryreset')).toBe(1);
        expect(window.location.hash).toBe('#!/factoryreset');
    });
});
