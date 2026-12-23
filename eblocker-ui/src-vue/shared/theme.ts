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
import { readonly, ref } from 'vue';

export type ThemePreference = 'light' | 'dark' | 'system';
export type ResolvedTheme = 'light' | 'dark';

export const THEME_COOKIE_NAME = 'eblocker-theme';
export const THEME_STORAGE_KEY = 'eblocker.theme';
export const THEME_COOKIE_MAX_AGE = 365 * 24 * 60 * 60;
export const THEME_CHANGE_EVENT = 'eblocker-theme-change';
export const THEME_MEDIA_QUERY = '(prefers-color-scheme: dark)';

const VALID_PREFERENCES: ThemePreference[] = ['light', 'dark', 'system'];

export interface ThemeSource {
    preference: ThemePreference;
    source: 'cookie' | 'storage' | 'default';
}

export function normalizeThemePreference(value: unknown): ThemePreference | undefined {
    if (typeof value !== 'string') {
        return undefined;
    }
    const candidate = value.trim().toLowerCase() as ThemePreference;
    return VALID_PREFERENCES.indexOf(candidate) !== -1 ? candidate : undefined;
}

export function parseCookiePreference(cookieHeader: string | undefined | null): ThemePreference | undefined {
    if (!cookieHeader) {
        return undefined;
    }
    const parts = cookieHeader.split(';');
    for (let i = 0; i < parts.length; i++) {
        const part = parts[i].trim();
        const separator = part.indexOf('=');
        if (separator === -1) {
            continue;
        }
        if (part.slice(0, separator).trim() === THEME_COOKIE_NAME) {
            const raw = part.slice(separator + 1).trim();
            try {
                return normalizeThemePreference(decodeURIComponent(raw));
            } catch (e) {
                return normalizeThemePreference(raw);
            }
        }
    }
    return undefined;
}

export function serializeThemeCookie(preference: ThemePreference): string {
    // Deliberately host-wide (Path=/, no Domain, no Secure) so the settings
    // console on :3443 and the dashboard/controlbar on :3000 share it.
    return THEME_COOKIE_NAME + '=' + encodeURIComponent(preference)
        + '; Path=/; Max-Age=' + THEME_COOKIE_MAX_AGE + '; SameSite=Lax';
}

export function resolveTheme(preference: ThemePreference, prefersDark: boolean): ResolvedTheme {
    if (preference === 'dark') {
        return 'dark';
    }
    if (preference === 'light') {
        return 'light';
    }
    return prefersDark ? 'dark' : 'light';
}

export function readThemeSource(cookieHeader: string | null | undefined, storageValue: string | null | undefined): ThemeSource {
    const fromCookie = parseCookiePreference(cookieHeader);
    if (fromCookie) {
        return { preference: fromCookie, source: 'cookie' };
    }
    const fromStorage = normalizeThemePreference(storageValue);
    if (fromStorage) {
        return { preference: fromStorage, source: 'storage' };
    }
    return { preference: 'system', source: 'default' };
}

export function applyThemeAttributes(document: Document, preference: ThemePreference, prefersDark: boolean): ResolvedTheme {
    const resolved = resolveTheme(preference, prefersDark);
    const root = document.documentElement;
    if (root) {
        root.setAttribute('data-theme', resolved);
        root.setAttribute('data-theme-preference', preference);
        root.style.colorScheme = resolved;
    }
    return resolved;
}

const preferenceRef = ref<ThemePreference>('system');
const resolvedRef = ref<ResolvedTheme>('light');
let initialized = false;
let activeWindow: Window | undefined;
let activeDocument: Document | undefined;
let mediaQuery: MediaQueryList | undefined;

function safeCookie(document: Document | undefined): string {
    try {
        return document ? document.cookie : '';
    } catch (e) {
        return '';
    }
}

function safeStorageValue(window: Window | undefined): string | null {
    try {
        return window && window.localStorage ? window.localStorage.getItem(THEME_STORAGE_KEY) : null;
    } catch (e) {
        return null;
    }
}

function writeCookie(document: Document | undefined, preference: ThemePreference): void {
    try {
        if (document) {
            document.cookie = serializeThemeCookie(preference);
        }
    } catch (e) {
        // Sandboxed/third-party iframes may block cookies; localStorage remains a fallback.
    }
}

function writeStorage(window: Window | undefined, preference: ThemePreference): void {
    try {
        if (window && window.localStorage) {
            window.localStorage.setItem(THEME_STORAGE_KEY, preference);
        }
    } catch (e) {
        // Storage can be unavailable in partitioned/private contexts.
    }
}

function prefersDark(window: Window | undefined): boolean {
    try {
        return !!(window && typeof window.matchMedia === 'function' && window.matchMedia(THEME_MEDIA_QUERY).matches);
    } catch (e) {
        return false;
    }
}

function applyCurrent(): void {
    if (!activeDocument) {
        return;
    }
    resolvedRef.value = applyThemeAttributes(activeDocument, preferenceRef.value, prefersDark(activeWindow));
    if (activeWindow) {
        try {
            activeWindow.dispatchEvent(new CustomEvent(THEME_CHANGE_EVENT, {
                detail: { preference: preferenceRef.value, resolved: resolvedRef.value }
            }));
        } catch (e) {
            // CustomEvent may be unavailable in very old environments; state is already applied.
        }
    }
}

function syncFromCookie(): void {
    const fromCookie = parseCookiePreference(safeCookie(activeDocument));
    if (fromCookie && fromCookie !== preferenceRef.value) {
        preferenceRef.value = fromCookie;
        writeStorage(activeWindow, fromCookie);
        applyCurrent();
    }
}

function onSystemChange(): void {
    if (preferenceRef.value === 'system') {
        applyCurrent();
    }
}

function onStorage(event: StorageEvent): void {
    if (event.key !== THEME_STORAGE_KEY) {
        return;
    }
    const next = normalizeThemePreference(event.newValue);
    if (next) {
        preferenceRef.value = next;
        applyCurrent();
    }
}

function onFocusOrVisibility(): void {
    if (!activeDocument || activeDocument.visibilityState === 'hidden') {
        return;
    }
    syncFromCookie();
}

export function initTheme(windowRef: Window | undefined = typeof window !== 'undefined' ? window : undefined,
    documentRef: Document | undefined = typeof document !== 'undefined' ? document : undefined): void {
    if (initialized) {
        return;
    }
    activeWindow = windowRef;
    activeDocument = documentRef;
    initialized = true;

    const source = readThemeSource(safeCookie(documentRef), safeStorageValue(windowRef));
    preferenceRef.value = source.preference;
    applyCurrent();

    try {
        mediaQuery = windowRef && typeof windowRef.matchMedia === 'function'
            ? windowRef.matchMedia(THEME_MEDIA_QUERY)
            : undefined;
        if (mediaQuery) {
            if (typeof mediaQuery.addEventListener === 'function') {
                mediaQuery.addEventListener('change', onSystemChange);
            } else if (typeof mediaQuery.addListener === 'function') {
                mediaQuery.addListener(onSystemChange);
            }
        }
    } catch (e) {
        mediaQuery = undefined;
    }

    if (windowRef) {
        windowRef.addEventListener('storage', onStorage);
        windowRef.addEventListener('focus', onFocusOrVisibility);
    }
    if (documentRef) {
        documentRef.addEventListener('visibilitychange', onFocusOrVisibility);
    }
}

export function setThemePreference(value: unknown): ThemePreference {
    const next = normalizeThemePreference(value) || 'system';
    if (!initialized) {
        initTheme();
    }
    preferenceRef.value = next;
    writeCookie(activeDocument, next);
    writeStorage(activeWindow, next);
    applyCurrent();
    return next;
}

export function syncThemePreference(): void {
    if (!initialized) {
        initTheme();
        return;
    }
    syncFromCookie();
}

export function useTheme(): {
    preference: Readonly<typeof preferenceRef>;
    resolved: Readonly<typeof resolvedRef>;
    setPreference: (value: ThemePreference) => ThemePreference;
} {
    if (!initialized) {
        initTheme();
    }
    return {
        preference: readonly(preferenceRef),
        resolved: readonly(resolvedRef),
        setPreference: setThemePreference
    };
}

export function resetThemeForTests(): void {
    try {
        if (mediaQuery) {
            if (typeof mediaQuery.removeEventListener === 'function') {
                mediaQuery.removeEventListener('change', onSystemChange);
            } else if (typeof mediaQuery.removeListener === 'function') {
                mediaQuery.removeListener(onSystemChange);
            }
        }
        if (activeWindow) {
            activeWindow.removeEventListener('storage', onStorage);
            activeWindow.removeEventListener('focus', onFocusOrVisibility);
        }
        if (activeDocument) {
            activeDocument.removeEventListener('visibilitychange', onFocusOrVisibility);
        }
    } catch (e) {
        // Ignore cleanup failures in tests.
    }
    mediaQuery = undefined;
    activeWindow = undefined;
    activeDocument = undefined;
    initialized = false;
    preferenceRef.value = 'system';
    resolvedRef.value = 'light';
}
