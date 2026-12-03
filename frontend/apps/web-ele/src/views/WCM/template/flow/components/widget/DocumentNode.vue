<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

const getGraph = inject<() => any>('getGraph');
const getNode = inject<() => any>('getNode');

const nodeData = ref<Record<string, any>>({});

const nodeStyle = computed(() => {
  const color = nodeData.value?.color || '#ffadd2';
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
</script>

<template>
  <div class="document-node" :style="nodeStyle" @click.stop="handleNodeClick">
    <div class="document-info">
      <template v-if="nodeData.url">
        <a
          :href="nodeData.url"
          target="_blank"
          style="color: #1890ff; word-break: break-all"
        >
          {{ nodeData.fileName || $t('wcm.clickToDownloadDocument') }}
        </a>
      </template>
      <template v-else>
        <span class="document-label">{{ $t('wcm.documentFile') }}</span>
      </template>
    </div>
  </div>
</template>

<style scoped>
.document-node {
  display: flex;
  flex-direction: column;
  width: 100%;
  height: 100%;
  padding: 8px;
  background: #fff;
  border: 2px solid;
  border-radius: 8px;
  transition: all 0.2s ease;
}

.document-info {
  width: 100%;
}

.document-label {
  font-size: 11px;
  font-weight: 500;
  color: #666;
}
</style>
