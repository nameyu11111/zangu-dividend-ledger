/* 攒股收息账本 · 离线壳 v9
   目标：无论网络多差，打开就是 App，绝不把 Chrome 的错误页甩给用户。
   - 导航请求：网络优先，6 秒没响应才回落缓存（原来 2.5 秒，弱网下会频繁吐旧版）
   - 缓存按 URL 搜不到时忽略查询串再找一次（?sharecode / &v= 都能命中）
   - 实在没有缓存，返回一个自带「重试」的好看离线页
*/
const SC = self.location.search || '';
const CACHE = 'zangu-v9';
const CORE = ['./index.html' + SC, './manifest.json' + SC, './icon-192.png' + SC,
  './icon-512.png' + SC, './icon-maskable-512.png' + SC];

const OFFLINE_HTML = `<!doctype html><html lang="zh-CN"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<title>攒股收息账本 · 离线</title>
<style>
 body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;
   background:#F3F4F6;color:#161D29;font:15px/1.7 -apple-system,"PingFang SC","Microsoft YaHei",sans-serif;padding:24px}
 .box{max-width:340px;text-align:center}
 h1{font-size:17px;margin:0 0 10px;font-weight:700}
 p{color:#6B7686;font-size:13.5px;margin:0 0 20px}
 button{border:0;border-radius:9px;padding:11px 26px;font-size:14px;font-weight:600;
   background:#1F3A5F;color:#fff;font-family:inherit}
 .tip{margin-top:18px;font-size:12px;color:#8A93A0}
</style>
<div class="box">
  <h1>现在连不上服务器</h1>
  <p>账本数据都存在你手机本地，不会丢。等网络恢复后点下面重试即可。</p>
  <button onclick="location.reload()">重新加载</button>
  <div class="tip">如果一直这样，检查一下手机是否断网，或切一下 Wi-Fi / 流量。</div>
</div></html>`;

self.addEventListener('install', (e) => {
  e.waitUntil(
    caches.open(CACHE)
      .then((c) => Promise.all(CORE.map((u) => c.add(u).catch(() => null))))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (e) => {
  e.waitUntil(
    caches.keys()
      .then((ks) => Promise.all(ks.filter((k) => k !== CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

/* 超时就当失败，别让用户对着白屏等 */
function timeout(p, ms) {
  return Promise.race([p, new Promise((_, rej) => setTimeout(() => rej(new Error('timeout')), ms))]);
}

/* 忽略查询串找缓存：?sharecode=xxx、&v=12 这类变体都能命中同一份壳 */
async function findShell(req) {
  const tries = ['./index.html' + SC, './index.html', './', ''];
  for (const k of tries) {
    try {
      const hit = await caches.match(k, { ignoreSearch: true });
      if (hit) return hit;
    } catch (e) {}
  }
  try {
    const hit = await caches.match(req, { ignoreSearch: true });
    if (hit) return hit;
  } catch (e) {}
  return null;
}

self.addEventListener('fetch', (e) => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;   // 行情/分红接口不接管

  if (req.mode === 'navigate') {
    e.respondWith((async () => {
      try {
        const r = await timeout(fetch(new Request(req.url, { cache: 'no-store', credentials: 'same-origin' })), 6000);
        if (r && r.ok) {
          const cp = r.clone();
          caches.open(CACHE).then((c) => c.put('./index.html' + SC, cp)).catch(() => {});
          return r;
        }
        throw new Error('bad status');
      } catch (err) {
        const hit = await findShell(req);
        if (hit) {
          /* 标记「这份来自缓存」：页面据此判断要不要清缓存重载一次 */
          try {
            const html = await hit.text();
            if (html.indexOf('<!--FROM_SW_CACHE-->') < 0 && html.indexOf('<head>') > 0) {
              const marked = html.replace('<head>', '<head><!--FROM_SW_CACHE-->');
              return new Response(marked, {
                status: hit.status, statusText: hit.statusText,
                headers: { 'Content-Type': 'text/html; charset=utf-8' }
              });
            }
            return hit;
          } catch (e2) { return hit; }
        }
        return new Response(OFFLINE_HTML, { headers: { 'Content-Type': 'text/html; charset=utf-8' } });
      }
    })());
    return;
  }

  /* manifest.json 必须网络优先：安卓启动画面的窗口背景色读它，
     缓存优先会让手机永远停在装桌面那一刻的旧颜色（实测就是旧橙色被压暗的深棕） */
  const isManifest = /manifest\.json$/.test(url.pathname);
  e.respondWith((isManifest
    ? fetch(new Request(req.url, { cache: 'no-store', credentials: 'same-origin' }))
        .then((r) => {
          if (r && r.ok) {
            const cp = r.clone();
            caches.open(CACHE).then((c) => c.put(req, cp)).catch(() => {});
          }
          return r;
        })
        .catch(() => caches.match(req).then((hit) => hit || new Response('', { status: 504, statusText: 'offline' })))
    : caches.match(req).then((hit) => {
      if (hit) return hit;
      return fetch(new Request(req.url, { cache: 'no-store', credentials: 'same-origin' }))
        .then((r) => {
          const cp = r.clone();
          caches.open(CACHE).then((c) => c.put(req, cp)).catch(() => {});
          return r;
        })
        .catch(() => new Response('', { status: 504, statusText: 'offline' }));
    }))
  );
});
