<script setup lang="ts">
import type { Graph as X6Graph } from '@antv/x6';

import { computed, nextTick, ref } from 'vue';

import { ZoomIn, ZoomOut } from '#/components/AppIcon/element-plus';
import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import {
  getWcmTemplateDetailApi,
  getWcmTextLibraryDetailApi,
  postWcmTemplatePageApi,
} from '#/api';
import CreateFlowCanvas from '#/views/WCM/template/flow/createFlow.vue';

import '#/views/WCM/template/flow/flow-dark-theme.css';

export type AigcSavePayload = {
  aigcId: null | number | string;
  batchKeys?: string[];
  componentParam: unknown[];
};

const props = withDefaults(
  defineProps<{
    record?: Record<string, any>;
    saveAigc?: (payload: AigcSavePayload) => Promise<void>;
    selectedKeys?: string[];
  }>(),
  {
    record: () => ({}),
    saveAigc: undefined,
    selectedKeys: () => [],
  },
);

const emit = defineEmits<{
  refreshList: [];
  updateCell: [payload: Record<string, any>];
  updateCellAll: [list: Array<Record<string, any>>];
}>();

/** 与旧项目一致：componentParam 存 cells 数组；兼容 { assembles } / { cells } */
function resolveAssembles(componentParam: unknown): unknown[] {
  if (!componentParam) return [];
  if (Array.isArray(componentParam)) return componentParam;
  if (typeof componentParam === 'object') {
    const record = componentParam as Record<string, unknown>;
    if (Array.isArray(record.assembles)) return record.assembles;
    if (Array.isArray(record.cells)) return record.cells;
  }
  return [];
}

const visible = ref(false);
const confirmLoading = ref(false);
const aigcId = ref<number | string | undefined>();
const options = ref<Array<Record<string, any>>>([]);
const templateLoading = ref(false);
const templateCurrentPage = ref(1);
const templatePageSize = ref(10);
const templateTotal = ref(0);
const hasMoreData = ref(true);
const templateData = ref<Record<string, any> | null>(null);
const defaultAigcId = ref<number | string | undefined>();
const zoomLevel = ref(50);

const createFlowCanvasRef = ref<InstanceType<typeof CreateFlowCanvas>>();

const modalTitle = computed(() => {
  const name = templateData.value?.templateName;
  return name
    ? $t('textLibrary.aigcTitleWithName', { name })
    : $t('textLibrary.aigc');
});

const externalTemplateData = computed(() => {
  if (!templateData.value?.assembles?.length) {
    return null;
  }
  return {
    ...templateData.value,
    currentRowId: props.record?.id,
  };
});

function getGraph(): null | X6Graph {
  const exposed = createFlowCanvasRef.value?.graph as
    | null
    | undefined
    | X6Graph
    | { value: null | X6Graph };
  if (!exposed) return null;
  if (typeof exposed === 'object' && 'value' in exposed) {
    return exposed.value ?? null;
  }
  return exposed as X6Graph;
}

async function loadTemplateList(append = false) {
  templateLoading.value = true;
  try {
    const response: any = await postWcmTemplatePageApi({
      current: templateCurrentPage.value,
      size: templatePageSize.value,
      templateStatus: 1,
    });
    const payload = response?.data ?? response;
    const records = payload?.records || [];
    templateTotal.value = payload?.total || 0;
    options.value = append ? [...options.value, ...records] : records;
    hasMoreData.value = options.value.length < templateTotal.value;
  } catch {
    if (!append) {
      options.value = [];
      templateTotal.value = 0;
      hasMoreData.value = false;
    }
  } finally {
    templateLoading.value = false;
  }
}

async function loadTemplateDetail(templateId: number | string) {
  try {
    const response: any = await getWcmTemplateDetailApi(templateId);
    const detail = response?.data ?? response;
    const row = options.value.find((el) => el.id == templateId);
    templateData.value = {
      templateName: detail?.templateName || row?.templateName,
      assembles: detail?.assembles || [],
    };
    zoomLevel.value = 50;
    await nextTick();
    applyZoom();
  } catch {
    templateData.value = null;
  }
}

async function loadTextLibraryDetail(id: number | string) {
  try {
    const response: any = await getWcmTextLibraryDetailApi(id);
    const detail = response?.data ?? response;
    defaultAigcId.value = detail?.aigcId;
    if (detail?.aigcId) {
      aigcId.value = detail.aigcId;
    }
    const assembles = resolveAssembles(detail?.componentParam);
    templateData.value = {
      templateName: detail?.aigcName,
      assembles,
    };
    await nextTick();
    applyZoom();
  } catch {
    templateData.value = null;
  }
}

function resetState() {
  aigcId.value = undefined;
  templateData.value = null;
  templateCurrentPage.value = 1;
  templateTotal.value = 0;
  hasMoreData.value = true;
  options.value = [];
  defaultAigcId.value = undefined;
  zoomLevel.value = 50;
}

async function open() {
  resetState();
  visible.value = true;
  await loadTemplateList();
  if (props.record?.id) {
    await loadTextLibraryDetail(props.record.id);
  }
}

function cancelFn() {
  visible.value = false;
  confirmLoading.value = false;
  resetState();
}

async function selectChange(val: number | string | undefined) {
  if (val) {
    await loadTemplateDetail(val);
  } else {
    templateData.value = null;
  }
}

function zoomIn() {
  if (zoomLevel.value < 200) {
    zoomLevel.value += 25;
    applyZoom();
  }
}

function zoomOut() {
  if (zoomLevel.value > 25) {
    zoomLevel.value -= 25;
    applyZoom();
  }
}

function resetZoom() {
  zoomLevel.value = 50;
  applyZoom();
}

function applyZoom() {
  nextTick(() => {
    const graph = getGraph();
    if (graph) {
      graph.zoomTo(zoomLevel.value / 100);
    }
  });
}

async function flushActiveEditor() {
  if (
    typeof document !== 'undefined' &&
    document.activeElement instanceof HTMLElement
  ) {
    document.activeElement.blur();
  }
  await nextTick();
}

async function submitFn() {
  if (!props.saveAigc) {
    ElMessage.error($t('textLibrary.saveFailed'));
    return;
  }
  try {
    confirmLoading.value = true;
    await flushActiveEditor();

    const graph = getGraph();
    const cells = graph?.toJSON()?.cells || [];
    const resolvedAigcId = aigcId.value ?? defaultAigcId.value ?? null;
    const batchKeys =
      (props.selectedKeys?.length || 0) > 1 ? props.selectedKeys : undefined;

    await props.saveAigc({
      aigcId: resolvedAigcId,
      componentParam: cells,
      batchKeys,
    });

    visible.value = false;
    resetState();
  } catch {
    ElMessage.error($t('textLibrary.saveFailed'));
  } finally {
    confirmLoading.value = false;
  }
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="modalTitle"
    width="1000px"
    :close-on-click-modal="false"
    destroy-on-close
    class="text-library-aigc-dialog"
    @close="cancelFn"
  >
    <div class="content">
      <el-select
        v-model="aigcId"
        filterable
        clearable
        :loading="templateLoading"
        :placeholder="$t('textLibrary.selectTemplatePlaceholder')"
        style="width: 100%"
        @change="selectChange"
      >
        <el-option
          v-for="op in options"
          :key="op.id"
          :label="op.templateName"
          :value="op.id"
        />
      </el-select>

      <div v-if="templateData?.assembles?.length" class="template-config-area">
        <div class="flow-container aigc-flow-container">
          <div class="zoom-controls">
            <el-button-group size="small">
              <el-button :title="$t('textLibrary.zoomOut')" @click="zoomOut">
                <el-icon><ZoomOut /></el-icon>
              </el-button>
              <el-button
                :title="$t('textLibrary.zoomReset')"
                @click="resetZoom"
              >
                {{ zoomLevel }}%
              </el-button>
              <el-button :title="$t('textLibrary.zoomIn')" @click="zoomIn">
                <el-icon><ZoomIn /></el-icon>
              </el-button>
            </el-button-group>
          </div>

          <CreateFlowCanvas
            ref="createFlowCanvasRef"
            :show-options="false"
            :external-template-data="externalTemplateData"
            :external-component-id="record?.id"
            :zoom-level="zoomLevel"
          />
        </div>
      </div>
      <div v-else class="no-data-wrapper">
        <el-empty :description="$t('textLibrary.noTemplateDataDesc')" />
      </div>
    </div>
    <template #footer>
      <el-button @click="cancelFn">{{ $t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="confirmLoading" @click="submitFn">
        {{ $t('common.confirm') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped lang="less">
.content {
  padding-bottom: 12px;
}

.template-config-area {
  margin-top: 20px;
  width: 100%;
  overflow: hidden;
}

.flow-container.aigc-flow-container {
  position: relative;
  width: 100%;
  min-height: 500px;
  overflow: hidden;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  background: #fafafa;
  box-shadow: inset 0 0 0 1px rgb(0 0 0 / 4%);

  .zoom-controls {
    position: absolute;
    top: 12px;
    right: 12px;
    z-index: 1000;
    padding: 2px;
    border-radius: 8px;
    background: rgb(255 255 255 / 94%);
    border: 1px solid rgb(0 0 0 / 8%);
    box-shadow: 0 4px 12px rgb(0 0 0 / 12%);
  }

  :deep(.flow-container) {
    width: 100% !important;
    height: auto !important;
    min-height: 500px !important;
    overflow: hidden !important;
  }

  :deep(.main-layout) {
    width: 100% !important;
    height: auto !important;
    min-height: 500px !important;
    overflow: hidden !important;
  }

  :deep(.center-canvas),
  :deep(#graph-container) {
    width: 100% !important;
    height: 500px !important;
    min-height: 500px !important;
    max-height: 500px !important;
    overflow: hidden !important;
  }

  :deep(.x6-graph),
  :deep(.x6-graph-grid),
  :deep(.x6-graph-svg),
  :deep(.x6-graph-svg > svg) {
    width: 100% !important;
    max-width: 100% !important;
    overflow: hidden !important;
  }
}

.no-data-wrapper {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 400px;
  margin-top: 20px;
  border-radius: 10px;
  background: var(--el-fill-color-lighter);
  border: 1px dashed var(--el-border-color);
}
</style>
