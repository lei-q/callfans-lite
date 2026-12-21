import { defineConfig } from '@vben/vite-config';

import ElementPlus from 'unplugin-element-plus/vite';
import { loadEnv } from 'vite';

export default defineConfig(async (cfg) => {
  const mode = cfg?.mode ?? 'development';
  const env = loadEnv(mode, process.cwd(), '');
  const liveProxyTarget = env.LIVE_PROXY_TARGET;
  const proxy: Record<string, any> = {
    '/api': {
      changeOrigin: true,
      rewrite: (path: string) => path.replace(/^\/api/, ''),
      // mock代理目标地址
      target: 'http://localhost:5320/api',
      ws: true,
    },
    '/platform': {
      changeOrigin: true,
      rewrite: (path: string) => path.replace(/^\/platform/, 'platform'),
      // 后端接口代理地址
      // target: 'http://10.0.2.212:8899',  // 开
      target: 'http://172.25.1.213:8899', // 测试
      ws: true,
    },
    '/auth': {
      changeOrigin: true,
      rewrite: (path: string) => path.replace(/^\/auth/, 'auth'),
      // 登录/用户信息接口代理，测试环境
      target: 'https://test.callfansai.cn',
      // target: 'http://192.168.9.44:8080',
      secure: false,
      ws: true,
    },
    '/social': {
      changeOrigin: true,
      // 应用管理 MCC 接口代理，测试环境
      target: 'https://test.callfansai.cn',
      // target: 'http://192.168.9.44:8080',
      secure: false,
      rewrite: (path: string) => path.replace(/^\/social/, 'social'),
      ws: true,
    },
    '/ws': {
      changeOrigin: true,
      // 通知中心 WebSocket，代理到本地后端
      target: 'http://127.0.0.1:13200',
      ws: true,
    },
    '/cloud': {
      changeOrigin: true,
      target: 'https://test.callfansai.cn',
      // target: 'http://192.168.9.44:8080',
      secure: false,
      ws: true,
    },
    // 站内通知中心由标准后端提供，和旧 mcc-app 的 172.25.1.213 分开代理
    '/mcc/api/notice': {
      changeOrigin: true,
      target: 'http://localhost:13200',
      secure: false,
    },
    '/mcc': {
      changeOrigin: true,
      // 只用于 mcc-app 四个接口：/mcc/api/app/*，避免影响其它 /cloud/* 接口
      target: 'http://172.25.1.213:8080',
      ws: true,
    },
  };

  if (liveProxyTarget) {
    proxy['/live'] = {
      changeOrigin: true,
      target: liveProxyTarget,
    };
  }

  const isDev = mode === 'development';

  return {
    application: {},
    vite: {
      plugins: [
        ElementPlus({
          format: 'esm',
        }),
        {
          name: 'inject-alicdn-icons',
          transformIndexHtml(html) {
            if (!isDev) return html;
            return {
              html,
              tags: [
                {
                  tag: 'link',
                  attrs: {
                    rel: 'stylesheet',
                    href: 'https://at.alicdn.com/t/c/font_5261461_voant71z8a.css',
                    crossorigin: 'anonymous',
                  },
                  injectTo: 'head-prepend',
                },
                {
                  tag: 'script',
                  attrs: {
                    src: 'https://at.alicdn.com/t/c/font_5261461_voant71z8a.js',
                    crossorigin: 'anonymous',
                  },
                  injectTo: 'body',
                },
              ],
            };
          },
        },
      ],
      server: {
        proxy,
      },
    },
  };
});
