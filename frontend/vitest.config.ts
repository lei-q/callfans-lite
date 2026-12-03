import { fileURLToPath } from 'node:url';

import Vue from '@vitejs/plugin-vue';
import VueJsx from '@vitejs/plugin-vue-jsx';
import { configDefaults, defineConfig } from 'vitest/config';

export default defineConfig({
  plugins: [Vue(), VueJsx()],
  resolve: {
    alias: {
      // 与 apps/web-ele/tsconfig.json 的 `#/*` path 映射保持一致。
      // 缺少此别名时，单元测试无法解析 `#/...` 形式的模块导入。
      '#': fileURLToPath(new URL('./apps/web-ele/src', import.meta.url)),
    },
  },
  test: {
    environment: 'happy-dom',
    exclude: [...configDefaults.exclude, '**/e2e/**'],
  },
});
