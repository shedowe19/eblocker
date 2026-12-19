#!/usr/bin/env node
/* Visual + text check for F3 (OK_UNREGISTERED fallback license display). */
import { createRequire } from 'node:module';
import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
const require = createRequire('/tmp/opencode/eblocker/eblocker-ui/package.json');
const { chromium } = require('playwright-core');
const BASE = process.env.CHECK_HTTP_BASE || 'http://127.0.0.1:13200';
const XFF = process.env.CHECK_XFF || '10.0.2.50';
const OUT = process.env.CHECK_OUT || '/var/lib/eblocker-vm/evidence/ui-fix';
const norm = (v) => String(v || '').replace(/\s+/g, ' ').trim();
const dir = join(OUT, 'screenshots', 'licenses');
mkdirSync(dir, { recursive: true });
const browser = await chromium.launch({ executablePath: '/root/.local/bin/chrome-no-sandbox', headless: true, args: ['--no-sandbox', '--disable-setuid-sandbox', '--disable-dev-shm-usage'] });
const results = { base: BASE, checks: [], targets: [] };
function observe(page) {
    const s = { consoleErrors: [], pageErrors: [], badResponses: [] };
    page.on('console', (m) => { if (m.type() === 'error') s.consoleErrors.push({ text: m.text(), url: m.location().url || '' }); });
    page.on('pageerror', (e) => s.pageErrors.push(e.message));
    page.on('response', (r) => { if (r.status() >= 400) s.badResponses.push({ status: r.status(), url: r.url() }); });
    return s;
}
async function makeContext(viewport) {
    const c = await browser.newContext({ viewport, locale: 'de-DE' });
    await c.route('**/*', async (route) => {
        let add = false;
        try { add = new URL(route.request().url()).origin === new URL(BASE).origin; } catch { add = false; }
        if (add) await route.continue({ headers: { ...route.request().headers(), 'x-forwarded-for': XFF } });
        else await route.continue();
    });
    return c;
}
try {
    for (const [vpName, viewport] of [['desktop', { width: 1280, height: 900 }], ['mobile', { width: 390, height: 844 }]]) {
        const c = await makeContext(viewport);
        // /setup/
        {
            const p = await c.newPage();
            const obs = observe(p);
            await p.goto(`${BASE}/setup/`, { waitUntil: 'domcontentloaded', timeout: 20000 });
            await p.locator('.setup-main').waitFor({ state: 'visible', timeout: 15000 });
            await p.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
            await p.waitForTimeout(600);
            const row = p.locator('.setup-status-component-license');
            const rowText = norm(await row.innerText());
            const shot = join(dir, `setup-fallback-${vpName}.png`);
            await p.screenshot({ path: shot });
            const rec = {
                target: 'setup', viewport: vpName, text: norm(await p.locator('.setup-main').innerText()),
                licenseRowText: rowText, hasOkClass: await row.locator('.setup-license-ok').count() > 0,
                hasFallbackClass: await row.locator('.setup-license-fallback').count() > 0,
                screenshot: shot, console: obs
            };
            results.targets.push(rec);
            results.checks.push({ name: `setup-${vpName}-shows-fallback-license`, passed: /eBlocker Family Lifetime/.test(rowText) && /Offline activation/.test(rowText) && !/Activate license/.test(rowText), details: rowText });
            results.checks.push({ name: `setup-${vpName}-no-console-errors`, passed: obs.consoleErrors.length === 0 && obs.badResponses.length === 0, details: obs });
            await p.close();
        }
        // /settings/#!/home/license
        {
            const p = await c.newPage();
            const obs = observe(p);
            await p.goto(`${BASE}/settings/#!/home/license`, { waitUntil: 'domcontentloaded', timeout: 20000 });
            await p.waitForFunction(() => Boolean(document.querySelector('.settings-highlight-list') || document.querySelector('.settings-license-view')), { timeout: 15000 }).catch(() => undefined);
            await p.waitForTimeout(400);
            if (await p.locator('.settings-highlight-list').count()) {
                await p.locator('.settings-wizard-frame .settings-wizard-actions button').first().click();
                await p.locator('.settings-highlight-list').waitFor({ state: 'detached', timeout: 8000 }).catch(() => undefined);
            }
            const hashNow = await p.evaluate(() => location.hash);
            if (!hashNow.startsWith('#!/home/license')) { await p.evaluate(() => { location.hash = '#!/home/license'; }); await p.waitForTimeout(600); }
            await p.locator('.settings-license-view').waitFor({ state: 'visible', timeout: 12000 });
            await p.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
            await p.waitForTimeout(500);
            const view = p.locator('.settings-license-view');
            const text = norm(await view.innerText());
            const values = await view.locator('.settings-label-value .settings-value').allInnerTexts();
            const labels = await view.locator('.settings-label-value .settings-label').allInnerTexts();
            const shot = join(dir, `admin-license-fallback-${vpName}.png`);
            await p.screenshot({ path: shot });
            results.targets.push({ target: 'admin-license', viewport: vpName, text, labels, values, screenshot: shot, console: obs });
            results.checks.push({ name: `admin-license-${vpName}-shows-product-and-status`, passed: /Offline activated/.test(text) && /eBlocker Family Lifetime \(Cube\)/.test(text) && /WOL, BAS, PRO, FAM/.test(text) && !/Without activation/.test(text), details: text });
            results.checks.push({ name: `admin-license-${vpName}-no-dash-placeholders`, passed: values.every((v) => v.trim() !== '-' && v.trim() !== '') && !labels.some((l) => /Activated on|Valid until|Activated for/.test(l)), details: { labels, values } });
            results.checks.push({ name: `admin-license-${vpName}-no-console-errors`, passed: obs.consoleErrors.length === 0 && obs.badResponses.length === 0, details: obs });
            await p.close();
        }
        await c.close();
    }
} finally {
    await browser.close();
}
writeFileSync(join(OUT, 'json', 'f3-license-check.json'), JSON.stringify(results, null, 2));
const failed = results.checks.filter((c) => !c.passed);
console.log(`[f3] checks=${results.checks.length} failed=${failed.length}`);
for (const c of failed) console.log('[f3] FAIL', c.name, JSON.stringify(c.details));
console.log('[f3] setup row:', results.targets[0]?.licenseRowText, '| admin labels:', JSON.stringify(results.targets[1]?.labels), 'values:', JSON.stringify(results.targets[1]?.values));
if (failed.length) process.exitCode = 2;
