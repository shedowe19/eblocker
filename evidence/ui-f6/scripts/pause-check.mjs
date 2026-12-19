#!/usr/bin/env node
/*
 * Focused pause-handoff verification:
 *  A) top-level controlbar (standalone /controlbar/) -> Pause -> dashboard pauses device.
 *  B) cross-site third-party page with the real controlbar inlay (HTTP, parent
 *     localhost vs. iframe 127.0.0.1) -> Pause -> dashboard does NOT pause,
 *     demonstrating cross-site storage partitioning of the localStorage handoff.
 */
import { createRequire } from 'node:module';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const REPO_ROOT = '/tmp/opencode/eblocker';
const require = createRequire(`${REPO_ROOT}/eblocker-ui/package.json`);
const { chromium, request } = require('playwright-core');
const HTTP_BASE = trim(process.env.CHECK_HTTP_BASE || 'http://127.0.0.1:13200');
const XFF = process.env.CHECK_XFF || '10.0.2.50';
const OUT = process.env.CHECK_OUT || '/var/lib/eblocker-vm/evidence/ui';
const CHROME = process.env.CHECK_CHROMIUM || '/root/.local/bin/chrome-no-sandbox';
const INLAY_DIR = join(REPO_ROOT, 'eblocker-icapserver/src/main/resources/html-inlays');

function trim(v) { return String(v || '').replace(/\/+$/, ''); }
function norm(v) { return String(v || '').replace(/\s+/g, ' ').trim(); }

async function apiJson(api, path, token) {
    const r = await api.get(path, { headers: token ? { Authorization: `Bearer ${token}` } : {} });
    const text = await r.text();
    let body; try { body = text ? JSON.parse(text) : undefined; } catch { body = text; }
    return { status: r.status(), body };
}
async function token(api, ctx) { return (await apiJson(api, `/api/token/${ctx}`)).body.token; }
async function resetPause(api, deviceId) {
    const t = await token(api, 'DASHBOARD');
    await api.put(`/api/device/pause/${encodeURIComponent(deviceId)}`, { headers: { Authorization: `Bearer ${t}` }, data: { pausing: 0 } });
    return (await apiJson(api, `/api/device/pause/${encodeURIComponent(deviceId)}`, t)).body;
}
async function resetDialogFlags(api) {
    const t = await token(api, 'CONTROLBAR');
    const headers = { Authorization: `Bearer ${t}` };
    await api.post('/api/device/dialogStatus', { headers, data: { showPauseDialog: true } });
    await api.post('/api/device/dialogStatusDoNotShowAgain', { headers, data: { doNotShowPauseDialogAgain: true } });
    return {
        show: (await apiJson(api, '/api/device/dialogStatus', t)).body,
        doNotShow: (await apiJson(api, '/api/device/dialogStatusDoNotShowAgain', t)).body
    };
}

function buildInlayHtml(proto, controlbarUrl, pageContextId) {
    const template = readFileSync(join(INLAY_DIR, 'controlbar-inlay.xhtml'), 'utf8');
    const css = readFileSync(join(INLAY_DIR, 'css/controlbar-inlay.css'), 'utf8');
    const js = readFileSync(join(INLAY_DIR, 'js/controlbar-inlay.js'), 'utf8');
    const replace = (input) => {
        let out = input;
        const tokens = {
            '@EBLOCKER_BASEURL@': controlbarUrl, '@EBLOCKER_CONTROL_BAR_URL@': controlbarUrl,
            '@EBLOCKER_ICON_POSITION@': 'eblocker-icon-right', '@EBLOCKER_ICON_POSITION_ATTRIBUTE@': 'right',
            '@EBLOCKER_PAGE_CONTEXT_ID@': pageContextId, '@EBLOCKER_CLASS_WHITELISTED@': 'eblocker-semitransparent',
            '@EBLOCKER_WARNING@': 'none', '@EBLOCKER_HIDE_ICON_ENABLED@': 'false',
            '@EBLOCKER_HIDE_ICON_AFTER_SECONDS@': '---', '@EBLOCKER_REMINDER_ENABLED@': 'false',
            '@EBLOCKER_WELCOME_ENABLED@': 'false', '@EBLOCKER_CSP_NONCE@': ''
        };
        for (const [k, v] of Object.entries(tokens)) out = out.split(k).join(v);
        return out;
    };
    return `<!doctype html><html><head><meta charset="utf-8"><title>cross-site harness</title>
<style>body{margin:0;font-family:sans-serif;padding:24px}</style></head><body>
<h1>Cross-site page (localhost)</h1><p>Parent origin differs from the eBlocker iframe site.</p>
<style id="eblocker-style" type="text/css">${css}</style>
${replace(template)}
<script id="eblocker-script" type="text/javascript">${replace(js)}</script>
</body></html>`;
}

function observe(page) {
    const state = { consoleErrors: [], pageErrors: [], failedRequests: [], badResponses: [] };
    page.on('console', (m) => { if (m.type() === 'error') state.consoleErrors.push({ text: m.text(), url: m.location().url || '' }); });
    page.on('pageerror', (e) => state.pageErrors.push(e.message));
    page.on('requestfailed', (r) => state.failedRequests.push({ url: r.url(), failure: r.failure()?.errorText || 'failed' }));
    page.on('response', (r) => { if (r.status() >= 400) state.badResponses.push({ status: r.status(), url: r.url() }); });
    return state;
}

async function waitDashboardReady(popup) {
    await popup.waitForURL(/\/dashboard\//, { timeout: 12000 }).catch(() => undefined);
    await popup.locator('.dashboard-main-wrapper').waitFor({ state: 'visible', timeout: 12000 }).catch(() => undefined);
    const welcome = popup.locator('.welcome-dialog');
    if (await welcome.count() && await welcome.first().isVisible().catch(() => false)) {
        await welcome.locator('.welcome-actions button').first().click();
        await welcome.waitFor({ state: 'detached', timeout: 8000 }).catch(() => undefined);
    }
    await popup.locator('.dashboard-main-screen').waitFor({ state: 'visible', timeout: 12000 }).catch(() => undefined);
    await popup.waitForTimeout(1000);
}

async function newBaseContext(browser, viewport = { width: 1280, height: 900 }) {
    const context = await browser.newContext({ viewport, locale: 'de-DE', ignoreHTTPSErrors: true });
    const allowed = new Set([new URL(HTTP_BASE).origin]);
    await context.route('**/*', async (route) => {
        let add = false;
        try { add = allowed.has(new URL(route.request().url()).origin); } catch { add = false; }
        if (add) await route.continue({ headers: { ...route.request().headers(), 'x-forwarded-for': XFF } });
        else await route.continue();
    });
    return context;
}

async function main() {
    mkdirSync(join(OUT, 'json'), { recursive: true });
    mkdirSync(join(OUT, 'screenshots', 'pause-handoff'), { recursive: true });
    const api = await request.newContext({ baseURL: HTTP_BASE, extraHTTPHeaders: { 'X-Forwarded-For': XFF } });
    const browser = await chromium.launch({
        executablePath: CHROME,
        headless: true,
        args: [
            '--no-sandbox', '--disable-setuid-sandbox', '--disable-dev-shm-usage',
            '--host-resolver-rules=MAP eblocker.box 127.0.0.1',
            '--disable-features=LocalNetworkAccessChecks,PrivateNetworkAccessSendPreflights,PrivateNetworkAccessRespectPreflightResults'
        ]
    });
    const result = { startedAt: new Date().toISOString(), topLevel: {}, crossSiteHttp: {}, resetAfter: null };
    try {
        const cbToken = await token(api, 'CONTROLBAR');
        const device = (await apiJson(api, '/api/controlbar/device', cbToken)).body;
        const deviceId = device.id;
        result.deviceId = deviceId;

        // A) Top-level controlbar.
        result.flagsBeforeTopLevel = await resetDialogFlags(api);
        {
            const context = await newBaseContext(browser);
            const page = await context.newPage();
            const obs = observe(page);
            const info = { checks: [], screenshots: {} };
            try {
                await page.goto(`${HTTP_BASE}/controlbar/#!/pause-check`, { waitUntil: 'domcontentloaded' });
                await page.locator('.controlbar[role="toolbar"]').waitFor({ state: 'visible', timeout: 15000 });
                await page.waitForTimeout(500);
                const popupPromise = context.waitForEvent('page', { timeout: 10000 }).catch(() => null);
                await page.locator('.controlbar-entry').filter({ has: page.locator('.controlbar-label', { hasText: /^Pause$/ }) }).locator('.controlbar-entry-button').click();
                const dialog = page.locator('.pause-confirmation-dialog');
                await dialog.waitFor({ state: 'visible', timeout: 8000 });
                info.dialogShown = true;
                const shot = join(OUT, 'screenshots', 'pause-handoff', 'top-level-pause-dialog.png');
                await page.screenshot({ path: shot });
                info.screenshots.dialog = shot;
                await dialog.locator('.controlbar-link').click();
                const popup = await popupPromise;
                const popupObs = popup ? observe(popup) : null;
                await popup.waitForLoadState('domcontentloaded', { timeout: 12000 }).catch(() => undefined);
                await waitDashboardReady(popup);
                info.popupUrl = await popup.evaluate(() => location.href).catch(() => popup.url());
                const pauseCard = popup.locator('#PAUSE');
                await pauseCard.waitFor({ state: 'visible', timeout: 8000 });
                await popup.waitForTimeout(1000);
                info.pauseCardText = norm(await pauseCard.innerText());
                const stop = pauseCard.locator('button').filter({ hasText: /Stop Pause|Pause beenden/ });
                info.stopButtonVisible = await stop.count() > 0;
                const dt = await token(api, 'DASHBOARD');
                info.statusAfterPause = (await apiJson(api, `/api/device/pause/${encodeURIComponent(deviceId)}`, dt)).body;
                info.pausedScreenshot = join(OUT, 'screenshots', 'pause-handoff', 'top-level-paused-dashboard.png');
                await popup.screenshot({ path: info.pausedScreenshot });
                info.checks.push({ name: 'top-level-pause-sets-backend', passed: Number(info.statusAfterPause?.pausing) > 0, details: info.statusAfterPause });
                info.checks.push({ name: 'top-level-dashboard-shows-paused', passed: info.stopButtonVisible, details: info.pauseCardText.slice(0, 200) });
                if (info.stopButtonVisible) {
                    await stop.click();
                    let cleared;
                    for (let i = 0; i < 12; i++) {
                        await popup.waitForTimeout(400);
                        cleared = (await apiJson(api, `/api/device/pause/${encodeURIComponent(deviceId)}`, dt)).body;
                        if (Number(cleared?.pausing) === 0) break;
                    }
                    info.statusAfterStop = cleared;
                    info.checks.push({ name: 'top-level-stop-clears-pause', passed: Number(cleared?.pausing) === 0, details: cleared });
                    await popup.screenshot({ path: join(OUT, 'screenshots', 'pause-handoff', 'top-level-after-stop.png') });
                }
                if (popupObs) info.popupConsole = popupObs;
                await popup.close().catch(() => undefined);
            } catch (error) {
                info.error = String(error);
                await page.screenshot({ path: join(OUT, 'screenshots', 'pause-handoff', 'top-level-error.png') }).catch(() => undefined);
            } finally {
                info.console = obs;
                await context.close();
            }
            result.topLevel = info;
            await resetPause(api, deviceId);
        }

        // B) Cross-site HTTP inlay (parent http://localhost:13201, iframe http://127.0.0.1:13200).
        result.flagsBeforeCrossSite = await resetDialogFlags(api);
        {
            const context = await newBaseContext(browser);
            const parentUrl = 'http://localhost:13201/article.html';
            const html = buildInlayHtml('http', HTTP_BASE, 'cross-site-pause');
            await context.route(parentUrl, (route) => route.fulfill({ status: 200, contentType: 'text/html; charset=utf-8', body: html }));
            await context.route('**/pagecontext/*/top', (route) => route.fulfill({ status: 204, body: '', headers: { 'Access-Control-Allow-Origin': '*' } }));
            const page = await context.newPage();
            const obs = observe(page);
            const info = { checks: [], screenshots: {} };
            try {
                await page.goto(parentUrl, { waitUntil: 'domcontentloaded' });
                await page.locator('#eblocker-icon-right').waitFor({ state: 'visible', timeout: 10000 });
                await page.waitForTimeout(600);
                await page.locator('#eblocker-icon-right').click();
                await page.waitForFunction(() => Boolean(document.getElementById('eblocker-overlay-iframe') && document.querySelector('#eblocker-overlay') && getComputedStyle(document.getElementById('eblocker-overlay')).display !== 'none'), { timeout: 10000 });
                let frame = null;
                for (let i = 0; i < 30 && !frame; i++) { frame = page.frames().find((f) => f.url().includes('/controlbar/')); if (!frame) await page.waitForTimeout(150); }
                if (!frame) throw new Error('controlbar frame missing');
                await frame.locator('.controlbar[role="toolbar"]').waitFor({ state: 'visible', timeout: 10000 });
                await page.waitForTimeout(500);
                info.parentOrigin = await page.evaluate(() => location.origin);
                info.frameOrigin = await frame.evaluate(() => location.origin);
                info.crossSite = Boolean(info.parentOrigin && info.frameOrigin && info.parentOrigin !== info.frameOrigin);
                const popupPromise = context.waitForEvent('page', { timeout: 10000 }).catch(() => null);
                await frame.locator('.controlbar-entry').filter({ has: frame.locator('.controlbar-label', { hasText: /^Pause$/ }) }).locator('.controlbar-entry-button').click();
                const dialog = frame.locator('.pause-confirmation-dialog');
                await dialog.waitFor({ state: 'visible', timeout: 8000 });
                const shot = join(OUT, 'screenshots', 'pause-handoff', 'cross-site-pause-dialog.png');
                await page.screenshot({ path: shot });
                info.screenshots.dialog = shot;
                await dialog.locator('.controlbar-link').click();
                await page.waitForTimeout(200);
                info.handoffInFrame = await frame.evaluate(() => {
                    try { return localStorage.getItem('eblocker.dashboard.pauseHandoff') ? 'present' : 'missing'; } catch (e) { return String(e); }
                });
                const popup = await popupPromise;
                const popupObs = popup ? observe(popup) : null;
                await popup.waitForLoadState('domcontentloaded', { timeout: 12000 }).catch(() => undefined);
                await waitDashboardReady(popup);
                info.popupUrl = await popup.evaluate(() => location.href).catch(() => popup.url());
                const pauseCard = popup.locator('#PAUSE');
                await pauseCard.waitFor({ state: 'visible', timeout: 8000 });
                await popup.waitForTimeout(1000);
                info.pauseCardText = norm(await pauseCard.innerText());
                info.stopButtonVisible = await pauseCard.locator('button').filter({ hasText: /Stop Pause|Pause beenden/ }).count() > 0;
                const dt = await token(api, 'DASHBOARD');
                info.statusAfterPause = (await apiJson(api, `/api/device/pause/${encodeURIComponent(deviceId)}`, dt)).body;
                info.screenshot = join(OUT, 'screenshots', 'pause-handoff', 'cross-site-dashboard-without-pause.png');
                await popup.screenshot({ path: info.screenshot });
                // Expected product defect: handoff fails across storage partitions.
                info.checks.push({ name: 'cross-site-pause-handoff-reaches-dashboard', passed: Number(info.statusAfterPause?.pausing) > 0, details: { status: info.statusAfterPause, popupUrl: info.popupUrl, pauseCard: info.pauseCardText.slice(0, 160), handoffInFrame: info.handoffInFrame } });
                info.checks.push({ name: 'cross-site-dashboard-shows-paused-card', passed: info.stopButtonVisible, details: info.pauseCardText.slice(0, 160) });
                if (popupObs) info.popupConsole = popupObs;
                await popup.close().catch(() => undefined);
            } catch (error) {
                info.error = String(error);
                await page.screenshot({ path: join(OUT, 'screenshots', 'pause-handoff', 'cross-site-error.png') }).catch(() => undefined);
            } finally {
                info.console = obs;
                await context.close();
            }
            result.crossSiteHttp = info;
        }
        result.resetAfter = { pause: await resetPause(api, deviceId), flags: await resetDialogFlags(api) };
    } finally {
        result.finishedAt = new Date().toISOString();
        await api.dispose().catch(() => undefined);
        await browser.close();
    }
    const outFile = join(OUT, 'json', 'pause-handoff.json');
    writeFileSync(outFile, JSON.stringify(result, null, 2));
    console.log(`[pause] wrote ${outFile}`);
    console.log('[pause] topLevel:', JSON.stringify(result.topLevel.checks || []));
    console.log('[pause] crossSiteHttp:', JSON.stringify(result.crossSiteHttp.checks || []));
    resolveExit(result);
}

function resolveExit(result) {
    const topFailed = (result.topLevel.checks || []).some((c) => !c.passed) || result.topLevel.error;
    if (topFailed) process.exitCode = 3;
}

main().catch((e) => { console.error(e); process.exit(1); });
