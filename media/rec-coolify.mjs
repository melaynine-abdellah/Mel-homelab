// Coolify tour: dashboard -> project -> running app -> server overview. Navigation only, nothing is changed.
import { open } from './studio.mjs';
import { SENSITIVE } from './sensitive.mjs';

const s = await open();
await s.blur(SENSITIVE);
const { page } = s;
const settle = async (ms = 1800) => { await page.waitForLoadState('networkidle').catch(() => {}); await s.wait(ms); };
const vis = (loc) => loc.locator('visible=true').first();

await page.goto('http://192.168.100.49:8000/', { waitUntil: 'networkidle' });
await s.wait(1500);
await s.start('coolify');
await s.wait(1000);

// Dashboard: recent deployments, then the server card
for (const t of ['Success', 'Cancelled']) { await s.glide(vis(page.getByText(t, { exact: true })), 600); await s.wait(300); }
await s.glide(vis(page.getByText('localhost', { exact: true })), 700);
await s.wait(600);

// Project -> environment
await s.click(vis(page.locator('a[aria-label="Open My first project"]')), { after: 0 }); await settle();
await s.glide(vis(page.getByText('Running', { exact: true })), 700); await s.wait(500);
await s.glide(vis(page.getByText('Exited', { exact: true })), 500); await s.wait(500);

// Running application
await s.click(vis(page.getByText(/portfolio\.git:main-oxnf/)), { after: 0 }); await settle(2000);
await s.glide({ x: 1100, y: 560 }, 800);
await s.scroll(900, 2200); await s.wait(1200);
await s.scroll(-900, 1400); await s.wait(600);

// Servers -> localhost overview
await s.click(vis(page.getByText('Dashboard', { exact: true })), { after: 0 }); await settle(1200);
await s.click(vis(page.locator('a[href$="/servers"]')), { after: 0 });
await page.waitForURL(/\/servers$/, { timeout: 8000 }).catch(() => page.goto('http://192.168.100.49:8000/servers')); await settle();
await s.click(vis(page.locator('a[href*="/server/"]')), { after: 0 });
await page.waitForURL(/\/server\//, { timeout: 8000 }).catch(() => page.goto('http://192.168.100.49:8000/server/a6dgtrv9zczjhhclll34dka6')); await settle(2000);
for (const t of ['Debian GNU/Linux 12 (bookworm)', '8 GB', '29.10.0']) { await s.glide(vis(page.getByText(t, { exact: true })), 600); await s.wait(400); }
await s.wait(1200);
await s.stop('coolify');
await s.browser.close();
