#!/usr/bin/env node
import { createRequire } from 'node:module';
import { writeFileSync } from 'node:fs';
import { join } from 'node:path';
const require = createRequire('/tmp/opencode/eblocker/eblocker-ui/package.json');
const { chromium } = require('playwright-core');
const BASE = process.env.CHECK_HTTP_BASE || 'http://127.0.0.1:13200';
const OUT = process.env.CHECK_OUT || '/var/lib/eblocker-vm/evidence/ui';
const XFF = process.env.CHECK_XFF || '10.0.2.2';
const norm = (v) => String(v || '').replace(/\s+/g, ' ').trim();

const browser = await chromium.launch({ executablePath: '/root/.local/bin/chrome-no-sandbox', headless: true, args: ['--no-sandbox', '--disable-setuid-sandbox', '--disable-dev-shm-usage'] });
const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'de-DE' });
await context.route('**/*', async (route) => {
    let add = false;
    try { add = new URL(route.request().url()).origin === BASE; } catch { add = false; }
    if (add) await route.continue({ headers: { ...route.request().headers(), 'x-forwarded-for': XFF } });
    else await route.continue();
});
const page = await context.newPage();
const info = { xff: XFF, screenshots: {}, checks: [], consoleErrors: [], pageErrors: [], badResponses: [] };
page.on('console', (m) => { if (m.type() === 'error') info.consoleErrors.push({ text: m.text(), url: m.location().url || '' }); });
page.on('pageerror', (e) => info.pageErrors.push(e.message));
page.on('response', (r) => { if (r.status() >= 400) info.badResponses.push({ status: r.status(), url: r.url() }); });
try {
    await page.goto(`${BASE}/setup/`, { waitUntil: 'domcontentloaded', timeout: 20000 });
    await page.locator('.setup-main').waitFor({ state: 'visible', timeout: 15000 });
    await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
    await page.waitForTimeout(700);
    info.setupTextAfterWizard = norm(await page.locator('.setup-main').innerText());
    info.licenseRowText = norm(await page.locator('.setup-status-component-license').innerText().catch(() => ''));
    info.screenshots.afterWizard = join(OUT, 'screenshots', 'setup', 'setup-after-wizard-fallback.png');
    await page.screenshot({ path: info.screenshots.afterWizard });

    // Open controlbar via setup toggle.
    const toggle = page.locator('.setup-icon-button:visible').first();
    await toggle.click();
    await page.locator('#iframe-for-controlbar').waitFor({ state: 'attached', timeout: 8000 });
    await page.waitForTimeout(1000);
    let frame = null;
    for (let i = 0; i < 30 && !frame; i++) { frame = page.frames().find((f) => f.url().includes('/controlbar/')); if (!frame) await page.waitForTimeout(150); }
    await frame.locator('.controlbar[role="toolbar"]').waitFor({ state: 'visible', timeout: 10000 });
    info.frameEntries = await frame.locator('.controlbar-label').allInnerTexts();
    info.screenshots.controlbarOpen = join(OUT, 'screenshots', 'setup', 'setup-controlbar-open-known-device.png');
    await page.screenshot({ path: info.screenshots.controlbarOpen });

    // Pointer click on the iframe close icon is covered by the setup toggle button.
    const closeBtn = frame.locator('.controlbar-eblocker-icon-right');
    const box = await closeBtn.boundingBox();
    const topEl = await page.evaluate(({ x, y }) => {
        const el = document.elementFromPoint(x, y);
        return el ? { tag: el.tagName, className: el.className, alt: el.getAttribute('alt') } : null;
    }, { x: box.x + box.width / 2, y: box.y + box.height / 2 });
    info.topElementAtCloseIcon = topEl;

    // Keyboard activation of the iframe close button still runs the postMessage path.
    await closeBtn.focus();
    await closeBtn.press('Enter');
    await page.locator('#iframe-for-controlbar').waitFor({ state: 'detached', timeout: 6000 }).catch(() => undefined);
    await page.waitForTimeout(400);
    info.closedByPostMessageKeyboard = (await page.locator('#iframe-for-controlbar').count()) === 0;
    info.checks.push({ name: 'setup-controlbar-postmessage-close-via-keyboard', passed: info.closedByPostMessageKeyboard, details: { topElementAtCloseIcon: topEl } });

    // Reopen and close via the setup parent toggle (pointer target).
    await page.locator('.setup-icon-button:visible').first().click();
    await page.locator('#iframe-for-controlbar').waitFor({ state: 'attached', timeout: 8000 });
    await page.waitForTimeout(500);
    await page.locator('.setup-icon-button:visible').first().click();
    await page.locator('#iframe-for-controlbar').waitFor({ state: 'detached', timeout: 6000 }).catch(() => undefined);
    info.closedByParentToggle = (await page.locator('#iframe-for-controlbar').count()) === 0;
    info.checks.push({ name: 'setup-controlbar-closes-via-parent-toggle', passed: info.closedByParentToggle, details: {} });
    info.screenshots.closed = join(OUT, 'screenshots', 'setup', 'setup-after-controlbar-closed.png');
    await page.screenshot({ path: info.screenshots.closed });
} catch (error) {
    info.error = error instanceof Error ? error.stack || error.message : String(error);
    await page.screenshot({ path: join(OUT, 'screenshots', 'setup', 'setup-postcheck-error.png') }).catch(() => undefined);
} finally {
    await context.close();
    await browser.close();
}
writeFileSync(join(OUT, 'json', 'setup-postcheck.json'), JSON.stringify(info, null, 2));
console.log(JSON.stringify({ checks: info.checks, topElementAtCloseIcon: info.topElementAtCloseIcon, licenseRowText: info.licenseRowText, frameEntries: info.frameEntries, consoleErrors: info.consoleErrors, badResponses: info.badResponses, error: info.error }, null, 2));
