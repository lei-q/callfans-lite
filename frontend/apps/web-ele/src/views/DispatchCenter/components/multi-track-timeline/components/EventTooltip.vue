<script setup lang="ts">
/**
 * 事件悬浮提示（Teleport 到 body）
 *
 * 由 multi-track-timeline/index.vue 抽出；位置/可见性由父组件的 pointermove 驱动。
 * 执行统计取值优先级：WebSocket 实时推送（store.eventExecuteStats） > 事件自身字段（接口返回）。
 */
import type { TimelineEvent } from '../types';

import { computed } from 'vue';

import { storeToRefs } from 'pinia';

import { useDispatchTaskStore } from '#/store';

import { $t } from '@vben/locales';

import { ALLOCATION_WARN_COLOR, resolveAllocation } from '../deviceAllocation';
import { STATUS_COLOR_MAP, STATUS_LABEL_KEY_MAP } from '../constants';
import { formatTimeFull } from '../utils';

const props = defineProps<{
  event: null | TimelineEvent;
  visible: boolean;
  x: number;
  y: number;
}>();

const { eventExecuteCounts, eventExecuteStats, eventFlags } = storeToRefs(
  useDispatchTaskStore(),
);

/** 实际分配 X/N（仅 deviceShortage===true 时展示，警告色） */
const allocation = computed(() =>
  props.event
    ? resolveAllocation(
        props.event,
        eventExecuteCounts.value.get(props.event.eventId),
        eventFlags.value.get(props.event.eventId)?.deviceShortage,
      )
    : null,
);

/** 悬浮提示中的执行统计行 */
interface TooltipStatRow {
  /** 国际化 key（在模板中调用 $t，保证切换语言即时生效） */
  labelKey: string;
  value: number | string;
  /** 文本较长时允许换行展示 */
  wrap?: boolean;
}

/**
 * 成功次数 / 失败次数 / 失败原因
 *
 * 值为 undefined/null 的项不展示；失败次数为 0 时仍展示，方便确认执行结果。
 */
const tooltipStatRows = computed<TooltipStatRow[]>(() => {
  const ev = props.event;
  if (!ev) return [];
  const wsStats = eventExecuteStats.value.get(ev.eventId);
  const successCount = wsStats?.successCount ?? ev.successCount;
  const failureCount = wsStats?.failureCount ?? ev.failureCount;
  const failReason = wsStats?.failReason ?? ev.failReason;
  const rows: TooltipStatRow[] = [];
  if (successCount !== undefined && successCount !== null) {
    rows.push({
      labelKey: 'dispatchCenter.tooltip.successCount',
      value: successCount,
    });
  }
  if (failureCount !== undefined && failureCount !== null) {
    rows.push({
      labelKey: 'dispatchCenter.tooltip.failureCount',
      value: failureCount,
    });
  }
  if (failReason) {
    rows.push({
      labelKey: 'dispatchCenter.tooltip.failReason',
      value: failReason,
      wrap: true,
    });
  }
  return rows;
});
</script>

<template>
  <Teleport to="body">
    <div
      v-if="visible && event"
      class="event-tooltip"
      :style="{ left: `${x}px`, top: `${y}px` }"
    >
      <div class="event-tooltip__item">
        <span class="event-tooltip__label">{{
          $t('dispatchCenter.tooltip.eventName')
        }}</span>
        <span>{{ event.eventName }}</span>
      </div>
      <div class="event-tooltip__item">
        <span class="event-tooltip__label">{{
          $t('dispatchCenter.tooltip.eventCycle')
        }}</span>
        <span
          >{{ formatTimeFull(event.startTime) }} -
          {{ formatTimeFull(event.endTime) }}</span
        >
      </div>
      <div class="event-tooltip__item">
        <span class="event-tooltip__label">{{
          $t('dispatchCenter.tooltip.eventStatus')
        }}</span>
        <span
          :style="{
            color: STATUS_COLOR_MAP[event.eventStatus ?? ''] ?? 'inherit',
          }"
        >
          {{
            STATUS_LABEL_KEY_MAP[event.eventStatus ?? '']
              ? $t(STATUS_LABEL_KEY_MAP[event.eventStatus ?? '']!)
              : (event.eventStatus ?? '--')
          }}
        </span>
      </div>
      <div v-if="event.taskCategory" class="event-tooltip__item">
        <span class="event-tooltip__label">{{
          $t('dispatchCenter.tooltip.taskType')
        }}</span>
        <span>{{ event.programName }}</span>
      </div>
      <div v-if="allocation?.short" class="event-tooltip__item">
        <span class="event-tooltip__label">{{
          $t('dispatchCenter.tooltip.allocated')
        }}</span>
        <span
          :style="{ color: ALLOCATION_WARN_COLOR }"
          >{{ allocation.actual }}/{{ allocation.total }}</span
        >
      </div>
      <div
        v-for="row in tooltipStatRows"
        :key="row.labelKey"
        class="event-tooltip__item"
        :class="{ 'event-tooltip__item--wrap': row.wrap }"
      >
        <span class="event-tooltip__label">{{ $t(row.labelKey) }}</span>
        <span>{{ row.value }}</span>
      </div>
    </div>
  </Teleport>
</template>

<style lang="less" scoped>
.event-tooltip {
  position: fixed;
  z-index: 9999;
  max-width: 360px;
  padding: 10px 14px;
  background: rgba(0, 0, 0, 0.85);
  border: 1px solid rgba(255, 255, 255, 0.15);
  border-radius: var(--el-border-radius-base);
  color: #fff;
  font-size: 12px;
  line-height: 1.7;
  pointer-events: none;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.5);
  backdrop-filter: blur(4px);

  html.dark & {
    background: rgba(255, 255, 255, 0.95);
    border-color: rgba(0, 0, 0, 0.1);
    color: #222;
    box-shadow: 0 4px 16px rgba(0, 0, 0, 0.15);
  }

  &__item {
    white-space: nowrap;

    &--wrap {
      white-space: normal;
      word-break: break-word;
    }
  }

  &__label {
    color: rgba(255, 255, 255, 0.5);
    font-size: 11px;

    html.dark & {
      color: rgba(0, 0, 0, 0.45);
    }
  }
}
</style>
