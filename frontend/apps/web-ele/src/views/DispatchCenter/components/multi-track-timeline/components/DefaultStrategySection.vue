<script lang="ts" setup>
import { h, inject, onMounted, ref, type Ref } from 'vue';
import { $t } from '@vben/locales';
import { useVbenForm, z } from '#/adapter/form';
import { useDictStore } from '#/store';

const dictStore = useDictStore();
/** 从父组件注入时间轴锁定状态，锁定时禁用所有表单字段 */
const isTimelineLocked = inject<Ref<boolean>>('isTimelineLocked', ref(false));

const [Form, formApi] = useVbenForm({
  schema: [
    // {
    //   component: 'Select',
    //   fieldName: 'eventMode',
    //   label: $t('dispatchCenter.eventForm.eventMode'),
    //   defaultValue: 'ONE_TIME_TASK',
    //   componentProps: {
    //     options: [],
    //     labelKey: 'content',
    //     valueKey: 'name',
    //     placeholder: $t('dispatchCenter.eventForm.select'),
    //     clearable: true,
    //     disabled: isTimelineLocked,
    //   },
    // },
    {
      component: 'Select',
      fieldName: 'entryRhythm',
      label: $t('dispatchCenter.eventForm.entryRhythm'),
      defaultValue: 'S_SHAPE',
      componentProps: {
        options: [],
        labelKey: 'content',
        valueKey: 'name',
        disabled: isTimelineLocked,
      },
    },
    {
      component: 'Select',
      fieldName: 'exitRhythm',
      label: $t('dispatchCenter.eventForm.exitRhythm'),
      defaultValue: 'NATURAL_DECAY',
      componentProps: {
        options: [],
        labelKey: 'content',
        valueKey: 'name',
        disabled: isTimelineLocked,
      },
    },
    // {
    //   component: 'Select',
    //   fieldName: 'entryMode',
    //   label: $t('dispatchCenter.eventForm.entryMode'),
    //   defaultValue: 'NATURAL_ENTRY',
    //   componentProps: {
    //     options: [],
    //     labelKey: 'content',
    //     valueKey: 'name',
    //     disabled: isTimelineLocked,
    //   },
    // },
    {
      component: 'Select',
      fieldName: 'operationFrequency',
      label: $t('dispatchCenter.eventForm.operationFrequency'),
      defaultValue: 'MED_FREQ',
      componentProps: {
        options: [],
        labelKey: 'content',
        valueKey: 'name',
        disabled: isTimelineLocked,
        onChange: (v: any) => {
          if (v !== 'CUSTOM') {
            formApi.setValues({ customOperationFrequency: null });
          }
        },
      },
    },
    {
      component: 'InputNumberScope',
      fieldName: 'customOperationFrequency',
      label: $t('dispatchCenter.eventForm.customOperationFrequency'),
      defaultValue: null,
      dependencies: {
        show(values) {
          return values.operationFrequency === 'CUSTOM';
        },
        required(values) {
          return values.operationFrequency === 'CUSTOM';
        },
        rules(values) {
          if (values.operationFrequency === 'CUSTOM') {
            return z
              .array(z.number().nullable())
              .length(2)
              .refine(
                (arr) =>
                  arr[0] != null &&
                  arr[1] != null &&
                  arr[0] >= 1 &&
                  arr[1] >= 1,
                $t('dispatchCenter.eventForm.enterInterval'),
              );
          }
          return null;
        },
        triggerFields: ['operationFrequency'],
      },
      componentProps: {
        min: 1,
        max: 99999999,
        step: 1,
        controlsPosition: 'right',
        placeholderMin: $t('dispatchCenter.eventForm.minValue'),
        placeholderMax: $t('dispatchCenter.eventForm.maxValue'),
        disabled: isTimelineLocked,
      },
      // 通过 renderComponentContent 为每个 el-input-number 设置 suffix 插槽
      renderComponentContent: () => ({ suffix: () => h('span', {}, 'S') }),
    },
    // {
    //   component: 'Select',
    //   fieldName: 'simulationBehavior',
    //   label: $t('dispatchCenter.eventForm.simulationBehavior'),
    //   defaultValue: 'SMART_STAY',
    //   componentProps: {
    //     options: [],
    //     labelKey: 'content',
    //     valueKey: 'name',
    //     disabled: isTimelineLocked,
    //   },
    // },
  ],
  showDefaultActions: false,
});

onMounted(() => {
  formApi.updateSchema([
    // {
    //   fieldName: 'eventMode',
    //   componentProps: { options: dictStore.getDictOptions('EVENT_MODE') },
    // },
    {
      fieldName: 'entryRhythm',
      componentProps: { options: dictStore.getDictOptions('ENTRY_RHYTHM') },
    },
    {
      fieldName: 'exitRhythm',
      componentProps: { options: dictStore.getDictOptions('EXIT_RHYTHM') },
    },
    // {
    //   fieldName: 'entryMode',
    //   componentProps: { options: dictStore.getDictOptions('ENTRY_MODE') },
    // },
    {
      fieldName: 'operationFrequency',
      componentProps: {
        options: dictStore.getDictOptions('OPERATION_FREQUENCY'),
      },
    },
    // {
    //   fieldName: 'simulationBehavior',
    //   componentProps: {
    //     options: dictStore.getDictOptions('SIMULATION_BEHAVIOR'),
    //   },
    // },
  ]);
});

async function validate(): Promise<boolean> {
  const { valid } = await formApi.validate();
  return valid;
}
async function getValues() {
  const {
    // eventMode,
    entryRhythm,
    exitRhythm,
    // entryMode,
    operationFrequency,
    customOperationFrequency,
    // simulationBehavior,
  } = await formApi.getValues();
  // 表单返回 [min, max] 数组 → 转为 "min-max" 字符串
  const freqStr =
    Array.isArray(customOperationFrequency) &&
    customOperationFrequency.length === 2 &&
    customOperationFrequency[0] != null &&
    customOperationFrequency[1] != null
      ? `${customOperationFrequency[0]}-${customOperationFrequency[1]}`
      : undefined;
  return {
    // eventMode,
    entryRhythm,
    exitRhythm,
    // entryMode,
    operationFrequency,
    customOperationFrequency: freqStr,
    // simulationBehavior,
  };
}
async function reset() {
  await formApi.resetForm();
}
function setValues(d: Record<string, any>) {
  // customOperationFrequency: "1-2" 字符串 → [1, 2] 数组（表单 InputNumberScope 格式）
  let freqArr: [number | null, number | null] | null = null;
  if (
    typeof d.customOperationFrequency === 'string' &&
    d.customOperationFrequency.includes('-')
  ) {
    const parts = d.customOperationFrequency.split('-');
    freqArr = [Number(parts[0]), Number(parts[1])];
  } else if (d.customIntervalMin != null || d.customIntervalMax != null) {
    // 兼容旧数据格式
    freqArr = [d.customIntervalMin ?? null, d.customIntervalMax ?? null];
  } else if (d.customOperationFrequency != null) {
    freqArr = d.customOperationFrequency as any;
  }

  formApi.setValues(
    {
      // eventMode: d.eventMode || 'ONE_TIME_TASK',
      entryRhythm: d.entryRhythm || 'S_SHAPE',
      exitRhythm: d.exitRhythm || 'NATURAL_DECAY',
      // entryMode: d.entryMode || 'NATURAL_ENTRY',
      operationFrequency: d.operationFrequency || 'MED_FREQ',
      customOperationFrequency: freqArr,
      // simulationBehavior: d.simulationBehavior || 'SMART_STAY',
    },
    false,
  );
}
defineExpose({ validate, getValues, reset, setValues });
</script>

<template>
  <div>
    <el-divider content-position="left">{{
      $t('dispatchCenter.eventForm.defaultStrategy')
    }}</el-divider>
    <Form />
  </div>
</template>

<style lang="scss" scoped></style>
