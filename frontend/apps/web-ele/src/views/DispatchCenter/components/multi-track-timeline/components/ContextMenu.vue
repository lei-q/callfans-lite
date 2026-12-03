<script setup lang="ts">
/**
 * ContextMenu — 右键上下文菜单组件
 *
 * 根据菜单模式（创建/主事件/子事件）显示不同的操作项。
 * 支持暂停/启用、锁定状态和删除权限控制。
 *
 * @module multi-track-timeline/ContextMenu
 */

import { computed, inject } from 'vue';

import { $t } from '@vben/locales';

import type { OperationMode } from '../types';
import type { Ref } from 'vue';
import { getEventMenuAvailability } from '../menuAvailability';
import { isEventExpired, isEventEditable } from '../utils';

const props = defineProps<{
  visible: boolean;
  x: number;
  y: number;
  /** true = 空白区域创建模式 */
  createMode: boolean;
  /** true = 当前右键目标为子事件 */
  isSub: boolean;
  /** 是否启用子事件功能（默认 true） */
  allowSubEvents?: boolean;
  /** 批量选中的事件数量（>1 时启用批量删除模式） */
  batchDeleteCount?: number;
  /** 当前右键目标是否在批量选中集合中 */
  isInSelection?: boolean;
  /** 当前操作模式：single（单选）或 batch（批量多选） */
  operationMode?: OperationMode;
  /** 多选模式下禁止创建/编辑（仅允许删除） */
  disableEdit?: boolean;
  /** 事件状态（由接口返回的新 6 状态枚举） */
  eventStatus?: string;
  /** 编辑模式：true 时跳过事件状态守卫 */
  isEditMode?: boolean;
  /** 是否有已选中事件（用于显示"复制"选项） */
  hasSelection?: boolean;
  /** 是否有已复制的事件（用于显示"粘贴"选项） */
  hasCopied?: boolean;
  /** 当前事件是否为剪切态（用于隐藏"剪切"选项） */
  isCut?: boolean;
  /** 事件开始时间（用于时间边界判断） */
  eventStartTime?: number;
  /** 事件结束时间（用于时间边界判断） */
  eventEndTime?: number;
}>();

const emit = defineEmits<{
  create: [];
  edit: [];
  addSub: [];
  delete: [];
  /** 批量删除所有选中事件 */
  batchDelete: [];
  /** 暂停事件 */
  pause: [];
  /** 启用事件 */
  enable: [];
  /** 终止事件 */
  terminate: [];
  /** 复制当前选中事件 */
  copy: [];
  /** 复制指定事件（右键菜单） */
  copyEvent: [];
  /** 剪切事件（复制并删除） */
  cut: [];
  /** 粘贴已复制的事件 */
  paste: [];
}>();

/** 全局锁定状态 — 从父组件 provide 注入 */
const isLocked = inject<Ref<boolean>>('isLocked', { value: false } as Ref<boolean>);

/** 是否因锁定而全局禁用操作 */
const isGlobalLocked = computed(() => isLocked.value);

// ====== 权限控制矩阵（基于 EventStatus） ======
//
// NOT_STARTED : 编辑✓  删除✓  暂停✗  终止✗  启用✗
// STARTED     : 编辑✓  删除✗  暂停✓  终止✓  启用✗
// PAUSED      : 编辑✓  删除✗  暂停✗  终止✓  启用✓（已过期则置灰，提示先修改结束时间）
// FINISHED    : 编辑✗  删除✓  暂停✗  终止✗  启用✗
// FAILED      : 编辑✗  删除✓  暂停✗  终止✗  启用✗
// CANCELLED   : 编辑✗  删除✓  暂停✗  终止✗  启用✗（后端 continueEvent 只接受 PAUSED）
// 暂停仅对运行中且未过期事件可用；规则见 ../menuAvailability.ts

const status = computed(() => props.eventStatus ?? 'NOT_STARTED');

/** 构建最小事件对象用于时间边界判断 */
const menuEvent = computed(() => ({
  eventId: '',
  trackId: 0,
  startTime: props.eventStartTime ?? 0,
  endTime: props.eventEndTime ?? 0,
  eventName: '',
}));

/** 非编辑模式下是否因时间过期而禁用操作 */
const isTimeExpired = computed(() => !props.isEditMode && isEventExpired(menuEvent.value));
/**
 * 编辑 / 暂停 / 启用 / 终止 不再受「事件已过期」限制（运行中 / 已过期事件允许编辑，
 * 后端截断原事件并新增新事件）；状态为 FINISHED / FAILED 等已结束状态的事件
 * 因下方各按钮自身的状态判断（NOT_STARTED / STARTED / PAUSED / CANCELLED）而不会出现这些入口。
 */

/** 是否显示编辑按钮 */
const showEdit = computed(
  () => !props.createMode && !props.isSub && !isGlobalLocked.value
    && ['NOT_STARTED', 'STARTED', 'PAUSED'].includes(status.value),
);

/** 是否显示删除按钮（仅 NOT_STARTED 未开始状态可删除） */
const showDelete = computed(
  () => !props.createMode && !props.isSub && !isGlobalLocked.value
    && status.value === 'NOT_STARTED'
    && !isTimeExpired.value,
);

/** 暂停 / 启用可用性（纯函数，见 menuAvailability.ts） */
const availability = computed(() =>
  getEventMenuAvailability({
    status: status.value,
    endTime: props.eventEndTime,
    now: Date.now(),
  }),
);

const menuActive = computed(
  () => !props.createMode && !props.isSub && !isGlobalLocked.value,
);

/** 是否显示暂停按钮（仅运行中且未过期） */
const showPause = computed(
  () => menuActive.value && availability.value.pause !== 'hidden',
);

/** 是否显示启用按钮（仅 PAUSED；已过期时置灰） */
const showEnable = computed(
  () => menuActive.value && availability.value.enable !== 'hidden',
);

/** 启用按钮是否置灰（事件已过期） */
const enableDisabled = computed(
  () => showEnable.value && availability.value.enable === 'disabled',
);

/** 是否显示终止按钮（仅 RUNNING 运行中状态可终止） */
const showTerminate = computed(
  () => !props.createMode && !props.isSub && !isGlobalLocked.value
    && status.value === 'STARTED',
);

/** 是否显示子事件删除按钮（仅 NOT_STARTED 未开始状态可删除） */
const showSubDelete = computed(
  () => !props.createMode && props.isSub && !isGlobalLocked.value
    && status.value === 'NOT_STARTED'
    && !isTimeExpired.value,
);

/** 是否处于批量多选模式 */
const isBatchMode = computed(() => (props.batchDeleteCount ?? 0) > 1 || props.operationMode === 'batch');
</script>

<template>
  <div
    v-if="visible"
    class="context-menu"
    :style="{ left: x + 'px', top: y + 'px' }"
  >
    <template v-if="createMode">
      <div
        v-if="!isGlobalLocked"
        class="context-menu-item"
        @click="emit('create')"
      >
        <!-- <span class="menu-icon">＋</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.createEvent') }}</span>
      </div>
      <div
        v-else
        class="context-menu-item context-menu-item--disabled"
      >
        <!-- <span class="menu-icon">🔒</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.createEvent') }}</span>
      </div>
      <div
        v-if="hasSelection && !isGlobalLocked && !isBatchMode"
        class="context-menu-item"
        @click="emit('copy')"
      >
        <!-- <span class="menu-icon">📋</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.copyEvent') }}</span>
      </div>
      <div
        v-if="hasCopied && !isGlobalLocked && !isBatchMode"
        class="context-menu-item"
        @click="emit('paste')"
      >
        <!-- <span class="menu-icon">📄</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.pasteEvent') }}</span>
      </div>
    </template>
    <template v-else-if="!isSub">
      <div
        v-if="showEdit && !disableEdit"
        class="context-menu-item"
        @click="emit('edit')"
      >
        <!-- <span class="menu-icon">✎</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.editEvent') }}</span>
      </div>
      <div
        v-if="allowSubEvents && !disableEdit && !isGlobalLocked"
        class="context-menu-item"
        @click="emit('addSub')"
      >
        <!-- <span class="menu-icon">＋</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.addSubEvent') }}</span>
      </div>
      <div
        v-if="showPause"
        class="context-menu-item"
        @click="emit('pause')"
      >
        <!-- <span class="menu-icon">⏸</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.pause') }}</span>
      </div>
      <div
        v-if="showEnable"
        class="context-menu-item"
        :class="{ 'context-menu-item--disabled': enableDisabled }"
        :title="enableDisabled ? $t('multiTrackTimeline.enableExpiredTip') : undefined"
        @click="!enableDisabled && emit('enable')"
      >
        <!-- <span class="menu-icon">▶</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.enable') }}</span>
      </div>
      <div
        v-if="!isGlobalLocked && !isBatchMode"
        class="context-menu-item"
        @click="emit('copyEvent')"
      >
        <!-- <span class="menu-icon">📋</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.copyEvent') }}</span>
      </div>
      <div
        v-if="!isGlobalLocked && !isCut && !isBatchMode && status === 'NOT_STARTED' && !isTimeExpired"
        class="context-menu-item"
        @click="emit('cut')"
      >
        <!-- <span class="menu-icon">✂</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.cutEvent') }}</span>
      </div>
      <div
        v-if="showTerminate"
        class="context-menu-item context-menu-item--terminate"
        @click="emit('terminate')"
      >
        <!-- <span class="menu-icon">⏹</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.terminateEvent') }}</span>
      </div>
      <div
        v-if="batchDeleteCount && batchDeleteCount > 1 && isInSelection && operationMode === 'batch'"
        class="context-menu-item context-menu-item--batch-delete"
        :class="{ 'context-menu-item--disabled': isGlobalLocked }"
        @click="!isGlobalLocked && emit('batchDelete')"
      >
        <!-- <span class="menu-icon">✕</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.batchDelete', { count: batchDeleteCount }) }}</span>
      </div>
      <div
        v-else-if="showDelete"
        class="context-menu-item context-menu-item--danger"
        @click="emit('delete')"
      >
        <!-- <span class="menu-icon">✕</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.deleteEvent') }}</span>
      </div>
    </template>
    <template v-else>
      <div
        v-if="allowSubEvents && !isGlobalLocked"
        class="context-menu-item"
        @click="emit('edit')"
      >
        <!-- <span class="menu-icon">✎</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.editSubEvent') }}</span>
      </div>
      <div
        v-if="showSubDelete"
        class="context-menu-item context-menu-item--danger"
        @click="emit('delete')"
      >
        <!-- <span class="menu-icon">✕</span> -->
        <span class="menu-label">{{ $t('multiTrackTimeline.deleteSubEvent') }}</span>
      </div>
    </template>
  </div>
</template>

<style lang="less" scoped>
@menu-bg-dark: #1a1a2e;
@menu-border-dark: #444;
@menu-bg-light: #fff;
@menu-border-light: #ddd;

.context-menu {
  position: fixed;
  z-index: 9999;
  background: @menu-bg-dark;
  border: 1px solid @menu-border-dark;
  border-radius: var(--el-border-radius-base);
  padding: 4px 0;
  min-width: 140px;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.6);

  html:not(.dark) & {
    background: @menu-bg-light;
    border-color: @menu-border-light;
    box-shadow: 0 4px 16px rgba(0, 0, 0, 0.15);
  }
}

.context-menu-item {
  padding: 8px 16px;
  font-size: 12px;
  color: #ccc;
  cursor: pointer;
  transition: background 0.1s;

  html:not(.dark) & {
    color: #333;
  }

  &:hover {
    background: #2a2a4e;
    color: #fff;

    html:not(.dark) & {
      background: #e8e8e8;
      color: #111;
    }
  }
}

.context-menu-item--danger {
  color: #ff6b6b;
  border-top: 1px solid rgba(255, 100, 100, 0.3);
  margin-top: 2px;
  padding-top: 9px;

  html:not(.dark) & {
    color: #d32f2f;
    border-top-color: rgba(198, 40, 40, 0.2);
  }

  &:hover {
    background: #4e2a2a;
    color: #ff8888;

    html:not(.dark) & {
      background: #fde0e0;
      color: #b71c1c;
    }
  }
}

.context-menu-item--batch-delete {
  color: #ff4444;
  font-weight: bold;

  html:not(.dark) & {
    color: #c62828;
  }

  &:hover {
    background: #5e2020;
    color: #ff6666;

    html:not(.dark) & {
      background: #fde0e0;
      color: #d32f2f;
    }
  }
}

.context-menu-item--terminate {
  color: #ff9800;

  html:not(.dark) & {
    color: #e65100;
  }

  &:hover {
    background: #3e2a10;
    color: #ffb74d;

    html:not(.dark) & {
      background: #fff3e0;
      color: #bf360c;
    }
  }
}

.context-menu-item--disabled {
  color: rgba(255, 255, 255, 0.25) !important;
  cursor: not-allowed;

  html:not(.dark) & {
    color: rgba(0, 0, 0, 0.2) !important;
  }

  &:hover {
    background: transparent !important;
    color: rgba(255, 255, 255, 0.25) !important;

    html:not(.dark) & {
      background: transparent !important;
      color: rgba(0, 0, 0, 0.2) !important;
    }
  }
}

.menu-icon {
  display: inline-block;
  width: 20px;
  text-align: center;
  margin-right: 8px;
  font-size: 13px;
  line-height: 1;
  vertical-align: middle;
}

.menu-label {
  vertical-align: middle;
}
</style>
