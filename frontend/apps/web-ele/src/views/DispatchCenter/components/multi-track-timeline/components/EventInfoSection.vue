<script lang="ts" setup>
import { $t } from '@vben/locales';
import { useVbenForm, z } from '#/adapter/form';

const props = withDefaults(defineProps<{ disabled?: boolean }>(), {
  disabled: false,
});

const [Form, formApi] = useVbenForm({
  schema: [
    {
      component: 'Input',
      fieldName: 'eventName',
      label: $t('dispatchCenter.eventForm.eventName'),
      rules: z
        .string()
        .min(1, $t('dispatchCenter.eventForm.enterEventName'))
        .max(30, $t('dispatchCenter.eventForm.nameMaxHint')),
      componentProps: {
        disabled: props.disabled,
        maxlength: 30,
        'show-word-limit': true,
        placeholder: $t('dispatchCenter.eventForm.enterEventName'),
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
  const { eventName } = await formApi.getValues();
  return { eventName };
}
async function reset() {
  await formApi.resetForm();
}
function setValues(d: Record<string, any>) {
  formApi.setValues({ eventName: d.eventName ?? '' }, false);
}
defineExpose({ validate, getValues, reset, setValues });
</script>

<template>
  <Form />
</template>
