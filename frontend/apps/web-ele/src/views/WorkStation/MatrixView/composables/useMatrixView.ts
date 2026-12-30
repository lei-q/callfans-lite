import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue';

import { $t } from '@vben/locales';
import { useAccessStore } from '@vben/stores';
import { ElMessage, ElMessageBox } from 'element-plus';

import { getApplicationManagementPageApi, getSuitePageApi } from '#/api';
import { getAccountTagListApi } from '#/api/core/account';
import {
  createWorkstationMatrixProjectApi,
  deleteWorkstationMatrixProjectApi,
  getWorkstationMatrixChipTreeApi,
  getWorkstationMatrixDeviceDetailApi,
  getWorkstationMatrixNetworksApi,
  getWorkstationMatrixPageApi,
  getWorkstationMatrixProjectDetailApi,
  getWorkstationMatrixProjectDevicesApi,
  getWorkstationMatrixProjectsApi,
  getWorkstationMatrixStatsApi,
  getWorkstationMatrixViewPresetApi,
  deleteWorkstationMatrixViewPresetApi,
  postWorkstationMatrixDeviceSelectorApi,
  postWorkstationMatrixDeviceSelectorFillApi,
  saveWorkstationMatrixViewPresetApi,
  unbindWorkstationMatrixProjectDevicesApi,
  updateWorkstationMatrixProjectApi,
} from '#/api/core/workstation';
import { useProjectionDeviceActions } from '#/composables/useProjectionDeviceActions';
import {
  useNotifyAlert,
  type NotifyAlertMessageView,
  type NotifyAlertRow,
} from '#/composables/useNotifyAlert';
import {
  useProxySpeedWebSocket,
  type ProxySpeedMessage,
} from '#/composables/useProxySpeedWebSocket';
import {
  useAiboxPowerBatchStore,
  useAccountPromotionScrcpyStore,
  useDictStore,
} from '#/store';
import { isDeviceUpdateRowOk } from '#/utils/device-update-response';
import { applyDeviceStatusAfterPowerOp } from '#/utils/sync-device-power-status';

import {
  buildCreateProjectPayload,
  buildMatrixPageParams,
  buildUpdateProjectPayload,
  defaultFilterState,
  flattenProjects,
  emptyGlobalStats,
  getDeviceRuntime,
  hasDevicePermission,
  isDeviceAvailable,
  RUNTIME_STATUS,
  mapMatrixProjects,
  mapMatrixStats,
  MATRIX_DISPLAY_MODE,
  MATRIX_PAGE_SIZE,
  parseMatrixPageResponse,
  patchDeviceSelectorSlots,
  snapshotFilters,
  UNGROUPED_PROJECT_ID,
} from '../data';
import type {
  AccountTagOption,
  Chip,
  DeviceSlot,
  DisplayMode,
  FilterPreset,
  FilterState,
  GlobalStats,
  MatrixChipCascaderOption,
  MatrixChipTreeItem,
  MatrixDeviceDetail,
  MatrixDeviceSelector,
  MatrixNetworkOption,
  MatrixProjectDetail,
  PlatformFilterOption,
  Project,
  SuiteOption,
} from '../data';

/**
 * 设备唯一 key：以设备 id 为准（后端保证唯一）。
 * conIp / slotNumber 都可能重复（同一芯片下两台设备槽位号相同），不能作为唯一标识，
 * 否则选中集会相互覆盖，导致反选/框选漏选。
 * 空槽位没有 id，回落 chipId + slotNumber（同一芯片内槽位号不重复，且带前缀不会与设备 id 撞）。
 */
function deviceKey(device: DeviceSlot) {
  return device.id
    ? `id-${device.id}`
    : `slot-${device.chipId}-${device.slotNumber}`;
}

function isDeviceSelectable(device: DeviceSlot) {
  return hasDevicePermission(device) && isDeviceAvailable(device);
}

function matchPlatform(device: DeviceSlot, platform: FilterState['appId']) {
  if (platform === '' || platform == null) return true;
  const deviceAppIds = (device.accounts || [])
    .map((p) => p.appId)
    .filter((id): id is string => !!id);
  return deviceAppIds.some((appId) => appId == platform);
}

const DEVICE_OP_MAP: Record<string, string> = {
  powerOn: 'POWER_ON',
  powerOff: 'SHUTDOWN',
  restart: 'RESTART',
};

export function useMatrixView() {
  const scrcpyStore = useAccountPromotionScrcpyStore();
  const powerBatchStore = useAiboxPowerBatchStore();
  const dictStore = useDictStore();
  const { refreshByDeviceIds, toastAfterBatchDeviceUpdate } =
    useProjectionDeviceActions();
  /** 详情栏 Scrcpy 重连（刷新/强制刷新后由 DeviceDetailPanel 注册） */
  let detailScrcpyRefresh: (() => Promise<void>) | null = null;

  function registerDetailScrcpyRefresh(fn: (() => Promise<void>) | null) {
    detailScrcpyRefresh = fn;
  }

  function resolveDefaultDisplayMode(): DisplayMode {
    const allowed = dictStore
      .getDictOptions('DISPLAY_MODE')
      .filter((o) => o.name !== MATRIX_DISPLAY_MODE.DEVICE_INFO);
    return (
      allowed.find((o) => o.name === MATRIX_DISPLAY_MODE.BINDING)?.name ??
      MATRIX_DISPLAY_MODE.BINDING
    );
  }

  const chips = ref<Chip[]>([]);
  /** 分页筛选摘要：来自 page 接口 filteredRunning / filteredMaxConcurrency */
  const pageFilterSummary = ref({
    filteredRunning: 0,
    filteredMaxConcurrency: 0,
  });
  const projects = ref<Project[]>([]);
  /** 左栏项目搜索关键词（Enter 后带 keyword 请求接口） */
  const projectKeyword = ref('');
  const filters = reactive<FilterState>(defaultFilterState());
  /** 已点击「搜索」生效的条件（与表单保持同步，供快捷筛选等使用） */
  const appliedFilters = reactive<FilterState>(defaultFilterState());
  /** 已保存的筛选条件（快捷搜索，来自 view-preset 接口） */
  const filterPresets = ref<FilterPreset[]>([]);
  const activeFilterPresetId = ref<string | null>(null);
  /** 社媒平台选项：对齐投屏矩阵，接口 /application/management/page */
  const platformOptions = ref<PlatformFilterOption[]>([]);
  const tagOptions = ref<AccountTagOption[]>([]);
  const networkRegionOptions = ref<MatrixNetworkOption[]>([]);
  const tagOptionsLoading = ref(false);
  const networkRegionOptionsLoading = ref(false);
  const suiteOptions = ref<SuiteOption[]>([]);
  /** 芯片类型 → 节点级联（页面打开一次拉取缓存） */
  const chipTreeOptions = ref<MatrixChipCascaderOption[]>([]);
  const chipTreeLoading = ref(false);
  const chipCascaderProps = {
    multiple: true,
    emitPath: false,
    value: 'value',
    label: 'label',
    children: 'children',
  } as const;
  const matrixLoading = ref(false);
  const matrixLoadingMore = ref(false);
  const matrixPageCurrent = ref(1);
  const matrixPageTotal = ref(0);
  /** 避免筛选/刷新与加载更多竞态覆盖 */
  let matrixPageReqSeq = 0;
  let matrixPageRequest: Promise<void> | undefined;
  const globalStats = ref<GlobalStats>({ ...emptyGlobalStats });
  /** 统计接口加载中；未返回前卡片显示 "-"，不要把默认 0 当真实数据 */
  const statsLoading = ref(true);
  const statsLoaded = ref(false);
  let statsReqSeq = 0;
  /** 当前筛选摘要是否已由 page 接口返回 */
  const filterSummaryLoaded = ref(false);
  const displayMode = ref<DisplayMode>('');
  /** 网络质量 WS：按 deviceId 缓存推送，矩阵刷新后回写 */
  const proxySpeedWs = useProxySpeedWebSocket();
  const proxySpeedByDeviceId = new Map<
    string,
    { region?: string; speed?: string }
  >();
  /** REQ-002 v1.3：按平台 deviceId 挂角标，行键 (deviceId|appPackage)，纯 WS */
  const notifyAlert = useNotifyAlert();
  /**
   * 智能折叠：点按钮才生效；需已选社媒平台
   */
  const smartCollapse = ref(false);
  /** 点「智能折叠」时固化的平台，之后改筛选项不会自动重折 */
  const smartCollapsePlatformId = ref<FilterState['appId']>('');
  /** 高级筛选是否展开；常用筛选始终常驻 */
  const filterExpanded = ref(false);

  /**
   * 每行显示几个设备卡。
   * 'auto'（默认）：和原来一样按可用宽度自动换行；
   * 4-10：固定列数，右侧详情面板开合时卡片不再重新换行。
   */
  const CARDS_PER_ROW_KEY = 'matrix-cards-per-row';
  const cardsPerRow = ref<'auto' | number>(
    (() => {
      try {
        const saved = localStorage.getItem(CARDS_PER_ROW_KEY);
        if (!saved || saved === 'auto') return 'auto';
        const value = Number(saved);
        return Number.isFinite(value) && value >= 4 && value <= 10
          ? value
          : 'auto';
      } catch {
        return 'auto';
      }
    })(),
  );
  watch(cardsPerRow, (value) => {
    try {
      localStorage.setItem(CARDS_PER_ROW_KEY, String(value));
    } catch {
      // 忽略存储失败
    }
  });
  const selectedDeviceIds = ref<Set<string>>(new Set());
  /** 批量面板暂暗设备 ID（仍在选中列表，不参与后续操作） */
  const batchDimmedDeviceIds = ref<Set<string>>(new Set());
  /** 批量设备操作进行中的卡片 key（开机/关机/重启/刷新等） */
  const operatingDeviceKeys = ref<Set<string>>(new Set());
  /**
   * 双击右侧投屏浮出的独立浮窗（最多 2 个）。
   * 状态放页面 composable，避免改公共组件 / store。
   */
  const scrcpyFloats = ref<
    Array<{
      deviceId: string;
      /** 云机识别：芯片编码（CLOUD_PHONE 等），从矩阵槽位透传 */
      chipCode?: string;
      /** 云机识别：设备类型（CLOUD 等） */
      deviceType?: string;
      deviceIp?: string;
      deviceNum?: number | string;
      connIp?: string;
      deviceStatus?: string;
      check?: boolean;
      left: string;
      top: string;
    }>
  >([]);

  function openScrcpyFloat(row: {
    deviceId: string;
    chipCode?: string;
    deviceType?: string;
    deviceIp?: string;
    deviceNum?: number | string;
    connIp?: string;
    deviceStatus?: string;
    shared?: boolean;
    sharedOwnerNodeName?: string;
  }) {
    if (!row?.deviceId) return;
    const exists = scrcpyFloats.value.some((f) => f.deviceId === row.deviceId);
    if (exists) return;
    if (scrcpyFloats.value.length >= 2) {
      ElMessage.warning($t('scrcpy.maxLargeScreensReached'));
      return;
    }
    const index = scrcpyFloats.value.length;
    // 与大屏宽度一致（对齐投屏矩阵 width-large=390），左右错开避免重叠
    const width = 390;
    const centerOffset = index === 0 ? -width / 2 - 16 : width / 2 + 16;
    const left = Math.max(
      0,
      window.innerWidth / 2 + centerOffset - width / 2,
    );
    const top = Math.max(0, window.innerHeight * 0.12);
    scrcpyFloats.value = [
      ...scrcpyFloats.value,
      {
        ...row,
        check: true,
        left: `${Math.round(left)}px`,
        top: `${Math.round(top)}px`,
      },
    ];
  }

  function closeScrcpyFloat(deviceId?: string) {
    if (!deviceId) return;
    scrcpyFloats.value = scrcpyFloats.value.filter(
      (f) => f.deviceId !== deviceId,
    );
  }

  function moveScrcpyFloat(deviceId: string, left: string, top: string) {
    const target = scrcpyFloats.value.find((f) => f.deviceId === deviceId);
    if (!target) return;
    target.left = left;
    target.top = top;
  }

  function clearScrcpyFloats() {
    scrcpyFloats.value = [];
  }
  /** 右栏多选面板：device-selector 原始接口数据 */
  const deviceSelectorRaw = ref<MatrixDeviceSelector | null>(null);
  /** 补齐接口缺槽后的展示数据（与左侧已选对齐） */
  const deviceSelector = computed(() => {
    const api = deviceSelectorRaw.value;
    if (!api) return null;
    return patchDeviceSelectorSlots(api, selectedDevices.value, chips.value);
  });
  let deviceSelectorReqSeq = 0;
  /** 左侧项目单选；再次点击取消；未归集与普通项目互斥 */
  const activeProjectIds = ref<Set<string>>(new Set());
  /** 当前激活项目绑定的设备 ID（GET .../projects/{id}/devices） */
  const activeProjectDeviceIdSet = ref<Set<string>>(new Set());
  let projectDevicesReqSeq = 0;
  let projectScopeRequest: Promise<void> | undefined;
  const projectDeviceSelectionActive = ref(false);
  const projectFocusRequest = ref<{ deviceId: string } | null>(null);
  const selectedDevice = ref<DeviceSlot | null>(null);
  /** 右栏详情：接口 data 直接拷贝后供模板取值 */
  const deviceDetail = ref<MatrixDeviceDetail | null>(null);
  const showDetailPanel = ref(false);
  let deviceDetailReqSeq = 0;
  const showProjectPanel = ref(false);
  const projectEditMode = ref(false);
  const editingProject = ref<Project | null>(null);
  /** 新建子项目时传入的父级 id；顶级新建为 null */
  const creatingParentId = ref<string | null>(null);
  const creatingParentName = ref('');
  const projectDetail = ref<MatrixProjectDetail | null>(null);
  const projectPanelName = ref('');
  let projectDetailReqSeq = 0;
  /** 手动 ▸ 展开的芯片行（不受智能折叠开关关闭/开启时清空） */
  const manualExpandedChips = ref<Set<string>>(new Set());
  const showAssignedUserFilter = ref(true);
  /** 右侧面板触发「下一步」：Toolbar 监听并执行同一套逻辑 */
  const nextStepRequest = ref<string | null>(null);

  function requestNextStep(key: string) {
    nextStepRequest.value = key;
  }

  function clearNextStepRequest() {
    nextStepRequest.value = null;
  }

  const allDevices = computed(() => chips.value.flatMap((chip) => chip.slots));

  const filteredDevices = computed(() => allDevices.value);

  const filteredDeviceIdSet = computed(
    () => new Set(filteredDevices.value.map(deviceKey)),
  );

  /** 是否落在当前选中的项目范围内（未选项目=全部在范围内） */
  function isDeviceInProjectScope(device: DeviceSlot) {
    if (!activeProjectIds.value.size) return true;
    if (activeProjectIds.value.has(UNGROUPED_PROJECT_ID)) {
      return device.projectIds.length === 0;
    }
    return activeProjectDeviceIdSet.value.has(device.id);
  }

  const filterSummary = computed(() => ({
    count: pageFilterSummary.value.filteredRunning,
    maxConcurrent: pageFilterSummary.value.filteredMaxConcurrency,
  }));

  const ungroupedCount = computed(
    () => allDevices.value.filter((d) => d.projectIds.length === 0).length,
  );

  const selectedDevices = computed(() =>
    allDevices.value.filter((d) => selectedDeviceIds.value.has(deviceKey(d))),
  );

  const hasSelection = computed(() => selectedDeviceIds.value.size > 0);

  /**
   * 芯片行渲染单元（与 ChipGrid.vue 模板契约一致）：
   * - open：有匹配设备（或手动展开），渲染 chip 格 + 槽位设备卡
   * - collapsed：智能折叠的 0 匹配行，渲染「0台符合 ▸ 展开」占位块
   */
  const chipRows = computed(() =>
    chips.value.map((chip) => {
      // 智能折叠开启：按点击时固化的社媒平台统计匹配数；否则按已搜索筛选
      const matchedCount = chip.slots.filter((s) => {
        if (smartCollapse.value && smartCollapsePlatformId.value !== '') {
          return matchPlatform(s, smartCollapsePlatformId.value);
        }
        return filteredDeviceIdSet.value.has(deviceKey(s));
      }).length;
      const isManuallyExpanded = manualExpandedChips.value.has(chip.id);

      /**
       * 智能折叠：
       * - 仅点击按钮开启，且需已选社媒平台
       * - 开：匹配数 = 0 的芯片行折叠（渲染整行占位，「0台符合 ▸ 展开」）
       * - 关：全部芯片行展开
       * - 手动 ▸ 展开的行不受开关影响
       */
      const isCollapsed =
        smartCollapse.value && matchedCount === 0 && !isManuallyExpanded;

      return {
        kind: isCollapsed ? 'collapsed' : 'open',
        key: chip.id,
        row: {
          chip,
          matchedCount,
          isCollapsed,
          slots: chip.slots,
        },
      };
    }),
  );

  /** 连续无匹配芯片逐行折叠占位（每行一条「0台符合 ▸ 展开」，见 chipRows 契约） */
  function isDeviceFiltered(_device: DeviceSlot) {
    return true;
  }

  function isDeviceSelected(device: DeviceSlot) {
    const key = deviceKey(device);
    // 右侧批量暂暗的槽位，左侧同步取消选中高亮
    return (
      selectedDeviceIds.value.has(key) &&
      !batchDimmedDeviceIds.value.has(device.id)
    );
  }

  function isDeviceInActiveProject(device: DeviceSlot) {
    if (
      !activeProjectIds.value.size ||
      activeProjectIds.value.has(UNGROUPED_PROJECT_ID)
    )
      return false;
    return activeProjectDeviceIdSet.value.has(device.id);
  }

  function isDeviceInEditingProject(device: DeviceSlot) {
    if (!projectEditMode.value || !editingProject.value) return false;
    const slots = editingProject.value.slotMap[device.chipId] ?? [];
    return slots.includes(device.slotNumber);
  }

  async function fetchMatrixStats() {
    const seq = ++statsReqSeq;
    statsLoading.value = true;
    try {
      const res: any = await getWorkstationMatrixStatsApi();
      if (seq !== statsReqSeq) return;
      globalStats.value = mapMatrixStats(res.data);
      statsLoaded.value = true;
    } catch {
      if (seq !== statsReqSeq) return;
      // 保留上一次成功统计；首次失败时卡片保持 "-"
    } finally {
      if (seq === statsReqSeq) {
        statsLoading.value = false;
      }
    }
  }

  async function fetchMatrixProjects(keyword?: string) {
    if (keyword !== undefined) {
      projectKeyword.value = keyword.trim();
    }
    try {
      const params = projectKeyword.value
        ? { keyword: projectKeyword.value }
        : undefined;
      const res: any = await getWorkstationMatrixProjectsApi(params);
      projects.value = mapMatrixProjects(res.data ?? []);
      syncProjectsToDevices();
    } catch {
      projects.value = [];
    }
  }

  interface MatrixPageLoadOptions {
    append?: boolean;
    /** 静默刷新：不显示列表 loading（设备操作后同步最新状态用） */
    silent?: boolean;
  }

  function fetchMatrixPage(options?: MatrixPageLoadOptions) {
    if (options?.append && matrixPageRequest) return matrixPageRequest;
    const request = loadMatrixPage(options);
    matrixPageRequest = request;
    void request.then(() => {
      if (matrixPageRequest === request) matrixPageRequest = undefined;
    });
    return request;
  }

  async function loadMatrixPage(options?: MatrixPageLoadOptions) {
    if (!displayMode.value) return;
    const append = options?.append === true;
    const silent = options?.silent === true;
    if (append) {
      if (
        matrixLoading.value ||
        matrixLoadingMore.value ||
        chips.value.length >= matrixPageTotal.value
      ) {
        return;
      }
      matrixLoadingMore.value = true;
    } else {
      if (!silent) matrixLoading.value = true;
      matrixPageCurrent.value = 1;
      filterSummaryLoaded.value = false;
    }

    const reqSeq = ++matrixPageReqSeq;
    const current = append ? matrixPageCurrent.value + 1 : 1;

    try {
      const res: any = await getWorkstationMatrixPageApi(
        buildMatrixPageParams(append ? appliedFilters : filters, displayMode.value, {
          current,
          size: MATRIX_PAGE_SIZE,
        }),
      );
      if (reqSeq !== matrixPageReqSeq) return;

      const page = parseMatrixPageResponse(res.data);
      const pageChips = page.chips ?? [];

      // 续载无数据：钳制 total，避免 hasMore 一直为 true 疯狂请求
      if (append && pageChips.length === 0) {
        matrixPageTotal.value = chips.value.length;
        return;
      }

      const nextChips = append ? [...chips.value, ...pageChips] : pageChips;
      chips.value = nextChips;
      matrixPageCurrent.value = Number(page.current) || current;
      const apiTotal = Number(page.total);
      // total 异常/缺失时，用是否满页推断是否还有下一页
      if (Number.isFinite(apiTotal) && apiTotal >= 0) {
        matrixPageTotal.value = apiTotal;
      } else {
        matrixPageTotal.value =
          pageChips.length < MATRIX_PAGE_SIZE
            ? nextChips.length
            : nextChips.length + 1;
      }
      // 不足一页视为已到末页
      if (pageChips.length < MATRIX_PAGE_SIZE) {
        matrixPageTotal.value = nextChips.length;
      }
      pageFilterSummary.value = {
        filteredRunning: page.filteredRunning,
        filteredMaxConcurrency: page.filteredMaxConcurrency,
      };
      filterSummaryLoaded.value = true;
      syncProjectsToDevices();
      // 刷新矩阵后，把已推送的网络质量写回新槽位
      applyProxySpeedCacheToChips();
      // 信息提醒：搜索/翻页后强制用最新设备列表重订并 refresh
      if (!append && isNotifyAlertMode(displayMode.value)) {
        const appId = resolveNotifyAlertAppId();
        if (appId) {
          notifyAlert.syncAfterMatrixPage(
            collectVisiblePlatformDeviceIds(),
            appId,
          );
        }
      }
      // 项目范围仍按已记录的 deviceId 高亮，不自动改写选中集
    } catch {
      if (reqSeq !== matrixPageReqSeq) return;
      if (!append) {
        chips.value = [];
        matrixPageTotal.value = 0;
        pageFilterSummary.value = {
          filteredRunning: 0,
          filteredMaxConcurrency: 0,
        };
        filterSummaryLoaded.value = false;
      }
    } finally {
      if (reqSeq === matrixPageReqSeq) {
        matrixLoading.value = false;
        matrixLoadingMore.value = false;
      }
    }
  }

  const matrixHasMore = computed(
    () => chips.value.length < matrixPageTotal.value,
  );

  /** 滚动触底加载下一页 */
  function loadMoreMatrixPage() {
    void fetchMatrixPage({ append: true });
  }

  /** 将当前表单条件应用到矩阵（点「搜索」） */
  function applySearch() {
    Object.assign(appliedFilters, snapshotFilters(filters));
    void fetchMatrixPage();
  }

  /** 重置：筛选项 + 显示模式等操作栏状态 */
  function resetFilters() {
    Object.assign(filters, defaultFilterState());
    Object.assign(appliedFilters, defaultFilterState());
    displayMode.value = resolveDefaultDisplayMode();
    cardsPerRow.value = 'auto';
    smartCollapse.value = false;
    smartCollapsePlatformId.value = '';
    filterExpanded.value = false;
    activeFilterPresetId.value = null;
    activeProjectIds.value.clear();
    clearActiveProjectScope();
    manualExpandedChips.value.clear();
    clearSelection();
    void fetchMatrixPage();
  }

  /** 从接口 data 取出筛选字段（忽略 records 等分页噪声字段） */
  function filtersFromViewPreset(data: Record<string, any>): FilterState {
    return {
      keyword: data.keyword ?? '',
      userName: data.userName ?? '',
      chipNodeIds: data.chipNodeIds,
      mirrorRegion: data.mirrorRegion ?? '',
      availability: data.availability ?? '',
      taskStatus: data.taskStatus ?? '',
      appId: data.appId ?? '',
      loginStatus: data.loginStatus ?? [],
      accountTags: data.accountTags ?? [],
      networkRegions: data.networkRegions ?? [],
      suiteIds: data.suiteIds ?? [],
    };
  }

  /** 查询已保存筛选视图列表，放到「筛选条件」下 */
  async function fetchViewPreset() {
    try {
      const res = await getWorkstationMatrixViewPresetApi();
      const list = res?.data;
      if (!Array.isArray(list)) {
        filterPresets.value = [];
        return;
      }
      filterPresets.value = list.map((item) => {
        const filtersState = filtersFromViewPreset(item.query ?? {});
        return {
          id: item.id,
          name: item.name,
          filters: filtersState,
          displayMode: item.query?.displayMode,
        };
      });
    } catch {
      filterPresets.value = [];
    }
  }

  /** 删除已保存筛选视图；若删的是当前选中项，同步清空筛选输入并重新查询 */
  async function removeViewPreset(id: string) {
    if (!id) return false;
    const res: any = await deleteWorkstationMatrixViewPresetApi(id);
    if (res?.code !== 200) return false;
    if (activeFilterPresetId.value === id) {
      activeFilterPresetId.value = null;
      Object.assign(filters, defaultFilterState());
      Object.assign(appliedFilters, defaultFilterState());
      void fetchMatrixPage();
    }
    await fetchViewPreset();
    return true;
  }

  /** 是否存在有效搜索条件（不含显示模式） */
  function hasActiveFilters(state: FilterState = filters): boolean {
    return !!(
      state.keyword ||
      state.userName ||
      state.chipNodeIds.length > 0 ||
      state.mirrorRegion ||
      state.availability ||
      state.taskStatus ||
      (state.appId !== '' && state.appId != null) ||
      state.loginStatus.length > 0 ||
      state.accountTags?.length ||
      state.networkRegions?.length ||
      state.suiteIds?.length
    );
  }

  /** 保留视图：名称由用户手动输入 */
  async function keepView(name: string) {
    const trimmed = name.trim();
    if (!trimmed) return false;
    await saveWorkstationMatrixViewPresetApi({
      name: trimmed,
      query: buildMatrixPageParams(appliedFilters, displayMode.value, {
        current: 1,
        size: MATRIX_PAGE_SIZE,
      }),
    });
    await fetchViewPreset();
    return true;
  }

  /** 快捷搜索：套用已保存的筛选条件并立即生效 */
  function applyFilterPreset(id: string) {
    const preset = filterPresets.value.find((p) => p.id === id);
    if (!preset) return false;
    Object.assign(filters, snapshotFilters(preset.filters));
    if (preset.displayMode) displayMode.value = preset.displayMode;
    applySearch();
    activeFilterPresetId.value = id;
    return true;
  }

  function toggleChipCollapse(chipId: string) {
    const next = new Set(manualExpandedChips.value);
    if (next.has(chipId)) {
      next.delete(chipId);
    } else {
      next.add(chipId);
    }
    manualExpandedChips.value = next;
  }

  /**
   * 智能折叠：开关切换。
   * 开：需已选社媒平台，按该平台折叠 0 匹配芯片行。
   * 关：恢复全部芯片行展示。
   */
  function applySmartCollapse() {
    if (smartCollapse.value) {
      smartCollapse.value = false;
      smartCollapsePlatformId.value = '';
      return;
    }
    if (filters.appId === '' || filters.appId == null) {
      ElMessage.warning($t('matrixView.card.selectPlatform'));
      return;
    }
    smartCollapsePlatformId.value = filters.appId;
    smartCollapse.value = true;
    manualExpandedChips.value = new Set();
  }

  /** Shift / 框选的锚点 */
  const selectionAnchorKey = ref<string | null>(null);
  /** 按住 Alt 时为 true：网格切十字光标，提示可拖拽框选（与 Ctrl / Shift 一样走修饰键，非常驻模式） */
  const boxSelectMode = ref(false);

  /** 网格顺序：按芯片行 → 槽位，用于区间选 */
  function getOrderedSelectableDevices() {
    return chips.value.flatMap((chip) =>
      chip.slots.filter((d) => isDeviceSelectable(d)),
    );
  }

  function selectRangeByKeys(fromKey: string, toKey: string, replace = false) {
    const ordered = getOrderedSelectableDevices();
    const a = ordered.findIndex((d) => deviceKey(d) === fromKey);
    const b = ordered.findIndex((d) => deviceKey(d) === toKey);
    if (a < 0 || b < 0) return;
    const from = Math.min(a, b);
    const to = Math.max(a, b);
    const next = replace ? new Set<string>() : new Set(selectedDeviceIds.value);
    for (let i = from; i <= to; i++) {
      next.add(deviceKey(ordered[i]!));
    }
    selectedDeviceIds.value = next;
    syncSelectionPanel();
  }

  /**
   * 框选结果：按设备 key 批量选中
   * - add=true（按住 Shift）：并入已选
   * - 否则替换为框内设备
   */
  function applyMarqueeSelection(keys: string[], add = false) {
    const selectable = new Set(
      getOrderedSelectableDevices()
        .filter((d) => isDeviceFiltered(d) && isDeviceShownInGrid(d))
        .map(deviceKey),
    );
    const hit = keys.filter((k) => selectable.has(k));
    if (!hit.length) {
      if (!add) {
        selectedDeviceIds.value = new Set();
        syncSelectionPanel();
      }
      return;
    }
    if (add) {
      const next = new Set(selectedDeviceIds.value);
      for (const k of hit) next.add(k);
      selectedDeviceIds.value = next;
    } else {
      selectedDeviceIds.value = new Set(hit);
    }
    selectionAnchorKey.value = hit[hit.length - 1] ?? null;
    syncSelectionPanel();
  }

  /**
   * 设备选中：
   * - 普通点击：单选（点第二台即切到第二台；再点已选中的唯一一台可取消）
   * - Ctrl / Cmd + 点击：多选（加入 / 移出）
   * - Shift + 点击：从锚点连选（区间并入已选，不取消前面选中的）
   */
  function selectDevice(
    device: DeviceSlot,
    options: { shift?: boolean; ctrl?: boolean } | boolean = {},
  ) {
    const opts =
      typeof options === 'boolean' ? { shift: false, ctrl: false } : options;
    const key = deviceKey(device);
    // 不可用但真实存在且有权限的设备也允许单击打开右侧详情/投屏（用于查看原因、恢复或操作），
    // 但不参与 Ctrl/Shift 多选和批量操作，避免把不可用设备混进批量队列。
    if (!isDeviceSelectable(device)) {
      if (!hasDevicePermission(device) || !device.id) return;
      if (opts.shift || opts.ctrl) return;
      const onlySame =
        selectedDeviceIds.value.size === 1 && selectedDeviceIds.value.has(key);
      if (onlySame) {
        selectedDeviceIds.value = new Set();
        selectionAnchorKey.value = null;
        syncSelectionPanel();
        return;
      }
      selectedDeviceIds.value = new Set([key]);
      selectionAnchorKey.value = key;
      syncSelectionPanel();
      return;
    }

    const ordered = getOrderedSelectableDevices();
    const curIndex = ordered.findIndex((d) => deviceKey(d) === key);
    if (curIndex < 0) return;

    // Shift：从锚点连选（保留已选，区间并入）
    if (opts.shift && selectionAnchorKey.value) {
      selectRangeByKeys(selectionAnchorKey.value, key, false);
      selectionAnchorKey.value = key;
      return;
    }

    // Ctrl：多选切换
    if (opts.ctrl) {
      const next = new Set(selectedDeviceIds.value);
      if (next.has(key)) {
        if (batchDimmedDeviceIds.value.has(device.id)) {
          const dimmed = new Set(batchDimmedDeviceIds.value);
          dimmed.delete(device.id);
          batchDimmedDeviceIds.value = dimmed;
          selectionAnchorKey.value = key;
          return;
        }
        next.delete(key);
      } else {
        next.add(key);
      }
      selectedDeviceIds.value = next;
      selectionAnchorKey.value = key;
      syncSelectionPanel();
      return;
    }

    // 普通点击：单选切换
    if (
      selectedDeviceIds.value.has(key) &&
      selectedDeviceIds.value.size === 1
    ) {
      if (batchDimmedDeviceIds.value.has(device.id)) {
        const dimmed = new Set(batchDimmedDeviceIds.value);
        dimmed.delete(device.id);
        batchDimmedDeviceIds.value = dimmed;
        selectionAnchorKey.value = key;
        return;
      }
      selectedDeviceIds.value = new Set();
      selectionAnchorKey.value = null;
      syncSelectionPanel();
      return;
    }

    selectedDeviceIds.value = new Set([key]);
    selectionAnchorKey.value = key;
    syncSelectionPanel();
  }

  /** 记录项目绑定的设备 ID（仅高亮范围，不写入选中集） */
  function setActiveProjectDeviceIds(deviceIds: string[]) {
    activeProjectDeviceIdSet.value = new Set(deviceIds.filter(Boolean));
  }

  /** 取消某个项目时，清除项目范围（不改动手动选中的设备） */
  function clearActiveProjectScope() {
    activeProjectDeviceIdSet.value = new Set();
    projectFocusRequest.value = null;
    projectDevicesReqSeq += 1;
    projectScopeRequest = undefined;
  }

  function activateProject(projectId: string) {
    if (activeProjectIds.value.has(projectId) && projectScopeRequest) {
      return projectScopeRequest;
    }

    activeProjectIds.value = new Set([projectId]);
    clearActiveProjectScope();
    const seq = projectDevicesReqSeq;
    projectScopeRequest = (async () => {
      try {
        const res = await getWorkstationMatrixProjectDevicesApi(projectId);
        if (seq === projectDevicesReqSeq) setActiveProjectDeviceIds(res?.data ?? []);
      } catch {
        if (seq === projectDevicesReqSeq) projectScopeRequest = undefined;
      }
    })();
    return projectScopeRequest;
  }

  /** 单击查看橙色项目范围，再点同一个预览中的项目可取消。 */
  function toggleProject(projectId: string) {
    if (activeProjectIds.value.has(projectId) && !projectDeviceSelectionActive.value) {
      activeProjectIds.value = new Set();
      clearActiveProjectScope();
      return;
    }
    void showProjectDevices(projectId, false);
  }

  function selectProjectDevices(projectId: string) {
    return showProjectDevices(projectId, true);
  }

  async function showProjectDevices(projectId: string, selectDevices: boolean) {
    clearSelection();
    const originalSelection = selectedDeviceIds.value;
    const scopeRequest = activateProject(projectId);
    const scopeSeq = projectDevicesReqSeq;
    const isCurrent = () =>
      scopeSeq === projectDevicesReqSeq && selectedDeviceIds.value === originalSelection;

    await scopeRequest;
    if (!isCurrent() || !projectScopeRequest) return;

    const projectIds = activeProjectDeviceIdSet.value;
    const pendingIds = new Set(projectIds);
    const findFirstShownDevice = (ids: Set<string>) => {
      for (const block of chipRows.value) {
        if (block.kind !== 'open') continue;
        const device = block.row.slots.find((slot) =>
          ids.has(slot.id) && isDeviceShownInGrid(slot),
        );
        if (device) return device.id;
      }
    };

    while (isCurrent() && pendingIds.size > 0) {
      await matrixPageRequest;
      if (!isCurrent()) return;
      for (const device of allDevices.value) pendingIds.delete(device.id);
      if (!selectDevices && findFirstShownDevice(projectIds)) break;
      if (pendingIds.size === 0 || !matrixHasMore.value) break;

      const page = matrixPageCurrent.value;
      await fetchMatrixPage({ append: true });
      if (matrixHasMore.value && matrixPageCurrent.value === page) return;
    }

    if (!isCurrent() || projectIds !== activeProjectDeviceIdSet.value) return;
    if (!selectDevices) {
      const deviceId = findFirstShownDevice(projectIds);
      if (deviceId) projectFocusRequest.value = { deviceId };
      return;
    }
    const devices = allDevices.value.filter((device) =>
      projectIds.has(device.id) && isDeviceSelectable(device),
    );
    if (!devices.length) {
      ElMessage.info($t('matrixView.message.projectNoSelectableDevices'));
      return;
    }
    selectedDeviceIds.value = new Set(devices.map(deviceKey));
    projectDeviceSelectionActive.value = true;
    syncSelectionPanel();
    const deviceId = findFirstShownDevice(new Set(devices.map((device) => device.id)));
    if (deviceId) projectFocusRequest.value = { deviceId };
  }

  function selectUngrouped() {
    if (activeProjectIds.value.has(UNGROUPED_PROJECT_ID)) {
      activeProjectIds.value = new Set();
      clearActiveProjectScope();
    } else {
      activeProjectIds.value = new Set([UNGROUPED_PROJECT_ID]);
      clearActiveProjectScope();
    }
  }

  function clearSelection() {
    projectDeviceSelectionActive.value = false;
    projectFocusRequest.value = null;
    selectedDeviceIds.value = new Set();
    batchDimmedDeviceIds.value = new Set();
    deviceSelectorRaw.value = null;
    deviceSelectorReqSeq += 1;
    deviceDetailReqSeq += 1;
    selectedDevice.value = null;
    deviceDetail.value = null;
    selectionAnchorKey.value = null;
    boxSelectMode.value = false;
    showDetailPanel.value = false;
  }

  function selectAllFiltered() {
    selectedDeviceIds.value = new Set(
      filteredDevices.value
        .filter(
          (d) =>
            isDeviceInProjectScope(d) && isDeviceSelectable(d),
        )
        .map(deviceKey),
    );
    syncSelectionPanel();
  }

  /** 该芯片当前可见且可选设备是否已全部选中（左侧信息格高亮） */
  function isChipSelected(chipId: string) {
    const chip = chips.value.find((c) => c.id === chipId);
    if (!chip) return false;
    const selectable = (chip.slots ?? []).filter(
      (d) =>
        isDeviceSelectable(d) &&
        isDeviceInProjectScope(d) &&
        isDeviceShownInGrid(d),
    );
    if (!selectable.length) return false;
    return selectable.every((d) => selectedDeviceIds.value.has(deviceKey(d)));
  }

  /**
   * 点左侧芯片信息格：全选该芯片当前可见且可选的设备。
   * - 普通点击：只选该芯片（替换已选）
   * - Ctrl/⌘：与其它芯片累加多选；该芯片已全选则取消该芯片
   */
  function toggleChipSelect(
    chipId: string,
    options?: { ctrl?: boolean },
  ) {
    const chip = chips.value.find((c) => c.id === chipId);
    if (!chip) return;
    const selectable = (chip.slots ?? []).filter(
      (d) =>
        isDeviceSelectable(d) &&
        isDeviceInProjectScope(d) &&
        isDeviceShownInGrid(d),
    );
    if (!selectable.length) return;

    const keys = selectable.map(deviceKey);
    const allSelected = keys.every((k) => selectedDeviceIds.value.has(k));
    const ctrl = options?.ctrl === true;

    if (ctrl) {
      const next = new Set(selectedDeviceIds.value);
      if (allSelected) {
        keys.forEach((k) => next.delete(k));
      } else {
        keys.forEach((k) => next.add(k));
      }
      selectedDeviceIds.value = next;
    } else if (allSelected && keys.length === selectedDeviceIds.value.size) {
      // 当前只选了这一芯片且已全选 → 再点取消
      selectedDeviceIds.value = new Set();
    } else {
      selectedDeviceIds.value = new Set(keys);
    }
    syncSelectionPanel();
  }

  /** 反选：在当前筛选且可选设备中，切换选中状态 */
  function invertSelection() {
    const selectable = filteredDevices.value.filter(
      (d) =>
        isDeviceInProjectScope(d) && isDeviceSelectable(d),
    );
    const next = new Set(selectedDeviceIds.value);
    for (const device of selectable) {
      const key = deviceKey(device);
      if (next.has(key)) next.delete(key);
      else next.add(key);
    }
    selectedDeviceIds.value = next;
    syncSelectionPanel();
  }

  async function loadSelectedDeviceDetail(base: DeviceSlot) {
    if (!base.id) return;
    const seq = ++deviceDetailReqSeq;
    // 切换设备时保留上一份详情，避免右侧内容瞬间塌缩抖动
    try {
      const res: any = await getWorkstationMatrixDeviceDetailApi(base.id);
      if (seq !== deviceDetailReqSeq) return;
      deviceDetail.value = (res.data as MatrixDeviceDetail) ?? null;
    } catch {
      if (seq !== deviceDetailReqSeq) return;
      deviceDetail.value = null;
    }
  }

  function setSingleSelectedDevice(device: DeviceSlot | null) {
    selectedDevice.value = device;
    if (!device?.id) {
      deviceDetail.value = null;
      deviceDetailReqSeq += 1;
      return;
    }
    void loadSelectedDeviceDetail(device);
  }

  function syncSelectionPanel() {
    const size = selectedDeviceIds.value.size;
    if (size === 0) projectDeviceSelectionActive.value = false;
    // 清理已不在选中集中的暂暗项
    if (batchDimmedDeviceIds.value.size) {
      const selectedIds = new Set(
        allDevices.value
          .filter((d) => selectedDeviceIds.value.has(deviceKey(d)))
          .map((d) => d.id),
      );
      batchDimmedDeviceIds.value = new Set(
        [...batchDimmedDeviceIds.value].filter((id) => selectedIds.has(id)),
      );
    }
    if (size === 1) {
      const key = [...selectedDeviceIds.value][0]!;
      setSingleSelectedDevice(
        allDevices.value.find((d) => deviceKey(d) === key) ?? null,
      );
    } else {
      setSingleSelectedDevice(null);
    }
    showDetailPanel.value = size > 0;
  }

  /**
   * 智能选择：优先从不同芯片各取一台，尽量分散，取满 N 台后停止
   * （需求文档：确保选中设备分布在不同芯片上，并发抢占最小）
   */
  function smartSelect(count: number) {
    const candidates = filteredDevices.value.filter(
      (d) =>
        isDeviceInProjectScope(d) && isDeviceSelectable(d),
    );
    const picked: DeviceSlot[] = [];
    const usedChips = new Set<string>();
    // 第一轮：每芯片最多取 1 台
    for (const device of candidates) {
      if (picked.length >= count) break;
      if (!usedChips.has(device.chipId)) {
        picked.push(device);
        usedChips.add(device.chipId);
      }
    }
    // 第二轮：仍不足则继续按筛选顺序补齐
    for (const device of candidates) {
      if (picked.length >= count) break;
      if (!picked.find((p) => deviceKey(p) === deviceKey(device))) {
        picked.push(device);
      }
    }
    selectedDeviceIds.value = new Set(picked.map(deviceKey));
    batchDimmedDeviceIds.value = new Set();
    setSingleSelectedDevice(picked.length === 1 ? picked[0]! : null);
    showDetailPanel.value = picked.length > 0;
    ElMessage.success(
      $t('matrixView.message.smartSelectDone', { n: picked.length }),
    );
  }

  const activeSelectedDevices = computed(() =>
    selectedDevices.value.filter((d) => !batchDimmedDeviceIds.value.has(d.id)),
  );

  function isBatchSlotDimmed(deviceId?: string | null) {
    return !!deviceId && batchDimmedDeviceIds.value.has(deviceId);
  }

  /** 右侧多选面板点槽位：切暗/恢复，不移出选中集；左侧同步取消高亮 */
  function toggleBatchSlotDim(deviceId?: string | null) {
    if (!deviceId) return;
    const next = new Set(batchDimmedDeviceIds.value);
    if (next.has(deviceId)) next.delete(deviceId);
    else next.add(deviceId);
    batchDimmedDeviceIds.value = next;
  }

  /** 按 deviceId 移出选中集（取消选择等场景） */
  function deselectDeviceById(deviceId?: string | null) {
    if (!deviceId) return;
    const device = allDevices.value.find((d) => d.id === deviceId);
    if (!device) return;
    const key = deviceKey(device);
    if (!selectedDeviceIds.value.has(key)) return;
    const next = new Set(selectedDeviceIds.value);
    next.delete(key);
    selectedDeviceIds.value = next;
    if (batchDimmedDeviceIds.value.has(deviceId)) {
      const dimmed = new Set(batchDimmedDeviceIds.value);
      dimmed.delete(deviceId);
      batchDimmedDeviceIds.value = dimmed;
    }
    syncSelectionPanel();
  }

  /** 多选面板：按当前选中设备 ID 拉 device-selector */
  async function fetchDeviceSelector() {
    const deviceIds = selectedDevices.value.map((d) => d.id).filter(Boolean);
    const seq = ++deviceSelectorReqSeq;
    if (deviceIds.length < 2) {
      deviceSelectorRaw.value = null;
      return;
    }
    try {
      const res = await postWorkstationMatrixDeviceSelectorApi({ deviceIds });
      if (seq !== deviceSelectorReqSeq) return;
      deviceSelectorRaw.value = res?.data ?? null;
    } catch {
      if (seq !== deviceSelectorReqSeq) return;
      deviceSelectorRaw.value = null;
    }
  }

  watch(
    () => selectedDevices.value.map((d) => d.id).join(','),
    () => {
      void fetchDeviceSelector();
    },
  );

  /**
   * 智能补选到 N 台：POST device-selector/fill
   * fillCount = 目标总数；返回最终 deviceIds（已选在前、补选在后）
   */
  async function smartSupplementTo(target: number) {
    const n = Math.floor(Number(target));
    if (!Number.isFinite(n) || n <= 0) {
      ElMessage.warning($t('matrixView.detail.supplementInvalid'));
      return;
    }
    const currentIds = selectedDevices.value
      .map((d) => d.id)
      .filter(Boolean);
    if (n <= currentIds.length) {
      ElMessage.info(
        $t('matrixView.detail.supplementAlreadyEnough', {
          n: currentIds.length,
        }),
      );
      return;
    }

    try {
      const res: any = await postWorkstationMatrixDeviceSelectorFillApi({
        deviceIds: currentIds,
        fillCount: n,
      });
      const finalIds: string[] = res?.data?.deviceIds ?? [];
      if (!finalIds.length) {
        ElMessage.warning($t('matrixView.detail.supplementNoMore'));
        return;
      }

      const idSet = new Set(finalIds);
      selectedDeviceIds.value = new Set(
        allDevices.value
          .filter((d) => idSet.has(d.id) && isDeviceSelectable(d))
          .map(deviceKey),
      );
      batchDimmedDeviceIds.value = new Set();
      syncSelectionPanel();

      const finalCount = selectedDeviceIds.value.size;
      if (finalCount <= currentIds.length) {
        ElMessage.warning($t('matrixView.detail.supplementNoMoreFiltered'));
      } else if (finalCount < n) {
        ElMessage.warning($t('matrixView.detail.supplementNoMoreFiltered'));
      } else {
        ElMessage.success(
          $t('matrixView.detail.supplementDone', { n: finalCount }),
        );
      }
    } catch {
      /* socialClient 已提示 */
    }
  }

  function isProjectActive(projectId: string) {
    return activeProjectIds.value.has(projectId);
  }

  /** 当前用于编辑的第一个普通项目 id */
  const primaryActiveProjectId = computed(() => {
    for (const id of activeProjectIds.value) {
      if (id !== UNGROUPED_PROJECT_ID) return id;
    }
    return null;
  });

  function findProjectById(
    list: Project[],
    id: string,
  ): Project | null {
    for (const p of list) {
      if (p.id === id) return p;
      if (p.children?.length) {
        const found = findProjectById(p.children, id);
        if (found) return found;
      }
    }
    return null;
  }

  function buildProjectSlotMap(devices: DeviceSlot[]) {
    const slotMap: Record<string, number[]> = {};
    for (const device of devices) {
      const slots = slotMap[device.chipId] ?? (slotMap[device.chipId] = []);
      if (!slots.includes(device.slotNumber)) {
        slots.push(device.slotNumber);
      }
    }
    return slotMap;
  }


  async function loadProjectDetail(projectId: string) {
    const seq = ++projectDetailReqSeq;
    projectDetail.value = null;
    try {
      const res: any = await getWorkstationMatrixProjectDetailApi(projectId);
      if (seq !== projectDetailReqSeq || !projectEditMode.value) return;
      const data = res.data as MatrixProjectDetail | null;
      projectDetail.value = data ?? null;
      if (data?.projectName) projectPanelName.value = data.projectName;
    } catch {
      if (seq !== projectDetailReqSeq) return;
      projectDetail.value = null;
    }
  }

  function openProjectPanel(
    mode: 'create' | 'edit' = 'create',
    project?: Project | null,
    options?: { parentId?: string | null; parentName?: string },
  ) {
    showProjectPanel.value = true;
    projectDetail.value = null;
    const target =
      project ??
      (mode === 'edit' && primaryActiveProjectId.value
        ? findProjectById(projects.value, primaryActiveProjectId.value)
        : null);

    const selected = activeSelectedDevices.value;
    const slotMapFromSelection = buildProjectSlotMap(selected);

    if (mode === 'edit' && target) {
      creatingParentId.value = null;
      creatingParentName.value = '';
      projectEditMode.value = true;
      editingProject.value = {
        ...JSON.parse(JSON.stringify(target)),
        slotMap: Object.keys(slotMapFromSelection).length
          ? slotMapFromSelection
          : {},
      };
      projectPanelName.value = target.name;
      void loadProjectDetail(target.id);
    } else {
      // 先作废进行中的详情请求，避免异步回写把新建名称覆盖成父项目名
      projectDetailReqSeq += 1;
      creatingParentId.value = options?.parentId ?? null;
      creatingParentName.value = options?.parentName ?? '';
      projectEditMode.value = false;
      editingProject.value = {
        id: '',
        name: '',
        slotCount: selected.length,
        slotMap: slotMapFromSelection,
      };
      projectPanelName.value = '';
    }
  }

  async function deleteProject(project: Project) {
    await deleteWorkstationMatrixProjectApi(project.id);
    if (activeProjectIds.value.has(project.id)) {
      const next = new Set(activeProjectIds.value);
      next.delete(project.id);
      activeProjectIds.value = next;
      if (!next.size) clearActiveProjectScope();
    }
    await fetchMatrixProjects();
    ElMessage.success(
      $t('matrixView.message.projectDeleted', { name: project.name }),
    );
  }

  function closeProjectPanel() {
    showProjectPanel.value = false;
    projectEditMode.value = false;
    editingProject.value = null;
    creatingParentId.value = null;
    creatingParentName.value = '';
    projectDetail.value = null;
    projectPanelName.value = '';
    projectDetailReqSeq += 1;
  }

  function toggleDeviceInProject(device: DeviceSlot) {
    if (!projectEditMode.value || !editingProject.value) return;
    const { chipId, slotNumber } = device;
    const map = editingProject.value.slotMap;
    if (!map[chipId]) map[chipId] = [];
    const idx = map[chipId].indexOf(slotNumber);
    if (idx >= 0) {
      map[chipId].splice(idx, 1);
      if (!map[chipId].length) delete map[chipId];
    } else {
      map[chipId].push(slotNumber);
    }
    let count = 0;
    Object.values(map).forEach((arr) => {
      count += arr.length;
    });
    editingProject.value.slotCount = count;
  }

  function collectSelectedDeviceIds(devices = activeSelectedDevices.value) {
    return devices.map((d) => d.id).filter(Boolean);
  }

  async function submitProjectSave(params: {
    id?: string;
    projectName: string;
    deviceIds?: string[];
    appId?: string;
    parentId?: string | null;
  }) {
    if (params.id) {
      await updateWorkstationMatrixProjectApi(
        buildUpdateProjectPayload({
          id: params.id,
          projectName: params.projectName,
          deviceIds: params.deviceIds,
          appId: params.appId,
          parentId: params.parentId ?? undefined,
        }),
      );
    } else {
      await createWorkstationMatrixProjectApi(
        buildCreateProjectPayload({
          projectName: params.projectName,
          deviceIds: params.deviceIds ?? [],
          appId: params.appId,
          parentId: params.parentId,
        }),
      );
    }
    await fetchMatrixProjects();
  }

  async function saveProject() {
    const projectName = projectPanelName.value.trim();
    if (!projectName) {
      ElMessage.warning($t('matrixView.message.enterProjectName'));
      return;
    }

    const deviceIds = collectSelectedDeviceIds();
    // 编辑=追加选中设备，必须有选中；新建/子项目=保存，可只填名称
    if (projectEditMode.value && !deviceIds.length) {
      ElMessage.warning($t('matrixView.message.selectDeviceFirst'));
      return;
    }

    if (editingProject.value && deviceIds.length) {
      const slotMap = buildProjectSlotMap(activeSelectedDevices.value);
      editingProject.value.slotMap = slotMap;
      editingProject.value.slotCount = deviceIds.length;
    }

    try {
      await submitProjectSave({
        id: projectEditMode.value ? editingProject.value?.id : undefined,
        projectName,
        deviceIds,
        parentId: projectEditMode.value ? undefined : creatingParentId.value,
      });
      ElMessage.success(
        projectEditMode.value
          ? $t('matrixView.message.projectDevicesAppended', {
              n: deviceIds.length,
            })
          : $t('matrixView.common.saveSuccess'),
      );
      if (projectEditMode.value && editingProject.value?.id) {
        await refreshProjectAfterDeviceChange(editingProject.value.id);
      }
      closeProjectPanel();
    } catch {
      // 错误由全局拦截器处理
    }
  }

  /** 编辑项目：按选中设备集合解绑 */
  async function removeSelectedDevicesFromProject() {
    if (!projectEditMode.value || !editingProject.value?.id) {
      ElMessage.warning($t('matrixView.message.editProjectFirst'));
      return;
    }
    const deviceIds = collectSelectedDeviceIds();
    if (!deviceIds.length) {
      ElMessage.warning($t('matrixView.message.selectDeviceFirst'));
      return;
    }

    try {
      await ElMessageBox.confirm(
        $t('matrixView.message.confirmRemoveDevices', {
          n: deviceIds.length,
        }),
        $t('common.tip'),
        {
          type: 'warning',
          cancelButtonText: $t('common.cancel'),
          confirmButtonText: $t('common.confirm'),
        },
      );
    } catch {
      return;
    }

    try {
      const res: any = await unbindWorkstationMatrixProjectDevicesApi({
        projectId: editingProject.value.id,
        deviceIds,
      });
      if (res?.code !== 200) return;
      ElMessage.success(
        $t('matrixView.message.projectDevicesRemoved', {
          n: deviceIds.length,
        }),
      );
      await refreshProjectAfterDeviceChange(editingProject.value.id);
      closeProjectPanel();
    } catch {
      // 错误由全局拦截器处理
    }
  }

  /** 追加/移除设备后刷新项目列表、详情与左侧项目高亮范围 */
  async function refreshProjectAfterDeviceChange(projectId: string) {
    await fetchMatrixProjects();
    if (projectEditMode.value && editingProject.value?.id === projectId) {
      await loadProjectDetail(projectId);
    }
    if (activeProjectIds.value.has(projectId)) {
      try {
        const res = await getWorkstationMatrixProjectDevicesApi(projectId);
        if (activeProjectIds.value.has(projectId)) {
          setActiveProjectDeviceIds(res?.data ?? []);
        }
      } catch {
        // ignore
      }
    }
  }

  /**
   * 快捷保存项目编组：把当前右侧选中的设备写入指定项目
   */
  async function saveProjectGroupingFromSelection(project: Project) {
    const deviceIds = collectSelectedDeviceIds();
    if (!deviceIds.length) {
      ElMessage.warning($t('matrixView.message.selectDeviceFirst'));
      return;
    }

    try {
      await submitProjectSave({
        id: project.id,
        projectName: project.name,
        deviceIds,
      });
      ElMessage.success(
        $t('matrixView.message.projectGroupingSaved', {
          name: project.name,
          n: deviceIds.length,
        }),
      );
    } catch {
      // 错误由全局拦截器处理
    }
  }

  function syncProjectsToDevices() {
    const flat = flattenProjects(projects.value);
    allDevices.value.forEach((device) => {
      device.projectIds = flat
        .filter((p) => p.slotMap[device.chipId]?.includes(device.slotNumber))
        .map((p) => p.id);
    });
  }

  function refreshData() {
    void fetchMatrixStats();
    void fetchMatrixProjects();
    void fetchMatrixPage();
    ElMessage.success($t('matrixView.message.statusRefreshed'));
  }

  function syncScrcpyContextFromSelection() {
    const list = activeSelectedDevices.value.map((d) => ({
      id: d.id,
      deviceId: d.id,
      deviceIp: d.deviceIp,
      deviceStatus: getDeviceRuntime(d),
      shared: d.shared === true,
      sharedOwnerNodeId: d.sharedOwnerNodeId,
      sharedOwnerNodeName: d.sharedOwnerNodeName,
      sharedOwnerOnline: d.sharedOwnerOnline,
      readonly: d.readonly === true,
      check: true,
    }));
    scrcpyStore.checkDeviceList = list;
    scrcpyStore.checkDeviceID = list.map((d) => d.deviceId);
  }

  function updateSlotsRunStatus(
    operation: string,
    res: unknown,
    deviceIds: string[],
  ) {
    const nextStatus =
      operation === 'SHUTDOWN'
        ? RUNTIME_STATUS.OFFLINE
        : operation === 'POWER_ON' || operation === 'RESTART'
          ? RUNTIME_STATUS.ONLINE
          : null;
    if (!nextStatus) return;

    const idSet = new Set(deviceIds);
    chips.value.forEach((chip) => {
      chip.slots.forEach((slot) => {
        if (
          idSet.has(slot.id) &&
          isDeviceUpdateRowOk(res, slot.id)
        ) {
          slot.runtime = nextStatus;
          slot.effectiveStatus = nextStatus;
        }
      });
    });

    const current = selectedDevice.value;
    if (
      current &&
      idSet.has(current.id) &&
      isDeviceUpdateRowOk(res, current.id)
    ) {
      selectedDevice.value = {
        ...current,
        runtime: nextStatus,
        effectiveStatus: nextStatus,
      };
    }
  }

  function isDeviceOperating(device: DeviceSlot) {
    return operatingDeviceKeys.value.has(deviceKey(device));
  }

  /** 右侧详情 / 浮窗开关机成功 → 回写左侧矩阵卡片状态（updateDetailStatus 注入） */
  function applyScrcpyPowerStatus(params: Record<string, any>) {
    const operation = params?.operation as string;
    let nextStatus: null | string = null;
    if (operation === 'SHUTDOWN') nextStatus = RUNTIME_STATUS.OFFLINE;
    if (operation === 'POWER_ON' || operation === 'RESTART') {
      nextStatus = RUNTIME_STATUS.ONLINE;
    }
    if (!nextStatus) return;

    const rawIds: Array<number | string> = Array.isArray(params?.deviceIds)
      ? params.deviceIds
      : [];
    const idSet = new Set(rawIds.map(String));
    const current = selectedDevice.value;
    // 没有下发 id 时只回写当前选中的设备，避免把整页卡片都改掉
    if (idSet.size === 0 && current?.id) idSet.add(String(current.id));
    if (idSet.size === 0) return;

    chips.value.forEach((chip) => {
      chip.slots.forEach((slot) => {
        if (!slot.id || !idSet.has(String(slot.id))) return;
        slot.runtime = nextStatus;
        slot.effectiveStatus = nextStatus;
      });
    });

    if (current?.id && idSet.has(String(current.id))) {
      selectedDevice.value = {
        ...current,
        runtime: nextStatus,
        effectiveStatus: nextStatus,
      };
    }
  }

  /** 设备操作后静默同步列表与总览统计：不显示 loading，也不打断当前浏览 */
  async function syncAfterDeviceOp() {
    await fetchMatrixPage({ silent: true });
    void fetchMatrixStats();
  }

  /** 批量开机进度快照：仅 online 回写 ONLINE（waitingIp 仍不可投屏） */
  function applyPowerBatchSnapshot(view: {
    devices?: Array<{ deviceId?: number | string; state?: string }>;
  }) {
    const onlineIds = new Set(
      (view?.devices ?? [])
        .filter((device) => device.state === 'online')
        .map((device) => String(device.deviceId)),
    );
    if (onlineIds.size === 0) return;
    chips.value.forEach((chip) => {
      chip.slots.forEach((slot) => {
        if (!slot.id || !onlineIds.has(String(slot.id))) return;
        slot.runtime = RUNTIME_STATUS.ONLINE;
        slot.effectiveStatus = RUNTIME_STATUS.ONLINE;
      });
    });
    if (selectedDevice.value?.id && onlineIds.has(String(selectedDevice.value.id))) {
      selectedDevice.value = {
        ...selectedDevice.value,
        runtime: RUNTIME_STATUS.ONLINE,
        effectiveStatus: RUNTIME_STATUS.ONLINE,
      };
    }
  }

  /** 批次结束 / 手动刷新：同步列表与统计并重连详情投屏 */
  async function refreshAfterPowerBatch() {
    await syncAfterDeviceOp();
    await detailScrcpyRefresh?.();
  }

  /** 详情栏刷新进行中，避免连点 / 穿透重复提示 */
  let detailRefreshInFlight = false;

  /**
   * 设备操作
   * @param options.quietCards 为 true 时不给左侧设备卡盖 loading（详情栏刷新专用）
   */
  async function runDeviceOp(
    key: string,
    options?: { quietCards?: boolean },
  ) {
    if (!activeSelectedDevices.value.length) {
      ElMessage.warning($t('matrixView.message.selectDeviceFirst'));
      return;
    }

    const targets = activeSelectedDevices.value;
    // 共享设备只允许查看、执行任务、投屏控制，不允许在本机做开关机/重启/刷新/安装等设备管理操作
    if (targets.some((d) => d.shared)) {
      ElMessage.warning($t('matrixView.message.sharedDeviceOpNotAllowed'));
      return;
    }

    if (key === 'installApp') {
      // 对齐投屏矩阵：所选含离线则拦截
      if (
        activeSelectedDevices.value.some(
          (d) => getDeviceRuntime(d) !== RUNTIME_STATUS.ONLINE,
        )
      ) {
        ElMessage.warning($t('projectionMatrix.btnOptions.deviceOfflineWarning'));
        return;
      }
      syncScrcpyContextFromSelection();
      scrcpyStore.embeddedVisibleAPK = true;
      return;
    }

    const quietCards = options?.quietCards === true;
    if (!quietCards) {
      operatingDeviceKeys.value = new Set(targets.map(deviceKey));
    }
    try {
      // 刷新 / 强制刷新：对齐投屏矩阵 BtnOptions.refreshFn
      if (key === 'refresh' || key === 'forceRefresh') {
        if (detailRefreshInFlight) return;
        if (
          targets.some((d) => getDeviceRuntime(d) !== RUNTIME_STATUS.ONLINE)
        ) {
          ElMessage.warning($t('projectionMatrix.btnOptions.deviceOfflineWarning'));
          return;
        }
        const deviceIds = targets.map((d) => d.id);
        detailRefreshInFlight = true;
        try {
          await refreshByDeviceIds(deviceIds, {
            isRestart: key === 'forceRefresh',
          });
          ElMessage.success($t('projectionMatrix.btnOptions.operationSuccess'));
          // 详情栏发起：只重连右侧投屏；工具栏发起同样重连（若有详情）
          await detailScrcpyRefresh?.();
          // 刷新类操作后拉一次最新列表与统计
          syncAfterDeviceOp();
        } catch {
          return;
        } finally {
          detailRefreshInFlight = false;
        }
        return;
      }

      const operation = DEVICE_OP_MAP[key];
      if (!operation) return;

      const isPowerOn = operation === 'POWER_ON';
      if (isPowerOn && powerBatchStore.isLocked) {
        ElMessage.warning($t('powerBatch.operationInProgress'));
        return;
      }

      // 开机 / 关机 / 重启：与投屏矩阵一致，不做离线拦截，直接下发（离线机由后端忽略）
      syncScrcpyContextFromSelection();
      const deviceIds = targets.map((d) => d.id);
      const targetRows: Record<string, unknown>[] = targets.map((device) => ({
        ...device,
        deviceId: device.id,
      }));

      let res: any;
      try {
        res = await scrcpyStore.getDeviceUpdate(
          { data: { operation } },
          isPowerOn ? { acceptWarn: true } : undefined,
        );
      } catch (error: any) {
        // 后端只回 code/msg（成功 N 个、失败 N 个），data 可能为 null：
        // 拿不到逐台结果，就直接重拉列表让状态以服务端为准
        // （错误提示已由 request 拦截器统一弹出）
        const payload = error?.response?.data?.data;
        if (payload) {
          res = { data: payload };
          updateSlotsRunStatus(operation, res, deviceIds);
          applyDeviceStatusAfterPowerOp(
            scrcpyStore.checkDeviceList,
            operation,
            res,
            { deviceIds },
          );
        }
        // 部分成功 / 失败也必须刷新，否则列表停在旧状态
        await syncAfterDeviceOp();
        return;
      }

      const batch = res?.data;
      if (isPowerOn && batch?.batchId) {
        if (res?.code !== 200 && res?.msg) {
          ElMessage.warning(res.msg);
        }
        powerBatchStore.startBatch(
          {
            batchId: String(batch.batchId),
            total: Number(batch.total) || targetRows.length,
            deviceIds: Array.isArray(batch.deviceIds)
              ? batch.deviceIds.map(String)
              : targetRows.map((row) => String(row.deviceId)),
          },
          { rows: targetRows },
        );
        return;
      }
      if (res?.code === 601) {
        ElMessage.error(res?.msg || $t('common.operationFailed'));
        await syncAfterDeviceOp();
        return;
      }

      if (toastAfterBatchDeviceUpdate(res)) {
        // 先拉最新列表（其它字段以服务端为准），再用本次操作结果覆盖开关机状态，
        // 避免服务端 runtime 延迟生效时把卡片刷回旧状态
        await syncAfterDeviceOp();
        updateSlotsRunStatus(operation, res, deviceIds);
        applyDeviceStatusAfterPowerOp(
          scrcpyStore.checkDeviceList,
          operation,
          res,
          { deviceIds },
        );
        if (scrcpyStore.scrcpyRows.length > 0) {
          applyDeviceStatusAfterPowerOp(
            scrcpyStore.scrcpyRows,
            operation,
            res,
            { deviceIds },
          );
        }
        // 开机/重启成功后重连右侧投屏（与刷新类操作一致）
        if (operation === 'POWER_ON' || operation === 'RESTART') {
          await detailScrcpyRefresh?.();
        }
      } else {
        // 部分成功：拿不到逐台结果，以服务端列表为准
        await syncAfterDeviceOp();
        if (operation === 'POWER_ON' || operation === 'RESTART') {
          await detailScrcpyRefresh?.();
        }
      }
    } finally {
      if (!quietCards) {
        operatingDeviceKeys.value = new Set();
      }
    }
  }

  function handleGridBlankClick() {
    clearSelection();
  }

  /** 账号概览 / 信息提醒：跟筛选社媒平台即时联动（无需点搜索） */
  const accountOverviewAppId = computed(() =>
    displayMode.value === MATRIX_DISPLAY_MODE.ACCOUNT ||
    displayMode.value === MATRIX_DISPLAY_MODE.NOTIFICATION
      ? filters.appId || undefined
      : undefined,
  );

  /**
   * 信息提醒等：仅在智能折叠开启后，隐藏未命中固化社媒平台的设备；
   * 仅选平台、未点智能折叠时仍全部展示。
   * 手动 ▸ 展开的芯片行展示该芯片全部设备（否则 0 匹配行展开后为空）。
   */
  function isDeviceShownInGrid(device: DeviceSlot) {
    if (!smartCollapse.value || smartCollapsePlatformId.value === '') {
      return true;
    }
    if (manualExpandedChips.value.has(device.chipId)) {
      return true;
    }
    return matchPlatform(device, smartCollapsePlatformId.value);
  }

  watch(
    () => dictStore.getDictOptions('DISPLAY_MODE'),
    () => {
      if (!displayMode.value) {
        displayMode.value = resolveDefaultDisplayMode();
      } else if (displayMode.value === MATRIX_DISPLAY_MODE.DEVICE_INFO) {
        displayMode.value = resolveDefaultDisplayMode();
      }
    },
    { immediate: true },
  );

  watch(displayMode, (mode, prev) => {
    // 切换显示模式时解除智能折叠，避免「换模式仍保持折叠」
    if (prev !== undefined && mode !== prev) {
      smartCollapse.value = false;
      smartCollapsePlatformId.value = '';
      manualExpandedChips.value = new Set();
    }
    if (mode) void fetchMatrixPage();
    syncProxySpeedWebSocket(mode);
    syncNotifyAlert(mode);
  }, { immediate: true });

  onBeforeUnmount(() => {
    proxySpeedWs.disconnect();
    proxySpeedByDeviceId.clear();
    notifyAlert.stop();
  });

  function applyProxySpeedToDevice(
    device: DeviceSlot,
    payload: { region?: string; speed?: string },
  ): DeviceSlot {
    return {
      ...device,
      network: {
        ...device.network,
        region: payload.region ?? device.network?.region,
        speed: payload.speed ?? device.network?.speed,
      },
    };
  }

  function applyProxySpeedCacheToChips() {
    if (!proxySpeedByDeviceId.size) return;
    let changed = false;
    const nextChips = chips.value.map((chip) => {
      let chipChanged = false;
      const slots = chip.slots.map((slot) => {
        if (!slot.id) return slot;
        const cached = proxySpeedByDeviceId.get(`${slot.id}`);
        if (!cached) return slot;
        chipChanged = true;
        changed = true;
        return applyProxySpeedToDevice(slot, cached);
      });
      return chipChanged ? { ...chip, slots } : chip;
    });
    if (changed) chips.value = nextChips;
  }

  function handleProxySpeedMessage(msg: ProxySpeedMessage) {
    const deviceId = `${msg.deviceId}`;
    const next = { region: msg.region, speed: msg.speed };
    proxySpeedByDeviceId.set(deviceId, next);

    let changed = false;
    const nextChips = chips.value.map((chip) => {
      let chipChanged = false;
      const slots = chip.slots.map((slot) => {
        if (`${slot.id}` !== deviceId) return slot;
        chipChanged = true;
        changed = true;
        return applyProxySpeedToDevice(slot, next);
      });
      return chipChanged ? { ...chip, slots } : chip;
    });
    if (changed) chips.value = nextChips;
  }

  function syncProxySpeedWebSocket(mode: DisplayMode) {
    if (mode === MATRIX_DISPLAY_MODE.NETWORK) {
      proxySpeedWs.connect(handleProxySpeedMessage);
      return;
    }
    proxySpeedWs.disconnect();
    proxySpeedByDeviceId.clear();
  }

  function collectVisiblePlatformDeviceIds(): string[] {
    const ids: string[] = [];
    for (const chip of chips.value) {
      for (const slot of chip.slots) {
        const id = `${slot.id ?? ''}`.trim();
        if (id) ids.push(id);
      }
    }
    return ids;
  }

  function isNotifyAlertMode(mode: DisplayMode) {
    const name = `${mode ?? ''}`.trim().toUpperCase();
    return (
      name === MATRIX_DISPLAY_MODE.NOTIFICATION ||
      name === 'INFO_REMINDER' ||
      name === 'REMINDER'
    );
  }

  function resolveNotifyAlertAppId(): string {
    return `${filters.appId ?? ''}`.trim();
  }

  function syncNotifyAlert(mode: DisplayMode) {
    if (!isNotifyAlertMode(mode)) {
      notifyAlert.stop();
      return;
    }
    const appId = resolveNotifyAlertAppId();
    // appId（社媒平台）必传，未选则不建连
    if (!appId) {
      notifyAlert.stop();
      return;
    }
    notifyAlert.start(collectVisiblePlatformDeviceIds(), appId);
  }

  // 对齐 NotificationCenter：有 token 且处于信息提醒时保证建连
  const accessStore = useAccessStore();
  watch(
    () => accessStore.accessToken,
    (token) => {
      if (!token) {
        notifyAlert.stop();
        return;
      }
      syncNotifyAlert(displayMode.value);
    },
  );

  // 切换社媒平台时重发 sub（appId 必传）
  watch(
    () => filters.appId,
    () => {
      if (!isNotifyAlertMode(displayMode.value)) return;
      syncNotifyAlert(displayMode.value);
    },
  );

  // chips 刷新频繁，防抖避免连发多条相同/近似 sub
  let notifySubTimer: ReturnType<typeof setTimeout> | null = null;
  watch(chips, () => {
    if (!isNotifyAlertMode(displayMode.value)) return;
    const appId = resolveNotifyAlertAppId();
    if (!appId) return;
    if (notifySubTimer) clearTimeout(notifySubTimer);
    notifySubTimer = setTimeout(() => {
      notifySubTimer = null;
      notifyAlert.updateSubscription(collectVisiblePlatformDeviceIds(), appId);
    }, 300);
  });

  function deviceNotifyMatchOpts(device: DeviceSlot) {
    return {
      deviceId: `${device.id ?? ''}`,
      deviceIp: `${device.deviceIp ?? ''}`,
    };
  }

  /** 卡片角标：仅未读 */
  function getDeviceNotifyApps(device: DeviceSlot): NotifyAlertRow[] {
    return notifyAlert.getUnreadAppsForDevice(deviceNotifyMatchOpts(device));
  }

  /** 右侧铃铛列表：含已读（兼容旧调用） */
  function getDeviceNotifyAppList(device: DeviceSlot): NotifyAlertRow[] {
    return notifyAlert.getAppsForDevice(deviceNotifyMatchOpts(device));
  }

  /** 右侧铃铛明细：messages 帧整表 + alert 插队 */
  function getDeviceNotifyMessages(
    device: DeviceSlot,
  ): NotifyAlertMessageView[] {
    // 触达 messageList 依赖，保证面板 computed 能刷新
    void notifyAlert.messageList.value.length;
    return notifyAlert.getMessagesForDevice(deviceNotifyMatchOpts(device));
  }

  function getDeviceNotifyUnreadCount(device: DeviceSlot): number {
    void notifyAlert.messageList.value.length;
    const fromMessages =
      notifyAlert.getMessageUnreadCountForDevice(deviceNotifyMatchOpts(device));
    if (fromMessages > 0) return fromMessages;
    // messages 尚未到达时回退角标统计
    return getDeviceNotifyApps(device).reduce(
      (sum, a) => sum + (Number(a.unreadCount) || 0),
      0,
    );
  }

  /** 点卡片角标：只选中 + 预览，不自动消除（已读在右侧铃铛里操作） */
  function handleNotifyBadgeClick(device: DeviceSlot, row: NotifyAlertRow) {
    selectDevice(device);
    notifyAlert.setActivePreview(row);
  }

  function markNotifyMessageRead(msg: NotifyAlertMessageView) {
    return notifyAlert.markMessageRead(msg);
  }

  async function markNotifyAppRead(row: NotifyAlertRow) {
    const ok = await notifyAlert.markAppRead(row);
    if (!ok) {
      ElMessage.warning(
        notifyAlert.lastError.value || $t('matrixView.message.notifyAckFailed'),
      );
    }
    return ok;
  }

  async function markNotifyDeviceRead(device: DeviceSlot) {
    const opts = {
      ...deviceNotifyMatchOpts(device),
      deviceKey: `${device.id ?? ''}`.trim(),
      ingestDeviceId: null as string | null,
    };
    const apps = getDeviceNotifyAppList(device);
    const seed = apps.find((a) => a.unreadCount > 0) ?? apps[0];
    if (seed) {
      opts.deviceKey = seed.deviceKey;
      opts.ingestDeviceId = seed.ingestDeviceId ?? null;
    }
    if (!opts.deviceKey && !opts.deviceId) return true;
    const ok = await notifyAlert.markDeviceNotifyRead(opts);
    if (!ok) {
      ElMessage.warning(
        notifyAlert.lastError.value || $t('matrixView.message.notifyAckFailed'),
      );
    }
    return ok;
  }

  async function clearNotifyDevice(device: DeviceSlot) {
    const apps = getDeviceNotifyAppList(device);
    const seed = apps[0];
    const opts = {
      deviceKey: seed?.deviceKey || `${device.id ?? ''}`.trim(),
      deviceId: `${device.id ?? ''}`,
      ingestDeviceId: seed?.ingestDeviceId ?? null,
      deviceIp: `${device.deviceIp ?? ''}`,
    };
    if (!opts.deviceKey && !opts.deviceId) {
      notifyAlert.markDeviceMessagesRead(deviceNotifyMatchOpts(device));
      return true;
    }
    const ok = await notifyAlert.clearDevice(opts);
    if (!ok) {
      ElMessage.warning(
        notifyAlert.lastError.value || $t('matrixView.message.notifyAckFailed'),
      );
    }
    return ok;
  }

  void fetchMatrixStats();
  void fetchMatrixProjects();
  void fetchViewPreset();

  /** 与投屏矩阵右侧应用列表同一接口 */
  async function loadPlatformOptions() {
    try {
      const res: any = await getApplicationManagementPageApi({
        applicationStatus: 0,
        current: 1,
        size: 10000,
      });
      platformOptions.value = res?.data?.records ?? [];
    } catch {
      platformOptions.value = [];
    }
  }

  async function searchTagOptions(tagName = '') {
    tagOptionsLoading.value = true;
    try {
      const res: any = await getAccountTagListApi(
        tagName ? { tagName } : {},
      );
      tagOptions.value = res.data;
    } catch {
      tagOptions.value = [];
    } finally {
      tagOptionsLoading.value = false;
    }
  }

  async function searchNetworkRegionOptions(keyword = '') {
    networkRegionOptionsLoading.value = true;
    try {
      const res: any = await getWorkstationMatrixNetworksApi(
        keyword ? { keyword } : {},
      );
      const seen = new Set<string>();
      networkRegionOptions.value = (res.data ?? []).filter(
        (item: MatrixNetworkOption) => {
          if (seen.has(item.region)) return false;
          seen.add(item.region);
          return true;
        },
      );
    } catch {
      networkRegionOptions.value = [];
    } finally {
      networkRegionOptionsLoading.value = false;
    }
  }

  async function loadSuiteOptions() {
    try {
      const res: any = await getSuitePageApi({ current: 1, size: 10000 });
      suiteOptions.value = res.data.records;
    } catch {
      suiteOptions.value = [];
    }
  }

  function mapChipTreeToCascader(
    list: MatrixChipTreeItem[],
  ): MatrixChipCascaderOption[] {
    return list.map((item) => ({
      value: item.chip,
      label: item.chipName,
      children: item.nodes?.map((n) => ({
        value: n.nodeId,
        label: n.nodeIp,
      })),
    }));
  }

  /** 芯片树：页面打开一次拉取并缓存为级联下拉 */
  async function loadChipTreeOptions() {
    chipTreeLoading.value = true;
    try {
      const res: any = await getWorkstationMatrixChipTreeApi();
      chipTreeOptions.value = mapChipTreeToCascader(res.data);
    } catch {
      chipTreeOptions.value = [];
    } finally {
      chipTreeLoading.value = false;
    }
  }

  void loadPlatformOptions();
  void searchTagOptions();
  void searchNetworkRegionOptions();
  void loadSuiteOptions();
  void loadChipTreeOptions();

  syncProjectsToDevices();

  return {
    chips,
    projects,
    filters,
    filterPresets,
    activeFilterPresetId,
    platformOptions,
    tagOptions,
    networkRegionOptions,
    tagOptionsLoading,
    networkRegionOptionsLoading,
    searchTagOptions,
    searchNetworkRegionOptions,
    suiteOptions,
    chipTreeOptions,
    chipTreeLoading,
    chipCascaderProps,
    matrixLoading,
    matrixLoadingMore,
    matrixHasMore,
    globalStats,
    statsLoading,
    statsLoaded,
    displayMode,
    accountOverviewAppId,
    isDeviceShownInGrid,
    smartCollapse,
    cardsPerRow,
    filterExpanded,
    toggleChipSelect,
    isChipSelected,
    selectedDeviceIds,
    activeProjectIds,
    primaryActiveProjectId,
    selectedDevice,
    deviceDetail,
    deviceSelector,
    selectedDevices,
    activeSelectedDevices,
    projectDeviceSelectionActive,
    projectFocusRequest,
    showDetailPanel,
    showProjectPanel,
    projectEditMode,
    editingProject,
    creatingParentId,
    creatingParentName,
    projectDetail,
    projectPanelName,
    showAssignedUserFilter,
    nextStepRequest,
    requestNextStep,
    clearNextStepRequest,
    scrcpyFloats,
    openScrcpyFloat,
    closeScrcpyFloat,
    moveScrcpyFloat,
    clearScrcpyFloats,
    filterSummary,
    filterSummaryLoaded,
    ungroupedCount,
    chipRows,
    hasSelection,
    boxSelectMode,
    isDeviceFiltered,
    isDeviceSelected,
    isDeviceInActiveProject,
    isDeviceInEditingProject,
    resetFilters,
    applySearch,
    keepView,
    removeViewPreset,
    hasActiveFilters,
    applyFilterPreset,
    toggleChipCollapse,
    applySmartCollapse,
    selectDevice,
    applyMarqueeSelection,
    clearSelection,
    selectAllFiltered,
    invertSelection,
    smartSelect,
    smartSupplementTo,
    isBatchSlotDimmed,
    deselectDeviceById,
    toggleBatchSlotDim,
    toggleProject,
    selectProjectDevices,
    selectUngrouped,
    isProjectActive,
    openProjectPanel,
    closeProjectPanel,
    toggleDeviceInProject,
    saveProject,
    removeSelectedDevicesFromProject,
    saveProjectGroupingFromSelection,
    deleteProject,
    findProjectById,
    fetchMatrixProjects,
    refreshData,
    loadMoreMatrixPage,
    runDeviceOp,
    applyPowerBatchSnapshot,
    refreshAfterPowerBatch,
    applyScrcpyPowerStatus,
    isDeviceOperating,
    registerDetailScrcpyRefresh,
    handleGridBlankClick,
    deviceKey,
    notifyAlertPreview: notifyAlert.activePreview,
    clearNotifyAlertPreview: notifyAlert.clearActivePreview,
    getDeviceNotifyApps,
    getDeviceNotifyAppList,
    getDeviceNotifyMessages,
    getDeviceNotifyUnreadCount,
    handleNotifyBadgeClick,
    markNotifyMessageRead,
    markNotifyAppRead,
    markNotifyDeviceRead,
    clearNotifyDevice,
  };
}

export type MatrixViewContext = ReturnType<typeof useMatrixView>;
