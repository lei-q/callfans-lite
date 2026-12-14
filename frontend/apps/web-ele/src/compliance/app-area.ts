import type { Ref } from 'vue';

import type { RuleDomain } from './types';

import { computed, ref, watch } from 'vue';

import { getApplicationManagementPageApi } from '#/api/core/task';

let appAreaCache: Promise<Map<string, string>> | null = null;

/**
 * 应用列表一次拉取后缓存，避免每个表单都请求一次。
 */
async function loadAppAreaMap() {
  if (!appAreaCache) {
    appAreaCache = getApplicationManagementPageApi({
      applicationStatus: 0,
      current: 1,
      size: 10_000,
    })
      .then((res: any) => {
        const payload = res?.data ?? res ?? {};
        const records = payload.records ?? [];
        const map = new Map<string, string>();
        for (const item of records) {
          if (item?.id === undefined || item?.id === null) continue;
          map.set(String(item.id), String(item.appArea ?? ''));
        }
        return map;
      })
      .catch(() => {
        // 失败不永久缓存，下次仍可重试
        appAreaCache = null;
        return new Map<string, string>();
      });
  }
  return appAreaCache;
}

/**
 * appArea 归一化为规则域：兼容中文旧数据与后续枚举值。
 */
export function normalizeAppArea(area?: string): RuleDomain {
  const value = String(area ?? '').trim().toLowerCase();
  if (!value) return 'domestic';
  if (
    value.includes('国外') ||
    value.includes('海外') ||
    value.includes('overseas') ||
    value.includes('oversea') ||
    value.includes('abroad')
  ) {
    return 'overseas';
  }
  return 'domestic';
}

/**
 * 根据当前应用 id 自动得到规则域，不再依赖平台名称推断。
 */
export function useAppArea(appId: Readonly<Ref<string | undefined>>) {
  const area = ref('');

  watch(
    appId,
    async (value) => {
      if (!value) {
        area.value = '';
        return;
      }
      const map = await loadAppAreaMap();
      area.value = map.get(String(value)) ?? '';
    },
    { immediate: true },
  );

  return computed<RuleDomain>(() => normalizeAppArea(area.value));
}