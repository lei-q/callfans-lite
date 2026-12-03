<script lang="ts" setup>
import { ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { addNetworkConfigProxySuiteApi } from '#/api';

import { getRules } from './config.js';
import GroupAutocomplete from '#/components/GroupAutocomplete/index.vue';

type SuiteItem = {
  id: number;
  suiteDesc?: string;
  suiteName: string;
};

const emit = defineEmits<{
  (event: 'get-page-list', value: string): void;
}>();

const visible = ref(false);
const confirmLoading = ref(false);
const suiteList = ref<SuiteItem[]>([]);
const rules = getRules();
const submitData = ref<{ proxyIds: string[]; suiteDesc?: string; suiteName?: string }>({
  proxyIds: [],
});
const formRef = ref();

function open(params: { proxyIds: string[]; suiteOptions?: SuiteItem[] }) {
  const { suiteOptions = [], ...rest } = params || {};
  suiteList.value = suiteOptions;
  submitData.value = {
    ...rest,
    suiteName: '',
    suiteDesc: '',
  };
  visible.value = true;
}

function cancelFn() {
  visible.value = false;
  confirmLoading.value = false;
  submitData.value = { proxyIds: [] };
}

function onSuiteSelect(name: string | number) {
  const target = suiteList.value.find((item) => item.suiteName === name);
  submitData.value.suiteDesc = target?.suiteDesc || '';
}

async function submitFn() {
  if (!formRef.value) return;
  await formRef.value.validate();
  confirmLoading.value = true;
  try {
    const data = { ...submitData.value };
    const target = suiteList.value.find((item) => item.suiteName === data.suiteName);
    const response: any = await addNetworkConfigProxySuiteApi({
      ...data,
      suiteId: target?.id,
      suiteDesc: data.suiteDesc || target?.suiteDesc,
      suiteName: data.suiteName || '',
    });
    ElMessage.success($t('common.operationSuccess'));
    cancelFn();
    emit('get-page-list', 'getPageList');
  } finally {
    confirmLoading.value = false;
  }
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="$t('netWorkConfig.setGrouping.title')"
    width="700px"
    :close-on-click-modal="false"
    destroy-on-close
    @close="cancelFn"
  >
    <el-form ref="formRef" :model="submitData" :rules="rules" label-width="120px">
      <el-form-item :label="$t('netWorkConfig.setGrouping.groupName')" prop="suiteName">
        <GroupAutocomplete
          v-model="submitData.suiteName"
          style="width: 100%"
          :options="suiteList"
          label-field="suiteName"
          value-field="suiteName"
          clearable
          :placeholder="$t('netWorkConfig.setGrouping.pleaseEnterGroupName')"
          @change="onSuiteSelect"
        />
      </el-form-item>
      <el-form-item :label="$t('netWorkConfig.setGrouping.groupDesc')" prop="suiteDesc">
        <el-input
          v-model="submitData.suiteDesc"
          type="textarea"
          :rows="3"
          :maxlength="200"
          show-word-limit
          :placeholder="`${$t('common.pleaseInput')}${$t('netWorkConfig.setGrouping.groupDesc')}`"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="cancelFn">{{ $t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="confirmLoading" @click="submitFn">
        {{ $t('common.confirm') }}
      </el-button>
    </template>
  </el-dialog>
</template>
