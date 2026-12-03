<script setup lang="ts">
/**
 * Command — 指令监视台
 *
 * 实时展示调度系统下发的指令列表。
 * 数据通过 store.fetchJobTasks 的 WebSocket 统一推送（与 jobTasks 共用同一连接），
 * commandList 由 store 自动维护，组件仅需读取展示。
 *
 * 后端每次返回的最新消息在下标 0，滚动到底部加载更早的历史数据（前端分页）。
 *
 * @module DispatchCenter/core-data-dashboard/command
 */
import { computed, onUnmounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import {
  CircleCheck,
  CircleClose,
  Clock,
  Loading,
  RemoveFilled,
} from '@element-plus/icons-vue';
import { storeToRefs } from 'pinia';

import { useDispatchTaskStore } from '#/store';

import {
  applyCommandFilter,
  classifyCommandStatus,
  getFailReason,
  nextDisplayLimit,
} from './commandFilters';

const dispatchStore = useDispatchTaskStore();
const { commandFilter, commandList, selectedProject } =
  storeToRefs(dispatchStore);

/** 仅看异常（失败 / 取消） */
const onlyAbnormal = ref(false);

/** 应用过滤后的指令列表（最新在前） */
const filteredCommands = computed(() =>
  applyCommandFilter(commandList.value, {
    deviceId: commandFilter.value.deviceId,
    eventId: commandFilter.value.eventId,
    onlyAbnormal: onlyAbnormal.value,
  }),
);

const hasActiveFilter = computed(
  () =>
    !!commandFilter.value.eventId ||
    !!commandFilter.value.deviceId ||
    onlyAbnormal.value,
);

/** 结果图标 + 颜色（图标 + 颜色双重表达，不只靠颜色） */
const RESULT_META = {
  cancel: { color: '#E6A23C', icon: RemoveFilled, key: 'resultCancel' },
  fail: { color: '#F56C6C', icon: CircleClose, key: 'resultFail' },
  pending: { color: '#909399', icon: Clock, key: 'resultPending' },
  running: { color: '#409EFF', icon: Loading, key: 'resultRunning' },
  success: { color: '#67C23A', icon: CircleCheck, key: 'resultSuccess' },
} as const;

function resultMeta(item: Record<string, any>) {
  return RESULT_META[classifyCommandStatus(item.taskStatus)];
}

function failReasonOf(item: Record<string, any>) {
  const r = classifyCommandStatus(item.taskStatus);
  return r === 'fail' || r === 'cancel' ? getFailReason(item) : '';
}

/** 定位到设备 / 事件：设置 store 联动过滤 */
function locateDevice(item: Record<string, any>) {
  dispatchStore.setCommandFilter({
    deviceId: String(item.deviceId),
    label: item.deviceIp,
  });
}
function locateEvent(item: Record<string, any>) {
  dispatchStore.setCommandFilter({
    eventId: String(item.eventId),
    label: item.programName,
  });
}

/** 每次加载的条数 */
const PAGE_SIZE = 20;
/** 当前展示条数上限（滚动到底部递增） */
const displayLimit = ref(PAGE_SIZE);

/** 可见的指令列表切片（最新在前，index 0 = 最新） */
const visibleCommands = computed(() =>
  filteredCommands.value.slice(0, displayLimit.value),
);

/** 是否还有更多历史数据 */
const hasMore = computed(
  () => displayLimit.value < filteredCommands.value.length,
);

/** el-scrollbar 的 @scroll emit 归一化对象 { scrollTop, scrollLeft }，不含 clientHeight/scrollHeight。
 *  使用 template ref 直接读取滚动容器的 DOM 属性。 */
const scrollbarRef = ref<{ wrapRef: HTMLElement }>();

/**
 * 滚动期间禁用所有 el-tooltip，防止 tooltip popup 定位
 * 因 Popper.js 未能感知 el-scrollbar 内部滚动而漂移。
 *
 * 策略：滚轮事件触发时立即禁用，滚动停止 150ms 后恢复。
 * 禁用状态下 tooltip 不弹出；恢复后下一次 mouseenter 正常触发。
 */
const tooltipsDisabled = ref(false);
let wheelTimer: null | ReturnType<typeof setTimeout> = null;

function onWheel() {
  tooltipsDisabled.value = true;
  if (wheelTimer) clearTimeout(wheelTimer);
  wheelTimer = setTimeout(() => {
    tooltipsDisabled.value = false;
  }, 150);
}

onUnmounted(() => {
  if (wheelTimer) clearTimeout(wheelTimer);
});

/** 滚动到底部时加载更多历史数据 */
function onScroll() {
  const wrapEl = scrollbarRef.value?.wrapRef;
  if (!wrapEl) return;
  const { scrollTop, clientHeight, scrollHeight } = wrapEl;
  // 距离底部 < 30px 时加载更多
  if (scrollHeight - scrollTop - clientHeight < 30 && hasMore.value) {
    displayLimit.value = Math.min(
      displayLimit.value + PAGE_SIZE,
      filteredCommands.value.length,
    );
  }
}

/**
 * 展示上限：
 * - 过滤条件 / 项目变化 → 回到首批；
 * - WebSocket 仅推送新数据（长度变化）→ 保持用户已加载的条数，不再每次重置为 20（L5）。
 */
watch(
  () =>
    [
      selectedProject.value,
      onlyAbnormal.value,
      commandFilter.value.eventId,
      commandFilter.value.deviceId,
    ].join('|'),
  () => {
    displayLimit.value = nextDisplayLimit(
      displayLimit.value,
      PAGE_SIZE,
      filteredCommands.value.length,
      true,
    );
  },
);
watch(
  () => filteredCommands.value.length,
  (len) => {
    displayLimit.value = nextDisplayLimit(
      displayLimit.value,
      PAGE_SIZE,
      len,
      false,
    );
  },
);

// ========== 工具函数 ==========

/** 格式化时间戳为 HH:mm:ss，兼容 "YYYY-MM-DD HH:mm:ss" 格式 */
const formatHms = (date?: string) => {
  if (!date) return '--:--:--';
  const d = new Date(date.replace(' ', 'T'));
  if (isNaN(d.getTime())) return '--:--:--';
  const h = String(d.getHours()).padStart(2, '0');
  const m = String(d.getMinutes()).padStart(2, '0');
  const s = String(d.getSeconds()).padStart(2, '0');
  return `${h}:${m}:${s}`;
};

/**
 * 截取IPv4后两段显示，丢弃前两段，不硬编码网段
 * @param ip ipv4字符串 例: 172.25.11.21
 * @returns '11.21'，格式异常原样返回
 */
function getIpLastTwoSegments(ip: string): string {
  if (!ip) return '';
  const parts = ip.split('.');
  if (parts.length === 4) {
    return `${parts[2]}.${parts[3]}`;
  }
  // 格式不对直接原ip返回，做容错
  return ip;
}

const TASK_STATUS_BORDER: Record<string, string> = {
  BE_EXECUTED: '#409EFF', // 待执行
  IN_QUEUE: '#409EFF', // 队列中
  IN_EXECUTION: '#E6A23C', // 执行中
  SUCCESS: '#67C23A', // 成功
  FAIL: '#F56C6C', // 失败
  CANCEL: '#F56C6C', // 取消
};
</script>

<template>
  <el-card shadow="never" class="command-card">
    <template #header>
      <div class="flex items-center justify-between gap-2">
        <span>{{ $t('dispatchCenter.command.title') }}</span>
        <div class="flex items-center gap-2 text-xs">
          <el-tag
            v-if="commandFilter.eventId || commandFilter.deviceId"
            size="small"
            closable
            type="warning"
            @close="dispatchStore.clearCommandFilter()"
          >
            {{ $t('dispatchCenter.command.filtering') }}
            {{ commandFilter.label || commandFilter.eventId || commandFilter.deviceId }}
          </el-tag>
          <el-switch
            v-model="onlyAbnormal"
            size="small"
            :active-text="$t('dispatchCenter.command.onlyAbnormal')"
          />
        </div>
      </div>
    </template>
    <el-scrollbar
      ref="scrollbarRef"
      class="scroll-area"
      @scroll="onScroll"
      @wheel="onWheel"
    >
      <el-empty
        v-if="visibleCommands.length === 0"
        :description="
          hasActiveFilter && commandList.length > 0
            ? $t('dispatchCenter.command.noFilterData')
            : $t('dispatchCenter.command.noData')
        "
        :image-size="60"
      />
      <template v-else>
        <el-tooltip
          v-for="item in visibleCommands"
          :key="item.id"
          class="box-item"
          placement="top"
          :hide-after="0"
          :disabled="tooltipsDisabled"
          teleported
        >
          <template #content>
            <span>[{{ item.createTime }}]></span>
            <span
              >{{ $t('dispatchCenter.command.device')
              }}{{ item.deviceIp }}，</span
            >
            <span
              >{{ $t('dispatchCenter.command.executeEvent')
              }}{{ item.programName }}</span
            >
            <span v-if="item.likeNum"> x {{ item.likeNum }}</span>
            <span :style="{ color: TASK_STATUS_BORDER[item.taskStatus] }">{{
              item.taskStatusName
            }}</span>
            <div v-if="failReasonOf(item)" class="mt-1">
              {{ $t('dispatchCenter.command.failReason') }}：{{
                failReasonOf(item)
              }}
            </div>
          </template>
          <div
            class="command-row h-20px my-1.5 grid grid-cols-[60px_16px_auto_auto] items-center gap-2 text-[13px]"
          >
            <span>[{{ formatHms(item.createTime) }}]></span>
            <!-- 执行结果：图标 + 颜色 -->
            <el-icon
              :style="{ color: resultMeta(item).color }"
              :title="$t(`dispatchCenter.command.${resultMeta(item).key}`)"
              :class="{ 'is-loading': resultMeta(item).key === 'resultRunning' }"
            >
              <component :is="resultMeta(item).icon" />
            </el-icon>
            <p class="truncate">
              <span>
                {{ $t('dispatchCenter.command.device')
                }}{{ getIpLastTwoSegments(item.deviceIp) }}，</span
              >
              <span>{{ item.programName }}</span>
              <span v-if="item.likeNum"> x {{ item.likeNum }}</span>
              <!-- <span>{{ item.taskStatusName }}</span> -->
            </p>
            <!-- 定位到设备 / 事件 -->
            <span class="locate-actions" @click.stop>
              <el-link
                type="primary"
                :underline="false"
                @click="locateDevice(item)"
                >{{ $t('dispatchCenter.command.locateDevice') }}</el-link
              >
              <el-link
                type="primary"
                :underline="false"
                @click="locateEvent(item)"
                >{{ $t('dispatchCenter.command.locateEvent') }}</el-link
              >
            </span>
          </div>
        </el-tooltip>
        <div v-if="hasMore" class="load-more-hint">
          {{ $t('dispatchCenter.deviceList.loading') }}
        </div>
        <div v-else class="load-complete-hint">
          {{ $t('dispatchCenter.command.allLoaded') }}
        </div>
      </template>
    </el-scrollbar>
  </el-card>
</template>

<style lang="scss" scoped>
.command-card {
  height: 100%;
  display: flex;
  flex-direction: column;

  :deep(.el-card__body) {
    flex: 1;
    overflow: hidden;
    padding: 8px 12px;
  }
}

.command-row {
  .locate-actions {
    display: none;
    gap: 8px;
    font-size: 12px;
  }

  &:hover .locate-actions {
    display: inline-flex;
  }
}

.scroll-area {
  height: 100%;
}

.load-more-hint {
  text-align: center;
  padding: 8px 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.load-complete-hint {
  text-align: center;
  padding: 8px 0;
  font-size: 12px;
  color: var(--el-text-color-placeholder);
}
</style>
