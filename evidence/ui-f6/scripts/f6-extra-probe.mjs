#!/usr/bin/env node
import { createRequire } from 'node:module';
import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
const REPO_ROOT = '/tmp/opencode/eblocker';
const require = createRequire(`${REPO_ROOT}/eblocker-ui/package.json`);
const { chromium } = require('playwright-core');
const HTTP_BASE = process.env.F6_HTTP_BASE || 'http://127.0.0.1:13301';
const HTTPS_BASE = process.env.F6_HTTPS_BASE || 'https://eblocker.box:13744';
const OUT = process.env.F6_OUT || '/var/lib/eblocker-vm/evidence/ui-f6';
const CHROME = '/root/.local/bin/chrome-no-sandbox';

async function makeContext(browser, viewport) {
    const context = await browser.newContext({ viewport, locale: 'de-DE', ignoreHTTPSErrors: true });
    const allowed = new Set([new URL(HTTP_BASE).origin, new URL(HTTPS_BASE).origin]);
    await context.route('**/*', async (route) => {
        let add = false;
        try { add = allowed.has(new URL(route.request().url()).origin); } catch { add = false; }
        await route.continue({ headers: add ? { ...route.request().headers(), 'x-forwarded-for': '10.0.2.50' } : route.request().headers() });
    });
    return context;
}

async function dismissReleaseNotes(page) {
    await page.waitForFunction(() => Boolean(
        document.querySelector('.settings-highlight-list') ||
        document.querySelector('.settings-main-layout') ||
        document.querySelector('.settings-wizard-frame') ||
        document.querySelector('.settings-status-card')
    ), { timeout: 20000 }).catch(() => undefined);
    await page.waitForTimeout(400);
    if (await page.locator('.settings-highlight-list').count()) {
        const ok = page.locator('.settings-wizard-frame .settings-wizard-actions button').first();
        if (await ok.count()) await ok.click().catch(() => undefined);
        await page.locator('.settings-main-layout').waitFor({ state: 'visible', timeout: 10000 }).catch(() => undefined);
    }
    const hash = await page.evaluate(() => window.location.hash);
    if (!hash.startsWith('#!/home/license')) {
        await page.evaluate(() => { window.location.hash = '#!/home/license'; });
        await page.waitForTimeout(600);
    }
    await page.locator('.settings-license-view').waitFor({ state: 'visible', timeout: 15000 });
    await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
    await page.waitForTimeout(500);
}

async function pageMetrics(page) {
    return await page.evaluate(() => {
        const round = (n) => Math.round(n * 100) / 100;
        const rect = (el) => {
            if (!el) return null;
            const r = el.getBoundingClientRect();
            return { x: round(r.x), y: round(r.y), width: round(r.width), height: round(r.height) };
        };
        const overflow = [];
        for (const el of document.querySelectorAll('body *')) {
            const style = getComputedStyle(el);
            if (style.display === 'none' || style.visibility === 'hidden' || Number(style.opacity) === 0) continue;
            const r = el.getBoundingClientRect();
            if (!(r.width > 1 && r.height > 1)) continue;
            const scrollable = /(auto|scroll)/.test(style.overflowX);
            if (!scrollable && r.right > window.innerWidth + 1.5) {
                overflow.push({ tag: el.tagName, cls: String(el.className || '').slice(0, 60), right: Math.round(r.right) });
            }
        }
        return {
            viewport: { width: window.innerWidth, height: window.innerHeight },
            document: { scrollWidth: document.documentElement.scrollWidth, clientWidth: document.documentElement.clientWidth },
            horizontalOverflow: document.documentElement.scrollWidth > window.innerWidth + 1,
            overflowElements: overflow.slice(0, 20)
        };
    });
}

async function main() {
    const browser = await chromium.launch({
        executablePath: CHROME,
        headless: true,
        args: ['--no-sandbox', '--disable-setuid-sandbox', '--disable-dev-shm-usage', '--host-resolver-rules=MAP eblocker.box 127.0.0.1']
    });
    const result = { startedAt: new Date().toISOString(), mobile390: {}, narrow320: {} };
    try {
        // 390x844 phone: touch target rects and HTTPS connection-test link.
        {
            const context = await makeContext(browser, { width: 390, height: 844 });
            const page = await context.newPage();
            await page.goto(`${HTTP_BASE}/advice/`, { waitUntil: 'domcontentloaded', timeout: 30000 });
            await page.locator('.advice-frame').waitFor({ state: 'visible', timeout: 20000 });
            await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
            await page.waitForTimeout(700);
            result.mobile390.adviceNotificationClose = await page.evaluate(() => {
                const el = document.querySelector('.notification-close');
                const r = el ? el.getBoundingClientRect() : null;
                const style = el ? getComputedStyle(el) : null;
                return r ? { width: Math.round(r.width), height: Math.round(r.height), display: style.display, padding: style.padding } : null;
            });
            await page.goto(`${HTTP_BASE}/settings/#!/home/license`, { waitUntil: 'domcontentloaded', timeout: 30000 });
            await dismissReleaseNotes(page);
            result.mobile390.settingsToolbar = await page.evaluate(() => {
                const title = document.querySelector('.settings-toolbar-title');
                const icon = document.querySelector('.settings-logo-mobile');
                const brand = document.querySelector('.toolbar-brand-text');
                const r = title ? title.getBoundingClientRect() : null;
                return {
                    title: r ? { width: Math.round(r.width), height: Math.round(r.height) } : null,
                    titleScrollWidth: title ? title.scrollWidth : null,
                    titleClientWidth: title ? title.clientWidth : null,
                    titleText: title ? title.innerText : null,
                    titleWhiteSpace: title ? getComputedStyle(title).whiteSpace : null,
                    titleOverflow: title ? getComputedStyle(title).overflow : null,
                    iconDisplay: icon ? getComputedStyle(icon).display : null,
                    iconRect: icon ? rect(icon) : null,
                    brandDisplay: brand ? getComputedStyle(brand).display : null
                };
                function rect(el) { const b = el.getBoundingClientRect(); return { width: Math.round(b.width), height: Math.round(b.height) }; }
            });
            await page.close();

            const httpsPage = await context.newPage();
            await httpsPage.goto(`${HTTPS_BASE}/dashboard/`, { waitUntil: 'domcontentloaded', timeout: 30000 });
            await httpsPage.locator('.dashboard-main-wrapper').waitFor({ state: 'visible', timeout: 20000 });
            const welcome = httpsPage.locator('.welcome-dialog');
            if (await welcome.count() && await welcome.first().isVisible().catch(() => false)) {
                await welcome.locator('.welcome-actions button').first().click();
                await welcome.first().waitFor({ state: 'detached', timeout: 10000 }).catch(() => undefined);
            }
            await httpsPage.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
            await httpsPage.waitForTimeout(1200);
            result.mobile390.httpsDashboardHttpLink = await httpsPage.evaluate(() => {
                const el = document.querySelector('.connection-test-http-link a');
                if (!el) return null;
                const r = el.getBoundingClientRect();
                return { width: Math.round(r.width), height: Math.round(r.height), display: getComputedStyle(el).display, text: el.innerText };
            });
            await context.close();
        }
        // 320x700 narrow phone: no overflow and clean heading/title wrapping.
        {
            const context = await makeContext(browser, { width: 320, height: 700 });
            const page = await context.newPage();
            await page.goto(`${HTTP_BASE}/advice/`, { waitUntil: 'domcontentloaded', timeout: 30000 });
            await page.locator('.advice-frame').waitFor({ state: 'visible', timeout: 20000 });
            await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
            await page.waitForTimeout(700);
            const advice = await pageMetrics(page);
            advice.heading = await page.evaluate(() => {
                const title = document.querySelector('.advice-title');
                const logo = document.querySelector('.advice-logo');
                const frame = document.querySelector('.advice-frame');
                let lines = 0;
                if (title) {
                    const range = document.createRange();
                    range.selectNodeContents(title);
                    lines = new Set(Array.from(range.getClientRects()).map((r) => Math.round(r.y))).size;
                }
                const tr = title ? title.getBoundingClientRect() : null;
                const lr = logo ? logo.getBoundingClientRect() : null;
                const fr = frame ? frame.getBoundingClientRect() : null;
                return {
                    titleText: title ? title.innerText : null,
                    lineCount: lines,
                    titleRect: tr ? { x: Math.round(tr.x), right: Math.round(tr.right), width: Math.round(tr.width), height: Math.round(tr.height) } : null,
                    logoRect: lr ? { x: Math.round(lr.x), right: Math.round(lr.right), width: Math.round(lr.width), height: Math.round(lr.height) } : null,
                    frameRect: fr ? { x: Math.round(fr.x), right: Math.round(fr.right), width: Math.round(fr.width), height: Math.round(fr.height) } : null,
                    frameOverflow: frame ? { scrollWidth: frame.scrollWidth, clientWidth: frame.clientWidth } : null
                };
            });
            const dir = join(OUT, 'screenshots', 'after-f6', 'narrow320');
            mkdirSync(dir, { recursive: true });
            await page.screenshot({ path: join(dir, 'advice.png'), fullPage: false });
            await page.goto(`${HTTP_BASE}/settings/#!/home/license`, { waitUntil: 'domcontentloaded', timeout: 30000 });
            await dismissReleaseNotes(page);
            const settings = await pageMetrics(page);
            settings.toolbar = await page.evaluate(() => {
                const title = document.querySelector('.settings-toolbar-title');
                const r = title ? title.getBoundingClientRect() : null;
                return title ? {
                    titleText: title.innerText,
                    rect: r ? { x: Math.round(r.x), right: Math.round(r.right), width: Math.round(r.width), height: Math.round(r.height) } : null,
                    clientWidth: title.clientWidth,
                    scrollWidth: title.scrollWidth,
                    clientHeight: title.clientHeight,
                    scrollHeight: title.scrollHeight
                } : null;
            });
            await page.screenshot({ path: join(dir, 'settings.png'), fullPage: false });
            await page.goto(`${HTTP_BASE}/dashboard/`, { waitUntil: 'domcontentloaded', timeout: 30000 });
            await page.locator('.dashboard-main-wrapper').waitFor({ state: 'visible', timeout: 20000 });
            await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
            await page.waitForTimeout(700);
            const dashboard = await pageMetrics(page);
            await page.screenshot({ path: join(dir, 'dashboard.png'), fullPage: false });
            result.narrow320 = { advice, settings, dashboard };
            await context.close();
        }
    } finally {
        await browser.close();
    }
    result.finishedAt = new Date().toISOString();
    writeFileSync(join(OUT, 'json', 'f6-extra-probe.json'), JSON.stringify(result, null, 2));
    console.log(JSON.stringify(result, null, 2));
}
main().catch((error) => { console.error(error); process.exit(1); });
