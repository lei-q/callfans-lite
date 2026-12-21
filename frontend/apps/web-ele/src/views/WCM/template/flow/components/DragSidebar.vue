<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import {
  deleteWcmSystemComponentApi,
  getWcmSystemComponentDetailApi,
  postWcmSystemComponentListApi,
} from '#/api';
import AppIcon from '#/components/AppIcon/index.vue';
import { useDictStore } from '#/store/dict';

import { widgetConfigList } from './config';
import DynamicConfigNode from './widget/DynamicConfigNode.vue';

const props = withDefaults(
  defineProps<{
    isExecuting?: boolean;
    hasSelectedTask?: boolean;
    isEditMode?: boolean;
  }>(),
  {
    isExecuting: false,
    hasSelectedTask: false,
    isEditMode: false,
  },
);

const emit = defineEmits<{
  (
    e: 'changeDrawerVisible',
    visible: boolean,
    config?: Record<string, any>,
  ): void;
}>();

const dictStore = useDictStore();

const search = reactive({
  componentName: '',
  componentType: undefined as string | undefined,
});
const activeTab = ref('all');
const customConfigs = ref<Array<Record<string, any>>>([]);
const mouseXY = reactive({ x: 0, y: 0 });

const componentTypeOps = computed(() =>
  dictStore.getDictOptions('AIGC_FILE_TYPE'),
);

const configList = computed(() =>
  widgetConfigList.map((item) => ({
    ...item,
    label: getConfigLabel(item.type),
    name: getConfigLabel(item.type),
    data: {
      ...item.data,
      name: getConfigLabel(item.type),
      text: item.type === 'text' ? $t('wcm.pleaseEnterText') : item.data?.text,
    },
  })),
);

const tabList = computed(() => {
  const allOption = { value: 'all', label: $t('wcm.all') };
  const typeOptions = componentTypeOps.value.map(
    (item: Record<string, any>) => ({
      value: String(item.name).toLowerCase(),
      label: getTypeLabel(item.name),
    }),
  );
  return [allOption, ...typeOptions];
});

let dragoverHandler: ((e: DragEvent) => void) | null = null;

onMounted(() => {
  const container = document.getElementById('container');
  dragoverHandler = (e: DragEvent) => {
    mouseXY.x = e.clientX;
    mouseXY.y = e.clientY;
  };
  container?.addEventListener('dragover', dragoverHandler, false);
  loadCustomConfigs();
});

onUnmounted(() => {
  const container = document.getElementById('container');
  if (dragoverHandler) {
    container?.removeEventListener('dragover', dragoverHandler);
  }
});

function getConfigLabel(type: string) {
  const labelMap: Record<string, string> = {
    audio: $t('wcm.audioLabel'),
    image: $t('wcm.imageLabel'),
    video: $t('wcm.videoLabel'),
    document: $t('wcm.documentLabel'),
    text: $t('wcm.textLabel'),
  };
  return labelMap[type] || type;
}

function getTypeLabel(typeName: string) {
  const labelMap: Record<string, string> = {
    IMAGE: $t('wcm.imageLabel'),
    AUDIO: $t('wcm.audioLabel'),
    VIDEO: $t('wcm.videoLabel'),
    DOCUMENT: $t('wcm.documentLabel'),
    TEXT: $t('wcm.textLabel'),
  };
  return labelMap[typeName?.toUpperCase()] || typeName;
}

async function handleTabClick(tabValue: string) {
  activeTab.value = tabValue;
  search.componentType =
    tabValue === 'all' ? undefined : tabValue.toUpperCase();
  await loadCustomConfigs();
}

let loadCustomConfigsPromise: Promise<void> | null = null;

async function loadCustomConfigs() {
  if (loadCustomConfigsPromise) {
    return loadCustomConfigsPromise;
  }
  loadCustomConfigsPromise = (async () => {
    try {
      const result: any = await postWcmSystemComponentListApi({ ...search });
      customConfigs.value = result.data || [];
    } finally {
      loadCustomConfigsPromise = null;
    }
  })();
  return loadCustomConfigsPromise;
}

function renderDynamicConfig(config: Record<string, any>) {
  return {
    type: 'dynamic_config',
    componentName: config.componentName || $t('wcm.unnamedConfig'),
    componentColor: config.componentColor || '#1890ff',
    fields: config.fields || [],
    workflowRequest: config.workflowRequest || [],
    workflowResponse: config.workflowResponse || [],
    config,
  };
}

function onDragStart(item: Record<string, any>, event: DragEvent) {
  if (props.isExecuting || props.hasSelectedTask) {
    event.preventDefault();
    return;
  }
  const target = event.currentTarget as HTMLElement;
  const rect = target.getBoundingClientRect();
  const offsetX = event.clientX - rect.left;
  const offsetY = event.clientY - rect.top;
  const dragData = nodeConfig(item, 0, 0);
  dragData.__offsetX = offsetX;
  dragData.__offsetY = offsetY;
  event.dataTransfer?.setData('widget', JSON.stringify(dragData));
}

function nodeConfig(item: Record<string, any>, x: number, y: number) {
  const time = Date.now();
  const basicWidgetPorts = {
    groups: {
      right: {
        position: { name: 'absolute', args: { x: '100%', y: '50%' } },
        attrs: {
          circle: {
            r: 6,
            magnet: true,
            stroke: '#C2C8D5',
            strokeWidth: 1,
            fill: '#fff',
          },
        },
      },
    },
    items: [{ id: `right-${time}`, group: 'right' }],
  };

  const dynamicGroups = {
    groups: {
      left: {
        position: { name: 'absolute', args: { x: 0, y: '50%' } },
        attrs: {
          circle: {
            r: 6,
            magnet: true,
            stroke: '#C2C8D5',
            strokeWidth: 1,
            fill: '#fff',
          },
        },
      },
      right: {
        position: { name: 'absolute', args: { x: '100%', y: '50%' } },
        attrs: {
          circle: {
            r: 6,
            magnet: true,
            stroke: '#C2C8D5',
            strokeWidth: 1,
            fill: '#fff',
          },
        },
      },
    },
    items: [
      { id: `left-${time}`, group: 'left' },
      { id: `right-${time}`, group: 'right' },
    ],
    widget: {
      position: 'absolute',
      attrs: {
        circle: {
          r: 0,
          magnet: true,
          stroke: 'transparent',
          strokeWidth: 0,
          fill: 'transparent',
          cursor: 'crosshair',
        },
      },
      markup: [{ tagName: 'circle', selector: 'circle' }],
    },
  };

  let shape = 'dag-textbox';
  let nodeHeight = 40;
  let nodeWidth = 240;

  if (item.type === 'dynamic_config') {
    shape = 'dag-dynamic-config';
    const paramCount = item.workflowRequest ? item.workflowRequest.length : 1;
    nodeHeight = Math.max(40, 32 + paramCount * 42);
  } else {
    switch (item.type) {
      case 'audio':
        shape = 'dag-audio';
        nodeWidth = 180;
        nodeHeight = 50;
        break;
      case 'video':
        shape = 'dag-video';
        nodeWidth = 240;
        nodeHeight = 100;
        break;
      case 'image':
        shape = 'dag-image';
        nodeWidth = 100;
        nodeHeight = 100;
        break;
      case 'text':
        shape = 'dag-textbox';
        nodeWidth = 180;
        nodeHeight = 40;
        break;
      case 'document':
        shape = 'dag-document';
        nodeWidth = 180;
        nodeHeight = 60;
        break;
    }
  }

  return {
    x,
    y,
    shape,
    width: nodeWidth,
    height: nodeHeight,
    data: { ...item },
    ports: item.type === 'dynamic_config' ? dynamicGroups : basicWidgetPorts,
  };
}

function handleAddWidget() {
  emit('changeDrawerVisible', true, null);
}

async function handleEditConfig(config: Record<string, any>) {
  try {
    const result: any = await getWcmSystemComponentDetailApi(config.id);
    if (result?.data) {
      emit('changeDrawerVisible', true, result.data);
    } else {
      emit('changeDrawerVisible', true, config);
    }
  } catch {
    emit('changeDrawerVisible', true, config);
  }
}

async function handleDeleteConfig(id: number | string) {
  try {
    await deleteWcmSystemComponentApi(id);
    await loadCustomConfigs();
  } catch {
    // ignore
  }
}

async function handleConfigAdded(_config?: Record<string, any>) {
  // 保存后列表接口可能短暂延迟：优先用详情接口回填，确保左侧立刻更新
  const id = _config?.id ?? _config?.componentId;
  if (id) {
    try {
      const detail: any = await getWcmSystemComponentDetailApi(id);
      const data = detail?.data || _config;
      if (data) {
        const next = [...customConfigs.value];
        const idx = next.findIndex((it) => (it.id ?? it.componentId) === id);
        if (idx >= 0) next[idx] = { ...next[idx], ...data };
        else next.unshift(data);
        customConfigs.value = next;
      }
    } catch {
      // ignore: 兜底走列表刷新
    }
  }

  // 兜底：再拉一次列表（哪怕有延迟，也会在后续一次更新）
  await loadCustomConfigs();
}

defineExpose({
  handleConfigAdded,
  loadCustomConfigs,
  nodeConfig,
});
</script>

<template>
  <div class="sidebar">
    <div class="search-container">
      <div class="search-box">
        <input
          v-model="search.componentName"
          type="text"
          class="search-input"
          :placeholder="$t('wcm.searchComponent')"
          @keyup.enter="loadCustomConfigs"
        />
        <span class="search-icon" @click="loadCustomConfigs">🔍</span>
      </div>
    </div>

    <div class="section-title">
      <h3>{{ $t('wcm.widget') }}</h3>
    </div>

    <div class="widget-list">
      <div
        v-for="item in configList"
        :key="item.type"
        class="widget-item"
        draggable="true"
        :class="{ disabled: isExecuting || hasSelectedTask }"
        @dragstart="onDragStart(item, $event)"
      >
        <div class="widget-icon" :style="{ backgroundColor: item.color }">
          <span class="icon-text">{{ item.icon }}</span>
        </div>
        <div class="widget-label">{{ item.label }}</div>
      </div>
    </div>

    <div class="widget-tabs">
      <div class="tabs-container">
        <div
          v-for="tab in tabList"
          :key="tab.value"
          class="tab-item"
          :class="{ active: activeTab === tab.value }"
          @click="handleTabClick(tab.value)"
        >
          {{ tab.label }}
        </div>
      </div>
      <div class="custom-plus-btn" @click="handleAddWidget">
        <span class="plus-icon">+</span>
      </div>
    </div>

    <div class="dynamic-configs-section">
      <div v-if="customConfigs.length > 0">
        <div
          v-for="config in customConfigs"
          :key="config.id"
          class="config-item"
          draggable="true"
          :class="{ disabled: isExecuting || hasSelectedTask }"
          @dragstart="onDragStart(renderDynamicConfig(config), $event)"
        >
          <DynamicConfigNode :node-data="config" :is-preview="true" />
          <div class="config-item-actions">
            <AppIcon
              class="iconfont action-icon"
              :title="$t('wcm.edit')"
              @click.stop="handleEditConfig(config)"
              name="icon-shuxie"
            />
            <el-popconfirm
              :title="$t('wcm.confirmDeleteConfig')"
              :confirm-button-text="$t('wcm.delete')"
              :cancel-button-text="$t('wcm.cancel')"
              @confirm="handleDeleteConfig(config.id)"
            >
              <template #reference>
                <AppIcon
                  class="iconfont action-icon"
                  :title="$t('wcm.delete')"
                  name="icon-delete"
                />
              </template>
            </el-popconfirm>
          </div>
        </div>
      </div>

      <div v-else class="no-data">
        <div class="no-data-icon">📦</div>
        <div class="no-data-text">{{ $t('wcm.noData') }}</div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.sidebar {
  display: flex;
  flex-direction: column;
  width: 100%;
  min-width: 0;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background: #fff;
  border-right: 1px solid #e8e8e8;
}

.search-container,
.section-title,
.widget-list,
.widget-tabs {
  flex-shrink: 0;
}

.search-container {
  padding: 16px;
  border-bottom: 1px solid #f0f0f0;
}

.search-box {
  position: relative;
  display: flex;
  align-items: center;
}

.search-input {
  width: 100%;
  height: 36px;
  padding: 8px 36px 8px 12px;
  font-size: 14px;
  border: 1px solid #d9d9d9;
  border-radius: 6px;
  outline: none;
  transition: all 0.3s;
}

.search-input:focus {
  border-color: #1890ff;
  box-shadow: 0 0 0 2px rgb(24 144 255 / 20%);
}

.search-icon {
  position: absolute;
  right: 12px;
  font-size: 14px;
  color: #bfbfbf;
  cursor: pointer;
}

.section-title {
  padding: 16px 16px 8px;
}

.section-title h3 {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: #262626;
}

.config-item {
  position: relative;
  max-width: 100%;
  min-width: 0;
  margin-bottom: 12px;
  overflow: hidden;
}

.widget-tabs {
  display: flex;
  gap: 8px;
  align-items: center;
  min-width: 0;
  padding: 4px 16px 12px;
  overflow: hidden;
}

.tabs-container {
  display: flex;
  flex: 1;
  gap: 8px;
  align-items: center;
  min-width: 0;
  overflow-x: auto;
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.tabs-container::-webkit-scrollbar {
  display: none;
}

.tab-item {
  flex-shrink: 0;
  font-size: 12px;
  font-weight: 500;
  color: #333;
  white-space: nowrap;
  cursor: pointer;
  transition: all 0.2s ease;
}

.tab-item.active {
  color: #1890ff;
}

.custom-plus-btn {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 16px;
  height: 16px;
  cursor: pointer;
  background-color: #1890ff;
  border-radius: 50%;
  transition: all 0.2s ease;
}

.plus-icon {
  font-size: 12px;
  font-weight: bold;
  line-height: 1;
  color: white;
}

.widget-list {
  display: flex;
  flex-wrap: nowrap;
  height: 60px;
  padding: 0;
  overflow: auto hidden;
}

.widget-item {
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  align-items: center;
  min-width: 54px;
  padding: 0;
  cursor: grab;
  user-select: none;
  background: transparent;
  border: none;
  transition: all 0.3s ease;
}

.widget-item:hover {
  transform: translateY(-2px);
}

.widget-item:active {
  cursor: grabbing;
  transform: translateY(0);
}

.widget-icon {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  margin-bottom: 4px;
  border-radius: 6px;
}

.icon-text {
  font-size: 14px;
  font-weight: bold;
  color: white;
}

.widget-label {
  font-size: 10px;
  font-weight: 400;
  line-height: 1.2;
  color: #666;
  text-align: center;
}

.dynamic-configs-section {
  flex: 1 1 0;
  min-height: 0;
  padding: 0 16px 12px;
  overflow-x: hidden;
  overflow-y: scroll;
  scrollbar-gutter: stable;
  scrollbar-width: thin;
  scrollbar-color: rgb(0 0 0 / 22%) transparent;
}

.dynamic-configs-section::-webkit-scrollbar {
  width: 6px;
}

.dynamic-configs-section::-webkit-scrollbar-thumb {
  background: rgb(0 0 0 / 18%);
  border: 2px solid transparent;
  border-radius: 999px;
  background-clip: padding-box;
}

.dynamic-configs-section::-webkit-scrollbar-thumb:hover {
  background: rgb(0 0 0 / 28%);
  background-clip: padding-box;
}

.dynamic-configs-section::-webkit-scrollbar-track {
  background: transparent;
}

.config-item-actions {
  position: absolute;
  top: 4px;
  right: 8px;
  z-index: 2;
  display: none;
  flex-direction: row;
  gap: 8px;
}

.config-item:hover .config-item-actions {
  display: flex;
}

.action-icon {
  font-size: 18px;
  font-weight: bold;
  color: #888;
  cursor: pointer;
  transition: color 0.2s;
}

.action-icon:first-child {
  color: #1890ff;
}

.action-icon:last-child {
  color: #ff4d4f;
}

.widget-item.disabled,
.config-item.disabled {
  pointer-events: none;
  cursor: not-allowed;
  opacity: 0.5;
}

.widget-item.disabled .widget-icon,
.config-item.disabled .config-item-actions {
  opacity: 0.3;
}

.no-data {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px 20px;
  color: #999;
  text-align: center;
}

.no-data-icon {
  margin-bottom: 12px;
  font-size: 48px;
  opacity: 0.6;
}

.no-data-text {
  font-size: 14px;
  color: #999;
}
</style>
