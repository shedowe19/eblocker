/*
 * Copyright 2026 eBlocker Open Source GmbH
 * Licensed under the EUPL, Version 1.2
 */
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount } from '@vue/test-utils';
import { nextTick } from 'vue';
import ThemeSwitcher from '../shared/components/ThemeSwitcher.vue';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import {
    THEME_COOKIE_NAME,
    THEME_STORAGE_KEY,
    resetThemeForTests,
    useTheme
} from '../shared/theme';

const testDir = dirname(fileURLToPath(import.meta.url));
const initScript = readFileSync(resolve(testDir, '../shared/theme-init.js'), 'utf8');

function runBootstrap(options: { cookie?: string; storage?: string | null; prefersDark?: boolean }): {
    attributes: Record<string, string>;
    colorScheme: string;
} {
    const attributes: Record<string, string> = {};
    const root = {
        style: { colorScheme: '' },
        setAttribute(name: string, value: string) {
            attributes[name] = value;
        }
    };
    const sandbox = {
        document: { cookie: options.cookie || '', documentElement: root },
        window: {
            localStorage: { getItem: () => options.storage === undefined ? null : options.storage },
            matchMedia: () => ({ matches: options.prefersDark === true })
        }
    };
    vm.runInNewContext(initScript, sandbox);
    return { attributes, colorScheme: root.style.colorScheme };
}

function installMatchMedia(prefersDark: boolean): { setMatches: (value: boolean) => void } {
    const listeners: Array<(event: { matches: boolean }) => void> = [];
    const query = {
        matches: prefersDark,
        addEventListener: (_type: string, listener: (event: { matches: boolean }) => void) => listeners.push(listener),
        removeEventListener: (_type: string, listener: (event: { matches: boolean }) => void) => {
            const index = listeners.indexOf(listener);
            if (index !== -1) {
                listeners.splice(index, 1);
            }
        }
    };
    Object.defineProperty(window, 'matchMedia', {
        configurable: true,
        writable: true,
        value: vi.fn(() => query)
    });
    return {
        setMatches(value: boolean) {
            query.matches = value;
            listeners.slice().forEach((listener) => listener({ matches: value }));
        }
    };
}

function clearState(): void {
    resetThemeForTests();
    localStorage.clear();
    document.cookie = THEME_COOKIE_NAME + '=; Path=/; Max-Age=0';
    document.documentElement.removeAttribute('data-theme');
    document.documentElement.removeAttribute('data-theme-preference');
    document.documentElement.style.colorScheme = '';
}

describe('early theme bootstrap script', () => {
    it('is referenced as a classic same-origin script by every SPA entry page', () => {
        ['settings', 'dashboard', 'setup', 'advice', 'controlbar'].forEach((app) => {
            const html = readFileSync(resolve(testDir, '../' + app + '/index.html'), 'utf8');
            expect(html).toContain('<script src="/theme-init.js"></script>');
            expect(html).not.toMatch(/<script(?![^>]*\bsrc=)[^>]*>/i);
        });
    });

    it('uses a dark cookie before first paint', () => {
        const result = runBootstrap({ cookie: 'foo=1; eblocker-theme=dark', prefersDark: false });
        expect(result.attributes['data-theme']).toBe('dark');
        expect(result.attributes['data-theme-preference']).toBe('dark');
        expect(result.colorScheme).toBe('dark');
    });

    it('uses localStorage when no cookie exists', () => {
        const result = runBootstrap({ storage: 'dark', prefersDark: false });
        expect(result.attributes['data-theme']).toBe('dark');
        expect(result.attributes['data-theme-preference']).toBe('dark');
    });

    it('defaults to system and follows prefers-color-scheme', () => {
        expect(runBootstrap({ prefersDark: true }).attributes['data-theme']).toBe('dark');
        expect(runBootstrap({ prefersDark: false }).attributes['data-theme']).toBe('light');
        expect(runBootstrap({ cookie: 'eblocker-theme=light', prefersDark: true }).attributes['data-theme']).toBe('light');
    });

    it('ignores invalid stored values and falls back to system', () => {
        const invalid = runBootstrap({ cookie: 'eblocker-theme=neon', storage: 'bogus', prefersDark: true });
        expect(invalid.attributes['data-theme-preference']).toBe('system');
        expect(invalid.attributes['data-theme']).toBe('dark');
    });

    it('does not modify localStorage or cookies while bootstrapping', () => {
        expect(initScript).not.toContain('setItem');
        expect(initScript).not.toContain('document.cookie =');
        expect(initScript).not.toMatch(/<script/i);
    });
});

describe('ThemeSwitcher', () => {
    let media: { setMatches: (value: boolean) => void };

    beforeEach(() => {
        clearState();
        media = installMatchMedia(false);
    });
    afterEach(() => {
        vi.restoreAllMocks();
        clearState();
    });

    it('renders an accessible trigger with DE labels and all three options', async () => {
        const i18n = createI18n(settingsMessages, 'de');
        const wrapper = mount(ThemeSwitcher, { props: { i18n } });
        const trigger = wrapper.get('.theme-switcher-trigger');
        expect(trigger.attributes('aria-label')).toBe('Farbschema: System');
        expect(trigger.attributes('aria-haspopup')).toBe('menu');
        expect(trigger.attributes('aria-expanded')).toBe('false');
        expect(trigger.text()).toContain('System');

        await trigger.trigger('click');
        const options = wrapper.findAll('[role="menuitemradio"]');
        expect(options.map((option) => option.find('.theme-switcher-option-label').text())).toEqual(['Hell', 'Dunkel', 'System']);
        expect(options.map((option) => option.attributes('aria-checked'))).toEqual(['false', 'false', 'true']);
        expect(wrapper.get('[role="menu"]').attributes('aria-label')).toBe('Farbschema');
        wrapper.unmount();
    });

    it('applies and persists an explicit choice from the menu and updates the trigger', async () => {
        const i18n = createI18n(settingsMessages, 'en');
        const wrapper = mount(ThemeSwitcher, { props: { i18n } });
        await wrapper.get('.theme-switcher-trigger').trigger('click');
        await wrapper.findAll('[role="menuitemradio"]')[1].trigger('click');
        await nextTick();

        expect(useTheme().preference.value).toBe('dark');
        expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
        expect(document.documentElement.getAttribute('data-theme-preference')).toBe('dark');
        expect(document.cookie).toContain('eblocker-theme=dark');
        expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark');
        expect(wrapper.find('[role="menu"]').exists()).toBe(false);
        expect(wrapper.get('.theme-switcher-trigger').attributes('aria-label')).toBe('Color scheme: Dark');
        expect(wrapper.get('.theme-switcher-trigger').text()).toContain('Dark');
        wrapper.unmount();
    });

    it('supports keyboard navigation, selection and Escape', async () => {
        const i18n = createI18n(settingsMessages, 'en');
        const wrapper = mount(ThemeSwitcher, { props: { i18n }, attachTo: document.body });
        const trigger = wrapper.get('.theme-switcher-trigger');
        await trigger.trigger('keydown', { key: 'ArrowDown' });
        await nextTick();
        const options = wrapper.findAll('[role="menuitemradio"]');
        expect(document.activeElement).toBe(options[0].element);

        await wrapper.get('[role="menu"]').trigger('keydown', { key: 'ArrowDown' });
        expect(document.activeElement).toBe(options[1].element);
        await wrapper.get('[role="menu"]').trigger('keydown', { key: 'ArrowUp' });
        expect(document.activeElement).toBe(options[0].element);
        await wrapper.get('[role="menu"]').trigger('keydown', { key: 'End' });
        expect(document.activeElement).toBe(options[2].element);

        await wrapper.get('[role="menu"]').trigger('keydown', { key: 'Escape' });
        await nextTick();
        expect(wrapper.find('[role="menu"]').exists()).toBe(false);
        expect(document.activeElement).toBe(trigger.element);

        await trigger.trigger('click');
        await nextTick();
        const darkOption = wrapper.findAll('[role="menuitemradio"]')[1];
        await darkOption.trigger('keydown', { key: 'Enter' });
        await darkOption.trigger('click');
        await nextTick();
        expect(useTheme().preference.value).toBe('dark');
        wrapper.unmount();
    });

    it('reflects external theme changes while mounted and follows system changes', async () => {
        const i18n = createI18n(settingsMessages, 'de');
        const wrapper = mount(ThemeSwitcher, { props: { i18n } });
        media.setMatches(true);
        await nextTick();
        expect(useTheme().resolved.value).toBe('dark');
        expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
        expect(wrapper.get('.theme-switcher-trigger').attributes('aria-label')).toBe('Farbschema: System');

        document.cookie = THEME_COOKIE_NAME + '=light; Path=/';
        window.dispatchEvent(new Event('focus'));
        await nextTick();
        expect(useTheme().resolved.value).toBe('light');
        expect(wrapper.get('.theme-switcher-trigger').attributes('aria-label')).toBe('Farbschema: Hell');
        media.setMatches(true);
        expect(useTheme().resolved.value).toBe('light');
        wrapper.unmount();
    });
});
