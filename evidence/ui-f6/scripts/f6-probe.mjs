#!/usr/bin/env node
/*
 * Focused F6 probe (before/after):
 * - Advice heading geometry + detailed layout-shift entries (rects, timestamps)
 * - Mobile clipped toolbar titles, touch-target sizes
 * - Screenshots for advice/settings/controlbar/dashboard mobile
 *
 * Usage: node f6-probe.mjs <label> [protocols]
 */
import { createRequire } from 'node:module';
import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const REPO_ROOT = process.env.F6_REPO_ROOT || '/tmp/opencode/eblocker';
const require = createRequire(`${REPO_ROOT}/eblocker-ui/package.json`);
const { chromium } = require('playwright-core');

const label = process.argv[2] || 'probe';
const protocols = (process.argv[3] || 'http').split(',').map((p) => p.trim()).filter(Boolean);
const OUT = process.env.F6_OUT || '/var/lib/eblocker-vm/evidence/ui-f6';
const HTTP_BASE = (process.env.F6_HTTP_BASE || 'http://127.0.0.1:13301').replace(/\/+$/, '');
const HTTPS_BASE = (process.env.F6_HTTPS_BASE || 'https://eblocker.box:13744').replace(/\/+$/, '');
const XFF = process.env.F6_XFF || '10.0.2.50';
const CHROME = process.env.F6_CHROMIUM || '/root/.local/bin/chrome-no-sandbox';
const VIEWPORTS = {
    desktop: { width: 1280, height: 900 },
    mobile: { width: 390, height: 844 }
};
const ADMIN_HASHES = [
    { name: 'settings', hash: '#!/home/license', waitFor: '.settings-license-view' },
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
        window.__f6Cls = { value: 0, entries: [], timeline: [] };
        const t0 = performance.now();
        const stamp = () => Math.round(performance.now());
        window.__f6Cls.timeline.push({ t: 0, event: 'init' });
        try {
            new MutationObserver(() => {
                if (document.querySelector('.notification-region, .dashboard-notification-region, .settings-notification-region')) {
                    if (!window.__f6Cls.notificationSeen) {
                        window.__f6Cls.notificationSeen = true;
                        window.__f6Cls.timeline.push({ t: stamp(), event: 'notification-inserted' });
                    }
                }
                if (document.querySelector('.advice-parent')) {
                    if (!window.__f6Cls.adviceParentSeen) {
                        window.__f6Cls.adviceParentSeen = true;
                        window.__f6Cls.timeline.push({ t: stamp(), event: 'advice-parent-inserted' });
                    }
                }
                if (document.querySelector('.advice-frame')) {
                    if (!window.__f6Cls.adviceFrameSeen) {
                        window.__f6Cls.adviceFrameSeen = true;
                        window.__f6Cls.timeline.push({ t: stamp(), event: 'advice-frame-inserted' });
                    }
                }
            }).observe(document.documentElement, { childList: true, subtree: true });
            document.addEventListener('DOMContentLoaded', () => window.__f6Cls.timeline.push({ t: stamp(), event: 'DOMContentLoaded' }));
            window.addEventListener('load', () => window.__f6Cls.timeline.push({ t: stamp(), event: 'load' }));
            const observer = new PerformanceObserver((list) => {
                for (const entry of list.getEntries()) {
                    const info = {
                        value: entry.value,
                        startTime: Math.round(entry.startTime),
                        hadRecentInput: entry.hadRecentInput,
                        sources: (entry.sources || []).map((source) => {
                            const node = source.node;
                            let selector = '';
                            if (node && node.nodeType === 1) {
                                selector = node.tagName.toLowerCase();
                                if (node.id) selector += `#${node.id}`;
                                if (node.classList && node.classList.length) selector += `.${Array.from(node.classList).slice(0, 4).join('.')}`;
                            } else if (node && node.nodeType === 3) {
                                selector = '#text(' + String(node.textContent || '').slice(0, 30) + ')';
                            }
                            return {
                                selector,
                                previousRect: source.previousRect ? {
                                    x: Math.round(source.previousRect.x), y: Math.round(source.previousRect.y),
                                    width: Math.round(source.previousRect.width), height: Math.round(source.previousRect.height)
                                } : null,
                                currentRect: source.currentRect ? {
                                    x: Math.round(source.currentRect.x), y: Math.round(source.currentRect.y),
                                    width: Math.round(source.currentRect.width), height: Math.round(source.currentRect.height)
                                } : null
                            };
                        })
                    };
                    window.__f6Cls.entries.push(info);
                    if (!entry.hadRecentInput) {
                        window.__f6Cls.value += entry.value;
                    }
                    window.__f6Cls.timeline.push({ t: Math.round(entry.startTime), event: 'layout-shift', value: Number(entry.value.toFixed(4)), selector: info.sources.map((s) => s.selector).join(',') });
                }
            });
            observer.observe({ type: 'layout-shift', buffered: true });
        } catch (error) {
            window.__f6Cls.error = String(error);
        }
    });
}

function isEblockerOrigin(url) {
    try {
        const origin = new URL(url).origin;
        return origin === new URL(HTTP_BASE).origin || origin === new URL(HTTPS_BASE).origin;
    } catch {
        return false;
    }
}

async function setupContext(browser, viewport, proto, baseUrl) {
    const context = await browser.newContext({ viewport, locale: 'de-DE', ignoreHTTPSErrors: true });
    await context.route('**/*', async (route) => {
        if (isEblockerOrigin(route.request().url())) {
            await route.continue({ headers: { ...route.request().headers(), 'x-forwarded-for': XFF } });
        } else {
            await route.continue();
        }
    });
    await installObservers(context);
    const page = await context.newPage();
    const errors = [];
    page.on('pageerror', (error) => errors.push('pageerror: ' + error.message));
    page.on('console', (message) => {
        if (message.type() === 'error') errors.push('console: ' + message.text());
    });
    return { context, page, errors, baseUrl, proto };
}

async function readMetrics(page) {
    return await page.evaluate(() => {
        const round = (n) => Math.round(n * 100) / 100;
        const rect = (el) => {
            if (!el) return null;
            const r = el.getBoundingClientRect();
            return { x: round(r.x), y: round(r.y), width: round(r.width), height: round(r.height), top: round(r.top), bottom: round(r.bottom) };
        };
        const describe = (el) => {
            let value = el.tagName.toLowerCase();
            if (el.id) value += `#${el.id}`;
            if (el.classList && el.classList.length) value += '.' + Array.from(el.classList).slice(0, 4).join('.');
            const text = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 80);
            return text ? `${value} [${text}]` : value;
        };
        const clippedText = [];
        const smallTargets = [];
        const overflowX = [];
        for (const el of document.querySelectorAll('body *')) {
            const style = getComputedStyle(el);
            if (style.display === 'none' || style.visibility === 'hidden' || Number(style.opacity) === 0) continue;
            const r = el.getBoundingClientRect();
            if (!(r.width > 1 && r.height > 1)) continue;
            if (el.scrollWidth > el.clientWidth + 2 && el.clientWidth > 0) {
                const textOverflow = /(hidden|clip)/.test(style.overflowX) || style.textOverflow === 'ellipsis' || style.whiteSpace === 'nowrap';
                if (textOverflow && (el.innerText || '').trim().length > 0) {
                    clippedText.push({
                        element: describe(el),
                        clientWidth: el.clientWidth,
                        scrollWidth: el.scrollWidth,
                        overflowX: style.overflowX,
                        textOverflow: style.textOverflow,
                        whiteSpace: style.whiteSpace
                    });
                }
            }
            if ((el.tagName === 'BUTTON' || el.tagName === 'A') && window.innerWidth <= 500 && (r.width < 32 || r.height < 32)) {
                smallTargets.push({ element: describe(el), width: Math.round(r.width), height: Math.round(r.height) });
            }
            const scrollable = /(auto|scroll)/.test(style.overflowX);
            if (!scrollable && r.right > window.innerWidth + 1.5) {
                overflowX.push({ element: describe(el), left: Math.round(r.left), right: Math.round(r.right), width: Math.round(r.width) });
            }
        }
        const headingText = document.querySelector('.advice-title');
        let headingLines = [];
        let headingLineCount = 0;
        if (headingText) {
            const range = document.createRange();
            range.selectNodeContents(headingText);
            const rects = Array.from(range.getClientRects()).map((r) => ({ x: round(r.x), y: round(r.y), width: round(r.width), height: round(r.height) }));
            headingLines = rects;
            const distinctY = new Set(rects.map((r) => Math.round(r.y)));
            headingLineCount = distinctY.size;
        }
        const toolbarTitle = document.querySelector('.settings-toolbar-title');
        const toolbarHeading = document.querySelector('.settings-toolbar-heading');
        const toolbarBrand = document.querySelector('.toolbar-brand-text');
        const toolbarLogoArea = document.querySelector('.settings-toolbar-logo-area');
        const adviceFrame = document.querySelector('.advice-frame');
        const adviceParent = document.querySelector('.advice-parent');
        const notificationRegion = document.querySelector('.notification-region, .dashboard-notification-region, .settings-notification-region');
        const navButtons = Array.from(document.querySelectorAll('.controlbar-navigation')).map((el) => ({ rect: rect(el), icon: rect(el.querySelector('img')) }));
        const dropdownToggles = Array.from(document.querySelectorAll('.dashboard-dropdown-toggle')).map((el) => ({ rect: rect(el), icon: rect(el.querySelector('img')) }));
        const cardTitleToggles = Array.from(document.querySelectorAll('.dashboard-card-title-toggle')).map((el) => ({ rect: rect(el), text: (el.innerText || '').trim().slice(0, 40) }));
        const helpButtons = Array.from(document.querySelectorAll('.settings-help-button')).map((el) => ({ rect: rect(el), text: (el.innerText || '').trim() }));
        const iconButtons = Array.from(document.querySelectorAll('.settings-icon-button')).map((el) => ({ rect: rect(el), label: el.getAttribute('aria-label') || el.getAttribute('title') || '' }));
        const cls = window.__f6Cls || { value: 0, entries: [], timeline: [] };
        return {
            url: location.href,
            viewport: { width: window.innerWidth, height: window.innerHeight },
            document: {
                scrollWidth: document.documentElement.scrollWidth,
                clientWidth: document.documentElement.clientWidth,
                scrollHeight: document.documentElement.scrollHeight,
                bodyScrollWidth: document.body.scrollWidth,
                bodyScrollHeight: document.body.scrollHeight
            },
            horizontalOverflow: document.documentElement.scrollWidth > window.innerWidth + 1,
            overflowElements: overflowX.slice(0, 30),
            clippedText,
            smallTargets,
            cls: {
                value: Number((cls.value || 0).toFixed(4)),
                entries: cls.entries || [],
                timeline: cls.timeline || []
            },
            advice: adviceParent ? {
                parent: rect(adviceParent),
                frame: rect(adviceFrame),
                frameStyle: adviceFrame ? {
                    padding: getComputedStyle(adviceFrame).padding,
                    maxWidth: getComputedStyle(adviceFrame).maxWidth,
                    width: getComputedStyle(adviceFrame).width
                } : null,
                titleRow: rect(document.querySelector('.advice-title-row')),
                logo: rect(document.querySelector('.advice-logo')),
                title: rect(headingText),
                titleText: headingText ? headingText.innerText : null,
                titleStyle: headingText ? {
                    fontSize: getComputedStyle(headingText).fontSize,
                    lineHeight: getComputedStyle(headingText).lineHeight,
                    whiteSpace: getComputedStyle(headingText).whiteSpace,
                    overflowWrap: getComputedStyle(headingText).overflowWrap,
                    wordBreak: getComputedStyle(headingText).wordBreak,
                    scrollWidth: headingText.scrollWidth,
                    clientWidth: headingText.clientWidth
                } : null,
                headingLines,
                headingLineCount,
                notification: rect(notificationRegion),
                notificationText: notificationRegion ? notificationRegion.innerText.trim() : null,
                frameOverflow: adviceFrame ? {
                    scrollWidth: adviceFrame.scrollWidth,
                    clientWidth: adviceFrame.clientWidth,
                    scrollHeight: adviceFrame.scrollHeight,
                    clientHeight: adviceFrame.clientHeight
                } : null
            } : null,
            settingsToolbar: toolbarTitle ? {
                inner: rect(document.querySelector('.settings-toolbar-inner')),
                logoArea: rect(toolbarLogoArea),
                brandText: rect(toolbarBrand),
                brandTextStyle: toolbarBrand ? { display: getComputedStyle(toolbarBrand).display, fontSize: getComputedStyle(toolbarBrand).fontSize } : null,
                heading: rect(toolbarHeading),
                title: rect(toolbarTitle),
                titleText: toolbarTitle.innerText,
                titleStyle: {
                    fontSize: getComputedStyle(toolbarTitle).fontSize,
                    lineHeight: getComputedStyle(toolbarTitle).lineHeight,
                    whiteSpace: getComputedStyle(toolbarTitle).whiteSpace,
                    overflow: getComputedStyle(toolbarTitle).overflow,
                    textOverflow: getComputedStyle(toolbarTitle).textOverflow,
                    scrollWidth: toolbarTitle.scrollWidth,
                    clientWidth: toolbarTitle.clientWidth,
                    scrollHeight: toolbarTitle.scrollHeight,
                    clientHeight: toolbarTitle.clientHeight
                }
            } : null,
            controlbarNav: navButtons,
            dashboardDropdownToggles: dropdownToggles,
            dashboardCardTitleToggles: cardTitleToggles,
            settingsHelpButtons: helpButtons,
            settingsIconButtons: iconButtons
        };
    });
}

async function capture(browser, proto, baseUrl, viewportName, viewport, target) {
    const { context, page, errors } = await setupContext(browser, viewport, proto, baseUrl);
    const url = target.admin
        ? `${baseUrl}/settings/${target.hash}`
        : `${baseUrl}${target.path}`;
    const record = { name: target.name, protocol: proto, viewport: viewportName, url, errors };
    const dir = join(OUT, 'screenshots', `${label}-f6`, proto, viewportName);
    mkdirSync(dir, { recursive: true });
    try {
        await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 30000 });
        if (target.admin) {
            await page.waitForFunction(() => Boolean(
                document.querySelector('.settings-highlight-list') ||
                document.querySelector('.settings-main-layout') ||
                document.querySelector('.settings-wizard-frame') ||
                document.querySelector('.settings-status-card')
            ), { timeout: 30000 }).catch(() => undefined);
            await page.waitForTimeout(500);
            const highlights = page.locator('.settings-highlight-list');
            if (await highlights.count() > 0) {
                const ok = page.locator('.settings-wizard-frame .settings-wizard-actions button').first();
                if (await ok.count()) await ok.click().catch(() => undefined);
                await page.locator('.settings-main-layout').waitFor({ state: 'visible', timeout: 10000 }).catch(() => undefined);
            }
            const hashNow = await page.evaluate(() => window.location.hash);
            if (!hashNow.startsWith(target.hash)) {
                await page.evaluate((h) => { window.location.hash = h; }, target.hash);
                await page.waitForTimeout(600);
            }
        }
        await page.locator(target.waitFor).first().waitFor({ state: 'visible', timeout: 30000 });
        if (target.name === 'dashboard') {
            const welcome = page.locator('.welcome-dialog');
            if (await welcome.count() > 0 && await welcome.first().isVisible().catch(() => false)) {
                await welcome.locator('.welcome-actions button').first().click();
                await welcome.first().waitFor({ state: 'detached', timeout: 10000 }).catch(() => undefined);
            }
        }
        await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
        // Capture an early screenshot for advice timing before full settle.
        if (target.name === 'advice') {
            await page.waitForTimeout(100);
            await page.screenshot({ path: join(dir, 'advice-early.png'), fullPage: false });
        }
        await page.waitForTimeout(1600);
        record.metrics = await readMetrics(page);
        await page.screenshot({ path: join(dir, `${target.name}.png`), fullPage: false });
        record.screenshot = join(dir, `${target.name}.png`);
        record.ok = true;
    } catch (error) {
        record.ok = false;
        record.error = error instanceof Error ? error.message : String(error);
        await page.screenshot({ path: join(dir, `${target.name}-error.png`), fullPage: false }).catch(() => undefined);
    } finally {
        await context.close();
    }
    return record;
}

async function main() {
    const results = { label, startedAt: new Date().toISOString(), httpBase: HTTP_BASE, httpsBase: HTTPS_BASE, xff: XFF, targets: [] };
    const browser = await chromium.launch({
        executablePath: CHROME,
        headless: true,
        args: ['--no-sandbox', '--disable-setuid-sandbox', '--disable-dev-shm-usage', '--host-resolver-rules=MAP eblocker.box 127.0.0.1']
    });
    try {
        for (const proto of protocols) {
            const baseUrl = proto === 'https' ? HTTPS_BASE : HTTP_BASE;
            for (const [viewportName, viewport] of Object.entries(VIEWPORTS)) {
                const targets = [
                    { name: 'advice', path: '/advice/', waitFor: '.advice-frame' },
                    { name: 'controlbar', path: '/controlbar/', waitFor: '.eblocker-controlbar .controlbar[role="toolbar"]' },
                    { name: 'dashboard', path: '/dashboard/', waitFor: '.dashboard-main-wrapper' },
                    ...ADMIN_HASHES.map((item) => ({ ...item, admin: true }))
                ];
                for (const target of targets) {
                    const record = await capture(browser, proto, baseUrl, viewportName, viewport, target);
                    results.targets.push(record);
                    console.log(`[f6-probe] ${proto} ${viewportName} ${target.name}: ${record.ok ? 'ok' : 'FAIL'} cls=${record.metrics?.cls?.value ?? '-'} clipped=${record.metrics?.clippedText?.length ?? '-'} small=${record.metrics?.smallTargets?.length ?? '-'}`);
                }
            }
        }
    } finally {
        await browser.close();
    }
    results.finishedAt = new Date().toISOString();
    const outFile = join(OUT, 'json', `f6-${label}.json`);
    writeFileSync(outFile, JSON.stringify(results, null, 2));
    console.log('[f6-probe] wrote ' + outFile);
}

main().catch((error) => { console.error(error); process.exit(1); });
