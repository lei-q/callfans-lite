import { mccAppClient } from '#/api/request';

/** 常用 App 分页 → /mcc/api/app/page/ */
export async function mccAppPageApi(params: Record<string, unknown>) {
  return mccAppClient.get('app/page/', { params });
}

/** 团队共享 App 分页 → /mcc/api/app/upload/page */
export async function mccAppUploadPageApi(params: Record<string, unknown>) {
  return mccAppClient.get('app/upload/page', { params });
}

/** 已安装 App 分页（record） → /mcc/api/app/record/page/ */
export async function mccAppRecordPageApi(params: Record<string, unknown>) {
  return mccAppClient.get('app/record/page/', { params });
}

/** 安装 App → /mcc/api/app/install/ */
export async function mccAppInstallApi(data: Record<string, unknown>) {
  return mccAppClient.post('app/install/', data);
}

/** 卸载 App → /mcc/api/app/unload */
export async function mccAppUnloadApi(data: Record<string, unknown>) {
  return mccAppClient.post('app/unload', data);
}

/** 删除 App 记录 → /mcc/api/app/del */
export async function mccAppDelApi(data: Record<string, unknown>) {
  return mccAppClient.post('app/del', data);
}

/** 设为常用 App → /mcc/api/app/set/often */
export async function mccAppSetOftenApi(data: Record<string, unknown>) {
  return mccAppClient.post('app/set/often', data);
}
