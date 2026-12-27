import { spawn } from 'node:child_process';

const chrome = 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe';
const proc = spawn(chrome, [
  '--headless=new', '--disable-gpu', '--no-sandbox', '--autoplay-policy=no-user-gesture-required',
  '--remote-debugging-port=9335',
  '--user-data-dir=' + process.env.LOCALAPPDATA + '/Temp/opencode/cdpprof12',
  '--window-size=1280,900',
  'about:blank',
], { stdio: 'ignore' });

async function getTarget() {
  for (let i = 0; i < 40; i++) {
    try {
      const r = await fetch('http://127.0.0.1:9335/json/list');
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
await cmd('Page.navigate', { url: 'https://musicm.pages.dev/laguid/jiwa%20yang%20bersedih/play/MUZxZVcZAVA?v=cdp12' });
await new Promise((r) => setTimeout(r, 9000));
console.log('before:', await evalJs(`JSON.stringify({
  viewSong: !!document.querySelector('#view-song.show'),
  title: document.querySelector('.titlerow h1')?.textContent || null,
  toggleIcon: (document.getElementById('songToggleImg')||{}).src?.split('/').pop() || null,
  audioSrc: (document.getElementById('audio')||{}).src?.slice(0,80) || null,
  audioPaused: (document.getElementById('audio')||{}).paused,
  playMode: window.playMode || null
})`));
await evalJs(`window.__tu=0; document.getElementById('audio').addEventListener('timeupdate', function(){ window.__tu++; }); 1`);
console.log('clicking play…');
await evalJs(`document.getElementById('songToggle').click()`);
await new Promise((r) => setTimeout(r, 8000));
console.log('after 8s:', await evalJs(`JSON.stringify({
  playMode: window.playMode,
  paused: document.getElementById('audio').paused,
  currentTime: Math.round(document.getElementById('audio').currentTime*10)/10,
  duration: document.getElementById('audio').duration,
  readyState: document.getElementById('audio').readyState,
  timeupdateFires: window.__tu,
  songCur: (document.getElementById('songCur')||{}).textContent,
  progWidth: (document.getElementById('songProgFill')||{}).style?.width,
  toggleIcon: (document.getElementById('songToggleImg')||{}).src?.split('/').pop(),
  songErr: (document.getElementById('songError')||{}).textContent || null,
  ytframe: (document.getElementById('ytframe')||{}).src?.slice(0,80) || null
})`));
await new Promise((r) => setTimeout(r, 4000));
console.log('after 12s:', await evalJs(`JSON.stringify({
  currentTime: Math.round(document.getElementById('audio').currentTime*10)/10,
  timeupdateFires: window.__tu,
  songCur: (document.getElementById('songCur')||{}).textContent,
  progWidth: (document.getElementById('songProgFill')||{}).style?.width
})`));
ws.close();
proc.kill();
process.exit(0);
