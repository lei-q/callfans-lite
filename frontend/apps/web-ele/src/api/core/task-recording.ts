import { createBackendClient } from '#/api/request';

/**
 * 任务执行录屏（Lite 本机后端 /lite/task-recordings）。
 * 返回的 url 是带 HMAC 签名的本机播放地址，可以直接放进 <video src>（不需要 Authorization 头）。
 */
const client = createBackendClient('/lite/task-recordings');

export interface TaskRecording {
  /** 录像主键 */
  id: string;
  /** 子任务日志的 rpaTaskId（作业号-序号） */
  rpaTaskId: string;
  /** 设备序列号 / ip:port */
  device: string;
  /** 第几段（screenrecord 单段最长 3 分钟） */
  partNo: number;
  bytes: number;
  createTime: string;
  /** 这一段的录制开始时间（yyyy-MM-dd HH:mm:ss）；老录像没有该字段 */
  startedAt?: null | string;
  /** 这一段的实际时长（毫秒）；老录像没有该字段 */
  durationMs?: null | number;
  /** 按当前保留天数算出的自动删除时间；时间格式异常时为 null */
  expireAt: null | string;
  /** 签名播放地址；生成失败时为 null */
  url: null | string;
}

const unwrap = (r: any) => r?.data ?? r;

/** 按任务（systemTaskId）查录屏，按设备、分段排序 */
export async function listTaskRecordings(
  systemTaskId: number | string,
): Promise<TaskRecording[]> {
  const r = unwrap(
    await client.get('', { params: { systemTaskId: String(systemTaskId) } }),
  );
  return Array.isArray(r) ? r : [];
}

/** 按 rpaTaskId（子任务日志编号）查录屏 */
export async function listTaskRecordingsByRpa(
  rpaTaskId: string,
): Promise<TaskRecording[]> {
  const r = unwrap(await client.get('', { params: { rpaTaskId } }));
  return Array.isArray(r) ? r : [];
}

/** 批量查哪些任务有录屏：{任务id: 录像条数}（只返回有录像的） */
export async function countTaskRecordings(
  systemTaskIds: (number | string)[],
): Promise<Record<string, number>> {
  const ids = systemTaskIds
    .map((id) => String(id))
    .filter((id) => /^\d+$/.test(id));
  if (ids.length === 0) return {};
  const r = unwrap(
    await client.get('/exists', {
      params: { systemTaskIds: ids.join(',') },
    }),
  );
  return r && typeof r === 'object' ? r : {};
}
