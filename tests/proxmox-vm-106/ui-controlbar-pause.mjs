import { chromium } from '/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core/index.mjs';
import { writeFileSync } from 'node:fs';
const base = 'https://10.0.17.90:3443';
const out = '/var/lib/eblocker-vm/evidence/proxmox-vm-106';
const result = { name: 'ui-controlbar-pause', checks: {}, errors: [] };
async function adminToken() { return (await (await fetch(base + '/api/adminconsole/authentication/token/ADMINCONSOLE')).json()).token; }
async function adminDevices() {
  const tok = await adminToken();
  const r = await fetch(base + '/api/adminconsole/devices', { headers: { Authorization: 'Bearer ' + tok } });
  return await r.json();
}
async function adminPutDevice(device) {
  const tok = await adminToken();
  const r = await fetch(base + '/api/adminconsole/devices/' + device.id, { method: 'PUT', headers: { Authorization: 'Bearer ' + tok, 'Content-Type': 'application/json' }, body: JSON.stringify(device) });
  return r.status;
}
const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox','--disable-dev-shm-usage'] });
const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'en-US', ignoreHTTPSErrors: true });
const errs = [];
const attach = (p, tag) => { p.on('pageerror', e => errs.push(`${tag} pageerror ${String(e).slice(0,150)}`)); p.on('console', m => { if (m.type()==='error') errs.push(`${tag} console ${m.text().slice(0,150)}`); }); p.on('response', r => { if (r.status() >= 400) { try { const u = new URL(r.url()); if (u.origin === new URL(base).origin) errs.push(`${tag} HTTP ${r.status()} ${u.pathname}`); } catch {} } }); };
let before = (await adminDevices()).find(d => (d.ipAddresses || []).includes('10.0.17.83'));
result.checks.before = { paused: before?.paused, enabled: before?.enabled, showPauseDialog: before?.showPauseDialog };
// ensure clean preconditions
if (before.paused) {
  const tok = await adminToken();
  await fetch(base + '/api/adminconsole/device/pause', { method: 'PUT', headers: { Authorization: 'Bearer ' + tok, 'deviceId:': before.id, 'deviceId': before.id, 'Content-Type': 'application/json' }, body: JSON.stringify({ pausing: 0 }) });
  await new Promise(r => setTimeout(r, 1500));
  before = (await adminDevices()).find(d => (d.ipAddresses || []).includes('10.0.17.83'));
}
if (!before.enabled || !before.showPauseDialog) {
  before.enabled = true; before.showPauseDialog = true; before.showPauseDialogDoNotShowAgain = false;
  await adminPutDevice(before);
  before = (await adminDevices()).find(d => (d.ipAddresses || []).includes('10.0.17.83'));
}
result.checks.precondition = { paused: before?.paused, enabled: before?.enabled, showPauseDialog: before?.showPauseDialog };
try {
  const cb = await ctx.newPage(); attach(cb, 'controlbar');
  const pauseReqs = [];
  ctx.on('response', r => { if (/\/api\/device\/pause/.test(r.url())) pauseReqs.push(`${r.status()} ${r.request().method()} ${new URL(r.url()).pathname}`); });
  await cb.goto(base + '/controlbar/', { waitUntil: 'domcontentloaded', timeout: 30000 });
  await cb.waitForTimeout(2500);
  await cb.locator('button[aria-label="Pause"]').first().click();
  const dlg = cb.locator('.pause-confirmation-dialog'); await dlg.waitFor({ state: 'visible', timeout: 8000 });
  result.checks.dialogText = (await dlg.innerText()).replace(/\s+/g,' ').trim();
  const checkbox = dlg.locator('.pause-confirmation-checkbox input[type=checkbox]');
  result.checks.doNotShowAgainInitially = await checkbox.isChecked().catch(()=>null);
  if (result.checks.doNotShowAgainInitially) await checkbox.uncheck();
  await cb.screenshot({ path: `${out}/screenshots/controlbar-pause-dialog.png` });
  const popupPromise = ctx.waitForEvent('page', { timeout: 10000 });
  await dlg.locator('a.controlbar-link').click();
  const popup = await popupPromise; attach(popup, 'dashboard');
  await popup.waitForLoadState('domcontentloaded', { timeout: 15000 }).catch(()=>{});
  await popup.waitForTimeout(2500);
  const welcome = popup.locator('.welcome-dialog');
  if (await welcome.count() && await welcome.first().isVisible().catch(()=>false)) {
    result.checks.welcomeDialog = (await welcome.innerText()).replace(/\s+/g,' ').slice(0,200);
    await welcome.locator('.welcome-actions button').first().click();
    await welcome.first().waitFor({ state: 'detached', timeout: 8000 }).catch(()=>{});
    await popup.waitForTimeout(1200);
  }
  await popup.waitForTimeout(1500);
  result.checks.popupUrl = popup.url();
  const paused = (await adminDevices()).find(d => (d.ipAddresses || []).includes('10.0.17.83'));
  result.checks.afterPause = { paused: paused?.paused, enabled: paused?.enabled };
  result.checks.pausedText = (await popup.locator('body').innerText()).replace(/\s+/g,' ').trim().slice(0, 450);
  await popup.screenshot({ path: `${out}/screenshots/dashboard-paused.png` });
  const stopBtn = popup.getByRole('button', { name: /STOP PAUSE/i }).first();
  await stopBtn.waitFor({ state: 'visible', timeout: 8000 });
  await stopBtn.click();
  await popup.waitForTimeout(3000);
  const after = (await adminDevices()).find(d => (d.ipAddresses || []).includes('10.0.17.83'));
  result.checks.afterStop = { paused: after?.paused, enabled: after?.enabled };
  result.checks.afterText = (await popup.locator('body').innerText()).replace(/\s+/g,' ').trim().slice(0, 450);
  await popup.screenshot({ path: `${out}/screenshots/dashboard-after-stop.png` });
  result.checks.pauseReqs = pauseReqs;
  result.checks.pass = result.checks.precondition.paused === false && result.checks.precondition.enabled === true && result.checks.precondition.showPauseDialog === true && result.checks.afterPause.paused === true && result.checks.afterPause.enabled === false && result.checks.afterStop.paused === false && result.checks.afterStop.enabled === true && errs.length === 0;
} catch (e) { result.errors.push(String(e).slice(0,400)); result.checks.pass = false; }
result.errorsAll = errs;
await browser.close();
writeFileSync(`${out}/ui/ui-controlbar-pause.json`, JSON.stringify(result, null, 2));
console.log(JSON.stringify(result, null, 2));
