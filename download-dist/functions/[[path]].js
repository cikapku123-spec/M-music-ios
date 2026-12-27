// Serves the web app (download-dist/app/index.html) for app routes while
// preserving the requested URL, so the SPA router can read /laguid/…/play/…,
// /home, /search, /playlist/…, /library and /akun from location.pathname.
// (A _redirects 200 rewrite changed the browser URL to /app/, breaking routing;
//  ASSETS.fetch also returns a canonical redirect to /app/, which we unwrap
//  server-side so the browser never leaves the app-route URL.)
// Song pages (/laguid/<slug>/play/<videoId>) get per-song Open Graph tags so
// WhatsApp and other chat apps preview the song name and its cover.
const APP_PREFIXES = ["/home", "/search", "/playlist", "/library", "/akun", "/laguid/"];

function escHtml(s) {
  return String(s || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function titleFromSlug(slug) {
  let s = slug;
  try {
    s = decodeURIComponent(slug);
  } catch (e) {}
  s = s.replace(/[-_]+/g, " ").trim();
  return s.replace(/\b\p{L}/gu, (c) => c.toUpperCase()) || "Lagu";
}

async function songMeta(videoId, slug) {
  const fallbackTitle = titleFromSlug(slug);
  const meta = {
    title: fallbackTitle,
    artist: "",
    image: `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`,
  };
  try {
    const u = `https://www.youtube.com/oembed?url=${encodeURIComponent(
      `https://www.youtube.com/watch?v=${videoId}`,
    )}&format=json`;
    const res = await fetch(u, { signal: AbortSignal.timeout(2500) });
    if (res.ok) {
      const j = await res.json();
      if (j.title) meta.title = j.title;
      // YouTube Music auto-channels are named "<Artist> - Topic".
      if (j.author_name) meta.artist = String(j.author_name).replace(/\s*-\s*Topic$/i, "");
    }
  } catch (e) {}
  return meta;
}

function injectSongMeta(html, meta, canonical) {
  const title = meta.artist ? `${meta.title} · ${meta.artist}` : meta.title;
  const desc = meta.artist
    ? `Putar “${meta.title}” oleh ${meta.artist} di M-Music.`
    : `Putar “${meta.title}” di M-Music.`;
  const tags = [
    `<meta property="og:type" content="music.song">`,
    `<meta property="og:site_name" content="M-Music">`,
    `<meta property="og:title" content="${escHtml(title)}">`,
    `<meta property="og:description" content="${escHtml(desc)}">`,
    `<meta property="og:image" content="${escHtml(meta.image)}">`,
    `<meta property="og:image:alt" content="${escHtml(meta.title)}">`,
    `<meta property="og:url" content="${escHtml(canonical)}">`,
    `<meta name="twitter:card" content="summary_large_image">`,
    `<meta name="twitter:title" content="${escHtml(title)}">`,
    `<meta name="twitter:image" content="${escHtml(meta.image)}">`,
    `<meta name="description" content="${escHtml(desc)}">`,
    `<title>${escHtml(title)}</title>`,
  ].join("\n");
  // Drop the generic app meta/title, then insert the song ones.
  let out = html
    .replace(/<meta property="og:(type|site_name|title|description|image)"[^>]*>\n?/g, "")
    .replace(/<meta name="description"[^>]*>\n?/, "")
    .replace(/<title>[^<]*<\/title>/, "");
  out = out.replace("</head>", tags + "\n</head>");
  return out;
}

export async function onRequest(context) {
  const url = new URL(context.request.url);
  const p = url.pathname;
  const isAppRoute = APP_PREFIXES.some((r) => p === r || p.startsWith(r.endsWith("/") ? r : r + "/"));
  if (isAppRoute) {
    const assetUrl = new URL(context.request.url);
    assetUrl.pathname = "/app/index.html";
    assetUrl.search = "";
    let res = await context.env.ASSETS.fetch(new Request(assetUrl, context.request));
    let hops = 0;
    while (res.status >= 300 && res.status < 400 && hops < 5) {
      const loc = res.headers.get("location");
      if (!loc) break;
      const nextUrl = new URL(loc, context.request.url);
      res = await context.env.ASSETS.fetch(new Request(nextUrl, context.request));
      hops++;
    }
    const songMatch = p.match(/^\/laguid\/(.+)\/play\/([A-Za-z0-9_-]+)\/?$/);
    if (songMatch && res.ok) {
      const meta = await songMeta(songMatch[2], songMatch[1]);
      const html = injectSongMeta(await res.text(), meta, url.origin + p);
      const headers = new Headers(res.headers);
      headers.delete("content-length");
      headers.delete("etag");
      headers.set("content-type", "text/html; charset=utf-8");
      headers.set("cache-control", "public, max-age=300");
      return new Response(html, { status: 200, headers });
    }
    if (res.status >= 300 && res.status < 400) {
      return new Response(await res.text(), {
        status: 200,
        headers: { "content-type": "text/html; charset=utf-8" },
      });
    }
    return res;
  }
  return context.next();
}
