// ASI Install Calendar — background mirror: Outlook region calendars (read-only publish links) -> monday "Test Calendar" board.
// Schedulers schedule in Outlook. This copies their calendars onto the board the app shows. It never writes to Outlook.
// Runs from GitHub Actions (.github/workflows/calendar-sync.yml). Secrets:
//   MONDAY_TOKEN  monday API token of the person who owns this sync
//   ICS_URLS      JSON {"Baton Rouge (use this)": "https://outlook.office365.com/owa/calendar/.../calendar.ics", ...}
// Run locally: MONDAY_TOKEN=... ICS_URLS='{...}' node sync/sync.mjs [--dry]

const CFG = {
  board: "18444022933", wip: "9204266183", install: "1854451025", wipRegion: "status_14",
  cols: { job: "board_relation_mma1z975", dates: "timerange_mma1kw36", installers: "multiple_person_mma15gj2",
          notes: "text_mma1911a", source: "text_mma1v71b", cal: "text_mma1cjrg", calRegion: "text_mma1waty" },
  calendars: { "alabama": "Alabama", "baton rouge": "Baton Rouge", "houma etc": "Houma", "lafayette": "Lafayette",
    "mississippi": "Mississippi", "nola": "NOLA", "north louisiana": "North Louisiana", "northshore etc": "Northshore",
    "texas": "Texas", "west louisiana": "West Louisiana", "ship jobs": "__SHIP__", "made out install": "" },
  installers: { RC: "25055756", TM: "26461649", DA: "42217309", SH: "25120569", PM: "103309522", PC: "50363323",
    JV: "118602157", JC: "98295836", EP: "103473570" },
  weeksBack: 1, weeksAhead: 26, maxDeletes: 25, src: "ol:", noJob: "#none", noJobLabel: "☠️ "
};
const DRY = process.argv.includes("--dry");
const log = (...a) => console.log(...a);

/* ---------- dates ---------- */
const pad = n => String(n).padStart(2, "0");
const key = d => `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())}`;
const addDays = (k, n) => { const d = new Date(k + "T00:00:00Z"); d.setUTCDate(d.getUTCDate() + n); return key(d); };
function chicagoToday() { return new Intl.DateTimeFormat("en-CA", { timeZone: "America/Chicago" }).format(new Date()); }
function chicagoDate(utcStamp) {   // 20261215T140000Z -> Chicago date
  const m = utcStamp.match(/(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})/);
  const d = new Date(Date.UTC(+m[1], m[2] - 1, +m[3], +m[4], +m[5], +m[6]));
  return new Intl.DateTimeFormat("en-CA", { timeZone: "America/Chicago" }).format(d);
}

/* ---------- ICS ---------- */
export function parseIcs(text, calName) {
  const lines = text.replace(/\r\n[ \t]/g, "").replace(/\n[ \t]/g, "").split(/\r?\n/);
  const out = []; let ev = null;
  const val = l => l.slice(l.indexOf(":") + 1);
  const unesc = s => s.replace(/\\n/gi, " ").replace(/\\([,;\\])/g, "$1").trim();
  const dateOf = l => {
    const v = val(l).trim();
    if (/VALUE=DATE[;:]/.test(l) || /^\d{8}$/.test(v)) return { d: `${v.slice(0, 4)}-${v.slice(4, 6)}-${v.slice(6, 8)}`, allDay: true, midnight: true };
    if (v.endsWith("Z")) { const d = chicagoDate(v); return { d, allDay: false, midnight: false, utc: v }; }
    return { d: `${v.slice(0, 4)}-${v.slice(4, 6)}-${v.slice(6, 8)}`, allDay: false, midnight: /T000000$/.test(v) };   // TZID local time (Central)
  };
  for (const l of lines) {
    if (l === "BEGIN:VEVENT") ev = {};
    else if (l === "END:VEVENT") {
      if (ev && ev.start && !ev.rrule && !ev.recurId && ev.status !== "CANCELLED" && ev.uid) {
        let end = ev.end ? ev.end.d : ev.start.d;
        if (ev.end && (ev.end.allDay || ev.end.midnight) && end > ev.start.d) end = addDays(end, -1);   // exclusive end
        if (ev.end && ev.end.utc && /T050000Z|T060000Z/.test(ev.end.utc) && end > ev.start.d) end = addDays(end, -1);   // UTC midnight Central
        if (end < ev.start.d) end = ev.start.d;
        out.push({ uid: ev.uid, title: ev.summary || "", start: ev.start.d, end, cal: calName });
      }
      ev = null;
    } else if (ev) {
      if (l.startsWith("UID")) ev.uid = val(l).trim();
      else if (l.startsWith("SUMMARY")) ev.summary = unesc(val(l));
      else if (l.startsWith("DTSTART")) ev.start = dateOf(l);
      else if (l.startsWith("DTEND")) ev.end = dateOf(l);
      else if (l.startsWith("RRULE")) ev.rrule = true;
      else if (l.startsWith("RECURRENCE-ID")) ev.recurId = true;
      else if (l.startsWith("STATUS")) ev.status = val(l).trim().toUpperCase();
    }
  }
  return out;
}
export const calKey = n => String(n || "").toLowerCase().replace(/\(use this\)/g, "").replace(/[^a-z ]/g, "").replace(/\s+/g, " ").trim();
export function jobNumbers(t) { const m = String(t || "").match(/^\W*(\d{5}(?:\s*(?:&|\/|,|and)\s*\d{5})*)/i); return m ? m[1].match(/\d{5}/g) : []; }
export function initials(t) {
  const out = [];
  for (const g of String(t || "").match(/\(([^)]*)\)/g) || [])
    for (const tok of g.slice(1, -1).split(/[\s,&\/]+/)) { const c = tok.trim().toUpperCase(); if (CFG.installers[c] && !out.includes(c)) out.push(c); }
  return out;
}

/* ---------- monday ---------- */
async function monday(query, variables = {}) {
  for (let i = 0; i < 5; i++) {
    const r = await fetch("https://api.monday.com/v2", { method: "POST",
      headers: { "Content-Type": "application/json", Authorization: process.env.MONDAY_TOKEN, "API-Version": "2025-04" },
      body: JSON.stringify({ query, variables }) });
    const j = await r.json().catch(() => ({}));
    const busy = r.status === 429 || r.status >= 500 || /complexity|rate limit/i.test(JSON.stringify(j.errors || ""));
    if (busy) { await new Promise(res => setTimeout(res, 3000 * (i + 1))); continue; }
    if (j.errors || j.error_message) throw new Error("monday: " + JSON.stringify(j.errors || j.error_message).slice(0, 500));
    return j.data;
  }
  throw new Error("monday API busy");
}
async function pages(board, fields) {
  let d = await monday(`query($b:[ID!]){ boards(ids:$b){ items_page(limit:500){ cursor items{ ${fields} } } } }`, { b: [board] });
  let p = d.boards[0].items_page; const out = [...p.items];
  while (p.cursor) { d = await monday(`query($c:String!){ next_items_page(limit:500, cursor:$c){ cursor items{ ${fields} } } }`, { c: p.cursor }); p = d.next_items_page; out.push(...p.items); }
  return out;
}

/* ---------- the mirror ---------- */
const sameRow = (row, want) => row.start === want.start && row.end === want.end && row.notes.trim() === want.notes.trim() && row.cal === want.cal &&
  row.installers.slice().sort().join() === want.installers.slice().sort().join() && row.itemId === want.itemId && row.name === want.name;
export function plan(events, rows, wip, win) {
  const byKey = new Map(), unlinked = [];
  for (const r of rows) { const k = r.source.startsWith(CFG.src) ? r.source.slice(CFG.src.length) : ""; if (k && !byKey.has(k)) byKey.set(k, r); else unlinked.push(r); }
  const creates = [], updates = [], deletes = [], skipped = [], seen = new Set();
  for (const ev of events) {
    const nums = jobNumbers(ev.title), noneKey = ev.uid + CFG.noJob;
    const items = [...new Set(nums.map(n => wip.byNum.get(n)).filter(Boolean))];
    if (!items.length) {
      // Scheduled, but no job on WIP: still show it. The skull means it is on neither board (WIP or Installation Workorder): a placeholder, not live. Without a job number it needs installer initials, so notes stay off.
      // Finished jobs leave WIP too, so nothing new is flagged once the install date has passed.
      const row = byKey.get(noneKey), crew = initials(ev.title);
      if ((!nums.length && !crew.length) || (!row && ev.end < win.today)) { skipped.push(ev.uid); continue; }
      if (seen.has(noneKey)) continue; seen.add(noneKey);
      const title = ev.title.replace(/\s*-?\s*\([A-Za-z\s,&\/]*\)?\s*$/, m => initials(m.replace(/\)?\s*$/, ")")).length ? "" : m).trim() || ev.title;
      const want = { name: (nums.some(n => wip.onInstall && wip.onInstall.has(n)) ? "" : CFG.noJobLabel) + title, itemId: "", start: ev.start, end: ev.end, installers: crew.map(c => CFG.installers[c]),
        notes: ev.title, source: CFG.src + noneKey, cal: ev.cal, calRegion: CFG.calendars[calKey(ev.cal)] || "" };
      if (!row) creates.push(want); else if (!sameRow(row, want)) updates.push({ id: row.id, ...want });
      continue;
    }
    for (const itemId of items) {
      const k = ev.uid + "#" + itemId; if (seen.has(k)) continue; seen.add(k);
      const want = { name: wip.byId.get(itemId).name, itemId, start: ev.start, end: ev.end,
        installers: initials(ev.title).map(c => CFG.installers[c]), notes: ev.title, source: CFG.src + k, cal: ev.cal,
        calRegion: CFG.calendars[calKey(ev.cal)] || "" };
      const row = byKey.get(k);
      if (row) {
        if (!sameRow(row, want)) updates.push({ id: row.id, ...want });
        continue;
      }
      const flagged = byKey.get(noneKey);          // the job is on WIP now: turn its flagged row into the real one
      if (flagged && !seen.has(noneKey)) { seen.add(noneKey); updates.push({ id: flagged.id, ...want }); continue; }
      const ai = unlinked.findIndex(r => r.itemId === itemId && r.start <= ev.end && r.end >= ev.start && (!r.cal || calKey(r.cal) === calKey(ev.cal)));
      if (ai >= 0) { updates.push({ id: unlinked[ai].id, ...want }); unlinked.splice(ai, 1); }
      else creates.push(want);
    }
  }
  const inWin = r => r.end >= win.start && r.start <= win.end;
  for (const [k, r] of byKey) if (!seen.has(k) && inWin(r)) deletes.push(r);   // gone from Outlook
  for (const r of unlinked) if (inWin(r)) deletes.push(r);                     // not on any calendar (old copies / app-made)
  return { creates, updates, deletes, skipped };
}

function colsFor(v) {
  const c = CFG.cols;
  return { [c.job]: { item_ids: v.itemId ? [Number(v.itemId)] : [] }, [c.dates]: { from: v.start, to: v.end },
    [c.installers]: { personsAndTeams: v.installers.map(id => ({ id: Number(id), kind: "person" })) },
    [c.notes]: v.notes.slice(0, 2000), [c.source]: v.source, [c.cal]: v.cal, [c.calRegion]: v.calRegion };
}

async function main() {
  if (!process.env.MONDAY_TOKEN || !process.env.ICS_URLS) throw new Error("Set the MONDAY_TOKEN and ICS_URLS secrets.");
  const urls = JSON.parse(process.env.ICS_URLS);
  const today = chicagoToday(), wd = (new Date(today + "T12:00:00Z").getUTCDay() + 6) % 7;
  const ws = addDays(today, -wd - 7 * CFG.weeksBack), win = { today, start: ws, end: addDays(ws, 7 * (CFG.weeksBack + CFG.weeksAhead) + 6) };

  // 1. every calendar must download, or nothing changes (a failed download must not look like "all events deleted")
  const events = [];
  for (const [name, url] of Object.entries(urls)) {
    if (!(calKey(name) in CFG.calendars)) { log("skipped one calendar that is not a region calendar"); continue; }
    const r = await fetch(url.replace(/calendar\.html$/, "calendar.ics"));
    const text = await r.text();
    if (!r.ok || !text.includes("BEGIN:VCALENDAR")) throw new Error(`Could not read the ${calKey(name)} calendar (HTTP ${r.status}). Nothing changed.`);
    const evs = parseIcs(text, name).filter(e => e.end >= win.start && e.start <= win.end);
    log(`${calKey(name)}: ${evs.length} events in window`);
    events.push(...evs);
  }

  // 2. WIP jobs and current board rows
  const wipItems = await pages(CFG.wip, `id name column_values(ids:["${CFG.wipRegion}"]){ text }`);
  const wip = { byId: new Map(), byNum: new Map() }, rank = new Map();
  for (const it of wipItems) {
    wip.byId.set(String(it.id), { name: it.name });
    (it.name.match(/\d{5}/g) || []).forEach((n, i) => { const rk = i === 0 && it.name.trim().startsWith(n) ? 0 : i === 0 ? 1 : 2;
      if (!rank.has(n) || rk < rank.get(n)) { rank.set(n, rk); wip.byNum.set(n, String(it.id)); } });
  }
  wip.onInstall = new Set((await pages(CFG.install, "id name")).flatMap(it => it.name.match(/\d{5}/g) || []));
  const c = CFG.cols;
  const raw = await pages(CFG.board, `id name column_values(ids:["${Object.values(c).join('","')}"]){ id text ... on BoardRelationValue { linked_item_ids } ... on TimelineValue { from to } ... on PeopleValue { persons_and_teams { id kind } } }`);
  const rows = raw.map(it => { const cv = Object.fromEntries(it.column_values.map(x => [x.id, x])); const d = cv[c.dates] || {};
    const start = String(d.from || "").slice(0, 10), end = String(d.to || d.from || "").slice(0, 10);
    return { id: String(it.id), name: it.name, itemId: String(((cv[c.job] || {}).linked_item_ids || [])[0] || ""), start, end: end < start ? start : end,
      installers: ((cv[c.installers] || {}).persons_and_teams || []).filter(p => p.kind === "person").map(p => String(p.id)),
      notes: (cv[c.notes] || {}).text || "", source: (cv[c.source] || {}).text || "", cal: (cv[c.cal] || {}).text || "" }; }).filter(r => r.start);

  const p = plan(events, rows, wip, win);
  log(`window ${win.start} → ${win.end}: ${events.length} events, ${rows.length} board rows → +${p.creates.length} ~${p.updates.length} −${p.deletes.length}`);
  // the repository is public, so its run logs are too: log counts only, never job names
  if (p.skipped.length) log(`${p.skipped.length} events skipped (past and not on WIP, or not an install)`);
  if (p.deletes.length > CFG.maxDeletes) { log(`STOP: ${p.deletes.length} deletions is more than the ${CFG.maxDeletes} limit — check the calendars. Deletions skipped.`); p.deletes = []; }
  log(`${p.creates.concat(p.updates).filter(v => !v.itemId).length} added or changed rows have no WIP job (${p.creates.concat(p.updates).filter(v => v.name.startsWith(CFG.noJobLabel)).length} placeholders, on neither board)`);
  if (DRY) { log("dry run — no changes"); return; }

  for (let i = 0; i < p.creates.length; i += 20) {
    const chunk = p.creates.slice(i, i + 20), vars = { b: CFG.board }, defs = ["$b:ID!"], body = [];
    chunk.forEach((v, k) => { defs.push(`$n${k}:String!`, `$v${k}:JSON!`); vars["n" + k] = v.name.slice(0, 250); vars["v" + k] = JSON.stringify(colsFor(v));
      body.push(`c${k}: create_item(board_id:$b, item_name:$n${k}, column_values:$v${k}){ id }`); });
    await monday(`mutation(${defs.join(",")}){ ${body.join(" ")} }`, vars);
  }
  for (const v of p.updates)
    await monday(`mutation($b:ID!,$i:ID!,$v:JSON!){ change_multiple_column_values(board_id:$b, item_id:$i, column_values:$v){ id } }`,
      { b: CFG.board, i: v.id, v: JSON.stringify({ ...colsFor(v), name: v.name.slice(0, 250) }) });
  for (let i = 0; i < p.deletes.length; i += 25)
    await monday(`mutation{ ${p.deletes.slice(i, i + 25).map((r, k) => `d${k}: delete_item(item_id:${Number(r.id)}){ id }`).join(" ")} }`);
  log("done");
}

if (import.meta.url === `file://${process.argv[1]}`) main().catch(e => { console.error(e.message); process.exit(1); });
