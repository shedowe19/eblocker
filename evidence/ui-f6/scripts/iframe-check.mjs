#!/usr/bin/env node
/*
 * Interactive controlbar and iframe verification for the eBlocker VM.
 *
 * - Standalone controlbar: entries, hover/focus, menus, messages, pause dialog,
 *   link targets and mobile pagination.
 * - Real controlbar-inlay.js injected into a synthetic third-party parent page:
 *   open/close lifecycle, postMessage validation (origin + source), forged
 *   message rejection, close-left/right/generic paths, pause handoff to the
 *   dashboard popup and unpause, all over HTTP and HTTPS.
 */
import { createRequire } from 'node:module';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const REPO_ROOT = process.env.CHECK_REPO_ROOT || '/tmp/opencode/eblocker';
const require = createRequire(`${REPO_ROOT}/eblocker-ui/package.json`);
const { chromium, request } = require('playwright-core');

const HTTP_BASE = trim(process.env.CHECK_HTTP_BASE || 'http://127.0.0.1:13200');
const HTTPS_BASE = trim(process.env.CHECK_HTTPS_BASE || 'https://eblocker.box:13643');
const XFF = process.env.CHECK_XFF || '10.0.2.50';
const OUT = process.env.CHECK_OUT || '/var/lib/eblocker-vm/evidence/ui';
const MODE = process.env.CHECK_MODE || 'baseline';
const CHROME = process.env.CHECK_CHROMIUM || '/root/.local/bin/chrome-no-sandbox';
const TIMEOUT = Number(process.env.CHECK_TIMEOUT_MS || 20000);
const INLAY_DIR = join(REPO_ROOT, 'eblocker-icapserver/src/main/resources/html-inlays');

function trim(value) {
    return String(value || '').replace(/\/+$/, '');
}

function normalize(value) {
    return String(value || '').replace(/\s+/g, ' ').trim();
}

function attachObservers(page, targetOrigin, label) {
    const state = { label, consoleErrors: [], consoleWarnings: [], pageErrors: [], badResponses: [], failedRequests: [], cspViolations: [] };
    page.on('pageerror', (error) => state.pageErrors.push(error.message));
    page.on('console', (message) => {
        const text = message.text();
        if (message.type() === 'warning') {
            state.consoleWarnings.push({ text, url: message.location().url || '' });
        }
        if (message.type() === 'error') {
            const location = message.location();
            const item = { text, url: location.url || '', line: location.lineNumber };
            state.consoleErrors.push(item);
            if (/content security policy|refused to/i.test(text)) {
                state.cspViolations.push(item);
            }
        }
    });
    page.on('response', (response) => {
        if (response.status() < 400) return;
        let url;
        try { url = new URL(response.url()); } catch { return; }
        state.badResponses.push({
            status: response.status(),
            url: response.url(),
            sameOrigin: url.origin === targetOrigin,
            resourceType: response.request().resourceType()
        });
    });
    page.on('requestfailed', (req) => {
        const failure = req.failure()?.errorText || 'request failed';
        state.failedRequests.push({ method: req.method(), url: req.url(), failure });
    });
    return state;
}

function snapshotErrors(state) {
    return {
        label: state.label,
        consoleErrors: state.consoleErrors,
        consoleWarnings: state.consoleWarnings,
        pageErrors: state.pageErrors,
        badResponses: state.badResponses,
        failedRequests: state.failedRequests,
        cspViolations: state.cspViolations
    };
}

function makeCheck(name, passed, details) {
    return { name, passed: Boolean(passed), details };
}

async function newContext(browser, viewport = { width: 1280, height: 900 }) {
    const context = await browser.newContext({
        viewport,
        locale: 'de-DE',
        ignoreHTTPSErrors: true
    });
    const allowedOrigins = new Set([new URL(HTTP_BASE).origin, new URL(HTTPS_BASE).origin]);
    // Scope X-Forwarded-For to same-origin requests inside eBlocker frames. A
    // global extra header would also be attached to the cross-origin SSL test
    // request on port 3001 (causing a CORS preflight failure) and to the
    // synthetic third-party parent page's public XHRs.
    await context.route('**/*', async (route) => {
        const requestUrl = route.request().url();
        let addXff = false;
        try {
            addXff = allowedOrigins.has(new URL(requestUrl).origin);
        } catch {
            addXff = false;
        }
        if (addXff) {
            await route.continue({
                headers: { ...route.request().headers(), 'x-forwarded-for': XFF }
            });
        } else {
            await route.continue();
        }
    });
    // The backend reports the appliance LAN address (10.0.2.15:3000/3443) as
    // console URL. In this QEMU slirp/tunnel setup that address is only
    // reachable through the host forwards, so forwarded popups are re-routed
    // to the loopback tunnel while keeping the original browser origin.
    const rewrites = [];
    await context.route(/^https?:\/\/10\.0\.2\.15:(?:3000|3443)(?:\/.*)?$/, async (route) => {
        const reqUrl = new URL(route.request().url());
        const isHttps = reqUrl.protocol === 'https:';
        const targetBase = new URL(isHttps ? HTTPS_BASE : HTTP_BASE);
        const targetPort = targetBase.port || (isHttps ? '443' : '80');
        // route.fetch resolves hostnames with the OS resolver, not Chromium's
        // --host-resolver-rules. Use the loopback address directly and keep the
        // eBlocker host name in the Host header.
        const fetchBase = `${isHttps ? 'https' : 'http'}://127.0.0.1:${targetPort}`;
        const target = new URL(reqUrl.pathname + reqUrl.search, fetchBase);
        const headers = { ...route.request().headers() };
        delete headers['accept-encoding'];
        headers.host = isHttps ? `${targetBase.hostname}:${targetPort}` : targetBase.host;
        headers['x-forwarded-for'] = XFF;
        rewrites.push({ from: reqUrl.href, to: target.href, host: headers.host });
        try {
            const response = await route.fetch({ url: target.href, headers, maxRedirects: 0 });
            const location = response.headers()['location'];
            // Chromium does not route-intercept synthetic redirects from
            // route.fulfill. Flatten the known "/" -> "/settings/" redirect by
            // fetching the target HTML and injecting a <base> for its assets.
            if ([301, 302, 303, 307, 308].includes(response.status()) && location === '/settings/') {
                const finalUrl = new URL('/settings/', fetchBase).href;
                const finalResponse = await route.fetch({ url: finalUrl, headers, maxRedirects: 0 });
                const html = (await finalResponse.text()).replace(/<head>/i, '<head><base href="/settings/">');
                const outHeaders = { ...finalResponse.headers() };
                delete outHeaders['content-length'];
                delete outHeaders['content-encoding'];
                rewrites.push({
                    from: reqUrl.href,
                    redirectLocation: location,
                    flattenedTo: finalUrl,
                    injectedBase: '/settings/',
                    host: headers.host
                });
                await route.fulfill({ status: finalResponse.status(), headers: outHeaders, body: html });
                return;
            }
            await route.fulfill({ response });
        } catch (error) {
            await route.abort('failed');
            rewrites.push({ from: reqUrl.href, error: String(error) });
        }
    });
    // The dashboard SSL self-test requests https://<appliance>:3001/device:<id>.
    // Keep the browser-side target in the private 10.0.2.15 space (no LNA
    // downgrade) and fulfill it from the forwarded loopback port.
    await context.route(/^https:\/\/10\.0\.2\.15:3001\/.*$/, async (route) => {
        const reqUrl = new URL(route.request().url());
        const target = `https://127.0.0.1:3001${reqUrl.pathname}${reqUrl.search}`;
        const headers = { ...route.request().headers() };
        delete headers['accept-encoding'];
        delete headers['x-forwarded-for'];
        headers.host = '127.0.0.1:3001';
        rewrites.push({ from: reqUrl.href, to: target, host: headers.host, sslSelfTest: true });
        try {
            const response = await route.fetch({ url: target, headers });
            await route.fulfill({ response });
        } catch (error) {
            await route.abort('failed');
            rewrites.push({ from: reqUrl.href, error: String(error) });
        }
    });
    context.__rewrites = rewrites;
    return context;
}

function observeRouteTop(context) {
    // Synthetic parent pages have no ICAP proxy session, so the proxy-only
    // pagecontext endpoint is answered with 204 by the harness fixture.
    return context.route('**/pagecontext/*/top', (route) => route.fulfill({
        status: 204,
        body: '',
        headers: { 'Access-Control-Allow-Origin': '*' }
    }));
}

async function waitForToolbar(page, timeout = TIMEOUT) {
    await page.locator('.eblocker-controlbar .controlbar[role="toolbar"]').waitFor({ state: 'visible', timeout });
    await page.waitForTimeout(600);
}

async function toolbarEntries(page) {
    return await page.locator('.controlbar-entry').evaluateAll((entries) => entries.map((entry) => {
        const button = entry.querySelector('.controlbar-entry-button');
        const rect = button ? button.getBoundingClientRect() : { x: 0, y: 0, width: 0, height: 0 };
        return {
            label: (entry.querySelector('.controlbar-label')?.textContent || '').trim(),
            ariaLabel: button?.getAttribute('aria-label') || '',
            ariaHaspopup: button?.getAttribute('aria-haspopup') || null,
            ariaExpanded: button?.getAttribute('aria-expanded') || null,
            disabledVisual: Boolean(entry.querySelector('.controlbar-label.isDisabled')),
            rect: { x: Math.round(rect.x), y: Math.round(rect.y), width: Math.round(rect.width), height: Math.round(rect.height) }
        };
    }));
}

async function menuInfo(entryLocator, selector) {
    return await entryLocator.evaluate((entry, menuSelector) => {
        const menu = entry.querySelector(menuSelector);
        if (!menu) return null;
        const rect = menu.getBoundingClientRect();
        const style = getComputedStyle(menu);
        return {
            text: (menu.innerText || '').replace(/\s+/g, ' ').trim().slice(0, 1200),
            rect: { x: Math.round(rect.x), y: Math.round(rect.y), width: Math.round(rect.width), height: Math.round(rect.height) },
            viewport: { width: window.innerWidth, height: window.innerHeight },
            visible: style.display !== 'none' && style.visibility !== 'hidden',
            clippedRight: rect.right > window.innerWidth + 1,
            clippedLeft: rect.left < -1,
            clippedBottom: rect.bottom > window.innerHeight + 1
        };
    }, selector);
}

async function entryByText(page, pattern) {
    return page.locator('.controlbar-entry').filter({ has: page.locator('.controlbar-label', { hasText: pattern }) }).first();
}

async function openAndCaptureMenu(page, name, labelRegex, menuSelector, screenshotDir, result) {
    const entry = page.locator('.controlbar-entry').filter({ has: page.locator('.controlbar-label', { hasText: labelRegex }) }).first();
    if (await entry.count() === 0) {
        result.checks.push(makeCheck(`menu-${name}`, false, 'entry not present'));
        return null;
    }
    const button = entry.locator('.controlbar-entry-button');
    await button.click();
    await page.waitForTimeout(250);
    const info = await menuInfo(entry, menuSelector);
    const shot = join(screenshotDir, `controlbar-menu-${name}.png`);
    await page.screenshot({ path: shot, fullPage: false });
    result.screenshots[`menu-${name}`] = shot;
    const expanded = await button.getAttribute('aria-expanded');
    result.checks.push(makeCheck(`menu-${name}-opens`, Boolean(info && info.visible && info.text.length > 3), { info, ariaExpanded: expanded }));
    if (info) result.menus[name] = info;
    await button.click();
    await page.waitForTimeout(200);
    const closed = await menuInfo(entry, menuSelector);
    result.checks.push(makeCheck(`menu-${name}-closes`, Boolean(closed && !closed.visible), { visible: closed?.visible }));
    return info;
}

async function testStandaloneDesktop(browser, proto, baseUrl, outDir) {
    const context = await newContext(browser);
    const page = await context.newPage();
    const observer = attachObservers(page, new URL(baseUrl).origin, `standalone-${proto}`);
    const screenshotDir = join(OUT, 'screenshots', 'interactive', proto);
    mkdirSync(screenshotDir, { recursive: true });
    const result = {
        protocol: proto,
        baseUrl,
        viewport: 'desktop',
        checks: [],
        screenshots: {},
        menus: {},
        popups: {},
        entries: [],
        console: null
    };
    try {
        await page.goto(`${baseUrl}/controlbar/#!/interactive-${proto}`, { waitUntil: 'domcontentloaded', timeout: TIMEOUT });
        await waitForToolbar(page);
        result.entries = await toolbarEntries(page);
        result.layout = await page.evaluate(() => {
            const frame = document.querySelector('.controlbar-frame')?.getBoundingClientRect();
            const toolbar = document.querySelector('.controlbar')?.getBoundingClientRect();
            const icon = document.querySelector('.controlbar-entry-button')?.getBoundingClientRect();
            const brokenImages = Array.from(document.querySelectorAll('img'))
                .filter((img) => img.complete && img.naturalWidth === 0 && img.getAttribute('src'))
                .map((img) => img.getAttribute('src'));
            return {
                viewport: { width: innerWidth, height: innerHeight },
                documentWidth: document.documentElement.scrollWidth,
                horizontalOverflow: document.documentElement.scrollWidth > innerWidth + 1,
                frame: frame ? { x: Math.round(frame.x), y: Math.round(frame.y), width: Math.round(frame.width), height: Math.round(frame.height) } : null,
                toolbar: toolbar ? { x: Math.round(toolbar.x), y: Math.round(toolbar.y), width: Math.round(toolbar.width), height: Math.round(toolbar.height) } : null,
                firstEntryButton: icon ? { width: Math.round(icon.width), height: Math.round(icon.height) } : null,
                brokenImages
            };
        });
        const labels = result.entries.map((entry) => entry.label);
        result.checks.push(makeCheck('standalone-toolbar-rendered', labels.length >= 8, { labels }));
        result.checks.push(makeCheck('standalone-no-broken-images', result.layout.brokenImages.length === 0, result.layout.brokenImages));
        result.checks.push(makeCheck('standalone-no-horizontal-overflow', !result.layout.horizontalOverflow, result.layout));
        const shot = join(screenshotDir, 'controlbar-standalone.png');
        await page.screenshot({ path: shot, fullPage: false });
        result.screenshots.standalone = shot;

        // Hover state / tooltip.
        const dashboardEntry = await entryByText(page, /^Dashboard$/);
        const dashboardButton = dashboardEntry.locator('.controlbar-entry-button');
        await dashboardButton.hover();
        // The tooltip CSS delays visibility by 0.5s.
        await page.waitForTimeout(900);
        const hoverInfo = await dashboardEntry.evaluate((entry) => {
            const tooltip = entry.querySelector('.controlbar-tooltip');
            if (!tooltip) return null;
            const style = getComputedStyle(tooltip);
            const rect = tooltip.getBoundingClientRect();
            return {
                text: (tooltip.textContent || '').trim(),
                display: style.display,
                visibility: style.visibility,
                opacity: style.opacity,
                rect: { x: Math.round(rect.x), y: Math.round(rect.y), width: Math.round(rect.width), height: Math.round(rect.height) }
            };
        });
        const hoverShot = join(screenshotDir, 'controlbar-hover-tooltip.png');
        await page.screenshot({ path: hoverShot, fullPage: false });
        result.screenshots.hover = hoverShot;
        result.hover = hoverInfo;
        result.checks.push(makeCheck('hover-tooltip-visible', Boolean(hoverInfo && hoverInfo.text && hoverInfo.visibility !== 'hidden' && Number(hoverInfo.opacity) > 0 && hoverInfo.rect.width > 0), hoverInfo));

        // Keyboard focus state on the Settings entry.
        await page.mouse.move(5, 500);
        await page.waitForTimeout(150);
        let focusInfo = null;
        for (let i = 0; i < 24; i++) {
            await page.keyboard.press('Tab');
            focusInfo = await page.evaluate(() => {
                const el = document.activeElement;
                if (!el) return null;
                const style = getComputedStyle(el);
                const entry = el.closest ? el.closest('.controlbar-entry') : null;
                return {
                    tag: el.tagName,
                    label: entry ? (entry.querySelector('.controlbar-label')?.textContent || '').trim() : (el.getAttribute('aria-label') || el.textContent || '').trim().slice(0, 60),
                    className: el.className || '',
                    outlineStyle: style.outlineStyle,
                    outlineWidth: style.outlineWidth,
                    outlineColor: style.outlineColor,
                    boxShadow: style.boxShadow
                };
            });
            if (focusInfo && focusInfo.label === 'Settings') break;
        }
        const focusShot = join(screenshotDir, 'controlbar-focus.png');
        await page.screenshot({ path: focusShot, fullPage: false });
        result.screenshots.focus = focusShot;
        result.focus = focusInfo;
        const focusVisible = Boolean(focusInfo && focusInfo.label === 'Settings' &&
            ((focusInfo.outlineStyle !== 'none' && focusInfo.outlineWidth !== '0px') || (focusInfo.boxShadow && focusInfo.boxShadow !== 'none')));
        result.checks.push(makeCheck('keyboard-focus-settings-visible', focusVisible, focusInfo));

        // Menus.
        await openAndCaptureMenu(page, 'trackers', /^Trackers$/, '.filters-menu', screenshotDir, result);
        await openAndCaptureMenu(page, 'ads', /^Ads$/, '.filters-menu', screenshotDir, result);
        await openAndCaptureMenu(page, 'ip-anon', /^IP-Anon$/, '.anon-menu', screenshotDir, result);
        await openAndCaptureMenu(page, 'cloaking', /^Cloaking$/, '.cloaking-menu', screenshotDir, result);

        // Messages dialog.
        const messagesEntry = await entryByText(page, /^Messages$/);
        if (await messagesEntry.count()) {
            await messagesEntry.locator('.controlbar-entry-button').click();
            const dialog = page.locator('.message-dialog');
            await dialog.waitFor({ state: 'visible', timeout: 8000 });
            await page.waitForTimeout(300);
            const dialogText = normalize(await dialog.innerText());
            const dialogShot = join(screenshotDir, 'controlbar-messages-dialog.png');
            await page.screenshot({ path: dialogShot, fullPage: false });
            result.screenshots.messages = dialogShot;
            result.messagesDialog = { text: dialogText.slice(0, 1600) };
            result.checks.push(makeCheck('messages-dialog-opens', dialogText.length > 5, { text: dialogText.slice(0, 200) }));
            const close = dialog.locator('.message-toolbar-close');
            if (await close.count()) {
                await close.click();
            } else {
                await page.keyboard.press('Escape');
            }
            await dialog.waitFor({ state: 'detached', timeout: 5000 }).catch(() => undefined);
            result.checks.push(makeCheck('messages-dialog-closes', await dialog.count() === 0, {}));
        } else {
            result.checks.push(makeCheck('messages-dialog-opens', false, 'Messages entry missing'));
        }

        // Pause confirmation dialog (open + cancel only; full pause handoff is
        // exercised in the inlay harness test).
        const pauseEntry = await entryByText(page, /^Pause$/);
        if (await pauseEntry.count()) {
            await pauseEntry.locator('.controlbar-entry-button').click();
            await page.waitForTimeout(600);
            const pauseDialog = page.locator('.pause-confirmation-dialog');
            if (await pauseDialog.count() && await pauseDialog.first().isVisible().catch(() => false)) {
                const text = normalize(await pauseDialog.innerText());
                const link = await pauseDialog.locator('.controlbar-link').getAttribute('href').catch(() => null);
                const pauseShot = join(screenshotDir, 'controlbar-pause-dialog.png');
                await page.screenshot({ path: pauseShot, fullPage: false });
                result.screenshots.pauseDialog = pauseShot;
                result.pauseDialog = { text, link };
                result.checks.push(makeCheck('pause-dialog-opens', text.length > 5 && Boolean(link), { link }));
                await pauseDialog.locator('.eb-button-secondary').click();
                await pauseDialog.waitFor({ state: 'detached', timeout: 5000 }).catch(() => undefined);
                result.checks.push(makeCheck('pause-dialog-cancel-closes', await pauseDialog.count() === 0, {}));
            } else {
                // Dialog suppressed by device flags; record that and make sure
                // no accidental pause popup was left open.
                result.checks.push(makeCheck('pause-dialog-opens', false, 'confirmation dialog did not appear (dialogStatus flag false?)'));
                await page.waitForTimeout(400);
            }
        }

        // Link popups: Dashboard, Settings, Help.
        async function clickPopup(entryPattern, waitForDashboard = false) {
            const entry = await entryByText(page, entryPattern);
            if (await entry.count() === 0) return { error: 'entry missing' };
            const popupPromise = context.waitForEvent('page', { timeout: 8000 }).catch(() => null);
            await entry.locator('.controlbar-entry-button').click();
            const popup = await popupPromise;
            if (!popup) return { error: 'popup did not open' };
            const popupObserver = attachObservers(popup, new URL(baseUrl).origin, `popup-${proto}-${entryPattern}`);
            const info = {};
            try {
                await popup.waitForURL(/^https?:/, { timeout: 10000 }).catch(() => undefined);
                await popup.waitForLoadState('domcontentloaded', { timeout: 10000 }).catch(() => undefined);
                info.url = await popup.evaluate(() => location.href).catch(() => popup.url());
                info.loadedUrl = info.url;
                if (waitForDashboard) {
                    await popup.locator('.dashboard-main-wrapper').waitFor({ state: 'visible', timeout: 10000 }).catch(() => undefined);
                    const welcome = popup.locator('.welcome-dialog');
                    if (await welcome.count() && await welcome.first().isVisible().catch(() => false)) {
                        await welcome.locator('.welcome-actions button').first().click();
                        await welcome.waitFor({ state: 'detached', timeout: 8000 }).catch(() => undefined);
                    }
                    await popup.locator('#PAUSE, .dashboard-main-screen').first().waitFor({ state: 'visible', timeout: 10000 }).catch(() => undefined);
                    info.title = await popup.title();
                    info.hasPauseCard = await popup.locator('#PAUSE').count() > 0;
                    info.bodySample = normalize(await popup.locator('body').innerText()).slice(0, 300);
                    const popupShot = join(screenshotDir, `controlbar-popup-dashboard.png`);
                    await popup.screenshot({ path: popupShot, fullPage: false }).catch(() => undefined);
                    result.screenshots.dashboardPopup = popupShot;
                } else {
                    await popup.waitForTimeout(900);
                    info.url = await popup.evaluate(() => location.href).catch(() => popup.url());
                    info.loadedUrl = info.url;
                    info.title = await popup.title().catch(() => '');
                    info.bodySample = normalize(await popup.locator('body').innerText().catch(() => '')).slice(0, 300);
                }
            } catch (error) {
                info.error = String(error);
            } finally {
                info.errors = snapshotErrors(popupObserver);
                await popup.close().catch(() => undefined);
            }
            return info;
        }

        result.popups.dashboard = await clickPopup(/^Dashboard$/, true);
        result.checks.push(makeCheck('dashboard-link-opens-popup', Boolean(result.popups.dashboard && !result.popups.dashboard.error && /dashboard/.test(result.popups.dashboard.loadedUrl || result.popups.dashboard.url || '') && result.popups.dashboard.hasPauseCard), result.popups.dashboard));
        result.popups.settings = await clickPopup(/^Settings$/, false);
        result.checks.push(makeCheck('settings-link-opens-popup', Boolean(result.popups.settings && !result.popups.settings.error && /^eBlocker (Settings|Einstellungen)$/.test(result.popups.settings.title || '') && /eBlocker/i.test(result.popups.settings.bodySample || '')), result.popups.settings));
        result.popups.help = await clickPopup(/^Help$/, false);
        result.checks.push(makeCheck('help-link-opens-popup', Boolean(result.popups.help && !result.popups.help.error && /^https?:/.test(result.popups.help.loadedUrl || result.popups.help.url || '')), result.popups.help));
    } catch (error) {
        result.error = error instanceof Error ? error.stack || error.message : String(error);
        result.screenshots.error = join(screenshotDir, `controlbar-standalone-error.png`);
        await page.screenshot({ path: result.screenshots.error, fullPage: false }).catch(() => undefined);
    } finally {
        result.console = snapshotErrors(observer);
        result.consoleUrlRewrites = context.__rewrites || [];
        await context.close();
    }
    return result;
}

async function testMobilePagination(browser, proto, baseUrl) {
    const context = await newContext(browser, { width: 390, height: 844 });
    const page = await context.newPage();
    const observer = attachObservers(page, new URL(baseUrl).origin, `mobile-${proto}`);
    const screenshotDir = join(OUT, 'screenshots', 'interactive', proto);
    mkdirSync(screenshotDir, { recursive: true });
    const result = {
        protocol: proto,
        baseUrl,
        viewport: 'mobile',
        checks: [],
        pages: [],
        screenshots: {},
        console: null
    };
    try {
        await page.goto(`${baseUrl}/controlbar/#!/mobile-${proto}`, { waitUntil: 'domcontentloaded', timeout: TIMEOUT });
        await waitForToolbar(page);
        result.layout = await page.evaluate(() => {
            const bar = document.querySelector('.controlbar')?.getBoundingClientRect();
            const frame = document.querySelector('.controlbar-frame')?.getBoundingClientRect();
            return {
                viewport: { width: innerWidth, height: innerHeight },
                scrollWidth: document.documentElement.scrollWidth,
                horizontalOverflow: document.documentElement.scrollWidth > innerWidth + 1,
                toolbar: bar ? { x: Math.round(bar.x), y: Math.round(bar.y), width: Math.round(bar.width), height: Math.round(bar.height) } : null,
                frame: frame ? { x: Math.round(frame.x), y: Math.round(frame.y), width: Math.round(frame.width), height: Math.round(frame.height) } : null
            };
        });
        const seen = new Set();
        for (let pageIndex = 1; pageIndex <= 12; pageIndex++) {
            const entries = await toolbarEntries(page);
            const labels = entries.map((entry) => entry.label);
            labels.forEach((label) => seen.add(label));
            const nextVisible = await page.locator('.controlbar-navigation-right').count() > 0;
            const prevVisible = await page.locator('.controlbar-navigation-left').count() > 0;
            const shot = join(screenshotDir, `controlbar-mobile-page-${pageIndex}.png`);
            await page.screenshot({ path: shot, fullPage: false });
            result.screenshots[`page${pageIndex}`] = shot;
            result.pages.push({ page: pageIndex, labels, nextVisible, prevVisible, screenshot: shot });
            if (!nextVisible) break;
            await page.locator('.controlbar-navigation-right').click();
            await page.waitForTimeout(180);
        }
        result.allLabels = Array.from(seen);
        result.checks.push(makeCheck('mobile-pagination-covers-all-entries', seen.size >= 8, { allLabels: result.allLabels, pages: result.pages.map((p) => p.labels) }));
        result.checks.push(makeCheck('mobile-no-horizontal-overflow', !result.layout.horizontalOverflow, result.layout));

        // Navigate to the page with Trackers/Ads or IP-Anon and open a menu to
        // check its bounds at 390px width.
        async function goToLabel(pattern) {
            // Go back to the first page, then walk forward until the entry appears.
            for (let i = 0; i < 12; i++) {
                const prev = page.locator('.controlbar-navigation-left');
                if (!(await prev.count())) break;
                await prev.click();
                await page.waitForTimeout(120);
            }
            for (let i = 0; i < 12; i++) {
                const entries = await toolbarEntries(page);
                if (entries.some((entry) => pattern.test(entry.label))) return true;
                const next = page.locator('.controlbar-navigation-right');
                if (!(await next.count())) return false;
                await next.click();
                await page.waitForTimeout(150);
            }
            return false;
        }
        for (const [name, labelPattern, menuSelector] of [
            ['trackers', /^Trackers$/, '.filters-menu'],
            ['ip-anon', /^IP-Anon$/, '.anon-menu']
        ]) {
            if (!(await goToLabel(labelPattern))) {
                result.checks.push(makeCheck(`mobile-menu-${name}`, false, 'entry not reachable via pagination'));
                continue;
            }
            const entry = page.locator('.controlbar-entry').filter({ has: page.locator('.controlbar-label', { hasText: labelPattern }) }).first();
            await entry.locator('.controlbar-entry-button').click();
            await page.waitForTimeout(250);
            const info = await menuInfo(entry, menuSelector);
            const shot = join(screenshotDir, `controlbar-mobile-menu-${name}.png`);
            await page.screenshot({ path: shot, fullPage: false });
            result.screenshots[`menu-${name}`] = shot;
            result.menus = result.menus || {};
            result.menus[name] = info;
            result.checks.push(makeCheck(`mobile-menu-${name}-fits-viewport`, Boolean(info && info.visible && !info.clippedLeft && !info.clippedRight && !info.clippedBottom), info));
            await entry.locator('.controlbar-entry-button').click();
            await page.waitForTimeout(180);
        }
    } catch (error) {
        result.error = error instanceof Error ? error.stack || error.message : String(error);
        await page.screenshot({ path: join(screenshotDir, `controlbar-mobile-${proto}-error.png`), fullPage: false }).catch(() => undefined);
    } finally {
        result.console = snapshotErrors(observer);
        await context.close();
    }
    return result;
}

function buildParentHtml(proto, controlbarUrl, pageContextId) {
    const template = readFileSync(join(INLAY_DIR, 'controlbar-inlay.xhtml'), 'utf8');
    const css = readFileSync(join(INLAY_DIR, 'css/controlbar-inlay.css'), 'utf8');
    const js = readFileSync(join(INLAY_DIR, 'js/controlbar-inlay.js'), 'utf8');
    function replaceTokens(input) {
        let output = input;
        const tokens = {
            '@EBLOCKER_BASEURL@': controlbarUrl,
            '@EBLOCKER_CONTROL_BAR_URL@': controlbarUrl,
            '@EBLOCKER_ICON_POSITION@': 'eblocker-icon-right',
            '@EBLOCKER_ICON_POSITION_ATTRIBUTE@': 'right',
            '@EBLOCKER_PAGE_CONTEXT_ID@': pageContextId,
            '@EBLOCKER_CLASS_WHITELISTED@': 'eblocker-semitransparent',
            '@EBLOCKER_WARNING@': 'none',
            '@EBLOCKER_HIDE_ICON_ENABLED@': 'false',
            '@EBLOCKER_HIDE_ICON_AFTER_SECONDS@': '---',
            '@EBLOCKER_REMINDER_ENABLED@': 'false',
            '@EBLOCKER_WELCOME_ENABLED@': 'false',
            '@EBLOCKER_CSP_NONCE@': ''
        };
        for (const [token, value] of Object.entries(tokens)) {
            output = output.split(token).join(value);
        }
        return output;
    }
    const inlay = `<style id="eblocker-style" type="text/css">${css}</style>\n${replaceTokens(template)}\n<script id="eblocker-script" type="text/javascript">${replaceTokens(js)}</script>`;
    return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<title>eBlocker third-party inlay harness (${proto})</title>
<style>
  body { margin: 0; font-family: system-ui, sans-serif; background: #f4f4f4; color: #222; }
  main { padding: 28px; max-width: 760px; }
  h1 { font-size: 24px; margin: 0 0 12px; }
  pre { background: #fff; border: 1px solid #ccc; padding: 12px; white-space: pre-wrap; }
</style>
</head>
<body>
<main>
  <h1>Third-party page harness</h1>
  <p>This page embeds the real eBlocker controlbar inlay by injecting the shipped
  <code>controlbar-inlay.xhtml</code>, CSS and JavaScript with placeholder
  substitution. The iframe itself loads the real controlbar SPA from
  <code>${controlbarUrl}</code> in a cross-origin frame.</p>
  <p id="harness-status">No controlbar interaction yet.</p>
</main>
<script>
window.__harnessMessages = [];
window.addEventListener('message', function (event) {
  var iframe = document.getElementById('eblocker-overlay-iframe');
  var data = event.data;
  window.__harnessMessages.push({
    type: data && typeof data === 'object' ? data.type : String(data),
    origin: event.origin,
    fromOverlayIframe: Boolean(iframe && event.source === iframe.contentWindow),
    at: Date.now()
  });
});
</script>
${inlay}
</body>
</html>`;
}

async function waitForIframeOpen(page, timeout = TIMEOUT) {
    await page.waitForFunction(() => {
        const iframe = document.getElementById('eblocker-overlay-iframe');
        const overlay = document.getElementById('eblocker-overlay');
        return Boolean(iframe && overlay && getComputedStyle(overlay).display !== 'none');
    }, { timeout });
    const frame = await controlbarFrame(page);
    if (!frame) throw new Error('controlbar iframe frame was not created');
    await frame.locator('.controlbar[role="toolbar"]').waitFor({ state: 'visible', timeout });
    await page.waitForTimeout(500);
}

async function waitForOverlayClosed(page, timeout = 8000) {
    await page.waitForFunction(() => {
        const iframe = document.getElementById('eblocker-overlay-iframe');
        const overlay = document.getElementById('eblocker-overlay');
        return !iframe && overlay && getComputedStyle(overlay).display === 'none';
    }, { timeout: timeout });
}

async function overlayState(page) {
    return await page.evaluate(() => {
        const overlay = document.getElementById('eblocker-overlay');
        const iframe = document.getElementById('eblocker-overlay-iframe');
        const right = document.getElementById('eblocker-icon-right');
        const left = document.getElementById('eblocker-icon-left');
        const rect = iframe ? iframe.getBoundingClientRect() : null;
        return {
            overlayDisplay: overlay ? getComputedStyle(overlay).display : null,
            iframePresent: Boolean(iframe),
            iframeSrc: iframe ? iframe.getAttribute('src') : null,
            iframeRect: rect ? { x: Math.round(rect.x), y: Math.round(rect.y), width: Math.round(rect.width), height: Math.round(rect.height) } : null,
            iconRightDisplay: right ? getComputedStyle(right).display : null,
            iconLeftDisplay: left ? getComputedStyle(left).display : null,
            iconRightClass: right ? right.className : null,
            iconLeftClass: left ? left.className : null,
            badgeText: document.getElementById('eblocker-badge')?.textContent || '',
            messageBadgeText: document.getElementById('eblocker-message-badge')?.textContent || '',
            documentWidth: document.documentElement.scrollWidth,
            viewportWidth: window.innerWidth,
            messages: window.__harnessMessages || []
        };
    });
}

async function controlbarFrame(page) {
    for (let i = 0; i < 30; i++) {
        const frame = page.frames().find((candidate) => candidate.url().includes('/controlbar/'));
        if (frame) return frame;
        await page.waitForTimeout(150);
    }
    return null;
}

async function ensureDashboardReady(popup) {
    await popup.waitForLoadState('domcontentloaded', { timeout: 12000 }).catch(() => undefined);
    await popup.locator('.dashboard-main-wrapper').waitFor({ state: 'visible', timeout: 12000 }).catch(() => undefined);
    const welcome = popup.locator('.welcome-dialog');
    if (await welcome.count() && await welcome.first().isVisible().catch(() => false)) {
        await welcome.locator('.welcome-actions button').first().click();
        await welcome.waitFor({ state: 'detached', timeout: 8000 }).catch(() => undefined);
    }
    await popup.locator('.dashboard-main-screen').waitFor({ state: 'visible', timeout: 12000 });
    await popup.waitForTimeout(700);
}

async function testInlay(browser, proto, baseUrl, apiContext, deviceId, outDir) {
    const context = await newContext(browser);
    await observeRouteTop(context);
    // Use a loopback parent on a different port. This keeps the real
    // cross-origin boundary (different origin) while avoiding Chromium's
    // Local Network Access block that a synthetic non-loopback parent hostname
    // would trigger against loopback-only forwarded targets.
    const parentOrigin = proto === 'https' ? 'https://127.0.0.1:13644' : 'http://127.0.0.1:13201';
    const parentUrl = `${parentOrigin}/article.html`;
    const pageContextId = `harness-${proto}`;
    const parentHtml = buildParentHtml(proto, baseUrl, pageContextId);
    await context.route(parentUrl, (route) => route.fulfill({ status: 200, contentType: 'text/html; charset=utf-8', body: parentHtml }));
    const screenshotDir = join(OUT, 'screenshots', 'interactive', proto);
    mkdirSync(screenshotDir, { recursive: true });
    const result = {
        protocol: proto,
        parentUrl,
        controlbarUrl: baseUrl,
        checks: [],
        steps: {},
        screenshots: {},
        messages: [],
        console: null
    };
    const page = await context.newPage();
    const observer = attachObservers(page, parentOrigin, `inlay-parent-${proto}`);
    let popupObserver = null;
    let popup = null;
    try {
        await page.goto(parentUrl, { waitUntil: 'domcontentloaded', timeout: TIMEOUT });
        await page.locator('#eblocker-icon-right').waitFor({ state: 'visible', timeout: 10000 });
        await page.waitForTimeout(900);
        result.steps.initial = await overlayState(page);
        const closedShot = join(screenshotDir, 'inlay-closed.png');
        await page.screenshot({ path: closedShot, fullPage: false });
        result.screenshots.closed = closedShot;
        result.checks.push(makeCheck('inlay-initial-closed', result.steps.initial.overlayDisplay === 'none' && !result.steps.initial.iframePresent && result.steps.initial.iconRightDisplay === 'block', result.steps.initial));

        // Open via right icon.
        await page.locator('#eblocker-icon-right').click();
        await waitForIframeOpen(page);
        let frame = await controlbarFrame(page);
        result.steps.opened = await overlayState(page);
        result.steps.opened.frameUrl = frame ? frame.url() : null;
        result.steps.opened.entries = frame ? await toolbarEntries(page.frameLocator('#eblocker-overlay-iframe')) : [];
        const openShot = join(screenshotDir, 'inlay-open.png');
        await page.screenshot({ path: openShot, fullPage: false });
        result.screenshots.open = openShot;
        result.checks.push(makeCheck('inlay-opens-controlbar-iframe', Boolean(frame && result.steps.opened.iframePresent && result.steps.opened.overlayDisplay === 'block' && result.steps.opened.entries.length >= 8), {
            iframeSrc: result.steps.opened.iframeSrc,
            frameUrl: result.steps.opened.frameUrl,
            entries: result.steps.opened.entries.map((entry) => entry.label),
            iframeRect: result.steps.opened.iframeRect
        }));
        result.checks.push(makeCheck('iframe-fills-viewport', Boolean(result.steps.opened.iframeRect && result.steps.opened.iframeRect.width === 1280 && result.steps.opened.iframeRect.height === 900), result.steps.opened.iframeRect));

        // Close via the controlbar's right close icon.
        await frame.locator('.controlbar-eblocker-icon-right').click();
        await waitForOverlayClosed(page);
        await page.waitForTimeout(350);
        result.steps.closedRight = await overlayState(page);
        const lastRight = result.steps.closedRight.messages[result.steps.closedRight.messages.length - 1];
        const rightShot = join(screenshotDir, 'inlay-after-close-right.png');
        await page.screenshot({ path: rightShot, fullPage: false });
        result.screenshots.closedRight = rightShot;
        result.checks.push(makeCheck('close-right-sends-valid-postmessage', Boolean(lastRight && lastRight.type === 'close-eblocker-overlay-right' && lastRight.origin === new URL(baseUrl).origin && lastRight.fromOverlayIframe === true), lastRight));
        result.checks.push(makeCheck('close-right-restores-right-icon', result.steps.closedRight.iconRightDisplay === 'block' && result.steps.closedRight.iconLeftDisplay === 'none' && result.steps.closedRight.overlayDisplay === 'none', {
            iconRightDisplay: result.steps.closedRight.iconRightDisplay,
            iconLeftDisplay: result.steps.closedRight.iconLeftDisplay
        }));

        // Reopen and test forged messages from parent and a decoy iframe.
        await page.locator('#eblocker-icon-right').click();
        await waitForIframeOpen(page);
        frame = await controlbarFrame(page);
        await page.evaluate(() => window.postMessage({ type: 'close-eblocker-overlay' }, '*'));
        await page.waitForTimeout(300);
        result.steps.forgedParent = await overlayState(page);
        await page.evaluate(() => {
            const decoy = document.createElement('iframe');
            decoy.id = 'decoy-iframe';
            decoy.style.display = 'none';
            decoy.srcdoc = '<script>parent.postMessage({type:"close-eblocker-overlay-right"}, "*");<\/script>';
            document.body.appendChild(decoy);
        });
        await page.waitForTimeout(600);
        result.steps.forgedDecoy = await overlayState(page);
        await page.evaluate(() => document.getElementById('decoy-iframe')?.remove());
        result.checks.push(makeCheck('forged-parent-message-ignored', result.steps.forgedParent.iframePresent && result.steps.forgedParent.overlayDisplay === 'block', {
            overlayDisplay: result.steps.forgedParent.overlayDisplay,
            iframePresent: result.steps.forgedParent.iframePresent,
            lastMessages: result.steps.forgedParent.messages.slice(-2)
        }));
        result.checks.push(makeCheck('forged-decoy-iframe-message-ignored', result.steps.forgedDecoy.iframePresent && result.steps.forgedDecoy.overlayDisplay === 'block', {
            overlayDisplay: result.steps.forgedDecoy.overlayDisplay,
            iframePresent: result.steps.forgedDecoy.iframePresent,
            lastMessages: result.steps.forgedDecoy.messages.slice(-3)
        }));

        // Close via the left close icon; icon switches to the left side.
        await frame.locator('.controlbar-eblocker-icon-left').click();
        await waitForOverlayClosed(page);
        await page.waitForTimeout(350);
        result.steps.closedLeft = await overlayState(page);
        const lastLeft = result.steps.closedLeft.messages[result.steps.closedLeft.messages.length - 1];
        const leftShot = join(screenshotDir, 'inlay-after-close-left.png');
        await page.screenshot({ path: leftShot, fullPage: false });
        result.screenshots.closedLeft = leftShot;
        result.checks.push(makeCheck('close-left-sends-valid-postmessage', Boolean(lastLeft && lastLeft.type === 'close-eblocker-overlay-left' && lastLeft.origin === new URL(baseUrl).origin && lastLeft.fromOverlayIframe === true), lastLeft));
        result.checks.push(makeCheck('close-left-moves-icon-left', result.steps.closedLeft.iconLeftDisplay === 'block' && result.steps.closedLeft.iconRightDisplay === 'none', {
            iconLeftDisplay: result.steps.closedLeft.iconLeftDisplay,
            iconRightDisplay: result.steps.closedLeft.iconRightDisplay
        }));

        // Reopen via left icon and close with a generic message from the overlay backdrop.
        await page.locator('#eblocker-icon-left').click();
        await waitForIframeOpen(page);
        frame = await controlbarFrame(page);
        // Click a blank area of the overlay backdrop (below the toolbar).
        await frame.locator('.overlay').click({ position: { x: 180, y: 700 } });
        await waitForOverlayClosed(page);
        await page.waitForTimeout(350);
        result.steps.closedGeneric = await overlayState(page);
        const lastGeneric = result.steps.closedGeneric.messages[result.steps.closedGeneric.messages.length - 1];
        result.checks.push(makeCheck('overlay-click-sends-generic-close', Boolean(lastGeneric && lastGeneric.type === 'close-eblocker-overlay' && lastGeneric.origin === new URL(baseUrl).origin && lastGeneric.fromOverlayIframe === true), lastGeneric));
        result.checks.push(makeCheck('generic-close-hides-overlay', result.steps.closedGeneric.overlayDisplay === 'none' && !result.steps.closedGeneric.iframePresent, {
            overlayDisplay: result.steps.closedGeneric.overlayDisplay,
            iconLeftDisplay: result.steps.closedGeneric.iconLeftDisplay,
            iconRightDisplay: result.steps.closedGeneric.iconRightDisplay
        }));

        // Pause handoff: open via left icon, click Pause, confirm, verify parent
        // closes through postMessage and the dashboard popup pauses the device.
        await page.locator('#eblocker-icon-left').click();
        await waitForIframeOpen(page);
        frame = await controlbarFrame(page);
        const popupPromise = context.waitForEvent('page', { timeout: 8000 }).catch(() => null);
        const pauseEntry = frame ? frame.locator('.controlbar-entry').filter({ has: frame.locator('.controlbar-label', { hasText: /^Pause$/ }) }).first() : null;
        const hasPauseEntry = pauseEntry && await pauseEntry.count() > 0;
        result.checks.push(makeCheck('pause-entry-present-in-iframe', hasPauseEntry, {}));
        if (hasPauseEntry) {
            await pauseEntry.locator('.controlbar-entry-button').click();
            await page.waitForTimeout(600);
            const dialog = frame.locator('.pause-confirmation-dialog');
            result.steps.pauseDialogShown = await dialog.count() > 0 && await dialog.first().isVisible().catch(() => false);
            result.steps.pauseFrameEnv = await frame.evaluate(() => {
                let storage = 'ok';
                try {
                    localStorage.setItem('__probe', '1');
                    localStorage.removeItem('__probe');
                } catch (error) {
                    storage = String(error);
                }
                return { href: location.href, origin: location.origin, isSecureContext: window.isSecureContext, storage };
            });
            if (result.steps.pauseDialogShown) {
                result.steps.pauseDialogText = normalize(await dialog.innerText());
                const dialogShot = join(screenshotDir, 'inlay-pause-dialog.png');
                await page.screenshot({ path: dialogShot, fullPage: false });
                result.screenshots.pauseDialog = dialogShot;
                await dialog.locator('.controlbar-link').click();
                await page.waitForTimeout(150);
                result.steps.pauseFrameHandoff = await frame.evaluate(() => {
                    try {
                        return { raw: localStorage.getItem('eblocker.dashboard.pauseHandoff') ? 'present' : 'missing' };
                    } catch (error) {
                        return { error: String(error) };
                    }
                }).catch((error) => ({ error: String(error) }));
            }
            popup = await popupPromise;
            if (popup) {
                popupObserver = attachObservers(popup, new URL(baseUrl).origin, `popup-pause-${proto}`);
            }
            // The parent should close via the 1s delayed closeControlbar() message.
            await waitForOverlayClosed(page, 7000).catch(() => undefined);
            await page.waitForTimeout(400);
            result.steps.afterPauseConfirm = await overlayState(page);
            const pauseMessage = result.steps.afterPauseConfirm.messages[result.steps.afterPauseConfirm.messages.length - 1];
            result.checks.push(makeCheck('pause-confirm-closes-parent-via-postmessage', Boolean(pauseMessage && pauseMessage.type === 'close-eblocker-overlay' && pauseMessage.origin === new URL(baseUrl).origin && pauseMessage.fromOverlayIframe === true && result.steps.afterPauseConfirm.overlayDisplay === 'none' && !result.steps.afterPauseConfirm.iframePresent), {
                message: pauseMessage,
                overlayDisplay: result.steps.afterPauseConfirm.overlayDisplay,
                iframePresent: result.steps.afterPauseConfirm.iframePresent
            }));
            if (popup) {
                const popupInfo = { url: popup.url() };
                try {
                    await ensureDashboardReady(popup);
                    popupInfo.loadedUrl = popup.url();
                    popupInfo.title = await popup.title();
                    const pauseCard = popup.locator('#PAUSE');
                    await pauseCard.waitFor({ state: 'visible', timeout: 10000 });
                    const stopButton = pauseCard.locator('button').filter({ hasText: /Stop Pause|Pause beenden/ });
                    await stopButton.waitFor({ state: 'visible', timeout: 8000 }).catch(() => undefined);
                    popupInfo.pausedText = normalize(await pauseCard.innerText());
                    popupInfo.stopButtonVisible = await stopButton.count() > 0;

                    // Verify backend pause through the real API.
                    const dashToken = await getToken(apiContext, 'DASHBOARD');
                    const pauseStatusBefore = await apiJson(apiContext, `/api/device/pause/${encodeURIComponent(deviceId)}`, dashToken);
                    popupInfo.pauseStatusBeforeStop = pauseStatusBefore.body;
                    result.checks.push(makeCheck('pause-handoff-sets-device-pause', Number(pauseStatusBefore.body?.pausing) > 0, pauseStatusBefore.body));
                    result.checks.push(makeCheck('dashboard-popup-shows-paused-card', popupInfo.stopButtonVisible && /paused|pausiert/i.test(popupInfo.pausedText), { pausedText: popupInfo.pausedText.slice(0, 400), stopButtonVisible: popupInfo.stopButtonVisible }));

                    const pausedShot = join(screenshotDir, 'dashboard-paused-from-controlbar.png');
                    await popup.screenshot({ path: pausedShot, fullPage: false });
                    result.screenshots.dashboardPaused = pausedShot;

                    if (popupInfo.stopButtonVisible) {
                        await stopButton.click();
                        // Poll the backend until pause is cleared.
                        let cleared = null;
                        for (let i = 0; i < 12; i++) {
                            await popup.waitForTimeout(400);
                            cleared = await apiJson(apiContext, `/api/device/pause/${encodeURIComponent(deviceId)}`, dashToken);
                            if (Number(cleared.body?.pausing) === 0) break;
                        }
                        popupInfo.pauseStatusAfterStop = cleared ? cleared.body : null;
                        popupInfo.afterStopText = normalize(await pauseCard.innerText()).slice(0, 300);
                        result.checks.push(makeCheck('stop-pause-clears-backend-pause', Number(cleared?.body?.pausing) === 0, cleared?.body));
                        const afterStopShot = join(screenshotDir, 'dashboard-after-unpause.png');
                        await popup.screenshot({ path: afterStopShot, fullPage: false });
                        result.screenshots.dashboardAfterStop = afterStopShot;
                    }
                } catch (error) {
                    popupInfo.error = error instanceof Error ? error.stack || error.message : String(error);
                    result.checks.push(makeCheck('dashboard-pause-flow', false, popupInfo.error));
                    await popup.screenshot({ path: join(screenshotDir, 'dashboard-pause-error.png'), fullPage: false }).catch(() => undefined);
                } finally {
                    if (popupObserver) popupInfo.console = snapshotErrors(popupObserver);
                    result.popups = result.popups || {};
                    result.popups.pauseDashboard = popupInfo;
                    await popup.close().catch(() => undefined);
                }
            } else {
                result.checks.push(makeCheck('pause-opens-dashboard-popup', false, 'popup did not open'));
            }
        }

        result.steps.final = await overlayState(page);
        result.messages = result.steps.final.messages;
        result.consoleUrlRewrites = context.__rewrites || [];
    } catch (error) {
        result.error = error instanceof Error ? error.stack || error.message : String(error);
        await page.screenshot({ path: join(screenshotDir, `inlay-${proto}-error.png`), fullPage: false }).catch(() => undefined);
    } finally {
        result.console = snapshotErrors(observer);
        if (popupObserver) result.popupConsole = snapshotErrors(popupObserver);
        await context.close();
    }
    return result;
}

async function apiJson(apiContext, path, token) {
    const response = await apiContext.get(path, {
        headers: token ? { Authorization: `Bearer ${token}` } : {}
    });
    const text = await response.text();
    let body;
    try { body = text === '' ? undefined : JSON.parse(text); } catch { body = text; }
    return { status: response.status(), body };
}

async function getToken(apiContext, contextName) {
    const response = await apiJson(apiContext, `/api/token/${contextName}`);
    if (response.status !== 200 || !response.body?.token) {
        throw new Error(`Unable to acquire ${contextName} token: HTTP ${response.status}`);
    }
    return response.body.token;
}

async function resetPause(apiContext, deviceId) {
    const token = await getToken(apiContext, 'DASHBOARD');
    const before = await apiJson(apiContext, `/api/device/pause/${encodeURIComponent(deviceId)}`, token);
    const response = await apiContext.put(`/api/device/pause/${encodeURIComponent(deviceId)}`, {
        headers: { Authorization: `Bearer ${token}` },
        data: { pausing: 0 }
    });
    const after = await apiJson(apiContext, `/api/device/pause/${encodeURIComponent(deviceId)}`, token);
    return { before: before.body, putStatus: response.status(), after: after.body };
}

async function resetPauseDialogFlags(apiContext) {
    const token = await getToken(apiContext, 'CONTROLBAR');
    const headers = { Authorization: `Bearer ${token}` };
    const show = await apiContext.post('/api/device/dialogStatus', { headers, data: { showPauseDialog: true } });
    const doNotShow = await apiContext.post('/api/device/dialogStatusDoNotShowAgain', {
        headers,
        data: { doNotShowPauseDialogAgain: true }
    });
    return {
        showStatus: show.status(),
        doNotShowStatus: doNotShow.status(),
        dialogStatus: (await apiJson(apiContext, '/api/device/dialogStatus', token)).body,
        dialogStatusDoNotShowAgain: (await apiJson(apiContext, '/api/device/dialogStatusDoNotShowAgain', token)).body
    };
}

async function main() {
    mkdirSync(join(OUT, 'json'), { recursive: true });
    const apiContext = await request.newContext({
        baseURL: HTTP_BASE,
        ignoreHTTPSErrors: true,
        extraHTTPHeaders: { 'X-Forwarded-For': XFF }
    });
    const browser = await chromium.launch({
        executablePath: CHROME,
        headless: true,
        args: [
            '--no-sandbox',
            '--disable-setuid-sandbox',
            '--disable-dev-shm-usage',
            '--host-resolver-rules=MAP eblocker.box 127.0.0.1',
            // Chromium 142+ Local Network Access would otherwise block a
            // synthetic third-party origin from loading an iframe from a
            // loopback-only forwarded target. The real appliance is reached on
            // its private LAN address and is not loopback.
            '--disable-features=LocalNetworkAccessChecks,PrivateNetworkAccessSendPreflights,PrivateNetworkAccessRespectPreflightResults'
        ]
    });
    const results = {
        startedAt: new Date().toISOString(),
        httpBase: HTTP_BASE,
        httpsBase: HTTPS_BASE,
        xff: XFF,
        deviceId: null,
        resetPauseBefore: null,
        resetPauseAfter: null,
        standalone: {},
        mobile: {},
        inlay: {}
    };
    try {
        const consoleToken = await getToken(apiContext, 'CONTROLBAR');
        const device = await apiJson(apiContext, '/api/controlbar/device', consoleToken);
        const deviceId = device.body?.id;
        results.deviceId = deviceId;
        results.controlbarDevice = {
            id: device.body?.id,
            name: device.body?.name,
            ipAddresses: device.body?.ipAddresses,
            filterMode: device.body?.filterMode,
            showPauseDialog: device.body?.showPauseDialog,
            pauseDialogFlags: {
                dialogStatus: (await apiJson(apiContext, '/api/device/dialogStatus', consoleToken)).body,
                dialogStatusDoNotShowAgain: (await apiJson(apiContext, '/api/device/dialogStatusDoNotShowAgain', consoleToken)).body
            }
        };
        results.resetPauseBefore = await resetPause(apiContext, deviceId);
        results.dialogFlagsBefore = await resetPauseDialogFlags(apiContext);
        const only = (process.env.CHECK_ONLY || '').split(',').map((item) => item.trim()).filter(Boolean);
        const protocols = (process.env.CHECK_PROTOCOLS || 'http,https').split(',').map((item) => item.trim()).filter(Boolean);
        const allProtos = [['http', HTTP_BASE], ['https', HTTPS_BASE]].filter(([proto]) => protocols.includes(proto));
        for (const [proto, baseUrl] of allProtos) {
            if (!only.length || only.includes('standalone')) {
                console.log(`[iframe] standalone desktop ${proto}`);
                results.standalone[proto] = await testStandaloneDesktop(browser, proto, baseUrl);
            }
            if (!only.length || only.includes('mobile')) {
                console.log(`[iframe] standalone mobile ${proto}`);
                results.mobile[proto] = await testMobilePagination(browser, proto, baseUrl);
            }
            if (!only.length || only.includes('inlay')) {
                console.log(`[iframe] inlay ${proto}`);
                results.inlay[proto] = await testInlay(browser, proto, baseUrl, apiContext, deviceId);
            }
            // Always restore pause and dialog flags between protocols; the
            // "Activate pause" confirmation stores showPauseDialog=false.
            await resetPause(apiContext, deviceId);
            await resetPauseDialogFlags(apiContext);
        }
        results.resetPauseAfter = await resetPause(apiContext, deviceId);
        results.dialogFlagsAfter = await resetPauseDialogFlags(apiContext);
    } finally {
        results.finishedAt = new Date().toISOString();
        await apiContext.dispose().catch(() => undefined);
        await browser.close();
    }
    const outFile = join(OUT, 'json', 'interactive-iframe.json');
    writeFileSync(outFile, JSON.stringify(results, null, 2));
    const allChecks = [];
    for (const section of ['standalone', 'mobile', 'inlay']) {
        for (const [proto, data] of Object.entries(results[section] || {})) {
            for (const check of data.checks || []) allChecks.push({ section, proto, ...check });
        }
    }
    const failed = allChecks.filter((check) => !check.passed);
    console.log(`[iframe] wrote ${outFile}; checks=${allChecks.length}, failed=${failed.length}`);
    for (const item of failed) console.log(`[iframe] FAIL ${item.section}/${item.proto}/${item.name}: ${JSON.stringify(item.details)}`);
    if (failed.length) process.exitCode = 2;
}

main().catch((error) => {
    console.error(error);
    process.exit(1);
});
