<script setup lang="ts">
import type { Graph } from '@antv/x6';

import { computed, nextTick, onMounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { $t } from '@vben/locales';
import { Close } from '#/components/AppIcon/element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';

import { postWcmTemplateAddApi, putWcmTemplateUpdateApi } from '#/api';
import AppIcon from '#/components/AppIcon/index.vue';
import { HourList } from '#/dic-data/index';

import { isWorkflowParamValueEmpty } from '../workflowParamValidation';

const props = withDefaults(
  defineProps<{
    canRedo?: boolean;
    canUndo?: boolean;
    graph?: Graph | null;
    hasSelectedTask?: boolean;
    isExecuting?: boolean;
    showBackButton?: boolean;
    templateData?: Record<string, any> | null;
    validateBeforeSave?: () => Promise<boolean>;
  }>(),
  {
    canRedo: false,
    canUndo: false,
    graph: null,
    hasSelectedTask: false,
    isExecuting: false,
    showBackButton: false,
    templateData: null,
    validateBeforeSave: undefined,
  },
);

const emit = defineEmits<{
  (e: 'backToPreviousCanvas'): void;
  (e: 'cancelTask'): void;
  (e: 'executeTemplate'): void;
  (e: 'refreshTaskList'): void;
  (e: 'refreshTemplateDetail'): void;
}>();

const route = useRoute();
const router = useRouter();

const submitForm = ref({
  templateName: '',
  triggerTime: undefined as number | undefined,
});
const saving = ref(false);
const originalDataString = ref('');
const errorMessage = ref('');

const templateId = computed(() => route.params.id as string | undefined);

const truncatedErrorMessage = computed(() => {
  if (!errorMessage.value) return '';
  const maxLength = 50;
  if (errorMessage.value.length <= maxLength) return errorMessage.value;
  return `${errorMessage.value.substring(0, maxLength)}...`;
});

function cleanGraphData(graphData: any) {
  if (!graphData?.cells) return graphData;
  const cleanedData = JSON.parse(JSON.stringify(graphData));
  cleanedData.cells = cleanedData.cells.map((cell: any) => {
    const cleanedCell = { ...cell };
    if (cleanedCell.data) {
      const {
        execNowDetail,
        isExecuting: _ie,
        hasSelectedTask: _hs,
        ...rest
      } = cleanedCell.data;
      cleanedCell.data = rest;
    }
    delete cleanedCell.__offsetX;
    delete cleanedCell.__offsetY;
    return cleanedCell;
  });
  return cleanedData;
}

function backupOriginalData() {
  const graphData = props.graph ? props.graph.toJSON() : null;
  const dataToBackup = {
    templateName: submitForm.value.templateName,
    triggerTime: submitForm.value.triggerTime,
    graphData: cleanGraphData(graphData),
  };
  originalDataString.value = JSON.stringify(dataToBackup);
}

function getCurrentDataString() {
  const graphData = props.graph ? props.graph.toJSON() : null;
  return JSON.stringify({
    templateName: submitForm.value.templateName,
    triggerTime: submitForm.value.triggerTime,
    graphData: cleanGraphData(graphData),
  });
}

function isDataModified() {
  return getCurrentDataString() !== originalDataString.value;
}

function updateFormData(templateData: Record<string, any>) {
  if (!templateData) return;
  submitForm.value = {
    templateName: templateData.templateName || '',
    triggerTime: templateData.triggerTime || undefined,
  };
  nextTick(() => backupOriginalData());
}

function showError(msg: string) {
  errorMessage.value = msg;
}

function clearError() {
  errorMessage.value = '';
}

function handleUndo() {
  if (
    !props.canUndo ||
    props.isExecuting ||
    props.hasSelectedTask ||
    !props.graph
  )
    return;
  props.graph.undo();
}

function handleRedo() {
  if (
    !props.canRedo ||
    props.isExecuting ||
    props.hasSelectedTask ||
    !props.graph
  )
    return;
  props.graph.redo();
}

function validateRequiredFields() {
  if (!props.graph) return [];
  const missingFields: Array<{ fieldName: string; nodeName: string }> = [];
  props.graph.getNodes().forEach((node) => {
    const nodeData = node.getData() || {};
    const nodeName =
      nodeData.componentName || nodeData.name || $t('wcm.unknownComponent');
    if (nodeData.workflowRequest && Array.isArray(nodeData.workflowRequest)) {
      nodeData.workflowRequest.forEach((param: Record<string, any>) => {
        if (!param.required) return;
        if (isWorkflowParamValueEmpty(param)) {
          missingFields.push({
            nodeName,
            fieldName:
              param.displayName || param.paramName || $t('wcm.unknownField'),
          });
        }
      });
    }
  });
  return missingFields;
}

function validateConnections() {
  if (!props.graph) return [];
  const errors: string[] = [];
  const graphData = props.graph.toJSON();
  const cells = graphData.cells || [];
  const nodes = cells.filter((cell: any) => cell.shape !== 'edge');
  const edges = cells.filter((cell: any) => cell.shape === 'edge');
  const startNodeText = $t('wcm.startNode');
  const endNodeText = $t('wcm.endNode');

  nodes.forEach((node: any) => {
    const nodeData = node.data || {};
    const nodeName =
      nodeData.componentName ||
      nodeData.name ||
      node.attrs?.label?.text ||
      $t('wcm.unknownComponent');
    if (
      node.attrs?.label?.text === startNodeText ||
      node.attrs?.label?.text === endNodeText
    ) {
      return;
    }
    if (node.ports?.items && Array.isArray(node.ports.items)) {
      node.ports.items.forEach((port: any) => {
        if (port.group === 'widget') return;
        const hasConnection = edges.some(
          (edge: any) =>
            (edge.source?.cell === node.id && edge.source?.port === port.id) ||
            (edge.target?.cell === node.id && edge.target?.port === port.id),
        );
        if (!hasConnection) {
          const portType =
            port.group === 'left' ? $t('wcm.inputPort') : $t('wcm.outputPort');
          errors.push($t('wcm.portNotConnected', { nodeName, portType }));
        }
      });
    }
  });
  return errors;
}

async function play() {
  if (props.isExecuting || props.hasSelectedTask) return;
  if (isDataModified()) {
    ElMessage.error($t('wcm.canvasModifiedPleaseSave'));
    return;
  }
  if (props.validateBeforeSave) {
    const isValid = await props.validateBeforeSave();
    if (!isValid) return;
  } else {
    if (validateConnections().length > 0) {
      ElMessage.error($t('wcm.unconnectedPorts'));
      return;
    }
    if (validateRequiredFields().length > 0) {
      ElMessage.error($t('wcm.requiredFieldsNotFilled'));
      return;
    }
  }
  emit('executeTemplate');
}

function handleBack() {
  if (props.isExecuting || !props.hasSelectedTask) return;
  emit('backToPreviousCanvas');
}

function saveToSvg() {
  if (props.graph) {
    props.graph.exportSVG('chart.svg');
  } else {
    ElMessage.error($t('wcm.canvasNotInitialized'));
  }
}

function zoomIn() {
  props.graph?.zoom(0.2);
}

function zoomOut() {
  props.graph?.zoom(-0.2);
}

async function save() {
  if (props.hasSelectedTask || props.isExecuting) return;
  if (!submitForm.value.templateName) {
    ElMessage.warning($t('wcm.pleaseEnterTemplateName'));
    return;
  }
  if (!submitForm.value.triggerTime) {
    ElMessage.warning($t('wcm.pleaseSelectExecutionTime'));
    return;
  }
  if (!isDataModified()) {
    ElMessage.warning($t('wcm.noChangesToSave'));
    return;
  }
  if (!props.graph) return;

  const graphData = props.graph.toJSON();
  const assembles = graphData.cells || [];
  const startNodeText = $t('wcm.startNode');
  const endNodeText = $t('wcm.endNode');
  const hasOnlyStartEnd =
    assembles.length === 2 &&
    assembles.every(
      (cell: any) =>
        cell.shape === 'rect' &&
        (cell.attrs?.label?.text === startNodeText ||
          cell.attrs?.label?.text === endNodeText),
    );
  if (hasOnlyStartEnd) {
    ElMessage.error($t('wcm.pleaseAddComponent'));
    return;
  }

  if (props.validateBeforeSave) {
    const isValid = await props.validateBeforeSave();
    if (!isValid) return;
  }

  if (saving.value) return;
  try {
    saving.value = true;
    const json = props.graph.toJSON();
    const filteredCells = json.cells.map((cell: any) => {
      if (cell.data?.execNowDetail) {
        const { execNowDetail, ...dataWithout } = cell.data;
        return { ...cell, data: dataWithout };
      }
      return cell;
    });
    const templateData: Record<string, any> = {
      templateName: submitForm.value.templateName,
      triggerTime: submitForm.value.triggerTime,
      assembles: filteredCells,
    };
    let result: any;
    if (templateId.value) {
      templateData.templateLibraryId = templateId.value;
      result = await putWcmTemplateUpdateApi(templateData);
    } else {
      result = await postWcmTemplateAddApi(templateData);
    }
    ElMessage.success(
      templateId.value
        ? $t('wcm.templateUpdateSuccess')
        : $t('wcm.templateSaveSuccess'),
    );
    backupOriginalData();
    if (!templateId.value && result.data?.id) {
      router.replace({
        name: 'WCMTemplateDetail',
        params: { id: String(result.data.id) },
        query: route.query,
      });
    }
    emit('refreshTaskList');
    if (templateId.value) emit('refreshTemplateDetail');
  } finally {
    saving.value = false;
  }
}

function cancelTask() {
  if (!props.isExecuting) return;
  if (!templateId.value) {
    ElMessage.warning($t('wcm.templateIdNotExists'));
    return;
  }
  ElMessageBox.confirm(
    $t('wcm.cancelTaskWillStop'),
    $t('wcm.confirmCancelTask'),
    {
      cancelButtonText: $t('wcm.cancel'),
      confirmButtonText: $t('wcm.confirm'),
      type: 'warning',
    },
  ).then(() => emit('cancelTask'));
}

function logout() {
  router.push({ path: '/WCM/template' });
}

onMounted(() => {
  nextTick(() => {
    setTimeout(() => {
      if (props.graph?.getNodes) backupOriginalData();
      else setTimeout(() => backupOriginalData(), 500);
    }, 300);
  });
});

watch(
  () => props.templateData,
  (newVal) => {
    if (!newVal) return;
    nextTick(() => {
      setTimeout(() => {
        if (props.graph?.getNodes) backupOriginalData();
        else setTimeout(() => backupOriginalData(), 500);
      }, 300);
    });
  },
  { deep: true, immediate: true },
);

defineExpose({
  backupOriginalData,
  getCurrentDataString,
  isDataModified,
  showError,
  updateFormData,
  validateConnections,
  validateRequiredFields,
});
</script>

<template>
  <div class="header">
    <div class="header-left">
      <el-input
        v-model="submitForm.templateName"
        :placeholder="$t('wcm.pleaseEnterTemplateName')"
        clearable
        maxlength="30"
      />
      <el-select
        v-model="submitForm.triggerTime"
        class="ml_24"
        :placeholder="$t('wcm.pleaseSelectExecutionTime')"
        clearable
      >
        <el-option
          v-for="item in HourList"
          :key="item.value"
          :label="item.label"
          :value="item.value"
        />
      </el-select>
    </div>
    <div v-if="errorMessage" class="error-message">
      <el-tooltip :content="errorMessage" placement="top">
        <div class="error-alert-wrapper">
          <el-alert
            :title="truncatedErrorMessage"
            type="error"
            show-icon
            :closable="false"
          />
          <button
            class="error-close-btn"
            type="button"
            @click.stop="clearError"
          >
            <el-icon><Close /></el-icon>
          </button>
        </div>
      </el-tooltip>
    </div>
    <div class="header-right">
      <el-tooltip :content="$t('wcm.startRunning')">
        <span
          class="iconfont header-iconfont"
          :class="{ disabled: isExecuting || hasSelectedTask }"
          :style="{
            cursor: isExecuting || hasSelectedTask ? 'not-allowed' : 'pointer',
            fontSize: '19px',
            marginRight: '-4px',
            marginTop: '2px',
          }"
          @click="play"
        >
          <span v-if="isExecuting" class="executing-icon" />
          <AppIcon v-else name="icon-yunhang" />
        </span>
      </el-tooltip>
      <el-tooltip :content="$t('wcm.cancelTask')">
        <AppIcon
          class="iconfont header-iconfont"
          :class="{ disabled: !isExecuting }"
          :style="{ cursor: !isExecuting ? 'not-allowed' : 'pointer' }"
          @click="cancelTask"
          name="icon-guanjioff"
        />
      </el-tooltip>
      <el-tooltip v-if="showBackButton" :content="$t('wcm.back')">
        <AppIcon
          class="iconfont header-iconfont"
          :class="{ disabled: isExecuting || !hasSelectedTask }"
          style="font-size: 20px"
          @click="handleBack"
          name="icon-fanhui1"
        />
      </el-tooltip>
      <el-tooltip :content="$t('wcm.zoomIn')">
        <AppIcon
          class="iconfont header-iconfont"
          @click="zoomIn"
          name="icon-fangda"
        />
      </el-tooltip>
      <el-tooltip :content="$t('wcm.zoomOut')">
        <AppIcon
          class="iconfont header-iconfont"
          @click="zoomOut"
          name="icon-suoxiao"
        />
      </el-tooltip>
      <el-tooltip :content="$t('wcm.undo')">
        <AppIcon
          class="iconfont header-iconfont"
          :class="{ disabled: !canUndo || isExecuting || hasSelectedTask }"
          @click="handleUndo"
          name="icon-chexiao_o"
        />
      </el-tooltip>
      <el-tooltip :content="$t('wcm.redo')">
        <AppIcon
          class="iconfont header-iconfont"
          :class="{ disabled: !canRedo || isExecuting || hasSelectedTask }"
          @click="handleRedo"
          name="icon-quxiaochexiao"
        />
      </el-tooltip>
      <el-tooltip :content="$t('wcm.exportSvg')">
        <AppIcon
          class="iconfont header-iconfont"
          @click="saveToSvg"
          name="icon-daochu"
        />
      </el-tooltip>
      <el-tooltip
        :content="
          templateId ? $t('wcm.updateTemplate') : $t('wcm.saveTemplate')
        "
      >
        <AppIcon
          class="iconfont header-iconfont"
          :class="{ disabled: isExecuting || hasSelectedTask }"
          style="font-size: 15px"
          @click="save"
          name="icon-save"
        />
      </el-tooltip>
      <el-tooltip :content="$t('wcm.exit')">
        <AppIcon
          class="iconfont header-iconfont"
          @click="logout"
          name="icon-tuichu"
        />
      </el-tooltip>
    </div>
  </div>
</template>

<style scoped>
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  padding: 0 21px;
  margin-bottom: 10px;
  background: transparent;
  box-sizing: border-box;
}

.header-left,
.header-right {
  display: flex;
  align-items: center;
}

.header-left :deep(.el-input) {
  width: 240px;
  flex-shrink: 0;
}

.header-left :deep(.el-select) {
  width: 160px;
  flex-shrink: 0;
}

.ml_24 {
  margin-left: 24px;
}

.header-iconfont {
  margin-left: 20px;
  color: #595959;
  cursor: pointer;
}

.header-iconfont:hover {
  color: #1890ff;
}

.header-iconfont.disabled {
  color: #d9d9d9;
  cursor: not-allowed;
}

.header-iconfont.disabled:hover {
  color: #d9d9d9;
}

.executing-icon {
  display: inline-block;
  width: 14px;
  height: 14px;
  border: 2px solid #e8e8e8;
  border-top: 2px solid #1890ff;
  border-radius: 50%;
  animation: spin 1s linear infinite;
}

@keyframes spin {
  0% {
    transform: rotate(0deg);
  }

  100% {
    transform: rotate(360deg);
  }
}

.error-message {
  width: 360px;
  flex-shrink: 0;
  margin: 0 12px;
}

.error-alert-wrapper {
  position: relative;
}

.error-alert-wrapper :deep(.el-alert) {
  padding-right: 34px;
  border-radius: 6px;
}

.error-alert-wrapper :deep(.el-alert__title) {
  font-size: 12px;
  line-height: 18px;
}

.error-close-btn {
  position: absolute;
  top: 6px;
  right: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 16px;
  height: 16px;
  padding: 0;
  color: #f56c6c;
  cursor: pointer;
  background: transparent;
  border: none;
}

.error-close-btn:hover {
  color: #f78989;
}
</style>
