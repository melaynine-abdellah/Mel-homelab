// Opens a browser with every interface so the owner can sign in by hand.
// While the window is open, the session (cookies + localStorage, session cookies included)
// is saved every 2 s to ./.auth.json, which the recording scripts load.
// Close the browser window when you are done signing in.
import { chromium } from 'playwright';
import { SITES } from './sites.mjs';

const ctx = await chromium.launchPersistentContext('./.profile', {
  headless: false,
  ignoreHTTPSErrors: true,
  viewport: { width: 1440, height: 900 },
});
const pages = ctx.pages();
for (const [i, s] of SITES.entries()) {
  const p = i === 0 && pages[0] ? pages[0] : await ctx.newPage();
  await p.goto(s.url).catch(() => {});
}
let open = true;
ctx.on('close', () => (open = false));
while (open) {
  await ctx.storageState({ path: './.auth.json' }).catch(() => {});
  await new Promise((r) => setTimeout(r, 2000));
}
console.log('Browser closed, session saved to .auth.json');
