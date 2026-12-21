<script lang="ts" setup>
import { computed, reactive, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import { $t } from '@vben/locales';
import { Refresh, Close } from '#/components/AppIcon/element-plus';
import { confirm, useVbenModal } from '@vben/common-ui';
import { useDispatchTaskStore } from '#/store';

import type { DeviceClusterRow } from '../../device-pool/types';
import type { DeviceClusterTableExpose } from './table.config';
import DeviceClusterSearch from './search.vue';
import DeviceClusterTable from './table.vue';
import {
  pauseDispatchTaskApi,
  refreshDispatchRunCountApi,
  unbindDispatchEventApi,
} from '#/api';
import { collectAllFiltered } from '../../device-pool/deviceFilters';
import { resolveRpaTaskId } from './pauseTask';
import { fetchClusterDevices } from './service';

defineOptions({ name: 'DeviceClusterModal' });

const props = withDefaults(
  defineProps<{
    /** 是否显示【仅查看项目关联设备】筛选条件 */
    showProjectFilter?: boolean;
    showProjectFilterDefaultValue?: boolean;
    /** 是否显示【仅查看事件添加设备】筛选条件 */
    showEventDeviceFilter?: boolean;
    /** 最大可选设备数量，null 不限制 */
    maxSelectCount?: number | null;
    /** 后端筛选设备 ID，null 不限制 */
    maxSelectDevice?: string | null;
  }>(),
  {
    showProjectFilter: false,
    showProjectFilterDefaultValue: true,
    showEventDeviceFilter: false,
    maxSelectCount: null,
    maxSelectDevice: null,
  },
);

// ========== Pinia Store ==========
const dispatchStore = useDispatchTaskStore();

// ========== 数据状态 ==========

/**
 * 唯一选中数据源 —— 所有操作（全选/取消/单选/assignMount/removeTask）
 * 均基于此数组。自定义选择列的勾选态由 selectedDeviceIds 派生，翻页时自动回显。
 */
const selectedDeviceRows = ref<DeviceClusterRow[]>([]);

/** 选中设备 ID 列表（派生，供 table 绑定） */
const selectedDeviceIds = computed(() =>
  selectedDeviceRows.value.map((r) => r.deviceId),
);

/** 选中设备总数（派生） */
const selectedCount = computed(() => selectedDeviceRows.value.length);

const tableRef = ref<DeviceClusterTableExpose>();

/** 矩阵带入待展示设备（顶部手动一键全选，不自动勾选） */
const matrixDevices = ref<Array<{ deviceId: string; deviceIp?: string }>>([]);
/** 点「选中」后按 deviceIds 搜索 */
const matrixFilterActive = ref(false);

const matrixDeviceIds = computed(() =>
  matrixDevices.value.map((d) => d.deviceId).filter(Boolean),
);

const projectId = ref<string | undefined>(undefined);

const pagination = reactive({
  current: 1,
  size: 10,
  total: 0,
});

const searchValues = reactive({
  condition: '',
  deviceStatus: '',
  eventTaskStatus: '',
  tagId: [] as string[],
  suiteIds: [] as string[],
});

const eventProjectId = ref<string | undefined>(undefined);
const appId = ref<string | undefined>(undefined);

const healthFilter = ref(true);
const checkProjectValue = ref(false);
/** 设备来源筛选：null=全部, 'project'=项目, 'event'=事件（复选框互斥） */
const deviceSourceFilter = ref<'project' | 'event' | null>(null);

/** 代表新增、编辑事件时，执行了取消设备与事件关联的操作 */
const isRemoveEvent = ref(false);

// ========== 搜索 ==========
function handleSearch(values: {
  condition?: string;
  deviceStatus?: string;
  eventTaskStatus?: string;
  tagId?: string[];
  suiteIds?: string[];
}) {
  searchValues.condition = values.condition || '';
  searchValues.deviceStatus = values.deviceStatus || '';
  searchValues.eventTaskStatus = values.eventTaskStatus || '';
  searchValues.tagId = values.tagId || [];
  searchValues.suiteIds = values.suiteIds || [];
  pagination.current = 1;
}

// ========== 分页 ==========
function handlePageChange(page: number) {
  pagination.current = page;
}

function handleSizeChange(size: number) {
  pagination.size = size;
  pagination.current = 1;
}

// ========== 选中行（跨分页） ==========

/**
 * 单行勾选/取消勾选（自定义选择列 emit → 直接操作 selectedDeviceRows）
 * 无 feedback 循环：checkbox 的 :model-value 由 selectedDeviceIds 派生，用户操作仅修改数组。
 */
function handleRowToggle(row: DeviceClusterRow, checked: boolean) {
  if (checked) {
    // 超出最大可选数量时阻止添加
    if (
      props.maxSelectCount != null &&
      selectedDeviceRows.value.length >= props.maxSelectCount
    ) {
      ElMessage.warning(
        $t('dispatchCenter.deviceCluster.modal.maxSelectReached', {
          count: props.maxSelectCount,
        }),
      );
      return;
    }
    selectedDeviceRows.value = [...selectedDeviceRows.value, row];
  } else {
    selectedDeviceRows.value = selectedDeviceRows.value.filter(
      (r) => r.deviceId !== row.deviceId,
    );
  }
  // syncToParent();
}

/**
 * 当前页全选/取消全选（表头 checkbox 操作）
 */
function handleSelectAllCurrentPage(
  rows: DeviceClusterRow[],
  checked: boolean,
) {
  if (checked) {
    // 全选当前页：合并已有选中 + 当前页去重
    const existing = new Map(
      selectedDeviceRows.value.map((r) => [r.deviceId, r]),
    );
    for (const row of rows) {
      if (
        props.maxSelectCount != null &&
        existing.size >= props.maxSelectCount
      ) {
        break;
      }
      existing.set(row.deviceId, row);
    }
    selectedDeviceRows.value = [...existing.values()];
  } else {
    // 取消全选当前页
    const pageIds = new Set(rows.map((r) => r.deviceId));
    selectedDeviceRows.value = selectedDeviceRows.value.filter(
      (r) => !pageIds.has(r.deviceId),
    );
  }
  // syncToParent();
}

function getSelectedRows(): DeviceClusterRow[] {
  return selectedDeviceRows.value;
}

/** 同步选中数据到父组件（通过 modalApi.setData） */
// function syncToParent() {
// modalApi.setData({
//   selectedRows: selectedDeviceRows.value,
//   isRemoveEvent: isRemoveEvent.value,
// });
// }

// ========== 连接性状态映射 ==========
// computed：$t 依赖全局 i18n locale，语言切换后标签自动更新
const deviceStatusLabelMap = computed<
  Record<string, { label: string; color: string }>
>(() => ({
  ONLINE: {
    label: $t('dispatchCenter.deviceCluster.modal.online'),
    color: '#67c23a',
  },
  OFFLINE: {
    label: $t('dispatchCenter.deviceCluster.modal.offline'),
    color: '#f56c6c',
  },
}));

// ========== 刷新运行次数 ==========
async function handleRefreshRunCount(row: DeviceClusterRow) {
  try {
    const res = await refreshDispatchRunCountApi({
      projectId: projectId.value ?? '',
      deviceId: row.deviceId,
    });
    row.operationNum = res.data || 0;
    ElMessage.success($t('dispatchCenter.deviceCluster.modal.refreshSuccess'));
  } catch (error) {
    console.warn('[DeviceClusterModal] 刷新运行次数失败:', error);
    ElMessage.error($t('dispatchCenter.deviceCluster.modal.refreshFailed'));
  }
}

// ========== 业务调度状态：暂停该设备上的任务 ==========
/** 防止同一设备重复点击 */
const pausingDeviceIds = ref<Set<string>>(new Set());

async function handlePauseTask(eventInfo: Record<string, any>, row: DeviceClusterRow) {
  const rapTaskId = resolveRpaTaskId(
    eventInfo,
    row.deviceId,
    dispatchStore.jobTasks as any[],
  );
  if (!rapTaskId) {
    ElMessage.warning($t('dispatchCenter.deviceCluster.modal.pauseNoTask'));
    return;
  }
  try {
    await confirm({
      title: $t('dispatchCenter.deviceCluster.modal.pauseConfirmTitle'),
      content: $t('dispatchCenter.deviceCluster.modal.pauseConfirmContent', {
        device: row.deviceIp || row.deviceId,
      }),
      icon: 'warning',
    });
  } catch {
    return; // 用户取消
  }
  if (pausingDeviceIds.value.has(row.deviceId)) return;
  pausingDeviceIds.value.add(row.deviceId);
  try {
    await pauseDispatchTaskApi({ rapTaskId });
    ElMessage.success($t('dispatchCenter.deviceCluster.modal.pauseSuccess'));
    await tableRef.value?.loadData();
  } catch (error) {
    console.warn('[DeviceClusterModal] 暂停任务失败:', error);
    ElMessage.error($t('dispatchCenter.deviceCluster.modal.pauseFailed'));
  } finally {
    pausingDeviceIds.value.delete(row.deviceId);
  }
}

// ========== 选择全部筛选结果（跨页） ==========
const SELECT_ALL_MAX = 2000;
const selectingAll = ref(false);

async function handleSelectAllFiltered() {
  if (selectingAll.value) return;
  const base = tableRef.value?.getSearchParams?.();
  if (!base) return;
  selectingAll.value = true;
  try {
    const { items, total, truncated } = await collectAllFiltered<DeviceClusterRow>(
      async (page, size) => {
        const r = await fetchClusterDevices({
          ...(base as any),
          current: page,
          size,
        });
        return { items: r.items, total: r.total };
      },
      { max: SELECT_ALL_MAX, pageSize: 100 },
    );
    const merged = new Map(selectedDeviceRows.value.map((r) => [r.deviceId, r]));
    let capped = false;
    for (const row of items) {
      if (props.maxSelectCount != null && merged.size >= props.maxSelectCount) {
        capped = true;
        break;
      }
      merged.set(row.deviceId, row);
    }
    selectedDeviceRows.value = [...merged.values()];
    if (capped) {
      ElMessage.warning(
        $t('dispatchCenter.deviceCluster.modal.maxSelectReached', {
          count: props.maxSelectCount,
        }),
      );
    } else if (truncated) {
      ElMessage.warning(
        $t('dispatchCenter.deviceCluster.modal.selectAllFilteredTruncated', {
          max: SELECT_ALL_MAX,
          total,
        }),
      );
    } else {
      ElMessage.success(
        $t('dispatchCenter.deviceCluster.modal.selectAllFilteredDone', {
          count: items.length,
        }),
      );
    }
  } catch (error) {
    console.warn('[DeviceClusterModal] 选择全部筛选结果失败:', error);
    ElMessage.error($t('dispatchCenter.deviceCluster.modal.selectAllFilteredFailed'));
  } finally {
    selectingAll.value = false;
  }
}

// ========== 解绑事件 ==========
async function handleUnbindEvent(
  eventId: string,
  deviceId: string,
  row: DeviceClusterRow,
) {
  confirm({
    title: $t('dispatchCenter.deviceCluster.modal.unbindConfirmTitle'),
    content: $t('dispatchCenter.deviceCluster.modal.unbindConfirmContent'),
    icon: 'warning',
  }).then(async () => {
    try {
      await unbindDispatchEventApi({ eventId, deviceId });
      ElMessage.success($t('dispatchCenter.deviceCluster.modal.unbindSuccess'));

      // 刷新表格数据
      await tableRef.value?.loadData();

      if (!props.showEventDeviceFilter) {
        dispatchStore.fetchTimelineEvents(projectId.value);
      } else {
        handleRemoveTask(row);
        isRemoveEvent.value = true;
      }
    } catch (error) {
      console.warn('[DeviceClusterModal] 解绑事件失败:', error);
      ElMessage.error($t('dispatchCenter.deviceCluster.modal.unbindFailed'));
    }
  });
}

// ========== 分配挂载 ==========
function handleMountDevice(row: DeviceClusterRow) {
  const idx = selectedDeviceRows.value.findIndex(
    (r) => r.deviceId === row.deviceId,
  );
  if (idx >= 0) {
    selectedDeviceRows.value = selectedDeviceRows.value.filter(
      (_, i) => i !== idx,
    );
  } else {
    if (
      props.maxSelectCount != null &&
      selectedDeviceRows.value.length >= props.maxSelectCount
    ) {
      ElMessage.warning(
        $t('dispatchCenter.deviceCluster.modal.maxSelectReached', {
          count: props.maxSelectCount,
        }),
      );
      return;
    }
    selectedDeviceRows.value = [...selectedDeviceRows.value, row];
  }
  // syncToParent();
}

// ========== 编入当前任务 ==========
function handleAssignToTask() {
  const rows = getSelectedRows();
  if (props.maxSelectCount != null && rows.length > props.maxSelectCount) {
    ElMessage.warning(
      $t('dispatchCenter.deviceCluster.modal.maxSelectReached', {
        count: props.maxSelectCount,
      }),
    );
    return;
  }
  modalApi.setData({ selectedRows: rows, isRemoveEvent: isRemoveEvent.value });
  modalApi.close();
}

function handleCancel() {
  modalApi.close();
}

// ========== 移除任务 ==========
function handleRemoveTask(row: DeviceClusterRow) {
  selectedDeviceRows.value = selectedDeviceRows.value.filter(
    (r) => r.deviceId !== row.deviceId,
  );
  // syncToParent();
}

/** 矩阵顶部「选中」：按 deviceIds 搜索并勾选；再点取消筛选与勾选 */
function handleSelectAllMatrixDevices() {
  if (!matrixDeviceIds.value.length) return;

  if (matrixFilterActive.value) {
    matrixFilterActive.value = false;
    const idSet = new Set(matrixDeviceIds.value);
    const ipSet = new Set(
      matrixDevices.value.map((d) => d.deviceIp).filter(Boolean),
    );
    selectedDeviceRows.value = selectedDeviceRows.value.filter(
      (r) => !idSet.has(r.deviceId) && !ipSet.has(r.deviceIp),
    );
    return;
  }

  matrixFilterActive.value = true;
  pagination.current = 1;

  const next = new Map(
    selectedDeviceRows.value.map((r) => [r.deviceId || r.deviceIp, r]),
  );
  for (const item of matrixDevices.value) {
    const key = item.deviceId || item.deviceIp;
    if (!key || next.has(key)) continue;
    next.set(key, {
      deviceId: item.deviceId,
      deviceIp: item.deviceIp,
    } as DeviceClusterRow);
  }
  let list = [...next.values()];
  if (props.maxSelectCount != null && list.length > props.maxSelectCount) {
    ElMessage.warning(
      $t('dispatchCenter.deviceCluster.modal.maxSelectReached', {
        count: props.maxSelectCount,
      }),
    );
    list = list.slice(0, props.maxSelectCount);
  }
  selectedDeviceRows.value = list;
}

// ========== Modal ==========
const [Modal, modalApi] = useVbenModal({
  title: $t('dispatchCenter.deviceCluster.modal.title'),
  fullscreenButton: true,
  draggable: true,
  showConfirmButton: false,
  showCancelButton: false,
  onCancel() {
    modalApi.close();
  },
  onOpenChange(isOpen: boolean) {
    if (isOpen) {
      const state = modalApi.getData<{
        selectedRows?: any[];
        projectId?: string;
        eventProjectId?: string;
        appId?: string;
        matrixDevices?: Array<{ deviceId: string; deviceIp?: string }>;
        fromMatrix?: boolean;
      }>();
      const tempSelectedRows = state?.selectedRows || [];
      projectId.value = state?.projectId || undefined;
      isRemoveEvent.value = false;

      eventProjectId.value = state?.eventProjectId || undefined;
      appId.value = state?.appId || undefined;

      // 重置分页和查询条件
      pagination.current = 1;
      pagination.size = 10;
      searchValues.condition = '';
      searchValues.deviceStatus = '';
      searchValues.eventTaskStatus = '';
      searchValues.tagId = [];
      searchValues.suiteIds = [];
      healthFilter.value = true;
      matrixDevices.value = state?.matrixDevices || [];
      matrixFilterActive.value = false;

      // 从父组件传入的 selectedRows 初始化选中状态（矩阵带入不自动勾选）
      selectedDeviceRows.value = tempSelectedRows.map(
        (r: any) => r as DeviceClusterRow,
      );

      if (state?.fromMatrix) {
        healthFilter.value = false;
        checkProjectValue.value = false;
        deviceSourceFilter.value = null;
      } else {
        // 健康过滤始终默认勾选（设备池已有设备时不再例外），用户可手动取消
        healthFilter.value = true;
        if (props.showProjectFilterDefaultValue) {
          checkProjectValue.value = true;
          deviceSourceFilter.value = 'project';
        } else {
          checkProjectValue.value = false;
          deviceSourceFilter.value = null;
        }
      }
    } else {
      matrixDevices.value = [];
      matrixFilterActive.value = false;
    }
  },
});

// 注：标题实际由 #title 插槽渲染（响应语言切换）；此处同步 state.title 以防其他位置使用
watch(
  () => $t('dispatchCenter.deviceCluster.modal.title'),
  (title) => modalApi.setState({ title }),
);

/** 列表加载后：补全仅有 deviceId 的已选行详情（不自动新增勾选） */
watch(
  () => tableRef.value?.tableData,
  (rows) => {
    if (!rows?.length || !selectedDeviceRows.value.length) return;
    const byId = new Map(rows.map((row) => [row.deviceId, row]));
    const byIp = new Map(
      rows.filter((row) => row.deviceIp).map((row) => [row.deviceIp, row]),
    );
    selectedDeviceRows.value = selectedDeviceRows.value.map(
      (row) => byId.get(row.deviceId) || byIp.get(row.deviceIp) || row,
    );
  },
  { deep: true },
);
</script>

<template>
  <Modal class="w-[1200px]">
    <template #title>
      <div class="modal-header-row">
        <span>{{ $t('dispatchCenter.deviceCluster.modal.title') }}</span>
        <div class="header-filters">
          <!-- 事件关联模式：显示禁用态的"项目关联模式"指示器 -->
          <el-checkbox
            v-if="showProjectFilter || showEventDeviceFilter"
            v-model="checkProjectValue"
            :disabled="showEventDeviceFilter"
            @change="
              (val: boolean) => {
                deviceSourceFilter = val ? 'project' : null;
                pagination.current = 1;
              }
            "
          >
            {{ $t('dispatchCenter.deviceCluster.modal.projectMode') }}
          </el-checkbox>

          <!-- 事件模式：仅查看事件添加设备 -->
          <el-checkbox
            v-if="showEventDeviceFilter"
            :model-value="deviceSourceFilter === 'event'"
            @change="
              (val: boolean) => {
                deviceSourceFilter = val ? 'event' : 'project';
                pagination.current = 1;
              }
            "
          >
            {{ $t('dispatchCenter.deviceCluster.modal.viewEventDevices') }}
          </el-checkbox>
        </div>
      </div>
    </template>

    <div v-if="matrixDevices.length" class="matrix-device-bar">
      <div class="matrix-device-ips">
        <span
          v-for="item in matrixDevices"
          :key="item.deviceId || item.deviceIp"
          class="matrix-device-ip"
        >
          {{ item.deviceId || item.deviceIp }}
        </span>
      </div>
      <el-button
        size="small"
        type="primary"
        @click="handleSelectAllMatrixDevices"
      >
        {{
          matrixFilterActive
            ? $t('dispatchCenter.deviceCluster.modal.matrixSelected')
            : $t('dispatchCenter.deviceCluster.modal.matrixSelect')
        }}
      </el-button>
    </div>

    <DeviceClusterSearch :loading="false" @search="handleSearch" />

    <DeviceClusterTable
      ref="tableRef"
      :condition="searchValues.condition"
      :deviceStatus="searchValues.deviceStatus"
      :event-task-status="searchValues.eventTaskStatus"
      :tag-id="searchValues.tagId"
      :suiteIds="searchValues.suiteIds"
      :health-filter="healthFilter"
      :device-source-filter="deviceSourceFilter"
      :project-id="projectId"
      :event-project-id="eventProjectId"
      :app-id="appId"
      :selected-row-ids="selectedDeviceIds"
      :matrix-device-ids="matrixFilterActive ? matrixDeviceIds : undefined"
      :auto-fetch="true"
      :max-select-device="props.maxSelectDevice"
      :current="pagination.current"
      :size="pagination.size"
      :total="pagination.total"
      @toggle-device="handleRowToggle"
      @toggle-all-current="handleSelectAllCurrentPage"
      @select-all-filtered="handleSelectAllFiltered"
      @update:current="handlePageChange"
      @update:page-size="handleSizeChange"
      @update:total="(t) => (pagination.total = t)"
    >
      <template #nodeSlot="{ row }">
        <div class="node-cell">
          <span class="node-id">
            {{ row.deviceIp }}
            <em v-if="row.deviceName" class="node-device-name">{{ row.deviceName }}</em>
          </span>
          <span class="node-accountName">
            {{ row.accountName }}
            <el-tag v-if="row.platformName" size="small" type="info" class="ml-1">
              {{ row.platformName }}
            </el-tag>
          </span>
        </div>
      </template>

      <template #deviceStatusSlot="{ row }">
        <el-tag
          :color="deviceStatusLabelMap[row.deviceStatus]?.color"
          round
          size="small"
          :style="{ color: '#fff', border: 'none' }"
        >
          {{ deviceStatusLabelMap[row.deviceStatus]?.label }}
        </el-tag>
      </template>

      <template #dispatchStatusSlot="{ row }">
        <div
          class="dispatch-status-cell flex flex-col items-center justify-center gap-1"
        >
          <el-button
            link
            class="dispatch-event-item relative"
            type="primary"
            v-for="eventInfo in row.eventList"
            :key="eventInfo.eventId"
            :loading="pausingDeviceIds.has(row.deviceId)"
            :title="$t('dispatchCenter.deviceCluster.modal.pauseTip')"
            @click="handlePauseTask(eventInfo, row)"
          >
            {{ eventInfo.dispatchStatus }}
            <el-icon
              class="unbind-icon"
              @click.stop="
                handleUnbindEvent(eventInfo.eventId, row.deviceId!, row)
              "
            >
              <Close />
            </el-icon>
          </el-button>
        </div>
      </template>

      <template #operationNumSlot="{ row }">
        <div class="run-count-cell">
          <el-icon class="refresh-icon" @click="handleRefreshRunCount(row)">
            <Refresh />
          </el-icon>
          <span class="operation-num">
            {{ $t('dispatchCenter.deviceCluster.modal.runsToday') }}
            {{ row.todayOperationNum ?? '—' }}
            /
            {{ $t('dispatchCenter.deviceCluster.modal.runsTotal') }}
            {{ row.operationNum ?? 0 }}
          </span>
        </div>
      </template>

      <template #deviceTagListSlot="{ row }">
        <div class="tags-cell">
          <el-tag
            v-for="tag in row.deviceTagList"
            :key="tag"
            size="small"
            class="tag-item"
          >
            {{ tag }}
          </el-tag>
        </div>
      </template>

      <template #actionsSlot="{ row }">
        <div class="actions-cell">
          <el-button
            v-if="!selectedDeviceIds.includes(row.deviceId)"
            type="primary"
            size="small"
            @click="handleMountDevice(row)"
          >
            {{ $t('dispatchCenter.deviceCluster.modal.assignMount') }}
          </el-button>
          <el-button
            v-else
            type="danger"
            size="small"
            @click="handleRemoveTask(row)"
          >
            {{
              showEventDeviceFilter
                ? $t('dispatchCenter.deviceCluster.modal.removeTask')
                : $t('dispatchCenter.deviceCluster.modal.removeDevice')
            }}
          </el-button>
        </div>
      </template>
    </DeviceClusterTable>

    <template #footer>
      <div class="modal-footer w-full">
        <div class="footer-left">
          <el-checkbox v-model="healthFilter">
            {{ $t('dispatchCenter.deviceCluster.modal.healthFilter') }}
          </el-checkbox>
          <span class="footer-selected">
            {{
              $t('dispatchCenter.deviceCluster.modal.selectedCount', {
                count: selectedCount,
              })
            }}
          </span>
        </div>
        <div class="footer-actions">
          <el-button @click="handleCancel">{{
            $t('dispatchCenter.deviceCluster.modal.cancelClose')
          }}</el-button>
          <el-button type="primary" @click="handleAssignToTask">
            {{ $t('dispatchCenter.deviceCluster.modal.addToTask') }}
          </el-button>
        </div>
      </div>
    </template>
  </Modal>
</template>

<style lang="scss" scoped>
.matrix-device-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
  padding: 10px 12px;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
}

.matrix-device-ips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 16px;
  min-width: 0;
}

.matrix-device-ip {
  font-size: 13px;
  font-weight: 500;
  color: var(--el-text-color-primary);
  font-variant-numeric: tabular-nums;
}

.node-cell {
  display: flex;
  flex-direction: column;
  line-height: 1.4;

  .node-id {
    font-weight: 500;
    font-size: 13px;
  }

  .node-device-name {
    margin-left: 6px;
    font-style: normal;
    font-weight: 400;
    font-size: 11px;
    color: var(--el-text-color-secondary);
  }

  .node-accountName {
    font-size: 11px;
    color: var(--el-text-color-secondary);
  }
}

.run-count-cell {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;

  .operation-num {
    font-size: 13px;
    color: var(--el-text-color-primary);
    display: inline-block;
    min-width: 40px;
    text-align: left;
    white-space: nowrap;
  }

  .refresh-icon {
    cursor: pointer;
    font-size: 14px;
    color: var(--el-text-color-secondary);
    transition:
      transform 0.2s,
      color 0.2s;

    &:hover {
      transform: rotate(90deg);
      color: var(--el-color-primary);
    }
  }
}

.dispatch-status-cell {
  .el-button {
    margin: 0;
  }

  .dispatch-event-item {
    position: relative;

    .unbind-icon {
      position: absolute;
      top: -1px;
      right: -15px;
      font-size: 16px;
      background: #f56c6c;
      color: #fff;
      cursor: pointer;
      opacity: 0;
      transition: opacity 0.2s;
      z-index: 1;
      border-radius: 50%;
      padding: 2px;
    }

    &:hover .unbind-icon {
      opacity: 1;
    }
  }
}
.tags-cell {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;

  .tag-item {
    max-width: 80px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.actions-cell {
  display: flex;
  gap: 4px;
}

.footer-left {
  display: flex;
  align-items: center;
  gap: 16px;
}

.modal-header-row {
  display: flex;
  align-items: center;
  width: 100%;
  gap: 20px;
}

.header-filters {
  display: flex;
  align-items: center;
  gap: 16px;
  .el-checkbox {
    margin: 0;
  }
}

.modal-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 0 4px;

  .footer-selected {
    font-size: 13px;
    color: var(--el-text-color-secondary);

    strong {
      color: var(--el-color-primary);
      font-size: 16px;
    }
  }

  .footer-actions {
    display: flex;
    gap: 10px;
  }
}
</style>
