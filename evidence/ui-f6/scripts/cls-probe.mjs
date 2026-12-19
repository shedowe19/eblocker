#!/usr/bin/env node
import { createRequire } from 'node:module';
import { writeFileSync } from 'node:fs';
const REPO_ROOT = '/tmp/opencode/eblocker';
const require = createRequire(`${REPO_ROOT}/eblocker-ui/package.json`);
const { chromium } = require('playwright-core');
const HTTP_BASE = process.env.F6_HTTP_BASE || 'http://127.0.0.1:13301';
const OUT = process.env.F6_OUT || '/var/lib/eblocker-vm/evidence/ui-f6';
const label = process.argv[2] || 'before';
const viewportName = process.argv[3] || 'mobile';

async function main() {
    const browser = await chromium.launch({
        executablePath: '/root/.local/bin/chrome-no-sandbox',
        headless: true,
        args: ['--no-sandbox', '--disable-setuid-sandbox', '--disable-dev-shm-usage']
    });
    const context = await browser.newContext({
        viewport: viewportName === 'mobile' ? { width: 390, height: 844 } : { width: 1280, height: 900 },
        locale: 'de-DE',
        ignoreHTTPSErrors: true
    });
    await context.addInitScript(() => {
        window.__clsProbe = { entries: [], value: 0, timeline: [] };
        const now = () => Math.round(performance.now());
        window.__clsProbe.timeline.push({ t: 0, event: 'init-script' });
        try {
            const observer = new PerformanceObserver((list) => {
                for (const entry of list.getEntries()) {
                    const info = {
                        value: Number(entry.value.toFixed(6)),
                        startTime: Math.round(entry.startTime),
                        hadRecentInput: entry.hadRecentInput,
                        sources: (entry.sources || []).map((source) => {
                            const node = source.node;
                            let selector = '';
                            if (node && node.nodeType === 1) {
                                selector = node.tagName.toLowerCase();
                                if (node.id) selector += `#${node.id}`;
                                if (node.classList && node.classList.length) selector += `.${Array.from(node.classList).slice(0, 5).join('.')}`;
                            } else if (node && node.nodeType === 3) {
                                selector = '#text(' + String(node.textContent || '').slice(0, 40) + ')';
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
                    window.__clsProbe.entries.push(info);
                    if (!entry.hadRecentInput) window.__clsProbe.value += entry.value;
                    window.__clsProbe.timeline.push({ t: info.startTime, event: 'layout-shift', value: info.value, sources: info.sources.map((s) => s.selector) });
                }
            });
            observer.observe({ type: 'layout-shift', buffered: true });
            window.__clsProbe.observerInstalled = true;
        } catch (error) {
            window.__clsProbe.error = String(error);
        }
        try {
            const describe = (node) => {
                if (!node || node.nodeType !== 1) return String(node && node.nodeType);
                let s = node.tagName.toLowerCase();
                if (node.id) s += `#${node.id}`;
                if (node.classList && node.classList.length) s += `.${Array.from(node.classList).slice(0, 4).join('.')}`;
                return s;
            };
            const mutationObserver = new MutationObserver((mutations) => {
                for (const mutation of mutations) {
                    for (const node of mutation.addedNodes) {
                        if (node.nodeType === 1) {
                            const el = node;
                            if (el.matches?.('.notification-region, .advice-parent, .advice-frame, .advice-loading, .advice-title, .advice-logo')) {
                                const rect = el.getBoundingClientRect();
                                window.__clsProbe.timeline.push({
                                    t: now(), event: 'added', selector: describe(el), tag: el.tagName,
                                    rect: { x: Math.round(rect.x), y: Math.round(rect.y), width: Math.round(rect.width), height: Math.round(rect.height) },
                                    text: (el.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 60)
                                });
                            }
                            if (el.querySelectorAll) {
                                for (const child of el.querySelectorAll('.notification-region, .advice-parent, .advice-frame, .advice-loading, .advice-title, .advice-logo')) {
                                    const rect = child.getBoundingClientRect();
                                    window.__clsProbe.timeline.push({
                                        t: now(), event: 'added-child', selector: describe(child),
                                        rect: { x: Math.round(rect.x), y: Math.round(rect.y), width: Math.round(rect.width), height: Math.round(rect.height) }
                                    });
                                }
                            }
                        }
                    }
                    for (const node of mutation.removedNodes) {
                        if (node.nodeType === 1 && node.matches?.('.advice-loading, .advice-parent')) {
                            window.__clsProbe.timeline.push({ t: now(), event: 'removed', selector: describe(node) });
                        }
                    }
                }
            });
            mutationObserver.observe(document, { childList: true, subtree: true });
        } catch (error) {
            window.__clsProbe.mutationError = String(error);
        }
        document.addEventListener('DOMContentLoaded', () => window.__clsProbe.timeline.push({ t: now(), event: 'DOMContentLoaded' }));
        window.addEventListener('load', () => window.__clsProbe.timeline.push({ t: now(), event: 'load' }));
    });
    await context.route('**/*', async (route) => {
        const url = route.request().url();
        if (url.startsWith(HTTP_BASE)) {
            await route.continue({ headers: { ...route.request().headers(), 'x-forwarded-for': '10.0.2.50' } });
        } else {
            await route.continue();
        }
    });
    const page = await context.newPage();
    const logs = [];
    page.on('console', (m) => logs.push(m.type() + ': ' + m.text()));
    const response = await page.goto(`${HTTP_BASE}/advice/`, { waitUntil: 'domcontentloaded', timeout: 30000 });
    await page.locator('.advice-frame').waitFor({ state: 'visible', timeout: 30000 });
    await page.waitForTimeout(2000);
    const probe = await page.evaluate(() => ({
        ...window.__clsProbe,
        entryCount: window.__clsProbe.entries.length,
        now: Math.round(performance.now()),
        navigation: performance.getEntriesByType('navigation').map((n) => ({
            domContentLoadedEventEnd: Math.round(n.domContentLoadedEventEnd),
            loadEventEnd: Math.round(n.loadEventEnd),
            responseEnd: Math.round(n.responseEnd)
        })),
        resources: performance.getEntriesByType('resource').filter((r) => /\.(svg|css|js|woff2?)/.test(r.name)).map((r) => ({
            name: r.name.split('/').slice(-2).join('/'),
            startTime: Math.round(r.startTime),
            duration: Math.round(r.duration),
            responseEnd: Math.round(r.responseEnd)
        }))
    }));
    const result = { label, viewportName, httpStatus: response?.status(), probe, logs };
    writeFileSync(`${OUT}/json/cls-probe-${label}-${viewportName}.json`, JSON.stringify(result, null, 2));
    console.log(JSON.stringify(result, null, 2));
    await browser.close();
}
main().catch((error) => { console.error(error); process.exit(1); });
