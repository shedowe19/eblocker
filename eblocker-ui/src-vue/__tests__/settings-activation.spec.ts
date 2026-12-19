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
import { afterEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import ActivationView from '../settings/components/pages/ActivationView.vue';
import { settle } from './helpers';

function makeLogger() {
    return { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
}

function makeActivationContext(options: { registrationAvailable?: boolean; tosAvailable?: boolean; localMode?: boolean } = {}) {
    const i18n = createI18n(settingsMessages, 'en');
    const logger = makeLogger();
    const registration = {
        register: vi.fn(async (_payload: Record<string, unknown>) => ({ deviceId: 'eb-1', registrationState: 'OK' }))
    };
    const router = { goToState: vi.fn() };
    const device = {
        setAutoEnableNewDevicesAfterActivation: vi.fn(async () => ({ data: {} }))
    };
    const locale = {
        name: 'English',
        country: 'US',
        language: 'en',
        timezone: 'Europe/Berlin',
        clock24: true
    };
    const tosAvailable = options.tosAvailable !== false;
    const tosView = {
        licenseText: 'Terms of use eBlocker',
        licenseVersion: '1.0',
        licenseDate: Date.parse('2026-01-01')
    };
    const tosUnavailable = () => Promise.reject(new Error('TOS unavailable'));
    const ctx = {
        i18n,
        logger,
        notifications: { info: vi.fn(), error: vi.fn() },
        settings: {
            getSupportedLanguageList: vi.fn(() => [
                { id: 'en', name: 'en_US', languageName: 'English', translationKey: 'EN' },
                { id: 'de', name: 'de_DE', languageName: 'Deutsch', translationKey: 'DE' }
            ]),
            getLocale: vi.fn(() => ({ ...locale })),
            setLocale: vi.fn(async (next: Record<string, unknown>) => ({ ...next }))
        },
        timezone: {
            getRegions: vi.fn(async () => ({ data: ['Europe', 'America'] })),
            setRegionAndGetCities: vi.fn(async () => ({ data: ['Berlin'] })),
            splitTimezone: (value: string) => {
                const parts = value.split('/');
                if (parts.length === 1) {
                    return [parts[0]];
                }
                const region = parts.shift() as string;
                return [region, parts.join('/')];
            }
        },
        tos: {
            getTos: vi.fn(tosAvailable ? async () => tosView : tosUnavailable),
            getTosHtml: vi.fn(tosAvailable ? async () => tosView : tosUnavailable)
        },
        setup: {
            getInfo: vi.fn(async () => ({
                data: {
                    setupRequired: true,
                    registrationAvailable: options.registrationAvailable !== false,
                    localMode: options.localMode === true
                }
            }))
        },
        registration,
        router,
        dialogService: { confirm: vi.fn(async () => undefined) },
        device
    } as unknown as SettingsContext;
    return { ctx, registration, router, device };
}

function findButton(wrapper: VueWrapper, text: string) {
    const button = wrapper.findAll('button').find((candidate) => candidate.text().trim() === text);
    if (!button) {
        throw new Error('Button not found: ' + text + ' in ' + wrapper.text());
    }
    return button;
}

async function checkLabel(wrapper: VueWrapper, text: string) {
    const label = wrapper.findAll('label.settings-checkbox').find((candidate) => candidate.text().includes(text));
    if (!label) {
        throw new Error('Checkbox label not found: ' + text + ' in ' + wrapper.text());
    }
    await label.get('input').setValue(true);
}

describe('Settings activation wizard registration payload', () => {
    let wrapper: VueWrapper | undefined;

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.restoreAllMocks();
    });

    async function start(ctx: SettingsContext) {
        wrapper = mount(ActivationView, {
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await settle();
    }

    it('sends fallbackRegistration:true for the offline fallback path', async () => {
        const { ctx, registration, router } = makeActivationContext({
            registrationAvailable: false,
            tosAvailable: false
        });
        await start(ctx);

        await findButton(wrapper!, 'Continue').trigger('click');
        await settle();
        expect(wrapper!.text()).toContain('eBlocker activation service cannot be reached');

        await checkLabel(wrapper!, 'Continue without activation.');
        await findButton(wrapper!, 'Continue').trigger('click');
        await settle();

        await findButton(wrapper!, 'Set Timezone').trigger('click');
        await settle();
        await findButton(wrapper!, 'Continue').trigger('click');
        await settle();

        await wrapper!.get('input.settings-input').setValue('Offline eBlocker');
        await wrapper!.get('form').trigger('submit');
        await settle();

        expect(registration.register).toHaveBeenCalledTimes(1);
        const body = registration.register.mock.calls[0][0];
        expect(body).toMatchObject({
            fallbackRegistration: true,
            deviceName: 'Offline eBlocker'
        });
        expect(body).not.toHaveProperty('fallback');
        expect(router.goToState).toHaveBeenCalledWith('activationfinish', { postRegistrationInformation: undefined });
    });

    it('uses only the local license path without license key, email or TOS requests', async () => {
        const { ctx, registration, router, device } = makeActivationContext({
            localMode: true,
            registrationAvailable: false,
            tosAvailable: false
        });
        await start(ctx);
        expect(ctx.tos.getTos).not.toHaveBeenCalled();
        expect(ctx.tos.getTosHtml).not.toHaveBeenCalled();
        expect(wrapper!.findAll('.settings-dialog-tab').map((tab) => tab.text())).not.toContain('License Agreement');

        await findButton(wrapper!, 'Continue').trigger('click');
        await settle();

        await findButton(wrapper!, 'Set Timezone').trigger('click');
        await settle();
        await findButton(wrapper!, 'Continue').trigger('click');
        await settle();

        await wrapper!.get('input.settings-input').setValue('Local eBlocker');
        await wrapper!.get('form').trigger('submit');
        await settle();

        expect(device.setAutoEnableNewDevicesAfterActivation).not.toHaveBeenCalled();
        await wrapper!.get('form').trigger('submit');
        await settle();

        expect(wrapper!.text()).toContain('A local eBlocker Family Lifetime license will be activated');
        expect(wrapper!.find('input[type="text"]').exists()).toBe(false);
        await wrapper!.get('form').trigger('submit');
        await settle();

        expect(registration.register).toHaveBeenCalledTimes(1);
        const body = registration.register.mock.calls[0][0];
        expect(body).toEqual({
            deviceName: 'Local eBlocker',
            fallbackRegistration: true
        });
        expect(body).not.toHaveProperty('licenseKey');
        expect(body).not.toHaveProperty('emailAddress');
        expect(body).not.toHaveProperty('tosVersion');
        expect(ctx.tos.getTos).not.toHaveBeenCalled();
        expect(ctx.tos.getTosHtml).not.toHaveBeenCalled();
        expect(router.goToState).toHaveBeenCalledWith('activationfinish', { postRegistrationInformation: undefined });
    });

    it('keeps normal registration unchanged and does not send fallbackRegistration', async () => {
        const { ctx, registration, router, device } = makeActivationContext({
            registrationAvailable: true,
            tosAvailable: true
        });
        await start(ctx);

        await findButton(wrapper!, 'Continue').trigger('click');
        await settle();

        await checkLabel(wrapper!, 'I have read and I agree');
        await findButton(wrapper!, 'Continue').trigger('click');
        await settle();

        await findButton(wrapper!, 'Set Timezone').trigger('click');
        await settle();
        await findButton(wrapper!, 'Continue').trigger('click');
        await settle();

        await wrapper!.get('input.settings-input').setValue('Normal eBlocker');
        await wrapper!.get('form').trigger('submit');
        await settle();
        expect(registration.register).not.toHaveBeenCalled();

        // Auto-enable new devices step keeps the default (disabled) choice.
        await wrapper!.get('form').trigger('submit');
        await settle();
        expect(device.setAutoEnableNewDevicesAfterActivation).toHaveBeenCalledWith(false);

        await wrapper!.get('form').trigger('submit');
        await settle();

        expect(registration.register).toHaveBeenCalledTimes(1);
        const body = registration.register.mock.calls[0][0];
        expect(body).toEqual({
            licenseKey: 'FAMLFT-OPENSOURCE',
            emailAddress: '',
            deviceName: 'Normal eBlocker',
            tosVersion: '1.0'
        });
        expect(body).not.toHaveProperty('fallbackRegistration');
        expect(body).not.toHaveProperty('fallback');
        expect(router.goToState).toHaveBeenCalledWith('activationfinish', { postRegistrationInformation: undefined });
    });
});
