<script lang="ts" setup>
defineProps<{
  label: string;
  value?: string;
}>();
</script>

<template>
  <div class="schedule-card-row">
    <span class="label">{{ label }}</span>
    <el-tooltip
      :content="value || ''"
      :disabled="!value"
      :show-after="300"
      placement="top"
    >
      <span class="value">{{ value || '-' }}</span>
    </el-tooltip>
  </div>
</template>

<style scoped>
.schedule-card-row {
  display: flex;
  gap: 4px;
  overflow: hidden;
  white-space: nowrap;
}

.label {
  flex-shrink: 0;
  white-space: nowrap;
}

.schedule-card-row :deep(.el-tooltip__trigger) {
  flex: 1;
  min-width: 0;
  overflow: hidden;
}

.value {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
