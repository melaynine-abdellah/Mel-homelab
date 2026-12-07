// Takes a screenshot of each interface (signed in) so the recording paths can be planned.
import { chromium } from 'playwright';
import { mkdirSync } from 'node:fs';
import { SITES } from './sites.mjs';

mkdirSync('./shots', { recursive: true });
const only = process.argv[2];
const browser = await chromium.launch({ headless: true });
const ctx = await browser.newContext({
  storageState: './.auth.json',
  ignoreHTTPSErrors: true,
  viewport: { width: 1920, height: 1080 },
  deviceScaleFactor: 1,
  colorScheme: 'dark',
});
const page = ctx.pages()[0] ?? (await ctx.newPage());
for (const s of SITES.filter((s) => !only || s.name === only)) {
  try {
    await page.goto(s.url, { waitUntil: 'networkidle', timeout: 20000 });
    await page.waitForTimeout(2500);
    await page.screenshot({ path: `./shots/${s.name}.png` });
    console.log('ok', s.name, page.url());
  } catch (e) {
    console.log('fail', s.name, e.message.split('\n')[0]);
  }
}
await browser.close();
