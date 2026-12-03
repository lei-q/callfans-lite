import { ElMessage } from 'element-plus';

export interface Opt {
  label: string;
  value: string;
}

/** 解析 /asset/enums 里某个枚举：{ children: [{ content, name }] } 或数组；取不到用兜底。 */
export function enumOptions(enums: any, key: string, fallback: Opt[]): Opt[] {
  const v = enums?.[key];
  let list: any[] = [];
  if (Array.isArray(v?.children)) list = v.children;
  else if (Array.isArray(v)) list = v;
  const out = list
    .map((m: any) => ({
      label: String(m?.content ?? m?.label ?? m?.name ?? ''),
      value: String(m?.name ?? m?.value ?? ''),
    }))
    .filter((o: Opt) => o.label && o.value);
  return out.length > 0 ? out : fallback;
}

export const RISK_LEVEL_FALLBACK: Opt[] = [
  { label: '低风险', value: 'LOW' },
  { label: '中风险', value: 'MEDIUM' },
  { label: '高风险', value: 'HIGH' },
];
export const LOGIN_STATUS_FALLBACK: Opt[] = [
  { label: '已登录', value: 'LOGINED' },
  { label: '未登录', value: 'NOT_LOGIN' },
  { label: '登录失败', value: 'LOGIN_FAILE' },
  { label: '登录中', value: 'BE_LOGIN' },
];
export const SORT_FALLBACK: Opt[] = [
  { label: '按风险排序', value: 'RISK' },
  { label: '按录入时间排序', value: 'TIME' },
];

export async function copyText(text: string) {
  if (!text) return;
  try {
    await navigator.clipboard.writeText(text);
  } catch {
    const el = document.createElement('textarea');
    el.value = text;
    el.style.position = 'fixed';
    el.style.opacity = '0';
    document.body.append(el);
    el.select();
    document.execCommand('copy');
    el.remove();
  }
  ElMessage.success('复制成功');
}

const UNUSED_TIPS = new Set([
  '使用中',
  '停用',
  '已使用',
  '已停用',
  '已禁用',
  '待使用',
  '未使用',
  '未开始',
  '禁用',
]);
const isUsageTip = (s: string) => UNUSED_TIPS.has(s.trim());

/** 风险提示颜色 */
export function riskColor(row: any): string {
  const e = String(row.riskTips ?? '').trim();
  if (e.includes('高风险')) return 'var(--el-color-danger)';
  if (e.includes('低风险') || e.includes('中风险'))
    return 'var(--el-color-warning)';
  if (e.includes('无风险')) return 'var(--el-color-success)';
  if (e.includes('已禁用')) return 'var(--el-text-color-primary)';
  switch (String(row.color || '').toLowerCase()) {
    case 'green': {
      return 'var(--el-color-success)';
    }
    case 'red': {
      return 'var(--el-color-danger)';
    }
    case 'yellow': {
      return 'var(--el-color-warning)';
    }
    default: {
      return 'var(--el-text-color-placeholder)';
    }
  }
}
export const riskText = (row: any) => {
  const e = String(row.riskTips ?? '').trim();
  return e && !isUsageTip(e) ? e : '';
};
/** 使用状态：风险提示里属于“未使用/使用中/禁用”这类的文案 */
export const usageText = (row: any) => {
  const e = String(row.riskTips ?? '').trim();
  return e && isUsageTip(e) ? e : '';
};
