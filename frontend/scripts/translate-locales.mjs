import fs from 'node:fs';
import path from 'node:path';

const ROOT = path.resolve('d:/workSpace/social-media-web-vue3');
const SOURCE_DIRS = [
  'apps/web-ele/src/locales/en-US',
  'packages/locales/src/langs/en-US',
];
const TARGETS = [
  { code: 'th-TH', langpair: 'en|th' },
  { code: 'vi-VN', langpair: 'en|vi' },
];
const CONCURRENCY = 8;

const PLACEHOLDER_RE = /\{[^}]+\}/g;
const cache = new Map();

function protectPlaceholders(text) {
  const placeholders = [];
  const protectedText = text.replace(PLACEHOLDER_RE, (match) => {
    const token = `__PH_${placeholders.length}__`;
    placeholders.push(match);
    return token;
  });
  return { protectedText, placeholders };
}

function restorePlaceholders(text, placeholders) {
  let result = text;
  placeholders.forEach((ph, index) => {
    result = result.replace(`__PH_${index}__`, ph);
  });
  return result;
}

async function translateText(text, langpair) {
  if (!text || !text.trim()) return text;
  const cacheKey = `${langpair}::${text}`;
  if (cache.has(cacheKey)) return cache.get(cacheKey);

  const { protectedText, placeholders } = protectPlaceholders(text);
  const url = `https://api.mymemory.translated.net/get?q=${encodeURIComponent(protectedText)}&langpair=${langpair}`;

  for (let attempt = 0; attempt < 4; attempt++) {
    try {
      const res = await fetch(url);
      const data = await res.json();
      if (data.responseStatus === 200 && data.responseData?.translatedText) {
        const translated = restorePlaceholders(data.responseData.translatedText, placeholders);
        cache.set(cacheKey, translated);
        return translated;
      }
    } catch {
      // retry
    }
    await new Promise((r) => setTimeout(r, 500 * (attempt + 1)));
  }

  return text;
}

async function mapConcurrent(items, worker, concurrency) {
  const results = new Array(items.length);
  let index = 0;

  async function runner() {
    while (index < items.length) {
      const current = index++;
      results[current] = await worker(items[current], current);
    }
  }

  await Promise.all(Array.from({ length: concurrency }, runner));
  return results;
}

async function translateObject(obj, langpair) {
  const entries = Object.entries(obj);
  const values = await mapConcurrent(
    entries,
    async ([key, value]) => {
      if (typeof value === 'string') {
        return [key, await translateText(value, langpair)];
      }
      if (Array.isArray(value)) {
        const arr = await mapConcurrent(value, (item) => translateValue(item, langpair), CONCURRENCY);
        return [key, arr];
      }
      if (value && typeof value === 'object') {
        return [key, await translateObject(value, langpair)];
      }
      return [key, value];
    },
    CONCURRENCY,
  );
  return Object.fromEntries(values);
}

async function translateValue(value, langpair) {
  if (typeof value === 'string') return translateText(value, langpair);
  if (Array.isArray(value)) {
    return mapConcurrent(value, (item) => translateValue(item, langpair), CONCURRENCY);
  }
  if (value && typeof value === 'object') return translateObject(value, langpair);
  return value;
}

async function processDir(sourceDir, targetCode, langpair) {
  const absSource = path.join(ROOT, sourceDir);
  const targetDir = absSource.replace(/en-US$/, targetCode);
  fs.mkdirSync(targetDir, { recursive: true });

  const files = fs.readdirSync(absSource).filter((f) => f.endsWith('.json'));
  for (const file of files) {
    const sourcePath = path.join(absSource, file);
    const targetPath = path.join(targetDir, file);
    if (fs.existsSync(targetPath)) {
      console.log(`Skip existing ${targetPath}`);
      continue;
    }
    console.log(`Translating ${sourcePath} -> ${targetPath}`);
    const json = JSON.parse(fs.readFileSync(sourcePath, 'utf8'));
    const translated = await translateValue(json, langpair);
    fs.writeFileSync(targetPath, `${JSON.stringify(translated, null, 2)}\n`, 'utf8');
  }
}

async function main() {
  for (const target of TARGETS) {
    for (const sourceDir of SOURCE_DIRS) {
      await processDir(sourceDir, target.code, target.langpair);
    }
  }
  console.log('Done');
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
