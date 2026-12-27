import { Innertube, UniversalCache, ClientType } from 'youtubei.js';

const videoId = process.argv[2] || 'lsMUy7tVKBc';
const clients = [
  ['ANDROID_VR', ClientType.ANDROID_VR],
  ['WEB_REMIX', ClientType.WEB_REMIX],
  ['IOS', ClientType.IOS],
  ['ANDROID', ClientType.ANDROID],
  ['WEB', ClientType.WEB],
];

for (const [name, ct] of clients) {
  try {
    const yt = await Innertube.create({
      cache: new UniversalCache(false),
      generate_session_locally: true,
      client_type: ct,
    });
    const info = await yt.getInfo(videoId);
    const formats = (info.streaming_data && info.streaming_data.adaptive_formats) || [];
    const audios = formats.filter((f) => (f.mime_type || '').startsWith('audio/'));
    let line = `${name}: playability=${info.playability_status?.status} adaptive=${formats.length} audio=${audios.length}`;
    if (audios.length) {
      const best = audios.sort((a, b) => (b.bitrate || 0) - (a.bitrate || 0))[0];
      line += ` mime=${best.mime_type} hasUrl=${!!best.url} hasCipher=${!!best.signature_cipher}`;
      try {
        const url = best.url || (best.decipher ? await best.decipher(yt.session.player) : null);
        line += ` finalUrl=${url ? url.slice(0, 60) + '…' : 'NONE'}`;
      } catch (e) {
        line += ` decipherErr=${e.message}`;
      }
    }
    console.log(line);
  } catch (e) {
    console.log(`${name}: ERROR ${e.message}`);
  }
}
