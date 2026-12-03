<script setup lang="ts">
import {
  computed,
  nextTick,
  onActivated,
  onBeforeUnmount,
  onDeactivated,
  onMounted,
  provide,
  ref,
  watch,
} from 'vue';

import { $t } from '@vben/locales';

import { ChannelDataType } from '@vmaos/webrtc-sdk';
import { ElMessage } from 'element-plus';
import Sortable from 'sortablejs';

import LiteScreen from '#/components/LiteScreen/index.vue';
import ScrcpyAll from '#/components/Scrcpy/WebAdb/index.vue';
import { resolveViewerKind } from '#/components/Scrcpy/WebAdb/utils/viewer-kind';
import { useGroupSession } from '#/composables/useGroupSession';
import { useProjectionMatrixStore } from '#/store';
import {
  batchRunCloudAction,
  resolveCloudDeviceId,
} from '#/utils/cloud-script';
import { translateAdbToCloud, translateCloudToAdb } from '#/utils/group-input';
import {
  captureGroupScreenshots,
  isScreenshotToComputerOp,
} from '#/utils/scrcpy-screenshot';

const props = withDefaults(
  defineProps<{
    deviceList?: any[] | null;
    enableSelection?: boolean;
    widthLarge?: number | string;
    widthSmall?: number | string;
  }>(),
  {
    deviceList: null,
    enableSelection: true,
    widthLarge: 390,
    widthSmall: 134,
  },
);

const projectionStore = useProjectionMatrixStore();
const scrcpyRefs = ref<Record<string, any>>({});
const listRootRef = ref<HTMLElement | null>(null);
let sortableInstance: InstanceType<typeof Sortable> | null = null;

/** 仅投屏矩阵 pinia 列表可排序；父组件传入 deviceList 时不改写顺序 */
const canReorder = computed(() => props.deviceList == null);

function isLargePreview(row: Record<string, any>) {
  return (
    row.deviceId != null && projectionStore.largeDeviceIds.has(row.deviceId)
  );
}

const checkDeviceList = computed({
  get: () => projectionStore.checkDeviceList,
  set: (val) => {
    projectionStore.checkDeviceList = val || [];
  },
});
const checkDeviceID = computed({
  get: () => projectionStore.checkDeviceID,
  set: (val) => {
    projectionStore.checkDeviceID = val || [];
  },
});

const displayList = computed(() => {
  const list =
    props.deviceList && props.deviceList.length >= 0
      ? props.deviceList
      : checkDeviceList.value;
  // 按 deviceId 去重，防止同一设备渲染多个 ScrcpyAll
  const seen = new Set<string>();
  return list.filter((item: any) => {
    const key = String(item?.deviceId ?? item?.deviceIp ?? '');
    if (!key || seen.has(key)) return false;
    seen.add(key);
    return true;
  });
});

const realTimeScrcpy = computed({
  get: () => projectionStore.realTimeScrcpy,
  set: (val) => {
    projectionStore.realTimeScrcpy = !!val;
  },
});

// ── 云机自动群控 ──
const groupSession = useGroupSession();
const groupFallback = ref(false);

/**
 * 多台大屏同时打开时暂停群控（与 ADB 大屏互控的既有口径一致）。
 *
 * 只停止输入同步：主控画面与从控预览保留，关闭多余大屏后自动恢复，无需重新取票。
 */
const groupMuted = computed(() => projectionStore.scrcpyRows.length > 1);
watch(groupMuted, (muted) => groupSession.setForwardEnabled(!muted), {
  immediate: true,
});
const GROUP_SYNC_DEBOUNCE_MS = 400;
let groupSyncTimer: ReturnType<typeof setTimeout> | undefined;
/** 同步序号：后发的同步会让先发的结果失效，避免旧失败结果把新会话标记为回退 */
let groupSyncGeneration = 0;

/**
 * Lite：除云机（WebRTC）以外的设备都用 adb 投屏小窗——本机 USB/局域网真机直接用序列号，
 * ARM 服务器上的设备由后端 adb connect <设备IP>:5555 后截图/操作；不再走原来依赖服务器端视频服务的 WebAdb 播放器。
 */
function isLiteRow(row: Record<string, any>) {
  return resolveViewerKind({ ...row?._slot, ...row }) !== 'vmaos';
}

/** 矩阵行可能把云机标记放在 _slot 里，这里统一取值 */
function isCloudRow(row: Record<string, any>) {
  return (
    resolveViewerKind({
      ...row?._slot,
      ...row,
    }) === 'vmaos'
  );
}

/** 云机是否在线：离线/异常/启动中的设备无法被群控接管，也不应参与取票 */
function isCloudRowOnline(row: Record<string, any>) {
  const slot = row?._slot ?? {};
  const raw =
    row?.deviceStatus ??
    slot.deviceStatus ??
    slot.effectiveStatus ??
    slot.runtime;
  // 接口的 runtime 可能返回 { runtime: 'ONLINE' } 结构，需先解包
  const status =
    raw && typeof raw === 'object'
      ? String(raw.runtime ?? '')
      : String(raw ?? '');
  return status.toUpperCase() === 'ONLINE';
}

/** 列表中的云机（按列表顺序）；仅在线云机参与群控与群控票据申请 */
const cloudDeviceIds = computed(() =>
  displayList.value
    .filter(
      (item: any) =>
        item.deviceId && isCloudRow(item) && isCloudRowOnline(item),
    )
    .map((item: any) => String(item.deviceId)),
);

/** 勾选中的云机：决定「参与同步」，不决定是否成为群控成员 */
const checkedCloudIds = computed(() =>
  displayList.value
    .filter((item: any) => item.deviceId && isCloudRow(item) && item.check)
    .map((item: any) => String(item.deviceId)),
);

/**
 * 云机群控成员 = 列表中的全部云机（≥2 台成组）。
 *
 * 成员都会被群控接管并展示截图预览；是否参与同步（建立从控通道）由勾选决定，
 * 与官方示例的 selected / participants 分层保持一致。
 */
const groupMemberIds = computed(() => cloudDeviceIds.value);

/** 成员集合，供 pending 判定与参与者过滤使用 */
const groupMemberIdSet = computed(() => new Set(groupMemberIds.value));

/**
 * 群控同步 key：成员变化触发整体重建，勾选变化只增量更新参与同步。
 * 使用稳定字符串避免设备状态刷新触发无意义重建。
 */
const groupSyncKey = computed(
  () => `${groupMemberIds.value.join(',')}|${checkedCloudIds.value.join(',')}`,
);

/** 大屏中的云机（统一转字符串，按列表顺序） */
const largeCloudIds = computed(() => {
  const large = new Set([...projectionStore.largeDeviceIds].map(String));
  return cloudDeviceIds.value.filter((id) => large.has(id));
});

/** 大屏云机集合的稳定 key，用于侦听「小屏 → 大屏」 */
const largeCloudIdKey = computed(() => largeCloudIds.value.join(','));

/**
 * 最近一次从小屏放大到大屏的云机。
 *
 * 放大即代表要操作它，因此它应优先接管主控；记录 hint 是为了在切换窗口内
 * 再次放大另一台时，由 syncGroup 接管的是「最近放大的那台」而不是列表首台。
 */
const largePrimaryHint = ref('');

/** 云机卡片是否应由群控接管（失败后回退单控） */
const groupInProgress = computed(
  () => groupMemberIds.value.length >= 2 && !groupFallback.value,
);

/** 参与云机互转的 ADB 设备：勾选 或 已放大，未勾选的小屏不参与 */
const adbRows = computed(() =>
  displayList.value.filter((item: any) => {
    if (!item.deviceId || isCloudRow(item)) return false;
    return !!item.check || projectionStore.largeDeviceIds.has(item.deviceId);
  }),
);

/** 参与互转的 ADB IP 集合：用于过滤「未被勾选的小屏」误触发的输入 */
const adbTargetIps = computed(
  () =>
    new Set(
      adbRows.value
        .map((item: any) => item.deviceIp)
        .filter((ip: unknown): ip is string => typeof ip === 'string' && !!ip),
    ),
);

/** 云机 ↔ ADB 互转失败时的日志节流 */
const BRIDGE_LOG_INTERVAL_MS = 500;
let lastCloudToAdbLog = 0;
let lastAdbToCloudLog = 0;
/** 最近一次云机触摸点（0~1），云机滚轮没有坐标时用它落点 */
let lastCloudPoint: undefined | { x: number; y: number };
/** ADB 来源的输入注入云机时置位，避免再镜像回 ADB 形成回环 */
let suppressAdbMirror = 0;

function logCloudToAdbUnsupported(type: string, reason: string) {
  const now = Date.now();
  if (now - lastCloudToAdbLog < BRIDGE_LOG_INTERVAL_MS) return;
  lastCloudToAdbLog = now;
  console.warn('[GroupControl] 云机输入 ADB 暂不支持，已暂存', {
    reason,
    targets: adbRows.value.map((item: any) => String(item.deviceId)),
    type,
  });
}

function logAdbToCloudUnsupported(
  payload: Record<string, any>,
  reason: string,
) {
  const now = Date.now();
  if (now - lastAdbToCloudLog < BRIDGE_LOG_INTERVAL_MS) return;
  lastAdbToCloudLog = now;
  console.warn('[GroupControl] ADB 输入云机暂不支持，已暂存', {
    deviceIp: payload?.deviceIp,
    params: payload?.params,
    reason,
    targets: [
      ...(groupSession.mainDeviceId.value
        ? [groupSession.mainDeviceId.value]
        : []),
      ...(groupSession.bundle.value?.followers
        .map((item) => item.deviceId)
        .filter((id): id is string => !!id) ?? []),
    ],
    type: payload?.type,
  });
}

/** 云机主控输入：先同步云机从控，再翻译成 ADB 指令下发给列表内 ADB 设备 */
function forwardCloudInput(type: ChannelDataType, data: unknown) {
  if (!groupSession.forwardEnabled.value) return;
  groupSession.forwardToFollowers(type, data);
  if (suppressAdbMirror > 0) return;

  const rows = adbRows.value;
  if (rows.length === 0) return;

  if (type === ChannelDataType.ClickData) {
    const x = Number((data as any)?.x);
    const y = Number((data as any)?.y);
    if (Number.isFinite(x) && Number.isFinite(y)) lastCloudPoint = { x, y };
  }

  for (const row of rows) {
    const scrcpy = scrcpyRefs.value[String(row.deviceId)];
    if (!scrcpy?.injectGroupAdbInput) continue;
    const size = scrcpy.getGroupAdbVideoSize?.();
    // 视频尺寸未知（尚未收到配置帧）时下发会落在 (0,0)，跳过
    if (!size?.width || !size?.height) continue;
    const result = translateCloudToAdb(type, data, size, lastCloudPoint);
    if (result.kind === 'ignore') continue;
    if (result.kind === 'unsupported') {
      logCloudToAdbUnsupported(String(type), result.reason);
      return;
    }
    for (const message of result.messages) {
      scrcpy.injectGroupAdbInput(message.type, message.params);
    }
  }
}

/** ADB 输入：翻译成云机输入注入主控，由主控再同步给云机从控 */
function forwardAdbInput(payload: {
  deviceIp?: string;
  params?: Record<string, any>;
  type?: number | string;
}) {
  if (!groupSession.forwardEnabled.value) return;
  const mainId = groupSession.mainDeviceId.value;
  if (!mainId) return;
  // 只接受勾选 / 已放大的 ADB 设备作为输入源，避免未勾选小屏误控云机
  if (!payload?.deviceIp || !adbTargetIps.value.has(payload.deviceIp)) return;
  const scrcpy = scrcpyRefs.value[mainId];
  if (!scrcpy?.injectGroupCloudInput) return;

  const result = translateAdbToCloud(payload?.type, payload?.params);
  if (result.kind === 'ignore') return;
  if (result.kind === 'unsupported') {
    logAdbToCloudUnsupported(payload, result.reason);
    return;
  }

  suppressAdbMirror += 1;
  try {
    scrcpy.injectGroupCloudInput(result.type, result.data);
  } finally {
    suppressAdbMirror -= 1;
  }
}

function sameDeviceSet(a: string[], b: string[]) {
  if (a.length !== b.length) return false;
  const set = new Set(a);
  return b.every((id) => set.has(id));
}

async function syncGroup() {
  const mine = ++groupSyncGeneration;
  const ids = [...groupMemberIds.value];
  if (ids.length < 2) {
    groupSession.disconnect();
    return;
  }

  const currentMain = groupSession.mainDeviceId.value;
  // 上次的主控：长时间离开被释放后重连时优先恢复，避免回落到列表第一台
  const storedPrimary = String(projectionStore.lastPrimaryDeviceId || '');
  // 「最近放大」的那台优先于列表顺序
  const hintPrimary =
    largePrimaryHint.value &&
    largeCloudIds.value.includes(largePrimaryHint.value) &&
    ids.includes(largePrimaryHint.value)
      ? largePrimaryHint.value
      : '';
  // 大屏云机优先做主控：小屏转大屏后需要自动接管；
  // 没有大屏云机时保留仍在成员中的原主控
  const preferred =
    hintPrimary ||
    (storedPrimary && ids.includes(storedPrimary)
      ? storedPrimary
      : largeCloudIds.value.find((id) => ids.includes(id)));
  let primaryId =
    preferred ??
    (currentMain && ids.includes(currentMain) ? currentMain : ids[0]);
  if (!primaryId) {
    groupSession.disconnect();
    return;
  }

  // 勾选的云机（按列表顺序）
  const checkedIds = checkedCloudIds.value.filter((id) => ids.includes(id));
  // 主控未勾选时让位：由第一个勾选的云机接管（首次建组同样适用）
  const primaryRow = displayList.value.find(
    (item: any) => String(item.deviceId) === String(primaryId),
  );
  const nextPrimary = checkedIds[0];
  if (!primaryRow?.check && nextPrimary) {
    primaryId = nextPrimary;
  }

  // 参与同步的设备 = 主控 + 勾选的云机；未勾选的原主控随之退出参与者。
  // 主控始终参与同步，但勾选状态只反映用户的选择，不默认补勾。
  const participants = [...new Set([primaryId, ...checkedIds])].filter((id) =>
    ids.includes(id),
  );

  // 主控不变时只做增量更新：追加/删除设备不会重建主控，也不会让其他设备重新连线或刷新预览
  if (currentMain && currentMain === primaryId) {
    const currentFollowers = groupSession.participantIds.value.filter(
      (id) => id !== primaryId,
    );
    const nextFollowers = participants.filter((id) => id !== primaryId);
    const membersUnchanged = sameDeviceSet(groupSession.memberIds.value, ids);
    if (membersUnchanged && sameDeviceSet(currentFollowers, nextFollowers)) {
      return;
    }

    const updated = await groupSession.updateGroup(ids, participants);
    if (mine !== groupSyncGeneration) return;
    if (updated) return;
    // 旧会话仍可用时保持现状，等下次变更再重试，避免为了单台设备整组重连
    if (groupSession.bundle.value) return;
  }

  groupFallback.value = false;
  // 主控从非大屏云机切到大屏云机时保留旧预览，避免从控闪白
  const connected = await groupSession.connect(ids, primaryId, {
    keepPreviews: true,
    participantIds: participants,
  });
  // 期间又触发了新的同步：旧结果作废，避免把新会话误标为回退
  if (mine !== groupSyncGeneration) return;
  if (!connected) groupFallback.value = true;
}

function scheduleGroupSync() {
  if (groupSyncTimer) clearTimeout(groupSyncTimer);
  groupSyncTimer = setTimeout(() => {
    groupSyncTimer = undefined;
    void syncGroup();
  }, GROUP_SYNC_DEBOUNCE_MS);
}

watch(groupSyncKey, scheduleGroupSync, { immediate: true });

/** 记录当前主控，供长时间离开被释放后重连时恢复；主控不变不会触发写入 */
watch(
  () => groupSession.mainDeviceId.value,
  (deviceId) => {
    if (deviceId) projectionStore.lastPrimaryDeviceId = String(deviceId);
  },
  { immediate: true },
);

onActivated(() => {
  // 保活模式：切回来时会话通常仍然有效，syncGroup 检测到成员/主控未变会直接 no-op
  scheduleGroupSync();
});

onDeactivated(() => {
  // 只取消待执行的同步，会话本身保留：短时切 Tab 回来不重连。
  // 真正释放由组件卸载时 useGroupSession 的 onScopeDispose 负责。
  if (groupSyncTimer) {
    clearTimeout(groupSyncTimer);
    groupSyncTimer = undefined;
  }
});

/** 切换主控进行中：禁用切换入口，避免重复取票 */
const switchingPrimary = ref(false);

async function handleSwitchPrimary(deviceId: string) {
  if (switchingPrimary.value || groupSession.connecting.value) return;
  if (groupSession.roleOf(deviceId) !== 'follower') return;

  switchingPrimary.value = true;
  let switched = false;
  try {
    switched = await groupSession.switchPrimary(deviceId);
  } finally {
    // 只在取票/建连期间占用「切换中」；就绪校验改为后台执行，
    // 否则从控 ready 事件迟迟不到会让入口一直不可点，明显长于实际重连耗时
    switchingPrimary.value = false;
  }
  if (!switched) {
    // 会话已释放且无法恢复：回退单控，避免整组云机卡在 pending
    if (!groupSession.bundle.value) {
      groupFallback.value = true;
      ElMessage.error($t('projectionMatrix.btnOptions.switchPrimaryFailed'));
      return;
    }
    ElMessage.error(
      groupSession.error.value
        ? $t('projectionMatrix.btnOptions.switchPrimaryFailedWithReason', {
            reason: groupSession.error.value,
          })
        : $t('projectionMatrix.btnOptions.switchPrimaryFailedRollback'),
    );
    return;
  }
  // 切换完成后由 syncGroup 重新计算参与者，勾选状态保持用户原样
  void groupSession
    .waitUntilReady({ followers: false, timeoutMs: 15_000 })
    .then((ready) => {
      if (!ready) {
        console.warn('[GroupControl] 主控切换后等待画面就绪超时');
      }
    });
}

function adbGroupForwardOf(item: Record<string, any>) {
  if (isCloudRow(item) || !groupInProgress.value) return undefined;
  // 只有勾选 / 已放大的 ADB 设备才作为互转输入源
  const active =
    !!item.check || projectionStore.largeDeviceIds.has(item.deviceId);
  return active ? forwardAdbInput : undefined;
}

/** 切换进行中：取票/建连期间禁用从控卡片上的切换入口 */
const switchPending = computed(
  () => switchingPrimary.value || groupSession.connecting.value,
);

/**
 * 云机小屏 → 大屏时自动接管主控。
 *
 * 已建立的群控走 handleSwitchPrimary（保留旧预览、失败回滚并提示）；
 * 群控尚未建立或正在连接时交给 syncGroup 的主控优选逻辑在重连时接管。
 */
watch(largeCloudIdKey, (key, prevKey) => {
  // 首次求值（prevKey 为 undefined）交给 groupSyncKey 的 initial sync 处理；
  // 已回退单控时不因大屏切换重新拉起群控
  if (prevKey === undefined || groupFallback.value) return;
  const prev = new Set(prevKey ? prevKey.split(',') : []);
  const entered = key.split(',').find((id) => id && !prev.has(id));
  if (!entered) return;
  // 放大即代表要操作它，记为「最近放大」的目标，供 syncGroup 接管时优先使用
  largePrimaryHint.value = entered;

  const role = groupSession.roleOf(entered);
  // 该云机本来就是主控，无需切换
  if (role === 'primary') return;
  if (role === 'follower' && !switchPending.value) {
    void handleSwitchPrimary(entered);
    return;
  }
  // 群控尚未建立或正在连接：交给 syncGroup 的主控优选逻辑在重连时接管
  scheduleGroupSync();
});

function groupOfRow(item: Record<string, any>) {
  const deviceId = String(item.deviceId);
  const role = groupSession.roleOf(deviceId);
  if (role === 'primary' && groupSession.mainTicket.value) {
    return {
      forward: forwardCloudInput,
      manualTicket: groupSession.mainTicket.value,
      onMainStateChange: groupSession.reportMainState,
      role: 'primary' as const,
    };
  }
  if (role === 'follower') {
    return {
      onRenewPreview: groupSession.renewPreviews,
      onSwitchPrimary: () => {
        void handleSwitchPrimary(deviceId);
      },
      previewUrl: groupSession.previewOf(deviceId),
      role: 'follower' as const,
      state: groupSession.stateOf(deviceId),
      // 多台大屏只暂停群控下发，切换主控仍可用（切换后依旧不转发）
      switching: switchPending.value,
    };
  }
  // 群控建立/切换期间不允许云机卡片回退成独立 WebRTC，避免重复占用设备；
  // 列表内云机都是群控成员，连接成功后再按「主控/从控（含未参与同步）」渲染
  if (
    groupInProgress.value &&
    isCloudRow(item) &&
    groupMemberIdSet.value.has(deviceId)
  ) {
    return {
      role: 'follower' as const,
      state: 'pending' as const,
      switching: true,
    };
  }
  // 兜底：云机设备固定展示云机 icon（单设备或群控未建立时，默认视为主控）
  if (isCloudRow(item) && groupMemberIdSet.value.has(deviceId)) {
    return {
      role: 'primary' as const,
    };
  }
  return undefined;
}

function clearSortDragCursor() {
  document.body.style.removeProperty('cursor');
  document.documentElement.style.removeProperty('cursor');
  document.body.classList.remove('scrcpy-list-sorting');
}

function normalizeDeviceId(id: unknown) {
  return id == null ? '' : String(id);
}

function syncOrderByIds(orderIds: string[]) {
  if (orderIds.length === 0) return false;

  const sourceList = [...checkDeviceList.value];
  const prevOrder = sourceList.map((row: any) =>
    normalizeDeviceId(row.deviceId),
  );
  const rowMap = new Map(
    sourceList.map((row: any) => [normalizeDeviceId(row.deviceId), row]),
  );
  const nextList = orderIds
    .map((id) => rowMap.get(id))
    .filter(Boolean) as any[];
  if (nextList.length !== sourceList.length) return false;
  if (prevOrder.join(',') === orderIds.join(',')) return false;

  checkDeviceList.value = nextList;
  checkDeviceID.value = nextList
    .map((row: any) => row.deviceId)
    .filter((id: any) => id != null);
  return true;
}

function getDomOrderIds(container: HTMLElement) {
  return [...container.children]
    .filter((node) =>
      (node as HTMLElement).classList.contains('scrcpy_sort_item'),
    )
    .map((node) => normalizeDeviceId((node as HTMLElement).dataset.deviceId))
    .filter((id) => id !== '');
}

function bindSortable() {
  sortableInstance?.destroy();
  sortableInstance = null;
  const el = listRootRef.value;
  if (!canReorder.value || !el || displayList.value.length === 0) return;

  sortableInstance = Sortable.create(el, {
    animation: 150,
    draggable: '.scrcpy_sort_item',
    dataIdAttr: 'data-device-id',
    dragClass: 'scrcpy-sort-drag',
    ghostClass: 'scrcpy-sort-ghost',
    filter:
      '.scrcpy_item--large, .check_box, .el-checkbox, .mask, .device_aliases, .device_aliases input',
    // 仅小屏 .header 触发排序；大屏无 .header，且 .scrcpy_item--large 已 filter
    handle: '.header',
    // true 会在 filter 命中时阻止默认行为，导致别名 input 无法聚焦/输入
    preventOnFilter: false,
    onStart() {
      document.body.classList.add('scrcpy-list-sorting');
    },
    onEnd() {
      clearSortDragCursor();
      const idsFromSortable = sortableInstance?.toArray() || [];
      const synced =
        syncOrderByIds(idsFromSortable.map((id) => normalizeDeviceId(id))) ||
        syncOrderByIds(getDomOrderIds(el));
      if (!synced) return;
      // Sortable 已改 DOM，Vue 重排后需重建实例，避免索引与视图错位
      nextTick(bindSortable);
    },
  });
}

onMounted(() => nextTick(bindSortable));
watch(
  () => displayList.value.map((row: any) => row?.deviceId).join(','),
  () => nextTick(bindSortable),
  { flush: 'post' },
);

onBeforeUnmount(() => {
  sortableInstance?.destroy();
  sortableInstance = null;
  clearSortDragCursor();
  if (groupSyncTimer) {
    clearTimeout(groupSyncTimer);
    groupSyncTimer = undefined;
  }
});

/** 与 BtnOptions `checkedIds` 一致 */
function resolveProjectionCheckedDeviceIds() {
  return checkDeviceList.value
    .filter(
      (el: any) =>
        el.check ||
        (el.deviceId != null &&
          projectionStore.largeDeviceIds.has(String(el.deviceId))),
    )
    .map((el: any) => el.deviceId)
    .filter((id: any) => id !== undefined && id !== null);
}

function setScrcpyRef(deviceId: number | string, el: any) {
  if (!deviceId) return;
  const key = String(deviceId);
  if (el) {
    scrcpyRefs.value[key] = el;
  } else {
    delete scrcpyRefs.value[key];
  }
}

/**
 * 群控统一入口：
 * - 云机：收集所有云机 deviceIds → 一次 batchRunCloudScript（底层调 postDeviceCloudPhoneScriptApi，接口本身支持数组批量）
 * - 真机：各自 WebSocket 下发（底层 spawnWaitText 不支持批量，只能逐个）
 * 两者互不影响，混合群控（云机+真机）天然支持。
 */
async function setScropt(params: Record<string, any>) {
  const op = String(params.operation ?? '');

  // 截图到电脑：纯前端截取各设备投屏画面，统一打包 ZIP（云机 / 真机同一套逻辑）
  if (isScreenshotToComputerOp(op)) {
    const targets = displayList.value
      .filter(
        (el: any) =>
          props.deviceList ||
          el.check ||
          projectionStore.largeDeviceIds.has(el.deviceId),
      )
      .map((el: any) => ({
        deviceId: el.deviceId,
        name: String(el.deviceName ?? el.deviceNum ?? el.deviceId),
      }));
    const result = await captureGroupScreenshots(
      targets,
      (deviceId) => scrcpyRefs.value[String(deviceId)],
    );
    if (!result.downloaded) {
      ElMessage.warning($t('scrcpy.screenshotFailed'));
    } else if (result.failed.length > 0) {
      ElMessage.warning(
        $t('scrcpy.groupScreenshotFailed', {
          count: result.failed.length,
          names: `${result.failed.slice(0, 3).join(', ')}${result.failed.length > 3 ? '...' : ''}`,
        }),
      );
    }
    return;
  }

  const cloudDevIds: string[] = [];
  const realDevices: typeof displayList.value = [];
  const failedNames: string[] = [];

  // ① 分拣：云机 vs 真机
  for (const el of displayList.value) {
    const needRun = props.deviceList
      ? true
      : el.check || projectionStore.largeDeviceIds.has(el.deviceId);
    if (!needRun) continue;

    const viewer = resolveViewerKind({ ...el, ...(el._slot ?? {}) });
    if (viewer === 'vmaos') {
      const id = resolveCloudDeviceId(el);
      if (id) cloudDevIds.push(String(id));
      else failedNames.push(el.deviceName || el.deviceId || String(el));
    } else {
      realDevices.push(el);
    }
  }

  // ② 云机 / 真机 并行执行（Promise.allSettled），互不等待
  const cloudPromise =
    cloudDevIds.length > 0
      ? batchRunCloudAction(cloudDevIds, op, params).catch((err) => {
          // batchRunCloudAction 内部已吞掉错误返回 { error }，理论上不会 throw
          console.error(`[群控] 云机批量请求异常 (${op}):`, err);
          return null;
        })
      : Promise.resolve(null);

  const realPromise =
    realDevices.length > 0
      ? (async () => {
          for (const el of realDevices) {
            const scrcpy = scrcpyRefs.value[String(el.deviceId)];
            if (scrcpy && typeof scrcpy.scrcpyCustomizeFn === 'function') {
              try {
                // 打标：内层 runByName 见到该标记就不再回到群控入口，避免递归
                await scrcpy.scrcpyCustomizeFn(op, {
                  ...params,
                  __cloudGroupBatch: true,
                });
              } catch (err) {
                failedNames.push(el.deviceName || el.deviceId || String(el));
                console.error(`[群控] 真机 ${el.deviceId} 操作失败:`, err);
              }
            }
          }
        })()
      : Promise.resolve();

  const [cloudResult] = await Promise.all([cloudPromise, realPromise]);

  // ③ 云机失败汇总（按 deviceId 匹配回原始设备名）
  if (cloudDevIds.length > 0) {
    if (!cloudResult) {
      // 请求整体失败
      failedNames.push(
        ...cloudDevIds.map((id) => {
          const d = displayList.value.find(
            (x) => resolveCloudDeviceId(x) === id,
          );
          return d?.deviceName || id;
        }),
      );
    } else if (cloudResult.successCount === 0 && cloudDevIds.length > 0) {
      // 无对应云机实现（APK 安装、物理按键等），全部算跳过——不进 failedNames
      console.warn(`[群控] 操作 ${op} 无云机实现，跳过 ${cloudDevIds.length} 台云机`);
    } else {
      for (const item of cloudResult.deviceResults) {
        if (
          item.success === false ||
          item.status === -1 ||
          item.status === -2 ||
          item.status === -3
        ) {
          const name =
            displayList.value.find(
              (d) => resolveCloudDeviceId(d) === item.deviceId,
            )?.deviceName ||
            item.deviceId ||
            String(item.phoneCode);
          failedNames.push(name);
        }
      }
    }
  }

  // ④ 汇总提示
  if (failedNames.length > 0) {
    ElMessage.warning(
      $t('scrcpy.groupOperationFailed', {
        count: failedNames.length,
        names: `${failedNames.slice(0, 3).join(', ')}${failedNames.length > 3 ? '...' : ''}`,
      }),
    );
  }
}

/**
 * 群控：给大屏内层组件（WebAdb）提供"按勾选设备批量下发"的入口。
 * 底部控制条齿轮等单设备按钮在群控勾选多台时，交由这里统一批量执行
 * （云机一次 script 接口，真机逐个）。
 * 勾选不超过 1 台时返回 false，内层继续走自己的单设备逻辑。
 */
provide(
  'groupSetScroptHandler',
  async (name: string, params: Record<string, any> = {}) => {
    const selected = displayList.value.filter(
      (el: any) => el.check || projectionStore.largeDeviceIds.has(el.deviceId),
    );
    if (selected.length <= 1) return false;
    await setScropt({ ...params, operation: name });
    return true;
  },
);

/**
 * 「设备旋转」（纯 CSS 旋转画面）的群控入口：勾选多台时与大屏一起统一旋转。
 * 与 batchRotateScreen 完全同一实现，只是多返回一个「是否已批量处理」的标记，
 * 供卡片内决定是否继续走本地单卡旋转。
 */
provide('groupRotateScreenHandler', () => {
  const targets = displayList.value.filter(
    (el: any) =>
      props.deviceList ||
      el.check ||
      projectionStore.largeDeviceIds.has(el.deviceId),
  );
  if (targets.length <= 1) return false;
  batchRotateScreen();
  return true;
});

function batchRotateScreen() {
  displayList.value.forEach((el: any) => {
    const needRun = props.deviceList
      ? true
      : el.check || projectionStore.largeDeviceIds.has(el.deviceId);
    if (!needRun) return;
    const scrcpy = scrcpyRefs.value[String(el.deviceId)];
    if (scrcpy && typeof scrcpy.rotateScreen === 'function') {
      scrcpy.rotateScreen();
    }
  });
}

async function batchRefreshSuccess() {
  const tasks: Promise<void>[] = [];
  displayList.value.forEach((el: any) => {
    const needRun = props.deviceList
      ? true
      : el.check || projectionStore.largeDeviceIds.has(el.deviceId);
    if (!needRun) return;
    const scrcpy = scrcpyRefs.value[String(el.deviceId)];
    if (scrcpy && typeof scrcpy.refreshSuccess === 'function') {
      tasks.push(scrcpy.refreshSuccess());
    }
  });
  await Promise.all(tasks);
}

async function reloadLargeAppList() {
  const largeIds = projectionStore.scrcpyRows
    .map((r) => r.deviceId)
    .filter(Boolean);
  for (const id of largeIds) {
    const scrcpy = scrcpyRefs.value[String(id)];
    if (scrcpy && typeof scrcpy.reloadDeviceAppList === 'function') {
      await scrcpy.reloadDeviceAppList();
    }
  }
}

defineExpose({
  setScropt,
  batchRefreshSuccess,
  batchRotateScreen,
  reloadLargeAppList,
});
</script>

<template>
  <div
    ref="listRootRef"
    class="scrcpy_list"
    :class="{ 'scrcpy_list--sortable': canReorder }"
  >
    <div v-if="displayList.length === 0" class="scrcpy-empty">
      <div class="scrcpy-empty__icon">⌁</div>
      <div class="scrcpy-empty__text">
        {{ $t('projectionMatrix.deviceList.emptyHint') }}
      </div>
    </div>
    <div
      v-for="item in displayList"
      :key="item.deviceId"
      v-loading="!!item.actionLoading"
      class="scrcpy_sort_item scrcpy_item"
      :class="{
        active: enableSelection && checkDeviceID.includes(item.deviceId),
        'scrcpy_item--large': isLargePreview(item),
      }"
      :element-loading-text="$t('scrcpy.operating')"
      :data-device-id="item.deviceId"
    >
      <!-- 多屏群控默认关闭（enable-group-control 缺省 false）：多个大屏同开时操作只作用于当前设备；
           如需恢复多屏群控，显式传 :enable-group-control="true" -->
      <LiteScreen
        v-if="isLiteRow(item)"
        :device="item"
        :realtime="!!realTimeScrcpy"
        :width-small="widthSmall"
        :width-large="widthLarge"
      />
      <ScrcpyAll
        v-else
        :ref="(el) => setScrcpyRef(item.deviceId, el)"
        :device="item"
        :adb-group-forward="adbGroupForwardOf(item)"
        :group="groupOfRow(item)"
        is-header-btn
        :show-checkbox="enableSelection"
        :real-time-scrcpy="realTimeScrcpy"
        :show-operation-tab="true"
        :show-status-dot="true"
        :show-live-manage="true"
        :keep-alive-session="true"
        :width-small="widthSmall"
        :width-large="widthLarge"
        :resolve-device-ids-for-update="resolveProjectionCheckedDeviceIds"
        :max-large-screens="3"
        :external-power-transition="item.powerTransition || ''"
        :batch-scrcpy-refresh="batchRefreshSuccess"
        teleport-to=".scrcpy_list"
      />
    </div>
  </div>
</template>

<style lang="less" scoped>
.scrcpy_list {
  position: relative;
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  overflow-y: auto;
}

.scrcpy-empty {
  display: flex;
  flex: 1 0 100%;
  flex-direction: column;
  gap: 8px;
  align-items: center;
  justify-content: center;
  min-height: calc(100vh - 260px);
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.scrcpy-empty__icon {
  color: var(--el-text-color-placeholder);
  font-size: 42px;
  line-height: 1;
}

.scrcpy-empty__text {
  white-space: nowrap;
}

.scrcpy_sort_item {
  flex: 0 0 auto;
  position: relative;
  margin-left: 25px;
  border-radius: 4px;
  z-index: 1;
  transition: all 0.3s;

  /*
   * 大屏为 position:fixed，须高于布局固定顶栏/标签栏（Vben layout 默认 z-index ~200）
   */
  &.scrcpy_item--large {
    z-index: 300;
  }
}

.scrcpy_list--sortable :deep(.header) {
  cursor: grab;
  touch-action: none;
  user-select: none;
}

.scrcpy_list--sortable :deep(.header:active) {
  cursor: grabbing;
}

/* 占位槽：限制高度，避免 flex-wrap 下出现跨行「长阴影」 */
.scrcpy_list :deep(.scrcpy-sort-ghost) {
  opacity: 0.4;
  overflow: hidden;
  min-height: 0 !important;
}

/** 跟手拖动的克隆层：适度层次，避免硬描边 */
.scrcpy_list :deep(.scrcpy-sort-drag) {
  border-radius: 8px;
  box-shadow:
    0 2px 4px rgba(0, 0, 0, 0.06),
    0 12px 28px rgba(0, 0, 0, 0.12),
    0 24px 48px rgba(0, 0, 0, 0.08);
  cursor: grabbing !important;
  z-index: 10050 !important;
}

/* 投屏卡片文案统一常规字重，避免加粗过重 */
:deep(.scrcpy_item .header),
:deep(.scrcpy_item .header *),
:deep(.scrcpy_item .gy-drag-modal-header),
:deep(.scrcpy_item .gy-drag-modal-header *),
:deep(.scrcpy_item .deviceIdx),
:deep(.scrcpy_item .deviceIp),
:deep(.scrcpy_item .idx),
:deep(.scrcpy_item .ip),
:deep(.scrcpy_item .num) {
  font-weight: 400 !important;
}
</style>

<style lang="less">
/* 排序中禁用 Hover 条，避免抢 mouseup 导致松不开 */
body.scrcpy-list-sorting .hover-header {
  pointer-events: none !important;
}
</style>
