'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { resolveHome } = require('../home-dir');

const tmp = () => fs.mkdtempSync(path.join(os.tmpdir(), 'cfhome-'));

test('旧目录 ~/CallFans 存在 → 改名为 ~/.callfans，数据不丢，原位置留符号链接', () => {
  const h = tmp();
  fs.mkdirSync(path.join(h, 'CallFans', 'db'), { recursive: true });
  fs.writeFileSync(path.join(h, 'CallFans', 'db', 'app.sqlite'), 'DATA');
  const r = resolveHome({ env: {}, homedir: h });
  assert.equal(r.home, path.join(h, '.callfans'));
  assert.equal(r.migrated, true);
  assert.equal(fs.readFileSync(path.join(h, '.callfans', 'db', 'app.sqlite'), 'utf8'), 'DATA');
  assert.ok(fs.lstatSync(path.join(h, 'CallFans')).isSymbolicLink());
  assert.equal(fs.readFileSync(path.join(h, 'CallFans', 'db', 'app.sqlite'), 'utf8'), 'DATA');
  // 再次启动：不重复迁移
  const r2 = resolveHome({ env: {}, homedir: h });
  assert.equal(r2.home, path.join(h, '.callfans'));
  assert.equal(r2.migrated, false);
});

test('Windows 不建符号链接', () => {
  const h = tmp();
  fs.mkdirSync(path.join(h, 'CallFans'));
  const r = resolveHome({ env: {}, homedir: h, platform: 'win32' });
  assert.equal(r.migrated, true);
  assert.ok(!fs.existsSync(path.join(h, 'CallFans')));
});

test('新目录已存在 → 直接用，不动旧目录', () => {
  const h = tmp();
  fs.mkdirSync(path.join(h, '.callfans'));
  fs.mkdirSync(path.join(h, 'CallFans'));
  const r = resolveHome({ env: {}, homedir: h });
  assert.equal(r.home, path.join(h, '.callfans'));
  assert.ok(fs.lstatSync(path.join(h, 'CallFans')).isDirectory() && !fs.lstatSync(path.join(h, 'CallFans')).isSymbolicLink());
});

test('全新安装 → ~/.callfans（不预先创建）', () => {
  const h = tmp();
  const r = resolveHome({ env: {}, homedir: h });
  assert.equal(r.home, path.join(h, '.callfans'));
  assert.equal(r.note, 'fresh');
});

test('改名失败 → 继续用旧目录', () => {
  const h = tmp();
  fs.mkdirSync(path.join(h, 'CallFans'));
  const broken = { ...fs, renameSync() { const e = new Error('x'); e.code = 'EXDEV'; throw e; } };
  const r = resolveHome({ env: {}, homedir: h, fsImpl: broken });
  assert.equal(r.home, path.join(h, 'CallFans'));
  assert.match(r.note, /rename-failed/);
});

test('CALLFANS_HOME 优先；旧位置只是符号链接时不当作旧数据', () => {
  const h = tmp();
  assert.equal(resolveHome({ env: { CALLFANS_HOME: '/x/y' }, homedir: h }).home, '/x/y');
  fs.mkdirSync(path.join(h, 'elsewhere'));
  fs.symlinkSync(path.join(h, 'elsewhere'), path.join(h, 'CallFans'), 'dir');
  const r = resolveHome({ env: {}, homedir: h });
  assert.equal(r.home, path.join(h, '.callfans'));
  assert.equal(r.migrated, false);
});
