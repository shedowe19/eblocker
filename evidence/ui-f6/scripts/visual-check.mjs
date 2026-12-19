#!/usr/bin/env node
/*
 * Visual browser check for the eBlocker verification VM.
 *
 * This helper is intentionally read-only against the target device: it
 * navigates the five SPAs and read-only admin pages, captures screenshots,
 * and records console/page errors, failed requests, layout shifts and
 * structural overflow/clipping hints.
 *
 * Prerequisites:
 *   - An SSH tunnel to the lab VM exposing HTTP and HTTPS, e.g.
 *       ssh -N -L 127.0.0.1:13200:127.0.0.1:3000 \
 *              -L 127.0.0.1:13643:127.0.0.1:3443 \
 *              -L 127.0.0.1:3001:127.0.0.1:3001 eblocker@127.0.0.1 -p 22222
 *     Port 3001 is the dashboard SSL self-test endpoint; without it the
 *     dashboard logs a connection error and marks the certificate as missing
 *     (environment limitation, see docs/VM_BROWSER_VERIFICATION.md).
 *   - playwright-core from eblocker-ui/node_modules and system Chromium
 *     (/root/.local/bin/chrome-no-sandbox or set VISUAL_CHROMIUM).
 *
 * Environment: VISUAL_HTTP_BASE, VISUAL_HTTPS_BASE, VISUAL_XFF, VISUAL_OUT,
 * VISUAL_MODE (baseline|setup), VISUAL_DEVICE_NAME, VISUAL_ONLY,
 * VISUAL_PROTOCOLS, VISUAL_FULLPAGE=0. See docs/VM_BROWSER_VERIFICATION.md.
 */
import { createRequire } from 'node:module';
import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const REPO_ROOT = process.env.VISUAL_REPO_ROOT || fileURLToPath(new URL('../..', import.meta.url));
const require = createRequire(`${REPO_ROOT}/eblocker-ui/package.json`);
const { chromium } = require('playwright-core');

const HTTP_BASE = trim(process.env.VISUAL_HTTP_BASE || 'http://127.0.0.1:13200');
const HTTPS_BASE = trim(process.env.VISUAL_HTTPS_BASE || 'https://eblocker.box:13643');
const XFF = process.env.VISUAL_XFF || '10.0.2.50';
const OUT = process.env.VISUAL_OUT || '/var/lib/eblocker-vm/evidence/ui';
const MODE = process.env.VISUAL_MODE || 'baseline';
const DEVICE_NAME = process.env.VISUAL_DEVICE_NAME || 'VM Test Device';
const CHROME = process.env.VISUAL_CHROMIUM || '/root/.local/bin/chrome-no-sandbox';
const ONLY = (process.env.VISUAL_ONLY || '').split(',').map((item) => item.trim()).filter(Boolean);
const PROTOCOLS = (process.env.VISUAL_PROTOCOLS || 'http,https').split(',').map((item) => item.trim()).filter(Boolean);
const CAPTURE_FULL = process.env.VISUAL_FULLPAGE !== '0';
const TIMEOUT = Number(process.env.VISUAL_TIMEOUT_MS || 30000);

function trim(value) {
    return String(value || '').replace(/\/+$/, '');
}

function safeName(value) {
    return String(value).replace(/[^a-zA-Z0-9._-]+/g, '-').replace(/^-+|-+$/g, '') || 'page';
}

function normalizeWhitespace(value) {
    return String(value || '').replace(/\s+/g, ' ').trim();
}

const VIEWPORTS = {
    desktop: { width: 1280, height: 900 },
    mobile: { width: 390, height: 844 }
};

const SPA_TARGETS = [
    {
        name: 'setup',
        path: '/setup/',
        waitFor: '.setup-main',
        readyCheck: async (page) => /eBlocker ist online|eBlocker is online|Willkommen|Welcome/.test(await page.locator('body').innerText())
    },
    {
        name: 'advice',
        path: '/advice/',
        waitFor: '.advice-frame',
        readyCheck: async (page) => (await page.locator('body').innerText()).trim().length > 10
    },
    {
        name: 'controlbar',
        path: '/controlbar/',
        waitFor: '.eblocker-controlbar .controlbar[role="toolbar"]',
        readyCheck: async (page) => (await page.locator('body').innerText()).trim().length > 10
    },
    {
        name: 'dashboard',
        path: '/dashboard/',
        waitFor: '.dashboard-main-wrapper',
        readyCheck: async (page) => {
            const text = await page.locator('body').innerText();
            return text.includes(DEVICE_NAME) || /Gerät|Device/.test(text);
        }
    },
    {
        name: 'settings',
        path: '/settings/',
        waitFor: '.settings-wizard-frame, .settings-main-layout, .settings-status-card',
        readyCheck: async (page) => (await page.locator('body').innerText()).trim().length > 10
    }
];

const ADMIN_TARGETS = [
    { name: 'admin-license', hash: '#!/home/license', waitFor: '.settings-license-view' },
    { name: 'admin-devices', hash: '#!/devices/list', waitFor: '.settings-devices-view' },
    { name: 'admin-filter', hash: '#!/filter', waitFor: '.settings-filter-overview' },
    { name: 'admin-system', hash: '#!/system', waitFor: '.settings-time-language' },
    { name: 'admin-system-status', hash: '#!/system/status', waitFor: '.settings-narrow-view' },
    { name: 'admin-system-backup', hash: '#!/system/backup', waitFor: '.settings-child-view' },
    { name: 'admin-system-reset', hash: '#!/system/reset', waitFor: '.settings-narrow-view' }
];

async function installObservers(context) {
    await context.addInitScript(() => {
        window.__visualCls = { value: 0, entries: [] };
        try {
            const observer = new PerformanceObserver((list) => {
                for (const entry of list.getEntries()) {
                    if (!entry.hadRecentInput) {
                        window.__visualCls.value += entry.value;
                        window.__visualCls.entries.push({
                            value: entry.value,
                            startTime: Math.round(entry.startTime),
                            sources: (entry.sources || []).map((source) => {
                                const node = source.node;
                                let selector = '';
                                if (node && node.nodeType === 1) {
                                    selector = node.tagName.toLowerCase();
                                    if (node.id) selector += `#${node.id}`;
                                    if (node.classList && node.classList.length) selector += `.${Array.from(node.classList).slice(0, 3).join('.')}`;
                                }
                                return selector;
                            })
                        });
                    }
                }
            });
            observer.observe({ type: 'layout-shift', buffered: true });
        } catch (error) {
            window.__visualCls.error = String(error);
        }
    });
}

function attachObservers(page, baseUrl) {
    const origin = new URL(baseUrl).origin;
    const state = {
        consoleErrors: [],
        consoleWarnings: [],
        pageErrors: [],
        badResponses: [],
        failedRequests: [],
        cspViolations: [],
        requestCount: 0
    };
    page.on('pageerror', (error) => state.pageErrors.push(error.message));
    page.on('console', (message) => {
        const text = message.text();
        if (message.type() === 'error') {
            state.consoleErrors.push(text);
            if (/content security policy|refused to/i.test(text)) {
                state.cspViolations.push(text);
            }
        } else if (message.type() === 'warning') {
            state.consoleWarnings.push(text);
        }
    });
    page.on('request', () => {
        state.requestCount++;
    });
    page.on('response', (response) => {
        if (response.status() < 400) return;
        let url;
        try { url = new URL(response.url()); } catch { return; }
        state.badResponses.push({
            status: response.status(),
            url: response.url(),
            sameOrigin: url.origin === origin
        });
    });
    page.on('requestfailed', (request) => {
        const failure = request.failure()?.errorText || 'request failed';
        let url;
        try { url = new URL(request.url()); } catch { return; }
        state.failedRequests.push({
            method: request.method(),
            url: request.url(),
            failure,
            sameOrigin: url.origin === origin
        });
    });
    return state;
}

async function collectMetrics(page) {
    return await page.evaluate(() => {
        const vw = window.innerWidth;
        const vh = window.innerHeight;
        const doc = document.documentElement;
        const body = document.body;
        const isVisible = (el) => {
            const style = getComputedStyle(el);
            if (style.display === 'none' || style.visibility === 'hidden' || Number(style.opacity) === 0) return false;
            const rect = el.getBoundingClientRect();
            return rect.width > 1 && rect.height > 1;
        };
        const describe = (el) => {
            let value = el.tagName.toLowerCase();
            if (el.id) value += `#${el.id}`;
            if (el.classList && el.classList.length) {
                value += '.' + Array.from(el.classList).slice(0, 4).join('.');
            }
            const text = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 80);
            return text ? `${value} [${text}]` : value;
        };
        const overflowX = [];
        const clippedText = [];
        const smallTargets = [];
        const brokenImages = [];
        for (const el of document.querySelectorAll('body *')) {
            if (!isVisible(el)) continue;
            const style = getComputedStyle(el);
            const rect = el.getBoundingClientRect();
            if (rect.width > 1 && rect.height > 1) {
                const scrollable = /(auto|scroll)/.test(style.overflowX);
                const fixedOverlay = style.position === 'fixed' && rect.width >= vw - 2 && style.visibility === 'hidden';
                const intersectsViewport = rect.right > 0 && rect.left < vw;
                if (!scrollable && !fixedOverlay && intersectsViewport && (rect.right > vw + 1.5 || rect.left < -1.5)) {
                    overflowX.push({
                        element: describe(el),
                        left: Math.round(rect.left),
                        right: Math.round(rect.right),
                        width: Math.round(rect.width),
                        position: style.position
                    });
                }
            }
            if (el.scrollWidth > el.clientWidth + 2 && el.clientWidth > 0) {
                const textOverflow = /(hidden|clip)/.test(style.overflowX) || style.textOverflow === 'ellipsis' || style.whiteSpace === 'nowrap';
                if (textOverflow && (el.innerText || '').trim().length > 0) {
                    clippedText.push({
                        element: describe(el),
                        clientWidth: el.clientWidth,
                        scrollWidth: el.scrollWidth,
                        overflowX: style.overflowX,
                        textOverflow: style.textOverflow
                    });
                }
            }
            if ((el.tagName === 'BUTTON' || el.tagName === 'A') && rect.width > 0 && rect.height > 0) {
                if (vw <= 500 && (rect.width < 32 || rect.height < 32)) {
                    smallTargets.push({
                        element: describe(el),
                        width: Math.round(rect.width),
                        height: Math.round(rect.height)
                    });
                }
            }
            if (el.tagName === 'IMG' && el.complete && el.naturalWidth === 0 && el.getAttribute('src')) {
                brokenImages.push({ src: el.getAttribute('src'), element: describe(el) });
            }
        }
        const cls = window.__visualCls || { value: 0, entries: [] };
        const iframes = Array.from(document.querySelectorAll('iframe')).map((frame) => ({
            id: frame.id || null,
            src: frame.getAttribute('src') || null,
            title: frame.getAttribute('title') || null
        }));
        return {
            title: document.title,
            url: location.href,
            iframes,
            iframeCount: iframes.length,
            viewport: { width: vw, height: vh },
            document: {
                scrollWidth: doc.scrollWidth,
                clientWidth: doc.clientWidth,
                scrollHeight: doc.scrollHeight,
                bodyScrollWidth: body ? body.scrollWidth : 0,
                bodyScrollHeight: body ? body.scrollHeight : 0
            },
            horizontalOverflow: doc.scrollWidth > vw + 1,
            verticalOverflow: doc.scrollHeight > vh + 1,
            cls: {
                value: Number((cls.value || 0).toFixed(4)),
                entries: (cls.entries || []).slice(0, 20),
                error: cls.error
            },
            bodyTextSample: (body?.innerText || '').replace(/\s+/g, ' ').trim().slice(0, 500),
            overflowElements: overflowX.slice(0, 30),
            overflowElementCount: overflowX.length,
            clippedText: clippedText.slice(0, 30),
            clippedTextCount: clippedText.length,
            smallTargets: smallTargets.slice(0, 20),
            smallTargetCount: smallTargets.length,
            brokenImages: brokenImages.slice(0, 20),
            brokenImageCount: brokenImages.length
        };
    });
}

async function waitSettled(page, extra = 400) {
    await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
    await page.waitForTimeout(extra);
}

async function captureScrollScreens(page, record, proto, viewportName) {
    const container = '.dashboard-app-screen';
    const initial = await page.evaluate((selector) => {
        const el = document.querySelector(selector);
        if (!el) return null;
        return { scrollHeight: el.scrollHeight, clientHeight: el.clientHeight, scrollTop: el.scrollTop };
    }, container);
    if (!initial || initial.scrollHeight <= initial.clientHeight + 4) return;
    record.scrollCapture = {
        container,
        scrollHeight: initial.scrollHeight,
        clientHeight: initial.clientHeight,
        shots: []
    };
    for (let step = 1; step <= 8; step++) {
        const moved = await page.evaluate((selector) => {
            const el = document.querySelector(selector);
            if (!el) return null;
            const before = el.scrollTop;
            const max = Math.max(0, el.scrollHeight - el.clientHeight);
            el.scrollTop = Math.min(max, before + Math.max(120, el.clientHeight - 96));
            return { before, after: el.scrollTop, max };
        }, container);
        if (!moved || moved.after <= moved.before) break;
        await page.waitForTimeout(350);
        const shotPath = join(OUT, 'screenshots', MODE, proto, viewportName, `${record.name}-scroll-${step + 1}.png`);
        await page.screenshot({ path: shotPath, fullPage: false });
        record.screenshots[`scroll${step + 1}`] = shotPath;
        record.scrollCapture.shots.push({ ...moved, path: shotPath });
        if (moved.after >= moved.max - 1) break;
    }
    await page.evaluate((selector) => {
        const el = document.querySelector(selector);
        if (el) el.scrollTop = 0;
    }, container);
    await page.waitForTimeout(200);
}

async function dismissReleaseNotes(page, record, baseOut, proto, viewportName) {
    const highlights = page.locator('.settings-highlight-list');
    const count = await highlights.count();
    if (count === 0) return false;
    try {
        await highlights.first().waitFor({ state: 'visible', timeout: 1500 });
    } catch {
        return false;
    }
    const shotPath = join(baseOut, 'screenshots', MODE, proto, viewportName, `${record.name}-release-notes.png`);
    await page.screenshot({ path: shotPath, fullPage: false });
    record.releaseNotesScreenshot = shotPath;
    const ok = page.locator('.settings-wizard-frame .settings-wizard-actions button').first();
    if (await ok.count()) {
        await ok.click();
        await highlights.first().waitFor({ state: 'detached', timeout: 10000 }).catch(() => undefined);
    }
    await page.locator('.settings-main-layout').waitFor({ state: 'visible', timeout: TIMEOUT }).catch(() => undefined);
    return true;
}

async function handleDashboardWelcome(page, record, proto, viewportName) {
    const welcome = page.locator('.welcome-dialog');
    try {
        await page.waitForFunction(() => {
            const dialog = document.querySelector('.welcome-dialog');
            const screen = document.querySelector('.dashboard-main-screen');
            return Boolean(dialog || screen);
        }, { timeout: 10000 });
    } catch {
        return false;
    }
    if (await welcome.count() === 0 || !(await welcome.first().isVisible().catch(() => false))) {
        return false;
    }
    const shotPath = join(OUT, 'screenshots', MODE, proto, viewportName, `${record.name}-welcome.png`);
    await page.screenshot({ path: shotPath, fullPage: false });
    record.welcomeScreenshot = shotPath;
    const title = normalizeWhitespace(await welcome.locator('.welcome-header').innerText().catch(() => ''));
    const text = normalizeWhitespace(await welcome.innerText());
    record.welcomeDialog = { title, text };
    await welcome.locator('.welcome-actions button').first().click();
    await welcome.first().waitFor({ state: 'detached', timeout: 10000 }).catch(() => undefined);
    await page.locator('.dashboard-main-screen').waitFor({ state: 'visible', timeout: TIMEOUT });
    return true;
}

async function captureTarget(context, target, { baseUrl, proto, viewportName, viewport, isAdmin }) {
    const page = await context.newPage();
    const state = attachObservers(page, baseUrl);
    const targetUrl = isAdmin ? `${baseUrl}/settings/${target.hash}` : `${baseUrl}${target.path}`;
    const record = {
        name: target.name,
        protocol: proto,
        viewport: viewportName,
        requestedUrl: targetUrl,
        consoleErrors: state.consoleErrors,
        consoleWarnings: state.consoleWarnings,
        pageErrors: state.pageErrors,
        badResponses: state.badResponses,
        failedRequests: state.failedRequests,
        cspViolations: state.cspViolations,
        requestCount: 0,
        screenshots: {},
        ok: false
    };
    try {
        const response = await page.goto(targetUrl, { waitUntil: 'domcontentloaded', timeout: TIMEOUT });
        record.httpStatus = response ? response.status() : null;
        record.securityHeaders = response ? await response.allHeaders() : {};
        if (isAdmin || target.name === 'settings') {
            // The settings SPA may show a one-time release-notes splash before
            // the route content becomes visible. Wait briefly for either state.
            await page.waitForFunction(() => Boolean(
                document.querySelector('.settings-highlight-list') ||
                document.querySelector('.settings-main-layout') ||
                document.querySelector('.settings-wizard-frame') ||
                document.querySelector('.settings-status-card')
            ), { timeout: TIMEOUT }).catch(() => undefined);
            await page.waitForTimeout(400);
            await dismissReleaseNotes(page, record, OUT, proto, viewportName);
        }
        if (isAdmin) {
            // A redirect from the splash may have changed the hash; restore the target.
            const hashNow = await page.evaluate(() => window.location.hash);
            if (!hashNow.startsWith(target.hash)) {
                await page.evaluate((nextHash) => { window.location.hash = nextHash; }, target.hash);
                await page.waitForTimeout(600);
            }
        }
        await page.locator(target.waitFor).first().waitFor({ state: 'visible', timeout: TIMEOUT });
        if (target.name === 'dashboard') {
            await handleDashboardWelcome(page, record, proto, viewportName);
        }
        await waitSettled(page, 500);
        if (isAdmin) {
            const hashNow = await page.evaluate(() => window.location.hash);
            if (!hashNow.startsWith(target.hash)) {
                await page.evaluate((nextHash) => { window.location.hash = nextHash; }, target.hash);
                await page.waitForTimeout(600);
                await waitSettled(page, 300);
            }
        }
        if (target.readyCheck) {
            record.readyCheckPassed = await target.readyCheck(page);
        }
        const metrics = await collectMetrics(page);
        record.metrics = metrics;
        record.finalUrl = page.url();
        record.requestCount = state.requestCount;
        const viewportShot = join(OUT, 'screenshots', MODE, proto, viewportName, `${target.name}.png`);
        await page.screenshot({ path: viewportShot, fullPage: false });
        record.screenshots.viewport = viewportShot;
        if (target.name === 'dashboard') {
            await captureScrollScreens(page, record, proto, viewportName);
        }
        if (CAPTURE_FULL) {
            const fullShot = join(OUT, 'screenshots', MODE, proto, viewportName, `${target.name}-full.png`);
            await page.screenshot({ path: fullShot, fullPage: true });
            record.screenshots.full = fullShot;
        }
        record.ok = true;
    } catch (error) {
        record.error = error instanceof Error ? error.message : String(error);
        try {
            const errorShot = join(OUT, 'screenshots', MODE, proto, viewportName, `${target.name}-error.png`);
            await page.screenshot({ path: errorShot, fullPage: false });
            record.screenshots.error = errorShot;
        } catch {
            // ignore screenshot failure
        }
    } finally {
        record.consoleErrors = state.consoleErrors;
        record.consoleWarnings = state.consoleWarnings;
        record.pageErrors = state.pageErrors;
        record.badResponses = state.badResponses;
        record.failedRequests = state.failedRequests;
        record.cspViolations = state.cspViolations;
        record.requestCount = state.requestCount;
        await page.close();
    }
    return record;
}

async function main() {
    const outDir = join(OUT, 'json');
    mkdirSync(outDir, { recursive: true });
    const browser = await chromium.launch({
        executablePath: CHROME,
        headless: true,
        args: [
            '--no-sandbox',
            '--disable-setuid-sandbox',
            '--disable-dev-shm-usage',
            '--host-resolver-rules=MAP eblocker.box 127.0.0.1'
        ]
    });
    const results = {
        startedAt: new Date().toISOString(),
        mode: MODE,
        httpBase: HTTP_BASE,
        httpsBase: HTTPS_BASE,
        xff: XFF,
        deviceName: DEVICE_NAME,
        targets: []
    };
    try {
        for (const proto of PROTOCOLS) {
            const baseUrl = proto === 'https' ? HTTPS_BASE : HTTP_BASE;
            for (const [viewportName, viewport] of Object.entries(VIEWPORTS)) {
                const context = await browser.newContext({
                    viewport,
                    locale: 'de-DE',
                    ignoreHTTPSErrors: true
                });
                // Attach X-Forwarded-For only to the eBlocker origins. Sending it
                // as a global extra header would also hit the cross-origin SSL
                // test endpoint on port 3001 and trigger a CORS preflight that
                // the endpoint does not allow (the real browser never sends XFF;
                // it is added by the proxy).
                await context.route('**/*', async (route) => {
                    const requestUrl = route.request().url();
                    let addXff = false;
                    try {
                        const origin = new URL(requestUrl).origin;
                        addXff = origin === new URL(HTTP_BASE).origin || origin === new URL(HTTPS_BASE).origin;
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
                await installObservers(context);
                const selectedSpa = SPA_TARGETS.filter((target) => !ONLY.length || ONLY.includes(target.name));
                const selectedAdmin = ADMIN_TARGETS.filter((target) => !ONLY.length || ONLY.includes(target.name));
                for (const target of selectedSpa) {
                    if (proto === 'https' && viewportName === 'mobile' && process.env.VISUAL_FULL_MATRIX === '0') continue;
                    const record = await captureTarget(context, target, { baseUrl, proto, viewportName, viewport, isAdmin: false });
                    results.targets.push(record);
                    console.log(`[visual] ${proto} ${viewportName} ${target.name}: ${record.ok ? 'ok' : 'FAIL'} ${record.finalUrl || ''}`);
                }
                for (const target of selectedAdmin) {
                    const record = await captureTarget(context, target, { baseUrl, proto, viewportName, viewport, isAdmin: true });
                    results.targets.push(record);
                    console.log(`[visual] ${proto} ${viewportName} ${target.name}: ${record.ok ? 'ok' : 'FAIL'} ${record.finalUrl || ''}`);
                }
                await context.close();
            }
        }
    } finally {
        await browser.close();
    }
    results.finishedAt = new Date().toISOString();
    const outFile = join(outDir, `${MODE}-visual.json`);
    writeFileSync(outFile, JSON.stringify(results, null, 2));
    const failures = results.targets.filter((item) => !item.ok);
    console.log(`[visual] wrote ${outFile} (${results.targets.length} targets, ${failures.length} failed)`);
    if (failures.length) process.exitCode = 1;
}

main().catch((error) => {
    console.error(error);
    process.exit(1);
});
