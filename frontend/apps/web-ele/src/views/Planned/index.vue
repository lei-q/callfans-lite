<script setup lang="ts">
import type { VxeTableGridOptions } from '#/adapter/vxe-table';

import { computed, onMounted, ref, watch } from 'vue';
import { useNoticeDeepLinkFilter } from '#/composables/useNoticeDeepLinkFilter';

import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';
import { ArrowDown } from '#/components/AppIcon/element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import {
  copySystemPlanApi,
  deleteSystemPlanApi,
  getSystemPlanDetailApi,
  getSystemPlanPageApi,
  updateSystemPlanApi,
} from '#/api';
import { useDictStore } from '#/store';

import BindInfo from './BindInfo/index.vue';
import { getFormOptions, useColumns } from './config.js';
import PlannedManageDialog from './PlannedManageDialog.vue';

type DictOption = { content?: string; name?: string };
type DictNode = { children?: DictOption[] };

type PlanRelation = {
  appName?: string;
  state?: string;
  targetId?: string;
  targetValue?: string;
};

type PlanRow = {
  appName?: string;
  createTime?: string;
  createUserName?: string;
  id: number;
  planName?: string;
  planScope?: string;
  planState?: string;
  relationships?: PlanRelation[];
};

type FormValues = {
  planName?: string;
  planScope?: string;
  planState?: string;
  searchValue?: string;
};

const noticeFilter = useNoticeDeepLinkFilter<{ planId?: number | string }>('planned');
const dictStore = useDictStore();
const dictInfo = computed(() => dictStore.dictInfo || {});
const planScopeOptions = ref<DictOption[]>([]);
const planStateOptions = ref<DictOption[]>([]);
const bindInfoRef = ref<InstanceType<typeof BindInfo>>();
const plannedManageRef = ref<InstanceType<typeof PlannedManageDialog>>();
const rowType = ref('');

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: getFormOptions(),
  showSearchForm: true,
  gridOptions: {
    id: 'Planned',
    columns: useColumns(),
    checkboxConfig: {
      reserve: true,
    },
    rowConfig: {
      keyField: 'id',
    },
    pagerConfig: {
      enabled: true,
      pageSize: 20,
      pageSizes: [10, 20, 50, 100],
      layouts: ['PrevPage', 'JumpNumber', 'NextPage', 'Sizes', 'Total'],
    },
    proxyConfig: {
      response: {
        result: 'items',
        total: 'total',
      },
      ajax: {
        query: async ({ page }, formValues: FormValues) => {
          const deepLinkPlanId = noticeFilter.value?.planId;
          const response: any = await getSystemPlanPageApi({
            ...formValues,
            id: deepLinkPlanId,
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
    customConfig: { storage: true },
    toolbarConfig: {
      custom: true,
      refresh: true,
      resizable: true,
      search: true,
      zoom: true,
    },
  } as VxeTableGridOptions,
});

function applyFormOptions() {
  gridApi.setState({
    formOptions: getFormOptions(planScopeOptions.value, planStateOptions.value),
  });
}

const PLAN_STATE_I18N: Record<string, string> = {
  DRAFT: 'planned.stateDraft',
  EXPIRE: 'planned.stateExpire',
  OBSOLETE: 'planned.stateObsolete',
  PUBLISH: 'planned.statePublished',
};

function planStateText(value?: string, fallback?: string) {
  const key = value ? PLAN_STATE_I18N[value] : '';
  return key ? $t(key) : fallback || value || '';
}

type PlanStateTagType = 'danger' | 'info' | 'primary' | 'success';

function planStateTagType(value?: string): PlanStateTagType {
  if (value === 'PUBLISH') return 'success';
  if (value === 'DRAFT') return 'primary';
  if (value === 'EXPIRE') return 'danger';
  return 'info';
}

function syncDictOptions() {
  const dict = dictInfo.value as Record<string, DictNode>;
  planScopeOptions.value = dict.SCOPE_TYPE?.children || [];
  planStateOptions.value = (dict.PLAN_STATE?.children || []).map((item) => ({
    ...item,
    content: planStateText(item.name, item.content),
  }));
  applyFormOptions();
}

function formatText(prop: 'planScope' | 'planState', value?: string) {
  const source =
    prop === 'planScope' ? planScopeOptions.value : planStateOptions.value;
  return (
    source.find((item) => item.name === value)?.content ||
    (prop === 'planState' ? planStateText(value) : value) ||
    ''
  );
}

function relationNames(row: PlanRow) {
  const names = [
    ...new Set(
      (row.relationships || [])
        .map((item) => item.targetValue)
        .filter(Boolean) as string[],
    ),
  ];
  const preview = names.slice(0, 3).join('、');
  return names.length > 3 ? `${preview} 等` : preview;
}

function relationCount(row: PlanRow) {
  return new Set(
    (row.relationships || [])
      .map((item) => item.targetId || item.targetValue)
      .filter(Boolean),
  ).size;
}

function getSelectedRows() {
  const grid = (gridApi as any).grid;
  const current = (grid?.getCheckboxRecords?.() || []) as PlanRow[];
  const reserve = (grid?.getCheckboxReserveRecords?.() || []) as PlanRow[];
  const rows = [...reserve, ...current];
  const rowMap = new Map<number, PlanRow>();
  rows.forEach((row) => {
    if (row?.id) rowMap.set(row.id, row);
  });
  return [...rowMap.values()];
}

async function refreshList() {
  await (gridApi.reload?.() || gridApi.query?.());
}

async function edit(row: Partial<PlanRow> = {}, type = '') {
  rowType.value = type;
  if (!row?.id) {
    plannedManageRef.value?.open({});
    return;
  }
  const response: any = await getSystemPlanDetailApi({ planId: row.id });
  const detail = response?.data ?? response ?? {};
  const schedules =
    detail.planSchedules ??
    detail.taskSchedules ??
    detail.planScheduleList ??
    [];
  const params = {
    ...detail,
    planId: detail.id ?? detail.planId,
    taskSchedules: schedules,
  };
  delete params.id;
  plannedManageRef.value?.open(params);
}

async function statusEvent(row: PlanRow, planState: 'OBSOLETE' | 'PUBLISH') {
  const titleKey =
    planState === 'PUBLISH'
      ? 'planned.confirmPublish'
      : 'planned.confirmObsolete';
  await ElMessageBox.confirm(
    `${$t(titleKey)}：${row.planName}`,
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );
  try {
    const response: any = await updateSystemPlanApi({
      planId: row.id,
      planState,
    });
    ElMessage.success($t('common.operationSuccess'));
    await refreshList();
  } catch {
    /* error toasted by interceptor */
  }
}

function handleMoreCommand(row: PlanRow, command: string) {
  if (command === 'obsolete') {
    void statusEvent(row, 'OBSOLETE');
  } else if (command === 'delete') {
    void deleteOne(row);
  }
}

async function copyEvent(row: PlanRow) {
  await ElMessageBox.confirm(
    `${$t('planned.confirmCopy')}：${row.planName}`,
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );
  try {
    const response: any = await copySystemPlanApi(row.id);
    ElMessage.success($t('common.operationSuccess'));
    await refreshList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function deleteByIds(planIds: Array<number | string>) {
  try {
    const response: any = await deleteSystemPlanApi({ planIds });
    ElMessage.success($t('common.operationSuccess'));
    await refreshList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function deleteOne(row: PlanRow) {
  await ElMessageBox.confirm(
    `${$t('planned.confirmDelete')}：${row.planName}`,
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );
  await deleteByIds([row.id]);
}

async function deleteBatch() {
  const rows = getSelectedRows();
  if (!rows.length) {
    ElMessage.warning($t('planned.pleaseSelectPlan'));
    return;
  }
  await ElMessageBox.confirm(
    $t('planned.confirmDeleteBatch'),
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );
  await deleteByIds(rows.map((item) => item.id));
}

function viewBindInfo(row: PlanRow) {
  bindInfoRef.value?.open(row);
}

function onManageSuccess() {
  void refreshList();
}

watch(
  dictInfo,
  () => {
    syncDictOptions();
  },
  { deep: true },
);

onMounted(async () => {
  syncDictOptions();
});
</script>

<template>
  <Page auto-content-height>
    <Grid>
      <template #toolbar-actions>
        <div class="toolbar-actions">
          <el-button type="primary" @click="edit({}, 'add')">
            {{ $t('common.add') }}
          </el-button>
          <el-button type="danger" @click="deleteBatch">
            {{ $t('common.batchDelete') }}
          </el-button>
        </div>
      </template>

      <template #planScope="{ row }">
        {{ formatText('planScope', row.planScope) }}
      </template>

      <template #appName="{ row }">
        <div class="plan-relations">
          <span class="plan-relations__count">
            {{
              $t('planned.relationCount', {
                count: relationCount(row),
              })
            }}
          </span>
          <span
            v-if="row.relationships?.length"
            class="plan-relations__names"
            :title="relationNames(row)"
          >
            {{ relationNames(row) }}
          </span>
          <el-button link type="primary" @click.stop="viewBindInfo(row)">
            {{ $t('common.more') }}
          </el-button>
        </div>
      </template>

      <template #planState="{ row }">
        <el-tag
          v-if="row.planState"
          :type="planStateTagType(row.planState)"
          effect="light"
          size="small"
        >
          {{ formatText('planState', row.planState) }}
        </el-tag>
        <span v-else>-</span>
      </template>

      <template #action="{ row }">
        <div class="action-cell table-action-cell">
          <el-button
            v-if="row.planState === 'DRAFT'"
            link
            type="primary"
            @click="statusEvent(row, 'PUBLISH')"
          >
            {{ $t('common.publish') }}
          </el-button>
          <el-button
            v-if="['PUBLISH', 'EXPIRE', 'DRAFT'].includes(row.planState)"
            link
            type="primary"
            @click="copyEvent(row)"
          >
            {{ $t('common.copy') }}
          </el-button>
          <el-button
            v-if="['PUBLISH', 'EXPIRE', 'DRAFT'].includes(row.planState)"
            link
            type="primary"
            @click="edit(row)"
          >
            {{ $t('common.edit') }}
          </el-button>
          <el-button link type="primary" @click="edit(row, 'view')">
            {{ $t('common.view') }}
          </el-button>
          <el-dropdown
            trigger="click"
            @command="handleMoreCommand(row, $event)"
          >
            <el-button link type="primary">
              {{ $t('common.more') }}
              <el-icon class="el-icon--right"><ArrowDown /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled class="plan-more-hint">
                  {{ $t('planned.moreActionHint') }}
                </el-dropdown-item>
                <el-dropdown-item
                  v-if="['PUBLISH', 'EXPIRE'].includes(row.planState)"
                  command="obsolete"
                >
                  {{ $t('common.obsolete') }}
                </el-dropdown-item>
                <el-dropdown-item command="delete" divided>
                  <span class="plan-more-danger">
                    {{ $t('common.delete') }}
                  </span>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </template>
    </Grid>

    <PlannedManageDialog
      ref="plannedManageRef"
      :plan-scope-options="planScopeOptions"
      :row-type="rowType"
      @success="onManageSuccess"
    />
    <BindInfo ref="bindInfoRef" />
  </Page>
</template>

<style scoped>
.toolbar-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.action-cell {
  justify-content: center;
}

.plan-relations {
  display: flex;
  gap: 6px;
  align-items: center;
  justify-content: center;
  min-width: 0;
}

.plan-relations :deep(.el-button) {
  height: auto;
  padding: 0;
  margin-left: 0;
  color: var(--el-color-primary);
  font-size: 12px;
}

.plan-relations :deep(.el-button:hover) {
  color: var(--el-color-primary-light-3);
}

.plan-relations:hover .plan-relations__names {
  color: var(--el-color-primary);
}

.plan-relations__count {
  flex: 0 0 auto;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.plan-relations__names {
  flex: 0 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.plan-more-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary) !important;
}

.plan-more-danger {
  color: var(--el-color-danger);
}

.toolbar-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.toolbar-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}
</style>
