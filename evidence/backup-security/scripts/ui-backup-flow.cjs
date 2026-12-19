const { chromium } = require('/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core');
const fs = require('fs');
const path = require('path');

const BASE = 'http://127.0.0.1:33100';
const EVID = '/var/lib/eblocker-vm/evidence/backup-security';
const UI_DIR = path.join(EVID, 'ui');
const PASSWORD = process.env.UI_BACKUP_PASSWORD;
const FILES = {
    valid: '/tmp/opencode/open-work/ui-backups/valid-v6.eblcfg',
    legacy: '/tmp/opencode/open-work/ui-backups/legacy-v5.eblcfg',
    tampered: '/tmp/opencode/open-work/ui-backups/tampered-v6.eblcfg'
};

async function api(method, endpoint, data, token) {
    const headers = { 'X-Forwarded-For': '10.0.2.50' };
    if (token) headers.Authorization = 'Bearer ' + token;
    if (data !== undefined) headers['Content-Type'] = 'application/json';
    const res = await fetch(BASE + endpoint, { method, headers, body: data !== undefined ? JSON.stringify(data) : undefined });
    const text = await res.text();
    let body;
    try { body = text ? JSON.parse(text) : null; } catch { body = text; }
    return { status: res.status, body };
}

async function getToken() {
    const r = await api('GET', '/api/adminconsole/authentication/token/ADMINCONSOLE');
    if (r.status !== 200 || !r.body || !r.body.token) throw new Error('token endpoint failed: ' + JSON.stringify(r));
    return r.body.token;
}

async function setLocale(language) {
    const token = await getToken();
    const current = await api('GET', '/api/adminconsole/settings', undefined, token);
    if (current.status !== 200 || !current.body) throw new Error('settings GET failed: ' + JSON.stringify(current));
    const locale = { ...current.body, language };
    if (language === 'en') { locale.name = 'English'; locale.country = 'US'; }
    if (language === 'de') { locale.name = 'Deutsch'; locale.country = 'DE'; }
    const updated = await api('PUT', '/api/adminconsole/settings', locale, token);
    if (updated.status !== 200) throw new Error('settings PUT failed: ' + JSON.stringify(updated));
}

function observe(page, label, result) {
    const state = { pageErrors: [], consoleErrors: [], assetErrors: [], cspErrors: [] };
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
        if (u.pathname.includes('/assets/') && r.status() !== 200) {
            state.assetErrors.push(`${r.status()} ${r.url()}`);
        }
    });
    return state;
}

async function newObservedPage(context, label, result) {
    const page = await context.newPage();
    const state = observe(page, label, result);
    result.observed[label] = state;
    return page;
}

async function openBackupPage(page) {
    const response = await page.goto(BASE + '/settings/', { waitUntil: 'domcontentloaded', timeout: 30000 });
    if (!response || response.status() !== 200) throw new Error('settings page HTTP ' + (response && response.status()));
    await page.locator('.settings-highlight-list, .settings-main-layout, .settings-status-card')
        .first().waitFor({ state: 'visible', timeout: 30000 });
    const highlights = page.locator('.settings-highlight-list');
    if (await highlights.count() > 0) {
        await highlights.waitFor({ state: 'visible', timeout: 30000 });
        await page.locator('.settings-wizard-frame .settings-wizard-actions button').first().click();
        await highlights.waitFor({ state: 'detached', timeout: 30000 });
    }
    await page.locator('.settings-main-layout').waitFor({ state: 'visible', timeout: 30000 });
    const hash = await page.evaluate(() => window.location.hash);
    if (hash !== '#!/system/backup') {
        await page.evaluate(() => { window.location.hash = '#!/system/backup'; });
    }
    await page.locator('.settings-child-view .config-frame').first().waitFor({ state: 'visible', timeout: 30000 });
    await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
}

async function openDialog(page, index) {
    await page.locator('.settings-child-view .config-frame button').nth(index).click();
    await page.locator('.settings-backup-dialog').waitFor({ state: 'visible', timeout: 30000 });
    return page.locator('.settings-backup-dialog');
}

async function closeDialog(page) {
    const dialog = page.locator('.settings-backup-dialog');
    if (await dialog.count() > 0) {
        await page.keyboard.press('Escape');
        await dialog.waitFor({ state: 'detached', timeout: 10000 }).catch(() => undefined);
    }
}

(async () => {
    fs.mkdirSync(UI_DIR, { recursive: true });
    const result = { checks: [], steps: {}, observed: {} };
    const check = (name, cond, detail = '') => {
        result.checks.push({ name, ok: !!cond, detail });
        if (!cond) throw new Error('FAIL ' + name + ': ' + detail);
    };

    // Ensure English UI for main flow
    await setLocale('en');

    const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox'] });
    const context = await browser.newContext({
        viewport: { width: 1440, height: 1000 },
        locale: 'de-DE',
        ignoreHTTPSErrors: true,
        extraHTTPHeaders: { 'X-Forwarded-For': '10.0.2.50' }
    });

    // 1) Export dialog requires non-empty password, then exports valid v6
    let page = await newObservedPage(context, 'export', result);
    await openBackupPage(page);
    let dialog = await openDialog(page, 0);
    check('export dialog opened', await dialog.isVisible());
    await dialog.locator('.settings-dialog-actions .eb-button-primary').click();
    await dialog.locator('.settings-field-error').waitFor({ state: 'visible', timeout: 10000 });
    const emptyExportError = await dialog.locator('.settings-field-error').innerText();
    result.steps.exportEmptyError = emptyExportError;
    check('export dialog rejects empty password', /Enter new password|neues Passwort/i.test(emptyExportError), emptyExportError);
    const pwdInputs = dialog.locator('input[type="password"]');
    check('export dialog has two password fields', await pwdInputs.count() === 2);
    await pwdInputs.nth(0).fill(PASSWORD);
    await pwdInputs.nth(1).fill(PASSWORD);
    await dialog.locator('.settings-dialog-actions .eb-button-primary').click();
    await dialog.locator('a[download]').waitFor({ state: 'visible', timeout: 60000 });
    const exportDownload = await dialog.locator('a[download]').innerText();
    const exportText = await dialog.innerText();
    result.steps.exportDownload = exportDownload;
    check('export dialog created downloadable backup', /\.eblcfg$/i.test(exportDownload.trim()), exportDownload);
    check('export response reference text visible', /Save the backup file|Sicherungsdatei/i.test(exportText), exportText.slice(0, 200));
    await page.screenshot({ path: path.join(UI_DIR, 'export-v6-ready.png'), fullPage: true });
    await closeDialog(page);
    await page.close();

    // 2) Import valid v6: password mandatory even with includeKeys unchecked, verify + import succeed
    page = await newObservedPage(context, 'import-v6', result);
    await openBackupPage(page);
    dialog = await openDialog(page, 1);
    await dialog.locator('input[type="file"]').setInputFiles(FILES.valid);
    await dialog.locator('.backup-legacy-warning').waitFor({ state: 'detached', timeout: 30000 }).catch(() => undefined);
    await dialog.getByText('valid-v6.eblcfg').waitFor({ state: 'visible', timeout: 30000 });
    const includeKeys = dialog.locator('.settings-checkbox input[type="checkbox"]').first();
    check('v6 includeKeys default checked', await includeKeys.isChecked());
    const pwField = dialog.locator('input[type="password"]');
    check('v6 password field visible', await pwField.isVisible());
    check('v6 password mandatory initially', await pwField.getAttribute('required') !== null);
    await includeKeys.uncheck();
    check('v6 password field still visible when includeKeys unchecked', await pwField.isVisible());
    check('v6 password still mandatory when includeKeys unchecked', await pwField.getAttribute('required') !== null);
    const includeWarning = await dialog.innerText();
    result.steps.includeKeysFalseWarning = includeWarning.includes('Restore HTTPS, OpenVPN and license keys') ? 'checkbox' : includeWarning.slice(0, 200);
    await includeKeys.check();
    await pwField.fill(PASSWORD);
    await dialog.locator('.settings-dialog-actions .eb-button-primary').click();
    await dialog.locator('.settings-dialog-content').getByText(/verified/i).waitFor({ state: 'visible', timeout: 60000 });
    result.steps.verifyV6Text = (await dialog.locator('.settings-dialog-content').innerText()).slice(0, 300);
    await page.screenshot({ path: path.join(UI_DIR, 'import-v6-verified.png'), fullPage: true });
    await dialog.locator('.settings-dialog-actions .eb-button-primary').click();
    await dialog.locator('.settings-dialog-content').getByText(/restored/i).waitFor({ state: 'visible', timeout: 60000 });
    result.steps.importV6Text = (await dialog.locator('.settings-dialog-content').innerText()).slice(0, 300);
    check('v6 import reached reboot step', /reboot|Neustart/i.test(result.steps.importV6Text), result.steps.importV6Text);
    await page.screenshot({ path: path.join(UI_DIR, 'import-v6-imported.png'), fullPage: true });
    await closeDialog(page);
    await page.close();

    // 3) Tampered v6 shows integrity_failed message (English)
    page = await newObservedPage(context, 'tamper-en', result);
    await openBackupPage(page);
    dialog = await openDialog(page, 1);
    await dialog.locator('input[type="file"]').setInputFiles(FILES.tampered);
    await dialog.getByText('tampered-v6.eblcfg').waitFor({ state: 'visible', timeout: 30000 });
    await dialog.locator('input[type="password"]').fill(PASSWORD);
    await dialog.locator('.settings-dialog-actions .eb-button-primary').click();
    await dialog.locator('.settings-field-error').waitFor({ state: 'visible', timeout: 60000 });
    const tamperEnError = await dialog.locator('.settings-field-error').innerText();
    result.steps.tamperErrorEn = tamperEnError;
    check('tampered v6 English integrity message', /integrity check/i.test(tamperEnError), tamperEnError);
    await page.screenshot({ path: path.join(UI_DIR, 'tamper-v6-error-en.png'), fullPage: true });
    await closeDialog(page);
    await page.close();

    // 4) Legacy unsigned v5: warning + confirmation required, verify succeeds after confirmation
    page = await newObservedPage(context, 'legacy-v5', result);
    await openBackupPage(page);
    dialog = await openDialog(page, 1);
    await dialog.locator('input[type="file"]').setInputFiles(FILES.legacy);
    await dialog.getByText('legacy-v5.eblcfg').waitFor({ state: 'visible', timeout: 30000 });
    const legacyWarning = dialog.locator('.backup-legacy-warning');
    await legacyWarning.waitFor({ state: 'visible', timeout: 30000 });
    const legacyWarningText = await legacyWarning.innerText();
    result.steps.legacyWarning = legacyWarningText;
    check('legacy warning shown', /old format|not cryptographically authenticated/i.test(legacyWarningText), legacyWarningText);
    const confirm = dialog.locator('.backup-legacy-confirm input[type="checkbox"]');
    const verifyButton = dialog.locator('.settings-dialog-actions .eb-button-primary');
    check('legacy verify disabled before confirmation', await verifyButton.isDisabled());
    await confirm.check();
    check('legacy verify enabled after confirmation', !(await verifyButton.isDisabled()));
    await dialog.locator('input[type="password"]').fill(PASSWORD);
    await page.screenshot({ path: path.join(UI_DIR, 'import-legacy-warning-confirmed.png'), fullPage: true });
    await verifyButton.click();
    await dialog.locator('.settings-dialog-content').getByText(/verified/i).waitFor({ state: 'visible', timeout: 60000 });
    result.steps.legacyVerifyText = (await dialog.locator('.settings-dialog-content').innerText()).slice(0, 300);
    check('legacy verify succeeded after confirmation', /verified/i.test(result.steps.legacyVerifyText), result.steps.legacyVerifyText);
    await page.screenshot({ path: path.join(UI_DIR, 'import-legacy-verified.png'), fullPage: true });
    await closeDialog(page);
    await page.close();

    // 5) German locale tampered-v6 integrity message
    await setLocale('de');
    page = await newObservedPage(context, 'tamper-de', result);
    await openBackupPage(page);
    dialog = await openDialog(page, 1);
    await dialog.locator('input[type="file"]').setInputFiles(FILES.tampered);
    await dialog.getByText('tampered-v6.eblcfg').waitFor({ state: 'visible', timeout: 30000 });
    await dialog.locator('input[type="password"]').fill(PASSWORD);
    await dialog.locator('.settings-dialog-actions .eb-button-primary').click();
    await dialog.locator('.settings-field-error').waitFor({ state: 'visible', timeout: 60000 });
    const tamperDeError = await dialog.locator('.settings-field-error').innerText();
    result.steps.tamperErrorDe = tamperDeError;
    check('tampered v6 German integrity message', /Integritätsprüfung/i.test(tamperDeError), tamperDeError);
    await page.screenshot({ path: path.join(UI_DIR, 'tamper-v6-error-de.png'), fullPage: true });
    await closeDialog(page);
    await page.close();

    // Restore English locale on clone
    await setLocale('en');

    // Evaluate observed errors: no page errors/CSP/asset errors; console errors only expected API error logs/400 for tamper checks
    result.expectedConsoleErrors = [];
    for (const [label, state] of Object.entries(result.observed)) {
        check(label + ': no page errors', state.pageErrors.length === 0, JSON.stringify(state.pageErrors));
        check(label + ': no CSP errors', state.cspErrors.length === 0, JSON.stringify(state.cspErrors));
        check(label + ': no asset errors', state.assetErrors.length === 0, JSON.stringify(state.assetErrors));
        const unexpectedConsole = [];
        for (const line of state.consoleErrors) {
            const expectedTamper = (label === 'tamper-en' || label === 'tamper-de')
                && /Failed to load resource: the server responded with a status of 400/i.test(line);
            if (/Error verifying configuration backup|integrity_failed/i.test(line) || expectedTamper) {
                result.expectedConsoleErrors.push({ label, line });
            } else {
                unexpectedConsole.push(line);
            }
        }
        check(label + ': no unexpected console errors', unexpectedConsole.length === 0, JSON.stringify(unexpectedConsole));
    }
    result.ok = result.checks.every((c) => c.ok);
    result.checksCount = result.checks.length;
    console.log(JSON.stringify(result, null, 2));
    await context.close();
    await browser.close();
    process.exit(result.ok ? 0 : 1);
})().catch((e) => {
    console.error(e && e.stack ? e.stack : e);
    process.exit(1);
});
