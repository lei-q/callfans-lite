<script setup lang="ts">
/**
 * ProjectExportDropdown — 项目数据导出下拉菜单
 *
 * 提供项目数据导出操作的入口按钮与下拉选项。
 * - 报告导出：调用 exportDispatchReportApi 下载项目报告
 * - 截图记录：调用 exportDispatchScreenshotApi 下载截图记录
 *
 * SVG 使用内联 + currentColor 以跟随按钮主色调。
 */
import { ref } from 'vue';
import { storeToRefs } from 'pinia';
import { ElMessage } from 'element-plus';
import { $t } from '@vben/locales';

import { exportDispatchBriefingApi, exportDispatchScreenshotApi } from '#/api';
import { useDispatchTaskStore } from '#/store';
import {
  resolveBlobDownloadResponse,
  triggerBrowserFileDownload,
} from '#/utils/file-download';

const dispatchStore = useDispatchTaskStore();
const { selectedProject } = storeToRefs(dispatchStore);

const exportLoading = ref(false);

/** 导出方法映射：command → API + 文件名前缀 */
const EXPORT_HANDLERS: Record<
  string,
  {
    api: (data: { projectId: string }) => Promise<any>;
    filename: string;
    label: string;
  }
> = {
  reportExport: {
    api: exportDispatchBriefingApi,
    filename: 'project-report',
    label: $t('dispatchCenter.dashboard.reportExport'),
  },
  screenshotRecord: {
    api: exportDispatchScreenshotApi,
    filename: 'screenshot-record',
    label: $t('dispatchCenter.dashboard.screenshotRecord'),
  },
};

async function handleProjectExport(command: string) {
  if (exportLoading.value) return;

  const handler = EXPORT_HANDLERS[command];
  if (!handler) return;

  const projectId = selectedProject.value;

  exportLoading.value = true;
  try {
    const response = await handler.api({ projectId });
    const { blob, filename } = resolveBlobDownloadResponse(
      response,
      `${handler.filename}-${Date.now()}.xlsx`,
    );
    triggerBrowserFileDownload(
      blob,
      filename || `${handler.filename}-${Date.now()}.xlsx`,
    );
    ElMessage.success(`${$t('common.exportSuccess')}`);
  } catch {
    ElMessage.error(`${$t('common.exportFailed')}`);
  } finally {
    exportLoading.value = false;
  }
}
</script>

<template>
  <el-dropdown
    class="self-start"
    trigger="click"
    @command="handleProjectExport"
  >
    <el-button link :loading="exportLoading">
      <div class="flex items-center gap-1">
        <svg
          class="h-[18px] w-[18px] shrink-0"
          viewBox="0 0 44 35"
          fill="none"
          aria-hidden="true"
        >
          <path
            d="M27.5 18.9165H38.5"
            stroke="currentColor"
            stroke-width="2.08333"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
          <path
            d="M33 13.4165L38.5 18.9165L33 24.4165"
            stroke="currentColor"
            stroke-width="2.08333"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
          <path
            d="M19.25 1.5V19.8333C19.25 26.0108 13.5986 32.2696 8.25 34.5"
            stroke="currentColor"
            stroke-width="2.08333"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
          <path
            d="M38.5 8.83333V4.25C38.5 2.73122 37.2688 1.5 35.75 1.5H8.25C6.73122 1.5 5.5 2.73122 5.5 4.25V31.75C5.5 33.2688 6.73122 34.5 8.25 34.5H35.75C37.2688 34.5 38.5 33.2688 38.5 31.75V28.5417"
            stroke="currentColor"
            stroke-width="2.08333"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
        </svg>
        <span>{{ $t('dispatchCenter.dashboard.projectExport') }}</span>
      </div>
    </el-button>
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item command="reportExport">
          {{ $t('dispatchCenter.dashboard.reportExport') }}
        </el-dropdown-item>
        <el-dropdown-item command="screenshotRecord">
          {{ $t('dispatchCenter.dashboard.screenshotRecord') }}
        </el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>
