/**
 * 遥控器页面自建的国际化解集（逻辑层）
 *
 * 说明：
 * - 本页面为独立页面（/remote-control），其国际化由 URL 参数 i18n 驱动，
 *   不依赖框架内现有的 i18n 字典与 locale。
 * - 多语言词典已独立拆分为 `./i18n-dictionary.ts`，此处仅保留翻译逻辑。
 * - URL: /remote-control?projectId={id}&i18n={locale}
 * - 非法或缺失的 locale 一律回退到 zh-CN。
 */
import { computed } from 'vue';

import { useRoute } from 'vue-router';

import {
  messages,
  zhCN,
  type RemoteControlMessageKey,
  type RemoteControlLocale,
} from './i18n-dictionary';

/** 简单插值替换 {{xxx}} */
function interpolate(
  template: string,
  params?: Record<string, string | number>,
): string {
  if (!params) return template;
  return template.replace(/\{\{\s*(\w+)\s*\}\}/g, (_, name: string) =>
    Object.prototype.hasOwnProperty.call(params, name)
      ? String(params[name])
      : `{{${name}}}`,
  );
}

/** 将任意传入 locale 归一化为支持的 RemoteControlLocale，非法值回退 zh-CN */
export function normalizeRemoteControlLocale(
  raw?: string | null | string[],
): RemoteControlLocale {
  const value = Array.isArray(raw) ? raw[0] : raw;
  return (Object.prototype.hasOwnProperty.call(messages, value || '')
    ? (value as RemoteControlLocale)
    : 'zh-CN');
}

/**
 * 使用遥控器自建 i18n。
 * 从当前路由 query.i18n 读取语言标识，非法/缺失回退 zh-CN。
 */
export function useRemoteControlI18n() {
  const route = useRoute();

  const locale = computed<RemoteControlLocale>(() =>
    normalizeRemoteControlLocale(route.query.i18n as string | undefined),
  );

  /** 翻译函数 */
  function t(
    key: RemoteControlMessageKey,
    params?: Record<string, string | number>,
  ): string {
    const template = messages[locale.value][key] ?? zhCN[key];
    return interpolate(template, params);
  }

  /** 事件类型 label（供通用事件选择与按钮使用） */
  function kindLabel(kind: string): string {
    switch (kind) {
      case 'LIKE':
      case 'like':
        return t('kindLike');
      case 'COMMENT':
      case 'comment':
        return t('kindComment');
      case 'FOLLOW':
        return t('kindFollow');
      case 'FORWARD':
        return t('kindForward');
      case 'COLLECT':
        return t('kindCollect');
      case 'YH':
        return t('kindYh');
      case 'enter':
        return t('kindEnter');
      case 'exit':
        return t('kindExit');
      default:
        return kind;
    }
  }

  return { locale, t, kindLabel };
}
