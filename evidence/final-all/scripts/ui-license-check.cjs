const { chromium } = require('/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core');
const fs = require('fs');
const path = require('path');

const BASE = process.env.CHECK_BASE || 'http://127.0.0.1:33000';
const OUT = process.env.CHECK_OUT || '/var/lib/eblocker-vm/evidence/final-all/main-vm';
const XFF = process.env.CHECK_XFF || '10.0.2.50';
const EXPECT_LOCALE = process.env.CHECK_LOCALE || '';
const SET_LOCALE = process.env.CHECK_SET_LOCALE || '';

async function setLocale(lang) {
    const headers = { 'X-Forwarded-For': XFF };
    const tokenRes = await fetch(BASE + '/api/adminconsole/authentication/token/ADMINCONSOLE', { headers });
    if (tokenRes.status !== 200) throw new Error('locale switch token failed: ' + tokenRes.status);
    const tokenBody = await tokenRes.json();
    const authHeaders = { ...headers, Authorization: 'Bearer ' + tokenBody.token, 'Content-Type': 'application/json' };
    const curRes = await fetch(BASE + '/api/adminconsole/settings', { headers: authHeaders });
    if (curRes.status !== 200) throw new Error('locale switch settings GET failed: ' + curRes.status);
    const settings = await curRes.json();
    settings.language = lang;
    if (lang === 'de') { settings.name = 'Deutsch'; settings.country = 'DE'; }
    else { settings.name = 'English'; settings.country = 'US'; }
    const putRes = await fetch(BASE + '/api/adminconsole/settings', { method: 'PUT', headers: authHeaders, body: JSON.stringify(settings) });
    if (putRes.status !== 200) throw new Error('locale switch settings PUT failed: ' + putRes.status + ' ' + (await putRes.text()).slice(0, 200));
}

(async () => {
    if (SET_LOCALE) await setLocale(SET_LOCALE);
    fs.mkdirSync(path.join(OUT, 'screenshots'), { recursive: true });
    const result = { base: BASE, locale: SET_LOCALE || null, checks: [], pages: {}, observed: {} };
    const observed = { pageErrors: [], consoleErrors: [], cspErrors: [], assetErrors: [], httpErrors: [] };

    const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox'] });
    const context = await browser.newContext({
        viewport: { width: 1440, height: 1000 },
        locale: EXPECT_LOCALE === 'de' ? 'de-DE' : 'en-US',
        ignoreHTTPSErrors: true,
        extraHTTPHeaders: { 'X-Forwarded-For': XFF }
    });
    const page = await context.newPage();
    page.on('pageerror', (e) => observed.pageErrors.push(e.message));
    page.on('console', (m) => {
        if (m.type() === 'error') {
            const text = m.text();
            observed.consoleErrors.push(text);
            if (/content security policy|refused to/i.test(text)) observed.cspErrors.push(text);
        }
    });
    page.on('response', (r) => {
        const u = new URL(r.url());
        if (u.pathname.includes('/assets/') && r.status() !== 200) {
            observed.assetErrors.push(`${r.status()} ${r.url()}`);
        }
        if (u.origin === new URL(BASE).origin && r.status() >= 400) {
            observed.httpErrors.push(`${r.status()} ${r.request().method()} ${u.pathname}`);
        }
    });

    const check = (name, cond, detail = '') => {
        result.checks.push({ name, ok: !!cond, detail });
    };

    // Setup page
    let resp = await page.goto(BASE + '/setup/', { waitUntil: 'domcontentloaded', timeout: 30000 });
    await page.waitForLoadState('networkidle', { timeout: 8000 }).catch(() => undefined);
    await page.locator('body').waitFor({ state: 'visible', timeout: 15000 });
    const setupText = await page.locator('body').innerText();
    const setupButtons = await page.locator('button, a').allInnerTexts();
    result.pages.setup = { status: resp && resp.status(), text: setupText, buttons: setupButtons };
    const setupLocal = /Local license|Lokale Lizenz/i.test(setupText);
    check('setup page HTTP 200', resp && resp.status() === 200, String(resp && resp.status()));
    check('setup shows local license label', setupLocal, setupText.slice(0, 600));
    check('setup shows local product name', /eBlocker Family Lifetime/i.test(setupText), setupText.slice(0, 600));
    check('setup has no offline activation/cloud activation button', !/Offline activation|Offline-Aktivierung|Activate eBlocker|eBlocker aktivieren/i.test(setupText) && !setupButtons.some((b) => /Activate|Aktivieren/i.test(b)), JSON.stringify(setupButtons));
    await page.screenshot({ path: path.join(OUT, 'screenshots', 'setup-local-license.png'), fullPage: true });

    // Settings: dismiss release notes splash if present
    resp = await page.goto(BASE + '/settings/', { waitUntil: 'domcontentloaded', timeout: 30000 });
    await page.locator('.settings-highlight-list, .settings-main-layout, .settings-status-card').first().waitFor({ state: 'visible', timeout: 30000 });
    if (await page.locator('.settings-highlight-list').count() > 0) {
        await page.locator('.settings-wizard-frame .settings-wizard-actions button').first().click();
        await page.locator('.settings-highlight-list').waitFor({ state: 'detached', timeout: 20000 });
    }
    await page.locator('.settings-main-layout').waitFor({ state: 'visible', timeout: 30000 });

    // License page
    await page.evaluate(() => { window.location.hash = '#!/home/license'; });
    await page.locator('.settings-license-view').waitFor({ state: 'visible', timeout: 30000 });
    await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
    const licenseText = await page.locator('.settings-license-view').innerText();
    const licenseButtons = await page.locator('.settings-license-view button, .settings-license-view a').allInnerTexts();
    const licenseFullText = await page.locator('body').innerText();
    result.pages.license = { text: licenseText, buttons: licenseButtons, bodyExcerpt: licenseFullText.slice(0, 1200) };
    check('license page shows local license active', /Local license active|Lokale Lizenz aktiv/i.test(licenseText), licenseText.slice(0, 800));
    check('license page shows product', /eBlocker Family Lifetime \(Cube\)/i.test(licenseText), licenseText.slice(0, 800));
    check('license page shows features', /WOL,\s*BAS,\s*PRO,\s*FAM/i.test(licenseText), licenseText.slice(0, 800));
    const forbiddenActions = licenseButtons.filter((b) => /Activate|Aktivieren|Reset|Zurücksetzen|Upsell|Upgrade|Donate|Spende/i.test(b));
    check('license page has no activate/reset/upsell buttons', forbiddenActions.length === 0 && !/ACTIVATE NEW LICENSE|Reset activation|Reset license activation|NEUE LIZENZ AKTIVIEREN|Aktivierung zurücksetzen/i.test(licenseFullText), JSON.stringify(forbiddenActions));
    await page.screenshot({ path: path.join(OUT, 'screenshots', 'license-local-active.png'), fullPage: true });

    // Update page
    await page.evaluate(() => { window.location.hash = '#!/home/update'; });
    await page.locator('.settings-update-view').waitFor({ state: 'visible', timeout: 30000 });
    await page.waitForFunction(() => {
        const el = document.querySelector('.settings-update-view');
        return el && el.innerText.includes('4.1.2');
    }, null, { timeout: 20000 });
    const updateText = await page.locator('.settings-update-view').innerText();
    const updateButtons = await page.locator('.settings-update-view button, .settings-update-view a').evaluateAll((els) => els.map((e) => ({ text: e.innerText, disabled: e.disabled === true, tag: e.tagName, href: e.getAttribute('href') })));
    const autoSwitch = page.locator('.settings-update-view input[type="checkbox"]').first();
    const autoSwitchDisabled = await autoSwitch.count() > 0 ? await autoSwitch.isDisabled() : null;
    const autoSwitchChecked = await autoSwitch.count() > 0 ? await autoSwitch.isChecked() : null;
    const checkButton = page.locator('.settings-update-actions button').first();
    const checkButtonDisabled = await checkButton.count() > 0 ? await checkButton.isDisabled() : null;
    result.pages.update = { text: updateText, buttons: updateButtons, autoSwitchDisabled, autoSwitchChecked, checkButtonDisabled };
    check('update page shows update controls', /Automatic Updates|Automatische Aktualisierung|Check now|Jetzt prüfen/i.test(updateText), updateText.slice(0, 800));
    check('update page automatic update switch enabled and active', autoSwitchDisabled === false && autoSwitchChecked === true, `${autoSwitchDisabled}/${autoSwitchChecked}`);
    check('update page check/update button enabled', checkButtonDisabled === false, String(checkButtonDisabled));
    check('update page has no license-disabled/donation block', !/license.*expired|Lizenz.*abgelaufen|Donate now or get involved|Jetzt spenden oder engagieren|Updates are disabled|Updates sind deaktiviert|Automatic updates are disabled|Automatische Aktualisierungen sind deaktiviert/i.test(updateText) && !updateButtons.some((b) => /Donate|Spende|Upgrade|Upsell/i.test(b.text)), updateText.slice(0, 800));
    check('update page shows automatic update license type', /License includes[\s\S]*Automatic Updates|Lizenz umfasst[\s\S]*Automatische Aktualisierung/i.test(updateText), updateText.slice(0, 800));
    await page.screenshot({ path: path.join(OUT, 'screenshots', 'update-enabled.png'), fullPage: true });

    check('no page errors', observed.pageErrors.length === 0, JSON.stringify(observed.pageErrors));
    check('no console errors', observed.consoleErrors.length === 0, JSON.stringify(observed.consoleErrors));
    check('no CSP errors', observed.cspErrors.length === 0, JSON.stringify(observed.cspErrors));
    check('no asset errors', observed.assetErrors.length === 0, JSON.stringify(observed.assetErrors));
    check('no same-origin HTTP errors', observed.httpErrors.length === 0, JSON.stringify(observed.httpErrors));

    result.observed = observed;
    result.ok = result.checks.every((c) => c.ok);
    result.checksCount = result.checks.length;
    console.log(JSON.stringify(result, null, 2));
    await browser.close();
    process.exit(result.ok ? 0 : 1);
})().catch((e) => {
    console.error(e && e.stack ? e.stack : e);
    process.exit(1);
});
