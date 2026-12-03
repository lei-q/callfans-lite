<script lang="ts" setup>
import { ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { bindNetworkConfigApi, getNetworkConfigNodesApi } from '#/api';
import { trailingThrottle } from '#/utils/throttle';

import { getRules } from './config.js';

type NodeRow = {
  deviceId: number | string;
  deviceIp: string;
  disabled?: boolean;
  isLock?: boolean;
  phones: string;
};

const emit = defineEmits<{
  (event: 'get-page-list', value: string): void;
}>();

const visible = ref(false);
const confirmLoading = ref(false);
const fetching = ref(false);
const ipList = ref<NodeRow[]>([]);
const submitData = ref<{ id?: number | string; phones: string[] }>({
  phones: [],
});
const rules = getRules();
const formRef = ref();

function cancelFn() {
  visible.value = false;
  confirmLoading.value = false;
  submitData.value = { phones: [] };
  ipList.value = [];
}

const handleSearch = trailingThrottle(async (val?: string) => {
  fetching.value = true;
  try {
    const response: any = await getNetworkConfigNodesApi({
      pageNum: 1,
      pageSize: 100,
      networkId: submitData.value.id,
      phoneIp: val?.trim(),
    });
    const payload = response?.data || response || {};
    const records = payload.records || [];
    ipList.value = records.map((item: any) => ({
      ...item,
      phones: `${item.deviceId}_${item.deviceIp}`,
    }));
  } finally {
    fetching.value = false;
  }
}, 300);

async function open(id: number | string) {
  submitData.value = {
    id,
    phones: [],
  };
  await handleSearch();
  visible.value = true;
}

async function submitFn() {
  if (!formRef.value) return;
  await formRef.value.validate();
  confirmLoading.value = true;
  try {
    const phones = (submitData.value.phones || []).map((item) => {
      const [phoneId, phoneIp] = item.split('_');
      return { phoneId, phoneIp };
    });
    const response: any = await bindNetworkConfigApi({
      id: submitData.value.id as number | string,
      phones,
    });
    ElMessage.success($t('common.operationSuccess'));
    cancelFn();
    emit('get-page-list', 'getPageList');
  } catch (error) {
  } finally {
    confirmLoading.value = false;
  }
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="$t('netWorkConfig.bindTitle')"
    width="700px"
    :close-on-click-modal="false"
    destroy-on-close
    @close="cancelFn"
  >
    <el-form
      ref="formRef"
      :model="submitData"
      :rules="rules"
      label-width="120px"
    >
      <el-form-item :label="$t('netWorkConfig.nodeIp')" prop="phones">
        <el-select
          v-model="submitData.phones"
          multiple
          filterable
          remote
          clearable
          :remote-method="handleSearch"
          :loading="fetching"
          :placeholder="$t('netWorkConfig.pleaseInputNodeIpBind')"
        >
          <el-option
            v-for="item in ipList"
            :key="item.phones"
            :label="item.deviceIp"
            :value="item.phones"
            :disabled="item.disabled || item.isLock"
          >
            <span>{{ item.deviceIp }}</span>
            <span v-if="item.disabled"
              >（{{ $t('netWorkConfig.bound') }}）</span
            >
          </el-option>
        </el-select>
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
