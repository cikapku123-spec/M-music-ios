import { spawn } from 'node:child_process';

const chrome = 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe';
const proc = spawn(chrome, [
  '--headless=new', '--disable-gpu', '--no-sandbox',
  '--remote-debugging-port=9333',
  '--user-data-dir=' + process.env.LOCALAPPDATA + '/Temp/opencode/cdpprof1',
  '--window-size=1440,900',
  'about:blank',
], { stdio: 'ignore' });

async function getTarget() {
  for (let i = 0; i < 40; i++) {
    try {
      const r = await fetch('http://127.0.0.1:9333/json/list');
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
  if (msg.id && pending.has(msg.id)) {
    pending.get(msg.id)(msg);
    pending.delete(msg.id);
  }
};
function cmd(method, params = {}) {
  const id = ++idc;
  ws.send(JSON.stringify({ id, method, params }));
  return new Promise((res) => pending.set(id, res));
}
await cmd('Page.enable');
await cmd('Runtime.enable');
await cmd('Page.navigate', { url: 'https://musicm.pages.dev/home?v=cdp1' });
await new Promise((r) => setTimeout(r, 9000));
const out = await cmd('Runtime.evaluate', {
  expression: `JSON.stringify({
    imgs: [...document.images].map(i => ({
      cls: i.className, src: i.getAttribute('src'),
      w: Math.round(i.getBoundingClientRect().width),
      h: Math.round(i.getBoundingClientRect().height),
      csW: getComputedStyle(i).width
    })).filter(x => x.w > 200),
    loginVisible: !!document.querySelector('#view-login.show'),
    bodyChildren: [...document.body.children].map(e => e.tagName + '.' + (e.className || '') + ':' + Math.round(e.getBoundingClientRect().width) + 'x' + Math.round(e.getBoundingClientRect().height))
  })`,
  returnByValue: true,
});
console.log(JSON.stringify(out.result && out.result.result && out.result.result.value || out, null, 1).slice(0, 3000));
ws.close();
proc.kill();
process.exit(0);
