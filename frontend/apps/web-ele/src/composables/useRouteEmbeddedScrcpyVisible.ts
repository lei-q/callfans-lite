import { computed, onActivated, onDeactivated, ref } from 'vue';

import {
  useAccountPromotionScrcpyStore,
  type PromotionCheckDeviceRow,
} from '#/store/modules/AccountPromotionScrcpy';

/**
 * 内嵌投屏浮层：共享 scrcpyRow，但仅 KeepAlive 当前激活页展示（缓存页 deactivated 不挂载 WebAdb）。
 */
export function useRouteEmbeddedScrcpyVisible() {
  const scrcpyStore = useAccountPromotionScrcpyStore();
  const routeActive = ref(true);

  onActivated(() => {
    routeActive.value = true;
  });
  onDeactivated(() => {
    routeActive.value = false;
  });

  const scrcpyVisible = computed(
    () =>
      routeActive.value &&
      scrcpyStore.scrcpyRows.length > 0 &&
      !scrcpyStore.promotionDrawerActive,
  );

  function setEmbeddedScrcpyRow(row: PromotionCheckDeviceRow) {
    scrcpyStore.scrcpyRows = [row];
    scrcpyStore.checkDeviceList = [row];
    scrcpyStore.checkDeviceID = row.deviceId ? [row.deviceId] : [];
  }

  return { scrcpyStore, scrcpyVisible, setEmbeddedScrcpyRow };
}
