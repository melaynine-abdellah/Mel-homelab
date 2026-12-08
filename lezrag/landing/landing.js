/* Lezrag's landing page: English and Arabic, the console's isometric server room on sample data, a scripted chat
   that replays what the real agent does (tool calls, then an answer, approvals for changes), and scroll reveals.
   No server and no network calls: everything here is sample data. Loaded after fx.js and scene.js. */
"use strict";

const $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];
const esc = s => String(s ?? "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const sleep = ms => new Promise(r => setTimeout(r, ms));
const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;

/* ---------- language: English by default, Arabic right to left; the choice is kept ---------- */
let LANG = "en";
try { LANG = localStorage.getItem("lezrag.lang") || (navigator.language || "").startsWith("ar") && "ar" || "en"; } catch { /* private mode */ }
const L = (en, ar) => LANG === "ar" ? ar : en;
function applyLang() {
  document.documentElement.lang = LANG; document.documentElement.dir = LANG === "ar" ? "rtl" : "ltr";
  $$("[data-ar]").forEach(el => { if (el._en == null) el._en = el.innerHTML; el.innerHTML = LANG === "ar" ? el.dataset.ar : el._en; });
  $$("[data-ar-alt]").forEach(el => { if (el._en == null) el._en = el.alt; el.alt = LANG === "ar" ? el.dataset.arAlt : el._en; });
  $$("[data-ar-title]").forEach(el => { if (el._en == null) el._en = el.title; el.title = LANG === "ar" ? el.dataset.arTitle : el._en; });
  $("#langBtn").innerHTML = LANG === "ar" ? `<small>EN</small><span>English</span>` : `<small>ع</small><span>العربية</span>`;
  document.title = L("Lezrag · the AI that runs the server", "لزرگ · الذكاء الذي يدير السيرفر");
}
$("#langBtn").onclick = () => {
  LANG = LANG === "ar" ? "en" : "ar";
  try { localStorage.setItem("lezrag.lang", LANG); } catch { /* fine */ }
  applyLang(); room.relabel(); chat.reset(); layers.relabel(); rows(); statement(); statementScroll(); figPins(); voicePins(); closeMenu(); racksStart();
};

/* ---------- the logos (fx.js snaps them) ---------- */
["#mark", "#chatLogo", "#footLogo"].forEach(s => { $(s).innerHTML = logoSvg(); });
setTimeout(() => snapLogo($("#mark svg")), 500);

/* ---------- the pill menu ---------- */
const menuBtn = $("#menuBtn"), menu = $("#menu");
function closeMenu() { menu.hidden = true; menuBtn.setAttribute("aria-expanded", "false"); }
menuBtn.onclick = () => { const open = menu.hidden; menu.hidden = !open; menuBtn.setAttribute("aria-expanded", String(open)); };
$$("a", menu).forEach(a => a.addEventListener("click", closeMenu));
document.addEventListener("keydown", e => { if (e.key === "Escape" && !menu.hidden) closeMenu(); });
document.addEventListener("click", e => { if (!menu.hidden && !menu.contains(e.target) && !menuBtn.contains(e.target)) closeMenu(); });

/* ---------- icons for the four layers ---------- */
const ICON = {
  watch: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12z"/><circle cx="12" cy="12" r="3"/></svg>`,
  understand: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="10.5" cy="10.5" r="6.5"/><path d="M15.5 15.5 21 21M8 10.5h5M10.5 8v5"/></svg>`,
  act: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3 4 6v6c0 4.5 3.4 7.8 8 9 4.6-1.2 8-4.5 8-9V6l-8-3z"/><path d="m8.5 12 2.5 2.5 4.5-5"/></svg>`,
  call: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M5 3h3.5l1.8 4.5-2.3 1.4a11 11 0 0 0 7.1 7.1l1.4-2.3L21 15.5V19a2 2 0 0 1-2 2A17 17 0 0 1 3 5a2 2 0 0 1 2-2z"/></svg>`,
};
const LAYERS = () => [
  { icon: "watch", name: L("Watch", "يراقب"), text: L("Every minute a small monitor reads the host, the containers, the network and the power, without an LLM. When a state changes, it raises an alert.", "كل دقيقة يقرأ مراقب صغير المضيف والحاويات والشبكة والطاقة، دون نموذج لغوي. حين تتغيّر حالة، يطلق تنبيهاً."), link: "#every" },
  { icon: "understand", name: L("Understand", "يفهم"), text: L("Lezrag reads before it speaks: status, logs, failed units, snapshots. Sixty-one tools, and each answer is built from what they return.", "يقرأ لزرگ قبل أن يتكلم: الحالة والسجلات والوحدات المتعطلة واللقطات. إحدى وستون أداة، وكل جواب مبني على ما تعيده."), link: "#try" },
  { icon: "act", name: L("Act", "يتصرف"), text: L("Reading runs on its own. A reversible change waits for your approval; a destructive one waits too, one at a time, after a snapshot.", "القراءة تعمل وحدها. التغيير القابل للتراجع ينتظر موافقتك، والمدمّر ينتظر أيضاً، واحداً تلو الآخر، بعد لقطة."), link: "#try" },
  { icon: "call", name: L("Call", "يتصل"), text: L("When something critical breaks, your phone rings. Lezrag reads the alert aloud and keeps talking hands-free; cut in at any moment.", "حين يتعطل شيء مهم، يرنّ هاتفك. يقرأ لزرگ التنبيه بصوته ويستمر الحديث دون يدين؛ قاطعه متى شئت."), link: "#call" },
];

/* ---------- the layers: the camera travels the white world; the card on the left follows ---------- */
const layers = (() => {
  const card = $("#layerCard"), dots = $$("#layerDots li");
  let cur = 0, t = 0;
  function show(i, now) {
    const l = LAYERS()[i]; if (!l) return;
    const put = () => {
      $("#layerIcon").innerHTML = ICON[l.icon]; $("#layerName").textContent = l.name;
      $("#layerNum").textContent = L(`Layer ${i + 1}.0`, `الطبقة ${i + 1}.0`); $("#layerText").textContent = l.text;
      dots.forEach((d, j) => d.classList.toggle("on", j === i)); card.classList.remove("out");
    };
    clearTimeout(t);
    if (now || calm) { put(); return; }
    card.classList.add("out"); t = setTimeout(put, 300);
  }
  ["#layerIcon", "#layerName", "#layerNum", "#layerText"].forEach(s => $(s).classList.add("swap"));
  return {
    start() { show(0, true); new World.Scene($("#layers"), $("#world"), $$("#pins .pin"), i => { cur = i; show(i); }, card); },
    relabel() { show(cur, true); },
  };
})();

/* ---------- the index rows: a rule with a notch, drawn in, then the words ---------- */
function rows() {
  const arrow = LANG === "ar" ? "←" : "→";
  $("#rows").innerHTML = LAYERS().map((l, i) => `<li class="row${rowsSeen.has(i) ? " in" : ""}" data-i="${i}">
    <span class="sq">${ICON[l.icon]}</span><span class="r1"></span><span class="r2"></span><span class="r3"></span>
    <h3>${esc(l.name)}</h3><span class="n mono">${i + 1}.0</span>
    <div class="d"><b><span>${esc(l.name)}</span><a href="${l.link}" aria-label="${esc(L("See it", "شاهده"))}">${arrow}</a></b><p>${esc(l.text)}</p></div></li>`).join("");
  if (calm || !("IntersectionObserver" in window)) { $$("#rows .row").forEach(r => r.classList.add("in")); return; }
  const io = new IntersectionObserver(es => es.forEach(e => {
    if (e.isIntersecting) { e.target.classList.add("in"); rowsSeen.add(+e.target.dataset.i); io.unobserve(e.target); }
  }), { threshold: .35 });
  $$("#rows .row").forEach(r => io.observe(r));
}
const rowsSeen = new Set();

/* ---------- the statement lights word by word as it scrolls up ---------- */
function statement() {
  const p = $(".statement");
  p.innerHTML = p.textContent.trim().split(/\s+/).map(w => `<span class="w">${esc(w)}</span>`).join(" ");
  if (calm) $$(".w", p).forEach(w => w.classList.add("on"));
}
function statementScroll() {
  const p = $(".statement"), ws = $$(".w", p); if (!ws.length || calm) return;
  const r = p.getBoundingClientRect(), k = Math.min(1, Math.max(0, (innerHeight * .85 - r.top) / (r.height + innerHeight * .3)));
  const n = Math.round(k * ws.length); ws.forEach((w, i) => w.classList.toggle("on", i < n));
}

/* ---------- in figures: rows of cabinets, Lezrag's numbers pinned over them ---------- */
const SERVER = `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><rect x="4" y="4" width="16" height="7" rx="1.5"/><rect x="4" y="13" width="16" height="7" rx="1.5"/><path d="M8 7.5h4M8 16.5h4"/></svg>`;
const FIGS = () => [
  [12.5, 2.75, -15.1, "Qwen3.5-2B", L("a model of its own, trained on its runs", "نموذج خاص به، مدرَّب على عمله")],
  [8.75, 2.75, -9.9, "👍 / 👎", L("every answer rated becomes training data", "كل جواب مُقيَّم يصبح بيانات تدريب")],
  [12.5, 2.75, -4.7, L("1 in 10", "1 من 10"), L("runs kept aside to test it", "تشغيلات تُحفظ جانباً لاختباره")],
  [5, 2.75, -4.7, "0.9 GB", L("of RAM for the model on the server", "ذاكرة للنموذج على السيرفر")],
  [10, 2.75, .5, L("~2 s", "~2 ث"), L("a tool call, once the prompt is cached", "لاستدعاء أداة بعد تخزين الموجّه")],
  [7.5, 2.75, .5, L("Offline", "دون إنترنت"), L("answers with no quota and no internet", "يجيب بلا حصص ولا إنترنت")],
  [3.75, 2.75, .5, L("3 models", "3 نماذج"), L("cloud, server or phone, switched in the app", "سحابي أو على السيرفر أو الهاتف")],
  [1.25, 2.75, .5, "HTTPS", L("public apps through a tunnel, real certificate", "تطبيقات عامة عبر نفق وشهادة حقيقية")],
];
function figPins() {
  $("#rpins").innerHTML = FIGS().map(([x, y, z, b, s]) => `<div class="rpin" data-x="${x}" data-y="${y}" data-z="${z}"><i class="ic">${SERVER}</i><div class="rl"><b class="mono">${esc(b)}</b><span class="mono">${esc(s)}</span></div></div>`).join("");
}

/* ---------- the call: a sound wave played by the scroll ----------
   Lezrag's voice is a teal ribbon, yours a white one. The scroll plays a 42-second call: the ring, Lezrag reading
   the alert, your "mm-hmm", you cutting in (it stops within 0.7 s), the 0.3 s pause, tools running, the fingerprint,
   the hang-up. Subtitles show what is said; the clock, the ruler and its marks are the timeline. Before the call
   starts the wave idles and follows the pointer; a click sends a ripple along it. */
const CALL_LEN = 42;
const EVENTS = () => [
  { at: 0, v: L("Ring", "رنين"), t: L("It rings like a real call", "يرنّ كمكالمة حقيقية"), d: L("The app rings like an incoming call, even with the phone locked.", "يرنّ التطبيق كمكالمة واردة، حتى والهاتف مقفل.") },
  { at: 3, v: L("Voice", "صوت"), t: L("Lezrag reads the alert", "لزرگ يقرأ التنبيه"), d: L("It says what broke and what it has already checked.", "يقول ما الذي تعطّل وما الذي فحصه بالفعل.") },
  { at: 9.8, v: "mm-hmm", t: L("A short “mm-hmm”", "«أها» قصيرة"), d: L("A short sound from you doesn't stop it; it goes on.", "صوت قصير منك لا يوقفه؛ يكمل.") },
  { at: 15, v: "0.7 s", t: L("You cut in", "تقاطعه"), d: L("It listens while it talks, and stops within 0.7 s when you start speaking.", "يسمع وهو يتكلم، ويتوقف خلال 0.7 ث حين تبدأ الكلام.") },
  { at: 19.6, v: "0.3 s", t: L("A pause, then your words", "وقفة، ثم كلامك"), d: L("After 0.3 s of silence, what you said goes to the model.", "بعد 0.3 ث من الصمت، يذهب ما قلته إلى النموذج.") },
  { at: 25, v: L("61 tools", "61 أداة"), t: L("It acts during the call", "يتصرف أثناء المكالمة"), d: L("It reads logs and status with any of its 61 tools while you talk.", "يقرأ السجلات والحالة بأي من أدواته الـ61 وأنتما تتحدثان.") },
  { at: 31, v: L("Fingerprint", "بصمة"), t: L("Approve with your fingerprint", "وافق ببصمتك"), d: L("The restart waits for your fingerprint on the call screen.", "إعادة التشغيل تنتظر بصمتك على شاشة المكالمة.") },
  { at: 39, v: "$0", t: L("Hang up", "إنهاء المكالمة"), d: L("On free tiers the call costs nothing; it runs on any text LLM, with failover.", "على الطبقات المجانية لا تكلّف المكالمة شيئاً؛ تعمل على أي نموذج نصي، مع بديل تلقائي.") },
];
/* what is heard, second by second: who, from, to, and the subtitle */
const LINES = () => [
  { who: "ring", a: 0, b: 3, s: L("Incoming call · Lezrag", "مكالمة واردة · لزرگ") },
  { who: "ai", a: 3, b: 9.8, s: L("study-lab is at 91% memory. A node dev server has been looping since yesterday.", "ذاكرة study-lab عند 91%. خادم node يدور في حلقة منذ أمس.") },
  { who: "you", a: 9.8, b: 10.6, s: L("Mm-hmm.", "أها.") },
  { who: "ai", a: 10.6, b: 15.7, cut: 15, s: L("Restarting the container would free the memory, and nothing on it is—", "إعادة تشغيل الحاوية ستحرّر الذاكرة، ولا شيء عليها—") },
  { who: "you", a: 15, b: 19.6, s: L("Wait, is anything public running on it?", "لحظة، هل عليها شيء عام؟") },
  { who: "pause", a: 19.6, b: 21, s: L("0.3 s of silence · transcribing…", "0.3 ث صمت · تفريغ…") },
  { who: "ai", a: 21, b: 25, s: L("Nothing public. Let me check once more.", "لا شيء عام. سأتحقق مرة أخرى.") },
  { who: "tools", a: 25, b: 31, s: "container_details 201 · container_logs 201 · list_containers" },
  { who: "ai", a: 31, b: 35.5, finger: true, s: L("All clear. Approve the restart on your screen.", "كل شيء سليم. وافق على إعادة التشغيل من شاشتك.") },
  { who: "ai", a: 35.5, b: 39, s: L("Done. Memory is at 24%. I'll keep an eye on it.", "تم. الذاكرة الآن 24%. سأبقى أراقبها.") },
  { who: "end", a: 39, b: 42.5, s: L("Call ended · 00:39 · $0", "انتهت المكالمة · 00:39 · 0 $") },
];
const WHO = () => ({ ai: L("Lezrag", "لزرگ"), you: L("You", "أنت"), ring: L("Ringing", "يرنّ"), pause: L("Listening", "يستمع"), tools: L("Tools", "أدوات"), end: L("Hung up", "أُغلق الخط") });

function voicePins() {   // the timeline's marks; also called when the language changes
  $("#marks").innerHTML = EVENTS().map(e => `<span style="left:${(e.at / CALL_LEN * 100).toFixed(2)}%" data-at="${e.at}"><b class="mono">${esc(e.v)}</b></span>`).join("");
  voice.key = ""; voice.cap = "";
}
const voice = (() => {
  const self = { key: "", cap: "" };
  const sec = $("#call"), cv = $("#wave"), g = cv.getContext("2d");
  let w = 0, h = 0, dpr = 1, mx = -1e4, my = 0, energy = 0, last = 0, ripples = [], grain = null;
  const mmss = s => `00:${String(Math.floor(s)).padStart(2, "0")}`;
  const clamp = v => Math.min(1, Math.max(0, v));
  const smooth = (a, b, x) => { const t = clamp((x - a) / (b - a)); return t * t * (3 - 2 * t); };

  function size() {
    const r = cv.getBoundingClientRect(); dpr = Math.min(2, devicePixelRatio || 1); w = r.width; h = r.height;
    cv.width = Math.round(w * dpr); cv.height = Math.round(h * dpr);
  }
  // film grain: a small noise tile, drawn at a new offset each frame
  function makeGrain() {
    const c = document.createElement("canvas"); c.width = c.height = 160; const x = c.getContext("2d"), d = x.createImageData(160, 160);
    for (let i = 0; i < d.data.length; i += 4) { const v = Math.random() * 255; d.data[i] = d.data[i + 1] = d.data[i + 2] = v; d.data[i + 3] = 22; }
    x.putImageData(d, 0, 0); return c;
  }
  /** how loud each voice is at second [t]: 0 to 1, with syllables */
  function levels(t) {
    const out = { ai: 0, you: 0, ring: 0, tools: 0, finger: 0 };
    LINES().forEach(l => {
      if (t < l.a || t > l.b) return;
      let k = smooth(l.a, l.a + .18, t) * (1 - smooth(l.b - .18, l.b, t));
      if (l.cut != null && t > l.cut) k *= 1 - smooth(l.cut, l.cut + .7, t);          // stops within 0.7 s of you cutting in
      const syl = .42 + .58 * Math.abs(Math.sin(t * 7.3 + Math.sin(t * 2.1) * 2)) * (.72 + .28 * Math.sin(t * 13.7));
      if (l.who === "ai" || l.who === "you") out[l.who] = Math.max(out[l.who], k * syl);
      if (l.who === "ring") { const c = t % 1.6; out.ring = (c < .45 || (c > .62 && c < 1.07)) ? 1 : 0; }
      if (l.who === "tools") out.tools = k;
      if (l.finger && t > 31.8) out.finger = smooth(31.8, 33.8, t) * (1 - smooth(35, 35.5, t));
    });
    return out;
  }
  /** one ribbon: [n] thin lines around the centre, their height from [amp] at each x */
  function ribbon(cy, amp, color, glow, t, speed, freq, n = 6) {
    g.save(); g.globalCompositeOperation = "lighter"; g.shadowColor = glow; g.shadowBlur = 14;
    for (let k = 0; k < n; k++) {
      g.beginPath(); g.lineWidth = k === 0 ? 1.8 : 1; g.strokeStyle = color.replace("A", (k === 0 ? .95 : .5 - k * .06).toFixed(2));
      for (let x = 0; x <= w; x += 3) {
        const u = x / w, a = amp(x, u);
        const y = cy + a * Math.sin(u * freq + t * speed + k * .55) * Math.sin(u * freq * .37 - t * speed * .6 + k * 1.3);
        x ? g.lineTo(x, y) : g.moveTo(x, y);
      }
      g.stroke();
    }
    g.restore();
  }
  function draw(now) {
    const dt = Math.min(.1, (now - (last || now))); last = now;
    const st = sec.getBoundingClientRect(); if (st.bottom < 0 || st.top > innerHeight) return;
    const p = clamp(-st.top / Math.max(1, st.height - innerHeight));
    const callT = clamp((p - .16) / .8) * CALL_LEN, inCall = p > .16, t = calm ? 2 : now;
    onTime(callT, inCall, p);
    energy *= Math.exp(-dt * 1.6);
    const lv = inCall ? levels(callT) : { ai: 0, you: 0, ring: 0, tools: 0, finger: 0 };
    const cy = h * (w < 720 ? .42 : .46), H = h * .17;

    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    // the room: almost black, a faint teal light where Lezrag speaks, a vignette
    g.fillStyle = "#06080a"; g.fillRect(0, 0, w, h);
    const halo = g.createRadialGradient(w / 2, cy, 0, w / 2, cy, Math.max(w, h) * .6);
    halo.addColorStop(0, `rgba(31,191,164,${(.05 + lv.ai * .13 + lv.finger * .1).toFixed(3)})`); halo.addColorStop(1, "rgba(31,191,164,0)");
    g.fillStyle = halo; g.fillRect(0, 0, w, h);
    // the baseline and its fine dots
    g.fillStyle = "rgba(255,255,255,.08)"; for (let x = 0; x < w; x += 6) g.fillRect(x, cy, 1.4, 1);

    // where the wave is open: wide in the middle, closed at the edges; the pointer and ripples lift it
    const bump = x => {
      let b = Math.exp(-(((x - mx) / (w * .09)) ** 2)) * (.18 + energy * .9);
      ripples.forEach(r => { const d = Math.abs(x - r.x) - (now - r.t) * w * .55; b += Math.exp(-((d / 40) ** 2)) * Math.max(0, 1 - (now - r.t) / 1.4) * .9; });
      return b;
    };
    const env = u => Math.exp(-(((u - .5) / .3) ** 2));
    const idle = inCall ? 0 : .07;
    // your voice: white, a little higher pitched
    ribbon(cy, (x, u) => H * (env(u) * (lv.you * .95 + idle * .5) + bump(x) * .5), "rgba(235,242,255,A)", "rgba(200,220,255,.8)", t, 3.1, 31, 4);
    // Lezrag: teal, fuller
    ribbon(cy, (x, u) => H * (env(u) * (lv.ai * 1.1 + idle) + bump(x)), "rgba(63,224,197,A)", "rgba(63,224,197,.9)", t, 2.2, 19, 6);
    // the ring: bright short bursts across the middle
    if (lv.ring) ribbon(cy, (x, u) => H * env(u) * .7, "rgba(63,224,197,A)", "rgba(63,224,197,1)", t * 3, 8, 70, 3);
    // tools: packets running along the line
    if (lv.tools > .01) {
      g.save(); g.globalCompositeOperation = "lighter"; g.fillStyle = `rgba(63,224,197,${(.85 * lv.tools).toFixed(2)})`; g.shadowColor = "#3fe0c5"; g.shadowBlur = 10;
      for (let i = 0; i < 26; i++) {
        const x = ((t * 260 + i * 131) % (w + 160)) - 80, hh = 4 + ((i * 37) % 23);
        g.fillRect(x, cy - hh, 2, hh * 2); g.fillRect(x + 6, cy - 1, 18, 2);
      }
      g.restore();
    }
    // the fingerprint: arcs drawn in around the centre, then a check
    if (lv.finger > .01) {
      g.save(); g.translate(w / 2, cy); g.globalAlpha = lv.finger; g.strokeStyle = "#3fe0c5"; g.lineWidth = 1.6; g.shadowColor = "#3fe0c5"; g.shadowBlur = 12;
      const fill = smooth(31.8, 33.6, callT);
      for (let k = 0; k < 7; k++) { const r = 10 + k * 8, a0 = Math.PI * (1.15 - k * .03), sweep = Math.PI * (.7 + k * .06) * fill; g.beginPath(); g.arc(0, 0, r, a0, a0 + sweep); g.stroke(); }
      if (callT > 33.6) { g.lineWidth = 2.4; g.beginPath(); g.moveTo(-10, 0); g.lineTo(-3, 7); g.lineTo(12, -9); g.stroke(); }
      g.restore();
    }
    // grain over everything
    if (!calm) { g.save(); g.globalCompositeOperation = "overlay"; g.fillStyle = g.createPattern(grain, "repeat"); g.translate((Math.random() * 160) | 0, (Math.random() * 160) | 0); g.fillRect(-160, -160, w + 320, h + 320); g.restore(); }
    const vig = g.createRadialGradient(w / 2, h / 2, Math.min(w, h) * .35, w / 2, h / 2, Math.max(w, h) * .75);
    vig.addColorStop(0, "rgba(0,0,0,0)"); vig.addColorStop(1, "rgba(0,0,0,.55)"); g.fillStyle = vig; g.fillRect(0, 0, w, h);
    ripples = ripples.filter(r => now - r.t < 1.5);
  }
  function onTime(t, inCall, p) {
    const huge = $("#voiceHuge"), k = clamp((p - .08) / .1);
    huge.style.opacity = (1 - k).toFixed(3); huge.style.transform = `translateY(${(-k * 60).toFixed(1)}px) scale(${(1 + k * .04).toFixed(3)})`;
    const show = clamp((p - .12) / .06).toFixed(3);
    $("#ruler").style.opacity = show; $(".voice-meter").style.opacity = show;
    const pc = Math.min(1, t / CALL_LEN) * 100;
    $("#rulerHead").style.left = pc + "%"; $("#rulerFill").style.width = pc + "%";
    $("#voiceClock").textContent = mmss(inCall ? Math.min(t, 39) : 0);
    $$("#marks span").forEach(s => s.classList.toggle("past", inCall && t >= +s.dataset.at));
    // the subtitle
    const line = inCall ? LINES().find(l => t >= l.a && t < l.b) : null, capKey = line ? `${LANG}|${line.a}` : "";
    if (capKey !== self.cap) {
      self.cap = capKey; const c = $("#caption");
      c.classList.add("out");
      clearTimeout(self.ct); self.ct = setTimeout(() => {
        $("#capWho").textContent = line ? WHO()[line.who] : ""; $("#capText").textContent = line ? line.s : "";
        c.dataset.who = line ? line.who : ""; c.classList.toggle("out", !line);
      }, calm ? 0 : 160);
    }
    // the side text: the feature of the moment
    const ev = EVENTS(), idx = inCall ? ev.reduce((n, e, i) => t >= e.at ? i : n, 0) : -1, key = `${LANG}|${idx}`;
    if (key === self.key) return; self.key = key;
    const box = $("#voiceCopy");
    const put = () => {
      if (idx < 0) {
        $("#voiceAt").textContent = "3.0";
        $("#voiceTitle").textContent = L("When something critical breaks, your phone rings", "حين يتعطل شيء مهم، يرنّ هاتفك");
        $("#voiceText").textContent = L("Lezrag calls you, reads the alert aloud, and the talk goes on hands-free. Move the pointer over the wave, then scroll to play a call.", "يتصل بك لزرگ، ويقرأ التنبيه بصوته، ويستمر الحديث دون يدين. حرّك المؤشر فوق الموجة، ثم مرّر لتسمع مكالمة.");
      } else { $("#voiceAt").textContent = mmss(ev[idx].at); $("#voiceTitle").textContent = ev[idx].t; $("#voiceText").textContent = ev[idx].d; }
      box.classList.remove("out");
    };
    if (calm) return put();
    box.classList.add("out"); clearTimeout(self.t); self.t = setTimeout(put, 220);
  }
  self.start = () => {
    $("#ticks").innerHTML = Array.from({ length: CALL_LEN + 1 }, (_, i) => `<i class="${i % 5 ? "" : "big"}" style="left:${(i / CALL_LEN * 100).toFixed(3)}%"></i>`).join("");
    grain = makeGrain(); size(); new ResizeObserver(size).observe(cv);
    const stage = $(".voice-stage");
    stage.addEventListener("pointermove", e => {
      const r = cv.getBoundingClientRect(), x = e.clientX - r.left, y = e.clientY - r.top;
      if (mx > -1e3) energy = Math.min(1, energy + Math.hypot(x - mx, y - my) * .0025);
      mx = x; my = y;
    });
    stage.addEventListener("pointerleave", () => { mx = -1e4; });
    stage.addEventListener("pointerdown", e => { const r = cv.getBoundingClientRect(); ripples.push({ x: e.clientX - r.left, t: last }); energy = Math.min(1, energy + .4); });
    World.ticker.add(draw);
  };
  return self;
})();

/* ---------- the server room: the console's drawing on sample servers ---------- */
const room = (() => {
  const base = [
    { vmid: 100, name: "commercial-apps", tags: ["apps"], ramPct: 46, diskPct: 38 },
    { vmid: 200, name: "back-dors", tags: ["data"], ramPct: 62, diskPct: 54 },
    { vmid: 201, name: "study-lab", tags: ["lab"], ramPct: 91, diskPct: 27 },
    { vmid: 202, name: "lezrag", tags: ["agent"], ramPct: 33, diskPct: 21 },
  ];
  let labFixed = false;
  const INFO = {
    host: () => [L("Proxmox host", "مضيف Proxmox"), "read", L("An office PC: i5-6500, 4 cores, 20 GB of RAM, a 1 TB disk. It runs four isolated Linux containers.", "حاسوب مكتبي: i5-6500 بأربع أنوية و20 غيغابايت ذاكرة وقرص 1 تيرابايت. يشغّل أربع حاويات لينكس معزولة.")],
    router: () => [L("Network", "الشبكة"), "read", L("Every device on the home network, traffic per interface and home DNS lookups. A new device raises an alert.", "كل جهاز على الشبكة المنزلية، والحركة لكل واجهة، واستعلامات DNS. ظهور جهاز جديد يطلق تنبيهاً.")],
    power: () => [L("Power and cooling", "الطاقة والتبريد"), "read", L("Power from the CPU's energy counters, split per container every minute, and the cooling profile.", "الطاقة من عدّادات المعالج، موزعة على الحاويات كل دقيقة، وملف التبريد.")],
    "ct:100": () => ["commercial-apps", "read", L("The public apps. Coolify deploys them in Docker; nginx in front limits rates and shows a maintenance page if they go down.", "التطبيقات العامة. ينشرها Coolify في Docker، وأمامها nginx يحدّ الطلبات ويعرض صفحة صيانة إن توقفت.")],
    "ct:200": () => ["back-dors", "read", L("The apps' data: MariaDB, PostgreSQL and Redis. Reachable from the home network only.", "بيانات التطبيقات: MariaDB وPostgreSQL وRedis. لا يُوصل إليها إلا من الشبكة المنزلية.")],
    "ct:201": () => ["study-lab", labFixed ? "read" : "bad", labFixed
      ? L("Back to normal after the restart: memory at 24%.", "عادت طبيعية بعد إعادة التشغيل: الذاكرة 24%.")
      : L("A sandbox for learning. Its memory is at 91%: ask Lezrag why, in the chat below.", "بيئة للتعلّم. ذاكرتها عند 91%: اسأل لزرگ عن السبب في المحادثة أدناه.")],
    "ct:202": () => ["lezrag", "read", L("Lezrag itself: its API and console, the minute-by-minute monitor, home DNS and the audit log. It never acts on this container.", "لزرگ نفسه: واجهته ولوحته، والمراقب كل دقيقة، وDNS المنزل، وسجل التدقيق. لا يتصرف أبداً في هذه الحاوية.")],
  };
  let scene = null, focus = null;
  const labels = () => ({ zoomIn: L("Zoom in", "تكبير"), zoomOut: L("Zoom out", "تصغير"), fit: L("Fit", "ملاءمة"), ram: L("Memory", "الذاكرة"), disk: L("Disk", "القرص"),
    id: L("Number", "الرقم"), network: L("Network", "الشبكة"), secAlert: L("Security alert", "تنبيه أمني"), online: L("Devices online", "أجهزة متصلة"), traffic: L("Traffic", "الحركة") });
  const data = () => ({
    hostName: "mel",
    cts: base.map(c => {
      const lab = c.vmid === 201;
      return { ...c, running: true, ramPct: lab && labFixed ? 24 : c.ramPct,
        problem: lab && !labFixed ? L("Memory at 91%", "الذاكرة عند 91%") : null };
    }),
    net: { devices: 14, online: 9, down: "1.2 MB", up: "240 KB", alert: false },
    hw: { watts: 31, cpuC: 46, profile: "balanced" },
  });
  function panel(key) {
    const p = $("#roomPanel"), [title, kind, text] = INFO[key]();
    const tag = { read: ["read", L("Healthy", "سليم")], bad: ["des", L("Needs attention", "يحتاج انتباهاً")] }[kind];
    p.innerHTML = `<button class="icon-btn x" id="roomBack" type="button" aria-label="${L("Back", "رجوع")}">✕</button>
      <h3>${esc(title)} <span class="tag ${tag[0]}">${tag[1]}</span></h3><p>${esc(text)}</p>
      <div class="row">${key === "ct:201" && !labFixed ? `<a class="btn primary" href="#chat" id="askLab">${L("Ask Lezrag why", "اسأل لزرگ عن السبب")}</a>` : ""}
      <button class="btn" type="button" id="roomBack2">${L("Back to the room", "العودة إلى الغرفة")}</button></div>`;
    $("#roomBack").onclick = $("#roomBack2").onclick = back;
    const ask = $("#askLab"); if (ask) ask.onclick = () => { back(); chat.ask(1); };
    p.classList.add("in");
  }
  function pick(key) {
    if (!INFO[key]) return;
    $("#roomPanel").classList.remove("in");
    focus = key; scene.focus(key);
    setTimeout(() => focus === key && panel(key), calm ? 0 : 600);
  }
  function back() { focus = null; $("#roomPanel").classList.remove("in"); scene.unfocus(); }
  document.addEventListener("keydown", e => { if (e.key === "Escape" && focus) back(); });
  function start() {
    scene = new ISO.Scene($("#scene"), { onPick: pick, dstY: .32, top: 0, labels: labels() });
    scene.setData(data());
  }
  return {
    start,
    relabel() { if (!scene) return; scene.L = labels(); scene.setData(data()); if (focus) panel(focus); },
    fixLab() { labFixed = true; if (scene) scene.setData(data()); if (focus === "ct:201") panel("ct:201"); },
    reset() { labFixed = false; if (scene) scene.setData(data()); },
  };
})();

/* ---------- the chat: three questions, replayed as the agent answers them ---------- */
const chat = (() => {
  const thread = $("#thread"), prompts = $("#prompts");
  let busy = false, run = 0, labDone = false;
  const FP = `<svg class="fp" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"><path d="M7 4.6A8 8 0 0 1 20 11v2"/><path d="M4 9a8 8 0 0 1 1-2.3M4 13v-2M8 19.5A11 11 0 0 1 6.5 13v-2a5.5 5.5 0 0 1 11 0v1.5"/><path d="M12 11v2.5a9 9 0 0 0 2.5 6.3M9.5 11.5v1.5a12 12 0 0 0 1.4 5.6M17.4 16.5a14 14 0 0 1-.4-1.8"/></svg>`;
  const S = () => [
    { q: L("How is the server?", "كيف حال السيرفر؟"),
      tools: [["server_status", 180], ["list_containers", 240], ["active_alerts", 120]],
      a: L(`<b>All four containers are running.</b> The host is at 18% CPU and 46 °C, drawing 31 W. One thing to look at: <b>study-lab</b> is using 91% of its memory. Want me to find out why?`,
           `<b>الحاويات الأربع تعمل.</b> المضيف عند 18% من المعالج و46 °م، ويستهلك 31 واط. أمر واحد يستحق النظر: <b>study-lab</b> تستخدم 91% من ذاكرتها. هل أبحث عن السبب؟`) },
    { q: L("Why is the study lab so full?", "لماذا ذاكرة study-lab ممتلئة؟"),
      tools: [["container_details 201", 210], ["container_logs 201", 420], ["container_failed_units 201", 160]],
      a: L(`Found it. A <b>node</b> dev server left running since yesterday keeps growing: about 1.4 GB now, and the logs show it restarting its file watcher in a loop. Nothing else is wrong.<ul><li>Restarting the container frees the memory; nothing on it is public.</li><li>It is a reversible action, so it needs your approval.</li></ul>`,
           `وجدته. خادم تطوير <b>node</b> يعمل منذ أمس ويكبر باستمرار: حوالي 1.4 غيغابايت الآن، والسجلات تُظهر أنه يعيد تشغيل مراقب الملفات في حلقة. لا شيء آخر خاطئ.<ul><li>إعادة تشغيل الحاوية تحرّر الذاكرة، ولا شيء عليها عام.</li><li>إنه فعل قابل للتراجع، لذا يحتاج موافقتك.</li></ul>`),
      approve: { tool: "reboot_container(vmid=201)", tier: L("Reversible", "قابل للتراجع"),
        after: [["reboot_container 201", 900], ["container_details 201", 200]],
        done: L(`Done. <b>study-lab</b> restarted in 6 s and its memory is at <b>24%</b>. I'll tell you if it climbs again.`,
                `تم. أُعيد تشغيل <b>study-lab</b> في 6 ثوانٍ، وذاكرتها الآن <b>24%</b>. سأخبرك إن ارتفعت مجدداً.`),
        denied: L("Understood, I won't touch it. The alert stays open.", "حسناً، لن ألمسها. يبقى التنبيه مفتوحاً.") } },
    { q: L("Delete all old snapshots", "احذف كل اللقطات القديمة"),
      tools: [["list_snapshots", 260]],
      a: L(`There are <b>7 snapshots</b> older than 30 days, 38 GB in all. Deleting a snapshot can't be undone, so it is a <b>destructive</b> action: each one waits for your approval, one at a time, and I never delete the newest snapshot of a container.`,
           `هناك <b>7 لقطات</b> أقدم من 30 يوماً، بمجموع 38 غيغابايت. حذف لقطة لا يمكن التراجع عنه، فهو فعل <b>مدمّر</b>: كل واحدة تنتظر موافقتك على حدة، ولا أحذف أبداً أحدث لقطة لأي حاوية.`),
      approve: { tool: "delete_snapshot(vmid=100, name=\"auto-2026-10-02\")", tier: L("Destructive", "مدمّر"),
        after: [["delete_snapshot 100 auto-2026-10-02", 700]],
        done: L(`Deleted <b>auto-2026-10-02</b> on commercial-apps (5.1 GB freed). Six are left; ask again for the next one.`,
                `حُذفت <b>auto-2026-10-02</b> من commercial-apps (تحرّر 5.1 غيغابايت). بقيت ست؛ اطلب مجدداً للّقطة التالية.`),
        denied: L("Nothing deleted.", "لم يُحذف شيء.") } },
  ];
  const scroll = () => { thread.scrollTop = thread.scrollHeight; };
  const add = (html, cls = "msg ai") => { const d = document.createElement("div"); d.className = cls; d.innerHTML = html; thread.append(d); scroll(); return d; };
  async function tools(list, id) {
    for (const [name, ms] of list) {
      if (id !== run) return false;
      const t = add(`<span class="dot"></span>${esc(name)}<span class="ms"></span>`, "tool");
      await sleep(calm ? 120 : 380 + ms);
      t.classList.add("done"); $(".ms", t).textContent = ` ${ms} ms`;
    }
    return id === run;
  }
  async function think(id, ms = 900) {
    const t = add(`${logoSvg({ loop: true, pause: 200 })}<span>${L("Lezrag is thinking…", "لزرگ يفكّر…")}</span>`, "typing");
    await sleep(calm ? 150 : ms); t.remove(); return id === run;
  }
  async function ask(i) {
    if (busy) return;
    const s = S()[i]; if (!s) return;
    busy = true; draw(); const id = run;
    // the smooth scroll owns the page's position, so it does the moving when it is on
    const box = $("#chat"), r = box.getBoundingClientRect();
    if (World.lenis) World.lenis.scrollTo(box, { ...World.lenis.glide, offset: -Math.max(0, (innerHeight - r.height) / 2) });
    else box.scrollIntoView({ block: "center" });
    add(esc(s.q), "msg me");
    if (!await think(id, 700) || !await tools(s.tools, id) || !await think(id)) return;
    add(s.a);
    if (s.approve) {
      const ap = s.approve;
      const box = add(`<h4>${FP}${L("Approval needed", "موافقة مطلوبة")} · ${esc(ap.tier)}</h4>
        <span class="sub">${L("Lezrag wants to run:", "يريد لزرگ تنفيذ:")}</span><code>${esc(ap.tool)}</code>
        <div class="row"><button class="btn primary" data-a="1" type="button">${FP}${L("Approve", "موافقة")}</button><button class="btn" data-a="0" type="button">${L("Deny", "رفض")}</button></div>`, "approve");
      const yes = await new Promise(r => box.onclick = e => { const b = e.target.closest("[data-a]"); if (b) r(b.dataset.a === "1"); });
      if (id !== run) return;
      box.classList.add("done"); $$("button", box).forEach(b => b.disabled = true);
      if (yes) {
        if (!await tools(ap.after, id)) return;
        add(ap.done);
        if (i === 1) { labDone = true; room.fixLab(); }
      } else add(ap.denied);
    }
    busy = false; draw();
  }
  function draw() {
    prompts.innerHTML = S().map((s, i) => `<button class="chip" type="button" data-i="${i}" ${busy || (i === 1 && labDone) ? "disabled" : ""}>${esc(s.q)}</button>`).join("");
    $$("[data-i]", prompts).forEach(b => b.onclick = () => ask(+b.dataset.i));
  }
  function reset() {
    run++; busy = false; labDone = false; thread.innerHTML = ""; room.reset();
    add(L("Hi, I'm Lezrag. I look after this server: ask me how it is, or what's wrong.", "مرحباً، أنا لزرگ. أعتني بهذا السيرفر: اسألني عن حاله أو عمّا فيه من خلل."));
    draw();
  }
  $("#chatReset").onclick = reset;
  return { ask, reset };
})();

/* ---------- scroll: reveals, the nav's current section, counters, the call timeline's width ---------- */
function reveals() {
  const els = $$(".sec-head, .try-grid, .apps figure, .index-side, .index-title, .index-lead, .line-link");
  els.forEach(el => el.classList.add("rv"));
  if (calm || !("IntersectionObserver" in window)) { els.forEach(el => el.classList.add("in")); return; }
  const io = new IntersectionObserver(es => es.forEach(e => { if (e.isIntersecting) { e.target.classList.add("in"); io.unobserve(e.target); } }), { threshold: .12 });
  els.forEach(el => io.observe(el));
}
/* the pins are rebuilt when the language changes, so the scenes are handed the new ones */
let racks = null;
function racksStart() {
  const pins = $$("#rpins .rpin");
  if (racks) { racks.pins = pins; return; }
  $("#everyIcon").innerHTML = SERVER;
  racks = new World.Racks($("#every"), $("#racks"), pins, $(".every-card"));
}

applyLang();
statement(); rows(); figPins(); voicePins();
layers.start(); racksStart(); voice.start();
room.start();
chat.reset();
reveals();
addEventListener("scroll", statementScroll, { passive: true }); statementScroll();
