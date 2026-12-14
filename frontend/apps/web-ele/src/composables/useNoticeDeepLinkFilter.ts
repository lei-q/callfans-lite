import { onActivated, ref } from 'vue';

const STORAGE_PREFIX = 'notice:deep-link-filter:';

export function readNoticeQueryIds(value: unknown): string[] {
  const ids = Array.isArray(value) ? value : [value];
  return [...new Set(ids.filter((id): id is string =>
    typeof id === 'string' && /^\d{1,19}$/.test(id)
    && (id.length < 19 || id <= '9223372036854775807'),
  ))];
}

export interface NoticeDeepLinkPayload {
  filter?: Record<string, any>;
  noticeId?: string;
}

function storageKey(page: string) {
  return `${STORAGE_PREFIX}${page}`;
}

function readFilter<T extends Record<string, any>>(page: string): T | null {
  try {
    const raw = sessionStorage.getItem(storageKey(page));
    if (!raw) return null;
    const payload = JSON.parse(raw) as NoticeDeepLinkPayload;
    sessionStorage.removeItem(storageKey(page));
    if (payload.filter && typeof payload.filter === 'object') {
      return payload.filter as T;
    }
  } catch {
    // 忽略损坏的深链数据
  }
  return null;
}

/**
 * 通知点击时把筛选条件放进 sessionStorage，目标页只消费一次。
 * keep-alive 页面首次 setup 后不会再次执行，因此 onActivated 也要重新读取。
 * 按页面隔离 key，避免 Account/Task/Planned 互相消费。
 */
export function useNoticeDeepLinkFilter<T extends Record<string, any>>(
  page: string,
) {
  const filter = ref<T | null>(readFilter<T>(page));
  onActivated(() => {
    const next = readFilter<T>(page);
    if (next) filter.value = next;
  });
  return filter;
}

export function saveNoticeDeepLinkFilter(
  filter: Record<string, any> | undefined,
  noticeId: string,
  page?: string,
) {
  if (!page || !filter || Object.keys(filter).length === 0) return;
  try {
    sessionStorage.setItem(
      storageKey(page),
      JSON.stringify({ filter, noticeId } satisfies NoticeDeepLinkPayload),
    );
    // 目标页已经激活时 onActivated 不会触发，用事件立即通知
    window.dispatchEvent(
      new CustomEvent('notice:deep-link-filter', {
        detail: { page, filter },
      }),
    );
  } catch {
    // ignore
  }
}
