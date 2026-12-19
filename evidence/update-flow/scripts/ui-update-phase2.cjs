const { chromium } = require('/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core');
const fs = require('fs');
const path = require('path');

const BASE = process.env.CHECK_BASE || 'http://127.0.0.1:33100';
const OUT = process.env.CHECK_OUT || '/var/lib/eblocker-vm/evidence/update-flow/ui';
const XFF = '10.0.2.50';

async function openUpdatePage(page) {
    const response = await page.goto(BASE + '/settings/', { waitUntil: 'domcontentloaded', timeout: 30000 });
    if (!response || response.status() !== 200) throw new Error('settings page HTTP ' + (response && response.status()));
    await page.locator('.settings-highlight-list, .settings-main-layout, .settings-status-card').first().waitFor({ state: 'visible', timeout: 30000 });
    if (await page.locator('.settings-highlight-list').count() > 0) {
        await page.locator('.settings-wizard-frame .settings-wizard-actions button').first().click();
        await page.locator('.settings-highlight-list').waitFor({ state: 'detached', timeout: 20000 });
    }
    await page.locator('.settings-main-layout').waitFor({ state: 'visible', timeout: 30000 });
    await page.evaluate(() => { window.location.hash = '#!/home/update'; });
    await page.locator('.settings-update-view').waitFor({ state: 'visible', timeout: 30000 });
    await page.waitForFunction(() => {
        const el = document.querySelector('.settings-update-view');
        return el && el.innerText.includes('4.1.2');
    }, null, { timeout: 20000 });
}

(async () => {
    fs.mkdirSync(OUT, { recursive: true });
    const result = { phase: 'start-update', checks: [], steps: {}, observed: {} };
    const state = { pageErrors: [], consoleErrors: [], cspErrors: [], assetErrors: [], httpErrors: [] };
    let updateStarted = false;
    const record = (kind, text) => {
        if (updateStarted && (kind === 'console' || kind === 'http')) return;
        state[kind].push(text);
    };
    const check = (name, cond, detail = '') => {
        result.checks.push({ name, ok: !!cond, detail });
        if (!cond) throw new Error('FAIL ' + name + ': ' + detail);
    };
    const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox'] });
    const context = await browser.newContext({
        viewport: { width: 1440, height: 1000 }, locale: 'en-US', ignoreHTTPSErrors: true,
        extraHTTPHeaders: { 'X-Forwarded-For': XFF }
    });
    const page = await context.newPage();
    page.on('pageerror', (e) => { if (!updateStarted) state.pageErrors.push(e.message); });
    page.on('console', (m) => {
        if (m.type() === 'error') {
            const text = m.text();
            record('console', text);
            if (/content security policy|refused to/i.test(text) && !updateStarted) state.cspErrors.push(text);
        }
    });
    page.on('response', (r) => {
        const u = new URL(r.url());
        if (u.pathname.includes('/assets/') && r.status() !== 200 && !updateStarted) state.assetErrors.push(`${r.status()} ${r.url()}`);
        if (u.origin === new URL(BASE).origin && r.status() >= 400) record('http', `${r.status()} ${r.request().method()} ${u.pathname}`);
    });

    await openUpdatePage(page);
    await page.waitForFunction(() => {
        const b = document.querySelector('.settings-update-actions button');
        return b && /update now/i.test(b.innerText);
    }, null, { timeout: 20000 });
    const beforeText = await page.locator('.settings-update-view').innerText();
    const updateButton = page.locator('.settings-update-actions button').first();
    const updateButtonText = (await updateButton.innerText()).trim();
    result.steps.beforeClick = { text: beforeText, updateButtonText };
    check('update page still offers Update now', /update now/i.test(updateButtonText), updateButtonText);
    check('update page still shows 4 updates available', /4 updates available/i.test(beforeText), beforeText.slice(0, 700));

    await updateButton.click();
    const dialog = page.locator('.settings-dialog');
    await dialog.waitFor({ state: 'visible', timeout: 15000 });
    const dialogText = await dialog.innerText();
    result.steps.confirmDialog = dialogText;
    check('confirmation dialog shown', /update now/i.test(dialogText) && /start update|update/i.test(dialogText), dialogText.slice(0, 500));
    await page.screenshot({ path: path.join(OUT, '03-confirm-dialog.png'), fullPage: true });

    const confirmButton = dialog.locator('.eb-button-primary').first();
    check('confirmation dialog has Update button', await confirmButton.count() === 1 && /start update|update/i.test(await confirmButton.innerText()),
        await confirmButton.innerText().catch(() => 'missing'));
    updateStarted = true;
    const startedAt = Date.now();
    result.steps.confirmClickedAt = new Date(startedAt).toISOString();
    await confirmButton.click();

    // Wait for standby/updating/shutdown/booting state or updating message
    let reachedState = false;
    let reachedDetail = '';
    const waitUntil = Date.now() + 30000;
    while (Date.now() < waitUntil) {
        try {
            const hash = await page.evaluate(() => window.location.hash);
            const text = await page.locator('body').innerText({ timeout: 2000 });
            reachedDetail = `hash=${hash} text=${text.slice(0, 300).replace(/\n/g, ' | ')}`;
            if (/standby|updating|shutdown|booting/i.test(hash)
                || /Please wait|Updates are in progress|eBlocker Update|eBlocker restart|Preparing updates/i.test(text)) {
                reachedState = true;
                break;
            }
        } catch (e) {
            reachedDetail = 'page interaction error: ' + e.message;
        }
        await page.waitForTimeout(400);
    }
    result.steps.afterConfirm = { reachedState, reachedDetail, elapsedMs: Date.now() - startedAt };
    try {
        await page.screenshot({ path: path.join(OUT, '04-updating-standby.png'), fullPage: true, timeout: 5000 });
    } catch (e) {
        result.steps.screenshotAfterConfirmError = e.message;
    }
    // Brief attempt to catch the updating view before the VM reboots
    try {
        const until = Date.now() + 6000;
        while (Date.now() < until) {
            const hash = await page.evaluate(() => window.location.hash);
            const text = await page.locator('body').innerText({ timeout: 1500 });
            if (/updating/i.test(hash) || /Updates are in progress/i.test(text)) {
                result.steps.updatingView = { hash, text: text.slice(0, 400) };
                await page.screenshot({ path: path.join(OUT, '04b-updating-view.png'), fullPage: true, timeout: 5000 });
                break;
            }
            await page.waitForTimeout(300);
        }
    } catch (e) {
        result.steps.updatingViewWaitError = e.message;
    }
    check('UI left update page into standby/updating state', reachedState, reachedDetail);
    result.observed = state;
    result.ok = result.checks.every((c) => c.ok);
    result.checksCount = result.checks.length;
    console.log(JSON.stringify(result, null, 2));
    await browser.close().catch(() => undefined);
    process.exit(result.ok ? 0 : 1);
})().catch((e) => {
    console.error(e && e.stack ? e.stack : e);
    process.exit(1);
});
