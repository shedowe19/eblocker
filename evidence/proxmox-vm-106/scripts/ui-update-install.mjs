import { chromium } from '/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core/index.mjs';
import { writeFileSync } from 'node:fs';
const base = 'https://10.0.17.90:3443';
const out = '/var/lib/eblocker-vm/evidence/proxmox-vm-106';
const result = { startedAt: new Date().toISOString(), clicks: {} };
const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox','--disable-dev-shm-usage'] });
const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'en-US', ignoreHTTPSErrors: true });
const page = await ctx.newPage();
const errs = []; const reqs = [];
page.on('pageerror', e => errs.push('pageerror ' + String(e).slice(0,160)));
page.on('console', m => { if (m.type()==='error') errs.push('console ' + m.text().slice(0,160)); });
page.on('response', r => { if (/\/api\/adminconsole\/updates/.test(r.url())) reqs.push(`${new Date().toISOString()} ${r.status()} ${r.request().method()} ${new URL(r.url()).pathname}`); });
try {
  await page.goto(base + '/settings/#!/home/update', { waitUntil: 'domcontentloaded', timeout: 30000 });
  await page.waitForTimeout(1500);
  const ok = page.locator('.settings-wizard-frame .settings-wizard-actions button').first();
  if (await ok.count() && await ok.isVisible().catch(()=>false)) { await ok.click(); await page.waitForTimeout(800); }
  await page.evaluate(() => { location.hash = '#!/home/update'; });
  await page.waitForTimeout(2500);
  let text = await page.locator('.settings-main-layout').innerText();
  if (!/UPDATE NOW/i.test(text)) {
    await page.getByRole('button', { name: /CHECK NOW/i }).first().click();
    await page.waitForTimeout(5000);
    text = await page.locator('.settings-main-layout').innerText();
  }
  const updateBtn = page.getByRole('button', { name: /UPDATE NOW/i }).first();
  await updateBtn.waitFor({ state: 'visible', timeout: 10000 });
  await updateBtn.click();
  const dlg = page.locator('.settings-dialog-form');
  await dlg.waitFor({ state: 'visible', timeout: 8000 });
  result.dialogText = (await dlg.innerText()).replace(/\s+/g,' ').trim();
  await page.screenshot({ path: `${out}/screenshots/update-confirm-dialog.png` });
  result.clicks.confirmAt = new Date().toISOString();
  await dlg.locator('button[type=submit]').click();
  await page.waitForTimeout(12000).catch(()=>{});
  result.afterUrl = page.url();
  result.afterText = (await page.locator('body').innerText().catch(()=>'' )).replace(/\s+/g,' ').trim().slice(0,500);
  await page.screenshot({ path: `${out}/screenshots/update-in-progress.png` }).catch(()=>{});
} catch (e) { result.error = String(e).slice(0,400); }
result.requests = reqs; result.errors = errs; result.finishedAt = new Date().toISOString();
writeFileSync(`${out}/ui/ui-update-install.json`, JSON.stringify(result, null, 2));
console.log(JSON.stringify(result, null, 2));
await browser.close();
