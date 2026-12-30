<script lang="ts" setup>
import { computed, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import SubmitForm from '#/components/SubmitForm/index.vue';
import {
  useAccountPromotionScrcpyStore,
  useMatrixScrcpyFloatStore,
  useProjectionMatrixStore,
} from '#/store';

import { columns as buildColumns, rules as buildRules } from './config';

const props = withDefaults(
  defineProps<{
    pageType?: string;
    title?: string;
    visible?: boolean;
    width?: number | string;
  }>(),
  {
    visible: false,
    pageType: 'accountScrcpy',
    title: undefined,
    width: 600,
  },
);

const emit = defineEmits<{ close: [] }>();

const promotionStore = useAccountPromotionScrcpyStore();
const projectionStore = useProjectionMatrixStore();
const matrixFloatStore = useMatrixScrcpyFloatStore();

const submitFormRef = ref<InstanceType<typeof SubmitForm>>();
const submitData = ref<Record<string, unknown>>({});
const confirmLoading = ref(false);

const columns = computed(() => buildColumns());

const rules = computed(() => buildRules());

watch(
  () => props.visible,
  (v) => {
    if (v) submitData.value = {};
  },
);

function cancelFn() {
  submitData.value = {};
  submitFormRef.value?.reset?.();
  emit('close');
  confirmLoading.value = false;
}

function onDialogVisibleChange(v: boolean) {
  if (!v) cancelFn();
}

async function submitFn() {
  confirmLoading.value = true;
  try {
    const valid = await submitFormRef.value?.validateFn?.();
    if (!valid) return;
    const params = {
      locationReqVo: {
        ...submitData.value,
      },
      operation: 'LOCATION',
    };
    if (props.pageType === 'ProjectionMatrix') {
      const result: any = await projectionStore.getDeviceUpdate({
        data: params,
        pageType: 'default',
      });
      if (result === null) return;
    } else if (props.pageType === 'matrixFloat') {
      const result: any = await matrixFloatStore.getDeviceUpdate({
        data: params,
      });
      if (result === null) return;
    } else {
      await promotionStore.getDeviceUpdate({ data: params });
    }
    ElMessage.success($t('task.operationSuccess'));
    cancelFn();
  } catch {
    /* 拦截器已提示 */
  } finally {
    confirmLoading.value = false;
  }
}
</script>

<template>
  <el-dialog
    :close-on-click-modal="false"
    :close-on-press-escape="true"
    :model-value="visible"
    :title="title || $t('locationForm.title')"
    :width="width"
    append-to-body
    destroy-on-close
    @update:model-value="onDialogVisibleChange"
  >
    <SubmitForm
      ref="submitFormRef"
      :base-form="submitData"
      :columns="columns"
      :rules="rules"
    />
    <template #footer>
      <el-button @click="cancelFn">{{ $t('common.cancel') }}</el-button>
      <el-button :loading="confirmLoading" type="primary" @click="submitFn">
        {{ $t('common.confirm') }}
      </el-button>
    </template>
  </el-dialog>
</template>
