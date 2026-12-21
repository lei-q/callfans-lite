<script lang="ts" setup>
/**
 * TaskFormModal — 调度任务表单弹窗
 *
 * 基于 VbenForm 的动态表单弹窗，支持新增和编辑两种模式。
 * 表单分为基础配置和调度配置两个卡片区域，提交成功后 emit success-after 事件。
 *
 * @module DispatchCenter/components/task-form-modal
 */
import { computed, ref } from 'vue';
import { $t } from '@vben/locales';
import { useVbenModal } from '@vben/common-ui';
import { addDispatchApi, editDispatchApi } from '#/api';

import { ElButton, ElDatePicker, ElMessage } from 'element-plus';
import { Plus } from '#/components/AppIcon/element-plus';

import { useVbenForm } from '#/adapter/form';
import AppIcon from '#/components/AppIcon/index.vue';
import { formatDateTime } from '#/utils/date';

import { isPastDay, validateProjectTimes } from './timeValidation';
import { useDictStore } from '#/store';

import DeviceClusterModal from '#/views/DispatchCenter/components/device-cluster/modal.vue';

import {
  getBaseConfigSchema,
  getBusinessConfigSchema,
  getScheduleConfigSchema,
} from './config';

defineOptions({ name: 'TaskFormModal' });

const emit = defineEmits<{ 'success-after': [values: Record<string, any>] }>();


// ===================== 设备集群弹窗 =====================
const [DeviceClusterModalComp, deviceClusterModalApi] = useVbenModal({
  connectedComponent: DeviceClusterModal,
  /** 弹窗关闭时统一同步选中设备数据 */
  onBeforeClose() {
    const data = deviceClusterModalApi.getData<{ selectedRows?: any[] }>();
    selectedDevices.value = data?.selectedRows || [];
  },
});

const selectedDevices = ref<any[]>([]);
/** 打开设备集群弹窗时记录当前选中的设备行，用于提交时对比差异 */
const selectedDevicesOnOpen = ref<any[]>([]);
const isEdit = ref(false);
/** 项目运行中时禁用开始时间选择器 */
const startTimeDisabled = ref(false);

/** 核心业务场景（LIVE_ROOM_OPERATION 时才展示业务配置） */
const businessType = ref('');
const showBusinessConfig = computed(
  () => businessType.value === 'LIVE_ROOM_OPERATION',
);

/** 禁用今天之前的日期（仅允许选择未来时间） */
function disabledDate(time: Date) {
  return isPastDay(time);
}

async function openDeviceCluster() {
  try {
    const baseValues = await baseFormApi.getValues();

    if (!baseValues.appId) {
      ElMessage.error($t('dispatchCenter.taskForm.errorSelectAppFirst'));
      return false;
    }
    // 记录打开弹窗时的设备行快照
    selectedDevicesOnOpen.value = [...selectedDevices.value];
    const data = modalApi.getData<{
      title?: string;
      values?: Record<string, any>;
    }>();
    deviceClusterModalApi
      .setData({
        appId: baseValues.appId,
        selectedRows: selectedDevices.value,
        projectId: data?.values?.projectId,
        eventProjectId: data?.values?.projectId || '',
      })
      .open();
  } catch (error) {
    console.log(error);
  }
}

// ===================== 字典数据 =====================
const dictStore = useDictStore();

// Card 1: 基础与标的配置（name 独占一行，其余两列）
const [BaseForm, baseFormApi] = useVbenForm({
  layout: 'vertical',
  schema: getBaseConfigSchema() as any,
  showDefaultActions: false,
  wrapperClass: 'grid grid-cols-2 gap-x-4',
});

// Card 2: 调度与资源分配（每行两个字段）
const [ScheduleForm, scheduleFormApi] = useVbenForm({
  layout: 'vertical',
  schema: getScheduleConfigSchema() as any,
  showDefaultActions: false,
});

// Card 3: 标准配置（每行一个字段）
const [BusinessForm, businessFormApi] = useVbenForm({
  layout: 'vertical',
  schema: getBusinessConfigSchema() as any,
  showDefaultActions: false,
  wrapperClass: 'grid grid-cols-2 gap-x-4',
});

const [Modal, modalApi] = useVbenModal({
  fullscreenButton: true,
  draggable: true,
  closeOnClickModal: false,
  onCancel() {
    modalApi.close();
  },
  onConfirm: async () => {
    const validations = await Promise.all([
      baseFormApi.validate(),
      scheduleFormApi.validate(),
      ...(showBusinessConfig.value ? [businessFormApi.validate()] : []),
    ]);

    if (validations.every((item) => item.valid)) {
      await onSubmit();
    }
  },
  onOpenChange(isOpen: boolean) {
    if (isOpen) {
      const data = modalApi.getData<{
        title?: string;
        values?: Record<string, any>;
      }>();
      isEdit.value = !!data?.values?.projectId;
      modalApi.setState({
        title: data?.title || $t('dispatchCenter.taskForm.title'),
      });
      // 从字典同步下拉选项到表单 schema
      baseFormApi.updateSchema([
        {
          fieldName: 'business',
          componentProps: {
            options: (
              dictStore.getDictOptions('PROJECT_BUSINESS') || []
            ).filter((item: any) => item.name !== 'DAILY_TASK'),
            disabled: isEdit,
            onChange: (value: string) => {
              businessType.value = value;
            },
          },
        },
        {
          fieldName: 'appId',
          componentProps: {
            disabled: isEdit,
          },
        },
      ]);
      scheduleFormApi.updateSchema([
        {
          fieldName: 'priority',
          componentProps: {
            options: dictStore.getDictOptions('PROJECT_PRIORITY') || [],
          },
        },
      ]);

      let tempSelectedDevices =
        data.values?.deviceIds?.map((item: string) => ({
          deviceId: item,
        })) || [];
      const projectStatus = data?.values?.projectStatus;
      const isRunning = projectStatus && projectStatus !== 'CONFIGURING';
      startTimeDisabled.value = isRunning;

      if (data?.values) {
        baseFormApi.setValues(data.values);
        scheduleFormApi.setValues(data.values);
        businessFormApi.setValues(data.values);
        businessType.value = data.values.business || '';
      } else {
        baseFormApi.resetForm();
        scheduleFormApi.resetForm();
        businessFormApi.resetForm();
        businessType.value = '';
      }

      selectedDevices.value = tempSelectedDevices;
    }
  },
});

async function onSubmit() {
  try {
    modalApi.lock();
    const baseValues = await baseFormApi.getValues();
    const scheduleValues = await scheduleFormApi.getValues();
    // 仅核心业务场景为直播间运营时提交业务配置字段，否则跳过
    const businessValues = showBusinessConfig.value
      ? await businessFormApi.getValues()
      : {};
    const data = modalApi.getData<{
      title?: string;
      values?: Record<string, any>;
    }>();

    // 计算本次操作中移除的设备ID（打开弹窗时选中 - 关闭弹窗时选中）
    const currentDeviceIds = selectedDevices.value.map((item) => item.deviceId);
    const openDeviceIds = selectedDevicesOnOpen.value.map(
      (item) => item.deviceId,
    );
    const removeDeviceIds = openDeviceIds.filter(
      (id) => !currentDeviceIds.includes(id),
    );

    let values: Record<string, any> = {
      projectId: data?.values?.projectId || '',
      ...baseValues,
      ...scheduleValues,
      ...businessValues,
      deviceIds: currentDeviceIds,
    };
    if (removeDeviceIds.length > 0) {
      values.removeDeviceIds = removeDeviceIds;
    }
    if (values.timeRange?.length) {
      values.startTime = values.timeRange[0];
      values.endTime = values.timeRange[1];
      delete values.timeRange;
    }

    // 时间校验（新建与编辑共用；已在执行的项目开始时间不可改）
    const timeMode = !values.projectId
      ? 'create'
      : startTimeDisabled.value
        ? 'editRunning'
        : 'edit';
    const timeCheck = validateProjectTimes(
      values.startTime,
      values.endTime,
      Date.now(),
      timeMode,
    );
    if (!timeCheck.ok) {
      ElMessage.error($t(`dispatchCenter.taskForm.${timeCheck.errorKey}`));
      modalApi.unlock();
      return;
    }
    if (timeCheck.corrected) {
      // 开始时间 ≤ 当前时间时，自动将开始时间设为当前时间
      values.startTime = formatDateTime(timeCheck.startMs);
    }

    let res = null;
    // 先判定是新增还是编辑（后面会回填 projectId，不能再用它判断）
    const isAdd = !values.projectId;
    if (isAdd) {
      res = await addDispatchApi(values);
      // 新建后后端返回新项目 id（data），兼容 projectId 字段
      values.projectId = res?.data || res?.projectId || '';
    } else {
      res = await editDispatchApi(values);
    }

    modalApi.close();
    ElMessage.success($t('dispatchCenter.taskForm.submitSuccess'));
    emit('success-after', {
      type: isAdd ? 'add' : 'edit',
      id: isAdd ? values.projectId : res?.data || values.projectId || '',
      values,
    });
  } catch (error) {
    // ElMessage.error(error.message);
    console.log(error);
    modalApi.unlock();
  }
}

const shortcutList = [
  { i18nKey: 'after10Min', minutes: 10 },
  { i18nKey: 'after20Min', minutes: 20 },
  { i18nKey: 'after30Min', minutes: 30 },
  { i18nKey: 'after1Hour', minutes: 60 },
  { i18nKey: 'after2Hour', minutes: 120 },
  { i18nKey: 'after4Hour', minutes: 240 },
];

const shortcuts = shortcutList.map((item) => ({
  text: $t(`dispatchCenter.dataPicker.${item.i18nKey}`),
  value: () => {
    const end = new Date(Date.now() + item.minutes * 60 * 1000);
    return end;
  },
}));
</script>

<template>
  <Modal class="w-[900px]">
    <el-card class="form-card">
      <template #header>
        <div class="flex items-center gap-2">
          <AppIcon name="icon-zhexiantu" class="iconfont icon" />
          <span>{{ $t('dispatchCenter.taskForm.baseConfig') }}</span>
        </div>
      </template>
      <BaseForm>
        <template #timeRange="{ modelValue, 'onUpdate:modelValue': onUpdate }">
          <div class="time-range-row">
            <el-date-picker
              class="flex-1"
              :model-value="modelValue?.[0] ?? ''"
              type="datetime"
              :shortcuts="shortcuts"
              :placeholder="$t('dispatchCenter.taskForm.startTime')"
              format="YYYY-MM-DD HH:mm:ss"
              value-format="YYYY-MM-DD HH:mm:ss"
              :disabled="startTimeDisabled"
              :disabled-date="disabledDate"
              :show-now="false"
              :default-time="new Date(Date.now() + 10 * 60 * 1000)"
              @update:model-value="(v) => onUpdate([v, modelValue?.[1] ?? ''])"
            />
            <span class="time-range-sep">{{
              $t('dispatchCenter.taskForm.to')
            }}</span>
            <el-date-picker
              class="flex-1"
              :shortcuts="shortcuts"
              :model-value="modelValue?.[1] ?? ''"
              type="datetime"
              :placeholder="$t('dispatchCenter.taskForm.endTime')"
              format="YYYY-MM-DD HH:mm:ss"
              value-format="YYYY-MM-DD HH:mm:ss"
              :show-now="false"
              :default-time="new Date(Date.now() + 20 * 60 * 1000)"
              :disabled-date="disabledDate"
              @update:model-value="(v) => onUpdate([modelValue?.[0] ?? '', v])"
            />
          </div>
        </template>
      </BaseForm>
    </el-card>

    <el-card v-if="showBusinessConfig" class="form-card mt-4">
      <template #header>
        <div class="flex items-center gap-2">
          <AppIcon name="icon-zhexiantu" class="iconfont icon" />
          <span>{{ $t('dispatchCenter.taskForm.businessConfig') }}</span>
        </div>
      </template>
      <BusinessForm />
    </el-card>

    <el-card class="form-card mt-4">
      <template #header>
        <div class="flex items-center gap-2">
          <AppIcon name="icon-zhexiantu" class="iconfont icon" />
          <span>{{ $t('dispatchCenter.taskForm.scheduleConfig') }}</span>
        </div>
      </template>
      <ScheduleForm />
      <div class="device-group-section mt-3">
        <div class="device-group-label">
          {{ $t('dispatchCenter.taskForm.deviceGroupLabel') }}
        </div>
        <div class="device-group-content">
          <ElButton
            type="primary"
            plain
            :icon="Plus"
            @click="openDeviceCluster"
          >
            {{ $t('dispatchCenter.taskForm.selectDevice') }}
          </ElButton>
          <span v-if="selectedDevices.length" class="device-count">
            {{
              $t('dispatchCenter.taskForm.selectedDevices', {
                count: selectedDevices.length,
              })
            }}
          </span>
          <span v-else class="device-count text-gray-400">{{
            $t('dispatchCenter.taskForm.noDeviceSelected')
          }}</span>
        </div>
      </div>
    </el-card>

    <DeviceClusterModalComp
      :showProjectFilter="isEdit"
      :showProjectFilterDefaultValue="false"
    />
  </Modal>
</template>

<style lang="scss" scoped>
.form-card {
  :deep(.el-card__header) {
    font-weight: 500;
  }
}

.time-range-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;

  .el-date-editor {
    flex: 1;
    min-width: 0;
  }

  .time-range-sep {
    flex-shrink: 0;
    color: var(--el-text-color-secondary);
    font-size: 13px;
  }
}

.device-group-section {
  display: flex;
  align-items: flex-start;
  gap: 12px;

  .device-group-label {
    flex-shrink: 0;
    width: 100px;
    line-height: 32px;
    font-size: 14px;
    color: var(--el-text-color-regular);

    .required-mark {
      color: var(--el-color-danger);
      margin-right: 4px;
    }
  }

  .device-group-content {
    display: flex;
    align-items: center;
    gap: 12px;
  }

  .device-count {
    font-size: 13px;
    color: var(--el-text-color-secondary);

    strong {
      color: var(--el-color-primary);
      font-weight: 600;
    }
  }
}
</style>
