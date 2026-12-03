<script lang="ts" setup>
/**
 * TopicFormDialog — 话题新增/编辑内联表单组件
 *
 * 直接内联渲染在父组件中，不使用弹窗。
 * 通过 props 接收编辑数据，通过 emit 通知父组件保存/取消。
 *
 * @module multi-track-timeline/TopicFormDialog
 */
import type {
  CustomFilterDevice,
  DeviceRange,
  ExpansionMode,
  TopicItem,
} from '../types/event-form';
import { ElMessage } from 'element-plus';

import { computed, inject, onMounted, ref, watch } from 'vue';
import { $t } from '@vben/locales';
import { formatTextareaCount } from '#/views/DispatchCenter/components/multi-track-timeline/utils';

import { useVbenModal } from '@vben/common-ui';

import { useVbenForm, z } from '#/adapter/form';
import { useDictStore, useDispatchTaskStore } from '#/store';
import DeviceClusterModal from '#/views/DispatchCenter/components/device-cluster/modal.vue';
import DynamicTextarea from '../../DynamicTextarea/index.vue';
import {
  getDispatchDevicePoolLabelApi,
  checkDispatchLabelDeviceApi,
} from '#/api';
import { storeToRefs } from 'pinia';
import { calcTagMatch, duplicateWarnPercent } from '../topicPool';

const dispatchStore = useDispatchTaskStore();
const { devicePoolProjectData, selectedProjectDetail } =
  storeToRefs(dispatchStore);
const props = defineProps<{
  editingTopic?: TopicItem | null;
  /** 是否禁用百分比字段（插队霸屏冷却期间） */
  disablePercentage?: boolean;
}>();

const emit = defineEmits<{
  save: [values: Partial<TopicItem>];
  cancel: [];
}>();

const dictStore = useDictStore();

/** 注入父组件提供的事件级最大设备数获取方法 */
const getEventTotalDevices = inject<() => Promise<number>>(
  'getEventTotalDevices',
  async () => 100,
);
/** 注入父组件提供的事件级已选设备 ID 列表获取方法 */
const getEventSelectedDeviceIds = inject<() => Promise<string | null>>(
  'getEventSelectedDeviceIds',
  async () => null,
);

// ==================== 表单 ====================
const [Form, formApi] = useVbenForm({
  schema: [
    // 话题名称
    {
      component: 'Input',
      fieldName: 'name',
      label: $t('dispatchCenter.topic.topicName'),
      rules: z.string().min(1, $t('dispatchCenter.topic.placeholder.name')),
      defaultValue: '',
      componentProps: {
        maxlength: 30,
        placeholder: $t('dispatchCenter.topic.placeholder.name'),
      },
    },
    // 话题占比
    {
      component: 'Slider',
      fieldName: 'percentage',
      label: $t('dispatchCenter.topic.topicPercent'),
      rules: z.number().min(1, $t('dispatchCenter.topic.topicPercentMin')),
      defaultValue: 0,
      componentProps: {
        min: 1,
        max: 100,
        step: 1,
        size: 'small',
        'format-tooltip': (v: number) => `${v}%`,
      },
    },
    // 匹配标签 - RadioGroup isButton, required
    // {
    //   component: 'RadioGroup',
    //   fieldName: 'matchTag',
    //   label: $t('dispatchCenter.topic.matchTag'),
    //   rules: z.string().min(1, $t('dispatchCenter.topic.selectMatchTag')),
    //   defaultValue: 'weight',
    //   componentProps: {
    //     isButton: true,
    //     options: [
    //       { value: 'weight', label: $t('dispatchCenter.topic.matchTagWeight') },
    //       { value: 'force', label: $t('dispatchCenter.topic.matchTagForce') },
    //     ],
    //   },
    // },
    // 设备类型 - ApiSelect, multiple, optional
    {
      component: 'ApiSelect',
      fieldName: 'deviceType',
      label: $t('dispatchCenter.topic.deviceType'),
      defaultValue: [],
      componentProps: {
        api: async () =>
          getDispatchDevicePoolLabelApi({
            projectId: selectedProjectDetail.value?.projectId || '',
          }),
        resultField: 'data',
        labelField: 'tagName',
        filterable: true,
        valueField: 'tagId',
        clearable: true,
        multiple: true,
        collapseTags: true,
        collapseTagsTooltip: true,
        placeholder: $t('dispatchCenter.topic.placeholder.deviceType'),
        onBlur: validateDeviceType,
        onChange: (v: unknown) => {
          selectedTagIds.value = Array.isArray(v) ? (v as string[]) : [];
        },
      },
    },
    // 设备指定 - 自定义筛选，非必填
    {
      component: 'Input',
      fieldName: 'devices',
      label: $t('dispatchCenter.topic.deviceAssign'),
      defaultValue: [],
    },
    // 话题库分隔线 (Divider)
    {
      component: 'Divider',
      fieldName: 'topicLibraryDivider',
    },
    // 扩容模式 - Select
    {
      component: 'Select',
      fieldName: 'expansionMode',
      label: $t('dispatchCenter.topic.expansionMode'),
      defaultValue: undefined,
      rules: 'required',
      componentProps: {
        labelKey: 'content',
        valueKey: 'name',
        options: [],
        placeholder: $t('dispatchCenter.topic.placeholder.expansion'),
        clearable: true,
        // onChange: (v: ExpansionMode | undefined) => {
        //   updateExpansionCountLabel(v);
        // },
      },
    },
    // 扩容数量 - InputNumber, 依赖扩容模式显示, label 由 onChange 动态更新
    {
      fieldName: 'expansionCount',
      label: $t('dispatchCenter.topic.cycleCount'),
      component: 'InputNumber',
      defaultValue: 1,
      rules: 'required',
      componentProps: {
        placeholder: $t('dispatchCenter.topic.placeholder.cycleCount'),
        suffix: $t('dispatchCenter.topic.unitCycle'),
        min: 1,
        max: 99999999,
        step: 1,
        controlsPosition: 'right',
      },
    },
    // 预设话题池模式 - RadioGroup isButton, default 'manual'
    {
      component: 'RadioGroup',
      fieldName: 'presetTopicPoolMode',
      label: $t('dispatchCenter.topic.presetTopicPool'),
      defaultValue: 'manual',
      rules: z.any(),
      componentProps: {
        isButton: true,
        options: [
          { value: 'manual', label: $t('dispatchCenter.topic.presetManual') },
          { value: 'synonym', label: $t('dispatchCenter.topic.presetSynonym') },
        ],
      },
    },
  ],
  showDefaultActions: false,
});

// ==================== 标签匹配预览（预计匹配台数及占比） ====================

/** 当前选中的设备标签 ID（deviceType 字段） */
const selectedTagIds = ref<string[]>([]);
/** 标签 ID → 标签名（设备池 WS 的 deviceTagList 是标签名） */
const tagNameById = ref<Record<string, string>>({});
const matchPreviewText = ref('—');

async function loadTagNames() {
  try {
    const res = await getDispatchDevicePoolLabelApi({
      projectId: selectedProjectDetail.value?.projectId || '',
    });
    const map: Record<string, string> = {};
    for (const item of (res?.data ?? []) as Array<{ tagId: string; tagName: string }>) {
      map[item.tagId] = item.tagName;
    }
    tagNameById.value = map;
  } catch {
    tagNameById.value = {};
  }
}

async function updateMatchPreview() {
  const names = selectedTagIds.value
    .map((id) => tagNameById.value[id])
    .filter((n): n is string => !!n);
  let scope: string[] = [];
  try {
    const str = await getEventSelectedDeviceIds();
    scope = str ? str.split(',').filter(Boolean) : [];
  } catch {
    scope = [];
  }
  const r = calcTagMatch(devicePoolProjectData.value as any[], names, scope);
  matchPreviewText.value = r
    ? $t('dispatchCenter.topic.tagMatchPreview', {
        matched: r.matched,
        percent: r.percent,
        total: r.total,
      })
    : '—';
}

watch([selectedTagIds, tagNameById, devicePoolProjectData], updateMatchPreview, {
  deep: true,
});

// ==================== 设备标签关联校验 ====================

/**
 * 校验 deviceType 选择的标签与当前事件已选设备的兼容性。
 * 仅当 tagIds 和 deviceIds 均存在时才调用后端接口校验，
 * 校验失败时动态更新 deviceType 字段的 rules 显示错误信息。
 *
 * 调用时机：
 * - deviceType 字段 onBlur
 * - handleSave / validate（保存前）
 */
async function validateDeviceType() {
  const values = await formApi.getValues();
  const tagIds: string[] = values.deviceType || [];

  if (!tagIds.length) {
    // 清空校验状态即可（字段初始无 rules，resetValidate 清除错误态）
    formApi.updateSchema([{ fieldName: 'deviceType', rules: z.any() }]);
    // await formApi.resetValidate();
    return;
  }

  try {
    const deviceIdsStr = await getEventSelectedDeviceIds();
    const deviceIds = deviceIdsStr
      ? deviceIdsStr.split(',').filter(Boolean)
      : [];

    if (deviceIds?.length) {
      const res = await checkDispatchLabelDeviceApi({ tagIds, deviceIds });

      if (!res?.data) {
        throw { msg: res.msg };
      }
    }

    // 校验通过：用 z.any() 替换掉可能存在的旧错误规则（z.any() 有 typeName，不会触发渲染崩溃）
    formApi.updateSchema([{ fieldName: 'deviceType', rules: z.any() }]);
  } catch (error) {
    let errorMessage = '';
    if (typeof error === 'object' && error !== null && 'msg' in error) {
      errorMessage = error.msg;
    } else if (error instanceof Error) {
      errorMessage = error.message;
    } else {
      errorMessage = $t('dispatchCenter.topic.deviceTagCheckError');
    }

    formApi.updateSchema([
      {
        fieldName: 'deviceType',
        rules: z.array(z.any()).refine(() => false, {
          message: errorMessage,
        }),
      },
    ]);
    formApi.validateField('deviceType');
  }
}

// ==================== 预设话题池内容（DynamicTextarea，手动管理） ====================
// 因 VbenForm 对直接传入原始组件引用的 v-model 绑定存在兼容问题，
// 故将 DynamicTextarea 移出 schema，通过独立 ref 手动管理数据同步。
const presetTopicPoolContent = ref('');
const topicTextareaRef = ref<InstanceType<typeof DynamicTextarea>>();

// 加载扩容模式字典选项
onMounted(() => {
  loadTagNames();
  formApi.updateSchema([
    {
      fieldName: 'expansionMode',
      componentProps: { options: dictStore.getDictOptions('EXPANSION_MODE') },
    },
  ]);
});

// 插队霸屏冷却期间禁用百分比 slider
watch(
  () => props.disablePercentage,
  (disabled) => {
    formApi.updateSchema([
      {
        fieldName: 'percentage',
        componentProps: { disabled },
      },
    ]);
  },
  { immediate: true },
);

// ==================== 设备集群筛选弹窗（仍使用弹窗） ====================
const [DeviceClusterModalComponent, deviceClusterModalApi] = useVbenModal({
  connectedComponent: DeviceClusterModal,
  onOpenChange(isOpen: boolean) {
    if (!isOpen) {
      const data = deviceClusterModalApi.getData<{ selectedRows?: any[] }>();
      if (data?.selectedRows?.length) {
        formApi.setValues({
          devices: data.selectedRows.map((r: any) => ({
            deviceId: r.deviceId || r.deviceIp || '',
            deviceIp: r.deviceIp || r.deviceId || '',
            accountName: r.accountName || '',
          })),
        });
      }
    }
  },
});

/** 话题池内容重复率提示（≥80% 显示，实时） */
const duplicateWarn = computed(() =>
  duplicateWarnPercent(presetTopicPoolContent.value),
);

const maxSelectCount = ref(0);
const maxSelectDevice = ref<string | null>(null);
async function openDeviceFilter() {
  try {
    const values = await formApi.getValues();
    const selectedRows = values.devices || [];
    maxSelectCount.value = await getEventTotalDevices();
    maxSelectDevice.value = await getEventSelectedDeviceIds();
    deviceClusterModalApi
      .setData({
        selectedRows,
        projectId: selectedProjectDetail.value?.projectId,
        eventProjectId: selectedProjectDetail.value?.projectId,
      })
      .open();
  } catch (error) {
    console.log(error);
  }
}

// ==================== 表单数据同步 ====================
// function updateExpansionCountLabel(mode: ExpansionMode | undefined) {
//   if (mode === 'MAX_CYCLE') {
//     formApi.updateSchema([
//       {
//         fieldName: 'expansionCount',
//         label: $t('dispatchCenter.topic.cycleCount'),
//         componentProps: {
//           placeholder: $t('dispatchCenter.topic.placeholder.cycleCount'),
//           suffix: $t('dispatchCenter.topic.unitCycle'),
//         },
//       },
//     ]);
//   } else if (mode === 'CONTINUOUS_RANDOM') {
//     formApi.updateSchema([
//       {
//         fieldName: 'expansionCount',
//         label: $t('dispatchCenter.topic.extractCount'),
//         componentProps: {
//           placeholder: $t('dispatchCenter.topic.placeholder.extractCount'),
//           suffix: $t('dispatchCenter.topic.unitExtract'),
//         },
//       },
//     ]);
//   }
// }

function fillForm(topic: TopicItem | null | undefined) {
  if (topic) {
    // 归一化 devices 为 CustomFilterDevice 格式 {deviceId, deviceIp, accountName}
    // 兼容后端 [{deviceId, deviceIp}] 和弹窗 [{id, name, accountName}] 两种输入
    const raw = (topic.devices || []) as any[];
    const devices =
      raw.length > 0
        ? raw.map((dev: any) => ({
            deviceId: dev.deviceId || dev.id || '',
            deviceIp: dev.deviceIp || dev.name || dev.ip || '',
            accountName: dev.accountName || '',
          }))
        : [];
    formApi.setValues({ ...topic, devices });
    selectedTagIds.value = Array.isArray(topic.deviceType)
      ? (topic.deviceType as unknown as string[])
      : [];
    presetTopicPoolContent.value = topic.presetTopicPoolContent || '';
    // updateExpansionCountLabel(topic.expansionMode || undefined);
  } else {
    formApi.resetForm();
    selectedTagIds.value = [];
    presetTopicPoolContent.value = '';
  }
}

watch(
  () => props.editingTopic,
  (topic) => {
    fillForm(topic);
  },
  { immediate: true },
);

// ==================== 对外方法 ====================
async function validate(): Promise<boolean> {
  const { valid } = await formApi.validate();
  return valid;
}

async function handleSave() {
  // 设备标签关联校验（必须在 formApi.validate 前执行，确保 blur 之外触发的保存也能校验）
  await validateDeviceType();

  const { valid } = await formApi.validate();
  if (!valid) return;
  // DynamicTextarea 手动校验
  const textareaValid = topicTextareaRef.value?.validate();
  if (textareaValid === false) {
    return;
  }
  const values = await formApi.getValues();
  if (!formatTextareaCount(presetTopicPoolContent.value)) {
    ElMessage.error($t('dispatchCenter.topic.placeholder.topicContent'));
    return;
  }

  // 话题池内容重复率：仅提示（建议补充），不再拦截保存
  const dupPercent = duplicateWarnPercent(presetTopicPoolContent.value);
  if (dupPercent !== null) {
    ElMessage.warning(
      $t('dispatchCenter.topic.topicContentDuplicateWarn', { rate: dupPercent }),
    );
  }

  // 提交时仅保留 deviceId / deviceIp，剔除 accountName 等 UI 字段
  emit('save', {
    ...values,
    presetTopicPoolContent: presetTopicPoolContent.value,
  } as Partial<TopicItem>);
}

function handleCancel() {
  emit('cancel');
}

defineExpose({
  validate,
  resetForm: () => {
    formApi.resetForm();
    presetTopicPoolContent.value = '';
  },
});
</script>

<template>
  <div class="topic-form-dialog">
    <Form>
      <!-- 自定义筛选 slot -->
      <template #devices="{ modelValue, 'onUpdate:modelValue': onUpdate }">
        <div class="device-filter-field">
          <el-button class="mb-2" @click="openDeviceFilter">{{
            $t('dispatchCenter.topic.selectDevice')
          }}</el-button>
          <div v-if="modelValue?.length" class="flex flex-wrap gap-1.5">
            <el-tag
              v-for="d in modelValue"
              :key="d.deviceId"
              closable
              size="small"
              @close="
                onUpdate(
                  modelValue.filter(
                    (t: CustomFilterDevice) => t.deviceId !== d.deviceId,
                  ),
                )
              "
            >
              {{ d.deviceIp
              }}<span v-if="d.accountName" class="ml-0.5 text-xs text-gray-400">
                ({{ d.accountName }})
              </span>
            </el-tag>
          </div>
        </div>
      </template>

      <!-- 话题库分隔线 slot -->
      <template #topicLibraryDivider>
        <el-divider content-position="left">{{
          $t('dispatchCenter.topic.topicLibrary')
        }}</el-divider>
      </template>
    </Form>

    <!-- 标签匹配预览 -->
    <div class="tag-match-preview">
      <span class="tag-match-label">{{
        $t('dispatchCenter.topic.tagMatchLabel')
      }}</span>
      <span class="tag-match-value">{{ matchPreviewText }}</span>
    </div>

    <!-- 预设话题池内容（DynamicTextarea，独立于 VbenForm 管理） -->
    <DynamicTextarea
      ref="topicTextareaRef"
      v-model="presetTopicPoolContent"
      :placeholder="$t('dispatchCenter.topic.placeholder.topicContent')"
    />

    <el-alert
      v-if="duplicateWarn !== null"
      class="mt-2"
      type="warning"
      show-icon
      :closable="false"
      :title="
        $t('dispatchCenter.topic.topicContentDuplicateWarn', {
          rate: duplicateWarn,
        })
      "
    />

    <div class="detail-actions">
      <el-button @click="handleCancel">{{
        $t('dispatchCenter.common.cancel')
      }}</el-button>
      <el-button type="primary" @click="handleSave">{{
        $t('dispatchCenter.topic.save')
      }}</el-button>
    </div>

    <DeviceClusterModalComponent
      :showProjectFilter="true"
      :showEventDeviceFilter="true"
      :max-select-count="maxSelectCount"
      :max-select-device="maxSelectDevice"
      :projectId="selectedProjectDetail?.projectId"
    />
  </div>
</template>

<style lang="scss" scoped>
.topic-form-dialog {
  padding-top: 8px;
}
.tag-match-preview {
  margin: 4px 0 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);

  .tag-match-value {
    margin-left: 6px;
    color: var(--el-text-color-primary);
    font-variant-numeric: tabular-nums;
  }
}
.detail-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 12px;
}
.device-filter-field {
  width: 100%;
}
</style>
