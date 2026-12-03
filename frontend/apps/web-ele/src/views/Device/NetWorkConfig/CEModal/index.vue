<script lang="ts" setup>
import { computed, ref } from 'vue';

import { $t } from '@vben/locales';

import dayjs from 'dayjs';
import { ElMessage } from 'element-plus';

import {
  getNetworkConfigNodesApi,
  saveNetworkConfigApi,
  splitNetworkLinkApi,
  updateNetworkConfigApi,
} from '#/api';
import { useDictStore } from '#/store';
import { trailingThrottle } from '#/utils/throttle';

import { disabledDate, getRules } from './config.js';

type NodeRow = {
  deviceId: number | string;
  deviceIp: string;
  disabled?: boolean;
  phones: string;
};
const emit = defineEmits<{
  (event: 'submit-after'): void;
}>();

const dictStore = useDictStore();

const visible = ref(false);
const confirmLoading = ref(false);
const fetching = ref(false);
const splitLinkLoading = ref(false);
const ipList = ref<NodeRow[]>([]);
const formRef = ref();
const rules = getRules();
const agreementsOptions = computed(() =>
  dictStore.getDictOptions('PROTOCOL_TYPE'),
);

const submitData = ref<Record<string, any>>({});

function getDefaultForm() {
  return {
    agreement: '',
    area: '',
    expirationTime: '',
    ip: '',
    networkLink: '',
    password: '',
    phoneList: [],
    phones: [],
    proxyLinkIp: '',
    proxyLinkPort: '',
    username: '',
  };
}

const handleSearch = trailingThrottle(async (val?: string) => {
  fetching.value = true;
  try {
    const response: any = await getNetworkConfigNodesApi({
      pageNum: 1,
      pageSize: 100,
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

/** 根据代理链接切割出 IP，填入 IP 框（新增 / 编辑均支持） */
async function splitLinkAndFillIp(link?: string) {
  const networkLink = link ?? submitData.value.networkLink;
  if (!networkLink || splitLinkLoading.value) return;

  splitLinkLoading.value = true;
  try {
    const response: any = await splitNetworkLinkApi({ networkLink });
    const data = response?.data;
    if (!data?.proxyLinkIp) return;

    submitData.value.ip = data.proxyLinkIp;
    submitData.value.proxyLinkIp = data.proxyLinkIp;
    submitData.value.proxyLinkPort = data.proxyLinkPort;
    submitData.value.username = data.username;
    submitData.value.password = data.password;
    formRef.value?.clearValidate?.('ip');
  } finally {
    splitLinkLoading.value = false;
  }
}

function handleNetworkLinkBlur() {
  splitLinkAndFillIp();
}

async function open(params: Record<string, any>) {
  await handleSearch(params?.nodeIp);
  const phoneList = params?.phones?.length ? [...params.phones] : [];
  submitData.value = {
    ...getDefaultForm(),
    ...params,
    phoneList,
    phones: phoneList.map((item: any) => `${item.phoneId}_${item.phoneIp}`),
  };
  visible.value = true;
  // 编辑进入时若已有链接，失焦不一定触发，打开时也查一次
  if (submitData.value.networkLink) {
    await splitLinkAndFillIp(submitData.value.networkLink);
  }
}

function cancelFn() {
  visible.value = false;
  confirmLoading.value = false;
  ipList.value = [];
  submitData.value = getDefaultForm();
}

async function submitFn() {
  if (!formRef.value) return;
  await formRef.value.validate();
  confirmLoading.value = true;
  try {
    const phones = (submitData.value.phones || []).map((item: string) => {
      const [phoneId, phoneIp] = item.split('_');
      return { phoneId, phoneIp };
    });
    const data = {
      ...submitData.value,
      expirationTime: submitData.value.expirationTime
        ? dayjs(submitData.value.expirationTime).format('YYYY-MM-DD HH:mm:ss')
        : '',
      phones,
    };
    if (data.id) {
      await updateNetworkConfigApi(data as any);
    } else {
      await saveNetworkConfigApi(data as any);
    }
    ElMessage.success($t('common.operationSuccess'));
    cancelFn();
    emit('submit-after');
  } finally {
    confirmLoading.value = false;
  }
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="
      submitData.id
        ? $t('netWorkConfig.editNetworkConfig')
        : $t('netWorkConfig.addNetworkConfig')
    "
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
      <el-form-item :label="$t('netWorkConfig.ip')" prop="ip">
        <el-input
          v-model="submitData.ip"
          :disabled="Boolean(submitData.id)"
          :placeholder="$t('netWorkConfig.pleaseInputIp')"
        />
      </el-form-item>
      <el-form-item :label="$t('netWorkConfig.area')" prop="area">
        <el-input
          v-model="submitData.area"
          maxlength="20"
          :placeholder="$t('netWorkConfig.pleaseInputArea')"
        />
      </el-form-item>
      <el-form-item :label="$t('netWorkConfig.nodeIp')" prop="phones">
        <template v-if="!submitData.id">
          <el-select
            class="form-field-full"
            v-model="submitData.phones"
            multiple
            filterable
            remote
            clearable
            :remote-method="handleSearch"
            :loading="fetching"
            :placeholder="$t('netWorkConfig.pleaseInputNodeIp')"
          >
            <el-option
              v-for="item in ipList"
              :key="item.phones"
              :label="item.deviceIp"
              :value="item.phones"
              :disabled="item.disabled"
            >
              <span>{{ item.deviceIp }}</span>
              <span v-if="item.disabled">（{{ $t('netWorkConfig.bound') }}）</span>
            </el-option>
          </el-select>
        </template>
        <div v-else class="phone-list">
          <el-tag v-for="item in submitData.phoneList" :key="item.assId">
            {{ item.phoneIp }}
          </el-tag>
          <span
            v-if="!(submitData.phoneList && submitData.phoneList.length > 0)"
            class="info"
          >
            {{ $t('netWorkConfig.noNode') }}
          </span>
        </div>
      </el-form-item>
      <el-form-item :label="$t('netWorkConfig.protocol')" prop="agreement">
        <el-select
          filterable
          clearable
          v-model="submitData.agreement"
          :placeholder="$t('netWorkConfig.pleaseSelectProtocol')"
        >
          <el-option
            v-for="item in agreementsOptions"
            :key="String(item.name)"
            :label="item.content"
            :value="item.name"
          />
        </el-select>
      </el-form-item>
      <el-form-item :label="$t('netWorkConfig.link')" prop="networkLink">
        <el-input
          v-model="submitData.networkLink"
          maxlength="2000"
          :placeholder="$t('netWorkConfig.pleaseInputLink')"
          @blur="handleNetworkLinkBlur"
        />
      </el-form-item>
      <el-form-item
        class="ce-modal-item-datetime"
        :label="$t('netWorkConfig.expirationTime')"
        prop="expirationTime"
      >
        <div class="ce-modal-datetime-wrap">
          <el-date-picker
            v-model="submitData.expirationTime"
            type="datetime"
            format="YYYY-MM-DD HH:mm:ss"
            value-format="YYYY-MM-DD HH:mm:ss"
            :disabled-date="disabledDate"
            :placeholder="$t('netWorkConfig.pleaseSelectExpirationTime')"
          />
        </div>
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

<style scoped>
/* 节点 IP 下拉与输入框同宽 */
.form-field-full {
  width: 100%;
}

:deep(.form-field-full.el-select) {
  width: 100%;
}

/* 到期时间：日期编辑器默认固定宽度，需占满表单项内容区（含 flex 布局） */
.ce-modal-datetime-wrap {
  width: 100%;
  min-width: 0;
}

.ce-modal-item-datetime :deep(.el-form-item__content) {
  flex: 1;
  min-width: 0;
}

.ce-modal-datetime-wrap :deep(.el-date-editor) {
  box-sizing: border-box;
  width: 100% !important;
  max-width: 100%;
}

.ce-modal-datetime-wrap :deep(.el-date-editor .el-input__wrapper) {
  width: 100%;
}

.ce-modal-datetime-wrap :deep(.el-input) {
  width: 100%;
}

.phone-list {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 8px;
  align-items: center;
  min-height: 40px;
}

.info {
  color: rgb(0 0 0 / 25%);
}
</style>
