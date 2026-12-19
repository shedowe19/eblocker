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
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import ControlbarApp from '../controlbar/App.vue';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import { makeControlbarRoutes, type ControlbarRouteOptions } from './controlbar-helpers';

async function flush(times: number = 120): Promise<void> {
    await settle(times);
}

function buttonByLabel(wrapper: VueWrapper, label: string) {
    const button = wrapper.findAll('.controlbar-entry-button').find((candidate) => candidate.text().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

describe('Controlbar online time menu', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        setLocation('/controlbar/#!/ctx-123');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch().fetchFn);
        vi.spyOn(window.parent, 'postMessage').mockImplementation(() => undefined);
        vi.spyOn(window, 'open').mockImplementation(() => null);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        setLocation('/controlbar/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
        localStorage.clear();
        sessionStorage.clear();
    });

    async function start(options: ControlbarRouteOptions = {}): Promise<ReturnType<typeof createMockFetch>> {
        const mock = createMockFetch(makeControlbarRoutes(options));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(ControlbarApp);
        await flush();
        return mock;
    }

    function onlineTimeEntry(): ReturnType<VueWrapper['find']> {
        return wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.find('.online-time-menu').exists())!;
    }

    it('loads timestamp and usage on click, displays remaining time and contingents and toggles usage', async () => {
        const mock = await start({
            language: 'en',
            device: {
                effectiveUserProfile: {
                    name: 'Default profile',
                    hidden: false,
                    controlmodeTime: true,
                    controlmodeMaxUsage: true,
                    internetAccessContingents: [
                        { onDay: 8, fromMinutes: 480, tillMinutes: 1320 },
                        { onDay: 1, fromMinutes: 60, tillMinutes: 1380 }
                    ]
                }
            }
        });
        const entry = onlineTimeEntry();
        expect(entry.find('.controlbar-entry-button').text()).toContain('Online Time');
        expect(entry.find('.controlbar-entry-button img').attributes('src')).toBe('/img/icons/ic_timelapse.svg');
        expect(entry.find('.controlbar-tooltip').text()).toBe('Manage your online times.');
        expect(mock.count('GET', '/api/controlbar/localtimestamp')).toBe(0);
        expect(mock.count('GET', '/api/controlbar/parentalcontrol/usage')).toBe(0);
        expect(entry.get('.online-time-menu').find('.online-time-remaining-row').text())
            .toContain('Still 0 hours and 0 minutes');

        await entry.find('.controlbar-entry-button').trigger('click');
        await flush();
        expect(mock.count('GET', '/api/controlbar/localtimestamp')).toBe(1);
        expect(mock.count('GET', '/api/controlbar/parentalcontrol/usage')).toBe(1);
        const menu = entry.get('.online-time-menu');
        expect((menu.element as HTMLElement).style.display).not.toBe('none');
        expect(menu.get('.online-time-remaining-row').text()).toBe('Still one hour and 40 minutes');
        expect(menu.find('.online-time-loading').exists()).toBe(false);

        // Start usage is visible, stop hidden
        expect(menu.findAll('.online-time-option')).toHaveLength(1);
        expect(menu.get('.online-time-option').text()).toBe('Start');
        expect(menu.get('.online-time-option').attributes('title')).toBe('Start Internet usage');

        // Contingents sorted by day with English am/pm times
        expect(menu.get('.online-time-contingents-header').text().trim()).toBe('Online times:');
        expect(menu.get('.online-time-contingents-header span').attributes('title')).toBe('Default profile');
        const contingents = menu.findAll('.online-time-contingent');
        expect(contingents.map((row) => row.get('.online-time-contingent-day').text()))
            .toEqual(['Monday', 'Monday - Friday']);
        expect(contingents.map((row) => row.get('.online-time-contingent-time').text().replace(/\s+/g, ' ').trim()))
            .toEqual(['1:00 am - 11:00 pm', '8:00 am - 10:00 pm']);
        expect(menu.find('.online-time-contingents-spacer').exists()).toBe(true);

        // Start usage posts usage and refreshes timestamp/usage
        mock.route('GET', '/api/controlbar/parentalcontrol/usage', {
            body: { active: true, allowed: true, usedTime: 1800, maxUsageTime: 7200 }
        });
        await menu.get('.online-time-option').trigger('click');
        await flush();
        expect(mock.count('POST', '/api/controlbar/parentalcontrol/usage')).toBe(1);
        expect(mock.count('GET', '/api/controlbar/localtimestamp')).toBe(2);
        expect(mock.count('GET', '/api/controlbar/parentalcontrol/usage')).toBe(2);
        expect(menu.get('.online-time-remaining-row').text()).toBe('Still one hour and 30 minutes');
        expect(menu.findAll('.online-time-option')).toHaveLength(1);
        expect(menu.get('.online-time-option').text()).toBe('Stop');
        expect(menu.get('.online-time-option img').attributes('src')).toBe('/img/icons/ic_stop_black.svg');

        // Stop usage deletes usage and refreshes
        mock.route('GET', '/api/controlbar/parentalcontrol/usage', {
            body: { active: false, allowed: true, usedTime: 1200, maxUsageTime: 7200 }
        });
        await menu.get('.online-time-option').trigger('click');
        await flush();
        expect(mock.count('DELETE', '/api/controlbar/parentalcontrol/usage')).toBe(1);
        expect(menu.findAll('.online-time-option')).toHaveLength(1);
        expect(menu.get('.online-time-option').text()).toBe('Start');

        // Close menu via click outside
        await wrapper!.get('.overlay').trigger('click');
        expect((menu.element as HTMLElement).style.display).toBe('none');
    });

    it('formats remaining time and contingents in German with 24h times and hides usage actions', async () => {
        await start({
            language: 'de',
            device: {
                effectiveUserProfile: {
                    name: 'Standardprofil',
                    hidden: false,
                    controlmodeTime: true,
                    controlmodeMaxUsage: false,
                    internetAccessContingents: [
                        { onDay: 8, fromMinutes: 480, tillMinutes: 1320 },
                        { onDay: 1, fromMinutes: 60, tillMinutes: 1380 }
                    ]
                }
            }
        });
        const entry = onlineTimeEntry();
        expect(entry.find('.controlbar-entry-button').text()).toContain('Online-Zeiten');
        await entry.find('.controlbar-entry-button').trigger('click');
        await flush();
        const menu = entry.get('.online-time-menu');
        // Monday contingent 1:00 - 23:00, now 15:47 -> 7h13m remaining
        expect(menu.get('.online-time-remaining-row').text()).toBe('Noch 7 Stunden und 13 Minuten');
        expect(menu.find('.online-time-option').exists()).toBe(false);
        const contingents = menu.findAll('.online-time-contingent');
        expect(contingents.map((row) => row.get('.online-time-contingent-day').text()))
            .toEqual(['Montag', 'Montag-Freitag']);
        expect(contingents.map((row) => row.get('.online-time-contingent-time').text().replace(/\s+/g, ' ').trim()))
            .toEqual(['1:00 - 23:00', '8:00 - 22:00']);
    });

    it('supports singular MessageFormat values for one hour and one minute', async () => {
        await start({
            language: 'en',
            override: {
                'GET /api/controlbar/localtimestamp': { body: { hour: 22, minute: 59, dayOfWeek: 1 } },
                'GET /api/controlbar/parentalcontrol/usage': {
                    body: { active: false, allowed: true, usedTime: 8 * 60 * 60, maxUsageTime: 10 * 60 * 60 + 60 }
                }
            }
        });
        const entry = onlineTimeEntry();
        await entry.find('.controlbar-entry-button').trigger('click');
        await flush();
        // now = 1379, Monday contingent till 1380 => 1 minute remaining, max usage 3600 sec
        expect(entry.get('.online-time-remaining-row').text()).toBe('Still 0 hours and one minute');
    });

    it('stays usable when the timestamp request fails', async () => {
        const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
        await start({
            override: {
                'GET /api/controlbar/localtimestamp': { status: 500, statusText: 'Error', body: 'failed' }
            }
        });
        const entry = onlineTimeEntry();
        await entry.find('.controlbar-entry-button').trigger('click');
        await flush();
        expect(errorSpy).toHaveBeenCalled();
        expect(entry.get('.online-time-menu').find('.online-time-loading').exists()).toBe(false);
        expect(entry.get('.online-time-remaining-row').text()).toBe('Still 0 hours and 0 minutes');
    });
});
