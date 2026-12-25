'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const c = require('../updater-core');

test('版本比较', () => {
  assert.equal(c.compareVersions('v1.0.34', '1.0.33'), 1);
  assert.equal(c.compareVersions('1.0.33', 'v1.0.33'), 0);
  assert.equal(c.compareVersions('1.0.9', '1.0.10'), -1);
  assert.equal(c.compareVersions('2.0.0', '1.99.99'), 1);
  assert.equal(c.compareVersions('abc', '1.0.0'), 0);
  assert.equal(c.compareVersions('0.0.0-ci.5', '1.0.0'), -1);
});

const assets = ['mac-arm64.dmg', 'mac-x64.dmg', 'win-x64.exe', 'win-arm64.exe', 'linux-x64.AppImage', 'linux-x64.deb', 'SHA256SUMS.txt'].map((s) => ({ name: s === 'SHA256SUMS.txt' ? s : `CallFans-Lite-1.0.34-${s}`, browser_download_url: `https://x/${s}` }));

test('按平台架构挑安装包', () => {
  assert.match(c.pickAssets(assets, 'darwin', 'arm64').installer.name, /mac-arm64\.dmg$/);
  assert.match(c.pickAssets(assets, 'darwin', 'x64').installer.name, /mac-x64\.dmg$/);
  assert.match(c.pickAssets(assets, 'win32', 'x64').installer.name, /win-x64\.exe$/);
  assert.match(c.pickAssets(assets, 'win32', 'arm64').installer.name, /win-arm64\.exe$/);
  assert.match(c.pickAssets(assets, 'linux', 'x64').installer.name, /linux-x64\.AppImage$/);
  assert.match(c.pickAssets(assets, 'linux', 'x64', 'deb').installer.name, /linux-x64\.deb$/);
  assert.equal(c.pickAssets(assets, 'linux', 'arm64'), null);
  assert.equal(c.pickAssets(assets, 'freebsd', 'x64'), null);
  assert.equal(c.pickAssets(assets.slice(0, 1), 'win32', 'x64'), null);
  assert.equal(c.pickAssets(assets, 'darwin', 'arm64').sums.name, 'SHA256SUMS.txt');
});

test('解析校验和', () => {
  const h = 'a'.repeat(64);
  const m = c.parseSums(`${h}  CallFans-Lite-1.0.34-mac-arm64.dmg\n${'B'.repeat(64)} *other.exe\nbad line\n`);
  assert.equal(m.get('CallFans-Lite-1.0.34-mac-arm64.dmg'), h);
  assert.equal(m.get('other.exe'), 'b'.repeat(64));
  assert.equal(m.size, 2);
});

test('只信任 https（本机调试除外）', () => {
  assert.ok(c.isTrustedUrl('https://github.com/x'));
  assert.ok(c.isTrustedUrl('http://127.0.0.1:9/x'));
  assert.ok(!c.isTrustedUrl('http://evil.example/x'));
  assert.ok(!c.isTrustedUrl('file:///etc/passwd'));
  assert.ok(!c.isTrustedUrl('not a url'));
});

test('每天自动检测一次', () => {
  const now = 1_000_000_000_000;
  assert.ok(c.shouldAutoCheck(0, now));
  assert.ok(!c.shouldAutoCheck(now - 3600_000, now));
  assert.ok(c.shouldAutoCheck(now - c.DAY_MS, now));
  assert.ok(c.shouldAutoCheck(now + 5000, now));   // 时钟回拨
});

test('空闲需要连续两次', () => {
  const g = c.createIdleGate(2);
  assert.equal(g.feed(true), false);
  assert.equal(g.feed(false), false);
  assert.equal(g.feed(true), false);
  assert.equal(g.feed(true), true);
  g.reset();
  assert.equal(g.feed(true), false);
});

test('安装包文件名按平台/包类型生成', () => {
  assert.equal(c.installerFileName('1.2.3', 'darwin', 'arm64'), 'CallFans-Lite-1.2.3-mac-arm64.dmg');
  assert.equal(c.installerFileName('1.2.3', 'win32', 'x64'), 'CallFans-Lite-1.2.3-win-x64.exe');
  assert.equal(c.installerFileName('1.2.3', 'linux', 'x64'), 'CallFans-Lite-1.2.3-linux-x64.AppImage');
  assert.equal(c.installerFileName('1.2.3', 'linux', 'x64', 'deb'), 'CallFans-Lite-1.2.3-linux-x64.deb');
  assert.equal(c.installerFileName('1.2.3', 'freebsd', 'x64'), null);
});
