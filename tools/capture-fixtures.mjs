#!/usr/bin/env node
// Capture real Hermes dashboard protocol traffic as test fixtures.
// Node 22 built-ins only; no npm packages.
//
// Env:
//   HERMES_URL   base URL (default http://127.0.0.1:9119), trailing slash stripped
//   HERMES_TOKEN optional session token; skips scraping __HERMES_SESSION_TOKEN__ from GET /
//   HERMES_USER  optional dashboard username for POST /auth/password-login (ticket mode)
//   HERMES_PASS  optional dashboard password for POST /auth/password-login (ticket mode)
//
// Auth order:
//   1. env HERMES_TOKEN                                         -> token mode
//   2. GET /api/status auth_required=false + token scraped      -> token mode (loopback)
//      from GET {base}/  __HERMES_SESSION_TOKEN__="<token>"
//   3. optional password-login + POST /api/auth/ws-ticket       -> ticket mode
//
// WebSocket: {ws-base}/api/ws?token=<token>  (token mode)
//            {ws-base}/api/ws?ticket=<ticket> (ticket mode)
//
// Writes (only) under app/src/test/resources/fixtures/:
//   status.json, gateway_ready.json, profiles_list.json, session_list.json,
//   session_create.json, turn_events.jsonl, session_resume.json
//   + providers.json (ticket mode only)
//
// Redaction before writing:
//   - any value whose key contains ticket/cookie/token/secret/password/key
//     (case-insensitive) -> "REDACTED", recursively
//   - also keys install_id, hermes_home, config_path, env_path -> "REDACTED"
//   - the literal token value replaced with "REDACTED" wherever it appears
//   - any absolute /home/<name> path replaced with /home/USER

import { mkdir, writeFile } from 'node:fs/promises';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const REDACT_TERMS = ['ticket', 'cookie', 'token', 'secret', 'password', 'key'];
const REDACT_EXTRA_KEYS = ['install_id', 'hermes_home', 'config_path', 'env_path'];
const REDACTED = 'REDACTED';

const plan2Mode = process.argv.includes('--plan2');
const reapplyMode = process.argv.includes('--reapply');
const here = dirname(fileURLToPath(import.meta.url));
const repoRoot = join(here, '..');
const fixturesDir = (plan2Mode || reapplyMode)
  ? join(repoRoot, 'app', 'src', 'test', 'resources', 'fixtures', 'plan2')
  : join(repoRoot, 'app', 'src', 'test', 'resources', 'fixtures');

const base = (process.env.HERMES_URL ?? 'http://127.0.0.1:9119').replace(/\/+$/, '');

class CaptureError extends Error {}

if (typeof WebSocket === 'undefined') {
  console.error('error: global WebSocket is not available; Node 22+ is required');
  process.exit(1);
}

// ---- redaction ------------------------------------------------------------

const secretsToScrub = new Set();

function keyIsSecret(key) {
  const lowered = key.toLowerCase();
  return REDACT_TERMS.some((term) => lowered.includes(term)) || REDACT_EXTRA_KEYS.includes(lowered);
}

function redact(value) {
  if (Array.isArray(value)) return value.map((v) => redact(v));
  if (value !== null && typeof value === 'object') {
    const out = {};
    for (const [key, val] of Object.entries(value)) {
      out[key] = key === 'system_prompt' || keyIsSecret(key) ? REDACTED : redact(val);
    }
    return out;
  }
  return value;
}

function scrubSecrets(text) {
  let out = text;
  for (const secret of secretsToScrub) {
    if (secret) out = out.split(secret).join(REDACTED);
  }
  return out;
}

function scrubPaths(text) {
  return text.replace(/\/home\/[^/\s"',;:]+/g, '/home/USER');
}

function sanitizeOutput(text) {
  return scrubPaths(scrubSecrets(text));
}

function bodySnippet(text) {
  let snippet;
  try {
    snippet = JSON.stringify(redact(JSON.parse(text)));
  } catch {
    snippet = String(text);
  }
  return sanitizeOutput(snippet).slice(0, 300);
}

// ---- http -----------------------------------------------------------------

async function fetchText(url, options = {}) {
  let res;
  try {
    res = await fetch(url, options);
  } catch (err) {
    throw new CaptureError(`${options.method ?? 'GET'} ${url} -> network error: ${err.message}`);
  }
  const text = await res.text();
  return { res, text };
}

function assertHttpOk(url, method, res, text) {
  if (!res.ok) {
    throw new CaptureError(`${method} ${url} -> HTTP ${res.status}; body first 300 chars: ${bodySnippet(text)}`);
  }
}

function parseJson(url, method, res, text) {
  try {
    return JSON.parse(text);
  } catch {
    throw new CaptureError(`${method} ${url} -> HTTP ${res.status}; response is not valid JSON; body first 300 chars: ${bodySnippet(text)}`);
  }
}

// ---- cookies --------------------------------------------------------------

const cookies = []; // name=value pairs

function captureCookies(res) {
  const setCookies = typeof res.headers.getSetCookie === 'function' ? res.headers.getSetCookie() : [];
  for (const setCookie of setCookies) {
    const pair = setCookie.split(';', 1)[0].trim();
    if (!pair) continue;
    secretsToScrub.add(pair);
    const eq = pair.indexOf('=');
    if (eq >= 0) secretsToScrub.add(pair.slice(eq + 1));
    const name = pair.split('=', 1)[0];
    const existing = cookies.findIndex((c) => c.split('=', 1)[0] === name);
    if (existing >= 0) cookies.splice(existing, 1, pair);
    else cookies.push(pair);
  }
}

// ---- fixtures -------------------------------------------------------------

async function saveJsonFixture(name, value) {
  const content = `${sanitizeOutput(JSON.stringify(redact(value), null, 2))}\n`;
  await writeFile(join(fixturesDir, name), content, 'utf8');
  console.log(`${name} ${Buffer.byteLength(content, 'utf8')}`);
}

async function saveJsonlFixture(name, lines) {
  const joined = lines.length ? `${lines.join('\n')}\n` : '';
  const content = sanitizeOutput(joined);
  await writeFile(join(fixturesDir, name), content, 'utf8');
  console.log(`${name} ${Buffer.byteLength(content, 'utf8')}`);
}

// ---- websocket json-rpc ---------------------------------------------------

let ws = null;
let nextId = 1;
const pending = new Map(); // id -> { resolve, reject, method }

function safeSend(payload) {
  if (!ws || ws.readyState !== WebSocket.OPEN) {
    throw new CaptureError('WebSocket is not open');
  }
  ws.send(payload);
}

function rpc(method, params) {
  const id = nextId++;
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject, method });
    try {
      safeSend(JSON.stringify({ jsonrpc: '2.0', id, method, params }));
    } catch (err) {
      pending.delete(id);
      reject(err);
    }
  });
}

// ---- main -----------------------------------------------------------------

function redactForeignSessions(value, allowed = false, sensitiveContext = false) {
  const keep = (globalThis.__keepIds instanceof Set) ? globalThis.__keepIds : new Set();
  if (Array.isArray(value)) return value.map((v) => redactForeignSessions(v, allowed, sensitiveContext));
  if (value !== null && typeof value === 'object') {
    let objAllowed = allowed;
    const id = value.id ?? value.session_id ?? value.stored_session_id;
    if (id && keep.has(id)) objAllowed = true;
    if (value.session_id && keep.has(value.session_id)) objAllowed = true;
    const name = value.name ?? value.label ?? value.title;
    if (typeof name === 'string' && /Plan2TestProject/.test(name)) objAllowed = true;
    if (typeof name === 'string' && /^(Plan2TestChat|RenamedHTTP|SlashTitle)$/.test(name)) objAllowed = true;

    const isSession = typeof id === 'string' && (
      value.preview !== undefined || value.message_count !== undefined || value.source !== undefined ||
      value.started_at !== undefined || value.last_active !== undefined || value._lineage_root_id !== undefined ||
      value.unread !== undefined
    );
    const isProject = value.repos !== undefined || value.sessionCount !== undefined || value.isNoProject !== undefined || value.is_no_project !== undefined;
    const childSensitive = sensitiveContext || isSession || isProject;

    const sensitiveExact = new Set(['title', 'preview', 'text', 'name', 'path', 'cwd', 'folder', 'root', 'label', 'primary_path', 'primaryPath', 'root_path', 'rootPath']);
    const isSensitiveKey = (k) => {
      const low = k.toLowerCase();
      return sensitiveExact.has(k) || low.includes('path') || low.includes('folder') || low.includes('cwd') || low === 'root';
    };

    const out = {};
    for (const [k, v] of Object.entries(value)) {
      if (!objAllowed && childSensitive && isSensitiveKey(k)) {
        if (typeof v === 'string') out[k] = REDACTED;
        else if (Array.isArray(v)) out[k] = v.map((x) => (typeof x === 'string' ? REDACTED : redactForeignSessions(x, false, childSensitive)));
        else out[k] = redactForeignSessions(v, false, childSensitive);
      } else {
        out[k] = redactForeignSessions(v, objAllowed, childSensitive);
      }
    }
    return out;
  }
  return value;
}

async function runPlan2() {
  await mkdir(fixturesDir, { recursive: true });

  const statusUrl = `${base}/api/status`;
  const { res: statusRes, text: statusText } = await fetchText(statusUrl, { method: 'GET' });
  assertHttpOk(statusUrl, 'GET', statusRes, statusText);
  const status = parseJson(statusUrl, 'GET', statusRes, statusText);
  await saveJsonFixture('status.json', status);

  let tokenMode = false;
  let wsCredentialName = null;
  let wsCredentialValue = null;
  const envToken = process.env.HERMES_TOKEN;
  if (envToken) {
    tokenMode = true;
    wsCredentialName = 'token';
    wsCredentialValue = envToken;
    secretsToScrub.add(envToken);
  } else if (status?.auth_required === false) {
    tokenMode = true;
    wsCredentialName = 'token';
    wsCredentialValue = await scrapeSessionToken();
    secretsToScrub.add(wsCredentialValue);
  }
  if (!tokenMode) {
    const ticketAuth = await ticketModeAuth();
    wsCredentialName = ticketAuth.name;
    wsCredentialValue = ticketAuth.value;
  }

  const wsBase = base.replace(/^https:\/\//, 'wss://').replace(/^http:\/\//, 'ws://');
  const wsPublicUrl = `${wsBase}/api/ws`;
  const wsUrl = `${wsPublicUrl}?${wsCredentialName}=${encodeURIComponent(wsCredentialValue)}`;

  let recordingActive = false;
  let recordedLines = [];
  let sessionId = null;
  let storedSessionId = null;
  let completeResolve = () => {};
  let completeReject = () => {};
  let completePromise = Promise.resolve();

  let gatewayReadyParams = null;
  let gatewayReadyLine = null;
  let readyResolve = () => {};
  let readyReject = () => {};
  const readyPromise = new Promise((resolve, reject) => { readyResolve = resolve; readyReject = reject; });
  readyPromise.catch(() => {});

  ws = new WebSocket(wsUrl);
  const rejectPending = (err) => { for (const [id, entry] of pending) { pending.delete(id); entry.reject(err); } };
  ws.addEventListener('message', (ev) => {
    const raw = typeof ev.data === 'string' ? ev.data : String(ev.data);
    let frame = null;
    try { frame = JSON.parse(raw); } catch { frame = null; }
    if (frame !== null && typeof frame === 'object' && frame.method === 'event' && frame.params?.type === 'gateway.ready') {
      gatewayReadyParams = frame.params ?? null;
      gatewayReadyLine = recordableLine(raw, frame);
      readyResolve();
    }
    if (recordingActive) {
      recordedLines.push(recordableLine(raw, frame));
      if (isMessageCompleteForSession(frame, sessionId)) completeResolve();
    }
    if (frame !== null && typeof frame === 'object') {
      if (typeof frame.method === 'string' && frame.method !== 'event' && typeof frame.id === 'string') {
        try { safeSend(JSON.stringify({ jsonrpc: '2.0', id: frame.id, error: { code: -32601, message: 'not supported' } })); } catch {}
      }
      if (typeof frame.id === 'number' && pending.has(frame.id)) {
        const entry = pending.get(frame.id);
        pending.delete(frame.id);
        if (frame.error !== undefined) entry.reject(new CaptureError(`JSON-RPC error in ${entry.method}: ${bodySnippet(JSON.stringify(frame.error))}`));
        else entry.resolve(frame.result);
      }
    }
  });
  ws.addEventListener('error', () => {});
  await new Promise((resolve, reject) => {
    const onOpen = () => { cleanup(); resolve(); };
    const onError = (ev) => { cleanup(); reject(new CaptureError(`WebSocket error: ${ev?.message ?? 'unknown'}`)); };
    const cleanup = () => { ws.removeEventListener('open', onOpen); ws.removeEventListener('error', onError); };
    ws.addEventListener('open', onOpen);
    ws.addEventListener('error', onError);
  });
  ws.addEventListener('close', (ev) => {
    const err = new CaptureError(`WebSocket closed (code ${ev?.code ?? 'n/a'})`);
    rejectPending(err); readyReject(err); completeReject(err);
  });
  let readyTimer = null;
  try {
    await Promise.race([ readyPromise, new Promise((_, reject) => { readyTimer = setTimeout(() => reject(new CaptureError('no gateway.ready')), 15_000); }) ]);
  } finally { if (readyTimer) clearTimeout(readyTimer); }
  await saveJsonFixture('gateway_ready.json', gatewayReadyParams ?? null);

  const profiles = await rpc('profiles.list', {});
  await saveJsonFixture('profiles_list.json', redactForeignSessions(profiles));

  const sessionList = await rpc('session.list', {});
  await saveJsonFixture('session_list.json', redactForeignSessions(sessionList));

  const createResult = await rpc('session.create', {});
  sessionId = createResult?.session_id;
  storedSessionId = createResult?.stored_session_id ?? sessionId;
  globalThis.__keepIds = new Set([sessionId, storedSessionId].filter(Boolean));
  await saveJsonFixture('session_create.json', createResult);

  recordedLines = [];
  recordingActive = true;
  completePromise = new Promise((resolve, reject) => { completeResolve = resolve; completeReject = reject; });
  completePromise.catch(() => {});
  const completeTimer = setTimeout(() => completeResolve(), 120_000);
  let turnUserRowId = null;
  try {
    const pr = await rpc('prompt.submit', { session_id: sessionId, text: 'Reply with the single word pong.' });
    turnUserRowId = pr?.user_row_id;
    await completePromise;
  } finally {
    clearTimeout(completeTimer);
    recordingActive = false;
  }
  const turnLines = recordedLines;
  if (gatewayReadyLine && !turnLines.includes(gatewayReadyLine)) turnLines.unshift(gatewayReadyLine);
  await saveJsonlFixture('turn_events.jsonl', turnLines.map((ln) => {
    try {
      const o = JSON.parse(ln);
      return JSON.stringify(redact(redactForeignSessions(o)));
    } catch { return sanitizeOutput(ln); }
  }));

  const resumeSessionId = storedSessionId;
  const resumeResult = await rpc('session.resume', { session_id: resumeSessionId, cols: 96, source: 'desktop' });
  await saveJsonFixture('session_resume.json', redactForeignSessions(resumeResult));

  const catalog = await rpc('commands.catalog', { session_id: sessionId });
  await saveJsonFixture('commands_catalog.json', catalog);

  const ctx = await rpc('session.context_breakdown', { session_id: sessionId });
  await saveJsonFixture('context_breakdown.json', ctx);

  const renamed = await rpc('session.title', { session_id: sessionId, title: 'Plan2TestChat' });
  await saveJsonFixture('session_title.json', renamed);

  let rowId = turnUserRowId;
  if (!rowId) {
    const msgs = resumeResult?.messages ?? [];
    for (const m of msgs) { if (m.row_id) { rowId = m.row_id; break; } if (m.rowId) { rowId = m.rowId; break; } }
  }
  if (rowId) {
    const reactRes = await rpc('message.react', { session_id: sessionId, row_id: rowId, emoji: '\ud83d\udc4d', author: 'user' });
    await saveJsonFixture('message_react.json', reactRes);
  }

  const png = 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=';
  const attachRes = await rpc('image.attach_bytes', { session_id: sessionId, content_base64: png, filename: 't.png' });
  await saveJsonFixture('image_attach_bytes.json', attachRes);
  if (attachRes?.path) {
    const detachRes = await rpc('image.detach', { session_id: sessionId, path: attachRes.path });
    await saveJsonFixture('image_detach.json', detachRes);
  }

  const queuedIdle = await rpc('prompt.submit', { session_id: sessionId, text: 'Reply pong', queued: true });
  await saveJsonFixture('prompt_submit_queued_idle.json', queuedIdle);
  await new Promise((r) => setTimeout(r, 8000));

  const slashRes = await rpc('slash.exec', { session_id: sessionId, command: 'title SlashTitle' });
  await saveJsonFixture('slash_exec.json', slashRes);

  const redirectRes = await rpc('session.redirect', { session_id: sessionId, text: 'steer now' });
  await saveJsonFixture('session_redirect.json', redirectRes);

  const steerRes = await rpc('session.steer', { session_id: sessionId, text: 'steer text' });
  await saveJsonFixture('session_steer.json', steerRes);

  await new Promise((r) => setTimeout(r, 8000));
  const compressRes = await rpc('session.compress', { session_id: sessionId });
  await saveJsonFixture('session_compress.json', compressRes);

  const projectsTree = await rpc('projects.tree', { preview_limit: 3 });
  await saveJsonFixture('projects_tree.json', redactForeignSessions(projectsTree));
  const projCreate = await rpc('projects.create', { name: 'Plan2TestProject', folders: [], primary_path: '', use: true });
  await saveJsonFixture('projects_create.json', projCreate);
  const projectId = projCreate?.project?.id;
  if (projectId) {
    const projSessions = await rpc('projects.project_sessions', { project_id: projectId });
    await saveJsonFixture('projects_project_sessions.json', projSessions);
    const projUpdate = await rpc('projects.update', { id: projectId, name: 'Plan2TestProject2' });
    await saveJsonFixture('projects_update.json', projUpdate);
    const projDelete = await rpc('projects.delete', { id: projectId });
    await saveJsonFixture('projects_delete.json', projDelete);
  }

  const cookieHeader = cookies.length ? cookies.join('; ') : '';
  const httpHeaders = { 'Content-Type': 'application/json' };
  if (cookieHeader) httpHeaders.Cookie = cookieHeader;

  async function httpSave(label, method, path, body) {
    const res = await fetch(`${base}${path}`, { method, headers: httpHeaders, body: body ? JSON.stringify(body) : undefined });
    const text = await res.text();
    let value;
    try { value = JSON.parse(text); } catch { value = { _raw: text, _status: res.status }; }
    await saveJsonFixture(label, value);
    return { status: res.status, value };
  }

  const snapRes = await fetch(`${base}/api/sessions/${encodeURIComponent(storedSessionId)}/mutation-snapshot?profile=default`, { headers: httpHeaders });
  const snap = await snapRes.json();
  await saveJsonFixture('mutation_snapshot.json', snap);
  const rev0 = snap.runtime_revision;

  await httpSave('http_pin.json', 'PATCH', `/api/sessions/${encodeURIComponent(storedSessionId)}`, { pinned: true, request_id: crypto.randomUUID(), expected_revision: rev0 });

  const snap1 = await (await fetch(`${base}/api/sessions/${encodeURIComponent(storedSessionId)}/mutation-snapshot?profile=default`, { headers: httpHeaders })).json();
  await httpSave('http_archive.json', 'PATCH', `/api/sessions/${encodeURIComponent(storedSessionId)}`, { archived: true, request_id: crypto.randomUUID(), expected_revision: snap1.runtime_revision });

  const snap2 = await (await fetch(`${base}/api/sessions/${encodeURIComponent(storedSessionId)}/mutation-snapshot?profile=default`, { headers: httpHeaders })).json();
  await httpSave('http_restore.json', 'PATCH', `/api/sessions/${encodeURIComponent(storedSessionId)}`, { archived: false, request_id: crypto.randomUUID(), expected_revision: snap2.runtime_revision });

  const snap3 = await (await fetch(`${base}/api/sessions/${encodeURIComponent(storedSessionId)}/mutation-snapshot?profile=default`, { headers: httpHeaders })).json();
  await httpSave('http_rename.json', 'PATCH', `/api/sessions/${encodeURIComponent(storedSessionId)}`, { title: 'RenamedHTTP', request_id: crypto.randomUUID(), expected_revision: snap3.runtime_revision });

  const snap4 = await (await fetch(`${base}/api/sessions/${encodeURIComponent(storedSessionId)}/mutation-snapshot?profile=default`, { headers: httpHeaders })).json();
  await httpSave('http_unpin.json', 'PATCH', `/api/sessions/${encodeURIComponent(storedSessionId)}`, { pinned: false, request_id: crypto.randomUUID(), expected_revision: snap4.runtime_revision });

  const snap5 = await (await fetch(`${base}/api/sessions/${encodeURIComponent(storedSessionId)}/mutation-snapshot?profile=default`, { headers: httpHeaders })).json();
  const delRid = crypto.randomUUID();
  await httpSave('http_delete.json', 'DELETE', `/api/sessions/${encodeURIComponent(storedSessionId)}?request_id=${delRid}&expected_revision=${snap5.runtime_revision}&expected_generation=${snap5.runtime_generation ?? 0}`, null);

  try {
    const p = rpc('prompt.submit', { session_id: sessionId, text: 'Write a long essay about the ocean.' });
    await new Promise((r) => setTimeout(r, 1500));
    const q = await rpc('prompt.submit', { session_id: sessionId, text: 'queued followup', queued: true });
    await saveJsonFixture('prompt_submit_queued_busy.json', q);
    try { await p; } catch {}
  } catch (e) {
  }

  try { ws.close(); } catch {}
}

async function reapplyRedact() {
  await mkdir(fixturesDir, { recursive: true });
  const { readdir, readFile, writeFile } = await import('node:fs/promises');
  // set keepIds from session_create.json if present
  try {
    const sc = JSON.parse(await readFile(join(fixturesDir, 'session_create.json'), 'utf8'));
    globalThis.__keepIds = new Set([sc?.session_id, sc?.stored_session_id].filter(Boolean));
  } catch { globalThis.__keepIds = new Set(); }
  const files = await readdir(fixturesDir);
  for (const f of files) {
    const full = join(fixturesDir, f);
    if (f.endsWith('.json')) {
      const raw = await readFile(full, 'utf8');
      let obj;
      try { obj = JSON.parse(raw); } catch { continue; }
      const out = sanitizeOutput(JSON.stringify(redact(redactForeignSessions(obj)), null, 2));
      await writeFile(full, `${out}\n`, 'utf8');
      console.log(`reapplied ${f}`);
    } else if (f.endsWith('.jsonl')) {
      const raw = await readFile(full, 'utf8');
      const lines = raw.split('\n').filter((l) => l.trim() !== '');
      const outLines = lines.map((ln) => {
        try {
          const o = JSON.parse(ln);
          return JSON.stringify(redact(redactForeignSessions(o)));
        } catch { return sanitizeOutput(ln); }
      });
      await writeFile(full, `${outLines.join('\n')}\n`, 'utf8');
      console.log(`reapplied ${f}`);
    }
  }
}

async function main() {
  await mkdir(fixturesDir, { recursive: true });
  if (reapplyMode) {
    await reapplyRedact();
    return;
  }
  if (plan2Mode) {
    await runPlan2();
    return;
  }

  // 1. GET /api/status (public, no auth) -> status.json
  const statusUrl = `${base}/api/status`;
  const { res: statusRes, text: statusText } = await fetchText(statusUrl, { method: 'GET' });
  assertHttpOk(statusUrl, 'GET', statusRes, statusText);
  const status = parseJson(statusUrl, 'GET', statusRes, statusText);
  await saveJsonFixture('status.json', status);

  // 2. auth selection
  let tokenMode = false;
  let wsCredentialName = null; // 'token' | 'ticket'
  let wsCredentialValue = null;

  const envToken = process.env.HERMES_TOKEN;
  if (envToken) {
    tokenMode = true;
    wsCredentialName = 'token';
    wsCredentialValue = envToken;
    secretsToScrub.add(envToken);
  } else if (status?.auth_required === false) {
    tokenMode = true;
    wsCredentialName = 'token';
    wsCredentialValue = await scrapeSessionToken();
    secretsToScrub.add(wsCredentialValue);
  }

  if (!tokenMode) {
    const ticketAuth = await ticketModeAuth(); // providers.json + optional login + ws-ticket
    wsCredentialName = ticketAuth.name;
    wsCredentialValue = ticketAuth.value;
  }

  // 3. websocket
  const wsBase = base.replace(/^https:\/\//, 'wss://').replace(/^http:\/\//, 'ws://');
  const wsPublicUrl = `${wsBase}/api/ws`;
  const wsUrl = `${wsPublicUrl}?${wsCredentialName}=${encodeURIComponent(wsCredentialValue)}`; // never logged

  // per-turn recording state
  let recordingActive = false;
  let recordedLines = [];
  let sessionId = null;
  let completeResolve = () => {};
  let completeReject = () => {};
  let completePromise = Promise.resolve();

  // gateway.ready state
  let gatewayReadyParams = null;
  let gatewayReadyLine = null;
  let readyResolve = () => {};
  let readyReject = () => {};
  const readyPromise = new Promise((resolve, reject) => {
    readyResolve = resolve;
    readyReject = reject;
  });
  readyPromise.catch(() => {}); // avoid unhandled rejection; awaited below

  ws = new WebSocket(wsUrl);

  const rejectPending = (err) => {
    for (const [id, entry] of pending) {
      pending.delete(id);
      entry.reject(err);
    }
  };

  ws.addEventListener('message', (ev) => {
    const raw = typeof ev.data === 'string' ? ev.data : String(ev.data);
    let frame = null;
    try {
      frame = JSON.parse(raw);
    } catch {
      frame = null; // not JSON; recorded raw, cannot inspect
    }

    // gateway.ready (first frame after open)
    if (frame !== null && typeof frame === 'object' && frame.method === 'event' && frame.params?.type === 'gateway.ready') {
      gatewayReadyParams = frame.params ?? null;
      gatewayReadyLine = recordableLine(raw, frame);
      readyResolve();
    }

    if (recordingActive) {
      recordedLines.push(recordableLine(raw, frame));
      if (isMessageCompleteForSession(frame, sessionId)) completeResolve();
    }

    if (frame !== null && typeof frame === 'object') {
      // server request: answer JSON-RPC error -32601
      if (typeof frame.method === 'string' && frame.method !== 'event' && typeof frame.id === 'string') {
        try {
          safeSend(JSON.stringify({ jsonrpc: '2.0', id: frame.id, error: { code: -32601, message: 'not supported' } }));
        } catch {
          // socket not open; ignore
        }
      }
      // response to one of our calls
      if (typeof frame.id === 'number' && pending.has(frame.id)) {
        const entry = pending.get(frame.id);
        pending.delete(frame.id);
        if (frame.error !== undefined) {
          entry.reject(new CaptureError(`JSON-RPC error in ${entry.method}: ${bodySnippet(JSON.stringify(frame.error))}`));
        } else {
          entry.resolve(frame.result);
        }
      }
    }
  });

  ws.addEventListener('error', () => {}); // surfaced via 'close' / connect promise

  await new Promise((resolve, reject) => {
    const onOpen = () => {
      cleanup();
      resolve();
    };
    const onError = (ev) => {
      cleanup();
      reject(new CaptureError(`WebSocket error connecting to ${wsPublicUrl}: ${ev?.message ?? ev?.error?.message ?? 'unknown error'}`));
    };
    const cleanup = () => {
      ws.removeEventListener('open', onOpen);
      ws.removeEventListener('error', onError);
    };
    ws.addEventListener('open', onOpen);
    ws.addEventListener('error', onError);
  });

  ws.addEventListener('close', (ev) => {
    const err = new CaptureError(`WebSocket closed (code ${ev?.code ?? 'n/a'}${ev?.reason ? `, reason: ${ev.reason}` : ''})`);
    rejectPending(err);
    readyReject(err);
    completeReject(err);
  });

  // wait for first frame: gateway.ready
  let readyTimer = null;
  try {
    await Promise.race([
      readyPromise,
      new Promise((_, reject) => {
        readyTimer = setTimeout(() => reject(new CaptureError('no gateway.ready event received after WebSocket open')), 15_000);
      }),
    ]);
  } finally {
    if (readyTimer) clearTimeout(readyTimer);
  }
  await saveJsonFixture('gateway_ready.json', gatewayReadyParams ?? null);

  try {
    // 4. profiles.list
    await saveJsonFixture('profiles_list.json', await rpc('profiles.list', {}));

    // 5. session.list
    await saveJsonFixture('session_list.json', await rpc('session.list', {}));

    // 6. session.create
    const createResult = await rpc('session.create', {});
    sessionId = createResult?.session_id;
    if (typeof sessionId !== 'string' || !sessionId) {
      throw new CaptureError(`session.create result missing "session_id"; got: ${bodySnippet(JSON.stringify(createResult ?? null))}`);
    }
    await saveJsonFixture('session_create.json', createResult);

    // 7. prompt.submit + record every inbound frame until message.complete or 120 s
    recordedLines = [];
    recordingActive = true;
    let completeTimer = null;
    completePromise = new Promise((resolve, reject) => {
      completeResolve = resolve;
      completeReject = reject;
    });
    completePromise.catch(() => {}); // avoid unhandled rejection; still awaited below
    completeTimer = setTimeout(() => completeResolve(), 120_000);

    try {
      await rpc('prompt.submit', { session_id: sessionId, text: 'Reply with the single word pong.' });
      await completePromise;
    } finally {
      if (completeTimer) clearTimeout(completeTimer);
      recordingActive = false;
    }

    // gateway.ready (first frame after open) recorded too; then every frame of the turn
    const turnLines = recordedLines;
    if (gatewayReadyLine && !turnLines.includes(gatewayReadyLine)) turnLines.unshift(gatewayReadyLine);
    await saveJsonlFixture('turn_events.jsonl', turnLines);

    // 8. session.resume
    // this dashboard resolves resumable sessions by stored_session_id (falls back to session_id)
    const resumeSessionId = createResult?.stored_session_id ?? sessionId;
    await saveJsonFixture('session_resume.json', await rpc('session.resume', { session_id: resumeSessionId, cols: 96, source: 'desktop' }));
  } finally {
    try {
      ws.close();
    } catch {
      // ignore
    }
  }
}

async function scrapeSessionToken() {
  const rootUrl = `${base}/`;
  const { res, text } = await fetchText(rootUrl, { method: 'GET' });
  assertHttpOk(rootUrl, 'GET', res, text);
  const m = /__HERMES_SESSION_TOKEN__\s*=\s*"([^"]+)"/.exec(text);
  if (!m) {
    throw new CaptureError(`GET ${rootUrl} -> HTTP ${res.status}; __HERMES_SESSION_TOKEN__="..." not found in HTML; body first 300 chars: ${bodySnippet(text)}`);
  }
  return m[1];
}

async function ticketModeAuth() {
  // providers.json (ticket mode only)
  const providersUrl = `${base}/api/auth/providers`;
  const { res: providersRes, text: providersText } = await fetchText(providersUrl, { method: 'GET' });
  assertHttpOk(providersUrl, 'GET', providersRes, providersText);
  const providers = parseJson(providersUrl, 'GET', providersRes, providersText);
  await saveJsonFixture('providers.json', providers);

  // optional password login; keep Set-Cookie name=value pairs
  if (process.env.HERMES_USER) {
    const loginUrl = `${base}/auth/password-login`;
    const password = process.env.HERMES_PASS ?? '';
    secretsToScrub.add(password);
    const { res: loginRes, text: loginText } = await fetchText(loginUrl, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ provider: 'basic', username: process.env.HERMES_USER, password }),
    });
    assertHttpOk(loginUrl, 'POST', loginRes, loginText);
    captureCookies(loginRes);
  }

  // websocket ticket
  const ticketUrl = `${base}/api/auth/ws-ticket`;
  const ticketHeaders = {};
  if (cookies.length) ticketHeaders.Cookie = cookies.join('; ');
  const { res: ticketRes, text: ticketText } = await fetchText(ticketUrl, { method: 'POST', headers: ticketHeaders });
  if (ticketRes.status === 401 || ticketRes.status === 403) {
    const hint = process.env.HERMES_USER ? 'credentials were rejected' : 'a password is needed; set HERMES_USER and HERMES_PASS';
    throw new CaptureError(`POST ${ticketUrl} -> HTTP ${ticketRes.status}; ${hint}; body first 300 chars: ${bodySnippet(ticketText)}`);
  }
  assertHttpOk(ticketUrl, 'POST', ticketRes, ticketText);
  const ticketJson = parseJson(ticketUrl, 'POST', ticketRes, ticketText);
  const ticket = ticketJson?.ticket;
  if (typeof ticket !== 'string' || !ticket) {
    throw new CaptureError(`POST ${ticketUrl} -> HTTP ${ticketRes.status}; response missing "ticket"; body first 300 chars: ${bodySnippet(ticketText)}`);
  }
  secretsToScrub.add(ticket);
  return { name: 'ticket', value: ticket };
}

function recordableLine(raw, frame) {
  if (frame === null || typeof frame !== 'object') return raw;
  const redacted = redact(frame);
  if (JSON.stringify(redacted) === JSON.stringify(frame)) return raw; // nothing redacted; keep raw
  return JSON.stringify(redacted);
}

function isMessageCompleteForSession(frame, sessionId) {
  if (frame === null || typeof frame !== 'object') return false;
  if (frame.method !== 'event') return false;
  const params = frame.params ?? {};
  if (params.type !== 'message.complete') return false;
  const sid = params.session_id;
  return sid === sessionId || sid === undefined || sid === null;
}

main().catch((err) => {
  console.error(`error: ${err?.message ?? err}`);
  process.exit(1);
});
