<script setup lang="ts">
// @ts-nocheck
import { computed, ref } from 'vue';

import { Delete, Lock, Unlock } from '#/components/AppIcon/element-plus';
import { $t } from '@vben/locales';

import { useElTableSelectionSync } from '../composables/useElTableSelectionSync';
import TablePagination from './TablePagination.vue';

const props = withDefaults(
  defineProps<{
    columns: any[];
    currentTab: string;
    groupList?: any[];
    groupListLoading?: boolean;
    groupPopoverAccountId?: number | string | null;
    highlightConditions?: any[];
    isCoolApp?: boolean;
    loading?: boolean;
    pagination: { current: number; pageSize: number; total: number };
    selectedRowKeys?: Array<number | string>;
    tableData: any[];
    totalStats?: Record<string, any>;
  }>(),
  {
    groupList: () => [],
    groupListLoading: false,
    groupPopoverAccountId: null,
    highlightConditions: () => [],
    isCoolApp: false,
    loading: false,
    selectedRowKeys: () => [],
    totalStats: () => ({}),
  },
);

const emit = defineEmits<{
  (
    e: 'community-item-click',
    payload: { deviceIp?: string; groupName?: string },
  ): void;
  (e: 'delete'): void;
  (e: 'group-count-click', record: Record<string, any>): void;
  (
    e: 'group-popover-change',
    record: Record<string, any>,
    visible: boolean,
  ): void;
  (e: 'lock'): void;
  (
    e: 'table-change',
    payload: {
      page?: number;
      pageSize?: number;
      prop?: string;
      sortOrder?: 'ascending' | 'descending' | null;
    },
  ): void;
  (e: 'total-posts-click', record: Record<string, any>): void;
  (e: 'unlock'): void;
  (
    e: 'update-remark',
    payload: { accountId: number | string; remark: string },
  ): void;
  (e: 'view-content', record: Record<string, any>): void;
  (e: 'view-device', record: Record<string, any>): void;
  (e: 'view-material', record: Record<string, any>): void;
  (e: 'update:selectedRowKeys', ids: Array<number | string>): void;
}>();

const editingRemarkId = ref<number | string | null>(null);
const editingRemarkValue = ref('');
const tableRef = ref<any>();

const rowKey = (row: Record<string, any>) =>
  props.currentTab === 'account' ? row.accountId : row.id;

const { guardSelectionChange } = useElTableSelectionSync({
  tableRef,
  selectedRowKeys: () => props.selectedRowKeys || [],
  tableData: () => props.tableData || [],
  getRowId: rowKey,
  onClearSelected: () => emit('update:selectedRowKeys', []),
  pagination: () => props.pagination,
});

const hasSelection = computed(() => props.selectedRowKeys.length > 0);

// 酷安热榜无汇总统计；酷安热帖走通用热帖链路，勾选后与其他平台热帖一样展示汇总行
const showSummaryRow = computed(
  () =>
    hasSelection.value && (!props.isCoolApp || props.currentTab === 'hotPost'),
);

const groupedColumns = computed(() =>
  (props.columns || []).filter(
    (g: any) => g && Array.isArray(g.children) && g.children.length > 0,
  ),
);

function getSummaryValue(columnKey: string): string {
  if (!columnKey) return '';
  const tab = props.currentTab || '';
  const isDynamicTab = tab.startsWith('dynamic_');
  const stats = props.totalStats || {};

  const summaryMap: Record<string, string> = isDynamicTab
    ? {
        totalNotes: 'totalNotes',
        views: 'viewCount',
        likes: 'likeCount',
        comments: 'commentCount',
        collects: 'collectCount',
        shares: 'shareCount',
        fansIncrements: 'followerGrowth',
        followerGrowth: 'followerGrowth',
        totalFansIncrement: 'followerGrowth',
        fanIncrement: 'followerGrowth',
        interactions: 'totalInteraction',
        totalInteraction: 'totalInteraction',
        exposures: 'exposureCount',
        exposureCount: 'exposureCount',
      }
    : tab === 'account'
      ? {
          totalNotes: 'totalNotes',
          totalPosts: 'totalPosts',
          followers: 'followCount',
          fans: 'fanCount',
          followersGained: 'fanIncrement',
          totalFansIncrement: 'fanIncrement',
          fanIncrement: 'fanIncrement',
          likeAndCollect: 'likesAndCollections',
          interactions: 'totalInteractions',
          totalInteraction: 'totalInteractions',
          actives: 'activeDuration',
          comments: 'accumulatedComments',
          flowing: 'accumulatedFollows',
          followCount: 'followCount',
          fanCount: 'fanCount',
          totalInteractions: 'totalInteractions',
          activeDuration: 'activeDuration',
          posts: 'totalPlatformPosts',
        }
      : {
          totalNotes: 'totalNotes',
          exposures: 'exposureCount',
          views: 'viewCount',
          likes: 'likeCount',
          comments: 'commentCount',
          collects: 'collectCount',
          shares: 'shareCount',
          fansIncrements: 'followerGrowth',
          interactions: 'totalInteraction',
          totalInteraction: 'totalInteraction',
          exposureCount: 'exposureCount',
        };

  const summaryKey = summaryMap[columnKey];
  if (summaryKey === undefined || summaryKey === null) return '';
  const v = stats[summaryKey];
  if (v === undefined || v === null) return '';
  if (columnKey === 'followersGained' && v > 0) {
    return `+${v}`;
  }
  return formatCellValue(columnKey, v);
}

function getSummaries(param: { columns: any[] }) {
  const { columns } = param;
  return columns.map((column) => {
    if (column.type === 'selection') {
      if (!hasSelection.value) return '';
      const totalNotes = props.totalStats?.totalNotes;
      return `${$t('activity.table.summaryLabel')} ${totalNotes ?? ''}`.trim();
    }
    return getSummaryValue(column.property);
  });
}

function getRowClassName({ row }: { row: Record<string, any> }) {
  return row?.locked === true ? 'locked-row' : 'unlocked-row';
}

function checkCondition(value: any, operator: string, targetValue: any) {
  if (operator === 'empty') {
    return value === null || value === undefined || value === '';
  }
  const numValue = Number.parseFloat(value);
  const numTarget = Number.parseFloat(targetValue);
  if (Number.isNaN(numValue) || Number.isNaN(numTarget)) {
    if (operator === 'gt') return value > targetValue;
    if (operator === 'lt') return value < targetValue;
    if (operator === 'eq') return value === targetValue;
    return false;
  }
  if (operator === 'gt') return numValue > numTarget;
  if (operator === 'lt') return numValue < numTarget;
  if (operator === 'eq') return numValue === numTarget;
  return false;
}

function getHighlightStyle(record: Record<string, any>, fieldKey: string) {
  if (record?.locked === true) {
    return {};
  }
  if (!props.highlightConditions || props.highlightConditions.length === 0) {
    return {};
  }

  const isAccountTab = props.currentTab === 'account';
  const allowedFields = isAccountTab
    ? [
        'totalPosts',
        'followers',
        'followCount',
        'fans',
        'fanCount',
        'followersGained',
        'fanIncrement',
        'likeAndCollect',
        'likesAndCollections',
        'interactions',
        'totalInteractions',
        'interactionRate',
        'clickRate',
        'avgWatchDuration',
        'completionRate',
        'completeRate',
        'actives',
        'activeDuration',
      ]
    : [
        'exposures',
        'exposureCount',
        'views',
        'viewCount',
        'likes',
        'likeCount',
        'comments',
        'commentCount',
        'collects',
        'collectCount',
        'shares',
        'shareCount',
        'fansIncrements',
        'followerGrowth',
        'interactions',
        'totalInteraction',
        'interactionRate',
        'clickRate',
        'avgWatchDuration',
        'completeRate',
        'completionRate',
        'sourceHomepage',
        'homepageRecommend',
        'weightScore',
      ];

  if (!allowedFields.includes(fieldKey)) {
    return {};
  }

  const matchingConditions = props.highlightConditions.filter(
    (condition: any) => condition.field === fieldKey && condition.enabled,
  );

  if (matchingConditions.length === 0) {
    return {};
  }

  let fieldValue = record[fieldKey];

  const percentageFields = [
    'interactionRate',
    'clickRate',
    'completionRate',
    'completeRate',
  ];
  if (percentageFields.includes(fieldKey)) {
    if (typeof fieldValue === 'string') {
      fieldValue = parseFloat(fieldValue.replace('%', ''));
    } else {
      fieldValue = parseFloat(fieldValue);
    }
  }

  if (fieldKey === 'avgWatchDuration' && typeof fieldValue === 'string') {
    fieldValue = parseFloat(fieldValue.replace('s', ''));
  }

  if (typeof fieldValue === 'string' && !isNaN(fieldValue)) {
    fieldValue = parseFloat(fieldValue);
  }

  const conditionGroups = matchingConditions.reduce(
    (groups: Record<string, any[]>, condition: any) => {
      const groupKey = `${condition.color || 'default'}__${fieldKey}`;
      if (!groups[groupKey]) {
        groups[groupKey] = [];
      }
      groups[groupKey].push(condition);
      return groups;
    },
    {},
  );

  const groupKeys = Object.keys(conditionGroups);
  for (const key of groupKeys) {
    const groupConditions = conditionGroups[key];
    const allMatched = groupConditions.every((condition: any) =>
      checkCondition(fieldValue, condition.operator, condition.value),
    );

    if (allMatched) {
      const condition = groupConditions[0];
      return {
        backgroundColor: condition.color,
        padding: '2px 8px',
        borderRadius: '2px',
      };
    }
  }

  return {};
}

function handleSelectionChange(rows: Record<string, any>[]) {
  guardSelectionChange(() => {
    emit(
      'update:selectedRowKeys',
      rows.map((row) => rowKey(row)).filter((id) => id != null),
    );
  });
}

function handleSortChange(payload: {
  order: 'ascending' | 'descending' | null;
  prop: string;
}) {
  emit('table-change', { prop: payload.prop, sortOrder: payload.order });
}

function handlePageChange(page: number) {
  emit('table-change', { page });
}

function handlePageSizeChange(pageSize: number) {
  emit('table-change', { page: 1, pageSize });
}

function beginEditRemark(record: Record<string, any>) {
  editingRemarkId.value = rowKey(record);
  editingRemarkValue.value = record.remark || '';
}

function saveRemark(record: Record<string, any>) {
  emit('update-remark', {
    accountId: rowKey(record),
    remark: editingRemarkValue.value,
  });
  editingRemarkId.value = null;
  editingRemarkValue.value = '';
}

function hasDisplayValue(value: unknown) {
  return value !== null && value !== undefined && `${value}`.trim() !== '';
}

function stripHtmlTags(html: unknown) {
  if (html === null || html === undefined) return '';
  const text = `${html}`;
  const temp = document.createElement('div');
  temp.innerHTML = text;
  return temp.textContent || temp.innerText || '';
}

/** 采集端 title 会带「笔记,」「视频,」前缀，展示前统一清洗 */
const TITLE_PREFIX_REG = /^(笔记|视频)[，,]\s*/;
const PERCENT_FIELDS = [
  'interactionRate',
  'clickRate',
  'completionRate',
  'completeRate',
  'exitRate2s',
];

function cleanTitleText(value: unknown) {
  return stripHtmlTags(value).replace(TITLE_PREFIX_REG, '').trim();
}

/** 统一带单位展示：百分比补 %，播放时长补 s，空值统一 - */
function formatCellValue(columnKey: string, value: unknown) {
  if (!hasDisplayValue(value)) return '-';
  const raw = `${value}`.trim();
  if (PERCENT_FIELDS.includes(columnKey)) {
    const num = Number.parseFloat(raw.replace('%', ''));
    return Number.isNaN(num) ? raw : `${num}%`;
  }
  if (columnKey === 'avgWatchDuration') {
    const num = Number.parseFloat(raw.replace('s', ''));
    return Number.isNaN(num) ? raw : `${num}s`;
  }
  // 后端 SUM 结果可能为 1234.0 形式，去掉无意义的小数尾巴
  if (/^-?\d+\.0+$/.test(raw)) {
    return raw.replace(/\.0+$/, '');
  }
  return raw;
}

defineExpose({
  clearSelection: () => tableRef.value?.clearSelection(),
});
</script>

<template>
  <div class="table-wrapper">
    <div class="actions">
      <el-tooltip :content="$t('activity.table.lockTooltip')">
        <el-button text @click="emit('lock')">
          <el-icon :size="16"><Lock /></el-icon>
          <span class="action-label">{{
            $t('activity.table.lockTooltip')
          }}</span>
        </el-button>
      </el-tooltip>
      <el-tooltip :content="$t('activity.table.unlockTooltip')">
        <el-button text @click="emit('unlock')">
          <el-icon :size="16"><Unlock /></el-icon>
          <span class="action-label">{{
            $t('activity.table.unlockTooltip')
          }}</span>
        </el-button>
      </el-tooltip>
      <el-tooltip :content="$t('activity.table.deleteTooltip')">
        <el-button text type="danger" @click="emit('delete')">
          <el-icon :size="16"><Delete /></el-icon>
          <span class="action-label">{{
            $t('activity.table.deleteTooltip')
          }}</span>
        </el-button>
      </el-tooltip>
    </div>

    <el-table
      ref="tableRef"
      v-loading="loading"
      :data="tableData"
      :row-key="rowKey"
      :row-class-name="getRowClassName"
      border
      :show-summary="showSummaryRow"
      :summary-method="getSummaries"
      :tooltip-options="{ popperClass: 'activity-table-tooltip' }"
      @selection-change="handleSelectionChange"
      @sort-change="handleSortChange"
    >
      <!-- 汇总文案写在勾选列：列宽过小会裁字，过大占版面 -->
      <el-table-column
        type="selection"
        min-width="60"
        width="60"
        align="center"
        header-align="center"
      />
      <el-table-column
        v-for="group in groupedColumns"
        :key="group.key"
        :label="group.label"
        align="center"
        header-align="center"
      >
        <el-table-column
          v-for="column in group.children"
          :key="column.key"
          :label="column.label"
          :prop="column.key"
          align="center"
          header-align="center"
          :min-width="column.width || 100"
          :show-overflow-tooltip="!!column.ellipsis"
          :sortable="column.isSort ? 'custom' : false"
        >
          <template #default="{ row }">
            <template v-if="column.key === 'totalPosts'">
              <a
                class="link text-ellipsis-cell"
                :style="getHighlightStyle(row, 'totalPosts')"
                @click="emit('total-posts-click', row)"
                >{{ row[column.key] }}</a
              >
            </template>
            <template v-else-if="column.key === 'content' && isCoolApp">
              <el-tooltip
                :disabled="!hasDisplayValue(row[column.key])"
                :content="cleanTitleText(row[column.key])"
                placement="top"
                popper-class="activity-table-tooltip"
              >
                <div class="text-ellipsis-cell">
                  {{ cleanTitleText(row[column.key]) || '-' }}
                </div>
              </el-tooltip>
            </template>
            <template v-else-if="column.key === 'content' && !isCoolApp">
              <el-button size="small" @click="emit('view-content', row)">{{
                $t('activity.table.contentButton')
              }}</el-button>
              <el-button size="small" @click="emit('view-material', row)">{{
                $t('activity.table.materialButton')
              }}</el-button>
            </template>
            <template v-else-if="column.key === 'deviceIp'">
              <a
                class="link text-ellipsis-cell"
                :style="getHighlightStyle(row, 'deviceIp')"
                @click="emit('view-device', row)"
                >{{ row.deviceIp || row.deviceNum || '-' }}</a
              >
            </template>
            <template v-else-if="column.key === 'groupNum'">
              <el-popover
                trigger="click"
                placement="right"
                :width="260"
                @show="emit('group-count-click', row)"
              >
                <template #reference>
                  <a class="link" :style="getHighlightStyle(row, 'groupNum')">{{
                    row.groupNum || 0
                  }}</a>
                </template>
                <div v-if="groupListLoading">{{ $t('common.loading') }}</div>
                <div v-else-if="groupList?.length">
                  <div
                    v-for="(group, index) in groupList"
                    :key="index"
                    class="group-item"
                    @click="
                      emit('community-item-click', {
                        deviceIp: row.deviceIp,
                        groupName: group.groupName,
                      })
                    "
                  >
                    <span>{{ group.groupName }}</span>
                    <span>{{ group.groupMemberCount || 0 }}</span>
                  </div>
                </div>
                <div v-else>{{ $t('activity.table.noGroupInfo') }}</div>
              </el-popover>
            </template>
            <template v-else-if="column.key === 'remark'">
              <el-input
                v-if="editingRemarkId === rowKey(row)"
                v-model="editingRemarkValue"
                size="small"
                @blur="saveRemark(row)"
                @keyup.enter="saveRemark(row)"
              />
              <span v-else class="remark" @dblclick="beginEditRemark(row)">{{
                row.remark || '-'
              }}</span>
            </template>
            <template v-else-if="column.key === 'followersGained'">
              <span
                class="text-ellipsis-cell"
                :style="getHighlightStyle(row, column.key)"
              >
                {{
                  row[column.key] > 0
                    ? `+${row[column.key]}`
                    : formatCellValue(column.key, row[column.key])
                }}
              </span>
            </template>
            <template v-else>
              <span
                class="text-ellipsis-cell"
                :style="getHighlightStyle(row, column.key)"
                >{{ formatCellValue(column.key, row[column.key]) }}</span
              >
            </template>
          </template>
        </el-table-column>
      </el-table-column>
    </el-table>

    <TablePagination
      :total="pagination.total"
      :page-size="pagination.pageSize"
      :current-page="pagination.current"
      @current-change="handlePageChange"
      @size-change="handlePageSizeChange"
    />
  </div>
</template>

<style scoped>
.table-wrapper {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
}

.table-wrapper :deep(> .el-table) {
  flex: 0 1 auto;
  width: 100%;
}

/* 表头与排序图标同一行；去掉左右 padding，列名不显示省略号 */
.table-wrapper :deep(.el-table__header .el-table__cell) {
  padding-left: 0;
  padding-right: 0;
}

.table-wrapper :deep(.el-table__header .el-table__cell .cell) {
  padding-left: 0;
  padding-right: 0;
  overflow: visible;
  text-overflow: clip;
  white-space: nowrap;
  word-break: keep-all;
}

.action-label {
  margin-left: 4px;
  font-size: 12px;
}

.actions {
  display: flex;
  align-items: center;
  gap: 2px;
  margin-bottom: 0;
}

.actions :deep(.el-button.is-text) {
  padding: 4px 6px;
  min-width: auto;
}
.link {
  color: var(--el-color-primary);
  cursor: pointer;
}

.text-ellipsis-cell {
  display: block;
  width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.group-item {
  display: flex;
  justify-content: space-between;
  padding: 4px 0;
  cursor: pointer;
}
.remark {
  cursor: pointer;
}

/* 锁定行：使用主题灰阶，避免黑底场景发白 */
:deep(.el-table__body tr.locked-row > .el-table__cell) {
  background-color: var(--el-fill-color-light, #e8e8e8) !important;
  color: var(--el-text-color-secondary);
}

:deep(.el-table__body tr.locked-row) {
  background-color: var(--el-fill-color, #f5f5f5);
}

:deep(.el-table__body tr.locked-row > .el-table__cell .cell) {
  color: var(--el-text-color-secondary);
}

:deep(.el-table__body tr.locked-row .link) {
  color: var(--el-text-color-secondary);
}

:deep(.el-table__body tr.locked-row .el-tag) {
  filter: grayscale(0.35);
  opacity: 0.9;
}

/* 解锁后显式还原，避免切 Tab 后锁定样式残留 */
:deep(.el-table__body tr.unlocked-row > .el-table__cell) {
  background-color: var(--el-bg-color) !important;
  color: var(--el-text-color-regular) !important;
}
:deep(.el-table__footer .el-table__cell:not(:first-child) .cell) {
  color: var(--el-color-primary);
}

/* 汇总行：禁止窄列内竖排换行，高度与数据行一致 */
:deep(.el-table__footer .el-table__cell .cell) {
  writing-mode: horizontal-tb;
  white-space: nowrap;
  line-height: 22px;
  word-break: keep-all;
  overflow: visible;
}

/* 勾选列内放汇总文案：避免被 .cell 默认样式裁切 */
:deep(.el-table__footer .el-table__cell:first-child .cell) {
  padding-left: 8px;
  padding-right: 8px;
}

:deep(.el-table__footer .el-table__cell) {
  padding-top: 6px;
  padding-bottom: 6px;
  text-align: center;
}

html.dark .table-wrapper :deep(.el-table),
body.dark .table-wrapper :deep(.el-table),
.dark .table-wrapper :deep(.el-table) {
  --el-table-border-color: var(--el-border-color);
}

html.dark .table-wrapper :deep(.el-table__body tr.locked-row > .el-table__cell),
body.dark .table-wrapper :deep(.el-table__body tr.locked-row > .el-table__cell),
.dark .table-wrapper :deep(.el-table__body tr.locked-row > .el-table__cell) {
  background-color: var(--el-fill-color-darker) !important;
}

html.dark .table-wrapper :deep(.el-table__body tr.locked-row),
body.dark .table-wrapper :deep(.el-table__body tr.locked-row),
.dark .table-wrapper :deep(.el-table__body tr.locked-row) {
  background-color: var(--el-fill-color-dark);
}
</style>

<style lang="less">
.activity-table-tooltip {
  max-width: min(480px, 80vw);

  .el-tooltip__content {
    white-space: pre-wrap;
    word-break: break-word;
  }
}
</style>
