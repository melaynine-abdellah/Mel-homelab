// Renders the README's SVG images to PNG in shots/, in GitHub's light and dark themes, for checking.
// Usage: node render.mjs ../docs/assets/a.svg [../docs/assets/b.svg ...]
import { chromium } from 'playwright';
import { resolve, basename } from 'node:path';
import { readFileSync, mkdirSync } from 'node:fs';

mkdirSync('shots', { recursive: true });
const b = await chromium.launch();
for (const [scheme, bg] of [['light', '#ffffff'], ['dark', '#0d1117']]) {
  const p = await b.newPage({ colorScheme: scheme });
  for (const f of process.argv.slice(2)) {
    const m = readFileSync(f, 'utf8').match(/width="(\d+)" height="(\d+)"/);
    await p.setViewportSize({ width: +m[1] + 48, height: +m[2] + 48 });
    await p.goto('file://' + resolve(f));
    await p.evaluate((bg) => { const s = document.documentElement; s.style.background = bg; s.style.padding = '24px'; s.style.overflow = 'visible'; }, bg);
    await p.waitForTimeout(150);
    await p.screenshot({ path: `shots/${basename(f, '.svg')}-${scheme}.png` });
  }
  await p.close();
}
await b.close();
