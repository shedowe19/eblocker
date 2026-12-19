const { chromium } = require('/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core');
const fs = require('fs');
const path = require('path');

const BASE = process.env.CHECK_BASE || 'http://127.0.0.1:33100';
const OUT = process.env.CHECK_OUT || '/var/lib/eblocker-vm/evidence/final-all/clone/ui-backup';
const PASSWORD = process.env.UI_BACKUP_PASSWORD;
const FILES = {
    valid: '/tmp/opencode/final-work/ui-backups/valid-v7.eblcfg',
    tampered: '/tmp/opencode/final-work/ui-backups/tampered-v7.eblcfg'
};

(async () => {
    fs.mkdirSync(path.join(OUT, 'screenshots'), { recursive: true });
    const result = { base: BASE, checks: [], steps: {}, observed: {} };
    const state = { pageErrors: [], consoleErrors: [], cspErrors: [], assetErrors: [], httpErrors: [] };
    const check = (name, cond, detail = '') => {
        result.checks.push({ name, ok: !!cond, detail });
        if (!cond) throw new Error('FAIL ' + name + ': ' + detail);
    };
    const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox'] });
    const context = await browser.newContext({
        viewport: { width: 1440, height: 1000 },
        locale: 'en-US',
        ignoreHTTPSErrors: true,
        extraHTTPHeaders: { 'X-Forwarded-For': '10.0.2.50' }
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

    const openBackupPage = async () => {
        const response = await page.goto(BASE + '/settings/', { waitUntil: 'domcontentloaded', timeout: 30000 });
        if (!response || response.status() !== 200) throw new Error('settings page HTTP ' + (response && response.status()));
        await page.locator('.settings-highlight-list, .settings-main-layout, .settings-status-card').first().waitFor({ state: 'visible', timeout: 30000 });
        if (await page.locator('.settings-highlight-list').count() > 0) {
            await page.locator('.settings-wizard-frame .settings-wizard-actions button').first().click();
            await page.locator('.settings-highlight-list').waitFor({ state: 'detached', timeout: 20000 });
        }
        await page.locator('.settings-main-layout').waitFor({ state: 'visible', timeout: 30000 });
        await page.evaluate(() => { window.location.hash = '#!/system/backup'; });
        await page.locator('.settings-child-view .config-frame').first().waitFor({ state: 'visible', timeout: 30000 });
        await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
    };
    const openDialog = async (index) => {
        await page.locator('.settings-child-view .config-frame button').nth(index).click();
        const dialog = page.locator('.settings-backup-dialog');
        await dialog.waitFor({ state: 'visible', timeout: 30000 });
        return dialog;
    };
    const closeDialog = async () => {
        const dialog = page.locator('.settings-backup-dialog');
        if (await dialog.count() > 0) {
            await page.keyboard.press('Escape');
            await dialog.waitFor({ state: 'detached', timeout: 10000 }).catch(() => undefined);
        }
    };

    await openBackupPage();

    // Export v7 via UI
    let dialog = await openDialog(0);
    await dialog.locator('.settings-dialog-actions .eb-button-primary').click();
    await dialog.locator('.settings-field-error').waitFor({ state: 'visible', timeout: 10000 });
    result.steps.exportEmptyError = await dialog.locator('.settings-field-error').innerText();
    check('export dialog rejects empty password', /Enter new password|neues Passwort/i.test(result.steps.exportEmptyError), result.steps.exportEmptyError);
    const pwdInputs = dialog.locator('input[type="password"]');
    check('export dialog has two password fields', await pwdInputs.count() === 2);
    await pwdInputs.nth(0).fill(PASSWORD);
    await pwdInputs.nth(1).fill(PASSWORD);
    await dialog.locator('.settings-dialog-actions .eb-button-primary').click();
    await dialog.locator('a[download]').waitFor({ state: 'visible', timeout: 60000 });
    const downloadText = (await dialog.locator('a[download]').innerText()).trim();
    result.steps.exportDownload = downloadText;
    check('export dialog produced downloadable .eblcfg', /\.eblcfg$/i.test(downloadText), downloadText);
    await page.screenshot({ path: path.join(OUT, 'screenshots', 'export-v7-ready.png'), fullPage: true });
    await closeDialog();

    // Tampered v7 shows integrity message (English because locale set to en)
    dialog = await openDialog(1);
    await dialog.locator('input[type="file"]').setInputFiles(FILES.tampered);
    await dialog.getByText('tampered-v7.eblcfg').waitFor({ state: 'visible', timeout: 30000 });
    await dialog.locator('input[type="password"]').fill(PASSWORD);
    await dialog.locator('.settings-dialog-actions .eb-button-primary').click();
    await dialog.locator('.settings-field-error').waitFor({ state: 'visible', timeout: 60000 });
    result.steps.tamperError = await dialog.locator('.settings-field-error').innerText();
    check('tampered v7 shows integrity error', /integrity check/i.test(result.steps.tamperError), result.steps.tamperError);
    await page.screenshot({ path: path.join(OUT, 'screenshots', 'tamper-v7-error.png'), fullPage: true });
    await closeDialog();

    // Import valid v7 via UI: password mandatory even with includeKeys unchecked; verify + import
    dialog = await openDialog(1);
    await dialog.locator('input[type="file"]').setInputFiles(FILES.valid);
    await dialog.getByText('valid-v7.eblcfg').waitFor({ state: 'visible', timeout: 30000 });
    const includeKeys = dialog.locator('.settings-checkbox input[type="checkbox"]').first();
    check('v7 includeKeys default checked', await includeKeys.isChecked());
    const pwField = dialog.locator('input[type="password"]');
    check('v7 password field visible', await pwField.isVisible());
    check('v7 password mandatory initially', await pwField.getAttribute('required') !== null);
    await includeKeys.uncheck();
    check('v7 password visible with includeKeys unchecked', await pwField.isVisible());
    check('v7 password still mandatory with includeKeys unchecked', await pwField.getAttribute('required') !== null);
    await includeKeys.check();
    await pwField.fill(PASSWORD);
    await dialog.locator('.settings-dialog-actions .eb-button-primary').click();
    await dialog.locator('.settings-dialog-content').getByText(/verified/i).waitFor({ state: 'visible', timeout: 60000 });
    result.steps.verifyV7Text = (await dialog.locator('.settings-dialog-content').innerText()).slice(0, 300);
    await page.screenshot({ path: path.join(OUT, 'screenshots', 'import-v7-verified.png'), fullPage: true });
    await dialog.locator('.settings-dialog-actions .eb-button-primary').click();
    await dialog.locator('.settings-dialog-content').getByText(/restored/i).waitFor({ state: 'visible', timeout: 60000 });
    result.steps.importV7Text = (await dialog.locator('.settings-dialog-content').innerText()).slice(0, 300);
    check('v7 import reached reboot step', /reboot|Neustart/i.test(result.steps.importV7Text), result.steps.importV7Text);
    await page.screenshot({ path: path.join(OUT, 'screenshots', 'import-v7-imported.png'), fullPage: true });

    result.expectedConsoleErrors = [];
    for (const line of state.consoleErrors) {
        if (/Error verifying configuration backup|integrity_failed/i.test(line)
            || /Failed to load resource: the server responded with a status of 400/i.test(line)) {
            result.expectedConsoleErrors.push(line);
        }
    }
    const unexpectedConsole = state.consoleErrors.filter((line) => !result.expectedConsoleErrors.includes(line));
    check('no page errors', state.pageErrors.length === 0, JSON.stringify(state.pageErrors));
    check('no CSP errors', state.cspErrors.length === 0, JSON.stringify(state.cspErrors));
    check('no asset errors', state.assetErrors.length === 0, JSON.stringify(state.assetErrors));
    check('no unexpected console errors', unexpectedConsole.length === 0, JSON.stringify(unexpectedConsole));
    const unexpectedHttp = state.httpErrors.filter((l) => !l.startsWith('400 POST /api/configbackup/verify'));
    check('only expected HTTP 400 for tampered verify', unexpectedHttp.length === 0, JSON.stringify(state.httpErrors));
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
