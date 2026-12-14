<script setup lang="ts">
// @ts-nocheck
import { provide, reactive, toRef } from 'vue';

import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';

import { openAiBot } from '#/components/AiBot/bot-bus';
import LocationForm from '#/components/LocationForm/index.vue';
import ResolutionRatio from '#/components/ResolutionRatio/index.vue';
import LiteScreen from '#/components/LiteScreen/index.vue';
import ScrcpyAll from '#/components/Scrcpy/WebAdb/index.vue';
import { resolveViewerKind } from '#/components/Scrcpy/WebAdb/utils/viewer-kind';
import UploadApk from '#/components/upload/apk/index.vue';

import CommunityReader from './components/CommunityReader.vue';
import CommunityTable from './components/CommunityTable.vue';
import DataTable from './components/DataTable.vue';
import FilterSection from './components/FilterSection.vue';
import PlatformSelector from './components/PlatformSelector.vue';
import TabSwitcher from './components/TabSwitcher.vue';
import { useActivityPage } from './composables/useActivityPage';

const activityPage = useActivityPage();
provide('updateDetailStatus', activityPage.updateDetailStatus);
/** reactive 包装后模板内会解包嵌套的 ref/computed，避免子组件收到 Ref 对象 */
const page = reactive(activityPage);
/** 模板 ref 须绑定顶层 Ref，与子组件内的 filterSectionRef / scrcpyRef 对应 */
const filterSectionRef = toRef(page, 'filterSectionRef');
const scrcpyRef = toRef(page, 'scrcpyRef');

/** 「AI 问数」：打开机器人，让它先看表结构再按问题查数据中心数据 */
function askAiData() {
  openAiBot($t('aiBot.askDataPrompt'));
}
</script>

<template>
  <Page auto-content-height content-class="flex h-full min-h-0 flex-col p-4">
    <div class="activity-page">
      <div class="activity-page__top">
        <PlatformSelector
          :current-platform="page.currentPlatform"
          :platforms="page.platforms"
          @change="page.changePlatform"
        />

        <el-button size="small" type="primary" plain @click="askAiData">
          {{ $t('aiBot.askData') }}
        </el-button>

        <TabSwitcher
          :tabs="page.allTabs"
          :current-tab="page.currentTab"
          @change="page.changeTab"
          @close="page.closeTab"
        />

        <div
          v-if="page.matrixDevices.length && page.currentTab !== 'hotRank'"
          class="matrix-device-bar"
        >
          <div class="matrix-device-ips">
            <span
              v-for="item in page.matrixDevices"
              :key="item.deviceId || item.deviceIp"
              class="matrix-device-ip"
            >
              {{ item.deviceIp || item.deviceId }}
            </span>
          </div>
          <el-button size="small" type="primary" @click="page.handleSelectMatrixDevices">
            {{
              page.matrixFilterActive
                ? $t('activity.matrixSelected')
                : $t('common.selected')
            }}
          </el-button>
          <el-button size="small" text @click="page.clearMatrixDevices">
            {{ $t('common.cancel') }}
          </el-button>
        </div>

        <FilterSection
          ref="filterSectionRef"
          :filters="page.filters"
          :current-tab="page.currentTab"
          :current-platform="page.currentPlatform"
          :platforms="page.platforms"
          :is-dynamic-tab="page.isDynamicTab"
          :is-community-tab="page.isCommunityTab"
          :is-community-dynamic-tab="page.isCommunityDynamicTab"
          :is-cool-app="page.currentPlatform === page.COOL_APP_ID"
          :customize-config="page.customizeConfig"
          @export="page.handleExport"
          @search="page.handleSearch"
          @update-highlight-conditions="page.handleHighlightConditions"
          @update-columns="page.handleUpdateColumns"
        />
      </div>

      <div class="activity-page__body">
        <div v-if="page.isCommunityTab" class="community-layout">
          <div class="left">
            <CommunityTable
              :table-data="page.tableData"
              :columns="page.columns"
              :loading="page.loading"
              :pagination="page.pagination"
              :current-platform="page.currentPlatform"
              :selected-row-keys="page.selectedRowKeys"
              @table-change="page.handleTableChange"
              @view-device="page.handleViewDevice"
              @lock="page.handleLock"
              @unlock="page.handleUnlock"
              @delete="page.handleDelete"
              @view-message="page.handleViewMessage"
              @show-markdown-loading="page.handleShowMarkdownLoading"
              @show-markdown="page.handleShowMarkdown"
              @update-agent-local="() => null"
              @refresh-list="page.handleSearch"
              @update:selected-row-keys="(v) => (page.selectedRowKeys = v)"
            />
          </div>
          <div class="right">
            <CommunityReader
              :file-content="page.selectedFileContent"
              :file-name="page.selectedFileName"
              :markdown-title="page.markdownTitle"
              :markdown-content="page.markdownContent"
              :markdown-loading="page.markdownLoading"
              :message-content="page.messageContent"
              :message-loading="page.messageLoading"
              :content-type="page.contentType"
              :selected-row-keys="page.selectedRowKeys"
              :table-data="page.tableData"
              @analyze="page.handleCommunityAnalysis(false)"
              @merge-analysis="page.handleCommunityAnalysis(true)"
              @community-download="page.handleCommunityDownload"
            />
          </div>
        </div>

        <DataTable
          v-else
          :current-tab="page.currentTab"
          :is-cool-app="page.currentPlatform === page.COOL_APP_ID"
          :table-data="page.tableData"
          :columns="page.columns"
          :loading="page.loading"
          :pagination="page.pagination"
          :selected-row-keys="page.selectedRowKeys"
          :highlight-conditions="page.highlightConditions"
          :total-stats="page.totalStats"
          :group-list="page.groupList"
          :group-list-loading="page.groupListLoading"
          :group-popover-account-id="page.groupPopoverAccountId"
          @table-change="page.handleTableChange"
          @view-content="() => null"
          @view-material="() => null"
          @view-device="page.handleViewDevice"
          @lock="page.handleLock"
          @unlock="page.handleUnlock"
          @delete="page.handleDelete"
          @total-posts-click="page.handleTotalPostsClick"
          @update-remark="page.handleUpdateRemark"
          @group-count-click="page.handleGroupCountClick"
          @group-popover-change="page.handleGroupPopoverChange"
          @community-item-click="page.handleCommunityItemClick"
          @update:selected-row-keys="(v) => (page.selectedRowKeys = v)"
        />
      </div>

      <LiteScreen
        v-if="page.scrcpyVisible && page.scrcpyStore.scrcpyRows[0] && resolveViewerKind(page.scrcpyStore.scrcpyRows[0] as any) !== 'vmaos'"
        :key="page.scrcpyStore.scrcpyRows[0]?.deviceId || page.scrcpyStore.scrcpyRows[0]?.deviceIp"
        :device="page.scrcpyStore.scrcpyRows[0]"
        start-large
        @large-close="page.scrcpyStore.clearActivityScrcpyContext()"
      />
      <div v-else-if="page.scrcpyVisible" class="large_screen_modal">
        <ScrcpyAll
          :key="
            page.scrcpyStore.scrcpyRows[0]?.deviceId ||
            page.scrcpyStore.scrcpyRows[0]?.deviceIp
          "
          ref="scrcpyRef"
          :device="page.scrcpyStore.scrcpyRows[0]"
          :show-checkbox="false"
          :is-header-btn="false"
          :show-operation-tab="true"
          :width-large="390"
          :show-refresh-code="!!page.scrcpyStore.scrcpyRows[0]?.twiceCheck"
          :batch-scrcpy-refresh="page.batchRefreshSuccess"
          teleport-to=".activity-page"
        />
      </div>

      <UploadApk
        page-type="accountScrcpy"
        :visible="page.scrcpyStore.visibleAPK"
        @close="page.changeStoreVisible('visibleAPK')"
      />
      <ResolutionRatio
        page-type="accountScrcpy"
        :visible="page.scrcpyStore.visibleResolutionRatio"
        @set-scropt="page.setScropt"
        @close="page.changeStoreVisible('visibleResolutionRatio')"
      />
      <LocationForm
        page-type="accountScrcpy"
        :visible="page.scrcpyStore.visibleLocationForm"
        @close="page.changeStoreVisible('visibleLocationForm')"
      />

      <el-dialog
        v-model="page.agentSelectVisible"
        class="activity-agent-dialog"
        :title="
          page.pendingIsMerge
            ? $t('activity.community.mergeAnalysisSelectAgent')
            : $t('activity.community.selectAgent')
        "
        width="420px"
        destroy-on-close
      >
        <div v-loading="page.agentLoading" class="agent-list">
          <div
            v-for="item in page.agentList"
            :key="item.id"
            class="agent-item"
            :class="{ active: page.selectedAgentId === item.id }"
            @click="page.selectedAgentId = item.id"
          >
            {{ item.settingName || '-' }}
          </div>
        </div>
        <template #footer>
          <el-button @click="page.handleAgentSelectCancel">{{
            $t('common.cancel')
          }}</el-button>
          <el-button type="primary" @click="page.handleAgentSelectConfirm">{{
            $t('common.confirm')
          }}</el-button>
        </template>
      </el-dialog>
    </div>
  </Page>
</template>

<style scoped>
/* 与 VxeGrid 列表页一致：外边距仅 Page(p-4)，单层 bg-card 白卡片 */
.activity-page {
  position: relative;
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  overflow: visible;
  background: hsl(var(--card));
  padding: 8px;
  border-radius: 0.375rem;
}

.activity-page__top {
  flex-shrink: 0;
}

.matrix-device-bar {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-bottom: 12px;
  padding: 10px 12px;
  background: var(--el-fill-color-lighter);
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
}

.matrix-device-ips {
  display: flex;
  flex: 1;
  flex-wrap: wrap;
  gap: 8px 16px;
  min-width: 0;
}

.matrix-device-ip {
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}

.activity-page__body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  overflow: auto;
}

.community-layout {
  display: grid;
  flex: 1;
  grid-template-columns: 60% 40%;
  gap: 0;
  min-height: 0;
}

.left {
  display: flex;
  min-width: 0;
  flex-direction: column;
  min-height: 0;
}

.right {
  min-width: 0;
  min-height: 0;
  overflow: auto;
}

.large_screen_modal {
  position: absolute;
  top: -20000px;
  left: -20000px;
  /* 与投屏矩阵大屏一致：避免固定定位子树在整页叠层中过低，被顶栏/Tab 盖住关闭键 */
  z-index: 300;
}

.agent-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 280px;
  overflow: auto;
}

.agent-item {
  padding: 8px 10px;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  cursor: pointer;
}

.agent-item.active {
  border-color: var(--el-color-primary);
  background: color-mix(
    in srgb,
    var(--el-color-primary) 12%,
    var(--el-bg-color)
  );
}

/* 合并分析弹框：暗色主题适配（dialog teleport 到 body，需要 :deep） */
html.dark :deep(.activity-agent-dialog .el-dialog) {
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color);
}

html.dark :deep(.activity-agent-dialog .el-dialog__header) {
  border-bottom: 1px solid var(--el-border-color-light);
}

html.dark :deep(.activity-agent-dialog .el-dialog__title) {
  color: var(--el-text-color-primary);
}

html.dark :deep(.activity-agent-dialog .el-dialog__headerbtn) {
  color: var(--el-text-color-regular);
}

html.dark :deep(.activity-agent-dialog .el-dialog__body) {
  color: var(--el-text-color-regular);
}

html.dark :deep(.activity-agent-dialog .el-dialog__footer) {
  border-top: 1px solid var(--el-border-color-light);
}

/* 暗色：分隔线与表格网格线不用浅色描边，避免黑底发白框 */
html.dark .activity-page :deep(.tab-switcher),
body.dark .activity-page :deep(.tab-switcher),
.dark .activity-page :deep(.tab-switcher) {
  border-bottom-color: var(--el-border-color);
}

html.dark .activity-page :deep(.filter-section),
body.dark .activity-page :deep(.filter-section),
.dark .activity-page :deep(.filter-section) {
  border-bottom-color: var(--el-border-color);
}

html.dark .activity-page :deep(.filter-section .filter-item label),
body.dark .activity-page :deep(.filter-section .filter-item label),
.dark .activity-page :deep(.filter-section .filter-item label) {
  color: var(--el-text-color-secondary);
}

/* 表头列名完整展示：去掉左右内边距，避免「总发帖…」等被省略 */
.activity-page :deep(.el-table__header .el-table__cell) {
  padding-left: 0;
  padding-right: 0;
}

.activity-page :deep(.el-table__header .el-table__cell .cell) {
  padding-left: 0;
  padding-right: 0;
  overflow: visible;
  text-overflow: clip;
  white-space: nowrap;
  word-break: keep-all;
}

html.dark .activity-page :deep(.el-table),
body.dark .activity-page :deep(.el-table),
.dark .activity-page :deep(.el-table) {
  --el-table-border-color: var(--el-border-color);
  --el-table-header-bg-color: var(--el-fill-color-darker);
  --el-table-tr-bg-color: var(--el-bg-color);
  --el-table-row-hover-bg-color: var(--el-fill-color-light);
}

html.dark .activity-page :deep(.el-table__inner-wrapper::before),
body.dark .activity-page :deep(.el-table__inner-wrapper::before),
.dark .activity-page :deep(.el-table__inner-wrapper::before) {
  background-color: var(--el-border-color);
}

html.dark .activity-page :deep(.el-table--border .el-table__cell),
body.dark .activity-page :deep(.el-table--border .el-table__cell),
.dark .activity-page :deep(.el-table--border .el-table__cell) {
  border-color: var(--el-border-color);
}

html.dark .activity-page :deep(.el-table__footer-wrapper td.el-table__cell),
body.dark .activity-page :deep(.el-table__footer-wrapper td.el-table__cell),
.dark .activity-page :deep(.el-table__footer-wrapper td.el-table__cell) {
  border-color: var(--el-border-color);
}
</style>
