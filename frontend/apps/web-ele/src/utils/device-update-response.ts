/** 单台设备操作是否成功：不在 failIds；有 successIds 时须在列表内 */
export function isDeviceUpdateRowOk(res: any, deviceId: number | string) {
  const failIds = res.data?.failIds;
  if (failIds?.length && failIds.includes(deviceId)) return false;
  const successIds = res.data?.successIds;
  if (successIds?.length) return successIds.includes(deviceId);
  return true;
}
