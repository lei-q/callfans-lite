<script lang="ts" setup>
import { computed, getCurrentInstance, ref, watch } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import SubmitForm from '#/components/SubmitForm/index.vue';
import { useDictStore } from '#/store';

import { columns as buildColumns, rules as buildRules } from './config';

const props = withDefaults(
  defineProps<{
    visible?: boolean;
    pageType?: string;
    title?: string;
    width?: number | string;
  }>(),
  {
    visible: false,
    pageType: 'accountScrcpy',
    width: 600,
  },
);

const emit = defineEmits<{
  (e: 'close'): void;
  (e: 'setScropt', payload: Record<string, unknown>): Promise<void> | void;
}>();

const dictStore = useDictStore();

const submitFormRef = ref<InstanceType<typeof SubmitForm>>();
const submitData = ref<Record<string, unknown>>({});
const confirmLoading = ref(false);

const ratioOptions = computed(() => dictStore.getDictOptions('RATIO_OPTION'));

const columns = computed(() => {
  const list = buildColumns();
  const first = list[0] as { options?: unknown[] };
  first.options = ratioOptions.value;
  return list;
});

const rules = computed(() => buildRules());

watch(
  () => props.visible,
  (v) => {
    if (v) {
      submitData.value = {};
    }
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

// 必须在 setup 阶段捕获当前实例，事件回调里 getCurrentInstance() 会返回 null
const instance = getCurrentInstance();

/**
 * 调用父组件的 @set-scropt 处理函数并拿到其返回值。
 * Vue 3 的 emit 返回 void，无法 await 父级 async handler，
 * 因此直接读取 vnode.props 上的监听器，确保能等待群控全部设备执行完。
 */
async function invokeSetScropt(payload: Record<string, unknown>) {
  const handler = instance?.vnode.props?.onSetScropt as
    | ((payload: Record<string, unknown>) => Promise<void> | void)
    | undefined;
  if (handler) {
    await handler(payload);
    return;
  }
  emit('setScropt', payload);
}

async function submitFn() {
  confirmLoading.value = true;
  try {
    const valid = await submitFormRef.value?.validateFn?.();
    if (!valid) return;
    const params = {
      ...submitData.value,
      operation: 'RESOLUTION_RATIO',
    };
    // 等父组件（可能异步执行群控所有设备）完成后，再提示成功并关闭弹窗
    await invokeSetScropt(params);
    ElMessage.success($t('task.operationSuccess'));
    cancelFn();
  } catch (error: any) {
    // 操作失败：弹窗不关，让用户修正或重试
    ElMessage.error(error?.message || $t('common.operationFailed'));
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
    :title="title || $t('resolutionRatio.title')"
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
