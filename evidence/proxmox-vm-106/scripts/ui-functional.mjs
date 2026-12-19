import { chromium } from '/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core/index.mjs';
import { writeFileSync } from 'node:fs';
const base = 'https://10.0.17.90:3443';
const out = '/var/lib/eblocker-vm/evidence/proxmox-vm-106';
const result = { base, startedAt: new Date().toISOString(), checks: [], errors: [] };
const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox','--disable-dev-shm-usage'] });
const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'en-US', ignoreHTTPSErrors: true });
const attach = (page, tag) => {
  const errs = [];
  page.on('pageerror', e => errs.push(`pageerror: ${String(e).slice(0,180)}`));
  page.on('console', m => { if (m.type() === 'error') errs.push(`console: ${m.text().slice(0,180)}`); });
  page.on('response', r => { if (r.status() >= 400) { try { const u = new URL(r.url()); if (u.origin === new URL(base).origin) errs.push(`HTTP ${r.status()} ${r.request().method()} ${u.pathname}${u.hash}`); } catch {} } });
  return errs;
};
async function adminGet(path) {
  const tokRes = await fetch(base + '/api/adminconsole/authentication/token/ADMINCONSOLE');
  const tok = (await tokRes.json()).token;
  const r = await fetch(base + path, { headers: { Authorization: 'Bearer ' + tok } });
  return { status: r.status, body: await r.json().catch(()=>null) };
}
const main = await ctx.newPage();
const mainErrs = attach(main, 'main');
await main.goto(base + '/settings/#!/home/update', { waitUntil: 'domcontentloaded', timeout: 30000 });
await main.waitForTimeout(1500);
const okBtn = main.locator('.settings-wizard-frame .settings-wizard-actions button').first();
if (await okBtn.count() && await okBtn.isVisible().catch(()=>false)) { await okBtn.click(); await main.waitForTimeout(800); }
await main.evaluate(() => { location.hash = '#!/home/update'; });
await main.waitForTimeout(2500);

async function pageText(page, sel) {
  return await page.evaluate((s) => { const el = document.querySelector(s); return (el || document.body).innerText.replace(/\s+/g,' ').trim(); }, sel);
}

// 1. Update check
try {
  const before = await pageText(main, '.settings-main-layout');
  const checkBtn = main.getByRole('button', { name: /CHECK NOW/i }).first();
  await checkBtn.waitFor({ state: 'visible', timeout: 10000 });
  const reqs = [];
  const onResp = (r) => { if (/\/api\/adminconsole\/updates\/(check|status)/.test(r.url())) reqs.push(`${r.status()} ${r.request().method()} ${new URL(r.url()).pathname}`); };
  main.on('response', onResp);
  await checkBtn.click();
  await main.waitForTimeout(5000);
  main.off('response', onResp);
  const after = await pageText(main, '.settings-main-layout');
  const api = await adminGet('/api/adminconsole/updates/status');
  await main.screenshot({ path: `${out}/screenshots/update-after-check.png` });
  const noUpdates = /no updates|up to date|up-to-date|keine updates|aktuell/i.test(after);
  result.checks.push({ name: 'ui-update-check', before: before.slice(0,500), after: after.slice(0,700), requests: reqs, noUpdatesText: noUpdates, apiUpdatesAvailable: api.body?.updatesAvailable, apiUpdateablePackages: api.body?.updateablePackages, pass: noUpdates && api.body?.updatesAvailable === false });
} catch (e) { result.errors.push('update-check: ' + String(e).slice(0,300)); }

// 2. License page
try {
  await main.evaluate(() => { location.hash = '#!/home/license'; });
  await main.waitForTimeout(2000);
  const text = await pageText(main, '.settings-main-layout');
  await main.screenshot({ path: `${out}/screenshots/license-page.png` });
  const pass = /eBlocker Family/.test(text) && /Local license active/i.test(text) && /eBlocker Family Lifetime \(Cube\)/.test(text);
  result.checks.push({ name: 'ui-license', text: text.slice(0,600), pass });
} catch (e) { result.errors.push('license: ' + String(e).slice(0,300)); }

// 3. Devices list
try {
  await main.evaluate(() => { location.hash = '#!/devices/list'; });
  await main.waitForTimeout(2200);
  const text = await pageText(main, '.settings-main-layout');
  await main.screenshot({ path: `${out}/screenshots/devices-list.png` });
  const pass = /My eBlocker/.test(text) && /10\.0\.17\.90|Proxmox|eBlocker Host/i.test(text);
  result.checks.push({ name: 'ui-devices-list', text: text.slice(0,900), pass });
} catch (e) { result.errors.push('devices: ' + String(e).slice(0,300)); }

// 4. HTTPS status page
try {
  await main.evaluate(() => { location.hash = '#!/https/status'; });
  await main.waitForTimeout(2200);
  const text = await pageText(main, '.settings-main-layout');
  await main.screenshot({ path: `${out}/screenshots/https-status.png` });
  const pass = /SSL|HTTPS/i.test(text) && /(enabled|active|activated)/i.test(text);
  result.checks.push({ name: 'ui-https-status', text: text.slice(0,700), pass });
} catch (e) { result.errors.push('https-status: ' + String(e).slice(0,300)); }

// 5. Network settings page
try {
  await main.evaluate(() => { location.hash = '#!/network/networksettings'; });
  await main.waitForTimeout(2200);
  const text = await pageText(main, '.settings-main-layout');
  await main.screenshot({ path: `${out}/screenshots/network-settings.png` });
  const pass = /10\.0\.17\.90/.test(text) && /10\.0\.17\.254/.test(text);
  result.checks.push({ name: 'ui-network-settings', text: text.slice(0,900), pass });
} catch (e) { result.errors.push('network: ' + String(e).slice(0,300)); }

// 6. Controlbar pause/resume via UI
try {
  const cb = await ctx.newPage();
  const cbErrs = attach(cb, 'controlbar');
  const pauseReqs = [];
  ctx.on('response', r => { if (/\/api\/device\/pause|\/api\/device\/pauseStatus/.test(r.url())) pauseReqs.push(`${r.status()} ${r.request().method()} ${new URL(r.url()).pathname}`); });
  await cb.goto(base + '/controlbar/', { waitUntil: 'domcontentloaded', timeout: 30000 });
  await cb.waitForTimeout(2500);
  const pauseBtn = cb.locator('button[aria-label="Pause"]').first();
  await pauseBtn.waitFor({ state: 'visible', timeout: 10000 });
  await pauseBtn.click();
  const dlg = cb.locator('.pause-confirmation-dialog');
  await dlg.waitFor({ state: 'visible', timeout: 8000 });
  const dialogText = (await dlg.innerText()).replace(/\s+/g,' ').trim();
  await cb.screenshot({ path: `${out}/screenshots/controlbar-pause-dialog.png` });
  const popupPromise = ctx.waitForEvent('page', { timeout: 10000 }).catch(() => null);
  await dlg.locator('a.controlbar-link').click();
  const popup = await popupPromise;
  if (!popup) throw new Error('no dashboard pause popup opened');
  const popupErrs = attach(popup, 'pause-popup');
  await popup.waitForLoadState('domcontentloaded', { timeout: 15000 }).catch(()=>{});
  await popup.waitForTimeout(4000);
  const popupUrl = popup.url();
  const popupText = (await popup.locator('body').innerText()).replace(/\s+/g,' ').trim();
  await popup.screenshot({ path: `${out}/screenshots/dashboard-paused.png` });
  const devPaused = await adminGet('/api/adminconsole/devices');
  const minePaused = devPaused.body?.find?.(d => (d.ipAddresses || []).includes('10.0.17.83'));
  const pausedState = minePaused ? minePaused.paused : null;
  // click STOP button
  const stopBtn = popup.getByRole('button', { name: /^STOP$/i }).first();
  let stopped = false, stopErr = null;
  try {
    await stopBtn.waitFor({ state: 'visible', timeout: 8000 });
    await stopBtn.click();
    await popup.waitForTimeout(2500);
    stopped = true;
  } catch (e) { stopErr = String(e).slice(0,200); }
  const devAfter = await adminGet('/api/adminconsole/devices');
  const mineAfter = devAfter.body?.find?.(d => (d.ipAddresses || []).includes('10.0.17.83'));
  const pausedAfter = mineAfter ? mineAfter.paused : null;
  await popup.screenshot({ path: `${out}/screenshots/dashboard-after-stop.png` }).catch(()=>{});
  result.checks.push({ name: 'ui-controlbar-pause', dialogText: dialogText.slice(0,300), pauseReqs, popupUrl, popupText: popupText.slice(0,500), pausedAfterPause: pausedState, stopped, stopErr, pausedAfterStop: pausedAfter, controlbarErrors: cbErrs, popupErrors: popupErrs, pass: pausedState === true && stopped && pausedAfter === false });
  await popup.close(); await cb.close();
} catch (e) { result.errors.push('controlbar-pause: ' + String(e).slice(0,400)); }

result.mainErrors = mainErrs;
result.finishedAt = new Date().toISOString();
writeFileSync(`${out}/ui/ui-functional-results.json`, JSON.stringify(result, null, 2));
console.log(JSON.stringify(result, null, 2).slice(0, 6000));
await browser.close();
