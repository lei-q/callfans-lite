import { createBackendClient } from '#/api/request';

/** 高性能模式设置（Lite 本机后端 /lite/switch/*）。成功体 {code:200,data}，业务错误 HTTP 400 {code:400,msg}。 */
const liteSwitchClient = createBackendClient('/lite/switch');

/** 空串表示「清空」，所以这里不能让拦截器把空值过滤掉 */
const KEEP_EMPTY = { headers: { isFilterEmptyParams: false } } as const;

export type CacheMode = 'local' | 'redis';
export type JobMode = 'local' | 'xxl';
export type SectionKey = 'cache' | 'db' | 'job' | 'storage';
export type TestKind = 'minio' | 'mysql' | 'redis' | 'xxl';

/** 后端返回的凭据一律是 ******（已设置）或空串（未设置） */
export interface SavedCache {
  configured: { password: boolean };
  database: null | number;
  host?: string;
  mode: CacheMode;
  password?: string;
  port: null | number;
  ssl: boolean;
}
export interface SavedJob {
  accessToken?: string;
  adminAddresses?: string;
  adminPassword?: string;
  adminUser?: string;
  appname?: string;
  configured: { accessToken: boolean; adminPassword: boolean };
  executorIp?: string;
  executorPort: null | number;
  groupId: null | number;
  mode: JobMode;
  warning?: string;
}
export interface SavedStorage {
  accessKey?: string;
  bucketPrefix?: string;
  configured: { secretKey: boolean };
  endpoint?: string;
  mode: 'local' | 'minio';
  secretKey?: string;
}
export interface SavedDb {
  configured: { password: boolean };
  dbNames: { gateway: string; rx: string; standard: string };
  host?: string;
  mode: 'mysql' | 'sqlite';
  password?: string;
  port: null | number;
  username?: string;
}

export interface LiteSwitchStatus {
  capabilities: Record<SectionKey, { reason?: string; switchable: boolean }>;
  configState: 'CORRUPT' | 'INSECURE' | 'MISSING' | 'OK';
  desktopShell: boolean;
  effective: {
    cache: CacheMode;
    db: string;
    highPerformance: boolean;
    job: JobMode;
    storage: string;
  };
  embeddedRedisRunning: boolean;
  localDynamicJobs: number;
  pendingRestart: boolean;
  saved: {
    cache: SavedCache;
    db: SavedDb;
    hasPrevious: boolean;
    job: SavedJob;
    storage: SavedStorage;
    switchedAt?: string;
  };
  /** 保存 job 切到 XXL-JOB 且本机有动态任务时返回 */
  warning?: string;
}

export interface LiteSwitchTestResult {
  detail: string;
  elapsedMs: number;
  message: string;
  ok: boolean;
}

export interface LiteSwitchRestartResult {
  desktopShell: boolean;
  message: string;
  restartRequired: boolean;
  warning?: string;
}

interface Body<T> {
  code: number;
  data: T;
}

export async function getLiteSwitchStatusApi() {
  const r = await liteSwitchClient.get<Body<LiteSwitchStatus>>('/status');
  return r.data;
}

export async function saveLiteSwitchConfigApi(
  section: SectionKey,
  payload: Record<string, unknown>,
) {
  const r = await liteSwitchClient.put<Body<LiteSwitchStatus>>(
    `/config/${section}`,
    payload,
    KEEP_EMPTY,
  );
  return r.data;
}

export async function testLiteSwitchApi(
  kind: TestKind,
  payload: Record<string, unknown>,
) {
  const r = await liteSwitchClient.post<Body<LiteSwitchTestResult>>(
    `/test/${kind}`,
    payload,
    { ...KEEP_EMPTY, timeout: 15_000 },
  );
  return r.data;
}

export async function applyLiteSwitchApi() {
  const r = await liteSwitchClient.post<Body<LiteSwitchRestartResult>>('/apply');
  return r.data;
}

/** to=standard：缓存、定时切回标准（保留其余连接信息）；to=previous：还原上一份快照 */
export async function rollbackLiteSwitchApi(to: 'previous' | 'standard' = 'standard') {
  const r = await liteSwitchClient.post<Body<LiteSwitchRestartResult>>(
    '/rollback',
    undefined,
    { params: { to } },
  );
  return r.data;
}

/** 桌面壳（Electron preload）暴露的接口；浏览器里没有 */
export interface CallfansDesktop {
  onConfigRolledBack?: (cb: () => void) => () => void;
  onPortChanged?: (cb: () => void) => () => void;
  restartBackend: () => Promise<{ busy?: boolean; error?: string; ok: boolean; started?: boolean }>;
}

export function getCallfansDesktop(): CallfansDesktop | undefined {
  return (globalThis as any).callfansDesktop;
}

/** 云机平台设置（Lite 本机后端 /lite/cloud/*）：开放平台地址、AK/SK、ADB 通道开关。SK 永不回显。 */
const liteCloudClient = createBackendClient('/lite/cloud');

export interface CloudSettings {
  accessKey: string; // 已打码：只露头尾
  adbEnabled: boolean;
  baseUrl: string;
  fileState: 'CORRUPT' | 'INSECURE' | 'MISSING' | 'OK';
  pendingRestart: boolean;
  runningAdb: boolean;
  runningConfigured: boolean;
  secretConfigured: boolean;
}

export interface CloudSettingsInput {
  accessKey?: string; // 留空表示不修改
  adbEnabled?: boolean;
  baseUrl?: string;
  secretKey?: string; // 留空表示不修改
}

export interface CloudTestResult {
  elapsedMs: number;
  httpStatus: number;
  message: string;
  ok: boolean;
}

export async function getCloudSettings(): Promise<CloudSettings> {
  const r: any = await liteCloudClient.get('/settings');
  return r?.data ?? r;
}

export async function saveCloudSettings(body: CloudSettingsInput): Promise<CloudSettings> {
  const r: any = await liteCloudClient.put('/settings', body, KEEP_EMPTY);
  return r?.data ?? r;
}

export async function testCloudSettings(body: CloudSettingsInput): Promise<CloudTestResult> {
  const r: any = await liteCloudClient.post('/test', body, { ...KEEP_EMPTY, timeout: 20_000 });
  return r?.data ?? r;
}

/** 数据迁移向导（Lite 本机后端 /lite/migration/*）：预检 → 备份 → 试迁移 → 停写切换 → 回滚。后台任务，前端轮询。 */
const liteMigrationClient = createBackendClient('/lite/migration');

export type MigrationKind = 'backup' | 'cutover' | 'precheck' | 'rollback' | 'trial';

export interface MigrationStep {
  detail: string;
  millis: number;
  name: string;
  status: 'failed' | 'ok' | 'running' | 'skipped';
}

export interface MigrationJob {
  id: string;
  kind: MigrationKind;
  log: string[];
  message: string;
  millis: number;
  reportFile?: string;
  restartRequired: boolean;
  startedAt: number;
  status: 'failed' | 'ok' | 'running';
  steps: MigrationStep[];
  summary: Record<string, number | string>;
}

export interface MigrationState {
  cutoverAt?: string;
  effectiveDb: string;
  effectiveStorage: string;
  gateOn: boolean;
  hasBackup: boolean;
  job: MigrationJob | null;
}

export async function getMigrationStateApi(): Promise<MigrationState> {
  const r: any = await liteMigrationClient.get('/job');
  return r?.data ?? r;
}

export async function startMigrationApi(kind: MigrationKind): Promise<MigrationJob> {
  const r: any = await liteMigrationClient.post(`/${kind}`);
  return r?.data ?? r;
}
