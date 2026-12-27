'use strict';

/**
 * End-to-end test for the media server without any real Firebase credentials.
 *
 * It generates an RSA key pair, serves it as a local JWKS, points the server at
 * it (FIREBASE_JWKS_URL) and signs valid/forged Firebase-style ID tokens. Then
 * it exercises upload, download, Range, 401 and 413 paths over HTTP.
 *
 *   node test-media-server.js
 */

const http = require('http');
const crypto = require('crypto');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { spawn } = require('child_process');

const PROJECT_ID = 'test-project';
const MEDIA_ROOT = fs.mkdtempSync(path.join(os.tmpdir(), 'mmusic-media-test-'));

let passed = 0;
function check(name, condition, detail = '') {
  if (condition) {
    passed++;
    console.log(`  ok   ${name}`);
  } else {
    console.error(`  FAIL ${name}${detail ? ` (${detail})` : ''}`);
    process.exitCode = 1;
  }
}

function freePort() {
  return new Promise((resolve) => {
    const srv = http.createServer();
    srv.listen(0, '127.0.0.1', () => {
      const { port } = srv.address();
      srv.close(() => resolve(port));
    });
  });
}

function sleep(ms) {
  return new Promise((r) => setTimeout(r, ms));
}

function makeToken(privateKey, { kid, tamper = false, expired = false } = {}) {
  const now = Math.floor(Date.now() / 1000);
  const header = Buffer.from(JSON.stringify({ alg: 'RS256', typ: 'JWT', kid })).toString('base64url');
  const payload = Buffer.from(
    JSON.stringify({
      iss: `https://securetoken.google.com/${PROJECT_ID}`,
      aud: PROJECT_ID,
      sub: 'test-user-123',
      iat: expired ? now - 7200 : now,
      exp: expired ? now - 3600 : now + 3600,
    })
  ).toString('base64url');
  const unsigned = `${header}.${payload}`;
  const signature = crypto.sign('RSA-SHA256', Buffer.from(unsigned), privateKey).toString('base64url');
  return tamper ? `${unsigned}.${signature.slice(0, -4)}AAAA` : `${unsigned}.${signature}`;
}

async function main() {
  const { privateKey, publicKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
  const jwk = publicKey.export({ format: 'jwk' });
  const kid = 'test-key-1';

  const jwksServer = http.createServer((req, res) => {
    if (req.url === '/jwks') {
      res.writeHead(200, { 'Content-Type': 'application/json', 'Cache-Control': 'max-age=60' });
      res.end(JSON.stringify({ keys: [{ ...jwk, kid, alg: 'RS256', use: 'sig' }] }));
    } else {
      res.writeHead(404).end();
    }
  });
  const jwksPort = await freePort();
  await new Promise((r) => jwksServer.listen(jwksPort, '127.0.0.1', r));

  const port = await freePort();
  const child = spawn(process.execPath, [path.join(__dirname, 'server.js')], {
    env: {
      ...process.env,
      PORT: String(port),
      HOST: '127.0.0.1',
      MEDIA_ROOT,
      FIREBASE_PROJECT_ID: PROJECT_ID,
      FIREBASE_JWKS_URL: `http://127.0.0.1:${jwksPort}/jwks`,
      TUNNEL_DISABLED: '1',
      MAX_UPLOAD_MB: '1',
      FIREBASE_SERVICE_ACCOUNT_JSON: '',
      GOOGLE_APPLICATION_CREDENTIALS: '',
    },
    stdio: ['ignore', 'pipe', 'pipe'],
  });
  const logs = [];
  child.stdout.on('data', (d) => logs.push(d.toString()));
  child.stderr.on('data', (d) => logs.push(d.toString()));

  const base = `http://127.0.0.1:${port}`;
  try {
    let healthy = false;
    for (let i = 0; i < 75 && !healthy; i++) {
      try {
        const r = await fetch(`${base}/health`);
        healthy = r.ok;
      } catch {
        await sleep(200);
      }
    }
    check('GET /health responds', healthy, logs.join('').slice(-500));
    if (!healthy) return;

    const validToken = makeToken(privateKey, { kid });
    const payload = Buffer.from(crypto.randomBytes(4096)).toString('base64');
    const fileBytes = Buffer.from(payload);

    // 1. No token -> 401
    {
      const form = new FormData();
      form.append('file', new Blob([fileBytes], { type: 'text/plain' }), 'a.txt');
      const r = await fetch(`${base}/upload`, { method: 'POST', body: form });
      check('upload without token -> 401', r.status === 401, `got ${r.status}`);
    }

    // 2. Tampered token -> 401
    {
      const form = new FormData();
      form.append('file', new Blob([fileBytes], { type: 'text/plain' }), 'a.txt');
      const r = await fetch(`${base}/upload`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${makeToken(privateKey, { kid, tamper: true })}` },
        body: form,
      });
      check('upload with forged token -> 401', r.status === 401, `got ${r.status}`);
    }

    // 3. Expired token -> 401
    {
      const form = new FormData();
      form.append('file', new Blob([fileBytes], { type: 'text/plain' }), 'a.txt');
      const r = await fetch(`${base}/upload`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${makeToken(privateKey, { kid, expired: true })}` },
        body: form,
      });
      check('upload with expired token -> 401', r.status === 401, `got ${r.status}`);
    }

    // 4. Valid upload -> 200 JSON
    let uploaded;
    {
      const form = new FormData();
      form.append('file', new Blob([fileBytes], { type: 'text/plain' }), 'hello.txt');
      form.append('duration', '1234');
      const r = await fetch(`${base}/upload`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${validToken}` },
        body: form,
      });
      uploaded = await r.json().catch(() => ({}));
      check('upload with valid token -> 200', r.status === 200, JSON.stringify(uploaded));
      check('upload returns 48-hex id', /^[a-f0-9]{48}$/.test(uploaded.id || ''), uploaded.id);
      check('upload returns public url', (uploaded.url || '').endsWith(`/m/${uploaded.id}`), uploaded.url);
      check('upload returns mime/size/duration',
        uploaded.mime === 'text/plain' && uploaded.size === fileBytes.length && uploaded.duration === 1234,
        JSON.stringify(uploaded));
    }

    // 5. Download the file back
    {
      const r = await fetch(uploaded.url);
      const body = Buffer.from(await r.arrayBuffer());
      check('GET /m/:id -> 200', r.status === 200, `got ${r.status}`);
      check('served bytes match', body.equals(fileBytes));
      check('content-type preserved', r.headers.get('content-type') === 'text/plain', r.headers.get('content-type'));
      check('long cache header', /max-age=31536000/.test(r.headers.get('cache-control') || ''));
      check('range advertised', r.headers.get('accept-ranges') === 'bytes');
    }

    // 6. Range request -> 206
    {
      const r = await fetch(uploaded.url, { headers: { Range: 'bytes=10-19' } });
      const body = Buffer.from(await r.arrayBuffer());
      check('Range -> 206', r.status === 206, `got ${r.status}`);
      check('Range content-range', r.headers.get('content-range') === `bytes 10-19/${fileBytes.length}`);
      check('Range bytes match', body.equals(fileBytes.subarray(10, 20)));
    }

    // 7. Invalid range -> 416
    {
      const r = await fetch(uploaded.url, { headers: { Range: `bytes=${fileBytes.length + 10}-` } });
      check('invalid Range -> 416', r.status === 416, `got ${r.status}`);
    }

    // 8. Unknown / malformed id -> 404 (no listing, no traversal)
    {
      const r1 = await fetch(`${base}/m/${'0'.repeat(48)}`);
      const r2 = await fetch(`${base}/m/..%2f..%2fserver.js`);
      const r3 = await fetch(`${base}/m/`);
      const r4 = await fetch(`${base}/objects/`);
      check('unknown id -> 404', r1.status === 404, `got ${r1.status}`);
      check('traversal id -> 404', r2.status === 404, `got ${r2.status}`);
      check('empty media path -> 404', r3.status === 404, `got ${r3.status}`);
      check('no directory listing -> 404', r4.status === 404, `got ${r4.status}`);
    }

    // 9. Oversized upload -> 413 (limit is 1 MB in this test)
    {
      const big = Buffer.alloc(1024 * 1024 + 512, 7);
      const form = new FormData();
      form.append('file', new Blob([big], { type: 'application/octet-stream' }), 'big.bin');
      const r = await fetch(`${base}/upload`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${validToken}` },
        body: form,
      });
      check('oversized upload -> 413', r.status === 413, `got ${r.status}`);
    }
  } finally {
    child.kill();
    jwksServer.close();
    await sleep(300);
    fs.rmSync(MEDIA_ROOT, { recursive: true, force: true });
    console.log(`\n${passed} checks passed${process.exitCode ? ' (with failures)' : ''}`);
  }
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
