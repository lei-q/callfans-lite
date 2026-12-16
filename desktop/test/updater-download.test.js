'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const http = require('node:http');
const os = require('node:os');
const path = require('node:path');
const { downloadFile, totalFromContentRange } = require('../updater-download');

const tmp = () => fs.mkdtempSync(path.join(os.tmpdir(), 'cfdl-'));
const sha = (b) => crypto.createHash('sha256').update(b).digest('hex');

function payload(n) {
  const b = Buffer.alloc(n);
  for (let i = 0; i < n; i++) b[i] = (i * 31) % 251;
  return b;
}

function serve(handler) {
  return new Promise((resolve) => {
    const s = http.createServer(handler);
    s.listen(0, '127.0.0.1', () => resolve(s));
  });
}
const base = (s) => `http://127.0.0.1:${s.address().port}`;

test('断线后带 Range 从 .part 续传，最终校验通过', async () => {
  const body = payload(300 * 1024);
  let firstServed = false;
  const s = await serve((req, res) => {
    const range = /bytes=(\d+)-/.exec(req.headers.range || '');
    if (!range && !firstServed) {          // 第一次：给一半就断线
      firstServed = true;
      res.writeHead(200, { 'Content-Length': body.length });
      res.write(body.subarray(0, 100 * 1024));
      setTimeout(() => res.destroy(), 20);
      return;
    }
    const start = range ? Number(range[1]) : 0;
    res.writeHead(206, {
      'Content-Range': `bytes ${start}-${body.length - 1}/${body.length}`,
      'Content-Length': body.length - start,
    });
    res.end(body.subarray(start));
  });
  try {
    const dir = tmp();
    const dest = path.join(dir, 'pkg.dmg');
    const progress = [];
    await downloadFile({ urls: [base(s)], dest, sha256: sha(body), timeout: 5000, onProgress: (n) => progress.push(n) });
    assert.deepEqual(fs.readFileSync(dest), body);
    assert.ok(!fs.existsSync(`${dest}.part`), '完成后不应残留 .part');
    assert.ok(progress.length > 0, '应回调进度');
  } finally { s.close(); }
});

test('第一个地址一直失败 → 自动换镜像地址', async () => {
  const body = payload(64 * 1024);
  const bad = await serve((req, res) => { res.writeHead(500); res.end(); });
  const good = await serve((req, res) => res.end(body));
  try {
    const dest = path.join(tmp(), 'pkg.dmg');
    const r = await downloadFile({ urls: [base(bad), base(good)], dest, sha256: sha(body), timeout: 5000 });
    assert.equal(r.url, base(good));
    assert.deepEqual(fs.readFileSync(dest), body);
  } finally { bad.close(); good.close(); }
});

test('哈希不一致 → 丢弃 .part 并报错', async () => {
  const body = payload(8 * 1024);
  const s = await serve((req, res) => res.end(body));
  try {
    const dir = tmp();
    const dest = path.join(dir, 'pkg.dmg');
    await assert.rejects(() => downloadFile({ urls: [base(s)], dest, sha256: sha(Buffer.from('other')), timeout: 5000 }),
      /校验失败/);
    assert.ok(!fs.existsSync(dest), '不应留下未校验的文件');
    assert.ok(!fs.existsSync(`${dest}.part`), '坏包应被删除');
  } finally { s.close(); }
});

test('解析 Content-Range 的总大小', () => {
  assert.equal(totalFromContentRange('bytes 100-999/1000'), 1000);
  assert.equal(totalFromContentRange('bytes 0-0/340728448'), 340728448);
  assert.equal(totalFromContentRange(undefined), 0);
});
