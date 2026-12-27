import fs from 'node:fs';
import { JSDOM } from 'jsdom';
globalThis.DOMParser = new JSDOM('').window.DOMParser;
const html = fs.readFileSync(new URL('../download-dist/app/index.html', import.meta.url), 'utf8');
const start = html.indexOf('function parseTtmlTime');
const end = html.indexOf('function stripNoobCredit');
eval(html.slice(start, end) + '\nglobalThis.__ttml = parseTtml;');
const sample = '<tt xmlns="http://www.w3.org/ns/ttml"><body><div>' +
  '<p begin="0:10.0" end="0:14.0"><span begin="0:10.0" end="0:11.0">Salahmu</span> <span begin="0:11.0" end="0:12.0">begini</span> <span begin="0:12.0" end="0:14.0">lagi</span></p>' +
  '<p begin="0:14.0" end="0:17.0"><span begin="0:14.0" end="0:15.0">Tanpamu,</span> <span begin="0:15.0" end="0:17.0">oh</span></p>' +
  '</div></body></tt>';
const lines = globalThis.__ttml(sample);
console.log(JSON.stringify(lines));
console.assert(lines && lines[0].text === 'Salahmu begini lagi', 'FAIL join line1');
console.assert(lines && lines[1].text === 'Tanpamu, oh', 'FAIL join line2');
console.log('TTML JOIN OK');
