<script setup lang="ts">
import type { ProgressGroup } from '#/store';

import { useRemoteControlI18n } from '../i18n';

defineOptions({ name: 'InstructionRecords' });

const { t } = useRemoteControlI18n();

const props = defineProps<{
  records: string[];
  progressGroups: ProgressGroup[];
}>();

/** 状态可读名称（remote_result.status → 文案） */
function statusLabel(status: string): string {
  switch (status.toUpperCase()) {
    case 'SUCCESSFUL':
    case 'SUCCESS':
      return t('progressStatusSuccess');
    case 'FAILED':
    case 'FAIL':
      return t('progressStatusFailed');
    case 'TIMEOUT':
      return t('progressStatusTimeout');
    case 'CANCEL':
    case 'CANCELED':
      return t('progressStatusCanceled');
    default:
      return status;
  }
}

/** 单条结果的状态 class（沿用既有 green/red 配色） */
function statusClass(status: string): string {
  const s = status.toUpperCase();
  if (s === 'SUCCESSFUL' || s === 'SUCCESS') return 'successful';
  if (s === 'FAILED' || s === 'FAIL') return 'failed';
  return 'other';
}

/** 进度百分比（设计 §5.2：percent = completed / total × 100） */
function percentOf(group: ProgressGroup): number {
  if (!group.total) return 0;
  return Math.round((group.completed / group.total) * 100);
}

/** 是否全部终态（收齐 remote_result 且无遗漏） */
const isFinished = (group: ProgressGroup) => group.completed >= group.total && group.total > 0;

/** 成功数 = completed - failed */
const successCount = (group: ProgressGroup) => group.completed - group.failed;
</script>

<template>
  <section class="instruction-records">
    <p class="instruction-records__title">{{ t('myInstructions') }}</p>
    <div class="instruction-records__list">
      <p
        v-if="records.length"
        v-for="(item, index) in records"
        :key="index"
        class="instruction-records__item"
      >
        {{ item }}
      </p>
      <p
        v-else
        class="instruction-records__item instruction-records__item--empty"
      >
        {{ t('noRecords') }}
      </p>
    </div>


  </section>
</template>

<style scoped>
.instruction-records {
  padding: 16px 24px;
  border-top: 1px solid #edf0f4;
  background: #fbfcfe;
}

.instruction-records__title {
  font-size: 12px;
  font-weight: 600;
  color: #5e6a7e;
}

.instruction-records__title--results {
  margin-top: 20px;
}

.instruction-records__list,
.instruction-records__groups {
  margin-top: 8px;
}

.instruction-records__item,
.instruction-records__result {
  font-size: 12px;
  line-height: 1.8;
  color: #8b95a7;
}

.instruction-records__item {
  margin: 0;
}

.instruction-records__item--empty {
  color: #a6aebb;
}

.instruction-records__group {
  margin-top: 16px;
  padding: 12px 14px;
  border: 1px solid #e8edf3;
  border-radius: 10px;
  background: #fff;
}

.instruction-records__group-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}

.instruction-records__group-id {
  font-size: 12px;
  font-weight: 600;
  color: #5e6a7e;
}

.instruction-records__group-summary {
  font-size: 12px;
  color: #8b95a7;
}

.instruction-records__group-summary--done {
  color: #21a65e;
}

.instruction-records__results {
  display: grid;
  gap: 2px;
  margin: 8px 0 0;
  padding: 0;
  list-style: none;
}

.instruction-records__result {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.instruction-records__result-status {
  flex-shrink: 0;
  font-weight: 600;
}

.instruction-records__result--successful .instruction-records__result-status {
  color: #21a65e;
}

.instruction-records__result--failed .instruction-records__result-status {
  color: #e55b5b;
}

.instruction-records__result-msg {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.instruction-records__result-time {
  margin-left: auto;
  flex-shrink: 0;
  color: #a6aebb;
}
</style>
