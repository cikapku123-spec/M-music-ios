'use strict';

/**
 * M-Music media server.
 *
 * - POST /upload  : multipart upload, requires a Firebase ID token (RS256 JWT
 *                   verified against Google's public JWKS).
 * - GET  /m/:id   : public file by unguessable id (capability URL), with Range
 *                   support for video/audio and an immutable cache header.
 * - GET  /health  : liveness probe.
 *
 * The base URL is published to Firestore (appConfig/mediaServer) so the app
 * can discover the current Cloudflare quick-tunnel URL after every restart.
 * Zero npm dependencies besides busboy; Node's crypto does JWT/Firestore auth.
 */

const http = require('http');
const https = require('https');
const fs = require('fs');
const fsp = fs.promises;
const path = require('path');
const crypto = require('crypto');
const { spawn } = require('child_process');
const Busboy = require('busboy');

const SERVER_VERSION = '1.0.0';
const ID_RE = /^[a-f0-9]{32,64}$/;
const DEFAULT_JWKS_URL =
  'https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com';
const GOOGLE_SCOPES = 'https://www.googleapis.com/auth/datastore';

// --------------------------------------------------------------------------
// Config
// --------------------------------------------------------------------------

function readJsonFile(file) {
  try {
    return JSON.parse(fs.readFileSync(file, 'utf8'));
  } catch {
    return null;
  }
}

function toInt(value, fallback) {
  const n = Number.parseInt(String(value ?? ''), 10);
  return Number.isFinite(n) ? n : fallback;
}

function defaultMediaRoot() {
  if (process.platform === 'win32' && fs.existsSync('D:\\')) return 'D:\\mmusic-media';
  return path.join(__dirname, 'media');
}

function findCloudflared() {
  if (process.env.CLOUDFLARED_PATH) return process.env.CLOUDFLARED_PATH;
  const local = path.join(__dirname, 'tools', process.platform === 'win32' ? 'cloudflared.exe' : 'cloudflared');
  if (fs.existsSync(local)) return local;
  return 'cloudflared'; // rely on PATH; spawn failure is handled at runtime
}

function loadServiceAccount(env, fileCfg) {
  const inline = env.FIREBASE_SERVICE_ACCOUNT_JSON;
  if (inline && inline.trim().startsWith('{')) {
    try {
      return JSON.parse(inline);
    } catch (e) {
      console.warn('[config] FIREBASE_SERVICE_ACCOUNT_JSON is not valid JSON:', e.message);
    }
  }
  const candidates = [
    inline && !inline.trim().startsWith('{') ? inline : '',
    env.GOOGLE_APPLICATION_CREDENTIALS || '',
    fileCfg.serviceAccountPath || '',
    path.join(__dirname, 'service-account.json'),
  ].filter(Boolean);
  for (const candidate of candidates) {
    const resolved = path.resolve(candidate);
    const json = readJsonFile(resolved);
    if (json && json.client_email && json.private_key) return json;
  }
  return null;
}

function loadConfig() {
  const fileCfg = readJsonFile(path.join(__dirname, 'config.json')) || {};
  const env = process.env;
  const mediaRoot = path.resolve(
    env.MEDIA_ROOT || fileCfg.mediaRoot || defaultMediaRoot()
  );
  return {
    port: toInt(env.PORT ?? fileCfg.port, 8787),
    host: env.HOST || fileCfg.host || '0.0.0.0',
    mediaRoot,
    firebaseProjectId: env.FIREBASE_PROJECT_ID || fileCfg.firebaseProjectId || 'm-outh',
    maxUploadBytes:
      toInt(env.MAX_UPLOAD_MB ?? fileCfg.maxUploadMb, 100) * 1024 * 1024,
    publicBaseUrl: (env.PUBLIC_BASE_URL || fileCfg.publicBaseUrl || '').replace(/\/+$/, ''),
    jwksUrl: env.FIREBASE_JWKS_URL || fileCfg.jwksUrl || DEFAULT_JWKS_URL,
    cloudflaredPath: findCloudflared(),
    firestoreDocPath:
      env.FIRESTORE_CONFIG_PATH || fileCfg.firestoreDocPath || 'appConfig/mediaServer',
    serviceAccount: loadServiceAccount(env, fileCfg),
    quotaBytesPerUser:
      toInt(env.QUOTA_MB_PER_USER ?? fileCfg.quotaMbPerUser, 0) * 1024 * 1024,
    heartbeatMs: toInt(env.HEARTBEAT_SECONDS ?? fileCfg.heartbeatSeconds, 300) * 1000,
    tunnelDisabled: env.TUNNEL_DISABLED === '1' || fileCfg.tunnelDisabled === true,
  };
}

const config = loadConfig();
const OBJECTS_DIR = path.join(config.mediaRoot, 'objects');
const META_DIR = path.join(config.mediaRoot, 'meta');

// --------------------------------------------------------------------------
// Small helpers
// --------------------------------------------------------------------------

function log(...args) {
  console.log(new Date().toISOString(), ...args);
}

function sendJson(res, status, body) {
  const raw = JSON.stringify(body);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(raw),
    'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff',
  });
  res.end(raw);
}

function base64url(input) {
  return Buffer.from(input).toString('base64url');
}

function b64urlJson(segment) {
  return JSON.parse(Buffer.from(segment, 'base64url').toString('utf8'));
}

function randomId() {
  // 24 random bytes -> 48 hex chars: unguessable capability.
  return crypto.randomBytes(24).toString('hex');
}

function objectPath(id) {
  return path.join(OBJECTS_DIR, id.slice(0, 2), id);
}

function metaPath(id) {
  return path.join(META_DIR, id.slice(0, 2), `${id}.json`);
}

/** Defensive check: id came from a regex, but never trust a path join. */
function safeResolve(base, relative) {
  const resolved = path.resolve(base, relative);
  if (resolved !== base && !resolved.startsWith(base + path.sep)) {
    throw new Error('path traversal blocked');
  }
  return resolved;
}

function sanitizeMime(raw) {
  const value = String(raw || '').split(';')[0].trim().toLowerCase();
  return /^[a-z0-9][a-z0-9.+-]*\/[a-z0-9][a-z0-9.+-]*$/.test(value)
    ? value
    : 'application/octet-stream';
}

// --------------------------------------------------------------------------
// Firebase ID token verification (RS256 against Google's JWKS)
// --------------------------------------------------------------------------

let jwks = { keys: new Map(), expiresAt: 0, fetchedAt: 0 };

async function refreshJwks() {
  jwks.fetchedAt = Date.now();
  const response = await fetch(config.jwksUrl, { signal: AbortSignal.timeout(15000) });
  if (!response.ok) throw new Error(`JWKS HTTP ${response.status}`);
  const data = await response.json();
  const keys = new Map();
  for (const jwk of data.keys || []) {
    if (jwk.kid && (jwk.kty === 'RSA')) keys.set(jwk.kid, crypto.createPublicKey({ key: jwk, format: 'jwk' }));
  }
  const cacheControl = response.headers.get('cache-control') || '';
  const maxAge = toInt((cacheControl.match(/max-age=(\d+)/) || [])[1], 3600);
  jwks = { keys, expiresAt: Date.now() + maxAge * 1000, fetchedAt: Date.now() };
}

async function signingKey(kid) {
  if (!kid) throw new Error('token has no kid');
  if (Date.now() > jwks.expiresAt || !jwks.keys.has(kid)) {
    // Unknown kid may be a key rotation: refetch, but not more than once/30s.
    if (Date.now() - jwks.fetchedAt > 30000 || !jwks.keys.has(kid)) {
      await refreshJwks();
    }
  }
  const key = jwks.keys.get(kid);
  if (!key) throw new Error('unknown signing key');
  return key;
}

/** Verifies signature, issuer, audience and lifetime. Throws on failure. */
async function verifyFirebaseIdToken(token) {
  const parts = String(token || '').split('.');
  if (parts.length !== 3) throw new Error('malformed token');
  const header = b64urlJson(parts[0]);
  const payload = b64urlJson(parts[1]);
  if (header.alg !== 'RS256') throw new Error('unexpected alg');

  const now = Math.floor(Date.now() / 1000);
  const expectedIss = `https://securetoken.google.com/${config.firebaseProjectId}`;
  if (payload.iss !== expectedIss) throw new Error('bad issuer');
  if (payload.aud !== config.firebaseProjectId) throw new Error('bad audience');
  if (!payload.sub || typeof payload.sub !== 'string') throw new Error('missing subject');
  if (typeof payload.exp !== 'number' || payload.exp <= now) throw new Error('expired');
  if (typeof payload.iat !== 'number' || payload.iat > now + 300) throw new Error('bad iat');

  const key = await signingKey(header.kid);
  const valid = crypto.verify(
    'RSA-SHA256',
    Buffer.from(`${parts[0]}.${parts[1]}`),
    key,
    Buffer.from(parts[2], 'base64url')
  );
  if (!valid) throw new Error('bad signature');
  return payload;
}

// --------------------------------------------------------------------------
// Firestore publishing (REST + service account, no firebase-admin needed)
// --------------------------------------------------------------------------

let cachedAccessToken = { token: '', expiresAt: 0 };
let warnedNoCredentials = false;

async function accessToken() {
  const sa = config.serviceAccount;
  if (!sa) throw new Error('no service account configured');
  if (cachedAccessToken.token && Date.now() < cachedAccessToken.expiresAt - 60_000) {
    return cachedAccessToken.token;
  }
  const now = Math.floor(Date.now() / 1000);
  const header = base64url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const claims = base64url(
    JSON.stringify({
      iss: sa.client_email,
      scope: GOOGLE_SCOPES,
      aud: sa.token_uri || 'https://oauth2.googleapis.com/token',
      iat: now,
      exp: now + 3600,
    })
  );
  const unsigned = `${header}.${claims}`;
  const signature = crypto.sign('RSA-SHA256', Buffer.from(unsigned), sa.private_key);
  const assertion = `${unsigned}.${base64url(signature)}`;
  const response = await fetch(sa.token_uri || 'https://oauth2.googleapis.com/token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body:
      'grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer&assertion=' +
      encodeURIComponent(assertion),
    signal: AbortSignal.timeout(15000),
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok || !data.access_token) {
    throw new Error(`token exchange failed (HTTP ${response.status}): ${data.error || ''}`);
  }
  cachedAccessToken = {
    token: data.access_token,
    expiresAt: Date.now() + (data.expires_in || 3600) * 1000,
  };
  return cachedAccessToken.token;
}

function toFirestoreFields(values) {
  const fields = {};
  for (const [key, value] of Object.entries(values)) {
    if (typeof value === 'string') fields[key] = { stringValue: value };
    else if (typeof value === 'boolean') fields[key] = { booleanValue: value };
    else if (typeof value === 'number') fields[key] = { integerValue: String(Math.trunc(value)) };
    else if (value instanceof Date) fields[key] = { timestampValue: value.toISOString() };
  }
  return fields;
}

/** Writes {baseUrl, updatedAt, online, mode, version} to the config doc. */
async function publishConfig(values) {
  if (!config.serviceAccount) {
    if (!warnedNoCredentials) {
      warnedNoCredentials = true;
      log('[firestore] no service account configured; base URL will NOT be published.');
      log('[firestore] set FIREBASE_SERVICE_ACCOUNT_JSON or GOOGLE_APPLICATION_CREDENTIALS.');
    }
    return false;
  }
  try {
    const token = await accessToken();
    const project = config.serviceAccount.project_id || config.firebaseProjectId;
    const docPath = config.firestoreDocPath.replace(/^\/+|\/+$/g, '');
    const fields = toFirestoreFields(values);
    const mask = Object.keys(fields)
      .map((k) => `updateMask.fieldPaths=${encodeURIComponent(k)}`)
      .join('&');
    const url =
      `https://firestore.googleapis.com/v1/projects/${encodeURIComponent(project)}` +
      `/databases/(default)/documents/${docPath}?${mask}`;
    const response = await fetch(url, {
      method: 'PATCH',
      headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ fields }),
      signal: AbortSignal.timeout(15000),
    });
    if (!response.ok) {
      const text = await response.text().catch(() => '');
      log(`[firestore] write failed HTTP ${response.status}: ${text.slice(0, 200)}`);
      return false;
    }
    log(`[firestore] published ${docPath}: ${values.baseUrl || '(no url)'} online=${values.online}`);
    return true;
  } catch (error) {
    log('[firestore] publish error:', error.message);
    return false;
  }
}

// --------------------------------------------------------------------------
// Upload state (optional per-user quota)
// --------------------------------------------------------------------------

const ownerBytes = new Map(); // uid -> bytes, only filled when quota is on

async function loadQuotaUsage() {
  if (config.quotaBytesPerUser <= 0) return;
  try {
    const shards = await fsp.readdir(META_DIR, { withFileTypes: true });
    for (const shard of shards) {
      if (!shard.isDirectory()) continue;
      const files = await fsp.readdir(path.join(META_DIR, shard.name));
      for (const file of files) {
        if (!file.endsWith('.json')) continue;
        try {
          const meta = JSON.parse(
            await fsp.readFile(path.join(META_DIR, shard.name, file), 'utf8')
          );
          if (meta.ownerUid) {
            ownerBytes.set(meta.ownerUid, (ownerBytes.get(meta.ownerUid) || 0) + (meta.size || 0));
          }
        } catch {
          // ignore corrupt metadata
        }
      }
    }
    log(`[quota] scanned ${ownerBytes.size} owners, quota ${config.quotaBytesPerUser} bytes/user`);
  } catch (error) {
    log('[quota] scan failed:', error.message);
  }
}

// --------------------------------------------------------------------------
// POST /upload
// --------------------------------------------------------------------------

async function handleUpload(req, res) {
  const header = req.headers.authorization || '';
  const token = header.startsWith('Bearer ') ? header.slice(7).trim() : '';
  if (!token) {
    req.resume();
    return sendJson(res, 401, { error: 'unauthorized', message: 'Missing Firebase ID token.' });
  }

  let user;
  try {
    user = await verifyFirebaseIdToken(token);
  } catch (error) {
    req.resume();
    log(`[upload] rejected token: ${error.message}`);
    return sendJson(res, 401, { error: 'unauthorized', message: 'Invalid or expired token.' });
  }

  if (config.quotaBytesPerUser > 0 && (ownerBytes.get(user.sub) || 0) >= config.quotaBytesPerUser) {
    req.resume();
    return sendJson(res, 429, { error: 'quota_exceeded', message: 'Upload quota reached.' });
  }

  let busboy;
  try {
    busboy = Busboy({
      headers: req.headers,
      limits: { fileSize: config.maxUploadBytes, files: 1, fields: 10, parts: 12 },
    });
  } catch {
    req.resume();
    return sendJson(res, 400, { error: 'bad_request', message: 'Expected multipart/form-data.' });
  }

  let finished = false;
  let tooLarge = false;
  let id = null;
  let tmpFile = null;
  let writeStream = null;
  let fileMime = 'application/octet-stream';
  let size = 0;
  const fields = {};

  const cleanupTmp = () => {
    if (tmpFile) {
      try {
        fs.rmSync(tmpFile, { force: true });
      } catch {
        // ignore
      }
      tmpFile = null;
    }
  };

  const fail = (status, body) => {
    if (finished) return;
    finished = true;
    cleanupTmp();
    try {
      req.unpipe();
    } catch {
      // ignore
    }
    req.resume();
    sendJson(res, status, body);
  };

  busboy.on('field', (name, value) => {
    if (Object.keys(fields).length < 10) fields[name] = String(value).slice(0, 200);
  });

  busboy.on('file', (name, file, info) => {
    if (id) {
      file.resume();
      return;
    }
    do {
      id = randomId();
    } while (fs.existsSync(objectPath(id)));
    fileMime = sanitizeMime(info.mimeType);
    const finalPath = objectPath(id);
    tmpFile = `${finalPath}.part-${process.pid}-${Date.now()}`;
    fs.mkdirSync(path.dirname(finalPath), { recursive: true });
    writeStream = fs.createWriteStream(tmpFile);
    file.on('data', (chunk) => {
      size += chunk.length;
    });
    file.on('limit', () => {
      tooLarge = true;
      file.unpipe(writeStream);
      writeStream.destroy();
      cleanupTmp();
      fail(413, { error: 'file_too_large', maxBytes: config.maxUploadBytes });
    });
    file.on('error', (error) => fail(400, { error: 'upload_failed', message: error.message }));
    writeStream.on('error', (error) => fail(500, { error: 'storage_error', message: error.message }));
    file.pipe(writeStream);
  });

  busboy.on('error', (error) => fail(400, { error: 'bad_request', message: error.message }));
  req.on('aborted', () => {
    cleanupTmp();
    finished = true;
  });

  busboy.on('close', async () => {
    if (finished) return;
    if (!id) return fail(400, { error: 'bad_request', message: 'Missing file field.' });
    if (tooLarge) return; // already answered
    finished = true;
    try {
      await new Promise((resolve, reject) => {
        if (!writeStream || writeStream.closed) return resolve();
        writeStream.on('close', resolve);
        writeStream.on('error', reject);
        writeStream.end();
      });
      if (size === 0) {
        cleanupTmp();
        return sendJson(res, 400, { error: 'empty_file' });
      }
      const finalPath = objectPath(id);
      fs.renameSync(tmpFile, finalPath);
      tmpFile = null;

      const durationMs = Math.max(0, toInt(fields.duration, 0));
      const meta = {
        id,
        mime: fileMime,
        size,
        durationMs: durationMs > 0 ? durationMs : undefined,
        ownerUid: user.sub,
        createdAt: Date.now(),
      };
      const metaFile = metaPath(id);
      fs.mkdirSync(path.dirname(metaFile), { recursive: true });
      fs.writeFileSync(metaFile, JSON.stringify(meta));

      if (config.quotaBytesPerUser > 0) {
        ownerBytes.set(user.sub, (ownerBytes.get(user.sub) || 0) + size);
      }
      log(`[upload] ${id} ${fileMime} ${size} bytes from ${user.sub}`);
      sendJson(res, 200, {
        id,
        url: `${currentBaseUrl}/m/${id}`,
        mime: fileMime,
        size,
        ...(meta.durationMs ? { duration: meta.durationMs } : {}),
      });
    } catch (error) {
      cleanupTmp();
      fail(500, { error: 'storage_error', message: error.message });
    }
  });

  req.pipe(busboy);
}

// --------------------------------------------------------------------------
// GET /m/:id  (public capability URL, Range support)
// --------------------------------------------------------------------------

function parseRange(header, size) {
  const match = /^bytes=(\d*)-(\d*)$/.exec(String(header || '').trim());
  if (!match) return null;
  let start = match[1] === '' ? null : Number(match[1]);
  let end = match[2] === '' ? null : Number(match[2]);
  if (start === null && end === null) return null;
  if (start === null) {
    // suffix range: last N bytes
    const suffix = end;
    if (!suffix || suffix <= 0) return { invalid: true };
    start = Math.max(0, size - suffix);
    end = size - 1;
  } else {
    if (end === null || end >= size) end = size - 1;
  }
  if (start > end || start >= size) return { invalid: true };
  return { start, end };
}

async function handleMedia(req, res, id) {
  const metaFile = metaPath(id);
  let meta;
  let stat;
  try {
    if (!ID_RE.test(id)) throw new Error('bad id');
    const filePath = safeResolve(OBJECTS_DIR, path.join(id.slice(0, 2), id));
    meta = JSON.parse(await fsp.readFile(safeResolve(META_DIR, path.join(id.slice(0, 2), `${id}.json`)), 'utf8'));
    stat = await fsp.stat(filePath);
    if (!stat.isFile()) throw new Error('not a file');
  } catch {
    return sendJson(res, 404, { error: 'not_found' });
  }

  const filePath = objectPath(id);
  const etag = `"${id}-${stat.size}"`;
  const headers = {
    'Content-Type': meta.mime || 'application/octet-stream',
    'Accept-Ranges': 'bytes',
    'Cache-Control': 'public, max-age=31536000, immutable',
    ETag: etag,
    'Last-Modified': stat.mtime.toUTCString(),
    'X-Content-Type-Options': 'nosniff',
    'Access-Control-Allow-Origin': '*',
    'Content-Disposition': 'inline',
  };

  if (req.headers['if-none-match'] === etag) {
    res.writeHead(304, headers);
    return res.end();
  }

  const range = req.headers.range ? parseRange(req.headers.range, stat.size) : null;
  if (range && range.invalid) {
    res.writeHead(416, { ...headers, 'Content-Range': `bytes */${stat.size}` });
    return res.end();
  }

  const start = range ? range.start : 0;
  const end = range ? range.end : stat.size - 1;
  const length = end - start + 1;
  const status = range ? 206 : 200;
  const responseHeaders = { ...headers, 'Content-Length': length };
  if (range) responseHeaders['Content-Range'] = `bytes ${start}-${end}/${stat.size}`;

  res.writeHead(status, responseHeaders);
  if (req.method === 'HEAD') return res.end();
  const stream = fs.createReadStream(filePath, { start, end });
  stream.on('error', () => {
    res.destroy();
  });
  req.on('close', () => stream.destroy());
  stream.pipe(res);
}

// --------------------------------------------------------------------------
// HTTP server
// --------------------------------------------------------------------------

let currentBaseUrl = config.publicBaseUrl || `http://localhost:${config.port}`;
let urlMode = config.publicBaseUrl ? 'fixed' : 'local';
let tunnelChild = null;
let shuttingDown = false;

const server = http.createServer((req, res) => {
  const started = Date.now();
  res.on('finish', () => {
    if (req.url !== '/health') {
      log(`${req.method} ${req.url.split('?')[0]} -> ${res.statusCode} (${Date.now() - started}ms)`);
    }
  });

  const pathname = (() => {
    try {
      return new URL(req.url, 'http://localhost').pathname;
    } catch {
      return '/';
    }
  })();

  if (req.method === 'GET' && pathname === '/health') {
    return sendJson(res, 200, {
      ok: true,
      service: 'mmusic-media',
      version: SERVER_VERSION,
      uptimeSec: Math.round(process.uptime()),
      baseUrl: currentBaseUrl,
      time: new Date().toISOString(),
    });
  }

  if (pathname.startsWith('/m/')) {
    if (req.method !== 'GET' && req.method !== 'HEAD') {
      res.setHeader('Allow', 'GET, HEAD');
      return sendJson(res, 405, { error: 'method_not_allowed' });
    }
    const id = pathname.slice(3);
    if (!ID_RE.test(id)) return sendJson(res, 404, { error: 'not_found' });
    return handleMedia(req, res, id);
  }

  if (pathname === '/upload') {
    if (req.method !== 'POST') {
      res.setHeader('Allow', 'POST');
      return sendJson(res, 405, { error: 'method_not_allowed' });
    }
    return handleUpload(req, res).catch((error) => {
      log('[upload] fatal:', error.message);
      if (!res.headersSent) sendJson(res, 500, { error: 'internal_error' });
      else res.destroy();
    });
  }

  // No directory listing: everything else is a plain 404.
  return sendJson(res, 404, { error: 'not_found' });
});

// --------------------------------------------------------------------------
// Cloudflare quick tunnel
// --------------------------------------------------------------------------

const TUNNEL_URL_RE = /https:\/\/[a-z0-9][a-z0-9-]*\.trycloudflare\.com/i;

function startTunnel() {
  return new Promise((resolve, reject) => {
    let child;
    try {
      child = spawn(
        config.cloudflaredPath,
        ['tunnel', '--url', `http://localhost:${config.port}`, '--no-autoupdate'],
        { windowsHide: true }
      );
    } catch (error) {
      return reject(error);
    }
    tunnelChild = child;
    let settled = false;
    let buffer = '';
    const timer = setTimeout(() => {
      if (!settled) {
        settled = true;
        reject(new Error('cloudflared did not produce a URL within 60s'));
      }
    }, 60000);

    const onData = (chunk) => {
      buffer += chunk.toString();
      const match = TUNNEL_URL_RE.exec(buffer);
      if (match && !settled) {
        settled = true;
        clearTimeout(timer);
        resolve(match[0].replace(/\/+$/, ''));
      }
      // keep the buffer bounded
      if (buffer.length > 20000) buffer = buffer.slice(-4000);
    };
    child.stdout.on('data', onData);
    child.stderr.on('data', onData);
    child.on('error', (error) => {
      if (!settled) {
        settled = true;
        clearTimeout(timer);
        reject(error);
      } else {
        log('[tunnel] error:', error.message);
      }
    });
    child.on('exit', (code) => {
      tunnelChild = null;
      if (!settled) {
        settled = true;
        clearTimeout(timer);
        reject(new Error(`cloudflared exited early (code ${code})`));
      } else if (!shuttingDown) {
        log(`[tunnel] cloudflared exited (code ${code}); restarting in 10s`);
        setTimeout(() => {
          if (!shuttingDown) ensureTunnel().catch((e) => log('[tunnel] restart failed:', e.message));
        }, 10000);
      }
    });
  });
}

async function ensureTunnel() {
  if (config.publicBaseUrl || shuttingDown) return;
  try {
    const url = await startTunnel();
    if (url !== currentBaseUrl) {
      currentBaseUrl = url;
      urlMode = 'tunnel';
      log(`[tunnel] public URL: ${url}`);
      await publishConfig({
        baseUrl: currentBaseUrl,
        updatedAt: new Date(),
        online: true,
        mode: urlMode,
        version: SERVER_VERSION,
      });
    }
  } catch (error) {
    log('[tunnel] unavailable:', error.message);
    log(`[tunnel] staying on local URL http://localhost:${config.port} (LAN only)`);
  }
}

function stopTunnel() {
  if (tunnelChild) {
    try {
      tunnelChild.kill();
    } catch {
      // ignore
    }
    tunnelChild = null;
  }
}

// --------------------------------------------------------------------------
// Boot + shutdown
// --------------------------------------------------------------------------

async function main() {
  fs.mkdirSync(OBJECTS_DIR, { recursive: true });
  fs.mkdirSync(META_DIR, { recursive: true });
  await loadQuotaUsage();

  await new Promise((resolve) => server.listen(config.port, config.host, resolve));
  log(`[server] listening on http://localhost:${config.port}`);
  log(`[server] media root: ${config.mediaRoot} (max upload ${config.maxUploadBytes} bytes)`);

  if (config.publicBaseUrl) {
    currentBaseUrl = config.publicBaseUrl;
    urlMode = 'fixed';
    log(`[server] fixed public URL: ${currentBaseUrl}`);
    await publishConfig({
      baseUrl: currentBaseUrl,
      updatedAt: new Date(),
      online: true,
      mode: urlMode,
      version: SERVER_VERSION,
    });
  } else if (config.tunnelDisabled) {
    log(`[server] tunnel disabled; local URL http://localhost:${config.port} (LAN only)`);
  } else {
    await ensureTunnel();
  }

  const heartbeat = setInterval(() => {
    publishConfig({
      baseUrl: currentBaseUrl,
      updatedAt: new Date(),
      online: true,
      mode: urlMode,
      version: SERVER_VERSION,
    }).catch(() => {});
  }, config.heartbeatMs);
  heartbeat.unref();

  const shutdown = async (signal) => {
    if (shuttingDown) return;
    shuttingDown = true;
    log(`[server] ${signal}: shutting down`);
    clearInterval(heartbeat);
    stopTunnel();
    if (config.publicBaseUrl || urlMode === 'tunnel') {
      await Promise.race([
        publishConfig({
          baseUrl: currentBaseUrl,
          updatedAt: new Date(),
          online: false,
          mode: urlMode,
          version: SERVER_VERSION,
        }),
        new Promise((resolve) => setTimeout(resolve, 3000)),
      ]);
    }
    server.close(() => process.exit(0));
    setTimeout(() => process.exit(0), 3000).unref();
  };
  process.on('SIGINT', () => shutdown('SIGINT'));
  process.on('SIGTERM', () => shutdown('SIGTERM'));
}

main().catch((error) => {
  console.error('[server] fatal:', error);
  process.exit(1);
});
