import { chromium } from '/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core/index.mjs';
import { writeFileSync } from 'node:fs';
const base = 'https://10.0.17.90:3443';
const out = '/var/lib/eblocker-vm/evidence/proxmox-vm-106';
const result = { startedAt: new Date().toISOString(), steps: [] };
const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox','--disable-dev-shm-usage'] });
const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'en-US', ignoreHTTPSErrors: true });
const page = await ctx.newPage();
const errs=[]; const reqs=[];
page.on('pageerror', e => errs.push('pageerror '+String(e).slice(0,160)));
page.on('console', m => { if (m.type()==='error') errs.push('console '+m.text().slice(0,160)); });
page.on('response', r => { if (/\/api\/adminconsole\/updates/.test(r.url())) reqs.push(`${new Date().toISOString()} ${r.status()} ${r.request().method()} ${new URL(r.url()).pathname}`); });
const text = async () => await page.evaluate(() => (document.querySelector('.settings-update-view') || document.querySelector('.settings-main-layout') || document.body).innerText.replace(/\s+/g,' ').trim());
try {
  await page.goto(base + '/settings/#!/home/update', { waitUntil: 'domcontentloaded', timeout: 30000 });
  await page.waitForTimeout(1500);
  const ok = page.locator('.settings-wizard-frame .settings-wizard-actions button').first();
  if (await ok.count() && await ok.isVisible().catch(()=>false)) { await ok.click(); await page.waitForTimeout(800); }
  await page.evaluate(() => { location.hash = '#!/home/update'; });
  await page.waitForTimeout(2500);
  await page.getByRole('button', { name: /CHECK NOW/i }).first().click();
  let t = '';
  for (let i=0;i<30;i++){ await page.waitForTimeout(2000); t = await text(); if (!/Checking for updates/i.test(t)) break; }
  result.afterCheckText = t.slice(0,900);
  await page.screenshot({ path: `${out}/screenshots/lists-update-available.png` });
  const updateBtn = page.getByRole('button', { name: /UPDATE NOW/i }).first();
  if (await updateBtn.count()) {
    await updateBtn.click();
    const dlg = page.locator('.settings-dialog-form'); await dlg.waitFor({ state: 'visible', timeout: 8000 });
    result.dialogText = (await dlg.innerText()).replace(/\s+/g,' ').trim().slice(0,400);
    result.steps.push('confirm-clicked ' + new Date().toISOString());
    await dlg.locator('button[type=submit]').click();
    for (let i=0;i<45;i++) {
      await page.waitForTimeout(2000);
      // if page navigated to standby or back, just poll API from node
      let st = null;
      try {
        const tok = (await (await fetch(base + '/api/adminconsole/authentication/token/ADMINCONSOLE')).json()).token;
        const r = await fetch(base + '/api/adminconsole/updates/status', { headers: { Authorization: 'Bearer ' + tok } });
        if (r.ok) st = await r.json();
      } catch {}
      if (st) {
        result.lastStatus = { updating: st.updating, updatesAvailable: st.updatesAvailable, updateablePackages: st.updateablePackages, lastUpdateAttemptFailed: st.lastUpdateAttemptFailed, progress: st.updateProgress?.slice(-2) };
        if (!st.updating && i > 0) { result.updateFinishedAt = new Date().toISOString(); break; }
      }
    }
    await page.waitForTimeout(2000);
    result.afterUrl = page.url();
    result.afterBody = (await page.locator('body').innerText().catch(()=>'' )).replace(/\s+/g,' ').trim().slice(0,500);
    await page.screenshot({ path: `${out}/screenshots/lists-update-after.png` }).catch(()=>{});
  } else { result.error = 'UPDATE NOW button not present'; }
} catch(e) { result.error = String(e).slice(0,500); }
result.requests = reqs; result.errors = errs; result.finishedAt = new Date().toISOString();
await browser.close();
writeFileSync(`${out}/ui/ui-lists-update.json`, JSON.stringify(result, null, 2));
console.log(JSON.stringify(result, null, 2));
