import { socialClient } from '#/api/request';

export namespace dispatchCenterApi {
  /** 分配调度任务参数 */
  export interface devicePoolParams {
    projectId: string;
    deviceIds: string[];
  }

  /** 刷新设备 任务运行次数 */
  export interface refreshRunCount {
    projectId: string;
    deviceId: string;
  }

  /** 暂停调度任务 */
  export interface pauseTask {
    rapTaskId: string;
  }
}

/** ====== 调度任务接口 开始 ====== */

/** 分页 项目  */
export async function getDispatchPageApi(data: any) {
  return socialClient.post('/dispatch/page', data);
}

/** 添加 项目 */
export async function addDispatchApi(data: any) {
  return socialClient.post('/dispatch/add', data, {
    headers: {
      isFilterEmptyParams: false,
    },
  });
}

/**  项目 详情 */
export async function getDispatchDetailApi(data: { projectId: string }) {
  return socialClient.post('/dispatch/detail', data);
}

/** 编辑 项目 */
export async function editDispatchApi(data: any) {
  return socialClient.put('/dispatch/edit', data, {
    headers: {
      isFilterEmptyParams: false,
    },
  });
}

/**
 * 复制项目（后端约定：POST /social/dispatch/copyProject）
 * 返回 AjaxResult<string>：新项目 id
 */
export async function copyDispatchProjectApi(data: {
  projectId: string;
  projectName?: string;
}) {
  return socialClient.post('/dispatch/copyProject', data);
}

/** 查询项目级默认策略（后端约定：POST /dispatch/queryProjectStrategy，data 为策略对象） */
export async function queryProjectStrategyApi(data: { projectId: string }) {
  return socialClient.post('/dispatch/queryProjectStrategy', data);
}

/** 保存项目级默认策略（后端约定：POST /dispatch/saveProjectStrategy） */
export async function saveProjectStrategyApi(data: {
  projectId: string;
  strategy: Record<string, any>;
}) {
  return socialClient.post('/dispatch/saveProjectStrategy', data, {
    headers: { isFilterEmptyParams: false },
  });
}

/** 删除 项目 */
export async function deleteDispatchApi(data: { projectId: string }) {
  return socialClient.delete('/dispatch/delete', { data });
}

/** 项目开始 */
export async function startDispatchTaskApi(data: { projectId: string }) {
  return socialClient.post('/dispatch/start', data);
}

/** 项目终止 */
export async function terminateDispatchTaskApi(data: { projectId: string }) {
  return socialClient.post('/dispatch/terminate', data);
}

/** 项目暂停 */
export async function pauseDispatchProjectApi(data: { projectId: string }) {
  return socialClient.post('/dispatch/pauseProject', data);
}

/** 项目启用 */
export async function continueDispatchProjectApi(data: { projectId: string }) {
  return socialClient.post('/dispatch/continueProject', data);
}

/**
 * 直播继续
 *
 * @param data.projectId - 项目 ID
 * @param data.liveRoomOverCountdownMinutes - 续播时长（分钟），取自「直播间已结束」弹窗的输入框
 */
export async function liveOverContinueApi(data: {
  liveRoomOverCountdownMinutes: number;
  projectId: string;
}) {
  return socialClient.post('/dispatch/liveOverContinue', data);
}

/** ====== 项目接口 结束 ====== */

// ====== 调度任务设备池接口 开始 ======
/**  项目 设备池 */
export async function getDispatchDevicePoolApi(data: any) {
  return socialClient.post('/dispatch/queryDevicePool', data);
}

/** 分配调度任务 */
export async function allocateDispatchTaskApi(
  data: dispatchCenterApi.devicePoolParams,
) {
  return socialClient.post('/dispatch/allocate', data);
}

/** 移除调度任务 */
export async function removeDispatchTaskApi(
  data: dispatchCenterApi.devicePoolParams,
) {
  return socialClient.delete('/dispatch/removeTask', { data });
}

/** 暂停调度任务 */
export async function pauseDispatchTaskApi(data: dispatchCenterApi.pauseTask) {
  return socialClient.post('/dispatch/pauseTask', data);
}

/** 刷新设备 任务运行次数 */
export async function refreshDispatchRunCountApi(
  data: dispatchCenterApi.refreshRunCount,
) {
  return socialClient.post('/dispatch/refreshRunCount', data);
}
// ====== 调度任务设备池接口 结束 ======

/**  项目 设备状态数 */
export async function getDispatchDeviceStatusNumApi(data: any) {
  return socialClient.post('/dispatch/getDeviceStatusNum', data);
}

/** 事件相关 开始 */
/**  项目 事件列表 */
export async function getDispatchEventListApi(data: any) {
  return socialClient.post('/dispatch/queryEventList', data);
}

/** 添加调度任务事件 */
export async function addDispatchEventApi(data: any) {
  return socialClient.post('/dispatch/addEvent', data, {
    headers: {
      isFilterEmptyParams: false,
    },
  });
}

/** 更新调度任务事件 */
export async function updateDispatchEventApi(data: any) {
  return socialClient.post('/dispatch/updateEvent', data, {
    headers: {
      isFilterEmptyParams: false,
    },
  });
}

/** 删除调度任务事件 */
export async function deleteDispatchEventApi(data: { eventId: string }) {
  return socialClient.delete('/dispatch/deleteEvent', { data });
}

/** 清空调度任务事件 */
export async function clearDispatchEventApi(data: { projectId: string }) {
  return socialClient.post('/dispatch/clearEvent', data);
}

/**
 * 撤销项目最近一次事件操作（后端维护撤销栈；含「清空时间轴」「删除事件」）
 * 后端栈空时静默成功（无操作）。
 */
export async function revokeEventApi(data: { projectId: string }) {
  return socialClient.post('/dispatch/revokeEvent', data);
}

/** 重做（撤销的反向操作）；后端 redo 栈空时静默成功 */
export async function redoEventApi(data: { projectId: string }) {
  return socialClient.post('/dispatch/redoEvent', data);
}

/** 批量操作调度任务事件（轨道影响操作统一入口） */
export async function batchOperationEventsApi(data: {
  events: any[];
  projectId: string;
}) {
  return socialClient.post('/dispatch/batchUpdateEvent', data, {
    headers: {
      isFilterEmptyParams: false,
    },
  });
}

/** 事件暂停 */
export async function stopDispatchStopEventApi(data: { eventId: string }) {
  return socialClient.post('/dispatch/stop', data);
}

/** 事件启用 */
export async function continueDispatchEventApi(data: { eventId: string }) {
  return socialClient.post('/dispatch/continue', data);
}

/** 事件终止 */
export async function dispatchEventTerminatedApi(data: { eventId: string }) {
  return socialClient.post('/dispatch/eventTerminated', data);
}

/** 事件解绑 */
export async function unbindDispatchEventApi(data: {
  deviceId: string;
  eventId: string;
}) {
  return socialClient.post('/dispatch/unbind', data);
}

/** 事件相关 结束 */

/** 水位阶梯点位 */
export interface WaterLevelStepItem {
  /** 子表主键，已有阶梯点回传；新增可不传 */
  id?: number;
  /** 本阶梯点生效时间 */
  timePoint: string;
  /** 本阶梯点水位阈值 */
  waterLevel: number;
}

/** 更新 项目 水位阈值（支持阶梯水位列表） */
export async function updateDispatchWaterLevelApi(data: {
  appId?: string;
  entryMode?: string;
  peak?: number;
  programId?: string;
  projectId: string;
  slope?: number;
  /** 当前生效水位（兼容字段，按阶梯列表计算后回传） */
  waterLevel?: number;
  /** 水位阶梯点位列表（历史 + 新增） */
  waterLevelSteps?: WaterLevelStepItem[];
}) {
  return socialClient.post('/dispatch/updateWaterLevel', data, {
    headers: {
      isFilterEmptyParams: false,
    },
  });
}

/** 移除单个水位阶梯点（按子表主键逻辑删除） */
export async function removeDispatchWaterLevelStepApi(data: { id: number }) {
  return socialClient.delete('/dispatch/removeWaterLevelStep', { data });
}

/**  项目 插队霸屏 */
export async function getDispatchScreenDominanceApi(data: { eventId: string }) {
  return socialClient.post('/dispatch/screenDominance', data);
}

/**  项目 插队霸屏 */
export async function clearDispatchScreenDominanceApi(data: {
  eventId: string;
}) {
  return socialClient.post('/dispatch/clearScreenDominance', data);
}

/** 校验标签设备 */
export async function checkDispatchLabelDeviceApi(data: {
  deviceIds: string[];
  tagIds: string[];
}) {
  return socialClient.post('/dispatch/checkLabelDevice', data);
}

/** 项目 设备池标签 */
export async function getDispatchDevicePoolLabelApi(data: {
  projectId: string;
}) {
  return socialClient.post('/dispatch/queryDevicePoolLabel', data);
}

/** ====== 项目导出接口 开始 ====== */

/** 导出项目报告 */
export async function exportDispatchBriefingApi(data: { projectId: string }) {
  return socialClient.request('/dispatch/exportBriefing', {
    data,
    method: 'POST',
    responseType: 'blob',
  });
}

/** 导出截图记录 */
export async function exportDispatchScreenshotApi(data: { projectId: string }) {
  return socialClient.request('/dispatch/exportScreenshot', {
    data,
    method: 'POST',
    responseType: 'blob',
  });
}
