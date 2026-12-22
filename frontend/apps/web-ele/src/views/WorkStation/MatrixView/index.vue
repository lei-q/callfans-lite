<script lang="ts" setup>
import { computed, onBeforeUnmount, onDeactivated, provide, ref } from 'vue';

import { Page } from '@vben/common-ui';

import LocationForm from '#/components/LocationForm/index.vue';
import ResolutionRatio from '#/components/ResolutionRatio/index.vue';
import UploadApk from '#/components/upload/apk/index.vue';
import { useMatrixScrcpyFloatStore } from '#/store';
import { useAccountPromotionScrcpyStore } from '#/store/modules/AccountPromotionScrcpy';

import ChipGrid from './components/ChipGrid.vue';
import DeviceDetailPanel from './components/DeviceDetailPanel.vue';
import FilterBar from './components/FilterBar.vue';
import MatrixScrcpyFloatLayer from './components/MatrixScrcpyFloatLayer.vue';
import ProjectGroupPanel from './components/ProjectGroupPanel.vue';
import ProjectSidebar from './components/ProjectSidebar.vue';
import StatsCards from './components/StatsCards.vue';
import Toolbar from './components/Toolbar.vue';
import { useMatrixView } from './composables/useMatrixView';

defineOptions({ name: 'MatrixView' });

const matrixView = useMatrixView();
provide('matrixView', matrixView);
/** 右侧详情 / 浮窗开关机成功 → 同步左侧矩阵卡片状态 */
provide('updateDetailStatus', matrixView.applyScrcpyPowerStatus);

const scrcpyStore = useAccountPromotionScrcpyStore();
const floatStore = useMatrixScrcpyFloatStore();
const deviceDetailRef = ref<InstanceType<typeof DeviceDetailPanel>>();
const floatLayerRef = ref<InstanceType<typeof MatrixScrcpyFloatLayer>>();
const { showDetailPanel, clearScrcpyFloats, scrcpyFloats, clearSelection } = matrixView;

/**
 * 详情栏走 embeddedVisible*；浮窗走独立 matrixScrcpyFloatStore.visible*。
 * 两处弹窗共用同一组组件，visible 取并集。
 */
const visibleAPK = computed(
  () => scrcpyStore.embeddedVisibleAPK || floatStore.visibleAPK,
);
const visibleResolutionRatio = computed(
  () =>
    scrcpyStore.embeddedVisibleResolutionRatio ||
    floatStore.visibleResolutionRatio,
);
const visibleLocationForm = computed(
  () => scrcpyStore.embeddedVisibleLocationForm || floatStore.visibleLocationForm,
);

/** 浮窗打开的弹窗走 matrixFloat；详情栏仍走原有 pageType */
const apkPageType = computed(() =>
  floatStore.visibleAPK ? 'matrixFloat' : 'matrixView',
);
const resolutionPageType = computed(() =>
  floatStore.visibleResolutionRatio ? 'matrixFloat' : 'accountScrcpy',
);
const locationPageType = computed(() =>
  floatStore.visibleLocationForm ? 'matrixFloat' : 'accountScrcpy',
);

function closeApkModal() {
  scrcpyStore.closeEmbeddedModal('embeddedVisibleAPK');
  floatStore.visibleAPK = false;
}
function closeResolutionModal() {
  scrcpyStore.closeEmbeddedModal('embeddedVisibleResolutionRatio');
  floatStore.visibleResolutionRatio = false;
}
function closeLocationModal() {
  scrcpyStore.closeEmbeddedModal('embeddedVisibleLocationForm');
  floatStore.visibleLocationForm = false;
}

/** 有浮窗时走浮窗实例（同投屏矩阵大屏）；否则走详情栏投屏 */
async function setScrcpyOp(params: Record<string, unknown>) {
  if (scrcpyFloats.value.length > 0) {
    await floatLayerRef.value?.setScropt?.(params);
    return;
  }
  await deviceDetailRef.value?.setScrcpyOp(params);
}

onBeforeUnmount(() => {
  clearSelection();
  scrcpyStore.dismissMatrixEmbeddedScrcpy();
  clearScrcpyFloats();
  floatStore.resetState();
});

/** 切走时只清矩阵内嵌大屏，勿 dismiss 全量 store（会冲掉账号页刚打开的日程抽屉） */
onDeactivated(() => {
  // 详情弹窗 append-to-body：切走时关闭并清空选中，避免弹窗留在其它页面上
  clearSelection();
  scrcpyStore.dismissMatrixEmbeddedScrcpy();
  clearScrcpyFloats();
  // 浮窗状态在独立 store 内，切页只清自己，不得触碰投屏矩阵（ProjectionMatrix）的选设备状态
  floatStore.resetState();
});
</script>

<template>
  <Page auto-content-height content-class="h-full !p-0">
    <div class="matrix-view">
      <!-- 与调度中心相同：el-splitter collapsible 分割条折叠 -->
      <el-splitter lazy class="matrix-splitter">
        <el-splitter-panel collapsible :resizable="false" size="240px">
          <div class="left-panel">
            <ProjectSidebar />
          </div>
        </el-splitter-panel>

        <el-splitter-panel :resizable="false">
          <div class="main-content">
            <StatsCards />
            <FilterBar />
            <Toolbar />

            <div class="matrix-workspace">
              <div class="grid-area">
                <ChipGrid />
              </div>
            </div>
          </div>
        </el-splitter-panel>
      </el-splitter>

      <ProjectGroupPanel />

      <!-- 设备详情/投屏：用独立弹窗展示，不再挤占右侧网格宽度，避免设备卡片被裁剪/遮挡 -->
      <el-dialog
        :model-value="showDetailPanel"
        append-to-body
        class="matrix-detail-dialog"
        destroy-on-close
        draggable
        :close-on-click-modal="false"
        title="设备详情"
        top="4vh"
        width="920px"
        @update:model-value="(v: boolean) => { if (!v) clearSelection(); }"
      >
        <div class="matrix-detail-dialog__body">
          <DeviceDetailPanel ref="deviceDetailRef" />
        </div>
      </el-dialog>

      <!-- 双击详情投屏浮出的可拖动浮窗层（最多 3 个，互不重叠） -->
      <MatrixScrcpyFloatLayer ref="floatLayerRef" />

      <UploadApk
        :page-type="apkPageType"
        :visible="visibleAPK"
        @close="closeApkModal"
      />
      <ResolutionRatio
        :page-type="resolutionPageType"
        :visible="visibleResolutionRatio"
        @set-scropt="setScrcpyOp"
        @close="closeResolutionModal"
      />
      <LocationForm
        :page-type="locationPageType"
        :visible="visibleLocationForm"
        @close="closeLocationModal"
      />
    </div>
  </Page>
</template>

<style lang="scss" scoped>
.matrix-view {
  box-sizing: border-box;
  height: 100%;
  min-height: 0;
  /* 左右空隙略收，贴近侧栏 */
  padding: 12px 10px;
  /* 浅色：同色相略暗；暗色：#01FF5E */
  --matrix-success: #00d952;
  /* 与原型一致：微软雅黑；数字区分只改字号/粗细 */
  font-family: 'Microsoft YaHei', '微软雅黑', sans-serif;
  font-variant-numeric: tabular-nums;

  :deep(.el-button),
  :deep(.el-input__wrapper),
  :deep(.el-input__inner),
  :deep(.el-select__wrapper),
  :deep(.el-select__selected-item),
  :deep(.el-tag),
  :deep(.el-dropdown-menu__item) {
    font-family: inherit;
  }
}

:global(html.dark) .matrix-view {
  --matrix-success: #01ff5e;
}

.matrix-splitter,
.workspace-splitter {
  height: 100%;
}

/* 左右留出空隙，露出左侧圆角框的右侧圆角；分割条本身不画线 */
.matrix-splitter {
  :deep(.el-splitter-bar) {
    flex: 0 0 4px !important;
    width: 4px !important;
    margin: 0;
    background: transparent;
    border: none;
    box-shadow: none;

    .el-splitter-bar__dragger::before {
      display: none;
    }
  }
}

.left-panel,
.main-content {
  box-sizing: border-box;
  height: 100%;
  overflow: hidden;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
}

.main-content {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
  min-height: 0;
  padding: 0 12px 12px;
  /* 右侧最外层边框去掉 */
  border: none;
  border-radius: 0;
  background: transparent;
}

.matrix-workspace {
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
}

.grid-area,
.detail-area {
  height: 100%;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
}
</style>

<style lang="scss">
/* 设备详情/投屏弹窗（append-to-body，需非 scoped）：固定合理高度，内部滚动 */
.matrix-detail-dialog {
  max-width: 94vw;

  .el-dialog__body {
    padding: 0 12px 12px;
  }
}

.matrix-detail-dialog__body {
  height: min(78vh, 780px);
  min-height: 420px;
  overflow: hidden;
}
</style>
