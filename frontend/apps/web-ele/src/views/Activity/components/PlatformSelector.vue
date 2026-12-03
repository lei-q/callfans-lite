<script setup lang="ts">
// @ts-nocheck
import { computed } from 'vue';

import { ElAvatar, ElTooltip } from 'element-plus';

import { formatProcessUrl } from '#/utils/asset-url';

const props = defineProps<{
  currentPlatform: string;
  platforms: Record<string, any>[];
}>();

const emit = defineEmits<{
  (e: 'change', platformId: string): void;
}>();

const normalizedPlatforms = computed(() => props.platforms || []);

function handlePlatformChange(platformId: number | string) {
  emit('change', `${platformId}`);
}
</script>

<template>
  <div class="platform-selector">
    <ElTooltip
      v-for="platform in normalizedPlatforms"
      :key="platform.id"
      :content="platform.applicationName || '-'"
    >
      <button
        class="platform-item"
        :class="{ active: currentPlatform == platform.id }"
        type="button"
        @click="handlePlatformChange(platform.id)"
      >
        <ElAvatar
          v-if="platform.logoPath"
          shape="square"
          :src="formatProcessUrl(platform.logoPath)"
          :size="30"
        />
        <ElAvatar v-else :size="30" shape="square">
          {{ `${platform.applicationName || '?'}`.slice(0, 1) }}
        </ElAvatar>
        <span class="platform-name" :title="platform.applicationName || '-'">
          {{ platform.applicationName || '-' }}
        </span>
      </button>
    </ElTooltip>
  </div>
</template>

<style scoped>
.platform-selector {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  padding: 12px 0;
}

.platform-item {
  display: inline-flex;
  flex-direction: column;
  gap: 4px;
  align-items: center;
  justify-content: center;
  width: 68px;
  height: auto;
  padding: 6px 4px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color);
  border-radius: 8px;
  cursor: pointer;
}

.platform-name {
  max-width: 60px;
  overflow: hidden;
  font-size: 11px;
  line-height: 16px;
  color: var(--el-text-color-regular);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.platform-item.active {
  border-color: var(--el-color-primary);
  box-shadow: 0 0 0 2px
    color-mix(in srgb, var(--el-color-primary) 20%, transparent);
}
</style>
