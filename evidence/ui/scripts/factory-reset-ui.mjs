#!/usr/bin/env node
/* Triggers the real factory reset through the Settings UI on the lab clone. */
import { createRequire } from 'node:module';
import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const require = createRequire('/tmp/opencode/eblocker/eblocker-ui/package.json');
const { chromium } = require('playwright-core');
const BASE = process.env.CHECK_HTTP_BASE || 'http://127.0.0.1:13200';
const XFF = process.env.CHECK_XFF || '10.0.2.50';
const OUT = process.env.CHECK_OUT || '/var/lib/eblocker-vm/evidence/ui';
const CHROME = process.env.CHECK_CHROMIUM || '/root/.local/bin/chrome-no-sandbox';

function norm(v) { return String(v || '').replace(/\s+/g, ' ').trim(); }

const browser = await chromium.launch({
    executablePath: CHROME,
    headless: true,
    args: ['--no-sandbox', '--disable-setuid-sandbox', '--disable-dev-shm-usage']
});
const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'de-DE', ignoreHTTPSErrors: true });
await context.route('**/*', async (route) => {
    let add = false;
    try { add = new URL(route.request().url()).origin === new URL(BASE).origin; } catch { add = false; }
    if (add) await route.continue({ headers: { ...route.request().headers(), 'x-forwarded-for': XFF } });
    else await route.continue();
});
const page = await context.newPage();
const result = { startedAt: new Date().toISOString(), base: BASE, screenshots: {}, step: 'starting' };
const consoleErrors = [];
const pageErrors = [];
page.on('console', (m) => { if (m.type() === 'error') consoleErrors.push({ text: m.text(), url: m.location().url || '' }); });
page.on('pageerror', (e) => pageErrors.push(e.message));
const dir = join(OUT, 'screenshots', 'setup');
mkdirSync(dir, { recursive: true });
try {
    result.step = 'navigate';
    await page.goto(`${BASE}/settings/#!/system/reset`, { waitUntil: 'domcontentloaded', timeout: 20000 });
    await page.waitForFunction(() => Boolean(document.querySelector('.settings-highlight-list') || document.querySelector('.settings-main-layout') || document.querySelector('.settings-status-card')), { timeout: 15000 }).catch(() => undefined);
    await page.waitForTimeout(400);
    if (await page.locator('.settings-highlight-list').count()) {
        await page.locator('.settings-wizard-frame .settings-wizard-actions button').first().click();
        await page.locator('.settings-highlight-list').waitFor({ state: 'detached', timeout: 8000 }).catch(() => undefined);
    }
    await page.locator('.settings-main-layout').waitFor({ state: 'visible', timeout: 12000 }).catch(() => undefined);
    const hashNow = await page.evaluate(() => location.hash);
    if (!hashNow.startsWith('#!/system/reset')) {
        await page.evaluate(() => { location.hash = '#!/system/reset'; });
        await page.waitForTimeout(600);
    }
    await page.locator('.settings-narrow-view').waitFor({ state: 'visible', timeout: 12000 });
    await page.waitForTimeout(500);
    result.resetPageText = norm(await page.locator('.settings-narrow-view').innerText());
    const pageShot = join(dir, 'reset-01-page.png');
    await page.screenshot({ path: pageShot });
    result.screenshots.page = pageShot;
    result.step = 'click-reset';
    await page.locator('.settings-narrow-view button').filter({ hasText: /Factory reset|Werkseinstellungen/i }).first().click();
    const dialog = page.locator('.settings-confirm-dialog');
    await dialog.waitFor({ state: 'visible', timeout: 8000 });
    result.confirmText = norm(await dialog.innerText());
    const dialogShot = join(dir, 'reset-02-confirm-dialog.png');
    await page.screenshot({ path: dialogShot });
    result.screenshots.dialog = dialogShot;
    result.step = 'confirm-reset';
    const responsePromise = page.waitForResponse((r) => r.url().includes('/api/adminconsole/factoryreset') && r.request().method() === 'GET', { timeout: 15000 }).catch(() => null);
    await dialog.locator('button[type="submit"]').click();
    const response = await responsePromise;
    result.resetResponseStatus = response ? response.status() : null;
    result.resetResponseBody = response ? (await response.text().catch(() => '')).slice(0, 300) : null;
    await page.waitForTimeout(1200);
    result.afterConfirmUrl = await page.evaluate(() => location.href);
    result.afterConfirmText = norm(await page.locator('body').innerText()).slice(0, 500);
    const progressShot = join(dir, 'reset-03-progress.png');
    await page.screenshot({ path: progressShot });
    result.screenshots.progress = progressShot;
    result.step = 'done';
} catch (error) {
    result.error = error instanceof Error ? error.stack || error.message : String(error);
    await page.screenshot({ path: join(dir, 'reset-error.png') }).catch(() => undefined);
} finally {
    result.consoleErrors = consoleErrors;
    result.pageErrors = pageErrors;
    result.finishedAt = new Date().toISOString();
    await context.close().catch(() => undefined);
    await browser.close().catch(() => undefined);
}
writeFileSync(join(OUT, 'json', 'factory-reset-ui.json'), JSON.stringify(result, null, 2));
console.log('[reset] wrote factory-reset-ui.json', result.step, result.resetResponseStatus, result.error ? 'ERROR' : '');
