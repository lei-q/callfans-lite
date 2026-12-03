<script lang="ts" setup>
import type { DynamicFormColumnCtx } from '#/components/TaskForm/taskFormDynamicColumns';

import { computed, markRaw, nextTick, reactive, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { useVbenForm } from '#/adapter/form';
import AdvancedSettingsPanel from '#/components/AdvancedSettingsPanel/index.vue';
import {
  fetchDynamicFormColumns,
  formatDynamicFormFieldValue,
  normalizeElInputNumberValue,
} from '#/components/TaskForm/taskFormDynamicColumns';
import { useDictStore } from '#/store';
import { columnsToAdvancedFieldNames, columnsToSchema } from '#/utils/form-adapter';

import { columns as baseColumnsFn } from './config';

const props = withDefaults(
  defineProps<{
    /** 应用功能「业务场景」筛选（后端枚举 PROJECT_BUSINESS 编码）；不传则不过滤 */
    bizTypes?: string[];
    /** 只读态：禁用所有表单字段（含 variableNumber 的模式切换等） */
    disabled?: boolean;
  }>(),
  { bizTypes: undefined, disabled: false },
);

const emit = defineEmits<{
  'update:programCategory': [v: string];
}>();

const dictStore = useDictStore();
const otherColumns = ref<any[]>([]);
const advancedExpanded = ref(false);

/** 动态列中标记为高级设置的字段名 */
const advancedFieldNames = computed(() =>
  columnsToAdvancedFieldNames(otherColumns.value),
);

const advancedWrapper = markRaw(AdvancedSettingsPanel);
const advancedWrapperProps = computed(() => ({
  expanded: advancedExpanded.value,
  title: $t('dispatchCenter.taskForm.advancedSettings'),
  'onUpdate:expanded': (expanded: boolean) => {
    advancedExpanded.value = expanded;
  },
}));

/** appId 字段是否禁用（由 EventFormDrawer 通过 setAppIdDisabled 控制） */
const appIdDisabled = ref(false);

/** 编辑回显时暂存的动态字段值（setValues 时暂存，onProgramIdChange 完成后应用） */
const pendingSetValues = ref<Record<string, any> | null>(null);

// ---- Dynamic context for fetchDynamicFormColumns ----
const formValuesRef = ref<Record<string, any>>({});
const dynamicCtx = computed<DynamicFormColumnCtx>(() => ({
  dictInfo: dictStore.dictInfo as Record<string, any>,
  submitData: formValuesRef,
  t: (key: string) => String($t(key as any)),
}));

// ---- Base columns from config（注入字段级 onChange）----
const baseColumns = computed(() => {
  const cols = baseColumnsFn((...args: any[]) => $t(...args));
  const bizTypes = props.bizTypes;
  const bizParams = bizTypes?.length ? { bizTypes } : {};
  return cols.map((col: any) => {
    const fieldProps = { ...col.componentProps };

    if (col.fieldName === 'appId') {
      fieldProps.disabled = appIdDisabled.value;
      fieldProps.onChange = () => {
        // appId 变化 → 清空 programId 及动态列
        formApi.setFieldValue('programId', undefined);
        onProgramIdChange(undefined);
      };
    }

    if (col.fieldName === 'programId') {
      fieldProps.params = {
        applicationStatus: 0,
        systemConfig: 1,
        ...bizParams,
      };
      fieldProps.onChange = (val: any) => {
        // programId 变化 → 加载动态列
        onProgramIdChange(val);
      };
      // 保持原有查询参数（appId），仅补充业务场景 bizTypes；后端已将 appId 兼容为应用 id
      col.dependencies = {
        componentProps: (values: Record<string, any>) => ({
          params: values.appId
            ? {
                applicationStatus: 0,
                appId: values.appId,
                systemConfig: 1,
                ...bizParams,
              }
            : {
                applicationStatus: 0,
                systemConfig: 1,
                ...bizParams,
              },
        }),
        triggerFields: ['appId'],
      };
    }

    return { ...col, componentProps: fieldProps };
  });
});

// ---- Columns → VbenForm schema ----
// 旧格式（type/prop）通过 columnsToSchema → convertOldRulesToVben 处理，
// 保留 required + regex 等完整校验规则
function columnsToVbenSchema(cols: any[]) {
  return cols.flatMap((col: any) => {
    // VbenForm 原生 schema 格式（有 component/fieldName）→ 直通
    if (col.component && col.fieldName) {
      const schema: Record<string, any> = {
        component: col.component,
        componentProps: { ...col.componentProps },
        fieldName: col.fieldName,
        label: col.label,
        rules: col.rules,
      };
      if (col.defaultValue !== undefined)
        schema.defaultValue = col.defaultValue;
      if (col.dependencies) schema.dependencies = col.dependencies;
      return [schema];
    }
    // 旧格式（有 type/prop）→ 委托 columnsToSchema 转换
    // columnsToSchema 内部通过 convertOldRulesToVben 正确处理 required + regex 等校验
    if (col.type === 'customInput' || col.show === false) return [];
    return columnsToSchema([col]);
  });
}

// Reactive schema: base + dynamic, dynamic columns inserted after programId
const allSchema = computed(() => {
  const base = columnsToVbenSchema(baseColumns.value);
  const dyn = columnsToVbenSchema(otherColumns.value);
  const idx = base.findIndex((s: any) => s.fieldName === 'programId');
  if (idx >= 0) {
    return [...base.slice(0, idx + 1), ...dyn, ...base.slice(idx + 1)];
  }
  return [...base, ...dyn];
});

// ---- VbenForm ----
const formOptions = reactive({
  schema: allSchema,
  layout: 'horizontal',
  commonConfig: {
    labelWidth: 100,
    componentProps: { class: 'w-full' },
  },
  showDefaultActions: false,
  handleValuesChange: (values) => {
    formValuesRef.value = { ...values };
  },
});
const [TaskFormComp, formApi] = useVbenForm(formOptions);

// 只读态：禁用所有表单项（保留控件展示，按钮/模式切换一并禁用）
watch(
  () => props.disabled,
  (disabled) => {
    formApi.setState({ commonConfig: { disabled } });
  },
  { immediate: true },
);

// 监听 allSchema 变化，手动同步到 form（绕过 reactive 包裹 computed ref 的潜在 watch 失效问题）
watch(allSchema, (newSchema) => {
  formApi.setState({ schema: [...newSchema] });
});

// ---- programId change handler ----
async function onProgramIdChange(programId: any) {
  if (!programId) {
    // 清空 programId 时清除所有旧动态字段值
    advancedExpanded.value = false;
    await clearDynamicFieldValues();
    otherColumns.value = [];
    await formApi.resetValidate();
    emit('update:programCategory', '');
    return;
  }
  try {
    const dyn = await fetchDynamicFormColumns(programId, dynamicCtx.value);

    // 构建统一的值更新映射：先标记旧动态字段为 undefined，
    // 再用新 API 默认值覆盖（同名字段以后者为准），
    // 确保切换 programId 后不会残留上一轮的动态字段内容
    const valueUpdates: Record<string, any> = {};
    otherColumns.value.forEach((col: any) => {
      valueUpdates[col.prop] = undefined;
      // 清除旧 variableNumber 的子字段，避免切换 programId 后残留
      if (col?.type === 'variableNumber' && col.prop) {
        valueUpdates[`${col.prop}_mode`] = undefined;
        valueUpdates[`${col.prop}_min`] = undefined;
        valueUpdates[`${col.prop}_max`] = undefined;
        valueUpdates[`${col.prop}_initial`] = undefined;
        valueUpdates[`${col.prop}_step`] = undefined;
      }
    });

    const newDefaults: Record<string, any> = {};
    dyn.forEach((el: any) => {
      if (el.defaultValue !== undefined) {
        const val = formatDynamicFormFieldValue(el.defaultValue, el.type);
        el.defaultValue = val; // 写入 schema 默认值，避免字段初始化时触发必填校验
        valueUpdates[el.prop] = val;
        newDefaults[el.prop] = val;
      } else {
        // 无默认值的新字段也需显式标记，防止旧值残留
        valueUpdates[el.prop] = undefined;
      }
    });

    // 编辑回显：将 pendingSetValues 合并到动态列的 defaultValue 中，
    // 确保 schema 创建时自带正确默认值，避免后续 setState 触发校验
    if (pendingSetValues.value) {
      dyn.forEach((el: any) => {
        if (pendingSetValues.value![el.prop] != null) {
          el.defaultValue = pendingSetValues.value![el.prop];
          valueUpdates[el.prop] = pendingSetValues.value![el.prop];
          // 从 newDefaults 中移除（不再需要单独 setValues）
          delete newDefaults[el.prop];
        }
        // variableNumber 子字段回显：_mode 原样、其余数值归一化
        if (el.type === 'variableNumber' && el.prop) {
          const modeKey = `${el.prop}_mode`;
          if (pendingSetValues.value![modeKey] !== undefined) {
            valueUpdates[modeKey] = pendingSetValues.value![modeKey];
          }
          for (const suffix of ['_min', '_max', '_initial', '_step']) {
            const key = `${el.prop}${suffix}`;
            if (pendingSetValues.value![key] !== undefined) {
              valueUpdates[key] = normalizeElInputNumberValue(
                pendingSetValues.value![key],
              );
            }
          }
        }
      });
      pendingSetValues.value = null;
    }

    // 为 variableNumber 字段播种子字段默认值（未回显时使用 API 默认 / min / max / step）
    dyn.forEach((el: any) => {
      if (el.type !== 'variableNumber' || !el.prop) return;
      const prop = el.prop;
      const defaults: Record<string, any> = {
        [`${prop}_mode`]: 'fixed',
        [`${prop}_min`]: el.min ?? 0,
        [`${prop}_max`]: el.max ?? 999_999,
        [`${prop}_initial`]: el.min ?? 0,
        [`${prop}_step`]: el.step ?? 1,
      };
      Object.entries(defaults).forEach(([key, val]) => {
        if (valueUpdates[key] === undefined) valueUpdates[key] = val;
      });
    });

    otherColumns.value = dyn;
    advancedExpanded.value = false;

    // VbenForm 的 useFormInitial 仅在挂载时读取 defaultValue，
    // 动态追加的 schema 需手动注入默认值（含清除旧值）
    if (Object.keys(valueUpdates).length > 0) {
      await nextTick();
      await formApi.setValues(valueUpdates, false);
    }
    // 清除 schema 切换过程中可能触发的残留校验提示
    await formApi.resetValidate();
  } catch (error) {
    console.error('[TaskForm] onProgramIdChange 异常:', error);
    otherColumns.value = [];
  }
  const ref = formApi.getFieldComponentRef('programId');
  if (ref) {
    const options = (ref as any)?.getOptions?.() ?? [];
    const selected = options.find((t: any) => t.value === programId);
    emit(
      'update:programCategory',
      selected?.programCategory || selected?.label || '',
    );
  }
}

/** 清除当前所有动态字段值：base 字段保留原值，其余字段设 undefined 防止残留 */
async function clearDynamicFieldValues() {
  const allValues = await formApi.getValues();
  const baseFieldNames = new Set(
    baseColumnsFn((...args: any[]) => $t(...args))
      .map((c: any) => c.fieldName || c.prop)
      .filter(Boolean),
  );
  const clearMap: Record<string, any> = {};
  for (const key of Object.keys(allValues)) {
    clearMap[key] = baseFieldNames.has(key) ? allValues[key] : undefined;
  }
  await nextTick();
  await formApi.setValues(clearMap, false);
}

// ---- variableNumber 子字段解析（对齐旧 components/TaskForm 的 compactVariableNumberPayload）----
function generateVariableNumberByRange(
  minRaw: unknown,
  maxRaw: unknown,
  col: Record<string, any> = {},
) {
  const min = Number(minRaw);
  const max = Number(maxRaw);
  if (!Number.isFinite(min) || !Number.isFinite(max)) return maxRaw;
  if (min >= max) return min;

  const precision = Number.isFinite(Number(col?.precision))
    ? Number(col.precision)
    : 0;
  const scale = 10 ** Math.max(0, precision);
  const minInt = Math.round(min * scale);
  const maxInt = Math.round(max * scale);
  if (minInt >= maxInt) return Number((minInt / scale).toFixed(precision));

  const stepRaw = Number(col?.step);
  const stepInt =
    Number.isFinite(stepRaw) && stepRaw > 0 ? Math.round(stepRaw * scale) : 1;
  const safeStep = stepInt > 0 ? stepInt : 1;

  const span = maxInt - minInt;
  const slots = Math.floor(span / safeStep);
  if (slots <= 0) {
    return Number((minInt / scale).toFixed(precision));
  }
  const hit = Math.floor(Math.random() * (slots + 1));
  const valueInt = minInt + hit * safeStep;
  const clamped = Math.min(valueInt, maxInt);
  return Number((clamped / scale).toFixed(precision));
}

/**
 * 按 mode 把 variableNumber 的最终值解析回 `prop`（保留子字段，对齐旧 TaskForm 行为）。
 * - range      → 在 [min, max] 内随机取一个值
 * - increment  → initial + step
 * - fixed      → 保持 `prop` 不变
 */
function compactVariableNumberPayload(data: Record<string, any>) {
  otherColumns.value.forEach((col: any) => {
    if (col?.type !== 'variableNumber' || !col.prop) return;
    const prop = col.prop;
    const mode = data[`${prop}_mode`] || 'fixed';
    if (mode === 'range') {
      data[prop] = generateVariableNumberByRange(
        data[`${prop}_min`],
        data[`${prop}_max`],
        col,
      );
    } else if (mode === 'increment') {
      const initial = Number(data[`${prop}_initial`] ?? 0);
      const step = Number(data[`${prop}_step`] ?? 0);
      data[prop] = initial + step;
    }
  });
  return data;
}

// ---- Business logic ----
async function validate() {
  const { valid, errors } = await formApi.validate();
  if (!valid && errors) {
    const hasAdvancedError = advancedFieldNames.value.some((name) =>
      Object.prototype.hasOwnProperty.call(errors, name),
    );
    if (hasAdvancedError) {
      advancedExpanded.value = true;
      await nextTick();
    }
  }
  return valid;
}
async function getValues() {
  const { appId, programId, ...values } = await formApi.getValues();
  // 按 mode 解析 variableNumber 最终值（保留子字段，对齐旧 TaskForm 行为）
  const taskData = compactVariableNumberPayload(values);
  return { appId, programId, taskData };
}
async function setValues(d: Record<string, any>) {
  // 接受 taskData 包装格式或直接字段格式
  const data = d.taskData ?? d;
  // 保存动态字段值，待 onProgramIdChange 加载动态列后应用
  const { appId, programId, executeCycle, ...dynamicFields } = data;
  if (Object.keys(dynamicFields).length > 0 && programId != null) {
    pendingSetValues.value = dynamicFields;
  }
  formApi.updateSchema([
    {
      fieldName: 'programId',
      componentProps: {
        params: {
          applicationStatus: 0,
          systemConfig: 1,
          appId,
          ...(props.bizTypes?.length ? { bizTypes: props.bizTypes } : {}),
        },
      },
    },
  ]);
  await formApi.setValues(data, false);
  await formApi.resetValidate();
}
async function reset() {
  await clearDynamicFieldValues();
  otherColumns.value = [];
  advancedExpanded.value = false;
  pendingSetValues.value = null;
  // 强制重设 schema 为仅有 base 列，确保残留的动态字段值被清除
  formApi.setState({ schema: columnsToVbenSchema(baseColumns.value) });
  await nextTick();
  await formApi.resetForm();
  emit('update:programCategory', '');
}

defineExpose({
  validate,
  getValues,
  setValues,
  reset,
  loadProgramColumns: onProgramIdChange,
  setAppIdDisabled(disabled: boolean) {
    appIdDisabled.value = disabled;
  },
});
</script>

<template>
  <TaskFormComp
    class="task-submit-form"
    :advanced-field-names="advancedFieldNames"
    :advanced-wrapper="advancedWrapper"
    :advanced-wrapper-props="advancedWrapperProps"
  />
</template>

<style lang="scss" scoped>
.task-submit-form {
  width: 100%;
}
</style>
