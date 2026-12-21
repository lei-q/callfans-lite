<script setup lang="ts">
/**
 * ProjectInfo — 项目信息展示
 *
 * 显示当前选中项目的基本信息：
 * - 项目名称
 * - 项目状态标签
 * - 剩余时间
 * - 已执行时间
 *
 * 数据通过 props 从父组件 core-data-dashboard 传入。
 */
import { computed } from 'vue';

import { Notification } from '#/components/AppIcon/element-plus';
import { ElMessage } from 'element-plus';
import { preferences } from '@vben/preferences';

import { $t } from '@vben/locales';

import {
  formatProjectStatus,
  formatRemainingDuration,
} from '#/views/DispatchCenter/utils';

const props = defineProps<{
  /** 项目名称 */
  projectName?: string | null;
  /** 项目 ID */
  projectId?: string | null;
  /** 项目状态枚举值 */
  projectStatus?: string | null;
  /** 项目状态中文名称 */
  projectStatusName?: string | null;
  /** 项目开始时间（毫秒时间戳） */
  projectStartTime?: number | null;
  /** 实时剩余时间（毫秒，<=0 表示已结束，null 表示无数据） */
  remainingMs?: number | null;
  /** 实时已执行时间（格式化字符串） */
  executedTime: string;
}>();

/** 剩余时间展示文案：由原始毫秒数在此处格式化与判断 */
const remainingTimeText = computed(() => {
  const ms = props.remainingMs;
  if (ms == null) return '--';
  if (ms <= 0) return $t('dispatchCenter.dashboard.ended');
  return formatRemainingDuration(ms);
});

/** 处理下拉菜单命令 */
function handleCommand(command: string) {
  if (command === 'copy-link') {
    // 处理复制链接逻辑
    const { origin, pathname } = window.location;

    const url = import.meta.env.DEV
      ? `${origin}/remote-control`
      : `${origin}${pathname}/#/remote-control`;

    const link = `${url}?projectId=${props.projectId}&i18n=${preferences.app.locale}`;
    navigator.clipboard.writeText(link);
    ElMessage.success($t('dispatchCenter.dashboard.linkCopied'));
  }
}
</script>

<template>
  <div class="flex items-center gap-4">
    <el-icon><Notification /></el-icon>
    <div class="flex flex-col gap-2.5">
      <div
        class="flex items-center gap-2.5"
        v-if="projectName || projectStartTime"
      >
        <el-dropdown placement="top-start" @command="handleCommand">
          <span class="text-xl font-bold">{{ projectName }} </span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="copy-link">{{
                $t('dispatchCenter.dashboard.copyLink')
              }}</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-tag
          v-if="projectStatus"
          :type="formatProjectStatus(projectStatus)"
          size="small"
        >
          {{ projectStatusName }}
        </el-tag>
        <el-tag
          v-if="
            !['CONFIGURING', 'FINISHED'].includes(projectStatus ?? '') &&
            projectStartTime
          "
          type="primary"
        >
          <template v-if="remainingMs != null && remainingMs > 0">
            {{ $t('dispatchCenter.dashboard.remainingTime') }}
          </template>
          {{ remainingTimeText }}
        </el-tag>
      </div>
      <span
        v-if="
          !['CONFIGURING', 'FINISHED'].includes(projectStatus ?? '') &&
          projectStartTime
        "
        class="text-sm"
      >
        {{ $t('dispatchCenter.dashboard.executing', { time: executedTime }) }}
      </span>
      <span v-if="!projectName" class="text-sm text-gray-400">
        {{ $t('dispatchCenter.dashboard.selectProject') }}
      </span>
    </div>
  </div>
</template>
