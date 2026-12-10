<script setup lang="ts">
import { computed, ref } from 'vue';

import { formatProcessUrl } from '#/utils/asset-url';

const props = defineProps<{
  modelValue: string[];
  platforms: Record<string, any>[];
}>();

const emit = defineEmits<{
  'update:modelValue': [value: string[]];
}>();

const allSelected = computed(() => props.modelValue.length === 0);
const lastClickedIndex = ref(-1);

function platformId(platform: Record<string, any>) {
  return `${platform.id ?? ''}`;
}

function selectPlatform(platform: Record<string, any>, event: MouseEvent) {
  const id = platformId(platform);
  if (!id) return;
  const index = props.platforms.findIndex((item) => platformId(item) === id);
  const isMulti = event.ctrlKey || event.metaKey;

  if (event.shiftKey && lastClickedIndex.value >= 0 && index >= 0) {
    const start = Math.min(lastClickedIndex.value, index);
    const end = Math.max(lastClickedIndex.value, index);
    const range = props.platforms
      .slice(start, end + 1)
      .map((item) => platformId(item))
      .filter(Boolean);
    emit(
      'update:modelValue',
      isMulti
        ? [...new Set([...props.modelValue, ...range])]
        : range,
    );
  } else if (isMulti) {
    const selected = props.modelValue.includes(id)
      ? props.modelValue.filter((item) => item !== id)
      : [...props.modelValue, id];
    emit('update:modelValue', selected);
  } else {
    emit('update:modelValue', [id]);
  }

  lastClickedIndex.value = index;
}

function selectAll() {
  lastClickedIndex.value = -1;
  emit('update:modelValue', []);
}
</script>

<template>
  <div class="platform-filter">
    <span class="platform-filter-label">{{ $t('account.platform.filter') }}</span>
    <span class="platform-filter-hint">
      {{ $t('account.platform.multiHint') }}
    </span>
    <div class="platform-filter-items">
      <button
        type="button"
        class="platform-chip all"
        :class="{ active: allSelected }"
        @click="selectAll"
      >
        <span class="all-icon">ALL</span>
        <span class="platform-chip-name">
          {{ $t('account.platform.allPlatforms') }}
        </span>
      </button>
      <el-tooltip
        v-for="platform in platforms"
        :key="platform.id"
        :content="platform.applicationName || '-'"
        placement="top"
      >
        <button
          type="button"
          class="platform-chip"
          :class="{ active: modelValue.includes(platformId(platform)) }"
          @click="selectPlatform(platform, $event)"
        >
          <span
            v-if="platform.logoPath"
            class="platform-chip-logo"
            :style="{
              backgroundImage: `url('${formatProcessUrl(platform.logoPath)}')`,
            }"
          />
          <span class="platform-chip-name">
            {{ platform.applicationName || '-' }}
          </span>
        </button>
      </el-tooltip>
    </div>
  </div>
</template>

<style scoped>
.platform-filter {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 10px;
  align-items: center;
  padding: 12px 14px;
  margin-bottom: 10px;
  background: var(--surface, var(--el-bg-color));
  border: 1px solid var(--line, var(--el-border-color-light));
  border-radius: var(--radius-card, 14px);
  box-shadow: var(--shadow-1, 0 1px 2px rgb(15 23 42 / 5%));
}

.platform-filter-label {
  flex-shrink: 0;
  color: var(--ink-2, var(--el-text-color-regular));
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.02em;
}

.platform-filter-hint {
  color: var(--ink-3, var(--el-text-color-placeholder));
  font-size: 11.5px;
}

.platform-filter-items {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.platform-chip {
  display: inline-flex;
  gap: 6px;
  align-items: center;
  height: 32px;
  padding: 0 10px;
  color: var(--ink-2, var(--el-text-color-regular));
  font-size: 12.5px;
  cursor: pointer;
  background: var(--surface, var(--el-bg-color));
  border: 1px solid var(--line-strong, var(--el-border-color));
  border-radius: 999px;
  transition:
    color 0.15s,
    background-color 0.15s,
    border-color 0.15s;
}

.platform-chip:hover {
  color: var(--brand, var(--el-color-primary));
  background: var(--brand-soft, var(--el-color-primary-light-9));
  border-color: color-mix(
    in srgb,
    var(--brand, var(--el-color-primary)) 34%,
    transparent
  );
}

.platform-chip.active {
  color: var(--brand, var(--el-color-primary));
  font-weight: 600;
  background: var(--brand-soft, var(--el-color-primary-light-9));
  border-color: color-mix(
    in srgb,
    var(--brand, var(--el-color-primary)) 38%,
    transparent
  );
}

.platform-chip.all {
  color: var(--ink-2, var(--el-text-color-secondary));
}

.platform-chip.all.active {
  color: var(--brand, var(--el-color-primary));
}

.platform-chip-logo {
  flex-shrink: 0;
  width: 20px;
  height: 20px;
  background-position: center;
  background-repeat: no-repeat;
  background-size: contain;
  border-radius: 5px;
}

.platform-chip-name {
  max-width: 76px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.all-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  color: var(--ink-3, var(--el-text-color-secondary));
  font-size: 9px;
  font-weight: 700;
  background: var(--surface-3, var(--el-fill-color-light));
  border-radius: 5px;
}

.platform-chip.active .all-icon {
  color: var(--brand, var(--el-color-primary));
  background: color-mix(
    in srgb,
    var(--brand, var(--el-color-primary)) 14%,
    transparent
  );
}
</style>