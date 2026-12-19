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

describe('Controlbar user menu and PIN dialogs', () => {
    let wrapper: VueWrapper | undefined;
    let reloadSpy: ReturnType<typeof vi.fn<() => void>>;

    beforeEach(() => {
        vi.useFakeTimers();
        setLocation('/controlbar/#!/ctx-123');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch().fetchFn);
        vi.spyOn(window.parent, 'postMessage').mockImplementation(() => undefined);
        vi.spyOn(window, 'open').mockImplementation(() => null);
        reloadSpy = vi.fn<() => void>();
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

    async function start(
        options: ControlbarRouteOptions = {},
        attach: boolean = false
    ): Promise<ReturnType<typeof createMockFetch>> {
        const mock = createMockFetch(makeControlbarRoutes(options));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(ControlbarApp, attach
            ? { props: { reloadWindow: reloadSpy }, attachTo: document.body }
            : { props: { reloadWindow: reloadSpy } });
        await flush();
        return mock;
    }

    function userEntry(): ReturnType<VueWrapper['find']> {
        return wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.find('.user-menu').exists())!;
    }

    it('shows assigned/operating users, options and user list, and returns the device with PIN', async () => {
        const mock = await start({
            device: { operatingUser: 1, assignedUser: 3 }
        });
        const entry = userEntry();
        expect(entry.find('.controlbar-entry-button').text()).toContain('Alice');
        expect(entry.find('.controlbar-entry-button img').attributes('src'))
            .toBe('/img/icons/ic_person_black.svg');
        expect(entry.find('.controlbar-tooltip').text()).toBe('This device is currently used by Alice.');

        await buttonByLabel(wrapper!, 'Alice').trigger('click');
        const menu = entry.get('.user-menu');
        expect(menu.text()).toContain('This device belongs to: Bob');
        expect(menu.text()).toContain('Device used by: Alice');
        expect(menu.findAll('.user-menu-assigned').map((node) => node.text()))
            .toEqual(['This device belongs to: Bob']);
        expect(menu.findAll('.user-menu-options .user-menu-option').map((row) => row.text()))
            .toEqual(['Return device', 'Lock Internet access', 'Change PIN']);
        expect(menu.findAll('.user-menu-users .user-menu-option').map((row) => row.text()))
            .toEqual(['Bob']);
        expect(menu.text()).toContain('Change user:');

        // Return device requires Alice's PIN (operating user containsPin)
        await menu.findAll('.user-menu-options .user-menu-option')[0].trigger('click');
        await flush();
        const dialog = wrapper!.get('#pin-dialog');
        expect(dialog.text()).toContain('PIN Required');
        expect(dialog.text()).toContain('You need the user PIN to switch to user Bob.');
        expect(dialog.text()).toContain('Alternatively, you can lock Internet access for this device.');
        const pinInput = dialog.get('#provide-pin-input');
        await dialog.get('form').trigger('submit');
        await flush();
        expect(dialog.text()).toContain('PIN is required.');
        expect(mock.count('PUT', '/api/controlbar/users/operatinguser')).toBe(0);

        await pinInput.setValue('4321');
        await dialog.get('form').trigger('submit');
        await flush();
        expect(mock.find('PUT', '/api/controlbar/users/operatinguser')[0].body).toEqual({ id: 0, pin: '4321' });
        expect(wrapper!.find('#pin-dialog').exists()).toBe(false);
        expect(reloadSpy).toHaveBeenCalledTimes(1);
    });

    it('handles invalid PINs, not permitted errors and locking the device from the dialog', async () => {
        const mock = await start({
            device: { operatingUser: 1, assignedUser: 3 },
            override: {
                'PUT /api/controlbar/users/operatinguser': {
                    status: 401,
                    statusText: 'Unauthorized',
                    body: 'invalid'
                }
            }
        });
        await buttonByLabel(wrapper!, 'Alice').trigger('click');
        await userEntry().get('.user-menu').findAll('.user-menu-options .user-menu-option')[0].trigger('click');
        await flush();
        let dialog = wrapper!.get('#pin-dialog');
        await dialog.get('#provide-pin-input').setValue('0000');
        await dialog.get('form').trigger('submit');
        await flush();
        expect(dialog.text()).toContain('PIN is invalid.');
        expect(wrapper!.text()).toContain('The PIN is invalid.');
        expect(reloadSpy).not.toHaveBeenCalled();

        mock.route('PUT', '/api/controlbar/users/operatinguser', {
            status: 403, statusText: 'Forbidden', body: 'no'
        });
        await dialog.get('#provide-pin-input').setValue('1111');
        await dialog.get('form').trigger('submit');
        await flush();
        expect(wrapper!.text()).toContain('This action is not permitted.');
        expect(dialog.text()).not.toContain('PIN is invalid.');
        expect(reloadSpy).not.toHaveBeenCalled();

        // Lock button switches to confirmation mode; submitting locks the device (id 2, no pin)
        mock.route('PUT', '/api/controlbar/users/operatinguser', { body: { locked: true } });
        const lockButton = dialog.findAll('.pin-dialog-actions button')
            .find((button) => button.text() === 'Lock')!;
        await lockButton.trigger('click');
        await flush();
        expect(dialog.text()).toContain('Lock Internet access');
        expect(dialog.text()).toContain('Do you really want to lock Internet access for this device?');
        await dialog.get('form').trigger('submit');
        await flush();
        const puts = mock.find('PUT', '/api/controlbar/users/operatinguser');
        expect(puts[puts.length - 1].body).toEqual({ id: 2 });
        expect(wrapper!.find('#pin-dialog').exists()).toBe(false);
        expect(reloadSpy).toHaveBeenCalledTimes(1);
    });

    it('returns the device without a PIN dialog when the assigned user has no PIN', async () => {
        const users = {
            '1': { id: 1, name: 'Alice', system: false, containsPin: true, userRole: 'PARENT' },
            '3': { id: 3, name: 'Bob', system: false, containsPin: false, userRole: 'PARENT' }
        };
        const mock = await start({
            users,
            device: { operatingUser: 1, assignedUser: 3 }
        });
        await buttonByLabel(wrapper!, 'Alice').trigger('click');
        await userEntry().get('.user-menu').findAll('.user-menu-options .user-menu-option')[0].trigger('click');
        await flush();
        expect(wrapper!.find('#pin-dialog').exists()).toBe(false);
        expect(mock.find('PUT', '/api/controlbar/users/operatinguser')[0].body).toEqual({ id: 0 });
        expect(reloadSpy).toHaveBeenCalledTimes(1);
    });

    it('changes the PIN with validation, success notification and error handling', async () => {
        const mock = await start();
        await buttonByLabel(wrapper!, 'Alice').trigger('click');
        const menu = userEntry().get('.user-menu');
        const changePinRow = menu.findAll('.user-menu-options .user-menu-option')
            .find((row) => row.text() === 'Change PIN')!;
        await changePinRow.trigger('click');
        await flush();
        expect((menu.element as HTMLElement).style.display).toBe('none');
        const dialog = wrapper!.get('#change-pin-dialog');
        expect(dialog.text()).toContain('Change PIN');
        expect(dialog.findAll('.controlbar-input-container')).toHaveLength(3);

        // Empty submit -> required errors, no request
        await dialog.get('form').trigger('submit');
        await flush();
        expect(dialog.text()).toContain('Please enter a PIN.');
        expect(mock.count('POST', '/api/controlbar/users/1/changepin')).toBe(0);

        const inputs = dialog.findAll('input');
        await inputs[0].setValue('0000');
        await inputs[1].setValue('123');
        await inputs[2].setValue('123');
        await dialog.get('form').trigger('submit');
        await flush();
        expect(dialog.text()).toContain('PIN must have at least 4 characters.');
        expect(mock.count('POST', '/api/controlbar/users/1/changepin')).toBe(0);

        await inputs[1].setValue('1234');
        await inputs[2].setValue('12345');
        await dialog.get('form').trigger('submit');
        await flush();
        expect(dialog.text()).toContain('PINs do not match.');

        await inputs[2].setValue('1234');
        await dialog.get('form').trigger('submit');
        await flush();
        expect(mock.find('POST', '/api/controlbar/users/1/changepin')[0].body).toMatchObject({
            id: 1,
            oldPin: '0000',
            newPin: '1234',
            newPinAgain: '1234'
        });
        expect(wrapper!.text()).toContain('Your PIN has been changed.');
        expect(wrapper!.find('#change-pin-dialog').exists()).toBe(false);

        // Failure marks current PIN invalid and notifies
        await buttonByLabel(wrapper!, 'Alice').trigger('click');
        await userEntry().get('.user-menu').findAll('.user-menu-options .user-menu-option')
            .find((row) => row.text() === 'Change PIN')!.trigger('click');
        await flush();
        mock.route('POST', '/api/controlbar/users/1/changepin', {
            status: 401, statusText: 'Unauthorized', body: 'bad pin'
        });
        const dialog2 = wrapper!.get('#change-pin-dialog');
        const inputs2 = dialog2.findAll('input');
        await inputs2[0].setValue('9999');
        await inputs2[1].setValue('5678');
        await inputs2[2].setValue('5678');
        await dialog2.get('form').trigger('submit');
        await flush();
        expect(wrapper!.find('#change-pin-dialog').exists()).toBe(true);
        expect(dialog2.text()).toContain('Invalid PIN');
        expect(wrapper!.text()).toContain('PIN is incorrect.');
    });


    it('focuses the first field and closes modal dialogs on Escape', async () => {
        await start({ device: { operatingUser: 1, assignedUser: 3 } }, true);
        await buttonByLabel(wrapper!, 'Alice').trigger('click');
        await userEntry().get('.user-menu').findAll('.user-menu-options .user-menu-option')[0].trigger('click');
        await flush();
        expect(wrapper!.find('#pin-dialog').exists()).toBe(true);
        expect(document.activeElement?.id).toBe('provide-pin-input');
        window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
        await flush();
        expect(wrapper!.find('#pin-dialog').exists()).toBe(false);
        expect(reloadSpy).not.toHaveBeenCalled();
    });

    it('shows the locked state for a system operating user and change user rows', async () => {
        await start({
            device: { operatingUser: 2, assignedUser: 1 }
        });
        const entry = userEntry();
        expect(entry.find('.controlbar-entry-button').text()).toContain('Locked');
        expect(entry.find('.controlbar-entry-button img').attributes('src'))
            .toBe('/img/icons/ic_person_outline_black.svg');
        await buttonByLabel(wrapper!, 'Locked').trigger('click');
        const menu = entry.get('.user-menu');
        expect(menu.text()).toContain('This device belongs to: Alice');
        expect(menu.text()).toContain('Device is currently locked.');
        expect(menu.find('.user-menu-options').exists()).toBe(false);
        // allUsers excludes the system user and operating user; includes Alice
        expect(menu.findAll('.user-menu-users .user-menu-option').map((row) => row.text()))
            .toEqual(['Alice', 'Bob']);
    });
});
