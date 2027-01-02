"use strict";

// Keep journal data, search and credentials in memory only.
(() => {
const $ = id => document.getElementById(id);
const svgNS = "http://www.w3.org/2000/svg";
const systemTheme = matchMedia("(prefers-color-scheme: dark)");
let lang = navigator.language.toLowerCase().startsWith("ru") ? "ru" : "en";
let token = "", tag = "", snapshot, activeID, request, offline = false, limit = 30;
let sessions = [], activeLevels = [], opened = new Set();
const labels = {
  welcome: ["Your journal", "Ваш журнал"],
  intro: ["View your current session and history from your Tabletka server.", "Текущий сеанс и история записей с вашего сервера Tabletka."],
  insecure: ["This page uses HTTP. Your token and journal will travel unencrypted. Use HTTPS or a trusted private network.", "Здесь используется HTTP. Токен и журнал передаются без шифрования. Используйте HTTPS или доверенную частную сеть."],
  token: ["Access token", "Токен доступа"],
  show: ["Show token", "Показать токен"], hide: ["Hide token", "Скрыть токен"],
  enter: ["Open journal", "Открыть журнал"],
  privacy: ["Read-only · Reloading signs you out.", "Только просмотр · Обновление страницы завершит сеанс."],
  refresh: ["Refresh", "Обновить"], theme: ["Switch theme", "Сменить тему"], signout: ["Sign out", "Выйти"],
  denied: ["This token wasn’t accepted. Check it and try again.", "Токен не принят. Проверьте его и попробуйте снова."],
  failed: ["Couldn’t reach your Tabletka server. Try again.", "Не удалось подключиться к серверу Tabletka. Повторите попытку."],
  offline: ["Offline · Showing the last update", "Нет связи · Показано последнее обновление"],
  updated: ["Last sync", "Синхронизация"], waiting: ["Waiting for your first sync", "Ожидание первой синхронизации"],
  history: ["Sessions", "Сеансы"], active: ["Active now", "Сейчас действуют"], live: ["Current", "Текущий"],
  search: ["Search history", "Поиск по журналу"], more: ["Show more", "Показать ещё"],
  none: ["No active estimates", "Нет активных расчётов"],
  noneHint: ["New sessions appear here when you sync Tabletka.", "Новые сеансы появятся здесь после синхронизации Tabletka."],
  empty: ["Open Settings → Journal sync in Tabletka to connect a device.", "Чтобы подключить устройство, откройте «Настройки → Синхронизация журнала» в Tabletka."],
  noResults: ["No sessions match this search.", "По этому запросу ничего не найдено."],
  jump: ["View session", "Открыть сеанс"], graph: ["Estimated effect", "Оценка эффекта"],
  ofPeak: ["% of peak","% от пика"], intensity: ["Intensity", "Интенсивность"],
  worked: ["Effect", "Эффект"], less: ["Less", "Слабее"], right: ["About right", "В самый раз"], moreEffect: ["More", "Сильнее"],
  body: ["Estimated amount in body", "Оценка количества в организме"],
  estimate: ["Estimates at", "Оценка на"], amount: ["Amount only", "Только количество"],
  notice: ["Not medical advice. Levels and timings are estimates from the last device sync.", "Не медицинская рекомендация. Количество и время — оценки при последней синхронизации."],
  disclaimer: ["Not medical advice", "Не медицинская рекомендация"],
  unknown: ["Unknown amount", "Количество неизвестно"], note: ["Note", "Заметка"], checkIn: ["Check-in", "Самочувствие"], summary: ["Summary", "Итог"],
  mood: ["Mood", "Настроение"], energy: ["Energy", "Энергия"], social: ["Social", "Общительность"], heart_rate: ["Heart rate", "Пульс"],
  ONSET: ["Onset","Начало"], COME_UP: ["Come-up","Нарастание"], PEAK: ["Peak","Пик"], OFFSET: ["Offset","Спад"], AFTERGLOW: ["Aftereffects","Постэффекты"],
  oral: ["Oral","Внутрь"], sublingual: ["Sublingual","Под язык"], buccal: ["Buccal","За щёку"],
  insufflation: ["Insufflation","Интраназально"], inhalation: ["Inhalation","Ингаляция"], intravenous: ["Intravenous","Внутривенно"],
  intramuscular: ["Intramuscular","Внутримышечно"], subcutaneous: ["Subcutaneous","Подкожно"], transdermal: ["Transdermal","Трансдермально"],
  topical: ["Topical","Наружно"], rectal: ["Rectal","Ректально"], other: ["Other","Другое"]
};
const t = key => Object.hasOwn(labels, key) ? labels[key][Number(lang === "ru")] : key;
const date = (time, options) => new Intl.DateTimeFormat(lang, options).format(time);
const clock = time => date(time, {hour:"2-digit", minute:"2-digit", hourCycle:"h23"});
const day = time => date(time, {weekday:"short", day:"numeric", month:"short", year:"numeric"});
const stamp = time => date(time, {day:"numeric", month:"short", year:"numeric", hour:"2-digit", minute:"2-digit", hourCycle:"h23"});
function quantity(amount, unit) {
  const n = Math.abs(amount);
  const maximumFractionDigits = n >= 10 ? 1 : n >= 1 ? 2 : n >= .01 ? 3 : 4;
  return new Intl.NumberFormat(lang, {maximumFractionDigits}).format(amount) + " " + unit;
}
function localDay(time) {
  const d = new Date(time);
  return Date.UTC(d.getFullYear(),d.getMonth(),d.getDate()) / 86400000;
}
function element(tag, cls, text) {
  const el = document.createElement(tag);
  if (cls) el.className = cls;
  if (text != null) el.textContent = text;
  return el;
}
function svg(tag, attrs) {
  const el = document.createElementNS(svgNS, tag);
  for (const [name,value] of Object.entries(attrs)) el.setAttribute(name, value);
  return el;
}
function icon(id) {
  const el = svg("svg", {"class":"icon", "aria-hidden":"true"});
  el.append(svg("use",{href:"#"+id}));
  return el;
}
function buttonLabel(el, label) {
  el.setAttribute("aria-label", label);
  el.title = label;
}
function translate() {
  document.documentElement.lang = lang;
  document.querySelectorAll("[data-t]").forEach(el => el.textContent = t(el.dataset.t));
  document.querySelectorAll("[data-label]").forEach(el => buttonLabel(el, t(el.dataset.label)));
  $("language").textContent = lang === "ru" ? "EN" : "RU";
  buttonLabel($("language"), lang === "ru" ? "English" : "Русский");
  $("searchBox").placeholder = t("search");
  $("history").setAttribute("aria-label", t("history"));
  if (snapshot) render();
}
function theme() {
  const dark = document.documentElement.dataset.mode ? document.documentElement.dataset.mode === "dark" : systemTheme.matches;
  $("theme").replaceChildren(icon(dark ? "sun" : "moon"));
  return dark;
}
$("theme").onclick = () => { document.documentElement.dataset.mode = theme() ? "light" : "dark"; theme(); };
systemTheme.addEventListener("change", theme);
$("language").onclick = () => { lang = lang === "en" ? "ru" : "en"; translate(); };

function reveal(visible) {
  $("token").type = visible ? "text" : "password";
  $("reveal").dataset.label = visible ? "hide" : "show";
  buttonLabel($("reveal"),t($("reveal").dataset.label));
  $("reveal").setAttribute("aria-pressed", String(visible));
}
$("reveal").onclick = () => reveal($("token").type === "password");
function signOut() {
  request?.abort();
  request = null;
  token = tag = $("searchBox").value = $("token").value = "";
  snapshot = activeID = null;
  sessions = []; activeLevels = []; opened.clear(); limit = 30;
  offline = false;
  for (const id of ["active","history","status"]) $(id).replaceChildren();
  for (const id of ["journal","reload","signout","loginError"]) $(id).hidden = true;
  $("gate").hidden = $("enter").disabled = false;
  reveal(false);
}
function loginError(key) {
  const error = $("loginError");
  error.dataset.t = key;
  error.textContent = t(key);
  error.hidden = false;
}
function status() {
  if (!snapshot) return;
  const label = snapshot.updated ? t("updated") + " · " + stamp(snapshot.updated) : t("waiting");
  $("status").textContent = offline ? t("offline") + " · " + label : label;
  $("status").parentElement.classList.toggle("stale", offline);
}
async function refresh() {
  if (request || !token) return;
  const pending = request = new AbortController();
  const timer = setTimeout(() => pending.abort(), 20000);
  $("reload").disabled = $("enter").disabled = true;
  const headers = {Authorization:"Bearer " + token};
  if (tag) headers["If-None-Match"] = tag;
  try {
    const result = await fetch("./v1/dashboard", {
      signal:pending.signal, headers, redirect:"error", cache:"no-store", credentials:"omit"
    });
    if (request !== pending) return;
    if (result.status === 401 || result.status === 403) {
      signOut(); loginError("denied"); $("token").focus(); return;
    }
    if (result.status === 304) {
      offline = false;
      status();
      updateClock();
      return;
    }
    if (!result.ok) throw new Error();
    const data = await result.json();
    if (request !== pending) return;
    const next = groupRecords(data);
    snapshot = data;
    sessions = next;
    offline = false;
    render();
    tag = result.headers.get("ETag") || "";
    $("gate").hidden = true;
    for (const id of ["journal","reload","signout"]) $(id).hidden = false;
  } catch {
    if (request !== pending) return;
    if ($("journal").hidden) { signOut(); loginError("failed"); }
    else { offline = true; status(); updateClock(); }
  } finally {
    clearTimeout(timer);
    if (request === pending) {
      request = null;
      $("reload").disabled = $("enter").disabled = false;
    }
  }
}
$("insecure").hidden = window.isSecureContext || location.protocol === "https:";
$("login").onsubmit = event => {
  event.preventDefault();
  token = $("token").value.trim();
  if (!token) return loginError("denied");
  $("loginError").hidden = true;
  $("token").value = "";
  reveal(false);
  refresh();
};
$("signout").onclick = () => { signOut(); $("token").focus(); };
$("reload").onclick = refresh;
addEventListener("pagehide", signOut);
document.addEventListener("visibilitychange", () => { if (!document.hidden) refresh(); });
setInterval(() => { if (!document.hidden) refresh(); }, 20000);

function groupRecords(data) {
  if (data.protocol !== 1) throw new Error();
  const doses = new Map(), meta = new Map(), notes = new Map();
  for (const {kind, id, value} of data.records) {
    if (kind === "dose") doses.set(id, {...value, id});
    if (kind === "session") meta.set(id, value);
    if (kind === "note") {
      const list = notes.get(value.session_id) || [];
      list.push(value);
      notes.set(value.session_id, list);
    }
  }
  return data.groups.map(group => {
    const entries = group.doses.map(id => doses.get(id)).sort((a,b) => a.timestamp_ms - b.timestamp_ms);
    const info = meta.get(group.id);
    const observations = notes.get(group.id) || [];
    if (info?.note && !observations.some(n => n.text === info.note)) observations.push({text:info.note,kind:"summary"});
    const substances = [...new Set(entries.map(d => d.substance))].join(" · ");
    const title = info?.title || substances;
    const text = [title,substances,...entries.flatMap(d => [d.product_name,d.display_name_snapshot,d.notes,d.tags_csv]),...observations.map(n => n.text)];
    return {id:group.id,entries,observations,substances,title,start:entries[0].timestamp_ms,search:text.join(" ").toLowerCase()};
  }).sort((a,b) => b.start - a.start);
}

function activeAt(now) {
  const levels = (snapshot.live.levels || []).filter(level => level.until > now);
  const doses = new Set(levels.map(l => l.dose));
  // A manually combined session can start earlier yet contain the latest active dose.
  let current, latest = -Infinity;
  for (const session of sessions) {
    for (const dose of session.entries) {
      if (!doses.has(dose.id)) continue;
      if (dose.timestamp_ms > latest || (dose.timestamp_ms === latest && session.id === snapshot.live.session)) {
        latest = dose.timestamp_ms;
        current = session;
      }
    }
  }
  return {levels, current};
}
function timeLabel(time, from) {
  const days = localDay(time) - localDay(from);
  return clock(time) + (days > 0 ? " +" + days : "");
}

// Interpolate the very same normalized samples that form the visible curve.
function reading(line, time) {
  const points = line.points;
  let i = points.findIndex(p => p[0] >= time);
  if (i < 0) i = points.length - 1;
  const [end, b] = points[i], [start, a] = points[Math.max(0,i-1)];
  const value = (start === end ? b : a + (b-a)*(time-start)/(end-start)) / 1000;
  if (line.unit && Number.isFinite(line.peak)) return quantity(line.peak * value, line.unit);
  return Math.round(value * 100) + t("ofPeak");
}

function chartPanel(chart, now) {
  const panel = element("div","chart");
  const top = element("div","between"), readout = element("output");
  top.append(element("b","",t(chart.mode === "body" ? "body" : "graph")), readout);
  const plot = svg("svg",{viewBox:"0 0 560 160",preserveAspectRatio:"none","class":"plot",role:"slider",tabindex:0,"aria-valuemin":0,"aria-valuemax":100});
  plot.setAttribute("aria-label", top.textContent + ", " + stamp(chart.from) + " – " + stamp(chart.to));
  const duration = chart.to - chart.from;
  const x = time => Math.min(560,Math.max(0,560*(time-chart.from)/duration));
  for (const y of [12,60,108,156]) plot.append(svg("line",{x1:0,x2:560,y1:y,y2:y,"class":"grid"}));
  const legend = element("div","legend"), outputs = [];
  chart.lines.forEach((line,i) => {
    const {name,points} = line;
    const color = "c"+i%6;
    const path = points.map(([time,value]) => x(time).toFixed(2)+","+(156-value*.144).toFixed(2)).join(" ");
    if (!path) return;
    plot.append(svg("polyline",{points:path,"class":"curve "+color}));
    const label = element("span"), value = element("strong");
    label.append(element("i","dot "+color),document.createTextNode(name),value);
    legend.append(label);
    outputs.push({line,value});
  });
  const cursor = svg("line",{y1:2,y2:160,"class":"cursor"});
  plot.append(cursor);
  let time;
  function position(target) {
    time = Math.min(chart.to,Math.max(chart.from,target));
    const pos = x(time);
    cursor.setAttribute("x1",pos);
    cursor.setAttribute("x2",pos);
    readout.textContent = timeLabel(time,chart.from);
    readout.title = stamp(time);
    const summary = outputs.map(({line,value}) => {
      value.textContent = reading(line,time);
      return line.name + " " + value.textContent;
    });
    plot.setAttribute("aria-valuenow",Math.round(pos*100/560));
    plot.setAttribute("aria-valuetext",[readout.title,...summary].join(", "));
  }
  position(now);
  const follow = event => {
    const rect = plot.getBoundingClientRect();
    const fraction = Math.max(0,Math.min(1,(event.clientX-rect.left)/rect.width));
    position(chart.from + duration*fraction);
  };
  plot.onpointerdown = event => {
    if (event.pointerType === "touch") plot.setPointerCapture(event.pointerId);
    follow(event);
  };
  plot.onpointermove = follow;
  plot.onpointerleave = event => { if (event.pointerType === "mouse") position(Date.now()); };
  plot.onblur = plot.onpointercancel = () => position(Date.now());
  plot.onkeydown = event => {
    const step = Math.min(300000,duration / 20);
    const targets = {Home:chart.from, End:chart.to, Escape:Date.now(),
      ArrowLeft:time-step, ArrowDown:time-step, ArrowRight:time+step, ArrowUp:time+step};
    if (!Object.hasOwn(targets,event.key)) return;
    event.preventDefault();
    position(targets[event.key]);
  };
  const axis = element("div","axis");
  for (const part of [0,.5,1]) {
    const time = chart.from + part*duration;
    const label = element("span","",timeLabel(time,chart.from));
    label.title = stamp(time);
    axis.append(label);
  }
  panel.append(top,plot,axis,legend);
  return panel;
}

function renderActive() {
  const hero = $("active"), info = element("div"), title = element("h1");
  const now = Date.now(), live = snapshot.live;
  const {levels,current} = activeAt(now);
  activeID = current?.id;
  activeLevels = levels;
  title.id = "activeTitle";
  title.append(icon("pulse"),document.createTextNode(t(current ? "active" : "none")));
  info.append(title);
  hero.replaceChildren(info);
  hero.classList.add("single");
  if (!current) {
    info.append(element("p","meta",t(sessions.length ? "noneHint" : "empty")));
    return;
  }
  info.append(element("p","meta",t("estimate")+" "+stamp(live.asOf)));
  const list = element("div","levels");
  for (const level of levels) {
    const phase = level.phases.find(p => p.start <= now && p.end > now);
    const row = element("div","level");
    const color = live.chart?.lines.findIndex(l => l.name === level.name) ?? -1;
    row.append(
      element("i","dot c"+(color < 0 ? 5 : color%6)),
      element("b","",level.name),
      element("span","amount","~"+quantity(level.remaining,level.unit)),
      element("small","",phase ? t(phase.phase) + " · " + clock(phase.start) + " – " + clock(phase.end) : t("amount"))
    );
    list.append(row);
  }
  const jump = element("button","jump",t("jump"));
  jump.append(icon("down"));
  jump.onclick = () => {
    $("searchBox").value = "";
    limit = Math.max(limit, sessions.indexOf(current)+1);
    opened.add(current.id);
    renderHistory();
    const card = $("history").querySelector("details.current");
    card?.querySelector("summary").focus({preventScroll:true});
    card?.scrollIntoView({block:"start"});
  };
  info.append(list,jump,element("p","meta",t("disclaimer")));
  if (live.session === current.id && live.chart?.lines?.length && live.chart.to > live.chart.from) {
    hero.classList.remove("single");
    hero.append(chartPanel(live.chart,now));
  }
}

function entryRow(item, start) {
  const row = element("div","row");
  const time = element("span","time",item.timestamp_ms != null ? timeLabel(item.timestamp_ms,start) : "—");
  if (item.timestamp_ms != null) time.title = stamp(item.timestamp_ms);
  if (item.end_time_ms > item.timestamp_ms) time.append(" – " + timeLabel(item.end_time_ms,start));
  const text = element("div");
  row.append(time,text);
  if (item.substance != null) {
    text.append(element("b","",item.substance));
    const fields = [item.product_name || item.display_name_snapshot, t(item.route),item.salt_form,item.release_form,item.tags_csv];
    text.append(element("small","",fields.filter(x => x && x !== item.substance).join(" · ")));
    if (item.notes) text.append(element("p","memo",item.notes));
    const amount = item.is_unknown_dose ? t("unknown") : (item.is_approximate ? "~" : "") + new Intl.NumberFormat(lang,{maximumSignificantDigits:15}).format(item.amount) + " " + item.unit;
    row.append(element("span","amount",amount));
  } else {
    const label = element("b");
    label.append(icon("note"),document.createTextNode(t(["summary","checkIn"].includes(item.kind) ? item.kind : "note")));
    text.append(label);
    if (item.text) text.append(element("p","memo",item.text));
    const ratings = ["mood","energy","social","heart_rate"].filter(field => item[field] != null)
      .map(field => t(field) + " " + item[field]);
    if (item.shulgin != null) ratings.push(t("intensity") + " " + (["±","+","++","+++","++++"][item.shulgin] ?? item.shulgin));
    if (item.worked != null && Math.abs(item.worked) <= 1) ratings.push(t("worked") + " · " + t(["less","right","moreEffect"][item.worked+1]));
    if (ratings.length) text.append(element("small","",ratings.join(" · ")));
  }
  return row;
}

function sessionRow(s) {
  const current = s.id === activeID;
  const card = element("details",current ? "current" : "");
  const head = element("summary"), title = element("div","entry-title");
  const count = s.entries.length;
  const suffix = lang === "ru" ? ["доза","дозы","доз"][["one","few","many"].indexOf(new Intl.PluralRules(lang).select(count))] : count===1 ? "dose" : "doses";
  const detail = [s.substances !== s.title ? s.substances : null, count+" "+suffix].filter(Boolean).join(" · ");
  title.append(element("b","",s.title),element("small","",detail));
  head.append(element("span","time",clock(s.start)),title);
  if (current) head.append(element("span","badge",t("live")));
  head.append(icon("down"));
  card.append(head);
  function expand() {
    if (card.childElementCount > 1) return;
    const body = element("div","entry-body");
    const items = [...s.entries,...s.observations].sort((a,b) => (a.timestamp_ms ?? Infinity) - (b.timestamp_ms ?? Infinity));
    for (const item of items) body.append(entryRow(item,s.start));
    card.append(body);
  }
  if (opened.has(s.id)) { expand(); card.open = true; }
  card.ontoggle = () => {
    if (!card.isConnected) return;
    if (card.open) { opened.add(s.id); expand(); }
    else opened.delete(s.id);
  };
  return card;
}
function renderHistory() {
  const history = $("history"), q = $("searchBox").value.trim().toLowerCase();
  const matches = q ? sessions.filter(s => s.search.includes(q)) : sessions;
  const fragment = document.createDocumentFragment();
  let previous;
  for (const s of matches.slice(0,limit)) {
    const d = day(s.start);
    if (d !== previous) fragment.append(element("h3","",d));
    previous = d;
    fragment.append(sessionRow(s));
  }
  if (!matches.length) fragment.append(element("p","empty",t(q ? "noResults" : "empty")));
  $("more").hidden = matches.length <= limit;
  history.replaceChildren(fragment);
}
function render() {
  status();
  renderActive();
  renderHistory();
}
function updateClock() {
  const was = activeID;
  if (!activeLevels.length || document.activeElement?.classList.contains("plot")) return;
  renderActive();
  if (was !== activeID) renderHistory();
}
$("searchBox").oninput = () => { limit = 30; renderHistory(); };
$("more").onclick = () => { limit += 30; renderHistory(); };
theme();
translate();
})();
