// Shared recording toolkit: a high-quality recorder (CDP screencast -> H.264 via ffmpeg),
// a visible cursor that glides between points, and black boxes over sensitive text.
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
  // Cover sensitive text with solid black boxes drawn above the page. The page itself is not changed:
  // each animation frame, the boxes are placed over the exact screen position of every match.
  async function redact(patterns) {
    const src = patterns.map((p) => p.source + '|' + p.flags);
    await ctx.addInitScript((src) => {
      const res = src.map((s) => { const i = s.lastIndexOf('|'); return new RegExp(s.slice(0, i), s.slice(i + 1).replace('g', '') + 'g'); });
      const go = () => {
        const layer = document.createElement('div');
        Object.assign(layer.style, { position: 'fixed', inset: '0', zIndex: 2147483645, pointerEvents: 'none' });
        document.documentElement.appendChild(layer);
        const pool = [];
        const box = (i) => {
          if (!pool[i]) { const b = document.createElement('div'); Object.assign(b.style, { position: 'fixed', background: '#000', pointerEvents: 'none' }); layer.appendChild(b); pool[i] = b; }
          return pool[i];
        };
        // The part of a rectangle left once the ancestors that hide their overflow have cut it.
        const clipped = (el, r) => {
          let l = r.left, t = r.top, rt = r.right, b = r.bottom;
          for (let e = el; e && e !== document.documentElement; e = e.parentElement) {
            const c = getComputedStyle(e);
            if (c.overflowX !== 'visible' || c.overflowY !== 'visible') {
              const q = e.getBoundingClientRect();
              if (c.overflowX !== 'visible') { l = Math.max(l, q.left); rt = Math.min(rt, q.right); }
              if (c.overflowY !== 'visible') { t = Math.max(t, q.top); b = Math.min(b, q.bottom); }
            }
          }
          return rt - l >= 1 && b - t >= 1 ? new DOMRect(l, t, rt - l, b - t) : null;
        };
        // The match counts as on screen if, at one of three points across it, nothing opaque sits above it
        // (a transparent link or wrapper laid over the text does not hide it).
        const opaque = (e) => { const c = getComputedStyle(e); const m = c.backgroundColor.match(/[\d.]+/g);
          return (m && (m.length < 4 || +m[3] > 0.3)) || c.backgroundImage !== 'none' || c.backdropFilter !== 'none'; };
        const shown = (el, r) => {
          if (r.width < 1 || r.height < 1 || r.bottom < 0 || r.top > innerHeight || r.right < 0 || r.left > innerWidth) return false;
          let op = 1; for (let e = el; e; e = e.parentElement) { const c = getComputedStyle(e); if (c.visibility === 'hidden') return false; op *= +c.opacity; }
          if (op < 0.1) return false;   // fully faded out: nothing readable
          if (getComputedStyle(el).pointerEvents === 'none') return true;   // hit tests skip it (panels while they fade in)
          const y = Math.min(Math.max(r.top + r.height / 2, 0), innerHeight - 1);
          for (const f of [0.08, 0.5, 0.92]) {
            const x = Math.min(Math.max(r.left + r.width * f, 0), innerWidth - 1);
            for (const h of document.elementsFromPoint(x, y)) {
              if (layer.contains(h) || h === window.__cur) continue;
              if (el.contains(h) || h.contains(el)) return true;   // an ancestor: a link's overlay drawn over its own text
              if (opaque(h)) break;
            }
          }
          return false;
        };
        const frame = () => {
          const rects = [];
          const w = document.createTreeWalker(document.body || document.documentElement, NodeFilter.SHOW_TEXT);
          for (let n; (n = w.nextNode()); ) {
            const t = n.nodeValue, el = n.parentElement;
            if (!el || t.length < 3 || layer.contains(el)) continue;
            for (const re of res) {
              re.lastIndex = 0;
              for (let m; (m = re.exec(t)); ) {
                if (!m[0]) { re.lastIndex++; continue; }
                const rg = document.createRange(); rg.setStart(n, m.index); rg.setEnd(n, m.index + m[0].length);
                for (const r0 of rg.getClientRects()) { const r = clipped(el, r0); if (r && shown(el, r)) rects.push(r); }
              }
            }
          }
          for (const i of document.querySelectorAll('input, textarea')) {
            if (res.some((re) => { re.lastIndex = 0; return re.test(i.value); })) { const r = i.getBoundingClientRect(); if (shown(i, r)) rects.push(r); }
          }
          rects.forEach((r, k) => {
            const p = Math.max(3, r.height / 4), b = box(k);
            Object.assign(b.style, { display: 'block', left: r.left - p + 'px', top: r.top - p / 2 + 'px', width: r.width + 2 * p + 'px', height: r.height + p + 'px' });
          });
          for (let k = rects.length; k < pool.length; k++) pool[k].style.display = 'none';
          requestAnimationFrame(frame);
        };
        frame();
      };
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
    await cdp.send('Page.startScreencast', { format: 'jpeg', quality: 100, maxWidth: W, maxHeight: H, everyNthFrame: 1 });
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
      '-vf', `scale=${W}:${H}:flags=lanczos,fps=${FPS},format=yuv420p`, '-c:v', 'libx264', '-preset', 'slow', '-crf', '12',
      '-movflags', '+faststart', `./videos/${name}.mp4`]);
    rmSync(dir, { recursive: true, force: true });
    console.log(`saved videos/${name}.mp4 (${frames.length} frames)`);
  }

  return { browser, ctx, page, glide, click, scroll, redact, start, stop, wait: (ms) => page.waitForTimeout(ms) };
}
