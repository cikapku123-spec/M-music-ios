import { spawn } from 'node:child_process';

const chrome = 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe';
const proc = spawn(chrome, [
  '--headless=new', '--disable-gpu', '--no-sandbox', '--autoplay-policy=no-user-gesture-required',
  '--remote-debugging-port=9334',
  '--user-data-dir=' + process.env.LOCALAPPDATA + '/Temp/opencode/cdpprof10',
  '--window-size=1280,900',
  'about:blank',
], { stdio: 'ignore' });

async function getTarget() {
  for (let i = 0; i < 40; i++) {
    try {
      const r = await fetch('http://127.0.0.1:9334/json/list');
      const list = await r.json();
      const page = list.find((t) => t.type === 'page');
      if (page) return page;
    } catch {}
    await new Promise((r) => setTimeout(r, 500));
  }
  throw new Error('no target');
}

const target = await getTarget();
const ws = new WebSocket(target.webSocketDebuggerUrl);
await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
let idc = 0;
const pending = new Map();
ws.onmessage = (ev) => {
  const msg = JSON.parse(ev.data);
  if (msg.id && pending.has(msg.id)) { pending.get(msg.id)(msg); pending.delete(msg.id); return; }
  if (msg.method === 'Runtime.exceptionThrown') {
    const d = msg.params.exceptionDetails;
    console.log('PAGE EXCEPTION:', d.text, d.exception && d.exception.description ? String(d.exception.description).slice(0, 300) : '');
  }
  if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') {
    console.log('CONSOLE ERROR:', JSON.stringify(msg.params.args).slice(0, 300));
  }
};
function cmd(method, params = {}) {
  const id = ++idc;
  ws.send(JSON.stringify({ id, method, params }));
  return new Promise((res) => pending.set(id, res));
}
async function evalJs(expr) {
  const out = await cmd('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true });
  const r = out.result && out.result.result;
  if (out.result && out.result.exceptionDetails) return 'EXC: ' + JSON.stringify(out.result.exceptionDetails).slice(0, 300);
  return r && r.value;
}
await cmd('Page.enable');
await cmd('Runtime.enable');
await cmd('Page.navigate', { url: 'https://musicm.pages.dev/laguid/aku%20jatuh%20cinta/play/p79qykdYRro?v=cdp10' });
await new Promise((r) => setTimeout(r, 8000));
console.log('before click:', await evalJs(`JSON.stringify({
  viewSong: !!document.querySelector('#view-song.show'),
  title: document.querySelector('.titlerow h1')?.textContent || document.querySelector('.songview h1')?.textContent || null,
  artist: document.querySelector('.titlerow .artist')?.textContent || null,
  audioSrc: (document.getElementById('audio')||{}).src || null,
  playMode: window.playMode || null,
  current: window.current ? window.current.ytId : null
})`));
console.log('debug:', await evalJs(`JSON.stringify({
  path: location.pathname,
  hasFirebase: typeof window.firebase !== 'undefined',
  shown: [...document.querySelectorAll('.view.show')].map(v => v.id),
  songContentLen: (document.getElementById('songContent')||{}).innerHTML?.length,
  songContentHead: ((document.getElementById('songContent')||{}).innerHTML || '').slice(0, 120)
})`));
console.log('forcing route()…');
await evalJs(`window.route && window.route()`);
await new Promise((r) => setTimeout(r, 4000));
console.log('after manual route:', await evalJs(`JSON.stringify({
  shown: [...document.querySelectorAll('.view.show')].map(v => v.id),
  current: window.current ? window.current.ytId : null,
  songContentHead: ((document.getElementById('songContent')||{}).innerHTML || '').slice(0, 160)
})`));
console.log('clicking songToggle…');
await evalJs(`document.getElementById('songToggle') && document.getElementById('songToggle').click()`);
await new Promise((r) => setTimeout(r, 7000));
console.log('after click:', await evalJs(`JSON.stringify({
  playMode: window.playMode || null,
  audioPaused: document.getElementById('audio') ? document.getElementById('audio').paused : null,
  audioReadyState: document.getElementById('audio') ? document.getElementById('audio').readyState : null,
  audioSrcHost: document.getElementById('audio') && document.getElementById('audio').src ? document.getElementById('audio').src.slice(0, 90) : null,
  audioErr: document.getElementById('audio') && document.getElementById('audio').error ? document.getElementById('audio').error.message : null,
  lastPlayerState: window.lastPlayerState,
  songError: (document.getElementById('songError')||{}).textContent || null,
  ytframeSrc: (document.getElementById('ytframe')||{}).src || null,
  miniTitle: (document.getElementById('miniTitle')||{}).textContent || null
})`));
ws.close();
proc.kill();
process.exit(0);
