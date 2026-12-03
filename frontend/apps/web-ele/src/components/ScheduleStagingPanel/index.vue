<script lang="ts" setup>
import RightArrowCollapse from '#/components/RightArrowCollapse/index.vue';
import ScheduleCardRow from '#/components/ScheduleCardRow/index.vue';

const props = defineProps<{
  durationUnit?: string;
  emptyText?: string;
  expandedKey?: string[];
  formatDate?: (value: string) => string;
  list?: any[];
  title?: string;
}>();

const emit = defineEmits<{
  (event: 'update:expandedKey', value: string[]): void;
}>();

function onCollapseChange(value: any) {
  const next = Array.isArray(value) ? value : value ? [value] : [];
  emit('update:expandedKey', next);
}

function formatTime(value?: string) {
  if (!value) return '';
  if (props.formatDate) return props.formatDate(value);
  return value;
}

function formatAccountText(item: Record<string, any>) {
  const ip = item.deviceIp || '';
  const nick = item.nickName ? `（${item.nickName}）` : '';
  return `${ip}${nick}`;
}
</script>

<template>
  <RightArrowCollapse
    :expanded-key="expandedKey || []"
    class="schedule-staging-collapse"
    name="staging"
    :title="title"
    @update:expanded-key="onCollapseChange"
  >
    <div class="schedule-staging-list">
      <div
        v-for="item in list || []"
        :key="item.stagingId || item.cacheId || item.id"
        :data-event="JSON.stringify(item)"
        :style="{ background: item.taskColour, color: item.textColor || '#fff' }"
        class="external-event staging-external-event"
      >
        <ScheduleCardRow
          :label="$t('task.accountLabel')"
          :value="formatAccountText(item)"
        />
        <ScheduleCardRow
          :label="$t('task.scheduleNameLabel')"
          :value="item.title"
        />
        <ScheduleCardRow
          :label="$t('task.executeTimeLabel')"
          :value="formatTime(item.executionTime || item.start)"
        />
        <ScheduleCardRow
          v-if="item.createTime && item.endTime"
          :label="$t('task.timeRangeLabel')"
          :value="`${formatTime(item.createTime)} - ${formatTime(item.endTime)}`"
        />
        <ScheduleCardRow
          :label="$t('task.durationLabel')"
          :value="`${item.durationTime || '-'}${durationUnit || ''}`"
        />
      </div>
      <span v-if="(list || []).length === 0" class="schedule-staging-tip">
        {{ emptyText }}
      </span>
    </div>
  </RightArrowCollapse>
</template>

<style scoped>
.schedule-staging-collapse {
  width: 100%;
  margin: 0;
}

.schedule-staging-list {
  min-height: 40px;
  padding: 6px 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  max-height: 180px;
  overflow-y: auto;
}

.schedule-staging-tip {
  flex: 1 1 100%;
  min-width: 0;
  display: block;
  box-sizing: border-box;
  padding: 8px 12px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary, #909399);
  text-align: center;
}

.staging-external-event {
  width: 230px;
  max-width: 230px;
  box-sizing: border-box;
  padding: 5px 10px;
  border-radius: 4px;
  font-size: 12px;
  line-height: 1.5;
  cursor: grab;
  user-select: none;
}
</style>
