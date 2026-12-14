<template>
  <el-dialog
    v-model="visible"
    :title="title || $t('projectionMatrix.taskForm.executeTask')"
    width="700px"
    @close="cancelFn"
    :close-on-click-modal="false"
  >
    <SubmitForm
      ref="submitFormRef"
      :base-form="submitData"
      :columns="formColumns"
      :compliance="true"
      entry="task"
      advanced-grouping
    >
      <template #taskTag>
        <TagCascader v-model="tagNameValue" @change-path="handleTagPathChange" />
      </template>
    </SubmitForm>

    <template #footer>
      <ComplianceAiButton :controller="submitFormRef?.unifiedAi" />
      <el-button @click="cancelFn">{{ $t('projectionMatrix.taskForm.cancel') }}</el-button>
      <el-button type="primary" :loading="confirmLoading" @click="submitFn">
        {{ $t('projectionMatrix.taskForm.save') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue';

import { $t } from '@vben/locales';
import {
  FORM_TEMPLATE_PROP,
  applyFormTemplateToSubmitData,
  buildFormTemplateColumn,
  clearFormTemplateFromSubmitData,
  type FormTemplateItem,
} from '#/components/TaskForm/formTemplateHelper';
import {
  fetchDynamicFormDetail,
  fetchDynamicFormColumns,
  formatDynamicFormFieldValue,
  normalizeElInputNumberValue,
  type DynamicFormColumnCtx,
} from '#/components/TaskForm/taskFormDynamicColumns';
import { getApplicationManagementPageApi, postApplicationManagementTypeApi, postProjectionTaskSaveApi } from '#/api';
import SubmitForm from '#/components/SubmitForm/index.vue';
import TagCascader from '#/components/TagCascader/index.vue';
import ComplianceAiButton from '#/compliance/components/ComplianceAiButton.vue';
import { useDictStore, useProjectionMatrixStore } from '#/store';

import { columns as baseColumns } from './config.js';

const props = withDefaults(
  defineProps<{
    title?: string;
  }>(),
  {
    title: '',
  },
);

const visible = ref(false);
const submitFormRef = ref<any>(null);
const submitData = ref<Record<string, any>>({});
/** 固定列（任务名、应用、任务类型、标签） */
const columns = ref<any[]>([]);
/** 选中任务类型后接口返回的动态列 */
const otherColumns = ref<any[]>([]);
const formColumns = ref<any[]>([]);
const confirmLoading = ref(false);
const taskType = ref<Record<string, any[]>>({});
const appList = ref<any[]>([]);
const tagNameValue = ref<any>(undefined);
const formTemplateList = ref<FormTemplateItem[]>([]);

const projectionStore = useProjectionMatrixStore();
const dictStore = useDictStore();

const checkDeviceList = computed(() => projectionStore.checkDeviceList);

const dynamicCtx = computed(
  (): DynamicFormColumnCtx => ({
    dictInfo: dictStore.dictInfo as Record<string, any>,
    submitData,
    t: (key: string) => String($t(key as any)),
  }),
);

function rebuildFormColumns() {
  const merged = [...columns.value];
  const templateCol = buildFormTemplateColumn(
    formTemplateList.value,
    (key: string) => String($t(key as any)),
  );
  if (templateCol) {
    const tagIndex = merged.findIndex((item) => item.prop === 'tagId');
    if (tagIndex >= 0) {
      merged.splice(tagIndex + 1, 0, templateCol);
    } else {
      merged.push(templateCol);
    }
  }
  formColumns.value = [...merged, ...otherColumns.value];
}

function initFormData(type: string | number) {
  const sourceData = submitData.value || {};
  const next: Record<string, any> = {
    id: sourceData.id,
  };

  columns.value.forEach((el) => {
    if (![null, undefined, ''].includes(sourceData[el.prop])) {
      next[el.prop] = formatDynamicFormFieldValue(sourceData[el.prop], el.type);
    } else if (![null, undefined, ''].includes(el.defaultValue)) {
      next[el.prop] = formatDynamicFormFieldValue(el.defaultValue, el.type);
    }
  });

  otherColumns.value.forEach((el) => {
    if (type === 'init' && ![null, undefined, ''].includes(sourceData[el.prop])) {
      next[el.prop] = formatDynamicFormFieldValue(sourceData[el.prop], el.type);
    } else if (![null, undefined, ''].includes(el.defaultValue)) {
      next[el.prop] = formatDynamicFormFieldValue(el.defaultValue, el.type);
    }

    if (el.type === 'variableNumber' && el.prop) {
      const prop = el.prop;
      const keys = [`${prop}_mode`, `${prop}_min`, `${prop}_max`, `${prop}_initial`, `${prop}_step`];
      for (const key of keys) {
        if (!(key in sourceData)) continue;
        next[key] = key.endsWith('_mode')
          ? sourceData[key]
          : normalizeElInputNumberValue(sourceData[key]);
      }
    }
  });

  if (sourceData.tagId != null && sourceData.tagId !== '') {
    next.tagId = sourceData.tagId;
  }

  submitData.value = next;
}

function cancelFn() {
  visible.value = false;
  submitData.value = {};
  columns.value = [];
  otherColumns.value = [];
  formColumns.value = [];
  formTemplateList.value = [];
  tagNameValue.value = undefined;
  submitFormRef.value?.reset?.();
  confirmLoading.value = false;
}

async function open(params: Record<string, any> = {}) {
  try {

    if (!appList.value?.length) {
      const res: any = await getApplicationManagementPageApi({
        applicationStatus: 0,
        current: 1,
        size: 10000,
      });
      const payload = res?.data ?? res ?? {};
      appList.value = payload.records || [];
    }

    const tempColumns = [...baseColumns((...args: any[]) => $t(...args))];
    tempColumns.forEach((el: any) => {
      if (el.prop === 'appId') {
        el.options = appList.value;
        el.change = applicationTypeChange;
      } else if (el.prop === 'programId') {
        el.change = programChangeFn;
      }
    });
    columns.value = tempColumns;
    submitData.value = { ...params };
    tagNameValue.value = undefined;
    await applicationTypeChange('init');
    await nextTick();
    visible.value = true;
  } catch {
    visible.value = true;
  }
}

async function applicationTypeChange(val: any) {
  let options: any[] = [];
  const { appId } = submitData.value;
  if (appId) {
    const cache = taskType.value;
    if (!(cache[appId] && cache[appId].length)) {
      const res: any = await postApplicationManagementTypeApi({
        applicationStatus: 0,
        bizTypes: ['DAILY_TASK'],
        id: appId,
        systemConfig: 1,
      });
      options = res?.data ?? res ?? [];
      taskType.value = { ...cache, [appId]: options };
    } else {
      options = cache[appId] || [];
    }
  }
  columns.value.forEach((el: any) => {
    if (el.prop === 'programId') {
      el.options = options;
    }
  });
  if (val !== 'init') {
    delete submitData.value.programId;
  }
  await programChangeFn(val);
}

async function programChangeFn(type: unknown) {
  let dyn: any[] = [];
  const { programId } = submitData.value;
  formTemplateList.value = [];
  delete submitData.value[FORM_TEMPLATE_PROP];
  if (programId) {
    const detail = await fetchDynamicFormDetail(programId, dynamicCtx.value);
    dyn = detail.columns;
    formTemplateList.value = detail.formTemplate;
  }
  otherColumns.value = dyn;
  await initFormData(type as string | number);
  rebuildFormColumns();
  await nextTick();
  submitFormRef.value?.clearValidate?.();
}

async function submitFn() {
  confirmLoading.value = true;
  try {
    const valid = await submitFormRef.value?.validateFn?.();
    if (!valid) {
      confirmLoading.value = false;
      return;
    }
    const data = JSON.parse(JSON.stringify(submitData.value || {}));
    data.deviceIds = checkDeviceList.value
      .filter((el: any) => el.check || (el.deviceId != null && projectionStore.largeDeviceIds.has(el.deviceId)))
      .map((el: any) => el.deviceId);
    await postProjectionTaskSaveApi(data);
    visible.value = false;
    cancelFn();
    await projectionStore.getCacheQuery();
    setTimeout(() => {
      projectionStore.getCacheQuery();
    }, 3000);
  } catch {
    // 提交被拦截（如内容合规校验未通过）或网络错误，提示已由请求层统一处理
  } finally {
    confirmLoading.value = false;
  }
}

function handleTagPathChange(_pathArray: any[], selectedNode: any) {
  submitData.value.tagId = selectedNode?.id;
}

function applyFormTemplateById(templateId: unknown) {
  if (!templateId) {
    const next = { ...submitData.value };
    delete next[FORM_TEMPLATE_PROP];
    clearFormTemplateFromSubmitData(
      otherColumns.value,
      next,
      formatDynamicFormFieldValue,
    );
    submitData.value = next;
    nextTick(() => submitFormRef.value?.clearValidate?.());
    return;
  }
  const template = formTemplateList.value.find(
    (item) => String(item.id) === String(templateId),
  );
  if (!template) {
    return;
  }
  const next = { ...submitData.value, [FORM_TEMPLATE_PROP]: templateId };
  applyFormTemplateToSubmitData(
    template,
    otherColumns.value,
    next,
    formatDynamicFormFieldValue,
  );
  submitData.value = next;
  nextTick(() => submitFormRef.value?.clearValidate?.());
}

watch(
  () => submitData.value[FORM_TEMPLATE_PROP],
  (templateId) => {
    applyFormTemplateById(templateId);
  },
);

defineExpose({
  open,
});
</script>

<style lang="less" scoped>
:deep(.el-form-item__label) {
  min-width: 150px !important;
}
</style>
