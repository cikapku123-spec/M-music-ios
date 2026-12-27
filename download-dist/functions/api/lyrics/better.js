// Same-origin proxy for BetterLyrics (no CORS headers upstream).
export async function onRequestGet(context) {
  const qs = new URL(context.request.url).searchParams.toString();
  try {
    const res = await fetch(`https://api.betterlyrics.org/getLyrics?${qs}`, {
      headers: {
        "user-agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0 Safari/537.36",
      },
    });
    return new Response(await res.text(), {
      status: res.status,
      headers: { "content-type": "application/json" },
    });
  } catch (e) {
    return Response.json({ error: String((e && e.message) || e) }, { status: 502 });
  }
}
