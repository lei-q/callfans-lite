'use strict';
// 数据目录：~/.callfans（旧版本是 ~/CallFans）。第一次用新版本启动时把旧目录整体改名过来（同一磁盘上是原子、瞬间完成），
// 并在原位置留一个指向新目录的符号链接（旧脚本、虚拟环境里写死的绝对路径还能用；Windows 不建）。
// 任何一步失败都继续使用旧目录，绝不让用户的数据「消失」。环境变量 CALLFANS_HOME 优先。
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

function resolveHome({ env = process.env, homedir = os.homedir(), platform = process.platform, fsImpl = fs } = {}) {
  if (env.CALLFANS_HOME) return { home: env.CALLFANS_HOME, migrated: false, note: 'env' };
  const next = path.join(homedir, '.callfans');
  const legacy = path.join(homedir, 'CallFans');
  const isDir = (p) => { try { return fsImpl.lstatSync(p).isDirectory(); } catch { return false; } };
  if (fsImpl.existsSync(next)) return { home: next, migrated: false, note: 'existing' };
  if (!isDir(legacy)) return { home: next, migrated: false, note: 'fresh' };       // 没有旧目录（或旧位置已是符号链接）
  try {
    fsImpl.renameSync(legacy, next);
  } catch (e) {
    return { home: legacy, migrated: false, note: `rename-failed:${e.code || e.message}` };   // 继续用旧目录
  }
  let linked = false;
  if (platform !== 'win32') {
    try { fsImpl.symlinkSync(next, legacy, 'dir'); linked = true; } catch { /* 留不下符号链接不影响使用 */ }
  }
  return { home: next, migrated: true, linked, note: 'migrated' };
}

module.exports = { resolveHome };
