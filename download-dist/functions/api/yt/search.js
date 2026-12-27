// Same-origin InnerTube (YouTube Music) search proxy for the web app.
// Forwards the WEB_REMIX search request InnerTubeX makes, avoiding CORS
// and third-party worker-subdomain blocks in the browser.
const YT_SEARCH_KEY = "AIzaSyC9XL3ZjWddXya6X74dZMBn68tPVfRcBkg";

export async function onRequestPost(context) {
  let body = {};
  try { body = await context.request.json(); } catch (e) { /* fall through */ }
  const q = String(body.q || "").trim().slice(0, 120);
  if (!q) {
    return Response.json({ error: "Query kosong." }, { status: 400 });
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
      headers: {
        "content-type": "application/json",
        "cache-control": "public, max-age=60",
      },
    });
  } catch (e) {
    return Response.json(
      { error: "Pencarian InnerTube gagal: " + String((e && e.message) || e) },
      { status: 502 },
    );
  }
}
