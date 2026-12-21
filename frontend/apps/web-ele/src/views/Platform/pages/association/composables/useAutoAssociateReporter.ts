import { reactive } from 'vue';

/** 日志级别：决定日志条目的颜色与图标 */
export type AutoAssociateLogLevel = 'error' | 'info' | 'success' | 'warning';

/** 步骤状态：pending 未开始、running 进行中、其余为终态 */
export type AutoAssociateStepStatus =
  | 'error'
  | 'pending'
  | 'running'
  | 'skipped'
  | 'success'
  | 'warning';

export interface AutoAssociateLogEntry {
  id: number;
  level: AutoAssociateLogLevel;
  text: string;
  /** HH:mm:ss.SSS，便于对齐后端日志排查时序 */
  time: string;
}

/** 逐设备绑定明细：一次自动关联里每台被写入的设备各一条 */
export interface AutoAssociateBindDetail {
  accountIds: string[];
  /** 账号展示名，与 accountIds 一一对应 */
  accountNames: string[];
  deviceId: string;
  deviceIp: string;
  failReason?: string;
  proxyId?: string;
  /** 代理展示文案（地区 + IP） */
  proxyText?: string;
  status: 'FAILED' | 'SUCCESS';
}

/** 提交给后端的执行记录，字段与 AutoAssociateLogSaveDTO 对齐 */
export interface AutoAssociateLogRecord {
  accountCount: number;
  batchId: string;
  bindCount: number;
  costMs: number;
  details: AutoAssociateBindDetail[];
  deviceCount: number;
  failReason?: string;
  failStage?: string;
  logs: Array<{ level: string; text: string; time: string }>;
  proxyCount: number;
  status: 'FAILED' | 'PARTIAL' | 'SUCCESS';
}

export interface AutoAssociateStep {
  detail: string;
  key: string;
  status: AutoAssociateStepStatus;
  title: string;
}

export interface AutoAssociateReporterState {
  /** 本次选择的账号数 */
  accountCount: number;
  /** 批次号：前端生成，服务端按它幂等去重 */
  batchId: string;
  /** 逐设备绑定明细，结束时随记录一起提交 */
  details: AutoAssociateBindDetail[];
  /** 本次选择的设备数（含被锁定的） */
  deviceCount: number;
  /** 结束时间戳，未结束时为 0 */
  endedAt: number;
  /** 用户主动取消：既不算成功也不算失败，不写执行记录 */
  cancelled: boolean;
  failed: boolean;
  /** 中止发生的阶段 key，未中止为空 */
  failedStage: string;
  finished: boolean;
  logs: AutoAssociateLogEntry[];
  /** 0-100，进行中最多 99，finish/fail 后才到 100 */
  progress: number;
  /** 本次选择的代理数 */
  proxyCount: number;
  /** 开始时间戳，未开始时为 0 */
  startedAt: number;
  steps: AutoAssociateStep[];
  summary: string;
  /** 进度弹窗是否可见，由 start() 打开 */
  visible: boolean;
}

export interface AutoAssociateStepDefine {
  key: string;
  title: string;
}

export interface AutoAssociateReporter {
  /** 进入某个步骤：置为 running 并记录日志 */
  beginStep: (key: string, detail?: string) => void;
  /** 结束某个步骤：置为终态，可选补充说明 */
  endStep: (
    key: string,
    status?: AutoAssociateStepStatus,
    detail?: string,
  ) => void;
  /** 结束任务：成功收尾（进度 100%） */
  finish: (summary?: string) => void;
  /** 结束任务：失败/中止收尾 */
  fail: (summary?: string) => void;
  /** 结束任务：用户主动取消，不写执行记录 */
  cancel: (summary?: string) => void;
  /** 追加一条日志 */
  log: (level: AutoAssociateLogLevel, text: string) => void;
  /** 记录一台设备的绑定结果，结束时汇总成执行记录 */
  recordBind: (detail: AutoAssociateBindDetail) => void;
  /** 本次选择的规模：设备数（含锁定）、账号数、代理数 */
  setCounts: (counts: {
    accountCount: number;
    deviceCount: number;
    proxyCount: number;
  }) => void;
  /** 当前任务状态（响应式，直接用于模板） */
  state: AutoAssociateReporterState;
  /** 开始任务：重置状态、展开弹窗 */
  start: (steps: AutoAssociateStepDefine[]) => void;
  /** 汇总成可提交的执行记录；未开始过时返回 null */
  toRecord: () => AutoAssociateLogRecord | null;
}

/** 步骤终态表：pending/running 之外都算已结束 */
const TERMINAL_STATUSES: Record<AutoAssociateStepStatus, boolean> = {
  error: true,
  pending: false,
  running: false,
  skipped: true,
  success: true,
  warning: true,
};

/** 批次号：时间戳 + 随机后缀，够本地唯一即可 */
function createBatchId() {
  const now = new Date();
  const pad = (value: number, width = 2) =>
    String(value).padStart(width, '0');
  const stamp = `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(
    now.getDate(),
  )}${pad(now.getHours())}${pad(now.getMinutes())}${pad(
    now.getSeconds(),
  )}${pad(now.getMilliseconds(), 3)}`;
  return `AA${stamp}${Math.random().toString(36).slice(2, 8).toUpperCase()}`;
}

let logSeed = 0;

/** 日志时间：本地时区 HH:mm:ss.SSS */
function nowText() {
  const date = new Date();
  const two = (value: number) => String(value).padStart(2, '0');
  return `${two(date.getHours())}:${two(date.getMinutes())}:${two(
    date.getSeconds(),
  )}.${String(date.getMilliseconds()).padStart(3, '0')}`;
}

/**
 * 自动关联的执行进度与日志上报器。
 *
 * 自动关联是纯前端配对（不改服务端数据），用户只能看到一个最终提示，
 * 无法判断「跳过了哪些设备、代理怎么分的、校验卡在哪」；这里把执行过程
 * 拆成步骤 + 日志，弹窗实时展示。
 *
 * 用法：调用方 `start()` 后逐步 `beginStep/endStep/log`，最后 `finish/fail`。
 */
export function useAutoAssociateReporter(): AutoAssociateReporter {
  const state = reactive<AutoAssociateReporterState>({
    accountCount: 0,
    batchId: '',
    cancelled: false,
    details: [],
    deviceCount: 0,
    endedAt: 0,
    failed: false,
    failedStage: '',
    finished: false,
    logs: [],
    progress: 0,
    proxyCount: 0,
    startedAt: 0,
    steps: [],
    summary: '',
    visible: false,
  });

  /** 中止原因：只保留失败时的文案，成功收尾的 summary 不算原因 */
  let failReason = '';

  /** 按步骤终态重算进度：进行中的步骤算半步，未完成时最多 99% */
  function refreshProgress() {
    const total = state.steps.length;
    if (total === 0) {
      state.progress = 0;
      return;
    }
    let done = 0;
    let running = 0;
    for (const step of state.steps) {
      if (TERMINAL_STATUSES[step.status]) done += 1;
      else if (step.status === 'running') running += 1;
    }
    const ratio = (done + running * 0.5) / total;
    const percent = Math.round(ratio * 100);
    state.progress = state.finished ? 100 : Math.min(99, Math.max(0, percent));
  }

  function log(level: AutoAssociateLogLevel, text: string) {
    const content = String(text ?? '').trim();
    if (!content) return;
    logSeed += 1;
    state.logs.push({
      id: logSeed,
      level,
      text: content,
      time: nowText(),
    });
  }

  function start(steps: AutoAssociateStepDefine[]) {
    logSeed += 1;
    failReason = '';
    state.accountCount = 0;
    state.batchId = createBatchId();
    state.details = [];
    state.deviceCount = 0;
    state.logs = [];
    state.proxyCount = 0;
    state.steps = steps.map((step) => ({
      detail: '',
      key: step.key,
      status: 'pending',
      title: step.title,
    }));
    state.startedAt = Date.now();
    state.endedAt = 0;
    state.cancelled = false;
    state.failed = false;
    state.failedStage = '';
    state.finished = false;
    state.progress = 0;
    state.summary = '';
    state.visible = true;
  }

  function setCounts(counts: {
    accountCount: number;
    deviceCount: number;
    proxyCount: number;
  }) {
    state.accountCount = counts.accountCount;
    state.deviceCount = counts.deviceCount;
    state.proxyCount = counts.proxyCount;
  }

  function beginStep(key: string, detail?: string) {
    const step = state.steps.find((item) => item.key === key);
    if (!step) return;
    step.status = 'running';
    if (detail) step.detail = detail;
    refreshProgress();
  }

  function endStep(
    key: string,
    status: AutoAssociateStepStatus = 'success',
    detail?: string,
  ) {
    const step = state.steps.find((item) => item.key === key);
    if (!step) return;
    step.status = status;
    if (detail) step.detail = detail;
    // 中止阶段以第一个置为 error 的步骤为准，便于事后按阶段统计
    if (status === 'error' && !state.failedStage) state.failedStage = key;
    refreshProgress();
  }

  function recordBind(detail: AutoAssociateBindDetail) {
    state.details.push({
      ...detail,
      accountIds: [...detail.accountIds],
      accountNames: [...detail.accountNames],
    });
  }

  function finish(summary?: string) {
    state.cancelled = false;
    state.finished = true;
    state.failed = false;
    state.endedAt = Date.now();
    if (summary) state.summary = summary;
    refreshProgress();
  }

  function fail(summary?: string) {
    state.cancelled = false;
    state.finished = true;
    state.failed = true;
    state.endedAt = Date.now();
    if (summary) {
      state.summary = summary;
      failReason = summary;
    }
    refreshProgress();
  }

  /** 用户主动取消：不记失败，也不落执行记录 */
  function cancel(summary?: string) {
    state.cancelled = true;
    state.finished = true;
    state.failed = false;
    state.endedAt = Date.now();
    if (summary) state.summary = summary;
    refreshProgress();
  }

  /**
   * 汇总成执行记录。
   *
   * 状态口径与后端一致：有明细时按明细里成功的条数判定，
   * 避免「部分设备写入后中止」被记成整体失败。
   */
  function toRecord(): AutoAssociateLogRecord | null {
    if (!state.startedAt || state.cancelled) return null;
    const successCount = state.details.filter(
      (item) => item.status === 'SUCCESS',
    ).length;
    let status: AutoAssociateLogRecord['status'] = 'SUCCESS';
    if (state.details.length > 0) {
      if (successCount === 0) status = 'FAILED';
      else if (successCount < state.details.length || state.failed) {
        status = 'PARTIAL';
      }
    } else if (state.failed) {
      status = 'FAILED';
    }
    return {
      accountCount: state.accountCount,
      batchId: state.batchId,
      bindCount: successCount,
      costMs: Math.max(0, (state.endedAt || Date.now()) - state.startedAt),
      details: state.details.map((item) => ({ ...item })),
      deviceCount: state.deviceCount,
      failReason: state.failed ? failReason || state.summary : undefined,
      failStage: state.failedStage || undefined,
      logs: state.logs.map(({ level, text, time }) => ({ level, text, time })),
      proxyCount: state.proxyCount,
      status,
    };
  }

  return {
    beginStep,
    cancel,
    endStep,
    fail,
    finish,
    log,
    recordBind,
    setCounts,
    start,
    state,
    toRecord,
  };
}
