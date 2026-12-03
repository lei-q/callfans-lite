import { ref } from 'vue';

import { defineStore } from 'pinia';

import { pullDictArrayApi } from '#/api';

type DictInfo = Record<string, any>;

const DICT_STORAGE_KEY = 'dictInfo';

function readCachedDictInfo(): DictInfo {
  try {
    const raw = sessionStorage.getItem(DICT_STORAGE_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === 'object' ? parsed : {};
  } catch {
    return {};
  }
}

function hasDictData(dictInfo: DictInfo) {
  return !!dictInfo && Object.keys(dictInfo).length > 0;
}

export const useDictStore = defineStore('dict', () => {
  const dictInfo = ref<DictInfo>(readCachedDictInfo());

  /**
   * 并发去重：进行中的请求 Promise 与自增序号。
   * 多个页面/路由守卫同时触发时仅发一次 API，避免冗余请求。
   */
  let inflightRequest: null | Promise<DictInfo> = null;
  let requestSeq = 0;

  function setDictInfo(nextDictInfo: DictInfo) {
    const safeValue =
      nextDictInfo && typeof nextDictInfo === 'object' ? nextDictInfo : {};
    dictInfo.value = safeValue;
    sessionStorage.setItem(DICT_STORAGE_KEY, JSON.stringify(safeValue));
  }

  async function fetchDictInfo(force = false): Promise<DictInfo> {
    // 已有缓存且非强制刷新时直接返回，避免重复请求
    if (!force && hasDictData(dictInfo.value)) {
      return dictInfo.value;
    }
    // 非强制刷新时复用进行中的请求，保证并发调用只触发一次 API
    if (!force && inflightRequest) {
      return inflightRequest;
    }

    const seq = ++requestSeq;
    const promise = (async () => {
      try {
        const response: any = await pullDictArrayApi();
        const payload = response?.data ?? response ?? {};
        // 仅最新请求生效，防止较慢的过期响应覆盖新数据
        if (seq === requestSeq) {
          setDictInfo(payload);
        }
        return dictInfo.value;
      } finally {
        if (seq === requestSeq) {
          inflightRequest = null;
        }
      }
    })();

    inflightRequest = promise;
    return promise;
  }

  function getDictOptions(dictKey: string) {
    const list = dictInfo.value?.[dictKey]?.children;
    return Array.isArray(list) ? list : [];
  }

  function $reset() {
    dictInfo.value = {};
    inflightRequest = null;
    // 注意：不重置 requestSeq，保持单调递增，避免旧的在途请求与重置后的新请求
    // 序号撞车（撞车会导致过期响应误判为最新并覆盖新数据）。
    sessionStorage.removeItem(DICT_STORAGE_KEY);
  }

  return {
    $reset,
    dictInfo,
    fetchDictInfo,
    getDictOptions,
    setDictInfo,
  };
});

