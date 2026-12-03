<script setup>
/**
 * DispatchCenter — 调度中心主页面
 *
 * 使用 el-splitter 三栏分屏布局：
 * - 左侧：任务管理 + 设备池（垂直分屏）
 * - 中部：核心数据看板 + 时间线（垂直分屏）
 * - 右侧：策略指挥台
 *
 * 各面板均为独立组件，通过 Pinia store 共享调度任务数据。
 *
 * @module DispatchCenter
 */
import {
  computed,
  onActivated,
  onBeforeUnmount,
  onDeactivated,
  onMounted,
  ref,
} from 'vue';
import { Page } from '@vben/common-ui';
import { storeToRefs } from 'pinia';

import TaskManager from './taskManager/index.vue';
// import SchemeB from '#/components/multi-track-timeline/index.vue';
import TimeLine from './time-line/index.vue';
import DevicePool from './device-pool/index.vue';
import CoreDataDashboard from './core-data-dashboard/index.vue';
import StrategyCommandConsole from './strategy-command-console/index.vue';
import { useDispatchTaskStore } from '#/store';

/** 批量编辑权限控制：true=允许批量编辑, false=显示蒙版禁止操作 */
const batchEditable = ref(false);

const dispatchStore = useDispatchTaskStore();
const {
  selectedEvent,
  batchSelectedEvents,
  selectedProject,
  taskList,
  taskListLoading,
} = storeToRefs(dispatchStore);

const taskManagerRef = ref(null);

function focusProjectSelect() {
  const select = document.querySelector(
    '.dispatch-project-select .el-select__wrapper',
  );
  if (!select) return;
  select.scrollIntoView({ behavior: 'smooth', block: 'center' });
  select.click();
}

/** 是否有事件被选中（单选或批量），用于控制策略指挥台面板显隐 */
const hasSelectedEvent = computed(
  () => selectedEvent.value !== null || batchSelectedEvents.value.length > 0,
);

/**
 * 策略指挥台显隐：选中项目后始终渲染——
 * 无选中事件时展示「项目默认策略」，选中事件时展示该事件策略。
 */
const showStrategyConsole = computed(
  () => !!selectedProject.value || hasSelectedEvent.value,
);

// 页面离开时释放 WebSocket / 定时器；keepAlive 缓存场景用 deactivated/activated 处理
onMounted(() => {
  dispatchStore.resumeRealtime();
});
onActivated(() => {
  dispatchStore.resumeRealtime();
});
onDeactivated(() => {
  dispatchStore.disposeRealtime();
});
onBeforeUnmount(() => {
  dispatchStore.disposeRealtime();
});
</script>

<template>
  <Page auto-content-height>
    <el-splitter lazy>
      <el-splitter-panel collapsible :resizable="false" size="340px">
        <el-splitter layout="vertical" lazy>
          <el-splitter-panel collapsible :resizable="false" size="220px">
            <!-- 任务管理 -->
            <TaskManager ref="taskManagerRef" />
          </el-splitter-panel>
          <el-splitter-panel collapsible :resizable="false">
            <!-- 设备池 -->
            <DevicePool />
          </el-splitter-panel>
        </el-splitter>
      </el-splitter-panel>

      <el-splitter-panel collapsible :resizable="false">
        <div
          v-if="!selectedProject && !taskListLoading"
          class="flex h-full items-center justify-center"
        >
          <el-empty
            :description="
              $t('dispatchCenter.taskManager.selectProjectHint')
            "
          >
            <el-button
              v-if="taskList.length === 0"
              type="primary"
              @click="taskManagerRef?.openCreateProject()"
            >
              {{ $t('dispatchCenter.taskManager.createProjectButton') }}
            </el-button>
            <el-button v-else type="primary" @click="focusProjectSelect">
              {{ $t('dispatchCenter.taskManager.selectProjectButton') }}
            </el-button>
          </el-empty>
        </div>
        <el-splitter v-else layout="vertical" lazy>
          <el-splitter-panel collapsible :resizable="false" size="360px">
            <!-- 核心数据看板 -->
            <CoreDataDashboard />
          </el-splitter-panel>
          <el-splitter-panel collapsible :resizable="false">
            <!-- 时间线 -->
            <TimeLine />
          </el-splitter-panel>
        </el-splitter>
      </el-splitter-panel>

      <el-splitter-panel
        v-if="showStrategyConsole"
        collapsible
        :resizable="false"
        size="30%"
      >
        <!-- 策略指挥台 -->
        <StrategyCommandConsole :batch-editable="batchEditable" />
      </el-splitter-panel>
    </el-splitter>
  </Page>
</template>

<style lang="scss" scoped>
:deep(.el-splitter-panel) {
  // padding: 12px 16px;
  overflow: hidden;
}
:deep(.el-card__body) {
  padding: 12px 20px;
}
</style>
