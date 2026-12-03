import { ref } from 'vue';

import { defineStore } from 'pinia';

import { postWcmSystemComponentListApi } from '#/api';

/** 与旧项目 common.getTempDictConfig 一致：全量列表只拉一次，供翻译缓存使用 */
export const useWcmTemplateStore = defineStore('wcmTemplate', () => {
  const systemComponents = ref<any[]>([]);
  let loadingPromise: Promise<any[]> | null = null;

  async function fetchSystemComponents(force = false) {
    if (!force && systemComponents.value.length > 0) {
      return systemComponents.value;
    }
    if (loadingPromise) {
      return loadingPromise;
    }

    loadingPromise = (async () => {
      try {
        const response: any = await postWcmSystemComponentListApi({});
        systemComponents.value = Array.isArray(response?.data)
          ? response.data
          : [];
      } catch (error) {
        console.error(error);
        systemComponents.value = [];
      } finally {
        loadingPromise = null;
      }
      return systemComponents.value;
    })();

    return loadingPromise;
  }

  function $reset() {
    systemComponents.value = [];
    loadingPromise = null;
  }

  return { $reset, fetchSystemComponents, systemComponents };
});
