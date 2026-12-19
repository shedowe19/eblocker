import { chromium } from '/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core/index.mjs';
import { writeFileSync } from 'node:fs';
const base = 'https://10.0.17.90:3443';
const out = '/var/lib/eblocker-vm/evidence/proxmox-vm-106';
const result = { name: 'ui-update-check-final', startedAt: new Date().toISOString() };
const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox','--disable-dev-shm-usage'] });
const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'en-US', ignoreHTTPSErrors: true });
const page = await ctx.newPage();
const errs = []; const reqs = [];
page.on('pageerror', e => errs.push('pageerror ' + String(e).slice(0,160)));
page.on('console', m => { if (m.type()==='error') errs.push('console ' + m.text().slice(0,160)); });
page.on('response', r => { if (/\/api\/adminconsole\/updates/.test(r.url())) reqs.push(`${r.status()} ${r.request().method()} ${new URL(r.url()).pathname}`); });
try {
  await page.goto(base + '/settings/#!/home/update', { waitUntil: 'domcontentloaded', timeout: 30000 });
  await page.waitForTimeout(1500);
  const ok = page.locator('.settings-wizard-frame .settings-wizard-actions button').first();
  if (await ok.count() && await ok.isVisible().catch(()=>false)) { await ok.click(); await page.waitForTimeout(800); }
  await page.evaluate(() => { location.hash = '#!/home/update'; });
  await page.waitForTimeout(2500);
  await page.getByRole('button', { name: /CHECK NOW/i }).first().click();
  let text = '';
  for (let i = 0; i < 30; i++) {
    await page.waitForTimeout(2000);
    text = await page.evaluate(() => (document.querySelector('.settings-update-view') || document.querySelector('.settings-main-layout') || document.body).innerText.replace(/\s+/g,' ').trim());
    if (!/Checking for updates/i.test(text)) break;
  }
  result.elapsedCheck = (reqs.length);
  result.text = text.slice(0,1200);
  await page.screenshot({ path: `${out}/screenshots/update-no-updates.png` });
  result.requests = reqs; result.errors = errs;
  result.noUpdates = /no updates|up to date|up-to-date/i.test(text) && !/update now|checking for updates/i.test(text);
  result.pass = result.noUpdates && errs.length === 0;
} catch (e) { result.error = String(e).slice(0,400); result.pass = false; }
result.finishedAt = new Date().toISOString();
await browser.close();
writeFileSync(`${out}/ui/ui-update-check-final.json`, JSON.stringify(result, null, 2));
console.log(JSON.stringify(result, null, 2));
