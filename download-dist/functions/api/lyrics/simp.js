// Same-origin proxy for SimpMusic lyrics (needs its UA header; CORS varies).
export async function onRequestGet(context) {
  const videoId = (new URL(context.request.url).searchParams.get("videoId") || "").trim();
  if (!/^[A-Za-z0-9_-]{11}$/.test(videoId)) {
    return Response.json({ error: "videoId tidak valid." }, { status: 400 });
  }
  try {
    const res = await fetch(`https://api-lyrics.simpmusic.org/v1/${videoId}`, {
      headers: { "user-agent": "SimpMusicLyrics/1.0", "accept": "application/json" },
    });
    return new Response(await res.text(), {
      status: res.status,
      headers: { "content-type": "application/json" },
    });
  } catch (e) {
    return Response.json({ error: String((e && e.message) || e) }, { status: 502 });
  }
}
