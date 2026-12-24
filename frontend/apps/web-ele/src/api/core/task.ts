import { rpaClient, socialClient } from '#/api/request';

export interface TaskPageParams {
  appIds?: number | number[] | string[];
  current?: number;
  deviceIp?: string;
  /** 矩阵带入：按设备 id 集合筛选 */
  deviceIds?: string[];
  executionTimeRange?: string[];
  failReason?: string;
  failureCategory?: string;
  groupId?: number;
  programId?: number | string;
  projectName?: string;
  size?: number;
  taskStatus?: string;
  /** 矩阵异常任务跳转：按任务 id 集合筛选 */
  taskIds?: Array<number | string>;
  taskTypeIds?: string | string[];
  title?: string;
  userName?: string;
}

export interface TaskLogPageParams {
  current?: number;
  size?: number;
  systemTaskId: number | string;
}

export interface SystemScheduleAccScheduleParams {
  accountIds: Array<number | string>;
  endTime?: number | string;
  startTime?: number | string;
  ZhUtcEnd?: string;
  ZhUtcStart?: string;
  TgUtcEnd?: string;
  TgUtcStart?: string;
}

export interface TaskDeleteParams {
  taskIds: number[];
}

/** POST /task/download：任务 id 或设备 id 等筛选条件均可选 */
export interface TaskDownloadParams {
  taskIds?: Array<number | string>;
  deviceIds?: string[];
  id?: string;
  appId?: string;
  title?: string;
  taskType?: string;
  groupId?: string;
  accGroupId?: string;
  deviceIp?: string;
  taskStatus?: string;
  executionTimeRange?: string[];
  programId?: string;
  accName?: string;
}

export interface TaskCancelParams {
  id: number;
}

export interface TaskBatchCancelParams {
  taskIds: number[];
}

export interface TaskExecuteParams {
  child?: Record<string, any>;
  id: number;
}

export interface AppPageParams {
  applicationStatus?: number;
  current?: number;
  size?: number;
}

export interface AppDuplicateParams extends AppPageParams {
  appIds?: number[];
  systemConfig?: number;
}

export async function getTaskPageApi(data: TaskPageParams) {
  return socialClient.post('/task/page', data);
}

export async function getTaskFailureSummaryApi(data: TaskPageParams) {
  return socialClient.post('/task/failure-summary', data);
}

export async function getTaskLogPageApi(data: TaskLogPageParams) {
  return socialClient.post('/task/log', data);
}

export async function getAccountDetailApi(id: number | string) {
  return socialClient.get(`/account/detail/${id}`);
}

export async function getSystemScheduleAccScheduleApi(
  data: SystemScheduleAccScheduleParams,
) {
  return socialClient.post('/system-schedule/acc/schedule', data);
}

/** 日程看板：各板卡在每个时间格里的任务数（格子着色 / 满载禁止新建） */
export async function getSystemScheduleBoardLoadApi(data: {
  accountIds: Array<number | string>;
  endTime: number | string;
  /** 时间格粒度（分钟），与周视图时间行一致 */
  slotMinutes?: number;
  startTime: number | string;
  TgUtcEnd?: string;
  TgUtcStart?: string;
  ZhUtcEnd?: string;
  ZhUtcStart?: string;
}) {
  return socialClient.post('/system-schedule/board-load', data);
}

export async function getSystemScheduleConflictApi(data: Record<string, any>) {
  return socialClient.post('/system-schedule/conflict', data);
}

export async function deleteSystemScheduleConflictApi(
  data: Record<string, any>,
) {
  return socialClient.request('/system-schedule/conflict', {
    data,
    method: 'DELETE',
  });
}

export async function updateSystemScheduleApi(data: Record<string, any>) {
  return socialClient.post('/system-schedule/update', data);
}

/** 批量修改日程（同类型一批，逐条套用 taskSchedule） */
export async function batchUpdateScheduleApi(data: {
  scheduleIds: Array<number | string>;
  taskSchedule: Record<string, any>;
}) {
  return socialClient.post('/system-schedule/batch/update', data);
}

export async function batchUpdateScheduleTimeApi(data: {
  mode: 'SHIFT' | 'SET';
  scheduleIds: Array<number | string>;
  deltaMinutes?: number;
  targetExecutionTime?: string;
}) {
  return socialClient.post('/system-schedule/batch/update-time', data);
}

export async function deleteSystemScheduleApi(data: {
  scheduleIds: Array<number | string>;
}) {
  return socialClient.request('/system-schedule/del', {
    data,
    method: 'DELETE',
  });
}

/** 循环日程「脱离」某一期：生成一条独立的单次日程，源日程跳过该期 */
export async function detachSystemScheduleOccurrenceApi(data: {
  delayTimeRange?: number;
  /** 要脱离的期次时间，格式 yyyy-MM-dd HH:mm:ss */
  occurrenceTime: string;
  /** 源循环日程 ID */
  scheduleId: number | string;
  taskColour?: string;
  title?: string;
}) {
  return socialClient.post('/system-schedule/detach', data);
}

/** 取消脱离：删除脱离项，该期次回到源循环日程 */
export async function cancelDetachSystemScheduleOccurrenceApi(data: {
  /** 脱离项（detached = true）的日程 ID */
  detachedScheduleId: number | string;
}) {
  return socialClient.post('/system-schedule/detach/cancel', data);
}

export async function postSystemScheduleCacheHoldApi(data: {
  accountIds: Array<number | string>;
}) {
  return socialClient.post('/system-schedule/cache-hold-schedule', data);
}

export async function addSystemScheduleCacheApi(data: Record<string, any>) {
  return socialClient.post('/system-schedule/cache-schedule', data);
}

export async function postSystemScheduleSaveBatchApi(
  data: Record<string, any>,
) {
  return socialClient.post('/system-schedule/saveBatch', data);
}

/** 批量操作日程 */
export async function postSystemScheduleBatchOperateApi(
  data: Record<string, any>,
) {
  return socialClient.post('/system-schedule/batch/operate', data);
}

export interface SystemScheduleBatchIntervalRangeParams {
  /** 窗口开始时间，格式 HH:mm */
  windowStartTime: string;
  /** 窗口结束时间，格式 HH:mm */
  windowEndTime: string;
  /** 执行次数（账号执行次数之和） */
  executeCount: number;
}

/** 批量操作-间隔时间可选范围 */
export async function getSystemScheduleBatchIntervalRangeApi(
  data: SystemScheduleBatchIntervalRangeParams,
) {
  return socialClient.post('/system-schedule/batch/interval-range', data);
}

export async function deleteSystemScheduleCacheApi(data: Record<string, any>) {
  return socialClient.request('/system-schedule/del-cache-schedule', {
    data,
    method: 'DELETE',
  });
}

export async function executeTaskApi(data: TaskExecuteParams) {
  return socialClient.post('/task/perform', data);
}

export async function cancelTaskApi(data: TaskCancelParams) {
  return socialClient.post('/task/log/cancel', data);
}

/** 批量取消任务，返回取消失败的任务数量 */
export async function batchCancelTaskApi(data: TaskBatchCancelParams) {
  return socialClient.post('/task/log/batchCancel', data);
}

export async function deleteTaskApi(data: TaskDeleteParams) {
  return socialClient.request('/task', { data, method: 'DELETE' });
}

export async function downloadTaskApi(data: TaskDownloadParams) {
  return socialClient.request('/task/download', {
    data,
    method: 'POST',
    responseType: 'blob',
  });
}

export async function downloadTaskDocumentsApi(data: TaskDownloadParams) {
  return socialClient.request('/task/downloadTaskDocuments', {
    data,
    method: 'POST',
    responseType: 'blob',
  });
}

export async function getOssDownloadUrlApi(fileName: string) {
  return socialClient.request('/oss/download', {
    method: 'GET',
    params: { fileName },
    responseType: 'blob',
  });
}

export async function getApplicationManagementPageApi(data: AppPageParams) {
  return socialClient.post('/application/management/page', data);
}

export async function getApplicationManagementDuplicateApi(
  data: AppDuplicateParams,
) {
  return socialClient.post('/application/management/duplicate', data);
}

/** 任务计划分页（日程表单任务名下拉） */
export async function postTaskPlanPageApi(data: Record<string, any>) {
  return socialClient.post('/task/plan/page', data);
}

/** 应用下的任务类型列表 */
export async function postApplicationManagementTypeApi(
  data: Record<string, any>,
) {
  return socialClient.post('/application/management/type', data);
}

/** 动态表单详情（programId） */
export async function getDynamicFormDetailApi(programId: number | string) {
  return socialClient.get(`/dynamic/form/${programId}`);
}

/** 任务标签树 */
export async function getTagListApi() {
  return socialClient.get('/tag/list');
}

export async function getRpaJobTaskLogText(
  taskId: number | string,
): Promise<string> {
  const res: any = await rpaClient.get('/jobs/tasklog/', {
    params: { task_id: taskId },
  });
  const text = res?.log ?? res?.data?.log;

  if (text == null || text === '') return '';
  return String(text);
}

export interface RpaJobLogChunk {
  /** 本次新增的日志文本（已脱敏） */
  log: string;
  /** 下次请求带上的字节偏移 */
  offset: number;
  /** 任务已结束且日志已读完 */
  finished: boolean;
  /** 服务端找到了这个任务的日志 */
  found: boolean;
}

/** 增量读取任务日志（Lite 本地执行器）：从 offset 起返回新增内容，用于实时日志 */
export async function getRpaJobTaskLogChunk(
  taskId: number | string,
  offset = 0,
): Promise<RpaJobLogChunk> {
  const res: any = await rpaClient.get('/jobs/tasklog/', {
    params: { offset, task_id: taskId },
  });
  const d = res?.data && typeof res.data === 'object' ? res.data : res;
  return {
    finished: d?.finished !== false,
    found: d?.found !== false,
    log: String(d?.log ?? ''),
    offset: Number(d?.offset ?? offset) || 0,
  };
}
