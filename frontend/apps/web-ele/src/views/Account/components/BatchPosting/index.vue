<script setup lang="ts">
import type { UploadRequestOptions } from 'element-plus';

import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import {
  Delete,
  QuestionFilled,
  Rank,
  Upload,
  View,
} from '#/components/AppIcon/element-plus';
import Sortable from 'sortablejs';
import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';
import { ElMessage, ElMessageBox } from 'element-plus';

import {
  getDynamicFormDetailApi,
  postApplicationManagementTypeApi,
  postSystemScheduleSaveBatchApi,
} from '#/api';
import AIGCFile from '#/components/AIGC/file/index.vue';
import AIGCText from '#/components/AIGC/text/index.vue';
import { socialClient } from '#/api/request';
import AppIcon from '#/components/AppIcon/index.vue';
import Slider from '#/components/Slider/index.vue';
import SubmitForm from '#/components/SubmitForm/index.vue';
import TagCascader from '#/components/TagCascader/index.vue';
import Textarea from '#/components/Textarea/index.vue';
import ComplianceAiButton from '#/compliance/components/ComplianceAiButton.vue';
import { formatDynamicFormColumns } from '#/components/TaskForm/taskFormDynamicColumns';
import { useDictStore } from '#/store';
import { useFullCalendarStore } from '#/store/fullCalendar';
import { LOCAL_TIMEZONE } from '#/store/modules/Timezone';
import { formatProcessUrl } from '#/utils/asset-url';
import { openViewFilePage } from '#/utils/view-file';
import { formatTimeDivision } from '#/views/Task/component/Fullcalendar/calendarHelpers';

import {
  getDefaultBatchScheduleStartDate,
  isBatchScheduleDateDisabled,
  resolveBatchScheduleCurrentDate,
} from '../batchScheduleDate';

const props = defineProps<{
  accountId?: number | string;
  active?: boolean;
  appId?: number | string;
  appName?: string;
}>();
const emit = defineEmits<{
  (event: 'submitted'): void;
}>();
dayjs.extend(utc);
dayjs.extend(timezone);

const dictStore = useDictStore();
const fullCalendarStore = useFullCalendarStore();
const currentDate = ref('');

function updateCurrentDate() {
  const tz = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
  currentDate.value = resolveBatchScheduleCurrentDate(tz);
  syncStartDateIfInvalid();
}

function disabledDate(date: Date) {
  return isBatchScheduleDateDisabled(
    date,
    fullCalendarStore.timeZone.value || LOCAL_TIMEZONE,
  );
}

function syncStartDateIfInvalid() {
  const tz = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
  const startDate = submitData.value.startDate;
  if (!startDate) return;
  const picked = dayjs(startDate, 'YYYY-MM-DD').toDate();
  if (isBatchScheduleDateDisabled(picked, tz)) {
    submitData.value.startDate = getDefaultBatchScheduleStartDate(tz);
  }
}

function datePickerChange() {
  submitFormRef.value?.validateField?.('startDate');
}

const submitFormRef = ref<InstanceType<typeof SubmitForm>>();
const formColumns = ref<Record<string, any>[]>([]);
const dynamicColumns = ref<Record<string, any>[]>([]);
const textFieldMeta = ref<null | Record<string, any>>(null);
const materialFieldMeta = ref<null | Record<string, any>>(null);
const postingList = ref<Record<string, any>[]>([]);
const confirmLoading = ref(false);
const tagNameValue = ref<number | string | undefined>();
const aigcTextRef = ref<InstanceType<typeof AIGCText>>();
const aigcFileRef = ref<InstanceType<typeof AIGCFile>>();
const sliderRef = ref<InstanceType<typeof Slider>>();
const materialListRef = ref<HTMLElement>();
let materialSortable: null | Sortable = null;

const submitData = ref<Record<string, any>>({
  conflict: true,
  intervalTime: 45,
  offsetTime: 10,
  postOrderEnum: 'RANDOM',
  publishCount: 1,
  putCount: 1,
  scheduleType: 'SINGLE',
  startDate: '',
  windowTime: [0, 1440],
  file: [],
  text: '',
});

const postOrderOptions = computed(() => dictStore.getDictOptions('POST_ORDER'));

const textLineCount = computed(() => {
  const text = submitData.value.text;
  if (typeof text !== 'string') return 0;
  return text.split('\n').filter((line) => line.trim().length > 0).length;
});

const publishCountMax = computed(() =>
  textLineCount.value > 0 ? textLineCount.value : 999,
);

const intervalTimeMax = computed(() => {
  const [start = 0, end = 1440] = submitData.value.windowTime || [];
  const publishCount = Number(submitData.value.publishCount || 1);
  if (!publishCount || publishCount < 1) return 1;
  const max = Math.floor((end - start) / publishCount);
  return max > 0 ? max : 1;
});

function t(key: string, fallback: string) {
  const value = $t(key as never) as string;
  return value && value !== key ? value : fallback;
}

function getBaseColumns(): Array<Record<string, any>> {
  return [
    {
      type: 'select',
      label: t('account.batchPosting.repeatType', '重复类型'),
      prop: 'scheduleType',
      options: dictStore.getDictOptions('SCHEDULE_TYPE'),
      disabled: true,
      labelKey: 'content',
      valueKey: 'name',
    },
    {
      type: 'customInput',
      label: t('account.batchPosting.tag', '标签'),
      prop: 'tagId',
      slot: 'taskTag',
      placeholder: t('account.batchPosting.tagPlaceholder', '请选择标签'),
      rules: [],
    },
    {
      type: 'input',
      label: t('account.batchPosting.selectApp', '选择应用'),
      prop: 'appName',
      disabled: true,
    },
    {
      type: 'select',
      label: t('account.batchPosting.selectTask', '选择任务'),
      prop: 'programId',
      allowClear: false,
      change: (value: number | string) => {
        submitData.value.programId = value;
        programChange(value);
      },
      options: postingList.value,
      labelKey: 'applicationType',
      valueKey: 'id',
    },
    {
      type: 'customAll',
      label: t('account.batchPosting.distributionPolicy', '分发策略'),
      prop: 'distributionPolicy',
      slot: 'distributionPolicy',
    },
    {
      type: 'customInput',
      label: t('account.batchPosting.publishDate', '发布日期'),
      prop: 'startDate',
      slot: 'startDate',
      rules: [
        {
          required: true,
          message: t(
            'account.batchPosting.publishDatePlaceholder',
            '请选择发布日期',
          ),
        },
      ],
    },
    {
      type: 'customInput',
      label: t('account.batchPosting.publishWindow', '发布窗口'),
      prop: 'windowTime',
      slot: 'windowTime',
    },
    {
      type: 'customAll',
      label: t('account.batchPosting.releasePolicy', '发布策略'),
      prop: 'releasePolicy',
      slot: 'releasePolicy',
    },
  ];
}

function syncColumns() {
  formColumns.value = getBaseColumns();
}

function resetFormDefaults() {
  const tz = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
  submitData.value = {
    appId: props.appId,
    appName: props.appName || '',
    conflict: true,
    intervalTime: 45,
    offsetTime: 10,
    postOrderEnum: 'RANDOM',
    publishCount: 1,
    putCount: 1,
    scheduleType: 'SINGLE',
    startDate: getDefaultBatchScheduleStartDate(tz),
    windowTime: [0, 1440],
    file: [],
    text: '',
    tagId: undefined,
    programId: undefined,
  };
  tagNameValue.value = undefined;
}

function splitHttpUrl(rawUrl?: string) {
  if (!rawUrl) return { params: {}, path: '' };
  const [path, query] = rawUrl.split('?');
  const params: Record<string, any> = {};
  if (query) {
    query.split('&').forEach((pair) => {
      const [key, value] = pair.split('=');
      if (!key) return;
      params[key] = value ? decodeURIComponent(value) : '';
    });
  }
  return { params, path: path || '' };
}

function getMaterialFileList() {
  return submitData.value.file;
}

function getMaterialUrl(item: Record<string, any>) {
  if (!item.url) return '';
  return item.url;
}

function getMaterialName(item: Record<string, any>) {
  if (!item.name) return '';
  return item.name;
}

function getFileExtByUrl(rawUrl: string) {
  if (!rawUrl || !rawUrl.includes('.')) return '';
  const ext = rawUrl.split('.').pop();
  if (!ext) return '';
  const extParts = ext.toLowerCase().split('?');
  if (!extParts.length) return '';
  const firstPart = extParts[0];
  if (!firstPart) return '';
  return firstPart;
}

function isVideoFile(item: Record<string, any>) {
  const videoTypes = ['mp4', 'mov', 'avi', 'wmv', 'flv', 'webm', 'mkv'];
  const ext = getFileExtByUrl(getMaterialUrl(item));
  return videoTypes.includes(ext);
}

function isImageFile(item: Record<string, any>) {
  const imageTypes = ['jpg', 'jpeg', 'png', 'bmp', 'gif', 'webp'];
  const ext = getFileExtByUrl(getMaterialUrl(item));
  return imageTypes.includes(ext);
}

function getVideoType(url: string) {
  return getFileExtByUrl(url);
}

function getMaterialIndex(index: number | string) {
  if (typeof index === 'string') {
    return parseInt(index, 10) + 1;
  }
  return index + 1;
}

function resolveUploadPayload(response: any, fileName: string) {
  const data = response?.data ?? response ?? {};
  if (Array.isArray(data)) return data;
  if (data && typeof data === 'object') {
    const finalName = data.fileName ? data.fileName : fileName;
    return [
      {
        ...data,
        fileName: finalName,
        name: finalName,
        url: data.fileUrl,
      },
    ];
  }
  return [];
}

function applyDynamicDefaults(columns: Record<string, any>[]) {
  columns.forEach((column) => {
    const prop = column?.prop;
    if (!prop) return;
    const defaultValue = column?.defaultValue;
    const currentValue = submitData.value[prop];
    if (
      defaultValue !== undefined &&
      defaultValue !== null &&
      defaultValue !== '' &&
      (currentValue === undefined ||
        currentValue === null ||
        currentValue === '')
    ) {
      submitData.value[prop] = defaultValue;
    }
  });
}

function applySelectAiDefault(columns: Record<string, any>[]) {
  const selectAiColumn = columns.find(
    (column) =>
      ['isSelectAi', 'isSelectAI', 'selectAi'].includes(column?.prop) &&
      column?.type === 'select' &&
      Array.isArray(column?.options),
  );
  if (!selectAiColumn) return;
  const prop = selectAiColumn.prop;
  if (
    submitData.value[prop] !== undefined &&
    submitData.value[prop] !== null &&
    submitData.value[prop] !== ''
  ) {
    return;
  }
  const options = selectAiColumn.options || [];
  const noOption = options.find((option: Record<string, any>) => {
    const label = `${option?.content ?? option?.label ?? ''}`.toLowerCase();
    const value = `${option?.name ?? option?.value ?? ''}`.toLowerCase();
    return (
      label.includes('否') ||
      label.includes('no') ||
      label.includes('false') ||
      value === '0' ||
      value === 'false' ||
      value === 'no' ||
      value === 'n'
    );
  });
  if (!noOption) return;
  submitData.value[prop] = noOption.name ?? noOption.value;
}

async function loadDynamicColumns(programId: number | string) {
  try {
    const response: any = await getDynamicFormDetailApi(programId);
    const body = response?.data ?? response;
    dynamicColumns.value = await formatDynamicFormColumns(body, {
      dictInfo: dictStore.dictInfo as Record<string, any>,
      submitData: submitData as any,
      t: (key: string) => $t(key as never) as string,
    });
    applyDynamicDefaults(dynamicColumns.value);
    applySelectAiDefault(dynamicColumns.value);
    const textCol = dynamicColumns.value.find(
      (column) => column.prop === 'text' && column.type === 'textarea',
    );
    if (textCol) {
      textFieldMeta.value = textCol;
      textCol.slot = 'text';
      textCol.type = 'customInput';
    } else {
      textFieldMeta.value = null;
    }

    const fileCol = dynamicColumns.value.find(
      (column) =>
        column.prop === 'file' &&
        ['uploadFile', 'uploadImg', 'uploadVideo'].includes(column.type),
    );
    if (fileCol) {
      materialFieldMeta.value = fileCol;
      fileCol.slot = 'material';
      fileCol.type = 'customInput';
    } else {
      materialFieldMeta.value = null;
    }
  } catch {
    dynamicColumns.value = [];
    textFieldMeta.value = null;
    materialFieldMeta.value = null;
  }
}

async function programChange(programId: number | string) {
  if (!programId) return;
  await loadDynamicColumns(programId);
  const columns = getBaseColumns();
  columns.splice(3, 0, ...dynamicColumns.value);
  formColumns.value = columns;
  await nextTick();
  submitFormRef.value?.clearValidate();
}

async function ensurePostingList() {
  if (!props.appId) return false;
  try {
    const response: any = await postApplicationManagementTypeApi({
      applicationStatus: 0,
      bizTypes: ['DAILY_TASK'],
      id: props.appId,
      programCategory: 'FT',
      systemConfig: 1,
    });
    const list = Array.isArray(response?.data) ? response.data : [];
    postingList.value = list;
    if (list.length === 0) {
      ElMessage.warning(
        t('account.promotion.noPostTaskWarning', '当前应用暂无可用发帖任务'),
      );
      return false;
    }
    return true;
  } catch {
    return false; /* error toasted by interceptor */
  }
}

async function initBatchPosting() {
  if (!props.accountId || !props.appId) return;
  updateCurrentDate();
  resetFormDefaults();
  syncColumns();
  const hasTask = await ensurePostingList();
  if (!hasTask) return;
  const firstProgramId = postingList.value[0]?.id;
  if (!submitData.value.programId) {
    submitData.value.programId = firstProgramId;
  }
  if (submitData.value.programId) {
    await programChange(submitData.value.programId);
  }
}

function pickRandomInRange(minRaw: unknown, maxRaw: unknown) {
  const min = Number(minRaw);
  const max = Number(maxRaw);
  if (!Number.isFinite(min) || !Number.isFinite(max)) return minRaw;
  if (min >= max) return min;
  return min + Math.random() * (max - min);
}

function compactVariableNumberPayload(payload: Record<string, any>) {
  dynamicColumns.value.forEach((column) => {
    if (column.type !== 'variableNumber' || !column.prop) return;
    const prop = column.prop;
    const mode = payload[`${prop}_mode`] || 'fixed';
    if (mode === 'range') {
      payload[prop] = pickRandomInRange(
        payload[`${prop}_min`],
        payload[`${prop}_max`],
      );
    } else if (mode === 'increment') {
      payload[prop] =
        Number(payload[`${prop}_initial`] || 0) +
        Number(payload[`${prop}_step`] || 0);
    }
    delete payload[`${prop}_mode`];
    delete payload[`${prop}_min`];
    delete payload[`${prop}_max`];
    delete payload[`${prop}_initial`];
    delete payload[`${prop}_step`];
  });
}

function normalizeTextPayload(payload: Record<string, any>) {
  if (typeof payload.text !== 'string') return;
  payload.text = payload.text
    .split('\n')
    .map((line: string) => line.trim())
    .filter((line: string) => line.length > 0)
    .join('\n');
}

async function uploadByDynamicRule(file: File, column: Record<string, any>) {
  const { params, path } = splitHttpUrl(column.httpUrl);
  const requestPath = path
    ? path.startsWith('/')
      ? path
      : `/${path}`
    : '/oss/upload';
  const formData = new FormData();
  formData.append('file', file);
  Object.entries(params).forEach(([key, value]) => {
    formData.append(key, `${value ?? ''}`);
  });
  const method = (column.httpMethods || 'POST').toUpperCase();
  return socialClient.request(requestPath, {
    data: formData,
    headers: {
      'Content-Type': 'multipart/form-data',
    },
    method,
  });
}

async function importWorkDescription(option: UploadRequestOptions) {
  if (!textFieldMeta.value) {
    option.onError?.(new Error('missing text field') as any);
    return;
  }
  try {
    const response = await uploadByDynamicRule(
      option.file as File,
      textFieldMeta.value,
    );
    const payload: any = (response as any)?.data ?? response;
    if (typeof payload === 'string') submitData.value.text = payload;
    if (typeof payload?.text === 'string') submitData.value.text = payload.text;
    if (typeof payload?.content === 'string') {
      submitData.value.text = payload.content;
    }
    option.onSuccess?.(response as any);
  } catch (error: any) {
    option.onError?.(error as any);
  }
}

async function downloadDescriptionTemplate() {
  if (!textFieldMeta.value?.httpUrlTemp) return;
  const { params, path } = splitHttpUrl(textFieldMeta.value.httpUrlTemp);
  const response: any = await socialClient.request(path, {
    method: (textFieldMeta.value.httpMethodsTemp || 'GET').toUpperCase(),
    params,
    responseType: 'blob',
  });
  const blob = response?.data ?? response;
  const contentDisposition = response?.headers?.['content-disposition'] || '';
  const deContentDisposition = decodeURI(contentDisposition);
  let fileName = 'template.csv';
  if (deContentDisposition.includes('filename=')) {
    fileName = deContentDisposition.split(';')[1]?.split('=')[1] || fileName;
  }
  if (!/\.csv$/i.test(fileName)) {
    fileName = `${fileName.replace(/\.[^.]+$/, '') || 'template'}.csv`;
  }
  const a = document.createElement('a');
  a.href = URL.createObjectURL(new Blob([blob]));
  a.download = fileName;
  document.body.append(a);
  a.click();
  a.remove();
}

function beforeMaterialUpload() {
  const maxLength = materialFieldMeta.value?.maxLength
    ? materialFieldMeta.value.maxLength
    : 0;
  if (maxLength > 0 && getMaterialFileList().length >= maxLength) {
    ElMessage.warning(t('account.batchPosting.fileLimit', '素材数量已达上限'));
    return false;
  }
  return true;
}

function removeMaterial(index: number | string) {
  const numericIndex =
    typeof index === 'number' ? index : Number.parseInt(index, 10);
  if (Number.isNaN(numericIndex)) return;
  const list = [...getMaterialFileList()];
  list.splice(numericIndex, 1);
  submitData.value.file = list;
}

async function clearMaterials() {
  if (getMaterialFileList().length === 0) return;
  try {
    await ElMessageBox.confirm(
      t('common.confirmClearFiles', '确认清空文件吗？'),
      t('common.tips', '提示'),
      {
        cancelButtonText: t('common.no', '否'),
        confirmButtonText: t('common.yes', '是'),
        type: 'warning',
      },
    );
    submitData.value.file = [];
    submitFormRef.value?.clearValidate?.();
  } catch {
    // cancel
  }
}

function previewMaterial(item: Record<string, any>) {
  const url = getMaterialUrl(item);
  if (!url) return;
  const processedUrl = formatProcessUrl(url);
  if (!processedUrl) return;
  if (isVideoFile(item) || isImageFile(item)) {
    window.open(processedUrl, '_blank');
    return;
  }
  openViewFilePage(processedUrl);
}

function initMaterialSortable() {
  if (materialSortable) {
    materialSortable.destroy();
    materialSortable = null;
  }
  if (!materialListRef.value) return;
  materialSortable = Sortable.create(materialListRef.value, {
    animation: 150,
    draggable: '.material-row',
    handle: '.drag-handle',
    onEnd: ({ newIndex, oldIndex }) => {
      if (
        oldIndex === undefined ||
        newIndex === undefined ||
        oldIndex === newIndex
      )
        return;
      const list = [...getMaterialFileList()];
      const [moved] = list.splice(oldIndex, 1);
      list.splice(newIndex, 0, moved);
      submitData.value.file = list;
    },
  });
}

async function uploadMaterial(option: UploadRequestOptions) {
  if (!materialFieldMeta.value) {
    option.onError?.(new Error('missing material field') as any);
    return;
  }
  try {
    const response = await uploadByDynamicRule(
      option.file as File,
      materialFieldMeta.value,
    );
    const appended = resolveUploadPayload(
      response,
      (option.file as File).name ? (option.file as File).name : '',
    );
    submitData.value.file = [...getMaterialFileList(), ...appended];
    option.onSuccess?.(response as any);
  } catch (error: any) {
    option.onError?.(error as any);
  }
}

function openMaterialAIGC() {
  aigcFileRef.value?.open();
}

function submitAIGCFiles(rows: Record<string, any>[]) {
  const mapped = rows.map((item) => ({
    ...item,
    name: item.fileName,
    url: item.fileUrl,
  }));
  submitData.value.file = [...getMaterialFileList(), ...mapped];
}

function openAIGC() {
  aigcTextRef.value?.open();
}

function submitAIGCText(text: string) {
  const value = text.trim();
  if (!value) return;
  submitData.value.text = `${submitData.value.text || ''}${
    submitData.value.text ? '\n' : ''
  }${value}`;
}

async function submitBatchPosting() {
  const valid = await submitFormRef.value?.validateFn();
  if (!valid) return;
  if (!props.accountId) return;

  confirmLoading.value = true;
  try {
    const payload: Record<string, any> = JSON.parse(
      JSON.stringify(submitData.value),
    );
    payload.accountId = props.accountId;
    payload.appId = props.appId;
    payload.appName = props.appName;
    payload.timeZone = fullCalendarStore.timeZone.value;

    normalizeTextPayload(payload);
    compactVariableNumberPayload(payload);
    const fileList = Array.isArray(payload.file) ? payload.file : [];
    if (textLineCount.value > 0 && fileList.length < textLineCount.value) {
      ElMessage.warning(
        ($t('account.batchPosting.materialCountValidation', {
          required: textLineCount.value,
          uploaded: fileList.length,
        } as never) as string) ||
          `上传的素材数量(${fileList.length})必须>=作品描述数量(${textLineCount.value})`,
      );
      return;
    }

    const [start, end] = Array.isArray(payload.windowTime)
      ? payload.windowTime
      : [0, 1440];
    payload.windowStartTime = formatTimeDivision(start);
    payload.windowEndTime = formatTimeDivision(end);
    delete payload.windowTime;

    if (payload.startDate) {
      const currentTz = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
      payload.startDate = dayjs
        .tz(payload.startDate, 'YYYY-MM-DD', currentTz)
        .tz(LOCAL_TIMEZONE)
        .format('YYYY-MM-DD');
    }

    const res = await postSystemScheduleSaveBatchApi(payload);
    ElMessage.success(t('common.operationSuccess', '操作成功'));
    await initBatchPosting();
    emit('submitted');
  } catch {
    /* 网络错误等由 request 拦截器提示 */
  } finally {
    confirmLoading.value = false;
  }
}

function handleTagPathChange(
  _path: unknown,
  selectedNode: null | { id?: number | string },
) {
  submitData.value.tagId = selectedNode?.id;
}

watch(
  () => [props.active, props.accountId, props.appId],
  ([active]) => {
    if (!active) return;
    initBatchPosting();
  },
  { immediate: true },
);

watch(
  () => getMaterialFileList().length,
  () => {
    nextTick(() => {
      initMaterialSortable();
    });
  },
  { immediate: true },
);

watch(textLineCount, (val) => {
  const sliderInterval = val >= 30 ? val : 30;
  sliderRef.value?.updateSliderOptions({
    margin: sliderInterval,
  });
});

watch(
  () => fullCalendarStore.timeZone,
  () => {
    updateCurrentDate();
  },
  { deep: true },
);

onBeforeUnmount(() => {
  if (materialSortable) {
    materialSortable.destroy();
    materialSortable = null;
  }
});
</script>

<template>
  <div class="batch-posting-panel">
    <SubmitForm
      ref="submitFormRef"
      :base-form="submitData"
      :columns="formColumns"
      :compliance="true"
      entry="batch_posting"
      :platform="props.appName ?? ''"
      advanced-grouping
      :form-layout="{ labelWidth: '120px' }"
    >
      <template #taskTag>
        <TagCascader
          v-model="tagNameValue"
          class="task-tag-cascader"
          @change-path="handleTagPathChange"
        />
      </template>

      <template #text>
        <div class="work-description-wrap">
          <div class="work-links">
            <div class="work-links-left">
              <a
                href="javascript:;"
                @click.prevent="downloadDescriptionTemplate"
              >
                {{ t('account.batchPosting.downloadTemplate', '下载模板') }}
              </a>
              <el-upload
                :show-file-list="false"
                accept=".txt,.csv"
                :http-request="importWorkDescription"
              >
                <a href="javascript:;">
                  {{
                    t(
                      'account.batchPosting.importWorkDescription',
                      '导入作品描述',
                    )
                  }}
                </a>
              </el-upload>
            </div>
            <div class="work-links-right">
              <AppIcon
                name="icon-aigc"
                class="iconfont icon"
                @click="openAIGC"
              />
            </div>
          </div>
          <Textarea
            v-model="submitData.text"
            :allow-clear="false"
            :auto-size="false"
            :compliance="true"
            entry="batch_posting"
            :label="t('account.batchPosting.workDescription', '作品描述')"
            :max-length="textFieldMeta?.maxLength || 100000"
            :rows="5"
            :placeholder="
              t(
                'account.batchPosting.workDescriptionPlaceholder',
                '请输入作品描述',
              )
            "
            :platform="props.appName ?? ''"
            :word-limit="false"
          />
          <div class="work-count">
            {{
              t('account.batchPosting.workDescriptionCount', '作品描述数量')
            }}：
            {{ textLineCount }}
          </div>
        </div>
      </template>

      <template #material>
        <div class="material-wrap">
          <div class="material-actions">
            <el-upload
              :show-file-list="false"
              :before-upload="beforeMaterialUpload"
              :http-request="uploadMaterial"
              :accept="materialFieldMeta?.fileFormat || undefined"
              :multiple="!!materialFieldMeta?.multiple"
            >
              <el-button>
                <el-icon><Upload /></el-icon>
                {{ t('account.batchPosting.selectFile', '选择文件') }}
              </el-button>
            </el-upload>
            <AppIcon
              name="icon-aigc"
              class="iconfont icon material-aigc"
              @click="openMaterialAIGC"
            />
            <el-tooltip
              v-if="getMaterialFileList().length > 0"
              :content="t('common.clearFiles', '清空文件')"
              placement="top"
            >
              <el-icon class="material-clear" @click="clearMaterials">
                <Delete />
              </el-icon>
            </el-tooltip>
          </div>
          <div
            v-if="getMaterialFileList().length > 0"
            ref="materialListRef"
            class="material-list"
          >
            <div
              v-for="(item, index) in getMaterialFileList()"
              :key="item.url"
              class="material-row"
            >
              <div class="material-index">{{ getMaterialIndex(index) }}</div>
              <div class="material-thumb">
                <video v-if="isVideoFile(item)" class="thumb-media">
                  <source
                    :src="formatProcessUrl(getMaterialUrl(item))"
                    :type="`video/${getVideoType(getMaterialUrl(item))}`"
                  />
                </video>
                <img
                  v-else-if="isImageFile(item)"
                  class="thumb-media"
                  :src="formatProcessUrl(getMaterialUrl(item))"
                  alt=""
                />
                <span v-else class="thumb-file">FILE</span>
              </div>
              <span class="material-name">{{ getMaterialName(item) }}</span>
              <div class="material-row-actions">
                <el-icon
                  class="action-icon preview-icon"
                  @click.stop="previewMaterial(item)"
                >
                  <View />
                </el-icon>
                <el-icon
                  class="action-icon delete-icon"
                  @click.stop="removeMaterial(index)"
                >
                  <Delete />
                </el-icon>
                <el-icon class="action-icon drag-icon drag-handle">
                  <Rank />
                </el-icon>
              </div>
            </div>
          </div>
        </div>
      </template>

      <template #startDate>
        <div class="start_date">
          <el-date-picker
            v-model="submitData.startDate"
            type="date"
            format="YYYY-MM-DD"
            value-format="YYYY-MM-DD"
            popper-class="dropdown_class"
            :disabled-date="disabledDate"
            @change="datePickerChange"
          />
          <span class="time-zone">
            {{ t('account.batchPosting.currentTimeZone', '当前时区：') }}
            <span class="time-zone-value">{{
              fullCalendarStore.timeZone.label
            }}</span>
          </span>
        </div>
      </template>

      <template #windowTime>
        <div class="windowTime">
          <Slider ref="sliderRef" v-model="submitData.windowTime" />
        </div>
      </template>

      <template #distributionPolicy>
        <div class="distribution_policy">
          <div class="label">
            {{ t('account.batchPosting.distributionPolicy', '分发策略') }}
          </div>
          <div class="content">
            <el-form-item
              :label="t('account.batchPosting.putCount', '放入数量')"
              prop="putCount"
              :rules="[
                {
                  required: true,
                  message: t(
                    'account.batchPosting.putCountPlaceholder',
                    '请输入放入数量',
                  ),
                },
              ]"
            >
              <el-input-number
                v-model="submitData.putCount"
                class="count-number-input"
                :min="1"
                :precision="0"
                :controls="true"
              />
            </el-form-item>
            <el-form-item
              :label="t('account.batchPosting.distributionMethod', '分发方式')"
              prop="postOrderEnum"
              :rules="[
                {
                  required: true,
                  message: t(
                    'account.batchPosting.distributionMethodPlaceholder',
                    '请选择分发方式',
                  ),
                },
              ]"
            >
              <el-select v-model="submitData.postOrderEnum">
                <el-option
                  v-for="item in postOrderOptions"
                  :key="item.name"
                  :label="item.content"
                  :value="item.name"
                />
              </el-select>
            </el-form-item>
          </div>
        </div>
      </template>

      <template #releasePolicy>
        <div class="release_policy">
          <div class="label">
            {{ t('account.batchPosting.releasePolicy', '发布策略') }}
          </div>
          <div class="content">
            <el-form-item
              :label="t('account.batchPosting.publishCount', '每天发布数量')"
              prop="publishCount"
              :rules="[
                {
                  required: true,
                  message: t(
                    'account.batchPosting.publishCountPlaceholder',
                    '请输入每天发布数量',
                  ),
                },
              ]"
            >
              <el-input-number
                v-model="submitData.publishCount"
                class="count-number-input"
                :min="1"
                :max="publishCountMax"
                :precision="0"
                :controls="true"
              />
            </el-form-item>
            <el-form-item
              prop="intervalTime"
              :rules="[
                {
                  required: true,
                  message: t(
                    'account.batchPosting.intervalTimePlaceholder',
                    '请输入间隔时间',
                  ),
                },
              ]"
            >
              <template #label>
                <div class="label_box">
                  {{ t('account.batchPosting.intervalTime', '间隔时间') }}
                  <el-tooltip placement="top">
                    <template #content>
                      <span>{{
                        t(
                          'account.batchPosting.maxIntervalTime',
                          `最大间隔时间 ${intervalTimeMax}`,
                        )
                      }}</span>
                    </template>
                    <el-icon class="tip"><QuestionFilled /></el-icon>
                  </el-tooltip>
                </div>
              </template>
              <div class="field-with-unit">
                <el-input-number
                  v-model="submitData.intervalTime"
                  class="time-number-input"
                  :min="1"
                  :max="intervalTimeMax"
                  :precision="0"
                  :controls="false"
                />
                <span class="unit">{{
                  t('account.batchPosting.unit', '单位/min')
                }}</span>
              </div>
            </el-form-item>
            <el-form-item
              :label="t('account.batchPosting.randomOffset', '随机偏移量')"
              prop="offsetTime"
            >
              <div class="field-with-unit offset-field-with-unit">
                <div class="offset_time_icon">
                  <span>+</span>
                  <span>-</span>
                </div>
                <el-input-number
                  v-model="submitData.offsetTime"
                  class="time-number-input"
                  :min="0"
                  :max="
                    submitData.intervalTime > 1
                      ? submitData.intervalTime - 1
                      : 100
                  "
                  :precision="0"
                  :controls="false"
                />
                <span class="unit">{{
                  t('account.batchPosting.unit', '单位/min')
                }}</span>
              </div>
            </el-form-item>
          </div>
        </div>
        <el-checkbox
          v-model="submitData.conflict"
          class="conflict-checkbox"
          disabled
        >
          {{ t('account.batchPosting.autoAvoidConflict', '自动规避冲突') }}
        </el-checkbox>
      </template>
    </SubmitForm>

    <div class="footer">
      <el-button
        type="primary"
        :loading="confirmLoading"
        @click="submitBatchPosting"
      >
        {{ t('account.batchPosting.submit', '提交') }}
      </el-button>
      <ComplianceAiButton :controller="submitFormRef?.unifiedAi" />
      <el-tooltip placement="top">
        <template #content>
          <span>{{
            t(
              'account.batchPosting.finalScheduleTip',
              '最终日程时间以实际计算为准！',
            )
          }}</span>
        </template>
        <el-icon class="tip"><QuestionFilled /></el-icon>
      </el-tooltip>
    </div>

    <AIGCText ref="aigcTextRef" @submit-after="submitAIGCText" />
    <AIGCFile
      ref="aigcFileRef"
      :file-list-length="getMaterialFileList().length"
      :file-suffix="
        materialFieldMeta?.fileFormat ? materialFieldMeta.fileFormat : ''
      "
      :max-length="
        materialFieldMeta?.maxLength ? materialFieldMeta.maxLength : 0
      "
      :media-type="materialFieldMeta?.type ? materialFieldMeta.type : ''"
      @submit-after="submitAIGCFiles"
    />
  </div>
</template>

<style scoped>
.batch-posting-panel {
  display: flex;
  flex-direction: column;
  min-width: 0;
  box-sizing: border-box;
  padding-right: 16px;
  overflow-x: visible;
}

.task-tag-cascader {
  width: 100%;
}

.work-description-wrap {
  width: 100%;
}

.work-links {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.work-links-left {
  display: flex;
  gap: 12px;
}

.work-links-left a {
  color: #4166e1;
}

.work-links-right {
  color: #4166e1;
  cursor: pointer;
}

.work-count {
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.material-wrap {
  width: 100%;
}

.material-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.material-aigc {
  color: #4166e1;
  cursor: pointer;
  font-size: 18px;
}

.material-clear {
  cursor: pointer;
  color: #909399;
}

.material-list {
  margin-top: 8px;
  max-height: 180px;
  overflow-y: auto;
}

.material-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 8px;
  margin-bottom: 4px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  cursor: move;
}

.material-index {
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: #1890ff;
  color: #fff;
  font-size: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.material-thumb {
  width: 30px;
  height: 30px;
  background: #f0f2f5;
  border-radius: 2px;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
}

.thumb-media {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.thumb-file {
  font-size: 10px;
  color: #909399;
}

.material-name {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.material-row-actions {
  display: flex;
  gap: 8px;
  opacity: 0;
  transition: opacity 0.2s ease;
}

.material-row:hover .material-row-actions {
  opacity: 1;
}

.action-icon {
  color: #909399;
  cursor: pointer;
}

.preview-icon:hover {
  color: #409eff;
}

.delete-icon:hover {
  color: #f56c6c;
}

.drag-icon:hover {
  color: #409eff;
}

.release_policy,
.distribution_policy {
  display: flex;
  width: 100%;
  align-items: flex-start;
}

.release_policy .label,
.distribution_policy .label {
  color: var(--el-text-color-primary);
  width: 120px;
  text-align: right;
  line-height: 32px;
  flex-shrink: 0;
}

.release_policy .label::after,
.distribution_policy .label::after {
  content: ':';
  position: relative;
  top: -0.5px;
  margin: 0 8px 0 2px;
}

.release_policy .content,
.distribution_policy .content {
  width: 380px;
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
}

.release_policy :deep(.time-number-input .el-input-number__increase),
.release_policy :deep(.time-number-input .el-input-number__decrease) {
  display: none !important;
}

.windowTime {
  margin: 0 0 20px 0;
  width: 100%;
  max-width: calc(100% - 16px);
  min-width: 0;
  overflow: visible;
}

.windowTime :deep(.noUi_slider) {
  width: 100%;
  padding: 20px 10px 30px 0;
}

.release_policy .field-with-unit {
  display: flex;
  align-items: center;
  width: 100%;
  position: relative;
  gap: 6px;
}

.distribution_policy .content :deep(.el-form-item__label),
.release_policy .content :deep(.el-form-item__label) {
  width: 120px;
}

.distribution_policy .content :deep(.el-form-item__content),
.release_policy .content :deep(.el-form-item__content) {
  flex: 1 1 0;
  max-width: calc(100% - 120px);
  overflow: visible;
}

.distribution_policy .content :deep(.el-input-number),
.distribution_policy .content :deep(.el-select),
.release_policy .content :deep(.el-input-number),
.release_policy .content :deep(.el-select),
.release_policy .field-with-unit :deep(.el-input-number) {
  width: 260px;
}

.release_policy .content {
  width: 380px;
}

.footer {
  display: flex;
  align-items: center;
  padding: 40px 10px 40px 110px;
}

.footer :deep(.el-button) {
  width: 300px;
}

.footer .tip {
  cursor: pointer;
  color: #f5222d;
  margin-left: 10px;
}

.offset_time_icon {
  display: flex;
  flex-direction: column;
  line-height: normal;
  padding: 0;
  margin-right: 0;
}

.offset-field-with-unit .offset_time_icon {
  position: absolute;
  left: -10px;
  top: 50%;
  transform: translateY(-50%);
  z-index: 1;
}

.unit {
  flex-shrink: 0;
  position: static;
  transform: none;
  color: var(--el-text-color-secondary);
  margin-left: 4px;
}

.label_box {
  display: inline-flex;
  justify-content: flex-end;
  align-items: center;
}

.label_box .tip {
  cursor: pointer;
  color: #f5222d;
  margin-left: 5px;
}

.start_date :deep(.el-date-editor) {
  width: 400px;
  margin-right: 10px;
}

.start_date .time-zone {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.start_date .time-zone-value {
  color: #f5222d;
}

.conflict-checkbox {
  margin-left: 128px;
}
</style>
