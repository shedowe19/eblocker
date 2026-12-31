import { describe, expect, it, vi } from 'vitest';
import { flushPromises, mount } from '@vue/test-utils';
import SslFailsPage from '../settings/components/pages/SslFailsPage.vue';
import { settingsContextKey } from '../settings/context';

async function setup() {
    const toggle = vi.fn().mockResolvedValue({});
    const error = vi.fn();
    const modules = ['Alpha', 'Beta'].map((name, id) => ({ id, name, enabled: false }));
    const wrapper = mount(SslFailsPage, {
        global: {
            stubs: { HelpIcon: true, SafeRichText: true },
            provide: {
                [settingsContextKey as symbol]: {
                    i18n: { t: (key: string) => key },
                    notifications: { error },
                    router: { setDynamicFlags: vi.fn() },
                    ssl: {
                        getSslErrorRecordingEnabled: async () => ({}),
                        getSslSettings: () => ({ recordingEnabled: true })
                    },
                    trustedApps: { getAll: async () => ({ data: modules }), toggleAppModule: toggle },
                    sslSuggestions: { loadSuggestions: async () => ({ modules, domainsIps: [] }) }
                }
            }
        }
    });
    await flushPromises();
    await wrapper.get('.settings-action-bar .eb-button-flat').trigger('click');
    const check = (name: string) => wrapper.get<HTMLInputElement>('input[aria-label="' + name + '"]');
    const save = () => wrapper.get<HTMLButtonElement>('.settings-action-bar .eb-button-primary');
    return { wrapper, check, save, toggle, error };
}

describe('HTTPS suggested apps', () => {
    it('only enables visible selected apps', async () => {
        const { wrapper, check, save, toggle } = await setup();
        await check('Alpha').setValue(true);
        await wrapper.get('input[type="search"]').setValue('Beta');
        expect(save().element.disabled).toBe(true);
        await check('Beta').setValue(true);
        await save().trigger('click');
        await flushPromises();
        expect(toggle).toHaveBeenCalledTimes(1);
        expect(toggle).toHaveBeenCalledWith(expect.objectContaining({ name: 'Beta', enabled: true }));
        wrapper.unmount();
    });

    it('keeps failed apps retryable and does not resubmit successful ones', async () => {
        const { wrapper, check, save, toggle, error } = await setup();
        toggle.mockRejectedValueOnce(new Error('save failed'));
        await check('Alpha').setValue(true);
        await check('Beta').setValue(true);
        await save().trigger('click');
        await flushPromises();
        expect(error).toHaveBeenCalledOnce();
        expect(check('Alpha').element.checked).toBe(true);
        expect(check('Alpha').element.disabled).toBe(false);
        expect(check('Beta').element.disabled).toBe(true);
        await save().trigger('click');
        await flushPromises();
        expect(toggle).toHaveBeenCalledTimes(3);
        expect(toggle).toHaveBeenLastCalledWith(expect.objectContaining({ name: 'Alpha' }));
        expect(check('Alpha').element.disabled).toBe(true);
        wrapper.unmount();
    });

    it('waits for confirmation and prevents duplicate submits', async () => {
        const { wrapper, check, save, toggle } = await setup();
        let finish!: () => void;
        toggle.mockReturnValueOnce(new Promise<void>((resolve) => { finish = resolve; }));
        await check('Alpha').setValue(true);
        await save().trigger('click');
        expect(save().element.disabled).toBe(true);
        expect(wrapper.find('.settings-status-ok').exists()).toBe(false);
        await save().trigger('click');
        expect(toggle).toHaveBeenCalledOnce();
        finish();
        await flushPromises();
        expect(wrapper.find('.settings-status-ok').exists()).toBe(true);
        wrapper.unmount();
    });
});
