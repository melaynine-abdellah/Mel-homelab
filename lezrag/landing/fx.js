/* Motion for the web page, the same as the phone app's: the snapping logo, the skeletons shown while data loads,
   the splash, and the opening where the controls pop in one by one. Loaded before app.js. */
"use strict";

/* ---------- the snapping logo: the hand winds up, snaps, and the sparks burst out of the fingertips ---------- */
const SNAP = {
  hand: "M198.7 152.9 L236.4 130.3 A5.8 5.8 0 0 0 231.3 119.6 L190.8 146.2 Q188.9 147.6 187.2 146 L178.8 137.6 Q174 133.6 169.4 138.6 Q167.4 142 169.6 145.4 L188.9 166.9 L163.4 194.8 L224.6 163.2 Q229.4 160.6 228.3 155.4 Q226.4 150.8 221.6 152.6 L219.4 153.6",
  thumb: "M212.2 144.2 Q222 144.6 221.8 150.6 Q221.4 155 216.5 156.8 L208 159.8",
  sparks: [[178, 124.2, 188, 127.8], [191.3, 108.3, 198.5, 118.4], [215.5, 104.9, 209.9, 115.6]],   // outer end, end next to the fingers
  point: [201, 128], wrist: [186, 178], ms: 1250,
};
const easeS = x => { x = Math.min(1, Math.max(0, x)); return x * x * (3 - 2 * x); };
const outBack = (x, k = 1.7) => { const t = Math.min(1, Math.max(0, x)) - 1; return 1 + t * t * ((k + 1) * t + k); };
const span = (p, a, b) => Math.min(1, Math.max(0, (p - a) / (b - a)));

/** The logo's markup. loop: snaps over and over, `pause` ms apart (a loader); otherwise it rests and snaps on
 *  click or when snapLogo(el) is called. */
function logoSvg({ loop = false, pause = 450, stroke = 5, cls = "" } = {}) {
  return `<svg class="snap-logo ${cls}" viewBox="149 98 104 104" fill="none" stroke="currentColor" stroke-width="${stroke}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" data-loop="${loop ? 1 : ""}" data-pause="${pause}">
    <circle class="sl-flash" cx="${SNAP.point[0]}" cy="${SNAP.point[1]}" r="4" stroke-width="2" opacity="0"/>
    <g class="sl-hand"><path d="${SNAP.hand}"/><path class="sl-thumb" d="${SNAP.thumb}"/></g>
    ${SNAP.sparks.map(([x1, y1, x2, y2]) => `<line class="sl-spark" x1="${x1}" y1="${y1}" x2="${x2}" y2="${y2}"/>`).join("")}</svg>`;
}

/** Draw the logo [svg] at phase k (0..1 of one snap; 1 = at rest). */
function logoFrame(svg, k) {
  const rot = k < 0.28 ? -11 * easeS(k / 0.28) : k < 0.36 ? -11 + 18 * easeS(span(k, 0.28, 0.36)) : 7 * (1 - outBack(span(k, 0.36, 0.7)));
  const sc = k < 0.28 ? 1 - 0.06 * easeS(k / 0.28) : k < 0.36 ? 0.94 + 0.14 * easeS(span(k, 0.28, 0.36)) : 1 + 0.08 * (1 - easeS(span(k, 0.36, 0.62)));
  const press = k < 0.32 ? easeS(k / 0.28) : 1 - easeS(span(k, 0.32, 0.42));
  const [wx, wy] = SNAP.wrist;
  const g = svg._p || (svg._p = { hand: svg.querySelector(".sl-hand"), thumb: svg.querySelector(".sl-thumb"), flash: svg.querySelector(".sl-flash"), sparks: [...svg.querySelectorAll(".sl-spark")] });
  g.hand.setAttribute("transform", `translate(${wx} ${wy}) rotate(${rot}) scale(${sc}) translate(${-wx} ${-wy})`);
  g.thumb.setAttribute("transform", `translate(${-2.2 * press} ${1.6 * press})`);
  const f = span(k, 0.33, 0.62);
  g.flash.setAttribute("opacity", f > 0.001 && f < 0.999 ? 0.55 * (1 - f) : 0);
  g.flash.setAttribute("r", 4 + 20 * easeS(f)); g.flash.setAttribute("stroke-width", 2.2 * (1 - f) + 0.6);
  SNAP.sparks.forEach(([ox, oy, ix, iy], i) => {
    const dx = ox - ix, dy = oy - iy, len = Math.hypot(dx, dy), ux = dx / len, uy = dy / len;
    let a, from, to;
    if (k < 0.28) { const r = 1 - easeS(k / 0.28); a = r; from = 0; to = len * r; }
    else if (k < 0.34) { a = 0; from = 0; to = 0; }
    else if (k < 0.72) { const q = span(k, 0.34, 0.72), fly = Math.sin(Math.PI * q) * 7; a = 1; from = fly * 0.9; to = len * outBack(q) + fly; }
    else { a = 1; from = 0; to = len; }
    const l = g.sparks[i], on = a > 0.01 && to - from > 0.3;
    l.setAttribute("opacity", on ? a : 0);
    l.setAttribute("x1", ix + ux * to); l.setAttribute("y1", iy + uy * to);
    l.setAttribute("x2", ix + ux * from); l.setAttribute("y2", iy + uy * from);
  });
}

/** Snap a resting logo once (a click on it, the page opening). */
function snapLogo(svg) { if (svg) svg._start = performance.now(); }

/* one loop drives every logo on the page */
(function logoLoop() {
  const now = performance.now();
  document.querySelectorAll("svg.snap-logo").forEach(svg => {
    if (!svg.isConnected || svg.getClientRects().length === 0) return;
    let k = 1;
    if (svg.dataset.loop) {
      const cycle = SNAP.ms + +svg.dataset.pause;
      if (svg._t0 == null) svg._t0 = now;
      k = Math.min(1, ((now - svg._t0) % cycle) / SNAP.ms);
    } else if (svg._start != null) {
      k = Math.min(1, (now - svg._start) / SNAP.ms);
      if (k >= 1) svg._start = null;
    }
    if (k !== svg._k) { svg._k = k; logoFrame(svg, k); }
  });
  requestAnimationFrame(logoLoop);
})();
document.addEventListener("click", e => { const s = e.target.closest(".snap-on-click"); if (s) snapLogo(s.querySelector("svg.snap-logo") || s); });

/* ---------- skeletons: grey shapes with light sweeping across, in place of each component while it loads ---------- */
const SK = {
  /** A few lines of text, the last one shorter. */
  lines: (n = 3, h = 12) => `<div class="sk-lines">${Array.from({ length: n }, (_, i) =>
    `<span class="bone" style="height:${h}px;width:${i === n - 1 && n > 1 ? 55 : [100, 85, 92, 70, 95, 60][i % 6]}%"></span>`).join("")}</div>`,
  /** List rows: a dot, a line, something short at the end; each fainter, so it reads as "more to come". */
  list: (n = 4) => `<div class="list">${Array.from({ length: n }, (_, i) => `<div class="row sk-row" style="opacity:${Math.max(0.25, 1 - i * 0.14)}">
    <span class="bone" style="width:62px;height:22px;border-radius:99px"></span><span class="bone grow" style="height:13px"></span><span class="bone" style="width:48px;height:11px"></span></div>`).join("")}</div>`,
  /** Stat figures with bars (the server card, a container's resources). */
  stats: (n = 3) => `<div class="stat-row">${Array.from({ length: n }, () => `<div class="stat sk-stat"><span class="bone" style="width:50%;height:11px"></span>
    <span class="bone" style="width:80%;height:28px;border-radius:9px"></span><span class="bone" style="width:100%;height:7px;border-radius:9px"></span></div>`).join("")}</div>`,
  /** A chart. */
  chart: () => `${SK.stats(3)}<span class="bone" style="display:block;height:62px;margin-top:14px;border-radius:12px"></span>`,
  /** Lines of log text. */
  code: (n = 6) => `<div class="sk-code">${Array.from({ length: n }, (_, i) => `<span class="bone" style="width:${[90, 65, 80, 45, 75, 55, 85][i % 7]}%"></span>`).join("")}</div>`,
  /** A chat thread: bubbles on both sides. */
  thread: () => `<div class="sk-thread">${[["jv", 70], ["me", 45], ["jv", 85], ["me", 35], ["jv", 60]].map(([w, p], i) =>
    `<span class="bone sk-bubble ${w}" style="width:${p}%;opacity:${1 - i * 0.12}"></span>`).join("")}</div>`,
  /** Container cards. */
  cards: (n = 4) => Array.from({ length: n }, (_, i) => `<div class="ct glass sk-card" style="opacity:${1 - i * 0.12}">
    <div style="display:flex;gap:10px;align-items:center"><span class="bone" style="flex:1;height:17px;max-width:55%"></span><span class="grow"></span><span class="bone" style="width:64px;height:22px;border-radius:99px"></span></div>
    <span class="bone" style="display:block;width:40%;height:11px;margin-top:10px"></span>
    <div class="meta"><span class="bone" style="height:20px"></span><span class="bone" style="height:20px"></span></div></div>`).join(""),
};
/** The full loader: the logo snapping, with a line under it. */
const loaderHtml = (text = "") => `<div class="loader">${logoSvg({ loop: true, cls: "glow" })}${text ? `<span class="sub">${text}</span>` : ""}</div>`;

/* ---------- the opening: the splash, then the page coming in piece by piece ---------- */
const Intro = {
  startedAt: 0,                // 0 while the splash shows; then the moment the entrance began
  showing: false,
  start() {
    if (this.startedAt) return;
    this.startedAt = performance.now();
    document.body.classList.remove("intro-wait");
    pops(document);
    window.dispatchEvent(new Event("intro"));
  },
  /** 0 → 1 over [dur] ms, [delay] ms after the entrance began (1 once that has passed or with no splash). */
  progress(delay, dur) {
    if (!this.startedAt) return this.showing ? 0 : 1;
    return Math.min(1, Math.max(0, (performance.now() - this.startedAt - delay) / dur));
  },
};
const INTRO_BUTTONS = 350, POP_STEP = 110, POP_MS = 560, INTRO_SCAN = 200, INTRO_SCAN_MS = 2200;

/** Give every control marked data-pop="n" its turn to pop in: rises, grows past its size and settles. Called after
 *  each render; a control drawn after its turn has passed shows at once. */
function pops(root) {
  if (!Intro.startedAt) return;
  const now = performance.now();
  root.querySelectorAll("[data-pop]").forEach(el => {
    if (el._popped) return;
    el._popped = true;
    const at = Intro.startedAt + INTRO_BUTTONS + (+el.dataset.pop) * POP_STEP;
    if (now > at + POP_MS) return;
    el.style.animationDelay = (at - now) + "ms";
    el.classList.add("pop-in");
    el.addEventListener("animationend", () => el.classList.remove("pop-in"), { once: true });
  });
}

/** The splash: the logo snapping, the name, a slow line filling. Stays at least 3 s and until [ready] says the
 *  server answered (or 6.5 s), then fades away while the page comes in. */
function splash(ready, { title, connecting, done }) {
  const MIN = 3000, MAX = 6500, t0 = performance.now();
  Intro.startedAt = 0; Intro.showing = true;
  document.body.classList.add("intro-wait");
  document.querySelectorAll("[data-pop]").forEach(el => { el._popped = false; });
  document.querySelector(".splash")?.remove();
  const el = document.createElement("div");
  el.className = "splash";
  el.innerHTML = `<div class="splash-in">${logoSvg({ loop: true, pause: 380, stroke: 4.6, cls: "glow" })}
    <div class="splash-text"><h1>${title}</h1><p class="sub breathe" id="splashLine">${connecting}</p>
    <div class="splash-bar"><span id="splashFill"></span></div></div></div>`;
  document.body.append(el);
  const fill = el.querySelector("#splashFill");
  requestAnimationFrame(() => { fill.style.transition = `width ${MIN}ms cubic-bezier(.4,0,.2,1)`; fill.style.width = "80%"; });
  const finish = () => {
    fill.style.transition = "width 350ms ease"; fill.style.width = "100%";
    setTimeout(() => {
      el.querySelector("#splashLine").textContent = done;
      el.classList.add("leaving");
      Intro.start();
      setTimeout(() => { el.remove(); Intro.showing = false; }, 750);
    }, 350);
  };
  const wait = () => (performance.now() - t0 >= MIN && (ready() || performance.now() - t0 >= MAX)) ? finish() : setTimeout(wait, 100);
  wait();
}
