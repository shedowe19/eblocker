const { chromium } = require('/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core');
const fs = require('fs');
const path = require('path');

const BASE = process.env.CHECK_BASE || 'http://127.0.0.1:33100';
const OUT = process.env.CHECK_OUT || '/var/lib/eblocker-vm/evidence/update-flow/ui';
const XFF = '10.0.2.50';

async function api(pathname) {
    const tokenRes = await fetch(BASE + '/api/adminconsole/authentication/token/ADMINCONSOLE', { headers: { 'X-Forwarded-For': XFF } });
    const tokenBody = await tokenRes.json();
    const res = await fetch(BASE + pathname, { headers: { 'X-Forwarded-For': XFF, Authorization: 'Bearer ' + tokenBody.token } });
    const text = await res.text();
    let body;
    try { body = text ? JSON.parse(text) : null; } catch { body = text; }
    return { status: res.status, body };
}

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
    const result = { phase: 'check', checks: [], steps: {}, observed: {} };
    const state = { pageErrors: [], consoleErrors: [], cspErrors: [], assetErrors: [], httpErrors: [] };
    const check = (name, cond, detail = '') => {
        result.checks.push({ name, ok: !!cond, detail });
        if (!cond) throw new Error('FAIL ' + name + ': ' + detail);
    };
    const statusBefore = await api('/api/adminconsole/updates/status');
    result.statusBefore = statusBefore;
    check('API status before check 200', statusBefore.status === 200 && statusBefore.body, JSON.stringify(statusBefore).slice(0, 300));
    check('pre-check local update mode enabled', statusBefore.body.automaticUpdatesAllowed === true && statusBefore.body.disabled === false && statusBefore.body.updatesAvailable === false,
        JSON.stringify(statusBefore.body));

    const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox'] });
    const context = await browser.newContext({
        viewport: { width: 1440, height: 1000 }, locale: 'en-US', ignoreHTTPSErrors: true,
        extraHTTPHeaders: { 'X-Forwarded-For': XFF }
    });
    const page = await context.newPage();
    page.on('pageerror', (e) => state.pageErrors.push(e.message));
    page.on('console', (m) => {
        if (m.type() === 'error') {
            const text = m.text();
            state.consoleErrors.push(text);
            if (/content security policy|refused to/i.test(text)) state.cspErrors.push(text);
        }
    });
    page.on('response', (r) => {
        const u = new URL(r.url());
        if (u.pathname.includes('/assets/') && r.status() !== 200) state.assetErrors.push(`${r.status()} ${r.url()}`);
        if (u.origin === new URL(BASE).origin && r.status() >= 400) state.httpErrors.push(`${r.status()} ${r.request().method()} ${u.pathname}`);
    });

    await openUpdatePage(page);
    const beforeText = await page.locator('.settings-update-view').innerText();
    const autoSwitch = page.locator('.settings-update-view input[type="checkbox"]').first();
    const autoSwitchDisabled = await autoSwitch.isDisabled();
    const autoSwitchChecked = await autoSwitch.isChecked();
    const checkButton = page.locator('.settings-update-actions button').first();
    const checkButtonTextBefore = (await checkButton.innerText()).trim();
    result.steps.before = { text: beforeText, autoSwitchDisabled, autoSwitchChecked, checkButtonTextBefore };
    check('update page shows OS version 4.1.2', /4\.1\.2/.test(beforeText), beforeText.slice(0, 500));
    check('local license/update mode shown on update page', /Offline activated|Local license active/i.test(beforeText) && /Automatic Updates/i.test(beforeText), beforeText.slice(0, 800));
    check('automatic updates enabled', autoSwitchDisabled === false && autoSwitchChecked === true, `${autoSwitchDisabled}/${autoSwitchChecked}`);
    check('Check now button available', /check now/i.test(checkButtonTextBefore), checkButtonTextBefore);
    await page.screenshot({ path: path.join(OUT, '01-update-page-before-check.png'), fullPage: true });

    // Click Check now once
    await checkButton.click();
    await page.waitForFunction(() => {
        const b = document.querySelector('.settings-update-actions button');
        return b && /update now/i.test(b.innerText);
    }, null, { timeout: 45000 });
    await page.waitForFunction(() => {
        const el = document.querySelector('.settings-update-view');
        return el && /updates available|update available/i.test(el.innerText);
    }, null, { timeout: 15000 }).catch(() => undefined);

    const afterText = await page.locator('.settings-update-view').innerText();
    const updateButton = page.locator('.settings-update-actions button').first();
    const updateButtonText = (await updateButton.innerText()).trim();
    const packageTitle = await page.locator('.settings-update-actions span[title]').first().getAttribute('title').catch(() => null);
    result.steps.afterCheck = { text: afterText, updateButtonText, packageTitle };
    await page.screenshot({ path: path.join(OUT, '02-update-available.png'), fullPage: true });

    const statusAfter = await api('/api/adminconsole/updates/status');
    result.statusAfter = statusAfter;
    const pkgs = (statusAfter.body && statusAfter.body.updateablePackages) || [];
    const required = ['eblocker-baseconfig', 'eblocker-certificate-validator', 'eblocker-icapserver', 'eblocker-ui'];
    check('UI shows Update now button', /update now/i.test(updateButtonText), updateButtonText);
    check('UI shows update availability hint', /updates available|update available/i.test(afterText), afterText.slice(0, 700));
    check('API updatesAvailable true', statusAfter.status === 200 && statusAfter.body.updatesAvailable === true, JSON.stringify(statusAfter.body).slice(0, 500));
    check('API updateablePackages includes 4 app packages', required.every((p) => pkgs.some((x) => x === p || x.startsWith(p + ' '))), JSON.stringify(pkgs));
    check('no page errors before update', state.pageErrors.length === 0, JSON.stringify(state.pageErrors));
    check('no console errors before update', state.consoleErrors.length === 0, JSON.stringify(state.consoleErrors));
    check('no CSP errors before update', state.cspErrors.length === 0, JSON.stringify(state.cspErrors));
    check('no asset errors before update', state.assetErrors.length === 0, JSON.stringify(state.assetErrors));
    check('no same-origin HTTP errors before update', state.httpErrors.length === 0, JSON.stringify(state.httpErrors));
    result.observed = state;
    result.ok = result.checks.every((c) => c.ok);
    result.checksCount = result.checks.length;
    console.log(JSON.stringify(result, null, 2));
    await browser.close();
    process.exit(result.ok ? 0 : 1);
})().catch((e) => {
    console.error(e && e.stack ? e.stack : e);
    process.exit(1);
});
