<script setup lang="ts">
// @ts-nocheck
import { Close } from '#/components/AppIcon/element-plus';
import { ElIcon } from 'element-plus';

const props = defineProps<{
  currentTab: string;
  tabs: Array<{ isDynamic?: boolean; key: string; label: string }>;
}>();

const emit = defineEmits<{
  (e: 'change', tab: string): void;
  (e: 'close', tabKey: string): void;
}>();

function handleTabChange(tab: string) {
  emit('change', tab);
}

function handleCloseTab(tabKey: string) {
  emit('close', tabKey);
}
</script>

<template>
  <div class="tab-switcher">
    <div
      v-for="tab in props.tabs"
      :key="tab.key"
      class="tab-item"
      :class="{ active: props.currentTab === tab.key }"
      @click="handleTabChange(tab.key)"
    >
      <span>{{ tab.label }}</span>
      <ElIcon
        v-if="tab.isDynamic"
        class="close-icon"
        @click.stop="handleCloseTab(tab.key)"
      >
        <Close />
      </ElIcon>
    </div>
  </div>
</template>

<style scoped>
.tab-switcher {
  display: flex;
  gap: 6px;
  margin-bottom: 10px;
  border-bottom: 1px solid var(--el-border-color);
}

.tab-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border-radius: 6px 6px 0 0;
  cursor: pointer;
  background: var(--el-fill-color-light);
}

.tab-item.active {
  color: var(--el-color-primary);
  background: color-mix(
    in srgb,
    var(--el-color-primary) 12%,
    var(--el-bg-color)
  );
}

.close-icon {
  font-size: 12px;
}
</style>
