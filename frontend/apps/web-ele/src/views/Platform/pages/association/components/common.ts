import type { Ref } from 'vue';

import { nextTick, ref } from 'vue';

import { ElMessage } from 'element-plus';

import { formatProcessUrl } from '#/utils/asset-url';

export const logoUrl = (p?: string) => (p ? formatProcessUrl(p) || '' : '');

/** 把后端 "gray/green/red…" 颜色名转成 class；未知值回退 gray */
export const colorClass = (c?: string) => c || 'gray';

/** 业务 code=500511 表示“有风险，需要确认”；拦截器会 reject，这里从错误里取出 */
export function bizCode(e: any): number {
  return Number(e?.response?.data?.code ?? 0);
}
export function bizMsg(e: any): string {
  return String(e?.response?.data?.msg ?? e?.message ?? '');
}

/** 卡片看板的“向下滚动加载更多”分页器 */
export function useCardPager<T = any>(
  fetchPage: (
    page: number,
    size: number,
  ) => Promise<{ records: T[]; total: number }>,
  size = 20,
) {
  const list = ref<T[]>([]) as Ref<T[]>;
  const loading = ref(false);
  const finished = ref(false);
  const total = ref(0);
  const el = ref<HTMLElement | null>(null);
  let page = 1;
  let token = 0;

  async function loadMore() {
    if (loading.value || finished.value) return;
    const my = token;
    loading.value = true;
    try {
      const r = await fetchPage(page, size);
      if (my !== token) return;
      list.value.push(...r.records);
      total.value = r.total;
      if (r.records.length === 0 || list.value.length >= r.total)
        finished.value = true;
      else page += 1;
    } catch {
      if (my !== token) return;
      ElMessage.error('加载失败');
      finished.value = true;
    } finally {
      if (my === token) {
        loading.value = false;
        void fillViewport();
      }
    }
  }
  /** 内容不足一屏时继续加载，直到出现滚动条 */
  async function fillViewport() {
    await nextTick();
    const box = el.value;
    if (!box || finished.value || loading.value) return;
    if (box.scrollHeight <= box.clientHeight + 2) void loadMore();
  }
  async function reset() {
    token += 1;
    page = 1;
    list.value = [];
    total.value = 0;
    finished.value = false;
    loading.value = false;
    await loadMore();
  }
  function onScroll() {
    const box = el.value;
    if (!box) return;
    if (box.scrollTop + box.clientHeight >= box.scrollHeight - 200)
      void loadMore();
  }
  /** 直接用给定数据替换列表（反向查询结果） */
  function replace(records: T[]) {
    token += 1;
    list.value = records;
    total.value = records.length;
    finished.value = true;
    loading.value = false;
  }
  return {
    el,
    finished,
    list,
    loadMore,
    loading,
    onScroll,
    replace,
    reset,
    total,
  };
}

/** 枚举下拉：{ name, content } -> { value, label } */
export function enumOptions(
  enums: any,
  key: string,
): Array<{ label: string; value: string }> {
  const root = enums?.data ?? enums ?? {};
  const node = root[key];
  let arr: any[] = [];
  if (Array.isArray(node)) arr = node;
  else if (Array.isArray(node?.children)) arr = node.children;
  return arr.map((x: any) => ({
    label: String(x.content ?? x.label ?? x.name ?? x.value ?? ''),
    value: String(x.name ?? x.value ?? ''),
  }));
}
