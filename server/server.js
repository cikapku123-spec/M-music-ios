// M-Music web audio server: resolves a YouTube videoId to a direct audio
// stream with yt-dlp (same extraction family as NewPipe's fallback in the
// APK) and proxies the bytes, so browser playback is not subject to embed
// restrictions or IP-bound stream URLs.
//
//   GET /health                  -> { ok: true }
//   GET /stream?videoId=XXXXXXXX -> audio/mp4|webm bytes (Range supported)
//
// Run:  node server.js          (PORT env, default 8787; yt-dlp.exe alongside)
import http from 'node:http';
import { execFile } from 'node:child_process';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const PORT = process.env.PORT || 8787;
const here = path.dirname(fileURLToPath(import.meta.url));
const YTDLP = path.join(here, 'yt-dlp.exe');

const urlCache = new Map(); // videoId -> { at, url }

function resolveAudioUrl(videoId) {
  const hit = urlCache.get(videoId);
  if (hit && Date.now() - hit.at < 20 * 60 * 1000) return Promise.resolve(hit.url);
  return new Promise((resolve, reject) => {
    execFile(
      YTDLP,
      ['-g', '--no-playlist', '--no-warnings', '-f', 'bestaudio[ext=m4a]/bestaudio',
        `https://www.youtube.com/watch?v=${videoId}`],
      { timeout: 120000, maxBuffer: 4 * 1024 * 1024 },
      (err, stdout) => {
        if (err) return reject(new Error(String(err.message || err).slice(0, 300)));
        const line = String(stdout).split(/\r?\n/).map((s) => s.trim()).find((s) => s.startsWith('http'));
        if (!line) return reject(new Error('yt-dlp tidak mengembalikan URL audio.'));
        urlCache.set(videoId, { at: Date.now(), url: line });
        resolve(line);
      },
    );
  });
}

const server = http.createServer(async (req, res) => {
  // A client that disconnects mid-stream must not take the server down.
  req.on('error', () => {});
  res.on('error', () => {});
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'content-type, range');
  res.setHeader('Access-Control-Expose-Headers', 'content-length, content-range, accept-ranges');
  if (req.method === 'OPTIONS') { res.writeHead(204); return res.end(); }

  const url = new URL(req.url, 'http://localhost');
  try {
    if (url.pathname === '/health') {
      res.writeHead(200, { 'content-type': 'application/json' });
      return res.end(JSON.stringify({ ok: true, service: 'mmusic-audio' }));
    }
    if (url.pathname === '/stream') {
      const videoId = (url.searchParams.get('videoId') || '').trim();
      if (!/^[A-Za-z0-9_-]{11}$/.test(videoId)) {
        res.writeHead(400, { 'content-type': 'application/json' });
        return res.end(JSON.stringify({ error: 'videoId tidak valid' }));
      }
      const clientRange = req.headers.range;
      const headers = {
        'user-agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0 Safari/537.36',
        // googlevideo rejects plain GETs; always ask for a byte range and
        // turn the reply into a normal 200 when the client sent no Range.
        range: clientRange || 'bytes=0-',
      };
      let audioUrl = await resolveAudioUrl(videoId);
      let upstream = await fetch(audioUrl, { headers });
      if (upstream.status === 403 || upstream.status === 410) {
        // Cached googlevideo URL expired: resolve a fresh one and retry once.
        urlCache.delete(videoId);
        audioUrl = await resolveAudioUrl(videoId);
        upstream = await fetch(audioUrl, { headers });
      }
      if (!upstream.ok && upstream.status !== 206) {
        console.error(`stream ${videoId}: upstream ${upstream.status}`);
        res.writeHead(502, { 'content-type': 'application/json' });
        return res.end(JSON.stringify({ error: `Upstream audio HTTP ${upstream.status}` }));
      }
      const respHeaders = {
        'content-type': upstream.headers.get('content-type') || 'audio/mp4',
        'accept-ranges': 'bytes',
      };
      const len = upstream.headers.get('content-length');
      const range = upstream.headers.get('content-range');
      let status = upstream.status;
      if (!clientRange && range) {
        // "bytes 0-…/total" -> serve the whole stream as 200 with the total
        // length, so <audio> knows the duration and its progress bar works.
        const total = parseInt(String(range).split('/')[1], 10);
        if (total > 0) respHeaders['content-length'] = String(total);
        else if (len) respHeaders['content-length'] = len;
        status = 200;
      } else {
        if (len) respHeaders['content-length'] = len;
        if (range) respHeaders['content-range'] = range;
      }
      if (req.method === 'HEAD') {
        res.writeHead(status, respHeaders);
        return res.end();
      }
      res.writeHead(status, respHeaders);
      if (upstream.body) {
        try {
          for await (const chunk of upstream.body) {
            if (res.destroyed || res.writableEnded) break;
            res.write(chunk);
          }
        } catch (streamErr) {
          // Client went away (or upstream stalled): stop quietly.
        }
      }
      if (!res.destroyed) res.end();
      return;
    }
    res.writeHead(404, { 'content-type': 'application/json' });
    res.end(JSON.stringify({ error: 'not found' }));
  } catch (e) {
    if (!res.headersSent) res.writeHead(502, { 'content-type': 'application/json' });
    res.end(JSON.stringify({ error: String((e && e.message) || e) }));
  }
});

process.on('uncaughtException', (e) => console.error('uncaught:', e && e.message));
process.on('unhandledRejection', (e) => console.error('unhandled:', e && e.message));
server.on('clientError', (e, socket) => { try { socket.destroy(); } catch (x) {} });

server.listen(PORT, () => {
  console.log(`mmusic-audio listening on http://localhost:${PORT}`);
});
