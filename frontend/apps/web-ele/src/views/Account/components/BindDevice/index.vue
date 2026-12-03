<script setup lang="ts">
import { h, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage, ElMessageBox } from 'element-plus';
import type { FormInstance } from 'element-plus';

import { bindAccountApi, getDeviceUnusedListApi } from '#/api';

const emit = defineEmits<{
  (event: 'success'): void;
}>();

const visible = ref(false);
const confirmLoading = ref(false);
const submitData = ref<Record<string, any>>({});
const ipList = ref<Record<string, any>[]>([]);
const fetching = ref(false);
const formRef = ref<FormInstance>();
const rules = {
  deviceId: [
    {
      required: true,
      message: $t('account.bindDevice.deviceRequired'),
      trigger: ['blur', 'change'],
    },
  ],
};

async function open(data: Record<string, any>) {
  submitData.value = { ...data };
  await handleSearch();
  visible.value = true;
}

function close() {
  visible.value = false;
  confirmLoading.value = false;
  submitData.value = {};
  ipList.value = [];
}

async function handleSearch(val?: string) {
  fetching.value = true;
  try {
    const response: any = await getDeviceUnusedListApi({
      appId: submitData.value.appId,
      deviceIdx: val?.trim(),
      pageNum: 1,
      pageSize: 100,
    });
    ipList.value = response?.data?.records || [];
  } finally {
    fetching.value = false;
  }
}

function handleChange(deviceId: number | string) {
  const findItem = ipList.value.find((el) => el.deviceId == deviceId);
  if (!findItem) {
    submitData.value.deviceId = '';
    submitData.value.orgId = '';
    submitData.value.oldAppAccount = '';
    return;
  }
  submitData.value.deviceId = findItem.deviceId;
  submitData.value.orgId = findItem.orgId;
  submitData.value.oldAppAccount = findItem.appAccount;
}

async function submitHttp(payload: Record<string, any>) {
  try {
    const response: any = await bindAccountApi(payload);
    ElMessage.success($t('common.operationSuccess'));
    close();
    emit('success');
  } catch {
    /* error toasted by interceptor */
  }
}

async function submit() {
  if (!formRef.value) return;
  await formRef.value.validate();
  confirmLoading.value = true;
  try {
    const payload: Record<string, any> = {
      ...submitData.value,
      bind: 'BINDING',
    };
    if (payload.orgId) {
      await ElMessageBox.confirm(
        h('div', { class: 'account-msg-box-content' }, [
          h(
            'div',
            { class: 'account-msg-box-title' },
            $t('account.bindDevice.forceBindTitle'),
          ),
          h('div', { class: 'account-msg-box-desc' }, [
            h('div', [
              $t('account.bindDevice.originalAccount'),
              h(
                'span',
                { style: { color: '#1890ff' } },
                String(payload.oldAppAccount || ''),
              ),
            ]),
            h('div', [
              $t('account.bindDevice.newAccount'),
              h(
                'span',
                { style: { color: '#1890ff' } },
                String(payload.appAccount || ''),
              ),
            ]),
            h('div', $t('account.bindDevice.forceBindNotice')),
          ]),
        ]),
        '',
        {
          cancelButtonText: $t('common.no'),
          confirmButtonText: $t('common.yes'),
          closeOnClickModal: false,
          showClose: false,
          type: 'warning',
        },
      );
    }
    await submitHttp(payload);
  } finally {
    confirmLoading.value = false;
  }
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="$t('account.bindDevice.title')"
    width="700px"
    :close-on-click-modal="false"
    destroy-on-close
    @closed="close"
  >
    <el-form
      ref="formRef"
      :model="submitData"
      :rules="rules"
      label-width="150px"
    >
      <el-form-item
        :label="$t('account.bindDevice.selectDevice')"
        prop="deviceId"
      >
        <el-select
          v-model="submitData.deviceId"
          style="width: 100%"
          clearable
          filterable
          remote
          :remote-method="handleSearch"
          :loading="fetching"
          :placeholder="$t('account.bindDevice.devicePlaceholder')"
          @change="handleChange"
        >
          <el-option
            v-for="item in ipList"
            :key="item.deviceId"
            :label="`${item.deviceIdx}（${item.deviceIp}）${item.deviceAliases ? `(${item.deviceAliases})` : ''}`"
            :value="item.deviceId"
            :disabled="!!item.isLock"
          >
            <span>
              {{ item.deviceIdx }}（{{ item.deviceIp }}）
              <template v-if="item.deviceAliases"
                >({{ item.deviceAliases }})</template
              >
            </span>
            <span v-if="item.orgId" class="red"
              >(<i class="tip">{{ $t('account.bindDevice.deviceBound') }}</i
              >：{{ item.appAccount }})</span
            >
          </el-option>
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="close">{{ $t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="confirmLoading" @click="submit">{{
        $t('common.confirm')
      }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped lang="less">
.red {
  color: red;

  .tip {
    color: #666;
    font-style: normal;
  }
}
</style>
