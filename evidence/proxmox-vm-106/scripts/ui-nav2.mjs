import { chromium } from '/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core/index.mjs';
import { writeFileSync } from 'node:fs';
const base = process.env.BASE || 'https://10.0.17.90:3443';
const outDir = '/var/lib/eblocker-vm/evidence/proxmox-vm-106/ui';
const routes = [
  ['spa-setup','/setup/'], ['spa-advice','/advice/'], ['spa-controlbar','/controlbar/'], ['spa-dashboard','/dashboard/'],
  ['home-license','#!/home/license'], ['home-update','#!/home/update'], ['home-about','#!/home/about'], ['home-legal','#!/home/legal'],
  ['devices-list','#!/devices/list'], ['devices-discovery','#!/devices/discovery'],
  ['https-status','#!/https/status'], ['https-certificate','#!/https/certificate'], ['https-fails','#!/https/fails'], ['https-trusteddomains','#!/https/trusteddomains'], ['https-manualrecording','#!/https/manualrecording'],
  ['anonymization-tor','#!/anonymization/tor'], ['anonymization-vpn','#!/anonymization/vpn/details'],
  ['dns-status','#!/dns/status'], ['dns-server','#!/dns/server'], ['dns-local','#!/dns/local'],
  ['filter','#!/filter'], ['filter-overview','#!/filter/overview'], ['filter-advanced','#!/filter/advanced'], ['filter-analysis','#!/filter/analysis'],
  ['parental-users','#!/parentalcontrol/users'], ['parental-blacklists','#!/parentalcontrol/blacklists'], ['parental-whitelists','#!/parentalcontrol/whitelists'],
  ['system-adminpassword','#!/system/adminpassword'], ['system-diagnostics','#!/system/diagnostics'], ['system-events','#!/system/events'], ['system-backup','#!/system/backup'], ['system-reset','#!/system/reset'], ['system-status','#!/system/status'], ['system-tasks','#!/system/tasks'], ['system-locale','#!/system/locale'],
  ['network-settings','#!/network/networksettings'], ['network-ip6','#!/network/networksettingsip6'],
  ['mobile','#!/mobile']
];
const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox','--disable-dev-shm-usage'] });
const results = [];
for (const viewportName of ['desktop']) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'de-DE', ignoreHTTPSErrors: true });
  // Prime settings SPA once and dismiss release notes.
  const primer = await context.newPage();
  await primer.goto(base + '/settings/', { waitUntil: 'domcontentloaded', timeout: 30000 });
  await primer.waitForTimeout(1500);
  const notes = primer.locator('.settings-wizard-frame .settings-wizard-actions button').first();
  if (await notes.count() && await notes.isVisible().catch(()=>false)) { await notes.click(); await primer.waitForTimeout(800); }
  await primer.close();
  for (const [name, path] of routes) {
    const page = await context.newPage();
    const st = { consoleErrors: [], pageErrors: [], badResponses: [], failedRequests: [] };
    page.on('pageerror', e => st.pageErrors.push(String(e).slice(0,200)));
    page.on('console', m => { if (m.type() === 'error') st.consoleErrors.push(m.text().slice(0,200)); });
    page.on('response', r => { if (r.status() >= 400) { try { const u = new URL(r.url()); if (u.origin === new URL(base).origin) st.badResponses.push(`${r.status()} ${r.request().method()} ${u.pathname}${u.hash}`); } catch {} } });
    page.on('requestfailed', r => { try { const u = new URL(r.url()); if (u.origin === new URL(base).origin && !/vpn\/profiles\/status\/me/.test(u.pathname)) st.failedRequests.push(`${r.method()} ${u.pathname} ${r.failure()?.errorText}`); } catch {} });
    let status = 0, err = null;
    try {
      const resp = await page.goto(base + path, { waitUntil: 'domcontentloaded', timeout: 30000 });
      status = resp ? resp.status() : 0;
      if (path.startsWith('#!/')) {
        await page.waitForFunction(() => Boolean(document.querySelector('.settings-highlight-list') || document.querySelector('.settings-main-layout') || document.querySelector('.settings-wizard-frame') || document.querySelector('.settings-status-card')), { timeout: 15000 }).catch(()=>{});
        await page.waitForTimeout(400);
        if (path !== '#!/system/reset' && await page.locator('.settings-highlight-list').count() && await page.locator('.settings-highlight-list').first().isVisible().catch(()=>false)) {
          const ok = page.locator('.settings-wizard-frame .settings-wizard-actions button').first();
          if (await ok.count()) { await ok.click(); await page.waitForTimeout(800); }
        }
        const hashNow = await page.evaluate(() => location.hash);
        if (!hashNow.startsWith(path)) { await page.evaluate(h => { location.hash = h; }, path); await page.waitForTimeout(700); }
      }
      await page.waitForTimeout(2200);
      const info = await page.evaluate(() => {
        const main = document.querySelector('.settings-main-layout') || document.querySelector('main') || document.body;
        return { title: document.title, url: location.href, hash: location.hash, text: main.innerText.replace(/\s+/g,' ').trim().slice(0,260), overflowX: document.documentElement.scrollWidth > window.innerWidth + 1 };
      });
      const rec = { name, path, status, finalUrl: info.url, hash: info.hash, title: info.title, overflowX: info.overflowX, text: info.text, ...st };
      results.push(rec);
      const hashOk = !path.startsWith('#!/') || info.hash.startsWith(path) || (path === '#!/home/license' && info.hash.startsWith('#!/home'));
      const ok = status === 200 && !st.consoleErrors.length && !st.pageErrors.length && !st.badResponses.length && !st.failedRequests.length && !info.overflowX && hashOk && info.text.length > 10;
      console.log(`${name}: ${status} ok=${ok} hashOk=${hashOk} final=${info.url.replace(base,'')} text="${info.text.slice(0,70)}"`);
      if (!ok) await page.screenshot({ path: `${outDir}/nav2-${name}-error.png` }).catch(()=>{});
    } catch (e) { err = String(e).slice(0,300); results.push({ name, path, status, err, ...st }); console.log(`${name}: ERROR ${err}`); }
    await page.close();
  }
  await context.close();
}
await browser.close();
writeFileSync(`${outDir}/nav2-results.json`, JSON.stringify({ base, startedAt: new Date().toISOString(), results }, null, 2));
const probs = results.filter(r => !r.status || r.status !== 200 || r.err || r.consoleErrors?.length || r.pageErrors?.length || r.badResponses?.length || r.failedRequests?.length || r.overflowX || (r.path.startsWith('#!/') && !r.hash?.startsWith(r.path)));
console.log(`TOTAL ${results.length} routes, problems=${probs.length}`);
for (const p of probs) console.log('PROBLEM', JSON.stringify({name:p.name,status:p.status,err:p.err,hash:p.hash,console:p.consoleErrors,page:p.pageErrors,bad:p.badResponses,failed:p.failedRequests,overflowX:p.overflowX}));
