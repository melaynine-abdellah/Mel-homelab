/* The home page's drawing, the same as the phone app's (IsoScene.kt): a dark isometric floor, the Proxmox host on
   a lit platform in the middle, each container on its own platform joined to it by pipes with light running along
   them, the router at the back, the power & cooling unit at the front, and a small card over each.
   It opens with a glowing scan from the host out to the floor's edges, and a click on a building flies the camera
   to it (the page then shows that building's details in place). Loaded before app.js, after fx.js. */
"use strict";

const ISO = (() => {
  const W = 20;                                       // side of the default floor in grid units
  const HX = 7.4, HY = 7.4, HS = 5.2;                 // host platform
  const RX = 8.4, RY = 0.9, RS = 3.2;                 // the router, at the back
  const D = 0.42;                                     // the phone's pixel sizes (lines, dots) in CSS pixels
  const MIN_ZOOM = 0.6, MAX_ZOOM = 5;

  /* colours, as [r, g, b] */
  const hex = h => [parseInt(h.slice(1, 3), 16), parseInt(h.slice(3, 5), 16), parseInt(h.slice(5, 7), 16)];
  const rgba = (c, a = 1) => `rgba(${c[0] | 0},${c[1] | 0},${c[2] | 0},${Math.max(0, Math.min(1, a))})`;
  const shade = (c, f) => c.map(v => Math.min(255, v * f));
  const AC = hex("#3fe0c5"), RED = hex("#f26b6b"), BLUE = hex("#3d9df2"), AMBER = hex("#f5c26b"), SUB = hex("#8fa6a3"), WHITE = [255, 255, 255];
  const STRUCT = hex("#4a4d54"), SLAB = hex("#34363b");

  /* footprints: back corner (x, y) and side s, in grid units */
  const S = (x, y, s) => ({ x, y, s });
  const cx = s => s.x + s.s / 2, cy = s => s.y + s.s / 2, depth = s => s.x + s.y + s.s;

  const SLOTS = [S(1.6, 1.6, 4), S(14.4, 1.6, 4), S(1.6, 14.4, 4), S(14.4, 14.4, 4), S(15.2, 8, 4), S(8, 15.2, 4), S(1.0, 7.8, 4)];
  const CARD = [[false, .5], [false, .5], [false, .5], [true, .8], [true, .15], [true, .85], [false, .5]];
  const LARGE_SLOTS = [S(1, 1, 4.8), S(14.2, 1, 4.8), S(1, 14.2, 4.8), S(14.2, 14.2, 4.8)];
  const LARGE_CARD = [[false, .5], [false, .5], [false, .5], [true, .5]];
  const PUCKS = [[3.8, .1], [4.8, .1], [3.8, 1], [4.8, 1], [3.8, 1.9], [4.8, 1.9], [3.8, 2.8], [4.8, 2.8]];

  /** [m] places on a ring around the host, leaving the router's arc at the back free. */
  function ring(m, side) {
    const s = side ?? Math.min(3.2, Math.max(1.6, 4 * 7 / m)), r = 7.6, skip = -Math.PI / 2;
    return Array.from({ length: m }, (_, i) => {
      const a = skip + Math.PI / 6 + i * (300 * Math.PI / 180) / Math.max(1, m - 1);
      const x = 10 + r * Math.cos(a), y = 10 + r * Math.sin(a);
      return S(Math.min(W - s - .3, Math.max(.3, x - s / 2)), Math.min(W - s - .3, Math.max(.3, y - s / 2)), s);
    });
  }
  const frontIndex = m => Math.min(m - 1, Math.max(0, Math.round((105 / 300) * (m - 1))));
  const slotsFor = n => n <= SLOTS.length ? SLOTS.slice(0, n) : ring(n + 1).filter((_, i) => i !== frontIndex(n + 1));
  const powerSlot = n => n <= 5 ? S(8.4, 15.6, 3.4) : n <= SLOTS.length ? S(12.2, 15.7, 2) : ring(n + 1)[frontIndex(n + 1)];

  function classic(cts) {
    const m = { host: S(HX, HY, HS), router: S(RX, RY, RS), power: powerSlot(cts.length) };
    slotsFor(cts.length).forEach((s, i) => { m["ct:" + cts[i].vmid] = s; });
    return m;
  }
  function large(cts) {
    const m = { host: S(HX, HY, HS), router: S(RX, RY, RS), power: S(8.4, 15.6, 3.4) };
    cts.forEach((c, i) => { m["ct:" + c.vmid] = LARGE_SLOTS[i]; });
    return m;
  }
  function ringPlaces(cts) {
    const mm = cts.length + 1, spacing = 7.6 * (300 * Math.PI / 180) / Math.max(1, mm - 1);
    const pts = ring(mm, Math.min(3.6, Math.max(1.6, spacing * .78))), f = frontIndex(mm);
    const m = { host: S(HX, HY, HS), router: S(RX, RY, RS), power: pts[f] };
    pts.filter((_, i) => i !== f).forEach((s, i) => { m["ct:" + cts[i].vmid] = s; });
    return m;
  }
  /** The ready-made arrangement for this many servers, the same choice the phone makes on "Auto". */
  const preset = n => n <= 4 ? { place: large, card: i => LARGE_CARD[i] } : n <= 7 ? { place: classic, card: i => CARD[i] } : { place: ringPlaces, card: () => null };
  /** Card place for a platform past the fixed ones: under its front corner in front of the host, else above it. */
  const cardRule = (s, host) => [depth(s) > depth(host) + 2, .5 + Math.max(-.35, Math.min(.35, (s.x - s.y) / W))];

  /* the building each container gets, from its Proxmox tags, else its name */
  function kindOf(ct) {
    const t = ct.tags || [], n = ct.name || "", has = (...a) => a.some(x => t.includes(x));
    if (has("agent")) return "LEZRAG";
    if (has("lab", "study")) return "LAB";
    if (has("data", "storage", "db")) return "STORAGE";
    if (has("apps", "web")) return "WEB";
    if (has("build", "ci")) return "BUILD";
    if (ct.vmid === 202 || /jarvis|lezrag/.test(n)) return "LEZRAG";
    if (/lab|study/.test(n)) return "LAB";
    if (/back|data|db/.test(n)) return "STORAGE";
    if (/commercial/.test(n)) return "WEB";
    if (/storage|minio|nas/.test(n)) return "STORAGE";
    if (/build|ci/.test(n)) return "BUILD";
    if (/web|coolify/.test(n)) return "WEB";
    if (/app|laravel/.test(n)) return "APP";
    return "OTHER";
  }
  const topOf = k => ({ WEB: 3.4, APP: 2.4, STORAGE: 2, BUILD: 1.8, LEZRAG: 3.6, LAB: 2.9, OTHER: 2 })[k];
  const colorOf = ct => ct.problem ? RED : !ct.running ? SUB : AC;

  /* the projection: grid (x, y, height z) to the screen */
  class P {
    constructor(cx, cy, u) { this.cx = cx; this.cy = cy; this.u = u; }
    o(x, y, z = 0) { return [this.cx + (x - y) * .866 * this.u, this.cy + (x + y) * .5 * this.u - z * this.u]; }
    floorAt(s, z = 0) { const a = (s[0] - this.cx) / (.866 * this.u), b = (s[1] + z * this.u - this.cy) / (.5 * this.u); return [(a + b) / 2, (b - a) / 2]; }
  }
  const local = (p, sp, design) => { const b = p.o(sp.x, sp.y); return new P(b[0], b[1], p.u * sp.s / design); };
  function projection(w, h) {
    const u = Math.min(w / 30, h / 21);                // a big floor: its far corners may leave the box, the buildings stay in
    return new P(w / 2, h / 2 + .45 * u - 10 * u, u);
  }
  const zoomed = (p, w, h, z, pan) => new P(w / 2 + (p.cx - w / 2) * z + pan[0], h / 2 + (p.cy - h / 2) * z + pan[1], p.u * z);

  /** The frontmost thing whose footprint (or building) is under the screen point [at]. */
  function hitTest(p, spots, at) {
    let best = null, bestD = -Infinity;
    for (const z of [0, 1, 2]) {
      const f = p.floorAt(at, z);
      for (const [k, s] of Object.entries(spots)) {
        const m = .15;
        if (f[0] >= s.x - m && f[0] <= s.x + s.s + m && f[1] >= s.y - m && f[1] <= s.y + s.s + m && depth(s) > bestD) { bestD = depth(s); best = k; }
      }
    }
    return best;
  }

  /** Cards next to their buildings, pushed apart until none covers another. */
  function nearRects(plans, sizes, w, h, clamp, top0 = 0) {
    const stem = 10, pad = 5;
    const keep = r => {
      if (!clamp || !r.w) return r;
      const dx = r.w > w - 2 * pad ? pad - r.x : Math.max(0, pad - r.x) + Math.min(0, w - pad - (r.x + r.w));
      const dy = Math.max(0, pad + top0 - r.y) + Math.min(0, h - pad - (r.y + r.h));
      return { x: r.x + dx, y: r.y + dy, w: r.w, h: r.h };
    };
    const rs = plans.map(pl => {
      const sz = sizes[pl.key] || [0, 0];
      return keep({ x: pl.anchor[0] - sz[0] * pl.lean, y: pl.below ? pl.anchor[1] + stem : pl.anchor[1] - sz[1] - stem, w: sz[0], h: sz[1] });
    });
    for (let round = 0; round < 80; round++) {
      let moved = false;
      for (let i = 0; i < rs.length; i++) for (let j = i + 1; j < rs.length; j++) {
        const a = rs[i], b = rs[j];
        if (!a.w || !b.w) continue;
        const ox = Math.min(a.x + a.w, b.x + b.w) - Math.max(a.x, b.x) + pad;
        const oy = Math.min(a.y + a.h, b.y + b.h) - Math.max(a.y, b.y) + pad;
        if (ox <= 0 || oy <= 0) continue;
        moved = true;
        if (ox < oy * .6) {
          const sx = ox / 2 * (a.x + a.w / 2 <= b.x + b.w / 2 ? 1 : -1);
          rs[i] = keep({ ...a, x: a.x - sx }); rs[j] = keep({ ...b, x: b.x + sx });
        } else {
          const sy = oy / 2 * (a.y + a.h / 2 <= b.y + b.h / 2 ? 1 : -1);
          rs[i] = keep({ ...a, y: a.y - sy }); rs[j] = keep({ ...b, y: b.y + sy });
        }
      }
      if (!moved) break;
    }
    return Object.fromEntries(plans.map((pl, i) => [pl.key, rs[i]]));
  }

  /* ---------- drawing ---------- */
  function poly(ctx, pts, fill, edge, edgeW = 1) {
    ctx.beginPath(); ctx.moveTo(pts[0][0], pts[0][1]);
    for (let i = 1; i < pts.length; i++) ctx.lineTo(pts[i][0], pts[i][1]);
    ctx.closePath();
    if (fill) { ctx.fillStyle = fill; ctx.fill(); }
    if (edge) { ctx.strokeStyle = edge; ctx.lineWidth = edgeW; ctx.stroke(); }
  }
  function line(ctx, col, a, b, w, round = false) {
    ctx.beginPath(); ctx.moveTo(a[0], a[1]); ctx.lineTo(b[0], b[1]);
    ctx.strokeStyle = col; ctx.lineWidth = w; ctx.lineCap = round ? "round" : "butt"; ctx.stroke();
  }
  function dot(ctx, col, r, c) { ctx.beginPath(); ctx.arc(c[0], c[1], Math.max(.1, r), 0, Math.PI * 2); ctx.fillStyle = col; ctx.fill(); }
  function glowDisc(ctx, c, r, col, a) {
    if (r <= 0) return;
    const g = ctx.createRadialGradient(c[0], c[1], 0, c[0], c[1], r);
    g.addColorStop(0, rgba(col, a)); g.addColorStop(1, rgba(col, 0));
    ctx.fillStyle = g; ctx.beginPath(); ctx.arc(c[0], c[1], r, 0, Math.PI * 2); ctx.fill();
  }
  const quad = (p, s, z) => [p.o(s.x, s.y, z), p.o(s.x + s.s, s.y, z), p.o(s.x + s.s, s.y + s.s, z), p.o(s.x, s.y + s.s, z)];

  function floor(ctx, p, lo, hi) {
    // a faint grid running on past the floor, across the whole stage
    for (let v = lo - 40; v <= hi + 40; v += 2) {
      line(ctx, rgba(WHITE, .022), p.o(v, lo - 40), p.o(v, hi + 40), .7);
      line(ctx, rgba(WHITE, .022), p.o(lo - 40, v), p.o(hi + 40, v), .7);
    }
    const c = [p.o(lo, lo), p.o(hi, lo), p.o(hi, hi), p.o(lo, hi)];
    const g = ctx.createLinearGradient(0, c[0][1], 0, c[2][1]);
    g.addColorStop(0, "#1e1f23"); g.addColorStop(1, "#25272b");
    poly(ctx, c, g);
    const grid = rgba(WHITE, .045);
    for (let v = lo; v <= hi + .01; v += 2) { line(ctx, grid, p.o(v, lo), p.o(v, hi), .8); line(ctx, grid, p.o(lo, v), p.o(hi, v), .8); }
  }
  /** A box from (x, y, z0) of size w x d x h; [top] is the colour of its lit face. */
  function box(ctx, p, x, y, z0, w, d, h, top, edge = rgba(WHITE, .07)) {
    const x1 = x + w, y1 = y + d, z1 = z0 + h;
    poly(ctx, [p.o(x1, y, z0), p.o(x1, y1, z0), p.o(x1, y1, z1), p.o(x1, y, z1)], rgba(shade(top, .72), top[3] ?? 1), edge, .6);
    poly(ctx, [p.o(x, y1, z0), p.o(x1, y1, z0), p.o(x1, y1, z1), p.o(x, y1, z1)], rgba(shade(top, .52), top[3] ?? 1), edge, .6);
    poly(ctx, [p.o(x, y, z1), p.o(x1, y, z1), p.o(x1, y1, z1), p.o(x, y1, z1)], rgba(top, top[3] ?? 1), edge, .6);
  }
  function slab(ctx, p, x, y, s, h, accent, lit, pulse) {
    box(ctx, p, x, y, 0, s, s, h, lit ? hex("#2e3236") : SLAB);
    const top = quad(p, S(x, y, s), h);
    if (lit) {
      poly(ctx, top, null, rgba(accent, .85 * pulse), 2.5 * D);
      poly(ctx, top, null, rgba(accent, .18 * pulse), 9 * D);
      for (let k = 1; k < 4; k++) {
        const f = s * k / 4;
        line(ctx, rgba(accent, .12), p.o(x + f, y, h), p.o(x + f, y + s, h), .6);
        line(ctx, rgba(accent, .12), p.o(x, y + f, h), p.o(x + s, y + f, h), .6);
      }
    } else poly(ctx, top, null, rgba(WHITE, .1), 1.2 * D);
  }
  const lPath = (p, a, b) => [p.o(a[0], a[1], .05), p.o(b[0], a[1], .05), p.o(b[0], b[1], .05)];
  function runLight(ctx, pts, flow, col, dots, r, halo) {
    const lens = pts.slice(1).map((q, i) => Math.hypot(q[0] - pts[i][0], q[1] - pts[i][1]));
    const total = Math.max(1, lens.reduce((a, b) => a + b, 0));
    for (let k = 0; k < dots; k++) {
      let at = ((flow + k / dots) % 1) * total, seg = 0;
      while (seg < lens.length - 1 && at > lens[seg]) { at -= lens[seg]; seg++; }
      const f = Math.min(1, Math.max(0, at / Math.max(1, lens[seg])));
      const pos = [pts[seg][0] + (pts[seg + 1][0] - pts[seg][0]) * f, pts[seg][1] + (pts[seg + 1][1] - pts[seg][1]) * f];
      if (halo) dot(ctx, rgba(col, .25), r * 2.3, pos);
      dot(ctx, rgba(col), r, pos);
    }
  }
  function pipeLine(ctx, pts, col, alpha) {
    for (let i = 0; i < pts.length - 1; i++) {
      line(ctx, "#121316", pts[i], pts[i + 1], 9 * D, true);
      line(ctx, "#3a3c42", pts[i], pts[i + 1], 6 * D, true);
      line(ctx, rgba(col, alpha), pts[i], pts[i + 1], 2 * D + .2, true);
    }
  }
  function pipe(ctx, p, slot, host, ct, flow) {
    const pts = lPath(p, [cx(host), cy(host)], [cx(slot), cy(slot)]), col = colorOf(ct);
    pipeLine(ctx, pts, col, ct.running ? .75 : .25);
    if (ct.running) runLight(ctx, pts, flow, col, 3, 3 * D, true);
  }
  function uplink(ctx, p, net, router, host, flow) {
    const col = net.alert ? RED : BLUE, pts = lPath(p, [cx(router), cy(router)], [cx(host), cy(host)]);
    pipeLine(ctx, pts, col, .75); runLight(ctx, pts, flow, col, 3, 3 * D, true);
  }
  function powerCable(ctx, p, unit, host, flow) {
    const pts = lPath(p, [cx(unit), cy(unit)], [cx(host), cy(host)]);
    for (let i = 0; i < pts.length - 1; i++) line(ctx, rgba(AC, .25), pts[i], pts[i + 1], 3 * D, true);
    runLight(ctx, pts, flow, AC, 1, .16 * p.u, false);
  }
  /** The host: a slab with a lit edge and three server racks, drawn at (0, 0) with side HS. */
  function host(ctx, p, alert, pulse) {
    const accent = alert ? RED : AC;
    glowDisc(ctx, p.o(HS / 2, HS / 2), HS * 1.3 * p.u, accent, .16 * pulse);
    slab(ctx, p, 0, 0, HS, .5, accent, true, pulse);
    [2.9, 2.5, 2.1].forEach((rh, i) => {
      const rx = .6 + i * 1.45;
      box(ctx, p, rx, .7, .5, 1.15, 3.8, rh, STRUCT);
      for (let k = 0; k < 5; k++) { const z = .5 + rh * (.2 + .15 * k); line(ctx, rgba(accent, .55), p.o(rx + .25, 4.5, z), p.o(rx + .85, 4.5, z), 2.2 * D + .2); }
    });
  }
  function drum(ctx, p, x, y, z, r, h, ring) {
    const rx = r * 1.2247 * p.u, ry = r * .7071 * p.u, b = p.o(x, y, z), t = p.o(x, y, z + h);
    const g = ctx.createLinearGradient(b[0] - rx, 0, b[0] + rx, 0);
    g.addColorStop(0, rgba(shade(STRUCT, .5))); g.addColorStop(.5, rgba(shade(STRUCT, .8))); g.addColorStop(1, rgba(shade(STRUCT, .55)));
    ctx.fillStyle = g; ctx.fillRect(b[0] - rx, t[1], 2 * rx, b[1] - t[1]);
    const oval = (c, fill, stroke, from = 0, to = Math.PI * 2) => {
      ctx.beginPath(); ctx.ellipse(c[0], c[1], rx, ry, 0, from, to);
      if (fill) { ctx.fillStyle = fill; ctx.fill(); }
      if (stroke) { ctx.strokeStyle = stroke; ctx.lineWidth = 1.5 * D + .2; ctx.stroke(); }
    };
    oval(b, rgba(shade(STRUCT, .55))); oval(t, rgba(STRUCT)); oval(t, null, ring);
    oval(p.o(x, y, z + h * .45), null, ring, 0, Math.PI);
  }
  /* Lezrag itself: a round two-step plinth and, floating over it, the glowing orb the app shows everywhere, lit from
     below, with a ring around it and a satellite on the ring. Red on a problem; grey and still when stopped. */
  function core(ctx, p, x, y, z, col, on, pulse, flow) {
    const tone = on ? col : SUB;
    drum(ctx, p, x, y, z, 1.45, .32, rgba(tone, .3));
    drum(ctx, p, x, y, z + .32, .95, .28, rgba(tone, on ? .85 : .3));
    const padTop = z + .6, c = p.o(x, y, padTop + 1.7), r = .72 * p.u, base = p.o(x, y, padTop);
    // its shadow on the plinth, and the light rising to it
    ctx.beginPath(); ctx.ellipse(base[0], base[1], r * .9, r * .3, 0, 0, Math.PI * 2); ctx.fillStyle = "rgba(0,0,0,.35)"; ctx.fill();
    if (on) {
      const g = ctx.createLinearGradient(0, c[1], 0, base[1]);
      g.addColorStop(0, rgba(tone, .3 * pulse)); g.addColorStop(1, rgba(tone, 0));
      ctx.fillStyle = g; ctx.fillRect(base[0] - r * .32, c[1], r * .64, base[1] - c[1]);
    }
    // the ring: a level circle around the orb (back half behind it, front half in front)
    const rx = 1.3 * 1.2247 * p.u, ry = 1.3 * .7071 * p.u, ringCol = rgba(tone, on ? .6 : .25);
    const arc = (from, to, w) => { ctx.beginPath(); ctx.ellipse(c[0], c[1], rx, ry, 0, from, to); ctx.strokeStyle = ringCol; ctx.lineWidth = w; ctx.stroke(); };
    const a = flow * Math.PI * 2, sat = [c[0] + rx * Math.cos(a), c[1] + ry * Math.sin(a)], front = Math.sin(a) > 0, satR = .13 * p.u;
    arc(Math.PI, Math.PI * 2, 1.6 * D);
    if (on && !front) dot(ctx, "rgba(255,255,255,.45)", satR, sat);
    // the orb: a soft halo, then the sphere lit from the upper left
    if (on) {
      const h = ctx.createRadialGradient(c[0], c[1], 0, c[0], c[1], r * 2.6);
      h.addColorStop(0, rgba(tone, .32 * pulse)); h.addColorStop(1, rgba(tone, 0));
      ctx.fillStyle = h; ctx.beginPath(); ctx.arc(c[0], c[1], r * 2.6, 0, Math.PI * 2); ctx.fill();
    }
    const hi = on ? tone.map(v => 255 + (v - 255) * .45) : shade(tone, 1.25);
    const o = ctx.createRadialGradient(c[0] - r * .35, c[1] - r * .4, 0, c[0] - r * .35, c[1] - r * .4, r * 1.55);
    o.addColorStop(0, rgba(hi)); o.addColorStop(.5, rgba(tone)); o.addColorStop(1, rgba(shade(tone, .4)));
    ctx.fillStyle = o; ctx.beginPath(); ctx.arc(c[0], c[1], r, 0, Math.PI * 2); ctx.fill();
    ctx.strokeStyle = "rgba(255,255,255,.08)"; ctx.lineWidth = 1; ctx.stroke();
    arc(0, Math.PI, 1.8 * D);
    if (on && front) { dot(ctx, rgba(tone, .35), satR * 2.2, sat); dot(ctx, "#fff", satR, sat); }
  }
  function mast(ctx, p, x, y, z, h, col, on) {
    const ln = rgba(hex("#b8bcc4"), .75), base = 1.1, topR = .25;
    const leg = (sx, sy, f) => { const r = base + (topR - base) * f; return p.o(x + sx * r, y + sy * r, z + h * f); };
    const legs = [[-1, -1], [1, -1], [1, 1], [-1, 1]];
    legs.forEach(([sx, sy]) => line(ctx, ln, leg(sx, sy, 0), leg(sx, sy, 1), 1.6 * D + .2));
    for (let l = 0; l <= 5; l++) {
      const f = l / 5;
      legs.forEach((a, i) => {
        const b = legs[(i + 1) % 4];
        line(ctx, rgba(hex("#b8bcc4"), .37), leg(a[0], a[1], f), leg(b[0], b[1], f), .6);
        if (l < 5) line(ctx, rgba(hex("#b8bcc4"), .26), leg(a[0], a[1], f), leg(b[0], b[1], (l + 1) / 5), .5);
      });
    }
    for (const f of [.62, .82]) { const r = 1.5 - f; line(ctx, ln, p.o(x - r * 1.6, y + r * 1.6, z + h * f), p.o(x + r * 1.6, y - r * 1.6, z + h * f), 1.4 * D + .2); }
    const tip = p.o(x, y, z + h + .2);
    if (on) dot(ctx, rgba(col, .25), 9 * D, tip);
    dot(ctx, rgba(on ? col : SUB), 3.5 * D, tip);
  }
  /** A container's platform and the building that hints at what it does. */
  function platform(ctx, p0, x0, y0, s0, ct, pulse, flow = 0) {
    const col = colorOf(ct), bad = !!ct.problem;
    slab(ctx, p0, x0, y0, s0, .35, col, bad, pulse);
    const k = s0 / 4, b0 = p0.o(x0, y0);
    const p = k === 1 ? p0 : new P(b0[0], b0[1], p0.u * k);
    const x = k === 1 ? x0 : 0, y = k === 1 ? y0 : 0, s = 4, z = .35 / k;
    const win = ct.running ? rgba(col, bad ? .8 : .5) : rgba(WHITE, .12), ww = 1.8 * D + .2;
    switch (kindOf(ct)) {
      case "WEB":
        [[.5, .6, 3.4], [2.2, .5, 2.4], [1, 2.3, 1.6]].forEach(([bx, by, bh]) => {
          box(ctx, p, x + bx, y + by, z, 1.3, 1.3, bh, STRUCT);
          for (let q = .4; q < bh - .2; q += .45) line(ctx, win, p.o(x + bx + .2, y + by + 1.3, z + q), p.o(x + bx + 1.1, y + by + 1.3, z + q), ww);
        });
        break;
      case "APP":
        box(ctx, p, x + .5, y + .6, z, 3, 1.6, 2.4, STRUCT);
        box(ctx, p, x + .9, y + 2.5, z, 2.2, 1, 1.2, STRUCT);
        for (let q = 0; q < 4; q++) line(ctx, win, p.o(x + .8, y + 2.2, z + .5 + q * .45), p.o(x + 3.2, y + 2.2, z + .5 + q * .45), ww);
        break;
      case "STORAGE":
        [[.6, .6], [2.2, .6], [.6, 2.2], [2.2, 2.2]].forEach(([bx, by]) => drum(ctx, p, x + bx + .6, y + by + .6, z, .6, 1.6, win));
        break;
      case "BUILD":
        box(ctx, p, x + .4, y + .8, z, 3.2, 2.4, 1.2, STRUCT);
        box(ctx, p, x + .4, y + .8, z + 1.2, 3.2, .8, .45, shade(STRUCT, 1.1));
        for (let q = 0; q < 5; q++) line(ctx, win, p.o(x + .7 + q * .6, y + 3.2, z + .3), p.o(x + .7 + q * .6, y + 3.2, z + .9), 2 * D + .2);
        break;
      case "LEZRAG": core(ctx, p, x + s / 2, y + s / 2, z, col, ct.running, pulse, flow); break;
      case "LAB":
        box(ctx, p, x + .4, y + .5, z, 1.4, 1.4, 2.6, STRUCT);
        for (let q = .4; q < 2.4; q += .45) line(ctx, win, p.o(x + .6, y + 1.9, z + q), p.o(x + 1.6, y + 1.9, z + q), ww);
        drum(ctx, p, x + 2.9, y + 1.2, z, .6, 1.4, win);
        box(ctx, p, x + .6, y + 2.4, z, 2.8, 1.2, .9, STRUCT);
        for (let j = 0; j < 4; j++) line(ctx, win, p.o(x + .9 + j * .6, y + 3.6, z + .25), p.o(x + .9 + j * .6, y + 3.6, z + .65), 2 * D + .2);
        break;
      default: box(ctx, p, x + 1, y + 1, z, 2, 2, 2, STRUCT);
    }
  }
  /** Text on a right face (x fixed) centred at (y, z), leaning with the face. */
  function isoText(ctx, p, x, y, z, text, col, size) {
    const c = p.o(x, y, z), px = size * p.u;
    ctx.save(); ctx.translate(c[0], c[1]); ctx.transform(.866, -.5, 0, 1, 0, 0);
    ctx.font = `700 ${px}px system-ui, -apple-system, sans-serif`; ctx.textAlign = "center";
    ctx.fillStyle = rgba(col); ctx.shadowColor = rgba(col); ctx.shadowBlur = .3 * px;
    ctx.fillText(text, 0, .35 * px); ctx.restore();
  }
  function fanTurnMs(hw) {
    const base = { quiet: 3600, balanced: 1500, performance: 650 }[hw.profile] || 1500;
    return base * (hw.cpuC >= 85 ? .5 : hw.cpuC >= 70 ? .75 : 1);
  }
  /** The power & cooling unit: a dark cabinet, the readouts on its right face, a big fan on its left. */
  function powerUnit(ctx, p, sl, hw, spin, pulse) {
    const { x, y, s } = sl, h = s * .8;
    slab(ctx, p, x - .3, y - .3, s + .6, .3, AC, true, pulse);
    box(ctx, p, x, y, .3, s, s, h, hex("#34373d"));
    const x1 = x + s, y1 = y + s, z0 = .3, z1 = .3 + h;
    for (let k = 1; k <= 3; k++) { const yy = y + s * k / 4; line(ctx, "rgba(0,0,0,.35)", p.o(x + .4, yy, z1), p.o(x1 - .4, yy, z1), 2 * D); }
    const m = .3;
    poly(ctx, [p.o(x1, y + m, z0 + m), p.o(x1, y1 - m, z0 + m), p.o(x1, y1 - m, z1 - m), p.o(x1, y + m, z1 - m)], "#0e1013", rgba(AC, .45), 1.5 * D + .2);
    if (hw) {
      const heat = hw.cpuC >= 85 ? RED : hw.cpuC >= 70 ? AMBER : AC, ym = y + s / 2, zm = z0 + h / 2;
      isoText(ctx, p, x1, ym, zm + h * .16, `⚡ ${Math.round(hw.watts)} W`, AC, .17 * s);
      isoText(ctx, p, x1, ym, zm - h * .22, `${Math.round(hw.cpuC)}°C`, heat, .17 * s);
    }
    const fx = x + s / 2, zc = z0 + h / 2, r = Math.min(s, h) * .38;
    const rim = Array.from({ length: 41 }, (_, i) => { const a = i / 40 * 2 * Math.PI; return p.o(fx + r * Math.cos(a), y1, zc + r * Math.sin(a)); });
    poly(ctx, rim, "#111316", rgba(AC, .35), 1.5 * D + .2);
    const blade = hw ? rgba(AC, .8) : rgba(WHITE, .25), hub = p.o(fx, y1, zc);
    const at = (a, k) => p.o(fx + k * r * Math.cos(a), y1, zc + k * r * Math.sin(a));
    for (let b = 0; b < 5; b++) { const a0 = (spin + b * 72) * Math.PI / 180, a1 = a0 + .6; poly(ctx, [hub, at(a0, .9), at((a0 + a1) / 2, .95), at(a1, .9)], blade); }
    dot(ctx, "#34373d", .14 * s * p.u, hub);
  }
  /** The home router, antennas and Wi-Fi waves, and the home devices beside it; at (0, 0) with side RS. */
  function router(ctx, p, net, pulse) {
    const col = net.alert ? RED : BLUE;
    slab(ctx, p, 0, 0, RS, .3, col, true, pulse);
    const z = .3;
    box(ctx, p, .5, .9, z, 2.2, 1.4, .55, STRUCT);
    for (let k = 0; k < 5; k++) dot(ctx, rgba(col, k < 4 ? .9 : .35), 2.4 * D, p.o(.85 + k * .38, 2.3, z + .3));
    const ln = rgba(hex("#b8bcc4"), .8);
    for (const ax of [.8, 2.4]) { line(ctx, ln, p.o(ax, 1.1, z + .55), p.o(ax, 1.1, z + 2), 2.2 * D + .2, true); dot(ctx, rgba(col), 2.6 * D, p.o(ax, 1.1, z + 2)); }
    const c = p.o(1.6, 1.1, z + 1.6);
    for (let k = 1; k <= 3; k++) {
      ctx.beginPath(); ctx.arc(c[0], c[1], k * .55 * p.u, 225 * Math.PI / 180, 315 * Math.PI / 180);
      ctx.strokeStyle = rgba(col, (.75 - k * .18) * pulse); ctx.lineWidth = 2.2 * D + .2; ctx.lineCap = "round"; ctx.stroke();
    }
    PUCKS.slice(0, Math.min(net.devices, PUCKS.length)).forEach(([x, y], i) => {
      const on = i < net.online;
      line(ctx, rgba(col, on ? .3 : .1), p.o(RS, y + .27, .05), p.o(x, y + .27, .05), .6);
      box(ctx, p, x, y, 0, .55, .55, .22, on ? hex("#3b4048") : SLAB);
      if (on) { const t = p.o(x + .27, y + .27, .22); dot(ctx, rgba(col, .25), 6 * D, t); dot(ctx, rgba(col), 2.4 * D, t); }
    });
  }

  /* the camera's easing: Android's standard "fast out, slow in" curve */
  function bezier(x1, y1, x2, y2) {
    const f = (t, a, b) => 3 * a * t * (1 - t) ** 2 + 3 * b * t * t * (1 - t) + t ** 3;
    return x => { if (x <= 0) return 0; if (x >= 1) return 1; let lo = 0, hi = 1; for (let i = 0; i < 24; i++) { const m = (lo + hi) / 2; f(m, x1, x2) < x ? lo = m : hi = m; } return f((lo + hi) / 2, y1, y2); };
  }
  const fastOutSlowIn = bezier(.4, 0, .2, 1);

  /* ---------- the scene ---------- */
  class Scene {
    /** [root]: the element to fill. [onPick](key): a building or its card was clicked ("host", "router", "power",
     *  "ct:<vmid>"). [dstY]: how far down the box a focused building settles (0..1). */
    constructor(root, { onPick, dstY = .3, labels, top = 0 }) {
      this.root = root; this.onPick = onPick; this.dstY = dstY; this.L = labels; this.top = top;   // [top]: room kept free over the drawing
      root.innerHTML = `<canvas class="scene-canvas"></canvas><div class="scene-cards"></div>
        <div class="scene-btns"><button class="scene-btn" data-z="in" data-pop="6" title="${labels.zoomIn}">+</button>
        <button class="scene-btn" data-z="out" data-pop="7" title="${labels.zoomOut}">−</button>
        <button class="scene-btn" data-z="fit" data-pop="8" title="${labels.fit}">⌖</button></div>`;
      this.canvas = root.querySelector("canvas"); this.ctx = this.canvas.getContext("2d");
      this.cardsEl = root.querySelector(".scene-cards"); this.btns = root.querySelector(".scene-btns");
      this.data = { hostName: "", hostAlert: false, cts: [], net: null, hw: null };
      this.cards = {}; this.sizes = {};
      this.zoom = 1; this.pan = [0, 0];                 // the owner's own view, kept while a building is focused
      this.cam = { z: 1, pan: [0, 0] };                 // what is drawn
      this.focusKey = null; this.fk = 0; this.anim = null;
      this.t0 = performance.now(); this.spin = 0; this.lastT = this.t0;
      this.btns.onclick = e => {
        const b = e.target.closest("[data-z]"); if (!b || this.focusKey) return;
        const z = b.dataset.z;
        if (z === "fit") { this.zoom = 1; this.pan = [0, 0]; }
        else { const nz = z === "in" ? Math.min(MAX_ZOOM, this.zoom * 1.3) : Math.max(MIN_ZOOM, this.zoom / 1.3); this.pan = this.pan.map(v => v * nz / this.zoom); this.zoom = nz; }
        this.btns.querySelector('[data-z="fit"]').classList.toggle("on", this.zoom !== 1 || this.pan[0] || this.pan[1]);
      };
      this.cardsEl.onclick = e => { const c = e.target.closest("[data-key]"); if (c && this.unfocusK() > .5) this.onPick(c.dataset.key); };
      this.bindPointer();
      this.ro = new ResizeObserver(() => this.resize()); this.ro.observe(root); this.resize();
      const tick = () => { if (!root.isConnected) { this.ro.disconnect(); return; } this.frame(); requestAnimationFrame(tick); };
      requestAnimationFrame(tick);
    }
    resize() {
      const r = this.root.getBoundingClientRect(), dpr = window.devicePixelRatio || 1;
      this.w = r.width; this.h = r.height;
      this.canvas.width = Math.round(r.width * dpr); this.canvas.height = Math.round(r.height * dpr);
      this.canvas.style.width = r.width + "px"; this.canvas.style.height = r.height + "px"; this.dpr = dpr;
    }
    setData(d) {
      Object.assign(this.data, d);
      const want = new Set();
      const card = (key, title, rows, col) => {
        want.add(key);
        let el = this.cards[key];
        if (!el) { el = document.createElement("div"); el.className = "scard"; el.dataset.key = key; this.cardsEl.append(el); this.cards[key] = el; }
        const html = `<div class="scard-t"><i style="background:${rgba(col)}"></i><b>${esc(title)}</b></div>${rows.map(r => Array.isArray(r)
          ? `<div class="scard-r"><span>${esc(r[0])}</span><b>${esc(r[1])}</b></div>` : `<div class="scard-r bad"><span>${esc(r)}</span></div>`).join("")}`;
        if (el._html !== html) { el._html = html; el.innerHTML = html; el.classList.toggle("bad", col === RED); this.sizes[key] = [el.offsetWidth, el.offsetHeight]; }
      };
      const L = this.L;
      this.data.cts.forEach(ct => card("ct:" + ct.vmid, ct.name, ct.problem ? [ct.problem.slice(0, 30), [L.id, "#" + ct.vmid]]
        : [[L.ram, ct.ramPct + "%"], [L.disk, ct.diskPct + "%"]], colorOf(ct)));
      const n = this.data.net;
      if (n) card("router", L.network, [n.alert ? L.secAlert : [L.online, `${n.online} / ${n.devices}`], [L.traffic, `↓ ${n.down}/s ↑ ${n.up}/s`]], n.alert ? RED : BLUE);
      Object.keys(this.cards).forEach(k => { if (!want.has(k)) { this.cards[k].remove(); delete this.cards[k]; } });
    }
    /* where everything stands */
    layout() {
      const { cts, net, hw } = this.data, pr = preset(cts.length), auto = pr.place(cts);
      const keys = ["host", ...(net ? ["router"] : []), ...(hw ? ["power"] : []), ...cts.map(c => "ct:" + c.vmid)];
      const spots = Object.fromEntries(keys.map(k => [k, auto[k]]));
      return { pr, keys, spots, lo: 0, hi: W };
    }
    base() { const p = projection(this.w, this.h - this.top); p.cy += this.top; return p; }
    /** The point a focused building is framed by, and the zoom it gets. */
    target(key, lay, base) {
      const s = lay.spots[key]; if (!s) return null;
      const ct = this.data.cts.find(c => "ct:" + c.vmid === key);
      const q = base.o(cx(s), cy(s), (ct ? topOf(kindOf(ct)) : 2) * s.s / 8);
      const z = Math.min(4.5, Math.max(1.3, Math.min(.34 * this.w, .46 * this.h) / (1.732 * s.s * base.u)));
      return { q, z };
    }
    unfocusK() { return 1 - Math.min(1, this.fk * 1.6); }
    focus(key) {
      if (key === this.focusKey && !this.anim) return;
      this.anim = { to: key, from: this.focusKey, t0: performance.now(), dur: 850, z0: this.cam.z, pan0: [...this.cam.pan], fk0: this.fk };
      this.focusKey = key;
    }
    unfocus() {
      if (!this.focusKey) return;
      this.anim = { to: null, from: this.focusKey, t0: performance.now(), dur: 750, z0: this.cam.z, pan0: [...this.cam.pan], fk0: this.fk };
    }
    /** Move the camera: the building being flown to glides to its place while the zoom grows evenly. */
    camera(lay, base) {
      const c = [this.w / 2, this.h / 2], a = this.anim;
      const steady = key => {
        if (!key) return { z: this.zoom, pan: this.pan };
        const t = this.target(key, lay, base); if (!t) return { z: this.zoom, pan: this.pan };
        const dst = [this.w / 2, this.h * this.dstY];
        return { z: t.z, pan: [dst[0] - c[0] - (t.q[0] - c[0]) * t.z, dst[1] - c[1] - (t.q[1] - c[1]) * t.z] };
      };
      if (!a) { this.cam = steady(this.focusKey); return; }
      const k = Math.min(1, (performance.now() - a.t0) / a.dur), e = fastOutSlowIn(k);
      const end = steady(a.to);
      // the point that has to land: the building being flown to, or (flying home) the one being left
      const t = this.target(a.to || a.from, lay, base);
      if (!t) { this.cam = end; this.anim = null; return; }
      const z = a.z0 * Math.pow(end.z / a.z0, e);
      const at0 = [c[0] + (t.q[0] - c[0]) * a.z0 + a.pan0[0], c[1] + (t.q[1] - c[1]) * a.z0 + a.pan0[1]];
      const at1 = [c[0] + (t.q[0] - c[0]) * end.z + end.pan[0], c[1] + (t.q[1] - c[1]) * end.z + end.pan[1]];
      const at = [at0[0] + (at1[0] - at0[0]) * e, at0[1] + (at1[1] - at0[1]) * e];
      this.cam = { z, pan: [at[0] - c[0] - (t.q[0] - c[0]) * z, at[1] - c[1] - (t.q[1] - c[1]) * z] };
      this.fk = a.fk0 + ((a.to ? 1 : 0) - a.fk0) * e;
      if (k >= 1) { this.anim = null; this.fk = a.to ? 1 : 0; if (!a.to) this.focusKey = null; }
    }
    bindPointer() {
      let down = null;
      const pos = e => { const r = this.root.getBoundingClientRect(); return [e.clientX - r.left, e.clientY - r.top]; };
      this.root.addEventListener("pointerdown", e => {
        if (e.button !== 0 || e.target.closest(".scene-btns, .scard")) return;
        down = { at: pos(e), last: pos(e), moved: false, id: e.pointerId };
      });
      window.addEventListener("pointermove", e => {
        if (!this.root.isConnected) return;
        const at = pos(e);
        if (down && down.id === e.pointerId) {
          const dx = at[0] - down.last[0], dy = at[1] - down.last[1];
          if (!down.moved && Math.hypot(at[0] - down.at[0], at[1] - down.at[1]) > 5) down.moved = true;
          if (down.moved && !this.focusKey && this.zoom > 1.01) { this.pan = [this.pan[0] + dx, this.pan[1] + dy]; this.root.classList.add("panning"); }
          down.last = at;
        } else if (this.p && e.target.closest && this.root.contains(e.target) && !e.target.closest(".scene-btns, .scard")) {
          const k = hitTest(this.p, this.spots, at);
          this.root.style.cursor = k && k !== this.focusKey ? "pointer" : this.zoom > 1.01 && !this.focusKey ? "grab" : "";
        }
      });
      window.addEventListener("pointerup", e => {
        if (!down || down.id !== e.pointerId) return;
        const d = down; down = null; this.root.classList.remove("panning");
        if (d.moved || !this.p) return;
        const k = hitTest(this.p, this.spots, d.at);
        if (k && k !== this.focusKey) this.onPick(k);
      });
      // pinch on a trackpad (or ctrl + wheel) zooms about the pointer
      this.root.addEventListener("wheel", e => {
        if (!e.ctrlKey || this.focusKey) return;
        e.preventDefault();
        const at = pos(e), nz = Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, this.zoom * Math.exp(-e.deltaY * .01))), k = nz / this.zoom;
        const c = [this.w / 2, this.h / 2];
        this.pan = [at[0] + (c[0] + this.pan[0] - at[0]) * k - c[0], at[1] + (c[1] + this.pan[1] - at[1]) * k - c[1]];
        this.zoom = nz;
      }, { passive: false });
    }
    frame() {
      const now = performance.now(), { w, h } = this;
      if (!w || !h) return;
      const ctx = this.ctx, d = this.data, lay = this.layout(), base = this.base();
      this.camera(lay, base);
      const p = zoomed(base, w, h, this.cam.z, this.cam.pan);
      this.p = p; this.spots = lay.spots;
      const flow = ((now - this.t0) % 2600) / 2600;
      const pulse = .6 + .4 * (.5 - .5 * Math.cos(((now - this.t0) % 3000) / 3000 * 2 * Math.PI));
      if (d.hw) this.spin = (this.spin + (now - this.lastT) / fanTurnMs(d.hw) * 360) % 360;
      this.lastT = now;
      const { spots, keys, lo, hi } = lay, hostS = spots.host, focus = this.focusKey, fk = this.fk, unfocus = this.unfocusK();
      const byKey = Object.fromEntries(d.cts.map(c => ["ct:" + c.vmid, c]));

      // the opening scan: a glowing front grows from the host out to the floor's edges, showing what it passes
      const scan = Intro.progress(INTRO_SCAN, INTRO_SCAN_MS), revealing = scan < 1;
      const scanMax = Math.max(cx(hostS) - lo, hi - cx(hostS), cy(hostS) - lo, hi - cy(hostS)) + .8;
      const scanR = (1 - (1 - scan) ** 3) * scanMax;
      const revealOf = s => !revealing || !s ? 1 : Math.min(1, Math.max(0, (scanR - Math.max(Math.abs(cx(s) - cx(hostS)), Math.abs(cy(s) - cy(hostS)))) / 2.4));
      const diamond = (r, x0 = lo, x1 = hi) => {
        const a = Math.max(x0, cx(hostS) - r), b = Math.min(x1, cx(hostS) + r), c = Math.max(x0, cy(hostS) - r), e = Math.min(x1, cy(hostS) + r);
        ctx.beginPath(); [[a, c], [b, c], [b, e], [a, e]].forEach(([x, y], i) => { const q = p.o(x, y); i ? ctx.lineTo(q[0], q[1]) : ctx.moveTo(q[0], q[1]); }); ctx.closePath();
      };

      ctx.setTransform(this.dpr, 0, 0, this.dpr, 0, 0);
      ctx.clearRect(0, 0, w, h);
      const ground = () => {
        floor(ctx, p, lo, hi);
        if (d.hw) powerCable(ctx, p, spots.power, hostS, flow);
        if (d.net) uplink(ctx, p, d.net, spots.router, hostS, flow);
        d.cts.forEach(ct => pipe(ctx, p, spots["ct:" + ct.vmid], hostS, ct, flow));
      };
      if (revealing) { if (scanR > .01) { ctx.save(); diamond(scanR); ctx.clip(); ground(); ctx.restore(); } }
      else ground();

      // back to front, so nearer buildings cover farther ones
      [...keys].sort((a, b) => depth(spots[a]) - depth(spots[b])).forEach(k => {
        const s = spots[k], a = revealOf(s);
        if (a <= 0) return;
        const dim = focus && k !== focus ? 1 - .75 * fk : 1;
        const draw = () => {
          if (k === "host") host(ctx, local(p, s, HS), d.hostAlert, pulse);
          else if (k === "router") router(ctx, local(p, s, RS), d.net, pulse);
          else if (k === "power") powerUnit(ctx, p, s, d.hw, this.spin, pulse);
          else platform(ctx, p, s.x, s.y, s.s, byKey[k], pulse, flow);
        };
        if (k === focus && fk > 0) poly(ctx, quad(p, s, .03), rgba(AC, .16 * fk), rgba(AC, .9 * fk), 2.5 * D + .4);
        if (a >= 1 && dim >= 1) { draw(); return; }
        if (a < 1) { const fl = 4 * a * (1 - a); poly(ctx, quad(p, s, .03), rgba(AC, .22 * fl), rgba(AC, .8 * fl), 2 * D + .3); }
        ctx.save(); ctx.globalAlpha = a * dim; ctx.translate(0, (1 - a) * (1 - a) * 1.4 * p.u); draw(); ctx.restore();
      });

      // the scan's front: a bright line with a soft glow, kept on the floor
      if (revealing && scanR > .05) {
        const fade = 1 - Math.min(1, Math.max(0, (scan - .82) / .18));
        ctx.save(); diamond(999); ctx.clip();
        ctx.save(); diamond(scanR, -999, 999); ctx.clip();
        [[1.6 * p.u, .16], [4 * p.u, .1]].forEach(([sw, al]) => { diamond(scanR, -999, 999); ctx.strokeStyle = rgba(AC, al * fade); ctx.lineWidth = sw; ctx.stroke(); });
        ctx.restore();
        ctx.lineJoin = "round";
        [[22, .05], [12, .12], [5, .32], [2, 1]].forEach(([sw, al]) => { diamond(scanR, -999, 999); ctx.strokeStyle = rgba(AC, al * fade); ctx.lineWidth = sw * D * 1.2; ctx.stroke(); });
        ctx.restore();
      }

      // the cards: next to their buildings, pushed apart, each with a line down to it
      const rs = spots.router, rk = (rs?.s ?? RS) / RS;
      const cardReveal = key => Math.min(1, Math.max(0, (revealOf(spots[key]) - .5) * 2)) * unfocus;
      const plans = d.cts.map((ct, i) => {
        const k = "ct:" + ct.vmid, s = spots[k];
        const [below, lean] = lay.pr.card(i) || cardRule(s, hostS);
        const top = p.o(cx(s), cy(s), .35 + topOf(kindOf(ct)) * s.s / 4);
        return { key: k, anchor: below ? p.o(s.x + s.s, s.y + s.s, 0) : top, below, lean };
      });
      if (rs && d.net) plans.push({ key: "router", anchor: p.o(cx(rs), rs.y + rk, 2.5 * rk), below: false, lean: .62 });
      const rects = nearRects(plans, this.sizes, w, h, this.cam.z <= 1.01, this.top * unfocus);
      plans.forEach(pl => {
        const r = rects[pl.key], el = this.cards[pl.key];
        if (!r || !el) return;
        if (!this.sizes[pl.key]?.[0]) this.sizes[pl.key] = [el.offsetWidth, el.offsetHeight];
        const a = cardReveal(pl.key);
        el.style.transform = `translate(${Math.round(r.x)}px, ${Math.round(r.y + (1 - a) * 18)}px)`;
        el.style.opacity = a; el.style.pointerEvents = a > .5 ? "" : "none";
        if (!r.w || a < 1) return;
        const q = [Math.min(r.x + r.w, Math.max(r.x, pl.anchor[0])), Math.min(r.y + r.h, Math.max(r.y, pl.anchor[1]))];
        if (q[0] !== pl.anchor[0] || q[1] !== pl.anchor[1]) line(ctx, rgba(WHITE, .25), q, pl.anchor, 1);
        dot(ctx, rgba(AC, .9), 2.2, pl.anchor);
      });
      this.btns.style.opacity = unfocus; this.btns.style.pointerEvents = unfocus > .5 ? "" : "none";
    }
  }
  return { Scene };
})();
