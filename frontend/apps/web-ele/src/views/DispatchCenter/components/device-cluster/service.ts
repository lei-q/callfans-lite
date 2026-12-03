import type { DeviceClusterRow } from '../../device-pool/types';
import { getDispatchDevicePoolApi } from '#/api';

/** 独立查询函数入参 */
export interface FetchClusterDevicesParams {
  current: number;
  size: number;
  condition?: string;
  deviceStatus?: string;
  eventTaskStatus?: string;
  tagId?: string[];
  suiteIds?: string[];
  healthFilter?: boolean;
  deviceSourceFilter?: 'project' | 'event' | null;
  projectId?: string;
  deviceIds?: string[];
  maxSelectDevice?: string[];
}

/** 查询出参 */
export interface QueryResult {
  items: DeviceClusterRow[];
  total: number;
}

/**
 * 设备集群分页查询
 */
export async function fetchClusterDevices(
  params: FetchClusterDevicesParams,
): Promise<QueryResult> {
  const {
    current = 1,
    size = 10,
    deviceSourceFilter,
    projectId,
    deviceIds,maxSelectDevice
  } = params;

  let requestData: Record<string, any> = {
    ...params,
    current,
    size,
  };
  if (maxSelectDevice?.length || deviceSourceFilter) {
    requestData.projectId = projectId;
    requestData.deviceIds = maxSelectDevice || deviceIds || [];
  } else if (deviceIds?.length) {
    // 矩阵带入：按 deviceIds 搜索，不绑项目
    requestData.deviceIds = deviceIds;
    delete requestData.projectId;
  } else {
    delete requestData.projectId;
    delete requestData.deviceIds;
  }

  delete requestData.maxSelectDevice;
  delete requestData.deviceSourceFilter;

  const response = await getDispatchDevicePoolApi(requestData);
  const payload = response?.data ?? response ?? {};
  return {
    items: (payload.records ?? payload.items ?? []) as DeviceClusterRow[],
    total: (payload.total as number) ?? 0,
  };
}

