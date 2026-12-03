/**
 * 「业务调度状态」按钮：解析要暂停的 RPA 任务 ID（纯函数，便于单测）。
 *
 * 优先级：
 * 1. 事件项自带的 rapTaskId / rpaJobId
 * 2. 从调度任务列表（jobTasks）里找该设备「未结束」的任务（若事件项有 eventId，则优先匹配同事件），取最新一条
 */
export interface PauseJobLike {
  deviceId?: number | string;
  eventId?: number | string;
  finishTime?: null | string;
  rpaJobId?: string;
  triggerTime?: string;
}

export function resolveRpaTaskId(
  eventInfo: Record<string, any> | undefined,
  deviceId: string,
  jobTasks: readonly PauseJobLike[],
): string | undefined {
  const direct = eventInfo?.rapTaskId || eventInfo?.rpaJobId;
  if (direct) return String(direct);

  const running = jobTasks.filter(
    (j) =>
      j.rpaJobId &&
      String(j.deviceId) === String(deviceId) &&
      !j.finishTime,
  );
  const byEvent = eventInfo?.eventId
    ? running.filter((j) => String(j.eventId) === String(eventInfo.eventId))
    : [];
  const pool = byEvent.length > 0 ? byEvent : running;
  if (pool.length === 0) return undefined;
  const latest = [...pool].sort((a, b) =>
    String(b.triggerTime ?? '').localeCompare(String(a.triggerTime ?? '')),
  )[0];
  return latest?.rpaJobId;
}
