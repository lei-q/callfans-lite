<script setup lang="ts">
import type { VxeTableGridOptions } from '#/adapter/vxe-table';

import { computed, h, nextTick, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage, ElMessageBox } from 'element-plus';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import {
  accountQuitPlanByAccountApi,
  getAccountPlanPageApi,
  publishSystemPlanApi,
} from '#/api';
import { useDictStore } from '#/store';
import PlannedManageDialog from '#/views/Planned/PlannedManageDialog.vue';

import AddPlanModal from './AddPlanModal/index.vue';
// @ts-ignore js config for grid
import { getFormOptions, useColumns } from './config.js';

const emit = defineEmits<{
  (event: 'success'): void;
}>();

const visible = ref(false);
const otherData = ref<Record<string, any>>({});
const dictStore = useDictStore();
const addPlanModalRef = ref<InstanceType<typeof AddPlanModal>>();
const plannedManageRef = ref<InstanceType<typeof PlannedManageDialog>>();

const planScope = computed(
  () => dictStore.dictInfo?.SCOPE_TYPE?.children || [],
);
const rltState = computed(
  () => dictStore.dictInfo?.PLAN_ACCOUNT_STATE?.children || [],
);

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: getFormOptions(),
  showSearchForm: true,
  gridOptions: {
    columns: useColumns(),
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
          const response: any = await getAccountPlanPageApi({
            ...formValues,
            accountId: otherData.value.accountId,
            current: page.currentPage,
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

async function recalculateLayout() {
  await nextTick();
  (gridApi as any).grid?.recalculate?.();
}

function open(params: Record<string, any>) {
  otherData.value = { ...params };
  gridApi.setState({
    formOptions: getFormOptions(planScope.value),
  });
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

function formatterText(
  row: Record<string, any>,
  prop: 'planScope' | 'rltState',
) {
  const source = prop === 'planScope' ? planScope.value : rltState.value;
  return (
    source.find((item: Record<string, any>) => item.name === row[prop])
      ?.content ||
    row[prop] ||
    ''
  );
}

async function statusEvent(
  row: Record<string, any>,
  type: 'DISABLED' | 'ENABLE',
) {
  try {
    const confirmKey = type === 'DISABLED' ? 'disableConfirm' : 'enableConfirm';
    await ElMessageBox.confirm(
      h(
        'div',
        { class: 'account-msg-box-title' },
        $t(`account.planManage.${confirmKey}`, { plan: row.planName }),
      ),
      '',
      {
        cancelButtonText: $t('common.no'),
        confirmButtonText: $t('common.yes'),
        closeOnClickModal: false,
        showClose: false,
        type: 'warning',
      },
    );
    const response: any = await publishSystemPlanApi({
      planAccountState: type,
      rlts: [
        {
          accountId: row.relationships?.[0]?.targetId,
          rltId: row.relationships?.[0]?.id,
        },
      ],
    });
    ElMessage.success($t('common.operationSuccess'));
    await gridApi.reload?.();
  } catch {
    /* error toasted by interceptor */
  }
}

async function removePlan(row: Record<string, any>) {
  const confirmKey = row.planScope === 'PUBLIC' ? 'removeConfirm' : 'deleteConfirm';
  await ElMessageBox.confirm(
    h(
      'div',
      { class: 'account-msg-box-title' },
      $t(`account.planManage.${confirmKey}`, { plan: row.planName }),
    ),
    '',
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      closeOnClickModal: false,
      showClose: false,
      type: 'warning',
      confirmButtonClass: 'el-button--danger',
    },
  );
  try {
    const response: any = await accountQuitPlanByAccountApi({
      rltIds: [row.relationships?.[0]?.id],
    });
    ElMessage.success($t('common.operationSuccess'));
    await gridApi.reload?.();
  } catch {
    /* error toasted by interceptor */
  }
}

function addPlan() {
  addPlanModalRef.value?.open(otherData.value);
}

function addPlanEvent() {
  plannedManageRef.value?.open({
    accountId: otherData.value.accountId,
    planScope: 'PRIVATE',
    planState: 'PUBLISH',
  });
}

function onAnySuccess() {
  void gridApi.reload?.();
  emit('success');
}

defineExpose({ open });
</script>

<template>
  <div>
    <el-dialog
      v-model="visible"
      class="account-plan-manage-dialog"
      :title="$t('account.planManage.title')"
      width="1100px"
      :close-on-click-modal="false"
      destroy-on-close
      @closed="close"
      @opened="onDialogOpened"
    >
      <div class="vxe-overlay-grid-wrap">
        <Grid>
          <template #toolbar-actions>
            <div class="toolbar-actions">
              <el-button type="primary" @click="addPlan">{{
                $t('account.planManage.addPlan')
              }}</el-button>
              <el-button type="primary" @click="addPlanEvent">{{
                $t('account.planManage.newPlan')
              }}</el-button>
            </div>
          </template>
          <template #appName="{ row }">
            <span>{{ row.relationships?.[0]?.targetValue || '' }}</span>
          </template>
          <template #planScope="{ row }">
            {{ formatterText(row, 'planScope') }}
          </template>
          <template #rltState="{ row }">
            <span :class="row.rltState">{{
              formatterText(row, 'rltState')
            }}</span>
          </template>
          <template #action="{ row }">
            <div class="action-cell">
              <el-button
                v-if="row.rltState === 'DISABLED'"
                link
                type="success"
                @click="statusEvent(row, 'ENABLE')"
              >
                {{ $t('account.planManage.enable') }}
              </el-button>
              <el-button
                v-if="row.rltState === 'DISABLED'"
                link
                type="danger"
                @click="removePlan(row)"
              >
                {{
                  row.planScope === 'PUBLIC'
                    ? $t('account.planManage.remove')
                    : $t('common.delete')
                }}
              </el-button>
              <el-button
                v-if="row.rltState !== 'DISABLED'"
                link
                type="warning"
                @click="statusEvent(row, 'DISABLED')"
              >
                {{ $t('account.planManage.disable') }}
              </el-button>
            </div>
          </template>
        </Grid>
      </div>
    </el-dialog>
    <AddPlanModal ref="addPlanModalRef" @success="onAnySuccess" />
    <PlannedManageDialog
      ref="plannedManageRef"
      :plan-scope-options="planScope"
      @success="onAnySuccess"
    />
  </div>
</template>

<style scoped>
.toolbar-actions {
  display: flex;
  gap: 8px;
}

.action-cell {
  display: flex;
  gap: 8px;
}

.ENABLE {
  color: #52c41a;
}

.DISABLED {
  color: #faad14;
}
</style>
