const { chromium } = require('/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core');
const fs = require('fs');
const path = require('path');

const BASE = process.env.CHECK_BASE || 'http://127.0.0.1:33100';
const OUT = process.env.CHECK_OUT || '/var/lib/eblocker-vm/evidence/update-flow/ui';
const XFF = process.env.CHECK_XFF || '10.0.2.50';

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
    const result = { phase: 'post-reboot-check', checks: [], steps: {}, observed: {} };
    const state = { pageErrors: [], consoleErrors: [], cspErrors: [], assetErrors: [], httpErrors: [] };
    const check = (name, cond, detail = '') => {
        result.checks.push({ name, ok: !!cond, detail });
        if (!cond) throw new Error('FAIL ' + name + ': ' + detail);
    };
    const before = await api('/api/adminconsole/updates/status');
    result.statusBefore = before;
    check('post-reboot API status 200', before.status === 200 && before.body, JSON.stringify(before).slice(0, 300));
    check('post-reboot updatesAvailable false', before.body.updatesAvailable === false, JSON.stringify(before.body));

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
    const checkButtonText = (await checkButton.innerText()).trim();
    result.steps.loaded = { text: beforeText, autoSwitchDisabled, autoSwitchChecked, checkButtonText };
    check('post-reboot page shows 4.1.2', /4\.1\.2/.test(beforeText), beforeText.slice(0, 500));
    check('post-reboot local license/update mode shown', /Offline activated|Local license active/i.test(beforeText) && /Automatic Updates/i.test(beforeText), beforeText.slice(0, 800));
    check('post-reboot automatic updates enabled', autoSwitchDisabled === false && autoSwitchChecked === true, `${autoSwitchDisabled}/${autoSwitchChecked}`);
    check('post-reboot Check now button available', /check now/i.test(checkButtonText), checkButtonText);

    // Click Check now after reboot (rate limit reset by reboot)
    await checkButton.click();
    await page.waitForFunction(() => {
        const el = document.querySelector('.settings-update-view');
        return el && /No updates available/i.test(el.innerText) && /check now/i.test((document.querySelector('.settings-update-actions button') || {}).innerText || '');
    }, null, { timeout: 45000 });
    const afterText = await page.locator('.settings-update-view').innerText();
    const checkButtonTextAfter = (await page.locator('.settings-update-actions button').first().innerText()).trim();
    result.steps.afterCheck = { text: afterText, checkButtonTextAfter };
    await page.screenshot({ path: path.join(OUT, '05-after-reboot-no-updates.png'), fullPage: true });

    const after = await api('/api/adminconsole/updates/status');
    result.statusAfter = after;
    const pkgs = (after.body && after.body.updateablePackages) || [];
    check('UI shows No updates available', /No updates available/i.test(afterText), afterText.slice(0, 700));
    check('UI shows Check now button', /check now/i.test(checkButtonTextAfter), checkButtonTextAfter);
    check('API updatesAvailable false after check', after.status === 200 && after.body.updatesAvailable === false, JSON.stringify(after.body).slice(0, 500));
    check('API updateablePackages empty after check', Array.isArray(pkgs) && pkgs.length === 0, JSON.stringify(pkgs));
    check('post-reboot local license shown', /Offline activated|Local license active/i.test(afterText) && /Automatic Updates/i.test(afterText), afterText.slice(0, 800));
    check('no page errors after reboot', state.pageErrors.length === 0, JSON.stringify(state.pageErrors));
    check('no console errors after reboot', state.consoleErrors.length === 0, JSON.stringify(state.consoleErrors));
    check('no CSP errors after reboot', state.cspErrors.length === 0, JSON.stringify(state.cspErrors));
    check('no asset errors after reboot', state.assetErrors.length === 0, JSON.stringify(state.assetErrors));
    check('no same-origin HTTP errors after reboot', state.httpErrors.length === 0, JSON.stringify(state.httpErrors));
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
