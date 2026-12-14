<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';

import { useZIndex } from 'element-plus';

import { complianceDrawerKey } from '../panel-coordinator';

const props = withDefaults(
  defineProps<{
    /** 抽屉宽度，默认 640px；小屏自动占满 */
    width?: string;
  }>(),
  { width: '640px' },
);

const { t } = useI18n();
const drawer = inject(complianceDrawerKey);
const { nextZIndex } = useZIndex();

const open = computed(() => drawer?.open.value ?? false);
const riskCount = computed(() => drawer?.riskCount.value ?? 0);

/** 每次打开都取 Element Plus 全局递增层级，保证消息提示等弹层仍在其上方 */
const zIndex = ref(3000);
watch(
  open,
  (value) => {
    if (value) zIndex.value = nextZIndex();
  },
  { immediate: true },
);

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && open.value) {
    drawer?.closeDrawer();
  }
}

onMounted(() => window.addEventListener('keydown', onKeydown));
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown));
</script>

<template>
  <div
    v-if="drawer"
    :aria-hidden="!open"
    :class="{ 'is-hidden': !open }"
    :style="{ zIndex: zIndex - 1 }"
    class="compliance-mask"
    @click="drawer.closeDrawer()"
  ></div>
  <div
    v-if="drawer"
    :aria-hidden="!open"
    :aria-label="t('compliance.title')"
    :class="{ 'is-hidden': !open }"
    :style="{ '--compliance-drawer-width': props.width, zIndex }"
    class="compliance-drawer"
    role="dialog"
  >
    <header class="drawer-head">
      <div class="drawer-heading">
        <div class="drawer-title">
          {{ t('compliance.title') }}
          <span v-if="riskCount" class="drawer-count">
            {{ t('compliance.riskCount', { count: riskCount }) }}
          </span>
        </div>
        <div class="drawer-subtitle">{{ t('compliance.drawerHint') }}</div>
      </div>
      <el-button
        :aria-label="t('compliance.close')"
        class="drawer-close"
        circle
        text
        @click="drawer.closeDrawer()"
      >
        ×
      </el-button>
    </header>
    <div :id="drawer.slotId" class="drawer-body"></div>
  </div>
</template>

<style scoped>
/* 审查期间遮住原页面，避免一边看结论一边误操作表单 */
.compliance-mask {
  position: fixed;
  inset: 0;
  z-index: 2999;
  background: rgb(0 0 0 / 35%);
  opacity: 1;
  transition:
    opacity 0.28s ease,
    visibility 0.28s;
  visibility: visible;
}

.compliance-mask.is-hidden {
  pointer-events: none;
  opacity: 0;
  visibility: hidden;
}

.compliance-drawer {
  position: fixed;
  top: 0;
  right: 0;
  bottom: 0;
  z-index: 3000;
  display: flex;
  flex-direction: column;
  width: min(var(--compliance-drawer-width, 560px), 100vw);
  max-width: 100vw;
  overflow: hidden;
  background: var(--el-bg-color-overlay);
  border-left: 1px solid var(--el-border-color-light);
  box-shadow: -12px 0 32px rgb(0 0 0 / 14%);
  transition:
    transform 0.28s cubic-bezier(0.22, 1, 0.36, 1),
    visibility 0.28s;
  visibility: visible;
  will-change: transform;
}

.compliance-drawer.is-hidden {
  pointer-events: none;
  transform: translateX(100%);
  visibility: hidden;
}

.drawer-head {
  display: flex;
  flex: 0 0 auto;
  gap: 12px;
  align-items: flex-start;
  justify-content: space-between;
  padding: 16px 20px;
  background: linear-gradient(
    180deg,
    var(--el-bg-color-overlay),
    var(--el-fill-color-lighter)
  );
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.drawer-heading {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.drawer-title {
  display: flex;
  gap: 8px;
  align-items: center;
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.drawer-subtitle {
  font-size: 12px;
  line-height: 18px;
  color: var(--el-text-color-secondary);
}

.drawer-count {
  padding: 1px 8px;
  font-size: 12px;
  font-weight: 500;
  color: var(--el-color-danger);
  background: var(--el-color-danger-light-9);
  border-radius: 10px;
}

.drawer-close {
  flex: 0 0 auto;
  font-size: 20px;
  line-height: 1;
  color: var(--el-text-color-secondary);
}

.drawer-close:hover {
  color: var(--el-color-primary);
}

.drawer-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-gutter: stable;
  background: var(--el-fill-color-lighter);
}

@media (prefers-reduced-motion: reduce) {
  .compliance-drawer,
  .compliance-mask {
    transition: none;
  }
}
</style>
