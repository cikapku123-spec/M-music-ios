// Dynamic share page for public M-Music playlists.
// Serves per-playlist Open Graph tags (title and description) with the
// M logo as the preview image, then hands off to the app via the mmusic://
// scheme. Deploy free (Cloudflare
// Workers free tier): npx wrangler login && npx wrangler deploy
// Optional secret: GOOGLE_API_KEY (the Firebase client API key).

function esc(s) {
  return String(s)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}

function fieldStr(fields, key) {
  const v = fields && fields[key];
  return v && v.stringValue ? v.stringValue : "";
}

const ASSETLINKS = JSON.stringify([
  {
    relation: ["delegate_permission/common.handle_all_urls"],
    target: {
      namespace: "android_app",
      package_name: "com.mmusic",
      sha256_cert_fingerprints: [
        "94:F0:4F:BB:8B:A0:8F:48:65:FF:C1:9B:90:7D:BD:FA:83:38:24:F7:C6:6A:AB:29:3D:B6:D2:7F:F8:88:53:E7",
      ],
    },
  },
]);

// InnerTube (YouTube Music) search proxy for the M-Music web app: the
// browser cannot call music.youtube.com directly (CORS), so the Worker
// forwards the same WEB_REMIX request InnerTubeX makes in the APK.
const YT_SEARCH_KEY = "AIzaSyC9XL3ZjWddXya6X74dZMBn68tPVfRcBkg";
async function handleYtSearch(request) {
  const cors = {
    "access-control-allow-origin": "*",
    "access-control-allow-methods": "POST, OPTIONS",
    "access-control-allow-headers": "content-type",
  };
  if (request.method === "OPTIONS") return new Response(null, { headers: cors });
  if (request.method !== "POST") {
    return Response.json({ error: "Metode tidak diizinkan." }, { status: 405, headers: cors });
  }
  let body = {};
  try { body = await request.json(); } catch (e) { /* fall through */ }
  const q = String(body.q || "").trim().slice(0, 120);
  if (!q) return Response.json({ error: "Query kosong." }, { status: 400, headers: cors });
  const payload = {
    context: {
      client: {
        clientName: "WEB_REMIX",
        clientVersion: "1.20250204.01.00",
        hl: "id",
        gl: "ID",
      },
    },
    query: q,
  };
  try {
    const res = await fetch(
      `https://music.youtube.com/youtubei/v1/search?key=${YT_SEARCH_KEY}&prettyPrint=false`,
      {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "user-agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0 Safari/537.36",
          "origin": "https://music.youtube.com",
          "referer": "https://music.youtube.com/",
        },
        body: JSON.stringify(payload),
      },
    );
    const text = await res.text();
    return new Response(text, {
      status: res.status,
      headers: { ...cors, "content-type": "application/json", "cache-control": "public, max-age=60" },
    });
  } catch (e) {
    return Response.json(
      { error: "Pencarian InnerTube gagal: " + String((e && e.message) || e) },
      { status: 502, headers: cors },
    );
  }
}

// Direct audio stream via public Piped instances (server-side extraction,
// like NewPipe's fallback in the APK). Returns a googlevideo audio URL the
// browser <audio> element can play without embed restrictions.
const PIPED_INSTANCES = [
  "https://piped.video",
  "https://pipedapi.kavin.rocks",
  "https://piped.adminforge.de",
  "https://piped.smnz.de",
  "https://watch.leptons.xyz",
  "https://pipedprojectire.reallyaweso.me",
];
async function handleYtAudio(request) {
  const cors = {
    "access-control-allow-origin": "https://musicm.pages.dev",
    "access-control-allow-methods": "GET, OPTIONS",
    "access-control-allow-headers": "content-type",
  };
  if (request.method === "OPTIONS") return new Response(null, { headers: cors });
  const url = new URL(request.url);
  const videoId = (url.searchParams.get("videoId") || "").trim();
  if (!/^[A-Za-z0-9_-]{11}$/.test(videoId)) {
    return Response.json({ error: "videoId tidak valid." }, { status: 400, headers: cors });
  }
  let lastErr = "";
  for (const inst of PIPED_INSTANCES) {
    try {
      const res = await fetch(`${inst}/api/v1/streams/${videoId}`, {
        signal: AbortSignal.timeout(9000),
        headers: { "user-agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0 Safari/537.36" },
      });
      if (!res.ok) { lastErr = `${inst} HTTP ${res.status}`; continue; }
      const data = await res.json();
      const audios = (data.audioStreams || []).filter((a) => a.url && (a.mimeType || "").startsWith("audio/"));
      if (!audios.length) { lastErr = `${inst}: tidak ada audio stream`; continue; }
      audios.sort((a, b) => (b.bitrate || 0) - (a.bitrate || 0));
      const best = audios[0];
      return Response.json(
        { url: best.url, mime: best.mimeType || "audio/mp4", bitrate: best.bitrate || 0, instance: inst },
        { headers: cors },
      );
    } catch (e) {
      lastErr = `${inst}: ${String((e && e.message) || e)}`;
    }
  }
  return Response.json(
    { error: `Tidak ada instance Piped yang berhasil. (${lastErr})` },
    { status: 502, headers: cors },
  );
}

async function handleYtBrowse(request) {
  const cors = {
    "access-control-allow-origin": "*",
    "access-control-allow-methods": "POST, OPTIONS",
    "access-control-allow-headers": "content-type",
  };
  if (request.method === "OPTIONS") return new Response(null, { headers: cors });
  if (request.method !== "POST") {
    return Response.json({ error: "Metode tidak diizinkan." }, { status: 405, headers: cors });
  }
  let body = {};
  try { body = await request.json(); } catch (e) { /* fall through */ }
  const browseId = String(body.browseId || "").trim().slice(0, 80);
  if (!/^[A-Za-z0-9_-]+$/.test(browseId)) {
    return Response.json({ error: "browseId tidak valid." }, { status: 400, headers: cors });
  }
  const payload = {
    context: {
      client: {
        clientName: "WEB_REMIX",
        clientVersion: "1.20250204.01.00",
        hl: "id",
        gl: "ID",
      },
    },
    browseId,
  };
  try {
    const res = await fetch(
      `https://music.youtube.com/youtubei/v1/browse?key=${YT_SEARCH_KEY}&prettyPrint=false`,
      {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "user-agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0 Safari/537.36",
          "origin": "https://music.youtube.com",
          "referer": "https://music.youtube.com/",
        },
        body: JSON.stringify(payload),
      },
    );
    const text = await res.text();
    return new Response(text, {
      status: res.status,
      headers: { ...cors, "content-type": "application/json", "cache-control": "public, max-age=60" },
    });
  } catch (e) {
    return Response.json(
      { error: "Browse InnerTube gagal: " + String((e && e.message) || e) },
      { status: 502, headers: cors },
    );
  }
}

// Lyrics provider proxies (BetterLyrics & SimpMusic send no CORS headers,
// so the browser cannot call them directly like the APK does).
async function handleLyricsBetter(request) {
  const cors = {
    "access-control-allow-origin": "*",
    "access-control-allow-methods": "GET, OPTIONS",
    "access-control-allow-headers": "content-type",
  };
  if (request.method === "OPTIONS") return new Response(null, { headers: cors });
  const qs = new URL(request.url).searchParams.toString();
  try {
    const res = await fetch(`https://api.betterlyrics.org/getLyrics?${qs}`, {
      headers: { "user-agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0 Safari/537.36" },
    });
    return new Response(await res.text(), {
      status: res.status,
      headers: { ...cors, "content-type": "application/json" },
    });
  } catch (e) {
    return Response.json({ error: String((e && e.message) || e) }, { status: 502, headers: cors });
  }
}
async function handleLyricsSimp(request) {
  const cors = {
    "access-control-allow-origin": "*",
    "access-control-allow-methods": "GET, OPTIONS",
    "access-control-allow-headers": "content-type",
  };
  if (request.method === "OPTIONS") return new Response(null, { headers: cors });
  const videoId = (new URL(request.url).searchParams.get("videoId") || "").trim();
  if (!/^[A-Za-z0-9_-]{11}$/.test(videoId)) {
    return Response.json({ error: "videoId tidak valid." }, { status: 400, headers: cors });
  }
  try {
    const res = await fetch(`https://api-lyrics.simpmusic.org/v1/${videoId}`, {
      headers: { "user-agent": "SimpMusicLyrics/1.0", "accept": "application/json" },
    });
    return new Response(await res.text(), {
      status: res.status,
      headers: { ...cors, "content-type": "application/json" },
    });
  } catch (e) {
    return Response.json({ error: String((e && e.message) || e) }, { status: 502, headers: cors });
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/api/lyrics/better") {
      return handleLyricsBetter(request);
    }
    if (url.pathname === "/api/lyrics/simp") {
      return handleLyricsSimp(request);
    }
    if (url.pathname === "/api/yt/search") {
      return handleYtSearch(request);
    }
    if (url.pathname === "/api/yt/browse") {
      return handleYtBrowse(request);
    }
    if (url.pathname === "/api/yt/audio") {
      return handleYtAudio(request);
    }
    if (url.pathname === "/.well-known/assetlinks.json") {
      return new Response(ASSETLINKS, {
        headers: { "content-type": "application/json" },
      });
    }
    const parts = url.pathname.split("/").filter(Boolean);
    if (["favicon.png", "logo.png", "og-image.png", "og-logo.png"].includes(parts[0] || "")) {
      return fetch(`https://m-outh.web.app/${parts[0]}`);
    }
    if (parts.length < 3 || parts[0] !== "p") {
      return Response.redirect("https://m-outh.web.app/", 302);
    }
    const ownerUid = decodeURIComponent(parts[1]);
    const playlistId = decodeURIComponent(parts[2]);
    const appLink = `mmusic://playlist/${encodeURIComponent(ownerUid)}/${encodeURIComponent(playlistId)}`;
    const canonical = `https://${url.host}/p/${encodeURIComponent(ownerUid)}/${encodeURIComponent(playlistId)}`;

    let name = "Playlist M-Music";
    let owner = "Pengguna M-Music";
    const cover = "https://m-outh.web.app/og-logo.png";
    let count = 0;
    try {
      const res = await fetch(
        `https://firestore.googleapis.com/v1/projects/m-outh/databases/(default)/documents/publicPlaylists/${encodeURIComponent(ownerUid + "_" + playlistId)}`,
        { headers: env.GOOGLE_API_KEY ? { "x-goog-api-key": env.GOOGLE_API_KEY } : {} },
      );
      if (res.ok) {
        const data = await res.json();
        const f = data.fields || {};
        name = fieldStr(f, "name") || name;
        owner = fieldStr(f, "ownerName") || owner;
        count = f.songCount && f.songCount.integerValue ? Number(f.songCount.integerValue) : 0;
      }
    } catch (e) { /* fall back to generic tags */ }

    const desc = `Ayo dengarkan playlist dari "${owner}" di M-Music sekarang!` +
      (count > 0 ? ` (${count} lagu)` : "");
    const html = `<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${esc(name)} - M-Music</title>
<meta property="og:type" content="music.playlist">
<meta property="og:site_name" content="M-Music">
<meta property="og:title" content="${esc(name)}">
<meta property="og:description" content="${esc(desc)}">
<meta property="og:image" content="${esc(cover)}">
<meta property="og:url" content="${esc(canonical)}">
<meta name="twitter:card" content="summary_large_image">
<meta name="twitter:title" content="${esc(name)}">
<meta name="twitter:description" content="${esc(desc)}">
<meta name="twitter:image" content="${esc(cover)}">
<style>
  body { font-family: system-ui, sans-serif; background: #0f0e13; color: #eceaff;
         display: flex; min-height: 100vh; margin: 0; align-items: center; justify-content: center; }
  .card { text-align: center; padding: 24px; max-width: 420px; }
  img.logo { width: 96px; height: 96px; margin-bottom: 8px; }
  a.button { display: inline-block; margin-top: 16px; padding: 14px 28px; border-radius: 50px;
             background: #b39dff; color: #1c1140; font-weight: 700; text-decoration: none; font-size: 18px; }
  p { color: #b6b1c6; line-height: 1.5; }
</style>
</head>
<body>
<div class="card">
  <img class="logo" src="/logo.png" alt="M-Music">
  <h1>${esc(name)}</h1>
  <p>${esc(desc)}</p>
  <a class="button" href="${esc(appLink)}">Buka di M-Music</a>
  <p>Kalau tombol di atas tidak membuka aplikasi, pastikan M-Music sudah terinstall.</p>
</div>
<script>setTimeout(function () { window.location.href = ${JSON.stringify(appLink)}; }, 400);</script>
</body>
</html>`;
    return new Response(html, {
      headers: { "content-type": "text/html; charset=utf-8" },
    });
  },
};
