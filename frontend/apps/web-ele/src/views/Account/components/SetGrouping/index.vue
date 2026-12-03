<script setup lang="ts">
import { ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';
import type { FormInstance } from 'element-plus';

import { addAccountSuiteApi } from '#/api';

import { getRules } from './config.js';
import GroupAutocomplete from '#/components/GroupAutocomplete/index.vue';

const emit = defineEmits<{
  (event: 'success'): void;
}>();

const visible = ref(false);
const confirmLoading = ref(false);
const submitData = ref<Record<string, any>>({});
const suiteList = ref<Record<string, any>[]>([]);
const rules = getRules();
const formRef = ref<FormInstance>();

function onSuiteSelect(value: string | number) {
  const matched = suiteList.value.find(
    (item) =>
      String(item.suiteName || '').trim().toUpperCase() ===
      String(value || '').trim().toUpperCase(),
  );
  submitData.value.suiteDesc = matched?.suiteDesc || '';
}

function open(params: Record<string, any>) {
  const { suiteOptions = [], ...rest } = params || {};
  suiteList.value = suiteOptions;
  submitData.value = { ...rest };
  visible.value = true;
}

function close() {
  visible.value = false;
  confirmLoading.value = false;
  submitData.value = {};
  formRef.value?.resetFields();
}

async function submit() {
  if (!formRef.value) return;
  try {
    await formRef.value.validate();
  } catch {
    return;
  }
  confirmLoading.value = true;
  try {
    const data = { ...submitData.value };
    const matched = suiteList.value.find(
      (item) =>
        String(item.suiteName || '').trim().toUpperCase() ===
        String(data.suiteName || '').trim().toUpperCase(),
    );
    if (matched?.id) {
      data.suiteId = matched.id;
      data.suiteDesc = data.suiteDesc || matched.suiteDesc;
    }
    const response: any = await addAccountSuiteApi(data);
    ElMessage.success($t('common.operationSuccess'));
    close();
    emit('success');
  } catch {
    /* error toasted by interceptor */
  } finally {
    confirmLoading.value = false;
  }
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="$t('account.setGrouping.title')"
    width="700px"
    :close-on-click-modal="false"
    destroy-on-close
    @closed="close"
  >
    <el-form ref="formRef" :model="submitData" :rules="rules" label-width="120px">
      <el-form-item :label="$t('account.setGrouping.groupName')" prop="suiteName">
        <GroupAutocomplete
          v-model="submitData.suiteName"
          style="width: 100%"
          :options="suiteList"
          label-field="suiteName"
          value-field="suiteName"
          :placeholder="$t('account.setGrouping.pleaseEnterGroupName')"
          clearable
          @change="onSuiteSelect"
        />
      </el-form-item>
      <el-form-item :label="$t('account.setGrouping.groupDesc')" prop="suiteDesc">
        <el-input
          v-model="submitData.suiteDesc"
          type="textarea"
          :rows="3"
          :maxlength="200"
          show-word-limit
          :placeholder="`${$t('common.pleaseInput')}${$t('account.setGrouping.groupDesc')}`"
          clearable
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="close">{{ $t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="confirmLoading" @click="submit">
        {{ $t('common.confirm') }}
      </el-button>
    </template>
  </el-dialog>
</template>
