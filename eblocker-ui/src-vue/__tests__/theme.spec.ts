/*
 * Copyright 2026 eBlocker Open Source GmbH
 * Licensed under the EUPL, Version 1.2
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
    THEME_COOKIE_NAME,
    THEME_STORAGE_KEY,
    applyThemeAttributes,
    initTheme,
    normalizeThemePreference,
    parseCookiePreference,
    readThemeSource,
    resetThemeForTests,
    resolveTheme,
    serializeThemeCookie,
    setThemePreference,
    syncThemePreference,
    useTheme
} from '../shared/theme';

interface FakeMediaQuery {
    matches: boolean;
    listeners: Array<(event: { matches: boolean }) => void>;
    addEventListener: (type: string, listener: (event: { matches: boolean }) => void) => void;
    removeEventListener: (type: string, listener: (event: { matches: boolean }) => void) => void;
    setMatches: (value: boolean) => void;
}

function installMatchMedia(prefersDark: boolean): FakeMediaQuery {
    const listeners: Array<(event: { matches: boolean }) => void> = [];
    const query: FakeMediaQuery = {
        matches: prefersDark,
        listeners,
        addEventListener: (type, listener) => {
            if (type === 'change') {
                listeners.push(listener);
            }
        },
        removeEventListener: (type, listener) => {
            const index = listeners.indexOf(listener);
            if (type === 'change' && index !== -1) {
                listeners.splice(index, 1);
            }
        },
        setMatches: (value: boolean) => {
            query.matches = value;
            listeners.slice().forEach((listener) => listener({ matches: value }));
        }
    };
    Object.defineProperty(window, 'matchMedia', {
        configurable: true,
        writable: true,
        value: vi.fn(() => query)
    });
    return query;
}

function clearClientState(): void {
    resetThemeForTests();
    localStorage.clear();
    document.cookie = THEME_COOKIE_NAME + '=; Path=/; Max-Age=0';
    document.documentElement.removeAttribute('data-theme');
    document.documentElement.removeAttribute('data-theme-preference');
    document.documentElement.style.colorScheme = '';
}

describe('theme preference model', () => {
    it('normalizes valid preferences and rejects invalid values', () => {
        expect(normalizeThemePreference('light')).toBe('light');
        expect(normalizeThemePreference(' DARK ')).toBe('dark');
        expect(normalizeThemePreference('system')).toBe('system');
        expect(normalizeThemePreference('sepia')).toBeUndefined();
        expect(normalizeThemePreference(undefined)).toBeUndefined();
    });

    it('reads the theme cookie among unrelated cookies', () => {
        expect(parseCookiePreference('foo=bar; eblocker-theme=dark; other=1')).toBe('dark');
        expect(parseCookiePreference('eblocker-theme=light')).toBe('light');
        expect(parseCookiePreference('eblocker-theme=invalid')).toBeUndefined();
        expect(parseCookiePreference('')).toBeUndefined();
        expect(parseCookiePreference(undefined)).toBeUndefined();
    });

    it('serializes a host-wide, non-Secure, SameSite=Lax cookie', () => {
        const cookie = serializeThemeCookie('dark');
        expect(cookie).toContain('eblocker-theme=dark');
        expect(cookie).toContain('Path=/');
        expect(cookie).toContain('SameSite=Lax');
        expect(cookie).not.toContain('Secure');
        expect(cookie).not.toContain('Domain=');
    });

    it('prefers the cookie over localStorage and falls back to localStorage and system', () => {
        expect(readThemeSource('eblocker-theme=dark', 'light')).toEqual({ preference: 'dark', source: 'cookie' });
        expect(readThemeSource('', 'light')).toEqual({ preference: 'light', source: 'storage' });
        expect(readThemeSource('', null)).toEqual({ preference: 'system', source: 'default' });
        expect(readThemeSource('eblocker-theme=bogus', 'dark')).toEqual({ preference: 'dark', source: 'storage' });
    });

    it('resolves system from prefers-color-scheme while explicit choices override it', () => {
        expect(resolveTheme('system', true)).toBe('dark');
        expect(resolveTheme('system', false)).toBe('light');
        expect(resolveTheme('light', true)).toBe('light');
        expect(resolveTheme('dark', false)).toBe('dark');
    });

    it('applies resolved theme and preference attributes to the root element', () => {
        const resolved = applyThemeAttributes(document, 'system', true);
        expect(resolved).toBe('dark');
        expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
        expect(document.documentElement.getAttribute('data-theme-preference')).toBe('system');
        expect(document.documentElement.style.colorScheme).toBe('dark');
    });
});

describe('theme store lifecycle', () => {
    beforeEach(clearClientState);
    afterEach(clearClientState);

    it('defaults to system and follows prefers-color-scheme', () => {
        const media = installMatchMedia(true);
        initTheme();
        expect(useTheme().preference.value).toBe('system');
        expect(useTheme().resolved.value).toBe('dark');
        expect(document.documentElement.getAttribute('data-theme')).toBe('dark');

        media.setMatches(false);
        expect(useTheme().resolved.value).toBe('light');
        expect(document.documentElement.getAttribute('data-theme')).toBe('light');
        expect(document.documentElement.getAttribute('data-theme-preference')).toBe('system');
    });

    it('persists explicit choices to cookie and localStorage and overrides system changes', () => {
        const media = installMatchMedia(true);
        initTheme();
        setThemePreference('light');
        expect(document.cookie).toContain('eblocker-theme=light');
        expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('light');
        expect(document.documentElement.getAttribute('data-theme')).toBe('light');
        media.setMatches(true);
        expect(document.documentElement.getAttribute('data-theme')).toBe('light');

        setThemePreference('dark');
        media.setMatches(false);
        expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
        expect(document.documentElement.getAttribute('data-theme-preference')).toBe('dark');
    });

    it('restores the preference from the host-wide cookie on a fresh app start', () => {
        installMatchMedia(false);
        document.cookie = serializeThemeCookie('dark');
        initTheme();
        expect(useTheme().preference.value).toBe('dark');
        expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
    });

    it('falls back to localStorage when the cookie is unavailable', () => {
        installMatchMedia(false);
        localStorage.setItem(THEME_STORAGE_KEY, 'dark');
        initTheme();
        expect(useTheme().preference.value).toBe('dark');
        expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
    });

    it('syncs from storage events within the same origin', () => {
        installMatchMedia(false);
        initTheme();
        setThemePreference('light');
        const event = new StorageEvent('storage', { key: THEME_STORAGE_KEY, newValue: 'dark' });
        window.dispatchEvent(event);
        expect(useTheme().preference.value).toBe('dark');
        expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
    });

    it('picks up a cookie changed by another port/SPA on focus', () => {
        installMatchMedia(false);
        initTheme();
        setThemePreference('light');
        document.cookie = serializeThemeCookie('dark');
        window.dispatchEvent(new Event('focus'));
        expect(useTheme().preference.value).toBe('dark');
        expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
        expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark');
    });

    it('syncThemePreference refreshes from the cookie', () => {
        installMatchMedia(false);
        initTheme();
        document.cookie = serializeThemeCookie('dark');
        syncThemePreference();
        expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
    });
});
