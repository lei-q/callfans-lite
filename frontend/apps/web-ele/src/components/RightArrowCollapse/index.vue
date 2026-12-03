<script lang="ts" setup>
import { computed } from 'vue';

const props = withDefaults(
  defineProps<{
    expandedKey?: string[];
    name?: string;
    title?: string;
  }>(),
  {
    expandedKey: () => [],
    name: 'panel',
    title: '',
  },
);

const emit = defineEmits<{
  (event: 'update:expandedKey', value: string[]): void;
}>();

const opened = computed(() => (props.expandedKey || []).includes(props.name));

function toggle() {
  emit('update:expandedKey', opened.value ? [] : [props.name]);
}
</script>

<template>
  <div class="right-arrow-collapse">
    <div class="header" @click="toggle">
      <span class="title">{{ title }}</span>
      <i :class="['arrow', { opened }]" />
    </div>
    <el-collapse-transition>
      <div v-show="opened" class="body">
        <slot />
      </div>
    </el-collapse-transition>
  </div>
</template>

<style scoped>
.right-arrow-collapse {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 2px;
  /* 跟随主题，避免暗色模式下整块死白 */
  background: var(--el-fill-color-blank);
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 38px;
  padding: 0 14px;
  cursor: pointer;
  user-select: none;
  background: var(--el-fill-color-light, #fafafa);
  border-radius: 2px 2px 0 0;
}

.title {
  color: var(--el-text-color-primary);
  font-size: 14px;
  font-weight: 500;
}

.arrow {
  width: 8px;
  height: 8px;
  border-top: 1.5px solid #909399;
  border-right: 1.5px solid #909399;
  transform: rotate(45deg);
  transition: transform 0.2s ease;
}

.arrow.opened {
  transform: rotate(135deg);
}

.body {
  border-top: 1px solid var(--el-border-color-lighter);
  overflow: hidden;
}
</style>
