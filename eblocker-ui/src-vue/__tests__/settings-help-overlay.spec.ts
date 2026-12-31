import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import HelpOverlay from '../settings/components/HelpOverlay.vue';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings } from './settings-helpers';

function read(relativePath: string): string {
    return readFileSync(new URL(relativePath, import.meta.url), 'utf8');
}

function setScrollY(value: number): void {
    Object.defineProperty(window, 'scrollY', { value, configurable: true, writable: true });
}

function stubMatchMedia(options: { mobile?: boolean; reducedMotion?: boolean }): void {
    const implementation = (query: string) => ({
        matches: query.includes('prefers-reduced-motion')
            ? options.reducedMotion === true
            : query.includes('max-width: 599px')
                ? options.mobile === true
                : false,
        media: query,
        onchange: null,
        addEventListener: () => undefined,
        removeEventListener: () => undefined,
        addListener: () => undefined,
        removeListener: () => undefined,
        dispatchEvent: () => false
    });
    Object.defineProperty(window, 'matchMedia', { value: implementation, configurable: true, writable: true });
}

function dispatchKey(target: EventTarget, key: string, options: KeyboardEventInit = {}): void {
    target.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...options }));
}

describe('Contextual help overlay component', () => {
    let wrapper: VueWrapper | undefined;
    let originalMatchMedia: typeof window.matchMedia | undefined;

    beforeEach(() => {
        originalMatchMedia = window.matchMedia;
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
        document.body.innerHTML = '';
        document.documentElement.style.overflow = '';
        document.documentElement.style.scrollbarGutter = '';
        setScrollY(0);
        if (originalMatchMedia === undefined) {
            delete (window as unknown as Record<string, unknown>).matchMedia;
        } else {
            Object.defineProperty(window, 'matchMedia', { value: originalMatchMedia, configurable: true, writable: true });
        }
        vi.restoreAllMocks();
        vi.unstubAllGlobals();
    });

    function mountOverlay(options: { language?: 'en' | 'de'; initialTopic?: string; contextLabel?: string } = {}) {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        const i18n = createI18n(settingsMessages, options.language || 'en');
        const onClose = vi.fn();
        wrapper = mount(HelpOverlay, {
            props: {
                i18n,
                initialTopic: options.initialTopic ?? 'devices',
                contextLabel: options.contextLabel ?? (options.language === 'de' ? 'Geräteliste' : 'Device list'),
                onClose
            },
            attachTo: document.body
        });
        return { i18n, onClose };
    }

    async function flush(): Promise<void> {
        await nextTick();
        await nextTick();
    }

    it('renders a right-side dialog with title focus, context label, live regions and a focus trap', async () => {
        mountOverlay();
        await flush();
        const panel = wrapper!.get('.side-overlay-panel');
        expect(panel.attributes('role')).toBe('dialog');
        expect(panel.attributes('aria-modal')).toBe('true');
        expect(panel.attributes('aria-labelledby')).toBe('help-overlay-title');
        const heading = panel.get('#help-overlay-title');
        expect(heading.element.tagName).toBe('H2');
        expect(heading.attributes('tabindex')).toBe('-1');
        expect(heading.text()).toBe('Help – Help for Device list');
        expect(heading.classes()).toContain('help-center-title');
        expect(wrapper!.get('.help-center-header').text()).toContain('Built-in help for Shedowe Edition');
        expect(wrapper!.get('.help-center-article h3').text()).toBe('Devices and network');
        expect(wrapper!.find('.help-center-back').exists()).toBe(false);
        expect(document.activeElement).toBe(heading.element);
        expect(document.documentElement.style.overflow).toBe('hidden');
        expect(document.documentElement.style.scrollbarGutter).toBe('stable');

        const liveRegions = wrapper!.findAll('[aria-live]');
        expect(liveRegions).toHaveLength(1);
        expect(liveRegions[0].element.tagName).toBe('H3');
        expect(liveRegions[0].attributes('aria-live')).toBe('polite');
        expect(wrapper!.find('.help-center-main').attributes('aria-live')).toBeUndefined();

        // Focus trap wraps from the last element to the first and back.
        const focusable = panel.findAll('button, input, a[href]').filter((item) => !item.attributes('disabled'));
        const first = focusable[0];
        const last = focusable[focusable.length - 1];
        (first.element as HTMLElement).focus();
        dispatchKey(first.element, 'Tab', { shiftKey: true });
        expect(document.activeElement).toBe(last.element);
        dispatchKey(last.element, 'Tab');
        expect(document.activeElement).toBe(first.element);

        // Escape closes even when the search field has focus.
        const search = wrapper!.get('.help-center-search-input');
        (search.element as HTMLInputElement).focus();
        dispatchKey(search.element, 'Escape');
        expect(wrapper!.emitted('close')).toHaveLength(1);
    });

    it('keeps internal topic history, back navigation, search and quick answers, clearing search on topic change', async () => {
        const { onClose } = mountOverlay({ initialTopic: 'devices' });
        await flush();
        const topicButton = (label: string) => wrapper!.findAll('.help-center-topic')
            .find((button) => button.text().trim() === label)!;
        const articleTitle = () => wrapper!.get('.help-center-article h3').text();

        await topicButton('DNS firewall').trigger('click');
        expect(articleTitle()).toBe('DNS firewall');
        expect(wrapper!.get('.help-center-back').text()).toContain('Back');
        expect(wrapper!.get('.help-center-topic.is-active').text()).toBe('DNS firewall');

        const related = wrapper!.findAll('.help-center-related-topic')
            .find((button) => button.text().trim() === 'Ad, tracker and malware blockers')!;
        await related.trigger('click');
        expect(articleTitle()).toBe('Ad, tracker and malware blockers');
        await wrapper!.get('.help-center-back').trigger('click');
        expect(articleTitle()).toBe('DNS firewall');
        await wrapper!.get('.help-center-back').trigger('click');
        expect(articleTitle()).toBe('Devices and network');
        expect(wrapper!.find('.help-center-back').exists()).toBe(false);
        expect(onClose).not.toHaveBeenCalled();

        const search = wrapper!.get('.help-center-search-input');
        await search.setValue('restore');
        const resultsHeading = wrapper!.get('.help-center-results h3');
        expect(resultsHeading.text()).toBe('1 matching topic');
        expect(resultsHeading.attributes('aria-live')).toBe('polite');
        expect(wrapper!.findAll('[aria-live]')).toHaveLength(1);
        await wrapper!.get('.help-center-result').trigger('click');
        expect(articleTitle()).toBe('Backup and restore');
        expect((wrapper!.get('.help-center-search-input').element as HTMLInputElement).value).toBe('');
        expect(wrapper!.find('.help-center-back').exists()).toBe(true);
        await wrapper!.get('.help-center-back').trigger('click');
        expect(articleTitle()).toBe('Devices and network');

        // Quick answers stay in the search index and open when selected via a search result.
        await search.setValue('percentage');
        await wrapper!.get('.help-center-result').trigger('click');
        const details = wrapper!.get('.ng-quick-answers details');
        expect(details.text()).toContain('percentage');
        expect((details.element as HTMLDetailsElement).open).toBe(true);
        await details.get('summary').trigger('click');
        expect((details.element as HTMLDetailsElement).open).toBe(false);

        // Switching topics clears an active search, and the clear button empties the query.
        await search.setValue('dns');
        expect((search.element as HTMLInputElement).value).toBe('dns');
        await topicButton('Devices and network').trigger('click');
        expect((wrapper!.get('.help-center-search-input').element as HTMLInputElement).value).toBe('');
        await search.setValue('certificate');
        await wrapper!.get('.help-center-search-clear').trigger('click');
        expect(wrapper!.find('.help-center-search-clear').exists()).toBe(false);
        expect(articleTitle()).toBe('Devices and network');

        // Resetting the initial topic prop returns to the route topic and clears history.
        await topicButton('DNS firewall').trigger('click');
        expect(wrapper!.find('.help-center-back').exists()).toBe(true);
        await wrapper!.setProps({ initialTopic: 'dns', resetKey: 1 });
        expect(articleTitle()).toBe('DNS firewall');
        expect(wrapper!.find('.help-center-back').exists()).toBe(false);
        expect((wrapper!.get('.help-center-search-input').element as HTMLInputElement).value).toBe('');
    });

    it('closes via backdrop and close button, restores scroll lock, scroll position and opener focus', async () => {
        const opener = document.createElement('button');
        opener.textContent = 'Opener';
        document.body.appendChild(opener);
        opener.focus();
        setScrollY(240);
        const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => undefined);
        const { onClose } = mountOverlay();
        await flush();
        expect(document.activeElement).toBe(wrapper!.get('#help-overlay-title').element);
        expect(document.documentElement.style.overflow).toBe('hidden');

        await wrapper!.get('.side-overlay-backdrop').trigger('click');
        expect(onClose).toHaveBeenCalledTimes(1);

        wrapper!.unmount();
        wrapper = undefined;
        expect(document.documentElement.style.overflow).toBe('');
        expect(document.documentElement.style.scrollbarGutter).toBe('');
        expect(scrollTo).toHaveBeenCalledWith(0, 240);
        expect(document.activeElement).toBe(opener);

        // Close button closes too.
        wrapper = mount(HelpOverlay, {
            props: { i18n: createI18n(settingsMessages, 'en'), initialTopic: 'devices', contextLabel: 'Device list' },
            attachTo: document.body
        });
        await flush();
        await wrapper.get('.help-center-close').trigger('click');
        expect(wrapper.emitted('close')).toHaveLength(1);
        wrapper.unmount();
        wrapper = undefined;

        // A route change while open closes without restoring the old scroll position.
        setLocation('/settings/#!/devices/list');
        setScrollY(220);
        scrollTo.mockClear();
        opener.focus();
        wrapper = mount(HelpOverlay, {
            props: { i18n: createI18n(settingsMessages, 'en'), initialTopic: 'devices', contextLabel: 'Device list' },
            attachTo: document.body
        });
        await flush();
        setLocation('/settings/#!/devices/discovery');
        wrapper.unmount();
        wrapper = undefined;
        expect(scrollTo).not.toHaveBeenCalled();
        expect(document.documentElement.style.overflow).toBe('');
        expect(document.activeElement).toBe(opener);

        // If the opener disappeared, focus falls back to the toolbar help button.
        setLocation('/settings/#!/devices/list');
        const toolbarButton = document.createElement('button');
        toolbarButton.setAttribute('data-help-toolbar-button', '');
        document.body.appendChild(toolbarButton);
        opener.focus();
        wrapper = mount(HelpOverlay, {
            props: { i18n: createI18n(settingsMessages, 'en'), initialTopic: 'devices', contextLabel: 'Device list' },
            attachTo: document.body
        });
        await flush();
        opener.remove();
        wrapper.unmount();
        wrapper = undefined;
        expect(document.activeElement).toBe(toolbarButton);
    });

    it('disables the slide and fade animations for reduced motion and follows the overlay CSS contract', async () => {
        stubMatchMedia({ reducedMotion: true });
        mountOverlay();
        await flush();
        expect(wrapper!.get('.side-overlay').classes()).toContain('is-reduced-motion');

        const css = read('../settings/styles/settings.css');
        const overlayRule = css.match(/\.side-overlay\s*\{([^}]*)\}/);
        expect(overlayRule).not.toBeNull();
        expect(overlayRule![1]).toMatch(/position:\s*fixed/);
        expect(overlayRule![1]).toMatch(/inset:\s*0/);
        expect(overlayRule![1]).toMatch(/z-index:\s*90/);
        const panelRule = css.match(/\.side-overlay-panel\s*\{([^}]*)\}/);
        expect(panelRule).not.toBeNull();
        expect(panelRule![1]).toMatch(/width:\s*min\(560px,\s*92vw\)/);
        expect(panelRule![1]).toMatch(/height:\s*100dvh/);
        expect(panelRule![1]).toMatch(/animation:\s*side-overlay-slide\s+200ms\s+ease-out/);
        const backdropRule = css.match(/\.side-overlay-backdrop\s*\{([^}]*)\}/);
        expect(backdropRule).not.toBeNull();
        expect(backdropRule![1]).toContain('var(--eb-overlay-backdrop, rgba(0, 0, 0, 0.55))');
        expect(backdropRule![1]).toMatch(/animation:\s*side-overlay-fade\s+150ms\s+ease-out/);
        expect(css).toContain('@keyframes side-overlay-slide');
        expect(css).toMatch(/@keyframes side-overlay-slide\s*\{\s*from\s*\{\s*transform:\s*translateX\(100%\)/);
        expect(css).toMatch(/@media \(prefers-reduced-motion: reduce\)\s*\{[\s\S]*?\.side-overlay-panel,\s*\.side-overlay-backdrop\s*\{\s*animation:\s*none/);
        expect(css).toMatch(/\.side-overlay\.is-reduced-motion \.side-overlay-panel,\s*\.side-overlay\.is-reduced-motion \.side-overlay-backdrop\s*\{\s*animation:\s*none/);
        const mobileBlock = css.slice(css.indexOf('@media (max-width: 599px)', css.indexOf('.side-overlay-panel')));
        expect(mobileBlock).toMatch(/\.side-overlay-panel\s*\{[\s\S]*?inset:\s*0/);
        expect(mobileBlock).toMatch(/\.side-overlay-panel\s*\{[\s\S]*?width:\s*100vw/);
        expect(mobileBlock).toMatch(/\.side-overlay-panel\s*\{[\s\S]*?height:\s*100dvh/);
        expect(mobileBlock).toMatch(/env\(safe-area-inset-top/);
        expect(mobileBlock).toMatch(/\.help-center-close\s*\{\s*width:\s*44px;\s*height:\s*44px/);
        const dialogBackdrop = css.match(/\.settings-dialog-backdrop\s*\{([^}]*)\}/);
        expect(dialogBackdrop![1]).toMatch(/z-index:\s*100/);
    });

    it('uses an accessible topics disclosure in mobile layout', async () => {
        stubMatchMedia({ mobile: true });
        mountOverlay();
        await flush();
        const toggle = wrapper!.get('.help-center-topics-toggle');
        expect(toggle.text()).toContain('Topics');
        expect(toggle.attributes('aria-expanded')).toBe('false');
        expect(toggle.attributes('aria-controls')).toBe('help-center-topics-nav');
        const nav = wrapper!.get('#help-center-topics-nav');
        expect((nav.element as HTMLElement).style.display).toBe('none');
        expect(wrapper!.get('.help-center-sidebar').classes()).toContain('is-empty');

        await toggle.trigger('click');
        expect(toggle.attributes('aria-expanded')).toBe('true');
        expect((nav.element as HTMLElement).style.display).not.toBe('none');
        expect(wrapper!.get('.help-center-sidebar').classes()).not.toContain('is-empty');

        const dns = wrapper!.findAll('.help-center-topic').find((button) => button.text().trim() === 'DNS firewall')!;
        await dns.trigger('click');
        expect(wrapper!.get('.help-center-article h3').text()).toBe('DNS firewall');
        expect(toggle.attributes('aria-expanded')).toBe('false');
        expect((nav.element as HTMLElement).style.display).toBe('none');

        const css = read('../settings/styles/settings.css');
        expect(css).toMatch(/@media \(max-width: 599px\)\s*\{[\s\S]*?\.help-center-topics-toggle\s*\{\s*display:\s*inline-flex/);
        expect(css).toMatch(/@media \(max-width: 599px\)\s*\{[\s\S]*?\.help-center-offline-hint\s*\{\s*display:\s*none/);
        expect(css).toMatch(/@media \(max-width: 599px\)\s*\{[\s\S]*?\.help-center-main\s*\{[\s\S]*?overflow-y:\s*auto/);
    });
});

const USERS = [
    { id: 2, name: 'Standard', userRole: 'OTHER', associatedProfileId: 1, system: true, nameKey: 'SHARED.USER.NAME.STANDARD_USER' },
    { id: 3, name: 'Alice', userRole: 'PARENT', associatedProfileId: 1, system: false, nameKey: 'PARENTAL_CONTROL_USER_NAME' }
];
const PROFILES = [{ id: 1, name: 'Kids' }];
const DEVICES = [
    {
        id: 1, name: 'Laptop', hostname: 'laptop.lan', vendor: 'Acme', hardwareAddress: 'aa:bb:cc:dd:ee:01',
        ipAddresses: ['192.168.3.50', 'fec0::50'], isOnline: true, enabled: true, paused: false,
        assignedUser: 3, operatingUser: 3, defaultSystemUser: 2, isCurrentDevice: true,
        sslEnabled: true, filterMode: 'AUTOMATIC', domainRecordingEnabled: false,
        useAnonymizationService: false, routeThroughTor: false, isEblocker: false, isGateway: false
    },
    {
        id: 2, name: 'Phone', hostname: 'phone.lan', vendor: 'PhoneCo', hardwareAddress: 'aa:bb:cc:dd:ee:02',
        ipAddresses: ['192.168.3.51'], isOnline: false, enabled: true, paused: false,
        assignedUser: 2, operatingUser: 2, defaultSystemUser: 2,
        sslEnabled: true, filterMode: 'AUTOMATIC', domainRecordingEnabled: false,
        useAnonymizationService: false, routeThroughTor: false, isEblocker: false, isGateway: false
    }
];

describe('Contextual help overlay integration in the settings app', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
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
        document.body.innerHTML = '';
        document.documentElement.style.overflow = '';
        document.documentElement.style.scrollbarGutter = '';
        setScrollY(0);
        setLocation('/settings/');
    });

    interface StartOptions {
        language?: 'en' | 'de';
        passwordRequired?: boolean;
        extraRoutes?: Record<string, MockHandler | MockResponseSpec>;
    }

    async function startApp(hash: string, options: StartOptions = {}) {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        setLocation('/settings/' + hash);
        const routes = {
            ...makeSettingsRoutes({
                devices: DEVICES, users: USERS, profiles: PROFILES,
                localeLanguage: options.language,
                passwordRequired: options.passwordRequired
            }),
            'GET /api/adminconsole/devices': () => ({ body: DEVICES }),
            'GET /api/adminconsole/network/dhcpstate': { body: true },
            'GET /api/adminconsole/useragent/list': { body: [] },
            'GET /api/adminconsole/ssl/status': { body: true },
            'GET /api/adminconsole/vpnHome/status': { body: { isRunning: false } },
            ...(options.extraRoutes || {})
        };
        const mock = createMockFetch(routes, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    async function flush(): Promise<void> {
        await nextTick();
        await nextTick();
    }

    it('shows the toolbar help button on content routes, opens the route topic, preserves search and scroll, and returns focus', async () => {
        await startApp('#!/devices/list');
        const helpButton = wrapper!.get('[data-help-toolbar-button]');
        expect(wrapper!.get('.settings-toolbar-actions').find('[data-help-toolbar-button]').exists()).toBe(true);
        expect(helpButton.attributes('title')).toBe('Help for this page');
        expect(helpButton.attributes('aria-label')).toBe('Help for this page');
        expect(helpButton.classes()).toContain('toolbar-help-button');

        const search = wrapper!.get('#device-search');
        await search.setValue('Laptop');
        setScrollY(180);
        const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => undefined);
        (helpButton.element as HTMLElement).focus();
        await helpButton.trigger('click');
        await settle();
        await flush();

        const panel = wrapper!.get('.side-overlay-panel');
        expect(panel.attributes('role')).toBe('dialog');
        expect(panel.attributes('aria-modal')).toBe('true');
        expect(wrapper!.get('.help-center-title').text()).toBe('Help – Help for Device list');
        expect(wrapper!.get('.help-center-article h3').text()).toBe('Devices and network');
        expect(document.documentElement.style.overflow).toBe('hidden');
        expect(document.activeElement).toBe(wrapper!.get('.help-center-title').element);
        // The page stays mounted as a sibling, keeping the search input value.
        expect((wrapper!.get('#device-search').element as HTMLInputElement).value).toBe('Laptop');

        await wrapper!.get('.help-center-close').trigger('click');
        await flush();
        expect(wrapper!.find('.side-overlay').exists()).toBe(false);
        expect(document.documentElement.style.overflow).toBe('');
        expect(scrollTo).toHaveBeenCalledWith(0, 180);
        expect(document.activeElement).toBe(helpButton.element);
        expect((wrapper!.get('#device-search').element as HTMLInputElement).value).toBe('Laptop');

        // The hamburger menu item calls the same openHelp and Escape closes the overlay.
        await wrapper!.get('.toolbar-menu-root button[aria-haspopup="menu"]').trigger('click');
        await nextTick();
        const helpItem = wrapper!.findAll('.toolbar-menu-item').find((item) => item.text().trim() === 'Help')!;
        await helpItem.trigger('click');
        await settle();
        await flush();
        expect(wrapper!.find('.side-overlay').exists()).toBe(true);
        expect(wrapper!.get('.help-center-article h3').text()).toBe('Devices and network');
        dispatchKey(window, 'Escape');
        await flush();
        expect(wrapper!.find('.side-overlay').exists()).toBe(false);
        expect(document.activeElement).toBe(helpButton.element);
    });

    it('shows the German context label for the device list and closes on Escape from search', async () => {
        await startApp('#!/devices/list', { language: 'de' });
        const helpButton = wrapper!.get('[data-help-toolbar-button]');
        expect(helpButton.attributes('title')).toBe('Hilfe zu dieser Seite');
        expect(helpButton.attributes('aria-label')).toBe('Hilfe zu dieser Seite');
        (helpButton.element as HTMLElement).focus();
        await helpButton.trigger('click');
        await settle();
        await flush();
        expect(wrapper!.get('.help-center-title').text()).toBe('Hilfe – Hilfe zu Geräteliste');
        expect(wrapper!.get('.help-center-article h3').text()).toBe('Geräte und Netzwerk');
        const search = wrapper!.get('.help-center-search-input');
        (search.element as HTMLInputElement).focus();
        dispatchKey(search.element, 'Escape');
        await flush();
        expect(wrapper!.find('.side-overlay').exists()).toBe(false);
        expect(document.activeElement).toBe(helpButton.element);
    });

    it('hides the toolbar help button on non-content routes such as auth and login', async () => {
        await startApp('#!/auth', {
            extraRoutes: {
                'GET /api/adminconsole/authentication/token/ADMINCONSOLE': { status: 500, body: 'failed' }
            }
        });
        expect(window.location.hash).toBe('#!/auth');
        expect(wrapper!.find('[data-help-toolbar-button]').exists()).toBe(false);
        expect(wrapper!.find('.toolbar-help-button').exists()).toBe(false);
        expect(wrapper!.find('.settings-toolbar').exists()).toBe(true);

        await startApp('#!/auth', { passwordRequired: true });
        expect(window.location.hash).toBe('#!/login');
        expect(wrapper!.find('[data-help-toolbar-button]').exists()).toBe(false);
        expect(wrapper!.find('.toolbar-help-button').exists()).toBe(false);

        await startApp('#!/devices/list');
        expect(wrapper!.find('[data-help-toolbar-button]').exists()).toBe(true);
    });

    it('opens the contextual overlay from an inline HelpIcon and returns focus to that icon', async () => {
        await startApp('#!/devices/list');
        const iconButton = wrapper!.get('.settings-devices-view .settings-help-icon-wrap .settings-help-button');
        (iconButton.element as HTMLElement).focus();
        await iconButton.trigger('click');
        await settle();
        await flush();
        expect(wrapper!.find('.side-overlay').exists()).toBe(true);
        expect(wrapper!.get('.help-center-article h3').text()).toBe('Devices and network');
        expect(wrapper!.get('.help-center-title').text()).toBe('Help – Help for Device list');
        // The mapped inline help opens the overlay, not the legacy information dialog.
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        await wrapper!.get('.help-center-close').trigger('click');
        await flush();
        expect(wrapper!.find('.side-overlay').exists()).toBe(false);
        expect(document.activeElement).toBe(iconButton.element);
    });

    it('closes the overlay when the route changes while open and skips scroll restoration', async () => {
        await startApp('#!/devices/list');
        setScrollY(150);
        const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => undefined);
        const helpButton = wrapper!.get('[data-help-toolbar-button]');
        (helpButton.element as HTMLElement).focus();
        await helpButton.trigger('click');
        await settle();
        await flush();
        expect(wrapper!.find('.side-overlay').exists()).toBe(true);

        const discoveryTab = wrapper!.findAll('.settings-tabs .settings-tab')
            .find((tab) => /discovery/i.test(tab.text()))!;
        await discoveryTab.trigger('click');
        await settleSettings();
        await flush();
        expect(window.location.hash).toBe('#!/devices/discovery');
        expect(wrapper!.find('.side-overlay').exists()).toBe(false);
        expect(document.documentElement.style.overflow).toBe('');
        expect(scrollTo).not.toHaveBeenCalled();
        expect(wrapper!.find('.settings-devices-discovery').exists()).toBe(true);
    });
});
