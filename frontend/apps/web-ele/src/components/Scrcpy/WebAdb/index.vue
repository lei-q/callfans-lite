<script lang="ts" setup>
import type { ChannelDataType } from '@vmaos/webrtc-sdk';

import type { RawVmaosTicket } from '#/api/core/vmaos-ticket';
import type {
  AppShortcutRow,
  DeviceRow,
  DictOption,
} from '#/components/Scrcpy/WebAdb/constants';
import AppIcon from '#/components/AppIcon/index.vue';
import type { VmaosConnectionState } from '#/components/Vmaos/types';

// ============================================================
// 1. Imports
// ============================================================
import {
  computed,
  inject,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue';

import { $t } from '@vben/locales';

import { Close, RefreshRight } from '#/components/AppIcon/element-plus';
import { AndroidKeyCode, AndroidKeyEventAction } from '@yume-chan/scrcpy';
import { ElMessage } from 'element-plus';

import { getAccountSecApi } from '#/api/core/account';
import {
  postDeviceCloudPhoneScriptApi,
  postDeviceCloudScreenshotAlbumApi,
} from '#/api/core/cloud';
import {
  getDeviceAppListApi,
  getDeviceDetailApi,
  modifyDeviceAliasApi,
} from '#/api/core/device';
import GroupFollowerPreview from '#/components/GroupFollower/Preview.vue';
import DeviceInfoTooltipContent from '#/components/Scrcpy/WebAdb/components/DeviceInfoTooltipContent.vue';
import DropdownMoreMenu from '#/components/Scrcpy/WebAdb/components/DropdownMoreMenu.vue';
import GroupRoleIcon from '#/components/Scrcpy/WebAdb/components/GroupRoleIcon.vue';
import HoverHeader from '#/components/Scrcpy/WebAdb/components/HoverHeader.vue';
import {
  ADB_KEY_MAP,
  CUSTOM_MODAL_MAP,
  DEVICE_PAGE_REFRESH_OPS,
  deviceAliasLabel,
  HEADER_TOOLTIP_COLUMN_BASE,
  OPERATION_ALIAS_MAP,
  PROMOTION_HIDDEN_TOOLTIP_PROPS,
} from '#/components/Scrcpy/WebAdb/constants';
import DeviceOperateButton from '#/components/Scrcpy/WebAdb/FooterBtn/index.vue';
import {
  buildCameraQrPageUrl,
  calcContainerHeight,
  calcTallRatio,
  formatAppListItem,
  getDefaultModalPosition,
  getExistingModalPosition,
  isCameraQrDevice,
  mergeDeviceDetail,
  patchProjectionAliasLocally,
  resolveDimensionSwap,
  resolveViewerKind,
  syncDetailToDeviceRow,
  validateAlias,
} from '#/components/Scrcpy/WebAdb/utils';
import { computeNextPosition } from '#/components/Scrcpy/WebAdb/utils/position';
import Vmaos from '#/components/Vmaos/index.vue';
import WebAdb from '#/components/WebAdb/index.vue';
import { useScrcpyDeviceStatus } from '#/composables/useScrcpyDeviceStatus';
import { createDragDialogDirective } from '#/directives/drag-dialog';
import {
  useAiboxPowerBatchStore,
  useDictStore,
  useMatrixScrcpyFloatStore,
  useProjectionMatrixStore,
} from '#/store';
import { useAccountPromotionScrcpyStore } from '#/store/modules/AccountPromotionScrcpy';
import { useDispatchTaskScrcpyStore } from '#/store/modules/dispatchTaskScrcpy';
import { useScrcpyStore } from '#/store/scrcpy';
import {
  batchRunCloudAction,
  CLOUD_CLEAR_TASKS_SCRIPT,
  DEFAULT_GO_URL,
  resolveCloudDeviceId,
} from '#/utils/cloud-script';
import { invalidatePowerStatusCache } from '#/utils/device-power-status';
import { dictItemKey, dictItemLabel } from '#/utils/dict-helpers';
import { resolveProjectionDictMenuLabel } from '#/utils/projection-dict-menu-labels';
import {
  downloadScreenshotBundle,
  sanitizeFileName,
} from '#/utils/scrcpy-screenshot';

// ============================================================
// 2. Types
// ============================================================

// ============================================================
// 3. Props
// ============================================================
const props = withDefaults(
  defineProps<{
    /** ADB 设备操作 → 群控：结构化参数随 buffer 一起带出，便于转成云机输入 */
    // eslint-disable-next-line vue/require-default-prop
    adbGroupForward?: (action: {
      buffer?: ArrayBuffer;
      deviceIp?: string;
      params?: Record<string, unknown>;
      type?: number | string;
    }) => void;
    /** 网络检测等场景：投屏连上后自动打开 ip138（与旧项目 autoGoUrl 一致） */
    autoGoUrl?: boolean;
    batchScrcpyRefresh?: (params?: Record<string, any>, res?: unknown) => void;
    device: DeviceRow;
    /** 嵌入大屏场景下，modal 弹窗（APK/分辨率/定位）使用独立字段，与 LegacyPromotion 抽屉隔离 */
    embeddedModalMode?: boolean;
    /**
     * 群控开关：默认 false（关闭）。
     * 仅当多个大屏同时打开（scrcpyRows.length > 1）时生效——
     * 关闭时操作只作用于当前设备，不向其它已勾选 / 已打开的大屏转发控制 buffer，
     * 避免多个大屏之间的 N×N 交叉群控。置 true 后多屏下仍保留群控转发。
     */
    enableGroupControl?: boolean;
    /**
     * 外部（批量工具栏等）触发的开机/重启过渡态：置为 POWER_ON / RESTART 时
     * 卡片直接展示「开机中/重启中」，与内部 HoverHeader 触发保持一致。
     */
    externalPowerTransition?: '' | 'POWER_ON' | 'RESTART';
    /**
     * 过滤「更多」下拉菜单项：仅展示指定 name 的选项（基于 dictItemKey 大写匹配）。
     * 不传或空数组则展示全部。例如：['SCREENSHOT_TO_ALBUM', 'SCREENSHOT_TO_COMPUTER']
     */
    filterOptions?: string[];
    /** 投屏矩阵云机群控：主控透传票据/输入，从控只读预览 */
    // eslint-disable-next-line vue/require-default-prop
    group?: {
      forward?: (type: ChannelDataType, data: unknown) => void;
      manualTicket?: RawVmaosTicket;
      /** 主控上报连接状态，群控会话据此判断是否就绪 */
      onMainStateChange?: (state: VmaosConnectionState) => void;
      onRenewPreview?: () => void;
      onSwitchPrimary?: () => void;
      previewUrl?: string;
      role: 'follower' | 'primary';
      state?: 'failure' | 'pending' | 'ready';
      /** 主控切换进行中：禁用切换入口，避免重复取票 */
      switching?: boolean;
    };
    /** 调度中心场景：使用 dispatchTaskScrcpyStore 替代 promotionStore */
    isDispatchCenter?: boolean;
    isHeaderBtn?: boolean;
    /** KeepAlive 切 Tab 时保持云机连接（投屏矩阵传 true），默认切走即释放 */
    keepAliveSession?: boolean;
    /**
     * 矩阵总览浮窗场景：大屏行 / 勾选列表 / 弹窗开关使用独立的 matrixScrcpyFloatStore，
     * 与投屏矩阵（ProjectionMatrix）完全隔离，避免互相清空状态。
     */
    matrixFloatMode?: boolean;
    /** 同时展示的最大大屏数量，默认 1（替换），投屏矩阵页配置 3（追加） */
    maxLargeScreens?: number;
    realTimeScrcpy?: boolean;
    /** 投屏矩阵传入：勾选 + 大屏行 → deviceIds；日程侧不传 */
    resolveDeviceIdsForUpdate?: () => unknown[];
    showAppList?: boolean;
    showCheckbox?: boolean;
    showDropdownTab?: boolean;
    showFileManager?: boolean;
    showHD?: boolean;
    showLiveManage?: boolean;
    showOperatingPlaceholder?: boolean;
    showOperationTab?: boolean;
    showRefreshCode?: boolean;
    showStatusDot?: boolean;
    /** Teleport 目标选择器，默认 body；Account 页传入父容器实现层叠隔离 */
    teleportTo?: string;
    widthLarge?: number | string;
    widthSmall?: number | string;
  }>(),
  {
    autoGoUrl: false,
    embeddedModalMode: false,
    externalPowerTransition: '',
    isHeaderBtn: false,
    isDispatchCenter: false,
    keepAliveSession: false,
    matrixFloatMode: false,
    enableGroupControl: false,
    maxLargeScreens: 1,
    realTimeScrcpy: true,
    showCheckbox: true,
    showDropdownTab: true,
    showAppList: true,
    showFileManager: true,
    showHD: true,
    showLiveManage: true,
    showOperatingPlaceholder: true,
    showOperationTab: false,
    showRefreshCode: false,
    showStatusDot: false,
    teleportTo: 'body',
    widthLarge: 360,
    widthSmall: 190,
  },
);

// ============================================================
// 4. Stores & Inject
// ============================================================
const promotionStore = useAccountPromotionScrcpyStore();
const dispatchTaskScrcpyStore = useDispatchTaskScrcpyStore();
const projectionMatrixStore = useProjectionMatrixStore();
const powerBatchStore = useAiboxPowerBatchStore();
const matrixScrcpyFloatStore = useMatrixScrcpyFloatStore();
const dictStore = useDictStore();
const scrcpyStore = useScrcpyStore();

const updateDetailStatus = inject<
  ((params: Record<string, any>, res: unknown) => void) | undefined
>('updateDetailStatus', undefined);

/**
 * 群控批量下发入口（由投屏矩阵 ScrcpyList 提供）。
 * 返回 true 表示已按勾选设备批量处理（云机一次 script、真机逐个），
 * 返回 false / null 表示未勾选多台，继续走单设备逻辑。
 */
const groupSetScroptHandler = inject<
  ((name: string, params?: Record<string, any>) => Promise<boolean>) | null
>('groupSetScroptHandler', null);

/**
 * 悬浮菜单 / 底部按钮里的「即时操作」群控白名单。
 *
 * 只有这些操作在云机（script 接口）与真机（本地 ADB）两侧都有可靠的批量实现，
 * 勾选多台时才按整套设备下发；开关机、刷新、旋转、导航键等依赖单设备上下文的动作
 * 不在此列，仍按单设备处理。
 */
const GROUP_FORWARDABLE_OPS = new Set([
  'CLEAR_TASKS',
  'GO_URL',
  'RESTORE_RESOLUTION',
  'SETUP',
  'VOLUME_DOWN',
  'VOLUME_UP',
]);

/**
 * 「设备旋转」（纯 CSS 旋转画面）的群控入口（由投屏矩阵 ScrcpyList 提供）。
 * 返回 true 表示已按勾选设备统一旋转，false / null 表示未勾选多台。
 */
const groupRotateScreenHandler = inject<(() => boolean) | null>(
  'groupRotateScreenHandler',
  null,
);

// ============================================================
// 5. Composables & Directives
// ============================================================
const isProjectionMatrixScrcpy = computed(
  () => !!props.resolveDeviceIdsForUpdate,
);

/**
 * 根据场景返回当前活跃的 scrcpy 状态 store
 * 优先级：isDispatchCenter → dispatchTaskScrcpyStore
 *         matrixFloatMode → matrixScrcpyFloatStore（矩阵总览浮窗，与投屏矩阵隔离）
 *         resolveDeviceIdsForUpdate → projectionMatrixStore
 *         默认 → promotionStore
 */
function activeScrcpyStateStore() {
  if (props.isDispatchCenter) return dispatchTaskScrcpyStore;
  if (props.matrixFloatMode) return matrixScrcpyFloatStore;
  if (props.resolveDeviceIdsForUpdate) return projectionMatrixStore;
  return promotionStore;
}

// 设备实际宽高比（null = 未收到子组件上报，使用 1.77 近似值兜底）
const deviceAspectRatio = ref<null | number>(null);

/** 设备高宽比中较大的值（始终 ≥ 1），用于计算容器纵向尺寸 */
const deviceTallRatio = computed(() => calcTallRatio(deviceAspectRatio.value));

const widthSmallHeight = computed(() =>
  calcContainerHeight(props.widthSmall, deviceTallRatio.value),
);

const widthLargeHeight = computed(() =>
  calcContainerHeight(props.widthLarge, deviceTallRatio.value),
);

/** 小屏额头高度：.header 固定高度（padding 8 + 内容 28 + padding 8 = 44，与 CSS min-height 一致） */
const smallCardHeaderHeight = 32;
/** 屏幕开孔上下留白合计：.relative 上下各 4px padding（大小屏同一口径，见 css 里的 .relative） */
const smallScreenPad = 8;
/** 小屏 hover 操作条占位高度：.small-hover-wrap--enabled 的 padding-top（仅 isHeaderBtn 时占位） */
const smallHoverHeaderHeight = 62;
/** 小屏机身在容器内的起始位置：hover 操作条为绝对定位，仅 padding-top 占位 30px */
const smallHoverOffset = 30;

/**
 * 小屏卡片「画面之外」的固定高度 = hover 操作条（可选）+ 额头 + 开孔上下留白。
 * 下巴控制条只在大屏渲染，小屏不留它的高度；改版前旧实现固定留「47 + 25」，
 * 既和真实渲染高度对不上（额头实际 44、小屏没有下巴），也没算开孔那圈留白，
 * 结果卡片比手机高出一截 / 反过来装不下机身，投屏列表只有一台设备时就会被挤出滚动条。
 */
const widthSmallChromeHeight = computed(
  () =>
    smallCardHeaderHeight +
    smallScreenPad +
    (props.isHeaderBtn ? smallHoverHeaderHeight : 0),
);

/** 设备真实横屏方向：由 deviceAspectRatio（width/height）决定，>= 1 表示设备横屏（宽 > 高） */
const deviceIsLandscape = computed(() => (deviceAspectRatio.value ?? 0) >= 1);

const vDragDialog = createDragDialogDirective(
  activeScrcpyStateStore(),
  () => largeScreenIndex.value,
);

/**
 * 投屏矩阵 / 矩阵总览浮窗共用「矩阵式」状态结构，浮窗走独立 store。
 * 注意：checkDeviceList 由浮窗层原地 splice 维护，保持数组引用不变。
 */
const matrixStateStore = props.matrixFloatMode
  ? matrixScrcpyFloatStore
  : projectionMatrixStore;

const {
  patchDeviceUpdate,
  updateProjectionCheckedStatus,
  updatePromotionDeviceStatus,
} = useScrcpyDeviceStatus({
  device: computed(() => props.device),
  isProjectionMatrix: isProjectionMatrixScrcpy,
  projectionMatrixStore: {
    scrcpyRows: matrixStateStore.scrcpyRows,
    largeDeviceIds: matrixStateStore.largeDeviceIds,
    checkDeviceList: matrixStateStore.checkDeviceList,
    treeDeviceList: matrixStateStore.treeDeviceList,
    toggleMode: matrixStateStore.toggleMode,
  },
  promotionStore: {
    scrcpyRows: promotionStore.scrcpyRows,
    largeDeviceIds: promotionStore.largeDeviceIds,
    checkDeviceList: promotionStore.checkDeviceList,
    resolveCheckedDeviceIds:
      promotionStore.resolveCheckedDeviceIds.bind(promotionStore),
  },
  resolveDeviceIdsForUpdate: props.resolveDeviceIdsForUpdate,
  updateDetailStatus,
});

// ============================================================
// 6. Reactive State
// ============================================================
const webAdbRef = ref<any>(null);
/** 云机播放器实例（真机通道下为空） */
const vmaosRef = ref<InstanceType<typeof Vmaos> | null>(null);
/** 群控从控预览实例（仅从控卡片有值） */
const followerRef = ref<InstanceType<typeof GroupFollowerPreview> | null>(null);
const modalRef = ref<HTMLElement | null>(null);
const webAdbDevice = ref<DeviceRow>({});
const webAdbKey = ref(0);
/**
 * 播放器通道：deviceType === 'CLOUD' → vmaos，其余（含未设置/未知）→ adb。
 * 列表行与详情合并后再判定，避免早期 webAdbDevice 尚为空时误判。
 */
const viewerKind = computed(() =>
  resolveViewerKind({
    ...props.device?._slot,
    ...props.device,
    ...webAdbDevice.value,
  }),
);
const isVmaosDevice = computed(() => viewerKind.value === 'vmaos');
/**
 * 云机接口需要的平台设备编号（mobile_device.id）。
 * `deviceId` 优先：账号/日程行里的 `id` 是账号 id，不能拿去调云机接口。
 */
const cloudPlatformDeviceId = computed(
  () =>
    resolveCloudDeviceId(webAdbDevice.value) ||
    resolveCloudDeviceId(props.device),
);
/** autoGoUrl：同一台云机只触发一次网络检查，避免重连时反复打开浏览器 */
const vmaosAutoGoUrlDone = ref('');
/** 云机群控从控：只渲染截图预览，不建立任何设备连接 */
const isGroupFollower = computed(() => props.group?.role === 'follower');
/** 云机群控主控：使用群控票据并转发输入 */
const isGroupPrimary = computed(
  () => props.group?.role === 'primary' && !!props.group.manualTicket,
);
/**
 * 云机一期强制展示底部控制条：返回/主页/任务是其基础交互，
 * 不能依赖调用方是否传了 showOperationTab。
 */
const effectiveShowOperationTab = computed(
  () => props.showOperationTab || isVmaosDevice.value,
);
/**
 * 开机/重启过渡态：接口为同步处理，响应耗时较长。
 * 点击瞬间先展示「开机中/重启中」，不等待接口返回；最终状态仍以接口结果为准。
 * 关机不做过渡（保持原有逻辑）。
 */
const powerTransition = ref<'' | 'POWER_ON' | 'RESTART'>('');
/**
 * 幽灵账户旁观态：设备已被正常账户占用，但本连接仍正常观看/操作。
 * 由内层 WebAdb 通过 spectating-change 上报，这里转成机身 .gy-drag-modal
 * 上的 occupy-state 类，点亮橙黄跑马灯（不遮挡画面、不改 affecting 交互）。
 */
const spectatingOccupied = ref(false);
/** 画面旋转角度：0 → 90 → 180 → 270 → 360 → ... 顺时针持续累加 */
const screenRotation = ref(0);
/** 画面旋转至 90°/270° 等奇数倍时交换容器宽高 */
const shouldSwapDimensions = computed(() => screenRotation.value % 180 !== 0);

/** 大屏容器有效方向：设备方向与用户旋转异或，仅一个为 true 时交换宽高 */
const largeEffectiveSwap = computed(() =>
  resolveDimensionSwap(deviceIsLandscape.value, shouldSwapDimensions.value),
);

/**
 * 屏幕开孔单侧预留：2px 露机身金属（对齐 AndroidPhone 中框区 mx-[2px]）+ 4px 机身留白（p-[4px]）。
 * 上下只有 4px 机身留白，由 .relative 的 padding 呈现，不参与画面尺寸计算（另见 smallScreenPad）。
 * 大小屏同一口径，保证「画面比机身窄一圈」在两个形态下一致。
 */
const SCREEN_SIDE = 6;

/** 大屏机身内容区宽度（= 额头/下巴宽度，随显示方向交换） */
const largeFrameWidth = computed(() =>
  largeEffectiveSwap.value ? widthLargeHeight.value : Number(props.widthLarge),
);

/**
 * 大屏屏幕（投屏画面）「显示方向」下的尺寸：
 * 宽度 = 机身内容区宽度 - 两侧预留 → 屏幕比额头/下巴窄，四周留出一圈黑色中框；
 * 高度按设备宽高比等比换算（画面比例不变，机身高度随屏幕高度收缩）。
 */
const largeScreenDisplaySize = computed(() => {
  const width = Math.max(1, largeFrameWidth.value - SCREEN_SIDE * 2);
  const height = largeEffectiveSwap.value
    ? width / deviceTallRatio.value
    : width * deviceTallRatio.value;
  return { height: Math.ceil(height), width: Math.ceil(width) };
});

/**
 * 大屏屏幕「未旋转」盒子尺寸（.scrcpy_box 用）：
 * 先按设备原生方向摆好（横屏设备长边在水平方向），再由 screenRotation 旋转成显示方向。
 */
const largeScreenBoxSize = computed(() => {
  const short = largeEffectiveSwap.value
    ? largeScreenDisplaySize.value.width / deviceTallRatio.value
    : largeScreenDisplaySize.value.width;
  const long = short * deviceTallRatio.value;
  return deviceIsLandscape.value
    ? { height: Math.ceil(short), width: Math.ceil(long) }
    : { height: Math.ceil(long), width: Math.ceil(short) };
});

/** 小屏机身有效方向：设备方向与用户旋转异或（与大屏同一套口径） */
const smallEffectiveSwap = computed(() =>
  resolveDimensionSwap(deviceIsLandscape.value, shouldSwapDimensions.value),
);

/** 小屏机身内容区宽度（= 额头宽度，随显示方向交换） */
const smallFrameWidth = computed(() =>
  smallEffectiveSwap.value ? widthSmallHeight.value : Number(props.widthSmall),
);

/**
 * 小屏投屏画面「显示方向」下的尺寸：与大屏同一套算法 ——
 * 宽度 = 机身内容区宽度 - 两侧预留（画面比额头/机身窄一圈，
 * 于是画面和机身 ring 之间始终隔着机身留白，不会因为小屏没有下巴就贴在一起）。
 */
const smallScreenDisplaySize = computed(() => {
  const width = Math.max(1, smallFrameWidth.value - SCREEN_SIDE * 2);
  const height = smallEffectiveSwap.value
    ? width / deviceTallRatio.value
    : width * deviceTallRatio.value;
  return { height: Math.ceil(height), width: Math.ceil(width) };
});

/** 小屏画面「未旋转」盒子尺寸（.scrcpy_box 用）：先按设备原生方向摆好，再由 screenRotation 转过去 */
const smallScreenBoxSize = computed(() => {
  const short = smallEffectiveSwap.value
    ? smallScreenDisplaySize.value.width / deviceTallRatio.value
    : smallScreenDisplaySize.value.width;
  const long = short * deviceTallRatio.value;
  return deviceIsLandscape.value
    ? { height: Math.ceil(short), width: Math.ceil(long) }
    : { height: Math.ceil(long), width: Math.ceil(short) };
});

/**
 * .relative 容器尺寸（大小屏通用）= 屏幕开孔尺寸，
 * 再靠 CSS 上下左右各 4px padding 向外扩出机身留白。
 */
const relativeContainerStyle = computed(() => {
  const size = isLarge.value
    ? largeScreenDisplaySize.value
    : smallScreenDisplaySize.value;
  return {
    height: `${size.height}px`,
    width: `${size.width}px`,
  };
});

/** Teleport 目标：优先用 closest 定位后转 ID 选择器，兜底保持原值 */
const teleportTarget = ref(props.teleportTo);

// 别名编辑
const isEditAliases = ref(false);
const deviceAliases = ref('');
const aliasSaving = ref(false);
const inputRef = ref<HTMLInputElement>();

// 设备详情 & 应用列表
/** 对齐 qrCodeMixins：详情缓存；仅用于合并投屏数据 */
const deviceDetailInfo = ref<DeviceRow>({});
const appList = ref<AppShortcutRow[]>([]);

// 二维码 & 清晰度
const qrCode = ref('');
const codeLoading = ref(false);
const isScrcpyHD = ref(false);

// ============================================================
// 7. Computed Properties
// ============================================================

// -- 屏幕状态 --
const activeScrcpyRows = computed(() => activeScrcpyStateStore().scrcpyRows);

/** deviceId 可能是 number 或 string，比较前统一转字符串 */
function sameDeviceId(a: unknown, b: unknown) {
  return a !== undefined && a !== null && b !== undefined && b !== null
    ? String(a) === String(b)
    : false;
}

const isLarge = computed(() => {
  const d = props.device;
  return !!(
    d &&
    activeScrcpyRows.value.some((r) => sameDeviceId(r.deviceId, d.deviceId))
  );
});

const largeScreenIndex = computed(() =>
  activeScrcpyRows.value.findIndex((r) =>
    sameDeviceId(r.deviceId, props.device?.deviceId),
  ),
);

/** 当前操作设备层级高于未操作设备，值较之前（3000/3001）大幅降低 */
const activeZIndex = computed(() => {
  if (!isLarge.value) return undefined;
  const store = activeScrcpyStateStore();
  return store.focusedDeviceId === props.device?.deviceId ? 302 : 301;
});

/** 当前大屏的初始位置（openLarge 时由 computeNextPosition 计算） */
const myPosition = ref<{ left: string; top: string }>(
  getDefaultModalPosition(),
);

const effectiveIsSmallControl = computed(() => {
  if (props.resolveDeviceIdsForUpdate) return matrixStateStore.isSmallControl;
  return promotionStore.isSmallControl;
});

const allowSmallControl = computed(() => {
  return !!effectiveIsSmallControl.value;
});

// -- 勾选 & IP --
const switchCheckInfo = computed<Record<string, any>>(() => {
  if (!props.resolveDeviceIdsForUpdate) {
    return { DEVICE_ID: true, IP: true };
  }
  return matrixStateStore.switchCheckInfo || {};
});

const showDeviceIp = computed(() => switchCheckInfo.value?.IP !== false);

const checkedIps = computed<string[]>(() => {
  const list = activeScrcpyStateStore().checkDeviceList;
  const largeIds = new Set(
    activeScrcpyRows.value.map((r) => r.deviceId).filter(Boolean),
  );
  return (list || [])
    .filter(
      (el: any) =>
        el?.check || (el?.deviceId != null && largeIds.has(el.deviceId)),
    )
    .map((el: any) => el?.deviceIp)
    .filter(
      (ip: unknown): ip is string => typeof ip === 'string' && ip.length > 0,
    );
});

// -- 头部提示 --
/** 列表行 + 详情合并，用于头部信息悬浮提示 */
const mergedDeviceForTooltip = computed(() => ({
  ...props.device,
  ...webAdbDevice.value,
  ...deviceDetailInfo.value,
}));

/**
 * 额头昵称位展示的是否为「真昵称」(deviceAliases)：
 * 是 → 加粗（与 IP 同级）；否（回退展示 deviceIdx 编号）→ 保持次级样式
 */
const headerAliasIsNickname = computed(() => {
  const alias = mergedDeviceForTooltip.value?.deviceAliases;
  return !!alias && alias !== '-';
});

const headerTooltipColumns = computed(() => {
  return [...HEADER_TOOLTIP_COLUMN_BASE];
});

const deviceInfoTooltipRows = computed(() => {
  const m = mergedDeviceForTooltip.value;
  let columns = props.resolveDeviceIdsForUpdate
    ? headerTooltipColumns.value
    : headerTooltipColumns.value.filter(
        (col) => !PROMOTION_HIDDEN_TOOLTIP_PROPS.has(col.prop),
      );
  // 云机不通过 ADB 连接，没有 deviceIp，避免悬浮提示里出现空 IP 行
  if (isVmaosDevice.value) {
    columns = columns.filter((col) => col.prop !== 'deviceIp');
  }
  return columns.map((col) => {
    // 芯片序号：芯片名称-序号（与额头编号位展示规则一致）
    if (col.prop === 'chipIndex') {
      return {
        label: $t(col.labelKey),
        value: m.chipName && m.conIdx ? `${m.chipName}-${m.conIdx}` : '-',
      };
    }
    return {
      label: $t(col.labelKey),
      value:
        col.prop === 'deviceAliases' && isEditAliases.value
          ? deviceAliases.value
          : m[col.prop],
    };
  });
});

/** 小圆点：仅接口 riskColor / riskTip */
const statusDotVisible = computed(
  () => props.showStatusDot && !!props.device?.riskColor,
);

// -- 占位层展示（过渡态优先） --
const displayDeviceStatus = computed(
  () => webAdbDevice.value.deviceStatus || props.device?.deviceStatus,
);

/** 内部（HoverHeader / 卡内操作）与外部（批量工具栏）过渡态合并，二者任一即生效 */
const activePowerTransition = computed(() => {
  const external = props.externalPowerTransition;
  if (external === 'POWER_ON' || external === 'RESTART') return external;
  return powerTransition.value;
});

const placeholderText = computed(() => {
  if (activePowerTransition.value === 'POWER_ON')
    return $t('scrcpy.poweringOn');
  if (activePowerTransition.value === 'RESTART') return $t('scrcpy.restarting');
  // 云机暂未接入 power-status，保留原有离线文案
  if (isVmaosDevice.value) {
    return displayDeviceStatus.value === 'OFFLINE'
      ? $t('scrcpy.deviceOffline')
      : $t('scrcpy.connectingDevice');
  }
  // 真机的开关机状态（开机中/关机中/已离线）由内层 power-status 实时渲染
  return $t('scrcpy.connectingDevice');
});

const placeholderLoadingVisible = computed(() => {
  if (activePowerTransition.value) return true;
  if (isVmaosDevice.value) {
    return (
      !!webAdbDevice.value.deviceId && displayDeviceStatus.value !== 'OFFLINE'
    );
  }
  return true;
});

/**
 * 播放器挂载条件：
 * - 真机：开关机状态由内层 power-status 实时判断，这里只等 deviceId，
 *   离线也挂载以展示「开机中 / 关机中 / 已离线」；
 * - 云机：暂未接入 power-status，保留原有 deviceStatus 离线拦截。
 */
const canMountViewer = computed(() => {
  if (!webAdbDevice.value.deviceId) return false;
  if (activePowerTransition.value) return false;
  if (isVmaosDevice.value) return displayDeviceStatus.value !== 'OFFLINE';
  return true;
});

// -- 功能按钮 --
const btnList = computed<DictOption[]>(() => {
  const base = dictStore.getDictOptions('MOBILE_FUNCTION');
  const adb = dictStore.getDictOptions('MOBILE_ADB_FUNCTION');
  const merged = [...base, ...adb];
  return merged.filter((item: DictOption) => {
    const key = dictItemKey(item).toUpperCase();
    return !!key && !['DEVICE_ID', 'IP'].includes(key);
  });
});

const simulateCameraQrSupported = computed(() =>
  isCameraQrDevice({
    ...props.device,
    ...deviceDetailInfo.value,
  } as DeviceRow),
);

const btnListMenu = computed(() =>
  btnList.value.filter((item) => {
    const key = dictItemKey(item).toUpperCase();
    if (key === 'SIMULATE_CAMERA' && !simulateCameraQrSupported.value)
      return false;
    return true;
  }),
);

/** 刷新计数：变化时重建地址，使 cameraToken 与有效期重新计算 */
const cameraQrNonce = ref(0);

const cameraQrPageUrl = computed(() => {
  void cameraQrNonce.value;
  return buildCameraQrPageUrl({
    ...props.device,
    ...deviceDetailInfo.value,
  } as DeviceRow);
});

// ============================================================
// 8. Helper Functions (pure, no side effects)
// ============================================================
function setDeviceCheck(val: boolean) {
  webAdbDevice.value.check = val;
  (props.device as DeviceRow).check = val;
}

/** 设置/清除开机、重启过渡态（其他操作一律清除） */
function setPowerTransition(operation: string) {
  powerTransition.value =
    operation === 'POWER_ON' || operation === 'RESTART' ? operation : '';
}

// ============================================================
// 9. Core Device Functions (async, side effects)
// ============================================================
function patchWebAdbDevice() {
  webAdbDevice.value = mergeDeviceDetail(
    deviceDetailInfo.value,
    props.device || {},
  );
}

/** 等同 mixin getCrtFn：仅有真实 deviceId 时请求详情（勿用账号 id） */
async function loadDeviceDetailAndPatch() {
  // 群控从控只显示截图，不请求设备详情；但头部 IP / 别名 / 编号仍要用列表行数据回填，
  // 否则 webAdbDevice 为空，从控额头与主控不一致（只剩截图）
  if (isGroupFollower.value) {
    deviceDetailInfo.value = {};
    patchWebAdbDevice();
    return;
  }
  // 云机不请求 ADB 设备详情（getDeviceDetailApi 是 ADB 体系），
  // 直接用列表行数据回填，避免发无意义请求或误判通道。
  if (isVmaosDevice.value) {
    deviceDetailInfo.value = {};
    patchWebAdbDevice();
    return;
  }

  const id = props.device?.deviceId;
  const hasId = id !== undefined && id !== null && id !== '';

  if (!hasId) {
    deviceDetailInfo.value = {};
    patchWebAdbDevice();
    webAdbKey.value += 1;
    return;
  }

  try {
    const res = (await getDeviceDetailApi(id as number | string)) as {
      data?: DeviceRow;
    };
    const data = res?.data;

    // 赋值详情弹窗数据
    deviceDetailInfo.value =
      data && typeof data === 'object' ? { ...data } : {};
    // 原有：同步详情到传入device对象
    if (data && props.device) {
      syncDetailToDeviceRow(data, props.device as DeviceRow);

      // 更新列表缓存数据 — 根据场景同步到对应 store
      activeScrcpyStateStore().checkDeviceList.forEach((el) => {
        if (el.deviceId === data.deviceId) {
          Object.assign(el, { ...data });
        }
      });
    }
  } catch {
    deviceDetailInfo.value = {};
  }
  patchWebAdbDevice();
  webAdbKey.value += 1;
}

/**
 * 群控从控阶段跳过了设备详情，提升为主控时必须补一次，
 * 否则缺少详情里的连接信息，画面无法正常建立。
 */
watch(
  () => props.group?.role,
  async (role, previous) => {
    if (role !== 'primary' || previous === 'primary') return;
    await loadDeviceDetailAndPatch();
    // 云机不重挂：manualTicket 一次性，重复挂载会消费两次
    if (!isVmaosDevice.value) {
      webAdbKey.value += 1;
    }
  },
);

/**
 * 拉取大屏「更多」菜单里的已安装 App。
 * - 投屏矩阵（isHeaderBtn）：点击放大时 openLarge 拉取，点「更多」不请求。
 * - 社媒/日程内嵌大屏（!isHeaderBtn）：对齐旧 DragScrcpyModal mounted，挂载且已是大屏时拉取。
 */
async function loadDeviceAppList() {
  if (isVmaosDevice.value) return;
  if (
    !isLarge.value ||
    !props.device?.deviceIp ||
    !props.showDropdownTab ||
    !props.showAppList
  )
    return;

  const ip = props.device.deviceIp;
  try {
    const res = await getDeviceAppListApi(ip);
    appList.value = (res?.data || []).map(formatAppListItem);
  } catch {
    appList.value = [];
  }
}

// -- 连接管理 --
function setScrcpyHD(val: boolean) {
  // 云机不支持 ADB 的画质切换 / 重连语义
  if (isVmaosDevice.value) {
    logVmaosUnsupportedMenu('高清');
    return;
  }
  isScrcpyHD.value = val;
  handleReconnect(val ? 'HD' : 'lange');
}

async function handleReconnect(clarity = '') {
  if (isVmaosDevice.value) {
    await vmaosRef.value?.reconnect?.();
    return;
  }
  await webAdbRef.value?.reconnect?.(clarity);
}

/**
 * 云机连接就绪后执行 autoGoUrl 网络检查。
 *
 * 真机在 WebAdb 内部（连接成功后 `goUrl(AUTO_GO_URL)`）执行，云机没有 ADB 通道，
 * 必须由这里改用云机 script 接口打开默认浏览器，保证同一个开关两端行为一致。
 * 每台设备只触发一次，重连不会反复打开浏览器。
 */
function handleVmaosConnectionState(state: VmaosConnectionState) {
  if (!props.autoGoUrl || !isVmaosDevice.value || state !== 'ready') return;
  const deviceId = cloudPlatformDeviceId.value;
  if (!deviceId || vmaosAutoGoUrlDone.value === deviceId) return;
  vmaosAutoGoUrlDone.value = deviceId;
  void batchRunCloudAction([deviceId], 'GO_URL', { url: DEFAULT_GO_URL });
}

/** 云机连接状态：本地 autoGoUrl 与群控主控上报共用同一个事件 */
function handleVmaosStateChange(state: VmaosConnectionState) {
  handleVmaosConnectionState(state);
  if (isGroupPrimary.value) props.group?.onMainStateChange?.(state);
}

/** 实时投屏开关防抖定时器 */
let realtimeSyncTimer: null | ReturnType<typeof setTimeout> = null;

/** 根据实时投屏开关与大小屏状态同步连接模式 */
function syncConnectionMode(trigger: 'isLarge' | 'realtime') {
  // 云机的连接模式（快照 / 实时）由 Vmaos 内部按 real-time 处理，这里不触发重连
  if (isVmaosDevice.value) return;
  if (props.realTimeScrcpy) {
    // 实时模式：仅小屏时需重连
    if (!isLarge.value) {
      // isLarge 变化触发时，HD 已关闭则跳过（避免无意义重连）
      if (trigger === 'isLarge' && !isScrcpyHD.value) return;
      setScrcpyHD(false);
    }
  } else {
    // 快照模式：大屏重连，小屏切快照（不区分 trigger）
    if (isLarge.value) {
      if (trigger == 'realtime') {
        // setScrcpyHD(false);
      } else {
        setScrcpyHD(false);
      }
    } else {
      webAdbRef.value?.switchToSnapshot?.();
    }
  }
}

// -- 二维码 --
async function getQrCode() {
  const row = activeScrcpyRows.value.find(
    (r) => r.deviceId == props.device?.deviceId,
  );
  const twiceCheck = row?.twiceCheck;
  if (!props.showRefreshCode || !twiceCheck) {
    qrCode.value = '';
    return;
  }
  try {
    codeLoading.value = true;
    const res = (await getAccountSecApi(twiceCheck)) as { data?: string };
    qrCode.value = `${res?.data ?? ''}`;
  } catch {
    ElMessage.error($t('scrcpy.codeGetFailed'));
  } finally {
    codeLoading.value = false;
  }
}

// -- 接收子组件上报的设备实际宽高比 --
function handleAspectRatioChange(ratio: number) {
  if (ratio > 0) {
    deviceAspectRatio.value = ratio;
  }
}

// -- 内层 WebAdb 上报的幽灵旁观态（设备已被正常账户占用） --
function handleSpectatingChange(occupied: boolean) {
  spectatingOccupied.value = !!occupied;
}

// -- 消息广播 --
/** 群控注入 ADB 指令时置位，避免又回报给外层形成回环 */
let suppressGroupForward = false;

async function handleMessageSent(payload: {
  buffer?: ArrayBuffer;
  deviceIp?: string;
  params?: Record<string, unknown>;
  type?: number | string;
}) {
  // 云机不参与群控转发（也没有 deviceIp 作为目标寻址依据）
  if (isVmaosDevice.value) return;
  // ADB → 云机群控：把结构化输入交给外层，由外层转成 WebRTC 输入。
  // 部分指令（如 am start -n）的 payload 不带 deviceIp，这里用本卡 IP 补齐，
  // 否则外层无法判断来源设备、也无法过滤未勾选的小屏。
  if (!suppressGroupForward) {
    props.adbGroupForward?.({
      ...payload,
      deviceIp: payload.deviceIp || webAdbDevice.value.deviceIp,
    });
  }
  const buffer = payload?.buffer;
  if (!buffer) return;

  // 多屏群控开关：默认关闭。多个大屏同时打开时，操作只作用于当前设备，
  // 不向其它已勾选 / 已打开的大屏转发控制 buffer，避免 N×N 交叉群控。
  if (!props.enableGroupControl && activeScrcpyRows.value.length > 1) return;

  const needDelay =
    typeof payload?.type === 'string' && payload.type.startsWith('am start -n');
  // const largeIps = new Set(
  //   activeScrcpyRows.value
  //     .map((r) => r.deviceIp)
  //     .filter((ip): ip is string => typeof ip === 'string' && ip.length > 0),
  // );
  for (const ip of checkedIps.value) {
    if (needDelay) {
      await new Promise((resolve) => setTimeout(resolve, 300));
    }
    // if (largeIps.has(ip)) continue;
    if (payload?.deviceIp === ip) continue;
    scrcpyStore.deviceSockets[ip]?.send(buffer);
  }
}

/**
 * 群控：把云机主控输入转成的 ADB 指令下发到本机投屏。
 * 复用内层 sendWsMessage，因此不需要在外面重复拼帧；
 * 期间关闭 adbGroupForward，避免同一条输入被再次转回云机形成回环。
 */
function injectGroupAdbInput(
  messageType: number,
  params: Record<string, unknown>,
) {
  suppressGroupForward = true;
  try {
    webAdbRef.value?.sendGroupMessage?.(messageType, params);
  } finally {
    suppressGroupForward = false;
  }
}

/** 群控：本机投屏的视频像素尺寸；内层未挂载时返回 null */
function getGroupAdbVideoSize() {
  return webAdbRef.value?.getVideoSize?.() ?? null;
}

/** 群控：ADB 输入注入主控云机失败时的告警节流 */
let lastCloudInjectWarn = 0;

/**
 * 群控：把 ADB 操作转成的云机输入注入主控云机。
 * 主控处于快照模式时通道已断开，sendInput 会返回 false；
 * 这里透传结果并按 3s 节流告警，避免静默丢输入。
 */
function injectGroupCloudInput(type: ChannelDataType, data: unknown) {
  const sent = vmaosRef.value?.sendInput?.(type, data) ?? false;
  if (!sent) {
    const now = Date.now();
    if (now - lastCloudInjectWarn > 3000) {
      lastCloudInjectWarn = now;
      console.warn('[Scrcpy] 主控云机通道未就绪，ADB 输入未注入', { type });
    }
  }
  return sent;
}

// -- 刷新 --
function handleHoverRefreshSuccess() {
  void refreshSuccess();
}

function handlesHoverOptionsAfterDeviceStatus(deviceStatus: string) {
  webAdbDevice.value.deviceStatus = deviceStatus;
}

async function refreshSuccess() {
  if (isVmaosDevice.value) {
    // 云机刷新 = 重新取票重连；不碰 ADB 详情接口，也不同步 ADB 列表缓存
    await vmaosRef.value?.reconnect?.();
    return;
  }

  // const conn =
  //   webAdbDevice.value?.connIp ||
  //   props.device?.connIp ||
  //   deviceDetailInfo.value?.connIp;

  // const deviceIp =
  //   webAdbDevice.value?.deviceIp ||
  //   props.device?.deviceIp ||
  //   deviceDetailInfo.value?.deviceIp;
  // if (!conn || !deviceIp) {
  await loadDeviceDetailAndPatch();
  // }
  // await handleReconnect(clarity);

  // 投屏矩阵专属：同步列表缓存与 toggleMode 状态（矩阵总览浮窗有独立 store，不参与）
  if (isProjectionMatrixScrcpy.value && !props.matrixFloatMode) {
    if (projectionMatrixStore.toggleMode) {
      let row: any = null;
      projectionMatrixStore.treeDeviceList.some((suite: any) => {
        if (props.device?.suiteName?.includes?.(suite.suiteName)) {
          row = suite.deviceList?.find(
            (ele: any) => ele.deviceId === props.device?.deviceId,
          );
          return row !== undefined;
        }
        return false;
      });
      if (row?.deviceId) {
        Object.assign(row, { ...deviceDetailInfo.value });
      }
    } else {
      await projectionMatrixStore.getMatrixChipList({ silent: true });
    }
  }
}

// ============================================================
// 10. Operation Functions
// ============================================================
function openCustomizeModal(
  key: 'visibleAPK' | 'visibleLocationForm' | 'visibleResolutionRatio',
) {
  if (props.isDispatchCenter) {
    dispatchTaskScrcpyStore[key] = true;
    return;
  }
  if (props.matrixFloatMode) {
    matrixScrcpyFloatStore[key] = true;
    return;
  }
  if (props.resolveDeviceIdsForUpdate) {
    projectionMatrixStore[key] = true;
    return;
  }
  if (props.embeddedModalMode) {
    const embeddedKey = key.replace('visible', 'embeddedVisible') as
      | 'embeddedVisibleAPK'
      | 'embeddedVisibleLocationForm'
      | 'embeddedVisibleResolutionRatio';
    (promotionStore as unknown as Record<string, boolean>)[embeddedKey] = true;
    return;
  }
  promotionStore[key] = true;
}

/**
 * 截图文件名：`芯片名-序号-设备IP`（与额头编号、IP 展示口径一致）。
 * 芯片信息缺失时退化为 IP，再退化为别名/编号，避免出现空文件名。
 */
const screenshotDeviceName = computed(() => {
  const device = webAdbDevice.value ?? {};
  const chip =
    device.chipName && device.conIdx
      ? `${device.chipName}-${device.conIdx}`
      : '';
  const ip = device.deviceIp ? String(device.deviceIp) : '';
  const parts = [chip, ip].filter(Boolean);
  if (parts.length > 0) return parts.join('-');
  return (
    deviceAliasLabel(device) ||
    String(
      device.deviceName ??
        device.deviceNum ??
        device.deviceId ??
        props.device?.deviceId ??
        '',
    )
  );
});

/** 供群控层聚合时读取本卡片的截图文件名 */
function getScreenshotName() {
  return screenshotDeviceName.value;
}

/**
 * 纯前端截取当前设备画面（返回 PNG Blob，不触发下载）。
 * 从控预览图 / 云机 video / ADB canvas 三种通道统一出口，
 * 单控由本组件下载单张，群控由列表层聚合打包 ZIP。
 */
async function captureScreenshot(): Promise<Blob | null> {
  if (isGroupFollower.value) {
    return (await followerRef.value?.captureScreenshot?.()) ?? null;
  }
  if (isVmaosDevice.value) {
    return (await vmaosRef.value?.captureScreenshot?.()) ?? null;
  }
  return (await webAdbRef.value?.captureScreenshot?.()) ?? null;
}

/** 云机 script 调用统一失败提示，避免 void Promise 静默失败 */
async function postCloudScriptWithFeedback(deviceId: string, script: string) {
  try {
    return await postDeviceCloudPhoneScriptApi([deviceId], script);
  } catch (error) {
    console.error('[云机] script 执行失败:', script, error);
    ElMessage.error($t('common.operationFailed'));
    return null;
  }
}

async function runByName(name: string, payload: Record<string, any> = {}) {
  const normalized = OPERATION_ALIAS_MAP[name] || name;

  if (normalized === 'SIMULATE_CAMERA') return;

  const modalKey = CUSTOM_MODAL_MAP[normalized];
  const hasModalSubmitPayload =
    (normalized === 'RESOLUTION_RATIO' && payload.ratioValue !== undefined) ||
    (normalized === 'LOCATION' && payload.locationReqVo !== undefined);
  if (modalKey && !hasModalSubmitPayload) {
    openCustomizeModal(modalKey);
    return;
  }

  // 群控：勾选多台（含多块大屏）时，悬浮菜单里的即时操作统一批量下发。
  // 云机合并成一次 script / 接口调用，真机由列表层逐台回调自身 runByName；
  // __cloudGroupBatch 是批量回调标记，用于阻断递归进入本分支。
  if (
    GROUP_FORWARDABLE_OPS.has(normalized) &&
    !payload.__cloudGroupBatch &&
    (await groupSetScroptHandler?.(normalized, payload)) === true
  ) {
    return;
  }

  // 本地大屏动作
  if (normalized === 'REFRESH') {
    await (isVmaosDevice.value
      ? vmaosRef.value?.reconnect?.()
      : webAdbRef.value?.reconnect?.());
    return;
  }
  if (normalized === 'ROTATE') {
    if (isVmaosDevice.value) {
      // 云机「屏幕旋转」依赖设备陀螺仪 / 自动旋转开关，暂不支持；
      // 请使用子菜单里的「设备旋转」（纯 CSS 旋转）翻转画面。
      ElMessage.warning($t('scrcpy.cloudRotateNotSupported'));
      return;
    }
    await webAdbRef.value?.rotateFn?.();
    return;
  }
  if (normalized === 'RESTORE_RESOLUTION') {
    if (isVmaosDevice.value) {
      const deviceId = cloudPlatformDeviceId.value;
      if (!deviceId) {
        ElMessage.warning($t('scrcpy.cloudDeviceIdMissing'));
        return;
      }
      void postCloudScriptWithFeedback(deviceId, 'wm size reset');
      return;
    }
    await webAdbRef.value?.restoreResolution?.();
    return;
  }
  if (normalized === 'CLEAR_TASKS') {
    // 清理后台：云机走 script 接口，真机走本地 ADB 清理。
    // 必须在此拦下，避免落到末尾「远程设备操作」误发 /device/update。
    if (isVmaosDevice.value) {
      const deviceId = cloudPlatformDeviceId.value;
      if (!deviceId) {
        ElMessage.warning($t('scrcpy.cloudDeviceIdMissing'));
        return;
      }
      void postCloudScriptWithFeedback(deviceId, CLOUD_CLEAR_TASKS_SCRIPT);
      return;
    }
    await webAdbRef.value?.clearTasks?.();
    return;
  }
  if (normalized === 'LONG_SCREENSHOT') {
    // 长截图：唤起系统截图 UI（KEYCODE_SYSRQ），由用户手动决定截取多长
    if (isVmaosDevice.value) {
      const deviceId = cloudPlatformDeviceId.value;
      if (!deviceId) {
        ElMessage.warning($t('scrcpy.cloudDeviceIdMissing'));
        return;
      }
      void postCloudScriptWithFeedback(deviceId, 'input keyevent 120');
      return;
    }
    await webAdbRef.value?.longScreenshot?.();
    return;
  }
  if (normalized === 'SCREENSHOT_TO_ALBUM') {
    // 群控勾选多台时，截图到相册要按「整套设备（含云机）」统一下发：
    // 从任意一张卡片（含 ADB 卡片）触发都交给列表层批量处理，
    // 否则只会截当前这一台，云机群控设备被漏掉。
    if (
      !payload.__cloudGroupBatch &&
      (await groupSetScroptHandler?.(name, payload)) === true
    ) {
      return;
    }
    if (isVmaosDevice.value) {
      const deviceId = cloudPlatformDeviceId.value;
      if (!deviceId) {
        ElMessage.warning($t('scrcpy.cloudDeviceIdMissing'));
        return;
      }
      void postDeviceCloudScreenshotAlbumApi([deviceId]).catch((error) => {
        console.error('[云机] 截图到相册失败:', error);
        ElMessage.error($t('common.operationFailed'));
      });
      return;
    }
    await webAdbRef.value?.screenshotToAlbum?.();
    return;
  }
  if (normalized === 'SCREENSHOT_TO_COMPUTER') {
    // 与群控保持一致：多块大屏同开且未开启群控时，操作只作用于当前设备，
    // 不再汇总勾选/已打开的大屏；群控生效时才交给列表层并行截图并打包 ZIP。
    const groupControlActive =
      props.enableGroupControl || activeScrcpyRows.value.length <= 1;
    if (
      groupControlActive &&
      !payload.__cloudGroupBatch &&
      (await groupSetScroptHandler?.(name, payload)) === true
    ) {
      return;
    }
    const blob = await captureScreenshot();
    if (!blob) {
      ElMessage.warning($t('scrcpy.screenshotFailed'));
      return;
    }
    await downloadScreenshotBundle([
      {
        name: sanitizeFileName(
          screenshotDeviceName.value,
          `device-${props.device?.deviceId ?? 'unknown'}`,
        ),
        blob,
      },
    ]);
    return;
  }
  if (normalized === 'SETUP' || normalized === 'SET_UP') {
    if (isVmaosDevice.value) {
      const deviceId = cloudPlatformDeviceId.value;
      if (!deviceId) {
        ElMessage.warning($t('scrcpy.cloudDeviceIdMissing'));
        return;
      }
      void postCloudScriptWithFeedback(
        deviceId,
        'am start -a android.settings.SETTINGS',
      );
      return;
    }
    await webAdbRef.value?.openSetting?.();
    return;
  }
  if (normalized === 'VOLUME_UP' || normalized === 'VOLUME_DOWN') {
    if (isVmaosDevice.value) {
      // 云机走 SDK 音量键（keycode 24/25），ICE 未连通时 SDK 返回 false
      const sent =
        normalized === 'VOLUME_UP'
          ? vmaosRef.value?.volumeUp?.()
          : vmaosRef.value?.volumeDown?.();
      if (!sent) {
        console.warn('[Vmaos] 音量键未发送：云机连接尚未建立');
      }
      return;
    }
    const keyCode = normalized === 'VOLUME_UP' ? 24 : 25;
    await webAdbRef.value?.volumeFn?.(keyCode);
    return;
  }
  if (normalized === 'GO_URL' || normalized === 'GoUrl') {
    if (isVmaosDevice.value) {
      const deviceId = cloudPlatformDeviceId.value;
      if (!deviceId) {
        ElMessage.warning($t('scrcpy.cloudDeviceIdMissing'));
        return;
      }
      const url = (payload.url as string) || 'https://ping0.cc/';
      void postCloudScriptWithFeedback(
        deviceId,
        `am start -a android.intent.action.VIEW -d ${url}`,
      );
      return;
    }
    const url = (payload.url as string) || 'https://ping0.cc/';
    await webAdbRef.value?.goUrl?.(url);
    return;
  }
  const compactOp = normalized.replaceAll(/[_\s]/g, '').toUpperCase();
  const isNavOp =
    compactOp === 'GOHOME' ||
    compactOp === 'GOBACK' ||
    compactOp === 'MULTITASK';
  // 导航键：云机走 SDK（与底部控制条 handlePressKey 一致），真机仍走 /device/update
  if (isNavOp && isVmaosDevice.value) {
    if (compactOp === 'GOHOME') vmaosRef.value?.goHome?.();
    else if (compactOp === 'GOBACK') vmaosRef.value?.goBack?.();
    else vmaosRef.value?.goTask?.();
    return;
  }
  if (normalized === 'RESOLUTION_RATIO') {
    if (payload.ratioValue !== undefined) {
      if (isVmaosDevice.value) {
        const deviceId = cloudPlatformDeviceId.value;
        if (!deviceId) {
          throw new Error($t('scrcpy.cloudDeviceIdMissing'));
        }
        const sizes = (payload.ratioValue as string).split('x');
        // await 让 Promise 链通：失败会一路向上抛到 ScrcpyList → 页面 → 弹窗
        await postDeviceCloudPhoneScriptApi(
          [deviceId],
          `wm size ${sizes[0]}x${sizes[1]}`,
        );
        return;
      }
      await webAdbRef.value?.setSizeFn?.(payload.ratioValue as string);
    }
    return;
  }

  // ADB 按键
  const keyName = ADB_KEY_MAP[normalized];
  if (keyName) {
    const keyCode = AndroidKeyCode[keyName];
    if (keyCode !== undefined) {
      await webAdbRef.value?.executeKeyAction?.({
        action: AndroidKeyEventAction.Down,
        isVirtualBtn: true,
        keyCode,
        metaState: 0,
        repeat: 0,
      });
    }
    return;
  }

  // 远程设备操作
  // 开机/重启：接口同步处理、耗时较长，触发瞬间先展示过渡态（关机保持原逻辑）
  const isPowerOn = normalized === 'POWER_ON';
  const usePowerBatch = isPowerOn && isProjectionMatrixScrcpy.value;
  if (usePowerBatch && powerBatchStore.isLocked) {
    ElMessage.warning($t('powerBatch.operationInProgress'));
    return;
  }
  if (normalized === 'POWER_ON' || normalized === 'RESTART') {
    setPowerTransition(normalized);
  }
  let updateRes: any;
  try {
    updateRes = await patchDeviceUpdate(
      {
        ...payload,
        operation: normalized,
      },
      usePowerBatch ? { acceptWarn: true } : undefined,
    );
  } finally {
    setPowerTransition('');
  }
  if (usePowerBatch) {
    if (updateRes?.data?.batchId) {
      if (updateRes?.code !== 200 && updateRes?.msg) {
        ElMessage.warning(updateRes.msg);
      }
      const targetIds = new Set(
        (props.resolveDeviceIdsForUpdate
          ? props.resolveDeviceIdsForUpdate()
          : [webAdbDevice.value.deviceId ?? props.device?.deviceId]
        )
          .map((id: unknown) => String(id))
          .filter(Boolean),
      );
      const rowCandidates = [
        ...projectionMatrixStore.checkDeviceList,
        ...projectionMatrixStore.scrcpyRows,
        ...matrixScrcpyFloatStore.checkDeviceList,
        ...matrixScrcpyFloatStore.scrcpyRows,
        props.device,
        webAdbDevice.value,
      ].filter(Boolean);
      const rows = rowCandidates.filter((row) =>
        targetIds.has(String(row?.deviceId)),
      );
      powerBatchStore.startBatch(
        {
          batchId: String(updateRes.data.batchId),
          total: Number(updateRes.data.total) || rows.length || targetIds.size,
          deviceIds: Array.isArray(updateRes.data.deviceIds)
            ? updateRes.data.deviceIds.map(String)
            : [...targetIds],
        },
        { rows },
      );
      return;
    }
    if (updateRes?.code === 601) {
      ElMessage.error(updateRes?.msg || $t('common.operationFailed'));
      return;
    }
  }
  webAdbDevice.value.deviceStatus =
    normalized === 'SHUTDOWN' ? 'OFFLINE' : 'ONLINE';

  if ((DEVICE_PAGE_REFRESH_OPS as readonly string[]).includes(normalized)) {
    // 电源操作后立刻失效 power-status 缓存，避免 2s 内复用到操作前的旧状态，
    // 导致刚开机就判成 OFFLINE 而放弃建连
    invalidatePowerStatusCache(
      webAdbDevice.value.deviceId ?? props.device?.deviceId,
    );
    updatePromotionDeviceStatus(normalized, updateRes);
    updateProjectionCheckedStatus(normalized, updateRes);

    // 开机/重启走 refreshSuccess → loadDeviceDetailAndPatch，内部已刷新矩阵列表，这里不再重复请求；
    // 云机 refreshSuccess 直接重连、不会刷矩阵列表，关机提前 return、自定义 batchScrcpyRefresh 也不走它，
    // 这几种情况需要在此补刷。
    if (
      props.resolveDeviceIdsForUpdate &&
      !props.matrixFloatMode &&
      !projectionMatrixStore.toggleMode &&
      (normalized === 'SHUTDOWN' ||
        isVmaosDevice.value ||
        props.batchScrcpyRefresh)
    ) {
      await projectionMatrixStore.getMatrixChipList({ silent: true });
    }

    if (normalized === 'SHUTDOWN') {
      await webAdbRef.value?.destroyClient?.();
      return;
    }

    if (props.batchScrcpyRefresh) {
      props.batchScrcpyRefresh(
        { ...payload, operation: normalized },
        updateRes,
      );
    } else {
      await refreshSuccess();
      // Hover/详情开机、重启：拉完详情后强制重建 WS，避免仍停在末帧或「正在连接」
      // 仅这两项；关机、刷新、其它操作行为不变
      if (normalized === 'POWER_ON' || normalized === 'RESTART') {
        await nextTick();
        await handleReconnect();
      }
    }
  }
}

// -- 大小屏切换 --
/** 取 DOM 中最后一个大屏位置 + 50px 偏移，空则用默认像素坐标 */
// computeNextPosition 来自 utils/position.ts

function openLarge() {
  if (isEditAliases.value) return;
  if (effectiveIsSmallControl.value) return;
  if (isLarge.value) return;

  const store = activeScrcpyStateStore();
  const rows = store.scrcpyRows;

  // max=1: 替换上一个
  if (props.maxLargeScreens === 1 && rows.length > 0) {
    const cached = store.getDragPosition(0);
    if (cached) {
      myPosition.value = { ...cached };
    } else {
      // 首次替换：从 DOM 读当前大屏确切位置（不偏移）
      myPosition.value = getExistingModalPosition() ?? computeNextPosition();
    }
    store.scrcpyRows = [{ ...props.device }];
    store.focusedDeviceId = props.device?.deviceId ?? '';
    if (props.isHeaderBtn) void loadDeviceAppList();
    return;
  }
  // 达上限
  if (rows.length >= props.maxLargeScreens) {
    ElMessage.warning($t('scrcpy.maxLargeScreensReached'));
    return;
  }

  myPosition.value = computeNextPosition();
  store.scrcpyRows = [
    ...rows.filter((r) => !sameDeviceId(r.deviceId, props.device?.deviceId)),
    { ...props.device },
  ];
  store.focusedDeviceId = props.device?.deviceId ?? '';
  if (props.isHeaderBtn) void loadDeviceAppList();
}

function closeLarge() {
  const store = activeScrcpyStateStore();
  const idx = largeScreenIndex.value;
  if (idx >= 0) store.removeDragPosition(idx);
  store.scrcpyRows = store.scrcpyRows.filter(
    (r) => !sameDeviceId(r.deviceId, props.device?.deviceId),
  );
  myPosition.value = getDefaultModalPosition();
}

function closeLargeOnEsc(e: KeyboardEvent) {
  if (e.key !== 'Escape') return;
  const store = activeScrcpyStateStore();
  if (store.scrcpyRows.length === 0) return;
  store.removeDragPosition(store.scrcpyRows.length - 1);
  store.scrcpyRows = store.scrcpyRows.slice(0, -1);
}

function focusLarge() {
  if (!isLarge.value) return;
  const store = activeScrcpyStateStore();
  store.focusedDeviceId = props.device?.deviceId ?? '';
}

// -- 相机二维码 --
/** 重建相机页面 URL（新 token + 新有效期），下游二维码会随之重绘 */
function refreshCameraQrPageUrl() {
  if (isVmaosDevice.value) {
    logVmaosUnsupportedMenu('模拟相机');
    return;
  }
  cameraQrNonce.value += 1;
}

function openCameraQrInBrowser() {
  const url = cameraQrPageUrl.value;
  if (!url) {
    ElMessage.error($t('scrcpy.goUrlQrCodeError'));
    return;
  }
  window.open(url, '_blank');
}

// -- 更多工具 --
/** 顺时针旋转投屏画面：每次 +90°，持续累加确保 transition 始终顺时针 */
function rotateScreen() {
  // 纯 CSS 旋转：真机 / 云机通用（云机的输入坐标换算由 Vmaos 内部旋转态遮罩处理）
  screenRotation.value += 90;
}

/**
 * 群控：勾选多台时「设备旋转」按整套设备统一旋转（列表层 batchRotateScreen）；
 * 未勾选多台（或当前页面未提供批量入口）时退回只旋转本卡。
 */
function handleRotateScreen() {
  if (groupRotateScreenHandler?.() === true) return;
  rotateScreen();
}

const dropdownRef = ref<{ handleClose: () => void }>();

/** 云机暂不支持的功能：只打印日志，保持菜单与 ADB 一致 */
function logVmaosUnsupportedMenu(feature: string) {
  // eslint-disable-next-line no-console
  console.log(`${feature} 功能暂未开放`);
  ElMessage.error($t('scrcpy.expectMoreFeatures'));
}

function handleMoreToolClick(item: DictOption) {
  const name = dictItemKey(item);
  if (!name) return;

  const normalized = OPERATION_ALIAS_MAP[name] || name;

  if (isVmaosDevice.value) {
    // 弹窗操作（位置信息 / 安装软件 / 分辨率）与设备连接类型无关，
    // 统一走后端 /device/update 接口，云机设备同样支持
    if (CUSTOM_MODAL_MAP[normalized]) {
      dropdownRef.value?.handleClose();
      runByName(name, item as Record<string, any>);
      return;
    }
    // 以下操作云机均已支持：runByName 内有云机 script/SDK 分支，
    // 或与真机共用后端 /device/update（开关机、重启）
    const cloudOp = normalized.replaceAll(/[_\s]/g, '').toUpperCase();
    const CLOUD_SUPPORTED_OPS = [
      'ROTATE',
      'RESTORERESOLUTION',
      'SCREENSHOTTOALBUM',
      'SCREENSHOTTOCOMPUTER',
      'LONGSCREENSHOT',
      'SETUP',
      'GOURL',
      'REFRESH',
      'VOLUMEUP',
      'VOLUMEDOWN',
      'CLEARTASKS',
      'POWERON',
      'SHUTDOWN',
      'RESTART',
      'GOHOME',
      'GOBACK',
      'MULTITASK',
    ];
    if (CLOUD_SUPPORTED_OPS.includes(cloudOp)) {
      dropdownRef.value?.handleClose();
      runByName(name, item as Record<string, any>);
      return;
    }
    // 真正不支持的：物理按键（需 adb 协议）、应用快捷方式等
    logVmaosUnsupportedMenu(
      resolveProjectionDictMenuLabel(name, dictItemLabel(item), $t),
    );
    return;
  }

  if (name.toUpperCase() === 'SIMULATE_CAMERA') return;

  if (CUSTOM_MODAL_MAP[normalized]) {
    dropdownRef.value?.handleClose();
  }

  runByName(name, item as Record<string, any>);
}

async function openAppShortcut(item: AppShortcutRow) {
  if (isVmaosDevice.value) {
    logVmaosUnsupportedMenu('应用快捷方式');
    return;
  }
  const row = item as Record<string, unknown>;
  const packageName = (row.packageName ?? row.package_name) as
    | string
    | undefined;
  const activityName = (row.activityName ?? row.activity_name) as
    | string
    | undefined;
  if (!packageName || !activityName) return;
  // 群控勾选多台时按整套设备统一下发（真机逐台打开同一 App）
  if (
    (await groupSetScroptHandler?.('OpenApp', {
      activityName,
      packageName,
    })) === true
  ) {
    return;
  }
  webAdbRef.value?.openApp?.({ packageName, activityName });
}

async function handlePressKey(payload: { e: MouseEvent; key: string }) {
  if (payload.key === 'ContextMenu') {
    // 清理后台：群控勾选多台时按整套设备批量下发（云机一次 script、真机逐个），
    // 无论从云机卡片还是 ADB 卡片触发，都要覆盖全部勾选设备。
    if ((await groupSetScroptHandler?.('CLEAR_TASKS')) === true) return;
    await runByName('CLEAR_TASKS');
    return;
  }
  if (isVmaosDevice.value) {
    // 云机：三个导航键走 SDK，系统设置走云机 script 接口
    switch (payload.key) {
      case 'AndroidAppSwitch': {
        vmaosRef.value?.goTask?.();
        break;
      }
      case 'AndroidBack': {
        vmaosRef.value?.goBack?.();
        break;
      }
      case 'AndroidHome': {
        vmaosRef.value?.goHome?.();
        break;
      }
      case 'SetUp': {
        // 群控勾选多台时交由上层批量下发（云机一次 script 接口）
        if ((await groupSetScroptHandler?.('SetUp')) === true) break;
        const deviceId = cloudPlatformDeviceId.value;
        if (!deviceId) {
          ElMessage.warning($t('scrcpy.cloudDeviceIdMissing'));
          break;
        }
        void postCloudScriptWithFeedback(
          deviceId,
          'am start -a android.settings.SETTINGS',
        );
        break;
      }
      default: {
        break;
      }
    }
    return;
  }
  if (payload.key === 'SetUp') {
    // 群控勾选多台时交由上层批量下发（云机一次 script、真机逐个）
    if ((await groupSetScroptHandler?.('SetUp')) === true) return;
    await webAdbRef.value?.openSetting?.();
    return;
  }
  webAdbRef.value?.handlePressKey?.(payload);
}

// -- 别名编辑 --
function aliasesDblClick() {
  if (!props.isHeaderBtn || isLarge.value) return;
  isEditAliases.value = true;
  const alias = props.device?.deviceAliases;
  deviceAliases.value = alias && alias !== '-' ? alias : '';
  nextTick(() => inputRef.value?.focus());
}

function cancelDeviceAliasesEdit() {
  isEditAliases.value = false;
}

// patchProjectionAliasLocally 来自 utils/alias.ts — 在此处做本地绑定
const patchAliasLocally = (
  deviceId: number | string,
  nextAlias: string,
  suiteNameRaw: unknown,
) =>
  patchProjectionAliasLocally(
    projectionMatrixStore,
    deviceId,
    nextAlias,
    suiteNameRaw,
  );

async function submitDeviceAliasesEdit() {
  if (aliasSaving.value || !isEditAliases.value) return;

  const nextAlias = (deviceAliases.value || '').trim();
  const deviceId = props.device?.deviceId;

  if (deviceId === undefined || deviceId === null) {
    ElMessage.error($t('common.operationFailed'));
    return;
  }
  const aliasError = validateAlias(nextAlias);
  if (aliasError) {
    ElMessage.error($t('scrcpy.limitCharacters'));
    nextTick(() => inputRef.value?.focus());
    return;
  }

  aliasSaving.value = true;
  try {
    await modifyDeviceAliasApi({ deviceAliases: nextAlias, deviceId });

    if (props.resolveDeviceIdsForUpdate && !props.matrixFloatMode) {
      patchAliasLocally(deviceId, nextAlias, props.device?.suiteName);
      if (!projectionMatrixStore.toggleMode) {
        await projectionMatrixStore.getMatrixChipList({
          silent: true,
        });
      }
    }

    (props.device as DeviceRow).deviceAliases = nextAlias;
    deviceDetailInfo.value = {
      ...deviceDetailInfo.value,
      deviceAliases: nextAlias,
    };
    isEditAliases.value = false;
  } catch {
    ElMessage.error($t('common.operationFailed'));
  } finally {
    aliasSaving.value = false;
  }
}

// -- 外部调用入口 --
async function scrcpyCustomizeFn(
  operation: string,
  params: Record<string, any> = {},
) {
  if (operation == 'OpenApp') {
    const packageName = params.packageName as string | undefined;
    const activityName = params.activityName as string | undefined;
    if (packageName && activityName) {
      webAdbRef.value?.openApp?.({ packageName, activityName });
    }
    return;
  }
  if (operation == 'SIMULATE_CAMERA' && simulateCameraQrSupported.value) {
    if (!cameraQrPageUrl.value) {
      ElMessage.error($t('scrcpy.getQrCodeError'));
      return;
    }
    openCameraQrInBrowser();
    return;
  }
  await runByName(operation, params);
}

// ============================================================
// 11. Watchers
// ============================================================
watch(
  () => props.device?.deviceId,
  () => {
    loadDeviceDetailAndPatch();
  },
  { immediate: true },
);

watch(
  () => props.device?.deviceStatus,
  (nv, ov) => {
    if (nv !== ov) patchWebAdbDevice();
  },
);

/** 社媒中心等内嵌投屏：父级先写入 scrcpyRow 再挂载，isLarge 初始即为 true，需在挂载时拉 appList */
watch(
  () =>
    !props.isHeaderBtn && isLarge.value && props.showDropdownTab
      ? props.device?.deviceIp || ''
      : '',
  (ip) => {
    if (!ip) return;
    void loadDeviceAppList();
  },
  { immediate: true },
);

watch(
  [
    isLarge,
    () => props.showRefreshCode,
    () => {
      const row = activeScrcpyRows.value.find(
        (r) => r.deviceId == props.device?.deviceId,
      );
      return row?.twiceCheck;
    },
  ],
  ([large, show, twice]) => {
    if (!large || !show || !twice) qrCode.value = '';
  },
  { immediate: true },
);

watch(
  isLarge,
  (newValue) => {
    if (newValue) {
      document.addEventListener('keydown', closeLargeOnEsc);
    } else {
      document.removeEventListener('keydown', closeLargeOnEsc);
    }
    syncConnectionMode('isLarge');
  },
  { immediate: true, flush: 'post' },
);

watch(
  () => props.realTimeScrcpy,
  (_val, oldVal) => {
    // 首次（immediate）保持同步：此时子组件尚未挂载，同步调用不会产生重连；
    // 若延迟到 300ms 后执行，反而会在子组件挂载后多打一次重连
    if (oldVal === undefined) {
      syncConnectionMode('realtime');
      return;
    }
    // 后续开关变更做 300ms 防抖，避免用户连点叠加出多轮全量重连
    if (realtimeSyncTimer) clearTimeout(realtimeSyncTimer);
    realtimeSyncTimer = setTimeout(() => {
      realtimeSyncTimer = null;
      syncConnectionMode('realtime');
    }, 300);
  },
  { immediate: true },
);

// ============================================================
// 6. Lifecycle
// ============================================================
onMounted(async () => {
  try {
    // isLarge 已为 true 说明 Teleport 已激活，不修改 target 避免双重渲染
    if (isLarge.value) return;
    // 从组件 DOM 位置向上遍历找目标容器，转 ID 选择器确保可靠定位
    if (teleportTarget.value && teleportTarget.value !== 'body') {
      const el = modalRef.value?.closest(
        teleportTarget.value,
      ) as HTMLElement | null;

      if (el) {
        if (!el.id)
          el.id = `tp_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}`;
        teleportTarget.value = `#${el.id}`;
      }
    }
  } catch (error) {
    console.log(error);
  }
});

onBeforeUnmount(() => {
  document.removeEventListener('keydown', closeLargeOnEsc);
  if (realtimeSyncTimer) {
    clearTimeout(realtimeSyncTimer);
    realtimeSyncTimer = null;
  }
});

// ============================================================
// 13. Expose
// ============================================================
defineExpose({
  handleHoverRefreshSuccess,
  refreshSuccess,
  reloadDeviceAppList: loadDeviceAppList,
  /** 外部（投屏列表双击 / 小卡放大）打开大屏 */
  openLarge,
  rotateScreen,
  scrcpyCustomizeFn,
  /** 外部（如矩阵卡片开机）驱动投屏过渡态：POWER_ON / RESTART / '' */
  setPowerTransition,
  /** 群控：向本机 ADB 投屏下发指令 / 读取视频尺寸 / 向主控云机注入输入 */
  getGroupAdbVideoSize,
  injectGroupAdbInput,
  injectGroupCloudInput,
  /** 截图到电脑：返回当前画面 PNG Blob（云机 / 真机 / 从控统一入口） */
  captureScreenshot,
  /** 截图到电脑：返回本设备截图文件名（芯片名-序号-IP） */
  getScreenshotName,
});
</script>

<template>
  <div
    class="scrcpy-container"
    :class="{ zIndex: isLarge }"
    :style="{
      height: `${smallScreenDisplaySize.height + widthSmallChromeHeight}px`,
      width: `${smallFrameWidth}px`,
    }"
  >
    <div
      v-show="isLarge && props.showOperatingPlaceholder"
      class="screen_casting"
      :style="{
        height: `${
          smallScreenDisplaySize.height + smallCardHeaderHeight + smallScreenPad
        }px`,
        top: `${smallHoverOffset}px`,
        width: `${smallFrameWidth + 1}px`,
      }"
    >
      <div class="text">{{ $t('scrcpy.operating') }}</div>
    </div>

    <div
      class="small-hover-wrap"
      :class="{ 'small-hover-wrap--enabled': !isLarge && props.isHeaderBtn }"
    >
      <HoverHeader
        v-if="!isLarge && props.isHeaderBtn"
        :device="device"
        :powering="!!activePowerTransition"
        @refresh-success="handleHoverRefreshSuccess"
        @option-after-device-status="handlesHoverOptionsAfterDeviceStatus"
        @power-transition="setPowerTransition"
      />
      <Teleport :to="teleportTarget" :disabled="!isLarge">
        <div
          ref="modalRef"
          v-drag-dialog
          class="gy-drag-modal"
          :class="{
            fixed: isLarge,
            'occupy-state': spectatingOccupied,
            'work-state': webAdbDevice.workState == 'busy',
          }"
          :style="
            isLarge
              ? {
                  width: `${largeEffectiveSwap ? widthLargeHeight : widthLarge}px`,
                  left: myPosition.left,
                  top: myPosition.top,
                  zIndex: activeZIndex,
                }
              : undefined
          "
          @click="openLarge"
          @mousedown.stop="focusLarge"
        >
          <!-- 机身侧面实体按键：右侧电源/音量、左侧一键（对齐 AndroidPhone，靠 overflow-clip-margin 探出机身） -->
          <div class="side-key side-key--power"></div>
          <div class="side-key side-key--volume"></div>
          <div class="side-key side-key--left"></div>

          <div
            v-if="!isLarge"
            class="header"
            :style="{ width: `${smallFrameWidth + 1}px` }"
          >
            <div
              class="header_inner"
              :class="{
                'is-offline': webAdbDevice.deviceStatus === 'OFFLINE',
              }"
            >
              <el-tooltip
                v-if="statusDotVisible"
                :content="webAdbDevice.riskTip"
                placement="top"
              >
                <span
                  class="status-circle"
                  :style="{ '--dot-color': webAdbDevice.riskColor }"
                  @click.stop
                ></span>
              </el-tooltip>
              <el-tooltip
                class="header-scrcpy-tooltip"
                placement="bottom-start"
                :show-after="300"
                popper-class="scrcpy-device-info-tooltip"
              >
                <template #content>
                  <DeviceInfoTooltipContent :rows="deviceInfoTooltipRows" />
                </template>
                <div class="header_device_tip_trigger">
                  <div
                    class="header_content"
                    style="max-width: 100%; min-width: 80px; width: 100%"
                  >
                    <div
                      v-if="!isEditAliases"
                      class="view"
                      :class="{ 'view--no-ip': !showDeviceIp }"
                      @click.stop
                      @dblclick.stop="aliasesDblClick"
                    >
                      <span
                        class="idx ellipsis"
                        :class="{ 'has-divider': showDeviceIp }"
                      >
                        {{
                          webAdbDevice.chipName && webAdbDevice.conIdx
                            ? `${webAdbDevice.chipName}-${webAdbDevice.conIdx}`
                            : webAdbDevice.deviceIdx
                        }}
                      </span>
                      <span v-show="showDeviceIp" class="ip-wrap">
                        <span
                          v-if="webAdbDevice.deviceIp"
                          class="ip-line ellipsis"
                          :title="webAdbDevice.deviceIp"
                          >{{ webAdbDevice.deviceIp }}</span
                        >
                        <span
                          v-if="
                            webAdbDevice.deviceAliases &&
                            webAdbDevice.deviceAliases !== '-'
                          "
                          class="ip-line ellipsis"
                          :title="webAdbDevice.deviceAliases"
                          >{{ webAdbDevice.deviceAliases }}</span
                        >
                      </span>
                    </div>
                    <div
                      v-else
                      class="device_aliases"
                      @click.stop
                      @mousedown.stop
                    >
                      <input
                        ref="inputRef"
                        v-model="deviceAliases"
                        maxlength="10"
                        @click.stop
                        @mousedown.stop
                        @blur="submitDeviceAliasesEdit"
                        @keydown.enter.prevent="submitDeviceAliasesEdit"
                        @keydown.esc.prevent="cancelDeviceAliasesEdit"
                      />
                    </div>
                  </div>
                </div>
              </el-tooltip>
              <div v-if="showCheckbox" class="check_box" @click.stop>
                <GroupRoleIcon
                  v-if="group"
                  :clickable="group.role === 'follower'"
                  :disabled="group.switching"
                  :role="group.role"
                  @click="group.onSwitchPrimary?.()"
                />
                <el-checkbox
                  :model-value="!!device.check"
                  @update:model-value="setDeviceCheck"
                />
              </div>
            </div>
          </div>

          <div
            v-else
            class="gy-drag-modal-header gy-drag-modal-drag"
            @click.stop
            :style="{
              width: `${
                isLarge
                  ? largeEffectiveSwap
                    ? widthLargeHeight
                    : widthLarge
                  : widthSmall
              }px`,
            }"
          >
            <div class="title" @click.stop>
              <span v-if="group" class="group-role-icon-wrap">
                <GroupRoleIcon
                  :clickable="group.role === 'follower'"
                  :disabled="group.switching"
                  :role="group.role"
                  @click="group.onSwitchPrimary?.()"
                />
              </span>
              <el-tooltip
                v-if="statusDotVisible"
                :content="webAdbDevice.riskTip"
                placement="top"
              >
                <span
                  class="status-circle status-circle--large"
                  :style="{ '--dot-color': webAdbDevice.riskColor }"
                  @click.stop
                ></span>
              </el-tooltip>
              <el-tooltip
                class="header-scrcpy-tooltip header-scrcpy-tooltip--large"
                placement="bottom-start"
                :show-after="300"
                popper-class="scrcpy-device-info-tooltip"
              >
                <template #content>
                  <DeviceInfoTooltipContent :rows="deviceInfoTooltipRows" />
                </template>
                <div class="title_device_tip_trigger">
                  <span
                    class="deviceIdx"
                    :class="{
                      'is-alias': headerAliasIsNickname,
                      'has-divider': showDeviceIp,
                    }"
                  >
                    {{ deviceAliasLabel(mergedDeviceForTooltip) }}
                  </span>
                </div>
              </el-tooltip>
            </div>

            <!-- IP：独占额头「中间列」，天然水平居中，且不占左右两侧宽度 -->
            <span v-if="showDeviceIp" class="deviceIp">{{
              webAdbDevice.deviceIp || '--'
            }}</span>

            <!-- 右列：验证码 / 更多 / 关闭（贴右，中列居中不受其宽度影响） -->
            <div class="header-actions">
              <!-- 验证码：依赖 ADB 连接，云机不展示 -->
              <div
                v-if="props.showRefreshCode && !isVmaosDevice"
                class="verification-code-row"
                @click.stop
              >
                <span class="verification-code-label">{{
                  $t('scrcpy.verificationCode')
                }}</span>
                <span
                  class="verification-code-value"
                  :class="{ 'is-empty': !qrCode }"
                >
                  {{ qrCode || $t('scrcpy.pleaseRefresh') }}
                </span>
                <el-tooltip :content="$t('scrcpy.refreshCode')" placement="top">
                  <el-icon
                    class="refresh-code-icon"
                    :class="{ 'is-loading': codeLoading }"
                    @click.stop="getQrCode"
                  >
                    <RefreshRight />
                  </el-icon>
                </el-tooltip>
              </div>

              <!-- 右上角「更多」：云机可用文件管理 / HD；直播管理与相机二维码等为 ADB 专属不展示 -->
              <el-dropdown
                v-if="props.showDropdownTab && isVmaosDevice"
                ref="dropdownRef"
                trigger="click"
                :hide-on-click="false"
                placement="bottom-end"
                popper-class="scrcpy-large-op-dropdown"
              >
                <span class="op_trigger" @click.stop>
                  <AppIcon name="icon-more" class="iconfont icon" />
                </span>
                <template #dropdown>
                  <DropdownMoreMenu
                    :app-list="[]"
                    :btn-list-menu="btnListMenu"
                    :camera-qr-page-url="cameraQrPageUrl"
                    :device="webAdbDevice"
                    :filter-options="props.filterOptions"
                    :show-file-manager="props.showFileManager"
                    :show-h-d="props.showHD"
                    :show-live-manage="false"
                    @hd-click="setScrcpyHD(true)"
                    @open-app="openAppShortcut"
                    @refresh-camera-qr="refreshCameraQrPageUrl"
                    @rotate-screen="handleRotateScreen"
                    @tool-click="handleMoreToolClick"
                  />
                </template>
              </el-dropdown>

              <!-- 右上角「更多」：HD / 直播 / 文件管理 / 截图等均为 ADB 专属，云机不展示 -->
              <el-dropdown
                v-if="props.showDropdownTab && !isVmaosDevice"
                ref="dropdownRef"
                trigger="click"
                :hide-on-click="false"
                placement="bottom-end"
                popper-class="scrcpy-large-op-dropdown"
              >
                <span class="op_trigger" @click.stop>
                  <AppIcon name="icon-more" class="iconfont icon" />
                </span>
                <template #dropdown>
                  <DropdownMoreMenu
                    :app-list="appList"
                    :btn-list-menu="btnListMenu"
                    :camera-qr-page-url="cameraQrPageUrl"
                    :device="webAdbDevice"
                    :filter-options="props.filterOptions"
                    :show-file-manager="props.showFileManager"
                    :show-h-d="props.showHD"
                    :show-live-manage="
                      props.showLiveManage &&
                      deviceDetailInfo.chipCode === 'AIBOX_L02'
                    "
                    @hd-click="setScrcpyHD(true)"
                    @open-app="openAppShortcut"
                    @refresh-camera-qr="refreshCameraQrPageUrl"
                    @rotate-screen="handleRotateScreen"
                    @tool-click="handleMoreToolClick"
                  />
                </template>
              </el-dropdown>

              <el-icon
                class="close"
                :size="22"
                @mousedown.stop
                @click.stop="closeLarge"
              >
                <Close />
              </el-icon>
            </div>
          </div>

          <div
            class="gy-drag-modal-body"
            :class="{ 'gy-drag-modal-body--large': isLarge }"
            :style="{
              width: `${
                isLarge
                  ? largeEffectiveSwap
                    ? widthLargeHeight
                    : widthLarge
                  : smallFrameWidth
              }px`,
            }"
          >
            <div class="relative" :style="relativeContainerStyle">
              <div
                class="scrcpy_box"
                :style="{
                  height: `${
                    isLarge
                      ? largeScreenBoxSize.height
                      : smallScreenBoxSize.height
                  }px`,
                  width: `${
                    isLarge
                      ? largeScreenBoxSize.width
                      : smallScreenBoxSize.width
                  }px`,
                  transform: screenRotation
                    ? `translate(-50%, -50%) rotate(${screenRotation}deg)`
                    : 'translate(-50%, -50%)',
                }"
              >
                <!--
                  双通道播放器：挂载条件（deviceId / 在线 / 无过渡态）只写一次，
                  分支只判定通道类型，避免在 Vmaos / WebAdb 两处重复维护同一组条件。
                -->
                <template v-if="isGroupFollower">
                  <div class="group-follower-pane">
                    <GroupFollowerPreview
                      ref="followerRef"
                      fill
                      :large="isLarge"
                      :alt="`${$t('scrcpy.follower')} ${device?.deviceNum ?? device?.deviceId ?? ''}`"
                      :real-time="isLarge ? true : realTimeScrcpy"
                      :url="group?.previewUrl"
                      @aspect-ratio-change="handleAspectRatioChange"
                      @renew="group?.onRenewPreview?.()"
                    />
                  </div>
                </template>
                <template v-else-if="canMountViewer">
                  <Vmaos
                    v-if="isVmaosDevice"
                    :key="webAdbKey"
                    ref="vmaosRef"
                    :device="webAdbDevice"
                    :group-forward="isGroupPrimary ? group?.forward : undefined"
                    :manual-ticket="
                      isGroupPrimary ? group?.manualTicket : undefined
                    "
                    :readonly="!isLarge && !allowSmallControl"
                    :real-time="
                      isLarge || isGroupPrimary ? true : realTimeScrcpy
                    "
                    :keep-alive-session="keepAliveSession"
                    :rotation="screenRotation"
                    :large-screen="isLarge"
                    @aspect-ratio-change="handleAspectRatioChange"
                    @connection-state="handleVmaosStateChange"
                  />
                  <WebAdb
                    v-else
                    :real-time-scrcpy="isLarge ? true : realTimeScrcpy"
                    :key="webAdbKey"
                    ref="webAdbRef"
                    :device="webAdbDevice"
                    :large-screen="isLarge"
                    :auto-go-url="props.autoGoUrl"
                    embedded
                    @message-sent="handleMessageSent"
                    @aspect-ratio-change="handleAspectRatioChange"
                    @spectating-change="handleSpectatingChange"
                  />
                </template>
                <div v-else class="scrcpy-placeholder">
                  <div
                    class="loading-container loading-container--small-card"
                    :class="{ 'loading-container--large-card': isLarge }"
                  >
                    <div
                      class="loading-spinner"
                      v-show="placeholderLoadingVisible"
                    ></div>
                    <div class="loading-text">{{ placeholderText }}</div>
                  </div>
                </div>
                <!--
                  小屏遮罩：真机 / 云机统一一层，保证两边的压暗观感一致。
                  云机在遮罩之下还有自身的只读遮罩（透明，仅拦截输入），两者不叠加变色；
                  群控从控展示的是静态预览，不加
                -->
                <div
                  v-if="!isGroupFollower && !allowSmallControl && !isLarge"
                  class="mask"
                ></div>
              </div>
            </div>
            <div
              v-if="isLarge && effectiveShowOperationTab"
              class="device-control-bar-wrap"
              @click.stop
            >
              <DeviceOperateButton
                :mode="isVmaosDevice ? 'vmaos' : 'adb'"
                @press-key="handlePressKey"
              />
            </div>
          </div>
        </div>
      </Teleport>
    </div>
  </div>
</template>

<style lang="scss" scoped>
@use './css/index.scss';
</style>

<style lang="scss">
@use './css/index.global.scss';
</style>

<style lang="scss" scoped>
.group-follower-pane {
  position: absolute;
  inset: 0;
  background: #000;
}

.group-role-icon-wrap {
  display: inline-flex;
  flex: none;
  align-items: center;
  margin-right: 6px;
}
</style>
