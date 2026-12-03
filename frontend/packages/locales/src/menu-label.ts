import { i18n } from './i18n';

/** 侧栏/菜单 name：i18n key（含 .）走 $t，否则原样展示（多为接口按语言返回的文案） */
export function translateMenuLabel(label?: string) {
  const text = String(label ?? '').trim();
  if (!text) return '';
  if (!text.includes('.')) return text;
  const translated = i18n.global.t(text);
  return translated && translated !== text ? translated : text;
}
