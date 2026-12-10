<script setup lang="ts">
import { computed, inject, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { useVbenModal } from '@vben/common-ui';
import { $t } from '@vben/locales';
import { ArrowDown, Delete } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';

import { downloadTaskApi } from '#/api/core/task';
import {
  useAccountPromotionScrcpyStore,
  useDictStore,
  useDispatchTaskStore,
  useProjectionMatrixStore,
} from '#/store';
import {
  clearMatrixHandoff,
  writeMatrixHandoff,
} from '#/store/modules/AccountPromotionScrcpy';
import {
  resolveBlobDownloadResponse,
  triggerBrowserFileDownload,
} from '#/utils/file-download';

import { toolbarActions, MATRIX_DISPLAY_MODE } from '../data';
import type { DisplayMode } from '../data';
import type { MatrixViewContext } from '../composables/useMatrixView';
import BatchQuickNewDeviceModal from './BatchQuickNewDeviceModal.vue';
import QuickNewDeviceModal from './QuickNewDeviceModal.vue';

const route = useRoute();
const router = useRouter();
/** 「每行 N 个」可选列数 */
const CARD_COLUMN_OPTIONS = [4, 5, 6, 7, 8, 9, 10];
const scrcpyStore = useAccountPromotionScrcpyStore();
const dictStore = useDictStore();
const ctx = inject<MatrixViewContext>('matrixView')!;
const {
  displayMode,
  filters,
  hasSelection,
  filterPresets,
  activeFilterPresetId,
  activeSelectedDevices,
  chips,
  primaryActiveProjectId,
  applySmartCollapse,
  smartCollapse,
  selectAllFiltered,
  invertSelection,
  smartSelect,
  clearSelection,
  openProjectPanel,
  refreshData,
  resetFilters,
  applySearch,
  keepView,
  removeViewPreset,
  hasActiveFilters,
  applyFilterPreset,
  runDeviceOp,
  nextStepRequest,
  clearNextStepRequest,
  cardsPerRow,
} = ctx;

const [QuickNewDeviceModalComp, quickNewDeviceModalApi] = useVbenModal({
  connectedComponent: QuickNewDeviceModal,
});
const [BatchQuickNewDeviceModalComp, batchQuickNewDeviceModalApi] =
  useVbenModal({
    connectedComponent: BatchQuickNewDeviceModal,
  });

/** 下一步 / 设备操作：记住最近一次点选，按钮上展示对应文案；选择操作为一次性动作，不做回显 */
const activeNextStep = ref<string | null>(null);
const activeDeviceOp = ref<string | null>(null);

/** 选择 N 台：内联输入值 + 下拉实例引用（操作后关闭菜单） */
const selectNValue = ref(1);
const selectOpDropdownRef = ref();

/** 显示模式固定 4 项（设备可用性由卡片底色传达，无单独模式） */
const displayModeOptions = computed(() =>
  dictStore
    .getDictOptions('DISPLAY_MODE')
    .filter((m) => m.name !== MATRIX_DISPLAY_MODE.DEVICE_INFO),
);

/** 账号概览 / 信息提醒：需要先确定社媒平台才能取到对应账号 */
const PLATFORM_MODES: DisplayMode[] = [
  MATRIX_DISPLAY_MODE.ACCOUNT,
  MATRIX_DISPLAY_MODE.NOTIFICATION,
];

function needPlatformMode(mode: DisplayMode) {
  return PLATFORM_MODES.includes(mode);
}

const hasPlatformFilter = computed(
  () => filters.appId !== '' && filters.appId != null,
);

/** 保持原有按钮文案，不随当前模式变化 */
const displayModeLabel = computed(() => $t('matrixView.toolbar.modeSwitch'));
const selectOpLabel = computed(() => $t('matrixView.toolbar.selectOps'));
const nextStepLabel = computed(() => $t('matrixView.toolbar.nextStep'));
const deviceOpLabel = computed(() => $t('matrixView.toolbar.deviceOps'));

const filterPresetLabel = computed(() => {
  const preset = filterPresets.value.find(
    (p) => p.id === activeFilterPresetId.value,
  );
  return preset ? preset.name : $t('matrixView.toolbar.savedPresets');
});

/** 「每行 N 个」按钮文案：自适应 / 每行 5 */
const cardsPerRowLabel = computed(() => {
  const count =
    cardsPerRow.value === 'auto'
      ? $t('matrixView.toolbar.cardsPerRowAuto')
      : `${cardsPerRow.value}`;
  return `${$t('matrixView.toolbar.cardsPerRow')} ${count}`;
});

function handleCardsPerRowCommand(command: 'auto' | number) {
  cardsPerRow.value = command;
}

/**
 * 切换显示模式：四种模式均可切换，不做静默拦截。
 * 未选社媒平台时仍切到账号概览 / 信息提醒（卡片内提示先选平台），
 * 并给出提示，避免"点了没反应"；平台筛选常驻在常用筛选区，无需展开高级筛选。
 */
function setDisplayMode(mode: DisplayMode) {
  displayMode.value = mode;
  if (needPlatformMode(mode) && !hasPlatformFilter.value) {
    ElMessage.info($t('matrixView.message.switchModeNeedPlatform'));
  }
}

/** 选择操作均为一次性动作：只执行，不记录选中态，下次打开菜单不回显高亮 */
function handleSelectOp(key: string) {
  if (key === 'selectAll') {
    selectAllFiltered();
    ElMessage.success($t('matrixView.message.selectAllDone'));
  } else if (key === 'invertSelection') {
    invertSelection();
    ElMessage.success($t('matrixView.message.invertDone'));
  } else if (key === 'clearSelection') {
    clearSelection();
    ElMessage.success($t('matrixView.message.clearSelectionDone'));
  }
}

/** 选择 N 台：内联输入台数，按「尽量跨芯片分散」选择（结果提示由 smartSelect 给出） */
function handleSelectN() {
  const n = selectNValue.value;
  if (n > 0) {
    smartSelect(n);
    selectOpDropdownRef.value?.handleClose();
  }
}

/**
 * 「下一步操作」统一在新标签页打开：和任务页打开任务日志一样用 router.resolve 生成 href，
 * 再 window.open；选中设备等数据靠 sessionStorage 交接（见 writeMatrixHandoff）。
 *
 * 返回是否打开成功：成功后调用方要清掉本页签的 pending，
 * 否则回到这个页签再进目标页时，会再带入一次（表现就是同一个接口又查一遍）。
 */
function openMatrixTab(path: string) {
  const resolved = router.resolve({ path });
  const win = window.open(resolved.href, '_blank');
  if (!win) {
    ElMessage.warning($t('matrixView.message.popupBlocked'));
    return false;
  }
  return true;
}

/** 跳转社媒账号页并打开「日程设置」抽屉 */
function goScheduleBoard() {
  const devices = activeSelectedDevices.value;

  let appPlatforms = devices.flatMap((d) =>
    (d.accounts || []).filter((p) => p.appId),
  );
  if (filters.appId !== '' && filters.appId != null) {
    const preferAppId = filters.appId;
    const matched = appPlatforms.filter((p) => p.appId == preferAppId);
    if (matched.length) appPlatforms = matched;
  }

  // 不要求每台都绑定：有账号用账号 appId，否则用筛选项社媒平台；账号页再按 IP 补查
  const appId = appPlatforms[0]?.appId || filters.appId;
  if (appId === '' || appId == null) {
    ElMessage.warning($t('matrixView.message.selectPlatformForSchedule'));
    return;
  }

  // 账号页 tab 只能落在一个平台，但日程看板要看到所有选中设备的账号：不能按 appId 过滤
  const accountIds = [
    ...new Set(
      devices.flatMap((d) =>
        (d.accounts || [])
          .map((p) => p.accountId)
          .filter(Boolean),
      ),
    ),
  ] as Array<number | string>;

  const deviceIp = [
    ...new Set(devices.map((d) => d.deviceIp).filter(Boolean)),
  ].join(',');
  if (!deviceIp) {
    ElMessage.warning($t('matrixView.message.missingIp'));
    return;
  }

  const schedulePayload = {
    deviceIp,
    accountIds: accountIds.length ? accountIds : undefined,
    returnPath: route.fullPath,
  };
  scrcpyStore.setPendingMatrixSchedule(schedulePayload);
  writeMatrixHandoff('schedule', schedulePayload);
  if (openMatrixTab(`/account/${appId}`)) {
    // 目标页已拿到数据，清掉本页签的 pending，避免回原页签再带入一次
    scrcpyStore.setPendingMatrixSchedule(null);
    clearMatrixHandoff('schedule');
  }
}

/** 跳转调度中心并打开「全局设备集群」弹窗，携带选中设备 id */
function goDispatchCenter() {
  const map = new Map<string, string>();
  for (const d of activeSelectedDevices.value) {
    if (d.id) map.set(d.id, d.id);
  }
  const deviceIds = [...map.values()];
  if (!deviceIds.length) {
    ElMessage.warning($t('matrixView.message.missingDeviceId'));
    return;
  }

  const dispatchStore = useDispatchTaskStore();
  dispatchStore.setPendingMatrixCluster({ deviceIds });
  writeMatrixHandoff('cluster', { deviceIds });
  if (openMatrixTab('/DispatchCenter/list')) {
    dispatchStore.setPendingMatrixCluster(null);
    clearMatrixHandoff('cluster');
  }
}

/** 组装一键新机入参：deviceId / chipCode（唯一字段） */
function buildQuickNewRows() {
  const map = new Map<string, (typeof activeSelectedDevices.value)[number]>();
  for (const d of activeSelectedDevices.value) {
    if (d.id) map.set(d.id, d);
  }
  return [...map.values()].map((device) => {
    const chip = chips.value.find((c) => c.id === device.chipId);
    return {
      deviceId: device.id,
      chipCode: chip?.chipCode,
    };
  });
}

/** 一键新机：对齐容器池 — 单台弹窗 / 多台敏感确认后批量弹窗 */
async function goQuickNewDevice() {
  const rows = buildQuickNewRows();
  if (!rows.length) {
    ElMessage.warning($t('matrixView.message.selectDeviceBeforeQuickNew'));
    return;
  }

  if (rows.length === 1) {
    const row = rows[0]!;
    if (!row.deviceId) {
      ElMessage.warning($t('matrixView.message.missingDeviceId'));
      return;
    }
    quickNewDeviceModalApi.setData({ row }).open();
    return;
  }

  try {
    await ElMessageBox.confirm(
      $t('matrixView.batchQuickNew.sensitiveConfirmMessage', {
        count: rows.length,
      }),
      $t('matrixView.batchQuickNew.sensitiveConfirmTitle'),
      {
        type: 'warning',
        confirmButtonText: $t('common.confirm'),
        cancelButtonText: $t('common.cancel'),
        closeOnClickModal: false,
      },
    );
  } catch {
    return;
  }

  batchQuickNewDeviceModalApi.setData({ rows }).open();
}

function onQuickNewDeviceSuccess() {
  void refreshData();
}

/** 下一步：按 PDF 分流到对应模块 */
function handleNextStep(key: string) {
  if (!activeSelectedDevices.value.length) {
    ElMessage.warning($t('matrixView.message.selectDeviceFirst'));
    return;
  }

  activeNextStep.value = key;

  if (key === 'schedule') {
    goScheduleBoard();
    return;
  }
  if (key === 'dispatch') {
    goDispatchCenter();
    return;
  }
  if (key === 'newDevice') {
    void goQuickNewDevice();
    return;
  }
  if (key === 'taskManage') {
    goTaskManage();
    return;
  }
  if (key === 'dataCenter') {
    goDataCenter();
    return;
  }
  if (key === 'downloadResult') {
    void goDownloadResult();
    return;
  }
  if (key === 'projection') {
    goProjection();
    return;
  }

  const ids = activeSelectedDevices.value.map((d) => d.id).join(', ');
  const tips: Record<string, string> = {
    plan: $t('matrixView.message.tipPlan'),
  };
  ElMessage.info(
    `${tips[key] ?? key}\n${$t('matrixView.message.deviceListPrefix', { ids })}`,
  );
}

/** 跳转投屏矩阵，携带 deviceIds；投屏页点「选中」后再按 deviceIds 搜索并勾选 */
function goProjection() {
  const deviceIds = [
    ...new Set(activeSelectedDevices.value.map((d) => d.id).filter(Boolean)),
  ];
  if (!deviceIds.length) {
    ElMessage.warning($t('matrixView.message.missingDeviceId'));
    return;
  }
  useProjectionMatrixStore().setPendingMatrixDevices({ deviceIds });
  writeMatrixHandoff('devices', { deviceIds });
  if (openMatrixTab('/Device/ProjectionMatrix')) {
    useProjectionMatrixStore().setPendingMatrixDevices(null);
    clearMatrixHandoff('devices');
  }
}

/** 跳转任务管理，携带选中设备；任务页点「选中」后再按 deviceIds 搜索 */
function goTaskManage() {
  const devices = activeSelectedDevices.value
    .map((d) => ({
      deviceId: d.id,
      deviceIp: d.deviceIp,
    }))
    .filter((d) => d.deviceId);
  if (!devices.length) {
    ElMessage.warning($t('matrixView.message.selectDeviceFirst'));
    return;
  }

  scrcpyStore.setPendingMatrixTask({ devices });
  writeMatrixHandoff('task', { devices });
  if (openMatrixTab('/Task')) {
    scrcpyStore.setPendingMatrixTask(null);
    clearMatrixHandoff('task');
  }
}

/** 跳转数据中心，携带选中设备；账号/热帖等 tab 点「选中」后按 deviceIds 搜索（热榜除外） */
function goDataCenter() {
  const devices = activeSelectedDevices.value
    .map((d) => ({
      deviceId: d.id,
      deviceIp: d.deviceIp,
    }))
    .filter((d) => d.deviceId);
  if (!devices.length) {
    ElMessage.warning($t('matrixView.message.selectDeviceFirst'));
    return;
  }

  scrcpyStore.setPendingMatrixDataCenter({ devices });
  writeMatrixHandoff('dataCenter', { devices });
  if (openMatrixTab('/Activity')) {
    scrcpyStore.setPendingMatrixDataCenter(null);
    clearMatrixHandoff('dataCenter');
  }
}

/** 下载选中设备的任务结果（Excel） */
async function goDownloadResult() {
  const deviceIds = activeSelectedDevices.value
    .map((d) => d.id)
    .filter(Boolean);
  if (!deviceIds.length) {
    ElMessage.warning($t('matrixView.message.selectDeviceFirst'));
    return;
  }

  try {
    const response = await downloadTaskApi({ deviceIds });
    const fallback = `task-result-${Date.now()}.xlsx`;
    const { blob, filename } = resolveBlobDownloadResponse(response, fallback);
    triggerBrowserFileDownload(blob, filename || fallback);
    ElMessage.success($t('common.operationSuccess'));
  } catch {
    // 错误由全局拦截器处理
  }
}

watch(nextStepRequest, (key) => {
  if (!key) return;
  handleNextStep(key);
  clearNextStepRequest();
});

function handleDeviceOp(key: string) {
  if (!activeSelectedDevices.value.length) {
    ElMessage.warning($t('matrixView.message.selectDeviceFirst'));
    return;
  }
  activeDeviceOp.value = key;
  runDeviceOp(key);
}

function handleProjectGroup() {
  if (!activeSelectedDevices.value.length) {
    ElMessage.warning($t('matrixView.message.selectDeviceFirst'));
    return;
  }
  // 已选中左侧项目 → 编辑；否则新建（同一 POST 接口）
  if (primaryActiveProjectId.value) {
    openProjectPanel('edit');
  } else {
    openProjectPanel('create');
  }
}

/** 关联中心：本地 → 5777 history 路由；测试/生产 → 地址栏 origin + platform_admin hash */
function resolveAssociationCenterBase() {
  const { hostname, protocol } = window.location;
  if (hostname === 'localhost' || hostname === '127.0.0.1') {
    return `${protocol}//${hostname}:5777/associationCenter/associationConfig`;
  }
  return `${window.location.origin}/platform_admin/#/associationCenter/associationConfig`;
}

function handleLinkCenter() {
  if (!activeSelectedDevices.value.length) {
    ElMessage.warning($t('matrixView.message.selectDeviceFirst'));
    return;
  }
  const deviceIds = [
    ...new Set(activeSelectedDevices.value.map((d) => d.id).filter(Boolean)),
  ];
  if (!deviceIds.length) {
    ElMessage.warning($t('matrixView.message.missingDeviceId'));
    return;
  }

  const qs = `deviceIds=${deviceIds.join(',')}&autoReverse=1`;
  const base = resolveAssociationCenterBase();
  const url = base.includes('#')
    ? `${base.split('#')[0]}#${(() => {
        const hashPath = base.slice(base.indexOf('#') + 1);
        return `${hashPath}${hashPath.includes('?') ? '&' : '?'}${qs}`;
      })()}`
    : `${base}${base.includes('?') ? '&' : '?'}${qs}`;

  // 用 _blank，避免命名窗口被占用/拦截后看起来像“没跳转”
  const opened = window.open(url, '_blank');
  if (!opened) {
    ElMessage.warning($t('matrixView.message.popupBlocked'));
  }
}

function handleSearch() {
  applySearch();
  ElMessage.success($t('matrixView.message.searchDone'));
}

async function handleKeepView() {
  if (!hasActiveFilters()) {
    ElMessage.warning($t('matrixView.message.keepViewEmptyFilters'));
    return;
  }
  try {
    const { value } = await ElMessageBox.prompt(
      $t('matrixView.message.keepViewNamePrompt'),
      $t('matrixView.toolbar.keepView'),
      {
        inputPlaceholder: $t('matrixView.message.keepViewNamePlaceholder'),
        confirmButtonText: $t('common.confirm'),
        cancelButtonText: $t('common.cancel'),
        inputValidator: (val: string) => {
          if (!val?.trim())
            return $t('matrixView.message.keepViewNameRequired');
          return true;
        },
      },
    );
    const ok = await keepView(value);
    if (ok) {
      ElMessage.success($t('matrixView.message.keepViewDone'));
    }
  } catch {
    // 用户取消
  }
}

function handleApplyFilterPreset(id: string) {
  if (applyFilterPreset(id)) {
    ElMessage.success($t('matrixView.message.filterPresetApplied'));
  }
}

/** 筛选方案下拉：保留当前条件 / 套用已保存条件 */
const KEEP_VIEW_COMMAND = '__matrix_keep_view__';

function handleFilterPresetCommand(command: string) {
  if (command === KEEP_VIEW_COMMAND) {
    void handleKeepView();
    return;
  }
  handleApplyFilterPreset(command);
}

async function handleRemoveFilterPreset(id: string, name: string, e?: Event) {
  e?.stopPropagation?.();
  e?.preventDefault?.();
  try {
    await ElMessageBox.confirm(
      $t('matrixView.message.filterPresetDeleteConfirm', { name }),
      $t('common.tip'),
      {
        type: 'warning',
        confirmButtonText: $t('common.confirm'),
        cancelButtonText: $t('common.cancel'),
      },
    );
  } catch {
    return;
  }
  const ok = await removeViewPreset(id);
  if (ok) {
    ElMessage.success($t('matrixView.message.filterPresetRemoved'));
  }
}

function handleReset() {
  activeNextStep.value = null;
  activeDeviceOp.value = null;
  resetFilters();
  ElMessage.success($t('matrixView.message.resetDone'));
}

/** 低频普通操作收进「更多」，保留带下拉箭头的核心操作在外层 */
function handleMoreCommand(key: string) {
  if (key === 'projectGroup') {
    handleProjectGroup();
    return;
  }
  if (key === 'smartCollapse') {
    applySmartCollapse();
    return;
  }
  if (key === 'refresh') {
    void refreshData();
    return;
  }
  if (key === 'linkCenter') {
    void handleLinkCenter();
  }
}
</script>

<template>
  <div class="toolbar">
    <div class="toolbar-left">
      <el-dropdown
        trigger="click"
        popper-class="matrix-toolbar-dropdown"
        @command="setDisplayMode"
      >
        <el-button type="primary" class="btn-action btn-dropdown">
          {{ displayModeLabel }}
          <el-icon class="btn-caret"><ArrowDown /></el-icon>
        </el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item
              v-for="mode in displayModeOptions"
              :key="mode.name"
              :command="mode.name"
              :class="{ 'is-selected': displayMode === mode.name }"
            >
              {{ mode.content }}
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>

      <el-dropdown
        ref="selectOpDropdownRef"
        trigger="click"
        popper-class="matrix-toolbar-dropdown"
        @command="handleSelectOp"
      >
        <el-button type="primary" class="btn-action btn-dropdown">
          {{ selectOpLabel }}
          <el-icon class="btn-caret"><ArrowDown /></el-icon>
        </el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="selectAll">
              {{ $t('matrixView.selectOp.selectAll') }}
            </el-dropdown-item>
            <el-dropdown-item command="invertSelection">
              {{ $t('matrixView.selectOp.invertSelection') }}
            </el-dropdown-item>
            <!-- 选择 N 台：N 即 input-number，非 dropdown-item 避免点击关闭菜单 -->
            <div class="select-n-row" @click.stop>
              <span class="select-n-label">{{
                $t('matrixView.selectOp.selectNPrefix')
              }}</span>
              <el-input-number
                v-model="selectNValue"
                :min="1"
                :max="9999"
                size="small"
                controls-position="right"
                class="w-[80px]"
                @keyup.enter="handleSelectN"
              />
              <span class="select-n-label">{{
                $t('matrixView.selectOp.selectNSuffix')
              }}</span>
              <el-button
                size="small"
                type="primary"
                @click.stop="handleSelectN"
              >
                {{ $t('common.confirm') }}
              </el-button>
            </div>
            <el-dropdown-item command="clearSelection">
              {{ $t('matrixView.selectOp.clearSelection') }}
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>

      <el-dropdown
        trigger="click"
        popper-class="matrix-toolbar-dropdown"
        :disabled="!hasSelection"
        @command="handleNextStep"
      >
        <el-button
          class="btn-action btn-warn btn-dropdown"
          :disabled="!hasSelection"
        >
          {{ nextStepLabel }}
          <el-icon class="btn-caret"><ArrowDown /></el-icon>
        </el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item
              v-for="item in toolbarActions.nextSteps"
              :key="item.key"
              :command="item.key"
              :class="{ 'is-selected': activeNextStep === item.key }"
            >
              {{ $t(item.labelKey) }}
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>

      <el-dropdown
        trigger="click"
        popper-class="matrix-toolbar-dropdown"
        :disabled="!hasSelection"
        @command="handleDeviceOp"
      >
        <el-button
          class="btn-action btn-warn btn-dropdown"
          :disabled="!hasSelection"
        >
          {{ deviceOpLabel }}
          <el-icon class="btn-caret"><ArrowDown /></el-icon>
        </el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item
              v-for="item in toolbarActions.deviceOps"
              :key="item.key"
              :command="item.key"
              :class="{ 'is-selected': activeDeviceOp === item.key }"
            >
              {{ $t(item.labelKey) }}
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>

      <el-dropdown
        trigger="click"
        popper-class="matrix-toolbar-dropdown matrix-filter-preset-dropdown"
        @command="handleFilterPresetCommand"
      >
        <el-button type="primary" class="btn-action btn-dropdown">
          {{ filterPresetLabel }}
          <el-icon class="btn-caret"><ArrowDown /></el-icon>
        </el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item :command="KEEP_VIEW_COMMAND">
              {{ $t('matrixView.toolbar.keepView') }}
            </el-dropdown-item>
            <li
              v-if="filterPresets.length"
              class="batch-menu-title batch-menu-title-device"
              role="presentation"
            >
              {{ $t('matrixView.toolbar.savedView') }}
            </li>
            <el-dropdown-item v-else disabled>
              {{ $t('matrixView.message.noFilterPresets') }}
            </el-dropdown-item>
            <el-dropdown-item
              v-for="preset in filterPresets"
              :key="preset.id"
              :command="preset.id"
              :class="{ 'is-selected': activeFilterPresetId === preset.id }"
            >
              <div class="filter-preset-item">
                <span class="filter-preset-name">{{ preset.name }}</span>
                <el-icon
                  class="filter-preset-delete"
                  @click.stop.prevent="
                    handleRemoveFilterPreset(preset.id, preset.name, $event)
                  "
                >
                  <Delete />
                </el-icon>
              </div>
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>

      <!-- 每行固定显示几个设备卡：固定列数后开关设备/详情面板不会让卡片乱跳 -->
      <el-dropdown
        trigger="click"
        popper-class="matrix-toolbar-dropdown"
        @command="handleCardsPerRowCommand"
      >
        <el-button type="primary" class="btn-action btn-dropdown">
          {{ cardsPerRowLabel }}
          <el-icon class="btn-caret"><ArrowDown /></el-icon>
        </el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="auto">
              {{ $t('matrixView.toolbar.cardsPerRowAuto') }}
            </el-dropdown-item>
            <el-dropdown-item
              v-for="n in CARD_COLUMN_OPTIONS"
              :key="n"
              :command="n"
              :class="{ 'is-selected': cardsPerRow === n }"
            >
              {{ $t('matrixView.toolbar.cardsPerRow') }} {{ n }}
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>

      <el-dropdown
        trigger="click"
        popper-class="matrix-toolbar-dropdown"
        @command="handleMoreCommand"
      >
        <el-button type="primary" class="btn-action btn-dropdown">
          {{ $t('matrixView.toolbar.moreActions') }}
          <el-icon class="btn-caret"><ArrowDown /></el-icon>
        </el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="projectGroup">
              {{ $t('matrixView.toolbar.projectGroup') }}
            </el-dropdown-item>
            <el-dropdown-item command="smartCollapse">
              {{
                smartCollapse
                  ? $t('matrixView.toolbar.smartCollapseOff')
                  : $t('matrixView.toolbar.smartCollapse')
              }}
            </el-dropdown-item>
            <el-dropdown-item command="refresh" divided>
              {{ $t('matrixView.toolbar.refreshStatus') }}
            </el-dropdown-item>
            <el-dropdown-item command="linkCenter">
              {{ $t('matrixView.toolbar.linkCenter') }}
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </div>

    <div class="toolbar-right">
      <el-button
        type="primary"
        class="btn-action btn-search"
        @click="handleSearch"
      >
        {{ $t('common.search') }}
      </el-button>
      <el-button class="btn-action" @click="handleReset">
        {{ $t('common.reset') }}
      </el-button>
    </div>
  </div>

  <QuickNewDeviceModalComp @success-after="onQuickNewDeviceSuccess" />
  <BatchQuickNewDeviceModalComp @success-after="onQuickNewDeviceSuccess" />
</template>

<style lang="scss" scoped>
.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  justify-content: space-between;
  padding: 0;
  background: transparent;
  border: none;
}

.toolbar-left,
.toolbar-right {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;

  /* 覆盖 el-button 默认相邻外边距，间距统一走 gap */
  :deep(.el-button) {
    margin-left: 0 !important;
    margin-right: 0 !important;
  }

  :deep(.el-dropdown) {
    margin: 0;
  }
}

/* 换行后「搜索/重置」仍然贴右 */
.toolbar-right {
  margin-left: auto;
}

.btn-action {
  min-width: 88px;
  border-radius: var(--el-border-radius-base);
}

.btn-dropdown {
  display: inline-flex;
  gap: 4px;
  align-items: center;
}

.btn-caret {
  margin-left: 2px;
  font-size: 12px;
}

.btn-warn {
  color: #fff;
  background: #e6a23c;
  border-color: #e6a23c;

  &:hover,
  &:focus {
    color: #fff;
    background: #ebb563;
    border-color: #ebb563;
  }

  /* 禁用态改用深文字 + 浅底，避免白字浅底对比不足 */
  // &:disabled,
  // &.is-disabled {
  //   color: #8a5a12;
  //   background: #fbe3c0;
  //   border-color: #f0c98d;
  // }
}

/* teleported 时菜单在 body，用全局 class 命中选中态 */
:deep(.matrix-toolbar-dropdown .el-dropdown-menu__item.is-selected),
:deep(.el-dropdown-menu__item.is-selected) {
  color: var(--el-color-primary) !important;
  background-color: var(--el-color-primary-light-9) !important;
  font-weight: 600;
}

@media (max-width: 1500px) {
  .toolbar,
  .toolbar-left,
  .toolbar-right {
    gap: 6px;
  }

  .toolbar .btn-action {
    min-width: 76px;
    padding: 8px 10px;
  }
}
</style>

<style lang="scss">
.matrix-toolbar-dropdown {
  .el-dropdown-menu__item.is-selected {
    color: var(--el-color-primary) !important;
    background-color: var(--el-color-primary-light-9) !important;
    font-weight: 600;
  }

  /* 下拉菜单里的分组标题 */
  .batch-menu-title {
    padding: 6px 16px 4px;
    color: var(--el-text-color-secondary);
    font-size: 12px;
    line-height: 1.4;
    white-space: nowrap;
  }

  .batch-menu-title-device {
    margin-top: 4px;
    border-top: 1px solid var(--el-border-color-lighter);
  }

  /* 选择 N 台：内联输入行 */
  .select-n-row {
    display: flex;
    gap: 8px;
    align-items: center;
    padding: 8px 16px;

    .select-n-label {
      flex-shrink: 0;
      font-size: 14px;
      color: var(--el-text-color-regular);
    }

    .el-input-number {
      width: 100%;
    }
  }
}

.matrix-filter-preset-dropdown {
  .filter-preset-item {
    display: flex;
    gap: 12px;
    align-items: center;
    justify-content: space-between;
    min-width: 140px;
  }

  .filter-preset-name {
    flex: 1;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .filter-preset-delete {
    flex-shrink: 0;
    color: var(--el-text-color-secondary);
    font-size: 14px;
    cursor: pointer;

    &:hover {
      color: var(--el-color-danger);
    }
  }
}
</style>
