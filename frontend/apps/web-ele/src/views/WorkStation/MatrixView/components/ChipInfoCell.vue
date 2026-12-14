<script setup lang="ts">
import { computed } from 'vue';

import { useDictStore } from '#/store';

import type { Chip } from '../data';

const props = defineProps<{
  chip: Chip;
  /** 该芯片设备已全选时高亮 */
  selected?: boolean;
}>();

const dictStore = useDictStore();

/** 后端返回枚举编码（CN/OVERSEAS），展示时按字典转成当前语言文案 */
const mirrorRegionLabel = computed(() => {
  const code = props.chip.mirrorRegion;
  if (!code) return '';
  const option = dictStore
    .getDictOptions('MIRROR_REGION')
    .find((item) => item.name === code);
  return option?.content ?? code;
});

const concurrentMax = computed(() => props.chip.maxConcurrency ?? 0);
const concurrentUsed = computed(() =>
  Math.min(props.chip.runningConcurrency ?? 0, concurrentMax.value),
);

/** 绿柱固定最多 5 段；runningConcurrency 是几就亮几格 */
const SEGMENT_TOTAL = 5;
const segmentOnCount = computed(() =>
  Math.min(SEGMENT_TOTAL, Math.max(0, concurrentUsed.value)),
);

const androidLabel = computed(() => {
  const version = props.chip.androidVersion?.trim();
  if (!version) return '';
  if (/^android\s/i.test(version)) return version;
  return `Android ${version}`;
});
</script>

<template>
  <div class="chip-info-cell" :class="{ selected }">
    <div class="head">
      <div class="head-left">
        <span class="status-dot" />
        <span class="chip-name" :title="chip.chipName">{{ chip.chipName }}</span>
        <div v-if="androidLabel" class="os">{{ androidLabel }}</div>
      </div>
      <div class="head-right">
        <span class="ip-pill">{{ chip.nodeIp }}</span>
        <span class="rom">{{ mirrorRegionLabel }}</span>
      </div>
    </div>

    <div class="concurrency">
      <div class="concurrency-head">
        <span class="label">{{ $t('matrixView.chip.concurrent') }}</span>
        <span class="ratio">{{ concurrentUsed }} / {{ concurrentMax }}</span>
      </div>
      <div class="segments">
        <span
          v-for="i in SEGMENT_TOTAL"
          :key="i"
          class="seg"
          :class="{ on: i <= segmentOnCount }"
        />
      </div>
    </div>
  </div>
</template>

<style lang="scss" scoped>
/*
 * 对齐规则：
 * - 绿点与绿柱左齐；「并」落在绿点下方，「发」与设备名 R 左齐
 * - IP 胶囊右缘与绿柱右缘齐
 */
.chip-info-cell {
  --dot-size: 10px;
  --dot-gap: 6px;

  box-sizing: border-box;
  display: flex;
  flex: 0 0 auto;
  flex-direction: column;
  gap: 10px;
  justify-content: space-between;
  width: 210px;
  min-width: 210px;
  max-width: 210px;
  height: 136px;
  padding: 12px;
  overflow: hidden;
  cursor: pointer;
  background: #fff;
  /* 悬停高亮用内描边，避免 box-shadow 被滚动容器左缘裁掉 */
  border: 1px solid transparent;
  border-radius: var(--el-border-radius-base);
  box-shadow: none;
  user-select: none;

  &:hover {
    border-color: color-mix(in srgb, var(--el-color-primary) 45%, transparent);
  }

  &.selected {
    border-color: var(--el-color-primary);
    box-shadow: 0 0 0 1px
      color-mix(in srgb, var(--el-color-primary) 25%, transparent);
  }
}

html.dark .chip-info-cell {
  background: #1c1f27;
  box-shadow: none;

  &.selected {
    border-color: var(--el-color-primary);
    box-shadow: 0 0 0 1px
      color-mix(in srgb, var(--el-color-primary) 40%, transparent);
  }
}

.head {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  justify-content: space-between;
  min-width: 0;
}

.head-left {
  display: grid;
  flex: 1;
  grid-template-columns: var(--dot-size) minmax(0, 1fr);
  column-gap: var(--dot-gap);
  row-gap: 4px;
  align-items: center;
  min-width: 0;
}

.status-dot {
  grid-column: 1;
  grid-row: 1;
  width: var(--dot-size);
  height: var(--dot-size);
  background: var(--matrix-success, #00d952);
  border-radius: 50%;
}

.chip-name {
  grid-column: 2;
  grid-row: 1;
  overflow: hidden;
  font-size: 14px;
  font-weight: 600;
  line-height: 1.2;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.os {
  grid-column: 2;
  grid-row: 2;
  font-size: 11px;
  line-height: 1.2;
  color: var(--el-text-color-secondary);
}

.head-right {
  display: flex;
  flex-shrink: 0;
  flex-direction: column;
  gap: 4px;
  align-items: flex-end;
  font-size: 11px;
}

.ip-pill {
  padding: 2px 8px;
  color: #fff;
  font-weight: 600;
  line-height: 1.4;
  background: var(--el-color-primary);
  border-radius: 999px;
}

.rom {
  color: var(--el-text-color-secondary);
}

/* 并发 / 绿柱铺满整行：左起绿点，右齐 IP */
.concurrency {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.concurrency-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 11px;
}

.label {
  color: var(--el-text-color-secondary);
}

.ratio {
  font-weight: 600;
}

.segments {
  display: flex;
  gap: 6px;
  width: 100%;
}

.seg {
  flex: 1;
  height: 8px;
  background: var(--el-fill-color);
  border-radius: 999px;

  &.on {
    background: var(--matrix-success, #00d952);
  }
}
</style>
