<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue';

const props = withDefaults(
  defineProps<{
    defaultPercent?: number;
    minPercent?: number;
    split?: 'horizontal' | 'vertical';
  }>(),
  {
    defaultPercent: 50,
    minPercent: 10,
    split: 'vertical',
  },
);

const emit = defineEmits<{
  resize: [percent: number];
}>();

const containerRef = ref<HTMLElement>();
const percent = ref(props.defaultPercent);
const dragging = ref(false);

watch(
  () => props.defaultPercent,
  (val) => {
    if (!dragging.value && typeof val === 'number') {
      percent.value = val;
    }
  },
);

function clampPercent(value: number) {
  const min = props.minPercent ?? 10;
  return Math.min(100 - min, Math.max(min, value));
}

function onPointerMove(event: PointerEvent) {
  if (!dragging.value || !containerRef.value) return;
  const rect = containerRef.value.getBoundingClientRect();
  let next =
    props.split === 'vertical'
      ? ((event.clientX - rect.left) / rect.width) * 100
      : ((event.clientY - rect.top) / rect.height) * 100;
  next = clampPercent(next);
  percent.value = next;
  emit('resize', next);
}

function stopDrag() {
  if (!dragging.value) return;
  dragging.value = false;
  window.removeEventListener('pointermove', onPointerMove);
  window.removeEventListener('pointerup', stopDrag);
}

function startDrag(event: PointerEvent) {
  event.preventDefault();
  dragging.value = true;
  window.addEventListener('pointermove', onPointerMove);
  window.addEventListener('pointerup', stopDrag);
}

onMounted(() => {
  percent.value = clampPercent(props.defaultPercent);
});

onBeforeUnmount(() => {
  stopDrag();
});
</script>

<template>
  <div
    ref="containerRef"
    class="split-pane"
    :class="[`split-pane--${split}`]"
  >
    <div
      class="split-pane__pane split-pane__pane--primary"
      :style="
        split === 'vertical'
          ? { width: `${percent}%` }
          : { height: `${percent}%` }
      "
    >
      <slot name="paneL" />
    </div>
    <div class="split-pane__resizer" role="separator" @pointerdown="startDrag" />
    <div class="split-pane__pane split-pane__pane--secondary">
      <slot name="paneR" />
    </div>
  </div>
</template>

<style scoped>
.split-pane {
  display: flex;
  width: 100%;
  height: 100%;
  overflow: hidden;
}

.split-pane--vertical {
  flex-direction: row;
}

.split-pane--horizontal {
  flex-direction: column;
}

.split-pane__pane {
  overflow: hidden;
  min-width: 0;
  min-height: 0;
}

.split-pane--vertical .split-pane__pane--primary {
  flex: 0 0 auto;
}

.split-pane--vertical .split-pane__pane--secondary {
  flex: 1 1 0;
  min-width: 0;
}

.split-pane--horizontal .split-pane__pane--primary {
  flex: 0 0 auto;
}

.split-pane--horizontal .split-pane__pane--secondary {
  flex: 1 1 auto;
}

.split-pane__resizer {
  flex: 0 0 6px;
  background: var(--el-border-color-lighter, #e8e8e8);
  cursor: col-resize;
  touch-action: none;
}

html.dark .split-pane__resizer,
body.dark .split-pane__resizer,
.dark .split-pane__resizer {
  background: transparent;
}

.split-pane--horizontal .split-pane__resizer {
  cursor: row-resize;
  width: 100%;
  height: 6px;
}
</style>
