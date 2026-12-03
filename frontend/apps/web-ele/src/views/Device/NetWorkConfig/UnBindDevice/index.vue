<script lang="ts" setup>
import { ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { unbindNetworkConfigApi } from '#/api';

const emit = defineEmits<{
  (event: 'get-page-list', value: string): void;
}>();

const visible = ref(false);
const confirmLoading = ref(false);
const defaultList = ref<Array<Record<string, any>>>([]);
const submitForm = ref<{ assIds: Array<Record<string, any>>; id?: number | string }>({
  assIds: [],
});

function open(params: Record<string, any>) {
  submitForm.value = {
    id: params.id,
    assIds: [],
  };
  defaultList.value = [...(params.phones || [])];
  visible.value = true;
}

function cancelFn() {
  visible.value = false;
  confirmLoading.value = false;
  defaultList.value = [];
  submitForm.value = { assIds: [] };
}

async function submitFn() {
  confirmLoading.value = true;
  try {
    const response: any = await unbindNetworkConfigApi({
      id: submitForm.value.id as number | string,
      assIds: submitForm.value.assIds.map((item) => item.assId),
    });
    ElMessage.success($t('common.operationSuccess'));
    cancelFn();
    emit('get-page-list', 'getPageList');
  } finally {
    confirmLoading.value = false;
  }
}

function delDevice(item: Record<string, any>, index: number) {
  submitForm.value.assIds.push(item);
  defaultList.value.splice(index, 1);
}

function restoreDevice(item: Record<string, any>, index: number) {
  defaultList.value.push(item);
  submitForm.value.assIds.splice(index, 1);
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="$t('netWorkConfig.unbindTitle')"
    width="700px"
    :close-on-click-modal="false"
    destroy-on-close
    @close="cancelFn"
  >
    <div class="device-box">
      <div class="title">{{ $t('netWorkConfig.boundNodes') }}</div>
      <div class="device-list">
        <el-tag
          v-for="(item, index) in defaultList"
          :key="item.assId"
          type="success"
          closable
          @close="delDevice(item, index)"
        >
          {{ item.phoneIp }}
        </el-tag>
      </div>
    </div>
    <div class="device-box">
      <div class="title">{{ $t('netWorkConfig.nodesToUnbind') }}</div>
      <div class="device-list">
        <el-tag
          v-for="(item, index) in submitForm.assIds"
          :key="item.assId"
          type="danger"
          closable
          @close="restoreDevice(item, index)"
        >
          {{ item.phoneIp }}
        </el-tag>
      </div>
    </div>
    <template #footer>
      <el-button @click="cancelFn">{{ $t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="confirmLoading" @click="submitFn">
        {{ $t('common.confirm') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.device-box {
  display: flex;
  gap: 10px;
  margin-bottom: 24px;
}

.title {
  min-width: 110px;
  font-weight: 600;
  text-align: right;
}

.device-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  max-height: 260px;
  overflow-y: auto;
}
</style>
