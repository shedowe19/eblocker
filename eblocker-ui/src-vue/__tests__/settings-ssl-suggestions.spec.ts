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
});
