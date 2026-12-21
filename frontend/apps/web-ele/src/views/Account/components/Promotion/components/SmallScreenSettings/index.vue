<script lang="ts" setup>
import { computed, watch } from 'vue';

import { $t } from '@vben/locales';

import { ArrowDown, QuestionFilled } from '#/components/AppIcon/element-plus';
import { ElMessage } from 'element-plus';

import { hasCloudDevice } from '#/components/Scrcpy/WebAdb/utils';
import { useAccountPromotionScrcpyStore } from '#/store/modules/AccountPromotionScrcpy';

const promotionScrcpyStore = useAccountPromotionScrcpyStore();

/** 小屏群控不支持云机时的统一提示文案 */
const SMALL_CONTROL_CLOUD_TIP =
  '当前投屏列表中包含云机设备，云机设备暂不支持小屏群控';

/** 当前投屏设备列表中是否含云机 */
const hasCloudInProjection = computed(() =>
  hasCloudDevice(promotionScrcpyStore.checkDeviceList),
);

/** 拦截并回滚小屏群控：开关是 v-model 绑定 store，需写回 false 才能阻止初始化 */
function blockSmallControl() {
  promotionScrcpyStore.isSmallControl = false;
  ElMessage.warning(SMALL_CONTROL_CLOUD_TIP);
}

/** 参照 BtnOptions：开启小屏操控时强制实时投屏、关闭所有大屏 */
function onSmallControlChange(val: boolean) {
  // 开启前全量校验：列表里只要有云机就直接拦截
  if (val && hasCloudInProjection.value) {
    blockSmallControl();
    return;
  }
  promotionScrcpyStore.scrcpyRows = [];
  if (val) {
    promotionScrcpyStore.realTimeScrcpy = true;
  }
}

// 设备列表动态变化时复核：已开启小屏群控后出现云机立即关闭
watch(
  () => promotionScrcpyStore.isSmallControl && hasCloudInProjection.value,
  (blocked) => {
    if (!blocked) return;
    promotionScrcpyStore.scrcpyRows = [];
    blockSmallControl();
  },
);
</script>

<template>
  <div class="small-screen-dropdown align-center flex gap-4">
    <div class="small_control">
      <el-switch
        v-model="promotionScrcpyStore.isSmallControl"
        size="small"
        @change="onSmallControlChange"
      />
      {{ $t('projectionMatrix.btnOptions.smallScreenOperation') }}
      <el-tooltip placement="top">
        <template #content>
          {{ $t('projectionMatrix.btnOptions.smallScreenSettingsTooltip') }}
        </template>
        <el-icon><QuestionFilled /></el-icon>
      </el-tooltip>
    </div>
    <div class="small_control">
      <el-switch v-model="promotionScrcpyStore.realTimeScrcpy" size="small" />
      {{ $t('projectionMatrix.btnOptions.realTimeProjection') }}
      <el-tooltip placement="top">
        <template #content>
          {{ $t('projectionMatrix.btnOptions.realTimeProjectionTooltip') }}
        </template>
        <el-icon><QuestionFilled /></el-icon>
      </el-tooltip>
    </div>
  </div>
</template>

<style scoped>
.small-screen-dropdown {
  margin-bottom: 20px;
}

.small_control {
  display: flex;
  align-items: center;
  gap: 6px;
}

.small_control :deep(.el-switch) {
  vertical-align: middle;
  height: auto;
}
</style>
