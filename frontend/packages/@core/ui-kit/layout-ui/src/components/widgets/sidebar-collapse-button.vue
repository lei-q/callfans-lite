<script setup lang="ts">
import { ChevronsLeft, ChevronsRight } from '@vben-core/icons';

withDefaults(
  defineProps<{
    /**
     * 内联模式：不使用侧栏左下角绝对定位，由父级摆放（矩阵面板等）
     */
    inline?: boolean;
  }>(),
  { inline: false },
);

const collapsed = defineModel<boolean>('collapsed');

function handleCollapsed() {
  collapsed.value = !collapsed.value;
}
</script>

<template>
  <button
    type="button"
    class="vben-sidebar-collapse-btn flex-center text-foreground/60 hover:text-foreground hover:bg-accent-hover bg-accent z-10 cursor-pointer rounded-sm p-[5px] transition-all duration-300"
    :class="{ 'is-inline': inline }"
    :aria-expanded="!collapsed"
    @mousedown.prevent
    @click.stop="handleCollapsed"
  >
    <ChevronsRight v-if="collapsed" class="size-3.5" />
    <ChevronsLeft v-else class="size-3.5" />
  </button>
</template>

<style scoped>
/* 与右侧固定按钮同为方形；仅保留定位，外观走上方 Tailwind */
.vben-sidebar-collapse-btn {
  appearance: none;
  border: none;
  outline: none !important;
  box-shadow: none !important;
  -webkit-tap-highlight-color: transparent;
}

.vben-sidebar-collapse-btn:not(.is-inline) {
  position: absolute;
  bottom: 0.5rem;
  left: 0.75rem;
}

.vben-sidebar-collapse-btn.is-inline {
  position: static;
}

.vben-sidebar-collapse-btn::-moz-focus-inner {
  padding: 0;
  border: 0;
}

.vben-sidebar-collapse-btn:focus,
.vben-sidebar-collapse-btn:focus-visible,
.vben-sidebar-collapse-btn:active {
  outline: none !important;
  box-shadow: none !important;
}
</style>
