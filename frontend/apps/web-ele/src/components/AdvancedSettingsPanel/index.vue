<script lang="ts" setup>
import { useId } from 'vue';

import { ArrowDown } from '#/components/AppIcon/element-plus';

const props = withDefaults(
  defineProps<{
    expanded?: boolean;
    title?: string;
  }>(),
  {
    expanded: false,
    title: '高级设置',
  },
);

const emit = defineEmits<{
  (event: 'update:expanded', value: boolean): void;
}>();

const bodyId = `advanced-settings-body-${useId()}`;

function toggle() {
  emit('update:expanded', !props.expanded);
}
</script>

<template>
  <div class="advanced-settings">
    <el-divider class="advanced-settings-divider" content-position="left">
      <button
        type="button"
        class="advanced-settings-toggle"
        :aria-controls="bodyId"
        :aria-expanded="expanded"
        @click="toggle"
      >
        <span>{{ title }}</span>
        <el-icon
          class="advanced-settings-arrow"
          :class="{ 'is-open': expanded }"
        >
          <ArrowDown />
        </el-icon>
      </button>
    </el-divider>

    <el-collapse-transition>
      <div v-show="expanded" :id="bodyId" class="advanced-settings-body">
        <slot></slot>
      </div>
    </el-collapse-transition>
  </div>
</template>

<style scoped>
.advanced-settings {
  width: 100%;
}

.advanced-settings-divider {
  margin: 6px 0 12px;
}

.advanced-settings-divider :deep(.el-divider__text.is-left) {
  left: 0;
  padding: 0 12px 0 0;
}

.advanced-settings-toggle {
  display: inline-flex;
  gap: 6px;
  align-items: center;
  padding: 0;
  font-family: inherit;
  font-size: 13px;
  font-weight: 500;
  line-height: 1;
  color: var(--el-text-color-secondary);
  cursor: pointer;
  background: transparent;
  border: 0;
}

.advanced-settings-toggle:hover {
  color: var(--el-color-primary);
}

.advanced-settings-toggle:focus-visible {
  outline: 2px solid var(--el-color-primary-light-5);
  outline-offset: 2px;
  border-radius: 2px;
}

.advanced-settings-arrow {
  font-size: 12px;
  transition: transform 0.2s ease;
}

.advanced-settings-arrow.is-open {
  transform: rotate(180deg);
}

.advanced-settings-body {
  padding-top: 4px;
}
</style>
