import { computed, ref } from 'vue';

import { defineStore } from 'pinia';

import { ElMessage } from 'element-plus';

import {
  type ProjectOverview,
  type RemoteAction,
  type RemoteIssueAck,
  type RemoteIssueMessage,
  type RemoteResult,
  type RemoteControlServerMessage,
  useRemoteControlWebSocket,
} from '#/composables/useRemoteControlWebSocket';
import { useRemoteControlI18n } from '#/views/remote-control/i18n';

/** 遥控器可执行的动作（与后端对齐） */
export type RemoteControlAction = RemoteAction;

/** 待确认执行的指令（确认弹窗） */
export interface PendingAction {
  name: string;
  scope: string;
  action: RemoteControlAction;
}

/** 跟随某条指令执行结果的记录 */
export interface RemoteResultRecord {
  requestId: string;
  jobTaskId: number;
  status: string;
  deviceId: string;
  finishTime: string;
  message: string;
}

/** 单次指令（requestId）的多设备执行进度（设计 §5） */
export interface ProgressGroup {
  requestId: string;
  total: number;
  completed: number;
  failed: number;
  results: RemoteResultRecord[];
}

/** 正在运行的事件（后端推送） */
export interface RunningEvent {
  id: string;
  title: string;
  successCount: number;
  total: number;
}

/** 通用临时动作（含图标，name 为稳定标识，与后端 RemoteAction 对齐） */
export const eventKinds: { name: RemoteControlAction; icon: string }[] = [
  { name: 'LIKE', icon: '♡' },
  { name: 'COMMENT', icon: '⌁' },
  // { name: 'FOLLOW', icon: '✚' },
  // { name: 'FORWARD', icon: '↗' },
  // { name: 'COLLECT', icon: '☆' },
  // { name: 'YH', icon: '❋' },
];

/** 需要 content 参数的动作 */
const CONTENT_ACTIONS: RemoteControlAction[] = ['COMMENT'];

/** 生成 requestId（与服务端约定一致：req-YYYYMMDD-序列） */
let requestSeq = 0;
function createRequestId(): string {
  const date = new Date();
  const yyyymmdd = [
    date.getFullYear(),
    String(date.getMonth() + 1).padStart(2, '0'),
    String(date.getDate()).padStart(2, '0'),
  ].join('');
  requestSeq = (requestSeq % 999) + 1;
  return `req-${yyyymmdd}-${String(requestSeq).padStart(3, '0')}`;
}

export const useRemoteControlStore = defineStore('remoteControl', () => {
  // 自建 i18n：由 URL 参数 i18n 驱动（不依赖框架内 i18n）
  const { t, kindLabel } = useRemoteControlI18n();
  // WebSocket 连接（由 store 统一管理生命周期与指令发送）
  const ws = useRemoteControlWebSocket();

  /** 当前项目 ID（从路由 query 读取） */
  const projectId = ref<string>('');

  // ========== 项目概览（来自 project_overview 推送） ==========
  /** 项目名称 */
  const projectName = ref('');
  /** 项目状态（EXECUTING / FINISHED / ...） */
  const projectStatus = ref('');
  /** 项目状态名称 */
  const projectStatusName = ref('');
  /** 设备在线数 */
  const onlineCount = ref(0);
  /** 设备总数 */
  const totalDevices = ref(0);
  /** 空闲设备数 */
  const idleCount = ref(0);
  /** 活跃设备数 */
  const activeCount = ref(0);
  /** 直播间状态 */
  const liveRoomStatus = ref<'LIVE' | 'OVER' | 'UNKNOWN'>('UNKNOWN');
  /** 直播间是否结束 */
  const liveRoomIsOver = ref(false);
  /** 目标水位 */
  const targetWaterLevel = ref(0);
  /** 概览更新时间 */
  const overviewUpdateTime = ref('');

  // ========== 指令 & 结果 ==========
  /** 当前选中的通用事件动作 */
  const action = ref<RemoteControlAction>('LIKE');

  /** 范围值 / 指令数量（字符串，仅数字，LIKE 等为执行次数） */
  const range = ref('10');

  /** 临时评论/内容 */
  const content = ref('');

  /** 评论跳转链接（contentVars.target_url） */
  const targetUrl = ref('');

  /** 评论关键词（contentVars.key_word） */
  const keyword = ref('');

  /** 待确认执行的指令（非空时显示确认弹窗） */
  const pending = ref<PendingAction | null>(null);

  /** 弹窗可见状态（独立于 pending，控制关闭动画） */
  const dialogVisible = ref(false);

  /** 顶部通知文案 */
  const notice = ref(t('noticeIdle'));

  /** 指令记录（最多保留 4 条） */
  const records = ref<string[]>([]);

  /** 异步执行结果记录（remote_result） */
  const results = ref<RemoteResultRecord[]>([]);

  /** ack 受理的 jobTask 总数（按 requestId 记录，用于多设备进度条 total） */
  const ackTotals = ref<Record<string, number>>({});

  /** 执行按钮 loading（防重复点击） */
  const executeLoading = ref(false);

  /** 最近一次请求的 requestId（用于结果关联显示） */
  const lastRequestId = ref('');

  /** 正在运行的事件列表（后端推送） */
  const runningEvents = ref<RunningEvent[]>([
    // { id: 'req-001', title: '点赞范围 +100', successCount: 15, total: 100 },
    // { id: 'req-002', title: '点赞范围 +15', successCount: 15, total: 15 },
    // { id: 'req-003', title: '评论「1 2 3 4 5 6 7 8」', successCount: 2, total: 8 },
  ]);

  /** 指令数量是否合法（1–1000） */
  const validRange = computed(() => {
    const value = Number(range.value);
    return value > 0 && value <= 1000;
  });

  /**
   * 按 requestId 归组的执行进度（设计 §5 多设备进度条）。
   * - total = ack.jobTaskIds.length（受理总数）
   * - completed = 已收到 remote_result 条数
   * - failed = status ∈ {FAIL, TIMEOUT, CANCEL, FAILED} 的条数
   * - 顺序：与 results 一致（最新指令在前）
   */
  const progressGroups = computed<ProgressGroup[]>(() => {
    const seen = new Set<string>();
    const groups: ProgressGroup[] = [];
    for (const r of results.value) {
      if (!seen.has(r.requestId)) {
        seen.add(r.requestId);
        groups.push({
          requestId: r.requestId,
          total: 0,
          completed: 0,
          failed: 0,
          results: [],
        });
      }
      const group = groups.find((g) => g.requestId === r.requestId)!;
      group.results.push(r);
      group.completed++;
      const status = r.status.toUpperCase();
      if (
        status === 'FAIL' ||
        status === 'TIMEOUT' ||
        status === 'CANCEL' ||
        status === 'FAILED'
      ) {
        group.failed++;
      }
    }
    for (const g of groups) {
      g.total = ackTotals.value[g.requestId] || g.completed;
    }
    return groups;
  });

  /** 通用临时动作的可读名称 */
  const genericName = computed(() => {
    if (action.value === 'COMMENT') {
      return t('commentValue', {
        content: content.value || t('commentPlaceholder'),
      });
    }
    return t('rangeValue', {
      action: kindLabel(action.value),
      count: range.value || 0,
    });
  });

  /** 立即执行按钮是否禁用 */
  const executeDisabled = computed(() => {
    if (executeLoading.value) return true;
    if (CONTENT_ACTIONS.includes(action.value)) {
      return countCommentLines(content.value) === 0;
    }
    return !validRange.value;
  });

  /** 设置项目 ID */
  function setProjectId(id: string) {
    projectId.value = id;
  }

  /** 应用项目概览（project_overview，v3.1 三组嵌套结构） */
  function applyProjectOverview(overview: ProjectOverview) {
    const info = overview.projectInfo ?? {};
    const devs = overview.devices ?? {};
    const rt = overview.rt ?? {};

    projectName.value = info.projectName ?? projectName.value;
    projectStatus.value = info.projectStatus ?? projectStatus.value;
    projectStatusName.value = info.projectStatusName ?? projectStatusName.value;
    targetWaterLevel.value = info.targetWaterLevel ?? 0;

    onlineCount.value = devs.onlineCount ?? 0;
    totalDevices.value = devs.totalCount ?? 0;
    idleCount.value = devs.idleCount ?? 0;
    activeCount.value = devs.activeCount ?? 0;

    liveRoomStatus.value = rt.liveRoomStatus ?? 'UNKNOWN';
    liveRoomIsOver.value = rt.liveRoomIsOver ?? false;
    overviewUpdateTime.value = rt.updateTime ?? '';

    const tp = rt.taskProgress;
    if (tp) {
      runningEvents.value = Object.entries(tp).map(([id, item]) => ({
        id,
        title: item.name ?? kindLabel(item.action),
        successCount: item.completed,
        total: item.total,
      }));
    }
  }

  /** 处理指令受理确认（remote_issue_ack） */
  function handleAck(ack: RemoteIssueAck) {
    lastRequestId.value = ack.requestId;
    // 记录受理设备总数（进度条 total，设计 §5.2）
    ackTotals.value[ack.requestId] = (ack.jobTaskIds ?? []).length;
    if (ack.accepted) {
      notice.value = ack.message;
    } else {
      ElMessage.error(ack.message || t('genericEventDesc'));
    }
    // 始终 push 记录，展示每次执行结果
    addRecord(`${genericName.value} · ${ack.message}`);
  }

  /** 处理异步执行结果（remote_result） */
  function handleResult(result: RemoteResult) {
    const record: RemoteResultRecord = {
      requestId: result.requestId,
      jobTaskId: result.jobTaskId,
      status: result.status,
      deviceId: result.deviceId,
      finishTime: result.finishTime,
      message: result.message,
    };
    results.value = [record, ...results.value];
    trimResults();
  }

  /**
   * 限制结果条数（默认 200）：按 requestId 统计，
   * 仅裁剪「已收齐（completed >= total）」的旧指令结果，
   * 进行中（未收齐）指令的结果永不裁剪，保证多设备进度条完整。
   */
  const MAX_RESULTS = 200;
  function trimResults() {
    if (results.value.length <= MAX_RESULTS) return;

    const counts = new Map<string, number>();
    for (const r of results.value) {
      counts.set(r.requestId, (counts.get(r.requestId) ?? 0) + 1);
    }

    const trimmed: RemoteResultRecord[] = [];
    for (const r of results.value) {
      const total = ackTotals.value[r.requestId] ?? 0;
      const count = counts.get(r.requestId) ?? 0;
      const isComplete = total > 0 && count >= total;
      if (trimmed.length < MAX_RESULTS || !isComplete) {
        trimmed.push(r);
      }
    }
    results.value = trimmed;
  }

  function addRecord(content: string) {
    const time = new Date().toLocaleTimeString('zh-CN', { hour12: false });
    records.value = [`${time}　${content}`, ...records.value];
  }

  /** 连接 WebSocket 并注册消息处理 */
  function connect(pid: string, locale: string) {
    ws.connect(
      pid,
      locale,
      (data: RemoteControlServerMessage) => {
        switch (data.type) {
          case 'project_overview':
            applyProjectOverview(data);
            break;
          case 'remote_issue_ack':
            handleAck(data);
            break;
          case 'remote_result':
            handleResult(data);
            break;
        }
      },
      (message: string) => {
        // 服务端错误帧（如 {"error":"项目不存在: 1572"}）：
        // 提示后断开连接，避免无效连接持续占用
        ElMessage.error(message);
        notice.value = message;
        ws.disconnect();
      },
    );
  }

  /** 刷新项目概览（发 refresh） */
  function refreshOverview() {
    ws.refresh();
  }

  /** 弹出确认弹窗 */
  function confirmAction(act: PendingAction) {
    pending.value = act;
    dialogVisible.value = true;
  }

  /** 关闭确认弹窗（触发关闭动画，不清 pending） */
  function closeDialog() {
    dialogVisible.value = false;
  }

  /** 确认弹窗关闭动画结束后清理 pending */
  function cancelAction() {
    pending.value = null;
  }

  /** 切换通用事件动作（同时清空不相关的输入） */
  function setKind(value: RemoteControlAction) {
    action.value = value;
    if (value === 'COMMENT') {
      range.value = '';
    } else {
      content.value = '';
    }
  }

  /** 更新范围值（仅保留数字） */
  function setRange(raw: string) {
    range.value = raw.replace(/\D/g, '');
  }

  /** 更新评论跳转链接 */
  function setTargetUrl(raw: string) {
    targetUrl.value = raw;
  }

  /** 更新评论关键词 */
  function setKeyword(raw: string) {
    keyword.value = raw;
  }

  /** 统计评论有效行数（按换行拆分，去空白后为空则过滤） */
  function countCommentLines(text: string): number {
    if (!text) return 0;
    return text
      .split('\n')
      .filter((line) => line.trim().length > 0).length;
  }

  /** 请求执行通用临时事件 */
  function requestExecute() {
    const rawCount =
      action.value === 'COMMENT'
        ? countCommentLines(content.value)
        : Number(range.value) || 0;
    const scopeCount = Math.min(rawCount, 10);

    confirmAction({
      name: genericName.value,
      scope: t('onlineScope', { count: scopeCount }),
      action: action.value,
    });
  }

  /** 确认执行（弹窗确认后触发）—— 指令经 WebSocket remote_issue 发送 */
  async function execute() {
    const current = pending.value;
    if (!current) return;
    if (executeLoading.value) return;

    executeLoading.value = true;
    try {
      const requestId = createRequestId();
      const payload: RemoteIssueMessage = {
        type: 'remote_issue',
        requestId,
        payload: {
          action: current.action,
        },
      };
      if (CONTENT_ACTIONS.includes(current.action)) {
        payload.payload.content = content.value.trim();
        const vars: Record<string, string> = {};
        if (targetUrl.value.trim()) vars.target_url = targetUrl.value.trim();
        if (keyword.value.trim()) vars.key_word = keyword.value.trim();
        if (Object.keys(vars).length > 0) payload.payload.contentVars = vars;
      } else {
        payload.payload.deviceCount = Number(range.value) || 1;
      }

      const sent = ws.sendRemoteIssue(payload);
      if (!sent) {
        ElMessage.error(t('wsNotReady'));
        return;
      }

      if (CONTENT_ACTIONS.includes(current.action)) {
        content.value = '';
      } else {
        range.value = '';
      }

      lastRequestId.value = requestId;
      dialogVisible.value = false;
      pending.value = null;
    } catch (err: any) {
      ElMessage.error(err?.message || t('genericEventDesc'));
    } finally {
      executeLoading.value = false;
    }
  }

  /** 重置状态（页面卸载时调用） */
  function reset() {
    ws.disconnect();
    projectId.value = '';
    projectName.value = '';
    projectStatus.value = '';
    projectStatusName.value = '';
    onlineCount.value = 0;
    totalDevices.value = 0;
    idleCount.value = 0;
    activeCount.value = 0;
    liveRoomStatus.value = 'UNKNOWN';
    liveRoomIsOver.value = false;
    targetWaterLevel.value = 0;
    overviewUpdateTime.value = '';
    action.value = 'LIKE';
    range.value = '100';
    content.value = '';
    targetUrl.value = '';
    keyword.value = '';
    pending.value = null;
    notice.value = t('noticeIdle');
    records.value = [];
    results.value = [];
    ackTotals.value = {};
    executeLoading.value = false;
    lastRequestId.value = '';
    runningEvents.value = [];
  }

  return {
    $reset: reset,
    action,
    activeCount,
    applyProjectOverview,
    cancelAction,
    connect,
    confirmAction,
    content,
    closeDialog,
    dialogVisible,
    execute,
    executeDisabled,
    executeLoading,
    genericName,
    idleCount,
    keyword,
    lastRequestId,
    liveRoomIsOver,
    liveRoomStatus,
    notice,
    onlineCount,
    overviewUpdateTime,
    pending,
    progressGroups,
    projectId,
    projectName,
    projectStatus,
    projectStatusName,
    range,
    records,
    refreshOverview,
    requestExecute,
    reset,
    results,
    runningEvents,
    setKind,
    setKeyword,
    setProjectId,
    setRange,
    setTargetUrl,
    targetUrl,
    targetWaterLevel,
    totalDevices,
    validRange,
  };
});
