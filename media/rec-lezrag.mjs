// Lezrag tour, through the local read-only proxy (lezrag-proxy.mjs must be running).
// The browser only holds a dummy sign-in value; the proxy adds the real token on the Mac.
import { open } from './studio.mjs';
import { SENSITIVE } from './sensitive.mjs';

const URL = 'http://127.0.0.1:8766/';
const s = await open();
await s.ctx.addInitScript(() => localStorage.setItem('jv.token', JSON.stringify('local-proxy')));
await s.redact(SENSITIVE);
const { page } = s;
const vis = (loc) => loc.locator('visible=true').first();
const dock = (v) => page.locator(`.dock a[data-view="${v}"]`);

await page.goto('about:blank');
await s.start('lezrag');
await page.goto(URL, { waitUntil: 'domcontentloaded' });
await s.wait(9000);                                   // splash, then the scene scan

// Home: hover the building cards and KPI tiles
for (const n of ['commercial-apps', 'study-lab', 'back-dors', 'lezrag']) {
  await s.glide(vis(page.locator('.scard').filter({ hasText: n })), 650); await s.wait(350);
}
await s.wait(500);

// In place: fly to commercial-apps, walk its tabs, come back
await s.click(vis(page.locator('.scard').filter({ hasText: 'commercial-apps' })), { after: 2800 });
for (const t of ['Power & heat', 'Network']) {
  await s.click(vis(page.locator('#focusPanel').getByText(t, { exact: true })), { after: 2200 });
}
await s.click(vis(page.locator('#focusPanel').getByText('Overview', { exact: true })), { after: 1500 });
await s.click(vis(page.locator('#focusPanel').getByText(/Home/)), { after: 2000 });

// Dock tour: hover the labels, then the pages
for (const v of ['chat', 'live', 'containers', 'alerts']) { await s.glide(dock(v), 380); await s.wait(250); }
await s.click(dock('containers'), { after: 1800 });
for (const n of ['commercial-apps', 'back-dors', 'study-lab', 'lezrag']) { await s.glide(vis(page.getByText(n, { exact: false })), 450); await s.wait(200); }
await s.click(dock('alerts'), { after: 1500 });
await s.glide({ x: 1100, y: 600 }, 700);
await s.scroll(700, 2000); await s.wait(800); await s.scroll(-700, 1200);

await s.click(dock('chat'), { after: 1800 });
await s.click(vis(page.getByText('How is container 202?')), { after: 3000 });
await s.glide({ x: 1100, y: 600 }, 700);
await s.scroll(800, 2400); await s.wait(1200);

await s.click(dock('live'), { after: 2500 });
await s.click(dock('home'), { after: 4500 });
await s.stop('lezrag');
await s.browser.close();
