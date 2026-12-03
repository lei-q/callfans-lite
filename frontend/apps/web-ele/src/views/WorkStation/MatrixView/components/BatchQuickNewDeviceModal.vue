<script lang="ts" setup>
/**
 * 批量一键新机 — 对齐后台容器池 batch-quick-new-device-modal
 * 接口：POST /asset/batch/new-device
 */
import { reactive, ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';
import { $t } from '@vben/locales';
import { ElMessage, ElMessageBox } from 'element-plus';

import {
  batchNewDeviceApi,
  getAssetOperatorListApi,
  getMccDeviceBrandListApi,
  type AssetOperatorItem,
  type BatchNewDeviceBrandReqItem,
  type BatchNewDeviceOperatorReqItem,
  type BatchNewDeviceResultData,
  type MobileDeviceBrandItem,
} from '#/api';

type ListRow = {
  deviceId: string;
  chipCode?: string;
  nodeId?: string;
};

const emit = defineEmits<{
  (e: 'success-after'): void;
}>();

const loading = ref(false);
const submitting = ref(false);
const selectedRows = ref<ListRow[]>([]);
const brandList = ref<MobileDeviceBrandItem[]>([]);
const operatorList = ref<AssetOperatorItem[]>([]);
const resultData = ref<BatchNewDeviceResultData | null>(null);

const form = reactive({
  brands: [] as string[],
  netOperators: [] as string[],
});

function formatDuration(ms?: number) {
  if (ms == null || ms < 0) return '-';
  if (ms < 1000) return `${ms}ms`;
  return `${(ms / 1000).toFixed(2)}s`;
}

function resetState() {
  selectedRows.value = [];
  brandList.value = [];
  operatorList.value = [];
  resultData.value = null;
  form.brands = [];
  form.netOperators = [];
}

function buildOperatorReqs(
  operatorValues: string[],
): BatchNewDeviceOperatorReqItem[] {
  return operatorValues.map((value) => {
    const matched = operatorList.value.find((item) => item.operatorEnName === value);
    return {
      netOperatorId: matched?.id,
      netOperator: matched?.operatorEnName,
    };
  });
}

function buildBrandReqs(brands: string[]): BatchNewDeviceBrandReqItem[] {
  return brands.map((brand) => ({ brand }));
}

async function loadOptions() {
  loading.value = true;
  try {
    const [brandRes, operatorRes]: any[] = await Promise.all([
      getMccDeviceBrandListApi(),
      getAssetOperatorListApi(),
    ]);

    if (brandRes?.code === 200) {
      brandList.value = (brandRes.data?.mobileDeviceModels ?? []).filter(
        (item: MobileDeviceBrandItem) => item.brand,
      );
    } else {
      brandList.value = [];
    }

    if (operatorRes?.code === 100000 && Array.isArray(operatorRes.data)) {
      operatorList.value = operatorRes.data.filter(
        (item: AssetOperatorItem) => item.operatorEnName,
      );
    } else {
      operatorList.value = [];
    }
  } catch (error) {
    console.error('[MatrixView] 批量一键新机选项加载失败:', error);
    brandList.value = [];
    operatorList.value = [];
  } finally {
    loading.value = false;
  }
}

const [Modal, modalApi] = useVbenModal({
  title: $t('matrixView.quickNew.title'),
  class: 'w-[860px]',
  closeOnClickModal: false,
  showConfirmButton: false,
  showCancelButton: false,
  onCancel() {
    modalApi.close();
  },
  onOpenChange: async (isOpen: boolean) => {
    if (isOpen) {
      const data = modalApi.getData<{ rows?: ListRow[] }>();
      resetState();
      selectedRows.value = data?.rows ?? [];
      await loadOptions();
    } else {
      resetState();
    }
  },
});

async function onSubmit() {
  if (submitting.value || loading.value) return;
  if (!selectedRows.value.length) {
    ElMessage.warning($t('matrixView.message.selectDeviceBeforeQuickNew'));
    return;
  }
  if (!form.brands.length) {
    ElMessage.warning($t('matrixView.batchQuickNew.brandRequired'));
    return;
  }
  if (!form.netOperators.length) {
    ElMessage.warning($t('matrixView.batchQuickNew.operatorRequired'));
    return;
  }

  try {
    await ElMessageBox.confirm(
      $t('matrixView.batchQuickNew.confirmMessage', {
        count: selectedRows.value.length,
      }),
      $t('matrixView.quickNew.confirmTitle'),
      {
        type: 'warning',
        confirmButtonText: $t('common.confirm'),
        cancelButtonText: $t('common.cancel'),
      },
    );
  } catch {
    return;
  }

  const deviceReqs = selectedRows.value.map((row) => ({
    deviceId: row.deviceId,
    nodeId: row.nodeId,
    chipCode: row.chipCode,
  }));

  submitting.value = true;
  resultData.value = null;
  modalApi.lock();
  try {
    const res: any = await batchNewDeviceApi({
      deviceReqs,
      onClickNewBrandReqs: buildBrandReqs(form.brands),
      operatorReqs: buildOperatorReqs(form.netOperators),
    });
    if (res?.code === 100000) {
      resultData.value = res.data;
      emit('success-after');
    }
  } catch (error) {
    console.error('[MatrixView] 批量一键新机失败:', error);
  } finally {
    submitting.value = false;
    modalApi.unlock();
  }
}
</script>

<template>
  <Modal :footer="false">
    <div v-loading="loading" class="quick-new-device-body">
      <el-form label-width="100px" class="quick-new-form">
        <el-form-item :label="$t('matrixView.quickNew.brand')" required>
          <el-select
            v-model="form.brands"
            multiple
            filterable
            clearable
            collapse-tags
            collapse-tags-tooltip
            :placeholder="$t('common.pleaseSelect')"
            style="width: 100%"
          >
            <el-option
              v-for="(item, index) in brandList"
              :key="`${item.brand}-${index}`"
              :label="item.title"
              :value="item.brand"
            />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('matrixView.quickNew.netOperator')" required>
          <el-select
            v-model="form.netOperators"
            multiple
            filterable
            clearable
            collapse-tags
            collapse-tags-tooltip
            :placeholder="$t('common.pleaseSelect')"
            style="width: 100%"
          >
            <el-option
              v-for="(item, index) in operatorList"
              :key="`${item.operatorEnName}-${index}`"
              :label="item.allName"
              :value="item.operatorEnName"
            />
          </el-select>
        </el-form-item>
      </el-form>

      <div class="quick-new-footer">
        <el-button
          type="primary"
          plain
          :loading="submitting"
          :disabled="loading"
          @click="onSubmit"
        >
          {{ $t('matrixView.quickNew.title') }}
        </el-button>
        <el-button @click="modalApi.close()">{{ $t('common.cancel') }}</el-button>
      </div>

      <div v-if="resultData" class="batch-result-panel">
        <div class="batch-result-summary">
          <span>
            {{
              $t('matrixView.batchQuickNew.resultTotal', {
                count: resultData.totalCount,
              })
            }}
          </span>
          <span class="is-success">
            {{
              $t('matrixView.batchQuickNew.resultSuccess', {
                count: resultData.successCount,
              })
            }}
          </span>
          <span class="is-failed">
            {{
              $t('matrixView.batchQuickNew.resultFailed', {
                count: resultData.failedCount,
              })
            }}
          </span>
        </div>
        <el-table
          :data="resultData.results"
          border
          size="small"
          max-height="280"
          class="batch-result-table"
        >
          <el-table-column
            prop="deviceIp"
            :label="$t('matrixView.batchQuickNew.resultDeviceIp')"
            min-width="140"
            header-align="center"
            align="center"
          />
          <el-table-column
            :label="$t('matrixView.batchQuickNew.resultStatus')"
            width="90"
            header-align="center"
            align="center"
          >
            <template #default="{ row }">
              <span :class="row.success ? 'is-success' : 'is-failed'">
                {{
                  row.success
                    ? $t('matrixView.batchQuickNew.resultStatusSuccess')
                    : $t('matrixView.batchQuickNew.resultStatusFailed')
                }}
              </span>
            </template>
          </el-table-column>
          <el-table-column
            :label="$t('matrixView.batchQuickNew.resultItemDuration')"
            width="100"
            header-align="center"
            align="center"
          >
            <template #default="{ row }">
              {{ formatDuration(row.duration) }}
            </template>
          </el-table-column>
          <el-table-column
            prop="message"
            :label="$t('matrixView.batchQuickNew.resultMessage')"
            min-width="280"
            header-align="center"
            show-overflow-tooltip
          />
        </el-table>
      </div>
    </div>
  </Modal>
</template>

<style scoped>
.quick-new-device-body {
  min-height: 120px;
}

.quick-new-form :deep(.el-form-item) {
  margin-bottom: 10px;
}

.quick-new-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 16px;
  padding-top: 8px;
}

.batch-result-panel {
  margin-top: 16px;
  padding-top: 12px;
}

.batch-result-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 16px;
  margin-bottom: 10px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.batch-result-table {
  width: 100%;
}

.is-success {
  color: var(--el-color-success);
}

.is-failed {
  color: var(--el-color-danger);
}
</style>
