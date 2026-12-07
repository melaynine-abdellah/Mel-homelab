// Proxmox tour: datacenter overview -> host "mel" summary -> each container's summary.
import { open } from './studio.mjs';
import { SENSITIVE } from './sensitive.mjs';

const s = await open();
await s.redact(SENSITIVE);
const { page } = s;
await page.goto('https://192.168.100.42:8006/', { waitUntil: 'networkidle' });
await page.waitForSelector('.x-tree-node-text');
const tree = (re) => page.locator('.x-tree-node-text').filter({ hasText: re }).first();

// Expand the host node so the containers show in the tree.
if (!(await tree(/commercial-apps/).isVisible().catch(() => false))) {
  await page.locator('.x-tree-expander').nth(1).click().catch(() => {});
}
await page.locator('.x-tree-node-text').filter({ hasText: /^Datacenter$/ }).click();
await s.wait(2000);

await s.start('proxmox');
await s.wait(1200);
// Overview of every resource
for (const r of ['commercial-apps', 'back-dors', 'study-lab', 'lezrag']) {
  await s.glide(page.locator('.x-grid-cell-inner').filter({ hasText: r }).first(), 450);
  await s.wait(250);
}
await s.wait(600);

// Host summary with live graphs
await s.click(tree(/^mel$/), { after: 2500 });
await s.click(page.locator('.x-treelist-item-text, .x-panel .x-tab-inner, a, span').filter({ hasText: /^Summary$/ }).first(), { after: 2500 });
await s.glide({ x: 1200, y: 600 }, 900);
await s.scroll(700, 1800);
await s.wait(1500);
await s.scroll(-700, 1200);

// Each container
for (const r of [/100 \(commercial-apps\)/, /200 \(back-dors\)/, /201 \(study-lab\)/, /202 \(lezrag\)/]) {
  await s.click(tree(r), { after: 2600 });
  await s.glide({ x: 1100, y: 500 }, 700);
  await s.wait(900);
}
await s.wait(800);
await s.stop('proxmox');
await s.browser.close();
