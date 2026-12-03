/**
 * 高性能模式设置页的纯逻辑：表单模型、校验、脱敏占位处理、状态映射、重启轮询。
 * 不依赖 Vue / Element Plus，便于单测。校验返回的是 i18n key（highPerformance.errors.*），由页面翻译。
 */
import type {
  LiteSwitchStatus,
  SavedCache,
  SavedDb,
  SavedJob,
  SavedStorage,
} from '#/api/core/lite-switch';

export const SECRET_MASK = '******';

export type Errors<T> = Partial<Record<keyof T, string>>;

// ---------------------------------------------------------------- 表单模型

export interface CacheForm {
  database: null | number;
  host: string;
  mode: 'local' | 'redis';
  password: string;
  port: null | number;
  ssl: boolean;
}
export interface JobForm {
  accessToken: string;
  adminAddresses: string;
  adminPassword: string;
  adminUser: string;
  appname: string;
  executorIp: string;
  executorPort: null | number;
  groupId: null | number;
  mode: 'local' | 'xxl';
}
export interface StorageForm {
  accessKey: string;
  bucketPrefix: string;
  endpoint: string;
  secretKey: string;
}
export interface DbForm {
  dbGateway: string;
  dbRx: string;
  dbStandard: string;
  host: string;
  password: string;
  port: null | number;
  username: string;
}

/** 凭据：已设置 → 占位 ******；未设置 → 空串 */
export function secretFromSaved(value: string | undefined, configured: boolean) {
  return configured ? SECRET_MASK : value && value !== SECRET_MASK ? value : '';
}

export function cacheFormFromSaved(s: SavedCache): CacheForm {
  return {
    database: s.database ?? 2,
    host: s.host ?? '',
    mode: s.mode,
    password: secretFromSaved(s.password, s.configured?.password),
    port: s.port ?? 6379,
    ssl: !!s.ssl,
  };
}
export function jobFormFromSaved(s: SavedJob): JobForm {
  return {
    accessToken: secretFromSaved(s.accessToken, s.configured?.accessToken),
    adminAddresses: s.adminAddresses ?? '',
    adminPassword: secretFromSaved(s.adminPassword, s.configured?.adminPassword),
    adminUser: s.adminUser ?? '',
    appname: s.appname ?? '',
    executorIp: s.executorIp ?? '',
    executorPort: s.executorPort ?? 9997,
    groupId: s.groupId ?? null,
    mode: s.mode,
  };
}
export function storageFormFromSaved(s: SavedStorage): StorageForm {
  return {
    accessKey: s.accessKey ?? '',
    bucketPrefix: s.bucketPrefix ?? '',
    endpoint: s.endpoint ?? '',
    secretKey: secretFromSaved(s.secretKey, s.configured?.secretKey),
  };
}
export function dbFormFromSaved(s: SavedDb): DbForm {
  return {
    dbGateway: s.dbNames?.gateway ?? 'gy_gateway',
    dbRx: s.dbNames?.rx ?? 'callfans_rx',
    dbStandard: s.dbNames?.standard ?? 'callfans-standard',
    host: s.host ?? '',
    password: secretFromSaved(s.password, s.configured?.password),
    port: s.port ?? 3306,
    username: s.username ?? '',
  };
}

/** 表单是否有未保存的修改（深比较） */
export function isDirty<T extends object>(form: T, saved: T) {
  return JSON.stringify(form) !== JSON.stringify(saved);
}

// ---------------------------------------------------------------- 校验

const HOST_RE = /^[\w][\w.-]{0,252}$/;
const IPV6_RE = /^\[[\da-f:.]{2,45}\]$/i;
const APPNAME_RE = /^[\w.-]{1,64}$/;
const DBNAME_RE = /^[\w-]{1,64}$/;
const BUCKET_RE = /^[\da-z][\d.a-z-]{0,61}[\da-z]$|^[\da-z]$/;
// eslint-disable-next-line no-control-regex
const CTL_RE = /[\u0000-\u001F\u007F]/;

export function validHost(v: string) {
  const t = v.trim();
  if (!t || /[/:@?\s]/.test(t.replace(IPV6_RE, ''))) return false;
  return HOST_RE.test(t) || IPV6_RE.test(t);
}
export function validPort(v: null | number | undefined) {
  return typeof v === 'number' && Number.isInteger(v) && v >= 1 && v <= 65_535;
}
/** 只接受 http / https，不允许 URL 里带账号密码 */
export function validHttpUrl(v: string) {
  try {
    const u = new URL(v.trim());
    return (
      (u.protocol === 'http:' || u.protocol === 'https:') &&
      !!u.hostname &&
      !u.username &&
      !u.password
    );
  } catch {
    return false;
  }
}
function hasCtl(v: string) {
  return CTL_RE.test(v);
}

const E = 'highPerformance.errors.';

export function validateCache(f: CacheForm): Errors<CacheForm> {
  const e: Errors<CacheForm> = {};
  if (f.mode === 'redis') {
    if (!f.host.trim()) e.host = `${E}hostRequired`;
    else if (!validHost(f.host)) e.host = `${E}hostFormat`;
    if (!validPort(f.port)) e.port = `${E}portRange`;
  } else if (f.host.trim() && !validHost(f.host)) {
    e.host = `${E}hostFormat`;
  }
  if (f.database !== null && !(Number.isInteger(f.database) && f.database >= 0 && f.database <= 255)) e.database = `${E}dbIndex`;
  if (hasCtl(f.password)) e.password = `${E}illegalChar`;
  return e;
}

export function validateJob(f: JobForm): Errors<JobForm> {
  const e: Errors<JobForm> = {};
  const addr = f.adminAddresses.trim();
  if (f.mode === 'xxl' && !addr) e.adminAddresses = `${E}addressRequired`;
  else if (addr) {
    const parts = addr.split(',').map((x) => x.trim());
    if (parts.length > 5 || parts.some((p) => !validHttpUrl(p) || hasCtl(p))) e.adminAddresses = `${E}urlFormat`;
  }
  if (f.executorIp.trim() && !validHost(f.executorIp)) e.executorIp = `${E}hostFormat`;
  if (f.executorPort !== null && !validPort(f.executorPort)) e.executorPort = `${E}portRange`;
  if (f.groupId !== null && !(Number.isInteger(f.groupId) && f.groupId >= 1)) e.groupId = `${E}groupId`;
  if (f.appname.trim() && !APPNAME_RE.test(f.appname.trim())) e.appname = `${E}appname`;
  for (const k of ['adminUser', 'adminPassword', 'accessToken'] as const) {
    if (hasCtl(f[k])) e[k] = `${E}illegalChar`;
  }
  return e;
}

export function validateStorage(f: StorageForm): Errors<StorageForm> {
  const e: Errors<StorageForm> = {};
  if (f.endpoint.trim() && !validHttpUrl(f.endpoint)) e.endpoint = `${E}urlFormat`;
  if (f.bucketPrefix.trim() && !BUCKET_RE.test(f.bucketPrefix.trim())) e.bucketPrefix = `${E}bucket`;
  for (const k of ['accessKey', 'secretKey'] as const) {
    if (hasCtl(f[k])) e[k] = `${E}illegalChar`;
  }
  return e;
}

export function validateDb(f: DbForm): Errors<DbForm> {
  const e: Errors<DbForm> = {};
  if (f.host.trim() && !validHost(f.host)) e.host = `${E}hostFormat`;
  if (f.port !== null && !validPort(f.port)) e.port = `${E}portRange`;
  for (const k of ['dbStandard', 'dbGateway', 'dbRx'] as const) {
    if (!DBNAME_RE.test(f[k].trim())) e[k] = `${E}dbName`;
  }
  for (const k of ['username', 'password'] as const) {
    if (hasCtl(f[k])) e[k] = `${E}illegalChar`;
  }
  return e;
}

// ---------------------------------------------------------------- 请求体（脱敏占位处理）

/**
 * 凭据字段：保持 ******（未改动）后端会忽略；空串 = 清除；其它 = 新值。所以表单值原样发送即可，
 * 这里只负责去掉首尾空白（凭据本身不 trim）并把数字字段规整。
 */
export function cachePayload(f: CacheForm) {
  return {
    database: f.database,
    host: f.host.trim(),
    mode: f.mode,
    password: f.password,
    port: f.port,
    ssl: f.ssl,
  };
}
export function jobPayload(f: JobForm) {
  return {
    accessToken: f.accessToken,
    adminAddresses: f.adminAddresses.trim(),
    adminPassword: f.adminPassword,
    adminUser: f.adminUser.trim(),
    appname: f.appname.trim(),
    executorIp: f.executorIp.trim(),
    executorPort: f.executorPort,
    groupId: f.groupId,
    mode: f.mode,
  };
}
export function storagePayload(f: StorageForm) {
  return {
    accessKey: f.accessKey.trim(),
    bucketPrefix: f.bucketPrefix.trim(),
    endpoint: f.endpoint.trim(),
    secretKey: f.secretKey,
  };
}
export function dbPayload(f: DbForm) {
  return {
    dbNames: {
      gateway: f.dbGateway.trim(),
      rx: f.dbRx.trim(),
      standard: f.dbStandard.trim(),
    },
    host: f.host.trim(),
    password: f.password,
    port: f.port,
    username: f.username.trim(),
  };
}

/** 凭据输入框的三种状态 */
export type SecretState = 'cleared' | 'kept' | 'new' | 'unset';
export function secretState(value: string, configured: boolean): SecretState {
  if (value === SECRET_MASK) return 'kept';
  if (value === '') return configured ? 'cleared' : 'unset';
  return 'new';
}

// ---------------------------------------------------------------- 状态映射

export type RunMode = 'high' | 'standard';

/** 顶部状态条：缓存 / 定时任一为外部即「高性能」；数据库、存储目前固定标准 */
export function runModeSummary(eff: LiteSwitchStatus['effective']) {
  return {
    cacheExternal: eff.cache === 'redis',
    jobExternal: eff.job === 'xxl',
    mode: (eff.cache === 'redis' || eff.job === 'xxl' ? 'high' : 'standard') as RunMode,
  };
}

/** 保存的配置（缓存 / 定时）与当前生效值不同，需要重启才生效 */
export function isPendingRestart(status: Pick<LiteSwitchStatus, 'pendingRestart'> | undefined) {
  return !!status?.pendingRestart;
}

/** 「应用并重启」：有待生效更改，且缓存 / 定时表单没有未保存的修改 */
export function canApply(status: LiteSwitchStatus | undefined, unsavedCacheOrJob: boolean, busy = false) {
  return !!status && !busy && !unsavedCacheOrJob && isPendingRestart(status);
}

/** 「还原为标准模式」：当前生效的不是标准，或者保存的配置还不是标准 */
export function canRollback(status: LiteSwitchStatus | undefined, busy = false) {
  if (!status || busy) return false;
  const s = status.saved;
  return (
    status.effective.cache !== 'local' ||
    status.effective.job !== 'local' ||
    s.cache.mode !== 'local' ||
    s.job.mode !== 'local'
  );
}

/** 切到 XXL-JOB 时需要用户勾选确认：本机有动态任务，且这次是从 local 切过去 */
export function needsJobConfirm(status: LiteSwitchStatus | undefined, form: Pick<JobForm, 'mode'>) {
  return !!status && form.mode === 'xxl' && status.effective.job !== 'xxl' && status.localDynamicJobs > 0;
}

// ---------------------------------------------------------------- 重启轮询

export interface WaitOptions {
  /** 后端是否可用（页面里是 GET /auth/cloud/identity 返回 200） */
  probe: () => Promise<boolean>;
  sleep?: (ms: number) => Promise<void>;
  now?: () => number;
  intervalMs?: number;
  timeoutMs?: number;
  /** 没观察到「已停止」时，至少等这么久才认为重启完成（防止把重启前还在运行的旧后端当成已就绪） */
  downGraceMs?: number;
  onTick?: (info: { elapsedMs: number; sawDown: boolean }) => void;
}

/** 重启后轮询后端直到可用。返回 ready 或 timeout。 */
export async function waitForBackend(o: WaitOptions): Promise<'ready' | 'timeout'> {
  const sleep = o.sleep ?? ((ms: number) => new Promise<void>((r) => setTimeout(r, ms)));
  const now = o.now ?? (() => Date.now());
  const interval = o.intervalMs ?? 1000;
  const timeout = o.timeoutMs ?? 120_000;
  const grace = o.downGraceMs ?? 10_000;
  const t0 = now();
  let sawDown = false;
  for (;;) {
    const elapsed = now() - t0;
    if (elapsed > timeout) return 'timeout';
    let up = false;
    try {
      up = await o.probe();
    } catch {
      up = false;
    }
    if (!up) sawDown = true;
    o.onTick?.({ elapsedMs: now() - t0, sawDown });
    if (up && (sawDown || now() - t0 >= grace)) return 'ready';
    await sleep(interval);
  }
}
