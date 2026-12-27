import { Innertube, UniversalCache, ClientType } from 'youtubei.js';

const videoId = process.argv[2] || 'lsMUy7tVKBc';
const yt = await Innertube.create({
  cache: new UniversalCache(false),
  generate_session_locally: true,
  client_type: ClientType.WEB_REMIX,
});
const info = await yt.getInfo(videoId);
const format = info.chooseFormat({ type: 'audio', quality: 'best' });
console.log('format:', format.mime_type, 'bitrate=', format.bitrate, 'methods:', ['toStream', 'download', 'toBuffer'].filter((m) => typeof format[m] === 'function').join(','));

async function sampleStream(name, makeStream) {
  try {
    const stream = await makeStream();
    let bytes = 0;
    const head = [];
    for await (const chunk of stream) {
      if (head.length < 16) head.push(...chunk.subarray(0, 16 - head.length));
      bytes += chunk.length;
      if (bytes > 300000) break;
    }
    try { stream.cancel?.(); } catch {}
    console.log(name, 'OK bytes>=', bytes, 'head:', [...head].map((b) => b.toString(16).padStart(2, '0')).join(' '),
      'ascii:', head.map((b) => (b >= 32 && b < 127 ? String.fromCharCode(b) : '.')).join(''));
  } catch (e) {
    console.log(name, 'ERROR', e.message);
  }
}

if (typeof format.toStream === 'function') {
  await sampleStream('format.toStream()', () => format.toStream());
}
await sampleStream('info.download({type:audio})', () => info.download({ type: 'audio', quality: 'best' }));
