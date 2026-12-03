import type {
  EventDataMap,
  EventExecuteStats,
} from '#/composables/useEventWebSocket';
import type { EventFlags } from '#/views/DispatchCenter/components/multi-track-timeline/eventFlags';
import type { TimelineEvent } from '#/views/DispatchCenter/components/multi-track-timeline/types';
import type { TaskFormData } from '#/views/DispatchCenter/components/task-form-modal/config';
import type {
  DashboardCardData,
  DashboardCardItem,
  JobTaskItem,
  WaterLevelChartData,
  WaterLevelDataPoint,
} from '#/views/DispatchCenter/device-pool/types';
import type { DevicePoolTab } from '#/views/DispatchCenter/device-pool/types';

import { computed, ref, watch } from 'vue';

// ============================================================
import { preferences } from '@vben/preferences';

import { defineStore } from 'pinia';

import { extractEventFlags } from '#/views/DispatchCenter/components/multi-track-timeline/eventFlags';
import { takeMatrixHandoff } from '#/store/modules/AccountPromotionScrcpy';

// ============================================================
// TODO: 后端接口就绪后，替换为实际的 API 导入
import {
  addDispatchEventApi,
  batchOperationEventsApi,
  deleteDispatchEventApi,
  // addDispatchTaskApi,
  // deleteDispatchTaskApi,
  // getDispatchTaskListApi,
  // updateDispatchTaskApi,
  getDispatchDetailApi,
  getDispatchEventListApi,
  getDispatchPageApi,
  queryProjectStrategyApi,
  saveProjectStrategyApi,
  updateDispatchEventApi,
} from '#/api';
import { useDevicePoolWebSocket } from '#/composables/useDevicePoolWebSocket';
import { useEventWebSocket } from '#/composables/useEventWebSocket';
import { useJobTaskWebSocket } from '#/composables/useJobTaskWebSocket';
import { useWaterLevelWebSocket } from '#/composables/useWaterLevelWebSocket';
import { DashboardCards } from '#/dic-data';
import { useDispatchTaskScrcpyStore } from '#/store/modules/dispatchTaskScrcpy';
import { formatDateTime } from '#/utils/date';
import {
  normalizeProjectStrategy,
  type ProjectStrategy,
} from '#/views/DispatchCenter/strategy-command-console/projectStrategy';
import { WATER_LEVEL_DASHBOARD_FIELDS } from '#/views/DispatchCenter/device-pool/types';
import {
  normalizeCountdownMinutes,
  pickSelectedProject,
} from '#/views/DispatchCenter/utils';

// ======================== 类型定义 ========================

// ======================== Mock 数据生成函数 ========================

/**
 * 调度中心任务管理 Store
 *
 * ## 职责
 * - 管理「当前选中项目」（selectedProject）——对应页面左侧 el-select 绑定值
 * - 管理「任务列表」（taskList）——调度任务的核心数据源
 * - 提供完整的 CRUD 操作（addTask / updateTask / removeTask）
 * - 为后续后端接口集成预留扩展空间
 *
 * ## 使用方式
 * ```ts
 * import { useDispatchTaskStore } from '#/store';
 * const dispatchStore = useDispatchTaskStore();
 * ```
 *
 * ## API 集成预留说明
 * 所有 CRUD 方法内部均包含「TODO」注释标记的真实 API 调用占位代码。
 * 后端接口就绪后，按以下流程替换：
 *   1. 导入实际 API 函数
 *   2. 在对应的 TODO 位置取消注释 API 调用 + fetchTaskList
 *   3. 删除本地 mock 代码块
 *   4. 删除 `nextId` 变量及 `initialTaskList` mock 数据
 */
/** 矩阵「下一步 → 调度中心」待打开集群弹窗参数 */
export type PendingMatrixCluster = {
  deviceIds: string[];
};

export const useDispatchTaskStore = defineStore('dispatchTask', () => {
  // ======================== 核心状态 ========================

  /** 调度中心投屏状态 store（项目切换时清理） */
  const dispatchScrcpy = useDispatchTaskScrcpyStore();

  /**
   * 当前选中的项目 ID
   *
   * 与页面左侧 el-select 双向绑定，用于标识当前正在操作的项目/任务。
   * 双击任务中心列表项时通过 selectProject() 更新。
   * null 表示未选中任何项目。
   */
  const selectedProject = ref<null | string>(
    // sessionStorage.getItem('dispatch_selectedProject'),
    null,
  );

  /** 矩阵跳转调度中心：待打开全局设备集群弹窗 */
  const pendingMatrixCluster = ref<null | PendingMatrixCluster>(null);

  function setPendingMatrixCluster(payload: null | PendingMatrixCluster) {
    pendingMatrixCluster.value = payload;
  }

  function consumePendingMatrixCluster() {
    // 新标签页打开时 pinia 是空的，从 sessionStorage 交接数据兜底
    const payload = pendingMatrixCluster.value ?? takeMatrixHandoff('cluster');
    pendingMatrixCluster.value = null;
    return payload;
  }

  /**
   * 当前选中项目的详情数据（从 getDispatchDetailApi 获取）
   *
   * 包含 appId、business 等基础字段，供 EventFormDrawer 的 TaskForm 自动填充。
   * 随 selectedProject 变化自动刷新。
   */
  const selectedProjectDetail = ref<null | Record<string, any>>(null);

  /**
   * 时间轴上当前选中的事件（完整对象）
   *
   * null 表示未选中任何事件。
   * 供 strategy-command-console 等子组件读取事件详细字段。
   */
  const selectedEvent = ref<null | TimelineEvent>(null);

  /**
   * 时间轴上批量选中的事件数组
   *
   * 当用户 Ctrl+点击多个事件时，此数组存储所有批量选中事件的完整对象。
   * 与 selectedEvent 互斥：设置批量选中时会清空 selectedEvent，
   * 设置单事件选中时会清空此数组。
   *
   * 供 strategy-command-console 等子组件读取批量事件数据。
   */
  const batchSelectedEvents = ref<TimelineEvent[]>([]);

  /**
   * Pinia 数据变更来源标志
   *
   * true 表示当前变更由 StrategyCommandConsole 编辑触发（数据推至 time-line）
   * false 表示变更由其他来源（如 time-line 直接修改事件数据）
   *
   * time-line 的 watch 使用此标志避免死循环：
   * - 仅当 isUpdatingFromPinia === true 时才同步 Pinia → timelineEvents
   * - 同步完成后立即重置为 false
   */
  const isUpdatingFromPinia = ref(false);

  /**
   * 时间轴全局锁定状态
   *
   * 锁定时禁止所有编辑操作（撤回/前进/创建/暂停/一键清空/紧急终止），
   * 策略指挥台同步进入只读模式（隐藏更新按钮）。
   *
   * 通过 toggleTimelineLock() 切换，time-line 的子组件（SchemeB）
   * 通过 expose 的 lock()/unlock() 方法同步内部锁定状态。
   */
  const isTimelineLocked = ref(false);

  /** 切换时间轴锁定/解锁状态 */
  function toggleTimelineLock() {
    isTimelineLocked.value = !isTimelineLocked.value;
  }

  /** 当前项目状态（从 selectedProjectDetail 派生） */
  const projectStatus = computed(
    () =>
      (selectedProjectDetail.value?.projectStatus as string) ?? 'CONFIGURING',
  );

  /**
   * 是否直播间运营业务（从 selectedProjectDetail.business 派生）
   *
   * 水位图 / 仪表盘卡片数据来自水位 WebSocket（直播间专属能力），
   * 其他业务（如口碑维护）不建立该连接，页面展示为空/0。
   */
  const isLiveRoomOperation = computed(
    () => selectedProjectDetail.value?.business === 'LIVE_ROOM_OPERATION',
  );

  /**
   * 直播间结束后的续播窗口时长（分钟，从 selectedProjectDetail.liveRoomOverCountdownMinutes 派生）
   *
   * 后端暂未返回 liveRoomOverCountdownMinutes 字段时由 normalizeCountdownMinutes 兜底为默认 15 分钟。
   * 用于：
   * 1. 计算 continueEndTime（第一个有效 isOver=true 数据点时间 + 该时长）
   * 2. 核心数据看板「直播间已结束」弹窗的默认续播时长与弹窗冷却期
   */
  const liveCountdownMinutes = computed<number>(() =>
    normalizeCountdownMinutes(
      selectedProjectDetail.value?.liveRoomOverCountdownMinutes,
    ),
  );

  /** 续播窗口时长（毫秒，liveCountdownMinutes 的毫秒形式） */
  const liveCountdownMs = computed<number>(
    () => liveCountdownMinutes.value * 60 * 1000,
  );

  // ======================== 设备池 ========================

  /**
   * 设备池当前选中的 Tab
   */
  const devicePoolTab = ref<DevicePoolTab>('standby');

  /** 设置设备池 Tab */
  function setDevicePoolTab(tab: DevicePoolTab) {
    devicePoolTab.value = tab;
  }

  /**
   * 项目设备池数据（WebSocket 实时推送 - project 分类）
   */
  const devicePoolProjectData = ref<Record<string, any>[]>([]);

  /**
   * 事件关联设备池数据（WebSocket 实时推送 - event 分类）
   */
  const devicePoolEventData = ref<Record<string, any>[]>([]);

  /**
   * 设备待命池总数（从 WS 原始数据派生）
   */
  const standbyDevicesTotal = computed<number>(
    () => devicePoolProjectData.value.length,
  );

  /**
   * 事件关联设备总数（从 WS 原始数据派生）
   */
  const eventRelatedDevicesTotal = computed<number>(
    () => devicePoolEventData.value.length,
  );

  // ======================== 仪表盘数据 ========================

  // TODO: 后端接口就绪后，替换为实际的 API 获取逻辑
  // import { getDashboardDataApi, getChartDataApi } from '#/api';

  /**
   * 仪表盘卡片配置
   *
   * 初始为空数组，通过 syncDashboardConfig() 填充。
   * 后续可从后端接口获取动态配置以支持运营按需调整展示项。
   */
  const dashboardCardConfig = ref<DashboardCardItem[]>([]);

  /**
   * 仪表盘卡片数值
   *
   * 由统一水位 WebSocket（fetchChartData）从最新数据点提取仪表盘字段后写入。
   * key = fieldCode（如 action_fail_rate），value = 已转为 number 的数值。
   */
  const dashboardCardData = ref<DashboardCardData>({});

  /**
   * 水位图数据
   *
   * 初始为空，通过 fetchChartData() 填充。
   * 数据在 store 层由 WebSocket 原始数组组装为 {timePoints, liveData, deviceData, naturalFlowData}，
   * 组件直接消费，无需再次解析。
   */
  const waterLevelChartData = ref<WaterLevelChartData>({
    timePoints: [],
    liveData: [],
    deviceData: [],
    naturalFlowData: [],
    _datetimes: [],
  });

  /**
   * 直播间是否已结束（来自水位 WS 最新数据点 isOver 字段）
   *
   * true 表示服务端推送 isOver=true，需弹窗询问用户是否继续直播。
   * 由 fetchChartData 的 WS 回调实时更新。
   */
  const waterLevelOver = ref(false);

  /**
   * 续播倒计时基准（毫秒时间戳 = 第一个有效 isOver=true 数据点时间 + liveCountdownMs）
   *
   * 由 fetchChartData 的 WS 回调根据「continueTime 之后第一个 isOver=true」的数据点自动计算，
   * 以该点的时间刻度为起点，而非取最新数据点或当前时间，避免每分钟刷新时倒计时被反复重置。
   * 窗口时长取自详情 liveRoomOverCountdownMinutes（默认 15min），不再写死 15 分钟。
   * 列表内无有效 isOver=true 数据点（或断线）时重置为 null，剩余时间按项目结束时间（endTime）原逻辑计算。
   */
  const continueEndTime = ref<null | number>(null);

  /**
   * 最后一次继续点击的时间（毫秒时间戳，来自 WS 数据点 continueTime 字段）
   *
   * null 表示尚未点击过「继续」。用于弹窗冷却期：继续后 15 分钟内不再弹出直播间结束提醒。
   */
  const lastContinueTime = ref<null | number>(null);

  /**
   * 调度任务列表（WebSocket 实时推送）
   *
   * 通过 useJobTaskWebSocket 建立连接，服务端推送 JobTaskItem[]。
   * 供设备池表格、任务日志等组件消费。
   */
  const jobTasks = ref<JobTaskItem[]>([]);

  // ======================== WebSocket 连接 ========================

  /** 事件执行数量 WebSocket 连接 */
  const eventWs = useEventWebSocket();

  /** 水位图 WebSocket 连接 */
  const waterLevelWs = useWaterLevelWebSocket();

  /** 调度任务 WebSocket 连接 */
  const jobTaskWs = useJobTaskWebSocket();

  /** 设备池数据 WebSocket 连接 */
  const devicePoolWs = useDevicePoolWebSocket();

  /**
   * 事件执行数量映射（eventId → executeCount）
   *
   * 由 EventWebSocket 实时推送更新，供 Canvas 渲染器读取显示。
   * 使用 Map 结构确保 O(1) 查找性能。
   */
  const eventExecuteCounts = ref<Map<string, number>>(new Map());

  /**
   * 事件设备总数映射（eventId → totalDevices）
   *
   * 由 EventWebSocket 实时推送更新，供 Canvas 渲染器读取显示。
   */
  const eventTotalDevices = ref<Map<string, number>>(new Map());

  /** 当前 WS 连接的项目 ID（用于 projectStatus watch 防止重复连接） */
  let wsConnectedProjectId: null | string = null;

  /**
   * 事件状态映射（eventId → eventStatus）
   *
   * 由 EventWebSocket 实时推送更新。
   * 外部（time-line 页面）watch 此 map 同步更新 timelineEvents 的 eventStatus 字段，
   * 从而触发 Canvas 按状态颜色重新渲染。
   *
   * 状态值来自后端枚举：NOT_STARTED / EXECUTING / PAUSED / FINISHED / FAILED / CANCELLED
   */
  const eventStatusMap = ref<Map<string, string>>(new Map());

  /**
   * 事件执行统计映射（eventId → { successCount, failureCount, failReason }）
   *
   * 由 EventWebSocket 实时推送更新，供时间轴悬浮提示展示成功/失败次数与失败原因。
   * 未推送到的事件回退使用接口（/dispatch/queryEventList）返回的同名字段。
   */
  const eventExecuteStats = ref<Map<string, EventExecuteStats>>(new Map());

  /**
   * 事件级实时标记（eventId → screenDominance / screenDominanceTopicId / deviceShortage）
   *
   * 由 EventWebSocket 实时推送更新：霸屏标识 / 取消霸屏按钮、设备不足警告以此为准。
   */
  const eventFlags = ref<Map<string, EventFlags>>(new Map());

  /**
   * 获取仪表盘卡片配置
   *
   * 从本地 dic-data 获取，不再调用后端接口。
   */
  function syncDashboardConfig(projectId?: null | string) {
    dashboardCardConfig.value = projectId ? DashboardCards() : [];
  }

  /**
   * 获取仪表盘卡片数值
   *
   * 仪表盘数据已整合至统一水位 WebSocket 端点（fetchChartData），
   * 本函数仅在 projectId 为空 / CONFIGURING 时执行清理。
   * 正常连接时由 fetchChartData 内部提取仪表盘字段并写入 dashboardCardData。
   */
  async function fetchDashboardData(projectId?: null | string) {
    if (!projectId || projectStatus.value === 'CONFIGURING') {
      dashboardCardData.value = {};
    }
    // 仪表盘数据由 fetchChartData 统一处理（单一 WS 连接）
  }

  /**
   * 获取事件实时数据（WebSocket 实时推送）
   *
   * 通过 useEventWebSocket 建立 WebSocket 连接，
   * 服务端推送完整事件对象，前端按 eventId 索引存储，
   * 方便快速读取 executedDeviceCount 等字段。
   *
   * projectId 为空时断开连接并清空映射。
   */
  async function fetchEventExecuteCounts(projectId?: null | string) {
    if (!projectId || projectStatus.value === 'CONFIGURING') {
      eventExecuteCounts.value = new Map();
      eventStatusMap.value = new Map();
      eventTotalDevices.value = new Map();
      eventExecuteStats.value = new Map();
      eventFlags.value = new Map();
      eventWs.disconnect();
      return;
    }
    eventWs.connect(projectId, (dataMap: EventDataMap) => {
      const newCountMap = new Map();
      const newStatusMap = new Map();
      const newTotalDevicesMap = new Map();
      const newStatsMap = new Map<string, EventExecuteStats>();
      const newFlagsMap = new Map<string, EventFlags>();
      for (const [eventId, eventData] of Object.entries(dataMap)) {
        // 存储 executedDeviceCount（后端 WS 推送字段），默认 0
        newCountMap.set(eventId, eventData.executedDeviceCount ?? 0);
        // 存储 eventStatus（后端返回字段），用于事件颜色渲染
        if (eventData.eventStatus) {
          newStatusMap.set(eventId, eventData.eventStatus);
        }
        // 存储 totalDevices（后端 WS 推送字段），用于设备数量显示
        if (eventData.boundDeviceCount !== undefined) {
          newTotalDevicesMap.set(eventId, eventData.boundDeviceCount);
        }
        const flags = extractEventFlags(eventData);
        if (flags) newFlagsMap.set(eventId, flags);
        // 存储执行统计（成功次数 / 失败次数 / 失败原因），用于悬浮提示展示
        if (
          eventData.successCount !== undefined ||
          eventData.failureCount !== undefined ||
          eventData.failReason !== undefined
        ) {
          newStatsMap.set(eventId, {
            failureCount: eventData.failureCount,
            failReason: eventData.failReason,
            successCount: eventData.successCount,
          });
        }
      }
      eventExecuteCounts.value = newCountMap;
      eventStatusMap.value = newStatusMap;
      eventTotalDevices.value = newTotalDevicesMap;
      eventExecuteStats.value = newStatsMap;
      eventFlags.value = newFlagsMap;
    });
  }

  function assembleWaterLevelChartData(
    rawPoints: WaterLevelDataPoint[],
  ): WaterLevelChartData {
    if (rawPoints.length === 0)
      return {
        timePoints: [],
        liveData: [],
        deviceData: [],
        naturalFlowData: [],
        _datetimes: [],
      };

    // --- 1. 仅做Date解析用于 _datetimes，不用于展示 ---
    const datetimes: (Date | null)[] = rawPoints.map((p) => {
      const dt = new Date(p.time.replace(' ', 'T'));
      return isNaN(dt.getTime()) ? null : dt;
    });

    // --- 2. timePoints 直接拿后端原始时间字符串原样输出，不格式化 ---
    const timePoints: string[] = rawPoints.map((p) => p.time);

    // --- 3. 直接透传后端数值，无未来时间过滤，仅时间解析失败返回null ---
    const liveData: (null | number)[] = rawPoints.map((p, i) => {
      if (!datetimes[i]) return null;
      return p.currentLevel;
    });

    const deviceData: (null | number)[] = rawPoints.map((p, i) => {
      if (!datetimes[i]) return null;
      return p.entryCount;
    });

    const naturalFlowData: (null | number)[] = rawPoints.map((p, i) => {
      if (!datetimes[i]) return null;
      return p.naturalFlow;
    });

    return {
      timePoints,
      liveData,
      deviceData,
      naturalFlowData,
      _datetimes: datetimes,
    };
  }

  /**
   * 从后往前找最近一帧 isDataFrame=true 的数据点。
   * 最后一帧为 false 时继续向前，直到取到 true。
   */
  function findLatestDataFrame(
    points: WaterLevelDataPoint[],
  ): undefined | WaterLevelDataPoint {
    for (let i = points.length - 1; i >= 0; i--) {
      if (points[i]?.isDataFrame === true) {
        return points[i];
      }
    }
    return undefined;
  }

  /**
   * 取最后一次继续点击的时间戳（continueTime 字段最大值）。
   * 返回 null 表示从未点击过「继续」。
   */
  function extractLastContinueTs(points: WaterLevelDataPoint[]): null | number {
    let lastContinueTs: null | number = null;
    for (const p of points) {
      const ct = p.continueTime;
      if (!ct) continue;
      const ts = new Date(ct.replace(' ', 'T')).getTime();
      if (
        !Number.isNaN(ts) &&
        (lastContinueTs == null || ts > lastContinueTs)
      ) {
        lastContinueTs = ts;
      }
    }
    return lastContinueTs;
  }

  /**
   * 从前往后找第一个「有效」的 isOver=true 数据点。
   *
   * isOver 存在残留问题：用户点击「继续」后，历史列表里 continueTime 之前
   * 的 isOver=true 点仍残留。因此先取 continueTime（最后一次继续时间），
   * 再找 continueTime 之后的第一个 isOver=true 点作为倒计时基准，
   * continueTime 之前的 isOver 一律无视。
   */
  function findFirstValidOverPoint(
    points: WaterLevelDataPoint[],
    lastContinueTs: null | number,
  ): undefined | WaterLevelDataPoint {
    return points.find((p) => {
      if (p.isOver !== true) return false;
      if (lastContinueTs == null) return true;
      const pTs = new Date(p.time.replace(' ', 'T')).getTime();
      return pTs > lastContinueTs;
    });
  }

  /**
   * 获取水位图时序数据 + 仪表盘卡片数值（统一 WebSocket 连接）
   *
   * 通过 useWaterLevelWebSocket 建立单一 WebSocket 连接，
   * 服务端推送全量 WaterLevelDataPoint[]（同时承载水位图字段和仪表盘字段）。
   *
   * 数据处理分工：
   * 1. 水位图字段 (time/currentLevel/entryCount) → assembleWaterLevelChartData → waterLevelChartData
   * 2. 仪表盘字段 (action_fail_rate/clue_convert/…) → 取最新时间点 → dashboardCardData
   * 3. 目标水位第一值 → 最近 isDataFrame=true 帧的 currentLevel
   *
   * projectId 为空时断开连接并清空数据。
   */
  async function fetchChartData(projectId?: null | string) {
    if (!projectId || projectStatus.value === 'CONFIGURING') {
      waterLevelChartData.value = {
        timePoints: [],
        liveData: [],
        deviceData: [],
        naturalFlowData: [],
        _datetimes: [],
      };
      dashboardCardData.value = {};
      waterLevelOver.value = false;
      continueEndTime.value = null;
      lastContinueTime.value = null;
      waterLevelWs.disconnect();
      jobTaskWs.disconnect();
      return;
    }
    // 非直播间运营业务（如口碑维护）：不建立水位 WS，水位图/仪表盘保持空数据（页面展示 0）。
    // 注意不可断开 jobTaskWs——指令列表依赖该连接。
    if (!isLiveRoomOperation.value) {
      waterLevelChartData.value = {
        timePoints: [],
        liveData: [],
        deviceData: [],
        naturalFlowData: [],
        _datetimes: [],
      };
      dashboardCardData.value = {};
      waterLevelOver.value = false;
      continueEndTime.value = null;
      lastContinueTime.value = null;
      waterLevelWs.disconnect();
      return;
    }
    waterLevelWs.connect(projectId, (data) => {
      // 1. 水位图数据（全量 history 直接覆盖，不再使用守卫条件）
      waterLevelChartData.value = assembleWaterLevelChartData(data ?? []);
      // 1.5 直播间结束状态：项目已结束（FINISHED）时无需 isOver 倒计时与弹窗；
      //     否则取 continueTime（继续点击时间）之后第一个 isOver=true 的数据点，
      //     以该点时间刻度 + liveCountdownMs（详情 liveRoomOverCountdownMinutes，默认 15min）为倒计时基准
      //     （continueTime 之前的 isOver 残留无视）
      // 先记录最后一次继续时间（用于弹窗冷却期）
      const lastTs = extractLastContinueTs(data ?? []);
      lastContinueTime.value = lastTs;
      if (projectStatus.value === 'FINISHED') {
        waterLevelOver.value = false;
        continueEndTime.value = null;
      } else {
        // 找 continueTime 之后第一个 isOver=true 点（continueTime 之前的 isOver 残留无视）
        const firstOverPoint = findFirstValidOverPoint(data ?? [], lastTs);
        if (firstOverPoint) {
          const overTs = new Date(
            firstOverPoint.time.replace(' ', 'T'),
          ).getTime();
          if (Number.isNaN(overTs)) {
            waterLevelOver.value = false;
            continueEndTime.value = null;
          } else {
            waterLevelOver.value = true;
            continueEndTime.value = overTs + liveCountdownMs.value;
          }
        } else {
          waterLevelOver.value = false;
          continueEndTime.value = null;
        }
      }
      // 2. 仪表盘数据：取最新时间点的扩展字段
      if (data && data.length > 0) {
        const latest = data[data.length - 1]!;
        let cardData: Record<string, number | string> = {};
        // 固定仪表盘字段
        for (const field of WATER_LEVEL_DASHBOARD_FIELDS) {
          const rawValue = latest[field as keyof typeof latest];
          if (rawValue !== undefined && rawValue !== null) {
            // 字符串数值转为 number，便于 getMainValue 展示
            cardData[field] =
              typeof rawValue === 'string'
                ? Number.parseFloat(rawValue)
                : (rawValue as number);
          }
        }
        // 目标水位第一值：最后一帧 isDataFrame=false 时，向前找 isDataFrame=true 的 currentLevel
        const dataFrame = findLatestDataFrame(data);
        if (dataFrame) {
          cardData = {
            ...dataFrame,
            matrix_person_num: dataFrame.active_device,
            target_water_level: dataFrame.currentLevel,
          };
        }
        // 动态扩展字段：来自 dashboardCardConfig 的 extensionField fieldCode
        const latestRecord = (dataFrame ?? latest) as unknown as Record<
          string,
          number | string | undefined
        >;
        const extensionCodes = dashboardCardConfig.value.flatMap(
          (item) => item.extensionField?.map((ext) => ext.fieldCode) ?? [],
        );
        for (const code of extensionCodes) {
          const rawValue = latestRecord[code];
          if (rawValue !== undefined && rawValue !== null) {
            cardData[code] =
              typeof rawValue === 'string'
                ? Number.parseFloat(rawValue)
                : rawValue;
          }
        }
        // 最近未来阶梯（后端 nextWaterLevelTarget/Time，所有点相同，取最新点）；无则移除，避免残留
        delete cardData.nextWaterLevelTarget;
        delete cardData.nextWaterLevelTime;
        if (latest.nextWaterLevelTarget != null) {
          cardData.nextWaterLevelTarget = latest.nextWaterLevelTarget;
        }
        if (latest.nextWaterLevelTime) {
          cardData.nextWaterLevelTime = latest.nextWaterLevelTime;
        }
        dashboardCardData.value = cardData;
      }
    });
  }

  /**
   * 监听水位 WS 连接状态：连接断开时停止 5 分钟倒计时
   *
   * 意外断线（网络异常、服务端断开等）时 fetchChartData(null) 不会被调用，
   * 若不在此时重置，continueEndTime 仍会保留，核心数据看板的剩余时间
   * 会继续走 5 分钟倒计时。通过监听 isConnected 兜底重置，
   * 断线后恢复为项目结束时间的原默认倒计时逻辑。
   * （项目切换等正常断开时 fetchChartData(null) 已重置，此处重复重置为幂等操作）
   */
  watch(
    () => waterLevelWs.isConnected.value,
    (connected) => {
      if (!connected) {
        continueEndTime.value = null;
        lastContinueTime.value = null;
        waterLevelOver.value = false;
      }
    },
  );

  /**
   * 获取调度任务列表 + 指令列表（共用同一 WebSocket 端点）
   *
   * 通过 useJobTaskWebSocket 建立单个 WebSocket 连接，
   * 服务端推送的数据同时写入 jobTasks（设备池表格消费）和 commandList（指令监视台消费）。
   *
   * projectId 为空时断开连接并清空数据。
   */
  async function fetchJobTasks(projectId?: null | string) {
    if (!projectId || projectStatus.value === 'CONFIGURING') {
      jobTasks.value = [];
      commandList.value = [];
      jobTaskWs.disconnect();
      return;
    }
    commandList.value = [];
    jobTaskWs.connect(projectId, (data: JobTaskItem[]) => {
      jobTasks.value = data ?? [];
      // 同步填充指令列表（与 jobTask 共用同一 WebSocket 端点）
      commandList.value = (data ?? []).map((item) => ({ ...item }));
    });
  }

  /**
   * 获取设备池数据（WebSocket 实时推送）
   *
   * 通过 useDevicePoolWebSocket 建立 WebSocket 连接，
   * 服务端推送 { project, event } 结构，包含 operationNum、accountStatus 等字段。
   *
   * - connect() 内部幂等：连接已打开时仅 send 新参数，不重连
   * - 需断开时调用方显式调用 devicePoolWs.disconnect()
   * - 返回数组非空时覆盖旧数据，空数组时保留旧数据不变
   */
  function fetchDevicePoolData(
    projectId?: null | string,
    eventId?: null | string,
  ) {
    devicePoolWs.connect(projectId ?? null, eventId ?? null, (data) => {
      devicePoolProjectData.value = data.project;
      devicePoolEventData.value = data.event;
    });
  }

  // ======================== 指令监视台 ========================

  /**
   * 指令列表（WebSocket 实时推送数据）
   *
   * 由 fetchJobTasks 的 WebSocket 回调同步填充（与 jobTasks 共用同一连接），
   * 供 command 指令监视台组件消费。
   */
  const commandList = ref<JobTaskItem[]>([]);

  /**
   * 清空指令列表
   */
  function clearCommands() {
    commandList.value = [];
  }

  /**
   * 指令监视台联动过滤（时间轴「异常事件」入口 → 监视台过滤到该事件 / 设备）
   * 纯前端状态，不改后端；切换项目 / 登出时清除。
   */
  const commandFilter = ref<{
    deviceId?: null | string;
    eventId?: null | string;
    label?: string;
  }>({});

  function setCommandFilter(filter: {
    deviceId?: null | string;
    eventId?: null | string;
    label?: string;
  }) {
    commandFilter.value = { ...filter };
  }

  function clearCommandFilter() {
    commandFilter.value = {};
  }

  // ======================== 任务列表（全局共享） ========================

  /**
   * 调度任务列表
   *
   * 从 getDispatchPageApi 获取，存储为全局状态。
   * taskManager、time-line、task-center-modal 等组件均通过 store 访问，
   * 避免重复 API 调用，保证数据一致性。
   */
  const taskList = ref<TaskFormData[]>([]);

  /** 任务列表加载状态 */
  const taskListLoading = ref(false);

  /**
   * 获取任务列表
   *
   * 供 taskManager 初始化调用，也供 time-line 的 refreshProjectDetail
   * 在项目操作后刷新任务数据。
   */
  async function fetchTaskList(options: { preferId?: null | string } = {}) {
    taskListLoading.value = true;
    try {
      const response = await getDispatchPageApi({ current: 1, size: 10_000 });
      taskList.value = response.data?.records ?? [];
    } finally {
      const storageKey = 'dispatch_selectedProject';
      const cachedProject =
        localStorage.getItem(storageKey) ||
        sessionStorage.getItem(storageKey);

      // 优先级：指定项目（刚创建/复制）→ 缓存的有效选择 → 最近创建的项目
      selectedProject.value = pickSelectedProject(taskList.value, {
        cached: cachedProject,
        preferId: options.preferId,
      });
      if (selectedProject.value) {
        localStorage.setItem(storageKey, selectedProject.value);
        sessionStorage.setItem(storageKey, selectedProject.value);
      } else {
        localStorage.removeItem(storageKey);
        sessionStorage.removeItem(storageKey);
      }

      taskListLoading.value = false;
    }
  }

  // ======================== 项目级默认策略 ========================

  /** 当前项目的默认策略（新建事件默认值 / 策略指挥台「项目默认策略」） */
  const projectStrategy = ref<ProjectStrategy>({});
  /** 加载状态：idle / loading / ready / error（后端未就绪时为 error，界面回退常量并提示） */
  const projectStrategyStatus = ref<'error' | 'idle' | 'loading' | 'ready'>(
    'idle',
  );
  let projectStrategySeq = 0;

  async function fetchProjectStrategy(projectId?: null | string) {
    const seq = ++projectStrategySeq;
    if (!projectId) {
      projectStrategy.value = {};
      projectStrategyStatus.value = 'idle';
      return;
    }
    projectStrategyStatus.value = 'loading';
    try {
      const res = await queryProjectStrategyApi({ projectId });
      // 竞态保护：切换项目后丢弃旧响应
      if (seq !== projectStrategySeq || selectedProject.value !== projectId)
        return;
      projectStrategy.value = normalizeProjectStrategy(res?.data);
      projectStrategyStatus.value = 'ready';
    } catch (error) {
      if (seq !== projectStrategySeq || selectedProject.value !== projectId)
        return;
      console.warn(
        '[dispatchTask] 查询项目默认策略失败（后端未就绪时回退常量）:',
        error,
      );
      projectStrategy.value = {};
      projectStrategyStatus.value = 'error';
    }
  }

  /** 保存项目默认策略；失败时抛出，由调用方提示 */
  async function saveProjectStrategy(strategy: ProjectStrategy) {
    const pid = selectedProject.value;
    if (!pid) throw new Error('NO_PROJECT');
    await saveProjectStrategyApi({ projectId: pid, strategy });
    if (selectedProject.value === pid) {
      projectStrategy.value = normalizeProjectStrategy(strategy);
      projectStrategyStatus.value = 'ready';
    }
  }

  // ======================== 时间轴事件 ========================

  /**
   * 时间轴事件列表
   *
   * 通过 fetchTimelineEvents() 从后端接口获取。
   * 当前阶段使用模拟数据。所有状态均为接口返回值，前端不手动修改。
   */
  const timelineEvents = ref<TimelineEvent[]>([]);

  /**
   * 执行异常的事件（失败次数 > 0，或状态为 FAILED）：供时间轴「异常事件」入口使用
   * 失败次数优先取 WS 推送（eventExecuteStats），回退到事件接口字段。
   */
  const abnormalEvents = computed(() =>
    timelineEvents.value
      .filter((ev) => !ev.parentId)
      .map((ev) => {
        const stats = eventExecuteStats.value.get(ev.eventId);
        const failureCount = Number(
          stats?.failureCount ?? (ev as any).failureCount ?? 0,
        );
        const status = eventStatusMap.value.get(ev.eventId) ?? ev.eventStatus;
        return {
          eventId: ev.eventId,
          eventName: ev.eventName,
          failureCount,
          failReason: stats?.failReason ?? (ev as any).failReason ?? '',
          abnormal: failureCount > 0 || status === 'FAILED',
        };
      })
      .filter((x) => x.abnormal),
  );

  /**
   * 获取时间轴事件列表
   *
   * 后端返回的 startTime / endTime 为 "YYYY-MM-DD HH:mm:ss" 字符串格式，
   * 在此统一转换为前端内部使用的毫秒时间戳。
   */
  let timelineFetchSeq = 0;
  async function fetchTimelineEvents(projectId?: null | string) {
    if (!projectId) {
      timelineFetchSeq++;
      timelineEvents.value = [];
      return;
    }
    const seq = ++timelineFetchSeq;
    const res = await getDispatchEventListApi({ projectId });
    // 竞态保护：响应返回时已切换项目 / 已有更新的请求发出，则丢弃本次结果
    if (seq !== timelineFetchSeq || selectedProject.value !== projectId) return;
    const rawEvents: any[] = res.data ?? [];
    timelineEvents.value = rawEvents.map(normalizeEventTimes);
  }

  /**
   * 将后端返回的事件时间字段从字符串转为毫秒时间戳
   *
   * 若字段已是数值（毫秒）则保持不变。
   */
  function normalizeEventTimes(ev: any): any {
    const normalized = { ...ev };
    // 后端返回 track（字符串），前端使用 trackId（数字）
    if ('track' in normalized) {
      normalized.trackId = Number(normalized.track);
      delete normalized.track;
    }
    // 确保 trackId 为数字类型
    if (typeof normalized.trackId === 'string') {
      normalized.trackId = Number(normalized.trackId);
    }
    for (const key of ['startTime', 'endTime']) {
      const val = normalized[key];
      if (typeof val === 'string') {
        const ts = new Date(val).getTime();
        normalized[key] = isNaN(ts) ? val : ts;
      }
    }
    return normalized;
  }

  /**
   * 将前端 TimelineEvent 转换为后端 API payload 格式
   *
   * 字段映射:
   * - trackId → track（后端使用 track）
   * - startTime/endTime 转为格式化字符串
   */
  function toEventApiPayload(ev: TimelineEvent) {
    const { trackId, ...rest } = ev;
    return {
      ...rest,
      track: trackId,
      startTime: formatDateTime(rest.startTime),
      endTime: formatDateTime(rest.endTime),
    };
  }

  /**
   * 新增时间轴事件（模拟 API → 刷新列表）
   *
   * @param event - 要新增的事件对象
   */
  async function addTimelineEvent(event: TimelineEvent) {
    try {
      const res = await addDispatchEventApi({
        projectId: selectedProject.value,
        ...toEventApiPayload(event),
      });
      timelineEvents.value = [
        ...timelineEvents.value,
        { ...event, eventId: res.data?.eventId },
      ];
    } catch (error) {
      console.error(error);
      // ElMessage.error('新增时间轴事件失败');
    }
  }

  /**
   * 更新时间轴事件（模拟 API → 刷新列表）
   *
   * @param event - 包含 id 和要更新字段的事件对象
   */
  async function updateTimelineEvent(event: TimelineEvent) {
    await updateDispatchEventApi({
      projectId: selectedProject.value,
      ...toEventApiPayload(event),
    });
    const idx = timelineEvents.value.findIndex(
      (e) => e.eventId === event.eventId,
    );
    if (idx !== -1) {
      timelineEvents.value[idx] = { ...timelineEvents.value[idx], ...event };
    }
  }

  /**
   * 删除时间轴事件（模拟 API → 刷新列表）
   *
   * @param id - 要删除的事件 ID
   */
  async function deleteTimelineEvent(id: string) {
    await deleteDispatchEventApi({ eventId: id });
    timelineEvents.value = timelineEvents.value.filter((e) => e.eventId !== id);
  }

  /**
   * 批量更新时间轴事件（用于位置类操作：前进/后退/粘贴/删除/拖动）
   *
   * 内置 300ms 防抖：拖拽时连续触发仅发送最后一次请求，避免瞬间产生十几个 API 调用。
   *
   * @param events - 完整的更新后事件列表
   */
  let batchUpdateTimer: null | ReturnType<typeof setTimeout> = null;
  /** 待发送的全量推送（记录发起时的项目 ID，切换项目时用于落盘到原项目） */
  let pendingBatch: null | { events: TimelineEvent[]; pid: null | string } =
    null;
  async function batchUpdateTimelineEvents(events: TimelineEvent[]) {
    // 更新本地状态（即时响应，无延迟）
    timelineEvents.value = events;

    // API 防抖：清除旧定时器，仅在最后一次触发后 300ms 发送请求
    if (batchUpdateTimer) clearTimeout(batchUpdateTimer);
    const pid = selectedProject.value;
    pendingBatch = { events, pid };
    batchUpdateTimer = setTimeout(async () => {
      batchUpdateTimer = null;
      pendingBatch = null;
      try {
        const payload = events.map((ev) => toEventApiPayload(ev));
        await batchOperationEventsApi({
          projectId: pid ?? '',
          events: payload,
        });
        // 刷新列表获取后端生成的正式 eventId（替换客户端临时 ID）
        // 仅当仍停留在发起时的项目才刷新，防止旧项目数据写回
        if (pid && selectedProject.value === pid) await fetchTimelineEvents(pid);
      } catch (error) {
        console.error('[dispatchTask] 批量同步事件失败:', error);
      }
    }, 300);
  }

  /** 取消待执行的全量推送定时器（新增/编辑等单条操作完成后调用） */
  function cancelPendingBatchSync() {
    if (batchUpdateTimer) {
      clearTimeout(batchUpdateTimer);
      batchUpdateTimer = null;
    }
    pendingBatch = null;
  }

  /**
   * 项目切换时处理待发送的全量推送：取消定时器，但把变更按「发起时的项目」
   * 落盘（不刷新、不回写本地列表），避免 300ms 内的编辑丢失，也不会写回新项目。
   */
  function flushPendingBatchSyncToOrigin() {
    const pending = pendingBatch;
    cancelPendingBatchSync();
    if (!pending || !pending.pid) return;
    const { events, pid } = pending;
    batchOperationEventsApi({
      projectId: pid,
      events: events.map((ev) => toEventApiPayload(ev)),
    }).catch((error: unknown) => {
      console.error('[dispatchTask] 切换项目时落盘事件失败:', error);
    });
  }

  /**
   * 跳过下一次 batchUpdateTimelineEvents 的标志
   *
   * 新增/编辑操作已完成单独 API 调用，emit('update:events') 不应再触发全量推送。
   * fetchAndEmitFreshEvents 在 emit 前将此标志设为 true，
   * onEventsUpdate 检查后重置为 false。
   */
  const skipNextBatchSync = ref(false);

  // ======================== 项目选择 ========================

  /**
   * 选中 / 取消选中项目
   *
   * 采用 toggle 行为：
   * - 传入的 id 与当前 selectedProject 相同 → 取消选中（置 null）
   * - 传入的 id 与当前不同 → 选中该项目
   *
   * 调用时机：
   * - 双击任务中心列表中的任务项（handleSelect 回调）
   * - 后续可扩展为 el-select @change 事件
   *
   * @param id - 任务 ID（即项目 ID），传 null 强制取消选中
   */
  let detailFetchSeq = 0;
  function selectProject(id: null | string) {
    selectedProject.value = id;
    // 切换项目时异步获取项目详情（含 appId、business 等字段）
    if (id) {
      const seq = ++detailFetchSeq;
      getDispatchDetailApi({ projectId: id })
        .then((res) => {
          // 竞态保护：已切换到别的项目 / 有更新的请求则丢弃
          if (seq !== detailFetchSeq || selectedProject.value !== id) return;
          selectedProjectDetail.value = res.data ?? null;
        })
        .catch(() => {
          if (seq !== detailFetchSeq || selectedProject.value !== id) return;
          selectedProjectDetail.value = null;
        });
    } else {
      detailFetchSeq++;
      selectedProjectDetail.value = null;
    }
  }

  /**
   * 刷新当前项目详情
   *
   * 直播间结束（isOver=true）的 5 分钟倒计时归零后，重新拉取项目详情，
   * 更新项目状态、结束时间等信息。
   */
  async function refreshProjectDetail() {
    const pid = selectedProject.value;
    if (!pid) return;
    const seq = ++detailFetchSeq;
    try {
      const res = await getDispatchDetailApi({ projectId: pid });
      if (seq !== detailFetchSeq || selectedProject.value !== pid) return;
      selectedProjectDetail.value = res.data ?? null;
    } catch {
      // 刷新失败忽略，保留原详情
    }
  }

  /**
   * 监听项目切换：清空事件选中状态
   *
   * selectedProject 可能通过两种方式变更：
   * 1. selectProject()（任务中心双击）
   * 2. el-select v-model 直接绑定（clearable 清空）
   *
   * 无论哪种方式，项目切换时都应同步清空事件选中和设备池数据，
   * 避免旧项目的事件信息、策略配置、设备列表残留。
   */
  watch(
    () => selectedProject.value,
    (newProject, oldProject) => {
      if (!taskList.value?.length) {
        return false;
      }
      // 项目切换前：先断开旧项目的其他 WebSocket 连接并清空数据
      if (oldProject && oldProject !== newProject) {
        // 待发送的批量同步：取消定时器并落盘到原项目，不回写新项目
        flushPendingBatchSyncToOrigin();
        fetchDashboardData(null);
        fetchEventExecuteCounts(null);
        fetchChartData(null);
        fetchJobTasks(null);
        // devicePoolWs 不在此断开：composable 已支持"单连接+切换消息"，
        // 后续 fetchDevicePoolData(newProject, null) 会通过同一连接发送新参数。
        // deviceStatusWs 同理。
        wsConnectedProjectId = null;
        // 清空旧项目相关数据
        timelineEvents.value = [];
        dashboardCardData.value = {};
        waterLevelChartData.value = {
          timePoints: [],
          liveData: [],
          deviceData: [],
          naturalFlowData: [],
          _datetimes: [],
        };
        jobTasks.value = [];
        commandList.value = [];
        // 项目切换时清除调度中心投屏状态
        dispatchScrcpy.clearActivityScrcpyContext();
      }

      // 持久化到 sessionStorage，覆盖 selectProject() 和 v-model 两条路径
      if (newProject) {
        localStorage.setItem('dispatch_selectedProject', newProject);
        sessionStorage.setItem('dispatch_selectedProject', newProject);
      } else {
        localStorage.removeItem('dispatch_selectedProject');
        sessionStorage.removeItem('dispatch_selectedProject');
      }
      // 清空事件选中（单选 + 批量）
      clearEventSelection();
      commandFilter.value = {};
      if (newProject) {
        // 获取项目详情（appId、projectStatus 等），供子组件使用
        const seq = ++detailFetchSeq;
        // 切换期间先清空旧详情，避免短暂展示旧项目信息
        selectedProjectDetail.value = null;
        getDispatchDetailApi({ projectId: newProject })
          .then((res) => {
            // 竞态保护：A→B 快速切换时，A 的响应后到不得覆盖 B
            if (seq !== detailFetchSeq || selectedProject.value !== newProject)
              return;
            selectedProjectDetail.value = res.data ?? null;
            // 项目详情就绪后启动所有 WebSocket 连接
            // （此前 projectStatus 为 CONFIGURING 回退值，WS 会直接断开）
            fetchDevicePoolData(newProject, null);
            if (res.data?.projectStatus === 'CONFIGURING') return;
            fetchDashboardData(newProject);
            fetchEventExecuteCounts(newProject);
            fetchChartData(newProject);
            fetchJobTasks(newProject);
            // 设备状态数量 WS：此时 selectedEvent 已被 clearEventSelection() 清空，
            // eventId 传 null 确保服务端不返回旧的 eventDeviceStatusNum
            wsConnectedProjectId = newProject;
          })
          .catch(() => {
            if (seq !== detailFetchSeq || selectedProject.value !== newProject)
              return;
            selectedProjectDetail.value = null;
          });

        // fetchStandbyDevices({ projectId: newProject, current: 1, size: 20 });
      } else {
        detailFetchSeq++;
        selectedProjectDetail.value = null;
        timelineEvents.value = [];
        // ·清空设备池,避免清除项目后仍展示上一项目的待命/关联设备
        devicePoolProjectData.value = [];
        devicePoolEventData.value = [];
        // 关闭所有 WebSocket 连接
        fetchDashboardData(null);
        fetchEventExecuteCounts(null);
        fetchChartData(null);
        fetchJobTasks(null);
        devicePoolWs.disconnect();
        wsConnectedProjectId = null;
      }

      syncDashboardConfig(newProject);
      fetchProjectStrategy(newProject);
    },
    {
      immediate: true,
    },
  );

  watch(
    () => preferences.app.locale,
    (newLocale, oldLocale) => {
      // 语言切换：WS URL 含 locale，需断开重连并重取数据
      if (oldLocale && oldLocale !== newLocale) {
        fetchDashboardData(null);
        fetchEventExecuteCounts(null);
        fetchChartData(null);
        fetchJobTasks(null);
        wsConnectedProjectId = null;
        // 清空旧数据（随后会按新语言重新拉取）
        timelineEvents.value = [];
        dashboardCardData.value = {};
        waterLevelChartData.value = {
          timePoints: [],
          liveData: [],
          deviceData: [],
          naturalFlowData: [],
          _datetimes: [],
        };
        jobTasks.value = [];
        commandList.value = [];
      }
      const newProject = selectedProject.value;

      // 清空事件选中（单选 + 批量）
      clearEventSelection();
      if (newProject) {
        fetchDevicePoolData(newProject, null);
        // 时间轴事件已被清空，需按新语言重取（fetchTimelineEvents 自带项目竞态保护）
        fetchTimelineEvents(newProject).catch((error: unknown) => {
          console.error('[dispatchTask] 语言切换后重取时间轴失败:', error);
        });
        // 详情未加载（null）时不能访问 projectStatus，等详情就绪后由项目 watcher / 状态 watcher 建连
        if (
          !selectedProjectDetail.value ||
          selectedProjectDetail.value.projectStatus === 'CONFIGURING'
        ) {
          syncDashboardConfig(newProject);
          return;
        }
        fetchDashboardData(newProject);
        fetchEventExecuteCounts(newProject);
        fetchChartData(newProject);
        fetchJobTasks(newProject);
        wsConnectedProjectId = newProject;
      } else {
        detailFetchSeq++;
        selectedProjectDetail.value = null;
        timelineEvents.value = [];
        // 关闭所有 WebSocket 连接
        fetchDashboardData(null);
        fetchEventExecuteCounts(null);
        fetchChartData(null);
        fetchJobTasks(null);
        devicePoolWs.disconnect();
        wsConnectedProjectId = null;
      }

      syncDashboardConfig(newProject);
    },
  );

  /**
   * 监听项目状态变化：动态管理 WebSocket 连接
   *
   * - 状态为 FINISHED（已完成）→ 断开所有 WS
   * - 其他非 CONFIGURING 状态 → 确保 WS 已连接
   *
   * 先判断 FINISHED（断开），再判断启动（连接），
   * 避免「已完成 → 启动」时旧连接残留。
   */
  watch(projectStatus, (newStatus, _oldStatus) => {
    const pid = selectedProject.value;
    if (!pid) return;

    // 项目已结束（FINISHED）→ 无需 isOver 倒计时与弹窗，清理相关状态
    if (newStatus === 'FINISHED') {
      waterLevelOver.value = false;
      continueEndTime.value = null;
      lastContinueTime.value = null;
    }

    // 非配置中 → 确保 WS 已连接
    if (
      newStatus !== 'CONFIGURING' && // 仅在 WS 尚未连接到此项目时才连接（避免重复）
      wsConnectedProjectId !== pid
    ) {
      fetchDashboardData(pid);
      fetchEventExecuteCounts(pid);
      fetchChartData(pid);
      fetchJobTasks(pid);
      fetchDevicePoolData(pid, selectedEvent.value?.eventId ?? null);
      wsConnectedProjectId = pid;
    }
  });

  /**
   * 监听事件选中变化：及时向 WebSocket 发送更新后的 eventId
   *
   * - 事件切换时，立即通过 WS 发送新的 { projectId, eventId }
   * - eventId 变为 null 时也会发送，确保服务端停止返回旧事件的 eventDeviceStatusNum
   * - 无 projectId 时跳过（此时 WS 已断开）
   */
  watch(
    () => selectedEvent.value?.eventId ?? null,
    (newEventId) => {
      const pid = selectedProject.value;
      if (pid) {
        fetchDevicePoolData(pid, newEventId);
      }
    },
  );

  /**
   * 设置时间轴上选中的事件
   *
   * 单事件选中时清空批量选中数组，确保单/批量互斥。
   */
  function setSelectedEvent(event: null | TimelineEvent) {
    selectedEvent.value = event;
    if (event) {
      batchSelectedEvents.value = [];
    }
  }

  /**
   * 设置时间轴上批量选中的事件
   *
   * 批量选中时清空单事件选中，确保单/批量互斥。
   *
   * @param events - 批量选中事件的完整对象数组
   */
  function setBatchSelectedEvents(events: TimelineEvent[]) {
    batchSelectedEvents.value = events;
    if (events.length > 0) {
      selectedEvent.value = null;
    }
  }

  /**
   * 更新当前选中事件的字段（合并更新）
   *
   * 由 StrategyCommandConsole 编辑后调用。
   * 设置 isUpdatingFromPinia 标志以通知 time-line 同步数据。
   *
   * @param data - 要更新的部分字段（与 selectedEvent 合并）
   */
  function updateSelectedEvent(data: Partial<TimelineEvent>) {
    if (!selectedEvent.value) return;
    isUpdatingFromPinia.value = true;
    selectedEvent.value = { ...selectedEvent.value, ...data };
  }

  /**
   * 批量更新所有选中事件的字段
   *
   * 将同一份数据合并应用到 batchSelectedEvents 中所有事件。
   * 由 StrategyCommandConsole 批量编辑后调用。
   *
   * @param data - 要批量应用的字段数据
   */
  function updateBatchEvents(data: Partial<TimelineEvent>) {
    if (batchSelectedEvents.value.length === 0) return;
    isUpdatingFromPinia.value = true;
    batchSelectedEvents.value = batchSelectedEvents.value.map((ev) => ({
      ...ev,
      ...data,
    }));
  }

  /**
   * 清空所有事件选中状态
   *
   * 同时清空单事件选中和批量选中。
   */
  function clearEventSelection() {
    selectedEvent.value = null;
    batchSelectedEvents.value = [];
    isUpdatingFromPinia.value = false;
  }

  /**
   * 当前选中模式（派生状态）
   *
   * - 'single': 单选模式（selectedEvent 不为 null）
   * - 'batch': 批量模式（batchSelectedEvents 不为空）
   * - 'none': 无选中
   */
  const selectionMode = computed<'batch' | 'none' | 'single'>(() => {
    if (batchSelectedEvents.value.length > 0) return 'batch';
    if (selectedEvent.value) return 'single';
    return 'none';
  });

  // ======================== 派生状态 ========================

  // ======================== 时间轴事件 ========================

  // ======================== 实时连接生命周期（页面离开 / 登出） ========================

  /** 实时连接是否已因页面离开而挂起（用于 resumeRealtime 判断） */
  let realtimeSuspended = false;

  /**
   * 释放所有实时资源：断开各路 WebSocket、取消待执行的批量同步定时器。
   *
   * 不清空选中项目（保留 localStorage 记忆），页面再次进入时由 resumeRealtime 恢复。
   * 页面 onBeforeUnmount / onDeactivated（keepAlive）调用。
   */
  function disposeRealtime() {
    // 待发送的批量同步落盘到原项目，避免离开页面丢失最后一次编辑
    flushPendingBatchSyncToOrigin();
    eventWs.disconnect();
    waterLevelWs.disconnect();
    jobTaskWs.disconnect();
    devicePoolWs.disconnect();
    wsConnectedProjectId = null;
    realtimeSuspended = true;
    // 丢弃仍在途的请求结果
    detailFetchSeq++;
    timelineFetchSeq++;
  }

  /**
   * 恢复实时连接（页面重新进入 / keepAlive 重新激活）。
   *
   * 仅在之前被 disposeRealtime 挂起时生效；先刷新项目详情与时间轴，再按状态建连。
   */
  async function resumeRealtime() {
    if (!realtimeSuspended) return;
    realtimeSuspended = false;
    const pid = selectedProject.value;
    if (!pid) return;
    fetchDevicePoolData(pid, selectedEvent.value?.eventId ?? null);
    await refreshProjectDetail();
    // 刷新期间可能又切走了项目 / 又被挂起
    if (selectedProject.value !== pid || realtimeSuspended) return;
    const status = selectedProjectDetail.value?.projectStatus;
    fetchTimelineEvents(pid).catch(() => {});
    if (!selectedProjectDetail.value || status === 'CONFIGURING') return;
    fetchDashboardData(pid);
    fetchEventExecuteCounts(pid);
    fetchChartData(pid);
    fetchJobTasks(pid);
    wsConnectedProjectId = pid;
  }

  /**
   * 重置所有状态到初始值
   *
   * 用于登出（resetAllStores）或测试环境恢复初始状态。
   */
  function $reset() {
    cancelPendingBatchSync(); // 登出场景不再落盘
    disposeRealtime();
    realtimeSuspended = false;
    selectedProject.value = null;
    selectedProjectDetail.value = null;
    selectedEvent.value = null;
    batchSelectedEvents.value = [];
    isUpdatingFromPinia.value = false;
    isTimelineLocked.value = false;
    commandFilter.value = {};
    projectStrategySeq++;
    projectStrategy.value = {};
    projectStrategyStatus.value = 'idle';
    taskList.value = [];
    devicePoolTab.value = 'standby';
    devicePoolProjectData.value = [];
    devicePoolEventData.value = [];
    dashboardCardConfig.value = [];
    dashboardCardData.value = {};
    waterLevelChartData.value = {
      timePoints: [],
      liveData: [],
      deviceData: [],
      naturalFlowData: [],
      _datetimes: [],
    };
    waterLevelOver.value = false;
    continueEndTime.value = null;
    lastContinueTime.value = null;
    jobTasks.value = [];
    commandList.value = [];
    timelineEvents.value = [];
    eventExecuteCounts.value = new Map();
    eventStatusMap.value = new Map();
    eventTotalDevices.value = new Map();
    eventExecuteStats.value = new Map();
    eventFlags.value = new Map();
    cancelPendingBatchSync();
  }

  return {
    // ---- 状态（只读，通过 actions 修改） ----
    batchSelectedEvents,
    devicePoolTab,
    isTimelineLocked,
    isUpdatingFromPinia,
    projectStrategy,
    projectStrategyStatus,
    selectedEvent,
    selectedProject,
    selectedProjectDetail,

    consumePendingMatrixCluster,
    pendingMatrixCluster,
    setPendingMatrixCluster,

    // ---- 设备池 ----
    standbyDevicesTotal,
    eventRelatedDevicesTotal,

    // ---- 指令监视台 ----
    abnormalEvents,
    clearCommandFilter,
    commandFilter,
    commandList,
    setCommandFilter,

    // ---- 时间轴事件 ----
    timelineEvents,

    // ---- 事件执行数量（WebSocket 实时推送） ----
    eventExecuteCounts,

    // ---- 事件状态映射（WebSocket 实时推送） ----
    eventStatusMap,
    eventTotalDevices,

    // ---- 事件执行统计（WebSocket 实时推送） ----
    eventExecuteStats,

    // ---- 事件级标记：霸屏 / 设备不足（WebSocket 实时推送） ----
    eventFlags,

    // ---- 仪表盘数据 ----
    dashboardCardConfig,
    dashboardCardData,
    waterLevelChartData,
    waterLevelOver,
    continueEndTime,
    lastContinueTime,
    liveCountdownMinutes,
    liveCountdownMs,

    // ---- 调度任务（WebSocket 实时推送） ----
    jobTasks,

    // ---- 设备池数据（WebSocket 实时推送） ----
    devicePoolProjectData,
    devicePoolEventData,

    // ---- 任务列表（全局共享） ----
    taskList,
    taskListLoading,

    // ---- 派生（computed，自动响应） ----
    selectionMode,

    clearEventSelection,
    selectProject,
    setBatchSelectedEvents,
    setDevicePoolTab,
    setSelectedEvent,
    toggleTimelineLock,
    updateBatchEvents,
    updateSelectedEvent,

    // ---- 仪表盘操作 ----
    syncDashboardConfig,
    fetchDashboardData,
    fetchChartData,
    fetchEventExecuteCounts,
    fetchJobTasks,
    fetchDevicePoolData,
    refreshProjectDetail,
    fetchProjectStrategy,
    saveProjectStrategy,

    // ---- 指令操作 ----
    clearCommands,

    // ---- 时间轴事件操作 ----
    fetchTimelineEvents,
    addTimelineEvent,
    updateTimelineEvent,
    deleteTimelineEvent,
    batchUpdateTimelineEvents,
    cancelPendingBatchSync,
    skipNextBatchSync,

    // ---- 任务列表操作 ----
    fetchTaskList,

    // ---- 工具 ----
    disposeRealtime,
    resumeRealtime,
    $reset,
  };
});
