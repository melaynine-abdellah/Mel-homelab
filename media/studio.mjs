// Shared recording toolkit: a high-quality recorder (CDP screencast -> H.264 via ffmpeg),
// a visible cursor that glides between points, and a CSS blur for sensitive text.
import { chromium } from 'playwright';
import { mkdirSync, writeFileSync, rmSync } from 'node:fs';
import { execFileSync } from 'node:child_process';

export const W = 1920, H = 1080, FPS = 30;

const CURSOR_JS = `
(() => {
  if (window.__cur) return;
  const c = document.createElement('div');
  c.innerHTML = '<svg width="28" height="28" viewBox="0 0 28 28"><path d="M5 3 L5 22 L10 17 L14 25 L17 24 L13 16 L20 16 Z" fill="#fff" stroke="#000" stroke-width="1.6" stroke-linejoin="round"/></svg>';
  Object.assign(c.style, {position:'fixed',left:'0',top:'0',zIndex:2147483647,pointerEvents:'none',
    transform:'translate(-100px,-100px)',filter:'drop-shadow(0 2px 4px rgba(0,0,0,.5))'});
  const ring = document.createElement('div');
  Object.assign(ring.style, {position:'fixed',width:'40px',height:'40px',marginLeft:'-15px',marginTop:'-15px',
    borderRadius:'50%',border:'3px solid rgba(255,255,255,.8)',zIndex:2147483646,pointerEvents:'none',
    opacity:'0',transform:'scale(.3)',transition:'opacity .35s, transform .35s'});
  const add = () => { document.body.appendChild(c); document.body.appendChild(ring); };
  document.body ? add() : addEventListener('DOMContentLoaded', add);
  addEventListener('mousemove', e => { c.style.transform = 'translate('+(e.clientX-5)+'px,'+(e.clientY-3)+'px)'; ring.style.left=e.clientX+'px'; ring.style.top=e.clientY+'px'; }, true);
  addEventListener('mousedown', () => { ring.style.transition='none'; ring.style.opacity='1'; ring.style.transform='scale(.3)';
    requestAnimationFrame(()=>{ ring.style.transition='opacity .45s, transform .45s'; ring.style.opacity='0'; ring.style.transform='scale(1.4)'; }); }, true);
  window.__cur = c;
})();`;

export async function open({ dark = true } = {}) {
  const browser = await chromium.launch({ headless: true });
  const ctx = await browser.newContext({
    storageState: './.auth.json',
    ignoreHTTPSErrors: true,
    viewport: { width: W, height: H },
    colorScheme: dark ? 'dark' : 'light',
  });
  await ctx.addInitScript(CURSOR_JS);
  const page = await ctx.newPage();
  let mouse = { x: W / 2, y: H / 2 };

  // Smooth eased cursor travel; target may be a locator or {x,y}.
  async function glide(target, ms = 700) {
    let to = target;
    if (target.boundingBox) {
      await target.scrollIntoViewIfNeeded({ timeout: 6000 }).catch(() => {});
      const b = await target.boundingBox({ timeout: 6000 }).catch(() => null);
      if (!b) { console.log('skip (not found):', String(target)); return; }
      to = { x: b.x + Math.min(b.width / 2, 60), y: b.y + b.height / 2 };
    }
    const from = { ...mouse }, steps = Math.max(8, Math.round(ms / 16));
    for (let i = 1; i <= steps; i++) {
      const t = i / steps, e = t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
      await page.mouse.move(from.x + (to.x - from.x) * e, from.y + (to.y - from.y) * e);
      await page.waitForTimeout(16);
    }
    mouse = to;
  }
  async function click(target, { ms = 700, after = 1200 } = {}) {
    await glide(target, ms);
    await page.waitForTimeout(150);
    await page.mouse.down(); await page.waitForTimeout(80); await page.mouse.up();
    await page.waitForTimeout(after);
  }
  async function scroll(dy, ms = 1200) {
    const steps = Math.round(ms / 16);
    for (let i = 0; i < steps; i++) { await page.mouse.wheel(0, dy / steps); await page.waitForTimeout(16); }
  }
  // Blur every element whose text matches one of the patterns (re-applied on DOM changes).
  async function blur(patterns) {
    const src = patterns.map((p) => p.source);
    await ctx.addInitScript((src) => {
      const res = src.map((s) => new RegExp(s));
      const run = () => {
        const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
        for (let n; (n = w.nextNode()); ) {
          if (res.some((r) => r.test(n.nodeValue)) && n.parentElement) n.parentElement.style.filter = 'blur(6px)';
        }
        document.querySelectorAll('input').forEach((i) => { if (res.some((r) => r.test(i.value))) i.style.filter = 'blur(6px)'; });
      };
      const go = () => { run(); new MutationObserver(run).observe(document.documentElement, { subtree: true, childList: true, characterData: true }); setInterval(run, 100); };
      document.readyState === 'loading' ? addEventListener('DOMContentLoaded', go) : go();
    }, src);
  }

  // Recorder: collects screencast frames with timestamps, then builds a constant-fps H.264 file.
  let cdp, frames = [], dir, rec = false;
  async function start(name) {
    dir = `./.frames/${name}`; rmSync(dir, { recursive: true, force: true }); mkdirSync(dir, { recursive: true });
    frames = []; rec = true;
    cdp = await ctx.newCDPSession(page);
    cdp.on('Page.screencastFrame', async (f) => {
      if (!rec) return;
      const file = `${dir}/${String(frames.length).padStart(6, '0')}.jpg`;
      writeFileSync(file, Buffer.from(f.data, 'base64'));
      frames.push({ file, t: f.metadata.timestamp });
      await cdp.send('Page.screencastFrameAck', { sessionId: f.sessionId }).catch(() => {});
    });
    await cdp.send('Page.startScreencast', { format: 'jpeg', quality: 95, maxWidth: W, maxHeight: H, everyNthFrame: 1 });
  }
  async function stop(name, holdEnd = 0.5) {
    rec = false;
    await cdp.send('Page.stopScreencast');
    const list = frames.map((f, i) => {
      const next = frames[i + 1]?.t ?? f.t + holdEnd;
      return `file '${f.file.replace(`${dir}/`, '')}'\nduration ${Math.max(next - f.t, 0.001).toFixed(4)}`;
    });
    list.push(`file '${frames.at(-1).file.replace(`${dir}/`, '')}'`);
    writeFileSync(`${dir}/list.txt`, list.join('\n'));
    mkdirSync('./videos', { recursive: true });
    execFileSync('ffmpeg', ['-y', '-loglevel', 'error', '-f', 'concat', '-safe', '0', '-i', `${dir}/list.txt`,
      '-vf', `scale=${W}:${H}:flags=lanczos,fps=${FPS},format=yuv420p`, '-c:v', 'libx264', '-preset', 'slow', '-crf', '18',
      '-movflags', '+faststart', `./videos/${name}.mp4`]);
    rmSync(dir, { recursive: true, force: true });
    console.log(`saved videos/${name}.mp4 (${frames.length} frames)`);
  }

  return { browser, ctx, page, glide, click, scroll, blur, start, stop, wait: (ms) => page.waitForTimeout(ms) };
}
