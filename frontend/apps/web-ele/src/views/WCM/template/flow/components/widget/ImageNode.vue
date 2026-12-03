<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElDialog } from 'element-plus';

const getGraph = inject<() => any>('getGraph');
const getNode = inject<() => any>('getNode');

const nodeData = ref<Record<string, any>>({});
const showModal = ref(false);

const nodeStyle = computed(() => {
  const color = nodeData.value?.color || '#b7eb8f';
  return {
    borderColor: color,
    boxShadow: `0 2px 8px ${color}20`,
  };
});

onMounted(() => {
  const node = getNode?.();
  if (!node) return;
  nodeData.value = node.data || {};
  node.on('change:data', ({ current }: { current: Record<string, any> }) => {
    nodeData.value = current;
  });
});

function handleNodeClick() {
  const node = getNode?.();
  const graph = getGraph?.();
  if (graph && node) graph.select([node]);
}

function showImageModal() {
  showModal.value = true;
}

function hideImageModal() {
  showModal.value = false;
}
</script>

<template>
  <div class="image-node-root">
    <div class="image-node" :style="nodeStyle" @click.stop="handleNodeClick">
      <img class="image" :src="nodeData.url" :alt="$t('wcm.image')" />
      <div class="zoom-button" @click.stop="showImageModal">
        <i class="zoom-icon">🔍</i>
      </div>
    </div>
    <ElDialog
      v-model="showModal"
      :title="$t('wcm.imagePreview')"
      width="800px"
      destroy-on-close
      append-to-body
      @close="hideImageModal"
    >
      <div class="image-preview-container">
        <img
          class="preview-image"
          :src="nodeData.url"
          :alt="$t('wcm.imagePreview')"
        />
      </div>
    </ElDialog>
  </div>
</template>

<style scoped>
.image-node-root {
  width: 100px;
  height: 100px;
}

.image-node {
  position: relative;
  display: flex;
  flex-direction: column;
  width: 100px;
  height: 100px;
  overflow: hidden;
  background: #fff;
  border: 2px solid;
  border-radius: 8px;
  box-sizing: border-box;
  transition: all 0.2s ease;
}

.image {
  width: 100%;
  height: 100%;
  object-fit: cover;
  border-radius: 8px;
}

.zoom-button {
  position: absolute;
  top: 8px;
  right: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  cursor: pointer;
  background: rgb(0 0 0 / 60%);
  border-radius: 50%;
  opacity: 0;
  transition: all 0.2s ease;
}

.zoom-button:hover {
  background: rgb(0 0 0 / 80%);
  transform: scale(1.1);
}

.zoom-icon {
  font-size: 16px;
  color: white;
}

.image-node:hover .zoom-button {
  opacity: 1;
}

.image-preview-container {
  display: flex;
  align-items: center;
  justify-content: center;
}

.preview-image {
  max-width: 100%;
  max-height: 70vh;
  object-fit: contain;
  border-radius: 8px;
  box-shadow: 0 4px 12px rgb(0 0 0 / 10%);
}
</style>
