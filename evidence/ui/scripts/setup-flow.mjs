#!/usr/bin/env node
/*
 * First-run verification after factory reset:
 *  - /setup/ desktop + mobile visual state and embedded controlbar iframe
 *  - /settings/ activation wizard (welcome -> language -> TOS/offline fallback
 *    -> timezone -> device name -> finish -> admin) in German
 */
import { createRequire } from 'node:module';
import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const require = createRequire('/tmp/opencode/eblocker/eblocker-ui/package.json');
const { chromium, request } = require('playwright-core');
const BASE = process.env.CHECK_HTTP_BASE || 'http://127.0.0.1:13200';
const XFF = process.env.CHECK_XFF || '10.0.2.50';
const OUT = process.env.CHECK_OUT || '/var/lib/eblocker-vm/evidence/ui';
const CHROME = process.env.CHECK_CHROMIUM || '/root/.local/bin/chrome-no-sandbox';
const DIR = join(OUT, 'screenshots', 'setup');
mkdirSync(DIR, { recursive: true });

function norm(v) { return String(v || '').replace(/\s+/g, ' ').trim(); }

async function api(apiCtx, path, token) {
    const r = await apiCtx.get(path, { headers: token ? { Authorization: `Bearer ${token}` } : {} });
    const text = await r.text();
    let body; try { body = text ? JSON.parse(text) : undefined; } catch { body = text; }
    return { status: r.status(), body };
}
async function adminToken(apiCtx) {
    const r = await apiCtx.get('/api/adminconsole/authentication/token/ADMINCONSOLE');
    const body = await r.json();
    return body.token;
}
async function stateSnapshot(apiCtx) {
    const token = await adminToken(apiCtx);
    return {
        setupInfo: (await api(apiCtx, '/api/adminconsole/setup/info', token)).body,
        registration: (await api(apiCtx, '/api/adminconsole/registration', token)).body,
        settings: (await api(apiCtx, '/api/settings', token)).body,
        devices: (await api(apiCtx, '/api/adminconsole/devices', token)).body
    };
}

function observe(page) {
    const s = { consoleErrors: [], consoleWarnings: [], pageErrors: [], badResponses: [], failedRequests: [], cspViolations: [] };
    page.on('console', (m) => {
        const item = { text: m.text(), url: m.location().url || '' };
        if (m.type() === 'error') {
            s.consoleErrors.push(item);
            if (/content security policy|refused to/i.test(item.text)) s.cspViolations.push(item.text);
        } else if (m.type() === 'warning') {
            s.consoleWarnings.push(item);
        }
    });
    page.on('pageerror', (e) => s.pageErrors.push(e.message));
    page.on('response', (r) => { if (r.status() >= 400) s.badResponses.push({ status: r.status(), url: r.url() }); });
    page.on('requestfailed', (r) => s.failedRequests.push({ url: r.url(), failure: r.failure()?.errorText || 'failed' }));
    return s;
}

async function newContext(browser, viewport) {
    const context = await browser.newContext({ viewport, locale: 'de-DE', ignoreHTTPSErrors: true });
    await context.route('**/*', async (route) => {
        let add = false;
        try { add = new URL(route.request().url()).origin === new URL(BASE).origin; } catch { add = false; }
        if (add) await route.continue({ headers: { ...route.request().headers(), 'x-forwarded-for': XFF } });
        else await route.continue();
    });
    return context;
}

async function pageMetrics(page) {
    return await page.evaluate(() => {
        const doc = document.documentElement;
        const clipped = [];
        const broken = [];
        const iframes = Array.from(document.querySelectorAll('iframe')).map((f) => ({ id: f.id || null, src: f.getAttribute('src'), title: f.getAttribute('title') }));
        for (const el of document.querySelectorAll('body *')) {
            const st = getComputedStyle(el);
            if (st.display === 'none' || st.visibility === 'hidden') continue;
            const r = el.getBoundingClientRect();
            if (r.width <= 1 || r.height <= 1) continue;
            if (el.scrollWidth > el.clientWidth + 2 && el.clientWidth > 0 && (/(hidden|clip)/.test(st.overflowX) || st.textOverflow === 'ellipsis' || st.whiteSpace === 'nowrap') && (el.innerText || '').trim()) {
                clipped.push({ tag: el.tagName.toLowerCase(), className: String(el.className || ''), clientWidth: el.clientWidth, scrollWidth: el.scrollWidth, text: (el.innerText || '').trim().slice(0, 80) });
            }
            if (el.tagName === 'IMG' && el.complete && el.naturalWidth === 0 && el.getAttribute('src')) broken.push(el.getAttribute('src'));
        }
        return {
            viewport: { width: innerWidth, height: innerHeight },
            scrollWidth: doc.scrollWidth,
            scrollHeight: doc.scrollHeight,
            horizontalOverflow: doc.scrollWidth > innerWidth + 1,
            clipped, brokenImages: broken, iframes
        };
    });
}

async function waitWizardFrame(page, timeout = 15000) {
    await page.waitForFunction(() => Boolean(document.querySelector('.settings-highlight-list') || document.querySelector('.settings-wizard-frame') || document.querySelector('.settings-main-layout') || document.querySelector('.settings-status-card')), { timeout }).catch(() => undefined);
    await page.waitForTimeout(500);
    if (await page.locator('.settings-highlight-list').count()) {
        await page.locator('.settings-wizard-frame .settings-wizard-actions button').first().click();
        await page.locator('.settings-highlight-list').waitFor({ state: 'detached', timeout: 8000 }).catch(() => undefined);
    }
    await page.locator('.settings-wizard-frame, .settings-main-layout').first().waitFor({ state: 'visible', timeout });
    await page.waitForTimeout(500);
}

async function clickPrimary(page) {
    const buttons = page.locator('.settings-wizard-panel .settings-wizard-actions .eb-button-primary, .settings-wizard-panel > .settings-wizard-actions .eb-button-primary');
    const visible = buttons.filter({ hasText: /.+/ });
    const count = await visible.count();
    if (!count) throw new Error('no primary wizard button found');
    const button = visible.nth(count - 1);
    const disabled = await button.isDisabled().catch(() => false);
    if (disabled) throw new Error('primary wizard button is disabled');
    await button.click();
    await page.waitForTimeout(500);
}

async function main() {
    mkdirSync(join(OUT, 'json'), { recursive: true });
    const apiCtx = await request.newContext({ baseURL: BASE, ignoreHTTPSErrors: true, extraHTTPHeaders: { 'X-Forwarded-For': XFF } });
    const results = { startedAt: new Date().toISOString(), base: BASE, screenshots: {}, steps: {}, consoleByContext: {} };

    // 1) /setup/ desktop + mobile and embedded controlbar iframe.
    {
        const context = await newContext(browserGlobal, { width: 1280, height: 900 });
        const page = await context.newPage();
        const obs = observe(page);
        const info = { screenshots: {}, checks: [] };
        try {
            await page.goto(`${BASE}/setup/`, { waitUntil: 'domcontentloaded', timeout: 20000 });
            await page.locator('.setup-main').waitFor({ state: 'visible', timeout: 15000 });
            await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
            await page.waitForTimeout(700);
            info.text = norm(await page.locator('.setup-main').innerText());
            info.metrics = await pageMetrics(page);
            info.licenseRowText = norm(await page.locator('.setup-status-component-license').innerText().catch(() => ''));
            info.screenshots.step0 = join(DIR, 'setup-first-run-desktop.png');
            await page.screenshot({ path: info.screenshots.step0 });
            info.checks.push({ name: 'setup-first-run-rendered', passed: /eBlocker ist online|eBlocker is online|Willkommen|Welcome/.test(info.text), details: info.text.slice(0, 220) });
            info.checks.push({ name: 'setup-no-horizontal-overflow', passed: !info.metrics.horizontalOverflow, details: info.metrics.viewport });
            info.checks.push({ name: 'setup-license-row-shows-activation', passed: /Aktivieren|Activate|Lizenz|license/i.test(info.licenseRowText) && /Aktivieren|Activate|NEW|nicht aktiviert/i.test(info.licenseRowText), details: info.licenseRowText });

            // Embedded controlbar iframe toggling in /setup/.
            const toggle = page.locator('.setup-icon-button:visible').first();
            await toggle.click();
            await page.locator('#iframe-for-controlbar').waitFor({ state: 'attached', timeout: 8000 });
            await page.waitForTimeout(1200);
            info.iframeSrc = await page.locator('#iframe-for-controlbar').getAttribute('src');
            let frame = null;
            for (let i = 0; i < 30 && !frame; i++) { frame = page.frames().find((f) => f.url().includes('/controlbar/')); if (!frame) await page.waitForTimeout(150); }
            info.frameUrl = frame ? frame.url() : null;
            if (frame) {
                await frame.locator('.eblocker-controlbar').waitFor({ state: 'visible', timeout: 10000 }).catch(() => undefined);
                await frame.locator('.controlbar[role="toolbar"]').waitFor({ state: 'visible', timeout: 10000 }).catch(() => undefined);
                await page.waitForTimeout(700);
                info.frameText = norm(await frame.locator('body').innerText()).slice(0, 500);
            }
            info.screenshots.controlbarOpen = join(DIR, 'setup-controlbar-open.png');
            await page.screenshot({ path: info.screenshots.controlbarOpen });
            info.checks.push({ name: 'setup-controlbar-iframe-opens', passed: Boolean(frame && await frame.locator('.controlbar[role="toolbar"]').count() > 0), details: { iframeSrc: info.iframeSrc, frameUrl: info.frameUrl, frameText: info.frameText } });
            if (frame && await frame.locator('.controlbar-eblocker-icon-right').count()) {
                await frame.locator('.controlbar-eblocker-icon-right').click();
                await page.locator('#iframe-for-controlbar').waitFor({ state: 'detached', timeout: 6000 }).catch(() => undefined);
                await page.waitForTimeout(400);
                const detached = await page.locator('#iframe-for-controlbar').count() === 0;
                info.checks.push({ name: 'setup-controlbar-close-postmessage-closes-iframe', passed: detached, details: { detached } });
                info.screenshots.controlbarClosed = join(DIR, 'setup-controlbar-closed.png');
                await page.screenshot({ path: info.screenshots.controlbarClosed });
            } else {
                info.checks.push({ name: 'setup-controlbar-close-postmessage-closes-iframe', passed: false, details: 'close button not found inside iframe' });
            }
        } catch (error) {
            info.error = error instanceof Error ? error.stack || error.message : String(error);
            await page.screenshot({ path: join(DIR, 'setup-first-run-error.png') }).catch(() => undefined);
        } finally {
            info.console = obs;
            await context.close();
        }
        results.setupDesktop = info;
    }
    {
        const context = await newContext(browserGlobal, { width: 390, height: 844 });
        const page = await context.newPage();
        const obs = observe(page);
        const info = { screenshots: {}, checks: [] };
        try {
            await page.goto(`${BASE}/setup/`, { waitUntil: 'domcontentloaded', timeout: 20000 });
            await page.locator('.setup-main').waitFor({ state: 'visible', timeout: 15000 });
            await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
            await page.waitForTimeout(600);
            info.text = norm(await page.locator('.setup-main').innerText());
            info.metrics = await pageMetrics(page);
            info.screenshots.mobile = join(DIR, 'setup-first-run-mobile.png');
            await page.screenshot({ path: info.screenshots.mobile });
            info.checks.push({ name: 'setup-mobile-no-overflow', passed: !info.metrics.horizontalOverflow, details: info.metrics.viewport });
        } catch (error) {
            info.error = error instanceof Error ? error.stack || error.message : String(error);
        } finally {
            info.console = obs;
            await context.close();
        }
        results.setupMobile = info;
    }

    // 2) Activation wizard on desktop.
    {
        const context = await newContext(browserGlobal, { width: 1280, height: 900 });
        const page = await context.newPage();
        const obs = observe(page);
        const w = { screenshots: {}, checks: [], steps: {} };
        try {
            w.stateBefore = await stateSnapshot(apiCtx);
            await page.goto(`${BASE}/settings/`, { waitUntil: 'domcontentloaded', timeout: 20000 });
            await waitWizardFrame(page);
            await page.waitForTimeout(800);
            w.steps.start = { url: await page.evaluate(() => location.href), title: await page.title(), text: norm(await page.locator('body').innerText()).slice(0, 900) };
            w.screenshots.step0 = join(DIR, 'wizard-01-welcome.png');
            await page.screenshot({ path: w.screenshots.step0 });

            // Select German in the wizard language chooser.
            const german = page.locator('.settings-language-option').filter({ hasText: /Deutsch/ }).first();
            if (await german.count()) {
                await german.click();
                await page.waitForTimeout(900);
            }
            w.steps.language = { text: norm(await page.locator('.settings-wizard-frame').innerText()).slice(0, 600), clickedGerman: await german.count() > 0 };
            w.screenshots.step0de = join(DIR, 'wizard-02-welcome-german.png');
            await page.screenshot({ path: w.screenshots.step0de });

            // Continue to TOS step.
            await clickPrimary(page);
            await page.locator('.setup-eula-container').waitFor({ state: 'visible', timeout: 10000 });
            await page.waitForFunction(() => {
                const container = document.querySelector('.setup-eula-container');
                if (!container) return false;
                return !container.querySelector('.eb-spinner') || container.querySelector('.settings-field-error');
            }, { timeout: 15000 }).catch(() => undefined);
            await page.waitForTimeout(500);
            w.steps.tos = {
                text: norm(await page.locator('.settings-wizard-tab-body').innerText()).slice(0, 1200),
                checkboxes: await page.locator('.settings-checkbox').allInnerTexts(),
                primaryDisabled: await page.locator('.settings-wizard-actions .eb-button-primary').last().isDisabled().catch(() => null)
            };
            w.screenshots.step1 = join(DIR, 'wizard-03-tos-offline.png');
            await page.screenshot({ path: w.screenshots.step1 });
            const fallbackBox = page.locator('.settings-checkbox').filter({ hasText: /Ohne Aktivierung fortfahren|without activation/i }).first();
            if (await fallbackBox.count()) {
                await fallbackBox.locator('input[type="checkbox"]').check();
                await page.waitForTimeout(400);
                w.steps.tosOfflineChecked = {
                    text: norm(await page.locator('.settings-wizard-tab-body').innerText()).slice(0, 800),
                    primaryDisabled: await page.locator('.settings-wizard-actions .eb-button-primary').last().isDisabled().catch(() => null)
                };
                w.screenshots.step1checked = join(DIR, 'wizard-04-tos-offline-checked.png');
                await page.screenshot({ path: w.screenshots.step1checked });
            } else {
                // Normal path: check the EULA agreement instead.
                const agree = page.locator('.settings-checkbox input[type="checkbox"]').first();
                await agree.check();
                await page.waitForTimeout(400);
            }
            await clickPrimary(page);

            // Step 2: timezone.
            await page.locator('select.settings-select').first().waitFor({ state: 'visible', timeout: 10000 });
            await page.waitForFunction(() => document.querySelectorAll('select.settings-select')[0]?.options.length > 1, { timeout: 8000 }).catch(() => undefined);
            await page.waitForTimeout(500);
            const selects = page.locator('select.settings-select');
            w.steps.timezone = {
                text: norm(await page.locator('.settings-wizard-tab-body').innerText()).slice(0, 700),
                values: await selects.evaluateAll((els) => els.map((el) => el.value)),
                options: await selects.evaluateAll((els) => els.map((el) => el.options.length)),
                primaryDisabled: await page.locator('.settings-wizard-actions .eb-button-primary').last().isDisabled().catch(() => null)
            };
            w.screenshots.step2 = join(DIR, 'wizard-05-timezone.png');
            await page.screenshot({ path: w.screenshots.step2 });
            if (await page.locator('.settings-wizard-tab-body button[type="submit"]').count() && /SET TIMEZONE|ZEITZONE SETZEN/i.test(await page.locator('.settings-wizard-tab-body button[type="submit"]').innerText())) {
                await page.locator('.settings-wizard-tab-body button[type="submit"]').click();
                await page.waitForTimeout(600);
            }
            if (await page.locator('.settings-wizard-actions .eb-button-primary').last().isDisabled().catch(() => false)) {
                await selects.nth(0).selectOption('Europe');
                await page.waitForTimeout(500);
                await selects.nth(1).selectOption('Berlin').catch(() => undefined);
                await page.waitForTimeout(500);
            }
            await clickPrimary(page);

            // Step 3: device name.
            await page.locator('.settings-wizard-tab-body input.settings-input[type="text"]').waitFor({ state: 'visible', timeout: 10000 });
            await page.waitForTimeout(400);
            w.steps.device = { text: norm(await page.locator('.settings-wizard-tab-body').innerText()).slice(0, 700) };
            w.screenshots.step3 = join(DIR, 'wizard-06-device.png');
            await page.screenshot({ path: w.screenshots.step3 });
            const nameInput = page.locator('.settings-wizard-tab-body input.settings-input[type="text"]').first();
            await nameInput.fill('eBlocker Browser Lab');
            w.screenshots.step3filled = join(DIR, 'wizard-07-device-filled.png');
            await page.screenshot({ path: w.screenshots.step3filled });
            await clickPrimary(page);

            // Fallback path submits registration here; normal path would show
            // step 4 (auto-enable) and step 5 (license key).
            await page.waitForTimeout(1500);
            for (let i = 0; i < 15; i++) {
                const body = norm(await page.locator('body').innerText());
                if (/Automatische Aktivierung neuer Geräte/.test(body) || /Lizenzschlüssel/.test(body) || /Vielen Dank|Los geht|Registrierung|Aktivierung erfolgreich|fertig|Starte|eBlocker jetzt/i.test(body) || /activationfinish|main/i.test(await page.evaluate(() => location.hash))) break;
                await page.waitForTimeout(400);
            }
            w.steps.afterDeviceSubmit = {
                url: await page.evaluate(() => location.href),
                hash: await page.evaluate(() => location.hash),
                text: norm(await page.locator('body').innerText()).slice(0, 1400),
                wizardText: norm(await page.locator('.settings-wizard-frame').innerText().catch(() => '')).slice(0, 1200),
                errorText: await page.locator('.settings-field-error, [role="alert"]').allInnerTexts().catch(() => [])
            };
            w.screenshots.afterRegister = join(DIR, 'wizard-08-after-register.png');
            await page.screenshot({ path: w.screenshots.afterRegister });

            // If the normal path reached the auto-enable step, continue through it.
            const bodyNow = norm(await page.locator('body').innerText());
            if (/Automatische Aktivierung neuer Geräte/.test(bodyNow)) {
                await clickPrimary(page);
                await page.waitForTimeout(700);
                w.screenshots.autoEnable = join(DIR, 'wizard-07b-auto-enable.png');
                await page.screenshot({ path: w.screenshots.autoEnable });
                await clickPrimary(page); // to license step
                await page.waitForTimeout(700);
                w.steps.licenseStep = { text: norm(await page.locator('.settings-wizard-tab-body').innerText()).slice(0, 700) };
                w.screenshots.licenseStep = join(DIR, 'wizard-07c-license-step.png');
                await page.screenshot({ path: w.screenshots.licenseStep });
                await clickPrimary(page); // submit license
                await page.waitForTimeout(1800);
                w.steps.licenseSubmit = { url: await page.evaluate(() => location.href), text: norm(await page.locator('body').innerText()).slice(0, 1000), errors: await page.locator('.settings-field-error, [role="alert"]').allInnerTexts().catch(() => []) };
                w.screenshots.licenseSubmit = join(DIR, 'wizard-07d-license-submit.png');
                await page.screenshot({ path: w.screenshots.licenseSubmit });
            }

            // State after registration attempt.
            w.stateAfterSubmit = await stateSnapshot(apiCtx);

            // Activation finish wizard: advance through its steps if present.
            const finishText = norm(await page.locator('body').innerText());
            if (/Aktivierung erfolgreich|Registrierung erfolgreich|Vielen Dank|Geschafft|fertig|Starte|eBlocker jetzt|Update/i.test(finishText) && await page.locator('.settings-wizard-frame').count()) {
                await page.waitForTimeout(1000);
                w.steps.finish0 = { url: await page.evaluate(() => location.href), text: norm(await page.locator('.settings-wizard-frame').innerText()).slice(0, 900) };
                // Click primary through the finish steps (continue, then wait for update check, then start).
                for (let step = 0; step < 3; step++) {
                    const primary = page.locator('.settings-wizard-frame .settings-wizard-actions .eb-button-primary').last();
                    if (!(await primary.count()) || !(await primary.isVisible().catch(() => false))) break;
                    const label = norm(await primary.innerText());
                    await primary.click();
                    await page.waitForTimeout(900);
                    if (/Weiter|Continue/i.test(label)) {
                        // Update check may spin/poll for some seconds.
                        await page.waitForFunction(() => !document.querySelector('.settings-checking-updates') || document.querySelector('.settings-wizard-frame .eb-button-primary'), { timeout: 12000 }).catch(() => undefined);
                        await page.waitForTimeout(1000);
                    }
                    w.steps[`finishAfterClick${step}`] = { label, url: await page.evaluate(() => location.href), text: norm(await page.locator('body').innerText()).slice(0, 900) };
                    w.screenshots[`finishAfterClick${step}`] = join(DIR, `wizard-09-finish-step-${step}.png`);
                    await page.screenshot({ path: w.screenshots[`finishAfterClick${step}`] });
                    if (await page.locator('.settings-main-layout').count()) break;
                }
            }
            await page.waitForTimeout(800);
            w.steps.end = {
                url: await page.evaluate(() => location.href),
                title: await page.title(),
                text: norm(await page.locator('body').innerText()).slice(0, 1400),
                hasMainLayout: await page.locator('.settings-main-layout').count() > 0,
                hasWizard: await page.locator('.settings-wizard-frame').count() > 0
            };
            w.screenshots.end = join(DIR, 'wizard-10-end.png');
            await page.screenshot({ path: w.screenshots.end });
            w.stateEnd = await stateSnapshot(apiCtx);
            w.checks.push({ name: 'activation-wizard-reached', passed: /Aktivierungsassistent|Activation Assistant/i.test(w.steps.start.text + w.steps.start.title), details: w.steps.start.title });
            w.checks.push({ name: 'offline-fallback-option-visible', passed: Array.isArray(w.steps.tos?.checkboxes) && w.steps.tos.checkboxes.some((t) => /Ohne Aktivierung fortfahren/.test(t)), details: w.steps.tos?.checkboxes });
            w.checks.push({ name: 'setup-required-cleared-after-wizard', passed: w.stateEnd.setupInfo?.setupRequired === false, details: w.stateEnd.setupInfo });
            w.checks.push({ name: 'fallback-license-active-after-wizard', passed: w.stateEnd.registration?.productInfo?.productId === 'FAMLFT', details: { registrationState: w.stateEnd.registration?.registrationState, productInfo: w.stateEnd.registration?.productInfo, deviceName: w.stateEnd.registration?.deviceName } });
        } catch (error) {
            w.error = error instanceof Error ? error.stack || error.message : String(error);
            await page.screenshot({ path: join(DIR, 'wizard-error.png') }).catch(() => undefined);
        } finally {
            w.console = obs;
            await context.close();
        }
        results.wizard = w;
    }

    results.finishedAt = new Date().toISOString();
    await apiCtx.dispose().catch(() => undefined);
    writeFileSync(join(OUT, 'json', 'setup-flow.json'), JSON.stringify(results, null, 2));
    console.log('[setup] wrote setup-flow.json');
    if (results.wizard.error) console.log('[setup] wizard error:', results.wizard.error);
    const fails = [];
    for (const section of ['setupDesktop', 'setupMobile', 'wizard']) {
        for (const c of results[section]?.checks || []) if (!c.passed) fails.push(`${section}:${c.name}`);
    }
    console.log('[setup] failed checks:', JSON.stringify(fails));
    if (fails.length || results.wizard.error) process.exitCode = 2;
}

const browserGlobal = await chromium.launch({
    executablePath: CHROME,
    headless: true,
    args: ['--no-sandbox', '--disable-setuid-sandbox', '--disable-dev-shm-usage']
});
try {
    await main();
} finally {
    await browserGlobal.close().catch(() => undefined);
}
