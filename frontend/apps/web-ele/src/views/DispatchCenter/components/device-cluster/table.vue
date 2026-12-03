<script lang="ts" setup>
import type { DeviceClusterRow } from '../../device-pool/types';
import type { DeviceClusterTableExpose } from './table.config';
import type { TableInstance } from 'element-plus';

import { computed, nextTick, reactive, ref, watch } from 'vue';
import { $t } from '@vben/locales';
import { ArrowDown } from '@element-plus/icons-vue';
import { getTableColumnDefs } from './table.config';
import { fetchClusterDevices } from './service';

defineOptions({ name: 'DeviceClusterTable' });

const props = withDefaults(
  defineProps<{
    data?: DeviceClusterRow[];
    autoFetch?: boolean;
    current?: number;
    size?: number;
    total?: number;
    condition?: string;
    deviceStatus?: string;
    eventTaskStatus?: string;
    tagId?: string[];
    suiteIds?: string[];
    healthFilter?: boolean;
    deviceSourceFilter?: 'project' | 'event' | null;
    /** 需要自动选中的行 ID 列表 */
    selectedRowIds?: string[];
    projectId?: string;
    eventProjectId?: string;
    appId?: string;
    /** 后端筛选指定设备 ID，null 不限制 */
    maxSelectDevice?: string | null;
    /** 矩阵带入：按 deviceIds 搜索 */
    matrixDeviceIds?: string[];
  }>(),
  {
    autoFetch: false,
    current: 1,
    size: 10,
    total: 0,
    condition: '',
    deviceStatus: '',
    eventTaskStatus: '',
    tagId: () => [],
    suiteIds: () => [],
    healthFilter: true,
    deviceSourceFilter: null,
    selectedRowIds: () => [],
    projectId: undefined,
    eventProjectId: undefined,
    appId: undefined,
    matrixDeviceIds: () => [],
  },
);

const emit = defineEmits<{
  /** 单行勾选切换 */
  'toggle-device': [row: DeviceClusterRow, checked: boolean];
  /** 当前页全选/取消全选 */
  'toggle-all-current': [rows: DeviceClusterRow[], checked: boolean];
  /** 页码变更（v-model:current） */
  'update:current': [page: number];
  /** 每页条数变更（v-model:page-size） */
  'update:page-size': [size: number];
  /** 数据总量变更 */
  'update:total': [total: number];
  /** 表头菜单：选择全部筛选结果（跨页） */
  'select-all-filtered': [];
}>();

const tableData = ref<DeviceClusterRow[]>(props.data ?? []);
const internalLoading = ref(false);
const internalPagination = reactive({
  current: props.current,
  size: props.size,
  total: props.total,
});

const columnDefs = getTableColumnDefs();

/** el-table 实例引用 */
const tableRef = ref<TableInstance>();

defineExpose<DeviceClusterTableExpose>({
  getSearchParams,
  loadData,
  tableData,
  elTable: tableRef,
});

// ======================== 自定义选择列 ========================

/** 外部传入的选中设备 ID → O(1) Set */
const selectedRowIdSet = computed<Set<string>>(
  () => new Set(props.selectedRowIds ?? []),
);

/** 当前页是否全选 */
const isCurrentPageAllSelected = computed(
  () =>
    tableData.value.length > 0 &&
    tableData.value.every((r) => selectedRowIdSet.value.has(r.deviceId)),
);

/** 当前页是否半选 */
const isCurrentPageIndeterminate = computed(
  () =>
    !isCurrentPageAllSelected.value &&
    tableData.value.some((r) => selectedRowIdSet.value.has(r.deviceId)),
);

// ======================== 数据加载 ========================

/** 合并外部 props 为查询参数 */
function getSearchParams() {
  return {
    current: internalPagination.current,
    size: internalPagination.size,
    condition: props.condition || undefined,
    deviceStatus: props.deviceStatus || undefined,
    eventTaskStatus: props.eventTaskStatus || undefined,
    tagId: props.tagId?.length ? props.tagId : undefined,
    suiteIds: props.suiteIds?.length ? props.suiteIds : undefined,
    healthFilter: props.healthFilter,
    deviceSourceFilter: props.deviceSourceFilter ?? undefined,
    projectId: props.projectId || undefined,
    deviceIds: props.matrixDeviceIds?.length
      ? props.matrixDeviceIds
      : props.deviceSourceFilter === 'event' && props.selectedRowIds?.length
        ? props.selectedRowIds
        : undefined,
    eventProjectId: props.eventProjectId || undefined,
    appId: props.appId || undefined,
    maxSelectDevice: props.maxSelectDevice?.split(',') || undefined,
  };
}

/** 请求序号：筛选/翻页快速切换时，只采纳最后一次请求的结果（L4 竞态保护） */
let loadSeq = 0;

async function loadData() {
  if (!props.autoFetch) return;
  const seq = ++loadSeq;
  internalLoading.value = true;
  await nextTick();
  try {
    const res = await fetchClusterDevices(getSearchParams());
    if (seq !== loadSeq) return; // 已有更新的请求，丢弃旧结果
    tableData.value = res.items;
    internalPagination.total = res.total;
    emit('update:total', res.total);
  } catch (error) {
    if (seq !== loadSeq) return;
    console.warn('[DeviceClusterTable] 加载设备列表失败:', error);
  } finally {
    // 仅最后一次请求负责关闭 loading
    if (seq === loadSeq) internalLoading.value = false;
  }
}

// ======================== Watchers ========================

/** 搜索/筛选条件变化 → 回到第一页并重新加载 */
watch(
  () => [
    props.condition,
    props.deviceStatus,
    props.eventTaskStatus,
    props.tagId,
    props.suiteIds,
    props.healthFilter,
    props.deviceSourceFilter,
    props.matrixDeviceIds,
  ],
  () => {
    if (props.autoFetch) {
      internalPagination.current = 1;
      loadData();
    }
  },
  { immediate: true },
);

/** 父组件变更 current/size → 同步内部分页 */
watch(
  () => [props.current, props.size],
  () => {
    internalPagination.current = props.current;
    internalPagination.size = props.size;
  },
);

// ======================== 分页事件 ========================

function onHeaderCommand(cmd: string) {
  if (cmd === 'all') emit('select-all-filtered');
  else emit('toggle-all-current', tableData.value, true);
}

function handlePageChange(page: number) {
  if (props.autoFetch) {
    internalPagination.current = page;
    loadData();
  }
  emit('update:current', page);
}

function handleSizeChange(size: number) {
  internalPagination.size = size;
  if (props.autoFetch) {
    internalPagination.current = 1;
    loadData();
  }
  emit('update:page-size', size);
}
</script>

<template>
  <div class="device-cluster-table" v-loading="internalLoading">
    <el-table
      ref="tableRef"
      :data="autoFetch ? tableData : data"
      style="width: 100%"
      :border="false"
      row-key="deviceId"
    >
      <!-- 自定义选择列，替代 el-table type="selection" → 消除 toggleRowSelection 反馈环 -->
      <el-table-column width="50" align="center" fixed="left">
        <template #header>
          <div class="header-select">
            <el-checkbox
              :model-value="isCurrentPageAllSelected"
              :indeterminate="isCurrentPageIndeterminate"
              @change="
                (checked: boolean) =>
                  $emit('toggle-all-current', tableData, checked)
              "
            />
            <el-dropdown
              trigger="click"
              @command="(cmd: string) => onHeaderCommand(cmd)"
            >
              <el-icon class="header-select-more"><ArrowDown /></el-icon>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="current">
                    {{ $t('dispatchCenter.deviceCluster.modal.selectCurrentPage') }}
                  </el-dropdown-item>
                  <el-dropdown-item command="all">
                    {{ $t('dispatchCenter.deviceCluster.modal.selectAllFiltered') }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </template>
        <template #default="{ row }">
          <el-checkbox
            :model-value="selectedRowIdSet.has(row.deviceId)"
            @change="(checked: boolean) => $emit('toggle-device', row, checked)"
          />
        </template>
      </el-table-column>

      <template v-for="col in columnDefs" :key="col.prop">
        <el-table-column
          :prop="col.prop"
          :label="col.label"
          :min-width="col.minWidth"
          :align="col.align || 'center'"
        >
          <template #default="{ row }">
            <slot v-if="col.slot" :name="col.slot" :row="row">
              {{ row[col.prop as keyof DeviceClusterRow] }}
            </slot>
            <template v-else>{{
              row[col.prop as keyof DeviceClusterRow]
            }}</template>
          </template>
        </el-table-column>
      </template>
    </el-table>

    <div class="pagination-wrapper">
      <el-pagination
        size="small"
        background
        :current-page="internalPagination.current"
        :page-size="internalPagination.size"
        :total="internalPagination.total"
        :page-sizes="[10, 15, 30, 50]"
        layout="total, sizes, prev, pager, next, jumper"
        @current-change="handlePageChange"
        @size-change="handleSizeChange"
      />
    </div>
  </div>
</template>

<style lang="scss" scoped>
.device-cluster-table {
  width: 100%;

  :deep(.el-table__header-wrapper) {
    .el-table__header {
      .el-table__cell {
        background-color: var(--el-fill-color-light);
      }
    }
  }
}

.header-select {
  display: inline-flex;
  align-items: center;
  gap: 2px;

  .header-select-more {
    cursor: pointer;
    font-size: 12px;
    color: var(--el-text-color-secondary);

    &:hover {
      color: var(--el-color-primary);
    }
  }
}

.pagination-wrapper {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  width: 100%;
  padding-top: 12px;
}
</style>
