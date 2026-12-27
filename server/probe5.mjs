import { Innertube, UniversalCache, ClientType } from 'youtubei.js';
import potGenerator from 'youtube-po-token-generator';

const generate = potGenerator.generate || potGenerator.default || potGenerator;
const videoId = process.argv[2] || 'lsMUy7tVKBc';

const session = await generate();
console.log('poToken generated:', !!(session && session.poToken), 'visitorData len:', (session && session.visitorData || '').length);

const yt = await Innertube.create({
  cache: new UniversalCache(false),
  generate_session_locally: false,
  visitor_data: session.visitorData,
  po_token: session.poToken,
  client_type: ClientType.WEB_REMIX,
});
const info = await yt.getInfo(videoId);
console.log('playability:', info.playability_status?.status);
const format = info.chooseFormat({ type: 'audio', quality: 'best' });
console.log('format:', format && format.mime_type, 'bitrate=', format && format.bitrate, 'hasUrl=', !!(format && format.url));

const stream = await yt.download(videoId, { type: 'audio', quality: 'best' });
let bytes = 0;
const head = [];
for await (const chunk of stream) {
  if (head.length < 16) head.push(...chunk.subarray(0, 16 - head.length));
  bytes += chunk.length;
  if (bytes > 300000) break;
}
try { stream.cancel?.(); } catch {}
console.log('SABR STREAM OK bytes>=', bytes, 'head:', [...head].map((b) => b.toString(16).padStart(2, '0')).join(' '),
  'ascii:', head.map((b) => (b >= 32 && b < 127 ? String.fromCharCode(b) : '.')).join(''));
