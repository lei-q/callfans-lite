<script lang="ts" setup>
/**
 * 设备信息悬浮提示内容 — 小屏与大屏头部的共用 tooltip 模板。
 * 消除两处重复的 v-for 渲染代码。
 */
defineProps<{
  /** tooltip 行数据：{ label, value } 数组 */
  rows: Array<{ label: string; value: unknown }>;
}>();
</script>

<template>
  <div class="scrcpy-device-info-tooltip__content">
    <div
      v-for="(row, idx) in rows"
      :key="idx"
      class="scrcpy-device-info-tooltip__row"
    >
      <span class="scrcpy-device-info-tooltip__label">{{ row.label }}</span>
      <span class="scrcpy-device-info-tooltip__value">：{{ row.value }}</span>
    </div>
  </div>
</template>
