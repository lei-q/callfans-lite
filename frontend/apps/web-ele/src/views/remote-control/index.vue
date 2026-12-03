<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue';
import { useRoute } from 'vue-router';

import { ElMessage } from 'element-plus';

import { useRemoteControlStore } from '#/store';
import { useRemoteControlI18n, normalizeRemoteControlLocale } from './i18n';

import ConfirmDialog from './confirm-dialog/index.vue';
import GenericEvents from './generic-events/index.vue';
import InstructionRecords from './instruction-records/index.vue';
import ProjectHeader from './project-header/index.vue';
// import StatusBar from './status-bar/index.vue';
import RunningEvents from './running-events/index.vue';

defineOptions({ name: 'RemoteControl' });

const route = useRoute();
const store = useRemoteControlStore();
// 自建 i18n：由 URL 参数 i18n 驱动（不依赖框架内 i18n）
const { t } = useRemoteControlI18n();

/** projectId 校验是否通过 */
const projectIdValid = ref(false);

/** 页面错误信息 */
const errorMsg = ref('');

onMounted(() => {
  document.title = t('pageTitle');

  const pid = route.query.projectId as string;
  if (!pid) {
    errorMsg.value = t('missingProjectId');
    ElMessage.error(errorMsg.value);
    return;
  }

  store.setProjectId(pid);
  projectIdValid.value = true;

  // locale 取自 route.query.i18n，默认 'zh-CN'（简体中文）
  const locale = normalizeRemoteControlLocale(route.query.i18n as string | undefined);

  // 初始化 WebSocket 连接（建连即推送 project_overview，projectName 从 WS 取得）
  store.connect(pid, locale);
});

onUnmounted(() => {
  store.reset();
});
</script>

<template>
  <main class="remote-control">
    <!-- 项目 ID 缺失提示 -->
    <div v-if="!projectIdValid" class="remote-control__error">
      <p class="remote-control__error-text">
        {{ errorMsg || t('paramError') }}
      </p>
    </div>

    <!-- 正常页面 -->
    <section v-else class="remote-control__panel">
      <!-- 头部：项目信息 + 设备在线（project_overview） -->
      <ProjectHeader
        :project-id="store.projectId"
        :project-name="store.projectName"
        :project-status="store.projectStatus"
        :project-status-name="store.projectStatusName"
        :online-count="store.onlineCount"
        :total-devices="store.totalDevices"
        :idle-count="store.idleCount"
        :active-count="store.activeCount"
        :live-room-status="store.liveRoomStatus"
        :live-room-is-over="store.liveRoomIsOver"
        :target-water-level="store.targetWaterLevel"
        @refresh="store.refreshOverview"
      />

      <!-- 状态栏 -->
      <!-- <StatusBar :notice="store.notice" /> -->

      <!-- 正在运行的事件 -->
      <RunningEvents :events="store.runningEvents" />

      <!-- 主体：即时控制 -->
      <div class="remote-control__grid">
        <!-- 通用临时事件 -->
        <GenericEvents
          v-model:kind="store.action"
          v-model:range="store.range"
          v-model:comment="store.content"
          v-model:target-url="store.targetUrl"
          v-model:keyword="store.keyword"
          :loading="store.executeLoading"
          :disabled="store.executeDisabled"
          @execute="store.requestExecute"
        />
      </div>

      <!-- 我的指令 -->
      <InstructionRecords
        :records="store.records"
        :progress-groups="store.progressGroups"
      />

      <!-- 确认弹窗 -->
      <ConfirmDialog
        :visible="store.dialogVisible"
        :pending="store.pending"
        @confirm="store.execute"
        @cancel="store.closeDialog"
        @closed="store.cancelAction"
      />
    </section>
  </main>
</template>

<style scoped>
.remote-control {
  min-height: 100vh;
  padding: 16px;
  background: #eef2f7;
  font-family: Inter, 'Noto Sans SC', system-ui, sans-serif;
  color: #172033;
}

@media (min-width: 1024px) {
  .remote-control {
    padding: 32px;
  }
}

.remote-control__panel {
  max-width: 1060px;
  margin: 0 auto;
  overflow: hidden;
  border-radius: 16px;
  background: #fff;
  box-shadow: 0 24px 70px rgb(45 65 95 / 12%);
}

.remote-control__error {
  max-width: 1060px;
  margin: 0 auto;
  padding: 48px 24px;
  text-align: center;
}

.remote-control__error-text {
  font-size: 16px;
  color: #dd5151;
}

.remote-control__grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: 28px;
  padding: 24px;
}

@media (min-width: 1024px) {
  .remote-control__grid {
    padding: 32px;
  }
}
</style>
