<script setup lang="ts">
const props = defineProps<{
  droppedComponents?: Array<{ name: string }>;
  selectedIdx?: number | null;
}>();

const emit = defineEmits<{
  (e: 'add', item: Record<string, any>): void;
  (e: 'select', idx: number): void;
}>();

function onDrop(event: DragEvent) {
  const raw = event.dataTransfer?.getData('component');
  if (!raw) return;
  emit('add', JSON.parse(raw));
}

function selectItem(idx: number) {
  emit('select', idx);
}
</script>

<template>
  <div class="canvas" @dragover.prevent @drop="onDrop">
    {{ $t('wcm.middleSection') }}
    <div
      v-for="(item, idx) in droppedComponents"
      :key="idx"
      class="canvas-item"
      :class="{ selected: selectedIdx === idx }"
      @click="selectItem(idx)"
    >
      {{ item.name }}
    </div>
  </div>
</template>

<style scoped>
.canvas {
  flex: 1;
  min-height: 100vh;
  padding: 20px;
  background: #fff;
}

.canvas-item {
  margin-bottom: 10px;
  padding: 10px;
  cursor: pointer;
  background: #f5f5f5;
  border: 1px dashed #bfbfbf;
}

.canvas-item.selected {
  background: #e6f7ff;
  border: 2px solid #1890ff;
}
</style>
