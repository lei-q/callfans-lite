<script setup lang="ts">
import type { VxeTableGridOptions } from '#/adapter/vxe-table';

import { computed, nextTick, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { accountJoinPlanApi, getSystemPlanPageApi } from '#/api';
import { useDictStore } from '#/store';

import BindInfo from './BindInfo/index.vue';
// @ts-ignore js config for grid
import { getFormOptions, useColumns } from './config.js';

const emit = defineEmits<{
  (event: 'success'): void;
}>();

const dictStore = useDictStore();
const visible = ref(false);
const accountId = ref<number | string>();
const planScope = computed(
  () => dictStore.dictInfo?.SCOPE_TYPE?.children || [],
);
const bindInfoRef = ref<InstanceType<typeof BindInfo>>();

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: getFormOptions(),
  showSearchForm: true,
  gridOptions: {
    columns: useColumns(),
    checkboxConfig: { reserve: true },
    rowConfig: { keyField: 'id' },
    pagerConfig: {
      enabled: true,
      pageSize: 10,
      pageSizes: [10, 20, 50, 100],
      layouts: ['PrevPage', 'JumpNumber', 'NextPage', 'Sizes', 'Total'],
    },
    proxyConfig: {
      response: { result: 'items', total: 'total' },
      ajax: {
        query: async ({ page }, formValues) => {
          const response: any = await getSystemPlanPageApi({
            ...formValues,
            accountId: accountId.value,
            current: page.currentPage,
            planScope: 'PUBLIC',
            planState: 'PUBLISH',
            size: page.pageSize,
          });
          const payload = response?.data || response || {};
          return {
            items: payload.records || [],
            total: payload.total || 0,
          };
        },
      },
    },
  } as VxeTableGridOptions,
});

function formatPlanScope(value?: string) {
  return (
    planScope.value.find((item: Record<string, any>) => item.name === value)
      ?.content ||
    value ||
    ''
  );
}

async function recalculateLayout() {
  await nextTick();
  (gridApi as any).grid?.recalculate?.();
}

function open(params: Record<string, any>) {
  accountId.value = params?.accountId;
  visible.value = true;
  setTimeout(() => {
    void gridApi.reload?.().then(() => recalculateLayout());
  }, 0);
}

async function onDialogOpened() {
  await recalculateLayout();
}

function close() {
  visible.value = false;
}

function getSelectedRows() {
  const grid = (gridApi as any).grid;
  const current = grid?.getCheckboxRecords?.() || [];
  const reserve = grid?.getCheckboxReserveRecords?.() || [];
  const rowMap = new Map<number, any>();
  [...current, ...reserve].forEach((row) => {
    if (row?.id) rowMap.set(row.id, row);
  });
  return [...rowMap.values()];
}

async function addPlan() {
  try {
    const selectedRows = getSelectedRows();
    const planIds = selectedRows.map((item) => item.id);
    if (!planIds.length) {
      ElMessage.warning($t('account.planManage.selectPlanFirst'));
      return;
    }
    const response: any = await accountJoinPlanApi({
      accountId: accountId.value as number | string,
      planIds,
    });
    ElMessage.success($t('common.operationSuccess'));
    close();
    emit('success');
  } catch {
    /* error toasted by interceptor */
  }
}

function viewBindInfo(row: Record<string, any>) {
  bindInfoRef.value?.open(row);
}

defineExpose({ open });
</script>

<template>
  <div>
    <el-dialog
      v-model="visible"
      class="account-plan-add-dialog"
      :title="$t('account.planManage.title')"
      width="1000px"
      :close-on-click-modal="false"
      destroy-on-close
      @closed="close"
      @opened="onDialogOpened"
    >
      <div class="vxe-overlay-grid-wrap">
        <Grid>
          <template #toolbar-actions>
            <el-button type="primary" @click="addPlan">{{
              $t('account.planManage.add')
            }}</el-button>
          </template>
          <template #planScope="{ row }">
            {{ formatPlanScope(row.planScope) }}
          </template>
          <template #appName="{ row }">
            <template
              v-if="row.planScope === 'PUBLIC' && row.relationships?.length"
            >
              <el-button link type="primary" @click="viewBindInfo(row)">{{
                $t('common.more')
              }}</el-button>
            </template>
            <template v-else>
              <span>{{ row.relationships?.[0]?.targetValue || '' }}</span>
            </template>
          </template>
        </Grid>
      </div>
    </el-dialog>
    <BindInfo ref="bindInfoRef" />
  </div>
</template>
