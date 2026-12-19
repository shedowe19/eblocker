import { createRequire } from 'node:module';
const require = createRequire('/tmp/opencode/eblocker/eblocker-ui/package.json');
const { chromium } = require('playwright-core');
const base = process.env.CHECK_HTTP_BASE || 'http://127.0.0.1:13200';
const b = await chromium.launch({ executablePath:'/root/.local/bin/chrome-no-sandbox', headless:true, args:['--no-sandbox','--disable-setuid-sandbox'] });
for (const [name, viewport] of [['desktop',{width:1280,height:900}],['mobile',{width:390,height:844}]]) {
  const c = await b.newContext({ viewport, locale:'de-DE' });
  await c.route('**/*', r => { let add=false; try{add=new URL(r.request().url()).origin===new URL(base).origin}catch{}; return r.continue({headers: add ? {...r.request().headers(),'x-forwarded-for':'10.0.2.50'} : r.request().headers()}); });
  const p = await c.newPage();
  const url=base+'/dashboard/#!/blocked/EBLKR_ACCESS_DENIED?target='+encodeURIComponent('https://www.example.com/')+'&domain=doubleclick.net&profileId=3&userId=102';
  await p.goto(url,{waitUntil:'domcontentloaded'});
  await p.locator('.dashboard-wizard-page').waitFor({state:'visible'});
  await p.waitForTimeout(2500);
  const m = await p.evaluate(() => {
    const card=document.querySelector('.dashboard-wizard-card').getBoundingClientRect();
    const page=document.querySelector('.dashboard-wizard-page').getBoundingClientRect();
    const search=document.querySelector('.access-denied-search')?.getBoundingClientRect();
    const screen=document.querySelector('.dashboard-app-screen');
    return {viewport:{w:innerWidth,h:innerHeight},card:{top:card.top,bottom:card.bottom,height:card.height},wizardPage:{top:page.top,bottom:page.bottom,height:page.height},search:search?{top:search.top,bottom:search.bottom,height:search.height}:null,gapPx: search?Math.round(search.top-card.bottom):null,screen:{clientHeight:screen.clientHeight,scrollHeight:screen.scrollHeight}};
  });
  console.log(name, JSON.stringify(m));
  await c.close();
}
await b.close();
