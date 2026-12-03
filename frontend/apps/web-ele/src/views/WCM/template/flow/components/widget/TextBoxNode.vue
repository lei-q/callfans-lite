<script setup lang="ts">
import { computed, inject, nextTick, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import VariableInputField from './VariableInputField.vue';

const props = withDefaults(
  defineProps<{
    hasSelectedTask?: boolean;
  }>(),
  {
    hasSelectedTask: false,
  },
);

const getGraph = inject<() => any>('getGraph');
const getNode = inject<() => any>('getNode');

const nodeData = ref<Record<string, any>>({});
const rootRef = ref<HTMLElement | null>(null);
const inputField = ref<InstanceType<typeof VariableInputField> | null>(null);

const nodeStyle = computed(() => {
  const color = nodeData.value.color || '#ffe58f';
  return {
    borderColor: color,
    boxShadow: `0 2px 8px ${color}20`,
  };
});

const shouldDisableEdit = computed(() => {
  const isExecuting = nodeData.value?.isExecuting ?? false;
  const hasSelectedTask =
    nodeData.value?.hasSelectedTask ?? props.hasSelectedTask;
  return isExecuting || hasSelectedTask;
});

onMounted(() => {
  const node = getNode?.();
  if (!node) return;
  nodeData.value = node.data || {};
  node.on('change:data', ({ current }: { current: Record<string, any> }) => {
    nodeData.value = current;
  });
  nextTick(() => {
    adjustNodeSize();
    requestAnimationFrame(() => adjustNodeSize());
  });
});

function handleNodeClick() {
  const node = getNode?.();
  const graph = getGraph?.();
  if (graph && node) graph.select([node]);
}

function handleInput() {
  nextTick(() => adjustNodeSize());
}

function handleValueChange(value: string) {
  const node = getNode?.();
  if (node) {
    const currentData = node.getData();
    node.setData({ ...currentData, value });
  }
}

function finishEdit() {
  nextTick(() => adjustNodeSize());
}

function adjustNodeSize() {
  const node = getNode?.();
  const root = rootRef.value;
  if (!node || !root) return;
  try {
    nextTick(() => {
      const inputContent = root.querySelector('.input-content') as HTMLElement | null;
      if (!inputContent) return;

      // 量高前打断 body/fo 的 100% 链，避免 scrollHeight 读到画布级高度（旧项目画布较矮不易触发）
      const prevHeight = root.style.height;
      const prevMinHeight = root.style.minHeight;
      root.style.height = 'auto';
      root.style.minHeight = '0';

      const contentHeight = inputContent.scrollHeight;

      root.style.height = prevHeight;
      root.style.minHeight = prevMinHeight;

      const minHeight = 40;
      const padding = 4;
      const newHeight = Math.min(
        300,
        Math.max(minHeight, contentHeight + padding),
      );
      if (Math.abs(newHeight - node.size().height) > 2) {
        node.resize(180, newHeight);
      }
    });
  } catch (error) {
    console.warn('调整节点大小失败:', error);
  }
}

function getAllNodesParams() {
  if (!getGraph) return [];
  try {
    const graph = getGraph();
    const allNodes = graph.getNodes();
    const allParams: Array<Record<string, any>> = [];
    allNodes.forEach((node: any) => {
      if (node.shape !== 'dag-dynamic-config') return;
      const data = node.getData() || {};
      const nodeName =
        data.componentName || data.name || $t('wcm.unknownNode');
      if (data.workflowRequest && Array.isArray(data.workflowRequest)) {
        data.workflowRequest.forEach((param: Record<string, any>) => {
          if (param.displayName && param.paramName) {
            allParams.push({
              ...param,
              nodeName,
              componentType: data.componentType || data.config?.componentType,
              nodeId: node.id,
              paramType: 'request',
              fullVariable: `${nodeName}.${param.paramName}`,
            });
          }
        });
      }
      if (data.workflowResponse && Array.isArray(data.workflowResponse)) {
        data.workflowResponse.forEach((param: Record<string, any>) => {
          if (param.displayName && param.paramName) {
            allParams.push({
              ...param,
              nodeName,
              componentType: data.componentType || data.config?.componentType,
              nodeId: node.id,
              paramType: 'response',
              fullVariable: `${nodeName}.${param.paramName}`,
            });
          }
        });
      }
    });
    return allParams;
  } catch {
    return [];
  }
}
</script>

<template>
  <div
    ref="rootRef"
    class="textbox-node"
    :style="nodeStyle"
    @click.stop="handleNodeClick"
  >
    <VariableInputField
      ref="inputField"
      :model-value="nodeData.value"
      :placeholder="$t('wcm.pleaseEnterContent')"
      :all-nodes-params="getAllNodesParams()"
      :disabled="shouldDisableEdit"
      @update:model-value="handleValueChange"
      @change="handleValueChange"
      @input="handleInput"
      @blur="finishEdit"
    />
  </div>
</template>

<style scoped>
.textbox-node {
  display: flex;
  flex-direction: column;
  width: auto;
  min-width: 60px;
  max-width: 200px;
  min-height: 40px;
  padding: 0;
  overflow: visible;
  background: #fff;
  border: 2px solid;
  border-radius: 8px;
  transition: all 0.2s ease;
}

.textbox-node :deep(.variable-input-wrapper) {
  width: 100%;
}

.textbox-node :deep(.input-container) {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-start;
  width: 100%;
  min-height: 40px;
  padding: 2px 12px;
  margin: 0;
  background: transparent !important;
  border: none !important;
}

.textbox-node :deep(.input-content) {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  align-items: center;
  align-content: center;
  width: 100%;
  min-height: 24px;
  font-size: 14px;
  line-height: 1.4;
  word-break: break-word;
  overflow-wrap: break-word;
  background: transparent;
  border: none;
}

.textbox-node :deep(.inline-input) {
  flex: 1;
  width: 100% !important;
  min-height: 20px !important;
  padding: 0 !important;
  margin: 0 !important;
  font-size: 14px !important;
  line-height: 1.4 !important;
  background: transparent !important;
  border: none !important;
  outline: none !important;
}

.textbox-node :deep(.inline-input:focus) {
  border: none !important;
  outline: none !important;
  box-shadow: none !important;
}

.textbox-node :deep(.inline-tag) {
  display: inline-flex;
  align-items: center;
  max-width: 120px;
  padding: 2px 6px;
  margin: 1px;
  font-size: 12px;
  border-radius: 4px;
}

.textbox-node :deep(.tag-close) {
  margin-left: 4px;
  font-size: 10px;
}

.text-display {
  display: flex;
  align-items: center;
  width: auto;
  min-height: 24px;
  padding: 8px 12px;
  font-size: 14px;
  line-height: 1.4;
  color: #333;
  word-break: break-word;
  overflow-wrap: break-word;
  white-space: nowrap;
  cursor: pointer;
  transition: background-color 0.2s ease;
}

.text-display:hover {
  background-color: rgb(0 0 0 / 5%);
  border-radius: 4px;
}
</style>
