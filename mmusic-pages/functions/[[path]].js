// Dynamic share page for public M-Music playlists (Cloudflare Pages Function).
// Serves per-playlist Open Graph tags so WhatsApp/Telegram previews show the
// playlist title, owner, and cover, then hands off to the app via mmusic://.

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

export async function onRequest(context) {
  const { request, env } = context;
  const url = new URL(request.url);
  const parts = url.pathname.split("/").filter(Boolean);
  if (parts.length < 3 || parts[0] !== "p") {
    return context.next();
  }
  const ownerUid = decodeURIComponent(parts[1]);
  const playlistId = decodeURIComponent(parts[2]);
  const appLink = `mmusic://playlist/${encodeURIComponent(ownerUid)}/${encodeURIComponent(playlistId)}-details`;
  const appLinkReal = `mmusic://playlist/${encodeURIComponent(ownerUid)}/${encodeURIComponent(playlistId)}`;
  void appLink;

  let name = "Playlist M-Music";
  let owner = "Pengguna M-Music";
  let cover = "https://mmusic-app.pages.dev/og-image.png";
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
      try {
        const songs = JSON.parse(fieldStr(f, "songsJson") || "[]");
        const first = Array.isArray(songs) ? songs.find((s) => s && s.thumbnail) : null;
        if (first) cover = String(first.thumbnail).replace("=w120-h120-l90-rj", "=w1200-h1200-l90-rj");
      } catch (e) { /* keep default cover */ }
    }
  } catch (e) { /* fall back to generic tags */ }

  const desc = `Ayo dengarkan playlist dari "${owner}" di M-Music sekarang!` +
    (count > 0 ? ` (${count} lagu)` : "");
  const canonical = `https://mmusic-app.pages.dev/p/${encodeURIComponent(ownerUid)}/${encodeURIComponent(playlistId)}`;
  const html = `<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="theme-color" content="#000000">
<link rel="icon" type="image/png" href="/favicon.png">
<link rel="apple-touch-icon" href="/favicon.png">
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
         display: flex; min-height: 100vh; margin: 0; align-items: center; justify-content: center; text-align: center; }
  .card { text-align: center; padding: 24px; max-width: 420px; }
  a.button { display: inline-block; margin-top: 16px; padding: 14px 28px; border-radius: 50px;
             background: #ffffff; color: #000000; font-weight: 700; text-decoration: none; font-size: 18px; }
  p { color: #b6b1c6; line-height: 1.5; }
  img.cover { width: 180px; height: 180px; object-fit: cover; border-radius: 16px; margin-bottom: 12px; }
</style>
</head>
<body>
<div class="card">
  <img class="cover" src="${esc(cover)}" alt="Cover playlist">
  <h1>${esc(name)}</h1>
  <p>${esc(desc)}</p>
  <a class="button" href="${esc(appLinkReal)}">Buka di M-Music</a>
  <p>Kalau tombol di atas tidak membuka aplikasi, pastikan M-Music sudah terinstall.</p>
</div>
<script>setTimeout(function () { window.location.href = ${JSON.stringify(appLinkReal)}; }, 400);</script>
</body>
</html>`;
  return new Response(html, {
    headers: { "content-type": "text/html; charset=utf-8" },
  });
}
