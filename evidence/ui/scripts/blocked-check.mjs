#!/usr/bin/env node
/*
 * Visual check of dashboard blocked/access-denied pages and their embedded
 * search-engine iframe, using synthetic blocker URLs with real VM APIs/data.
 */
import { createRequire } from 'node:module';
import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const REPO_ROOT = process.env.CHECK_REPO_ROOT || '/tmp/opencode/eblocker';
const require = createRequire(`${REPO_ROOT}/eblocker-ui/package.json`);
const { chromium } = require('playwright-core');

const HTTP_BASE = trim(process.env.CHECK_HTTP_BASE || 'http://127.0.0.1:13200');
const HTTPS_BASE = trim(process.env.CHECK_HTTPS_BASE || 'https://eblocker.box:13643');
const XFF = process.env.CHECK_XFF || '10.0.2.50';
const OUT = process.env.CHECK_OUT || '/var/lib/eblocker-vm/evidence/ui';
const CHROME = process.env.CHECK_CHROMIUM || '/root/.local/bin/chrome-no-sandbox';
const TIMEOUT = 20000;

function trim(v) { return String(v || '').replace(/\/+$/, ''); }
function norm(v) { return String(v || '').replace(/\s+/g, ' ').trim(); }
function enc(v) { return encodeURIComponent(v); }

const SCENARIOS = [
    {
        name: 'blocked-ads-trackers',
        hash: `#!/blocked/EBLKR_BLOCKED_ADS_TRACKERS?target=${enc('https://www.example.com/article')}&domain=doubleclick.net&category=ADS`,
        waitFor: '.dashboard-wizard-page'
    },
    {
        name: 'blocked-malware',
        hash: `#!/blocked/EBLKR_BLOCKED_MALWARE?target=${enc('https://malware.example/file')}&malware=malware.example,bad.example`,
        waitFor: '.dashboard-wizard-page'
    },
    {
        name: 'blocked-whitelisted',
        hash: `#!/blocked/EBLKR_BLOCKED_WHITELISTED?target=${enc('https://example.org/')}`,
        waitFor: '.dashboard-wizard-page'
    },
    {
        name: 'access-denied-time',
        hash: `#!/blocked/EBLKR_ACCESS_DENIED?target=${enc('https://www.example.com/')}&restrictions=TIME_FRAME&profileId=3&userId=102`,
        waitFor: '.dashboard-wizard-page'
    },
    {
        name: 'access-denied-domain',
        hash: `#!/blocked/EBLKR_ACCESS_DENIED?target=${enc('https://www.example.com/')}&domain=doubleclick.net&profileId=3&userId=102`,
        waitFor: '.dashboard-wizard-page',
        iframeWait: 5000
    }
];

function attachObservers(page, origin) {
    const state = { consoleErrors: [], pageErrors: [], badResponses: [], failedRequests: [], cspViolations: [] };
    page.on('pageerror', (e) => state.pageErrors.push(e.message));
    page.on('console', (m) => {
        if (m.type() !== 'error') return;
        const text = m.text();
        state.consoleErrors.push({ text, url: m.location().url || '' });
        if (/content security policy|refused to/i.test(text)) state.cspViolations.push(text);
    });
    page.on('response', (r) => {
        if (r.status() < 400) return;
        let url;
        try { url = new URL(r.url()); } catch { return; }
        state.badResponses.push({ status: r.status(), url: r.url(), sameOrigin: url.origin === origin, resourceType: r.request().resourceType() });
    });
    page.on('requestfailed', (r) => state.failedRequests.push({ method: r.method(), url: r.url(), failure: r.failure()?.errorText || 'failed' }));
    return state;
}

async function makeContext(browser, viewport) {
    const context = await browser.newContext({ viewport, locale: 'de-DE', ignoreHTTPSErrors: true });
    const allowed = new Set([new URL(HTTP_BASE).origin, new URL(HTTPS_BASE).origin]);
    await context.route('**/*', async (route) => {
        let add = false;
        try { add = allowed.has(new URL(route.request().url()).origin); } catch { add = false; }
        if (add) {
            await route.continue({ headers: { ...route.request().headers(), 'x-forwarded-for': XFF } });
        } else {
            await route.continue();
        }
    });
    return context;
}

async function capture(browser, proto, baseUrl, viewportName, viewport, scenario, outDir) {
    const context = await makeContext(browser, viewport);
    const page = await context.newPage();
    const state = attachObservers(page, new URL(baseUrl).origin);
    const dir = join(OUT, 'screenshots', 'blocked', proto, viewportName);
    mkdirSync(dir, { recursive: true });
    const result = {
        protocol: proto,
        viewport: viewportName,
        name: scenario.name,
        url: `${baseUrl}/dashboard/${scenario.hash}`,
        screenshots: {},
        checks: []
    };
    try {
        const response = await page.goto(result.url, { waitUntil: 'domcontentloaded', timeout: TIMEOUT });
        result.httpStatus = response ? response.status() : null;
        await page.locator('.dashboard-app-screen, .dashboard-main-wrapper').first().waitFor({ state: 'visible', timeout: TIMEOUT });
        await page.locator(scenario.waitFor).first().waitFor({ state: 'visible', timeout: TIMEOUT });
        await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
        await page.waitForTimeout(scenario.iframeWait || 800);
        if (scenario.iframeWait) await page.waitForTimeout(scenario.iframeWait);

        result.bodyText = norm(await page.locator('.dashboard-app-screen').innerText()).slice(0, 2200);
        result.iframes = await page.locator('iframe').evaluateAll((frames) => frames.map((f) => {
            const rect = f.getBoundingClientRect();
            let loaded = null;
            try { loaded = Boolean(f.contentDocument && f.contentDocument.readyState); } catch { loaded = 'cross-origin'; }
            return { src: f.getAttribute('src'), width: Math.round(rect.width), height: Math.round(rect.height), loaded };
        }));
        result.metrics = await page.evaluate(() => {
            const doc = document.documentElement;
            const screen = document.querySelector('.dashboard-app-screen');
            const clipped = [];
            const broken = [];
            for (const el of document.querySelectorAll('body *')) {
                const style = getComputedStyle(el);
                if (style.display === 'none' || style.visibility === 'hidden') continue;
                const rect = el.getBoundingClientRect();
                if (rect.width <= 1 || rect.height <= 1) continue;
                if (el.scrollWidth > el.clientWidth + 2 && el.clientWidth > 0 && (/(hidden|clip)/.test(style.overflowX) || style.textOverflow === 'ellipsis' || style.whiteSpace === 'nowrap') && (el.innerText || '').trim()) {
                    clipped.push({ tag: el.tagName.toLowerCase(), className: String(el.className || ''), clientWidth: el.clientWidth, scrollWidth: el.scrollWidth, text: (el.innerText || '').trim().slice(0, 80) });
                }
                if (el.tagName === 'IMG' && el.complete && el.naturalWidth === 0 && el.getAttribute('src')) {
                    broken.push(el.getAttribute('src'));
                }
            }
            return {
                viewport: { width: innerWidth, height: innerHeight },
                scrollWidth: doc.scrollWidth,
                horizontalOverflow: doc.scrollWidth > innerWidth + 1,
                screen: screen ? { clientHeight: screen.clientHeight, scrollHeight: screen.scrollHeight } : null,
                clipped, brokenImages: broken
            };
        });
        const shot = join(dir, `${scenario.name}.png`);
        await page.screenshot({ path: shot, fullPage: false });
        result.screenshots.viewport = shot;
        // Capture internal scroll if the wizard page exceeds the viewport.
        const screenInfo = result.metrics.screen;
        if (screenInfo && screenInfo.scrollHeight > screenInfo.clientHeight + 4) {
            result.scrollShots = [];
            await page.evaluate(() => {
                const el = document.querySelector('.dashboard-app-screen');
                if (el) el.scrollTop = el.scrollHeight;
            });
            await page.waitForTimeout(300);
            const shot2 = join(dir, `${scenario.name}-scrolled.png`);
            await page.screenshot({ path: shot2, fullPage: false });
            result.screenshots.scrolled = shot2;
        }
        const text = result.bodyText;
        result.checks.push({ name: 'rendered-meaningful-text', passed: text.length > 30, details: text.slice(0, 160) });
        result.checks.push({ name: 'no-horizontal-overflow', passed: !result.metrics.horizontalOverflow, details: result.metrics.viewport });
        result.checks.push({ name: 'no-broken-images', passed: result.metrics.brokenImages.length === 0, details: result.metrics.brokenImages });
        if (scenario.name === 'blocked-ads-trackers') {
            result.checks.push({ name: 'shows-target-and-domain', passed: text.includes('www.example.com') && text.includes('doubleclick.net'), details: text.slice(0, 260) });
        }
        if (scenario.name === 'blocked-malware') {
            result.checks.push({ name: 'shows-malware-entries', passed: text.includes('malware.example') && text.includes('bad.example'), details: text.slice(0, 260) });
        }
        if (scenario.name === 'access-denied-time') {
            result.checks.push({ name: 'shows-user-and-restriction', passed: /Parent\/Eltern/.test(text) && /not allowed at this time|Internet access/i.test(text), details: text.slice(0, 320) });
        }
        if (scenario.name === 'access-denied-domain') {
            result.checks.push({ name: 'search-engine-iframe-present', passed: result.iframes.length > 0 && result.iframes.some((f) => /duckduckgo|fragfinn|search/i.test(f.src || '')), details: result.iframes });
        }
    } catch (error) {
        result.error = error instanceof Error ? error.stack || error.message : String(error);
        console.error(`[blocked] ${proto} ${viewportName} ${scenario.name} error:`, result.error);
        await page.screenshot({ path: join(dir, `${scenario.name}-error.png`), fullPage: false }).catch(() => undefined);
    } finally {
        result.console = { consoleErrors: state.consoleErrors, pageErrors: state.pageErrors, badResponses: state.badResponses, failedRequests: state.failedRequests, cspViolations: state.cspViolations };
        await context.close();
    }
    return result;
}

async function main() {
    mkdirSync(join(OUT, 'json'), { recursive: true });
    const browser = await chromium.launch({
        executablePath: CHROME,
        headless: true,
        args: [
            '--no-sandbox', '--disable-setuid-sandbox', '--disable-dev-shm-usage',
            '--host-resolver-rules=MAP eblocker.box 127.0.0.1'
        ]
    });
    const results = { startedAt: new Date().toISOString(), httpBase: HTTP_BASE, httpsBase: HTTPS_BASE, targets: [] };
    const onlyScenarios = (process.env.CHECK_SCENARIOS || '').split(',').map((v) => v.trim()).filter(Boolean);
    const onlyProtocols = (process.env.CHECK_PROTOCOLS || 'http,https').split(',').map((v) => v.trim()).filter(Boolean);
    try {
        for (const [proto, baseUrl] of [['http', HTTP_BASE], ['https', HTTPS_BASE]]) {
            if (!onlyProtocols.includes(proto)) continue;
            for (const [viewportName, viewport] of Object.entries({ desktop: { width: 1280, height: 900 }, mobile: { width: 390, height: 844 } })) {
                for (const scenario of SCENARIOS) {
                    if (onlyScenarios.length && !onlyScenarios.includes(scenario.name)) continue;
                    if (proto === 'https' && (viewportName === 'mobile' || !['blocked-ads-trackers', 'access-denied-domain'].includes(scenario.name))) continue;
                    const record = await capture(browser, proto, baseUrl, viewportName, viewport, scenario, OUT);
                    results.targets.push(record);
                    const failed = (record.checks || []).filter((c) => !c.passed).length;
                    console.log(`[blocked] ${proto} ${viewportName} ${scenario.name}: ${record.error ? 'ERROR' : failed ? 'CHECKS-FAIL' : 'ok'}`);
                    delete record.checks;
                }
            }
        }
    } finally {
        await browser.close();
    }
    results.finishedAt = new Date().toISOString();
    const outFile = join(OUT, 'json', 'blocked-pages.json');
    writeFileSync(outFile, JSON.stringify(results, null, 2));
    console.log(`[blocked] wrote ${outFile}`);
}

main().catch((error) => { console.error(error); process.exit(1); });
