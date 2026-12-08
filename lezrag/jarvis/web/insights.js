/* Lezrag web: every storage space, the forecasts, and the time machine on the home drawing.
   Loaded after app.js (uses its helpers: $, $$, esc, L, api, icon, bar, pctClass, friendly, SK, S, sceneCts…). */

const LEVEL = {
  crit: { cls: "bad", label: () => L("Within a week", "خلال أسبوع") },
  warn: { cls: "warn", label: () => L("Within a month", "خلال شهر") },
  info: { cls: "info", label: () => L("Worth knowing", "للعلم") },
  ok: { cls: "ok", label: () => L("All good", "سليم") },
};
const fmtDay = ts => new Date(ts * 1000).toLocaleDateString(L("en-GB", "ar-u-nu-latn"), { day: "numeric", month: "short" });
const gb = v => v == null ? "–" : v >= 1000 ? (v / 1024).toFixed(2) + " TiB" : v.toFixed(v < 10 ? 1 : 0) + " GiB";
const ageText = h => h == null ? L("never", "أبداً") : h < 1 ? L("less than an hour ago", "منذ أقل من ساعة") : h < 48 ? L(`${Math.round(h)} h ago`, `منذ ${Math.round(h)} س`) : L(`${Math.round(h / 24)} days ago`, `منذ ${Math.round(h / 24)} يوماً`);

/* ---------- forecast chart: the history, the dashed projection to the limit, the limit itself ---------- */
function fcChart(it, { h = 120 } = {}) {
  const W = 600, H = h;
  if (it.series_kind === "hours") {                      // internet loss by hour of the day
    const max = Math.max(4, ...it.series.map(p => p[1] || 0)) * 1.1, bw = W / 24;
    const avg = it.now || 0;
    return `<div class="fc-chart"><svg viewBox="0 0 ${W} ${H}" preserveAspectRatio="none">
      ${it.series.map(([hh, v]) => { const y = H - (v / max) * H, bad = v >= Math.max(3, 2 * avg);
        return `<rect x="${hh * bw + 2}" y="${y}" width="${bw - 4}" height="${H - y}" rx="3" class="${bad ? "fc-bad" : "fc-bar"}"/>`; }).join("")}
      <line x1="0" x2="${W}" y1="${H - (avg / max) * H}" y2="${H - (avg / max) * H}" class="fc-limit"/></svg>
      <div class="fc-x ltr">${[0, 6, 12, 18, 23].map(x => `<span>${String(x).padStart(2, "0")}:00</span>`).join("")}</div></div>`;
  }
  const pts = it.series || [];
  if (pts.length < 2) return "";
  const proj = it.proj || null;
  const t0 = pts[0][0], tNow = pts[pts.length - 1][0];
  const t1 = proj ? Math.max(tNow + (tNow - t0) * .25, Math.min(proj[1][0], tNow + (tNow - t0) * 2.5)) : tNow;
  const vals = pts.map(p => p[1]).concat(it.limit != null ? [it.limit] : []);
  const max = Math.max(...vals) * 1.08 || 1, min = 0;
  const X = t => ((t - t0) / (t1 - t0 || 1)) * W, Y = v => H - ((v - min) / (max - min)) * H;
  const line = pts.map((p, i) => (i ? "L" : "M") + X(p[0]).toFixed(1) + " " + Y(p[1]).toFixed(1)).join(" ");
  let projSvg = "";
  if (proj) {
    const [a, b] = proj, f = Math.min(1, (t1 - a[0]) / (b[0] - a[0] || 1));
    projSvg = `<path d="M${X(a[0])} ${Y(a[1])} L${X(a[0] + (b[0] - a[0]) * f)} ${Y(a[1] + (b[1] - a[1]) * f)}" class="fc-proj"/>`;
  }
  const cls = LEVEL[it.level]?.cls || "ok";
  return `<div class="fc-chart"><svg viewBox="0 0 ${W} ${H}" preserveAspectRatio="none">
    <defs><linearGradient id="fcg${esc(it.key).replace(/\W/g, "")}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" class="fc-stop" stop-opacity=".35"/><stop offset="1" class="fc-stop" stop-opacity="0"/></linearGradient></defs>
    ${it.limit != null ? `<line x1="0" x2="${W}" y1="${Y(it.limit)}" y2="${Y(it.limit)}" class="fc-limit"/>` : ""}
    <path d="${line} L${X(tNow)} ${H} L${X(t0)} ${H} Z" fill="url(#fcg${esc(it.key).replace(/\W/g, "")})" class="fc-area ${cls}"/>
    <path d="${line}" class="fc-line ${cls}"/>${projSvg}
    <line x1="${X(tNow)}" x2="${X(tNow)}" y1="0" y2="${H}" class="fc-now"/></svg>
    <div class="fc-x ltr"><span>${fmtDay(t0)}</span><span>${L("now", "الآن")}</span>${proj ? `<span>${fmtDay(Math.min(proj[1][0], t1))}</span>` : "<span></span>"}</div></div>`;
}

function fcCard(it, compact = false) {
  const lv = LEVEL[it.level] || LEVEL.ok;
  const icn = { disk: "disk", memory: "ram", health: "disk", heat: "power", network: "svc" }[it.kind] || "chip";
  return `<section class="card glass fc ${lv.cls}">
    <div class="card-head">${icon(icn, lv.cls)}<h3>${esc(it.title)}</h3><span class="pill ${lv.cls}">${lv.label()}</span></div>
    <p class="fc-detail">${esc(it.detail)}</p>${compact ? "" : fcChart(it)}</section>`;
}

/* ---------- the forecasts page ---------- */
async function viewForecast() {
  $("#main").innerHTML = `<div class="page-head"><h2>${L("Forecasts", "التنبؤات")}</h2>
    <span class="sub">${L("What will happen at the current pace, before it happens", "ما سيحدث بالوتيرة الحالية، قبل أن يحدث")}</span>
    <span class="grow"></span><button class="btn sm" id="fcRefresh">${L("Recalculate", "أعد الحساب")}</button></div>
    <div id="fcBody"><div class="detail">${[1, 2, 3, 4].map(() => `<section class="card glass">${SK.chart()}</section>`).join("")}</div></div>`;
  $("#fcRefresh").onclick = () => renderForecast(true);
  renderForecast(false);
}
async function renderForecast(refresh) {
  const el = $("#fcBody"); if (!el) return;
  let d; try { d = await api("/api/app/forecast" + (refresh ? "?refresh=1" : "")); S.forecast = d; }
  catch (e) { el.innerHTML = `<p class="bad">${esc(friendly(e))}</p>`; return; }
  if (!$("#fcBody")) return;
  const items = d.items || [], by = k => items.filter(i => i.level === k);
  const due = [...by("crit"), ...by("warn")], info = by("info"), ok = by("ok");
  el.innerHTML = `
    <div class="fc-sum">${["crit", "warn", "info", "ok"].map(k => `<div class="strip"><span class="sub">${LEVEL[k].label()}</span><b class="${LEVEL[k].cls}">${by(k).length}</b></div>`).join("")}</div>
    ${due.length ? `<h3 class="fc-group">${L("Needs attention", "يحتاج انتباهك")}</h3><div class="detail">${due.map(i => fcCard(i)).join("")}</div>`
      : `<div class="card glass fc-clear">${icon("svc", "ok")}<div><b>${L("Nothing due within a month", "لا شيء متوقع خلال شهر")}</b><p class="sub">${L("Lezrag checks every hour and tells you a week ahead.", "لزرگ يفحص كل ساعة ويخبرك قبل أسبوع.")}</p></div></div>`}
    ${info.length ? `<h3 class="fc-group">${L("Worth knowing", "للعلم")}</h3><div class="detail">${info.map(i => fcCard(i)).join("")}</div>` : ""}
    ${ok.length ? `<h3 class="fc-group">${L("All good", "سليم")}</h3><div class="detail">${ok.map(i => fcCard(i, !i.proj)).join("")}</div>` : ""}
    <p class="sub fc-foot">${L("Updated", "حُدّث")} ${fmtTime(d.time)} · ${L("from a month of history", "من تاريخ شهر كامل")}</p>
    ${(d.errors || []).length ? `<p class="sub bad">${d.errors.map(esc).join("<br>")}</p>` : ""}`;
}

/* ---------- the storage page: disks, storages, thin pool, container disks, backups ---------- */
async function viewStorage() {
  $("#main").innerHTML = `<div class="page-head"><h2>${L("Storage", "التخزين")}</h2>
    <span class="sub">${L("Every disk and every space on the server", "كل قرص وكل مساحة في السيرفر")}</span></div>
    <div id="stBody"><div class="detail">${[1, 2, 3, 4].map(() => `<section class="card glass">${SK.list(3)}</section>`).join("")}</div></div>`;
  let o, f;
  try { [o, f] = await Promise.all([api("/api/app/storage"), api("/api/app/forecast").catch(() => ({ items: [] }))]); }
  catch (e) { $("#stBody").innerHTML = `<p class="bad">${esc(friendly(e))}</p>`; return; }
  if (!$("#stBody")) return;
  S.forecast = f;
  const fc = Object.fromEntries((f.items || []).map(i => [i.key, i]));
  const eta = key => { const i = fc[key]; if (!i) return ""; const lv = LEVEL[i.level];
    const m = i.title.match(/(full|يمتلئ|stable|مستقر).*$/);
    const short = m ? m[0] : i.title.includes(":") ? i.title.split(":").pop().trim() : i.title;
    return `<span class="pill ${lv.cls}" title="${esc(i.detail)}">${esc(short)}</span>`; };
  const diskRole = { system: "chip", backup: "lock", spare: "box" };
  const raw = o.disks.reduce((a, d) => a + d.size_gib, 0);
  const used = o.pools.filter(p => p.active).reduce((a, p) => a + p.used_gib, 0);

  const disks = o.disks.map(d => `<section class="card glass st-disk">
    <div class="card-head">${icon(diskRole[d.role] || "disk", d.state)}<h3 class="ltr">${esc(d.model)}</h3><span class="pill ${d.state}">${{ ok: L("Healthy", "سليم"), warn: L("Watch", "مراقبة"), bad: L("Failing", "يتعطل") }[d.state]}</span></div>
    <div class="stat-row">
      <div class="stat"><span class="sub">${L("Size", "السعة")}</span><b>${gb(d.size_gib)}</b></div>
      <div class="stat"><span class="sub">${L("Role", "الدور")}</span><b class="st-role">${esc(d.role_label)}</b></div>
      <div class="stat"><span class="sub">${L("Temperature", "الحرارة")}</span><b class="${d.temp_c >= 50 ? "bad" : d.temp_c >= 45 ? "warn" : ""}">${d.temp_c ?? "–"}°C</b></div></div>
    <div class="st-smart">
      <span>${L("Unreadable sectors", "قطاعات معلّقة")} <b class="${d.pending ? "warn" : "ok"}">${d.pending ?? "–"}</b></span>
      <span>${L("Replaced", "مستبدلة")} <b class="${d.reallocated ? "warn" : "ok"}">${d.reallocated ?? "–"}</b></span>
      <span>${L("Cable errors", "أخطاء الكابل")} <b class="${d.crc_errors ? "warn" : "ok"}">${d.crc_errors ?? "–"}</b></span>
      <span>${L("Powered on", "ساعات التشغيل")} <b>${d.power_on_hours != null ? (d.power_on_hours / 8766).toFixed(1) + L(" years", " سنة") : "–"}</b></span></div>
    <p class="sub ltr st-id">${esc(d.dev)} · ${esc(d.serial)} · ${esc(d.type || "")}${d.rpm ? " · " + esc(d.rpm) + " rpm" : ""}</p>
    ${d.why ? `<p class="${d.state}">${esc(d.why)}</p>` : ""}</section>`).join("");

  const pools = o.pools.map(p => `<div class="st-pool">
    <div class="st-line"><b class="ltr">${esc(p.name)}</b><span class="sub">${esc(p.type)} · ${esc((p.content || "").split(",").join(", "))}</span><span class="grow"></span>${eta("storage." + p.name)}</div>
    ${bar(p.used_pct)}<div class="st-nums sub ltr"><span>${gb(p.used_gib)} / ${gb(p.total_gib)}</span><span>${p.used_pct}%</span><span>${L("free", "فارغ")} ${gb(p.free_gib)}</span></div></div>`).join("");

  const th = o.thin;
  const thin = th ? `<section class="card glass"><div class="card-head">${icon("disk")}<h3>${L("Container pool (LVM thin)", "مخزن الحاويات (LVM thin)")} <span class="sub ltr">${esc(th.name)}</span></h3></div>
    <div class="st-pool"><div class="st-line"><span>${L("Data written", "البيانات المكتوبة")}</span><span class="grow"></span><span class="sub ltr">${gb(th.used_gib)} / ${gb(th.size_gib)}</span></div>${bar(th.used_pct)}</div>
    <div class="st-pool"><div class="st-line"><span>${L("Metadata", "بيانات الوصف")}</span><span class="grow"></span><span class="sub ltr">${th.meta_used_mib} / ${th.meta_size_mib} MiB</span>${eta("thin.meta")}</div>${bar(th.meta_pct)}</div>
    <div class="st-pool"><div class="st-line"><span>${L("Promised to containers", "الموعود للحاويات")}</span><span class="grow"></span><span class="sub ltr">${gb(th.allocated_gib)} / ${gb(th.size_gib)}</span></div>${bar(th.allocated_pct)}
      <p class="sub st-note">${L(`The containers' disks could grow to ${th.allocated_pct}% of the pool. Only what they write takes space (${th.used_pct}% now).`,
        `أقراص الحاويات يمكن أن تكبر حتى ${th.allocated_pct}% من المخزن. لا يأخذ المساحة إلا ما تكتبه فعلاً (${th.used_pct}% الآن).`)}</p></div></section>` : "";

  const cts = o.containers.map(c => `<div class="st-pool">
    <div class="st-line"><b>${esc(c.name)}</b><span class="sub">#${c.vmid}${c.running ? "" : " · " + L("stopped", "متوقفة")}</span><span class="grow"></span>${eta("ct." + c.vmid + ".disk")}</div>
    ${bar(c.used_pct)}<div class="st-nums sub ltr"><span>${gb(c.used_gib)} / ${gb(c.size_gib)}</span><span>${c.used_pct}%</span></div></div>`).join("");

  const b = o.backups;
  const bk = `<section class="card glass"><div class="card-head">${icon("lock", b.count ? "ok" : "warn")}<h3>${L("Backups", "النسخ الاحتياطية")}</h3>
      <span class="sub ltr">${b.count} · ${gb(b.total_gib)}</span></div>
    ${b.count ? "" : `<p class="warn">${L("No backups yet.", "لا توجد نسخ احتياطية بعد.")}</p>`}
    <div class="list">${b.per_ct.map(c => `<div class="row"><div class="grow"><div class="title">${esc(c.name)}</div><div class="sub">#${c.vmid}${c.storage ? " · " + esc(c.storage) : ""}</div></div>
      <span class="sub ltr">${c.size_gib != null ? gb(c.size_gib) : ""}</span><span class="pill ${c.age_h == null ? "bad" : c.age_h > 26 ? "warn" : "ok"}">${ageText(c.age_h)}</span></div>`).join("")}</div></section>`;

  $("#stBody").innerHTML = `
    <div class="fc-sum st-sum">
      <div class="strip"><span class="sub">${L("Disks", "الأقراص")}</span><b>${o.disks.length}</b></div>
      <div class="strip"><span class="sub">${L("Raw capacity", "السعة الخام")}</span><b class="ltr">${gb(raw)}</b></div>
      <div class="strip"><span class="sub">${L("In use", "مستعمل")}</span><b class="ltr">${gb(used)}</b></div>
      <div class="strip"><span class="sub">${L("Disk health", "صحة الأقراص")}</span><b class="${o.disks.some(d => d.state === "bad") ? "bad" : o.disks.some(d => d.state === "warn") ? "warn" : "ok"}">${o.disks.some(d => d.state === "bad") ? L("Failing", "عطل") : o.disks.some(d => d.state === "warn") ? L("Watch", "مراقبة") : L("Healthy", "سليمة")}</b></div></div>
    <h3 class="fc-group">${L("Physical disks", "الأقراص الفعلية")}</h3><div class="detail">${disks}</div>
    <h3 class="fc-group">${L("Spaces", "المساحات")}</h3>
    <div class="detail"><section class="card glass"><div class="card-head">${icon("disk")}<h3>${L("Proxmox storages", "مخازن Proxmox")}</h3></div>${pools}</section>${thin}
      <section class="card glass"><div class="card-head">${icon("box")}<h3>${L("Each container's disk", "قرص كل حاوية")}</h3></div>${cts}</section>${bk}</div>`;
}

/* ---------- the time machine: drag back through the last day or week, in the drawing itself ---------- */
const TM_RANGES = [[1, L("1 h", "ساعة")], [6, L("6 h", "6 س")], [24, L("24 h", "24 س")], [168, L("7 days", "7 أيام")]];
const EV_CLS = k => /resolved/.test(k) ? "ok" : /alert|fail|reboot/.test(k) ? "bad" : "warn";

function tmMount() {
  const stage = $(".dash-stage"); if (!stage || $("#tm")) return;
  stage.insertAdjacentHTML("beforeend", `<div class="tm" id="tm">
    <button class="tm-open" id="tmOpen">${icon("clock")}<span>${L("Time machine", "آلة الزمن")}</span></button>
    <div class="tm-bar glass hidden" id="tmBar">
      <div class="tm-top"><span class="tm-when" id="tmWhen">…</span><span class="grow"></span>
        <div class="chips">${TM_RANGES.map(([h, l]) => `<button class="chip ${h === 24 ? "on" : ""}" data-tmh="${h}">${l}</button>`).join("")}</div>
        <button class="btn sm" id="tmPlay">▶</button><button class="btn sm primary" id="tmLive">${L("Back to live", "عودة للحاضر")}</button></div>
      <div class="tm-wheel" id="tmWheelBox" tabindex="0"><canvas id="tmWheel"></canvas><b class="tm-at" id="tmAt"></b>
        <span class="tm-end l">${L("◀ earlier", "◀ أقدم")}</span><span class="tm-end r">${L("later ▶", "أحدث ▶")}</span></div>
      <div class="tm-info" id="tmInfo"></div></div></div>`);
  $("#tmOpen").onclick = () => tmStart(24);
  $("#tmLive").onclick = tmExit;
  $("#tmPlay").onclick = tmPlay;
  $$("[data-tmh]").forEach(b => b.onclick = () => tmStart(+b.dataset.tmh));
  tmWheelInit();
}

async function tmStart(hours) {
  if (S.focus) homeUnfocus();
  S.tm = { on: true, hours, i: 0, data: null };
  $("#tmOpen").classList.add("hidden"); $("#tmBar").classList.remove("hidden");
  $("#home").classList.add("tm-on");
  $$("[data-tmh]").forEach(b => b.classList.toggle("on", +b.dataset.tmh === hours));
  $("#tmWhen").textContent = L("Loading the past…", "أحمّل الماضي…"); $("#tmInfo").innerHTML = "";
  let d; try { d = await api("/api/app/timeline?hours=" + hours); } catch (e) { $("#tmWhen").textContent = friendly(e); return; }
  if (!S.tm || !S.tm.on || S.tm.hours !== hours) return;
  S.tm.data = d;
  const n = d.frames.length;
  S.tm.pos = Math.max(0, n - 1);
  tmApply(n - 1);
}

function tmAlertsAt(d, t) {
  const act = { ...(d.initial || {}) };
  for (const e of d.events) { if (e.t > t) break; if (!e.key) continue; if (e.kind === "alert") act[e.key] = e.msg; else if (e.kind === "resolved") delete act[e.key]; }
  return act;
}

function tmApply(i) {
  const d = S.tm && S.tm.data; if (!d || !d.frames.length) return;
  i = Math.max(0, Math.min(d.frames.length - 1, i)); S.tm.i = i;
  const f = d.frames[i], act = tmAlertsAt(d, f.t);
  if (!S.tm.drag && !S.tm.spin) S.tm.pos = i;
  tmDraw();
  const cts = sceneCts().map(c => {
    const v = f.ct[String(c.vmid)]; if (!v) return c;
    const run = !!v[0], a = Object.entries(act).find(([k]) => k.startsWith("ct." + c.vmid + "."));
    return { ...c, running: run, ramPct: Math.round(v[2] || 0), diskPct: Math.round(v[3] || 0), problem: !run ? L("Stopped", "متوقفة") : a ? a[1] : null };
  });
  const hw = f.w != null ? { watts: f.w, cpuC: f.cc || 0, profile: f.prof || "balanced" } : null;
  const net = S.net ? { ...(S.scene.data.net || {}), down: fmtBytes(f.ni || 0), up: fmtBytes(f.no || 0) } : null;
  S.scene.setData({ cts, hw, net, hostAlert: Object.keys(act).some(k => /^(node|pve)/.test(k)) });
  // the figures on top, as they were
  const kp = (ic, label, value, unit, pct) => `<span class="kpi-ic">${icon(ic)}</span><div><span class="sub">${label}</span><b>${value ?? "–"}<small>${unit}</small></b>
    ${pct != null ? `<div class="kpi-bar ${pctClass(pct)}"><span style="width:${Math.min(100, pct)}%"></span></div>` : ""}</div>`;
  const vals = [kp("cpu", L("Processor", "المعالج"), f.cpu, "%", f.cpu), kp("ram", L("Memory", "الذاكرة"), f.ram, "%", f.ram),
    kp("disk", L("Disk", "القرص"), f.disk, "%", f.disk), kp("power", L("Power", "الاستهلاك"), f.w != null ? f.w.toFixed(1) : "–", " W", null)];
  $$("#kpis .kpi").forEach((el, k) => { el.innerHTML = vals[k]; });
  const ago = (Date.now() / 1000 - f.t) / 3600;
  $("#tmWhen").innerHTML = `<b>${fmtTime(f.t)}</b> <span class="sub">· ${ago < 0.02 ? L("now", "الآن") : ago < 1 ? L(`${Math.round(ago * 60)} min ago`, `قبل ${Math.round(ago * 60)} د`) : ago < 48 ? L(`${ago.toFixed(1)} h ago`, `قبل ${ago.toFixed(1)} س`) : L(`${(ago / 24).toFixed(1)} days ago`, `قبل ${(ago / 24).toFixed(1)} يوم`)}</span>`;
  const near = d.events.filter(e => Math.abs(e.t - f.t) <= Math.max(d.step || 60, 300) * 2);
  const alerts = Object.values(act);
  $("#tmInfo").innerHTML = `
    <span class="tm-fig">${icon("power")} ${f.cc != null ? Math.round(f.cc) + "°C" : "–"} · ${esc(f.prof || "")}</span>
    ${f.wan != null ? `<span class="tm-fig ${f.wan >= 5 ? "bad" : f.wan >= 1 ? "warn" : ""}">🌐 ${L("loss", "فقد")} ${f.wan}%</span>` : ""}
    ${alerts.length ? alerts.map(a => `<span class="pill bad">${esc(a.slice(0, 60))}</span>`).join("") : `<span class="pill ok">${L("No alerts then", "لا تنبيهات حينها")}</span>`}
    ${near.map(e => `<span class="pill ${EV_CLS(e.kind)}">${fmtClock(e.t)} · ${esc(e.msg.slice(0, 50))}</span>`).join("")}`;
}

function tmPlay() {
  if (!S.tm || !S.tm.data) return;
  const b = $("#tmPlay");
  if (S.tm.timer) { clearInterval(S.tm.timer); S.tm.timer = null; b.textContent = "▶"; return; }
  const n = S.tm.data.frames.length, step = Math.max(1, Math.round(n / 360));
  if (S.tm.i >= n - 1) tmApply(0);
  b.textContent = "❚❚";
  S.tm.timer = setInterval(() => {
    if (!S.tm || !S.tm.on) return;
    if (S.tm.i >= n - 1) { clearInterval(S.tm.timer); S.tm.timer = null; b.textContent = "▶"; return; }
    tmApply(S.tm.i + step);
  }, 55);
}

/* The scroll wheel: ticks on an arc turning under a fixed needle. Drag it (it keeps turning when flung and settles
   on a tick), or use the mouse wheel or the arrow keys. Tick colour = how busy the CPU was (calm blue → amber → red),
   long white ticks = round hours (days on 7 days), a dot over a tick = something happened then. */
const TM_SCALE = { 1: [1, 600], 6: [5, 3600], 24: [15, 10800], 168: [4, 86400] };   // frames per tick, seconds between long ticks
const TM_GAP = 10, TM_DROP = 66;            // px between ticks; how far the arc's ends fall below its top
function tmGeom(w) {
  const r = Math.max(180, Math.min(420, w * 0.6));
  return { r, step: TM_GAP / r, max: Math.min(Math.acos(1 - TM_DROP / r), Math.asin(Math.min(1, (w / 2 - 12) / r))) };
}
const tmScale = () => TM_SCALE[S.tm.hours] || TM_SCALE[24];
function tmLoadColor(cpu) {
  if (cpu >= 70) return [240, 98, 95];
  const k = Math.max(0, Math.min(1, cpu / 40)), a = [142, 155, 255], b = [232, 194, 74];
  return a.map((x, i) => Math.round(x + (b[i] - x) * k));
}
function tmPxPerTick() { return TM_GAP; }
function tmSetPos(p) {
  const d = S.tm && S.tm.data; if (!d) return;
  S.tm.pos = Math.max(0, Math.min(d.frames.length - 1, p));
  const i = Math.round(S.tm.pos), tick = Math.round(S.tm.pos / tmScale()[0]);
  if (tick !== S.tm.lastTick && navigator.vibrate && (S.tm.drag || S.tm.spin)) navigator.vibrate(4);
  S.tm.lastTick = tick;
  if (i !== S.tm.i) tmApply(i); else tmDraw();
}
function tmSettle(v) {                      // v: frames per ms when released
  const d = S.tm.data, per = tmScale()[0];
  cancelAnimationFrame(S.tm.spin); S.tm.spin = 0;
  let last = performance.now();
  const glide = now => {
    if (!S.tm || !S.tm.data) return;
    const dt = Math.min(40, now - last); last = now;
    if (Math.abs(v) > 0.0015) { v *= Math.pow(0.94, dt / 16); tmSetPos(S.tm.pos + v * dt); S.tm.spin = requestAnimationFrame(glide); return; }
    const target = Math.max(0, Math.min(d.frames.length - 1, Math.round(S.tm.pos / per) * per)), diff = target - S.tm.pos;
    if (Math.abs(diff) < 0.05) { S.tm.spin = 0; tmSetPos(target); return; }
    tmSetPos(S.tm.pos + diff * Math.min(1, dt / 90)); S.tm.spin = requestAnimationFrame(glide);
  };
  S.tm.spin = requestAnimationFrame(glide);
}
function tmWheelInit() {
  const box = $("#tmWheelBox"), cv = $("#tmWheel"); if (!box) return;
  let lastX = 0, lastT = 0, v = 0;
  const stopPlay = () => { if (S.tm && S.tm.timer) tmPlay(); };
  cv.onpointerdown = e => {
    if (!S.tm || !S.tm.data) return;
    stopPlay(); cancelAnimationFrame(S.tm.spin); S.tm.spin = 0;
    S.tm.drag = true; lastX = e.clientX; lastT = performance.now(); v = 0; cv.setPointerCapture(e.pointerId); box.focus();
  };
  cv.onpointermove = e => {
    if (!S.tm || !S.tm.drag) return;
    const now = performance.now(), dx = e.clientX - lastX, df = -dx / tmPxPerTick(cv.clientWidth) * tmScale()[0];
    v = 0.7 * v + 0.3 * (df / Math.max(1, now - lastT)); lastX = e.clientX; lastT = now;
    tmSetPos(S.tm.pos + df);
  };
  cv.onpointerup = cv.onpointercancel = () => {
    if (!S.tm || !S.tm.drag) return;
    const cap = tmScale()[0] * 0.15;           // at most ~40 ticks of glide
    S.tm.drag = false; tmSettle(performance.now() - lastT > 80 ? 0 : Math.max(-cap, Math.min(cap, v)));
  };
  box.onwheel = e => {
    if (!S.tm || !S.tm.data) return; e.preventDefault(); stopPlay();
    const delta = Math.abs(e.deltaX) > Math.abs(e.deltaY) ? e.deltaX : e.deltaY;
    tmSetPos(S.tm.pos + delta / tmPxPerTick(cv.clientWidth) * tmScale()[0] * 0.6);
    clearTimeout(S.tm.wheelT); S.tm.wheelT = setTimeout(() => S.tm && tmSettle(0), 140);
  };
  box.onkeydown = e => {
    if (!S.tm || !S.tm.data || !/Arrow(Left|Right)/.test(e.key)) return;
    e.preventDefault(); stopPlay();
    const per = tmScale()[0], dir = e.key === "ArrowRight" ? 1 : -1;
    tmSetPos((Math.round(S.tm.pos / per) + dir) * per);
  };
  new ResizeObserver(() => tmDraw()).observe(box);
}
function tmDraw() {
  const cv = $("#tmWheel"), d = S.tm && S.tm.data; if (!cv || !d || !d.frames.length) return;
  const dpr = devicePixelRatio || 1, w = cv.clientWidth, h = cv.clientHeight;
  if (cv.width !== Math.round(w * dpr) || cv.height !== Math.round(h * dpr)) { cv.width = Math.round(w * dpr); cv.height = Math.round(h * dpr); }
  const g = cv.getContext("2d"); g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, w, h);
  const [per, majorS] = tmScale(), fr = d.frames, n = fr.length, ev = d.events;
  const { r, step, max } = tmGeom(w), apex = 40, cx = w / 2, cy = apex + r, centre = S.tm.pos / per, span = Math.ceil(max / step) + 1;
  const tz = -new Date().getTimezoneOffset() * 60;
  g.lineCap = "round";
  for (let j = Math.floor(centre - span); j <= Math.ceil(centre + span); j++) {
    const fi = j * per; if (fi < 0 || fi > n - 1) continue;
    const th = (j - centre) * step; if (Math.abs(th) > max) continue;
    const sin = Math.sin(th), cos = Math.cos(th);
    const t = fr[fi].t, prev = fi - per >= 0 ? fr[fi - per].t : t - per * 60;
    const major = Math.floor((t + tz) / majorS) !== Math.floor((prev + tz) / majorS);
    const len = major ? 22 : 13, fade = 1 - Math.pow(Math.abs(th) / max, 2) * 0.9;
    const c = major ? [255, 255, 255] : tmLoadColor(fr[fi].cpu || 0);
    g.strokeStyle = `rgba(${c.join(",")},${(fade * (major ? 0.9 : 0.75)).toFixed(3)})`; g.lineWidth = major ? 2.6 : 2;
    g.beginPath(); g.moveTo(cx + r * sin, cy - r * cos); g.lineTo(cx + (r - len) * sin, cy - (r - len) * cos); g.stroke();
    const tEnd = fi + per <= n - 1 ? fr[fi + per].t : t + per * 60;
    const e = ev.filter(x => x.t >= t && x.t < tEnd).pop();
    if (e) {
      const k = EV_CLS(e.kind), col = k === "bad" ? "240,98,95" : k === "ok" ? "34,224,191" : "232,194,74", rr = r + 7;
      g.fillStyle = `rgba(${col},${fade.toFixed(3)})`; g.beginPath(); g.arc(cx + rr * sin, cy - rr * cos, 3, 0, 7); g.fill();
    }
  }
  // the needle
  g.strokeStyle = "rgba(34,224,191,.22)"; g.lineWidth = 9; g.beginPath(); g.moveTo(cx, apex - 14); g.lineTo(cx, apex + 30); g.stroke();
  g.strokeStyle = "#fff"; g.lineWidth = 3; g.beginPath(); g.moveTo(cx, apex - 14); g.lineTo(cx, apex + 30); g.stroke();
  const f = fr[Math.max(0, Math.min(n - 1, Math.round(S.tm.pos)))];
  const at = $("#tmAt"); if (at) at.textContent = S.tm.hours >= 168 ? fmtTime(f.t) : fmtClock(f.t);
}

function tmExit() {
  if (!S.tm) return;
  clearInterval(S.tm.timer); cancelAnimationFrame(S.tm.spin); S.tm = null;
  $("#tmBar")?.classList.add("hidden"); $("#tmOpen")?.classList.remove("hidden"); $("#home")?.classList.remove("tm-on");
  sceneData(); renderDash();
}
