'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.join(__dirname, '..');
const REPO = path.join(ROOT, '..');

test('所有桌面壳 JS 都会被 mac 打包脚本和 electron-builder 打进安装包', () => {
  const jsFiles = fs.readdirSync(ROOT).filter((f) => f.endsWith('.js'));
  for (const required of ['main.js', 'preload.js', 'updater.js', 'updater-core.js', 'updater-download.js', 'updater-win.js', 'home-dir.js']) {
    assert.ok(jsFiles.includes(required), `桌面目录应包含 ${required}`);
  }
  const macScript = fs.readFileSync(path.join(REPO, 'scripts', 'package-desktop-mac.sh'), 'utf8');
  assert.match(macScript, /cp desktop\/\*\.js "\$APP\/Contents\/Resources\/app\/"/, 'macOS 打包应通配拷贝 desktop/*.js');
  const builder = fs.readFileSync(path.join(ROOT, 'electron-builder.yml'), 'utf8');
  const filesBlock = builder.split(/\nfiles:\n/)[1].split(/\n\S/)[0];
  if (!filesBlock.includes('"*.js"')) {
    for (const f of jsFiles) assert.ok(filesBlock.includes(`- ${f}`), `electron-builder.yml 缺少桌面模块：${f}`);
  }
});

test('main.js 不在顶层硬编码 require 平台专用模块 updater-win', () => {
  const main = fs.readFileSync(path.join(ROOT, 'main.js'), 'utf8');
  const top = main.split('\n').slice(0, 30).join('\n');
  assert.doesNotMatch(top, /require\('\.\/updater-win'\)/, 'macOS/Linux 不加载 updater-win，应由 Windows 分支按需 require');
  assert.match(main, /require\('\.\/updater-win'\)/);
});
