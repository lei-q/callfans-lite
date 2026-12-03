<script lang="ts" setup>
import { inject, onMounted, ref, type Ref } from 'vue';
import { $t } from '@vben/locales';
import { useVbenForm } from '#/adapter/form';
import { useDictStore } from '#/store';

const dictStore = useDictStore();

/** 从父组件注入时间轴锁定状态 */
const isTimelineLocked = inject<Ref<boolean>>('isTimelineLocked', ref(false));

const [Form, formApi] = useVbenForm({
  schema: [
    {
      component: 'InputNumber',
      fieldName: 'actionFailureRate',
      defaultValue: 20,
      label: $t('dispatchCenter.eventForm.actionFailureRate'),
      componentProps: {
        min: 1,
        max: 99999999,
        step: 1,
        placeholder: $t('dispatchCenter.eventForm.enterThreshold'),
        controlsPosition: 'right',
        disabled: isTimelineLocked,
      },
      renderComponentContent: () => ({
        suffix: () => '%',
      }),
    },
    {
      component: 'Select',
      fieldName: 'blockStrategy',
      label: $t('dispatchCenter.eventForm.blockStrategy'),
      defaultValue: 'GLOBAL_PAUSE',
      componentProps: {
        options: [],
        labelKey: 'content',
        valueKey: 'name',
        disabled: isTimelineLocked,
      },
    },
    {
      component: 'Switch',
      fieldName: 'deviceExclusion',
      label: $t('dispatchCenter.eventForm.deviceExclusion'),
      defaultValue: true,
      componentProps: {
        disabled: isTimelineLocked,
      },
    },
  ],
  showDefaultActions: false,
});
async function validate() {
  const { valid } = await formApi.validate();
  return valid;
}
async function getValues() {
  const { actionFailureRate, blockStrategy, deviceExclusion } =
    await formApi.getValues();
  return { actionFailureRate, blockStrategy, deviceExclusion };
}
async function reset() {
  await formApi.resetForm();
}
function setValues(d: Record<string, any>) {
  formApi.setValues(
    {
      actionFailureRate: d.actionFailureRate ?? 20,
      blockStrategy: d.blockStrategy || 'GLOBAL_PAUSE',
      deviceExclusion: d.deviceExclusion ?? true,
    },
    false,
  );
}
defineExpose({ validate, getValues, reset, setValues });

onMounted(() => {
  formApi.updateSchema([
    {
      fieldName: 'blockStrategy',
      componentProps: { options: dictStore.getDictOptions('BLOCK_STRATEGY') },
    },
  ]);
});
</script>

<template>
  <div>
    <el-divider content-position="left">{{
      $t('dispatchCenter.eventForm.riskControl')
    }}</el-divider>
    <Form />
  </div>
</template>
