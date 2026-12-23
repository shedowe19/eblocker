/*
 * Early theme bootstrap for all eBlocker SPAs.
 *
 * Loaded as a classic same-origin script in <head> (allowed by the strict
 * script-src 'self' CSP) so the correct theme is applied before first paint
 * and the page does not flash light before the Vue bundle runs.
 *
 * Keep keys and attribute names in sync with src-vue/shared/theme.ts.
 */
(function () {
    'use strict';
    var COOKIE_NAME = 'eblocker-theme';
    var STORAGE_KEY = 'eblocker.theme';
    var VALID = { light: true, dark: true, system: true };

    function normalize(value) {
        if (typeof value !== 'string') {
            return undefined;
        }
        var candidate = value.replace(/^\s+|\s+$/g, '').toLowerCase();
        return VALID[candidate] ? candidate : undefined;
    }

    function readCookiePreference() {
        var header;
        try {
            header = document.cookie || '';
        } catch (e) {
            return undefined;
        }
        var parts = header.split(';');
        for (var i = 0; i < parts.length; i++) {
            var part = parts[i].replace(/^\s+|\s+$/g, '');
            var separator = part.indexOf('=');
            if (separator === -1 || part.slice(0, separator).replace(/^\s+|\s+$/g, '') !== COOKIE_NAME) {
                continue;
            }
            var raw = part.slice(separator + 1).replace(/^\s+|\s+$/g, '');
            try {
                raw = decodeURIComponent(raw);
            } catch (e) {
                // Keep raw value.
            }
            var parsed = normalize(raw);
            if (parsed) {
                return parsed;
            }
        }
        return undefined;
    }

    function readStoredPreference() {
        try {
            return normalize(window.localStorage ? window.localStorage.getItem(STORAGE_KEY) : undefined);
        } catch (e) {
            return undefined;
        }
    }

    function prefersDark() {
        try {
            return !!(window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches);
        } catch (e) {
            return false;
        }
    }

    var preference = readCookiePreference() || readStoredPreference() || 'system';
    var resolved = preference === 'dark' || (preference === 'system' && prefersDark()) ? 'dark' : 'light';
    var root = document.documentElement;
    if (root) {
        root.setAttribute('data-theme', resolved);
        root.setAttribute('data-theme-preference', preference);
        root.style.colorScheme = resolved;
    }
})();
