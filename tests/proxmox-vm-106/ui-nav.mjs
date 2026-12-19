import { chromium } from '/tmp/opencode/eblocker/eblocker-ui/node_modules/playwright-core/index.mjs';
import { writeFileSync, mkdirSync } from 'node:fs';
const base = process.env.BASE || 'https://10.0.17.90:3443';
const outDir = '/var/lib/eblocker-vm/evidence/proxmox-vm-106/ui';
mkdirSync(outDir, { recursive: true });
const routes = [
  ['spa-setup','/setup/'], ['spa-advice','/advice/'], ['spa-controlbar','/controlbar/'], ['spa-dashboard','/dashboard/'],
  ['admin-home-license','/settings/#!/home/license'], ['admin-home-update','/settings/#!/home/update'], ['admin-home-about','/settings/#!/home/about'], ['admin-home-legal','/settings/#!/home/legal'],
  ['admin-devices-list','/settings/#!/devices/list'], ['admin-devices-discovery','/settings/#!/devices/discovery'],
  ['admin-https-status','/settings/#!/https/status'], ['admin-https-certificate','/settings/#!/https/certificate'], ['admin-https-fails','/settings/#!/https/fails'], ['admin-https-trusteddomains','/settings/#!/https/trusteddomains'], ['admin-https-manualrecording','/settings/#!/https/manualrecording'],
  ['admin-anonymization-tor','/settings/#!/anonymization/tor'], ['admin-anonymization-vpn','/settings/#!/anonymization/vpn/details'],
  ['admin-dns-status','/settings/#!/dns/status'], ['admin-dns-server','/settings/#!/dns/server'], ['admin-dns-local','/settings/#!/dns/local'],
  ['admin-filter','/settings/#!/filter'], ['admin-filter-overview','/settings/#!/filter/overview'], ['admin-filter-advanced','/settings/#!/filter/advanced'], ['admin-filter-analysis','/settings/#!/filter/analysis'],
  ['admin-parental-users','/settings/#!/parentalcontrol/users'], ['admin-parental-blacklists','/settings/#!/parentalcontrol/blacklists'], ['admin-parental-whitelists','/settings/#!/parentalcontrol/whitelists'],
  ['admin-system-adminpassword','/settings/#!/system/adminpassword'], ['admin-system-diagnostics','/settings/#!/system/diagnostics'], ['admin-system-events','/settings/#!/system/events'], ['admin-system-backup','/settings/#!/system/backup'], ['admin-system-reset','/settings/#!/system/reset'], ['admin-system-status','/settings/#!/system/status'], ['admin-system-tasks','/settings/#!/system/tasks'], ['admin-system-locale','/settings/#!/system/locale'],
  ['admin-network-settings','/settings/#!/network/networksettings'], ['admin-network-ip6','/settings/#!/network/networksettingsip6'],
  ['admin-mobile','/settings/#!/mobile']
];
const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox','--disable-dev-shm-usage'] });
const results = [];
for (const [name, path] of routes) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'de-DE', ignoreHTTPSErrors: true });
  const page = await context.newPage();
  const st = { consoleErrors: [], pageErrors: [], badResponses: [], failedRequests: [], requestCount: 0 };
  page.on('pageerror', e => st.pageErrors.push(String(e).slice(0,200)));
  page.on('console', m => { if (m.type() === 'error') st.consoleErrors.push(m.text().slice(0,200)); });
  page.on('response', r => { if (r.status() >= 400) { try { const u = new URL(r.url()); if (u.origin === new URL(base).origin) st.badResponses.push(`${r.status()} ${r.request().method()} ${u.pathname}${u.hash}`); } catch {} } });
  page.on('requestfailed', r => { try { const u = new URL(r.url()); if (u.origin === new URL(base).origin && !/vpn\/profiles\/status\/me/.test(u.pathname)) st.failedRequests.push(`${r.method()} ${u.pathname} ${r.failure()?.errorText}`); } catch {} });
  let status = 0, err = null;
  try {
    const resp = await page.goto(base + path, { waitUntil: 'domcontentloaded', timeout: 30000 });
    status = resp ? resp.status() : 0;
    await page.waitForTimeout(2500);
    const info = await page.evaluate(() => ({ title: document.title, url: location.href, text: document.body.innerText.replace(/\s+/g,' ').trim().slice(0,220), overflowX: document.documentElement.scrollWidth > window.innerWidth + 1 }));
    const rec = { name, path, status, finalUrl: info.url, title: info.title, overflowX: info.overflowX, text: info.text, ...st };
    if (st.consoleErrors.length || st.pageErrors.length || st.badResponses.length || st.failedRequests.length || status !== 200 || info.overflowX) {
      await page.screenshot({ path: `${outDir}/nav-${name}` + '-error.png' }).catch(()=>{});
    }
    results.push(rec);
    console.log(`${name}: ${status} ok=${!st.consoleErrors.length && !st.pageErrors.length && !st.badResponses.length && !st.failedRequests.length && !info.overflowX} title="${info.title}" final=${info.url.replace(base,'')}`);
  } catch (e) { err = String(e).slice(0,300); results.push({ name, path, status, err, ...st }); console.log(`${name}: ERROR ${err}`); }
  await context.close();
}
await browser.close();
writeFileSync(`${outDir}/nav-results.json`, JSON.stringify({ base, startedAt: new Date().toISOString(), results }, null, 2));
const probs = results.filter(r => r.status !== 200 || r.err || r.consoleErrors?.length || r.pageErrors?.length || r.badResponses?.length || r.failedRequests?.length || r.overflowX);
console.log(`TOTAL ${results.length} routes, problems=${probs.length}`);
for (const p of probs) console.log('PROBLEM', JSON.stringify({name:p.name,status:p.status,err:p.err,console:p.consoleErrors,page:p.pageErrors,bad:p.badResponses,failed:p.failedRequests,overflowX:p.overflowX,final:p.finalUrl}));
