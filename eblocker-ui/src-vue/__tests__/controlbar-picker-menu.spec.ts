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
import { createMockFetch, setLocation, setWindowWidth, settle, type MockResponseSpec } from './helpers';
import { makeControlbarRoutes, type ControlbarRouteOptions } from './controlbar-helpers';

function buttonByLabel(wrapper: VueWrapper, label: string) {
    const button = wrapper.findAll('.controlbar-entry-button').find((candidate) => candidate.text().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

describe('Controlbar element picker entry', () => {
    let wrapper: VueWrapper | undefined;
    let postMessageSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        vi.useFakeTimers();
        setLocation('/controlbar/#!/ctx-123');
        setWindowWidth(1600);
        vi.stubGlobal('fetch', createMockFetch().fetchFn);
        postMessageSpy = vi.spyOn(window.parent, 'postMessage').mockImplementation(() => undefined);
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
    });

    async function start(options: ControlbarRouteOptions = {}) {
        const mock = createMockFetch(makeControlbarRoutes(options));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(ControlbarApp);
        await settle();
        return mock;
    }

    it('shows the PRO element picker entry with icon and posts the start command to the parent', async () => {
        await start();
        const picker = buttonByLabel(wrapper!, 'Pick element');
        const pickerEntry = wrapper!.findAll('.controlbar-entry').find((entry) => entry.text().includes('Pick element'))!;
        expect(picker.find('img').attributes('src')).toBe('/img/icons/ic_element_picker.svg');
        expect(picker.attributes('aria-label')).toBe('Pick element');
        expect(pickerEntry.find('.controlbar-tooltip').text()).toBe('Select an element on this website');

        await picker.trigger('click');
        expect(postMessageSpy).toHaveBeenCalledWith(
            { type: 'start-eblocker-element-picker' },
            window.location.origin
        );
        expect(postMessageSpy).not.toHaveBeenCalledWith(
            { type: 'start-eblocker-element-picker' },
            '*'
        );
    });

    it('uses the German label and hides the entry without PRO license or for restricted users', async () => {
        await start({ language: 'de' });
        expect(buttonByLabel(wrapper!, 'Element').exists()).toBe(true);
        wrapper!.unmount();
        wrapper = undefined;

        await start({ productFeatures: ['BAS'] });
        expect(wrapper!.findAll('.controlbar-entry .controlbar-label').map((node) => node.text()))
            .not.toContain('Pick element');
        wrapper!.unmount();
        wrapper = undefined;

        await start({
            device: {
                effectiveUserProfile: { hidden: true, name: 'Child', controlmodeTime: true }
            }
        });
        expect(wrapper!.findAll('.controlbar-entry .controlbar-label').map((node) => node.text()))
            .not.toContain('Pick element');
    });

    it('renders the picker save route instead of the normal toolbar and requests an admin token', async () => {
        setLocation('/controlbar/#!/picker-save');
        const mock = createMockFetch({
            ...makeControlbarRoutes(),
            'GET /api/adminconsole/authentication/token/ADMINCONSOLE': {
                body: { token: 'admin-jwt', passwordRequired: false }
            }
        });
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(ControlbarApp);
        await settle();

        expect(wrapper!.find('.picker-save-view').exists()).toBe(true);
        expect(wrapper!.find('.eblocker-controlbar').exists()).toBe(false);
        expect(wrapper!.find('.controlbar-frame').exists()).toBe(false);
        expect(mock.count('GET', '/api/token/CONTROLBAR')).toBe(0);
        expect(mock.count('GET', '/api/controlbar/device')).toBe(0);
        expect(mock.count('GET', '/api/adminconsole/authentication/token/ADMINCONSOLE')).toBe(1);
        expect(postMessageSpy).toHaveBeenCalledWith(
            { type: 'eblocker-picker-save-ready' },
            window.location.origin
        );
    });
});
