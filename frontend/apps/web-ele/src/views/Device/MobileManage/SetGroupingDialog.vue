<script lang="ts" setup>
import { ref } from 'vue';

import { $t } from '@vben/locales';
import { useVbenModal } from '@vben/common-ui';
import { ElInput, ElMessage } from 'element-plus';
import { useVbenForm, z } from '#/adapter/form';
import { addSuiteDeviceApi, type SuiteDeviceAddParams } from '#/api';

import type { DeviceRow, SuiteOption } from './mobile-manage-table-config';

type FormValues = {
  suiteName?: string;
  suiteDesc?: string;
};

const emit = defineEmits<{
  (event: 'success'): void;
}>();

const submitting = ref(false);
const mobiles = ref<DeviceRow[]>([]);
const suiteList = ref<SuiteOption[]>([]);
const successCodes = new Set([200]);

/** 记录当前选中的已有分组（提交时按名称关联 suiteId） */
const selectedSuite = ref<
  { name: string; id: number; suiteDesc?: string } | undefined
>();

function getDefaultValues(): Required<
  Pick<FormValues, 'suiteName' | 'suiteDesc'>
> {
  return {
    suiteName: '',
    suiteDesc: '',
  };
}

const [Form, formApi] = useVbenForm({
  handleSubmit: onSubmit,
  showDefaultActions: false,
  commonConfig: {
    labelWidth: 110,
  },
  schema: [
    {
      component: 'GroupAutocomplete',
      fieldName: 'suiteName',
      label: $t('mobileManage.groupName'),
      rules: z.string().min(1, $t('mobileManage.pleaseInputGroupName')),
      componentProps: () => ({
        labelField: 'suiteName',
        valueField: 'suiteName',
        options: suiteList.value,
        clearable: true,
        triggerOnFocus: true,
        onSelect: async (item: any) => {
          const suiteName = item?.value ?? '';
          selectedSuite.value =
            item?.id != null
              ? { name: suiteName, id: item.id, suiteDesc: item.suiteDesc }
              : undefined;
          await formApi.setValues({
            suiteName,
            suiteDesc: item?.suiteDesc ?? '',
          });
        },
        onChange: async (value: string | number) => {
          const suiteName = value ?? '';
          // 选中建议后 change 也会触发，此时保留 selectedSuite 与描述；
          // 手动输入 / 清空时值不一致，重置选中态并清空描述
          if (selectedSuite.value?.name !== suiteName) {
            selectedSuite.value = undefined;
            await formApi.setValues({ suiteDesc: '' });
          }
        },
      }),
    },
    {
      // 这里直接使用 ElInput，避免依赖 vben 内部 componentMap 注册情况
      component: ElInput,
      fieldName: 'suiteDesc',
      label: $t('mobileManage.groupDesc'),
      componentProps: {
        type: 'textarea',
        rows: 3,
        maxlength: 200,
        showWordLimit: true,
        placeholder: $t('mobileManage.pleaseInput'),
      },
    },
  ],
});

const [Modal, modalApi] = useVbenModal({
  title: $t('mobileManage.groupTitle'),
  class: 'w-[700px]',
  closeOnClickModal: false,
  onCancel() {
    modalApi.close();
  },
  onConfirm: async () => {
    await formApi.validateAndSubmitForm();
  },
  onOpenChange: async (isOpen) => {
    if (isOpen) {
      selectedSuite.value = undefined;
      await formApi.resetForm();
      await formApi.setValues(getDefaultValues());
      return;
    }
    await formApi.resetForm();
    mobiles.value = [];
  },
});

async function onSubmit(values: FormValues) {
  if (submitting.value) return;
  if (!mobiles.value.length) {
    ElMessage.warning($t('mobileManage.pleaseSelectDevice'));
    return;
  }

  submitting.value = true;
  modalApi.lock();

  try {
    const suiteName = values.suiteName ?? '';
    const matched = selectedSuite.value;

    const payload: SuiteDeviceAddParams = {
      mobiles: mobiles.value as SuiteDeviceAddParams['mobiles'],
      suiteDesc: values.suiteDesc ?? matched?.suiteDesc ?? '',
      suiteName,
    };
    if (matched?.name === suiteName && matched.id != null) {
      payload.suiteId = matched.id;
    }

    const response: any = await addSuiteDeviceApi(payload);
    const code = response?.code;
    if (successCodes.has(code)) {
      ElMessage.success($t('mobileManage.operationSuccess'));
      modalApi.close();
      emit('success');
    } else if (response?.msg) {
      ElMessage.warning(response.msg);
    }
  } finally {
    submitting.value = false;
    modalApi.unlock();
  }
}

function open(rows: DeviceRow[], suiteOptions: SuiteOption[]) {
  mobiles.value = rows;
  suiteList.value = suiteOptions ?? [];
  modalApi.open();
}

defineExpose({ open });
</script>

<template>
  <Modal :confirm-loading="submitting">
    <Form />
  </Modal>
</template>
