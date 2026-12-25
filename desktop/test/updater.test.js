'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const http = require('node:http');
const os = require('node:os');
const path = require('node:path');
const { createUpdater, extractTag, fallbackRelease, releasesListUrl, selectRelease, withCacheBust } = require('../updater');

const NAME = 'CallFans-Lite-1.0.99-mac-arm64.dmg';
const BODY = Buffer.alloc(300000, 7);
const HASH = crypto.createHash('sha256').update(BODY).digest('hex');

function server({ tag = 'v1.0.99', sums = `${HASH}  ${NAME}\n`, idle = true, prerelease = false, noSums = false } = {}) {
  const srv = http.createServer((req, res) => {
    const base = `http://127.0.0.1:${srv.address().port}`;
    if (req.url === '/feed') {
      const assets = [{ name: NAME, size: BODY.length, browser_download_url: `${base}/dl/${NAME}` }];
      if (!noSums) assets.push({ name: 'SHA256SUMS.txt', browser_download_url: `${base}/dl/SHA256SUMS.txt` });
      res.end(JSON.stringify({ tag_name: tag, prerelease, body: '更新说明', html_url: 'https://example/r', assets }));
    } else if (req.url === `/dl/${NAME}`) { res.setHeader('content-length', BODY.length); res.end(BODY); }
    else if (req.url === '/dl/SHA256SUMS.txt') res.end(sums);
    else if (req.url === '/lite/update/idle') res.end(JSON.stringify({ idle, active: idle ? 0 : 2 }));
    else { res.statusCode = 404; res.end(); }
  });
  return new Promise((r) => srv.listen(0, '127.0.0.1', () => r(srv)));
}

function make(srv, extra = {}) {
  const home = fs.mkdtempSync(path.join(os.tmpdir(), 'cfupd-'));
  const states = [];
  const u = createUpdater({
    currentVersion: '1.0.33', platform: 'darwin', arch: 'arm64', home,
    feedUrl: `http://127.0.0.1:${srv.address().port}/feed`, getPort: () => srv.address().port,
    notify: (s) => states.push(s.status), askInstall: async () => false, install: async () => {}, ...extra,
  });
  return { u, home, states };
}

test('有新版本 → available；下载并校验通过 → downloaded', async () => {
  const srv = await server();
  const { u, home } = make(srv);
  const st = await u.check({ manual: true });
  assert.equal(st.status, 'available');
  assert.equal(st.latest, '1.0.99');
  const d = await u.download();
  assert.equal(d.status, 'downloaded');
  assert.ok(fs.existsSync(path.join(home, 'updates', NAME)));
  assert.equal(JSON.parse(fs.readFileSync(path.join(home, 'config', 'update-state.json'))).lastCheck > 0, true);
  u.stop(); srv.close();
});

test('已是最新或预发布 → 不提示', async () => {
  for (const o of [{ tag: 'v1.0.33' }, { tag: 'v1.0.10' }, { prerelease: true }]) {
    const srv = await server(o);
    const { u } = make(srv);
    assert.equal((await u.check({ manual: true })).status, 'idle');
    srv.close();
  }
});

test('哈希不一致 → 报错并丢弃文件，不会进入安装', async () => {
  const srv = await server({ sums: `${'0'.repeat(64)}  ${NAME}\n` });
  const { u, home } = make(srv);
  await u.check({ manual: true });
  const d = await u.download();
  assert.equal(d.status, 'error');
  assert.match(d.error, /校验失败/);
  assert.ok(!fs.existsSync(path.join(home, 'updates', NAME)));
  assert.ok(!fs.existsSync(path.join(home, 'updates', NAME + '.part')));
  srv.close();
});

test('缺 SHA256SUMS.txt → 拒绝（不校验就不装）', async () => {
  const srv = await server({ noSums: true });
  const { u } = make(srv);
  const st = await u.check({ manual: true });
  assert.equal(st.status, 'error');
  assert.match(st.error, /SHA256SUMS/);
  srv.close();
});

test('忽略此版本后，自动检测不再提示，手动检测仍提示', async () => {
  const srv = await server();
  const { u } = make(srv);
  await u.check({ manual: true });
  u.skip();
  assert.equal((await u.check()).status, 'idle');
  assert.equal((await u.check({ manual: true })).status, 'available');
  srv.close();
});

test('立即安装：有任务在执行时拒绝；空闲时才调用 install', async () => {
  let installed = 0;
  const busy = await server({ idle: false });
  let m = make(busy, { install: async () => { installed++; } });
  await m.u.check({ manual: true }); await m.u.download();
  assert.deepEqual(await m.u.installNow(), { ok: false, reason: 'busy' });
  assert.equal(installed, 0);
  m.u.stop(); busy.close();

  const idle = await server({ idle: true });
  m = make(idle, { install: async () => { installed++; } });
  await m.u.check({ manual: true }); await m.u.download();
  assert.deepEqual(await m.u.installNow(), { ok: true });
  assert.equal(installed, 1);
  m.u.stop(); idle.close();
});

test('后端查不到（连接失败）当作不空闲', async () => {
  const srv = await server();
  const { u } = make(srv, { getPort: () => 1 });
  assert.equal(await u._isIdle(), false);
  srv.close();
});

test('检测失败：自动检测静默，手动检测报错', async () => {
  const srv = await server();
  const port = srv.address().port; srv.close();
  const home = fs.mkdtempSync(path.join(os.tmpdir(), 'cfupd-'));
  const mk = () => createUpdater({ currentVersion: '1.0.33', platform: 'darwin', arch: 'arm64', home, feedUrl: `http://127.0.0.1:${port}/feed`, getPort: () => port, notify() {}, askInstall: async () => false, install: async () => {} });
  assert.equal((await mk().check()).status, 'idle');
  assert.equal((await mk().check({ manual: true })).status, 'error');
});

test('GitHub 更新源加缓存破坏参数，避免刚发布时读到旧版本', () => {
  const api = new URL(withCacheBust('https://api.github.com/repos/lei-q/callfans-lite/releases/latest'));
  assert.equal(api.hostname, 'api.github.com');
  assert.ok(api.searchParams.get('_'));
  const html = new URL(withCacheBust('https://github.com/lei-q/callfans-lite/releases/latest'));
  assert.ok(html.searchParams.get('_'));
  assert.equal(withCacheBust('http://127.0.0.1:123/feed'), 'http://127.0.0.1:123/feed');
});

test('HTML/Atom 回退只提取合法版本 tag，跳过 GitHub 路由模板 *name', () => {
  const html = '<meta name="route-pattern" content="/:user_id/:repository/releases/tag/*name" data-turbo-transient>'
    + '<meta property="og:url" content="/lei-q/callfans-lite/releases/tag/v1.0.97" />'
    + '<a href="/lei-q/callfans-lite/releases/tag/v1.0.96">旧版</a>';
  assert.equal(extractTag(html), 'v1.0.97');
  const atom = '<feed><entry><link href="https://github.com/lei-q/callfans-lite/releases/tag/v1.0.97"/></entry>'
    + '<entry><link href="https://github.com/lei-q/callfans-lite/releases/tag/v1.0.96"/></entry></feed>';
  assert.equal(extractTag(atom), 'v1.0.97');
  assert.equal(extractTag('<meta content="/releases/tag/*name">'), null);
  assert.equal(extractTag('<a href="/releases/tag/v1.0.97&quot;">x</a>'), 'v1.0.97');
  assert.equal(fallbackRelease('lei-q/callfans-lite', '*name', 'darwin', 'arm64'), null);
});

test('releases 列表跳过没有安装包的自动 Release，选最新的完整 Release', () => {
  const platform = 'win32';
  const arch = 'x64';
  const empty = { tag_name: 'v1.0.95', draft: false, prerelease: false, assets: [{ name: 'v1.0.95.zip' }] };
  const full = {
    tag_name: 'v1.0.94', draft: false, prerelease: false,
    assets: [
      { name: 'CallFans-Lite-1.0.94-win-x64.exe' },
      { name: 'SHA256SUMS.txt' },
    ],
  };
  assert.equal(selectRelease([empty, full], platform, arch), full);
  assert.equal(selectRelease(empty, platform, arch), empty, '单对象兼容旧 feed');
  assert.equal(selectRelease([empty], platform, arch), null);
  assert.equal(
    releasesListUrl('https://api.github.com/repos/lei-q/callfans-lite/releases/latest'),
    'https://api.github.com/repos/lei-q/callfans-lite/releases?per_page=20',
  );
  assert.equal(releasesListUrl('http://127.0.0.1:123/feed'), 'http://127.0.0.1:123/feed');
});

test('Linux 更新包：AppImage / deb 按安装形态选择并校验', async () => {
  const APPIMAGE = 'CallFans-Lite-1.0.99-linux-x64.AppImage';
  const DEB = 'CallFans-Lite-1.0.99-linux-x64.deb';
  const appBody = Buffer.alloc(2048, 3);
  const debBody = Buffer.alloc(1024, 4);
  const hashOf = (b) => crypto.createHash('sha256').update(b).digest('hex');
  const srv = http.createServer((req, res) => {
    const base = `http://127.0.0.1:${srv.address().port}`;
    if (req.url === '/feed') {
      res.end(JSON.stringify({
        tag_name: 'v1.0.99', body: '', assets: [
          { name: APPIMAGE, size: appBody.length, browser_download_url: `${base}/dl/${APPIMAGE}` },
          { name: DEB, size: debBody.length, browser_download_url: `${base}/dl/${DEB}` },
          { name: 'SHA256SUMS.txt', browser_download_url: `${base}/dl/SHA256SUMS.txt` },
        ],
      }));
    } else if (req.url === `/dl/${APPIMAGE}`) { res.setHeader('content-length', appBody.length); res.end(appBody); }
    else if (req.url === `/dl/${DEB}`) { res.setHeader('content-length', debBody.length); res.end(debBody); }
    else if (req.url === '/dl/SHA256SUMS.txt') res.end(`${hashOf(appBody)}  ${APPIMAGE}\n${hashOf(debBody)}  ${DEB}\n`);
    else if (req.url === '/lite/update/idle') res.end(JSON.stringify({ idle: true }));
    else { res.statusCode = 404; res.end(); }
  });
  await new Promise((r) => srv.listen(0, '127.0.0.1', r));

  // AppImage：下载 AppImage，install 正常替换（应用会退出）
  const home = fs.mkdtempSync(path.join(os.tmpdir(), 'cfupd-linux-'));
  let installed = 0;
  const u = createUpdater({
    currentVersion: '1.0.33', platform: 'linux', arch: 'x64', linuxFlavor: 'appimage', home,
    feedUrl: `http://127.0.0.1:${srv.address().port}/feed`, getPort: () => srv.address().port,
    notify() {}, askInstall: async () => false,
    install: async () => { installed++; },
  });
  const st = await u.check({ manual: true });
  assert.equal(st.supported, true);
  assert.equal(st.status, 'available');
  assert.equal(st.latest, '1.0.99');
  await u.download();
  assert.ok(fs.existsSync(path.join(home, 'updates', APPIMAGE)));
  assert.deepEqual(await u.installNow(), { ok: true });
  assert.equal(installed, 1);
  u.stop();

  // deb：选择 deb 包；install 返回 { external: true }（系统安装器），状态回到 idle
  const home2 = fs.mkdtempSync(path.join(os.tmpdir(), 'cfupd-linux-deb-'));
  const u2 = createUpdater({
    currentVersion: '1.0.33', platform: 'linux', arch: 'x64', linuxFlavor: 'deb', home: home2,
    feedUrl: `http://127.0.0.1:${srv.address().port}/feed`, getPort: () => srv.address().port,
    notify() {}, askInstall: async () => false, install: async () => ({ external: true }),
  });
  await u2.check({ manual: true });
  await u2.download();
  assert.ok(fs.existsSync(path.join(home2, 'updates', DEB)));
  assert.deepEqual(await u2.installNow(), { ok: true });
  assert.equal(u2.getState().status, 'idle');
  u2.stop();
  srv.close();
});

test('立即安装失败时返回 install-failed（不再假报成功）', async () => {
  const srv = await server();
  const m = make(srv, { install: async () => { throw new Error('安装失败：权限不足'); } });
  await m.u.check({ manual: true });
  await m.u.download();
  assert.deepEqual(await m.u.installNow(), { ok: false, reason: 'install-failed' });
  assert.equal(m.u.getState().status, 'error');
  assert.match(m.u.getState().error, /权限不足/);
  m.u.stop(); srv.close();
});

test('fallbackRelease 支持 Linux AppImage 与 deb', () => {
  const appimage = fallbackRelease('lei-q/callfans-lite', 'v1.0.99', 'linux', 'x64', 'appimage');
  assert.equal(appimage.assets[0].name, 'CallFans-Lite-1.0.99-linux-x64.AppImage');
  const deb = fallbackRelease('lei-q/callfans-lite', 'v1.0.99', 'linux', 'x64', 'deb');
  assert.equal(deb.assets[0].name, 'CallFans-Lite-1.0.99-linux-x64.deb');
  assert.equal(fallbackRelease('lei-q/callfans-lite', 'v1.0.99', 'freebsd', 'x64'), null);
});
