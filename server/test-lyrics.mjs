import fs from 'node:fs';
globalThis.fetch = async (url) => {
  const u = String(url);
  let file = null;
  if (u.includes('limusic')) file = 'limusic-rossa.json';
  else if (u.includes('simp')) file = 'simp-aku.json';
  if (!file) return { ok: false, json: async () => null };
  const data = JSON.parse(fs.readFileSync(process.env.LOCALAPPDATA + '/Temp/opencode/' + file, 'utf8'));
  return { ok: true, json: async () => data };
};
const html = fs.readFileSync(new URL('../download-dist/app/index.html', import.meta.url), 'utf8');
const start = html.indexOf('function lrcTime');
const end = html.indexOf('function fetchLyrics(t)');
eval(html.slice(start, end) + '\nglobalThis.__lim = tryLimusic; globalThis.__simp = trySimpMusic;');

const lim = await globalThis.__lim({ ytId: '9PR20fdlxho', title: 'Tak Sanggup Lagi', artist: 'Rossa' });
console.log('LIMUSIC:', lim ? lim.provider : null, 'lines:', lim ? lim.lines.length : 0);
if (lim) {
  const l0 = lim.lines[0];
  const joined = l0.words.map((w) => w.text + (w.trail ? ' ' : '')).join('').trim();
  console.log(' line0 text:', JSON.stringify(l0.text), '| joined words:', JSON.stringify(joined));
}
const simp = await globalThis.__simp({ ytId: 'p79qykdYRro', title: 'Aku Jatuh Cinta', artist: 'Raden Rakha, Basmalah' }, 0);
console.log('SIMPMUSIC:', simp ? simp.provider : null, 'lines:', simp ? simp.lines.length : 0);
if (simp) {
  simp.lines.slice(0, 3).forEach((l) => console.log(' ', JSON.stringify(l.text), '| words:', (l.words || []).length));
}
console.assert(lim && lim.lines[0].text === 'Setelah sekian lama', 'FAIL limusic line0');
console.assert(simp && simp.lines[0].text === 'Aku jatuh cinta', 'FAIL simp line0');
console.log('LYRICS CHAIN OK');
