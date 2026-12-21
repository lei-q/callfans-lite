import { socialClient } from '#/api/request';

/** 筛选字典：网络地区 GET /social/workstation/matrix/networks */
export async function getWorkstationMatrixNetworksApi(params?: {
  keyword?: string;
}) {
  return socialClient.get('/workstation/matrix/networks', { params });
}

/** 芯片类型 → 节点二级菜单 GET /social/workstation/matrix/chip-tree（页面打开时一次拉取缓存） */
export async function getWorkstationMatrixChipTreeApi(params?: {
  chip?: string;
}) {
  return socialClient.get('/workstation/matrix/chip-tree', { params });
}

/** 矩阵总览分页查询 POST /social/workstation/matrix/page */
export async function getWorkstationMatrixPageApi(data: Record<string, unknown>) {
  return socialClient.post('/workstation/matrix/page', data);
}

/** 矩阵三块统计卡片 GET /social/workstation/matrix/stats */
export async function getWorkstationMatrixStatsApi() {
  return socialClient.get('/workstation/matrix/stats');
}

/** 左栏项目列表 GET /social/workstation/matrix/projects */
export async function getWorkstationMatrixProjectsApi(params?: {
  keyword?: string;
}) {
  return socialClient.get('/workstation/matrix/projects', { params });
}

/** 新建项目 POST /social/workstation/matrix/projects */
export async function createWorkstationMatrixProjectApi(
  data: Record<string, unknown>,
) {
  return socialClient.post('/workstation/matrix/projects', data);
}

/** 更新项目(部分更新) PUT /social/workstation/matrix/projects */
export async function updateWorkstationMatrixProjectApi(
  data: Record<string, unknown>,
) {
  return socialClient.put('/workstation/matrix/projects', data);
}

/** 删除项目 DELETE /social/workstation/matrix/projects/{id} */
export async function deleteWorkstationMatrixProjectApi(id: string) {
  return socialClient.delete(`/workstation/matrix/projects/${id}`);
}

/** 单个项目详情 GET /social/workstation/matrix/projects/{id} */
export async function getWorkstationMatrixProjectDetailApi(id: string) {
  return socialClient.get(`/workstation/matrix/projects/${id}`);
}

/** 项目下设备 ID 集合 GET /social/workstation/matrix/projects/{projectId}/devices */
export async function getWorkstationMatrixProjectDevicesApi(projectId: string) {
  return socialClient.get<{ data?: string[] }>(
    `/workstation/matrix/projects/${projectId}/devices`,
  );
}

/** 按设备集合解绑 POST /social/workstation/matrix/projects/devices/unbind */
export async function unbindWorkstationMatrixProjectDevicesApi(data: {
  projectId: string;
  deviceIds: string[];
}) {
  return socialClient.post('/workstation/matrix/projects/devices/unbind', data);
}

/** 保留视图(筛选预设) POST /social/workstation/matrix/view-preset/save */
export async function saveWorkstationMatrixViewPresetApi(data: {
  name: string;
  query: Record<string, unknown>;
}) {
  return socialClient.post('/workstation/matrix/view-preset/save', data);
}

/** 查询已保存筛选视图 GET /social/workstation/matrix/view-preset */
export async function getWorkstationMatrixViewPresetApi() {
  return socialClient.get<
    Array<{
      id: string;
      name: string;
      query: Record<string, any>;
      userId?: string | null;
    }>
  >('/workstation/matrix/view-preset');
}

/** 按视图 id 删除筛选视图 DELETE /social/workstation/matrix/view-preset/{id} */
export async function deleteWorkstationMatrixViewPresetApi(id: string) {
  return socialClient.delete(`/workstation/matrix/view-preset/${id}`);
}

/** 设备选择面板预览 POST /social/workstation/matrix/device-selector */
export async function postWorkstationMatrixDeviceSelectorApi(data: {
  deviceIds: string[];
}) {
  return socialClient.post('/workstation/matrix/device-selector', data);
}

/** 智能补选 POST /social/workstation/matrix/device-selector/fill */
export async function postWorkstationMatrixDeviceSelectorFillApi(data: {
  deviceIds: string[];
  fillCount: number;
}) {
  return socialClient.post('/workstation/matrix/device-selector/fill', data);
}

/** 单台设备详情(右栏) GET /social/workstation/matrix/devices/{id} */
export async function getWorkstationMatrixDeviceDetailApi(id: string) {
  return socialClient.get(`/workstation/matrix/devices/${id}`);
}
