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
import { nextTick } from 'vue';
import PickerSaveView from '../controlbar/components/PickerSaveView.vue';
import { createPickerSaveTexts, parsePickerRuleMessage } from '../controlbar/utils/pickerSave';
import { createMockFetch, settle, type MockHandler, type MockResponseSpec } from './helpers';

function findButton(wrapper: VueWrapper, label: string) {
    const button = wrapper.findAll('button').find((candidate) => candidate.text() === label);
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

function dispatchRule(rule: string, matches: unknown, coverage: unknown, origin: string = 'https://www.example.org', source: unknown = window) {
    window.dispatchEvent(new MessageEvent('message', {
        data: { type: 'eblocker-picker-rule', rule, matches, coverage },
        origin,
        source: source as Window
    }));
}

function routesFor(overrides: Record<string, MockHandler | MockResponseSpec> = {}) {
    return {
        'GET /api/adminconsole/authentication/token/ADMINCONSOLE': {
            body: { token: 'admin-jwt', passwordRequired: false }
        },
        'POST /api/adminconsole/authentication/login/ADMINCONSOLE': {
            body: { token: 'admin-login-jwt', passwordRequired: true }
        },
        'POST /api/blockers/element-hiding/validate': (request: any) => ({
            body: { rule: request.body.rule, duplicate: false }
        }),
        'POST /api/blockers/element-hiding/append': { body: { added: true, enabled: true } },
        ...overrides
    };
}

describe('Picker save view', () => {
    let wrapper: VueWrapper | undefined;
    let postMessageSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        postMessageSpy = vi.spyOn(window.parent, 'postMessage').mockImplementation(() => undefined);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
    });

    async function start(overrides: Record<string, MockHandler | MockResponseSpec> = {}) {
        const mock = createMockFetch(routesFor(overrides));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(PickerSaveView);
        await settle();
        return mock;
    }

    it('checks and applies a valid rule with backend auth, confirmation and next-element readiness', async () => {
        const mock = await start();
        expect(postMessageSpy).toHaveBeenCalledWith({ type: 'eblocker-picker-save-ready' }, window.location.origin);
        expect(wrapper!.find('.picker-save-status').text()).toBe('Select an element');
        expect(findButton(wrapper!, 'Check').attributes('disabled')).toBeDefined();

        dispatchRule('www.example.org##.ad-slot', 1, 20);
        await nextTick();
        expect(wrapper!.find('.picker-save-rule').text()).toBe('www.example.org##.ad-slot');
        expect(wrapper!.find('.picker-save-status').text()).toBe('Check the rule');
        expect(wrapper!.find('.picker-save-security-note').text()).toContain('not independently verified');

        await findButton(wrapper!, 'Check').trigger('click');
        await settle();
        const validate = mock.find('POST', '/api/blockers/element-hiding/validate')[0];
        expect(validate.body).toEqual({ rule: 'www.example.org##.ad-slot' });
        expect(validate.headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(wrapper!.find('.picker-save-status').text()).toBe('Valid rule: 1 match on this page');

        // Apply must not be possible before explicit confirmation of rule text and domain.
        expect(findButton(wrapper!, 'Apply').attributes('disabled')).toBeDefined();
        const checkboxes = wrapper!.findAll('.picker-save-confirm input[type="checkbox"]');
        expect(checkboxes).toHaveLength(1);
        await checkboxes[0].setValue(true);
        await findButton(wrapper!, 'Apply').trigger('click');
        await settle();

        const append = mock.find('POST', '/api/blockers/element-hiding/append')[0];
        expect(append.body).toEqual({ rule: 'www.example.org##.ad-slot' });
        expect(append.headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(wrapper!.find('.picker-save-status').text()).toBe('Rule applied');
        expect(wrapper!.find('.picker-save-rule').text()).toBe('');
        expect(postMessageSpy).toHaveBeenLastCalledWith(
            { type: 'eblocker-picker-save-result', added: true, enabled: true },
            'https://www.example.org'
        );

        // Ready for the next element.
        dispatchRule('www.example.org##.second', 1, 5);
        await nextTick();
        expect(wrapper!.find('.picker-save-rule').text()).toBe('www.example.org##.second');
        expect(wrapper!.find('.picker-save-status').text()).toBe('Check the rule');
    });

    it('requires extra confirmation for a large area and reports disabled custom rules', async () => {
        const mock = await start({
            'POST /api/blockers/element-hiding/append': { body: { added: true, enabled: false } }
        });
        dispatchRule('www.example.org##.wrap', 1, 80);
        await nextTick();
        await findButton(wrapper!, 'Check').trigger('click');
        await settle();
        expect(wrapper!.find('.picker-save-status').text()).toBe('Valid rule, but it hides a large area');
        const boxes = wrapper!.findAll('.picker-save-confirm input[type="checkbox"]');
        expect(boxes).toHaveLength(2);
        expect(wrapper!.find('.picker-save-view').text()).toContain('80 %');
        await boxes[1].setValue(true);
        expect(findButton(wrapper!, 'Apply').attributes('disabled')).toBeDefined();
        await boxes[0].setValue(true);
        await findButton(wrapper!, 'Apply').trigger('click');
        await settle();
        expect(wrapper!.find('.picker-save-status').text()).toBe('Rule applied – custom rules are disabled');
        expect(mock.find('POST', '/api/blockers/element-hiding/append')[0].body)
            .toEqual({ rule: 'www.example.org##.wrap' });
        expect(postMessageSpy).toHaveBeenLastCalledWith(
            { type: 'eblocker-picker-save-result', added: true, enabled: false },
            'https://www.example.org'
        );
    });

    it('handles duplicate rules, zero or multiple matches and reported metric spoofing', async () => {
        await start({
            'POST /api/blockers/element-hiding/validate': (request: any) => ({
                body: {
                    rule: request.body.rule,
                    duplicate: request.body.rule === 'www.example.org##.dup'
                }
            })
        });
        dispatchRule('www.example.org##.dup', 1, 0);
        await nextTick();
        await findButton(wrapper!, 'Check').trigger('click');
        await settle();
        expect(wrapper!.find('.picker-save-status').text()).toBe('This rule already exists');
        expect(findButton(wrapper!, 'Apply').attributes('disabled')).toBeDefined();
        expect(wrapper!.findAll('.picker-save-confirm input[type="checkbox"]')).toHaveLength(0);

        dispatchRule('www.example.org##.none', 0, 0);
        await nextTick();
        await findButton(wrapper!, 'Check').trigger('click');
        await settle();
        expect(wrapper!.find('.picker-save-status').text()).toBe('0 matches: Please select the element again');
        expect(findButton(wrapper!, 'Apply').attributes('disabled')).toBeDefined();

        dispatchRule('www.example.org##.many', 4, 0);
        await nextTick();
        await findButton(wrapper!, 'Check').trigger('click');
        await settle();
        expect(wrapper!.find('.picker-save-status').text()).toBe('4 matches: Please select the element again');
        expect(findButton(wrapper!, 'Apply').attributes('disabled')).toBeDefined();

        // String metrics must not be accepted as a trustworthy match count.
        dispatchRule('www.example.org##.spoof', '1', 0);
        await nextTick();
        await findButton(wrapper!, 'Check').trigger('click');
        await settle();
        expect(wrapper!.find('.picker-save-status').text()).toBe('No match count reported: Please select the element again');
        expect(findButton(wrapper!, 'Apply').attributes('disabled')).toBeDefined();
    });

    it('rejects rules for other sites, newlines, empty selectors and foreign sources', async () => {
        await start();
        dispatchRule('www.example.org##.ok', 1, 0);
        await nextTick();
        expect(wrapper!.find('.picker-save-rule').text()).toBe('www.example.org##.ok');

        dispatchRule('other.example##.ad', 1, 0, 'https://www.example.org');
        await nextTick();
        expect(wrapper!.find('.picker-save-status').text()).toBe('The rule does not match this website');
        expect(wrapper!.find('.picker-save-rule').text()).toBe('');
        expect(findButton(wrapper!, 'Apply').attributes('disabled')).toBeDefined();

        dispatchRule('www.example.org##.ad\nother.example##.x', 1, 0);
        await nextTick();
        expect(wrapper!.find('.picker-save-status').text()).toBe('The rule does not match this website');

        dispatchRule('www.example.org##', 1, 0);
        await nextTick();
        expect(wrapper!.find('.picker-save-status').text()).toBe('The rule does not match this website');

        dispatchRule('www.example.org##.ok', 1, 0, 'null');
        await nextTick();
        expect(wrapper!.find('.picker-save-status').text()).toBe('The rule does not match this website');

        dispatchRule('www.example.org##.ok', 1, 0, 'https://www.example.org', {});
        await nextTick();
        expect(wrapper!.find('.picker-save-rule').text()).toBe('');
    });

    it('prompts for an admin password only when required, logs no credentials and reports auth failures', async () => {
        const mock = await start({
            'GET /api/adminconsole/authentication/token/ADMINCONSOLE': {
                body: { token: 'admin-init-jwt', passwordRequired: true }
            }
        });
        expect(wrapper!.find('.picker-save-field input[type="password"]').exists()).toBe(true);
        dispatchRule('www.example.org##.ad', 1, 0);
        await nextTick();
        expect(findButton(wrapper!, 'Check').attributes('disabled')).toBeDefined();
        await wrapper!.find('.picker-save-field input[type="password"]').setValue('secret-password');
        await findButton(wrapper!, 'Check').trigger('click');
        await settle();
        const login = mock.find('POST', '/api/adminconsole/authentication/login/ADMINCONSOLE')[0];
        expect(login.body).toEqual({ currentPassword: 'secret-password' });
        expect(login.headers.get('appContext')).toBe('ADMINCONSOLE');
        expect(login.headers.get('Authorization')).toBeNull();
        expect(mock.find('POST', '/api/blockers/element-hiding/validate')[0].headers.get('Authorization'))
            .toBe('Bearer admin-login-jwt');
        expect(wrapper!.find('.picker-save-field input[type="password"]').exists()).toBe(false);

        wrapper!.unmount();
        wrapper = undefined;
        postMessageSpy.mockClear();
        await start({
            'GET /api/adminconsole/authentication/token/ADMINCONSOLE': {
                body: { token: 'admin-init-jwt', passwordRequired: true }
            },
            'POST /api/adminconsole/authentication/login/ADMINCONSOLE': { status: 401, body: 'error.credentials.invalid' }
        });
        dispatchRule('www.example.org##.ad', 1, 0);
        await nextTick();
        await wrapper!.find('.picker-save-field input[type="password"]').setValue('wrong');
        await findButton(wrapper!, 'Check').trigger('click');
        await settle();
        expect(wrapper!.find('.picker-save-status').text()).toBe('Login failed');
        expect(wrapper!.find('.picker-save-status').classes()).toContain('is-error');

        wrapper!.unmount();
        wrapper = undefined;
        await start({
            'GET /api/adminconsole/authentication/token/ADMINCONSOLE': { status: 500, body: 'down' }
        });
        expect(wrapper!.find('.picker-save-status').text()).toBe('eBlocker login is unavailable');
        expect(wrapper!.find('.picker-save-status').classes()).toContain('is-error');
    });

    it('reports invalid rules, check failures, expired login on apply, cancel and German texts', async () => {
        await start({
            'POST /api/blockers/element-hiding/validate': { status: 400, body: 'Invalid domain or CSS selector' }
        });
        dispatchRule('www.example.org##.ad', 1, 0);
        await nextTick();
        await findButton(wrapper!, 'Check').trigger('click');
        await settle();
        expect(wrapper!.find('.picker-save-status').text()).toBe('Invalid domain or CSS rule');

        wrapper!.unmount();
        wrapper = undefined;
        postMessageSpy.mockClear();
        await start({
            'POST /api/blockers/element-hiding/validate': { status: 500, body: 'boom' }
        });
        dispatchRule('www.example.org##.ad', 1, 0);
        await nextTick();
        await findButton(wrapper!, 'Check').trigger('click');
        await settle();
        expect(wrapper!.find('.picker-save-status').text()).toBe('Rule check failed');

        wrapper!.unmount();
        wrapper = undefined;
        postMessageSpy.mockClear();
        await start({
            'POST /api/blockers/element-hiding/append': { status: 401, body: 'expired' }
        });
        dispatchRule('www.example.org##.ad', 1, 0);
        await nextTick();
        await findButton(wrapper!, 'Check').trigger('click');
        await settle();
        await wrapper!.find('.picker-save-confirm input[type="checkbox"]').setValue(true);
        await findButton(wrapper!, 'Apply').trigger('click');
        await settle();
        expect(wrapper!.find('.picker-save-status').text()).toBe('Login expired');

        await findButton(wrapper!, 'Cancel').trigger('click');
        expect(postMessageSpy).toHaveBeenLastCalledWith(
            { type: 'eblocker-picker-save-cancel' },
            'https://www.example.org'
        );
        expect(createPickerSaveTexts('de-DE').check).toBe('Prüfen');
        expect(createPickerSaveTexts('en-US').check).toBe('Check');
        expect(parsePickerRuleMessage(null, window).status).toBe('ignore');
    });
});
