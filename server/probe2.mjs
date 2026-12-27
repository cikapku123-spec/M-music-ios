import fs from 'node:fs';
import { Innertube, UniversalCache, ClientType } from 'youtubei.js';

const videoId = process.argv[2] || 'lsMUy7tVKBc';
const yt = await Innertube.create({
  cache: new UniversalCache(false),
  generate_session_locally: true,
  client_type: ClientType.WEB_REMIX,
});
const info = await yt.getInfo(videoId);
console.log('playability:', info.playability_status?.status, info.playability_status?.reason || '');
const format = info.chooseFormat({ type: 'audio', quality: 'best' });
console.log('format:', format && format.mime_type, 'bitrate=', format && format.bitrate, 'is_sabr=', format && format.is_sabr);
const stream = await info.download('audio');
const out = fs.createWriteStream(process.env.LOCALAPPDATA + '/Temp/opencode/probe-audio.bin');
let bytes = 0;
for await (const chunk of stream) {
  bytes += chunk.length;
  out.write(chunk);
}
out.end();
console.log('downloaded bytes:', bytes);
const head = fs.readFileSync(process.env.LOCALAPPDATA + '/Temp/opencode/probe-audio.bin').subarray(0, 16);
console.log('head hex:', [...head].map((b) => b.toString(16).padStart(2, '0')).join(' '), 'ascii:', [...head].map((b) => (b >= 32 && b < 127 ? String.fromCharCode(b) : '.')).join(''));
