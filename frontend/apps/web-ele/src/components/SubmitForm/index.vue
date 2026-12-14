<script setup lang="ts">
import type { FormInstance } from 'element-plus';

import { computed, inject, nextTick, provide, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { ElMessageBox } from 'element-plus';

import { useAppArea } from '#/compliance/app-area';
import ComplianceDrawer from '#/compliance/components/ComplianceDrawer.vue';
import {
  complianceDrawerKey,
  createComplianceDrawer,
} from '#/compliance/panel-coordinator';
import { complianceUnifiedKey } from '#/compliance/unified';
import { useUnifiedAiReview } from '#/compliance/use-unified-ai';
import AdvancedSettingsPanel from '#/components/AdvancedSettingsPanel/index.vue';
import { isAdvancedConfigItem } from '#/utils/advanced-config';

import SubmitFormItem from './SubmitFormItem.vue';

interface FormItemConfig {
  [key: string]: any;
}

const props = withDefaults(
  defineProps<{
    /** 高级设置面板是否默认展开 */
    advancedDefaultExpanded?: boolean;
    /** 是否按 isAdvancedConfig 将表单项拆分为基础配置与高级设置 */
    advancedGrouping?: boolean;
    /** 高级设置面板标题 */
    advancedTitle?: string;
    /** 合规检测使用的应用 id；缺省时取自 baseForm.appId */
    appId?: number | string;
    baseForm?: Record<string, any>;
    columns?: FormItemConfig[];
    /** 是否开启内容合规检测，默认关闭；仅内容提交类表单显式开启 */
    compliance?: boolean;
    dateFormat?: string;
    /** 入口标识，随合规反馈回传 */
    entry?: string;
    formLayout?: Record<string, any> | string;
    labelWidth?: string;
    /** 投放平台名；显式传入优先于 appId 反查，用于内容合规的规则域路由 */
    platform?: string;
    rules?: Record<string, any>;
    valueFormat?: string;
  }>(),
  {
    appId: '',
    baseForm: () => ({}),
    columns: () => [],
    compliance: false,
    rules: () => ({}),
    dateFormat: 'YYYY-MM-DD',
    entry: '',
    valueFormat: 'YYYY-MM-DD',
    formLayout: 'horizontal',
    labelWidth: '',
    platform: '',
    advancedGrouping: false,
    advancedTitle: '高级设置',
    advancedDefaultExpanded: false,
  },
);

const baseForm = computed(() => props.baseForm);

/** 页面级合规上下文优先复用（如批量操作整页共用一个抽屉），否则按表单独立创建 */
const providedDrawer = inject(complianceDrawerKey, null);
const ownsComplianceDrawer = props.compliance && !providedDrawer;
const complianceDrawer = props.compliance
  ? (providedDrawer ?? createComplianceDrawer())
  : null;
if (props.compliance) {
  provide(complianceDrawerKey, complianceDrawer);
}

/**
 * 投放平台名：优先用显式传入的值，其次由 appId 反查应用名，
 * 反查不到时退回表单里已保存的应用名。都取不到则为空，由合规侧提示未指定。
 */
const platformName = computed(() => {
  if (props.platform) return props.platform;
  const appId = baseForm.value?.appId;
  if (appId !== undefined && appId !== null && appId !== '') {
    const appColumn = props.columns.find((column) => column.prop === 'appId');
    const option = appColumn?.options?.find(
      (item: Record<string, any>) => String(item.id) === String(appId),
    );
    if (option?.applicationName) return option.applicationName;
  }
  const saved = baseForm.value?.appName ?? baseForm.value?.applicationName;
  return typeof saved === 'string' ? saved : '';
});

/** 应用 id：显式传入优先，用于平台 AI_REVIEW 场景模型配置匹配与规则域路由 */
const appId = computed(() => {
  const raw =
    props.appId === undefined || props.appId === null || props.appId === ''
      ? baseForm.value?.appId
      : props.appId;
  return raw === undefined || raw === null || raw === '' ? '' : String(raw);
});

/** 未开启合规检测时不解析应用地区，避免无关表单拉取应用列表 */
const complianceAppId = computed(() => (props.compliance ? appId.value : ''));

/** 表单级统一 AI 复核：一次请求覆盖本表单所有内容字段 */
const complianceDomain = useAppArea(complianceAppId);
const providedUnifiedAi = inject(complianceUnifiedKey, null);
const unifiedAi =
  providedUnifiedAi ??
  useUnifiedAiReview(platformName, {
    appId,
    domain: complianceDomain,
  });
provide(complianceUnifiedKey, unifiedAi);

// 应用地区变化后旧复核结果失效，重置表单级状态
watch(complianceDomain, () => unifiedAi.reset());

const submitFormRef = ref<FormInstance>();
const advancedExpanded = ref(props.advancedDefaultExpanded);

const basicColumns = computed(() => {
  if (!props.advancedGrouping) return props.columns;
  return props.columns.filter((item) => !isAdvancedConfigItem(item));
});

const advancedColumns = computed(() => {
  if (!props.advancedGrouping) return [];
  return props.columns.filter((item) => isAdvancedConfigItem(item));
});

const resolvedFormLayout = computed(() => {
  if (typeof props.formLayout === 'object' && props.formLayout !== null) {
    return props.formLayout;
  }
  if (props.formLayout === 'vertical') {
    return { labelPosition: 'top' };
  }
  if (props.formLayout === 'inline') {
    return { inline: true };
  }

  return {};
});

watch(
  () => props.columns,
  (columns, oldColumns) => {
    if (columns !== oldColumns) {
      advancedExpanded.value = props.advancedDefaultExpanded;
    }
    initializeVariableNumberFields();
  },
  { deep: true, immediate: true },
);

watch(
  () => baseForm.value,
  () => {
    initializeVariableNumberFields();
  },
  { immediate: true },
);

watch(
  () => advancedColumns.value.length,
  (length) => {
    if (length === 0) {
      advancedExpanded.value = props.advancedDefaultExpanded;
    }
  },
);

async function validateFn() {
  try {
    await submitFormRef.value?.validate();
  } catch (error) {
    const invalidFields = getInvalidFields(error);
    const hasAdvancedError = advancedColumns.value.some((item) => {
      const prop = item?.prop;
      return (
        prop &&
        invalidFields &&
        Object.prototype.hasOwnProperty.call(invalidFields, prop)
      );
    });
    if (hasAdvancedError) {
      advancedExpanded.value = true;
      await nextTick();
    }
    return false;
  }
  return confirmComplianceGuide();
}

/**
 * 保存/提交前的一次性合规引导：说明词库已自动检测、可先做 AI 复核，且结果不阻断提交。
 * 每个浏览器会话只提示一次（由 unifiedAi 的 sessionStorage 标记控制）。
 */
async function confirmComplianceGuide(): Promise<boolean> {
  if (!props.compliance || unifiedAi.guideSeen.value) {
    return true;
  }
  unifiedAi.markGuideSeen();
  try {
    await ElMessageBox.confirm(
      $t('compliance.guideDialog.message'),
      $t('compliance.guideDialog.title'),
      {
        cancelButtonText: $t('compliance.guideDialog.cancel'),
        confirmButtonText: $t('compliance.guideDialog.confirm'),
        type: 'info',
      },
    );
    void unifiedAi.run();
    return false;
  } catch {
    return true;
  }
}

function getInvalidFields(error: unknown): Record<string, any> | undefined {
  if (!error || typeof error !== 'object') return undefined;
  const fields = (error as Record<string, any>).fields;
  if (fields && typeof fields === 'object') {
    return fields as Record<string, any>;
  }
  return error as Record<string, any>;
}

function reset() {
  submitFormRef.value?.resetFields();
  props.columns.forEach((el) => {
    if (!['', null, undefined].includes(el.defaultValue)) {
      baseForm.value[el.prop] = el.defaultValue;
    }
  });
  advancedExpanded.value = props.advancedDefaultExpanded;
}

function clearValidate(field?: string | string[]) {
  submitFormRef.value?.clearValidate(field);
}

function validateField(field: string) {
  submitFormRef.value?.validateField(field);
}

function normalizeInputNumberBound(
  value: unknown,
  fallback: number,
): null | number {
  if (value === null || value === undefined || value === '') return fallback;
  if (typeof value === 'number' && Number.isFinite(value)) return value;
  const n = Number(value);
  return Number.isFinite(n) ? n : fallback;
}

function initializeVariableNumberFields() {
  if (!props.columns?.length || !baseForm.value) return;
  props.columns.forEach((item) => {
    if (item.type !== 'variableNumber') return;
    const prop = item.prop;
    const modeProp = `${prop}_mode`;
    if (['', null, undefined].includes(baseForm.value[modeProp])) {
      baseForm.value[modeProp] = 'fixed';
    }
    const rawMain = baseForm.value[prop];
    if (typeof rawMain === 'string' && rawMain !== '') {
      const n = Number(rawMain);
      if (Number.isFinite(n)) baseForm.value[prop] = n;
    }
    if (['', null, undefined].includes(baseForm.value[`${prop}_min`])) {
      baseForm.value[`${prop}_min`] = item.min ?? 0;
    } else {
      baseForm.value[`${prop}_min`] = normalizeInputNumberBound(
        baseForm.value[`${prop}_min`],
        item.min ?? 0,
      );
    }
    if (['', null, undefined].includes(baseForm.value[`${prop}_max`])) {
      baseForm.value[`${prop}_max`] = item.max ?? 999_999;
    } else {
      baseForm.value[`${prop}_max`] = normalizeInputNumberBound(
        baseForm.value[`${prop}_max`],
        item.max ?? 999_999,
      );
    }
    if (['', null, undefined].includes(baseForm.value[`${prop}_initial`])) {
      baseForm.value[`${prop}_initial`] = item.min ?? 0;
    } else {
      baseForm.value[`${prop}_initial`] = normalizeInputNumberBound(
        baseForm.value[`${prop}_initial`],
        item.min ?? 0,
      );
    }
    if (['', null, undefined].includes(baseForm.value[`${prop}_step`])) {
      baseForm.value[`${prop}_step`] = item.step ?? 1;
    } else {
      baseForm.value[`${prop}_step`] = normalizeInputNumberBound(
        baseForm.value[`${prop}_step`],
        item.step ?? 1,
      );
    }
  });
}

function handleVariableNumberModeChange(item: FormItemConfig, mode: string) {
  const prop = item.prop;
  baseForm.value[`${prop}_mode`] = mode;
  initializeVariableNumberFields();
  clearValidate([prop]);
}

defineExpose({
  clearValidate,
  reset,
  unifiedAi,
  validateField,
  validateFn,
});
</script>

<template>
  <el-form
    ref="submitFormRef"
    :model="baseForm"
    :rules="rules"
    class="submit-form"
    :label-width="labelWidth"
    v-bind="resolvedFormLayout"
  >
    <Teleport to="body">
      <ComplianceDrawer v-if="ownsComplianceDrawer" />
    </Teleport>

    <SubmitFormItem
      v-for="(item, index) in basicColumns"
      :key="item.prop || item.slot"
      :item="item"
      :base-form="baseForm"
      :compliance="props.compliance"
      :compliance-order="index"
      :date-format="dateFormat"
      :entry="props.entry"
      :platform="platformName"
      :value-format="valueFormat"
      @clear-validate="clearValidate"
      @mode-change="handleVariableNumberModeChange"
      @validate-field="validateField"
    >
      <template
        v-for="(_, slotName) in $slots"
        :key="slotName"
        #[slotName]="slotProps"
      >
        <slot :name="slotName" v-bind="slotProps || {}"></slot>
      </template>
    </SubmitFormItem>

    <AdvancedSettingsPanel
      v-if="advancedColumns.length > 0"
      v-model:expanded="advancedExpanded"
      :title="advancedTitle"
    >
      <SubmitFormItem
        v-for="(item, index) in advancedColumns"
        :key="item.prop || item.slot"
        :item="item"
        :base-form="baseForm"
        :compliance="props.compliance"
        :compliance-order="basicColumns.length + index"
        :date-format="dateFormat"
        :entry="props.entry"
        :platform="platformName"
        :value-format="valueFormat"
        @clear-validate="clearValidate"
        @mode-change="handleVariableNumberModeChange"
        @validate-field="validateField"
      >
        <template
          v-for="(_, slotName) in $slots"
          :key="slotName"
          #[slotName]="slotProps"
        >
          <slot :name="slotName" v-bind="slotProps || {}"></slot>
        </template>
      </SubmitFormItem>
    </AdvancedSettingsPanel>
  </el-form>
</template>

<style scoped>
.submit-form :deep(.el-input-number),
.submit-form :deep(.el-date-editor) {
  width: 100%;
}

.submit-form :deep(.el-form-item__content) {
  flex: 1;
  min-width: 0;
}

.submit-form :deep(.el-cascader) {
  width: 100%;
}

.submit-form :deep(.el-cascader .el-input) {
  width: 100%;
}

.submit-form :deep(.el-select-dropdown__item) {
  height: auto;
  min-height: 34px;
  padding-top: 4px;
  padding-bottom: 4px;
  line-height: 1.3;
}
</style>
