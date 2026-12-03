const fs = require('fs');
const path = require('path');
const vm = require('vm');

const langs = ['zh-CN', 'zh-TW', 'en-US'];
const oldBase = 'd:/workSpace/social_media_web/src/i18n/languages';
const outBase = path.join(__dirname, '../src/locales');

for (const lang of langs) {
  const file = path.join(oldBase, lang, 'wcm/index.js');
  if (!fs.existsSync(file)) {
    console.warn('skip', lang);
    continue;
  }
  const src = fs
    .readFileSync(file, 'utf8')
    .replace(/export\s+default/, 'module.exports =');
  const sandbox = { module: { exports: {} }, exports: {} };
  vm.runInNewContext(src, sandbox);
  const out = sandbox.module.exports;
  fs.writeFileSync(
    path.join(outBase, lang, 'wcm.json'),
    `${JSON.stringify(out, null, 2)}\n`,
  );
  console.log('wrote', lang, Object.keys(out.wcm || {}).length);
}
