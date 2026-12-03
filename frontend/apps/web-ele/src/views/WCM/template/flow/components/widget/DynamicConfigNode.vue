<script setup lang="ts">
import {
  computed,
  inject,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue';

import { $t } from '@vben/locales';

import MessageDisplay from './MessageDisplay.vue';
import VariableInputField from './VariableInputField.vue';

const props = withDefaults(
  defineProps<{
    hasSelectedTask?: boolean;
    isExecuting?: boolean;
    isPreview?: boolean;
    nodeData?: Record<string, any>;
  }>(),
  {
    hasSelectedTask: false,
    isExecuting: false,
    isPreview: false,
    nodeData: undefined,
  },
);

const emit = defineEmits<{
  (e: 'connect-widget', data: Record<string, any>): void;
  (e: 'node-click', data: Record<string, any>): void;
  (e: 'widget-connected', data: Record<string, any>): void;
  (e: 'widget-disconnected', data: Record<string, any>): void;
}>();

const getGraph = inject<(() => any) | null>('getGraph', null);
const getNode = inject<(() => any) | null>('getNode', null);

const nodeData = ref<Record<string, any>>({});
const nodeContent = ref<HTMLElement | null>(null);
const labelRefs = ref<Record<string, HTMLElement>>({});
const connectionPointRefs = ref<Record<string, HTMLElement>>({});
const updateTimer = ref<ReturnType<typeof setTimeout> | null>(null);
const isUpdating = ref(false);
const execNowDetail = ref<any[]>([]);

let edgeAddedHandler: (() => void) | null = null;
let edgeRemovedHandler: (() => void) | null = null;
let nodeDataChangeHandler: (() => void) | null = null;

const nodeStyle = computed(() => {
  if (!nodeData.value) return getDefaultNodeStyle();
  const color = nodeData.value.componentColor;
  return {
    borderColor: color,
    backgroundColor: `${color}20`,
    boxShadow: `0 2px 8px ${color}20`,
  };
});

const widgetParams = computed(() => {
  if (!nodeData.value?.workflowRequest) return [];
  return nodeData.value.workflowRequest.filter(
    (param: Record<string, any>) => param.type === 'widget',
  );
});

const hasworkflowRequest = computed(
  () => (nodeData.value?.workflowRequest?.length ?? 0) > 0,
);

const isNodeExecuting = computed(() =>
  execNowDetail.value.some(
    (exec) => exec.componentResultFlag === 'IN_EXECUTION',
  ),
);

const shouldDisableInputs = computed(() => {
  const isExecuting = nodeData.value?.isExecuting ?? props.isExecuting;
  const hasSelectedTask =
    nodeData.value?.hasSelectedTask ?? props.hasSelectedTask;
  return props.isPreview || isExecuting || hasSelectedTask;
});

watch(
  execNowDetail,
  (newVal) => {
    if (newVal && Array.isArray(newVal) && newVal.length > 0) {
      console.log('执行状态数据有效，长度:', newVal.length);
    }
  },
  { immediate: true, deep: true },
);

onMounted(() => {
  if (props.isPreview) {
    nodeData.value = props.nodeData || {};
  } else {
    initCanvasMode();
  }
});

// 预览卡片（左侧列表）会复用组件实例（key 不变），需要同步外部传入的数据
watch(
  () => props.nodeData,
  (val) => {
    if (!props.isPreview) return;
    nodeData.value = val || {};
  },
  { deep: true },
);

onBeforeUnmount(() => {
  if (updateTimer.value) {
    clearTimeout(updateTimer.value);
    updateTimer.value = null;
  }
  labelRefs.value = {};
  connectionPointRefs.value = {};
  cleanupWorkflowListeners();
});

function setLabelRef(id: string, el: any) {
  if (el) {
    labelRefs.value[id] = el as HTMLElement;
  }
}

function setConnectionPointRef(id: string, el: any) {
  if (el) {
    connectionPointRefs.value[id] = el as HTMLElement;
  }
}

function getDefaultNodeStyle() {
  return {
    borderColor: '#d3adf7',
    backgroundColor: '#d3adf7',
    boxShadow: '0 2px 8px #d3adf7',
  };
}

function initCanvasMode() {
  if (!getNode) return;
  const node = getNode();
  nodeData.value = node.data || {};
  initNodeData();
  setupNodeListeners(node);
  nextTick(() => {
    updateNodeSize();
    requestAnimationFrame(() => updateNodeSize());
  });
}

function setupNodeListeners(node: any) {
  node.on('change:data', ({ current }: { current: Record<string, any> }) => {
    nodeData.value = current;
    initNodeData();
    updateNodeSize();
    if (current.execNowDetail && Array.isArray(current.execNowDetail)) {
      execNowDetail.value = JSON.parse(JSON.stringify(current.execNowDetail));
    }
    nextTick(() => {
      updateConnectionPoints();
    });
  });
  setupWorkflowChangeListeners();
}

function setupWorkflowChangeListeners() {
  if (!getGraph) return;
  const graph = getGraph();
  edgeAddedHandler = () => {
    nextTick(() => updateConnectionPoints());
  };
  edgeRemovedHandler = () => {
    nextTick(() => updateConnectionPoints());
  };
  nodeDataChangeHandler = () => {
    nextTick(() => updateConnectionPoints());
  };
  graph.on('edge:added', edgeAddedHandler);
  graph.on('edge:removed', edgeRemovedHandler);
  graph.on('node:change:data', nodeDataChangeHandler);
}

function cleanupWorkflowListeners() {
  if (!getGraph) return;
  const graph = getGraph();
  if (edgeAddedHandler) graph.off('edge:added', edgeAddedHandler);
  if (edgeRemovedHandler) graph.off('edge:removed', edgeRemovedHandler);
  if (nodeDataChangeHandler) graph.off('node:change:data', nodeDataChangeHandler);
}

function initNodeData() {
  if (!nodeData.value.workflowRequest) return;
  nodeData.value.workflowRequest.forEach((param: Record<string, any>) => {
    if (param.type === 'checkbox' && !param.selectedOptions) {
      param.selectedOptions = [];
    }
    // 与旧项目一致：仅 undefined/null 才补默认值；0 是合法单选/下拉取值，不能用 !param.value
    if (param.value === undefined || param.value === null) {
      param.value = '';
    }
    if (
      param.type === 'widget' &&
      (param.widgetValue === undefined || param.widgetValue === null)
    ) {
      param.widgetValue = '';
    }
  });
  if (!nodeData.value.execNowDetail) {
    nodeData.value.execNowDetail = [];
  }
  if (nodeData.value.execNowDetail && Array.isArray(nodeData.value.execNowDetail)) {
    execNowDetail.value = JSON.parse(
      JSON.stringify(nodeData.value.execNowDetail),
    );
  }
}

function updateNodeSize() {
  if (isUpdating.value) return;
  if (updateTimer.value) clearTimeout(updateTimer.value);
  updateTimer.value = setTimeout(() => {
    isUpdating.value = true;
    nextTick(() => {
      adjustNodeSize();
      nextTick(() => {
        updateConnectionPoints();
        isUpdating.value = false;
      });
    });
  }, 50);
}

function adjustNodeSize() {
  if (props.isPreview || !getNode || !nodeContent.value) return;
  const node = getNode();
  const contentEl = nodeContent.value;
  const wrapper = contentEl.closest(
    '.dynamic-config-wrapper',
  ) as HTMLElement | null;

  let contentHeight = contentEl.offsetHeight;
  if (wrapper) {
    const prevHeight = wrapper.style.height;
    const prevMinHeight = wrapper.style.minHeight;
    wrapper.style.height = 'auto';
    wrapper.style.minHeight = '0';
    contentHeight = contentEl.offsetHeight;
    wrapper.style.height = prevHeight;
    wrapper.style.minHeight = prevMinHeight;
  }

  const canvasEl = document.getElementById('graph-container');
  const maxHeight = canvasEl?.clientHeight
    ? Math.floor(canvasEl.clientHeight * 0.95)
    : 1200;
  const finalHeight = Math.min(
    maxHeight,
    Math.max(contentHeight + 26, 80),
  );
  if (Math.abs(finalHeight - node.size().height) > 2) {
    node.resize(240, finalHeight);
  }
}

function updateConnectionPoints() {
  if (props.isPreview || !getNode) return;
  const node = getNode();
  const params = widgetParams.value;
  if (params.length === 0) return;
  const existingPorts = node.getPorts();
  const existingWidgetPorts = existingPorts.filter(
    (port: any) => port.group === 'widget',
  );
  if (existingWidgetPorts.length !== params.length) {
    clearWidgetPorts(node);
    nextTick(() => {
      createWidgetPorts(node);
      nextTick(() => {
        repositionWidgetPorts(node);
        updateAllPortStyles();
      });
    });
  } else {
    repositionWidgetPorts(node);
    updateAllPortStyles();
  }
}

function repositionWidgetPorts(node: any, retry = 0) {
  let needRetry = false;
  widgetParams.value.forEach((param: Record<string, any>) => {
    const portId = `widget-${param.id}`;
    const exists = node.getPorts().some((port: any) => port.id === portId);
    if (!exists) return;
    if (
      !connectionPointRefs.value[param.id] &&
      !labelRefs.value[param.id] &&
      retry < 4
    ) {
      needRetry = true;
      return;
    }
    try {
      const position = calculatePortPosition(param);
      node.setPortProp(portId, 'args', position);
    } catch (error) {
      console.error('更新连接点位置失败:', error);
    }
  });
  if (needRetry) {
    nextTick(() => repositionWidgetPorts(node, retry + 1));
  }
}

function clearWidgetPorts(node: any) {
  node.getPorts().forEach((port: any) => {
    if (port.group === 'widget') node.removePort(port.id);
  });
}

function createWidgetPorts(node: any) {
  const params = widgetParams.value;
  if (params.length === 0) return;
  params.forEach((param: Record<string, any>, widgetParamIndex: number) => {
    const allParamIndex = nodeData.value.workflowRequest.findIndex(
      (p: Record<string, any>) => p.id === param.id,
    );
    createPort(node, param, allParamIndex, widgetParamIndex);
  });
}

function createPort(
  node: any,
  param: Record<string, any>,
  _allParamIndex: number,
  _widgetParamIndex: number,
) {
  const portId = `widget-${param.id}`;
  const isConnected = !!param.connectedWidget;
  try {
    const position = calculatePortPosition(param);
    const portStyle = getPortStyle(isConnected);
    node.addPort({
      id: portId,
      group: 'widget',
      args: position,
      attrs: {
        circle: {
          r: 6,
          magnet: true,
          ...portStyle,
          cursor: 'crosshair',
        },
      },
      data: { paramId: param.id, paramType: 'widget' },
    });
    updatePortStyle(node, portId, isConnected);
  } catch (error) {
    console.error('创建端口失败:', error);
  }
}

function getPortStyle(isConnected: boolean) {
  if (isConnected) {
    return { stroke: '#52c41a', fill: '#fff', strokeWidth: 2 };
  }
  return { stroke: '#40a9ff', fill: '#fff', strokeWidth: 2 };
}

function updatePortStyle(node: any, portId: string, isConnected: boolean) {
  const style = getPortStyle(isConnected);
  try {
    node.setPortProp(portId, 'attrs', {
      circle: { r: 6, magnet: true, ...style, cursor: 'crosshair' },
    });
  } catch (error) {
    console.error('更新端口样式失败:', error);
  }
}

function updateAllPortStyles() {
  if (props.isPreview || !getNode) return;
  const node = getNode();
  widgetParams.value.forEach((param: Record<string, any>) => {
    const portId = `widget-${param.id}`;
    const isConnected = !!param.connectedWidget;
    const portExists = node
      .getPorts()
      .some((port: any) => port.id === portId);
    if (portExists) {
      updatePortStyle(node, portId, isConnected);
    } else {
      updateConnectionPoints();
    }
  });
}

function getPortPositionRootEl() {
  // 与旧项目一致：端口坐标相对 nodeContent（resize 的 +26 已含标题区）
  return nodeContent.value;
}

function calculatePortPosition(param: Record<string, any>) {
  try {
    const rootEl = getPortPositionRootEl();
    if (!rootEl) return getDefaultPortPosition(param);

    const rootRect = rootEl.getBoundingClientRect();
    const labelEl = labelRefs.value[param.id];
    if (!labelEl) return getDefaultPortPosition(param);

    const labelRect = labelEl.getBoundingClientRect();
    const relativeLeft = labelRect.left - rootRect.left;
    const relativeTop = labelRect.top - rootRect.top;

    // 与旧项目 social_media_web 一致：label 垂直中心 + 22px
    return {
      x: Math.max(0, relativeLeft - 12),
      y: relativeTop + labelRect.height / 2 + 18,
    };
  } catch (error) {
    console.error('计算连接点位置失败:', error);
    return getDefaultPortPosition(param);
  }
}

function getDefaultPortPosition(param: Record<string, any>) {
  const paramIndex = nodeData.value.workflowRequest.findIndex(
    (p: Record<string, any>) => p.id === param.id,
  );
  const topPadding = 0;
  const itemSpacing = 42;
  const labelHeight = 14;
  return {
    x: 8,
    y: topPadding + paramIndex * itemSpacing + labelHeight / 2,
  };
}

function handleNodeClick() {
  if (props.isPreview) {
    emit('node-click', nodeData.value);
  } else {
    selectNode();
  }
}

function selectNode() {
  if (!getNode || !getGraph) return;
  const node = getNode();
  const graph = getGraph();
  if (graph && node) graph.select([node]);
}

function saveParamValue(param: Record<string, any>, value: unknown) {
  if (props.isPreview || !getNode) return;
  const node = getNode();
  const currentData = node.getData() || {};
  const workflowRequest = Array.isArray(currentData.workflowRequest)
    ? [...currentData.workflowRequest]
    : [];
  const paramIndex = workflowRequest.findIndex(
    (p: Record<string, any>) => p.id === param.id,
  );
  if (paramIndex === -1) return;

  const nextParam = { ...workflowRequest[paramIndex] };
  if (param.type === 'checkbox') {
    nextParam.selectedOptions = value;
  } else {
    nextParam.value = value;
  }
  workflowRequest[paramIndex] = nextParam;
  node.setData({ ...currentData, workflowRequest });
}

function getAllNodesParams() {
  if (!getGraph) return [];
  try {
    const graph = getGraph();
    const allNodes = graph.getNodes();
    const allParams: Record<string, any>[] = [];
    const currentNode = getNode?.();
    const currentNodeId = currentNode ? currentNode.id : null;
    const allPredecessorIds = getAllPredecessorNodeIds(currentNodeId, graph);
    allNodes.forEach((node: any) => {
      if (node.id === currentNodeId) return;
      if (node.shape !== 'dag-dynamic-config') return;
      const data = node.getData() || {};
      const nodeName = data.componentName || data.name || '未知节点';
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
        if (allPredecessorIds.includes(node.id)) {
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
      }
    });
    return allParams;
  } catch {
    return [];
  }
}

function getAllPredecessorNodeIds(currentNodeId: string | null, graph: any) {
  if (!currentNodeId || !graph) return [];
  try {
    const predecessorIds = new Set<string>();
    const visited = new Set<string>();
    const findPredecessors = (nodeId: string) => {
      if (visited.has(nodeId)) return;
      visited.add(nodeId);
      const allNodes = graph.getNodes();
      const current = allNodes.find((node: any) => node.id === nodeId);
      if (!current) return;
      const data = current.getData();
      const sourceId = data?.source;
      if (sourceId && sourceId !== 'start-node') {
        const sourceNode = allNodes.find((node: any) => node.id === sourceId);
        if (sourceNode && sourceNode.shape === 'dag-dynamic-config') {
          predecessorIds.add(sourceId);
          findPredecessors(sourceId);
        }
      }
    };
    findPredecessors(currentNodeId);
    return Array.from(predecessorIds);
  } catch {
    return [];
  }
}

function handleConnectionClick(param: Record<string, any>) {
  const eventData = { param, nodeData: nodeData.value };
  emit('connect-widget', eventData);
  if (!props.isPreview) {
    triggerCanvasEvent('connect-widget', eventData);
  }
}

function triggerCanvasEvent(eventName: string, data: Record<string, any>) {
  try {
    window.dispatchEvent(new CustomEvent(eventName, { detail: data }));
  } catch (error) {
    console.error('触发画布事件失败:', error);
  }
}

function canConnectWidget(param: Record<string, any>, widgetData: Record<string, any>) {
  return (
    param.type === 'widget' &&
    ['audio', 'image', 'video', 'document', 'text'].includes(widgetData.type)
  );
}

function updateWidgetConnection(
  param: Record<string, any>,
  connectedWidget: Record<string, any> | null,
  eventType: 'widget-connected' | 'widget-disconnected',
) {
  if (props.isPreview || !getNode) return;
  const node = getNode();
  const currentData = node.getData();
  const updatedData = { ...currentData };
  if (updatedData.workflowRequest) {
    const paramIndex = updatedData.workflowRequest.findIndex(
      (p: Record<string, any>) => p.id === param.id,
    );
    if (paramIndex !== -1) {
      updatedData.workflowRequest[paramIndex].connectedWidget = connectedWidget;
    }
  }
  node.setData(updatedData);
  emit(eventType, { param, widgetData: connectedWidget });
  nextTick(() => {
    updateAllPortStyles();
  });
}

function connectWidget(param: Record<string, any>, widgetData: Record<string, any>) {
  if (!canConnectWidget(param, widgetData)) return;
  updateWidgetConnection(param, widgetData, 'widget-connected');
}

function disconnectWidget(param: Record<string, any>) {
  updateWidgetConnection(param, null, 'widget-disconnected');
}

defineExpose({
  connectWidget,
  disconnectWidget,
  updateAllPortStyles,
});
</script>

<template>
  <div
    v-if="nodeData"
    class="dynamic-config-wrapper"
    :class="{ 'preview-mode': isPreview }"
  >
    <div :style="{ color: nodeData.componentColor }" class="config-header">
      {{ nodeData.componentName }}
    </div>

    <div
      class="dynamic-config-node"
      :class="{ executing: isNodeExecuting }"
      :style="nodeStyle"
      @click="handleNodeClick"
    >
      <div ref="nodeContent" class="node-content">
        <div v-if="hasworkflowRequest" class="preview-controls">
          <div
            v-for="param in nodeData.workflowRequest"
            :key="param.id"
            class="preview-control-item"
          >
            <div
              v-if="param.type === 'widget' && !isPreview"
              :ref="(el) => setConnectionPointRef(param.id, el)"
              class="widget-connection-point"
              :class="{ connected: param.connectedWidget }"
              :title="
                param.connectedWidget
                  ? $t('wcm.connected') + param.connectedWidget.name
                  : $t('wcm.clickToConnectOtherComponent')
              "
              @click="handleConnectionClick(param)"
            ></div>

            <label
              :ref="(el) => setLabelRef(param.id, el)"
              class="preview-label"
            >
              <span v-if="param.required" class="required-asterisk">*</span>
              {{ param.displayName }}
            </label>

            <div class="preview-control">
              <div v-if="param.type === 'widget'" class="widget-preview-mode">
                <span class="widget-type-indicator">{{
                  $t('wcm.widgetType')
                }}</span>
              </div>

              <VariableInputField
                v-else-if="param.type === 'text'"
                v-model="param.value"
                :placeholder="
                  param.required ? $t('wcm.required') : $t('wcm.optional')
                "
                :disabled="shouldDisableInputs"
                :all-nodes-params="getAllNodesParams()"
                :current-row-id="nodeData.currentRowId || ''"
                :only-text-library="!!nodeData.currentRowId"
                :flow-library="!nodeData.currentRowId"
                @change="saveParamValue(param, $event)"
              />

              <el-select
                v-else-if="param.type === 'dropdown'"
                v-model="param.value"
                size="small"
                :disabled="shouldDisableInputs"
                :placeholder="$t('wcm.pleaseSelect')"
                style="width: 100%"
                @change="saveParamValue(param, $event)"
                @update:model-value="saveParamValue(param, $event)"
              >
                <el-option
                  v-for="option in param.options"
                  :key="option.value"
                  :label="option.display"
                  :value="option.value"
                />
              </el-select>

              <el-radio-group
                v-else-if="param.type === 'radio'"
                v-model="param.value"
                size="small"
                :disabled="shouldDisableInputs"
                @change="saveParamValue(param, $event)"
                @update:model-value="saveParamValue(param, $event)"
              >
                <el-radio
                  v-for="option in param.options"
                  :key="option.value"
                  :value="option.value"
                >
                  {{ option.display }}
                </el-radio>
              </el-radio-group>

              <el-checkbox-group
                v-else-if="param.type === 'checkbox'"
                v-model="param.selectedOptions"
                size="small"
                :disabled="shouldDisableInputs"
                @change="saveParamValue(param, $event)"
              >
                <el-checkbox
                  v-for="option in param.options"
                  :key="option.value"
                  :value="option.value"
                >
                  {{ option.display }}
                </el-checkbox>
              </el-checkbox-group>
            </div>
          </div>
        </div>

        <div v-else class="default-content">
          <span class="default-text">{{
            nodeData.componentName || $t('wcm.dynamicConfig')
          }}</span>
        </div>
      </div>
    </div>

    <MessageDisplay :is-preview="isPreview" :node-data="nodeData" />
  </div>
</template>

<style scoped>
.dynamic-config-wrapper {
  position: relative;
  display: flex;
  flex-direction: column;
  width: 100%;
  margin-bottom: 16px;
  background: transparent;
}

.dynamic-config-wrapper :deep(.message-display) {
  flex-shrink: 0;
  margin-top: 8px;
}

.dynamic-config-wrapper:not(.preview-mode) {
  margin-bottom: 0;
}

.config-header {
  z-index: 1000;
  font-size: 14px;
  font-weight: 600;
}

.dynamic-config-wrapper.preview-mode {
  width: 100%;
  max-width: 100%;
  min-width: 0;
  margin-bottom: 12px;
}

.dynamic-config-wrapper.preview-mode .config-header {
  padding-right: 52px;
  margin-bottom: 6px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.dynamic-config-wrapper.preview-mode .dynamic-config-node {
  width: 100%;
  max-width: 100%;
  box-sizing: border-box;
}

.dynamic-config-wrapper.preview-mode .node-content {
  width: 100%;
  min-width: 0;
  max-width: 100%;
  padding: 8px;
  box-sizing: border-box;
}

.dynamic-config-wrapper.preview-mode .preview-control {
  min-width: 0;
}

.dynamic-config-wrapper.preview-mode .param-form :deep(.el-input),
.dynamic-config-wrapper.preview-mode .param-form :deep(.el-select) {
  width: 100% !important;
  max-width: 100%;
}

.dynamic-config-node {
  width: auto;
  overflow: hidden;
  cursor: pointer;
  background: #f6ffed;
  border: 1px solid;
  border-radius: 6px;
  transition: all 0.2s ease;
}

.dynamic-config-node:hover {
  box-shadow: 0 4px 12px rgb(0 0 0 / 15%);
  transform: translateY(-1px);
}

.node-content {
  width: auto;
  min-width: 240px;
  padding: 12px;
  padding-top: 20px;
}

.preview-controls {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.preview-control-item {
  display: flex;
  gap: 8px;
  align-items: flex-start;
}

.preview-label {
  display: flex;
  flex-shrink: 0;
  align-items: flex-start;
  justify-content: flex-start;
  box-sizing: border-box;
  width: 60px;
  min-width: 60px;
  max-width: 60px;
  padding-top: 2px;
  font-size: 12px;
  line-height: 1.4;
  color: #333;
  word-break: break-all;
  overflow-wrap: anywhere;
}

/* 与旧项目 Ant Design small 控件行高对齐 */
.preview-control :deep(.el-select .el-select__wrapper) {
  min-height: 24px;
}

.preview-control :deep(.el-radio-group),
.preview-control :deep(.el-checkbox-group) {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 4px 12px;
  align-items: center;
  line-height: 24px;
}

.preview-control :deep(.el-radio),
.preview-control :deep(.el-checkbox) {
  height: 24px;
  margin-right: 0;
}

.preview-control :deep(.el-radio__label),
.preview-control :deep(.el-checkbox__label) {
  padding-left: 6px;
  font-size: 12px;
  line-height: 24px;
}

.required-asterisk {
  margin-right: 4px;
  font-weight: bold;
  color: #ff4d4f;
}

.preview-control {
  flex: 1;
  min-width: 0;
}

.widget-preview-mode {
  display: flex;
  align-items: center;
  height: 24px;
  padding: 0 8px;
}

.widget-type-indicator {
  padding: 4px 8px;
  font-size: 12px;
  font-style: italic;
  color: #8c8c8c;
  background-color: #f5f5f5;
  border: 1px solid #e8e8e8;
  border-radius: 4px;
}

.default-content {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 40px;
}

.default-text {
  font-size: 12px;
  font-weight: 500;
  color: #666;
}

.dynamic-config-wrapper :deep(.x6-port) {
  z-index: 10;
}

.widget-connection-point {
  position: relative;
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 16px;
  height: 16px;
  margin-top: 6px;
  margin-right: 2px;
  cursor: pointer;
}

@keyframes executing-pulse {
  0% {
    background: linear-gradient(
      45deg,
      rgb(14 5 213 255 / 5%),
      rgb(186 231 255 / 5%),
      rgb(214 244 255 / 5%)
    );
    border-color: #91d5ff;
    box-shadow:
      0 0 15px rgb(145 213 255 / 30%),
      0 2px 8px rgb(0 0 0 / 10%);
    opacity: 0.8;
  }

  50% {
    background: linear-gradient(
      45deg,
      rgb(145 213 255 / 15%),
      rgb(186 231 255 / 15%),
      rgb(214 244 255 / 15%)
    );
    border-color: #40a9ff;
    box-shadow:
      0 0 25px rgb(64 169 255 / 60%),
      0 2px 8px rgb(0 0 0 / 10%);
    opacity: 1;
  }

  100% {
    background: linear-gradient(
      45deg,
      rgb(145 213 255 / 5%),
      rgb(186 231 255 / 5%),
      rgb(214 244 255 / 5%)
    );
    border-color: #91d5ff;
    box-shadow:
      0 0 15px rgb(145 213 255 / 30%),
      0 2px 8px rgb(0 0 0 / 10%);
    opacity: 0.8;
  }
}

@keyframes gradient-move {
  0% {
    background-position: 0% 50%;
  }

  50% {
    background-position: 100% 50%;
  }

  100% {
    background-position: 0% 50%;
  }
}

.dynamic-config-node.executing {
  background: linear-gradient(
    45deg,
    rgb(145 213 255 / 5%),
    rgb(186 231 255 / 5%),
    rgb(214 244 255 / 5%)
  );
  background-size: 200% 200%;
  border-color: #91d5ff !important;
  border-style: solid !important;
  border-width: 2px !important;
  transition: all 0.3s ease;
  animation:
    executing-pulse 3s ease-in-out infinite,
    gradient-move 4s ease-in-out infinite;
}
</style>
