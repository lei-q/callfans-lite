<script setup lang="ts">
import { nextTick, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import {
  listWcmAiPluginGroupApi,
  saveWcmAiPluginApi,
  updateWcmAiPluginApi,
} from '#/api';
import SubmitForm from '#/components/SubmitForm/index.vue';
import { formatProcessUrl } from '#/utils/asset-url';
import { trailingThrottle } from '#/utils/throttle';

import { getColumns } from './config.js';

const emit = defineEmits<{
  (event: 'submitAfter'): void;
}>();

const visible = ref(false);
const confirmLoading = ref(false);
const submitData = ref<Record<string, any>>({});
const groupList = ref<Record<string, any>[]>([]);
const submitFormRef = ref<InstanceType<typeof SubmitForm>>();

const formColumns = ref(getColumns());

function mapUrlToUploadList(url?: string) {
  if (!url) return [];
  return String(url)
    .split(',')
    .filter(Boolean)
    .map((item) => ({ url: item }));
}

function mapUploadListToUrl(list: any) {
  if (!Array.isArray(list) || list.length === 0) return '';
  return list
    .map((item) => item?.url || item?.response?.url || '')
    .filter(Boolean)
    .join(',');
}

function setColumnShow(prop: string, show: boolean) {
  formColumns.value.forEach((col) => {
    if (col.prop === prop) col.show = show;
  });
}

function cancelFn() {
  submitData.value = {};
  groupList.value = [];
  confirmLoading.value = false;
  submitFormRef.value?.reset?.();
}

const autoCompleteSearch = trailingThrottle(async (groupName: string) => {
  if (!groupName?.trim()) {
    groupList.value = [];
    return;
  }
  const response: any = await listWcmAiPluginGroupApi({ groupName });
  const list = response?.data || [];
  const exists = list.some(
    (item: Record<string, any>) => item.groupName === groupName,
  );
  groupList.value = exists ? list : [{ groupId: '', groupName }, ...list];
}, 100);

function autoCompleteSelect(groupName: string) {
  const row = groupList.value.find((item) => item.groupName === groupName);
  const aiGroupId = row?.groupId || '';
  submitData.value.aiGroupId = aiGroupId;
  setColumnShow('groupIconUrl', !aiGroupId);
  submitData.value.groupIconUrl = aiGroupId
    ? mapUrlToUploadList(row?.groupIconUrl)
    : [];
  groupList.value = [];
}

function onGroupBlur() {
  groupList.value = [];
}

function open(params: Record<string, any> = {}) {
  formColumns.value = getColumns();
  setColumnShow('groupIconUrl', false);
  setColumnShow('aiState', !(params && params.id));

  if (params?.aiGroupName) {
    autoCompleteSearch(params.aiGroupName);
  }

  submitData.value = {
    aiState: true,
    ...params,
    iconUrl: mapUrlToUploadList(params.iconUrl),
    groupIconUrl: mapUrlToUploadList(params.groupIconUrl),
  };

  submitFormRef.value?.clearValidate?.();
  nextTick(() => {
    visible.value = true;
  });
}

async function submitFn() {
  confirmLoading.value = true;
  try {
    const valid = await submitFormRef.value?.validateFn?.();
    if (!valid) return;

    const data = {
      ...submitData.value,
      iconUrl: mapUploadListToUrl(submitData.value.iconUrl),
      groupIconUrl: mapUploadListToUrl(submitData.value.groupIconUrl),
    };

    const response: any = data.id
      ? await updateWcmAiPluginApi(data)
      : await saveWcmAiPluginApi(data);

    ElMessage.success($t('common.operationSuccess'));
    visible.value = false;
    cancelFn();
    emit('submitAfter');
  } finally {
    confirmLoading.value = false;
  }
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="`${submitData.id ? $t('common.edit') : $t('common.add')}${$t('pluginLibrary.plugin')}`"
    width="700px"
    destroy-on-close
    :close-on-click-modal="false"
    @closed="cancelFn"
  >
    <SubmitForm
      ref="submitFormRef"
      :base-form="submitData"
      :columns="formColumns"
      :form-layout="{ labelWidth: '120px' }"
    >
      <template #aiGroupName>
        <el-autocomplete
          v-model="submitData.aiGroupName"
          class="group-autocomplete"
          :fetch-suggestions="(_, cb) => cb(groupList.map((item) => ({ value: item.groupName, ...item })))"
          :placeholder="$t('pluginLibrary.pleaseEnterGroup')"
          clearable
          @input="autoCompleteSearch"
          @select="(row) => autoCompleteSelect(row.value)"
          @blur="onGroupBlur"
        >
          <template #default="{ item }">
            <div class="group-option">
              <img
                v-if="item.groupIconUrl"
                class="group-logo"
                :src="formatProcessUrl(item.groupIconUrl)"
                alt=""
              />
              <span>{{ item.groupName }}</span>
              <span v-if="!item.groupId" class="group-option-tip">
                {{ $t('pluginLibrary.selectAndCreate') }}
              </span>
            </div>
          </template>
        </el-autocomplete>
      </template>
    </SubmitForm>
    <template #footer>
      <el-button @click="visible = false">{{ $t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="confirmLoading" @click="submitFn">
        {{ $t('common.confirm') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.group-option {
  display: flex;
  align-items: center;
  gap: 8px;
}

.group-logo {
  width: 16px;
  height: 16px;
  border-radius: 2px;
}

.group-option-tip {
  color: var(--el-color-primary);
  font-size: 12px;
}

.group-autocomplete {
  width: 100%;
}
</style>
