/* Jarvis web interface: dashboard, chat with history, containers, alerts, terminal.
   Same API as the Android app. The token stays in this browser (localStorage); the terminal and
   approvals need the PIN (`jarvis set-pin` on the server), which gives a 15-minute unlock key. */
"use strict";

const $ = (s, el = document) => el.querySelector(s);
const LOGO = logoSvg();   // Lezrag logo: a snapping hand (fx.js)
$("#loginLogo").innerHTML = logoSvg();
const $$ = (s, el = document) => [...el.querySelectorAll(s)];
const esc = s => String(s ?? "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const LS = {
  get: (k, d) => { try { const v = localStorage.getItem("jv." + k); return v == null ? d : JSON.parse(v); } catch { return d; } },
  set: (k, v) => localStorage.setItem("jv." + k, JSON.stringify(v)),
};

/* ---------- language: English by default, Arabic when switched (one setting with the app and server) ---------- */
const LANG = LS.get("lang", "en") === "ar" ? "ar" : "en";
const L = (en, ar) => LANG === "ar" ? ar : en;
document.documentElement.lang = LANG;
document.documentElement.dir = LANG === "ar" ? "rtl" : "ltr";
if (LANG === "ar") {
  document.title = "لزرگ · lezrag";
  $$("[data-ar]").forEach(el => { el.textContent = el.dataset.ar; });
  $$("[data-ar-placeholder]").forEach(el => { el.placeholder = el.dataset.arPlaceholder; });
}
$("#langBtn .tip").textContent = LANG === "ar" ? "English" : "العربية"; $("#langBtn .lang-mark").textContent = LANG === "ar" ? "En" : "ع";
async function setLang(v) {
  try { await api("/api/lang", { method: "PUT", body: { lang: v } }); } catch (e) { /* still switch this browser */ }
  LS.set("lang", v); location.reload();
}
$("#langBtn").onclick = () => setLang(LANG === "ar" ? "en" : "ar");
/** Follow the server's language (changed from the phone, say) on load. */
async function syncLang() {
  try { const r = await api("/api/lang"); if (r.lang && r.lang !== LANG) { LS.set("lang", r.lang); location.reload(); } } catch (e) { /* offline: keep */ }
}
const S = {
  token: LS.get("token", ""), unlock: sessionStorage.getItem("jv.unlock") || "",
  overview: null, cpu: [], view: "home", conv: null, chats: [], busy: false,
  term: [], termTarget: "host", termHist: [], histIdx: -1, quick: [], termBusy: false,
};
const fmtTime = ts => new Date(ts * 1000).toLocaleString(L("en-GB", "ar-u-nu-latn"), { dateStyle: "medium", timeStyle: "short" });
const fmtClock = ts => new Date(ts * 1000).toLocaleTimeString(L("en-GB", "ar-u-nu-latn"), { hour: "2-digit", minute: "2-digit" });
const pctClass = p => p >= 90 ? "bad" : p >= 75 ? "warn" : "";
const bar = p => `<div class="bar ${pctClass(p)}"><span style="width:${Math.min(100, p || 0)}%"></span></div>`;

function toast(msg, ms = 3200) {
  const t = $("#toast"); t.textContent = msg; t.classList.remove("hidden");
  clearTimeout(toast.t); toast.t = setTimeout(() => t.classList.add("hidden"), ms);
}

/* ---------- API ---------- */
class ApiError extends Error { constructor(status, msg) { super(msg); this.status = status; } }
async function api(path, { method = "GET", body, headers = {} } = {}) {
  const h = { Authorization: "Bearer " + S.token, ...headers };
  if (body !== undefined) h["Content-Type"] = "application/json";
  const r = await fetch(path, { method, headers: h, body: body === undefined ? undefined : JSON.stringify(body) });
  if (r.status === 401) { logout(); throw new ApiError(401, L("Wrong access token", "رمز الدخول غير صحيح")); }
  const data = await r.json().catch(() => ({}));
  if (!r.ok) throw new ApiError(r.status, data.detail || r.statusText);
  return data;
}
function friendly(e) {
  const m = e.message || String(e);
  if (/LLM providers failed|RateLimit/i.test(m)) return L("Lezrag can't think right now: the AI models are busy or hit their limit. Try again in a minute.", "لزرگ لا يستطيع التفكير الآن: نماذج الذكاء الاصطناعي مشغولة أو بلغت حدّها. حاول بعد دقيقة.");
  if (e.status === 423) return L("Locked: enter your PIN.", "مقفل: أدخل الرمز السري (PIN).");
  return L("Failed: ", "تعذّر: ") + m.slice(0, 200);
}

/* ---------- modal ---------- */
function modal(html, onMount) {
  const m = $("#modal"), box = $("#modalBox");
  box.innerHTML = html; m.classList.remove("hidden");
  const close = () => m.classList.add("hidden");
  m.onclick = e => { if (e.target === m) close(); };
  $$("[data-close]", box).forEach(b => b.onclick = close);
  onMount && onMount(box, close);
  const first = $("input,textarea", box); first && first.focus();
  return close;
}
function confirmBox(title, text, okLabel = L("Confirm", "تأكيد"), danger = false) {
  return new Promise(res => {
    modal(`<h3>${esc(title)}</h3><p class="sub">${esc(text)}</p>
      <div class="actions"><button class="btn ${danger ? "danger" : "primary"}" id="mOk">${esc(okLabel)}</button><button class="btn" data-close>${L("Cancel", "إلغاء")}</button></div>`,
      (box, close) => { $("#mOk", box).onclick = () => { close(); res(true); }; $$("[data-close]", box).forEach(b => b.addEventListener("click", () => res(false))); });
  });
}
function promptBox(title, value = "", placeholder = "") {
  return new Promise(res => {
    modal(`<h3>${esc(title)}</h3><input id="mIn" value="${esc(value)}" placeholder="${esc(placeholder)}">
      <div class="actions"><button class="btn primary" id="mOk">${L("Save", "حفظ")}</button><button class="btn" data-close>${L("Cancel", "إلغاء")}</button></div>`,
      (box, close) => {
        const ok = () => { close(); res($("#mIn", box).value.trim()); };
        $("#mOk", box).onclick = ok; $("#mIn", box).onkeydown = e => e.key === "Enter" && ok();
        $$("[data-close]", box).forEach(b => b.addEventListener("click", () => res(null)));
      });
  });
}

/* PIN: one unlock key for the terminal and approvals, kept for this tab only */
async function ensureUnlock() {
  if (S.unlock) return true;
  const st = await api("/api/web/terminal").catch(() => ({ pin_set: false }));
  if (!st.pin_set) {
    modal(`<h3>${L("No PIN set yet", "لم يُضبط رمز سري بعد")}</h3>
      <p class="sub">${L("The terminal and approvals in the browser need a PIN you set once yourself. Run this in the app's terminal (container 202):", "الطرفية والموافقات في المتصفح تحتاج رمزاً سرياً تضبطه بنفسك مرة واحدة. نفّذ في الطرفية بالتطبيق (الحاوية 202):")}</p>
      <pre>jarvis set-pin</pre><div class="actions"><button class="btn primary" data-close>${L("OK", "حسناً")}</button></div>`);
    return false;
  }
  return new Promise(res => {
    modal(`<h3>${L("Enter your PIN", "أدخل الرمز السري")}</h3><p class="sub">${L("Stays unlocked for 15 minutes after last use, in this window only.", "يبقى مفتوحاً 15 دقيقة من آخر استعمال، في هذه النافذة فقط.")}</p>
      <input id="mPin" type="password" inputmode="numeric" autocomplete="off" class="ltr" style="text-align:center;letter-spacing:6px">
      <p class="err" id="mErr"></p>
      <div class="actions"><button class="btn primary" id="mOk">${L("Unlock", "فتح")}</button><button class="btn" data-close>${L("Cancel", "إلغاء")}</button></div>`,
      (box, close) => {
        const go = async () => {
          try {
            const r = await api("/api/web/unlock", { method: "POST", body: { pin: $("#mPin", box).value } });
            S.unlock = r.unlock; sessionStorage.setItem("jv.unlock", r.unlock); close(); res(true);
          } catch (e) { $("#mErr", box).textContent = e.status === 403 ? L("Wrong PIN", "رمز خاطئ") : e.status === 429 ? L("Too many tries, wait 10 minutes", "محاولات كثيرة، انتظر 10 دقائق") : friendly(e); }
        };
        $("#mOk", box).onclick = go; $("#mPin", box).onkeydown = e => e.key === "Enter" && go();
        $$("[data-close]", box).forEach(b => b.addEventListener("click", () => res(false)));
      });
  });
}
async function withUnlock(fn) {
  if (!(await ensureUnlock())) return null;
  try { return await fn(); }
  catch (e) {
    if (e.status === 423) { S.unlock = ""; sessionStorage.removeItem("jv.unlock"); if (await ensureUnlock()) return fn(); return null; }
    throw e;
  }
}
function lockNow() {
  if (S.unlock) api("/api/web/lock", { method: "POST", headers: { "X-Unlock": S.unlock } }).catch(() => {});
  S.unlock = ""; sessionStorage.removeItem("jv.unlock");
}

/* ---------- login / shell ---------- */
function logout() {
  lockNow(); S.token = ""; LS.set("token", "");
  $("#app").classList.add("hidden"); $("#login").classList.remove("hidden");
}
$("#loginForm").onsubmit = async e => {
  e.preventDefault();
  S.token = $("#tokenInput").value.trim();
  snapLogo($("#loginLogo svg"));
  try { await api("/api/app/overview"); LS.set("token", S.token); $("#tokenInput").value = ""; start(); }
  catch (err) { $("#loginErr").textContent = err.status === 401 ? L("Wrong access token", "رمز الدخول غير صحيح") : friendly(err); }
};
$("#logout").onclick = async () => { if (await confirmBox(L("Sign out", "تسجيل الخروج"), L("The access token will be removed from this browser.", "سيُحذف رمز الدخول من هذا المتصفح."), L("Sign out", "خروج"))) logout(); };

function route() {
  const [view, arg] = (location.hash.slice(1) || "home").split("/");
  if (view === "home" && S.view === "home" && S.scene && $("#home")) {      // same page: only the focus changes
    const k = arg ? decodeURIComponent(arg) : null;
    if (k) homeFocus(k, false); else homeUnfocus();
    return;
  }
  S.view = view; S.scene = null; S.focus = null;
  $$(".dock a[data-view]").forEach(a => a.classList.toggle("on", a.dataset.view === (view === "container" ? "containers" : view)));
  const views = { home: viewHome, chat: () => viewChat(arg ? decodeURIComponent(arg) : null), containers: viewContainers,
    container: () => viewContainer(+arg), alerts: viewAlerts, terminal: () => viewTerminal(arg), live: viewLive,
    storage: viewStorage, forecast: viewForecast };
  if (S.tm) { clearInterval(S.tm.timer); S.tm = null; }
  (views[view] || viewHome)();
  if (view === "home" && arg) {               // opened on a focused building: fly to it once the page has come in
    const k = decodeURIComponent(arg), go = () => setTimeout(() => S.view === "home" && homeFocus(k, false), 500);
    Intro.showing ? window.addEventListener("intro", go, { once: true }) : go();
  }
  pops(document);
}
$$(".dock a[data-view]").forEach(a => a.onclick = () => { location.hash = a.dataset.view; });
window.onhashchange = route;

async function refresh() {
  try {
    S.overview = await api("/api/app/overview");
    $("#conn").className = "conn ok"; $("#connText").textContent = L("Connected · ", "متصل · ") + fmtClock(S.overview.time);
    const n = (S.overview.alerts || []).length + (S.overview.approvals || []).length;
    $("#alertBadge").textContent = n; $("#alertBadge").classList.toggle("hidden", !n);
    if (S.view === "home") { renderDash(); sceneData(); if (S.focus === "host") focusBody("host"); }
    if (S.view === "containers") renderContainers();
  } catch (e) {
    S.offline = true;
    $("#conn").className = "conn bad"; $("#connText").textContent = L("Offline", "غير متصل");
  }
  if (S.view === "home" && Date.now() - (S.extrasAt || 0) > 30000) loadExtras();
}
async function start() {
  $("#login").classList.add("hidden"); $("#app").classList.remove("hidden");
  openSplash();
  syncLang(); await refresh(); route(); liveConnect();
  clearInterval(start.t); start.t = setInterval(refresh, 10000);
}

/* ---------- drag & drop helper (cards, containers, quick commands) ---------- */
function sortable(container, itemSel, onOrder, handleSel) {
  let dragged = null;
  $$(itemSel, container).forEach(el => {
    const handle = handleSel ? $(handleSel, el) : el;
    if (!handle) return;
    handle.onmousedown = () => { el.draggable = true; };
    el.ondragstart = e => { dragged = el; el.classList.add("dragging"); e.dataTransfer.effectAllowed = "move"; e.dataTransfer.setData("text/plain", el.dataset.id); };
    el.ondragend = () => { el.draggable = !!(handleSel ? false : true); el.classList.remove("dragging"); $$(".drop-before", container).forEach(x => x.classList.remove("drop-before")); dragged = null; };
    el.ondragover = e => {
      if (!dragged || dragged === el) return;
      e.preventDefault();
      const items = $$(itemSel, container);
      items.indexOf(dragged) < items.indexOf(el) ? el.after(dragged) : el.before(dragged);
    };
    el.ondrop = e => { e.preventDefault(); onOrder($$(itemSel, container).map(x => x.dataset.id)); };
    if (!handleSel) el.draggable = true;
  });
}

/* ---------- home: cards with drag reorder, size, collapse, hide ---------- */
const CARDS = {
  host: { title: L("Server", "السيرفر"), size: "m" }, cpu: { title: L("CPU · last hour", "المعالج · آخر ساعة"), size: "m" },
  containers: { title: L("Containers", "الحاويات"), size: "m" }, services: { title: L("Services", "الخدمات"), size: "s" },
  storage: { title: L("Storage", "التخزين"), size: "s" }, alerts: { title: L("Active alerts", "التنبيهات النشطة"), size: "s" },
  approvals: { title: L("Approval requests", "طلبات الموافقة"), size: "m" }, chats: { title: L("Recent conversations", "آخر المحادثات"), size: "m" },
};
function layout() {
  let l = LS.get("layout", null);
  if (!Array.isArray(l)) l = [];
  const known = new Set(l.map(c => c.id));
  Object.entries(CARDS).forEach(([id, c]) => { if (!known.has(id)) l.push({ id, size: c.size, collapsed: false, hidden: false }); });
  return l.filter(c => CARDS[c.id]);
}
const saveLayout = l => LS.set("layout", l);
let editing = false;

function viewHome() {
  $("#main").innerHTML = `<div class="home dash" id="home">
    <div class="dash-stage">
      <div class="scene-wrap" id="sceneWrap"></div>
      <div class="dash-head home-top">
        <div class="dash-title" data-pop="2"><span class="logo sm snap-on-click">${logoSvg()}</span>
          <div><b id="dashName">${L("Lezrag", "لزرگ")}</b><span class="sub" id="dashSub">${L("Server control room", "غرفة التحكم بالسيرفر")}</span></div></div>
        <div class="kpis" id="kpis">${[3, 4, 5, 6].map(i => `<div class="kpi" data-pop="${i}">${SK.lines(2)}</div>`).join("")}</div>
      </div>
    </div>
    <div class="focus-panel" id="focusPanel"></div>
    <div class="home-rest" id="homeRest">
      <div class="strips" id="strips">${[9, 10, 11, 12].map(i => `<div class="strip" data-pop="${i}">${SK.lines(2)}</div>`).join("")}</div>
      <div class="dash-bottom">
        <section class="panel" id="pInfo" data-pop="13">${SK.lines(4)}</section>
        <section class="panel" id="pCpu" data-pop="14">${SK.chart()}</section>
        <section class="panel" id="pPower" data-pop="15">${SK.chart()}</section>
      </div>
    </div></div>`;
  S.scene = new ISO.Scene($("#sceneWrap"), {
    onPick: k => homeFocus(k), dstY: .36, top: 96,
    labels: { zoomIn: L("Zoom in", "تكبير"), zoomOut: L("Zoom out", "تصغير"), fit: L("Fit", "ملاءمة"), ram: L("Memory", "الذاكرة"), disk: L("Disk", "القرص"),
      id: L("Number", "الرقم"), network: L("Network", "الشبكة"), secAlert: L("Security alert", "تنبيه أمني"), online: L("Devices online", "أجهزة متصلة"), traffic: L("Traffic", "الحركة") },
  });
  sceneData();
  renderDash();
  tmMount();
  loadExtras();
  api("/api/app/cpu").then(r => { S.cpu = r; renderDash(); }).catch(() => {});
}

/* ---------- the dashboard around the drawing: figures on top, summaries under it, charts at the bottom ---------- */
const ICON = {
  cpu: '<path d="M7 7h10v10H7z"/><path d="M10 3v4M14 3v4M10 17v4M14 17v4M3 10h4M3 14h4M17 10h4M17 14h4"/>',
  ram: '<path d="M3 8h18v8H3z"/><path d="M7 16v3M11 16v3M15 16v3M7 11h2M11 11h2M15 11h2"/>',
  disk: '<ellipse cx="12" cy="6" rx="8" ry="3"/><path d="M4 6v12c0 1.7 3.6 3 8 3s8-1.3 8-3V6M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3"/>',
  power: '<path d="M13 2 4 14h7l-1 8 9-12h-7z"/>',
  svc: '<circle cx="12" cy="12" r="9"/><path d="m8 12 3 3 5-6"/>', alert: '<path d="M12 3 2 20h20z"/><path d="M12 10v4M12 17v.5"/>',
  lock: '<rect x="5" y="11" width="14" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>', box: '<path d="M3 7l9-4 9 4v10l-9 4-9-4z"/><path d="M3 7l9 4 9-4M12 11v10"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>', chip: '<path d="M6 6h12v12H6z"/><path d="M9 9h6v6H9z"/>',
};
const icon = (k, cls = "") => `<svg class="ic ${cls}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">${ICON[k]}</svg>`;
const upFor = s => { const d = Math.floor(s / 86400), h = Math.floor(s % 86400 / 3600), m = Math.floor(s % 3600 / 60); return d ? L(`${d}d ${h}h`, `${d} ي ${h} س`) : h ? L(`${h}h ${m}m`, `${h} س ${m} د`) : L(`${m}m`, `${m} د`); };

/** A line chart: [series] of {values, color, area, dashed}; y labels and x times in HTML so they stay sharp. */
function lineChart(series, times, unit = "") {
  const all = series.flatMap(s => s.values).filter(v => v != null);
  if (!all.length) return `<p class="empty">${L("No data", "لا بيانات")}</p>`;
  const step = [1, 2, 5, 10, 20, 25, 50, 100].find(x => Math.max(...all) * 1.15 <= x * 4) || 250, max = step * 4;
  const W = 600, H = 160, id = "g" + Math.random().toString(36).slice(2, 8);
  const pts = v => v.map((y, i) => [(i / Math.max(1, v.length - 1)) * W, H - (y / max) * H]);
  const path = p => p.map((q, i) => (i ? "L" : "M") + q[0].toFixed(1) + " " + q[1].toFixed(1)).join(" ");
  const svg = series.map((s, k) => {
    const p = pts(s.values);
    return `${s.area ? `<defs><linearGradient id="${id}${k}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${s.color}" stop-opacity=".35"/><stop offset="1" stop-color="${s.color}" stop-opacity="0"/></linearGradient></defs>
      <path d="${path(p)} L${W} ${H} L0 ${H} Z" fill="url(#${id}${k})"/>` : ""}
      <path d="${path(p)}" fill="none" stroke="${s.color}" stroke-width="2" ${s.dashed ? 'stroke-dasharray="5 5"' : ""} vector-effect="non-scaling-stroke" stroke-linejoin="round"/>`;
  }).join("");
  const xs = times.length ? [0, .25, .5, .75, 1].map(f => fmtClock(times[Math.round(f * (times.length - 1))])) : [];
  return `<div class="chart"><div class="chart-y">${[4, 3, 2, 1, 0].map(i => `<span>${i * step}${unit}</span>`).join("")}</div>
    <div class="chart-plot"><svg viewBox="0 0 ${W} ${H}" preserveAspectRatio="none">${[1, 2, 3].map(i => `<line x1="0" x2="${W}" y1="${H * i / 4}" y2="${H * i / 4}" class="gl"/>`).join("")}${svg}</svg>
    <div class="chart-x">${xs.map(x => `<span>${x}</span>`).join("")}</div></div></div>`;
}
const legend = items => `<div class="legend">${items.map(([c, l]) => `<span><i style="background:${c}"></i>${l}</span>`).join("")}</div>`;
const panelHead = (title, sub, right = "") => `<div class="panel-head"><i class="mark"></i><h3>${title}</h3><span class="sub latin-sub">${sub}</span><span class="grow"></span>${right}</div>`;

function renderDash() {
  if (!$("#kpis")) return;
  const o = S.overview, n = (o || {}).node || {}, hw = S.hw;
  if (o) {
    $("#dashName").textContent = `${L("Lezrag", "لزرگ")} · ${n.name || "Proxmox"}`;
    $("#dashSub").textContent = (n.uptime_s ? L("up ", "يعمل منذ ") + upFor(n.uptime_s) + " · " : "") + L("Server control room", "غرفة التحكم بالسيرفر");
    const kpi = (ic, label, value, unit, pct) => `<span class="kpi-ic">${icon(ic)}</span><div><span class="sub">${label}</span><b>${value}<small>${unit}</small></b>
      ${pct != null ? `<div class="kpi-bar ${pctClass(pct)}"><span style="width:${Math.min(100, pct)}%"></span></div>` : ""}</div>`;
    const ram = n.ram_total_gib ? 100 * n.ram_used_gib / n.ram_total_gib : null, disk = n.disk_total_gib ? 100 * n.disk_used_gib / n.disk_total_gib : null;
    const vals = [
      kpi("cpu", L("Processor", "المعالج"), n.cpu_pct ?? "–", "%", n.cpu_pct),
      kpi("ram", L("Memory", "الذاكرة"), n.ram_used_gib ?? "–", ` / ${n.ram_total_gib ?? "–"} GiB`, ram),
      kpi("disk", L("Disk", "القرص"), n.disk_used_gib ?? "–", ` / ${n.disk_total_gib ?? "–"} GiB`, disk),
      hw ? kpi("power", L("Power now", "الاستهلاك الآن"), (hw.package_w ?? 0).toFixed(1), " W", hw.limit_w ? 100 * hw.package_w / hw.limit_w : null) : SK.lines(2),
    ];
    if (!(S.tm && S.tm.on)) $$("#kpis .kpi").forEach((el, i) => { el.innerHTML = vals[i]; });

    const sv = Array.isArray(o.services) ? o.services : [], up = sv.filter(x => x.up), al = Array.isArray(o.alerts) ? o.alerts : [], ap = o.approvals || [];
    const st = Array.isArray(o.storage) ? o.storage : [];
    const lat = up.length ? (up.reduce((a, x) => a + (x.latency_ms || 0), 0) / up.length).toFixed(1) : "–";
    const strip = (ic, title, go, rows, bad) => `<div class="strip-head">${icon(ic, bad ? "bad" : "")}<b>${title}</b><span class="grow"></span><a data-go="${go}">${L("More ›", "المزيد ‹")}</a></div>
      <div class="strip-rows">${rows.map(([l, v, c]) => `<div><span class="sub">${l}</span><b class="${c || ""}">${v}</b></div>`).join("")}</div>`;
    const strips = [
      strip("svc", L("Services", "الخدمات"), "home/host", [[L("Running", "تعمل"), `${up.length} / ${sv.length}`, up.length < sv.length ? "bad" : "ok"], [L("Avg. response", "متوسط الاستجابة"), lat + " ms"]], up.length < sv.length),
      strip("alert", L("Alerts", "التنبيهات"), "alerts", [[L("Active", "نشطة"), al.length, al.length ? "bad" : "ok"], [L("Latest", "الأحدث"), al[0] ? esc(al[0].message).slice(0, 34) : L("All clear", "لا شيء")]], al.length),
      strip("lock", L("Approvals", "الموافقات"), "alerts", [[L("Waiting", "تنتظر"), ap.length, ap.length ? "warn" : ""], [L("Request", "الطلب"), ap[0] ? esc(ap[0].tool) : "–"]], false),
      strip("disk", L("Storage", "التخزين"), "storage", st.slice(0, 2).map(x => [esc(x.storage), `${x.used_pct ?? "–"}%`, pctClass(x.used_pct)]), false),
    ];
    $$("#strips .strip").forEach((el, i) => { el.innerHTML = strips[i]; });
    $$("#strips [data-go]").forEach(a => a.onclick = () => { const g = a.dataset.go; g.startsWith("home/") ? homeFocus(g.slice(5)) : (location.hash = g); });

    const cts = Array.isArray(o.containers) ? o.containers : [], run = cts.filter(c => c.status === "running").length;
    const tile = (ic, label, value) => `<div class="tile">${icon(ic)}<div><b>${value}</b><span class="sub">${label}</span></div></div>`;
    $("#pInfo").innerHTML = panelHead(L("Server information", "معلومات السيرفر"), "Proxmox VE") +
      `<div class="info-name">${icon("chip")}<span>${esc(n.name || "–")}</span><span class="sub ltr">${esc((n.pve_version || "").split("/")[1] || "")}</span></div>
      <div class="tiles">${tile("cpu", L("Cores", "أنوية"), n.cores ?? "–")}${tile("ram", L("Memory, GiB", "الذاكرة، GiB"), n.ram_total_gib ?? "–")}
      ${tile("disk", L("Disk, GiB", "القرص، GiB"), n.disk_total_gib ?? "–")}${tile("box", L("Containers running", "حاويات تعمل"), `${run} / ${cts.length}`)}
      ${tile("clock", L("Up for", "يعمل منذ"), n.uptime_s ? upFor(n.uptime_s) : "–")}${tile("chip", L("Load (1 min)", "الحمل (دقيقة)"), (n.loadavg || [])[0] ?? "–")}</div>`;
  }
  if (S.cpu.length) {
    const rows = [...S.cpu].sort((a, b) => a.t - b.t), v = rows.map(r => r.cpu_pct), avg = v.reduce((a, b) => a + b, 0) / v.length;
    $("#pCpu").innerHTML = panelHead(L("Processor load", "حمل المعالج"), L("last hour", "آخر ساعة"), legend([["#3fe0c5", L("Load", "الحمل")], ["#f5c26b", L("Average", "المتوسط")]])) +
      lineChart([{ values: v, color: "#3fe0c5", area: true }, { values: v.map(() => avg), color: "#f5c26b", dashed: true }], rows.map(r => r.t), "%");
  }
  if (hw && (hw.history || []).length) {
    const h = hw.history;
    $("#pPower").innerHTML = panelHead(L("Power & heat", "الطاقة والحرارة"), L("last hour", "آخر ساعة"), legend([["#3fe0c5", "W"], ["#f5c26b", L("CPU °C", "المعالج °م")], ["#3d9df2", L("Disk °C", "القرص °م")]])) +
      lineChart([{ values: h.map(r => r.w), color: "#3fe0c5", area: true }, { values: h.map(r => r.cpu_c), color: "#f5c26b" }, { values: h.map(r => r.disk_c), color: "#3d9df2" }], h.map(r => r.t));
  }
  pops($("#home"));
}

/* ---------- the drawing's data: the servers (as the phone sees them), the network and the power unit ---------- */
function sceneCts() {
  const o = S.overview || {}, svcs = Array.isArray(o.services) ? o.services : [], alerts = Array.isArray(o.alerts) ? o.alerts : [];
  return sortCts((Array.isArray(o.containers) ? o.containers : []).filter(c => c.type === "lxc")).map(c => {
    const running = c.status === "running", ip = c.ip && c.ip !== "null" ? c.ip : null;
    const down = svcs.find(v => !v.up && ip && String(v.address).startsWith(ip + ":"));
    const alert = alerts.find(a => String(a.key || "").startsWith("ct." + c.vmid));
    const tags = (Array.isArray(c.tags) ? c.tags : String(c.tags || "").split(/[;,\s]+/)).filter(Boolean).map(t => String(t).toLowerCase());
    return { vmid: c.vmid, name: c.name, running, ramPct: Math.round(c.ram_pct || 0), diskPct: Math.round(c.disk_pct || 0), tags,
      problem: !running ? L("Stopped", "متوقفة") : down ? L(`${down.service} not responding`, `${down.service} لا ترد`) : alert ? alert.message : null };
  });
}
const fmtBytes = b => b >= 1e9 ? (b / 1e9).toFixed(1) + " GB" : b >= 1e6 ? (b / 1e6).toFixed(1) + " MB" : b >= 1e3 ? Math.round(b / 1e3) + " KB" : Math.round(b) + " B";
function sceneData() {
  if (!S.scene || (S.tm && S.tm.on)) return;     // the time machine is showing the past
  const o = S.overview || {}, n = o.net, alerts = Array.isArray(o.alerts) ? o.alerts : [];
  const net = S.net && (() => {
    const nic = (S.net.interfaces || []).find(i => i.iface === "nic0") || {}, sec = S.net.security || {};
    return { devices: S.net.devices || 0, online: S.net.devices_online || 0, down: fmtBytes((nic.rx || 0) / 600), up: fmtBytes((nic.tx || 0) / 600),
      alert: ["port_scans", "failed_logins", "big_transfers"].some(k => (sec[k] || []).length) };
  })();
  const hw = S.hw && { watts: S.hw.package_w || 0, cpuC: S.hw.cpu_max_c || 0, profile: S.hw.profile || "balanced" };
  void n;
  S.scene.setData({ hostName: (o.node || {}).name || "Proxmox", cts: sceneCts(), net, hw,
    hostAlert: alerts.some(a => /^(node|pve)/.test(a.key || "")) });
}
function loadExtras() {
  S.extrasAt = Date.now();
  api("/api/app/network?minutes=10").then(r => { S.net = r; sceneData(); }).catch(() => {});
  api("/api/app/hardware?minutes=60").then(r => { S.hw = r; sceneData(); renderDash(); }).catch(() => {});
}

/* ---------- a building's details, in place: the camera flies to it, the home fades, its page comes in ---------- */
const FOCUS_TABS = () => [["host", L("Overview", "نظرة عامة")], ["power", L("Power & heat", "الطاقة والحرارة")], ["router", L("Network", "الشبكة")],
  ...sceneCts().map(c => ["ct:" + c.vmid, c.name])];
function homeFocus(key, push = true) {
  const home = $("#home"); if (!home || !S.scene || S.focus === key) return;
  if (S.tm) tmExit();
  const first = !S.focus;
  S.focus = key;
  if (push) {
    const h = "#home/" + encodeURIComponent(key);
    if (first) { history.pushState(null, "", h); S.focusPushed = true; } else history.replaceState(null, "", h);
  }
  clearTimeout(S.focusT); clearTimeout(S.focusT2);
  const panel = $("#focusPanel");
  $("#main").scrollTo({ top: 0, behavior: "smooth" });
  home.classList.add("focused"); home.classList.remove("unfocusing");
  if (first) {
    S.scene.focus(key);
    S.focusT = setTimeout(() => { home.classList.add("settled"); showPanel(key); }, 520);
  } else {
    panel.classList.remove("in");                       // another building: the page goes, the camera moves, the new page comes
    S.focusT = setTimeout(() => { S.scene.focus(key); S.focusT2 = setTimeout(() => showPanel(key), 520); }, 280);
  }
}
function showPanel(key) {
  const panel = $("#focusPanel"); if (!panel || S.focus !== key) return;
  const h = $("#sceneWrap").offsetHeight;
  panel.style.marginTop = -(h * .36) + "px";
  panel.innerHTML = `<div class="focus-tabs">
      <button class="chip back" id="focusBack">${L("← Home", "→ الرئيسية")}</button>
      ${FOCUS_TABS().map(([k, l]) => `<button class="chip ${k === key ? "on" : ""}" data-focus="${esc(k)}">${esc(l)}</button>`).join("")}</div>
    <div id="focusBody"></div>`;
  $("#focusBack").onclick = focusBack;
  $$("[data-focus]", panel).forEach(b => b.onclick = () => homeFocus(b.dataset.focus));
  focusBody(key);
  void panel.offsetHeight;                 // lay it out hidden first, so it slides in
  panel.classList.add("in");
}
function focusBack() {
  if (S.focusPushed) { S.focusPushed = false; history.back(); }
  else { history.replaceState(null, "", "#home"); homeUnfocus(); }
}
/** Back to the home screen, in the reverse order: the page goes, the camera flies back, the home fades in. */
function homeUnfocus() {
  const home = $("#home"); if (!home || !S.focus) return;
  S.focus = null; S.focusPushed = false;
  clearTimeout(S.focusT); clearTimeout(S.focusT2);
  $("#focusPanel").classList.remove("in");
  S.focusT = setTimeout(() => {
    $("#focusPanel").innerHTML = "";
    home.classList.remove("settled");
    S.scene.unfocus();
    S.focusT2 = setTimeout(() => home.classList.remove("focused"), 250);
  }, 280);
}
document.addEventListener("keydown", e => { if (e.key === "Escape" && S.focus && $("#modal").classList.contains("hidden")) focusBack(); });

/** The page of the focused building, under the drawing. */
async function focusBody(key) {
  const el = $("#focusBody"); if (!el) return;
  const o = S.overview || {};
  if (key === "host") {
    el.innerHTML = `<div class="detail">
      <section class="card glass" style="grid-column:1/-1"><div class="card-head"><h3>${esc((o.node || {}).name || L("Server", "السيرفر"))}</h3></div>${cardBody("host")}</section>
      <section class="card glass"><div class="card-head"><h3>${CARDS.cpu.title}</h3></div>${cardBody("cpu")}</section>
      <section class="card glass"><div class="card-head"><h3>${CARDS.storage.title}</h3></div>${cardBody("storage")}</section>
      <section class="card glass"><div class="card-head"><h3>${CARDS.services.title}</h3></div>${cardBody("services")}</section>
      <section class="card glass"><div class="card-head"><h3>${CARDS.containers.title}</h3></div>${cardBody("containers")}</section></div>`;
    $$("[data-go]", el).forEach(r => r.onclick = () => { const m = /^container\/(\d+)/.exec(r.dataset.go); m ? homeFocus("ct:" + m[1]) : (location.hash = r.dataset.go); });
    if (!S.cpu.length) api("/api/app/cpu").then(r => { S.cpu = r; const c = $("#cpuSpark"); if (c) c.outerHTML = spark(S.cpu); }).catch(() => {});
    return;
  }
  if (key.startsWith("ct:")) { containerBody(+key.slice(3), el, { inPlace: true }); return; }
  if (key === "power") {
    el.innerHTML = `<div class="detail"><section class="card glass">${SK.chart()}</section><section class="card glass">${SK.list(4)}</section></div>`;
    let h; try { h = await api("/api/app/hardware?minutes=60"); } catch (e) { el.innerHTML = `<p class="bad">${esc(friendly(e))}</p>`; return; }
    if (S.focus !== key) return;
    const temps = [...(h.cpu_temps || []), ...(h.board_temps || []), ...(h.disk_temps || [])];
    const tcls = c => c >= 85 ? "bad" : c >= 70 ? "warn" : "ok";
    const hist = (h.history || []).map(r => ({ cpu_pct: r.w }));
    const cts = (h.containers || []).slice().sort((a, b) => b.watts - a.watts), maxW = Math.max(.01, ...cts.map(c => c.watts));
    el.innerHTML = `<div class="detail">
      <section class="card glass"><div class="card-head"><h3>${L("Power now", "الاستهلاك الآن")}</h3></div><div class="stat-row">
        <div class="stat"><span class="sub">${L("Processor", "المعالج")}</span><b>${(h.package_w ?? 0).toFixed(1)} W</b></div>
        <div class="stat"><span class="sub">${L("Server itself", "السيرفر نفسه")}</span><b>${(h.host_w ?? 0).toFixed(1)} W</b></div>
        <div class="stat"><span class="sub">${L("Limit", "الحد")}</span><b>${h.limit_w ?? "–"} W</b></div></div>
        <p class="sub" style="margin:14px 0 0"><span class="pill ok">${esc(h.profile || "")}</span> ${esc(h.profile_info || "")}</p></section>
      <section class="card glass"><div class="card-head"><h3>${L("Temperatures", "الحرارة")}</h3></div><div class="list">${temps.map(t => `<div class="row">
        <div class="grow ltr">${esc(t.label)}</div><b class="${tcls(t.c)}">${Math.round(t.c)}°C</b></div>`).join("") || `<p class="empty">${L("No sensors", "لا حساسات")}</p>`}</div>
        ${h.fans_note ? `<p class="sub" style="margin:12px 0 0">${esc(h.fans_note)}</p>` : ""}</section>
      <section class="card glass"><div class="card-head"><h3>${L("Power · last hour", "الاستهلاك · آخر ساعة")}</h3></div>${hist.length ? spark(hist).replace(/%<\/b>/g, " W</b>") : `<p class="empty">${L("No data", "لا بيانات")}</p>`}</section>
      <section class="card glass"><div class="card-head"><h3>${L("Each server's share", "حصة كل سيرفر")}</h3></div><div class="list">${cts.map(c => `<div>
        <div style="display:flex;justify-content:space-between"><span>${esc(c.name)} <span class="sub">· ${c.vmid}</span></span><span class="sub ltr">${c.watts.toFixed(2)} W · CPU ${c.cpu_share}%</span></div>
        ${bar(100 * c.watts / maxW)}</div>`).join("") || `<p class="empty">${L("No data", "لا بيانات")}</p>`}</div></section></div>`;
    return;
  }
  if (key === "router") {
    el.innerHTML = `<div class="detail"><section class="card glass">${SK.stats(3)}</section><section class="card glass">${SK.list(5)}</section></div>`;
    let n; try { n = await api("/api/app/network?minutes=10"); } catch (e) { el.innerHTML = `<p class="bad">${esc(friendly(e))}</p>`; return; }
    if (S.focus !== key) return;
    const sec = n.security || {}, evs = ["port_scans", "failed_logins", "big_transfers"].reduce((a, k) => a + (sec[k] || []).length, 0);
    const lab = { port_scans: L("Port scans", "فحص منافذ"), failed_logins: L("Failed logins", "محاولات دخول فاشلة"), big_transfers: L("Big transfers", "نقل كبير") };
    el.innerHTML = `<div class="detail">
      <section class="card glass"><div class="card-head"><h3>${L("Right now", "الآن")}</h3></div><div class="stat-row">
        <div class="stat"><span class="sub">${L("Devices online", "أجهزة متصلة")}</span><b>${n.devices_online ?? "–"} / ${n.devices ?? "–"}</b></div>
        <div class="stat"><span class="sub">${L("Connections", "اتصالات")}</span><b>${n.connections ?? "–"}</b></div>
        <div class="stat"><span class="sub">${L("Blocked", "محظور")}</span><b>${n.blocked ?? 0}</b></div></div></section>
      <section class="card glass"><div class="card-head"><h3>${L("Security", "الأمان")}</h3></div>${evs ? `<div class="list">${Object.keys(lab).filter(k => (sec[k] || []).length).map(k => `<div class="row"><span class="pill bad">${(sec[k] || []).length}</span><div class="grow">${lab[k]}</div></div>`).join("")}</div>` : `<p class="empty ok">${L("No scans or break-in attempts", "لا فحص منافذ ولا محاولات دخول")}</p>`}</section>
      <section class="card glass"><div class="card-head"><h3>${L("Traffic · 10 min", "حركة البيانات · 10 د")}</h3></div><div class="list">${(n.interfaces || []).map(i => `<div class="row">
        <div class="grow"><div class="title">${esc(i.name)}</div><div class="sub ltr">${esc(i.iface)}</div></div><span class="sub ltr">↓ ${esc(i.in)} · ↑ ${esc(i.out)}</span></div>`).join("") || `<p class="empty">${L("No data", "لا بيانات")}</p>`}</div></section>
      <section class="card glass"><div class="card-head"><h3>${L("Who talks to whom", "من يتصل بمن")}</h3></div><div class="list">${(n.top_pairs || []).slice(0, 8).map(t => `<div class="row">
        <div class="grow"><div class="title">${esc(t.from)}</div><div class="sub">→ ${esc(t.to)}</div></div><span class="sub ltr">${esc(t.size)}</span></div>`).join("") || `<p class="empty">${L("No data", "لا بيانات")}</p>`}</div></section></div>`;
  }
}
function renderHome() {
  const grid = $("#grid"); if (!grid || grid.querySelector(".dragging")) return;
  const l = layout();
  grid.innerHTML = l.filter(c => !c.hidden).map((c, i) => `
    <section class="card glass ${c.size} ${c.collapsed ? "collapsed" : ""}" data-id="${c.id}" data-pop="${9 + i}">
      <div class="card-head"><span class="grip" title="${L("Drag to move", "اسحب لتغيير المكان")}">⠿</span><h3>${CARDS[c.id].title}</h3>
        <div class="card-tools">
          <button class="icon-btn" data-act="size" title="${L("Size", "الحجم")}">${{ s: L("Small", "صغير"), m: L("Medium", "وسط"), l: L("Large", "كبير") }[c.size]}</button>
          <button class="icon-btn" data-act="collapse" title="${c.collapsed ? L("Expand", "تكبير") : L("Collapse", "تصغير")}">${c.collapsed ? "▢" : "–"}</button>
          <button class="icon-btn" data-act="hide" title="${L("Hide", "إخفاء")}">✕</button>
        </div></div>
      <div class="card-body">${cardBody(c.id)}</div>
    </section>`).join("");
  const hidden = l.filter(c => c.hidden);
  $("#hiddenCards").innerHTML = hidden.length ? `<span class="sub">${L("Hidden:", "مخفية:")}</span>` + hidden.map(c => `<button class="btn sm" data-show="${c.id}">+ ${CARDS[c.id].title}</button>`).join("") : "";
  $$("[data-show]").forEach(b => b.onclick = () => { const l2 = layout(); l2.find(c => c.id === b.dataset.show).hidden = false; saveLayout(l2); renderHome(); });
  $$(".card [data-act]", grid).forEach(b => b.onclick = () => {
    const id = b.closest(".card").dataset.id, l2 = layout(), c = l2.find(x => x.id === id);
    if (b.dataset.act === "size") c.size = { s: "m", m: "l", l: "s" }[c.size];
    if (b.dataset.act === "collapse") c.collapsed = !c.collapsed;
    if (b.dataset.act === "hide") c.hidden = true;
    saveLayout(l2); renderHome();
  });
  sortable(grid, ".card", ids => { const l2 = layout(); const by = Object.fromEntries(l2.map(c => [c.id, c])); saveLayout([...ids.map(i => by[i]), ...l2.filter(c => !ids.includes(c.id))]); }, ".grip");
  $$("[data-go]", grid).forEach(el => el.onclick = () => { const m = /^container\/(\d+)/.exec(el.dataset.go); m && S.scene ? homeFocus("ct:" + m[1]) : (location.hash = el.dataset.go); });
  pops(grid);
}
function cardBody(id) {
  const o = S.overview || {};
  const n = o.node || {};
  if (!S.overview && id !== "chats" && id !== "cpu") return { host: SK.stats(3) + SK.lines(1), containers: SK.list(4), services: SK.list(3), storage: SK.list(2), alerts: SK.list(2), approvals: SK.list(2) }[id] || SK.lines(3);
  switch (id) {
    case "host": {
      if (n.error) return `<p class="bad">${esc(n.error)}</p>`;
      const ram = n.ram_total_gib ? Math.round(100 * n.ram_used_gib / n.ram_total_gib) : 0;
      const disk = n.disk_total_gib ? Math.round(100 * n.disk_used_gib / n.disk_total_gib) : 0;
      return `<div class="stat-row">
        <div class="stat"><span class="sub">${L("CPU", "المعالج")}</span><b>${n.cpu_pct ?? "–"}%</b>${bar(n.cpu_pct)}</div>
        <div class="stat"><span class="sub">${L("Memory", "الذاكرة")}</span><b>${n.ram_used_gib ?? "–"} / ${n.ram_total_gib ?? "–"} GiB</b>${bar(ram)}</div>
        <div class="stat"><span class="sub">${L("Disk", "القرص")}</span><b>${n.disk_used_gib ?? "–"} / ${n.disk_total_gib ?? "–"} GiB</b>${bar(disk)}</div></div>
        <p class="sub" style="margin:14px 0 0">${esc(n.name || "")} · ${L("up", "يعمل منذ")} ${Math.floor((n.uptime_s || 0) / 86400)} ${L("days", "يوم")} · <span class="ltr">${esc(n.pve_version || "")}</span></p>`;
    }
    case "cpu": return `<div id="cpuSpark">${S.cpu.length ? spark(S.cpu) : SK.chart()}</div>`;
    case "containers": {
      const cts = sortCts(Array.isArray(o.containers) ? o.containers : []);
      return cts.length ? `<div class="list">${cts.map(c => `<div class="row click" data-go="container/${c.vmid}">
        <span class="pill ${c.status === "running" ? "ok" : "bad"}">${c.status === "running" ? L("Running", "يعمل") : L("Stopped", "متوقف")}</span>
        <div class="grow"><div class="title">${esc(c.name)} <span class="sub">· ${c.vmid}</span></div>
        <div class="sub ltr">${esc(c.ip || "")}</div></div>
        <span class="sub ltr">RAM ${c.ram_pct ?? "–"}%</span></div>`).join("")}</div>` : `<p class="empty">${L("No data", "لا توجد بيانات")}</p>`;
    }
    case "services": {
      const sv = Array.isArray(o.services) ? o.services : [];
      return sv.length ? `<div class="list">${sv.map(s => `<div class="row"><span class="pill ${s.up ? "ok" : "bad"}">${s.up ? L("Running", "يعمل") : L("Down", "لا يرد")}</span>
        <div class="grow title ltr">${esc(s.service)}</div><span class="sub ltr">${s.up ? s.latency_ms + " ms" : esc(s.address)}</span></div>`).join("")}</div>` : `<p class="empty">${L("No monitored services", "لا خدمات مراقَبة")}</p>`;
    }
    case "storage": {
      const st = Array.isArray(o.storage) ? o.storage : [];
      return `<div class="list">${st.map(s => `<div><div style="display:flex;justify-content:space-between"><span class="ltr">${esc(s.storage)}</span>
        <span class="sub ltr">${esc(s.used)} / ${esc(s.total)}</span></div>${bar(s.used_pct)}</div>`).join("")}</div>`;
    }
    case "alerts": {
      const al = Array.isArray(o.alerts) ? o.alerts : [];
      return al.length ? `<div class="list">${al.map(a => `<div class="row click" data-go="alerts"><span class="pill ${a.severity === "critical" ? "bad" : "warn"}">${esc(a.severity)}</span>
        <div class="grow">${esc(a.message)}<div class="sub">${esc(a.since)}</div></div></div>`).join("")}</div>` : `<p class="empty ok">${L("No alerts. Everything works ✓", "لا تنبيهات. كل شيء يعمل ✓")}</p>`;
    }
    case "approvals": {
      const ap = o.approvals || [];
      return ap.length ? `<div class="list">${ap.map(a => `<div class="row click" data-approval="${esc(a.id)}"><span class="pill warn">${L("Waiting", "ينتظر")}</span>
        <div class="grow"><div class="title ltr">${esc(a.tool)}</div><div class="sub">${esc(a.id)}</div></div></div>`).join("")}</div>` : `<p class="empty">${L("No pending requests", "لا طلبات معلّقة")}</p>`;
    }
    case "chats": return `<div id="homeChats">${homeChats()}</div>`;
  }
  return "";
}
document.addEventListener("click", e => { const a = e.target.closest("[data-approval]"); if (a) openApproval(a.dataset.approval); });
function homeChats() {
  if (!S.chatsLoaded && !S.chats.length) return SK.list(3);
  return S.chats.length ? `<div class="list">${S.chats.map(c => `<div class="row click" data-go="chat/${encodeURIComponent(c.id)}">
    <div class="grow"><div class="title">${esc(c.title)}</div><div class="sub">${esc(c.last)}</div></div><span class="sub">${fmtClock(c.updated)}</span></div>`).join("")}</div>
    <p style="margin:10px 0 0"><a data-go="chat">${L("New conversation →", "محادثة جديدة ←")}</a></p>` : `<p class="empty">${L("No conversations yet.", "لا محادثات بعد.")} <a data-go="chat">${L("Start one", "ابدأ واحدة")}</a></p>`;
}
function spark(rows) {
  if (!rows.length) return `<p class="sub">${L("No data", "لا بيانات")}</p>`;
  const w = 600, h = 70, max = Math.max(10, ...rows.map(r => r.cpu_pct));
  const pts = rows.map((r, i) => `${(i / (rows.length - 1 || 1)) * w},${h - (r.cpu_pct / max) * (h - 6) - 3}`).join(" ");
  const last = rows[rows.length - 1].cpu_pct, avg = (rows.reduce((a, r) => a + r.cpu_pct, 0) / rows.length).toFixed(1);
  return `<div class="stat-row"><div class="stat"><span class="sub">${L("Now", "الآن")}</span><b>${last}%</b></div><div class="stat"><span class="sub">${L("Average", "المتوسط")}</span><b>${avg}%</b></div><div class="stat"><span class="sub">${L("Peak", "الأعلى")}</span><b>${Math.max(...rows.map(r => r.cpu_pct))}%</b></div></div>
    <svg class="spark" viewBox="0 0 ${w} ${h}" preserveAspectRatio="none" style="transform:scaleX(-1)"><polyline fill="none" stroke="#3fe0c5" stroke-width="2" points="${pts}"/></svg>`;
}

/* ---------- containers (drag to set your own order) ---------- */
function sortCts(cts) {
  const order = LS.get("ctOrder", []);
  const pos = id => { const i = order.indexOf(String(id)); return i < 0 ? 1000 + +id : i; };
  return [...cts].sort((a, b) => pos(a.vmid) - pos(b.vmid));
}
function viewContainers() {
  $("#main").innerHTML = `<div class="page-head"><h2>${L("Containers", "الحاويات")}</h2><span class="sub">${L("Drag the cards to arrange them", "اسحب البطاقات لترتيبها كما تريد")}</span></div><div class="ct-grid" id="cts"></div>`;
  renderContainers();
}
function renderContainers() {
  const el = $("#cts"); if (!el) return;
  if (!S.overview) { el.innerHTML = SK.cards(4); return; }
  if (el.querySelector(".dragging")) return;
  const cts = sortCts(Array.isArray(S.overview.containers) ? S.overview.containers : []);
  el.innerHTML = cts.map(c => `<div class="ct glass" data-id="${c.vmid}">
    <div style="display:flex;align-items:center;gap:10px"><h4 style="flex:1">${esc(c.name)} <span class="sub">· ${c.vmid}</span></h4>
    <span class="pill ${c.status === "running" ? "ok" : "bad"}">${c.status === "running" ? L("Running", "يعمل") : L("Stopped", "متوقف")}</span></div>
    <div class="sub ltr" style="margin-top:4px">${esc(c.ip || "")} ${c.type === "qemu" ? "· VM" : ""}</div>
    ${c.type === "lxc" ? `<div class="meta"><div><span class="sub">${L("Memory", "الذاكرة")}</span> <span class="ltr">${c.ram_pct}%</span>${bar(c.ram_pct)}</div>
    <div><span class="sub">${L("Disk", "القرص")}</span> <span class="ltr">${c.disk_pct}%</span>${bar(c.disk_pct)}</div></div>` : ""}
    <div class="sub" style="margin-top:10px">${c.status === "running" ? L("up ", "يعمل منذ ") + esc(c.uptime) : ""}</div></div>`).join("");
  $$(".ct", el).forEach(c => c.onclick = () => { location.hash = "container/" + c.dataset.id; });
  sortable(el, ".ct", ids => LS.set("ctOrder", ids));
}
function viewContainer(vmid) {
  $("#main").innerHTML = `<div id="ctPage"></div>`;
  containerBody(vmid, $("#ctPage"));
}
/** A container's page into [el]: its own page, or (inPlace) under the home drawing. */
async function containerBody(vmid, el, { inPlace = false } = {}) {
  const $ = s => el.querySelector(s), $$ = s => [...el.querySelectorAll(s)];
  const back = inPlace ? "" : `<a onclick="location.hash='containers'">${L("← Containers", "→ الحاويات")}</a>`;
  if (!el.dataset.loaded) el.innerHTML = `<div class="page-head">${back}<span class="bone" style="width:200px;height:26px;border-radius:9px"></span><div class="grow"></div><span class="bone" style="width:180px;height:30px;border-radius:99px"></span></div>
    <div class="detail"><section class="card glass">${SK.stats(3)}${SK.lines(2)}</section><section class="card glass">${SK.list(3)}</section>
    <section class="card glass" style="grid-column:1/-1">${SK.code(4)}</section></div>`;
  let d;
  try { d = await api(`/api/app/containers/${vmid}`); } catch (e) { el.innerHTML = `<div class="page-head">${back}</div><p class="bad">${esc(friendly(e))}</p>`; return; }
  if (!el.isConnected) return;
  el.dataset.loaded = 1;
  const run = d.status === "running";
  el.innerHTML = `<div class="page-head">${back}<h2>${esc(d.name)} <span class="sub">· ${vmid}</span></h2>
    <span class="pill ${run ? "ok" : "bad"}">${run ? L("Running", "يعمل") : L("Stopped", "متوقف")}</span><div class="grow"></div>
    <div class="actions">
      ${run ? `<button class="btn sm" data-a="reboot">${L("Restart", "إعادة تشغيل")}</button><button class="btn sm danger" data-a="shutdown">${L("Stop", "إيقاف")}</button>` : `<button class="btn sm primary" data-a="start">${L("Start", "تشغيل")}</button>`}
      <button class="btn sm" data-a="snapshot">${L("Snapshot", "لقطة")}</button><button class="btn sm" onclick="location.hash='terminal/${vmid}'">${L("Terminal", "طرفية")}</button></div></div>
    <div class="detail">
      <section class="card glass"><div class="card-head"><h3>${L("Resources", "الموارد")}</h3></div><div class="stat-row">
        <div class="stat"><span class="sub">${L("CPU", "المعالج")}</span><b>${d.cpu_pct}%</b></div>
        <div class="stat"><span class="sub">${L("Memory", "الذاكرة")}</span><b>${esc(d.ram)}</b>${bar(d.ram_pct)}</div>
        <div class="stat"><span class="sub">${L("Disk", "القرص")}</span><b>${esc(d.disk)}</b>${bar(d.disk_pct)}</div></div>
        <p class="sub">${L("up", "يعمل منذ")} ${esc(d.uptime)}</p>
        ${(d.interfaces || []).map(i => `<div class="ltr sub">${esc(i.name)} ${esc(i.inet)}</div>`).join("")}</section>
      <section class="card glass"><div class="card-head"><h3>${L("Snapshots", "اللقطات")}</h3></div><div class="list">
        ${(Array.isArray(d.snapshots) ? d.snapshots : []).filter(s => s.name !== "current").reverse().map(s => `<div class="row"><div class="grow">
          <div class="title ltr">${esc(s.name)}</div><div class="sub">${esc(s.time)} ${esc(s.description || "")}</div></div>
          <button class="btn sm" data-rollback="${esc(s.name)}">${L("Restore", "استرجاع")}</button></div>`).join("") || `<p class="empty">${L("No snapshots", "لا لقطات")}</p>`}</div></section>
      <section class="card glass" style="grid-column:1/-1"><div class="card-head"><h3>${L("Log (warnings and errors)", "السجل (تحذيرات وأخطاء)")}</h3><button class="btn sm" id="logsBtn">${L("Load", "تحميل")}</button></div><pre id="logs">${L("Press Load", "اضغط تحميل")}</pre></section>
    </div>`;
  const act = async (a, name) => {
    try {
      const r = await api(`/api/app/containers/${vmid}/${a}`, { method: "POST", body: { name: name || "" } });
      const pending = r.result && r.result.pending_approval;
      if (pending) { toast(L("Approval request created: ", "أُنشئ طلب موافقة ") + pending); openApproval(pending); } else toast(L("Done", "تم"));
      setTimeout(() => el.isConnected && containerBody(vmid, el, { inPlace }), 1500);
    } catch (e) { toast(friendly(e), 5000); }
  };
  $$("[data-a]").forEach(b => b.onclick = async () => {
    const a = b.dataset.a;
    if (a === "snapshot") { const n = await promptBox(L("Snapshot name", "اسم اللقطة"), "web_" + new Date().toISOString().slice(0, 16).replace(/[-:T]/g, "")); if (n) act(a, n); return; }
    const labels = { start: L("Start", "تشغيل"), reboot: L("Restart", "إعادة تشغيل"), shutdown: L("Stop", "إيقاف") };
    if (await confirmBox(labels[a] + L(" container ", " الحاوية ") + vmid + L("?", "؟"), "", labels[a], a === "shutdown")) act(a);
  });
  $$("[data-rollback]").forEach(b => b.onclick = async () => {
    if (await confirmBox(L("Restore snapshot ", "استرجاع اللقطة ") + b.dataset.rollback, L("Everything changed after it will be lost. Needs approval.", "سيضيع كل ما تغيّر بعدها. يحتاج موافقة."), L("Create request", "إنشاء طلب"), true)) act("rollback", b.dataset.rollback);
  });
  $("#logsBtn").onclick = async () => { $("#logs").outerHTML = `<div id="logs">${SK.code(6)}</div>`; try { const t = (await api(`/api/app/containers/${vmid}/logs?lines=80`)).text || L("(nothing)", "(لا شيء)"); $("#logs").outerHTML = `<pre id="logs">${esc(t)}</pre>`; } catch (e) { $("#logs").outerHTML = `<pre id="logs">${esc(friendly(e))}</pre>`; } };
}

/* ---------- alerts & events ---------- */
async function viewAlerts() {
  const o = S.overview || {};
  const al = Array.isArray(o.alerts) ? o.alerts : [];
  $("#main").innerHTML = `<div class="page-head"><h2>${L("Alerts", "التنبيهات")}</h2></div>
    <div class="detail"><section class="card glass"><div class="card-head"><h3>${L("Active now", "نشطة الآن")}</h3></div>${cardBody("alerts")}</section>
    <section class="card glass"><div class="card-head"><h3>${L("Approval requests", "طلبات الموافقة")}</h3></div>${cardBody("approvals")}</section>
    <section class="card glass" style="grid-column:1/-1"><div class="card-head"><h3>${L("Timeline", "السجل الزمني")}</h3></div><div class="list" id="events">${SK.list(6)}</div></section></div>`;
  try {
    const ev = await api("/api/app/events?limit=80");
    const cls = k => /recover|ok|done/.test(k) ? "ok" : /alert|fail|error|down/.test(k) ? "bad" : "warn";
    $("#events").innerHTML = ev.map(e => `<div class="row"><span class="pill ${cls(e.kind)} ltr">${esc(e.kind)}</span>
      <div class="grow">${esc(e.message).replace(/\n/g, "<br>")}</div><span class="sub" style="white-space:nowrap">${fmtTime(e.ts)}</span></div>`).join("") || `<p class="empty">${L("No events", "لا أحداث")}</p>`;
  } catch (e) { $("#events").innerHTML = `<p class="bad">${esc(friendly(e))}</p>`; }
}

/* ---------- approvals ---------- */
const STATUS = { pending: L("Waiting", "ينتظر"), done: L("Done", "نُفّذ"), failed: L("Failed", "فشل"), denied: L("Denied", "مرفوض"), expired: L("Expired", "انتهت المهلة"), running: L("Running", "جارٍ التنفيذ") };
function approvalHtml(d) {
  const a = d.args || {};
  let body = d.tool === "run_command"
    ? `<b>${a.target === "host" ? L("Command on the server (root)", "أمر على السيرفر (root)") : L("Command in container ", "أمر داخل الحاوية ") + esc(a.target) + " (root)"}</b>${a.reason ? `<div class="sub">${esc(a.reason)}</div>` : ""}<pre>${esc(a.command)}</pre>`
    : `<b class="ltr">${esc(d.tool)}</b><div class="sub" style="white-space:pre-wrap">${esc((d.plan || "").split("\n").slice(1).join("\n").slice(0, 800))}</div>${d.diff ? `<pre>${esc(d.diff)}</pre>` : ""}`;
  if (d.result && d.result !== "null") {
    let out = null; try { out = JSON.parse(d.result); } catch {}
    body += out && "output" in out
      ? `<div class="${out.exit_code === 0 ? "ok" : "bad"}">${L("Result", "النتيجة")} · exit ${out.exit_code}</div><pre>${esc((out.output || L("(no output)", "(لا مخرجات)")).slice(-4000))}</pre>`
      : `<pre>${esc(String(d.result).slice(0, 2000))}</pre>`;
  }
  const left = Math.max(0, Math.round(d.expires - d.now));
  return { body, left, pending: d.status === "pending" };
}
async function openApproval(id) {
  let d; try { d = await api("/api/app/approvals/" + encodeURIComponent(id)); } catch (e) { toast(friendly(e)); return; }
  const { body, left, pending } = approvalHtml(d);
  modal(`<h3>${L("Approval request", "طلب موافقة")} · ${esc(id)} <span class="pill ${pending ? "warn" : d.status === "done" ? "ok" : "bad"}">${STATUS[d.status] || d.status}</span></h3>${body}
    ${pending ? `<p class="sub">${L("Expires in", "ينتهي بعد")} ${Math.floor(left / 60)}:${String(left % 60).padStart(2, "0")}</p>` : ""}
    <div class="actions">${pending ? `<button class="btn primary" id="apOk">${L("Approve (with PIN)", "موافقة (بالرمز السري)")}</button><button class="btn danger" id="apNo">${L("Deny", "رفض")}</button>` : ""}<button class="btn" data-close>${L("Close", "إغلاق")}</button></div>`,
    (box, close) => {
      if (!pending) return;
      $("#apOk", box).onclick = async () => {
        close();
        try { const r = await withUnlock(() => api(`/api/web/approvals/${id}/approve`, { method: "POST", headers: { "X-Unlock": S.unlock } })); if (r) { toast(L("Done: ", "نُفّذ: ") + (r.status || "")); refresh(); openApproval(id); } }
        catch (e) { toast(friendly(e), 5000); }
      };
      $("#apNo", box).onclick = async () => { close(); try { await api(`/api/app/approvals/${id}/deny`, { method: "POST" }); toast(L("Request denied", "رُفض الطلب")); refresh(); } catch (e) { toast(friendly(e)); } };
    });
}

/* ---------- chat with history ---------- */
function md(text) {
  const parts = String(text || "").split(/```[^\n]*\n?/);
  return parts.map((p, i) => i % 2 ? `<pre>${esc(p.replace(/\n$/, ""))}</pre>` :
    esc(p).replace(/`([^`\n]+)`/g, "<code>$1</code>").replace(/\*\*([^*]+)\*\*/g, "<b>$1</b>").replace(/^#{1,4} (.*)$/gm, "<b>$1</b>")
      .replace(/^\s*[-*] /gm, "• ").replace(/\n/g, "<br>")).join("");
}
const newId = () => "web-" + Date.now().toString(36) + Math.random().toString(36).slice(2, 7);

async function viewChat(id) {
  S.conv = id;
  $("#main").innerHTML = `<div class="chat">
    <aside class="convs glass"><button class="btn primary" id="newChat">+ ${L("New conversation", "محادثة جديدة")}</button>
      <input id="convSearch" placeholder="${L("Search conversations…", "بحث في المحادثات…")}"><div class="conv-list" id="convList">${SK.list(6)}</div></aside>
    <section class="thread glass"><div class="thread-head"><b id="threadTitle">${L("New conversation", "محادثة جديدة")}</b>
      <button class="icon-btn" id="renameBtn" title="${L("Rename", "إعادة تسمية")}">✎</button><button class="icon-btn" id="deleteBtn" title="${L("Delete", "حذف")}">🗑</button></div>
      <div class="msgs" id="msgs"></div>
      <div class="composer"><textarea id="input" rows="1" placeholder="${L("Message Lezrag…", "اكتب للزرگ…")}"></textarea>
      <button class="btn primary" id="sendBtn">${L("Send", "إرسال")}</button></div></section></div>`;
  $("#newChat").onclick = () => { location.hash = "chat"; };
  let t; $("#convSearch").oninput = e => { clearTimeout(t); t = setTimeout(() => loadConvs(e.target.value), 250); };
  const input = $("#input");
  input.oninput = () => { input.style.height = "auto"; input.style.height = Math.min(180, input.scrollHeight) + "px"; };
  input.onkeydown = e => { if (e.key === "Enter" && !e.shiftKey && !e.isComposing) { e.preventDefault(); send(); } };
  $("#sendBtn").onclick = send;
  $("#renameBtn").onclick = async () => { if (!S.conv) return; const n = await promptBox(L("Conversation name", "اسم المحادثة"), $("#threadTitle").textContent); if (n) { await api("/api/chats/" + encodeURIComponent(S.conv), { method: "PATCH", body: { title: n } }); $("#threadTitle").textContent = n; loadConvs(); } };
  $("#deleteBtn").onclick = () => S.conv && deleteConv(S.conv);
  loadConvs();
  if (id) await loadThread(id); else showWelcome();
  input.focus();
}
function showWelcome() {
  $("#threadTitle").textContent = L("New conversation", "محادثة جديدة");
  $("#renameBtn").classList.add("hidden"); $("#deleteBtn").classList.add("hidden");
  const ex = [L("How is the server?", "كيف حال السيرفر؟"), L("Which containers are stopped?", "ما الحاويات المتوقفة؟"), L("Are there any alerts?", "هل توجد تنبيهات؟"), L("How much disk space is left?", "كم المساحة الباقية على القرص؟")];
  $("#msgs").innerHTML = `<div class="welcome"><div class="logo snap-on-click">${LOGO}</div><h3>${L("Hi, I'm Lezrag", "مرحباً، أنا لزرگ")}</h3><p>${L("Ask me about the server or ask me to do something. Anything that changes something shows up here for your approval first.", "اسألني عن السيرفر أو اطلب مني فعل شيء. أي أمر يغيّر شيئاً يظهر لك هنا للموافقة أولاً.")}</p>
    <div class="chips">${ex.map(e => `<span class="chip">${e}</span>`).join("")}</div></div>`;
  $$(".welcome .chip").forEach(c => c.onclick = () => { $("#input").value = c.textContent; send(); });
  snapLogo($(".welcome svg.snap-logo"));
}
async function loadConvs(q = "") {
  try { S.chats = await api("/api/chats?limit=200&q=" + encodeURIComponent(q)); } catch { return; }
  const el = $("#convList"); if (!el) return;
  const day = 86400, now = Date.now() / 1000, today = new Date().setHours(0, 0, 0, 0) / 1000;
  const group = ts => ts >= today ? L("Today", "اليوم") : ts >= today - day ? L("Yesterday", "أمس") : ts >= today - 7 * day ? L("This week", "هذا الأسبوع") : L("Older", "أقدم");
  let last = "";
  el.innerHTML = S.chats.map(c => {
    const g = group(c.updated); const head = g !== last ? `<div class="conv-group">${g}</div>` : ""; last = g;
    return head + `<div class="conv ${c.id === S.conv ? "on" : ""}" data-id="${esc(c.id)}"><div class="t">${esc(c.title)}</div>
      <div class="d">${c.source === "web" ? "💻" : "📱"} ${esc(c.last || "")}</div>
      <div class="ops"><button class="icon-btn" data-ren title="${L("Rename", "إعادة تسمية")}">✎</button><button class="icon-btn" data-del title="${L("Delete", "حذف")}">🗑</button></div></div>`;
  }).join("") || `<p class="empty">${q ? L("No results", "لا نتائج") : L("No conversations yet", "لا محادثات بعد")}</p>`;
  void now;
  $$(".conv", el).forEach(c => {
    c.onclick = e => { if (e.target.closest(".ops")) return; location.hash = "chat/" + encodeURIComponent(c.dataset.id); };
    $("[data-del]", c).onclick = () => deleteConv(c.dataset.id);
    $("[data-ren]", c).onclick = async () => { const n = await promptBox(L("Conversation name", "اسم المحادثة"), $(".t", c).textContent); if (n) { await api("/api/chats/" + encodeURIComponent(c.dataset.id), { method: "PATCH", body: { title: n } }); loadConvs(); if (c.dataset.id === S.conv) $("#threadTitle").textContent = n; } };
  });
}
async function deleteConv(id) {
  if (!(await confirmBox(L("Delete the conversation?", "حذف المحادثة؟"), L("The conversation and its messages are deleted from the server for good.", "تُحذف المحادثة ورسائلها نهائياً من السيرفر."), L("Delete", "حذف"), true))) return;
  try { await api("/api/chats/" + encodeURIComponent(id), { method: "DELETE" }); toast(L("Deleted", "حُذفت")); if (id === S.conv) location.hash = "chat"; else loadConvs(); }
  catch (e) { toast(friendly(e)); }
}
async function loadThread(id) {
  $("#msgs").innerHTML = SK.thread();
  let c;
  try { c = await api("/api/chats/" + encodeURIComponent(id)); }
  catch (e) { if (e.status === 404) { showWelcome(); return; } $("#msgs").innerHTML = `<p class="bad">${esc(friendly(e))}</p>`; return; }
  $("#threadTitle").textContent = c.title;
  $("#renameBtn").classList.remove("hidden"); $("#deleteBtn").classList.remove("hidden");
  $("#msgs").innerHTML = "";
  c.messages.forEach(m => addMsg(m.role === "user", m.text, m.ts, false, m.approvals));
  scrollDown();
}
/* a command typed in the chat, run on the server without the model (direct.py): "$ command   [where]", then its
   output, shown as a terminal prints it */
const isCmd = (mine, error, text) => !mine && !error && text.startsWith("$ ");
function cmdHtml(text) {
  const i = text.indexOf("\n"), head = i < 0 ? text : text.slice(0, i), body = i < 0 ? "" : text.slice(i + 1).trimEnd();
  return `<div class="cmd-head">${esc(head)}</div>${body ? `<pre class="cmd-out">${esc(body)}</pre>` : ""}`;
}
function addMsg(mine, text, ts, error = false, approvals = []) {
  const msgs = $("#msgs"); if (!msgs) return;
  $(".welcome", msgs)?.remove();
  const cmd = text && isCmd(mine, error, text);
  if (text) msgs.insertAdjacentHTML("beforeend", `<div class="msg ${mine ? "me" : "jv"} ${error ? "error" : ""} ${cmd ? "cmd" : ""}"${mine ? ' dir="auto"' : ""}>${cmd ? cmdHtml(text) : md(text)}${ts ? `<div class="time">${fmtTime(ts)}</div>` : ""}</div>`);
  (approvals || []).forEach(id => { const el = document.createElement("div"); el.className = "approval glass"; el.dataset.card = id; msgs.append(el); renderCard(el, id); });
}
const scrollDown = () => { const m = $("#msgs"); if (m) m.scrollTop = m.scrollHeight; };
async function renderCard(el, id) {
  el.innerHTML = `<h4><span>${L("Approval request", "طلب موافقة")} · ${esc(id)}</span></h4>${SK.lines(3)}`;
  let d; try { d = await api("/api/app/approvals/" + encodeURIComponent(id)); } catch (e) { el.innerHTML = `<h4><span>${L("Approval request", "طلب موافقة")} · ${esc(id)}</span></h4><p class="bad">${esc(friendly(e))}</p>`; return; }
  const { body, left, pending } = approvalHtml(d);
  el.className = "approval glass " + (pending ? "" : d.status === "done" ? "done" : "closed");
  el.innerHTML = `<h4><span>🔒 ${L("Approval request", "طلب موافقة")} · ${esc(id)}</span>${pending ? `<span class="sub">${Math.floor(left / 60)}:${String(left % 60).padStart(2, "0")}</span>` : `<span class="pill ${d.status === "done" ? "ok" : "bad"}">${STATUS[d.status] || d.status}</span>`}</h4>
    ${body}${pending ? `<div class="actions"><button class="btn primary" data-ok>${L("Approve (with PIN)", "موافقة (بالرمز السري)")}</button><button class="btn danger" data-no>${L("Deny", "رفض")}</button></div>` : ""}`;
  if (pending) {
    $("[data-ok]", el).onclick = () => decide(el, id, true);
    $("[data-no]", el).onclick = () => decide(el, id, false);
  }
}
async function decide(el, id, approve) {
  if (S.busy) return;
  const conv = S.conv;
  const call = () => api("/api/web/chat/approval", { method: "POST", body: { session: conv, id, approve }, headers: { "X-Unlock": S.unlock } });
  setBusy(true, approve ? L("Running…", "ينفّذ…") : L("Denying…", "يرفض الطلب…"));
  try {
    const r = approve ? await withUnlock(call) : await call();
    if (r) { await renderCard(el, id); if (S.conv === conv) { addMsg(false, r.answer, Date.now() / 1000, false, r.approvals); scrollDown(); } refresh(); }
  } catch (e) { addMsg(false, friendly(e), 0, true); }
  finally { setBusy(false); }
}
function setBusy(on, label = L("Thinking…", "يفكّر…")) {
  S.busy = on; const b = $("#sendBtn"); if (b) b.disabled = on;
  $("#typing")?.remove();
  if (on) { $("#msgs")?.insertAdjacentHTML("beforeend", `<div class="typing" id="typing">${logoSvg({ loop: true, pause: 300, cls: "think" })}<span id="typingText">${label}</span><div class="typing-steps" id="typingSteps"></div></div>`); scrollDown(); }
}
/* while waiting for an answer, show the steps Jarvis is taking for this conversation (from the live stream) */
function chatProgress(run) {
  const t = $("#typing"); if (!t || !S.busy || run.session !== S.conv) return;
  const cur = run.steps.find(s => !s.done);
  $("#typingText").textContent = cur ? cur.label + "…" : run.answer ? L("Writing…", "يكتب…") : run.thought ? L("Thinking…", "يفكّر…") : L("Thinking…", "يفكّر…");
  $("#typingSteps").innerHTML = run.steps.map(stepLine).join("") + (run.answer ? `<div class="typing-preview">${md(run.answer)}</div>` : "");
  scrollDown();
}
async function send() {
  const input = $("#input"); const text = input.value.trim();
  if (!text || S.busy) return;
  if (!S.conv) { S.conv = newId(); history.replaceState(null, "", "#chat/" + S.conv); $("#renameBtn").classList.remove("hidden"); $("#deleteBtn").classList.remove("hidden"); $("#threadTitle").textContent = text.slice(0, 60); }
  const conv = S.conv;
  input.value = ""; input.style.height = "auto";
  addMsg(true, text, Date.now() / 1000); setBusy(true);
  try {
    const r = await api("/api/chat", { method: "POST", body: { message: text, session: conv, source: "web" } });
    if (S.conv === conv) addMsg(false, r.answer, Date.now() / 1000, false, r.approvals);
    if ((r.approvals || []).length) refresh();
  } catch (e) { if (S.conv === conv) addMsg(false, friendly(e), 0, true); }
  finally { setBusy(false); scrollDown(); loadConvs($("#convSearch")?.value || ""); }
}

/* ---------- terminal (PIN), quick commands shared with the app ---------- */
async function viewTerminal(target) {
  if (target) S.termTarget = target;
  if (!S.unlock) {
    $("#main").innerHTML = `<div class="page-head"><h2>${L("Terminal", "الطرفية")}</h2></div><div class="locked glass" style="padding:34px">
      <div style="font-size:44px;color:var(--teal)" class="mono">›_</div><h3 style="margin:0">${L("Terminal locked", "الطرفية مقفلة")}</h3>
      <p class="sub" style="margin:0">${L("Commands run as", "الأوامر تعمل بصلاحيات")} root ${L("on the server. Unlock it with your PIN.", "على السيرفر. افتحها بالرمز السري.")}</p>
      <button class="btn primary" id="unlockBtn">${L("Unlock", "فتح")}</button></div>`;
    $("#unlockBtn").onclick = async () => { if (await ensureUnlock()) viewTerminal(); };
    return;
  }
  const cts = sortCts(Array.isArray(S.overview?.containers) ? S.overview.containers : []).filter(c => c.type !== "qemu");
  const targets = [["host", L("Server", "السيرفر")], ...cts.map(c => [String(c.vmid), `${c.vmid} · ${c.name}`])];
  $("#main").innerHTML = `<div class="term">
    <div class="page-head" style="margin:0"><h2>${L("Terminal", "الطرفية")}</h2><span class="sub">${L("Direct", "أوامر")} root ${L("commands", "مباشرة")} · ${L("every command is logged", "كل أمر يُسجَّل")}</span><div class="grow"></div>
      <button class="btn sm" id="clearBtn">${L("Clear", "مسح")}</button><button class="btn sm danger" id="lockBtn">${L("Lock", "قفل")}</button></div>
    <div class="chips">${targets.map(([id, l]) => `<span class="chip ${id === S.termTarget ? "on" : ""}" data-t="${id}">${esc(l)}</span>`).join("")}</div>
    <div class="chips" id="quick"></div>
    <div class="term-out" id="termOut"></div>
    <div class="term-in glass"><span id="prompt"></span><input id="cmd" autocomplete="off" spellcheck="false" placeholder="command…">
      <button class="btn primary sm" id="runBtn">${L("Start", "تشغيل")}</button></div></div>`;
  $$("[data-t]").forEach(c => c.onclick = () => { S.termTarget = c.dataset.t; $$("[data-t]").forEach(x => x.classList.toggle("on", x === c)); $("#prompt").textContent = prompt_(S.termTarget); $("#cmd").focus(); });
  $("#prompt").textContent = prompt_(S.termTarget);
  $("#clearBtn").onclick = () => { S.term = []; renderTerm(); };
  $("#lockBtn").onclick = () => { lockNow(); viewTerminal(); };
  const cmd = $("#cmd");
  cmd.onkeydown = e => {
    if (e.key === "Enter") runCmd(cmd.value);
    else if (e.key === "ArrowUp" && S.termHist.length) { S.histIdx = Math.min(S.histIdx + 1, S.termHist.length - 1); cmd.value = S.termHist[S.termHist.length - 1 - S.histIdx]; e.preventDefault(); }
    else if (e.key === "ArrowDown") { S.histIdx = Math.max(S.histIdx - 1, -1); cmd.value = S.histIdx < 0 ? "" : S.termHist[S.termHist.length - 1 - S.histIdx]; e.preventDefault(); }
    else if (e.key === "l" && e.ctrlKey) { S.term = []; renderTerm(); e.preventDefault(); }
  };
  $("#runBtn").onclick = () => runCmd(cmd.value);
  renderTerm(); cmd.focus();
  try { S.quick = await api("/api/web/quick"); } catch {}
  renderQuick();
}
const prompt_ = t => t === "host" ? "root@mel#" : `ct${t}#`;
function renderTerm() {
  const out = $("#termOut"); if (!out) return;
  out.innerHTML = S.term.length ? S.term.map(e => `<div class="entry"><div class="cmd">${esc(prompt_(e.target))} ${esc(e.command)}</div>
    ${e.running ? `<div class="sub">…</div>` : e.error ? `<div class="exit">${esc(e.error)}</div>` : `${e.output ? `<div class="out">${esc(e.output)}</div>` : ""}${e.exit ? `<div class="exit">[exit ${e.exit}]</div>` : ""}`}</div>`).join("")
    : `<div class="sub"># ${L("Type a command, then", "اكتب أمراً ثم")} Enter. ${L(". Dotted buttons are quick commands: drag to reorder; the", "الأزرار المنقّطة أوامر سريعة: اسحبها لترتيبها، وزر")} + ${L("button adds one.", "لإضافة واحد.")}</div>`;
  out.scrollTop = out.scrollHeight;
}
function renderQuick() {
  const el = $("#quick"); if (!el) return;
  el.innerHTML = S.quick.map((q, i) => `<span class="chip quick" data-id="${i}" title="${esc(q.command)} — ${L("double-click to edit", "انقر مرتين للتعديل")}">${esc(q.label)}</span>`).join("") +
    `<span class="chip" id="addQuick" title="${L("New quick command", "أمر سريع جديد")}">+</span>`;
  $$(".chip.quick", el).forEach(c => {
    c.onclick = () => runCmd(S.quick[+c.dataset.id].command);
    c.ondblclick = () => editQuick(+c.dataset.id);
  });
  $("#addQuick").onclick = () => editQuick(-1);
  sortable(el, ".chip.quick", ids => { S.quick = ids.map(i => S.quick[+i]); saveQuick(); });
}
function saveQuick() { api("/api/web/quick", { method: "PUT", body: S.quick }).then(r => { S.quick = r; renderQuick(); }).catch(e => toast(friendly(e))); }
function editQuick(i) {
  const q = i >= 0 ? S.quick[i] : { label: "", command: "" };
  modal(`<h3>${i >= 0 ? L("Edit quick command", "تعديل أمر سريع") : L("New quick command", "أمر سريع جديد")}</h3>
    <input id="qL" placeholder="${L("Name (e.g. Disk)", "الاسم (مثلاً: المساحة)")}" value="${esc(q.label)}">
    <textarea id="qC" rows="3" class="ltr mono" placeholder="df -h">${esc(q.command)}</textarea>
    <div class="actions"><button class="btn primary" id="qOk">${L("Save", "حفظ")}</button>${i >= 0 ? `<button class="btn danger" id="qDel">${L("Delete", "حذف")}</button>` : ""}<button class="btn" data-close>${L("Cancel", "إلغاء")}</button></div>`,
    (box, close) => {
      $("#qOk", box).onclick = () => { const l = $("#qL", box).value.trim(), c = $("#qC", box).value.trim(); if (!l || !c) return; if (i >= 0) S.quick[i] = { label: l, command: c }; else S.quick.push({ label: l, command: c }); close(); saveQuick(); };
      if (i >= 0) $("#qDel", box).onclick = () => { S.quick.splice(i, 1); close(); saveQuick(); };
    });
}
async function runCmd(command) {
  command = command.trim();
  if (!command || S.termBusy) return;
  const cmd = $("#cmd"); if (cmd) cmd.value = "";
  S.termHist = S.termHist.filter(c => c !== command).concat(command); S.histIdx = -1;
  const e = { target: S.termTarget, command, running: true };
  S.term.push(e); renderTerm(); S.termBusy = true;
  try {
    const r = await withUnlock(() => api("/api/web/exec", { method: "POST", body: { target: e.target, command, timeout: 120 }, headers: { "X-Unlock": S.unlock } }));
    if (r) { e.output = r.output; e.exit = r.exit_code; } else e.error = L("Locked", "مقفل");
  } catch (err) { e.error = friendly(err); }
  finally { e.running = false; S.termBusy = false; renderTerm(); }
}

/* ---------- the opening: the splash each time the page opens, and when it comes back after a while away ---------- */
function openSplash() {
  S.offline = false;
  splash(() => !!S.overview || S.offline, { title: L("Lezrag", "لزرگ"), connecting: L("Connecting to the server…", "جارٍ الاتصال بالسيرفر…"), done: L("Ready", "جاهز") });
}
window.addEventListener("intro", () => snapLogo($(".dash-title svg.snap-logo")));
document.addEventListener("visibilitychange", () => {
  if (document.hidden) { S.hiddenAt = Date.now(); return; }
  if (S.token && S.hiddenAt && Date.now() - S.hiddenAt > 120000 && !$("#app").classList.contains("hidden")) {
    openSplash(); refresh();
    if (S.view === "home" && !S.focus) viewHome(); else pops(document);
  }
  S.hiddenAt = 0;
});

/* ---------- boot ---------- */
if (S.token) start(); else $("#login").classList.remove("hidden");


/* ---------- live: what Jarvis is doing right now ---------- */
const SRC = { api: L("📱 App / web", "📱 التطبيق / الويب"), diagnose: L("🩺 Auto diagnosis", "🩺 تشخيص تلقائي"), ntfy: L("🔔 Notification", "🔔 إشعار"), agent: L("⌨ Command line", "⌨ سطر الأوامر") };
S.runs = []; S.liveSeq = 0; S.liveOk = false;

async function liveConnect() {
  if (liveConnect.on) return; liveConnect.on = true;
  let wait = 1000;
  while (S.token) {
    try {
      const ctl = new AbortController(); liveConnect.ctl = ctl;
      const r = await fetch("/api/live?after=" + S.liveSeq, { headers: { Authorization: "Bearer " + S.token }, signal: ctl.signal });
      if (r.status === 401) { logout(); break; }
      if (!r.ok || !r.body) throw new Error("HTTP " + r.status);
      S.liveOk = true; wait = 1000; liveStatus();
      const reader = r.body.getReader(), dec = new TextDecoder();
      let buf = "";
      for (;;) {
        const { value, done } = await reader.read();
        if (done) break;
        buf += dec.decode(value, { stream: true });
        let i;
        while ((i = buf.indexOf("\n")) >= 0) {
          const line = buf.slice(0, i); buf = buf.slice(i + 1);
          if (line.trim()) { try { liveEvent(JSON.parse(line)); } catch (e) { console.warn(e); } }
        }
      }
    } catch (e) { /* dropped: reconnect */ }
    S.liveOk = false; liveStatus();
    await new Promise(r => setTimeout(r, wait)); wait = Math.min(wait * 2, 15000);
  }
  liveConnect.on = false;
}

function liveEvent(ev) {
  if (ev.kind === "ping") return;
  if (ev.seq) S.liveSeq = Math.max(S.liveSeq, ev.seq);
  let run = S.runs.find(r => r.id === ev.run);
  if (ev.kind === "run_start") {
    if (run) return;
    run = { id: ev.run, session: ev.session, source: ev.source, text: ev.text, ts: ev.ts, thought: "", answer: "", steps: [], approvals: [], notes: [], state: "thinking" };
    S.runs.unshift(run); S.runs.length = Math.min(S.runs.length, 40);
  }
  if (!run) return;
  switch (ev.kind) {
    case "thought": run.thought += ev.text; run.state = "thinking"; break;
    case "delta": run.answer += ev.text; run.state = "writing"; break;
    case "step": run.steps.push({ id: ev.id, tool: ev.tool, label: ev.label, args: ev.args, done: false, ts: ev.ts }); run.state = "tool";
      run.answer = run.answer ? run.answer + "\n\n" : ""; if (run.thought) run.thought += "\n\n"; break;   // text written before a tool call is an aside
    case "step_end": { const s = run.steps.find(x => x.id === ev.id); if (s) Object.assign(s, { done: true, ok: ev.ok, summary: ev.summary, output: ev.output, ms: ev.ms }); run.state = "thinking"; break; }
    case "approval": run.approvals.push(ev.approval); break;
    case "note": run.notes.push(ev.text); break;
    case "run_end": Object.assign(run, { state: "done", final: ev.answer, ms: ev.ms, approvals: ev.approvals || run.approvals }); break;
    case "run_error": Object.assign(run, { state: "error", error: ev.error }); break;
  }
  liveStatus();
  if (S.view === "live") renderRun(run);
  chatProgress(run);
}

function liveStatus() {
  const active = S.runs.some(r => r.state !== "done" && r.state !== "error" && Date.now() / 1000 - r.ts < 600);
  $("#liveDot")?.classList.toggle("hidden", !active);
  const h = $("#liveHead"); if (!h) return;
  h.innerHTML = !S.liveOk ? `<span class="pill bad">${L("Offline", "غير متصل")} · ${L("retrying", "يعيد المحاولة")}</span>`
    : active ? `<span class="pill live">● ${L("Working now", "يعمل الآن")}</span>` : `<span class="pill">${L("Idle", "هادئ")} · ${L("Waiting", "ينتظر")}</span>`;
}

const STATE = { thinking: L("Thinking", "يفكّر"), writing: L("Writing", "يكتب"), tool: L("Using a tool", "يستعمل أداة"), done: L("Finished", "انتهى"), error: L("Failed", "تعذّر") };
function stepLine(s) {
  const icon = !s.done ? `<span class="spin"></span>` : s.ok ? `<span class="st ok">✓</span>` : `<span class="st bad">✕</span>`;
  return `<div class="step ${s.done ? "" : "now"}">${icon}<span class="lbl">${esc(s.label)}${s.summary ? `: <b class="${s.ok ? "" : "bad"}">${esc(s.summary)}</b>` : s.done ? "" : "…"}</span>${s.ms != null ? `<span class="sub ms">${s.ms < 1000 ? s.ms + " ms" : (s.ms / 1000).toFixed(1) + L(" s", " ث")}</span>` : ""}</div>`;
}

function viewLive() {
  $("#main").innerHTML = `<div class="page live">
    <div class="page-head"><div><h2>${L("Lezrag live", "لزرگ مباشر")}</h2><p class="sub">${L("Everything it thinks, writes and every tool it uses, moment by moment, from the app, the web, calls and auto diagnosis.", "كل ما يفكّر فيه ويكتبه والأدوات التي يستعملها، لحظة بلحظة، من التطبيق والويب والمكالمات والتشخيص التلقائي.")}</p></div><div id="liveHead"></div></div>
    <div id="runs" class="runs"></div></div>`;
  liveStatus();
  const el = $("#runs");
  if (!S.runs.length) el.innerHTML = `<div class="glass empty-live">${logoSvg({ loop: true, pause: 3500, cls: "orb-logo glow" })}<h3>${L("Nothing running right now", "لا شيء يجري الآن")}</h3><p class="sub">${L("Ask Lezrag from the chat or the app, or call it, and you'll see its thinking, steps and answer here as it writes.", "اسأل لزرگ من المحادثة أو التطبيق أو اتصل به، وسترى هنا تفكيره وخطواته وجوابه وهو يكتبه.")}</p><a class="btn primary" href="#chat">${L("Open the conversation", "افتح المحادثة")}</a></div>`;
  else S.runs.slice().reverse().forEach(renderRun);
}

function renderRun(run) {
  const list = $("#runs"); if (!list) return;
  $(".empty-live", list)?.remove();
  let el = list.querySelector(`[data-run="${run.id}"]`);
  const fresh = !el;
  if (fresh) { el = document.createElement("article"); el.className = "run glass"; el.dataset.run = run.id; list.prepend(el); }
  const open = new Set($$("details[open]", el).map(d => d.dataset.k));
  const live = run.state !== "done" && run.state !== "error";
  const answer = run.state === "done" ? run.final : run.answer;
  const chat = run.session ? `<a href="#chat/${encodeURIComponent(run.session)}" class="sub">${L("Open conversation →", "فتح المحادثة ←")}</a>` : "";
  el.classList.toggle("active", live);
  el.innerHTML = `
    <header><span class="pill ${live ? "live" : run.state === "error" ? "bad" : "ok"}">${live ? "● " : ""}${STATE[run.state]}</span>
      <span class="sub">${esc(run.session?.startsWith("call-") ? L("📞 Call", "📞 مكالمة") : SRC[run.source] || run.source)} · ${fmtClock(run.ts)}${run.ms ? ` · ${(run.ms / 1000).toFixed(1)} ${L("s", "ث")}` : ""}</span><span class="grow"></span>${chat}</header>
    <div class="q">${esc(run.text.replace(/^\[(?:مكالمة صوتية|Voice call)[^\]]*\]\s*/, ""))}</div>
    ${run.thought ? `<details data-k="th" ${open.has("th") || (live && !run.answer) ? "open" : ""}><summary>💭 ${L("Lezrag's thinking", "تفكير لزرگ")}</summary><div class="thought" dir="auto">${esc(run.thought.trim())}</div></details>` : ""}
    ${run.steps.length ? `<div class="steps">${run.steps.map((s, i) => `<details data-k="s${i}" ${open.has("s" + i) ? "open" : ""}><summary>${stepLine(s)}</summary>
        <div class="step-io"><div class="sub">${esc(s.tool)}</div>${s.args && s.args !== "{}" ? `<pre class="ltr">${esc(s.args)}</pre>` : ""}${s.output ? `<pre class="ltr out">${esc(s.output)}</pre>` : ""}</div></details>`).join("")}</div>` : ""}
    ${run.notes.map(n => `<p class="note">⚑ ${esc(n)}</p>`).join("")}
    ${answer ? `<div class="answer">${md(answer)}${run.state === "writing" ? `<span class="caret"></span>` : ""}</div>` : live ? `<div class="answer sub">${run.steps.length ? "…" : L("Thinking…", "يفكّر…")}</div>` : ""}
    ${run.error ? `<p class="bad">${esc(run.error)}</p>` : ""}
    ${run.approvals.length ? `<div class="chips">${run.approvals.map(a => `<button class="chip warn" data-ap="${esc(a)}">🔒 ${L("Approval request", "طلب موافقة")} ${esc(a)}</button>`).join("")}</div>` : ""}`;
  $$("[data-ap]", el).forEach(b => b.onclick = () => openApproval(b.dataset.ap));
}
